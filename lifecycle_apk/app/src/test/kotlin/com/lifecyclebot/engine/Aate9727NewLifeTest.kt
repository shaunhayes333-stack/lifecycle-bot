package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.LaunchEvidence8136
import com.lifecyclebot.engine.truth.LaunchLifecycle8136
import com.lifecyclebot.engine.truth.LaunchLifecycle8136.Stage8136
import com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401
import com.lifecyclebot.engine.truth.StrategyMove8153
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9727 (P1-04) — a coin that faded and then built a base is judged on the base, not on the pump it had before. */
class Aate9727NewLifeTest {
    private val halfHour = 30L * 60_000L

    /** A coin that peaked at 10 forty minutes ago, then traded one mark a minute at [marks] (oldest first). */
    private fun coin(now: Long, marks: List<Double>, last: Double) =
        TokenState(("Life9727" + System.nanoTime()).padEnd(40, 'A') + "pump").apply {
            history.addLast(Candle(now - 40 * 60_000L, 10.0, 0.0, 0.0, 0.0))
            marks.forEachIndexed { i, px -> history.addLast(Candle(now - (marks.size - i) * 60_000L, px, 0.0, 0.0, 0.0)) }
            lastPrice = last; lastPriceUpdate = now
        }

    private fun phase(ts: TokenState, now: Long): LaunchPhaseAuthority7401.Phase {
        LaunchPhaseAuthority7401.snapshot(ts.apply { }, now, halfHour)   // the peak is remembered from the first look
        return LaunchPhaseAuthority7401.snapshot(ts, now, halfHour).phase
    }

    @Test fun aCoinHoldingABaseIsNoLongerCalledFaded() {
        val now = System.currentTimeMillis()
        val base = coin(now, List(14) { if (it % 2 == 0) 4.0 else 4.6 }, 4.5)
        assertEquals(4.6, StrategyMove8153.baseHighOf9727(base, 4.5, now)!!, 1e-9)
        assertNotEquals(LaunchPhaseAuthority7401.Phase.POST_PUMP_FADE, phase(base, now))
    }

    @Test fun aCoinStillFallingOrFallingOutOfItsBaseIsFaded() {
        val now = System.currentTimeMillis()
        val falling = coin(now, List(14) { 9.0 - it * 0.55 }, 1.8)
        assertNull(StrategyMove8153.baseHighOf9727(falling, 1.8, now))
        assertEquals(LaunchPhaseAuthority7401.Phase.POST_PUMP_FADE, phase(falling, now))
        val broken = coin(now, List(14) { if (it % 2 == 0) 4.0 else 4.6 }, 3.2)   // inside the range rule, 30 % under the base's high
        assertEquals(LaunchPhaseAuthority7401.Phase.POST_PUMP_FADE, phase(broken, now))
        val thin = coin(now, List(4) { 4.0 }, 4.0)                                  // four minutes is not a base
        assertEquals(LaunchPhaseAuthority7401.Phase.POST_PUMP_FADE, phase(thin, now))
    }

    private fun ev(at: Long, fade: Boolean, based: Boolean, migrated: Boolean = false) = LaunchLifecycle8136.Evidence8136(
        at, 1_800_000L, migrated, LaunchEvidence8136.Provenance8136.SWAP_RECORDS, 3, 3, 60.0, true, false, 1.2, fade, based)

    @Test fun distributionEndsOnlyWithABaseAndNeverBecomesALaunchAgain() {
        val l = LaunchLifecycle8136
        val faded = l.advance8136(null, ev(1_000L, fade = true, based = false), 1_000L)
        assertEquals(Stage8136.DISTRIBUTION, faded.stage)
        assertNull("no lane is handed a fading coin", l.sniperRoute8136(faded, 5_000.0, false, 10_000.0).handoffLane)
        assertEquals("a quiet read is not a base", Stage8136.DISTRIBUTION, l.advance8136(faded, ev(2_000L, false, false), 2_000L).stage)
        assertEquals("a base that is falling is a fade", Stage8136.DISTRIBUTION, l.advance8136(faded, ev(2_000L, true, true), 2_000L).stage)
        val next = l.advance8136(faded, ev(3_000L, false, true), 3_000L)
        assertEquals(Stage8136.EXPANDING, next.stage)
        assertEquals(3_000L, next.enteredAt8136(Stage8136.EXPANDING))
        assertNull(next.enteredAt8136(Stage8136.DISTRIBUTION))
        assertEquals("SHITCOIN", l.sniperRoute8136(next, 5_000.0, false, 10_000.0).handoffLane)
        assertEquals(Stage8136.CONTINUATION, l.advance8136(faded, ev(3_000L, false, true, migrated = true), 3_000L).stage)
        assertEquals("it can fade again", Stage8136.DISTRIBUTION, l.advance8136(next, ev(4_000L, true, false), 4_000L).stage)
    }
}
