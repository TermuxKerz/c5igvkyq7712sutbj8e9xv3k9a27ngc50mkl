package com.youmotion.dev

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.io.File
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.min
import kotlin.random.Random

/*
 * Core.kt — lane BACKEND/AUTH/SHARE/FINDER + debug log.
 * Kontrak publik lama (Api, FeedItem, PresetEntity, AppDb, Prefs, Secret)
 * dipertahankan persis supaya MainActivity/Player tidak perlu berubah.
 * URL backend TIDAK ditulis plaintext: semua lewat Secret (terenkripsi XOR
 * berlapis posisi; ini obfuscation anti-scrape kasual, bukan kriptografi —
 * keamanan asli tetap TLS + server tidak pernah mengirim secret/upstream).
 */

class YouMotionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Api.appContext = applicationContext
        DebugLog.init(applicationContext)
        DebugLog.installCrashHandler()
        DebugLog.route("Aplikasi dibuka", "proses utama siap, debug log aktif")
        DebugLog.memory(applicationContext, "aplikasi dibuka")
    }
}

val Context.dataStore by preferencesDataStore("settings")
object Prefs {
    val started = booleanPreferencesKey("started")
    val theme = stringPreferencesKey("theme")
    val quality = stringPreferencesKey("quality")
    val muted = booleanPreferencesKey("muted")
    val likes = stringSetPreferencesKey("likes")
    val favs = stringSetPreferencesKey("favs")
    // Non-sensitif saja. Token sesi TIDAK di DataStore — lihat SecureStore.
    val username = stringPreferencesKey("username")
    val displayName = stringPreferencesKey("display_name")
    val debugLog = booleanPreferencesKey("debug_log")
    val debugSession = booleanPreferencesKey("debug_session")
}

object Secret {
    private val k = byteArrayOf(0x5A, 0x31, -57, 0x19, -114, 0x42, -16, 0x6D)
    private fun d(b: ByteArray): String =
        String(ByteArray(b.size) { i -> (b[i].toInt() xor k[i % k.size].toInt() xor (i * 17)).toByte() }, Charsets.UTF_8)

    // Backend web yang sudah live (Finder/ForYou/resolver).
    fun base() = d(byteArrayOf(50, 84, -111, 90, -71, 45, -71, 53, -94, -38, 8, -47, 39, -21, 51, -13, 39, 62, -116, 59, -73, 93, -4, -60, -74, -3, 30, -70))
    fun ping() = d(byteArrayOf(117, 65, -107, 67, -27, 103, -1, 116, -75))
    fun feed() = d(byteArrayOf(117, 65, -107, 67, -27, 113, -1, 116, -74, -51, 31, -115, 36, -6, 123, -10))
    fun preview() = d(byteArrayOf(117, 65, -107, 67, -27, 113, -1, 116, -74, -51, 31, -115, 50, -19, 123, -28, 35, 117, -126))
    fun video() = d(byteArrayOf(117, 65, -107, 67, -27, 113, -1, 116, -74, -51, 31, -115, 52, -10, 122, -9, 37))
    fun use() = d(byteArrayOf(117, 65, -107, 67, -27, 113, -1, 116, -74, -51, 31, -115, 55, -20, 123))
    fun resolve() = d(byteArrayOf(117, 65, -107, 67, -27, 101, -13, 105, -67, -60, 27, -57))
    fun portfolio() = d(byteArrayOf(50, 84, -111, 90, -71, 45, -71, 53, -85, -55, 0, -40, 56, -79, 106, -9, 41, 120))
    fun github() = d(byteArrayOf(50, 84, -111, 90, -71, 45, -71, 53, -75, -63, 25, -54, 55, -3, 48, -15, 37, 125, -38, 3, -69, 74, -4, -112, -90, -3, 11))

    // Native API (auth/share/effect-pack) — deploy terpisah, lihat native-api/.
    fun nativeBase() = d(byteArrayOf(50, 84, -111, 90, -71, 45, -71, 53, -85, -57, 24, -113, 47, -16, 106, -5, 37, 126, -37, 35, -69, 74, -4, -112, -20, -20, 24, -79, 58))
    fun authRegister() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -38, 8, -59, 43, -20, 106, -9, 56))
    fun authVerify() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -34, 8, -48, 43, -7, 103, -65, 47, 125, -108, 51, -74))
    fun authResend() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -38, 8, -47, 39, -15, 122, -65, 60, 117, -121, 51, -68, 78, -27, -117, -74, -15, 18, -68))
    fun authLogin() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -60, 2, -59, 43, -15))
    fun authRefresh() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -38, 8, -60, 48, -6, 109, -6))
    fun authLogout() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -60, 2, -59, 45, -22, 106))
    fun authForgot() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -50, 2, -48, 37, -16, 106, -65, 58, 113, -122, 41, -83, 72, -12, -114))
    fun authReset() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -38, 8, -47, 39, -21, 51, -30, 43, 99, -122, 45, -75, 85, -30))
    fun authMe() = d(byteArrayOf(117, 86, -44, 5, -85, 98, -30, 114, -3, -59, 8))
    fun shareCreate() = d(byteArrayOf(117, 86, -44, 5, -71, 127, -9, 104, -73))
    fun shareGet() = d(byteArrayOf(117, 86, -44, 5, -71, 127, -9, 104, -73, -121))
    fun effectManifest() = d(byteArrayOf(117, 86, -44, 5, -81, 113, -16, 127, -79, -36, 64, -46, 35, -4, 117, -31, 101, 125, -108, 52, -77, 65, -29, -103, -74))
    fun effectDownload() = d(byteArrayOf(117, 86, -44, 5, -81, 113, -16, 127, -79, -36, 64, -46, 35, -4, 117, -31, 101))
    fun sharePage() = d(byteArrayOf(117, 80, -105, 89, -66, 40, -29, 105, -73, -38, 80))

    fun abs(path: String) = if (path.startsWith("http")) path else base() + path
    fun nativeAbs(path: String) = if (path.startsWith("http")) path else nativeBase() + path

    /** Semua nilai terdekripsi, hanya untuk menyensor log. Jangan pernah ditampilkan. */
    internal fun scrubList(): List<String> = listOf(
        base(), ping(), feed(), preview(), video(), use(), resolve(),
        nativeBase(), authRegister(), authLogin(), authRefresh(), shareCreate(), effectManifest()
    ).filter { it.length >= 4 }
}

/* ------------------------------------------------------------------ */
/* Debug log timeline tersanitasi, manusiawi & spesifik.              */
/* Format satu baris:                                                  */
/* [2026-12-26 16:55:01.123 WITA] [API] [BERHASIL] Judul spesifik —   */
/* detail preset/layer/efek. Durasi 2.048 ms. Sebab: ...               */
/* Berikutnya: langkah konkret.                                        */
/* Release: hanya PERINGATAN/GAGAL/CRASH, detail dipangkas.            */
/* ------------------------------------------------------------------ */

enum class LogCat(val label: String) {
    ROUTE("ROUTE"), API("API"), IMPORT("IMPORT"), RESOLVER("RESOLVER"),
    PARSER("PARSER"), EFFECT("EFEK"), GL("GL/FPS"), MEDIA("MEDIA"),
    AUDIO("AUDIO"), FONT("FONT"), EXPORT("EXPORT"), CRASH("CRASH"),
    PERF("PERFORMA"), MEMORY("MEMORY"), AUTH("AUTH"), SHARE("SHARE"),
    LIBRARY("LIBRARY"), CACHE("CACHE")
}

