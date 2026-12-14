package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Actual production clocks and allocation boundaries; no claim about phone latency or trading outcomes. */
class Aate9508PassAttributionTest {
    private val mintA = "11111111111111111111111111111111"
    private val mintB = "11111111111111111111111111111112"

    @Before fun resetClock() { CycleClock9238.resetForTest9508() }
    @After fun releaseClock() { CycleClock9238.resetForTest9508() }

    private fun pass(mint: String = mintA, ageMs: Long = 1_000L,
                     generation: Long = 7L, paper: Boolean = false): CycleClock9238.Pass9238 =
        inClosedAllocWindow9467 {
            CycleClock9238.Pass9238(System.nanoTime() - ageMs * 1_000_000L,
                CycleClock9238.Identity9508(mint = mint, origin = "TEST_ORIGINAL_EVENT",
                    generation = generation, paper = paper, startedAtMs = 1_234L))
        }

    private fun child(p: CycleClock9238.Pass9238, name: String): Pair<Long, Int>? {
        val match = Regex("(?:^|>)" + Regex.escape(name) + "=(-?\\d+)ms/(\\d+)(?=>|$)")
            .find(p.childLine9508()) ?: return null
        return match.groupValues[1].toLong() to match.groupValues[2].toInt()
    }

    @Test fun aTimedReadKeepsItsResultAndExactPassIdentity() {
        val p = pass()
        val result = CycleClock9238.withPass9508(p) {
            CycleClock9238.timed9238("READ_9508") { "same result" }
        }
        assertEquals("same result", result)
        assertNull(CycleClock9238.currentPass9508())
        assertEquals(1, child(p, "READ_9508")?.second)
        CycleClock9238.record9238(p, "FAST_LANE")
        val line = CycleClock9238.statusLine9238()
        assertTrue(line, line.contains("READ_9508{n=1 "))
        assertTrue(line, line.contains("TOTAL_FAST_LANE{n=1 "))
        assertTrue(line, line.contains("passId=${p.passId9508} mint=$mintA"))
        assertTrue(line, line.contains("origin=TEST_ORIGINAL_EVENT generation=7 mode=LIVE startedAtMs=1234"))
    }

    @Test fun nestedPassesRestoreTheParentAfterAThrownRead() {
        val outer = pass(mintA)
        val inner = pass(mintB, generation = 8L, paper = true)
        val failure = IllegalStateException("original failure")
        CycleClock9238.withPass9508(outer) {
            CycleClock9238.timed9238("OUTER_BEFORE_9508") { 1 }
            val caught = try {
                CycleClock9238.withPass9508(inner) {
                    assertSame(inner, CycleClock9238.currentPass9508())
                    CycleClock9238.timed9238("INNER_FAILURE_9508") { throw failure }
                }
                null
            } catch (t: Throwable) { t }
            assertSame(failure, caught)
            assertSame(outer, CycleClock9238.currentPass9508())
            CycleClock9238.timed9238("OUTER_AFTER_9508") { 2 }
        }
        assertNull(CycleClock9238.currentPass9508())
        assertEquals(1, child(outer, "OUTER_BEFORE_9508")?.second)
        assertEquals(1, child(outer, "OUTER_AFTER_9508")?.second)
        assertNull(child(outer, "INNER_FAILURE_9508"))
        assertEquals(1, child(inner, "INNER_FAILURE_9508")?.second)
        assertNull(child(inner, "OUTER_AFTER_9508"))
    }

    @Test fun anExceptionCannotLeaveTheNextUnboundReadOnAnOldToken() {
        val p = pass()
        val failure = IllegalArgumentException("unchanged")
        val caught = try {
            CycleClock9238.withPass9508(p) {
                CycleClock9238.timed9238("THROW_9508") { throw failure }
            }
            null
        } catch (t: Throwable) { t }
        assertSame(failure, caught)
        assertNull(CycleClock9238.currentPass9508())
        CycleClock9238.timed9238("UNBOUND_9508") { 3 }
        assertEquals(1, child(p, "THROW_9508")?.second)
        assertNull(child(p, "UNBOUND_9508"))
        assertTrue(CycleClock9238.statusLine9238().contains("UNBOUND_9508{n=1 "))
    }

