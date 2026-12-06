package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinGrades9286
import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.LaneGrade9077
import com.lifecyclebot.engine.truth.PathCompletion9308
import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Production replays: incomplete observations cannot masquerade as completed returns or learner authority. */
class Aate9308PathCompletionTest {
    private val at = 1_800_000_000_000L
    private val entry = at + 6_000L
    private val deadline = entry + 30 * 60_000L
    private val unit = LaneGrade9077.Design9077(null, 15.0, 1.0, source = "controlled horizon")
    private fun columns(path: List<Pair<Long, Double>>) = JSONObject("{" +
        TruePathLabel9264.columns9264(path, at, "9266").removePrefix(",") + "}")

    @Test fun onePrintRemainsOpenRatherThanAThreePercentCompletedLoss() {
        val path = listOf(entry to 1.0)
        assertNull(EdgeTruth9248.managedNet9248(path, at))
        val row = columns(path)
        assertTrue(row.isNull("tpNet9266"))
        assertEquals("OPEN", row.getString("tpCompletion9308"))
        assertEquals(-3.0, row.getDouble("tpMarkedNet9308"), 0.0)
        assertEquals(1, row.getInt("tpPrints9266"))
    }

    @Test fun aShortPositiveMarkIsStillNotACompletedWinner() {
        val path = listOf(entry to 1.0, entry + 60_000L to 1.2)
        assertNull(EdgeTruth9248.managedNet9248(path, at))
        assertEquals(17.0, EdgeTruth9248.managedNet9248(path, at, requireCompleteHorizon = false)!!, 1e-9)
        assertEquals(20.0, columns(path).getDouble("tpPeak9266"), 1e-9)
    }

    @Test fun arbitraryLatePricesNeitherWinNorLoseTheEarlierHorizon() {
        for (future in listOf(.1, 12.0)) {
            val path = listOf(entry to 1.0, entry + 60_000L to 1.1, deadline + 31 * 60_000L to future)
            assertNull(EdgeTruth9248.managedNet9248(path, at))
            assertEquals("STALE_HORIZON", EdgeTruth9248.replay9308(path, at)!!.status)
        }
    }

    @Test fun aBoundedBoundaryWitnessDoesNotLendItsFuturePriceToTheDeadline() {
        for (future in listOf(.1, 12.0)) {
            val path = listOf(entry to 1.0, deadline - 10_000L to 1.1, deadline + 10_000L to future)
            val result = EdgeTruth9248.replay9308(path, at)!!
            assertEquals(7.0, result.completedNet!!, 1e-9)
            assertEquals(deadline - 10_000L, result.quoteMs)
            assertEquals(deadline + 10_000L, result.witnessMs)
            assertEquals("HORIZON_MARK", result.status)
        }
    }

    @Test fun eitherStaleSideOfTheBoundaryMakesTheHorizonUnknown() {
        assertNull(EdgeTruth9248.managedNet9248(listOf(entry to 1.0, deadline - 60_001L to 1.1, deadline + 1L to 1.1), at))
        assertNull(EdgeTruth9248.managedNet9248(listOf(entry to 1.0, deadline - 1L to 1.1, deadline + 60_001L to 1.1), at))
        assertEquals(7.0, EdgeTruth9248.managedNet9248(listOf(entry to 1.0, deadline - 60_000L to 1.1, deadline + 60_000L to .1), at)!!, 1e-9)
    }

    @Test fun anExactDeadlineQuoteUsesItsOwnObservedPrice() {
        assertEquals(7.0, EdgeTruth9248.managedNet9248(listOf(entry to 1.0, deadline to 1.1), at)!!, 1e-9)
    }

    @Test fun aWitnessedStopKeepsItsObservedGapLossBeforeLaterRecovery() {
        val path = listOf(entry to 1.0, entry + 10_000L to .95, entry + 20_000L to .4, entry + 30_000L to 12.0)
        assertEquals(-63.0, EdgeTruth9248.managedNet9248(path, at)!!, 1e-9)
        assertEquals(1100.0, columns(path).getDouble("tpPeak9266"), 1e-9)
        assertEquals(-63.0, columns(path).getDouble("tpNet9266"), 1e-9)
    }

