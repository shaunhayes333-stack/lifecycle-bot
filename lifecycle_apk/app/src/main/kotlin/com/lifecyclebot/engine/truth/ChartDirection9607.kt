package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9607 §EVERY_LANE_BUYS_A_GREEN_CHART_FIRST — owner, 18 Dec 00:38: "I cant keep buying highs dude", "all lanes
 * should be trying to buy into a green chart as a priority! what its doing currently makes no fucking sense at all".
 *
 * What the lanes did, from his 17 and 18 Dec reports, buy by buy (bars of the coin's own tape at the buy):
 *   no chart at all (bought at the coin's first print): 4ABYVs -18.5 %, DuQSvq -12.2 %, HMTwjQ -18.1 %, NLDbMm -0.8 %,
 *     Pablo (9TKhP1, heard and bought 1.2 s apart, admit "life=1.00@0m stage=UNKNOWN") -21.3 %. Five of five lost.
 *   below the coin's previous bar (falling): 7JmUG1 -21.4 %, jHT5o1 -15.1 %, 63hc4n -3.7 %, 4nudep -8.9 %, ALTSZN
 *     -9.6 %, EQ4DWJ -1.5 %, 85cQsF -3.5 %. No winner in either report was bought below its previous bar.
 *   flat at its own high after the run: 62d38G (2 min after its peak, tape flat) -10.6 %, HfMbPy (96 s after) -0.8 %.
 *   the winners were bought rising: DCzzug +43.3 %, APKu58 +25.8 %, 8i51XN +13.7 %, 7Z1rLv +11.2 %, 3HKKrX +6.8 %,
 *     DUeoVq +5.0 %.
 * Nothing in the admission read the coin's own direction: the stage router labels a coin above 0.92 of its peak
 * CONTROLLED_MARKUP whichever way it is moving, MEME_BUYS_THE_HIGH_8582 and CHASING_SPIKE_8065 are advisory, and the
 * one direction wait (NO_IGNITION) is soft and reads a flow, not a price.
 *
 * The read (one definition, every lane): from the bot's own USD marks of the coin (TokenState.history and the current
 * price, one unit), the move over the last [SHORT_MS_9607] and the last [LONG_MS_9607]. A window's reference is the last
 * mark at or before its start (not older than [SHORT_MAX_AGE_MS_9607] / [LONG_MAX_AGE_MS_9607]); a coin watched for less
 * than the window uses its first mark inside it, which must be [MIN_SPAN_MS_9607] old.
 *   GREEN  up [MOVE_PCT_9607] % or more on the 60 s read and not below the 5 min read
 *   RED    down [MOVE_PCT_9607] % or more on both
 *   MIXED  anything else
 *   UNREAD no mark old enough
 * A LIVE buy waits ([REASON_9607]) while the chart is RED, while it is UNREAD and the bot first asked less than
 * [UNREAD_WAIT_MS_9607] ago (an unread chart after that is not a verdict and does not refuse), and while the coin is at
 * [HIGH_SHARE_9607] or more of its own high (CoinLife9603) without being GREEN. The wait is binding in
 * LaneAuthority8577 and hard in PaperMirror8757; it is not a learned door and no record retires it (LOCKED RULE R177).
 * The launch door's passes (R20, the owner's 5 Dec rule) are not changed by it: LaunchEdge9275 lists it as advisory.
 * Paper is not held: it keeps its own record. Every wait is kept by coin so the report can grade it coin by coin.
 */
object ChartDirection9607 {
    const val REASON_9607 = "CHART_NOT_GREEN_9607"
    const val RED_REASON_9607 = "CHART_NOT_GREEN_9607_RED"
    const val UNREAD_REASON_9607 = "CHART_NOT_GREEN_9607_NO_CHART_YET"
    const val HIGH_REASON_9607 = "CHART_NOT_GREEN_9607_STALLED_AT_HIGH"

    const val SHORT_MS_9607 = 60_000L
    const val LONG_MS_9607 = 300_000L
    private const val SHORT_MAX_AGE_MS_9607 = 300_000L
    private const val LONG_MAX_AGE_MS_9607 = 1_800_000L
    const val MIN_SPAN_MS_9607 = 30_000L
    const val MOVE_PCT_9607 = 1.0
    const val HIGH_SHARE_9607 = 0.97
    const val UNREAD_WAIT_MS_9607 = 30_000L
    private const val CAP_9607 = 4_096
    private const val NOTE_MAX_AGE_MS_9607 = 120_000L

    enum class State9607 { GREEN, MIXED, RED, UNREAD }

