package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as P
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import org.junit.Test
import org.junit.Assert.*
import java.math.BigInteger

class AateStopFeedbackLotTest {
    private val raw = BigInteger.valueOf(3000L)
    private val lot = P.Position("p", "live", "m", "M", "QUALITY", "r", 1000L, .05, raw, raw,
        0.0, 0.0, 0.0, 0.0, 6, 6, P.Lifecycle.OPEN, 1000L, "")
    private val quote = Q.Quote8189(1.0, 1200L, raw, .049, positionId8521 = "p",
        lotId9496 = "p", openedAt9496 = 1000L, scale9496 = 6)

    @Test fun feedbackCannotFollowAnEqualSizeReentryOrPartial() {
        assertTrue(Q.bound9496(quote, "m", lot))
        for (changed in listOf(lot.copy(positionId = "other"), lot.copy(mode = "paper"),
            lot.copy(openedAtMs = 1001L), lot.copy(quantityScale = 5),
            lot.copy(remainingQtyRaw = raw - BigInteger.ONE), lot.copy(lifecycle = P.Lifecycle.CLOSED))) {
            assertFalse(Q.bound9496(quote, "m", changed))
        }
    }

    @Test fun unidentifiedStopDoesNotBecomeAGenericHotMark() {
        val mint = "unknown-stop-" + System.nanoTime()
        Q.rememberStopQuote8521(mint, mint + "-id", raw, 6, .049, 50.0, 1200L, .0002)
        val saved = Q.last8189(mint)!!
        assertEquals(mint + "-id", saved.lotId9496)
        assertEquals(6, saved.scale9496)
        assertNull(Q.fresh8189(mint, 1201L))
    }
}
