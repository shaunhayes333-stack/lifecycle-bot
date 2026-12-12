package com.lifecyclebot.engine

import com.lifecyclebot.data.PositionProfitWitness9465 as W
import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.truth.ExitReturnBasis9465 as B
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.io.File

/** Typed checkpoint migration and the existing native raw-price restore handoff. No legacy peak is assigned a unit. */
class Aate9465ProfitRestoreTest {
    private val scope = P.ProfitScope9465("fullMint9465", "LIVE:fullMint9465:entry", 1000L, 9L)
    private val saved = W(scope.mint, scope.positionId, scope.entryTime, B.NET_SOL_ON_COST, .001, 64.0, 2000L)
    private fun view(net: Double = 20.0, cost: Double = 1.0, qty: Double = 1000.0) = P.View(
        1.0, qty, cost, 2.42, "HELD_QUANTITY_EXIT_ESTIMATE", 0L, true, true, true, "", net,
        cost * net / 100.0, cost * (1.0 + net / 100.0), net, cost * net / 100.0)
    private fun adopt(w: W? = saved, v: P.View = view(), at: Long = 3000L): P.ProfitReturn9465? {
        P.witnessProfit9465(scope, v, at, w)
        return P.profitReturnFromView9465(scope, v, at)
    }
    @Before fun reset() { P.resetProfitWitnessForTest9465() }
    @After fun clean() { P.resetProfitWitnessForTest9465() }

    private fun rawToken() = TokenState(scope.mint, position = Position(positionId = scope.positionId,
        entryTime = scope.entryTime, qtyToken = 1000.0, costSol = 1.0, entryPrice = 1.0, isPaperPosition = false))
    private fun rawScope() = scope.copy(generation = BotRuntimeController.currentGeneration())

