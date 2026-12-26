package com.youmotion.dev

import org.junit.Assert.*
import org.junit.Test

/**
 * Logika murni lane UI/Editor/Export: dimensi export persis, cap 50MB,
 * crop tidak gepeng, slot media satu unit, sanitasi log manusiawi.
 */
class ExportDimensionsTest {
    @Test fun portraitShortSide() {
        assertEquals(720 to 1280, ymExportDimensions(1080, 1920, "720"))
        assertEquals(540 to 960, ymExportDimensions(1080, 1920, "540"))
        assertEquals(360 to 640, ymExportDimensions(1080, 1920, "360"))
    }

    @Test fun landscapeAndSquare() {
        assertEquals(1280 to 720, ymExportDimensions(1920, 1080, "720"))
        assertEquals(720 to 720, ymExportDimensions(1000, 1000, "720"))
    }

    @Test fun neverUpscales() {
        // Memilih 1080 untuk scene 720x1280 tidak boleh jadi resolusi palsu.
        assertEquals(720 to 1280, ymExportDimensions(720, 1280, "1080"))
        assertEquals(720 to 1280, ymExportDimensions(720, 1280, "Asli"))
    }

    @Test fun oddSceneBecomesEvenForH264() {
        val (w, h) = ymExportDimensions(719, 1279, "Asli")
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(w in 718..719 && h in 1278..1279)
    }

    @Test fun tinySceneClamped() {
        val (w, h) = ymExportDimensions(1, 1, "360")
        assertTrue(w >= 16 && h >= 16)
    }
}

class ExportCapTest {
    @Test fun estimateMatchesEngineMath() {
        assertEquals(
            ExportMath.estimateBytes(10_000, 12_000_000, 160_000),
            ymExportEstimateBytes(10_000, 12, hasAudio = true)
        )
        assertEquals(
            ExportMath.estimateBytes(10_000, 12_000_000, 0),
            ymExportEstimateBytes(10_000, 12, hasAudio = false)
        )
    }

    @Test fun capConfirmationThreshold() {
        val cap = ExportMath.DEFAULT_MAX_BYTES
        assertEquals(50L * 1024 * 1024, cap)
        assertFalse(ymNeedsCapConfirmation(cap))
        assertTrue(ymNeedsCapConfirmation(cap + 1))
        assertFalse(ymNeedsCapConfirmation(cap + 1, capBytes = 0))
    }

    @Test fun bitrateFittingCap() {
        // 60 detik: 6 Mbps video + audio ~46MB muat, 7 Mbps ~54MB tidak.
        val fit = ymBitrateFittingCap(60_000, hasAudio = true)
        assertTrue("fit=$fit", fit in 1..6)
        assertFalse(ymNeedsCapConfirmation(ymExportEstimateBytes(60_000, fit, true)))
        assertTrue(ymNeedsCapConfirmation(ymExportEstimateBytes(60_000, fit + 1, true)))
        // Durasi sangat panjang: tidak ada bitrate wajar yang muat.
        assertEquals(0, ymBitrateFittingCap(30 * 60_000, hasAudio = true))
    }

    @Test fun exportFileNameSafe() {
        val name = ymExportFileName("Preset: JJ / Foto #1!", 0L)
        assertTrue(name.startsWith("YouMotion-"))
        assertTrue(name.endsWith(".mp4"))
        assertFalse(name.contains("/") || name.contains(":") || name.contains("#"))
        assertTrue(ymExportFileName("   ", 0L).contains("preset"))
    }
}

class TimelineCropLogicTest {
    @Test fun timelineFraction() {
        assertEquals(0f, ymTimelineFraction(0, 1000), 0.001f)
        assertEquals(0.5f, ymTimelineFraction(500, 1000), 0.001f)
        assertEquals(1f, ymTimelineFraction(5000, 1000), 0.001f)
        assertEquals(0f, ymTimelineFraction(500, 0), 0.001f)
        assertEquals(0f, ymTimelineFraction(-5, 1000), 0.001f)
    }

    @Test fun frameStepAndIndex() {
        assertEquals(17L, ymFrameStepMs(60))
        assertEquals(33L, ymFrameStepMs(30))
        assertEquals(42L, ymFrameStepMs(24))
        assertEquals(16L, ymFrameStepMs(0))
        assertEquals(60L, ymFrameIndex(1000, 60))
        assertEquals(0L, ymFrameIndex(0, 60))
        assertEquals(0L, ymFrameIndex(1000, 0))
    }

