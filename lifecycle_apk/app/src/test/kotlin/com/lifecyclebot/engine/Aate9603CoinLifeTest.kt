package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.CoinRecord9909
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
        CoinLife9603.resetForTest9603(); CoinRecord9909.resetForTest9909()
        val source = CoinLife9603.seedSource9909
        val background = CoinLife9603.background9603
        CoinLife9603.background9603 = false
        try { block() } finally {
            CoinLife9603.seedSource9909 = source; CoinLife9603.background9603 = background; CoinLife9603.resetForTest9603(); CoinRecord9909.resetForTest9909()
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

    @Test fun aCoinHoursPastItsPeakIsReadFromItsOwnTradesAndNoCandleOrMarkWritesIt() = fresh {
        // TwEp1d's shape: a run to 20 over twenty minutes, then three hours of trades at 8.8 (0.46 of the slot under the top).
        for (k in 0 until 20) CoinRecord9909.trade9909("TwEp1d9603", 1.0 + k, t0 + k * min)
        for (k in 0 until 60) CoinRecord9909.trade9909("TwEp1d9603", 8.8, t0 + (20 + k * 3) * min)
        val now = t0 + 200 * min
        // the stage read's own candles (a stored row days old, a mark from another feed) no longer reach the life at all
        val history = ArrayList<Candle>()
        history.add(Candle(ts = t0 - 2_800 * min, priceUsd = 9_999.0, marketCap = 1e12, volumeH1 = 0.0, volume24h = 0.0))
        val read = StageHistory9311.read(history, now, 30 * min)
        assertEquals(1, read.validCount)
        val life = CoinLife9603.observe9603("TwEp1d9603", now)
        assertTrue(life.read)
        assertEquals(8.8 / 19.0, life.share, 1e-12)
        assertEquals(181.0, life.peakAgeMin, 1e-9)
        assertTrue(life.pastPeak)
        // the coin trades back to its peak zone: it is an ordinary candidate again on the very next read
        CoinRecord9909.trade9909("TwEp1d9603", 18.0, now + 30_000L)
        assertFalse(CoinLife9603.observe9603("TwEp1d9603", now + min).pastPeak)
    }

    @Test fun twoFeedsAtOnceCannotMakeAPeakSecondsOld() = fresh {
        // 9pzDNj (9902 report): refused x14 "at 0.88 of a peak 0 min old". The read marked every USD mark it was handed at the
        // phone's clock, so two feeds a few seconds apart made a corroborated "peak". Now only the coin's trades count: one
        // trade high and nothing else in another slot is no peak; the coin is read only once it has traded in two slots.
        val now = t0 + 30 * min
        CoinRecord9909.trade9909("9pzDNj9909", 1.0, now - 4_000L)
        CoinRecord9909.trade9909("9pzDNj9909", 0.88, now - 3_000L)
        assertFalse(CoinLife9603.observe9603("9pzDNj9909", now).read)
        CoinRecord9909.trade9909("9pzDNj9909", 0.88, now + 2_000L)
        val life = CoinLife9603.observe9603("9pzDNj9909", now + 2_500L)
        assertTrue("two slots of its own trades: a peak", life.read)
        assertFalse("a peak seconds old is never a spent life", life.pastPeak)
    }

    @Test fun aCoinTheBotHasJustMetIsSeededFromItsStoredTradesAndALiveBuyWaitsForThatOnce() = fresh {
        // DMR's shape: the bot holds nothing live; the stored tape holds the run that ended hours ago.
        val now = t0 + 700 * min
        var asked = 0
        CoinLife9603.seedSource9909 = { _ ->
            asked++
            CoinLife9603.Seed9909(doubleArrayOf(3.2e-6, 3.1e-6, 2.0e-7, 1.0e-6), longArrayOf(t0 + 60 * min, t0 + 61 * min, t0, now - 10_000L), 4)
        }
        val first = CoinLife9603.observe9603("DMR9603", now)
        assertFalse("nothing known yet", first.read)
        assertTrue("a live buy waits for the stored trades", CoinLife9603.pending9603("DMR9603", 700.0, now + 500L))
        CoinLife9603.drain9603(now + 1_000L)
        assertEquals(1, asked)
        assertFalse(CoinLife9603.pending9603("DMR9603", 700.0, now + 1_500L))
        val seeded = CoinLife9603.observe9603("DMR9603", now + 2_000L)
        assertEquals(1.0 / 3.1, seeded.share, 1e-9)                 // its newest trade over its corroborated peak, its own unit
        assertTrue(seeded.peakAgeMin >= 600.0)
        assertTrue(seeded.pastPeak && seeded.seeded)
        CoinLife9603.observe9603("DMR9603", now + 3_000L); CoinLife9603.drain9603(now + 3_000L)
        assertEquals("seeded once", 1, asked)
        // stored trades that never answer hold a buy for 5 s and no longer
        CoinLife9603.seedSource9909 = { _ -> null }
        CoinLife9603.observe9603("slow9603", now)
        assertTrue(CoinLife9603.pending9603("slow9603", 300.0, now + 4_000L))
        assertFalse(CoinLife9603.pending9603("slow9603", 300.0, now + CoinLife9603.SEED_WAIT_MS_9603))
        // a coin under ten minutes old has no past to wait for
        CoinLife9603.observe9603("young9603", now)
        assertFalse(CoinLife9603.pending9603("young9603", 0.8, now))
    }

    @Test fun aTapeReaderLeftRunningIsStoppedByAResetSoTheNextCallerIsAloneWithTheQueue() {
        // 9603's full test run: a reader started by an earlier test took the coin the test above queues for itself.
        CoinLife9603.resetForTest9603(); CoinRecord9909.resetForTest9909()
        val source = CoinLife9603.seedSource9909
        val background = CoinLife9603.background9603
        try {
            val now = t0 + 700 * min
            val read = java.util.concurrent.CountDownLatch(1)
            val reads = java.util.concurrent.atomic.AtomicInteger(0)
            CoinLife9603.seedSource9909 = { _ -> reads.incrementAndGet(); read.countDown(); null }
            CoinLife9603.background9603 = true
            CoinLife9603.observe9603("first9604", now)
            assertTrue("the background reader reads the tape", read.await(5, java.util.concurrent.TimeUnit.SECONDS))
            CoinLife9603.resetForTest9603(); CoinRecord9909.resetForTest9909()
            CoinLife9603.background9603 = false
            val before = reads.get()
            CoinLife9603.observe9603("second9604", now)
            assertTrue(CoinLife9603.pending9603("second9604", 300.0, now + 500L))
            Thread.sleep(200L)
            assertEquals("no stopped reader takes the coin", before, reads.get())
            CoinLife9603.drain9603(now + 1_000L)
            assertEquals("the caller's own drain reads it once", before + 1, reads.get())
        } finally {
            CoinLife9603.seedSource9909 = source; CoinLife9603.background9603 = background; CoinLife9603.resetForTest9603(); CoinRecord9909.resetForTest9909()
        }
    }

    @Test fun theSeedReadTakesTheTwoBestSlotsAndInventsNone() {
        assertTrue(com.lifecyclebot.engine.truth.CoinLifeTape9603.TOP_SLOTS_SQL_9909.contains("GROUP BY t/5000 ORDER BY MAX(p) DESC LIMIT 2"))
        // one burst of trades: no second slot, so no peak (9603 stood the lowest of the burst in 5 s after the top)
        CoinRecord9909.resetForTest9909()
        try {
            assertEquals(3, CoinRecord9909.seed9909("burst9603", doubleArrayOf(9.0, 8.5, 8.0), longArrayOf(t0, t0 + 1_000L, t0 + 2_000L), 3, t0))
            assertFalse(CoinRecord9909.life9909("burst9603", t0 + min)!!.hasPeak)
        } finally { CoinRecord9909.resetForTest9909() }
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
        assertTrue(router.contains("CoinLife9603.observe9603(ts.mint, now)"))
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
