package com.lifecyclebot.engine.truth

import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateA12MetalTerminalTest {
    @Test fun identityAndTerminalProofMustBothBelongToTheMetalLot() {
        val pending = CanonicalPositionAuthority6441.Position(
            "position", "paper", "XAU", "XAU", "METALS", "", 1L, 1.0,
            BigInteger.ONE, BigInteger.ONE, 0.0, 0.0, 0.0, 0.0, 6,
            lifecycle = CanonicalPositionAuthority6441.Lifecycle.OPEN, lastMutationMs = 1L,
            quarantineReason = "", assetClass = AssetClass.METAL,
        )
        val owner = PaperTerminalOwnerA12("position", "XAU", "METALS", AssetClass.METAL)
        assertTrue(owner.matches(pending))
        assertFalse(owner.mayRetire(pending))
        assertFalse(owner.mayRetire(null))
        val closed = pending.copy(remainingQtyRaw = BigInteger.ZERO,
            lifecycle = CanonicalPositionAuthority6441.Lifecycle.CLOSED)
        assertTrue(owner.mayRetire(closed))
        assertFalse(owner.mayRetire(closed.copy(remainingQtyRaw = BigInteger.ONE)))
        assertFalse(owner.mayRetire(closed.copy(mode = "live")))
        assertFalse(owner.mayRetire(closed.copy(mint = "XAG")))
        assertFalse(owner.mayRetire(closed.copy(lane = "FOREX")))
        assertFalse(owner.mayRetire(closed.copy(assetClass = AssetClass.FOREX)))
    }

    @Test fun actualMetalCallerPlacesOwnerBeforeReducerAndOnlyRetiresCapturedLot() {
        val base = File("src/main/kotlin/com/lifecyclebot")
        val metal = base.resolve("perps/MetalsTrader.kt").readText()
        val close = metal.substringAfter("private fun closePosition(").substringBefore("private fun persistTradeToTurso(")
        assertTrue(close.contains("expectedOwnerA12 = ownerA12"))
        assertTrue(close.contains("if (ownerA12.mayRetire(row))"))
        assertTrue(close.contains("if (observed === position) null else observed"))
        assertTrue(metal.contains("""lane = "METALS", source = "MetalsTrader""""))
        val canonical = base.resolve("engine/truth/CanonicalPaperTransaction6486.kt").readText()
            .substringAfter("fun close(positionId: String").substringBefore("CanonicalPaperTerminalBridge6469.finalizeSell(")
        assertTrue(canonical.indexOf("!expectedOwnerA12.matches(") in 0 until canonical.indexOf("exitEligibility6570("))
        assertTrue(canonical.contains("PAPER_TERMINAL_OWNER_MISMATCH_A12"))
    }
}
