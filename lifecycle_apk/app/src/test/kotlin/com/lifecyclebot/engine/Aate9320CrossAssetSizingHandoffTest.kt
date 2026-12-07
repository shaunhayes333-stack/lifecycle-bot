package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551
import com.lifecyclebot.engine.truth.SpotScale8418
import com.lifecyclebot.perps.PerpsDirection
import com.lifecyclebot.perps.PerpsExecutionEngine
import com.lifecyclebot.perps.PerpsMarket
import com.lifecyclebot.perps.PerpsRiskTier
import com.lifecyclebot.perps.PerpsSignal
import com.lifecyclebot.perps.TokenizedStockTrader
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Producer DTOs and final refusal boundary; the controlled resolver witness also compiles the actual sizing owners. */
class Aate9320CrossAssetSizingHandoffTest {
    private fun perps(market: PerpsMarket = PerpsMarket.SOL, direction: PerpsDirection = PerpsDirection.LONG) =
        PerpsSignal(market, direction, 84, 80, 3.0, 10.0, PerpsRiskTier.TACTICAL, 18.0, 7.0,
            listOf("observed setup"), "fixture", timestamp = 1_796_581_725_599L, setup8535 = "TREND")
    private fun stock() = TokenizedStockTrader.StockSignal(PerpsMarket.AAPL, PerpsDirection.LONG,
        84, 80, 220.0, 2.0, listOf("observed setup"), leverage = 3.0)

    @Test fun perpsHandoffKeepsOriginalProposalWalletAndCandidateIdentity() {
        val c = PerpsExecutionEngine.entryCandidate9320(perps(), false, "SCAN", 150.0, 0.8, 4.0, 3.0, 41L)
        assertEquals(0.8, c.requestedSizeSol, 0.0)
        assertEquals("4.0", c.evidence["walletSol"])
        assertEquals("1.0", c.evidence["laneRiskCapSol"])
        assertEquals("0.001", c.evidence["laneMinExecutableSol"])
        assertEquals(41L, c.candidateVersion)
        assertEquals(AssetClass.PERPS, c.assetClass)
        assertEquals("SOL", c.assetId); assertEquals("PERPS", c.specialist)
        assertEquals("LIVE", c.mode); assertEquals("SCAN", c.source)
        assertEquals(150.0, c.price, 0.0)
        assertEquals(0.8, c.confidence, 0.0)
    }

    @Test fun perpsModeCarriesTheExistingRefusalFloorWithoutPromotingTheProposal() {
        val paper = PerpsExecutionEngine.entryCandidate9320(perps(), true, "SCAN", 150.0, 0.004, 4.0, 3.0, 41L)
        val live = PerpsExecutionEngine.entryCandidate9320(perps(), false, "SCAN", 150.0, 0.004, 4.0, 3.0, 42L)
        assertEquals("PAPER", paper.mode); assertEquals(0.01, paper.minimumFinalSizeSol9320, 0.0)
        assertEquals("LIVE", live.mode); assertEquals(0.05, live.minimumFinalSizeSol9320, 0.0)
        assertEquals(0.004, paper.requestedSizeSol, 0.0); assertEquals(0.004, live.requestedSizeSol, 0.0)
        assertNotNull(CanonicalEntryAuthority6551.finalSizeRefusal9320(0.004, paper.minimumFinalSizeSol9320))
        assertNotNull(CanonicalEntryAuthority6551.finalSizeRefusal9320(0.004, live.minimumFinalSizeSol9320))
    }

    @Test fun perpsDirectionAndSpotScaleRemainTheOriginalSignalFacts() {
        val crypto = PerpsExecutionEngine.entryCandidate9320(perps(direction = PerpsDirection.SHORT), true,
            "SCAN", 150.0, 0.8, 4.0, 3.0, 41L)
        val nonCrypto = PerpsExecutionEngine.entryCandidate9320(perps(PerpsMarket.AAPL), true,
            "SCAN", 220.0, 0.8, 4.0, 3.0, 42L)
        assertEquals("SHORT", crypto.direction)
        assertEquals("3.0", crypto.evidence["leverage"])
        assertEquals(1.0, SpotScale8418.fromEvidence(crypto.evidence), 0.0)
        assertEquals(3.0, SpotScale8418.fromEvidence(nonCrypto.evidence), 0.0)
    }

    @Test fun stockHandoffKeepsOriginalProposalAndBothExistingCaps() {
        val large = TokenizedStockTrader.entryCandidate9320(stock(), true, true, 2.5, 10.0, 1.0, 71L)
        val small = TokenizedStockTrader.entryCandidate9320(stock(), true, true, 0.25, 0.5, 1.0, 72L)
        assertEquals(2.5, large.requestedSizeSol, 0.0)
        assertEquals("10.0", large.evidence["walletSol"])
        assertEquals(1.0, large.evidence.getValue("laneRiskCapSol").toDouble(), 0.0)
        assertEquals(0.15, small.evidence.getValue("laneRiskCapSol").toDouble(), 0.0)
        assertEquals(0.25, small.requestedSizeSol, 0.0)
        assertEquals(71L, large.candidateVersion); assertEquals(72L, small.candidateVersion)
        assertEquals(AssetClass.STOCK, large.assetClass)
        assertEquals("AAPL", large.assetId); assertEquals(220.0, large.price, 0.0)
    }

