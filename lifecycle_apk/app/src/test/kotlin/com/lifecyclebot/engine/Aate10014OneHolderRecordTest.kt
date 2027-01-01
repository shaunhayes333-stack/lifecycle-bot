package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.LiveRugRiskGate6405
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.10014 (R418) — the live buy reads holders and liquidity from the coin's one record, and a blank never scores.
 *
 * 1 Jan 18:17 report (5.0.10013): LIVE_RUG_RISK_HARD_BLOCK_6405 was the top buy fail (EYeqDo +511 %, FAXTtQ +303 %). The
 * entry advisors walked the outside providers for holders (403 / throttled), stamped "holder cascade blind" (+2 of the 3
 * points that block) while the coin's own RPC top-10 read sat in its safety report.
 */
class Aate10014OneHolderRecordTest {
    private val now = 1_798_791_000_000L

    @Test fun theSafetyReportsRpcTop10IsTheCoinsHolderRecord() {
        val ts = TokenState(mint = "EYeqDohSAZXmx76Je4zh8eMZDyyTNe7BVE3jXpB6pump", symbol = "EYeqDo")
        ts.safety = SafetyReport(topHolderPct = 22.0, checkedAt = now - 5_000L)
        val rec = PreTradeHardGate.holderRecord10014(ts, now)
        assertEquals(22.0, rec!!, 1e-9)
    }

    @Test fun anUnreadCoinHasNoHolderRecordAndScoresNothing() {
        val ts = TokenState(mint = "FAXTtQiLoDhQA7HgRt7i9oP1u2PRy7f5pGTsr1hHiML9", symbol = "FAXTtQ")
        assertNull(PreTradeHardGate.holderRecord10014(ts, now))
        assertNull(PreTradeHardGate.liquidityRecord10014(ts))
        val v = LiveRugRiskGate6405.evaluate(ts.mint, ts.symbol, "MOONSHOT", LiveRugRiskGate6405.Signals(
            advisorLabels = listOf("PROVIDER_PROOF_HOLDER_CASCADE_BLIND"), topHolderConcentrationPct = null,
            liquidityUsd = null, lastSellPressurePct = 0.0, mintAuthorityLive = false, freezeAuthorityLive = false, isPaper = false))
        assertFalse(v.block)
        assertEquals(0, v.score)
    }

    @Test fun aReadFactStillBlocks() {
        // FAXTtQ's own read liquidity ($1,267, +2) with a read 45 % top holder (+1) = 3: blocked on facts
        val v = LiveRugRiskGate6405.evaluate("FAXTtQ", "FAXTtQ", "MOONSHOT", LiveRugRiskGate6405.Signals(
            advisorLabels = emptyList(), topHolderConcentrationPct = 45.0, liquidityUsd = 1_267.0,
            lastSellPressurePct = 0.0, mintAuthorityLive = false, freezeAuthorityLive = false, isPaper = false))
        assertTrue(v.block)
        assertEquals(3, v.score)
    }

    @Test fun theOldProviderWalkAndItsBypassesAreGone() {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.exists() }
        val ex = File(root, "com/lifecyclebot/engine/Executor.kt").readText()
        assertFalse(ex.contains("ProviderProofWalker.Field.HOLDER_CONCENTRATION_PCT"))
        assertFalse(ex.contains("ProviderProofWalker.Field.LIQUIDITY_USD"))
        assertFalse(ex.contains("softAdvisor(\"PROVIDER_PROOF_HOLDER_CASCADE_BLIND\""))
        assertFalse(ex.contains("provenWinnerHolderRelax4595"))
        assertFalse(ex.contains("apiDegradedHolderBypass6042"))
        assertTrue(ex.contains("topHolderConcentrationPct = PreTradeHardGate.holderRecord10014(ts),"))
        assertTrue(ex.contains("liquidityUsd = PreTradeHardGate.liquidityRecord10014(ts),"))
        val guard = File(root, "com/lifecyclebot/engine/ImmediateCollapseGuard.kt").readText()
        assertFalse(guard.contains("ADVISOR_CASCADE_BLIND"))
    }
}
