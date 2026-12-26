package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.SellProof9115
import com.lifecyclebot.network.SwapQuote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9115 — owner, 30 Nov 17:33: a buy or sell decision that cleared the checks is confirmed on chain within 5 s. Each
 * live leg keeps every execution step on its own clock and is judged against 5 s; a buy ticket already older than 5 s
 * when its call starts is released and decided again; the buy's sell-back proof runs beside the build.
 */
class Aate9115FiveSecondsTest {
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun leg(side: String, decided: Long, call: Long, send: Long, conf: Long) =
        ExecTrace9087.Leg9087(side, "M$side$decided", "S", "R", call, 1.0, 0L, decided, 0L).also {
            it.submitMs = send; it.confirmMs = conf
            // V5.0.9465 — segment timing needs a signature-bound send; the full decision budget is unchanged.
            it.confirmedSignature9278 = "fixture-$side-$decided-$send"; it.confirmedSubmitMs9465 = send
        }

    @Test fun eachStepIsKeptOnTheLegsOwnClock() {
        ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075()
        try {
            val m = "Path9115${"3".repeat(32)}"
            ExecTrace9087.buyStart9087(m, "P", "EXPRESS", 1.0, t0, t0, ticketAtMs9114 = t0 - 500L)
            ExecTrace9087.mark9115(m, "BUY", "TOKEN_MAP_OK", t0 + 400L)
            ExecTrace9087.mark9115(m, "BUY", "TOKEN_MAP_OK", t0 + 900L)          // a repeat is not a new step
            ExecTrace9087.mark9115(m, "BUY", "BUY_QUOTE_OK", t0 + 1_900L)
            ExecTrace9087.mark9115(m, "SELL", "SELL_TX_BUILT", t0 + 2_000L)      // another side's leg is not this one
            ExecTrace9087.onTx9087(m, "BUY", "SUBMIT_ATTEMPTED", "SENDER", t0 + 2_600L)
            ExecTrace9087.onTx9087(m, "BUY", "CONFIRMED", "SENDER", t0 + 3_800L)
            val l = ExecTrace9087.legFor9087(m, "BUY", t0 + 3_800L)!!
            assertEquals("TOKEN_MAP_OK+0.4s BUY_QUOTE_OK+1.9s", l.path9115)
            assertEquals("TOKEN_MAP_OK+0.4s BUY_QUOTE_OK+1.9s", ExecTrace9087.COLUMNS_9087.zip(ExecTrace9087.columns9087(l, 1.0)).toMap()["Exec Path"])
            assertTrue(ExecTrace9087.recentLines9087().first().contains("path{TOKEN_MAP_OK+0.4s BUY_QUOTE_OK+1.9s}"))
            assertTrue("persisted", JSONObject(l.json()).getString("path9115").startsWith("TOKEN_MAP_OK"))
            val capped = ExecTrace9087.Leg9087("BUY", "C", "C", "R", t0, 1.0, 0L, t0, 0L)
            repeat(40) { capped.mark9115("S$it", t0 + it) }
            assertEquals(ExecTrace9087.MAX_MARKS_9115, capped.path9115.split(' ').size)
        } finally { ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075() }
    }

    @Test fun everyLegIsJudgedAgainstFiveSeconds() {
        val legs = listOf(
            leg("BUY", t0, t0 + 300L, t0 + 1_500L, t0 + 3_000L),            // 3.0 s
            leg("BUY", t0, t0 + 200L, t0 + 4_000L, t0 + 9_000L),            // 9.0 s
            leg("BUY", t0, t0 + 100L, t0 + 1_000L, t0 + 2_000L),            // 2.0 s
            leg("SELL", t0, t0 + 800L, t0 + 3_000L, t0 + 4_000L),
            leg("BUY", 0L, t0, t0 + 1L, t0 + 2L),                           // no decision time: not judged
        )
        assertEquals("BUY{n=3 within5s=2 p50=3.0s p90=9.0s ticket->call=0.2s call->send=1.2s send->confirmed=1.5s firstSend->confirmed=1.5s}",
            ExecTrace9087.budget9115(legs, "BUY"))
        assertEquals("SELL{n=1 within5s=1 p50=4.0s p90=4.0s trigger->call=0.8s call->send=2.2s send->confirmed=1.0s firstSend->confirmed=1.0s}",
            ExecTrace9087.budget9115(legs, "SELL"))
        assertEquals("BUY{n=0}", ExecTrace9087.budget9115(emptyList(), "BUY"))
        assertEquals(5_000L, ExecTrace9087.BUDGET_MS_9115)
    }

