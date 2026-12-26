package com.youmotion.dev

import kotlin.math.*

/** Satu instance efek dari XML preset: id penuh + semua property + keyframe. */
data class FxEffect(
    val id: String,
    val hidden: Boolean = false,
    val local: Boolean = false,
    val params: Map<String, Prop> = emptyMap(),
    val paramTypes: Map<String, String> = emptyMap()
) {
    val short: String get() = id.substringAfterLast('.')
    /** Id katalog sesudah alias mod lama; null = tidak dikenal sama sekali. */
    val resolvedId: String? get() = FxCatalog.resolve(id)
}

data class FxParam(
    val t: String, val id: String?, val def: String?, val type: String?,
    val src: String?, val srcFile: String?, val ds: Int, val invert: Boolean
)

data class FxPass(val target: String?, val effect: String?, val src: String?)

/** Definisi efek dari pack runtime (bukan dari repo/APK). */
data class FxDef(
    val id: String, val file: String, val name: String, val cat: String,
    val params: List<FxParam>, val ty: Map<String, String>, val gn: Map<String, String>,
    val host: List<String>, val passes: List<String?>, val passFx: List<FxPass>,
    val iterParam: String?, val fs: String, val fsg: Map<String, String>,
    val vsrc: String, val vsg: Map<String, String>, val hasScript: Boolean
) {
    val short: String get() = file.removeSuffix(".xml").ifBlank { id.substringAfterLast('.') }
    val isShader: Boolean get() = fs.isNotBlank() || fsg.isNotEmpty()
}

object FxCatalog {
    const val COUNT = FxRegistry.COUNT
    val categories: Array<String> get() = FxRegistry.categories

    // Alias id mod/versi lama -> id katalog (semantik web gl.js FX_ALIAS).
    private val alias = mapOf(
        "com.alightcreative.effects.deepglow2" to "com.alightcreative.effects.softglow",
        "com.alightcreative.effects.deepglow" to "com.alightcreative.effects.softglow",
        "com.alightcreative.effects.dropshadow" to "com.alightcreative.effects.longshadow2",
        "com.alightcreative.effects.newcolortemp" to "com.alightcreative.effects.colortemperature",
        "com.alightcreative.effects.sharpenv3" to "com.alightcreative.effects.sharpen",
        "com.alightcreative.effects.hsl" to "com.alightcreative.effects.satvib",
        "com.alightcreative.effects.wipe2new" to "com.alightcreative.effects.wipe2",
        "com.alightcreative.effects.gaussianblurplus" to "com.alightcreative.effects.gaussianblur",
        "com.alightcreative.effects.edgeline" to "com.alightcreative.effects.findedges",
        "com.alightcreative.effects.hdr" to "com.alightcreative.effects.highlightshadow",
        "com.alightcreative.effects.fastadjusting" to "com.alightcreative.effects.exposure",
        "com.alightcreative.effects.qualityfixer" to "com.alightcreative.effects.sharpen",
        "com.alightcreative.effects.opticcompesation" to "com.alightcreative.effects.pinchbulge2",
        "com.alightcreative.effects.lutreader" to "com.alightcreative.effects.satvib",
        "com.alightcreative.effects.moblurplus" to "com.alightcreative.effects.motionblur",
        "com.alightcreative.effects.moblurae" to "com.alightcreative.effects.motionblur",
        "com.alightcreative.effects.deepglow_enc" to "com.alightcreative.effects.softglow",
        "com.alightcreative.effects.dream_bloom" to "com.alightcreative.effects.lightglow",
        "com.goldmotion.effects.v51.fastfilmglow" to "com.alightcreative.effects.lightglow",
        "com.alightcreative.effects.dropshadow.custom" to "com.alightcreative.internal.shadow",
        "com.alightcreative.effects.colorgrade" to "com.alightcreative.effects.exposure",
        "com.alightcreative.effects.noisefade" to "com.alightcreative.effects.dissolve",
        "com.alightcreative.effects.transform2" to "com.alightcreative.effects.transform",
        "com.alightcreative.internal.smoothbevelnew" to "com.alightcreative.internal.smoothbevel",
        "com.alightcreative.effects.chromabbr" to "com.alightcreative.effects.rgbsep",
        "com.alightcreative.effects.lensd" to "com.alightcreative.effects.pinchbulge2",
        "com.alightcreative.effects.hexagonblur" to "com.alightcreative.effects.gaussianblur",
        "com.rilu.effects.deepglowpro" to "com.alightcreative.effects.lightglow",
        "com.alightcreative.effects.textureflux" to "com.alightcreative.effects.turbulence2",
        "com.alightcreative.effects.newoffsetglitch" to "com.alightcreative.effects.turbulentdisplace3",
        "com.alightcreative.effects.hardglitch" to "com.alightcreative.effects.turbulentdisplace3",
        "com.alightcreative.fourcolorgradientnew" to "com.alightcreative.fourcolorgradient",
        "com.alightcreative.effects.innerblurplus" to "com.alightcreative.effects.innerblur",
        "com.alightcreative.effects.extrudeflat" to "com.alightcreative.effects.extrude",
        "com.alightcreative.effects.extrudepoint" to "com.alightcreative.effects.extrude",
        "com.alightcreative.effects.softblooom" to "com.alightcreative.effects.lightglow",
        "com.alightcreative.effects.rgbsep3" to "com.alightcreative.effects.rgbsep",
        "com.alightcreative.effects.halftone_lightdots" to "com.alightcreative.effects.halftonedots",
        "com.alightcreative.effects.lensblurobs" to "com.alightcreative.effects.lensblur2"
    )

    fun isRegistered(id: String): Boolean = FxRegistry.lookup(id) >= 0
    fun isAlias(id: String): Boolean = alias.containsKey(id)
    /** Id katalog untuk id XML, atau null bila benar-benar di luar katalog+alias. */
    fun resolve(id: String): String? = when {
        isRegistered(id) -> id
        alias[id] != null -> alias[id]
        else -> null
    }
    fun categoryOf(id: String): String? {
        val v = FxRegistry.lookup(resolve(id) ?: return null)
        return if (v < 0) null else FxRegistry.categories[v shr 2]
    }
    /** 1=shader 2=script 3=keduanya 0=host/internal, -1=tidak terdaftar. */
    fun kindOf(id: String): Int {
        val v = FxRegistry.lookup(resolve(id) ?: return -1)
        return if (v < 0) -1 else v and 3
    }
    fun hashOf(id: String): Long = FxRegistry.hash(id)
    fun registrySize(): Int = FxRegistry.size
    fun registryDistinct(): Int = FxRegistry.distinctHashes()

