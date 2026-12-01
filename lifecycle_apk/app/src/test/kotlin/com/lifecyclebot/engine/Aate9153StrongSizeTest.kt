package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerTokenRank9144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9153 — a LIVE strong token gets a larger proposal and wallet-share ceiling; every other cap still binds. */
class Aate9153StrongSizeTest {
    @Test fun sizing() {
        assertEquals(PerTokenRank9144.STRONG_SIZE_MULT_9153, PerTokenRank9144.sizeMult9153(true), 0.0)
        assertEquals(1.0, PerTokenRank9144.sizeMult9153(false), 0.0)
        assertEquals(PerTokenRank9144.STRONG_WALLET_SHARE_9153, PerTokenRank9144.walletShare9153(0.18, true), 0.0)
        assertEquals("a larger ceiling stands", 0.40, PerTokenRank9144.walletShare9153(0.40, true), 0.0)
        assertEquals(0.18, PerTokenRank9144.walletShare9153(0.18, false), 0.0)
        assertFalse(PerTokenRank9144.strongNow9153("none", "SHITCOIN", System.currentTimeMillis()))
    }

    @Test fun wired_in_the_size_resolver() {
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val body = fdg.substringAfter("private fun resolveExecutableSize7835(").substringBefore("var riskSized = minOf(shaped7871, depthCap, curveCap)")
        assertTrue(body.contains("PerTokenRank9144.strongNow9153(ts.mint, lane, System.currentTimeMillis())"))
        assertTrue(body.contains(".let { com.lifecyclebot.engine.truth.PerTokenRank9144.walletShare9153(it, strong9153) }"))
        assertTrue(body.contains("requested * com.lifecyclebot.engine.truth.PerTokenRank9144.sizeMult9153(strong9153)"))
    }
}
