package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.AccountingCorrection9865
import com.lifecyclebot.engine.truth.RetainedStrategyStats9865
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9865RetainedStrategyStatsTest {
    private fun row(id: String, ts: Long, pnl: Double, side: String = "SELL", reason: String = "TEST") =
        Trade(side, "paper", 0.2, 1.0, ts, mint = "same-mint", positionId = id,
            pnlPct = pnl * 100.0, pnlSol = pnl, reason = reason, netPnlSol = pnl)

    private fun stats(rows: List<Trade>, cutoff: Long = Long.MAX_VALUE) =
        RetainedStrategyStats9865.summarize(AccountingCorrection9865.strategyRows(rows), cutoff,
            { it.price > 0.0 }, { it.pnlPct >= 0.5 }, { it.pnlPct <= -2.0 })

    @Test fun exactCorrectionRemovesPriorPartialButNotNextSameMintLot() {
        val oldPartial = row("old", 1000, 0.04, side = "PARTIAL_SELL")
        val current = row("next", 3000, -0.06)
        val correction = row("old", 4000, -0.3, reason = "ORPHANED_LOT_WRITTEN_OFF_8765")
        val raw = listOf(oldPartial, current, correction)
        assertEquals(3, raw.size)
        assertEquals(-0.32, raw.sumOf { it.pnlSol }, 1e-9)
        assertEquals(1, stats(raw).totalSells)
        assertEquals(1, stats(raw).totalLosses)
        assertEquals(-0.06, stats(raw).realizedPnlSol, 1e-9)
        // Later correction invalidates the earlier baseline rather than
        // masquerading as a newly lost post-tune trade.
        assertEquals(1, stats(listOf(oldPartial), 2000).totalWins)
        assertEquals(0, stats(raw, 2000).totalSells)
    }

    @Test fun genuineLossAndPartialRemainAndCutoffDoesNotUseFutureRows() {
        val rows = listOf(row("a", 1000, 0.03, "PARTIAL_SELL"), row("a", 2000, -0.06),
            row("b", 3000, 0.2), row("unproven", 2000, -10.0).copy(price = 0.0))
        assertEquals(2, stats(rows, 2000).totalSells)
        assertEquals(50.0, stats(rows, 2000).winRate, 1e-9)
        assertEquals(-0.03, stats(rows, 2000).realizedPnlSol, 1e-9)
        assertEquals(3, stats(rows).totalSells)
        assertEquals(2, stats(rows).totalWins)
        assertEquals(1, stats(rows).totalLosses)
    }

    @Test fun sourceKeepsCashAuthoritySeparateAndEveryKnownMaturityConsumerOnSample() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val store = File(root, "engine/TradeHistoryStore.kt").readText()
        for (f in listOf("v3/scoring/UnifiedScorer.kt", "v3/scoring/BehaviorAI.kt",
            "engine/LiveMaturityAuthority.kt", "engine/WrRecoveryPartial.kt",
            "v3/scoring/DrawdownCircuitAI.kt")) {
            val text = File(root, f).readText()
            assertTrue(f, text.contains("getStrategyRetainedStats9865()"))
            assertFalse(f, text.contains("TradeHistoryStore.getLifetimeStats()"))
        }
        assertTrue(store.contains("fun getLifetimeStats(): LifetimeSnapshot"))
        assertTrue(store.contains("realizedPnlSol = lifetimeRealizedPnlSol"))
        assertTrue(store.contains("strategyStatsComputing9865.compareAndSet(false, true)"))
        val drawdown = File(root, "v3/scoring/DrawdownCircuitAI.kt").readText()
        assertTrue(drawdown.contains("readSells = { TradeHistoryStore.getAllSells() }"))
        val advisor = File(root, "engine/truth/AdvisorRegressionMonitor6463.kt").readText()
        assertTrue(advisor.contains("getStrategyAuditStats9865(cutoffMs)"))
        assertTrue(advisor.contains("ADVISOR_AUDIT_BASELINE_CHANGED_9865"))
    }
}
