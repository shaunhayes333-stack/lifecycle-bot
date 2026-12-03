package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9224ProbeAndDepthTest {
    @Test fun flatInventoryChangesOnlyOccupancyOfTheReceiptItExamined() {
        val book = LiveDiscipline8985
        val flat = ReconcileClassifier8144.Inputs8144(emptyList(), emptyMap(), true, emptyList(), emptyList(), hostOpenMints = emptySet())
        val wallet = WalletAccountCache.Evidence(emptyMap(), 2000, true, "owner")
        book.resetForTest8985()
        try {
            book.onLiveBuy8985("coin", "MOONSHOT", "EDGE", 1000, "old")
            val receipt = book.encode8985()
            fun count() = book.openThrough8985("MOONSHOT|EDGE", "owner", 3000)
            fun check(input: ReconcileClassifier8144.Inputs8144 = flat, read: WalletAccountCache.Evidence = wallet,
                      matched: Boolean = true) = book.inventory9224(input, matched, read, "owner", 3000)
            check(read = wallet.copy(complete = false))
            assertEquals(1, count())
            check(read = wallet.copy(owner = "other"))
            assertEquals(1, count())
            check(read = wallet.copy(observedAtMs = 999))
            assertEquals(1, count())
            check(flat.copy(chainComplete = false))
            assertEquals(1, count())
            check(matched = false)
            assertEquals(1, count())
            check(flat.copy(pendingMints = setOf("coin")))
            assertEquals(1, count())
            check(flat.copy(chain = mapOf("coin" to BigInteger.ONE)))
            assertEquals(1, count())
            check(flat.copy(hostOpenMints = setOf("coin")))
            assertEquals(1, count())
            check()
            assertEquals(0, count())
            assertEquals(1, book.openThrough8985("MOONSHOT|EDGE", "other", 3000))
            assertEquals(1, book.openThrough8985("MOONSHOT|EDGE", "owner", 400000))
            assertEquals(receipt, book.encode8985())
            book.onLiveBuy8985("coin", "MOONSHOT", "EDGE", 3001, "new")
            assertEquals(1, count())
            book.onLiveClose8985("coin", 12.0, 3010, "old")
            assertEquals(1, count())
            assertTrue(book.encode8985().contains("pid:new"))
        } finally { book.resetForTest8985() }
    }

    @Test fun nativeLowDepthMayRequestOneReadPerArmedOpportunity() {
        val grab = RunnerGrabLane8343
        assertTrue(grab.lowDepth9224("LANE_LIQ_BELOW_FLOOR_8140_EXPRESS: 0 < 500"))
        assertFalse(grab.lowDepth9224("HOLDER_DISTRIBUTION_PENDING"))
        val fire = "BBYBOTS|test|${System.nanoTime()}"
        assertTrue(grab.claimDepth9224(fire))
        assertFalse(grab.claimDepth9224(fire))
        assertTrue(grab.claimDepth9224("$fire-next"))
        assertFalse(grab.claimDepth9224(""))
    }
}
