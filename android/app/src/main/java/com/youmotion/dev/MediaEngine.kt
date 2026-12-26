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
import android.media.ImageReader
import android.net.Uri
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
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
    /** Nama file cache yang aman, mis. "Roboto-900.ttf". */
    fun cacheFileName(): String {
        val base = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "font" }
        return "$base-$weight${if (italic) "i" else ""}.ttf"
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
            val w = srcW / (s * 2); val h = srcH / (s * 2)
            val fitsBox = srcW / s <= bw && srcH / s <= bh
            val fitsPixels = (srcW / s).toLong() * (srcH / s) <= maxPixels
            if (fitsBox && fitsPixels) break
            if (w < 1 || h < 1) break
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
            val name = params["name"].orEmpty().trim()
            val weight = params["weight"]?.toIntOrNull()?.coerceIn(100, 1000) ?: 400
            val italic = params["italic"] == "true" || params["style"] == "italic"
            val kind = when {
                s.startsWith("googlefonts", true) -> FontKind.GOOGLE
                s.startsWith("imported", true) -> FontKind.IMPORTED
                else -> FontKind.UNKNOWN
            }
            if (name.isNotBlank()) return FontRef(kind, name, weight, italic)
        }
        return FontRef(FontKind.SYSTEM, urlDecode(s.substringBefore('?')))
    }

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
    val method: String
)

data class VideoInfo(
    val durationMs: Long, val width: Int, val height: Int,
    val rotationDeg: Int, val hasAudio: Boolean, val mime: String?
)

