package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.io.File

/** Actual bounded journal owner and first-labeler producer; synthetic identities, no inferred fill. */
class Aate9326RunnerPickTraceTest {
    private val d = DecisionEpisode8535
    private val mint = "AbCdEFghJKmNPQrSTuvWXyz123456789abcdefghpump"
    private val at = 1_000_000L
    @Before fun before() { d.clearForTest8535(); RunnerHunter9230.resetForTest9230() }
    @After fun after() { d.clearForTest8535(); RunnerHunter9230.resetForTest9230() }
    private fun pick(id: Long = 1L, time: Long = at, m: String = mint): RunnerHunter9230.EntryPick {
        d.noteRunnerPick9326(m, time, id, 0.00002, "LIVE", 19L)
        return RunnerHunter9230.EntryPick(m, time, 0.00002, id)
    }
    private fun admit(p: RunnerHunter9230.EntryPick?, lane: String = "MOONSHOT", version: Long = 7L,
                      time: Long = at + 500L, m: String = mint, terminal: String = "ADMIT", reason: String = "NATIVE") {
        d.noteAdmission8535(lane, m, version, terminal, reason, "BREAKOUT_RUNNER", listOf("current"), time,
            evidence8876 = if (p == null) "" else RunnerHunter9230.KIND_9230, mode9302 = "LIVE", hunterPick9326 = p)
    }
    private fun rows() = d.runnerPickDiagnostics9326(256)

    @Test fun pickKeepsFullIdentityAndItsOwnClockWithoutInventingCandidateOrFill() {
        pick(); val p = rows().single()
        assertEquals(mint, p.mint); assertEquals(at, p.pickAtMs); assertEquals("$mint|9234|$at|1", p.key)
        assertTrue(p.processId.isNotBlank()); assertEquals(d.processIdentity9326, p.processId)
        assertEquals("LIVE", p.mode); assertEquals(19L, p.generation); assertTrue(p.candidates.isEmpty())
        val json = DiagnosticsPayload9302.runnerPick9326(p, 0L, emptyList())
        assertFalse(json.getBoolean("dispatchIsCompletedEvaluation"))
        assertTrue(json.isNull("labelerFirstCandidateVersion")); assertEquals(0, json.getJSONArray("candidates").length())
    }

    @Test fun actualFirstLabelerProducerPreservesLaneAndDoesNotBecomeCandidateAdmission() {
        val p = RunnerHunter9230.Pick9230(at, 0.00002, 99.0, 0, 24.0)
        RunnerHunter9230.pickForTest9230(mint, p)
        d.noteRunnerPick9326(mint, p.atMs, p.dispatchIdentity9311, p.decisionPxUsd, "LIVE", 19L)
        RunnerHunter9230.onDecision9230(mint, true, "NATIVE_READY", at + 100L, "CORE")
        RunnerHunter9230.onDecision9230(mint, false, "LATER_GATE", at + 200L, "MOONSHOT")
        val row = rows().single()
        assertEquals("CORE", row.labelerLane); assertEquals(at + 100L, row.labelerAtMs)
        assertEquals("ADMITTED:NATIVE_READY", row.labelerVerdict); assertTrue(row.candidates.isEmpty())
        assertEquals("FORWARD_LABELER_OBSERVATION_NOT_CANDIDATE_FDG_OR_FILL",
            DiagnosticsPayload9302.runnerPick9326(row, 0L, emptyList()).getString("labelerFirstStage"))
        val replacement = RunnerHunter9230.Pick9230(at, 0.00002, 100.0, 0, 24.0)
        RunnerHunter9230.pickForTest9230(mint, replacement)
        d.noteRunnerPick9326(mint, replacement.atMs, replacement.dispatchIdentity9311, replacement.decisionPxUsd, "LIVE", 19L)
        RunnerHunter9230.onDecision9230(mint, false, "REPLACEMENT_FIRST", at + 300L, "MOONSHOT")
        val second = rows().first()
        assertEquals("MOONSHOT", second.labelerLane); assertEquals("REFUSED:REPLACEMENT_FIRST", second.labelerVerdict)
        assertEquals(at + 300L, second.labelerAtMs)
        assertEquals("ADMITTED:NATIVE_READY", rows().last().labelerVerdict)
    }

    @Test fun futureAndExpiredLabelerObservationsCannotAttachToThePick() {
        pick()
        d.noteRunnerLabeler9326(mint, at, 1L, "CORE", true, "FUTURE", at - 1)
        d.noteRunnerLabeler9326(mint, at, 1L, "CORE", true, "LATE", at + 30_001L)
        assertEquals(0L, rows().single().labelerAtMs)
        d.noteRunnerLabeler9326(mint, at, 1L, "CORE", false, "EXACT_WINDOW_END", at + 30_000L)
        assertEquals(at + 30_000L, rows().single().labelerAtMs)
    }

