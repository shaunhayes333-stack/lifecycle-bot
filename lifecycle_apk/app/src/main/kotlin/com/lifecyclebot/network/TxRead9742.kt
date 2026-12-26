package com.lifecyclebot.network

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * V5.0.9742 — one confirmed transaction, asked of several RPCs. A node that has not indexed it yet answers "null", and that is
 * not the answer: the next node is asked at once, and nothing waits once every node has said so.
 */
internal object TxRead9742 {
    const val HEDGE_MS_9742 = 250L
    /** A blockhash is one tiny read a waiting sale stands on: the next node is asked sooner. */
    const val BLOCKHASH_HEDGE_MS_9742 = 150L
    const val BUDGET_MS_9742 = 2_500L

    /** One started request: how to stop it. */
    fun interface Started { fun stop() }

    /**
     * Pure of any network: starts [count] requests one after another ([hedgeMs] apart, or at once when the one before said
     * "nothing"), returns the first value, null when all said nothing or [budgetMs] is spent. Every request is stopped after.
     */
    fun <T : Any> first(count: Int, hedgeMs: Long, budgetMs: Long, start: (Int, (T?) -> Unit) -> Started): T? {
        val answers = LinkedBlockingQueue<List<T>>()   // one entry a finished request: its value, or empty
        val running = ArrayList<Started>(count)
        val end = System.nanoTime() + budgetMs * 1_000_000L
        var finished = 0
        fun take(waitMs: Long): T? {
            val a = answers.poll(waitMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS) ?: return null
            finished++
            return a.firstOrNull()
        }
        fun left(): Long = (end - System.nanoTime()) / 1_000_000L
        try {
            for (i in 0 until count) {
                if (i > 0) take(minOf(hedgeMs, left()))?.let { return it }
                if (left() <= 0L) break
                running.add(start(i) { v -> answers.offer(listOfNotNull(v)) })
            }
            while (finished < running.size && left() > 0L) take(left())?.let { return it }
            return null
        } finally { running.forEach { try { it.stop() } catch (_: Exception) {} } }
    }
}