class MediaEngine(context: Context) {
    private val appContext = context.applicationContext
    private val maxPixels = MediaMath.pixelBudget(Runtime.getRuntime().maxMemory())
    private val resolvedFiles = ConcurrentHashMap<String, File>()

    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L * 1024 * 1024, 64L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.byteCount.coerceAtLeast(1)
    }

    fun clearCache() { cache.evictAll(); resolvedFiles.clear() }
    fun cacheBytes(): Int = cache.size()

    // -- Resolusi file di paket preset -------------------------------------

    /**
     * Cari file media dari src layer. Urutan: path absolut, mediaDir/src,
     * mediaDir/nama-file, peta media XML (uri -> filename), lalu jalan
     * terbatas kedalaman 4 di mediaDir. Hasil positif di-cache.
     */
    fun resolveFile(src: String, mediaDir: File?, mediaMap: Map<String, String> = emptyMap()): File? {
        if (src.isBlank()) return null
        val cacheKey = (mediaDir?.absolutePath ?: "") + "|" + src
        resolvedFiles[cacheKey]?.let { if (it.isFile) return it else resolvedFiles.remove(cacheKey) }
        val name = File(src.substringBefore('?')).name
        val candidates = mutableListOf<File>()
        if (src.startsWith("/")) candidates += File(src)
        if (mediaDir != null) {
            candidates += File(mediaDir, src)
            if (name.isNotBlank()) candidates += File(mediaDir, name)
            mediaMap[src]?.let { fn ->
                candidates += File(mediaDir, fn)
                candidates += File(mediaDir, File(fn).name)
            }
        }
        candidates.firstOrNull { it.isFile }?.let { resolvedFiles[cacheKey] = it; return it }
        if (mediaDir != null && mediaDir.isDirectory && name.isNotBlank()) {
            val found = runCatching {
                mediaDir.walkTopDown().maxDepth(4).firstOrNull { it.isFile && it.name == name }
            }.getOrNull()
            if (found != null) { resolvedFiles[cacheKey] = found; return found }
        }
        return null
    }

    // -- Placeholder --------------------------------------------------------

    /** Placeholder terlihat jelas (bukan hitam): hatch + label + alasan. */
    fun placeholderBitmap(width: Int, height: Int, label: String, reason: String): Bitmap {
        val w = width.coerceIn(64, 1024); val h = height.coerceIn(64, 1024)
        val key = "ph|$w|$h|$label|$reason"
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
        cache.get(key)?.let { return DecodedMedia(it, MediaKind.IMAGE, false, null, it.width, it.height, "cache") }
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
                return DecodedMedia(rotated, MediaKind.IMAGE, false, lastError,
                    bounds.outWidth, bounds.outHeight, "bitmap")
            } catch (e: OutOfMemoryError) {
                lastError = "Memori sempit: diturunkan ke sample $sample"
                sample *= 2
            } catch (e: Exception) {
                return missing(MediaKind.IMAGE, label, "Gagal decode: ${e.javaClass.simpleName}", maxW, maxH)
            }
        }
        return missing(MediaKind.IMAGE, label, "Memori tidak cukup untuk gambar ini", maxW, maxH)
    }

    /** Decode dari Uri pilihan user (foto pengganti). Dua pass: bounds lalu isi. */
    fun decodeImage(uri: Uri, maxW: Int, maxH: Int, label: String = "Foto pilihan"): DecodedMedia {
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
                if (bmp != null) return DecodedMedia(bmp, MediaKind.IMAGE, false, null,
                    bounds.outWidth, bounds.outHeight, "bitmap-uri")
                return missing(MediaKind.IMAGE, label, "Foto tidak bisa dibuka", maxW, maxH)
            } catch (e: OutOfMemoryError) { sample *= 2 }
            catch (e: Exception) {
                return missing(MediaKind.IMAGE, label, "Gagal decode foto: ${e.javaClass.simpleName}", maxW, maxH)
            }
        }
        return missing(MediaKind.IMAGE, label, "Memori tidak cukup untuk foto ini", maxW, maxH)
    }

    private fun applyExifRotation(file: File, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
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
        val key = "vid|${file.absolutePath}|${file.length()}|$bucket|$maxW|$maxH|$exact"
        cache.get(key)?.let { return DecodedMedia(it, MediaKind.VIDEO, false, null, it.width, it.height, "cache") }

        if (preferCodec) {
            val viaCodec = runCatching { videoFrameCodec(file, timeMs, maxW, maxH) }.getOrNull()
            if (viaCodec != null) {
                cache.put(key, viaCodec)
                return DecodedMedia(viaCodec, MediaKind.VIDEO, false, null, viaCodec.width, viaCodec.height, "codec")
            }
            // Jatuh ke retriever, tapi alasannya dicatat di hasil.
            val fallback = videoFrameRetriever(file, timeMs, maxW, maxH, exact, label)
            return fallback.copy(reason = listOfNotNull("Jalur codec gagal, dipakai retriever", fallback.reason)
                .joinToString("; "))
        }
        val result = videoFrameRetriever(file, timeMs, maxW, maxH, exact, label)
        if (!result.isPlaceholder) cache.put(key, result.bitmap)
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
            var bmp = r.getFrameAtTime(clampedMs * 1000, option)
                ?: r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return missing(MediaKind.VIDEO, label, "Frame video tidak bisa diambil", maxW, maxH)
            val srcW = bmp.width; val srcH = bmp.height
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
                        val bmp = image.use { yuv420ToBitmap(it) } ?: return null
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
        val nv21 = ByteArray(w * h * 3 / 2)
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
    private val downloader: FontDownloader? = null
) {
    private val cacheDir = File(context.applicationContext.cacheDir, "fonts").apply { mkdirs() }
    private val loaded = ConcurrentHashMap<String, FontResult>()

    private fun key(ref: FontRef) = "${ref.kind}|${ref.name.lowercase()}|${ref.weight}|${ref.italic}"

    private fun findInPackage(ref: FontRef): File? {
        val dir = packageDir ?: return null
        if (!dir.isDirectory) return null
        val wanted = listOf(ref.name, File(ref.name).name, ref.cacheFileName())
            .map { it.lowercase() }.toSet()
        val stem = ref.name.substringBeforeLast('.').lowercase()
        return runCatching {
            dir.walkTopDown().maxDepth(4).firstOrNull { f ->
                f.isFile && MediaMath.detectKind(f.name) == MediaKind.FONT &&
                    (f.name.lowercase() in wanted || f.name.substringBeforeLast('.').lowercase() == stem)
            }
        }.getOrNull()
    }

    private fun fromFile(file: File, ref: FontRef): FontResult? = runCatching {
        val base = Typeface.createFromFile(file)
        val styled = Typeface.create(base, ref.weight, ref.italic)
        FontResult(styled, true, null)
    }.getOrNull()

    /**
     * Muat font tanpa jaringan: paket preset -> cache unduhan -> font sistem
     * bernama sama -> default. exact/reason selalu jujur.
     */
    fun resolve(ref: FontRef): FontResult {
        if (ref.name.isBlank()) return FontResult(Typeface.DEFAULT, false, "Nama font kosong di preset")
        loaded[key(ref)]?.let { return it }
        val result = findInPackage(ref)?.let { fromFile(it, ref) }
            ?: File(cacheDir, ref.cacheFileName()).takeIf { it.isFile && it.length() > 0 }
                ?.let { fromFile(it, ref) }
            ?: systemTypeface(ref)
            ?: FontResult(
                Typeface.create(Typeface.DEFAULT, ref.weight, ref.italic), false,
                "Font '${ref.name}' tidak ada di paket/cache; dipakai font bawaan"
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
    fun ensure(ref: FontRef): FontResult {
        val current = resolve(ref)
        if (current.exact) return current
        val dl = downloader ?: return current.copy(
            reason = (current.reason ?: "") + " (tidak ada pengunduh font)")
        val dest = File(cacheDir, ref.cacheFileName())
        val part = File(cacheDir, ref.cacheFileName() + ".part")
        val ok = runCatching {
            part.delete()
            dl.download(ref, part) && part.isFile && part.length() > 0 &&
                fromFile(part, ref) != null && run { dest.delete(); part.renameTo(dest) }
        }.getOrDefault(false)
        if (!ok) { part.delete(); return current.copy(reason = "Unduh font '${ref.name}' gagal; dipakai font bawaan") }
        loaded.remove(key(ref))
        return resolve(ref)
    }

    fun clearCache() { loaded.clear() }
}

// ---------------------------------------------------------------------------
// Raster teks: multiline, align, wrap, stroke, shadow, letter spacing.
// ---------------------------------------------------------------------------

enum class TextAlign { LEFT, CENTER, RIGHT }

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
            else -> TextAlign.CENTER
        }
    }
}

