package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.LaneGrade9077
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Equal source timestamps contain no execution order. Compare every claim the grouped replay makes against every
 * sequential ordering of two/three observed prices. The reference policies below do not call either production
 * replay. They cover the unchanged modeled stops, trails, fixed targets and first dead-check rule, not wallet fills.
 * All generated prices are valid, well within the existing unit guard, and strictly before the design's deadline.
 */
class Aate9309PathOrderInvariantTest {
    private data class Exit(val net: Double, val kind: String)
    private data class Group(val values: List<Double>, val orders: Set<List<Double>>)

    private val at = 1_800_000_000_000L
    private val entry = at + 5_000L
    private val laterPrices = listOf<Double?>(null, 0.8, 1.05, 1.8)
    private val groups: List<Group> = run {
        val prices = listOf(0.65, 0.85, 0.92, 1.0, 1.1, 1.2, 1.3, 1.6)
        val pairs = prices.flatMap { a -> prices.map { b -> listOf(a, b) } }
        val triples = prices.flatMap { a -> prices.flatMap { b -> prices.map { c -> listOf(a, b, c) } } }
        (pairs + triples).map { Group(it, permutations(it)) }
    }

    private fun permutations(values: List<Double>): Set<List<Double>> = if (values.size <= 1) setOf(values) else
        values.indices.flatMap { selected ->
            permutations(values.filterIndexed { index, _ -> index != selected }).map { listOf(values[selected]) + it }
        }.toSet()

    /** Existing generic modeled unit: -15% stop, 15% trail from +25%, 3% cost. */
    private fun sequentialEdge(prices: List<Double>): Exit? {
        var peak = 1.0
        for (price in prices) {
            val stop = if (peak >= 1.25) max(0.85, peak * 0.85) else 0.85
            if (price <= stop) return Exit((price - 1.0) * 100.0 - 3.0, "STOP_OR_TRAIL")
            peak = max(peak, price)
        }
        return null
    }

    /** Independent ordered-event reference for a lane's existing declared design; no completion is invented. */
    private fun sequentialLane(design: LaneGrade9077.Design9077, points: List<Pair<Long, Double>>): Exit? {
        var peakPct = 0.0
        var checkedDead = false
        for ((clock, price) in points) {
            val gain = (price - 1.0) * 100.0
            if (gain <= -design.sl) return Exit(gain - 3.0, "SL")
            peakPct = max(peakPct, gain)
            val trail = design.trail
            val arm = design.trailArm
            if (trail != null && arm != null && peakPct >= arm) {
                val trailLine = ((1.0 + peakPct / 100.0) * (1.0 - trail / 100.0) - 1.0) * 100.0
                if (gain <= trailLine) return Exit(gain - 3.0, "TRAIL")
            }
            val target = design.tp
            if (target != null && gain >= target) return Exit(target - 3.0, "TP")
            val deadMinutes = design.deadMin
            val deadGain = design.deadPct
            if (!checkedDead && deadMinutes != null && deadGain != null &&
                (clock - entry) / 1000L >= (deadMinutes * 60.0).toLong()) {
                checkedDead = true
                if (gain < deadGain) return Exit(gain - 3.0, "DEAD")
            }
        }
        return null
    }

    @Test fun everyClaimedEdgeCompletionOrContinuationSurvivesAllObservedOrders() {
        var examined = 0
        var completed = 0
        var continued = 0
        for (previousPeak in listOf(1.0, 1.2, 1.6)) for (group in groups) for (later in laterPrices) {
            val groupAt = entry + 10_000L
            val prefix = listOf(entry to 1.0, entry + 1_000L to previousPeak)
            val suffix = later?.let { listOf(entry + 20_000L to it) } ?: emptyList()
            val result = requireNotNull(EdgeTruth9248.replay9308(prefix + group.values.map { groupAt to it } + suffix, at))
            val ordered = group.orders.map { order -> sequentialEdge(listOf(previousPeak) + order + listOfNotNull(later)) }
            val description = "peak=$previousPeak group=${group.values} later=$later actual=$result ordered=$ordered"
            result.completedNet?.let { net ->
                assertTrue(description, ordered.all { it != null && abs(net - it.net) < 1e-9 && it.kind == result.status })
                completed++
            }
            if (result.status == "OPEN") {
                assertTrue(description, ordered.all { it == null })
                continued++
            }
            examined++
        }
        assertEquals(6_912, examined)
        assertTrue("the replay still recognizes invariant observed exits", completed > 0)
        assertTrue("the replay still recognizes invariant open paths", continued > 0)
    }

    @Test fun everyClaimedLaneExitKeepsItsPriceAndKindUnderEveryObservedOrder() {
        var examined = 0
        var completed = 0
        for (lane in listOf("MOONSHOT", "EXPRESS", "MANIPULATED", "QUALITY")) {
            val design = LaneGrade9077.DESIGNS_9077.getValue(lane)
            val offsets = if (lane == "MOONSHOT") listOf(10_000L, 21 * 60_000L) else listOf(10_000L)
            for (offset in offsets) for (previousPeak in listOf(1.0, 1.1, 1.6)) for (group in groups) for (later in laterPrices) {
                val groupAt = entry + offset
                val prefix = listOf(entry to 1.0, entry + 1_000L to previousPeak)
                val suffix = later?.let { listOf(groupAt + 10_000L to it) } ?: emptyList()
                val result = LaneGrade9077.grade9077(design, prefix + group.values.map { groupAt to it } + suffix,
                    entry, entry + design.holdMs + 60_000L, 3.0, Long.MAX_VALUE)
                if (result != null) {
                    val ordered = group.orders.map { order ->
                        sequentialLane(design, listOf(entry + 1_000L to previousPeak) +
                            order.mapIndexed { index, price -> groupAt + index to price } + suffix)
                    }
                    assertTrue("lane=$lane peak=$previousPeak group=${group.values} later=$later offset=$offset actual=$result ordered=$ordered",
                        ordered.all { it != null && it.kind == result.kind && abs(it.net - result.net) < 1e-9 })
                    completed++
                }
                examined++
            }
        }
        assertEquals(34_560, examined)
        assertTrue("the replay still recognizes invariant lane exits", completed > 0)
    }
}
