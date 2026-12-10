package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.InputLanded9411 as I
import com.lifecyclebot.engine.truth.ProofLanded9409
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9422 — landed-input re-runs are bounded: three per coin per window, and a cap deferral waits for a verified supply. */
class Aate9422InputRerunBoundTest {
    @Test fun theBound() {
        var ran = 0
        ProofLanded9409.rerun9409 = { _, _ -> ran++ }
        val m = "Mint9422Loop"
        var t = 1_000_000L
        repeat(6) {
            I.noteOpinions9411(m, listOf("LANE_LIQ_UNHYDRATED_DEFER_8140_MOONSHOT"), t)
            I.landed9411(m, I.LIQ_9411, t + 1)
            t += 11_000L
        }
        assertEquals("three re-runs inside the window, then counted", 3, ran)
        I.noteOpinions9411("Mint9422Cap", listOf("NATIVE_MCAP_UNHYDRATED_DEFER_8236:MCAP_TOO_LOW"), 5_000_000L)
        I.landed9411("Mint9422Cap", I.MCAP_9411, 5_000_001L, capReadable9422 = false)
        assertEquals("no supply: the cap cannot be read, no re-run", 3, ran)
        I.landed9411("Mint9422Cap", I.MCAP_9411, 5_000_002L, capReadable9422 = true)
        assertEquals(4, ran)
        assertTrue(I.line9411().contains("capped9422="))
        ProofLanded9409.rerun9409 = null
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/CurveReserves7951.kt").readText()
            .contains("capReadable9422 = MintSupply8418.wholeOrZero8418(m) > 0.0"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9422."))
    }
}
