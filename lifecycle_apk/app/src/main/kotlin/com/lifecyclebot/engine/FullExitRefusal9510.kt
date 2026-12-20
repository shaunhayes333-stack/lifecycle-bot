package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Observation only: one full exit's refusing door and worker result, bound to its original lot. */
object FullExitRefusal9510 {
    data class Receipt(
        val attempt: Long, val mint: String, val positionId: String, val entryMs: Long, val paper: Boolean,
        val reason: String, val startedMs: Long, val refusedMs: Long, val returnedMs: Long,
        val door: String, val authorityResult: String, val detail: String,
        val workerState9644: String = "NOT_STARTED",
        val workerStartedMs9644: Long = 0L,
        val workerCompletedMs9644: Long = 0L,
        val canonicalOperationId9644: String = "",
    ) {
        fun line(): String = "attempt=$attempt mint=$mint pid=$positionId entryMs=$entryMs paper=$paper " +
            "startedMs=$startedMs refusedMs=$refusedMs returnedMs=$returnedMs authority=$authorityResult " +
            "worker=$workerState9644 workerStart=$workerStartedMs9644 workerDone=$workerCompletedMs9644 " +
            "operation=$canonicalOperationId9644 detail=$detail"
    }

    private data class Door(val name: String, val atMs: Long, val detail: String)
    private data class WorkerResult9644(
        val authority: String,
        val completedAtMs: Long,
        val canonicalOperationId: String,
        val terminal: Boolean,
    )

    class Attempt internal constructor(
        val id: Long, val mint: String, val positionId: String, val entryMs: Long, val paper: Boolean,
        val reason: String, val startedMs: Long,
    ) {
        private val refusal = AtomicReference<Door?>()
        private val workerStarted9644 = AtomicLong(0L)
        private val workerResult9644 = AtomicReference<WorkerResult9644?>()

        internal fun matches(mint: String, lot: Position): Boolean = this.mint == mint && paper == lot.isPaperPosition &&
            positionId == lot.positionId && entryMs == lot.entryTime && (positionId.isNotBlank() || entryMs > 0L)

        internal fun note(name: String, detail: String, nowMs: Long) {
            // The most specific existing door records first; a caller's generic fallback cannot replace it.
            refusal.compareAndSet(null, Door(name, nowMs, detail.take(240)))
        }

        internal fun workerStarted9644(nowMs: Long = System.currentTimeMillis()) {
            workerStarted9644.compareAndSet(0L, nowMs)
        }

        /**
         * A capture owned by this attempt reports the eventual settled canonical slice back to the same lot even when the
         * caller already stopped waiting. The callback is observational: it neither applies nor accepts the receipt.
         */
        internal fun capture9644(): com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527 =
            captureWithDelivery(null)

        // A fraction-one native callback retains its own once-only delivery and return value.
        // Observe the same settlement even if the caller already left its wait.
        internal fun captureWithDelivery(native: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527?) =
            com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527(
                com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527 { receipt ->
                    try {
                        if (paper) workerCompleted9644("PAPER_CONFIRMED", receipt)
                        else workerCompleted9644("CONFIRMED", receipt)
                    } catch (_: Throwable) {}
                    native?.deliver8527(receipt) ?: true
                },
            )

        internal fun workerCompleted9644(
            authority: String,
            receipt: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            workerStarted9644(nowMs)
            val exact = receipt?.takeIf {
                it.mint == mint && it.mode == (if (paper) "paper" else "live") &&
                    positionId.isNotBlank() && it.positionId == positionId && entryMs > 0L && it.openedAtMs == entryMs &&
                    it.operationId.isNotBlank() && !it.operationId.startsWith("canonical-slice8527:")
            }
            // A canonical mutation captured before a failed accounting fanout is not a settled worker.
            val settled = authority == (if (paper) "PAPER_CONFIRMED" else "CONFIRMED")
            val result = WorkerResult9644(authority, nowMs, exact?.operationId.orEmpty(), settled && exact?.terminal == true)
            // A request may return FAILED_RETRYABLE before the exact finality callback lands. Retain that first result,
            // but permit one monotonic upgrade to the exact terminal receipt. Never replace an already-proven terminal.
            var recorded = false
            while (true) {
                val prior = workerResult9644.get()
                if (prior?.terminal == true || (prior != null && !result.terminal)) break
                if (workerResult9644.compareAndSet(prior, result)) { recorded = true; break }
            }
            val workerElapsed9644 = (nowMs - workerStarted9644.get()).coerceAtLeast(0L)
            // Exact applied receipts are always evidence. A nonterminal result gets a new forensic row only when the
            // original worker crossed the supervisor wait; ordinary fast refusals already have their existing door logs.
            // This avoids turning observation continuity into another ErrorLogger/forensic storm.
            if (recorded && (result.terminal ||
                    workerElapsed9644 >= com.lifecyclebot.engine.sell.ExitDispatchLatency7948.SUPERVISOR_SELL_WAIT_MS_7948)) {
                try {
                    ForensicLogger.lifecycle(
                        "FULL_EXIT_WORKER_RECEIPT_9644",
                        "attempt=$id mint=$mint positionId=$positionId entryMs=$entryMs paper=$paper reason=$reason " +
                            "authority=$authority operation=${result.canonicalOperationId.ifBlank { "none" }} " +
                            "terminal=${result.terminal} workerMs=$workerElapsed9644",
                    )
                } catch (_: Throwable) {}
            }
        }

        fun receipt(result: String, nowMs: Long = System.currentTimeMillis()): Receipt {
            val stop = refusal.get()
            val workerStart = workerStarted9644.get()
            val workerResult = workerResult9644.get()
            val workerState = when {
                workerResult?.terminal == true && workerResult.canonicalOperationId.isNotBlank() -> "APPLIED_EXACT_RECEIPT"
                workerResult != null -> "COMPLETED_NO_EXACT_RECEIPT"
                workerStart > 0L -> "IN_FLIGHT"
                else -> "NOT_STARTED"
            }
            val fallbackDoor = when (workerState) {
                "APPLIED_EXACT_RECEIPT" -> "FULL_EXIT_APPLIED_RECEIPT_9644"
                "COMPLETED_NO_EXACT_RECEIPT" -> "FULL_EXIT_COMPLETED_NO_EXACT_RECEIPT_9644"
                "IN_FLIGHT" -> "FULL_EXIT_WORKER_IN_FLIGHT_9644"
                else -> "FULL_EXIT_DOOR_UNRECORDED_9510"
            }
            return Receipt(id, mint, positionId, entryMs, paper, reason, startedMs, stop?.atMs ?: 0L, nowMs,
                stop?.name ?: fallbackDoor, workerResult?.authority ?: result, stop?.detail.orEmpty(),
                workerState, workerStart, workerResult?.completedAtMs ?: 0L, workerResult?.canonicalOperationId.orEmpty())
        }
    }

