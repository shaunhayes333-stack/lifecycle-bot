package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.ui.PilotTickerView9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9765 — a coin's lanes answer once until something about the coin changes; the pilot bar scrolls on the shared clock. */
class Aate9765OneAnswerTest {
    private val wallets = listOf("9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM", "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU")

    private fun print(ts: TokenState, k: Int, buy: Boolean, atMs: Long) {
        val sol = 0.2 + k * 0.01; val px = 4.0e-8 * (1 + k * 0.004)
        TradeTape8100.note8285(ts.mint, px, sol, sol / px, buy, TradeTape8100.SRC_HELIUS_8169, signature = "one-answer-${ts.mint.take(5)}-$k",
            eventMs = atMs, recvMs = atMs, wallet = wallets[k % 2])
    }

    private fun coin(mint: String, now: Long): TokenState = TokenState(mint, symbol = "ONE", name = "One", source = "PUMP_PORTAL_WS",
        addedToWatchlistAt = now - 120_000L).apply {
        for (k in 0 until 40) print(this, k, k % 3 != 0, now - 80_000L + k * 1_900L)
        lastPrice = 7.0e-6; lastPriceUpdate = now; lastPriceSource = "PUMP_PORTAL_WS"; lastMcap = 7_000.0; lastLiquidityUsd = 9_000.0
    }

    @Test fun theAnswerAfterATradeIsKeptUntilTheNextTrade() {
        val now = System.currentTimeMillis()
        val ts = coin("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", now)
        SpecialistBrainBridge7542.evaluate(ts)   // the first look may open a hand-off, which adds a reading lane
        print(ts, 41, true, System.currentTimeMillis())
        val first = SpecialistBrainBridge7542.evaluate(ts)
        assertSame("the same question about an unchanged coin runs the lanes once", first, SpecialistBrainBridge7542.evaluate(ts))
        assertEquals("the lanes read the tape's own pressure", ts.buyPressureObservedAtMs8084 > 0L, true)
        Thread.sleep(5)
        print(ts, 42, false, System.currentTimeMillis())
        assertNotSame("a new trade is a new question", first, SpecialistBrainBridge7542.evaluate(ts))
    }

    @Test fun thePilotBarKeepsItsTextAndDrawsOnTheSharedClock() {
        assertEquals(3f, PilotTickerView9765.next9765(0f, 3f, 500f, 300f), 0f)
        assertEquals("in again from the right edge", -300f, PilotTickerView9765.next9765(499f, 3f, 500f, 300f), 0f)
        val layout = File("src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("<com.lifecyclebot.ui.PilotTickerView9765"))
        assertTrue("no full-rate marquee on the main screen", !layout.contains("android:ellipsize=\"marquee\""))
    }

    @Test fun aBorrowedThreadIsChargedUnderTheLaneThatUsedIt() {
        val clock = com.lifecyclebot.util.SharedClock9730; val before = clock.laneChange9765
        val seen = java.util.concurrent.ConcurrentLinkedQueue<String>()
        try {
            clock.laneChange9765 = Runnable { seen += Thread.currentThread().name }
            val lane = clock.lane("meter-lane-9765"); val ran = java.util.concurrent.CountDownLatch(1)
            lane.execute { ran.countDown() }
            assertTrue(ran.await(5, java.util.concurrent.TimeUnit.SECONDS))
            lane.shutdown(); lane.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)
            val end = System.currentTimeMillis() + 3_000L
            while ("meter-lane-9765" !in seen && System.currentTimeMillis() < end) Thread.sleep(5)
            assertTrue("settled before the lane's name goes on", seen.any { it != "meter-lane-9765" })
            assertTrue("and settled again while the lane's name is still on it", "meter-lane-9765" in seen)
        } finally { clock.laneChange9765 = before }
        assertEquals("AATE-Entry-#", AllocOwner9462.family9462("AATE-Entry-12"))
        val t = Thread.currentThread(); val was = t.name
        try { t.name = "a-1"; assertEquals("a-#", AllocOwner9462.familyNow9765()); t.name = "b-22"; assertEquals("b-#", AllocOwner9462.familyNow9765()) } finally { t.name = was }
    }
}
