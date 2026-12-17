package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.CoinLifeTape9603
import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9603 (R174) — the coin's whole life times the buy. The bands are the owner's own live buys of 17 Dec (19:38 report):
 * every buy well under an older peak lost, the winners were bought on the way up.
 */
class Aate9603CoinLifeTest {
    private val t0 = 1_797_400_000_000L
    private val min = 60_000L
    private fun fresh(block: () -> Unit) {
        CoinLife9603.resetForTest9603()
        val source = CoinLife9603.tapeSource9603
        val background = CoinLife9603.background9603
        CoinLife9603.background9603 = false
        try { block() } finally {
            CoinLife9603.tapeSource9603 = source; CoinLife9603.background9603 = background; CoinLife9603.resetForTest9603()
        }
    }

    @Test fun theOwnersLateBuysAreAllPastTheirPeakAndHisWinnersAreNot() {
        // share of the coin's own peak, the peak's age in minutes: the 17 Dec live buys that lost
        val lost = mapOf("DMR 63hc4n" to (0.32 to 639.0), "TwEp1d" to (0.44 to 225.0), "jHT5o1" to (0.58 to 50.0), "7JmUG1" to (0.58 to 99.0),
            "BRZ5ae" to (0.34 to 27.0), "EQ4DWJ" to (0.42 to 40.0), "BCP7KB" to (0.80 to 202.0))
        for ((coin, read) in lost) assertTrue("$coin is past its peak", CoinLife9603.pastPeak9603(read.first, read.second))
        // bought on the way up: DCzzug +43.3 % at 0.83 of a peak 10 min old; a coin at its high; a coin 46 s old (9vSCAK: the launch door's own case)
        assertFalse("DCzzug", CoinLife9603.pastPeak9603(0.83, 10.0))
        assertFalse("at the high", CoinLife9603.pastPeak9603(0.97, 1.0))
        assertFalse("a pullback inside the first ten minutes is not a spent life", CoinLife9603.pastPeak9603(0.45, 4.0))
        assertFalse("a coin back above the band is an ordinary candidate again", CoinLife9603.pastPeak9603(0.86, 600.0))
        assertFalse("an unread life refuses nothing", CoinLife9603.pastPeak9603(Double.NaN, Double.NaN))
        // the locked bands themselves (R174), at their edges
        assertEquals(0.60, CoinLife9603.DEEP_SHARE_9603, 0.0); assertEquals(10.0, CoinLife9603.DEEP_PEAK_AGE_MIN_9603, 0.0)
        assertEquals(0.85, CoinLife9603.STALE_SHARE_9603, 0.0); assertEquals(60.0, CoinLife9603.STALE_PEAK_AGE_MIN_9603, 0.0)
        assertTrue(CoinLife9603.pastPeak9603(CoinLife9603.DEEP_SHARE_9603, CoinLife9603.DEEP_PEAK_AGE_MIN_9603))
        assertFalse(CoinLife9603.pastPeak9603(CoinLife9603.STALE_SHARE_9603, CoinLife9603.STALE_PEAK_AGE_MIN_9603))
    }

    @Test fun aSingleSpikeIsNotAPeakAndAClimbIsReadFromTheSlotBeforeItsTop() {
        val spike = CoinLife9603.Peak9603()
        for (k in 0 until 20) spike.mark(10.0, t0 + k * 10_000L)
        spike.mark(100.0, t0 + 95_000L)                                  // one print, one slot
        assertEquals(10.0, spike.peakPx, 1e-9)

        val climb = CoinLife9603.Peak9603()
        for (k in 1..100) climb.mark(k.toDouble(), t0 + k * 1_000L)      // 1 -> 100 over 100 s, then it collapses
        for (k in 1..30) climb.mark(10.0, t0 + 100_000L + k * 10_000L)
        assertTrue("the peak is the slot under the top, not the flat tail (${climb.peakPx})", climb.peakPx >= 94.0)

        // the same marks in the opposite order give the same peak: history, tape and live marks arrive in any order
        val reversed = CoinLife9603.Peak9603()
        for (k in 30 downTo 1) reversed.mark(10.0, t0 + 100_000L + k * 10_000L)
        for (k in 100 downTo 1) reversed.mark(k.toDouble(), t0 + k * 1_000L)
        assertEquals(climb.peakPx, reversed.peakPx, 1e-9)
        assertTrue("no peak before a second slot", CoinLife9603.Peak9603().also { it.mark(5.0, t0) }.peakPx.isNaN())
    }

