package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdCurve9765
import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.NativeTrees9765
import com.lifecyclebot.engine.truth.TreeRanker8737
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.util.Random

/** V5.0.9765 — owner, 27 Dec 2026: "find more processes we can flip to rust test and prove while continuing the process". */
class Aate9765NativeProcessTest {
    @Before fun load() {
        EdCurve9765.resetForTest(); NativeTrees9765.resetForTest()
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
    }
    @After fun reset() { EdCurve9765.resetForTest(); NativeTrees9765.resetForTest() }

    private fun le(v: BigInteger, sign: Boolean = false): ByteArray {
        val out = ByteArray(32); val b = v.toByteArray().reversedArray()
        for (i in 0 until minOf(32, b.size)) out[i] = b[i]
        if (sign) out[31] = (out[31].toInt() or 0x80).toByte()
        return out
    }

    @Test fun everyKeyIsAWalletOrAProgramAddressExactlyAsBefore() {
        val r = Random(25519); val p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        var on = 0
        repeat(20_000) { val k = ByteArray(32).also(r::nextBytes); val want = EdCurve9765.reference(k); if (want) on++
            assertEquals(k.joinToString("") { "%02x".format(it) }, want, EdCurve9765.native(k)) }
        assertTrue("both answers occur ($on)", on in 5_000..15_000)
        // the edges: around 0, around p, around 2^255 and around every 51-bit limb border, with and without the sign bit
        val edges = listOf(BigInteger.ZERO, p, BigInteger.ONE.shiftLeft(255)) + (1..4).map { BigInteger.ONE.shiftLeft(51 * it) } + (1..3).map { BigInteger.ONE.shiftLeft(64 * it) }
        for (e in edges) for (d in -40L..40L) { val v = e.add(BigInteger.valueOf(d)); if (v.signum() < 0 || v.bitLength() > 255) continue
            for (s in listOf(false, true)) assertEquals("$v", EdCurve9765.reference(le(v, s)), EdCurve9765.native(le(v, s))) }
    }

    @Test fun derivedAddressesAreTheOnesTheChainUses() {
        val K = com.lifecyclebot.network.PumpCurveKeys7269
        val pump = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
        repeat(EdCurve9765.PROVE_N + 50) { assertEquals("4wTV1YmiEkRvAtNtsSGPtUrqRYQMe5SKy2uB4Jjaxnjf", K.findProgramAddress7392(listOf("global".toByteArray()), pump)) }
        assertEquals("Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1", K.findProgramAddress7392(listOf("__event_authority".toByteArray()), pump))
        assertTrue(EdCurve9765.line(), EdCurve9765.line().contains("{RUST ") && EdCurve9765.line().contains("mismatches=0"))
    }

    private fun data(n: Int, nf: Int, r: Random): Triple<List<DoubleArray>, List<Double>, List<Double>> {
        val xs = List(n) { DoubleArray(nf) { f -> if (r.nextInt(7) == 0) Double.NaN else if (f % 5 == 0) r.nextInt(4).toDouble() else r.nextGaussian() } }
        val ys = xs.map { x -> (if (x[1] > 0.3) 40.0 else -12.0) + (if (x[2].isNaN()) 9.0 else 0.0) + r.nextGaussian() * 25 }
        return Triple(xs, ys, List(n) { 0.2 + r.nextDouble() * 2 })
    }

    @Test fun theRustGrowsTheSameTreesToTheLastBit() {
        val r = Random(8737)
        repeat(12) { round ->
            val n = 90 + r.nextInt(1_500); val nf = 3 + r.nextInt(40); val (xs, ys, ws) = data(n, nf, r)
            val bins = Array(n) { i -> IntArray(nf) { f -> val v = xs[i][f]; if (!v.isFinite()) 32 else ((v + 4) * 4).toInt().coerceIn(0, 31) } }
            val w = ws.toDoubleArray(); val y = ys.toDoubleArray()
            val fit = requireNotNull(NativeTrees9765.open(bins, w, 32, 4, 40.0, 1.0, 0.05))
            repeat(6) {
                val rows = (0 until n).filter { r.nextInt(5) != 0 }.toIntArray(); val feats = (0 until nf).filter { r.nextInt(4) != 0 }.toIntArray()
                val ref = TreeRanker8737.growForTest9765(bins, y, w, rows, feats)
                assertTrue("round $round", NativeTrees9765.identical(requireNotNull(fit.tree(y, rows, feats)), ref))
                for (i in y.indices) y[i] -= ref.eval(bins[i])
            }
        }
    }

    @Test fun aWholeFitIsTheSameFit() {
        val (xs, ys, ws) = data(1_200, 30, Random(1))
        val rust = TreeRanker8737.train8737(xs, ys, ws, 0L, trees = 40, rowFrac = 0.8, colFrac = 0.5)
        assertTrue(NativeTrees9765.line(), NativeTrees9765.line().contains("grown=40 compared=10 mismatches=0"))
        val probe = data(300, 30, Random(2)).first
        val slow = xs.let { TreeRanker8737.withoutNativeForTest9765 { TreeRanker8737.train8737(it, ys, ws, 0L, trees = 40, rowFrac = 0.8, colFrac = 0.5) } }
        for (x in probe) assertEquals(java.lang.Double.doubleToLongBits(slow.predict(x)), java.lang.Double.doubleToLongBits(rust.predict(x)))
    }

