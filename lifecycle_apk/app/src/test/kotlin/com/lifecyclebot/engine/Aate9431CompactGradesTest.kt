package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ScoreLedger9121 as L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9431 — a score-ledger grade keeps its features as a pooled sorted key array and a double array: same values, same lookups. */
class Aate9431CompactGradesTest {
    @Test fun sameValuesSameLookups() {
        val a = L.compact9431(mapOf("v3" to 1.5, "u.good" to -2.0, "cortex9122" to 0.25))
        assertEquals(1.5, a["v3"]!!, 0.0)
        assertEquals(-2.0, a["u.good"]!!, 0.0)
        assertEquals(0.25, a["cortex9122"]!!, 0.0)
        assertNull(a["missing"])
        assertEquals(3, a.size)
        val b = L.compact9431(mapOf(String(charArrayOf('v', '3')) to 9.0, "u.good" to 1.0, "cortex9122" to 2.0))
        assertEquals(9.0, b["v3"]!!, 0.0)
        assertNull(L.compact9431(emptyMap())["v3"])
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ScoreLedger9121.kt").readText()
        assertTrue(s.contains("window[key] = Grade(lane, at, net, compact9431(features))"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9431."))
    }
}