    @Test fun aCoinHoursPastItsPeakIsReadFromItsWholeHistoryNotItsLast24Prices() = fresh {
        // TwEp1d's shape: a run to 23x, then hours flat at 0.44 of it. The last 24 prices are all the flat tail.
        val history = ArrayList<Candle>()
        fun candle(px: Double, at: Long) = Candle(ts = at, priceUsd = px, marketCap = px * 1e9, volumeH1 = 0.0, volume24h = 0.0)
        for (k in 0 until 20) history.add(candle(1.0 + k, t0 + k * min))               // the run, peak 20 at t0+19 min
        for (k in 0 until 60) history.add(candle(8.8, t0 + (20 + k * 3) * min))        // three hours at 0.44
        val now = t0 + 200 * min
        val read = StageHistory9311.read(history, now, 30 * min)
        assertEquals(24, read.trailing.size)
        assertTrue("the trailing window never saw the peak", read.trailing.all { it.priceUsd == 8.8 })
        val life = CoinLife9603.observe9603("TwEp1d9603", 8.8, now, read.life, ageMin = 200.0)
        assertTrue(life.read)
        assertTrue("share ${life.share}", life.share in 0.44..0.47)
        assertTrue("peak age ${life.peakAgeMin}", life.peakAgeMin >= 170.0)
        assertTrue(life.pastPeak)
        // the coin trades back to its peak zone: it is an ordinary candidate again on the very next read
        assertFalse(CoinLife9603.observe9603("TwEp1d9603", 18.0, now + min, read.life, ageMin = 201.0).pastPeak)
    }

    @Test fun aCoinTheBotHasJustMetIsSeededFromTheTapeAndALiveBuyWaitsForThatOnce() = fresh {
        // DMR's shape: the bot holds two minutes of flat prices; the 48 h tape holds the x361 run that ended hours ago.
        val now = t0 + 700 * min
        var asked = 0
        CoinLife9603.tapeSource9603 = { _, _ ->
            asked++
            CoinLife9603.TapeLife9603(topSol = 3.2e-6, topAt = t0 + 60 * min, runSol = 3.1e-6, runAt = t0 + 61 * min,
                lastSol = 1.0e-6, lastAt = now - 10_000L, solUsd = 150.0)
        }
        val first = CoinLife9603.observe9603("DMR9603", 0.00015, now, null, ageMin = 700.0)
        assertFalse("nothing known yet", first.read && first.pastPeak)
        assertTrue("a live buy waits for the tape's answer", CoinLife9603.pending9603("DMR9603", 700.0, now + 500L))
        CoinLife9603.drain9603(now + 1_000L)
        assertEquals(1, asked)
        assertFalse(CoinLife9603.pending9603("DMR9603", 700.0, now + 1_500L))
        val seeded = CoinLife9603.observe9603("DMR9603", 0.00015, now + 2_000L, null, ageMin = 700.0)
        assertTrue("share ${seeded.share}", seeded.share in 0.30..0.34)                 // 1.0 / 3.1 of the tape's corroborated peak
        assertTrue(seeded.peakAgeMin >= 600.0)
        assertTrue(seeded.pastPeak)
        // a tape that never answers holds a buy for 5 s and no longer
        CoinLife9603.observe9603("slow9603", 1.0, now, null, ageMin = 300.0)
        assertTrue(CoinLife9603.pending9603("slow9603", 300.0, now + 4_000L))
        assertFalse(CoinLife9603.pending9603("slow9603", 300.0, now + CoinLife9603.SEED_WAIT_MS_9603))
        // a coin under ten minutes old has no past to wait for
        CoinLife9603.observe9603("young9603", 1.0, now, null, ageMin = 0.8)
        assertFalse(CoinLife9603.pending9603("young9603", 0.8, now))
    }

