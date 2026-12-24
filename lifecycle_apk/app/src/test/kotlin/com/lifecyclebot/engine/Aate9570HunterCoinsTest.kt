package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveContinuity8859 as CC
import com.lifecyclebot.engine.truth.HunterCoins9570 as H
import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import com.lifecyclebot.engine.truth.RunnerHunter9230 as R
import com.lifecyclebot.engine.truth.TickerOrigin9570 as T
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9570 — every hunted coin on its own row: the hunter's exit, quiet ends proven by the curve, the five signals, tickers. */
class Aate9570HunterCoinsTest {
    // bar = [startSec, open, high, low, close]
    private fun bar(t: Int, px: Double, hi: Double = px, lo: Double = px) = doubleArrayOf(t * 10.0, px, hi, lo, px)

    @Test fun aCompletePathEndsExactlyAsTheHuntersOwnExit() {
        // +40 % peak, then a fall through the trail line; every bar delivered
        val path = listOf(1.0, 1.0, 1.2, 1.4, 1.1, 1.05, 1.0).mapIndexed { i, p -> bar(i, p) }
        val leg = H.leg9570(path, 1)
        val exit = R.exit9470(path, 1)!!
        assertEquals(H.How9570.TRIGGER, leg.how)
        assertEquals(path[exit.saleIndex][4], leg.salePx, 1e-12)
        assertEquals(S.net9375(1.0, path[exit.saleIndex][4]), leg.net, 1e-9)
        assertTrue(leg.booked)
    }

    @Test fun aFullHourUntriggeredIsMarkedAtTheHour() {
        val path = (0 until 360).map { bar(it, 1.0 + it * 0.001) }
        val leg = H.leg9570(path, 1)
        assertEquals(H.How9570.HOUR, leg.how)
        assertNotNull(R.exit9470(path, 1))
    }

    @Test fun aCoinQuietBeforeTheHourIsPendingNotBooked() {
        // the hunter's exit drops it; the row keeps it as unproven at its last close until the curve proves the quiet
        val path = listOf(bar(0, 1.0), bar(1, 1.0), bar(2, 1.1), bar(3, 1.12))
        assertNull(R.exit9470(path, 1))
        val leg = H.leg9570(path, 1)
        assertEquals(H.How9570.QUIET_PENDING, leg.how)
        assertEquals(1.12, leg.salePx, 1e-12)
        assertEquals(30.0, leg.quietFromSec, 1e-9)
        assertEquals(3600.0, leg.quietUntilSec, 1e-9)
        assertFalse(leg.booked)
    }

    @Test fun aTriggerWithNoNextBarWaitsForTheQuietProof() {
        // stop hit at bar 3 (-20 %), and nothing printed in bar 4
        val path = listOf(bar(0, 1.0), bar(1, 1.0), bar(2, 0.95), bar(3, 0.80), bar(9, 0.5))
        val leg = H.leg9570(path, 1)
        assertEquals(H.How9570.QUIET_PENDING, leg.how)
        assertEquals(0.80, leg.salePx, 1e-12)
        assertEquals(30.0, leg.quietFromSec, 1e-9)
        assertEquals(50.0, leg.quietUntilSec, 1e-9)
    }

    @Test fun onlyTheCurvesOwnProofSettlesAQuietEnd() {
        val pending = H.leg9570(listOf(bar(0, 1.0), bar(1, 1.0), bar(2, 1.1)), 1)
        assertEquals(H.How9570.QUIET_PENDING, H.settle9570(pending, null).how)
        assertEquals(H.How9570.QUIET_PROVEN, H.settle9570(pending, true to 1.1).how)
        assertEquals(H.How9570.QUIET_BROKEN, H.settle9570(pending, true to 1.2).how)   // the curve stood elsewhere: a print was missed
        assertEquals(H.How9570.QUIET_BROKEN, H.settle9570(pending, false to Double.NaN).how)
    }

    @Test fun theCurveVerdictNeedsAStretchFromTheBarThroughTheMoment() {
        val st = CC.Standing8859(20_500L, 3_700_000L, 2e-8)
        assertEquals(true to 2e-8, CC.quietVerdict9570(listOf(st), emptyList(), 3_700_000L, 20_000L, 30_000L, 3_600_000L))
        // a stretch that ends before the moment read proves nothing yet
        assertNull(CC.quietVerdict9570(listOf(st.copy(toMs = 100_000L)), emptyList(), 100_000L, 20_000L, 30_000L, 3_600_000L))
        // a break from the bar's print before the moment: a missed trade
        assertEquals(false, CC.quietVerdict9570(emptyList(), listOf(longArrayOf(25_000L, 40_000L)), 40_000L, 20_000L, 30_000L, 3_600_000L)?.first)
        // the curve printed after the bar inside the window while no stretch starts in the bar: the bar missed it
        assertEquals(false, CC.quietVerdict9570(emptyList(), emptyList(), 50_000L, 20_000L, 30_000L, 3_600_000L)?.first)
        // nothing after the bar yet
        assertNull(CC.quietVerdict9570(emptyList(), emptyList(), 25_000L, 20_000L, 30_000L, 3_600_000L))
    }