    private val nativeBlend = setOf("screen", "exclude", "mask")
    private val blendAlias = mapOf("multiply" to "colormultiply", "difference" to "diff", "add" to "lineardodge", "luminosity" to "luminance")
    /** Id efek blend katalog untuk nama blending layer; null = normal/native/clip. */
    fun blendFxId(name: String): String? {
        val n = name.lowercase().replace('_', '-')
        if (n.isBlank() || n == "normal" || n in nativeBlend || n == "clipping-mask" || n == "clippingmask") return null
        val id = "com.alightcreative.blend." + (blendAlias[n] ?: n.replace("-", ""))
        return if (isRegistered(id)) id else null
    }
    fun isNativeBlend(name: String): Boolean = name.lowercase() in nativeBlend
}

/* ---------- nilai & easing (meniru pv/ease/atvKf web) ---------- */

/** Parse nilai XML: "#AARRGGBB" -> [r,g,b,a] 0..1, "x,y" -> list, bool, angka, string. */
fun fxParseValue(s: String?): Any? {
    if (s == null) return null
    val v = s.trim()
    if (v.startsWith("#")) {
        var hex = v.substring(1)
        if (hex.isEmpty() || hex.any { it.digitToIntOrNull(16) == null }) return v
        if (hex.length == 3 || hex.length == 4) hex = hex.map { "$it$it" }.joinToString("")
        if (hex.length == 6) hex = "FF$hex"
        if (hex.length != 8) return v
        val n = hex.toLong(16)
        return floatArrayOf(
            ((n shr 16) and 255) / 255f, ((n shr 8) and 255) / 255f,
            (n and 255) / 255f, ((n shr 24) and 255) / 255f
        )
    }
    if (v.contains(',')) return v.split(',').map { it.trim().toFloatOrNull() ?: Float.NaN }.toFloatArray()
    if (v == "true" || v == "false") return v == "true"
    return v.toFloatOrNull() ?: v
}

private fun bezier(x1: Float, y1: Float, x2: Float, y2: Float): (Float) -> Float = { t ->
    if (t <= 0f) 0f else if (t >= 1f) 1f else {
        var lo = 0f; var hi = 1f; var u = t
        for (i in 0 until 24) {
            val x = 3 * (1 - u) * (1 - u) * u * x1 + 3 * (1 - u) * u * u * x2 + u * u * u
            if (abs(x - t) < 1e-7f) break
            if (x < t) lo = u else hi = u
            val d = 3 * (1 - u) * (1 - u) * x1 + 6 * (1 - u) * u * (x2 - x1) + 3 * u * u * (1 - x2)
            val un = if (d > 1e-6f) u - (x - t) / d else (lo + hi) / 2
            u = if (un > lo && un < hi) un else (lo + hi) / 2
        }
        3 * (1 - u) * (1 - u) * u * y1 + 3 * (1 - u) * u * u * y2 + u * u * u
    }
}

private fun elasticEase(a: Float, c: Float, d: Float): (Float) -> Float = { u ->
    if (a <= 0f) u else {
        val pw = 1 + 15 * c * c
        fun ring(t: Float) = 1 - d * abs(1 - t).pow(pw) * cos(PI.toFloat() * t / a)
        val x = u / a
        if (x >= 1f) ring(u) else {
            val f = x * x * x
            f * ring(u) + (1 - f) * ring(a) * (1 - cos(PI.toFloat() * x)) / 2
        }
    }
}

private fun bounceEase(l: Float, b: Float): (Float) -> Float = { u ->
    if (l <= 0f) u else {
        val drop = l / 2
        if (u < drop) { val q = u / drop; q * q } else {
            var start = drop; var len = l * b; var h = b; var out = 1f; var done = false
            var i = 0
            while (!done && i < 10000 && h >= 0.0055f && (start + len <= 1 + 1e-6f || (u < 1 && len >= 0.1f && 3 * (1 - start) >= len))) {
                if (u < start + len) { out = 1 - 4 * h * (u - start) * (start + len - u) / (len * len); done = true }
                start += len; len *= b; h *= b; i++
            }
            out
        }
    }
}

private fun stepEase(l: Float, sm: Float): (Float) -> Float = { u ->
    when {
        u >= 1f -> 1f
        u <= 0f -> 0f
        l <= 0f -> u
        else -> {
            val st = floor(u / l)
            val rise = sm * l
            val into = u - st * l - (l - rise)
            var up = 0f
            if (rise > 0 && into > 0) { val x = into / rise; up = x * x * (3 - 2 * x) }
            l * (st + up)
        }
    }
}

/** Easing string AM: "cubicBezier ..", "elastic ..", "bounce ..", "step ..", prefix reverse/local. */
fun fxEase(e: String?): ((Float) -> Float)? {
    if (e.isNullOrBlank()) return null
    val a = e.trim().split(Regex("\\s+"))
    var i = 0; var rev = 0
    while (i < a.size && (a[i] == "reverse" || a[i] == "local")) { if (a[i] == "reverse") rev++; i++ }
    if (i >= a.size) return null
    val nums = a.drop(i + 1).mapNotNull { it.toFloatOrNull() }
    val base: (Float) -> Float = when (a[i]) {
        "cubicBezier" -> if (nums.size >= 4) bezier(nums[0], nums[1], nums[2], nums[3]) else return null
        "elastic" -> elasticEase(nums.getOrElse(0) { 0.3f }, nums.getOrElse(1) { 0f }, nums.getOrElse(2) { 1f })
        "bounce" -> bounceEase(nums.getOrElse(0) { 0.5f }, nums.getOrElse(1) { 0.5f })
        "step" -> stepEase(nums.getOrElse(0) { 0.25f }, nums.getOrElse(1) { 0f })
        else -> return null
    }
    return if (rev % 2 == 1) ({ u: Float -> 1 - base(1 - u) }) else base
}

