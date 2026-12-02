package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9215 — the launch-age head's policy lived only in memory, so every restart left it unable to score a launch until the
 * boot replay finished: live{scored} 455 in 5,490 s and 257 in 2,901 s, then 7 / 2 / 0 in sessions of 206 / 626 / 554 s.
 * The store now carries the policy's choices and the first live print of a process rebuilds it with one fit.
 */
class Aate9215RestartKeepsTheLaunchHeadTest {
    private val h = LaunchAge9073
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private fun synthetic(n: Int): List<LaunchAge9073.Row9073> {
        val rnd = java.util.Random(9215L)
        return (0 until n).map { i ->
            val sig = rnd.nextDouble()
            val x = DoubleArray(LaunchAge9073.FEATURES_9073.size) { Double.NaN }.also { it[0] = sig; it[1] = rnd.nextDouble() }
            val runs = sig > 0.6 || (sig > 0.3 && rnd.nextDouble() < 0.1)
            LaunchAge9073.Row9073("L$i", 1_800_000_000_000L + i * 120_000L, 20, x, booleanArrayOf(runs, runs),
                if (runs) doubleArrayOf(60.0, 60.0) else doubleArrayOf(-28.0, -33.0))
        }
    }

    @Test fun theRestoredPolicyIsThePolicyTheRunPublished() {
        val rows = synthetic(2_000)
        val p = h.fit9073(rows, 1_900_000_000_000L)
        assertNotNull(p)
        val spec = LaunchAge9073.Spec9215(p!!.stopIdx, p.q, h.target9172, p.atMs)
        val back = h.decodeSpec9215(h.encodeSpec9215(spec))!!
        val r = h.restore9215(rows.shuffled(java.util.Random(1L)), back, p.test, p.base)   // the store's row order does not matter
        assertNotNull(r)
        assertEquals(p.stopIdx, r!!.stopIdx); assertEquals(p.q, r.q, 0.0); assertEquals(p.atMs, r.atMs); assertEquals(p.newestBornMs, r.newestBornMs)
        assertEquals("the same pick threshold", p.theta, r.theta, 0.0)
        for (i in rows.indices step 37) assertEquals("row $i scores the same", p.model.predict(rows[i].x), r.model.predict(rows[i].x), 0.0)
        assertTrue("armed on the record that run proved", h.proves9073(r.test) == h.proves9073(p.test))
        assertNull(h.restore9215(emptyList(), back, p.test, p.base))
        assertNull("too few rows to fit", h.restore9215(rows.take(5), back, p.test, p.base))
    }

    @Test fun aStoreWithoutAPolicyRestoresNothing() {
        assertNull(h.decodeSpec9215(null)); assertNull(h.decodeSpec9215("")); assertNull(h.decodeSpec9215("1,0.95,DOUBLED"))
        assertNull("no such stop", h.decodeSpec9215("${LaunchAge9073.STOPS_9073.size},0.95,DOUBLED,1900000000000"))
        assertNull("no such share", h.decodeSpec9215("0,1.0,DOUBLED,1900000000000"))
        assertNull("no such target", h.decodeSpec9215("0,0.95,GUESSED,1900000000000"))
        assertNull(h.decodeSpec9215("0,0.95,DOUBLED,0"))
        val x = h.decodeSpec9215("1,0.9,BANKED,1900000000000")!!
        assertEquals(1, x.stopIdx); assertEquals(0.9, x.q, 0.0); assertEquals("BANKED", x.target.name); assertEquals(1_900_000_000_000L, x.atMs)
    }

    @Test fun theStoreCarriesItAndTheFirstLivePrintRestoresIt() {
        val la = src("engine/truth/LaunchAge9073.kt")
        assertTrue(la.contains("w.write(\"#\${forward.encode()}|\${forwardAll.encode()}\${headerSpec9215()}\\n\")"))
        assertTrue(la.contains("storedSpec9215 = decodeSpec9215(parts.getOrNull(2))"))
        assertTrue(la.contains("if (fresh.isNotEmpty() || unsaved9215) save()"))
        val print = la.substringAfter("fun onPrint9073(").substringBefore("fun evidence9073(")
        val warm = print.indexOf("if (policy == null) warm9215(recvMs)")
        assertTrue("before the buffer, so the first print of a process starts it", warm in 0 until print.indexOf("val s: Buf = bufs[mint] ?: run {"))
        assertTrue(print.contains("if (p == null) { noPolicy9215.incrementAndGet(); continue }"))
        assertTrue(print.contains("if (!scorable9215(solUsd, s.n)) continue"))
        val now = la.substringAfter("internal fun warmNow9215() {").substringBefore("\n    }\n")
        assertTrue(now.indexOf("if (policy != null) return") in 0 until now.indexOf("restore9215(rows, spec, storedTest9215, storedBase9215)"))
        assertTrue(now.contains("armed = proves9073(p.test) && !forwardLosing9073(forward)"))
        assertTrue(la.contains("priority = Thread.MIN_PRIORITY }.start()"))
        assertTrue(h.statusLine9073().contains("notScored9215{noPolicy=") && h.statusLine9073().contains("restoredMs9215="))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 321. A restart does not disarm the launch-age head (9215)"))
    }
}
