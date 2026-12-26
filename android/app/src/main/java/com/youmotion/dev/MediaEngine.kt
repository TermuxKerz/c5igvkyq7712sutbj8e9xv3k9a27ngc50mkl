package com.youmotion.dev

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.ImageFormat
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.YuvImage
import android.media.AudioAttributes
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.ImageReader
import android.net.Uri
import android.os.SystemClock
import android.os.Build
import android.text.Layout
import android.text.TextDirectionHeuristics
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * MediaEngine — lane MEDIA/AUDIO/FONT/TEXT.
 *
 * Prinsip:
 *  - Canvas tidak boleh hitam diam-diam: media hilang/rusak menghasilkan
 *    placeholder yang terlihat + alasan tertulis di hasil, bukan null senyap.
 *  - Decode selalu dibatasi ukuran target (downsample) supaya aman di
 *    Android 10 / RAM 4-6 GB. Tidak ada decode full-size tanpa batas.
 *  - Font yang tidak ketemu dilaporkan exact=false; tidak diklaim sama.
 *  - Semua fungsi decode/raster/video-frame berat: panggil dari thread latar.
 *    Bitmap dari cache milik engine — pemanggil JANGAN recycle bitmap itu.
 */

// ---------------------------------------------------------------------------
// Logika murni (tanpa tipe Android) — bisa di-unit-test di JVM biasa.
// ---------------------------------------------------------------------------

enum class MediaKind { IMAGE, VIDEO, AUDIO, FONT, UNKNOWN }

enum class MediaFillMode { FILL, FIT, STRETCH }

enum class FontKind { GOOGLE, IMPORTED, SYSTEM, UNKNOWN }

/** Referensi font hasil parse atribut `font` layer text preset. */
data class FontRef(val kind: FontKind, val name: String, val weight: Int = 400, val italic: Boolean = false) {
    /** Nama file cache yang aman, mis. "Roboto-900-<hash>.ttf".
     *  Hash membedakan "Open Sans" vs "Open_Sans" yang dulu bertabrakan;
     *  ekstensi asli dipertahankan (otf tetap .otf). */
    fun cacheFileName(): String {
        val base = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "font" }
        val ext = name.substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("ttf", "otf", "ttc") } ?: "ttf"
        val hash = (kind.name + "|" + name.lowercase()).hashCode().toUInt().toString(16)
        return "$base-$weight${if (italic) "i" else ""}-$hash.$ext"
    }
}

data class CropRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

object MediaMath {

