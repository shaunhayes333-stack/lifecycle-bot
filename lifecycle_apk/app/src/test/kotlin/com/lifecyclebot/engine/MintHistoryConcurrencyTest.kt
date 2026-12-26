package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136.MintMemos8153
import com.lifecyclebot.engine.truth.ExecTrace9087
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test

class MintHistoryConcurrencyTest {
    @Test fun multipleModesVersionsAndPrefixTwins() {
        val m = MintMemos8153<Int>()
        val keys = listOf("LIVE|Ab|L|1", "PAPER|OUTSIDE|Ab|L|1",
            "LIVE|paper=false|shadow=false|basis=N|Ab|L|2")
        keys.forEach { m["Ab", it] = 1 }
        m["Ab", keys.first()] = 2
        m["Abc", "LIVE|Abc|L|1"] = 3
        m["ab", "LIVE|ab|L|1"] = 4
        assertEquals(5, m.size)
        assertEquals(2, m["Ab", keys.first()])
        m.invalidate("Ab")
        keys.forEach { assertNull(m["Ab", it]) }
        assertEquals(2, m.size)
        assertEquals(3, m["Abc", "LIVE|Abc|L|1"])
        m.trim { it <= 3 }
        assertEquals(1, m.size)
        assertEquals(4, m["ab", "LIVE|ab|L|1"])
    }

    @Test fun retiringABucketCannotLoseAConcurrentWrite() {
        val m = MintMemos8153<Int>()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0..3).map { i -> pool.submit {
                for (n in 1..300) {
                    val mint = if (i < 2) "Aa" else "BB" // identical Java string hashes
                    m[mint, "LIVE|" + mint + "|L|" + i] = n
                    if (n % 3 == 0) m.invalidate(mint)
                    if (n % 7 == 0) m.trim { it < n }
                }
                m["X", "LIVE|X|L|" + i] = 400
            } }
            tasks.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(4, m.size)
            for (i in 0..3) assertEquals(400, m["X", "LIVE|X|L|" + i])
        } finally { pool.shutdownNow() }
    }

    @Test fun failedAndUnavailableRestoresRemainRetryable() {
        val ready = AtomicBoolean()
        ExecTrace9087.restoreOnce9087(ready) { false }
        assertFalse(ready.get())
        try { ExecTrace9087.restoreOnce9087(ready) { throw java.io.IOException() } }
        catch (_: java.io.IOException) {}
        assertFalse(ready.get())
        ExecTrace9087.restoreOnce9087(ready) { true }
        assertTrue(ready.get())
        ExecTrace9087.restoreOnce9087(ready) { error("read twice") }
    }

    @Test fun secondReaderObservesCompletedMerge() {
        val ready = AtomicBoolean()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val rows = arrayListOf<String>()
        try {
            val first = pool.submit {
                ExecTrace9087.restoreOnce9087(ready) {
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    rows.add("merged")
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse(ready.get())
            val second = pool.submit<String> {
                ExecTrace9087.restoreOnce9087(ready) { error("duplicate merge") }
                rows.single()
            }
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            assertEquals("merged", second.get(5, TimeUnit.SECONDS))
        } finally { release.countDown(); pool.shutdownNow() }
    }
}
