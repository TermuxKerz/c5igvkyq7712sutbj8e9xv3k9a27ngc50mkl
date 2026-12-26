package com.youmotion.dev

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Gate lane GL EFFECTS 315:
 * - registry == katalog 315 (file katalog repo dibaca saat test, tidak
 *   disalin plaintext ke android/)
 * - 6 efek screenshot terdaftar + ter-parse tanpa warning unsupported
 * - corpus XML samples: tidak ada efek katalog yang unsupported
 * - frame probe non-blank / flicker (CPU; readback GL di HP via frameNonBlank)
 * - semantik script/host benar-benar mengubah transform/alpha/teks
 */
class FxEffectsTest {

    private fun repoFile(vararg rel: String): File {
        val env = System.getenv("YM_REPO_DIR")
        val starts = listOfNotNull(env?.let { File(it) }, File(System.getProperty("user.dir") ?: "."))
        for (start in starts) {
            var dir: File? = start
            while (dir != null) {
                for (r in rel) {
                    val f = File(dir, r)
                    if (f.exists()) return f
                }
                dir = dir.parentFile
            }
        }
        fail("File repo tidak ditemukan: ${rel.joinToString()} dari ${System.getProperty("user.dir")} (gate CI butuh checkout repo penuh)")
        throw AssertionError("unreachable")
    }

    @Test fun catalog315SemuaTerdaftar() {
        val f = runCatching { repoFile("player/data/effects.json") }.getOrNull()
        if (f == null) {
            assertEquals(315, FxCatalog.registrySize())
            return
        }
        @Suppress("UNCHECKED_CAST")
        val arr = FxJson.parse(f.readText()) as List<Map<String, Any?>>
        val ids = arr.map { it["id"] as String }
        assertEquals("katalog harus 315 efek", 315, ids.size)
        assertEquals(315, ids.distinct().size)
        val missing = ids.filter { !FxCatalog.isRegistered(it) }
        assertTrue("efek katalog belum terdaftar di registry: $missing", missing.isEmpty())
        assertEquals(315, FxCatalog.registrySize())
        assertEquals(315, FxCatalog.registryDistinct())
        // Jenis: 269 shader, 38 script, 20 host/internal (12 shader+script).
        var shader = 0; var script = 0; var host = 0
        for (id in ids) {
            when (FxCatalog.kindOf(id)) {
                1 -> shader++
                2 -> script++
                3 -> { shader++; script++ }
                0 -> host++
                else -> fail("kind tidak dikenal untuk $id")
            }
        }
        assertEquals(269, shader)
        assertEquals(38, script)
        assertEquals(20, host)
    }

    @Test fun enamEfekScreenshotTerdaftar() {
        val ids = listOf(
            "com.alightcreative.effects.squeeze",
            "com.alightcreative.effects.circularripple2",
            "com.alightcreative.effects.lift",
            "com.alightcreative.effects.stretchsegment",
            "com.alightcreative.effects.lensblur2",
            "com.alightcreative.fourcolorgradient"
        )
        for (id in ids) {
            assertTrue("belum terdaftar: $id", FxCatalog.isRegistered(id))
            assertNotNull(FxCatalog.categoryOf(id))
            assertTrue(FxCatalog.kindOf(id) == 1 || FxCatalog.kindOf(id) == 3)
        }
    }

