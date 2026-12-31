package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.ReplayLaunches9999
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** V5.0.9999 (R635) — the launch replay's spikes, cleaned paths and kept launches are the same as before, without the boxing. */
class Aate9999ReplayLaunchesTest {
    @Test fun theSpikesAreTheSameOnEveryPrint() {
        val r = java.util.Random(11); var prints = 0
        repeat(5_000) {
            val n = r.nextInt(40)
            val p = DoubleArray(n) { when (r.nextInt(30)) { 0 -> 0.0; 1 -> Double.NaN; 2 -> Double.POSITIVE_INFINITY; 3 -> -1.0
                4 -> 1e-7 * (1 + r.nextInt(50)); else -> 1e-8 * (1.0 + r.nextGaussian() * 0.1) } }
            if (r.nextInt(5) == 0) for (k in 0 until n) p[k] = 1e-8 * (1 + r.nextInt(3))
            assertArrayEquals(LaunchReplay8744.spikes8748Before9999(p), LaunchReplay8744.spikes8748(p)); prints += n
        }
        assertTrue(prints > 50_000)
    }

    @Test fun aKeptLaunchReadsBackAsItWasReadWithTheRunsWalletNumbers() {
        val n = 5
        val t = longArrayOf(0, 900, 900, 4_000, 61_000); val p = doubleArrayOf(1e-8, 1.1e-8, 1.2e-8, 9e-9, 2e-8)
        val flags = byteArrayOf(3, 1, 0, 2, 3); val v = doubleArrayOf(0.1, 0.0, 0.3, 0.4, 0.5)
        val local = intArrayOf(0, 1, -1, 0, 2); val names = listOf("walletA", "walletB", "walletC")
        val bytes = ReplayLaunches9999.encode9999(n, t, p, flags, v, local, names)
        // the run already met walletB on an earlier launch: it keeps id 0, and A and C take the next ids in first-seen order
        val ids = hashMapOf("walletB" to 0); val runNames = mutableListOf("walletB")
        val l = ReplayLaunches9999.decode9999(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), "mint9999", 1_000L, ids, runNames, null, null)
        assertArrayEquals(t, l.t); assertArrayEquals(p, l.p, 0.0); assertArrayEquals(v, l.sol, 0.0)
        assertArrayEquals(booleanArrayOf(true, true, false, false, true), l.buy)
        assertArrayEquals(booleanArrayOf(true, false, false, true, true), l.live)
        assertArrayEquals(intArrayOf(1, 0, -1, 1, 2), l.wallet)
        assertEquals(listOf("walletB", "walletA", "walletC"), runNames)
        assertEquals("mint9999", l.mint); assertEquals(1_000L, l.bornMs)
    }

    @Test fun theReadKeepsUnchangedLaunchesAndReadsTheRest() {
        val hour = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchHour8628.kt").readText()
        val body = hour.substringAfter("internal fun forEachLaunch8756(").substringBefore("/** V5.0.9573 — one stored launch")
        assertTrue(body.contains("val kept = run9999.kept(mint, born, count9999, max9999, ids, walletNames, cross, rates9494)"))
        assertTrue(body.contains("db.rawQuery(SIGNATURE_SQL_9999, window)"))
        assertTrue(body.contains("ReplayLaunches9999.end(run9999)"))
        assertTrue("no boxed list per print", !body.contains("ArrayList<Long>()"))
        assertEquals("SELECT count(*),max(rowid) FROM trade WHERE m=? AND t BETWEEN ? AND ?",
            com.lifecyclebot.engine.truth.LaunchHour8628.SIGNATURE_SQL_9999)
    }
}
