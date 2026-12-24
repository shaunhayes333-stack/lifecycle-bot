package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeRead9645
import com.lifecyclebot.engine.truth.StrategyMove8153
import com.lifecyclebot.v3.eligibility.DGradeLooperTracker as Proposals
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch

class Aate9645DecisionEvidenceTest {
    private val engine = File("src/main/kotlin/com/lifecyclebot/engine")

    @Test fun namespacedAndNumericAssetsPreserveIdentity() {
        for (id in listOf("cg:solana", "cg:123", "static:eth:usd", "solana|token", "perps:btc", "unresolved:77")) {
            assertEquals(id to 19L, DeskObservation9645.externalKey("$id:19"))
            val event = DeskObservation9645(id, 19, "LIVE", true, 2)
            assertNull(event.invalid())
            assertEquals("ORIGIN", event.copy(crypto = false).invalid())
            assertNotEquals(event.scope, event.copy(mode = "PAPER").scope)
            assertNotEquals(event.scope, event.copy(mode = "SHADOW").scope)
            assertNotEquals(event.scope, event.copy(generation = 3).scope)
        }
        for (bad in listOf("cg::21", "cg:x:0", "cg:x:-1", "cg:x:9223372036854775808", "m:v:19",
            "LIVE:mint:3:5", "1:PAPER:mint:BUY:CORE:42:12", "cg:a:not-a-version")) {
            assertNull(bad, DeskObservation9645.externalKey(bad))
        }
        val typed = DeskObservation9645("mint", 1, "PAPER", false, 0)
        assertEquals("VERSION", typed.copy(version = 0).invalid())
        assertEquals("MODE", typed.copy(mode = "UNKNOWN").invalid())
        assertEquals("ASSET", typed.copy(asset = " ").invalid())
    }

    @Test fun actualSourceRoutesThePinnedObservationBeforeTheActiveBook() {
        val s = File(engine,"ToolkitSignalSheet.kt").readText()
        assertTrue(s.contains("DeskObservation9645(ts.mint, candidateVersion7622, book9645, cryptoDesk7803, generation9645)"))
        assertTrue(s.contains("observation == null && mint.isNotBlank()"))
        val after = s.substringAfter("private fun recordDeskStageResolved7868")
        val split = after.indexOf("if (observation.crypto) {")
        assertTrue(split >= 0 && split < after.indexOf("OwnershipChain8364.onDeskStage8364"))
        assertTrue(after.contains("observation != null -> observation.version"))
        assertTrue(after.contains("observation != null -> observation.mode"))
        assertTrue(File(engine,"OwnershipChain8364.kt").readText().contains("DeskObservation9645.externalKey(eventId)"))
    }

    @Test fun nativeWindowRejectsAnyLaterMarkAndDifferentLiquidityOrVenue() {
        val r = NativeRead9645("mint", 2000L, "LIVE", 5L, 0.003, 1900L, 1.0, 3000.0, true, false, 1800L)
        assertTrue(r.matches("mint",2000L))
        assertFalse(r.matches("mint",2001L))
        assertFalse(r.matches("other",2000L))
        assertTrue(r.sameWindow(.003,1900L,1.0,true,false))
        assertFalse(r.sameWindow(.003,1900L,22910.0,true,false))
        assertFalse(r.sameWindow(.003,1900L,1.0,false,true))
        assertFalse(r.sameWindow(.004,1900L,1.0,true,false))
        assertFalse(r.sameWindow(.003,2001L,1.0,true,false))
        assertEquals(200L,r.reserveAgeMs())
        assertNull(r.copy(reserveAt = 2001L).reserveAgeMs())
        assertEquals("", NativeRead9645.firedAt("IGNITION",1999,2000))
        assertEquals("", NativeRead9645.firedAt(null,2000,2000))
        assertEquals("IGNITION", NativeRead9645.firedAt("IGNITION",2000,2000))
        val trace = File(engine,"truth/AdmissionRunnerTrace8144.kt").readText()
        assertTrue(trace.contains("frozen?.sameWindow("))
        assertFalse(trace.contains("e.setup = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup"))
        assertTrue(File(engine,"SpecialistBrainBridge7542.kt").readText().contains("s.marketInputs8522?.nativeRead9645, s.originalOpinions8522"))
        assertTrue(File(engine,"SpecialistMarketInputs8522.kt").readText().contains("AdmissionRunnerTrace8144.capture9645("))
        assertTrue(File(engine,"truth/AdmissionHandoff8144.kt").readText().contains("noteNative8144(mint, atMs, reads, frozen, original)"))
    }