    @Test fun concurrentWorkersKeepDifferentFullMintsAndModesSeparate() {
        val passes = listOf(pass(mintA), pass(mintB, generation = 8L, paper = true))
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures = passes.mapIndexed { index, p ->
                pool.submit {
                    CycleClock9238.withPass9508(p) {
                        ready.countDown()
                        check(start.await(5, TimeUnit.SECONDS))
                        check(CycleClock9238.currentPass9508() === p)
                        CycleClock9238.timed9238("WORKER_${index}_9508") { index }
                    }
                    check(CycleClock9238.currentPass9508() == null)
                }
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            start.countDown()
            pool.shutdownNow()
        }
        assertEquals(1, child(passes[0], "WORKER_0_9508")?.second)
        assertNull(child(passes[0], "WORKER_1_9508"))
        assertEquals(1, child(passes[1], "WORKER_1_9508")?.second)
        assertNull(child(passes[1], "WORKER_0_9508"))
        assertNotEquals(passes[0].passId9508, passes[1].passId9508)
    }

    @Test fun childStorageStaysBoundedAndReportsEveryOverflowAttempt() {
        val p = pass()
        CycleClock9238.withPass9508(p) {
            for (index in 0 until 40) CycleClock9238.recordChild9508(p, "CHILD_$index", index.toLong())
            CycleClock9238.recordChild9508(p, "CHILD_0", 5L)
        }
        assertEquals(32, p.childLine9508().split('>').size)
        assertEquals(8, p.childOverflow9508)
        assertEquals(5L to 2, child(p, "CHILD_0"))
        assertNull(child(p, "CHILD_32"))
        CycleClock9238.record9238(p, "FAST_LANE")
        assertTrue(CycleClock9238.statusLine9238().contains("childOverflow=8"))
    }

    @Test fun aForeignOrUnboundChildCannotBeAttributedToEitherPass() {
        val a = pass(mintA)
        val b = pass(mintB)
        CycleClock9238.recordChild9508(a, "UNBOUND_MANUAL", 11L)
        CycleClock9238.withPass9508(b) {
            CycleClock9238.recordChild9508(a, "FOREIGN_MANUAL", 12L)
            CycleClock9238.recordChild9508(b, "OWN_MANUAL", 13L)
        }
        assertEquals("-", a.childLine9508())
        assertEquals(13L to 1, child(b, "OWN_MANUAL"))
        assertNull(child(b, "FOREIGN_MANUAL"))
    }

    @Test fun manualNativeAndSheetRestBoundariesWorkWithAllocationSamplingClosed() = inClosedAllocWindow9467 {
        val p = pass()
        val before = AllocMeter9261.jobsLine9449()
        CycleClock9238.withPass9508(p) {
            val native = AllocMeter9261.begin9263()
            assertNotNull(native)
            assertFalse(native!!.allocationEnabled9508)
            AllocMeter9261.end9263("NATIVE_REVIEW_9433", native)
            val rest = AllocMeter9261.begin9263()
            AllocMeter9261.end9263("SHEET_REST_9448", rest)
        }
        assertEquals(1, child(p, "NATIVE_REVIEW_9433")?.second)
        assertEquals(1, child(p, "SHEET_REST_9448")?.second)
        assertEquals("timing alone must not manufacture allocation runs", before, AllocMeter9261.jobsLine9449())
        assertFalse("manual child timing does not change the old global timing rings",
            CycleClock9238.statusLine9238().contains("NATIVE_REVIEW_9433{n="))
    }

    @Test fun theExistingSheetTimingAndItsAllocationWrapperCountOnlyOnce() = inClosedAllocWindow9467 {
        val p = pass()
        val result = CycleClock9238.withPass9508(p) {
            CycleClock9238.timed9238("SHEET_NATIVE_9367") {
                AllocMeter9261.meter9263("SHEET_NATIVE_9367") {
                    val lanes = AllocMeter9261.begin9263()
                    AllocMeter9261.end9263("NATIVE_LANES_9413", lanes)
                    42
                }
            }
        }
        assertEquals(42, result)
        assertEquals(1, child(p, "SHEET_NATIVE_9367")?.second)
        assertEquals(1, child(p, "NATIVE_LANES_9413")?.second)
        assertTrue(CycleClock9238.statusLine9238().contains("SHEET_NATIVE_9367{n=1 "))
        assertFalse(AllocMeter9261.jobsLine9449().contains("SHEET_NATIVE_9367{"))
    }

