package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9564RunnerDispatchTest {
    @Test fun producerAggregateDoesNotVetoAnOwnCoinSolPick() {
        val body = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
            .substringAfter("private fun deliverClosed9499(").substringBefore("    /**")
        assertTrue(body.contains("if (!ownScore9561(p.score)) return"))
        assertTrue(body.contains("if (!armedProducer9465(p.receipt9465?.producer9465)) producerOutlookAdvisory9564.incrementAndGet()"))
        assertFalse(body.substringAfter("!armedProducer9465").substringBefore("if (RunnerLlm9230").contains("return"))
        // V5.0.9764 (R240) — owner, 27 Dec 2026: "please remember it still not trading paired coins on pumpfun"; "no aggregate data ever".
        // Was: the pooled paired book withheld every paired pick. Now a paired pick is dispatched on its own score, like a SOL one.
        val paired = body.substringAfter("if (pairedNow9231(c)) {").substringBefore("} else {")
        assertTrue(paired.contains("if (!ownScore9561(p.score)) {"))
        assertTrue(paired.contains("p.markPairedBeforeSeat()"))
        assertFalse("other paired coins' record is counted, never a return", paired.substringAfter("if (!pairedArmed9231())").contains("return"))
        assertTrue(body.contains("if (RunnerLlm9230.filters9230(mint)) { llmSkips.incrementAndGet(); return }"))
    }
}