    @Test fun theSellProofRunsBesideTheBuildAndIsScaledToTheFinalAmount() {
        SellProof9115.resetForTest9115()
        try {
            val q = SwapQuote(JSONObject(), outAmount = 900_000L, priceImpactPct = 0.0, inAmount = 1_000_000L)
            var asked = 0L
            SellProof9115.start9115("A", 1_000_000L, { raw -> asked = raw; q }, t0)
            val got = SellProof9115.take9115("A", 1_050_000L, t0 + 3_000L)
            assertNotNull(got); assertEquals(1_000_000L, asked)
            assertEquals("scaled to the final token amount", 945_000L, got!!.outAmount)
            assertEquals(1_050_000L, got.inAmount)
            assertNull("taken once", SellProof9115.take9115("A", 1_050_000L, t0 + 3_000L))
            SellProof9115.start9115("B", 1_000_000L, { q }, t0)
            assertNull("an amount moved past 10 % quotes again", SellProof9115.take9115("B", 1_200_000L, t0 + 1_000L))
            SellProof9115.start9115("C", 1_000_000L, { q }, t0)
            assertNull("a stale proof quotes again", SellProof9115.take9115("C", 1_000_000L, t0 + SellProof9115.FRESH_MS_9115 + 1L))
            SellProof9115.start9115("D", 1_000_000L, { throw RuntimeException("429") }, t0)
            assertNull("a failed prefetch quotes again", SellProof9115.take9115("D", 1_000_000L, t0 + 1_000L))
            assertTrue(SellProof9115.near9115(100L, 110L)); assertFalse(SellProof9115.near9115(100L, 111L)); assertFalse(SellProof9115.near9115(0L, 1L))
            assertTrue(SellProof9115.statusLine9115().contains("used=1"))
        } finally { SellProof9115.resetForTest9115() }
    }

    @Test fun anUnansweredProofIsRacedNotWaitedOn9738() {
        SellProof9115.resetForTest9115()
        try {
            val slow = SwapQuote(JSONObject(), outAmount = 900_000L, priceImpactPct = 0.0, inAmount = 1_000_000L)
            val quick = SwapQuote(JSONObject(), outAmount = 880_000L, priceImpactPct = 0.0, inAmount = 1_000_000L)
            val now = System.currentTimeMillis()
            // the prefetched quote is still in flight (2 s): the second quote answers first and is the proof
            SellProof9115.start9115("A", 1_000_000L, { Thread.sleep(2_000L); slow }, now)
            val began = System.nanoTime()
            val got = SellProof9115.takeOrQuote9738("A", 1_000_000L, { quick }, now + 500L)
            val tookMs = (System.nanoTime() - began) / 1_000_000L
            assertEquals(880_000L, got.outAmount)
            assertTrue("no 1.5 s wait before the second quote: $tookMs ms", tookMs < 1_000L)
            // an answered prefetch is used and no second quote is asked
            SellProof9115.start9115("B", 1_000_000L, { slow }, now)
            Thread.sleep(100L)
            var asked = 0
            assertEquals(945_000L, SellProof9115.takeOrQuote9738("B", 1_050_000L, { asked++; quick }, now + 500L).outAmount)
            assertEquals(0, asked)
            // no prefetch, a stale one or a moved amount: quoted now, exactly as before
            assertEquals(880_000L, SellProof9115.takeOrQuote9738("C", 1_000_000L, { quick }, now).outAmount)
            SellProof9115.start9115("D", 1_000_000L, { slow }, now)
            assertEquals(880_000L, SellProof9115.takeOrQuote9738("D", 1_200_000L, { quick }, now + 500L).outAmount)
            // a failed second quote does not lose the first one's answer
            SellProof9115.start9115("E", 1_000_000L, { Thread.sleep(300L); slow }, now)
            assertEquals(900_000L, SellProof9115.takeOrQuote9738("E", 1_000_000L, { throw RuntimeException("429") }, now + 100L).outAmount)
            // neither answers: the caller sees a failure and refuses the buy as unproven (BuyRouteSafety8522.requireSellable8736)
            SellProof9115.start9115("F", 1_000_000L, { Thread.sleep(200L); throw RuntimeException("429") }, now)
            try { SellProof9115.takeOrQuote9738("F", 1_000_000L, { throw RuntimeException("429") }, now + 50L); org.junit.Assert.fail("must not invent a proof") }
            catch (_: IllegalStateException) {}
        } finally { SellProof9115.resetForTest9115() }
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        // superseded by V5.0.9127 — a ticket that waited is timed from its latest clearance and is never refused for its age
        assertTrue(ex.contains("val decisionAgeMs = nowLease - (sealedIntent7835?.createdAt?.takeIf { it in 1L..nowLease } ?: execCtx.createdAtMs)"))
        assertTrue(ex.contains("if (staleContext9127(nowLease, sealedIntent7835?.createdAt ?: 0L, execCtx.createdAtMs, attemptId)) {"))
        assertTrue(ex.contains("return nowMs - contextAtMs > 15_000L"))
        assertFalse(ex.contains("ExecutableOpenGate.releaseFailedBuy8475(si.attemptId, ts.mint, \"TICKET_OLDER_THAN_5S_9115\")"))
        assertTrue(ex.contains("ExecTrace9087.mark9115(ts.mint, \"BUY\", stage)"))
        assertTrue(ex.contains("SellProof9115.start9115(ts.mint, jq7325?.outAmount ?: 0L, { raw -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) })"))
        // superseded by V5.0.9738 — an unanswered prefetch is raced against a new quote, not waited on and then re-asked
        assertTrue(ex.contains("SellProof9115.takeOrQuote9738(ts.mint, raw, { r -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, r, 1_500) })"))
        assertTrue(src("engine/LiveTradeLogStore.kt").contains("ExecTrace9087.mark9115(mint, side, phase.name)"))
        val tp = src("engine/TradePath9074.kt")
        assertTrue(tp.contains("ExecTrace9087.line9115()") && tp.contains("ExecTrace9087.budgetMissed9115(side9115)"))
    }
}
