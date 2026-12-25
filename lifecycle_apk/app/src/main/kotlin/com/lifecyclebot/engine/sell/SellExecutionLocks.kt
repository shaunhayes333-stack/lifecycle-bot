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
 *  - timestamp-keyed `ConcurrentHashMap<String, Long>` (millis acquired)
 *  - `tryAcquire(mint)` evicts a stale entry older than [DEFAULT_TTL_MS]
 *    before testing — so a leaked lock auto-clears on the next attempt
 *  - `isLocked(mint)` returns false for stale entries (lazy eviction)
 *  - `acquiredAtMs(mint)` exposed for forensics (SELL_LOCK_STALE_CLEARED)
 *  - `forceRelease(mint)` for explicit auto-recovery from blockIfSellInFlight
 */
object SellExecutionLocks {
    /**
     * Hard TTL. A live sell from quote to verify normally takes 5–30 s.
     * 60 s gives ample headroom for a slow Jupiter/PumpPortal roundtrip
     * while still auto-clearing genuine leaks within a single retry cycle.
     */
    const val DEFAULT_TTL_MS: Long = 60_000L

    private val locks = ConcurrentHashMap<String, Long>()

    fun tryAcquire(mint: String): Boolean {
        if (mint.isBlank()) return false
        val now = System.currentTimeMillis()
        // Evict stale entry first so a previously leaked lock cannot
        // block a fresh sell attempt forever.
        val existing = locks[mint]
        if (existing != null && (now - existing) >= DEFAULT_TTL_MS) {
            locks.remove(mint, existing)
        }
        // putIfAbsent returns null when the key was not present — i.e.
        // we successfully acquired. Any non-null return means another
        // (fresh) lock holder beat us to it.
        return locks.putIfAbsent(mint, now) == null
    }

    fun acquiredAtMs(mint: String): Long? = locks[mint]

    fun releaseOwned7835(mint: String, acquiredAtMs: Long): Boolean = locks.remove(mint, acquiredAtMs)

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

    fun release(mint: String) {
        if (mint.isNotBlank()) locks.remove(mint)
    }

    fun isLocked(mint: String): Boolean {
        if (mint.isBlank()) return false
        val ts = locks[mint] ?: return false
        val now = System.currentTimeMillis()
        if ((now - ts) >= DEFAULT_TTL_MS) {
            // Lazy eviction — never report a stale lock as held.
            locks.remove(mint, ts)
            return false
        }
        return true
    }

    /** Diagnostics — millis since the lock was acquired, or null if not held. */
    fun ageMs(mint: String): Long? {
        if (mint.isBlank()) return null
        val ts = locks[mint] ?: return null
        return System.currentTimeMillis() - ts
    }

    /** Explicit recovery handle — used by Executor.blockIfSellInFlight stale-clear path. */
    fun forceRelease(mint: String): Long? {
        if (mint.isBlank()) return null
        val removed = locks.remove(mint) ?: return null
        return System.currentTimeMillis() - removed
    }

    /** Diagnostics. */
    fun heldCount(): Int = locks.size
}
