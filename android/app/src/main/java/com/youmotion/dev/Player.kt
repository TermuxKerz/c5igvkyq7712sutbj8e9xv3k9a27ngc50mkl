package com.youmotion.dev

import android.content.Context
import android.graphics.*
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

data class Kf(val t: Float, val v: String, val e: String?)
data class Prop(val value: String?, val kf: List<Kf> = emptyList())
data class Layer(
    val tag: String, val id: String, val label: String, val parent: String?,
    val startMs: Long, val endMs: Long, val hidden: Boolean, val blend: String,
    val fillType: String, val src: String, val shape: String, val content: String,
    val props: Map<String, Prop>, val effects: List<String>, val children: List<Layer> = emptyList()
)
data class Scene(val title: String, val w: Int, val h: Int, val bg: Int, val totalMs: Long, val fps: Int,
                 val layers: List<Layer>, val warnings: List<String>, val media: Map<String, String>)

object PresetParser {
    private val supported = setOf("oscillate","oscillate3","swing","swing2","shake2","randomdisplace","fade","blink2","spin","tile","wavewarp2","exposure","satvib","hueshift","mirror","lumakey3","wipe2","stretch2","swirl4","rgbsep","offset","vignette","solidcolor","colorize","sharpen","gaussianblur","dblur","zoomblur3","motionblur3","motionblur4")
    fun parse(xml: String): Scene {
        val clean = xml.replace(Regex("&(?!amp;|lt;|gt;|quot;|apos;|#)"), "&amp;")
        val p = XmlPullParserFactory.newInstance().newPullParser(); p.setInput(StringReader(clean))
        var title = "Preset"; var w = 1080; var h = 1920; var bg = Color.BLACK; var total = 10000L; var fps = 60
        val layers = mutableListOf<Layer>(); val media = mutableMapOf<String, String>(); val warnings = mutableListOf<String>()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "scene" -> {
                        title = p.getAttributeValue(null, "title") ?: title
                        w = p.getAttributeValue(null, "width")?.toIntOrNull() ?: w
                        h = p.getAttributeValue(null, "height")?.toIntOrNull() ?: h
                        total = p.getAttributeValue(null, "totalTime")?.toLongOrNull() ?: total
                        fps = p.getAttributeValue(null, "fps")?.toIntOrNull() ?: fps
                        bg = parseColor(p.getAttributeValue(null, "bgcolor")) ?: bg
                    }
                    "media" -> {
                        val uri = p.getAttributeValue(null, "uri").orEmpty()
                        val fn = p.getAttributeValue(null, "filename").orEmpty()
                        if (uri.isNotBlank()) media[uri] = fn
                    }
                    "shape","text","drawing","image","video","embedScene","nullobj","camera","color","audio" -> {
                        val layer = parseLayer(p, warnings)
                        if (layer != null) layers += layer
                    }
                }
            }
            event = p.next()
        }
        if (layers.isEmpty()) warnings += "Tidak ada layer yang bisa dibaca dari XML."
        val maxEnd = layers.maxOfOrNull { it.endMs } ?: total
        return Scene(title, w.coerceAtLeast(16), h.coerceAtLeast(16), bg, max(total, maxEnd).coerceAtLeast(100), fps, layers, warnings.distinct(), media)
    }
    private fun parseLayer(p: XmlPullParser, warnings: MutableList<String>): Layer? {
        val tag = p.name; val depth = p.depth
        val attrs = (0 until p.attributeCount).associate { p.getAttributeName(it) to p.getAttributeValue(it) }
        val props = mutableMapOf<String, Prop>(); val effects = mutableListOf<String>()
        var content = ""
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == tag)) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "transform" -> {
                        var e2 = p.next()
                        while (!(e2 == XmlPullParser.END_TAG && p.name == "transform")) {
                            if (e2 == XmlPullParser.START_TAG) props[p.name] = readProp(p)
                            e2 = p.next()
                        }
                    }
                    "property" -> {
                        val name = p.getAttributeValue(null, "name").orEmpty()
                        val value = p.getAttributeValue(null, "value")
                        props[name] = readProp(p, value)
                    }
                    "effect" -> {
                        val id = p.getAttributeValue(null, "id").orEmpty()
                        val short = id.substringAfterLast('.')
                        effects += short
                        if (short.isNotBlank() && short !in supported) warnings += "Efek belum didukung native: $short"
                        skip(p)
                    }
                    "content" -> { content = readText(p) }
                    "fillColor","gradient","border","shadow" -> props[p.name] = readProp(p, p.getAttributeValue(null, "value") ?: p.getAttributeValue(null, "startColor"))
                    "scene" -> skip(p)
                    else -> skip(p)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        val endRaw = attrs["endTime"]?.toLongOrNull() ?: Long.MAX_VALUE / 4
        return Layer(tag, attrs["id"].orEmpty(), attrs["label"].orEmpty(), attrs["parent"],
            attrs["startTime"]?.toLongOrNull() ?: 0L, if (endRaw > 1_000_000_000L) Long.MAX_VALUE / 4 else endRaw,
            attrs["hidden"] == "true", attrs["blending"].orEmpty(), attrs["fillType"].orEmpty(),
            attrs["fillImage"] ?: attrs["fillVideo"] ?: attrs["src"].orEmpty(), attrs["s"].orEmpty(), content, props, effects)
    }
    private fun readProp(p: XmlPullParser, initial: String? = null): Prop {
        val tag = p.name; val depth = p.depth
        var value = initial ?: p.getAttributeValue(null, "value")
        val kfs = mutableListOf<Kf>()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == tag)) {
            if (event == XmlPullParser.START_TAG && p.name == "kf") {
                kfs += Kf(p.getAttributeValue(null, "t")?.toFloatOrNull() ?: 0f, p.getAttributeValue(null, "v").orEmpty(), p.getAttributeValue(null, "e"))
                skip(p)
            } else if (event == XmlPullParser.TEXT && value.isNullOrBlank()) value = p.text?.trim()
            else if (event == XmlPullParser.START_TAG) skip(p)
            if (event == XmlPullParser.END_DOCUMENT) break
            event = p.next()
        }
        return Prop(value, kfs)
    }
    private fun readText(p: XmlPullParser): String {
        val tag = p.name; val depth = p.depth; val sb = StringBuilder()
        var event = p.next()
        while (!(event == XmlPullParser.END_TAG && p.depth == depth && p.name == tag)) {
            if (event == XmlPullParser.TEXT) sb.append(p.text)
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
                4 -> { val a = hex[0].digitToInt(16) * 17; val r = hex[1].digitToInt(16) * 17; val g = hex[2].digitToInt(16) * 17; val b = hex[3].digitToInt(16) * 17; Color.argb(a, r, g, b) }
                3 -> { val r = hex[0].digitToInt(16) * 17; val g = hex[1].digitToInt(16) * 17; val b = hex[2].digitToInt(16) * 17; Color.rgb(r, g, b) }
                else -> null
            }
        }.getOrNull()
    }
}

