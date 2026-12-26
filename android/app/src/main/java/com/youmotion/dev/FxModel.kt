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
    val aliasCount: Int get() = alias.size
    fun aliasTargetsRegistered(): Boolean = alias.values.all { isRegistered(it) }

    // Rename parameter alias mod -> nama parameter katalog (web FX_RENAME).
    private val rename = mapOf(
        "com.alightcreative.effects.deepglow2" to mapOf(
            "oalpha" to "outsideAlpha", "alpb" to "blend", "colblend" to "color",
            "strengthhh" to "brightness", "calpha" to "alpha", "feather" to "contrast"),
        "com.alightcreative.effects.deepglow_enc" to mapOf(
            "oalpha" to "outsideAlpha", "alpb" to "blend", "colblend" to "color",
            "strengthhh" to "brightness", "calpha" to "alpha", "feather" to "contrast"),
        "com.alightcreative.effects.deepglow" to mapOf(
            "oalpha" to "outsideAlpha", "alpb" to "blend", "calpha" to "alpha", "power" to "brightness"),
        "com.alightcreative.effects.dropshadow" to mapOf(
            "colorshadow" to "color", "strength" to "size", "alphac" to "solidity"),
        "com.alightcreative.effects.sharpenv3" to mapOf("sharpness" to "strength"),
        "com.goldmotion.effects.v51.fastfilmglow" to mapOf("glowColor" to "color", "mixAmount" to "blend"),
        "com.alightcreative.effects.halftone_lightdots" to mapOf("color0" to "color1", "color1" to "color2")
    )

    /**
     * Petakan parameter XML alias/mod ke parameter katalog: rename dulu,
     * lalu transform hitungan (web fxTransform). Tanpa ini parameter alias
     * hilang senyap dan efek jalan dengan default katalog (sering identitas).
     * Skala transform belum fixture AM asli = aproksimasi (warning di parser).
     */
    fun mapParams(id: String, params: Map<String, Prop>): Map<String, Prop> {
        val rn = rename[id]
        var out: Map<String, Prop> = if (rn == null) params
            else params.entries.associate { (k, v) -> (rn[k] ?: k) to v }
        val tr = fxTransform(id, params) ?: return out
        val merged = LinkedHashMap(out)
        for ((k, v) in tr) merged[k] = v
        return merged
    }

    private fun fxNum(params: Map<String, Prop>, n: String, d: Float): Float {
        val q = params[n] ?: return d
        val v = q.value?.toFloatOrNull() ?: q.kf.firstOrNull()?.v?.toFloatOrNull() ?: return d
        return if (v.isFinite()) v else d
    }

    private fun kfMap(params: Map<String, Prop>, n: String, d: Float, fn: (Float) -> Float): Prop {
        val q = params[n]
        return Prop(fn(fxNum(params, n, d)).toString(),
            q?.kf?.map { Kf(it.t, fn(it.v.toFloatOrNull() ?: 0f).toString(), it.e) } ?: emptyList())
    }

    private fun tintProp(params: Map<String, Prop>): Prop {
        val t = params["tint"]
        val arr = fxParseValue(t?.value) as? FloatArray
        return if (arr != null && arr.getOrElse(3) { 0f } > 0f) Prop(t!!.value)
            else Prop("#FFFFFFFF")
    }

    private fun fxTransform(id: String, p: Map<String, Prop>): Map<String, Prop>? {
        fun f(v: Float) = Prop(v.toString())
        return when (id) {
            "com.alightcreative.effects.hsl" -> {
                val ys = listOf("rey", "ory", "yey", "gry", "cyy", "bly", "puy", "may")
                    .map { fxNum(p, it, 0f) }
                mapOf("saturation" to f((ys.sum() / ys.size / 100f).coerceIn(-1f, 2f)), "vib" to f(1f))
            }
            "com.alightcreative.effects.newcolortemp" -> mapOf(
                "temperature" to kfMap(p, "intensity", 0f) { (6.5f + it).coerceIn(1f, 12f) },
                "strength" to f((fxNum(p, "alpha", 1f) * fxNum(p, "bright", 1f)).coerceIn(0f, 1f)))
            "com.alightcreative.effects.hdr" -> {
                val k = (fxNum(p, "strength", 0f) * fxNum(p, "alpha", 1f)).coerceIn(-1f, 1f)
                mapOf("highlights" to f((1f + k).coerceIn(0f, 2f)), "shadows" to f((1f - k).coerceIn(0f, 2f)))
            }
            "com.alightcreative.effects.fastadjusting" -> mapOf(
                "exposure" to f((fxNum(p, "exposure", 0f) + fxNum(p, "brightness", 0f)).coerceIn(-2f, 2f)),
                "gamma" to f(fxNum(p, "gamma", 1f)), "offset" to f(fxNum(p, "offset", 0f)))
            "com.alightcreative.effects.noisefade" -> mapOf(
                "amount" to kfMap(p, "PROGRESS", 0f) { it.coerceIn(0f, 1f) })
            "com.alightcreative.effects.transform2" -> mapOf(
                "scale" to kfMap(p, "posz", 1f) { it },
                "offset" to Prop("${fxNum(p, "posx", 0f)},${fxNum(p, "posy", 0f)}"))
            "com.alightcreative.internal.smoothbevelnew" -> {
                fun pair(n: String, d0: Float, d1: Float, idx: Int): Prop {
                    val q = p[n]
                    val arr = fxParseValue(q?.value) as? FloatArray
                    val base = arr?.getOrElse(idx) { if (idx == 0) d0 else d1 } ?: if (idx == 0) d0 else d1
                    return Prop(base.toString(), q?.kf?.map { k ->
                        val ka = fxParseValue(k.v) as? FloatArray
                        Kf(k.t, (ka?.getOrElse(idx) { base } ?: k.v.toFloatOrNull() ?: base).toString(), k.e)
                    } ?: emptyList())
                }
                mapOf(
                    "intensity_d" to pair("intensity", 0.5f, 1f, 0),
                    "intensity_s" to pair("intensity", 0.5f, 1f, 1),
                    "elevation_d" to pair("elevation", 0f, 2.2f, 0),
                    "elevation_s" to pair("elevation", 0f, 2.2f, 1))
            }
            "com.alightcreative.effects.dropshadow.custom" -> {
                val dir = fxNum(p, "direction", 135f) * PI.toFloat() / 180f
                val dist = fxNum(p, "distance", 5f)
                mapOf(
                    "color" to (p["shadowColor"] ?: Prop("#FF000000")),
                    "alpha" to f(fxNum(p, "shadowAlpha", 0.5f).coerceIn(0f, 1f)),
                    "sigma" to f(max(0f, fxNum(p, "softness", 8f))),
                    "sdx" to f(dist * sin(dir)), "sdy" to f(-dist * cos(dir)))
            }
            "com.alightcreative.effects.colorgrade" -> mapOf(
                "exposure" to kfMap(p, "EXPOSURE", 1f) {
                    (ln(max(0.01f, it)) / ln(2f)).coerceIn(-2f, 2f)
                })
            "com.alightcreative.effects.dream_bloom" -> mapOf("color" to tintProp(p))
            "com.alightcreative.effects.chromabbr" -> mapOf(
                "strength" to kfMap(p, "amp", 0f) { it.coerceIn(-8f, 8f) }, "angle" to f(0f))
            "com.alightcreative.effects.lensd" -> mapOf(
                "strength" to kfMap(p, "amp", 0f) { it.coerceIn(-1f, 1f) }, "radius" to f(1.5f))
            "com.alightcreative.effects.hexagonblur" -> mapOf(
                "strength" to kfMap(p, "STRENGTH", 0f) { (it / 200f).coerceIn(0f, 2f) })
            "com.rilu.effects.deepglowpro" -> mapOf(
                "strength" to f((fxNum(p, "radius", 50f) / 200f).coerceIn(0f, 2f)),
                "halo" to f(fxNum(p, "spread", 0f).coerceIn(0f, 5f)),
                "intensity" to f(fxNum(p, "exposure", 1f).coerceIn(0f, 5f)),
                "alpha" to f(fxNum(p, "alphaa", 1f).coerceIn(0f, 1f)),
                "color" to tintProp(p))
            "com.alightcreative.effects.textureflux" -> mapOf(
                "intensity" to f((fxNum(p, "AMOUNT", 40f) / 40f).coerceIn(0.1f, 1.5f)),
                "evolution" to f((fxNum(p, "PROGRESS", 0f) * fxNum(p, "SPEED", 1f)).coerceIn(-50f, 50f)))
            "com.alightcreative.effects.newoffsetglitch" -> {
                val ga = fxNum(p, "glitchAmplitude", 0.2f) / 0.2f
                mapOf(
                    "intensity" to kfMap(p, "AMOUNT", 0f) { (it / 1000f * ga).coerceIn(0f, 0.25f) },
                    "evolution" to kfMap(p, "PROGRESS", 0f) {
                        (it * fxNum(p, "SPEED", 1f)).coerceIn(-50f, 50f)
                    },
                    "direction" to f(0f),
                    "octaves" to f(fxNum(p, "glitchNarrowness", 6f).roundToInt().coerceIn(1, 9).toFloat()))
            }
            "com.alightcreative.effects.hardglitch" -> {
                val amp = fxNum(p, "glitchAmplitude", 1f)
                mapOf(
                    "intensity" to kfMap(p, "progress", 0f) { (it * amp * 0.015f).coerceIn(0f, 0.25f) },
                    "evolution" to kfMap(p, "progress", 0f) { (it * 10f).coerceIn(-50f, 50f) },
                    "direction" to f(0f),
                    "scale" to f(fxNum(p, "glitchBlockiness", 1f).coerceIn(0.05f, 50f)),
                    "octaves" to f(fxNum(p, "glitchNarrowness", 6f).roundToInt().coerceIn(1, 9).toFloat()))
            }
            "com.alightcreative.effects.softblooom" -> mapOf(
                "color" to Prop("#FFFFFFFF"), "blend" to f(0f))
            "com.alightcreative.effects.rgbsep3" -> {
                val bs = fxNum(p, "blendStrength", 1f)
                mapOf("strength" to kfMap(p, "strength", 0f) { (it * bs).coerceIn(-8f, 8f) })
            }
            "com.alightcreative.effects.halftone_lightdots" -> mapOf(
                "amount" to kfMap(p, "dotsFrequency", 100f) { it.coerceIn(0f, 500f) },
                "angle" to kfMap(p, "dotsAngle", 45f) { it })
            "com.alightcreative.effects.lensblurobs" -> mapOf(
                "strength" to kfMap(p, "progressa", 0f) { it.coerceIn(0f, 1f) }, "radius" to f(0f))
            "com.alightcreative.effects.deepglow" -> {
                val aa = fxNum(p, "alphaa", 1f)
                mapOf("alpha" to kfMap(p, "calpha", 1f) { (it * aa).coerceIn(0f, 1f) })
            }
            "com.alightcreative.effects.opticcompesation" -> mapOf(
                "strength" to kfMap(p, "distortion", 0f) { (it / 1.5f).coerceIn(-1f, 1f) },
                "radius" to f(1.5f))
            "com.alightcreative.effects.shake2" ->
                if (p.containsKey("speed")) mapOf(
                    "freq" to kfMap(p, "speed", 1f) { it.coerceIn(0f, 2000f) })
                else null
            else -> null
        }
    }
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
            "movealongpath", "movealongpath2", "movealongpath3" -> Unit
            // Posisi absolut di outline sumber path: Player.applyScripts yang
            // menimpa x/y/rot (butuh scene/induk/layer bawah). Di sini diam
            // agar probe CPU tidak mengarang gerak diagonal.
            "growparts" -> {
                // Fallback layer utuh (tanpa parts): web applyNatMove.
                val prog = p(e, "progress", env, 0f).coerceIn(0f, 1f)
                val s = prog * prog * (3 - 2 * prog)
                el.sx *= max(0.0001f, s); el.sy *= max(0.0001f, s)
                if (prog <= 0f) el.alpha = 0f
            }
            "morphpath" -> {
                val prog = p(e, "progress", env, 0f).coerceIn(0f, 1f)
                el.sx *= 1 - prog * 0.5f; el.sy *= 1 + prog * 0.5f
            }
            "shakeparts" -> {
                val mag = p(e, "magnitude", env, 0f); val evo = p(e, "evolution", env, 0f)
                val step = floor(evo * 10 + env.absTimeSec * 1000f / 50f)
                el.x += (FxParts.rnd(7f, step) - 0.5f) * 2 * mag
                el.y += (FxParts.rnd(13f, step) - 0.5f) * 2 * mag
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

    /** Salinan layer untuk efek repeat/echo (cap total agar HP tidak meledak).
     *  Semantik web repInstances: grid count = per sisi (N x N), line
     *  position = ujung rentang, echo seconds = jarak echo terjauh dan
     *  alpha = alpha echo terakhir, repeat time dalam ms. Range selector
     *  (start/end/phase/shape/ease/overlap/invert/randomOrder) via amtOf.
     *  pathPts = outline sumber path dalam ruang offset instance (Player). */
    fun instances(
        e: FxEffect, env: FxEnv, cap: Int = 64,
        pathPts: List<FxPt>? = null, pathAngleOffset: Float = 0f
    ): List<Instance> {
        val short = e.resolvedId?.substringAfterLast('.') ?: return listOf(Instance(0f, 0f, 0f, 1f, 1f, 0))
        val n0 = p(e, "count", env, 10f).roundToInt().coerceAtLeast(0)
        val alpha = p(e, "alpha", env, 1f)
        val out = ArrayList<Instance>()
        if (short == "echokf") {
            val sec = p(e, "seconds", env, 0.5f)
            val al = max(0f, alpha)
            val ne = min(20, min(cap, n0))
            out += Instance(0f, 0f, 0f, 1f, 1f, 0)
            for (k in 1..ne) {
                val f = k.toFloat() / max(1, n0)
                out += Instance(0f, 0f, 0f, 1f, al.pow(f), -(sec * 1000f * f).toLong())
            }
            return out
        }
        val off = pv(e, "offset", env, floatArrayOf(0f, 0f))
        val ang = p(e, "angle", env, 0f)
        val sc = p(e, "scale", env, 1f)
        val isRep = short != "repeat"
        fun amtOf(t: Float, i: Int?): Float {
            if (!isRep) return t
            var ord = if (pb(e, "randomOrder", env, false))
                FxParts.rndRank(p(e, "seed", env, 0f), i ?: 0, max(1, n0))
            else if (i != null) (i + 0.5f) / max(1, n0) else t
            if (pb(e, "invert", env, false)) ord = 1 - ord
            return FxParts.rangeAmt(
                ord, p(e, "start", env, 0f), p(e, "end", env, 1f), p(e, "phase", env, 0f),
                p(e, "shape", env, 0f).roundToInt(), p(e, "easeIn", env, 0f),
                p(e, "easeOut", env, 0f), p(e, "overlap", env, 0f), n0)
        }
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        val n = when (short) {
            "grid" -> {
                val side = min(14, min(n0, floor(sqrt(cap * 4f)).toInt().coerceAtLeast(1)))
                min(cap, side * side)
            }
            else -> min(cap, n0)
        }
        for (i in 0 until n) {
            val t = if (n0 > 1) i.toFloat() / (n0 - 1) else 0f
            when (short) {
                "repeat" -> out += Instance(
                    off[0] * i, off[1] * i, ang * i, sc.pow(i), alpha.pow(i),
                    (i * p(e, "time", env, 0f)).toLong())
                "line" -> {
                    val pos = pv(e, "position", env, floatArrayOf(500f, 0f))
                    val am = amtOf(t, i)
                    out += Instance(pos[0] * t + off[0], pos[1] * t + off[1],
                        ang * am, mix(1f, sc, am), mix(1f, alpha, am), 0)
                }
                "grid" -> {
                    val side = min(14, n0)
                    if (i >= side * side) break
                    val r = i / side; val c = i % side
                    val pos = pv(e, "position", env, floatArrayOf(500f, 500f))
                    val stagger = p(e, "stagger", env, 0f)
                    val tot = side * side
                    val tt = if (tot > 1) i.toFloat() / (tot - 1) else 0f
                    val am = amtOf(tt, i)
                    out += Instance(
                        (if (side > 1) pos[0] * c / (side - 1) else 0f) + off[0] + stagger * (r % 2),
                        (if (side > 1) pos[1] * r / (side - 1) else 0f) + off[1],
                        ang * am, mix(1f, sc, am), mix(1f, alpha, am), 0)
                }
                "radial" -> {
                    val sweep = p(e, "sweep", env, 360f)
                    val a0 = p(e, "startAngle", env, 0f) +
                        sweep * i / if (sweep >= 360f) max(1, n0) else max(1, n0 - 1)
                    val rr = a0 * PI.toFloat() / 180f
                    val radius = p(e, "radius", env, 300f)
                    val am = amtOf(t, i)
                    out += Instance(cos(rr) * radius + off[0], sin(rr) * radius + off[1],
                        p(e, "orientation", env, 0f) + ang * am,
                        p(e, "baseScale", env, 1f) * mix(1f, sc, am), mix(1f, alpha, am), 0)
                }
                "scatter" -> {
                    val sd = p(e, "scatterSeed", env, 0f)
                    val radius = p(e, "radius", env, 300f)
                    val evo = p(e, "evolution", env, 0f) * env.tn
                    val a1 = FxParts.rnd(sd + 1, i.toFloat()) * 2 * PI.toFloat() + evo * 0.01f
                    val r1 = sqrt(FxParts.rnd(sd + 2, i.toFloat())) * radius
                    val am = amtOf(t, i)
                    out += Instance(cos(a1) * r1 + off[0], sin(a1) * r1 + off[1],
                        ang * am, mix(1f, sc, am), mix(1f, alpha, am), 0)
                }
                "path" -> {
                    val pts = pathPts ?: emptyList()
                    val sp = p(e, "startPos", env, 0f)
                    val ep = p(e, "endPos", env, 1f)
                    val pt = FxPath.polyAt(pts, sp + (ep - sp) * t + p(e, "pathPhase", env, 0f))
                    val am = amtOf(t, i)
                    out += Instance(pt.x + off[0], pt.y + off[1],
                        (if (pb(e, "tangent", env, false)) pt.a + pathAngleOffset else 0f) + ang * am,
                        mix(1f, sc, am), mix(1f, alpha, am), 0)
                }
                else -> out += Instance(off[0] * i, off[1] * i, ang * i, sc.pow(i), alpha.pow(i), 0)
            }
        }
        return out.ifEmpty { listOf(Instance(0f, 0f, 0f, 1f, 1f, 0)) }
    }
}

