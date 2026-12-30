package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.InputLanded9411
import com.lifecyclebot.engine.truth.OwnTape9893
import com.lifecyclebot.engine.truth.OwnTape9893.Control9893
import com.lifecyclebot.engine.truth.ProofLanded9409
import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import com.lifecyclebot.v3.scoring.MoonshotTraderAI
import com.lifecyclebot.v3.scoring.ShitCoinTraderAI
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * V5.0.9893 (R910-R914) — MOONSHOT, SHITCOIN and EXPRESS read each coin's own trades and read it again on its next print.
 * Every case is a named coin from the 29 Dec 04:46 report (aate_pipeline_20261229_044641.txt, build 5.0.9842), at what
 * its tape held when the lanes first read it (its "atHeard / atDecision" and "path" rows).
 */
class Aate9893OwnTapeLanesTest {
    private val now = 1_800_000_000_000L
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/" + path).readText()
    private fun p(agoMs: Long, sol: Double, buy: Boolean, px: Double = 1e-6) = Print8128(now - agoMs, px, sol, buy)

    /** 6n4ev4 at its first decision (x3.33, +64 s): 36.91 SOL bought / 25.68 sold, the last minute 28.01 / 13.90. */
    private val sixN4ev4 = OwnTape9893.of9893(listOf(
        p(200_000, 3.00, true, 1.0e-6), p(180_000, 6.00, false, 1.1e-6), p(150_000, 5.90, true, 1.2e-6), p(120_000, 5.78, false, 1.3e-6),
        p(50_000, 14.0, true, 2.0e-6), p(40_000, 7.0, false, 2.5e-6), p(20_000, 14.01, true, 3.2e-6), p(10_000, 6.90, false, 3.33e-6),
    ), now)

    /** 9ZhVhB at its first lane read: 2 buys, 0.28 SOL, nothing sold. */
    private val nineZhVhB = OwnTape9893.of9893(listOf(p(3_000, 0.20, true), p(2_000, 0.08, true)), now)

    /** Starknet at its first decision: 3 buys, 0.04 SOL. */
    private val starknet = OwnTape9893.of9893(listOf(p(9_000, 0.02, true), p(8_000, 0.01, true), p(7_000, 0.01, true)), now)

    @After fun reset() { ProofLanded9409.rerun9409 = null }

    @Test fun theOwnTapeSaysWhoIsTakingTheMove() {
        assertEquals(8, sixN4ev4.prints)
        assertEquals(36.91, sixN4ev4.buySol, 1e-9)
        assertEquals(25.68, sixN4ev4.sellSol, 1e-9)
        assertEquals(28.01, sixN4ev4.lastMinuteBuySol, 1e-9)
        assertEquals(13.90, sixN4ev4.lastMinuteSellSol, 1e-9)
        assertEquals(Control9893.BUYERS, sixN4ev4.control)
        assertEquals(233.0, sixN4ev4.windowChangePct!!, 0.5)
        assertEquals("2 prints cannot state a buy share", Control9893.UNREAD, nineZhVhB.control)
        assertEquals(Control9893.UNREAD, starknet.control)
        assertNull(starknet.windowChangePct)
        val sold = OwnTape9893.of9893(listOf(p(200_000, 5.0, true), p(150_000, 1.0, false), p(100_000, 1.0, false),
            p(50_000, 1.0, true), p(30_000, 3.0, false), p(10_000, 3.0, false)), now)
        assertEquals("more SOL sold in the window", Control9893.SELLERS, sold.control)
        val lastMinuteSold = OwnTape9893.of9893(listOf(p(200_000, 9.0, true), p(150_000, 1.0, false), p(100_000, 1.0, true),
            p(50_000, 1.0, true), p(30_000, 2.0, false), p(10_000, 2.0, false)), now)
        assertEquals("the last minute is being sold", Control9893.SELLERS, lastMinuteSold.control)
        val outside = OwnTape9893.of9893(listOf(p(400_000, 50.0, true), p(10_000, 1.0, false, 1e-6).copy(priceOnly = true)), now)
        assertEquals("older than 5 min and price-only marks are not trades", 0, outside.prints)
    }