    @Test fun rawHistoryStoresTheActualAcceptedUsdValueRatherThanTheEconomicMultiple() {
        val ts = rawToken()
        P.witnessProfit9465(rawScope(), view(64.0).copy(markUsd = 3.5), 3000L)
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 3000L)!!, 0.0)
        assertNotEquals(1.64, P.verifiedRawHigh9465(ts, 1.0, 3000L)!!, 1e-9)
        P.witnessProfit9465(rawScope(), view(20.0), 3001L)
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 3001L)!!, 0.0)
    }

    @Test fun costCorrectionResetsNetProtectionButPreservesActualSameEntryRawHistory() {
        val ts = rawToken()
        P.witnessProfit9465(rawScope(), view(64.0).copy(markUsd = 3.5), 3000L)
        val corrected = view(cost = 1.02)
        P.witnessProfit9465(rawScope(), corrected, 3001L)
        assertEquals(20.0, P.profitReturnFromView9465(rawScope(), corrected, 3001L)!!.peakPct, 0.0)
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 3001L)!!, 0.0)
    }

    @Test fun rawEntryDenominationCorrectionCannotImportThePreviousHigh() {
        val ts = rawToken()
        P.witnessProfit9465(rawScope(), view(64.0).copy(markUsd = 3.5), 3000L)
        P.witnessProfit9465(rawScope(), view().copy(entryUsd = 2.0), 3001L)
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 3001L))
        assertEquals(2.42, P.verifiedRawHigh9465(ts, 2.0, 3001L)!!, 0.0)
    }

    @Test fun rawCheckpointIsOptionalAndCanSurviveAProvedCostCorrectionOnRestart() {
        val ts = rawToken()
        val raw = saved.copy(rawEntryUsd = 1.0, rawHighUsd = 3.5)
        assertEquals(raw, W.fromJson9465(JSONObject(raw.toJson9465().toString())))
        assertFalse(W.fromJson9465(saved.toJson9465())!!.hasRawPrice9465())
        P.witnessProfit9465(rawScope(), view(cost = 1.02), 3000L, raw)
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 3000L)!!, 0.0)
        assertEquals(20.0, P.profitReturnFromView9465(rawScope(), view(cost = 1.02), 3000L)!!.peakPct, 0.0)
    }

    @Test fun missingStaleOrForeignRawEvidenceCannotInventAHigh() {
        val ts = rawToken()
        P.witnessProfit9465(rawScope(), view().copy(markUsd = Double.NaN), 3000L)
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 3000L))
        P.resetProfitWitnessForTest9465()
        P.witnessProfit9465(rawScope(), view().copy(markAgeMs = 30001L), 40000L)
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 40000L))
        ts.position.profitWitness9465 = saved.copy(rawEntryUsd = 1.0, rawHighUsd = 3.5, positionId = "other-lot")
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 40000L))
        ts.position.profitWitness9465 = saved.copy(rawEntryUsd = 1.0, rawHighUsd = 3.5)
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 1999L))
        assertNull(P.verifiedRawHigh9465(ts, 2.0, 3000L))
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 3000L)!!, 0.0)
    }

    @Test fun anOlderQuoteDuringACostCorrectionCannotImportFutureRawHistory() {
        val ts = rawToken()
        P.witnessProfit9465(rawScope(), view(64.0).copy(markUsd = 3.5), 4000L)
        P.witnessProfit9465(rawScope(), view(cost = 1.02), 3000L)
        assertNull(P.profitReturnFromView9465(rawScope(), view(cost = 1.02), 3000L))
        assertNull(P.verifiedRawHigh9465(ts, 1.0, 3000L))
        assertEquals(3.5, P.verifiedRawHigh9465(ts, 1.0, 4000L)!!, 0.0)
    }

    @Test fun typedCheckpointRoundTripsAndLegacyRemainsAbsent() {
        assertEquals(saved, W.fromJson9465(JSONObject(saved.toJson9465().toString())))
        assertNull(W.fromJson9465(null)); assertNull(W.fromJson9465(JSONObject().put("peakGainPct", 64.0)))
        assertNull(W.fromJson9465(saved.toJson9465()!!.put("schema", 2)))
        for (bad in listOf(saved.copy(denominator = Double.NaN), saved.copy(peakPct = Double.POSITIVE_INFINITY),
            saved.copy(returnBasis = "UNKNOWN"), saved.copy(markAtMs = 999L))) assertNull(bad.toJson9465())
    }

    @Test fun freshExactLotProofAdoptsKnownPeakInTheNewRuntimeWindow() {
        val out = adopt()!!
        assertEquals(64.0, out.peakPct, 0.0); assertEquals(20.0, out.pnlPct, 0.0)
        assertTrue(out.comparisonKey.contains("|9|")); assertEquals(3000L, out.markAtMs)
        assertFalse(RunnerDoctrine8584.trailDue8759(out.comparisonKey, "MOONSHOT", out.pnlPct, out.peakPct, out.markAtMs))
        // 8759's separate paired-high memory was and remains RAM-only. Restoring one old peak does not invent
        // two corroborating high marks. Fresh highs re-arm it; ordinary exit doors can still use the known window.
        val next = adopt(at = 3001L)!!
        assertFalse(RunnerDoctrine8584.trailDue8759(next.comparisonKey, "MOONSHOT", next.pnlPct, next.peakPct, next.markAtMs))
        for (at in listOf(3002L, 3003L)) {
            val high = adopt(v = view(64.0), at = at)!!
            assertFalse(RunnerDoctrine8584.trailDue8759(high.comparisonKey, "MOONSHOT", high.pnlPct, high.peakPct, high.markAtMs))
        }
        val firstLow = adopt(at = 3004L)!!
        assertFalse(RunnerDoctrine8584.trailDue8759(firstLow.comparisonKey, "MOONSHOT", firstLow.pnlPct, firstLow.peakPct, firstLow.markAtMs))
        val secondLow = adopt(at = 3005L)!!
        assertTrue(RunnerDoctrine8584.trailDue8759(secondLow.comparisonKey, "MOONSHOT", secondLow.pnlPct, secondLow.peakPct, secondLow.markAtMs))
    }

    @Test fun proportionalPartialPreservesTheOriginalUnitWindow() {
        val partial = adopt(v = view(cost = .75, qty = 750.0))!!
        assertEquals(64.0, partial.peakPct, 0.0)
    }

    @Test fun aCostRevisionRebuildsRatherThanImportingTheOldHigh() {
        assertEquals(20.0, adopt(v = view(cost = 1.0187283237))!!.peakPct, 0.0)
    }

    @Test fun wrongMintPositionOrEntryCannotRestoreAnotherLot() {
        for (bad in listOf(saved.copy(mint = "otherMint"), saved.copy(positionId = "otherPosition"),
            saved.copy(entryTimeMs = 1001L), saved.copy(returnBasis = B.PRICE_RETURN))) {
            P.resetProfitWitnessForTest9465(); assertEquals(20.0, adopt(bad)!!.peakPct, 0.0)
        }
    }

    @Test fun runtimeFallbackMayRebuildButCannotAdoptCanonicalHistoricalProtection() {
        assertEquals(20.0, adopt(v = view().copy(canonicalBasis = false))!!.peakPct, 0.0)
    }

    @Test fun oldOrStaleQuotesCannotAuthorizeRestoredProtection() {
        assertNull(adopt(at = 999L))
        assertNull(adopt(v = view().copy(markAgeMs = 30001L), at = 100000L))
        assertNull(adopt(v = view().copy(markVerified = false)))
        assertEquals(20.0, adopt(saved.copy(markAtMs = 4000L))!!.peakPct, 0.0)
    }

    @Test fun nativePriceReturnHasItsOwnTypedEntryDenominator() {
        val v = view().copy(solanaPosition = false)
        assertEquals(64.0, adopt(saved.copy(returnBasis = B.PRICE_RETURN, denominator = 1.0), v)!!.peakPct, 0.0)
    }

    @Test fun nativeRestoreUsesTheActualPricePairAndKeepsUnknownUnarmed() {
        assertEquals(250.0, PositionPersistence.nativePeak9465(1.0, 3.5), 0.0)
        assertEquals(0.0, PositionPersistence.nativePeak9465(0.0, 3.5), 0.0)
        assertEquals(0.0, PositionPersistence.nativePeak9465(1.0, Double.NaN), 0.0)
        assertEquals(0.0, PositionPersistence.nativePeak9465(1.0, .9), 0.0)
        assertEquals(64.0, PositionPersistence.nativePeak9465(1.0, 1.64), 1e-9)
    }

    @Test fun checkpointAndAllSevenNativeHandoffsKeepExplicitStoredSemantics() {
        val src = sequenceOf(File("src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt"),
            File("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt"))
            .first { it.isFile }.readText()
        assertTrue(src.contains("peakGainPct = saved.peakGainPct")) // historical display field retained
        assertTrue(src.contains("profitWitness9465 = saved.profitWitness9465"))
        assertTrue(src.contains("profitWitness9465 = pos.profitWitness9465"))
        assertTrue(src.contains("pos.profitWitness9465?.toJson9465()"))
        assertTrue(src.contains("fromJson9465(obj.optJSONObject(\"profitWitness9465\"))"))
        assertEquals(7, Regex("(?:peakPnlPct|recoveryHighPct) = nativePeak9465\\(").findAll(src).count())
        assertFalse(Regex("(?:peakPnlPct|recoveryHighPct) = saved.peakGainPct").containsMatchIn(src))
    }
}
