package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import com.lifecyclebot.engine.truth.CurveAnswerClaims9327
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs the actual ChainConfirm probation owner; provider, registry and scheduler boundaries are explicit. */
class Aate9327CurveAnswerClaimTest {
    private val mint = "11111111111111111111111111111111pump"
    private class Io : ChainConfirm8950.ProbationIo9327 {
        var now = 100_000L
        var gen = 1L
        var running = true
        var sol = 10.0
        var reads = 0
        var promotions = 0
        var requested = 0
        val probation = HashSet<String>()
        val watchlist = HashSet<String>()
        val immediate = ArrayDeque<Runnable>()
        val later = ArrayList<Pair<Long, Runnable>>()
        var submit: ((Runnable) -> Unit)? = null
        override fun generation() = gen
        override fun active(generation: Long) = running && generation == gen
        override fun pumpMint(mint: String) = true
        override fun needCurve(mint: String, nowMs: Long) { requested++ }
        override fun liquidity(mint: String): Double { reads++; return sol }
        override fun promote(mint: String): Boolean {
            promotions++
            return probation.remove(mint).also { if (it) watchlist.add(mint) }
        }
        override fun watched(mint: String) = mint in watchlist
        override fun execute(task: Runnable) { submit?.let { it(task); return }; immediate.addLast(task) }
        override fun schedule(task: Runnable, delayMs: Long) { later.add(delayMs to task) }
        override fun nowMs() = now
        fun drain() { while (immediate.isNotEmpty()) immediate.removeFirst().run() }
    }
    private lateinit var io: Io
    private lateinit var previous: ChainConfirm8950.ProbationIo9327
    private var previousCallback: ((CurveAnswerClaims9327.Dispatch) -> Unit)? = null

    @Before fun before() {
        previous = ChainConfirm8950.probationIo9327
        previousCallback = ChainConfirm8950.promoted9326
        ChainConfirm8950.resetForTest9326()
        io = Io().also { it.probation.add(mint) }
        ChainConfirm8950.probationIo9327 = io
        ChainConfirm8950.promoted9326 = null
    }
    @After fun after() {
        io.drain()
        ChainConfirm8950.resetForTest9326()
        ChainConfirm8950.probationIo9327 = previous
        ChainConfirm8950.promoted9326 = previousCallback
    }
    private fun ask() = ChainConfirm8950.probation8951(mint, io.now)
    private fun answer() { ChainConfirm8950.curveObserved9326(mint); io.drain() }
    private fun pending() = ChainConfirm8950.isPendingForTest9326(mint)
    private fun line() = ChainConfirm8950.probationLine9326()

    @Test fun missingCallbackKeepsTheAlreadyPromotedCoinRetryable() {
        ask(); io.drain()
        assertTrue(mint in io.watchlist)
        assertFalse(mint in io.probation)
        assertTrue(pending())
        assertTrue(line().contains("wakes=0"))
        val received = ArrayList<CurveAnswerClaims9327.Dispatch>()
        ChainConfirm8950.promoted9326 = { received.add(it) }
        answer()
        assertEquals(1, io.promotions)
        assertEquals(1, received.size)
        assertTrue(pending())
        assertTrue("launch is not completion", line().contains("wakes=0"))
        received.single().finish(true)
        assertFalse(pending())
        assertTrue(line().contains("wakes=1"))
    }

    @Test fun throwingOrDeclinedCallbackDoesNotSpendTheWakeCooldown() {
        ChainConfirm8950.promoted9326 = { throw IOException("no worker") }
        ask(); io.drain()
        assertTrue(pending())
        var delivered = 0
        ChainConfirm8950.promoted9326 = { delivered++; it.finish(false) }
        answer(); answer()
        assertEquals(2, delivered)
        assertEquals(1, io.promotions)
        assertTrue(line().contains("wakes=0"))
        ChainConfirm8950.promoted9326 = { delivered++; it.finish(true) }
        answer()
        assertEquals(3, delivered)
        assertFalse(pending())
        assertTrue(line().contains("wakes=1"))
    }

    @Test fun oldLastFallbackCannotExpireAReplacementAsk() {
        io.sol = 0.0
        ask(); io.drain()
        val oldLast = io.later.single { it.first == 30_000L }.second
        io.now += 30_001L
        ask()
        assertEquals(6, io.later.size)
        oldLast.run()
        assertTrue(pending())
        io.drain()
        assertTrue(pending())
        io.later.last().second.run()
        assertFalse("only its own final fallback expires the replacement", pending())
    }

    @Test fun duplicateAsksKeepTheOriginalFallbackClocksAndOneQueuedCheck() {
        io.sol = 0.0
        repeat(500) { ask() }
        assertEquals(500, io.requested)
        assertEquals(1, io.immediate.size)
        assertEquals(listOf(3_000L, 10_000L, 30_000L), io.later.map { it.first })
        io.drain()
        assertEquals(1, io.reads)
        assertTrue(pending())
    }

    @Test fun capacityIsAtomicAndOverflowKeepsItsRegistryAndProviderRequest() {
        io.sol = 0.0
        io.probation.clear()
        for (i in 0..ChainConfirm8950.PENDING_CAP_9326) {
            val coin = i.toString().padStart(32, '0') + "pump"
            io.probation.add(coin)
            ChainConfirm8950.probation8951(coin, io.now)
        }
        assertTrue(line(), line().contains("pending=4000"))
        assertTrue(line(), line().contains("full=1"))
        assertEquals(4_001, io.requested)
        assertEquals(4_000, io.immediate.size)
        assertEquals(12_000, io.later.size)
        assertEquals(4_001, io.probation.size)
        assertEquals(0, io.promotions)
    }