    @Test fun moonshotWaitsWhereItScored21OnUnreadInputs() {
        // 9ZhVhB, HNzERF, 6E2mMA, 2TLmZs: 18 (cap) + 3 (liq) + 0 (volume unread) + 0 (buy share unread) = 21 below 30
        val pot = MoonshotTraderAI.unreadPotential9893(SpecialistInputParity8527.VOLUME_UNREAD_9893, Double.NaN)
        assertEquals(30, pot)
        assertTrue(OwnTape9893.waitsOnUnread9893(21, 30, pot))
        assertFalse("read inputs that cannot reach the bar refuse", OwnTape9893.waitsOnUnread9893(21, 30,
            MoonshotTraderAI.unreadPotential9893(30, 52.0)))
        assertFalse("a pass is never turned into a wait", OwnTape9893.waitsOnUnread9893(31, 30, pot))
        val wait = OwnTape9893.waitReason9893("MOONSHOT", "score=21/30_vol=unread_bp=unread")
        assertTrue(NativeLaneConstraints8521.missingData8521(wait))
        assertEquals(setOf(InputLanded9411.TAPE_9411), InputLanded9411.kinds9411(wait))
        assertTrue("a hand-off task waiting on it treats it as data", ContinuationRead8348.dataDefer8348(wait))
        // the coin's own tape volume on the provider's scale: 2TLmZs traded ~11 SOL in 2 h; any read tape is at least 30
        assertEquals(30.0, OwnTape9893.ownVolumeScore9893(sixN4ev4.copy(buySol = 1.0, sellSol = 1.0), 190.0)!!, 0.0)
        assertEquals(60.0, OwnTape9893.ownVolumeScore9893(sixN4ev4, 190.0)!!, 0.0)   // 62.59 SOL x $190 = $11.9k
        assertNull(OwnTape9893.ownVolumeScore9893(nineZhVhB, 190.0))
        assertNull(OwnTape9893.ownVolumeScore9893(sixN4ev4, 0.0))
        assertEquals(90.0, OwnTape9893.volumeBand9893(60_000.0), 0.0)
        assertEquals(30.0, OwnTape9893.volumeBand9893(0.0), 0.0)
        assertTrue(src("engine/DataOrchestrator.kt").contains("volScore = com.lifecyclebot.engine.truth.OwnTape9893.volumeBand9893(volume5m.toDouble())"))
    }

    @Test fun moonshotAtItsHighIsOpenWhileItsBuyersTakeIt() {
        // 6n4ev4: refused near_high_8555_px1.00_run221 at x3.33; went x187
        assertNull(MoonshotTraderAI.nearHighReason9893(1.0, 221.0, sixN4ev4.control))
        assertTrue(MoonshotTraderAI.nearHighReason9893(1.0, 221.0, Control9893.SELLERS)!!.startsWith("near_high_sold_into_R911"))
        val wait = MoonshotTraderAI.nearHighReason9893(0.95, 80.0, Control9893.UNREAD)!!
        assertTrue(OwnTape9893.tapeWait9893(wait))
        assertNull("a base at its high stays open", MoonshotTraderAI.nearHighReason9893(0.97, 30.0, Control9893.SELLERS))
        assertNull("off its high nothing is judged here", MoonshotTraderAI.nearHighReason9893(0.80, 300.0, Control9893.SELLERS))
        val m = src("v3/scoring/MoonshotTraderAI.kt")
        assertFalse(m.contains("return MoonshotScore(false, 0, 0.0, \"near_high_8555_px"))
        assertTrue(m.contains("nearHighReason9893(f8555.pxPeak, f8555.runup, own9893.control)?.let { return MoonshotScore(false, 0, 0.0, it) }"))
    }

    @Test fun shitcoinJudgesARunOnItsOwnTradesNotOnOtherCoinsBands() {
        // 6n4ev4: +233 % bought by its buyers is not docked; a run being sold into keeps the dock
        assertEquals(0, ShitCoinTraderAI.momentumScore9893(233.0, sixN4ev4.control))
        assertEquals(-10, ShitCoinTraderAI.momentumScore9893(233.0, Control9893.SELLERS))
        assertEquals(-10, ShitCoinTraderAI.momentumScore9893(233.0, Control9893.UNREAD))
        assertEquals("C44Mhq (locked loser) at -9 % keeps its -15", -15, ShitCoinTraderAI.momentumScore9893(-9.0, Control9893.UNREAD))
        assertEquals("94gHQf (locked loser) flat at -0.5 % keeps its +3", 3, ShitCoinTraderAI.momentumScore9893(-0.5, Control9893.UNREAD))
        // the buy share no longer docks 78 %+ / 85 %+ from a pooled score-band backtest
        assertEquals(18, ShitCoinTraderAI.buyShareScore9893(90.0))
        assertEquals(18, ShitCoinTraderAI.buyShareScore9893(60.0))
        assertEquals(11, ShitCoinTraderAI.buyShareScore9893(52.0))
        assertEquals(0, ShitCoinTraderAI.buyShareScore9893(Double.NaN))
        val s = src("v3/scoring/ShitCoinTraderAI.kt")
        assertFalse(s.contains("buyPressurePct >= 85 -> -8"))
        assertTrue(s.contains("\"OVERHEAT_SOLD_INTO_R912:mom="))
        assertTrue(s.contains("val overheatPenalty = if (memeOnly) 0 else when {"))
    }

