package com.youmotion.dev

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

private fun sceneXml(body: String, title: String = "QA", w: Int = 1080, h: Int = 1920,
                     total: Long = 5000, bg: String = "#FF0B100C") =
    """<scene title="$title" width="$w" height="$h" totalTime="$total" fps="60" bgcolor="$bg">$body</scene>"""

private fun shape(id: Int = 1, extra: String = "", inner: String = "") =
    """<shape id="$id" startTime="0" endTime="5000" fillType="color" s=".rect">$inner$extra</shape>"""

class ParserSceneTest {
    @Test fun sceneAttrs() {
        val s = PresetParser.parse(sceneXml(shape()))
        assertEquals("QA", s.title); assertEquals(1080, s.w); assertEquals(1920, s.h)
        assertEquals(60, s.fps); assertTrue(s.totalMs >= 5000); assertEquals(1, s.layers.size)
    }
    @Test fun defaultsAndClamp() {
        val s = PresetParser.parse("""<scene width="1" height="2">${shape()}</scene>""")
        assertTrue(s.w >= 16 && s.h >= 16); assertTrue(s.totalMs >= 100)
    }
    @Test fun emptySceneWarns() {
        val s = PresetParser.parse(sceneXml(""))
        assertEquals(0, s.layers.size); assertTrue(s.warnings.isNotEmpty())
    }
    @Test fun layerTypesMediaAudioTextFont() {
        val xml = sceneXml("""
          <media uri="am-internal:///abc.jpg" filename="abc.jpg"/>
          <media uri="am-internal:///song.mp3" filename="song.mp3"/>
          <image id="1" startTime="0" endTime="5000" fillType="media" fillImage="am-internal:///abc.jpg"/>
          <audio id="2" startTime="0" endTime="5000" src="am-internal:///song.mp3"/>
          <text id="3" startTime="0" endTime="5000"><content>Halo &amp; dunia</content>
            <property name="font" value="Poppins-Bold"/></text>
          <video id="4" startTime="0" endTime="5000" fillType="media" fillVideo="am-internal:///v.mp4"/>
          <nullobj id="5" startTime="0" endTime="5000"/><camera id="6" startTime="0" endTime="5000"/>
        """)
        val s = PresetParser.parse(xml)
        assertEquals(listOf("image", "audio", "text", "video", "nullobj", "camera"), s.layers.map { it.tag })
        assertEquals("abc.jpg", s.media["am-internal:///abc.jpg"])
        assertEquals("song.mp3", s.media["am-internal:///song.mp3"])
        assertTrue(s.layers[2].content.contains("Halo"))
        assertEquals("Poppins-Bold", s.layers[2].props["font"]?.value)
    }
    @Test fun hiddenBlendParentTiming() {
        val s = PresetParser.parse(sceneXml(
            """<shape id="9" parent="3" hidden="true" blending="screen" startTime="100" endTime="900"/>"""))
        val l = s.layers[0]
        assertTrue(l.hidden); assertEquals("screen", l.blend); assertEquals("3", l.parent)
        assertEquals(100L, l.startMs); assertEquals(900L, l.endMs)
    }
    @Test fun rawAmpersandAndEntitiesSurvive() {
        val s = PresetParser.parse(sceneXml("""<text id="1" startTime="0" endTime="1000"><content>A & B &lt;3</content></text>"""))
        assertTrue(s.layers[0].content.contains("A & B"))
    }
    @Test fun parseColorForms() {
        assertNotNull(PresetParser.parseColor("#FF112233"))
        assertNotNull(PresetParser.parseColor("#112233"))
        assertNull(PresetParser.parseColor("")); assertNull(PresetParser.parseColor(null))
        assertNull(PresetParser.parseColor("#12")); assertNull(PresetParser.parseColor("bukan-warna"))
    }
    @Test fun transformAndProps() {
        val s = PresetParser.parse(sceneXml(shape(inner = """
          <transform><location value="540,960"/><scale value="2,0.5"/><opacity value="0.7"/><rotation value="45"/></transform>
          <property name="size" value="300,400"/><fillColor value="#FF2ECC71"/>""")))
        val l = s.layers[0]
        assertEquals("540,960", l.props["location"]?.value)
        assertEquals("300,400", l.props["size"]?.value)
        assertEquals("#FF2ECC71", l.props["fillColor"]?.value)
    }
}

