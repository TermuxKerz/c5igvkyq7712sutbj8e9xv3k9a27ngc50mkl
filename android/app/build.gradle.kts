plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.youmotion.dev"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.youmotion.dev"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables { useSupportLibrary = true }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            isDebuggable = true; isMinifyEnabled = false
            // debug: log timeline lengkap (CI artifact terpisah, tersanitasi)
            buildConfigField("boolean", "QA_VERBOSE_LOG", "true")
            buildConfigField("boolean", "DEBUG_LOGIN_BYPASS", "true")
            buildConfigField("boolean", "AUTH_BACKEND_LIVE", "false")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // release: log minimal/aman. Tanpa keystore secret, release terpaksa
            // debug-signed dan CI menamai artifact-nya -DEBUGSIGNED (jujur, bukan
            // pura-pura release signing). Set REQUIRE_RELEASE_SIGNING=1 untuk gagal keras.
            buildConfigField("boolean", "QA_VERBOSE_LOG", "false")
            buildConfigField("boolean", "DEBUG_LOGIN_BYPASS", "false")
            buildConfigField("boolean", "AUTH_BACKEND_LIVE", "false")
            val ks = System.getenv("KEYSTORE_PATH")
            val hasKs = !ks.isNullOrBlank() && file(ks).exists()
            if (!hasKs && System.getenv("REQUIRE_RELEASE_SIGNING") == "1")
                throw GradleException("REQUIRE_RELEASE_SIGNING=1 tapi KEYSTORE_PATH tidak ada/tidak valid")
            // Keystore ada tapi alias/password kosong: gagal keras, jangan
            // setengah signing / error kriptik saat packaging.
            if (hasKs && listOf("STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
                    .any { System.getenv(it).isNullOrBlank() })
                throw GradleException("KEYSTORE_PATH ada tapi STORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD belum lengkap (dari secret CI)")
            signingConfig = if (hasKs) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    splits { abi {
        isEnable = true; reset()
        // rilis: ARM64+ARM32 saja. -PqaAbi=x86_64 hanya untuk emulator CI.
        val abis = mutableListOf("arm64-v8a", "armeabi-v7a")
        (project.findProperty("qaAbi") as String?)?.let { abis += it }
        include(*abis.toTypedArray()); isUniversalApk = true
    } }
    lint { abortOnError = false; checkReleaseBuilds = true; xmlReport = true; htmlReport = true }
    testOptions {
        unitTests { isReturnDefaultValues = true; isIncludeAndroidResources = true }
        animationsDisabled = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom); androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.room:room-testing:2.6.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
