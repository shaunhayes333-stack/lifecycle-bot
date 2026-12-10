package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/** V5.0.9407 — whole-graph Cortex writes at most every 5 min, labeler checkpoint every 3 min, bank scan on one reused buffer. */
class Aate9407FewerWholeWritesTest {
    @Test fun theScanFindsTheSameSecrets() {
        val secret = "5KJvsngHeMpm884wtkJNzQGaCErckhHJBGFsvd3VyK5qMZXj3hS".toByteArray()
        for (at in listOf(0, (1 shl 20) - 10, (1 shl 20) - secret.size, (1 shl 20), 2 * (1 shl 20) - 3)) {
            val big = ByteArray(3 * (1 shl 20)) { 'a'.code.toByte() }
            secret.copyInto(big, at)
            assertTrue("at $at", BankExport9174.holdsSecret9174(ByteArrayInputStream(big), listOf(secret)))
        }
        assertFalse(BankExport9174.holdsSecret9174(ByteArrayInputStream(ByteArray(3 * (1 shl 20))), listOf(secret)))
        assertEquals(2, BankExport9174.indexOfIn9407("xyabcz".toByteArray(), 5, "abc".toByteArray()))
        assertEquals(-1, BankExport9174.indexOfIn9407("xyabcz".toByteArray(), 4, "abc".toByteArray()))
    }

    @Test fun theGaps() {
        assertEquals(300_000L, com.lifecyclebot.engine.cortex.Cortex7885.WRITE_GAP_MIN_MS_9407)
        assertEquals(180_000L, com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.SAVE_GAP_MS_9407)
        val c = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        // superseded by V5.0.9419 — the close batch's floor applies only while the heap floor is high (Aate9419 pins it)
        assertTrue(c.contains("maxOf(wholeGraphGapMs9218(closeCommitGapMs9031(lastSaveCostMs8497()), heapFloorFrac9218()), closeGapFloor9419())"))
        assertTrue(c.contains("maxOf(wholeGraphGapMs9218(0L, heapFloorFrac9218()), WRITE_GAP_MIN_MS_9407)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9407."))
    }
}
