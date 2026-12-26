package com.youmotion.dev

import org.junit.Assert.*
import org.junit.Test

private fun layer(
    tag: String = "shape", id: String = "1", src: String = "", fillType: String = "media",
    label: String = "", attrs: Map<String, String> = emptyMap(),
    props: Map<String, Prop> = emptyMap(), nested: Scene? = null,
    start: Long = 0, end: Long = 5000, content: String = "", shape: String = ".rect"
) = Layer(tag, id, label, null, start, end, false, "normal", fillType, src, shape,
    content, props, emptyList(), emptyList(), emptyList(), attrs, nested)

private fun scene(layers: List<Layer>, media: Map<String, String> = emptyMap()) =
    Scene("Tes", 1080, 1920, 0, 10000, 60, layers, emptyList(), media)

class MediaMathTest {
    @Test fun sampleSizeCeilAndPixels() {
        assertEquals(4, MediaMath.sampleSize(2049, 100, 1024, 1024))
        assertEquals(1, MediaMath.sampleSize(1024, 1024, 1024, 1024))
        assertTrue(MediaMath.sampleSize(8000, 8000, 0, 0, 4_194_304) >= 4)
        assertEquals(1, MediaMath.sampleSize(0, 0, 100, 100))
    }

    @Test fun rasterClampAntiOom() {
        val (w, h) = MediaMath.clampRasterSize(4096, 4096)
        assertTrue(w <= 2048 && h <= 2048)
        assertTrue(w.toLong() * h <= MediaMath.MAX_RASTER_PIXELS)
        assertEquals(100 to 50, MediaMath.clampRasterSize(100, 50))
    }

    @Test fun sourceRectFillAntiGepeng() {
        val r = MediaMath.sourceRect(1920, 1080, 1080, 1920, MediaFillMode.FILL)
        assertEquals(608, r.width)
        assertEquals(1080, r.height)
        val fit = MediaMath.sourceRect(1920, 1080, 1080, 1920, MediaFillMode.FIT)
        assertEquals(1920, fit.width)
        val focus = MediaMath.sourceRect(2000, 1000, 1000, 1000, MediaFillMode.FILL, 0f, 0.5f)
        assertEquals(0, focus.left)
    }

    @Test fun cropRectRatioZoomOffset() {
        val c = MediaMath.cropRect(1920, 1080, 9f / 16f, 1f, 0f, 0f)
        assertEquals(608, c.width); assertEquals(1080, c.height)
        val zoomed = MediaMath.cropRect(1000, 1000, 1f, 2f, 1f, -1f)
        assertEquals(500, zoomed.width); assertEquals(500, zoomed.left); assertEquals(0, zoomed.top)
        // Sumber kecil: tidak dipaksa 16px yang merusak rasio.
        val small = MediaMath.cropRect(10, 10, 16f / 9f, 1f, 0f, 0f)
        assertTrue(small.width <= 10 && small.height <= 10)
        // Zoom <1 / NaN tidak meledak.
        assertEquals(100, MediaMath.cropRect(100, 50, null, 0.5f, 0f, 0f).width)
        assertEquals(100, MediaMath.cropRect(100, 50, null, Float.NaN, 0f, 0f).width)
    }

    @Test fun detectKind() {
        assertEquals(MediaKind.VIDEO, MediaMath.detectKind("video/mp4"))
        assertEquals(MediaKind.IMAGE, MediaMath.detectKind("foto.HEIC?x=1"))
        assertEquals(MediaKind.FONT, MediaMath.detectKind("Coolvetica Rg.ttf"))
        assertEquals(MediaKind.UNKNOWN, MediaMath.detectKind("content://media/123"))
    }
}

class FontParseLicenseTest {
    @Test fun googleFontsSpec() {
        val r = MediaMath.parseFontRef("googlefonts?name=Open+Sans&weight=600")
        assertEquals(FontKind.GOOGLE, r.kind); assertEquals("Open Sans", r.name)
        assertEquals(600, r.weight); assertFalse(r.italic)
        val i = MediaMath.parseFontRef("googlefonts?name=Roboto&weight=700&italic=1")
        assertTrue(i.italic)
    }

