package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8942 §THE_LAUNCH_IS_READ_AT_ITS_TWENTIETH_PRINT — owner, 22 Nov 15:07 / 15:28: "capturing these big winners as early
 * as possible", then "keep going". The launch-hour paths (9,688 pump.fun launches, 14-20 Nov): the moment a launch shows its
 * 20th print (20-40 s after birth for most) is where an entry pays best; each 10 s later costs 2-4 points (stop -30 %, held:
 * +15.7 % filled at the next bar, +12.6 % at 20 s, +8.8 % at 30 s). The lanes' admitted launches entered at a median 46-78 s,
 * 17-23 % into the run, and 29-32 % of the eventual 4x coins after half the run.
 *
 * Why so late: a PumpPortal create runs the full pipeline at once (BotService.fastLaneEvaluate7277, twice 1.5 s apart) —
 * when the coin has a print or two and the lanes can only defer — and that fast lane is then closed to the mint for 60 s, so
 * nothing re-reads the coin at its 20th print; it waits for the main loop (a 5.8 s cycle on the 13:59 capture) and its turn
 * in it (decisionLatency8882 PUMP_PORTAL_WS decide50/90 = 14/46 s).
 *
 * Now each witnessed, live-timed print of a pump.fun launch (TradeTape8100.launchEvidence8750, the same prints the launch-hour
 * export counts) is counted from the launch's first print; at its 20th, 40th and 80th within 15 minutes of that first print
 * the listener runs the same full pipeline on it (no gate bypassed, its own fast-lane key per milestone). Nothing here admits,
 * sizes or trades.
 */
object LaunchPrints8942 {
    private val MILESTONES_8942 = intArrayOf(20, 40, 80)
    private const val WINDOW_MS_8942 = 15L * 60_000L
    private const val MAX_TRACKED_8942 = 4_000

    private class Count8942(val firstMs: Long) {
        var n = 0
        @Volatile var latest = firstMs
        var wave: Rolling9649? = null
    }

    // Last 20 witnessed times, sorted descending. Bounded even under bursts; a delayed
    // print is inserted at its event time, never stamped as new demand at receipt.
    internal class Rolling9649 {
        private val times = LongArray(WAVE_N_9649)
        private var last = 0L
        private var sequence = 0
        fun add(at: Long): Long {
            if (at <= 0L || at < times.last()) return 0L
            var i = times.lastIndex
            while (i > 0 && times[i - 1] < at) { times[i] = times[i - 1]; i-- }
            times[i] = at
            val newest = times[0]
            if (times.last() == 0L || newest - times.last() > WAVE_WINDOW_MS_9649) return 0L
            return if (last == 0L || wave9649(times.size, newest - last)) newest else 0L
        }
        fun accepted(at: Long): Int { last = at; return ++sequence }
    }
    private val nextSweep = AtomicLong(0L)
    private val counts = ConcurrentHashMap<String, Count8942>()
    private val fired = ConcurrentHashMap<Int, AtomicLong>()
    private val late = AtomicLong(0L)
    private val notWatched = AtomicLong(0L)

    /** BotService.wireExternalStreams: run the full pipeline on (mint, milestone). */
    @Volatile var listener8942: ((String, Int) -> Unit)? = null

    /** Pure: is [n] a print count the pipeline re-reads a launch at? */
    internal fun milestone8942(n: Int): Boolean = MILESTONES_8942.contains(n)

    /** Pure: is a milestone at [eventMs] for a launch first printed at [firstMs] inside the window? */
    internal fun inWindow8942(firstMs: Long, eventMs: Long): Boolean = eventMs - firstMs in 0L..WINDOW_MS_8942

