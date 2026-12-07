package com.lifecyclebot.engine

import com.lifecyclebot.perps.CryptoCandidateRevision8535
import com.lifecyclebot.perps.CryptoStrategyCandidateBooks7803
import com.lifecyclebot.perps.crypto.brain.CryptoTacticSwitcher
import com.lifecyclebot.perps.crypto.brain.CryptoTacticSwitcher.Tactic
import org.junit.Assert.*
import org.junit.Test

/** Historical C06/C07/C09 owner regressions: immutable READY and attributable outcomes. */
class Aate9320CryptoOutcomeAttributionTest {
    @Test fun unknown_executed_tactic_does_not_rotate_a_live_cell() {
        val tier = "T9320_UNATTRIBUTED_LOSS"
        repeat(6) { CryptoTacticSwitcher.onOutcome(tier, 65, false, null) }
        assertEquals(Tactic.MOMENTUM, CryptoTacticSwitcher.activeTacticFor(tier, 65))
    }

    @Test fun unknown_win_cannot_erase_five_attributed_losses() {
        val tier = "T9320_UNATTRIBUTED_WIN"
        repeat(5) { CryptoTacticSwitcher.onOutcome(tier, 65, false, Tactic.MOMENTUM) }
        CryptoTacticSwitcher.onOutcome(tier, 65, true, null)
        CryptoTacticSwitcher.onOutcome(tier, 65, false, Tactic.MOMENTUM)
        assertEquals(Tactic.PULLBACK, CryptoTacticSwitcher.activeTacticFor(tier, 65))
    }

    @Test fun paper_attributed_losses_do_not_rotate_the_live_tactic() {
        val tier = "T9320_MODE"
        repeat(6) { CryptoTacticSwitcher.onOutcome(tier, 65, false, Tactic.MOMENTUM, true) }
        assertEquals(Tactic.PULLBACK, CryptoTacticSwitcher.activeTacticFor(tier, 65, true))
        assertEquals(Tactic.MOMENTUM, CryptoTacticSwitcher.activeTacticFor(tier, 65, false))
    }

    @Test fun stale_known_win_cannot_erase_current_tactic_losses() {
        val tier = "T9320_STALE_WIN"
        repeat(5) { CryptoTacticSwitcher.onOutcome(tier, 65, false, Tactic.MOMENTUM) }
        CryptoTacticSwitcher.onOutcome(tier, 65, true, Tactic.BREAKOUT)
        CryptoTacticSwitcher.onOutcome(tier, 65, false, Tactic.MOMENTUM)
        assertEquals(Tactic.PULLBACK, CryptoTacticSwitcher.activeTacticFor(tier, 65))
    }

    @Test fun same_revision_qualify_preserves_the_complete_ready_decision() {
        val key = "SOLANA|T9320_READY_IDENTITY"
        val ready = CryptoStrategyCandidateBooks7803.ready(key, "READY", "MOMENTUM", 777L, 90, 80, "fired")!!
        val updated = CryptoStrategyCandidateBooks7803.qualify(key, "GENERIC", "MOMENTUM", 777L, 1, 2, "generic")!!
        assertEquals(ready, updated)
        assertEquals(ready, CryptoStrategyCandidateBooks7803.readyFor(key, 777L).single())
    }

    @Test fun new_revision_qualify_may_replace_the_previous_ready() {
        val key = "SOLANA|T9320_NEW_FACTS"
        CryptoStrategyCandidateBooks7803.ready(key, "READY", "MOMENTUM", 777L, 90, 80, "fired")
        val updated = CryptoStrategyCandidateBooks7803.qualify(key, "NEW", "MOMENTUM", 778L, 40, 30, "new facts")!!
        assertEquals(CryptoStrategyCandidateBooks7803.State.QUALIFIED, updated.state)
        assertEquals(778L, updated.candidateVersion)
        assertEquals(40, updated.score)
        assertTrue(CryptoStrategyCandidateBooks7803.readyFor(key, 777L).isEmpty())
    }

    @Test fun decisive_prices_are_not_rounded_into_the_same_revision() {
        val first = 1.0000001
        val next = 1.0000002
        assertNotEquals(CryptoCandidateRevision8535.of("CRYPTO_STATIC_ANALYZE", first, 70, 60),
            CryptoCandidateRevision8535.of("CRYPTO_STATIC_ANALYZE", next, 70, 60))
        assertEquals(CryptoCandidateRevision8535.of("CRYPTO_STATIC_ANALYZE", first, 70, 60),
            CryptoCandidateRevision8535.of("CRYPTO_STATIC_ANALYZE", first, 70, 60))
        assertNotEquals(CryptoCandidateRevision8535.of(1.000001f), CryptoCandidateRevision8535.of(1.000002f))
    }
}
