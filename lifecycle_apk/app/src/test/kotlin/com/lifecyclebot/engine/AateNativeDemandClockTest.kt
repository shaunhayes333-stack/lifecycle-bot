package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415 as Hunter
import com.lifecyclebot.engine.truth.SmartMoneyFeed6394 as Feed
import org.junit.Assert.*
import org.junit.Test

class AateNativeDemandClockTest {
    @Test fun eventAtNextMillisecondIsNotAvailableAtDecision() {
        val t = 160000L
        Feed.clearForTest()
        try {
            Feed.onWhaleBuy("a","old",t-60001)
            Feed.onWhaleBuy("a","boundary",t-60000)
            Feed.onWhaleBuy("a","same",t-1)
            Feed.onWhaleBuy("a","same",t)
            Feed.onWhaleBuy("a","future",t+1)
            Feed.onWhaleBuy("b","other",t)
            Feed.onWhaleBuy("a"," ",t)
            assertEquals(2,Feed.smartMoneyBuysLast60s("a",t))
            assertEquals(1,Feed.smartWallets8546("a",1,t))
            assertEquals(2,Feed.smartWallets8546("a",1,t+1))
            assertEquals(0,Feed.smartWallets8546("a",-1,t))
        } finally { Feed.clearForTest() }
    }

    @Test fun repeatsAndInconsistentCountsCannotEarnDemandCredit() {
        fun read(n:Int) = Hunter.scoreCandidate("a","TEST",2000.0,600.0,0.0,1,12,0,true,
            distinctBuyers60s=n,emitTelemetry=false,nativeLane=true).signalsFired
        for (n in listOf(-1,0,1,2,13)) {
            assertFalse("LOW_SELL_PRESSURE" in read(n))
            assertFalse(read(n).any { it.startsWith("INDEPENDENT_BUY") })
        }
        assertTrue("LOW_SELL_PRESSURE" in read(3))
        assertTrue("INDEPENDENT_BUYER_BREADTH_STRONG" in read(8))
    }
}