    @Test fun stoppedGenerationCannotPromoteAndOldFallbackCannotTouchRestart() {
        ask()
        val oldFallback = io.later.last().second
        io.running = false
        io.drain()
        assertEquals(0, io.promotions)
        assertFalse(pending())
        io.gen++
        io.running = true
        io.sol = 0.0
        ask()
        oldFallback.run()
        assertTrue(pending())
        io.drain()
        assertTrue(pending())
    }

    @Test fun enqueueThenThrowCancelsOnlyItsUnstartedCheckAndNextAnswerRetries() {
        io.submit = { task -> io.immediate.add(task); throw IOException("enqueue then fail") }
        ask()
        io.drain()
        assertEquals(0, io.reads)
        assertTrue(pending())
        io.submit = null
        ChainConfirm8950.promoted9326 = { it.finish(true) }
        answer()
        assertEquals(1, io.reads)
        assertEquals(1, io.promotions)
        assertFalse(pending())
    }

    @Test fun executeThenThrowDoesNotLoseTheRunningDispatch() {
        var received: CurveAnswerClaims9327.Dispatch? = null
        ChainConfirm8950.promoted9326 = { received = it }
        io.submit = { task -> task.run(); throw IOException("after execution") }
        ask()
        assertTrue(received!!.current())
        assertTrue(pending())
        received!!.finish(false)
        io.submit = null
        ChainConfirm8950.promoted9326 = { it.finish(true) }
        answer()
        assertEquals(1, io.promotions)
        assertFalse(pending())
    }

    @Test fun unknownZeroNegativeAndNonfiniteLiquidityNeverPromote() {
        io.sol = Double.NaN
        ask(); io.drain()
        for (bad in listOf(0.0, -1.0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            io.sol = bad
            answer()
        }
        assertEquals(0, io.promotions)
        assertTrue(pending())
        io.later.last().second.run()
        assertFalse(pending())
    }

    @Test fun aCoinAlreadyPromotedByAnotherSourceStillUsesProtectedServiceHandoff() {
        io.probation.clear()
        io.watchlist.add(mint)
        var received = 0
        ChainConfirm8950.promoted9326 = { received++; it.finish(true) }
        ask(); io.drain()
        assertEquals(1, received)
        assertFalse(pending())
    }

    @Test fun suppressedChecksNeverExtendTheLastCompletedWakeTime() {
        ChainConfirm8950.promoted9326 = { it.finish(true) }
        ask(); io.drain()
        assertTrue(line().contains("wakes=1"))
        io.now += 1L
        ask(); io.drain()
        assertTrue(pending())
        io.now += 30_000L
        answer()
        assertTrue(pending())
        io.now = 160_000L
        answer()
        assertFalse(pending())
        assertTrue(line().contains("wakes=2"))
    }

    @Test fun queueOwnerPreservesExactClaimAcrossReplacementAndConcurrentCapacity() {
        val owner = CurveAnswerClaims9327(8, 60_000L, 30_000L) { io.now }
        val old = owner.offer("mint", io.now, 1L)!!.ask
        val check = owner.claimCheck(old)!!
        assertTrue(check.start())
        assertFalse(check.cancelQueued())
        assertNull(owner.claimCheck(old))
        owner.releaseCheck(check)
        io.now += 30_001L
        val replacement = owner.offer("mint", io.now, 1L)!!.ask
        owner.expire(old)
        assertTrue(owner.current(replacement))
        owner.markPromoted(replacement)
        val dispatch = owner.dispatch(replacement)!!
        owner.offer("new-generation", io.now, 2L)
        dispatch.finish(true)
        assertEquals(0L, owner.counts().second)
        assertFalse(dispatch.current())
        assertNull(owner.offer("old-generation", io.now, 1L))
        owner.clear()
        val start = CountDownLatch(1)
        val finished = CountDownLatch(40)
        val workers = (0 until 40).map { n -> Thread {
            try { start.await(); owner.offer("mint$n", io.now, 3L) } finally { finished.countDown() }
        }.also { it.start() } }
        start.countDown()
        assertTrue(finished.await(2, TimeUnit.SECONDS))
        workers.forEach { it.join(2_000L); assertFalse(it.isAlive) }
        assertEquals(8, owner.counts().first)
        assertEquals(32L, owner.counts().third)
    }

    @Test fun serviceKeepsOriginalGenerationAndAcknowledgesOnlyTheActualPass() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val dispatch = source.substringAfter("private fun dispatchCurveAnswer9327(").substringBefore("private fun dispatchHeardNudge9321(")
        assertTrue(dispatch.contains("BotRuntimeController.isLiveGeneration(dispatch.generation)"))
        assertTrue(dispatch.contains("job.invokeOnCompletion { if (!handedToPromotion.get()) dispatch.finish(false) }"))
        assertTrue(dispatch.contains("curveAnswer9327 = dispatch"))
        val fast = source.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688(")
        assertTrue(fast.contains("generation9054 != curveAnswer9327.generation"))
        assertTrue(fast.contains("onFinished = { heardNudge9321?.finish9321(it); curveAnswer9327?.finish(it) }"))
        assertTrue(fast.contains("if (!scheduled9321) { abandoned9645(); curveAnswer9327?.finish(false) }"))
        val abandoned = fast.substringAfter("fun abandoned9645() {").substringBefore("}")
        assertTrue(abandoned.contains("heardNudge9321?.claim?.releaseNoSlot9644()"))
        assertTrue(abandoned.contains("cross9645?.release()"))
    }
}