object TextRaster {
    private const val MAX_DIM = 4096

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
        val alignment = when (spec.align) {
            TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder
            .obtain(spec.content, 0, spec.content.length, paint(spec, typeface, stroke), widthPx)
            .setAlignment(alignment)
            .setLineSpacing(0f, spec.lineSpacingMultiplier.coerceIn(0.5f, 3f))
            .setIncludePad(false)
            .apply { if (spec.maxLines > 0) setMaxLines(spec.maxLines) }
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
        return (width + pad * 2).coerceAtMost(MAX_DIM) to
            (lay.height + pad * 2).coerceIn(1, MAX_DIM)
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
        canvas.translate(pad.toFloat(), pad.toFloat())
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

enum class ShapeKind { RECT, ROUND_RECT, CIRCLE, ELLIPSE, TRIANGLE, STAR, POLYGON, HEART, LINE, CUSTOM, UNKNOWN }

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
    val customPoints: List<Pair<Float, Float>> = emptyList()
) {
    companion object {
        /** Atribut `s` shape preset: ".rect", ".roundrect", ".circle", dst. */
        fun parseKind(raw: String?): ShapeKind = when (raw?.trim()?.lowercase()?.removePrefix(".")) {
            "rect", "rectangle", "square" -> ShapeKind.RECT
            "roundrect", "roundedrect", "roundedrectangle" -> ShapeKind.ROUND_RECT
            "circle" -> ShapeKind.CIRCLE
            "ellipse", "oval" -> ShapeKind.ELLIPSE
            "triangle" -> ShapeKind.TRIANGLE
            "star" -> ShapeKind.STAR
            "polygon", "pentagon", "hexagon" -> ShapeKind.POLYGON
            "heart" -> ShapeKind.HEART
            "line" -> ShapeKind.LINE
            else -> ShapeKind.UNKNOWN
        }
    }
}

object ShapeRaster {
    private const val MAX_DIM = 4096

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
        val w = spec.widthPx.coerceIn(1, MAX_DIM); val h = spec.heightPx.coerceIn(1, MAX_DIM)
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

/** Clock posisi scene, bebas dari frame rate render. */
class PlaybackClock {
    @Volatile private var baseSceneMs = 0L
    @Volatile private var baseRealtimeMs = 0L
    @Volatile var playing = false; private set

    fun start(fromSceneMs: Long) {
        baseSceneMs = fromSceneMs
        baseRealtimeMs = SystemClock.elapsedRealtime()
        playing = true
    }

    fun pause(): Long {
        val now = positionMs()
        baseSceneMs = now; playing = false
        return now
    }

    fun seek(sceneMs: Long) {
        baseSceneMs = sceneMs
        baseRealtimeMs = SystemClock.elapsedRealtime()
    }

    fun positionMs(): Long =
        if (playing) baseSceneMs + (SystemClock.elapsedRealtime() - baseRealtimeMs) else baseSceneMs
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
    val label: String = id
)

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
        @Volatile var startedForSceneMs: Long = -1
    }