    // ── V5.0.9079 §A_LAUNCH_IS_HEARD_AT_ITS_THIRD_PRINT — owner, 29 Nov 17:44: "trade timing to decision has to come down
    //    inside 5 seconds. that is the only acceptance." The 12:18 launch-hour export: of 2,471 launches that went 2x, 942
    //    were never decided, and 284 of those printed under 25 SOL at their first print with a median 15 prints in their
    //    first 60 s — the tape saw them, discovery did not (PumpPortal creates only, and its cap throttle). A launch whose
    //    3rd live print lands within [EARLY_WINDOW_MS_9079] of its first is run through the pipeline then (an unwatched one
    //    through the protected intake, every gate standing): activity, not the create's cap, brings it in. At most
    //    [EARLY_PER_MIN_9079] a minute (the fast lane's own semaphore still bounds the work); over budget it waits for its
    //    20th print as before. ──
    const val EARLY_N_9079 = 3
    internal const val EARLY_WINDOW_MS_9079 = 30_000L
    internal const val EARLY_PER_MIN_9079 = 40
    private val earlyAt9079 = java.util.concurrent.ConcurrentLinkedDeque<Long>()
    private val early9079 = AtomicLong(0L)
    private val earlyOverBudget9079 = AtomicLong(0L)

    /** Pure: is the [n]th print at [eventMs] of a launch first printed at [firstMs] its early read? */
    internal fun early9079(n: Int, firstMs: Long, eventMs: Long): Boolean = n == EARLY_N_9079 && eventMs - firstMs in 0L..EARLY_WINDOW_MS_9079

    private fun earlyBudget9079(nowMs: Long): Boolean {
        while (true) { val h = earlyAt9079.peekFirst() ?: break; if (nowMs - h > 60_000L) earlyAt9079.pollFirst() else break }
        if (earlyAt9079.size >= EARLY_PER_MIN_9079) return false
        earlyAt9079.addLast(nowMs); return true
    }

    /** TradeTape8100.launchEvidence8750: one witnessed, live-timed print of [mint] at [eventMs]. */
    // ── V5.0.9649 §A_COIN_IS_LOOKED_AT_AGAIN_WHEN_IT_STARTS_TRADING_AGAIN — owner, 21 Dec: "it needs to reassess how its
    //    look at and reading those trading opportunities"; standing: identify a move as it happens, do not fire late.
    //    5.0.9645 report, the runners coin by coin: a coin is decided in its first seconds, its prints are then dropped
    //    (HeliusCurveTape8354 keeps prints only for coins the bot cares about), and the print milestones above stop 15
    //    minutes after its first print. 51 of the 161 charted runners had 20+ prints in a later bucket; on 40 of them the
    //    peak was 2x or more above the price before that wave (3qQ6vd x84, BAWK x40, Santa x25, INSTAR x22, SI: x1.00 for
    //    ten minutes, x4.81 at twenty, flagged at 754 s), and the bot flagged them a median of minutes to hours later, off
    //    a scanner. Every pump.fun print still passes through here, kept or dropped. Past the launch window, [WAVE_N_9649]
    //    prints of one coin inside [WAVE_WINDOW_MS_9649] run it through the same listener the milestones use (the fast lane
    //    for a watched coin, the protected intake for an unwatched one: every gate standing), at most once per coin per
    //    [WAVE_GAP_MS_9649] and [WAVE_PER_MIN_9649] a minute. It is a second look, not a buy rule: no gate, size, floor or
    //    stop changes. No allocation per print. ──
    internal const val WAVE_N_9649 = 20
    internal const val WAVE_WINDOW_MS_9649 = 60_000L
    internal const val WAVE_GAP_MS_9649 = 10L * 60_000L
    internal const val WAVE_PER_MIN_9649 = 20
    internal const val WAVE_CODE_9649 = 1000
    private val waveAt9649 = java.util.concurrent.ConcurrentLinkedDeque<Long>()
    private val waves9649 = AtomicLong(0L)
    private val wavesOverBudget9649 = AtomicLong(0L)

    /** Pure: the print that completes a wave ([windowN] in the window) fires when the coin's last wave is old enough. */
    internal fun wave9649(windowN: Int, sinceLastWaveMs: Long): Boolean = windowN == WAVE_N_9649 && sinceLastWaveMs >= WAVE_GAP_MS_9649

    @Synchronized private fun waveBudget9649(nowMs: Long): Boolean {
        while (true) { val h = waveAt9649.peekFirst() ?: break; if (nowMs - h > 60_000L) waveAt9649.pollFirst() else break }
        if (waveAt9649.size >= WAVE_PER_MIN_9649) return false
        waveAt9649.addLast(nowMs); return true
    }

