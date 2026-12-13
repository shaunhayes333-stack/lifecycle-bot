package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardLabelCost as Cost
import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043 as Recipe
import com.lifecyclebot.engine.truth.ResearchEvidence9043 as Evidence
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AateForwardLabelCostTest {
    @Test fun aStopBeforeARugStillPaysTheFullFrozenCost() {
        val originalGross = -99.5
        val playedGross = -30.0
        val originalNet = Cost.simulated(originalGross, 3.0)
        assertEquals(-100.0, originalNet, 0.0)
        assertEquals(-30.5, originalNet + (playedGross - originalGross), 0.0)
        assertEquals(-33.0, Cost.simulated(playedGross, 3.0), 0.0)
        assertFalse(Cost.consistent(playedGross, 3.0, -30.5))
    }

    @Test fun floorAppliesToTheFinalSimulationOnly() {
        assertEquals(-100.0, Cost.simulated(-99.8, 2.8), 0.0)
        assertTrue(Cost.consistent(-99.8, 2.8, -100.0))
        assertFalse(Cost.consistent(-99.8, 2.8, -102.6))
        assertEquals(-0.5, Cost.simulated(2.5,3.0), 0.0)
        assertEquals(9997.0, Cost.simulated(10000.0,3.0), 0.0)
    }

    @Test fun noMissingCostsOrImpossibleInputsBecomeFreeProfit() {
        for (bad in listOf(-2.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(Cost.follow(1.0, 3.0, bad))
            assertTrue(Cost.simulated(200.0,bad).isNaN())
            assertFalse(Cost.consistent(200.0,bad,200.0))
        }
        assertNull(Cost.follow(0.0,3.0,0.0))
        assertNull(Cost.follow(Double.MIN_VALUE,Double.MAX_VALUE,0.0))
        assertEquals(200.0, Cost.follow(1.0,3.0,0.0)!!.first, 0.0)
        assertEquals(-102.0, Cost.follow(1.0,0.01,3.0)!!.first, 1e-8)
        assertTrue(Cost.simulated(-101.0,2.0).isNaN())
    }

    @Test fun sixDigitRoundTripAndUnclippedPathsAreStable() {
        fun exported(v: Double) = "%.6g".format(java.util.Locale.US,v).toDouble()
        for (i in -1000..5000 step 7) {
            val g = i / 10.0
            val fee = 3.0319478
            val net = Cost.simulated(g,fee)
            assertTrue(Cost.consistent(exported(g), exported(fee), exported(net)))
            if (g-fee >= -100) assertEquals(g-fee,net,1e-10)
        }
    }

    @Test fun quarantinePreservesHistoricalEvidenceAndReason() {
        val play = Recipe.Play(8.0,listOf(25.0 to 0.25))
        val recipe = Recipe(100,play,play,play,false,true,1000,500,0.5,8.0,0.5)
        val row = JSONObject().put("t",100).put("reason","NATIVE_READY").put("gross",-30.0)
            .put("cost",3.0).put("net",-30.5).put("labelRecipe9043",recipe.json9043())
            .put("labelRecipeOrigin9043","DECISION_FROZEN")
        val read = Evidence.read9043(row)
        assertEquals(Evidence.Quality.QUARANTINED, read.quality)
        assertEquals("FROZEN_LABEL_COST_MISMATCH",read.detail)
        assertEquals("NATIVE_READY",read.originalReason)
        assertTrue(read.net.isNaN())
        assertEquals(-30.5,row.getDouble("net"),0.0)
        assertEquals(Evidence.Quality.PRICED,Evidence.read9043(row.put("net",-33.0)).quality)
        assertEquals(Evidence.Quality.QUARANTINED,Evidence.read9043(row.put("cost",JSONObject.NULL)).quality)
    }
}