    /** One read: the state, the 60 s and 5 min moves in %, and how old the 60 s reference mark is. NaN = not read. */
    data class Read9607(val state: State9607, val shortPct: Double, val longPct: Double, val refAgeMs: Long, val marks: Int) {
        val green: Boolean get() = state == State9607.GREEN
        val compact: String get() = if (state == State9607.UNREAD) "UNREAD marks=$marks" else
            "${state.name} 60s=${"%+.1f".format(java.util.Locale.US, shortPct)}% 5m=${"%+.1f".format(java.util.Locale.US, longPct)}%"
    }
    private fun unread(marks: Int) = Read9607(State9607.UNREAD, Double.NaN, Double.NaN, -1L, marks)

    /** Pure: the chart read of [current] at [nowMs] against the coin's own [marks] (time ms, price; any order, one unit). */
    fun read9607(marks: List<Pair<Long, Double>>, current: Double, nowMs: Long): Read9607 {
        val usable = marks.filter { it.first in 1L..nowMs && it.second.isFinite() && it.second > 0.0 }.sortedBy { it.first }
        if (!current.isFinite() || current <= 0.0 || usable.isEmpty()) return unread(usable.size)
        fun reference(windowMs: Long, maxAgeMs: Long): Pair<Long, Double>? =
            usable.lastOrNull { it.first <= nowMs - windowMs && it.first >= nowMs - maxAgeMs }
                ?: usable.firstOrNull { it.first > nowMs - windowMs && it.first <= nowMs - MIN_SPAN_MS_9607 }
        val short = reference(SHORT_MS_9607, SHORT_MAX_AGE_MS_9607) ?: return unread(usable.size)
        val long = reference(LONG_MS_9607, LONG_MAX_AGE_MS_9607) ?: short
        val s = (current / short.second - 1.0) * 100.0
        val l = (current / long.second - 1.0) * 100.0
        val state = when {
            s >= MOVE_PCT_9607 && l >= 0.0 -> State9607.GREEN
            s <= -MOVE_PCT_9607 && l <= -MOVE_PCT_9607 -> State9607.RED
            else -> State9607.MIXED
        }
        return Read9607(state, s, l, nowMs - short.first, usable.size)
    }

    /**
     * Pure: the reason a LIVE buy waits on [read], or null. [highShare] is the coin's share of its own high (NaN = not
     * read, which never waits); [askedAgoMs] is how long ago the bot first asked for this coin's chart.
     */
    fun wait9607(read: Read9607, highShare: Double, askedAgoMs: Long): String? = when {
        read.state == State9607.RED -> RED_REASON_9607
        read.state == State9607.UNREAD -> if (askedAgoMs in 0L until UNREAD_WAIT_MS_9607) UNREAD_REASON_9607 else null
        !read.green && highShare.isFinite() && highShare >= HIGH_SHARE_9607 -> HIGH_REASON_9607
        else -> null
    }

    /** The coin's own USD marks: every candle of [ts] with a price and a clock. Empty when the history cannot be read. */
    private fun marks9607(ts: TokenState): List<Pair<Long, Double>> = try {
        synchronized(ts.history) { ts.history.map { it.ts to it.priceUsd } }
    } catch (_: Throwable) { emptyList() }

    // ── V5.0.9608 — CORE buys a green chart (owner, 18 Dec: "core should be hitting anything moving in a green direction") ──
    const val CORE_GREEN_REASON_9608 = "CORE_GREEN_CHART_9608"
    const val GREEN_SETUP_9608 = "GREEN_CHART_9608"
    private val coreGreens9608 = AtomicLong(0L)

    /** The coin's chart read with no side effect (no asked clock, no note, no counter): a lane's own native test. */
    fun readOf9608(ts: TokenState, nowMs: Long): Read9607 = read9607(marks9607(ts), ts.lastPrice, nowMs)

    /**
     * Pure. CORE takes a coin on its chart alone when the chart is GREEN, no specialist lane qualified on the coin
     * ([qualifiedSpecialists] == 0: a qualified specialist owns it, or the ensemble does), its pool is read and safety
     * has not blocked it. Before 9608 CORE had no direction test at all: it needed two specialists to agree, or a V3
     * score with buy pressure, and then a playbook setup, so a rising coin no specialist fitted was never CORE's.
     */
    fun coreGreen9608(read: Read9607, qualifiedSpecialists: Int, liquidityUsd: Double, safetyBlocked: Boolean): Boolean =
        read.green && qualifiedSpecialists == 0 && liquidityUsd.isFinite() && liquidityUsd > 0.0 && !safetyBlocked