/* ---------- parts & path (move-along-path / grow-shake-morph-parts) ---------- */

data class FxPt(val x: Float, val y: Float, val a: Float = 0f)

data class FxPartFx(
    val kind: String, val progress: Float, val depth: Int,
    val magnitude: Float, val evolution: Float, val ms: Long
)

data class FxPartState(
    val dx: Float, val dy: Float, val sc: Float, val alpha: Float, val morph: Float
)

/**
 * Semantik parts web (partsState/partsListOf): "parts" = huruf teks,
 * kontur path drawing, anak embedScene. Rumus aproksimasi keluarga sama
 * dengan native AM (script external, tidak terbaca dari XML): grow =
 * part membesar berurutan mengikuti progress, shake = geser acak per
 * evolution/waktu (step 50ms), morph = menuju elips bbox. Bukan identik AM.
 */
object FxParts {
    fun rnd(s: Float, i: Float): Float {
        val h = sin(s * 127.1f + i * 311.7f + 19.19f) * 43758.5453f
        return h - floor(h)
    }

    fun rndRank(seed: Float, i: Int, n: Int): Float {
        if (n <= 1) return 0.5f
        var rank = 0
        val v = rnd(seed + 17f, i.toFloat())
        for (j in 0 until n) if (j != i && rnd(seed + 17f, j.toFloat()) < v) rank++
        return (rank + 0.5f) / n
    }

