package com.youmotion.dev

import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    @Test fun parsesScene() {
        val xml = """<scene title="Tes" width="1080" height="1920" totalTime="5000" fps="60" bgcolor="#FF000000"><shape id="1" startTime="0" endTime="5000" fillType="color" s=".rect"><transform><location value="540,960"/><scale value="1,1"/><opacity value="1"/></transform><property name="size" value="540,960"/></shape></scene>"""
        val scene = PresetParser.parse(xml)
        assertEquals("Tes", scene.title); assertEquals(1080, scene.w); assertEquals(1, scene.layers.size)
    }
    @Test fun secretRoundTripShape() {
        assertTrue(Secret.base().startsWith("https://"))
        assertTrue(Secret.feed().startsWith("/api/"))
    }
}
