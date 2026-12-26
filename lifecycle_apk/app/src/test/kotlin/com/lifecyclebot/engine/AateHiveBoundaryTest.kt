package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HiveCursor
import com.lifecyclebot.v3.scoring.HiveEvidence
import com.lifecyclebot.v3.scoring.HiveEvidence.Report
import com.lifecyclebot.v4.meta.HiveBinding
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class AateHiveBoundaryTest {
    @Test fun paperObservationsCannotClaimLiveOrBorrowTime() {
        for (origin in listOf("PAPER", "LIVE", "EXPRESS", "", "UNKNOWN")) {
            for (mask in 0..7) {
                assertEquals(origin == "PAPER" && mask == 5, HiveEvidence.paperObservation(
                    origin, mask and 1 != 0, mask and 2 != 0, mask and 4 != 0, 91, 10, 20, 10))
            }
        }
        assertFalse(HiveEvidence.paperObservation("PAPER", true, false, true, 0, 10, 20, 10))
        assertFalse(HiveEvidence.paperObservation("PAPER", true, false, true, 91, 10, 20, 9))
        assertFalse(HiveEvidence.paperObservation("PAPER", true, false, true, 91, 10, 20, 20))
        val moon = File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        val grade = moon.substringAfter("fun scoreToken(").substringBefore("fun shouldPromoteToMoonshot(")
        assertFalse(grade.contains("collectiveBonus"))
        assertFalse(grade.contains("collectiveWinners"))
        assertTrue(grade.contains("isCollectiveBoost = false"))
    }

    @Test fun eachAuthorHasOneAnswerForThisMintAtThisInstant() {
        val a = Report("mintA", "peer", 11, 18, "HOT_TOKEN")
        val rows = listOf(a, a, a.copy(at=10), a.copy(mint="mintB", label="AVOID"),
            a.copy(author="self"), a.copy(author=""), a.copy(author="late", at=13),
            a.copy(author="expired", until=12), a.copy(author="peer2", label="MEGA_WINNER"))
        val seen = HiveEvidence.distinct(rows, 12, "self")
        assertEquals(listOf(1,1), seen.getValue("mintA").map { it.direction })
        assertEquals(-1, seen.getValue("mintB").single().direction)
        assertTrue(HiveEvidence.distinct(rows, 18, "self").isEmpty())
        val conflict = listOf(a, a.copy(label="AVOID"), a)
        for (order in listOf(conflict, conflict.reversed(), conflict.drop(1))) {
            assertEquals(0, HiveEvidence.distinct(order, 12, "self").getValue("mintA").single().direction)
        }
    }

    @Test fun timestampAloneDoesNotOwnTheBoundary() {
        assertEquals(HiveCursor(123, ""), HiveCursor.restore("123"))
        val c = HiveCursor.after(mapOf("k" to "PB|test|two", "updated_ms" to 123L))
        assertEquals(c, HiveCursor.restore(c.encode()))
        assertTrue(runCatching { HiveCursor.after(mapOf("updated_ms" to 123L)) }.isFailure)
        assertTrue(runCatching { HiveCursor.after(mapOf("k" to "x")) }.isFailure)
    }

    @Test fun concurrentStartupAndNewSessionCannotLoseOrDuplicateBinding() {
        val binding = HiveBinding<Any>()
        val client = Any()
        val start = CountDownLatch(1)
        val claims = AtomicInteger()
        val threads = List(16) { i -> thread {
            start.await()
            val result = if (i % 2 == 0) binding.ready() else binding.connected(client)
            if (result != null) claims.incrementAndGet()
        } }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(1, claims.get())
        assertSame(client, binding.active())
        binding.detach()
        assertNull(binding.active())
        val replacement = Any()
        assertNull(binding.connected(replacement))
        assertSame(replacement, binding.ready())
        assertNull(binding.connected(replacement))
        binding.detach()
        assertNull(binding.ready())
        assertSame(client, binding.connected(client))
    }

    @Test fun noPooledHiveOrReflectedEntryVoteInDecision() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val scorer = root.resolve("v3/scoring/UnifiedScorer.kt").readText()
        for (bad in listOf("CollectiveIntelligenceAI.score(", "networkBoostForMint(", "v3Confidence = 70", "getCommunityPatternMultiplier("))
            assertFalse(bad, scorer.contains(bad))
        val peers = root.resolve("v3/scoring/CollectiveIntelligenceAI.kt").readText()
        val db = root.resolve("collective/CollectiveLearning.kt").readText()
        assertTrue(peers.contains("fun networkBoostForMint(mint: String): Int = 0"))
        assertTrue(db.contains("fun getNetworkBoostForMint(mint: String): Int = 0"))
        assertTrue(peers.indexOf("for (signal in networkSignalsCache.values)") in 0 until peers.indexOf("MoonshotTraderAI.recordCollectiveWinner("))
        assertEquals(3, scorer.split("CollectiveIntelligenceAI.observeCandidate(").size - 1)
        assertEquals(2, scorer.split("CrossTalkFusionEngine.getSnapshot()").size - 1)
        assertFalse(root.resolve("learning/LayerVoteSampler.kt").readText().contains("::voteCollective"))
        assertTrue(HiveEvidence.researchOnly("COLLECTIVE", "COLLECTIVE_MINT_PNL"))
        assertTrue(HiveEvidence.researchOnly("MEMORY", "TOKEN_WIN_PATTERN_WR"))
        for (id in listOf("FRL_CELL_MEAN", "FRL_CELL_WINRATE", "FRL_CELL_RUNNER_RATE", "FRL_CELL_PROOF_TIER",
            "EXPERT_CELL_LIFT", "LANE_TRUST", "SCORE_EXPECTANCY", "LOSING_PATTERN_MEAN",
            "LOSING_PATTERN_LOSS_RATE", "PATTERN_GOLDEN_GOOSE", "HARVARD_APPROVAL_NUDGE",
            "HARVARD_ACCURACY_COMMITTEE", "HARVARD_SHARPE_COMMITTEE", "HARVARD_BULL_EXPECTANCY",
            "HARVARD_LANE_EXPECTANCY", "TRUSTNET_COMMITTEE", "BOOTSTRAP_COMMITTEE"))
            assertTrue(id, HiveEvidence.researchOnly("other", id))
        assertFalse(HiveEvidence.researchOnly("COLLECTIVE", "COLLECTIVE_BLACKLIST"))
        assertFalse(HiveEvidence.researchOnly("TOKENOMICS", "MCAP_TO_LIQ"))
    }
}
