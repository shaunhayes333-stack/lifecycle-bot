package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.InputLanded9411 as I
import com.lifecyclebot.engine.truth.ProofLanded9409
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9411 — a landed supply, curve reading or birth re-runs a coin whose lanes deferred on that input. */
class Aate9411InputLandedRerunsTest {
    @Test fun theKinds() {
        assertEquals(setOf("MCAP"), I.kinds9411("NATIVE_MCAP_UNHYDRATED_DEFER_8236:MCAP_TOO_LOW \$0"))
        assertEquals(setOf("MCAP"), I.kinds9411("MCAP_UNHYDRATED_DEFER_8190"))
        assertEquals(setOf("LIQ"), I.kinds9411("LANE_LIQ_UNHYDRATED_DEFER_8140_MOONSHOT"))
        assertEquals(setOf("BIRTH"), I.kinds9411("NATIVE_AGE_UNOBSERVED_DEFER_8521"))
        assertEquals(setOf("BIRTH"), I.kinds9411("BIRTH_METADATA_HYDRATING"))
        assertTrue("a refusal on a reading is not a deferral", I.kinds9411("MCAP_TOO_LOW \$1200").isEmpty())
        assertTrue(I.wanted9411(0L, 300_000L))
        assertFalse(I.wanted9411(0L, 300_001L))
        assertFalse(I.wanted9411(null, 5L))
    }

    @Test fun aLandingRerunsOnlyItsInput() {
        var ran = 0
        ProofLanded9409.rerun9409 = { _, _ -> ran++ }
        I.noteOpinions9411("Mint9411A", listOf("NATIVE_AGE_UNOBSERVED_DEFER_8521", "READY"), 1_000L)
        I.landed9411("Mint9411A", I.MCAP_9411, 2_000L)
        assertEquals("a supply does not answer an age deferral", 0, ran)
        I.landed9411("Mint9411A", I.BIRTH_9411, 3_000L)
        assertEquals(1, ran)
        I.landed9411("Mint9411A", I.BIRTH_9411, 4_000L)
        assertEquals("cleared on the re-run", 1, ran)
        I.landed9411("Mint9411Never", I.BIRTH_9411, 4_000L)
        assertEquals(1, ran)
        assertTrue(I.line9411().contains("BIRTH{landedOnDeferred="))
        ProofLanded9409.rerun9409 = null
    }

    @Test fun theWiring() {
        val root = "src/main/kotlin/com/lifecyclebot/engine/"
        assertTrue(File(root + "SpecialistBrainBridge7542.kt").readText().contains("InputLanded9411.noteOpinions9411(ts.mint, out.values.map { it.reason }, now)"))
        assertTrue(File(root + "truth/MintSupply8418.kt").readText().contains("InputLanded9411.landed9411(s.mint, InputLanded9411.MCAP_9411)"))
        assertTrue(File(root + "truth/TokenBirthHydrator7441.kt").readText().contains("InputLanded9411.landed9411(mint, InputLanded9411.BIRTH_9411)"))
        assertTrue(File(root + "truth/CurveReserves7951.kt").readText().contains("InputLanded9411.landed9411(m, InputLanded9411.LIQ_9411)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9411."))
    }
}
