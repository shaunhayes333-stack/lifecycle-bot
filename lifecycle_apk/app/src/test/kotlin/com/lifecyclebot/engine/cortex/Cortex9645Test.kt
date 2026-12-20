package com.lifecyclebot.engine.cortex

import com.lifecyclebot.engine.SpecialistBrainBridge7542
import com.lifecyclebot.v3.scoring.CandidateComponentBook8521
import java.io.File
import java.util.BitSet
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test

class Cortex9645Test {
    private val grant = CortexSampleBudget8871.Claim.GRANTED
    private val wait = CortexSampleBudget8871.Claim.WAIT
    private val time = AtomicLong(0L)
    private val graph = CortexSampleBudget8871(6_000L, time::get)
    private val prewarm = CortexSampleBudget8871(20_000L, time::get)
    private val queue = CortexPrewarm9645(prewarm, graph, true, time::get)

    private fun ready(key: String) = queue.begin(key)!!.apply {
        assertEquals(grant, reservePrewarm8649())
        assertEquals(grant, reserveSample8644())
    }

    @Test fun reservationsAreReturnedOnGraphDenialButTheRealCaptureIsStillCharged() {
        assertEquals(grant, graph.claim())
        val attempt = queue.begin("m|l")!!
        assertEquals(grant, attempt.reservePrewarm8649())
        assertEquals(wait, attempt.reserveSample8644())
        attempt.cancel()
        assertEquals(wait, graph.claim())
        time.set(6_000_000_000L)
        ready("m|l").task {}.run()
        assertEquals(wait, prewarm.claim())
        assertEquals(wait, graph.claim())
    }

    @Test fun displacedTaskNeverReadsOrErasesAnotherClaimAndFailureStillSpendsQuota() {
        val first = ready("key").task { error("dropped work ran") }
        first.cancel()
        val next = ready("key").task { throw IllegalStateException() }
        first.run()
        first.cancel()
        assertNull(queue.begin("key"))
        assertThrows(IllegalStateException::class.java) { next.run() }
        next.cancel()
        assertEquals(wait, graph.claim())
        assertEquals(wait, prewarm.claim())
        assertNotNull(queue.begin("key"))
    }

    @Test fun duplicateAndOldWorkerCannotSpendOrReleaseYoungerBudget() {
        val old = ready("key").task { error("stale job ran") }
        time.set(20_000_000_000L)
        assertNull(queue.begin("key"))
        val newer = ready("other")
        old.cancel()
        assertEquals(wait, graph.claim())
        assertEquals(wait, prewarm.claim())
        newer.task {}.run()
        time.set(40_000_000_000L)
        val stale = ready("key").task { error("superseded worker ran") }
        time.set(71_000_000_000L)
        val active = ready("key")
        stale.run()
        assertNull(queue.begin("key"))
        active.task {}.run()
        assertEquals(wait, graph.claim())
    }

    @Test fun aLaterSupplementCannotLeakIntoTheEarlierDecision() {
        val input = Any()
        val memo = CortexVoterMemo8522(booleanArrayOf(true), clock = { 2_500L })
        fun read(at: Long, x: Double) =
            memo.read("mint", input, 900L, at, booleanArrayOf(true), intArrayOf(0)) { x }[0]
        assertTrue(read(1_000L, Double.NaN).isNaN())
        assertEquals(10.0, read(2_000L, 10.0), 0.0)
        assertEquals(5.0, read(1_500L, 5.0), 0.0)
        assertEquals(1.0, read(1_000L, 1.0), 0.0)
    }

    @Test fun tieOrderIsInertAndNeitherPermutationAloneCanGrantAnInversion() {
        val data = List(100) { i ->
            val low = i < 50
            val normal = if (low) 1.0 else -1.0
            val net = if (i % 50 < 12) -2 * normal else normal
            CortexGradeBook8144.RankRow8324(if (low) -4.0 else 4.0, Double.NaN, net,
                (if (low) CortexScoreboard7885.Bucket.REFUSE else CortexScoreboard7885.Bucket.STRONG).ordinal, false)
        }
        for (rows in listOf(data, data.reversed(), data.shuffled(kotlin.random.Random(7)))) {
            val rank = CortexRank8325.rankLane8325("QUALITY", rows, false, null)!!
            assertEquals("INVERTED", rank.verdict)
            assertTrue(rank.refuseNetLowerPct8527 > 0)
            assertFalse(rank.inversionStable)
            assertEquals("AMBIGUOUS_TIES", CortexOpportunityPolarity8522.inversionFailure(
                rank, "QUALITY", CortexOpportunityPolarity8522.Decision.TAKE_CANDIDATE))
        }
    }

