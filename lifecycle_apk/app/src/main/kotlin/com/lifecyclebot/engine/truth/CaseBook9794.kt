package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9794 §THE_ENGINE_LEARNS_FROM_NAMED_COINS (R257, replaces R254's fixed starting point as the learning) — owner, 28 Dec
 * 2026: "it is meant to be a self improving engine which means wins should increase in volume and size over time and losses
 * should shrink in size and volume. but still maintaining trade volume, wallet growth and self sustaining trading"; to the plan
 * of named-coin learning: "Build 9794". Earlier the same day: "0 averages should have influence. aggregate data and scoring is
 * banned".
 *
 * Every LIVE buy the final gate sizes is written down with what the coin showed at that moment (its setup, lane, launch age,
 * distinct buyers and net SOL in its last 60 s, buy share, minutes traded of its last ten). When that position closes, the
 * case gets how it went (its peak, its realised return, the deepest dip before its peak). A new LIVE buy of the same setup is
 * matched to the [K_9794] earlier cases nearest to it on those facts, and those named coins, never a mean over a lane or a
 * setup, decide three things, each naming the coins in its reason:
 *  - wait: when at least [MIN_CASES_9794] are found and every one was stopped before +[FAILED_PEAK_9794] % (a loss), the buy waits;
 *  - size: a quarter less for each that failed, a quarter back for each that ran past +[RAN_PEAK_9794] %, never above the risk
 *    sizer's safe size and never under the sealed minimum;
 *  - room: the deepest dip a nearest coin survived on its way past +[RAN_PEAK_9794] %, plus [ROOM_MARGIN_9794] points, when no
 *    nearest coin dipped that deep and failed; never above [ROOM_MAX_9794] %. The stake shrinks by the same proportion, so a
 *    wider stop does not risk more SOL than the 15 % stop it widens.
 * The book is kept in the app's files ([FILE_9794]); a restart keeps it.
 */
object CaseBook9794 {
    private const val FILE_9794 = "case_book_9794.jsonl"
    internal const val K_9794 = 3
    internal const val MIN_CASES_9794 = 2
    internal const val FAILED_PEAK_9794 = 5.0
    internal const val RAN_PEAK_9794 = 25.0
    internal const val SIZE_STEP_9794 = 0.25
    internal const val SIZE_FLOOR_9794 = 0.5
    internal const val BASE_STOP_9794 = 15.0
    internal const val ROOM_MARGIN_9794 = 2.0
    internal const val ROOM_MAX_9794 = 25.0
    private const val MAX_CASES_9794 = 3_000
    private const val BUY_TO_CLOSE_MS_9794 = 24L * 3_600_000L
    private const val REFRESH_MS_9794 = 60_000L
    private const val REASK_MS_9794 = 10L * 60_000L

    /** What a coin showed at its buy. NaN is unread. */
    data class Facts(val ageMin: Double, val buyers60s: Double, val netSol60s: Double, val buySharePct: Double, val tradedMinutes: Double)

    /** One written-down buy, and once it closed, how it went. */
    data class Case(
        val mint: String, val lane: String, val setup: String, val atMs: Long, val facts: Facts,
        val positionId: String = "", val closedAtMs: Long = 0L, val peakPct: Double = Double.NaN, val netPct: Double = Double.NaN,
        val dipBeforePeakPct: Double = Double.NaN,
    ) {
        val closed: Boolean get() = closedAtMs > 0L && netPct.isFinite()
        val failed: Boolean get() = closed && netPct < 0.0 && peakPct.isFinite() && peakPct < FAILED_PEAK_9794
        val ran: Boolean get() = closed && peakPct.isFinite() && peakPct >= RAN_PEAK_9794
        val shortMint: String get() = mint.take(8)
    }

    /** The named coins' answer for one buy. */
    data class Decision(val wait: Boolean, val sizeMult: Double, val roomPct: Double, val nearest: List<Case>, val reason: String)

    internal val NONE_9794 = Decision(false, 1.0, Double.NaN, emptyList(), "")

    // ── pure ──

    private fun dim(a: Double, b: Double): Double? = if (a.isFinite() && b.isFinite()) (a - b) * (a - b) else null
    private fun lg(x: Double): Double = if (x.isFinite()) Math.signum(x) * Math.log1p(Math.abs(x)) else Double.NaN

    /** Pure: how far apart two buys stood, on the facts both have; infinite when they share none. */
    internal fun distance9794(a: Facts, b: Facts): Double {
        val parts = listOfNotNull(
            dim(lg(a.ageMin), lg(b.ageMin)), dim(lg(a.buyers60s), lg(b.buyers60s)), dim(lg(a.netSol60s), lg(b.netSol60s)),
            dim(a.buySharePct / 25.0, b.buySharePct / 25.0), dim(a.tradedMinutes / 2.5, b.tradedMinutes / 2.5))
        return if (parts.isEmpty()) Double.POSITIVE_INFINITY else Math.sqrt(parts.sum() / parts.size)
    }

    /** Pure: the [K_9794] closed cases of [setup] nearest to [facts], closed before [nowMs]; nearer first, then newer. */
    internal fun nearest9794(cases: List<Case>, setup: String, facts: Facts, nowMs: Long): List<Case> =
        cases.asSequence().filter { it.closed && it.setup == setup && it.closedAtMs <= nowMs }
            .sortedWith(compareBy<Case> { distance9794(it.facts, facts) }.thenByDescending { it.closedAtMs })
            .take(K_9794).toList()

    /** Pure (V5.0.9811): a buy's facts as [distance9794] compares them, in the order native/aate_core/src/cases.rs reads them. */
    internal fun packed9811(f: Facts): DoubleArray = doubleArrayOf(lg(f.ageMin), lg(f.buyers60s), lg(f.netSol60s), f.buySharePct / 25.0, f.tradedMinutes / 2.5)

    /** The closed cases of one setup, in book order, and their packed rows (five facts then the close time). Built off the loop. */
    internal class Pack9811(val cases: List<Case>, val rows: DoubleArray)

    internal fun pack9811(cases: List<Case>, setup: String): Pack9811 {
        val mine = cases.filter { it.closed && it.setup == setup }
        val rows = DoubleArray(mine.size * 6)
        mine.forEachIndexed { i, c -> packed9811(c.facts).copyInto(rows, i * 6); rows[i * 6 + 5] = c.closedAtMs.toDouble() }
        return Pack9811(mine, rows)
    }

    /**
     * V5.0.9811 (R272) — owner, 28 Dec 2026: "they should just train on the out of trading loop cycle ... trust it the same and flip
     * to rust". The nearest named coins come from native/aate_core (cases.rs) on rows packed off the trading loop; [nearest9794]
     * stays the reference: every [CHECK_EVERY_9811]th answer is compared and one difference puts the Kotlin back for good.
     */
    private const val CHECK_EVERY_9811 = 16
    @Volatile private var packs9811: Map<String, Pack9811> = emptyMap()
    private val served9811 = AtomicLong(0)
    @Volatile private var mismatch9811 = 0L

    internal fun nearestNative9811(pack: Pack9811, facts: Facts, nowMs: Long): List<Case>? {
        if (pack.cases.isEmpty() || !NativeCore9765.loaded()) return null
        val out = IntArray(K_9794)
        val n = try { NativeCore9765.caseNearest(packed9811(facts), pack.rows, pack.cases.size, nowMs.toDouble(), K_9794, out) } catch (_: Throwable) { -1 }
        return if (n < 0) null else (0 until n).map { pack.cases[out[it]] }
    }

    private fun nearestNow9811(s: String, facts: Facts, nowMs: Long): List<Case> {
        val pack = packs9811[s]
        if (mismatch9811 == 0L && pack != null) nearestNative9811(pack, facts, nowMs)?.let { n ->
            if (served9811.incrementAndGet() % CHECK_EVERY_9811 != 0L) return n
            val k = nearest9794(pack.cases, s, facts, nowMs)
            if (k != n) mismatch9811++
            return k
        }
        return synchronized(cases) { nearest9794(cases.toList(), s, facts, nowMs) }
    }

    private fun repack9811() {
        val snap = synchronized(cases) { cases.toList() }
        packs9811 = snap.filter { it.closed }.map { it.setup }.distinct().associateWith { pack9811(snap, it) }
    }

    /** The book's upkeep (joining closes, packing rows) runs on its own thread, never inside a buy decision. */
    private val behind9811 = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "casebook9811").apply { isDaemon = true } }
    private val queued9811 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var packedAtMs9811 = 0L

    private fun upkeepBehind9811(nowMs: Long) {
        if (nowMs - packedAtMs9811 in 0L until REFRESH_MS_9794) return
        packedAtMs9811 = nowMs
        if (!queued9811.compareAndSet(false, true)) return
        try { behind9811.execute { try { refresh(nowMs); repack9811() } catch (_: Throwable) {} finally { queued9811.set(false) } } }
        catch (_: Throwable) { queued9811.set(false) }
    }

    /** Pure: what the nearest named coins decide for a buy. */
    internal fun decide9794(nearest: List<Case>): Decision {
        if (nearest.size < MIN_CASES_9794) return NONE_9794.copy(nearest = nearest, reason = if (nearest.isEmpty()) "" else "CASEBOOK_9794_TOO_FEW")
        val names = nearest.joinToString(",") { "${it.shortMint}${if (it.netPct >= 0) "+" else ""}${"%.1f".format(java.util.Locale.US, it.netPct)}" }
        if (nearest.all { it.failed }) return Decision(true, 0.0, Double.NaN, nearest, "CASEBOOK_9794_NEAREST_STOPPED[$names]")
        val failed = nearest.count { it.failed }; val ran = nearest.count { it.ran }
        val mult = (1.0 - SIZE_STEP_9794 * failed + SIZE_STEP_9794 * ran).coerceIn(SIZE_FLOOR_9794, 1.0)
        val deepest = nearest.filter { it.ran && it.dipBeforePeakPct.isFinite() && it.dipBeforePeakPct < 0.0 }.minOfOrNull { it.dipBeforePeakPct }
        val room = if (deepest == null || nearest.any { !it.ran && it.peakPct.isFinite() && (it.dipBeforePeakPct.takeIf(Double::isFinite) ?: it.netPct) <= deepest }) Double.NaN
            else (-deepest + ROOM_MARGIN_9794).coerceAtMost(ROOM_MAX_9794).takeIf { it > BASE_STOP_9794 } ?: Double.NaN
        return Decision(false, mult, room, nearest, "CASEBOOK_9794 size=${"%.2f".format(java.util.Locale.US, mult)}" +
            (if (room.isFinite()) " room=${"%.1f".format(java.util.Locale.US, room)}" else "") + " [$names]")
    }

    /** Pure: the stake after the decision: its size step, then the proportion a wider room takes, inside [floorSol]..[riskSol]. */
    internal fun sized9794(riskSol: Double, d: Decision, floorSol: Double): Double {
        if (!riskSol.isFinite() || riskSol <= 0.0) return riskSol
        val roomShare = if (d.roomPct.isFinite() && d.roomPct > BASE_STOP_9794) BASE_STOP_9794 / d.roomPct else 1.0
        val want = riskSol * d.sizeMult.coerceIn(0.0, 1.0) * roomShare
        return if (floorSol.isFinite() && floorSol > 0.0) want.coerceIn(minOf(floorSol, riskSol), riskSol) else minOf(want, riskSol)
    }

    /** Pure: the deepest dip before the peak on a hold's path (gross %, by time); NaN without one. */
    internal fun dipBeforePeak9794(path: List<Pair<Long, Float>>): Double {
        if (path.isEmpty()) return Double.NaN
        val peakAt = path.maxByOrNull { it.second }!!.first
        return path.filter { it.first <= peakAt }.minOf { it.second.toDouble() }.coerceAtMost(0.0)
    }

    /** Pure: one run's named wins and losses beside the run before it, and what got worse. Runs are the app sessions in positionId. */
    internal fun runCheck9794(cases: List<Case>): String {
        val closed = cases.filter { it.closed && it.positionId.isNotBlank() }
        val runs = closed.groupBy { it.positionId.split(':').getOrNull(2).orEmpty() }.filterKeys { it.isNotBlank() }
            .values.sortedBy { r -> r.minOf { it.closedAtMs } }
        if (runs.size < 2) return "runCheck9794{runs=${runs.size} needs two}"
        val now = runs.last(); val before = runs[runs.size - 2]
        fun wins(r: List<Case>) = r.filter { it.netPct > 0 }.sortedByDescending { it.netPct }.take(3)
        fun losses(r: List<Case>) = r.filter { it.netPct < 0 }.sortedBy { it.netPct }.take(3)
        fun perHour(r: List<Case>): Double { val span = (r.maxOf { it.closedAtMs } - r.minOf { it.atMs }).coerceAtLeast(60_000L); return r.size * 3_600_000.0 / span }
        fun list(r: List<Case>) = r.joinToString(",") { "${it.shortMint}${"%+.1f".format(java.util.Locale.US, it.netPct)}" }.ifBlank { "-" }
        val flags = mutableListOf<String>()
        val wNow = wins(now).firstOrNull()?.netPct; val wBefore = wins(before).firstOrNull()?.netPct
        if (wBefore != null && (wNow == null || wNow < wBefore)) flags += "TOP_WIN_SMALLER"
        val lNow = losses(now).firstOrNull()?.netPct; val lBefore = losses(before).firstOrNull()?.netPct
        if (lNow != null && (lBefore == null || lNow < lBefore)) flags += "WORST_LOSS_DEEPER"
        if (now.count { it.netPct > 0 } < before.count { it.netPct > 0 }) flags += "FEWER_WINS"
        if (now.count { it.netPct < 0 } > before.count { it.netPct < 0 }) flags += "MORE_LOSSES"
        if (perHour(now) < perHour(before)) flags += "FEWER_TRADES_PER_HOUR"
        return "runCheck9794{now wins=[${list(wins(now))}] losses=[${list(losses(now))}] perHour=${"%.1f".format(java.util.Locale.US, perHour(now))} | " +
            "before wins=[${list(wins(before))}] losses=[${list(losses(before))}] perHour=${"%.1f".format(java.util.Locale.US, perHour(before))} | " +
            "flags=${flags.joinToString(",").ifBlank { "NONE" }}}"
    }

    // ── the book ──

    private val cases = java.util.Collections.synchronizedList(ArrayList<Case>())
    private val roomByMint = ConcurrentHashMap<String, Pair<Long, Double>>()
    @Volatile private var loaded = false
    @Volatile private var refreshedAtMs = 0L
    private val decided = AtomicLong(); private val waited = AtomicLong(); private val shrunk = AtomicLong(); private val roomed = AtomicLong()
    private val closedIn = AtomicLong()

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9794) } } catch (_: Throwable) { null }

    internal fun encode9794(c: Case): String = org.json.JSONObject().put("mint", c.mint).put("lane", c.lane).put("setup", c.setup)
        .put("at", c.atMs).put("age", num(c.facts.ageMin)).put("buyers", num(c.facts.buyers60s)).put("net", num(c.facts.netSol60s))
        .put("share", num(c.facts.buySharePct)).put("mins", num(c.facts.tradedMinutes)).put("pos", c.positionId)
        .put("closed", c.closedAtMs).put("peak", num(c.peakPct)).put("ret", num(c.netPct)).put("dip", num(c.dipBeforePeakPct)).toString()
    private fun num(v: Double): Any = if (v.isFinite()) v else org.json.JSONObject.NULL
    internal fun decode9794(line: String): Case? = try {
        val o = org.json.JSONObject(line)
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        Case(o.getString("mint"), o.getString("lane"), o.getString("setup"), o.getLong("at"),
            Facts(d("age"), d("buyers"), d("net"), d("share"), d("mins")), o.optString("pos", ""), o.optLong("closed", 0L),
            d("peak"), d("ret"), d("dip"))
    } catch (_: Throwable) { null }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                file()?.takeIf { it.exists() }?.useLines { lines ->
                    val byKey = LinkedHashMap<String, Case>()
                    lines.forEach { l -> decode9794(l)?.let { c -> byKey["${c.mint}|${c.lane}|${c.atMs}"] = c } }   // a later line (the close) replaces its buy
                    cases.addAll(byKey.values.toList().takeLast(MAX_CASES_9794))
                }
            } catch (_: Throwable) {}
            loaded = true
        }
    }

    private fun append(c: Case) { try { file()?.appendText(encode9794(c) + "\n") } catch (_: Throwable) {} }

    /** The coin's own facts now (each read is in memory; nothing waits). */
    internal fun factsNow9794(ts: TokenState, nowMs: Long): Facts {
        val v = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(ts.mint, nowMs) } catch (_: Throwable) { null }
        val age = try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.takeIf { it >= 0L }?.let { it / 60_000.0 } } catch (_: Throwable) { null }
        val mins = try { TradeTape8100.prints8128(ts.mint, nowMs, 600_000L).map { (nowMs - it.atMs) / 60_000L }.distinct().size.toDouble() } catch (_: Throwable) { Double.NaN }
        return Facts(age ?: Double.NaN, v?.distinctBuyers60s?.toDouble() ?: Double.NaN, v?.netSol60s ?: Double.NaN,
            v?.buySharePct ?: Double.NaN, mins)
    }

    /** Join the closes the canonical bus has finalised to their written-down buys; at most once a minute. */
    private fun refresh(nowMs: Long) {
        if (nowMs - refreshedAtMs in 0L until REFRESH_MS_9794) return
        refreshedAtMs = nowMs
        val open = synchronized(cases) { cases.filter { !it.closed && nowMs - it.atMs in 0L..BUY_TO_CLOSE_MS_9794 } }
        if (open.isEmpty()) return
        val closes = try { CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live", open.minOf { it.atMs }) } catch (_: Throwable) { return }
        for (c in open) {
            val env = closes.filter { it.mint == c.mint && it.lane.equals(c.lane, true) && it.atMs >= c.atMs && it.atMs - c.atMs <= BUY_TO_CLOSE_MS_9794 }
                .minByOrNull { it.atMs } ?: continue
            if (synchronized(cases) { cases.any { it.positionId == env.positionId && it.closed } }) continue
            val path = try { PositionExcursion8082.points9441(env.positionId) } catch (_: Throwable) { emptyList() }
            val done = c.copy(positionId = env.positionId, closedAtMs = env.atMs, peakPct = env.mfePct, netPct = env.realizedReturnPct,
                dipBeforePeakPct = dipBeforePeak9794(path))
            synchronized(cases) { val i = cases.indexOf(c); if (i >= 0) cases[i] = done }
            append(done); closedIn.incrementAndGet()
            BuyTape9805.saveClose(c.mint, c.lane, c.setup, env.positionId, c.atMs, env.atMs, env.realizedReturnPct, env.mfePct)
        }
    }

    /**
     * The final gate's question for one LIVE buy of [ts] in [lane] on [setup]: the nearest named coins' decision. The buy is
     * written down when it does not wait; its room is kept for the exit of the position it opens.
     */
    fun decide(ts: TokenState, lane: String, setup: String?, nowMs: Long = System.currentTimeMillis()): Decision {
        try { StageTrail9806.noteBuy(ts.mint, lane, setup, nowMs) } catch (_: Throwable) {}   // V5.0.9806 (R267) — the stage at the buy
        val s = com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(setup).ifBlank { return NONE_9794 }
        ensureLoaded(); upkeepBehind9811(nowMs)   // V5.0.9811 (R272) — off the loop; was refresh(nowMs) here
        val facts = factsNow9794(ts, nowMs)
        val near = nearestNow9811(s, facts, nowMs)
        val d = decide9794(near)
        decided.incrementAndGet()
        if (d.wait) { waited.incrementAndGet(); return d }
        if (d.sizeMult < 1.0) shrunk.incrementAndGet()
        if (d.roomPct.isFinite()) { roomed.incrementAndGet(); roomByMint[ts.mint] = nowMs to d.roomPct } else roomByMint.remove(ts.mint)
        val c = Case(ts.mint, lane.trim().uppercase(), s, nowMs, facts)
        // A buy asked again (a retried ticket) keeps its first facts: one case a buy.
        val fresh = synchronized(cases) {
            val again = cases.any { !it.closed && it.mint == c.mint && it.lane == c.lane && nowMs - it.atMs in 0L until REASK_MS_9794 }
            if (!again) { cases.add(c); while (cases.size > MAX_CASES_9794) cases.removeAt(0) }
            !again
        }
        if (fresh) { append(c); BuyTape9805.noteBuy(ts.mint, nowMs) }   // V5.0.9805 (R266) — its tape is kept to the close
        return d
    }

    /** The stop room the nearest coins gave the position of [mint] opened at [entryMs]; NaN for none. */
    fun roomFor(mint: String, entryMs: Long): Double =
        roomByMint[mint]?.takeIf { entryMs - it.first in -60_000L..BUY_TO_CLOSE_MS_9794 }?.second ?: Double.NaN

    fun line9794(): String {
        ensureLoaded()
        val snap = synchronized(cases) { cases.toList() }
        return "caseBook9794{cases=${snap.size} closed=${snap.count { it.closed }} decided=${decided.get()} waited=${waited.get()} " +
            "shrunk=${shrunk.get()} roomed=${roomed.get()} joined=${closedIn.get()} rust9811=${served9811.get()}/${mismatch9811}} " + runCheck9794(snap)
    }

    internal fun resetForTest9794() { cases.clear(); roomByMint.clear(); loaded = true; refreshedAtMs = 0L; packs9811 = emptyMap(); packedAtMs9811 = 0L }
    internal fun addForTest9794(c: Case) { cases.add(c) }
}
