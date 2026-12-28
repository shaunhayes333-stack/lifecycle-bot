package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.EarlyProbation9751
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9751 (R233) — an early launch waits in probation until 2 SOL more is bought than sold after its opener's seconds. */
class Aate9751EarlyProbationTest {
    private val cd = ChartDirection9607
    private val born = 1_798_340_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun before() = reset()
    @After fun after() = reset()
    private fun reset() {
        EarlyProbation9751.resetForTest(); ChartTurn9727.resetForTest(); ChartTurn9727.moneyCame = cd::moneyCame9751
    }

    /** Trades as (seconds after birth, SOL, buy). */
    private fun tape(vararg t: Triple<Double, Double, Boolean>, cap: Int = 800) = TradeTape8100.TapeBuf9652(16, cap).also { q ->
        t.forEachIndexed { i, (s, sol, buy) ->
            val at = born + (s * 1_000).toLong()
            q.insertOrdered(at, 3e-8 * (1 + i * 0.001), sol, buy, false, 0, 0, at, 0.0, false, false)
        }
    }
    private fun read(q: TradeTape8100.TapeBuf9652, s: Long) = cd.runOf9744(q, born + s * 1_000L)

    @Test fun anOpenersOwnBuyIsNotMoney() {
        // DkTQGi, 26 Dec: 13.3 SOL from the opener, then dust. Bought live, sold -53 %.
        val r = read(tape(Triple(0.0, 13.3, true), Triple(0.4, 0.5, true), Triple(20.0, 0.02, true), Triple(40.0, 0.03, true)), 60)
        assertEquals(0.05, r.outsideSol9751, 1e-9); assertEquals(0L, r.moneyAtMs9751)
        assertEquals(cd.EARLY_REASON_9751, cd.earlyWait9751(r))
    }

    @Test fun twoSolNetFromTheMarketIsTheTrigger() {
        val q = tape(Triple(0.0, 3.3, true), Triple(5.0, 1.5, true), Triple(9.0, 0.4, false), Triple(12.0, 0.8, true), Triple(15.0, 0.2, true))
        assertEquals("1.9 SOL net is not yet it", cd.EARLY_REASON_9751, cd.earlyWait9751(read(q, 13)))
        val r = read(q, 16)
        assertEquals(2.1, r.outsideSol9751, 1e-9); assertEquals(born + 15_000L, r.moneyAtMs9751); assertNull(cd.earlyWait9751(r))
        val sold = tape(Triple(0.0, 3.3, true), Triple(5.0, 3.0, true), Triple(9.0, 1.5, false))
        assertEquals("money that left again is not there", cd.EARLY_REASON_9751, cd.earlyWait9751(read(sold, 10)))
    }

    @Test fun anUnreadTapeIsNotAWait() {
        assertNull(cd.earlyWait9751(null))
        assertNull(cd.earlyWait9751(ChartDirection9607.Run9744(0L, 0, false)))
    }

    @Test fun anUnreadPrefixDoesNotReleaseAnAlreadyParkedCoin() {
        val q = tape(Triple(0.0, 5.0, true), Triple(5.0, 0.1, true), Triple(6.0, 0.1, true))
        q.removeFirst()
        q.removeFirst()
        q.insertOrdered(born + 1_000L, 3e-8, 0.1, true, false, 0, 0, born + 7_000L, 0.0, false, false)
        val unread = read(q, 8)
        assertTrue(unread.outsideSol9751.isNaN())
        assertNull(cd.earlyWait9751(unread))
        assertFalse(cd.hasOutsideMoney9751(null))
        assertFalse(cd.hasOutsideMoney9751(unread))
        assertFalse(cd.hasOutsideMoney9751(unread.also { it.outsideSol9751 = Double.POSITIVE_INFINITY }))

        EarlyProbation9751.hold("A", born, born + 8_000L)
        val below = read(tape(Triple(0.0, 7.0, true), Triple(5.0, 1.5, true)), 9)
        assertTrue(EarlyProbation9751.holds("A", born + 9_000L) { _, _ -> cd.hasOutsideMoney9751(below) })
        assertTrue(EarlyProbation9751.holds("A", born + 10_000L) { _, _ -> cd.hasOutsideMoney9751(null) })
        val crossing = read(tape(Triple(0.0, 7.0, true), Triple(5.0, 2.0, true)), 11)
        assertFalse(EarlyProbation9751.holds("A", born + 11_000L) { _, _ -> cd.hasOutsideMoney9751(crossing) })
        assertFalse(EarlyProbation9751.parked("A"))
    }

    @Test fun theSumSurvivesTheRing() {
        val trades = Array(60) { Triple(if (it == 0) 0.0 else 4.0 + it, if (it == 0) 9.0 else 0.1, true) }
        val whole = read(tape(*trades), 70); val ring = read(tape(*trades, cap = 16), 70)
        assertEquals(5.9, whole.outsideSol9751, 1e-9); assertEquals(whole.outsideSol9751, ring.outsideSol9751, 1e-9)
        assertEquals(whole.moneyAtMs9751, ring.moneyAtMs9751)
    }

