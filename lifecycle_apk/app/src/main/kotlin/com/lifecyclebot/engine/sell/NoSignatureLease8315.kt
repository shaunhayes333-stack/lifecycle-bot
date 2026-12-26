package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.data.Position
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8315 — AN EMERGENCY THAT SIGNED NOTHING KEEPS ITS LEASE AND ITS CADENCE.
 *
 * 5.0.8314 live: Au's emergency ended ROUTE_FAILED_NO_SIGNATURE on every attempt and re-fired ~400 ms later
 * (redispatchGap avg 402 ms, n=595). requestSell's terminal branch released the CloseLease on NO_SIGNATURE with no
 * retry delay, so the tick loop, the risk clock and the rapid stop monitor each re-acquired a fresh lease at once.
 *
 * Why not "recordRetry, then release": the 2 s floor (nextEligibleMs) and the 8094 self-retry both live on the lease —
 * scheduleEmergencyRetry8094 fires only while `current(mint) != null` — so a release right after would discard both and
 * change nothing. Here an EMERGENCY NO_SIGNATURE keeps its lease exactly as FAILED_RETRYABLE does: [CloseLease.recordRetry]
 * flips it out of flight (never a blocking lease: 3915 counts only in-flight leases for SellOnlySafeMode and the
 * CLOSE_LEASE_LEAK_AFTER_NO_SIGNATURE doctor), sets the 2 s floor, and the lease re-dispatches itself when the floor
 * passes; acquire() meanwhile refuses every re-fire until the 7807 cadence (2 / 3 / 5 / 8 / 10 s) allows the next one,
 * and single-flights it. A non-emergency NO_SIGNATURE releases as before (its exit re-asks on its own tick cadence).
 * Nothing here signs or sends; SignedTxLedger8085 and the lease still refuse a second concurrent sell.
 */
object NoSignatureLease8315 {

    /**
     * V5.0.9465 — an ordinary route that definitively submitted nothing still has
     * to wake its next attempt. It must NOT retain a blocking lease, pretend to
     * await finality, or leave a mint-only queue item for a later re-entry.
     *
     * Only the provider-exhaustion branch calls [retryUnsubmitted9465]. Dust,
     * unknown quantity, signed/possibly landed transactions and deliberate holds
     * keep their existing owners. The 9430/7807 five-second normal cadence is
     * unchanged. At wake-up requestSell rechecks today's holding and exit rules.
     */
    data class Key9465(val mint: String, val positionId: String, val entryTimeMs: Long,
                       val generation: Long, val paper: Boolean)
    class Retry9465 internal constructor(val key: Key9465, val lot: Position,
                                         val reason: String, val queuedAtMs: Long, val dueAtMs: Long)
    private val retries9465 = ConcurrentHashMap<Key9465, Retry9465>()
    @Volatile var normalRetry9465: ((Retry9465) -> Unit)? = null

    /** Pure eligibility; this is a transport outcome, never a new exit signal. */
    fun eligible9465(reason: String, result: String, signatureMayLand: Boolean, paper: Boolean): Boolean =
        result == "ROUTE_FAILED_NO_SIGNATURE" && !paper && !signatureMayLand &&
            reason.isNotBlank() && !ProtectiveExitClass7807.isEmergency(reason)