    @Test fun candidateNeedsTheCapturedExactPickAndTheExistingThirtySecondWindow() {
        val p = pick()
        admit(p, version = 1L, time = at - 1L)
        admit(p, version = 2L, time = at + 30_001L)
        admit(p.copy(mint = mint.lowercase()), version = 3L)
        admit(p.copy(identity9326 = 0L), version = 4L)
        admit(p.copy(priceUsd = 0.00003), version = 5L)
        admit(null, version = 6L)
        assertTrue(rows().single().candidates.isEmpty())
        admit(p, version = 7L, time = at + 30_000L)
        val e = rows().single().candidates.single()
        assertEquals(7L, e.version); assertEquals(at + 30_000L, e.admissionAtMs)
    }

    @Test fun sameMintAndSameClockReplacementStillHaveDistinctOriginalIdentities() {
        val p1 = pick(1L); val p2 = pick(2L)
        admit(p1, version = 1L); admit(p2, version = 2L)
        assertEquals(2, rows().size)
        assertEquals(listOf(1L), rows().single { it.key.endsWith("|1") }.candidates.map { it.version })
        assertEquals(listOf(2L), rows().single { it.key.endsWith("|2") }.candidates.map { it.version })
    }

    @Test fun fdgAndExecutionJoinOnlyTheirOwnLaneAndCandidateVersion() {
        val p = pick()
        d.noteNative8535("MOONSHOT", mint, 7L, 51.0, 100.0, true, "OLDER_NATIVE_SETUP", at + 400L)
        admit(p)
        d.noteFdg8535("CORE", mint, 7L, false, "OTHER_LANE", at + 600L, true)
        d.noteFdg8535("MOONSHOT", mint, 8L, false, "OTHER_VERSION", at + 601L, true)
        assertEquals("", rows().single().candidates.single().fdg)
        d.noteFdg8535("MOONSHOT", mint, 7L, false, "EXACT_SAFETY_REASON", at + 602L, true)
        val e = rows().single().candidates.single()
        assertEquals("EXACT_SAFETY_REASON", e.fdgReason); assertTrue(e.fdgExactCandidate)
        assertEquals(at + 602L, e.fdgAtMs)
        assertEquals("OLDER_NATIVE_SETUP", e.setup)
        assertEquals("BREAKOUT_RUNNER", e.admissionSetup)
    }

    @Test fun aLatestVersionFallbackIsExplicitlyNotAnExactFdgOrExecutionReceipt() {
        val p = pick(); admit(p)
        d.noteFdg8535("MOONSHOT", mint, 7L, true, null, at + 600L, false)
        d.noteStage8535("MOONSHOT", mint, 7L, "EXEC", at + 700L, false)
        val e = DiagnosticsPayload9302.episode(rows().single().candidates.single(), 0L, emptyList())
        assertFalse(e.getBoolean("fdgExactCandidateVersion")); assertFalse(e.getBoolean("execExactCandidateVersion"))
        assertFalse(e.getBoolean("execStageProvesFill")); assertTrue(e.isNull("execEventId"))
    }

    @Test fun exactExecutionCallbackKeepsAttemptIdButNeverClaimsAConfirmedFill() {
        val p = pick(); admit(p)
        val attempt = "19:LIVE:$mint:BUY:MOONSHOT:7:ticket-1"
        assertTrue(OwnershipChain8364.exactDeskEvent9326("MOONSHOT", mint, 7L, attempt))
        assertFalse(OwnershipChain8364.exactDeskEvent9326("CORE", mint, 7L, attempt))
        assertFalse(OwnershipChain8364.exactDeskEvent9326("MOONSHOT", mint, 8L, attempt))
        d.noteStage8535("MOONSHOT", mint, 7L, "TICKET", at + 600L, true, attempt)
        d.noteStage8535("MOONSHOT", mint, 7L, "EXEC", at + 40_000L, true, attempt)
        val e = DiagnosticsPayload9302.episode(rows().single().candidates.single(), 0L, emptyList())
        assertEquals(at + 40_000L, e.getLong("execAtMs"))
        assertTrue(e.getBoolean("execExactCandidateVersion")); assertEquals(attempt, e.getString("execEventId"))
        assertFalse(e.getBoolean("execStageProvesFill"))
    }