    @Test fun aTapeReaderLeftRunningIsStoppedByAResetSoTheNextCallerIsAloneWithTheQueue() {
        // 9603's full test run: a reader started by an earlier test took the coin the test above queues for itself.
        CoinLife9603.resetForTest9603()
        val source = CoinLife9603.tapeSource9603
        val background = CoinLife9603.background9603
        try {
            val now = t0 + 700 * min
            val read = java.util.concurrent.CountDownLatch(1)
            val reads = java.util.concurrent.atomic.AtomicInteger(0)
            CoinLife9603.tapeSource9603 = { _, _ -> reads.incrementAndGet(); read.countDown(); null }
            CoinLife9603.background9603 = true
            CoinLife9603.observe9603("first9604", 1.0, now, null, ageMin = 300.0)
            assertTrue("the background reader reads the tape", read.await(5, java.util.concurrent.TimeUnit.SECONDS))
            CoinLife9603.resetForTest9603()
            CoinLife9603.background9603 = false
            val before = reads.get()
            CoinLife9603.observe9603("second9604", 1.0, now, null, ageMin = 300.0)
            assertTrue(CoinLife9603.pending9603("second9604", 300.0, now + 500L))
            Thread.sleep(200L)
            assertEquals("no stopped reader takes the coin", before, reads.get())
            CoinLife9603.drain9603(now + 1_000L)
            assertEquals("the caller's own drain reads it once", before + 1, reads.get())
        } finally {
            CoinLife9603.tapeSource9603 = source; CoinLife9603.background9603 = background; CoinLife9603.resetForTest9603()
        }
    }

    @Test fun theTapePeakCrossesNoRateWhenItsLastPrintIsFreshAndIsNeverGuessedWhenItIsNot() {
        // fresh last print: the mark scaled by the tape's own peak / last
        assertEquals(0.0003, CoinLife9603.tapePeakUsd9603(0.0001, t0, 3.0e-6, 1.0e-6, t0 - 30_000L, 0.0), 1e-12)
        // quiet tape, a SOL rate that agrees with the mark: the rate is used
        assertEquals(3.0e-6 * 150.0, CoinLife9603.tapePeakUsd9603(0.00016, t0, 3.0e-6, 1.0e-6, t0 - 10 * min, 150.0), 1e-12)
        // quiet tape, a rate that disagrees with the mark 100x (another pool, another unit): unread, never guessed
        assertTrue(CoinLife9603.tapePeakUsd9603(0.016, t0, 3.0e-6, 1.0e-6, t0 - 10 * min, 150.0).isNaN())
        assertTrue(CoinLife9603.tapePeakUsd9603(0.00016, t0, 3.0e-6, 1.0e-6, t0 - 10 * min, 0.0).isNaN())
    }

    @Test fun theTapeFoldWantsTwoPrintsApartOrALevelManyPrintsReached() {
        val spread = CoinLifeTape9603.fold(listOf(9.0, 8.5, 8.0), listOf(t0, t0 + 1_000L, t0 + 60_000L), 2.0, t0 + 90_000L, 150.0)!!
        assertEquals(9.0, spread.topSol, 0.0); assertEquals(8.0, spread.runSol, 0.0); assertEquals(t0 + 60_000L, spread.runAt)
        val burst = CoinLifeTape9603.fold(listOf(9.0, 8.5, 8.0), listOf(t0, t0 + 1_000L, t0 + 2_000L), 2.0, t0 + 90_000L, 150.0)!!
        assertEquals("one burst: the lowest of its highest prints stands in", 8.0, burst.runSol, 0.0)
        assertNull("one print is not a peak", CoinLifeTape9603.fold(listOf(9.0), listOf(t0), 2.0, t0, 150.0))
    }

