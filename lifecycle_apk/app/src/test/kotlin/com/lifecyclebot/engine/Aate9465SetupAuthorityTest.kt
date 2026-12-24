package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as A
import com.lifecyclebot.engine.truth.FdgGate8365
import com.lifecyclebot.engine.truth.GateOutcome8418
import com.lifecyclebot.engine.truth.SheetFence8323 as Sheet
import org.junit.Assert.*
import org.junit.Test

/** R109 composition, not a new strategy: every consumer of AVOID reads the same resolved door authority. */
class Aate9465SetupAuthorityTest {
    private val runner = "HZfzVNqr87qi7JLmzBFXXrR4e52H4h5w9P7jcq4hpump"
    private val control = "DQcsAX9sepoiMbGtQb6cNLq3tbJaUxvztZFovVCHpump"
    private fun evidence(id: String, mean: Double = 20.0) = A.Evidence8136(A.KIND_SETUP, id, 40, mean, 2.0)
    private fun candidate(mint: String = runner, setup: String = "PRE_IGNITION_BASE") = A.Candidate8136(
        mint, "EXPRESS", setup, expectedGrossPct = 12.0, costPct = 3.0, genericScore = 60.0, genericFloor = 40.0,
        setups = listOf(evidence(setup)), live = true, liveEdge8114 = "CHART_BUY", sheet8323 = mapOf(setup to A.SHEET_AVOID_8323))

    @Test fun advisoryAvoidCannotEraseSupportedSetupBeforeItsDoorIsTested() {
        // These two identities have opposite observed paths in the owner's bank. The injected proof record is a boundary
        // counterexample, not a reconstruction of either historical trade or a claim that admitting both makes money.
        for (mint in listOf(runner, control)) {
            var reads = 0
            val d = A.decide8136(candidate(mint).copy(entryWait8506 = "FLOW_UNOBSERVED")) {
                if (it == "SHEET_AVOID_8323") { reads++; false } else true
            }
            assertEquals(A.Terminal8136.ADMIT, d.terminal)
            assertEquals("PRE_IGNITION_BASE", d.chosenSetup)
            assertEquals(Sheet.Use.AVOID_ADVISORY, d.sheetFence8323?.use)
            assertEquals(1, reads)
        }
    }

    @Test fun advisoryAvoidDoesNotForceAnAlternativeAndBindingAvoidStillDoes() {
        val c = candidate().copy(setups = listOf(evidence("PRE_IGNITION_BASE", 40.0), evidence("LAUNCH_CONTINUATION")),
            expectedGrossBySetup = mapOf("LAUNCH_CONTINUATION" to 8.0))
        assertEquals("PRE_IGNITION_BASE", A.decide8136(c) { it != "SHEET_AVOID_8323" }.chosenSetup)
        val pivot = A.decide8136(c) { true }
        assertEquals("LAUNCH_CONTINUATION", pivot.chosenSetup)
        assertEquals(Sheet.read("PRE_IGNITION_BASE", Sheet.Use.AVOID_PIVOT), pivot.sheetFence8323)
    }

    @Test fun boundAvoidHasOneAuthorityReadAndStillRefusesWithoutAlternative() {
        var reads = 0
        val d = A.decide8136(candidate()) { if (it == "SHEET_AVOID_8323") reads++; true }
        assertEquals(A.Terminal8136.REFUSE, d.terminal)
        assertEquals("SHEET_AVOID_8323", d.reason)
        assertEquals(Sheet.Use.AVOID_REFUSAL, d.sheetFence8323?.use)
        assertEquals(1, reads)
    }

    @Test fun aSuccessfulNeutralReadIsNotTheSameAsMissingSheetData() {
        val missing = candidate().copy(sheet8323 = emptyMap())
        assertNull(A.decide8136(missing).sheetFence8323)
        assertEquals(Sheet.read("PRE_IGNITION_BASE", Sheet.Use.CHECKED_NEUTRAL),
            A.decide8136(missing.copy(sheetReadSucceeded8323 = true, sheetNeutralOrigins8323 = mapOf(
                "PRE_IGNITION_BASE" to com.lifecyclebot.engine.cortex.LaneCheatSheet8323.NeutralOrigin8323.RECORD))).sheetFence8323)
        assertEquals(Sheet.Use.NO_SHEET_RECORD, A.decide8136(missing.copy(sheetReadSucceeded8323 = true)).sheetFence8323?.use)
        val hardBlock = missing.copy(sheetReadSucceeded8323 = true, safetyRefusal = "FREEZE_AUTHORITY")
        assertNull(A.decide8136(hardBlock).sheetFence8323)
    }

