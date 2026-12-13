package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9274 — owner, 5 Dec 13:22: "its not meant to grade every thing like pumpfun tho .... solana is an entire ecosystem".
 * Each lane's refusals are graded on that lane's own design (its trader class's TP / SL / trail / hold) on the coin's own
 * path — launch prints or the on-chain follow — against that lane's own admitted coins, and open only on money.
 */
class Aate9274LaneOwnDesignTest {
    private val t0 = 1_764_900_000_000L
    private val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"
    private fun seed(k: String) = PerCoinTruth9256.SEEDS_9274.getValue(k).let { EdgeTruth9248.Side9248(it.first, it.second, it.third) }
    private fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s ->
        repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }

    @Test fun eachLaneIsWalkedOnItsOwnDesign() {
        // EXPRESS: TP 30 / SL 8 / 20 min, entry the first print 5 s+ after the decision
        val tp = PerCoinTruth9256.laneNet9274("EXPRESS", listOf(t0 + 6_000L to 1.0, t0 + 60_000L to 1.35), t0, true)
        assertEquals(27.0, tp!!, 1e-9)
        val sl = PerCoinTruth9256.laneNet9274("EXPRESS", listOf(t0 + 6_000L to 1.0, t0 + 60_000L to 0.90), t0, true)
        assertEquals(-13.0, sl!!, 1e-6)
        // A short tape does not prove an unchanged price or a witnessed hold completion.
        val quiet = PerCoinTruth9256.laneNet9274("EXPRESS", listOf(t0 + 6_000L to 1.0, t0 + 120_000L to 1.05), t0, true)
        assertNull("no synthetic future print can complete the lane hold", quiet)
        val witnessedHold = listOf(t0 + 6_000L to 1.0, t0 + 120_000L to 1.05, t0 + 6_000L + 20 * 60_000L to 1.05)
        assertEquals(2.0, PerCoinTruth9256.laneNet9274("EXPRESS", witnessedHold, t0, true)!!, 1e-6)
        // the same coin on the pump.fun unit would have run 30 min with a 15 % stop: the lane's own 8 % stop decides here
        assertNull("no design, no grade", PerCoinTruth9256.laneNet9274("NO_SUCH_LANE", listOf(t0 + 6_000L to 1.0), t0, true))
    }

    @Test fun establishedLanesGradeOnTheChainFollowOverTheirOwnHold() {
        // BLUECHIP: TP 25 / SL 8 / 8 h on the on-chain follow, one point every 10 min
        val pts = (0..50).map { i -> t0 + i * 600_000L to 1.0 + 0.002 * i }
        val g = PerCoinTruth9256.laneNet9274("BLUECHIP", pts, t0, false)
        assertNotNull(g)
        assertEquals((1.0 + 0.002 * 48) * 100.0 - 100.0 - 3.0, g!!, 1e-6)
        // MANIPULATED holds 4 min: a follow with a 200 s hole cannot carry it
        assertNull(PerCoinTruth9256.laneNet9274("MANIPULATED", listOf(t0 to 1.0, t0 + 200_000L to 1.1, t0 + 300_000L to 1.1), t0, false))
    }

    @Test fun theWrapperPreservesCompletedPrefixesAndRejectsAmbiguityBeforeTheExit() {
        val entry = t0 + 6_000L to 1.0
        val target = t0 + 60_000L to 1.35
        val stop = t0 + 60_000L to 0.90
        val irrelevantSuffix = listOf(t0 + 120_000L to Double.NaN, t0 + 180_000L to 0.5)
        assertEquals(27.0, PerCoinTruth9256.laneNet9274("EXPRESS", listOf(entry, target) + irrelevantSuffix, t0, true)!!, 1e-9)
        assertEquals(-13.0, PerCoinTruth9256.laneNet9274("EXPRESS", listOf(entry, stop) + irrelevantSuffix, t0, true)!!, 1e-9)
        assertNull("an invalid observation before the exit is unresolved", PerCoinTruth9256.laneNet9274("EXPRESS",
            listOf(entry, t0 + 30_000L to Double.NaN, target), t0, true))
        assertNull("out-of-order data can hide an earlier stop", PerCoinTruth9256.laneNet9274("EXPRESS",
            listOf(entry, target, t0 + 30_000L to 0.5), t0, true))
        assertNull("conflicting same-clock exits have no observed first touch", PerCoinTruth9256.laneNet9274("EXPRESS",
            listOf(entry, target, stop), t0, true))
        assertEquals("identical duplicate prints do not create ambiguity", 27.0, PerCoinTruth9256.laneNet9274("EXPRESS",
            listOf(entry, target, target), t0, true)!!, 1e-9)
    }

    @Test fun aLaneRefusalOpensOnlyOnMoneyAgainstItsOwnLane() {
        for (k in PerCoinTruth9256.SEEDS_9274.keys.filter { !it.contains(":ADMITTED@") }) {
            val lane = k.substringAfterLast('@')
            assertFalse("$k: refused coins lost on the lane's own design",
                PerCoinTruth9256.laneAsidePure9274(seed(k), PerCoinTruth9256.SEEDS_9274[PerCoinTruth9256.laneAdmittedKey9274(lane)]
                    ?.let { EdgeTruth9248.Side9248(it.first, it.second, it.third) }))
        }
        assertEquals(-12.17, seed("L9274:ADMITTED@EXPRESS").mean(), 0.01)
        assertEquals(0.70, seed("L9274:NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT").mean(), 0.01)
        assertTrue("made money by one SE, beat the lane", PerCoinTruth9256.laneAsidePure9274(side(60, 5.0, 5.0), side(100, -12.0, 5.0)))
        assertTrue("lane has no admitted record yet", PerCoinTruth9256.laneAsidePure9274(side(60, 5.0, 5.0), null))
        assertFalse("inside one SE of zero", PerCoinTruth9256.laneAsidePure9274(side(81, 0.7, 66.0), null))
        assertFalse("under n50", PerCoinTruth9256.laneAsidePure9274(side(40, 20.0, 5.0), null))
        assertFalse("made money but the lane's admitted coins made more", PerCoinTruth9256.laneAsidePure9274(side(60, 5.0, 1.0), side(100, 9.0, 1.0)))
        assertEquals("L9274:ADMITTED@QUALITY", PerCoinTruth9256.laneAdmittedKey9274("quality"))
    }

    @Test fun aLaneEntryIsGradedWhenItsOwnHoldHasPassed() {
        PerCoinTruth9256.resetForTest9256()
        val k = "L9274:NATIVE_WEAK_BUYS@EXPRESS"
        PerCoinTruth9256.noteLaneForTest9274(mint, k, "EXPRESS", t0)
        PerCoinTruth9256.gradeDue9256(t0 + 10 * 60_000L, { _, _, _ -> 5.0 }) { _, _, _ -> null }
        assertEquals("EXPRESS holds 20 min: not yet", 0L, PerCoinTruth9256.sideForTest9256(k).n)
        PerCoinTruth9256.gradeDue9256(t0 + 23 * 60_000L, { _, _, _ -> 5.0 }) { _, _, _ -> null }
        assertEquals(1L, PerCoinTruth9256.sideForTest9256(k).n)
        assertEquals(5.0, PerCoinTruth9256.sideForTest9256(k).mean(), 1e-9)
        PerCoinTruth9256.resetForTest9256()
    }

    @Test fun wired() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt").readText()
        assertTrue(t.contains("return laneAside9274(key, mint, nowMs, setup, mode)"))
        assertTrue(t.contains("recordProof9310.allowsNativeFloor(context, nowMs, recordWritten9310)"))
        assertTrue(t.contains("SEEDS_9274.forEach { (k, v) ->"))
        assertTrue(t.contains("if (nowMs < p.dueMs) { keep.add(p); continue }"))
        val admission = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        val enrollmentAt = admission.indexOf("if (it.admitted) PerCoinTruth9256.noteLaneAdmitted9274(")
        assertTrue("the admitted lane enrollment remains present", enrollmentAt >= 0)
        val guardAt = admission.lastIndexOf("if (!FdgGate8365.shadowOnly8393()) {", enrollmentAt)
        val decisionAt = admission.indexOf("noteDecision8144(", enrollmentAt)
        assertTrue("enrollment remains in the non-shadow admission block", guardAt >= 0 && guardAt < enrollmentAt && decisionAt > enrollmentAt)
        val guardEnd = admission.indexOf("\n            }", guardAt)
        assertTrue("the non-shadow guard still encloses enrollment and its decision", guardEnd > decisionAt)
        val enrollment = admission.substring(guardAt, decisionAt).replace(Regex("\\s+"), " ")
        val expected = """
            if (it.admitted) PerCoinTruth9256.noteLaneAdmitted9274(ts.mint, candidate.lane, nowMs,
                it.chosenSetup ?: candidate.nativeSetup8213 ?: "UNKNOWN", mode,
                com.lifecyclebot.engine.SpecialistBrainBridge7542.liquidityContext9467(ts, candidate.lane, nowMs,
                    it.chosenSetup ?: candidate.nativeSetup8213 ?: "UNKNOWN"))
        """.trimIndent().replace(Regex("\\s+"), " ")
        assertTrue("the original mint, lane, time, setup and mode carry the same current liquidity context", enrollment.contains(expected))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 380. Each lane is graded on its own design (9274)"))
    }
}
