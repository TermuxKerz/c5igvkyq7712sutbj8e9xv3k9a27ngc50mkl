package com.youmotion.dev

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Konteks host uniform satu layer (meniru HV/hostVal web gl.js). */
data class FxHostCtx(
    val screenW: Int, val screenH: Int,
    val projectW: Int, val projectH: Int,
    val layerW: Float, val layerH: Float,           // px di RT scene
    val centerNormX: Float, val centerNormY: Float, // 0..1 ruang layar (y ke atas)
    val pivotX: Float, val pivotY: Float,
    val layerToScreen: FloatArray,                  // mat4 column-major, layerNorm -> screenNorm
    val screenToLayer: FloatArray,
    val s2l: FloatArray,                            // mat3 column-major untuk ymS2L
    val timeSec: Float, val startSec: Float, val endSec: Float,
    val velX: Float = 0f, val velY: Float = 0f,
    val angVel: Float = 0f, val scaleVel: Float = 0f,
    val scaleX: Float = 1f, val scaleY: Float = 1f
)

class FxRt(val tex: Int, val fbo: Int, val w: Int, val h: Int)

/**
 * Mesin efek GL generik: layer dirender ke FBO fullscreen, rantai efek
 * shader katalog dijalankan pass demi pass (termasuk multi-pass buffer,
 * grup shader, sub-efek passFx, iterasi), lalu dikomposit ke scene.
 * Shader yang gagal compile / pack belum termuat = efek dilewati,
 * layer tetap tampil (tidak pernah canvas hitam karena efek).
 */
class FxGlEngine {
    var vw = 2; private set
    var vh = 2; private set
    val warnings = LinkedHashSet<String>()

    private class Prog(val id: Int, val err: String?) {
        val locs = HashMap<String, Int>()
        fun loc(name: String): Int = locs.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
    }

    private val progs = HashMap<String, Prog>()
    private val rts = HashMap<String, FxRt>()
    private var quadBuf = 0
    private var emptyTex = 0
    private var noiseTex = 0
    private val imageTex = HashMap<String, Pair<Int, Int>>() // base -> (tex, bitmap identity)
    private var blitProg: Prog? = null
    private var maskProg: Prog? = null
    private var clipProg: Prog? = null
    private var quadProg: Prog? = null

    companion object {
        // Vertex fullscreen katalog: acScreenNorm + acLayerNorm via ymS2L.
        const val VS = "#version 300 es\nlayout(location=0)in vec2 p;uniform mat3 ymS2L;out vec2 acScreenNorm;out vec2 acLayerNorm;void main(){acScreenNorm=p*.5+.5;acLayerNorm=(ymS2L*vec3(acScreenNorm,1.)).xy;gl_Position=vec4(p,0.,1.);}"
        const val VS2 = "#version 300 es\nlayout(location=0)in vec2 p;uniform mat3 m;out vec2 uv;void main(){uv=p*.5+.5;gl_Position=vec4((m*vec3(p,1.)).xy,0.,1.);}"
        const val FS_BLIT = "#version 300 es\nprecision mediump float;in vec2 uv;uniform sampler2D s;uniform float a;out vec4 o;void main(){vec4 t=texture(s,uv);t.a=clamp(t.a,0.,1.);t.rgb=clamp(t.rgb,vec3(0.),vec3(t.a));o=t*a;}"
        const val FS_MASK = "#version 300 es\nprecision mediump float;in vec2 uv;uniform sampler2D s;uniform float a;out vec4 o;void main(){float cov=clamp(texture(s,uv).a,0.,1.);o=vec4(0.,0.,0.,clamp(1.-a+cov,0.,1.));}"
        const val FS_CLIP = "#version 300 es\nprecision mediump float;in vec2 uv;uniform sampler2D s;uniform sampler2D k;out vec4 o;void main(){vec4 t=texture(s,uv);float cov=clamp(texture(k,uv).a,0.,1.);o=t*cov;}"
        const val VS_QUAD = "#version 300 es\nlayout(location=0)in vec2 aPos;layout(location=1)in vec2 aUv;uniform mat3 m;out vec2 vUv;void main(){vUv=aUv;gl_Position=vec4((m*vec3(aPos,1.)).xy,0.,1.);}"
        const val FS_QUAD = "#version 300 es\nprecision mediump float;in vec2 vUv;uniform sampler2D uTex;uniform vec4 uColor;uniform float uUseTex;out vec4 o;void main(){vec4 t=texture(uTex,vUv);o=mix(uColor,t*uColor,uUseTex);}"
        private val DS2 = mapOf(
            "edgeglow:edge" to 2, "edgeglow:hblur" to 2, "softglow:blurBuf" to 2,
            "glowscan:hblur" to 2, "electricedges:blurBuf" to 2
        )
    }

