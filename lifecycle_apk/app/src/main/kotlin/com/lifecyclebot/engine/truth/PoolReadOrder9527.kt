package com.lifecyclebot.engine.truth

/**
 * Network reads run concurrently, but each mint publishes observations in timestamp order. Fixed stripes bound
 * lock storage; no network request runs inside this guard. [newestAt] refers to the accepted reserve caches, so an
 * invalid newer response cannot prevent a valid older one from being accepted.
 */
internal class PoolReadOrder9527 {
    private val locks = Array(64) { Any() }

    fun <T> accept(mint: String, observedAt: Long, newestAt: () -> Long,
                   superseded: () -> T, publish: () -> T): T =
        synchronized(locks[(mint.hashCode() and Int.MAX_VALUE) % locks.size]) {
            if (observedAt < newestAt()) superseded() else publish()
        }
}
