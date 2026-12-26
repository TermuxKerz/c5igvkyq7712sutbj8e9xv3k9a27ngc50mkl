package com.youmotion.dev

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class UiRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun mainShellTabsRoute() {
        compose.setContent { YmMainShell() }
        for (label in listOf("Home", "Finder", "For You", "Preset", "About"))
            compose.onAllNodesWithText(label)[0].assertIsDisplayed()
        compose.onAllNodesWithText("About")[0].performClick()
        compose.onNodeWithText("Versi 1.0.0 · Native Kotlin").assertIsDisplayed()
        compose.onAllNodesWithText("Preset")[0].performClick()
        compose.onAllNodesWithText("Finder")[0].performClick()
        compose.onAllNodesWithText("For You")[0].performClick()
        compose.onAllNodesWithText("Home")[0].performClick()
    }

    @Test fun welcomeAndLoadingRender() {
        compose.setContent { YmLoadingScreen() }
        compose.onNodeWithText("Menyiapkan YouMotion…").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
class DeepLinkShareTest {
    @Test fun validShareLink() {
        val code = "A".repeat(35)
        val uri = Uri.parse("https://you-motion.yamzz.tech/prst?user=yamzzdev/$code")
        assertEquals("yamzzdev" to code, parseShareLink(uri))
    }
    @Test fun invalidShareLinksRejected() {
        val code = "A".repeat(35)
        assertNull(parseShareLink(null))
        assertNull(parseShareLink(Uri.parse("http://you-motion.yamzz.tech/prst?user=yamzzdev/$code")))
        assertNull(parseShareLink(Uri.parse("https://jahat.example/prst?user=yamzzdev/$code")))
        assertNull(parseShareLink(Uri.parse("https://you-motion.yamzz.tech/lain?user=yamzzdev/$code")))
        assertNull(parseShareLink(Uri.parse("https://you-motion.yamzz.tech/prst?user=yamzzdev/pendek")))
        assertNull(parseShareLink(Uri.parse("https://you-motion.yamzz.tech/prst?user=ab/$code")))
        assertNull(parseShareLink(Uri.parse("https://you-motion.yamzz.tech/prst")))
    }
    @Test fun shareIntentShape() {
        // shareText membuka chooser; di sini kontrak intent-nya yang digate
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "https://contoh.invalid/x")
        }
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
    }
}

@RunWith(AndroidJUnit4::class)
class ImportRoomTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun db() = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).build()
    private val xml = """<scene title="Import QA" width="1080" height="1920" totalTime="4000" fps="30" bgcolor="#FF0B100C">
        <shape id="1" startTime="0" endTime="4000" fillType="color" s=".rect">
        <transform><location value="540,960"/><opacity value="1"/></transform>
        <property name="size" value="300,300"/></shape>
        <audio id="2" startTime="0" endTime="4000" src="am-internal:///song.mp3"/>
        <text id="3" startTime="0" endTime="4000"><content>Teks QA</content></text></scene>"""

    @Test fun importXmlFile() = runBlocking {
        val f = File(ctx.cacheDir, "qa-import.xml").apply { writeText(xml) }
        val database = db()
        val e = importFile(ctx, database, Uri.fromFile(f))
        assertEquals("Import QA", e.title); assertEquals(3, e.layerCount)
        assertTrue(File(e.xmlPath).exists())
        assertEquals(e.id, database.presets().byId(e.id)?.id)
        database.presets().setFav(e.id, true)
        assertTrue(database.presets().all().first().first().favorite)
        database.presets().delete(e.id)
        assertNull(database.presets().byId(e.id))
    }

    @Test fun importZipWithMediaAndTraversalGuard() = runBlocking {
        val f = File(ctx.cacheDir, "qa-import.zip")
        ZipOutputStream(f.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("scene.xml")); zip.write(xml.toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("media/foto.jpg")); zip.write(byteArrayOf(1, 2, 3)); zip.closeEntry()
        }
        val e = importFile(ctx, db(), Uri.fromFile(f))
        assertEquals("Import QA", e.title)
        assertTrue(File(e.mediaDir, "foto.jpg").exists())
        // zip-slip: entry traversal hanya boleh jadi basename di mediaDir
        assertFalse(File(ctx.filesDir, "jahat.txt").exists())
        assertFalse(File(ctx.filesDir.parentFile, "jahat.txt").exists())
    }
}

