package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9773 — a coin bought under the flat depth line is not sold as a collapse unless its own depth has fallen. */
class Aate9773DepthCollapseTest {
    private fun held(entryLiq: Double, nowLiq: Double) = TokenState(mint = "Depth9773aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", symbol = "D").also {
        it.position = Position(qtyToken = 1.0, entryPrice = 1.0, entryTime = System.currentTimeMillis() - 4_000L, costSol = 0.06,
            entryLiquidityUsd = entryLiq)
        it.lastPrice = 1.0
        it.lastLiquidityUsd = nowLiq
    }
    private fun exit(ts: TokenState, type: ModeRouter.TradeType) = ModeSpecificExits.getExitRecommendation(ts, type, 0.0, 4_000L)

    @Test fun aGraduationBuyIsNotSoldOnTheDepthItWasBoughtOn() {
        assertFalse("2krFa5: bought at 1157, still 1157", exit(held(1_156.64, 1_156.64), ModeRouter.TradeType.GRADUATION).shouldExit)
        assertTrue("its depth more than halved", exit(held(1_156.64, 500.0), ModeRouter.TradeType.GRADUATION).shouldExit)
        assertTrue("a real pool that emptied", exit(held(12_000.0, 2_000.0), ModeRouter.TradeType.GRADUATION).shouldExit)
    }

    @Test fun aFreshLaunchIsReadTheSameWay() {
        assertFalse(exit(held(739.0, 760.0), ModeRouter.TradeType.FRESH_LAUNCH).shouldExit)
        assertTrue(exit(held(4_000.0, 1_200.0), ModeRouter.TradeType.FRESH_LAUNCH).shouldExit)
    }

    @Test fun whatWasSoldBeforeWithoutAnEntryDepthStillIs() {
        assertTrue("entry depth not on file", ModeSpecificExits.depthCollapsed9773(0.0, 1_157.0, 3_000.0))
        assertTrue("entry depth not a number", ModeSpecificExits.depthCollapsed9773(Double.NaN, 1_157.0, 3_000.0))
        assertTrue("nothing left", ModeSpecificExits.depthCollapsed9773(1_157.0, 0.0, 3_000.0))
        assertFalse("above the line, as before", ModeSpecificExits.depthCollapsed9773(9_000.0, 3_000.0, 3_000.0))
        assertFalse("not a number, as before", ModeSpecificExits.depthCollapsed9773(9_000.0, Double.NaN, 3_000.0))
    }

    @Test fun thePriceStopsOfBothPlansAreUnchanged() {
        assertTrue(ModeSpecificExits.getExitRecommendation(held(1_157.0, 1_157.0), ModeRouter.TradeType.GRADUATION, -15.1, 4_000L).shouldExit)
        assertTrue(ModeSpecificExits.getExitRecommendation(held(739.0, 739.0), ModeRouter.TradeType.FRESH_LAUNCH, -12.1, 4_000L).shouldExit)
    }
}
