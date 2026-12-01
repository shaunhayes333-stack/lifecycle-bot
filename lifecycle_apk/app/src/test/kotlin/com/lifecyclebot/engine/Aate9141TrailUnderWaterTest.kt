package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StopMark8288
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9141 — a trail exit whose executed print shows the position under water is released from the stale-mark hold. */
class Aate9141TrailUnderWaterTest {
    @Test fun trail_family() {
        assertTrue(StopMark8288.trailFamily9141("FALLBACK_SHITCOIN_TRAILING_STOP"))
        assertTrue(StopMark8288.trailFamily9141("RAPID_TRAILING_STOP"))
        assertFalse(StopMark8288.trailFamily9141("TRAIL_TAKE_PROFIT_40"))
        assertFalse(StopMark8288.trailFamily9141("PEAK_LOCK_TRAIL"))
        assertFalse(StopMark8288.trailFamily9141("RAPID_CATASTROPHE_STOP"))
        // the stop family itself is unchanged
        assertFalse(StopMark8288.stopFamily8288("TRAILING_STOP"))
    }

    @Test fun released_only_on_a_losing_print() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/StopMark8288.kt").readText()
        assertTrue(src.contains("if (mint.isBlank() || !(stopFamily8288(r9141) || trailFamily9141(r9141))) return false"))
        assertTrue(StopMark8288.confirms8288(-12.0))
        assertFalse("a trail in profit stays held", StopMark8288.confirms8288(4.0))
    }
}
