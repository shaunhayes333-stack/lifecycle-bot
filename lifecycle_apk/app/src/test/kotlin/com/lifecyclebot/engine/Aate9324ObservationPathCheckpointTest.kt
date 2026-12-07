package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercise the real pending owner and transport, including the path arrays used for honest exits. */
class Aate9324ObservationPathCheckpointTest {
    private val owner = ForwardReturnLabeler7731
    private val names = listOf("recent8071", "recent8366", "lows8366", "postLows8379")
    private val keys = listOf("recent", "recentHonest", "lows", "postLows")
    private val at = 1_700_000_000_000L

    private fun observation(): Any = Class.forName("${owner.javaClass.name}\$Obs").declaredConstructors
        .single { it.parameterCount == 13 }.apply { isAccessible = true }
        .newInstance("path-9324", "TEST", "CELL", "SOURCE", "CORE", true,
            50, "QUALITY", "REGIME", "PHASE", 1.0, 3.0, at)

    @Suppress("UNCHECKED_CAST")
    private fun rows(obs: Any, name: String) = obs.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(obs) as MutableCollection<DoubleArray>

    private fun call(name: String, vararg args: Any?): Any? = try {
        owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(owner, *args)
    } catch (failure: InvocationTargetException) { throw failure.targetException }

    private fun state(obs: Any) = call("observationState8521", obs) as JSONObject

    private fun assertPaths(expected: List<List<DoubleArray>>, actual: JSONObject) {
        for ((path, key) in keys.withIndex()) {
            val entries = actual.getJSONArray(key)
            assertEquals(key, expected[path].size, entries.length())
            for ((index, point) in expected[path].withIndex()) {
                val row = entries.getJSONArray(index)
                assertEquals("$key[$index] shape", point.size, row.length())
                for (column in point.indices) assertEquals("$key[$index][$column] exact value",
                    point[column].toRawBits(), row.getDouble(column).toRawBits())
            }
        }
    }

    @Test fun allFourPathsRetainTheirOriginalPointShapesOrderAndNumberBits() {
        val obs = observation()
        val values = listOf(-0.0, 0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MAX_VALUE, -17.5)
        val expected = names.mapIndexed { path, name ->
            val points = listOf(doubleArrayOf()) + values.mapIndexed { index, value ->
                if (path < 2) doubleArrayOf(at.toDouble() + index, value)
                else doubleArrayOf(at.toDouble() + index, value, at.toDouble() - 1, -value)
            }
            rows(obs, name).addAll(points)
            points
        }
        assertPaths(expected, state(obs))
    }

    @Test fun serializedJsonOwnsEveryValueAfterTheOriginalPathMutates() {
        val obs = observation()
        val expected = names.mapIndexed { path, name ->
            List(16) { index ->
                if (path < 2) doubleArrayOf(at.toDouble() + index, index - 4.5)
                else doubleArrayOf(at.toDouble() + index, index - 4.5, at.toDouble() - 1, -8.0)
            }.also { rows(obs, name).addAll(it.map(DoubleArray::clone)) }
        }
        val captured = state(obs)
        names.forEach { name -> rows(obs, name).apply { forEach { it.fill(42.0) }; clear() } }
        assertPaths(expected, captured)
        assertPaths(List(4) { emptyList() }, state(obs))
    }

    @Test fun pendingTransportAndRealObservationRestoreRetainAllFourPaths() {
        val obs = observation()
        val expected = names.mapIndexed { path, name ->
            List(16) { index ->
                if (path < 2) doubleArrayOf(at.toDouble() + index, index - 4.5)
                else doubleArrayOf(at.toDouble() + index, index - 4.5, at.toDouble() - 1, -8.0)
            }.also { rows(obs, name).addAll(it) }
        }
        val encoded = call("encodePending7735", at + 1000, listOf(obs)) as String
        val decoded = ArrayList<String>()
        assertEquals(1, ForwardCheckpoint8401.validatedPendingRows9313(encoded, '\u001e').invoke { decoded.add(it) })
        val fields = decoded.single().split('\u001f')
        assertEquals(36, fields.size)
        val persisted = JSONObject(fields[34])
        assertPaths(expected, persisted)
        val restored = observation()
        call("restoreObservationState8521", restored, persisted, at + 1000)
        assertPaths(expected, state(restored))
    }

    @Test fun checkpointStillWaitsForTheExistingPathOwnerMonitor() {
        val obs = observation()
        val monitor = rows(obs, "recent8071")
        val executor = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        try {
            val future = synchronized(monitor) {
                val pending = executor.submit<JSONObject> { started.countDown(); state(obs) }
                assertTrue(started.await(2, TimeUnit.SECONDS))
                assertThrows(TimeoutException::class.java) { pending.get(100, TimeUnit.MILLISECONDS) }
                monitor.add(doubleArrayOf(at.toDouble(), -3.25))
                pending
            }
            assertEquals(-3.25, future.get(2, TimeUnit.SECONDS).getJSONArray("recent").getJSONArray(0).getDouble(1), 0.0)
        } finally { executor.shutdownNow() }
    }
}
