package com.lifecyclebot.engine.sell

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.9.775 — EMERGENT MEME surgical fix.
 *
 * Operator forensics_20260516_001259.json showed HODL/GPT positions
 * permanently blocked with `SELL_BLOCKED_ALREADY_IN_PROGRESS lock=true`
 * even though no real sell tx was in flight (no SELL_TX_BUILT, no
 * SELL_BROADCAST, no SELL_CONFIRMED, last_sell_signature empty).
 *
 * Root cause: this object was previously a plain `AtomicBoolean` with
 * no TTL. If ANY code path acquired the lock and failed to release
 * (e.g. a long-running profit-lock verifier coroutine, a thrown
 * exception that bypassed the finally, an OS-killed process restart
 * with an in-memory leftover) the lock stayed `true` forever and
 * every future sell attempt was rejected at `blockIfSellInFlight`.
 *
 * Per operator spec V5.9.775:
 *  - sell lock must have a hard TTL
 *  - must always be released on inconclusive balance checks, RPC empty,
 *    quote failures, tx build failures, retry scheduling
 *  - SELL_BLOCKED_ALREADY_IN_PROGRESS must only fire while an actual
 *    sell tx is being built/broadcast/confirmed, not while waiting for
 *    a retry
 *
 * Implementation:
 *  - one unique ownership stamp per acquisition and a separate wall clock for TTL
 *  - `tryAcquire(mint)` evicts a stale entry older than [DEFAULT_TTL_MS]
 *    before testing — so a leaked lock auto-clears on the next attempt
 *  - `isLocked(mint)` returns false for stale entries (lazy eviction)
 *  - `acquiredAtMs(mint)` returns the legacy logical stamp. Use ageMs for elapsed time.
 *  - `forceRelease(mint)` for explicit auto-recovery from blockIfSellInFlight
 */
object SellExecutionLocks {
    /**
     * Hard TTL. A live sell from quote to verify normally takes 5–30 s.
     * 60 s gives ample headroom for a slow Jupiter/PumpPortal roundtrip
     * while still auto-clearing genuine leaks within a single retry cycle.
     */
    const val DEFAULT_TTL_MS: Long = 60_000L

    internal class Ownership(private val clock: () -> Long) {
        private class Held(val at: Long, val stamp: Long, val workerId: Long)
        private val locks = ConcurrentHashMap<String, Held>()
        private val lastStamp = java.util.concurrent.atomic.AtomicLong(0L)

        // Wall clocks can repeat or step backwards. A second cleanup of the previous
        // slice must never release a new stop, even on the same millisecond.
        private fun nextStamp(now: Long): Long {
            while (true) {
                val previous = lastStamp.get()
                val stamp = maxOf(now, previous + 1L)
                if (lastStamp.compareAndSet(previous, stamp)) return stamp
            }
        }

        fun tryAcquire(mint: String): Boolean = acquireAt(mint, clock())

        private fun acquireAt(mint: String, now: Long): Boolean {
            if (mint.isBlank()) return false
            val old = locks[mint]
            if (old != null && (now - old.at < DEFAULT_TTL_MS || !locks.remove(mint, old))) return false
            return locks.putIfAbsent(mint, Held(now, nextStamp(now), Thread.currentThread().id)) == null
        }

        /** Compatibility stamp for exact handoff checks only. Never use for expiry. */
        fun acquiredAtMs(mint: String): Long? = locks[mint]?.stamp

        /** Called synchronously immediately after tryAcquire. A concurrent recovery
         * and reacquisition by another worker must not lend that worker's token. */
        internal fun workerStamp(mint: String): Long? =
            locks[mint]?.takeIf { it.workerId == Thread.currentThread().id }?.stamp

        fun releaseOwned7835(mint: String, acquiredAtMs: Long): Boolean {
            val held = locks[mint] ?: return false
            return held.stamp == acquiredAtMs && locks.remove(mint, held)
        }

        fun release(mint: String) {
            if (mint.isNotBlank()) locks.remove(mint)
        }

        fun isLocked(mint: String): Boolean {
            if (mint.isBlank()) return false
            while (true) {
                val held = locks[mint] ?: return false
                if (clock() - held.at < DEFAULT_TTL_MS) return true
                if (locks.remove(mint, held)) return false
            }
        }

        /** Diagnostics — millis since the lock was acquired, or null if not held. */
        fun ageMs(mint: String): Long? {
            if (mint.isBlank()) return null
            val ts = locks[mint] ?: return null
            return clock() - ts.at
        }

        /** Explicit recovery handle — used by Executor.blockIfSellInFlight stale-clear path. */
        fun forceRelease(mint: String): Long? {
            if (mint.isBlank()) return null
            val removed = locks.remove(mint) ?: return null
            return clock() - removed.at
        }

        /** Diagnostics. */
        fun heldCount(): Int = locks.size
    }

    private val ownership = Ownership { System.currentTimeMillis() }
    fun tryAcquire(mint: String): Boolean = ownership.tryAcquire(mint)
    fun acquiredAtMs(mint: String): Long? = ownership.acquiredAtMs(mint)
    internal fun workerStamp(mint: String): Long? = ownership.workerStamp(mint)
    fun releaseOwned7835(mint: String, acquiredAtMs: Long): Boolean = ownership.releaseOwned7835(mint, acquiredAtMs)
    fun release(mint: String) = ownership.release(mint)
    fun isLocked(mint: String): Boolean = ownership.isLocked(mint)
    fun ageMs(mint: String): Long? = ownership.ageMs(mint)
    fun forceRelease(mint: String): Long? = ownership.forceRelease(mint)
    fun heldCount(): Int = ownership.heldCount()

    /**
     * V5.0.9730 — a slice frees the lock IT took, on every way out. The partial-sell door returned from a failed, unanswered
     * or unsettled slice with the lock still held, so the stop behind it was refused "already in progress" for the rest of
     * the 60 s; and a slice that outlived its own lock freed whatever sale had taken it since.
     */
    fun releaseSlice9730(mint: String, acquiredAtMs: Long?): Boolean = acquiredAtMs != null && releaseOwned7835(mint, acquiredAtMs)

    /** V5.0.9730 — the full sale that holds each mint's close lease, as its own worker handed it over (the one live acquire). */
    private val saleOf9730 = ConcurrentHashMap<String, CloseLease.Lease>()

    fun noteSale9730(mint: String, lease: CloseLease.Lease) {
        if (saleOf9730.size > 64) saleOf9730.keys.removeIf { !CloseLease.isLeased(it) }
        saleOf9730[mint] = lease
    }

    /**
     * V5.0.9730 — a slice holds this sell lock but no close lease, so a stop raised meanwhile was invisible to it: the slice
     * went on to sign while the stop waited behind it. An unsigned, non-emergency slice stands down when an emergency holds
     * the mint's lease; one already on the wire is finished first (SignedTxLedger8085), so nothing is sold twice.
     */
    fun sliceYieldsToStop9730(mint: String, sliceReason: String): Boolean {
        val l = saleOf9730[mint] ?: return false
        if (!CloseLease.isLeased(mint)) { saleOf9730.remove(mint, l); return false }
        if (l.signalInvalidating8521 || ProtectiveExitClass7807.isEmergency(sliceReason)) return false
        if (!ProtectiveExitClass7807.isEmergency(l.emergencyReason7807 ?: l.originalExitReason)) return false
        if (try { com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(mint, "SELL") != null } catch (_: Throwable) { true }) return false
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SLICE_YIELDED_TO_STOP_9730") } catch (_: Throwable) {}
        return true
    }
}
