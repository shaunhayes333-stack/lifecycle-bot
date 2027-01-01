package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.HeliusCurveTape8354.Source8354
import com.lifecyclebot.network.HeliusCurveTape8354.Transport8354
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * V5.0.10017 (R198 amended) — owner 1 Jan 2027: "Use Helius when late", then "helius is the core". Helius's program stream
 * carries the trade tape whenever it has a transport; the free node carries it only while Helius has none.
 *
 * 1 Jan: at 3:21 AM (5.0.9973) the free node carried 72,534 trades in 14.5 min. From 1:57 PM it ran late and 9757 switched
 * Helius's whole stream off with it (LINK_OVERLOADED_9757) while Helius's own trades came in under a second; at 6:17 PM the
 * tape held 709 trades in 5.6 min.
 */
class Aate10017HeliusIsTheCoreTest {
    private val d = HeliusCurveTape8354

    @Test fun heliusCarriesWhetherOrNotTheFreeNodeDelivers() {
        val logs = Source8354.HELIUS_PROGRAM to Transport8354.LOGS
        val enhanced = Source8354.HELIUS_PROGRAM to Transport8354.ENHANCED
        assertEquals(logs, d.feedOf10017(logs, freeCarries = true))
        assertEquals(logs, d.feedOf10017(logs, freeCarries = false))
        assertEquals(enhanced, d.feedOf10017(enhanced, freeCarries = true))
    }

    @Test fun theFreeNodeCarriesOnlyWhileHeliusHasNoTransport() {
        val none = Source8354.HELIUS_PER_MINT to Transport8354.NONE
        assertEquals(Source8354.HELIUS_PROGRAM to Transport8354.FREE_NODE, d.feedOf10017(none, freeCarries = true))
        assertEquals(none, d.feedOf10017(none, freeCarries = false))
    }

    @Test fun heliusIsDecidedByItsOwnBudgetsNotByTheFreeNode() {
        // over the credit share or in the byte governor's hold, Helius has no transport, and then the free node backs it
        assertEquals(Source8354.HELIUS_PER_MINT to Transport8354.NONE,
            d.decide8354(false, 0, inFallbackHold = false, affordable = false, enhancedOk = true, sharedUp = true))
        assertEquals(Source8354.HELIUS_PROGRAM to Transport8354.LOGS,
            d.decide8354(false, 0, inFallbackHold = false, affordable = true, enhancedOk = true, sharedUp = true))
    }
}