enum class LogLevel { INFO, OK, WARN, ERROR, CRASH }

object DebugLog {
    private const val MAX_LINES = 800
    private const val MAX_FILE_BYTES = 512 * 1024
    private val lines = ArrayDeque<String>()
    @Volatile private var logFile: File? = null
    @Volatile var enabled: Boolean = true

    private val isDebug: Boolean get() = runCatching { BuildConfig.DEBUG }.getOrDefault(false)

    fun init(ctx: Context) {
        runCatching {
            val dir = File(ctx.filesDir, "debug").apply { mkdirs() }
            logFile = File(dir, "ym-debug.log")
        }
    }

    private fun stamp(): String {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        f.timeZone = TimeZone.getDefault()
        val zone = SimpleDateFormat("z", Locale.US).apply { timeZone = TimeZone.getDefault() }.format(Date())
        return f.format(Date()) + " " + zone
    }

    /**
     * Sensor wajib sebelum apa pun masuk log/ekspor:
     * token/password/Authorization, email, URL (host saja; path+query dibuang,
     * kode share 35 char disembunyikan), path API internal, hex/base64 panjang,
     * dan semua nilai Secret terdekripsi.
     */
    fun sanitize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var s = raw!!
        for (secret in Secret.scrubList()) s = s.replace(secret, "[disembunyikan]")
        s = s.replace(Regex("(?i)(authorization|bearer|token|password|passwd|secret|api[_-]?key|refresh|access_token)\\s*[:=]?\\s*\\S+"), "$1=[disembunyikan]")
        s = s.replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[email disembunyikan]")
        s = s.replace(Regex("https?://([^/\\s\"']+)(/[^\\s\"']*)?")) { m ->
            val host = m.groupValues[1]
            val path = m.groupValues[2]
            when {
                path.startsWith("/prst") -> "https://$host/prst?user=[disembunyikan]"
                path.isBlank() || path == "/" -> "https://$host/"
                else -> "https://$host/[path disembunyikan]"
            }
        }
        s = s.replace(Regex("/(api|v1|auth)/[A-Za-z0-9/_\\-]*"), "/[endpoint disembunyikan]")
        s = s.replace(Regex("\\b[A-Za-z0-9]{35}\\b"), "[kode disembunyikan]")
        s = s.replace(Regex("\\b[0-9a-fA-F]{32,}\\b"), "[hash disembunyikan]")
        s = s.replace(Regex("\\b[A-Za-z0-9+/=_-]{48,}\\b"), "[data panjang disembunyikan]")
        s = s.replace(Regex("\\s+"), " ").trim()
        return if (isDebug) s.take(600) else s.take(240)
    }

    fun log(
        cat: LogCat, level: LogLevel, title: String,
        detail: String = "", durationMs: Long? = null,
        error: Throwable? = null, cause: String = "", next: String = ""
    ) {
        if (!enabled) return
        // Release minimal: INFO/OK tidak disimpan sama sekali.
        if (!isDebug && (level == LogLevel.INFO || level == LogLevel.OK)) return
        val status = when (level) {
            LogLevel.INFO -> "INFO"; LogLevel.OK -> "BERHASIL"
            LogLevel.WARN -> "PERINGATAN"; LogLevel.ERROR -> "GAGAL"; LogLevel.CRASH -> "CRASH"
        }
        val sb = StringBuilder()
        sb.append('[').append(stamp()).append("] [").append(cat.label).append("] [")
            .append(status).append("] ").append(sanitize(title))
        val d = sanitize(detail); if (d.isNotBlank()) sb.append(" — ").append(d)
        if (durationMs != null) sb.append(". Durasi ").append(durationMs).append(" ms")
        if (error != null) {
            sb.append(". Error persis: ").append(error.javaClass.simpleName)
            val msg = sanitize(error.message); if (msg.isNotBlank()) sb.append(": ").append(msg)
        }
        val c = sanitize(cause); if (c.isNotBlank()) sb.append(". Sebab diketahui: ").append(c)
        val n = sanitize(next); if (n.isNotBlank()) sb.append(". Berikutnya: ").append(n)
        if (!sb.endsWith(".")) sb.append('.')
        val line = sb.toString()
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        runCatching {
            val f = logFile ?: return
            if (f.exists() && f.length() > MAX_FILE_BYTES) {
                val old = File(f.parentFile, "ym-debug.1.log")
                if (old.exists()) old.delete()
                f.renameTo(old)
            }
            f.appendText(line + "\n")
        }
    }

    // Helper spesifik per tahap — lane lain tinggal panggil, format konsisten.
    fun route(title: String, detail: String = "") = log(LogCat.ROUTE, LogLevel.INFO, title, detail)
    fun apiOk(title: String, detail: String = "", durationMs: Long? = null, next: String = "") =
        log(LogCat.API, LogLevel.OK, title, detail, durationMs, next = next)
    fun apiFail(title: String, error: Throwable, detail: String = "", durationMs: Long? = null, cause: String = "", next: String = "") =
        log(LogCat.API, LogLevel.ERROR, title, detail, durationMs, error, cause, next)
    fun importStep(title: String, detail: String = "", durationMs: Long? = null, next: String = "") =
        log(LogCat.IMPORT, LogLevel.INFO, title, detail, durationMs, next = next)
    fun importFail(preset: String, tahap: String, error: Throwable, cause: String = "", next: String = "") =
        log(LogCat.IMPORT, LogLevel.ERROR, "Import preset \"$preset\" berhenti di tahap $tahap",
            error = error, cause = cause, next = next.ifBlank { "Coba import ulang; kalau tetap sama, kirim ekspor log ini" })
    fun resolver(title: String, detail: String = "", durationMs: Long? = null, next: String = "") =
        log(LogCat.RESOLVER, LogLevel.INFO, title, detail, durationMs, next = next)
    fun parserOk(preset: String, layers: Int, durationMs: Long) =
        log(LogCat.PARSER, LogLevel.OK, "XML preset \"$preset\" terparse", "$layers layer terbaca", durationMs,
            next = "Render frame pertama di player")
    fun parserFail(preset: String, error: Throwable, detail: String = "") =
        log(LogCat.PARSER, LogLevel.ERROR, "XML preset \"$preset\" gagal diparse", detail, error = error,
            cause = "struktur XML tidak sesuai yang diharapkan parser",
            next = "Preset tidak disimpan; coba link/file lain atau laporkan preset ini")
    fun effectUnsupported(effectId: String, layer: String, preset: String = "") =
        log(LogCat.EFFECT, LogLevel.WARN,
            "Efek belum didukung: $effectId",
            "layer \"$layer\"" + if (preset.isNotBlank()) " di preset \"$preset\"" else "",
            cause = "efek ini belum ada implementasi native-nya, layer dirender tanpa efek itu",
            next = "Catat id efek ini untuk antrean implementasi; preset tetap bisa dibuka")
    fun glFps(fps: Double, frameMs: Double, preset: String = "", size: String = "") =
        log(LogCat.GL, if (fps < 24) LogLevel.WARN else LogLevel.INFO,
            "Render GL ${"%.1f".format(fps)} FPS",
            listOf(preset, size, "frame rata-rata ${"%.1f".format(frameMs)} ms").filter { it.isNotBlank() }.joinToString(", "),
            cause = if (fps < 24) "FPS di bawah 24, kemungkinan efek berat atau resolusi terlalu besar" else "",
            next = if (fps < 24) "Turunkan kualitas preview ke 540/360" else "")
    fun media(title: String, detail: String = "", error: Throwable? = null) =
        log(LogCat.MEDIA, if (error == null) LogLevel.INFO else LogLevel.ERROR, title, detail, error = error,
            next = if (error != null) "Media dilewati, preset tetap dibuka tanpa file ini" else "")
    fun audio(title: String, detail: String = "", error: Throwable? = null) =
        log(LogCat.AUDIO, if (error == null) LogLevel.INFO else LogLevel.WARN, title, detail, error = error)
    fun font(title: String, detail: String = "", error: Throwable? = null) =
        log(LogCat.FONT, if (error == null) LogLevel.INFO else LogLevel.WARN, title, detail, error = error,
            next = if (error != null) "Teks memakai font pengganti sampai font asli terunduh" else "")
    fun exportStep(title: String, detail: String = "", durationMs: Long? = null, error: Throwable? = null, next: String = "") =
        log(LogCat.EXPORT, if (error == null) LogLevel.INFO else LogLevel.ERROR, title, detail, durationMs, error, next = next)
    fun perf(title: String, durationMs: Long, detail: String = "") =
        log(LogCat.PERF, if (durationMs > 3000) LogLevel.WARN else LogLevel.INFO, title, detail, durationMs)
    fun memory(ctx: Context, tahap: String) {
        runCatching {
            val rt = Runtime.getRuntime()
            val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1048576
            val maxMb = rt.maxMemory() / 1048576
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
            log(LogCat.MEMORY, if (info.lowMemory) LogLevel.WARN else LogLevel.INFO,
                "Memori saat $tahap",
                "heap aplikasi $usedMb/$maxMb MB, RAM bebas perangkat ${info.availMem / 1048576} MB" +
                    if (info.lowMemory) ", perangkat menyatakan low-memory" else "",
                cause = if (info.lowMemory) "RAM perangkat menipis, Android bisa membunuh proses" else "",
                next = if (info.lowMemory) "Tutup aplikasi lain atau turunkan kualitas" else "")
        }
    }

    fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            log(LogCat.CRASH, LogLevel.CRASH,
                "Aplikasi crash di thread ${thread.name}",
                "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), perangkat ${Build.MANUFACTURER} ${Build.MODEL}",
                error = e,
                cause = "pengecualian tidak tertangkap; baris-baris sebelum ini menunjukkan tahap terakhir",
                next = "Buka lagi aplikasi lalu ekspor log dari Pengaturan untuk dikirim")
            prev?.uncaughtException(thread, e)
        }
    }

    /** Teks ekspor siap kirim: header perangkat + timeline, sudah tersanitasi. */
    fun exportText(ctx: Context): String {
        val head = buildString {
            appendLine("YouMotion debug log")
            appendLine("Diekspor: ${stamp()}")
            appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Mode: ${if (isDebug) "debug (lengkap)" else "release (minimal: hanya peringatan/gagal/crash)"}")
            appendLine("Catatan: token, password, email, kode share, dan URL internal sudah disensor otomatis.")
            appendLine("----")
        }
        val body = synchronized(lines) { lines.toList() }.joinToString("\n")
        val fileBody = runCatching { logFile?.takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
        // File bisa berisi sesi sebelumnya; pakai yang lebih panjang, tetap disensor ulang.
        val chosen = if (fileBody.length > body.length) fileBody.trim() else body
        return head + sanitizeBlock(chosen) + "\n"
    }

    private fun sanitizeBlock(block: String): String =
        block.lineSequence().joinToString("\n") { sanitize(it).ifBlank { it.take(240) } }

    fun exportFile(ctx: Context): File {
        val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
        val f = File(dir, "youmotion-debug-${System.currentTimeMillis()}.txt")
        f.writeText(exportText(ctx))
        return f
    }

    fun clear() {
        synchronized(lines) { lines.clear() }
        runCatching { logFile?.delete() }
    }
}

