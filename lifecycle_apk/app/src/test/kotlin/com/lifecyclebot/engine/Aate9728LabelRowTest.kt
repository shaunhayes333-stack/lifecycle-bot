package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.ObservationCheckpointText9325
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9728 — one label row is one buffer; the parts fixed at the decision are written once and rewritten when replaced. */
class Aate9728LabelRowTest {
    private val owner = ForwardReturnLabeler7731
    private val at = 1_700_000_000_000L
    private fun obs(): Any = Class.forName("${owner.javaClass.name}\$Obs").declaredConstructors.single { it.parameterCount == 13 }
        .apply { isAccessible = true }.newInstance("row-9728", "TE\u001fST", "CELL", "SOURCE", "CORE", true, 50, "Q", "R", "P", 1.0, 3.0, at)
    private fun set(o: Any, setter: String, v: Any) = o.javaClass.methods.single { it.name == setter }.apply { isAccessible = true }.invoke(o, v)
    private fun row(o: Any) = (owner.javaClass.declaredMethods.single { it.name == "encodeObsRow9689" }
        .apply { isAccessible = true }.invoke(owner, o) as String).split('\u001f')

    @Test fun theRowKeepsItsThirtySixFieldsAndCleansSeparators() {
        val f = row(obs())
        assertEquals(36, f.size)
        assertEquals(listOf("row-9728", "TE ST", "CELL", "SOURCE", "CORE", "1", "50"), f.take(7))
        assertEquals("$at", f[12]); assertEquals("~", f[35])
        assertEquals("P", f[9]); assertEquals("1.0", f[10])
    }

    @Test fun aReplacedEntryIsWrittenAgainAndTheDecisionStays() {
        val o = obs()
        assertEquals(1.0, JSONObject(row(o)[34]).getJSONObject("entry").toString().let { Regex("\"usd\":\"?([0-9.]+)").find(it)!!.groupValues[1].toDouble() }, 0.0)
        set(o, "setEntryPrice", 2.5)
        set(o, "setFlow8924", "{\"b\":3}")
        val s = JSONObject(row(o)[34])
        assertTrue(s.getJSONObject("entry").toString().contains("2.5"))
        assertFalse(s.getJSONObject("decision").toString().contains("2.5"))
        assertEquals("{\"b\":3}", s.getString("flow8924"))
        assertEquals(row(o), row(o))
    }

    @Test fun nestedValuesReadBackTheSame() {
        val v = JSONObject().put("a", JSONArray().put(1).put(-0.0).put(1.5e-9).put("q\"\\\u0001")).put("n", JSONObject.NULL).put("l", Long.MIN_VALUE)
        val got = JSONObject(ObservationCheckpointText9325().put("x", v).members9728("\"m\":1").finish())
        assertEquals(1, got.getInt("m"))
        val x = got.getJSONObject("x")
        assertEquals("q\"\\\u0001", x.getJSONArray("a").getString(3)); assertEquals(1.5e-9, x.getJSONArray("a").getDouble(2), 0.0)
        assertTrue(x.isNull("n")); assertEquals(Long.MIN_VALUE, x.getLong("l"))
        assertThrows(JSONException::class.java) { ObservationCheckpointText9325().put("bad", Double.NaN) }
    }
}
