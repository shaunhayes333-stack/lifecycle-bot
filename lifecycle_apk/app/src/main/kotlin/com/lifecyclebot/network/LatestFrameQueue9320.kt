package com.lifecyclebot.network

import java.util.concurrent.LinkedBlockingDeque

/** Enforces the existing newest-frame overload policy with an actual capacity and exact eviction accounting. */
internal class LatestFrameQueue9320<T>(capacity: Int, private val evicted: () -> Unit) {
    private val queue = LinkedBlockingDeque<T>(capacity)
    val size: Int get() = queue.size
    fun offer(value: T) {
        while (!queue.offerLast(value)) {
            if (queue.pollFirst() != null) evicted()
        }
    }
    fun take(): T = queue.takeFirst()
}