    /**
     * An executor can throw after enqueue (for example during worker creation). Both paths
     * must acquire the very same runnable. FutureTask.run() is single-owner even if the
     * rejected caller and the pool race. The supervisor may stop waiting without cancellation.
     */
    internal fun <T> dispatchOnce(
        pool: java.util.concurrent.Executor, work: java.util.concurrent.Callable<T>,
    ): java.util.concurrent.Future<T> {
        val task = java.util.concurrent.FutureTask(work)
        try { pool.execute(task) } catch (_: Throwable) { task.run() }
        return task
    }

    private val serial = AtomicLong()
    private val active = ThreadLocal<Attempt?>()

    fun begin(ts: TokenState, lot: Position, reason: String, nowMs: Long = System.currentTimeMillis()): Attempt =
        Attempt(serial.incrementAndGet(), ts.mint, lot.positionId, lot.entryTime, lot.isPaperPosition, reason, nowMs)

    fun current(): Attempt? = active.get()

    /** The captured attempt is explicitly carried to a supervisor worker; pool threads never retain it. */
    fun <T> within(attempt: Attempt?, action: () -> T): T {
        val prior = active.get()
        if (attempt == null) active.remove() else active.set(attempt)
        return try { action() } finally { if (prior == null) active.remove() else active.set(prior) }
    }

    fun note(ts: TokenState, door: String, detail: String = "", nowMs: Long = System.currentTimeMillis(),
             lot: Position = ts.position) {
        val attempt = active.get() ?: return
        if (attempt.matches(ts.mint, lot)) attempt.note(door, detail, nowMs)
    }

    /** Return the authority's original result unchanged, even if diagnostics fail. */
    fun <T> result(ts: TokenState, result: T, door: String, lot: Position = ts.position): T {
        try { note(ts, door, lot = lot) } catch (_: Throwable) {}
        return result
    }
}
