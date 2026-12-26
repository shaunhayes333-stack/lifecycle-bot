package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class WalletRecoveryReviewsTest {
    private val q = WalletRecoveryReviews()
    private val account = Any()
    private val t = 700_000L
    private fun claim(at: Long = t, tokenRead: Long? = null, cash: Double? = null,
                      blind: Boolean = false, pending: Boolean = false) =
        q.claim(3L, account, at) { WalletRecoveryReviews.proofReady(it, at, tokenRead, cash, blind, pending) }

    @Test fun walletBlindNeedsNewOwnedTokenProofAndOneReview() {
        q.park("observed-runner", 3, account, t, t - 200_000)
        assertNull(claim(cash = 0.4))
        assertNull(claim(tokenRead = t - 200_000))
        assertNull(claim(tokenRead = t + 1))
        assertNull(claim(tokenRead = t, blind = true))
        assertNull(claim(tokenRead = t, pending = true))
        val first = claim(tokenRead = t)!!
        assertNull(claim(tokenRead = t))
        q.finish(first, false) // no worker slot
        val next = claim(t + 250, t)!!
        assertTrue(q.current(next, t + 250))
        q.finish(next, true) // completed or joined a retained replay
        assertNull(claim(t + 500, t))
    }

    @Test fun settlementCannotUseTokenProofOrPriorBalance() {
        q.park("settling", 3, account, t, null)
        assertNull(claim(tokenRead = t))
        assertNull(claim(cash = 0.25, pending = true))
        assertNull(claim(cash = Double.NaN))
        assertNull(claim(cash = 0.0))
        val accepted = claim(cash = 0.15)!!
        q.park("settling", 3, account, t + 10, t)
        q.finish(accepted, true)
        assertFalse(q.current(accepted, t + 11))
        assertNull(claim(t + 11, t, 0.2))
        assertNotNull(claim(t + 11, t + 10))
    }

    @Test fun expiryAndAccountOrRuntimeChangeCannotReopenOldCandidates() {
        q.park("a", 3, account, t, null)
        assertNull(q.claim(3, Any(), t) { true })
        assertTrue(q.empty())
        q.park("a", 3, account, t, null)
        assertNull(q.claim(4, account, t) { true })
        q.park("a", 3, account, t, null)
        q.park("a", 3, account, t + 119_999, null)
        assertNull(claim(t + 120_001, cash = 0.4))
        assertTrue(q.empty())
    }

    @Test fun boundedAttemptsAndIndependentMints() {
        q.park("no-proof", 3, account, t, 0)
        q.park("cash", 3, account, t, null)
        repeat(3) {
            val w = claim(cash = 0.2)!!
            assertEquals("cash", w.mint)
            q.finish(w, false)
        }
        assertNull(claim(cash = 0.2))
        assertEquals("no-proof", claim(tokenRead = t)!!.mint)
    }

    @Test fun actualGateAndDispatcherUseAFullLivePass() {
        val p = File("src/main/kotlin/com/lifecyclebot/engine")
        assertTrue(File(p, "truth/LiveEdgeGate7877.kt").readText().contains("blind8074(nowMs, ts.mint)"))
        assertTrue(File(p, "truth/LiveBootRecovery8074.kt").readText().contains("WalletRecoveryReviews.waiting(mint, tokens = true)"))
        assertTrue(File(p, "FinalDecisionGate.kt").readText().contains("if (pendingCash) WalletRecoveryReviews.waiting"))
        val service = File(p, "BotService.kt").readText()
        assertTrue(service.contains("WalletRecoveryReviews.valid(w, System.currentTimeMillis())"))
        val live = service.substringAfter("if (chartWake == null && walletReview == null)")
        assertTrue(live.contains("liveCfg.paperMode || !kotlinx.coroutines.currentCoroutineContext().isActive || !valid9054()"))
        assertTrue(live.indexOf("processTokenCycleTraced8869(mint, liveCfg, wallet") in 0 until
            live.indexOf("WalletRecoveryReviews.done(it, true)"))
    }
}
