package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerCapture8017 as R
import com.lifecyclebot.engine.truth.RunnerFunnel8297 as F
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import org.junit.Assert.*
import org.junit.Test

class Aate9471RunnerEvidenceTest {
    private fun close(id:String, mint:String="mint") = Envelope(
        tradeId=id, positionId=id, mint=mint, lane="EXPRESS", entrySetup="IGNITION_5M",
        atMs=9000L, holdingTimeMs=3000L, realizedPnlSol=-0.01, realizedReturnPct=-16.0, mode="LIVE")

    @Test fun unknownEntryOrClockCannotExplainABankedLoss() {
        fun stage(peak:Long,entry:Double) = F.attribute8297(true,-16.0,640.0,entry,peak,9000L,3000L,true,"","").stage
        assertTrue(R.bankedShare8017(-16.0,640.0,Double.NaN).isNaN())
        assertEquals(F.Stage8297.UNVERIFIED,stage(7000L,Double.NaN))
        assertEquals(F.Stage8297.UNVERIFIED,stage(0L,0.0))
        assertEquals(F.Stage8297.UNVERIFIED,stage(7000L,800.0))
        assertEquals(F.Stage8297.SOLD_EARLY,stage(7000L,0.0))
        assertEquals(F.Stage8297.BOUGHT_AFTER_PEAK,stage(5000L,Double.NaN))
        assertEquals(F.Stage8297.SOLD_BEFORE_PEAK,stage(9500L,Double.NaN))
    }

    @Test fun reentryCannotBorrowEarlierLiveOrPaperFill() {
        val r=R.Run("mint","BEAT","QUALITY",1.0,1000L,"")
        r.holding("prior", true, 2000L, 2.0, 3.0)
        assertFalse(r.closed(close("different","other")))
        assertTrue(r.closed(close("second")))
        assertTrue(R.entryPx9417(r,10000L).isNaN())
        val text=R.heldText9471(r,10000L)
        for (part in listOf("HELD(LIVE)","entryVsStart=?","peakInHold=?","positionId=second",
            "positionLane=EXPRESS","positionSetup=IGNITION_5M","closeMs=9000")) assertTrue(text,text.contains(part))
        r.holding("third",true,11000L,1.1,1.2)
        assertTrue(R.entryPx9417(r,10000L).isNaN())
        assertFalse(r.closed(close("second")))
        assertTrue(R.heldText9471(r,12000L).contains("banked=open"))
    }

    @Test fun aRestoredFlagDoesNotProveAPaperPositionIsOpen() {
        val r=R.Run("mint","BEAT","EXPRESS",1.0,1000L,"")
        r.held=true
        assertEquals(" HELD(unknown) positionId=? banked=? peakInHold=?", R.heldText9471(r,11000L))
    }
}
