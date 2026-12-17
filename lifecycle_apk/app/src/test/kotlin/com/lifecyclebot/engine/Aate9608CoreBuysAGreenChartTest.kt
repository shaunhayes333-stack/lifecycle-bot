package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9608 (R178) — owner, 18 Dec 00:38: "core should be hitting anything moving in a green direction".
 * Before this build CORE had no direction test: it qualified only when two specialist lanes agreed, or on a V3 score
 * with buy pressure, and then needed a playbook setup. His 18 Dec 00:33 report counts CORE_OWN_ENSEMBLE_BELOW 1,110 and
 * CORE_NO_NAMED_SETUP 241 native refusals in 22.7 minutes; 18 of the report's runners carry CORE's own-ensemble refusal
 * as their binding reason. The chart shapes are his own buys: DCzzug and APKu58 bought rising, ALTSZN bought falling.
 */
class Aate9608CoreBuysAGreenChartTest {
    private val now = 1_797_520_000_000L
    private val s = 1_000L
    private val rising = ChartDirection9607.read9607(listOf(now - 300 * s to 1.00, now - 60 * s to 1.05), 1.08, now)
    private val falling = ChartDirection9607.read9607(listOf(now - 300 * s to 1.10, now - 60 * s to 1.05), 1.00, now)
    private val bounce = ChartDirection9607.read9607(listOf(now - 300 * s to 1.20, now - 60 * s to 1.00), 1.02, now)
    private val unread = ChartDirection9607.read9607(emptyList(), 1.0, now)

    @Test fun coreTakesAGreenCoinNoSpecialistQualifiedOn() {
        assertEquals(ChartDirection9607.State9607.GREEN, rising.state)
        assertTrue(ChartDirection9607.coreGreen9608(rising, 0, 4_000.0, false))
    }

    @Test fun coreDoesNotTakeARedMixedOrUnreadChartOnTheChartAlone() {
        assertFalse(ChartDirection9607.coreGreen9608(falling, 0, 4_000.0, false))
        assertFalse(ChartDirection9607.coreGreen9608(bounce, 0, 4_000.0, false))
        assertFalse(ChartDirection9607.coreGreen9608(unread, 0, 4_000.0, false))
    }

    @Test fun aQualifiedSpecialistKeepsItsCoinAndSafetyAndAnUnreadPoolStillRefuse() {
        assertFalse(ChartDirection9607.coreGreen9608(rising, 1, 4_000.0, false)) // the specialist (or the ensemble) owns it
        assertFalse(ChartDirection9607.coreGreen9608(rising, 0, 4_000.0, true))  // safety blocked
        assertFalse(ChartDirection9607.coreGreen9608(rising, 0, 0.0, false))     // pool not read
        assertFalse(ChartDirection9607.coreGreen9608(rising, 0, Double.NaN, false))
    }

    @Test fun theGreenReasonOwnsTheCycleLikeTheEnsembleDoes() {
        fun owner(reason: String, named: Boolean = true) =
            CoreNativeDispatch8527.nativeConsensusOwner8851(true, 800L, true, true, reason, named, true)
        assertTrue(owner(ChartDirection9607.CORE_GREEN_REASON_9608))
        assertTrue(owner("CORE_ENSEMBLE_MOONSHOT+QUALITY"))
        assertFalse(owner("CORE_GENERALIST_NO_SPECIALIST_FIT"))
        assertFalse(owner(ChartDirection9607.CORE_GREEN_REASON_9608, named = false))
        assertFalse(CoreNativeDispatch8527.nativeConsensusOwner8851(true, 7_000L, true, true,
            ChartDirection9607.CORE_GREEN_REASON_9608, true, true)) // a stale snapshot cannot elect
    }

    @Test fun theGreenChartIsANamedExecutableSetupForCore() {
        assertTrue(SetupAuthority8535.requiresNamedSetup8535("CORE"))
        assertTrue(SetupAuthority8535.executable8535(ChartDirection9607.GREEN_SETUP_9608, null))
    }

    @Test fun theCoreBlockReadsTheChartAndKeepsItsOlderGrounds() {
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        val core = bridge.substringAfter("val chart9608 =").substringBefore("out[\"CORE\"] = NativeLaneAge8521.review8521")
        assertTrue(core.contains("ChartDirection9607.coreGreen9608(chart9608, s.size, ts.lastLiquidityUsd, ts.safety.isBlocked)"))
        assertTrue(core.contains("val coreOk = ensemble || fallback || green9608"))
        assertTrue(core.contains("green9608 -> com.lifecyclebot.engine.truth.ChartDirection9607.CORE_GREEN_REASON_9608"))
        assertTrue(core.contains("ChartDirection9607.GREEN_SETUP_9608.takeIf { green9608 }"))
        assertTrue(core.contains("fallback -> \"CORE_GENERALIST_NO_SPECIALIST_FIT\""))
        assertTrue(core.contains("coreOk, coreScore, coreConfidence"))
        val chart = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        // the native read asks nothing of the admission's clock or counters
        val read = chart.substringAfter("fun readOf9608(").substringBefore("\n")
        assertTrue(read.contains("read9607(marks9607(ts), ts.lastPrice, nowMs)"))
        assertTrue(chart.contains("coreGreen9608=\${coreGreens9608.get()}"))
    }
}
