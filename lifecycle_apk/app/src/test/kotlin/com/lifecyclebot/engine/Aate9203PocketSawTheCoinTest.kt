package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9203 — the READY pocket's record was the bank's (labels that never saw the coin's low): the 00:19 report still
 * carried EXPRESS n68 +31.2 %*, MOONSHOT n68 +32.9 %*, SHITCOIN n59 +33.6 %* and let a carried coin past the wallet's
 * "top 10" risk text. It now files only live labels that accepted more than 3 marks this run.
 */
class Aate9203PocketSawTheCoinTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val coin = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta"

    @Test fun onlyALabelThatSawTheCoinIsFiled() {
        assertFalse("3 marks: unknown", ReadyPocket9161.sawLowPure9203(false, 3))
        assertTrue(ReadyPocket9161.sawLowPure9203(false, 4))
        assertFalse("restored: count unknown", ReadyPocket9161.sawLowPure9203(true, 40))
        ReadyPocket9161.resetForTests9161()
        try {
            ReadyPocket9161.learn9161(coin, "MOONSHOT", 20_000.0, 4.0, 4.0, true, 30.0, 1_000L)
            assertNull("no mark context: not filed", ReadyPocket9161.recordForTest9161("MOONSHOT"))
            ReadyPocket9161.withLabelMarks9203(false) { ReadyPocket9161.learn9161(coin, "MOONSHOT", 20_000.0, 4.0, 4.0, true, 30.0, 2_000L) }
            assertNull("under-observed: not filed", ReadyPocket9161.recordForTest9161("MOONSHOT"))
            assertTrue(ReadyPocket9161.statusLine9161().contains("unseenNotFiled9203=2"))
        } finally { ReadyPocket9161.resetForTests9161() }
    }

    @Test fun wired() {
        val lab = src("engine/truth/ForwardReturnLabeler7731.kt")
        val w = lab.indexOf("ReadyPocket9161.withLabelMarks9203(ReadyPocket9161.sawLowPure9203(o.restored9191, o.accepted8891)) {")
        assertTrue(w > 0 && w < lab.indexOf("EdgeModel8537.learn(it, edgeNet8915, witness)"))
        assertTrue(src("engine/PreTradeHardGate.kt").contains(
            "com.lifecyclebot.engine.truth.ReadyPocket9161.SAFETY_ANSWERED_9185 &&   // V5.0.9203 — the \"top 10\" risk text binds again"))
        assertFalse(src("engine/truth/PocketFunnel9125.kt").contains("hour: n1196 +41.0%)"))
        assertEquals(false, ReadyPocket9161.SAFETY_ANSWERED_9185)
    }
}
