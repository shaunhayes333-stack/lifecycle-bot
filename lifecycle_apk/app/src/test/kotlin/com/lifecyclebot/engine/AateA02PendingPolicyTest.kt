package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450 as SnapshotBook
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AateA02PendingPolicyTest {
    @Test fun frozenDraftCannotBorrowAReplacementLotsPolicy() {
        val ts = TokenState("mint")
        ts.position = Position(positionId = "lot-a", pendingVerify = true, isPaperPosition = false,
            entryTime = 980L, entryPolicySnapshot = "entryTactic=original")
        val capture = VerifiedEntryHandoff9508.capture(ts, "lot-a", "attempt-a", 1)
        ts.position = ts.position.copy(positionId = "lot-b", entryTime = 1100L, entryPolicySnapshot = "entryTactic=replacement")
        val original = VerifiedEntryHandoff9508.forPendingEvidence(capture, "mint", "lot-a", "attempt-a", 1)
        assertEquals("entryTactic=original", original!!.entryPolicySnapshot)
        assertEquals(980L, original.entryTime)
        assertNull(VerifiedEntryHandoff9508.forPendingEvidence(capture, "mint", "lot-b", "attempt-a", 1))
        assertNull(VerifiedEntryHandoff9508.forPendingEvidence(capture, "mint", "lot-a", "attempt-b", 1))
        assertNull(VerifiedEntryHandoff9508.forPendingEvidence(capture, "mint", "lot-a", "attempt-a", 2))
        assertNull(VerifiedEntryHandoff9508.forPendingEvidence(capture, "wrong", "lot-a", "attempt-a", 1))
    }

    @Test fun promotionAfterRestartUsesOnlyTheOriginalSealedAttemptAndLane() {
        val disk = HashMap<String, String>()
        fun book() = PendingAttemptBook9311({ disk[it] }, { k, v -> disk[k] = v; true })
        val frozen = SnapshotBook.Snapshot(
            positionId = "lot-a", mint = "mint", entryLane = "CASHGEN", entryStrategyPid = "",
            entryTactic = "original", entryRiskProfile = "", entryExitProfile = "", entrySource = "PUMP",
            entryScore = 70, entryLiquiditySol = 0.0, entryMarketCapUsd = 50_000.0,
            entryTimestampMs = 980L, entryThresholdSnapshot = "entryTactic=original",
            entryPolicySnapshotId = "attempt-a:7871", candidateVersion8090 = 1L, mode8090 = "LIVE")
        val binding = LivePendingAttempt7868.Binding("attempt-a", "CASHGEN", 1000, frozen, 1, "lot-a", "mint")
        assertFalse(book().bind(binding.copy(entry7871 = frozen.copy(entryLane = "TREASURY"))))
        assertFalse(book().bind(binding.copy(entry7871 = frozen.copy(entryPolicySnapshotId = "attempt-b:7871"))))
        assertFalse(book().bind(binding.copy(entry7871 = frozen.copy(entryPolicySnapshotId = ""))))
        assertTrue(book().bind(binding))
        val key = disk.keys.single()
        val original = disk.getValue(key)
        disk[key] = JSONObject(original).apply { getJSONObject("entry").put("snapshotId", "attempt-b:7871") }.toString()
        assertNull(book().forPosition("mint", "lot-a", 1100))
        assertFalse(book().bind(binding))
        disk[key] = original
        var committed: SnapshotBook.Snapshot? = null
        assertTrue(book().completePromotedEntry("mint", "lot-a", 0.02, { committed }, { it.attemptId }, {
            committed = it
            true
        }, nowMs = 1200))
        val settled = requireNotNull(committed)
        assertEquals("CASHGEN", settled.entryLane)
        assertEquals("attempt-a:7871", settled.entryPolicySnapshotId)
        assertEquals("entryTactic=original", settled.entryThresholdSnapshot)
        assertEquals(980L, settled.entryTimestampMs)
        assertEquals(.02, settled.entryPriceUsd, 0.0)
    }
}
