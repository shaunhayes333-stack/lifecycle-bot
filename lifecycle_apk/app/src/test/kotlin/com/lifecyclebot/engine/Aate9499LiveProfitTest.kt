package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.sell.ProtectiveExitClass7807
import org.junit.Assert.*
import org.junit.Test

class Aate9499LiveProfitTest {
    private fun token(lane: String): TokenState {
        val mint = "Return9499_${lane}_${System.nanoTime()}"
        return TokenState(mint, symbol = "FIXTURE", position = Position(qtyToken = 100.0, entryPrice = 1.0,
            costSol = 1.0, entryTime = System.currentTimeMillis() - 120_000L, tradingMode = lane,
            isPaperPosition = false, positionId = "LIVE:$mint",
            entryLiquidityUsd = 1_000_000.0), lastPrice = 1.0, lastPriceUpdate = System.currentTimeMillis(),
            lastLiquidityUsd = 1_000_000.0)
    }

    @Test fun retainedFailuresAndGatesAreNotCutToTheAdvisoryPrompt() {
        val sweep = DefectSweep8433
        val counters = sweep.fromCounters8433((1..56).associate { "PRICE_FAILED_$it" to it.toLong() })
        val all = sweep.render8433(emptyList(), counters, counters.size)
        assertEquals(56, all.lines().size)
        assertTrue(all.contains("where=PRICE_FAILED_1 count=1"))
        assertEquals(12, sweep.render8433(emptyList(), counters).lines().size)
    }

    @Test fun actualRunnerProtectsTheNetFloorDespiteAQuietRawFeed() {
        val ts = token("MOONSHOT")
        val now = System.currentTimeMillis()
        LiveProfitFixture9465(ts).use { f ->
            val reasons = mutableListOf<String>()
            fun step(net: Double, offset: Long): Double? {
                f.mark(net, 150.0, now - 1000L + offset)
                ts.lastPriceUpdate = now - 60_000L
                val p = P.rapidProfit9499(ts, now)!!
                LiveProfitLock9499.offer(ts, p, now) { _, fraction, r ->
                    assertEquals(1.0, fraction, 0.0)
                    reasons.add(r)
                }
                return LiveProfitLock9499.saved(p, now)
            }
            assertNull(step(2.0, 0))
            assertEquals(8.4, step(21.0, 1)!!, 1e-6)
            assertEquals(24.0, step(60.0, 2)!!, 1e-6)
            assertEquals(24.0, step(30.0, 3)!!, 1e-6)
            assertTrue(reasons.isEmpty())
            step(22.0, 4)
            val r = reasons.single()
            assertTrue(CoinExit9452.ownReason9452(r))
            assertTrue(LiveProfitLock9499.validRequest(ts, r))
            val veto = com.lifecyclebot.engine.truth.MissingMarkExitVeto6835
            assertTrue(veto.heldLock9499(ts, r)!!.allow)
            assertNull(veto.heldLock9499(ts, "PROFIT_LOCK"))
            assertFalse(veto.heldLock9499(ts, r + "0")!!.allow)
            assertEquals(ProtectiveExitClass7807.Priority.PROFIT_PROTECTION, ProtectiveExitClass7807.of(r))
            assertFalse(ProtectiveExitClass7807.isEmergency(r))
            assertNull(CoinExit9452.defer9452(ts, r))
            val arb = ExitTruthArbiter8144
            val input = ExitTruthArbiter8144.Inputs8144("", "", true, 60.0, false, 22.0, 1.0, 1.0, true)
            val floor = ExitTruthArbiter8144.Intent8144(r, 1.0)
            val hard = ExitTruthArbiter8144.Intent8144("COINEXIT_9452_HARD_STOP_R15", 1.0)
            assertEquals(r, arb.decide8144(listOf(floor), input).act?.reason)
            assertEquals(hard.reason, arb.decide8144(listOf(floor,hard), input).act?.reason)
            step(40.0, 5)
            assertFalse(veto.heldLock9499(ts, r)!!.allow)
            assertFalse(LiveProfitLock9499.validRequest(ts, r))
            f.loseQuote()
            assertNull(P.rapidProfit9499(ts, now))
            assertFalse(LiveProfitLock9499.validRequest(ts, r))
            assertTrue(LiveProfitLock9499.validRequest(ts, "MANUAL"))
            assertTrue(LiveProfitLock9499.validRequest(ts, hard.reason))
        }
    }

    @Test fun simultaneousBreachesCannotShareDispatchAuthority() {
        val x = token("QUALITY")
        val y = token("QUALITY")
        val now = System.currentTimeMillis()
        fun crossing(ts: TokenState, f: LiveProfitFixture9465): String {
            f.mark(12.0, 12.0, now - 250)
            LiveProfitLock9499.offer(ts, P.rapidProfit9499(ts, now), now) { _,_,_ -> fail() }
            f.mark(0.1, 0.1, now - 100)
            var request = ""
            LiveProfitLock9499.offer(ts, P.rapidProfit9499(ts, now), now) { _,_,r -> request = r }
            assertTrue(request.isNotBlank())
            return request
        }
        LiveProfitFixture9465(x).use { a ->
            LiveProfitFixture9465(y).use { b ->
                val one = crossing(x, a)
                val two = crossing(y, b)
                assertTrue(LiveProfitLock9499.validRequest(x, one))
                assertTrue(LiveProfitLock9499.validRequest(y, two))
                assertFalse(LiveProfitLock9499.validRequest(x, two))
                assertFalse(LiveProfitLock9499.validRequest(y, one))
            }
        }
    }

    @Test fun smallGainsFollowTheExistingDynamicStopWithoutLoweringItsArm() {
        val ts = token("QUALITY")
        val now = System.currentTimeMillis()
        LiveProfitFixture9465(ts).use { f ->
            f.mark(2.0, 20.0, now - 1000)
            val low = P.rapidProfit9499(ts, now)!!
            LiveProfitLock9499.offer(ts, low, now) { _,_,_ -> fail() }
            assertNull(LiveProfitLock9499.saved(low, now))
            f.mark(4.5, 13.0, now - 900)
            val high = P.rapidProfit9499(ts, now)!!
            LiveProfitLock9499.offer(ts, high, now) { _,_,_ -> fail() }
            val saved = LiveProfitLock9499.saved(high, now)!!
            assertTrue(saved > 0.0 && saved < 4.5)
            f.mark(0.1, 13.0, now - 800)
            var reason = ""
            LiveProfitLock9499.offer(ts, P.rapidProfit9499(ts, now), now) { _,_,r -> reason = r }
            assertTrue(reason.contains("PROFIT_LOCK"))
            f.mark(0.1, 13.0, now - 750, "")
            assertFalse(LiveProfitLock9499.validRequest(ts, reason))
            f.mark(0.1, 13.0, now - 700, "different_lot")
            assertFalse(LiveProfitLock9499.validRequest(ts, reason))
        }
    }
}