    private val slots = ConcurrentHashMap<String, Slot>()
    @Volatile var onError: ((trackId: String, reason: String) -> Unit)? = null
    @Volatile var muted = false
    @Volatile var masterVolume = 1f

    fun trackIds(): Set<String> = slots.keys.toSet()
    fun failures(): Map<String, String> =
        slots.values.mapNotNull { s -> s.failed?.let { s.spec.id to it } }.toMap()

    /** Siapkan semua track (prepare sinkron — thread latar). */
    fun prepareAll(specs: List<AudioTrackSpec>) {
        releaseAll()
        for (spec in specs) prepareOne(spec, async = false)
    }

    fun prepareAllAsync(specs: List<AudioTrackSpec>, onReady: (failures: Map<String, String>) -> Unit) {
        releaseAll()
        if (specs.isEmpty()) { onReady(emptyMap()); return }
        var remaining = specs.size
        val lock = Any()
        for (spec in specs) {
            prepareOne(spec, async = true) {
                val done = synchronized(lock) { --remaining == 0 }
                if (done) onReady(failures())
            }
        }
    }

    private fun prepareOne(spec: AudioTrackSpec, async: Boolean, onDone: () -> Unit = {}) {
        val player = MediaPlayer()
        val slot = Slot(spec, player)
        slots[spec.id] = slot
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.isLooping = spec.loop
            player.setOnErrorListener { _, what, extra ->
                slot.failed = "MediaPlayer error what=$what extra=$extra"
                onError?.invoke(spec.id, slot.failed!!)
                if (async) onDone()
                true
            }
            when {
                spec.file != null && spec.file.isFile -> player.setDataSource(spec.file.absolutePath)
                spec.uri != null -> player.setDataSource(context.applicationContext, spec.uri)
                else -> {
                    slot.failed = "File audio '${spec.label}' tidak ditemukan"
                    onError?.invoke(spec.id, slot.failed!!)
                    if (async) onDone()
                    return
                }
            }
            if (async) {
                player.setOnPreparedListener { slot.prepared = true; onDone() }
                player.prepareAsync()
            } else {
                player.prepare()
                slot.prepared = true
            }
        } catch (e: Exception) {
            slot.failed = "Audio '${spec.label}' gagal disiapkan: ${e.javaClass.simpleName}"
            onError?.invoke(spec.id, slot.failed!!)
            if (async) onDone()
        }
    }

    /**
     * Selaraskan semua track ke posisi scene. Panggil saat play/pause/seek
     * dan berkala (mis. tiap frame atau 250ms) untuk gain/drift.
     * gainAt memberi gain per track pada waktu scene (keyframe gain preset).
     */
    fun syncTo(sceneMs: Long, playing: Boolean, gainAt: (AudioTrackSpec, Long) -> Float = { s, _ -> s.gain }) {
        for (slot in slots.values) {
            if (!slot.prepared || slot.failed != null) continue
            val spec = slot.spec
            val active = sceneMs in spec.layerStartMs..spec.layerEndMs
            try {
                if (!active || !playing) {
                    if (slot.player.isPlaying) slot.player.pause()
                    if (!active) slot.startedForSceneMs = -1
                    continue
                }
                val sourceMs = MediaMath.videoSourceTimeMs(sceneMs, spec.layerStartMs, spec.inTimeMs)
                val outMs = if (spec.outTimeMs > spec.inTimeMs) spec.outTimeMs else Long.MAX_VALUE / 4
                if (sourceMs >= outMs && !spec.loop) {
                    if (slot.player.isPlaying) slot.player.pause()
                    continue
                }
                val volume = if (muted) 0f else
                    (MediaMath.clampGain(gainAt(spec, sceneMs)) * masterVolume).coerceIn(0f, 1f)
                slot.player.setVolume(volume, volume)
                val drift = abs(slot.player.currentPosition.toLong() - sourceMs)
                val duration = slot.player.duration.toLong()
                if (!spec.loop && duration > 0 && sourceMs >= duration - 50) {
                    if (slot.player.isPlaying) slot.player.pause()
                    continue
                }
                if (!slot.player.isPlaying) {
                    slot.player.seekTo(sourceMs.coerceAtLeast(0), MediaPlayer.SEEK_CLOSEST)
                    slot.player.start()
                    slot.startedForSceneMs = sceneMs
                } else if (drift > 250) {
                    // Drift besar (seek/jank): luruskan, jangan dibiarkan meleset.
                    slot.player.seekTo(sourceMs.coerceAtLeast(0), MediaPlayer.SEEK_CLOSEST)
                }
            } catch (e: IllegalStateException) {
                slot.failed = "Audio '${spec.label}' berhenti tidak wajar"
                onError?.invoke(spec.id, slot.failed!!)
            }
        }
    }

    fun pauseAll() {
        for (slot in slots.values) {
            if (slot.prepared && slot.failed == null) {
                runCatching { if (slot.player.isPlaying) slot.player.pause() }
            }
        }
    }

    /** Posisi sumber track pertama yang bunyi, untuk koreksi clock scene. */
    fun audibleSourceMs(): Pair<String, Long>? {
        for (slot in slots.values) {
            if (slot.prepared && slot.failed == null && runCatching { slot.player.isPlaying }.getOrDefault(false)) {
                return slot.spec.id to slot.player.currentPosition.toLong()
            }
        }
        return null
    }

    fun releaseAll() {
        for (slot in slots.values) {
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

    /** Font layer text dari atribut `font` preset. */
    fun fontRef(layer: Layer): FontRef = MediaMath.parseFontRef(layer.attrs["font"])

    fun fillMode(layer: Layer): MediaFillMode = MediaMath.parseFillMode(layer.attrs["mediaFillMode"])

    fun textSpec(layer: Layer, sizePx: Float? = null, wrapWidthPx: Int? = null,
                 alignRaw: String? = null, color: Int? = null): TextSpec {
        val fill = color
            ?: layer.props["fillColor"]?.value?.let { PresetParser.parseColor(it) }
            ?: Color.WHITE
        val border = layer.props["border"]
        val shadow = layer.props["shadow"]
        return TextSpec(
            content = layer.content,
            sizePx = sizePx ?: layer.attrs["size"]?.toFloatOrNull() ?: 48f,
            color = fill,
            align = TextSpec.parseAlign(alignRaw ?: layer.attrs["align"]),
            wrapWidthPx = wrapWidthPx ?: layer.attrs["wrapWidth"]?.toFloatOrNull()?.toInt() ?: 0,
            strokeColor = border?.value?.let { PresetParser.parseColor(it) },
            strokeWidthPx = if (border != null) 2f else 0f,
            shadowColor = shadow?.value?.let { PresetParser.parseColor(it) } ?: Color.argb(160, 0, 0, 0),
            shadowRadiusPx = if (shadow != null) 12f else 0f,
            shadowDyPx = if (shadow != null) 4f else 0f
        )
    }

    fun shapeSpec(layer: Layer, widthPx: Int, heightPx: Int, fillColor: Int? = null): ShapeSpec {
        val fill = fillColor
            ?: layer.props["fillColor"]?.value?.let { PresetParser.parseColor(it) }
            ?: Color.WHITE
        val gradient = layer.props["gradient"]?.value?.let { PresetParser.parseColor(it) }
        val corner = layer.props["cornerRadius"]?.value?.toFloatOrNull() ?: 0f
        return ShapeSpec(
            kind = ShapeSpec.parseKind(layer.shape),
            widthPx = widthPx, heightPx = heightPx,
            fillColor = fill, gradientEndColor = gradient,
            cornerRadiusPx = corner
        )
    }

    fun audioSpec(layer: Layer, mediaDir: File?, mediaMap: Map<String, String>,
                  engine: MediaEngine): AudioTrackSpec =
        AudioTrackSpec(
            id = layer.id.ifBlank { layer.label },
            file = engine.resolveFile(layer.src, mediaDir, mediaMap),
            layerStartMs = layer.startMs, layerEndMs = layer.endMs,
            inTimeMs = layer.attrs["inTime"]?.toLongOrNull() ?: 0,
            outTimeMs = layer.attrs["outTime"]?.toLongOrNull() ?: 0,
            label = layer.label.ifBlank { File(layer.src).name }
        )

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

    /** Gain layer audio pada waktu scene dari prop "gain" bila parser membawanya. */
    fun gainAt(layer: Layer, sceneMs: Long): Float =
        MediaMath.clampGain(propAt(layer.props["gain"], layer, sceneMs)?.toFloatOrNull() ?: 1f)

    /** Waktu lokal embedScene: sceneMs dipetakan ke timeline anak. */
    fun embedLocalMs(layer: Layer, sceneMs: Long): Long {
        val local = (sceneMs - layer.startMs).coerceAtLeast(0)
        val out = layer.attrs["outTime"]?.toLongOrNull() ?: 0
        return if (out > 0) local.coerceAtMost(out) else local
    }
}