/** Nilai Prop pada tn (0..1 waktu layer): Float / FloatArray / Boolean / String. */
fun propValueAt(prop: Prop?, tn: Float): Any? {
    if (prop == null) return null
    if (prop.kf.isEmpty()) return fxParseValue(prop.value)
    val k = prop.kf.sortedBy { it.t }
    if (tn <= k.first().t) return fxParseValue(k.first().v)
    if (tn >= k.last().t) return fxParseValue(k.last().v)
    var lo = 1; var hi = k.size
    while (lo < hi) { val mid = (lo + hi) ushr 1; if (tn < k[mid].t) hi = mid else lo = mid + 1 }
    val a = k[lo - 1]; val b = k[lo]
    var u = (tn - a.t) / (if (b.t == a.t) 1f else b.t - a.t)
    fxEase(b.e)?.let { u = it(u) }
    val av = fxParseValue(a.v); val bv = fxParseValue(b.v)
    return when {
        av is Float && bv is Float -> av + (bv - av) * u
        av is FloatArray && bv is FloatArray -> FloatArray(av.size) { j -> av[j] + ((bv.getOrElse(j) { av[j] }) - av[j]) * u }
        else -> if (u >= 0.5f) bv else av
    }
}

fun propFloat(prop: Prop?, tn: Float, def: Float): Float =
    (propValueAt(prop, tn) as? Float)?.takeIf { it.isFinite() } ?: def

fun propVec(prop: Prop?, tn: Float, def: FloatArray): FloatArray {
    val v = propValueAt(prop, tn)
    return when (v) {
        is FloatArray -> FloatArray(def.size) { v.getOrElse(it) { def[it] } }
        is Float -> FloatArray(def.size) { v }
        else -> def.copyOf()
    }
}

/* ---------- semantik script & host (tanpa eksekusi JS) ---------- */

data class FxEnv(
    val tn: Float,            // 0..1 waktu layer
    val durationSec: Float,
    val absTimeSec: Float,
    val frame: Int,
    val fps: Int,
    val inTimeSec: Float = 0f,
    val velX: Float = 0f, val velY: Float = 0f,
    val scaleVel: Float = 0f, val angVel: Float = 0f,
    val sceneW: Int = 1080, val sceneH: Int = 1920
)

/** Keadaan layer yang dimutasi efek script/host sebelum raster+shader. */
class FxElState(
    var x: Float, var y: Float, var z: Float,
    var sx: Float, var sy: Float, var rot: Float,
    var alpha: Float, var text: String?
) {
    var shaderGroups: List<Int>? = null   // dipilih script grup (motionblur/dll)
    var letterSpacing: Float = 0f
    var lineSpacing: Float = 1f
    var strokeColor: FloatArray? = null
    var drawProgress: FloatArray? = null  // [start,end] persen
    var textTransform: MutableList<FloatArray>? = null // start,end,phase,comp,offx,offy,angle,scale,stretch,alpha
    var timeQuantSteps: Float = 0f
    var parentHelper: FloatArray? = null  // scaleMode,rotateMode,scaleW,rotateW
}

object FxNoise {
    // Simplex 3D (Gustavson), permutasi seed tetap seperti web.
    private val perm = IntArray(512)
    private val grad = arrayOf(
        intArrayOf(1, 1, 0), intArrayOf(-1, 1, 0), intArrayOf(1, -1, 0), intArrayOf(-1, -1, 0),
        intArrayOf(1, 0, 1), intArrayOf(-1, 0, 1), intArrayOf(1, 0, -1), intArrayOf(-1, 0, -1),
        intArrayOf(0, 1, 1), intArrayOf(0, -1, 1), intArrayOf(0, 1, -1), intArrayOf(0, -1, -1)
    )
    init {
        val p = IntArray(256) { it }
        var s = 1234567L
        for (i in 255 downTo 1) {
            s = (s * 1103515245 + 12345) and 0x7fffffff
            val j = (s % (i + 1)).toInt()
            val tmp = p[i]; p[i] = p[j]; p[j] = tmp
        }
        for (i in 0 until 512) perm[i] = p[i and 255]
    }
    fun simplex(xIn: Float, yIn: Float, zIn: Float = 0f): Float {
        if (!(abs(xIn) < 1e7f && abs(yIn) < 1e7f && abs(zIn) < 1e7f)) return 0f
        val f = 1f / 3f; val g = 1f / 6f
        val sk = (xIn + yIn + zIn) * f
        val i = floor(xIn + sk).toInt(); val j = floor(yIn + sk).toInt(); val k = floor(zIn + sk).toInt()
        val un = (i + j + k) * g
        val x0 = xIn - (i - un); val y0 = yIn - (j - un); val z0 = zIn - (k - un)
        var i1 = 0; var j1 = 0; var k1 = 0; var i2 = 0; var j2 = 0; var k2 = 0
        if (x0 >= y0) {
            if (y0 >= z0) { i1 = 1; i2 = 1; j2 = 1 } else if (x0 >= z0) { i1 = 1; i2 = 1; k2 = 1 } else { k1 = 1; i2 = 1; k2 = 1 }
        } else {
            if (y0 < z0) { k1 = 1; j2 = 1; k2 = 1 } else if (x0 < z0) { j1 = 1; j2 = 1; k2 = 1 } else { j1 = 1; i2 = 1; j2 = 1 }
        }
        val d = arrayOf(
            floatArrayOf(x0, y0, z0),
            floatArrayOf(x0 - i1 + g, y0 - j1 + g, z0 - k1 + g),
            floatArrayOf(x0 - i2 + 2 * g, y0 - j2 + 2 * g, z0 - k2 + 2 * g),
            floatArrayOf(x0 - 1 + 3 * g, y0 - 1 + 3 * g, z0 - 1 + 3 * g)
        )
        val ii = i and 255; val jj = j and 255; val kk = k and 255
        val gi = intArrayOf(
            perm[ii + perm[jj + perm[kk]]] % 12,
            perm[ii + i1 + perm[jj + j1 + perm[kk + k1]]] % 12,
            perm[ii + i2 + perm[jj + j2 + perm[kk + k2]]] % 12,
            perm[ii + 1 + perm[jj + 1 + perm[kk + 1]]] % 12
        )
        var n = 0f
        for (c in 0 until 4) {
            var w = 0.6f - d[c][0] * d[c][0] - d[c][1] * d[c][1] - d[c][2] * d[c][2]
            if (w > 0) {
                w *= w
                val gr = grad[gi[c]]
                n += w * w * (gr[0] * d[c][0] + gr[1] * d[c][1] + gr[2] * d[c][2])
            }
        }
        return 32 * n
    }
    fun triangle(x: Float): Float {
        val v = ((x % 1) + 1) % 1
        return when { v < 0.25f -> 4 * v; v < 0.75f -> 2 - 4 * v; else -> 4 * v - 4 }
    }
}

