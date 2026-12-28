package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9797 (R259) — a paired coin with a fresh chain price does not wait on the pair host in the decision pass. */
class Aate9797ChainPricedPairTest {
    @Test fun onlyAFreshChainPriceTheCoinHoldsSkipsTheWait() {
        assertTrue(LocalCurveChart9756.chainPriceFresh9797(chainRank = true, heldByCoin = true, ageMs = 1_200L))
        assertFalse("a provider price still reads the pair", LocalCurveChart9756.chainPriceFresh9797(false, true, 1_200L))
        assertFalse("a chain price the coin no longer holds", LocalCurveChart9756.chainPriceFresh9797(true, false, 1_200L))
        assertFalse("older than 5 s", LocalCurveChart9756.chainPriceFresh9797(true, true, 5_001L))
        assertFalse("a clock that went back", LocalCurveChart9756.chainPriceFresh9797(true, true, -1L))
    }

    @Test fun wiredIntoTheDecisionPass() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(s.contains("val chain9797 = !fromBirth9756 && !curve9797 && LocalCurveChart9756.chainPriced9797(onBoardToken9756, onBoardAt9756)"))
        assertTrue(s.contains("val pair = (if (fromBirth9756 || curve9797 || chain9797) {"))
        val t = File("src/main/kotlin/com/lifecyclebot/engine/OwnTape9727.kt").readText()
        assertTrue("an open position and a never-paired coin still read the pair",
            t.contains("if (ts == null || ts.position.isOpen || ts.pairAddress.isBlank()) return false"))
    }
}
