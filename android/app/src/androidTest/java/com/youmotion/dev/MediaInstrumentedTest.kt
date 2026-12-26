package com.youmotion.dev

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uji perangkat: raster teks/shape, placeholder, font store, resolve aman. */
@RunWith(AndroidJUnit4::class)
class MediaInstrumentedTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun textRasterRtlAndJustifyNotBlank() {
        val bmp = TextRaster.rasterize(
            TextSpec("مرحبا بالعالم\nHalo dunia yang panjang sekali", sizePx = 48f,
                align = TextAlign.JUSTIFY, wrapWidthPx = 400), Typeface.DEFAULT)
        assertTrue(bmp.width in 1..2048 && bmp.height in 1..2048)
        var nonTransparent = 0
        for (y in 0 until bmp.height step 4) for (x in 0 until bmp.width step 4)
            if (Color.alpha(bmp.getPixel(x, y)) > 0) nonTransparent++
        assertTrue("teks harus tergambar", nonTransparent > 20)
    }

    @Test fun shapePlusAndMask() {
        val plus = ShapeRaster.rasterize(ShapeSpec(ShapeKind.PLUS, 120, 120,
            fillColor = Color.RED, stemSizePx = 40f))
        assertTrue(Color.alpha(plus.getPixel(60, 60)) > 0)
        assertEquals(0, Color.alpha(plus.getPixel(2, 2)))
        val content = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(Color.BLUE) }
        val mask = ShapeRaster.rasterize(ShapeSpec(ShapeKind.CIRCLE, 60, 60))
        val masked = ShapeRaster.applyMask(content, mask)
        assertEquals(0, Color.alpha(masked.getPixel(1, 1)))
        assertTrue(Color.alpha(masked.getPixel(30, 30)) > 0)
    }

    @Test fun placeholderVisibleAndMissingMedia() {
        val engine = MediaEngine(ctx)
        val result = engine.decodeImage(File(ctx.cacheDir, "tidak-ada.jpg"), 512, 512)
        assertTrue(result.isPlaceholder)
        assertNotNull(result.reason)
        assertTrue(result.bitmap.width >= 64)
    }

    @Test fun resolveFileTraversalBlocked() {
        val engine = MediaEngine(ctx)
        val dir = File(ctx.cacheDir, "pkg-test").apply { mkdirs() }
        File(dir, "foto.jpg").writeBytes(byteArrayOf(1, 2, 3))
        assertNotNull(engine.resolveFile("foto.jpg", dir))
        assertNull(engine.resolveFile("../foto.jpg", dir))
        assertNull(engine.resolveFile("/etc/hosts", dir))
        assertNull(engine.resolveFile("foto.jpg", null))
        assertNotNull(engine.resolveFile("content://img/1", dir,
            mapOf("content://img/1" to "foto.jpg")))
        assertNull(engine.resolveFile("content://img/2", dir,
            mapOf("content://img/2" to "../../etc/hosts")))
    }

    @Test fun fontStoreManualCommercialHonest() {
        val store = FontStore.noDownloader(ctx)
        val ref = MediaMath.parseFontRef("imported?name=Coolvetica Rg.ttf")
        val result = store.ensure(ref)
        assertFalse(result.exact)
        assertTrue(result.reason!!.contains("komersial"))
        // Import file bukan font ditolak jujur.
        val junk = File(ctx.cacheDir, "junk.ttf").apply { writeText("bukan font") }
        assertFalse(store.importManual(ref, junk).exact)
    }

    @Test fun playbackClockRateAndClamp() {
        val clock = PlaybackClock()
        clock.durationMs = 5000
        clock.seek(99999)
        assertEquals(5000L, clock.positionMs())
        clock.seek(1000)
        clock.start(1000, rate = 2f)
        Thread.sleep(60)
        val pos = clock.positionMs()
        assertTrue("rate 2x harus maju >1x: $pos", pos > 1060)
        clock.pause()
    }
}
