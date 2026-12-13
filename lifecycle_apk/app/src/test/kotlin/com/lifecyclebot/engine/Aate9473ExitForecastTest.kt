package com.lifecyclebot.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9473ExitForecastTest {
    private val key = ExitForecast9473.Key("ExactMint", "LIVE", "CORE", "p1")
    private val mark = ExitForecast9473.Economic("NET_SOL_ON_COST", "scope1", -11.0, 502.0, 150)
    private val s = ExitForecast9473.Stamp(200, 100, DoubleArray(6) { 0.25 }, 0.63, 7, mark)

    @Test fun reentryIsIndependentAndCannotStealAnotherForecast() {
        val b = ExitForecast9473()
        b.add(key, s)
        b.add(key.copy(position="p2"), s.copy(time=500, laneProbability=0.85))
        assertNull(b.take(key.copy(mode="PAPER"), 1000))
        assertNull(b.take(key.copy(lane="EXPRESS"), 1000))
        assertNull(b.take(key.copy(mint="exactmint"), 1000))
        assertNull(b.take(key, 199))
        assertEquals(0.63, b.take(key, 300)!!.laneProbability, 0.0)
        assertNull(b.take(key, 301))
        assertEquals(0.85, b.take(key.copy(position="p2"), 501)!!.laneProbability, 0.0)
    }
    @Test fun snapshotAndReturnBasesStayDistinct() {
        val b = ExitForecast9473()
        b.add(key, s)
        s.x[0] = 0.99
        val row = b.take(key, 900)!!.receipt()
        assertEquals(0.25, row.getJSONArray("legacyX").getDouble(0), 0.0)
        val economic = row.getJSONObject("economic").getJSONArray("x")
        assertEquals(-11.0, economic.getDouble(0), 0.0)
        assertEquals(502.0, economic.getDouble(1), 0.0)
        assertFalse(row.getBoolean("servesEconomicModel"))
    }
    @Test fun aFutureOrMixedMarkDoesNotBecomeEconomicEvidence() {
        val b = ExitForecast9473()
        for (m in listOf(mark.copy(at=201), mark.copy(basis="MIXED_UNKNOWN"), mark.copy(current=Double.NaN))) {
            b.add(key, s.copy(economic=m))
            assertNull(b.take(key, 999)!!.economic)
        }
    }
    @Test fun historicalCoefficientsOnlyAcceptTheirOwnVector() {
        val model = JSONObject().put("modelVersion", 6009)
        assertTrue(ExitForecast9473.compatible(model))
        assertTrue(ExitForecast9473.compatible(model.put("featureRecipe9473", ExitForecast9473.LEGACY)))
        assertFalse(ExitForecast9473.compatible(model.put("featureRecipe9473", ExitForecast9473.ECONOMIC)))
        assertFalse(ExitForecast9473.compatible(JSONObject().put("modelVersion", 6010)))
    }
}
