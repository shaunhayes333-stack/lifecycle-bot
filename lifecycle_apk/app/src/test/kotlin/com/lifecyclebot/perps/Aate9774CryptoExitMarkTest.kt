package com.lifecyclebot.perps

import org.junit.Assert.*
import org.junit.Test

class Aate9774CryptoExitMarkTest {
    private val now = 200_000L
    private val spike = 712963.55
    private val real = 71.61066116
    private val mint = "SATqS9DYpLQsM2z51P4QCoqJRHa5wboV4qjJerJRUSH"

    @Test fun rushRepairNeedsItsOwnFreshSourceClock() {
        fun fix(price: Double, at: Long) =
            CryptoExitMark9774.select(spike, now, now, real, repaired = price to at)
        assertEquals(real to now - 30_000L, fix(real, now - 30_000L))
        assertNull(fix(real, now - 30_001L))
        assertNull(fix(real, now + 1))
        assertNull(fix(real, 0L))
        assertNull(fix(Math.nextUp(real), now))
        assertNull(CryptoExitMark9774.select(spike, now, now, real))
        assertNull(CryptoExitMark9774.select(spike, now, now, Double.NaN))
    }

    @Test fun selectedQuoteKeepsItsTimeAndCannotBorrowAnotherPrice() {
        assertEquals(real to now - 60_000L,
            CryptoExitMark9774.select(spike, now, now, real, real to now - 60_000L, 75.0 to now))
        assertNull(CryptoExitMark9774.select(spike, now, now, real, real to now - 60_001L))
        assertEquals(real to now - 5, CryptoExitMark9774.select(real, now - 5, now, real))
        assertNull(CryptoExitMark9774.select(real, now + 1, now, real))
        assertNull(CryptoExitMark9774.select(real, now - 60_001L, now, real))
    }

    private val sink = object : CryptoAltTrader.ExitSink8883 {
        override fun warn(msg: String) {}
        override fun label(name: String) {}
        override fun forensic(event: String, detail: String) {}
        override fun published(p: CryptoAltTrader.AltPosition) {}
    }

    private fun tick(price: Double, key: String = mint, age: Long = 5L, initial: Boolean = false,
                     current: Double = price): CryptoAltTrader.ExitTick8883 {
        val p = CryptoAltTrader.AltPosition(
            id = "rush", market = PerpsMarket.DYN, dynSymbol = "RUSH", dynMint = mint,
            direction = PerpsDirection.LONG, isSpot = true, isPaper = true,
            canonicalAssetKey = "solana|$mint", markAssetKey = key,
            markUpdatedAtMs = System.currentTimeMillis() - age, entryPrice = 71.84609445306276,
            currentPrice = current, sizeSol = 1.0, leverage = 1.0,
            takeProfitPrice = 75.618014, stopLossPrice = 69.0, aiScore = 80, aiConfidence = 80,
            reasons = emptyList(),
        )
        return CryptoAltTrader.exitTick8883(p.id, p, price, key, initial, sink)
    }

    @Test fun rawPriceMustMatchThePositionAndItsFreshCaseSensitiveMint() {
        for (v in listOf(tick(spike, current = real), tick(76.0, mint.lowercase()),
            tick(76.0, age = 60_001L), tick(76.0, age = -60_000L))) {
            assertEquals(CryptoAltTrader.ExitAct8883.HOLD, v.act)
            assertEquals("MARK_BASIS_WAIT_9774", v.kind)
        }
        assertTrue(tick(76.0, age = 60_001L, initial = true).strikeAfter)
    }

    @Test fun bothBooksValidateRestoredAndNewMarksBeforeUse() {
        fun source(file: String) = java.io.File("src/main/kotlin/com/lifecyclebot/perps/$file.kt").readText()
        val book = source("CryptoAltTrader")
        val twin = source("CryptoTwin8883")
        assertTrue(book.contains("positions[pos.id] === pos && cachedDynamicMark9774(pos, nowMs)"))
        assertTrue(book.contains("dynamicExitMark9774(position, refreshedPrice, observedAt8866)"))
        assertTrue(twin.contains("CryptoAltTrader.cachedDynamicMark9774(pos, nowMs)"))
        assertTrue(twin.contains("CryptoAltTrader.dynamicExitMark9774(pos, m.price, m.observedAtMs)"))
        assertTrue(twin.contains("CryptoAltTrader.dynamicExitMark9774(g.pos, it.price, it.observedAtMs)"))
    }

    @Test fun actualProfitStopAndTwoStrikeControlsSurvive() {
        assertEquals("HARD_TP", tick(76.0).kind)
        assertEquals("HARD_SL", tick(68.1).kind)
        assertEquals(CryptoAltTrader.ExitAct8883.CLOSE, tick(60.0).act)
        assertEquals("TICK_FLOOR_PHANTOM", tick(30.0).kind)
        assertEquals(CryptoAltTrader.ExitAct8883.CLOSE, tick(30.0, initial = true).act)
    }
}