    @Test fun observedLargeRunsRetainTheirModeledTrailingExit() {
        for ((high, out, expected) in listOf(Triple(7.0, 5.9, 487.0), Triple(12.0, 10.0, 897.0))) {
            val path = listOf(entry to 1.0, entry + 10_000L to high, entry + 20_000L to out)
            assertEquals(expected, EdgeTruth9248.managedNet9248(path, at)!!, 1e-9)
            val moon = LaneGrade9077.DESIGNS_9077.getValue("MOONSHOT")
            assertEquals(expected, LaneGrade9077.grade9077(moon, path, entry, deadline, 3.0, 120_000L)!!.net, 1e-9)
        }
    }

    @Test fun theExistingHundredFoldUnitAnomalyGuardIsPreserved() {
        val moon = LaneGrade9077.DESIGNS_9077.getValue("MOONSHOT")
        assertNull(LaneGrade9077.grade9077(moon, listOf(entry to 1.0, entry + 1_000L to 101.0), entry, deadline, 3.0, 120_000L))
    }

    @Test fun laneTimeExitUsesThePreDeadlineMarkAndExplicitObservationClocks() {
        val path = listOf(entry to 1.0, entry + 55_000L to 1.1, entry + 65_000L to 2.0)
        val grade = LaneGrade9077.grade9077(unit, path, entry, entry + 120_000L, 3.0, 120_000L)!!
        assertEquals(7.0, grade.net, 1e-9)
        assertEquals(60L, grade.heldS)
        assertEquals(entry + 55_000L, grade.quoteMs9308)
        assertEquals(entry + 65_000L, grade.witnessMs9308)
    }

    @Test fun lanePathsRespectTheirExistingGapCeiling() {
        val path = listOf(entry to 1.0, entry + 55_000L to 1.1, entry + 65_000L to 2.0)
        assertNull(LaneGrade9077.grade9077(unit, path, entry, entry + 120_000L, 3.0, 50_000L))
        assertNull(LaneGrade9077.grade9077(unit, listOf(entry to 1.0), entry, entry + 120_000L, 3.0, 120_000L))
    }

    @Test fun outOfOrderOrInvalidObservationsCannotManufactureAnExit() {
        val backwards = listOf(entry to 1.0, entry + 20_000L to 2.0, entry + 10_000L to .4)
        assertNull(EdgeTruth9248.managedNet9248(backwards, at))
        assertNull(LaneGrade9077.grade9077(unit, backwards, entry, deadline, 3.0, 120_000L))
        val invalid = listOf(entry to 1.0, entry + 10_000L to Double.NaN, entry + 20_000L to .4)
        assertNull(EdgeTruth9248.managedNet9248(invalid, at))
        assertEquals("INVALID_PRICE", EdgeTruth9248.replay9308(invalid, at)!!.status)
    }

    @Test fun incompleteKnownLaneRowsCarryUnknownInsteadOfFallingBackToOldLabels() {
        val row = "{\"t\":$at,\"horizonMs\":3600000,\"mint\":\"Synthetic9308\",\"lane\":\"EXPRESS\",\"admitted\":true,\"cost\":3,\"net\":900}"
        for (path in listOf<List<Pair<Long, Double>>?>(null, listOf(at to 1.0))) {
            val stamped = JSONObject(LaneGrade9077.stamp9077(row) { path })
            assertEquals(900.0, stamped.getDouble("net"), 0.0)
            assertEquals("UNKNOWN_PATH", stamped.getJSONObject("laneExit9077").getString("kind"))
            assertNull(CoinGrades9286.modeledNet9290(stamped))
        }
    }

    @Test fun onlyCorrectedClockBearingModeledLabelsCanTrainTheManagedBook() {
        val row = "{\"t\":$at,\"horizonMs\":3600000,\"mint\":\"Synthetic9308\",\"lane\":\"EXPRESS\",\"admitted\":true,\"cost\":3,\"net\":900}"
        val stamped = JSONObject(LaneGrade9077.stamp9077(row) { listOf(at to 1.0, at + 30_000L to 1.4) })
        assertEquals(27.0, CoinGrades9286.modeledNet9290(stamped)!!, 1e-9)
        val exit = stamped.getJSONObject("laneExit9077")
        exit.remove("pathBasis9308")
        assertNull("old raw evidence is retained but not recertified", CoinGrades9286.modeledNet9290(stamped))
        exit.put("pathBasis9308", PathCompletion9308.BASIS).put("quoteMs9308", at + 50 * 60_000L)
        assertNull("a future price is not an earlier exit", CoinGrades9286.modeledNet9290(stamped))
    }