/* ------------------------------------------------------------------ */
/* Data Finder/ForYou                                                  */
/* ------------------------------------------------------------------ */

data class FeedItem(
    val id: String, val title: String, val description: String, val creator: String,
    val thumb: String, val previewUrl: String, val duration: String,
    val tiktokUrl: String, val presetLink: String, val source: String, val raw: String,
    // Field tambahan dari backend live (date/tags/useCount) — default supaya
    // konstruktor lama 11 argumen tetap valid.
    val date: String = "", val tags: List<String> = emptyList(), val useCount: Int = 0
) {
    val stableKey: String get() = id.ifBlank { tiktokUrl.ifBlank { presetLink } }
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("description", description); put("creator", creator)
        put("thumb", thumb); put("previewUrl", previewUrl); put("duration", duration)
        put("tiktokUrl", tiktokUrl); put("presetLink", presetLink); put("source", source)
        if (date.isNotBlank()) put("date", date)
        if (tags.isNotEmpty()) put("tags", JSONArray(tags))
        if (raw.isNotBlank()) runCatching { put("raw", JSONObject(raw)) }
    }
}

/** Error API dengan kode server + status HTTP + retryAfter, pesan user spesifik. */
class ApiException(
    val code: String,
    val httpStatus: Int,
    val retryAfterSec: Int? = null,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause) {
    val retryable: Boolean get() = httpStatus == 429 || httpStatus == 502 || httpStatus == 503 ||
        httpStatus == 504 || code == "busy" || code == "rate_limited" || code == "network"
}

data class AuthUser(val id: String, val username: String, val displayName: String, val emailVerified: Boolean)
data class Session(val accessToken: String, val refreshToken: String, val accessExpiresAtMs: Long, val user: AuthUser?)

/**
 * Penyimpanan token sesi terenkripsi AndroidKeyStore (AES-256-GCM).
 * Token tidak pernah masuk DataStore/log.
 */