    @Test fun theCurveKeepsShortStretchesAndBreaksForTheHunter() {
        CC.resetForTest8859()
        val m = "Mint9570pump"
        val vSol = 30.0; val vTok = 1.0e9
        CC.onFrame8859(m, 10_000L, vSol, vTok, 0.1, 1.0e6, true)
        // the next trade starts exactly where the last left (a buy took 1e6 tokens), 15 s later
        CC.onFrame8859(m, 25_000L, vSol + 0.1, vTok - 1.0e6, 0.1, 1.0e6, true)
        assertEquals(true, CC.quietThrough9570(m, 10_000L, 20_000L, 20_000L)?.first)
        // a trade that does not start there is a break
        CC.onFrame8859(m, 40_000L, vSol + 0.5, vTok - 9.0e6, 0.1, 1.0e6, true)
        assertEquals(false, CC.quietThrough9570(m, 25_000L, 30_000L, 45_000L)?.first)
        CC.resetForTest8859()
    }

    @Test fun theFiveSignalsReadTheFifteenSecondFacts() {
        // [bundlePct, sniperPct, uniqueBuyers, bundleBuyers, sniperBuyers, top1Pct, top5Pct, prints]
        val clean = doubleArrayOf(0.0, 4.0, 12.0, 0.0, 1.0, 3.0, 9.0, 20.0)
        val bundled = doubleArrayOf(8.0, 4.0, 12.0, 2.0, 1.0, 3.0, 9.0, 20.0)
        val sniped = doubleArrayOf(0.0, 14.0, 12.0, 0.0, 3.0, 3.0, 9.0, 20.0)
        assertEquals("CLEAN,NEWDEV,CLEAN+NEWDEV,ORIG,FAST35", H.signalNames9570(H.signals9570(clean, 0, T.ORIG, 30.0)))
        assertEquals("CLEAN", H.signalNames9570(H.signals9570(clean, 2, T.COPY, 40.0)))
        assertEquals("NEWDEV", H.signalNames9570(H.signals9570(bundled, 0, "-", Double.NaN)))
        assertEquals("", H.signalNames9570(H.signals9570(sniped, -1, "-", Double.NaN)))   // unknown creator is not new
        assertEquals("", H.signalNames9570(H.signals9570(null, 3, "-", 31.0)))
    }

    @Test fun fastThirtyFiveIsTheFirstCloseOverThirtyFiveSol() {
        val path = listOf(bar(0, 2.8e-8), bar(1, 3.4e-8), bar(2, 3.6e-8), bar(3, 5e-8))
        assertEquals(30.0, H.fast35Sec9570(path), 1e-9)
        assertTrue(H.fast35Sec9570(listOf(bar(0, 1e-8))).isNaN())
        assertEquals(2, H.lateEntry9570(path))
    }

    @Test fun aRowSurvivesTheFileAndPrintsItsFacts() {
        val legs = H.leg9570(listOf(bar(0, 1.0), bar(1, 1.0), bar(2, 1.1)), 1)
        val r = H.Row9570("MintAbcpump", 1_797_000_000_000L, "PEPE", 0.0, 28.0, doubleArrayOf(0.0, 4.0, 12.0, 0.0, 1.0, 3.0, 9.0, 20.0), 16_000L,
            0, T.ORIG, 30.0, 31, 14.2, 35.0, true, "W+1/A50G30", legs, legs, 7.0, 5.2, 400.0, 1_797_000_004_000L)
        val back = H.decode9570(H.encode9570(r))!!
        assertEquals(H.rowText9570(r), H.rowText9570(back))
        val text = H.rowText9570(r)
        assertTrue(text, text.contains("RUNNER") && text.contains("15s@16s{bundleBuyers=0 sniper=4.0%") && text.contains("ticker=ORIG") &&
            text.contains("sig=[CLEAN,NEWDEV,CLEAN+NEWDEV,ORIG,FAST35]") && text.contains("QUIET_UNPROVEN") && text.contains("pick=Y fire=W+1/A50G30"))
        assertNull(H.decode9570("broken\tline"))
    }

