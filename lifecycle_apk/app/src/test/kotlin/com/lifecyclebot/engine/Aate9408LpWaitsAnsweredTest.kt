package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PumpFunCoin9032 as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9408 — a pump curve found by the pool reader proves origin; no "unreadable" while origin is open; an unlocked own read refuses. */
class Aate9408LpWaitsAnsweredTest {
    @Test fun theOwnCurve() {
        val pump = com.lifecyclebot.network.SolanaSwapEvidence8506.PUMP
        val curve = com.lifecyclebot.network.PumpCurveKeys7269.curveKeyAny9399("7cYdXANsKJRJgE5JtLgVTvf7jhwYzJNBHX1DFetSQEr4")
        assertTrue(curve != null)
        assertTrue("NETs: its pool was its own curve", P.ownCurve9408(curve!!, pump, curve))
        assertFalse("another program at that address", P.ownCurve9408(curve, "675kPX9MHTjS2zt1qfr1NYHuzeLXfQM9H24wFSUt1Mp8", curve))
        assertFalse("another address", P.ownCurve9408("5MU6WG6TaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaA", pump, curve))
        assertFalse(P.ownCurve9408(curve, pump, null))
        assertEquals(null, com.lifecyclebot.engine.truth.PoolLock8895.unlockedRead9408("NoSuchMint", "NoSuchPool"))
    }

    @Test fun theWiring() {
        val l = File("src/main/kotlin/com/lifecyclebot/engine/LiquidityOwnership8522.kt").readText()
        assertTrue(l.indexOf("PumpFunCoin9032.proofOpen9352(mint9032, nowMs)") in 1 until l.indexOf("return Result(Status.BLOCKED, \"LP_UNREADABLE_FOR_POOL\""))
        assertTrue(l.contains("val unlocked9408 = com.lifecyclebot.engine.truth.PoolLock8895.unlockedRead9408("))
        val pl = File("src/main/kotlin/com/lifecyclebot/engine/truth/PoolLock8895.kt").readText()
        assertTrue(pl.contains("PumpFunCoin9032.curveSeenByPoolRead9408(mint, pool, owner)"))
        assertTrue(pl.contains("queueDropped9408.incrementAndGet()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9408."))
    }

    @Test fun reportsAndDecisionReadsKeepDistinctQueuePriorityAndExactOwnership() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/PoolLock8895.kt").readText()
        assertTrue(source.contains("requestRead9408(mint, it, nowMs, reportOnly = true)"))
        assertTrue(source.contains("requestRead9408(mint, pool, nowMs, reportOnly = false)"))
        val request = source.substringAfter("private fun requestRead9408(").substringBefore("private class LockRead9408")
        assertTrue(request.contains("synchronized(inFlight)"))
        assertTrue(request.indexOf("pending.mint == m && pending.reportOnly") in 0 until request.indexOf("if (!askable(m, p, nowMs))"))
        assertTrue(request.contains("if (queue.remove(pending)) queue.offer(pending)"))
        val executor = source.substringAfter("private val exec:").substringBefore("private val http:")
        assertTrue(executor.contains("if ((e as LockRead9408).reportOnly) super.offerLast(e) else super.offerFirst(e)"))
        assertTrue(executor.indexOf("if (!read.reportOnly)") in 0 until executor.indexOf("queue.pollLast()"))
        assertTrue(source.contains("inFlight.remove(pool, this)"))
    }
}