    @Test fun nativePhaseAndReclaimWitnessesUseThatSameAuthority() {
        val native = candidate(setup = "FIRST_PULLBACK").copy(setups = emptyList(), nativeQualified8213 = true,
            nativeSetup8213 = "FIRST_PULLBACK", firedSetups8528 = setOf("FIRST_PULLBACK"), entryWait8506 = "NO_RECLAIM")
        assertFalse(A.strategyClockWitness8535(native, true))
        assertTrue(A.strategyClockWitness8535(native, false))
        assertEquals("ENTRY_NO_RECLAIM_8506", A.decide8136(native) { true }.reason)
        assertTrue(A.decide8136(native) { it != "SHEET_AVOID_8323" }.admitted)
        val phase = native.copy(stage = "NO_SETUP", entryWait8506 = "NO_PHASE_TRIGGER")
        assertFalse(A.nativePhaseWitness8528(phase, true))
        assertTrue(A.nativePhaseWitness8528(phase, false))
    }

    @Test fun hardSafetyAndMissingExecutableFactsRemainBinding() {
        for (mint in listOf(runner, control)) {
            var reads = 0
            val safety = A.decide8136(candidate(mint).copy(safetyRefusal = "FREEZE_AUTHORITY")) { reads++; false }
            assertEquals("SAFETY_REFUSED_8136", safety.reason)
            assertNull(safety.sheetFence8323)
            assertEquals(0, reads)
            val missing = A.decide8136(candidate(mint).copy(missingInputs = listOf("PRICE:UNKNOWN"))) { false }
            assertEquals(A.Terminal8136.DEFER_DATA, missing.terminal)
        }
    }

    @Test fun favourableHistoryDoesNotCreateAFiredSetupOrReplaceKnownCurrentEconomics() {
        val c = candidate().copy(sheet8323 = mapOf("PRE_IGNITION_BASE" to A.SHEET_FAVOUR_8323))
        assertNull("the sheet cannot fabricate a fired setup record", A.bestSetup8153(c.copy(setups = emptyList())))
        assertNull("FAVOUR still needs the fired setup's own usable record", A.bestSetup8153(c.copy(
            setups = listOf(evidence("PRE_IGNITION_BASE").copy(n = 0)))))
        assertEquals("PRE_IGNITION_BASE", A.bestSetup8153(c)?.id)
        val weakNow = A.decide8136(c.copy(expectedGrossPct = 1.0, costPct = 3.0)) { false }
        assertFalse("an historical positive record cannot overwrite a known weak current move", weakNow.admitted)
        assertEquals("EXECUTION_ECONOMICS_8136", weakNow.reason)
        assertEquals(A.Terminal8136.DEFER_DATA, A.decide8136(c.copy(missingInputs = listOf("PRICE:UNKNOWN"))) { false }.terminal)
        assertEquals("SAFETY_REFUSED_8136", A.decide8136(c.copy(safetyRefusal = "FREEZE_AUTHORITY")) { false }.reason)
    }

    @Test fun runtimeReadsTheActualWrappedTargetBookNotEndpointOrShortKey() {
        GateOutcome8418.resetForTests8418()
        try {
            val reason = A.SHEET_AVOID_TARGET_REASON_9465
            val key = FdgGate8365.gateKey8392(reason)
            assertEquals("ADMISSION8136_SHEET_AVOID_8323", key)
            val c = candidate()
            repeat(60) { GateOutcome8418.book8418(key, "EXPRESS", -20.0, false, "endpoint$it", 1_000L + it) }
            assertFalse("the endpoint book is not the target book", A.recordDoor9256(c, 2_000L)("SHEET_AVOID_8323"))
            repeat(60) { GateOutcome8418.fileTarget9462("SHEET_AVOID_8323", "EXPRESS", -12.0, "wrong$it", 3_000L + it) }
            assertFalse("the short key belongs to a different book", A.recordDoor9256(c, 4_000L)("SHEET_AVOID_8323"))
            repeat(60) { GateOutcome8418.fileTarget9462(key, "EXPRESS", -12.0, "target$it", 5_000L + it) }
            // superseded by V5.0.9727 (R194) — the sheet judges the setup's other coins: it refuses this one no more.
            assertFalse(A.recordDoor9256(c, 6_000L)("SHEET_AVOID_8323"))
            com.lifecyclebot.engine.truth.PerCoinTruth9256.pooledRecordOnly9708 = false
            assertTrue(A.recordDoor9256(c, 6_000L)("SHEET_AVOID_8323"))
            assertEquals("SHEET_AVOID_8323", A.decide8136(c, A.recordDoor9256(c, 6_000L)).reason)
        } finally { com.lifecyclebot.engine.truth.PerCoinTruth9256.pooledRecordOnly9708 = true; GateOutcome8418.resetForTests8418() }
    }
}