    @Test fun shitcoinWaitsWhereItWasRefusedOnUnreadInputs() {
        // Starknet: score 13 < 15 with buy share and momentum unread (3 prints)
        assertTrue(OwnTape9893.waitsOnUnread9893(13, 15, ShitCoinTraderAI.unreadScorePotential9893(false, false, false)))
        // 9ZhVhB: score 25 >= 15, confidence 0 from -8 per unread input; unread now earns and costs nothing
        assertTrue(OwnTape9893.waitsOnUnread9893(0, 15, ShitCoinTraderAI.unreadConfidencePotential9893(false, false)))
        assertFalse(OwnTape9893.waitsOnUnread9893(0, 15, ShitCoinTraderAI.unreadConfidencePotential9893(true, true)))
        val s = src("v3/scoring/ShitCoinTraderAI.kt")
        assertFalse(s.contains("conf -= missing * 8"))
        assertTrue(s.contains("val holderPct9893 = if (holderRead9893) topHolderPct else 0.0"))
        // the 20 % holder default stays for the other lanes; SHITCOIN asks whether a share was measured
        assertNull(SpecialistInputParity8527.observedTopHolderPct9893(null, null, 0.0, 0L, 1_000L))
        assertEquals(20.0, SpecialistInputParity8527.topHolderPct8527(null, null, 0.0, 0L, 1_000L), 0.0)
        assertEquals(42.0, SpecialistInputParity8527.observedTopHolderPct9893(null, 42.0, 0.0, 0L, 1_000L)!!, 0.0)
    }

    @Test(timeout = 10_000L) fun aRunBeingSoldIntoIsRefusedByNameAtTheLane() {
        val sold = OwnTape9893.of9893(listOf(p(200_000, 5.0, true), p(150_000, 1.0, false), p(100_000, 1.0, false),
            p(50_000, 1.0, true), p(30_000, 3.0, false), p(10_000, 3.0, false)), now)
        val old = ShitCoinTraderAI.isPaperMode
        try {
            ShitCoinTraderAI.setTradingMode(true)
            val x = ShitCoinTraderAI.evaluate(mint = "Sold9893Mint", symbol = "SOLD", currentPrice = 1.0,
                marketCapUsd = 80_000.0, liquidityUsd = 25_000.0, topHolderPct = 8.0, buyPressurePct = 40.0, momentum = 60.0,
                volatility = 40.0, tokenAgeMinutes = 20.0, launchPlatform = ShitCoinTraderAI.LaunchPlatform.PUMP_FUN,
                ownTapeRead9893 = sold)
            assertFalse(x.shouldEnter)
            assertTrue(x.reason, x.reason.startsWith("OVERHEAT_SOLD_INTO_R912:mom=60%"))
            val waiting = ShitCoinTraderAI.evaluate(mint = "Unread9893Mint", symbol = "UNRD", currentPrice = 1.0,
                marketCapUsd = 80_000.0, liquidityUsd = 25_000.0, topHolderPct = 8.0, buyPressurePct = 70.0, momentum = 60.0,
                volatility = 40.0, tokenAgeMinutes = 20.0, launchPlatform = ShitCoinTraderAI.LaunchPlatform.PUMP_FUN,
                ownTapeRead9893 = starknet)
            assertTrue(waiting.reason, OwnTape9893.tapeWait9893(waiting.reason))
        } finally { ShitCoinTraderAI.setTradingMode(old) }
    }

