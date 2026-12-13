package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/** Keeps the four-pass caller budget without dropping a revision that moved during the last pass. */
internal class ReconciliationPassRunner9304<T>(
    private val publication: ReconciliationPublication8372,
    schedule: (Runnable) -> Unit,
    private val pass: (T?) -> Boolean,
    private val onFollowUp: () -> Unit = {},
    private val onDeferred: () -> Unit = {},
    private val onAsyncFailure: (Throwable) -> Unit = {},
) {
    private val epoch = AtomicLong(0L)
    private val continuation = CoalescedJournalWork8077(
        schedule = schedule,
        publish = { requestedEpoch ->
            if (requestedEpoch == epoch.get().toString()) {
                try { run() } catch (failure: Throwable) { reportFailure(failure) }
            }
        },
    )

    /** [pass] returns true when a failed claim still needs its requested state reconciled. */
    fun run(precomputed: T? = null) {
        var input = precomputed
        repeat(MAX_PASSES) { round ->
            val coalesced = try {
                pass(input)
            } catch (failure: Throwable) {
                // A thrown pass still releases its publication lease in finally. Preserve a
                // revision-change request from that finally; never retry an unchanged exception.
                if (!publication.isBusy() && publication.takePending8418()) defer()
                throw failure
            }
            input = null
            if (coalesced) {
                publication.notePending8418()
                if (publication.isBusy()) return // The current owner consumes the request.
            }
            if (!publication.takePending8418()) return
            onFollowUp()
            if (round == MAX_PASSES - 1) {
                // Ownership of this observed request transfers to one delayed task. It gets a
                // fresh replay; a failed/incomplete but unchanged pass creates no timer retry.
                defer()
                return
            }
        }
    }

    /** Accounting outlives bot stop/start; only an explicit state/test reset invalidates this work. */
    fun invalidateQueuedWork() { epoch.incrementAndGet() }

    fun requestAfterSettlement9472() = defer()

    private fun defer() {
        onDeferred()
        try {
            continuation.request(epoch.get().toString())
        } catch (failure: Throwable) {
            // A rejected enqueue must not consume the only outstanding request. A subsequent
            // legitimate caller can service it; there is no immediate retry loop on rejection.
            publication.notePending8418()
            reportFailure(failure)
        }
    }

    private fun reportFailure(failure: Throwable) {
        try { onAsyncFailure(failure) } catch (_: Throwable) {}
    }

    private companion object { const val MAX_PASSES = 4 }
}