    @Test fun ensembleExplainsNoVoteStrongSpecialistAndGapAtExistingBars() {
        assertEquals("NO_VOTERS", NativeRead9645.ensembleReason(0,0.0,0.0))
        assertEquals("ONE_VOTER", NativeRead9645.ensembleReason(1,90.0,0.0))
        assertEquals("SPECIALIST_PRIORITY", NativeRead9645.ensembleReason(2,75.0,65.0))
        assertEquals("RANK_GAP", NativeRead9645.ensembleReason(2,65.0,54.99))
        assertEquals("ENSEMBLE_ELIGIBLE", NativeRead9645.ensembleReason(2,65.0,55.0))
        assertEquals("ENSEMBLE_ELIGIBLE", NativeRead9645.ensembleReason(2,64.99,4.0))
    }

    @Test fun entryMoveUsesCurrentPriceForBothLegsAndNeverRaisesTheGateInput() {
        val p = StrategyMove8153
        val raw = StrategyMove8153.Move8153(5.0,"MANDATE",false,25.0)
        val net = p.executableRemainder9645(raw,20.0 to 0.0)
        assertEquals(100.0*(1.25/1.2-1),net.expectedGrossPct,1e-12)
        assertEquals(25.0,net.uncutGrossPct,0.0)
        assertEquals(4.8,p.executableRemainder9645(raw,20.0 to 4.8).expectedGrossPct,0.0)
        assertSame(raw,p.executableRemainder9645(raw,null))
        for (basis in listOf("H1","STRATEGY","UNKNOWN","FALLING_HOUR_UNPROVEN")) {
            val original = raw.copy(basis = basis)
            assertSame(original,p.executableRemainder9645(original,20.0 to 0.0))
        }
        val exempt = StrategyMove8153.Move8153(25.0,"MANDATE",false)
        assertSame(exempt,p.executableRemainder9645(exempt,20.0 to 0.0))
        for (run in 0..250) for (room in 0..50) {
            val pos = run.toDouble() to room.toDouble()
            val old = p.remaining8529(50.0,pos.first,pos.second)!!
            val actual = p.executableRemainder9645(StrategyMove8153.Move8153(old,"RANGE",false,50.0),pos).expectedGrossPct
            assertTrue(actual in 0.0..old)
            assertEquals(minOf(50.0,maxOf(pos.second,100.0*(150.0/(100.0+run)-1.0))),actual,1e-10)
        }
        val path = File(engine,"truth/NetEdge8030.kt").readText().substringAfter("fun executableMove8153(")
        assertTrue(path.indexOf("val read = StrategyMove8153.executableRemainder9645(points8529, spentPos9727)") in 0 until path.indexOf("val m = spentCutGraded9526("))
        val adm = File(engine,"truth/CandidateAdmission8136.kt").readText()
        assertEquals(1,adm.split("entryClears8030(decisionGross, c.costPct, c.costMargin8391)").size - 1)
    }

    @Test fun unrelatedCallbacksCannotAgeOutAnotherMintAndExpiredSlotsReturn() {
        Proposals.clear()
        try {
            repeat(10) { Proposals.recordProposal("A","D",5,1000L) }
            Proposals.recordProposal("B","D",5,500000L)
            assertTrue(Proposals.shouldBlockDGradeLooper("A","D",5,1001L))
            assertEquals(0,Proposals.proposalCount8535("B",1001L))
            repeat(4096) { Proposals.recordProposal("coin$it","C",21,2000L) }
            Proposals.recordProposal("next","D",1,900000L)
            assertEquals(1,Proposals.proposalCount8535("next",900000L))
        } finally { Proposals.clear() }
    }

    @Test fun concurrentLifecycleWritersDoNotLoseCounts() {
        val mint = "proposal-test-9645"
        TradeLifecycle.clearProposalTracking(mint)
        try {
            val start=CountDownLatch(1)
            val jobs=List(12) { Thread { start.await(); repeat(100) {
                TradeLifecycle.recordProposal(mint)
                TradeLifecycle.recordApproval(mint)
            } }.apply { start() } }
            start.countDown()
            jobs.forEach { it.join(10000); assertFalse(it.isAlive) }
            val trackers=TradeLifecycle::class.java.getDeclaredField("proposalTrackers").apply { isAccessible=true }
            val row=(trackers.get(TradeLifecycle) as Map<*,*>)[mint]!!
            for (field in listOf("proposalCount","approvalCount"))
                assertEquals(1200, row.javaClass.getDeclaredField(field).apply { isAccessible=true }.getInt(row))
        } finally { TradeLifecycle.clearProposalTracking(mint) }
    }
}
