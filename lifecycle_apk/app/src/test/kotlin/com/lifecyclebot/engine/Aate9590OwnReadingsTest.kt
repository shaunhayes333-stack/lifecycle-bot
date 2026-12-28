package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.truth.CostLedger7962
import com.lifecyclebot.engine.truth.NetEdge8030
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9590 (R168) — a missing or misdated reading is not evidence about a coin, and a multiple of the cost estimate is not a veto. */
class Aate9590OwnReadingsTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()
    private val now = 1_797_440_000_000L

    @Test fun anUnreadStageIsCountedAndNeverReturnedAsARefusal() {
        val fn = src("truth/LaneAuthority8577.kt").substringAfter("private fun memeEntryState8696(").substringBefore("\n    }\n")
        // superseded by V5.0.9806 (R267) — owner 28 Dec 23:14: "we have to have setup and stage at time of buy". With neither the
        //    stage nor a launch's launch phase read, a LIVE meme buy waits; a launch read by its phase is still counted here.
        assertTrue(fn.contains("if (stageRefuses9806(stage, f?.launchPhase)) {"))
        assertTrue(fn.contains("return LIVE_STAGE_UNREAD_8711"))
        assertTrue(fn.contains("if (unread9590) stageUnreadPassed9590.incrementAndGet()"))
        assertTrue("no stage record is read for an unread stage", fn.contains("val st = if (unread9590) null else"))
        // superseded by V5.0.9651 (21 Dec directive §13): aggregate stage loss is shadow telemetry only, never an independent per-token veto.
        assertTrue("adverse control: a read stage's losing record is counted in shadow telemetry",
            fn.contains("aggregateStageShadow9651.incrementAndGet()"))
        assertTrue(src("DiagnosisBrief8438.kt").contains("LaneAuthority8577.stageUnreadLine9590()"))
    }

    @Test fun theHourMoveIsDatedByItsOwnClock() {
        assertTrue(LanePlaybook7907.hourOwnClockFresh9590(now - 60_000L, now))
        assertTrue(LanePlaybook7907.hourOwnClockFresh9590(now - 15L * 60_000L, now))
        assertFalse("never stamped", LanePlaybook7907.hourOwnClockFresh9590(0L, now))
        assertFalse("stale", LanePlaybook7907.hourOwnClockFresh9590(now - 15L * 60_000L - 1L, now))
        assertFalse("from the future", LanePlaybook7907.hourOwnClockFresh9590(now + 1L, now))
        val pb = src("cortex/LanePlaybook7907.kt").substringAfter("fun resolvedChg1h8399(").substringBefore("\n    }\n")
        assertTrue(pb.contains("hourOwnClockFresh9590(ts.hourChangeObservedAtMs8506, nowMs)) ts.lastPriceChange1h else Double.NaN"))
        assertTrue("the classifier's own resolved hour is still used first", pb.contains("lastF8399[ts.mint]?.let"))
    }

    @Test fun theEntryBarIsTheCoinsOwnMoveCoveringItsOwnTrip() {
        assertEquals(1.0, CostLedger7962.margin8391("EXPRESS", 0.05, 4.0), 0.0)
        val m = NetEdge8030.margin8391("EXPRESS", 0.05, 4.0)
        assertTrue("a move that covers its own trip clears", NetEdge8030.entryClears8030(4.0, 4.0, m))
        assertTrue(NetEdge8030.entryClears8030(5.0, 4.0, m))
        assertFalse("adverse control: a move under its own cost is still refused", NetEdge8030.entryClears8030(3.9, 4.0, m))
        assertFalse("an unknown cost never clears", NetEdge8030.entryClears8030(9.0, Double.NaN, m))
        assertFalse("an unknown move never clears", NetEdge8030.entryClears8030(Double.NaN, 4.0, m))
    }
}
