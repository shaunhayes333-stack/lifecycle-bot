package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.PaperCorrespondence9018
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

class Aate9320PaperCorrespondenceIdentityTest {
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val at = 1_796_581_725_599L
    private val c get() = PaperCorrespondence9018
    @Before @After fun clear() = c.resetForTest9018()

    private fun seal(version: Long = 7L, position: String = "paper-position-7", lane: String = "MOONSHOT",
                     mode: String = "PAPER", mint: String = this.mint, entryAt: Long = at + 10L, setup: String = "LAUNCH") =
        EntryStrategySnapshot6450.Snapshot(position, mint, lane, "", "", "", "", "fixture", 0, 0.0, 0.0, entryAt, "",
            entrySetup = setup, candidateVersion8090 = version, mode8090 = mode)
    private fun admit(version: Long = 7L, admitted: Boolean = true, time: Long = at, setup: String = "LAUNCH") =
        c.noteAdmission9018(mint, "MOONSHOT", admitted, "EDGE_DOOR", 0.5, setup, time, version)
    private fun close(entry: EntryStrategySnapshot6450.Snapshot? = seal(), position: String = entry?.positionId ?: "paper-position-7",
                      net: Double = 12.0, mode: String = "PAPER", terminal: Boolean = true) =
        c.closeWithEntry9320(mode, terminal, mint, "MOONSHOT", net, 60_000L, at + 60_010L, position, entry)

    private fun terminal(atMs: Long = at + 60010L, position: String = "paper-position-7", mode: String = "PAPER",
                         eligible: Boolean = true, event: String = "exact-terminal-event"):
        CanonicalFinalizedTradeBus6464.Envelope =
        CanonicalFinalizedTradeBus6464.Envelope(position, atMs, 0.012, 12.0, mint, "MOONSHOT",
            positionId = position, mode = mode, learningEligible = eligible, economicEventId = event)