    @Test fun invalidOrIncoherentStatisticsCannotProveSeparation() {
        val side = EdgeTruth9248.Side9248()
        side.add(Double.NaN); side.add(Double.POSITIVE_INFINITY); side.add(Double.MAX_VALUE)
        assertEquals(0L, side.n)
        assertFalse(EdgeTruth9248.validSide9308(EdgeTruth9248.Side9248(-1, 0.0, 0.0)))
        assertFalse(EdgeTruth9248.validSide9308(EdgeTruth9248.Side9248(1, 10.0, 1.0)))
        assertFalse(EdgeTruth9248.separates9248(EdgeTruth9248.Side9248(200, 0.0, 0.0), EdgeTruth9248.Side9248(200, 2000.0, 0.0)))
    }

    @Test fun unknownCleanGradeDoesNotSuddenlyRestoreLegacyInvertedModelAuthority() {
        try {
            EdgeTruth9248.resetForTest9248(); EdgeTruth9248.seedForTest9248()
            assertTrue(EdgeTruth9248.standsAside9248())
            val status = EdgeTruth9248.statusLine9248()
            assertTrue(status.contains("basis=${PathCompletion9308.BASIS}"))
            assertTrue(status.contains("legacyCompatibility{notPooled=true"))
            assertTrue(status.contains("forecastLoss=n0 forecastGain=n0"))
        } finally { EdgeTruth9248.resetForTest9248() }
    }
    @Test fun theNewStatsSchemaDoesNotPoolAnonymousOldOrMalformedAggregates() {
        assertNull(EdgeTruth9248.decode9308("8801,200,0,0,200,2000,20000"))
        val header = "${EdgeTruth9248.PATH_BASIS_9308},8801,200,0,0,200,2000,20000"
        val sides = EdgeTruth9248.decode9308(header)!!
        assertEquals(200L, sides.first.n)
        assertEquals(10.0, sides.second.mean(), 0.0)
        assertNull(EdgeTruth9248.decode9308(header.replace("20000", "NaN")))
        assertNull(EdgeTruth9248.decode9308(header.replace("20000", "1")))
        assertNull(EdgeTruth9248.decode9308(header.replace(",8801,", ",8802,")))
    }

    @Test fun theActualModelWorkerSeparatesMissingCompletionFromAnUnfilledEntry() {
        try {
            EdgeTruth9248.resetForTest9248()
            EdgeTruth9248.record9248("A".repeat(43), "CORE", 10.0, at)
            EdgeTruth9248.gradeDue9248(at + 33 * 60_000L) { _, _, _ -> listOf(entry to 1.0) }
            val status = EdgeTruth9248.statusLine9248()
            assertTrue(status, status.contains("forecastLoss=n0 forecastGain=n0"))
            assertTrue(status, status.contains("pending=0 unfilled=0 incomplete=1"))
        } finally { EdgeTruth9248.resetForTest9248() }
    }

    @Test fun aMissingLaterEndpointDoesNotEraseAnIndependentlyWitnessedEarlyLossOrWin() {
        val original = "{\"t\":$at,\"horizonMs\":3600000,\"mint\":\"Synthetic9308\",\"lane\":\"EXPRESS\",\"setup\":\"SYNTHETIC\",\"admitted\":true,\"cost\":3,\"net\":null,\"reason\":\"NO_PRICE_JUP_8884:NATIVE_READY\",\"diag8891\":{\"accepted\":8}}"
        for ((price, expected) in listOf(1.4 to 27.0, .7 to -33.0)) {
            val row = JSONObject(LaneGrade9077.stamp9077(original) { listOf(at to 1.0, at + 30_000L to price) })
            assertEquals(expected, CoinGrades9286.modeledNet9290(row)!!, 1e-9)
            val event = CoinGrades9286.outcome(row, at + 3_600_000L)!!
            assertEquals(expected, event.net!!, 1e-9)
            val payload = JSONObject(event.payload)
            assertFalse(payload.getBoolean("validEndpoint"))
            assertTrue(payload.getBoolean("validManaged9308"))
            assertNull("no outcome may use a future witness", CoinGrades9286.outcome(row, at + 20_000L)!!.net)
            row.put("quality9043", "QUARANTINED")
            assertNull(CoinGrades9286.modeledNet9290(row))
            row.remove("quality9043"); row.getJSONObject("diag8891").put("accepted", 3)
            assertNull(CoinGrades9286.modeledNet9290(row))
        }
    }

