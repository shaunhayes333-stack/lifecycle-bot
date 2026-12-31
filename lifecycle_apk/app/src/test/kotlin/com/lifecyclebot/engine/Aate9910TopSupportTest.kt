package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9910 / 9911 (R936) — owner 31 Dec: "1 is ok if the token supports it"; "you don't treat a 2k market cap fresh launch
 * like you treat a coin at 2 million". Support is the coin against itself: against its own earlier pace once it has one, and
 * against its own size in its first minute. Coins from the 5.0.9902 report's runner charts (buckets at a new high).
 */
class Aate9910TopSupportTest {
    private val cd = ChartDirection9607
    private val now = 10_000_000L
    private fun wave(buys: Int, buy: Double, sell: Double, lifeBuy: Double, lifeSell: Double, lifeMs: Long, flowMs: Long, maxBuy: Double = 0.0) =
        ChartDirection9607.Wave9735(buys, buy, sell, 1.0, 0.0, false, lifeBuy, lifeSell, lifeMs, flowMs, maxBuySol9928 = maxBuy)
    private fun s(w: ChartDirection9607.Wave9735, wallets: Int = 10, cap: Double = Double.NaN, seenMs: Long = 2_000L) =
        cd.topSupport9910(w, wallets, now - seenMs, cap, now)

    @Test fun inItsFirstMinuteItsSizeDecides() {
        // mimbo at its first decision (14 s of tape): 20 buys, 16.54 / 0.10 SOL, cap $3,924 (~67 SOL at $58.67)
        val mimbo = wave(20, 16.54, 0.10, 16.54, 0.10, 14_000L, 60_000L)
        assertTrue(s(mimbo, cap = 3_924.0 / 58.67))
        // SPEED (R311): 0.29 SOL into the cap its creator's 85 SOL made
        assertFalse(s(wave(4, 0.29, 0.0, 85.29, 0.5, 64_000L, 60_000L), cap = 2_000.0))
        assertFalse("cap unread", s(mimbo))
    }

    @Test fun withItsOwnEarlierPaceItsPaceDecides() {
        // FpC2Ng, 30-60 s at x2.19: 24.89 / 2.55 in 30 s against 2.08 / 1.57 before: supported (then x4.53)
        assertTrue(s(wave(44, 24.89, 2.55, 26.97, 4.12, 60_000L, 30_000L)))
        // Dittmann, 15-30 s at x1.70: 53.65 / 36.73 against 20.17 / 20.72 before: supported (then x3.05)
        assertTrue(s(wave(93, 53.65, 36.73, 73.82, 57.45, 30_000L, 15_000L)))
        // FELON, 30-60 s at x2.41: 20.10 / 7.74 against 25.39 / 8.73 before: 0.8x its pace, two to one buying (5.0.9963:
        //    supported; it waited on 9911's twice-its-pace test and then ran x22.3)
        assertTrue(s(wave(19, 20.10, 7.74, 45.49, 16.47, 60_000L, 30_000L)))
        // buying that faded under half its own pace still waits: 5.00 / 0.50 in 30 s against 25.39 / 8.73 before
        assertFalse(s(wave(9, 5.00, 0.50, 30.39, 9.23, 60_000L, 30_000L)))
        // buyers under their earlier share and under two to one: 12.0 / 8.0 against 25.39 / 8.73 before
        assertFalse(s(wave(12, 12.0, 8.0, 37.39, 16.73, 60_000L, 30_000L)))
        // Hovericius, 1-2 m at x2.47: 24.61 / 26.45, sellers ahead
        assertFalse(s(wave(47, 24.61, 26.45, 38.55, 31.14, 120_000L, 60_000L)))
        // a $2,000,000 coin is judged on its own pace, not on a share of its cap
        assertTrue(s(wave(60, 120.0, 40.0, 420.0, 340.0, 3_600_000L, 600_000L), cap = 2_000_000.0 / 58.67))
    }

    @Test fun withoutItsOwnWalletsNothingIsSupported() {
        val mimbo = wave(20, 16.54, 0.10, 16.54, 0.10, 14_000L, 60_000L)
        assertFalse("one or two wallets pumping", s(mimbo, wallets = 2, cap = 67.0))
        assertFalse("no fresh wallet read", s(mimbo, cap = 67.0, seenMs = 61_000L))
        // 71yxWD as its test tape holds it: a raw wave, no wallet read, still waits at its top
        val top = ChartDirection9607.Wave9735(6, 3.4, 0.0, 1.0, 0.0)
        assertEquals(cd.TOP_REASON_9735, cd.waveWait9735(top, Double.NaN))
        assertNull(cd.waveWait9735(top.copy(supported9910 = true), Double.NaN))
    }