    @Test fun stockSpotAndLeverageStaySeparateWithoutChangingRequestedUnits() {
        val spot = TokenizedStockTrader.entryCandidate9320(stock(), true, true, 0.4, 10.0, 1.0, 71L)
        val lev = TokenizedStockTrader.entryCandidate9320(stock(), false, true, 0.4, 10.0, 3.0, 71L)
        assertEquals("STOCK_SPOT", spot.adapter); assertEquals("STOCK_SPOT", spot.specialist)
        assertEquals("STOCK_LEV", lev.adapter); assertEquals("STOCK_LEV", lev.specialist)
        assertEquals(0.4, spot.requestedSizeSol, 0.0); assertEquals(0.4, lev.requestedSizeSol, 0.0)
        assertEquals(1.0, SpotScale8418.fromEvidence(spot.evidence), 0.0)
        assertEquals(3.0, SpotScale8418.fromEvidence(lev.evidence), 0.0)
        assertEquals(0.0, lev.minimumFinalSizeSol9320, 0.0)
    }

    @Test fun producerDoesNotReplaceAnUnknownWalletWithAnInventedBalance() {
        val c = PerpsExecutionEngine.entryCandidate9320(perps(), false, "SCAN", 150.0, 0.8, Double.NaN, 3.0, 41L)
        assertTrue(c.evidence.getValue("walletSol").toDouble().isNaN())
        val stock = TokenizedStockTrader.entryCandidate9320(stock(), true, true, 0.8, 0.0, 1.0, 71L)
        assertEquals("0.0", stock.evidence["walletSol"])
        assertEquals("0.0", stock.evidence["laneRiskCapSol"])
    }

    @Test fun finalPerpsFloorAcceptsTheExactBoundaryAndNeverRaisesTheSize() {
        for (floor in listOf(0.01, 0.05)) {
            assertNull(CanonicalEntryAuthority6551.finalSizeRefusal9320(floor, floor))
            assertNull(CanonicalEntryAuthority6551.finalSizeRefusal9320(floor * 2.0, floor))
            assertTrue(CanonicalEntryAuthority6551.finalSizeRefusal9320(floor - 0.000000001, floor)!!
                .startsWith("SIZE_BELOW_PRODUCER_FLOOR_9320:"))
        }
    }

    @Test fun malformedFloorOrResolutionCannotProduceAnAllowedSize() {
        for (floor in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertEquals("INVALID_PRODUCER_SIZE_FLOOR_9320", CanonicalEntryAuthority6551.finalSizeRefusal9320(0.5, floor))
        for (size in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertEquals("INVALID_RESOLVED_SIZE_9320", CanonicalEntryAuthority6551.finalSizeRefusal9320(size, 0.01))
        assertNull(CanonicalEntryAuthority6551.finalSizeRefusal9320(0.001, 0.0))
    }

    @Test fun actualCallersUseTheOriginalProposalAndOneCanonicalResolver() {
        val perps = File("src/main/kotlin/com/lifecyclebot/perps/PerpsExecutionEngine.kt").readText()
            .substringAfter("private suspend fun executeSignal(").substringBefore("val sealedPerpIntent6570")
        assertTrue(perps.contains("entryCandidate9320(signal, isPaper, sourceName, entryPrice, requestedSizeSol, balance,"))
        assertFalse(perps.contains("CanonicalSizingBridge6532.resolve("))
        val stock = File("src/main/kotlin/com/lifecyclebot/perps/TokenizedStockTrader.kt").readText()
            .substringAfter("private suspend fun executeSignal(").substringBefore("val marketIntent6561")
        assertTrue(stock.contains("entryCandidate9320(signal, isSpot, isPaperMode.get(), requestedHiveSizeSol, balance,"))
        assertFalse(stock.contains("CanonicalSizingBridge6532.resolve("))
    }

    @Test fun canonicalFloorIsCheckedAfterResolutionAndBeforeIntentRegistration() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalAssetEntryContract6551.kt").readText()
            .substringAfter("fun submit(candidate:")
        val sizing = source.indexOf("val sizing = CanonicalSizingBridge6532.resolve(")
        val floor = source.indexOf("finalSizeRefusal9320(sizing.finalSizeSol, candidate.minimumFinalSizeSol9320)")
        val sealed = source.indexOf("registerCanonicalIntent6554(")
        assertTrue(sizing >= 0 && floor > sizing && sealed > floor)
        assertTrue(source.contains("candidate.evidence[\"walletSol\"]?.toDoubleOrNull()"))
        assertTrue(source.contains("ENTRY_WALLET_EVIDENCE_ABSENT_FAIL_CLOSED_7211"))
    }
}
