package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.network.PumpLocalProof9117
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9248 — owner, 4 Dec 17:41: the scorers and vetoes were built on bad reads. The deployed edge model graded on the coins'
 * real paths (29,842 decisions on the bot's own tape, 22 Nov - 4 Dec) does not separate outcomes, so its calls stand aside
 * until the phone's own grade on real prints says they do. The local pump route's proof survives restarts and a landed
 * send counts toward it (sells were simulated after every restart: 4-18 s between built and broadcast).
 */
class Aate9248RealPathGradeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aManagedUnitIsPlayedOnThePrints() {
        val at = 1_000_000L
        val e = at + 6_000L
        // entry 1.0, runs to 2.0 (arms the trail), falls through 1.70 -> trail exit at the print 1.60
        val run = listOf(at + 1_000L to 0.9, e to 1.0, e + 10_000L to 1.5, e + 20_000L to 2.0, e + 30_000L to 1.60)
        assertEquals(60.0 - 3.0, EdgeTruth9248.managedNet9248(run, at)!!, 1e-9)
        // a gap through the stop fills at the print, not at the stop
        val rug = listOf(e to 1.0, e + 10_000L to 0.95, e + 20_000L to 0.40)
        assertEquals(-60.0 - 3.0, EdgeTruth9248.managedNet9248(rug, at)!!, 1e-9)
        // no print within a minute of the decision: not filled
        assertNull(EdgeTruth9248.managedNet9248(listOf(at + 120_000L to 1.0), at))
        // A quote 29 minutes old cannot be carried to a supposed 30-minute completion.
        val flat = listOf(e to 1.0, e + 60_000L to 1.1, e + 31 * 60_000L to 5.0)
        assertNull(EdgeTruth9248.managedNet9248(flat, at))
        // A fresh pre-deadline quote plus a nearby boundary witness can price the horizon; no later peak is borrowed.
        val covered = listOf(e to 1.0, e + 30 * 60_000L - 10_000L to 1.1, e + 30 * 60_000L + 10_000L to 5.0)
        assertEquals(10.0 - 3.0, EdgeTruth9248.managedNet9248(covered, at)!!, 1e-6)
    }

    @Test fun theMeasuredGradeStandsTheModelAside() {
        try {
            EdgeTruth9248.resetForTest9248()
            assertEquals("a test process has no grade: the model keeps its authority", EdgeTruth9248.Grade9248.UNGRADED, EdgeTruth9248.grade9248())
            assertFalse(EdgeTruth9248.separates9248(EdgeTruth9248.seedNeg9248(), EdgeTruth9248.seedPos9248()))
            EdgeTruth9248.seedForTest9248()
            assertEquals(EdgeTruth9248.Grade9248.DOES_NOT_SEPARATE, EdgeTruth9248.grade9248())
            assertTrue(EdgeTruth9248.standsAside9248())
            assertEquals(EdgeModel8537.Call.NONE, EdgeModel8537.callOf(null))
            assertTrue(EdgeTruth9248.statusLine9248().contains("modelCalls=STAND_ASIDE"))
            // the phone's own grade replaces the seed once both sides are full; a separating model binds again
            EdgeTruth9248.gradeDue9248(0L) { _, _, _ -> null }
            val neg = EdgeTruth9248.Side9248(); val pos = EdgeTruth9248.Side9248()
            repeat(300) { neg.add(-10.0 + (it % 3)); pos.add(10.0 + (it % 3)) }
            assertTrue(EdgeTruth9248.separates9248(neg, pos))
            assertFalse("a forecast-gain side that is worse does not separate", EdgeTruth9248.separates9248(pos, neg))
        } finally { EdgeTruth9248.resetForTest9248() }
    }

    @Test fun theGateAndTheCallsReadTheGrade() {
        assertTrue(src("engine/truth/EdgeModel8537.kt").contains("EdgeTruth9248.standsAside9248() -> Call.NONE"))
        val ca = src("engine/truth/CandidateAdmission8136.kt")
        val i = ca.indexOf("if (c.edgeDecisionAt9470 > 0L) EdgeTruth9248.record9248(c.mint, c.lane, v.predPct, c.edgeDecisionAt9470, chosen, if (c.live) \"LIVE\" else \"PAPER\", v.modelKey)")
        assertTrue(i > 0 && i < ca.indexOf("val call = EdgeModel8537.callOf(v)"))
        assertTrue(src("engine/truth/LaunchHour8628.kt").contains("internal fun prints9248(mint: String, fromMs: Long, toMs: Long): List<Pair<Long, Double>>?"))
        assertTrue(src("engine/TradePath9074.kt").contains("EdgeTruth9248.statusLine9248()"))
    }

    @Test fun theLocalRouteProofOutlivesTheProcess() {
        val p = PumpLocalProof9117
        p.resetForTest9117()
        try {
            repeat(p.PROVEN_AFTER_9117) { p.noteSellChain9206(null, amm = false) }
            assertFalse("three landed sells prove the sell", p.mustSimulateSell9206())
            repeat(p.PROVEN_AFTER_9117) { p.noteChain9127(null) }
            assertFalse("three landed buys prove the buy", p.mustSimulate9117())
            assertEquals("3,3,0", p.stored9248())
            p.resetForTest9117()
            assertTrue(p.mustSimulateSell9206())
            p.restore9248("3,3,0")
            assertFalse("restored after a restart", p.mustSimulateSell9206())
            assertFalse(p.mustSimulate9117())
            p.resetForTest9117(); p.restore9248("garbage"); assertTrue(p.mustSimulateSell9206())
        } finally { p.resetForTest9117() }
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 353. Graded on the real paths (9248)"))
    }
}
