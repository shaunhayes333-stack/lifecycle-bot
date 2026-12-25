package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as E
import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Card
import com.lifecyclebot.engine.truth.ExitEvidence9483 as Evidence
import com.lifecyclebot.engine.truth.ExitRegret7752 as Regret
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9483ExitEvidenceTest {
    @Test fun trailingProfitDoesNotTeachTheLossStop() {
        fun kind(s: String) = Evidence.kind(Regret.family(s))
        for (s in listOf("COINEXIT_9452_STOP_FLOOR_TRAIL_R12_50PK_35PCT", "RAPID_TRAILING_STOP",
                "RUNNER_GREEN_FLOOR_8363_25PK_10PCT", "TICK_PROFIT_LOCK_peak10_now5"))
            assertEquals(Evidence.Kind.PROFIT, kind(s))
        assertEquals(Evidence.Kind.LOSS_STOP, kind("COINEXIT_9452_HARD_STOP_R15_-15PCT"))
        assertEquals(Evidence.Kind.SAFETY, kind("RAPID_HARD_FLOOR_STOP"))
        assertEquals(Evidence.Kind.OTHER, kind("MANUAL"))
        // Quote corroboration still recognises the trigger as protective.
        assertTrue(Regret.isStopFamily7925("STOP_FLOOR_TRAIL"))
    }

    @Test fun lateCallbacksCannotBackfillEarlierWindows() {
        val due = 1_800_000L
        val grace = 300_000L
        assertFalse(Evidence.inWindow(due - 1, due, grace))
        assertTrue(Evidence.inWindow(due, due, grace))
        assertTrue(Evidence.inWindow(due + grace, due, grace))
        assertFalse(Evidence.inWindow(due + grace + 1, due, grace))
        assertFalse(Evidence.inWindow(due + 55 * 60_000, due, grace))
        assertFalse(Evidence.fresh(due, due + 1, grace))
        assertFalse(Evidence.fresh(due, 0L, grace))
    }

    private val buy = E.Buy(10, "live", "p", "m", "tok", "b", 1.0, 0.0, BigInteger.TEN, 1.0)
    private val part = E.Sell(20, "live", "p", "m", "tok", "a", true, BigInteger.valueOf(4),
        0.4, 0.60, 0.0, 0.60, 0.20, 50.0, BigInteger.valueOf(6), 0.6)
    private val last = E.Sell(30, "live", "p", "m", "tok", "z", false, BigInteger.valueOf(6),
        0.6, 0.65, 0.0, 0.65, 0.05, 100.0 / 12, BigInteger.ZERO, 0.0)

    @Test fun onlySignedManualTerminalReachesOperatorComparison() {
        val owner = last.copy(exitReason8422 = "MANUAL", confirmedSignature8422 = "fixture-sig")
        val legs = listOf(buy, part, owner)
        assertNull(Evidence.cash9493("p", "m", legs))
        val cash = Evidence.cash9493("p", "m", legs, operatorTerminal = true)!!
        assertEquals(90.0, Evidence.markedHold9493(cash, .25, 25.0, 100.0, 30)!!, 1e-9)
        for (bad in listOf(last, owner.copy(confirmedSignature8422 = ""), owner.copy(mode = "paper"),
            owner.copy(soldQty = BigInteger.ONE), owner.copy(mint = "other"), owner.copy(exitFeesSol = .01)))
            assertNull(Evidence.cash9493("p", "m", listOf(buy, part, bad), true))
        assertNull(Evidence.cash9493("p", "m", legs + owner, true))
        assertNull(Evidence.cash9493("p", "m", listOf(buy, part.copy(exitReason8422 = "MANUAL"), owner), true))
    }

    @Test fun onlyTheFinalSaleMovesWithTheLaterMark() {
        val share = Evidence.finalShare("p", "m", listOf(buy, part, last, last.copy(positionId = "reentry"),
            last.copy(mode = "paper")))!!
        assertEquals(0.52, share, 1e-9)
        val cash = Evidence.cash9493("p","m",listOf(buy,part,last))!!
        assertEquals(90.0, Evidence.markedHold9493(cash,.25,25.0,100.0,30)!!,1e-9)
        assertEquals(-7.5, Evidence.markedHold9493(cash,.25,25.0,-50.0,30)!!,1e-9)
        val single = Evidence.cash9493("p","m",listOf(buy,last.copy(soldQty=BigInteger.TEN,
            allocatedCostBasisSol=1.0,grossProceedsSol=1.25,netProceedsSol=1.25,realizedPnlSol=.25,realizedReturnPct=25.0)))!!
        assertEquals(150.0, Evidence.markedHold9493(single,.25,25.0,100.0,30)!!,1e-9)
        assertNull(Evidence.markedHold9493(cash,.25,25.0,Double.NaN,30))
    }

    @Test fun fixedFeesAndPriorSalesStayFixed() {
        val entry = buy.copy(entryFeesSol=.01)
        val exit = last.copy(exitFeesSol=.02,netProceedsSol=.63,performanceFeeSol8391=.015)
        val cash = Evidence.cash9493("p","m",listOf(entry,part,exit))!!
        assertEquals(.22,cash.net,1e-12)
        assertEquals(87.0,Evidence.markedHold9493(cash,.22,22.0,100.0,30)!!,1e-9)
        assertNull(Evidence.markedHold9493(cash,.22,25.0,100.0,30))
        assertNull(Evidence.markedHold9493(cash,.25,25.0,100.0,30))
        assertNull(Evidence.markedHold9493(cash,.22,22.0,100.0,29))
        for (bad in listOf(exit.copy(exitFeesSol=.00), exit.copy(allocatedCostBasisSol=.61),
            exit.copy(remainingCostBasisSol=.01), exit.copy(basisDerived8418=true),
            exit.copy(performanceFeeSol8391=.03),exit.copy(grossProceedsSol=Double.NaN))) {
            assertNull(Evidence.cash9493("p","m",listOf(entry,part,bad)))
        }
    }

    @Test fun independentlyCheckTheReturnAgainstPrincipalEvenForLargeWins() {
        assertFalse(Evidence.matchesReturn9493(.0517,-.007382016,-13.865846814092878))
        assertFalse(Evidence.matchesReturn9493(.0517,-.000774651,-1.455048607370107))
        assertFalse(Evidence.matchesReturn9493(.054779276,-.00608583118,-11.427))
        assertTrue(Evidence.matchesReturn9493(.0517,.0178869,34.59748549323018))
        assertTrue(Evidence.matchesReturn9493(.01,.5688,5688.0))
        assertFalse(Evidence.matchesReturn9493(.01,.567,5688.0))
        assertFalse(Evidence.matchesReturn9493(.0,.0,25.0))
    }

    @Test fun incompleteOrConflictingReceiptsStayUnresolved() {
        for (events in listOf(listOf(buy, last), listOf(buy, part), listOf(buy, part, last, last),
            listOf(buy, part.copy(mint = "elsewhere"), last), listOf(buy, part, last.copy(atMs = 15)),
            listOf(buy, part, last.copy(netProceedsSol = Double.NaN))))
            assertNull(Evidence.finalShare("p", "m", events))
    }

    @Test fun smallWinnersFlatsAndUnknownsAreNotTargetWins() {
        fun r(sol: Double, pct: Double, proof: String = "LIVE_FINALIZED") =
            Card.Row9037(1L, sol, pct, Double.NaN, proof)
        val c = Card.card9037(listOf(r(1.0, 5.0), r(1.0, 25.0), r(1.0, 200.0), r(1.0, 1100.0),
            r(-1.0, -10.0), r(0.0, 0.0), r(Double.NaN, 30.0), r(-1.0, 80.0), r(1.0, 100.0, "UNVERIFIED")))
        val v = c.payoff9483
        assertEquals(4, v.wins)
        assertEquals(332.5, v.meanWin, 1e-9)
        assertEquals(-10.0, v.meanLoss, 1e-9)
        assertEquals(1, v.flats)
        assertEquals(2, v.unresolved)
        assertEquals(1, v.below25)
        assertEquals(2, v.target)
        assertEquals(1, v.above200)
        assertTrue(Card.cardLine9037("live", c).contains("wins25to200Inclusive=2"))
    }
}