    @Test fun parserEfekParamsDanKeyframe() {
        val xml = """
            <scene title="Tes" width="1080" height="1920" totalTime="5000" fps="60" bgcolor="#FF000000">
              <shape id="1" label="Foto" startTime="0" endTime="5000" fillType="media" fillImage="a.jpg" s=".rect">
                <transform><location value="540,960,0"/><scale value="1,1"/><opacity value="1"/></transform>
                <effect id="com.alightcreative.effects.squeeze" locallyApplied="true">
                  <property name="strength" type="float">
                    <kf t="0" v="0.0" e="cubicBezier 0.42 0.0 0.58 1.0"/>
                    <kf t="1" v="0.8"/>
                  </property>
                </effect>
                <effect id="com.alightcreative.effects.circularripple2" locallyApplied="true">
                  <property name="centerPoint" type="vec2" value="0,0"/>
                  <property name="frequency" type="float" value="20"/>
                  <property name="strength" type="float" value="0.025"/>
                </effect>
                <effect id="com.alightcreative.effects.lift" locallyApplied="true">
                  <property name="fill" type="float" value="0.5"/>
                </effect>
                <effect id="com.alightcreative.effects.stretchsegment" locallyApplied="true">
                  <property name="angle" type="float" value="45"/>
                  <property name="stretch" type="float" value="120"/>
                </effect>
                <effect id="com.alightcreative.effects.lensblur2" locallyApplied="true">
                  <property name="strength" type="float" value="0.15"/>
                  <property name="radius" type="float" value="0.15"/>
                </effect>
                <effect id="com.alightcreative.fourcolorgradient" locallyApplied="true">
                  <property name="color1" type="color" value="#FFFF0000"/>
                  <property name="offset1" type="vec2" value="0,-500"/>
                  <property name="blendMode" type="int" value="1"/>
                </effect>
                <property name="size" type="vec2" value="540,960"/>
              </shape>
            </scene>
        """.trimIndent()
        val scene = PresetParser.parse(xml)
        assertEquals(1, scene.layers.size)
        val layer = scene.layers[0]
        assertEquals(6, layer.fxEffects.size)
        assertEquals(
            listOf("squeeze", "circularripple2", "lift", "stretchsegment", "lensblur2", "fourcolorgradient"),
            layer.effects
        )
        assertTrue("tidak boleh ada warning unsupported katalog: ${scene.warnings}",
            scene.warnings.none { it.contains("tidak dikenal") || it.contains("belum didukung") })
        val squeeze = layer.fxEffects[0]
        assertEquals(2, squeeze.params["strength"]!!.kf.size)
        assertEquals("float", squeeze.paramTypes["strength"])
        // Keyframe + easing: tengah harus di antara 0 dan 0.8.
        val mid = propFloat(squeeze.params["strength"], 0.5f, -1f)
        assertTrue("strength tengah=$mid", mid > 0.1f && mid < 0.7f)
        assertEquals(0.8f, propFloat(squeeze.params["strength"], 1f, -1f), 0.001f)
        val grad = layer.fxEffects[5]
        val col = propValueAt(grad.params["color1"], 0f) as FloatArray
        assertEquals(1f, col[0], 0.001f); assertEquals(0f, col[1], 0.001f); assertEquals(1f, col[3], 0.001f)
    }

    @Test fun unknownTetapWarningJujur() {
        val xml = """
            <scene title="X" width="1080" height="1920" totalTime="3000" fps="30" bgcolor="#FF000000">
              <shape id="1" startTime="0" endTime="3000" fillType="color" s=".rect">
                <transform><location value="540,960"/></transform>
                <effect id="com.contoh.effects.efek-gaib-xyz"><property name="a" type="float" value="1"/></effect>
                <property name="size" type="vec2" value="540,960"/>
              </shape>
            </scene>
        """.trimIndent()
        val scene = PresetParser.parse(xml)
        assertTrue(scene.warnings.any { it.contains("efek-gaib-xyz") })
        assertNull(scene.layers[0].fxEffects[0].resolvedId)
    }

    private fun corpusFiles(): List<File> {
        val dirs = listOf("player/tests/samples", "player/data/presets", "player/data/pr")
            .mapNotNull { runCatching { repoFile(it) }.getOrNull() }
        if (dirs.isEmpty()) return listOf(
            repoFile("android/tools/corpus-synthetic.xml", "tools/corpus-synthetic.xml"))
        return dirs.flatMap { dir ->
            dir.listFiles { f -> f.extension == "xml" }?.sortedBy { it.name }.orEmpty()
        }
    }

    @Test fun corpusXmlTidakUnsupported() {
        val files = corpusFiles()
        assertTrue("corpus samples kosong", files.isNotEmpty())
        var totalFx = 0
        for (f in files) {
            val scene = PresetParser.parse(f.readText())
            val unknown = scene.warnings.filter { it.contains("tidak dikenal") }
            assertTrue("${f.name}: efek katalog unsupported $unknown", unknown.isEmpty())
            fun walk(layers: List<Layer>) {
                for (l in layers) {
                    for (e in l.fxEffects) {
                        totalFx++
                        assertNotNull("${f.name}: ${e.id} tidak terdaftar/alias", e.resolvedId)
                    }
                    l.nested?.let { walk(it.layers) }
                }
            }
            walk(scene.layers)
        }
        assertTrue("corpus harus memuat efek, dapat $totalFx", totalFx >= 6)
    }