    /** V5.0.9928 — mimbo's own chain tape (pump.fun TradeEvents, tools/chain_tape_9915.py): of the 87.07 SOL bought on its
     *  curve, the creator bought 15.98 at birth and one wallet 59.0 at 31 s. Neither is the coin's buyers carrying it. */
    @Test fun oneWalletsBuyIsNotSupport() {
        val cap = 67.0
        // mimbo at 14 s: 16.54 bought, 15.98 of it the creator's one buy at birth
        assertFalse(s(wave(20, 16.54, 0.10, 16.54, 0.10, 14_000L, 60_000L, maxBuy = 15.98), wallets = 20, cap = cap))
        // mimbo at 31 s: 75.8 bought in its minute, 59.0 of it one wallet
        assertFalse(s(wave(25, 75.82, 0.28, 75.82, 0.28, 31_000L, 60_000L, maxBuy = 59.0), wallets = 25, cap = 345.0))
        // the same minute spread over its buyers is support
        assertTrue(s(wave(25, 75.82, 0.28, 75.82, 0.28, 31_000L, 60_000L, maxBuy = 3.0), wallets = 25, cap = 345.0))
        // and the pace is read without the largest buy: FpC2Ng-like window, 24.89 bought, one 20.0 buy
        assertFalse(s(wave(44, 24.89, 2.55, 26.97, 4.12, 60_000L, 30_000L, maxBuy = 20.0)))
    }

    /** V5.0.9930 — by wallet: each wallet's net SOL of the window, the creator's buys left out (mimbo's chain tape). */
    @Test fun walletsNotBuysCarryIt() {
        fun rows(vararg r: Triple<String, Double, Boolean>): Array<Any> {
            val n = r.size
            val at = LongArray(n) { now - 30_000L + it * 100L }; val sol = DoubleArray(n) { r[it].second }
            val flags = ByteArray(n) { if (r[it].third) 1 else 0 }; val wal = Array<String?>(n) { r[it].first }
            return arrayOf(at, sol, flags, wal, n)
        }
        fun spread(creator: String?, vararg r: Triple<String, Double, Boolean>) = rows(*r).let {
            com.lifecyclebot.engine.market.BuyerFlow8666.spreadOf9930(it[0] as LongArray, it[1] as DoubleArray, it[2] as ByteArray,
                @Suppress("UNCHECKED_CAST") (it[3] as Array<String?>), it[4] as Int, now, 60_000L, creator)
        }
        val w = wave(25, 75.82, 0.28, 75.82, 0.28, 31_000L, 60_000L)
        // one wallet split into ten buys is one wallet
        val oneInTen = spread(null, *Array(10) { Triple("HXos9G", 5.9, true) }, Triple("a", 0.1, true), Triple("b", 0.1, true), Triple("c", 0.1, true))!!
        assertEquals(4, oneInTen.wallets)
        assertFalse(cd.topSupport9910(w, 25, now - 2_000L, 345.0, now, oneInTen))
        // the creator's own buy is left out: mimbo's 15.98 SOL at birth with 21 small buyers is not support
        val dev = spread("8oi3cD", Triple("8oi3cD", 15.98, true), *Array(21) { Triple("w$it", 0.03, true) })!!
        assertEquals(21, dev.wallets)
        assertFalse(cd.topSupport9910(wave(22, 16.61, 0.1, 16.61, 0.1, 14_000L, 60_000L), 22, now - 2_000L, 67.0, now, dev))
        // twenty-five real buyers carry it
        val broad = spread(null, *Array(25) { Triple("w$it", 2.4, true) })!!
        assertTrue(cd.topSupport9910(w, 25, now - 2_000L, 345.0, now, broad))
    }

    @Test fun thinBuyersAtTheTopStillWait() {
        val thin = ChartDirection9607.Wave9735(4, 0.29, 0.0, 1.0, 0.0, false, 85.0, 0.5, 64_000L, 60_000L, supported9910 = true)
        assertEquals(cd.THIN_AT_TOP_REASON_9852, cd.waveWait9735(thin, 1.0))
    }

    @Test fun theSupportIsReadAtEveryLiveDoor() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        val own = src.substring(src.indexOf("internal fun ownBuyers9826("))
        assertTrue(own.contains("topSupport9910(own, v.distinctBuyers60s, v.atMs, mcapSol, nowMs, spread)"))
        assertTrue(src.contains("!w.supported9910 -> TOP_REASON_9735"))
    }
}
