package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveConfidence8296
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Actual owner's cache-eviction, restart and atomic durable-receipt behavior. */
class Aate9325LiveConfidenceReceiptTest {
    private class Store(var stored: String? = null) : LiveConfidence8296.Persistence9325 {
        val receipts = HashSet<String>()
        var allowWrite = true
        var unreadableReceipt: String? = null
        var now = 100_000L
        var writes = 0
        override fun ready() = true
        override fun read() = stored
        override fun readFailed() = false
        override fun receipt(positionId: String): Boolean? =
            if (positionId == unreadableReceipt) null else positionId in receipts
        override fun write(raw: String, receipts: Set<String>): Boolean {
            writes++
            if (!allowWrite) return false
            // The production adapter writes exactly this pair in one existing
            // saveTogetherVerified8386 transaction. Neither half advances on fail.
            stored = raw
            this.receipts.addAll(receipts)
            return true
        }
        override fun nowMs() = now
        fun retry() { now += 60_000L }
    }
    private fun install(s: Store = Store()): Store = s.also { LiveConfidence8296.resetForTest9325(it) }
    private fun note(id: String, net: Double, at: Long = 200_000L) =
        LiveConfidence8296.note8296("LIVE", "LIVE_FINALIZED", id, "CORE", net * 100.0, net, at)
    private fun pool(s: Store): Double = JSONObject(requireNotNull(s.stored)).getDouble("livePool")
    private fun legacy(pool: Double = 0.10, ids: List<String> = listOf("known")): String = JSONObject()
        .put("lanes", JSONObject().put("CORE", JSONArray().put(JSONArray(listOf(10L, 20.0, 0.02)))))
        .put("ids", JSONArray(ids)).put("livePool", pool).toString()
    private fun unknown(s: Store) = JSONObject(requireNotNull(s.stored)).getJSONArray("legacyUnknown9325")
    @After fun reset() { LiveConfidence8296.resetForTest9325() }

    @Test fun moreThan400ClosesReplayTwiceAndAfterProcessReloadWithoutNewCredit() {
        val s = install()
        repeat(650) { assertTrue(note("position-$it", 0.001, it + 1L)) }
        val earned = 650 * 0.001 * 0.45
        assertEquals(earned, pool(s), 1e-12)
        assertEquals(650, s.receipts.size)
        assertEquals(400, JSONObject(s.stored!!).getJSONArray("ids").length())
        repeat(2) { repeat(650) { assertFalse(note("position-$it", 0.001, it + 1L)) } }
        assertEquals(earned, pool(s), 1e-12)
        LiveConfidence8296.resetForTest9325(s)
        repeat(650) { assertFalse(note("position-$it", 0.001, it + 1L)) }
        assertEquals(earned, pool(s), 1e-12)
        assertEquals(650, s.writes)
    }

    @Test fun failedWriteAcrossCacheEvictionKeepsEffectsAndReceiptsForOneAtomicRetry() {
        val s = install()
        repeat(399) { note("position-$it", 0.001, it + 1L) }
        val prior = s.stored
        s.allowWrite = false
        repeat(405) { note("uncommitted-$it", 0.001, it + 1_000L) }
        assertEquals(prior, s.stored)
        assertEquals(399, s.receipts.size)
        assertFalse(note("uncommitted-0", 0.9, 1_000L))
        assertFalse(note("position-0", 0.9, 1L))
        s.allowWrite = true
        s.retry()
        LiveConfidence8296.liveCompoundMultiplier8296()
        assertEquals(804 * 0.001 * 0.45, pool(s), 1e-12)
        assertEquals(804, s.receipts.size)
        LiveConfidence8296.resetForTest9325(s)
        assertFalse(note("uncommitted-0", 0.9, 1_000L))
        assertEquals(804 * 0.001 * 0.45, pool(s), 1e-12)
    }

    @Test fun crashBeforeFailedCommitLeavesBothBookAndReceiptUnchangedAndReplayAppliesOnce() {
        val s = install()
        note("first", 0.10)
        val prior = s.stored
        s.allowWrite = false
        note("second", -0.02, 200_001L)
        assertEquals(prior, s.stored)
        assertFalse("a failed write cannot acknowledge", "second" in s.receipts)
        LiveConfidence8296.resetForTest9325(s)
        s.allowWrite = true
        assertTrue(note("second", -0.02, 200_001L))
        assertEquals(0.025, pool(s), 1e-12)
        assertTrue("second" in s.receipts)
        assertFalse(note("second", -0.02, 200_001L))
    }

