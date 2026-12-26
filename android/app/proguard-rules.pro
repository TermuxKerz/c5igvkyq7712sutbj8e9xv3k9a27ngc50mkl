# YouMotion Native release: R8 obfuscation maksimal, tanpa bocor source/line.
# JANGAN publish mapping.txt (CI hanya mencetak hash+ukuran, tidak upload).
-renamesourcefileattribute ""
-keepattributes Signature,InnerClasses,EnclosingMethod
-allowaccessmodification
-overloadaggressively
-flattenpackagehierarchy com.youmotion.dev
-repackageclasses ''
-assumenosideeffects class android.util.Log {
    public static int d(...); public static int v(...); public static int i(...);
    public static int w(...); public static int e(...);
}
# Room: entity + generated impl diakses reflektif
-keep class com.youmotion.dev.PresetEntity { *; }
-keep class com.youmotion.dev.AppDb { *; }
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.**
# WorkManager worker di-instantiate reflektif
-keep class com.youmotion.dev.CacheWorker { <init>(...); }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
# kotlinx.serialization
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class com.youmotion.dev.** { kotlinx.serialization.KSerializer serializer(...); }
# OkHttp / Media3 / Coil consumer rules ikut library; ini pengaman tambahan
-dontwarn okhttp3.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepattributes *Annotation*

-keep class com.youmotion.dev.RustBridge { *; }
