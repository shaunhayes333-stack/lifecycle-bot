package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.8711 — 8708 live: 17 of 17 admits at an UNKNOWN stage or with no setup bought the top; none won. */
class Aate8711StageUnreadTest {
    @Test fun anUnreadStageIsNotBoughtLive() {
        assertTrue(LaneAuthority8577.stageUnread8711(null))
        assertTrue(LaneAuthority8577.stageUnread8711(" "))
        assertTrue(LaneAuthority8577.stageUnread8711("unknown"))
        assertFalse(LaneAuthority8577.stageUnread8711("BASE"))
        assertFalse(LaneAuthority8577.stageUnread8711("FRESH_LAUNCH"))
        // superseded by V5.0.9456 — an unread stage is "not read yet" and advisory (per-coin trail-exit grade: UNKNOWN n5,304 +0.3 % vs read
        // n5,388 +0.5 %); was: assertTrue(LaneAuthority8577.binding8577(LaneAuthority8577.LIVE_STAGE_UNREAD_8711))
        assertFalse(LaneAuthority8577.binding8577(LaneAuthority8577.LIVE_STAGE_UNREAD_8711))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        val fn = s.substringAfter("private fun memeEntryState8696(").substringBefore("\n    }\n")
        // superseded by V5.0.9590 — the entry-state path still refused it at LaneAuthority8577:262 although 9456 called it advisory
        // (17 Dec: 18 refusals; the reference coin refused here at 3 s old). An unread stage is counted and never returned.
        // was: fn.indexOf("if (stageUnread8711(stage)) return LIVE_STAGE_UNREAD_8711") after the meme-lane line and before stageLoses8626
        // superseded by V5.0.9806 (R267) — owner 28 Dec 23:14: "we have to have setup and stage at time of buy": with neither the
        // stage nor the launch phase read, a live buy waits again. was: assertFalse(fn.contains("return LIVE_STAGE_UNREAD_8711"))
        assertTrue(fn.contains("if (stageRefuses9806(stage, f?.launchPhase)) {"))
        assertTrue(fn.contains("return LIVE_STAGE_UNREAD_8711"))
        assertTrue("only the meme lanes, after the at-the-high and shape doors",
            fn.indexOf("if (l !in MEME_LANES_8582) return null") in 0 until fn.indexOf("val unread9590 = stageUnread8711(stage)"))
        assertTrue(fn.indexOf("val st = if (unread9590) null else") < fn.indexOf("stageLoses8626(stage"))
    }
}
