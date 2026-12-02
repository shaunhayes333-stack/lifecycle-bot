package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LpStateRecord8725
import com.lifecyclebot.engine.truth.MicroCapHolders9138
import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9185 — owner, 2 Dec 13:22: "rugged three times". The pocket (9177 / 9178) and the LP record (9163) answered the holder,
 * LP lock / ownership, LP band and micro-cap concentration doors on hour labels that keep the last mark before a price
 * vanishes. None of them answers a safety door now.
 */
class Aate9185SafetyDoorsStandTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val coin = "Nu4Q4wsxPsGpz5shrg3LJgJtTcbBvUgZ7AwXKZ1iMDN"

    @Test fun noSafetyDoorIsAnswered() {
        assertFalse(ReadyPocket9161.SAFETY_ANSWERED_9185)
        ReadyPocket9161.resetForTests9161()
        try {
            val now = System.currentTimeMillis()
            ReadyPocket9161.carryForTest9177(coin, now)
            ReadyPocket9161.venueForTest9184(coin, 4.0)
            assertFalse("top-10", ReadyPocket9161.answersTop10Pure9177(true, null))
            assertEquals("TOP_HOLDER_CONCENTRATION", ReadyPocket9161.answerHolder9177("TOP_HOLDER_CONCENTRATION", coin, now))
            assertFalse("LP on any venue", ReadyPocket9161.carriesLp9184(coin, now))
            val unlocked = LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.BLOCKED, "LP_UNLOCKED_CONFIRMED_8522", "d")
            assertSame(unlocked, ReadyPocket9161.answerLp9178(unlocked, coin, now, raw = false))
            assertEquals("HARD_BLOCK:LP only 0%", ReadyPocket9161.answerLpBand9178("HARD_BLOCK:LP only 0%", listOf("LP only 0% locked"), coin, now))
            assertFalse(ReadyPocket9161.pocketShape9178(coin, now))
            assertFalse(MicroCapHolders9138.pocketAnswers9177(ReadyPocket9161.KIND_9161, MicroCapHolders9138.Verdict9138.CONCENTRATED))
            LpStateRecord8725.markCellForTest9163(coin, now)
            assertSame("the LP record lifts nothing", unlocked, LpStateRecord8725.answer9163(unlocked, coin, now))
            assertFalse(LpStateRecord8725.safetyBandLifted9163(coin, now))
        } finally { ReadyPocket9161.resetForTests9161() }
    }

    @Test fun wired() {
        val lp = src("engine/truth/LpStateRecord8725.kt")
        assertTrue(lp.contains("if (!ReadyPocket9161.SAFETY_ANSWERED_9185) return r"))
        assertTrue(lp.indexOf("if (!ReadyPocket9161.SAFETY_ANSWERED_9185) return r") < lp.indexOf("val out = lift9163(r, carriesCell9163(mint, nowMs), blockedPays9163())"))
        assertTrue(src("engine/truth/MicroCapHolders9138.kt").contains("ReadyPocket9161.SAFETY_ANSWERED_9185 && kind == ReadyPocket9161.KIND_9161"))
    }
}