    @Test fun expressAThinReadWaitsForTheNextPrint() {
        // HNzERF "NO_CONTINUATION 0.4 %" on 2 prints at 23 s, 6E2mMA "0.3 %" on 1 print at 10 s: thin, not observed
        val hn = ContinuationRead8348.resolve8348(0.0, 0L, 0.0, 0.0, 0, 0.4, null, 23.0 / 60.0, ownTapeRead9893 = false)
        assertEquals(ContinuationRead8348.Source8348.FROM_TAPE, hn.source)
        assertTrue(hn.thin9893)
        assertFalse(hn.observed)
        val defer = ContinuationRead8348.deferMomentum8348("NO_CONTINUATION: 0.4% < 1.0%", hn.observed)!!
        assertEquals(setOf(InputLanded9411.TAPE_9411), InputLanded9411.kinds9411(defer))
        val sixE = ContinuationRead8348.resolve8348(0.0, 0L, 0.0, 0.0, 1, null, 0.3, 10.0 / 60.0, ownTapeRead9893 = false)
        assertEquals(ContinuationRead8348.Source8348.FROM_LAUNCH, sixE.source)
        assertFalse(sixE.observed)
        // a read tape stands: the same 0.4 % on 6+ prints is a reading, and its refusal stands
        assertTrue(ContinuationRead8348.resolve8348(0.0, 0L, 0.0, 0.0, 0, 0.4, null, 0.4, ownTapeRead9893 = true).observed)
        // 9ZhVhB: birth unknown, a read own tape gives the coin's own move instead of nothing
        val unknownAge = ContinuationRead8348.resolve8348(0.0, 0L, 0.0, 0.0, 0, null, null, null,
            ownTapeRead9893 = true, ownWindowChangePct9893 = 233.0)
        assertEquals(ContinuationRead8348.Source8348.FROM_TAPE, unknownAge.source)
        assertEquals(233.0, unknownAge.pct, 0.0)
        assertTrue(unknownAge.observed)
        assertEquals(ContinuationRead8348.Source8348.UNOBSERVED,
            ContinuationRead8348.resolve8348(0.0, 0L, 0.0, 0.0, 0, null, null, null, ownTapeRead9893 = false).source)
        // a provider's hour change is not the coin's own tape: it is never thin
        assertTrue(ContinuationRead8348.resolve8348(0.3, 1L, 0.0, 0.0, 0, null, null, 90.0, ownTapeRead9893 = false).observed)
        assertFalse(ContinuationRead8348.momentumObserved8348(0.0, 0L, 0, hn))
    }

    @Test fun theNextPrintRunsTheCoinAgainForItsLaunchHour() {
        val runs = mutableListOf<String>()
        ProofLanded9409.rerun9409 = { m, _ -> runs += m }
        val m = "9ZhVhBQAXQ8WGk6Ez8rtGokEodAviQMcbP364eXupump9893"
        val t = 5_000_000L
        InputLanded9411.noteOpinions9411(m, listOf(OwnTape9893.waitReason9893("MOONSHOT", "score=21/30")), t)
        // 9ZhVhB's next print came at 9 min 50 s: past the old 300 s memory, inside the launch hour
        InputLanded9411.landed9411(m, InputLanded9411.TAPE_9411, t + 590_000L)
        assertEquals(listOf(m), runs)
        InputLanded9411.landed9411(m, InputLanded9411.TAPE_9411, t + 600_000L)
        assertEquals("answered once; noted again only if the lanes still wait", 1, runs.size)
        InputLanded9411.noteOpinions9411(m, listOf("NATIVE_MOMENTUM_UNOBSERVED_DEFER_8236:NO_CONTINUATION"), t)
        InputLanded9411.landed9411(m, InputLanded9411.TAPE_9411, t + 61L * 60_000L)
        assertEquals("past the launch hour the wait is gone", 1, runs.size)
        assertTrue(InputLanded9411.line9411().contains("TAPE{landedOnDeferred="))
        assertTrue(src("engine/truth/TradeTape8100.kt").contains(
            "if (!inferred) try { InputLanded9411.landed9411(mint, InputLanded9411.TAPE_9411, recvMs) } catch (_: Throwable) {}"))
        assertTrue(InputLanded9411.wanted9411(t, t + 59L * 60_000L, InputLanded9411.BIRTH_9411))
        assertFalse("supply keeps its 300 s", InputLanded9411.wanted9411(t, t + 300_001L, InputLanded9411.MCAP_9411))
    }
}
