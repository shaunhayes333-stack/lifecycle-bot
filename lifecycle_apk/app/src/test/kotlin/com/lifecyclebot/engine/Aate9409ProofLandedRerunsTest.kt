package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ProofLanded9409 as P
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9409 — a landed proof re-runs a coin whose buy deferred on a proof in the last 120 s. */
class Aate9409ProofLandedRerunsTest {
    @Test fun theWindow() {
        assertTrue(P.wanted9409(0L))
        assertTrue(P.wanted9409(120_000L))
        assertFalse("deferred too long ago", P.wanted9409(120_001L))
        assertFalse("never deferred", P.wanted9409(null))
        assertFalse(P.wanted9409(-1L))
        var ran: String? = null
        P.rerun9409 = { m, _ -> ran = m }
        SafetyProofPriority8310.noteDeferred8310("MintDeferred9409", "TEST")
        P.landed9409("MintDeferred9409")
        assertTrue(ran == "MintDeferred9409")
        ran = null
        P.landed9409("MintNeverDeferred9409")
        assertTrue(ran == null)
        P.rerun9409 = null
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TicketRetry8327.kt").readText().contains("com.lifecyclebot.engine.truth.ProofLanded9409.landed9409(mint)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText().contains("ProofLanded9409.landed9409(mint)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText().contains("fastLaneEvaluate7277(mint, cfg, \"PROOF_LANDED_9409\", onceKey = \"\$mint|9409|\$slot\")"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9409."))
    }
}
