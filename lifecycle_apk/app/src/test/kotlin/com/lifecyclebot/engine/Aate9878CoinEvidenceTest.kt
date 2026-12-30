package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as Chart
import com.lifecyclebot.engine.truth.HeliusSwapCandles7819 as History
import com.lifecyclebot.engine.truth.CoinLife9603 as Life
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.ChartTurn9727 as Turns
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import com.lifecyclebot.engine.truth.SameLeg9847 as Leg
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9878CoinEvidenceTest {
    private val mint = "A".repeat(43)
    private val owner = "B".repeat(43)
    private val otherWallet = "C".repeat(43)

    @org.junit.After fun clearEvidence() {
        Tape.resetForTest8100()
        BuyerFlow8666.clearForTest()
    }

    private fun swap(recipient: String, sig: String, time: Long, nativeOwner: String = owner) = JSONArray("""[{
      "feePayer":"$owner","signature":"$sig","timestamp":$time,
      "events":{"swap":{"nativeInput":{"account":"$nativeOwner","amount":100000000},
      "tokenOutputs":[{"mint":"$mint","userAccount":"$recipient","rawTokenAmount":{"tokenAmount":"100000000000","decimals":6}}]}}
    }]""")

    @Test fun payerCannotSubstituteForBothLegs() {
        assertEquals(owner, History.parseSwapPrints7819(swap(owner,"a",100),mint).single().wallet)
        assertEquals("", History.parseSwapPrints7819(swap(otherWallet,"b",100),mint).single().wallet)
        assertEquals("", History.parseSwapPrints7819(swap(owner,"",100),mint).single().wallet)
        assertEquals("", History.parseSwapPrints7819(swap(owner,"null",100),mint).single().wallet)
        assertTrue(History.parseSwapPrints7819(swap(owner,"c",100),otherWallet).isEmpty())
    }

    @Test fun sameSignedSwapAddsOneWalletAndNoExtraVolume() {
        val now = System.currentTimeMillis()
        val time = now / 1000 - 2
        Tape.resetForTest8100()
        BuyerFlow8666.clearForTest()
        val sig = "hist9878-$now"
        val pool = "D".repeat(43)
        val revisions = mutableListOf<Long>()
        for (recipient in listOf(otherWallet,owner,owner)) {
            History.tapeBackfill8307(mint, History.parseSwapPrints7819(swap(recipient,sig,time),mint),pool)
            revisions.add(BuyerFlow8666.revision9302(mint))
        }
        assertTrue(revisions[1] > revisions[0])
        assertEquals(revisions[1],revisions[2])
        val view = requireNotNull(BuyerFlow8666.read(mint,System.currentTimeMillis()))
        assertEquals(1,view.distinctBuyers60s)
        assertEquals(0.1,view.netSol60s,0.000001)
        val wave = Chart.Wave9735(3,0.1,0.0,0.5,0.1)
        assertEquals(1, Chart.walletCapped9826(wave,view.distinctBuyers60s,view.atMs,System.currentTimeMillis()).buys)
    }

    @Test fun emptyExecutionWindowIsDifferentFromObservedWeakOrBoostedFlow() {
        val empty = Chart.Wave9735(0,0.0,0.0,0.5,0.1)
        assertTrue(Chart.missingWave9878(empty))
        assertFalse(Chart.missingWave9878(null))
        assertFalse(Chart.missingWave9878(Chart.Wave9735(0,0.0,1.0,0.5,0.1)))
        val one = Chart.Wave9735(1,0.3,0.0,0.5,0.1)
        assertFalse(Chart.missingWave9878(one.copy(buys=0)))
        assertFalse(Chart.missingWave9878(one.copy(buys=0,buySol=0.0)))
        assertEquals(Chart.NO_BUYERS_REASON_9735,Chart.waveWait9735(empty,0.5))
    }

    @Test fun historyAnswerChangesOnlyItsCoinsRefusalKey() {
        val source = Life.seedSource9909
        val background = Life.background9603
        Life.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        try {
            Life.background9603 = false
            val now = System.currentTimeMillis()
            Life.seedSource9909 = { _ -> Life.Seed9909(doubleArrayOf(3.2e-6,3.1e-6,1e-6),longArrayOf(now-3600000L,now-3500000L,now-10000L),3) }
            Life.observe9603(mint,now)
            val before = Life.historyRevision9878(mint)
            Life.drain9603(now+100L)
            assertTrue(Life.historyRevision9878(mint)>before)
            assertEquals(0L,Life.historyRevision9878(otherWallet))
            val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
            assertTrue(s.contains("Ask9729(CoinLife9603.historyRevision9878(ts.mint)"))
            assertTrue(s.indexOf("val entry = if (memeLane)") in 1 until s.indexOf("val chart9607 = if (live8290)"))
        } finally {
            Life.seedSource9909 = source
            Life.background9603 = background
            Life.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        }
    }

    @Test fun aLaterReceiptCannotCreateAnEarlierDistribution() {
        val q = Tape.TapeBuf9652()
        val now = 1_798_483_126_991L
        q.insertOrdered(now-92000,1.0,1.0,true,false,0,0,now-91000,1.0,false,true)
        q.insertOrdered(now-51000,4.0,4.0,false,false,0,0,now+1,1.0,false,true)
        assertEquals(-1,Leg.lastDistribution9847(Leg.windowsAt9878(q,now)))
        assertEquals(1,Leg.lastDistribution9847(Leg.windowsAt9878(q,now+1)))
    }

    @Test fun threeDistinctBuyersCanReopenReviewWithoutAColourFlip() {
        val t = System.currentTimeMillis()-5000L
        val coin = "Review9877"
        var reviews = 0
        Turns.resetForTest()
        try {
            Turns.dispatchGreen = { _, w -> reviews++; w.taken() }
            Turns.refused(coin,Chart.NO_BUYERS_REASON_9735,t)
            for ((i,id) in listOf(owner,owner,otherWallet,"E".repeat(43)).withIndex()) {
                val at = t+1000L+i*600L
                Tape.note8285(coin,1.0,1.0,1.0,true,"pumpportal",signature="review$i",
                    eventMs=at,recvMs=at,wallet=id,witness8750=com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED)
                assertEquals(i==3,Turns.onTrade(coin,at) { _,_ -> false })
            }
            assertEquals(1,reviews)
        } finally {
            Turns.resetForTest()
            Tape.resetForTest8100()
            BuyerFlow8666.clearForTest()
        }
    }
}