fun propAt(prop: Prop?, layer: Layer, ms: Long): String? {
    if (prop == null) return null
    if (prop.kf.isEmpty()) return prop.value
    val dur = (layer.endMs - layer.startMs).coerceAtLeast(1)
    val t = ((ms - layer.startMs).toFloat() / dur).coerceIn(0f, 1f)
    val sorted = prop.kf.sortedBy { it.t }
    if (t <= sorted.first().t) return sorted.first().v
    if (t >= sorted.last().t) return sorted.last().v
    for (i in 0 until sorted.size - 1) {
        val a = sorted[i]; val b = sorted[i + 1]
        if (t in a.t..b.t) {
            val f = if (b.t == a.t) 0f else (t - a.t) / (b.t - a.t)
            val av = a.v.split(",").map { it.trim().toFloatOrNull() }
            val bv = b.v.split(",").map { it.trim().toFloatOrNull() }
            if (av.all { it != null } && bv.all { it != null } && av.size == bv.size)
                return av.indices.joinToString(",") { (av[it]!! + (bv[it]!! - av[it]!!) * f).toString() }
            return if (f < 0.5f) a.v else b.v
        }
    }
    return prop.value
}
fun vec(s: String?, defX: Float, defY: Float): Pair<Float, Float> {
    val parts = s?.split(",")?.map { it.trim().toFloatOrNull() } ?: return defX to defY
    return (parts.getOrNull(0) ?: defX) to (parts.getOrNull(1) ?: defY)
}

class GlPlayerView(ctx: Context) : GLSurfaceView(ctx) {
    var scene: Scene? = null
    var mediaDir: File? = null
    var replacedBitmap: Bitmap? = null
    @Volatile var timeMs: Long = 0
    private val renderer = Renderer()
    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
    fun release() { renderer.releaseTextures() }

