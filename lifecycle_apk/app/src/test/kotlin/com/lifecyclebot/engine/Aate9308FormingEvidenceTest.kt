package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.FormingRunProof9302
import com.lifecyclebot.engine.truth.PerCoinPathStore9308
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9308FormingEvidenceTest {
    private val at = 1_800_000_000_000L
    private val due = at + FormingRunProof9302.DUE_MS
    private val lane = "MOONSHOT"

    private fun mint(i: Int): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var n = i
        var suffix = ""
        while (n > 0) { suffix = alphabet[n % 58] + suffix; n /= 58 }
        return "1".repeat(32 - (BigInteger.valueOf(i.toLong()).bitLength() + 7) / 8) + suffix
    }

    private fun book(n: Int) = FormingRunProof9302().also { b -> repeat(n) { assertTrue(b.offer(mint(it + 1), lane, at, true)) } }

    @Test fun corruptRestoreDoesNotEraseAlreadyValidatedIdentitiesOrOutcomes() {
        val book = book(2)
        book.complete(book.due(due).first(), 17.0, due)
        val before = book.encode()
        assertFalse(book.restore(before.lineSequence().take(4).joinToString("\n")))
        assertEquals(before, book.encode())
        assertEquals(1L, book.evidence(lane, due).side.n)
        assertEquals(1, book.evidence(lane, due).unresolvedMatured)
    }

    @Test fun allLegacyMembersAndTheirOriginalOutcomesSurviveWithoutAcquiringNewAuthority() {
        val original = "${FormingRunProof9302.LEGACY_HEADER_9302}\ncount=3\n" +
            "$lane,${mint(1)},$at,$due,17.0\n$lane,${mint(2)},$at,$due,-23.0\n$lane,${mint(3)},$at,$due,-\n"
        val book = FormingRunProof9302()
        assertTrue(book.restore(original))
        val e = book.evidence(lane, due)
        assertEquals(0L, e.side.n)
        assertEquals(2, e.legacyAwaitingReplay)
        assertEquals(3, e.unresolvedMatured)
        assertEquals(2, e.pending)
        assertEquals(1, e.missing)
        assertEquals(1L, book.revision())
        assertFalse(book.offer(mint(1), lane, due, true))
        val originals = book.due(due).associateBy { it.mint }
        assertEquals(17.0, originals.getValue(mint(1)).legacyNetPct!!, 0.0)
        assertEquals(-23.0, originals.getValue(mint(2)).legacyNetPct!!, 0.0)
        assertEquals(due, originals.getValue(mint(2)).legacyObservedAtMs)
        assertTrue(originals.values.all { it.atMs == at })
        val restored = FormingRunProof9302()
        assertTrue(restored.restore(book.encode()))
        assertEquals(book.encode(), restored.encode())
        assertEquals(2, restored.evidence(lane, due).legacyAwaitingReplay)
    }

    @Test fun legacyReplayUsesItsOwnFirstDecisionAndNewObservationClock() {
        val book = FormingRunProof9302()
        assertTrue(book.restore("${FormingRunProof9302.LEGACY_HEADER_9302}\ncount=1\n$lane,${mint(1)},$at,$due,99.0\n"))
        val entry = book.dueForGrading9308(due + 1).single()
        assertEquals(at, entry.atMs)
        assertTrue(book.complete(entry, -23.0, due + 1))
        assertEquals(0L, book.evidence(lane, due).side.n)
        val current = book.evidence(lane, due + 1)
        assertEquals(1L, current.side.n)
        assertEquals(-23.0, current.side.mean(), 0.0)
        assertEquals(0, current.legacyAwaitingReplay)
        assertTrue("original reported path result retained separately", book.encode().contains(",-23.0,$due,99.0"))
    }

    @Test fun incompatibleBasisCannotReplaceTheCurrentBook() {
        val book = book(1)
        val before = book.encode()
        assertFalse(book.restore(before.replace(EdgeTruth9248.PATH_BASIS_9308, "UNIDENTIFIED_PATH_BASIS")))
        assertEquals(before, book.encode())
    }

    @Test fun anotherMissingReadDoesNotRewriteObservationHistoryOrRequestIdenticalPersistence() {
        val book = book(1)
        assertTrue(book.complete(book.due(due).single(), null, due))
        val revision = book.revision()
        val before = book.encode()
        assertFalse(book.complete(book.due(due + 60_000L).single(), null, due + 60_000L))
        assertEquals(revision, book.revision())
        assertEquals(before, book.encode())
        assertEquals("the first missing observation still existed at its original clock", 1, book.evidence(lane, due).missing)
        assertTrue(book.complete(book.due(due + 60_000L).single(), 17.0, due + 60_000L))
        assertEquals(1L, book.evidence(lane, due + 60_000L).side.n)
    }

    @Test fun boundedRoundRobinRetriesCannotStarveNewerMaturedTrials() {
        val book = book(600)
        val seen = HashSet<String>()
        repeat(3) { tick ->
            val slice = book.dueForGrading9308(due + tick * 60_000L)
            assertTrue(slice.size <= FormingRunProof9302.GRADE_BATCH_9308)
            slice.forEach { entry -> seen.add(entry.mint); book.complete(entry, null, due + tick * 60_000L) }
        }
        assertEquals(600, seen.size)
        assertEquals(600, book.evidence(lane, due + 120_000L).unresolvedMatured)
        assertEquals(0L, book.evidence(lane, due + 120_000L).side.n)
        assertTrue(book.offer(mint(601), lane, at, true))
        repeat(3) { tick ->
            book.dueForGrading9308(due + (tick + 3) * 60_000L).forEach { seen.add(it.mint) }
        }
        assertTrue("a newly due identity is not hidden behind permanent missing paths", mint(601) in seen)
    }

    @Test fun repeatedWorkerCallsAtOneClockDoNotReplayTheSameMissingMembers() {
        val book = book(4)
        assertEquals(2, book.dueForGrading9308(due, 2).size)
        assertEquals(2, book.dueForGrading9308(due, 2).size)
        assertTrue(book.dueForGrading9308(due, 2).isEmpty())
        assertTrue(book.dueForGrading9308(due + 59_999L, 2).isEmpty())
        assertEquals(2, book.dueForGrading9308(due + 60_000L, 2).size)
    }

    @Test fun capacityIsReportedWithoutEvictingIdentitiesOrRecountingDuplicates() {
        val book = book(20_000)
        assertFalse(book.offer(mint(1), lane, due, true))
        assertEquals(0L, book.diagnostics9308().capacityRefusals)
        assertFalse(book.offer(mint(20_001), lane, due, true))
        assertEquals(1L, book.diagnostics9308().capacityRefusals)
        assertEquals(20_000, book.diagnostics9308().entries)
        assertEquals(20_000, book.evidence(lane, due).pending)
    }

    @Test fun loadFailurePayloadIsUnknownNotAnEmptySuccessfulCohort() {
        val snapshot = PerCoinTruth9256.FormingDiagnostics9302(due, false, 0, 0, false, false, emptyList(),
            state = "LOAD_FAILED", loadFailure = "INVALID_SNAPSHOT")
        val json = AutoDiagnostics9302.formingProofPayload9302(snapshot)
        assertEquals("LOAD_FAILED", json.getString("state"))
        assertEquals("INVALID_SNAPSHOT", json.getString("loadFailure"))
        assertTrue(json.isNull("bookRevision"))
        assertTrue(json.isNull("writtenRevision"))
        assertTrue(json.isNull("entries"))
        assertEquals(0, json.getJSONArray("lanes").length())
        assertTrue(PerCoinTruth9256.formingStatusLine9302(snapshot).contains("state=LOAD_FAILED"))
    }

    @Test fun pathAggregateFormatsCannotMixLegacyTotalsWithCurrentCompletedOutcomes() {
        val sides = mapOf("L9274:ADMITTED@MOONSHOT" to EdgeTruth9248.Side9248(2, -6.0, 818.0))
        val text = PerCoinPathStore9308.encode(sides)
        assertEquals(-3.0, PerCoinPathStore9308.decode(text)!!.values.single().mean(), 0.0)
        val old = "L9274:ADMITTED@MOONSHOT,2,-6.0,818.0\n"
        assertNull(PerCoinPathStore9308.decode(old))
        assertEquals(2L, PerCoinPathStore9308.decodeLegacy(old)!!.values.single().n)
        assertNull(PerCoinPathStore9308.decode(text.replace(EdgeTruth9248.PATH_BASIS_9308, "OLD_BASIS")))
    }

    @Test fun pathAggregateRestoreRejectsTruncationDuplicateKeysAndInvalidStatistics() {
        val row = "ADMITTED,2,8.0,34.0\n"
        val prefix = "PER_COIN_PATHS_9308_V1\nbasis=${EdgeTruth9248.PATH_BASIS_9308}\n"
        assertNull(PerCoinPathStore9308.decode(prefix + "count=2\n" + row))
        assertNull(PerCoinPathStore9308.decode(prefix + "count=2\n" + row + row))
        for (bad in listOf("A,-1,0.0,0.0", "A,0,1.0,1.0", "A,2,NaN,5.0", "A,2,8.0,1.0", "A,2,1.0,Infinity"))
            assertNull(bad, PerCoinPathStore9308.decode(prefix + "count=1\n" + bad + "\n"))
    }
}