    @Test fun importedSpecWeightFromName() {
        val r = MediaMath.parseFontRef("imported?name=Coolvetica Rg.ttf")
        assertEquals(FontKind.IMPORTED, r.kind); assertEquals("Coolvetica Rg.ttf", r.name)
        val b = MediaMath.parseFontRef("imported?name=fonts/Montserrat-BlackItalic.ttf")
        assertEquals("Montserrat-BlackItalic.ttf", b.name)
        assertEquals(900, b.weight); assertTrue(b.italic)
        assertEquals(700, MediaMath.parseFontRef("Poppins-Bold").weight)
    }

    @Test fun cacheNameNoCollisionKeepsExt() {
        val a = FontRef(FontKind.GOOGLE, "Open Sans", 400)
        val b = FontRef(FontKind.GOOGLE, "Open_Sans", 400)
        assertNotEquals(a.cacheFileName(), b.cacheFileName())
        assertTrue(FontRef(FontKind.IMPORTED, "X.otf").cacheFileName().endsWith(".otf"))
    }

    @Test fun licenseClassificationLawful() {
        assertEquals(FontLicenseClass.GOOGLE_OPEN,
            FontLicense.classify(MediaMath.parseFontRef("googlefonts?name=Lato&weight=900")))
        assertEquals(FontLicenseClass.COMMERCIAL_MANUAL,
            FontLicense.classify(MediaMath.parseFontRef("imported?name=Coolvetica Rg.ttf")))
        assertEquals(FontLicenseClass.COMMERCIAL_MANUAL,
            FontLicense.classify(MediaMath.parseFontRef("imported?name=HelveticaRounded-Bold.ttf")))
        assertEquals(FontLicenseClass.IMPORTED_OPEN_KNOWN,
            FontLicense.classify(MediaMath.parseFontRef("imported?name=Poppins-Bold.ttf")))
        assertEquals("Poppins",
            FontLicense.googleFamily(MediaMath.parseFontRef("imported?name=Poppins-Bold.ttf")))
        assertEquals(FontLicenseClass.IMPORTED_UNKNOWN_MANUAL,
            FontLicense.classify(MediaMath.parseFontRef("imported?name=FontAnehXYZ.ttf")))
        assertNull(FontLicense.googleFamily(
            MediaMath.parseFontRef("imported?name=Coolvetica Rg.ttf")))
        assertTrue(FontLicense.manualReason(
            MediaMath.parseFontRef("imported?name=Coolvetica Rg.ttf")).contains("komersial"))
    }

    @Test fun googleCssParseAndHostGuard() {
        val css = """
            /* latin */
            @font-face { font-family: 'Roboto'; font-style: normal; font-weight: 900;
              src: url(https://fonts.gstatic.com/s/roboto/v30/x.ttf) format('truetype');
              unicode-range: U+0000-00FF, U+0131; }
            @font-face { font-family: 'Roboto';
              src: url(https://evil.example/x.ttf); unicode-range: U+0400-04FF; }
        """.trimIndent()
        val faces = GoogleFontsCss.parseFaces(css)
        assertEquals(1, faces.size)
        assertTrue(GoogleFontsCss.pickFace(faces)!!.url.contains("fonts.gstatic.com"))
        assertFalse(GoogleFontsCss.isAllowedFontUrl("https://fonts.gstatic.com.evil.example/x.ttf"))
        assertFalse(GoogleFontsCss.isAllowedCssUrl("http://fonts.googleapis.com/css2?family=X"))
        assertTrue(GoogleFontsCss.cssUrl("Open Sans", true, 700)
            .startsWith("https://fonts.googleapis.com/css2?family=Open+Sans:ital,wght@1,700"))
    }

    @Test fun sfntMagicRejectsWoff() {
        assertTrue(GoogleFontsCss.isSfnt(byteArrayOf(0, 1, 0, 0, 9)))
        assertTrue(GoogleFontsCss.isSfnt("OTTOxxxx".toByteArray()))
        assertFalse(GoogleFontsCss.isSfnt("wOF2xxxx".toByteArray()))
        assertFalse(GoogleFontsCss.isSfnt(byteArrayOf(1, 2)))
    }

    @Test fun candidatesSingleWeightFamily() {
        val r = MediaMath.parseFontRef("googlefonts?name=Archivo Black&weight=400")
        assertEquals(listOf(false to 400), GoogleFontsCss.candidates(r))
        val r2 = MediaMath.parseFontRef("googlefonts?name=Roboto&weight=900&italic=1")
        assertEquals(listOf(true to 900, false to 400), GoogleFontsCss.candidates(r2))
    }
}