object FxScript {
    // Param bertipe hz/rpm: nilai script = siklus terintegrasi (web pvAt).
    private val hzParam = mapOf(
        "blink2" to "freq", "flicker2" to "freq", "oscillate2" to "freq", "oscillate3" to "freq",
        "pulsate2" to "freq", "pulseopacity2" to "freq", "shake2" to "freq", "swing2" to "freq"
    )

    /** Akses param efek pada tn; hz/rpm diintegrasikan seperti host web. */
    fun param(e: FxEffect, name: String, env: FxEnv, def: Float): Float {
        val prop = e.params[name] ?: return def
        val short = e.resolvedId?.substringAfterLast('.') ?: e.short
        val isHz = hzParam[short] == name
        val isRpm = short == "spin" && name == "rpm"
        if (!isHz && !isRpm) return propFloat(prop, env.tn, def)
        val dur = env.durationSec
        val cyc = if (prop.kf.isEmpty()) {
            propFloat(prop, env.tn, def) * env.tn * dur
        } else {
            val n = 24; var sum = 0f
            for (i in 0 until n) sum += propFloat(prop, env.tn * (i + 0.5f) / n, def)
            sum / n * env.tn * dur
        }
        return if (isRpm) cyc * 6 else cyc
    }

    private fun p(e: FxEffect, n: String, env: FxEnv, d: Float) = param(e, n, env, d)
    private fun pv(e: FxEffect, n: String, env: FxEnv, d: FloatArray) = propVec(e.params[n], env.tn, d)
    private fun pb(e: FxEffect, n: String, env: FxEnv, d: Boolean): Boolean =
        (propValueAt(e.params[n], env.tn) as? Boolean) ?: d

    private fun wave(type: Float, arg: Float): Float =
        if (type == 0f) sin(arg * 3.14159f) else FxNoise.triangle(arg / 2)

    /** Terapkan semua efek script/host layer (urutan XML). Shader ditangani FxGl. */
    fun applyAll(effects: List<FxEffect>, env: FxEnv, el: FxElState) {
        for (e in effects) {
            if (e.hidden) continue
            val id = e.resolvedId ?: continue
            applyOne(e, id.substringAfterLast('.'), env, el)
        }
        if (!el.alpha.isFinite()) el.alpha = 0f
        el.alpha = el.alpha.coerceIn(0f, 1f)
    }

    /** Grup shader yang dipilih script untuk efek ini, null = semua grup. */
    fun shaderGroups(e: FxEffect, env: FxEnv, el: FxElState): List<Int>? {
        val short = e.resolvedId?.substringAfterLast('.') ?: return null
        return when (short) {
            "chromakey", "chromakey-adv", "replacecolor", "spotcolor", "spotcolor2" -> listOf(0)
            "gaussianblur" -> if (p(e, "strength", env, 0f) > 0.0001f) listOf(0) else emptyList()
            "voronoi2" -> listOf(if (p(e, "lineWidth", env, 0f) > 0.001f) 1 else 0)
            "hollowbox" -> {
                val modes = listOf("leftMode", "bottomMode", "frontMode", "rightMode", "topMode", "backMode")
                listOf(when {
                    p(e, "thick", env, 0f) < 0.0001f -> 3
                    modes.all { val m = p(e, it, env, 0f); m == 0f || m == 1f } ->
                        if (p(e, "shadingType", env, 0f) == 1f) 2 else 1
                    else -> 0
                })
            }
            "motionblur", "motionblur2", "motionblur3", "motionblur4" -> {
                val g = mutableListOf<Int>()
                if (pb(e, "usePos", env, true) && (abs(env.velX) > 0.0001f || abs(env.velY) > 0.0001f)) g += 2
                if (pb(e, "useScale", env, true) && abs(env.scaleVel) > 0.0001f) g += 1
                if (pb(e, "useAngle", env, true) && abs(env.angVel) > 0.0001f) g += 0
                g
            }
            else -> null
        }
    }

