package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9099SettledChartTest {
    @Test fun originalCandidateAndClockOwnTheEntryPattern() {
        val ctx=EntryContextRegistry.EntryCtx("swing","reclaim","EXPRESS",62,"neutral",1000,73,"LIVE")
        fun key(g:Long=73, at:Long=1001, lane:String="EXPRESS", mode:String="LIVE") =
            EntryContextRegistry.decisionKey9099(ctx,lane,mode,g,at)
        assertEquals("SWING|RECLAIM",key())
        assertEquals("",key(72))
        assertEquals("",key(at=999))
        assertEquals("",key(at=62000))
        assertEquals("",key(lane="CORE"))
        assertEquals("",key(mode="PAPER"))
        assertEquals("",SettledChart9099.key("swing","snapshot_pending"))
    }

    @Test fun profitableReentriesOnOneMintCannotSupplyIndependentWins() {
        fun p(m:String,id:String,sol:Double)=SettledChart9099.Position(m,id,sol)
        val rows = listOf(p("a","p1",0.02),p("a","p1",0.02),p("a","p2",-0.03),p("b","p3",0.04))
        val evidence = SettledChart9099.evaluate(rows.asSequence())
        assertEquals(-0.01,evidence.byMint.getValue("a"),1e-12)
        assertFalse(evidence.profitable)
        assertTrue(SettledChart9099.evaluate((rows+p("c","p4",0.01)).asSequence()).profitable)
    }
}