    @Test fun aLiveBuyOfACoinPastItsPeakIsRefusedAtStepOneAndPaperKeepsItsRecord() {
        fun cand(live: Boolean, life: String?) = CandidateAdmission8136.Candidate8136(
            mint = "m9603", lane = "QUALITY", selectedSetup = null, priceAgeMs = 500L, expectedGrossPct = 40.0, costPct = 5.0,
            live = live, stage = "PAST_PEAK", pastPeak9603 = life)
        val live = CandidateAdmission8136.decide8136(cand(true, "0.44@225m"))
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, live.terminal)
        assertEquals(CoinLife9603.REASON_9603, live.reason)
        assertTrue(live.trace.any { it.startsWith("life9603=0.44@225m") })
        assertFalse("paper is not refused by the life rule", CandidateAdmission8136.decide8136(cand(false, "0.44@225m")).reason == CoinLife9603.REASON_9603)
        assertFalse("a lane with a confirmed reclaim carries no life refusal", CandidateAdmission8136.decide8136(cand(true, null)).reason == CoinLife9603.REASON_9603)
        val waits = CandidateAdmission8136.decide8136(cand(true, null).copy(stage = "BASE_START", lifePending9603 = true))
        assertEquals(CoinLife9603.PENDING_9603, waits.reason)
    }

    @Test fun noAdvisoryListPickFireLaunchEdgeOrMirrorPassesTheLifeRefusal() {
        for (reason in listOf(CoinLife9603.REASON_9603, CoinLife9603.PENDING_9603)) {
            assertTrue("$reason binds", LaneAuthority8577.binding8577(reason))
            assertFalse("$reason is never a pick's to pass", LaneAuthority8577.pickAdvisory9022(reason))
            assertFalse("$reason is never a fire's to pass", LaneAuthority8577.fireAdvisory9025(reason))
        }
        fun src(p: String) = sequenceOf("src/main/kotlin/com/lifecyclebot/$p", "app/src/main/kotlin/com/lifecyclebot/$p").map(::File).first { it.exists() }.readText()
        val router = src("engine/TokenMetricStageRouter.kt")
        assertTrue(router.contains("pastPeak9603 -> Stage.PAST_PEAK"))
        assertTrue(router.contains("CoinLife9603.observe9603(ts.mint, current, now, history9311.life, ageMin)"))
        assertTrue(router.contains("Stage.PAST_PEAK -> reclaimConfirmed7425 && lane == \"DIP_HUNTER\""))
        assertTrue(router.indexOf("pastPeak9603 -> Stage.PAST_PEAK") < router.indexOf("lifecycleFade7401 && dd >= 18.0 -> Stage.DUMPING"))
        val admission = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(admission.contains("return done(Terminal8136.REFUSE, CoinLife9603.REASON_9603, true, c.selectedSetup)"))
        val refusalAt = admission.indexOf("CoinLife9603.REASON_9603, true, c.selectedSetup")
        assertTrue("decided straight after hard safety", admission.indexOf("\"SAFETY_REFUSED_8136\", true, c.selectedSetup") in 0 until refusalAt)
        assertTrue("and before the first door a record can unbind, so before every wait override",
            refusalAt < admission.indexOf("c.live && c.regimeCold8546 && doorBinds8393(LIVE_REGIME_COLD_8546)"))
        for ((file, list) in listOf("engine/truth/LaunchEdge9275.kt" to "NEVER_9277", "engine/truth/PaperMirror8757.kt" to "HARD_8757",
            "engine/truth/PerTokenRank9144.kt" to "NEVER_9144", "engine/truth/LaneAuthority8577.kt" to "BINDING_8577")) {
            val text = src(file)
            val at = text.indexOf("$list =").takeIf { it >= 0 } ?: text.indexOf(list)
            assertTrue("$list in $file names the life refusal", text.indexOf("\"LIFE_SPENT_9603\"", at) in at..(at + 4_000))
        }
        assertFalse("the life read holds no order authority", src("engine/truth/CoinLife9603.kt").let { own ->
            listOf("Executor", "requestBuy", "doBuy", "FinalDecisionGate", "TradeAuthorizer").any { own.contains(it) } })
    }

    @Test fun everyLiveBuyRowPrintsItsDecisionQuoteAndFillPricesAndItsDoor() {
        ExecTrace9087.resetForTest9087(); CoinLife9603.resetForTest9603()
        try {
            val m = "Price9603${"1".repeat(31)}"
            CoinLife9603.noteAdmit9603(m, "QUALITY", "LAUNCH_EDGE_ADMIT_9277", "BASE_START", t0)
            ExecTrace9087.buyStart9087(m, "P", "QUALITY", 0.0001, t0 + 500L, t0 + 1_000L)
            ExecTrace9087.onTx9087(m, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 2_000L)
            ExecTrace9087.onTx9087(m, "BUY", "CONFIRMED", "JUPITER", t0 + 3_000L)
            val leg = ExecTrace9087.legFor9087(m, "BUY", t0 + 3_000L)!!
            assertTrue(leg.admit9603, leg.admit9603.contains("door=LAUNCH_EDGE_ADMIT_9277") && leg.admit9603.contains("stage=BASE_START"))
            leg.quote9190 = 0.000104
            val row = ExecTrace9087.buyPrice9603(leg, fillPx = 0.000112, fillSource = "CHAIN", stakeSol = 0.0151)
            assertTrue(row, row.contains("call=0.0001 "))
            assertTrue(row, row.contains("quote=0.000104 "))
            assertTrue(row, row.contains("fill=0.000112(CHAIN)"))
            assertTrue(row, row.contains("fillVsCall=+12.00%"))
            assertTrue(row, row.contains("fillVsQuote=+7.69%"))
            assertTrue(row, row.contains("stakeSol=0.0151"))
            assertTrue(row, row.contains("admit9603{lane=QUALITY door=LAUNCH_EDGE_ADMIT_9277 stage=BASE_START"))
            assertTrue("an unrecorded fill is a question mark, never a zero", ExecTrace9087.buyPrice9603(leg, Double.NaN).contains("fill=? fillVsDecision=?"))
            assertTrue("kept across a restart", ExecTrace9087.readLeg9311(org.json.JSONObject(leg.json())).admit9603.contains("door=LAUNCH_EDGE_ADMIT_9277"))
            assertTrue(ExecTrace9087.recentLines9087().first().contains(" price9603{decision="))
        } finally { ExecTrace9087.resetForTest9087(); CoinLife9603.resetForTest9603() }
    }

    @Test fun everyLiveSellRowPrintsTheEntryItWasHeldAtAndTheMarkItWasCalledAt() {
        ExecTrace9087.resetForTest9087()
        try {
            // DuQSvq's shape: held at an entry, sold by a stop that read a mark 9 % under it, the position booked 12.2 % down
            val m = "Sell9604${"1".repeat(32)}"
            ExecTrace9087.sellStart9087(m, "S", "COINEXIT_9452_HARD_STOP_R8_-9PCT", 0.000091, t0 + 900L, t0 + 1_000L)
            ExecTrace9087.onTx9087(m, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 2_000L)
            ExecTrace9087.onTx9087(m, "SELL", "CONFIRMED", "JUPITER", t0 + 3_000L)
            val leg = ExecTrace9087.legFor9087(m, "SELL", t0 + 3_000L)!!
            val row = ExecTrace9087.sellPrice9604(leg, entryPx = 0.0001, entrySource = "CHAIN", costSol = 0.0113, proceedsSol = 0.00992, feesSol = 0.0004, closed = true)
            assertTrue(row, row.contains("entry=0.0001(CHAIN) "))
            assertTrue(row, row.contains("trigger=0.000091 "))
            assertTrue(row, row.contains("triggerVsEntry=-9.00%"))
            assertTrue(row, row.contains("costSol=0.0113 proceedsSol=0.0099 feesSol=0.0004 closed proceedsVsCost=-12.21%"))
            val open = ExecTrace9087.sellPrice9604(leg, entryPx = 0.0001, costSol = 0.0113, proceedsSol = 0.004)
            assertTrue("a part sale is never booked as the whole", open.contains(" open proceedsVsCost=?"))
            assertTrue("an unrecorded entry is a question mark, never a zero", ExecTrace9087.sellPrice9604(leg, Double.NaN).contains("entry=? trigger=0.000091 triggerVsEntry=?"))
            assertTrue(ExecTrace9087.recentLines9087().first().contains(" sell9604{entry="))
            val ex = sequenceOf("src/main/kotlin/com/lifecyclebot/engine/Executor.kt", "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt").map(::File).first { it.exists() }.readText()
            assertTrue("the local build's end is a step of the buy", ex.contains("\"LOCAL_BUILT_9604\" else \"LOCAL_NOT_BUILT_9604\""))
            assertTrue("the sell-back proof's end is a step of the buy", ex.contains("mark9115(ts.mint, \"BUY\", \"SELL_PROOF_DONE_9604\")"))
            com.lifecyclebot.network.TradeRead9258.noteLadder9604(2_100L)
            assertTrue(com.lifecyclebot.network.TradeRead9258.statusLine9258().contains(" ladder9604{ran="))
        } finally { ExecTrace9087.resetForTest9087() }
    }
}
