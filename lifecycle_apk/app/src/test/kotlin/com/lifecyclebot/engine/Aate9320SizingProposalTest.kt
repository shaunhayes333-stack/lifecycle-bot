package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OrderSizeResolver6441
import com.lifecyclebot.engine.truth.ResolvedSizingProposal9320
import com.lifecyclebot.v3.scoring.MoonshotTraderAI
import com.lifecyclebot.v3.scoring.QualityTraderAI
import com.lifecyclebot.v3.scoring.BlueChipTraderAI
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9320SizingProposalTest {
    private fun receipt(mint: String = "mint9320", lane: String = "MOONSHOT", paper: Boolean = false,
                        version: Long = 31L, size: Double = 0.67, at: Long = 1_000L,
                        executable: Boolean = true): ResolvedSizingProposal9320.Receipt? =
        ResolvedSizingProposal9320.Receipt.fromResolution(mint, lane, paper, version, at,
            OrderSizeResolver6441.Resolution(1.0, size, size, 10.0, 5.0, size, executable, "fixture"))

    @Test fun repeatedSameProposalKeepsItsOnceOnlyReceipt() {
        val r = requireNotNull(receipt())
        repeat(3) { assertTrue(r.matches("mint9320", "MOONSHOT", false, 31L, 0.67, 2_000L + it)) }
        assertEquals(0.67, r.amountSol, 0.0)
        assertEquals(1_000L, r.observedAtMs)
    }

    @Test fun otherMintLaneModeAndGenerationCannotBorrowTheReceipt() {
        val r = requireNotNull(receipt())
        assertFalse(r.matches("other", "MOONSHOT", false, 31L, 0.67, 2_000L))
        for (lane in listOf("CORE", "CYCLIC", "PROJECT_SNIPER"))
            assertFalse(r.matches("mint9320", lane, false, 31L, 0.67, 2_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", true, 31L, 0.67, 2_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 32L, 0.67, 2_000L))
    }

    @Test fun aChangedAmountWithoutItsNamedTransformIsUnshaped() {
        val r = requireNotNull(receipt())
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, 0.670000001, 2_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, 0.5, 2_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, Double.NaN, 2_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, Double.POSITIVE_INFINITY, 2_000L))
    }

    @Test fun namedTransformsKeepTheOriginalClockAndGeneration() {
        val r = requireNotNull(receipt())
        val style = requireNotNull(r.resized(0.67, 0.67 * 0.8))
        assertTrue(style.matches("mint9320", "MOONSHOT", false, 31L, 0.67 * 0.8, 2_000L))
        assertEquals(1_000L, style.observedAtMs)
        assertEquals(31L, style.candidateVersion)
        assertFalse(style.matches("mint9320", "MOONSHOT", false, 31L, style.amountSol, 31_001L))
        assertNull(r.resized(0.5, 0.4))
        assertNull(r.resized(0.67, 0.0))
        assertNull(r.resized(0.67, Double.NaN))
    }

    @Test fun firstUnversionedAndUnknownProposalsCannotCreateLaterAuthority() {
        assertNull(receipt(version = 0L))
        assertNull(receipt(version = -1L))
        assertNull(receipt(mint = ""))
        assertNull(receipt(lane = ""))
        assertNull(receipt(at = 0L))
        assertFalse(ResolvedSizingProposal9320.applied(null, "mint9320", "MOONSHOT", false, 31L, 0.67, 2_000L))
    }

    @Test fun aRefusedOrNonfiniteResolutionCannotClaimShaping() {
        assertNull(receipt(executable = false))
        assertNull(receipt(size = 0.0))
        assertNull(receipt(size = Double.NaN))
        assertNull(receipt(size = Double.POSITIVE_INFINITY))
    }

    @Test fun commonShapingNeverClaimsMintFactorsThatDidNotRun() {
        val resolved = OrderSizeResolver6441.Resolution(1.0, 0.5, 0.5, 10.0, 5.0, 0.5, true, "fixture")
        val common = requireNotNull(ResolvedSizingProposal9320.Receipt.fromResolution(
            "mint9320", "MOONSHOT", false, 31L, 1_000L, resolved))
        assertFalse(common.mintFactorsApplied)
        assertFalse(requireNotNull(common.resized(0.5, 0.4)).mintFactorsApplied)
        val scoped = requireNotNull(ResolvedSizingProposal9320.Receipt.fromResolution(
            "mint9320", "SHITCOIN", false, 31L, 1_000L, resolved, "mint9320"))
        assertTrue(scoped.mintFactorsApplied)
        assertTrue(requireNotNull(scoped.resized(0.5, 0.4)).mintFactorsApplied)
        assertNull(ResolvedSizingProposal9320.Receipt.fromResolution(
            "mint9320", "SHITCOIN", false, 31L, 1_000L, resolved, "differentMint"))
    }

    @Test fun futureAndExpiredReceiptClocksAreNotFresh() {
        val r = requireNotNull(receipt())
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, 0.67, 999L))
        assertTrue(r.matches("mint9320", "MOONSHOT", false, 31L, 0.67, 31_000L))
        assertFalse(r.matches("mint9320", "MOONSHOT", false, 31L, 0.67, 31_001L))
    }

    @Test fun moonshotScoreCopiesCarryOnlyExplicitSizeLineage() {
        val score = MoonshotTraderAI.MoonshotScore(true, 90, 70.0, suggestedSizeSol = 0.67,
            sizingReceipt9320 = receipt())
        val restyled = score.resized9320(0.5).copy(score = 95)
        assertTrue(requireNotNull(restyled.sizingReceipt9320).matches("mint9320", "MOONSHOT", false, 31L, 0.5, 2_000L))
        val unrelated = score.copy(suggestedSizeSol = 0.5)
        assertFalse(requireNotNull(unrelated.sizingReceipt9320).matches("mint9320", "MOONSHOT", false, 31L, 0.5, 2_000L))
        assertNull(score.resized9320(0.0).sizingReceipt9320)
    }

    @Test fun finalExecutorStillConsumesTheExactSealedAmount() {
        val intent = ExecutableOpenGate.ExecutionIntent("attempt9320", "candidate9320", 31L, "mint9320", "LIVE",
            "MOONSHOT", "BUY", true, 1L, 0.67, 1_000L, "TOKEN")
        assertNull(SealedExecutionSize7835.refusal(intent, "mint9320", "LIVE", "MOONSHOT", 0.67))
        assertEquals("EXECUTION_TICKET_SIZE_MISMATCH_7835",
            SealedExecutionSize7835.refusal(intent, "mint9320", "LIVE", "MOONSHOT", 0.67 * 0.67))
        assertEquals("SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835", SealedExecutionSize7835.boundsRefusal(0.67, 0.5, 0.05))
        assertNull(SealedExecutionSize7835.boundsRefusal(0.5, 0.5, 0.05))
    }

    @Test fun qualityAndBlueChipCarryTheirOwnExactProposalLineage() {
        val quality = QualityTraderAI.QualitySignal(true, positionSizeSol = 0.67,
            sizingReceipt9320 = receipt(lane = "QUALITY"))
        val shapedQuality = quality.resized9320(0.5)
        assertTrue(requireNotNull(shapedQuality.sizingReceipt9320).matches("mint9320", "QUALITY", false, 31L, 0.5, 2_000L))
        assertNull(quality.resized9320(0.0).sizingReceipt9320)
        val blue = BlueChipTraderAI.BlueChipSignal(true, 0.67, 10.0, -10.0, 80, "fixture",
            BlueChipTraderAI.BlueChipMode.HUNTING, false, sizingReceipt9320 = receipt(lane = "BLUECHIP"))
        val shapedBlue = blue.resized9320(0.5)
        assertTrue(requireNotNull(shapedBlue.sizingReceipt9320).matches("mint9320", "BLUE_CHIP", false, 31L, 0.5, 2_000L))
        assertFalse(requireNotNull(blue.copy(positionSizeSol = 0.5).sizingReceipt9320)
            .matches("mint9320", "BLUECHIP", false, 31L, 0.5, 2_000L))
    }

    @Test fun finalSizingStillReprovesEveryPhysicalCapAndHasNoMintCachePermission() {
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val tail = fdg.substringAfter("private fun resolveExecutableSize7835(").substringBefore("fun logBlockedTrade(")
        assertTrue(tail.contains("ResolvedSizingProposal9320.applied("))
        assertFalse(tail.contains("shapedRecently7925(ts.mint)"))
        assertTrue(tail.contains("minOf(shaped7871, depthCap, curveCap)"))
        assertTrue(tail.contains("LiveRiskPolicy7807.decide(inputs)"))
        assertTrue(tail.contains("laneRiskCapSol = minOf(configuredCap, ceiling8552)"))
        assertTrue(tail.contains("if (resolution.finalSizeSol > ceiling8552 + 1e-9)"))
        assertTrue(tail.contains("if (resolution.finalSizeSol + 1e-9 < sealedMinimum8269)"))
        assertFalse(tail.contains("alreadyShaped7925 = !config.paperMode ||"))
        assertTrue(fdg.contains("priorShape9320="))
        val producer = File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
            .substringAfter("val moonshotProposal9320 = try {").substringBefore("return MoonshotScore(")
        assertTrue(producer.contains("ResolvedSizingProposal9320.resolve(mint, \"MOONSHOT\", isPaper)"))
        assertFalse(producer.contains("mintForSeal ="))
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("sizingReceipt9320 = moonshotScore.sizingReceipt9320"))
        assertTrue(bot.contains("sizingReceipt9320 = shitCoinSignal.sizingReceipt9320?.resized(shitCoinSignal.positionSizeSol, adjustedSize)"))
        assertTrue(bot.contains("sizingReceipt9320 = qualitySignal6022.sizingReceipt9320"))
        assertTrue(bot.contains("sizingReceipt9320 = blueChipSignal6022.sizingReceipt9320"))
        for ((file, proposal) in listOf("QualityTraderAI.kt" to "qualityProposal9320", "BlueChipTraderAI.kt" to "blueChipProposal9320")) {
            val source = File("src/main/kotlin/com/lifecyclebot/v3/scoring/$file").readText()
                .substringAfter("val $proposal = try {").substringBefore("return ")
            assertTrue(source.contains("ResolvedSizingProposal9320.resolve("))
            assertFalse(source.contains("mintForSeal ="))
        }
    }
}
