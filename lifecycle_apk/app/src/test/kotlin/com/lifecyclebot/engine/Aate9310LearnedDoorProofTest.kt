package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LearnedDoorProof9310 as Book
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class Aate9310LearnedDoorProofTest {
    private fun mint(i: Int) = "A".repeat(42) + "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"[i % 58] +
        "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"[(i / 58) % 58]
    private fun key(door: String = "LIVE_STAGE_LOSES_8626", mode: String = "LIVE", lane: String = "CORE", setup: String = "BASE_RECLAIM") =
        Book.key(mode, lane, setup, door)!!
    private fun seed(book: Book, k: Book.Key, n: Int = 60, value: Double = -10.0, offset: Int = 0) {
        repeat(n) { i ->
            val t = Book.Trial(k, mint(i + offset), 1_000L + i, 2_000L + i)
            assertTrue(book.offer(t)); assertTrue(book.complete(t, value, 3_000L + i))
        }
    }

    @Test fun validPatternTransfersToANewMintWithoutPoolingOtherLanesSetupsOrModes() {
        val book = Book(); val k = key()
        seed(book, k); seed(book, k.copy(door = Book.ADMITTED), value = 5.0)
        assertTrue(book.protects(k, 4_000L))
        // The query names a pattern context, not a requirement that the current mint has already traded.
        assertFalse(book.protects(key(lane = "MOONSHOT"), 4_000L))
        assertFalse(book.protects(key(setup = "BREAKOUT_RETEST"), 4_000L))
        assertFalse(book.protects(key(mode = "PAPER"), 4_000L))
        assertFalse(book.protects(key(mode = "SHADOW"), 4_000L))
        assertNull(Book.key("LIVE", "CORE", "UNKNOWN", k.door))
        assertNull(Book.key("LIVE", "CORE", "NONE", k.door))
        assertNull(Book.key("LIVE", "CORE", "unknown", k.door))
        assertEquals(k, Book.key("LIVE", "CORE", "BASE_RECLAIM;alternative#v12", k.door))
    }

    @Test fun ungradedOrUnprofitableDifferenceCannotBecomeACertifiedVeto() {
        val book = Book(); val k = key()
        assertFalse(book.protects(k, 4_000L))
        seed(book, k, value = 5.0); seed(book, k.copy(door = Book.ADMITTED), value = 20.0)
        assertFalse("refused coins made money", book.protects(k, 4_000L))
        val bad = Book(); seed(bad, k, value = -5.0); seed(bad, k.copy(door = Book.ADMITTED), value = -10.0)
        assertFalse("door discarded the better context", bad.protects(k, 4_000L))
    }

    @Test fun immatureTrialsDoNotEraseOldEvidenceButMissingMaturedMembersDo() {
        val b = Book(); val k = key()
        seed(b, k); seed(b, k.copy(door = Book.ADMITTED), value = 10.0)
        val t = Book.Trial(k, mint(100), 3_500L, 5_000L)
        b.offer(t)
        assertTrue(b.protects(k, 4_000L))
        assertFalse(b.protects(k, 5_000L))
        assertFalse(b.complete(t, -10.0, 4_999L))
        assertTrue(b.complete(t, null, 5_001L)); assertFalse(b.protects(k, 5_002L))
        assertTrue(b.complete(t, -10.0, 5_100L)); assertTrue(b.protects(k, 5_101L))
        assertFalse("future completion cannot prove an earlier decision", b.protects(k, 5_050L))
    }

    @Test fun identicalMintCyclesDoNotManufactureASampleSize() {
        val b = Book(); val k = key(); val t = Book.Trial(k, mint(1), 100L, 200L)
        assertTrue(b.offer(t)); repeat(200) { assertFalse(b.offer(t.copy(at = 101L, due = 201L))) }
        assertTrue(b.complete(t, -5.0, 300L)); assertFalse(b.complete(t, -50.0, 301L))
        assertEquals(1, b.summary(k, 400L)!!.n)
        assertEquals(-5.0, b.summary(k, 400L)!!.mean, 0.0)
    }

    @Test fun largeAuthenticWinsAreRetainedAndLegacyCorruptionCannotBeImported() {
        val b = Book(); val k = key(); seed(b, k, n = 1, value = 5688.0)
        assertEquals(5688.0, b.summary(k, 4_000L)!!.mean, 0.0)
        val snapshot = b.snapshot().second
        val copy = Book(); assertTrue(copy.restore(snapshot))
        assertEquals(5688.0, copy.summary(k, 4_000L)!!.mean, 0.0)
        assertFalse(copy.restore("HOLDER_ONE_WALLET_10_20_9270,58,1642630799.6,1.0e20\n"))
        val legacy = JSONObject(snapshot).put("basis", "PER_COIN_PATHS_9308_V1")
        assertFalse(copy.restore(legacy.toString()))
        assertEquals(5688.0, copy.summary(k, 4_000L)!!.mean, 0.0)
    }

    @Test fun malformedRestoreIsAtomicAndDoesNotEraseAnExistingWindow() {
        val b = Book(); val k = key(); seed(b, k, n = 2)
        val raw = JSONObject(b.snapshot().second)
        val rows = raw.getJSONArray("rows")
        rows.put(JSONArray(rows.getJSONArray(0).toString()))
        assertFalse(b.restore(raw.toString())); assertEquals(2, b.size())
        val future = JSONObject(b.snapshot().second)
        future.getJSONArray("rows").getJSONArray(0).put(8, 1L)
        assertFalse(b.restore(future.toString())); assertEquals(2, b.size())
    }

    @Test fun nativeFloorNeedsPositiveCompleteLaneSetupPathsNotAPriorTradeInThisMint() {
        val b = Book(); val k = key("NATIVE_MCAP_TOO_LOW@CORE")
        seed(b, k, value = 20.0)
        assertTrue(b.allowsNativeFloor(k, 4_000L))
        seed(b, k.copy(door = Book.ADMITTED), value = 30.0)
        assertFalse(b.allowsNativeFloor(k, 4_000L))
        assertFalse(b.allowsNativeFloor(k.copy(lane = "MOONSHOT"), 4_000L))
    }

    @Test fun fullLongHoldCohortCannotLoseItsUnfinishedOrMissingMembersToFastIntake() {
        val b = Book(); val k = key(lane = "DIP_HUNTER")
        val due = 6 * 3_600_000L
        val trials = (0 until Book.MAX_MINTS).map { Book.Trial(k, mint(it), 1_000L + it, due) }
        trials.forEach { assertTrue(b.offer(it)) }
        repeat(1_000) { assertFalse(b.offer(Book.Trial(k, mint(500 + it), 10_000L + it, due + it))) }
        assertEquals(1_000L, b.capacityRejected())
        assertEquals(trials.toSet(), b.due(due + 10_000L, 999).toSet())
        trials.drop(1).forEach { assertTrue(b.complete(it, -10.0, due + 10_000L)) }
        assertTrue(b.complete(trials.first(), null, due + 10_000L))
        assertFalse(b.offer(Book.Trial(k, mint(2_000), due + 11_000L, due * 2)))
        assertTrue(b.summary(k, due + 12_000L)!!.missingMatured)
        assertTrue(b.complete(trials.first(), -10.0, due + 13_000L))
        assertTrue(b.offer(Book.Trial(k, mint(2_000), due + 14_000L, due * 2)))
        assertEquals(Book.MAX_MINTS, b.size())
    }

    @Test fun retiringACompletedComparisonWindowInvalidatesItsDurableAuthority() {
        val b = Book(); val k = key("NATIVE_MCAP_TOO_LOW@CORE")
        seed(b, k.copy(door = Book.ADMITTED), value = 30.0)
        seed(b, k, value = 20.0)
        repeat(Book.MAX_COHORTS - 2) { i -> assertTrue(b.offer(Book.Trial(key(setup = "OTHER_$i"), mint(i), 4_000L, 20_000L))) }
        assertFalse(b.allowsNativeFloor(k, 5_000L))
        val durable = b.snapshot().first
        assertTrue(b.offer(Book.Trial(key(setup = "NEW_CONTEXT"), mint(2_000), 5_000L, 20_000L)))
        assertTrue(b.authorityRevision() > durable)
        assertEquals(Book.MAX_COHORTS, b.cohorts())
        val pending = Book()
        repeat(Book.MAX_COHORTS) { i -> pending.offer(Book.Trial(key(setup = "PENDING_$i"), mint(i), 1_000L, 20_000L)) }
        assertFalse(pending.offer(Book.Trial(key(setup = "EXTRA"), mint(2_000), 5_000L, 20_000L)))
        assertNotNull(pending.summary(key(setup = "PENDING_0"), 21_000L))
    }

    @Test fun jsonEncodingAndRestoreValidationReleaseTheLiveMonitorAndCannotOverwriteNewerTrials() {
        val b = Book(); val k = key(); seed(b, k, n = 2)
        val encoding = CountDownLatch(1); val release = CountDownLatch(1)
        val failed = AtomicReference<Throwable?>(); val saved = AtomicReference<Pair<Long, String>>()
        val writer = Thread {
            try { saved.set(b.snapshot { frozen ->
                assertFalse(Thread.holdsLock(b)); encoding.countDown()
                assertTrue(release.await(2, TimeUnit.SECONDS)); Book.encodeSnapshot(frozen)
            }) } catch (t: Throwable) { failed.set(t) }
        }.apply { start() }
        try {
            assertTrue(encoding.await(1, TimeUnit.SECONDS))
            val readDone = CountDownLatch(1)
            Thread { b.summary(k, 4_000L); readDone.countDown() }.start()
            assertTrue("live summary blocked on JSON encoding", readDone.await(1, TimeUnit.SECONDS))
            assertTrue(b.offer(Book.Trial(k, mint(100), 4_000L, 5_000L)))
        } finally { release.countDown(); writer.join(3_000L) }
        failed.get()?.let { throw AssertionError(it) }
        val frozen = Book(); assertTrue(frozen.restore(saved.get().second)); assertEquals(2, frozen.size())
        assertFalse(b.restore(saved.get().second) {
            assertFalse(Thread.holdsLock(b))
            assertTrue(b.offer(Book.Trial(k, mint(101), 4_100L, 5_100L)))
        })
        assertEquals(4, b.size())
    }

    @Test fun exactMintEncodingAndLongOnlyNetBasisAreValidatedWithoutClippingGains() {
        val b = Book(); val k = key()
        assertFalse(b.offer(Book.Trial(k, "A".repeat(38), 1_000L, 2_000L)))
        val trial = Book.Trial(k, mint(1), 1_000L, 2_000L)
        assertTrue(b.offer(trial)); assertFalse(b.complete(trial, -104.0, 3_000L))
        assertTrue(b.complete(trial, 5688.0, 3_000L))
        val bad = JSONObject(b.snapshot().second)
        bad.getJSONArray("rows").getJSONArray(0).put(7, -104.0)
        assertFalse(b.restore(bad.toString())); assertEquals(5688.0, b.summary(k, 4_000L)!!.mean, 0.0)
    }

    @Test fun persistedRevisionIsCheckedAtomicallyWithTheAuthorityRead() {
        val b = Book(); val k = key()
        seed(b, k); seed(b, k.copy(door = Book.ADMITTED), value = 5.0)
        val persisted = b.snapshot().first
        assertTrue(b.protects(k, 4_000L, persisted))
        val trial = Book.Trial(k, mint(1_000), 4_000L, 5_000L)
        assertTrue(b.offer(trial)); assertTrue(b.complete(trial, -10.0, 6_000L))
        assertTrue(b.protects(k, 7_000L))
        assertFalse("prior ready check cannot authorize a newer unpersisted book", b.protects(k, 7_000L, persisted))
        val floors = Book(); val fk = key("NATIVE_MCAP_TOO_LOW@CORE")
        seed(floors, fk, value = 10.0)
        assertFalse(floors.allowsNativeFloor(fk, 4_000L, 0L))
        assertTrue(floors.allowsNativeFloor(fk, 4_000L, floors.snapshot().first))
    }

    @Test fun expiryRemovesTheWholeContextOnlyAfterEveryTrialRetryHorizonAndRestartsLearning() {
        val b = Book(); val k = key()
        val unknown = Book.Trial(k, mint(1), 1_000L, 2_000L)
        val admitted = Book.Trial(k.copy(door = Book.ADMITTED), mint(2), 2_000L, 3_000L)
        b.offer(unknown); b.offer(admitted)
        b.complete(unknown, null, 2_000L + Book.RETRY_FOR)
        b.complete(admitted, 10.0, 4_000L)
        val other = Book.Trial(key(setup = "OTHER"), mint(3), 2_000L, 3_000L)
        b.offer(other)
        val persisted = b.snapshot().first
        assertTrue(b.retireExpired(2_999L + Book.RETRY_FOR).isEmpty())
        val retired = b.retireExpired(3_000L + Book.RETRY_FOR)
        assertEquals(setOf(k, k.copy(door = Book.ADMITTED)), retired.map { it.key }.toSet())
        assertTrue(retired.any { it.mint == unknown.mint && it.net == null })
        assertNull(b.summary(k, Long.MAX_VALUE)); assertNull(b.summary(k.copy(door = Book.ADMITTED), Long.MAX_VALUE))
        assertNotNull(b.summary(other.key, Long.MAX_VALUE))
        assertTrue(b.authorityRevision() > persisted)
        assertTrue(b.offer(unknown.copy(at = 4_000L + Book.RETRY_FOR, due = 5_000L + Book.RETRY_FOR, nextTry = 5_000L + Book.RETRY_FOR)))
    }

    @Test fun continuousAdmittedTrafficCannotKeepAPermanentlyMissingContextAliveForever() {
        val b = Book(); val k = key(); val started = 1_000L
        val missing = Book.Trial(k, mint(0), started, 2_000L)
        b.offer(missing); b.complete(missing, null, 2_000L + Book.RETRY_FOR)
        var lastDue = missing.due
        repeat(23) { i ->
            val at = started + (i + 1) * 3_600_000L
            val trial = Book.Trial(k.copy(door = Book.ADMITTED), mint(i + 1), at, at + 60_000L)
            assertTrue(b.offer(trial)); assertTrue(b.complete(trial, 5.0, trial.due + 1L)); lastDue = trial.due
        }
        val nextAt = started + Book.ENTRY_WINDOW
        assertFalse(b.offer(Book.Trial(k.copy(door = Book.ADMITTED), mint(1_000), nextAt, nextAt + 60_000L)))
        val restored = Book(); assertTrue(restored.restore(b.snapshot().second))
        assertFalse(restored.offer(Book.Trial(k.copy(door = Book.ADMITTED), mint(1_001), nextAt + 1L, nextAt + 60_001L)))
        assertTrue(restored.retireExpired(lastDue + Book.RETRY_FOR - 1L).isEmpty())
        val retired = restored.retireExpired(lastDue + Book.RETRY_FOR)
        assertEquals(24, retired.size); assertEquals(0, restored.size())
        val restartAt = lastDue + Book.RETRY_FOR + 1L
        assertTrue(restored.offer(Book.Trial(k, mint(2_000), restartAt, restartAt + 60_000L)))
    }

    @Test fun olderConcurrentOfferCannotRewindTheFixedEpochAndMakeItsCheckpointUnreadable() {
        val b = Book(); val k = key(); val start = 2_000L
        assertTrue(b.offer(Book.Trial(k, mint(0), start, start + 1_000L)))
        val last = start + Book.ENTRY_WINDOW - 1L
        assertTrue(b.offer(Book.Trial(k, mint(1), last, last + 1_000L)))
        assertFalse(b.offer(Book.Trial(k, mint(2), start - 1L, start + 1_000L)))
        val copy = Book(); assertTrue(copy.restore(b.snapshot().second)); assertEquals(2, copy.size())
    }

    @Test fun hypotheticalLiveDecisionsFromPaperCannotContaminateActualLiveEvidence() {
        assertEquals("SHADOW", Book.mode("LIVE", "PAPER"))
        assertEquals("SHADOW", Book.mode("LIVE", "SHADOW"))
        assertEquals("LIVE", Book.mode("LIVE", "LIVE"))
        assertEquals("PAPER", Book.mode("PAPER", "LIVE"))
        assertEquals("SHADOW", Book.mode("SHADOW", "LIVE"))
    }

    @Test fun memoryAndGradingBatchAreBoundedUnderConcurrentOffers() {
        val b = Book()
        val threads = (0 until 4).map { part -> Thread {
            repeat(200) { i -> b.offer(Book.Trial(key(setup = "SETUP_${part * 25 + i / 8}"), mint(i),
                1_000L + i, 2_000L + i)) }
        }.apply { start() } }
        threads.forEach { it.join() }
        assertTrue(b.cohorts() <= Book.MAX_COHORTS)
        assertTrue(b.size() <= Book.MAX_TRIALS)
        assertTrue(b.due(10_000L, 17).size <= 17)
        val restored = Book(); assertTrue(restored.restore(b.snapshot().second))
        assertEquals(b.size(), restored.size())
        val own = Book(); val k = key()
        repeat(200) { i -> own.offer(Book.Trial(k, mint(i), 1_000L + i, 2_000L + i)) }
        assertEquals(Book.MAX_MINTS, own.size())
        assertEquals(Book.MAX_MINTS, own.due(10_000L, 999).size)
        val global = Book()
        repeat(100) { context -> repeat(100) { i ->
            global.offer(Book.Trial(key(setup = "SETUP_$context"), mint(i), 1_000L + context * 100L + i, 30_000L))
        } }
        assertEquals(Book.MAX_TRIALS, global.size())
        assertTrue(Book().restore(global.snapshot().second))
    }
}