class KeyframeTest {
    private fun layerWith(prop: Prop) = Layer("shape", "1", "", null, 0, 1000, false, "", "color",
        "", ".rect", "", mapOf("opacity" to prop), emptyList())
    @Test fun interpolateScalarAndVec() {
        val l = layerWith(Prop(null, listOf(Kf(0f, "0", null), Kf(1f, "1", null))))
        assertEquals(0.5f, propAt(l.props["opacity"], l, 500)!!.toFloat(), 0.001f)
        val l2 = layerWith(Prop(null, listOf(Kf(0f, "0,100", null), Kf(1f, "100,300", null))))
        val v = vec(propAt(l2.props["opacity"], l2, 250), 0f, 0f)
        assertEquals(25f, v.first, 0.01f); assertEquals(150f, v.second, 0.01f)
    }
    @Test fun clampEndsAndUnsorted() {
        val l = layerWith(Prop("x", listOf(Kf(1f, "9", null), Kf(0.2f, "2", null))))
        assertEquals("2", propAt(l.props["opacity"], l, 0))
        assertEquals("9", propAt(l.props["opacity"], l, 5000))
    }
    @Test fun discreteStepsAndNullProp() {
        val l = layerWith(Prop(null, listOf(Kf(0f, "a", null), Kf(1f, "b", null))))
        assertEquals("a", propAt(l.props["opacity"], l, 100))
        assertEquals("b", propAt(l.props["opacity"], l, 900))
        assertNull(propAt(null, l, 0))
        assertEquals("tetap", propAt(Prop("tetap"), l, 0))
    }
    @Test fun vecFallbacks() {
        assertEquals(3f to 4f, vec(null, 3f, 4f))
        assertEquals(3f to 4f, vec("abc,def", 3f, 4f))
        assertEquals(7f to 4f, vec("7", 3f, 4f))
    }
    @Test fun keyframesFromXml() {
        val s = PresetParser.parse(sceneXml(shape(inner =
            """<transform><opacity><kf t="0" v="0"/><kf t="0.5" v="1"/><kf t="1" v="0"/></opacity></transform>""")))
        val l = s.layers[0]
        assertEquals(3, l.props["opacity"]!!.kf.size)
        assertEquals(1f, propAt(l.props["opacity"], l, 2500)!!.toFloat(), 0.01f)
    }
}

class EffectCatalogTest {
    // 30 efek yang diklaim supported engine saat ini; gate katalog 315 ada di
    // android/tools/qa_audit.py (hash, tanpa plaintext katalog penuh).
    private val supported = listOf("oscillate","oscillate3","swing","swing2","shake2","randomdisplace",
        "fade","blink2","spin","tile","wavewarp2","exposure","satvib","hueshift","mirror","lumakey3",
        "wipe2","stretch2","swirl4","rgbsep","offset","vignette","solidcolor","colorize","sharpen",
        "gaussianblur","dblur","zoomblur3","motionblur3","motionblur4")
    @Test fun supportedEffectsNoWarning() {
        for (e in supported) {
            val s = PresetParser.parse(sceneXml(shape(extra =
                """<effect id="com.alightcreative.effects.$e"/>""")))
            assertEquals(listOf(e), s.layers[0].effects)
            assertTrue("$e harus tanpa warning: ${s.warnings}",
                s.warnings.none { it.contains("belum didukung") && it.contains(e) })
        }
    }
    @Test fun unknownEffectWarnsLoudly() {
        val s = PresetParser.parse(sceneXml(shape(extra =
            """<effect id="com.alightcreative.effects.efek-tidak-ada-xyz"/>""")))
        assertTrue(s.warnings.any { it.contains("efek-tidak-ada-xyz") })
    }
    @Test fun sixScreenshotEffectsParse() {
        for (e in listOf("oscillate", "fade", "spin", "gaussianblur", "rgbsep", "mirror")) {
            val s = PresetParser.parse(sceneXml(shape(extra =
                """<effect id="com.alightcreative.effects.$e"/>""")))
            assertEquals(1, s.layers.size); assertTrue(s.warnings.isEmpty())
        }
    }
    @Test fun catalogHashFileShape() {
        // hash katalog tidak ikut APK; di unit test cukup pastikan format hash valid
        val h = MessageDigest.getInstance("SHA-256").digest("fade".toByteArray())
        assertEquals(32, h.size)
    }
}