    /** Range selector repeat/text-transform (web rangeAmt). shape: 0 ramp 1 square 2 smooth 3 triangle. */
    fun rangeAmt(
        ord: Float, start: Float, end: Float, phase: Float, shape: Int,
        easeIn: Float, easeOut: Float, overlap: Float, count: Int
    ): Float {
        var lo = start - phase; var hi = end - phase
        if (hi < lo) { val q = lo; lo = hi; hi = q }
        val span = max(1e-4f, hi - lo)
        val ov = overlap.coerceIn(0f, 10f)
        val tw = min(span, if (ov > 0) ov / max(1, count) else 0f)
        fun cl(v: Float) = v.coerceIn(0f, 1f)
        fun pw(v: Float, e: Float): Float {
            val u = cl(v)
            return if (e == 0f) u else u.pow(max(0.05f, 1f + e))
        }
        if (shape == 1) {
            val ein = if (tw > 0) pw((ord - lo) / tw + 0.5f, easeIn) else if (ord >= lo) 1f else 0f
            val eout = if (tw > 0) pw((hi - ord) / tw + 0.5f, -easeOut) else if (ord <= hi) 1f else 0f
            return min(ein, eout)
        }
        val u = cl((ord - lo) / span)
        if (shape == 3) return pw(1f - abs(2 * u - 1), easeIn - easeOut)
        val k = max(0.25f, 1f + (easeIn - easeOut) * 0.5f)
        val v = u.pow(k)
        return if (shape == 2) v * v * (3 - 2 * v) else v
    }

