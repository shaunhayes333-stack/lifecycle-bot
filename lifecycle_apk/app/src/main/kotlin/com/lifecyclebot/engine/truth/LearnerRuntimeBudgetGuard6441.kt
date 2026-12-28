package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6441 §7 — LEARNER / MAINTENANCE RUNTIME BUDGET GUARD.
 *
 * OPERATOR MANDATE §7:
 *   "POST_LEARNING_MAINTENANCE and LabUniverseTick must operate under
 *    strict bounded work budgets. They may checkpoint/defer work but
 *    may NEVER extend a trading cycle indefinitely. No learner/
 *    maintenance work may own scanner, entry, exit or state locks
 *    while performing heavy computation. Expensive scans become
 *    resumable bounded slices."
 *
 * V5.0.9850 — the guard runs. Until now nothing called it (the report printed slices=0 every run, flagged as having no callers):
 * one global slice for the whole app, so two learners on two threads could not both use it. Each learning job now runs
 * inside [slice] under its own name on the learning threads (BotService's learning tick, the label clock), never on the
 * bot loop: the slice is timed against its budget, a job may ask [shouldStop] for its own slice and leave the rest of its
 * due work to its next tick (ExitRegret7752 does), and the report gives each job's runs, budget hits, worst and last time
 * and deferred items. One slice per name at a time: a second start of a running name is refused and counted.
 */
object LearnerRuntimeBudgetGuard6441 {

    data class Slice(
        val name: String,
        val budgetMs: Long,
        val startMs: Long,
        val completedItems: Long,
        val remainingItems: Long,
        val elapsedMs: Long,
        val budgetHit: Boolean,
    )

    const val DEFAULT_BUDGET_MS = 5_000L

    private class Open(val name: String, val budgetMs: Long, val startMs: Long) {
        @Volatile var completed = 0L
        @Volatile var remaining = 0L
    }
    private class Book {
        val runs = AtomicLong(); val hits = AtomicLong(); val completed = AtomicLong(); val deferred = AtomicLong()
        @Volatile var worstMs = 0L; @Volatile var lastMs = 0L
    }

    private val current = ThreadLocal<Open?>()
    private val running = ConcurrentHashMap.newKeySet<String>()
    private val books = ConcurrentHashMap<String, Book>()

    private val totalSlices = AtomicLong(0L)
    private val budgetHitCount = AtomicLong(0L)
    private val totalDeferred = AtomicLong(0L)
    private val totalCompleted = AtomicLong(0L)
    private val invariantViolations = AtomicLong(0L)

    /** Opens [name]'s slice on this thread; false (nothing opened) if [name] is already running or this thread holds a slice. */
    fun beginSlice(name: String, budgetMs: Long = DEFAULT_BUDGET_MS, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (current.get() != null || !running.add(name)) {
            invariantViolations.incrementAndGet()
            try {
                ForensicLogger.lifecycle("LEARNER_BUDGET_CONCURRENT_SLICE_6441", "existing=${current.get()?.name ?: name} requested=$name — REJECTED")
            } catch (_: Throwable) {}
            return false
        }
        current.set(Open(name, budgetMs, nowMs))
        return true
    }

    /** This thread's slice: [itemsCompleted] done so far, [itemsRemaining] left for the next tick. */
    fun noteProgress(itemsCompleted: Long, itemsRemaining: Long) {
        val o = current.get() ?: return
        o.completed = itemsCompleted; o.remaining = itemsRemaining
    }

    /** True if this thread's slice has used its budget: the job should keep the rest of its due work for its next tick. */
    fun shouldStop(nowMs: Long = System.currentTimeMillis()): Boolean {
        val o = current.get() ?: return false
        return nowMs - o.startMs >= o.budgetMs
    }

    fun endSlice(nowMs: Long = System.currentTimeMillis()): Slice {
        val o = current.get() ?: return Slice("", 0L, 0L, 0L, 0L, 0L, false)
        current.set(null)
        running.remove(o.name)
        val elapsed = (nowMs - o.startMs).coerceAtLeast(0L)
        val hit = elapsed >= o.budgetMs
        totalSlices.incrementAndGet(); totalCompleted.addAndGet(o.completed); totalDeferred.addAndGet(o.remaining)
        if (hit) budgetHitCount.incrementAndGet()
        val b = books.getOrPut(o.name) { Book() }
        b.runs.incrementAndGet(); b.completed.addAndGet(o.completed); b.deferred.addAndGet(o.remaining)
        if (hit) b.hits.incrementAndGet()
        b.lastMs = elapsed; if (elapsed > b.worstMs) b.worstMs = elapsed
        if (hit) try {
            ForensicLogger.lifecycle("LEARNER_BUDGET_SLICE_6441",
                "name=${o.name} budgetMs=${o.budgetMs} elapsedMs=$elapsed completed=${o.completed} remaining=${o.remaining} budgetHit=true")
            PipelineHealthCollector.labelInc("LEARNER_BUDGET_HIT_6441")
        } catch (_: Throwable) {}
        return Slice(o.name, o.budgetMs, o.startMs, o.completed, o.remaining, elapsed, hit)
    }

    /** Runs [block] as [name]'s slice. If [name] is already running, the block is skipped (it would only repeat that run). */
    inline fun slice(name: String, budgetMs: Long = DEFAULT_BUDGET_MS, block: () -> Unit) {
        if (!beginSlice(name, budgetMs)) return
        try { block() } finally { endSlice() }
    }

    fun statusLine(): String =
        "slices=${totalSlices.get()} budgetHits=${budgetHitCount.get()} " +
            "completed=${totalCompleted.get()} deferred=${totalDeferred.get()} " +
            "invViolations=${invariantViolations.get()}" +
            books.entries.sortedByDescending { it.value.worstMs }.joinToString(" ", prefix = " jobs{", postfix = "}") { (k, b) ->
                "$k[runs=${b.runs.get()} hits=${b.hits.get()} worstMs=${b.worstMs} lastMs=${b.lastMs}" +
                    (if (b.deferred.get() > 0L) " deferred=${b.deferred.get()}" else "") + "]"
            }

    /** Test seam: forget every slice and book. */
    internal fun reset9850() {
        current.set(null); running.clear(); books.clear()
        totalSlices.set(0); budgetHitCount.set(0); totalDeferred.set(0); totalCompleted.set(0); invariantViolations.set(0)
    }
}
