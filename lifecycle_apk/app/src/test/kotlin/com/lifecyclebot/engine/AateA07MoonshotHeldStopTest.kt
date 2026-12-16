package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.truth.NativeEntryContext9320
import com.lifecyclebot.v3.scoring.MoonshotTraderAI as Moon
import org.junit.Assert.assertEquals
import org.junit.Test

class AateA07MoonshotHeldStopTest {
    @Test fun stale_native_generation_cannot_fire_stop_for_held_lot_but_exact_and_legacy_protection_remain() {
        val mint = "MOON_HELD_STOP_A07_${System.nanoTime()}"
        val now = System.currentTimeMillis()
        fun native(id: String, paper: Boolean) = Moon.MoonshotPosition(
            mint = mint, symbol = "MOON07", entryPrice = 1.0, entrySol = 1.0,
            entryTime = now, takeProfitPct = 200.0, stopLossPct = -15.0,
            marketCapUsd = 100_000.0, liquidityUsd = 50_000.0, entryScore = Double.NaN,
            spaceMode = Moon.SpaceMode.LUNAR, isPaperMode = paper,
            entryContext9320 = NativeEntryContext9320.Context(id, mint, paper, "attempt:$id", now, now, true, lane = "MOONSHOT"),
        )
        fun held(id: String, paper: Boolean = false) = Position(positionId = id, isPaperPosition = paper)
        try {
            val live = native("live-old", false)
            val paper = native("paper-old", true)
            Moon.addPosition(live)
            Moon.addPosition(paper)
            for (book in listOf(false, true)) {
                val id = if (book) "paper-old" else "live-old"
                val row = if (book) paper else live
                val markBefore = row.lastSeenPrice
                assertEquals(Moon.ExitSignal.HOLD, Moon.checkExit(mint, 0.70, book, held("replacement", book)))
                assertEquals(markBefore, row.lastSeenPrice, 0.0)
                assertEquals(Moon.ExitSignal.HOLD, Moon.checkExit(mint, 0.70, book, held(id, !book)))
                assertEquals(Moon.ExitSignal.STOP_LOSS, Moon.checkExit(mint, 0.70, book, held(id, book)))
                assertEquals(Moon.ExitSignal.STOP_LOSS, Moon.checkExit(mint, 0.70, book, held("", book)))
            }
        } finally {
            Moon.evictGhost(mint)
        }
    }
}