    fun isParts(e: FxEffect): Boolean =
        e.resolvedId?.substringAfterLast('.') in setOf("growparts", "morphpath", "shakeparts")

    fun isMove(e: FxEffect): Boolean =
        e.resolvedId?.substringAfterLast('.') in setOf("movealongpath", "movealongpath2", "movealongpath3")

    fun listOf(effects: List<FxEffect>, env: FxEnv, ms: Long): List<FxPartFx> =
        effects.filter { !it.hidden && isParts(it) }.map { e ->
            val kind = when (e.resolvedId!!.substringAfterLast('.')) {
                "growparts" -> "grow-parts"; "morphpath" -> "morph-path"; else -> "shake-parts"
            }
            FxPartFx(
                kind,
                FxScript.param(e, "progress", env, 0f),
                max(1, FxScript.param(e, "depth", env, 1f).roundToInt()),
                FxScript.param(e, "magnitude", env, 0f),
                FxScript.param(e, "evolution", env, 0f),
                (ms / 50) * 50
            )
        }

    fun state(list: List<FxPartFx>, i: Int, n: Int): FxPartState {
        var dx = 0f; var dy = 0f; var sc = 1f; var alpha = 1f; var morph = 0f
        for (q in list) {
            when (q.kind) {
                "grow-parts" -> {
                    val p = q.progress.coerceIn(0f, 1f)
                    val amt = (p * max(1, n) - i).coerceIn(0f, 1f)
                    val e = amt * amt * (3 - 2 * amt)
                    sc *= max(0.0001f, e)
                    if (amt <= 0f) alpha = 0f
                }
                "shake-parts" -> {
                    val step = floor(q.evolution * 10 + q.ms / 50f)
                    dx += (rnd(7f + i * 31, step + i * 101) - 0.5f) * 2 * q.magnitude
                    dy += (rnd(13f + i * 37, step + i * 103) - 0.5f) * 2 * q.magnitude
                }
                "morph-path" -> morph = max(morph, q.progress.coerceIn(0f, 1f))
            }
        }
        return FxPartState(dx, dy, sc, alpha, morph)
    }
}

