package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLongArray

/**
 * V5.0.9209 §WHICH_STEP_OF_A_PRINT_TAKES_THE_TIME — owner, 3 Dec: "the bot sees the tokens sees the buys ... but isnt
 * capitalising"; "we have to do a deep repair".
 *
 * The print lag, session by session, from the bot's own `sniper8748 tapeLag{p50 p75 p90}` (docs/DATA_MAP.md section 315):
 * 27 Nov 02:51 2 / 2 / 5 s (5.0.9039) and 29 Nov 12:18 2 / 2 / 12 s (5.0.9068), then 29 Nov 15:03 8 / 15 / 30 s (5.0.9073),
 * 30 Nov 12:52 12 / 20 / 60 s (5.0.9110), 1 Dec 00:51 20 / 240 / 240 s, 2 Dec 12:06 12 / 20 / 60 s (5.0.9181). Of 15 sessions
 * on 5.0.9073 and later, 1 had its median in the 1-2 s bucket; of 7 on 5.0.9068 and earlier, 5 had. The stored runner-cross rows
 * (28 Nov - 2 Dec, 5,132 of them) put the smallest lag of each day at 0.0 - 0.5 s: the phone's clock and the chain's agree,
 * and a print can arrive inside a second. So the lag is a queue. Where the queue forms is not known: a CPU sample taken
 * in a session with an 8 s median (26 Nov 23:39, 5.0.9031) has the reader thread waiting on its socket for 25.7 of 30.0 s.
 *
 * Every decoded print is handled on the websocket's reader thread, one step after another (HeliusEnhancedWS.onMessage ->
 * HeliusCurveTape8354.onTradeEvent8354 -> TradeTape8100.launchEvidence8750 -> the tape -> the marks). 5.0.9208 times a
 * whole frame. This times each step, so one report names the step that holds the reader, or shows that none does.
 *
 * MEASURED ONLY: two System.nanoTime() reads a step; nothing here decides, orders or drops a print.
 */
object FanoutClock9209 {
    const val PARSE = 0; const val PRE = 1; const val WITNESS = 2; const val LAUNCH_HOUR = 3; const val RUNNER_MODEL = 4
    const val LAUNCH_AGE = 5; const val MANUAL_READ = 6; const val OWN_BARS = 7; const val LAUNCH_FACTS = 8; const val SNIPER = 9
    const val BASE_BREAKOUT = 10; const val PAPER_AND_SMART = 11; const val CARE = 12; const val TAPE = 13; const val MARKS = 14
    internal val NAMES_9209 = arrayOf("parse", "beforeWitness", "witness", "launchHour", "runnerModel", "launchAge", "manualRead",
        "ownBars", "launchFacts", "sniper", "baseBreakout", "paperAndSmartMoney", "careFilter", "tape", "marks")
    internal const val SLOW_NS_9209 = 100_000_000L

    private val calls = AtomicLongArray(NAMES_9209.size)
    private val totalNs = AtomicLongArray(NAMES_9209.size)
    private val maxNs = AtomicLongArray(NAMES_9209.size)
    private val slow = AtomicLongArray(NAMES_9209.size)

    /** One step took [ns]. */
    fun add(step: Int, ns: Long) {
        if (step < 0 || step >= NAMES_9209.size || ns < 0L) return
        calls.incrementAndGet(step)
        totalNs.addAndGet(step, ns)
        if (ns >= SLOW_NS_9209) slow.incrementAndGet(step)
        while (true) {
            val m = maxNs.get(step)
            if (ns <= m || maxNs.compareAndSet(step, m, ns)) break
        }
    }

    /** The step that began at [sinceNs] ends now; returns now, the next step's start. */
    fun lap(step: Int, sinceNs: Long): Long {
        val now = System.nanoTime()
        add(step, now - sinceNs)
        return now
    }

    fun line(): String {
        val order = NAMES_9209.indices.sortedByDescending { totalNs.get(it) }
        val all = NAMES_9209.indices.sumOf { totalNs.get(it) }
        return "tapeFanout9209{totalMs=${all / 1_000_000L} " + order.joinToString(" ") { i ->
            "${NAMES_9209[i]}=${totalNs.get(i) / 1_000_000L}ms/n${calls.get(i)}/max${maxNs.get(i) / 1_000_000L}ms/slow${slow.get(i)}"
        } + " rule=time in each step of a print's path, largest first: total / calls / longest / calls of 100 ms or more; " +
            "launchEvidence8750 is timed for every caller, the rest on the program tape; measured only}"
    }

    internal fun resetForTest9209() {
        for (i in NAMES_9209.indices) { calls.set(i, 0L); totalNs.set(i, 0L); maxNs.set(i, 0L); slow.set(i, 0L) }
    }
}
