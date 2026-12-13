package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as E
import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Card
import com.lifecyclebot.engine.truth.ExitEvidence9483 as Evidence
import com.lifecyclebot.v3.scoring.SellOptimizationAI as Opt
import com.lifecyclebot.v3.scoring.SellOptimizationAI.ExitStrategy as Strategy
import com.lifecyclebot.v3.scoring.SellOptimizationAI.ExitUrgency as Urgency
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.io.File

class Aate9490ExitSizingTest {
    @Test fun urgencyCannotIncreaseTheRequestedShare() {
        for (urgency in listOf(Urgency.HIGH, Urgency.CRITICAL)) {
            assertEquals(0.5, Opt.dispatchFraction9490(Strategy.MOMENTUM_EXIT, urgency, 50.0), 0.0)
            assertEquals(0.75, Opt.dispatchFraction9490(Strategy.WHALE_EXIT, urgency, 75.0), 0.0)
            assertEquals(0.5, Opt.dispatchFraction9490(Strategy.TIME_DECAY_EXIT, urgency, 50.0), 0.0)
            assertEquals(1.0, Opt.dispatchFraction9490(Strategy.STOP_LOSS, urgency, 100.0), 0.0)
            assertEquals(1.0, Opt.dispatchFraction9490(Strategy.TRAILING_LOCK, urgency, 100.0), 0.0)
        }
        assertEquals(0.2, Opt.dispatchFraction9490(Strategy.CHUNK_25, Urgency.MEDIUM, 20.0), 0.0)
        assertEquals(0.0, Opt.dispatchFraction9490(Strategy.MOMENTUM_EXIT, Urgency.MEDIUM, 50.0), 0.0)
        for (bad in listOf(-1.0, 0.0, 110.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertEquals(0.0, Opt.dispatchFraction9490(Strategy.WHALE_EXIT, Urgency.CRITICAL, bad), 0.0)
    }

    @Test fun tracesRemainInTheCorrectFamily() {
        for (reason in listOf("RAPID_TRAILING_STOP", "COINEXIT_9452_STOP_FLOOR_TRAIL_R12_50PK_35PCT",
                "PEAK_CAPTURE_TRAIL_6394_peak0_now-4", "RUNNER_DOCTRINE_TRAIL_8630"))
            assertEquals(Strategy.TRAILING_LOCK, Opt.strategyForReason7884(reason))
        assertEquals(Strategy.STOP_LOSS, Opt.strategyForReason7884("HARD_STOP_R12"))
        assertEquals(Strategy.TIME_DECAY_EXIT, Opt.strategyForReason7884("UNDERWATER_TIME_STOP_7739"))
        assertEquals(Evidence.Kind.OTHER, Evidence.kind("UNDERWATER_TIME_STOP"))
        assertEquals(Evidence.Kind.OTHER, Evidence.kind("THESIS_TIME_STOP"))
    }

    @Test fun aManualSaleIsCashButCannotTrainAnAutomaticExit() {
        val auto = Card.Row9037(1L, .1, 25.0, Double.NaN, "LIVE_FINALIZED", "TAKE_PROFIT", true)
        val card = Card.card9037(listOf(auto, auto.copy(reason = "MANUAL", pct = 56.717),
            auto.copy(reason = "PENDING_RETRY_2: manual close", pct = 44.218),
            auto.copy(reason = ""), auto.copy(trainable = false), auto.copy(sol = -0.1)))
        assertEquals(6, card.finalized)
        assertEquals(.4, card.netSol, 1e-10)
        assertEquals(2, card.manual9490)
        assertEquals(3, card.excluded9490)
        assertEquals(1, card.eligible9490.target)
    }

    @Test fun thePathOfEveryPartialMustReconcileBeforeLearning() {
        val buy = E.Buy(10,"live","p","m","x","a",1.0,0.0,BigInteger.TEN,1.0)
        val part = E.Sell(20,"live","p","m","x","b",true,BigInteger.valueOf(4),
            0.4,0.6,0.0,0.6,0.2,50.0,BigInteger.valueOf(6),0.6)
        val last = E.Sell(30,"live","p","m","x","c",false,BigInteger.valueOf(6),
            0.6,0.9,0.0,0.9,0.3,50.0,BigInteger.ZERO,0.0)
        assertEquals(0.6, Evidence.finalShare("p","m",listOf(last,part,buy))!!, 1e-10)
        for (bad in listOf(part.copy(remainingQty = BigInteger.ONE), part.copy(atMs = 9),
            part.copy(atMs = 30), part.copy(exitReason8422 = "MANUAL")))
            assertNull(Evidence.finalShare("p","m",listOf(buy,bad,last)))
    }

    @Test fun routingIsWiredAndPooledStatsHaveNoVote() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val ai = root.resolve("v3/scoring/SellOptimizationAI.kt").readText()
        assertFalse(ai.contains("TradeHistoryStore.getStats()"))
        val service = root.resolve("engine/BotService.kt").readText()
        assertTrue(service.contains("SellOptimizationAI.dispatchFraction9490("))
        assertTrue(service.contains("else if (requested9490 == 1.0)"))
        assertTrue(root.resolve("engine/Executor.kt").readText().contains("if (reason.startsWith(\"[SELL_OPT]\")) return null"))
    }
}