    @Test fun anOpenAllocationWindowStillRecordsTheWrappedJobExactlyOnce() = inClosedAllocWindow9467 {
        // Preserve the prior allocation owner's window semantics; the fixture restores it afterwards.
        AllocMeter9261.javaClass.getDeclaredField("openUntil").apply { isAccessible = true }
            .setLong(AllocMeter9261, Long.MAX_VALUE)
        val p = pass()
        CycleClock9238.withPass9508(p) {
            CycleClock9238.timed9238("OPEN_WRAPPED_9508") {
                AllocMeter9261.meter9263("OPEN_WRAPPED_9508") {
                    assertTrue(AllocMeter9261.open9261())
                    17
                }
            }
        }
        assertEquals(1, child(p, "OPEN_WRAPPED_9508")?.second)
        val jobs = AllocMeter9261.jobsLine9449()
        assertTrue(jobs, Regex("OPEN_WRAPPED_9508\\{[^}]* n1}").containsMatchIn(jobs))
        assertTrue(CycleClock9238.statusLine9238().contains("OPEN_WRAPPED_9508{n=1 "))
    }

    @Test fun nestedTimedStagesRestoreDeduplicationAfterExceptions() = inClosedAllocWindow9467 {
        val p = pass()
        val failure = IllegalStateException("inner")
        CycleClock9238.withPass9508(p) {
            CycleClock9238.timed9238("OUTER_WRAPPED_9508") {
                val caught = try {
                    CycleClock9238.timed9238("INNER_WRAPPED_9508") {
                        AllocMeter9261.meter9263("INNER_WRAPPED_9508") { throw failure }
                    }
                    null
                } catch (t: Throwable) { t }
                assertSame(failure, caught)
                assertEquals("OUTER_WRAPPED_9508", p.timedStage9508)
                AllocMeter9261.meter9263("OUTER_WRAPPED_9508") { 1 }
                AllocMeter9261.meter9263("POST_VERDICTS_9448") { 2 }
            }
            assertNull(p.timedStage9508)
        }
        assertEquals(1, child(p, "INNER_WRAPPED_9508")?.second)
        assertEquals(1, child(p, "OUTER_WRAPPED_9508")?.second)
        assertEquals(1, child(p, "POST_VERDICTS_9448")?.second)
    }

    @Test fun aManualMarkCannotFollowAThreadOrAReplacementPass() {
        val original = pass(mintA)
        val replacement = pass(mintB)
        val mark = inClosedAllocWindow9467 {
            CycleClock9238.withPass9508(original) { checkNotNull(AllocMeter9261.begin9263()) }
        }
        CycleClock9238.withPass9508(replacement) { AllocMeter9261.end9263("REPLACEMENT_9508", mark) }
        val pool = Executors.newSingleThreadExecutor()
        try {
            pool.submit {
                CycleClock9238.withPass9508(original) { AllocMeter9261.end9263("WRONG_THREAD_9508", mark) }
            }.get(5, TimeUnit.SECONDS)
        } finally { pool.shutdownNow() }
        assertEquals("-", original.childLine9508())
        assertEquals("-", replacement.childLine9508())
        CycleClock9238.withPass9508(original) { AllocMeter9261.end9263("ORIGINAL_9508", mark) }
        assertEquals(1, child(original, "ORIGINAL_9508")?.second)
    }

    @Test fun aManualPostMarkCanStillMeasureItsNestedAndWholePostIntervals() = inClosedAllocWindow9467 {
        val p = pass()
        CycleClock9238.withPass9508(p) {
            val post = AllocMeter9261.begin9263()
            AllocMeter9261.end9263("POST_RANK_CORE_9448", post)
            AllocMeter9261.end9263("NATIVE_POST_9433", post)
        }
        assertEquals(1, child(p, "POST_RANK_CORE_9448")?.second)
        assertEquals(1, child(p, "NATIVE_POST_9433")?.second)
        assertTrue(child(p, "NATIVE_POST_9433")!!.first >= child(p, "POST_RANK_CORE_9448")!!.first)
    }