    @Test fun forecastUsesCurrentEpochEdgeEvenOnRunnerLanes() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/cortex")
        assertTrue(File(src, "CortexGradeBook8144.kt").readText().contains("if (it.scoreVersion8372 >= 1) Double.NaN else it.tailEv8324"))
        assertTrue(File(src, "Cortex7885.kt").readText().contains("rankRowsByLane8325(scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)"))
        assertTrue(CortexForwardEpoch8521.SCORE_VERSION >= 1)
        val action = CortexOpportunityPolarity8522.Decision.TAKE_CANDIDATE
        fun why(n: Int, order: String, refuses: Int, lower: Double) = CortexOpportunityPolarity8522.inversionFailure(
            CortexRank8325.LaneRank8325("CORE", "", "", "INVERTED", n, order, refuses, lower), "CORE", action)
        assertEquals("RANK_SAMPLE", why(59, "edge", 20, 1.0))
        assertEquals("NON_EDGE_ORDER", why(60, "tailEv", 20, 1.0))
        assertEquals("BUCKET_SAMPLE", why(60, "edge", 19, 1.0))
        assertEquals("BUCKET_BOUND", why(60, "edge", 20, 0.0))
        assertNull(why(60, "edge", 20, 0.1))
    }

    @Test fun onlyTheEarnedCapturedOpinionCountsAsItsOwnEvidence() {
        val op = SpecialistBrainBridge7542.Opinion("CORE", true, 0, 21, 0.0, "", "", "", "")
        fun candidate(id: String, opinion: SpecialistBrainBridge7542.Opinion?, learned: Boolean, raw: Double = 0.0, v3At: Long = 0L, available: Long = v3At): Boolean {
            val source = CortexOpportunityPolarity8522.Source("mint", "CORE", "LIVE", 1L, 1L, 500L, 1.0,
                500L, 1.0, 500L, 1.0, 500L, 1.0, 1, 500L, 1.0, 30, 75, opinion?.let { mapOf("CORE" to it) }, v3At, available)
            val pred = CortexLedger7885.PredictionSnapshot8076(doubleArrayOf(1.0), doubleArrayOf(0.5), 0.0, 0.5,
                BitSet(1).apply { set(0, learned) })
            return CortexOpportunityPolarity8522.candidateEvidence8522(Cortex7885.Assessment("CORE", true, doubleArrayOf(raw),
                listOf(id), listOf(doubleArrayOf()), "", CortexLedger7885.Fused(1.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, emptyList()),
                1.0, CortexScoreboard7885.Bucket.NEUTRAL, 0, false, 500L, pred, opportunitySource8522 = source))
        }
        for (id in listOf("SPEC_OWN_SCORE", "LB_CORE_S")) {
            assertFalse(candidate(id, null, true))
            assertFalse(candidate(id, op.copy(eligible = false), true))
            assertFalse(candidate(id, op.copy(gradeable = false), true))
            assertFalse(candidate(id, op, false))
            assertFalse(candidate(id, op, true, 5.0))
            assertTrue(candidate(id, op, true))
        }
        assertFalse(candidate("SPEC_MEAN_SCORE", op, true))
        assertFalse(candidate("SPEC_BREADTH", op, true))
        assertFalse(candidate("V3M_ABC", op, false))
        assertFalse(candidate("V3M_ABC", op, true))
        assertFalse(candidate("V3_SCORE", op, true, 30.0))
        assertFalse(candidate("V3_SCORE", op, true, 30.0, 400L, 501L))
        assertFalse(candidate("V3_SCORE", op, true, 29.0, 400L))
        assertTrue(candidate("V3_SCORE", op, true, 30.0, 400L))
        assertTrue(candidate("V3_CONFIDENCE", op, true, 75.0, 400L))
    }

    @Test fun queuedVotersRejectComponentsWrittenAfterInputEvenIfFreshAtWorkerTime() {
        val book = CandidateComponentBook8521()
        book.record("live:m", mapOf("earlier" to 1), 1_000, false)
        book.record("live:m", mapOf("later" to 2), 1_100, true)
        assertEquals(mapOf("earlier" to 1), book.read("live:m", 1_050))
        val voters = File("src/main/kotlin/com/lifecyclebot/engine/cortex/CortexVoters7885.kt").readText()
        assertTrue(voters.contains("peekEntryScores7895(ts.mint, inputAtMs)"))
        assertTrue(voters.contains("cacheFresh8187(c.atMs, wall) && cacheFresh8187(c.atMs, nowMs)"))
        assertTrue(voters.contains("launchRead.within(ts.mint, nowMs)"))
    }

    @Test fun singleElectionReadsShareDetachedImmutableOpinions() {
        val tools = linkedSetOf("x")
        val original = (1..12).associate { n -> "lane$n" to
            SpecialistBrainBridge7542.Opinion("lane$n", true, n, n, 0.0, "", "", "", "", tools = tools)
        }.toMutableMap()
        val snapshot = FrozenOpinions9645.freeze(original)
        assertEquals(original, snapshot)
        repeat(24) { assertSame(snapshot, FrozenOpinions9645.freeze(snapshot)) }
        tools.add("later")
        original.clear()
        assertEquals(12, snapshot.size)
        assertEquals(setOf("x"), snapshot.getValue("lane1").tools)
        assertThrows(UnsupportedOperationException::class.java) {
            (snapshot.getValue("lane1").tools as MutableSet<String>).add("later")
        }
        assertNotSame(snapshot, FrozenOpinions9645.freeze(original))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
            .contains("committee ?: com.lifecyclebot.engine.cortex.FrozenOpinions9645.freeze(original)"))
    }

    @Test fun receiptRingIsStillBoundedAndOrderedWithDistinctAbstentions() {
        val expected = (0..7).map {
            val projection = CortexOpportunityPolarity8522.Projection(
                CortexOpportunityPolarity8522.Decision.ABSTAIN, null, Double.NaN,
                if (it % 2 == 0) "GRAPH_QUOTA" else "LIVE_STACK_UNPROVEN",
                "coin${it}abc", "QUALITY", "LIVE", 0L, 0L, 0L, pUp8535 = 0.3)
            assertSame(projection, CortexOpportunityPolarity8522.note8522(projection))
            "QUALITY:coin${it}a ${projection.receipt8535}"
        }
        assertEquals(expected.takeLast(6), CortexOpportunityPolarity8522.recentReceipts8535())
    }

    @Test fun delayedWideVotesCannotUseNewerEducationComponents() {
        val book = CandidateComponentBook8521()
        val key = "live:mint"
        book.record(key, mapOf("negative" to -10), 1_000L, false)
        book.record(key, mapOf("positive" to 90), 1_100L, true)
        val decision = 1_050L
        val worker = 1_300L
        assertEquals(0, book.read(key, decision)!!.count { it.value > 5 })
        assertEquals(1, book.read(key, worker)!!.count { it.value > 5 })
        book.record(key, mapOf("negative" to 80), 1_200L, true)
        assertNull("a later replacement cannot substitute for a missing decision value", book.read(key, decision))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/cortex")
        val wide = File(src, "CortexVotersWide8004.kt").readText()
        assertTrue(wide.contains("peekEntryScores7895(ts.mint, now)"))
        assertTrue(wide.contains("val c = committee(ts, now) ?: return null"))
        val votes = wide.substringAfter("// ── Harvard / education stack").substringBefore("// ── behaviour stack")
        assertEquals(4, votes.split("committee(ts, now)").size - 1)
        assertEquals(4, votes.split("weighted(ts, now)").size - 1)
        val cortex = File(src, "Cortex7885.kt").readText()
        assertTrue(cortex.contains("readStaticAtInput(inputAtMs8522)"))
        assertTrue(cortex.contains("assess(ts, labelLane, inputAtMs8522 = decisionAtMs"))
        assertTrue(cortex.contains("val readCompletedMs8522 = maxOf(nowMs, System.currentTimeMillis())"))
    }
}
