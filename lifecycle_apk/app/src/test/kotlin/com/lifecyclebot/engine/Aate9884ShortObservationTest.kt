package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.ShortObservation9884 as Watch
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** Named-case shapes use only recorded pre-buy counts; timestamps between observations are synthetic.
 * No recorded late sale, peak, or return may be used to qualify a buy. */
class Aate9884ShortObservationTest {
    private val t = 1_798_620_464_000L
    private val mint = "ShortObservationTest9884pump"
    private fun tick(m: String, ms: Long, sol: Double, buy: Boolean = true) =
        Tape.note8100(m, 0.000001, sol, buy, t + ms)
    private fun signed(m: String, ms: Long, w: Char) =
        BuyerFlow8666.note(m, w.toString().repeat(32), .05, true, t + ms, "sig-$m-$ms-$w")
    @Before fun before() { Watch.resetForTest(); ChartTurn9727.resetForTest(); Tape.resetForTest8100(); BuyerFlow8666.clearForTest() }
    @After fun after() = before()

    @Test fun sparseObservedCandidateWaitsWithoutChartGateAndResumesOnNewProof() {
        val ts = TokenState(mint = mint)
        // TENEO shape: at admission five tape rows, three buys .02 SOL;
        // do not reconstruct absent data or use its subsequent -7.09% result.
        repeat(3) { tick(mint, it * 1_000L, .02 / 3) }
        repeat(2) { tick(mint, 3_000L + it * 1_000, .0001, false) }
        assertEquals(Watch.REASON, Watch.review(ts, t + 5_000))
        ChartTurn9727.refused(mint, Watch.REASON, t + 5_000)
        var wakes = 0
        ChartTurn9727.dispatchGreen = { _, w -> wakes++; w.taken() }
        tick(mint, 6_000, .05); signed(mint, 6_000, 'A')
        tick(mint, 7_000, .05); signed(mint, 7_000, 'B')
        tick(mint, 8_000, .05); signed(mint, 8_000, 'C')
        assertFalse(ChartTurn9727.onTrade(mint, t + 8_000) { _, _ -> true })
        assertFalse("clock alone is not proof", ChartTurn9727.onTrade(mint, t + 20_000) { _, _ -> true })
        tick(mint, 21_000, .05); signed(mint, 21_000, 'C')
        // A declined worker keeps the same wake; a flat/negative chart is irrelevant.
        ChartTurn9727.dispatchGreen = { _, w -> w.retry() }
        assertFalse(ChartTurn9727.onTrade(mint, t + 21_000) { _, _ -> false })
        ChartTurn9727.dispatchGreen = { _, w -> wakes++; w.taken() }
        assertTrue(ChartTurn9727.onTrade(mint, t + 21_500) { _, _ -> false })
        assertEquals(1, wakes)
        assertNull(Watch.review(ts, t + 21_500))
        assertFalse(Watch.parked(mint, t + 21_500))
    }

    @Test fun matureStrongUnreadAndOtherMintsKeepTheirOrdinaryDoors() {
        val clear = "MatureObservation9884pump"
        repeat(30) { tick(clear, it * 1_000L, .05) }
        assertNull(Watch.review(TokenState(mint = clear), t + 30_000))
        val strong = "StrongObservation9884pump"
        repeat(3) { tick(strong, it * 1_000L, 1.0) }
        assertNull(Watch.review(TokenState(mint = strong), t + 3_000))
        assertNull(Watch.review(TokenState(mint = "NoTape9884pump"), t + 5_000))
        assertNull(Watch.review(TokenState(mint = "NotPump9884"), t + 5_000))
        val stale = "OldHistory9884pump"
        tick(stale, 0, .01)
        tick(stale, 100_000, .01)
        assertNull(Watch.review(TokenState(mint = stale), t + 101_000))
    }

    @Test fun noBorrowedTimeOrOtherMintCanReleaseIt() {
        val w = Watch.Wait(t, t + 5_000)
        assertFalse(Watch.ready(w, Watch.Sample(t, t + 21_000, 10, 1.0), t + 21_000, false))
        assertFalse(Watch.ready(w, Watch.Sample(t, t + 19_999, 10, 1.0), t + 21_000, true))
        assertFalse(Watch.ready(w, Watch.Sample(t, t + 22_000, 10, 1.0), t + 21_000, true))
        assertFalse(Watch.ready(w, Watch.Sample(t, t + 21_000, 10, 1.0), t + 28_000, true))
        assertTrue(Watch.ready(w, Watch.Sample(t, t + 21_000, 10, 1.0), t + 21_000, true))
        for (r in listOf(ChartDirection9607.RED_REASON_9607, ChartDirection9607.HIGH_REASON_9607,
            ChartDirection9607.TURN_WAIT_9750, ChartDirection9607.NO_BUYERS_REASON_9735))
            assertNull(ChartDirection9607.executionWait9884(r, Double.NaN, false))
    }

    @Test fun actualLiveAdmissionAndSigningShareTheWatchWithoutChangingExit() {
        val admission = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(admission.indexOf("LaunchEdge9275.gate9275") < admission.indexOf("ShortObservation9884.review"))
        assertTrue(admission.contains("!candidate.live || !d.admitted || FdgGate8365.shadowOnly8393()"))
        val plan = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        assertTrue(plan.contains("RuntimeModeAuthority.isLive() && ShortObservation9884.holds"))
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("ShortObservation9884.holds(ts.mint, now)"))
    }
}
