package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.StopLatencyCore8153 as Core
import com.lifecyclebot.engine.sell.StopLatencyCore8153.HeldProof8153
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class AateA13OwnerBoundWarmProofTest {
    private val mint = "same-mint"
    private fun proof(owner: String, raw: Long, at: Long) = HeldProof8153(BigInteger.valueOf(raw), 6, "fixture", at, owner, mint)
    @After fun clear() = Core.resetForTest8153()

    @Test fun aDelayedOldWalletReadCannotOverwriteOrThrottleTheNewWallet() {
        val first = proof("first", 2000, 1000)
        val second = proof("second", 12, 1100)
        Core.record8153(first)
        assertNull(Core.proof8153("second", mint, 1050))
        assertTrue(Core.refreshedAt8153("second").isEmpty())
        Core.record8153(second)
        // Completion order can differ from wallet-switch and read order.
        Core.record8153(first.copy(atMs = 1150, raw = BigInteger.valueOf(4000)))
        assertEquals(second, Core.proof8153("second", mint, 1200))
        assertEquals(mapOf(mint to 1100L), Core.refreshedAt8153("second"))
        assertEquals(BigInteger.valueOf(4000), Core.proof8153("first", mint, 1200)?.raw)
    }

    @Test fun noOwnerOrStaleReadCannotAnswerTheCache() {
        Core.record8153(proof("", 2000, 1000))
        assertNull(Core.proof8153("", mint, 1050))
        assertNull(Core.proof8153("wallet", mint, 1050))
        val current = proof("wallet", 15, 1000)
        Core.record8153(current)
        Core.record8153(current.copy(atMs = 999, raw = BigInteger.valueOf(30)))
        assertNull(Core.proof8153("wallet", mint, 999))
        assertEquals(current, Core.proof8153("wallet", mint, 46_000))
        assertNull(Core.proof8153("wallet", mint, 46_001))
        assertNull(Core.proof8153("wallet", "other-mint", 2000))
        assertFalse(Core.usable8153(current, 1100, 1000, false))
        assertFalse(Core.usable8153(current, 1100, 0, true))
    }

    @Test fun prewarmAndLandingHaveNoMintOnlyWalletCacheFallback() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val wire = root.resolve("sell/StopLatencyWiring8153.kt").readText()
        val landing = root.resolve("SellLanding8368.kt").readText()
        val amount = root.resolve("sell/SellAmountAuthority.kt").readText()
        assertTrue(wire.contains("walletProofA13(owner, mint, one, \"PREWARM_SINGLE_MINT\")"))
        assertTrue(wire.contains("it.owner == owner && it.mint == mint"))
        assertTrue(wire.contains("provenHolding8153(t.mint, now, owner)"))
        assertTrue(landing.contains("proof8153(owner, mint, nowMs)"))
        assertTrue(landing.contains("snapshotHolding8527(owner, mint, nowMs"))
        assertFalse(landing.contains("WalletAccountCache.snapshot("))
        assertTrue(amount.contains("warmHolding8488(mint, wallet?.publicKeyB58.orEmpty())"))
    }
}
