package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ProofLanded9409 as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9423 — proof-landing re-runs are bounded to three per coin per five minutes. */
class Aate9423ProofRerunBoundTest {
    @Test fun theBound() {
        var ran = 0
        P.rerun9409 = { _, _ -> ran++ }
        val now = System.currentTimeMillis()
        SafetyProofPriority8310.noteDeferred8310("Mint9423", "TEST", now)
        repeat(5) { P.landed9409("Mint9423", now + it * 1_000L) }
        assertEquals(3, ran)
        assertTrue(P.line9409().contains("capped9423="))
        P.rerun9409 = null
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9423."))
    }
}
