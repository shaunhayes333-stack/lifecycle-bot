package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import java.io.File
import com.lifecyclebot.engine.truth.FastLaneClaims9321
import com.lifecyclebot.engine.truth.FastLaneRetry9054
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** 9640: one clock fallback stays bounded and visible; causal input wakes remain separate. */
class Aate9533HeardRetryBudgetTest {
    private val clock = HeardClock9075
    private val t0 = 1_790_000_000_000L
    private val mint = "A".repeat(40)

    @Before fun before() = clock.resetForTest9075()
    @After fun after() = clock.resetForTest9075()

    @Test fun firstAttemptIsImmediateButUnchangedEpisodeGetsOnlyOnePreDeadlineFallback() {
        val calls = mutableListOf<Long>()
        clock.nudge9079 = { calls += it.mint.length.toLong(); it.finish9321(true) }
        clock.heard9075(mint, t0, "CREATE")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        clock.sweep9075(t0 + 5_999, true)
        assertEquals("a returned pass is not fresh evidence", 1, calls.size)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(2, calls.size)
        clock.sweep9075(t0 + 30_000, true)
        assertEquals("the fallback cannot become a polling loop", 2, calls.size)
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
    }

    @Test fun unattemptedMintsKeepBothFirstAttemptSlotsAheadOfRetries() {
        val mints = listOf("A", "B", "C", "D").map { it.repeat(40) }
        mints.forEach { value -> clock.heard9075(value, t0, "PRINT") }
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.finish9321(false) }
        clock.sweep9075(t0 + 1_000, true)
        val firstSweep = calls.toSet()
        assertEquals(2, firstSweep.size)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(4, calls.size)
        assertEquals(mints.toSet(), calls.toSet())
        clock.sweep9075(t0 + 5_999, true)
        assertEquals("a retry cannot consume a not-yet-due slot", 4, calls.size)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(6, calls.size)
        assertEquals(firstSweep, calls.takeLast(2).toSet())
        clock.sweep9075(t0 + 7_000, true)
        assertEquals(8, calls.size)
        assertEquals("equal heard timestamps have no lexical ordering contract",
            mints.toSet() - firstSweep, calls.takeLast(2).toSet())
        clock.sweep9075(t0 + 30_000, true)
        assertEquals(8, calls.size)
    }

    @Test fun pacingNeverRestartsOrRemovesTheFailedEpisode() {
        var calls = 0
        clock.nudge9079 = { calls++; it.finish9321(true) }
        clock.heard9075(mint, t0, "CREATE")
        for (second in 1..30) clock.sweep9075(t0 + second * 1_000L, true)
        assertEquals("one first pass and one fallback, not ten polling passes", 2, calls)
        val line = clock.line9075(t0 + 30_001)
        assertTrue(line.contains("heardRetry9533{handoffs=2 first=1 retry=1 fullPass=2 noFullPass=0 inFlight=0"))
        assertTrue(line.contains("fallbackCap9640=1 fallbackFromHeardMs=6000 minAfterFirstMs=3000"))
        assertTrue(line.contains("waitingPast5s=1"))
        assertTrue(line.contains("passed=0 failed=1 lateDecided=0 never=0 waitingPast10s=1"))
        assertNull(clock.timing9087(mint))
    }

    @Test fun noSlotHandoffDoesNotSpendTheFirstAttemptOrItsSingleFallback() {
        val calls = mutableListOf<Long>()
        var slotAvailable = false
        clock.nudge9079 = { claim ->
            calls += claim.mint.length.toLong()
            if (slotAvailable) claim.finish9321(true) else claim.releaseNoSlot9644()
        }
        clock.heard9075(mint, t0, "CREATE")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals("zero pipeline work cannot consume the first attempt", 2, calls.size)

        slotAvailable = true
        clock.sweep9075(t0 + 3_000, true)
        clock.sweep9075(t0 + 5_999, true)
        assertEquals(3, calls.size)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals("the real first attempt still owns exactly one fallback", 4, calls.size)
        clock.sweep9075(t0 + 30_000, true)
        assertEquals(4, calls.size)
        val line = clock.line9075(t0 + 30_001)
        assertTrue(line.contains("noSlotReleased9644=2"))
        assertTrue(line.contains("waitingPast10s=1"))
        assertNull(clock.timing9087(mint))
    }

    @Test fun noSlotNeverStarvesUntouchedPeersOrRenewOwnersClock() {
        val four = ('A'..'D').map { it.toString().repeat(40) }
        four.forEachIndexed { n, m -> clock.heard9075(m, t0 + n, "CREATE") }
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.releaseNoSlot9644() }
        clock.sweep9075(t0 + 1_100, true)
        clock.sweep9075(t0 + 2_100, true)
        assertEquals(four, calls)
        clock.sweep9075(t0 + 3_100, true)
        assertEquals(four.take(2), calls.takeLast(2))
        assertEquals(6_900L, clock.strictBudgetRemaining9642(mint, t0 + 3_100))
        assertNull(clock.strictBudgetRemaining9642(mint, t0 - 1))
        clock.sweep9075(t0 + 30_004, true)
        assertEquals(6, calls.size)
    }

    @Test fun replacedListenerKeepsUnsentFirstClaimAndDoesNotStealAnotherHandoffsCount() {
        val b = "B".repeat(40)
        clock.heard9075(mint, t0, "CREATE")
        clock.heard9075(b, t0 + 1, "CREATE")
        var resumed: HeardClock9075.Nudge9321? = null
        clock.nudge9079 = { original ->
            assertEquals(mint, original.mint)
            clock.nudge9079 = { resumed = it }
            original.finish9321(true)
        }
        clock.sweep9075(t0 + 1_010, true)
        clock.sweep9075(t0 + 2_010, true)
        val claim = requireNotNull(resumed)
        assertEquals(b, claim.mint)
        assertTrue(clock.line9075(t0 + 2_010).contains("noFullPass=0 inFlight=1"))
        clock.decided9075(b, t0 + 2_011, 0L)
        claim.releaseNoSlot9644()
        claim.finish9321(true)
        assertTrue(clock.line9075(t0 + 2_011).contains("noFullPass=0 inFlight=0"))
        assertArrayEquals(longArrayOf(t0 + 1, t0 + 2_011), clock.timing9087(b))
    }

    @Test fun cancelledBeforeStartAndFailedFallbackBothRestoreTheirOwnCapacity() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val calls = mutableListOf<String>()
        clock.heard9075(mint, t0, "CREATE")
        clock.nudge9079 = { claim ->
            calls += claim.mint
            when (calls.size) {
                1 -> owner.launch(scope, dispatcher, "owner", false, claim::finish9321,
                    onNotStarted9645 = { claim.releaseNoSlot9644() }) { error("cancel before entry") }
                3 -> claim.releaseNoSlot9644()
                else -> claim.finish9321(true)
            }
        }
        clock.sweep9075(t0 + 1_000, true)
        scope.cancel()
        testScheduler.runCurrent()
        for (t in listOf(2_000L, 5_999L, 6_000L, 7_000L, 8_000L, 30_000L)) clock.sweep9075(t0 + t, true)
        assertEquals(4, calls.size)
        assertTrue(clock.line9075(t0 + 30_000).contains("fullPass=2 noFullPass=0 inFlight=0 noSlotReleased9644=2"))
        assertNull(clock.timing9087(mint))
    }

    @Test fun aFreeSlotDuringExistingBudgetSavesHydrationAndCrossingButNeverAnExpiredWake() = runTest {
        for (origin in listOf("ENTRY_HYDRATION_LANDED_9641", "ZONE_CROSS_10K_9628")) {
            for (live in listOf(true, false)) {
                val slots = Semaphore(0)
                val reserved = Semaphore(3)
                var ns = 0L
                val retry = FastLaneRetry9054(Semaphore(2), reserved, { ns }, { ms ->
                    ns += ms * 1_000_000
                    slots.release()
                })
                val got = retry.acquire(origin, slots, 3_000_000_000L) { live || ns < 75_000_000L }
                assertEquals(live, got)
                if (got) retry.release(origin, slots)
                assertEquals(1, slots.availablePermits())
                assertEquals(3, reserved.availablePermits())
            }
        }
    }

    @Test fun productionHeardHandoffReturnsBeforeTheGenericSecondPass() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val method = source.substringAfter("private fun fastLaneEvaluate7277(")
            .substringBefore("private fun sealedEntryScore7688(")
        val onePass = "heardNudge9321 != null ||"
        assertTrue(method.contains(onePass))
        assertTrue(method.indexOf(onePass) < method.indexOf("delay(1_500L)"))
        assertFalse(method.contains("decided9075("))
        assertTrue(method.contains("heardNudge9321?.claim?.releaseNoSlot9644()"))
    }

    @Test fun releasedSlotsRemainVisibleWithoutSpendingEitherAttemptOrRestartingTime() {
        var count = 0
        clock.nudge9079 = { c ->
            if (++count == 1 || count == 3) { c.releaseNoSlot9644(); c.releaseNoSlot9644() }
            else { c.why9727 = "NO_PRICE"; c.finish9321(false) }
        }
        clock.heard9075(mint, t0, "PRINT")
        fun row() = clock.perCoin9773(t0 + 9_000).single { mint in it }
        clock.sweep9075(t0 + 1_000, true)
        assertTrue(row(), row().contains("handoffs=1 endedWithoutPass=0 lastEnd=- releasedNoSlot=1"))
        for (ms in listOf(2_000, 6_000, 7_000, 8_000)) clock.sweep9075(t0 + ms, true)
        assertEquals(4, count)
        assertEquals(1_000L, clock.strictBudgetRemaining9642(mint, t0 + 9_000))
        clock.decided9075(mint, t0 + 9_000, 0L)
        assertTrue(row(), row().contains("handoffs=4 endedWithoutPass=2 lastEnd=NO_PRICE releasedNoSlot=2"))
    }

    @Test fun failedReasonReaderCannotStrandAClaim() {
        var calls = 0
        clock.nudge9079 = { c ->
            calls++
            c.whyOf9727 = { error("failed observer") }
            c.finish9321(false)
        }
        clock.heard9075(mint, t0, "PRINT")
        for (ms in listOf(1_000, 6_000, 7_000)) clock.sweep9075(t0 + ms, true)
        assertEquals(2, calls)
        assertTrue(clock.perCoin9773(t0 + 8_000).any { "endedWithoutPass=2 lastEnd=REASON_UNAVAILABLE" in it })
    }

    @Test fun longWaitSampleKeepsFullDenominatorAndStableTiesWithoutTruncatingTheClock() {
        val ids = (1..640).map { it.toString().padStart(40,'q') }
        ids.forEachIndexed { i, id -> clock.heard9075(id, t0 + i % 37, "PRINT") }
        val now = t0 + 10_000
        val all = clock.perCoin9773(now, ids.size).filter { " waiting=" in it }
        assertEquals(ids.size, all.size)
        assertEquals(ids.filterIndexed { i, _ -> i % 37 == 0 }.toSet(), all.take(18).map { it.trim().substringBefore(" ") }.toSet())
        for (n in listOf(0, 1, 12, 17, 41, 640, Int.MAX_VALUE)) {
            val report = clock.perCoin9773(now, n)
            assertTrue(report.any { "640 open past 5 s" in it })
            assertEquals(all.take(n), report.filter { " waiting=" in it })
        }
    }

    @Test fun firstTradeWaitAndEligibleSweepsAreDifferentFromDispatch() {
        val old = clock.untradedLaunch9726
        try {
            clock.untradedLaunch9726 = { _, now -> now < t0 + 3_000 }
            clock.nudge9079 = { it.finish9321(true) }
            clock.heard9075(mint, t0, "CREATE")
            for (i in 1..4) clock.sweep9075(t0 + i * 1000, true)
            val row = clock.perCoin9773(t0 + 5_001).single { mint in it }
            assertTrue(row, "handoffs=1 " in row && "sawUntradedSweep=true sawEligibleSweep=true" in row)
        } finally { clock.untradedLaunch9726 = old }
    }

    @Test fun reportedSpansKeepHalfSecondAndDecimalTiesAcrossTheFullWindow() {
        for (ms in listOf(5001L, 5049L, 5050L, 5051L, 5499L, 5500L, 9950L, 9999L, 10000L, 599950L, 600000L, 600051L)) {
            val row = HeardClock9075.Slow9773(mint, "PRINT", t0, ms, 0, "-", 0)
            val old = "%.1fs".format(java.util.Locale.US, ms / 1000.0)
            assertTrue("span $ms", "waiting=$old " in clock.slowLines9773(listOf(row), 1, t0 + ms, true).single())
        }
    }

    @Test fun poolBirthIsNotAnArrivalOrAnExecutionClock() {
        for ((i, age) in listOf(1L, 9_999L, 10_000L, 3_087_300L, 3_600_000L, 3_600_001L, -1L, t0).withIndex()) {
            val pair = "ethereum|0x" + i.toString().repeat(40)
            clock.decidedWithAssetAge9075(pair, t0, t0 - age)
            clock.decided9075(pair, t0 + 1, t0)
            assertNull(clock.timing9087(pair))
            assertNull(clock.timingForBuy9496(pair, t0 + 1, t0 + 2))
            clock.filled9080(pair, t0 + 3)
            clock.filled9080(pair, t0 + 4)
            assertTrue(clock.perCoin9773(t0 + 5).any { "$pair src=ASSET_AGE_ONLY decidedAtMs=$t0 firstHeard=unknown" in it })
        }
        assertEquals(0L, clock.heardTotal9075())
        assertEquals(8L, clock.decidedTotal9075())
        val line = clock.line9075(t0 + 5)
        assertTrue(line, "heardUnder10s9508{n=8 within10s=0% passed=0 failed=0" in line && "unknownClock=8" in line)
        assertTrue(clock.fillLine9080().contains("untimed=8"))
        assertTrue(clock.perCoin9773(t0 + 5, 0).none { "firstHeard=unknown" in it })
    }

    @Test fun originalSightAndRealWatchlistKeepTheirOwnDeadlines() {
        for (source in listOf("CREATE", "PRINT")) {
            val id = source.first().toString().repeat(40)
            clock.heard9075(id, t0, source)
            clock.decidedWithAssetAge9075(id, t0 + 10_000L, t0 - 20_000L)
            assertArrayEquals(longArrayOf(t0, t0 + 10_000L), clock.timing9087(id))
        }
        clock.decided9075(mint, t0 + 9_999L, t0)
        assertArrayEquals(longArrayOf(t0, t0 + 9_999L), clock.timing9087(mint))
        val line = clock.line9075(t0 + 10_001L)
        assertTrue(line, "passed=1 failed=2" in line)
    }

    @Test fun sourceAndRunnerReportUseTheSameProvenance() {
        for (source in listOf("MULTICHAIN", "XC_ALT_SMALL", "XASSET_FX_FEED")) {
            assertTrue(clock.assetAgeOnly9783(source))
            assertEquals(0L, clock.firstSeen9783(source, t0, 0L))
            assertEquals(t0 + 1, clock.firstSeen9783(source, t0, t0 + 1))
        }
        for (source in listOf("", "PUMP", "XC", "MULTICHAIN_COPY", "PRINT", "CREATE")) {
            assertFalse(clock.assetAgeOnly9783(source))
            assertEquals(t0, clock.firstSeen9783(source, t0, 0L))
        }
        val truth = File("src/main/kotlin/com/lifecyclebot/engine/truth")
        val label = File(truth, "ForwardReturnLabeler7731.kt").readText()
        assertTrue("if (HeardClock9075.assetAgeOnly9783(ts.source, ts.lastPriceSource))" in label)
        assertTrue("HeardClock9075.decidedWithAssetAge9075(ts.mint, nowMs, ts.addedToWatchlistAt)" in label)
        assertTrue("else HeardClock9075.decided9075(ts.mint, nowMs, ts.addedToWatchlistAt)" in label)
        assertTrue("firstSeenMs = HeardClock9075.firstSeen9783(" in File(truth, "AdmissionRunnerTrace8144.kt").readText())
    }

    @Test fun deskPriceLineageSeparatesFeedNameFromActualArrival() {
        val tag = NativeDecisionEnrollment8372.CRYPTO_DESK_PRICE_SOURCE
        val feed = "DEX_PROFILE"
        assertTrue(clock.assetAgeOnly9783(feed, tag))
        assertFalse(clock.assetAgeOnly9783(feed, tag + "_COPY"))
        assertEquals(0L, clock.firstSeen9783(feed, t0, 0L, tag))
        assertEquals(t0, clock.firstSeen9783(feed, t0, 0L, "DEXSCREENER_POLL"))
        assertEquals(t0 + 11, clock.firstSeen9783(feed, t0, t0 + 11, tag))
        val root = File("src/main/kotlin/com/lifecyclebot")
        val producer = File(root, "perps/CryptoLaneDesk7391.kt").readText()
        assertTrue("ts.source = source" in producer)
        assertTrue("ts.lastPriceSource = com.lifecyclebot.engine.NativeDecisionEnrollment8372.CRYPTO_DESK_PRICE_SOURCE" in producer)
        assertTrue("ts.addedToWatchlistAt = System.currentTimeMillis() - (ageHours" in producer)
        assertTrue("first9479?.get(0) ?: 0L, ts?.lastPriceSource.orEmpty())" in
            File(root, "engine/truth/AdmissionRunnerTrace8144.kt").readText())
    }

    @Test fun ageOnlyReportingPreservesTheParentSweepBoundary() {
        for (age in listOf(1L, 3_600_000L, 3_600_001L, -1L, t0)) {
            clock.resetForTest9075()
            val calls = mutableListOf<String>()
            clock.nudge9079 = { calls.add(it.mint); it.finish9321(true) }
            clock.heard9075(mint, t0 - 2_000L, "PRINT")
            clock.decidedWithAssetAge9075("other", t0, t0 - age)
            assertEquals("age=$age", if (age in 0L..3_600_000L) listOf(mint) else emptyList<String>(), calls)
        }
    }
}
