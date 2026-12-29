package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9257 — owner, 4 Dec 18:51: "it should be and was designed to be grading tokens in real time on board the app and phone";
 * PROJECT_SNIPER / MOONSHOT / CORE carried the bot live. (1) A lane's first look at a pump.fun coin replays its whole witnessed
 * history from the phone's own record into the lanes' tape. (2) In those three lanes a forming run passes the chase rule in
 * paper; live takes it once its passes paid on their own prints ("paper first").
 */
class Aate9257LanesGradeOnThePhoneTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aCoinIsHydratedOnceThenAgainAfterHalfAnHour() {
        val now = 1_800_000_000_000L
        assertTrue(HeliusCurveTape8354.hydrateDue9257(null, now))
        assertFalse(HeliusCurveTape8354.hydrateDue9257(now - 29 * 60_000L, now))
        assertTrue(HeliusCurveTape8354.hydrateDue9257(now - 30 * 60_000L, now))
    }

    @Test fun onlyCurvePrintsAreReplayedAsCurvePrints() {
        assertTrue(HeliusCurveTape8354.curveFeed9257(HeliusCurveTape8354.SRC_HELIUS_CURVE_8354))
        assertTrue(HeliusCurveTape8354.curveFeed9257(TradeTape8100.SRC_CURVE_8169))
        assertFalse("a pool print keeps its own venue", HeliusCurveTape8354.curveFeed9257(TradeTape8100.SRC_PUMPSWAP_8169))
        assertFalse(HeliusCurveTape8354.curveFeed9257(""))
    }

    @Test fun theFormingRunPassesPaperFirst() {
        val g = LiveEdgeGate7877
        assertEquals(setOf("PROJECT_SNIPER", "MOONSHOT", "CORE"), g.FORMING_RUN_LANES_9257)
        // V5.0.9845 (R304): live passes on the coin's own run now, never on a lane's pooled record
        assertTrue("paper, listed lane, forming run", g.formingRunPasses9257(true, true, paper = true, coinOwn = false))
        assertFalse("live without its own buyers now", g.formingRunPasses9257(true, true, paper = false, coinOwn = false))
        assertTrue("live with its own buyers now", g.formingRunPasses9257(true, true, paper = false, coinOwn = true))
        assertFalse("no forming run", g.formingRunPasses9257(true, false, paper = true, coinOwn = true))
        assertFalse("another lane", g.formingRunPasses9257(false, true, paper = true, coinOwn = true))
    }

    @Test fun livePassNeedsAPayingRecordOnRealPrints() {
        fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s -> repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }
        assertFalse(PerCoinTruth9256.passProvenPure9257(null))
        assertFalse("under 100 passes", PerCoinTruth9256.passProvenPure9257(side(99, 50.0, 10.0)))
        assertTrue(PerCoinTruth9256.passProvenPure9257(side(100, 20.0, 40.0)))
        assertFalse("inside two SE of zero", PerCoinTruth9256.passProvenPure9257(side(100, 5.0, 40.0)))
    }

    @Test fun wired() {
        val tape = src("network/HeliusCurveTape8354.kt")
        val replay = tape.substringAfter("private fun replayPrecare8751(").substringBefore("val saved = ")
        assertTrue("the whole history first, then the pre-care buffer", replay.contains("hydrate9257(mint, nowMs)"))
        assertTrue(tape.contains("com.lifecyclebot.engine.truth.LaunchHour8628.history9257(mint, nowMs - HYDRATE_WINDOW_MS_9257, HYDRATE_MAX_9257)"))
        assertTrue(tape.contains("witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED, historyOnly8751 = true,"))
        assertTrue(src("engine/truth/LaunchHour8628.kt").contains("SELECT t,p,side,v,r,src,w,s,venue FROM trade WHERE m=? AND t >= ? ORDER BY t DESC LIMIT ?"))
        val gate = src("engine/truth/LiveEdgeGate7877.kt")
        val chase = gate.substringAfter("internal fun chaseRefusal8397(").substringBefore("val offHigh8516 = ")
        assertTrue(chase.contains("if (formingRunPass9257(ts, lane, nowMs)) return null"))
        assertTrue(src("engine/TradePath9074.kt").contains("HeliusCurveTape8354.hydrateLine9257()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 362. The lanes grade each coin on everything the phone saw (9257)"))
    }
}
