package com.fanclub.kinglive

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SceneConfigTest {
    private val dir = File("src/main/assets/scenes")

    @Test fun allSixScenesParse() {
        for (id in SceneConfig.SCENE_IDS) {
            val f = File(dir, "$id/scene.json")
            assertTrue("missing $f", f.exists())
            val s = SceneConfig.parse(f.readText(), id)
            assertEquals(id, s.id)
            assertTrue("$id has no effects", s.effects.isNotEmpty())
            s.effects.forEach { assertTrue("bad layer ${it.layer}", it.layer == "back" || it.layer == "front") }
        }
    }

    @Test fun defaultsAndColours() {
        val s = SceneConfig.parse("""{"effects":[{"type":"embers","color":"#80FF0000","area":[0.1,0.2,0.3,0.4]}]}""", "x")
        assertEquals("x", s.id); assertEquals(1.08f, s.parallax.zoom, 1e-6f); assertTrue(s.clock.enabled)
        val e = s.effects[0]
        assertEquals("front", e.layer)
        assertEquals(1f, e.color.r, 1e-6f); assertEquals(0f, e.color.g, 1e-6f); assertEquals(128 / 255f, e.color.a, 1e-6f)
        assertEquals(NRect(0.1f, 0.2f, 0.3f, 0.4f), e.area)
        assertEquals(Rgba.WHITE, Rgba.parse("garbage"))
    }

    @Test fun bulbRingAndRow() {
        val s = SceneConfig.parse("""{"effects":[{"type":"bulbs","ring":{"n":28}},{"type":"bulbs","row":{"x0":0.05,"n":12}}]}""")
        val bulbs = s.effects.filter { it.type == "bulbs" }
        assertEquals(28, bulbs[0].points.size)
        assertEquals(12, bulbs[1].points.size)
        assertEquals(0.05f, bulbs[1].points.first().first, 1e-5f)
    }

    @Test fun newSceneSpecifics() {
        val m = SceneConfig.parse(File(dir, "mountain/scene.json").readText())
        assertEquals(1.6f, m.title.introScale, 1e-6f); assertEquals(0.9f, m.title.alpha, 1e-6f)
        assertEquals(3, m.effects.count { it.type == "snow" })
        assertTrue(m.effects.first { it.type == "snow" }.wind > 0f)
        val c = SceneConfig.parse(File(dir, "card/scene.json").readText())
        assertEquals(2, c.effects.count { it.type == "cards" })
        for (id in SceneConfig.SCENE_IDS) for (f in listOf("bg.jpg", "subject.png", "thumb.jpg")) assertTrue("$id/$f", File(dir, "$id/$f").exists())
        assertTrue(File(dir, "mountain/title.png").exists())
    }

    @Test fun timeOfDayGradeIsSane() {
        val noon = WallRenderer.timeOfDayGrade(12f); assertEquals(1f, noon[3], 1e-6f)
        val night = WallRenderer.timeOfDayGrade(2f); assertTrue(night[2] > night[0] && night[3] < 1f)
        val dusk = WallRenderer.timeOfDayGrade(18.5f); assertTrue(dusk[0] > dusk[2])
    }
}