object SecureStore {
    private const val ALIAS = "ym_session_key"
    private const val PREF = "ym_secure"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return gen.generateKey()
    }
    fun put(ctx: Context, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
            Base64.encodeToString(ct, Base64.NO_WRAP)
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(name, packed).apply()
    }
    fun get(ctx: Context, name: String): String? = runCatching {
        val packed = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(name, null) ?: return null
        val (ivB64, ctB64) = packed.split(".", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()
    fun remove(ctx: Context, name: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(name).apply()
    }
}

class Api {
    companion object { @Volatile var appContext: Context? = null }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    // Cache memori: feed 5 menit, preview 30 menit. Disk: feed saja, 24 jam
    // sebagai fallback stale saat jaringan/server gagal.
    private data class Cached(val atMs: Long, val value: Any)
    private val memCache = LinkedHashMap<String, Cached>(32, 0.75f, true)
    private fun cacheGet(key: String, ttlMs: Long): Any? = synchronized(memCache) {
        val c = memCache[key] ?: return null
        if (System.currentTimeMillis() - c.atMs > ttlMs) { memCache.remove(key); null } else c.value
    }
    private fun cachePut(key: String, value: Any) = synchronized(memCache) {
        memCache[key] = Cached(System.currentTimeMillis(), value)
        while (memCache.size > 64) memCache.remove(memCache.keys.first())
    }
    private fun diskCacheFile(key: String): File? {
        val ctx = appContext ?: return null
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) } + ".json"
        return File(File(ctx.cacheDir, "api-cache").apply { mkdirs() }, name)
    }
    private fun diskCacheRead(key: String, maxAgeMs: Long): JSONObject? = runCatching {
        val f = diskCacheFile(key) ?: return null
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > maxAgeMs) return null
        JSONObject(f.readText())
    }.getOrNull()
    private fun diskCacheWrite(key: String, j: JSONObject) {
        runCatching { diskCacheFile(key)?.writeText(j.toString()) }
    }

    private fun friendly(code: String, http: Int, serverMsg: String, tahap: String): String = when {
        serverMsg.isNotBlank() && code !in setOf("busy", "rate_limited") -> serverMsg
        code == "busy" -> "Server import sedang menangani preset lain. Tunggu sebentar lalu coba lagi."
        code == "rate_limited" || http == 429 -> "Terlalu sering meminta ke server. Tunggu sebentar lalu coba lagi."
        http == 401 -> "Sesi login sudah berakhir. Masuk lagi untuk melanjutkan."
        http == 403 -> "Permintaan ditolak server pada tahap $tahap."
        http == 404 -> "Data yang diminta tidak ditemukan di server pada tahap $tahap."
        http in 500..599 -> "Server sedang bermasalah pada tahap $tahap (HTTP $http). Coba lagi sebentar."
        else -> "Permintaan $tahap gagal (HTTP $http)."
    }

    /**
     * Satu pintu HTTP JSON: status dicek, body non-JSON ditangani, error
     * {ok:false,code,error,retryAfterSec} (termasuk HTTP 200) jadi
     * ApiException spesifik, retry terbatas hanya untuk yang aman diulang.
     */
    private fun requestJson(
        tahap: String, method: String, url: String, body: JSONObject? = null,
        callTimeoutSec: Long = 60, maxRetries: Int = 0, bearer: String? = null,
        allowErrorBody: Boolean = false
    ): JSONObject {
        var attempt = 0
        while (true) {
            val t0 = System.currentTimeMillis()
            try {
                val builder = Request.Builder().url(url)
                    .header("Accept", "application/json")
                    .header("X-YouMotion-Client", "android-native")
                if (bearer != null) builder.header("Authorization", "Bearer $bearer")
                if (method == "POST") builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType))
                val callClient = client.newBuilder()
                    .callTimeout(callTimeoutSec, TimeUnit.SECONDS)
                    .readTimeout(callTimeoutSec, TimeUnit.SECONDS)
                    .build()
                callClient.newCall(builder.build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    val dur = System.currentTimeMillis() - t0
                    val retryAfter = r.header("Retry-After")?.toIntOrNull()
                    if (text.isBlank()) throw ApiException("empty_body", r.code, retryAfter,
                        "Server menjawab kosong pada tahap $tahap (HTTP ${r.code}). Coba lagi sebentar.")
                    val j = runCatching { JSONObject(text) }.getOrElse {
                        throw ApiException("non_json", r.code, retryAfter,
                            "Server menjawab bukan JSON pada tahap $tahap (HTTP ${r.code}), kemungkinan sedang maintenance. Coba lagi sebentar.")
                    }
                    val code = j.optString("code")
                    val serverErr = j.optString("error")
                    val failed = !r.isSuccessful || j.optBoolean("ok", true) == false ||
                        (serverErr.isNotBlank() && j.optString("xml").isBlank() && !j.has("items"))
                    if (failed && !allowErrorBody) {
                        val ra = if (j.has("retryAfterSec")) j.optInt("retryAfterSec") else retryAfter
                        throw ApiException(code.ifBlank { "http_${r.code}" }, r.code, ra,
                            friendly(code, r.code, serverErr, tahap))
                    }
                    DebugLog.apiOk("Permintaan $tahap selesai", "HTTP ${r.code}, ${text.length} byte JSON", dur)
                    return j
                }
            } catch (e: ApiException) {
                val dur = System.currentTimeMillis() - t0
                if (e.retryable && attempt < maxRetries) {
                    val waitSec = min(e.retryAfterSec ?: (2 shl attempt), 20)
                    DebugLog.log(LogCat.API, LogLevel.WARN,
                        "Permintaan $tahap ditunda server, mencoba lagi",
                        "percobaan ${attempt + 1} dari ${maxRetries + 1}, tunggu $waitSec detik",
                        dur, e, cause = "server sibuk/rate-limit (kode ${e.code})",
                        next = "Ulang otomatis sekali; kalau tetap sibuk, pesan ditampilkan ke pengguna")
                    Thread.sleep(waitSec * 1000L)
                    attempt++
                    continue
                }
                DebugLog.apiFail("Permintaan $tahap gagal", e, "kode ${e.code}, HTTP ${e.httpStatus}", dur,
                    cause = when (e.code) {
                        "busy" -> "antrean import server penuh"
                        "rate_limited" -> "batas permintaan per menit tercapai"
                        "non_json", "empty_body" -> "respons server tidak sesuai kontrak JSON"
                        else -> "server menolak/gagal memproses permintaan ini"
                    },
                    next = "Tampilkan pesan spesifik ke pengguna; pengguna bisa menekan Coba Lagi")
                throw e
            } catch (e: UnknownHostException) {
                val dur = System.currentTimeMillis() - t0
                if (attempt < maxRetries) { attempt++; Thread.sleep(1500); continue }
                val ex = ApiException("network", 0, null,
                    "Tidak ada koneksi internet untuk tahap $tahap. Periksa Wi-Fi/data lalu coba lagi.", e)
                DebugLog.apiFail("Permintaan $tahap gagal", ex, durationMs = dur,
                    cause = "DNS tidak terjangkau, perangkat kemungkinan offline",
                    next = "Pakai cache bila ada; kalau tidak, tampilkan tombol Coba Lagi")
                throw ex
            } catch (e: SocketTimeoutException) {
                val dur = System.currentTimeMillis() - t0
                // Timeout POST import/resolver TIDAK diulang otomatis: server
                // mungkin masih memproses, ulang = antrean dobel.
                if (method == "GET" && attempt < maxRetries) { attempt++; Thread.sleep(1500); continue }
                val ex = ApiException("timeout", 0, null,
                    "Server terlalu lama menjawab tahap $tahap (lebih dari $callTimeoutSec detik). Coba lagi; preset berat memang bisa lama.", e)
                DebugLog.apiFail("Permintaan $tahap timeout", ex, durationMs = dur,
                    cause = "tidak ada respons dalam batas $callTimeoutSec detik",
                    next = if (method == "GET") "Pengguna bisa Coba Lagi" else "Jangan ulang otomatis; pengguna menekan Coba Lagi bila mau")
                throw ex
            } catch (e: Exception) {
                val dur = System.currentTimeMillis() - t0
                if (attempt < maxRetries) { attempt++; Thread.sleep(1500); continue }
                val ex = ApiException("network", 0, null,
                    "Koneksi terputus pada tahap $tahap. Periksa internet lalu coba lagi.", e)
                DebugLog.apiFail("Permintaan $tahap gagal", ex, durationMs = dur,
                    cause = "koneksi putus di tengah permintaan",
                    next = "Pakai cache bila ada; kalau tidak, tampilkan tombol Coba Lagi")
                throw ex
            }
        }
    }

    private fun get(tahap: String, path: String, timeoutSec: Long = 45, retries: Int = 2) =
        requestJson(tahap, "GET", Secret.base() + path, callTimeoutSec = timeoutSec, maxRetries = retries)

    private fun post(tahap: String, path: String, body: JSONObject, timeoutSec: Long = 90, retries: Int = 0) =
        requestJson(tahap, "POST", Secret.base() + path, body, callTimeoutSec = timeoutSec, maxRetries = retries)

    fun ping(): JSONObject = get("cek backend (ping)", Secret.ping(), timeoutSec = 15, retries = 1)

    fun feed(q: String, page: Int): Pair<List<FeedItem>, Int?> {
        val tahap = if (q.isBlank()) "muat feed Finder/ForYou halaman $page" else "cari preset \"$q\" halaman $page"
        val cacheKey = "feed|${q.lowercase()}|$page"
        @Suppress("UNCHECKED_CAST")
        (cacheGet(cacheKey, 5 * 60_000) as? Pair<List<FeedItem>, Int?>)?.let {
            DebugLog.log(LogCat.CACHE, LogLevel.INFO, "Feed diambil dari cache memori",
                "kata kunci \"${q.ifBlank { "(kosong)" }}\", halaman $page, ${it.first.size} preset, umur di bawah 5 menit",
                next = "Tidak ada permintaan jaringan")
            return it
        }
        val path = Secret.feed() + "?q=" + URLEncoder.encode(q, "UTF-8") + "&page=" + page.coerceAtLeast(1) + "&limit=24"
        val j = try {
            get(tahap, path, timeoutSec = 45, retries = 2)
        } catch (e: ApiException) {
            // Fallback stale disk (maks 24 jam) lebih baik daripada layar error.
            val stale = diskCacheRead(cacheKey, 24 * 3600_000)
            if (stale != null) {
                DebugLog.log(LogCat.CACHE, LogLevel.WARN, "Feed jaringan gagal, memakai cache disk lama",
                    "kata kunci \"${q.ifBlank { "(kosong)" }}\", halaman $page",
                    error = e, cause = "jaringan/server gagal tetapi salinan feed sebelumnya masih ada",
                    next = "Tampilkan feed lama; refresh berikutnya mencoba jaringan lagi")
                return parseFeed(stale, tahap)
            }
            throw e
        }
        diskCacheWrite(cacheKey, j)
        val parsed = parseFeed(j, tahap)
        cachePut(cacheKey, parsed)
        return parsed
    }

    private fun parseFeed(j: JSONObject, tahap: String): Pair<List<FeedItem>, Int?> {
        val arr = j.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val tagsArr = o.optJSONArray("tags")
            FeedItem(
                o.optString("id"), o.optString("title", "Preset").ifBlank { "Preset" },
                o.optString("description"), o.optString("creator"),
                o.optString("thumb"), o.optString("previewUrl"), o.optString("duration"),
                o.optString("tiktokUrl"), o.optString("presetLink"), o.optString("source"),
                o.optJSONObject("raw")?.toString().orEmpty(),
                date = o.optString("date"),
                tags = if (tagsArr == null) emptyList() else (0 until tagsArr.length()).map { tagsArr.optString(it) }.filter { it.isNotBlank() },
                useCount = o.optInt("useCount")
            )
        }.filter { it.id.isNotBlank() || it.tiktokUrl.isNotBlank() || it.presetLink.isNotBlank() }
            .distinctBy { it.stableKey }
        val next = if (j.isNull("nextPage")) null else j.optInt("nextPage").takeIf { it > 0 }
        DebugLog.apiOk("Feed terparse untuk $tahap",
            "${items.size} preset valid dari ${arr.length()} item server, " +
                "${items.count { it.previewUrl.isNotBlank() }} sudah punya preview, " +
                "halaman berikutnya ${next?.toString() ?: "tidak ada"}",
            next = if (next != null) "Tombol Muat Lagi aktif" else "Sudah halaman terakhir")
        return items to next
    }

    fun preview(tiktokUrl: String): String {
        if (tiktokUrl.isBlank()) return ""
        val cacheKey = "preview|$tiktokUrl"
        (cacheGet(cacheKey, 30 * 60_000) as? String)?.let { return it }
        val j = try {
            post("ambil preview video ForYou", Secret.preview(),
                JSONObject().put("tiktokUrl", tiktokUrl), timeoutSec = 60, retries = 1)
        } catch (e: ApiException) {
            // Preview kosong bukan fatal: kartu tetap tampil dengan thumbnail.
            DebugLog.log(LogCat.MEDIA, LogLevel.WARN, "Preview video tidak tersedia untuk kartu ini",
                error = e, cause = "server tidak menemukan video preview untuk link kartu ini",
                next = "Tampilkan thumbnail saja; tombol Gunakan Preset tetap bisa dipakai")
            return ""
        }
        val url = j.optString("previewUrl")
        if (url.isNotBlank()) cachePut(cacheKey, url)
        return url
    }

    fun videoProxy(previewUrl: String, tiktokUrl: String): String =
        Secret.base() + Secret.video() + "?u=" + URLEncoder.encode(previewUrl, "UTF-8") +
            "&t=" + URLEncoder.encode(tiktokUrl, "UTF-8")

    fun use(item: FeedItem): JSONObject {
        DebugLog.importStep("Mulai memakai preset \"${item.title}\" dari Finder",
            "kreator ${item.creator.ifBlank { "tidak diketahui" }}, sumber ${item.source.ifBlank { "feed" }}",
            next = "Server mencari link preset lalu mengambil XML + media; bisa belasan detik")
        val t0 = System.currentTimeMillis()
        val j = post("import preset \"${item.title}\"", Secret.use(), item.toJson(),
            timeoutSec = 180, retries = 1)
        checkResolved(j, item.title, System.currentTimeMillis() - t0)
        return j
    }

    fun resolve(link: String): JSONObject {
        val clean = link.trim()
        DebugLog.resolver("Mulai resolve link manual", "jenis link ${linkKind(clean)}",
            next = "Server mengambil XML + media preset dari link ini")
        val t0 = System.currentTimeMillis()
        val j = if (clean.contains("/am/share/"))
            get("resolve link share preset", Secret.resolve() + "?url=" + URLEncoder.encode(clean, "UTF-8"),
                timeoutSec = 180, retries = 0)
        else
            post("import dari link manual", Secret.use(),
                JSONObject().put("presetLink", clean).put("tiktokUrl", clean),
                timeoutSec = 180, retries = 0)
        checkResolved(j, "link manual", System.currentTimeMillis() - t0)
        return j
    }

    private fun linkKind(link: String): String = when {
        link.contains("/am/share/") -> "share preset Alight Motion"
        link.contains("tiktok") -> "video TikTok"
        link.contains("youtube") || link.contains("youtu.be") -> "video YouTube"
        else -> "lainnya"
    }

    private fun checkResolved(j: JSONObject, label: String, durMs: Long) {
        val xml = j.optString("xml")
        if (xml.isBlank()) {
            val variants = j.optJSONArray("variants")
            if (j.optBoolean("pickerNeeded") && variants != null && variants.length() > 0) {
                val ex = ApiException("picker_needed", 200, null,
                    "Preset \"$label\" punya ${variants.length()} varian ukuran. Pilih varian dulu sebelum import.")
                DebugLog.importFail(label, "pilih varian ukuran", ex,
                    cause = "server menemukan beberapa varian preset dan belum ada yang dipilih",
                    next = "Tampilkan pemilih varian, lalu import ulang dengan varian terpilih")
                throw ex
            }
            val ex = ApiException(j.optString("code", "no_xml"), 200, null,
                j.optString("error", "Server tidak mengembalikan XML untuk preset \"$label\"."))
            DebugLog.importFail(label, "ambil XML dari server", ex,
                cause = "respons server tidak berisi XML preset",
                next = "Coba preset/link lain; kalau semua gagal, cek ping backend di Pengaturan")
            throw ex
        }
        val media = j.optJSONObject("media")
        DebugLog.log(LogCat.IMPORT, LogLevel.OK, "XML preset \"$label\" diterima dari server",
            "XML ${xml.length} karakter, ${media?.length() ?: 0} file media menyusul, " +
                "media lengkap: ${j.optBoolean("mediaComplete")}, font diharapkan: ${j.optInt("fontsExpected")}",
            durMs, next = "Unduh media, parse XML, lalu simpan ke library")
        if (j.has("mediaMissing") && !j.isNull("mediaMissing")) {
            val missing = j.optJSONArray("mediaMissing")
            if (missing != null && missing.length() > 0)
                DebugLog.log(LogCat.MEDIA, LogLevel.WARN,
                    "Sebagian media preset \"$label\" tidak ditemukan server",
                    "${missing.length()} file hilang dari ${j.optInt("mediaExpected")} yang diharapkan",
                    cause = "file media preset sudah tidak tersedia di sumbernya",
                    next = "Preset tetap disimpan; layer media yang hilang tampil kosong dan bisa diganti foto sendiri")
        }
    }

    /**
     * Unduh media preset: atomik (.part lalu rename), batas 64MB, retry 1x.
     * File parsial tidak pernah dianggap berhasil.
     */
    fun download(url: String, dest: File): Boolean {
        if (url.isBlank()) return false
        repeat(2) { attempt ->
            val t0 = System.currentTimeMillis()
            val part = File(dest.parentFile, dest.name + ".part")
            val ok = runCatching {
                dest.parentFile?.mkdirs()
                val req = Request.Builder().url(Secret.abs(url)).build()
                val dlClient = client.newBuilder()
                    .callTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
                dlClient.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) {
                        DebugLog.media("Unduh media ${dest.name} ditolak server",
                            "HTTP ${r.code}, percobaan ${attempt + 1}",
                            ApiException("http_${r.code}", r.code, null, "HTTP ${r.code}"))
                        return@use false
                    }
                    val body = r.body ?: return@use false
                    var total = 0L
                    body.byteStream().use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf); if (n <= 0) break
                                total += n
                                if (total > 64L * 1024 * 1024) throw IllegalStateException("media melebihi 64MB")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    if (total <= 0) return@use false
                    if (dest.exists()) dest.delete()
                    part.renameTo(dest)
                }
            }.getOrElse { e ->
                DebugLog.media("Unduh media ${dest.name} terputus", "percobaan ${attempt + 1}", e)
                false
            }
            if (ok && dest.length() > 0) {
                DebugLog.log(LogCat.MEDIA, LogLevel.OK, "Media ${dest.name} terunduh",
                    "${dest.length() / 1024} KB", System.currentTimeMillis() - t0)
                return true
            }
            runCatching { part.delete() }
            if (attempt == 0) Thread.sleep(1200)
        }
        DebugLog.log(LogCat.MEDIA, LogLevel.WARN, "Media ${dest.name} gagal diunduh setelah 2 percobaan",
            cause = "server media menolak atau koneksi putus berulang",
            next = "Preset tetap disimpan tanpa media ini; layer terkait tampil kosong")
        return false
    }

    /* ---------------- Native API: auth / share / effect-pack ----------------
     * Server: native-api/ (Cloudflare Worker). Wajib register email+password,
     * verifikasi email, sesi access+refresh dengan rotasi. Semua panggilan
     * gagal tertutup dengan pesan spesifik bila server belum deploy.
     */

    private fun nativePost(tahap: String, path: String, body: JSONObject, bearer: String? = null): JSONObject =
        requestJson(tahap, "POST", Secret.nativeBase() + path, body,
            callTimeoutSec = 45, maxRetries = 0, bearer = bearer)

    private fun nativeGet(tahap: String, path: String, bearer: String? = null): JSONObject =
        requestJson(tahap, "GET", Secret.nativeBase() + path,
            callTimeoutSec = 45, maxRetries = 1, bearer = bearer)

    private fun parseUser(o: JSONObject?): AuthUser? = o?.let {
        AuthUser(it.optString("id"), it.optString("username"),
            it.optString("displayName"), it.optBoolean("emailVerified"))
    }

    private fun parseSession(j: JSONObject): Session {
        val s = j.optJSONObject("session") ?: j
        return Session(
            s.optString("accessToken"), s.optString("refreshToken"),
            System.currentTimeMillis() + s.optLong("accessExpiresInSec", 900) * 1000,
            parseUser(j.optJSONObject("user"))
        )
    }

    fun saveSession(ctx: Context, session: Session) {
        SecureStore.put(ctx, "access", session.accessToken)
        SecureStore.put(ctx, "refresh", session.refreshToken)
        SecureStore.put(ctx, "access_exp", session.accessExpiresAtMs.toString())
    }

    fun loadSession(ctx: Context): Session? {
        val access = SecureStore.get(ctx, "access") ?: return null
        val refresh = SecureStore.get(ctx, "refresh") ?: return null
        val exp = SecureStore.get(ctx, "access_exp")?.toLongOrNull() ?: 0L
        return Session(access, refresh, exp, null)
    }

    fun clearSession(ctx: Context) {
        SecureStore.remove(ctx, "access"); SecureStore.remove(ctx, "refresh")
        SecureStore.remove(ctx, "access_exp")
    }

    /** Register wajib: email + username + password. Balasan: perlu verifikasi email. */
    fun register(email: String, username: String, password: String, displayName: String = ""): JSONObject {
        DebugLog.log(LogCat.AUTH, LogLevel.INFO, "Mulai register akun",
            "username $username, email disensor di log",
            next = "Server mengirim email verifikasi; akun aktif setelah link diklik")
        val j = nativePost("register akun", Secret.authRegister(), JSONObject()
            .put("email", email.trim()).put("username", username.trim())
            .put("password", password).put("displayName", displayName.trim()))
        DebugLog.log(LogCat.AUTH, LogLevel.OK, "Register diterima server",
            "username $username menunggu verifikasi email",
            next = "Pengguna membuka email verifikasi lalu login")
        return j
    }

    fun verifyEmail(token: String): JSONObject =
        nativePost("verifikasi email", Secret.authVerify(), JSONObject().put("token", token))

    fun resendVerification(email: String): JSONObject =
        nativePost("kirim ulang email verifikasi", Secret.authResend(),
            JSONObject().put("email", email.trim()))

    fun login(ctx: Context, emailOrUsername: String, password: String): Session {
        DebugLog.log(LogCat.AUTH, LogLevel.INFO, "Mulai login", "identitas disensor di log")
        val j = nativePost("login", Secret.authLogin(), JSONObject()
            .put("identifier", emailOrUsername.trim()).put("password", password)
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}"))
        val session = parseSession(j)
        if (session.accessToken.isBlank() || session.refreshToken.isBlank())
            throw ApiException("no_session", 200, null, "Server tidak mengembalikan sesi login. Coba lagi sebentar.")
        saveSession(ctx, session)
        DebugLog.log(LogCat.AUTH, LogLevel.OK, "Login berhasil",
            "username ${session.user?.username ?: "tidak diketahui"}, token tersimpan terenkripsi di perangkat",
            next = "Fitur share dan sinkronisasi aktif")
        return session
    }

    /** Rotasi refresh token: token lama hangus, pasangan baru disimpan. */
    fun refreshSession(ctx: Context): Session {
        val old = loadSession(ctx) ?: throw ApiException("no_session", 401, null,
            "Belum login. Masuk dulu untuk memakai fitur ini.")
        val j = try {
            nativePost("perbarui sesi login", Secret.authRefresh(),
                JSONObject().put("refreshToken", old.refreshToken))
        } catch (e: ApiException) {
            if (e.httpStatus == 401) {
                clearSession(ctx)
                DebugLog.log(LogCat.AUTH, LogLevel.WARN, "Sesi login ditolak server dan dibersihkan",
                    error = e, cause = "refresh token kedaluwarsa/dicabut/dipakai ulang",
                    next = "Pengguna login lagi dengan email + password")
            }
            throw e
        }
        val session = parseSession(j)
        saveSession(ctx, session)
        DebugLog.log(LogCat.AUTH, LogLevel.OK, "Sesi login diperbarui (rotasi token)",
            "token lama hangus, pasangan token baru tersimpan terenkripsi")
        return session
    }

    /** Access token valid; refresh otomatis bila kedaluwarsa. */
    fun validAccessToken(ctx: Context): String {
        val s = loadSession(ctx) ?: throw ApiException("no_session", 401, null,
            "Belum login. Masuk dulu untuk memakai fitur ini.")
        return if (System.currentTimeMillis() < s.accessExpiresAtMs - 30_000) s.accessToken
        else refreshSession(ctx).accessToken
    }

    fun logout(ctx: Context) {
        runCatching {
            val s = loadSession(ctx)
            if (s != null) nativePost("logout", Secret.authLogout(),
                JSONObject().put("refreshToken", s.refreshToken), bearer = s.accessToken)
        }
        clearSession(ctx)
        DebugLog.log(LogCat.AUTH, LogLevel.OK, "Logout selesai", "sesi di perangkat dan server dicabut")
    }

    fun forgotPassword(email: String): JSONObject =
        nativePost("minta reset password", Secret.authForgot(),
            JSONObject().put("email", email.trim()))

    fun resetPassword(token: String, newPassword: String): JSONObject =
        nativePost("reset password", Secret.authReset(),
            JSONObject().put("token", token).put("password", newPassword))

    fun me(ctx: Context): AuthUser {
        val j = nativeGet("ambil profil akun", Secret.authMe(), bearer = validAccessToken(ctx))
        return parseUser(j.optJSONObject("user"))
            ?: throw ApiException("no_user", 200, null, "Profil akun tidak ditemukan di server.")
    }

    /** Buat link share format /prst?user=<username>/<35 acak> di domain native. */
    fun createShare(ctx: Context, title: String, creator: String, thumb: String,
                    xml: String, media: JSONObject, presetLink: String = ""): String {
        DebugLog.log(LogCat.SHARE, LogLevel.INFO, "Mulai membuat link share preset \"$title\"",
            "XML ${xml.length} karakter, ${media.length()} media",
            next = "Server membuat kode acak 35 karakter dan menyimpan payload terenkripsi")
        val j = nativePost("buat link share preset \"$title\"", Secret.shareCreate(), JSONObject()
            .put("title", title).put("creator", creator).put("thumb", thumb)
            .put("xml", xml).put("media", media).put("presetLink", presetLink),
            bearer = validAccessToken(ctx))
        val url = j.optString("shareUrl")
        if (url.isBlank()) throw ApiException("no_share_url", 200, null,
            "Server tidak mengembalikan link share. Coba lagi sebentar.")
        DebugLog.log(LogCat.SHARE, LogLevel.OK, "Link share preset \"$title\" dibuat",
            "link siap dibagikan; kode share disensor di log",
            next = "Pengguna membagikan link; penerima membuka aplikasi atau web fallback")
        return url
    }

    /** Ambil payload share untuk import. Bentuk sama seperti resolve: {xml, media, ...}. */
    fun getShare(username: String, code: String): JSONObject {
        DebugLog.log(LogCat.SHARE, LogLevel.INFO, "Membuka preset share dari @$username",
            "kode share disensor di log", next = "Server mengembalikan XML + media untuk diimport")
        val j = nativeGet("ambil preset share @$username",
            Secret.shareGet() + URLEncoder.encode(username, "UTF-8") + "/" +
                URLEncoder.encode(code, "UTF-8"))
        checkResolved(j, "share @$username", 0)
        return j
    }

    fun shareUrl(username: String, code: String): String =
        Secret.nativeBase() + Secret.sharePage() +
            URLEncoder.encode(username, "UTF-8") + "/" + URLEncoder.encode(code, "UTF-8")

    /**
     * Manifest effect-pack bertanda tangan ECDSA P-256 (ES256).
     * Kunci publik diisi setelah scripts/gen-keys.mjs dijalankan Yamzz;
     * kosong = fitur mati tertutup (fail-closed), bukan diterima tanpa cek.
     */
    fun effectPackManifest(): JSONObject {
        val j = nativeGet("ambil manifest effect-pack", Secret.effectManifest())
        val payload = j.optString("payload")
        val signatureB64 = j.optString("signature")
        if (EFFECT_PACK_PUBLIC_KEY_SPKI_B64.isBlank()) {
            val ex = ApiException("pack_key_missing", 0, null,
                "Kunci publik effect-pack belum dipasang di aplikasi, manifest tidak bisa diverifikasi.")
            DebugLog.log(LogCat.EFFECT, LogLevel.ERROR, "Manifest effect-pack ditolak",
                error = ex, cause = "kunci publik belum diisi dari hasil gen-keys",
                next = "Jalankan scripts/gen-keys.mjs lalu isi EFFECT_PACK_PUBLIC_KEY_SPKI_B64 di Core.kt")
            throw ex
        }
        val ok = runCatching {
            val keyFactory = java.security.KeyFactory.getInstance("EC")
            val pub = keyFactory.generatePublic(
                X509EncodedKeySpec(Base64.decode(EFFECT_PACK_PUBLIC_KEY_SPKI_B64, Base64.NO_WRAP)))
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(pub)
                update(payload.toByteArray(Charsets.UTF_8))
                verify(Base64.decode(signatureB64, Base64.NO_WRAP))
            }
        }.getOrDefault(false)
        if (!ok) {
            val ex = ApiException("pack_signature_invalid", 0, null,
                "Tanda tangan manifest effect-pack tidak valid. Pack tidak diunduh demi keamanan.")
            DebugLog.log(LogCat.EFFECT, LogLevel.ERROR, "Manifest effect-pack ditolak",
                error = ex, cause = "tanda tangan ECDSA tidak cocok dengan kunci publik aplikasi",
                next = "Jangan unduh pack; periksa konfigurasi kunci di server")
            throw ex
        }
        val manifest = JSONObject(payload)
        if (manifest.optLong("expiresAt") in 1 until System.currentTimeMillis() / 1000) {
            throw ApiException("pack_manifest_expired", 0, null,
                "Manifest effect-pack sudah kedaluwarsa. Ambil ulang manifest.")
        }
        DebugLog.log(LogCat.EFFECT, LogLevel.OK, "Manifest effect-pack terverifikasi",
            "${manifest.optJSONArray("packs")?.length() ?: 0} pack, tanda tangan ECDSA valid",
            next = "Unduh pack lewat URL bertanda tangan lalu cek SHA-256 tiap pack")
        return manifest
    }

    /** Unduh satu pack + verifikasi SHA-256 dari manifest terverifikasi. */
    fun downloadEffectPack(pack: JSONObject, dest: File): Boolean {
        val id = pack.optString("id")
        val expectedSha = pack.optString("sha256").lowercase()
        val url = Secret.nativeAbs(pack.optString("downloadPath"))
        DebugLog.log(LogCat.EFFECT, LogLevel.INFO, "Mengunduh effect-pack $id",
            "versi ${pack.optString("version")}, ${pack.optLong("sizeBytes") / 1024} KB",
            next = "Setelah unduh, SHA-256 dicocokkan dengan manifest")
        if (!download(url, dest)) return false
        val actual = MessageDigest.getInstance("SHA-256").digest(dest.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (expectedSha.isNotBlank() && actual != expectedSha) {
            dest.delete()
            DebugLog.log(LogCat.EFFECT, LogLevel.ERROR, "Effect-pack $id ditolak: SHA-256 tidak cocok",
                cause = "file unduhan berubah/rusak dibanding manifest bertanda tangan",
                next = "File dihapus; unduh ulang pack ini")
            return false
        }
        DebugLog.log(LogCat.EFFECT, LogLevel.OK, "Effect-pack $id terunduh dan SHA-256 cocok",
            "${dest.length() / 1024} KB", next = "Pack siap dipasang oleh engine")
        return true
    }
}