    @Test fun theRetainedWorstIsOneImmutableIdentityAndItsOwnChildren() {
        val long = pass(mintA, ageMs = 10_000L)
        val short = pass(mintB, ageMs = 10L, generation = 8L, paper = true)
        CycleClock9238.withPass9508(long) { CycleClock9238.recordChild9508(long, "LONG_ONLY_9508", 11L) }
        CycleClock9238.record9238(long, "FAST_LANE")
        val retained = CycleClock9238.statusLine9238().substringAfter("worstPass9508{")
        CycleClock9238.withPass9508(long) { CycleClock9238.recordChild9508(long, "AFTER_PUBLICATION_9508", 99L) }
        CycleClock9238.withPass9508(short) { CycleClock9238.recordChild9508(short, "SHORT_ONLY_9508", 12L) }
        CycleClock9238.record9238(short, "OTHER")
        val line = CycleClock9238.statusLine9238()
        assertEquals(retained, line.substringAfter("worstPass9508{"))
        assertTrue(line, line.contains("passId=${long.passId9508} mint=$mintA"))
        assertFalse(line, line.substringAfter("worstPass9508{").contains(mintB))
        assertFalse(line, line.contains("AFTER_PUBLICATION_9508"))
        assertFalse(line, line.contains("SHORT_ONLY_9508"))
    }

    @Test fun concurrentCompletionsKeepTheLargestPassAndAllGlobalTotals() {
        val passes = (0 until 6).map { pass("full-mint-$it", ageMs = (it + 1L) * 10_000L) }
        val ready = CountDownLatch(passes.size)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(passes.size)
        try {
            val futures = passes.mapIndexed { index, p -> pool.submit {
                CycleClock9238.withPass9508(p) {
                    CycleClock9238.recordChild9508(p, "OWNER_$index", index.toLong())
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    CycleClock9238.record9238(p, "FAST_LANE")
                }
            } }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            start.countDown()
            pool.shutdownNow()
        }
        val line = CycleClock9238.statusLine9238()
        assertTrue(line, line.contains("TOTAL{n=6 "))
        assertTrue(line, line.contains("TOTAL_FAST_LANE{n=6 "))
        assertTrue(line, line.contains("passId=${passes.last().passId9508} mint=full-mint-5"))
        assertTrue(line, line.contains("childMs{OWNER_5=5ms/1}"))
        assertEquals(6, passes.map { it.passId9508 }.toSet().size)
    }

    @Test fun theProductionLeaseWrapperAndNativeBoundariesUseTheseOwners() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val bot = File(root, "BotService.kt").readText()
        val wrapper = bot.substringAfter("private fun processTokenCycleTraced8869(")
            .substringBefore("private fun finishDecisionCycle9302(")
        val entered = wrapper.indexOf("DecisionCycleQueue9302.runtime.enter(")
        val identity = wrapper.indexOf("CycleClock9238.Identity9508(")
        val bound = wrapper.indexOf("CycleClock9238.withPass9508(trace.pass9238)")
        val process = wrapper.indexOf("processTokenCycle(mint, cfg, wallet, lastSuccessfulPollMs)")
        assertTrue(entered >= 0 && identity > entered && bound > identity && process > bound)
        assertTrue(wrapper.contains("key.generation, key.paper"))
        assertTrue(wrapper.contains("CycleClock9238.record9238(trace.pass9238"))
        val sheet = File(root, "ToolkitSignalSheet.kt").readText()
        assertTrue(sheet.contains("CycleClock9238.timed9238(name) { AllocMeter9261.meter9263(name, block) }"))
        assertTrue(sheet.contains("AllocMeter9261.end9263(\"SHEET_REST_9448\", rest9448)"))
        val native = File(root, "SpecialistBrainBridge7542.kt").readText()
        for (stage in listOf("NATIVE_PRE_9413", "NATIVE_INPUTS_9413", "NATIVE_LANES_9413",
                "NATIVE_REVIEW_9433", "NATIVE_POST_9433", "POST_VERDICTS_9448")) {
            assertTrue(stage, native.contains("AllocMeter9261.end9263(\"$stage\","))
        }
    }
}
