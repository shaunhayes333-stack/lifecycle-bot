package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** V5.0.9644 — concurrent producers cannot retain rows beyond the existing ErrorLogger pressure ceilings. */
class Aate9644ErrorLoggerReservationTest {
    private val loggerClass = ErrorLogger::class.java
    private val reserve = loggerClass.getDeclaredMethod("reservePending8818", ErrorLogger.Level::class.java).apply {
        isAccessible = true
    }
    private val pending = loggerClass.getDeclaredField("pendingWrites").apply { isAccessible = true }
    private val softDrops = loggerClass.getDeclaredField("droppedUnderPressure").apply { isAccessible = true }
    private val hardDrops = loggerClass.getDeclaredField("droppedHard8821").apply { isAccessible = true }
    private val pendingCrash = loggerClass.getDeclaredField("pendingCrash9644").apply { isAccessible = true }
    private val crashDrops = loggerClass.getDeclaredField("droppedCrash9644").apply { isAccessible = true }

    private fun atomicInt(field: java.lang.reflect.Field): AtomicInteger = field.get(ErrorLogger) as AtomicInteger
    private fun atomicLong(field: java.lang.reflect.Field): AtomicLong = field.get(ErrorLogger) as AtomicLong

    private fun reset() {
        atomicInt(pending).set(0)
        atomicLong(softDrops).set(0L)
        atomicLong(hardDrops).set(0L)
        atomicInt(pendingCrash).set(0)
        atomicLong(crashDrops).set(0L)
    }

    @After fun restoreSharedLoggerCounters() = reset()

    private fun reserveConcurrently(level: ErrorLogger.Level, producers: Int, offersEach: Int): List<Int> {
        val pool = Executors.newFixedThreadPool(producers)
        return try {
            val jobs = (0 until producers).map {
                Callable {
                    (0 until offersEach).map { reserve.invoke(ErrorLogger, level) as Int }
                }
            }
            pool.invokeAll(jobs).flatMap { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun ordinaryRowsStopAtTheExactSoftCeilingUnderConcurrentProducers() {
        reset()
        val results = reserveConcurrently(ErrorLogger.Level.INFO, producers = 16, offersEach = 100)
        assertEquals(300, results.count { it > 0 })
        assertEquals(300, atomicInt(pending).get())
        assertEquals(1_300L, atomicLong(softDrops).get())
        assertEquals(0L, atomicLong(hardDrops).get())
    }

    @Test fun errorRowsStopAtTheExactHardCeilingUnderConcurrentProducers() {
        reset()
        val results = reserveConcurrently(ErrorLogger.Level.ERROR, producers = 16, offersEach = 200)
        assertEquals(2_000, results.count { it > 0 })
        assertEquals(2_000, atomicInt(pending).get())
        assertEquals(0L, atomicLong(softDrops).get())
        assertEquals(1_200L, atomicLong(hardDrops).get())
    }

    @Test fun crashRowsKeepReservedPriorityButCannotRetainAnUnboundedThrowableStorm() {
        reset()
        val results = reserveConcurrently(ErrorLogger.Level.CRASH, producers = 16, offersEach = 200)
        assertEquals(64, results.count { it > 0 })
        assertEquals(64, atomicInt(pending).get())
        assertEquals(64, atomicInt(pendingCrash).get())
        assertEquals(0L, atomicLong(softDrops).get())
        assertEquals(0L, atomicLong(hardDrops).get())
        assertEquals(3_136L, atomicLong(crashDrops).get())

        // A drained batch returns the emergency capacity; this models flush8818's finally block without retaining rows.
        atomicInt(pending).addAndGet(-64)
        atomicInt(pendingCrash).addAndGet(-64)
        assertTrue((reserve.invoke(ErrorLogger, ErrorLogger.Level.CRASH) as Int) > 0)
        assertEquals(1, atomicInt(pendingCrash).get())
    }

    @Test fun aBatchCompilesOneInsertAndRebindsTheSameSixColumnStatement() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/ErrorLogger.kt").readText()
        val flush = source.substringAfter("private fun flush8818(").substringBefore("private fun trim8818(")
        assertEquals(1, Regex("compileStatement\\(").findAll(flush).count())
        // V5.0.9975: the rows written are the batch's rows to write now (holdInfo9975), the waiting INFO rows when they fall due
        assertEquals(1, Regex("for \\(p in write9975\\) writeToDb9644\\(").findAll(flush).count())
        val writer = source.substringAfter("private fun writeToDb9644(").substringBefore("// ── Query methods")
        assertEquals(1, Regex("executeInsert\\(\\)").findAll(writer).count())
        for (index in 1..6) assertTrue(
            "missing bind index $index",
            Regex("statement\\.bind(?:Long|String|Null)\\($index(?:,|\\))").containsMatchIn(writer),
        )
        assertEquals(false, writer.contains("ContentValues"))
        assertEquals(false, writer.contains("database.insert"))
    }

    @Test fun logcatAndSqliteUseTheSameBoundedExceptionRender() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/ErrorLogger.kt").readText()
        val flush = source.substringAfter("private fun flush8818(").substringBefore("private fun trim8818(")
        val render = flush.indexOf("p.throwable?.let(Diagnostics9644::stackPrefix)")
        val release = flush.indexOf("p.throwable = null")
        val print = flush.indexOf("android.util.Log.e(tag, p.stack?.let")
        assertTrue(render >= 0 && render < release && release < print)
        assertEquals(1, Regex("Diagnostics9644::stackPrefix").findAll(flush).count())
        assertFalse(Regex("Log\\.e\\([^\\n]*p\\.throwable").containsMatchIn(flush))
    }
}
