package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * V5.0.9607 (R177) — owner, 18 Dec 00:38: "I cant keep buying highs", "all lanes should be trying to buy into a green chart
 * as a priority"; and his 00:33 report (5.0.9606), where every SELL row and every BUY row from before the 00:10 restart
 * printed "?" for its entry, cost, proceeds and fees.
 * The chart cases are his own buys of 17 and 18 Dec by shape: Pablo (9TKhP1) bought on its first print with no chart,
 * ALTSZN and 7JmUG1 bought below their previous bar, 62d38G bought flat at its own high, DCzzug and APKu58 bought rising.
 * The row cases are QI (8TiMkg, a saved buy and sale) and ALTSZN (CcLd8H, a sale with no saved buy).
 */
class Aate9607GreenChartAndSavedRowsTest {
    private val now = 1_797_520_000_000L
    private val s = 1_000L

    @Test fun greenIsUpOverTheLastMinuteAndNotBelowFiveMinutesAgo() {
        // DCzzug / APKu58 shape: rising on both reads
        val rising = ChartDirection9607.read9607(listOf(now - 300 * s to 1.00, now - 60 * s to 1.05), 1.08, now)
        assertEquals(ChartDirection9607.State9607.GREEN, rising.state)
        assertEquals(2.857, rising.shortPct, 0.01); assertEquals(8.0, rising.longPct, 0.01)
        // ALTSZN / 7JmUG1 shape: below the previous bar and below five minutes ago
        val falling = ChartDirection9607.read9607(listOf(now - 300 * s to 1.10, now - 60 * s to 1.05), 1.00, now)
        assertEquals(ChartDirection9607.State9607.RED, falling.state)
        // a one-minute bounce inside a five-minute fall is not green, and not red either
        val bounce = ChartDirection9607.read9607(listOf(now - 300 * s to 1.20, now - 60 * s to 1.00), 1.02, now)
        assertEquals(ChartDirection9607.State9607.MIXED, bounce.state)
        // 62d38G shape: flat
        val flat = ChartDirection9607.read9607(listOf(now - 300 * s to 1.00, now - 60 * s to 1.00), 1.004, now)
        assertEquals(ChartDirection9607.State9607.MIXED, flat.state)
        // a dip of the last minute on a coin still up on five minutes is a pullback, not a red chart
        val pullback = ChartDirection9607.read9607(listOf(now - 300 * s to 1.00, now - 60 * s to 1.30), 1.25, now)
        assertEquals(ChartDirection9607.State9607.MIXED, pullback.state)
        // marks arrive in any order
        val reversed = ChartDirection9607.read9607(listOf(now - 60 * s to 1.05, now - 300 * s to 1.00), 1.08, now)
        assertEquals(ChartDirection9607.State9607.GREEN, reversed.state)
        assertEquals(1.0, ChartDirection9607.MOVE_PCT_9607, 0.0)
        assertEquals(60_000L, ChartDirection9607.SHORT_MS_9607); assertEquals(300_000L, ChartDirection9607.LONG_MS_9607)
    }

    @Test fun aCoinWithNoChartIsUnreadAndAnOldMarkIsNotAChart() {
        // Pablo: heard and bought 1.2 s apart, one print
        assertEquals(ChartDirection9607.State9607.UNREAD, ChartDirection9607.read9607(emptyList(), 1.0, now).state)
        assertEquals(ChartDirection9607.State9607.UNREAD, ChartDirection9607.read9607(listOf(now - 1_200L to 1.0), 1.0, now).state)
        // a coin watched for 40 s is read against its first mark
        val young = ChartDirection9607.read9607(listOf(now - 40 * s to 1.00, now - 5 * s to 1.03), 1.05, now)
        assertEquals(ChartDirection9607.State9607.GREEN, young.state)
        // one mark from ten minutes ago and nothing since: no reference for the last minute
        assertEquals(ChartDirection9607.State9607.UNREAD, ChartDirection9607.read9607(listOf(now - 600 * s to 1.0), 1.5, now).state)
        // unusable prices and marks from the future are not marks
        assertEquals(ChartDirection9607.State9607.UNREAD,
            ChartDirection9607.read9607(listOf(now - 60 * s to 0.0, now - 90 * s to Double.NaN, now + 5 * s to 1.0), 1.0, now).state)
        assertEquals(ChartDirection9607.State9607.UNREAD, ChartDirection9607.read9607(listOf(now - 60 * s to 1.0), Double.NaN, now).state)
        assertEquals(30_000L, ChartDirection9607.MIN_SPAN_MS_9607)
    }

