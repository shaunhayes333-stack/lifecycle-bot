package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.AdmissionBirth8144
import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401
import com.lifecyclebot.network.PumpCurveKeys7269
import com.lifecyclebot.network.QuoteTruth8952
import com.lifecyclebot.v3.scoring.ProjectSniperAI
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Election parity with the existing native owner; eligibility is never a buy instruction. */
class Aate9465SniperContractTest {
    private fun src(relative: String) = File("src/main/kotlin/com/lifecyclebot/$relative").readText()
    private fun mint(label: String) = ("Sniper9465" + label + System.nanoTime()).padEnd(40, 'A') + "pump"

    @Test fun executorAliasesKeepTheNativeWindowAndCeiling() {
        assertEquals(ProjectSniperAI.SNIPER_WINDOW_SECS_8169.toLong(), LaneEntryContract6342.SNIPER_LAUNCH_MAX_AGE_SECS_7393)
        assertEquals(ProjectSniperAI.MAX_MCAP_USD, LaneEntryContract6342.SNIPER_LAUNCH_MAX_MCAP_USD_7393, 0.0)
        assertEquals(0, ProjectSniperAI.MIN_TOKEN_AGE_SECONDS)
    }

    @Test fun sharedMarketReaderIsExactlyTheFormerNativeBlock() {
        val id = mint("Market")
        fun oldNative(cap: Double, liq: Double): String? {
            LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("PROJECT_SNIPER", liq, ProjectSniperAI.MIN_LIQUIDITY_USD, id)?.let { return it }
            if (liq > ProjectSniperAI.MAX_LIQUIDITY_USD) return "HIGH_LIQ: \$${liq.toInt()} > \$${ProjectSniperAI.MAX_LIQUIDITY_USD.toInt()}"
            if (cap < com.lifecyclebot.engine.market.LaneHunter7297.floorFor("PROJECT_SNIPER", ProjectSniperAI.MIN_MCAP_USD)) return "LOW_MCAP: \$${cap.toInt()}"
            if (cap > ProjectSniperAI.MAX_MCAP_USD) return "HIGH_MCAP: \$${(cap / 1000).toInt()}K > \$${(ProjectSniperAI.MAX_MCAP_USD / 1000).toInt()}K"
            return null
        }
        for (cap in listOf(Double.NaN, 0.0, 1_999.0, 2_000.0, 3_000.0, 500_000.0, 500_001.0))
            for (liq in listOf(Double.NaN, 0.0, 499.0, 500.0, 1_300.29, 2_000.0, 250_000.0, 250_001.0))
                assertEquals("cap=$cap liq=$liq", oldNative(cap, liq), ProjectSniperAI.marketRefusal9465(id, cap, liq))
    }

    @Test fun anUnreadPoolStillDefersAndTheNativeCeilingsRemain() {
        val id = mint("Unknown")
        for (liq in listOf(0.0, Double.NaN, -1.0))
            assertEquals("LANE_LIQ_UNHYDRATED_DEFER_8140_PROJECT_SNIPER", ProjectSniperAI.marketRefusal9465(id, 20_000.0, liq))
        assertTrue(ProjectSniperAI.marketRefusal9465(id, 20_000.0, 250_001.0)!!.startsWith("HIGH_LIQ:"))
        assertTrue(ProjectSniperAI.marketRefusal9465(id, 500_001.0, 3_000.0)!!.startsWith("HIGH_MCAP:"))
    }

    @Test fun theSameCurveWitnessOpensTheSharedReaderAndStaleOrGraduatedDoesNot() {
        QuoteTruth8952.resetForTest8952()
        CurveReserves7951.resetForTest7951()
        try {
            val now = System.currentTimeMillis()
            val active = mint("Active")
            CurveReserves7951.noteAccount7951(active, 31.2, 1_031_000_000.0, 1.2, now)
            assertTrue(LaneAgeLiquidityTruth8140.activeCurveExitSafe8319(active, now))
            val currentFloor = com.lifecyclebot.engine.market.LaneHunter7297.floorFor("PROJECT_SNIPER", ProjectSniperAI.MIN_MCAP_USD)
            assertNull(ProjectSniperAI.marketRefusal9465(active, currentFloor, 300.0))
            val stale = mint("Stale")
            CurveReserves7951.noteAccount7951(stale, 31.2, 1_031_000_000.0, 1.2, now - 2 * 3_600_000L)
            assertNotNull(ProjectSniperAI.marketRefusal9465(stale, currentFloor, 300.0))
            val graduated = mint("Graduated")
            CurveReserves7951.noteAccount7951(graduated, 31.2, 1_031_000_000.0, 1.2, now)
            PumpCurveKeys7269.markGraduated7392(graduated)
            assertNotNull(ProjectSniperAI.marketRefusal9465(graduated, currentFloor, 300.0))
        } finally { CurveReserves7951.resetForTest7951() }
    }