    private fun applyOne(e: FxEffect, short: String, env: FxEnv, el: FxElState) {
        val tn = env.tn; val dur = env.durationSec
        when (short) {
            "blink" -> if ((tn * dur * p(e, "freq", env, 2f)) % 1f > 0.5f) el.alpha = 0f
            "blink2" -> if (p(e, "freq", env, 2f) % 1f > 0.5f) el.alpha = 0f
            "fade" -> {
                val inT = if (dur > 0) p(e, "inTime", env, 0.5f) / dur else 0f
                val outT = if (dur > 0) p(e, "outTime", env, 0.5f) / dur else 0f
                fun eio(t: Float) = if (t < 0.5f) 2 * t * t else -1 + (4 - 2 * t) * t
                if (inT > 0 && tn < inT) el.alpha *= eio((tn / inT).coerceIn(0f, 1f))
                if (outT > 0 && tn > 1 - outT) el.alpha *= eio(((1 - tn) / outT).coerceIn(0f, 1f))
            }
            "flicker", "flicker2" -> {
                val freqRaw = propFloat(e.params["freq"], tn, 7f)
                val t = if (short == "flicker") tn * dur * freqRaw / 4 else p(e, "freq", env, 7f) / 4
                val seed = p(e, "seed", env, 0f)
                val da: Float; val db: Float; val dc: Float
                if (p(e, "basis", env, 0f) == 0f) {
                    da = FxNoise.simplex(t, 0f, seed)
                    db = FxNoise.simplex(0f, t * 2, seed)
                    dc = FxNoise.simplex(t * 4 + 234.34f, t * 4 + 547.931f, seed)
                } else {
                    val fx = el.x * freqRaw / 500; val fy = el.y * freqRaw / 500
                    da = FxNoise.simplex(fx, fy, seed)
                    db = FxNoise.simplex(fx * 2, fy * 2, seed + 7468.329f)
                    dc = FxNoise.simplex(fx * 4, fy * 4, seed + 3668.789f)
                }
                var mag = p(e, "mag", env, 0.75f)
                var sum = 1f
                sum *= (1 - mag / 2) + (mag / 2 * da / 2); mag /= 2
                sum *= (1 - mag / 2) + (mag / 2 * db); mag /= 2
                sum *= (1 - mag / 2) + (mag / 2 * dc)
                el.alpha *= sum
            }
            "oscillate" -> {
                val a = p(e, "angle", env, 45f) * PI.toFloat() / 180
                val m = wave(p(e, "type", env, 0f), tn * dur * p(e, "freq", env, 2f))
                el.x += sin(a) * p(e, "mag", env, 25f) * m
                el.y += cos(a) * p(e, "mag", env, 25f) * m
            }
            "oscillate2" -> {
                val a = p(e, "angle", env, 45f) * PI.toFloat() / 180
                val ph = p(e, "phase", env, 0f)
                val m = if (p(e, "type", env, 0f) == 0f)
                    sin((p(e, "freq", env, 2f) + ph * 2) * 3.14159f)
                else FxNoise.triangle((p(e, "freq", env, 2f) + ph * 2) / 2 + ph)
                el.x += sin(a) * p(e, "mag", env, 25f) * m
                el.y += cos(a) * p(e, "mag", env, 25f) * m
            }
            "oscillate3" -> {
                val a = (90 - p(e, "angle", env, 45f)) * PI.toFloat() / 180
                val ph = p(e, "phase", env, 0f); val type = p(e, "type", env, 0f)
                fun mm(phase: Float) = if (type == 0f)
                    sin((p(e, "freq", env, 2f) * 2 + phase * 2) * 3.14159f)
                else FxNoise.triangle((p(e, "freq", env, 2f) * 2 + phase * 2) / 2 + phase)
                val mag = p(e, "mag", env, 25f)
                when (p(e, "direction", env, 0f).toInt()) {
                    1 -> el.z += mag * mm(ph)
                    2 -> {
                        el.x += sin(a) * mag * mm(ph); el.y += cos(a) * mag * mm(ph)
                        el.z += mag * mm(ph + if (type == 0f) 0.25f else 0.125f)
                    }
                    else -> { el.x += sin(a) * mag * mm(ph); el.y += cos(a) * mag * mm(ph) }
                }
            }
            "swing" -> {
                val m = wave(p(e, "type", env, 0f), tn * dur * p(e, "freq", env, 2f) + p(e, "phase", env, 0f))
                el.rot += (p(e, "a2", env, 30f) - p(e, "a1", env, -30f)) * ((m + 1) / 2) + p(e, "a1", env, -30f)
            }
            "swing2" -> {
                val m = wave(p(e, "type", env, 0f), p(e, "freq", env, 2f) + p(e, "phase", env, 0f))
                el.rot += (p(e, "a2", env, 30f) - p(e, "a1", env, -30f)) * ((m + 1) / 2) + p(e, "a1", env, -30f)
            }
            "spin" -> el.rot += p(e, "rpm", env, 60f)
            "pulsate" -> {
                val m = wave(p(e, "type", env, 0f), tn * dur * p(e, "freq", env, 2f) + p(e, "phase", env, 0f))
                val ds = (p(e, "maxsize", env, 1.1f) - p(e, "minsize", env, 0.9f)) * ((m + 1) / 2) + p(e, "minsize", env, 0.9f)
                el.sx *= ds; el.sy *= ds
            }
            "pulsate2" -> {
                val m = wave(p(e, "type", env, 0f), p(e, "freq", env, 2f) + p(e, "phase", env, 0f))
                val ds = (p(e, "maxsize", env, 1.1f) - p(e, "minsize", env, 0.9f)) * ((m + 1) / 2) + p(e, "minsize", env, 0.9f)
                el.sx *= ds; el.sy *= ds
            }
            "pulseopacity" -> {
                val m = (wave(p(e, "type", env, 0f), tn * dur * p(e, "freq", env, 2f) + p(e, "phase", env, 0f)) + 1) / 2
                val s = p(e, "strength", env, 1f)
                el.alpha *= (1 - s) + m * s
            }
            "pulseopacity2" -> {
                val m = (wave(p(e, "type", env, 0f), p(e, "freq", env, 2f) + p(e, "phase", env, 0f)) + 1) / 2
                val s = p(e, "strength", env, 1f)
                el.alpha *= (1 - s) + m * s
            }
            "jitter" -> {
                val freq = p(e, "freq", env, 30f).coerceAtLeast(0.001f)
                val gt = dur * tn
                val t = gt - (gt % (1f / freq))
                var a = p(e, "angle", env, 45f) * PI.toFloat() / 180
                val seed = p(e, "seed", env, 0f); val mag = p(e, "mag", env, 25f)
                val m = FxNoise.simplex(t * 637.729f, 0f, seed * 394.417f)
                el.x += sin(a) * mag * m; el.y += cos(a) * mag * m
                val slack = p(e, "slack", env, 0f)
                if (slack > 0) {
                    a += PI.toFloat() / 2
                    val m2 = FxNoise.simplex(t * 951.217f + 149.231f, 0f, seed * 894.417f + 2773.908f)
                    el.x += sin(a) * mag * m2 * slack; el.y += cos(a) * mag * m2 * slack
                }
                val zj = p(e, "zjitter", env, 0f)
                if (zj > 0) el.z += FxNoise.simplex(t * 637.729f + 241.386f, 0f, seed * 394.417f + 1729.361f) * zj
            }
            "shake" -> {
                val absT = if (env.fps > 0) env.frame.toFloat() / env.fps else env.absTimeSec
                val speed = p(e, "speed", env, 1f)
                val evo = p(e, "evolution", env, 0f) + absT * speed - speed
                shakeApply(e, env, el, evo, useLoc = true)
            }
            "shake2" -> shakeApply(e, env, el, p(e, "evolution", env, 0f) + p(e, "freq", env, 2f), useLoc = false)
            "randomdisplace" -> {
                val seed = p(e, "seed", env, 0f); val scatter = p(e, "scatter", env, 0.5f)
                val evo = p(e, "evolution", env, 0f); val mag = p(e, "mag", env, 50f)
                el.x += FxNoise.simplex(el.x * scatter / 50 + seed * 54623.245f, el.y * scatter / 500, evo + seed * 49235.319798f) * mag
                el.y += FxNoise.simplex(el.x * scatter / 50, el.y * scatter / 500 + seed * 8723.5647f, evo + 7468.329f + seed * 19337.940385f) * mag
            }
            "perlindisplace" -> {
                val freq = p(e, "freq", env, 2f); val seed = p(e, "seed", env, 0f); val mag = p(e, "mag", env, 25f)
                if (p(e, "basis", env, 0f) == 0f) {
                    val t = tn * freq * 4
                    el.x += FxNoise.simplex(t, 0f, seed) * mag
                    el.y += FxNoise.simplex(0f, t, seed) * mag
                } else {
                    el.x += FxNoise.simplex(el.x * freq / 500, el.y * freq / 500, seed) * mag
                    el.y += FxNoise.simplex(el.x * freq / 500, el.y * freq / 500, seed + 7468.329f) * mag
                }
            }
            "facemotion" -> el.rot += atan2(env.velY, env.velX) * 180 / PI.toFloat()
            "scaleassist" -> {
                val s = p(e, "scale", env, 1f); val damp = p(e, "damp", env, 1f)
                when (p(e, "axis", env, 3f).toInt()) {
                    0 -> el.sx *= s
                    1 -> el.sy *= s
                    2 -> { el.sx *= s; el.sy *= s * damp }
                    else -> { el.sx *= s; el.sy *= 1 - (s - 1) * damp }
                }
            }
            "counter" -> el.text?.let { txt ->
                val off = p(e, "offset", env, 0f); val sc = p(e, "scale", env, 1f)
                val re = Regex("([-+]?[0-9,]*\\.[0-9,]*)|([-+]?[0-9,]+)")
                el.text = re.replace(txt) { m ->
                    val raw = m.value
                    val v = raw.replace(",", "").toFloatOrNull()
                    if (v == null) raw else {
                        val adj = v * sc + off
                        val dp = if (raw.contains('.')) raw.substringAfter('.').replace(",", "").length else 0
                        val s = String.format(java.util.Locale.US, "%.${dp}f", adj)
                        if (raw.contains(',')) {
                            val parts = s.split('.')
                            val intPart = parts[0].replace(Regex("(?<=\\d)(?=(\\d{3})+$)"), ",")
                            if (parts.size > 1) "$intPart.${parts[1]}" else intPart
                        } else s
                    }
                }
            }
            "textprogress" -> el.text?.let { txt ->
                val cursorChars = arrayOf("", "_", "█", "▌", "▁", "▏", "▕", "▯", "▎")
                var cur = cursorChars.getOrElse(p(e, "cursor", env, 0f).toInt()) { "" }
                if (pb(e, "blink", env, false) && (tn * dur * 2) % 2 > 1) cur = ""
                val a = (txt.length * p(e, "start", env, 0f)).roundToInt().coerceIn(0, txt.length)
                val b = (txt.length * p(e, "end", env, 1f)).roundToInt().coerceIn(a, txt.length)
                el.text = txt.substring(a, b) + cur
            }
            "textrand" -> el.text?.let { txt ->
                val a = (txt.length * p(e, "start", env, 0f)).roundToInt().coerceIn(0, txt.length)
                val b = (txt.length * p(e, "end", env, 1f)).roundToInt().coerceIn(a, txt.length)
                val amount = p(e, "amount", env, 0f); val seed = p(e, "seed", env, 0f)
                val preserve = pb(e, "preserveSpace", env, true)
                val chars = when (p(e, "charset", env, 0f).toInt()) {
                    1 -> "abcdefghijklmnopqrstuvwxyz"
                    2 -> "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
                    3 -> "0123456789"
                    4 -> "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
                    5 -> txt
                    6 -> "*"; 7 -> "•"; 8 -> "_"; 9 -> " "; 10 -> "◊"; 11 -> "-"
                    12 -> "+=-!@#\$%^*()[]{}:;\\/,.<>~`"
                    13 -> "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz+=-!@#\$%^*()[]{}:;\\/,.<>~`"
                    else -> "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                }
                val sb = StringBuilder(txt.substring(0, a))
                for (i in a until b) {
                    val ch = txt[i]
                    val r = (FxNoise.simplex(i * 7.3921f, seed) + 1) / 2
                    if (r >= amount || (preserve && ch == ' ') || chars.isEmpty()) sb.append(ch)
                    else {
                        val idx = ((FxNoise.simplex(i * 13.73f, seed + 99f) + 1) / 2 * chars.length).toInt()
                            .coerceIn(0, chars.length - 1)
                        sb.append(chars[idx])
                    }
                }
                sb.append(txt.substring(b))
                el.text = sb.toString()
            }
            "timecode" -> {
                val fps = env.fps.coerceAtLeast(1)
                val rel = pb(e, "rel", env, false); val frames = pb(e, "frames", env, true)
                val t = if (rel) tn * dur + env.inTimeSec else env.absTimeSec
                val f = if (rel) t * fps else env.frame.toFloat()
                fun pad(v: Int) = if (v < 10) "0$v" else "$v"
                el.text = if (frames) {
                    val h = (f / (3600f * fps)).toInt(); val m = ((f % (3600f * fps)) / (60f * fps)).toInt()
                    val s = ((f % (60f * fps)) / fps).toInt(); val fr = (f % fps).toInt()
                    if (h > 0) "${pad(h)}:${pad(m)}:${pad(s)}:${pad(fr)}" else "${pad(m)}:${pad(s)}:${pad(fr)}"
                } else {
                    val h = (t / 3600).toInt(); val m = ((t % 3600) / 60).toInt()
                    val s = (t % 60).toInt(); val cs = ((t % 1) * 100).toInt()
                    if (h > 0) "${pad(h)}:${pad(m)}:${pad(s)}.${pad(cs)}" else "${pad(m)}:${pad(s)}.${pad(cs)}"
                }
            }
            /* --- host/internal (tanpa shader/script di katalog) --- */
            "textspacing" -> {
                el.letterSpacing += p(e, "letterspacing", env, 0f)
                el.lineSpacing *= p(e, "linespacing", env, 1f).takeIf { it.isFinite() && it > 0 } ?: 1f
            }
            "texttransform" -> {
                val off = pv(e, "offset", env, floatArrayOf(0f, 0f))
                val list = el.textTransform ?: mutableListOf<FloatArray>().also { el.textTransform = it }
                list += floatArrayOf(
                    p(e, "start", env, 0f), p(e, "end", env, 1f), p(e, "phase", env, 0f),
                    p(e, "component", env, 1f), off[0], off[1],
                    p(e, "angle", env, 0f), p(e, "scale", env, 0f),
                    p(e, "stretch", env, 0f), p(e, "alpha", env, 0f)
                )
            }
            "strokecolor" -> el.strokeColor = pv(e, "color", env, floatArrayOf(0.18f, 0.12f, 0.96f, 1f))
            "progress" -> el.drawProgress = floatArrayOf(p(e, "start", env, 0f), p(e, "end", env, 100f))
            "stroketaper" -> el.drawProgress = floatArrayOf(p(e, "start", env, 0f) * 100, p(e, "end", env, 1f) * 100)
            "timequant" -> el.timeQuantSteps = p(e, "stepsPerSecond", env, 5f)
            "parenthelper" -> el.parentHelper = floatArrayOf(
                p(e, "scaleMode", env, 0f), p(e, "rotateMode", env, 0f),
                p(e, "scaleWeight", env, 1f), p(e, "rotateWeight", env, 1f)
            )
            "movealongpath", "movealongpath2", "movealongpath3" -> {
                // Tanpa path layer di model native: gerak sepanjang arah angle
                // sejauh progress * diagonal scene (aproksimasi terlihat, bukan diam).
                val prog = p(e, "progress", env, 0f)
                val ang = p(e, "angle", env, 0f) * PI.toFloat() / 180
                val off = pv(e, "offset", env, floatArrayOf(0f, 0f))
                val dist = prog * hypot(env.sceneW.toFloat(), env.sceneH.toFloat()) * 0.25f
                el.x += cos(ang) * dist + off[0]
                el.y += sin(ang) * dist + off[1]
                if (pb(e, "tangent", env, true)) el.rot += p(e, "angle", env, 0f) * prog
            }
            "growparts" -> {
                val prog = p(e, "progress", env, 0f).coerceIn(0f, 1f)
                val s = 0.2f + 0.8f * prog
                el.sx *= s; el.sy *= s; el.alpha *= prog.coerceAtLeast(0.05f)
            }
            "morphpath" -> {
                val prog = p(e, "progress", env, 0f)
                el.sx *= 1 + sin(prog * PI.toFloat()) * 0.15f
                el.sy *= 1 - sin(prog * PI.toFloat()) * 0.15f
            }
            "shakeparts" -> {
                val mag = p(e, "magnitude", env, 10f); val evo = p(e, "evolution", env, 0f)
                el.x += FxNoise.simplex(evo, 3.7f) * mag
                el.y += FxNoise.simplex(evo + 7468.329f, 9.1f) * mag
                el.rot += FxNoise.simplex(evo + 14192.277f, 5.3f) * mag * 0.1f
            }
            else -> Unit // shader murni: ditangani FxGl; repeat/echo: instances()
        }
    }

    private fun shakeApply(e: FxEffect, env: FxEnv, el: FxElState, evo: Float, useLoc: Boolean) {
        val a = p(e, "angle", env, 45f) * PI.toFloat() / 180
        val s = sin(a); val c = cos(a)
        val seed = p(e, "seed", env, 0f); val mag = p(e, "mag", env, 50f); val slack = p(e, "slack", env, 0.25f)
        var dx: Float; var dy: Float
        if (useLoc) {
            dx = FxNoise.simplex(el.x + seed * 54623.245f, el.y, evo + seed * 49235.319798f) * mag
            dy = FxNoise.simplex(el.x, el.y + seed * 8723.5647f, evo + 7468.329f + seed * 19337.940385f) * mag * slack
        } else {
            dx = FxNoise.simplex(evo, seed * 49235.319798f) * mag
            dy = FxNoise.simplex(evo + 7468.329f, seed * 19337.940385f) * mag * slack
            el.z += FxNoise.simplex(evo + 14192.277f, seed * 71401.168533f) * p(e, "zshake", env, 0f)
        }
        el.x += dx * c - dy * s
        el.y += dx * s + dy * c
    }

    /* --- repeat / echo --- */
    data class Instance(val dx: Float, val dy: Float, val rot: Float, val scale: Float, val alpha: Float, val dtMs: Long)

    fun isRepeat(e: FxEffect): Boolean {
        val s = e.resolvedId?.substringAfterLast('.') ?: return false
        return s in setOf("repeat", "grid", "line", "radial", "scatter", "path", "echokf")
    }

    /** Salinan layer untuk efek repeat/echo (cap total agar HP tidak meledak). */
    fun instances(e: FxEffect, env: FxEnv, cap: Int = 64): List<Instance> {
        val short = e.resolvedId?.substringAfterLast('.') ?: return listOf(Instance(0f, 0f, 0f, 1f, 1f, 0))
        val tn = env.tn
        val count = p(e, "count", env, 10f).roundToInt().coerceIn(1, cap)
        val alpha = p(e, "alpha", env, 1f)
        val out = ArrayList<Instance>(count)
        when (short) {
            "echokf" -> {
                val sec = p(e, "seconds", env, 0.5f)
                for (i in 0 until count) {
                    val f = if (count <= 1) 0f else i.toFloat() / (count - 1)
                    out += Instance(0f, 0f, 0f, 1f, alpha * (1 - f * 0.7f), -(sec * 1000 * f).toLong())
                }
            }
            "grid" -> {
                val pos = pv(e, "position", env, floatArrayOf(500f, 500f))
                val cols = ceil(sqrt(count.toFloat())).toInt().coerceAtLeast(1)
                for (i in 0 until count) {
                    val cx = i % cols; val cy = i / cols
                    out += Instance(
                        (cx - (cols - 1) / 2f) * pos[0] / cols.coerceAtLeast(1) * 2,
                        (cy - (cols - 1) / 2f) * pos[1] / cols.coerceAtLeast(1) * 2,
                        p(e, "angle", env, 0f) * i, p(e, "scale", env, 1f), alpha, 0
                    )
                }
            }
            "line" -> {
                val pos = pv(e, "position", env, floatArrayOf(500f, 0f))
                for (i in 0 until count) {
                    val f = if (count <= 1) 0f else i.toFloat() / (count - 1) - 0.5f
                    out += Instance(pos[0] * f * 2, pos[1] * f * 2, p(e, "angle", env, 0f) * i, p(e, "scale", env, 1f), alpha, 0)
                }
            }
            "radial" -> {
                val radius = p(e, "radius", env, 300f)
                val start = p(e, "startAngle", env, 0f); val sweep = p(e, "sweep", env, 360f)
                for (i in 0 until count) {
                    val ang = (start + sweep * i / count) * PI.toFloat() / 180
                    out += Instance(cos(ang) * radius, sin(ang) * radius, p(e, "orientation", env, 0f) + start + sweep * i / count, p(e, "baseScale", env, 1f), alpha, 0)
                }
            }
            "scatter" -> {
                val radius = p(e, "radius", env, 300f); val seed = p(e, "scatterSeed", env, 0f)
                val evo = p(e, "evolution", env, 0f)
                for (i in 0 until count) {
                    out += Instance(
                        FxNoise.simplex(i * 7.13f + seed, evo) * radius,
                        FxNoise.simplex(i * 3.71f + seed + 40f, evo + 9f) * radius,
                        FxNoise.simplex(i * 1.37f, seed) * 30, p(e, "scale", env, 1f), alpha, 0
                    )
                }
            }
            "path" -> {
                val radius = min(env.sceneW, env.sceneH) * 0.3f
                for (i in 0 until count) {
                    val f = if (count <= 1) 0f else i.toFloat() / (count - 1)
                    val ang = f * 2 * PI.toFloat()
                    out += Instance(cos(ang) * radius, sin(ang) * radius, p(e, "angle", env, 0f), p(e, "scale", env, 1f), alpha, 0)
                }
            }
            else -> { // repeat
                val off = pv(e, "offset", env, floatArrayOf(0f, 0f))
                val timeOff = p(e, "time", env, 0f)
                for (i in 0 until count) {
                    out += Instance(
                        off[0] * i, off[1] * i, p(e, "angle", env, 0f) * i,
                        p(e, "scale", env, 1f).pow(i), alpha.pow(i.coerceAtLeast(1)),
                        -(timeOff * 1000 * i).toLong()
                    )
                }
            }
        }
        return out.ifEmpty { listOf(Instance(0f, 0f, 0f, 1f, 1f, 0)) }
    }
}

/**
 * Probe frame CPU deterministik untuk gate CI (tanpa GPU/emulator):
 * memperkirakan cakupan piksel non-blank dari layer terlihat pada waktu ms.
 * Bukan pengganti readback GL di HP; menangkap regresi canvas hitam
 * (parser kosong, semua layer hidden/di luar waktu, opacity 0, media
 * hilang tanpa placeholder).
 */
object FxFrameProbe {
    data class Stats(val coverage: Float, val visibleLayers: Int, val placeholderLayers: Int, val bgLuma: Float) {
        val nonBlank: Boolean get() = coverage > 0.001f || bgLuma > 0.02f
    }

