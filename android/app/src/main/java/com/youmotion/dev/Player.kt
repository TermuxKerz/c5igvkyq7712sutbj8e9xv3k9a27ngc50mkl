package com.youmotion.dev

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

data class Kf(val t: Float, val v: String, val e: String?)
data class Prop(val value: String?, val kf: List<Kf> = emptyList())

data class Layer(
    val tag: String, val id: String, val label: String, val parent: String?,
    val startMs: Long, val endMs: Long, val hidden: Boolean, val blend: String,
    val fillType: String, val src: String, val shape: String, val content: String,
    val props: Map<String, Prop>, val effects: List<String>,
    val fxEffects: List<FxEffect> = emptyList(),
    val children: List<Layer> = emptyList(),
    val attrs: Map<String, String> = emptyMap(),
    val nested: Scene? = null,
    /** Kontur path drawing: (d, exclude) per contour, untuk parts/mask lubang. */
    val pathParts: List<Pair<String, Boolean>> = emptyList()
) {
    val clip: Boolean get() =
        attrs["clippingMask"] == "true" || attrs["clippingmask"] == "true" ||
            blend == "clipping-mask" || blend == "clippingmask"
}

data class Scene(
    val title: String, val w: Int, val h: Int, val bg: Int, val totalMs: Long, val fps: Int,
    val layers: List<Layer>, val warnings: List<String>, val media: Map<String, String>
)

object PresetParser {
    private val layerTags = setOf("shape", "text", "drawing", "image", "video", "embedScene", "nullobj", "camera", "color", "audio")

    fun parse(xml: String): Scene {
        val clean = xml.removePrefix("\uFEFF")
            .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), "")
            .replace(Regex("&(?!amp;|lt;|gt;|quot;|apos;|#)"), "&amp;")
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(StringReader(clean))
        val warnings = mutableListOf<String>()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && p.name == "scene") {
                return parseScene(p, warnings, emptyMap())
            }
            event = p.next()
        }
        warnings += "Tidak ada scene yang bisa dibaca dari XML."
        return Scene("Preset", 1080, 1920, Color.rgb(11, 16, 12), 10000, 60, emptyList(), warnings, emptyMap())
    }

    private fun attrsOf(p: XmlPullParser): Map<String, String> =
        (0 until p.attributeCount).associate { p.getAttributeName(it) to (p.getAttributeValue(it) ?: "") }

    private fun parseScene(p: XmlPullParser, warnings: MutableList<String>, parentMedia: Map<String, String>): Scene {
        val attrs = attrsOf(p)
        val depth = p.depth
        val title = attrs["title"] ?: "Preset"
        val w = attrs["width"]?.toIntOrNull()?.coerceAtLeast(16) ?: 1080
        val h = attrs["height"]?.toIntOrNull()?.coerceAtLeast(16) ?: 1920
        val total = attrs["totalTime"]?.toLongOrNull()?.coerceAtLeast(100) ?: 10000L
        val fps = attrs["fps"]?.toIntOrNull()?.coerceIn(1, 500) ?: 60
        val bg = parseColor(attrs["bgcolor"]) ?: Color.BLACK
        val layers = mutableListOf<Layer>()
        val media = HashMap(parentMedia)
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == "scene")) {
            if (event == XmlPullParser.START_TAG) {
                when {
                    p.name == "media" -> {
                        val uri = p.getAttributeValue(null, "uri").orEmpty()
                        val fn = p.getAttributeValue(null, "filename").orEmpty()
                        if (uri.isNotBlank()) media[uri] = fn
                        skip(p)
                    }
                    p.name in layerTags -> layers += parseLayer(p, warnings, media, w, h)
                    else -> skip(p)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        if (layers.isEmpty()) warnings += "Tidak ada layer yang bisa dibaca dari XML."
        val maxEnd = layers.maxOfOrNull { min(it.endMs, total) } ?: total
        return Scene(title, w, h, bg, max(total, maxEnd).coerceAtLeast(100), fps, layers, warnings.distinct(), media)
    }

    private fun parseLayer(
        p: XmlPullParser, warnings: MutableList<String>,
        media: Map<String, String>, sceneW: Int, sceneH: Int
    ): Layer {
        val tag = p.name; val depth = p.depth
        val attrs = attrsOf(p)
        val props = mutableMapOf<String, Prop>()
        val effects = mutableListOf<FxEffect>()
        var content = ""
        var nested: Scene? = null
        var pathParts: List<Pair<String, Boolean>> = emptyList()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == tag)) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "transform" -> {
                        val td = p.depth
                        var e2 = p.next()
                        while (!(e2 == XmlPullParser.END_TAG && p.depth == td && p.name == "transform")) {
                            if (e2 == XmlPullParser.START_TAG) props[p.name] = readProp(p)
                            if (e2 == XmlPullParser.END_DOCUMENT) break
                            e2 = p.next()
                        }
                    }
                    "property" -> {
                        val name = p.getAttributeValue(null, "name").orEmpty()
                        if (name.isNotBlank()) props[name] = readProp(p, p.getAttributeValue(null, "value"))
                        else skip(p)
                    }
                    "effect" -> effects += readEffect(p, warnings)
                    "content" -> content = readText(p)
                    "fillColor" -> props["fillColor"] = readProp(p, p.getAttributeValue(null, "value"))
                    "gradient" -> {
                        val ga = attrsOf(p)
                        props["gradientType"] = Prop(ga["type"] ?: "linear")
                        props["gradientStartColor"] = Prop(ga["startColor"])
                        props["gradientEndColor"] = Prop(ga["endColor"])
                        props["gradientStart"] = Prop(ga["start"])
                        props["gradientEnd"] = Prop(ga["end"])
                        skip(p)
                    }
                    "border", "shadow", "path-stroke" -> {
                        val prefix = when (p.name) { "border" -> "border"; "shadow" -> "shadow"; else -> "stroke" }
                        val sa = attrsOf(p)
                        sa["direction"]?.let { props[prefix + "Direction"] = Prop(it) }
                        sa["enabled"]?.let { props[prefix + "Enabled"] = Prop(it) }
                        val sd = p.depth; val sname = p.name
                        var e2 = p.next()
                        while (!(e2 == XmlPullParser.END_TAG && p.depth == sd && p.name == sname)) {
                            if (e2 == XmlPullParser.START_TAG) {
                                props[prefix + p.name.replaceFirstChar { it.uppercase() }] =
                                    readProp(p, p.getAttributeValue(null, "value"))
                            }
                            if (e2 == XmlPullParser.END_DOCUMENT) break
                            e2 = p.next()
                        }
                    }
                    "path" -> {
                        val dAttr = p.getAttributeValue(null, "d")
                        if (!dAttr.isNullOrBlank()) {
                            props["path"] = Prop(dAttr)
                            pathParts = listOf(dAttr to (p.getAttributeValue(null, "exclude") == "true"))
                            skip(p)
                        } else {
                            val ds = mutableListOf<Pair<String, Boolean>>()
                            val pd = p.depth
                            var e2 = p.next()
                            while (!(e2 == XmlPullParser.END_TAG && p.depth == pd && p.name == "path")) {
                                if (e2 == XmlPullParser.START_TAG) {
                                    if (p.name == "contour") {
                                        val d = p.getAttributeValue(null, "d")
                                        if (!d.isNullOrBlank()) ds += d to
                                            (p.getAttributeValue(null, "exclude") == "true")
                                    }
                                    skip(p)
                                }
                                if (e2 == XmlPullParser.END_DOCUMENT) break
                                e2 = p.next()
                            }
                            if (ds.isNotEmpty()) {
                                pathParts = ds
                                props["path"] = Prop(ds.joinToString(" ") { it.first })
                            }
                        }
                    }
                    "scene" -> nested = parseScene(p, warnings, media)
                    "fov" -> props["fov"] = readProp(p, p.getAttributeValue(null, "value"))
                    else -> skip(p)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        // Default transform seperti web: tanpa location, layer berinduk di titik
        // induk (0,0), layer bebas di tengah scene.
        if (!props.containsKey("location")) {
            props["location"] = Prop(if (attrs["parent"] != null) "0,0,0" else "${sceneW / 2f},${sceneH / 2f},0")
        }
        if (!props.containsKey("scale")) props["scale"] = Prop("1,1")
        if (!props.containsKey("rotation")) props["rotation"] = Prop("0")
        if (!props.containsKey("opacity")) props["opacity"] = Prop("1")
        if (tag == "camera" && !props.containsKey("fov")) props["fov"] = Prop("60")
        // Kunci kompatibilitas pembaca lama (MediaEngine).
        props["gradientStartColor"]?.let { props.putIfAbsent("gradient", it) }
        props["borderColor"]?.let { props.putIfAbsent("border", it) }
        props["shadowColor"]?.let { props.putIfAbsent("shadow", it) }
        val endRaw = attrs["endTime"]?.toLongOrNull() ?: Long.MAX_VALUE / 4
        val src = attrs["fillImage"] ?: attrs["fillVideo"] ?: attrs["src"].orEmpty()
        val fillType = (attrs["fillType"] ?: when {
            tag == "embedScene" -> "intrinsic"
            src.isNotBlank() -> "media"
            else -> "color"
        }).lowercase()
        return Layer(
            tag, attrs["id"].orEmpty(), attrs["label"].orEmpty().substringBefore(';').trim(),
            attrs["parent"],
            attrs["startTime"]?.toLongOrNull() ?: 0L,
            if (endRaw > 1_000_000_000L) Long.MAX_VALUE / 4 else endRaw,
            attrs["hidden"] == "true",
            (attrs["blending"] ?: attrs["blendMode"] ?: "normal").lowercase().replace('_', '-'),
            fillType, src, attrs["s"].orEmpty(), content, props, effects.map { it.short }, effects,
            nested?.layers ?: emptyList(), attrs, nested, pathParts
        )
    }

    private fun readEffect(p: XmlPullParser, warnings: MutableList<String>): FxEffect {
        val depth = p.depth
        val id = p.getAttributeValue(null, "id").orEmpty()
        val hidden = p.getAttributeValue(null, "hidden") == "true"
        val local = p.getAttributeValue(null, "locallyApplied") == "true"
        val params = mutableMapOf<String, Prop>()
        val types = mutableMapOf<String, String>()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == "effect")) {
            if (event == XmlPullParser.START_TAG) {
                if (p.name == "property") {
                    val name = p.getAttributeValue(null, "name").orEmpty()
                    val type = p.getAttributeValue(null, "type").orEmpty()
                    if (name.isNotBlank()) {
                        params[name] = readProp(p, p.getAttributeValue(null, "value"))
                        if (type.isNotBlank()) types[name] = type
                    } else skip(p)
                } else skip(p)
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        // Katalog 315 + alias dikenal = tanpa warning unsupported.
        // Di luar itu tetap warning jujur (efek dilewati saat render).
        if (id.isNotBlank() && FxCatalog.resolve(id) == null && !hidden) {
            warnings += "Efek tidak dikenal, dilewati: $id"
        } else if (id.isNotBlank() && FxCatalog.isAlias(id) && !hidden) {
            warnings += "[aproksimasi] efek alias ${id.substringAfterLast('.')} dijalankan sebagai " +
                "${FxCatalog.resolve(id)?.substringAfterLast('.')} (parameter mod dipetakan, skala belum fixture AM asli)"
        }
        return FxEffect(id, hidden, local, FxCatalog.mapParams(id, params), types)
    }

    private fun readProp(p: XmlPullParser, initial: String? = null): Prop {
        val tag = p.name; val depth = p.depth
        var value = initial ?: p.getAttributeValue(null, "value")
        val kfs = mutableListOf<Kf>()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == tag)) {
            when {
                event == XmlPullParser.START_TAG && p.name == "kf" -> {
                    val t = p.getAttributeValue(null, "t")?.toFloatOrNull()
                    if (t != null && t.isFinite()) {
                        kfs += Kf(t, p.getAttributeValue(null, "v").orEmpty(), p.getAttributeValue(null, "e"))
                    }
                    skip(p)
                }
                event == XmlPullParser.TEXT && value.isNullOrBlank() -> value = p.text?.trim()
                event == XmlPullParser.START_TAG -> skip(p)
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        return Prop(value, kfs.sortedBy { it.t })
    }

    private fun readText(p: XmlPullParser): String {
        val depth = p.depth; val sb = StringBuilder()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == "content")) {
            if (event == XmlPullParser.TEXT) sb.append(p.text)
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        return sb.toString()
    }

    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    fun parseColor(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        val hex = s.trim().removePrefix("#")
        return runCatching {
            when (hex.length) {
                8 -> hex.toLong(16).toInt()
                6 -> (0xFF000000L or hex.toLong(16)).toInt()
                4 -> {
                    val a = hex[0].digitToInt(16) * 17; val r = hex[1].digitToInt(16) * 17
                    val g = hex[2].digitToInt(16) * 17; val b = hex[3].digitToInt(16) * 17
                    Color.argb(a, r, g, b)
                }
                3 -> {
                    val r = hex[0].digitToInt(16) * 17; val g = hex[1].digitToInt(16) * 17
                    val b = hex[2].digitToInt(16) * 17
                    Color.rgb(r, g, b)
                }
                else -> null
            }
        }.getOrNull()
    }
}

