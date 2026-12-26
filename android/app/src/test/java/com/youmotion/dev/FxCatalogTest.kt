package com.youmotion.dev

import org.junit.Assert.*
import org.junit.Test

/** Gate katalog 315: registry hash harus benar-benar bisa di-lookup. */
class FxCatalogTest {
    @Test fun registry315Distinct() {
        assertEquals(315, FxCatalog.COUNT)
        assertEquals(315, FxCatalog.registrySize())
        assertEquals(315, FxCatalog.registryDistinct())
        assertEquals(14, FxCatalog.categories.size)
    }
    @Test fun lookupPositiveAndNegativeHashIds() {
        // sampel hash positif DAN negatif: binarySearch signed gagal total
        // bila keys terurut unsigned (bug yang pernah tertangkap QA 2026-12-26)
        val ids = listOf(
            "com.alightcreative.effects.360-reorient-sphere",
            "com.alightcreative.effects.bendwarp",
            "com.alightcreative.blend.colorburn",
            "com.alightcreative.blend.color",
            "com.alightcreative.blend.darken",
            "com.alightcreative.blend.exclusion",
            "com.alightcreative.blend.saturation",
            "com.alightcreative.effects.gaussianblur",
            "com.alightcreative.effects.oscillate",
            "com.alightcreative.effects.rgbsep",
            "com.alightcreative.effects.mirror",
            "com.alightcreative.effects.fade",
            "com.alightcreative.effects.spin"
        )
        for (id in ids) assertTrue("tidak terdaftar: $id", FxCatalog.isRegistered(id))
    }
    @Test fun aliasResolveAndUnknown() {
        assertEquals("com.alightcreative.effects.softglow",
            FxCatalog.resolve("com.alightcreative.effects.deepglow2"))
        assertNull(FxCatalog.resolve("com.alightcreative.effects.efek-tidak-ada-xyz"))
        assertFalse(FxCatalog.isRegistered("com.alightcreative.effects.efek-tidak-ada-xyz"))
    }
    @Test fun categoryAndKind() {
        assertNotNull(FxCatalog.categoryOf("com.alightcreative.effects.gaussianblur"))
        assertTrue(FxCatalog.kindOf("com.alightcreative.effects.gaussianblur") in 0..3)
        assertEquals(-1, FxCatalog.kindOf("com.alightcreative.effects.efek-tidak-ada-xyz"))
    }
    @Test fun blendMapping() {
        assertNull(FxCatalog.blendFxId("normal"))
        assertNull(FxCatalog.blendFxId(""))
        assertTrue(FxCatalog.isNativeBlend("screen"))
    }
}
