package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.SolTrend8798
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9829 — the creator's record the playbook and the Cortex read comes from the bot's own decoded launches when Helius has
 * none, and the SOL trend survives a restart.
 */
class Aate9829CreatorAndSolTrendTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theCreatorFactsComeFromItsRecordAsOfBirth() {
        val first = LaunchFacts8840.creatorFacts9829(Triple(0, 0, 0))
        assertEquals(1.0, first.first, 0.0)
        assertTrue("no prior launch: no rate", first.second.isNaN())
        assertFalse(first.third)
        val serial = LaunchFacts8840.creatorFacts9829(Triple(4, 1, 2))
        assertEquals(5.0, serial.first, 0.0)
        assertEquals(0.5, serial.second, 1e-12)
        assertTrue("two dumps seen: a known rugger", serial.third)
        assertFalse(LaunchFacts8840.creatorFacts9829(Triple(3, 0, 1)).third)
    }

    @Test fun aCoinWhoseCreateWasHeardHasARecord() {
        val mint = "Mint9829CreatorRecordPump0000000000000pump"
        assertNull(LaunchFacts8840.creatorRecord9829(mint))
        LaunchFacts8840.onCreate8840(mint, "Creator9829Wallet", "")
        assertEquals(Triple(0, 0, 0), LaunchFacts8840.creatorRecord9829(mint))
    }

    @Test fun thePlaybookAndTheVoterReadIt() {
        val p = src("engine/cortex/LanePlaybook7907.kt")
        assertTrue(p.contains("?.tokensCreated?.toDouble() ?: seenCreator9829?.first ?: Double.NaN,"))
        assertTrue(p.contains("devKnownRugger = creator?.isKnownRugger == true || seenCreator9829?.third == true,"))
        assertTrue(src("engine/cortex/CortexVoters7885.kt").contains("?: com.lifecyclebot.engine.truth.LaunchFacts8840.creatorRecord9829(ts.mint)?.let { (it.first + 1).toDouble() }"))
    }

    @Test fun theSolTrendFileIsReadBackInsideTheRing() {
        val now = 30_000_000L
        val rows = SolTrend8798.parse9829("${now - 60}\t100.0\n${now - 2_000}\t90.0\nbad\n${now}\t-1\n${now - 1}\t101.5\n", now)
        assertEquals(listOf((now - 60) to 100.0, (now - 1) to 101.5), rows)
    }
}