    @Test fun aBuyWaitsOnRedAndStalledAtItsHighOnlyOnARealRead() {
        // 9609: a wait needs the coin's own trade history (3+ prints, the newest within 60 s); the shapes are unchanged
        fun real(state: ChartDirection9607.State9607, sPct: Double, lPct: Double) =
            ChartDirection9607.Read9607(state, sPct, lPct, 60_000L, 12, ChartDirection9607.TAPE_SOURCE_9609, 2_000L)
        val green = real(ChartDirection9607.State9607.GREEN, 2.9, 8.0)
        val red = real(ChartDirection9607.State9607.RED, -4.8, -9.1)
        val flat = real(ChartDirection9607.State9607.MIXED, 0.4, 0.4)
        assertTrue(green.real && red.real && flat.real)
        assertEquals(ChartDirection9607.RED_REASON_9607, ChartDirection9607.wait9607(red, 0.60))
        assertEquals("ALTSZN's shape waits wherever it is in its range", ChartDirection9607.RED_REASON_9607, ChartDirection9607.wait9607(red, Double.NaN))
        assertEquals("62d38G: flat at its own high", ChartDirection9607.HIGH_REASON_9607, ChartDirection9607.wait9607(flat, 0.98))
        assertNull("DCzzug: at its high and rising is bought", ChartDirection9607.wait9607(green, 1.0))
        assertNull("flat under its high is left to the lane", ChartDirection9607.wait9607(flat, 0.80))
        assertNull("an unread high does not make a flat chart wait", ChartDirection9607.wait9607(flat, Double.NaN))
        // the polled candles (the only source 9607 had) never make a buy wait: 8hc8um, Cq7vDL
        val polledRed = ChartDirection9607.read9607(listOf(now - 300 * s to 1.10, now - 60 * s to 1.05), 1.00, now)
        val polledFlat = ChartDirection9607.read9607(listOf(now - 300 * s to 1.00, now - 60 * s to 1.00), 1.004, now)
        assertEquals(ChartDirection9607.State9607.RED, polledRed.state); assertFalse(polledRed.real)
        assertNull(ChartDirection9607.wait9607(polledRed, 0.60)); assertNull(ChartDirection9607.wait9607(polledFlat, 1.0))
        // Pablo / CT1ZRn / 4kFXFn / CdsnnU: no chart is a missing reading and never a refusal
        val unread = ChartDirection9607.read9607(emptyList(), 1.0, now)
        assertNull(ChartDirection9607.wait9607(unread, 1.0)); assertNull(ChartDirection9607.wait9607(unread, Double.NaN))
        assertEquals(0.97, ChartDirection9607.HIGH_SHARE_9607, 0.0)
        for (r in listOf(ChartDirection9607.RED_REASON_9607, ChartDirection9607.HIGH_REASON_9607))
            assertTrue(r, r.startsWith(ChartDirection9607.REASON_9607 + "_"))
    }

