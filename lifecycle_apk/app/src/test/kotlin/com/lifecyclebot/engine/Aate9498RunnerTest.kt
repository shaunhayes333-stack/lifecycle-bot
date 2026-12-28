package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144 as A
import com.lifecyclebot.engine.truth.RunnerCapture8017 as R
import com.lifecyclebot.engine.truth.RunnerCheckpoint9498
import com.lifecyclebot.engine.truth.RunnerFunnel8297.Stage8297
import com.lifecyclebot.engine.truth.RunnerFunnel8535 as Funnel
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Aate9498RunnerTest {
    @get:Rule val dir = TemporaryFolder()
    private val native = A.Trace8144("MintXYZ", "XYZ", "SHITCOIN", 310.0, 10000L, 1000L, "PUMP",
        "KNOWN", "CHAIN", 60000L, 20000.0, 2000L, "SHITCOIN:Y:70:ok", "SHITCOIN", "IGNITION",
        "", "", "", "", "", "", 0.001, 2000L, 4.4, true, "CURVE", false)
    private val run = R.Run(native.mint, native.symbol, native.lane, native.markPx, native.detectedAtMs, "")

    @Test fun aSafetyFindingBelongsToOneRunAndLane() {
        val t = native.copy(safety9114 = "LP only 12% locked")
        assertEquals(t.safety9114, R.safetyForRun9499(run, t))
        for (other in listOf(null, t.copy(mint = "other"), t.copy(lane = "CORE"),
            t.copy(detectedAtMs = t.detectedAtMs + 1L), t.copy(safety9114 = " ")))
            assertEquals("finding not kept", R.safetyForRun9499(run, other))
    }

    @Test fun sameGateLaterPeakSurvivesRestartWithItsOwnClock() {
        val f = dir.newFile().apply { writeText(A.toJson8144(native).toString() + "\n") }
        val c = RunnerCheckpoint9498()
        c.restore(f, { A.fromJson8144(JSONObject(it)) }) { assertEquals(native, it.single()) }
        run.peakPct = 413.0
        run.peakAtMs = 12000L
        val base = A.refine9498(native, "", null, false)
        assertSame(native, base)
        val peak = R.withObservedPeak9487(base, run)
        assertNotSame(native, peak)
        c.write(f, { listOf(peak) }) { A.toJson8144(it).toString() }
        RunnerCheckpoint9498().restore(f, { A.fromJson8144(JSONObject(it)) }) {
            val row = it.single()
            assertEquals(native.copy(peakPct = 413.0, peakObservedMs9487 = 12000L), row)
            assertEquals(12000L, R.restorePeak9487(row, 13000L))
            assertSame(row, R.withObservedPeak9487(row, run))
            assertEquals(0L, R.restorePeak9487(row, 11000L))
        }
    }

    @Test fun aLaterDetectionOrDifferentBasisCannotSupplyThisPeak() {
        run.peakPct = 410.0
        run.peakAtMs = 12000L
        for (other in listOf(native.copy(mint = "MintXYZ2"), native.copy(lane = "CORE"),
            native.copy(detectedAtMs = 10001L), native.copy(markPx = 0.002), native.copy(peakPct = 420.0))) {
            assertSame(other, R.withObservedPeak9487(other, run))
        }
        val held = A.refine9498(native, "OLD_GATE", "NO_CAPITAL", true)
        assertTrue(held.held)
        assertSame(held, A.refine9498(held, "OLD_GATE", "NO_CAPITAL", false))
    }

    @Test fun missingAdmissionIsNotAnAdmittedMissOnAnyReport() {
        for (row in listOf(native, native.copy(admission = "ADMIT:EDGE@SHITCOIN"))) {
            val verdict = A.classify8144(row)
            assertEquals(A.Miss8144.DATA_GAP, verdict.miss)
            assertEquals(Funnel.Bucket.DATA_GAP, Funnel.bucketOf8535(row, verdict))
            assertEquals(Stage8297.UNVERIFIED, R.attribution8297(run, row).stage)
            assertEquals(verdict.gate, R.attribution8297(run, row).gate)
        }
        assertEquals(Stage8297.NOT_EVALUATED, R.attribution8297(run, null).stage)
        val line = Funnel.line8535(listOf(native))
        assertTrue(line.contains("no_buy_attempt=0") && line.contains("data_gap=1"))
        assertTrue(line.contains("bankableMissedPctOfTicket=UNKNOWN") && line.contains("realizedEvidence=false"))
    }

    @Test fun firstForwardLabelIsNeitherAFdgVerdictNorAFill() {
        val r = R.Run(native.mint, native.symbol, native.lane, native.markPx, native.detectedAtMs, "",
            1000L, true, "SEPARATE_SETUP", 1600L)
        val frozen = A.fromJson8144(A.toJson8144(R.withObservedPeak9487(native, r)))
        assertEquals(true, frozen.labelAdmit9498)
        assertEquals(1000L, frozen.labelMs9498)
        assertEquals(1600L, frozen.labelBasisMs9498)
        assertEquals("SEPARATE_SETUP", frozen.labelSetup9498)
        assertFalse(frozen.held)
        assertEquals("IGNITION", frozen.setup)
        assertEquals(A.Miss8144.DATA_GAP, A.classify8144(frozen).miss)
        assertEquals(Stage8297.UNVERIFIED, R.attribution8297(r, frozen).stage)
        val later = R.Run(native.mint, native.symbol, native.lane, native.markPx, native.detectedAtMs, "",
            2000L, false, "LATER", 2100L)
        assertSame(frozen, R.withObservedPeak9487(frozen, later))
        assertNull(A.fromJson8144(JSONObject()).labelAdmit9498)
    }

    @Test fun anotherLanesBindingCannotExplainThisRunnerOrEraseAHeldLot() {
        val row = native.copy(admission = "REFUSE:SAFETY@SHITCOIN", fdgLane = "SHITCOIN",
            fdgVerdict = "REFUSED:SAFETY", binding = "SAFETY_HARD_BLOCK",
            bindingEvidence = "lane=SHITCOIN liq=20000", safety9114 = "holder veto")
        assertEquals(Stage8297.SAFETY, R.attribution8297(run, row).stage)
        for (split in listOf(row.copy(bindingEvidence = "lane=EXPRESS liq=20000"),
                row.copy(admission = "ADMIT:EDGE@MOONSHOT"), row.copy(fdgLane = "CORE"))) {
            val frozen = A.fromJson8144(A.toJson8144(split))
            val a = R.attribution8297(run, frozen)
            // V5.0.9801 (R262) — the furthest stage stands, and its gate names the lane that decided it
            assertEquals(Stage8297.SAFETY, a.stage)
            assertTrue(a.gate, a.gate.endsWith("@" + R.splitLane9801(run.lane, A.evidence8153(frozen, "lane"), frozen.admission, frozen.fdgLane)))
            assertEquals("SAFETY_HARD_BLOCK", frozen.binding)
            assertEquals("holder veto", frozen.safety9114)
            val held = R.Run(native.mint, native.symbol, native.lane, native.markPx, native.detectedAtMs, "")
            held.holding("lot", true, 1500L, native.markPx, native.markPx)
            assertEquals(Stage8297.HOLDING, R.attribution8297(held, frozen).stage)
        }
    }

    @Test fun aResearchCohortCannotEstablishARejectionByATrader() {
        for (key in listOf("LPSTATE8725_PROVEN", "LPSTATE8725_LP_BLOCKED",
                "SETUP8692_FOLLOW_SIZE", "PLANWAIT_LAUNCH", "PLANADMIT_FLOW")) {
            val r = R.Run(native.mint, native.symbol, key, native.markPx, native.detectedAtMs, "$key:ALLOW")
            assertEquals("RESEARCH_COHORT", R.attribution8297(r, null).gate)
            val same = native.copy(lane = key, binding = "SAFETY_HARD_BLOCK", bindingEvidence = "")
            assertEquals(Stage8297.UNVERIFIED, R.attribution8297(r, same).stage)
            assertEquals("RESEARCH_COHORT", R.attribution8297(r, same.copy(fdgLane = "CORE")).gate.substringBefore('@'))   // V5.0.9801
            r.holding("lot", true, 1500L, native.markPx, native.markPx)
            assertEquals(Stage8297.HOLDING, R.attribution8297(r, same).stage)
        }
        assertEquals(Stage8297.SAFETY, R.attribution8297(run, native.copy(binding = "SAFETY_HARD_BLOCK")).stage)
    }

    @Test fun preserveAllowAndExplicitSafetyRefusal() {
        val allow = native.copy(fdgVerdict = "ALLOW", fdgLane = "SHITCOIN")
        assertEquals(Stage8297.ADMITTED_NOT_BOUGHT, R.attribution8297(run, allow).stage)
        assertEquals(Funnel.Bucket.NO_BUY_ATTEMPT, Funnel.bucketOf8535(allow, A.classify8144(allow)))
        val refused = allow.copy(binding = "SAFETY_HARD_BLOCK")
        assertEquals(Stage8297.SAFETY, R.attribution8297(run, refused).stage)
        assertEquals(Funnel.Bucket.CORRECT_AT_DECISION, Funnel.bucketOf8535(refused, A.classify8144(refused)))
    }
}