/** Kompatibilitas API lama: nilai prop sebagai string pada waktu ms layer. */
fun propAt(prop: Prop?, layer: Layer, ms: Long): String? {
    if (prop == null) return null
    if (prop.kf.isEmpty()) return prop.value
    val dur = (min(layer.endMs, Long.MAX_VALUE / 4) - layer.startMs).coerceAtLeast(1)
    val tn = ((ms - layer.startMs).toFloat() / dur).coerceIn(0f, 1f)
    return when (val v = propValueAt(prop, tn)) {
        is Float -> if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
        is FloatArray -> v.joinToString(",")
        is Boolean -> v.toString()
        else -> v?.toString() ?: prop.value
    }
}

fun vec(s: String?, defX: Float, defY: Float): Pair<Float, Float> {
    val parts = s?.split(",")?.map { it.trim().toFloatOrNull() } ?: return defX to defY
    return (parts.getOrNull(0) ?: defX) to (parts.getOrNull(1) ?: defY)
}

/* ---------- raster layer (Canvas2D -> tekstur) ---------- */

private fun colorOf(v: Any?, def: Int): Int {
    val a = v as? FloatArray ?: return def
    fun c(i: Int, d: Float) = ((a.getOrElse(i) { d }).coerceIn(0f, 1f) * 255).roundToInt()
    return Color.argb(c(3, 1f), c(0, 1f), c(1, 1f), c(2, 1f))
}

