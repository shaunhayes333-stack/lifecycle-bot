package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Branch-only profile (not for main): runs the native lane sheet (SpecialistBrainBridge7542.evaluate) many times on coins whose
 * tape moves between asks, so each ask rebuilds the sheet, and prints the bytes one ask makes. The CI job records the run with
 * Java Flight Recorder and prints where the bytes are made.
 */
class LaneAllocProfileTest {
    private val wallets = listOf("9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM", "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU",
        "5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1", "HN7cABqLq46Es1jh92dQQisAq662SmxELLLsHHe4YWrH")
    private val mints = listOf("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm",
        "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr", "HeLp6NuQkmYB4pYWo2zYs22mESHXPQYzXbB8n4V98jwC",
        "2qEHjDLDLbuBgRYvsxhc5D6uDWAivNFZGan56P1tpump", "CzLSujWBLFsSjncfkh59rUFqvafWcY5tzedWJSuypump",
        "9BB6NFEcjBCtnNLFko2FqVQBq8HHM13kCyYcdQbgpump", "ED5nyyWEzpPPiWimP8vYm7sD7TD3LAt3Q3gRTWHzPJBY")
    private val caps = listOf(5_000.0, 12_000.0, 35_000.0, 90_000.0, 250_000.0, 800_000.0, 2_500_000.0, 9_000_000.0)

    private fun print(ts: TokenState, k: Int, buy: Boolean, atMs: Long, base: Double) {
        val sol = 0.2 + (k % 17) * 0.03; val px = base * (1 + (k % 23) * 0.004)
        TradeTape8100.note8285(ts.mint, px, sol, sol / px, buy, TradeTape8100.SRC_HELIUS_8169, signature = "prof-${ts.mint.take(6)}-$k",
            eventMs = atMs, recvMs = atMs, wallet = wallets[k % wallets.size])
    }

    private fun coin(i: Int, now: Long): TokenState = TokenState(mints[i], symbol = "P$i", name = "Profile $i", source = "PUMP_PORTAL_WS",
        addedToWatchlistAt = now - 30 * 60_000L).apply {
        val base = caps[i] / 1.0e9
        for (k in 0 until 120) print(this, k, k % 3 != 0, now - 25 * 60_000L + k * 12_000L, base)
        lastPrice = base * 1000.0; lastPriceUpdate = now; lastPriceSource = "PUMP_PORTAL_WS"; lastMcap = caps[i]; lastLiquidityUsd = caps[i] / 4.0
        lastBuyPressurePct = 62.0; lastPriceChange5m = 4.0; lastPriceChange1h = 18.0; peakHolderCount = 140 + i * 40
    }

    private fun meter(): (() -> Long)? {
        val bean = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
        val type = runCatching { Class.forName("com.sun.management.ThreadMXBean") }.getOrNull()
        if (bean == null || type == null || !type.isInstance(bean)) return null
        val get = type.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        return { get.invoke(bean, Thread.currentThread().id) as Long }
    }

    @Test fun oneSheetAskMakesThisManyBytes() {
        assumeTrue(System.getProperty("aate.laneProfile") == "1")
        val bytes = meter() ?: return
        val now = System.currentTimeMillis()
        val coins = (0 until mints.size).map { coin(it, now) }
        repeat(3) { coins.forEach { SpecialistBrainBridge7542.evaluate(it) } }
        val lanes = coins.map { SpecialistBrainBridge7542.evaluate(it).opinions.keys.sorted().joinToString("+") }
        var k = 200
        val rounds = Integer.getInteger("aate.laneProfileRounds", 300)
        val b0 = bytes(); val t0 = System.nanoTime()
        repeat(rounds) {
            for (ts in coins) {
                val at = System.currentTimeMillis()
                print(ts, k++, k % 3 != 0, at, ts.lastMcap / 1.0e9)
                ts.lastPrice *= if (k % 2 == 0) 1.002 else 0.999
                ts.lastPriceUpdate = at
                SpecialistBrainBridge7542.evaluate(ts)
            }
        }
        val asks = rounds * coins.size
        println("LANE_PROFILE asks=$asks bytesPerAsk=${(bytes() - b0) / asks} usPerAsk=${(System.nanoTime() - t0) / 1000 / asks}")
        coins.forEachIndexed { i, ts -> println("LANE_PROFILE coin=${ts.mint.take(6)} mcap=${caps[i].toLong()} lanes=${lanes[i]}") }
    }
}
