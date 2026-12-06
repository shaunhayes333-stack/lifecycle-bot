package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FreshLaunchSelector7737 as Fresh
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Executes the production snapshot owner and its decision consumers. Host allocation measurements
 * are a separate receipt: Android tests assert no text-codec invocation, not portable byte counts. */
class Aate9315FreshLaunchCellSnapshotTest {
    private val precise = "9308,3,1,1,1,1.2345678901234567,2,5,1,1,3,20.123456789012344,10,0"
    private val positive = "9308,30,24,6,0,0.0,0,30,24,6,0,1110.0,30,0"
    private val negative = "9308,30,0,30,0,0.0,0,30,0,30,0,-450.0,30,0"
    private val incomplete = "9308,30,30,0,0,0.0,270,30,30,0,0,1500.0,300,270"
    private val legacy = "9,2,7,0,-0.0,24,11,2,9"
    private val snapshotMethod = Fresh::class.java.getDeclaredMethod("cellSnapshot", String::class.java)
        .apply { isAccessible = true }
    private val cellsField = Fresh::class.java.getDeclaredField("cells").apply { isAccessible = true }
    private val blockedField = Fresh::class.java.getDeclaredField("restoreBlocked9308").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun cells() = cellsField.get(Fresh) as ConcurrentHashMap<String, Fresh.Cell>

    private fun decoded(raw: String) = Fresh.Cell().also { assertTrue(raw, it.decode(raw)) }

    private fun snapshot(key: String): Fresh.Cell? = try {
        snapshotMethod.invoke(Fresh, key) as Fresh.Cell?
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    private fun withCell(cell: Fresh.Cell?, block: (String) -> Unit) {
        val key = "9315_SNAPSHOT_TEST|${java.util.UUID.randomUUID()}"
        val owner = cells()
        val wasBlocked = blockedField.getBoolean(Fresh)
        try {
            blockedField.setBoolean(Fresh, false)
            if (cell != null) owner[key] = cell
            block(key)
        } finally {
            owner.remove(key)
            blockedField.setBoolean(Fresh, wasBlocked)
        }
    }

    private fun rawState(c: Fresh.Cell): List<Any> = listOf(c.n, c.tpFirst, c.stopFirst, c.neither,
        java.lang.Double.doubleToRawLongBits(c.sumNeitherNet), c.lost, c.n15, c.tp15, c.stop15,
        c.neither15, java.lang.Double.doubleToRawLongBits(c.sumGross15), c.started9308, c.lost15, c.current9308)

    private fun assertBits(expected: Double, actual: Double) =
        assertEquals(java.lang.Double.doubleToRawLongBits(expected), java.lang.Double.doubleToRawLongBits(actual))

    private fun assertSameMeaning(expected: Fresh.Cell, actual: Fresh.Cell) {
        assertEquals(rawState(expected), rawState(actual))
        assertEquals(expected.unknown30, actual.unknown30)
        assertEquals(expected.unknown15, actual.unknown15)
        assertBits(expected.tpRate, actual.tpRate)
        assertBits(expected.stopRate, actual.stopRate)
        assertBits(expected.ev15Pct, actual.ev15Pct)
        assertBits(expected.ev15LowerPct9308, actual.ev15LowerPct9308)
        assertBits(expected.ev15UpperPct9308, actual.ev15UpperPct9308)
        assertEquals(Fresh.cellOverturns(expected), Fresh.cellOverturns(actual))
        assertEquals(Fresh.cellRefuses(expected), Fresh.cellRefuses(actual))
        for (cost in listOf(Double.NaN, Double.NEGATIVE_INFINITY, -1.0, -0.0, 0.0, 4.0, 20.0, Double.POSITIVE_INFINITY)) {
            assertEquals(Fresh.ladderVerdict7742(expected, cost), Fresh.ladderVerdict7742(actual, cost))
            assertBits(expected.sizingEv15Pct9308(cost), actual.sizingEv15Pct9308(cost))
        }
    }

    @Test fun snapshotSkipsTextCodecAndStillReturnsDetachedState() {
        val expected = decoded(precise)
        val source = spy(decoded(precise))
        // The old owner calls encode() and fails this sentinel. Mockito is a required dependency;
        // lack of final-class mocking support must fail this test, never silently skip it.
        doThrow(AssertionError("snapshot must not serialize its owned Cell")).`when`(source).encode()
        withCell(source) { key ->
            val copy = snapshot(key)!!
            assertNotSame(source, copy)
            assertSameMeaning(expected, copy)
            verify(source, never()).encode()
        }
    }

    @Test fun currentSnapshotKeepsSignedZeroPrecisionAndDecisionOutcomes() {
        val rows = listOf("9308,0,0,0,0,-0.0,0,0,0,0,0,-0.0,0,0", precise, positive, negative, incomplete)
        for (row in rows) {
            val source = decoded(row)
            withCell(source) { key -> assertSameMeaning(source, snapshot(key)!!) }
        }
        withCell(decoded(positive)) { key ->
            val copy = snapshot(key)!!
            assertTrue(Fresh.cellOverturns(copy))
            assertFalse(Fresh.cellRefuses(copy))
            assertEquals(Fresh.LaunchVerdict.PROVEN, Fresh.ladderVerdict7742(copy, 4.0))
        }
        withCell(decoded(negative)) { key ->
            val copy = snapshot(key)!!
            assertFalse(Fresh.cellOverturns(copy))
            assertTrue(Fresh.cellRefuses(copy))
            assertEquals(Fresh.LaunchVerdict.NEGATIVE, Fresh.ladderVerdict7742(copy, 4.0))
        }
        withCell(decoded(incomplete)) { key ->
            val copy = snapshot(key)!!
            assertEquals(270, copy.unknown30)
            assertEquals(270, copy.unknown15)
            assertFalse(Fresh.cellOverturns(copy))
            assertFalse(Fresh.cellRefuses(copy))
            assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(copy, 4.0))
        }
    }

