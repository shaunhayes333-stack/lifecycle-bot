package com.lifecyclebot.network

import java.util.ArrayDeque
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Enforces the existing newest-frame overload policy with an actual capacity and exact eviction accounting. */
internal class LatestFrameQueue9320<T>(private val capacity: Int, private val evicted: () -> Unit) {
    init { require(capacity > 0) }
    private val queue = ArrayDeque<T>(capacity)
    private val lock = ReentrantLock()
    private val available = lock.newCondition()
    val size: Int get() = lock.withLock { queue.size }

    fun offer(value: T) = lock.withLock {
        // LinkedBlockingDeque rejected null before any capacity change; retain that contract.
        if (value == null) throw NullPointerException()
        // Check capacity, evict and insert as one write. A consumer cannot free a slot
        // after a failed offer and then lose a second valid frame to a stale full result.
        if (queue.size == capacity) {
            queue.removeFirst()
            evicted()
        }
        queue.addLast(value)
        available.signal()
    }

    fun take(): T {
        lock.lockInterruptibly()
        try {
            while (queue.isEmpty()) available.await()
            return queue.removeFirst()
        } finally { lock.unlock() }
    }
}