    @Test fun aCorrectedPathDoesNotOverrideWrongLaneLateOrUnreadableEndpointProvenance() {
        val source = "{\"t\":$at,\"horizonMs\":3600000,\"mint\":\"Synthetic9308\",\"lane\":\"EXPRESS\",\"cost\":3,\"net\":0}"
        val row = JSONObject(LaneGrade9077.stamp9077(source) { listOf(at to 1.0, at + 30_000L to 1.4) })
        row.put("lane", "MOONSHOT")
        assertNull(CoinGrades9286.modeledNet9290(row))
        row.put("lane", "EXPRESS").put("quality9043", "LATE")
        assertNull(CoinGrades9286.modeledNet9290(row))
        row.remove("quality9043"); row.remove("net")
        assertNull(CoinGrades9286.modeledNet9290(row))
    }

    @Test fun malformedCurrentStatsAreRetainedBeforeAnyCleanRewrite() {
        val dir = java.nio.file.Files.createTempDirectory("aate-path-proof-").toFile()
        try {
            val source = java.io.File(dir, "edge_truth_9308.txt")
            val original = "partially-written-source,NaN,not-a-valid-proof".toByteArray()
            source.writeBytes(original)
            assertTrue(EdgeTruth9248.preserveInvalid9308(source))
            assertFalse(source.exists())
            val retained = dir.listFiles()!!.single()
            assertArrayEquals(original, retained.readBytes())
            assertFalse(EdgeTruth9248.preserveInvalid9308(java.io.File(dir, "missing-source")))
            assertEquals("failed retention leaves the existing original receipt intact", 1, dir.listFiles()!!.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun conflictingEntryTimesDoNotChooseAnArbitraryPriceBasis() {
        val path = listOf(entry to 1.0, entry to 1.2, entry + 10_000L to .8)
        val replay = EdgeTruth9248.replay9308(path, at)!!
        assertEquals("AMBIGUOUS_TIME", replay.status)
        assertNull(replay.entryPrice); assertNull(replay.completedNet); assertNull(replay.markedNet)
        val row = columns(path)
        assertTrue(row.isNull("tpNet9266")); assertTrue(row.isNull("tpPeak9266"))
        assertEquals("AMBIGUOUS_TIME", LaneGrade9077.gradeWithReason9308(unit, path, entry, deadline, 3.0, 120_000L).reason)
    }

    @Test fun duplicateObservationsAndHarmlessTiesDoNotDiscardThePath() {
        val duplicate = listOf(entry to 1.0, entry to 1.0, entry + 10_000L to 2.0,
            entry + 10_000L to 2.0, entry + 20_000L to 1.6)
        assertEquals(57.0, EdgeTruth9248.managedNet9248(duplicate, at)!!, 1e-9)
        val harmless = listOf(entry to 1.0, entry + 10_000L to 1.05, entry + 10_000L to 1.1, entry + 20_000L to .8)
        assertEquals(-23.0, EdgeTruth9248.managedNet9248(harmless, at)!!, 1e-9)
        assertEquals(-23.0, LaneGrade9077.grade9077(unit, harmless, entry, deadline, 3.0, 120_000L)!!.net, 1e-9)
    }

    @Test fun anOrderDependentTrailOrExitPriceRemainsUnknown() {
        for (pair in listOf(1.3 to 1.1, .6 to .7)) {
            val path = listOf(entry to 1.0, entry + 10_000L to pair.first, entry + 10_000L to pair.second)
            assertEquals("AMBIGUOUS_TIME", EdgeTruth9248.replay9308(path, at)!!.status)
            val moon = LaneGrade9077.DESIGNS_9077.getValue("MOONSHOT")
            assertEquals("AMBIGUOUS_TIME", LaneGrade9077.gradeWithReason9308(moon, path, entry, deadline, 3.0, 120_000L).reason)
        }
    }

    @Test fun anUnavoidableUniqueStopSurvivesOtherHarmlessPricesAtTheSameTime() {
        val path = listOf(entry to 1.0, entry + 10_000L to 1.1, entry + 10_000L to .8)
        assertEquals(-23.0, EdgeTruth9248.managedNet9248(path, at)!!, 1e-9)
        val lane = LaneGrade9077.grade9077(unit, path, entry, deadline, 3.0, 120_000L)!!
        assertEquals(-23.0, lane.net, 1e-9); assertEquals("SL", lane.kind)
    }

    @Test fun laterConflictingTiesCannotEraseAnAlreadyCompletedObservedExit() {
        val path = listOf(entry to 1.0, entry + 10_000L to .8, entry + 20_000L to 1.1,
            entry + 20_000L to 1.3, entry + 30_000L to Double.NaN)
        assertEquals(-23.0, EdgeTruth9248.managedNet9248(path, at)!!, 1e-9)
        assertEquals(-23.0, LaneGrade9077.grade9077(unit, path, entry, deadline, 3.0, 120_000L)!!.net, 1e-9)
    }

    @Test fun tiedHorizonPricesStayUnknownUntilAUniquePreDeadlineQuoteExists() {
        val exact = listOf(entry to 1.0, deadline to 1.1, deadline to 1.2)
        assertEquals("AMBIGUOUS_TIME", EdgeTruth9248.replay9308(exact, at)!!.status)
        val before = listOf(entry to 1.0, deadline - 10_000L to 1.05, deadline - 10_000L to 1.1)
        assertEquals("AMBIGUOUS_TIME", EdgeTruth9248.replay9308(before + (deadline + 1_000L to 1.15), at)!!.status)
        assertEquals(7.0, EdgeTruth9248.managedNet9248(before + listOf(deadline - 1_000L to 1.1, deadline + 1_000L to 1.15), at)!!, 1e-9)
        val laneExact = listOf(entry to 1.0, entry + 60_000L to 1.1, entry + 60_000L to 1.2)
        assertEquals("AMBIGUOUS_TIME", LaneGrade9077.gradeWithReason9308(unit, laneExact, entry, deadline, 3.0, 120_000L).reason)
    }

    @Test fun aFixedTargetCanBeCertainEvenWhenTheOrderOfItsQuotesIsNot() {
        val d = LaneGrade9077.DESIGNS_9077.getValue("SHITCOIN")
        val safe = listOf(entry to 1.0, entry + 10_000L to 1.3, entry + 10_000L to 1.4)
        assertEquals("TP", LaneGrade9077.grade9077(d, safe, entry, deadline, 3.0, 120_000L)!!.kind)
        assertEquals(22.0, LaneGrade9077.grade9077(d, safe, entry, deadline, 3.0, 120_000L)!!.net, 1e-9)
        val opposed = listOf(entry to 1.0, entry + 10_000L to 1.3, entry + 10_000L to .8)
        assertEquals("AMBIGUOUS_TIME", LaneGrade9077.gradeWithReason9308(d, opposed, entry, deadline, 3.0, 120_000L).reason)
    }

    @Test fun theFirstDeadCheckCannotInventAnOrderingWithinATiedGroup() {
        val d = LaneGrade9077.Design9077(null, 30.0, 10.0, deadMin = 1.0, deadPct = -6.0, source = "controlled dead check")
        val path = listOf(entry to 1.0, entry + 60_000L to .93, entry + 60_000L to .95)
        assertEquals("AMBIGUOUS_TIME", LaneGrade9077.gradeWithReason9308(d, path, entry, deadline, 3.0, 120_000L).reason)
    }

    @Test fun delayedEntryDoesNotInvalidateAnEarlyCompletedExitOnAnHourLane() {
        for ((lane, price, expected) in listOf(Triple("MOONSHOT", .7, -33.0), Triple("QUALITY", 1.3, 22.0))) {
            val row = "{\"t\":$at,\"horizonMs\":3600000,\"mint\":\"Synthetic9308\",\"lane\":\"$lane\",\"cost\":3,\"net\":0}"
            val stamped = JSONObject(LaneGrade9077.stamp9077(row) { listOf(at + 1_000L to 1.0, at + 2_000L to price) })
            val exit = stamped.getJSONObject("laneExit9077")
            assertEquals(at + 1_000L + 3_600_000L, exit.getLong("deadlineMs9308"))
            assertEquals(expected, CoinGrades9286.modeledNet9290(stamped)!!, 1e-9)
            assertEquals(expected, CoinGrades9286.outcome(stamped, at + 3_600_000L)!!.net!!, 1e-9)
        }
    }

    @Test fun anInvalidMemberOfTheEntryTimeGroupIsUnknownInEitherOrdering() {
        for (first in listOf(true, false)) {
            val group = if (first) listOf(entry to Double.NaN, entry to 1.0) else listOf(entry to 1.0, entry to Double.NaN)
            val path = group + (entry + 10_000L to .7)
            assertNull(EdgeTruth9248.managedNet9248(path, at))
            assertEquals("INVALID_PRICE", LaneGrade9077.gradeWithReason9308(unit, path, entry, deadline, 3.0, 120_000L).reason)
        }
    }

}