    @Test fun legacySnapshotKeepsDecoderNormalizationOfOmittedFields() {
        val source = decoded(legacy).apply {
            neither15 = -123
            sumGross15 = Double.NaN
            started9308 = Int.MIN_VALUE
            lost15 = -1
        }
        val originalFields = rawState(source)
        val expected = decoded(source.encode())
        withCell(source) { key ->
            val copy = snapshot(key)!!
            assertSameMeaning(expected, copy)
            assertFalse(copy.current9308)
            assertEquals(0, copy.neither15)
            assertBits(0.0, copy.sumGross15)
            assertEquals(33, copy.started9308)
            assertEquals(0, copy.lost15)
            assertBits(-0.0, copy.sumNeitherNet)
            assertEquals(Fresh.LaunchVerdict.LEARNING, Fresh.ladderVerdict7742(copy, 4.0))
            assertEquals(originalFields, rawState(source))
        }
        val oldSixFields = decoded("25,11,14,0,0.0,0")
        withCell(oldSixFields) { key ->
            val copy = snapshot(key)!!
            assertSameMeaning(oldSixFields, copy)
            assertEquals(0, copy.n15)
            assertFalse(copy.current9308)
        }
    }

    @Test fun invalidOwnerSnapshotKeepsFreshZeroFallbackWithoutRepairingTheSource() {
        val invalid = ArrayList<Fresh.Cell>()
        val counts = listOf("n", "tpFirst", "stopFirst", "neither", "lost", "n15", "tp15", "stop15",
            "neither15", "started9308", "lost15")
        for (name in counts) for (bad in listOf(-1, Int.MIN_VALUE)) {
            invalid += decoded(precise).also {
                Fresh.Cell::class.java.getDeclaredField(name).apply { isAccessible = true }.setInt(it, bad)
            }
        }
        for (name in listOf("sumNeitherNet", "sumGross15")) {
            for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
                invalid += decoded(precise).also {
                    Fresh.Cell::class.java.getDeclaredField(name).apply { isAccessible = true }.setDouble(it, bad)
                }
            }
        }
        invalid += decoded(precise).apply { tpFirst = Int.MAX_VALUE; stopFirst = Int.MAX_VALUE }
        invalid += decoded(precise).apply { started9308 = 4 }
        invalid += decoded(precise).apply { n15 = 1; tp15 = 0; stop15 = 0; neither15 = 1; sumGross15 = 0.0 }
        invalid += decoded(positive).apply { sumGross15 = 1111.0 }
        invalid += decoded(positive).apply { sumNeitherNet = 1.0 }
        invalid += decoded(legacy).apply { n = Int.MAX_VALUE; tpFirst = Int.MAX_VALUE; stopFirst = 0; lost = 1 }
        for (source in invalid) {
            val before = rawState(source)
            assertFalse("invalid fixture must fail the preserved text reader", Fresh.Cell().decode(source.encode()))
            withCell(source) { key ->
                val copy = snapshot(key)!!
                assertSameMeaning(Fresh.Cell(), copy)
                assertTrue(copy.current9308)
                assertEquals(before, rawState(source))
            }
        }
    }

    @Test fun textDecoderRemainsAtomicAndBackwardCompatible() {
        val valid = listOf(precise, positive, negative, incomplete, legacy, "25,11,14,0,0.0,0",
            "+3,+1,+1,+1, 1.25e0 ,+2,+5,+1,+1", "03,01,01,01,-0.0,02,05,01,01",
            "\u0663,\u0661,\u0661,\u0661,1.25,\u0662,\u0665,\u0661,\u0661")
        val target = decoded(positive)
        for (row in valid) {
            assertTrue(row, target.decode(row))
            withCell(target) { key -> assertSameMeaning(decoded(target.encode()), snapshot(key)!!) }
        }
        val before = rawState(target)
        for (row in listOf("", "9308,0", "1,0,0,1,NaN,0", "1,0,0,1,Infinity,0",
            "-1,0,0,0,0.0,0", "1,2,0,0,0.0,0", "1,0,0,1,0.0,0,2,3,0",
            "2147483647,2147483647,0,0,0.0,1", positive + ",0",
            "9308,30,24,6,0,0.0,0,30,24,6,0,NaN,30,0")) {
            assertFalse(row, target.decode(row))
            assertEquals(before, rawState(target))
        }
    }

    @Test fun snapshotAndSourceMutationsRemainIsolated() {
        val source = decoded(precise)
        withCell(source) { key ->
            val first = snapshot(key)!!
            val firstState = rawState(first)
            synchronized(source) { assertTrue(source.decode(positive)) }
            assertEquals(firstState, rawState(first))
            val second = snapshot(key)!!
            assertNotSame(first, second)
            assertNotSame(source, second)
            assertSameMeaning(decoded(positive), second)
            first.n = -1
            second.sumGross15 = Double.NaN
            assertSameMeaning(decoded(positive), source)
            assertSameMeaning(decoded(positive), snapshot(key)!!)
        }
    }

    @Test fun concurrentSnapshotsUseTheExistingOwnerMonitor() {
        val source = decoded(positive)
        withCell(source) { key ->
            // Prime reflection/class initialization before observing the worker blocked on the
            // production snapshot monitor. A half-written source is never a published snapshot.
            assertSameMeaning(source, snapshot(key)!!)
            val invoked = CountDownLatch(1)
            val result = java.util.concurrent.CompletableFuture<Fresh.Cell>()
            val reader = Thread({
                invoked.countDown()
                try { result.complete(snapshot(key)!!) } catch (t: Throwable) { result.completeExceptionally(t) }
            }, "AATE-9315-snapshot-monitor")
            try {
                synchronized(source) {
                    source.n = -1
                    reader.start()
                    assertTrue(invoked.await(5, TimeUnit.SECONDS))
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                    while (reader.state != Thread.State.BLOCKED && !result.isDone && System.nanoTime() < deadline) Thread.yield()
                    assertEquals("snapshot waits for its owned Cell monitor", Thread.State.BLOCKED, reader.state)
                    assertTrue(reader.stackTrace.any { it.className == Fresh::class.java.name && it.methodName == "cellSnapshot" })
                    assertFalse(result.isDone)
                    assertTrue(source.decode(negative))
                }
                assertSameMeaning(decoded(negative), result.get(5, TimeUnit.SECONDS))
            } finally {
                reader.join(5_000)
                assertFalse("bounded monitor reader must finish", reader.isAlive)
            }

            val expected = listOf(rawState(decoded(positive)), rawState(decoded(negative)))
            val pool = Executors.newFixedThreadPool(4)
            val start = CountDownLatch(1)
            try {
                val writer = pool.submit {
                    start.await()
                    repeat(1_000) { i -> synchronized(source) { assertTrue(source.decode(if (i % 2 == 0) positive else negative)) } }
                }
                val readers = (1..3).map {
                    pool.submit {
                        start.await()
                        repeat(2_000) {
                            val copy = snapshot(key)!!
                            assertTrue("one complete owned state", rawState(copy) in expected)
                            assertNotSame(source, copy)
                            copy.n = -1
                        }
                    }
                }
                start.countDown()
                writer.get(10, TimeUnit.SECONDS)
                readers.forEach { it.get(10, TimeUnit.SECONDS) }
                assertTrue(rawState(source) in expected)
            } finally {
                start.countDown()
                pool.shutdownNow()
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
            }
        }
    }

    @Test fun restoreBlockedAndMissingCellsStayUnavailable() {
        withCell(decoded(positive)) { key ->
            assertNotNull(snapshot(key))
            blockedField.setBoolean(Fresh, true)
            assertNull(snapshot(key))
            blockedField.setBoolean(Fresh, false)
            assertNotNull(snapshot(key))
            cells().remove(key)
            assertNull(snapshot(key))
        }
    }
}
