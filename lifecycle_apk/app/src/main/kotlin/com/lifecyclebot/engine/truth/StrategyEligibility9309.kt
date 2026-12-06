package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * Versions only the mutable mint membership read by StrategyTruthLedger.
 * The journal revision cannot describe a quarantine or a proven release with no new trade.
 * No policy, history scan, logging or economic provider runs inside this short monitor.
 */
internal object StrategyEligibility9309 {
    private val lock = Any()
    private val revision = AtomicLong(0L)

    fun revision9309(): Long = revision.get()

    /** [mutation] changes only an owning authority's membership and returns whether it changed. */
    fun change9309(mutation: () -> Boolean): Boolean = synchronized(lock) {
        mutation().also { changed -> if (changed) revision.incrementAndGet() }
    }

    /** A cache hit cannot cross a completed membership mutation unnoticed. */
    fun isCurrent9309(expected: Long): Boolean = synchronized(lock) { revision.get() == expected }

    /** Publication is fenced against a mutation; the action may only update the bounded clean cache. */
    fun publishIfCurrent9309(expected: Long, publish: () -> Unit): Boolean = synchronized(lock) {
        if (revision.get() != expected) false else { publish(); true }
    }
}
