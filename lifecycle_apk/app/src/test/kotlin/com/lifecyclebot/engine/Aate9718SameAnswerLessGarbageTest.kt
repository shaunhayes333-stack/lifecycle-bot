package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.market.SpecialistCandidateBooks7803
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506
import com.lifecyclebot.engine.truth.EntryEconomics8329
import com.lifecyclebot.engine.truth.MemeRegime8546
import com.lifecyclebot.engine.truth.ResearchRows8877
import com.lifecyclebot.engine.truth.TradePlan7739
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * V5.0.9718 — the hot reads of a coin's pass answer exactly what they answered before, without rebuilding it each time. Every
 * expected value here is computed the long way the replaced code computed it.
 */
class Aate9718SameAnswerLessGarbageTest {
    private val rnd = java.util.Random(9718L)

    @Test fun minuteBarsMatchTheSortedTreeForOrderedAndShuffledHistories() {
        repeat(400) { round ->
            val bad = doubleArrayOf(Double.NaN, 0.0, -1.0)
            fun px() = if (rnd.nextInt(12) == 0) bad[rnd.nextInt(3)] else 1.0 + rnd.nextDouble()
            var t = 500_000_000L
            val pts = List(rnd.nextInt(70)) {
                t += rnd.nextInt(50_000)
                Candle(ts = if (round % 3 == 0) 500_000_000L + rnd.nextInt(3_000_000) else t, priceUsd = px(), marketCap = 0.0,
                    volumeH1 = 0.0, volume24h = 0.0, highUsd = px(), lowUsd = px(), openUsd = px())
            }
            val now = t + 60_000L
            val tree = java.util.TreeMap<Long, DoubleArray>()
            for (c in pts.sortedBy { it.ts }) {
                if (now - c.ts > 30L * 60_000L || c.ts > now + 60_000L) continue
                val p = c.priceUsd; if (!p.isFinite() || p <= 0.0) continue
                val hi = if (c.highUsd.isFinite() && c.highUsd >= p) c.highUsd else p
                val lo = if (c.lowUsd.isFinite() && c.lowUsd > 0.0 && c.lowUsd <= p) c.lowUsd else p
                val op = if (c.openUsd.isFinite() && c.openUsd > 0.0) c.openUsd else p
                val b = tree[c.ts / 60_000L]
                if (b == null) tree[c.ts / 60_000L] = doubleArrayOf(op, hi, lo, p)
                else { b[1] = maxOf(b[1], hi); b[2] = minOf(b[2], lo); b[3] = p }
            }
            assertEquals(tree.map { (m, b) -> TradePlan7739.Bar(m * 60_000L, b[0], b[1], b[2], b[3]) }, TradePlan7739.minuteBars9718(pts, now))
        }
    }

    @Test fun aResearchFileIsCountedAndCutAtTheSameLine() {
        repeat(120) {
            val f = File.createTempFile("aate9718", ".jsonl")
            try {
                val n = rnd.nextInt(300)
                f.writeText(buildString { repeat(n) { i -> append("{\"é\":").append("7".repeat(rnd.nextInt(80))).append('}'); if (i < n - 1 || rnd.nextBoolean()) append('\n') } })
                val lines = f.readLines(); val buf = ByteArray(97)
                assertEquals(lines.size, ResearchRows8877.countLines9718(f, buf))
                val skip = if (n == 0) 0 else rnd.nextInt(n)
                val out = ByteArrayOutputStream(); ResearchRows8877.copyAfterLine9718(f, out, skip, buf)
                assertArrayEquals(lines.drop(skip).joinToString("") { it + "\n" }.toByteArray(Charsets.UTF_8), out.toByteArray())
            } finally { f.delete() }
        }
    }

    @Test fun theMarketRegimeMovesWithTheClockAndEveryNewLabel() {
        val t0 = 4_000_000_000_000L          // past every other test's labels
        repeat(60) { MemeRegime8546.note8546(t0 + it, -20.0, -20.0) }
        assertEquals(MemeRegime8546.Regime8546.COLD, MemeRegime8546.regime8546(t0 + 100L))
        assertEquals("kept", MemeRegime8546.Regime8546.COLD, MemeRegime8546.regime8546(t0 + 1_000L))
        val end = t0 + 45L * 60_000L
        assertEquals("the oldest label's last moment", MemeRegime8546.Regime8546.COLD, MemeRegime8546.regime8546(end))
        assertEquals("aged out below the minimum", MemeRegime8546.Regime8546.NEUTRAL, MemeRegime8546.regime8546(end + 30L))
        assertEquals("a clock set back is read again", MemeRegime8546.Regime8546.COLD, MemeRegime8546.regime8546(t0 + 100L))
        repeat(400) { MemeRegime8546.note8546(t0 + 200L, 30.0, 30.0) }
        assertEquals("a new label is read at once", MemeRegime8546.Regime8546.HOT, MemeRegime8546.regime8546(t0 + 300L))
    }

