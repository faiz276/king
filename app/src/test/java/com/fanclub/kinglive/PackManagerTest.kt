package com.fanclub.kinglive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class PackManagerTest {
    // Real catalog signed by the publisher key (seq 1, no packs).
    private val signed = """{"payload": "eyJwYWNrcyI6W10sInNjaGVtYSI6MSwic2VxIjoxMH0=", "sig": "MEUCIHJ0fOhrwSJ3tD/YcCB+JGfNkcvg3yUHDO67ek+2ZpYFAiEA+ItOtkbKTZLH3RQ/Uhmzjq+6JDeDtZJIsWfiVaUFy9o="}"""

    @Test fun acceptsSignedCatalog() {
        val p = PackManager.verifyCatalog(signed)
        assertNotNull(p); assertTrue(p!!.contains("\"schema\":1"))
    }

    @Test fun rejectsTamperedCatalog() {
        val o = org.json.JSONObject(signed)
        val fake = java.util.Base64.getEncoder().encodeToString("""{"packs":[{"id":"evil"}],"schema":1,"seq":99}""".toByteArray())
        o.put("payload", fake)
        assertNull(PackManager.verifyCatalog(o.toString()))
        assertNull(PackManager.verifyCatalog("not json"))
    }

    @Test fun pathRules() {
        assertTrue(SceneStore.isValidId("blood_crown2")); assertFalse(SceneStore.isValidId("../x")); assertFalse(SceneStore.isValidId("A"))
        assertTrue(SceneStore.isValidFile("bg.jpg")); assertFalse(SceneStore.isValidFile("a/b.jpg")); assertFalse(SceneStore.isValidFile("x.so"))
        assertEquals(null, null)
    }
}
