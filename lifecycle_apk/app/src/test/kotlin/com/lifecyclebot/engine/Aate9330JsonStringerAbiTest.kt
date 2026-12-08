package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ObservationCheckpointText9325
import com.lifecyclebot.engine.truth.ObservationCheckpointTree9325
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONStringer
import org.junit.Assert.*
import org.junit.Test

/** Actual production checkpoint writer; Android return descriptors keep the real JVM JSON writer. */
class Aate9330JsonStringerAbiTest {
    @Test fun androidFluentDescriptorsRemainBackedByTheRealDesktopWriter() {
        assertEquals("org.json.JSONWriter", JSONStringer::class.java.superclass.name)
        val methods = listOf(
            "object" to emptyArray(), "endObject" to emptyArray(),
            "array" to emptyArray(), "endArray" to emptyArray(),
            "key" to arrayOf(String::class.java), "value" to arrayOf(Any::class.java),
            "value" to arrayOf(Boolean::class.javaPrimitiveType!!),
            "value" to arrayOf(Double::class.javaPrimitiveType!!),
            "value" to arrayOf(Long::class.javaPrimitiveType!!),
        )
        for ((name, parameters) in methods) {
            assertEquals(name, JSONStringer::class.java,
                JSONStringer::class.java.getDeclaredMethod(name, *parameters).returnType)
        }
        val writer = JSONStringer()
        assertSame(writer, writer.`object`())
        assertSame(writer, writer.key("values"))
        assertSame(writer, writer.array())
        assertSame(writer, writer.value(true))
        assertSame(writer, writer.value(-0.0))
        assertSame(writer, writer.value(Long.MAX_VALUE))
        assertSame(writer, writer.value(JSONObject.NULL))
        assertSame(writer, writer.endArray())
        assertSame(writer, writer.endObject())
        assertEquals("{\"values\":[true,-0,9223372036854775807,null]}", writer.toString())
    }

    @Test fun actualCheckpointWriterPreservesEveryFinitePrimitivePathAndEscapedField() {
        val values = doubleArrayOf(-0.0, 0.0, Double.MIN_VALUE, -Double.MIN_VALUE,
            Double.MAX_VALUE, -17.5)
        for (count in listOf(0, 1, 8, 64, 256)) {
            val paths = List(count) { index -> DoubleArray(index % 5) { values[(index + it) % values.size] } }
            val fields = linkedMapOf<String, Any?>(
                "unicode" to "Ω 東京 🙂 quote\" slash\\ nul\u0000 line\n\u001e\u001f",
                "missing" to null, "presentNull" to JSONObject.NULL,
                "boolean" to true, "long" to Long.MAX_VALUE,
                "object" to JSONObject().put("nested", JSONArray().put("kept").put(1.5)),
            )
            val expected = ObservationCheckpointTree9325()
            val actual = ObservationCheckpointText9325()
            for ((name, value) in fields) { expected.put(name, value); actual.put(name, value) }
            expected.path("path", paths); actual.path("path", paths)
            val decoded = JSONObject(actual.finish())
            assertFalse(decoded.has("missing"))
            assertTrue(decoded.isNull("presentNull"))
            assertEquals(Long.MAX_VALUE, decoded.getLong("long"))
            equivalent(JSONObject(expected.value.toString()), decoded)
        }
    }

    @Test fun realWriterStillRejectsInvalidNestingAndNonfiniteNumbers() {
        assertThrows(JSONException::class.java) { JSONStringer().endObject() }
        assertThrows(JSONException::class.java) { JSONStringer().array().endObject() }
        assertThrows(JSONException::class.java) { JSONStringer().`object`().key("missing").endObject() }
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertThrows(JSONException::class.java) { JSONStringer().array().value(value) }
        }
    }

    @Test fun incompleteAndCompletedOutputKeepTheOriginalDesktopRenderingContract() {
        val writer = JSONStringer()
        assertNull(writer.toString())
        writer.`object`().key("rows").array()
        assertNull(writer.toString())
        writer.`object`().key("observed").value(false).endObject().endArray()
        assertNull(writer.toString())
        assertEquals("{\"rows\":[{\"observed\":false}]}", writer.endObject().toString())
    }

    private fun equivalent(expected: Any?, actual: Any?) {
        when (expected) {
            is JSONObject -> {
                assertTrue(actual is JSONObject)
                val value = actual as JSONObject
                val keys = expected.keys().asSequence().toSet()
                assertEquals(keys, value.keys().asSequence().toSet())
                keys.forEach { equivalent(expected.get(it), value.get(it)) }
            }
            is JSONArray -> {
                assertTrue(actual is JSONArray)
                val value = actual as JSONArray
                assertEquals(expected.length(), value.length())
                for (index in 0 until expected.length()) equivalent(expected.get(index), value.get(index))
            }
            is Number -> {
                assertTrue(actual is Number)
                assertEquals(expected.toDouble().toRawBits(), (actual as Number).toDouble().toRawBits())
            }
            else -> assertEquals(expected, actual)
        }
    }
}
