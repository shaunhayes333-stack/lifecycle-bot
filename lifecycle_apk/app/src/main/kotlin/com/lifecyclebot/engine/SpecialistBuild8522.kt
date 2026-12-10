package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/** Serializes one mint's local native/sheet publication, including its resident READY/LOST writes.
 *
 * The map holds only active or waiting callers, not every mint ever observed. Registry updates
 * finish before the mint monitor is acquired; the monitor is released before the registry is
 * updated again. Nested Toolkit -> native reads use the same reentrant monitor. Cached readers
 * do not acquire it, and provider requests retain their existing asynchronous queues.
 */
internal object SpecialistBuild8522 {
    private class Gate(var users: Int = 0)
    private val active = ConcurrentHashMap<String, Gate>()

    fun <T> local8522(mint: String, build: () -> T): T {
        val gate = active.compute(mint) { _, prior ->
            (prior ?: Gate()).also { it.users++ }
        }!!
        val asked9366 = System.nanoTime()
        try {
            return synchronized(gate) { noteWait9366((System.nanoTime() - asked9366) / 1_000_000L); build() }
        } finally {
            active.compute(mint) { _, current ->
                check(current === gate) { "Specialist build guard changed while in use" }
                gate.users--
                if (gate.users == 0) null else gate
            }
        }
    }

    internal fun activeMints8522(): Int = active.size

    // ── V5.0.9366 §HOW_LONG_A_PASS_WAITS_FOR_ITS_MINT — the 16:15 report (5.0.9364): cycleClock9238 ELECTION_SHEET_9361 n3399
    //    p50 215 ms, p90 23,719 ms, max 162,020 ms; PAIR_TO_V3 p50 44 ms, p90 17,740 ms; the whole pass p50 228 ms, p90 18,135 ms.
    //    The sheet build, the advisory refresh (AppDispatchers.sideEffect) and the specialist evaluation take this one monitor
    //    per mint, so a pass can stand behind another thread's build of the same coin. Nothing said how long. Each entry's
    //    wait for the monitor is now counted by band. Measurement only. ──
    private val WAIT_BANDS_MS_9366 = longArrayOf(10L, 100L, 1_000L, 5_000L, 30_000L)
    private val waitBand9366 = Array(WAIT_BANDS_MS_9366.size + 1) { java.util.concurrent.atomic.AtomicLong(0L) }
    private val waitMsSum9366 = java.util.concurrent.atomic.AtomicLong(0L)
    private val waitMsMax9366 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: the band index of a [ms] wait (0 = under 10 ms ... last = 30 s or more). */
    internal fun band9366(ms: Long): Int = WAIT_BANDS_MS_9366.indexOfFirst { ms < it }.let { if (it < 0) WAIT_BANDS_MS_9366.size else it }

    private fun noteWait9366(ms: Long) {
        val w = ms.coerceAtLeast(0L)
        waitBand9366[band9366(w)].incrementAndGet(); waitMsSum9366.addAndGet(w); waitMsMax9366.accumulateAndGet(w) { a, b -> maxOf(a, b) }
    }

    fun statusLine9366(): String {
        val names = listOf("<10ms", "<100ms", "<1s", "<5s", "<30s", ">=30s")
        return "mintMonitorWait9366{" + names.indices.joinToString(" ") { "${names[it]}=${waitBand9366[it].get()}" } +
            " waitedS=${waitMsSum9366.get() / 1000} maxMs=${waitMsMax9366.get()} active=${active.size} rule=each sheet build, advisory refresh and " +
            "specialist evaluation's wait for its mint's build monitor; a sheet cache hit takes no monitor (9366); measurement only}"
    }
}