    @Test fun theFirstWaveStartsWhenTheMoneyComes() {
        // three dust buys by 5 s, one completed swing, real money at 60 s: 70 s is 10 s into its wave, not 65 s late
        val r = ChartDirection9607.Run9744(born + 5_000L, 1, false).also { it.moneyAtMs9751 = born + 60_000L }
        assertEquals(cd.SAME_RUN_REASON_9744, cd.runWait9744(r, born + 70_000L))
        assertNull(cd.runWait9744(r.fromMoney9751(), born + 70_000L))
        assertEquals("and it ends 30 s later", cd.SAME_RUN_REASON_9744, cd.runWait9744(r.fromMoney9751(), born + 91_000L))
    }

    @Test fun aHeldCoinLeavesOnlyOnItsMoneyOrAtAnHour() {
        EarlyProbation9751.hold("A", born, born + 20_000L)
        assertTrue(EarlyProbation9751.holds("A", born + 90_000L) { _, _ -> false })
        assertFalse("never parked", EarlyProbation9751.holds("B", born) { _, _ -> false })
        assertFalse(EarlyProbation9751.holds("A", born + 95_000L) { _, _ -> true })
        assertFalse("released once", EarlyProbation9751.parked("A"))
        EarlyProbation9751.hold("C", born, born + 20_000L)
        assertFalse(EarlyProbation9751.holds("C", born + 3_600_001L) { _, _ -> false })
    }

    @Test fun theTradeThatBringsTheMoneyWakesItOnce() {
        var fired = 0
        ChartTurn9727.dispatchGreen = { _, w -> fired++; w.taken() }
        ChartTurn9727.moneyCame = { _, _ -> false }
        ChartTurn9727.refused("M", cd.EARLY_REASON_9751, born)
        assertFalse("a green chart alone does not wake it", ChartTurn9727.onTrade("M", born + 5_000L) { _, _ -> true })
        assertFalse("55 min on it still waits, no wake spent", ChartTurn9727.onTrade("M", born + 3_300_000L) { _, _ -> true })
        assertEquals(0, fired)
        val w = ChartTurn9727.Wait(born, true, born, 0)
        assertFalse(ChartTurn9727.due(w, born + 3_300_000L)); w.needsMoney = true; assertTrue(ChartTurn9727.due(w, born + 3_300_000L))
    }

    @Test fun probationDispatchConservesTheWakeUntilAReLookOwnsIt() {
        val bot = src("engine/BotService.kt")
        val promoteDispatch = bot.substringAfter("val (symbol, name) = com.lifecyclebot.engine.market.LaunchTape7921.symbolName8945(mint)")
            .substringBefore("// V5.0.8957 — a coin whose missing inputs")
        assertTrue(promoteDispatch.contains("onceKey8945 = wake.key, chartWake = wake"))
        // 5.0.9756: every end of the job that did not hand the wake on gives it back, a cancelled job included
        assertTrue(promoteDispatch.contains("job.invokeOnCompletion { if (!handedToPromotion.get()) wake.retry() }"))
        assertTrue(promoteDispatch.indexOf("handedToPromotion.set(true)") in 1 until promoteDispatch.indexOf("onceKey8945 = wake.key, chartWake = wake"))
        assertFalse(promoteDispatch.contains("wake.taken()"))
        val promotion = bot.substringAfter("private fun promoteHotLaunchNow7921(")
            .substringBefore("private fun catastrophicConfirmed7927(")
        assertTrue(promotion.contains("RuntimeModeAuthority.isLive() && chartWake.current()"))
        assertTrue(promotion.contains("curveAnswer9327 = curveAnswer9327, chartWake = chartWake"))
        assertTrue(promotion.substringAfter("if (!handedToFastLane9321)").contains("chartWake?.retry()"))
    }

    @Test fun theLiveReadThePassAndProbationAllUseIt() {
        val chart = src("engine/truth/ChartDirection9607.kt")
        assertTrue("V5.0.9805 (R265/R266): one function the replay runs", chart.contains("val flowWait = flowWait9805(early, direction, wave, share)") && chart.contains("early ?: wave?.let { liveDemandWait(it)"))
        assertTrue(chart.contains("val early = if (completeLaunchHistory) earlyWait9751(run) else null") && chart.contains("return early ?: runWait9744(run.fromMoney9751(), nowMs)"))
        val reg = src("engine/GlobalTradeRegistry.kt")
        assertTrue(reg.substringAfter("fun promoteFromProbation(").substringBefore("probation.remove(mint)").contains("EarlyProbation9751.holds("))
        val bot = src("engine/BotService.kt")
        assertTrue("live only, never a held coin", bot.contains("if (!ts.position.isOpen && !cfg.paperMode && earlyToProbation9751(ts)) return cycleExit8869(\"EARLY_PROBATION_9751\")"))
        assertTrue(bot.substringAfter("private fun earlyToProbation9751(").substringBefore("private fun dropBanned9726(").contains("GlobalTradeRegistry.isMintHeldAnywhere(ts.mint)"))
        assertTrue(bot.contains("GlobalTradeRegistry.promoteFromProbation(mint, \"OWN_TRIGGER_9751\")"))
        assertTrue(FreshLaunchIntake8303.calledForDecision9729(ChartTurn9727.ORIGIN, 500.0))
    }
}
