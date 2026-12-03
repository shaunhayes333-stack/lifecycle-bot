package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.Cortex7885
import com.lifecyclebot.engine.truth.AuthorityTable8887
import com.lifecyclebot.engine.truth.HashedKeys9218
import com.lifecyclebot.engine.truth.TailLines9218
import com.lifecyclebot.engine.truth.TreeRanker8737
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9218 — 3 Dec 12:50 on 5.0.9216, 465 s up: 504 collections taking 358,837 ms, 173,062 ms of it blocking, 57,624 MB
 * allocated, heap floor 276 MB of 512 MB; 5.0.9212 died of OutOfMemoryError after 2 h 51 min. What held the heap's peaks
 * in the owner's heap maps (a whole-graph Cortex encode on its thread, the authority pass's rows and labels) and what
 * the heavy jobs built and dropped (boxed row lists in the tree fit, the skipped two thirds of the dataset, a Regex
 * match per research line, a key String per filter read).
 */
class Aate9218HeapPeaksTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    // ── the tree fit as 5.0.9217 made it (boxed lists), kept as the reference the unboxed fit must equal ──
    private val bins = 32
    private class RefTree(val feat: List<Int>, val split: List<Int>, val nanL: List<Boolean>, val left: List<Int>, val right: List<Int>, val value: List<Double>) {
        fun eval(b: IntArray): Double {
            var n = 0
            while (feat[n] >= 0) { val v = b[feat[n]]; n = if (v == 32) (if (nanL[n]) left[n] else right[n]) else if (v <= split[n]) left[n] else right[n] }
            return value[n]
        }
    }
    private fun refEdges(v: List<Double>): DoubleArray {
        val s = v.filter { it.isFinite() }.sorted()
        if (s.isEmpty()) return DoubleArray(0)
        return (1 until bins).map { q -> s[((s.size - 1) * q) / bins] }.distinct().toDoubleArray()
    }
    private fun refBin(x: Double, edges: DoubleArray): Int {
        if (!x.isFinite()) return bins
        var lo = 0; var hi = edges.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (x <= edges[mid]) hi = mid else lo = mid + 1 }
        return lo.coerceAtMost(bins - 1)
    }
    private fun refGrow(b: Array<IntArray>, g: DoubleArray, w: DoubleArray, all: IntArray, feats: IntArray): RefTree {
        val lr = 0.05; val l2 = 1.0; val depthMax = 4; val minLeaf = TreeRanker8737.MIN_LEAF_W
        val feat = ArrayList<Int>(); val split = ArrayList<Int>(); val nanL = ArrayList<Boolean>()
        val left = ArrayList<Int>(); val right = ArrayList<Int>(); val value = ArrayList<Double>()
        fun newNode(): Int { feat.add(-1); split.add(0); nanL.add(false); left.add(-1); right.add(-1); value.add(0.0); return feat.size - 1 }
        fun build(rows: IntArray, depth: Int): Int {
            val node = newNode()
            var sg = 0.0; var sw = 0.0
            for (i in rows) { sg += g[i] * w[i]; sw += w[i] }
            value[node] = lr * sg / (sw + l2)
            if (depth >= depthMax || sw < 2 * minLeaf) return node
            val parent = sg * sg / (sw + l2)
            var bestGain = 0.0; var bf = -1; var bs = 0; var bNanLeft = false
            val hg = DoubleArray(bins + 1); val hw = DoubleArray(bins + 1)
            for (fi in feats) {
                java.util.Arrays.fill(hg, 0.0); java.util.Arrays.fill(hw, 0.0)
                for (i in rows) { val x = b[i][fi]; hg[x] += g[i] * w[i]; hw[x] += w[i] }
                var lg = 0.0; var lw = 0.0
                for (x in 0 until bins - 1) {
                    lg += hg[x]; lw += hw[x]
                    for (nanLeft in booleanArrayOf(false, true)) {
                        val lgg = lg + if (nanLeft) hg[bins] else 0.0
                        val lww = lw + if (nanLeft) hw[bins] else 0.0
                        val rgg = sg - lgg; val rww = sw - lww
                        if (lww < minLeaf || rww < minLeaf) continue
                        val gain = lgg * lgg / (lww + l2) + rgg * rgg / (rww + l2) - parent
                        if (gain > bestGain) { bestGain = gain; bf = fi; bs = x; bNanLeft = nanLeft }
                    }
                }
            }
            if (bf < 0) return node
            val goLeft = rows.filter { i -> val x = b[i][bf]; if (x == bins) bNanLeft else x <= bs }.toIntArray()
            val goRight = rows.filter { i -> val x = b[i][bf]; !(if (x == bins) bNanLeft else x <= bs) }.toIntArray()
            feat[node] = bf; split[node] = bs; nanL[node] = bNanLeft
            val l = build(goLeft, depth + 1); val r = build(goRight, depth + 1)
            left[node] = l; right[node] = r
            return node
        }
        build(all, 0)
        return RefTree(feat, split, nanL, left, right, value)
    }
    private fun refFit(xs: List<DoubleArray>, ys: List<Double>, ws: List<Double>, trees: Int, rowFrac: Double, colFrac: Double): DoubleArray {
        val n = xs.size; val nf = xs.first().size
        val edges = List(nf) { f -> refEdges(xs.map { it[f] }) }
        val b = Array(n) { i -> IntArray(nf) { f -> refBin(xs[i][f], edges[f]) } }
        val w = ws.toDoubleArray()
        val base = (0 until n).sumOf { ys[it] * w[it] } / w.sum()
        val f = DoubleArray(n) { base }
        val idx = IntArray(n) { it }; val allFeats = IntArray(nf) { it }
        repeat(trees) { k ->
            val g = DoubleArray(n) { ys[it] - f[it] }
            val rnd = java.util.Random(8798L + k)
            val rows = if (rowFrac >= 1.0) idx else idx.filter { rnd.nextDouble() < rowFrac }.toIntArray().takeIf { it.size >= 2 } ?: idx
            val feats = if (colFrac >= 1.0) allFeats else allFeats.filter { rnd.nextDouble() < colFrac }.toIntArray().takeIf { it.isNotEmpty() } ?: allFeats
            val t = refGrow(b, g, w, rows, feats)
            for (i in 0 until n) f[i] += t.eval(b[i])
        }
        return f
    }
    private fun data(): Triple<List<DoubleArray>, List<Double>, List<Double>> {
        val rnd = java.util.Random(7L)
        val xs = ArrayList<DoubleArray>(); val ys = ArrayList<Double>(); val ws = ArrayList<Double>()
        repeat(600) { i ->
            val x = DoubleArray(6) { rnd.nextDouble() }
            if (i % 10 == 3) x[1] = Double.NaN
            if (i % 17 == 5) x[0] = Double.NaN
            val y = (if (x[0].isFinite() && x[0] > 0.6) 20.0 else 0.0) - (if (x[2] < 0.3) 10.0 else 0.0) + (if (x[1].isNaN()) 6.0 else 0.0) + rnd.nextGaussian()
            xs.add(x); ys.add(y); ws.add(if (i % 2 == 0) 1.0 else 0.5)
        }
        return Triple(xs, ys, ws)
    }

    @Test fun theUnboxedFitIsTheSameFit() {
        val (xs, ys, ws) = data()
        for ((rowFrac, colFrac) in listOf(1.0 to 1.0, 0.5 to 0.5, 0.7 to 1.0)) {
            val m = TreeRanker8737.train8737(xs, ys, ws, 1L, trees = 8, rowFrac = rowFrac, colFrac = colFrac)
            val ref = refFit(xs, ys, ws, 8, rowFrac, colFrac)
            assertArrayEquals("rows $rowFrac cols $colFrac", ref, DoubleArray(xs.size) { m.predict(xs[it]) }, 0.0)
            assertTrue("the fit splits", m.trees.any { it.feat[0] >= 0 })
            for (t in m.trees) {
                assertTrue("a tree of depth 4 holds at most 31 nodes", t.feat.size in 1..31)
                assertEquals(t.feat.size, t.value.size); assertEquals(t.feat.size, t.left.size); assertEquals(t.feat.size, t.nanLeft.size)
            }
        }
        val c = src("engine/truth/TreeRanker8737.kt")
        assertFalse(c.contains("booleanArrayOf(false, true)"))
        assertFalse(c.contains("rows.filter {"))
    }

    @Test fun theRowSampleTakesTheDrawsTheBoxedFilterTook() {
        val idx = IntArray(1_000) { it }
        val boxed = java.util.Random(8798L).let { r -> idx.filter { r.nextDouble() < 0.5 }.toIntArray() }
        assertArrayEquals(boxed, TreeRanker8737.sample9218(idx, java.util.Random(8798L), 0.5))
        assertArrayEquals(idx, TreeRanker8737.sample9218(idx, java.util.Random(1L), 2.0))
        assertEquals(0, TreeRanker8737.sample9218(idx, java.util.Random(1L), 0.0).size)
    }

    @Test fun theSkippedLinesOfAFileAreNeverBuilt() {
        val f = File.createTempFile("tail9218", ".jsonl")
        try {
            f.writeText((1..10).joinToString("") { "line$it\n" })
            assertEquals(0L, TailLines9218.offsetAfterLines9218(f, 0))
            assertEquals("line1\nline2\nline3\n".length.toLong(), TailLines9218.offsetAfterLines9218(f, 3))
            assertEquals(f.length(), TailLines9218.offsetAfterLines9218(f, 10))
            assertEquals("fewer lines than asked: nothing is left", f.length(), TailLines9218.offsetAfterLines9218(f, 99))
            assertEquals((4..10).map { "line$it" }, TailLines9218.tail9218(f, 3) { it.toList() })
            assertEquals((1..10).map { "line$it" }, TailLines9218.tail9218(f, 0) { it.toList() })
            assertEquals(emptyList<String>(), TailLines9218.tail9218(f, 10) { it.toList() })
            assertEquals(emptyList<String>(), TailLines9218.tail9218(f, 99) { it.toList() })
            f.writeText("a\r\nb\r\nlast-without-end")
            assertEquals(listOf("b", "last-without-end"), TailLines9218.tail9218(f, 1) { it.toList() })
        } finally { f.delete() }
        val c = src("engine/truth/TreeRanker8737.kt")
        assertTrue(c.contains("TailLines9218.tail9218(dataset, skip) { seq -> rowsOf8737(seq) }"))
        assertFalse(c.contains("idx++ >= skip"))
    }

    @Test fun aSeenKeyIsHeldAsItsHash() {
        val s = HashedKeys9218(16)
        assertTrue(s.add(HashedKeys9218.hash9218("MintA", "MOONSHOT", "PASS")))
        assertFalse("the same three parts are the same key", s.add(HashedKeys9218.hash9218("MintA", "MOONSHOT", "PASS")))
        assertTrue(s.add(HashedKeys9218.hash9218("MintA", "MOONSHOT", "NATIVE_SCORE")))
        assertNotEquals("the parts keep their boundaries", HashedKeys9218.hash9218("ab", "c", "d"), HashedKeys9218.hash9218("a", "bc", "d"))
        assertNotEquals(HashedKeys9218.hash9218("a", "b", ""), HashedKeys9218.hash9218("a", "", "b"))
        assertTrue("a hash of zero is a key like any other", s.add(0L)); assertFalse(s.add(0L))
        assertEquals(3, s.size)
        repeat(20_000) { assertTrue(s.add(HashedKeys9218.hash9218("mint$it", "EXPRESS", "NATIVE_LANE_LIQ_BELOW_FLOOR"))) }
        assertEquals(20_003, s.size)
        repeat(20_000) { assertFalse(s.add(HashedKeys9218.hash9218("mint$it", "EXPRESS", "NATIVE_LANE_LIQ_BELOW_FLOOR"))) }
        assertEquals(20_003, s.size)
        s.clear()
        assertEquals(0, s.size)
        assertTrue(s.add(HashedKeys9218.hash9218("MintA", "MOONSHOT", "PASS")))
        val c = src("engine/truth/FilterLedger9078.kt")
        assertTrue(c.contains("if (seen.size >= 400_000 || !seen.add(HashedKeys9218.hash9218(mint, lane, rule))) return"))
        assertTrue(c.contains("private val seen = HashedKeys9218()"))
    }

    @Test fun anAuthorityPassSharesOneStringPerLabelAndReadsTheHeadByPosition() {
        fun row(lane: String, stage: String, setup: String, reason: String) =
            AuthorityTable8887.Row8887(1L, 3_600_000L, String(lane.toCharArray()), true, String(stage.toCharArray()), String(setup.toCharArray()),
                1.0, 2.0, 3.0, 4.0, 5.0, String(reason.toCharArray()))
        val a = row("MOONSHOT", "CURVE", "BREAKOUT", "NATIVE_READY"); val b = row("MOONSHOT", "CURVE", "BREAKOUT", "NATIVE_READY")
        assertNotSame(a.lane, b.lane)
        val pool = HashMap<String, String>()
        val pa = AuthorityTable8887.pooled9218(a, pool); val pb = AuthorityTable8887.pooled9218(b, pool)
        assertEquals(a, pa); assertEquals(b, pb)
        assertSame(pa.lane, pb.lane); assertSame(pa.stage, pb.stage); assertSame(pa.setup, pb.setup); assertSame(pa.reason, pb.reason)
        assertEquals(4, pool.size)

        assertEquals(17L to 3_600_000L, AuthorityTable8887.head8887("{\"t\":17,\"horizonMs\":3600000,\"lane\":\"X\"}"))
        assertNull(AuthorityTable8887.head8887("{\"t\":17,\"horizonMs\":3600000}"))
        assertNull(AuthorityTable8887.head8887("{\"t\":,\"horizonMs\":3600000,"))
        assertNull(AuthorityTable8887.head8887("{\"t\":17,\"horizonMs\":,"))
        assertNull(AuthorityTable8887.head8887("{\"t\":17x,\"horizonMs\":5,"))
        assertNull(AuthorityTable8887.head8887(" {\"t\":17,\"horizonMs\":5,"))
        assertNull(AuthorityTable8887.head8887("{\"t\":17"))
        assertNull(AuthorityTable8887.head8887(""))
        val c = src("engine/truth/AuthorityTable8887.kt")
        assertTrue(c.contains("byHorizon.getOrPut(h) { ArrayList() }.add(pooled9218(r, pool9218))"))
        assertFalse(c.contains("Regex("))
    }

    @Test fun aWholeGraphWriteKeepsItsDistanceWhileTheHeapFloorIsHigh() {
        assertEquals("the floor is unread: the cost pace alone", 0L, Cortex7885.wholeGraphGapMs9218(0L, null))
        assertEquals(0L, Cortex7885.wholeGraphGapMs9218(0L, 0.49))
        assertEquals(Cortex7885.WHOLE_GRAPH_GAP_MS_9218, Cortex7885.wholeGraphGapMs9218(0L, Cortex7885.HEAP_FLOOR_FRAC_9218))
        assertEquals(Cortex7885.WHOLE_GRAPH_GAP_MS_9218, Cortex7885.wholeGraphGapMs9218(5_000L, 0.54))
        assertEquals("a longer cost pace stands", 300_000L, Cortex7885.wholeGraphGapMs9218(300_000L, 0.9))
        assertEquals(7_000L, Cortex7885.wholeGraphGapMs9218(7_000L, 0.2))

        assertNull("a floor is not read from four looks", HeapLog8618.floorFrac9218(listOf(300.0, 280.0, 276.0, 331.0), 512.0))
        assertEquals(276.0 / 512.0, HeapLog8618.floorFrac9218(listOf(300.0, 280.0, 276.0, 331.0, 513.0), 512.0)!!, 1e-12)
        assertEquals(0.25, HeapLog8618.floorFrac9218(listOf(Double.NaN, 300.0, 128.0, 276.0, 331.0, 400.0), 512.0)!!, 1e-12)
        assertNull(HeapLog8618.floorFrac9218(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 0.0))

        val c = src("engine/cortex/Cortex7885.kt")
        assertTrue(c.contains("wholeGraphGapMs9218(closeCommitGapMs9031(lastSaveCostMs8497()), heapFloorFrac9218())"))
        assertTrue(c.contains("if (!force8652 && periodicHeldByHeapFloor9218()) { inc(\"CHECKPOINT_DEFERRED_HEAP_FLOOR_9218\"); return }"))
        assertTrue("the periodic gate sits before the snapshot is captured",
            c.indexOf("periodicHeldByHeapFloor9218()) { inc(") < c.indexOf("val encode = snapshotEncoder8386(periodic = true) ?: return"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 324. The heap's peaks and what the heavy jobs build and drop (9218)"))
    }
}