class AudioMathTest {
    @Test fun segmentSourceAndSceneRoundTrip() {
        assertEquals(28284L + 5000, MediaMath.segmentSourceMs(5000, 0, 28284))
        assertEquals(5000L, MediaMath.segmentSceneMs(33284, 0, 28284))
        // Rate embed 0.5: sumber maju separuh.
        assertEquals(1000L + 2000, MediaMath.segmentSourceMs(4000, 0, 1000, 0.5f))
        // Layer mulai negatif (segmen sebelum timeline).
        assertEquals(3000L, MediaMath.segmentSourceMs(0, -3000, 0))
    }

    @Test fun effectiveInTimeReset() {
        // inTime di luar durasi file -> reset.
        assertEquals(0L to true, MediaMath.effectiveInTimeMs(28284, 19515, 19515))
        // File sudah segmennya sendiri -> reset.
        assertEquals(0L to true, MediaMath.effectiveInTimeMs(28284, 25849, 25849))
        // File lagu utuh -> pertahankan.
        assertEquals(28284L to false, MediaMath.effectiveInTimeMs(28284, 242420, 25849))
        assertEquals(0L to false, MediaMath.effectiveInTimeMs(0, 1000, 1000))
    }

    @Test fun gainKeyframeEasingAndNegativeT() {
        val kfs = listOf(Kf(-0.18f, "0", null), Kf(-0.15f, "1", null),
            Kf(0.916f, "1", null), Kf(1f, "0", "cubicBezier 0.0 0.0 0.58 1.0"))
        assertEquals(0f, MediaMath.gainAtKf(kfs, -1f), 0.001f)
        assertEquals(1f, MediaMath.gainAtKf(kfs, 0.5f), 0.001f)
        val fading = MediaMath.gainAtKf(kfs, 0.97f)
        assertTrue(fading in 0f..1f)
        assertEquals(1.5f, MediaMath.gainAtKf(emptyList(), 0.5f, 1.5f), 0.001f)
        assertEquals(2f, MediaMath.clampGain(9f), 0.001f)
        assertEquals(1f, MediaMath.clampGain(Float.NaN), 0.001f)
    }

    @Test fun audioSpecGainAtScene() {
        val spec = AudioTrackSpec("a", null, layerStartMs = 1000, layerEndMs = 11000,
            gainKf = listOf(Kf(0f, "0", null), Kf(1f, "1", null)))
        assertEquals(0.5f, spec.gainAtScene(6000), 0.001f)
    }

    @Test fun embedLocalSpeedInOut() {
        assertEquals(19515L, MediaMath.embedLocalMs(99999, 0, 0, 19515, 1f, 19515))
        assertEquals(2000L, MediaMath.embedLocalMs(4000, 0, 0, 0, 0.5f, 10000))
        assertEquals(1500L, MediaMath.embedLocalMs(3000, 1000, 500, 0, 0.5f, 10000))
    }
}

class TextShapeBridgeTest {
    @Test fun textSizePtToPxAndBorderShadowProps() {
        val l = layer(tag = "text", fillType = "color", content = "Halo",
            attrs = mapOf("size" to "18", "wrapWidth" to "864", "align" to "left",
                "font" to "googlefonts?name=Lato&weight=900"),
            props = mapOf(
                "fillColor" to Prop("#FFFFFFFF"),
                "borderSize" to Prop("3"), "borderColor" to Prop("#FF000000"),
                "shadowSize" to Prop("9"), "shadowColor" to Prop("#80000000")))
        val spec = MediaBridge.textSpec(l)
        assertEquals(36f, spec.sizePx, 0.001f) // 18pt = 36px, bukan 18px
        assertEquals(864, spec.wrapWidthPx)
        assertEquals(TextAlign.LEFT, spec.align)
        assertEquals(3f, spec.strokeWidthPx, 0.001f)
        assertEquals(9f, spec.shadowRadiusPx, 0.001f)
        val ref = MediaBridge.fontRef(l)
        assertEquals("Lato", ref.name); assertEquals(900, ref.weight)
    }

    @Test fun borderDisabledNoStroke() {
        val l = layer(tag = "text", fillType = "color", content = "X",
            props = mapOf("borderSize" to Prop("3"), "borderEnabled" to Prop("false")))
        assertNull(MediaBridge.textSpec(l).strokeColor)
    }

