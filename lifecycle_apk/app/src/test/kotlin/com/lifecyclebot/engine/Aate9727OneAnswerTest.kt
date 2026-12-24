package com.lifecyclebot.engine

import com.lifecyclebot.engine.DecisionAnswers9727.Metric
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.HeliusSwapCandles7819
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner, 24 December: "one answer for the same metric should answer all subsequent questions on the same metric in that decision." */
class Aate9727OneAnswerTest {
    private val coin = "OneAnswerCoin9727pump"

    @Test fun `the first answer serves every later question of the decision and ends with it`() {
        var asked = 0
        fun birth() = DecisionAnswers9727.of(Metric.BIRTH, coin) { asked++; 100L + asked }
        DecisionAnswers9727.decide(coin) { repeat(5) { assertEquals(101L, birth()) } }
        assertEquals(1, asked)
        DecisionAnswers9727.decide(coin) { assertEquals("the next decision asks again", 102L, birth()) }
        birth(); birth()
        assertEquals("outside a decision nothing is kept", 4, asked)
    }

    @Test fun `unknown is one answer too and is asked again once evidence was applied`() {
        var held: Long? = null
        var asked = 0
        fun birth() = DecisionAnswers9727.of(Metric.BIRTH, coin) { asked++; held }
        DecisionAnswers9727.decide(coin) {
            repeat(3) { assertNull(birth()) }
            assertEquals(1, asked)
            held = 7L
            DecisionAnswers9727.renew()
            assertEquals(7L, birth())
        }
    }

    @Test fun `another coin, row or price is another question`() {
        var asked = 0
        val a = Any(); val b = Any()
        fun key(mint: String, row: Any, price: Long) = DecisionAnswers9727.of(Metric.INPUT_KEY, mint, row, price) { asked++; asked.toLong() }
        DecisionAnswers9727.decide(coin) {
            assertEquals(1L, key(coin, a, 1L)); assertEquals(1L, key(coin, a, 1L))
            assertEquals("a new price", 2L, key(coin, a, 2L))
            assertEquals("another row", 3L, key(coin, b, 2L))
            assertEquals("another coin is never answered from this one", 4L, key("Other", b, 2L))
            DecisionAnswers9727.decide("Other") { assertEquals(5L, key("Other", b, 2L)) }
            assertEquals("the outer decision resumes with its own answers", 3L, key(coin, b, 2L))
        }
    }

    @Test fun `a step inside the decision joins it, and a waiting pass does not act on what it knew before`() {
        var asked = 0
        fun birth() = DecisionAnswers9727.of(Metric.BIRTH, coin) { asked++; asked.toLong() }
        DecisionAnswers9727.decide(coin) {
            birth()
            DecisionAnswers9727.decide(coin) { assertEquals(1L, birth()) }
            assertEquals(1L, birth())
            Thread.sleep(DecisionAnswers9727.INSTANT_MS + 50L)
            assertEquals(2L, birth())
        }
    }

    @Test fun `another thread never sees this decision's answers`() {
        DecisionAnswers9727.decide(coin) {
            DecisionAnswers9727.of(Metric.BIRTH, coin) { 1L }
            var other: Long? = null
            Thread { other = DecisionAnswers9727.of(Metric.BIRTH, coin) { 2L } }.apply { start(); join() }
            assertEquals(2L, other)
        }
    }

    private fun fields(sheet: Any): Map<String, String> = sheet.javaClass.declaredFields
        .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        .associate { it.isAccessible = true; it.name to it.get(sheet).toString() }

    @Test fun `the gates of one decision read one stage and one feature sheet, and a new price is read anew`() {
        val now = System.currentTimeMillis()
        val ts = com.lifecyclebot.data.TokenState("DecisionSheet9727" + "1".repeat(23) + "pump", symbol = "ONE", name = "One")
        fun price(p: Double, at: Long) { ts.lastPrice = p; ts.lastPriceUpdate = at; ts.lastMcap = p * 1e9; ts.lastLiquidityUsd = 9_000.0 }
        price(1e-5, now)
        fun gate(at: Long) = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, at) to TokenMetricStageRouter.snapshot(ts, at)
        DecisionAnswers9727.decide(ts.mint) {
            val first = gate(now)
            val (asked, _) = DecisionAnswers9727.counts()
            for (ms in 1L..20L) {
                val next = gate(now + ms)
                assertEquals("every field of the sheet", fields(first.first), fields(next.first))   // each lane holds its own copy
                assertTrue("one stage", first.second === next.second)
            }
            assertEquals("nothing was read again", asked, DecisionAnswers9727.counts().first)
            price(2e-5, now + 21L)
            assertFalse("a new price is a new stage read", first.second === gate(now + 21L).second)
        }
    }

    @Test fun `a tape is binned again only while its last minute is open`() {
        val minute = 28_000_000L * 60_000L
        assertFalse(HeliusSwapCandles7819.minuteClosed9727(minute + 59_999L, minute + 59_999L))
        assertTrue(HeliusSwapCandles7819.minuteClosed9727(minute + 59_999L, minute + 60_000L))
    }

    @Test fun `a buyer book is copied exactly when it can answer`() {
        val now = 1_800_000_000_000L
        fun p(at: Long, sol: Double) = BuyerFlow8666.Print(at, "w", sol, true)
        for (rows in listOf(
            listOf(p(now - 5_000L, 1.0)), listOf(p(now - BuyerFlow8666.FRESH_MS, 1.0)), listOf(p(now - BuyerFlow8666.FRESH_MS - 1L, 1.0)),
            listOf(p(now - 5_000L, 0.0)), listOf(p(now - 5_000L, Double.NaN)), listOf(p(now + 60_000L, 1.0)),
            listOf(p(now - 100_000L, 1.0), p(now - 1_000L, 1.0)), emptyList(),
        )) {
            val answers = BuyerFlow8666.calculate(rows, now, allowFutureSkew = true) != null
            assertEquals("$rows", answers, rows.any { BuyerFlow8666.freshPrint9727(it, now) })
        }
        assertNotNull(BuyerFlow8666.calculate(listOf(p(now - 1L, 1.0)), now, allowFutureSkew = true))
    }
}
