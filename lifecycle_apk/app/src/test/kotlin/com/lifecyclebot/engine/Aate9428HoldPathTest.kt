package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PositionExcursion8082 as X
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9428 — every live sell row carries its hold's path (change points of >= 0.5 points or 15 s), for the give-back backtest. */
class Aate9428HoldPathTest {
    @Test fun changePointsInOrder() {
        val p = X.HoldPath9428()
        assertTrue(p.add(1_000L, 0.0))
        assertTrue("a small move inside 15 s is not a point", !p.add(2_000L, 0.3))
        assertTrue(p.add(3_000L, 24.1))
        assertTrue("15 s heartbeat", p.add(18_000L, 24.2))
        assertTrue(!p.add(17_000L, -5.0))   // out of order: dropped
        assertTrue(p.add(19_000L, -5.3))
        assertEquals("0:0.0;2:24.1;17:24.2;18:-5.3", X.pathText9428(p.points(), 1_000L))
        assertEquals("from the first point when the entry is unknown", "0:0.0;2:24.1;17:24.2;18:-5.3", X.pathText9428(p.points(), 0L))
        assertEquals("", X.pathText9428(emptyList(), 1L))
        assertTrue(X.pathText9428(p.points(), 1_000L, truncated = true).endsWith(";~"))
    }

    @Test fun observedHoldHasAPath() {
        X.clearForTest()
        X.observe("p9428", 1.0, "T", 10_000L)
        X.observe("p9428", 12.0, "T", 11_000L)
        assertEquals("0:1.0;1:12.0", X.path9428("p9428", 10_000L))
        X.clearForTest()
    }

    @Test fun theWiring() {
        val j = File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        assertTrue(j.contains(".plus(com.lifecyclebot.engine.truth.PositionExcursion8082.HOLD_COLUMNS_9397).plus(com.lifecyclebot.engine.truth.PositionExcursion8082.PATH_COLUMNS_9428)"))
        assertTrue(j.contains("x.path9428(e.positionId, e.entryTsMs)).map { it.csvEscape() }"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionExcursion8082.kt").readText().contains("try { archivePath9428(positionId) } catch (_: Throwable) {}"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9428."))
    }
}
