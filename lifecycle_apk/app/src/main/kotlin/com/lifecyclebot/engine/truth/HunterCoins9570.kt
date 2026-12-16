package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9570 §EVERY_HUNTED_COIN_ON_ITS_OWN_ROW — owner, 14 Dec: "build exactly what the bot needs to successfully turn a $25
 * balance into $1,000,000"; "because you keep working on aggregate data which ive banned you from"; his standard (12 Dec):
 * start from the coins that ran, coin by coin — when each was buyable, what it showed then, what stopped the bot, what exit
 * banks the move — then test those signals on the coins that did not run, trade by trade.
 *
 * The hunter (RunnerHunter9230) builds every witnessed pump.fun launch's first hour in 10 s bars and holds the chain facts
 * at fixed cuts, then drops it all when the hour is graded: only averages were left (forward picks n22 -36.6 %, every first
 * cross n675 -12.3 %, shadow W+1/R10 n5,798 +3.1 % on the 22:01 report), and the report's runner rows (§9395) carry no
 * chain facts and no path. So the five candidate entry signals could not be read on a single runner.
 *
 * Now each graded coin leaves one row: when it was first seen, its cap at the first bar, the chain facts at its 15 s cut
 * (bundled buyers, sniper share, unique buyers, top holder), the creator's prior launches, whether its ticker was new, when
 * it first closed over 35 SOL, the hunter's best score and whether it picked or fired, and two trades on its own bars —
 * bought at its second closed bar (the shadow's W+1) and bought at the first bar starting 20 s or later (after the 15 s
 * facts) — each sold by the hunter's own exit at the live trader's costs. A trade whose coin went quiet is ended at its last
 * print only when CurveContinuity8859 proves the curve stood there; otherwise it is printed as unproven or broken, never
 * averaged in. The candidate signals (sources in docs/DATA_MAP.md §9570):
 *  - CLEAN: no bundled buyer and snipers under 10 % at the 15 s cut (bundle / sniper share; LaunchEdge9275's own limit);
 *  - NEWDEV: the creator has no earlier launch the phone saw (LaunchEdge9275 refuses repeat creators);
 *  - CLEAN+NEWDEV: both;
 *  - ORIG: the ticker was not used by an earlier launch the phone saw (copycat tickers graduate far less often);
 *  - FAST35: the coin closed a 10 s bar at or over 35 SOL of cap within its first 30 s.
 * MEASURED ONLY: the rows are printed in the report beside every runner (§9395) and in their own section. Nothing buys,
 * refuses, sizes or exits on them. Which signal (if any) is wired live is the owner's call from the rows.
 */
object HunterCoins9570 {
    private const val BAR_S = 10.0
    private const val HOUR_MS = 3_600_000L
    private const val SUPPLY = 1.0e9
    internal const val RUNNER_X_9570 = 4.0
    internal const val BAR_PCT_9570 = 25.0
    internal const val SNIPER_MAX_PCT_9570 = 10.0
    internal const val FAST35_SOL_9570 = 35.0
    internal const val FAST35_BY_S_9570 = 30.0
    internal const val LATE_ENTRY_START_S_9570 = 20.0
    /** A proven stretch must stand at the bar's own close (within half a percent) or the bar missed a print. */
    internal const val PRICE_MATCH_9570 = 0.005
    internal const val KEEP_MS_9570 = 24L * 3_600_000L
    private const val MAX_ROWS = 8_000
    internal const val MAX_PRINT_9570 = 300
    internal val SIGNALS_9570 = arrayOf("CLEAN", "NEWDEV", "CLEAN+NEWDEV", "ORIG", "FAST35")

    internal enum class How9570 { TRIGGER, HOUR, QUIET_PROVEN, QUIET_PENDING, QUIET_BROKEN, UNIDENTIFIED, NO_ENTRY }

    /** One trade on a coin's own bars. [quietFromSec] / [quietUntilSec] (from birth) are the stretch a quiet end needs proven. */
    internal data class Leg9570(val entryIdx: Int, val entrySec: Double, val entryPx: Double, val how: How9570, val salePx: Double,
                                val quietFromSec: Double = Double.NaN, val quietUntilSec: Double = Double.NaN) {
        val net: Double get() = if (entryPx > 0.0 && salePx > 0.0) HunterShadow9375.net9375(entryPx, salePx) else Double.NaN
        /** Booked: the sale is on a bar the tape delivered, the hour mark, or a chain-proven quiet stretch. */
        val booked: Boolean get() = how == How9570.TRIGGER || how == How9570.HOUR || how == How9570.QUIET_PROVEN
    }

    private val NO_LEG = Leg9570(-1, Double.NaN, Double.NaN, How9570.NO_ENTRY, Double.NaN)

    /**
     * Pure: the hunter's exit (RunnerHunter9230.exit9470: stop 15 % under the entry, from a +25 % peak a 15 % fall, sold at the
     * next bar's close, or marked at the hour) on [bars] bought at bar [i0]'s close — with the two ends exit9470 cannot book
     * spelled out: a trigger with no next bar, and a coin quiet before the hour, both QUIET_PENDING at the last close.
     */
    internal fun leg9570(bars: List<DoubleArray>, i0: Int): Leg9570 {
        if (i0 < 0 || i0 >= bars.size) return NO_LEG
        val entry = bars[i0][4]
        if (!entry.isFinite() || entry <= 0.0 || bars[i0][0] * 1000.0 + BAR_S * 1000.0 > HOUR_MS) return NO_LEG
        val eSec = bars[i0][0] + BAR_S
        fun floorAt(high: Double) = if (high >= entry * (1.0 + RunnerHunter9230.TRAIL_ARM_PCT_9230 / 100.0))
            high * (1.0 - RunnerHunter9230.TRAIL_GIVE_9230) else entry * (1.0 - RunnerHunter9230.STOP_FRAC_9230)
        var peak = entry
        var lastIdx = i0
        for (j in i0 + 1 until bars.size) {
            val bar = bars[j]
            if (bar.size < 5 || bar[0] * 1000.0 + BAR_S * 1000.0 > HOUR_MS) break
            if (bar[1] !in bar[3]..bar[2]) return Leg9570(i0, eSec, entry, How9570.UNIDENTIFIED, Double.NaN)
            lastIdx = j
            val openingPeak = maxOf(peak, bar[1])
            val oldLine = floorAt(openingPeak)
            val high = maxOf(peak, bar[2])
            val line = floorAt(high)
            if (bar[3] <= line) {
                val identified = bar[1] <= oldLine || oldLine == line || (bar[3] > oldLine && bar[4] <= line)
                if (!identified) return Leg9570(i0, eSec, entry, How9570.UNIDENTIFIED, Double.NaN)
                val next = bars.getOrNull(j + 1)
                return if (next != null && next.size >= 5 && next[0] == bar[0] + BAR_S && next[0] * 1000.0 + BAR_S * 1000.0 <= HOUR_MS)
                    Leg9570(i0, eSec, entry, How9570.TRIGGER, next[4])
                else Leg9570(i0, eSec, entry, How9570.QUIET_PENDING, bar[4], bar[0], bar[0] + 2.0 * BAR_S)
            }
            peak = high
        }
        val last = bars[lastIdx]
        return if ((last[0] + BAR_S) * 1000.0 == HOUR_MS.toDouble()) Leg9570(i0, eSec, entry, How9570.HOUR, last[4])
        else Leg9570(i0, eSec, entry, How9570.QUIET_PENDING, last[4], last[0], HOUR_MS / 1000.0)
    }

    /** Pure: a pending quiet end settled by the curve's verdict ([CurveContinuity8859.quietThrough9570]); null keeps it pending. */
    internal fun settle9570(leg: Leg9570, verdict: Pair<Boolean, Double>?): Leg9570 {
        if (leg.how != How9570.QUIET_PENDING || verdict == null) return leg
        val (stood, px) = verdict
        return if (stood && px.isFinite() && px > 0.0 && kotlin.math.abs(px / leg.salePx - 1.0) <= PRICE_MATCH_9570)
            leg.copy(how = How9570.QUIET_PROVEN) else leg.copy(how = How9570.QUIET_BROKEN)
    }

    /** Pure: the signal bits ([SIGNALS_9570] order) of a coin's 15 s facts row [cut15] (RunnerHunter9230.factRow9230), its creator's prior launches, ticker verdict and 35 SOL time. */
    internal fun signals9570(cut15: DoubleArray?, devLaunches: Int, ticker: String, fast35Sec: Double): Int {
        val clean = cut15 != null && cut15.size >= 5 && cut15[3] == 0.0 && cut15[1].isFinite() && cut15[1] < SNIPER_MAX_PCT_9570
        val newDev = devLaunches == 0
        var bits = 0
        if (clean) bits = bits or 1
        if (newDev) bits = bits or 2
        if (clean && newDev) bits = bits or 4
        if (ticker == TickerOrigin9570.ORIG) bits = bits or 8
        if (fast35Sec.isFinite() && fast35Sec <= FAST35_BY_S_9570) bits = bits or 16
        return bits
    }

    /** Pure: the close time (s from birth) of the first bar closing at or over [FAST35_SOL_9570] SOL of cap, or NaN. */
    internal fun fast35Sec9570(bars: List<DoubleArray>): Double =
        bars.firstOrNull { it.size >= 5 && it[4] * SUPPLY >= FAST35_SOL_9570 }?.let { it[0] + BAR_S } ?: Double.NaN

    /** Pure: the index of the first bar starting at or after [LATE_ENTRY_START_S_9570] s (bought at its close), or -1. */
    internal fun lateEntry9570(bars: List<DoubleArray>): Int = bars.indexOfFirst { it.isNotEmpty() && it[0] >= LATE_ENTRY_START_S_9570 }

    /** Pure: the highest high after bar [i0] over its close, and that bar's close time (s), on the hour's bars. */
    internal fun peak9570(bars: List<DoubleArray>, i0: Int): Pair<Double, Double> {
        if (i0 !in bars.indices || !(bars[i0][4] > 0.0)) return Double.NaN to Double.NaN
        var best = bars[i0][4]; var at = bars[i0][0] + BAR_S
        for (j in i0 + 1 until bars.size) if (bars[j][2] > best) { best = bars[j][2]; at = bars[j][0] + BAR_S }
        return best / bars[i0][4] to at
    }

    internal class Row9570(val mint: String, val bornMs: Long, val symbol: String, val firstSec: Double, val cap1Sol: Double,
                           val cut15: DoubleArray?, val cut15AgeMs: Long, val devLaunches: Int, val ticker: String, val fast35Sec: Double, val signals: Int,
                           val maxScore: Double, val maxScoreCapSol: Double, val picked: Boolean, val fire: String,
                           @Volatile var w1: Leg9570, @Volatile var late: Leg9570, val holdNet: Double,
                           val peakX: Double, val peakSec: Double, val gradedMs: Long) {
        val runner: Boolean get() = peakX >= RUNNER_X_9570
    }

    private val rows = ConcurrentHashMap<String, Row9570>()
    private val graded = AtomicLong(); private val paired = AtomicLong(); private val outOfOrder = AtomicLong()
    private val restored = AtomicLong()

    /** RunnerHunter9230.onPrint9230: a print older than the coin's open bar was dropped. */
    fun noteOutOfOrder9570() { outOfOrder.incrementAndGet() }

    /**
     * RunnerHunter9230.grade9230, for a SOL-quoted coin at its hour: its bars, 15 s facts row, creator's prior launches, best
     * score (and the cap it was scored at), whether it was picked and which shadow cell fired it.
     */
    fun onGraded9570(mint: String, bornMs: Long, bars: List<DoubleArray>, cut15: DoubleArray?, devLaunches: Int,
                     maxScore: Double, maxScoreCapSol: Double, picked: Boolean, fire: String, nowMs: Long = System.currentTimeMillis(),
                     cut15AgeMs: Long = -1L) {
        try {
            graded.incrementAndGet()
            if (bars.isEmpty() || mint.isBlank()) return
            val fast35 = fast35Sec9570(bars)
            val ticker = TickerOrigin9570.verdict9570(mint)
            val w1 = resolve(mint, bornMs, leg9570(bars, 1))
            val lateIdx = lateEntry9570(bars)
            val late = resolve(mint, bornMs, leg9570(bars, lateIdx))
            val hold = if (bars.size > 1 && bars[1][4] > 0.0) HunterShadow9375.net9375(bars[1][4], bars.last()[4]) else Double.NaN
            val (px, pSec) = peak9570(bars, 1)
            val row = Row9570(mint, bornMs, TickerOrigin9570.symbol9570(mint), bars[0][0], bars[0][4] * SUPPLY, cut15?.copyOf(), cut15AgeMs,
                devLaunches, ticker, fast35, signals9570(cut15, devLaunches, ticker, fast35), maxScore, maxScoreCapSol,
                picked, fire, w1, late, hold, px, pSec, nowMs)
            rows[mint] = row
            prune(nowMs)
            saveSoon(nowMs)
        } catch (_: Throwable) {}
    }

    fun notePaired9570() { paired.incrementAndGet() }

    private fun resolve(mint: String, bornMs: Long, leg: Leg9570): Leg9570 {
        if (leg.how != How9570.QUIET_PENDING) return leg
        val v = try {
            CurveContinuity8859.quietThrough9570(mint, bornMs + (leg.quietFromSec * 1000.0).toLong(),
                bornMs + ((leg.quietFromSec + BAR_S) * 1000.0).toLong(), bornMs + (leg.quietUntilSec * 1000.0).toLong())
        } catch (_: Throwable) { null }
        return settle9570(leg, v)
    }

    private fun prune(nowMs: Long) {
        if (rows.size <= MAX_ROWS && rows.values.none { nowMs - it.gradedMs > KEEP_MS_9570 }) return
        rows.entries.removeIf { nowMs - it.value.gradedMs > KEEP_MS_9570 }
        if (rows.size > MAX_ROWS) rows.values.sortedBy { it.gradedMs }.take(rows.size - MAX_ROWS).forEach { rows.remove(it.mint, it) }
    }

    // ── report ──

    private fun f(v: Double, d: Int = 0) = if (v.isFinite()) "%.${d}f".format(java.util.Locale.US, v) else "-"
    private fun sp(v: Double) = if (v.isFinite()) "%+.0f".format(java.util.Locale.US, v) else "-"

    /** Pure: a trade's text: entry second, net and how it ended. */
    internal fun legText9570(l: Leg9570): String = when (l.how) {
        How9570.NO_ENTRY -> "none"
        How9570.UNIDENTIFIED -> "in=${f(l.entrySec)}s UNIDENTIFIED"
        How9570.QUIET_BROKEN -> "in=${f(l.entrySec)}s QUIET_BROKEN"
        How9570.QUIET_PENDING -> "in=${f(l.entrySec)}s ${sp(l.net)}%? QUIET_UNPROVEN"
        else -> "in=${f(l.entrySec)}s ${sp(l.net)}% ${l.how.name}"
    }

    internal fun signalNames9570(bits: Int): String =
        SIGNALS_9570.indices.filter { bits and (1 shl it) != 0 }.joinToString(",") { SIGNALS_9570[it] }

    /** Pure: one coin's row. */
    internal fun rowText9570(r: Row9570): String {
        val c = r.cut15
        val facts = if (c == null || c.size < 6) "15s{-}" else "15s@${if (r.cut15AgeMs >= 0L) "${r.cut15AgeMs / 1000}s" else "-"}{bundleBuyers=${f(c[3])} sniper=${f(c[1], 1)}% buyers=${f(c[2])} top1=${f(c[5], 1)}%}"
        val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(r.bornMs))
        return "${r.mint} ${r.symbol.ifBlank { "-" }.take(12)} born=${clock}Z ${if (r.runner) "RUNNER" else "-"} peak=${f(r.peakX, 1)}x@${f(r.peakSec)}s " +
            "first=${f(r.firstSec)}s cap1=${f(r.cap1Sol)}SOL $facts devLaunches=${if (r.devLaunches >= 0) r.devLaunches else "-"} ticker=${r.ticker} " +
            "fast35=${if (r.fast35Sec.isFinite()) "${f(r.fast35Sec)}s" else "-"} sig=[${signalNames9570(r.signals)}] " +
            "hunter{score=${f(r.maxScore, 1)}@${f(r.maxScoreCapSol)}SOL pick=${if (r.picked) "Y" + pickState9570(r.mint).let { if (it.isEmpty()) "" else "[$it]" } else "N"} fire=${r.fire}} " +
            "W+1{${legText9570(r.w1)}} at30s{${legText9570(r.late)}} holdToLast=${sp(r.holdNet)}%"
    }

    private fun refreshPending(r: Row9570) {
        if (r.w1.how == How9570.QUIET_PENDING) r.w1 = resolve(r.mint, r.bornMs, r.w1)
        if (r.late.how == How9570.QUIET_PENDING) r.late = resolve(r.mint, r.bornMs, r.late)
    }

    /** RunnerCapture8017.coinLine9395: what the hunter held on this runner. */
    fun runnerSegment9570(mint: String): String {
        val r = rows[mint]
        if (r == null) return " hunter9570=[${if (RunnerHunter9230.tracked9570(mint)) "TRACKING_UNDER_AN_HOUR" else "NOT_GRADED_BY_HUNTER"}]"
        refreshPending(r)
        return " hunter9570=[${rowText9570(r)}]"
    }

    /** Counts of rows: for every signal, how many coins showed it, how many of those ran, and how each trade ended. */
    internal fun countsText9570(all: List<Row9570>): String {
        fun line(name: String, xs: List<Row9570>): String {
            fun legs(sel: (Row9570) -> Leg9570): String {
                val ls = xs.map(sel)
                return "booked=${ls.count { it.booked }} >=+25%=${ls.count { it.booked && it.net >= BAR_PCT_9570 }} " +
                    "lost=${ls.count { it.booked && it.net < 0.0 }} unproven=${ls.count { it.how == How9570.QUIET_PENDING }} " +
                    "broken=${ls.count { it.how == How9570.QUIET_BROKEN }} unidentified=${ls.count { it.how == How9570.UNIDENTIFIED }}"
            }
            return "  $name: coins=${xs.size} runners4x=${xs.count { it.runner }} notRunners=${xs.count { !it.runner }} | W+1{${legs { it.w1 }}} | at30s{${legs { it.late }}}\n"
        }
        val sb = StringBuilder()
        sb.append(line("EVERY_GRADED_COIN", all))
        for (k in SIGNALS_9570.indices) sb.append(line(SIGNALS_9570[k], all.filter { it.signals and (1 shl k) != 0 }))
        sb.append(line("NO_SIGNAL", all.filter { it.signals == 0 }))
        sb.append(line("HUNTER_PICKED", all.filter { it.picked }))
        sb.append(line("HUNTER_PICKED_ON_TIME", all.filter { r -> r.picked && picksFor9570(r.mint).any { it.timely } }))
        sb.append(line("HUNTER_PICKED_LATE_ONLY", all.filter { r -> r.picked && picksFor9570(r.mint).let { ps -> ps.isNotEmpty() && ps.none { it.timely } } }))
        return sb.toString()
    }

    /** The report's section: the counts of rows, then every runner row and every signal or pick row, newest first. */
    fun section9570(nowMs: Long = System.currentTimeMillis()): String {
        loadOnce()
        val all = rows.values.filter { nowMs - it.gradedMs in 0L..KEEP_MS_9570 }.sortedByDescending { it.gradedMs }
        all.forEach { refreshPending(it) }
        val sb = StringBuilder()
        sb.append("  rows=${all.size} (24 h; gradedSinceStart=${graded.get()} restored=${restored.get()} pairedSkipped=${paired.get()}) ")
            .append("hunterOutOfOrderPrintsDropped=${outOfOrder.get()} ${TickerOrigin9570.statusLine9570()}\n")
        sb.append("  Counts are numbers of the rows below (no averages). runners4x = peak 4x+ over the W+1 buy inside the hour. ")
            .append("A trade is booked on a delivered bar, the hour mark or a chain-proven quiet stretch (CurveContinuity8859); unproven and broken ends are not booked.\n")
        sb.append(countsText9570(all))
        val shown = all.filter { it.runner || it.signals != 0 || it.picked }
        sb.append("  rows shown: ${minOf(shown.size, MAX_PRINT_9570)} of ${shown.size} (runners, signal coins, picks; newest first)\n")
        // runners first, so a long day never pushes them off the page
        for (r in (shown.filter { it.runner } + shown.filter { !it.runner }).take(MAX_PRINT_9570)) sb.append("  ").append(rowText9570(r)).append('\n')
        return sb.toString()
    }

    // ── V5.0.9570 §EVERY_PICK_ON_ITS_OWN_ROW — owner, 14 Dec 23:54: the 23:49 report counted 19 picks and 18 "late" in a
    // histogram and named none. Each pick (the hunter's, on time or late, and each shadow fire) is now one row: full mint,
    // its bar's close on the chain clock, when it was scored, the lag and the allowance it was held to, the score and cut,
    // the price, and what became of it (not sent, sent and refused where, or landed). The 9460 histogram is read from these rows.

    /** One pick. [allowMs] is the learned allowance the pick was held to when scored; [sentMs] / [landedMs] are 0 until known. */
    class Pick9570(val mint: String, val bornMs: Long, val barCloseMs: Long, val scoredMs: Long, val lagMs: Long, val allowMs: Long,
                   val score: Double, val cut: Double, val capSol: Double, val pxUsd: Double, val timely: Boolean, val source: String,
                   @Volatile var sentMs: Long = 0L, @Volatile var landedMs: Long = 0L, @Volatile var held: String = "")

    internal const val MAX_PICKS_9570 = 2_000
    private val picks = java.util.concurrent.ConcurrentLinkedDeque<Pick9570>()

    /** RunnerHunter9230.scoreClosed9499: a scored moment crossed the cut (sent or not). */
    fun notePick9570(p: Pick9570) {
        try {
            loadOnce()
            picks.addLast(p)
            while (picks.size > MAX_PICKS_9570) picks.pollFirst()
            saveSoon(p.scoredMs)
        } catch (_: Throwable) {}
    }

    /**
     * RunnerHunter9230.dispatchPick9377: the pick scored at [scoredMs] was handed to the pipeline at [sentMs]. A shadow fire has
     * no hunter row, so it gets its own ([fire] builds it).
     */
    fun noteSent9570(mint: String, scoredMs: Long, sentMs: Long, fire: (() -> Pick9570)?) {
        try {
            val row = picks.lastOrNull { it.mint == mint && it.scoredMs == scoredMs && it.sentMs == 0L }
            if (row != null && fire == null) row.sentMs = sentMs
            else if (fire != null) notePick9570(fire().also { it.sentMs = sentMs })
        } catch (_: Throwable) {}
    }

    /** RunnerHunter9230.deliverClosed9499: the on-time pick scored at [scoredMs] was held back before the pipeline, for [why]. */
    fun noteHeld9570(mint: String, scoredMs: Long, why: String) {
        try { picks.lastOrNull { it.mint == mint && it.scoredMs == scoredMs && it.sentMs == 0L }?.held = why } catch (_: Throwable) {}
    }

    /** RunnerHunter9230.filled9416: a live buy of [mint] landed at [landedMs]; it belongs to that coin's newest sent pick. */
    fun noteLanded9570(mint: String, landedMs: Long) {
        try { picks.lastOrNull { it.mint == mint && it.sentMs > 0L && it.landedMs == 0L && landedMs >= it.scoredMs }?.landedMs = landedMs } catch (_: Throwable) {}
    }

    internal fun picksFor9570(mint: String): List<Pick9570> = picks.filter { it.mint == mint }

    /** Pure: what became of a pick; [episode] is the pipeline's own trace of a sent pick (DecisionEpisode8535), when it has one. */
    internal fun outcome9570(p: Pick9570, episode: String?): String = state9570(p).let { st ->
        if (st != "SENT") st else "SENT{${episode ?: "no pipeline trace"}}"
    }

    /** Pure: the pick's state alone (LANDED+Ns, NOT_SENT_LATE, NOT_SENT or SENT). */
    internal fun state9570(p: Pick9570): String = when {
        p.landedMs > 0L -> "LANDED+${(p.landedMs - p.scoredMs) / 1000}s"
        !p.timely -> "NOT_SENT_LATE"
        p.sentMs == 0L -> if (p.held.isNotEmpty()) "NOT_SENT_${p.held}" else "NOT_SENT"
        else -> "SENT"
    }

    private fun clock(ms: Long, millis: Boolean = false): String =
        java.text.SimpleDateFormat(if (millis) "HH:mm:ss.SSS" else "HH:mm:ss", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms)) + "Z"

    /** Pure: one pick's row, key=value. */
    internal fun pickText9570(p: Pick9570, symbol: String, episode: String?): String =
        "PICK mint=${p.mint} sym=${symbol.ifBlank { "-" }.take(12)} src=${p.source} born=${clock(p.bornMs)} " +
            "barAge=${(p.barCloseMs - p.bornMs) / 1000}s barClose=${clock(p.barCloseMs)} scored=${clock(p.scoredMs, true)} " +
            "lag=${f(p.lagMs / 1000.0, 1)}s allow=${p.allowMs / 1000}s ${if (p.timely) "ON_TIME" else "LATE"} " +
            "score=${f(p.score, 1)} cut=${f(p.cut, 1)} cap=${f(p.capSol)}SOL px=${if (p.pxUsd.isFinite()) "%.3g".format(java.util.Locale.US, p.pxUsd) else "-"}USD " +
            "outcome=${outcome9570(p, episode)}"

    /** Short pick state for a coin's own row: each pick's lag and what became of it. */
    internal fun pickState9570(mint: String): String = picksFor9570(mint).joinToString(",") { "${f(it.lagMs / 1000.0)}s:${state9570(it)}" }

    /** Pure: counts of pick rows by lag (no averages); the 9460 line reads it. */
    internal fun lagCounts9570(ps: List<Pick9570>): String {
        val hunter = ps.filter { it.source == "HUNTER" }
        fun n(lo: Long, hi: Long) = hunter.count { it.lagMs >= lo && it.lagMs < hi }
        return "pickLag9460{<5s=${n(Long.MIN_VALUE, 5_000L)} <10s=${n(5_000L, 10_000L)} <15s=${n(10_000L, 15_000L)} <30s=${n(15_000L, 30_000L)} " +
            ">=30s=${n(30_000L, Long.MAX_VALUE)} lateNotDispatched=${hunter.count { !it.timely }} rule=hunter pick rows (24 h) by the chain-clock age " +
            "of the pick's bar when scored; each is named in HUNTER PICKS, ONE ROW EACH}"
    }

    fun lagLine9570(nowMs: Long = System.currentTimeMillis()): String { loadOnce(); return lagCounts9570(picks.filter { nowMs - it.scoredMs in 0L..KEEP_MS_9570 }) }

    /** The pipeline's trace of the sent pick of [mint] scored at [scoredMs], one line. */
    private fun episodeText(mint: String, scoredMs: Long, traces: List<com.lifecyclebot.engine.DecisionEpisode8535.RunnerPickDiagnostic9326>): String? {
        val t = traces.firstOrNull { it.mint == mint && it.pickAtMs == scoredMs } ?: return null
        val c = t.candidates.minByOrNull { it.openedMs }
        return "dispatch=${t.dispatch} labeler=${t.labelerLane.ifBlank { "-" }}:${t.labelerVerdict.ifBlank { "-" }}" +
            (if (c == null) " candidates=0" else " lane=${c.lane} admission=${c.admission.ifBlank { "-" }} fdg=${if (c.fdgExactCandidate) c.fdg else "-"}" +
                (if (c.fdgReason.isNotBlank()) " why=${c.fdgReason.take(60)}" else "") + " ticket=${if (c.ticketExactCandidate) "Y" else "N"} exec=${if (c.execExactCandidate) "Y" else "N"}")
    }

    /** The report's pick rows: every pick of the last 24 h, newest first. */
    fun pickSection9570(nowMs: Long = System.currentTimeMillis()): String {
        loadOnce()
        val ps = picks.filter { nowMs - it.scoredMs in 0L..KEEP_MS_9570 }.sortedByDescending { it.scoredMs }
        val traces = try { com.lifecyclebot.engine.DecisionEpisode8535.runnerPickDiagnostics9326(256) } catch (_: Throwable) { emptyList() }
        val sb = StringBuilder()
        sb.append("  pick rows=${ps.size} (24 h) onTime=${ps.count { it.timely }} late=${ps.count { !it.timely }} sent=${ps.count { it.sentMs > 0L }} ")
            .append("landed=${ps.count { it.landedMs > 0L }} | ${lagCounts9570(ps)}\n")
        for (p in ps.take(MAX_PRINT_9570)) sb.append("  ").append(pickText9570(p, TickerOrigin9570.symbol9570(p.mint), episodeText(p.mint, p.scoredMs, traces))).append('\n')
        return sb.toString()
    }

    // ── persistence: the rows outlive a restart for the report's 24 h ──
    private const val FILE = "hunter_coins_9570.tsv"
    private const val SAVE_EVERY_MS = 5L * 60_000L
    @Volatile private var lastSaveMs = 0L
    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)
    private val loaded = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun d(v: Double) = if (v.isFinite()) v.toString() else "NaN"
    private fun legEnc(l: Leg9570) = listOf(l.entryIdx, d(l.entrySec), d(l.entryPx), l.how.name, d(l.salePx), d(l.quietFromSec), d(l.quietUntilSec)).joinToString(",")
    private fun legDec(s: String): Leg9570? {
        val p = s.split(',')
        if (p.size != 7) return null
        return Leg9570(p[0].toInt(), p[1].toDouble(), p[2].toDouble(), How9570.valueOf(p[3]), p[4].toDouble(), p[5].toDouble(), p[6].toDouble())
    }

    /** Pure: a row as one tab-separated line. */
    internal fun encode9570(r: Row9570): String = listOf(r.mint, r.bornMs.toString(), r.symbol.replace('\t', ' ').replace('\n', ' '), d(r.firstSec), d(r.cap1Sol),
        r.cut15?.joinToString(",") { d(it) } ?: "", r.cut15AgeMs.toString(), r.devLaunches.toString(), r.ticker, d(r.fast35Sec), r.signals.toString(), d(r.maxScore),
        d(r.maxScoreCapSol), r.picked.toString(), r.fire.replace('\t', ' '), legEnc(r.w1), legEnc(r.late), d(r.holdNet), d(r.peakX), d(r.peakSec),
        r.gradedMs.toString()).joinToString("\t")

    /** Pure: the row of [line], or null. */
    internal fun decode9570(line: String): Row9570? = try { decodeOrNull(line) } catch (_: Throwable) { null }

    private const val PICK_FILE = "hunter_picks_9570.tsv"

    /** Pure: a pick as one tab-separated line. */
    internal fun encodePick9570(p: Pick9570): String = listOf(p.mint, p.bornMs, p.barCloseMs, p.scoredMs, p.lagMs, p.allowMs, d(p.score), d(p.cut),
        d(p.capSol), d(p.pxUsd), p.timely, p.source.replace('\t', ' '), p.sentMs, p.landedMs, p.held.replace('\t', ' ')).joinToString("\t")

    /** Pure: the pick of [line], or null. */
    internal fun decodePick9570(line: String): Pick9570? = try {
        val p = line.split('\t')
        if (p.size != 15) null else Pick9570(p[0], p[1].toLong(), p[2].toLong(), p[3].toLong(), p[4].toLong(), p[5].toLong(), p[6].toDouble(),
            p[7].toDouble(), p[8].toDouble(), p[9].toDouble(), p[10].toBooleanStrict(), p[11], p[12].toLong(), p[13].toLong(), p[14])
    } catch (_: Throwable) { null }

    private fun decodeOrNull(line: String): Row9570? {
        val p = line.split('\t')
        if (p.size != 21) return null
        val w1 = legDec(p[15]) ?: return null
        val late = legDec(p[16]) ?: return null
        return Row9570(p[0], p[1].toLong(), p[2], p[3].toDouble(), p[4].toDouble(),
            p[5].takeIf { it.isNotBlank() }?.split(',')?.map { it.toDouble() }?.toDoubleArray(), p[6].toLong(), p[7].toInt(), p[8],
            p[9].toDouble(), p[10].toInt(), p[11].toDouble(), p[12].toDouble(), p[13].toBoolean(), p[14], w1,
            late, p[17].toDouble(), p[18].toDouble(), p[19].toDouble(), p[20].toLong())
    }

    private fun loadOnce() {
        if (!loaded.compareAndSet(false, true)) return
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: run { loaded.set(false); return }
            val f = java.io.File(ctx.filesDir, FILE)
            val now = System.currentTimeMillis()
            if (f.exists()) f.forEachLine { line ->
                val r = decode9570(line) ?: return@forEachLine
                if (now - r.gradedMs in 0L..KEEP_MS_9570 && rows.putIfAbsent(r.mint, r) == null) restored.incrementAndGet()
            }
            java.io.File(ctx.filesDir, PICK_FILE).takeIf { it.exists() }?.forEachLine { line ->
                val p = decodePick9570(line) ?: return@forEachLine
                if (now - p.scoredMs in 0L..KEEP_MS_9570) picks.addLast(p)
            }
        } catch (_: Throwable) {}
    }

    private fun saveSoon(nowMs: Long) {
        loadOnce()
        if (nowMs - lastSaveMs < SAVE_EVERY_MS || !saving.compareAndSet(false, true)) return
        lastSaveMs = nowMs
        try {
            RunnerHunter9230.enqueueTapeIo9465 {
                try {
                    val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
                    if (ctx != null) {
                        val tmp = java.io.File(ctx.filesDir, "$FILE.tmp")
                        tmp.bufferedWriter().use { w -> for (r in rows.values) { w.write(encode9570(r)); w.newLine() } }
                        tmp.renameTo(java.io.File(ctx.filesDir, FILE))
                        val ptmp = java.io.File(ctx.filesDir, "$PICK_FILE.tmp")
                        ptmp.bufferedWriter().use { w -> for (p in picks) { w.write(encodePick9570(p)); w.newLine() } }
                        ptmp.renameTo(java.io.File(ctx.filesDir, PICK_FILE))
                    }
                } catch (_: Throwable) {} finally { saving.set(false) }
            }
        } catch (_: Throwable) { saving.set(false) }
    }

    internal fun resetForTest9570() { rows.clear(); picks.clear(); graded.set(0); paired.set(0); outOfOrder.set(0); restored.set(0); loaded.set(true); lastSaveMs = Long.MAX_VALUE / 2 }
    internal fun rowFor9570(mint: String): Row9570? = rows[mint]
}