    @Test fun shapeGradientEndNotStart() {
        val l = layer(fillType = "gradient", props = mapOf(
            "gradientType" to Prop("linear"),
            "gradientStartColor" to Prop("#FFFF0000"),
            "gradientEndColor" to Prop("#FF0000FF"),
            "gradient" to Prop("#FFFF0000")))
        val spec = MediaBridge.shapeSpec(l, 100, 100)
        assertEquals(PresetParser.parseColor("#FF0000FF"), spec.gradientEndColor)
        assertEquals(PresetParser.parseColor("#FFFF0000"), spec.fillColor)
    }

    @Test fun shapeKindsRealCorpus() {
        assertEquals(ShapeKind.PLUS, ShapeSpec.parseKind(".plus"))
        assertEquals(ShapeKind.POLYGON, ShapeSpec.parseKind(".poly"))
        assertEquals(ShapeKind.PIE, ShapeSpec.parseKind(".pie"))
        assertEquals(ShapeKind.MULTIFOIL, ShapeSpec.parseKind(".multifoil"))
        assertEquals(ShapeKind.ROUND_RECT, ShapeSpec.parseKind(".callout.roundrect"))
        val unknown = MediaBridge.shapeSpec(layer(shape = ".aneh"), 10, 10)
        assertFalse(unknown.recognized)
        assertEquals(".aneh", unknown.unknownRaw)
    }

    @Test fun rtlDetection() {
        assertTrue(MediaMath.isRtlText("مرحبا بالعالم"))
        assertTrue(MediaMath.isRtlText("שלום"))
        assertFalse(MediaMath.isRtlText("Halo dunia"))
        assertTrue(MediaMath.isComplexShapingText("नमस्ते"))
        assertEquals(TextAlign.JUSTIFY, TextSpec.parseAlign("justify"))
    }

    @Test fun fontRefsNestedUnique() {
        val inner = scene(listOf(layer(tag = "text", id = "9", fillType = "color",
            attrs = mapOf("font" to "imported?name=Coolvetica Rg.ttf"))))
        val outer = scene(listOf(
            layer(tag = "text", id = "1", fillType = "color",
                attrs = mapOf("font" to "googlefonts?name=Roboto&weight=900")),
            layer(tag = "text", id = "2", fillType = "color",
                attrs = mapOf("font" to "googlefonts?name=Roboto&weight=900")),
            layer(tag = "embedScene", id = "3", fillType = "intrinsic", nested = inner)))
        val refs = MediaBridge.fontRefs(outer)
        assertEquals(2, refs.size)
    }
}

class MediaSlotsTest {
    @Test fun recursiveGroupedKindFromFile() {
        val inner = scene(listOf(
            layer(id = "10", src = "content://img/1"),
            layer(id = "11", src = "content://vid/1")))
        val outer = scene(
            listOf(
                layer(id = "1", src = "content://img/1"),
                layer(id = "2", src = "content://img/2", label = "wm.png"),
                layer(tag = "embedScene", id = "3", fillType = "intrinsic", nested = inner),
                layer(tag = "text", id = "4", fillType = "color", content = "teks"),
                layer(tag = "audio", id = "5", src = "content://audio/1", fillType = "media")),
            media = mapOf(
                "content://img/1" to "a.jpg",
                "content://img/2" to "b.png",
                "content://vid/1" to "clip.mp4"))
        val slots = MediaSlots.collect(outer)
        assertEquals(3, slots.size)
        assertEquals("Foto 1", slots[0].label)
        assertEquals(listOf("1", "10"), slots[0].layerIds) // src sama = satu slot
        assertEquals("Foto 2", slots[1].label)
        assertEquals("Video 1", slots[2].label) // shape media .mp4 = video
        assertEquals("clip.mp4", slots[2].packageFileName)
    }

    @Test fun noMediaNoFakeSlot() {
        assertTrue(MediaSlots.collect(scene(listOf(
            layer(tag = "text", fillType = "color", content = "x")))).isEmpty())
    }

    @Test fun bridgeGainBaseAndKeyframe() {
        val l = layer(tag = "audio", src = "s.mp3", fillType = "media",
            start = 0, end = 10000, attrs = mapOf("volume" to "1.5"),
            props = mapOf("gain" to Prop(null,
                listOf(Kf(0f, "0", null), Kf(1f, "1", null)))))
        assertEquals(1.5f, MediaBridge.gainBase(l), 0.001f)
        assertEquals(0.5f, MediaBridge.gainAt(l, 5000), 0.001f)
        val plain = layer(tag = "audio", src = "s.mp3", fillType = "media")
        assertEquals(1f, MediaBridge.gainAt(plain, 0), 0.001f)
    }
}
