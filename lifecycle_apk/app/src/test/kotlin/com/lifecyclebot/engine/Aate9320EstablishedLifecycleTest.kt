package com.lifecyclebot.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9320EstablishedLifecycleTest {
    private val source = "scanTopVolumeTokens"
    private var scope: CoroutineScope? = null
    private fun status() = EstablishedIntake9273.statusLine9273().substringAfter("$source{").substringBefore('}')
    private fun waitIdle() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!status().contains("active=0") && System.nanoTime() < deadline) Thread.sleep(5L)
        assertTrue(status(), status().contains("active=0"))
    }
    private fun startScope(): CoroutineScope {
        scope?.cancel()
        return CoroutineScope(SupervisorJob() + Dispatchers.IO).also {
            scope = it; EstablishedIntake9273.start9320(it)
        }
    }
    @Before fun before() { EstablishedIntake9273.stop9320(); waitIdle() }
    @After fun after() { EstablishedIntake9273.stop9320(); scope?.cancel(); waitIdle() }

    @Test fun overlap_skips_are_separate_from_the_actual_active_job() {
        startScope()
        val started = CountDownLatch(1)
        EstablishedIntake9273.detached9273(source) { started.countDown(); awaitCancellation() }
        assertTrue(started.await(5L, TimeUnit.SECONDS))
        val before = Regex("overlapSkipped=(\\d+)").find(status())!!.groupValues[1].toLong()
        val overlapRan = AtomicBoolean(false)
        EstablishedIntake9273.detached9273(source) { overlapRan.set(true) }
        assertTrue(status(), status().contains("active=1"))
        assertTrue(status(), status().contains("overlapSkipped=${before + 1}"))
        EstablishedIntake9273.stop9320(); waitIdle()
        assertTrue(status(), status().contains("overlapSkipped=${before + 1}"))
        assertFalse(status().contains("stillRunning="))
        assertFalse("overlapped source ran", overlapRan.get())
    }

    @Test fun scanner_stop_cancels_its_detached_sources_and_allows_restart() {
        startScope()
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        EstablishedIntake9273.detached9273(source) {
            try { started.countDown(); awaitCancellation() } finally { cancelled.countDown() }
        }
        assertTrue(started.await(5L, TimeUnit.SECONDS))
        EstablishedIntake9273.stop9320()
        assertTrue(cancelled.await(5L, TimeUnit.SECONDS)); waitIdle()
        startScope()
        val restarted = CountDownLatch(1)
        EstablishedIntake9273.detached9273(source) { restarted.countDown() }
        assertTrue(restarted.await(5L, TimeUnit.SECONDS)); waitIdle()
    }

    @Test fun cancelled_before_dispatch_never_leaks_a_permanent_source_claim() {
        val dead = startScope(); dead.cancel()
        val cancelledRan = AtomicBoolean(false)
        EstablishedIntake9273.detached9273(source) { cancelledRan.set(true) }
        waitIdle()
        assertFalse("cancelled parent ran work", cancelledRan.get())
        startScope()
        val restarted = CountDownLatch(1)
        EstablishedIntake9273.detached9273(source) { restarted.countDown() }
        assertTrue(restarted.await(5L, TimeUnit.SECONDS)); waitIdle()
    }

    @Test fun stopped_scanner_cannot_start_new_detached_work() {
        EstablishedIntake9273.stop9320()
        val stoppedRan = AtomicBoolean(false)
        assertTrue(EstablishedIntake9273.detached9273(source) { stoppedRan.set(true) })
        waitIdle()
        assertFalse("stopped source ran", stoppedRan.get())
    }
}