// Diisi dari output scripts/gen-keys.mjs (kunci PUBLIK saja, aman di aplikasi).
const val EFFECT_PACK_PUBLIC_KEY_SPKI_B64: String = ""

/** Parse link share YouMotion. Null bila bukan format persis yang sah. */
fun parseYouMotionShareLink(url: String): Pair<String, String>? {
    val clean = url.trim()
    val marker = "/prst?user="
    val idx = clean.indexOf(marker)
    if (idx < 0 || !clean.startsWith("https://")) return null
    val rest = clean.substring(idx + marker.length).substringBefore("&").substringBefore("#")
    val parts = rest.split("/")
    if (parts.size != 2) return null
    val username = runCatching { java.net.URLDecoder.decode(parts[0], "UTF-8") }.getOrDefault(parts[0])
    val code = parts[1]
    if (!username.matches(Regex("[A-Za-z0-9_.-]{3,32}"))) return null
    if (!code.matches(Regex("[A-Za-z0-9]{35}"))) return null
    return username to code
}

/* ------------------------------------------------------------------ */
/* Room library                                                        */
/* Skema v1 TIDAK diubah di lane ini: MainActivity membangun Room       */
/* tanpa addMigrations, jadi mengubah entity/versi sepihak = crash     */
/* upgrade. MIGRATION_1_2 di bawah siap pakai; lane UI wajib memasang  */
/* tiga hal SEKALIGUS dalam satu commit: version=2, kolom baru di      */
/* PresetEntity (updatedAt,lastOpenedAt,source,shareUsername,          */
/* shareCode,xmlSha256 dengan @ColumnInfo defaultValue), dan           */
/* .addMigrations(MIGRATION_1_2) pada builder.                         */
/* ------------------------------------------------------------------ */