    /** inSampleSize pangkat-2 terkecil agar hasil <= batas dan <= maxPixels. */
    fun sampleSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int, maxPixels: Long = 4_194_304L): Int {
        if (srcW <= 0 || srcH <= 0) return 1
        val bw = if (maxW > 0) maxW else srcW
        val bh = if (maxH > 0) maxH else srcH
        var s = 1
        while (s < 64) {
            // BitmapFactory membulatkan dimensi hasil ke atas: pakai ceilDiv
            // supaya 2049px sample-2 tidak lolos jadi 1025 > batas 1024.
            val w = ceilDiv(srcW, s); val h = ceilDiv(srcH, s)
            if (w <= bw && h <= bh && w.toLong() * h <= maxPixels) break
            if (ceilDiv(srcW, s * 2) < 1 || ceilDiv(srcH, s * 2) < 1) break
            s *= 2
        }
        return s
    }

    /** Anggaran piksel satu bitmap dari heap aplikasi (bukan RAM total). */
    fun pixelBudget(maxHeapBytes: Long): Long {
        // Satu bitmap tekstur maks ~1/16 heap, dibatasi 1..8 megapiksel.
        val px = maxHeapBytes / 16 / 4
        return px.coerceIn(1_048_576L, 8_388_608L)
    }

    fun bitmapBytes(w: Int, h: Int): Long = w.toLong() * h.toLong() * 4L

    fun ceilDiv(a: Int, b: Int): Int = if (b <= 0) a else (a + b - 1) / b

    /** Batas piksel raster teks/shape: 4096x4096 = 64MB, OOM di RAM 4GB. */
    const val MAX_RASTER_PIXELS: Long = 4_194_304L
    const val MAX_RASTER_DIM: Int = 2048

    /** Kecilkan (w,h) proporsional sampai muat batas raster. */
    fun clampRasterSize(w: Int, h: Int): Pair<Int, Int> {
        var cw = w.coerceIn(1, MAX_RASTER_DIM)
        var ch = h.coerceIn(1, MAX_RASTER_DIM)
        val px = cw.toLong() * ch
        if (px > MAX_RASTER_PIXELS) {
            val k = kotlin.math.sqrt(MAX_RASTER_PIXELS.toDouble() / px)
            cw = max(1, (cw * k).toInt()); ch = max(1, (ch * k).toInt())
        }
        return cw to ch
    }

    fun detectKind(nameOrMime: String): MediaKind {
        val s = nameOrMime.lowercase().substringBefore('?')
        return when {
            s.startsWith("image/") -> MediaKind.IMAGE
            s.startsWith("video/") -> MediaKind.VIDEO
            s.startsWith("audio/") -> MediaKind.AUDIO
            s.startsWith("font/") -> MediaKind.FONT
            else -> when (s.substringAfterLast('.', "")) {
                "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif" -> MediaKind.IMAGE
                "mp4", "mov", "mkv", "webm", "3gp", "m4v", "avi" -> MediaKind.VIDEO
                "mp3", "m4a", "aac", "ogg", "wav", "flac", "opus" -> MediaKind.AUDIO
                "ttf", "otf", "ttc", "woff", "woff2" -> MediaKind.FONT
                else -> MediaKind.UNKNOWN
            }
        }
    }

    /**
     * Parse atribut font preset, contoh bentuk yang ditemui di XML:
     * "googlefonts?name=Roboto&weight=900", "imported?name=Coolvetica Rg.ttf",
     * nama polos "Roboto". Tidak pernah mengarang nama bila kosong.
     */
    fun parseFontRef(raw: String?): FontRef {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return FontRef(FontKind.UNKNOWN, "")
        val q = s.substringAfter('?', "")
        if (q.isNotBlank()) {
            val params = q.split('&').mapNotNull {
                val kv = it.split('=', limit = 2)
                if (kv.size == 2) kv[0] to urlDecode(kv[1]) else null
            }.toMap()
            val rawName = params["name"].orEmpty().trim()
            // name=fonts/Coolvetica Rg.ttf: yang dicari file basename-nya.
            val name = rawName.substringAfterLast('/').substringAfterLast('\\')
            val weight = params["weight"]?.toIntOrNull()?.coerceIn(100, 1000)
                ?: fontWeightFromName(name)
            val italic = params["italic"]?.lowercase() in setOf("true", "1", "yes") ||
                params["style"] == "italic" || italicFromName(name)
            val kind = when {
                s.startsWith("googlefonts", true) -> FontKind.GOOGLE
                s.startsWith("imported", true) -> FontKind.IMPORTED
                else -> FontKind.UNKNOWN
            }
            if (name.isNotBlank()) return FontRef(kind, name, weight, italic)
        }
        val plain = urlDecode(s.substringBefore('?'))
        // Nama polos "Poppins-Bold": tebak weight/italic dari nama, jangan 400.
        return FontRef(FontKind.SYSTEM, plain, fontWeightFromName(plain), italicFromName(plain))
    }

    /** Weight dari nama file font: "Montserrat-Black"->900, "LEMONMILK-Bold"->700. */
    fun fontWeightFromName(name: String): Int {
        val t = name.substringBeforeLast('.')
        val num = Regex("(?:^|[^0-9])([1-9]00)(?:[^0-9]|$)").find(t)
        if (num != null && Regex("montserrat|poppins|inter|roboto|oswald|archivo|work\\s*sans|manrope|plus\\s*jakarta",
                RegexOption.IGNORE_CASE).containsMatchIn(t)) return num.groupValues[1].toInt()
        return when {
            Regex("black|heavy|ultra(?!\\s*bold)", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 900
            Regex("extra[-_\\s]*bold|ultra[-_\\s]*bold", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 800
            Regex("semi[-_\\s]*bold|demi[-_\\s]*bold|demibold", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 600
            Regex("bold", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 700
            Regex("medium", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 500
            Regex("extra[-_\\s]*light|ultra[-_\\s]*light", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 200
            Regex("light", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 300
            Regex("thin|hairline", RegexOption.IGNORE_CASE).containsMatchIn(t) -> 100
            else -> 400
        }
    }

    fun italicFromName(name: String): Boolean =
        Regex("italic|oblique", RegexOption.IGNORE_CASE).containsMatchIn(name)

    private fun urlDecode(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun parseFillMode(raw: String?): MediaFillMode = when (raw?.trim()?.lowercase()) {
        "fit", "contain" -> MediaFillMode.FIT
        "stretch" -> MediaFillMode.STRETCH
        else -> MediaFillMode.FILL // "fill"/kosong = cover, sesuai preset
    }

    /**
     * Rect sumber untuk menggambar media ke dst tanpa gepeng.
     * FILL = crop tengah (fokus bisa digeser 0..1), FIT/STRETCH = full frame.
     */
    fun sourceRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int, mode: MediaFillMode,
                   focusX: Float = 0.5f, focusY: Float = 0.5f): CropRect {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return CropRect(0, 0, max(1, srcW), max(1, srcH))
        if (mode != MediaFillMode.FILL) return CropRect(0, 0, srcW, srcH)
        val srcRatio = srcW.toFloat() / srcH
        val dstRatio = dstW.toFloat() / dstH
        return if (srcRatio > dstRatio) {
            val w = max(1, (srcH * dstRatio).roundToInt())
            val left = ((srcW - w) * focusX.coerceIn(0f, 1f)).roundToInt().coerceIn(0, srcW - w)
            CropRect(left, 0, left + w, srcH)
        } else {
            val h = max(1, (srcW / dstRatio).roundToInt())
            val top = ((srcH - h) * focusY.coerceIn(0f, 1f)).roundToInt().coerceIn(0, srcH - h)
            CropRect(0, top, srcW, top + h)
        }
    }

    /** Ukuran hasil FIT di dalam kotak dst (rasio dipertahankan). */
    fun fitSize(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return dstW to dstH
        val scale = min(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        return max(1, (srcW * scale).roundToInt()) to max(1, (srcH * scale).roundToInt())
    }

    /**
     * Waktu sumber video (ms) untuk waktu scene tertentu.
     * inTimeMs = titik mulai di file sumber, speed = pengali kecepatan layer.
     */
    fun videoSourceTimeMs(sceneMs: Long, layerStartMs: Long, inTimeMs: Long, speed: Float = 1f): Long {
        val elapsed = (sceneMs - layerStartMs).coerceAtLeast(0)
        val sp = if (speed.isFinite() && speed > 0f) speed else 1f
        return inTimeMs.coerceAtLeast(0) + (elapsed * sp).toLong()
    }

    /** Bucket cache frame video supaya scrub tidak decode tiap milidetik. */
    fun frameBucket(timeMs: Long, bucketMs: Long = 100L): Long =
        if (bucketMs <= 0) timeMs else (timeMs / bucketMs) * bucketMs

    /**
     * Word-wrap murni dengan pengukur lebar dari pemanggil (testable).
     * Kata lebih panjang dari lebar baris dipotong per karakter, tidak hilang.
     */
    fun wrapLines(text: String, maxWidthPx: Float, measure: (String) -> Float): List<String> {
        if (text.isEmpty()) return listOf("")
        if (maxWidthPx <= 0f) return text.split('\n')
        val out = mutableListOf<String>()
        for (paragraph in text.split('\n')) {
            if (paragraph.isEmpty()) { out += ""; continue }
            var line = ""
            for (word in paragraph.split(' ')) {
                var w = word
                while (measure(w) > maxWidthPx && w.length > 1) {
                    // Potong kata raksasa: isi sisa baris dulu bila ada.
                    var cut = w.length - 1
                    while (cut > 1 && measure((if (line.isEmpty()) "" else "$line ") + w.substring(0, cut)) > maxWidthPx) cut--
                    val piece = w.substring(0, cut)
                    out += if (line.isEmpty()) piece else "$line $piece"
                    line = ""; w = w.substring(cut)
                }
                val candidate = if (line.isEmpty()) w else "$line $w"
                if (measure(candidate) <= maxWidthPx || line.isEmpty()) line = candidate
                else { out += line; line = w }
            }
            out += line
        }
        return out
    }

    /** Titik poligon beraturan / bintang, pusat (cx,cy), mulai dari atas. */
    fun polygonPoints(cx: Float, cy: Float, radius: Float, sides: Int,
                      innerRatio: Float = 1f, rotationDeg: Float = -90f): List<Pair<Float, Float>> {
        val n = sides.coerceIn(3, 64)
        val star = innerRatio < 0.999f
        val count = if (star) n * 2 else n
        return (0 until count).map { i ->
            val r = if (star && i % 2 == 1) radius * innerRatio.coerceIn(0.05f, 1f) else radius
            val a = Math.toRadians((rotationDeg + i * 360.0 / count))
            (cx + r * cos(a)).toFloat() to (cy + r * sin(a)).toFloat()
        }
    }

    /** Koreksi drift clock: hanya lompat bila selisih melewati ambang. */
    fun correctedPositionMs(clockMs: Long, playerMs: Long, thresholdMs: Long = 120L): Long =
        if (abs(clockMs - playerMs) > thresholdMs) playerMs else clockMs

    fun clampGain(gain: Float): Float = if (gain.isFinite()) gain.coerceIn(0f, 2f) else 1f

    /**
     * Rect crop foto pengganti: rasio target (null = rasio asli), zoom>=1,
     * offset -1..1. Hasil selalu di dalam sumber dan rasionya dipertahankan
     * (tidak gepeng); sumber kecil tidak dipaksa min 16px yang merusak rasio.
     */
    fun cropRect(srcW: Int, srcH: Int, ratio: Float?, zoom: Float,
                 offsetX: Float, offsetY: Float): CropRect {
        if (srcW <= 0 || srcH <= 0) return CropRect(0, 0, max(1, srcW), max(1, srcH))
        var targetW = srcW.toFloat(); var targetH = srcH.toFloat()
        if (ratio != null && ratio.isFinite() && ratio > 0f) {
            if (srcW.toFloat() / srcH > ratio) targetW = srcH * ratio
            else targetH = srcW / ratio
        }
        val z = if (zoom.isFinite()) zoom.coerceIn(1f, 8f) else 1f
        targetW = (targetW / z).coerceIn(1f, srcW.toFloat())
        targetH = (targetH / z).coerceIn(1f, srcH.toFloat())
        val w = targetW.roundToInt().coerceIn(1, srcW)
        val h = targetH.roundToInt().coerceIn(1, srcH)
        val maxX = srcW - w; val maxY = srcH - h
        val x = ((maxX / 2f) + offsetX.coerceIn(-1f, 1f) * (maxX / 2f)).roundToInt().coerceIn(0, maxX)
        val y = ((maxY / 2f) + offsetY.coerceIn(-1f, 1f) * (maxY / 2f)).roundToInt().coerceIn(0, maxY)
        return CropRect(x, y, x + w, y + h)
    }

    /** Posisi sumber audio/video untuk waktu scene, dengan rate embed/transport. */
    fun segmentSourceMs(sceneMs: Long, layerStartMs: Long, inTimeMs: Long, rate: Float = 1f): Long {
        val r = if (rate.isFinite() && rate > 0f) rate else 1f
        return inTimeMs.coerceAtLeast(0) + ((sceneMs - layerStartMs) * r).toLong()
    }

    /** Kebalikan segmentSourceMs: posisi scene dari posisi sumber (master clock). */
    fun segmentSceneMs(sourceMs: Long, layerStartMs: Long, inTimeMs: Long, rate: Float = 1f): Long {
        val r = if (rate.isFinite() && rate > 0f) rate else 1f
        return layerStartMs + ((sourceMs - inTimeMs.coerceAtLeast(0)) / r).toLong()
    }

    /**
     * inTime efektif. Bila inTime di luar durasi file, atau file ternyata
     * sudah berupa segmennya sendiri (durasi ~= panjang segmen), mulai dari
     * 0 — kalau tidak audio tidak akan pernah bunyi (semantik web fixOff).
     * Mengembalikan (inTimeEfektif, diReset).
     */
    fun effectiveInTimeMs(inTimeMs: Long, durationMs: Long,
                          segmentSceneMs: Long, rate: Float = 1f): Pair<Long, Boolean> {
        val inMs = inTimeMs.coerceAtLeast(0)
        if (inMs == 0L || durationMs <= 0) return inMs to false
        val r = if (rate.isFinite() && rate > 0f) rate else 1f
        val segSourceMs = (segmentSceneMs.coerceAtLeast(0) * r).toLong()
        val fileIsSegment = segSourceMs > 0 && durationMs <= segSourceMs + 1500 &&
            inMs + segSourceMs > durationMs + 1000
        return if (inMs >= durationMs || fileIsSegment) 0L to true else inMs to false
    }

    /**
     * Gain dari keyframe <gain> layer audio pada waktu ternormalisasi tn
     * (boleh di luar 0..1, kf AM nyata ada yang t negatif). Konstan di luar
     * rentang; easing cubicBezier dievaluasi, easing lain linear.
     */
    fun gainAtKf(kfs: List<Kf>, tn: Float, base: Float = 1f): Float {
        if (kfs.isEmpty()) return clampGain(base)
        val sorted = kfs.filter { it.t.isFinite() }.sortedBy { it.t }
        if (sorted.isEmpty()) return clampGain(base)
        fun v(k: Kf) = k.v.toFloatOrNull()?.takeIf { it.isFinite() } ?: base
        if (tn <= sorted.first().t) return clampGain(v(sorted.first()))
        for (i in 1 until sorted.size) {
            if (tn < sorted[i].t) {
                val span = sorted[i].t - sorted[i - 1].t
                var u = if (span > 0f) (tn - sorted[i - 1].t) / span else 1f
                u = cubicBezierEase(sorted[i].e, u)
                return clampGain(v(sorted[i - 1]) + (v(sorted[i]) - v(sorted[i - 1])) * u)
            }
        }
        return clampGain(v(sorted.last()))
    }

    /** "cubicBezier x1 y1 x2 y2" -> y pada x=u (Newton, cukup untuk gain). */
    fun cubicBezierEase(easing: String?, u: Float): Float {
        val parts = easing?.trim()?.split(Regex("\\s+")) ?: return u
        if (parts.size != 5 || !parts[0].equals("cubicBezier", true)) return u
        val x1 = parts[1].toFloatOrNull() ?: return u
        val y1 = parts[2].toFloatOrNull() ?: return u
        val x2 = parts[3].toFloatOrNull() ?: return u
        val y2 = parts[4].toFloatOrNull() ?: return u
        fun bez(a: Float, b: Float, t: Float): Float {
            val mt = 1f - t
            return 3f * mt * mt * t * a + 3f * mt * t * t * b + t * t * t
        }
        var t = u.coerceIn(0f, 1f)
        repeat(6) {
            val err = bez(x1, x2, t) - u
            if (abs(err) < 0.001f) return bez(y1, y2, t)
            val mt = 1f - t
            val slope = 3f * mt * mt * x1 + 6f * mt * t * (x2 - x1) + 3f * t * t * (1f - x2)
            if (abs(slope) < 1e-5f) return bez(y1, y2, t)
            t = (t - err / slope).coerceIn(0f, 1f)
        }
        return bez(y1, y2, t)
    }

    /** Teks RTL (Arab/Ibrani/Syriac/Thaana/NKo/Adlam/dst) untuk arah layout. */
    fun isRtlText(text: String): Boolean = text.any { ch ->
        ch.code in 0x0590..0x05FF || ch.code in 0x0600..0x06FF ||
            ch.code in 0x0700..0x074A || ch.code in 0x0750..0x077F ||
            ch.code in 0x0780..0x07FF || ch.code in 0x0800..0x085F ||
            ch.code in 0x08A0..0x08FF || ch.code in 0xFB1D..0xFDFF ||
            ch.code in 0xFE70..0xFEFF
    }

    /** Skrip shaping kompleks: per-huruf memutus joining, wajib per kata. */
    fun isComplexShapingText(text: String): Boolean = isRtlText(text) || text.any { ch ->
        ch.code in 0x0900..0x097F || ch.code in 0x0980..0x09FF ||
            ch.code in 0x0B80..0x0BFF || ch.code in 0x0D00..0x0D7F ||
            ch.code in 0x0E00..0x0EFF || ch.code in 0x0F00..0x0FFF ||
            ch.code in 0x1000..0x109F || ch.code in 0x1780..0x17FF
    }

    /**
     * Waktu lokal embedScene: inTime + elapsed*speed, dibatasi outTime dan
     * durasi anak. speed negatif = mundur dari outTime (AM mengizinkan).
     */
    fun embedLocalMs(sceneMs: Long, layerStartMs: Long, inTimeMs: Long,
                     outTimeMs: Long, speed: Float, childTotalMs: Long): Long {
        val sp = if (speed.isFinite() && speed != 0f) speed else 1f
        val elapsed = (sceneMs - layerStartMs).coerceAtLeast(0)
        var local = inTimeMs.coerceAtLeast(0) + (elapsed * sp).toLong()
        if (outTimeMs > 0 && sp > 0) local = min(local, outTimeMs)
        if (childTotalMs > 0) local = local.coerceIn(0, childTotalMs)
        return local.coerceAtLeast(0)
    }
}

// ---------------------------------------------------------------------------
// Hasil load media: bitmap selalu ada (placeholder bila gagal) + alasan jujur.
// ---------------------------------------------------------------------------

data class DecodedMedia(
    val bitmap: Bitmap,
    val kind: MediaKind,
    /** true bila bitmap adalah placeholder, bukan media asli. */
    val isPlaceholder: Boolean,
    /** Alasan placeholder / peringatan; null bila bersih. */
    val reason: String?,
    val sourceWidth: Int,
    val sourceHeight: Int,
    /** Metode yang benar-benar dipakai, mis. "bitmap", "retriever", "codec". */
    val method: String,
    /** true = bitmap milik cache engine, JANGAN di-recycle pemanggil. */
    val ownedByCache: Boolean = false
)

data class VideoInfo(
    val durationMs: Long, val width: Int, val height: Int,
    val rotationDeg: Int, val hasAudio: Boolean, val mime: String?
)

class MediaEngine(context: Context) {
    private val appContext = context.applicationContext
    private val maxPixels = MediaMath.pixelBudget(Runtime.getRuntime().maxMemory())
    private val resolvedFiles = ConcurrentHashMap<String, File>()

    // Cache bitmap maks 1/8 heap, plafon 48MB: di HP RAM 4GB heap aplikasi
    // sering 256-512MB dan tekstur GL + raster ikut memakai memori yang sama.
    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L * 1024 * 1024, 48L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.byteCount.coerceAtLeast(1)
    }
    /** Dimensi sumber asli per kunci cache (bitmap hasil downsample lebih kecil). */
    private val cacheSourceDims = ConcurrentHashMap<String, Pair<Int, Int>>()

    fun clearCache() { cache.evictAll(); resolvedFiles.clear(); cacheSourceDims.clear() }
    fun cacheBytes(): Int = cache.size()

    // -- Resolusi file di paket preset -------------------------------------

    /**
     * Cari file media dari src layer. Urutan: path absolut, mediaDir/src,
     * mediaDir/nama-file, peta media XML (uri -> filename), lalu jalan
     * terbatas kedalaman 4 di mediaDir. Hasil positif di-cache.
     */
    fun resolveFile(src: String, mediaDir: File?, mediaMap: Map<String, String> = emptyMap()): File? {
        if (src.isBlank()) return null
        fun traversal(path: String): Boolean =
            path.replace('\\', '/').split('/').any { it == ".." }
        if (traversal(src)) return null
        if (mediaMap[src]?.let { traversal(it) } == true) return null
        val cacheKey = (mediaDir?.absolutePath ?: "") + "|" + src
        resolvedFiles[cacheKey]?.let { if (it.isFile) return it else resolvedFiles.remove(cacheKey) }
        val name = File(src.substringBefore('?')).name
        // Keamanan: preset tidak boleh menunjuk keluar folder paketnya
        // (src absolut / "../" / filename media traversal / symlink keluar).
        // Tanpa mediaDir tidak ada file yang boleh dibuka sama sekali.
        val root = mediaDir?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return null
        fun inside(f: File): File? {
            val c = runCatching { f.canonicalFile }.getOrNull() ?: return null
            return if (c.path == root.path || c.path.startsWith(root.path + File.separator)) c else null
        }
        val candidates = mutableListOf<File>()
        if (src.startsWith("/")) inside(File(src))?.let { candidates += it }
        inside(File(root, src))?.let { candidates += it }
        if (name.isNotBlank()) inside(File(root, name))?.let { candidates += it }
        mediaMap[src]?.let { fn ->
            inside(File(root, fn))?.let { candidates += it }
            inside(File(root, File(fn).name))?.let { candidates += it }
        }
        candidates.firstOrNull { it.isFile }?.let { resolvedFiles[cacheKey] = it; return it }
        if (root.isDirectory && name.isNotBlank()) {
            // Jalan terbatas: kedalaman 4, maks 2000 entri, cocok nama persis
            // dulu baru tidak peka huruf (filename paket kadang beda kapital).
            var visited = 0
            var caseInsensitive: File? = null
            val found = runCatching {
                root.walkTopDown().maxDepth(4).firstOrNull { f ->
                    if (++visited > 2000) return@firstOrNull false
                    if (!f.isFile) return@firstOrNull false
                    if (f.name == name) true
                    else {
                        if (caseInsensitive == null && f.name.equals(name, ignoreCase = true))
                            caseInsensitive = f
                        false
                    }
                }
            }.getOrNull() ?: caseInsensitive
            val safe = found?.let { inside(it) }
            if (safe != null && safe.isFile) { resolvedFiles[cacheKey] = safe; return safe }
        }
        return null
    }

    // -- Placeholder --------------------------------------------------------

    /** Placeholder terlihat jelas (bukan hitam): hatch + label + alasan. */
    fun placeholderBitmap(width: Int, height: Int, label: String, reason: String): Bitmap {
        val w = width.coerceIn(64, 1024); val h = height.coerceIn(64, 1024)
        val key = "ph|$w|$h|${label.take(48)}|${reason.take(96)}"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(38, 38, 44))
        val hatch = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 0, 128); strokeWidth = max(2f, w / 128f); alpha = 90
        }
        var x = -h.toFloat()
        while (x < w) { c.drawLine(x, h.toFloat(), x + h, 0f, hatch); x += max(16f, w / 16f) }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 0, 128); style = Paint.Style.STROKE
            strokeWidth = max(3f, w / 96f); pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        }
        c.drawRect(border.strokeWidth, border.strokeWidth, w - border.strokeWidth, h - border.strokeWidth, border)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        text.textSize = (min(w, h) / 9f).coerceIn(14f, 64f)
        c.drawText("MEDIA HILANG", w / 2f, h / 2f - text.textSize * 0.2f, text)
        text.typeface = Typeface.DEFAULT
        text.textSize = (min(w, h) / 14f).coerceIn(11f, 40f)
        val lines = MediaMath.wrapLines("$label\n$reason", w * 0.86f) { text.measureText(it) }.take(4)
        lines.forEachIndexed { i, line ->
            c.drawText(line, w / 2f, h / 2f + text.textSize * (1.1f + i * 1.25f), text)
        }
        cache.put(key, bmp)
        return bmp
    }

    private fun missing(kind: MediaKind, label: String, reason: String, w: Int, h: Int): DecodedMedia =
        DecodedMedia(placeholderBitmap(w, h, label, reason), kind, true, reason, 0, 0, "placeholder")

    // -- Decode gambar ------------------------------------------------------

    /**
     * Decode gambar dari file dengan downsample ke batas target.
     * OOM dicoba ulang dengan sample 2x (maks 3x); hasil akhir yang lebih
     * kecil dilaporkan lewat sourceWidth/Height vs ukuran bitmap, dan bila
     * tetap gagal kembali placeholder + alasan — tidak pernah crash/OOM senyap.
     */
    fun decodeImage(file: File, maxW: Int, maxH: Int, label: String = file.name): DecodedMedia {
        if (!file.isFile) return missing(MediaKind.IMAGE, label, "File tidak ditemukan", maxW, maxH)
        val key = "img|${file.absolutePath}|${file.length()}|${file.lastModified()}|$maxW|$maxH"
        cache.get(key)?.let {
            val dims = cacheSourceDims[key] ?: (it.width to it.height)
            return DecodedMedia(it, MediaKind.IMAGE, false, null, dims.first, dims.second, "cache", true)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            return missing(MediaKind.IMAGE, label, "File gambar rusak / format tidak dikenal", maxW, maxH)
        var sample = MediaMath.sampleSize(bounds.outWidth, bounds.outHeight, maxW, maxH, maxPixels)
        var lastError: String? = null
        repeat(3) {
            try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val raw = BitmapFactory.decodeFile(file.absolutePath, opts)
                    ?: return missing(MediaKind.IMAGE, label, "Decoder mengembalikan kosong", maxW, maxH)
                val rotated = applyExifRotation(file, raw)
                cache.put(key, rotated)
                cacheSourceDims[key] = bounds.outWidth to bounds.outHeight
                val animated = bounds.outMimeType in setOf("image/gif", "image/webp")
                val note = listOfNotNull(lastError,
                    if (animated) "Gambar animasi: hanya frame pertama yang ditampilkan" else null)
                    .joinToString("; ").ifBlank { null }
                return DecodedMedia(rotated, MediaKind.IMAGE, false, note,
                    bounds.outWidth, bounds.outHeight, "bitmap", true)
            } catch (e: OutOfMemoryError) {
                lastError = "Memori sempit: diturunkan ke sample $sample"
                sample *= 2
            } catch (e: Exception) {
                return missing(MediaKind.IMAGE, label, "Gagal decode: ${e.javaClass.simpleName}", maxW, maxH)
            }
        }
        return missing(MediaKind.IMAGE, label, "Memori tidak cukup untuk gambar ini", maxW, maxH)
    }

    /**
     * Decode dari Uri pilihan user (foto pengganti). Dua pass: bounds lalu
     * isi, EXIF diterapkan (foto portrait kamera tidak miring), hasil
     * di-cache (bitmap milik cache, jangan di-recycle).
     */
    fun decodeImage(uri: Uri, maxW: Int, maxH: Int, label: String = "Foto pilihan"): DecodedMedia {
        val cacheKey = "uri|$uri|$maxW|$maxH"
        cache.get(cacheKey)?.let {
            val dims = cacheSourceDims[cacheKey] ?: (it.width to it.height)
            return DecodedMedia(it, MediaKind.IMAGE, false, null, dims.first, dims.second, "cache", true)
        }
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            return missing(MediaKind.IMAGE, label, "Foto tidak bisa dibaca sebagai gambar", maxW, maxH)
        var sample = MediaMath.sampleSize(bounds.outWidth, bounds.outHeight, maxW, maxH, maxPixels)
        repeat(3) {
            try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                if (bmp != null) {
                    val rotated = applyExifRotation(uri, bmp)
                    cache.put(cacheKey, rotated)
                    cacheSourceDims[cacheKey] = bounds.outWidth to bounds.outHeight
                    return DecodedMedia(rotated, MediaKind.IMAGE, false, null,
                        bounds.outWidth, bounds.outHeight, "bitmap-uri", true)
                }
                return missing(MediaKind.IMAGE, label, "Foto tidak bisa dibuka", maxW, maxH)
            } catch (e: OutOfMemoryError) { sample *= 2 }
            catch (e: Exception) {
                return missing(MediaKind.IMAGE, label, "Gagal decode foto: ${e.javaClass.simpleName}", maxW, maxH)
            }
        }
        return missing(MediaKind.IMAGE, label, "Memori tidak cukup untuk foto ini", maxW, maxH)
    }

    private fun applyExifRotation(uri: Uri, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return applyOrientation(bmp, orientation)
    }

    private fun applyExifRotation(file: File, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return applyOrientation(bmp, orientation)
    }

    private fun applyOrientation(bmp: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            // Kombinasi putar+cermin (kamera depan): dulu lolos miring/terbalik.
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bmp
        }
        return runCatching {
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (out !== bmp) bmp.recycle()
            out
        }.getOrDefault(bmp)
    }

    // -- Video --------------------------------------------------------------

    fun probeVideo(file: File): VideoInfo? {
        if (!file.isFile) return null
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            fun meta(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0L
            VideoInfo(
                durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION),
                width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(),
                height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(),
                rotationDeg = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt(),
                hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            )
        } catch (e: Exception) { null } finally { runCatching { r.release() } }
    }

    /**
     * Frame video pada waktu sumber tertentu.
     * exact=false: keyframe terdekat (cepat, untuk scrub/preview).
     * exact=true : frame persis (lebih lambat, untuk export).
     * preferCodec=true mencoba jalur MediaCodec dulu; method di hasil
     * menyebutkan jalur yang benar-benar dipakai, tidak ditukar diam-diam.
     */
    fun videoFrame(file: File, timeMs: Long, maxW: Int, maxH: Int,
                   exact: Boolean = false, preferCodec: Boolean = false,
                   label: String = file.name): DecodedMedia {
        if (!file.isFile) return missing(MediaKind.VIDEO, label, "File video tidak ditemukan", maxW, maxH)
        val bucket = if (exact) timeMs else MediaMath.frameBucket(timeMs)
        val key = "vid|${file.absolutePath}|${file.length()}|${file.lastModified()}|$bucket|$maxW|$maxH|$exact"
        cache.get(key)?.let {
            val dims = cacheSourceDims[key] ?: (it.width to it.height)
            return DecodedMedia(it, MediaKind.VIDEO, false, null, dims.first, dims.second, "cache", true)
        }

        if (preferCodec) {
            val viaCodec = runCatching { videoFrameCodec(file, timeMs, maxW, maxH) }.getOrNull()
            if (viaCodec != null) {
                cache.put(key, viaCodec)
                cacheSourceDims[key] = viaCodec.width to viaCodec.height
                return DecodedMedia(viaCodec, MediaKind.VIDEO, false, null,
                    viaCodec.width, viaCodec.height, "codec", true)
            }
            // Jatuh ke retriever, tapi alasannya dicatat di hasil.
            val fallback = videoFrameRetriever(file, timeMs, maxW, maxH, exact, label)
            return fallback.copy(reason = listOfNotNull("Jalur codec gagal, dipakai retriever", fallback.reason)
                .joinToString("; "))
        }
        val result = videoFrameRetriever(file, timeMs, maxW, maxH, exact, label)
        if (!result.isPlaceholder) {
            cache.put(key, result.bitmap)
            cacheSourceDims[key] = result.sourceWidth to result.sourceHeight
            return result.copy(ownedByCache = true)
        }
        return result
    }

    private fun videoFrameRetriever(file: File, timeMs: Long, maxW: Int, maxH: Int,
                                    exact: Boolean, label: String): DecodedMedia {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val clampedMs = if (durationMs > 0) timeMs.coerceIn(0, max(0L, durationMs - 1)) else max(0L, timeMs)
            val option = if (exact) MediaMetadataRetriever.OPTION_CLOSEST
                         else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            val metaW = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val metaH = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            // Frame berskala langsung dari decoder: frame 4K utuh = 33MB
            // sesaat, rawan OOM di RAM 4GB. getScaledFrameAtTime API 27+.
            var bmp: Bitmap? = null
            if (maxW > 0 && maxH > 0 && metaW > 0 && metaH > 0 &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val swap = rotation == 90 || rotation == 270
                val (tw, th) = MediaMath.fitSize(if (swap) metaH else metaW, if (swap) metaW else metaH, maxW, maxH)
                bmp = runCatching { r.getScaledFrameAtTime(clampedMs * 1000, option, tw, th) }.getOrNull()
            }
            if (bmp == null) {
                bmp = r.getFrameAtTime(clampedMs * 1000, option)
                    ?: r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return missing(MediaKind.VIDEO, label, "Frame video tidak bisa diambil", maxW, maxH)
            }
            val srcW = if (metaW > 0) metaW else bmp.width
            val srcH = if (metaH > 0) metaH else bmp.height
            if ((maxW > 0 && bmp.width > maxW) || (maxH > 0 && bmp.height > maxH)) {
                val (w, h) = MediaMath.fitSize(bmp.width, bmp.height,
                    if (maxW > 0) maxW else bmp.width, if (maxH > 0) maxH else bmp.height)
                val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            DecodedMedia(bmp, MediaKind.VIDEO, false, null, srcW, srcH, "retriever")
        } catch (e: Exception) {
            missing(MediaKind.VIDEO, label, "Video rusak / codec tidak didukung (${e.javaClass.simpleName})", maxW, maxH)
        } finally { runCatching { r.release() } }
    }

    /**
     * Frame persis via MediaExtractor + MediaCodec + ImageReader.
     * Mengembalikan null bila gagal/timeout — pemanggil yang memutuskan fallback.
     */
    fun videoFrameCodec(file: File, timeMs: Long, maxW: Int, maxH: Int, timeoutMs: Long = 3000): Bitmap? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var reader: ImageReader? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1; var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val srcW = format.getInteger(MediaFormat.KEY_WIDTH)
            val srcH = format.getInteger(MediaFormat.KEY_HEIGHT)
            // ImageReader ukuran sumber: video 4K = buffer YUV 12MB+ per
            // frame; di atas anggaran piksel serahkan ke retriever berskala.
            if (srcW.toLong() * srcH > maxPixels * 2) return null
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION))
                format.getInteger(MediaFormat.KEY_ROTATION) else 0
            val (outW, outH) = if (maxW > 0 && maxH > 0) MediaMath.fitSize(srcW, srcH, maxW, maxH) else srcW to srcH
            // ImageReader pada ukuran sumber (codec menulis ukuran sumber),
            // penskalaan dilakukan setelah konversi bitmap.
            reader = ImageReader.newInstance(srcW, srcH, ImageFormat.YUV_420_888, 2)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, reader.surface, null, 0)
            codec.start()
            val targetUs = max(0L, timeMs) * 1000
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = codec.getInputBuffer(inIndex)
                        val size = if (buf != null) extractor.readSampleData(buf, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex >= 0) {
                    val isTarget = info.presentationTimeUs >= targetUs ||
                        (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    codec.releaseOutputBuffer(outIndex, isTarget)
                    if (isTarget) {
                        // Beri waktu surface menulis image.
                        var image = reader.acquireLatestImage()
                        var tries = 0
                        while (image == null && tries < 20) { Thread.sleep(5); image = reader.acquireLatestImage(); tries++ }
                        if (image == null) return null
                        // Image bisa frame sebelumnya yang belum terambil;
                        // timestamp jauh dari target = frame basi, tolak.
                        if (abs(image.timestamp - targetUs) > 1_000_000L &&
                            info.presentationTimeUs >= targetUs) {
                            image.close(); return null
                        }
                        var bmp = image.use { yuv420ToBitmap(it) } ?: return null
                        if (rotation != 0) {
                            val m = Matrix().apply { postRotate(rotation.toFloat()) }
                            val rotated = runCatching {
                                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                            }.getOrNull()
                            if (rotated != null && rotated !== bmp) { bmp.recycle(); bmp = rotated }
                        }
                        if (bmp.width != outW || bmp.height != outH) {
                            val scaled = Bitmap.createScaledBitmap(bmp, outW, outH, true)
                            if (scaled !== bmp) bmp.recycle()
                            return scaled
                        }
                        return bmp
                    }
                } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // Format berubah: lanjut, ukuran ImageReader tetap sumber.
                }
            }
            return null
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            runCatching { reader?.close() }; runCatching { extractor.release() }
        }
    }

    private fun yuv420ToBitmap(image: android.media.Image): Bitmap? {
        val w = image.width; val h = image.height
        val planes = image.planes
        if (planes.size < 3) return null
        if (w <= 0 || h <= 0) return null
        val nv21 = ByteArray(w * h + (w / 2) * (h / 2) * 2)
        // Bidang Y.
        val yPlane = planes[0]
        val yBuf = yPlane.buffer
        var pos = 0
        for (row in 0 until h) {
            yBuf.position(row * yPlane.rowStride)
            yBuf.get(nv21, pos, w); pos += w
        }
        // Bidang VU selang-seling (NV21) dari U/V dengan pixelStride.
        val uPlane = planes[1]; val vPlane = planes[2]
        val chromaH = h / 2; val chromaW = w / 2
        val uBuf = uPlane.buffer; val vBuf = vPlane.buffer
        for (row in 0 until chromaH) {
            for (col in 0 until chromaW) {
                nv21[pos++] = vBuf.get(row * vPlane.rowStride + col * vPlane.pixelStride)
                nv21[pos++] = uBuf.get(row * uPlane.rowStride + col * uPlane.pixelStride)
            }
        }
        val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        val out = ByteArrayOutputStream()
        if (!yuv.compressToJpeg(Rect(0, 0, w, h), 92, out)) return null
        val bytes = out.toByteArray()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    // -- Gambar ke canvas tanpa gepeng --------------------------------------

    /**
     * Gambar bitmap ke rect tujuan sesuai fill mode. FILL crop tengah
     * (anti-gepeng), FIT letterbox di dalam rect, STRETCH apa adanya.
     */
    fun drawMedia(canvas: Canvas, bitmap: Bitmap, dst: RectF, mode: MediaFillMode,
                  paint: Paint? = null, focusX: Float = 0.5f, focusY: Float = 0.5f) {
        val p = paint ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        when (mode) {
            MediaFillMode.STRETCH -> canvas.drawBitmap(bitmap, null, dst, p)
            MediaFillMode.FILL -> {
                val src = MediaMath.sourceRect(bitmap.width, bitmap.height,
                    dst.width().roundToInt(), dst.height().roundToInt(), mode, focusX, focusY)
                canvas.drawBitmap(bitmap, Rect(src.left, src.top, src.right, src.bottom), dst, p)
            }
            MediaFillMode.FIT -> {
                val (w, h) = MediaMath.fitSize(bitmap.width, bitmap.height,
                    dst.width().roundToInt(), dst.height().roundToInt())
                val left = dst.left + (dst.width() - w) / 2f
                val top = dst.top + (dst.height() - h) / 2f
                canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h), p)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Font: dari paket preset / cache lokal. Unduhan disuntik pemanggil
// (lewat jalur API yang sudah ada) — engine ini tidak menyimpan alamat apa pun.
// ---------------------------------------------------------------------------

/** Pemanggil mengunduh font ke dest (file .part) dan mengembalikan true bila utuh. */
fun interface FontDownloader {
    fun download(ref: FontRef, dest: File): Boolean
}

data class FontResult(
    val typeface: Typeface,
    /** true hanya bila font persis yang diminta berhasil dimuat. */
    val exact: Boolean,
    val reason: String?
)

class FontStore(
    context: Context,
    /** Folder paket preset yang sedang dibuka (font impor biasanya di sini). */
    @Volatile var packageDir: File? = null,
    /**
     * Pengunduh font. Bawaan GoogleFontDownloader (lawful: Google Fonts /
     * keluarga terbuka dikenal; komersial ditolak jujur). Suntik null lewat
     * [noDownloader] bila mode offline total diinginkan.
     */
    private val downloader: FontDownloader? = GoogleFontDownloader()
) {
    private val cacheDir = File(context.applicationContext.cacheDir, "fonts").apply { mkdirs() }
    private val loaded = ConcurrentHashMap<String, FontResult>()
    private val ensureLock = Any()

    companion object {
        fun noDownloader(context: Context, packageDir: File? = null): FontStore =
            FontStore(context, packageDir, null)
    }

    private fun key(ref: FontRef) = "${ref.kind}|${ref.name.lowercase()}|${ref.weight}|${ref.italic}"

    /** (file, persis?) — stem keluarga sama tapi weight beda BUKAN persis. */
    private fun findInPackage(ref: FontRef): Pair<File, Boolean>? {
        val dir = packageDir ?: return null
        if (!dir.isDirectory) return null
        val wanted = listOf(ref.name, File(ref.name).name).map { it.lowercase() }.toSet()
        val stem = ref.name.substringBeforeLast('.').lowercase()
        val familyStem = FontLicense.familyStem(ref.name)
        var familyMatch: File? = null
        var visited = 0
        val exact = runCatching {
            dir.walkTopDown().maxDepth(4).firstOrNull { f ->
                if (++visited > 2000) return@firstOrNull false
                if (!f.isFile || MediaMath.detectKind(f.name) != MediaKind.FONT) return@firstOrNull false
                // woff/woff2 tidak bisa dibaca Typeface Android: lewati jujur.
                if (f.extension.lowercase() in setOf("woff", "woff2")) return@firstOrNull false
                val fStem = f.name.substringBeforeLast('.').lowercase()
                if (f.name.lowercase() in wanted || fStem == stem) true
                else {
                    if (familyMatch == null && FontLicense.familyStem(f.name) == familyStem &&
                        MediaMath.fontWeightFromName(f.name) == ref.weight &&
                        MediaMath.italicFromName(f.name) == ref.italic) familyMatch = f
                    false
                }
            }
        }.getOrNull()
        if (exact != null) return exact to true
        // Keluarga+weight+italic sama dari nama file lain: cukup persis.
        return familyMatch?.let { it to true }
    }

    private fun fromFile(file: File, ref: FontRef, exact: Boolean = true,
                         note: String? = null): FontResult? = runCatching {
        val base = Typeface.createFromFile(file)
        // createFromFile file rusak mengembalikan DEFAULT tanpa exception di
        // sebagian versi: deteksi lewat perbandingan tidak bisa diandalkan,
        // jadi validasi magic sfnt dulu.
        val head = ByteArray(4)
        val read = file.inputStream().use { it.read(head) }
        if (read < 4 || !GoogleFontsCss.isSfnt(head)) return@runCatching null
        val styled = Typeface.create(base, ref.weight, ref.italic)
        FontResult(styled, exact, note)
    }.getOrNull()

    /**
     * Muat font tanpa jaringan: paket preset -> cache unduhan -> font sistem
     * bernama sama -> default. exact/reason selalu jujur.
     */
    fun resolve(ref: FontRef): FontResult {
        if (ref.name.isBlank()) return FontResult(Typeface.DEFAULT, false, "Nama font kosong di preset")
        loaded[key(ref)]?.let { return it }
        val result = findInPackage(ref)?.let { (f, exact) -> fromFile(f, ref, exact) }
            ?: File(cacheDir, ref.cacheFileName()).takeIf { it.isFile && it.length() > 0 }
                ?.let { fromFile(it, ref) }
            ?: systemTypeface(ref)
            ?: FontResult(
                Typeface.create(Typeface.DEFAULT, ref.weight, ref.italic), false,
                FontLicense.manualReason(ref).ifBlank {
                    "Font '${ref.name}' tidak ada di paket/cache; dipakai font bawaan"
                }
            )
        // Hanya cache hasil exact supaya unduhan berikutnya bisa mengganti fallback.
        if (result.exact) loaded[key(ref)] = result
        return result
    }

    private fun systemTypeface(ref: FontRef): FontResult? {
        val family = when (ref.name.lowercase()) {
            "roboto", "sans", "sans-serif" -> Typeface.SANS_SERIF
            "serif" -> Typeface.SERIF
            "monospace", "mono" -> Typeface.MONOSPACE
            else -> return null
        }
        // Keluarga sistem memang yang diminta, tapi bobot persis belum tentu ada.
        return FontResult(Typeface.create(family, ref.weight, ref.italic), ref.weight in 400..700,
            if (ref.weight in 400..700) null else "Bobot ${ref.weight} didekati font sistem")
    }

    /**
     * Pastikan font ada di cache (unduh bila downloader disediakan).
     * BLOKIR — panggil dari thread latar. Mengembalikan hasil akhir resolve().
     */
    fun ensure(ref: FontRef): FontResult = synchronized(ensureLock) {
        // Di dalam kunci: dua thread ensure font sama tidak balapan file .part.
        val current = resolve(ref)
        if (current.exact) return@synchronized current
        val dl = downloader ?: return@synchronized current.copy(
            reason = (current.reason ?: "") + " (tidak ada pengunduh font)")
        val dest = File(cacheDir, ref.cacheFileName())
        val part = File(cacheDir, ref.cacheFileName() + ".part")
        var note: String? = null
        var exactVariant = true
        val ok = runCatching {
            part.delete()
            val downloaded = if (dl is GoogleFontDownloader) {
                when (val outcome = dl.downloadDetailed(ref, part)) {
                    is FontDownloadOutcome.Downloaded -> {
                        exactVariant = outcome.exactVariant; note = outcome.note; true
                    }
                    is FontDownloadOutcome.ManualRequired -> { note = outcome.reason; false }
                    is FontDownloadOutcome.Failed -> { note = outcome.reason; false }
                }
            } else dl.download(ref, part)
            downloaded && part.isFile && part.length() > 0 &&
                fromFile(part, ref) != null && run { dest.delete(); part.renameTo(dest) }
        }.getOrDefault(false)
        if (!ok) {
            part.delete()
            return@synchronized current.copy(
                reason = note ?: "Unduh font '${ref.name}' gagal; dipakai font bawaan")
        }
        loaded.remove(key(ref))
        val resolved = resolve(ref)
        // Varian unduhan 400 untuk permintaan 900 bukan persis, walau file ada.
        if (!exactVariant && resolved.exact) resolved.copy(exact = false, reason = note)
        else resolved
    }

    /**
     * Import manual file font pilihan user (jalur komersial/unknown).
     * Menyalin ke cache setelah validasi sfnt; false + tidak ada file
     * setengah jadi bila file bukan font yang bisa dibaca Android.
     */
    fun importManual(ref: FontRef, source: File): FontResult = synchronized(ensureLock) {
        val current = resolve(ref)
        if (!source.isFile) return@synchronized current.copy(
            reason = "File font pilihan tidak ditemukan")
        if (source.extension.lowercase() in setOf("woff", "woff2"))
            return@synchronized current.copy(
                reason = "Format woff/woff2 tidak bisa dibaca Android; pakai TTF/OTF")
        if (source.length() > 32L * 1024 * 1024)
            return@synchronized current.copy(reason = "File font terlalu besar (>32MB)")
        val dest = File(cacheDir, ref.cacheFileName())
        val part = File(cacheDir, ref.cacheFileName() + ".part")
        val ok = runCatching {
            source.inputStream().use { input ->
                part.outputStream().use { input.copyTo(it) }
            }
            fromFile(part, ref) != null && run { dest.delete(); part.renameTo(dest) }
        }.getOrDefault(false)
        if (!ok) {
            part.delete()
            return@synchronized current.copy(
                reason = "File '${source.name}' bukan font TTF/OTF yang valid")
        }
        loaded.remove(key(ref))
        resolve(ref)
    }

    fun clearCache() { loaded.clear() }
}

// ---------------------------------------------------------------------------
// Raster teks: multiline, align, wrap, stroke, shadow, letter spacing.
// ---------------------------------------------------------------------------

enum class TextAlign { LEFT, CENTER, RIGHT, JUSTIFY }

data class TextSpec(
    val content: String,
    val sizePx: Float = 48f,
    val color: Int = Color.WHITE,
    val align: TextAlign = TextAlign.CENTER,
    /** Lebar wrap (wrapWidth preset); <=0 berarti tanpa wrap. */
    val wrapWidthPx: Int = 0,
    val lineSpacingMultiplier: Float = 1.0f,
    val letterSpacingEm: Float = 0f,
    val strokeColor: Int? = null,
    val strokeWidthPx: Float = 0f,
    val shadowColor: Int? = null,
    val shadowRadiusPx: Float = 0f,
    val shadowDxPx: Float = 0f,
    val shadowDyPx: Float = 0f,
    val maxLines: Int = 0
) {
    companion object {
        fun parseAlign(raw: String?): TextAlign = when (raw?.trim()?.lowercase()) {
            "left", "start" -> TextAlign.LEFT
            "right", "end" -> TextAlign.RIGHT
            "justify" -> TextAlign.JUSTIFY
            else -> TextAlign.CENTER
        }
    }
}

object TextRaster {
    // 2048 + cap piksel MediaMath: raster 4096x4096 = 64MB, OOM RAM 4GB.
    private const val MAX_DIM = MediaMath.MAX_RASTER_DIM

    private fun paint(spec: TextSpec, typeface: Typeface, stroke: Boolean): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = spec.sizePx.coerceIn(4f, 1024f)
            letterSpacing = spec.letterSpacingEm
            if (stroke) {
                style = Paint.Style.STROKE
                strokeWidth = spec.strokeWidthPx
                strokeJoin = Paint.Join.ROUND
                color = spec.strokeColor ?: Color.BLACK
            } else {
                style = Paint.Style.FILL
                color = spec.color
                val sc = spec.shadowColor
                if (sc != null && spec.shadowRadiusPx > 0f) {
                    setShadowLayer(spec.shadowRadiusPx, spec.shadowDxPx, spec.shadowDyPx, sc)
                }
            }
        }

    private fun layout(spec: TextSpec, typeface: Typeface, stroke: Boolean, widthPx: Int): StaticLayout {
        // Align AM fisik (left = tepi kiri kotak), bukan start/end logis:
        // ALIGN_NORMAL/OPPOSITE membalik untuk teks RTL. StaticLayout tetap
        // menangani bidi/shaping Arab/Ibrani/Devanagari di dalam baris.
        val alignment = when (spec.align) {
            TextAlign.LEFT, TextAlign.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder
            .obtain(spec.content, 0, spec.content.length, paint(spec, typeface, stroke), widthPx)
            .setAlignment(alignment)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, spec.lineSpacingMultiplier.coerceIn(0.5f, 3f))
            .setIncludePad(false)
            // AM tidak meng-hyphenate: wrap per kata/grapheme saja.
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .apply {
                if (spec.maxLines > 0) setMaxLines(spec.maxLines)
                if (spec.align == TextAlign.JUSTIFY && Build.VERSION.SDK_INT >= 26)
                    setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            }
            .build()
    }

    /** Ukuran bitmap hasil raster (termasuk padding stroke/shadow). */
    fun measure(spec: TextSpec, typeface: Typeface): Pair<Int, Int> {
        if (spec.content.isEmpty()) return 2 to 2
        val probe = paint(spec, typeface, stroke = false)
        val longest = spec.content.split('\n').maxOfOrNull { probe.measureText(it) } ?: 0f
        val width = when {
            spec.wrapWidthPx > 0 -> min(spec.wrapWidthPx, MAX_DIM)
            else -> ceil(longest).toInt().coerceIn(1, MAX_DIM)
        }
        val lay = layout(spec, typeface, stroke = false, widthPx = width)
        val pad = padding(spec)
        return MediaMath.clampRasterSize(width + pad * 2, lay.height + pad * 2)
    }

    private fun padding(spec: TextSpec): Int {
        val strokePad = if (spec.strokeColor != null) ceil(spec.strokeWidthPx).toInt() else 0
        val shadowPad = if (spec.shadowColor != null)
            ceil(spec.shadowRadiusPx + max(abs(spec.shadowDxPx), abs(spec.shadowDyPx))).toInt() else 0
        return max(strokePad, shadowPad).coerceIn(0, 512)
    }

    /**
     * Raster teks jadi bitmap transparan. Stroke digambar dulu, fill+shadow
     * di atasnya. Teks kosong -> bitmap 2x2 transparan (bukan placeholder).
     */
    fun rasterize(spec: TextSpec, typeface: Typeface): Bitmap {
        if (spec.content.isEmpty()) return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val (w, h) = measure(spec, typeface)
        val pad = padding(spec)
        val contentWidth = (w - pad * 2).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // Bila cap raster memotong tinggi layout, kecilkan proporsional
        // (teks utuh lebih kecil) daripada terpotong di tengah baris.
        val layH = layout(spec, typeface, stroke = false, widthPx = contentWidth).height
        if (layH + pad * 2 > h && layH > 0) {
            val k = (h - pad * 2).toFloat() / layH
            canvas.translate(w / 2f, pad.toFloat())
            canvas.scale(k, k)
            canvas.translate(-contentWidth / 2f, 0f)
        } else {
            canvas.translate(pad.toFloat(), pad.toFloat())
        }
        if (spec.strokeColor != null && spec.strokeWidthPx > 0f) {
            layout(spec, typeface, stroke = true, widthPx = contentWidth).draw(canvas)
        }
        layout(spec, typeface, stroke = false, widthPx = contentWidth).draw(canvas)
        return bmp
    }
}

// ---------------------------------------------------------------------------
// Raster shape + mask.
// ---------------------------------------------------------------------------

enum class ShapeKind { RECT, ROUND_RECT, CIRCLE, ELLIPSE, TRIANGLE, STAR, POLYGON, HEART, LINE, PLUS, PIE, MULTIFOIL, CUSTOM, UNKNOWN }

data class ShapeSpec(
    val kind: ShapeKind,
    val widthPx: Int,
    val heightPx: Int,
    val fillColor: Int = Color.WHITE,
    /** Gradien linear opsional: warna awal->akhir, sudut derajat. */
    val gradientEndColor: Int? = null,
    val gradientAngleDeg: Float = 90f,
    val borderColor: Int? = null,
    val borderWidthPx: Float = 0f,
    val cornerRadiusPx: Float = 0f,
    val sides: Int = 5,
    val starInnerRatio: Float = 0.5f,
    val shadowColor: Int? = null,
    val shadowRadiusPx: Float = 0f,
    val shadowDxPx: Float = 0f,
    val shadowDyPx: Float = 0f,
    /** Titik path custom ternormalisasi 0..1 terhadap kotak shape. */
    val customPoints: List<Pair<Float, Float>> = emptyList(),
    /** Atribut s mentah bila tidak dikenal: pemanggil wajib memperingatkan. */
    val unknownRaw: String? = null,
    /** Ketebalan batang .plus (stemSize preset), 0 = bawaan seperempat kotak. */
    val stemSizePx: Float = 0f,
    /** Sudut sapuan .pie derajat. */
    val sweepDeg: Float = 270f
) {
    val recognized: Boolean get() = kind != ShapeKind.UNKNOWN
    companion object {
        /** Atribut `s` shape preset: ".rect", ".roundrect", ".circle", dst. */
        fun parseKind(raw: String?): ShapeKind = when (raw?.trim()?.lowercase()?.removePrefix(".")) {
            "rect", "rectangle", "square" -> ShapeKind.RECT
            "roundrect", "roundedrect", "roundedrectangle", "callout.roundrect" -> ShapeKind.ROUND_RECT
            "circle" -> ShapeKind.CIRCLE
            "ellipse", "oval" -> ShapeKind.ELLIPSE
            "triangle" -> ShapeKind.TRIANGLE
            "star" -> ShapeKind.STAR
            "polygon", "poly", "pentagon", "hexagon" -> ShapeKind.POLYGON
            "heart" -> ShapeKind.HEART
            "line" -> ShapeKind.LINE
            "plus" -> ShapeKind.PLUS
            "pie" -> ShapeKind.PIE
            "multifoil" -> ShapeKind.MULTIFOIL
            else -> ShapeKind.UNKNOWN
        }
    }
}

object ShapeRaster {
    private const val MAX_DIM = MediaMath.MAX_RASTER_DIM

    fun path(spec: ShapeSpec, insetPx: Float = 0f): Path {
        val w = spec.widthPx.toFloat(); val h = spec.heightPx.toFloat()
        val rect = RectF(insetPx, insetPx, w - insetPx, h - insetPx)
        val p = Path()
        when (spec.kind) {
            ShapeKind.RECT, ShapeKind.UNKNOWN -> p.addRect(rect, Path.Direction.CW)
            ShapeKind.ROUND_RECT -> {
                val r = spec.cornerRadiusPx.coerceIn(0f, min(w, h) / 2f)
                p.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            ShapeKind.CIRCLE -> {
                val r = min(rect.width(), rect.height()) / 2f
                p.addCircle(rect.centerX(), rect.centerY(), r, Path.Direction.CW)
            }
            ShapeKind.ELLIPSE -> p.addOval(rect, Path.Direction.CW)
            ShapeKind.TRIANGLE, ShapeKind.STAR, ShapeKind.POLYGON -> {
                val sides = if (spec.kind == ShapeKind.TRIANGLE) 3 else spec.sides
                val inner = if (spec.kind == ShapeKind.STAR) spec.starInnerRatio else 1f
                val pts = MediaMath.polygonPoints(
                    rect.centerX(), rect.centerY(), min(rect.width(), rect.height()) / 2f, sides, inner)
                pts.forEachIndexed { i, (x, y) -> if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
                p.close()
            }
            ShapeKind.HEART -> {
                val cx = rect.centerX(); val top = rect.top; val bottom = rect.bottom
                val left = rect.left; val right = rect.right
                p.moveTo(cx, bottom)
                p.cubicTo(left, bottom - rect.height() * 0.35f, left, top + rect.height() * 0.05f,
                    cx - rect.width() * 0.25f, top + rect.height() * 0.05f)
                p.cubicTo(cx - rect.width() * 0.08f, top + rect.height() * 0.05f, cx, top + rect.height() * 0.18f,
                    cx, top + rect.height() * 0.30f)
                p.cubicTo(cx, top + rect.height() * 0.18f, cx + rect.width() * 0.08f, top + rect.height() * 0.05f,
                    cx + rect.width() * 0.25f, top + rect.height() * 0.05f)
                p.cubicTo(right, top + rect.height() * 0.05f, right, bottom - rect.height() * 0.35f, cx, bottom)
                p.close()
            }
            ShapeKind.LINE -> {
                p.moveTo(rect.left, rect.centerY()); p.lineTo(rect.right, rect.centerY())
            }
            ShapeKind.PLUS -> {
                val stem = if (spec.stemSizePx > 0f) spec.stemSizePx
                    else min(rect.width(), rect.height()) / 3f
                val a = (stem / 2f).coerceIn(1f, min(rect.width(), rect.height()) / 2f)
                p.addRect(RectF(rect.centerX() - a, rect.top, rect.centerX() + a, rect.bottom), Path.Direction.CW)
                p.addRect(RectF(rect.left, rect.centerY() - a, rect.right, rect.centerY() + a), Path.Direction.CW)
            }
            ShapeKind.PIE -> {
                p.moveTo(rect.centerX(), rect.centerY())
                p.arcTo(rect, -90f, spec.sweepDeg.coerceIn(1f, 360f), false)
                p.close()
            }
            ShapeKind.MULTIFOIL -> {
                // Bunga multifoil: lingkaran kecil mengelilingi pusat.
                val lobes = spec.sides.coerceIn(3, 12)
                val ringR = min(rect.width(), rect.height()) / 4f
                for (i in 0 until lobes) {
                    val a = Math.toRadians(-90.0 + i * 360.0 / lobes)
                    p.addCircle(
                        (rect.centerX() + ringR * cos(a)).toFloat(),
                        (rect.centerY() + ringR * sin(a)).toFloat(),
                        ringR, Path.Direction.CW)
                }
                p.addCircle(rect.centerX(), rect.centerY(), ringR, Path.Direction.CW)
            }
            ShapeKind.CUSTOM -> {
                spec.customPoints.forEachIndexed { i, (nx, ny) ->
                    val x = rect.left + nx.coerceIn(0f, 1f) * rect.width()
                    val y = rect.top + ny.coerceIn(0f, 1f) * rect.height()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                if (spec.customPoints.size > 2) p.close()
            }
        }
        return p
    }

    /**
     * Raster shape. UNKNOWN digambar sebagai rect — pemanggil wajib
     * menampilkan peringatan shape tak dikenal (jangan diam-diam).
     */
    fun rasterize(spec: ShapeSpec): Bitmap {
        val (w, h) = MediaMath.clampRasterSize(spec.widthPx, spec.heightPx)
        val sized = spec.copy(widthPx = w, heightPx = h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val borderInset = if (spec.borderColor != null) spec.borderWidthPx / 2f else 0f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = spec.fillColor
            val end = spec.gradientEndColor
            if (end != null) {
                val a = Math.toRadians(spec.gradientAngleDeg.toDouble())
                val dx = (cos(a) * w / 2).toFloat(); val dy = (sin(a) * h / 2).toFloat()
                shader = LinearGradient(w / 2f - dx, h / 2f - dy, w / 2f + dx, h / 2f + dy,
                    spec.fillColor, end, Shader.TileMode.CLAMP)
            }
            val sc = spec.shadowColor
            if (sc != null && spec.shadowRadiusPx > 0f) {
                setShadowLayer(spec.shadowRadiusPx, spec.shadowDxPx, spec.shadowDyPx, sc)
            }
        }
        if (spec.kind == ShapeKind.LINE) {
            fillPaint.style = Paint.Style.STROKE
            fillPaint.strokeWidth = max(1f, spec.borderWidthPx)
            fillPaint.strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(path(sized, borderInset), fillPaint)
        if (spec.borderColor != null && spec.borderWidthPx > 0f && spec.kind != ShapeKind.LINE) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = spec.borderColor
                strokeWidth = spec.borderWidthPx; strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(path(sized, borderInset), borderPaint)
        }
        return bmp
    }

    /**
     * Terapkan mask (alpha mask = area terlihat). invert membalik,
     * featherPx melembutkan tepi. Hasil bitmap baru seukuran content.
     */
    fun applyMask(content: Bitmap, mask: Bitmap, invert: Boolean = false, featherPx: Float = 0f): Bitmap {
        require(content.width.toLong() * content.height <= MediaMath.MAX_RASTER_PIXELS * 2) {
            "Mask terlalu besar untuk memori: ${content.width}x${content.height}"
        }
        val out = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(content, 0f, 0f, null)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(if (invert) PorterDuff.Mode.DST_OUT else PorterDuff.Mode.DST_IN)
            if (featherPx > 0f) maskFilter = BlurMaskFilter(featherPx, BlurMaskFilter.Blur.NORMAL)
        }
        val dst = RectF(0f, 0f, content.width.toFloat(), content.height.toFloat())
        canvas.drawBitmap(mask, null, dst, maskPaint)
        return out
    }
}

// ---------------------------------------------------------------------------
// Audio: clock scene + pool MediaPlayer per layer audio.
// ---------------------------------------------------------------------------

/** Clock posisi scene, bebas dari frame rate render, sadar kecepatan. */
class PlaybackClock {
    @Volatile private var baseSceneMs = 0L
    @Volatile private var baseRealtimeMs = 0L
    @Volatile var playing = false; private set
    @Volatile var rate: Float = 1f; private set
    /** Batas akhir scene; 0 = tanpa batas. */
    @Volatile var durationMs: Long = 0

    fun start(fromSceneMs: Long, rate: Float = this.rate) {
        baseSceneMs = fromSceneMs
        baseRealtimeMs = SystemClock.elapsedRealtime()
        this.rate = sanitizeRate(rate)
        playing = true
    }

    fun pause(): Long {
        val now = positionMs()
        baseSceneMs = now; playing = false
        return now
    }

    fun seek(sceneMs: Long) {
        baseSceneMs = clamp(sceneMs)
        baseRealtimeMs = SystemClock.elapsedRealtime()
    }

    fun setRate(rate: Float) {
        baseSceneMs = positionMs()
        baseRealtimeMs = SystemClock.elapsedRealtime()
        this.rate = sanitizeRate(rate)
    }

    fun positionMs(): Long {
        val raw = if (playing)
            baseSceneMs + ((SystemClock.elapsedRealtime() - baseRealtimeMs) * rate).toLong()
        else baseSceneMs
        return clamp(raw)
    }

    fun atEnd(): Boolean = durationMs > 0 && positionMs() >= durationMs

    private fun clamp(ms: Long): Long =
        if (durationMs > 0) ms.coerceIn(0, durationMs) else ms.coerceAtLeast(0)

    private fun sanitizeRate(r: Float): Float =
        if (r.isFinite() && r > 0f) r.coerceIn(0.1f, 4f) else 1f
}

data class AudioTrackSpec(
    val id: String,
    val file: File?,
    val uri: Uri? = null,
    val layerStartMs: Long = 0,
    val layerEndMs: Long = Long.MAX_VALUE / 4,
    /** Trim di file sumber. */
    val inTimeMs: Long = 0,
    val outTimeMs: Long = 0,
    val gain: Float = 1f,
    val loop: Boolean = false,
    val label: String = id,
    /** Keyframe <gain> preset; kosong = gain konstan. */
    val gainKf: List<Kf> = emptyList(),
    /** Rate sumber per waktu scene (speed embedScene leluhur). */
    val rate: Float = 1f
) {
    /** Gain efektif pada waktu scene (keyframe ternormalisasi durasi layer). */
    fun gainAtScene(sceneMs: Long): Float {
        if (gainKf.isEmpty()) return MediaMath.clampGain(gain)
        val dur = (layerEndMs - layerStartMs).coerceAtLeast(1)
        val tn = (sceneMs - layerStartMs).toFloat() / dur
        return MediaMath.gainAtKf(gainKf, tn, gain)
    }
}

/**
 * Pool player audio preset. Semua metode aman dipanggil dari thread UI
 * kecuali prepareAll (prepare sinkron) — panggil itu dari thread latar,
 * atau pakai prepareAllAsync. Error per track dilaporkan via onError,
 * tidak menelan diam-diam dan tidak menjatuhkan track lain.
 */
class AudioEngine(private val context: Context) {
    private class Slot(val spec: AudioTrackSpec, val player: MediaPlayer) {
        @Volatile var prepared = false
        @Volatile var failed: String? = null
        @Volatile var warning: String? = null
        @Volatile var startedForSceneMs: Long = -1
        @Volatile var effectiveInMs: Long = spec.inTimeMs.coerceAtLeast(0)
        @Volatile var lastSeekRealtimeMs: Long = 0
        @Volatile var appliedRate: Float = -1f
        val doneOnce = AtomicBoolean(false)
    }

    private val slots = ConcurrentHashMap<String, Slot>()
    @Volatile var onError: ((trackId: String, reason: String) -> Unit)? = null
    @Volatile var muted = false
    @Volatile var masterVolume = 1f

    fun trackIds(): Set<String> = slots.keys.toSet()
    fun failures(): Map<String, String> =
        slots.values.mapNotNull { s -> s.failed?.let { s.spec.id to it } }.toMap()

    /** Peringatan tidak fatal (mis. inTime di-reset karena file segmen). */
    fun warnings(): Map<String, String> =
        slots.values.mapNotNull { s -> s.warning?.let { s.spec.id to it } }.toMap()

    /** Siapkan semua track (prepare sinkron — thread latar). */
    fun prepareAll(specs: List<AudioTrackSpec>) {
        releaseAll()
        for (spec in specs) prepareOne(spec, async = false)
    }

    fun prepareAllAsync(specs: List<AudioTrackSpec>, onReady: (failures: Map<String, String>) -> Unit) {
        releaseAll()
        val gen = generation.get()
        if (specs.isEmpty()) { onReady(emptyMap()); return }
        val remaining = AtomicInteger(specs.size)
        for (spec in specs) {
            prepareOne(spec, async = true) {
                // onReady tepat sekali, dan tidak untuk generasi yang sudah
                // diganti releaseAll/prepare berikutnya.
                if (remaining.decrementAndGet() == 0 && generation.get() == gen)
                    onReady(failures())
            }
        }
    }

    private val generation = AtomicInteger(0)

    private fun prepareOne(spec: AudioTrackSpec, async: Boolean, onDone: () -> Unit = {}) {
        val player = MediaPlayer()
        val slot = Slot(spec, player)
        // Id duplikat: player lama dilepas, bukan bocor tertimpa map.
        slots.put(spec.id, slot)?.let { old ->
            runCatching { old.player.stop() }; runCatching { old.player.release() }
        }
        fun done() { if (slot.doneOnce.compareAndSet(false, true)) onDone() }
        fun onPrepared() {
            slot.prepared = true
            // inTime di luar durasi / file sudah segmen: reset ke 0 + warning.
            val duration = runCatching { player.duration.toLong() }.getOrDefault(0)
            val segMs = (spec.layerEndMs - spec.layerStartMs).coerceAtLeast(0)
            val (eff, reset) = MediaMath.effectiveInTimeMs(spec.inTimeMs, duration, segMs, spec.rate)
            slot.effectiveInMs = eff
            if (reset) slot.warning =
                "inTime ${spec.inTimeMs}ms di luar file audio '${spec.label}' " +
                    "(${duration}ms); dimulai dari 0"
            if (async) done()
        }
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            // Loop segmen ditangani manual di syncTo: isLooping MediaPlayer
            // mengulang SELURUH file, mengabaikan inTime/outTime preset.
            player.isLooping = false
            player.setOnErrorListener { _, what, extra ->
                if (slot.failed == null) {
                    slot.failed = "MediaPlayer error what=$what extra=$extra"
                    onError?.invoke(spec.id, slot.failed!!)
                }
                if (async) done()
                true
            }
            when {
                spec.file != null && spec.file.isFile -> player.setDataSource(spec.file.absolutePath)
                spec.uri != null -> player.setDataSource(context.applicationContext, spec.uri)
                else -> {
                    slot.failed = "File audio '${spec.label}' tidak ditemukan"
                    onError?.invoke(spec.id, slot.failed!!)
                    if (async) done()
                    return
                }
            }
            if (async) {
                player.setOnPreparedListener { onPrepared() }
                player.prepareAsync()
            } else {
                player.prepare()
                onPrepared()
            }
        } catch (e: Exception) {
            slot.failed = "Audio '${spec.label}' gagal disiapkan: ${e.javaClass.simpleName}"
            onError?.invoke(spec.id, slot.failed!!)
            if (async) done()
        }
    }

    /**
     * Selaraskan semua track ke posisi scene. Panggil saat play/pause/seek
     * dan berkala (tiap frame) untuk gain/drift.
     * transportRate = kecepatan transport; rate efektif track =
     * spec.rate * transportRate. Gain >1 terpotong 1 di preview
     * (MediaPlayer maks 1); gain penuh hanya di export.
     */
    fun syncTo(sceneMs: Long, playing: Boolean, transportRate: Float = 1f,
               gainAt: (AudioTrackSpec, Long) -> Float = { s, t -> s.gainAtScene(t) }) {
        val tRate = if (transportRate.isFinite() && transportRate > 0f) transportRate else 1f
        for (slot in slots.values) {
            if (!slot.prepared || slot.failed != null) continue
            val spec = slot.spec
            // Layer aktif [start, end): di end persis sudah tidak bunyi.
            val active = sceneMs >= spec.layerStartMs && sceneMs < spec.layerEndMs
            try {
                if (!active || !playing) {
                    if (slot.player.isPlaying) slot.player.pause()
                    if (!active) slot.startedForSceneMs = -1
                    continue
                }
                val rate = (if (spec.rate.isFinite() && spec.rate > 0f) spec.rate else 1f) * tRate
                var sourceMs = MediaMath.segmentSourceMs(
                    sceneMs, spec.layerStartMs, slot.effectiveInMs, rate)
                val outMs = if (spec.outTimeMs > spec.inTimeMs) spec.outTimeMs else Long.MAX_VALUE / 4
                val duration = slot.player.duration.toLong()
                val segEnd = minOf(outMs, if (duration > 0) duration else Long.MAX_VALUE / 4)
                if (sourceMs >= segEnd) {
                    if (!spec.loop) {
                        if (slot.player.isPlaying) slot.player.pause()
                        continue
                    }
                    // Loop di dalam segmen [effectiveIn, segEnd), bukan file utuh.
                    val segLen = (segEnd - slot.effectiveInMs).coerceAtLeast(1)
                    sourceMs = slot.effectiveInMs + (sourceMs - slot.effectiveInMs) % segLen
                }
                if (sourceMs < 0) {
                    if (slot.player.isPlaying) slot.player.pause()
                    continue
                }
                val volume = if (muted) 0f else
                    (MediaMath.clampGain(gainAt(spec, sceneMs)) *
                        masterVolume.coerceIn(0f, 1f)).coerceIn(0f, 1f)
                slot.player.setVolume(volume, volume)
                val drift = slot.player.currentPosition.toLong() - sourceMs
                if (!slot.player.isPlaying) {
                    slot.player.seekTo(sourceMs, MediaPlayer.SEEK_CLOSEST)
                    slot.lastSeekRealtimeMs = SystemClock.elapsedRealtime()
                    applyRate(slot, rate)
                    slot.player.start()
                    slot.startedForSceneMs = sceneMs
                } else if (abs(drift) > 600) {
                    // Seek keras hanya drift besar dan di-throttle: seek async
                    // beruntun tiap frame = audio glitch/seek storm.
                    val now = SystemClock.elapsedRealtime()
                    if (now - slot.lastSeekRealtimeMs > 300) {
                        slot.player.seekTo(sourceMs, MediaPlayer.SEEK_CLOSEST)
                        slot.lastSeekRealtimeMs = now
                    }
                    applyRate(slot, rate)
                } else if (abs(drift) > 60) {
                    // Drift sedang: kejar halus lewat rate +-3%, pitch tetap.
                    applyRate(slot, rate * if (drift > 0) 0.97f else 1.03f)
                } else {
                    applyRate(slot, rate)
                }
            } catch (e: IllegalStateException) {
                slot.failed = "Audio '${spec.label}' berhenti tidak wajar"
                onError?.invoke(spec.id, slot.failed!!)
            }
        }
    }

    private fun applyRate(slot: Slot, rate: Float) {
        val r = rate.coerceIn(0.1f, 4f)
        if (abs(slot.appliedRate - r) < 0.005f) return
        runCatching {
            slot.player.playbackParams = PlaybackParams().setSpeed(r).setPitch(1f)
            slot.appliedRate = r
        }
    }

    fun pauseAll() {
        for (slot in slots.values) {
            if (slot.prepared && slot.failed == null) {
                runCatching { if (slot.player.isPlaying) slot.player.pause() }
            }
        }
    }

    /** Posisi sumber track yang bunyi, untuk koreksi clock scene. */
    fun audibleSourceMs(): Pair<String, Long>? {
        for (slot in slots.values) {
            if (slot.prepared && slot.failed == null && runCatching { slot.player.isPlaying }.getOrDefault(false)) {
                return slot.spec.id to slot.player.currentPosition.toLong()
            }
        }
        return null
    }

    /**
     * Waktu scene menurut jam audio track yang bunyi (master clock):
     * frame boleh drop saat lag, audio tidak di-seek paksa. Track dengan
     * segmen terpanjang dipilih agar stabil, bukan urutan map acak.
     */
    fun masterSceneMs(): Long? {
        var best: Slot? = null
        var bestPos = 0L
        for (slot in slots.values) {
            if (!slot.prepared || slot.failed != null) continue
            if (!runCatching { slot.player.isPlaying }.getOrDefault(false)) continue
            val len = slot.spec.layerEndMs - slot.spec.layerStartMs
            val bestLen = best?.let { it.spec.layerEndMs - it.spec.layerStartMs } ?: -1
            if (len > bestLen) { best = slot; bestPos = slot.player.currentPosition.toLong() }
        }
        val slot = best ?: return null
        return MediaMath.segmentSceneMs(bestPos, slot.spec.layerStartMs,
            slot.effectiveInMs, slot.spec.rate)
    }

    fun releaseAll() {
        generation.incrementAndGet()
        for (slot in slots.values) {
            runCatching { slot.player.setOnPreparedListener(null) }
            runCatching { slot.player.setOnErrorListener(null) }
            runCatching { slot.player.stop() }
            runCatching { slot.player.release() }
        }
        slots.clear()
    }
}

// ---------------------------------------------------------------------------
// Jembatan dari model Player (Layer/Scene) — parser tidak diubah di lane ini.
// Atribut font/size/wrapWidth/align/inTime/outTime dibaca dari layer.attrs.
// ---------------------------------------------------------------------------

object MediaBridge {

    /** Satuan size teks AM = pt; 1pt = 2px kanvas (ruang desain 540pt). */
    const val TEXT_PT_TO_PX = 2f

    /** Font layer text: atribut `font`, fallback property font (parser lama). */
    fun fontRef(layer: Layer): FontRef =
        MediaMath.parseFontRef(layer.attrs["font"] ?: layer.props["font"]?.value)

    fun fillMode(layer: Layer): MediaFillMode = MediaMath.parseFillMode(layer.attrs["mediaFillMode"])

    private fun tn(layer: Layer, sceneMs: Long): Float {
        val dur = (min(layer.endMs, Long.MAX_VALUE / 4) - layer.startMs).coerceAtLeast(1)
        return ((sceneMs - layer.startMs).toFloat() / dur).coerceIn(0f, 1f)
    }

    private fun colorProp(layer: Layer, name: String, sceneMs: Long): Int? =
        propAt(layer.props[name], layer, sceneMs)?.let { PresetParser.parseColor(it) }

    fun textSpec(layer: Layer, sizePx: Float? = null, wrapWidthPx: Int? = null,
                 alignRaw: String? = null, color: Int? = null,
                 sceneMs: Long = layer.startMs): TextSpec {
        val fill = color ?: colorProp(layer, "fillColor", sceneMs) ?: Color.WHITE
        // Parser membongkar <border>/<shadow> jadi borderSize/borderColor/
        // borderEnabled + shadowSize/shadowColor/shadowEnabled (+keyframe).
        // Dulu bridge membaca kunci kompatibilitas warna saja dan mengarang
        // lebar 2px/radius 12px untuk semua preset.
        val t = tn(layer, sceneMs)
        val borderOn = layer.props["borderEnabled"]?.value != "false"
        val borderSize = propFloat(layer.props["borderSize"], t, 0f)
        val shadowOn = layer.props["shadowEnabled"]?.value != "false"
        val shadowSize = propFloat(layer.props["shadowSize"], t, 0f)
        return TextSpec(
            content = layer.content,
            // size attr AM dalam pt: dibaca sebagai px teks jadi separuh.
            sizePx = sizePx ?: (layer.attrs["size"]?.toFloatOrNull()?.times(TEXT_PT_TO_PX) ?: 36f),
            color = fill,
            align = TextSpec.parseAlign(alignRaw ?: layer.attrs["align"]),
            wrapWidthPx = wrapWidthPx ?: layer.attrs["wrapWidth"]?.toFloatOrNull()?.toInt() ?: 0,
            strokeColor = if (borderOn && borderSize > 0f)
                colorProp(layer, "borderColor", sceneMs) ?: Color.BLACK else null,
            strokeWidthPx = if (borderOn) borderSize else 0f,
            shadowColor = if (shadowOn && shadowSize > 0f)
                colorProp(layer, "shadowColor", sceneMs) ?: Color.argb(160, 0, 0, 0) else null,
            shadowRadiusPx = if (shadowOn) shadowSize else 0f,
            shadowDyPx = if (shadowOn && shadowSize > 0f) shadowSize / 3f else 0f
        )
    }

    fun shapeSpec(layer: Layer, widthPx: Int, heightPx: Int, fillColor: Int? = null,
                  sceneMs: Long = layer.startMs): ShapeSpec {
        val t = tn(layer, sceneMs)
        val isGradient = layer.fillType == "gradient" ||
            layer.props["gradientType"]?.value != null
        val gradStart = colorProp(layer, "gradientStartColor", sceneMs)
        val gradEnd = colorProp(layer, "gradientEndColor", sceneMs)
        val fill = fillColor ?: colorProp(layer, "fillColor", sceneMs)
            ?: gradStart ?: Color.WHITE
        val borderOn = layer.props["borderEnabled"]?.value != "false"
        val borderSize = propFloat(layer.props["borderSize"], t, 0f)
        val shadowOn = layer.props["shadowEnabled"]?.value != "false"
        val shadowSize = propFloat(layer.props["shadowSize"], t, 0f)
        val kind = ShapeSpec.parseKind(layer.shape)
        return ShapeSpec(
            kind = kind,
            widthPx = widthPx, heightPx = heightPx,
            fillColor = if (isGradient && gradStart != null) gradStart else fill,
            // Dulu gradientEnd diisi warna AWAL (kunci kompatibilitas
            // "gradient") sehingga gradien jadi warna solid.
            gradientEndColor = if (isGradient) gradEnd else null,
            cornerRadiusPx = propFloat(layer.props["cornerRadius"], t, 0f),
            sides = propFloat(layer.props["sideCount"], t,
                propFloat(layer.props["pointCount"], t, 5f)).roundToInt().coerceIn(3, 64),
            borderColor = if (borderOn && borderSize > 0f)
                colorProp(layer, "borderColor", sceneMs) ?: Color.BLACK else null,
            borderWidthPx = if (borderOn) borderSize else 0f,
            shadowColor = if (shadowOn && shadowSize > 0f)
                colorProp(layer, "shadowColor", sceneMs) ?: Color.argb(160, 0, 0, 0) else null,
            shadowRadiusPx = if (shadowOn) shadowSize else 0f,
            shadowDyPx = if (shadowOn && shadowSize > 0f) shadowSize / 3f else 0f,
            unknownRaw = if (kind == ShapeKind.UNKNOWN) layer.shape.ifBlank { "(kosong)" } else null,
            stemSizePx = propFloat(layer.props["stemSize"], t, 0f)
        )
    }

    fun audioSpec(layer: Layer, mediaDir: File?, mediaMap: Map<String, String>,
                  engine: MediaEngine, rate: Float = 1f): AudioTrackSpec =
        AudioTrackSpec(
            id = layer.id.ifBlank { layer.label },
            file = engine.resolveFile(layer.src, mediaDir, mediaMap),
            layerStartMs = layer.startMs, layerEndMs = layer.endMs,
            inTimeMs = layer.attrs["inTime"]?.toLongOrNull() ?: 0,
            outTimeMs = layer.attrs["outTime"]?.toLongOrNull() ?: 0,
            gain = gainBase(layer),
            label = layer.label.ifBlank { File(layer.src).name },
            gainKf = layer.props["gain"]?.kf.orEmpty(),
            rate = rate
        )

    /** Semua track audio scene termasuk di dalam embedScene (rate speed). */
    fun audioSpecs(scene: Scene, mediaDir: File?, engine: MediaEngine): List<AudioTrackSpec> {
        val out = mutableListOf<AudioTrackSpec>()
        fun walk(sc: Scene, rate: Float, offsetMs: Long) {
            for (layer in sc.layers) {
                when {
                    layer.tag == "audio" -> out += audioSpec(layer, mediaDir, sc.media, engine, rate)
                        .copy(layerStartMs = offsetMs + layer.startMs,
                            layerEndMs = offsetMs + min(layer.endMs, sc.totalMs))
                    layer.nested != null -> {
                        val speed = layer.attrs["speed"]?.toFloatOrNull()
                            ?.takeIf { it.isFinite() && it > 0f } ?: 1f
                        walk(layer.nested, rate * speed, offsetMs + layer.startMs)
                    }
                }
            }
        }
        walk(scene, 1f, 0)
        return out
    }

    /** Track export dari layer audio preset (trim + posisi scene). */
    fun exportAudioTrack(layer: Layer, mediaDir: File?, mediaMap: Map<String, String>,
                         engine: MediaEngine): ExportAudioTrack? {
        val file = engine.resolveFile(layer.src, mediaDir, mediaMap) ?: return null
        return ExportAudioTrack(
            file = file,
            sceneStartMs = layer.startMs,
            inTimeMs = layer.attrs["inTime"]?.toLongOrNull() ?: 0,
            outTimeMs = layer.attrs["outTime"]?.toLongOrNull() ?: 0,
            gain = gainAt(layer, layer.startMs),
            label = layer.label.ifBlank { file.name }
        )
    }

    /** Gain dasar: atribut volume/gain atau value prop gain, bawaan 1. */
    fun gainBase(layer: Layer): Float = MediaMath.clampGain(
        layer.attrs["volume"]?.toFloatOrNull()
            ?: layer.attrs["gain"]?.toFloatOrNull()
            ?: layer.props["gain"]?.value?.toFloatOrNull()
            ?: 1f
    )

    /**
     * Gain layer audio pada waktu scene. Keyframe <gain> hanya terbaca bila
     * parser menyimpannya ke props["gain"] — koordinasi parser: elemen anak
     * <gain><kf/></gain> saat ini dilewati (skip) sehingga gain selalu base.
     */
    fun gainAt(layer: Layer, sceneMs: Long): Float {
        val kfs = layer.props["gain"]?.kf.orEmpty()
        if (kfs.isEmpty()) return gainBase(layer)
        return MediaMath.gainAtKf(kfs, tnRaw(layer, sceneMs), gainBase(layer))
    }

    private fun tnRaw(layer: Layer, sceneMs: Long): Float {
        val dur = (min(layer.endMs, Long.MAX_VALUE / 4) - layer.startMs).coerceAtLeast(1)
        return (sceneMs - layer.startMs).toFloat() / dur
    }

    /** Waktu lokal embedScene: inTime + elapsed*speed, dibatasi outTime. */
    fun embedLocalMs(layer: Layer, sceneMs: Long): Long =
        MediaMath.embedLocalMs(
            sceneMs, layer.startMs,
            layer.attrs["inTime"]?.toLongOrNull() ?: 0,
            layer.attrs["outTime"]?.toLongOrNull() ?: 0,
            layer.attrs["speed"]?.toFloatOrNull() ?: 1f,
            layer.nested?.totalMs ?: 0
        )

    /** Semua FontRef unik scene termasuk nested, untuk preload sebelum play. */
    fun fontRefs(scene: Scene): List<FontRef> {
        val out = LinkedHashMap<String, FontRef>()
        fun walk(sc: Scene) {
            for (layer in sc.layers) {
                if (layer.tag == "text") {
                    val ref = fontRef(layer)
                    if (ref.name.isNotBlank())
                        out.putIfAbsent("${ref.kind}|${ref.name.lowercase()}|${ref.weight}|${ref.italic}", ref)
                }
                layer.nested?.let { walk(it) }
            }
        }
        walk(scene)
        return out.values.toList()
    }
}