    @Test fun aConflictingReassessmentCannotSilentlyReplaceTheOriginalPick() {
        val p1 = pick(1L); val p2 = pick(2L)
        admit(p1); admit(p2)
        val original = rows().single { it.key.endsWith("|1") }.candidates.single()
        assertTrue(original.runnerPickConflict)
        assertTrue(rows().single { it.key.endsWith("|2") }.candidates.isEmpty())
        assertEquals("CONFLICTING_REASSESSMENT_DO_NOT_ATTRIBUTE",
            DiagnosticsPayload9302.episode(original, 0L, emptyList()).getString("runnerPickMatch"))
    }

    @Test fun traceStorageIsBoundedAndDoesNotBackfillEvictedPickIdentities() {
        val old = pick()
        repeat(d.MAX_RUNNER_PICKS_9326) { pick(it + 2L, at + it + 1L, "other-mint-$it") }
        assertEquals(d.MAX_RUNNER_PICKS_9326, rows().size)
        admit(old)
        assertTrue(rows().none { it.mint == mint })
        assertTrue(d.diagnostics9302(1).single().runnerPickKey.isBlank())
        assertTrue(d.runnerPickLine9326().contains("scope=LATEST_8_OF_256_PICKS_EPISODES_512"))
    }

    @Test fun curveAnswerCandidateKeepsItsSourceContextWithoutFabricatingAHunterPick() {
        d.noteAdmission8535("PROJECT_SNIPER", mint, 9L, "DEFER_DATA", "LIQUIDITY_PENDING", "BREAKOUT_RUNNER", emptyList(), at,
            mode9302 = "LIVE", sourceContext9326 = "CHAIN_CURVE_READ_8951", scannerContext9326 = "PUMP_PORTAL_WS")
        val e = DiagnosticsPayload9302.episode(d.diagnostics9302(1).single(), 0L, emptyList())
        assertEquals("CHAIN_CURVE_READ_8951", e.getString("sourceContextAtAssessmentStart"))
        assertFalse(e.getBoolean("sourceContextProvesDispatchOrigin")); assertTrue(e.isNull("runnerPickKey"))
        assertEquals("PROJECT_SNIPER", e.getString("lane")); assertEquals(9L, e.getLong("candidateVersion"))
        assertTrue(rows().isEmpty())
    }

    @Test fun dispatchIsAnObservedCallbackStageAndTheProductionConsumerCarriesTheOriginalPick() {
        pick(); d.noteRunnerDispatch9326(mint, at, 1L, "CALLBACK_INVOKED", at + 1L)
        d.noteRunnerDispatch9326(mint, at, 2L, "CALLBACK_THROWN", at + 2L)
        assertEquals("CALLBACK_INVOKED", rows().single().dispatch)
        assertTrue(rows().single().candidates.isEmpty())
        val c = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(c.contains("hunterPick9326 = candidate.marketCell8723?.hunterPick"))
        val r = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(r.contains("EntryPick(mint, p.atMs, p.decisionPxUsd, p.dispatchIdentity9311)"))
        assertTrue(r.contains("activePick9311(mint, nowMs) !== p"))
        val a = File("src/main/kotlin/com/lifecyclebot/engine/AutoDiagnostics9302.kt").readText()
        assertTrue(a.contains("runnerPickSource.name, runnerPickSource.receipt()"))
    }

    @Test fun exactRunnerHistorySurvivesUnrelatedEpisodes() {
        val p = pick()
        admit(p)
        val key = rows().single().key
        d.grab9499(key, "MOONSHOT", 7L, "VENUE_NOT_EXIT_SAFE", at + 2L)
        d.native9499(key, 7L, "MOONSHOT", at + 3L)
        repeat(600) { d.noteNative8535("CORE", "other$it", 9L, 1.0, 100.0, false, null, at + 800L) }
        d.noteFdg8535("MOONSHOT", mint, 8L, true, "OTHER", at + 810L, true)
        val r = d.runnerReview9499()
        assertTrue(r.contains("retainedCandidates=1"))
        assertTrue(r.contains("firstGrab=v7/MOONSHOT/VENUE_NOT_EXIT_SAFE"))
        assertTrue(r.contains("firstNative=v7/MOONSHOT"))
        assertTrue(r.contains("NO_EXACT_RECEIPT"))
        d.noteFdg8535("MOONSHOT", mint, 7L, false, "SAFETY", at + 820L, true)
        assertTrue(d.runnerReview9499().contains("fdg=BLOCK:SAFETY"))
        assertFalse(d.runnerReview9499().contains("fdg=ALLOW"))
    }
}