private fun shapePath(layer: Layer, hw: Float, hh: Float, tn: Float): Path {
    val p = Path()
    val w = hw * 2; val h = hh * 2
    fun propF(name: String, def: Float) = propFloat(layer.props[name], tn, def)
    when (layer.shape) {
        ".circle" -> p.addOval(RectF(-hw, -hh, hw, hh), Path.Direction.CW)
        ".roundrect", ".callout.roundrect" -> {
            val r = propF("cornerRadius", 25f).coerceIn(0f, min(w, h) / 2)
            p.addRoundRect(RectF(-hw, -hh, hw, hh), r, r, Path.Direction.CW)
        }
        ".plus" -> {
            val a = propF("stemSize", 50f) / 2
            p.addRect(RectF(-a, -hh, a, hh), Path.Direction.CW)
            p.addRect(RectF(-hw, -a, hw, a), Path.Direction.CW)
        }
        ".triangle" -> {
            p.moveTo(-hw, hh); p.lineTo(0f, -hh); p.lineTo(hw, hh); p.close()
        }
        ".star" -> {
            val n = propF("pointCount", 5f).roundToInt().coerceIn(3, 64)
            val ro = propF("outerRadius", max(hw, hh)); val ri = propF("innerRadius", ro / 2)
            for (i in 0 until n * 2) {
                val r = if (i % 2 == 0) ro else ri
                val a = -PI / 2 + i * PI / n
                val x = (cos(a) * r).toFloat(); val y = (sin(a) * r).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
        }
        ".poly" -> {
            val n = propF("sideCount", 6f).roundToInt().coerceIn(3, 64)
            val r = propF("radius", max(hw, hh))
            for (i in 0 until n) {
                val a = -PI / 2 + i * 2 * PI / n
                val x = (cos(a) * r).toFloat(); val y = (sin(a) * r).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
        }
        else -> {
            val d = layer.props["path"]?.value
            if (!d.isNullOrBlank()) return svgPath(d)
            p.addRect(RectF(-hw, -hh, hw, hh), Path.Direction.CW)
        }
    }
    return p
}

/** Parser path SVG sederhana M/L/H/V/C/Q/Z absolut+relatif. */
private fun svgPath(d: String): Path {
    val p = Path()
    val tokens = Regex("([MLCQHVZSTAsmlcqhvzsta])|(-?\\d*\\.?\\d+(?:e-?\\d+)?)").findAll(d).map { it.value }.toList()
    var i = 0; var cmd = 'M'
    var cx = 0f; var cy = 0f; var sx = 0f; var sy = 0f
    fun num(): Float = tokens.getOrNull(i++)?.toFloatOrNull() ?: 0f
    fun hasNum(): Boolean = i < tokens.size && tokens[i].firstOrNull()?.let { it.isDigit() || it == '-' || it == '.' } == true
    while (i < tokens.size) {
        val tok = tokens[i]
        if (tok.length == 1 && tok[0].isLetter()) { cmd = tok[0]; i++ }
        val rel = cmd.isLowerCase()
        when (cmd.uppercaseChar()) {
            'M' -> {
                var first = true
                while (hasNum()) {
                    var x = num(); var y = num()
                    if (rel) { x += cx; y += cy }
                    if (first) { p.moveTo(x, y); sx = x; sy = y; first = false } else p.lineTo(x, y)
                    cx = x; cy = y
                }
                cmd = if (rel) 'l' else 'L'
            }
            'L' -> while (hasNum()) {
                var x = num(); var y = num()
                if (rel) { x += cx; y += cy }
                p.lineTo(x, y); cx = x; cy = y
            }
            'H' -> while (hasNum()) { var x = num(); if (rel) x += cx; p.lineTo(x, cy); cx = x }
            'V' -> while (hasNum()) { var y = num(); if (rel) y += cy; p.lineTo(cx, y); cy = y }
            'C' -> while (hasNum()) {
                var x1 = num(); var y1 = num(); var x2 = num(); var y2 = num(); var x = num(); var y = num()
                if (rel) { x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy }
                p.cubicTo(x1, y1, x2, y2, x, y); cx = x; cy = y
            }
            'Q' -> while (hasNum()) {
                var x1 = num(); var y1 = num(); var x = num(); var y = num()
                if (rel) { x1 += cx; y1 += cy; x += cx; y += cy }
                p.quadTo(x1, y1, x, y); cx = x; cy = y
            }
            'Z' -> { p.close(); cx = sx; cy = sy }
            else -> { while (hasNum()) i++ }
        }
    }
    return p
}

private class FxCam(val x: Float, val y: Float, val z: Float, val rot: Float, val fov: Float, val layer: Layer?)

class GlPlayerView(ctx: Context) : GLSurfaceView(ctx) {
    @Volatile var scene: Scene? = null
        set(value) {
            field = value
            if (value != null) {
                val fx = ArrayList<FxEffect>()
                val blends = ArrayList<String>()
                fun walk(layers: List<Layer>) {
                    for (l in layers) {
                        fx += l.fxEffects
                        if (l.blend != "normal") blends += l.blend
                        l.nested?.let { walk(it.layers) }
                    }
                }
                walk(value.layers)
                FxPack.ensure(context, fx, blends) { requestRender() }
            }
        }
    var mediaDir: File? = null
    var replacedBitmap: Bitmap? = null
    /** Bitmap pengganti per layer id (slot foto/video editor, API lama). */
    val replacedBitmaps: MutableMap<String, Bitmap> = java.util.concurrent.ConcurrentHashMap()
    /**
     * Bitmap pengganti per instance Layer. Ini jalur utama editor: id layer
     * preset bisa kosong/dobel dan media bisa ada di embedScene, jadi kunci
     * id saja membuat Foto 2 ikut mengganti layer lain yang id-nya sama.
     */
    val replacedBitmapsByLayer: MutableMap<Layer, Bitmap> =
        Collections.synchronizedMap(IdentityHashMap<Layer, Bitmap>())
    /**
     * Override visibilitas dari editor. null = ikuti flag hidden preset.
     * Non-null = himpunan id yang disembunyikan (layer yang aslinya hidden
     * bisa ditampilkan lagi, dan sebaliknya).
     */
    @JvmField @Volatile var hiddenLayerIds: Set<String>? = null
    /** Cap dimensi terbesar RT preview; export memakai ukuran setting persis. */
    @Volatile var previewMaxDim: Int = 1080
    @Volatile var exportMode: Boolean = false
        private set

    fun setReplacedBitmapForLayer(layerId: String, bmp: Bitmap) { replacedBitmaps[layerId] = bmp }
    fun clearReplacedBitmapForLayer(layerId: String) { replacedBitmaps.remove(layerId) }
    fun setReplacedBitmapForLayer(layer: Layer, bmp: Bitmap) { replacedBitmapsByLayer[layer] = bmp }
    fun clearReplacedBitmapForLayer(layer: Layer) { replacedBitmapsByLayer.remove(layer) }
    fun setHiddenLayerIds(ids: Set<String>?) { hiddenLayerIds = ids }

    /**
     * Mode export: preview berhenti menggambar terus-menerus supaya thread
     * GL fokus melayani frame offscreen dan RT tidak ping-pong ukuran
     * preview<->export tiap frame. Panggil dari thread UI.
     */
    fun setExportMode(on: Boolean) {
        exportMode = on
        renderMode = if (on) RENDERMODE_WHEN_DIRTY else RENDERMODE_CONTINUOUSLY
        if (!on) requestRender()
    }

    /**
     * Gambar scene pada [ms] ke [target] (ukuran persis target) lewat FBO
     * offscreen di thread GL, lalu readback pikselnya. Ini sumber frame
     * export MediaCodec yang nyata: efek/layer/media pengganti yang sama
     * dengan preview, dirender pada resolusi export, bukan upscale preview.
     * Blokir thread pemanggil (jangan dari UI); false bila scene kosong,
     * view tidak terpasang/GL berhenti (mis. aplikasi di-background), atau
     * render gagal — export harus berhenti jujur, bukan file palsu.
     */
    fun renderFrameOffscreen(ms: Long, target: Bitmap, timeoutMs: Long = 20_000): Boolean {
        if (scene == null || target.width < 2 || target.height < 2) return false
        val latch = CountDownLatch(1)
        var ok = false
        queueEvent {
            ok = runCatching { renderer.renderOffscreen(ms, target) }.getOrDefault(false)
            latch.countDown()
        }
        // WHEN_DIRTY: tanpa requestRender event antre bisa tidak diproses
        // di sebagian perangkat; minta satu frame untuk memompa antrean.
        requestRender()
        return try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS) && ok
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
    @Volatile var timeMs: Long = 0
    /** Status pack efek untuk UI (loading/siap/gagal), layer tetap tampil. */
    val fxStatus: String get() = FxPack.status
    @Volatile var frameNonBlank: Float = -1f
        private set
    @Volatile var frameLuma: Float = -1f
        private set
    @Volatile var renderWarnings: List<String> = emptyList()
        private set

    private val renderer = Renderer()
    init {
        setEGLContextClientVersion(3)
        // Konteks dipertahankan saat pause (rotasi/background singkat)
        // supaya tekstur/RT tidak dibangun ulang; bila konteks tetap hilang,
        // onSurfaceCreated mereset state engine (lihat Renderer).
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
    fun release() { queueEvent { renderer.releaseAll() } }

    inner class Renderer : GLSurfaceView.Renderer {
        private val engine = FxGlEngine()
        private var viewW = 1; private var viewH = 1
        private val texCache = LinkedHashMap<String, Int>()
        // Tekstur bitmap pengganti per identitas bitmap. Dulu satu slot
        // bersama: Foto 1/2/3 bergantian menghapus+upload ulang tiap frame.
        private val replacedTexCache = LinkedHashMap<Int, Int>()
        private var frameCount = 0

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // Konteks GL baru: semua id tekstur/program/RT lama tidak valid.
            // Tanpa reset ini engine mengira program lama masih hidup dan
            // preview bisa hitam setelah background/rotasi di sebagian HP.
            texCache.clear(); replacedTexCache.clear()
            engine.resetForNewContext()
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            viewW = max(1, w); viewH = max(1, h)
            GLES30.glViewport(0, 0, viewW, viewH)
        }

        override fun onDrawFrame(gl: GL10?) {
            val sc = scene
            // Latar selalu digambar (bukan hitam polos bila scene belum ada).
            val bg = sc?.bg ?: Color.rgb(11, 16, 12)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewW, viewH)
            GLES30.glClearColor(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (sc == null) return
            try {
                val result = renderScene(sc, timeMs, depth = 0)
                // Letterbox scene RT ke layar.
                val scale = min(viewW.toFloat() / result.w, viewH.toFloat() / result.h)
                val dw = (result.w * scale).roundToInt(); val dh = (result.h * scale).roundToInt()
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glViewport((viewW - dw) / 2, (viewH - dh) / 2, dw, dh)
                engine.blit(result.tex, 1f, "normal", null, dw, dh)
                frameCount++
                if (frameCount % 45 == 0) {
                    val stats = engine.readStats(result)
                    frameNonBlank = stats[0]; frameLuma = stats[1]
                }
                if (engine.warnings.isNotEmpty()) {
                    renderWarnings = (sc.warnings + engine.warnings).distinct()
                }
            } catch (t: Throwable) {
                renderWarnings = (sc.warnings + "Render: ${t.message ?: t.javaClass.simpleName}").distinct()
            }
        }

        fun releaseAll() {
            for (t in texCache.values) GLES30.glDeleteTextures(1, intArrayOf(t), 0)
            texCache.clear()
            for (t in replacedTexCache.values) GLES30.glDeleteTextures(1, intArrayOf(t), 0)
            replacedTexCache.clear()
            engine.release()
        }

        /**
         * Render satu frame export ke FBO seukuran [target] lalu readback.
         * Dipanggil hanya dari thread GL (lihat renderFrameOffscreen).
         */
        fun renderOffscreen(ms: Long, target: Bitmap): Boolean {
            val sc = scene ?: return false
            val result = renderScene(sc, ms.coerceIn(0, sc.totalMs), depth = 0,
                outW = target.width, outH = target.height)
            if (result.w != target.width || result.h != target.height) return false
            val buf = ByteBuffer.allocateDirect(result.w * result.h * 4)
                .order(ByteOrder.nativeOrder())
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, result.fbo)
            GLES30.glReadPixels(0, 0, result.w, result.h,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
            if (GLES30.glGetError() != GLES30.GL_NO_ERROR) return false
            // GL origin kiri-bawah, Bitmap kiri-atas: balik urutan baris.
            // Alpha dipaksa opak: MP4 tidak punya alpha dan scene sudah
            // dikomposit di atas bgcolor-nya.
            val row = IntArray(result.w)
            for (y in 0 until result.h) {
                val srcY = result.h - 1 - y
                var o = srcY * result.w * 4
                for (x in 0 until result.w) {
                    val r = buf.get(o).toInt() and 0xFF
                    val g = buf.get(o + 1).toInt() and 0xFF
                    val b = buf.get(o + 2).toInt() and 0xFF
                    row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    o += 4
                }
                target.setPixels(row, 0, result.w, 0, y, result.w, 1)
            }
            if (engine.warnings.isNotEmpty()) {
                renderWarnings = (sc.warnings + engine.warnings).distinct()
            }
            return true
        }

        /* Ukuran RT preview: cap dimensi terbesar sesuai setting kualitas. */
        private fun rtSize(sc: Scene): Pair<Int, Int> {
            val maxDim = previewMaxDim.coerceIn(144, 4320)
            val k = min(1f, maxDim.toFloat() / max(sc.w, sc.h))
            return max(16, (sc.w * k).roundToInt()) to max(16, (sc.h * k).roundToInt())
        }

        private fun renderScene(
            sc: Scene, ms: Long, depth: Int,
            outW: Int? = null, outH: Int? = null, parentScale: Float? = null,
            partsCtx: Pair<List<FxPartFx>, Int>? = null
        ): FxRt {
            val (rw, rh) = when {
                depth == 0 && outW != null && outH != null -> outW to outH
                parentScale != null ->
                    max(16, (sc.w * parentScale).roundToInt()) to
                        max(16, (sc.h * parentScale).roundToInt())
                else -> rtSize(sc)
            }
            if (depth == 0) engine.init(rw, rh)
            val k = rw.toFloat() / sc.w
            val sceneRt = engine.rt("scene$depth", rw, rh)
            val bgA = Color.alpha(sc.bg) / 255f
            engine.clear(sceneRt,
                Color.red(sc.bg) / 255f * bgA, Color.green(sc.bg) / 255f * bgA,
                Color.blue(sc.bg) / 255f * bgA, if (depth == 0) 1f else bgA)
            val byId = HashMap<String, Layer>()
            for (l in sc.layers) if (l.id.isNotBlank() && !byId.containsKey(l.id)) byId[l.id] = l
            val cam = cameraOf(sc, ms, byId)
            var maskTex = 0
            var maskValid = false
            val visible = sc.layers.filter { l ->
                l.tag != "camera" && l.tag != "audio" && l.tag != "nullobj" &&
                    !isHiddenEffective(l) &&
                    ms >= l.startMs && (ms < l.endMs || (ms >= sc.totalMs - 1 && l.endMs >= sc.totalMs)) &&
                    ancestorVisible(l, byId)
            }
            // Indeks part stabil dari urutan layer scene (bukan posisi
            // terlihat): tetangga masuk/keluar timeline tidak menggeser part.
            val partIndex = IdentityHashMap<Layer, Int>()
            var partTotal = 0
            if (partsCtx != null) {
                for (l in sc.layers) {
                    if (l.tag == "nullobj" || l.tag == "camera" || isHiddenEffective(l)) continue
                    partIndex[l] = partTotal++
                }
            }
            for ((idx, layer) in visible.withIndex()) {
                val nextClip = visible.getOrNull(idx + 1)?.clip == true
                val partState = partsCtx?.let {
                    FxParts.state(it.first, partIndex[layer] ?: idx, max(1, partTotal))
                }
                val out = drawLayer(sc, layer, ms, sceneRt, k, byId, cam, depth, maskTex, maskValid, nextClip, partState, partsCtx)
                if (out != null) { maskTex = out; maskValid = true }
                else if (!layer.clip) maskValid = false
            }
            // Efek shader kamera berlaku ke seluruh frame.
            val camLayer = cam.layer
            if (camLayer != null && camLayer.fxEffects.any { !it.hidden && FxPack.def(it.id)?.isShader == true }) {
                val env = envOf(sc, camLayer, ms)
                val el = elOf(sc, camLayer, env)
                val host = fullscreenHost(sc, rw, rh, camLayer, ms)
                val res = engine.runChain(camLayer.fxEffects, sceneRt.tex, env, el, host, sceneRt.tex)
                if (res != sceneRt.tex) {
                    val tmp = engine.rt("camOut$depth", rw, rh)
                    engine.clear(tmp, 0f, 0f, 0f, 0f)
                    engine.blit(res, 1f, "normal", tmp)
                    engine.clear(sceneRt, 0f, 0f, 0f, 0f)
                    engine.blit(tmp.tex, 1f, "normal", sceneRt)
                }
            }
            return sceneRt
        }

        private fun focal(h: Int, fov: Float): Float {
            val f = fov.coerceIn(1f, 179f)
            return (h / 2f) / tan(f * PI.toFloat() / 360f)
        }

        private fun cameraOf(sc: Scene, ms: Long, byId: Map<String, Layer>): FxCam {
            var found: Layer? = null
            for (l in sc.layers) {
                if (l.tag != "camera") continue
                if (ms >= l.startMs && (ms < l.endMs || (ms >= sc.totalMs - 1 && l.endMs >= sc.totalMs))) found = l
            }
            if (found == null) return FxCam(sc.w / 2f, sc.h / 2f, -focal(sc.h, 60f), 0f, 60f, null)
            val env = envOf(sc, found, ms)
            val el = elOf(sc, found, env)
            applyScripts(sc, found, ms, env, el, byId)
            val world = worldMatrix(sc, found, ms, byId, el)
            val z = layerZ(sc, found, ms, byId)
            val fov = propFloat(found.props["fov"], env.tn, 60f)
            val hasLoc = found.props["location"]?.value != null || found.props["location"]?.kf?.isNotEmpty() == true
            return FxCam(
                world[6], world[7],
                if (hasLoc && abs(z) < 0.001f) -focal(sc.h, fov) else z,
                atan2(world[1], world[0]) * 180f / PI.toFloat(), fov, found
            )
        }

        private fun camMatrix(sc: Scene, cam: FxCam, z: Float): FloatArray? {
            val d = z - cam.z
            if (d <= 2f) return null
            val s = focal(sc.h, cam.fov) / d
            if (cam.layer == null && abs(s - 1) < 1e-6f) return null
            if (abs(s - 1) < 1e-6f && abs(cam.x - sc.w / 2f) < 1e-6f && abs(cam.y - sc.h / 2f) < 1e-6f && cam.rot == 0f) return null
            return mat3Mul(
                trs(sc.w / 2f, sc.h / 2f, -cam.rot, s, s),
                floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, -cam.x, -cam.y, 1f)
            )
        }

        /** Hidden efektif: override editor bila ada, selain itu flag preset. */
        private fun isHiddenEffective(l: Layer): Boolean {
            if (l.tag == "nullobj" || l.tag == "camera") return false
            val override = hiddenLayerIds
            return if (override != null) l.id in override else l.hidden
        }

        private fun ancestorVisible(l: Layer, byId: Map<String, Layer>): Boolean {
            var p = l.parent?.let { byId[it] }
            var guard = 0
            val seen = HashSet<String>()
            while (p != null && guard++ < 64 && seen.add(p.id)) {
                if (isHiddenEffective(p)) return false
                p = p.parent?.let { byId[it] }
            }
            return true
        }

        private fun ancestorAlpha(sc: Scene, l: Layer, ms: Long, byId: Map<String, Layer>): Float {
            var a = 1f
            var p = l.parent?.let { byId[it] }
            var guard = 0
            val seen = HashSet<String>()
            while (p != null && guard++ < 64 && seen.add(p.id)) {
                if (ms >= p.startMs && ms < p.endMs) {
                    val env = envOf(sc, p, ms)
                    val el = elOf(sc, p, env)
                    applyScripts(sc, p, ms, env, el, byId)
                    a *= el.alpha.coerceIn(0f, 1f)
                }
                p = p.parent?.let { byId[it] }
            }
            return a
        }

        private fun envOf(sc: Scene, l: Layer, ms: Long, vel: FloatArray = floatArrayOf(0f, 0f, 0f, 0f)): FxEnv {
            val dur = (min(l.endMs, sc.totalMs) - l.startMs).coerceAtLeast(1)
            val tn = ((ms - l.startMs).toFloat() / dur).coerceIn(0f, 1f)
            return FxEnv(
                tn, dur / 1000f, ms / 1000f, (ms * sc.fps / 1000).toInt(), sc.fps,
                inTimeSec = (l.attrs["inTime"]?.toLongOrNull() ?: 0L) / 1000f,
                velX = vel[0], velY = vel[1], scaleVel = vel[2], angVel = vel[3],
                sceneW = sc.w, sceneH = sc.h
            )
        }

        private fun elOf(sc: Scene, l: Layer, env: FxEnv): FxElState {
            val locDef = if (l.parent != null) floatArrayOf(0f, 0f, 0f) else floatArrayOf(sc.w / 2f, sc.h / 2f, 0f)
            val loc = propVec(l.props["location"], env.tn, locDef)
            val scl = propVec(l.props["scale"], env.tn, floatArrayOf(1f, 1f))
            return FxElState(
                loc[0], loc[1], loc.getOrElse(2) { 0f },
                scl[0], scl.getOrElse(1) { scl[0] },
                propFloat(l.props["rotation"], env.tn, 0f),
                propFloat(l.props["opacity"], env.tn, 1f),
                if (l.tag == "text") l.content else null
            )
        }

        private fun hasParts(l: Layer): Boolean =
            l.tag == "text" || l.pathParts.isNotEmpty() ||
                (l.tag == "embedScene" && l.nested != null)

        private val natBusy = HashSet<String>()

        /**
         * Script/host layer + efek native penggerak: move-along-path menimpa
         * posisi absolut di outline sumber path; grow/shake/morph-parts
         * per-part bila layer punya parts (teks/kontur/anak embed), selain
         * itu fallback layer utuh di FxScript.
         */
        private fun applyScripts(
            sc: Scene, l: Layer, ms: Long, env: FxEnv, el: FxElState,
            byId: Map<String, Layer>
        ) {
            val parts = hasParts(l)
            val filtered = l.fxEffects.filter { e ->
                !FxParts.isMove(e) && !(parts && FxParts.isParts(e))
            }
            FxScript.applyAll(filtered, env, el)
            val moves = l.fxEffects.filter { !it.hidden && FxParts.isMove(it) }
            if (moves.isEmpty()) return
            val key = l.id.ifBlank { System.identityHashCode(l).toString() }
            if (!natBusy.add(key)) return
            try {
                for (c in moves) {
                    val r = moveAlongAt(sc, l, c, env, ms, byId)
                    el.x = r.x; el.y = r.y; el.rot = r.a
                }
            } finally {
                natBusy.remove(key)
            }
        }

        /** Sumber path: induk, else layer tepat di bawah, else outline sendiri (guide AM/web). */
        private fun pathSource(
            sc: Scene, l: Layer, byId: Map<String, Layer>
        ): Pair<Layer, String> {
            val par = l.parent?.let { byId[it] }
            if (par != null && (par.props["path"]?.value != null || par.shape.isNotBlank()))
                return par to "parent"
            val i = sc.layers.indexOf(l)
            val beneath = if (i > 0) sc.layers[i - 1] else null
            if (beneath != null && beneath.tag != "nullobj" && beneath.tag != "camera" &&
                (beneath.props["path"]?.value != null || beneath.shape.isNotBlank() ||
                    beneath.props.containsKey("size")))
                return beneath to "beneath"
            return l to "own"
        }

        private fun outlineOf(sc: Scene, l: Layer, ms: Long): List<FxPt> {
            val env = envOf(sc, l, ms)
            val size = if (l.props.containsKey("size"))
                propVec(l.props["size"], env.tn, floatArrayOf(sc.w / 2f, sc.h / 2f)) else null
            return FxPath.outline(l.shape, size, l.props, env.tn)
        }

        /** Posisi move-along-path dalam koordinat lokal layer (web moveAlongAt). */
        private fun moveAlongAt(
            sc: Scene, l: Layer, c: FxEffect, env: FxEnv, ms: Long,
            byId: Map<String, Layer>
        ): FxPt {
            val (src, mode) = pathSource(sc, l, byId)
            val poly = outlineOf(sc, src, ms)
            val pt = FxPath.polyAt(poly, FxScript.param(c, "progress", env, 0f))
            val off = propVec(c.params["offset"], env.tn, floatArrayOf(0f, 0f))
            val inset = FxPath.insetOffset(poly, pt, FxScript.param(c, "inset", env, 0f))
            val angle = FxScript.param(c, "angle", env, 0f)
            val tangent = (propValueAt(c.params["tangent"], env.tn) as? Boolean) ?: true
            var wx: Float; var wy: Float; var wrot: Float
            if (mode == "own") {
                val locDef = if (l.parent != null) floatArrayOf(0f, 0f, 0f)
                    else floatArrayOf(sc.w / 2f, sc.h / 2f, 0f)
                val loc = propVec(l.props["location"], env.tn, locDef)
                wx = loc[0] + pt.x + inset.x + off[0]
                wy = loc[1] + pt.y + inset.y + off[1]
                wrot = if (tangent) -90f + pt.a + angle else angle
            } else {
                val m = worldMatrix(sc, src, ms, byId)
                val px = pt.x + inset.x; val py = pt.y + inset.y
                wx = m[0] * px + m[3] * py + m[6] + off[0]
                wy = m[1] * px + m[4] * py + m[7] + off[1]
                val srcRot = atan2(m[1], m[0]) * 180f / PI.toFloat()
                wrot = if (tangent) -90f + pt.a + srcRot + angle else angle
            }
            val par = l.parent?.let { byId[it] }
            if (par != null && mode != "own") {
                val pm = worldMatrix(sc, par, ms, byId)
                val inv = mat3Inv(pm)
                return FxPt(
                    inv[0] * wx + inv[3] * wy + inv[6],
                    inv[1] * wx + inv[4] * wy + inv[7],
                    wrot - atan2(pm[1], pm[0]) * 180f / PI.toFloat())
            }
            return FxPt(wx, wy, wrot)
        }

        private fun trs(x: Float, y: Float, rotDeg: Float, sx: Float, sy: Float): FloatArray {
            val t = rotDeg * PI.toFloat() / 180f
            val c = cos(t); val s = sin(t)
            return floatArrayOf(sx * c, sx * s, 0f, -sy * s, sy * c, 0f, x, y, 1f)
        }

        private fun localMatrix(l: Layer, env: FxEnv, el: FxElState): FloatArray {
            val piv = propVec(l.props["pivot"], env.tn, floatArrayOf(0f, 0f))
            val skew = propVec(l.props["skew"], env.tn, floatArrayOf(0f, 0f))
            val kx = tan(skew[0].coerceIn(-1.45f, 1.45f))
            val ky = tan(skew.getOrElse(1) { 0f }.coerceIn(-1.45f, 1.45f))
            val skewM = floatArrayOf(1f, ky, 0f, kx, 1f, 0f, 0f, 0f, 1f)
            return mat3Mul(
                mat3Mul(trs(el.x + piv[0], el.y + piv[1], el.rot, el.sx, el.sy), skewM),
                floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, -piv[0], -piv[1], 1f)
            )
        }

        private fun worldMatrix(sc: Scene, l: Layer, ms: Long, byId: Map<String, Layer>, elIn: FxElState? = null): FloatArray {
            val env = envOf(sc, l, ms)
            val el = elIn ?: elOf(sc, l, env).also { applyScripts(sc, l, ms, env, it, byId) }
            var m = localMatrix(l, env, el)
            val par = l.parent?.let { byId[it] }
            if (par != null) m = mat3Mul(worldMatrix(sc, par, ms, byId), m)
            // parenthelper: mode 1 = abaikan scale/rotasi induk, 2 = berbobot.
            val ph = el.parentHelper
            if (ph != null && par != null && (ph[0] != 0f || ph[1] != 0f)) {
                val pEnv = envOf(sc, par, ms)
                val pEl = elOf(sc, par, pEnv).also { applyScripts(sc, par, ms, pEnv, it, byId) }
                val sw = when (ph[0].roundToInt()) { 1 -> 0f; 2 -> ph[2]; else -> 1f }
                val rw = when (ph[1].roundToInt()) { 1 -> 0f; 2 -> ph[3]; else -> 1f }
                if (sw != 1f || rw != 1f) {
                    val pw = worldMatrix(sc, par, ms, byId)
                    val adj = trs(pEl.x, pEl.y, pEl.rot * rw,
                        abs(pEl.sx).pow(sw) * sign(pEl.sx), abs(pEl.sy).pow(sw) * sign(pEl.sy))
                    m = mat3Mul(adj, mat3Mul(mat3Inv(pw), m))
                }
            }
            return m
        }

        private fun layerZ(sc: Scene, l: Layer, ms: Long, byId: Map<String, Layer>): Float {
            var z = 0f
            var cur: Layer? = l
            var guard = 0
            while (cur != null && guard++ < 64) {
                val env = envOf(sc, cur, ms)
                val el = elOf(sc, cur, env).also { applyScripts(sc, cur, ms, env, it, byId) }
                z += el.z
                cur = cur.parent?.let { byId[it] }
            }
            return z
        }

        private fun velocityOf(sc: Scene, l: Layer, ms: Long, byId: Map<String, Layer>): FloatArray {
            val fm = 1000L / sc.fps.coerceAtLeast(1)
            fun kin(t: Long): FloatArray {
                val env = envOf(sc, l, t)
                val el = elOf(sc, l, env).also { applyScripts(sc, l, t, env, it, byId) }
                val m = worldMatrix(sc, l, t, byId, el)
                return floatArrayOf(m[6], m[7], el.sx, el.rot)
            }
            val a = kin(ms); val b = kin(ms - fm)
            var drot = a[3] - b[3]
            drot = ((drot + 540) % 360 + 360) % 360 - 180
            return floatArrayOf(a[0] - b[0], a[1] - b[1], if (b[2] != 0f) (a[2] - b[2]) / b[2] else 0f, drot)
        }

        private fun fullscreenHost(sc: Scene, rw: Int, rh: Int, l: Layer, ms: Long): FxHostCtx {
            val k = rw.toFloat() / sc.w
            return FxHostCtx(
                rw, rh, sc.w, sc.h, rw.toFloat(), rh.toFloat(), 0.5f, 0.5f, 0f, 0f,
                identity4(), identity4(), mat3Identity(),
                ms / 1000f, l.startMs / 1000f, min(l.endMs, sc.totalMs) / 1000f
            )
        }

        /** Gambar satu layer; mengembalikan tekstur mask bila layer ini basis clip berikutnya. */
        private fun drawLayer(
            sc: Scene, layer: Layer, msIn: Long, sceneRt: FxRt, k: Float,
            byId: Map<String, Layer>, cam: FxCam, depth: Int,
            maskTex: Int, maskValid: Boolean, nextClip: Boolean,
            partState: FxPartState? = null,
            partsCtx: Pair<List<FxPartFx>, Int>? = null
        ): Int? {
            // timequant: kuantisasi waktu layer.
            var ms = msIn
            val tq = layer.fxEffects.firstOrNull { !it.hidden && it.resolvedId?.substringAfterLast('.') == "timequant" }
            if (tq != null) {
                val steps = FxScript.param(tq, "stepsPerSecond", envOf(sc, layer, ms), 5f)
                if (steps > 0) {
                    val stepMs = 1000f / steps
                    ms = (floor((ms - layer.startMs) / stepMs) * stepMs).toLong() + layer.startMs
                }
            }
            // Repeat/echo: salinan bertumpuk (cap total 96).
            val reps = layer.fxEffects.filter { !it.hidden && FxScript.isRepeat(it) }
            if (reps.isNotEmpty() && depth < 8) {
                val env0 = envOf(sc, layer, ms)
                var instances = listOf(FxScript.Instance(0f, 0f, 0f, 1f, 1f, 0))
                for (rep in reps) {
                    // repeat-path: outline sumber path dalam ruang offset.
                    var pathPts: List<FxPt>? = null
                    var pathAng = 0f
                    if (rep.resolvedId?.substringAfterLast('.') == "path") {
                        val (src, mode) = pathSource(sc, layer, byId)
                        val outline = outlineOf(sc, src, ms)
                        if (mode == "own") {
                            pathPts = outline
                        } else {
                            val m = worldMatrix(sc, src, ms, byId)
                            val loc = propVec(layer.props["location"], env0.tn,
                                floatArrayOf(sc.w / 2f, sc.h / 2f, 0f))
                            pathPts = outline.map { q ->
                                FxPt(m[0] * q.x + m[3] * q.y + m[6] - loc[0],
                                    m[1] * q.x + m[4] * q.y + m[7] - loc[1])
                            }
                            pathAng = atan2(m[1], m[0]) * 180f / PI.toFloat()
                        }
                    }
                    val list = FxScript.instances(rep, env0, cap = 64, pathPts, pathAng)
                    val combined = ArrayList<FxScript.Instance>()
                    for (a in instances) for (b in list) {
                        if (combined.size >= 96) break
                        combined += FxScript.Instance(
                            a.dx + b.dx, a.dy + b.dy, a.rot + b.rot,
                            a.scale * b.scale, a.alpha * b.alpha, a.dtMs + b.dtMs
                        )
                    }
                    instances = combined.ifEmpty { instances }
                }
                var lastMask: Int? = null
                for ((i, inst) in instances.withIndex()) {
                    val t = ms + inst.dtMs
                    if (inst.dtMs != 0L && (t < layer.startMs || t >= min(layer.endMs, sc.totalMs))) continue
                    lastMask = drawLayerOnce(
                        sc, layer, t, sceneRt, k, byId, cam, depth, maskTex, maskValid,
                        nextClip && i == instances.size - 1, inst, partState, partsCtx
                    ) ?: lastMask
                }
                return lastMask
            }
            return drawLayerOnce(sc, layer, ms, sceneRt, k, byId, cam, depth, maskTex, maskValid, nextClip, null, partState, partsCtx)
        }

        private fun drawLayerOnce(
            sc: Scene, layer: Layer, ms: Long, sceneRt: FxRt, k: Float,
            byId: Map<String, Layer>, cam: FxCam, depth: Int,
            maskTex: Int, maskValid: Boolean, nextClip: Boolean,
            inst: FxScript.Instance?, partState: FxPartState? = null,
            partsCtx: Pair<List<FxPartFx>, Int>? = null
        ): Int? {
            val vel = velocityOf(sc, layer, ms, byId)
            val env = envOf(sc, layer, ms, floatArrayOf(vel[0] * k, -vel[1] * k, vel[2], vel[3]))
            val el = elOf(sc, layer, env)
            applyScripts(sc, layer, ms, env, el, byId)
            el.alpha *= ancestorAlpha(sc, layer, ms, byId)
            if (inst != null) {
                el.x += inst.dx; el.y += inst.dy; el.rot += inst.rot
                el.sx *= inst.scale; el.sy *= inst.scale; el.alpha *= inst.alpha
            }
            if (partState != null) {
                // Anak embedScene sebagai part grow/shake/morph induknya.
                el.x += partState.dx; el.y += partState.dy
                val scP = partState.sc * (1 - partState.morph * 0.3f)
                el.sx *= scP; el.sy *= partState.sc * (1 + partState.morph * 0.3f)
                el.alpha *= partState.alpha
            }
            if (el.alpha <= 0.002f) return null
            // Mask media hilang = identitas, bukan penghapus backdrop.
            val isMedia = layer.fillType == "media" || layer.tag == "image" || layer.tag == "video"
            if (layer.blend == "mask" && isMedia && layer.tag != "text" &&
                replacedBitmap == null && mediaFile(sc, layer) == null
            ) return null

            val world0 = worldMatrix(sc, layer, ms, byId, el)
            val z = layerZ(sc, layer, ms, byId)
            val cm = camMatrix(sc, cam, z)
            if (cm == null && z - cam.z <= 2f && cam.layer != null) return null
            val world = if (cm != null) mat3Mul(cm, world0) else world0

            // Raster layer / embed.
            val size = propVec(layer.props["size"], env.tn, floatArrayOf(sc.w / 2f, sc.h / 2f))
            var hw = abs(size[0]); var hh = abs(size[1])
            if (layer.tag == "text") {
                val fs = layer.attrs["size"]?.toFloatOrNull() ?: 56f
                val wrap = layer.attrs["wrapWidth"]?.toFloatOrNull() ?: 0f
                if (hw <= 0) hw = max(wrap / 2, fs * 4)
                if (hh <= 0) hh = fs * 1.5f
            }
            if (hw <= 0) hw = sc.w / 2f
            if (hh <= 0) hh = sc.h / 2f

            val layerRt = engine.rt("layer$depth", sceneRt.w, sceneRt.h)
            engine.clear(layerRt, 0f, 0f, 0f, 0f)

            val shaderFx = layer.fxEffects.filter { !it.hidden && FxPack.def(it.id)?.isShader == true }
            val chainAlpha = if (shaderFx.isNotEmpty()) el.alpha else 1f
            val finalAlpha = if (shaderFx.isNotEmpty()) 1f else el.alpha

            if (layer.tag == "embedScene" && layer.nested != null && depth < 6) {
                val nested = layer.nested
                val speed = layer.attrs["speed"]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 1f
                val inTime = layer.attrs["inTime"]?.toLongOrNull() ?: 0L
                var nms = inTime + ((ms - layer.startMs) * speed).toLong()
                layer.attrs["outTime"]?.toLongOrNull()?.let { if (it in 0 until 1_000_000_000L) nms = min(nms, it) }
                nms = nms.coerceIn(0, nested.totalMs)
                // Skala embed mengikuti skala induk: export 1080 tidak
                // meng-upscale RT embed yang dirender kecil, preview kecil
                // tidak membuang GPU untuk embed raksasa.
                val partsList = FxParts.listOf(layer.fxEffects, env, ms)
                val nestedParts = when {
                    partsList.isNotEmpty() ->
                        partsList to max(1, partsList.maxOf { it.depth })
                    partsCtx != null && partsCtx.second > 1 ->
                        partsCtx.first to partsCtx.second - 1
                    else -> null
                }
                val nestedRt = renderScene(nested, nms, depth + 1, parentScale = k,
                    partsCtx = nestedParts)
                // Quad embed: nested scene dipetakan ke rect size layer.
                val m = quadMatrix(sc, world, hw, hh, sceneRt.w, sceneRt.h)
                engine.drawLayerQuad(nestedRt.tex, m, 1f, 1f, 1f, chainAlpha, true, layerRt)
                // Fill color/gradient embed di bawah konten sudah termasuk bg nested;
                // border/shadow sederhana digambar sebagai quad tint di raster embed.
            } else {
                val tex = rasterTexture(sc, layer, env, el, hw, hh, k, ms)
                val m = quadMatrix(sc, world, hw, hh, sceneRt.w, sceneRt.h)
                if (tex != 0) {
                    engine.drawLayerQuad(tex, m, 1f, 1f, 1f, chainAlpha, true, layerRt)
                } else {
                    val fill = colorOf(propValueAt(layer.props["fillColor"], env.tn), Color.WHITE)
                    engine.drawLayerQuad(0, m,
                        Color.red(fill) / 255f, Color.green(fill) / 255f, Color.blue(fill) / 255f,
                        chainAlpha * Color.alpha(fill) / 255f, false, layerRt)
                }
            }

            // Host context: layerNorm (0..1, y ke atas) <-> screenNorm.
            val lb = floatArrayOf(2 * hw, 0f, 0f, 0f, -2 * hh, 0f, -hw, hh, 1f)
            val cn = floatArrayOf(1f / sc.w, 0f, 0f, 0f, -1f / sc.h, 0f, 0f, 1f, 1f)
            val s2 = mat3Mul(cn, mat3Mul(world, lb))
            val s2l = mat3Inv(s2)
            val sxw = hypot(world[0], world[1]); val syw = hypot(world[3], world[4])
            val center = mat3Point(s2, 0.5f, 0.5f)
            val piv = propVec(layer.props["pivot"], env.tn, floatArrayOf(0f, 0f))
            val host = FxHostCtx(
                sceneRt.w, sceneRt.h, sc.w, sc.h,
                2 * hw * sxw * k, 2 * hh * syw * k,
                center[0], center[1], piv[0] * sxw * k, piv[1] * syw * k,
                mat3To4(s2), mat3To4(s2l), s2l,
                ms / 1000f, layer.startMs / 1000f, min(layer.endMs, sc.totalMs) / 1000f,
                vel[0] * k, -vel[1] * k, vel[3],
                2 * abs(vel[2]) * max(2 * hw * sxw, 2 * hh * syw) * k,
                sxw, syw
            )

            var curTex = layerRt.tex
            if (shaderFx.isNotEmpty()) {
                curTex = engine.runChain(layer.fxEffects, curTex, env, el, host, sceneRt.tex)
            }

            // Clipping mask dari layer sebelumnya.
            if (layer.clip && maskValid && maskTex != 0) {
                val clipRt = engine.rt("clip$depth", sceneRt.w, sceneRt.h)
                engine.clear(clipRt, 0f, 0f, 0f, 0f)
                engine.applyClip(curTex, maskTex, clipRt)
                curTex = clipRt.tex
            }

            var maskOut: Int? = null
            if (nextClip && !layer.clip) {
                val mRt = engine.rt("mask$depth", sceneRt.w, sceneRt.h)
                engine.clear(mRt, 0f, 0f, 0f, 0f)
                engine.blit(curTex, 1f, "normal", mRt)
                maskOut = mRt.tex
            }

            // Blend katalog / native / normal ke scene.
            val blendId = FxCatalog.blendFxId(layer.blend)
            when {
                layer.blend == "mask" -> engine.blit(curTex, el.alpha, "mask", sceneRt)
                FxCatalog.isNativeBlend(layer.blend) -> engine.blit(curTex, finalAlpha, layer.blend, sceneRt)
                blendId != null -> {
                    val blended = engine.runBlend(layer.blend, curTex, env, host, sceneRt.tex)
                    engine.blit(blended, 1f, "normal", sceneRt)
                }
                else -> engine.blit(curTex, finalAlpha, "normal", sceneRt)
            }
            return maskOut
        }

        /** Matriks quad unit (-1..1) -> NDC RT scene. */
        private fun quadMatrix(sc: Scene, world: FloatArray, hw: Float, hh: Float, rw: Int, rh: Int): FloatArray {
            val toNdc = floatArrayOf(2f / sc.w, 0f, 0f, 0f, -2f / sc.h, 0f, -1f, 1f, 1f)
            val unit = floatArrayOf(hw, 0f, 0f, 0f, -hh, 0f, 0f, 0f, 1f)
            return mat3Mul(toNdc, mat3Mul(world, unit))
        }

        private fun mediaFile(sc: Scene, layer: Layer): File? {
            val dir = mediaDir ?: return null
            val names = LinkedHashSet<String>()
            sc.media[layer.src]?.let { if (it.isNotBlank()) names += File(it).name }
            if (layer.src.isNotBlank()) names += File(layer.src).name
            layer.label.takeIf { it.contains('.') }?.let { names += it }
            for (n in names) {
                val f = File(dir, n)
                if (f.exists()) return f
            }
            if (names.isNotEmpty()) {
                return dir.walkTopDown().firstOrNull { it.isFile && it.name in names }
            }
            return null
        }

        private fun rasterTexture(
            sc: Scene, layer: Layer, env: FxEnv, el: FxElState,
            hw: Float, hh: Float, k: Float, ms: Long
        ): Int {
            val isMedia = layer.fillType == "media" || layer.tag == "image" || layer.tag == "video"
            val replaced = replacedBitmapsByLayer[layer]
                ?: replacedBitmaps[layer.id] ?: replacedBitmap
            if (replaced != null && isMedia && !replaced.isRecycled) {
                val hash = System.identityHashCode(replaced)
                replacedTexCache[hash]?.let { return it }
                val tex = engine.uploadBitmap(replaced)
                replacedTexCache[hash] = tex
                while (replacedTexCache.size > 24) {
                    val first = replacedTexCache.entries.first()
                    GLES30.glDeleteTextures(1, intArrayOf(first.value), 0)
                    replacedTexCache.remove(first.key)
                }
                return tex
            }
            val fill = colorOf(propValueAt(layer.props["fillColor"], env.tn),
                if (layer.tag == "text" && Color.alpha(sc.bg) > 128 &&
                    (0.299 * Color.red(sc.bg) + 0.587 * Color.green(sc.bg) + 0.114 * Color.blue(sc.bg)) > 165
                ) Color.BLACK else Color.WHITE)
            val media = if (isMedia) mediaFile(sc, layer) else null
            val videoBucket = if (media != null && media.extension.lowercase() in setOf("mp4", "mov", "webm", "mkv")) ms / 500 else -1L
            // Kunci cache memuat SEMUA prop teranimasi pada tn + attrs +
            // state parts/text-transform: dulu hanya fill/path, jadi
            // gradient/border/shadow/stroke/shape-prop ber-keyframe beku
            // di tekstur pertama (freeze) walau waktu berjalan.
            val partsKey = FxParts.listOf(layer.fxEffects, env, ms)
                .joinToString(";") { "${it.kind}:${(it.progress * 1000).roundToInt()}:${it.ms}:${(it.evolution * 100).roundToInt()}:${(it.magnitude * 10).roundToInt()}" }
            val key = buildString {
                append(layer.id).append('|').append(layer.tag).append('|').append(layer.shape)
                append('|').append((hw * k).roundToInt()).append('x').append((hh * k).roundToInt())
                append('|').append(fill).append('|').append(media?.absolutePath ?: "")
                append('|').append(videoBucket)
                append('|').append(el.text?.hashCode() ?: 0)
                append('|').append((el.letterSpacing * 100).roundToInt())
                append('|').append((el.lineSpacing * 1000).roundToInt())
                append('|').append(el.strokeColor?.joinToString(",") { (it * 255).roundToInt().toString() } ?: "")
                append('|').append(el.drawProgress?.joinToString(",") { (it * 10).roundToInt().toString() } ?: "")
                append('|').append(el.textTransform?.joinToString(";") { tt ->
                    tt.joinToString(",") { (it * 1000).roundToInt().toString() }
                } ?: "")
                append('|').append(partsKey)
                append('|').append(layer.attrs["size"] ?: "").append(',')
                    .append(layer.attrs["font"] ?: "").append(',')
                    .append(layer.attrs["wrapWidth"] ?: "").append(',')
                    .append(layer.attrs["align"] ?: "").append(',')
                    .append(layer.attrs["mediaFillMode"] ?: "")
                for ((name, prop) in layer.props) {
                    if (name == "location" || name == "scale" || name == "rotation" ||
                        name == "opacity" || name == "pivot" || name == "skew") continue
                    append('|').append(name).append('=')
                    when (val v = propValueAt(prop, env.tn)) {
                        is Float -> append((v * 1000).roundToInt())
                        is FloatArray -> append(v.joinToString(",") { (it * 1000).roundToInt().toString() })
                        else -> append(v?.toString()?.hashCode() ?: 0)
                    }
                }
            }
            texCache[key]?.let { return it }
            val bmp = rasterBitmap(sc, layer, env, el, hw, hh, k, fill, media, ms) ?: return 0
            val tex = engine.uploadBitmap(bmp)
            bmp.recycle()
            texCache[key] = tex
            while (texCache.size > 160) {
                val first = texCache.entries.first()
                GLES30.glDeleteTextures(1, intArrayOf(first.value), 0)
                texCache.remove(first.key)
            }
            return tex
        }

        private fun rasterBitmap(
            sc: Scene, layer: Layer, env: FxEnv, el: FxElState,
            hw: Float, hh: Float, k: Float, fill: Int, media: File?, ms: Long
        ): Bitmap? {
            val scale = (k * max(abs(el.sx), abs(el.sy))).coerceIn(0.05f, 2f)
            val bw = (hw * 2 * scale).roundToInt().coerceIn(16, 1024)
            val bh = (hh * 2 * scale).roundToInt().coerceIn(16, 1024)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.translate(bw / 2f, bh / 2f)
            canvas.scale(scale, scale)
            val isMedia = layer.fillType == "media" || layer.tag == "image" || layer.tag == "video"

            if (isMedia) {
                val srcBmp = media?.let { loadMediaBitmap(it, ms) }
                if (srcBmp != null) {
                    val path = shapePath(layer, hw, hh, env.tn)
                    canvas.save()
                    canvas.clipPath(path)
                    // mediaFillMode fill = cover, fit = contain.
                    val mode = (layer.attrs["mediaFillMode"] ?: "fill").lowercase()
                    val s = if (mode == "fit" || mode == "contain")
                        min(hw * 2 / srcBmp.width, hh * 2 / srcBmp.height)
                    else max(hw * 2 / srcBmp.width, hh * 2 / srcBmp.height)
                    val dw = srcBmp.width * s; val dh = srcBmp.height * s
                    canvas.drawBitmap(srcBmp, null, RectF(-dw / 2, -dh / 2, dw / 2, dh / 2),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    canvas.restore()
                    srcBmp.recycle()
                    drawBorderShadow(canvas, layer, env, hw, hh, fill)
                    return bmp
                }
                // Media hilang: placeholder checker + label, bukan hitam/transparan.
                drawPlaceholder(canvas, layer, hw, hh)
                return bmp
            }

            if (layer.tag == "text") {
                drawTextLayer(canvas, sc, layer, env, el, hw, hh, fill, ms)
                return bmp
            }

            // Shape / color / drawing.
            val path = shapePath(layer, hw, hh, env.tn)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val gradType = layer.props["gradientType"]?.value
            if (layer.fillType == "gradient" || gradType != null) {
                val c0 = colorOf(fxParseValue(layer.props["gradientStartColor"]?.value), Color.BLACK)
                val c1 = colorOf(fxParseValue(layer.props["gradientEndColor"]?.value), Color.WHITE)
                val a = propVec(layer.props["gradientStart"], env.tn, floatArrayOf(0f, 0f))
                val b = propVec(layer.props["gradientEnd"], env.tn, floatArrayOf(1f, 1f))
                paint.shader = if (gradType?.lowercase() == "radial") {
                    RadialGradient((a[0] * 2 - 1) * hw, (a[1] * 2 - 1) * hh,
                        max(hw, hh).coerceAtLeast(1f), c0, c1, Shader.TileMode.CLAMP)
                } else {
                    LinearGradient((a[0] * 2 - 1) * hw, (a[1] * 2 - 1) * hh,
                        (b[0] * 2 - 1) * hw, (b[1] * 2 - 1) * hh, c0, c1, Shader.TileMode.CLAMP)
                }
            } else {
                paint.color = fill
            }
            val shadowSize = propFloat(layer.props["shadowSize"], env.tn, 0f)
            if (shadowSize > 0) {
                val sc2 = colorOf(propValueAt(layer.props["shadowColor"], env.tn), Color.argb(160, 0, 0, 0))
                paint.setShadowLayer(shadowSize, 0f, shadowSize / 3, sc2)
            }
            val partsList = FxParts.listOf(layer.fxEffects, env, ms)
            if (partsList.isNotEmpty() && layer.pathParts.isNotEmpty()) {
                // grow/shake/morph per kontur; exclude = lubang destination-out.
                for ((qi, part) in layer.pathParts.withIndex()) {
                    if (part.second) continue
                    val st = FxParts.state(partsList, qi, layer.pathParts.size)
                    if (st.alpha <= 0f) continue
                    val pts = FxPath.flatten(part.first)
                    val bb = FxPath.bbox(pts)
                    val cx = bb[0] + bb[2] / 2; val cy = bb[1] + bb[3] / 2
                    val oldAlpha = paint.alpha
                    paint.alpha = (oldAlpha * st.alpha.coerceIn(0f, 1f)).roundToInt()
                    canvas.save()
                    canvas.translate(cx + st.dx, cy + st.dy)
                    canvas.scale(st.sc, st.sc)
                    canvas.translate(-cx, -cy)
                    if (st.morph > 0f) {
                        val mp = Path()
                        for ((j, q) in pts.withIndex()) {
                            val a = atan2(q.y - cy, q.x - cx)
                            val ex = cx + cos(a) * bb[2] / 2
                            val ey = cy + sin(a) * bb[3] / 2
                            val x = q.x + (ex - q.x) * st.morph
                            val y = q.y + (ey - q.y) * st.morph
                            if (j == 0) mp.moveTo(x, y) else mp.lineTo(x, y)
                        }
                        mp.close()
                        canvas.drawPath(mp, paint)
                    } else {
                        canvas.drawPath(svgPath(part.first), paint)
                    }
                    canvas.restore()
                    paint.alpha = oldAlpha
                }
                if (layer.pathParts.any { it.second }) {
                    val hole = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
                    for (part in layer.pathParts) if (part.second) {
                        canvas.drawPath(svgPath(part.first), hole)
                    }
                }
            } else if (layer.pathParts.any { it.second }) {
                canvas.drawPath(path, paint)
                val hole = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
                for (part in layer.pathParts) if (part.second) {
                    canvas.drawPath(svgPath(part.first), hole)
                }
            }
            val progress = el.drawProgress
            if (partsList.isNotEmpty() && layer.pathParts.isNotEmpty() ||
                layer.pathParts.any { it.second }) {
                // Sudah digambar per kontur di atas.
            } else if (progress != null) {
                canvas.save()
                val x0 = -hw + hw * 2 * (progress[0] / 100f).coerceIn(0f, 1f)
                val x1 = -hw + hw * 2 * (progress[1] / 100f).coerceIn(0f, 1f)
                canvas.clipRect(x0, -hh * 2, x1, hh * 2)
                canvas.drawPath(path, paint)
                canvas.restore()
            } else {
                canvas.drawPath(path, paint)
            }
            // Stroke path / border.
            val strokeW = propFloat(layer.props["strokeSize"], env.tn, 0f)
            if (strokeW > 0 && layer.props["strokeEnabled"]?.value != "false") {
                val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = strokeW
                    color = el.strokeColor?.let { colorOf(it, Color.WHITE) }
                        ?: colorOf(propValueAt(layer.props["strokeColor"], env.tn), Color.WHITE)
                    strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
                }
                canvas.drawPath(path, sp)
            }
            drawBorderShadow(canvas, layer, env, hw, hh, fill)
            return bmp
        }

        private fun drawBorderShadow(canvas: Canvas, layer: Layer, env: FxEnv, hw: Float, hh: Float, fill: Int) {
            val bw = propFloat(layer.props["borderSize"], env.tn, 0f)
            if (bw > 0) {
                val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = bw
                    color = colorOf(propValueAt(layer.props["borderColor"], env.tn), Color.BLACK)
                }
                canvas.drawPath(shapePath(layer, hw, hh, env.tn), bp)
            }
        }

        private fun drawPlaceholder(canvas: Canvas, layer: Layer, hw: Float, hh: Float) {
            val cell = max(16f, min(hw, hh) / 4)
            val p1 = Paint().apply { color = Color.rgb(58, 64, 72) }
            val p2 = Paint().apply { color = Color.rgb(92, 102, 116) }
            var y = -hh
            var row = 0
            while (y < hh) {
                var x = -hw
                var col = 0
                while (x < hw) {
                    canvas.drawRect(x, y, min(x + cell, hw), min(y + cell, hh), if ((row + col) % 2 == 0) p1 else p2)
                    x += cell; col++
                }
                y += cell; row++
            }
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = max(2f, cell / 8); color = Color.rgb(255, 193, 7)
            }
            canvas.drawRect(-hw, -hh, hw, hh, border)
            val label = layer.label.ifBlank { "Media hilang" }.take(28)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textAlign = Paint.Align.CENTER
                textSize = (min(hw, hh) / 5).coerceIn(14f, 64f)
                typeface = Typeface.DEFAULT_BOLD
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
            }
            canvas.drawText(label, 0f, tp.textSize / 3, tp)
        }

        private fun drawTextLayer(
            canvas: Canvas, sc: Scene, layer: Layer, env: FxEnv, el: FxElState,
            hw: Float, hh: Float, fill: Int, ms: Long = 0
        ) {
            val text = el.text ?: layer.content
            if (text.isBlank()) return
            val fontSize = (layer.attrs["size"]?.toFloatOrNull() ?: 56f).coerceAtLeast(6f)
            val wrap = layer.attrs["wrapWidth"]?.toFloatOrNull() ?: 0f
            val align = (layer.attrs["align"] ?: "center").lowercase()
            val fontName = layer.attrs["font"].orEmpty()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fill
                textSize = fontSize
                typeface = when {
                    fontName.contains("serif", true) && !fontName.contains("sans", true) -> Typeface.SERIF
                    fontName.contains("mono", true) -> Typeface.MONOSPACE
                    fontName.contains("700") || fontName.contains("bold", true) -> Typeface.DEFAULT_BOLD
                    else -> Typeface.DEFAULT
                }
                if (el.letterSpacing != 0f) letterSpacing = el.letterSpacing / fontSize
            }
            val shadowSize = propFloat(layer.props["shadowSize"], env.tn, 0f)
            if (shadowSize > 0) {
                paint.setShadowLayer(shadowSize, 0f, shadowSize / 3,
                    colorOf(propValueAt(layer.props["shadowColor"], env.tn), Color.argb(160, 0, 0, 0)))
            }
            val maxWidth = if (wrap > 0) wrap else hw * 2
            val lines = ArrayList<String>()
            for (raw in text.split("\n")) {
                if (raw.isEmpty()) { lines += ""; continue }
                var cur = ""
                for (word in raw.split(" ")) {
                    val cand = if (cur.isEmpty()) word else "$cur $word"
                    if (paint.measureText(cand) <= maxWidth || cur.isEmpty()) cur = cand
                    else { lines += cur; cur = word }
                }
                lines += cur
            }
            val lineH = fontSize * 1.25f * el.lineSpacing
            var y = -lineH * (lines.size - 1) / 2 + fontSize * 0.35f
            val tt = el.textTransform?.firstOrNull()
            val partsList = FxParts.listOf(layer.fxEffects, env, ms)
            val totalChars = max(1, lines.sumOf { it.length })
            var charOrd = 0
            for (line in lines) {
                val w = paint.measureText(line)
                var x = when (align) {
                    "left", "start" -> -hw
                    "right", "end" -> hw - w
                    else -> -w / 2
                }
                if ((tt != null || partsList.isNotEmpty()) && line.isNotEmpty()) {
                    // text-transform + grow/shake/morph-parts per huruf
                    // (parts dikomposisikan sesudah tt, seperti web).
                    var cx = x
                    for ((ci, ch) in line.withIndex()) {
                        val s = ch.toString()
                        val cw = paint.measureText(s)
                        val st = if (partsList.isNotEmpty())
                            FxParts.state(partsList, charOrd, totalChars) else null
                        charOrd++
                        if (st != null && st.alpha <= 0f) { cx += cw; continue }
                        var offX = 0f; var offY = 0f; var alphaMul = 1f
                        var rotT = 0f; var scT = 1f
                        if (tt != null) {
                            val ord = if (line.length > 1) ci.toFloat() / (line.length - 1) else 0f
                            if (ord >= tt[0] - tt[2] && ord <= tt[1] - tt[2]) {
                                offX = tt[4]; offY = tt[5]
                                alphaMul = (1f + tt[9]).coerceIn(0f, 1f)
                                rotT = tt[6]; scT = 1f + tt[7]
                            }
                        }
                        val oldAlpha = paint.alpha
                        paint.alpha = (oldAlpha * alphaMul * (st?.alpha ?: 1f)).roundToInt()
                        canvas.save()
                        if (st != null) {
                            val centerX = cx + cw / 2
                            canvas.translate(
                                centerX + st.dx - centerX * st.morph * 0.5f + offX,
                                y + st.dy + offY)
                            if (rotT != 0f) canvas.rotate(rotT)
                            canvas.scale(scT * st.sc * (1 - st.morph * 0.3f),
                                scT * st.sc * (1 + st.morph * 0.3f))
                            canvas.drawText(s, -cw / 2, 0f, paint)
                        } else {
                            canvas.translate(cx + offX, y + offY)
                            if (rotT != 0f) canvas.rotate(rotT)
                            if (scT != 1f) canvas.scale(scT, scT)
                            canvas.drawText(s, 0f, 0f, paint)
                        }
                        canvas.restore()
                        paint.alpha = oldAlpha
                        cx += cw
                    }
                } else {
                    charOrd += line.length
                    canvas.drawText(line, x, y, paint)
                }
                y += lineH
            }
            val bw = propFloat(layer.props["borderSize"], env.tn, 0f)
            if (bw > 0) {
                val bp = Paint(paint).apply {
                    style = Paint.Style.STROKE; strokeWidth = bw
                    color = colorOf(propValueAt(layer.props["borderColor"], env.tn), Color.BLACK)
                    shader = null
                }
                var by = -lineH * (lines.size - 1) / 2 + fontSize * 0.35f
                for (line in lines) {
                    val w = paint.measureText(line)
                    val x = when (align) {
                        "left", "start" -> -hw
                        "right", "end" -> hw - w
                        else -> -w / 2
                    }
                    canvas.drawText(line, x, by, bp)
                    by += lineH
                }
            }
        }

        private fun loadMediaBitmap(file: File, ms: Long): Bitmap? {
            val ext = file.extension.lowercase()
            if (ext in setOf("mp4", "mov", "webm", "mkv", "3gp")) {
                return runCatching {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(file.absolutePath)
                        r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        r.release()
                    }
                }.getOrNull()
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1024 || bounds.outHeight / (sample * 2) >= 1024) sample *= 2
            opts.inSampleSize = sample
            return BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }
}