/** Outline layer + flatten path SVG (web outlineRaw/flat/polyAt). */
object FxPath {
    fun flatten(d: String): List<FxPt> {
        val pts = ArrayList<FxPt>()
        var cx = 0f; var cy = 0f; var sx = 0f; var sy = 0f
        var pcx: Float? = null; var pcy: Float? = null
        var pqx: Float? = null; var pqy: Float? = null
        val re = Regex("([MLCQHVZSTAsmlcqhvzsta])([^MLCQHVZSTAsmlcqhvzsta]*)")
        fun bz(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            for (i in 1..16) {
                val t = i / 16f; val u = 1 - t
                pts += FxPt(
                    u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3,
                    u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3)
            }
        }
        for (m in re.findAll(d)) {
            val c = m.groupValues[1][0]
            val rel = c.isLowerCase() && c != 'z'
            val a = Regex("-?\\d*\\.?\\d+(?:e-?\\d+)?")
                .findAll(m.groupValues[2]).map { it.value.toFloatOrNull() ?: 0f }.toList()
            fun x(v: Float) = if (rel) cx + v else v
            fun y(v: Float) = if (rel) cy + v else v
            when (c.uppercaseChar()) {
                'M' -> {
                    var i = 0
                    while (i + 1 < a.size) {
                        cx = x(a[i]); cy = y(a[i + 1])
                        if (i == 0) { sx = cx; sy = cy }
                        pts += FxPt(cx, cy); i += 2
                    }
                }
                'L' -> {
                    var i = 0
                    while (i + 1 < a.size) { cx = x(a[i]); cy = y(a[i + 1]); pts += FxPt(cx, cy); i += 2 }
                }
                'H' -> for (v in a) { cx = if (rel) cx + v else v; pts += FxPt(cx, cy) }
                'V' -> for (v in a) { cy = if (rel) cy + v else v; pts += FxPt(cx, cy) }
                'C', 'S' -> {
                    val cubic = c.uppercaseChar() == 'C'
                    var i = 0
                    while (i + (if (cubic) 5 else 3) < a.size) {
                        val o = if (cubic) 0 else -2
                        val x1 = if (cubic) x(a[i]) else if (pcx == null) cx else 2 * cx - pcx!!
                        val y1 = if (cubic) y(a[i + 1]) else if (pcy == null) cy else 2 * cy - pcy!!
                        val x2 = x(a[i + o + 2]); val y2 = y(a[i + o + 3])
                        val x3 = x(a[i + o + 4]); val y3 = y(a[i + o + 5])
                        bz(cx, cy, x1, y1, x2, y2, x3, y3)
                        pcx = x2; pcy = y2; cx = x3; cy = y3
                        i += if (cubic) 6 else 4
                    }
                }
                'Q', 'T' -> {
                    val quad = c.uppercaseChar() == 'Q'
                    var i = 0
                    while (i + (if (quad) 3 else 1) < a.size) {
                        val o = if (quad) 0 else -2
                        val qx = if (quad) x(a[i]) else if (pqx == null) cx else 2 * cx - pqx!!
                        val qy = if (quad) y(a[i + 1]) else if (pqy == null) cy else 2 * cy - pqy!!
                        val x3 = x(a[i + o + 2]); val y3 = y(a[i + o + 3])
                        bz(cx, cy, cx + 2f / 3 * (qx - cx), cy + 2f / 3 * (qy - cy),
                            x3 + 2f / 3 * (qx - x3), y3 + 2f / 3 * (qy - y3), x3, y3)
                        pqx = qx; pqy = qy; cx = x3; cy = y3
                        i += if (quad) 4 else 2
                    }
                }
                'A' -> {
                    var i = 0
                    while (i + 6 < a.size) {
                        var rx = abs(a[i]).takeIf { it > 0 } ?: 1f
                        var ry = abs(a[i + 1]).takeIf { it > 0 } ?: 1f
                        val rot = a[i + 2] * PI.toFloat() / 180f
                        val laf = a[i + 3] != 0f; val sf = a[i + 4] != 0f
                        val x3 = x(a[i + 5]); val y3 = y(a[i + 6])
                        val cr = cos(rot); val sr = sin(rot)
                        val dx = (cx - x3) / 2; val dy = (cy - y3) / 2
                        val x1p = cr * dx + sr * dy; val y1p = -sr * dx + cr * dy
                        val lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
                        if (lam > 1) { rx *= sqrt(lam); ry *= sqrt(lam) }
                        val num = max(0f, rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p)
                        val den = (rx * rx * y1p * y1p + ry * ry * x1p * x1p).takeIf { it != 0f } ?: 1f
                        val co = (if (laf != sf) 1f else -1f) * sqrt(num / den)
                        val cxp = co * rx * y1p / ry; val cyp = -co * ry * x1p / rx
                        val ccx = cr * cxp - sr * cyp + (cx + x3) / 2
                        val ccy = sr * cxp + cr * cyp + (cy + y3) / 2
                        fun ang(ux: Float, uy: Float, vx: Float, vy: Float): Float {
                            val den = (hypot(ux, uy) * hypot(vx, vy)).takeIf { it > 0 } ?: 1f
                            var t = acos(((ux * vx + uy * vy) / den).coerceIn(-1f, 1f))
                            if (ux * vy - uy * vx < 0) t = -t
                            return t
                        }
                        val t0 = ang(1f, 0f, (x1p - cxp) / rx, (y1p - cyp) / ry)
                        var dt = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
                        if (!sf && dt > 0) dt -= 2 * PI.toFloat()
                        if (sf && dt < 0) dt += 2 * PI.toFloat()
                        for (j in 1..24) {
                            val t = t0 + dt * j / 24f
                            val ex = rx * cos(t); val ey = ry * sin(t)
                            pts += FxPt(ccx + cr * ex - sr * ey, ccy + sr * ex + cr * ey)
                        }
                        cx = x3; cy = y3; i += 7
                    }
                }
                'Z' -> { pts += FxPt(sx, sy); cx = sx; cy = sy }
            }
            if (c.uppercaseChar() != 'C' && c.uppercaseChar() != 'S') { pcx = null; pcy = null }
            if (c.uppercaseChar() != 'Q' && c.uppercaseChar() != 'T') { pqx = null; pqy = null }
        }
        return pts
    }

