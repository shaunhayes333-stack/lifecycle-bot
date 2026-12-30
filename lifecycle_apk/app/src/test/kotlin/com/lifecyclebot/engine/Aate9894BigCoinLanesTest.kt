package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.KineticFlow8506
import com.lifecyclebot.engine.truth.LpFreshLaunch9894
import com.lifecyclebot.engine.truth.PumpLpStamps9380
import com.lifecyclebot.engine.truth.TradePlan7739
import com.lifecyclebot.v3.scoring.DipHunterAI
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.9894 — build 4 of the lanes review: the LP lock asked of fresh launches only (R900), BLUECHIP / CASHGEN's own
 * retrace line (R901), CASHGEN's wave feed (R902), TREASURY (R903, TreasuryObservationTest), CYCLIC's sellability facts
 * (R904), DIP_HUNTER's age and depth reads (R905), and the desk guesses QUALIFIED only in band (R906).
 */
class Aate9894BigCoinLanesTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theLpLockIsAFreshLaunchQuestion() {
        // R900 — a coin proven six hours old from its own witnesses, not Mayhem, is established: the lock is not asked.
        assertEquals(6 * hour, LpFreshLaunch9894.ESTABLISHED_MS_9894)
        assertTrue(LpFreshLaunch9894.established9894(now - 6 * hour, mayhem = false, nowMs = now))
        assertTrue(LpFreshLaunch9894.established9894(now - 72 * hour, mayhem = false, nowMs = now))
        // RUSHPAD (CtjJU6..ub3t, 28-29 Dec reports): only proven older than 144 s, $11k cap — a fresh launch, still asked.
        assertFalse(LpFreshLaunch9894.established9894(now - 144_000L, mayhem = false, nowMs = now))
        assertFalse(LpFreshLaunch9894.established9894(now - 6 * hour + 1, mayhem = false, nowMs = now))
        // Unknown age is a fresh launch; a proven Mayhem coin is asked at any age.
        assertFalse(LpFreshLaunch9894.established9894(null, mayhem = false, nowMs = now))
        assertFalse(LpFreshLaunch9894.established9894(now - 72 * hour, mayhem = true, nowMs = now))
        // The earliest plausible witness wins; a future or pre-2020 stamp proves nothing.
        assertEquals(now - 9 * hour, LpFreshLaunch9894.earliestProof9894(listOf(now - 2 * hour, now - 9 * hour, now + hour, 5L), now))
        assertNull(LpFreshLaunch9894.earliestProof9894(listOf(0L, now + 1), now))
        // A coin with no witness held (every test mint) keeps the lock exactly as before.
        assertTrue(LpFreshLaunch9894.applies9894("no-witness-mint-9894", now))
        assertTrue(LpFreshLaunch9894.applies9894("", now))
    }

    @Test fun everyLpRefusalAsksTheFreshLaunchQuestion() {
        val safety = src("engine/TokenSafetyChecker.kt")
        assertTrue(safety.contains("lpEstablished9894(mint, pairCreatedAtMs, \"LP_LOCK_BAND_NOT_APPLIED_ESTABLISHED_9894\") -> Unit"))
        assertTrue(safety.contains("if (lpUnlockedRisk && lpEstablished9894(mint, pairCreatedAtMs, \"LP_UNLOCKED_FLAG_NOT_APPLIED_ESTABLISHED_9894\")) lpUnlockedRisk = false"))
        assertTrue(safety.indexOf("LP_LOCK_BAND_NOT_APPLIED_PUMP_FUN_9032") < safety.indexOf("LP_LOCK_BAND_NOT_APPLIED_ESTABLISHED_9894"))
        assertTrue(safety.indexOf("LP_LOCK_BAND_NOT_APPLIED_ESTABLISHED_9894") < safety.indexOf("lpLockPct < 30.0 ->"))
        val own = src("engine/LiquidityOwnership8522.kt")
        val mayhem = own.indexOf("\"PUMP_MAYHEM_REFUSED_9456\", \"pump.fun Mayhem supply; owner rule: refused\"")
        val est = own.indexOf("!com.lifecyclebot.engine.truth.LpFreshLaunch9894.applies9894(mint9032, nowMs)")
        val unreadable = own.indexOf("Result(Status.BLOCKED, \"LP_UNREADABLE_FOR_POOL\"")
        assertTrue(mayhem in 0 until est && est < unreadable)
        assertTrue(src("engine/truth/PumpLpStamps9380.kt").contains("!LpFreshLaunch9894.applies9894(mint, nowMs)"))
        // Only LP-only stored refusals can lift; any other finding stands.
        assertTrue(PumpLpStamps9380.lpOnly9380("Safety: LP only 12% locked — EXTREME RUG RISK"))
        assertFalse(PumpLpStamps9380.lpOnly9380("Safety: LP only 12% locked | Mint authority is ACTIVE — devs can print new tokens"))
    }

    private fun bars(pullbackLow: Double): List<TradePlan7739.Bar> {
        val t0 = now - 6 * 60_000L
        val rows = listOf(
            doubleArrayOf(1.00, 1.01, 1.00, 1.01), doubleArrayOf(1.01, 1.10, 1.01, 1.09), doubleArrayOf(1.09, 1.09, 1.05, 1.06),
            doubleArrayOf(1.06, 1.06, pullbackLow, 1.03), doubleArrayOf(1.03, 1.05, 1.03, 1.04), doubleArrayOf(1.04, 1.06, 1.04, 1.05))
        return rows.mapIndexed { i, r -> TradePlan7739.Bar(t0 + i * 60_000L, r[0], r[1], r[2], r[3]) }
    }

    @Test fun aBigCoinsPullbackIsTooDeepOnlyWhenItBreaksItsBase() {
        // R901 — the same chart: a 10 % impulse, a 75 % retrace that holds above the base, reclaimed.
        val big = TradePlan7739.tierFor(59_755_203.0)   // Hn459m's cap, 29 Dec 04:46 report
        assertEquals(TradePlan7739.BASE_BREAK_RETRACE_9894, big.maxRetrace, 0.0)
        assertEquals(TradePlan7739.BASE_BREAK_RETRACE_9894, TradePlan7739.tierFor(5_000_000.0).maxRetrace, 0.0)
        assertEquals(TradePlan7739.MEME_MAX_RETRACE_9894, TradePlan7739.tierFor(500_000.0).maxRetrace, 0.0)
        assertEquals(TradePlan7739.MEME_MAX_RETRACE_9894, TradePlan7739.tierFor(Double.NaN).maxRetrace, 0.0)
        assertEquals(TradePlan7739.Setup.PULLBACK_RECLAIM, TradePlan7739.pullbackReclaim(bars(1.025), big).setup)
        // The meme line on the same thresholds still calls it too deep, and a lower low is too deep for a big coin too.
        assertEquals("PULLBACK_TOO_DEEP", TradePlan7739.pullbackReclaim(bars(1.025), TradePlan7739.Tier(5.0, 6.0, 5.0)).why)
        assertEquals("PULLBACK_TOO_DEEP", TradePlan7739.pullbackReclaim(bars(0.99), big).why)
    }

    private fun wave(venue: String, linked: Int = 0) = KineticFlow8506.Vector(buyers = 5, netSol = 3.0, priceMove = 0.05,
        accelerating = true, linkedBuyers = linked, tippingBuyers = 0, maxTipLamports = 0L, mentionGapMs = null, venue = venue,
        priceSol = 1e-6, trackedBuyers = 0, fundedBuyers = 0, recentMovePct = 1.0)

    @Test fun aPoolWaveReachesCashgenOnlyThroughItsOwnBand() {
        // R902 — the venue alone no longer names CASHGEN; a wave still lifts CASHGEN's rank on rows that fit its floor.
        for (v in listOf("PUMPSWAP", "RAYDIUM")) {
            assertFalse("CASHGEN" in wave(v).readers())
            assertTrue("CASHGEN" in wave(v).rankedLanes9894())
            assertTrue(wave(v).rankMultiplier("CASHGEN") > 1.0)
        }
        assertFalse("CASHGEN" in wave("CURVE").rankedLanes9894())
        assertEquals(setOf("MANIPULATED"), wave("PUMPSWAP", linked = 5).rankedLanes9894())
        assertTrue(src("engine/market/LaneHunter7297.kt").contains("val native = wave.readers()"))
    }

    @Test fun cyclicReadsFactsNotWords() {
        // R904 — the LP answer: pump.fun's program, an established coin, or a read 70 %+ lock closes the question.
        assertFalse(CyclicTradeEngine.lpOpen9894(pumpAnswered = true, lockApplies = true, lpLockPct = 0.0))
        assertFalse(CyclicTradeEngine.lpOpen9894(pumpAnswered = false, lockApplies = false, lpLockPct = 0.0))
        assertFalse(CyclicTradeEngine.lpOpen9894(pumpAnswered = false, lockApplies = true, lpLockPct = 70.0))
        assertTrue(CyclicTradeEngine.lpOpen9894(pumpAnswered = false, lockApplies = true, lpLockPct = 69.9))
        assertTrue(CyclicTradeEngine.lpOpen9894(pumpAnswered = false, lockApplies = true, lpLockPct = -1.0))
        val cyclic = src("engine/CyclicTradeEngine.kt")
        assertFalse(cyclic.contains("hardText.contains(\"unverified\")"))
        assertFalse(cyclic.contains("14_999.999999"))
        assertTrue(cyclic.contains("liq < com.lifecyclebot.engine.cortex.LaneCheatSheet8323.CYCLIC_MIN_LIQ_8323"))
    }

    @Test fun dipHunterJudgesAgeOnlyOnWhatProvesIt() {
        // R905 — a lower bound under two hours is not an age; the exact age and a bound past two hours are.
        assertTrue(DipHunterAI.ageHours9894(null, 13.0 / 60.0).isNaN())
        assertTrue(DipHunterAI.ageHours9894(null, null).isNaN())
        assertEquals(3.0, DipHunterAI.ageHours9894(null, 180.0), 0.0)
        assertEquals(0.5, DipHunterAI.ageHours9894(30.0, 30.0), 0.0)
        assertNull(DipHunterAI.staticRefusal8555(100_000.0, 20_000.0, DipHunterAI.ageHours9894(null, 0.2)))
        assertEquals("DIP_STATIC_TOO_YOUNG_8555", DipHunterAI.staticRefusal8555(100_000.0, 20_000.0, DipHunterAI.ageHours9894(30.0, 30.0)))
        val bridge = src("engine/SpecialistBrainBridge7542.kt")
        assertTrue(bridge.contains("DipHunterAI.staticRefusal8555(ts.lastMcap, liquidity9467, dipAgeHours9894)"))
        assertFalse(bridge.contains("ageMin/60.0,holders,null,devSelling,bounce"))
    }

    @Test fun aDeskGuessIsQualifiedOnlyInTheLanesBand() {
        // R906 — a two-minute $8k pump coin is not made a BLUECHIP / TREASURY / CASHGEN resident by a generic guess.
        for (lane in listOf("BLUECHIP", "TREASURY", "CASHGEN", "DIP_HUNTER")) {
            assertFalse(lane, ToolkitSignalSheet.deskQualifies9894(lane, 8_000.0, emptySet()))
            assertFalse(lane, ToolkitSignalSheet.deskQualifies9894(lane, Double.NaN, emptySet()))
        }
        assertTrue(ToolkitSignalSheet.deskQualifies9894("BLUECHIP", 59_755_203.0 / 10.0, emptySet()) ==
            SpecialistBrainBridge7542.inDiscoveryBand9894("BLUECHIP", 59_755_203.0 / 10.0))
        assertTrue(ToolkitSignalSheet.deskQualifies9894("MOONSHOT", 3_000.0, emptySet()))
        assertTrue(ToolkitSignalSheet.deskQualifies9894("MOONSHOT", Double.NaN, emptySet()))
        assertFalse(ToolkitSignalSheet.deskQualifies9894("MOONSHOT", 3_000.0, setOf("MOONSHOT")))
        assertTrue(ToolkitSignalSheet.deskQualifies9894("CORE", Double.NaN, emptySet()))
        val sheet = src("engine/ToolkitSignalSheet.kt")
        assertTrue(sheet.contains("if (deskQualifies9894(h.lane, ts.lastMcap, nativeRefused7803)) com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.markQualified("))
    }
}
