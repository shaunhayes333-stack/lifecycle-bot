package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9076 §EVERY_DECIDED_COIN_IS_WATCHED_ON_CHAIN_TO_ITS_LAST_HORIZON — the 29 Nov spec, Issue 2: only 43 % of decided
 * coins had a witnessed one-hour path (SHITCOIN 40 %, EXPRESS 48 %, TREASURY 5 %, CASHGEN 2 %); the rest were labelled
 * from one Jupiter or DexScreener lookup at the horizon (JUP_8884 100,584 rows, DEX_9015 20,409) or not priced at all
 * (NO_PRICE_JUP_8884 25,385), because a coin that leaves the watchlist loses its marks and the 4 h / 24 h follow samples
 * every 15 minutes. Every learner trained on that mix.
 *
 * Now every coin a meme lane decides on is followed on chain until 24 h after its last decision: its pump.fun curve
 * account (ParallelMarkFanout7088.curvePrices7392, one keyless-first getMultipleAccounts of up to 40 curves, 49-byte
 * slices) or its pool's vaults (OnChainDepth8038.requestMints8543, batched up to 100 accounts a call), every
 * [cadenceMs9076] (30 s in the coin's first hour of follow, 60 s to 4 h, 10 min after). A price the tape or another read
 * already made fresh is taken for free, so only quiet coins cost a call. When a research row would be filed sampled or
 * unpriced ([upgrade9076], in the trading process's row sink), its horizon is read from this path instead — entry, close,
 * peak, low, the low before the peak and when it came — and the row is filed WITNESSED with reason VAULT_9076, provided
 * the path has a point within a minute of the decision, one at the horizon and no gap longer than three cadences. The
 * call budget is fixed per tick: when more coins are due than it covers, the oldest-read go first and the cadence
 * widens before any coin is dropped; the line reports calls per minute and every rejected path by its cause.
 * Measurement only: nothing here decides a trade.
 */
object VaultFollow9076 {
    internal const val HOLD_MS_9076 = 24L * 3_600_000L
    internal const val MAX_FOLLOWS_9076 = 4_000
    internal const val MAX_POINTS_9076 = 450
    private const val TICK_MS_9076 = 10_000L
    private const val CURVE_BATCH_9076 = 40
    private const val CURVE_CALLS_PER_TICK_9076 = 6
    private const val POOL_ASKS_PER_TICK_9076 = 200
    internal const val ENTRY_WINDOW_MS_9076 = 60_000L
    internal const val PREFIX_9076 = "VAULT_9076:"
    private val BASE58_9076 = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
    private val SAMPLED_PREFIXES_9076 = listOf("JUP_8884:", "DEX_9015:", "NO_PRICE_JUP_8884:", "CHAIN_8993:", "LOSTMARK8983/")

    /** Pure: how often a coin followed for [ageMs] is read. */
    internal fun cadenceMs9076(ageMs: Long): Long = when {
        ageMs < 3_600_000L -> 30_000L
        ageMs < 4L * 3_600_000L -> 60_000L
        else -> 10L * 60_000L
    }

    /** Pure: the longest gap a witnessed path may have at [ageMs] into the follow: three cadences. */
    internal fun gapAllowedMs9076(ageMs: Long): Long = 3L * cadenceMs9076(ageMs)

    /** One coin's chain path: seconds since [firstMs] and USD price, oldest first. */
    internal class Series9076(val firstMs: Long) {
        var t = IntArray(32); var p = FloatArray(32); var n = 0
        @Volatile var untilMs = firstMs + HOLD_MS_9076
        @Volatile var lastPointMs = 0L
        @Volatile var lastAskMs = 0L
        /** V5.0.9515 — the latest decision on the coin (the cadence runs from it, not from the first decision). */
        @Volatile var lastDecisionMs9515 = firstMs
        @Synchronized fun add(atMs: Long, usd: Double): Boolean {
            if (!(usd.isFinite() && usd > 0.0) || atMs < firstMs) return false
            val s = ((atMs - firstMs) / 1000L).toInt()
            if (n > 0 && s <= t[n - 1]) return false
            if (n == MAX_POINTS_9076) {   // full: keep the first hour whole, thin the rest by dropping every other later point
                var w = 0
                for (i in 0 until n) if (t[i] < 3_600 || i % 2 == 0) { t[w] = t[i]; p[w] = p[i]; w++ }
                n = w
                if (n == MAX_POINTS_9076) return false
            }
            if (n == t.size) { t = t.copyOf(minOf(MAX_POINTS_9076, n * 2)); p = p.copyOf(t.size) }
            t[n] = s; p[n] = usd.toFloat(); n++
            lastPointMs = atMs
            return true
        }
        @Synchronized fun points(): List<Pair<Long, Double>> = (0 until n).map { firstMs + t[it] * 1000L to p[it].toDouble() }
    }

    /** A horizon's witnessed path, gross % from the chain price at the decision. */
    data class Path9076(val entryUsd: Double, val entryLagS: Long, val closePct: Double, val peakPct: Double, val minPct: Double,
                        val dipBeforePeakPct: Double, val peakAfterMs: Long, val giveback5: Double, val points: Int, val maxGapS: Long)

    /**
     * Pure: the path of [pts] (time, USD) from a decision at [fromMs] to its horizon [toMs], or why there is none
     * (NO_ENTRY: no point within a minute of the decision; NO_CLOSE: none within a gap of the horizon; GAP: a gap longer
     * than three cadences; [firstMs] dates the follow's cadence).
     */
    internal fun path9076(pts: List<Pair<Long, Double>>, firstMs: Long, fromMs: Long, toMs: Long): Pair<Path9076?, String> {
        val entry = pts.firstOrNull { it.first in fromMs..minOf(fromMs + ENTRY_WINDOW_MS_9076, toMs) }
            ?: return null to "NO_ENTRY"
        val span = pts.filter { it.first in entry.first..toMs }
        val close = span.lastOrNull()?.takeIf { toMs - it.first <= gapAllowedMs9076(toMs - firstMs) } ?: return null to "NO_CLOSE"
        var maxGap = 0L
        for (i in 1 until span.size) {
            val g = span[i].first - span[i - 1].first
            if (g > gapAllowedMs9076(span[i - 1].first - firstMs)) return null to "GAP"
            if (g > maxGap) maxGap = g
        }
        fun pct(usd: Double) = (usd / entry.second - 1.0) * 100.0
        var peak = entry; var lowBefore = entry.second; var runLow = entry.second; var low = entry.second
        for (q in span) {
            if (q.second > peak.second) { peak = q; lowBefore = runLow }
            if (q.second < runLow) runLow = q.second
            if (q.second < low) low = q.second
        }
        val five = entry.first + 5L * 60_000L
        val atFive = span.filter { it.first <= five + 30_000L }.minByOrNull { kotlin.math.abs(it.first - five) }
        val peakFive = atFive?.let { end -> span.takeWhile { it.first <= end.first }.maxOfOrNull { it.second } }
        val gb5 = if (atFive != null && peakFive != null) com.lifecyclebot.engine.ExitProfile7955.giveback7955(pct(peakFive), pct(atFive.second)) else Double.NaN
        return Path9076(entry.second, (entry.first - fromMs) / 1000L, pct(close.second), pct(peak.second), pct(low),
            pct(lowBefore), (peak.first - entry.first).coerceAtLeast(0L), gb5, span.size, maxGap / 1000L) to "OK"
    }

    private val follows = ConcurrentHashMap<String, Series9076>()
    private val started = AtomicBoolean(false)
    private val exec by lazy { Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "AATE-vault-follow-9076").apply { isDaemon = true } } }
    private val followed = AtomicLong(0L)
    private val overflow = AtomicLong(0L)
    private val points = AtomicLong(0L)
    private val passive = AtomicLong(0L)
    private val curveCalls = AtomicLong(0L)
    private val curveAnswers = AtomicLong(0L)
    private val poolAsks = AtomicLong(0L)
    private val behind = AtomicLong(0L)
    private val ended = AtomicLong(0L)
    private val upgraded = AtomicLong(0L)
    private val rejected = ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var startedAtMs = 0L

    /** Pure: is [lane] one whose coins are followed (the meme lanes; the crypto desks' assets have no curve or pool here)? */
    internal fun followedLane9076(lane: String): Boolean = !lane.trim().uppercase().startsWith("CRYPTO_")

    /** ForwardReturnLabeler7731.observe: a lane decided on [mint] at [atMs]; follow it to 24 h after this decision. */
    fun follow9076(mint: String, lane: String, atMs: Long) {
        val m = mint.trim()
        if (!followedLane9076(lane) || !BASE58_9076.matches(m)) return
        val s = follows[m] ?: run {
            if (follows.size >= MAX_FOLLOWS_9076 && !makeRoom9076(atMs)) { overflow.incrementAndGet(); return }
            follows.computeIfAbsent(m) { followed.incrementAndGet(); Series9076(atMs) }
        }
        if (atMs + HOLD_MS_9076 > s.untilMs) s.untilMs = atMs + HOLD_MS_9076
        redecided9515(s, atMs)
        ensureStarted9076()
    }

    /** Full: the follow furthest past four hours since its latest decision gives its place (its 4 h read is behind it). */
    private fun makeRoom9076(nowMs: Long): Boolean {
        // V5.0.9515 — measured from the latest decision (was the first): a coin decided a minute ago keeps its follow
        val victim = follows.entries.filter { nowMs - it.value.lastDecisionMs9515 > 4L * 3_600_000L }.minByOrNull { it.value.lastDecisionMs9515 } ?: return false
        return follows.remove(victim.key, victim.value).also { if (it) ended.incrementAndGet() }
    }

    private fun ensureStarted9076() {
        if (!started.compareAndSet(false, true)) return
        startedAtMs = System.currentTimeMillis()
        try {
            exec.execute { try { load9076(System.currentTimeMillis()) } catch (_: Throwable) {} }
            exec.scheduleWithFixedDelay({
                // V5.0.9269 — measurement only: at full cadence while the heap has room (LiveFirst9269), metered for its bytes
                if (com.lifecyclebot.engine.LiveFirst9269.mayRun9269("VAULT_FOLLOW_9076", TICK_MS_9076))
                    try { com.lifecyclebot.engine.AllocMeter9261.meter9263("VAULT_FOLLOW_9076") { tick9076(System.currentTimeMillis()) } } catch (_: Throwable) {}
                try { maybeSave9076(System.currentTimeMillis()) } catch (_: Throwable) {}
            }, TICK_MS_9076, TICK_MS_9076, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { started.set(false) }
    }

    // The follow outlives a restart: every [SAVE_EVERY_MS_9076] the series are written (gzip, whole file then renamed) and
    // read back on the first follow of the next run, so a 4 h or 24 h read is witnessed across the app being restarted.
    private const val FILE_9076 = "vault_follow_9076.bin.gz"
    private const val SAVE_EVERY_MS_9076 = 5L * 60_000L
    @Volatile private var savedAtMs9076 = 0L
    private val loaded9076 = AtomicLong(0L)

    private fun file9076(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9076) } } catch (_: Throwable) { null }

    private fun maybeSave9076(nowMs: Long) {
        if (nowMs - savedAtMs9076 < SAVE_EVERY_MS_9076) return
        savedAtMs9076 = nowMs
        val f = file9076() ?: return
        write9076(f, follows.entries.map { it.key to it.value })
    }

    /** [series] written to [f] (mint, first, until, points). */
    internal fun write9076(f: java.io.File, series: List<Pair<String, Series9076>>) {
        val tmp = java.io.File(f.parentFile, f.name + ".tmp")
        java.io.DataOutputStream(java.util.zip.GZIPOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 64 * 1024))).use { out ->
            out.writeInt(9076); out.writeInt(series.size)
            for ((m, s) in series) synchronized(s) {
                out.writeUTF(m); out.writeLong(s.firstMs); out.writeLong(s.untilMs); out.writeInt(s.n)
                for (i in 0 until s.n) { out.writeInt(s.t[i]); out.writeFloat(s.p[i]) }
            }
        }
        if (!tmp.renameTo(f)) tmp.delete()
    }

    /** Pure-ish: the series in [f] still inside their hold at [nowMs]. */
    internal fun read9076(f: java.io.File, nowMs: Long): List<Pair<String, Series9076>> {
        if (!f.exists()) return emptyList()
        val out = ArrayList<Pair<String, Series9076>>()
        java.io.DataInputStream(java.util.zip.GZIPInputStream(java.io.BufferedInputStream(f.inputStream(), 64 * 1024))).use { inp ->
            if (inp.readInt() != 9076) return emptyList()
            repeat(inp.readInt()) {
                val m = inp.readUTF(); val first = inp.readLong(); val until = inp.readLong(); val n = inp.readInt()
                val s = Series9076(first).also { it.untilMs = until; it.lastDecisionMs9515 = latestDecisionOf9515(first, until) }
                for (i in 0 until n) { val t = inp.readInt(); val p = inp.readFloat(); s.add(first + t * 1000L, p.toDouble()) }
                if (nowMs <= until) out += m to s
            }
        }
        return out
    }

    private fun load9076(nowMs: Long) {
        val f = file9076() ?: return
        for ((m, s) in try { read9076(f, nowMs) } catch (_: Throwable) { emptyList() }) {
            follows.compute(m) { _, current ->
                when {
                    current == null && follows.size >= MAX_FOLLOWS_9076 -> null
                    current == null -> s.also { loaded9076.incrementAndGet() }
                    s.firstMs <= current.firstMs -> {
                        current.points().forEach { (at, usd) -> s.add(at, usd) }
                        s.untilMs = maxOf(s.untilMs, current.untilMs)
                        loaded9076.incrementAndGet()
                        s
                    }
                    else -> current
                }
            }
        }
    }

    private fun solUsd9076(): Double = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }

    /** A price some other read already made fresh inside [maxAgeMs]: the curve (tape or account) or the pool's vaults / state. */
    private fun freshUsd9076(mint: String, nowMs: Long, maxAgeMs: Long): Double {
        val curve = try { CurveReserves7951.priceSolFor7951(mint, nowMs, maxAgeMs) } catch (_: Throwable) { 0.0 }
        val sol = solUsd9076()
        if (curve.isFinite() && curve > 0.0 && sol > 0.0) return curve * sol
        return try { OnChainDepth8038.chainPriceUsd8540(mint, maxAgeMs, nowMs) } catch (_: Throwable) { Double.NaN }
    }

    private fun curveCoin9076(mint: String): Boolean = try {
        com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)
    } catch (_: Throwable) { false }

    internal fun tick9076(nowMs: Long) {
        val due = ArrayList<Pair<String, Series9076>>()
        for ((m, s) in follows) {
            if (nowMs > s.untilMs) { if (follows.remove(m, s)) ended.incrementAndGet(); continue }
            val cadence = cadenceMs9076(nowMs - s.lastDecisionMs9515)   // V5.0.9515 — was nowMs - s.firstMs
            if (nowMs - s.lastPointMs < cadence) continue
            val free = freshUsd9076(m, nowMs, cadence)
            if (free.isFinite() && free > 0.0) { if (s.add(nowMs, free)) { points.incrementAndGet(); passive.incrementAndGet() }; continue }
            if (nowMs - s.lastAskMs >= cadence) due += m to s
        }
        if (due.isEmpty()) return
        due.sortWith(compareBy<Pair<String, Series9076>>({ if (decidedRecently9515(it.second.lastDecisionMs9515, nowMs)) 0 else 1 }, { maxOf(it.second.lastPointMs, it.second.lastAskMs) }))
        val (curve, pool) = due.partition { curveCoin9076(it.first) }
        val curveBudget = CURVE_BATCH_9076 * CURVE_CALLS_PER_TICK_9076
        if (curve.size > curveBudget) behind.addAndGet((curve.size - curveBudget).toLong())
        for (chunk in curve.take(curveBudget).chunked(CURVE_BATCH_9076)) {
            chunk.forEach { it.second.lastAskMs = nowMs }
            curveCalls.incrementAndGet()
            val prices = try { com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(chunk.map { it.first }) } catch (_: Throwable) { emptyMap() }
            val at = System.currentTimeMillis()
            for ((m, s) in chunk) prices[m]?.let { if (s.add(at, it)) { points.incrementAndGet(); curveAnswers.incrementAndGet() } }
        }
        if (pool.size > POOL_ASKS_PER_TICK_9076) behind.addAndGet((pool.size - POOL_ASKS_PER_TICK_9076).toLong())
        val asks = pool.take(POOL_ASKS_PER_TICK_9076)
        if (asks.isNotEmpty()) {
            asks.forEach { it.second.lastAskMs = nowMs }
            poolAsks.addAndGet(asks.size.toLong())
            // the answer lands in OnChainDepth8038's read store; the next tick takes it as a fresh price
            try { OnChainDepth8038.requestMints8543(asks.map { it.first }, cadenceMs9076(0L)) } catch (_: Throwable) {}
        }
    }

    /** Pure: may [reason] be read again from the chain path (a sampled or unpriced read, not a late or refused one)? */
    internal fun upgradable9076(reason: String): Boolean = SAMPLED_PREFIXES_9076.any { reason.startsWith(it) }

    /**
     * ResearchFollow8884.file8993 (the trading process's row sink): [line] refiled from the chain path when it is a sampled
     * or unpriced read and the path witnessed its horizon; null otherwise (the row is filed as it was).
     */
    internal fun upgrade9076(line: String, pathOf: (String) -> Series9076? = { follows[it] }): String? {
        val o = try { JSONObject(line) } catch (_: Throwable) { return null }
        val reason = o.optString("reason")
        if (!upgradable9076(reason)) return null
        val mint = o.optString("mint"); val t = o.optLong("t", 0L); val horizon = o.optLong("horizonMs", 0L)
        if (mint.isBlank() || t <= 0L || horizon <= 0L) return null
        val s = pathOf(mint) ?: run { reject9076("NOT_FOLLOWED"); return null }
        val (p, why) = path9076(s.points(), s.firstMs, t, t + horizon)
        if (p == null) { reject9076(why); return null }
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val cost = d("cost")
        val original = ResearchEvidence9043.originalReason9043(reason)
        val row = ResearchRows8877.line8877(t, horizon, mint, o.optString("lane"), o.optBoolean("admitted"), o.optString("stage"),
            o.optString("setup"), d("pred"), d("v3"), d("mcap"), d("liq"), cost,
            p.closePct - (if (cost.isFinite()) cost else 0.0), p.closePct, p.peakPct, p.peakPct, p.minPct, PREFIX_9076 + original,
            ageMin = d("age"),
            path = ResearchRows8877.pathJson9013(p.dipBeforePeakPct, p.peakAfterMs, p.giveback5),
            precursor9049 = o.optJSONObject("precursor9049")?.toString().orEmpty(),
            runnerPath9049 = o.optJSONObject("runnerPath9049")?.toString().orEmpty())
        upgraded.incrementAndGet()
        return row.dropLast(1) + ",\"vault9076\":{\"n\":${p.points},\"maxGapS\":${p.maxGapS},\"entryLagS\":${p.entryLagS}," +
            "\"was\":" + JSONObject.quote(reason.substringBefore(':').substringBefore('/')) + "}}"
    }

    // ── V5.0.9515 §THE_CADENCE_RUNS_FROM_THE_LATEST_DECISION ──
    // 14 Dec capture: following=4,000 (cap) behind=31,255 rejected{NO_CLOSE=440, NO_ENTRY=195, NOT_FOLLOWED=142, GAP=45}. The
    // cadence ran from the coin's FIRST decision, so a coin decided again hours later was read every 10 min and its new row
    // had no point within 60 s of the decision (NO_ENTRY). It now runs from the latest decision (30 s for an hour after it),
    // and a follow with a decision in the last [RECENT_DECISION_MS_9515] (EdgeTruth9248's entry window: 5 s + 60 s) is read
    // first in the tick's order. Path definitions (entry window, gaps, horizon) are unchanged.
    internal const val RECENT_DECISION_MS_9515 = EdgeTruth9248.ENTRY_DELAY_MS_9248 + ENTRY_WINDOW_MS_9076
    private val refollowed9515 = AtomicLong(0L)

    /** Pure: the latest decision a restored series carries (its hold ends [HOLD_MS_9076] after it), never before [firstMs]. */
    internal fun latestDecisionOf9515(firstMs: Long, untilMs: Long): Long = maxOf(firstMs, untilMs - HOLD_MS_9076)

    /** Pure: was the latest decision inside [RECENT_DECISION_MS_9515] of [nowMs]? */
    internal fun decidedRecently9515(lastDecisionMs: Long, nowMs: Long): Boolean = nowMs - lastDecisionMs in 0L..RECENT_DECISION_MS_9515

    /** Pure: does a decision at [atMs] bring back a cadence that had widened since [priorDecisionMs]? */
    internal fun refollows9515(priorDecisionMs: Long, atMs: Long): Boolean =
        atMs > priorDecisionMs && cadenceMs9076(atMs - priorDecisionMs) > cadenceMs9076(0L)

    private fun redecided9515(s: Series9076, atMs: Long) {
        val prior = s.lastDecisionMs9515
        if (atMs <= prior) return
        if (refollows9515(prior, atMs)) refollowed9515.incrementAndGet()
        s.lastDecisionMs9515 = atMs
    }

    private fun reject9076(why: String) { rejected.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet() }

    private fun perMin9076(n: Long, nowMs: Long): String {
        val up = nowMs - startedAtMs
        return if (startedAtMs > 0L && up >= 60_000L) "%.1f".format(java.util.Locale.US, n * 60_000.0 / up) else "-"
    }

    fun statusLine9076(nowMs: Long = System.currentTimeMillis()): String =
        "vaultFollow9076[following=${follows.size} followed=${followed.get()} restored=${loaded9076.get()} ended=${ended.get()} overflow=${overflow.get()} points=${points.get()} " +
            "free=${passive.get()} curveCalls=${curveCalls.get()} (${perMin9076(curveCalls.get(), nowMs)}/min) curveAnswers=${curveAnswers.get()} " +
            "poolAsks=${poolAsks.get()} (${perMin9076(poolAsks.get(), nowMs)}/min) behind=${behind.get()} rowsWitnessed=${upgraded.get()} " +
            "refollowed9515=${refollowed9515.get()} recentFirst9515=${follows.values.count { decidedRecently9515(it.lastDecisionMs9515, nowMs) }} " +
            "rejected{${rejected.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} " +
            "rule=every meme-lane decision's coin read on chain (curve or vaults) every 30 s / 60 s / 10 min to 24 h; a sampled or unpriced row is refiled from that path when it has a point within 60 s of the decision, one at the horizon and no gap over three cadences]"

    /** LaneGrade9077: [mint]'s chain path (time, USD), oldest first, or null when it is not followed. */
    internal fun points9077(mint: String): List<Pair<Long, Double>>? = follows[mint.trim()]?.points()

    internal fun seriesForTest9076(mint: String, firstMs: Long): Series9076 = Series9076(firstMs).also { follows[mint] = it }
    internal fun resetForTest9076() { follows.clear(); rejected.clear(); upgraded.set(0L); followed.set(0L); overflow.set(0L); refollowed9515.set(0L) }
}