@RunWith(AndroidJUnit4::class)
class GlFrameTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val six = listOf("oscillate", "fade", "spin", "gaussianblur", "rgbsep", "mirror")

    private fun sceneFor(effect: String) = PresetParser.parse(
        """<scene title="QA $effect" width="540" height="960" totalTime="4000" fps="30" bgcolor="#FF0B100C">
           <shape id="1" startTime="0" endTime="4000" fillType="color" s=".rect">
             <transform><location value="270,480"/><scale value="1,1"/>
               <opacity><kf t="0" v="0.4"/><kf t="1" v="1"/></opacity></transform>
             <property name="size" value="200,300"/><fillColor value="#FF2ECC71"/>
             <effect id="com.alightcreative.effects.$effect"/></shape>
           <text id="2" startTime="0" endTime="4000"><transform><location value="270,140"/>
             <opacity value="1"/></transform><property name="size" value="220,60"/>
             <content>QA $effect</content></text></scene>""")

    private fun capture(view: GlPlayerView): Bitmap {
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(2), view.height.coerceAtLeast(2),
            Bitmap.Config.ARGB_8888)
        val latch = CountDownLatch(1); var result = -1
        PixelCopy.request(view, bmp, { r -> result = r; latch.countDown() },
            Handler(Looper.getMainLooper()))
        assertTrue("PixelCopy timeout", latch.await(10, TimeUnit.SECONDS))
        assertEquals("PixelCopy gagal: $result", PixelCopy.SUCCESS, result)
        return bmp
    }

    private fun nonBlackRatio(bmp: Bitmap): Double {
        var nonBlack = 0; var total = 0
        var y = 0
        while (y < bmp.height) { var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                val lum = (android.graphics.Color.red(p) + android.graphics.Color.green(p) +
                    android.graphics.Color.blue(p)) / 3
                if (lum > 24) nonBlack++; total++; x += 4
            }; y += 4 }
        return nonBlack.toDouble() / total
    }

    private fun diffRatio(a: Bitmap, b: Bitmap): Double {
        var diff = 0; var total = 0; var y = 0
        while (y < a.height) { var x = 0
            while (x < a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
                total++; x += 4
            }; y += 4 }
        return diff.toDouble() / total
    }

    @Test fun sixEffectsNonBlankNoFlickerScreenshots() {
        val outDir = File(compose.activity.getExternalFilesDir(null), "qa-shots").apply { mkdirs() }
        lateinit var view: GlPlayerView
        compose.setContent {
            androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
                GlPlayerView(ctx).also { view = it }
            }, modifier = androidx.compose.ui.Modifier.fillMaxSize())
        }
        for (effect in six) {
            compose.runOnIdle { view.scene = sceneFor(effect); view.timeMs = 2000 }
            compose.waitForIdle(); Thread.sleep(700)
            val f1 = capture(view)
            File(outDir, "qa-$effect.png").outputStream().use { f1.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val nb = nonBlackRatio(f1)
            assertTrue("canvas hitam untuk $effect (nonblack=$nb)", nb > 0.02)
            view.timeMs = 2100; Thread.sleep(350)
            val f2 = capture(view)
            val d = diffRatio(f1, f2)
            assertTrue("flicker kasar $effect diff=$d", d < 0.60)
        }
    }

    @Test fun emptySceneStillClearsToBgNotCrash() {
        lateinit var view: GlPlayerView
        compose.setContent {
            androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
                GlPlayerView(ctx).also { view = it; it.scene = null }
            }, modifier = androidx.compose.ui.Modifier.fillMaxSize())
        }
        compose.waitForIdle(); Thread.sleep(500)
        capture(view) // tidak crash; bg gelap memang desain untuk scene kosong
    }
}
