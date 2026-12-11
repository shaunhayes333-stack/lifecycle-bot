package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Real observation writer/restore and terminal identity; retained JSON is the compatibility oracle. */
class Aate9325ObservationTextCheckpointTest {
    private val owner = ForwardReturnLabeler7731
    private val names = listOf("recent8071", "recent8366", "lows8366", "postLows8379")
    private val at = 1_700_000_000_000L

    private fun observation(): Any = Class.forName("${owner.javaClass.name}\$Obs").declaredConstructors
        .single { it.parameterCount == 13 }.apply { isAccessible = true }
        .newInstance("text-9325", "TEST", "CELL", "SOURCE", "CORE", true,
            50, "QUALITY", "REGIME", "PHASE", 1.0, 3.0, at)

    @Suppress("UNCHECKED_CAST")
    private fun rows(obs: Any, name: String) = obs.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(obs) as MutableCollection<DoubleArray>

    private fun call(name: String, vararg args: Any?): Any? = try {
        owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(owner, *args)
    } catch (failure: InvocationTargetException) { throw failure.targetException }

    private fun set(obs: Any, name: String, value: Any?) = obs.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(obs, value)

    private fun tree(obs: Any) = call("observationState8521", obs) as JSONObject
    private fun text(obs: Any) = call("observationStateText9325", obs) as String?

    private fun equivalent(expected: Any?, actual: Any?) {
        when (expected) {
            is JSONObject -> {
                assertTrue(actual is JSONObject)
                val objectValue = actual as JSONObject
                val keys = expected.keys().asSequence().toSet()
                assertEquals(keys, objectValue.keys().asSequence().toSet())
                keys.forEach { equivalent(expected.get(it), objectValue.get(it)) }
            }
            is JSONArray -> {
                assertTrue(actual is JSONArray)
                val array = actual as JSONArray
                assertEquals(expected.length(), array.length())
                for (i in 0 until expected.length()) equivalent(expected.get(i), array.get(i))
            }
            is Number -> {
                assertTrue(actual is Number)
                assertEquals(expected.toDouble().toRawBits(), (actual as Number).toDouble().toRawBits())
            }
            else -> assertEquals(expected, actual)
        }
    }

    @Test fun allFinitePathShapesAndNumericValuesMatchCompatibilitySerialization() {
        val values = listOf(-0.0, 0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MAX_VALUE, -17.5)
        for (count in listOf(0, 1, 8, 64, 256)) {
            val obs = observation()
            names.forEachIndexed { path, name ->
                repeat(count) { index -> rows(obs, name).add(DoubleArray((path + index) % 5) { values[(it + index) % values.size] }) }
            }
            equivalent(JSONObject(tree(obs).toString()), JSONObject(requireNotNull(text(obs))))
        }
    }

    @Test fun nullableFieldsAndUnicodeEvidenceKeepTheirOriginalMeaning() {
        val obs = observation()
        // V5.0.9438 — flow8924 is a property over its deflated bytes (no backing field): set through its setter
        obs.javaClass.getDeclaredMethod("setFlow8924", String::class.java).apply { isAccessible = true }
            .invoke(obs, "quotes\" slash\\ nul\u0000 sep\u001f\u001e emoji🙂 line\n")
        set(obs, "deskSetup9013", "Ω 東京\t")
        set(obs, "staged8418", doubleArrayOf(17.5, -0.0, Double.NaN))
        val expected = JSONObject(tree(obs).toString())
        val actual = JSONObject(requireNotNull(text(obs)))
        equivalent(expected, actual)
        assertFalse(actual.has("last"))
        assertFalse(actual.has("expert8629"))
        assertFalse(actual.has("edge8571"))
    }

