package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.RepeatReady9176
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9176 — a coin's READY 15 min+ after its first is a repeat; a LIVE repeat on a proven-losing repeat record is refused. */
class Aate9176RepeatReadyTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val min = 60_000L

    @Before fun reset() { RepeatReady9176.resetForTests9176() }
    @After fun clean() { RepeatReady9176.resetForTests9176() }

    @Test fun onlyARepeatIsFiled() {
        assertEquals("LO", RepeatReady9176.side9176(8.0))
        assertEquals("HI", RepeatReady9176.side9176(16.0))
        assertEquals("LO", RepeatReady9176.side9176(Double.NaN))
        RepeatReady9176.fileForTest9176("coinA", "MOONSHOT", 4.0, -10.0, 1_000L)            // the first READY: marks only
        RepeatReady9176.fileForTest9176("coinA", "MOONSHOT", 4.0, -10.0, 1_000L + 10 * min) // inside 15 min: not a repeat
        assertNull(RepeatReady9176.recordForTest9176("MOONSHOT", 4.0))
        RepeatReady9176.fileForTest9176("coinA", "MOONSHOT", 4.0, -10.0, 1_000L + 20 * min) // a repeat
        assertEquals(1.0, RepeatReady9176.recordForTest9176("MOONSHOT", 4.0)!![0], 1e-9)
        assertNull("not a meme lane", RepeatReady9176.recordForTest9176("QUALITY", 4.0))
    }

    @Test fun aPooledWarningRequiresARepeatOfTheSameLaneAndSetup() {
        for (i in 0 until 40) {
            RepeatReady9176.fileForTest9176("m$i", "EXPRESS", 3.0, 5.0, 1_000L)
            RepeatReady9176.fileForTest9176("m$i", "EXPRESS", 3.0, if (i % 4 == 0) 2.0 else -12.0, 1_000L + 30 * min)
        }
        assertTrue(RepeatReady9176.losing9176(RepeatReady9176.recordForTest9176("EXPRESS", 3.0)))
        assertFalse("the HI side has no record", RepeatReady9176.losing9176(RepeatReady9176.recordForTest9176("EXPRESS", 30.0)))
        val t0 = 10_000_000L
        assertNull("a first READY is never refused", RepeatReady9176.liveCheck9176("live1", "EXPRESS", 3.0, t0))
        assertNull("inside 15 min", RepeatReady9176.liveCheck9176("live1", "EXPRESS", 3.0, t0 + 5 * min))
        assertNull(RepeatReady9176.liveCheck9176("live1", "EXPRESS", 3.0, t0 + 20 * min, "OTHER_SETUP"))
        assertNotNull(RepeatReady9176.liveCheck9176("live1", "EXPRESS", 3.0, t0 + 20 * min))
        assertNull("a high forecast is judged on its own side", RepeatReady9176.liveCheck9176("live1", "EXPRESS", 30.0, t0 + 21 * min))
        assertTrue(RepeatReady9176.statusLine9176().contains("pooledWarnings=1"))
    }

    @Test fun itIsAVerifiedRecordDoorWiredThroughLearningAndReplay() {
        assertTrue(CandidateAdmission8136.verifiedRecordDoor8650(RepeatReady9176.REASON_9176))
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("if (c.live && c.repeatReady9176 != null && doorBinds8393(RepeatReady9176.REASON_9176)) {"))
        assertTrue(adm.contains("RepeatReady9176.liveCheck9176(ts.mint, lane, edge8874?.predPct, nowMs, selected ?: nativeIdentity8650)"))
        assertTrue(src("engine/truth/EdgeModel8537.kt").contains("RepeatReady9176.learn9176(s.mint, s.raw.lane, s.pred, s.admitted, netPct, s.atMs)"))
        val replay = src("engine/truth/DatasetReplay8863.kt")
        assertTrue(replay.contains("{ o -> RepeatReady9176.seedRow8863(o) }"))
        assertTrue(replay.contains("RepeatReady9176.readSeed9043(input)") && replay.contains("RepeatReady9176.writeSeed9043(out)") &&
            replay.contains("RepeatReady9176.clearSeed9043()"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("RepeatReady9176.statusLine9176()"))
    }
}
