package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136 as T
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class VerdictTransitionTest {
    @Test fun admissionEndsBothKindsOfNegativeStreak() {
        for (negative in listOf(T.REFUSE, T.DEFER_DATA)) {
            val mint = "Transition" + negative.name
            fun record(t: T, at: Long, mode: String = "LIVE") =
                Admission.writesVerdict9729(mint, "QUALITY", mode, t, "SPENT_MOVE", at)
            assertTrue(record(negative, 10L))
            assertTrue(record(T.ADMIT, 11L, "PAPER"))
            assertFalse(record(negative, 12L))
            assertTrue(record(T.ADMIT, 13L))
            assertTrue(record(T.ADMIT, 14L))
            assertTrue(record(negative, 15L))
            assertFalse(record(negative, 30014L))
            assertTrue(record(negative, 30015L))
        }
    }

    @Test fun differentTerminalsCannotCancelASevenPointRuleDifference() {
        fun write(t: T, why: String) =
            Admission.writesVerdict9729("Terminal", "EXPRESS", "SHADOW", t, why, 123L)
        assertTrue(write(T.REFUSE, "H"))
        assertTrue(write(T.DEFER_DATA, "A"))
        assertFalse(write(T.DEFER_DATA, "A"))
    }

    @Test fun concurrentRepeatsWriteOnce() {
        val gate = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(8)
        try {
            val futures = List(32) {
                workers.submit<Boolean> {
                    gate.await()
                    Admission.writesVerdict9729("Concurrent", "EXPRESS", "PAPER", T.REFUSE, "SPENT_MOVE", 20L)
                }
            }
            gate.countDown()
            assertEquals(1, futures.count { it.get(5, TimeUnit.SECONDS) })
        } finally { workers.shutdownNow() }
    }
}