    @Test fun aLiveBuyOfAnyLaneHasTheSameDecisionWithOrWithoutTheChartReading() {
        fun cand(live: Boolean, lane: String, wait: String?) = CandidateAdmission8136.Candidate8136(
            mint = "chart-9607", lane = lane, selectedSetup = null, priceAgeMs = 500L, expectedGrossPct = 40.0, costPct = 5.0,
            live = live, stage = "MID_ACCUMULATION", chartWait9607 = wait, chartRead9607 = "RED 60s=-4.8% 5m=-9.1% high=0.71")
        for (lane in listOf("CORE", "PROJECT_SNIPER", "QUALITY", "EXPRESS", "MOONSHOT", "CASHGEN", "SHITCOIN", "DIP_HUNTER")) {
            // V5.0.9884 — the admission is handed what the read binds; colour binds nothing, seen or not
            val d = CandidateAdmission8136.decide8136(cand(true, lane, ChartDirection9607.executionWait9884(ChartDirection9607.RED_REASON_9607, 0.71, true)))
            val noChart = CandidateAdmission8136.decide8136(cand(true, lane, null))
            assertEquals(lane, noChart.terminal, d.terminal)
            assertEquals(lane, noChart.reason, d.reason)
        }
        assertFalse("paper keeps its own record", CandidateAdmission8136.decide8136(cand(false, "CORE", ChartDirection9607.RED_REASON_9607)).reason
            .orEmpty().startsWith(ChartDirection9607.REASON_9607))
        assertFalse(CandidateAdmission8136.decide8136(cand(true, "CORE", null)).reason.orEmpty().startsWith(ChartDirection9607.REASON_9607))
        val dir = "src/main/kotlin/com/lifecyclebot/engine/truth"
        val auth = File("$dir/LaneAuthority8577.kt").readText()
        assertTrue("binding, never advisory", auth.contains("\"CHART_NOT_GREEN_9607\",\n        \"SAFETY_REFUSED\", \"STRUCTURAL_RISK\","))
        assertTrue("a model pick is still stopped by it", com.lifecyclebot.engine.truth.LaneAuthority8577.binding8577(ChartDirection9607.RED_REASON_9607))
        assertFalse(com.lifecyclebot.engine.truth.LaneAuthority8577.pickAdvisory9022(ChartDirection9607.RED_REASON_9607))
        assertTrue(File("$dir/PaperMirror8757.kt").readText().contains("\"CHART_NOT_GREEN_9607\",   // V5.0.9607"))
        assertTrue(File("$dir/PerTokenRank9144.kt").readText().contains("\"CHART_NOT_GREEN_9607\",   // V5.0.9607 — a rank never overrides the coin's own chart read"))
        // R20 (the launch door, owner 5 Dec) is not changed: the wait is advisory for a launch that passes
        val launch = File("$dir/LaunchEdge9275.kt").readText()
        assertTrue(launch.substringAfter("private val LAUNCH_ADVISORIES_9278 = listOf(").substringBefore("\n    )").contains("ChartDirection9607.HIGH_REASON_9607"))   // superseded by V5.0.9727 — only the stall at the high; a falling chart binds
        assertFalse(launch.substringAfter("private val NEVER_9277 = listOf(").substringBefore("\n    )").contains("CHART_NOT_GREEN"))
        val adm = File("$dir/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("if (c.live && chartWait9882 != null) {"))
        assertTrue("read for every lane, live only", adm.contains("val chart9607 = if (live8290) (try { ChartDirection9607.liveWait9607(ts, lane, nowMs) }"))
        assertTrue(adm.contains("chartWait9607 = chart9607?.wait,"))   // superseded by V5.0.9762 — the reading is recorded; only the launch probation waits
        assertTrue(adm.contains("chartRead9607 = chart9607?.compact.orEmpty(),"))
        assertFalse(adm.contains("ChartDirection9607.lastCompact9607(ts.mint, nowMs)"))
    }

    private val qi = "QI9607${"1".repeat(34)}"
    private fun buy(at: Long, mint: String, pid: String, key: String, cost: Double, fee: Double, qty: Long, px: Double, mode: String = "live") =
        EconomicEventSchema6464.Buy(atMs = at, mode = mode, positionId = pid, mint = mint, symbol = "X", idempotencyKey = key,
            executedCostSol = cost, entryFeesSol = fee, filledQty = BigInteger.valueOf(qty), fillPrice = px)
    private fun sell(at: Long, mint: String, pid: String, sig: String, partial: Boolean, basis: Double, gross: Double, fee: Double) =
        EconomicEventSchema6464.Sell(atMs = at, mode = "live", positionId = pid, mint = mint, symbol = "X", idempotencyKey = "sell:$sig",
            partial = partial, soldQty = BigInteger.ONE, allocatedCostBasisSol = basis, grossProceedsSol = gross, exitFeesSol = fee,
            netProceedsSol = gross - fee, realizedPnlSol = gross - fee - basis, realizedReturnPct = 0.0,
            remainingQty = BigInteger.ZERO, remainingCostBasisSol = 0.0, confirmedSignature8422 = sig)
    private fun leg(side: String, mint: String, call: Long, px: Double, confirm: Long, sig: String) =
        ExecTrace9087.Leg9087(side, mint, "X", "R", call, px, 0L, call, 0L).also { it.confirmMs = confirm; it.confirmedSignature9278 = sig }

    @Test fun aRowReadsItsSavedBuyAndSaleSoARestartCannotBlankIt() {
        // QI (8TiMkg), 17 Dec: 0.015881 SOL in (0.000283 of it fees), 0.014405 SOL back
        val events = listOf<EconomicEventSchema6464.Event>(
            buy(now - 900 * s, qi, "pos-old", "buy:old", 0.02, 0.0003, 900_000L, 0.00031),          // an earlier, closed trade of the same coin
            buy(now, qi, "pos-qi", "buy:SIGBUY", 0.015598, 0.000283, 1_000_000L, 0.0002739),
            sell(now + 600 * s, qi, "pos-qi", "SIGSELL", false, 0.015881, 0.014405, 0.0),
            buy(now, "other", "pos-x", "buy:other", 0.5, 0.0, 5L, 9.0))
        val bought = ExecTrace9087.buyMoney9607(leg("BUY", qi, now - 3 * s, 0.0002701, now - 1 * s, "SIGBUY"), events)
        assertNotNull(bought)
        assertEquals(0.0002739, bought!!.entryPriceUsd, 1e-12)
        assertEquals("the SOL in is the cost with its fee", 0.015881, bought.entryCostSol, 1e-9)
        assertEquals(ExecTrace9087.SAVED_EVENT_SOURCE_9607, bought.entryPriceSource)
        // no signature on the leg: the buy of the coin booked nearest its confirmation, inside three minutes
        assertEquals(0.0002739, ExecTrace9087.buyMoney9607(leg("BUY", qi, now - 3 * s, 0.0002701, now + 20 * s, ""), events)!!.entryPriceUsd, 1e-12)
        assertNull("a buy four minutes from every saved one is not joined", ExecTrace9087.buyMoney9607(leg("BUY", qi, now, 0.00027, now + 240 * s, ""), events))
        assertNull("an unconfirmed buy has no fill", ExecTrace9087.buyMoney9607(leg("BUY", qi, now, 0.00027, 0L, "SIGBUY"), events))

        val sold = ExecTrace9087.sellMoney9607(leg("SELL", qi, now + 598 * s, 0.0002685, now + 600 * s, "SIGSELL"), events)
        assertNotNull(sold)
        assertEquals("the entry is its own position's buy, not the older trade's", 0.0002739, sold!!.entryPriceUsd, 1e-12)
        assertEquals(0.015881, sold.entryCostSol, 1e-9); assertEquals(0.014405, sold.realizedProceedsSol, 1e-9)
        assertEquals(0.000283, sold.feesSol, 1e-9); assertTrue(sold.closed)
        val row = ExecTrace9087.sellPrice9604(leg("SELL", qi, now + 598 * s, 0.0002685, now + 600 * s, "SIGSELL"), sold.entryPriceUsd,
            sold.entryPriceSource, sold.entryCostSol, sold.realizedProceedsSol, sold.feesSol, sold.closed)
        assertTrue(row, row.contains("entry=0.0002739(SAVED_BUY_EVENT_6464) trigger=0.0002685 triggerVsEntry=-1.97%"))
        assertTrue(row, row.contains("costSol=0.0159 proceedsSol=0.0144 feesSol=0.0003 closed proceedsVsCost=-9.29%"))
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", "never-sold", now, 1.0, now, "SIGSELL"), events))
        assertNull(ExecTrace9087.sellMoney9607(leg("BUY", qi, now, 1.0, now, "SIGSELL"), events))
    }

    @Test fun aSaleWithNoSavedBuyKeepsItsCostAndSaysItsEntryIsUnknownAndAPartSaleIsNotAClose() {
        // ALTSZN (CcLd8H), 17 Dec: NO_BUY_RECEIPT. The sale is saved, its buy is not.
        val alt = "ALTSZN9607${"1".repeat(30)}"
        val events = listOf<EconomicEventSchema6464.Event>(sell(now, alt, "pos-alt", "SIGALT", false, 0.0160, 0.01446, 0.0))
        val sold = ExecTrace9087.sellMoney9607(leg("SELL", alt, now - 2 * s, 0.001477, now, "SIGALT"), events)!!
        assertTrue("no saved buy: the entry price is unknown, never a guess", sold.entryPriceUsd.isNaN())
        assertEquals(ExecTrace9087.NO_BUY_EVENT_SOURCE_9607, sold.entryPriceSource)
        assertEquals(0.0160, sold.entryCostSol, 1e-9); assertEquals(0.01446, sold.realizedProceedsSol, 1e-9); assertTrue(sold.closed)
        // two buys and a part sale: the entry is weighted by tokens, the cost is both buys, and the position is still open
        val m = "PART9607${"1".repeat(32)}"
        val part = listOf<EconomicEventSchema6464.Event>(
            buy(now, m, "pos-p", "buy:A", 0.010, 0.0002, 1_000L, 0.0010),
            buy(now + 10 * s, m, "pos-p", "buy:B", 0.030, 0.0002, 2_000L, 0.0016),
            sell(now + 60 * s, m, "pos-p", "SIGP1", true, 0.0101, 0.012, 0.0001),
            sell(now + 90 * s, m, "pos-p", "SIGP2", false, 0.0303, 0.031, 0.0001))
        val first = ExecTrace9087.sellMoney9607(leg("SELL", m, now + 59 * s, 0.0015, now + 60 * s, "SIGP1"), part)!!
        assertEquals(0.0014, first.entryPriceUsd, 1e-12); assertEquals(0.0404, first.entryCostSol, 1e-9)
        assertEquals("only the sales up to this one", 0.012, first.realizedProceedsSol, 1e-9); assertFalse(first.closed)
        val last = ExecTrace9087.sellMoney9607(leg("SELL", m, now + 89 * s, 0.0015, now + 90 * s, "SIGP2"), part)!!
        assertEquals(0.043, last.realizedProceedsSol, 1e-9); assertEquals(0.0006, last.feesSol, 1e-9); assertTrue(last.closed)
    }

    @Test fun aSellRowCarriesTheEntryItsStopReadAndABuyRowCarriesItsChart() {
        // an 8 % stop that fires 0.3 % under the decision price was not measuring against the decision price: the row now says what it read
        val sellLeg = leg("SELL", qi, now, 0.001472, now + 2 * s, "S")
        sellLeg.stopBasis9607 = 0.0016; sellLeg.stopBasisSource9607 = "DEXSCREENER_PAIR_POLL"
        sellLeg.ledgerEntry9607 = 0.001482; sellLeg.ledgerEntrySource9607 = "LIVE_PROOF"
        val basis = ExecTrace9087.stopBasis9607(sellLeg)
        assertEquals(" stopBasis9607{stopEntry=0.0016(DEXSCREENER_PAIR_POLL) triggerVsStopEntry=-8.00% ledgerEntry=0.001482(LIVE_PROOF)}", basis)
        val kept = ExecTrace9087.readLeg9311(org.json.JSONObject(sellLeg.json()))
        assertEquals("kept across a restart", basis, ExecTrace9087.stopBasis9607(kept))
        val unread = ExecTrace9087.stopBasis9607(leg("SELL", qi, now, 0.001472, now + 2 * s, "S"))
        assertTrue("not read is a question mark, never a zero", unread.contains("stopEntry=? triggerVsStopEntry=? ledgerEntry=?"))
        assertEquals("", ExecTrace9087.stopBasis9607(leg("BUY", qi, now, 0.001472, now + 2 * s, "S")))

        val buyLeg = leg("BUY", qi, now, 0.0002701, now + 2 * s, "B")
        assertTrue(ExecTrace9087.buyPrice9603(buyLeg, 0.0002739).endsWith(" chart9607{not recorded}"))
        buyLeg.chart9607 = "GREEN 60s=+2.9% 5m=+8.0% high=1.00 read 0.4s before the call"
        assertTrue(ExecTrace9087.buyPrice9603(buyLeg, 0.0002739).endsWith(" chart9607{GREEN 60s=+2.9% 5m=+8.0% high=1.00 read 0.4s before the call}"))
        assertTrue(ExecTrace9087.readLeg9311(org.json.JSONObject(buyLeg.json())).chart9607.startsWith("GREEN 60s=+2.9%"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText()
        assertTrue("the rows read the saved trades first", src.contains("try { EconomicEventSchema6464.snapshot().filter { it.mode.equals(\"live\", ignoreCase = true) } }"))
        assertTrue("the stop's entry is stamped at the sell call", src.contains("stampStopBasis9607(it)   // V5.0.9607"))
    }

    @Test fun aFailedBuyRowCarriesTheGatesOwnFiguresAndAWaitedCoinIsGradedByItsPriceSince() {
        // XMAS PEPE (DrubtcE3Yo), 18 Dec: refused three times on the LP lock; the row printed the safety report's unread -1.0
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(gate.contains("fun lastBlockDetail9607(mint: String, reason: String, atMs: Long): String? ="))
        assertTrue(gate.contains("lastBlock9607[ts.mint] = Triple(System.currentTimeMillis(), reason, detail.take(220))"))
        val lease = File("src/main/kotlin/com/lifecyclebot/engine/ExecutionAttemptLease.kt").readText()
        assertTrue(lease.contains("PreTradeHardGate.lastBlockDetail9607(mint, reason, atMs)"))
        val line = ChartDirection9607.waitedLine9609("DrubtcE3YoXMASPEPE", "EXPRESS", 3L, 1L, "RED 60s=-4.8% 5m=-9.1% tape=14",
            "MIXED 60s=+0.2% 5m=-3.0% tape=20", 0.0010, 12.0, 0.0008)
        assertTrue(line, line.contains("Drubtc EXPRESS") && line.contains(" RED x3 STALLED_AT_HIGH x1 first 12 min ago at [RED 60s=-4.8% 5m=-9.1% tape=14] latest [MIXED 60s=+0.2% 5m=-3.0% tape=20]; price since -20.0%"))
        assertTrue("a coin no longer priced is a question mark", ChartDirection9607.waitedLine9609("m", "CORE", 0L, 1L,
            "MIXED 60s=+0.2% 5m=+0.1% tape=5", "MIXED 60s=+0.2% 5m=+0.1% tape=5", 0.0010, 2.0, Double.NaN).endsWith("price since ?"))
        ChartDirection9607.resetForTest9607()
        val section = ChartDirection9607.section(now)
        assertTrue(section, section.contains("CHART DIRECTION (§9607, R177 as rewritten in 9609)") && section.contains("reads=0 green=0 source{tape=0 polled=0 unread=0} waits{-} heldAfterClear=0 coinsWaited=0"))
        val report = File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(report.contains("com.lifecyclebot.engine.truth.ChartDirection9607.section()"))
    }
}
