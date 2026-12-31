package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.10001 (R517) — Axon (SHITCOIN, 5.0.9986 live): peak +9.7 %, its held quote read +6.7 % from 698 s to 827 s and -3.0 % at
 * 840 s; the break-even floor sold on that first red quote at -3.4 %. A newer read of the coin's own venue under the floor, net of
 * its round trip, now sells at once. A live coin's quick take sets no second tier beside its own lock.
 */
class Aate10001FloorVenueReadTest {
    @Test fun aVenueReadUnderTheFloorNetOfItsRoundTripSells() {
        // floor at break even (0 % net); round trip 2.5 %
        assertTrue(LiveProfitLock9499.venueBreaks10001(0.0, 2.0, 2.5))     // +2.0 % gross is -0.5 % net: under
        assertFalse(LiveProfitLock9499.venueBreaks10001(0.0, 3.0, 2.5))    // +3.0 % gross is +0.5 % net: over
        assertFalse(LiveProfitLock9499.venueBreaks10001(0.0, 2.0, Double.NaN))   // no round trip priced: the quote decides
        assertFalse(LiveProfitLock9499.venueBreaks10001(Double.NaN, -5.0, 2.5))   // no floor armed
    }

    @Test fun theVenueReadIsCheckedBeforeTheQuoteWaitsAndOnlyWhenNewer() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/LiveProfitLock9499.kt").readText()
        val offer = src.substringAfter("fun offer(ts: TokenState, p: ProfitReturn9465?, now: Long")
        assertTrue(offer.indexOf("if (venueFloor10001(ts, lot, p, now, sell)) return") in 0 until offer.indexOf("waiting.incrementAndGet()"))
        assertTrue(src.contains("if (p != null && at <= p.markAtMs) return false   // the held quote is as new: it decides"))
    }

    @Test fun aLiveQuickTakeHasNoSecondTierAndEverySaleKeepsItsClock() {
        val bs = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("!ts.position.isPaperPosition -> Double.POSITIVE_INFINITY"))
        assertFalse(bs.contains("CoinExit9452.ownTake9983"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("every live sale, 6 h:"))
    }
}
