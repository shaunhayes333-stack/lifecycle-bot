package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdaptiveEntryWitness8527 as Witness
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450 as Seals
import com.lifecyclebot.engine.truth.NativeEntryContext9320 as Entry
import com.lifecyclebot.v3.scoring.MoonshotTraderAI as Moon
import com.lifecyclebot.v3.scoring.ProjectSniperAI as Sniper
import com.lifecyclebot.v3.scoring.QualityTraderAI as Quality
import com.lifecyclebot.v3.scoring.BlueChipTraderAI as Blue
import com.lifecyclebot.v3.scoring.ShitCoinTraderAI as Shit
import com.lifecyclebot.v3.scoring.UltraFastRugDetectorAI as Rug
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9320MoonshotEntryContextTest {
    private val mint = "N48-exact-mint"
    private val at = 1_800_000_000_000L
    private fun position() = Cpa.Position(
        "N48-lot", "live", mint, "N48", "MOONSHOT", "run", at - 100L,
        0.12, BigInteger.valueOf(600_000L), BigInteger.valueOf(600_000L), 0.0, 0.0, 0.0, 0.001,
        3, lifecycle = Cpa.Lifecycle.OPEN, lastMutationMs = at + 1_000L, quarantineReason = "",
        entryPriceUsd = 0.02, entryPriceSource = "LIVE_FINALIZED",
    )
    private fun seal(values: Map<String, Double> = emptyMap(), observedAt: Long = at - 1L) = Seals.Snapshot(
        positionId = "N48-lot", mint = mint, entryLane = "MOONSHOT", entryStrategyPid = "",
        entryTactic = "HOLD", entryRiskProfile = "", entryExitProfile = "", entrySource = "sealed",
        entryScore = 73, entryLiquiditySol = 0.0, entryMarketCapUsd = 999_999.0,
        entryTimestampMs = at, entryThresholdSnapshot = "", mode8090 = "LIVE",
        adaptiveEntry8527 = Witness.encode(mint, observedAt, values),
    )
    private fun confirmed(p: Cpa.Position = position(), s: Seals.Snapshot? = seal()) =
        requireNotNull(Entry.confirmed(p, s, p.positionId, p.mint, false, at, "attempt-N48"))
    private fun pending() = requireNotNull(Entry.pending(mint, false, "attempt-N48", at, lane = "MOONSHOT"))

    @Test fun tickStopAndDisplayMarkKeepSameMintPaperAndLiveBooksSeparate() {
        val id = "MOONSHOT-stop-two-books-${System.nanoTime()}"
        val started = System.currentTimeMillis() - 25 * 60_000L
        fun view(paper: Boolean, pid: String, opened: Long) = com.lifecyclebot.data.TokenState(mint = id,
            symbol = "MOON", position = com.lifecyclebot.data.Position(positionId = pid, isPaperPosition = paper,
                entryTime = opened, entryPrice = 1.0, qtyToken = 10.0, tradingMode = "MOONSHOT"))
        fun native(ts: com.lifecyclebot.data.TokenState, stop: Double): Moon.MoonshotPosition {
            val p = ts.position
            return Moon.MoonshotPosition(id, "MOON", p.entryPrice, 0.1, p.entryTime, 50.0, stop,
                50_000.0, 10_000.0, Double.NaN, Moon.SpaceMode.ORBITAL, p.isPaperPosition,
                entryContext9320 = Entry.Context(p.positionId, id, p.isPaperPosition, "a", p.entryTime,
                    p.entryTime, true, lane = "MOONSHOT"))
        }
        val live = view(false, "LIVE:$id", started)
        val paper = view(true, "PAPER:$id", started + 5 * 60_000L)
        val liveNative = native(live, -11.0)
        val paperNative = native(paper, -6.0)
        try {
            Moon.restorePosition(paperNative)
            assertNull(Moon.stopFor(live, live.position))
            Moon.restorePosition(liveNative)
            assertEquals(-11.0, requireNotNull(Moon.stopFor(live, live.position)), 0.0)
            assertEquals(-6.0, requireNotNull(Moon.stopFor(paper, paper.position)), 0.0)
            val replacement = view(false, "LIVE:replacement:$id", System.currentTimeMillis())
            assertNull(Moon.stopFor(replacement, replacement.position))
            assertNull(Moon.stopFor(replacement, live.position))
            Moon.updateLivePrice(id, 1.23)
            assertEquals(1.23, paperNative.lastSeenPrice, 0.0)
            assertEquals(1.23, liveNative.lastSeenPrice, 0.0)
            assertEquals(1.0, paperNative.highWaterMark, 0.0)
            assertEquals(1.0, liveNative.highWaterMark, 0.0)
        } finally {
            Moon.evictGhost(id, true)
            Moon.evictGhost(id, false)
            val alias = Moon::class.java.getDeclaredField("activePositions").apply { isAccessible = true }.get(Moon)
            @Suppress("UNCHECKED_CAST")
            (alias as MutableMap<String, Moon.MoonshotPosition>).remove(id)
        }
    }

    @Test fun fillUsesCanonicalUsdPerTokenAndActualSolCostWithoutCurrencySubstitution() {
        val e = confirmed()
        assertEquals(0.02, requireNotNull(e.entryPriceUsd), 0.0)
        assertEquals(0.12, requireNotNull(e.remainingCostSol), 0.0)
        assertEquals(600.0, requireNotNull(e.originalQty), 0.0)
        assertNotEquals(0.12 / 600.0, e.entryPriceUsd)
        assertEquals(at - 100L, e.entryTimeMs)
        assertEquals(at, e.sourceEntryTimeMs)
    }

    @Test fun pendingOwnershipDoesNotPresentARequestedSizeOrQuoteAsAFill() {
        val e = pending()
        assertFalse(e.confirmed)
        assertNull(e.entryPriceUsd); assertNull(e.remainingCostSol); assertNull(e.originalQty)
        assertNull(e.decisionMarketCapUsd); assertTrue(e.observations.isEmpty())
        assertNull(Entry.pending(mint, false, "", at, lane = "MOONSHOT"))
        assertNull(Entry.pending(mint, false, "attempt", 0L, lane = "MOONSHOT"))
    }

    @Test fun pendingClosedQuarantinedAndWrongEconomicRowsCannotProvideFillBasis() {
        for (state in listOf(Cpa.Lifecycle.PENDING_ENTRY, Cpa.Lifecycle.CLOSED, Cpa.Lifecycle.QUARANTINED))
            assertNull(Entry.confirmed(position().copy(lifecycle = state), seal(), "N48-lot", mint, false, at))
        for (p in listOf(position().copy(entryPriceUsd = Double.NaN), position().copy(entryCostSol = 0.0),
            position().copy(remainingQtyRaw = BigInteger.ZERO), position().copy(quantityScale = -1),
            position().copy(soldCostBasisSol = 0.13), position().copy(soldCostBasisSol = Double.NaN)))
            assertNull(Entry.confirmed(p, seal(), "N48-lot", mint, false, at))
    }

    @Test fun exactPositionMintAndModeAreMandatoryForBasisAndFrozenFeatures() {
        assertNull(Entry.confirmed(position(), seal(), "other-lot", mint, false, at))
        assertNull(Entry.confirmed(position(), seal(), "N48-lot", "other-mint", false, at))
        assertNull(Entry.confirmed(position(), seal(), "N48-lot", mint, true, at))
        for (s in listOf(seal().copy(positionId = "older"), seal().copy(mint = "other"),
            seal().copy(mode8090 = "PAPER"), seal().copy(entryTimestampMs = at + 1L)))
            assertNull(Entry.confirmed(position(), s, "N48-lot", mint, false, at))
    }

    @Test fun measuredZeroStaysPresentWhileMissingHolderAgeAndVolumeStayUnknown() {
        val e = confirmed(s = seal(mapOf("buyRatio" to 0.0, "holderConc" to 0.0, "liquidity" to 0.0)))
        assertEquals(0.0, requireNotNull(e.observation("buyRatio")), 0.0)
        assertEquals(0.0, requireNotNull(e.observation("holderConc")), 0.0)
        assertEquals(0.0, requireNotNull(e.decisionLiquidityUsd), 0.0)
        assertNull(Entry.holderCount(e)); assertNull(Entry.tokenAgeSeconds(e))
        assertNull(e.observation("volume24hUsd")); assertNull(e.decisionMarketCapUsd)
    }

    @Test fun decisionVolumeAndTokenBirthAgeAreLiteralFrozenObservations() {
        val values = linkedMapOf("mcap" to 41_000.0, "liquidity" to 9_000.0,
            "volume24hUsd" to 123_456.0, "tokenAge" to 1.25, "holderCount" to 73.0)
        val s = seal(values)
        values["mcap"] = 900_000.0; values["volume24hUsd"] = 1.0
        val e = confirmed(s = s)
        assertEquals(41_000.0, requireNotNull(e.decisionMarketCapUsd), 0.0)
        assertEquals(123_456.0, requireNotNull(e.observation("volume24hUsd")), 0.0)
        assertEquals(75, Entry.tokenAgeSeconds(e)); assertEquals(73, Entry.holderCount(e))
        assertNotEquals(9_000.0 * 0.05, e.observation("volume24hUsd"))
    }

    @Test fun lateOrAbsentWitnessCannotBorrowLegacyDefaultsOrLaterMarketFacts() {
        assertTrue(confirmed(s = seal(mapOf("mcap" to 1_000_000.0), at + 1L)).observations.isEmpty())
        val e = confirmed(s = null)
        assertNull(e.decisionMarketCapUsd); assertNull(e.decisionLiquidityUsd); assertNull(e.decisionScore)
        assertNull(Entry.holderCount(e)); assertNull(Entry.tokenAgeSeconds(e))
    }

    @Test fun onlyExactSubmittedAttemptCanBindPendingNativeOwnership() {
        val p = pending(); val c = confirmed()
        assertTrue(Entry.canProject(p, c))
        assertFalse(Entry.canProject(p, c.copy(attemptId = "new-attempt")))
        assertFalse(Entry.canProject(p, c.copy(sourceEntryTimeMs = at + 1L)))
        assertFalse(Entry.canProject(p, c.copy(mint = "different")))
        assertFalse(Entry.canProject(p, c.copy(isPaper = true)))
        assertFalse(Entry.canProject(p, p))
        assertTrue(Entry.canProject(p.copy(positionId = "expired-reservation"), c))
    }

    @Test fun finalizedOldLotCannotProjectOntoSameMintReentry() {
        val e = confirmed()
        assertTrue(Entry.canProject(e, e.copy(attemptId = "")))
        assertFalse(Entry.canProject(e.copy(positionId = "new-lot"), e))
        assertFalse(Entry.canProject(null, e))
    }

    @Test fun canonicalPartialProjectsRemainingBasisWithoutChangingOriginalEntryDenominator() {
        val e = confirmed(position().copy(lifecycle = Cpa.Lifecycle.PARTIALLY_CLOSED,
            remainingQtyRaw = BigInteger.valueOf(150_000L), soldCostBasisSol = 0.09))
        assertEquals(0.03, requireNotNull(e.remainingCostSol), 1e-12)
        assertEquals(0.12, requireNotNull(e.originalCostSol), 0.0)
        assertEquals(600.0, requireNotNull(e.originalQty), 0.0)
    }

    @Test fun provisionalQuoteCannotSeedAFalseHighWaterButVerifiedPeakIsRetained() {
        assertEquals(0.02, Entry.highWater(false, 200.0, 0.02), 0.0)
        assertEquals(0.04, Entry.highWater(true, 0.04, 0.02), 0.0)
        assertEquals(0.02, Entry.highWater(true, Double.NaN, 0.02), 0.0)
    }

    @Test fun reservedExactPositionSurvivesRestartWithoutPretendingPendingIsConfirmed() {
        val restored = requireNotNull(Entry.pending(mint, false, "", at, "N48-lot", "MOONSHOT"))
        assertFalse(restored.confirmed); assertNull(restored.entryPriceUsd)
        assertTrue(Entry.canProject(restored, confirmed().copy(attemptId = "")))
        assertFalse(Entry.canProject(restored, confirmed().copy(positionId = "another-lot")))
        assertNull(Entry.confirmed(position().copy(lifecycle = Cpa.Lifecycle.PENDING_ENTRY), seal(),
            "N48-lot", mint, false, at))
    }

    @Test fun restoredCanonicalOpenClockDoesNotDiscardItsOwnExactEntrySeal() {
        val e = requireNotNull(Entry.confirmed(position(), seal(mapOf("tokenAge" to 2.0)),
            "N48-lot", mint, false, position().openedAtMs))
        assertEquals(at, e.sourceEntryTimeMs)
        assertEquals(120, Entry.tokenAgeSeconds(e))
    }

    @Test fun laneOwnershipAndRawNativeScaleArePreservedAtTheSealBoundary() {
        assertNull(Entry.confirmed(position(), seal().copy(entryLane = "QUALITY"), "N48-lot", mint, false, at))
        assertFalse(Entry.canProject(pending().copy(lane = "QUALITY"), confirmed()))
        val e = confirmed(s = seal(mapOf("nativeScore8528_MOONSHOT" to 150.0)))
        assertEquals(150.0, requireNotNull(e.decisionScore), 0.0)
        val blue = requireNotNull(Entry.confirmed(position().copy(lane = "BLUE_CHIP"),
            seal().copy(entryLane = "BLUECHIP"), "N48-lot", mint, false, at))
        assertEquals("BLUECHIP", blue.lane)
        val capture = File("src/main/kotlin/com/lifecyclebot/engine/truth/AdaptiveEntryWitness8527.kt").readText()
        val nativeLine = capture.lineSequence().single { it.contains("put(\"nativeScore8528_") }
        assertFalse(nativeLine.contains("0.0..100.0"))
    }

    @Test fun savedActualBasisIsSeparateFromPendingQuotesAndUnknownObservations() {
        assertEquals(0.02, requireNotNull(Entry.restoredBasis(0.02, 99.0, true)), 0.0)
        assertEquals(0.015, requireNotNull(Entry.restoredBasis(null, 0.015, false)), 0.0)
        assertNull(Entry.restoredBasis(null, 99.0, true))
        assertNull(Entry.restoredBasis(null, Double.NaN, false))
        assertNull(Entry.restoredBasis(null, 0.0, false))
    }

    @Test fun actualPositionCodecRetainsPendingIdAndUnknownsWithoutDroppingCheckpoint() {
        val values = linkedMapOf<String, Any?>()
        val prefsField = PositionPersistence::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        val prefsType = prefsField.type
        val editorType = prefsType.getMethod("edit").returnType
        lateinit var editor: Any
        editor = java.lang.reflect.Proxy.newProxyInstance(editorType.classLoader, arrayOf(editorType)) { _, method, args ->
            when (method.name) {
                "putString", "putLong", "putInt" -> { values[args!![0] as String] = args[1]; editor }
                "apply" -> null
                "commit" -> true
                else -> null
            }
        }
        val prefs = java.lang.reflect.Proxy.newProxyInstance(prefsType.classLoader, arrayOf(prefsType)) { _, method, args ->
            when (method.name) {
                "getString" -> values[args!![0] as String] ?: args[1]
                "edit" -> editor
                else -> null
            }
        }
        val old = prefsField.get(PositionPersistence)
        try {
            prefsField.set(PositionPersistence, prefs)
            val keyField = PositionPersistence::class.java.getDeclaredField("KEY_POSITIONS").apply { isAccessible = true }
            val key = keyField.get(PositionPersistence) as String
            val row = org.json.JSONObject().put("mint", mint).put("entryTime", at)
                .put("entryPrice", "0.0000000123456789").put("costSol", "0.12")
                .put("qtyToken", "600.0").put("entryLiquidityUsd", "NaN")
                .put("pendingVerify", true).put("isPaperPosition", false).put("positionId8384", "N48-lot")
            values[key] = org.json.JSONArray().put(row).toString()
            val load = PositionPersistence::class.java.getDeclaredMethod("loadPositionsInternal").apply { isAccessible = true }
            val save = PositionPersistence::class.java.getDeclaredMethod("savePositionsInternal", Map::class.java).apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val first = load.invoke(PositionPersistence) as Map<String, PositionPersistence.PersistedPosition>
            assertEquals(1, first.size)
            save.invoke(PositionPersistence, first)
            @Suppress("UNCHECKED_CAST")
            val back = (load.invoke(PositionPersistence) as Map<String, PositionPersistence.PersistedPosition>).getValue(mint)
            assertEquals("N48-lot", back.positionId8384); assertTrue(back.pendingVerify)
            assertEquals(0.0000000123456789, back.entryPrice, 0.0)
            assertTrue(back.entryLiquidityUsd.isNaN())
            assertNull(Entry.restoredBasis(null, back.entryPrice, back.pendingVerify))
        } finally { prefsField.set(PositionPersistence, old) }
    }

    @Test fun fiveNativeRestoreReadersNeverReplaceEntryWithLaterMarksOrHoldingAge() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt").readText()
        val sections = listOf("QUALITY" to "BLUE_CHIP", "BLUE_CHIP" to "DIP_HUNTER",
            "PROJECT_SNIPER" to "MOONSHOT", "MOONSHOT" to "SHITCOIN", "SHITCOIN" to "TREASURY")
        for ((lane, next) in sections) {
            val block = s.substringAfter("if (restoredLayer.equals(\"$lane\"")
                .substringBefore("if (restoredLayer.equals(\"$next\"")
                .substringBefore("if ((restoredLayer.equals(\"$next\"")
            assertTrue(lane, block.contains("entryContext9320 = nativeEntry9320"))
            assertFalse(lane, block.contains("?: saved.lastKnownMcap"))
            assertFalse(lane, block.contains("?: saved.lastKnownLiquidity"))
            assertFalse(lane, block.contains("?: saved.lastKnownPrice"))
            assertFalse(lane, block.contains("System.currentTimeMillis() - saved.entryTime"))
        }
    }

    @Suppress("UNCHECKED_CAST") private fun <T> book(owner: Any, name: String): MutableMap<String, T> =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as MutableMap<String, T>

    @Test fun pendingRestoreAcquiresKnownNativeScoreAndUnknownRefreshCannotEraseIt() {
        val moon = book<Moon.MoonshotPosition>(Moon, "livePositions")
        val quality = book<Quality.QualityPosition>(Quality, "livePositions")
        val blue = book<Blue.BlueChipPosition>(Blue, "livePositions")
        val shit = book<Shit.ShitCoinPosition>(Shit, "livePositions")
        val monitor = book<Rug.MonitoredPosition>(Rug, "monitoredPositions")
        val oldMoon = moon[mint]; val oldQuality = quality[mint]; val oldBlue = blue[mint]
        val oldShit = shit[mint]; val oldMonitor = monitor[mint]
        fun score(lane: String, value: Double) = confirmed(position().copy(lane = lane),
            seal(mapOf("nativeScore8528_$lane" to value)).copy(entryLane = lane))
        try {
            moon[mint] = Moon.MoonshotPosition(mint, "N48", Double.NaN, Double.NaN, at, 88.0, -15.0,
                Double.NaN, Double.NaN, Double.NaN, Moon.SpaceMode.ORBITAL, false, entryContext9320 = pending())
            quality[mint] = Quality.QualityPosition(mint, "N48", Double.NaN, at, Double.NaN, Double.NaN,
                55.0, -12.0, entryScore = 0, entryContext9320 = pending().copy(lane = "QUALITY"))
            blue[mint] = Blue.BlueChipPosition(mint, "N48", Double.NaN, Double.NaN, at, Double.NaN, Double.NaN,
                false, 55.0, -12.0, entryScore = 0, entryContext9320 = pending().copy(lane = "BLUECHIP"))
            shit[mint] = Shit.ShitCoinPosition(mint, "N48", Double.NaN, Double.NaN, at, Double.NaN, Double.NaN,
                false, 55.0, -12.0, Shit.LaunchPlatform.PUMP_FUN, entryScore = 0,
                entryContext9320 = pending().copy(lane = "SHITCOIN"))
            Moon.projectEntry9320(score("MOONSHOT", 150.0))
            Quality.projectEntry9320(score("QUALITY", 87.0))
            Blue.projectEntry9320(score("BLUECHIP", 93.0))
            Shit.projectEntry9320(score("SHITCOIN", 72.0))
            assertEquals(150.0, requireNotNull(moon[mint]).entryScore, 0.0)
            assertEquals(87, requireNotNull(quality[mint]).entryScore)
            assertEquals(93, requireNotNull(blue[mint]).entryScore)
            assertEquals(72, requireNotNull(shit[mint]).entryScore)
            Moon.projectEntry9320(score("MOONSHOT", 150.0).copy(decisionScore = null))
            Quality.projectEntry9320(score("QUALITY", 87.0).copy(decisionScore = null))
            Blue.projectEntry9320(score("BLUECHIP", 93.0).copy(decisionScore = null))
            Shit.projectEntry9320(score("SHITCOIN", 72.0).copy(decisionScore = null))
            assertEquals(150.0, requireNotNull(moon[mint]).entryScore, 0.0)
            assertEquals(87, requireNotNull(quality[mint]).entryScore)
            assertEquals(93, requireNotNull(blue[mint]).entryScore)
            assertEquals(72, requireNotNull(shit[mint]).entryScore)
        } finally {
            if (oldMoon == null) moon.remove(mint) else moon[mint] = oldMoon
            if (oldQuality == null) quality.remove(mint) else quality[mint] = oldQuality
            if (oldBlue == null) blue.remove(mint) else blue[mint] = oldBlue
            if (oldShit == null) shit.remove(mint) else shit[mint] = oldShit
            if (oldMonitor == null) monitor.remove(mint) else monitor[mint] = oldMonitor
        }
    }

    @Test fun actualMoonshotProjectionReplacesPendingBasisOnceAndPreservesExitPolicy() {
        val b = book<Moon.MoonshotPosition>(Moon, "livePositions")
        val old = b[mint]
        try {
            b[mint] = Moon.MoonshotPosition(mint, "N48", Double.NaN, Double.NaN, at, 88.0, -15.0,
                Double.NaN, Double.NaN, 73.0, Moon.SpaceMode.ORBITAL, false,
                highWaterMark = 200.0, entryContext9320 = pending())
            val e = confirmed(s = seal(mapOf("volume24hUsd" to 1000.0)))
            Moon.projectEntry9320(e)
            val p = requireNotNull(b[mint])
            assertEquals(0.02, p.entryPrice, 0.0); assertEquals(0.12, p.entrySol, 0.0)
            assertEquals(0.02, p.highWaterMark, 0.0)
            assertEquals(88.0, p.takeProfitPct, 0.0); assertEquals(-15.0, p.stopLossPct, 0.0)
            assertNull(p.entryHolderCount); assertNull(p.entryAgeMinutes)
            assertEquals(1000.0, requireNotNull(p.entryVolumeUsd), 0.0)
            Moon.projectEntry9320(e); assertSame(p, b[mint])
            b[mint] = p.copy(entryContext9320 = e.copy(positionId = "new-lot"))
            val newer = b[mint]; Moon.projectEntry9320(e); assertSame(newer, b[mint])
        } finally { if (old == null) b.remove(mint) else b[mint] = old }
    }

    @Test fun actualSniperProjectionAcquiresSameLotBasisAndRejectsWrongAttemptOrMode() {
        val b = book<Sniper.SniperMission>(Sniper, "activeMissions"); val old = b[mint]
        try {
            val p = Sniper.SniperMission(mint, "N48", Double.NaN, Double.NaN, at, -1,
                Double.NaN, Double.NaN, Double.NaN, 200.0, entryContext9320 = pending().copy(lane = "PROJECT_SNIPER"))
            b[mint] = p
            Sniper.projectEntry9320(confirmed().copy(lane = "PROJECT_SNIPER", attemptId = "other")); assertSame(p, b[mint])
            Sniper.projectEntry9320(confirmed().copy(lane = "PROJECT_SNIPER", isPaper = true)); assertSame(p, b[mint])
            Sniper.projectEntry9320(confirmed(s = seal(mapOf("tokenAge" to 1.25))).copy(lane = "PROJECT_SNIPER"))
            val result = requireNotNull(b[mint])
            assertEquals(75, result.tokenAgeSecs); assertEquals(0.02, result.entryPrice, 0.0)
            assertEquals(0.02, result.highestPrice, 0.0); assertEquals(0.12, result.entrySol, 0.0)
        } finally { if (old == null) b.remove(mint) else b[mint] = old }
    }

    @Test fun qualityBlueChipAndShitcoinUseSameCanonicalProjectionWithoutChangingTpSl() {
        val q = book<Quality.QualityPosition>(Quality, "livePositions")
        val b = book<Blue.BlueChipPosition>(Blue, "livePositions")
        val s = book<Shit.ShitCoinPosition>(Shit, "livePositions")
        val monitor = book<Rug.MonitoredPosition>(Rug, "monitoredPositions")
        val oldQ = q[mint]; val oldB = b[mint]; val oldS = s[mint]; val oldMonitor = monitor[mint]
        try {
            q[mint] = Quality.QualityPosition(mint, "N48", Double.NaN, at, Double.NaN, Double.NaN, 55.0, -12.0,
                entryContext9320 = pending().copy(lane = "QUALITY"))
            b[mint] = Blue.BlueChipPosition(mint, "N48", Double.NaN, Double.NaN, at, Double.NaN, Double.NaN,
                false, 55.0, -12.0, entryContext9320 = pending().copy(lane = "BLUECHIP"))
            s[mint] = Shit.ShitCoinPosition(mint, "N48", Double.NaN, Double.NaN, at, Double.NaN, Double.NaN,
                false, 55.0, -12.0, Shit.LaunchPlatform.PUMP_FUN, entryContext9320 = pending().copy(lane = "SHITCOIN"))
            val c = confirmed()
            Quality.projectEntry9320(c.copy(lane = "QUALITY")); Blue.projectEntry9320(c.copy(lane = "BLUECHIP")); Shit.projectEntry9320(c.copy(lane = "SHITCOIN"))
            assertEquals(0.02, requireNotNull(q[mint]).entryPrice, 0.0)
            assertEquals(0.12, requireNotNull(b[mint]).entrySol, 0.0)
            assertEquals(0.02, requireNotNull(s[mint]).highWaterMark, 0.0)
            assertEquals(55.0, requireNotNull(q[mint]).takeProfitPct, 0.0)
            assertEquals(-12.0, requireNotNull(s[mint]).stopLossPct, 0.0)
            assertNull(requireNotNull(s[mint]).entryVolumeUsd)
            val actualMonitor = requireNotNull(monitor[mint])
            assertEquals(0.02, actualMonitor.entryPrice, 0.0)
            assertEquals(-1, actualMonitor.entryHolders)
            Shit.projectEntry9320(c.copy(lane = "SHITCOIN"))
            assertSame(actualMonitor, monitor[mint])
        } finally {
            if (oldQ == null) q.remove(mint) else q[mint] = oldQ
            if (oldB == null) b.remove(mint) else b[mint] = oldB
            if (oldS == null) s.remove(mint) else s[mint] = oldS
            if (oldMonitor == null) monitor.remove(mint) else monitor[mint] = oldMonitor
        }
    }

    @Test fun nativeProjectionsDoNotResurrectRemovedPositionsOrOverwriteOtherModeBooks() {
        val live = book<Moon.MoonshotPosition>(Moon, "livePositions")
        val paper = book<Moon.MoonshotPosition>(Moon, "paperPositions")
        val oldL = live.remove(mint); val oldP = paper[mint]
        try {
            val p = Moon.MoonshotPosition(mint, "N48", 2.0, 3.0, at, 88.0, -15.0, 1000.0, 1000.0, 73.0,
                Moon.SpaceMode.ORBITAL, true, entryContext9320 = pending().copy(isPaper = true))
            paper[mint] = p
            Moon.projectEntry9320(confirmed())
            assertFalse(live.containsKey(mint)); assertSame(p, paper[mint])
        } finally {
            if (oldL != null) live[mint] = oldL
            if (oldP == null) paper.remove(mint) else paper[mint] = oldP
        }
    }

    @Test fun actualRegistrationAndFinalityBothRefreshExactContextWithoutProxiesOrCurrentPriceFallback() {
        fun source(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()
        val bot = source("engine/BotService.kt")
        val moon = bot.substringAfter("val moonshotEntry9320 =").substringBefore("ts.position.tradingMode = \"MOONSHOT_")
        assertTrue(moon.contains("refreshVerified(ts, moonshotAttemptId)"))
        assertFalse(moon.contains("entryPrice = ts.ref")); assertFalse(moon.contains("addedToWatchlistAt"))
        assertFalse(moon.contains("* 0.05")); assertFalse(moon.contains("entryHolderCount = ts.history"))
        val recovery = bot.substringAfter("private fun adoptMoonshot9088(").substringBefore("private fun adoptShitCoin9088(")
        assertFalse(recovery.contains("30 * 60_000L")); assertFalse(recovery.contains("100_000.0"))
        assertFalse(recovery.contains("5_000.0")); assertFalse(recovery.contains("entryScore = 50.0"))
        val executorSource = source("engine/Executor.kt")
        assertTrue(executorSource.contains("fun promoteVerifiedLiveBuy("))
        val executor = executorSource.substringAfter("fun promoteVerifiedLiveBuy(").substringBefore("fun buildOwnerAccountProof(")
        assertTrue(executor.contains("VerifiedEntryHandoff9508.publish(ts, capturedEntry9508, committedReceipt9508)"))
        assertTrue(executor.contains("VerifiedBuyContinuation9508.currentPosition(ts, committedReceipt9508) != null"))
        val refresh = executor.substringAfter("if (isCurrentLot9508()) try {").substringBefore("} catch")
        assertTrue(refresh.contains("NativeEntryProjection9320.refreshVerified(ts, requireNotNull(sealedIntent7835).attemptId)"))
        assertFalse(executor.contains("ts.position = promoted"))
        val projection = source("engine/truth/NativeEntryProjection9320.kt")
        assertTrue(projection.contains("getPosition(view.positionId)"))
        assertTrue(projection.contains("cachedManagement8384(view.positionId)"))
        assertFalse(projection.contains("openPositions()")); assertFalse(projection.contains(".snapshot("))
    }
}