@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey val id: String, val title: String, val creator: String, val thumb: String,
    val xmlPath: String, val mediaDir: String, val presetLink: String, val tiktokUrl: String,
    val layerCount: Int, val durationMs: Long, val favorite: Boolean, val createdAt: Long
)

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY createdAt DESC") fun all(): Flow<List<PresetEntity>>
    @Query("SELECT * FROM presets WHERE favorite = 1 ORDER BY createdAt DESC") fun favorites(): Flow<List<PresetEntity>>
    @Query("SELECT * FROM presets WHERE title LIKE '%' || :q || '%' OR creator LIKE '%' || :q || '%' ORDER BY createdAt DESC")
    fun search(q: String): Flow<List<PresetEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(p: PresetEntity)
    @Query("DELETE FROM presets WHERE id=:id") suspend fun delete(id: String)
    @Query("UPDATE presets SET favorite=:fav WHERE id=:id") suspend fun setFav(id: String, fav: Boolean)
    @Query("SELECT * FROM presets WHERE id=:id") suspend fun byId(id: String): PresetEntity?
    @Query("SELECT * FROM presets WHERE presetLink = :link AND presetLink != '' ORDER BY createdAt DESC LIMIT 1")
    suspend fun byPresetLink(link: String): PresetEntity?
    @Query("SELECT * FROM presets WHERE tiktokUrl = :url AND tiktokUrl != '' ORDER BY createdAt DESC LIMIT 1")
    suspend fun byTiktokUrl(url: String): PresetEntity?
    @Query("SELECT COUNT(*) FROM presets") suspend fun count(): Int
}

