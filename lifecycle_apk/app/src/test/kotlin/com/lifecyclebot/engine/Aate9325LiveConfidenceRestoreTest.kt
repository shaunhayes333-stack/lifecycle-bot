package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveConfidence8296
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class Aate9325LiveConfidenceRestoreTest {
    private class Store(var stored: String?, var available: Boolean = true) : LiveConfidence8296.Persistence9325 {
        var failedRead = false
        var throwRead = false
        var acceptWrite = true
        var throwWrite = false
        var now = 100_000L
        var reads = 0
        val attempts = ArrayList<String>()
        var beforeRead: (() -> Unit)? = null
        override fun ready() = available
        override fun read(): String? {
            reads++
            beforeRead?.invoke()
            if (throwRead) throw IllegalStateException("synthetic storage read failure")
            return if (failedRead) null else stored
        }
        override fun readFailed() = failedRead
        val receipts = HashSet<String>().apply {
            val prior = try { stored?.let { JSONObject(it) } } catch (_: Throwable) { null }
            if (prior?.has("receiptVersion9325") == true) {
                val ids = prior.optJSONArray("ids")
                if (ids != null) for (i in 0 until ids.length()) add(ids.optString(i))
            }
        }
        override fun receipt(positionId: String): Boolean? = if (failedRead) null else positionId in receipts
        override fun write(raw: String, receipts: Set<String>): Boolean {
            attempts.add(raw)
            if (throwWrite) throw IllegalStateException("synthetic storage write failure")
            if (!acceptWrite) return false
            stored = raw
            this.receipts.addAll(receipts)
            return true
        }
        override fun nowMs() = now
        fun retry() { now += 60_000L }
    }

    private fun book(pool: Double = 0.10, ids: List<String> = listOf("old-position")): String = JSONObject()
        .put("lanes", JSONObject().put("CORE", JSONArray().put(JSONArray().put(10L).put(20.0).put(0.02))))
        .put("ids", JSONArray(ids)).put("livePool", pool)
        .put("receiptVersion9325", 1).put("legacyBoundary9325", 0L).put("legacyUnknown9325", JSONArray()).toString()

    private fun install(s: Store): Store = s.also { LiveConfidence8296.resetForTest9325(it) }
    private fun note(id: String = "new-position", net: Double = -0.02, at: Long = 20L) =
        LiveConfidence8296.note8296("LIVE", "LIVE_FINALIZED", id, "CORE", net * 100.0, net, at)
    private fun multiplier() = LiveConfidence8296.liveCompoundMultiplier8296()
    private fun pool(s: Store) = JSONObject(requireNotNull(s.stored)).getDouble("livePool")

    @After fun resetOwner() { LiveConfidence8296.resetForTest9325() }

    @Test fun preReadyLossIsAppliedToRestoredPoolInsteadOfClampedAway() {
        val s = install(Store(book(), available = false))
        assertTrue(note())
        assertEquals(1.0, multiplier(), 0.0)
        assertEquals(0, s.reads)
        assertEquals(0, s.attempts.size)
        s.available = true
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.08), multiplier(), 1e-12)
        assertEquals(0.08, pool(s), 1e-12)
        val recent = LiveConfidence8296.recentFor8296("CORE")
        assertEquals(2, recent.n)
        assertEquals(0.0, recent.netSol, 1e-12)
    }

    @Test fun deferredLossThenWinKeepsTheZeroFloorOrder() {
        val s = install(Store(book(pool = 0.01), available = false))
        assertTrue(note("first-loss", -0.02, 20L))
        assertTrue(note("second-win", 0.10, 21L))
        s.available = true
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.045), multiplier(), 1e-12)
        assertEquals(0.045, pool(s), 1e-12)
    }

    @Test fun deferredWinThenLossRemainsDifferentFromLossThenWin() {
        val s = install(Store(book(pool = 0.01), available = false))
        assertTrue(note("first-win", 0.10, 20L))
        assertTrue(note("second-loss", -0.02, 21L))
        s.available = true
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.035), multiplier(), 1e-12)
        assertEquals(0.035, pool(s), 1e-12)
    }

    @Test fun equalClocksKeepObservedDeliveryOrderWithoutSignatureSorting() {
        val s = install(Store(book(pool = 0.01), available = false))
        assertTrue(note("z-loss", -0.02, 20L))
        assertTrue(note("a-win", 0.10, 20L))
        s.available = true
        multiplier()
        assertEquals(0.045, pool(s), 1e-12)
    }

    @Test fun preReadyDuplicateOfDurableCloseDoesNotGrowPoolTwice() {
        val original = book()
        val s = install(Store(original, available = false))
        assertTrue(note("old-position", 0.02))
        assertFalse(note("old-position", 99.0))
        s.available = true
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.10), multiplier(), 1e-12)
        assertEquals(original, s.stored)
        assertEquals(0, s.attempts.size)
        assertEquals(1, LiveConfidence8296.recentFor8296("CORE").n)
    }

    @Test fun duplicateDeferredDeliveryKeepsItsFirstExactEconomics() {
        val s = install(Store(book(), available = false))
        assertTrue(note("new-position", -0.02))
        assertFalse(note("new-position", 0.9))
        s.available = true
        multiplier()
        assertEquals(0.08, pool(s), 1e-12)
        assertFalse(note("new-position", -0.02))
        assertEquals(0.08, pool(s), 1e-12)
    }

    @Test fun failedReadIsNotAnEmptyBookAndRetriesAtBoundedCadence() {
        val original = book()
        val s = install(Store(original).apply { failedRead = true })
        assertTrue(note())
        repeat(20) { assertEquals(1.0, multiplier(), 0.0) }
        assertEquals(1, s.reads)
        assertEquals(0, s.attempts.size)
        assertEquals(original, s.stored)
        assertTrue(LiveConfidence8296.statusLine8296().contains("restore=RETRY deferred=1"))
        s.failedRead = false
        s.retry()
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.08), multiplier(), 1e-12)
        assertEquals(2, s.reads)
        assertEquals(0.08, pool(s), 1e-12)
    }

    @Test fun thrownReadPreservesPriorBytesAndDeferredCloseUntilRetry() {
        val original = book()
        val s = install(Store(original).apply { throwRead = true })
        assertTrue(note())
        assertEquals(1.0, multiplier(), 0.0)
        assertEquals(original, s.stored)
        assertEquals(0, s.attempts.size)
        s.throwRead = false
        s.retry()
        multiplier()
        assertEquals(0.08, pool(s), 1e-12)
    }

    @Test fun malformedJsonCannotBeReplacedByTheNextClose() {
        val damaged = "{\"lanes\":{\"CORE\":[[10,20,0.02]]},\"ids\":[\"old-position\"],"
        val s = install(Store(damaged))
        assertTrue(note())
        assertEquals(1.0, multiplier(), 0.0)
        assertEquals(damaged, s.stored)
        assertEquals(0, s.attempts.size)
        s.stored = book()
        s.retry()
        multiplier()
        assertEquals(0.08, pool(s), 1e-12)
    }

    @Test fun aBadLateRowDoesNotPublishTheGoodPrefix() {
        val damaged = JSONObject(book()).apply {
            getJSONObject("lanes").getJSONArray("CORE").put(JSONArray().put(11).put("unknown").put(0.1))
        }.toString()
        val s = install(Store(damaged))
        assertEquals(1.0, multiplier(), 0.0)
        assertTrue(LiveConfidence8296.statusLine8296().contains("no verified live closes yet"))
        assertEquals(damaged, s.stored)
        assertEquals(0, s.attempts.size)
    }

    @Test fun missingFieldsBadIdsAndNegativePoolStayUnreadable() {
        val broken = listOf(
            JSONObject(book()).apply { remove("livePool") },
            JSONObject(book()).apply { remove("ids") },
            JSONObject(book()).apply { put("lanes", "unavailable") },
            JSONObject(book()).apply { put("livePool", -1.0) },
            JSONObject(book()).apply { put("ids", JSONArray().put("old-position").put("old-position")) },
            JSONObject(book()).apply { put("ids", JSONArray().put("")) },
        )
        for (bad in broken) {
            val raw = bad.toString()
            val s = install(Store(raw))
            assertTrue(note())
            assertEquals(1.0, multiplier(), 0.0)
            assertEquals(raw, s.stored)
            assertEquals(0, s.attempts.size)
        }
    }

    @Test fun trulyMissingBookCanStartAndPersistARealClose() {
        val s = install(Store(null))
        assertTrue(note(net = 0.10))
        assertEquals(0.045, pool(s), 1e-12)
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.045), multiplier(), 1e-12)
        assertEquals(1, s.reads)
        assertEquals(1, s.attempts.size)
    }

    @Test fun failedCheckpointRemainsDirtyAndRetriesWithoutApplyingTwice() {
        val original = book()
        val s = install(Store(original).apply { acceptWrite = false })
        assertTrue(note())
        assertEquals(original, s.stored)
        assertTrue(LiveConfidence8296.statusLine8296().contains("dirty=true"))
        assertFalse(note())
        assertEquals(1, s.attempts.size)
        s.acceptWrite = true
        s.retry()
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.08), multiplier(), 1e-12)
        assertEquals(0.08, pool(s), 1e-12)
        assertFalse(LiveConfidence8296.statusLine8296().contains("dirty=true"))
        LiveConfidence8296.resetForTest9325(s)
        assertFalse(note())
        assertEquals(0.08, pool(s), 1e-12)
    }

    @Test fun thrownCheckpointDoesNotRetireTheDirtyBook() {
        val s = install(Store(book()).apply { throwWrite = true })
        assertTrue(note())
        assertEquals(0.10, pool(s), 1e-12)
        s.throwWrite = false
        s.retry()
        multiplier()
        assertEquals(0.08, pool(s), 1e-12)
        assertEquals(2, s.attempts.size)
    }

    @Test fun restoringBatchDoesNotForgetSavedIdsAsDedupWindowRolls() {
        val s = install(Store(book(ids = List(400) { "old-$it" }), available = false))
        assertTrue(note("new-position", -0.02))
        assertTrue(note("old-0", 0.9))
        s.available = true
        multiplier()
        assertEquals(0.08, pool(s), 1e-12)
        assertEquals(400, JSONObject(requireNotNull(s.stored)).getJSONArray("ids").length())
    }

    @Test fun retainedOtherLanesAndLossHistorySurviveAnUpdate() {
        val prior = JSONObject(book()).apply {
            getJSONObject("lanes").put("MOONSHOT", JSONArray().put(JSONArray().put(5L).put(-30.0).put(-0.03)))
        }
        val s = install(Store(prior.toString()))
        assertTrue(note())
        val saved = JSONObject(requireNotNull(s.stored))
        assertEquals(prior.getJSONObject("lanes").getJSONArray("MOONSHOT").toString(),
            saved.getJSONObject("lanes").getJSONArray("MOONSHOT").toString())
        assertEquals(-0.03, LiveConfidence8296.recentFor8296("MOONSHOT").netSol, 1e-12)
    }

    @Test fun paperUnverifiedAndNonfiniteInputsNeverEnterDeferredBook() {
        val s = install(Store(book(), available = false))
        assertFalse(LiveConfidence8296.note8296("PAPER", "PAPER_SIMULATED", "paper", "CORE", 10.0, 0.1, 20L))
        assertFalse(LiveConfidence8296.note8296("LIVE", "LIVE_UNVERIFIED", "unverified", "CORE", 10.0, 0.1, 20L))
        assertFalse(LiveConfidence8296.note8296("LIVE", "LIVE_FINALIZED", "nonfinite", "CORE", Double.NaN, 0.1, 20L))
        assertTrue(LiveConfidence8296.statusLine8296().contains("deferred=0"))
        s.available = true
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.10), multiplier(), 1e-12)
        assertEquals(0, s.attempts.size)
    }

    @Test fun restoreAndConcurrentCloseCannotInterleavePublication() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val s = install(Store(book()).apply { beforeRead = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        } })
        val first = Thread { try { assertTrue(note("first-loss", -0.02)) } catch (t: Throwable) { failure.set(t) } }
        val second = Thread { try { assertTrue(note("second-win", 0.04, 21L)) } catch (t: Throwable) { failure.set(t) } }
        try {
            first.start()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            second.start()
            release.countDown()
            first.join(5_000L); second.join(5_000L)
            assertFalse(first.isAlive); assertFalse(second.isAlive)
            failure.get()?.let { throw it }
            assertEquals(0.098, pool(s), 1e-12)
            assertEquals(1, s.reads)
            assertEquals(3, LiveConfidence8296.recentFor8296("CORE").n)
        } finally { release.countDown(); first.join(5_000L); second.join(5_000L) }
    }
}
