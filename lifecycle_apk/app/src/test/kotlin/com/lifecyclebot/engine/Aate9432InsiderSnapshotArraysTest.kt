package com.lifecyclebot.engine

import com.lifecyclebot.perps.InsiderWalletTracker as T
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9432 — the insider snapshot is a sorted-array map with pooled mints: the same reads by mint and the same mint walk. */
class Aate9432InsiderSnapshotArraysTest {
    @Test fun sameReads() {
        val src = linkedMapOf("MintB" to 2.0, "MintA" to 1.0, "MintC" to 3.5)
        val m = T.compact9432(src)
        assertEquals(3, m.size)
        assertEquals(1.0, m["MintA"]!!, 0.0); assertEquals(3.5, m["MintC"]!!, 0.0)
        assertNull(m["MintZ"])
        assertTrue("MintB" in m.keys); assertFalse("MintZ" in m.keys)
        assertEquals(setOf("MintA", "MintB", "MintC"), m.keys.toSet())
        assertEquals(listOf("MintC"), m.keys.filter { it !in mapOf("MintA" to 1.0, "MintB" to 1.0) })
        assertEquals(src, m)
        assertEquals(0, T.compact9432(emptyMap()).size)
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/perps/InsiderWalletTracker.kt").readText()
            .contains("prevHoldingsSnapshot[wallet.address] = compact9432(currentMap)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9432."))
    }
}
