package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LpStateRecord8725
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9163 — the LP rule binds on its own record: a paying-cell coin's LP lock block is answered while lpState8725 proves
 * those coins pay (2 Dec 02:50: LP_BLOCKED n558 +29.0 % +- 3.5; PROVEN n916 -9.8 %).
 */
class Aate9163LpRecordBindTest {
    @Test fun recordStatisticsDoNotAdvertiseDisabledLpAuthority() {
        val line = LpStateRecord8725.statusLine9163()
        assertTrue(line.contains("recordLiftEnabled=false"))
        assertTrue(line.contains("LP blocks and pending checks stand"))
        assertFalse(line.contains("is answered by"))
    }

    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun r(st: LiquidityOwnership8522.Status, reason: String) = LiquidityOwnership8522.Result(st, reason, "d")

    @Before fun reset() { LpStateRecord8725.resetForTests9163() }
    @After fun clean() { LpStateRecord8725.resetForTests9163() }

    @Test fun theRecordProves() {
        assertTrue("the device's 02:50 record", LpStateRecord8725.proves9163(558, 29.0, 3.5))
        assertFalse("PENDING +1.9 +- 2.5 is not proven", LpStateRecord8725.proves9163(920, 1.9, 2.5))
        assertFalse("too few", LpStateRecord8725.proves9163(29, 29.0, 3.5))
        assertFalse(LpStateRecord8725.proves9163(916, -9.8, 1.8))
    }

    @Test fun onlyALockBlockOnACellCoinIsLiftedWhileTheRecordPays() {
        val unlocked = r(LiquidityOwnership8522.Status.BLOCKED, "LP_UNLOCKED_CONFIRMED_8522")
        val lifted = LpStateRecord8725.lift9163(unlocked, inCell = true, pays = true)
        assertEquals(LiquidityOwnership8522.Status.PROVEN, lifted.status)
        assertEquals(LpStateRecord8725.LIFTED_REASON_9163, lifted.reason)
        assertEquals(LiquidityOwnership8522.Status.PROVEN, LpStateRecord8725.lift9163(r(LiquidityOwnership8522.Status.BLOCKED, "LP_LOCK_BELOW_REQUIRED_8522"), true, true).status)
        assertSame("not a cell coin", unlocked, LpStateRecord8725.lift9163(unlocked, inCell = false, pays = true))
        assertSame("record not proven", unlocked, LpStateRecord8725.lift9163(unlocked, inCell = true, pays = false))
        val pending = r(LiquidityOwnership8522.Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522")
        assertSame("pending is not lifted", pending, LpStateRecord8725.lift9163(pending, true, true))
        val auth = r(LiquidityOwnership8522.Status.BLOCKED, "BUY_FINAL_AUTHORITY_ACTIVE_8522")
        assertSame("authorities are never lifted", auth, LpStateRecord8725.lift9163(auth, true, true))
        val hard = r(LiquidityOwnership8522.Status.BLOCKED, "SAFETY_HARD_BLOCK")
        assertSame(hard, LpStateRecord8725.lift9163(hard, true, true))
    }

    @Test fun aCellCoinIsOneTheAdmissionReachedWithinTenMinutes() {
        val m = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump"
        assertFalse(LpStateRecord8725.carriesCell9163(m, 1_000_000L))
        LpStateRecord8725.markCellForTest9163(m, 1_000_000L)
        assertTrue(LpStateRecord8725.carriesCell9163(m, 1_000_000L + LpStateRecord8725.CELL_MS_9163))
        assertFalse(LpStateRecord8725.carriesCell9163(m, 1_000_001L + LpStateRecord8725.CELL_MS_9163))
        // the door probe always sees the raw answer, so the record keeps measuring
        val unlocked = r(LiquidityOwnership8522.Status.BLOCKED, "LP_UNLOCKED_CONFIRMED_8522")
        assertSame(unlocked, LpStateRecord8725.answer9163(unlocked, m, 1_000_000L, probing = true))
    }

    @Test fun theDoorTheRouteAndTheSafetyBandAllAskTheRecord() {
        assertTrue(src("engine/PreTradeHardGate.kt").contains("LpStateRecord8725.answer9163(LiquidityOwnership8522.assess("))
        // superseded by V5.0.9178 — only the LP-state record's own probe sees the raw answer (the admission's probe sees the
        // answered one), and the measured READY pocket answers next; was "), mint, now, probing = probing8705())"
        assertTrue(src("engine/PreTradeHardGate.kt").contains("), mint, now, probing = rawLpRead9178()), mint, now, rawLpRead9178(), probing8705())"))
        assertTrue(src("engine/BuyRouteSafety8522.kt").contains("LpStateRecord8725.answer9163(LiquidityOwnership8522.assess(report, pool,"))
        val tsc = src("engine/TokenSafetyChecker.kt")
        assertEquals(2, Regex("""\} else if \(lpBand9163\(mint, lpLockPct.toInt\(\), [0-9]+, soft\)\) \{ penalty \+= [0-9]+ \} else \{""").findAll(tsc).count())
        assertTrue(src("engine/truth/LpStateRecord8725.kt").contains("cellCoin9163[ts.mint] = nowMs"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("LpStateRecord8725.statusLine9163()"))
    }

    @Test fun aPriceTickDuringThePreBuyIsNotChangedEvidence() {
        val pb = src("engine/CommonSenseTradePlaybook.kt")
        val structural = pb.substringAfter("internal fun structuralKey9163(").substringBefore("joinToString")
        assertFalse("no price tick in the structural key", structural.contains("lastPrice"))
        assertFalse(structural.contains("lastLiquidityUsd"))
        assertTrue(structural.contains("ts.safety.hardBlockReasons") && structural.contains("ts.tokenMap.routeStatus"))
        assertTrue(pb.contains("if (evidenceKey7432(ts, lane, style, score) != key7432 && structuralKey9163(ts, lane, style, score) != structural9163) {"))
        assertTrue("the cache still keys on the full evidence", pb.contains("cached.evidenceKey7432 == key7432"))
    }

    @Test fun thePreBuyTokenReadRunsBesideTheBuy() {
        val slow = PreBuyRead9163.start { Thread.sleep(300); 7.0 }
        assertEquals("pending", PreBuyRead9163.peek(slow))
        assertEquals(7.0, PreBuyRead9163.await(slow), 0.0)
        assertTrue("a failed read is unknown", PreBuyRead9163.await(PreBuyRead9163.start { throw RuntimeException("rpc") }).isNaN())
        val exec = src("engine/Executor.kt")
        assertTrue(exec.contains("val preTokenRead9163 = PreBuyRead9163.start { WalletAccountCache.observedTokenQuantity(wallet.publicKeyB58, ts.mint, wallet.getTokenAccountsWithDecimalsBounded()) }"))
        val pump = exec.indexOf("val preTokenQty = PreBuyRead9163.beforeSend(preTokenRead9163)")
        val ray = exec.indexOf("val preTokenQty = PreBuyRead9163.beforeSend(preRead9235)")
        assertTrue(pump > exec.indexOf("val preTokenRead9163 = PreBuyRead9163.start") && pump > 0)
        assertTrue(ray > exec.indexOf("val preRead9235 = PreBuyRead9163.start") && ray > 0)
        assertTrue(exec.substring(pump, pump + 230).contains("wallet.signSendAndConfirm("))
        assertTrue(exec.substring(ray, ray + 230).contains("RaydiumSellRoute7311.sendBuilt("))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("PreBuyRead9163.statusLine9163()"))
    }
}
