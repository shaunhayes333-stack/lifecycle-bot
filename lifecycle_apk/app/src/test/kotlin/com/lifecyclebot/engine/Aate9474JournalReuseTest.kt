package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.*
import org.junit.Test

class Aate9474JournalReuseTest {
    private fun trade(i: Int, mode: String = "paper") = Trade("BUY", mode, 0.1, 1.0, i.toLong(), mint="mint$i")
    @Test fun slidingWindowAndChangedCeilingKeepFullOrder() {
        val cache = JournalReuse9474()
        val rows = List(8192) { trade(it) }
        assertEquals(rows.reversed(), cache.validate(rows, 1.0) { it })
        val moved = rows.drop(2) + listOf(trade(8192), trade(8193))
        var calls = 0
        assertEquals(moved.reversed(), cache.validate(moved, 1.0) { calls++; it })
        assertEquals(2, calls)
        assertTrue(cache.validate(moved, 0.05) { it.takeIf { r -> r.sol <= 0.05 } }.isEmpty())
        assertEquals(0, cache.reused)
    }
    @Test fun mutablePctCorrectionsLiveAndRejectedInputsAlwaysRechecked() {
        val cache = JournalReuse9474()
        val rows = listOf(trade(0), trade(1), trade(2, "live"), trade(3), trade(4))
        fun run() = cache.validate(rows, 1.0) {
            when (it.ts) {
                1L -> it.copy(pnlPct = 12.0)
                3L -> null
                else -> it.takeIf { r -> r.pnlPct.isFinite() }
            }
        }
        run()
        rows[4].pnlPct = Double.NaN
        val out = run()
        assertEquals(1, cache.reused)
        assertEquals(listOf(2L, 1L, 0L), out.map { it.ts })
        assertEquals(12.0, out[1].pnlPct, 0.0)
        cache.validate(rows, null) { it }
        assertEquals(0, cache.reused)
    }
    @Test fun changedObjectAndReorderingCannotReuseTheWrongRow() {
        val cache = JournalReuse9474()
        val list = List(8) { trade(it) }
        cache.validate(list, 3.0) { it }
        val reordered = listOf(list[5], list[0], list[2].copy(sol=9.0), list[1])
        assertEquals(listOf(list[1],list[0],list[5]), cache.validate(reordered, 3.0) { it.takeIf { r -> r.sol < 3.0 } })
        assertEquals(1, cache.reused)
    }
}