    @Test fun evictionOrderIsValueThenAgeThenKeyWithUnknownFirst() {
        fun c(k: String, v: Double, t: Long, p: Boolean = false) = MemoryBounds8144.Candidate8144(k, v, t, p)
        val rows = listOf(c("d", 2.0, 1L), c("b", 1.0, 9L), c("a", 1.0, 9L), c("n", Double.NaN, 99L), c("e", 1.0, 3L), c("safe", -9.0, 0L, true))
        assertEquals(listOf("n", "e", "a", "b"), MemoryBounds8144.victims8144(rows, 2))
    }

    @Test fun aLanesClosesAreItsOwnInFinalizedOrder() {
        CanonicalFinalizedTradeBus6464.terminalEnvelopes7863("live").let { all ->
            val split = EntryEconomics8329.splitByLane9718(all)
            for (lane in all.map { CanonicalLaneIdentity6506.desk8392(it.lane) }.distinct()) assertEquals(
                all.filter { CanonicalLaneIdentity6506.desk8392(it.lane) == lane }.map { Triple(it.atMs, it.realizedPnlSol, it.realizedReturnPct) }, split[lane])
        }
        assertEquals(emptyMap<String, Any>(), EntryEconomics8329.splitByLane9718(emptyList()))
    }

    @Test fun aLaneNameAndASetupBinAreWorkedOutOnce() {
        for (raw in listOf(" shitcoin express", "SHITCOIN_EXPRESS", "moon shot", "", null, "New-Lane"))
            assertEquals(CanonicalLaneIdentity6506.desk8392(raw), CanonicalLaneIdentity6506.desk8392(raw))
        assertEquals("EXPRESS", CanonicalLaneIdentity6506.desk8392(" shitcoin express"))
        assertEquals("NEW_LANE", CanonicalLaneIdentity6506.desk8392("New-Lane"))
        assertSame(CanonicalLaneIdentity6506.desk8392("moon shot"), CanonicalLaneIdentity6506.desk8392("moon shot"))
        for (id in LanePlaybook7907.menuIds("MOONSHOT") + LanePlaybook7907.NO_TRIGGER)
            assertEquals(LanePlaybook7907.setupIndexFor8076("MOONSHOT", id), LanePlaybook7907.setupIndexFor8076("MOONSHOT", id), 0.0)
    }

    @Test fun oneCoinsLanesAreReadWithoutItsExpiredRows() {
        val books = SpecialistCandidateBooks7803
        books.resetForTests()
        try {
            books.publishHunt("MOONSHOT", "MINT9718", "T"); books.publishHunt("CORE", "MINT9718", "T"); books.publishHunt("CORE", "OTHER9718", "O")
            assertEquals(setOf("MOONSHOT", "CORE"), books.residentLanes("MINT9718"))
            assertEquals(setOf("CORE"), books.residentLanes("OTHER9718"))
            // a READY row past its 45 seconds is not resident, and what replaces it inherits nothing from it
            @Suppress("UNCHECKED_CAST")
            val rows = (books::class.java.getDeclaredField("books").apply { isAccessible = true }.get(books)
                as Map<String, java.util.concurrent.ConcurrentHashMap<String, SpecialistCandidateBooks7803.Entry>>).getValue("MOONSHOT")
            val old = rows.getValue("MINT9718").copy(state = SpecialistCandidateBooks7803.State.READY, score = 91, updatedAtMs = System.currentTimeMillis() - 46_000L)
            rows["MINT9718"] = old
            assertEquals(setOf("CORE"), books.residentLanes("MINT9718"))
            assertNull(rows["MINT9718"])
            rows["MINT9718"] = old
            assertEquals(-1, books.publishHunt("MOONSHOT", "MINT9718", "T")!!.score)
            repeat(300) { books.publishHunt("MOONSHOT", "FILL9718_$it", "F") }
            assertEquals("the book keeps its cap", 256, rows.size)
        } finally { books.resetForTests() }
    }
}
