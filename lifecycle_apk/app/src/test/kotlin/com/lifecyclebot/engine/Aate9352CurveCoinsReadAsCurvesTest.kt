package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.CurveTruth9352
import com.lifecyclebot.engine.truth.PumpFunCoin9032
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9352 — owner, 10 Dec 02:17: "we are reading and handling pumpfun coins wrong"; 02:22: "its not the sell routes its at
 * discovery"; 02:26: "do all 5 please and push to main". 10 Dec 01:59 report (5.0.9349): 473 launch promotions ended
 * NO_PRICE and 406 INTAKE_REFUSED_PRICED; 64 live closes whose largest bot-made win was +13.1 %.
 *  1. an active SOL curve with no fresher price is priced from its last reserves or last print (CurveTruth9352);
 *  2. a promotion carries the hour volume its own tape witnessed, so the cold-dust parks read a true input;
 *  3. a pump.fun-shaped coin whose program proof is unanswered is not hard-blocked as "LP unlocked" (PumpFunCoin9032);
 *  4. a pump.fun coin on its curve in its first two minutes is read by the launch holder rule (one wallet at 10 %+);
 *  5. the exit split routes no position on a forecast that stands aside (ExitStyle9175, locked rules R03 / R10).
 */
class Aate9352CurveCoinsReadAsCurvesTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val mint = "CurveTruthMint9352aaaaaaaaaaaaaaaaaaaaaaaapump"

    @Before fun reset() { ExitStyle9175.resetForTests9175(); CurveTruth9352.resetForTest9352() }
    @After fun clean() { ExitStyle9175.resetForTests9175(); TradeTape8100.resetForTest8100() }

    @Test fun anActiveCurveIsPricedFromItsLastTrade() {
        val launch = CurveReserves7951.priceSol7951(30.0, 1_073_000_000.0)
        // reserves first; a print of any age inside the hour when there are none
        assertEquals(launch, CurveTruth9352.pick9352(true, false, false, launch, 0.0, 0L)!!, 1e-18)
        assertEquals(4.0e-8, CurveTruth9352.pick9352(true, false, false, 0.0, 4.0e-8, 45L * 60_000L)!!, 1e-18)
        assertNull("older than the tape keeps", CurveTruth9352.pick9352(true, false, false, 0.0, 4.0e-8, 61L * 60_000L))
        assertNull("nothing witnessed", CurveTruth9352.pick9352(true, false, false, 0.0, 0.0, 0L))
        // never for a graduated coin (R26), a paired curve, a Mayhem coin or a mint that is not pump.fun's
        assertNull(CurveTruth9352.pick9352(true, false, true, launch, launch, 0L))
        // V5.0.9842 (R302) — a paired curve prices from its SOL-converted row while its token side says tokens remain
        assertNull("paired with no token-side reading", CurveTruth9352.pick9352(true, true, false, launch, launch, 0L))
        assertEquals(launch, CurveTruth9352.pick9352(true, true, false, launch, 0.0, 0L, pairedProgress = 0.4)!!, 1e-18)
        assertNull("paired curve complete on its token side", CurveTruth9352.pick9352(true, true, false, launch, 0.0, 0L, pairedProgress = 1.0))
        assertNull(CurveTruth9352.pick9352(true, false, false, launch, launch, 0L, mayhem = true))
        assertNull(CurveTruth9352.pick9352(false, false, false, launch, launch, 0L))
        // a price past the curve's completion (about 85 real SOL) is not an active curve's price
        val complete = CurveReserves7951.priceSol7951(115.0, 30.0 * 1_073_000_000.0 / 115.0)
        assertTrue(CurveTruth9352.pick9352(true, false, false, complete, 0.0, 0L) != null)
        assertNull(CurveTruth9352.pick9352(true, false, false, complete * 1.2, 0.0, 0L))
    }

    @Test fun aPromotionCarriesTheVolumeItsTapeWitnessed() {
        val now = 10_000_000L
        TradeTape8100.note8100(mint, 3.0e-8, 0.5, true, now - 50L * 60_000L)
        TradeTape8100.note8100(mint, 3.1e-8, 1.25, false, now - 5_000L)
        TradeTape8100.note8100(mint, 3.2e-8, 9.0, true, now - 70L * 60_000L + 1L)   // outside the hour (and the tape's keep)
        assertEquals(1.75, TradeTape8100.executedSol9352(mint, now, 60L * 60_000L), 1e-9)
        assertEquals(1.25, TradeTape8100.executedSol9352(mint, now, 60_000L), 1e-9)
        assertEquals(0.0, TradeTape8100.executedSol9352("neverSeen9352", now, 60_000L), 0.0)
        assertEquals(175.0, CurveTruth9352.volumeUsd9352(1.75, 100.0), 1e-9)
        assertEquals(0.0, CurveTruth9352.volumeUsd9352(1.75, 0.0), 0.0)
        assertEquals(0.0, CurveTruth9352.volumeUsd9352(Double.NaN, 100.0), 0.0)
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("val pxSol8165 = if (pxSolFresh9352 > 0.0) pxSolFresh9352 else com.lifecyclebot.engine.truth.CurveTruth9352.pxSol9352(mint) ?: 0.0"))
        assertTrue(bot.contains("volumeH1 = com.lifecyclebot.engine.truth.CurveTruth9352.witnessedVolumeUsd9352(mint, solUsd8165),"))
        assertTrue("the fresher sources still come first", bot.contains("?: tapePxSol9237(mint) ?: 0.0"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("CurveTruth9352.line9352()"))
    }

    @Test fun anUnansweredPumpProofIsNotAnUnlockedPool() {
        assertTrue("first look", PumpFunCoin9032.open9352(true, false, null))
        assertTrue("the absent reading has aged out: asked again", PumpFunCoin9032.open9352(true, false, PumpFunCoin9032.ABSENT_RETRY_MS_9032))
        assertFalse("the program made it: answered", PumpFunCoin9032.open9352(true, true, null))
        assertFalse("its curve address is not the program's: answered, judged as any coin", PumpFunCoin9032.open9352(true, false, 30_000L))
        assertFalse("not pump.fun's mint shape", PumpFunCoin9032.open9352(false, false, null))
        val safety = src("engine/TokenSafetyChecker.kt")
        assertTrue(safety.contains("if (lpUnlockedRugCombo && !isPaperMode && !pumpProofAwaits9352(mint, soft).also { if (it) penalty += 12 }) {"))
        assertTrue(safety.contains("LP_UNLOCKED_FLAG_AWAITS_PUMP_PROOF_9352"))
        assertTrue(safety.contains("pumpProofUnanswered9352(mint)) -> {"))
        assertTrue(safety.contains("PumpFunCoin9032.proofPending9290(mint) || com.lifecyclebot.engine.truth.PumpFunCoin9032.proofOpen9352(mint)"))
        assertTrue("the overlay itself stands", safety.contains("hard.add(\"LP unlocked with low liquidity/holder/provider risk"))
    }

    @Test fun aYoungCurveCoinIsReadByTheLaunchHolderRule() {
        val g = PreTradeHardGate
        assertTrue(g.youngCurveOf9352(true, false, 0L))
        assertTrue(g.youngCurveOf9352(true, false, 120_000L))
        assertFalse("past two minutes: the generic rule", g.youngCurveOf9352(true, false, 120_001L))
        assertFalse("unknown birth", g.youngCurveOf9352(true, false, null))
        assertFalse("graduated", g.youngCurveOf9352(true, true, 5_000L))
        assertFalse("not the program's coin", g.youngCurveOf9352(false, false, 5_000L))
        assertNull("a coin with no birth record has no launch read", g.launchSingleRead9219("NoBirth9352aaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump", System.currentTimeMillis()))
        val s = src("engine/PreTradeHardGate.kt")
        // superseded by V5.0.9358 (owner, 10 Dec 10:27: "let change the top holder rule") — any age on the curve; the micro-cap rule reads a curve coin as a launch
        assertTrue(s.contains("val young9352 = !armed9352 && armedOnly9352.get() != true && (youngCurve9352(mint, nowMs) || onCurve9358(mint))"))
        assertTrue(src("engine/truth/MicroCapHolders9138.kt").contains("PreTradeHardGate.microCapSingleRead9358(ts.mint, nowMs)"))
        assertEquals(10.0, g.LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219, 0.0)
    }

    @Test fun aForecastThatStandsAsideRoutesNoExit() {
        val m = "SlideMint9352aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
        ExitStyle9175.noteAdmit9175(m, "MOONSHOT", 4.0, 1_000L)
        ExitStyle9175.lockAtBuy9175(m, 2_000L)
        ExitStyle9175.standsAsideForTest9352 = false
        assertTrue("the forecast binds: the split routes", ExitStyle9175.slides9175(m))
        ExitStyle9175.standsAsideForTest9352 = true
        assertFalse("the forecast stands aside: the position rides the runner exit", ExitStyle9175.slides9175(m))
        assertTrue(ExitStyle9175.statusLine9175().contains("forecastStoodAside9352=1"))
        val s = src("engine/ExitStyle9175.kt")
        assertTrue(s.contains("val s = slide && !forecastStandsAside9352()"))
        assertTrue(s.contains("com.lifecyclebot.engine.truth.EdgeTruth9248.standsAside9248()"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9352. A pump.fun curve coin is read as a curve at discovery"))
    }
}
