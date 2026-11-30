package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import com.lifecyclebot.network.PumpLocalTx9117
import com.lifecyclebot.network.PumpRoute9118
import io.github.novacrypto.base58.Base58
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/** V5.0.9120 — the wallet's own cashback (pump curve and PumpSwap volume accumulators) is claimed when it is worth it. */
class Aate9120CashbackClaimTest {
    private val x = CashbackClaim9120
    private val user = Base58.base58Encode(ByteArray(32) { (it * 19 + 7).toByte() })

    @Test fun onlyWhatIsAboveRentIsClaimable() {
        assertEquals((128L + 137L) * 6_960L, x.rentExempt9120(137))
        assertEquals(500_000L, x.curveClaimable9120(x.rentExempt9120(137) + 500_000L, 137))
        assertEquals(0L, x.curveClaimable9120(1_000L, 137))
    }

    @Test fun theClaimUsesRealAccountsAndTheEnvelopeAccepts() {
        val k = { s: Int -> Base58.base58Encode(ByteArray(32) { (it * 23 + s).toByte() }) }
        val tx = x.claimTx9120(user, k(1), true, k(2), k(3), true, 10_000L)
        val raw = Base64.getDecoder().decode(tx)
        assertTrue(raw.size < 1_232)
        val keys = PumpLocalTx9117.keysOf9117(tx)
        assertEquals(user, keys[0])
        assertTrue(keys.containsAll(listOf(PumpLocalTx9117.PUMP_PROGRAM_9117, PumpRoute9118.AMM_PROGRAM_9118, k(1), k(2), k(3))))
        assertTrue(contains(raw, x.DISC_CLAIM_CURVE_9120)); assertTrue(contains(raw, x.DISC_CLAIM_POOL_9120))
        assertTrue(HeliusSenderEnvelope7250.build(tx, user, 200_000L).hasComputeUnitPrice)
        val curveOnly = Base64.getDecoder().decode(x.claimTx9120(user, k(1), true, k(2), k(3), false, 10_000L))
        assertFalse(contains(curveOnly, x.DISC_CLAIM_POOL_9120))
    }

    private fun contains(hay: ByteArray, n: ByteArray): Boolean {
        outer@ for (i in 0..hay.size - n.size) { for (j in n.indices) if (hay[i + j] != n[j]) continue@outer; return true }
        return false
    }

    @Test fun wired() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText().contains("CashbackClaim9120.start9120()"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText().contains("CashbackClaim9120.statusLine9120()"))
    }
}