    @Test fun countsAreRowCountsNotAverages() {
        val booked = H.Leg9570(1, 20.0, 1.0, H.How9570.TRIGGER, 1.5)
        val lost = H.Leg9570(1, 20.0, 1.0, H.How9570.TRIGGER, 0.8)
        fun row(bits: Int, leg: H.Leg9570, peak: Double) = H.Row9570("m$bits${leg.salePx}$peak", 0L, "", 0.0, 30.0, null, -1L, -1, "-", Double.NaN, bits,
            Double.NaN, Double.NaN, false, "-", leg, leg, Double.NaN, peak, 0.0, 0L)
        val text = H.countsText9570(listOf(row(1, booked, 5.0), row(1, lost, 1.1), row(0, lost, 1.0)))
        assertTrue(text, text.contains("  CLEAN: coins=2 runners4x=1 notRunners=1 | W+1{booked=2 >=+25%=1 lost=1"))
        assertTrue(text, text.contains("  NO_SIGNAL: coins=1 runners4x=0"))
        assertFalse(text.contains("mean"))
    }

    @Test fun aTickerIsNewOnlyAfterTheTablesHaveListened() {
        T.resetForTest9570()
        assertEquals("pepe2", T.normalize9570("\$PEPE-2!"))
        T.onCreate9570("a", "PEPE", 1_000L)
        assertEquals("-", T.verdict9570("a"))               // not yet covered: unseen may only mean unheard
        T.onCreate9570("b", "pepe", 2_000L)
        assertEquals(T.COPY, T.verdict9570("b"))            // a reuse is a copy at once
        T.onCreate9570("c", "WIF", 1_000L + T.COVER_MS_9570)
        assertEquals(T.ORIG, T.verdict9570("c"))
        assertEquals("WIF", T.symbol9570("c"))
        T.resetForTest9570()
    }

    private val mintA = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"

    @Test fun everyPickIsItsOwnRowWithItsLagAndWhatBecameOfIt() {
        H.resetForTest9570()
        val born = 1_765_700_000_000L
        val late = H.Pick9570(mintA, born, born + 20_000L, born + 54_000L, 34_000L, 15_000L, 13.1, 12.8, 31.0, 0.0000312, false, "HUNTER")
        val onTime = H.Pick9570("B", born, born + 30_000L, born + 33_000L, 3_000L, 15_000L, 14.0, 12.8, 40.0, 0.00004, true, "HUNTER")
        H.notePick9570(late); H.notePick9570(onTime)
        H.noteSent9570("B", born + 33_000L, born + 33_400L, null)
        H.noteSent9570("C", born + 40_000L, born + 40_100L) { H.Pick9570("C", born, born + 40_000L, born + 40_000L, 0L, 0L, Double.NaN, Double.NaN, 50.0, 0.00005, true, "SHADOW:CELL7") }
        H.noteLanded9570("B", born + 41_000L)
        val held = H.Pick9570("D", born, born + 30_000L, born + 31_000L, 1_000L, 15_000L, 13.0, 12.8, 33.0, 0.00004, true, "HUNTER")
        H.notePick9570(held); H.noteHeld9570("D", born + 31_000L, "OWN_SCORE_OUTSIDE_BAND_R155")
        assertEquals("NOT_SENT_OWN_SCORE_OUTSIDE_BAND_R155", H.outcome9570(held, null))
        assertEquals("NOT_SENT_LATE", H.outcome9570(late, null))
        assertEquals("LANDED+8s", H.outcome9570(onTime, null))
        assertEquals(1, H.picksFor9570("C").size)
        assertTrue(H.picksFor9570("C")[0].sentMs > 0L)
        assertEquals("SENT{dispatch=CALLBACK_INVOKED}", H.outcome9570(H.picksFor9570("C")[0], "dispatch=CALLBACK_INVOKED"))
        val text = H.pickText9570(late, "BOWIE", null)
        assertTrue(text, text.contains("mint=$mintA") && text.contains("lag=34.0s allow=15s LATE") && text.contains("barAge=20s"))
        // the 9460 line now counts named rows: shadow fires are not hunter picks
        val c = H.lagCounts9570(listOf(late, onTime, H.picksFor9570("C")[0]))
        assertTrue(c, c.startsWith("pickLag9460{<5s=1 <10s=0 <15s=0 <30s=0 >=30s=1 lateNotDispatched=1"))
        assertTrue(H.pickState9570(mintA).contains("34s:NOT_SENT_LATE"))
        H.resetForTest9570()
    }

    @Test fun aPickRowSurvivesARestart() {
        val p = H.Pick9570(mintA, 1L, 2L, 3L, 4L, 15_000L, 13.1, 12.8, 31.0, Double.NaN, true, "HUNTER_SELF", 5L, 0L, "LLM_FILTER")
        val back = H.decodePick9570(H.encodePick9570(p))
        assertNotNull(back)
        assertEquals(H.encodePick9570(p), H.encodePick9570(back!!))
        assertEquals("LLM_FILTER", back.held)
        assertNull(H.decodePick9570("x\ty"))
    }
}
