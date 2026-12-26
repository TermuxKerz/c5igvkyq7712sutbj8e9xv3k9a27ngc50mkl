package com.youmotion.dev

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExportPanelUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun scene() = PresetParser.parse(
        """<scene title="Export QA" width="720" height="1280" totalTime="4000" fps="30" bgcolor="#FF0B100C">
           <shape id="1" startTime="0" endTime="4000" fillType="color" s=".rect">
             <transform><location value="360,640"/><opacity value="1"/></transform>
             <property name="size" value="300,300"/><fillColor value="#FF2ECC71"/></shape>
           </scene>"""
    )

    @Test fun exportPanelShowsExactSettings() {
        val preset = PresetEntity(
            "qa", "Export QA", "", "", "/tmp/scene.xml", "/tmp/media",
            "", "", 1, 4000, false, 0
        )
        compose.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            YmExportPanel(
                scene = scene(), preset = preset,
                resolution = "720", onResolution = {},
                fps = 30, onFps = {},
                bitrate = 12, onBitrate = {},
                audioTrackCount = 0, audioMissing = emptyList(),
                exporting = false, percent = 0, phase = "",
                error = null, summary = null,
                resultFile = null, resultUri = null,
                onExport = {}, onCancel = {}, toast = {}
            )
            }
        }
        compose.onNodeWithText("Export MP4 lokal").assertIsDisplayed()
        compose.onNodeWithText("Ukuran hasil: 720×1280 (asli scene 720×1280)")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Export MP4").performScrollTo().assertIsDisplayed()
    }

    @Test fun exportPanelProgressAndCancel() {
        val preset = PresetEntity(
            "qa", "Export QA", "", "", "/tmp/scene.xml", "/tmp/media",
            "", "", 1, 4000, false, 0
        )
        var cancelled = false
        compose.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            YmExportPanel(
                scene = scene(), preset = preset,
                resolution = "720", onResolution = {},
                fps = 30, onFps = {},
                bitrate = 12, onBitrate = {},
                audioTrackCount = 1, audioMissing = emptyList(),
                exporting = true, percent = 42, phase = "Mengencode frame 50/120",
                error = null, summary = null,
                resultFile = null, resultUri = null,
                onExport = {}, onCancel = { cancelled = true }, toast = {}
            )
            }
        }
        compose.onNodeWithText("Mengencode frame 50/120 · 42%")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Batalkan Export").performScrollTo().performClick()
        assertTrue(cancelled)
    }

    @Test fun editorOpensExportPanel() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(ctx.cacheDir, "qa-editor").apply { mkdirs() }
        val xml = File(dir, "scene.xml").apply {
            writeText(
                """<scene title="Editor QA" width="540" height="960" totalTime="4000" fps="30" bgcolor="#FF0B100C">
                   <shape id="1" startTime="0" endTime="4000" fillType="color" s=".rect">
                     <transform><location value="270,480"/><opacity value="1"/></transform>
                     <property name="size" value="200,300"/><fillColor value="#FF2ECC71"/></shape>
                   <text id="2" startTime="0" endTime="4000"><content>Halo QA</content></text>
                   </scene>"""
            )
        }
        val mediaDir = File(dir, "media").apply { mkdirs() }
        val preset = PresetEntity(
            "qa-editor", "Editor QA", "", "", xml.absolutePath, mediaDir.absolutePath,
            "", "", 2, 4000, false, 0
        )
        compose.setContent { YmPlayerScreen(preset, onBack = {}, toast = {}, onDebug = {}) }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Editor QA").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("Export")[0].performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Export MP4 lokal").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Export MP4 lokal").assertIsDisplayed()
    }

    @Test fun debugLogScreenRenders() {
        YmLog.add(YmLogCat.Export, "Export dimulai", "Preset QA", "OK", null, "720x1280")
        compose.setContent { YmDebugLogScreen(onBack = {}, toast = {}) }
        compose.onNodeWithText("Debug Log").assertIsDisplayed()
        compose.onNodeWithText("Salin Log").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
class OffscreenExportFrameTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun offscreenFrameAndRealMp4() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        lateinit var view: GlPlayerView
        compose.setContent {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { c -> GlPlayerView(c).also { view = it } },
                modifier = androidx.compose.ui.Modifier.fillMaxSize()
            )
        }
        val scene = PresetParser.parse(
            """<scene title="Offscreen QA" width="360" height="640" totalTime="2000" fps="30" bgcolor="#FF0B100C">
               <shape id="1" startTime="0" endTime="2000" fillType="color" s=".rect">
                 <transform><location value="180,320"/>
                   <opacity><kf t="0" v="0.3"/><kf t="1" v="1"/></opacity></transform>
                 <property name="size" value="240,360"/><fillColor value="#FF2ECC71"/></shape>
               </scene>"""
        )
        compose.runOnIdle { view.scene = scene; view.timeMs = 1000 }
        compose.waitForIdle()
        Thread.sleep(600)

        // Frame offscreen pada ukuran export persis, bukan tangkapan layar.
        val target = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        assertTrue(
            "renderFrameOffscreen gagal",
            view.renderFrameOffscreen(1000, target)
        )
        var nonDark = 0
        var total = 0
        var y = 0
        while (y < target.height) {
            var x = 0
            while (x < target.width) {
                val p = target.getPixel(x, y)
                val lum = (android.graphics.Color.red(p) +
                    android.graphics.Color.green(p) +
                    android.graphics.Color.blue(p)) / 3
                if (lum > 40) nonDark++
                total++
                x += 4
            }
            y += 4
        }
        assertTrue("frame offscreen hitam (nonDark=$nonDark/$total)", nonDark > total / 20)

        // Export MediaCodec nyata ukuran kecil; lewati jujur bila encoder
        // perangkat/emulator memang tidak mendukung setting persis ini.
        val out = File(ctx.cacheDir, "exports/qa-offscreen.mp4")
        val settings = ExportSettings(
            outputFile = out, width = 360, height = 640, fps = 15,
            durationMs = 1000, videoBitrate = 2_000_000
        )
        val support = ExportEngine().checkSupport(settings)
        assumeTrue(
            "encoder tidak mendukung 360x640@15: ${support.problems}",
            support.supported
        )
        view.setExportMode(true)
        try {
            val result = ExportEngine().export(
                settings,
                ExportFrameSource { ms, bmp -> view.renderFrameOffscreen(ms, bmp) }
            )
            assertTrue("export gagal: $result", result is ExportResult.Success)
            val success = result as ExportResult.Success
            assertTrue(success.file.isFile && success.bytes > 0)
            assertTrue(success.framesWritten > 0)
            // Header MP4: box ftyp di offset 4.
            val head = success.file.inputStream().use { it.readBytes().take(12) }
            assertEquals("ftyp", String(head.drop(4).take(4).toByteArray(), Charsets.US_ASCII))
        } finally {
            compose.runOnIdle { view.setExportMode(false) }
        }
    }
}
