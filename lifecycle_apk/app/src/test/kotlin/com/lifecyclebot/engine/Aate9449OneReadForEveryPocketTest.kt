package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexLedger7885
import com.lifecyclebot.engine.truth.ResearchScan9385 as S
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9449 — the shared research read's first run asks every pocket to register before its first pass, so one read serves
 * all four (14:57 report: the lane pocket's pass ran alone and base / agreement / filterLedger waited 26 min for a second
 * whole read); a request left in `again` after a run's loop ended starts the next run.
 */
class Aate9449OneReadForEveryPocketTest {
    @After fun reset() = S.resetForTest9385()

    @Test fun everyPocketIsRegisteredBeforeTheFirstPass() {
        S.resetForTest9385()
        val askedInPass = ArrayList<String>()
        fun c(name: String) = S.Consumer(name, seed = true, wants = { askedInPass.add(name); false }, line = { _, _, _ -> }, done = { })
        // the lane pocket registered and asked at start; the other three register only when the run asks them to join
        S.register9385(c("lane"))
        S.joinersForTest9449 = listOf({ S.register9385(c("base")) }, { S.register9385(c("agreement")) }, { S.register9385(c("filterLedger")) })
        S.runPassesForTest9449()
        assertEquals("the first pass sees every pocket", listOf("lane", "base", "agreement", "filterLedger"), askedInPass.take(4))
        assertTrue(S.statusLine9385().contains("joinedAtFirstRead9449=true"))
        // a later run does not ask them to join again (each is registered for good)
        askedInPass.clear()
        S.joinersForTest9449 = listOf({ S.register9385(c("late")) })
        S.runPassesForTest9449()
        assertFalse("joined once", askedInPass.contains("late"))
    }

    @Test fun aRequestLeftAfterTheLoopStartsTheNextRun() {
        assertTrue(S.rerun9449(again = true, anyWaiting = true))
        assertFalse("nobody waiting: nothing to read", S.rerun9449(again = true, anyWaiting = false))
        assertFalse("no request left", S.rerun9449(again = false, anyWaiting = true))
    }

    @Test fun theWiring() {
        val scan = File("src/main/kotlin/com/lifecyclebot/engine/truth/ResearchScan9385.kt").readText()
        val run = scan.substringAfter("private fun runPasses() {").substringBefore("internal fun rerun9449")
        assertTrue("joined before the first pass", run.indexOf("joinAll9449()") in 0 until run.indexOf("do { again = false; pass() }"))
        assertTrue(run.contains("if (rerun9449(again, consumers.any { it.wants() })) { recovered9449.incrementAndGet(); request9385() }"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/FilterLedger9078.kt").readText().contains("internal fun join9449() = ensureLoaded9078()"))
        assertTrue(scan.contains("FilterLedger9078.join9449()"))
        // V5.0.9955 (R955): the three pooled pockets no longer join the read; the retained-grades import is the scan's own
        for (file in listOf("LanePocket8934", "BasePocket8904", "AgreementPocket8874")) assertFalse(file, scan.contains("$file.join9449()"))
        assertTrue(scan.contains("try { CoinGrades9286.importRetained(f) } catch (_: Throwable) {}"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9449."))
    }

    /** V5.0.9449 — the Cortex snapshot's ledger text is written book by book into one buffer: the same characters as before. */
    @Test fun theLedgerTextIsTheSameCharacterForCharacter() {
        val r = java.util.Random(9449L)
        val odd = doubleArrayOf(0.0, -0.0, 1.0, -1.5, 1e-300, 4.9e-324, 1.7976931348623157e308, 123456789.123456789, 1e7, 1e-3, 0.1 + 0.2,
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        fun v(): Double = if (r.nextInt(4) == 0) odd[r.nextInt(odd.size)] else (r.nextGaussian() * Math.pow(10.0, (r.nextInt(12) - 6).toDouble()))
        fun fill(s: CortexLedger7885.Stat) { s.n = v(); s.sum = v(); s.sumSq = v(); s.runners = v(); s.wins = v(); s.logScale = v(); s.witnessed8324 = v(); s.shadowWeight8404 = v() }
        for (round in 0 until 40) {
            val l = CortexLedger7885()
            for (i in 0 until 30) {
                val seat = CortexLedger7885.Seat(r.nextInt(37))
                seat.scored = r.nextInt(500); seat.sseModel = v(); seat.sseBase = v(); seat.brierModel = v(); seat.brierBase = v(); seat.logLossModel = v(); seat.logLossBase = v()
                if (r.nextBoolean()) fill(seat.above)
                if (r.nextInt(3) == 0) seat.below   // made, holding nothing: stored as the empty field
                for (b in 0 until seat.binCount9029()) when (r.nextInt(4)) { 0 -> fill(seat.bins[b]); 1 -> seat.bins[b]; else -> Unit }
                l.seats["V$i|LANE${r.nextInt(5)}@R\"q\\$round"] = seat
                fill(l.lane("LANE$i"))
                l.pairs["p$i|q"] = doubleArrayOf(v(), v(), v())
            }
            val now = StringBuilder().also { l.appendJson9028(it) }.toString()
            val before = StringBuilder().also { l.appendJsonBefore9449ForTest(it) }.toString()
            assertEquals("round $round", before, now)
        }
    }

    @Test fun theMeteredJobsReachTheReportUnclipped() {
        AllocMeter9261.meter9263("JOB_WITH_A_LONG_NAME_9449") { }
        val last = TradePath9074.newestLazy9276().last().invoke()
        assertTrue(last.startsWith("allocJobs9449["))
        assertTrue("never clipped", !last.endsWith("…"))
        assertTrue(AllocMeter9261.jobsLine9449().contains("rule=every job the allocation counters metered, unclipped"))
    }
}
