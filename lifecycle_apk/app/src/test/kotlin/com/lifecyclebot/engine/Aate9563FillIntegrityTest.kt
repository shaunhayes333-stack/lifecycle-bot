package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryEconomics8329
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9563FillIntegrityTest {
    @Test fun aStrongerSealedForecastCannotTurnTheSameQuoteIntoARefusal() {
        val cap = 100.0
        assertNull(EntryEconomics8329.sealedMoveRefusal9563(0.23, cap, 7.52, 5.02))
        assertNull(EntryEconomics8329.sealedMoveRefusal9563(0.23, cap, 7.75, 5.02))
        for (move in listOf(-0.2, 0.0, 0.23, 1.0, 3.0)) {
            var previousPassed = false
            for (i in 0..2_000) {
                val verdict = EntryEconomics8329.sealedMoveRefusal9563(move, cap, i / 100.0, 5.02)
                assertFalse("a stronger forecast cannot undo acceptance: move=$move gross=$i",
                    previousPassed && verdict != null)
                previousPassed = verdict == null
            }
        }
    }

    @Test fun independentMoveCapsAndNonPositiveRemainingEdgeStillRefuse() {
        fun refusal(move: Double, cap: Double, gross: Double, cost: Double) =
            EntryEconomics8329.sealedMoveRefusal9563(move, cap, gross, cost)
        assertEquals("OVER_CAP", refusal(2.51, 2.5, 20.0, 3.0))
        assertEquals("EXHAUSTED_RALLY", refusal(0.1, Double.NaN, 20.0, 3.0))
        assertEquals("EDGE_CONSUMED", refusal(0.0, 2.5, 3.0, 3.0))
        assertEquals("EDGE_CONSUMED", refusal(1.68, 2.5, 19.11, 22.8))
        assertEquals("ECONOMICS_UNAVAILABLE", refusal(Double.NaN, 2.5, 20.0, 3.0))
        assertEquals("ECONOMICS_UNAVAILABLE", refusal(0.0, 2.5, 20.0, -1.0))
    }

    @Test fun terminalRefusalUsesItsImmutableAttemptBeforeRevocationAndNotAPendingSignature() {
        val path = "src/main/kotlin/com/lifecyclebot/engine/"
        val gate = File("${path}ExecutableOpenGate.kt").readText().substringAfter("fun releaseFailedBuy8475(")
            .substringBefore("fun releaseAttemptNonTerminal6514(")
        val identity = gate.indexOf("failedTicket9563?.mode == \"LIVE\" && failedTicket9563.mint == mint")
        val pending = gate.indexOf("unresolvedAttempt8198(attemptId) == null")
        val terminal = gate.indexOf("terminalizeUnexecutedTicket7948(failedTicket9563.canonicalLane, attemptId, reason)")
        val revoke = gate.indexOf("revokeAttempt6514(attemptId, mint,")
        assertTrue(identity >= 0 && identity < pending && pending < terminal && terminal < revoke)
        val executor = File("${path}Executor.kt").readText().substringAfter("fun buyTerminalFail(reason: String)")
            .substringBefore("fun buyTerminalOk(")
        assertTrue(executor.contains("val failed8475 = recoveredLiveAttemptId"))
        assertTrue(executor.contains("releaseFailedBuy8475(failed8475, ts.mint, reason)"))
        assertFalse(executor.contains("recentAllowedAttemptIdAnyLane"))
    }
}