    fun probe(scene: Scene, ms: Long, mediaAvailable: (Layer) -> Boolean = { false }): Stats {
        val bg = scene.bg
        val bgA = ((bg ushr 24) and 255) / 255f
        val bgLuma = bgA * (0.299f * ((bg shr 16) and 255) + 0.587f * ((bg shr 8) and 255) + 0.114f * (bg and 255)) / 255f
        var cov = 0f; var vis = 0; var ph = 0
        fun walk(layers: List<Layer>, parentAlpha: Float) {
            for (l in layers) {
                if (l.hidden || l.tag == "audio" || l.tag == "camera") continue
                if (ms < l.startMs || ms > min(l.endMs, scene.totalMs)) continue
                val dur = (l.endMs - l.startMs).coerceAtLeast(1)
                val tn = ((ms - l.startMs).toFloat() / dur).coerceIn(0f, 1f)
                val size = propVec(l.props["size"], tn, floatArrayOf(scene.w / 2f, scene.h / 2f))
                val loc = propVec(l.props["location"], tn, floatArrayOf(scene.w / 2f, scene.h / 2f, 0f))
                val el = FxElState(loc[0], loc[1], loc.getOrElse(2) { 0f }, 1f, 1f, 0f,
                    propFloat(l.props["opacity"], tn, 1f) * parentAlpha, l.content.ifBlank { null })
                val scl = propVec(l.props["scale"], tn, floatArrayOf(1f, 1f))
                el.sx = scl[0]; el.sy = scl[1]
                FxScript.applyAll(l.fxEffects, FxEnv(tn, dur / 1000f, ms / 1000f, (ms * scene.fps / 1000).toInt(), scene.fps, sceneW = scene.w, sceneH = scene.h), el)
                if (el.alpha <= 0.002f) continue
                if (l.tag == "nullobj") { walk(l.children, el.alpha); continue }
                vis++
                val isMedia = l.fillType == "media" || l.tag == "image" || l.tag == "video"
                if (isMedia && !mediaAvailable(l)) ph++ // placeholder tetap menggambar
                val w = abs(size[0] * 2 * el.sx); val h = abs(size[1] * 2 * el.sy)
                val area = (w * h) / (scene.w.toFloat() * scene.h).coerceAtLeast(1f)
                cov += area.coerceIn(0f, 1f) * el.alpha
                if (l.children.isNotEmpty()) walk(l.children, el.alpha)
            }
        }
        walk(scene.layers, 1f)
        return Stats(cov.coerceIn(0f, 1f), vis, ph, bgLuma)
    }

    /** Flicker kasar: cakupan tidak boleh jatuh ke blank di tengah rentang aktif. */
    fun flickerOk(scene: Scene, samples: Int = 24): Boolean {
        if (scene.totalMs <= 0) return false
        var sawNonBlank = false
        for (i in 0 until samples) {
            val ms = scene.totalMs * i / samples.coerceAtLeast(1)
            val s = probe(scene, ms)
            if (s.nonBlank) sawNonBlank = true
            else if (sawNonBlank && i < samples - 2) return false
        }
        return sawNonBlank
    }
}