    @Test fun legacyMigrationPreservesPriorPoolAndKnownIdsWithoutGuessingOlderMissingReceipts() {
        val s = install(Store(legacy(ids = List(400) { "known-$it" })))
        assertEquals(LiveConfidence8296.compoundMultiplier8296(0.10), LiveConfidence8296.liveCompoundMultiplier8296(), 1e-12)
        assertEquals(400, s.receipts.size)
        assertEquals(100_000L, JSONObject(s.stored!!).getLong("legacyBoundary9325"))
        assertFalse(note("known-0", 9.0, 20L))
        assertTrue(note("older-unknown", 0.9, 20L))
        assertEquals(0.10, pool(s), 1e-12)
        assertFalse("uncertainty is not an applied receipt", "older-unknown" in s.receipts)
        val saved = unknown(s).getJSONArray(0)
        assertEquals("older-unknown", saved.getString(0))
        assertEquals(0.9, saved.getDouble(3), 0.0)
        assertEquals(20L, saved.getLong(4))
        assertTrue(LiveConfidence8296.statusLine8296().contains("legacyReceiptUnknown=1"))
    }

    @Test fun failedLegacyMigrationCannotDiscardKnownIdsAsNewDeliveriesEvictTheCache() {
        val original = legacy(ids = List(400) { "known-$it" })
        val s = install(Store(original).apply { allowWrite = false })
        repeat(405) { note("new-$it", 0.001, 200_000L + it) }
        assertEquals(original, s.stored)
        assertEquals(0, s.receipts.size)
        assertFalse(note("known-0", 9.0, 20L))
        s.allowWrite = true
        s.retry()
        LiveConfidence8296.liveCompoundMultiplier8296()
        assertEquals(0.10 + 405 * 0.001 * 0.45, pool(s), 1e-12)
        assertEquals(805, s.receipts.size)
        assertEquals(0, unknown(s).length())
    }

    @Test fun delayedGenuineOlderCloseIsRetainedAsUncertainRatherThanSilentlyDropped() {
        val s = install(Store(legacy()))
        LiveConfidence8296.liveCompoundMultiplier8296()
        note("new-win", 0.1, 200_000L)
        note("delayed-before-migration", -0.04, 50_000L)
        assertEquals(0.145, pool(s), 1e-12)
        assertEquals(1, unknown(s).length())
        LiveConfidence8296.resetForTest9325(s)
        assertFalse(note("delayed-before-migration", -0.04, 50_000L))
        assertEquals(1, unknown(s).length())
        assertFalse("delayed-before-migration" in s.receipts)
        assertEquals(-0.04, unknown(s).getJSONArray(0).getDouble(3), 0.0)
    }

    @Test fun receiptReadFailureRetainsOrderAndDoesNotTreatUnreadableAsUnseen() {
        val s = install()
        note("seed", 0.02)
        s.unreadableReceipt = "loss"
        assertTrue(note("loss", -0.02, 200_001L))
        assertTrue(note("win", 0.10, 200_002L))
        assertEquals(0.009, pool(s), 1e-12)
        assertTrue(LiveConfidence8296.statusLine8296().contains("deferred=2"))
        s.unreadableReceipt = null
        s.retry()
        LiveConfidence8296.liveCompoundMultiplier8296()
        assertEquals(0.045, pool(s), 1e-12)
        assertTrue("loss" in s.receipts && "win" in s.receipts)
    }

    @Test fun aKnownOldReceiptStillBlocksChangedEconomicsOutsideTheCache() {
        val s = install()
        repeat(401) { note("position-$it", 0.001, it + 1L) }
        assertFalse(note("position-0", 100.0, 999_999L))
        assertEquals(401 * 0.001 * 0.45, pool(s), 1e-12)
    }

    @Test fun invalidPendingLegacyRecordDoesNotPublishOrOverwriteItsValidPrefix() {
        val s = install(Store(legacy()))
        note("old-unknown", 0.02, 20L)
        val broken = JSONObject(s.stored!!)
        broken.getJSONArray("legacyUnknown9325").put(JSONArray(listOf("bad", "CORE", "not-a-number", 0.1, 10L)))
        s.stored = broken.toString()
        val prior = s.stored
        LiveConfidence8296.resetForTest9325(s)
        note("new", 0.02)
        assertEquals(1.0, LiveConfidence8296.liveCompoundMultiplier8296(), 0.0)
        assertEquals(prior, s.stored)
        assertFalse("new" in s.receipts)
    }
}
