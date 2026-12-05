package com.lifecyclebot.engine.sell

import com.lifecyclebot.data.Position

/** Dispatch and finality use the lot that requested the sale, including on same-mint re-entry. */
internal object SellLot {
    fun matches(expected: Position, current: Position): Boolean {
        if (expected === current) return true
        if (expected.isPaperPosition != current.isPaperPosition) return false
        if (expected.positionId.isNotBlank()) return expected.positionId == current.positionId
        return expected.entryTime > 0L && expected.entryTime == current.entryTime
    }

    class Dispatch(val lot: Position, val atMs: Long)
}