    fun bbox(pts: List<FxPt>): FloatArray {
        if (pts.isEmpty()) return floatArrayOf(-50f, -50f, 100f, 100f)
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (q in pts) {
            x0 = min(x0, q.x); y0 = min(y0, q.y); x1 = max(x1, q.x); y1 = max(y1, q.y)
        }
        return floatArrayOf(x0, y0, max(1f, x1 - x0), max(1f, y1 - y0))
    }

    /** Outline shape layer (ruang lokal layer, px scene). */
    fun outline(shape: String, size: FloatArray?, props: Map<String, Prop>, tn: Float): List<FxPt> {
        props["path"]?.value?.takeIf { it.isNotBlank() }?.let { return flatten(it) }
        val w = if (size != null) size[0] * 2 else 200f
        val h = if (size != null) size.getOrElse(1) { size[0] } * 2 else 200f
        fun num(n: String, d: Float) = propFloat(props[n], tn, d)
        fun pt(n: String, dx: Float, dy: Float): FxPt {
            val v = propVec(props[n], tn, floatArrayOf(dx, dy))
            return FxPt(v[0], v[1])
        }
        fun pts(vararg q: Pair<Float, Float>) = q.map { FxPt(it.first, it.second) }
        return when (shape) {
            ".arc", ".pie" -> {
                val r = num("radius", 100f)
                val sa = num("startAngle", if (shape == ".pie") 45f else 0f)
                val ea = num("endAngle", 90f)
                val da = ((ea - sa) % 360 + 360) % 360
                val sweep = (if (ea < sa) -1f else 1f) * (if (da == 0f && ea != sa) 360f else da)
                val out = ArrayList<FxPt>()
                if (shape == ".pie") out += FxPt(0f, 0f)
                for (i in 0..64) {
                    val a = (sa + sweep * i / 64f) * PI.toFloat() / 180f
                    out += FxPt(cos(a) * r, -sin(a) * r)
                }
                if (shape == ".pie") out += FxPt(0f, 0f)
                else if (props["closed"]?.value == "true") out += out.first()
                out
            }
            ".circle" -> (0..64).map {
                val a = it / 64f * 2 * PI.toFloat()
                FxPt(cos(a) * w / 2, sin(a) * h / 2)
            }
            ".triangle" -> {
                val p1 = pt("p1", -w / 2, h / 2); val p2 = pt("p2", 0f, -h / 2); val p3 = pt("p3", w / 2, h / 2)
                listOf(p1, p2, p3, p1)
            }
            ".star", ".poly" -> {
                val star = shape == ".star"
                val n = num(if (star) "pointCount" else "sideCount", if (star) 5f else 6f)
                    .roundToInt().coerceIn(3, 512)
                val ro = num(if (star) "outerRadius" else "radius", min(w, h) / 2)
                val ri = num("innerRadius", ro * 0.5f)
                val off = (-90f - num("offsetAngle", 0f)) * PI.toFloat() / 180f
                val cnt = if (star) n * 2 else n
                (0..cnt).map {
                    val r = if (star && it % 2 == 1) ri else ro
                    val a = off - it.toFloat() / cnt * 2 * PI.toFloat()
                    FxPt(cos(a) * r, sin(a) * r)
                }
            }
            ".plus" -> {
                val a = num("stemSize", 50f)
                pts(-a / 2 to -h / 2, a / 2 to -h / 2, a / 2 to -a / 2, w / 2 to -a / 2,
                    w / 2 to a / 2, a / 2 to a / 2, a / 2 to h / 2, -a / 2 to h / 2,
                    -a / 2 to a / 2, -w / 2 to a / 2, -w / 2 to -a / 2, -a / 2 to -a / 2,
                    -a / 2 to -h / 2)
            }
            ".quad", ".penta" -> {
                val defs = if (shape == ".quad")
                    listOf(-100f to -100f, 50f to -100f, 100f to 100f, -100f to 100f)
                else listOf(-100f to -100f, 0f to -100f, 0f to 0f, 100f to 100f, -100f to 100f)
                val out = defs.mapIndexed { i, d -> pt("p${i + 1}", d.first, d.second) }.toMutableList()
                if (props["closed"]?.value != "false") out += out.first()
                out
            }
            ".line" -> listOf(pt("p1", -100f, 100f), pt("p2", 100f, -100f))
            ".arrow", ".wideline" -> {
                val st = pt("start", 0f, 0f); val en = pt("end", 250f, -250f)
                val lw2 = num("lineWidth", 40f)
                val dx = en.x - st.x; val dy = en.y - st.y
                val len = hypot(dx, dy).takeIf { it > 0 } ?: 1f
                val ux = dx / len; val uy = dy / len; val nx = -uy; val ny = ux
                if (shape == ".wideline") pts(
                    st.x + nx * lw2 to st.y + ny * lw2, en.x + nx * lw2 to en.y + ny * lw2,
                    en.x - nx * lw2 to en.y - ny * lw2, st.x - nx * lw2 to st.y - ny * lw2,
                    st.x + nx * lw2 to st.y + ny * lw2)
                else {
                    val hw = num("headWidth", 120f); val lw = min(hw, lw2)
                    val hl = num("headLength", 130f)
                    val bx = en.x - ux * hl; val by = en.y - uy * hl
                    pts(st.x + nx * lw to st.y + ny * lw, bx + nx * lw to by + ny * lw,
                        bx + nx * hw to by + ny * hw, en.x to en.y,
                        bx - nx * hw to by - ny * hw, bx - nx * lw to by - ny * lw,
                        st.x - nx * lw to st.y - ny * lw, st.x + nx * lw to st.y + ny * lw)
                }
            }
            ".multifoil" -> {
                val ro = num("outerRadius", 100f); val ri = num("innerRadius", 50f)
                val n = num("pointCount", 5f).roundToInt().coerceIn(3, 512)
                val off = num("offsetAngle", 0f) * PI.toFloat() / 180f
                (0..n * 2).map {
                    val a = PI.toFloat() / 2 + off + it * PI.toFloat() / n
                    val r = if (it % 2 == 1) ri else ro
                    FxPt(cos(a) * r, -sin(a) * r)
                }
            }
            ".roundrect", ".callout.roundrect" -> {
                // Outline persegi (sudut bulat tidak mengubah jalur move secara berarti).
                pts(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2, -w / 2 to -h / 2)
            }
            else -> pts(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2, -w / 2 to -h / 2)
        }
    }

