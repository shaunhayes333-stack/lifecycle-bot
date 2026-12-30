package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Buyers
import com.lifecyclebot.engine.truth.ChartDirection9607 as Chart
import com.lifecyclebot.engine.truth.SellLane9511
import com.lifecyclebot.engine.truth.Promotion9879 as P
import org.junit.Assert.*
import org.junit.Test

class Aate9879CoinRepairTest {
    @Test fun onlyTheCurrentProofOrAnExistingSlotReachesMinimumRepricing() {
        fun checkSize(edge:Boolean, slot:Boolean, collapsed:Boolean = false) =
            P.review(false, 1, 2, true, collapsed, {edge}, {slot})
        assertEquals(P.CONTINUE, checkSize(true,false,true))
        assertEquals(P.CONTINUE, checkSize(false,true))
        assertEquals(P.CONVICTION, checkSize(false,true,true))
        assertEquals(P.NO_EDGE, checkSize(false,false))
        assertEquals(P.CONTINUE, P.review(true,1,2,true,false,{error("live")},{error("live")}))
        for (n in listOf(0L,2L,3L)) assertEquals(P.CONTINUE,P.review(false,n,2,true,true,{error("edge")},{error("slot")}))
        assertEquals(P.CONTINUE,P.review(false,1,2,false,false,{error("edge")},{error("slot")}))
    }

    @Test fun paperRunnerFirstDecisionUsesOnlyTheObservedWave() {
        // PBD at +11s. Its +28s entry, +32s holder snapshot and later re-entries are separate.
        assertNull(Chart.liveDemandWait(Chart.Wave9735(76,69.25,31.46,Double.NaN,Double.NaN)))
    }

    @Test fun workerReuseCannotTransferAnotherCoinsPenalty() {
        LiveSizingProfile.markGateSoftShape("A9879", "CIRCUIT_BREAKER")
        assertEquals(1.0, LiveSizingProfile.consumeGateSoftShape(""), 0.0)
        assertEquals(1.0, LiveSizingProfile.consumeGateSoftShape("B9879"), 0.0)
        assertEquals(0.55, LiveSizingProfile.consumeGateSoftShape("A9879"), 0.0)
        assertEquals(1.0, LiveSizingProfile.consumeGateSoftShape("A9879"), 0.0)
    }

    @Test fun recoveryUsesOnlyThisWave() {
        fun verdict(n: Int, buy: Double, sell: Double, share: Double, red: Boolean) =
            Chart.verdict9805(null, if (red) Chart.RED_REASON_9607 else null,
                Chart.Wave9735(n, buy, sell, Double.NaN, Double.NaN), share)
        assertNull(verdict(44,36.83,21.17,1.0,false))
        assertNull("R265: sellers ahead at the top is not a top wait", verdict(68,49.76,50.52,0.97,false))
        assertEquals(Chart.RED_REASON_9607,verdict(13,7.45,7.63,0.89,true))
        assertEquals(Chart.RED_REASON_9607,verdict(13,7.63,7.63,0.89,true))
        assertNull(verdict(14,7.75,7.63,0.89,true))
        assertNull(verdict(3,0.42,0.91,0.89,false))
    }

    @Test fun aLaterReceiptCannotEraseEarlierWalletProofOrBackdateARepair() {
        Buyers.clearForTest()
        try {
            val m = "proof9879"
            val t = 100000L
            for (i in 0..2) Buyers.note(m,"ABC"[i].toString().repeat(43),1.0,true,t-2000+i*1000,"s$i")
            Buyers.note(m,"D".repeat(43),1.0,true,t-1500,"later",t,t+1)
            assertEquals(3,Buyers.signedBreadth9879(m,t))
            assertEquals(2,Buyers.signedBreadth9879(m,t-1))
            assertNull(Buyers.signedBreadth9879("other",t))
            Buyers.note(m,"",1.0,true,t-1000,"repair",t,t)
            Buyers.note(m,"E".repeat(43),1.0,true,t-1000,"repair",t,t+3)
            assertEquals(2,Buyers.signedBreadth9879(m,t-1))
            assertNull(Buyers.signedBreadth9879(m,t+30000))
        } finally { Buyers.clearForTest() }
    }

    @Test fun onlyAnUnsentRefutedStreamFloorYieldsToTheVerifiedFloor() {
        var active = false
        val b = ExitTruthArbiter8144.TicketBook8144(inFlight = { active })
        val old = "RUNNER_GREEN_FLOOR_8363_25PK_12PCT"
        val due = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1000_2_RED_9513"
        fun attempt() = b.consumeTick8144("m",100L,4L,due,25.0,1400L)
        assertTrue(b.claimProtectiveIntent9864("m",100L,old,25.0,1100L))
        assertFalse(attempt())
        b.refuted9879("m",99L,old,1200L)
        b.refuted9879("m",100L,old,1099L)
        assertFalse(attempt())
        b.refuted9879("m",100L,old,1200L)
        active = true
        assertFalse(attempt())
        active = false
        assertTrue(attempt())
        assertFalse(attempt())
        assertEquals(1000L,SellLane9511.floorClock9879(due,29142L))
        assertNull(SellLane9511.floorClock9879(old,29142L))
        assertNull(SellLane9511.floorClock9879(due,999L))
    }

    @Test fun realSaleThrottledButHeldMarkGetsAnImmediateReview() {
        val b = ProfitFloorBook9499()
        fun poll(t: Long, pct: Double) = b.observe("lot",t,t,pct,25.7,16.71,3000)
        assertNull(poll(1000L,25.7))
        assertEquals(1500L,poll(1500L,13.46))
        b.held9879("lot",1500L,1500L)
        assertEquals(1500L,poll(1800L,12.58))
        b.held9879("lot",1500L,1500L)
        assertNull(poll(2000L,10.0))
        assertNull(poll(2150L,20.0))
        assertFalse(b.stillDue("lot",1500L,2150L,2150L,20.0))
    }

    @Test fun terminalNetOncePerLot() {
        val lots = WholeGovernor9879()
        fun add(side: String, id: String, event: String, net: Double, mint: String = "m") =
            lots.accept(side,id,"m",id,mint,"LIVE","LIVE_FINALIZED",event,100L,90L,"express",net)
        assertNull(add("PARTIAL_SELL","first","partial",0.001587))
        assertNull(add("SELL","first","one",1.0,"foreign"))
        assertEquals(-0.000008237,add("SELL","first","one",-0.000008237)!!.second,0.0)
        assertNull(add("SELL","first","one",-0.000008237))
        assertNull(add("SELL","other","one",1.0))
        assertEquals(0.0,add("SELL","second","two",0.0)!!.second,0.0)
    }
}
