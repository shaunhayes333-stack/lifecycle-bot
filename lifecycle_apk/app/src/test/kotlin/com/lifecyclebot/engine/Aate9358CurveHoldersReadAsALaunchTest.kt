package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MicroCapHolders9138
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9358 — owner, 10 Dec 10:27: "let change the top holder rule". 5.0.9352 report: 143 coins ran 4x+ in 24 h, 3 held;
 * 8 of the 10 largest safety-refused were TOP_HOLDER_CONCENTRATION. A pump.fun coin on its curve is read as a launch at any age.
 */
class Aate9358CurveHoldersReadAsALaunchTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aCoinTheProgramDidNotMakeIsNotOnTheCurve() {
        assertFalse(PreTradeHardGate.onCurve9358("NotPump9358aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
        assertFalse(PreTradeHardGate.curveTop10Moot9358("NotPump9358aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
        assertNull(PreTradeHardGate.microCapSingleRead9358("NotPump9358aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", System.currentTimeMillis()))
    }

    @Test fun theLaunchLineIsStillOneWalletAtTenPercent() {
        assertTrue(PreTradeHardGate.launchHolderBlock9219(10.0) != null)
        assertNull(PreTradeHardGate.launchHolderBlock9219(9.9))
    }

    @Test fun thinOnACurveDoesNotRefuseConcentratedStill() {
        assertTrue(MicroCapHolders9138.curveThinMoot9358(MicroCapHolders9138.Verdict9138.THIN, onCurve = true))
        assertFalse(MicroCapHolders9138.curveThinMoot9358(MicroCapHolders9138.Verdict9138.THIN, onCurve = false))
        assertFalse(MicroCapHolders9138.curveThinMoot9358(MicroCapHolders9138.Verdict9138.CONCENTRATED, onCurve = true))
    }

    @Test fun theDoorsCarryTheRule() {
        assertTrue(src("engine/TokenSafetyChecker.kt").contains("if (pct.isFinite() && pct >= 0 && !chainHoldersRead9358(mint, isPaperMode)) {"))
        assertTrue(src("engine/FinalDecisionGate.kt").contains("ts.safety.topHolderPct > topHolderThreshold && !PreTradeHardGate.curveTop10Moot9358(ts.mint)"))
        assertTrue(src("engine/truth/MicroCapHolders9138.kt").contains("if (curveThinMoot9358(v, "))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9358. A pump.fun coin on its curve is read as a launch at any age"))
    }
}
