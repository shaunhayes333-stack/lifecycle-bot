package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EpisodeReturns9496
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Episode
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Stage
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Basis
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Event
import org.junit.Assert.*
import org.junit.Test

class Aate9496EpisodeReturnsTest {
    private fun row(id: String, start: Long, end: Long, pct: Double, net: Double = pct / 100.0,
                    mode: String = "LIVE", cost: Double = 1.0) =
        Episode(id, mode, "mint", 1, "CORE", 1, start).apply {
            positionId = "$mode:mint:$id"
            events.add(Event(Stage.FILL, "CONFIRMED", "", Basis.REALISED, start, cost, lane))
            events.add(Event(Stage.DISPOSITION, "TERMINAL", if (mode == "LIVE") "LIVE_FINALIZED" else "PAPER_SIMULATED",
                Basis.REALISED, end, net, lane))
            events.add(Event(Stage.DISPOSITION, "RETURN_PCT", "", Basis.REALISED, end, pct, lane))
        }

    @Test fun aReportedLossWithDifferentFillBasisRemainsVisible() {
        val r = EpisodeReturns9496.check(listOf(row("1", 10, 20, -14.439867629493072, -.007555217, cost = .050603087),
            row("2", 11, 22, -14.439867629493072, -.007555217, cost = .052321927)), 30, "LIVE")
        assertEquals(1, r.conflicts)
        assertEquals(-.007555217, r.conflictSol, 1e-12)
        assertEquals(1, r.early.losses)
    }

    @Test fun separateModesCrossingsAndDuplicateIdsFromClosedDrawdown() {
        val data = listOf(row("a", 1, 5, 25.0), row("b", 1, 20, 80.0), row("p", 4, 5, 500.0, mode = "PAPER"),
            row("c", 21, 41, 201.0), row("d", 20, 31, 200.0), row("e", 20, 39, -10.0),
            row("f", 20, 37, 5.0), row("z", 20, 36, -10.0), row("z", 20, 38, 20.0))
        val r = EpisodeReturns9496.check(data, 20, "LIVE")
        assertEquals(1, r.early.target)
        assertEquals(1, r.crossing)
        assertEquals(1, r.later.target)
        assertEquals(1, r.later.larger)
        assertEquals(1, r.later.below25)
        assertEquals(2, r.missing)
        assertEquals(.1, r.later.drawdown, 1e-9)
        assertEquals(1, EpisodeReturns9496.check(data, 20, "PAPER").early.larger)
    }
}
