package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.FieldManual7715
import com.lifecyclebot.engine.truth.LanePocket8934
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9336 — each desk trades its own design: its own mandate, its own exits before the shared ladder, its own band. */
class Aate9336LaneDesignTest {
    private fun m(l: String) = FieldManual7715.mandateFor(l)

    @Test fun eachNamedDeskCarriesItsOwnTradersTargetAndStop() {
        assertEquals(25.0, m("SHITCOIN").expectedGrossPct, 0.0); assertEquals(10.0, m("SHITCOIN").invalidationPct, 0.0)
        assertEquals(50.0, m("PROJECT_SNIPER").expectedGrossPct, 0.0); assertEquals(12.0, m("PROJECT_SNIPER").invalidationPct, 0.0)
        assertEquals(20.0, m("MANIPULATED").expectedGrossPct, 0.0); assertEquals(11.0, m("MANIPULATED").invalidationPct, 0.0)
        assertEquals(30.0, m("EXPRESS").expectedGrossPct, 0.0); assertEquals(8.0, m("SHITCOIN_EXPRESS").invalidationPct, 0.0)
        assertEquals(20.0, m("DIP_HUNTER").expectedGrossPct, 0.0); assertEquals(12.0, m("DIP_HUNTER").invalidationPct, 0.0)
        assertEquals(25.0, m("QUALITY").expectedGrossPct, 0.0); assertEquals(8.0, m("BLUECHIP").invalidationPct, 0.0)
        assertEquals(15.0, m("TREASURY").expectedGrossPct, 0.0); assertEquals(8.0, m("CASHGEN").invalidationPct, 0.0)
        assertTrue(m("SHITCOIN").runner && m("MANIPULATED").runner && !m("EXPRESS").runner && !m("QUALITY").runner)
    }

    @Test fun moonshotCoreAndCyclicKeepTheirRowsAndSizingIsNotMoved() {
        assertEquals(50.0, m("MOONSHOT").expectedGrossPct, 0.0); assertEquals(15.0, m("MOONSHOT_ORBITAL").invalidationPct, 0.0)
        assertEquals(20.0, m("CORE").expectedGrossPct, 0.0); assertEquals(10.0, m("CORE").invalidationPct, 0.0)
        assertEquals(20.0, m("CYCLIC").expectedGrossPct, 0.0)
        assertEquals(0.09, m("SHITCOIN").riskFraction, 0.0); assertEquals(0.065, m("QUALITY").riskFraction, 0.0); assertEquals(0.04, m("TREASURY").riskFraction, 0.0)
    }

    @Test fun aContractLanesOwnExitActsBeforeTheSharedLadderUntilPromoted() {
        val scalp = RunnerPlan8153.Plan8153.SCALP
        assertTrue(LaneExitContract8468.acts8468("EXPRESS", "EXPRESS_TAKE_PROFIT_30_PARTIAL_20PCT", scalp))
        assertTrue(LaneExitContract8468.acts8468("SHITCOIN", "SHITCOIN_PARTIAL_TAKE_25PCT", scalp))
        assertTrue(LaneExitContract8468.acts8468("MANIPULATED", "MANIPULATED_TIME_EXIT", scalp))
        assertFalse("MOONSHOT is the runner lane: the doctrine owns it", LaneExitContract8468.acts8468("MOONSHOT", "MOONSHOT_TAKE_PROFIT", scalp))
        assertFalse("another lane's or a generic exit is not this lane's design", LaneExitContract8468.acts8468("EXPRESS", "PROFIT_LOCK", scalp))
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("LaneExitContract8468.beforeDoctrine9336(ts, RunnerDoctrine8584.entryLane8630(ts), reason, door != null)"))
        assertTrue("the creator / sniper edge hold still comes first", ex.indexOf("LaunchEdge9275.holds9275(ts, reason, door)") < ex.indexOf("LaneExitContract8468.beforeDoctrine9336("))
    }

    @Test fun aMarketPocketIsCarriedOnlyInsideTheLanesOwnBand() {
        val e = CandidateAdmission8136.Evidence8136("POCKET", "x", 40, 20.0, 5.0)
        assertSame(e, CandidateAdmission8136.marketPocket9336("SHITCOIN", 10_000.0, e))
        assertSame(e, CandidateAdmission8136.marketPocket9336("MOONSHOT", 10_000.0, e))
        assertNull(CandidateAdmission8136.marketPocket9336("QUALITY", 10_000.0, e))
        assertNull(CandidateAdmission8136.marketPocket9336("BLUECHIP", 50_000.0, e))
        assertSame(e, CandidateAdmission8136.marketPocket9336("QUALITY", 200_000.0, e))
        assertSame("an unknown cap removes nothing", e, CandidateAdmission8136.marketPocket9336("QUALITY", Double.NaN, e))
        assertTrue(LanePocket8934.inLaneBand9336("CRYPTO_ALT", 10.0))
    }

    @Test fun theLaunchDoorBindsALaunchDeskOnlyOnItsOwnLosingRecord() {
        assertTrue(CandidateAdmission8136.launchNative9336("PROJECT_SNIPER") && CandidateAdmission8136.launchNative9336("MANIPULATED"))
        assertFalse(CandidateAdmission8136.launchNative9336("MOONSHOT") || CandidateAdmission8136.launchNative9336("QUALITY") || CandidateAdmission8136.launchNative9336("SHITCOIN"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(src.contains("!launchNativePasses9336(c, trace) && doorBinds8393(LIVE_LAUNCH_UNPROVEN_8559)"))
        assertTrue(src.contains("if (!launchNative9336(c.lane) || losing8136(c.stageLoss8169 ?: c.stageRecord)) return false"))
    }
}
