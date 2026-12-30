package com.lifecyclebot.engine.truth

import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.ArrayDeque

/**
 * The holder read's work queue (R76, 5.0.9401; live proof kept from 5.0.9882).
 *
 * V5.0.9896 (R950) — rewritten to R76's locked order. 9882 put every background read at the tail and served the head, so a
 * fresh ask for the coin the bot is looking at now waited behind up to [capacity] older reads (9842: queueDroppedOldest=230,
 * wait p90 5.6 s while it was still newest first; 64 seats on 4 threads is about 19 s more). Now:
 *  - a read a live candidate waits on (priority) is served before any background read, newest first, and is never evicted:
 *    when every seat is priority a new ask is refused, not a waiting proof dropped (9882's guarantee, kept);
 *  - every fourth hand-off serves the oldest priority read, so promotions cannot starve a waiting mint (9882, kept);
 *  - a background read is served newest first, and a full queue drops (and counts) the OLDEST background read (R76, 9401).
 * Worker count and capacity stay fixed.
 */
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

    /** The next read to serve: the oldest priority read every fourth turn, else the newest priority read; null = none waits. */
    @Synchronized private fun priorityTurn(): Runnable? {
        if (isEmpty()) return null
        val oldestFirst = ++turns % 4 == 0
        val jobs = if (oldestFirst) descendingIterator() else iterator()
        while (jobs.hasNext()) {
            val job = jobs.next()
            if (priority(job) && (if (oldestFirst) removeLastOccurrence(job) else removeFirstOccurrence(job))) return job
        }
        return null
    }

    @Synchronized private fun refill() {
        while (retry.isNotEmpty() && remainingCapacity() > 0) {
            val next = retry.removeFirst()
            if (priority(next)) check(offerFirst(next)) else dropped(next)
        }
    }

    // Every ask goes in at the head, so the head is the newest; priority reads are picked out ahead of it.
    override fun poll(): Runnable? = (priorityTurn() ?: super.poll()).also { refill() }
    override fun poll(timeout: Long, unit: TimeUnit): Runnable? =
        (priorityTurn() ?: super.poll(timeout, unit)).also { refill() }
    override fun take(): Runnable = (priorityTurn() ?: super.take()).also { refill() }

    @Synchronized override fun offer(e: Runnable): Boolean {
        refill()
        if (offerFirst(e)) return true
        // Full: evict only background work, the oldest first (R76). If all seats belong to pending live proof, reject this
        // submission rather than silently dropping one.
        val old = oldestBackground() ?: return false
        if (removeLastOccurrence(old)) dropped(old)
        return offerFirst(e)
    }

    private fun oldestBackground(): Runnable? {
        val jobs = descendingIterator()
        while (jobs.hasNext()) { val job = jobs.next(); if (!priority(job)) return job }
        return null
    }

    /** A scan request may already occupy a seat when the live door needs it. */
    @Synchronized fun promote(matches: (Runnable) -> Boolean) {
        val old = firstOrNull(matches) ?: return
        if (remove(old)) {
            // Only offer()/promote() submit, so removing a seat makes room.
            check(offerFirst(old))
        }
    }
}
