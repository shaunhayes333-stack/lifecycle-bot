package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.engine.truth.StrongTrail9231
import com.lifecyclebot.network.JitoTipFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9231 — owner, 4 Dec 01:15 / 01:18: "the pump launched coins with a x stock pair … or token pairs. the rest of the
 * pumpfun ecosystem basically". Measured first: the runner trees' walk-forward picks on paired-asset coins n51 -13.3 % ± 5.6
 * (SOL coins n166 +28.0 % ± 9.8); so paired coins are scored and graded in their own record and arm only on it. With them:
 * the launch exports name each coin's quote, the Jito tip never blocks a buy, and every LIVE STRONG coin under $100k is
 * followed to the check that stops it.
 */
class Aate9231PairedMarketAndStrongTrailTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theTipNeverBlocksABuy() {
        assertTrue(JitoTipFetcher.refreshDue9231(100_000L, 0L, 0L))
        assertFalse("fresh cache", JitoTipFetcher.refreshDue9231(100_000L, 90_000L, 0L))
        assertFalse("a failure backs off 15 s", JitoTipFetcher.refreshDue9231(100_000L, 0L, 90_000L))
        val s = src("network/JitoTipFetcher.kt")
        val body = s.substring(s.indexOf("fun getDynamicTip("), s.indexOf("private const val FAIL_BACKOFF_MS_9231"))
        assertTrue(body.contains("refreshAsync9231(now)"))
        assertFalse("no network call on the caller's thread", body.contains("fetchFromApi()"))
        assertTrue(src("engine/truth/LearningResetSweep7781.kt").contains("JitoTipFetcher.getDynamicTip(0L)"))
    }

    @Test fun quoteIdentityBelongsToThePickNotTheMint() {
        val h = RunnerHunter9230
        h.resetForTest9230()
        val mint = "Pair9231AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
        val now = System.currentTimeMillis()
        try {
            h.pairedPickForTest9231(mint, RunnerHunter9230.Pick9230(now, 1e-5, 30.0, 1, 120.0))
            assertNull(h.activePickCapSol9462(mint, now))
            val old = requireNotNull(h.evidence9230(mint, now)?.hunterPick)
            h.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1e-5, 22.0, 1, 160.0))
            assertEquals(160.0, h.activePickCapSol9462(mint, now)!!, 0.0)
            assertEquals(22.0, h.fireRecord9230(mint, now)!!, 0.0)
            assertEquals(false, h.bandAnswer9230(old, mint, 1e-5, now))
        } finally { h.resetForTest9230() }
    }

    @Test fun pairedPicksArmOnlyOnTheirOwnProvenRecord() {
        RunnerHunter9230.resetForTest9230()
        assertFalse(RunnerHunter9230.pairedProves9231(59, 20.0, 1.0))
        assertFalse(RunnerHunter9230.pairedProves9231(80, 5.0, 3.0))
        assertTrue(RunnerHunter9230.pairedProves9231(80, 7.0, 3.0))
        val mint = "Pair9231AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
        val now = System.currentTimeMillis()
        RunnerHunter9230.pairedPickForTest9231(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, 30.0, 1, 120.0))
        // superseded by V5.0.9561 (R155) — was "shadow until proven" on the pooled paired book; the pick stands on its own score
        assertTrue(RunnerHunter9230.liveFire9230(mint, now))
        assertEquals(30.0, RunnerHunter9230.fireRecord9230(mint, now)!!, 1e-9)
        repeat(RunnerHunter9230.MIN_FORWARD_N_9230) { RunnerHunter9230.gradePairedForTest9231(if (it % 2 == 0) 40.0 else -10.0, 0.5) }
        assertTrue(RunnerHunter9230.pairedArmed9231())
        assertEquals("the paired book supplies the spread only", 30.0, RunnerHunter9230.fireRecord9230(mint, now)!!, 1e-9)
        assertEquals(RunnerHunter9230.MIN_FORWARD_N_9230.toDouble(), RunnerHunter9230.recordFor9231(mint)[0], 0.0)
        RunnerHunter9230.resetForTest9230()
        val s = src("engine/truth/RunnerHunter9230.kt")
        assertFalse("paired coins are no longer skipped", s.contains("{ nonSol.incrementAndGet(); return }"))
        assertTrue(s.contains("pairedNow9231(c)"))
    }

    @Test fun everyLaunchRowNamesItsQuote() {
        val s = src("engine/truth/LaunchHour8628.kt")
        assertTrue(s.contains("put(\"mkt9107\", key).put(\"quoteMint\", quote ?: \"\")"))
        assertTrue(s.contains("return market9231(JSONObject().put(\"kind\", \"PATH_8741\")"))
        assertTrue(s.contains("return market9231(JSONObject().put(\"kind\", \"FACTS_8840\")"))
    }

    @Test fun aStrongCoinIsFollowedToWhereItStops() {
        StrongTrail9231.resetForTest9231()
        val now = 1_000_000L
        assertTrue(StrongTrail9231.strong9231("x perTokenStrong9144 verdict=STRONG rank=0.91", "SPECIFIC_EDGE"))
        assertTrue(StrongTrail9231.strong9231("", "PER_TOKEN_STRONG_9144"))
        assertFalse(StrongTrail9231.strong9231("perTokenStrong9144 verdict=MIDDLE", "X"))
        StrongTrail9231.onAdmission9231("big", "MOONSHOT", 250_000.0, true, "ADMIT", "PER_TOKEN_STRONG_9144", "", now)
        assertNull("over \$100k: no trail", StrongTrail9231.trailForTest9231("big"))
        StrongTrail9231.onAdmission9231("m1", "SHITCOIN", 18_000.0, true, "REFUSE", "MICRO_CAP_HOLDERS_9138", "perTokenStrong9144 verdict=STRONG", now)
        StrongTrail9231.onFdg9231("m1", false, "CANDIDATE_ADMISSION_8136_MICRO_CAP_HOLDERS_9138", now + 2_000L)
        StrongTrail9231.onAuth9231("m1", true, "AUTHORIZED", now + 3_000L)
        StrongTrail9231.onBuyPhase9231("m1", "BUY_CONFIRMED", "", now + 9_000L)
        assertEquals(listOf("+0s@REFUSE:MICRO_CAP_HOLDERS_9138", "+2s@FDG:MICRO_CAP_HOLDERS_9138", "+3s@AUTH_OK", "+9s@BUY_CONFIRMED"),
            StrongTrail9231.trailForTest9231("m1"))
        assertTrue(StrongTrail9231.statusLine9231(now).contains("bought=1"))
        StrongTrail9231.resetForTest9231()
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/CandidateAdmission8136.kt").contains("StrongTrail9231.onAdmission9231(ts.mint, candidate.lane, ts.lastMcap, true"))
        assertTrue(src("engine/FinalDecisionGate.kt").contains("StrongTrail9231.onFdg9231(verdict.mint, verdict.shouldTrade, verdict.blockReason)"))
        assertTrue(src("engine/TradeAuthorizer.kt").contains("StrongTrail9231.onAuth9231(mint, r.isExecutable(), r.reason)"))
        assertTrue(src("engine/LiveTradeLogStore.kt").contains("StrongTrail9231.onBuyPhase9231(mint, phase.name, message)"))
        val p = src("engine/PipelineHealthCollector.kt")
        assertTrue(p.contains("StrongTrail9231.statusLine9231()") && p.contains("JitoTipFetcher.statusLine9231()"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 336. The paired market, the tip and the strong trail (9231)"))
    }
}