    @Test fun deferredExactSealFinallyLearnsOnceAndRestartsWithoutDoubleLearning() {
        admit()
        val env = terminal()
        var durable = ""
        val commit: (Long, String) -> Boolean = { _, raw -> durable = raw; true }
        assertEquals(PaperCorrespondence9018.Delivery9864.RETRY,
            c.deliverExact9864(env, null, env.atMs + 1, at, false, commit).result)
        assertNull(c.proof9018("MOONSHOT"))
        // The exact store was unavailable, not authoritative negative. Even beyond the grace it is still pending.
        assertEquals(PaperCorrespondence9018.Delivery9864.RETRY,
            c.deliverExact9864(env, null, env.atMs + 900_000, at, false, commit).result)
        assertEquals(PaperCorrespondence9018.Delivery9864.APPLIED,
            c.deliverExact9864(env, seal(), env.atMs + 900_001, at, false, commit).result)
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
        val checkpoint = durable
        clear(); assertTrue(c.decode9018(checkpoint))
        assertEquals(PaperCorrespondence9018.Delivery9864.DUPLICATE,
            c.deliverExact9864(env, seal(), env.atMs + 900_002, at + 123456, false, commit).result)
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun failedCheckpointPublishesNeitherLessonNorDedupeAndRetryPreservesIdentity() {
        admit()
        val env=terminal()
        assertTrue(c.prepareRetry9864(at, env.atMs) { _, _ -> true })
        val unchanged=c.encode9018()
        assertEquals(PaperCorrespondence9018.Delivery9864.RETRY,
            c.deliverExact9864(env, seal(), env.atMs + 1, at, false) { _, _ -> false }.result)
        assertEquals(unchanged, c.encode9018())
        assertNull(c.proof9018("MOONSHOT"))
        assertEquals(PaperCorrespondence9018.Delivery9864.APPLIED,
            c.deliverExact9864(env, seal(), env.atMs + 2, at, false) { _, _ -> true }.result)
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun historicalCutoverAndKnownMissingOrInvalidSealsNeverBecomeWinEvidence() {
        admit()
        val env=terminal()
        val commit: (Long, String) -> Boolean = { _, _ -> true }
        assertTrue(c.prepareRetry9864(at + 50_000L, env.atMs, commit))
        val old = terminal(at + 40_000L)
        assertEquals(PaperCorrespondence9018.Delivery9864.EXCLUDED,
            c.deliverExact9864(old, seal(), env.atMs, at, false, commit).result)
        assertEquals(PaperCorrespondence9018.Delivery9864.RETRY,
            c.deliverExact9864(env, null, env.atMs + 600_000L, at, true, commit).result)
        assertEquals(PaperCorrespondence9018.Delivery9864.EXCLUDED,
            c.deliverExact9864(env, null, env.atMs + 600_001L, at, true, commit).result)
        for (bad in listOf(seal(0L), seal(mode = "LIVE"), seal(mint = "wrong"), seal(position = "wrong-pos"),
            seal(lane = "QUALITY"), seal(entryAt = env.atMs + 1))) {
            assertEquals(PaperCorrespondence9018.Delivery9864.EXCLUDED,
                c.deliverExact9864(env, bad, env.atMs + 1, at, false, commit).result)
        }
        for (bad in listOf(terminal(mode = "LIVE"), terminal(eligible = false), terminal(event = ""))) {
            assertEquals(PaperCorrespondence9018.Delivery9864.EXCLUDED,
                c.deliverExact9864(bad, seal(), env.atMs + 1, at, false, commit).result)
        }
        assertNull(c.proof9018("MOONSHOT"))
    }

    @Test fun retiredDedupeIdentityCannotDoubleLearnAfterSeparateAckLoss() {
        admit()
        val env = terminal(at + 100_000L)
        val checkpoint = JSONObject(c.encode9018()).put("retryCutover9864", at)
        val old = JSONObject()
        for(i in 1..6000) old.put("older-$i", at + i)
        checkpoint.put("closedPositions9320", old)
        clear(); assertTrue(c.decode9018(checkpoint.toString()))
        assertEquals(PaperCorrespondence9018.Delivery9864.APPLIED,
            c.deliverExact9864(env, seal(), env.atMs + 1, at, false) { _, _ -> true }.result)
        val after = JSONObject(c.encode9018())
        assertEquals(at + 1L, after.getLong("retiredBefore9864"))
        assertEquals(6000, after.getJSONObject("closedPositions9320").length())
        clear(); assertTrue(c.decode9018(after.toString()))
        assertEquals(PaperCorrespondence9018.Delivery9864.EXCLUDED,
            c.deliverExact9864(terminal(at + 1L, "older-1"), seal(position = "older-1", entryAt = at),
                env.atMs + 2, at, false) { _, _ -> true }.result)
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun capacityReclamationKeepsProtectedOldExactEvidenceAndRestoresFlow() {
        // Existing full checkpoint can contain positions older than the original 48h expiry.
        val stale = at - 49 * 3_600_000L
        admit(time = stale)
        for (i in 1..2998)
            c.noteAdmission9018("discardable-mint-$i", "MOONSHOT", true, "", 0.5, "LAUNCH", stale + i, i.toLong())
        c.noteAdmission9018("recent-mint", "MOONSHOT", true, "", 0.5, "LAUNCH", at, 9L)
        assertEquals(3000, JSONObject(c.encode9018()).getJSONObject("stamps").length())
        // The old lot and the entire current ticket interval survive capacity pressure.
        assertEquals(256, c.reclaim9863(at + 1L, setOf(mint)))
        c.noteAdmission9018("new-mint", "MOONSHOT", false, "EDGE_DOOR", 0.5, "LAUNCH", at + 2L, 10L)
        val checkpoint = c.encode9018()
        val stampBook = JSONObject(checkpoint).getJSONObject("stamps")
        assertEquals(2745, stampBook.length())
        assertTrue(stampBook.has("MOONSHOT|$mint|7"))
        assertTrue(stampBook.has("MOONSHOT|recent-mint|9"))
        assertTrue(stampBook.has("MOONSHOT|new-mint|10"))
        assertFalse(stampBook.has("MOONSHOT|discardable-mint-1|1"))
        clear(); assertTrue(c.decode9018(checkpoint))
        close()
        assertEquals(12.0, c.proof9018("MOONSHOT")!!.mean, 0.0)
        c.closeWithEntry9320("PAPER", true, "new-mint", "MOONSHOT", -15.0, 6000L,
            at + 60_010L, "new-position", seal(10L, "new-position", mint = "new-mint", entryAt = at + 3L))
        assertEquals(-15.0, c.proof9018("MOONSHOT", "WOULD_REFUSE:EDGE_DOOR")!!.mean, 0.0)
    }

    @Test fun noCapacityReclaimOfActiveMintsOrStillExecutableTicketHorizon() {
        admit(time = at - 3_600_000L)
        c.noteAdmission9018("recent-mint", "MOONSHOT", true, "", 0.5, "LAUNCH", at - 600_000L, 9L)
        assertEquals(0, c.reclaim9863(at, setOf(mint)))
        assertEquals(1, c.reclaim9863(at + 1L, setOf(mint)))
        assertEquals(1, JSONObject(c.encode9018()).getJSONObject("stamps").length())
        close()
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun laterCandidateCannotRelabelTheEarlierPosition() {
        admit(7L, true)
        admit(8L, false, at + 20L)
        close()
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
        assertNull(c.proof9018("MOONSHOT", "WOULD_REFUSE:EDGE_DOOR"))
        close(seal(8L, "paper-position-8", entryAt = at + 30L), net = -9.0)
        assertEquals(-9.0, c.proof9018("MOONSHOT", "WOULD_REFUSE:EDGE_DOOR")!!.mean, 0.0)
    }

    @Test fun reentryPositionsWithTheSameVersionRemainSeparateAndCloseOrderIndependent() {
        admit()
        close(seal(position = "second"), net = -4.0)
        close(seal(position = "first"), net = 20.0)
        assertEquals(2, c.proof9018("MOONSHOT")!!.n)
        assertEquals(8.0, c.proof9018("MOONSHOT")!!.mean, 0.0)
    }

    @Test fun duplicateTerminalReceiptCannotTrainTwiceEvenAfterRestart() {
        admit(); close()
        val raw = c.encode9018(); clear(); assertTrue(c.decode9018(raw))
        close(net = 9_999.0)
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
        assertEquals(12.0, c.proof9018("MOONSHOT")!!.mean, 0.0)
    }

    @Test fun missingSealDoesNotConsumeTheReceiptAndCanJoinOnReplay() {
        admit(); close(null)
        assertNull(c.proof9018("MOONSHOT"))
        close()
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun wrongPositionMintLaneOrModeCannotBorrowAStamp() {
        admit()
        close(seal(position = "wrong"), position = "right")
        close(seal(mint = "other-full-mint"))
        close(seal(lane = "CASHGEN"))
        close(seal(mode = "LIVE"))
        assertNull(c.proof9018("MOONSHOT"))
        close()
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun stampProducedAfterEntryIsUnreadInsteadOfBackfilledIntoThatEntry() {
        admit(time = at + 20L)
        close()
        assertNull(c.proof9018("MOONSHOT"))
        assertEquals(1, c.proof9018("MOONSHOT", c.UNREAD_9018)!!.n)
    }

    @Test fun conflictingDecisionsUnderOneVersionAreUnread() {
        admit(); admit(admitted = false, time = at + 1L); close()
        assertNull(c.proof9018("MOONSHOT"))
        assertNull(c.proof9018("MOONSHOT", "WOULD_REFUSE:EDGE_DOOR"))
        assertEquals(1, c.proof9018("MOONSHOT", c.UNREAD_9018)!!.n)
    }

    @Test fun unversionedLegacyStampCannotCertifyAnExactPosition() {
        c.noteAdmission9018(mint, "MOONSHOT", true, "", 0.5, "LAUNCH", at)
        close()
        assertNull(c.proof9018("MOONSHOT"))
        assertEquals(1, c.proof9018("MOONSHOT", c.UNREAD_9018)!!.n)
    }

    @Test fun setupPocketRequiresTheSealedSetupAlthoughTheSameCandidateVerdictIsKnown() {
        admit(); close(seal(setup = "DIFFERENT_SETUP"))
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
        assertFalse(JSONObject(c.encode9018()).getJSONObject("cells").has("MOONSHOT|ADMIT|setup=LAUNCH"))
    }

    @Test fun livePartialAndInvalidNumbersNeverConsumePaperReceipt() {
        admit()
        close(mode = "LIVE"); close(terminal = false); close(net = Double.NaN); close(net = Double.POSITIVE_INFINITY)
        assertNull(c.proof9018("MOONSHOT"))
        close(net = 5_688.0)
        assertEquals(5_688.0, c.proof9018("MOONSHOT")!!.mean, 0.0)
    }

    @Test fun legacyCellsAndStampsAreRetainedWithoutNewProofAuthority() {
        val old = JSONObject().put("cells", JSONObject().put("MOONSHOT|WOULD_REFUSE:EDGE_DOOR",
            JSONArray().put(40).put(0).put(0).put(-400.0).put(4_000.0).put(20).put(-200.0).put(20).put(-200.0).put(0L).put(40_000L)))
            .put("stamps", JSONObject().put("MOONSHOT|$mint", JSONArray().put("WOULD_ADMIT").put("LAUNCH").put("LAUNCH").put(at)))
        assertTrue(c.decode9018(old.toString()))
        assertFalse(c.doorProvenLosing9018("MOONSHOT", "EDGE_DOOR"))
        assertNull(c.proof9018("MOONSHOT"))
        val retained = JSONObject(c.encode9018()).getJSONObject("legacy9018")
        assertEquals(old.toString(), retained.toString())
        admit(); close()
        assertEquals(1, c.proof9018("MOONSHOT")!!.n)
    }

    @Test fun corruptCheckpointPublishesNoPartialCellsOrStamps() {
        admit(); close()
        val before = c.encode9018()
        val corrupt = JSONObject(before).put("stamps", JSONObject().put("MOONSHOT|$mint|8", JSONArray().put("short")))
        assertFalse(c.decode9018(corrupt.toString()))
        assertEquals(before, c.encode9018())
    }
}