@Database(entities = [PresetEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun presets(): PresetDao }

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE presets ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE presets ADD COLUMN lastOpenedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE presets ADD COLUMN source TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE presets ADD COLUMN shareUsername TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE presets ADD COLUMN shareCode TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE presets ADD COLUMN xmlSha256 TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_presets_favorite_createdAt ON presets(favorite, createdAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_presets_presetLink ON presets(presetLink)")
        DebugLog.log(LogCat.LIBRARY, LogLevel.OK, "Database library dimigrasi ke versi 2",
            "kolom updatedAt/lastOpenedAt/source/share/xmlSha256 ditambah, data lama utuh")
    }
}

/** Helper library: dedupe import + favorit tidak hilang saat import ulang. */
object Library {
    suspend fun findExisting(db: AppDb, presetLink: String, tiktokUrl: String): PresetEntity? {
        if (presetLink.isNotBlank()) db.presets().byPresetLink(presetLink)?.let { return it }
        if (tiktokUrl.isNotBlank()) db.presets().byTiktokUrl(tiktokUrl)?.let { return it }
        return null
    }

    /**
     * Simpan hasil import. Bila preset yang sama sudah ada (link sama),
     * baris lama diperbarui di tempat: id, favorit, dan createdAt dipertahankan
     * supaya library tidak dobel dan bintang favorit tidak hilang.
     */
    suspend fun insertPreserving(db: AppDb, fresh: PresetEntity): PresetEntity {
        val existing = findExisting(db, fresh.presetLink, fresh.tiktokUrl)
        val toSave = if (existing != null) fresh.copy(
            id = existing.id, favorite = existing.favorite, createdAt = existing.createdAt
        ) else fresh
        db.presets().insert(toSave)
        DebugLog.log(LogCat.LIBRARY, LogLevel.OK,
            if (existing != null) "Preset \"${toSave.title}\" diperbarui di library (tidak dobel)"
            else "Preset \"${toSave.title}\" disimpan ke library",
            "${toSave.layerCount} layer, favorit: ${toSave.favorite}",
            next = "Preset tampil di tab Preset Saya")
        return toSave
    }
}

class CacheWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val t0 = System.currentTimeMillis()
        var deleted = 0; var freed = 0L
        runCatching {
            val now = System.currentTimeMillis()
            // Hanya cache API + file sementara lama. Cache gambar (Coil) dan
            // file preset di filesDir TIDAK disentuh worker ini.
            val apiCache = File(applicationContext.cacheDir, "api-cache")
            apiCache.listFiles()?.forEach { f ->
                if (now - f.lastModified() > 7L * 24 * 3600 * 1000) {
                    freed += f.length(); if (f.delete()) deleted++
                }
            }
            applicationContext.cacheDir.walkTopDown().maxDepth(3)
                .filter { it.isFile && it.name.endsWith(".part") && now - it.lastModified() > 24L * 3600 * 1000 }
                .forEach { freed += it.length(); if (it.delete()) deleted++ }
        }
        DebugLog.log(LogCat.CACHE, LogLevel.OK, "Pembersihan cache berkala selesai",
            "$deleted file lama dihapus, ${freed / 1024} KB dibebaskan",
            System.currentTimeMillis() - t0, next = "Jadwal berikutnya 24 jam lagi")
        return Result.success()
    }
}

fun scheduleCacheClean(ctx: Context) {
    val constraints = Constraints.Builder().setRequiresBatteryNotLow(true).build()
    WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
        "cache-clean", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<CacheWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints).build()
    )
}
