package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateA03SafetyProjectionTest {
    @Test fun confirmed_older_lot_can_only_clean_matching_native_book_and_generation() {
        val match = SpecialistCloseProjection7858::matchesExpectedLotA03
        for (paper in listOf(false, true)) {
            val held = Position(positionId = "older", entryTime = 10_000L, isPaperPosition = paper)
            assertTrue(match(held, paper, paper, "older", 10_001L))
            assertFalse(match(held, !paper, !paper, "older", 10_000L))
            assertFalse(match(held, paper, !paper, "older", 10_000L))
            assertFalse(match(held, paper, paper, "replacement", 10_000L))
            assertTrue(match(held, paper, paper, null, 10_000L))
            assertFalse(match(held, paper, paper, null, 10_001L))
            assertFalse(match(held.copy(positionId = ""), paper, paper, null, 10_000L))
        }
    }

    @Test fun both_stops_send_with_captured_lot_and_only_project_after_exact_settlement() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val sweep = bot.substringAfter("val sweepResultA03 =").substringBefore("swept++")
        val rug = bot.substringAfter("val rugResultA03 =").substringBefore("RUG_SAFETY_NET sell error")
        for (flow in listOf(sweep, rug)) {
            val pinned = flow.indexOf("expectedLot = pos")
            val settled = flow.indexOf(".settled8521()")
            val exact = flow.indexOf("specialistCloseConfirmed8521")
            val projection = flow.indexOf("closeMemeSafetyProjectionsA03")
            assertTrue(pinned >= 0 && settled > pinned && exact > settled && projection > exact)
        }
        assertTrue(bot.substringAfter("private fun closeMemeSafetyProjectionsA03")
            .substringBefore("private fun specialistCloseConfirmed8521").split(
                "isPaper = held.isPaperPosition, expectedLotA03 = held"
            ).size == 3)
    }
}
