package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9987 §THE_BOT_REMEMBERS_EVERY_WINNER (R409; replaces CaseBook9794, R257 and R272) — owner, 31 Dec 2026, to "right now it
 * learns very little from a win": "yeah dude wtf"; "bro every winner the bot ever made needs to go in the l8st"; "build it in rust
 * obviously"; "turn it on but the tokens still go to probation or the watchlist like normal to ensure we actually buy into winners".
 *
 * Every position the bot closes is kept, coin by coin, with no time window: the coin, its lane and setup, its fingerprint at the
 * buy ([Print9987]: its own chart read at the admission, its age, its buyers and SOL in its last minute, its buy share, the minutes
 * it traded, its market cap and its top holder's share), how its hold went (its peak, the deepest dip before the peak, the minutes
 * to the peak) and how it ended (its realised return, its exit, whether the owner sold it by hand). Nothing is averaged.
 *
 * A LIVE buy reaches this memory at the final gate, after its probation, its watchlist and every other door, so it never skips
 * them. Its fingerprint is matched to every earlier closed live coin (native/aate_core memory.rs, [match9987] the reference):
 *  - two different losing coins within [NEAR_9987] and each [MARGIN_9987] times nearer than the nearest winning coin refuse the
 *    buy, naming both ([LOSER_MATCH_9987]);
 *  - two winning coins that near and that much nearer than any loser size it up by [SIZE_UP_9987] (the final gate's pool and curve
 *    depth still bind, and every wallet cap after it);
 *  - one such winning coin ranks it up (kept for the watchlist order) and is named;
 *  - otherwise it buys as it would have.
 * One losing look-alike never refuses: on the saved buy reads 3d2rAL's (+105.7 %) nearest coin was oldpoor (-18.7 %), and
 * 8LfGm2 (+42.8 %) stood 0.22 and 0.25 from two losers. Each protected winner of ci/protected_winners_9805.json is replayed
 * against the seed on every build (Aate9987WinnerMemoryTest) and must not be refused.
 *
 * Seeds, once, on the first start of this build: the [SEED_ASSET_9987] closes (every live close in the saved reports, 15 Dec to
 * 1 Jan, 61 with their chart read), the case book's own file ([OLD_BOOK_9987]) and the phone's own journal (each closed live
 * position joined to its buy leg's chart read in [EXEC_TRACE_9987]). PAPER closes are kept and marked PAPER; they are never matched.
 */
object WinnerMemory9987 {
    private const val FILE_9987 = "winner_memory_9987.jsonl"
    private const val SEEDED_9987 = "winner_memory_9987.seeded"
    internal const val SEED_ASSET_9987 = "winner_memory_seed_9987.jsonl"
    private const val OLD_BOOK_9987 = "case_book_9794.jsonl"
    private const val EXEC_TRACE_9987 = "exec_trace_9087.jsonl"
    internal const val NEAR_9987 = 0.75
    internal const val MARGIN_9987 = 2.0
    internal const val SIZE_UP_9987 = 1.5
    internal const val FACTS_9987 = 14
    internal const val ROW_9987 = FACTS_9987 + 3
    internal const val LOSER_MATCH_9987 = "WINNER_MEMORY_9987_LOSER_MATCH"
    private const val BUY_TO_CLOSE_MS_9987 = 24L * 3_600_000L
    private const val REFRESH_MS_9987 = 60_000L
    private const val REASK_MS_9987 = 10L * 60_000L
    private const val MAX_COINS_9987 = 20_000

    enum class Verdict9987 { BUY, RANK_UP, SIZE_UP, REFUSE }

    /** A coin's fingerprint at its buy, as the matcher compares it (NaN = not read). */
    class Print9987(val v: DoubleArray) {
        override fun equals(other: Any?): Boolean = other is Print9987 && v.contentEquals(other.v)
        override fun hashCode(): Int = v.contentHashCode()
    }

    /** One position the bot traded: its buy, and once closed, how it went. */
    data class Coin9987(
        val mint: String, val lane: String, val setup: String, val atMs: Long, val print: Print9987, val chart: String,
        val source: String, val positionId: String = "", val closedAtMs: Long = 0L, val netPct: Double = Double.NaN,
        val peakPct: Double = Double.NaN, val dipBeforePeakPct: Double = Double.NaN, val minutesToPeak: Double = Double.NaN,
        val exit: String = "", val ownersExit: Boolean = false,
    ) {
        val closed: Boolean get() = closedAtMs > 0L && netPct.isFinite()
        val paper: Boolean get() = source == "PAPER"
        val name: String get() = mint.take(6) + (if (netPct.isFinite()) "%+.1f".format(java.util.Locale.US, netPct) else "")
    }

    /** The memory's answer for one LIVE buy, with the coins that decided it. */
    data class Decision9987(val verdict: Verdict9987, val named: List<Coin9987>, val sizeMult: Double, val reason: String) {
        val refuse: Boolean get() = verdict == Verdict9987.REFUSE
    }
    internal val BUY_9987 = Decision9987(Verdict9987.BUY, emptyList(), 1.0, "")

    /** What the matched winners' holds did, for the coin bought on them (the exits read it; nothing here moves an exit). */
    data class Plan9987(val mint: String, val winners: List<String>, val peakPct: Double, val dipBeforePeakPct: Double, val minutesToPeak: Double)

    // ── pure ──

    private fun lg(x: Double): Double = if (x.isFinite()) Math.signum(x) * Math.log1p(Math.abs(x)) else Double.NaN
    private val SHORT_9987 = Regex("""60s=([+-]?\d+(?:\.\d+)?)%""")
    private val LONG_9987 = Regex("""5m=([+-]?\d+(?:\.\d+)?)%""")
    private val HIGH_9987 = Regex("""high=(\d+(?:\.\d+)?)""")
    private val WAVE_9987 = Regex("""wave9735=(\d+)b/(\d+(?:\.\d+)?)/(\d+(?:\.\d+)?)SOL""")

    /**
     * Pure: a fingerprint from the coin's chart read (ChartDirection9607's note, the same text the BUY row prints and the seed
     * holds) and its own other facts. Each fact is scaled so a step of one is a large difference for that fact.
     */
    internal fun print9987(chart: String, ageMin: Double = Double.NaN, buyers60s: Double = Double.NaN, netSol60s: Double = Double.NaN,
                           buySharePct: Double = Double.NaN, tradedMinutes: Double = Double.NaN, mcapUsd: Double = Double.NaN,
                           topHolderPct: Double = Double.NaN): Print9987 {
        val v = DoubleArray(FACTS_9987) { Double.NaN }
        SHORT_9987.find(chart)?.let { v[0] = it.groupValues[1].toDouble() / 10.0 }
        LONG_9987.find(chart)?.let { v[1] = it.groupValues[1].toDouble() / 10.0 }
        HIGH_9987.find(chart)?.let { v[2] = (it.groupValues[1].toDouble() - 1.0) * 10.0 }
        WAVE_9987.find(chart)?.let { m ->
            val buys = m.groupValues[1].toDouble(); val bought = m.groupValues[2].toDouble(); val sold = m.groupValues[3].toDouble()
            v[3] = lg(buys); v[4] = lg(bought); v[5] = lg(sold); v[6] = lg(bought - sold)
        }
        v[7] = lg(ageMin); v[8] = lg(buyers60s); v[9] = lg(netSol60s)
        v[10] = if (buySharePct.isFinite()) buySharePct / 25.0 else Double.NaN
        v[11] = if (tradedMinutes.isFinite()) tradedMinutes / 2.5 else Double.NaN
        v[12] = if (mcapUsd.isFinite() && mcapUsd > 0.0) lg(mcapUsd / 1_000.0) else Double.NaN
        v[13] = if (topHolderPct.isFinite()) topHolderPct / 10.0 else Double.NaN
        return Print9987(v)
    }

    /** Pure: how far apart two fingerprints stand, over the facts both read; infinite when they share none (memory.rs distance). */
    internal fun distance9987(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0; var n = 0
        for (i in 0 until FACTS_9987) { val x = a[i]; val y = b[i]; if (x.isFinite() && y.isFinite()) { val d = x - y; sum += d * d; n++ } }
        return if (n == 0) Double.POSITIVE_INFINITY else Math.sqrt(sum / n)
    }

    /** Pure: the coin's key, the same for every row of one mint (a 52-bit hash, exact as a double). */
    internal fun key9987(mint: String): Double {
        var h = -0x340d631b7bdddcdbL
        for (c in mint) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
        return (h ushr 12).toDouble()
    }

    /** The closed LIVE coins in memory order and their packed rows (facts, close time, return, key). Built off the loop. */
    internal class Pack9987(val coins: List<Coin9987>, val rows: DoubleArray)

    internal fun pack9987(coins: List<Coin9987>): Pack9987 {
        val mine = coins.filter { it.closed && !it.paper }
        val rows = DoubleArray(mine.size * ROW_9987)
        mine.forEachIndexed { i, c ->
            c.print.v.copyInto(rows, i * ROW_9987)
            rows[i * ROW_9987 + FACTS_9987] = c.closedAtMs.toDouble()
            rows[i * ROW_9987 + FACTS_9987 + 1] = c.netPct
            rows[i * ROW_9987 + FACTS_9987 + 2] = key9987(c.mint)
        }
        return Pack9987(mine, rows)
    }

    /** One side's two nearest coins (a coin counts once, at its nearest row): distance, then the newer close, then the earlier row. */
    private class Two9987 {
        val d = doubleArrayOf(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY); val at = DoubleArray(2); val i = intArrayOf(-1, -1)
        val key = doubleArrayOf(Double.NaN, Double.NaN); var m = 0
        private fun before(d1: Double, a1: Double, i1: Int, d2: Double, a2: Double, i2: Int) =
            if (d1 != d2) d1 < d2 else if (a1 != a2) a1 > a2 else i1 < i2
        private fun sort() { if (m == 2 && before(d[1], at[1], i[1], d[0], at[0], i[0])) { swap(d); swap(at); val t = i[0]; i[0] = i[1]; i[1] = t; swap(key) } }
        private fun swap(a: DoubleArray) { val t = a[0]; a[0] = a[1]; a[1] = t }
        fun offer(dd: Double, aa: Double, ii: Int, kk: Double) {
            for (j in 0 until m) if (key[j] == kk) { if (before(dd, aa, ii, d[j], at[j], i[j])) { d[j] = dd; at[j] = aa; i[j] = ii; sort() }; return }
            if (m < 2) { d[m] = dd; at[m] = aa; i[m] = ii; key[m] = kk; m++; sort(); return }
            if (before(dd, aa, ii, d[1], at[1], i[1])) { d[1] = dd; at[1] = aa; i[1] = ii; key[1] = kk; sort() }
        }
        fun nearest() = if (m == 0) Double.POSITIVE_INFINITY else d[0]
        fun close(other: Double): Int { var c = 0; for (j in 0 until m) if (d[j] <= NEAR_9987 && d[j] * MARGIN_9987 < other) c++; return c }
    }

    /** Pure, the reference for memory.rs decide: [verdict, row, row] for [q] of coin [key] against [pack] closed by [nowMs]. */
    internal fun match9987(pack: Pack9987, q: DoubleArray, key: Double, nowMs: Long): IntArray {
        val won = Two9987(); val lost = Two9987()
        val now = nowMs.toDouble()
        for (r in pack.coins.indices) {
            val o = r * ROW_9987
            val at = pack.rows[o + FACTS_9987]; val ret = pack.rows[o + FACTS_9987 + 1]; val k = pack.rows[o + FACTS_9987 + 2]
            if (at > now || !ret.isFinite() || k == key) continue
            val d = distance9987(q, pack.rows.copyOfRange(o, o + FACTS_9987))
            if (!d.isFinite()) continue
            if (ret > 0.0) won.offer(d, at, r, k) else lost.offer(d, at, r, k)
        }
        if (lost.close(won.nearest()) >= 2) return intArrayOf(3, lost.i[0], lost.i[1])
        val w = won.close(lost.nearest())
        return when { w >= 2 -> intArrayOf(2, won.i[0], won.i[1]); w == 1 -> intArrayOf(1, won.i[0], -1); else -> intArrayOf(0, -1, -1) }
    }

    /** Pure: the decision a match makes. */
    internal fun decision9987(pack: Pack9987, m: IntArray): Decision9987 {
        val named = listOf(m[1], m[2]).filter { it in pack.coins.indices }.map { pack.coins[it] }
        val names = named.joinToString(",") { it.name }
        return when (m[0]) {
            3 -> Decision9987(Verdict9987.REFUSE, named, 0.0, "$LOSER_MATCH_9987[$names]")
            2 -> Decision9987(Verdict9987.SIZE_UP, named, SIZE_UP_9987, "WINNER_MEMORY_9987_WINNER_MATCH[$names]")
            1 -> Decision9987(Verdict9987.RANK_UP, named, 1.0, "WINNER_MEMORY_9987_RANK_UP[$names]")
            else -> BUY_9987
        }
    }

    /** Pure: the stake after the decision, never above [capSol] (the final gate's pool and curve depth). */
    internal fun sized9987(riskSol: Double, d: Decision9987, capSol: Double): Double {
        if (!riskSol.isFinite() || riskSol <= 0.0 || d.verdict != Verdict9987.SIZE_UP) return riskSol
        val want = riskSol * d.sizeMult
        return if (capSol.isFinite() && capSol > 0.0) maxOf(riskSol, minOf(want, capSol)) else riskSol
    }

    /** Pure: the deepest dip before the peak and the minutes to the peak on a hold's path (time, gross %); NaN without one. */
    internal fun hold9987(path: List<Pair<Long, Float>>): Pair<Double, Double> {
        if (path.isEmpty()) return Double.NaN to Double.NaN
        val peak = path.maxByOrNull { it.second }!!
        val dip = path.filter { it.first <= peak.first }.minOf { it.second.toDouble() }.coerceAtMost(0.0)
        return dip to (peak.first - path.first().first) / 60_000.0
    }

    internal fun encode9987(c: Coin9987): String = org.json.JSONObject().put("mint", c.mint).put("lane", c.lane).put("setup", c.setup)
        .put("at", c.atMs).put("print", org.json.JSONArray(c.print.v.map { if (it.isFinite()) it else org.json.JSONObject.NULL }))
        .put("chart", c.chart).put("src", c.source).put("pos", c.positionId).put("closed", c.closedAtMs).put("ret", num(c.netPct))
        .put("peak", num(c.peakPct)).put("dip", num(c.dipBeforePeakPct)).put("toPeak", num(c.minutesToPeak)).put("exit", c.exit)
        .put("owner", c.ownersExit).toString()
    private fun num(v: Double): Any = if (v.isFinite()) v else org.json.JSONObject.NULL

    internal fun decode9987(line: String): Coin9987? = try {
        val o = org.json.JSONObject(line)
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val p = o.optJSONArray("print")
        val chart = o.optString("chart", "")
        val print = if (p != null && p.length() == FACTS_9987) Print9987(DoubleArray(FACTS_9987) { if (p.isNull(it)) Double.NaN else p.optDouble(it, Double.NaN) })
            else print9987(chart)
        Coin9987(o.getString("mint"), o.optString("lane", ""), o.optString("setup", ""), o.optLong("at", 0L), print, chart,
            o.optString("src", ""), o.optString("pos", ""), o.optLong("closed", 0L), d("ret"), d("peak"), d("dip"), d("toPeak"),
            o.optString("exit", ""), o.optBoolean("owner", false))
    } catch (_: Throwable) { null }

    /** Pure: a seed line of the saved reports' closes ([SEED_ASSET_9987]). */
    internal fun seedLine9987(line: String): Coin9987? = try {
        val o = org.json.JSONObject(line)
        val chart = o.optString("chart", "")
        Coin9987(o.getString("mint"), o.optString("lane", ""), o.optString("setup", ""), o.optLong("at", 0L), print9987(chart), chart,
            o.optString("src", "SEED_REPORT"), closedAtMs = o.optLong("closed", 0L), netPct = o.optDouble("ret", Double.NaN),
            exit = o.optString("exit", ""), ownersExit = o.optString("exit", "").uppercase().startsWith("MANUAL"))
    } catch (_: Throwable) { null }

    /** Pure: one of the case book's own lines (5.0.9794 to 9986) as a coin: its five facts, its close. */
    internal fun oldBookLine9987(line: String): Coin9987? = try {
        val o = org.json.JSONObject(line)
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        Coin9987(o.getString("mint"), o.optString("lane", ""), o.optString("setup", ""), o.optLong("at", 0L),
            print9987("", d("age"), d("buyers"), d("net"), d("share"), d("mins")), "", "CASE_BOOK_9794", o.optString("pos", ""),
            o.optLong("closed", 0L), d("ret"), d("peak"), d("dip"))
    } catch (_: Throwable) { null }

    /** Pure: each mint's BUY legs (call time, chart read) from the phone's execution trace lines. */
    internal fun buyCharts9987(lines: Sequence<String>): Map<String, List<Pair<Long, String>>> {
        val out = HashMap<String, MutableList<Pair<Long, String>>>()
        for (l in lines) try {
            val o = org.json.JSONObject(l)
            if (o.optString("side") != "BUY") continue
            val chart = o.optString("chart9607", "")
            if (chart.isBlank()) continue
            out.getOrPut(o.getString("mint")) { ArrayList() }.add(o.optLong("callMs", 0L) to chart)
        } catch (_: Throwable) {}
        return out
    }

    /** Pure: the chart read of the buy leg that opened a position closed at [closedAtMs] after [heldMs]: the last leg before the entry plus a minute. */
    internal fun chartFor9987(legs: List<Pair<Long, String>>?, closedAtMs: Long, heldMs: Long): String {
        if (legs.isNullOrEmpty()) return ""
        val entry = if (heldMs > 0L) closedAtMs - heldMs else closedAtMs
        return legs.filter { it.first <= entry + 60_000L && closedAtMs - it.first <= BUY_TO_CLOSE_MS_9987 }.maxByOrNull { it.first }?.second.orEmpty()
    }

    // ── the memory ──

    private val coins = java.util.Collections.synchronizedList(ArrayList<Coin9987>())
    @Volatile private var loaded = false
    @Volatile private var refreshedAtMs = 0L
    @Volatile private var pack: Pack9987 = Pack9987(emptyList(), DoubleArray(0))
    private val plans = java.util.concurrent.ConcurrentHashMap<String, Plan9987>()
    private val decided = AtomicLong(); private val refused = AtomicLong(); private val sizedUp = AtomicLong(); private val rankedUp = AtomicLong()
    private val closedIn = AtomicLong(); private val served = AtomicLong()
    @Volatile private var mismatch = 0L
    @Volatile private var last = "-"
    @Volatile private var seeded = "-"
    private const val CHECK_EVERY_9987 = 16

    private fun dir(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir } catch (_: Throwable) { null }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val d = dir()
            if (d != null) try {
                File(d, FILE_9987).takeIf { it.exists() }?.useLines { lines ->
                    val byKey = LinkedHashMap<String, Coin9987>()   // a later line (the close) replaces its buy
                    lines.forEach { l -> decode9987(l)?.let { c -> byKey["${c.mint}|${c.lane}|${c.atMs}"] = c } }
                    coins.addAll(byKey.values.toList().takeLast(MAX_COINS_9987))
                }
                if (!File(d, SEEDED_9987).exists()) { seed9987(d); File(d, SEEDED_9987).writeText(seeded) }
            } catch (_: Throwable) {}
            repack()
            loaded = true
        }
        try { ChainBackfill9991.start9991() } catch (_: Throwable) {}   // V5.0.9991 (R411) — every past trade from the wallet's own history
    }

    /** Once: the saved reports' closes, the case book's own file and the phone's journal of closes joined to their buy reads. */
    private fun seed9987(d: File) {
        val have = synchronized(coins) { coins.mapTo(HashSet()) { "${it.mint}|${it.closedAtMs / 60_000L}" } }
        val add = ArrayList<Coin9987>()
        val at = HashMap<String, Int>()
        // One row a close: the first source wins, and a later source with a chart read gives a row that had none its fingerprint.
        fun take(c: Coin9987?) {
            if (c == null || !c.closed) return
            val k = "${c.mint}|${c.closedAtMs / 60_000L}"
            val i = at[k]
            if (i != null) { if (add[i].chart.isBlank() && c.chart.isNotBlank()) add[i] = add[i].copy(print = c.print, chart = c.chart) ; return }
            if (!have.add(k)) return
            at[k] = add.size; add += c
        }
        var fromJournal = 0; var fromBook = 0; var fromReports = 0
        try {
            val charts = File(d, EXEC_TRACE_9987).takeIf { it.exists() }?.useLines { buyCharts9987(it) }.orEmpty()
            for (mode in listOf("live", "paper")) for (e in CanonicalFinalizedTradeBus6464.reportTerminalCensus9330(mode)) {
                if (!e.realizedReturnPct.isFinite()) continue
                val chart = if (mode == "live") chartFor9987(charts[e.mint], e.atMs, e.holdingTimeMs) else ""
                val owners = try { ManualTrade9727.ownersTrade9727(e.exitReason, e.entrySource) } catch (_: Throwable) { false }
                val before = add.size
                take(Coin9987(e.mint, e.lane.trim().uppercase(), e.entrySetup, if (e.holdingTimeMs > 0L) e.atMs - e.holdingTimeMs else e.atMs,
                    print9987(chart), chart, if (mode == "live") "JOURNAL" else "PAPER", e.positionId, e.atMs, e.realizedReturnPct,
                    e.mfePct, exit = e.exitReason, ownersExit = owners))
                if (add.size > before) fromJournal++
            }
        } catch (_: Throwable) {}
        try { File(d, OLD_BOOK_9987).takeIf { it.exists() }?.useLines { ls -> ls.forEach { l -> val n = add.size; take(oldBookLine9987(l)); if (add.size > n) fromBook++ } } } catch (_: Throwable) {}
        try {
            com.lifecyclebot.AATEApp.appContextOrNull()?.assets?.open(SEED_ASSET_9987)?.bufferedReader()?.useLines { ls ->
                ls.forEach { l -> val n = add.size; take(seedLine9987(l)); if (add.size > n) fromReports++ }
            }
        } catch (_: Throwable) {}
        synchronized(coins) { coins.addAll(add) }
        try { File(d, FILE_9987).appendText(add.joinToString("") { encode9987(it) + "\n" }) } catch (_: Throwable) {}
        seeded = "journal=$fromJournal caseBook=$fromBook reports=$fromReports"
    }

    private fun repack() { pack = pack9987(synchronized(coins) { coins.toList() }) }

    private fun append(c: Coin9987) { try { dir()?.let { File(it, FILE_9987).appendText(encode9987(c) + "\n") } } catch (_: Throwable) {}
    }

    /** The coin's own facts now (each read is in memory; nothing waits). */
    internal fun printNow9987(ts: TokenState, nowMs: Long): Print9987 {
        val chart = try { ChartDirection9607.lastCompact9607(ts.mint, nowMs) } catch (_: Throwable) { "" }
        val v = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(ts.mint, nowMs) } catch (_: Throwable) { null }
        val age = try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.takeIf { it >= 0L }?.let { it / 60_000.0 } } catch (_: Throwable) { null }
        val mins = try { TradeTape8100.prints8128(ts.mint, nowMs, 600_000L).map { (nowMs - it.atMs) / 60_000L }.distinct().size.toDouble() } catch (_: Throwable) { Double.NaN }
        return print9987(chart, age ?: Double.NaN, v?.distinctBuyers60s?.toDouble() ?: Double.NaN, v?.netSol60s ?: Double.NaN,
            v?.buySharePct ?: Double.NaN, mins, ts.lastMcap, ts.topHolderPct ?: Double.NaN)
    }

    /** Join the closes the canonical bus has finalised to their buys, then repack; at most once a minute, never in a decision. */
    private fun refresh(nowMs: Long) {
        refreshedAtMs = nowMs
        val open = synchronized(coins) { coins.filter { !it.closed && it.source == "LIVE" && nowMs - it.atMs in 0L..BUY_TO_CLOSE_MS_9987 } }
        if (open.isNotEmpty()) {
            val closes = try { CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live", open.minOf { it.atMs }) } catch (_: Throwable) { emptyList() }
            for (c in open) {
                val env = closes.filter { it.mint == c.mint && it.lane.equals(c.lane, true) && it.atMs >= c.atMs && it.atMs - c.atMs <= BUY_TO_CLOSE_MS_9987 && it.realizedReturnPct.isFinite() }
                    .minByOrNull { it.atMs } ?: continue
                if (synchronized(coins) { coins.any { it.positionId == env.positionId && it.closed } }) continue
                val (dip, toPeak) = hold9987(try { PositionExcursion8082.points9441(env.positionId) } catch (_: Throwable) { emptyList() })
                val owners = try { ManualTrade9727.ownersTrade9727(env.exitReason, env.entrySource) } catch (_: Throwable) { false }
                val done = c.copy(positionId = env.positionId, closedAtMs = env.atMs, netPct = env.realizedReturnPct, peakPct = env.mfePct,
                    dipBeforePeakPct = dip, minutesToPeak = toPeak, exit = env.exitReason, ownersExit = owners)
                synchronized(coins) { val i = coins.indexOf(c); if (i >= 0) coins[i] = done }
                append(done); closedIn.incrementAndGet()
                BuyTape9805.saveClose(c.mint, c.lane, c.setup, env.positionId, c.atMs, env.atMs, env.realizedReturnPct, env.mfePct)
            }
        }
        repack()
    }

    private val behind = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "winnermemory9987").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val queued = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun upkeepBehind(nowMs: Long) {
        if (nowMs - refreshedAtMs in 0L until REFRESH_MS_9987) return
        refreshedAtMs = nowMs
        if (!queued.compareAndSet(false, true)) return
        try { behind.execute { try { refresh(nowMs) } catch (_: Throwable) {} finally { queued.set(false) } } } catch (_: Throwable) { queued.set(false) }
    }

    /** The verdict from native/aate_core; every [CHECK_EVERY_9987]th is checked against [match9987] and one difference keeps the Kotlin. */
    private fun matchNow(p: Pack9987, q: DoubleArray, key: Double, nowMs: Long): IntArray {
        if (p.coins.isEmpty()) return intArrayOf(0, -1, -1)
        if (mismatch == 0L && NativeCore9765.loaded()) {
            val out = IntArray(3)
            val rc = try { NativeCore9765.winnerMatch(q, key, p.rows, p.coins.size, nowMs.toDouble(), out) } catch (_: Throwable) { -1 }
            if (rc == 0) {
                if (served.incrementAndGet() % CHECK_EVERY_9987 != 0L) return out
                val k = match9987(p, q, key, nowMs)
                if (!k.contentEquals(out)) mismatch++
                return k
            }
        }
        return match9987(p, q, key, nowMs)
    }

    /** Native parity in tests: the verdict memory.rs gives for [q], or null when the library is not loaded. */
    internal fun nativeMatch9987(p: Pack9987, q: DoubleArray, key: Double, nowMs: Long): IntArray? {
        if (!NativeCore9765.loaded()) return null
        val out = IntArray(3)
        val rc = try { NativeCore9765.winnerMatch(q, key, p.rows, p.coins.size, nowMs.toDouble(), out) } catch (_: Throwable) { -1 }
        return if (rc == 0) out else null
    }

    /** The final gate's one call for a LIVE buy, after its probation and watchlist: records the buy and answers coin by coin. */
    fun decide(ts: TokenState, lane: String, setup: String?, nowMs: Long = System.currentTimeMillis()): Decision9987 {
        try { StageTrail9806.noteBuy(ts.mint, lane, setup, nowMs) } catch (_: Throwable) {}   // V5.0.9806 (R267) — the stage at the buy
        ensureLoaded(); upkeepBehind(nowMs)
        val print = printNow9987(ts, nowMs)
        val p = pack
        val d = decision9987(p, matchNow(p, print.v, key9987(ts.mint), nowMs))
        decided.incrementAndGet()
        when (d.verdict) { Verdict9987.REFUSE -> refused; Verdict9987.SIZE_UP -> sizedUp; Verdict9987.RANK_UP -> rankedUp; Verdict9987.BUY -> null }?.incrementAndGet()
        last = ts.mint.take(8) + " " + d.verdict.name + (if (d.reason.isBlank()) "" else " " + d.reason)
        if (d.refuse) return d
        val l = lane.trim().uppercase()
        val s = com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(setup).ifBlank { "UNKNOWN" }
        val chart = try { ChartDirection9607.lastCompact9607(ts.mint, nowMs) } catch (_: Throwable) { "" }
        val c = Coin9987(ts.mint, l, s, nowMs, print, chart, "LIVE")
        // A buy asked again (a retried ticket) keeps its first fingerprint: one row a buy.
        val fresh = synchronized(coins) {
            val again = coins.any { !it.closed && it.mint == c.mint && it.lane == c.lane && nowMs - it.atMs in 0L until REASK_MS_9987 }
            if (!again) { coins.add(c); while (coins.size > MAX_COINS_9987) coins.removeAt(0) }
            !again
        }
        if (fresh) { append(c); BuyTape9805.noteBuy(ts.mint, nowMs) }   // V5.0.9805 (R266) — its tape is kept to the close
        val winners = d.named.filter { it.netPct > 0.0 }
        if (winners.isNotEmpty()) plans[ts.mint] = Plan9987(ts.mint, winners.map { it.name },
            winners.mapNotNull { it.peakPct.takeIf(Double::isFinite) }.minOrNull() ?: Double.NaN,
            winners.mapNotNull { it.dipBeforePeakPct.takeIf(Double::isFinite) }.minOrNull() ?: Double.NaN,
            winners.mapNotNull { it.minutesToPeak.takeIf(Double::isFinite) }.minOrNull() ?: Double.NaN)
        else plans.remove(ts.mint)
        return d
    }

    /**
     * V5.0.9989 (R410) — order only: where a watched coin's look-alikes put it in the watchlist's queue. One winning look-alike
     * adds [RANK_POINTS_9989], two add twice that, two losing look-alikes take [RANK_POINTS_9989] off; nothing is refused or
     * skipped here, and a coin's probation and every door still read it. Answered from the packed memory, at most once per
     * [RANK_TTL_MS_9989] a coin, and never before the memory has loaded (the first LIVE buy loads it).
     */
    internal const val RANK_POINTS_9989 = 30.0
    private const val RANK_TTL_MS_9989 = 30_000L
    private val ranks9989 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Double>>()

    /** Pure: the queue points of a match verdict. */
    internal fun points9989(verdict: Int): Double = when (verdict) { 2 -> 2.0 * RANK_POINTS_9989; 1 -> RANK_POINTS_9989; 3 -> -RANK_POINTS_9989; else -> 0.0 }

    fun rank9989(ts: TokenState?, nowMs: Long = System.currentTimeMillis()): Double {
        if (ts == null || !loaded) return 0.0
        ranks9989[ts.mint]?.let { (at, pts) -> if (nowMs - at in 0L until RANK_TTL_MS_9989) return pts }
        val p = pack
        val pts = if (p.coins.isEmpty()) 0.0 else points9989(matchNow(p, printNow9987(ts, nowMs).v, key9987(ts.mint), nowMs)[0])
        if (ranks9989.size > 4_096) ranks9989.clear()
        ranks9989[ts.mint] = nowMs to pts
        return pts
    }

    /**
     * V5.0.9991 (R411) — one position read from the wallet's own chain history (ChainBackfill9991), or (V5.0.9992, R412) the
     * phone's journal: added when the memory holds no close of that coin within [SAME_CLOSE_MS_9991] of it; otherwise the held row
     * takes the facts it had not read ([merged9992]). True when kept.
     */
    private const val SAME_CLOSE_MS_9991 = 10L * 60_000L
    internal fun addChain9991(c: Coin9987): Boolean {
        if (!c.closed) return false
        ensureLoaded()
        val kept = synchronized(coins) {
            val i = coins.indexOfFirst { it.mint == c.mint && it.closed && kotlin.math.abs(it.closedAtMs - c.closedAtMs) <= SAME_CLOSE_MS_9991 }
            when {
                i < 0 -> { coins.add(c); c }
                else -> merged9992(coins[i], c)?.also { coins[i] = it }
            }
        } ?: return false
        append(kept); repack()
        return true
    }

    /**
     * Pure (V5.0.9992): a held close and the same close read again elsewhere: the held row keeps everything it read and takes each
     * fact it had not (its chart read when it had none, its market cap, its age); null when the second read adds nothing.
     */
    internal fun merged9992(held: Coin9987, other: Coin9987): Coin9987? {
        val v = held.print.v.copyOf()
        var changed = false
        if (held.chart.isBlank() && other.chart.isNotBlank()) { other.print.v.copyInto(v); changed = true }
        for (k in v.indices) if (!v[k].isFinite() && other.print.v[k].isFinite()) { v[k] = other.print.v[k]; changed = true }
        val chart = if (held.chart.isBlank()) other.chart else held.chart
        val src = if (other.source.contains("OWNER_LIST") && !held.source.contains("OWNER_LIST")) { changed = true; held.source + "+OWNER_LIST" } else held.source
        return if (changed) held.copy(print = Print9987(v), chart = chart, source = src) else null
    }

    /** The exits' hand-off: what the winners this coin was bought on did in their holds (null when it matched none). */
    fun plan9987(mint: String): Plan9987? = plans[mint]

    /** Every coin the memory holds, newest close first (the report and the owner's register). */
    fun coins9987(): List<Coin9987> { ensureLoaded(); return synchronized(coins) { coins.toList() }.sortedByDescending { it.closedAtMs } }

    fun line9987(): String {
        ensureLoaded()
        val snap = synchronized(coins) { coins.toList() }
        val closed = snap.filter { it.closed }
        val won = closed.filter { it.netPct > 0.0 && !it.paper }.sortedByDescending { it.netPct }
        return "winnerMemory9987{coins=${snap.size} closedLive=${closed.count { !it.paper }} paper=${closed.count { it.paper }} " +
            "winners=${won.size} withPrint=${closed.count { c -> c.print.v.any { it.isFinite() } }} seeded=[$seeded] decided=${decided.get()} " +
            "refused=${refused.get()} sizedUp=${sizedUp.get()} rankedUp=${rankedUp.get()} joined=${closedIn.get()} rust=${served.get()}/$mismatch " +
            "last=[$last] top=[${won.take(8).joinToString(",") { it.name }}]} " + ChainBackfill9991.line9991()
    }

    // ── V5.0.10008 (R415) — the CORE lane's bar for a young coin at its top, learned from its own closes. Owner, 1 Jan, "build
    //    bith": the bar starts at [CORE_BAR_START_10008] SOL bought in the coin's flow minute and moves with every LIVE CORE close
    //    of a coin under 10 minutes old bought at 0.95+ of its own high: it sits halfway between the least-bought winner and the
    //    most-bought loser under it, and never above the least-bought winner (a recorded winner is never held by it). ──
    internal const val CORE_BAR_START_10008 = 8.0

    /** Pure: the bar from (SOL bought in the flow minute, won) of each such close. */
    internal fun learnedBar10008(samples: List<Pair<Double, Boolean>>, start: Double = CORE_BAR_START_10008): Double {
        val won = samples.filter { it.second && it.first.isFinite() }.map { it.first }
        if (won.isEmpty()) return start
        val least = won.min()
        val under = samples.filter { !it.second && it.first.isFinite() && it.first < least }.map { it.first }
        val bar = if (under.isEmpty()) minOf(start, least) else (under.max() + least) / 2.0
        return bar.coerceIn(1.0, 20.0)
    }

    /** Pure: the (SOL bought, won) of each LIVE CORE close bought under 10 minutes old at 0.95+ of its own high. */
    internal fun coreSamples10008(all: List<Coin9987>): List<Pair<Double, Boolean>> = all.mapNotNull { c ->
        if (!c.closed || c.paper || !c.lane.equals("CORE", ignoreCase = true)) return@mapNotNull null
        val v = c.print.v
        val age = Math.expm1(v[7]); val high = v[2]; val bought = Math.expm1(v[4])
        if (age.isFinite() && age >= 0.0 && age < 10.0 && high.isFinite() && high >= -0.5 && bought.isFinite()) bought to (c.netPct > 0.0) else null
    }

    @Volatile private var bar10008: Pair<Long, Double> = 0L to CORE_BAR_START_10008

    /** The learned bar now (recomputed at most once a minute, only from a loaded memory). */
    fun coreBar10008(nowMs: Long = System.currentTimeMillis()): Double {
        val held = bar10008
        if (nowMs - held.first in 0L until 60_000L) return held.second
        val bar = if (loaded) learnedBar10008(coreSamples10008(synchronized(coins) { coins.toList() })) else CORE_BAR_START_10008
        bar10008 = nowMs to bar
        return bar
    }

    // ── V5.0.10016 (R419) — the minimum buying at a coin's top is per coin. Owner, 1 Jan 19:00: "shouldn't it be fluid per coin".
    //    The 5 SOL he set is the most it ever asks. A coin whose size has live winners bought on less is held to the least of
    //    those instead, so a buy like a recorded winner of its size is never held. Size is the market cap at the buy; "its size"
    //    is from half to twice it. No winner of that size on record, or no cap read: 5 SOL. ──
    internal const val SIZE_BAND_10016 = 2.0
    private const val SAME_BUY_MS_10016 = 600_000L

    /** Pure: (market cap at the buy in $, SOL bought in its flow window) of each live winner that has both. */
    internal fun winnerBuys10016(all: List<Coin9987>): List<Pair<Double, Double>> {
        fun cap(c: Coin9987) = Math.expm1(c.print.v[12]) * 1_000.0
        val sized = all.filter { !it.paper && cap(it) > 0.0 }.groupBy { it.mint }
        return all.mapNotNull { c ->
            if (!c.closed || c.paper || !(c.netPct > 0.0)) return@mapNotNull null
            val bought = Math.expm1(c.print.v[4])
            if (!(bought > 0.0)) return@mapNotNull null
            // The journal's row may hold the cap and the saved report's row the wave, for the same buy.
            val capUsd = cap(c).takeIf { it > 0.0 }
                ?: sized[c.mint]?.firstOrNull { kotlin.math.abs(it.atMs - c.atMs) <= SAME_BUY_MS_10016 }?.let { cap(it) }
            if (capUsd == null) null else capUsd to bought
        }
    }

    /** Pure: the SOL a coin of [mcapUsd] must show at its top: [ceiling], or less where a winner of its size had less. */
    internal fun sizeBar10016(winners: List<Pair<Double, Double>>, mcapUsd: Double, ceiling: Double): Double {
        if (!(mcapUsd > 0.0)) return ceiling
        val least = winners.filter { it.first >= mcapUsd / SIZE_BAND_10016 && it.first <= mcapUsd * SIZE_BAND_10016 }
            .minOfOrNull { it.second } ?: return ceiling
        return minOf(ceiling, least * (1.0 - 1e-9))
    }

    @Volatile private var winners10016: Pair<Long, List<Pair<Double, Double>>> = 0L to emptyList()

    /** The bar for a coin of [mcapUsd] now (winners re-read at most once a minute, only from a loaded memory). */
    fun topBar10016(mcapUsd: Double, ceiling: Double, nowMs: Long = System.currentTimeMillis()): Double {
        var held = winners10016
        if (loaded && nowMs - held.first !in 0L until 60_000L) {
            held = nowMs to winnerBuys10016(synchronized(coins) { coins.toList() })
            winners10016 = held
        }
        return sizeBar10016(held.second, mcapUsd, ceiling)
    }

    // ── V5.0.10012 (R416) — the SHITCOIN lane's wait on a new coin, learned from its own closes. Owner, 1 Jan: "the wait is what
    //    is making us money!!!!", answering whether SHITCOIN waits until a coin is 90 seconds old. The wait starts at
    //    [SHIT_WAIT_START_S_10012] s of the coin's life and moves with every LIVE SHITCOIN close whose age at the buy was read: it sits
    //    halfway between the youngest winner and the oldest loser younger than it, and never past the youngest winner (a recorded
    //    winner is never held by it), 30 s to 300 s. ──
    internal const val SHIT_WAIT_START_S_10012 = 90.0

    /** Pure: the wait in seconds from (age at the buy in seconds, won) of each LIVE SHITCOIN close. */
    internal fun learnedWait10012(samples: List<Pair<Double, Boolean>>, start: Double = SHIT_WAIT_START_S_10012): Double {
        val won = samples.filter { it.second && it.first.isFinite() }.map { it.first }
        if (won.isEmpty()) return start.coerceIn(30.0, 300.0)
        val youngest = won.min()
        val before = samples.filter { !it.second && it.first.isFinite() && it.first < youngest }.map { it.first }
        val wait = if (before.isEmpty()) minOf(start, youngest) else (before.max() + youngest) / 2.0
        return wait.coerceIn(30.0, 300.0)
    }

    /** Pure: (age at the buy in seconds, won) of each LIVE SHITCOIN close whose age was read. */
    internal fun shitSamples10012(all: List<Coin9987>): List<Pair<Double, Boolean>> = all.mapNotNull { c ->
        if (!c.closed || c.paper || !c.lane.equals("SHITCOIN", ignoreCase = true)) return@mapNotNull null
        val ageMin = Math.expm1(c.print.v[7])
        if (ageMin.isFinite() && ageMin >= 0.0) ageMin * 60.0 to (c.netPct > 0.0) else null
    }

    @Volatile private var wait10012: Pair<Long, Double> = 0L to SHIT_WAIT_START_S_10012

    /** The learned wait now, in seconds (recomputed at most once a minute, only from a loaded memory). */
    fun shitWait10012(nowMs: Long = System.currentTimeMillis()): Double {
        val held = wait10012
        if (nowMs - held.first in 0L until 60_000L) return held.second
        val w = if (loaded) learnedWait10012(shitSamples10012(synchronized(coins) { coins.toList() })) else SHIT_WAIT_START_S_10012
        wait10012 = nowMs to w
        return w
    }

    internal fun resetForTest9987() { winners10016 = 0L to emptyList(); coins.clear(); loaded = true; bar10008 = 0L to CORE_BAR_START_10008; wait10012 = 0L to SHIT_WAIT_START_S_10012; refreshedAtMs = 0L; pack = Pack9987(emptyList(), DoubleArray(0)); plans.clear(); ranks9989.clear(); last = "-" }
    internal fun addForTest9987(c: Coin9987) { coins.add(c); repack() }
}
