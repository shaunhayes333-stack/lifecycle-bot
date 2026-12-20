package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9414 — measurement: how many passes read exactly what the coin's previous pass read, and ended at the same gate. */
class Aate9414PassInputsTest {
    @Test fun theFingerprint() {
        val a = PassInputs9414.fold9414(7L, 40, 1.2e-5, 6_000.0, 12_000.0, 55, false, 1_000L)
        assertEquals(a, PassInputs9414.fold9414(7L, 40, 1.2e-5, 6_000.0, 12_000.0, 55, false, 29_999L))
        assertNotEquals("new evidence", a, PassInputs9414.fold9414(8L, 40, 1.2e-5, 6_000.0, 12_000.0, 55, false, 1_000L))
        assertNotEquals("the clock crossed a bucket", a, PassInputs9414.fold9414(7L, 40, 1.2e-5, 6_000.0, 12_000.0, 55, false, 30_001L))
        assertNotEquals("a position opened", a, PassInputs9414.fold9414(7L, 40, 1.2e-5, 6_000.0, 12_000.0, 55, true, 1_000L))
    }

    @Test fun theCounts() {
        PassInputs9414.completed9414("Mint9414", "SUPERVISOR", 5L, "NATIVE_SCORE")
        PassInputs9414.completed9414("Mint9414", "SUPERVISOR", 5L, "NATIVE_SCORE")
        PassInputs9414.completed9414("Mint9414", "SUPERVISOR", 5L, null)
        val l = PassInputs9414.line9414()
        assertTrue(l, l.contains("sameInputsAsPrevious{SUPERVISOR=2}"))
        assertTrue(l, l.contains("ofThoseSameGate{SUPERVISOR=1}"))
    }

    @Test fun fastLaneOriginSeparatesHeardFallbackWithoutUnboundedFireLabels() {
        assertEquals("FAST_LANE_HEARD_NUDGE_9079", PassInputs9414.origin9640(true, "HEARD_NUDGE_9079"))
        assertEquals("FAST_LANE_OTHER", PassInputs9414.origin9640(true, "LAUNCH_PRINTS_8942_999999"))
        assertEquals("CHAIN_ANSWER_8957", PassInputs9414.origin9640(false, "CHAIN_ANSWER_8957"))
        assertEquals("SUPERVISOR", PassInputs9414.origin9640(false, null))
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText().contains("PassInputs9414.completed9414(mint,"))
        val lab = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        for (s in listOf("LABELER_LOOP_MARK_9414", "LABELER_LOOP_REFRESH_9414", "LABELER_LOOP_GRADE_UNPRICED_9414", "LABELER_LOOP_EXPIRE_9414")) assertTrue(s, lab.contains(s))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9414."))
    }
}