    @Test fun nonfinitePathsRetainThePlatformCompatibilityResult() {
        fun outcome(block: () -> String?): Pair<String, String?> = try { "VALUE" to block() }
            catch (failure: Exception) { failure.javaClass.name to failure.message }
        for (name in names) for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val obs = observation()
            rows(obs, name).add(doubleArrayOf(at.toDouble(), value))
            assertEquals(outcome { tree(obs).toString() }, outcome { text(obs) })
        }
    }

    @Test fun serializedTextIsDetachedFromSubsequentPathMutation() {
        val obs = observation()
        names.forEach { rows(obs, it).add(doubleArrayOf(at.toDouble(), 7.5)) }
        val original = JSONObject(tree(obs).toString())
        val captured = requireNotNull(text(obs))
        names.forEach { rows(obs, it).apply { forEach { point -> point.fill(-91.0) }; clear() } }
        equivalent(original, JSONObject(captured))
        assertEquals(0, JSONObject(requireNotNull(text(obs))).getJSONArray("recent").length())
    }

    @Test fun realPendingTransportAndRestoreKeepTheSameObservationEvidence() {
        val obs = observation()
        names.forEachIndexed { path, name ->
            repeat(16) { index -> rows(obs, name).add(if (path < 2)
                doubleArrayOf(at.toDouble() + index, index - 4.5)
            else doubleArrayOf(at.toDouble() + index, index - 4.5, at.toDouble() - 1, -8.0)) }
        }
        val expected = JSONObject(tree(obs).toString())
        val encoded = call("encodePending7735", at + 1000L, listOf(obs)) as String
        val restoredRows = ArrayList<String>()
        assertEquals(1, ForwardCheckpoint8401.validatedPendingRows9313(encoded, '\u001e').invoke { restoredRows.add(it) })
        val fields = restoredRows.single().split('\u001f')
        assertEquals(36, fields.size)
        equivalent(expected, JSONObject(fields[34]))
        val restored = observation()
        call("restoreObservationState8521", restored, JSONObject(fields[34]), at + 1000L)
        equivalent(expected, JSONObject(tree(restored).toString()))
    }

    @Test fun textWriterStillReadsOnlyUnderTheOriginalPathMonitor() {
        val obs = observation()
        val monitor = rows(obs, "recent8071")
        val executor = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        try {
            val pending = synchronized(monitor) {
                val work = executor.submit<String?> { started.countDown(); text(obs) }
                assertTrue(started.await(2, TimeUnit.SECONDS))
                assertThrows(TimeoutException::class.java) { work.get(100, TimeUnit.MILLISECONDS) }
                monitor.add(doubleArrayOf(at.toDouble(), -3.25))
                work
            }
            assertEquals(-3.25, JSONObject(requireNotNull(pending.get(2, TimeUnit.SECONDS)))
                .getJSONArray("recent").getJSONArray(0).getDouble(1), 0.0)
        } finally { executor.shutdownNow() }
    }

    @Test fun cleanupIdentityMatchesTheOriginalParserAcrossEmptyUnicodeAndLargeRows() {
        val examples = listOf("", "mint", "Ω🙂", "bars|retained", "\u0000\n")
        for (mint in examples) for (lane in examples) for (time in examples) {
            val fields = MutableList(36) { "field-$it" }
            fields[0] = mint; fields[4] = lane; fields[12] = time
            fields[34] = "evidence\"🙂".repeat(5_000)
            val row = fields.joinToString("\u001f")
            assertEquals("$mint|$lane|$time", ForwardCheckpoint8401.pendingIdentity9325(row, '\u001f'))
        }
    }

    @Test fun malformedShortRowsStayUnownedAndThirteenFieldRowsKeepTheirIdentity() {
        for (fieldCount in 1..40) {
            val fields = List(fieldCount) { if (it % 2 == 0) "" else "F$it" }
            val expected = if (fieldCount < 13) null else "${fields[0]}|${fields[4]}|${fields[12]}"
            assertEquals(expected, ForwardCheckpoint8401.pendingIdentity9325(fields.joinToString("\u001f"), '\u001f'))
        }
    }

    @Test fun cleanupCannotConfuseAnotherLaneOrAnotherDecisionOfTheSameMint() {
        fun row(lane: String, time: String) = MutableList(36) { "" }.apply {
            this[0] = "same-mint"; this[4] = lane; this[12] = time; this[34] = "opaque evidence"
        }.joinToString("\u001f")
        val source = listOf(row("CORE", "100"), row("MOONSHOT", "100"), row("CORE", "101"))
        val encoded = ForwardCheckpoint8401.packRows8521(source.asSequence(), '\u001e')
        val kept = ForwardCheckpoint8401.filterPendingRows9313(encoded, '\u001e') {
            ForwardCheckpoint8401.pendingIdentity9325(it, '\u001f') != "same-mint|CORE|100"
        }
        val restored = ArrayList<String>()
        ForwardCheckpoint8401.validatedPendingRows9313(requireNotNull(kept), '\u001e').invoke { restored.add(it) }
        assertEquals(source.drop(1), restored)
    }
}
