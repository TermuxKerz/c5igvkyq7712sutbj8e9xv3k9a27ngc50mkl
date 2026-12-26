package com.youmotion.dev

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Loader pack efek runtime dari backend YouMotion existing.
 *
 * Jalur sama dengan web: sesi asset ter-gate diterbitkan backend, manifest
 * menunjuk pack per kategori (nama file ter-hash), pack hanya diunduh untuk
 * kategori yang dipakai preset. Tidak ada katalog/shader plaintext di repo
 * atau APK; cache di perangkat terenkripsi AES-256-GCM (AndroidKeyStore).
 *
 * Bila pack belum termuat/gagal (offline pertama kali), layer tetap dirender
 * tanpa efek shader-nya — bukan canvas hitam — dan [status] jujur menyebut
 * keadaan loading/gagal untuk ditampilkan UI.
 */
object FxPack {
    enum class State { IDLE, LOADING, READY, FAILED }

    @Volatile var state: State = State.IDLE
        private set
    @Volatile var status: String = "Pack efek belum dimuat"
        private set

    private val defs = ConcurrentHashMap<String, FxDef>()
    private val loadedCats = ConcurrentHashMap.newKeySet<String>()
    private val inflight = ConcurrentHashMap.newKeySet<String>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "fx-pack").apply { isDaemon = true } }
    @Volatile private var manifest: Map<String, Any?>? = null
    @Volatile private var cookie: String? = null

    // Tekstur image efek (bumpmap/grunge/rgbanoise/testimg): file gated
    // assets/fxtex/<base> seperti web fxTex, cache terenkripsi, decode
    // sekali. Bitmap dibalik vertikal (web UNPACK_FLIP_Y) + wrap REPEAT
    // di FxGl. Gagal = null + status jujur, shader memakai emptyTex.
    private val texBitmaps = ConcurrentHashMap<String, Bitmap>()
    private val texInflight = ConcurrentHashMap.newKeySet<String>()
    private val texFailed = ConcurrentHashMap.newKeySet<String>()
    @Volatile var texStatus: String = ""
        private set

    fun textureBase(srcFile: String): String = srcFile.substringAfterLast('/')
    fun texture(srcFile: String): Bitmap? = texBitmaps[textureBase(srcFile)]
    fun textureFailed(srcFile: String): Boolean = textureBase(srcFile) in texFailed

    fun def(id: String): FxDef? = defs[FxCatalog.resolve(id) ?: id]
    fun loadedCount(): Int = defs.size
    fun isLoaded(id: String): Boolean = def(id) != null

    /** Minta pack untuk kategori efek-efek ini; aman dipanggil berulang. */
    fun ensure(ctx: Context, effects: List<FxEffect>, blendNames: List<String> = emptyList(), onReady: (() -> Unit)? = null) {
        val cats = HashSet<String>()
        for (e in effects) {
            if (e.hidden) continue
            val rid = e.resolvedId ?: continue
            if (defs.containsKey(rid)) continue
            // Script/host murni jalan native tanpa pack.
            if (FxCatalog.kindOf(rid) == 2 || FxCatalog.kindOf(rid) == 0) continue
            FxCatalog.categoryOf(rid)?.let { cats += it }
        }
        for (b in blendNames) {
            val bid = FxCatalog.blendFxId(b) ?: continue
            if (!defs.containsKey(bid)) FxCatalog.categoryOf(bid)?.let { cats += it }
        }
        ensureTextures(ctx)
        val need = cats.filter { it !in loadedCats && it !in inflight }
        if (need.isEmpty()) {
            if (state == State.IDLE && defs.isNotEmpty()) { state = State.READY; status = "Pack efek siap (${defs.size} efek)" }
            return
        }
        inflight.addAll(need)
        state = State.LOADING
        status = "Memuat pack efek (${need.joinToString(", ")})… layer tetap tampil tanpa efek shader sementara"
        val appCtx = ctx.applicationContext
        io.execute {
            var ok = true
            for (cat in need) {
                try {
                    loadCategory(appCtx, cat)
                    loadedCats += cat
                } catch (t: Throwable) {
                    ok = false
                    status = "Pack efek $cat gagal dimuat (${t.message ?: t.javaClass.simpleName}); efek shader dilewati, layer tetap tampil"
                } finally {
                    inflight.remove(cat)
                }
            }
            // Sub-efek passFx bisa dari kategori lain: satu putaran susulan.
            val subCats = HashSet<String>()
            for (d in defs.values) for (pf in d.passFx) {
                val eid = pf.effect ?: continue
                if (!defs.containsKey(eid)) FxCatalog.categoryOf(eid)?.let { if (it !in loadedCats) subCats += it }
            }
            for (cat in subCats) {
                try { loadCategory(appCtx, cat); loadedCats += cat } catch (_: Throwable) { /* sub-efek gagal: pass dilewati jujur di FxGl */ }
            }
            if (ok) {
                state = State.READY
                status = "Pack efek siap (${defs.size} efek termuat)"
            } else if (defs.isEmpty()) {
                state = State.FAILED
            } else {
                state = State.READY
            }
            ensureTextures(appCtx)
            onReady?.invoke()
        }
    }

    /** Minta tekstur image untuk semua def termuat yang membutuhkannya. */
    fun ensureTextures(ctx: Context) {
        val bases = HashSet<String>()
        for (d in defs.values) for (prm in d.params) {
            val sf = prm.srcFile ?: continue
            val base = textureBase(sf)
            if (base.isNotBlank() && !texBitmaps.containsKey(base) &&
                base !in texInflight && base !in texFailed) bases += base
        }
        if (bases.isEmpty()) return
        texInflight.addAll(bases)
        val appCtx = ctx.applicationContext
        io.execute {
            for (base in bases) {
                try {
                    loadTexture(appCtx, base)
                } catch (t: Throwable) {
                    texFailed += base
                    texStatus = "Tekstur efek $base gagal dimuat (${t.message ?: t.javaClass.simpleName}); efek memakai tekstur kosong sementara"
                } finally {
                    texInflight.remove(base)
                }
            }
        }
    }

    private fun loadTexture(ctx: Context, base: String) {
        val cached = readCacheBytes(ctx, "fxtex-$base")
        val bytes = if (cached != null) cached else {
            val man = runCatching { manifest(ctx) }.getOrNull()
            @Suppress("UNCHECKED_CAST")
            val fxtex = man?.get("fxtex") as? Map<String, Any?>
            val path = (fxtex?.get(base) as? String)?.ifBlank { null } ?: "assets/fxtex/$base"
            fetchGatedBytes(path).also { writeCacheBytes(ctx, "fxtex-$base", it) }
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("decode tekstur gagal")
        // Balik vertikal seperti UNPACK_FLIP_Y_WEBGL di web.
        val flipped = Bitmap.createBitmap(
            bmp, 0, 0, bmp.width, bmp.height,
            Matrix().apply { postScale(1f, -1f) }, true)
        if (flipped !== bmp) bmp.recycle()
        texBitmaps[base] = flipped
        texStatus = "Tekstur efek siap (${texBitmaps.size})"
    }

    private fun fetchGatedBytes(path: String): ByteArray {
        var r = httpGetBytes(path)
        if (r.first == 403 || r.first == 404) {
            refreshAssetSession()
            r = httpGetBytes(path)
        }
        if (r.first !in 200..299) throw IllegalStateException("HTTP ${r.first} untuk tekstur efek")
        return r.second
    }

    private fun httpGetBytes(path: String): Pair<Int, ByteArray> {
        val url = if (path.startsWith("http")) path else Secret.base() + "/" + path.trimStart('/')
        val conn = open(url)
        try {
            conn.requestMethod = "GET"
            cookie?.let { conn.setRequestProperty("Cookie", it) }
            val code = conn.responseCode
            conn.headerFields["Set-Cookie"]?.firstOrNull()?.let { cookie = it.substringBefore(';') }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun cacheFile(ctx: Context, cat: String) = File(File(ctx.filesDir, "fxpacks"), "$cat.bin")

    private fun loadCategory(ctx: Context, cat: String) {
        val cached = readCache(ctx, cat)
        if (cached != null) {
            parsePack(cached)
            return
        }
        val man = manifest(ctx)
        @Suppress("UNCHECKED_CAST")
        val packs = man["packs"] as? Map<String, Any?> ?: throw IllegalStateException("manifest tanpa packs")
        val path = packs[cat] as? String ?: ""
        if (path.isBlank()) throw IllegalStateException("kategori $cat tidak ada di manifest")
        val body = fetchGated(path)
        parsePack(body)
        writeCache(ctx, cat, body)
    }

    private fun manifest(ctx: Context): Map<String, Any?> {
        manifest?.let { return it }
        val body = fetchGated("data/m.json")
        @Suppress("UNCHECKED_CAST")
        val j = FxJson.parse(body) as? Map<String, Any?>
            ?: throw IllegalStateException("manifest tidak valid")
        manifest = j
        return j
    }

    /** GET ter-gate: 403/404 = sesi asset kedaluwarsa, segarkan sekali (seperti web). */
    private fun fetchGated(path: String): String {
        var r = httpGet(path)
        if (r.first == 403 || r.first == 404) {
            refreshAssetSession()
            r = httpGet(path)
        }
        if (r.first !in 200..299) throw IllegalStateException("HTTP ${r.first} untuk pack efek")
        return r.second
    }

    private fun refreshAssetSession() {
        val conn = open(Secret.base() + "/api/" + "asset" + "-key")
        try {
            conn.requestMethod = "GET"
            conn.connect()
            conn.inputStream?.use { it.readBytes() }
            val setCookie = conn.headerFields["Set-Cookie"]?.firstOrNull()
            if (!setCookie.isNullOrBlank()) cookie = setCookie.substringBefore(';')
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(path: String): Pair<Int, String> {
        val url = if (path.startsWith("http")) path else Secret.base() + "/" + path.trimStart('/')
        val conn = open(url)
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            cookie?.let { conn.setRequestProperty("Cookie", it) }
            val code = conn.responseCode
            // Tangkap cookie sesi bila backend menerbitkannya di respons ini.
            conn.headerFields["Set-Cookie"]?.firstOrNull()?.let { cookie = it.substringBefore(';') }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }

    /* --- parse pack JSON (format sama dengan web) --- */
    internal fun parsePack(body: String): Int {
        val arr = FxJson.parse(body) as? List<*> ?: return 0
        var n = 0
        for (item in arr) {
            @Suppress("UNCHECKED_CAST")
            val o = item as? Map<String, Any?> ?: continue
            val d = parseDef(o) ?: continue
            defs[d.id] = d
            n++
        }
        return n
    }

    private fun parseDef(o: Map<String, Any?>): FxDef? {
        fun str(m: Map<String, Any?>, k: String): String = m[k] as? String ?: ""
        fun strOrNull(m: Map<String, Any?>, k: String): String? = (m[k] as? String)?.ifBlank { null }
        val id = str(o, "id")
        if (id.isBlank()) return null
        val params = ArrayList<FxParam>()
        for (item in (o["params"] as? List<*>).orEmpty()) {
            @Suppress("UNCHECKED_CAST")
            val p = item as? Map<String, Any?> ?: continue
            params += FxParam(
                t = str(p, "t"), id = strOrNull(p, "id"),
                def = when (val v = p["def"]) { is String -> v; is Number -> v.toString(); else -> null },
                type = strOrNull(p, "type"),
                src = strOrNull(p, "src"),
                srcFile = strOrNull(p, "srcFile"),
                ds = ((p["ds"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
                invert = p["invert"] as? Boolean ?: false
            )
        }
        fun strMap(key: String): Map<String, String> {
            @Suppress("UNCHECKED_CAST")
            val m = o[key] as? Map<String, Any?> ?: return emptyMap()
            return m.mapValues { it.value as? String ?: "" }
        }
        fun groupMap(key: String): Map<String, String> {
            @Suppress("UNCHECKED_CAST")
            val m = o[key] as? Map<String, Any?> ?: return emptyMap()
            val out = HashMap<String, String>()
            for ((k, v) in m) {
                out[k] = when (v) {
                    is Map<*, *> -> v["shader"] as? String ?: ""
                    is String -> v
                    else -> ""
                }
            }
            return out.filterValues { it.isNotBlank() }
        }
        val passes = ((o["passes"] as? List<*>).orEmpty()).map { (it as? String)?.ifBlank { null } }
        val passFx = ArrayList<FxPass>()
        for (item in (o["passFx"] as? List<*>).orEmpty()) {
            @Suppress("UNCHECKED_CAST")
            val p = item as? Map<String, Any?> ?: continue
            passFx += FxPass(strOrNull(p, "target"), strOrNull(p, "effect"), strOrNull(p, "src"))
        }
        val host = ((o["host"] as? List<*>).orEmpty()).mapNotNull { it as? String }
        return FxDef(
            id = id, file = str(o, "file"), name = str(o, "name"), cat = str(o, "cat"),
            params = params, ty = strMap("ty"), gn = strMap("gn"), host = host,
            passes = passes, passFx = passFx,
            iterParam = strOrNull(o, "iterParam"),
            fs = str(o, "fs"), fsg = groupMap("fsg"),
            vsrc = str(o, "vsrc"), vsg = groupMap("vsg"),
            hasScript = str(o, "script").isNotBlank()
        )
    }

    /* --- cache terenkripsi AES-256-GCM, kunci AndroidKeyStore --- */
    private fun cacheKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry("ym-fxpack", null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder("ym-fxpack", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun writeCache(ctx: Context, cat: String, body: String) =
        writeCacheBytes(ctx, cat, body.toByteArray(Charsets.UTF_8))

    private fun writeCacheBytes(ctx: Context, cat: String, body: ByteArray) {
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, cacheKey())
            val enc = cipher.doFinal(body)
            val f = cacheFile(ctx, cat)
            f.parentFile?.mkdirs()
            f.outputStream().use { out ->
                out.write(cipher.iv.size)
                out.write(cipher.iv)
                out.write(enc)
            }
        }
    }

    private fun readCache(ctx: Context, cat: String): String? =
        readCacheBytes(ctx, cat)?.toString(Charsets.UTF_8)

    private fun readCacheBytes(ctx: Context, cat: String): ByteArray? = runCatching {
        val f = cacheFile(ctx, cat)
        if (!f.exists() || f.length() < 16) return null
        val bytes = f.readBytes()
        val ivLen = bytes[0].toInt() and 0xFF
        val iv = bytes.copyOfRange(1, 1 + ivLen)
        val enc = bytes.copyOfRange(1 + ivLen, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, cacheKey(), GCMParameterSpec(128, iv))
        cipher.doFinal(enc)
    }.getOrNull()
}