    fun init(w: Int, h: Int) {
        if (w == vw && h == vh && quadBuf != 0) return
        releaseRts()
        vw = max(2, w); vh = max(2, h)
        if (quadBuf == 0) {
            val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); quadBuf = ids[0]
            val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(verts)
            buf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuf)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, buf, GLES30.GL_STATIC_DRAW)
        }
        if (emptyTex == 0) emptyTex = makeTex(1, 1, intArrayOf(0))
        if (noiseTex == 0) {
            var sd = 1234567L
            val px = IntArray(256 * 256) {
                sd = (sd * 1103515245 + 12345) and 0x7fffffff
                val r = (sd % 256).toInt(); sd = (sd * 1103515245 + 12345) and 0x7fffffff
                val g = (sd % 256).toInt(); sd = (sd * 1103515245 + 12345) and 0x7fffffff
                val b = (sd % 256).toInt()
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            noiseTex = makeTex(256, 256, px, repeat = true)
        }
        blitProg = blitProg ?: compile(VS2, FS_BLIT, "blit")
        maskProg = maskProg ?: compile(VS2, FS_MASK, "mask")
        clipProg = clipProg ?: compile(VS2, FS_CLIP, "clip")
        quadProg = quadProg ?: compile(VS_QUAD, FS_QUAD, "quad")
    }

    /**
     * Konteks GL baru (surface dibuat ulang setelah konteks hilang):
     * lupakan semua id lama TANPA glDelete — id itu milik konteks lama dan
     * menghapusnya di konteks baru bisa mengenai objek yang baru dibuat.
     * init() berikutnya membangun ulang buffer/program/RT dari nol.
     */
    fun resetForNewContext() {
        rts.clear()
        progs.clear()
        imageTex.clear()
        blitProg = null; maskProg = null; clipProg = null; quadProg = null
        emptyTex = 0; noiseTex = 0; quadBuf = 0
        vw = 2; vh = 2
        warnings.clear()
    }

    fun release() {
        releaseRts()
        for (p in progs.values) if (p.id != 0) GLES30.glDeleteProgram(p.id)
        progs.clear()
        listOf(blitProg, maskProg, clipProg, quadProg).forEach { if (it != null && it.id != 0) GLES30.glDeleteProgram(it.id) }
        blitProg = null; maskProg = null; clipProg = null; quadProg = null
        if (emptyTex != 0) GLES30.glDeleteTextures(1, intArrayOf(emptyTex), 0)
        if (noiseTex != 0) GLES30.glDeleteTextures(1, intArrayOf(noiseTex), 0)
        emptyTex = 0; noiseTex = 0
        for ((tex, _) in imageTex.values) GLES30.glDeleteTextures(1, intArrayOf(tex), 0)
        imageTex.clear()
        if (quadBuf != 0) GLES30.glDeleteBuffers(1, intArrayOf(quadBuf), 0)
        quadBuf = 0
    }


    private fun releaseRts() {
        for (r in rts.values) {
            GLES30.glDeleteTextures(1, intArrayOf(r.tex), 0)
            GLES30.glDeleteFramebuffers(1, intArrayOf(r.fbo), 0)
        }
        rts.clear()
    }

    fun rt(key: String, w: Int = vw, h: Int = vh): FxRt {
        val k = "$key|${w}x$h"
        rts[k]?.let { return it }
        val texIds = IntArray(1); GLES30.glGenTextures(1, texIds, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        val fboIds = IntArray(1); GLES30.glGenFramebuffers(1, fboIds, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texIds[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val r = FxRt(texIds[0], fboIds[0], w, h)
        rts[k] = r
        return r
    }

    fun clear(rt: FxRt, r: Float, g: Float, b: Float, a: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, rt.fbo)
        GLES30.glViewport(0, 0, rt.w, rt.h)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glClearColor(r, g, b, a)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    private fun makeTex(w: Int, h: Int, px: IntArray, repeat: Boolean = false): Int {
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return ids[0]
    }

    fun uploadBitmap(bmp: Bitmap, repeat: Boolean = false): Int {
        val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        return ids[0]
    }

    private fun compileShader(type: Int, src: String): Pair<Int, String?> {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(id)?.lineSequence()?.firstOrNull()?.take(120) ?: "compile gagal"
            GLES30.glDeleteShader(id)
            return 0 to log
        }
        return id to null
    }

    private fun compile(vs: String, fs: String, key: String): Prog {
        progs[key]?.let { return it }
        fun attempt(f: String): Prog {
            val (v, verr) = compileShader(GLES30.GL_VERTEX_SHADER, vs)
            if (v == 0) return Prog(0, verr)
            val (fr, ferr) = compileShader(GLES30.GL_FRAGMENT_SHADER, f)
            if (fr == 0) { GLES30.glDeleteShader(v); return Prog(0, ferr) }
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, fr)
            GLES30.glLinkProgram(p)
            GLES30.glDeleteShader(v); GLES30.glDeleteShader(fr)
            val status = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(p)?.lineSequence()?.firstOrNull()?.take(120) ?: "link gagal"
                GLES30.glDeleteProgram(p)
                return Prog(0, log)
            }
            return Prog(p, null)
        }
        var prog = attempt(fs)
        if (prog.id == 0 && fs.contains("precision highp")) {
            prog = attempt(fs.replace("precision highp", "precision mediump"))
        }
        progs[key] = prog
        return prog
    }

    private fun drawQuad() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuf)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
    }

    /** Gambar tekstur layer (quad tertransformasi mat3 NDC) ke RT target. */
    fun drawLayerQuad(tex: Int, m: FloatArray, r: Float, g: Float, b: Float, a: Float, useTex: Boolean, target: FxRt) {
        val prog = quadProg ?: return
        if (prog.id == 0) return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
        GLES30.glViewport(0, 0, target.w, target.h)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(prog.id)
        GLES30.glUniformMatrix3fv(prog.loc("m"), 1, false, m, 0)
        GLES30.glUniform4f(prog.loc("uColor"), r, g, b, a)
        GLES30.glUniform1f(prog.loc("uUseTex"), if (useTex) 1f else 0f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (tex != 0) tex else emptyTex)
        GLES30.glUniform1i(prog.loc("uTex"), 0)
        // Quad unit -1..1 dengan uv; matriks m memetakan ke NDC scene.
        val verts = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
        val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(verts)
        buf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, buf)
        buf.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, buf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    /** Komposit fullscreen tekstur ke RT target (atau layar bila target null). */
    fun blit(tex: Int, alpha: Float, blend: String, target: FxRt?, viewW: Int = vw, viewH: Int = vh) {
        val isMask = blend == "mask"
        val prog = (if (isMask) maskProg else blitProg) ?: return
        if (prog.id == 0) return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target?.fbo ?: 0)
        GLES30.glViewport(0, 0, target?.w ?: viewW, target?.h ?: viewH)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        when (blend) {
            "screen" -> GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_COLOR)
            "exclude" -> GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            "mask" -> GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_SRC_ALPHA)
            else -> GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }
        GLES30.glUseProgram(prog.id)
        GLES30.glUniformMatrix3fv(prog.loc("m"), 1, false, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0)
        GLES30.glUniform1f(prog.loc("a"), alpha.coerceIn(0f, 1f))
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glUniform1i(prog.loc("s"), 0)
        drawQuad()
    }

    /** Terapkan clipping mask: hasil = src * coverage mask. */
    fun applyClip(srcTex: Int, maskTex: Int, target: FxRt) {
        val prog = clipProg ?: return
        if (prog.id == 0) return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
        GLES30.glViewport(0, 0, target.w, target.h)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(prog.id)
        GLES30.glUniformMatrix3fv(prog.loc("m"), 1, false, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex)
        GLES30.glUniform1i(prog.loc("s"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTex)
        GLES30.glUniform1i(prog.loc("k"), 1)
        drawQuad()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /**
     * Jalankan rantai efek shader layer. Mengembalikan tekstur hasil
     * (srcTex bila tidak ada efek shader yang berhasil jalan).
     */
    fun runChain(
        effects: List<FxEffect>, srcTex: Int, env: FxEnv, el: FxElState,
        host: FxHostCtx, compTex: Int
    ): Int {
        var cur = srcTex
        var n = 0
        for (e in effects) {
            if (e.hidden) continue
            val rid = e.resolvedId ?: continue
            val def = FxPack.def(rid)
            if (def == null) {
                if (FxCatalog.kindOf(rid) == 1 || FxCatalog.kindOf(rid) == 3) {
                    warnings += "Pack efek ${e.short} belum termuat, efek dilewati sementara"
                }
                continue
            }
            if (!def.isShader) continue
            val groups = FxScript.shaderGroups(e, env, el)
            if (groups != null && groups.isEmpty()) continue
            val out = rt("ping${n % 2}")
            if (runDef(def, e, cur, out, env, host, compTex, groups, 0)) {
                cur = out.tex; n++
            }
        }
        return cur
    }

    /** Satu efek blend katalog (inputImg=layer, comp=backdrop). */
    fun runBlend(blendName: String, srcTex: Int, env: FxEnv, host: FxHostCtx, compTex: Int): Int {
        val bid = FxCatalog.blendFxId(blendName) ?: return srcTex
        val def = FxPack.def(bid)
        if (def == null) {
            warnings += "Pack blend $blendName belum termuat, digambar normal sementara"
            return srcTex
        }
        val out = rt("blendOut")
        val fake = FxEffect(bid)
        return if (runDef(def, fake, srcTex, out, env, host, compTex, null, 0)) out.tex else srcTex
    }

    private fun runDef(
        def: FxDef, inst: FxEffect, srcTex: Int, out: FxRt,
        env: FxEnv, host: FxHostCtx, compTex: Int, groups: List<Int>?, depth: Int
    ): Boolean {
        if (depth > 4) return false
        val iterParam = def.iterParam
        if (iterParam != null) {
            val pDef = def.params.firstOrNull { it.id == iterParam }
            val cap = 12
            val count = valueFloat(def, inst, iterParam, env).roundToInt().coerceIn(1, cap)
            var cur = srcTex
            for (i in 0 until count) {
                val o = if (i == count - 1) out else rt("iter${depth}_${i % 2}")
                if (!runDefOnce(def, inst, cur, o, env, host, compTex, groups, depth, i)) return false
                cur = o.tex
            }
            return true
        }
        return runDefOnce(def, inst, srcTex, out, env, host, compTex, groups, depth, 0)
    }

    private fun runDefOnce(
        def: FxDef, inst: FxEffect, srcTex: Int, out: FxRt,
        env: FxEnv, host: FxHostCtx, compTex: Int, groups: List<Int>?, depth: Int, iterI: Int
    ): Boolean {
        if (def.fsg.isNotEmpty()) {
            val gs = (groups?.map { it.toString() }?.filter { def.fsg.containsKey(it) }
                ?: def.fsg.keys.sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it })))
            if (gs.isEmpty()) return false
            var cur = srcTex
            for ((i, g) in gs.withIndex()) {
                val fs = def.fsg[g] ?: continue
                val vs = def.vsg[g] ?: def.vsrc.ifBlank { VS }
                val prog = compile(vs, fs, def.id + "#" + g)
                if (prog.id == 0) { warnings += "${def.short}: ${prog.err}"; return false }
                val o = if (i == gs.size - 1) out else rt("grp${depth}_${i % 2}")
                if (!runPasses(def, inst, prog, cur, o, env, host, compTex, depth, iterI)) return false
                cur = o.tex
            }
            return true
        }
        if (def.fs.isBlank()) return false
        val prog = compile(def.vsrc.ifBlank { VS }, def.fs, def.id)
        if (prog.id == 0) { warnings += "${def.short}: ${prog.err}"; return false }
        return runPasses(def, inst, prog, srcTex, out, env, host, compTex, depth, iterI)
    }

    private fun bufferRt(def: FxDef, name: String): FxRt {
        val p = def.params.firstOrNull { it.id == name }
        val ds = max(1, p?.ds ?: DS2["${def.short}:$name"] ?: 1)
        val w = max(1, ceil(vw.toFloat() / ds).toInt())
        val h = max(1, ceil(vh.toFloat() / ds).toInt())
        return rt("buf:${def.id}:$name", w, h)
    }

    private fun runPasses(
        def: FxDef, inst: FxEffect, prog: Prog, srcTex: Int, out: FxRt,
        env: FxEnv, host: FxHostCtx, compTex: Int, depth: Int, iterI: Int
    ): Boolean {
        val passes: List<String?> = if (def.passes.isNotEmpty()) def.passes else listOf(null)
        for (i in passes.indices) {
            val targetName = passes[i]
            val target = if (targetName != null) bufferRt(def, targetName) else out
            val pf = def.passFx.getOrNull(i)
            if (pf?.effect != null) {
                val subDef = FxPack.def(pf.effect)
                if (subDef == null) {
                    warnings += "Sub-efek ${pf.effect.substringAfterLast('.')} belum termuat, ${def.short} dilewati"
                    return false
                }
                // Param sub-efek mewarisi param bernama sama dari induk.
                val subInst = FxEffect(pf.effect, params = inst.params, paramTypes = inst.paramTypes)
                val subSrc = if (pf.src != null) bufferRt(def, pf.src).tex else srcTex
                if (!runDef(subDef, subInst, subSrc, target, env, host, compTex, null, depth + 1)) return false
                continue
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
            GLES30.glViewport(0, 0, target.w, target.h)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(prog.id)
            val s2lLoc = prog.loc("ymS2L")
            if (s2lLoc >= 0) GLES30.glUniformMatrix3fv(s2lLoc, 1, false, host.s2l, 0)
            var unit = 0
            for (p in def.params) {
                if (p.t == "tip" || p.id == null) continue
                val gname = def.gn[p.id] ?: p.id
                if (p.t == "texture") {
                    val loc = prog.loc("$gname.texture")
                    if (loc < 0) continue
                    var tex: Int; var tw = vw; var th = vh
                    when {
                        p.src == "buffer" -> {
                            val b = bufferRt(def, p.id)
                            tex = if (b.tex == target.tex) emptyTex else b.tex
                            tw = b.w; th = b.h
                        }
                        p.srcFile != null -> {
                            // Tekstur image asli (bumpmap/grunge/rgbanoise):
                            // REPEAT + ukuran asli; belum termuat/gagal =
                            // emptyTex + warning jujur, bukan noise karangan.
                            val bmp = FxPack.texture(p.srcFile)
                            if (bmp != null) {
                                val base = FxPack.textureBase(p.srcFile)
                                val idHash = System.identityHashCode(bmp)
                                val cached = imageTex[base]
                                tex = if (cached != null && cached.second == idHash) cached.first
                                else {
                                    if (cached != null) GLES30.glDeleteTextures(1, intArrayOf(cached.first), 0)
                                    uploadBitmap(bmp, repeat = true).also { imageTex[base] = it to idHash }
                                }
                                tw = bmp.width; th = bmp.height
                            } else {
                                tex = emptyTex; tw = 1; th = 1
                                warnings += if (FxPack.textureFailed(p.srcFile))
                                    "Tekstur efek ${FxPack.textureBase(p.srcFile)} gagal dimuat, efek memakai tekstur kosong"
                                else "Tekstur efek ${FxPack.textureBase(p.srcFile)} belum termuat, efek sementara tanpa tekstur image"
                            }
                        }
                        p.src == "image" -> { tex = noiseTex; tw = 256; th = 256 }
                        p.src == "comp" -> tex = if (compTex != 0) compTex else emptyTex
                        else -> tex = srcTex
                    }
                    if (tex == target.tex) tex = emptyTex
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
                    GLES30.glUniform1i(loc, unit)
                    val sizeLoc = prog.loc("$gname.size")
                    if (sizeLoc >= 0) GLES30.glUniform2f(sizeLoc, tw.toFloat(), th.toFloat())
                    unit++
                } else {
                    val loc = prog.loc(gname)
                    if (loc < 0) continue
                    setUniform(def, inst, p, loc, env)
                }
            }
            setHostUniforms(prog, host, i, iterI)
            drawQuad()
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        return true
    }

    private fun valueFloat(def: FxDef, inst: FxEffect, name: String, env: FxEnv): Float {
        val prop = inst.params[name]
        if (prop != null) return propFloat(prop, env.tn, 0f)
        val p = def.params.firstOrNull { it.id == name }
        return p?.def?.toFloatOrNull() ?: 0f
    }

    private fun setUniform(def: FxDef, inst: FxEffect, p: FxParam, loc: Int, env: FxEnv) {
        val name = p.id ?: return
        val ty = def.ty[name] ?: when (p.t) {
            "switch" -> "bool"; "selector" -> "int"; "color" -> "vec4"
            "point" -> "vec2"; "xyz" -> "vec3"; "orient" -> "mat4"; else -> "float"
        }
        val prop = inst.params[name]
        val raw: Any? = if (prop != null) propValueAt(prop, env.tn) else fxParseValue(p.def)
        when (ty) {
            "float" -> GLES30.glUniform1f(loc, (raw as? Float) ?: p.def?.toFloatOrNull() ?: 0f)
            "int" -> GLES30.glUniform1i(loc, ((raw as? Float) ?: p.def?.toFloatOrNull() ?: 0f).roundToInt())
            "bool" -> GLES30.glUniform1i(loc, when (raw) {
                is Boolean -> if (raw) 1 else 0
                is Float -> if (raw != 0f) 1 else 0
                else -> if (p.def == "true") 1 else 0
            })
            "vec2", "vec3", "vec4" -> {
                val n = ty[3].digitToInt()
                val arr = when (raw) {
                    is FloatArray -> raw
                    is Float -> floatArrayOf(raw)
                    else -> floatArrayOf(0f)
                }
                val v = FloatArray(n) { j -> arr.getOrElse(j) { if (j == 3) 1f else 0f } }
                when (n) {
                    2 -> GLES30.glUniform2f(loc, v[0], v[1])
                    3 -> GLES30.glUniform3f(loc, v[0], v[1], v[2])
                    else -> GLES30.glUniform4f(loc, v[0], v[1], v[2], v[3])
                }
            }
            "mat4" -> {
                val arr = raw as? FloatArray
                val m = when {
                    arr != null && arr.size == 16 -> arr
                    arr != null && arr.size == 4 -> {
                        val q = if (p.invert) floatArrayOf(-arr[0], -arr[1], -arr[2], arr[3]) else arr
                        quatToMat4(q)
                    }
                    else -> identity4()
                }
                GLES30.glUniformMatrix4fv(loc, 1, false, m, 0)
            }
            "mat3" -> GLES30.glUniformMatrix3fv(loc, 1, false, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0)
            else -> GLES30.glUniform1f(loc, (raw as? Float) ?: 0f)
        }
    }

    private fun setHostUniforms(prog: Prog, host: FxHostCtx, pass: Int, iterI: Int) {
        fun v2(name: String, x: Float, y: Float) { val l = prog.loc(name); if (l >= 0) GLES30.glUniform2f(l, x, y) }
        fun f1(name: String, v: Float) { val l = prog.loc(name); if (l >= 0) GLES30.glUniform1f(l, v) }
        fun i1(name: String, v: Int) { val l = prog.loc(name); if (l >= 0) GLES30.glUniform1i(l, v) }
        fun m4(name: String, m: FloatArray) { val l = prog.loc(name); if (l >= 0) GLES30.glUniformMatrix4fv(l, 1, false, m, 0) }
        v2("acLayerSize", host.layerW, host.layerH)
        v2("acScreenSize", host.screenW.toFloat(), host.screenH.toFloat())
        v2("acPreviewSize", host.screenW.toFloat(), host.screenH.toFloat())
        v2("acProjectSize", host.projectW.toFloat(), host.projectH.toFloat())
        v2("acLayerCenterNorm", host.centerNormX, host.centerNormY)
        v2("acLayerCenter", host.centerNormX * host.screenW, (1 - host.centerNormY) * host.screenH)
        v2("acLayerPivot", host.pivotX, host.pivotY)
        v2("acLayerSizeNorm", host.layerW / max(1, host.screenW), host.layerH / max(1, host.screenH))
        v2("acLayerScale", host.scaleX, host.scaleY)
        v2("acVelocity", host.velX, host.velY)
        m4("acLayerToScreen", host.layerToScreen)
        m4("acLTS", host.layerToScreen)
        m4("acScreenToLayer", host.screenToLayer)
        f1("acTime", host.timeSec)
        f1("acStartTime", host.startSec)
        f1("acEndTime", host.endSec)
        f1("acAngularVelocity", host.angVel)
        f1("acScaleVelocity", host.scaleVel)
        i1("acPass", pass)
        i1("acIter", iterI)
        i1("acShowGuides", 0)
        val ltLoc = prog.loc("acLayerTransform")
        if (ltLoc >= 0) GLES30.glUniformMatrix3fv(ltLoc, 1, false, host.s2l, 0)
        m4("acTransform", host.layerToScreen)
        m4("acVtoRSpace", host.screenToLayer)
    }

    /** Statistik piksel RT (readback) untuk probe non-blank di perangkat. */
    fun readStats(rt: FxRt): FloatArray {
        val buf = ByteBuffer.allocateDirect(rt.w * rt.h * 4).order(ByteOrder.nativeOrder())
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, rt.fbo)
        GLES30.glReadPixels(0, 0, rt.w, rt.h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        var nonBlank = 0; var total = 0; var lumaSum = 0.0
        val step = max(1, (rt.w * rt.h) / 4096)
        var i = 0
        while (i < rt.w * rt.h) {
            val o = i * 4
            val r = buf.get(o).toInt() and 0xFF; val g = buf.get(o + 1).toInt() and 0xFF
            val b = buf.get(o + 2).toInt() and 0xFF; val a = buf.get(o + 3).toInt() and 0xFF
            val luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            lumaSum += luma
            if (a > 8 && luma > 0.02) nonBlank++
            total++
            i += step
        }
        return floatArrayOf(if (total > 0) nonBlank.toFloat() / total else 0f, if (total > 0) (lumaSum / total).toFloat() else 0f)
    }

}

fun identity4(): FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

fun quatToMat4(qIn: FloatArray): FloatArray {
    var x = qIn[0]; var y = qIn[1]; var z = qIn[2]; var w = qIn[3]
    val l = sqrt(x * x + y * y + z * z + w * w).takeIf { it > 0 } ?: 1f
    x /= l; y /= l; z /= l; w /= l
    return floatArrayOf(
        1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0f,
        2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0f,
        2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0f,
        0f, 0f, 0f, 1f
    )
}

/* Mat3 column-major helpers (ruang scene px, y ke bawah). */
fun mat3Identity() = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

fun mat3Mul(a: FloatArray, b: FloatArray): FloatArray {
    val o = FloatArray(9)
    for (c in 0 until 3) for (r in 0 until 3) {
        o[c * 3 + r] = a[r] * b[c * 3] + a[3 + r] * b[c * 3 + 1] + a[6 + r] * b[c * 3 + 2]
    }
    return o
}

fun mat3Inv(m: FloatArray): FloatArray {
    val a = m[0]; val b = m[3]; val c = m[6]
    val d = m[1]; val e = m[4]; val f = m[7]
    val g = m[2]; val h = m[5]; val i = m[8]
    val A = e * i - f * h; val B = -(d * i - f * g); val C = d * h - e * g
    val det = a * A + b * B + c * C
    if (abs(det) < 1e-12f) return mat3Identity()
    val inv = 1f / det
    return floatArrayOf(
        A * inv, B * inv, C * inv,
        -(b * i - c * h) * inv, (a * i - c * g) * inv, -(a * h - b * g) * inv,
        (b * f - c * e) * inv, -(a * f - c * d) * inv, (a * e - b * d) * inv
    )
}

fun mat3To4(s: FloatArray): FloatArray {
    val m = identity4()
    for (j in 0 until 2) {
        m[j * 4] = s[j]; m[j * 4 + 1] = s[3 + j]; m[j * 4 + 3] = s[6 + j]
    }
    return m
}

fun mat3Point(m: FloatArray, x: Float, y: Float): FloatArray =
    floatArrayOf(m[0] * x + m[3] * y + m[6], m[1] * x + m[4] * y + m[7])