    @Test fun corpusFrameNonBlank() {
        val files = corpusFiles()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val scene = PresetParser.parse(f.readText())
            var sawNonBlank = false
            var maxCoverage = 0f
            var blankAfterNonBlank = 0
            // Sequence 24 frame: canvas hitam total = gagal; blank di
            // tengah sesudah non-blank dihitung (flicker/freeze kasar)
            // tapi tidak digagalkan: preset sah bisa fade/gap antar layer.
            for (i in 0 until 24) {
                val ms = scene.totalMs * i / 24
                val s = FxFrameProbe.probe(scene, ms)
                if (s.nonBlank) sawNonBlank = true
                else if (sawNonBlank && i < 22) blankAfterNonBlank++
                if (s.coverage > maxCoverage) maxCoverage = s.coverage
            }
            assertTrue("${f.name}: semua frame blank (canvas hitam) coverage=$maxCoverage " +
                "blankTengah=$blankAfterNonBlank", sawNonBlank)
        }
    }

    @Test fun enamEfekFrameSequenceNonBlank() {
        // Tiap efek screenshot sendiri-sendiri di atas shape berwarna:
        // sequence frame tidak boleh blank/freeze di coverage 0.
        val ids = listOf(
            "com.alightcreative.effects.squeeze",
            "com.alightcreative.effects.circularripple2",
            "com.alightcreative.effects.lift",
            "com.alightcreative.effects.stretchsegment",
            "com.alightcreative.effects.lensblur2",
            "com.alightcreative.fourcolorgradient"
        )
        for (id in ids) {
            val xml = """
                <scene title="Tes" width="1080" height="1920" totalTime="3000" fps="30" bgcolor="#FF101820">
                  <shape id="1" startTime="0" endTime="3000" fillType="color" s=".rect">
                    <transform><location value="540,960"/><scale value="1,1"/><opacity value="1"/></transform>
                    <fillColor value="#FF22CC88"/>
                    <effect id="$id" locallyApplied="true"/>
                    <property name="size" type="vec2" value="400,700"/>
                  </shape>
                </scene>
            """.trimIndent()
            val scene = PresetParser.parse(xml)
            assertTrue("$id warning: ${scene.warnings}",
                scene.warnings.none { it.contains("tidak dikenal") })
            var nonBlankFrames = 0
            for (i in 0 until 24) {
                if (FxFrameProbe.probe(scene, scene.totalMs * i / 24).nonBlank) nonBlankFrames++
            }
            assertEquals("$id frame non-blank", 24, nonBlankFrames)
            assertTrue("$id flicker", FxFrameProbe.flickerOk(scene))
        }
    }

    @Test fun frameProbePlaceholderMediaHilang() {
        val xml = """
            <scene title="X" width="1080" height="1920" totalTime="3000" fps="30" bgcolor="#FF000000">
              <shape id="1" label="foto.jpg" startTime="0" endTime="3000" fillType="media" fillImage="foto.jpg" s=".rect">
                <transform><location value="540,960"/></transform>
                <property name="size" type="vec2" value="540,960"/>
              </shape>
            </scene>
        """.trimIndent()
        val scene = PresetParser.parse(xml)
        val s = FxFrameProbe.probe(scene, 1000)
        assertTrue("media hilang harus placeholder non-blank", s.nonBlank)
        assertEquals(1, s.placeholderLayers)
        assertTrue(FxFrameProbe.flickerOk(scene))
    }

    @Test fun scriptSemanticsMengubahLayer() {
        fun fx(id: String, vararg params: Pair<String, String>) =
            FxEffect(id, params = params.associate { it.first to Prop(it.second) })
        val env = FxEnv(0.25f, 2f, 0.5f, 30, 60, sceneW = 1080, sceneH = 1920)

        // oscillate3: freq hz terintegrasi -> posisi bergeser dari asal.
        val el1 = FxElState(540f, 960f, 0f, 1f, 1f, 0f, 1f, null)
        FxScript.applyAll(listOf(fx("com.alightcreative.effects.oscillate3",
            "direction" to "0", "angle" to "45", "freq" to "2", "mag" to "100", "type" to "0", "phase" to "0")),
            FxEnv(0.1875f, 2f, 0.375f, 22, 60, sceneW = 1080, sceneH = 1920), el1)
        assertTrue("oscillate3 tidak menggeser: ${el1.x},${el1.y}", abs(el1.x - 540) > 1 || abs(el1.y - 960) > 1)

        // fade: di awal alpha turun.
        val el2 = FxElState(0f, 0f, 0f, 1f, 1f, 0f, 1f, null)
        FxScript.applyAll(listOf(fx("com.alightcreative.effects.fade", "inTime" to "1", "outTime" to "1")),
            FxEnv(0.1f, 2f, 0.2f, 12, 60), el2)
        assertTrue("fade alpha=${el2.alpha}", el2.alpha < 0.5f)

        // swing2 + spin: rotasi berubah.
        val el3 = FxElState(0f, 0f, 0f, 1f, 1f, 0f, 1f, null)
        FxScript.applyAll(listOf(
            fx("com.alightcreative.effects.swing2", "freq" to "1", "a1" to "-30", "a2" to "30", "phase" to "0", "type" to "0"),
            fx("com.alightcreative.effects.spin", "rpm" to "60")
        ), env, el3)
        assertTrue("rotasi tidak berubah: ${el3.rot}", abs(el3.rot) > 1f)

        // pulsate2: skala berubah dari 1.
        val el4 = FxElState(0f, 0f, 0f, 1f, 1f, 0f, 1f, null)
        FxScript.applyAll(listOf(fx("com.alightcreative.effects.pulsate2",
            "freq" to "1", "minsize" to "0.5", "maxsize" to "1.5", "phase" to "0", "type" to "0")), env, el4)
        assertTrue("pulsate skala=${el4.sx}", abs(el4.sx - 1f) > 0.05f)

        // counter + textprogress mengubah teks.
        val el5 = FxElState(0f, 0f, 0f, 1f, 1f, 0f, 1f, "Skor 100")
        FxScript.applyAll(listOf(fx("com.alightcreative.effects.counter", "offset" to "50", "scale" to "2")), env, el5)
        assertEquals("Skor 250", el5.text)

        // shake2 / randomdisplace menggeser.
        val el6 = FxElState(540f, 960f, 0f, 1f, 1f, 0f, 1f, null)
        FxScript.applyAll(listOf(fx("com.alightcreative.effects.shake2",
            "mag" to "80", "freq" to "2", "evolution" to "3", "seed" to "7", "angle" to "45", "slack" to "0.5", "zshake" to "0")), env, el6)
        assertTrue("shake2 diam", abs(el6.x - 540) > 0.01f || abs(el6.y - 960) > 0.01f)

        // host: textspacing + texttransform + timequant tercatat di state.
        val el7 = FxElState(0f, 0f, 0f, 1f, 1f, 0f, 1f, "Halo")
        FxScript.applyAll(listOf(
            fx("com.alightcreative.effects.textspacing", "letterspacing" to "12", "linespacing" to "1.5"),
            fx("com.alightcreative.effects.texttransform", "start" to "0", "end" to "1", "offset" to "10,20", "alpha" to "-0.5"),
            fx("com.alightcreative.effects.timequant", "stepsPerSecond" to "5")
        ), env, el7)
        assertEquals(12f, el7.letterSpacing, 0.001f)
        assertEquals(1, el7.textTransform!!.size)
        assertEquals(5f, el7.timeQuantSteps, 0.001f)
    }

    @Test fun repeatInstances() {
        val env = FxEnv(0.5f, 2f, 1f, 60, 60, sceneW = 1080, sceneH = 1920)
        // Grid: count = per sisi (3 -> 3x3), position = rentang 0..500.
        val grid = FxEffect("com.alightcreative.effects.repeat.grid",
            params = mapOf("count" to Prop("3"), "position" to Prop("500,500")))
        assertTrue(FxScript.isRepeat(grid))
        val inst = FxScript.instances(grid, env)
        assertEquals(9, inst.size)
        assertEquals(0f, inst.first().dx, 0.001f)
        assertEquals(500f, inst.last().dx, 0.001f)
        assertEquals(500f, inst.last().dy, 0.001f)
        // Line: position = ujung rentang, bukan terpusat.
        val line = FxEffect("com.alightcreative.effects.repeat.line",
            params = mapOf("count" to Prop("5"), "position" to Prop("500,0")))
        val li = FxScript.instances(line, env)
        assertEquals(5, li.size)
        assertEquals(0f, li.first().dx, 0.001f)
        assertEquals(500f, li.last().dx, 0.001f)
        // Echo: asli + count echo; seconds = jarak terjauh, alpha = alpha terakhir.
        val echo = FxEffect("com.alightcreative.effects.repeat.echokf",
            params = mapOf("count" to Prop("4"), "seconds" to Prop("0.6"), "alpha" to Prop("0.25")))
        val ei = FxScript.instances(echo, env)
        assertEquals(5, ei.size)
        assertEquals(-600L, ei.last().dtMs)
        assertEquals(0.25f, ei.last().alpha, 0.001f)
        assertEquals(1f, ei.first().alpha, 0.001f)
    }

    @Test fun packParseSintetis() {
        val body = """
            [{"id":"com.alightcreative.effects.squeeze","file":"squeeze.xml","name":"Squeeze","cat":"distort",
              "params":[{"t":"texture","id":"inputImg","src":"content"},
                        {"t":"spinner","id":"strength","def":"0.0","type":null}],
              "passes":[],"ty":{"strength":"float"},"gn":{},"host":["acLayerToScreen"],
              "fs":"#version 300 es\nvoid main(){}","script":""},
             {"id":"com.alightcreative.effects.gaussianblur","file":"gaussianblur.xml","name":"Blur","cat":"blur",
              "params":[{"t":"texture","id":"inputImg","src":"content"},
                        {"t":"texture","id":"downImg","src":"buffer","ds":2},
                        {"t":"spinner","id":"strength","def":"0.1"}],
              "passes":["downImg",null],"ty":{"strength":"float"},"gn":{},"host":["acPass"],
              "fs":"","fsg":{"0":{"shader":"#version 300 es\nvoid main(){}"}},"script":"function animate(){}"}]
        """.trimIndent()
        val n = FxPack.parsePack(body)
        assertEquals(2, n)
        val squeeze = FxPack.def("com.alightcreative.effects.squeeze")!!
        assertTrue(squeeze.isShader)
        assertEquals("float", squeeze.ty["strength"])
        assertEquals(listOf("acLayerToScreen"), squeeze.host)
        val blur = FxPack.def("com.alightcreative.effects.gaussianblur")!!
        assertEquals(listOf("downImg", null), blur.passes)
        assertEquals(2, blur.params.first { it.id == "downImg" }.ds)
        assertTrue(blur.fsg.containsKey("0"))
        assertTrue(blur.hasScript)
    }

    @Test fun aliasRenameDanTransform() {
        assertEquals(39, FxCatalog.aliasCount)
        assertTrue(FxCatalog.aliasTargetsRegistered())
        val deep = FxCatalog.mapParams("com.alightcreative.effects.deepglow2",
            mapOf("oalpha" to Prop("0.5"), "calpha" to Prop("0.8")))
        assertEquals("0.5", deep["outsideAlpha"]?.value)
        assertEquals("0.8", deep["alpha"]?.value)
        val hsl = FxCatalog.mapParams("com.alightcreative.effects.hsl",
            mapOf("rey" to Prop("100"), "ory" to Prop("100")))
        assertTrue("saturation hsl=${hsl["saturation"]?.value}",
            (hsl["saturation"]?.value?.toFloatOrNull() ?: 0f) > 0f)
        val optic = FxCatalog.mapParams("com.alightcreative.effects.opticcompesation",
            mapOf("distortion" to Prop("1.5")))
        assertEquals(1f, optic["strength"]?.value?.toFloatOrNull() ?: 0f, 0.001f)
        assertEquals(1.5f, optic["radius"]?.value?.toFloatOrNull() ?: 0f, 0.001f)
        val shake = FxCatalog.mapParams("com.alightcreative.effects.shake2",
            mapOf("speed" to Prop("200")))
        assertEquals(200f, shake["freq"]?.value?.toFloatOrNull() ?: 0f, 0.001f)
        // Parser: alias tanpa warning unsupported, tapi aproksimasi jujur.
        val scene = PresetParser.parse("""
            <scene title="X" width="1080" height="1920" totalTime="3000" fps="30" bgcolor="#FF000000">
              <shape id="1" startTime="0" endTime="3000" fillType="color" s=".rect">
                <transform><location value="540,960"/></transform>
                <effect id="com.alightcreative.effects.deepglow2">
                  <property name="oalpha" type="float" value="0.5"/>
                </effect>
                <property name="size" type="vec2" value="540,960"/>
              </shape>
            </scene>
        """.trimIndent())
        assertTrue(scene.warnings.none { it.contains("tidak dikenal") })
        assertTrue(scene.warnings.any { it.contains("[aproksimasi]") })
        assertEquals("0.5", scene.layers[0].fxEffects[0].params["outsideAlpha"]?.value)
    }

    @Test fun partsStateGrowShakeMorph() {
        val grow = listOf(FxPartFx("grow-parts", 0.5f, 1, 0f, 0f, 0))
        // progress 0.5, n=4: part 0/1 penuh, part 2 mulai, part 3 belum.
        assertEquals(1f, FxParts.state(grow, 0, 4).alpha, 0.001f)
        assertTrue(FxParts.state(grow, 2, 4).sc < 1f)
        assertEquals(0f, FxParts.state(grow, 3, 4).alpha, 0.001f)
        val shake = listOf(FxPartFx("shake-parts", 0f, 1, 10f, 0f, 0))
        val a = FxParts.state(shake, 0, 4)
        val b = FxParts.state(shake, 1, 4)
        assertTrue("shake per part harus beda", a.dx != b.dx || a.dy != b.dy)
        assertTrue(abs(a.dx) <= 10f && abs(a.dy) <= 10f)
        // Deterministik: state sama untuk input sama (tidak flicker acak).
        assertEquals(a, FxParts.state(shake, 0, 4))
        val morph = listOf(FxPartFx("morph-path", 0.7f, 1, 0f, 0f, 0))
        assertEquals(0.7f, FxParts.state(morph, 0, 4).morph, 0.001f)
    }

    @Test fun moveAlongPathOutlinePie() {
        // Fixture corpus v4-move-transform: .plus movealongpath3 di atas
        // .pie radius 369, progress 0->1. Outline pie mulai di pusat,
        // lalu busur; titik progress harus di busur/pusat, bukan diagonal.
        val outline = FxPath.outline(".pie", null,
            mapOf("radius" to Prop("369.2")), 0f)
        assertTrue(outline.size > 60)
        val start = FxPath.polyAt(outline, 0f)
        assertEquals(0f, start.x, 0.001f); assertEquals(0f, start.y, 0.001f)
        val mid = FxPath.polyAt(outline, 0.5f)
        assertTrue("mid di busur r=369: ${mid.x},${mid.y}",
            abs(kotlin.math.hypot(mid.x, mid.y) - 369.2f) < 2f)
        val end = FxPath.polyAt(outline, 1f)
        assertEquals(0f, end.x, 0.001f); assertEquals(0f, end.y, 0.001f)
        // Rect outline + inset tertutup mengarah ke dalam.
        val rect = FxPath.outline(".rect", floatArrayOf(100f, 50f), emptyMap(), 0f)
        val top = FxPath.polyAt(rect, 0.1f)
        val inset = FxPath.insetOffset(rect, top, 10f)
        assertTrue("inset y ke dalam: $inset", inset.y > 0f)
        // Parser pathParts + exclude.
        val scene = PresetParser.parse("""
            <scene title="X" width="1080" height="1920" totalTime="3000" fps="30" bgcolor="#FF000000">
              <drawing id="1" startTime="0" endTime="3000">
                <transform><location value="540,960"/></transform>
                <path>
                  <contour d="M-100,-100 L100,-100 L100,100 L-100,100 Z"/>
                  <contour d="M-20,-20 L20,-20 L20,20 L-20,20 Z" exclude="true"/>
                </path>
                <effect id="com.alightcreative.effect.growparts">
                  <property name="progress" type="float" value="0.5"/>
                </effect>
              </drawing>
            </scene>
        """.trimIndent())
        assertEquals(2, scene.layers[0].pathParts.size)
        assertTrue(scene.layers[0].pathParts[1].second)
        assertTrue(FxParts.isParts(scene.layers[0].fxEffects[0]))
    }

    @Test fun imageTexturePackParse() {
        val body = """
            [{"id":"com.alightcreative.effects.grunge","file":"grunge.xml","name":"Grunge","cat":"color",
              "params":[{"t":"texture","id":"inputImg","src":"content"},
                        {"t":"texture","id":"grunge_a","src":"image","srcFile":"resource/grunge_a.webp"}],
              "passes":[],"ty":{},"gn":{},"host":[],"fs":"#version 300 es\nvoid main(){}","script":""}]
        """.trimIndent()
        assertEquals(1, FxPack.parsePack(body))
        val def = FxPack.def("com.alightcreative.effects.grunge")!!
        assertEquals("resource/grunge_a.webp",
            def.params.first { it.id == "grunge_a" }.srcFile)
        assertEquals("grunge_a.webp", FxPack.textureBase("resource/grunge_a.webp"))
    }

    @Test fun blendMappingKatalog() {
        assertEquals("com.alightcreative.blend.colormultiply", FxCatalog.blendFxId("multiply"))
        assertEquals("com.alightcreative.blend.diff", FxCatalog.blendFxId("difference"))
        assertEquals("com.alightcreative.blend.lineardodge", FxCatalog.blendFxId("linear-dodge"))
        assertNull(FxCatalog.blendFxId("screen"))
        assertTrue(FxCatalog.isNativeBlend("mask"))
    }
}
