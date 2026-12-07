package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate7994WatchFirstTest {
    @Test fun liveMoneyFollowsTheLabels() {
        assertFalse(LiveEdgeGate7877.cellEarnsLive7994(106, -9.5))   // fresh <$10k launches: watched
        assertFalse(LiveEdgeGate7877.cellEarnsLive7994(9, 30.0))     // too few labels yet
        assertTrue(LiveEdgeGate7877.cellEarnsLive7994(11, 8.1))      // $10k-$100k young coins: live
        assertTrue(LiveEdgeGate7877.cellEarnsLive7994(10, 0.0))
        assertFalse(LiveEdgeGate7877.cellEarnsLive7994(50, Double.NaN))
        val g = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        val canonical = g.substringAfter("private fun canonicalRefusal8392(").substringBefore("private val measuredEdgeAdmitted8060")
        val liveStart = canonical.indexOf("if (!paper || rehearsal8393) {")
        val core = canonical.indexOf("val why = liveRefusalCore7970(ts, lane, paper, nowMs, candidateSpecificAdmission8136, genericNative8211, resolvedAdmission, candidateVersion)")
        assertTrue("watch-first belongs to the live/rehearsal block before the same-version core decision", liveStart >= 0 && core > liveStart)
        val live = canonical.substring(liveStart, core)
        // V5.0.8201 — the watch-first refusal is still the gate's last live return (and names an admitted candidate's terminal).
        val call = "watchFirst7994(ts, lane, nowMs, candidateVersion, admission8136, paper)?.let {"
        assertTrue("the exact admission, version and mode reach watch-first", live.contains(call))
        val wf = live.substringAfter(call)
        assertTrue(wf.contains("if (candidateSpecificAdmission8136) admittedTerminal8201(ts, lane, it, candidateVersion)"))
        assertTrue(wf.contains("observeTail7996(ts, lane, it, nowMs); return it"))
        val watch = canonical.indexOf(call)
        assertTrue(watch in liveStart until core)
        val owner = g.substringAfter("private fun watchFirst7994(").substringBefore("// V5.0.8056 — a coin showing")
        assertTrue(owner.contains("SpecialistMiner7972.match7972(ts, l, nowMs, candidateVersion,"))
        assertTrue(owner.contains("if (FdgGate8365.shadowOnly8393()) null else paper9320"))
    }
}