    fun onPrint8942(mint: String, eventMs: Long) {
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim()) || eventMs <= 0L) return
        // Never scan every coin on every print at capacity. Only sweep on a new mint.
        if (counts.size >= MAX_TRACKED_8942 && !counts.containsKey(mint)) {
            val next = nextSweep.get()
            if (eventMs >= next && nextSweep.compareAndSet(next, eventMs + WAVE_WINDOW_MS_9649)) {
                counts.entries.removeIf { eventMs - it.value.latest > WINDOW_MS_8942 }
            }
        }
        val c = counts.computeIfAbsent(mint) { Count8942(eventMs) }
        val n = synchronized(c) { c.latest = maxOf(c.latest, eventMs); c.n += 1; c.n }
        if (early9079(n, c.firstMs, eventMs)) {
            if (earlyBudget9079(System.currentTimeMillis())) {
                early9079.incrementAndGet()
                try { PipelineHealthCollector.labelInc("LAUNCH_PRINTS_9079_EARLY") } catch (_: Throwable) {}
                try { listener8942?.invoke(mint, n) } catch (_: Throwable) {}
            } else earlyOverBudget9079.incrementAndGet()
            return
        }
        if (eventMs - c.firstMs > WINDOW_MS_8942) {
            val listener = listener8942
            val wave = synchronized(c) {
                val window = c.wave ?: Rolling9649().also { c.wave = it }
                val ready = window.add(eventMs)
                when {
                    ready == 0L || listener == null -> 0
                    !waveBudget9649(System.currentTimeMillis()) -> { wavesOverBudget9649.incrementAndGet(); 0 }
                    else -> window.accepted(ready)
                }
            }
            if (wave > 0 && listener != null) {
                waves9649.incrementAndGet()
                try { PipelineHealthCollector.labelInc("LAUNCH_PRINTS_9649_WAVE") } catch (_: Throwable) {}
                try { listener.invoke(mint, WAVE_CODE_9649 + wave) } catch (_: Throwable) {}
                return
            }
        }
        if (!milestone8942(n)) return
        if (!inWindow8942(c.firstMs, eventMs)) { late.incrementAndGet(); return }
        fired.computeIfAbsent(n) { AtomicLong(0L) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LAUNCH_PRINTS_8942_AT_$n") } catch (_: Throwable) {}
        try { listener8942?.invoke(mint, n) } catch (_: Throwable) {}
    }

    /** BotService: the milestone's coin was not on the watchlist; from 8945 it goes through the protected intake. */
    fun noteNotWatched8942() { notWatched.incrementAndGet() }

    private val admitted8945 = AtomicLong(0L)
    /** V5.0.8945 — BotService: an unwatched milestone launch the protected intake admitted. */
    fun noteAdmitted8945() { admitted8945.incrementAndGet() }

    fun statusLine8942(): String =
        "launchPrints8942[tracked=${counts.size} early9079{read=${early9079.get()} overBudget=${earlyOverBudget9079.get()} at=$EARLY_N_9079 prints in ${EARLY_WINDOW_MS_9079 / 1000}s} fired{${MILESTONES_8942.joinToString(",") { "$it=${fired[it]?.get() ?: 0}" }}} " +
            "late=${late.get()} waves9649{read=${waves9649.get()} overBudget=${wavesOverBudget9649.get()} at=$WAVE_N_9649 prints in ${WAVE_WINDOW_MS_9649 / 1000}s past the launch window} notWatched=${notWatched.get()} intakeAdmitted8945=${admitted8945.get()} rule=a pump.fun launch is run through the full pipeline at its 20th, 40th " +
            "and 80th witnessed print within 15 min of its first (the 20th-print entry paid best on the launch paths); no gate bypassed]"

    internal fun resetForTest8942() { nextSweep.set(0L); waveAt9649.clear(); waves9649.set(0L); wavesOverBudget9649.set(0L); earlyAt9079.clear(); early9079.set(0L); earlyOverBudget9079.set(0L); counts.clear(); fired.clear(); late.set(0L); notWatched.set(0L); admitted8945.set(0L); listener8942 = null }
}
