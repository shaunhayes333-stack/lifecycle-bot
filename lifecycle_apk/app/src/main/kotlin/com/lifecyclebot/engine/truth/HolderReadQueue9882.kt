package com.lifecyclebot.engine.truth

import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.ArrayDeque

/** A proof requested by a live candidate must not be evicted by a background scan.
 * Existing worker count and capacity stay fixed; rejection releases the submitter's
 * reservation, and no rejected read is counted as a completed provider answer. */
internal class HolderReadQueue9882(
    capacity: Int,
    private val priority: (Runnable) -> Boolean,
    private val dropped: (Runnable) -> Unit
) : LinkedBlockingDeque<Runnable>(capacity) {
    // A full priority queue can reject an otherwise ready live coin. Keep a bounded
    // retry reservation, served by the existing workers. No timer or busy resubmit.
    private val retryLimit = minOf(capacity, 8)
    private val retry = ArrayDeque<Runnable>()
    private var turns = 0

    @Synchronized fun deferLive(job: Runnable): Boolean {
        if (!priority(job)) return false
        if (offerFirst(job)) return true // the worker already released a seat
        if (retry.size >= retryLimit) return false
        retry.addLast(job)
        return true
    }

    // No lock is held over a blocking operation. Every fourth handoff serves the
    // oldest qualified read so repeated promotions cannot starve a waiting mint.
    @Synchronized private fun oldestTurn(): Runnable? {
        if (isEmpty() || ++turns % 4 != 0) return null
        val jobs = descendingIterator()
        while (jobs.hasNext()) {
            val old = jobs.next()
            if (priority(old) && removeLastOccurrence(old)) return old
        }
        return null
    }

    @Synchronized private fun refill() {
        while (retry.isNotEmpty() && remainingCapacity() > 0) {
            val next = retry.removeFirst()
            if (priority(next)) check(offerFirst(next)) else dropped(next)
        }
    }

    override fun poll(): Runnable? = (oldestTurn() ?: super.poll()).also { refill() }
    override fun poll(timeout: Long, unit: TimeUnit): Runnable? =
        (oldestTurn() ?: super.poll(timeout, unit)).also { refill() }
    override fun take(): Runnable = (oldestTurn() ?: super.take()).also { refill() }

    @Synchronized override fun offer(e: Runnable): Boolean {
        refill()
        if (putByPriority(e)) return true
        // Remove only background work. If all seats belong to pending live
        // proof, reject this submission rather than silently dropping one.
        val old = firstOrNull { !priority(it) } ?: return false
        if (remove(old)) dropped(old)
        return putByPriority(e)
    }

    private fun putByPriority(e: Runnable): Boolean =
        if (priority(e)) offerFirst(e) else offerLast(e)

    /** A scan request may already occupy a seat when the live door needs it. */
    @Synchronized fun promote(matches: (Runnable) -> Boolean) {
        val old = firstOrNull(matches) ?: return
        if (remove(old)) {
            // Only offer()/promote() submit, so removing a seat makes room.
            check(offerFirst(old))
        }
    }
}