    private val client = com.lifecyclebot.collective.TursoClient("libsql://x", "t")
    private fun cell(v: Any?): String = when (v) {
        null -> "{\"type\":\"null\"}"
        is Long -> "{\"type\":\"integer\",\"value\":\"$v\"}"
        is Double -> "{\"type\":\"float\",\"value\":$v}"
        else -> "{\"type\":\"text\",\"value\":${org.json.JSONObject.quote(v.toString())}}"
    }
    private fun answer(cols: List<String>, rows: List<List<Any?>>) = "{\"baton\":null,\"base_url\":null,\"results\":[{\"type\":\"ok\",\"response\":{\"type\":\"execute\",\"result\":{" +
        "\"cols\":[${cols.joinToString(",") { "{\"name\":\"$it\",\"decltype\":\"REAL\"}" }}],\"rows\":[${rows.joinToString(",") { r -> r.joinToString(",", "[", "]") { cell(it) } }}]," +
        "\"affected_row_count\":3,\"last_insert_rowid\":\"77\",\"replication_index\":\"1\",\"rows_read\":9,\"query_duration_ms\":0.21}}},{\"type\":\"ok\",\"response\":{\"type\":\"close\"}}]}"
    private fun page(n: Int, r: Random): List<List<Any?>> = List(n) { i -> listOf("TAIL|P|coin$i", (r.nextInt(90)).toLong(), r.nextGaussian() * 900, r.nextDouble() * 1e7, r.nextInt(9).toLong(), 0.0, 1.0e-7 * i, 1_798_000_000_000L + i) }
    private val pageCols = listOf("k", "n", "s", "ss", "w", "r", "b", "updated_ms")

    @Test fun aSharedAnswerIsReadAsTheJsonParserReadsIt() {
        val r = Random(4)
        val odd = listOf(listOf("plain", 1L, -0.0, null, "caf\u00e9 \ud83d\ude80", 5e-324), listOf("a \"quote\" and \\ and \n", Long.MAX_VALUE, 1.7976931348623157E308, "", "{\"x\":[1,2]}", 0.1 + 0.2), listOf("", Long.MIN_VALUE, 1.0 / 3, " ", null, 123456789.123456789))
        for ((cols, rows) in listOf(listOf("a", "b", "c", "d", "e", "f") to odd, pageCols to page(700, r), pageCols to emptyList())) {
            val bytes = answer(cols, rows).toByteArray()
            val ref = client.parseSingleResponse(String(bytes), true)
            val got = requireNotNull(com.lifecyclebot.engine.truth.NativeRows9765.native(bytes))
            assertTrue(ref.success); assertEquals(ref.rows, got.maps()); assertEquals(ref.rowsAffected, got.affected); assertEquals(ref.lastInsertId, got.lastId)
            assertEquals(ref, client.parseRowsAnswer9765(bytes, false))
        }
        assertTrue(com.lifecyclebot.engine.truth.NativeRows9765.line().contains("compared=3 otherShape=0 mismatches=0"))
        val p = requireNotNull(client.parseRowsAnswer9765(answer(pageCols, page(50, Random(9))).toByteArray(), true).packed9765)
        val want = page(50, Random(9))
        com.lifecyclebot.engine.truth.HiveEdge8000.packedPage9765(p).forEachIndexed { i, (k, v) -> assertEquals(want[i][0], k); for (j in 0 until 6) assertEquals((want[i][j + 1] as Number).toDouble(), v[j], 0.0) }
    }

    @Test fun aBrokenAnswerIsNeverReadAsRows() {
        val whole = answer(pageCols, page(3, Random(5))); val R = com.lifecyclebot.engine.truth.NativeRows9765
        for (cut in 0 until whole.length) assertNull("cut at $cut", R.native(whole.substring(0, cut).toByteArray()))
        for (bad in listOf("{\"results\":[{\"type\":\"error\",\"error\":{\"message\":\"SQL\"}}]}", "{\"results\":[]}", "[]", "null", whole.replace("\"rows\"", "\"rowz\""), whole.replaceFirst("\"value\":\"", "\"value\":\"x"), whole + "}"))
            if (bad != whole && !bad.contains("\"value\":\"xTAIL")) assertNull(bad.take(60), R.native(bad.toByteArray()))
        assertEquals("SQL", client.parseRowsAnswer9765("{\"results\":[{\"type\":\"error\",\"error\":{\"message\":\"SQL\"}}]}".toByteArray(), true).error)
        val r = Random(6); val b = whole.toByteArray()   // any changed byte: read the same as the reference, or not read
        repeat(6_000) { val c = b.copyOf(); c[r.nextInt(c.size)] = (32 + r.nextInt(95)).toByte()
            val got = R.native(c) ?: return@repeat
            val ref = client.parseSingleResponse(String(c), true)
            if (ref.success) assertEquals(String(c), ref.rows, got.maps()) }
    }

    @Test fun theCompileIsAskedOnlyWhenNothingIsAtStake() {
        assertTrue(CompiledAhead9765.mayAsk(30, true, 0, 0, false))
        assertFalse("not charging", CompiledAhead9765.mayAsk(30, false, 0, 0, false))
        assertFalse("a live position is open", CompiledAhead9765.mayAsk(30, true, 1, 0, false))
        assertFalse("three tries", CompiledAhead9765.mayAsk(30, true, 0, 3, false))
        assertFalse("Android 14 and later compile by themselves", CompiledAhead9765.mayAsk(35, true, 0, 0, false))
        assertFalse(CompiledAhead9765.mayAsk(30, true, 0, 0, true))
        val rule = Regex("^(H?S?P?)L[A-Za-z0-9_/$*]+;(->\\*\\*\\(\\*\\*\\)\\*\\*)?$")
        val lines = File("src/main/baseline-prof.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size > 10); for (l in lines) assertTrue(l, rule.matches(l))
        for (pkg in listOf("engine/truth", "engine/cortex", "network", "v3", "data")) assertTrue(pkg, lines.any { it.contains("com/lifecyclebot/$pkg/") })
    }
}
