package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.JournalReceiptCoverage9465 as C
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

/** Full mint + position + entry clock, exact retained receipts, and unknown original economics are kept separate. */
class Aate9465ReceiptCoverageTest {
    private val scope = C.Scope("LIVE_RECOVERED_6686:C5xph2yL6gMdxmuL:runtime", "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump", "LIVE", 1000)
    private fun raw(v: Long) = BigInteger.valueOf(v)
    private fun partial() = C.Slice(scope, 2000, "PARTIAL_SELL", "partial", "partial-event", "LIVE_FINALIZED",
        raw(1550356373), raw(387589093), raw(1162767280), 6, .007651, .004582)
    private fun final() = C.Slice(scope, 3000, "SELL", "final", "final-event", "LIVE_FINALIZED",
        raw(1550356373), raw(1162767280), raw(0), 6, .022954, .014663)

    @Test fun completeRawChainStillDoesNotProveRecoveredLifetimeEconomics() {
        val c = C.through(listOf(partial(), final()), scope, 3000)
        assertEquals(2, c.count); assertEquals(.019245, c.netSol!!, 1e-12)
        assertEquals("RAW_CHAIN_CLOSED_ORIGINAL_ECONOMICS_UNPROVEN", c.quantityStatus)
        // Raw integers are controlled fixtures; the user CSV excerpt supplies only rounded token quantities.
        val unknown = C.through(listOf(partial().copy(originalRaw = raw(0)), final().copy(originalRaw = raw(0))), scope, 3000)
        assertEquals("RAW_QUANTITY_UNKNOWN_OR_INCONSISTENT", unknown.quantityStatus)
        assertEquals(.019245, unknown.netSol!!, 1e-12)
    }

    @Test fun partialCannotBorrowFutureFinalAndMissingPartialCannotClaimCompleteCoverage() {
        val p = C.through(listOf(final(), partial()), scope, 2000)
        assertEquals(1, p.count); assertEquals(.004582, p.netSol!!, 1e-12); assertEquals("RAW_CHAIN_PARTIAL", p.quantityStatus)
        assertEquals("RAW_CHAIN_INCOMPLETE", C.through(listOf(final()), scope, 3000).quantityStatus)
    }

    @Test fun replayIsIdempotentButConflictingSignatureOrEventIsNotSummed() {
        assertEquals(.019245, C.through(listOf(partial(), partial(), final()), scope, 3000).netSol!!, 1e-12)
        assertNull(C.through(listOf(partial(), partial().copy(netSol = 9.0), final()), scope, 3000).netSol)
        assertEquals("CONFLICTING_SIGNED_RECEIPTS", C.through(listOf(partial(), final().copy(eventId = "partial-event")), scope, 3000).quantityStatus)
    }

    @Test fun otherMintModeReentryOrUnknownClockCannotJoin() {
        for (other in listOf(scope.copy(mint = "another-full-mint"), scope.copy(mode = "PAPER"), scope.copy(entryAtMs = 900), scope.copy(positionId = "reentry"))) {
            val c = C.through(listOf(partial(), final().copy(scope = other)), scope, 3000)
            assertEquals(1, c.count); assertEquals(.004582, c.netSol!!, 1e-12)
        }
        assertNull(C.through(listOf(partial(), final()), scope.copy(entryAtMs = 0), 3000).netSol)
    }

    @Test fun unsignedOrUnprovenSlicesAndWrongDecimalsNeverCompleteAChain() {
        assertEquals("UNPROVEN_OR_MISSING_SLICE", C.through(listOf(partial(), final().copy(signature = "")), scope, 3000).quantityStatus)
        assertEquals("UNPROVEN_OR_MISSING_SLICE", C.through(listOf(partial(), final().copy(proof = "LIVE_UNVERIFIED")), scope, 3000).quantityStatus)
        assertEquals("RAW_QUANTITY_UNKNOWN_OR_INCONSISTENT", C.through(listOf(partial(), final().copy(decimals = 9)), scope, 3000).quantityStatus)
    }
}
