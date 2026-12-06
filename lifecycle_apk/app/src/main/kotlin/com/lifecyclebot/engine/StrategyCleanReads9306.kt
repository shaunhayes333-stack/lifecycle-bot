package com.lifecyclebot.engine

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** An exact, ordered row-reference corpus within the journal's existing revision. */
internal class StrategyCleanCorpus9306<T : Any>(
    private val revision: Long,
    private val limit: Int,
    private val rows: List<T>,
    private val endpointHash: Int,
    private val eligibilityRevision9309: Long = 0L,
) {
    // The old endpoint fingerprint is only a hash bucket. It must not decide
    // whether two different interiors are the same input to the strategy ledger.
    private val hash = 31 * (31 * (31 * (31 * revision.hashCode() + rows.size) + limit) + endpointHash) + eligibilityRevision9309.hashCode()

    override fun hashCode(): Int = hash

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StrategyCleanCorpus9306<*> || revision != other.revision ||
            eligibilityRevision9309 != other.eligibilityRevision9309 ||
            limit != other.limit || endpointHash != other.endpointHash || rows.size != other.rows.size) return false
        if (rows === other.rows) return true
        for (i in rows.indices) if (rows[i] !== other.rows[i]) return false
        return true
    }

    /** Only a miss retains a private reference list; trade rows are never copied. */
    fun frozen9306(): StrategyCleanCorpus9306<T> =
        StrategyCleanCorpus9306(revision, limit, rows.toList(), endpointHash, eligibilityRevision9309)

    /** The computation uses the same frozen reference sequence as its key. */
    fun rows9306(): List<T> = rows
}

/**
 * Shares an in-progress exact read without holding a monitor across its providers.
 * At capacity, on a nested read, or after the existing 500ms learning-read wait
 * allowance, the caller computes the unchanged answer itself. No stale/empty
 * substitute is returned, and failures are never retained as successful results.
 */
internal class StrategyCleanReads9306<K : Any, V>(
    private val capacity: Int = 32,
    private val waitMs: Long = 500L,
) {
    private val activeLock = Any()
    private val active = HashMap<K, FutureTask<V>>()
    private val depth = ThreadLocal<Int>()

    init {
        require(capacity > 0)
        require(waitMs > 0L)
    }

    fun read9306(key: K, build: () -> V): V {
        // A nested reader may already own a provider lock needed by another
        // reader. Never join another task from inside a build, including itself.
        if ((depth.get() ?: 0) > 0) return build()
        var owner = false
        val task = synchronized(activeLock) {
            active[key] ?: if (active.size >= capacity) null else {
                FutureTask(Callable { buildScoped9306(build) }).also {
                    active[key] = it
                    owner = true
                }
            }
        } ?: return buildScoped9306(build)

        if (!owner) {
            return try {
                task.get(waitMs, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // Bounded wait also breaks a cycle through a caller-owned lock.
                buildScoped9306(build)
            } catch (failure: ExecutionException) {
                throw (failure.cause ?: failure)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw interrupted
            }
        }
        try {
            task.run()
            return try { task.get() } catch (failure: ExecutionException) {
                throw (failure.cause ?: failure)
            }
        } finally {
            synchronized(activeLock) { if (active[key] === task) active.remove(key) }
        }
    }

    private fun buildScoped9306(build: () -> V): V {
        val prior = depth.get()
        depth.set((prior ?: 0) + 1)
        try { return build() } finally {
            if (prior == null) depth.remove() else depth.set(prior)
        }
    }

    internal fun activeCount9306(): Int = synchronized(activeLock) { active.size }
}
