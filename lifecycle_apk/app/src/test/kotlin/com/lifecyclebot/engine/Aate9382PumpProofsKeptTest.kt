package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PumpFunCoin9032
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9382 — a full proven set sheds its oldest quarter, not every proof; a proof read the queue could not take is counted. */
class Aate9382PumpProofsKeptTest {
    private fun mint(i: Int) = "Mint9382" + i.toString().padStart(32, 'A') + "pump"

    @Test fun theOldestLeaveTheNewestStay() {
        PumpFunCoin9032.resetForTest9032()
        for (i in 0 until PumpFunCoin9032.MAX_PROVEN_9032) PumpFunCoin9032.rememberForTest9032(mint(i))
        assertFalse("the first proven left", PumpFunCoin9032.programKnows9032(mint(0)))
        assertTrue("the newest stays", PumpFunCoin9032.programKnows9032(mint(PumpFunCoin9032.MAX_PROVEN_9032 - 1)))
        assertTrue(PumpFunCoin9032.line9032().contains("evictedOldest9381="))
        PumpFunCoin9032.resetForTest9032()
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/PumpFunCoin9032.kt").readText()
        assertFalse(s.contains("if (proven.size >= MAX_PROVEN_9032) proven.clear()"))
        assertTrue(s.contains("lastAsk.remove(m); dropped9381.incrementAndGet()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9382."))
    }
}
