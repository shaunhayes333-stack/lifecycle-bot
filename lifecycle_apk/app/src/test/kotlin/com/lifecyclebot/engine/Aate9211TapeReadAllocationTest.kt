package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9211 — the 3 Dec 03:08 report: 85,140 MB allocated in 626 s, 94.6 s of blocking collections; the heap map names the
 * tape's print copies among what is built and dropped. The three tape readers copied a coin's whole tape and three more
 * lists a call. They now read it once and build only what they return — and must return exactly what they did.
 */
class Aate9211TapeReadAllocationTest {
    private val t = TradeTape8100
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private fun tape(seed: Long, n: Int): ArrayDeque<TradeTape8100.Trade> {
        val r = java.util.Random(seed)
        val pools = listOf("", "", "poolA", "poolB")
        val q = ArrayDeque<TradeTape8100.Trade>()
        for (i in 0 until n) {
            val price = when (r.nextInt(12)) { 0 -> 0.0; 1 -> Double.NaN; else -> 1e-7 * (1 + r.nextInt(50)) }
            q.addLast(TradeTape8100.Trade(1_000_000L + i * 700L + r.nextInt(300), price, r.nextInt(100) / 100.0, r.nextBoolean(),
                priceOnly = r.nextInt(4) == 0, source = "s${r.nextInt(3)}", pool = pools[r.nextInt(pools.size)]))
        }
        return q
    }

    // what the three readers computed before 9211, from the same pure rules
    private fun oldPrints(q: ArrayDeque<TradeTape8100.Trade>, now: Long, w: Long): List<TradeTape8100.Print8128> {
        val exec = q.toList().filter { it.atMs <= now && !it.priceOnly }
        return t.sameVenue8285(exec, t.venueOf8285(exec)).filter { now - it.atMs in 0L..w }
            .map { TradeTape8100.Print8128(it.atMs, it.priceSol, it.sol, it.isBuy, it.source, it.pool) }
    }
    private fun oldObserved(q: ArrayDeque<TradeTape8100.Trade>, now: Long, w: Long): List<TradeTape8100.Print8128> {
        val all = q.toList().filter { it.atMs <= now }
        return t.sameVenue8285(all, t.venueOf8285(all)).filter { now - it.atMs in 0L..w && it.priceSol.isFinite() && it.priceSol > 0.0 }
            .map { TradeTape8100.Print8128(it.atMs, it.priceSol, if (it.priceOnly) 0.0 else it.sol, it.isBuy && !it.priceOnly, it.source, it.pool, it.priceOnly) }
    }
    private fun oldCount(q: ArrayDeque<TradeTape8100.Trade>, now: Long, w: Long): Int {
        val exec = q.toList().filter { it.atMs <= now && !it.priceOnly }
        return t.sameVenue8285(exec, t.venueOf8285(exec)).count { now - it.atMs in 0L..w }
    }

    @Test fun everyReaderReturnsExactlyWhatItDidBefore() {
        var compared = 0
        for (seed in 1L..40L) for (n in listOf(0, 1, 2, 7, 60, 800)) {
            val q = tape(seed * 31 + n, n)
            val newest = if (q.isEmpty()) 1_000_000L else q.last().atMs
            assertEquals(t.venueOf8285(q.toList()), t.venueLocked9211(q, false))
            assertEquals(t.venueOf8285(q.toList().filter { !it.priceOnly }), t.venueLocked9211(q, true))
            for (now in listOf(newest, newest + 5_000L, newest - 3_000L)) for (w in listOf(0L, 1_000L, 60_000L, 3_600_000L)) {
                assertEquals(oldPrints(q, now, w), t.printsOf9211(q, now, w))
                assertEquals(oldObserved(q, now, w), t.observedOf9211(q, now, w))
                assertEquals(oldCount(q, now, w), t.executedCountOf9211(q, now, w))
                compared++
            }
        }
        assertEquals(40 * 6 * 3 * 4, compared)
    }

    @Test fun aVenuelessTapeAndAPriceOnlyVenueAreReadAsBefore() {
        val q = ArrayDeque<TradeTape8100.Trade>()
        q.addLast(TradeTape8100.Trade(1_000L, 1e-7, 0.5, true))
        q.addLast(TradeTape8100.Trade(2_000L, 2e-7, 0.0, false, priceOnly = true, pool = "poolOnlyOnAPriceRead"))
        assertEquals("", t.venueLocked9211(q, true))
        assertEquals("poolOnlyOnAPriceRead", t.venueLocked9211(q, false))
        assertEquals(1, t.printsOf9211(q, 2_000L, 10_000L).size)
        assertEquals(2, t.observedOf9211(q, 2_000L, 10_000L).size)
        assertEquals(1, t.executedCountOf9211(q, 2_000L, 10_000L))
    }

    @Test fun wired() {
        val s = src("engine/truth/TradeTape8100.kt")
        for (f in listOf("printsOf9211(q, nowMs, windowMs)", "observedOf9211(q, nowMs, windowMs)", "executedCountOf9211(q, nowMs, windowMs)"))
            assertTrue(f, s.contains("return synchronized(q) { $f }"))
        val reader = s.substringAfter("fun prints8128(").substringBefore("fun venueLocked9211(")
        assertTrue("the whole tape is no longer copied to read a window of it", !reader.contains("q.toList()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 317. A tape read builds only what it returns (9211)"))
    }
}