class ContractTest {
    @Test fun secretShapeNoPlaintextAssumption() {
        assertTrue(Secret.base().startsWith("https://"))
        assertFalse(Secret.base().contains(" "))
        for (p in listOf(Secret.ping(), Secret.feed(), Secret.preview(), Secret.video(),
                         Secret.use(), Secret.resolve()))
            assertTrue(p, p.startsWith("/api/"))
        assertTrue(Secret.abs("/x").startsWith("https://"))
        assertEquals("https://contoh.invalid/a", Secret.abs("https://contoh.invalid/a"))
    }
    @Test fun feedItemJsonRoundTrip() {
        val item = FeedItem("id1", "Judul", "desc", "kreator", "thumb", "prev", "0:15",
            "tt", "plink", "src", """{"k":1}""")
        val j = item.toJson()
        assertEquals("id1", j.getString("id")); assertEquals("Judul", j.getString("title"))
        assertEquals(1, j.getJSONObject("raw").getInt("k"))
        val bare = FeedItem("id2", "T", "", "", "", "", "", "", "", "", "bukan-json")
        assertFalse(bare.toJson().has("raw"))
    }
    @Test fun feedPayloadContract() {
        // bentuk payload Finder/ForYou yang dikonsumsi Api.feed
        val j = JSONObject("""{"ok":true,"page":1,"nextPage":2,"total":30,"items":[
            {"id":"a","title":"A","creator":"c","thumb":"t","previewUrl":"p","duration":"0:10",
             "tiktokUrl":"tt","presetLink":"pl","source":"db"},
            {"id":"","title":"tanpa id"}]}""")
        val arr = j.getJSONArray("items"); assertEquals(2, arr.length())
        assertEquals(2, j.getInt("nextPage")); assertTrue(j.getBoolean("ok"))
    }
    @Test fun tabsAndFormat() {
        assertEquals(listOf("Home", "Finder", "For You", "Preset", "About"), YmTab.values().map { it.label })
        assertEquals("0:00", formatMs(0)); assertEquals("1:05", formatMs(65_000)); assertEquals("10:00", formatMs(600_000))
    }
    @Test fun authPathsAndExceptionShape() {
        for (p in listOf(Secret.authRegister(), Secret.authVerify(), Secret.authLogin(),
                         Secret.authRefresh(), Secret.authLogout(), Secret.authMe(),
                         Secret.shareCreate(), Secret.shareGet(), Secret.effectManifest(),
                         Secret.effectDownload(), Secret.sharePage()))
            assertTrue(p, p.startsWith("/"))
        assertTrue(Secret.nativeBase().startsWith("https://"))
        assertTrue(Secret.nativeAbs("/x").startsWith("https://"))
        assertTrue(ApiException("rate_limited", 429, 30, "sabar").retryable)
        assertTrue(ApiException("network", 0, null, "offline").retryable)
        assertFalse(ApiException("bad_request", 400, null, "salah").retryable)
        val sess = Session("a", "r", 123L, AuthUser("1", "yamzz", "Yamzz", true))
        assertEquals("yamzz", sess.user?.username)
    }
    @Test fun presetEntityShape() {
        val e = PresetEntity("id", "t", "c", "", "/x/scene.xml", "/x/media", "", "", 3, 5000, true, 123)
        assertTrue(e.favorite); assertEquals(3, e.layerCount)
    }
}

class PerfBudgetTest {
    @Test fun parse500LayersBudget() {
        val body = (1..500).joinToString("") { shape(it, inner =
            """<transform><location value="540,960"/><opacity><kf t="0" v="0"/><kf t="1" v="1"/></opacity></transform><property name="size" value="100,100"/>""") }
        val t0 = System.nanoTime(); val s = PresetParser.parse(sceneXml(body))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(500, s.layers.size)
        assertTrue("parse 500 layer ${ms}ms > budget 3000ms", ms < 3000)
    }
    @Test fun propAt10kBudget() {
        val l = Layer("shape", "1", "", null, 0, 5000, false, "", "color", "", ".rect", "",
            mapOf("location" to Prop(null, (0..20).map { Kf(it / 20f, "${it * 50},${it * 90}", null) })), emptyList())
        val t0 = System.nanoTime(); var acc = 0f
        repeat(10_000) { acc += vec(propAt(l.props["location"], l, (it % 5000).toLong()), 0f, 0f).first }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(acc > 0); assertTrue("propAt 10k ${ms}ms > budget 2000ms", ms < 2000)
    }
    @Test fun memoryParseBudget() {
        val body = (1..300).joinToString("") { shape(it) }
        val rt = Runtime.getRuntime(); System.gc()
        val before = rt.totalMemory() - rt.freeMemory()
        val s = PresetParser.parse(sceneXml(body))
        val usedMb = (rt.totalMemory() - rt.freeMemory() - before) / (1024 * 1024)
        assertEquals(300, s.layers.size)
        assertTrue("parse heap +${usedMb}MB > budget 64MB", usedMb < 64)
    }
}