    fun retryUnsubmitted9465(mint: String, lot: Position, reason: String, generation: Long,
                            signatureMayLand: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!eligible9465(reason, "ROUTE_FAILED_NO_SIGNATURE", signatureMayLand, lot.isPaperPosition) ||
            mint.isBlank() || !lot.isOpen || lot.entryTime <= 0L || generation < 0L) return false
        return queue9465(mint, lot, reason, generation, nowMs, ProtectiveExitClass7807.capNormalWindowMs(Long.MAX_VALUE))
    }

    // Only the exhausted ladder creates this failure, after unresolved signature adoption.
    // An exception from an attempted broadcast, even one saying NO_SIGNATURE, is never this type.
    class ProvidersExhausted(message: String) : RuntimeException(message) {
        fun wakeEmergency(mint: String, lot: Position, reason: String, generation: Long, signatureMayLand: Boolean,
                          nowMs: Long = System.currentTimeMillis()): Boolean {
            if (!ProtectiveExitClass7807.isEmergency(reason) || signatureMayLand || generation <= 0L ||
                mint.isBlank() || !lot.isOpen || lot.isPaperPosition || lot.positionId.isBlank() ||
                lot.entryTime <= 0L || !idleUnsigned(mint)) return false
            // The no-signature branch already released its lease. A direct sweep never had one.
            // Use the same lot and generation checks as the ordinary wake, on the emergency cadence.
            return queue9465(mint, lot, reason, generation, nowMs,
                ProtectiveExitClass7807.emergencyRetryDelayMs(ProtectiveExitClass7807.attemptFor(mint, 1)))
        }
    }

    private fun idleUnsigned(mint: String): Boolean {
        val job = SellJobRegistry.get(mint) ?: return false
        return job.status == SellJobStatus.IDLE && job.signature.isNullOrBlank() &&
            !CloseLease.isLeased(mint) && !BalanceProofWaitState.isWaiting(mint)
    }

    private fun queue9465(mint: String, lot: Position, reason: String, generation: Long, nowMs: Long, delayMs: Long): Boolean {
        val wake = normalRetry9465 ?: return false
        val key = Key9465(mint, lot.positionId, lot.entryTime, generation, lot.isPaperPosition)
        val retry = Retry9465(key, lot, CloseLease.canonicalReason(reason), nowMs, nowMs + delayMs)
        if (retries9465.putIfAbsent(key, retry) != null) return false
        return try {
            wake(retry)
            true
        } catch (_: Exception) {
            retries9465.remove(key, retry)
            false
        }
    }

    /** Same-position partials remain eligible; a re-entry, mode switch or restart does not. */
    fun current9465(retry: Retry9465, mint: String, lot: Position, generation: Long,
                    paper: Boolean, running: Boolean): Boolean =
        running && mint == retry.key.mint && generation == retry.key.generation &&
            paper == retry.key.paper && lot.isOpen && lot.isPaperPosition == retry.key.paper &&
            lot.positionId == retry.key.positionId && lot.entryTime == retry.key.entryTimeMs &&
            SellLot.matches(retry.lot, lot) &&
            (!ProtectiveExitClass7807.isEmergency(retry.reason) || idleUnsigned(mint))

    /** One timer owns this wake. Consume before requestSell so a new route failure can schedule its next wake. */
    fun take9465(retry: Retry9465, nowMs: Long): Boolean =
        nowMs >= retry.dueAtMs && retries9465.remove(retry.key, retry)

    fun release9465(retry: Retry9465) { retries9465.remove(retry.key, retry) }

    /** Pure: does [result] under [reason] keep the lease — an emergency that produced no signature? */
    fun keepsLease8315(reason: String?, result: String): Boolean =
        result == "ROUTE_FAILED_NO_SIGNATURE" && ProtectiveExitClass7807.isEmergency(reason)

    /**
     * Executor.requestSell terminal branch: settle the lease of [mint] for [result]. An emergency NO_SIGNATURE records a
     * retry (2 s floor, 7807 cadence on re-entry, 8094 self-retry) and keeps the lease; every other terminal result
     * releases it as before. Returns true when the lease was kept.
     */
    fun settle8315(mint: String, reason: String, result: String): Boolean {
        if (!keepsLease8315(reason, result)) {
            CloseLease.release(mint, result)
            return false
        }
        val attempt = CloseLease.recordRetry(mint, "NO_SIGNATURE")
        if (attempt == 0) return false
        try {
            PipelineHealthCollector.labelInc("EMERGENCY_NO_SIGNATURE_LEASE_KEPT_8315")
            ForensicLogger.lifecycle("EMERGENCY_NO_SIGNATURE_LEASE_KEPT_8315",
                "mint=${mint.take(10)} reason=${reason.take(60)} attempt=$attempt waitMs=${CloseLease.msUntilEligible(mint)} action=cadence_retry_no_release")
        } catch (_: Throwable) {}
        return true
    }
}
