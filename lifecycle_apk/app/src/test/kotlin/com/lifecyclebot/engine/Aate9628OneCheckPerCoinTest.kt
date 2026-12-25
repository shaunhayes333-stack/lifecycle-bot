package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryZone9627
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.engine.truth.TokenFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9628OneCheckPerCoinTest {
    private val pump = "Zone9628AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
    private val other = "Zone9628AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun aPumpLaunchFromTwoThousandIsAssessedByLanesAndBelowTwoThousandWaits() {
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_2K_9650", EntryZone9627.coinDoor9628(pump, 1_999.0))
        assertNull("early assessment starts at \$2k (9650)", EntryZone9627.coinDoor9628(pump, 2_000.0))
        assertNull("tokens between \$2k and \$10k reach specialist lanes", EntryZone9627.coinDoor9628(pump, 3_332.0))
        assertNull(EntryZone9627.coinDoor9628(pump, 9_999.0))
        assertNull(EntryZone9627.coinDoor9628(pump, 10_000.0))
        assertNull("other launchpads keep their lane zones", EntryZone9627.coinDoor9628(other, 1_000.0))
        assertNull("an unread cap is not answered here; the buy door refuses it", EntryZone9627.coinDoor9628(pump, null))
        assertNull(EntryZone9627.coinDoor9628(pump, Double.NaN))
        assertNull("warm band opens at \$2k", EntryZone9627.coinDoor9628(pump, 2_000.0, EntryZone9627.WARM_FROM_MCAP_USD_9628))
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_2K_9650", EntryZone9627.coinDoor9628(pump, 1_500.0, EntryZone9627.WARM_FROM_MCAP_USD_9628))
        assertEquals(EntryZone9627.LiquidityState9650.UNREAD_LIQUIDITY, EntryZone9627.classifyLiquidity9650(null, 1_000.0))
        assertEquals(EntryZone9627.LiquidityState9650.UNREAD_LIQUIDITY, EntryZone9627.classifyLiquidity9650(0.0, 1_000.0))
        assertEquals(EntryZone9627.LiquidityState9650.VERIFIED_INSUFFICIENT_LIQUIDITY, EntryZone9627.classifyLiquidity9650(400.0, 1_000.0))
        assertEquals(EntryZone9627.LiquidityState9650.VERIFIED_EXECUTABLE_LIQUIDITY, EntryZone9627.classifyLiquidity9650(2_500.0, 1_000.0))
    }

    @Test fun crossingFluidFloorWakesOnlyACoinTheDoorRefused() {
        assertTrue(EntryZone9627.crosses9628(true, 2_000.0))
        assertTrue(EntryZone9627.crosses9628(true, 10_400.0))
        assertFalse(EntryZone9627.crosses9628(true, 1_999.0))
        assertFalse("never refused: the ordinary cycle reads it", EntryZone9627.crosses9628(false, 50_000.0))
        assertFalse(EntryZone9627.onCap9628("never-waited-9628", 20_000.0))
    }

    @Test fun onlyTheUnstartedCrossMayReturnItsReservation() {
        val queue = EntryZone9627.Crossings9645(2)
        queue.park("A", 100)
        assertNull(queue.take("A", 12_000.0, 99))
        assertNull(queue.take("A", 1_999.0, 101))
        val original = requireNotNull(queue.take("A", 2_000.0, 101))
        assertNull(queue.take("A", 10_100.0, 101))
        assertTrue(queue.finish("A", original, false))
        val retried = requireNotNull(queue.take("A", 10_100.0, 102))
        assertEquals(100L, retried.at)
        assertTrue(original.id != retried.id)
        assertFalse(queue.finish("A", original, false))
        assertTrue(queue.current("A", retried))
        assertTrue(queue.finish("A", retried, true))
        assertFalse(queue.finish("A", retried, false))
        assertNull(queue.take("A", 12_000.0, 103))
        queue.park("A", 102)
        val newer = requireNotNull(queue.take("A", 10_100.0, 102))
        queue.park("A", 102)
        assertFalse(queue.finish("A", newer, true))
        queue.park("B", 103)
        queue.park("C", 104)
        assertEquals(2, queue.size)
        assertNull(queue.take("A", 10_000.0, 105))
    }

    @Test fun anActiveCurveOwnsItsDepth() {
        assertTrue(TokenFacts.poolVaultUnderActiveCurve9628("CHAIN_VAULT_8038", true))
        assertTrue(TokenFacts.poolVaultUnderActiveCurve9628("POOL_VAULT_8418", true))
        assertFalse("the curve's own read is the depth", TokenFacts.poolVaultUnderActiveCurve9628("CURVE_READ_8046", true))
        assertFalse("a graduated or unread curve: the vault answers", TokenFacts.poolVaultUnderActiveCurve9628("CHAIN_VAULT_8038", false))
    }

    @Test fun depthIsTheVaultNotTheVirtualQuote() {
        val r = OnChainDepth8038.Read("pool9628", 30.0, 1_000_000.0, 1L, vaultSol = 12.0)
        assertEquals(12.0, r.depthSol9628, 0.0)
        assertEquals("price still uses the effective quote", 30.0, r.quoteSol, 0.0)
        assertEquals("no separate vault reading: unchanged", 7.0, OnChainDepth8038.Read("p", 7.0, 10.0, 1L).depthSol9628, 0.0)
        val d = src("engine/truth/OnChainDepth8038.kt")
        assertTrue(d.contains("val read = Read(p, quoteSol8952, sides.second, observedAt, vaultSol = sides.first)"))
        assertTrue(d.contains("val usd = depthUsd8038(read.depthSol9628, solUsd())"))
        assertTrue(d.contains("val chainUsd = depthUsd8038(read.depthSol9628, sol)"))
    }

    @Test fun theDoorRunsBeforeAnyLaneAndTheCrossWakesTheCoin() {
        val b = src("engine/BotService.kt")
        val early = b.indexOf("return cycleExit8869(\"ENTRY_ZONE_9628\")")
        val late = b.lastIndexOf("return cycleExit8869(\"ENTRY_ZONE_9628\")")
        assertTrue("far under 10k: before the safety read", early > b.indexOf("BannedTokens.isBanned(mint)") && early < b.indexOf("val report = runSafetyCheck()"))
        assertTrue(b.substring(early - 400, early).contains("EntryZone9627.WARM_FROM_MCAP_USD_9628"))
        assertTrue(late > b.indexOf("return cycleExit8869(\"FATAL_SUPPRESSION\")"))
        assertTrue(late < b.indexOf("return cycleExit8869(\"V3_FATAL\")"))
        assertTrue(b.contains("acceptedPrice9645 && acceptedCap9645 && !ts.position.isOpen && RuntimeModeAuthority.isLive()"))
        assertTrue(b.contains("EntryZone9627.claim9645(mint, ts.lastMcap, wall9729)"))
        assertTrue(b.contains("if (cross9645 != null && !cross9645.begin()) return@launch"))
        assertTrue(b.contains("cross9645?.release()"))
        assertTrue(b.contains("EntryZone9627.WAKE_ORIGIN_9628, onceKey = \"\$mint|9628\""))
    }

    @Test fun aYieldNeverNamesALaneWhoseZoneTheCoinIsOutside() {
        assertTrue(src("engine/SpecialistOwnership7951.kt")
            .contains("it.authoritative && it.eligible && com.lifecyclebot.engine.truth.EntryZone9627.receiverFits9628(mint, it.lane)"))
    }
}