/**
 * V5.0.9570 — was this launch's ticker new? Every pump.fun create frame (PumpFunWS -> RunnerLlm9230.onCreate9230) passes its
 * symbol; the normalized symbol (letters and digits, lower case) is hashed into two generations of open-addressed int
 * tables, so a ticker seen in roughly the last two weeks of launches is remembered in a few MB. A launch reusing a ticker
 * is COPY; a new one ORIG; until the tables have covered [COVER_MS_9570] the verdict is "-" (an unseen ticker may only be
 * unseen because the phone was not listening). Kept across restarts in one file. Measured only (HunterCoins9570 rows).
 */
object TickerOrigin9570 {
    const val ORIG = "ORIG"
    const val COPY = "COPY"
    internal const val COVER_MS_9570 = 12L * 3_600_000L
    private const val SLOTS = 1 shl 19
    private const val ROTATE_AT = (SLOTS * 0.6).toInt()
    private const val MAX_MINTS = 8_000
    private const val FILE = "ticker_origin_9570.bin"
    private const val SAVE_EVERY_MS = 10L * 60_000L

    private var cur = IntArray(SLOTS); private var old = IntArray(SLOTS)
    private var curN = 0
    @Volatile private var coverStartMs = 0L
    private val verdicts = object : LinkedHashMap<String, Pair<String, String>>(1024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String>>?) = size > MAX_MINTS
    }
    private val origN = AtomicLong(); private val copyN = AtomicLong(); private val unknownN = AtomicLong()
    @Volatile private var lastSaveMs = 0L
    private val loaded = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Pure: the ticker as compared — letters and digits only, lower case (\$PEPE, pepe and Pepe! are one ticker). */
    internal fun normalize9570(symbol: String): String = symbol.lowercase(java.util.Locale.US).filter { it.isLetterOrDigit() }

    /** Pure: a non-zero 32-bit hash of a normalized ticker (FNV-1a). */
    internal fun hash9570(s: String): Int {
        var h = 0x811c9dc5.toInt()
        for (ch in s) { h = h xor ch.code; h *= 0x01000193 }
        return if (h == 0) 1 else h
    }

    private fun has(t: IntArray, h: Int): Boolean {
        var i = (h and 0x7fffffff) % SLOTS
        while (true) { val v = t[i]; if (v == 0) return false; if (v == h) return true; i = (i + 1) % SLOTS }
    }

    /** False when already present. */
    private fun put(t: IntArray, h: Int): Boolean {
        var i = (h and 0x7fffffff) % SLOTS
        while (true) { val v = t[i]; if (v == h) return false; if (v == 0) { t[i] = h; return true }; i = (i + 1) % SLOTS }
    }

    /** Pure: the verdict for a ticker [seen] before, given the tables' coverage. */
    internal fun verdictOf9570(seen: Boolean, coveredMs: Long, normalized: String): String =
        if (normalized.isEmpty()) "-" else if (seen) COPY else if (coveredMs >= COVER_MS_9570) ORIG else "-"

    /** RunnerLlm9230.onCreate9230: a launch's create frame. */
    fun onCreate9570(mint: String, symbol: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        try {
            loadOnce(nowMs)
            val n = normalize9570(symbol)
            val verdict = synchronized(this) {
                if (coverStartMs == 0L) coverStartMs = nowMs
                val h = hash9570(n)
                val seen = n.isNotEmpty() && (has(cur, h) || has(old, h))
                if (n.isNotEmpty() && !seen && put(cur, h) && ++curN >= ROTATE_AT) { old = cur; cur = IntArray(SLOTS); curN = 0 }
                val v = verdictOf9570(seen, nowMs - coverStartMs, n)
                verdicts[mint] = v to symbol.take(16)
                v
            }
            when (verdict) { ORIG -> origN; COPY -> copyN; else -> unknownN }.incrementAndGet()
            saveSoon(nowMs)
        } catch (_: Throwable) {}
    }

    fun verdict9570(mint: String): String = synchronized(this) { verdicts[mint]?.first } ?: "-"
    fun symbol9570(mint: String): String = synchronized(this) { verdicts[mint]?.second } ?: ""

    fun statusLine9570(): String = "tickerOrigin9570{orig=${origN.get()} copy=${copyN.get()} unknown=${unknownN.get()} " +
        "coveredH=${if (coverStartMs > 0L) (System.currentTimeMillis() - coverStartMs) / 3_600_000L else 0} slotsUsed=$curN/$ROTATE_AT}"

    private fun loadOnce(nowMs: Long) {
        if (!loaded.compareAndSet(false, true)) return
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: run { loaded.set(false); return }
            val f = java.io.File(ctx.filesDir, FILE)
            if (!f.exists()) return
            java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f), 64 * 1024)).use { inp ->
                if (inp.readInt() != SLOTS) return
                val start = inp.readLong(); val n = inp.readInt()
                val a = IntArray(SLOTS) { inp.readInt() }; val b = IntArray(SLOTS) { inp.readInt() }
                synchronized(this) { cur = a; old = b; curN = n; coverStartMs = if (start in 1L..nowMs) start else nowMs }
            }
        } catch (_: Throwable) {}
    }

    private fun saveSoon(nowMs: Long) {
        if (nowMs - lastSaveMs < SAVE_EVERY_MS) return
        lastSaveMs = nowMs
        val a: IntArray; val b: IntArray; val n: Int; val start: Long
        synchronized(this) { a = cur.copyOf(); b = old.copyOf(); n = curN; start = coverStartMs }
        try {
            RunnerHunter9230.enqueueTapeIo9465 {
                try {
                    val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: return@enqueueTapeIo9465
                    val tmp = java.io.File(ctx.filesDir, "$FILE.tmp")
                    java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 64 * 1024)).use { o ->
                        o.writeInt(SLOTS); o.writeLong(start); o.writeInt(n)
                        for (v in a) o.writeInt(v)
                        for (v in b) o.writeInt(v)
                    }
                    tmp.renameTo(java.io.File(ctx.filesDir, FILE))
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    internal fun resetForTest9570() = synchronized(this) {
        cur = IntArray(SLOTS); old = IntArray(SLOTS); curN = 0; coverStartMs = 0L; verdicts.clear()
        origN.set(0); copyN.set(0); unknownN.set(0); loaded.set(true); lastSaveMs = Long.MAX_VALUE / 2
    }
}