    /** Counted where CORE's native opinion is formed, for the report's chart section. */
    fun noteCoreGreen9608() {
        coreGreens9608.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(CORE_GREEN_REASON_9608) } catch (_: Throwable) {}
    }

    // ── what the admission asked, kept for the buy leg's row and the report ──
    private class Note(val atMs: Long, val compact: String)
    private class Waited(val lane: String, val reason: String, val read: String, val px: Double, val firstAtMs: Long) {
        @Volatile var lastAtMs = firstAtMs
        @Volatile var n = 1
    }
    private val asked = ConcurrentHashMap<String, Long>()
    private val notes = ConcurrentHashMap<String, Note>()
    private val waited = ConcurrentHashMap<String, Waited>()
    private val reads = AtomicLong(0L)
    private val greens = AtomicLong(0L)
    private val waits = ConcurrentHashMap<String, AtomicLong>()

    /**
     * The admission's one call for a LIVE candidate: reads the chart of [ts], keeps the read for the buy leg's row, and
     * returns the wait reason or null. The share of the coin's own high is CoinLife9603's.
     */
    fun liveWait9607(ts: TokenState, lane: String, nowMs: Long): String? {
        val read = read9607(marks9607(ts), ts.lastPrice, nowMs)
        val share = try { CoinLife9603.position9603(ts.mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        if (asked.size >= CAP_9607) asked.clear()
        val askedAgo = nowMs - (asked.putIfAbsent(ts.mint, nowMs) ?: nowMs)
        val reason = wait9607(read, share, askedAgo)
        reads.incrementAndGet(); if (read.green) greens.incrementAndGet()
        if (notes.size >= CAP_9607) notes.clear()
        notes[ts.mint] = Note(nowMs, "${read.compact} high=${if (share.isFinite()) "%.2f".format(java.util.Locale.US, share) else "?"}" +
            (if (reason != null) " waited=${reason.removePrefix(REASON_9607 + "_")}" else ""))
        if (reason != null) {
            waits.getOrPut(reason) { AtomicLong(0L) }.incrementAndGet()
            if (waited.size >= CAP_9607) waited.clear()
            val w = waited.getOrPut(ts.mint) { Waited(lane.uppercase(), reason, read.compact, ts.lastPrice, nowMs) }
            if (w.firstAtMs != nowMs) { w.lastAtMs = nowMs; w.n++ }
        }
        return reason
    }

    /** The last chart read the admission took of [mint], for the buy leg opened at [nowMs]; "" when none is fresh. */
    fun lastCompact9607(mint: String, nowMs: Long): String {
        val n = notes[mint] ?: return ""
        val age = nowMs - n.atMs
        return if (age in 0L..NOTE_MAX_AGE_MS_9607) "${n.compact} read ${"%.1f".format(java.util.Locale.US, age / 1000.0)}s before the call" else ""
    }

    /** Pure: one waited coin's line. [nowPx] is the coin's price now (NaN = not held any more). */
    internal fun waitedLine9607(mint: String, lane: String, reason: String, read: String, px: Double, n: Int, agoMin: Double, nowPx: Double): String {
        val since = if (px.isFinite() && px > 0.0 && nowPx.isFinite() && nowPx > 0.0)
            "%+.1f%%".format(java.util.Locale.US, (nowPx / px - 1.0) * 100.0) else "?"
        return "    ${mint.take(6)} ${lane.padEnd(14)} ${reason.removePrefix(REASON_9607 + "_")} x$n first ${"%.0f".format(java.util.Locale.US, agoMin)} min ago at [$read]; price since $since"
    }

    /** Report: the rule, the counts, and each coin that waited with its price since (newest first, 24 rows). */
    fun section(nowMs: Long = System.currentTimeMillis()): String = buildString {
        appendLine("CHART DIRECTION (§9607, R177): every LIVE buy reads the coin's own 60 s and 5 min move first")
        appendLine("  green = up ${MOVE_PCT_9607}%+ over 60 s and not below 5 min ago; red = down ${MOVE_PCT_9607}%+ on both. A buy waits on a red chart,")
        appendLine("  on no chart yet (first ${UNREAD_WAIT_MS_9607 / 1000} s only), and at ${HIGH_SHARE_9607}+ of the coin's own high unless green. Launch door passes (R20) are not held.")
        appendLine("  reads=${reads.get()} green=${greens.get()} waits{${waits.entries.sortedBy { it.key }.joinToString(" ") { "${it.key.removePrefix(REASON_9607 + "_")}=${it.value.get()}" }.ifBlank { "-" }}} coinsWaited=${waited.size}")
        appendLine("  coreGreen9608=${coreGreens9608.get()} (R178: CORE takes a GREEN coin no specialist lane qualified on; setup $GREEN_SETUP_9608)")
        val rows = waited.entries.sortedByDescending { it.value.lastAtMs }.take(24)
        for ((mint, w) in rows) {
            val nowPx = try { com.lifecyclebot.engine.BotService.status.tokens[mint]?.lastPrice ?: Double.NaN } catch (_: Throwable) { Double.NaN }
            appendLine(waitedLine9607(mint, w.lane, w.reason, w.read, w.px, w.n, (nowMs - w.firstAtMs) / 60_000.0, nowPx))
        }
    }

    internal fun resetForTest9607() { asked.clear(); notes.clear(); waited.clear(); waits.clear(); reads.set(0L); greens.set(0L); coreGreens9608.set(0L) }
}
