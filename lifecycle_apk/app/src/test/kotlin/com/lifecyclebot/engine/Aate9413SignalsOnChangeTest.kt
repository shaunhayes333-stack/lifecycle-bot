package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexCoinStack9287
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9413 — a SIGNALS row is written only when a lane's signal changed; the native build's bytes are split by part. */
class Aate9413SignalsOnChangeTest {
    private fun op(lane: String, eligible: Boolean, reason: String, signalAt: Long, gradeable: Boolean = true) =
        SpecialistBrainBridge7542.Opinion(lane, eligible, 60, 60, 0.01, reason, "S", "E", "X", gradeable = gradeable, signalAtMs8535 = signalAt)

    @Test fun onlyTheContentCounts() {
        val a = mapOf("MOONSHOT" to op("MOONSHOT", true, "READY", 1L), "CORE" to op("CORE", false, "NATIVE_SCORE", 1L))
        val sameButLater = mapOf("MOONSHOT" to op("MOONSHOT", true, "READY", 9L), "CORE" to op("CORE", false, "NATIVE_SCORE", 9L))
        val changed = mapOf("MOONSHOT" to op("MOONSHOT", false, "NATIVE_NEAR_HIGH", 9L), "CORE" to op("CORE", false, "NATIVE_SCORE", 9L))
        assertEquals(CortexCoinStack9287.signalsHash9413(a), CortexCoinStack9287.signalsHash9413(sameButLater))
        assertNotEquals(CortexCoinStack9287.signalsHash9413(a), CortexCoinStack9287.signalsHash9413(changed))
        val ungradeable = a + ("TREASURY" to op("TREASURY", false, "X", 1L, gradeable = false))
        assertEquals("an ungradeable lane is not written either way", CortexCoinStack9287.signalsHash9413(a), CortexCoinStack9287.signalsHash9413(ungradeable))
    }

    @Test fun theWiring() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        for (s in listOf("NATIVE_PRE_9413", "NATIVE_INPUTS_9413", "NATIVE_LANES_9413")) assertTrue(s, b.contains("AllocMeter9261.end9263(\"$s\""))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/cortex/CortexCoinStack9287.kt").readText().contains("if (fresh && unchangedSignals9413(key, snapshot)) return snapshot"))
        assertTrue(CortexCoinStack9287.signalsLine9413().startsWith("signalsRows9413{"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9413."))
    }
}