    @Test fun oldOrUnknownBirthRemainsOutsideTheLaunchIdentity() {
        val now = System.currentTimeMillis()
        val fresh = TokenState(mint("Fresh")); fresh.lastMcap = 10_000.0
        AdmissionBirth8144.noteCreateFrame8144(fresh.mint, now - 8_147L)
        assertNull(LaneEntryContract6342.sniperLaunchIdentityRefusal7807(fresh, nowMs = now))
        val old = TokenState(mint("Old")); old.lastMcap = 10_000.0
        AdmissionBirth8144.noteCreateFrame8144(old.mint, now - 181_000L)
        assertEquals("LAUNCH_AGE_STALE", LaneEntryContract6342.sniperLaunchIdentityRefusal7807(old, nowMs = now))
        val unknown = TokenState(mint("NoBirth")); unknown.lastMcap = 10_000.0
        assertEquals("LAUNCH_AGE_UNKNOWN", LaneEntryContract6342.sniperLaunchIdentityRefusal7807(unknown, nowMs = now))
        // Birth evidence alone creates no expanding demand and cannot fire a snipe.
        fresh.lastLiquidityUsd = 3_000.0
        assertFalse(LaneEntryContract6342.isSniperLaunch7393(fresh))
    }

    @Test fun aResolvedWitnessAgeReachesTheExistingPhaseOwner() {
        val ts = TokenState(mint("WitnessOnly"))
        val now = System.currentTimeMillis()
        assertFalse(LaunchPhaseAuthority7401.snapshot(ts, now).birthResolved)
        assertTrue(LaunchPhaseAuthority7401.snapshot(ts, now, provenAgeMs8535 = 8_147L).birthResolved)
        val contract = src("engine/LaneEntryContract6342.kt")
        assertTrue(contract.contains("snapshot(ts, provenAgeMs8535 = ageMs)"))
        assertTrue(contract.contains("AdmissionBirth8144.provenAgeMs8144(ts, SNIPER_LAUNCH_MAX_AGE_SECS_7393 * 1000L)"))
    }

    @Test fun electionAndNativeUseOneMarketOwnerWithoutCallingNativeTwice() {
        val contract = src("engine/LaneEntryContract6342.kt").substringAfter("fun sniperLaunchStage9895(").substringBefore("/** Liquidity each lane")   // 9895: the facts half
        val native = src("v3/scoring/ProjectSniperAI.kt").substringAfter("fun assessTarget(").substringBefore("fun checkExit(")
        assertTrue(contract.contains("ProjectSniperAI.marketRefusal9465(ts.mint, ts.lastMcap, ts.lastLiquidityUsd)"))
        assertFalse(contract.contains("ProjectSniperAI.assessTarget("))
        assertTrue(native.contains("marketRefusal9465(ts.mint, ts.lastMcap, ts.lastLiquidityUsd)?.let { return noEngage(it, tokenAgeSecs) }"))
        assertTrue(native.indexOf("preIgnitionFlowRefusal9895(launch7449)") in 0 until native.indexOf("marketRefusal9465(ts.mint"))
        assertTrue(native.indexOf("marketRefusal9465(ts.mint") < native.indexOf("GRADUATED: not a launch"))
    }

    @Test fun routeFlowAndOwnPriceChecksRemainCurrentAuthorities() {
        val contract = src("engine/LaneEntryContract6342.kt")
        assertTrue(contract.contains("route8136 != null && !route8136.eligible"))
        assertTrue(contract.contains("ProjectSniperAI.preIgnitionFlowRefusal9895(launch) == null"))
        assertTrue(src("v3/scoring/ProjectSniperAI.kt").contains("launch.distinctBuyers60s < 3 || !launch.accelerationRising || launch.buySharePct < 60.0"))
        val native = src("v3/scoring/ProjectSniperAI.kt")
        for (guard in listOf("SniperPriceBasis8535.changeFromFirstPct8535", "priceChange < MIN_PRICE_CHANGE_PCT",
            "priceChange > MAX_PRICE_CHANGE_PCT", "ts.lastBuyPressurePct < MIN_BUY_PRESSURE_PCT", "RECENT_TARGET: cooldown"))
            assertTrue(guard, native.contains(guard))
    }
}
