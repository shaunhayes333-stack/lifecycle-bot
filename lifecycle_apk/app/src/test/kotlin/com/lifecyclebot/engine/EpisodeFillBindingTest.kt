package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EpisodeTrace8395 as trace
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Stage
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch

class EpisodeFillBindingTest {
    private val mint = "a".repeat(40)
    private val time = 1_790_000_000_000L
    @Before fun start() = trace.resetForTest()
    @After fun stop() = trace.resetForTest()
    private fun open(v: Long = 1L, id: String = "old") =
        trace.onElection("LIVE", mint, v, "EXPRESS", time, null, null, "BUY")!!.also {
            trace.onTicket(id, "LIVE", mint, v, "EXPRESS", time + 10, 0.05)
        }
    private fun fill(id: String, pid: String, v: Long = 1L, mode: String = "LIVE",
                     token: String = mint, lane: String = "EXPRESS", cost: Double = 0.05) =
        trace.fillSafe8395(mode, token, v, lane, pid, cost, id)

    @Test fun sealedAttemptBeatsLaterAssessmentButNotAnotherModeMintOrDesk() {
        val a = open()
        val b = open(2L, "later")
        fill("old", "wrong-mode", mode = "PAPER")
        fill("old", "wrong-mint", token = "b".repeat(40))
        fill("old", "wrong-desk", lane = "CORE")
        assertFalse(a.has(Stage.FILL))
        fill("old", "correct", 2L)
        assertSame(a, trace.episodeForPosition("correct"))
        assertFalse(b.has(Stage.FILL))
    }

    @Test fun aReboundCannotAbsorbAnOldOrUnrelatedFill() {
        val a = open()
        trace.onTicket("new", "LIVE", mint, 1L, "EXPRESS", time + 20, 0.05)
        for (id in listOf("old","unknown","")) fill(id,"wrong-$id")
        assertFalse(a.has(Stage.FILL))
        fill("new","correct")
        assertSame(a,trace.episodeForPosition("correct"))
    }

    @Test fun duplicateCallbacksDoNotMultiplyEvidenceOrReassignPosition() {
        val a = open()
        val start = CountDownLatch(1)
        val workers = List(8) { Thread { start.await(); fill("old","one") }.apply { start() } }
        start.countDown()
        for (w in workers) { w.join(5000); assertFalse(w.isAlive) }
        assertEquals(1, a.snapshot().count { it.stage == Stage.FILL })
        assertEquals(1, a.snapshot().count { it.stage == Stage.POSITION })
        fill("old","other")
        assertNull(trace.episodeForPosition("other"))
        val b = open(2L,"next")
        fill("next","one",2L)
        assertSame(a,trace.episodeForPosition("one"))
        assertFalse(b.has(Stage.FILL))
    }

    @Test fun missingIdentityNeverCreatesAConfirmedTrace() {
        val a = open()
        fill("old"," ")
        fill("old","nan",cost=Double.NaN)
        assertFalse(a.has(Stage.FILL))
        fill("old","correct")
        assertSame(a,trace.episodeForPosition("correct"))
    }
}
