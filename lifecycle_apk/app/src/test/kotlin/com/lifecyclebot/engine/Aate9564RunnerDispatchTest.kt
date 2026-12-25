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
        val unarmed = body.substringAfter("if (!pairedArmed9231()) {").substringBefore("p.markPairedBeforeSeat()")
        assertTrue(unarmed.contains("pairedShadowPicks.incrementAndGet()"))
        assertTrue(unarmed.contains("return reviewClosed9499(c, closed.index)"))
        assertFalse(unarmed.contains("dispatchPick9377("))
        assertTrue(body.contains("if (RunnerLlm9230.filters9230(mint)) { llmSkips.incrementAndGet(); return }"))
    }
}