    fun plen(p: List<FxPt>): Float {
        var s = 0f
        for (i in 1 until p.size) s += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return s
    }

    /** Titik+tangent pada fraksi panjang path; progress=1 = ujung, bukan wrap. */
    fun polyAt(p: List<FxPt>, f: Float): FxPt {
        if (p.size < 2) return p.firstOrNull() ?: FxPt(0f, 0f, 0f)
        val total = plen(p)
        var fr = ((f % 1) + 1) % 1
        if (fr == 0f && f != 0f) fr = 1f
        val t = fr * total
        var s = 0f
        for (i in 1 until p.size) {
            val d = hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
            if (s + d >= t || i == p.size - 1) {
                val u = if (d > 0) (t - s) / d else 0f
                return FxPt(
                    p[i - 1].x + (p[i].x - p[i - 1].x) * u,
                    p[i - 1].y + (p[i].y - p[i - 1].y) * u,
                    atan2(p[i].y - p[i - 1].y, p[i].x - p[i - 1].x) * 180f / PI.toFloat())
            }
            s += d
        }
        return FxPt(0f, 0f, 0f)
    }

    /** Offset inset tegak lurus arah jalan (web moveAlongAt). */
    fun insetOffset(poly: List<FxPt>, pt: FxPt, ins: Float): FxPt {
        if (ins == 0f) return FxPt(0f, 0f)
        val ra = pt.a * PI.toFloat() / 180f
        val closed = poly.size > 2 &&
            hypot(poly.first().x - poly.last().x, poly.first().y - poly.last().y) < 1e-6f
        return if (closed) {
            var ar = 0f
            for (i in 1 until poly.size) ar += poly[i - 1].x * poly[i].y - poly[i].x * poly[i - 1].y
            val sgn = if (ar >= 0) 1f else -1f
            FxPt(-sin(ra) * ins * sgn, cos(ra) * ins * sgn)
        } else FxPt(sin(ra) * ins, -cos(ra) * ins)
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
