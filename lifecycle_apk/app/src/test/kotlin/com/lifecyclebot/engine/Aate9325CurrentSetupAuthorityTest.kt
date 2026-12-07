package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907 as Playbook
import com.lifecyclebot.engine.cortex.SetupAuthority8535 as Authority
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Current predicates, direction and decision clocks. Synthetic cases; no hindsight profit threshold. */
class Aate9325CurrentSetupAuthorityTest {
    private fun frame(bp: Double = 62.0, chg: Double = 1.0, hour: Double = 20.0, vol: Double = 60.0,
                      tx: Double = 3.0, run: Double = 25.0): Playbook.F =
        Playbook.F(age = 40.0, runup = run, pxPeak = 0.90, dd = 10.0, bp = bp,
            liq = 20_000.0, mcap = 80_000.0, top = 12.0, chg5m = chg, chg1h = hour,
            holderGrowth = Double.NaN, volAccel = vol, planSetup = "", launchPhase = "",
            tapeDevSold = 0.0, tapeLargest = 25.0, migrated8308 = true, txVelocity = tx)

    // Reflect only to exercise the predecessor's category-only behavior in the frozen owner witness.
    private fun named(lane: String, setup: String, f: Playbook.F?): Boolean? {
        val m = Playbook.javaClass.methods.firstOrNull { it.name == "namedSetupFires9325" }
        return if (m == null) Authority.executable8535(setup, f) else m.invoke(Playbook, lane, setup, f) as Boolean?
    }
    private fun native(prefix: String, f: Playbook.F?) = Authority.executable8535(prefix + "neutral_momentum", f)

    @Test fun aNamedMigrationSetupExpiresWhenItsSameWindowBuyersNoLongerSupportIt() {
        assertEquals(true, named("MOONSHOT", "POST_MIGRATION_HOLD", frame()))
        assertEquals(false, named("MOONSHOT", "POST_MIGRATION_HOLD", frame(bp = 46.25)))
        assertEquals(false, named("MOONSHOT", "POST_MIGRATION_HOLD", frame(chg = -10.0)))
        assertEquals(false, named("MOONSHOT", "POST_MIGRATION_HOLD", null))
    }

    @Test fun aNamedFlagDoesNotSurviveItsCurrentPredicateFailing() {
        assertEquals(true, named("TREASURY", "MICRO_FLAG", frame(chg = 0.5)))
        assertEquals(false, named("TREASURY", "MICRO_FLAG", frame(bp = 20.0, chg = -8.0)))
        assertEquals(false, named("TREASURY", "MICRO_FLAG", frame(chg = 12.0)))
    }

    @Test fun currentReclaimPredicatesKeepTheirOwnNegativeFiveMinuteClock() {
        val dip = frame(chg = -3.0, hour = 18.0)
        assertEquals(true, named("MOONSHOT", "MOMENTUM_PULLBACK_5M", dip))
        assertTrue(Authority.executable8535("MOMENTUM_PULLBACK_5M", dip))
        assertEquals(true, named("MOONSHOT", "RECLAIM_AFTER_WEAKNESS", frame(chg = 2.0, hour = -15.0)))
    }

    @Test fun externalNativeEventsAreNotInventedPlaybookPredicates() {
        assertNull(named("MOONSHOT", "RUNNER_FORMING_8260", frame()))
        assertTrue(Authority.executable8535("RUNNER_FORMING_8260", frame()))
    }

    @Test fun freeTextNativeRulesNeverAuthorizeAnUnobservedEntry() {
        for (prefix in listOf("NATIVE_RULE_8535:", "NATIVE_READY_8270:")) {
            assertFalse(prefix, native(prefix, null))
            assertFalse(prefix, native(prefix, frame(bp = Double.NaN)))
            assertFalse(prefix, native(prefix, frame(chg = Double.NaN)))
        }
    }

    @Test fun sellActivityAndFallingPriceDoNotBecomeAFallbackBreakout() {
        for (prefix in listOf("NATIVE_RULE_8535:", "NATIVE_READY_8270:")) {
            assertFalse(prefix, native(prefix, frame(bp = 26.0, chg = -8.0, vol = 95.0, tx = 120.0)))
            assertFalse(prefix, native(prefix, frame(bp = 66.0, chg = -1.0, vol = 95.0, tx = 120.0)))
            assertFalse(prefix, native(prefix, frame(bp = 50.0, chg = 10.0)))
            assertFalse(prefix, native(prefix, frame(bp = 110.0, chg = 10.0)))
        }
    }

    @Test fun anObservedEarlyBreakoutCanUseVolumeOrVelocityBeforeTheTwoPercentLeg() {
        for (prefix in listOf("NATIVE_RULE_8535:", "NATIVE_READY_8270:")) {
            assertTrue(prefix, native(prefix, frame(chg = 0.5, vol = 60.0, tx = Double.NaN)))
            assertTrue(prefix, native(prefix, frame(chg = 0.5, vol = Double.NaN, tx = 3.0)))
            assertTrue(prefix, native(prefix, frame(chg = 2.0, vol = Double.NaN, tx = Double.NaN)))
            assertFalse(prefix, native(prefix, frame(chg = 0.5, vol = 10.0, tx = 1.0)))
            assertFalse(prefix, native(prefix, frame(run = 151.0)))
        }
    }

    @Test fun nativeAndFeatureFramesCannotComeFromAfterTheDecisionClock() {
        assertTrue(SpecialistBrainBridge7542.snapshotReadable8169(10_000L, 15_000L))
        assertFalse(SpecialistBrainBridge7542.snapshotReadable8169(10_000L, 15_001L))
        assertFalse(SpecialistBrainBridge7542.snapshotReadable8169(15_001L, 15_000L))
        assertFalse(SpecialistBrainBridge7542.snapshotReadable8169(0L, 1_000L))
        assertEquals(Playbook.Obs8084.INVALID, Playbook.bpObs8084(62.0, 38.0, 15_001L, 15_000L))
        assertEquals(Playbook.Obs8084.INVALID, Playbook.chgObs8084(5.0, 10.0, 15_001L, 15_000L))
        assertEquals(Playbook.Obs8084.STALE, Playbook.bpObs8084(62.0, 38.0, 1L, 1_000_000L))
        assertEquals(Playbook.Obs8084.STALE, Playbook.chgObs8084(5.0, 10.0, 1L, 1_000_000L))
    }

    @Test fun theRealAdapterUsesOneCurrentFeatureFrameAndAnExplicitNativeClock() {
        val file = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(file.contains("SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint, nowMs)"))
        assertTrue(file.contains("pb.namedSetupFires9325(lane, id, features8535) != false"))
        assertTrue(file.contains("val selected = selectedRaw8535?.takeIf { triggered8535(it) }"))
        assertTrue(file.contains("pb.strategyOptions8153(ts, lane, nowMs).filter { triggered8535(it.id) }"))
        assertTrue(file.contains("it.isNotBlank() && !it.equals(\"NONE\", true) && triggered8535(it)"))
    }
}
