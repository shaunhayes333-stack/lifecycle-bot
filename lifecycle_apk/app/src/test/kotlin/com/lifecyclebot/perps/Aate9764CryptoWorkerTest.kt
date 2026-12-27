package com.lifecyclebot.perps

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Aate9764CryptoWorkerTest {
    @Test fun bootstrapAndBothKindsOfStopAreClosedEvenIfTheLoopStillExists() {
        assertEquals(0L, CryptoWorker9764.generation(1L, true, true, false, false))
        assertEquals(0L, CryptoWorker9764.generation(1L, false, true, false, true))
        assertEquals(0L, CryptoWorker9764.generation(1L, true, false, false, true))
        assertEquals(0L, CryptoWorker9764.generation(1L, true, true, true, true))
        assertEquals(0L, CryptoWorker9764.generation(0L, true, true, false, true))
        assertEquals(1L, CryptoWorker9764.generation(1L, true, true, false, true))
    }

    @Test fun scannersCanStayOffWhileOneMonitorAdoptsALateFillAndRecoversOnRestart() = runTest {
        var generation = 7L
        val scanner = CryptoWorker9764(this) { generation }
        val monitor = CryptoWorker9764(this) { generation }
        var held = false
        val evaluations = mutableListOf<Long>()
        fun ensureMonitor() = monitor.start(generation) {
            do {
                if (held) evaluations += generation
            } while (waitTick(1_000))
        }
        ensureMonitor()
        scanner.start(generation) { waitTick(30_000) }
        runCurrent()
        scanner.retire()
        ensureMonitor()
        ensureMonitor()
        held = true
        advanceTimeBy(1_001)
        assertEquals(listOf(7L), evaluations)
        assertFalse(scanner.active())
        assertTrue(monitor.active())
        generation = 0L
        monitor.retire()
        ensureMonitor()
        advanceTimeBy(3_000)
        assertEquals(listOf(7L), evaluations)
        generation = 8L
        ensureMonitor()
        runCurrent()
        assertEquals(listOf(7L, 8L), evaluations)
        assertFalse(scanner.active())
        monitor.retire()
    }

    @Test fun rearmWaitsForTheSignedReceiptAndDoesNotReviveAnOldSignal() = runTest {
        var generation = 1L
        val worker = CryptoWorker9764(this) { generation }
        val receipt = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        worker.start(1L) {
            events += "signed"
            receipt.await()
            events += "booked"
            assertFalse(current())
        }
        runCurrent()
        val old = requireNotNull(worker.ticket())
        worker.retire()
        worker.start(1L) { events += "obsolete" }
        generation = 2L
        worker.start(2L) { events += "new" }
        worker.start(2L) { events += "duplicate" }
        runCurrent()
        assertFalse(old.current())
        assertFalse(worker.active())
        assertEquals(listOf("signed"), events)
        receipt.complete(Unit)
        runCurrent()
        assertEquals(listOf("signed", "booked", "new"), events)
        assertFalse(old.current())
    }

    @Test fun stopDuringAPriceReadCannotExitTheNextGenerationsLot() = runTest {
        var generation = 2L
        val monitor = CryptoWorker9764(this) { generation }
        val mark = CompletableDeferred<Unit>()
        var exits = 0
        monitor.start(2L) {
            mark.await()
            if (monitor.active()) exits++
        }
        runCurrent()
        generation = 3L
        monitor.start(3L) { if (monitor.active()) exits++ }
        mark.complete(Unit)
        runCurrent()
        assertEquals(1, exits)
    }

    @Test fun oldBookOrPaperOnlyProposalsCannotBecomeLiveOrders() {
        assertTrue(CryptoWorker9764.sameBook(true, 1, true, 1, true))
        assertTrue(CryptoWorker9764.sameBook(false, 1, false, 1, false))
        assertFalse(CryptoWorker9764.sameBook(true, 1, false, 1, false))
        assertFalse(CryptoWorker9764.sameBook(true, 1, true, 3, false))
        assertFalse(CryptoWorker9764.sameBook(false, 1, false, 1, true))
    }

    @Test fun monitoringDependsOnTheRunningServiceAndActiveBookInsteadOfEntryConsent() {
        val source = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val watch = source.substringAfter("private fun observeService9764()").substringBefore("fun reapplySettings9764(")
        assertTrue(watch.contains("BotRuntimeController.state"))
        assertTrue(watch.contains("ensureMonitor9764(generation)"))
        assertTrue(watch.contains("syncCanonicalCryptoPositions7255()"))
        assertFalse(watch.contains("runtimeDisabledReason()"))
        assertFalse(watch.contains("cryptoAltsEnabled"))
        assertTrue(source.contains("if (generation == 0L) monitorJob.retire() else ensureMonitor9764(generation)"))
        assertTrue(source.contains("BotService.stopInProgress || BotService.isShuttingDown"))
        assertTrue(source.contains("if (!managesLot9764(updated.isPaper)) continue"))
        assertTrue(source.contains("if (!managesLot9764(pos.isPaper)) continue"))
        assertTrue(source.contains("if (!paper7803 || !currentSignal9764())"))
        assertTrue(source.contains("if (paper7803 || !currentSignal9764())"))
    }
}
