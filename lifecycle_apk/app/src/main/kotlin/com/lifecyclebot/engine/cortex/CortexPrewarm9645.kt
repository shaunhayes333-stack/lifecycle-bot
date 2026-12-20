package com.lifecyclebot.engine.cortex

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** One owner per outstanding key. A queued task may be dropped but never run
 * after its ownership has been returned. Actual reads spend both budgets. */
internal class CortexPrewarm9645(
    private val prewarm: CortexSampleBudget8871,
    private val graph: CortexSampleBudget8871,
    private val bounded: Boolean,
    private val clock: () -> Long = System::nanoTime,
) {
    private val pending = ConcurrentHashMap<String, Attempt>()
    fun begin(key: String): Attempt? {
        val attempt = Attempt(key, clock())
        val previous = pending.putIfAbsent(key, attempt) ?: return attempt
        if (attempt.atNanos - previous.atNanos <= 30_000_000_000L) return null
        return attempt.takeIf { pending.replace(key, previous, attempt) }
    }

    inner class Attempt(private val key: String, val atNanos: Long) {
        private var undoPrewarm: (() -> Unit)? = null
        private var undoGraph: (() -> Unit)? = null
        private val claimed = AtomicBoolean()
        fun reservePrewarm8649() = if (bounded) prewarm.claim { undoPrewarm = it } else CortexSampleBudget8871.Claim.GRANTED
        fun reserveSample8644() = if (bounded) graph.claim { undoGraph = it } else CortexSampleBudget8871.Claim.GRANTED

        private fun refund() {
            undoGraph?.invoke()
            undoPrewarm?.invoke()
            pending.remove(key, this)
        }

        fun cancel() {
            if (claimed.compareAndSet(false, true)) refund()
        }

        fun task(read: () -> Unit) = Task(::cancel) {
            if (claimed.compareAndSet(false, true)) {
                if (pending[key] !== this) refund()
                else try { read() } finally { pending.remove(key, this) }
            }
        }
    }

    class Task(val cancel: () -> Unit, private val read: () -> Unit) : Runnable {
        override fun run() = read()
    }
}
