package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.EntryFlow8506
import com.lifecyclebot.engine.truth.MintInterner9650
import com.lifecyclebot.engine.truth.TradePlan7739
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class AateTapeExecutionTraversalTest {
    private val t = TradeTape8100
    private val plan = TradePlan7739
    private val now = 1_800_000_000_000L
    private val a = MintInterner9650.intern("flowA")
    private val b = MintInterner9650.intern("flowB")

    private fun TradeTape8100.TapeBuf9652.put(at: Long, price: Double, amount: Double, buy: Boolean,
        venue: Int, mark: Boolean = false, inferred: Boolean = false) =
        insertOrdered(at, price, amount, buy, mark, 0, venue, at + 10L, 0.0, inferred, true)

    private fun compare(q: TradeTape8100.TapeBuf9652, at: Long, after: Long, usd: Double) {
        val before = q.version9727
        val rows = ArrayDeque((0 until q.size).map { q.materialize(it) })
        for (exec in listOf(true, false)) assertEquals(t.venueLocked9211(rows, exec, at),
            MintInterner9650.resolve(t.venueIdLocked9652(q, exec, at)))
        val prints = t.printsOf9211(rows, at, 1_800_000L)
        val expected = plan.bars15s8317(prints, usd)
        val actual = plan.usdBars15s8317(plan.tapeBars15s8317(q, at), usd)
        assertEquals(expected, actual)

        // Original ordered summation and exact tie policy on the list representation.
        val venue = t.venueLocked9211(rows, true, at)
        val flow = rows.filter {
            !it.priceOnly && !it.inferred && it.sol.isFinite() && it.sol > 0.0 &&
                at - it.atMs in 0L..300_000L && (venue.isBlank() || it.pool.isBlank() || it.pool == venue)
        }
        val result = if (flow.size < 3 || flow.last().atMs <= maxOf(after, flow.first().atMs)) null else {
            val n = flow.count { it.isBuy }
            EntryFlow8506(flow.last().atMs, n, flow.size - n, flow.sumOf { it.sol },
                (flow.last().priceSol / flow.first().priceSol - 1.0) * 100.0).takeIf { it.usable(at) }
        }
        assertEquals(result, t.entryFlowOf8506(q, at, after))
        assertEquals(before, q.version9727)
        assertEquals(prints, t.printsOf9211(q, at, 1_800_000L))
    }

    @Test fun sameClockTiesAndCausalVenue() {
        val q = TradeTape8100.TapeBuf9652()
        q.put(now - 300_000, 2.0, 0.75, true, a)
        q.put(now, 5.0, 1.25, false, a)
        q.put(now - 60_000, 3.0, 0.5, true, 0)
        q.put(now, 6.0, 0.5, true, a)
        q.put(now, 8.0, 1.0, false, a, inferred = true)
        q.put(now, 9.0, 0.0, false, a)
        q.put(now, 99.0, 55.0, true, b, mark = true)
        q.put(now + 1, 11.0, 12.0, true, b)
        assertEquals(EntryFlow8506(now, 3, 1, 3.0, 200.0), t.entryFlowOf8506(q, now, 0))
        assertNull(t.entryFlowOf8506(q, now, now))
        assertNull(t.entryFlowOf8506(q, now + 1, 0))
        assertEquals(TradePlan7739.Bar(now, 5.0, 9.0, 5.0, 9.0), plan.tapeBars15s8317(q, now).last())
        for (clock in listOf(now, now + 1, now - 1, now)) compare(q, clock, 0, 123.0)
    }

    @Test fun priceAndSizeFiltersStayIndependentAcrossWindows() {
        val q = TradeTape8100.TapeBuf9652()
        compare(q, now, 0, 100.0)
        for (seconds in listOf(1801, 1800, 301, 300, 121, 120, 119, 15, 14, 0))
            q.put(now - 1000L * seconds, 1e-7 * (seconds + 1), 0.01, true, a)
        q.put(now, Double.NaN, 1.0, false, a)
        q.put(now, 1.0, Double.NaN, true, a)
        for (price in listOf(0.0, Double.NaN, -1.0, Double.POSITIVE_INFINITY, Double.MIN_VALUE, Double.MAX_VALUE, 141.25))
            for (dt in listOf(0L, 1L, -1L, 120_000L, 120_001L)) compare(q, now + dt, 0, price)
        assertNull(t.entryFlowOf8506(q, now, 0))
    }

    @Test fun venueSearchIncludesUntaggedRowsAndUsesTheLatestEligibleFallback() {
        val q = TradeTape8100.TapeBuf9652(4, 17)
        repeat(31) { q.put(now - (32 - it) * 1000L, 2.0, 1.0, true, 0) }
        compare(q, now, 0, 1.0)
        q.put(now, 1.0, 0.0, true, a, mark = true)
        q.put(now, 2.0, 0.0, true, b, mark = true)
        assertEquals(b, t.venueIdLocked9652(q, false, now))
        assertEquals(0, t.venueIdLocked9652(q, true, now))
        q.put(now + 1, 3.0, 1.0, true, a)
        for (clock in listOf(now - 1, now, now + 1, now)) compare(q, clock, 0, 1.0)
    }

    @Test fun receiptCutoffKeepsKnownVenueAfterRingWrap() {
        val q = TradeTape8100.TapeBuf9652(4, 4)
        repeat(5) { q.put(now - (50 - it) * 1000L, 2.0, 1.0, true, 0) }
        q.put(now - 10, 2.0, 1.0, true, a)
        q.put(now - 1, 3.0, 1.0, true, b)

        for (execOnly in listOf(true, false)) {
            assertEquals(b, t.venueIdLocked9652(q, execOnly, now))
            assertEquals(a, t.venueIdLocked9652(q, execOnly, now, observedByCutoff = true))
            assertEquals(b, t.venueIdLocked9652(q, execOnly, now + 9, observedByCutoff = true))
        }
        compare(q, now, 0, 1.0)
    }

    @Test fun fullWrappedLateMixedAndEvictedTape() {
        val r = Random(52)
        for (capacity in listOf(16, 63, 800)) {
            val q = TradeTape8100.TapeBuf9652(4, capacity)
            var at = now
            repeat(capacity * 2 + 101) { i ->
                at += r.nextInt(4_000)
                val stamp = when { i % 23 == 0 -> at - 24_000; i % 17 == 0 -> q.lastAtMs(); else -> at }
                q.put(stamp, r.nextDouble() * 1e-7, r.nextDouble(), r.nextBoolean(),
                    when (r.nextInt(4)) { 0 -> 0; 1 -> b; else -> a }, r.nextInt(5) == 0, r.nextInt(8) == 0)
                if (i % 11 == 0) q.removeFirst()
                if (i % 7 == 0) {
                    compare(q, at, at - 120_000L, 108.25)
                    compare(q, at - 45_000L, 0L, 117.0)
                }
            }
        }
    }
}
