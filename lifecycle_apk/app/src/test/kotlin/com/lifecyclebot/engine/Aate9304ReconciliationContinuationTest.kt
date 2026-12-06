package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ReconciliationPassRunner9304
import com.lifecyclebot.engine.truth.ReconciliationPublication8372
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class Aate9304ReconciliationContinuationTest {
    private class Harness {
        val publication = ReconciliationPublication8372()
        val queued = ConcurrentLinkedQueue<Runnable>()
        val inputs = mutableListOf<String?>()
        var revision = 0
        var passes = 0
        var moveThrough = 0
        var coherent = true
        var throwOnPass = -1
        var rejectSchedule = false
        var failures = 0
        var beforeFinish: () -> Unit = {}
        var afterRejectedClaim: () -> Unit = {}
        val runner = ReconciliationPassRunner9304<String>(
            publication = publication,
            schedule = {
                if (rejectSchedule) throw RejectedExecutionException("test scheduler rejected")
                queued.add(it)
            },
            pass = { input ->
                val key = "revision-$revision"
                val lease = publication.claim(key)
                if (lease == null) {
                    afterRejectedClaim()
                    publication.needsFollowUpAfterFailedClaim9304(key)
                } else {
                    passes++
                    inputs.add(input)
                    var completed = false
                    try {
                        if (passes <= moveThrough) revision++
                        beforeFinish()
                        if (passes == throwOnPass) error("test pass failed")
                        completed = coherent
                    } finally {
                        publication.finish(lease, "revision-$revision", completed)
                    }
                    false
                }
            },
            onAsyncFailure = { failures++ },
        )
    }

    @Test fun a_revision_move_in_round_four_gets_a_fresh_delayed_pass_without_an_external_request() {
        val h = Harness().apply { moveThrough = 4 }
        h.runner.run("first immutable replay")
        assertEquals(4, h.passes)
        assertNull(h.publication.completedKey())
        assertFalse(h.publication.isBusy())
        assertEquals(1, h.queued.size)
        h.queued.remove().run()
        assertEquals(5, h.passes)
        assertEquals("revision-4", h.publication.completedKey())
        assertEquals(listOf("first immutable replay", null, null, null, null), h.inputs)
        assertTrue(h.queued.isEmpty())
        assertFalse(h.publication.takePending8418())
    }

    @Test fun continued_revision_changes_use_four_pass_batches_and_one_queued_slot() {
        val h = Harness().apply { moveThrough = 12 }
        repeat(3) {
            h.runner.run()
            assertEquals((it + 1) * 4, h.passes)
            assertEquals(1, h.queued.size)
        }
        h.queued.remove().run()
        assertEquals(13, h.passes)
        assertEquals("revision-12", h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun a_continuation_that_reaches_its_budget_yields_before_another_batch() {
        val h = Harness().apply { moveThrough = 8 }
        h.runner.run()
        h.queued.remove().run()
        assertEquals(8, h.passes)
        assertNull(h.publication.completedKey())
        assertEquals(1, h.queued.size)
        h.queued.remove().run()
        assertEquals(9, h.passes)
        assertEquals("revision-8", h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun a_coherent_unchanged_revision_is_reused_without_timer_work() {
        val h = Harness()
        repeat(5) { h.runner.run() }
        assertEquals(1, h.passes)
        assertEquals("revision-0", h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun an_unchanged_incomplete_pass_never_spins_or_becomes_current() {
        val h = Harness().apply { coherent = false }
        h.runner.run()
        assertEquals(1, h.passes)
        assertNull(h.publication.completedKey())
        assertFalse(h.publication.isBusy())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun a_competing_caller_leaves_follow_up_with_the_existing_owner() {
        val h = Harness()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val error = AtomicReference<Throwable?>(null)
        h.beforeFinish = {
            entered.countDown()
            check(release.await(3, TimeUnit.SECONDS))
        }
        val owner = Thread {
            try { h.runner.run() } catch (t: Throwable) { error.set(t) }
        }
        owner.start()
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            h.runner.run()
            assertTrue(h.publication.isBusy())
            assertTrue(h.queued.isEmpty())
        } finally {
            release.countDown()
            owner.join(3_000)
        }
        assertFalse(owner.isAlive)
        assertNull(error.get())
        assertEquals(1, h.passes)
        assertEquals("revision-0", h.publication.completedKey())
        assertFalse(h.publication.isBusy())
        assertFalse(h.publication.takePending8418())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun owner_release_after_a_failed_claim_does_not_drop_the_newer_requested_key() {
        val h = Harness()
        val owner = requireNotNull(h.publication.claim("revision-0"))
        h.revision = 1
        h.afterRejectedClaim = {
            h.publication.finish(owner, "revision-0", coherent = true)
            h.afterRejectedClaim = {}
        }
        h.runner.run()
        assertEquals(1, h.passes)
        assertEquals("revision-1", h.publication.completedKey())
        assertFalse(h.publication.isBusy())
        assertFalse(h.publication.takePending8418())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun a_failed_claim_reuses_the_requested_key_if_the_owner_has_completed_it() {
        val h = Harness()
        val owner = requireNotNull(h.publication.claim("revision-0"))
        h.afterRejectedClaim = { h.publication.finish(owner, "revision-0", coherent = true) }
        h.runner.run()
        assertEquals(0, h.passes)
        assertEquals("revision-0", h.publication.completedKey())
        assertFalse(h.publication.takePending8418())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun an_unknown_failed_claim_gets_one_real_pass_and_does_not_spin() {
        val publication = ReconciliationPublication8372()
        val owner = requireNotNull(publication.claim(null))
        val queued = mutableListOf<Runnable>()
        var attempts = 0
        val runner = ReconciliationPassRunner9304<String>(publication, { queued.add(it) }, pass = {
            attempts++
            val lease = publication.claim(null)
            if (lease == null) {
                publication.finish(owner, null, coherent = false)
                publication.needsFollowUpAfterFailedClaim9304(null)
            } else {
                publication.finish(lease, null, coherent = false)
                false
            }
        })
        runner.run()
        assertEquals(2, attempts)
        assertNull(publication.completedKey())
        assertFalse(publication.isBusy())
        assertFalse(publication.takePending8418())
        assertTrue(queued.isEmpty())
    }

    @Test fun a_changed_revision_survives_a_failed_pass_without_reusing_its_replay() {
        val h = Harness().apply { moveThrough = 1; throwOnPass = 1 }
        try {
            h.runner.run("failed replay")
            fail("The synchronous failure must remain visible")
        } catch (expected: IllegalStateException) {
            assertEquals("test pass failed", expected.message)
        }
        assertFalse(h.publication.isBusy())
        assertEquals(1, h.queued.size)
        h.queued.remove().run()
        assertEquals("revision-1", h.publication.completedKey())
        assertEquals(listOf("failed replay", null), h.inputs)
        assertTrue(h.queued.isEmpty())
    }

    @Test fun an_unchanged_async_failure_is_reported_once_and_does_not_retry_itself() {
        val h = Harness().apply { moveThrough = 4; throwOnPass = 5 }
        h.runner.run()
        h.queued.remove().run()
        assertEquals(1, h.failures)
        assertEquals(5, h.passes)
        assertFalse(h.publication.isBusy())
        assertNull(h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
        h.runner.run()
        assertEquals("revision-4", h.publication.completedKey())
    }

    @Test fun schedule_rejection_preserves_the_request_without_a_retry_loop() {
        val h = Harness().apply { moveThrough = 4; rejectSchedule = true }
        h.runner.run()
        assertEquals(4, h.passes)
        assertEquals(1, h.failures)
        assertTrue(h.queued.isEmpty())
        assertTrue(h.publication.takePending8418())
        h.publication.notePending8418()
        h.rejectSchedule = false
        h.runner.run()
        assertEquals("revision-4", h.publication.completedKey())
        assertFalse(h.publication.takePending8418())
    }

    @Test fun reset_invalidates_an_old_queued_continuation() {
        val h = Harness().apply { moveThrough = 4 }
        h.runner.run()
        h.runner.invalidateQueuedWork()
        h.queued.remove().run()
        assertEquals(4, h.passes)
        assertNull(h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
    }

    @Test fun a_new_request_after_reset_can_reuse_the_one_queued_slot() {
        val h = Harness().apply { moveThrough = 8 }
        h.runner.run()
        h.runner.invalidateQueuedWork()
        h.runner.run()
        assertEquals(1, h.queued.size)
        h.queued.remove().run()
        assertEquals(9, h.passes)
        assertEquals("revision-8", h.publication.completedKey())
        assertTrue(h.queued.isEmpty())
    }
}
