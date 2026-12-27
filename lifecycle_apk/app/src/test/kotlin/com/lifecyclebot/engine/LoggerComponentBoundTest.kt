package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class LoggerComponentBoundTest {
    @Test fun distinctComponentsCannotAllTakeTheFinalSlot() {
        for (limit in listOf(256, 512)) {
            val cells = ConcurrentHashMap<String, AtomicInteger>()
            repeat(limit - 1) { cells["saved$it"] = AtomicInteger() }
            val created = AtomicInteger()
            val ready = CountDownLatch(16)
            val jobs = List(16) { i ->
                FutureTask {
                    val key = "component$i"
                    ready.countDown()
                    ErrorLogger.componentCell(cells, key, limit) {
                        assertTrue(Thread.holdsLock(cells))
                        created.incrementAndGet()
                        AtomicInteger()
                    }
                }
            }
            val threads = jobs.map { Thread(it) }
            synchronized(cells) {
                threads.forEach { it.start() }
                assertTrue(ready.await(5, TimeUnit.SECONDS))
                // Class loading can also look BLOCKED. Check the actual insertion lock in the factory.
                assertEquals(0, created.get())
                assertTrue(jobs.none { it.isDone })
            }
            val admitted = jobs.map { it.get(5, TimeUnit.SECONDS) }.filterNotNull()
            assertEquals(1, admitted.size)
            assertEquals(1, created.get())
            assertEquals(limit, cells.size)
            assertSame(cells["saved0"], ErrorLogger.componentCell(cells, "saved0", limit) { error("replaced") })
            assertNull(ErrorLogger.componentCell(cells, "overflow", limit) { error("overflow") })
        }
    }

    @Test fun actualTablesUseBoundedPublicationAndKeepTheFullMapFallback() {
        val file = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ErrorLogger.kt")
        val src = if (file.exists()) file.readText() else java.io.File("app", file.path).readText()
        assertTrue(src.contains("componentCell(byComponent8821, component, 256) { AtomicLong(0L) } ?: return"))
        assertTrue(src.contains("componentCell(seconds9732, component, 512) { Second9732() } ?: return true"))
    }
}
