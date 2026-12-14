package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchFacts8840
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9512 smoke 13:06 ANR: the birth walk queue is asked once per mint per gap, and never from the main thread. */
class Aate9512NoMainThreadWalkTest {

    @Test fun aMintIsReAskedOncePerGap() {
        assertTrue(LaunchFacts8840.reAskDue9512(null, 10_000L))
        assertFalse(LaunchFacts8840.reAskDue9512(10_000L, 10_001L))
        assertFalse(LaunchFacts8840.reAskDue9512(10_000L, 10_000L + LaunchFacts8840.RE_ASK_GAP_MS_9512 - 1))
        assertTrue(LaunchFacts8840.reAskDue9512(10_000L, 10_000L + LaunchFacts8840.RE_ASK_GAP_MS_9512))
        // a clock that went backwards asks again rather than waiting forever
        assertTrue(LaunchFacts8840.reAskDue9512(10_000L, 9_000L))
    }

    @Test fun theMainThreadNeverAsksForAWalk() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/TokenBirthHydrator7441.kt").readText()
        val guard = src.indexOf("if (onMainThread9512()) { mainThreadSkipped9512.incrementAndGet(); return }")
        assertTrue(guard > 0)
        assertTrue(guard < src.indexOf("launch9310(ticket)\n    }"))
        val facts = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchFacts8840.kt").readText()
        assertTrue(facts.contains("if (!reAskDue9512(lastReAsk9512[mint], now)) { reAskCooled9512.incrementAndGet(); return }"))
    }
}
