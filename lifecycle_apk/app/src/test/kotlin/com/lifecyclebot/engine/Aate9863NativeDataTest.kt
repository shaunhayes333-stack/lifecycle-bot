package com.lifecyclebot.engine

import com.lifecyclebot.engine.chart.ChartParsers7955
import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.NativePumpTrade9863
import com.lifecyclebot.engine.truth.NativeWalletGrade9863
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class Aate9863NativeDataTest {
    @Test fun nativeChainMatchesKotlinRawFields() {
        assertTrue(NativeCore9765.loaded())
        val rand = Random(9863)
        val d = byteArrayOf(189.toByte(),219.toByte(),127,211.toByte(),78,230.toByte(),97,238.toByte())
        repeat(5000) {
            val b = ByteArray(rand.nextInt(330))
            rand.nextBytes(b)
            if (b.size >= 8 && it % 3 != 0) d.copyInto(b)
            val k = LongArray(8)
            val n = LongArray(8)
            val expected = NativePumpTrade9863.kotlinFields(b,k)
            assertEquals(expected, NativeCore9765.pumpTradeFields(b,n))
            if (expected > 0) assertArrayEquals(k,n)
            val actual = NativePumpTrade9863.read(b)
            if (expected > 0) assertArrayEquals(k,actual) else assertNull(actual)
        }
    }
    @Test fun walletPortProvesAndFallsBack() {
        assertTrue(NativeCore9765.loaded())
        NativeWalletGrade9863.resetForTest()
        val w = IntArray(6) { 7 }
        val s = DoubleArray(6) { 1.0 }
        val b = BooleanArray(6) { it % 2 == 0 }
        repeat(130) { assertEquals(setOf(7), NativeWalletGrade9863.read(w,s,b,6) { setOf(7) }) }
        NativeWalletGrade9863.resetForTest()
        assertEquals(emptySet<Int>(), NativeWalletGrade9863.read(w,s,b,6) { emptySet() })
        assertTrue(NativeWalletGrade9863.line().contains("KOTLIN_AFTER_MISMATCH"))
        NativeWalletGrade9863.resetForTest()
    }
    @Test fun keylessCmcUsdQuoteAndBitstampIdentity() {
        val cmc = JSONObject("""{"data":[{"symbol":"BTC","quote":[{"symbol":"EUR","volume_24h":500},{"id":2781,"volume_24h":42}]}]}""")
        assertEquals(42.0, ChartParsers7955.cmcListings7955(cmc).single().vol, 0.0)
        val bs = JSONObject("""{"data":{"pair":"BTC/USD","ohlc":[{"timestamp":"1700000000","open":"1","high":"2","low":"1","close":"2","volume":"3"},{"timestamp":"1700003600","open":"2","high":"3","low":"2","close":"3","volume":"4"}]}}""")
        assertEquals(1, ChartParsers7955.bitstamp9863(bs,"BTC/USD",3600,1700003600000L).size)
        assertTrue(ChartParsers7955.bitstamp9863(bs,"ETH/USD",3600,1700003600000L).isEmpty())
        val tick = JSONObject("""{"market_type":"SPOT","timestamp":"1700000000","last":"10","percent_change_24":"4"}""")
        assertEquals(10.0, ChartParsers7955.bitstampTick9863(tick,1700000001000L)!!.usd,0.0)
        assertNull(ChartParsers7955.bitstampTick9863(tick,1700000016000L))
        assertNull(ChartParsers7955.bitstampTick9863(tick,1699999999000L))
    }
    @Test fun launchLabPoolIdentityAndQuoteSafety() {
        val p = "HCvVkQCnU4Z2G1T1SNZBenwor13SW4inRV85cKvzwFDz"
        val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        val listing = JSONObject("""{"success":true,"data":{"rows":[{"poolId":"$p","mintB":{"address":"$usdc"}},{"poolId":"11111111111111111111111111111111","mintB":{"address":"So11111111111111111111111111111111111111112"}}]}}""")
        assertEquals(listOf(p),ChartParsers7955.launchLabUsdPools9863(listing))
        val body = JSONObject("""{"success":true,"data":{"rows":[{"poolId":"$p","t":1793225700,"o":1,"h":2,"l":1,"c":2},{"poolId":"other","t":1793225640,"o":1,"h":2,"l":1,"c":2}]}}""")
        val bar = ChartParsers7955.launchLab9863(body,p).single()
        assertEquals(1793225700000L,bar.t)
        assertTrue(bar.buyV.isNaN())
    }
}
