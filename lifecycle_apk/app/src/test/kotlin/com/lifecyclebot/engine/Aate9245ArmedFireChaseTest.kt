package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FreshLaunchSelector7737
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9245 — 4 Dec 09:06 report on 5.0.9244: launchFires9025 STOPPED:STRUCTURAL_RISK_8136=35, runner picks REFUSE:STRUCTURAL_RISK
 * 6 + FDG 3. Walk-forward runner picks at 3x+ from create n508 +15.3 % +/- 4.8: inside a live armed fire the chase test stands
 * aside; the sell-dominant and one-wallet shapes still refuse.
 */
class Aate9245ArmedFireChaseTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theChaseStandsAsideOnlyInsideAnArmedFire() {
        assertNull(FreshLaunchSelector7737.structureStands9245("CHASING_3X_FROM_CREATE", armedFire = true))
        assertEquals("CHASING_3X_FROM_CREATE", FreshLaunchSelector7737.structureStands9245("CHASING_3X_FROM_CREATE", armedFire = false))
        assertEquals("SELL_DOMINANT_TAPE", FreshLaunchSelector7737.structureStands9245("SELL_DOMINANT_TAPE", armedFire = true))
        assertEquals("ONE_WALLET_PUMP", FreshLaunchSelector7737.structureStands9245("ONE_WALLET_PUMP", armedFire = true))
        assertNull(FreshLaunchSelector7737.structureStands9245(null, armedFire = true))
        assertTrue("no fire in a test process", !FreshLaunchSelector7737.armedFire9245("x", 0L))
        val s = src("engine/truth/FreshLaunchSelector7737.kt")
        assertTrue(s.contains("val refusal = structureStands9245(structuralRefusal(lp.devSellTx60s, chg5m, flow, conc, lp.createMultiple), armedFire9245(ts.mint, nowMs))"))
        assertTrue(s.contains("LaunchAge9073.firing9219(mint, nowMs) || LaunchSniper8748.firing9220(mint, nowMs) || RunnerHunter9230.earnedFire9727(mint, nowMs)"))
    }

    @Test fun theNewestLinesAreInTheBrief() {
        assertTrue(src("engine/TradePath9074.kt").contains("newest9245().forEach { sb.append(\"               \").append(it).append('\\n') }"))
        assertEquals(900, TradePath9074.clip9245("a".repeat(2000)).length)
        assertEquals("abc", TradePath9074.clip9245("abc"))
        assertTrue(FreshLaunchSelector7737.chaseLine9245().startsWith("armedFireChase9245["))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 350. An armed fire is not a chase (9245)"))
    }
}
