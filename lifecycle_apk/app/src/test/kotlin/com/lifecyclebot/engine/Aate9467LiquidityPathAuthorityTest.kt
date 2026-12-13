package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneGrade9077
import com.lifecyclebot.engine.truth.LearnedDoorProof9310
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** Controlled model/authority cases, not observed fills or claims of missed profitable trades. */
class Aate9467LiquidityPathAuthorityTest {
    private val now = 200_000_000L
    private val lanes = listOf("QUALITY", "BLUECHIP", "DIP_HUNTER")

    private fun mint(i: Int): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var value = BigInteger.ONE.shiftLeft(248).add(BigInteger.valueOf(i.toLong()))
        val chars = StringBuilder()
        while (value > BigInteger.ZERO) {
            val qr = value.divideAndRemainder(BigInteger.valueOf(58))
            chars.append(alphabet[qr[1].toInt()]); value = qr[0]
        }
        return chars.reverse().toString()
    }

    private fun context(lane: String = "QUALITY", liq: Double = 60_000.0) =
        LaneAgeLiquidityTruth8140.LearnedContext9467(
            mint(900), lane, "LIVE", "SOLANA_SPOT",
            if (lane == "QUALITY") "SWEET_SPOT_8383" else if (lane == "BLUECHIP") "STRONG_TREND_8383" else "FIRST_DIP_BOUGHT",
            liq, now - 1_000L, "CHAIN_VAULT", 3, now,
            PerCoinTruth9256.liquidityRecipe9467(lane)!!,
        )

    private fun key(c: LaneAgeLiquidityTruth8140.LearnedContext9467) =
        PerCoinTruth9256.liquidityKey9467(c, now, c.mode)!!

    private fun problem(c: LaneAgeLiquidityTruth8140.LearnedContext9467?) =
        LaneAgeLiquidityTruth8140.learnedContextProblem9467(c, mint(900), "QUALITY", 60_000.0, now, "LIVE")

    private fun fill(book: LearnedDoorProof9310, key: LearnedDoorProof9310.Key, net: Double,
                     firstMint: Int, count: Int = LearnedDoorProof9310.MIN_N) {
        repeat(count) { i ->
            val trial = LearnedDoorProof9310.Trial(key, mint(firstMint + i), now - 50_000_000L, now - 1_000L)
            assertTrue(book.offer(trial))
            assertTrue(book.complete(trial, net, now - 1L))
        }
    }

    @Test fun recipesCarryEachActualLaneHoldAndObservedCompletion() {
        val hold = mapOf("QUALITY" to 3_600_000L, "BLUECHIP" to 28_800_000L, "DIP_HUNTER" to 21_600_000L)
        for (lane in lanes) {
            val recipe = PerCoinTruth9256.liquidityRecipe9467(lane)!!
            assertTrue(recipe.contains("HOLD" + hold.getValue(lane)))
            assertTrue(recipe.contains("OBSERVED_COMPLETION_9308_V1"))
            assertTrue(recipe.contains("COST3.0"))
            assertFalse(recipe.contains("HOLD30M"))
        }
        assertNull(PerCoinTruth9256.liquidityRecipe9467("UNKNOWN"))
    }

    @Test fun sameTerminalPriceCanContainAWinningTargetOrAnEarlierAdverseStop() {
        val from = 10_000L
        val targetFirst = listOf(from to 100.0, from + 1_000L to 130.0, from + 2_000L to 80.0)
        val stopFirst = listOf(from to 100.0, from + 1_000L to 80.0, from + 2_000L to 130.0, from + 3_000L to 80.0)
        assertEquals(targetFirst.last().second, stopFirst.last().second, 0.0)
        assertEquals(LearnedLiquidityFloor8539.Call.CLOSE, LearnedLiquidityFloor8539.call(50, -23.0, 0.0))
        for (lane in lanes) {
            val d = LaneGrade9077.DESIGNS_9077.getValue(lane)
            val positive = LaneGrade9077.grade9077(d, targetFirst, from, from + d.holdMs, 3.0, 60_000L)!!
            val adverse = LaneGrade9077.grade9077(d, stopFirst, from, from + d.holdMs, 3.0, 60_000L)!!
            assertEquals("TP", positive.kind)
            assertEquals(if (lane == "DIP_HUNTER") 17.0 else 22.0, positive.net, 1e-9)
            assertEquals("SL", adverse.kind)
            assertEquals(-23.0, adverse.net, 1e-9)
        }
    }

    @Test fun anIncompletePathDoesNotManufactureALaneExit() {
        for (lane in lanes) {
            val d = LaneGrade9077.DESIGNS_9077.getValue(lane)
            assertNull(LaneGrade9077.grade9077(d, listOf(10_000L to 100.0), 10_000L,
                10_000L + d.holdMs, 3.0, Long.MAX_VALUE))
        }
    }

    @Test fun fullMintAndExactLaneAreRequired() {
        assertNull(problem(context()))
        assertEquals("MISSING_CONTEXT", problem(null))
        assertEquals("MINT", problem(context().copy(mint = "WXMRyRZh")))
        assertEquals("MINT", problem(context().copy(mint = mint(901))))
        assertEquals("LANE", problem(context().copy(lane = "BLUECHIP")))
    }

    @Test fun marketAndRuntimeModeCannotBorrowAnotherBook() {
        assertEquals("MARKET", problem(context().copy(market = "EVM_SPOT")))
        assertEquals("MODE", problem(context().copy(mode = "PAPER")))
        assertEquals("MODE", problem(context().copy(mode = "SHADOW")))
        assertEquals("MODE", problem(context().copy(mode = "UNKNOWN")))
    }

    @Test fun missingOrCompositeSetupCannotBecomeAnExactContext() {
        for (setup in listOf("", "UNKNOWN", "NONE", "NO_TRIGGER", "NO_SETUP", "SWEET_SPOT_8383;OTHER", "SWEET_SPOT_8383#OLD"))
            assertEquals("SETUP", problem(context().copy(setup = setup)))
    }

    @Test fun decisionAndObservationClocksPreserveTheirOriginalTimes() {
        assertEquals("DECISION_CLOCK", problem(context().copy(evaluatedAtMs = now + 1L)))
        assertEquals("DECISION_CLOCK", problem(context().copy(evaluatedAtMs = now - 5_001L)))
        assertNull(problem(context().copy(evaluatedAtMs = now - 5_000L)))
        assertEquals("OBSERVATION_CLOCK", problem(context().copy(liquidityObservedAtMs = 0L)))
        assertEquals("OBSERVATION_CLOCK", problem(context().copy(liquidityObservedAtMs = now + 1L)))
        assertEquals("OBSERVATION_CLOCK", problem(context().copy(liquidityObservedAtMs = now - 120_001L)))
        assertNull(problem(context().copy(liquidityObservedAtMs = now - 120_000L)))
    }

    @Test fun exactValueAndObservedSourceAreRequired() {
        assertEquals("LIQUIDITY", problem(context().copy(liquidityUsd = 60_001.0)))
        assertEquals("LIQUIDITY", problem(context().copy(liquidityUsd = Double.NaN)))
        for (rank in listOf(0, 1, 4)) assertEquals("OBSERVATION_SOURCE", problem(context().copy(liquidityRank = rank)))
        assertEquals("OBSERVATION_SOURCE", problem(context().copy(liquiditySource = "")))
        assertNull(problem(context().copy(liquidityRank = 2)))
    }

    @Test fun aDifferentRecipeCannotCertifyThisLane() {
        assertEquals("RECIPE", problem(context().copy(recipe = "EDGE9248_HOLD30M")))
        assertEquals("RECIPE", problem(context().copy(recipe = PerCoinTruth9256.liquidityRecipe9467("BLUECHIP")!!)))
    }

    @Test fun admittedAndRefusedShareExactScopeWhileOtherContextsSeparate() {
        val c = context()
        val refused = key(c)
        val admitted = PerCoinTruth9256.liquidityKey9467(c, now, "LIVE", LearnedDoorProof9310.ADMITTED)!!
        assertEquals(refused.copy(door = LearnedDoorProof9310.ADMITTED), admitted)
        assertNotEquals(refused.setup, c.setup)
        assertNotEquals(refused, key(context(liq = 40_000.0)))
        assertNotEquals(refused, key(c.copy(setup = "BAND_MOMENTUM_8383")))
        assertNotEquals(refused, key(c.copy(mode = "PAPER")))
        assertNotEquals(refused, key(c.copy(mode = "SHADOW")))
        assertNotEquals(refused, key(context("BLUECHIP")))
        assertNull(PerCoinTruth9256.liquidityKey9467(c, now, "PAPER"))
    }

    @Test fun broadLegacyAdmittedRowsCannotCertifyAScopedNegative() {
        val c = context()
        val refused = key(c)
        val book = LearnedDoorProof9310()
        fill(book, refused, -23.0, 1)
        fill(book, refused.copy(setup = c.setup, door = LearnedDoorProof9310.ADMITTED), 22.0, 101)
        assertFalse(book.protects(refused, now))
        fill(book, refused.copy(door = LearnedDoorProof9310.ADMITTED), 22.0, 201)
        assertTrue(book.protects(refused, now))
    }

    @Test fun aFavorableRefusedPathCohortIsAdvisoryDespiteNegativeEndpoints() {
        val k = key(context())
        val book = LearnedDoorProof9310()
        fill(book, k, 22.0, 1)
        fill(book, k.copy(door = LearnedDoorProof9310.ADMITTED), 22.0, 101)
        assertFalse(book.protects(k, now))
    }

    @Test fun adversePathsBindOnlyAfterTheExactBookIsDurable() {
        val k = key(context())
        val book = LearnedDoorProof9310()
        fill(book, k, -23.0, 1)
        fill(book, k.copy(door = LearnedDoorProof9310.ADMITTED), 22.0, 101)
        val (revision, text) = book.snapshot()
        assertFalse(book.protects(k, now, revision - 1L))
        assertTrue(book.protects(k, now, revision))
        val restored = LearnedDoorProof9310()
        assertTrue(restored.restore(text))
        assertTrue(restored.protects(k, now, revision))
    }

    @Test fun repeatedDecisionsOnOneMintCannotCreateFiftyIndependentWitnesses() {
        val k = key(context())
        val book = LearnedDoorProof9310()
        val trial = LearnedDoorProof9310.Trial(k, mint(1), now - 50_000_000L, now - 1_000L)
        assertTrue(book.offer(trial))
        assertTrue(book.complete(trial, -23.0, now - 1L))
        repeat(100) { assertFalse(book.offer(trial.copy(at = now - 49_000_000L))) }
        assertEquals(1, book.summary(k, now)!!.n)
        fill(book, k.copy(door = LearnedDoorProof9310.ADMITTED), 22.0, 101)
        assertFalse(book.protects(k, now))
    }

    @Test fun missingMaturedPathsCannotDisappearFromTheAuthorityDenominator() {
        val k = key(context())
        val book = LearnedDoorProof9310()
        fill(book, k, -23.0, 1)
        fill(book, k.copy(door = LearnedDoorProof9310.ADMITTED), 22.0, 101)
        assertTrue(book.protects(k, now))
        val missing = LearnedDoorProof9310.Trial(k, mint(301), now - 50_000_000L, now - 1_000L)
        assertTrue(book.offer(missing))
        assertFalse(book.protects(k, now))
        assertTrue(book.summary(k, now)!!.missingMatured)
    }

    @Test fun aQualifiedNegativeCannotBeTreatedAsAnUnqualifiedNativeFloor() {
        for (lane in lanes) {
            val reason = "LANE_LIQ_BAND_PROVEN_LOSING_8539_" + lane + ": $60000 band=L5 qualified=LANE_PATH_9467"
            assertTrue(PerCoinTruth9256.qualifiedLiquidityRefusal9467(reason, lane))
            assertFalse(PerCoinTruth9256.floorAside9270(reason, mint(900), lane, now, context(lane).setup, "LIVE"))
            assertFalse(PerCoinTruth9256.qualifiedLiquidityRefusal9467("LANE_LIQ_BELOW_FLOOR_8140", lane))
        }
        // The actual toolkit method is also exercised by the focused JVM witness. Retain its
        // call-site contract here so ordinary Android CI catches removal of the final guard.
        val service = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val bridge = service.substringAfter("private fun toolkitGoodLaneBridge6022(")
            .substringBefore("\n    // V5.0.8527")
        val guard = "if (com.lifecyclebot.engine.truth.PerCoinTruth9256.qualifiedLiquidityRefusal9467(blockedReason, laneKey.replace(\"BLUE_CHIP\", \"BLUECHIP\"))) return null"
        val guardAt = bridge.indexOf(guard)
        val operatorAt = bridge.indexOf("val operatorChoice8522 =")
        val sheetAt = bridge.indexOf("val sheet =")
        assertTrue("Toolkit preserves exact qualified refusal with the BLUE_CHIP alias", guardAt >= 0)
        assertTrue("Qualified refusal binds before either toolkit rescue path", operatorAt > guardAt && sheetAt > guardAt)
    }

    @Test fun pendingOtherRecipesCannotBeRelabeledWithTheCurrentExitModel() {
        val k = key(context())
        assertTrue(PerCoinTruth9256.liquidityRecipeCurrent9467(k))
        assertFalse(PerCoinTruth9256.liquidityRecipeCurrent9467(k.copy(setup = k.setup.dropLast(1) + "X")))
        assertTrue(PerCoinTruth9256.liquidityRecipeCurrent9467(k.copy(setup = "SWEET_SPOT_8383")))
    }

    @Test fun dipReferenceHighAnnotationPreservesQualificationWithoutSubstringOverrides() {
        val reason = "LANE_LIQ_BAND_PROVEN_LOSING_8539_DIP_HUNTER: $60000 band=L5 qualified=LANE_PATH_9467"
        assertTrue(PerCoinTruth9256.qualifiedLiquidityRefusal9467(reason + " basis=ROW_REF_8535", "DIP_HUNTER"))
        assertFalse(PerCoinTruth9256.floorAside9270(reason + " basis=ROW_REF_8535", mint(900), "DIP_HUNTER", now))
        assertFalse(PerCoinTruth9256.qualifiedLiquidityRefusal9467("PREFIX " + reason, "DIP_HUNTER"))
        assertFalse(PerCoinTruth9256.qualifiedLiquidityRefusal9467(reason + " arbitrary", "DIP_HUNTER"))
        assertFalse(PerCoinTruth9256.qualifiedLiquidityRefusal9467(reason.replace("band=L5", "band=UNKNOWN"), "DIP_HUNTER"))
        assertFalse(PerCoinTruth9256.qualifiedLiquidityRefusal9467(reason, "QUALITY"))
    }
}
