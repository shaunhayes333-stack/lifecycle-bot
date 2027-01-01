package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as cd
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.10015 (R419) — owner 1 Jan 18:52: "5 sol. it really should apply where ever it makes sense". A coin at its own top waits
 * until its read flow window holds 5 SOL bought: SHITCOIN and EXPRESS at any age, CORE from 10 minutes. Each coin on its own read.
 */
class Aate10015ThinTopTest {
    private fun wave(buys: Int, buySol: Double, sellSol: Double) = cd.Wave9735(buys, buySol, sellSol, 1.0, Double.NaN)
    private fun min(m: Double) = (m * 60_000.0).toLong()
    private fun at(lane: String, high: Double, buys: Int, bought: Double, sold: Double, ageMin: Double? = 20.0) =
        cd.thinTopWait10015(lane, ageMin?.let { min(it) }, high, wave(buys, bought, sold))

    @Test fun thinCoinsAtTheirTopWait() {
        assertEquals("UXK6kw -2.1 %", cd.THIN_TOP_REASON_10015, at("SHITCOIN", 1.00, 3, 1.22, 2.21))
        assertEquals("CM8HcX +0.5 %, the known cost", cd.THIN_TOP_REASON_10015, at("SHITCOIN", 1.00, 1, 0.98, 0.84))
        assertEquals("a coin hours old", cd.THIN_TOP_REASON_10015, at("shitcoin", 0.99, 4, 2.0, 3.0, 221.0))
        assertEquals(cd.THIN_TOP_REASON_10015, at("EXPRESS", 0.95, 2, 4.99, 0.0, null))
        assertEquals(cd.THIN_TOP_REASON_10015, at("CORE", 1.00, 2, 3.0, 0.0, 10.0))
        assertNull("5 SOL bought is enough", at("SHITCOIN", 1.00, 5, 5.0, 2.0))
        assertNull("below its top", at("SHITCOIN", 0.89, 3, 0.42, 0.91))
    }

    @Test fun theWinnersWithABuyingWaveStillBuy() {
        assertNull("JDwf31 +85.5 %", at("CORE", 1.00, 15, 14.14, 9.01, 3.3))
        assertNull("3d2rAL +105.7 %", at("MOONSHOT", 1.00, 35, 17.25, 9.32))
        assertNull("Bg91dS +7.3 %: MOONSHOT is not held", at("MOONSHOT", 0.96, 14, 4.75, 2.44, 1.4))
        assertNull("8pyD4T +3.3 %", at("MOONSHOT", 1.00, 10, 2.41, 2.28))
        assertNull("613w3A +33.9 %", at("MOONSHOT", 0.89, 3, 0.42, 0.91))
    }

    @Test fun youngCoreKeepsItsOwnBarAndAnUnreadWaveIsNotThin() {
        assertNull("R415 owns a young CORE coin", at("CORE", 1.00, 2, 1.0, 0.0, 9.9))
        assertNull("CORE of unread age", at("CORE", 1.00, 2, 1.0, 0.0, null))
        assertNull("no wave", cd.thinTopWait10015("SHITCOIN", min(20.0), 1.0, null))
        assertNull("no trade observed", cd.thinTopWait10015("SHITCOIN", min(20.0), 1.0, wave(0, 0.0, 0.0)))
        assertNull("height unread", at("SHITCOIN", Double.NaN, 1, 1.0, 0.0))
        assertEquals("the admission keeps it", cd.THIN_TOP_REASON_10015, cd.executionChartWait9882(cd.THIN_TOP_REASON_10015))
        assertEquals(cd.THIN_TOP_REASON_10015, cd.Note(1L, "read", null, coreWait10008 = cd.THIN_TOP_REASON_10015).wait)
    }
}
