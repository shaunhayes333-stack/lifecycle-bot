package com.lifecyclebot.perps

import com.lifecyclebot.perps.CryptoStrategyCandidateBooks7803.Entry
import com.lifecyclebot.perps.CryptoStrategyCandidateBooks7803.State
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.function.BiFunction
import org.junit.Assert.*
import org.junit.Test

/** A completed older assessment cannot retire a replacement resident crypto signal. */
class Aate9325CryptoCandidateLossOwnershipTest {
    private val strategy = "T9325_EXACT_LOSS"
    private val asset = "solana|CandidateLossOwnership9325"

    private class PausedMap : ConcurrentHashMap<String, Entry>() {
        val pauseNext = AtomicBoolean(false)
        val reached = CountDownLatch(1)
        val resume = CountDownLatch(1)
        override fun compute(key: String, remappingFunction: BiFunction<in String, in Entry?, out Entry?>): Entry? {
            if (pauseNext.compareAndSet(true, false)) {
                reached.countDown()
                check(resume.await(5, TimeUnit.SECONDS)) { "test mutation was not released" }
            }
            return super.compute(key, remappingFunction)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun books() = CryptoStrategyCandidateBooks7803.javaClass.getDeclaredField("books").apply {
        isAccessible = true
    }.get(CryptoStrategyCandidateBooks7803) as ConcurrentHashMap<String, ConcurrentHashMap<String, Entry>>

    private fun entry(version: Long = 11L) = Entry(asset, "EXACT", strategy, version, State.READY,
        80, 75, 78.0, "observed trigger", System.currentTimeMillis() - 20L, System.currentTimeMillis() - 10L)

    private fun withBook(block: (PausedMap, Entry) -> Unit) {
        val map = PausedMap()
        val old = entry()
        map[asset] = old
        val previous = books().put(strategy, map)
        try { block(map, old) } finally {
            map.resume.countDown()
            if (previous == null) books().remove(strategy, map) else books().replace(strategy, map, previous)
        }
    }

    private fun pausedLoss(version: Long, replacement: (Entry) -> Entry?) = withBook { map, old ->
        val failure = AtomicReference<Throwable?>()
        map.pauseNext.set(true)
        val worker = Thread({
            try { CryptoStrategyCandidateBooks7803.lose(asset, strategy, version, "earlier assessment failed") }
            catch (t: Throwable) { failure.set(t) }
        }, "candidate-loss-9325-test")
        worker.start()
        var expected: Entry? = null
        try {
            assertTrue("lose must reach its actual mutation boundary", map.reached.await(3, TimeUnit.SECONDS))
            expected = replacement(old)
            if (expected == null) assertTrue(map.remove(asset, old))
            else assertTrue(map.replace(asset, old, expected))
        } finally {
            map.resume.countDown()
            worker.join(3_000L)
        }
        assertFalse("loss worker must finish", worker.isAlive)
        assertNull(failure.get())
        assertSame("only the captured resident entry belongs to the older loss", expected, map[asset])
        if (expected != null) assertEquals(listOf(expected), CryptoStrategyCandidateBooks7803.readyFor(asset, expected.candidateVersion))
    }

    @Test fun matching_loss_retires_its_original_ready() = withBook { map, old ->
        CryptoStrategyCandidateBooks7803.lose(asset, strategy, old.candidateVersion, "invalidated")
        assertEquals(State.LOST, map[asset]?.state)
        assertEquals(old.candidateVersion, map[asset]?.candidateVersion)
        assertTrue(CryptoStrategyCandidateBooks7803.readyFor(asset, old.candidateVersion).isEmpty())
    }

    @Test fun different_revision_loss_keeps_ready() = withBook { map, old ->
        CryptoStrategyCandidateBooks7803.lose(asset, strategy, old.candidateVersion + 1L, "other revision")
        assertSame(old, map[asset])
    }

    @Test fun delayed_loss_cannot_retire_new_revision() = pausedLoss(11L) {
        it.copy(candidateVersion = 12L, score = 96, conviction = 93.0, reason = "new trigger")
    }

    @Test fun delayed_loss_cannot_retire_renewed_same_revision() = pausedLoss(11L) {
        it.copy(updatedAtMs = System.currentTimeMillis(), reason = "fresh assessment")
    }

    @Test fun delayed_loss_cannot_recreate_a_removed_entry() = pausedLoss(11L) { null }

    @Test fun unspecified_revision_loss_still_owns_only_its_captured_entry() = pausedLoss(0L) {
        it.copy(candidateVersion = 12L, reason = "replacement after lookup")
    }
}
