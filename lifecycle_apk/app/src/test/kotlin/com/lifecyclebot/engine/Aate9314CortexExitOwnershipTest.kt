package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.cortex.CortexExit7897
import com.lifecyclebot.engine.cortex.CortexVoters7885
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Executes the actual exit owner and its single-thread queue. Voter leaves are
 * deterministic and latch-controlled; the real registry read/fusion still runs
 * in Android unit tests. Already-loaded learning and a future persistence clock
 * keep these ownership tests independent of storage, prices and network calls.
 */
class Aate9314CortexExitOwnershipTest {
    companion object {
        private const val NOW = 1_000_000L
        private val identities = AtomicLong()
    }

    private fun field(owner: Any, name: String) =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun map(owner: Any, name: String): MutableMap<Any, Any> =
        field(owner, name).get(owner) as MutableMap<Any, Any>

    private inner class Fixture : AutoCloseable {
        val owner = CortexExit7897
        private val pool = field(owner, "sampler8567").get(owner) as ThreadPoolExecutor
        private val voterPool = field(CortexVoters7885, "refreshPool8187").get(CortexVoters7885) as ThreadPoolExecutor
        private val priorMode = RuntimeModeAuthority.current()
        private val loop = Job()
        private val priorFields: Map<String, Any?>
        private val ownerMaps: Map<String, Map<Any, Any>>
        private val voterMaps: Map<String, Map<Any, Any>>
        private val priorOrder: Any?
        private val priorOrderAt: Any?
        @Suppress("UNCHECKED_CAST")
        private val voters = CortexVoters7885.ALL as MutableList<CortexVoters7885.Voter>
        private val originals = voters.toList()
        private val releases = ArrayList<CountDownLatch>()
        val workerReads = AtomicInteger()
        @Volatile var beforeVoter: (() -> Unit)? = null
        val mint = "9314-full-mint-shared-prefix-${identities.incrementAndGet()}-A"
        val first = Position(positionId = "LIVE:$mint:A", entryTime = NOW - 100_000L,
            qtyToken = 100.0, entryPrice = 1.0, isPaperPosition = false,
            tradingMode = "MOONSHOT", partialSoldPct = 10.0)
        val token = TokenState(mint).apply {
            position = first
            lastPrice = 1.37
            lastPriceUpdate = NOW
        }

        init {
            drain()
            priorFields = listOf("loaded", "dirty8091", "lastPersistMs8091")
                .associateWith { field(owner, it).get(owner) }
            ownerMaps = listOf("latest", "pending", "lastSample", "holdVetoSince", "counters")
                .associateWith { LinkedHashMap(map(owner, it)) }
            voterMaps = listOf("readMs", "slowSkips", "voterCache8187", "refreshQueued8291", "refreshJobs8291")
                .associateWith { LinkedHashMap(map(CortexVoters7885, it)) }
            priorOrder = field(CortexVoters7885, "readOrderCache8291").get(CortexVoters7885)
            priorOrderAt = field(CortexVoters7885, "readOrderAtMs8291").get(CortexVoters7885)
            ownerMaps.keys.forEach { map(owner, it).clear() }
            voterMaps.keys.forEach { map(CortexVoters7885, it).clear() }
            field(owner, "loaded").set(owner, true)
            field(owner, "dirty8091").set(owner, false)
            field(owner, "lastPersistMs8091").set(owner, Long.MAX_VALUE)
            field(CortexVoters7885, "readOrderCache8291").set(CortexVoters7885, IntArray(voters.size) { it })
            field(CortexVoters7885, "readOrderAtMs8291").set(CortexVoters7885, System.currentTimeMillis())
            originals.forEachIndexed { index, voter ->
                voters[index] = CortexVoters7885.Voter(voter.id, voter.family, voter.edges, voter.evidence) { _, _, _ ->
                    if (index == 0 && Thread.currentThread().name == "AATE-CortexExit-8567") {
                        workerReads.incrementAndGet()
                        beforeVoter?.invoke()
                    }
                    7.0
                }
            }
            BotRuntimeController.resetForTests()
            start(paper = false)
        }

        fun start(paper: Boolean): Long {
            val generation = BotRuntimeController.beginStart(paperMode = paper, enabledTraders = "MEME")
            BotRuntimeController.registerJob(generation, "botLoop", loop)
            BotRuntimeController.publishRunning(generation)
            RuntimeModeAuthority.publishRuntimeStart(paperMode = paper, autoTrade = true)
            return generation
        }

        fun stop() { BotRuntimeController.beginStopping("9314_TEST") }

        fun restart(): Long {
            BotRuntimeController.publishStopped(source = "9314_TEST_RESTART")
            return start(paper = false)
        }

        fun replacement() = first.copy(positionId = "LIVE:$mint:B", entryTime = NOW + 100L,
            qtyToken = 200.0, entryPrice = 1.50, tradingMode = "QUALITY", partialSoldPct = 0.0)

        fun observe(pnl: Double = 37.0, peak: Double = 60.0, at: Long = NOW, ts: TokenState = token) {
            owner.observe(ts, pnl, peak, at)
        }

        fun rows(): List<CortexExit7897.Read> = map(owner, "pending").values.map { it as CortexExit7897.Read }

        fun fresh(ts: TokenState = token, at: Long = NOW + 300L): CortexExit7897.Read? =
            owner.javaClass.getDeclaredMethod("freshRead", TokenState::class.java, java.lang.Long.TYPE)
                .apply { isAccessible = true }.invoke(owner, ts, at) as CortexExit7897.Read?

        fun pendingRoundTrip(): org.json.JSONArray {
            val encoded = owner.javaClass.getDeclaredMethod("encodePending7960")
                .apply { isAccessible = true }.invoke(owner) as org.json.JSONArray
            for (name in listOf("pending", "latest", "lastSample")) map(owner, name).clear()
            owner.javaClass.getDeclaredMethod("decodePending7960", org.json.JSONArray::class.java, java.lang.Long.TYPE)
                .apply { isAccessible = true }.invoke(owner, encoded, NOW + 300L)
            return encoded
        }

        fun noPublication() {
            assertTrue("no pending row may be published", rows().isEmpty())
            assertTrue("no current read may be published", map(owner, "latest").isEmpty())
            assertTrue("a rejected sample must not spend cadence", map(owner, "lastSample").isEmpty())
        }

        fun noRead() {
            assertTrue(rows().isEmpty())
            assertTrue(map(owner, "latest").isEmpty())
        }

        fun cadenceEntries() = map(owner, "lastSample").size

        fun drain() {
            pool.submit {}.get(10, TimeUnit.SECONDS)
            voterPool.submit {}.get(10, TimeUnit.SECONDS)
            assertTrue("finished work must release its own queue claim",
                (field(owner, "sampling8567").get(owner) as Set<*>).isEmpty())
        }

        fun blockedQueue(action: () -> Unit) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1).also { releases.add(it) }
            pool.execute {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS)) { "test queue was never released" }
            }
            assertTrue("the real single-thread queue must be blocked", entered.await(10, TimeUnit.SECONDS))
            try { action() } finally { release.countDown() }
            drain()
        }

        fun blockedVoter(action: () -> Unit) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1).also { releases.add(it) }
            val once = AtomicBoolean()
            beforeVoter = {
                if (once.compareAndSet(false, true)) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS)) { "test voter was never released" }
                }
            }
            observe()
            try {
                assertTrue("the actual worker must enter its voter read", entered.await(10, TimeUnit.SECONDS))
                action()
            } finally { release.countDown() }
            drain()
            beforeVoter = null
        }

        /** Wait for the exact production monitor, not a guessed time after the voter. */
        fun blockedBeforeFusion(action: () -> Unit) {
            // Android's test compile classpath omits java.management, while these
            // local unit tests execute on the host JVM. Resolve only its public
            // management APIs; unavailable support must fail this test, not skip it.
            val bean = Class.forName("java.lang.management.ManagementFactory")
                .getMethod("getThreadMXBean").invoke(null)
            val getThreadInfo = Class.forName("java.lang.management.ThreadMXBean")
                .getMethod("getThreadInfo", java.lang.Long.TYPE)
            val threadInfo = Class.forName("java.lang.management.ThreadInfo")
            val getLockOwnerId = threadInfo.getMethod("getLockOwnerId")
            val getLockInfo = threadInfo.getMethod("getLockInfo")
            val getMonitorIdentity = Class.forName("java.lang.management.LockInfo")
                .getMethod("getIdentityHashCode")
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1).also { releases.add(it) }
            val worker = AtomicReference<Thread>()
            val once = AtomicBoolean()
            beforeVoter = {
                if (once.compareAndSet(false, true)) {
                    worker.set(Thread.currentThread())
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
            }
            try {
                synchronized(owner) {
                    observe()
                    assertTrue(entered.await(10, TimeUnit.SECONDS))
                    release.countDown()
                    val thread = worker.get()
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10L)
                    var reachedOwner = false
                    while (System.nanoTime() < deadline) {
                        if (thread.state == Thread.State.BLOCKED) {
                            val info = getThreadInfo.invoke(bean, thread.id)
                            val monitor = info?.let { getLockInfo.invoke(it) }
                            if (info != null && getLockOwnerId.invoke(info) == Thread.currentThread().id &&
                                monitor != null && getMonitorIdentity.invoke(monitor) == System.identityHashCode(owner)) {
                                reachedOwner = true
                                break
                            }
                        }
                        Thread.yield()
                    }
                    assertTrue("the sampler must wait on its actual fusion monitor", reachedOwner)
                    action()
                }
            } finally { release.countDown() }
            drain()
            beforeVoter = null
        }

        /** Force the real registry read to throw outside individual-voter abstention handling. */
        fun failingRegistry(action: () -> Unit) {
            @Suppress("UNCHECKED_CAST")
            val registry = voters as MutableList<Any?>
            val saved = registry[1]
            registry[1] = null
            try { action() } finally { registry[1] = saved }
        }

        override fun close() {
            releases.forEach { it.countDown() }
            beforeVoter = null
            drain()
            originals.forEachIndexed { index, voter -> voters[index] = voter }
            voterMaps.forEach { (name, saved) -> map(CortexVoters7885, name).apply { clear(); putAll(saved) } }
            field(CortexVoters7885, "readOrderCache8291").set(CortexVoters7885, priorOrder)
            field(CortexVoters7885, "readOrderAtMs8291").set(CortexVoters7885, priorOrderAt)
            ownerMaps.forEach { (name, saved) -> map(owner, name).apply { clear(); putAll(saved) } }
            priorFields.forEach { (name, value) -> field(owner, name).set(owner, value) }
            loop.cancel()
            BotRuntimeController.resetForTests()
            RuntimeModeAuthority.publishRuntimeStart(priorMode.authority == RuntimeModeAuthority.Mode.PAPER, priorMode.autoTrade)
        }
    }

    private fun genuineReplacement(f: Fixture) {
        val read = f.rows().single()
        assertEquals(f.token.position.positionId, read.positionId)
        assertEquals(f.mint, read.mint)
        assertEquals("QUALITY", read.lane)
        assertEquals(NOW + 200L, read.atMs)
        assertEquals(-8.666666666666668, read.raws[0], 0.0)
        assertEquals(0.0, read.raws[1], 0.0)
        assertEquals(8.666666666666668, read.raws[2], 0.0)
        assertEquals(100.0 / 60_000.0, read.raws[3], 0.0)
        assertEquals(0.0, read.raws[4], 0.0)
        assertSame("the active lot receives only its own read", read, f.fresh())
    }

    @Test fun queuedReentryCannotPublishOldNumbersOrSuppressTheGenuineNewSample() {
        Fixture().use { f ->
            f.blockedQueue {
                f.observe()
                f.token.position = f.replacement()
                f.observe(pnl = -8.666666666666668, peak = 0.0, at = NOW + 200L)
            }
            genuineReplacement(f)
            assertEquals("the rejected lot must not reach expensive voters", 1, f.workerReads.get())
        }
    }

    @Test fun queuedCloseDoesNotReadOrSpendCadence() {
        Fixture().use { f ->
            f.blockedQueue { f.observe(); f.token.position = f.first.copy(qtyToken = 0.0, partialSoldPct = 100.0) }
            f.noPublication()
            assertEquals(0, f.workerReads.get())
            assertNull(f.fresh())
        }
    }

    @Test fun queuedStopDoesNotReadOrSpendCadence() {
        Fixture().use { f ->
            f.blockedQueue { f.observe(); f.stop() }
            f.noPublication()
            assertEquals(0, f.workerReads.get())
        }
    }

    @Test fun newGenerationCanSampleTheSameLotWithoutWaitingForTheOldGeneration() {
        Fixture().use { f ->
            val originalGeneration = BotRuntimeController.currentGeneration()
            f.blockedQueue {
                f.observe()
                assertTrue(f.restart() > originalGeneration)
                f.observe(pnl = -4.0, peak = 60.0, at = NOW + 200L)
            }
            val read = f.rows().single()
            assertEquals(NOW + 200L, read.atMs)
            assertEquals(-4.0, read.raws[0], 0.0)
            assertEquals(1, f.workerReads.get())
            assertSame(read, f.fresh())
        }
    }

    @Test fun queuedAuthorityModeChangeRejectsTheOldModeAndAdmitsTheCurrentPosition() {
        Fixture().use { f ->
            f.blockedQueue {
                f.observe()
                RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = true)
                f.token.position = f.first.copy(isPaperPosition = true)
                f.observe(pnl = -4.0, peak = 60.0, at = NOW + 200L)
            }
            val read = f.rows().single()
            assertEquals(NOW + 200L, read.atMs)
            assertEquals(-4.0, read.raws[0], 0.0)
            assertEquals(1, f.workerReads.get())
            assertSame(read, f.fresh())
        }
    }

    @Test fun reentryDuringExpensiveReadIsRejectedBeforePublication() {
        Fixture().use { f ->
            f.blockedVoter {
                f.token.position = f.replacement()
                f.observe(pnl = -8.666666666666668, peak = 0.0, at = NOW + 200L)
            }
            genuineReplacement(f)
        }
    }

    @Test fun stopOrReplacementGenerationDuringExpensiveReadCannotPublishOrSpendCadence() {
        for (restart in listOf(false, true)) {
            Fixture().use { f ->
                f.blockedVoter { if (restart) f.restart() else f.stop() }
                f.noPublication()
            }
        }
    }

    @Test fun modeChangeDuringExpensiveReadCannotPublishOrSpendCadence() {
        Fixture().use { f ->
            f.blockedVoter { RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = true) }
            f.noPublication()
        }
    }

    @Test fun closeDuringExpensiveReadCannotPublishOrSpendCadence() {
        Fixture().use { f ->
            f.blockedVoter { f.token.position = f.first.copy(qtyToken = 0.0, partialSoldPct = 100.0) }
            f.noPublication()
        }
    }

    @Test fun sameLotPartialPreservesCapturedNumbersAndExactlyOneMinuteCadence() {
        Fixture().use { f ->
            f.blockedQueue {
                f.observe()
                f.token.position = f.first.copy(qtyToken = 60.0, partialSoldPct = 40.0)
                f.token.lastPrice = 2.0
                f.token.lastPriceUpdate = NOW + 100L
            }
            val firstRead = f.rows().single()
            assertEquals(f.first.positionId, firstRead.positionId)
            assertEquals("MOONSHOT", firstRead.lane)
            assertEquals(NOW, firstRead.atMs)
            assertEquals(1.37, firstRead.px, 0.0)
            assertArrayEquals(doubleArrayOf(37.0, 60.0, 23.0, 100_000.0 / 60_000.0, 10.0),
                firstRead.raws.copyOf(5), 0.0)
            assertSame(firstRead, f.fresh())
            assertNull("a future-dated read cannot be current evidence", f.fresh(at = NOW - 1L))
            val reads = f.workerReads.get()
            f.observe(pnl = 13.0, at = NOW + 59_999L)
            f.drain()
            assertEquals(1, f.rows().size)
            assertEquals(reads, f.workerReads.get())
            f.token.lastPriceUpdate = NOW + 60_000L
            f.observe(pnl = 13.0, at = NOW + 60_000L)
            f.drain()
            val secondRead = f.rows().single { it.atMs == NOW + 60_000L }
            assertEquals(2, f.rows().size)
            assertEquals(13.0, secondRead.raws[0], 0.0)
            assertEquals(40.0, secondRead.raws[4], 0.0)
            assertEquals(2.0, secondRead.px, 0.0)
        }
    }

    @Test fun fullMintAndEntryTimeRemainPartOfOwnershipEvenWhenPositionIdsMatch() {
        Fixture().use { f ->
            val other = TokenState(f.mint.dropLast(1) + "B").apply {
                position = f.first
                lastPrice = 1.11
                lastPriceUpdate = NOW
            }
            f.blockedQueue { f.observe(); f.observe(pnl = 11.0, peak = 20.0, ts = other) }
            assertEquals(2, f.rows().size)
            assertEquals(37.0, f.fresh()!!.raws[0], 0.0)
            assertEquals(11.0, f.fresh(other)!!.raws[0], 0.0)
            f.blockedQueue {
                f.observe(at = NOW + 60_000L)
                f.token.position = f.first.copy(entryTime = NOW + 60_100L)
                assertNull("an old entry must not answer for a new same-ID lot", f.fresh(at = NOW + 60_200L))
                f.token.lastPriceUpdate = NOW + 60_200L
                f.observe(pnl = -9.0, peak = 0.0, at = NOW + 60_200L)
            }
            val latest = f.fresh(at = NOW + 60_300L)!!
            assertEquals(NOW + 60_200L, latest.atMs)
            assertEquals(-9.0, latest.raws[0], 0.0)
            assertEquals(3, f.rows().size)
        }
    }

    @Test fun aPublishedReadCannotCrossStopGenerationOrAuthorityMode() {
        Fixture().use { f ->
            f.observe(); f.drain()
            assertNotNull(f.fresh())
            f.stop()
            assertNull("stopped runtime cannot serve an old actionable read", f.fresh())
            f.restart()
            assertNull("a new generation needs its own read", f.fresh())
            f.observe(pnl = 25.0, at = NOW + 200L); f.drain()
            assertEquals(25.0, f.fresh()!!.raws[0], 0.0)
            RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = true)
            assertNull("the other mode cannot consume a live read", f.fresh())
        }
    }

    @Test fun anonymousLotsAtTheSameClockKeepDistinctPendingRowsThroughTheActualCodec() {
        Fixture().use { f ->
            val anonymous = f.first.copy(positionId = "", entryTime = 0L)
            f.token.position = anonymous
            f.observe(); f.drain()
            val firstRead = f.fresh()!!
            f.token.position = anonymous.copy(tradingMode = "QUALITY", partialSoldPct = 0.0)
            assertNull("anonymous identity is the original reference, not equal-valued data", f.fresh())
            f.observe(pnl = -9.0, peak = 0.0); f.drain()
            assertEquals(2, f.rows().size)
            assertTrue(f.rows().any { it === firstRead })
            assertEquals(-9.0, f.fresh()!!.raws[0], 0.0)
            val encoded = f.pendingRoundTrip()
            assertEquals(2, encoded.length())
            assertNotEquals(encoded.getJSONObject(0).getString("k"), encoded.getJSONObject(1).getString("k"))
            assertEquals(setOf(37.0, -9.0), f.rows().map { it.raws[0] }.toSet())
            assertTrue(f.rows().all { it.atMs == NOW && it.raws[3].isNaN() })
            assertNull("restored learning rows do not invent current runtime ownership", f.fresh())
        }
    }

    @Test fun unchangedLotIsABaselineControlForNumbersAndTheExistingMinute() {
        Fixture().use { f ->
            f.blockedQueue { f.observe() }
            val read = f.rows().single()
            assertEquals(f.first.positionId, read.positionId)
            assertEquals(f.mint, read.mint)
            assertEquals("MOONSHOT", read.lane)
            assertEquals(NOW, read.atMs)
            assertEquals(1.37, read.px, 0.0)
            assertArrayEquals(doubleArrayOf(37.0, 60.0, 23.0, 100_000.0 / 60_000.0, 10.0),
                read.raws.copyOf(5), 0.0)
            assertSame(read, f.fresh())
            f.observe(at = NOW + 59_999L); f.drain()
            assertEquals(1, f.rows().size)
            f.observe(pnl = 12.0, peak = 60.0, at = NOW + 60_000L); f.drain()
            assertEquals(2, f.rows().size)
            assertEquals(12.0, f.rows().single { it.atMs == NOW + 60_000L }.raws[0], 0.0)
        }
    }

    @Test fun replacementWhileWaitingForTheFusionMonitorCannotPublishOrSpendCadence() {
        Fixture().use { f ->
            f.blockedBeforeFusion { f.token.position = f.replacement() }
            f.noPublication()
            f.observe(pnl = -8.666666666666668, peak = 0.0, at = NOW + 200L); f.drain()
            genuineReplacement(f)
        }
    }

    @Test fun aCurrentWorkerFailureRetainsItsExistingMinuteWithoutPublishing() {
        Fixture().use { f ->
            f.failingRegistry { f.observe(); f.drain() }
            f.noRead()
            assertEquals("a failed current worker keeps the pre-existing backoff", 1, f.cadenceEntries())
            val reads = f.workerReads.get()
            f.observe(at = NOW + 59_999L); f.drain()
            assertEquals(reads, f.workerReads.get())
            f.noRead()
            f.observe(pnl = 12.0, at = NOW + 60_000L); f.drain()
            assertEquals(12.0, f.rows().single().raws[0], 0.0)
        }
    }

    @Test fun aWorkerFailureAfterReplacementCannotSpendTheNewLotsMinute() {
        Fixture().use { f ->
            @Suppress("UNCHECKED_CAST")
            val registry = CortexVoters7885.ALL as MutableList<Any?>
            val saved = registry[1]
            try {
                f.blockedVoter {
                    registry[1] = null
                    f.token.position = f.replacement()
                }
            } finally { registry[1] = saved }
            f.noPublication()
            f.observe(pnl = -8.666666666666668, peak = 0.0, at = NOW + 200L); f.drain()
            genuineReplacement(f)
        }
    }
}
