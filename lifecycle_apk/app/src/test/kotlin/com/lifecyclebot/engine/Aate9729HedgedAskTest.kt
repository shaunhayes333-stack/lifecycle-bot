package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HedgedAsk9729
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9729 — one slow node no longer holds a buy's safety read back, and no answer is still no answer. */
class Aate9729HedgedAskTest {
    private fun ms(work: () -> Unit): Long { val t = System.nanoTime(); work(); return (System.nanoTime() - t) / 1_000_000 }

    @Test fun `a dead first node is passed after the hedge time`() {
        var got: String? = null
        val took = ms { got = HedgedAsk9729.first(listOf({ Thread.sleep(3_000); null }, { "second" }), 100, 5_000) }
        assertEquals("second", got)
        assertTrue("took $took ms", took < 1_500)
    }

    @Test fun `a first node that answers in time is the only one asked`() {
        val asked = AtomicInteger()
        assertEquals("a", HedgedAsk9729.first(listOf({ asked.incrementAndGet(); "a" }, { asked.incrementAndGet(); "b" }), 2_000, 5_000))
        assertEquals(1, asked.get())
    }

    @Test fun `a failing node is passed at once and a slow answer still counts`() {
        val took = ms {
            assertEquals("ok", HedgedAsk9729.first(listOf<() -> String?>({ error("down") }, { null }, { "ok" }), 4_000, 9_000))
        }
        assertTrue("took $took ms", took < 2_000)
        assertEquals("slow", HedgedAsk9729.first(listOf<() -> String?>({ Thread.sleep(300); "slow" }, { null }), 50, 5_000))
    }

    @Test fun `no node answering is no answer, within the cap`() {
        assertNull(HedgedAsk9729.first(listOf<() -> String?>({ null }, { null }), 50, 5_000))
        assertNull(HedgedAsk9729.first(emptyList<() -> String?>(), 50, 5_000))
        val took = ms { assertNull(HedgedAsk9729.first(listOf<() -> String?>({ Thread.sleep(3_000); "late" }), 50, 200)) }
        assertTrue("took $took ms", took < 1_500)
    }

    @Test fun `more questions than threads are all answered`() {
        val out = java.util.Collections.synchronizedList(ArrayList<Int?>())
        val ts = (1..40).map { n -> Thread { out.add(HedgedAsk9729.first(listOf({ Thread.sleep(30); null }, { Thread.sleep(30); n }), 10, 8_000)) }.apply { start() } }
        ts.forEach { it.join(10_000) }
        assertEquals((1..40).toList(), out.filterNotNull().sorted())
    }

    @Test fun `work beside the caller is ready when asked for, and a failure is null`() {
        val r = HedgedAsk9729.beside { Thread.sleep(100); 7 }
        val took = ms { Thread.sleep(150); assertEquals(7, r(2_000)) }
        assertTrue("took $took ms", took < 1_500)
        assertNull(HedgedAsk9729.beside<Int> { error("x") }(1_000))
        assertNull(HedgedAsk9729.beside { Thread.sleep(2_000); 1 }(50))
    }
}
