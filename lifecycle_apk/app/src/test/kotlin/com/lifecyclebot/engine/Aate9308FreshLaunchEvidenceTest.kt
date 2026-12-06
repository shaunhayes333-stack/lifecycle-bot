package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FreshLaunchPath9308
import com.lifecyclebot.engine.truth.FreshLaunchSelector7737 as Fresh
import com.lifecyclebot.engine.truth.LabelMark8386
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9308FreshLaunchEvidenceTest {
    private val at = 1_800_000_000_000L
    private val hour = 60L * 60_000L
    private val mint = "11111111111111111111111111111112"

    private fun mark(time: Long, price: Double = 1.0, read: Long = time, id: String = mint) =
        LabelMark8386(id, "pump.curve", price, time, read, "CURVE_FRAME", decimals = 6, independentBasis = true)

    private fun cell(n: Int, tp: Int, stop: Int, neitherGross: Double = 0.0, missing: Int = 0) = Fresh.Cell().apply {
        this.n = n; tpFirst = tp; stopFirst = stop; neither = n - tp - stop
        n15 = n; tp15 = tp; stop15 = stop; neither15 = neither
        sumGross15 = tp * 50.0 - stop * 15.0 + neitherGross
        started9308 = n + missing; lost = missing; lost15 = missing
    }

    @Test fun omittedNeitherReturnsCanInvertTheNetVerdict() {
        // Six +50 targets, twelve -15 stops, and two observed -10% terminals.
        val c = cell(20, 6, 12, neitherGross = -20.0)
        val oldOmittedNeither = (6 * 50.0 - 12 * 15.0) / 20
        assertEquals(6.0, oldOmittedNeither, 0.0)
        assertEquals(5.0, c.ev15Pct, 0.0)
        assertTrue(oldOmittedNeither - 5.5 > 0.0)
        assertEquals(Fresh.LaunchVerdict.NEGATIVE, Fresh.ladderVerdict7742(c, 5.5))
    }

    @Test fun positiveNeitherReturnsAreNotReplacedWithZeroEither() {
        val c = cell(20, 6, 12, neitherGross = 80.0)
        assertEquals(10.0, c.ev15Pct, 0.0)
        assertEquals(Fresh.LaunchVerdict.PROVEN, Fresh.ladderVerdict7742(c, 9.0))
    }

    @Test fun incompleteCohortsRemainUnknownAndAreNotBookedAsLosses() {
        val c = cell(20, 20, 0, missing = 80)
        assertEquals(50.0, c.ev15Pct, 0.0)
        assertEquals(-70.0, c.ev15LowerPct9308, 0.0)
        assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(c, 4.0))
        assertEquals(20, c.n15)
        assertEquals(0, c.stop15)
        assertEquals(1_000.0, c.sumGross15, 0.0)
        assertTrue(c.sizingEv15Pct9308(4.0).isNaN())
    }

    @Test fun unknownOutcomesCannotEstablishNegativeProofOrNegativeSizing() {
        val c = cell(20, 0, 20, missing = 1)
        assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(c, 4.0))
        assertTrue(c.ev15UpperPct9308.isInfinite())
        assertTrue(c.sizingEv15Pct9308(4.0).isNaN())
        val narrow = cell(100, 11, 0, missing = 1) // completed mean 5.5%, bound 4.455%
        assertTrue(narrow.sizingEv15Pct9308(5.0).isNaN())
    }

    @Test fun enoughCompleteEvidenceCanOvercomeTheExplicitWorstCaseBound() {
        val c = cell(100, 100, 0, missing = 1)
        assertEquals(Fresh.LaunchVerdict.PROVEN, Fresh.ladderVerdict7742(c, 4.0))
        assertEquals(4_900.0 / 101, c.sizingEv15Pct9308(4.0), 1e-9)
        assertEquals(0, c.stop15)
    }

    @Test fun tinyObservedSubsetsCannotOverturnOrRefuseForTheirMissingCohort() {
        assertFalse(Fresh.cellOverturns(cell(30, 30, 0, missing = 270)))
        assertFalse(Fresh.cellRefuses(cell(30, 0, 30, missing = 270)))
        assertTrue(Fresh.cellOverturns(cell(30, 30, 0)))
        assertTrue(Fresh.cellRefuses(cell(30, 0, 30)))
    }

    @Test fun invalidCostsNeverTurnUnknownIntoNegativeOrProven() {
        for (cost in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(cell(20, 20, 0), cost))
        }
    }

    @Test fun malformedCountsAndNonfinitePersistenceAreRejectedAtomically() {
        val c = cell(20, 6, 12, -20.0)
        val before = c.encode()
        val impossibleGross = cell(20, 20, 0).encode().replace(",1000.0,", ",9999.0,")
        for (raw in listOf("NaN,0,0,0,0.0,0", "-1,0,0,0,0.0,0", "1,2,0,0,0.0,0", "1,0,0,1,NaN,0",
            "1,0,0,1,Infinity,0", "1,0,0,1,0.0,0,2,3,0", "2147483647,2147483647,1,0,0.0,0",
            before.replace(",100.0,20,0", ",NaN,20,0"), before.replace(",20,0", ",19,0"), impossibleGross)) {
            assertFalse(raw, c.decode(raw))
            assertEquals(before, c.encode())
        }
    }

    @Test fun legacyRowsRemainReadableButCannotBecomeCorrectedAuthority() {
        val c = Fresh.Cell()
        assertTrue(c.decode("25,11,14,0,0.0,0,25,11,14"))
        assertFalse(c.current9308)
        val copy = Fresh.Cell().also { assertTrue(it.decode(c.encode())) }
        assertFalse("serializing a legacy aggregate cannot promote it", copy.current9308)
        assertEquals(25, c.n15)
        assertTrue(c.ev15Pct.isNaN())
        assertFalse(Fresh.cellOverturns(c))
        assertFalse(Fresh.cellRefuses(c))
        assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(c, 4.0))
        assertTrue(c.decode("25,11,14,0,0.0,0"))
        assertEquals(0, c.n15)
    }

    @Test fun roundTripKeepsMissingCoverageAndRestartCannotLosePendingTrials() {
        val c = cell(20, 6, 12, -20.0, missing = 3).apply { started9308 += 2 }
        val restored = Fresh.Cell()
        assertTrue(restored.decode(c.encode()))
        restored.recoverUnfinished9308()
        assertEquals(25, restored.started9308)
        assertEquals(5, restored.lost)
        assertEquals(5, restored.lost15)
        assertEquals(20, restored.n15)
        assertEquals(100.0, restored.sumGross15, 0.0)
        val twice = Fresh.Cell().also { assertTrue(it.decode(restored.encode())); it.recoverUnfinished9308() }
        assertEquals(restored.encode(), twice.encode())
    }

    @Test fun everySetupFitsWithoutSelectiveCohortEviction() {
        val phases = com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.values()
        val keys = phases.flatMap { p -> listOf("FLOW_NONE", "FLOW_SELL", "FLOW_STRONG", "FLOW_OK", "FLOW_WEAK").flatMap { f ->
            listOf("CONC_NA", "CONC_EARLY", "CONC_ONE", "CONC_HIGH", "CONC_BROAD").flatMap { c ->
                listOf("MX_NA", "MX_LT1_5", "MX_1_5_3", "MX_GE3").map { m -> "${p.name}|$f|$c|$m" }
            }
        } }
        assertEquals(Fresh.cellCapacity9308, keys.size)
        assertTrue(keys.all(Fresh::validCellKey9308))
        assertFalse(Fresh.validCellKey9308("FAKE|FLOW_OK|CONC_BROAD|MX_NA"))
        assertFalse(Fresh.validCellKey9308("${phases.first().name}|FLOW_OK|CONC_BROAD|MX_NA|EXTRA"))
    }

    @Test fun unknownConcentrationIsNotBroadAndTheOneBuyerPolicyRemains() {
        for (pct in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 101.0)) {
            assertEquals("CONC_NA", Fresh.concentrationBucket(pct, 5))
        }
        assertEquals("CONC_EARLY", Fresh.concentrationBucket(100.0, 1))
        assertEquals("CONC_ONE", Fresh.concentrationBucket(70.0, 2))
        assertEquals("CONC_BROAD", Fresh.concentrationBucket(20.0, 5))
        assertNull(Fresh.structuralRefusal(0, Double.NaN, "FLOW_OK", "CONC_NA", 1.0))
        assertNull(Fresh.structuralRefusal(0, Double.NEGATIVE_INFINITY, "FLOW_OK", "CONC_NA", 1.0))
    }

    @Test fun largeWinnersAndSeparateQuickTakeStepsArePreserved() {
        assertEquals(.60, Fresh.quickTakeFraction(50.0, 0), 0.0)
        assertEquals(.75, Fresh.quickTakeFraction(600.0, 0), 0.0)
        assertEquals(.75, Fresh.quickTakeFraction(1100.0, 0), 0.0)
        assertEquals(.50, Fresh.quickTakeFraction(1100.0, 1), 0.0)
        assertEquals(0.0, Fresh.quickTakeFraction(1100.0, 2), 0.0)
    }

    @Test fun cachedFutureOrWrongMintReadsCannotSupplyNewFirstTouches() {
        val p = FreshLaunchPath9308(mint, 1.0, at)
        assertNull(p.advance(mark(at, 2.0, at + 20_000), at + 20_000).ladder15)
        assertNull(p.advance(mark(at + 21_000, 2.0), at + 20_000).ladder15)
        assertNull(p.advance(mark(at + 20_000, 2.0, id = mint.lowercase() + "x"), at + 20_000).ladder15)
        val valid = p.advance(mark(at + 20_000, 1.6), at + 20_000)
        assertEquals("TP", valid.ladder15?.kind)
        assertEquals("TP", valid.ladder30?.kind)
    }

    @Test fun aSourceGapIsUnknownRatherThanAnEventualTargetFirst() {
        val p = FreshLaunchPath9308(mint, 1.0, at)
        val result = p.advance(mark(at + 120_001, 2.0), at + 120_001)
        assertEquals("LOST", result.ladder15?.kind)
        assertEquals("LOST", result.ladder30?.kind)
        assertNull(p.advance(mark(at + 120_002, 2.0), at + 120_002).ladder30)
    }

    @Test fun aRepeatedCachedPriceDoesNotRefreshPathCoverage() {
        val p = FreshLaunchPath9308(mint, 1.0, at)
        val first = at + 60_000
        assertNull(p.advance(mark(first), first).ladder30)
        assertNull(p.advance(mark(first, read = at + 120_000), at + 120_000).ladder30)
        assertEquals("LOST", p.advance(mark(at + 180_001, 2.0), at + 180_001).ladder30?.kind)
    }

    private fun advanceToLastMinute(p: FreshLaunchPath9308) {
        for (i in 1..59) assertNull(p.advance(mark(at + i * 60_000), at + i * 60_000).ladder30)
    }

    @Test fun aPostHourWitnessNeverChangesTheHourPriceOrFirstTouch() {
        for (futurePrice in listOf(7.0, 101.0, .001)) {
            val p = FreshLaunchPath9308(mint, 1.0, at)
            advanceToLastMinute(p)
            assertNull(p.advance(mark(at + hour - 30_000, 1.05), at + hour - 30_000).ladder30)
            val r = p.advance(mark(at + hour + 1, futurePrice), at + hour + 1)
            assertEquals("NEITHER", r.ladder15?.kind)
            assertEquals("NEITHER", r.ladder30?.kind)
            assertEquals("future price $futurePrice cannot change the hour's observed return", 5.0, r.ladder15!!.grossPct, 1e-9)
            assertEquals(at + hour - 30_000, r.ladder15!!.priceObservedAtMs)
            assertEquals(at + hour + 1, r.ladder15!!.boundaryWitnessAtMs)
        }
        for (withinHourAnomaly in listOf(101.0, .001)) {
            val p = FreshLaunchPath9308(mint, 1.0, at)
            assertEquals("the existing within-hour unit guard is preserved", "LOST",
                p.advance(mark(at + 30_000, withinHourAnomaly), at + 30_000).ladder30?.kind)
        }
    }

    @Test fun aDelayedWorkerKeepsAPreHorizonSourcesFirstTouchClock() {
        val p = FreshLaunchPath9308(mint, 1.0, at)
        advanceToLastMinute(p)
        val r = p.advance(mark(at + hour - 1, 1.8, read = at + hour + 10_000), at + hour + 10_000)
        assertEquals("TP", r.ladder15?.kind)
        assertEquals(50.0, r.ladder15!!.grossPct, 0.0)
    }

    @Test fun theExactHorizonBoundaryStillBelongsToTheObservedHour() {
        val target = FreshLaunchPath9308(mint, 1.0, at)
        advanceToLastMinute(target)
        val r = target.advance(mark(at + hour, 1.6), at + hour)
        assertEquals("TP", r.ladder15?.kind)
        assertEquals("TP", r.ladder30?.kind)
        val stop = FreshLaunchPath9308(mint, 1.0, at)
        advanceToLastMinute(stop)
        val q = stop.advance(mark(at + hour, .8), at + hour)
        assertEquals("STOP", q.ladder15?.kind)
        assertEquals("NEITHER", q.ladder30?.kind)
    }

    @Test fun aMissingLongLadderCannotEraseAnAlreadyObservedShortStop() {
        val p = FreshLaunchPath9308(mint, 1.0, at)
        val stop = p.advance(mark(at + 30_000, .80), at + 30_000)
        assertEquals("STOP", stop.ladder15?.kind)
        assertNull(stop.ladder30)
        val lost = p.advance(null, at + hour + 10 * 60_000)
        assertNull(lost.ladder15)
        assertEquals("LOST", lost.ladder30?.kind)
    }

    @Suppress("UNCHECKED_CAST")
    private fun map(name: String): ConcurrentHashMap<String, Any> = Fresh::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(null) as ConcurrentHashMap<String, Any>

    private fun inject(): Fresh.Cell {
        val c = Fresh.Cell().apply { started9308 = 1 }
        val ctor = Class.forName("com.lifecyclebot.engine.truth.FreshLaunchSelector7737\$Obs").declaredConstructors.single()
            .apply { isAccessible = true }
        val obs = ctor.newInstance(mint, "TEST9308", false, 1.0, 3.0, at, c)
        map("cells")["TEST9308"] = c
        map("pending")[mint] = obs
        return c
    }

    @After fun cleanup() {
        map("pending").remove(mint)
        map("cells").remove("TEST9308")
    }

    @Test fun theActualTickBooksTerminalGrossAndSubtractsCostOnlyInNetAccounting() {
        val c = inject()
        for (i in 1..60) {
            val now = at + i * 60_000
            Fresh.tickMarks9308({ mark(now, 1.10) }, now)
        }
        assertEquals(1, c.n15)
        assertEquals(1, c.neither15)
        assertEquals(10.0, c.ev15Pct, 1e-9)
        assertEquals(7.0, c.sumNeitherNet, 1e-9)
        assertEquals(0, c.unknown15)
        assertTrue(map("pending").isEmpty())
    }

    @Test fun simultaneousTickCallsBookOneOutcomeAndOnlyOneDenominatorEntry() {
        val c = inject()
        val ready = CountDownLatch(2)
        val go = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val tasks = List(2) { pool.submit {
                Fresh.tickMarks9308({ ready.countDown(); check(go.await(3, TimeUnit.SECONDS)); mark(at + 10_000, 1.6) }, at + 10_000)
            } }
            assertTrue(ready.await(3, TimeUnit.SECONDS)); go.countDown()
            tasks.forEach { it.get(3, TimeUnit.SECONDS) }
            assertEquals(1, c.n15); assertEquals(1, c.tp15)
            assertEquals(1, c.n); assertEquals(1, c.tpFirst)
            assertEquals(50.0, c.sumGross15, 0.0)
        } finally { go.countDown(); pool.shutdownNow() }
    }
}
