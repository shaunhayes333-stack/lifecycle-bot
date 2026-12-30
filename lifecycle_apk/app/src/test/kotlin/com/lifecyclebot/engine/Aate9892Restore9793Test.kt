package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.ShortObservation9884 as Watch
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9892 — 5.0.9793's setup, hold and stop logic restored where 9880, 9881 and 9885 narrowed it (R920-R923).
 * Each case is one coin's decision-time read; no later peak, sale or return is an input.
 */
class Aate9892Restore9793Test {
    private val noDoors: (String) -> Boolean = { false }
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    /** 613w3AVZ's shape at its buy (5.0.9793, MOONSHOT, stage NO_SETUP): a setup fired on its frame, the menu pick named none. */
    private fun coin613(fired: Set<String>) = Admission.Candidate8136(
        mint = "613w3AVZJB6GAAvmKYQMSLQi5ASi6n6K7F19y8ajpump", lane = "MOONSHOT", selectedSetup = null, stage = "NO_SETUP",
        priceAgeMs = 1_000L, expectedGrossPct = 25.0, costPct = 4.0, costSizeSol = .05,
        genericScore = 80.0, genericFloor = 15.0, nativeQualified8213 = false, nativeSetup8213 = null,
        live = true, liveEdge8114 = "CARRIED_8538", firedSetups8528 = fired,
    )

    @Test fun noSetupRefusesOnlyWhenNothingFiredOnTheCoin() {
        val fired = Admission.decide8136(coin613(setOf("HIGHER_LOW_PULLBACK")), noDoors)
        assertNotEquals(fired.trace.toString(), "LIVE_NO_SETUP_UNPROVEN_9678", fired.reason)
        val none = Admission.decide8136(coin613(emptySet()), noDoors)
        assertEquals(Admission.Terminal8136.REFUSE, none.terminal)
        assertEquals("LIVE_NO_SETUP_UNPROVEN_9678", none.reason)
        assertTrue(Admission.anySetupFired9892(coin613(setOf("HIGHER_LOW_PULLBACK"))))
        assertFalse(Admission.anySetupFired9892(coin613(setOf(""))))
        assertFalse(Admission.anySetupFired9892(coin613(emptySet())))
    }

    @Test fun theLiveFiredSetIsEverySetupThatFiredOnTheCoinsOwnFrame() {
        val adm = src("truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("firedSetups8528 = (try { pb.matchedSetups8083(ts, lane, nowMs).filter(::triggered8535).toSet() }"))
        assertTrue(adm.contains("(if (liveMeme) setOfNotNull(selected, nativeIdentity8650) else emptySet())"))
        assertFalse(adm.contains("val chosenFired"))
        assertEquals(2, Regex("!anySetupFired9892\\(c\\) && !dumpingRunnerAllowed9697").findAll(adm).count())
    }

    @Test fun theHoldReadsVerifiedNetWhenItHasItAndTheCoinsOwnPriceOtherwise() {
        assertEquals(22.1, CoinExit9452.holdReturn9892(22.1, 1.3, 2.0, 1.0), 0.0)
        assertTrue("a known entry fee that eats the gain releases it", CoinExit9452.holdReturn9892(1.2, 1.3, 2.0, 1.0).isNaN())
        assertEquals("paper, or live between quotes: price on entry", 142.0, CoinExit9452.holdReturn9892(null, Double.NaN, 2.42, 1.0), 1e-9)
        assertTrue(CoinExit9452.holdReturn9892(null, Double.NaN, Double.NaN, 1.0).isNaN())
        assertTrue(CoinExit9452.holdReturn9892(null, Double.NaN, 2.0, 0.0).isNaN())
        val exit = src("CoinExit9452.kt")
        assertTrue(exit.contains("val g = holdReturn9892(p?.pnlPct, p?.runnerEntryFeePct ?: Double.NaN, ts.lastPrice, pos.entryPrice)"))
        assertTrue(src("truth/RunnerHold9807.kt").contains("BuyerFlow8666.read(mint, nowMs)"))
    }

    private val t = 1_798_620_464_000L
    private val mint = "FirstWave9892pump"
    private fun tick(ms: Long, sol: Double, buy: Boolean = true) = Tape.note8100(mint, 0.000001, sol, buy, t + ms)
    @Before fun before() { Watch.resetForTest(); ChartTurn9727.resetForTest(); Tape.resetForTest8100(); BuyerFlow8666.clearForTest() }
    @After fun after() = before()

    @Test fun anUnknownBirthLaunchIsReleasedWhenItsFirstWaveComes() {
        assertTrue(Watch.firstWave9892(mint, t) { _, _ -> true })
        assertFalse(Watch.firstWave9892(mint, t) { _, _ -> false })
        assertFalse("a failed read is no wave", Watch.firstWave9892(mint, t) { _, _ -> error("unread") })
        val ts = TokenState(mint = mint)
        // a thin unknown-birth start: three dust buys and two dust sales
        repeat(3) { tick(it * 1_000L, .02 / 3) }
        repeat(2) { tick(3_000L + it * 1_000, .0001, false) }
        assertEquals(Watch.REASON, Watch.review(ts, t + 5_000))
        tick(6_000, .05)
        assertFalse("dust is not the wave", Watch.ready(mint, t + 6_000))
        // its first wave: more than 2 SOL net bought after the opener, on its own tape; no second wave is asked for
        tick(8_000, 2.5)
        assertTrue(Watch.ready(mint, t + 8_000))
        assertNull(Watch.review(ts, t + 8_000))
    }
}
