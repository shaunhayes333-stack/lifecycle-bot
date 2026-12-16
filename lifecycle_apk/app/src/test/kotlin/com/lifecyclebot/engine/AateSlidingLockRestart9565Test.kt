package com.lifecyclebot.engine

import com.lifecyclebot.data.PositionSlidingLock9565
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AateSlidingLockRestart9565Test {
    private val receipt = PositionSlidingLock9565("mint", "lot", 1000, "MOONSHOT", true, 12.0, 2000, 0.0001)

    @Test fun restoredLevelRequiresNewVerifiedMarkAndSameCostBasis() {
        val copy = PositionSlidingLock9565.fromJson9565(JSONObject(receipt.toJson9565()!!.toString()))!!
        assertEquals(receipt, copy)
        assertFalse(copy.matches("mint", "new-lot", 1000, "MOONSHOT"))
        assertFalse(copy.matches("mint", "lot", 1000, "QUALITY"))
        assertFalse(copy.matches("other-mint", "lot", 1000, "MOONSHOT"))
        assertNull(copy.floorForNewMark(2000, 0.0001, 18.3))
        assertNull(copy.floorForNewMark(2001, 0.0002, 18.3))
        assertNull(copy.floorForNewMark(2001, 0.0001, 10.0))
        assertEquals(12.0, copy.floorForNewMark(2001, 0.0001, 18.3)!!, 0.0)
    }

    @Test fun aRestartRestoresTheLevelNotTheOldTrigger() {
        val book = ProfitFloorBook9499()
        book.restoreLevel9565("same-lot", 12.0)
        assertFalse(book.stillDue("same-lot", 2000, 3000, 3000, 8.0))
        assertNull(book.observe("same-lot", 3000, 3000, 16.0, 18.3, 0.5, 3000))
        assertEquals(4000L, book.observe("same-lot", 4000, 4000, 8.0, 18.3, 0.5, 3000))
        assertFalse(book.stillDue("same-lot", 4000, 4500, 4500, 15.0))
        assertEquals(12.0, book.saved("same-lot")!!, 0.0)
    }

    @Test fun savedStyleStillStandsAsideWhenForecastIsIneligible() {
        val saved = ExitStyle9175.standsAsideForTest9352
        try {
            ExitStyle9175.standsAsideForTest9352 = true
            assertFalse(ExitStyle9175.slidesLive9499("lot", "mint", "MOONSHOT", 1000, receipt))
        } finally {
            ExitStyle9175.standsAsideForTest9352 = saved
        }
    }

    @Test fun staleAndMalformedCheckpointCannotSupplyANewFloor() {
        assertNull(PositionSlidingLock9565.fromJson9565(JSONObject().put("schema", 99)))
        assertNull(receipt.copy(floorMarkAtMs = 999).floorForNewMark(3000, 0.0001, 18.3))
        assertNull(receipt.copy(unitCost = Double.NaN).floorForNewMark(3000, 0.0001, 18.3))
        val book = ProfitFloorBook9499()
        book.restoreLevel9565("same-lot", 12.0)
        book.restoreLevel9565("same-lot", 7.0)
        assertNull(book.observe("same-lot", 3000, 8001, 8.0, 18.3, 0.5, 3000))
        assertEquals(12.0, book.saved("same-lot")!!, 0.0)
    }
}
