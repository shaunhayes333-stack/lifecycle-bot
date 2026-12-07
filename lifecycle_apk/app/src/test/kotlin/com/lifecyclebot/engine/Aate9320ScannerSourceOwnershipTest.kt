package com.lifecyclebot.engine

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test

class Aate9320ScannerSourceOwnershipTest {
    @Test fun completed_source_keeps_its_full_existing_budget() = runTest {
        assertTrue(ScannerSourceWindow9320.completed(5_000L) { delay(4_999L) })
    }

    @Test fun only_the_sources_own_deadline_is_a_source_timeout() = runTest {
        assertFalse(ScannerSourceWindow9320.completed(5_000L) { delay(5_001L) })
    }

    @Test fun outer_batch_cut_cannot_be_counted_as_a_source_timeout() = runTest {
        var sourceTimeouts = 0
        repeat(3) {
            val result = withTimeoutOrNull(1_000L) {
                if (!ScannerSourceWindow9320.completed(5_000L) { delay(2_000L) }) sourceTimeouts++
                true
            }
            assertNull(result)
        }
        assertEquals("our batch cancellation cannot build a three-timeout breaker streak", 0, sourceTimeouts)
    }

    @Test fun nested_provider_cancellation_keeps_its_own_identity() = runTest {
        var propagated = false
        try {
            ScannerSourceWindow9320.completed(5_000L) { withTimeout(200L) { delay(300L) } }
        } catch (_: CancellationException) { propagated = true }
        assertTrue(propagated)
    }

    @Test fun batch_accounting_does_not_call_a_cancelled_source_completed() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt").readText()
        val run = source.substringAfter("private suspend fun runScan(name:").substringBefore("private suspend fun runScanBatch(")
        assertTrue(run.contains("ScannerSourceWindow9320.completed(SOURCE_SCAN_TIMEOUT_MS, block)"))
        assertFalse(run.contains("catch (e: TimeoutCancellationException)"))
        assertTrue(run.contains("catch (e: CancellationException)"))
        assertTrue(source.contains("try { runScan(name, block); completed7152.add(name) } finally { gate.release() }"))
        assertTrue(source.contains("EstablishedIntake9273.start9320(it)"))
        assertTrue(source.contains("EstablishedIntake9273.stop9320()"))
    }
}