    inner class Renderer : GLSurfaceView.Renderer {
        private var program = 0; private var posLoc = 0; private var uvLoc = 0; private var texLoc = 0; private var colorLoc = 0; private var useTexLoc = 0
        private var vw = 1; private var vh = 1
        private val textures = mutableMapOf<String, Int>()
        private var replacedTex = 0; private var replacedHash = 0
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val vs = "#version 300 es\nlayout(location=0) in vec2 aPos; layout(location=1) in vec2 aUv; out vec2 vUv; void main(){vUv=aUv;gl_Position=vec4(aPos,0.0,1.0);}"
            val fs = "#version 300 es\nprecision mediump float; in vec2 vUv; uniform sampler2D uTex; uniform vec4 uColor; uniform float uUseTex; out vec4 o; void main(){vec4 t=texture(uTex,vUv); o=mix(uColor,t*uColor,uUseTex);}"
            program = link(vs, fs)
            posLoc = GLES30.glGetAttribLocation(program, "aPos"); uvLoc = GLES30.glGetAttribLocation(program, "aUv")
            texLoc = GLES30.glGetUniformLocation(program, "uTex"); colorLoc = GLES30.glGetUniformLocation(program, "uColor"); useTexLoc = GLES30.glGetUniformLocation(program, "uUseTex")
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }
        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { vw = w; vh = h; GLES30.glViewport(0, 0, w, h) }
        override fun onDrawFrame(gl: GL10?) {
            val sc = scene
            val bg = sc?.bg ?: Color.rgb(11, 16, 12)
            GLES30.glClearColor(Color.red(bg)/255f, Color.green(bg)/255f, Color.blue(bg)/255f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (sc == null || program == 0) return
            val scale = min(vw.toFloat() / sc.w, vh.toFloat() / sc.h)
            val ox = (vw - sc.w * scale) / 2f; val oy = (vh - sc.h * scale) / 2f
            fun nx(x: Float) = ((ox + x * scale) / vw) * 2f - 1f
            fun ny(y: Float) = 1f - ((oy + y * scale) / vh) * 2f
            GLES30.glUseProgram(program)
            for (layer in sc.layers) {
                if (layer.hidden || layer.tag == "audio" || layer.tag == "nullobj" || layer.tag == "camera") continue
                if (timeMs < layer.startMs || timeMs > min(layer.endMs, sc.totalMs)) continue
                val loc = vec(propAt(layer.props["location"], layer, timeMs), sc.w / 2f, sc.h / 2f)
                val size = vec(propAt(layer.props["size"], layer, timeMs), sc.w / 2f, sc.h / 2f)
                val scl = vec(propAt(layer.props["scale"], layer, timeMs), 1f, 1f)
                val opacity = (propAt(layer.props["opacity"], layer, timeMs)?.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)
                val hw = abs(size.first * scl.first).coerceAtLeast(2f); val hh = abs(size.second * scl.second).coerceAtLeast(2f)
                val x0 = loc.first - hw; val x1 = loc.first + hw; val y0 = loc.second - hh; val y1 = loc.second + hh
                val verts = floatArrayOf(nx(x0),ny(y1),0f,1f, nx(x1),ny(y1),1f,1f, nx(x0),ny(y0),0f,0f, nx(x1),ny(y0),1f,0f)
                val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(verts)
                buf.position(0); GLES30.glVertexAttribPointer(posLoc, 2, GLES30.GL_FLOAT, false, 16, buf); GLES30.glEnableVertexAttribArray(posLoc)
                buf.position(2); GLES30.glVertexAttribPointer(uvLoc, 2, GLES30.GL_FLOAT, false, 16, buf); GLES30.glEnableVertexAttribArray(uvLoc)
                var tex = 0
                val bmp = replacedBitmap
                if (bmp != null && (layer.fillType == "media" || layer.tag == "image")) {
                    val hash = System.identityHashCode(bmp)
                    if (hash != replacedHash) { if (replacedTex != 0) GLES30.glDeleteTextures(1, intArrayOf(replacedTex), 0); replacedTex = upload(bmp); replacedHash = hash }
                    tex = replacedTex
                } else if (layer.src.isNotBlank()) {
                    tex = textureFor(layer.src)
                } else if (layer.tag == "text" && layer.content.isNotBlank()) {
                    tex = textTexture(layer)
                }
                val fill = PresetParser.parseColor(propAt(layer.props["fillColor"], layer, timeMs)) ?: Color.WHITE
                GLES30.glUniform4f(colorLoc, Color.red(fill)/255f, Color.green(fill)/255f, Color.blue(fill)/255f, opacity)
                GLES30.glUniform1f(useTexLoc, if (tex != 0) 1f else 0f)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex); GLES30.glUniform1i(texLoc, 0)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                GLES30.glDisableVertexAttribArray(posLoc); GLES30.glDisableVertexAttribArray(uvLoc)
            }
        }
        private fun textureFor(src: String): Int {
            textures[src]?.let { return it }
            val dir = mediaDir ?: return 0
            val name = File(src).name
            val file = listOf(File(dir, name), File(dir, src)).firstOrNull { it.exists() } ?: dir.walkTopDown().firstOrNull { it.name == name } ?: return 0
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return 0
            val tex = upload(bmp); textures[src] = tex; return tex
        }
        private fun textTexture(layer: Layer): Int {
            val key = "text:" + layer.id + ":" + layer.content.hashCode()
            textures[key]?.let { return it }
            val bmp = Bitmap.createBitmap(1024, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp); val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 72f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
            val lines = layer.content.lines().take(3)
            lines.forEachIndexed { i, line -> canvas.drawText(line.take(40), 512f, 100f + i * 80f, paint) }
            val tex = upload(bmp); textures[key] = tex; return tex
        }
        private fun upload(bmp: Bitmap): Int {
            val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            return ids[0]
        }
        fun releaseTextures() { textures.values.forEach { GLES30.glDeleteTextures(1, intArrayOf(it), 0) }; textures.clear() }
        private fun compile(type: Int, src: String): Int {
            val id = GLES30.glCreateShader(type); GLES30.glShaderSource(id, src); GLES30.glCompileShader(id); return id
        }
        private fun link(vs: String, fs: String): Int {
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
            GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
            GLES30.glLinkProgram(p); return p
        }
    }
}
