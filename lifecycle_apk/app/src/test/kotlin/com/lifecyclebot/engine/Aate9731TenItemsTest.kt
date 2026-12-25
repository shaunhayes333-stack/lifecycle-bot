package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CurveCustody8881
import com.lifecyclebot.engine.truth.EntryHydrationWake9641
import com.lifecyclebot.engine.truth.IntakePark9405
import com.lifecyclebot.engine.truth.LiveSizeTarget8094
import com.lifecyclebot.engine.truth.NetEdge8030
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379
import com.lifecyclebot.engine.truth.RefusalAnchor9131
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9731 — ten items of the mandatory repair register, each on the coin of the 25 December phone report (5.0.9729) that showed
 * it: R031 2PqvVK, R033 GFG1Zo, R020 4x5Z3n, R036 Depxqk, R024 6zFVNS (unboxfi), R022 DqCGfY, R011 78jVSG, R021, R019, R025.
 */
class Aate9731TenItemsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun ticket(mint: String, attempt: String, lane: String, size: Double, version: Long) = ExecutableOpenGate.ExecutionIntent(
        attemptId = attempt, candidateId = "c", candidateVersion = version, mint = mint, mode = "LIVE", canonicalLane = lane,
        fdgVerdict = "BUY", fdgAllowed = true, authorityVersion = version, resolvedSize = size, createdAt = System.currentTimeMillis(), symbol = "TEST")
    private fun size(mint: String, sol: Double, wallet: Double, cap: Double, attempt: String) =
        WalletCapacitySeal7868.executionRefusal(mint, sol, wallet, cap, 0.0, attemptId8198 = attempt)

    // ── R031 ──
    @Test fun r031_2PqvVK_the_second_lane_keeps_its_own_seal() {
        val m = "2PqvVK9731a"; val b = WalletCapacitySeal7868
        // two lanes seal the coin before either ticket is made; the later one took the only seal
        b.record(m, 0.0381, 0.15, 0.0, candidateVersion = 1L, lane = "MOONSHOT")
        b.record(m, 0.0350, 0.15, 0.0, candidateVersion = 1L, lane = "SHITCOIN")
        b.bindAttempt8198(ticket(m, "A1", "MOONSHOT", 0.0381, 1L))
        b.bindAttempt8198(ticket(m, "A2", "SHITCOIN", 0.0350, 1L))
        assertNull("sized at the balance stake, over the plain 18 % share", size(m, 0.0381, 0.15, 0.027, "A1"))
        assertNull(size(m, 0.0350, 0.15, 0.027, "A2"))
    }

    @Test fun r031_the_guards_on_the_wallet_still_refuse() {
        val m = "2PqvVK9731b"; val b = WalletCapacitySeal7868
        b.record(m, 0.0381, 0.15, 0.0, candidateVersion = 1L, lane = "MOONSHOT")
        b.bindAttempt8198(ticket(m, "B1", "MOONSHOT", 0.0381, 1L))
        assertEquals("a ticket never sealed", "SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835", size(m, 0.0381, 0.15, 0.027, "NEVER"))
        assertEquals("another size", "SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835", size(m, 0.0500, 0.15, 0.027, "B1"))
        assertEquals("the wallet shrank by a third", "SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868", size(m, 0.0381, 0.10, 0.018, "B1"))
        assertNull("a size that was not this decision's is not bound", b.sealOf9731(m, "B2").also {
            b.bindAttempt8198(ticket(m, "B2", "MOONSHOT", 0.0600, 1L)) })
        assertNull(b.sealOf9731(m, "B2"))
    }

    @Test fun r031_another_lanes_share_does_not_erase_this_tickets() {
        val t = LiveSizeTarget8094
        t.recordCeiling8094("2PqvVK9731c", 0.30, sealedSol = 0.0381, nowMs = 1_000L)
        t.recordCeiling8094("2PqvVK9731c", 0.22, sealedSol = 0.0350, nowMs = 1_100L)
        assertEquals(0.30, t.walletShareFor8094("2PqvVK9731c", 0.0381, 0.18, nowMs = 2_000L), 1e-12)
        assertEquals(0.22, t.walletShareFor8094("2PqvVK9731c", 0.0350, 0.18, nowMs = 2_000L), 1e-12)
        assertEquals("a size nobody sealed", 0.18, t.walletShareFor8094("2PqvVK9731c", 0.0500, 0.18, nowMs = 2_000L), 1e-12)
        assertEquals("an old seal", 0.18, t.walletShareFor8094("2PqvVK9731c", 0.0381, 0.18, nowMs = 1_000L + 11 * 60_000L), 1e-12)
    }

    @Test fun r031_a_wallet_size_ending_is_not_a_failed_coin() {
        assertTrue(ExecutionAttemptLease.walletSizeEnding9731("SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835"))
        assertFalse("a route failure keeps its backoff", ExecutionAttemptLease.walletSizeEnding9731("BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE"))
        assertFalse("so does a depth refusal", ExecutionAttemptLease.walletSizeEnding9731("SEALED_SIZE_EXCEEDS_CURRENT_DEPTH_CAP_7835"))
        assertTrue("bounded", src("engine/ExecutionAttemptLease.kt").contains("walletSizeEnding9731(reason) && staleRoom9592(mint, n)"))
    }

    // ── R033, R025 ──
    @Test fun r033_GFG1Zo_nobody_seen_holding_is_no_reading() {
        assertFalse("0.0 % beside ten wallets with 54.1 %", PreTradeHardGate.tapeSawHolder9731(0.0))
        assertFalse(PreTradeHardGate.tapeSawHolder9731(Double.NaN))
        assertTrue(PreTradeHardGate.tapeSawHolder9731(0.2))
        assertEquals("a known wallet: the 50 % line", null, PreTradeHardGate.holderBlock9019(43.0, 0.0))
        assertEquals("an unread wallet: the 35 % line", "TOP_HOLDER_CONCENTRATION", PreTradeHardGate.holderBlock9019(43.0, Double.NaN))
        val g = src("engine/PreTradeHardGate.kt")
        assertTrue(g.contains("?.takeIf { tapeSawHolder9731(it.top1Pct) }"))
        assertTrue("the learners are not fed it either", src("engine/truth/LearnerColumns8798.kt").contains("PreTradeHardGate.tapeSawHolder9731(fa.top1Pct)"))
        assertTrue(src("engine/truth/AdmissionRunnerTrace8144.kt").contains("holderProof8960(ts, ts.safety, now).adversePct"))
    }

    // ── R020 ──
    @Test fun r020_4x5Z3n_bounds_on_one_side_of_every_line_decide() {
        val h = OnChainHolderConcentration7379
        fun v(pct: Double, upper: Double) = OnChainHolderConcentration7379.Verdict8418(pct, false, 14, 1, 0, 1, Double.NaN, upper)
        assertEquals(36.9, h.decisive8418(v(36.5, 36.9))!!, 1e-9)
        assertNull("30 to 40 % straddles 35", h.decisive8418(v(30.0, 40.0)))
        assertNull("45 to 55 % straddles 50", h.decisive8418(v(45.0, 55.0)))
        assertNull("the line itself refuses, so 34.9 to 35.0 straddles it", h.decisive8418(v(34.9, 35.0)))
        assertNull("no ceiling", h.decisive8418(v(36.5, Double.NaN)))
        assertEquals("over both lines", 60.0, h.decisive8418(v(52.0, 60.0))!!, 1e-9)
    }

    // ── R036 ──
    @Test fun r036_Depxqk_a_proven_bank_passes_the_estimate() {
        val door = src("engine/truth/NetEdge8030.kt").substringAfter("fun exitRefusal8030(")
        val pass = door.indexOf("if (partial && com.lifecyclebot.engine.RunnerBank9499.bank(reason)) return false")
        assertTrue(pass in 1 until door.indexOf("val roundTrip = "))
        val ex = src("engine/Executor.kt").substringAfter("private fun requestPartialSellWithDelivery8527(")
        assertTrue("proven net on this request first", ex.indexOf("RunnerBank9499.valid(ts, reason, sellPercentage)") in 1 until ex.indexOf("NetEdge8030.exitRefusal8030("))
        assertFalse("only the bank", RunnerBank9499.bank("COINEXIT_9452_TAKE_PROFIT_25"))
    }

    // ── R024 ──
    @Test fun r024_unboxfi_a_launch_curve_waits_for_its_custody_read() {
        val c = CurveCustody8881; val pool = "BA4Q2zqZaWke9Krsi4w3iQ2MzeiDUevn8JmzyHxETMbM"
        assertTrue(c.canStillProve9731(pool, "dbcij3LWUppWqq96dh6gJWwBifmcGfLSB5D4DuSMaqN"))
        assertFalse("a program no reader proves", c.canStillProve9731(pool, "fUSioN9YKKSa3CUC2YUc4tPkHJ5Y6XW1yz8y6F7qWz9"))
        assertFalse(c.canStillProve9731("", CurveCustody8881.DBC_PROGRAM_8881))
        val l = src("engine/LiquidityOwnership8522.kt")
        assertTrue(l.indexOf("canStillProve9731(selectedPoolAddress, unsupported, nowMs)) return r") in 1 until l.indexOf("return Result(Status.BLOCKED, \"LP_UNREADABLE_FOR_POOL\""))
        assertTrue("still asked on every unproven look", src("engine/PreTradeHardGate.kt").contains("CurveCustody8881.request8881(mint, selectedPool8522, now)"))
        assertTrue("a read that says no is an answer", src("engine/truth/CurveCustody8881.kt").substringAfter("vaultRefused.incrementAndGet(); custody.remove(mint)").trimStart().startsWith("notCurve[pool]"))
    }

    // ── R022 ──
    private fun bar(s: Long, low: Double, close: Double) = Candle(1797699096000L + s * 1000L, close, 0.0, 0.0, 0.0, highUsd = close, lowUsd = low)
    @Test fun r022_DqCGfY_a_dust_print_is_not_the_low() {
        val chart = listOf(bar(0, 0.81254, 0.81254), bar(1, 0.73897, 0.83161), bar(2, 0.79468, 0.83101), bar(61, 0.014532, 0.014532),
            bar(155, 0.46144, 0.46144), bar(156, 0.60366, 0.60366), bar(159, 0.74774, 0.74774), bar(161, 0.73226, 0.73226))
        assertEquals(0.46144, NetEdge8030.standingLow9731(chart), 1e-9)
        assertEquals("order does not matter", 0.46144, NetEdge8030.standingLow9731(chart.reversed()), 1e-9)
        val dumped = chart.take(3) + listOf(bar(61, 0.0145, 0.0145), bar(62, 0.015, 0.015), bar(63, 0.0147, 0.0147), bar(64, 0.016, 0.016), bar(400, 0.5, 0.5))
        assertEquals("a coin that stayed down ran from there", 0.0145, NetEdge8030.standingLow9731(dumped), 1e-9)
        assertEquals("a 10x off the low is real", 0.1, NetEdge8030.standingLow9731(listOf(bar(0, 1.0, 1.0), bar(1, 0.1, 0.1), bar(2, 1.0, 1.0))), 1e-9)
        assertTrue(NetEdge8030.standingLow9731(emptyList()).isNaN())
    }

    // ── R011 ──
    @Test fun r011_78jVSG_the_price_it_ran_away_from_is_kept() {
        val a = RefusalAnchor9131; a.resetForTests9131()
        try {
            a.noteRanAway9731("78jVSG", 3.899e-6, 4.630691261531523e-6, 1_000L)
            a.observe9131("78jVSG", "78jVSG", 4.539e-6, 41_000L, "liveBuy.main")
            assertTrue(a.statusLine9131(), a.statusLine9131().contains("buyDoorAboveRefusedPrice=1") && a.statusLine9131().contains("+16.4%"))
            a.noteRanAway9731("wizardcat", 3.8556e-5, 3.7655e-5, 1_000L)   // the route was cheaper: nothing ran away
            a.observe9131("wizardcat", "wizardcat", 3.9e-5, 2_000L, "liveBuy.main")
            assertTrue(a.statusLine9131().contains("buyDoorAboveRefusedPrice=1"))
        } finally { a.resetForTests9131() }
    }

    // ── R021 ──
    @Test fun r021_an_empty_price_answer_is_asked_again_inside_ten_seconds() {
        val w = EntryHydrationWake9641; w.clearForTest9641()
        assertEquals("first ask", 30_000L, w.fanGapMs9731("m"))
        w.noteFan9731("m", false); assertEquals(3_000L, w.fanGapMs9731("m"))
        w.noteFan9731("m", false); assertEquals(3_000L, w.fanGapMs9731("m"))
        w.noteFan9731("m", false); assertEquals("two retries, then the old gap", 30_000L, w.fanGapMs9731("m"))
        w.noteFan9731("m", false); assertEquals("a new round", 3_000L, w.fanGapMs9731("m"))
        w.noteFan9731("m", true); assertEquals("a priced coin keeps the old gap", 30_000L, w.fanGapMs9731("m"))
        assertTrue(w.line9641(), w.line9641().contains("fanRetry9731{asked=3 priced=1}"))
        w.clearForTest9641()
        assertTrue(src("engine/BotService.kt").contains("EntryHydrationWake9641.noteFan9731(mint, usable7273)"))
    }

    // ── R019 ──
    @Test fun r019_dust_and_unread_are_counted_apart_by_coin() {
        IntakePark9405.resetForTest9731()
        repeat(3) { IntakePark9405.noteLiquidity9731("dustPool", unread = false) }
        IntakePark9405.noteLiquidity9731("unreadPool", unread = true)
        assertTrue(IntakePark9405.line9405(), IntakePark9405.line9405().contains("liquidity9731{unreadCoins=1 unreadLooks=1 dustCoins=1 dustLooks=3}"))
        IntakePark9405.resetForTest9731()
        assertNotNull(IntakePark9405.line9405())
    }
}