    @Test fun cropRectKeepsRatioAndBounds() {
        val r = ymCropRect(1920, 1080, 9f / 16f, 1f, 0f, 0f)
        assertEquals(608, r[2]) // 1080 * 9/16 = 607.5 dibulatkan
        assertEquals(1080, r[3])
        assertTrue(r[0] in 0..(1920 - r[2]))
        assertEquals(0, r[1])
        val zoomed = ymCropRect(1920, 1080, null, 2f, 1f, -1f)
        assertEquals(960, zoomed[2])
        assertEquals(540, zoomed[3])
        assertEquals(960, zoomed[0])
        assertEquals(0, zoomed[1])
        val bad = ymCropRect(100, 100, Float.NaN, Float.NaN, Float.NaN, Float.NaN)
        assertTrue(bad[2] in 1..100 && bad[3] in 1..100)
    }
}

class MediaSlotUiTest {
    private fun layer(
        id: String, tag: String, src: String,
        nested: Scene? = null, fillType: String = "media"
    ) = Layer(
        tag, id, "", null, 0L, 5000L, false, "normal", fillType, src, "", "",
        mapOf("size" to Prop("540,960")), emptyList(),
        nested = nested
    )

    @Test fun sameSrcGroupedOneUnitNestedIncluded() {
        val nested = Scene(
            "embed", 540, 960, 0, 5000L, 30,
            listOf(layer("3", "image", "foto.jpg")), emptyList(),
            mapOf("foto.jpg" to "foto.jpg")
        )
        val scene = Scene(
            "QA", 1080, 1920, 0, 5000L, 30,
            listOf(
                layer("1", "image", "foto.jpg"),
                layer("2", "shape", "foto.jpg"),
                layer("4", "video", "klip.mp4"),
                layer("5", "embedScene", "", nested = nested, fillType = "intrinsic"),
                layer("6", "text", "", fillType = "color")
            ),
            emptyList(),
            mapOf("foto.jpg" to "foto.jpg", "klip.mp4" to "klip.mp4")
        )
        val slots = ymMediaSlots(scene)
        assertEquals(2, slots.size)
        assertEquals("Foto 1", slots[0].label)
        assertEquals("image", slots[0].kind)
        // 2 layer atas + 1 nested memakai media yang sama = satu unit.
        assertEquals(3, slots[0].layers.size)
        assertEquals("Video 1", slots[1].label)
        assertEquals("video", slots[1].kind)
        assertEquals(0.5625f, slots[0].ratio!!, 0.001f)
    }

    @Test fun noMediaStillOneHonestSlot() {
        val scene = Scene(
            "QA", 1080, 1920, 0, 5000L, 30,
            listOf(layer("1", "text", "", fillType = "color")),
            emptyList(), emptyMap()
        )
        val slots = ymMediaSlots(scene)
        assertEquals(1, slots.size)
        assertTrue(slots[0].layers.isEmpty())
        assertEquals(1, ymMediaSlots(null).size)
    }

    @Test fun slotKeyStableAndUniquePerSrc() {
        val a = YmMediaSlot("1", "Foto 1", "image", "a.jpg", key = "a.jpg")
        val b = YmMediaSlot("1", "Foto 2", "image", "b.jpg", key = "b.jpg")
        assertNotEquals(ymSlotKey(a, 0), ymSlotKey(b, 1))
        assertEquals("a.jpg", ymSlotKey(a, 0))
    }
}

class DebugLogHumanTest {
    @Test fun sanitizeKeepsLongTitlesRedactsTokens() {
        val title = "PresetTypographySangatPanjangSekali"
        assertTrue(YmLog.sanitize(title).contains(title))
        val token = "Ab3dEf6hIj9kLm2nOp5qRs8tUv1wXy4z"
        assertFalse(YmLog.sanitize("kode $token selesai").contains(token))
        assertFalse(YmLog.sanitize("https://contoh.invalid/x?token=rahasia")
            .contains("rahasia"))
        assertFalse(YmLog.sanitize("Authorization: Bearer abcdefghij")
            .contains("abcdefghij"))
    }

    @Test fun humanEntryReadable() {
        val entry = YmLogEntry(
            0L, YmLogCat.Export, "Export dimulai", "Preset QA", "OK", 120L,
            "720x1280 30fps", "", "Tunggu sampai selesai"
        )
        val text = entry.human()
        assertTrue(text.contains("Export"))
        assertTrue(text.contains("Preset QA"))
        assertTrue(text.contains("120ms"))
        assertTrue(text.contains("Detail: 720x1280"))
        assertTrue(text.contains("Berikutnya:"))
    }

    @Test fun formatBytes() {
        assertEquals("512 B", ymFormatBytes(512))
        assertTrue(ymFormatBytes(1536).contains("KB"))
        assertTrue(ymFormatBytes(5L * 1024 * 1024).contains("MB"))
        assertTrue(ymFormatBytes(2L * 1024 * 1024 * 1024).contains("GB"))
    }
}
