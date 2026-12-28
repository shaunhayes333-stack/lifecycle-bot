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
            val climb = mutableListOf<Double>()
            var net0 = 0.0
            fun step(net: Double, offset: Long): Double? {
                net0 = net
                f.mark(net, 150.0, now - 1000L + offset)
                ts.lastPriceUpdate = now - 60_000L
                val p = P.rapidProfit9499(ts, now)!!
                LiveProfitLock9499.offer(ts, p, now) { _, fraction, r ->
                    // V5.0.9786 (R250): the quarter is banked on the climb; the whole floor still sells everything.
                    if (RunnerBank9499.bank(r)) { assertEquals(0.25, fraction, 0.0); climb.add(net0) }
                    else { assertEquals(1.0, fraction, 0.0); reasons.add(r) }
                }
                return LiveProfitLock9499.saved(p, now)
            }
            assertNull(step(2.0, 0))
            assertEquals(13.65, step(21.0, 1)!!, 1e-6)
            assertEquals(39.0, step(60.0, 2)!!, 1e-6)
            assertEquals(39.0, step(59.0, 3)!!, 1e-6)
            assertTrue(reasons.isEmpty())
            assertEquals("one quarter on the climb, at the first mark past +25 %", listOf(60.0), climb)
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
            step(61.0, 5)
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

    @Test fun stalePositiveChangeBeforeALossCannotBecomeTheTriggerGain() {
        val S = com.lifecyclebot.engine.truth.StopFill9441
        val points = listOf(9_000L to 1.1f, 24_000L to 1.09f, 31_000L to -39.2f)
        val row = S.row9465(points, 30_300L, 33_003L,
            com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST, -39.198950, 1.0, 0.608, 1.0, 1.0)
        assertTrue(row[0].isNaN())
        assertTrue(row[2].isNaN())
        assertEquals(2703.0, row[3], 0.0)
    }

    @Test fun manualWinnerPathsCannotBecomeAutomaticFullExits() {
        for ((path, expected) in listOf(
            listOf(-6.0, 11.2, 13.6, 7.1, 82.6, 84.9, 86.2, 84.2) to 56.03,
            listOf(-4.1, 20.7, 34.5, 23.3, 29.0, 49.0, 42.0, 41.4) to 31.85,
            listOf(-11.6, 12.5, 1.6, 15.1, 5.1, 24.8, 27.0, 53.1, 80.8, 71.7) to 52.52
        )) {
            val ts = token(if (expected == 52.52) "MOONSHOT" else "SHITCOIN")
            val now = System.currentTimeMillis()
            val banks = mutableListOf<Double>()
            LiveProfitFixture9465(ts).use { fixture ->
                path.forEachIndexed { i, net ->
                    fixture.mark(net, net, now - 1000L + i)
                    val p = P.rapidProfit9499(ts, now)!!
                    LiveProfitLock9499.offer(ts, p, now) { _,fraction,reason ->
                        assertEquals(0.25, fraction, 0.0)
                        assertTrue(RunnerBank9499.bank(reason))
                        banks.add(net)
                    }
                    if (i == path.lastIndex) assertEquals(expected, LiveProfitLock9499.saved(p, now)!!, 1e-5)
                }
            }
            // V5.0.9786 (R250): the quarter is banked on the climb at the first mark past +25 %, then a break may bank again.
            assertEquals(path.first { it >= RunnerBank9499.ARM }, banks.first(), 0.0)
            assertTrue(banks.size <= 2)
            if (expected == 31.85) assertEquals(listOf(34.5, 23.3), banks)
            if (expected == 56.03) assertEquals(listOf(82.6), banks)
        }
    }

    @Test fun aQuarterRequiresAPositiveVerifiedBreakAndCannotEscalateToAFullExit() {
        val ts = token("SHITCOIN")
        val now = System.currentTimeMillis()
        LiveProfitFixture9465(ts).use { f ->
            val calls = mutableListOf<String>()
            fun mark(pct: Double, ms: Long): Double? {
                f.mark(pct, 170.0, now - 1000 + ms)
                val p = P.rapidProfit9499(ts, now)!!
                LiveProfitLock9499.offer(ts, p, now) { _, portion, reason ->
                    assertEquals(0.25, portion, 0.0)
                    calls.add(reason)
                }
                return RunnerBank9499.display(ts, p, now)
            }
            assertNull(mark(24.0, 0))
            val first = mark(25.0, 1)!!
            assertTrue(first in 17.49..24.99)
            // V5.0.9786 (R250): the quarter is offered on the climb from +25 %, once inside the retry window.
            assertTrue(calls.size <= 1)
            val raised = mark(60.0, 2)!!
            assertTrue(raised > first)
            assertEquals(1, calls.size)
            assertEquals(raised, mark(45.0, 3)!!, 1e-9)
            mark(45.0, 4)
            assertEquals(2, calls.size)
            val r = calls.last()
            assertTrue(ProfitExitTruth8163.profitTaking(r))
            assertFalse(CoinExit9452.partialHeld9452(ts, r))
            assertTrue(RunnerBank9499.valid(ts, r, 0.25, 25_000_000L))
            assertFalse(RunnerBank9499.valid(ts, r, 0.25, 25_000_001L))
            assertFalse(RunnerBank9499.valid(ts, r, 1.0))
            assertFalse(LiveProfitLock9499.validRequest(ts, r))
            val x = ExitTruthArbiter8144.Intent8144(r, 0.25)
            val hard = ExitTruthArbiter8144.Intent8144("COINEXIT_9452_HARD_STOP_R15", 1.0)
            val input = ExitTruthArbiter8144.Inputs8144("", "", true, 60.0, false, 45.0, 1.0, 1.0, true)
            assertEquals(0.25, ExitTruthArbiter8144.decide8144(listOf(x), input).act!!.fraction, 1e-9)
            assertEquals(hard.reason, ExitTruthArbiter8144.decide8144(listOf(x, hard), input).act!!.reason)
            mark(61.0, 5)
            assertFalse(RunnerBank9499.valid(ts, r, 0.25))
            mark(45.0, 6)
            assertEquals(3, calls.size)
            val next = calls.last()
            assertTrue(RunnerBank9499.valid(ts, next, 0.25))
            f.confirmQuarter9499()
            assertFalse(RunnerBank9499.valid(ts, next, 0.25))
            assertFalse(RunnerBank9499.valid(ts, r, 0.25))
        }
    }

    @Test fun anUnrelatedChartCannotLendItsPoolToAnExtremeSaleEstimate() {
        val ts = token("MOONSHOT")
        ts.lastPricePoolAddr = "9465-fixture-pool"
        val now = System.currentTimeMillis()
        LiveProfitFixture9465(ts).use { f ->
            f.mark(8900.0, 8900.0, now - 900L)
            val missing = P.view(ts, now)
            assertFalse(missing.basisOk)
            assertEquals("PRICE_BASIS_UNPROVEN_EXTREME_RATIO_7349", missing.basisReason)
            assertFalse(com.lifecyclebot.engine.truth.MarkIdentityExecutionGate7230.isExecutionSuppressed7243(ts.mint))
            assertNull(P.rapidProfit9499(ts, now))
            f.mark(8900.0, 8900.0, now - 700L, reservePool9499 = "9465-fixture-pool")
            val exact = P.view(ts, now)
            assertTrue(exact.basisReason, exact.basisOk)
            // Venue identity alone cannot corroborate a one-tick jump.
            assertNull(P.rapidProfit9499(ts, now))
        }
    }

    @Test fun aContradictoryPoolStillSuppressesTheMintUntilIndependentRepair() {
        val ts = token("MOONSHOT")
        ts.lastPricePoolAddr = "9465-fixture-pool"
        val now = System.currentTimeMillis()
        LiveProfitFixture9465(ts).use { f ->
            f.mark(8900.0, 8900.0, now - 800L, reservePool9499 = "9465-fixture-POOL")
            assertFalse(P.view(ts, now).basisOk)
            assertTrue(com.lifecyclebot.engine.truth.MarkIdentityExecutionGate7230.isExecutionSuppressed7243(ts.mint))
            f.mark(8900.0, 8900.0, now - 700L, reservePool9499 = "9465-fixture-pool")
            assertFalse(P.view(ts, now).basisOk)
            assertNull(P.rapidProfit9499(ts, now))
        }
    }

    @Test fun runnerCanClimbThroughSixRungsAndOnlyExitOnRetracement() {
        val ts = token("MOONSHOT")
        val tiers = RunnerGrab7967.TIERS_7967
        val now = System.currentTimeMillis()
        val moves = listOf(50.0,100.0,210.0,400.0,700.0,900.0,1600.0,2900.0,5000.0,8900.0,
            9900.0,16500.0,29900.0)
        val offers = mutableListOf<String>()
        val climb = mutableListOf<Double>()
        val rungs = linkedSetOf<Int>()
        LiveProfitFixture9465(ts).use { f ->
            fun tick(net: Double, index: Int): Double {
                f.mark(net, net, now - 1000L + index, reservePool9499 = "9465-fixture-pool")
                val p = requireNotNull(P.rapidProfit9499(ts, now)) {
                    "rung $index net=$net basis=" + P.view(ts, now).basisReason
                }
                LiveProfitLock9499.offer(ts, p, now) { _,_,reason -> if (RunnerBank9499.bank(reason)) climb.add(net) else offers.add(reason) }
                return LiveProfitLock9499.saved(p, now)!!
            }
            var floor = 0.0
            moves.forEachIndexed { i, net ->
                val next = tick(net, i)
                assertTrue(next > floor)
                floor = next
                rungs.add(SpikeCapture7943.tierReached(net, tiers))
            }
            assertEquals((0..6).toSet(), rungs)
            assertTrue(offers.isEmpty())
            // V5.0.9786 (R250): one quarter banked on the climb, at the first rung; the whole position rides on.
            assertEquals(listOf(50.0), climb)
            assertEquals(19400.0, floor, 1e-5)
            tick(floor - 1.0, moves.size)
            assertEquals(1, offers.size)
            assertTrue(LiveProfitLock9499.validRequest(ts, offers.single()))
        }
    }

    @Test fun manualSalesAndOppositeSignsCannotBeCreditedAsAutomatedRunnerWins() {
        val r = com.lifecyclebot.engine.truth.RunnerFunnel8297
        val e = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope(
            "receipt", 1L, 0.01, 41.0, "mint", "MOONSHOT", "lot", "LIVE", "LIVE_FINALIZED",
            exitReason = "RUNNER_DOCTRINE_TRAIL_8630")
        assertTrue(r.automatic9499(e))
        val exact = e.copy(entrySetup = RunnerGrabLane8343.SETUP_8343)
        assertTrue(RunnerGrabLane8343.ownClose9499(exact))
        assertFalse(RunnerGrabLane8343.ownClose9499(e))
        assertFalse(RunnerGrabLane8343.ownClose9499(exact.copy(exitReason = "MANUAL")))
        assertFalse(RunnerGrabLane8343.ownClose9499(exact.copy(learningEligible = false)))
        val profiles = ExitProfile7955
        val key = profiles.lotKey9499("m", "lot1", false)
        assertNotEquals(key, profiles.lotKey9499("m", "lot2", false))
        assertNotEquals(key, profiles.lotKey9499("m", "lot1", true))
        assertTrue(profiles.timeToPeak9499(50.0, null, 100L, 100000L).isNaN())
        assertTrue(profiles.timeToPeak9499(51.0, 50.0 to 60100L, 100L, 100000L).isNaN())
        assertEquals(1.0, profiles.timeToPeak9499(50.0, 50.0 to 60100L, 100L, 100000L), 0.0)
        for (other in listOf(e.copy(exitReason = "MANUAL"), e.copy(exitReason = "USER_CLOSE"),
            e.copy(exitReason = ""), e.copy(realizedPnlSol = -0.01), e.copy(proofState = "PENDING"),
            e.copy(mode = "unknown"), e.copy(terminal = false))) assertFalse(r.automatic9499(other))
        assertEquals("UNKNOWN", r.outcome8297(-5.0, Double.NaN).name)
        assertEquals("UNKNOWN", r.outcome8297(0.0, 2.0).name)
    }
}
