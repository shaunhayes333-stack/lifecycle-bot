package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexCombiner9122 as Cortex
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9122CortexCombinerTest {
    @Test fun actualV3RefusalReplacesAnEarlierScoreOnThisMintOnly() {
        val coordinator = com.lifecyclebot.engine.cortex.CortexCoinStack9287
        var calls = 0
        coordinator.runV3("Case","LIVE") { calls++; com.lifecyclebot.v3.V3Decision.Watch(65,70) }
        val first = coordinator.v3("Case","LIVE",System.currentTimeMillis())!!
        assertEquals(65,first.score)
        assertNull(coordinator.v3("case","LIVE",System.currentTimeMillis()))
        assertNull(coordinator.v3("Case","PAPER",System.currentTimeMillis()))
        assertNull(coordinator.v3("Case","LIVE",first.available - 1))
        coordinator.runV3("Case","LIVE") { calls++; com.lifecyclebot.v3.V3Decision.BlockFatal("unsafe") }
        val second = coordinator.v3("Case","LIVE",System.currentTimeMillis())!!
        assertEquals("FATAL",second.state)
        assertNull(second.score)
        assertEquals(2,calls)
        assertFalse(coordinator.supportsStack(JSONObject().put("v3State","FATAL").put("v4Level","STABLE")))
        val watch = JSONObject().put("v3State","WATCH").put("v3Score",65)
        assertFalse(coordinator.supportsStack(watch))
        assertFalse(coordinator.supportsStack(watch.put("v4Level","CRITICAL")))
        assertTrue(coordinator.supportsStack(watch.put("v4Level","MODERATE")))
    }

    @Test fun nativeGradeRequiresThisDecisionsFacts() {
        val a = JSONObject().put("assetId","Aa").put("lane","CORE").put("atMs",100L)
        assertEquals("NATIVE_UNKNOWN", Cortex.read(a))
        a.put("sc9121",JSONObject().put("native.eligible",1))
        assertEquals("FORECAST_UNKNOWN",Cortex.read(a))
        a.put("pred",-1); assertEquals("NO_FORECAST_EDGE",Cortex.read(a))
        a.put("pred",8); assertEquals("NATIVE_READY",Cortex.read(a))
    }

    @Test fun aPriorWinAtAFourTimesCheaperEntryCannotPromoteTheReentry() {
        val entry = JSONObject().put("entryPrice",1).put("entryLiq",10_000).put("entryMcap",50_000)
        assertTrue(Cortex.comparable(entry,1.02,10_200.0,51_000.0))
        assertFalse(Cortex.comparable(entry,4.33,10_200.0,51_000.0))
        assertFalse(Cortex.comparable(entry,1.02,Double.NaN,51_000.0))
        assertFalse(Cortex.comparable(entry,1.02,10_200.0,200_000.0))
        assertEquals("NATIVE_READY",Cortex.grade(true,8.0,20.0,false))
        assertEquals("PRIOR_LIVE_LOSS",Cortex.grade(true,8.0,-7.0,true))
        assertEquals("NO_FORECAST_EDGE",Cortex.grade(true,-2.0,20.0,true))
    }

    @Test fun priorityIsScopedToFullMintModeAndFreshSignal() {
        Cortex.review("LIVE","aBc","CORE","PULLBACK",100L,"CONFIRMED_LIVE_WIN")
        assertEquals(setOf("aBc"),Cortex.reviewMints("LIVE",101L))
        val candidates = listOf("first" to 90.0, "aBc" to 75.0, "abc" to 75.0)
        assertEquals(listOf("aBc","first","abc"),Cortex.order("LIVE",101L,candidates))
        assertEquals(listOf("first","aBc","abc"),Cortex.order("PAPER",101L,candidates))
        assertFalse("different asset case", "abc" in Cortex.reviewMints("LIVE",101L))
        assertTrue(Cortex.reviewMints("PAPER",101L).isEmpty())
        Cortex.review("LIVE","aBc","CORE","PULLBACK",102L,"PRIOR_LIVE_LOSS")
        assertTrue(Cortex.reviewMints("LIVE",102L).isEmpty())
        Cortex.review("LIVE","aBc","CORE","PULLBACK",103L,"CONFIRMED_LIVE_WIN")
        assertTrue(Cortex.reviewMints("LIVE",20_000L).isEmpty())
    }
}
