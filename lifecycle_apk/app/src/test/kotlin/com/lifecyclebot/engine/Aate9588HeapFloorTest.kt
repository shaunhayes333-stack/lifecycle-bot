package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9588 — heap pressure is judged on the level a collection leaves, not on garbage waiting for one. */
class Aate9588HeapFloorTest {
    private val mb = 1L shl 20
    private val max = 512 * mb

    @Test fun the17DecReading() {
        // 432 MB instantaneous (84 %: SOFT, near HARD) with post-collection samples down to 103 MB: judged at 103 MB (20 %)
        val s = longArrayOf(432 * mb, 388 * mb, 103 * mb, 330 * mb, 448 * mb, 359 * mb)
        val j = HeapFloor9588.judged9588(432 * mb, s, s.size, max)
        assertEquals(103 * mb, j)
        assertEquals(0, MemoryGuard7977.level7977(j.toDouble() / max))
        assertEquals("the old reading was a soft trim", 1, MemoryGuard7977.level7977(432.0 / 512.0))
    }

    @Test fun aHeapThatIsReallyFullStillReadsFull() {
        // adverse control: every sample high (9564's out-of-memory shape, 484-501 MB): the floor is high, the guard acts
        val s = longArrayOf(470 * mb, 484 * mb, 479 * mb, 490 * mb, 476 * mb, 488 * mb)
        val j = HeapFloor9588.judged9588(486 * mb, s, s.size, max)
        assertEquals(470 * mb, j)
        assertEquals(2, MemoryGuard7977.level7977(j.toDouble() / max))
    }

    @Test fun atTheLimitTheInstantReadingStands() {
        val s = longArrayOf(100 * mb, 100 * mb, 100 * mb, 100 * mb, 100 * mb)
        assertEquals(500 * mb, HeapFloor9588.judged9588(500 * mb, s, s.size, max))
    }

    @Test fun underFiveSamplesTheInstantReadingStands() {
        val s = longArrayOf(100 * mb, 100 * mb, 100 * mb, 100 * mb, 0, 0)
        assertEquals(400 * mb, HeapFloor9588.judged9588(400 * mb, s, 4, max))
        assertEquals(400 * mb, HeapFloor9588.judged9588(400 * mb, s, 0, max))
    }

    @Test fun theFloorIsNeverAboveTheInstantReadingAndIgnoresEmptySlots() {
        val s = longArrayOf(300 * mb, 0, 310 * mb, 320 * mb, 305 * mb)
        assertEquals(200 * mb, HeapFloor9588.judged9588(200 * mb, s, s.size, max))
        assertEquals(300 * mb, HeapFloor9588.judged9588(400 * mb, s, s.size, max))
    }

    @Test fun wired() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/MemoryGuard7977.kt").readText()
        assertTrue(g.contains("val frac = HeapFloor9588.judgedUsed9588(used, max).toDouble() / max"))
        assertTrue(g.contains("HeapFloor9588.start9588()"))
        assertTrue("the report keeps the instantaneous reading", g.contains("lastFrac = used.toDouble() / max"))
        assertTrue("a failed allocation still trims at once", g.contains("fun emergencyTrim8305(reason: String): Boolean"))
        assertTrue(g.contains("HeapFloor9588.line9588()"))
    }
}
