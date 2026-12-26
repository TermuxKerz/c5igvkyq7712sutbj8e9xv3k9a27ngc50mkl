package com.youmotion.dev

/**
 * Jembatan ke Rust core (android/rust, libyoumotion_core.so).
 *
 * Semua fungsi aman dipanggil walau .so belum ter-bundle / gagal dimuat:
 * hasilnya null/false/NaN dan pemanggil wajib fallback ke jalur Kotlin
 * yang sudah ada (PresetParser dkk). Jangan jadikan Rust satu-satunya
 * jalur render sebelum terbukti di HP.
 *
 * Integrasi build (coordinator): jalankan android/rust/build-android.sh
 * sebelum assemble; .so masuk ke app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}
 * dan ter-bundle otomatis. R8: keep nama class + external fun ini
 * (lihat android/rust/README.md).
 */
object RustBridge {
    private const val MAX_XML_CHARS = 16 * 1024 * 1024

    /** true kalau libyoumotion_core.so berhasil dimuat di proses ini. */
    val isAvailable: Boolean by lazy {
        runCatching { System.loadLibrary("youmotion_core") }.isSuccess
    }

    private external fun nativeVersion(): String?
    private external fun nativeParseSummary(xml: String): String?
    private external fun nativeValidate(xml: String): String?
    private external fun nativeEvalEasing(spec: String, t: Float): Float
    private external fun nativeCacheBudgetJson(totalRamMb: Long, lowRamDevice: Boolean): String?
    private external fun nativeDecryptPack(key: ByteArray, packId: String, data: ByteArray): ByteArray?
    private external fun nativeVerifyHmac(key: ByteArray, data: ByteArray, expected: ByteArray): Boolean

    fun version(): String? = if (isAvailable) runCatching { nativeVersion() }.getOrNull() else null

    /** JSON ringkasan scene: {"ok":true,"title":...,"layerCount":...} atau {"ok":false,"error":...}. */
    fun parseSummary(xml: String): String? {
        if (!isAvailable || xml.length > MAX_XML_CHARS) return null
        return runCatching { nativeParseSummary(xml) }.getOrNull()
    }

    /** JSON daftar masalah scene: {"ok":true,"issues":[{severity,code,layerId,message}]}. */
    fun validate(xml: String): String? {
        if (!isAvailable || xml.length > MAX_XML_CHARS) return null
        return runCatching { nativeValidate(xml) }.getOrNull()
    }

    /** Nilai easing 0..1 (bisa overshoot), null kalau spec tidak valid / Rust tidak ada. */
    fun evalEasing(spec: String, t: Float): Float? {
        if (!isAvailable) return null
        val v = runCatching { nativeEvalEasing(spec, t.coerceIn(0f, 1f)) }.getOrNull() ?: return null
        return if (v.isNaN()) null else v
    }

    /**
     * JSON budget cache dari total RAM perangkat, mis.
     * {"textureBytes":...,"mediaBytes":...,"sceneBytes":...,"effectPackBytes":...,"totalBytes":...}
     * Ambil totalRamMb dari ActivityManager.MemoryInfo.totalMem / (1024*1024),
     * lowRamDevice dari ActivityManager.isLowRamDevice.
     */
    fun cacheBudgetJson(totalRamMb: Long, lowRamDevice: Boolean): String? {
        if (!isAvailable) return null
        return runCatching { nativeCacheBudgetJson(totalRamMb, lowRamDevice) }.getOrNull()
    }

    /**
     * Dekripsi effect-pack (AES-256-GCM, packId terikat sebagai AAD).
     * [key] harus 32 byte dan berasal dari runtime (bukan hardcode);
     * array pemanggil tidak diubah. Null = format/kunci/integritas gagal.
     */
    fun decryptPack(key: ByteArray, packId: String, data: ByteArray): ByteArray? {
        if (!isAvailable || key.size != 32 || data.isEmpty()) return null
        return runCatching { nativeDecryptPack(key, packId, data) }.getOrNull()
    }

    /** Verifikasi HMAC-SHA256 (constant-time di sisi Rust). */
    fun verifyHmac(key: ByteArray, data: ByteArray, expected: ByteArray): Boolean {
        if (!isAvailable || key.isEmpty() || expected.size != 32) return false
        return runCatching { nativeVerifyHmac(key, data, expected) }.getOrDefault(false)
    }
}
