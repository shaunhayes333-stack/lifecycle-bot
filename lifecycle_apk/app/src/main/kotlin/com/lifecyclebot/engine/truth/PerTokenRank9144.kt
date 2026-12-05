package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9144 §EACH_TOKEN_IS_JUDGED_ON_ITSELF — owner, 1 Dec: "stop grading and rating on aggregate scores its meant to be per
 * token"; "if v3 shows better forward trading success then that logic should roll to the top and failing logic go further
 * down the chain or have to re earn priority"; "remove ... things stopping good trades getting thru".
 *
 * Measured on the owner's edge dataset (29 Nov 02:45 - 1 Dec 07:30 UTC, fillable meme decisions). Each token was ranked
 * against its lane's EARLIER decisions only (no look-ahead) on the model forecast and on the V3 score:
 *   top 20 % by blend (mean of the two ranks): 1,884 tokens, runners (>= +50 %) 10.4 %, mean +16.1 %; the rest 2.4 %.
 *     It held in both halves (12.5 / 8.4 %) and in every meme lane (9.1-12.6 % against 1.9-3.1 %).
 *     The scorer order on top-20 % runner rate: blend 10.4 % > V3 9.6 % > model 7.3 %.
 *   top 20 % with a forecast >= 0: 1,019 tokens, 15.9 % runners, 6.1 % >= +100 %, median +1.5 %.
 *     With a forecast < 0: 90 tokens, 1.1 %. The forecast-loss refusals (8537 / 8865 / 9140) stay binding.
 *   The gate wall refused 1,268 of the 1,884 top-20 % tokens (8.0 % runners, mean +15.1 %, and 0.63 % >= +500 % against
 *     0.16 % for those it admitted). It admitted 1,850 bottom-half tokens (2.1-2.7 % runners, median -6 to -13 %, 42-54 %
 *     stopped).
 *
 * Rules, LIVE meme lanes:
 *   - The lane's scorer order (the league) is graded on its own forward labels: the rank IC of the model, V3 and their
 *     blend over the newest [LEAGUE_N_9144] graded labels per lane. The best leads; the others re-earn it. The prior is the
 *     blend until [MIN_LEAGUE_N_9144] labels.
 *   - A token's rank is the percentile of its lead score among its lane's last [WINDOW_9144] decisions.
 *   - STRONG: rank >= [STRONG_PCT_9144] and forecast >= 0. A refusal that rests on an AGGREGATE record ([aggregate9144]:
 *     lane / cell / setup / stage / timing / source / door records, the lane's realised probe, no supported record) does
 *     not stop it. Safety, data, LP / holder / rug proofs, the forecast loss, structural risk, this coin's own big loss,
 *     economics at its size, the kill switch and sizing still bind.
 *   - WEAK: rank < [WEAK_PCT_9144]. An admission is refused ([REFUSE_WEAK_9144]).
 *   - Too few decisions in the window to rank: unchanged.
 * Paper is not changed; paper and live decisions both fill the windows.
 */
object PerTokenRank9144 {
    const val STRONG_PCT_9144 = 0.80
    const val WEAK_PCT_9144 = 0.50
    const val WINDOW_9144 = 1_500
    // V5.0.9158 — 200 was never reached: 5.0.9157 ran 41 min with 13-30 decisions per lane window (unranked=5,799), so no
    //    token was ever judged STRONG. 40 decisions rank a token against its lane's spread; the window still holds 1,500.
    const val MIN_WINDOW_9144 = 40
    const val LEAGUE_N_9144 = 600
    const val MIN_LEAGUE_N_9144 = 200
    const val TRACE_9144 = "perTokenStrong9144"
    const val ADMIT_STRONG_9144 = "PER_TOKEN_STRONG_9144"
    const val REFUSE_WEAK_9144 = "PER_TOKEN_RANK_LOW_9144"
    private const val RECORD_EVERY_MS_9144 = 60_000L   // V5.0.9158 — was 5 min: each coin's own re-decisions fill the window too

    enum class Scorer9144 { BLEND, V3, MODEL, BLEND_AGE }   // V5.0.9152 — + the blend with the coin's age

    /**
     * V5.0.9152 — owner, 1 Dec ("do all of it": the facts that predict runners as per-token terms). On the 29 Nov - 1 Dec edge
     * dataset (fillable meme decisions, earlier-decision ranks, top 20 % with a forecast >= 0) the blend picked 8.5 % runners;
     * the blend averaged with the coin's age band picked 10.7 % (both halves: 9.8 -> 12.8 %, 7.3 -> 8.7 %; >= +100 % 3.5 ->
     * 4.8 %), at the same mean. Market-cap band and buyer crowd added nothing once age was in. Coins 1-3 minutes old ran most
     * (6.4-7.0 % runners), over two hours almost never (0-0.2 %). Pure: the age band's score for a coin [ageMin] minutes old.
     */
    fun ageScore9152(ageMin: Double): Double = when {
        !ageMin.isFinite() || ageMin < 0.3 -> Double.NaN
        ageMin in 0.95..3.3 -> 1.0
        ageMin in 0.3..60.0 -> 0.6
        else -> 0.2
    }
    enum class Verdict9144 { STRONG, MIDDLE, WEAK, UNRANKED }

    /**
     * V5.0.9226 §EACH_COIN_IS_GRADED_AT_ITS_OWN_SIZE — owner, 3 Dec 21:42: "its choked out buying the wrong waves again ... not
     * grading per coin still on averages"; 13:50: "your not considering the differing roles, market caps, token metrics".
     *
     * Measured on the owner's 21:42 files, token by token, the lane's best coins by the per-coin rank (the model's top fifth)
     * split by the coin's own market cap at the decision:
     *   edge research (1 h traded labels), 1 and 2 Dec, CORE / EXPRESS / MANIPULATED / MOONSHOT / SHITCOIN / PROJECT_SNIPER:
     *     under $30k      mean +4 to +59 %, runners (peak >= +50 %) 18-27 %;
     *     $30k-$100k      mean -5 to +23 %, wins 49-86 %;
     *     $100k-$300k     mean -3 to -12 % on every lane-day with 20 or more coins, runners 0-10 %;
     *     $300k and over  mean -2 to -14 % on every such lane-day, runners 0-3 %.
     *   edge dataset (15 min), 1-3 Dec: $100k-$300k -2 to -6 % (one lane-day +2 %, one +1 %, n 16-17), $300k and over -1 to -5 %
     *     (one +1 %), on every lane-day; under $100k mostly positive.
     *   Live buys 18:29-21:13: EXPRESS at $145k, $154k and $171k (-4.8, -15.3, -11.1 %), MOONSHOT at $159k (-4.2 %).
     * So a coin in its lane's top fifth is not a good buy at every size: the same rank wins small and loses large. The league
     * now grades each lane's top fifth per cap band on the lane's own labels. A band whose top fifth is proven losing
     * (n >= [BAND_MIN_N_9226], mean + 2 SE < 0) gives no STRONG verdict and no buy, paper and live alike (paper trades like live).
     * Until a band has [BAND_MIN_N_9226] graded top-fifth coins of its own, the measurement above is its prior: $100k and over
     * loses for these six lanes. Its own labels replace the prior as soon as they exist, in either direction.
     */
    private const val BAND_MIN_N_9226 = 30
    private const val TRACE_9226 = "capBand9226"
    private const val REFUSE_BAND_9226 = "PER_TOKEN_CAP_BAND_LOSES_9226"
    // V5.0.9229 §THE_SMALLEST_BAND_IS_SPLIT_AT_10K — the under-$30k band held two different coin sets. The model's top fifth,
    //    split at $10k (owner's 21:42 files): edge research 1 h, 1 / 2 Dec: $10k-$30k n494 +25.7 % (median +15.0 %, 69 % win) /
    //    n252 +23.8 % (+11.0 %, 62 %); under $10k n431 +3.7 % (median -3.5 %, 26 %) / n148 +10.7 % (-3.5 %, 28 %); edge
    //    dataset 15 min, 1-3 Dec: $10k-$30k +29.6 / +10.0 / +9.9 %, under $10k +4.6 / -5.2 / -1.1 % (13-18 % win). The 2 Dec
    //    launch-hour export (10 s bars, every lane pick, first per lane per coin, -15 % stop / 20 % trail from +25 %): under
    //    $10k CORE n1260 -6.9 %, EXPRESS n1921 -5.3 %, MOONSHOT n1508 -7.3 %, SHITCOIN n1055 -8.9 %, PROJECT_SNIPER n281 +0.7 %;
    //    $10k-$30k +1.1 to +13.9 % (SNIPER -13.7 %). One band averaged them, so neither could be judged on its own. The prior
    //    does not change (the owner opened the band under $10k on 22 Nov; its top fifth's mean is tail-driven, not proven
    //    losing): each lane's own labels now judge under $10k apart from $10k-$30k.
    private val BAND_EDGES_9226 = doubleArrayOf(10_000.0, 30_000.0, 100_000.0, 300_000.0)
    private val BAND_NAMES_9226 = listOf("<10k", "10-30k", "30-100k", "100-300k", ">=300k")
    private val PRIOR_LOSING_BANDS_9226 = setOf(3, 4)

    /** Pure: the coin's cap band (0 under $10k, 1 to $30k, 2 to $100k, 3 to $300k, 4 above; -1 unread). V5.0.9229 — + $10k. */
    fun capBand9226(mcapUsd: Double): Int {
        if (!mcapUsd.isFinite() || mcapUsd <= 0.0) return -1
        val i = BAND_EDGES_9226.indexOfFirst { mcapUsd < it }
        return if (i < 0) BAND_EDGES_9226.size else i
    }

    private fun bandName9226(band: Int): String = BAND_NAMES_9226.getOrElse(band) { "?" }

    /** Pure: +1 proven winning, -1 proven losing, 0 neither, NaN-safe; [n] coins with mean [meanPct] and standard error [sePct]. */
    fun bandVerdict9226(n: Int, meanPct: Double, sePct: Double): Int = when {
        n < BAND_MIN_N_9226 || !meanPct.isFinite() || !sePct.isFinite() -> 0
        meanPct + 2.0 * sePct < 0.0 -> -1
        meanPct - 2.0 * sePct > 0.0 -> 1
        else -> 0
    }

    /** Pure: does [band] lose, from its own top-fifth record ([n], [meanPct], [sePct]) or, under [BAND_MIN_N_9226], the prior? */
    fun bandLosesPure9226(band: Int, n: Int, meanPct: Double, sePct: Double): Boolean = when {
        band < 0 -> false
        n >= BAND_MIN_N_9226 -> bandVerdict9226(n, meanPct, sePct) < 0
        else -> band in PRIOR_LOSING_BANDS_9226
    }

    /**
     * Pure: per cap band, the (n, mean, SE) of the net of the coins in the top fifth under [lead] among [rows] (each row
     * model, v3, net, age, mcap). Rows without both scores, a net or a cap are left out.
     */
    fun bandStats9226(rows: List<DoubleArray>, lead: Scorer9144): Array<DoubleArray> {
        val use = rows.filter { it.size > 4 && it[0].isFinite() && it[1].isFinite() && it[2].isFinite() }
        val out = Array(BAND_NAMES_9226.size) { doubleArrayOf(0.0, Double.NaN, Double.NaN) }
        if (use.isEmpty()) return out
        fun pctRanks(x: DoubleArray): DoubleArray { val s = x.sortedArray(); return DoubleArray(x.size) { i -> s.binarySearch(x[i]).let { if (it < 0) -it - 1 else it }.toDouble() / x.size } }
        val pm = pctRanks(DoubleArray(use.size) { use[it][0] }); val pv = pctRanks(DoubleArray(use.size) { use[it][1] })
        val nets = Array(BAND_NAMES_9226.size) { ArrayList<Double>() }
        for (i in use.indices) {
            val r = rankUnder9144(lead, pm[i], pv[i], use[i][3])
            val b = capBand9226(use[i][4])
            if (b >= 0 && r.isFinite() && r >= STRONG_PCT_9144) nets[b].add(use[i][2])
        }
        for (b in nets.indices) {
            val x = nets[b]; if (x.isEmpty()) continue
            val m = x.average()
            val se = if (x.size > 1) kotlin.math.sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1) / x.size) else Double.NaN
            out[b] = doubleArrayOf(x.size.toDouble(), m, se)
        }
        return out
    }

    /** The lane's band record now: true when a coin of [mcapUsd] sits in a band whose top fifth loses. */
    fun bandLoses9226(laneRaw: String, mcapUsd: Double): Boolean {
        val b = capBand9226(mcapUsd)
        if (b < 0) return false
        val st = leagues[lane(laneRaw)]?.bands?.getOrNull(b)
        return bandLosesPure9226(b, st?.get(0)?.toInt() ?: 0, st?.get(1) ?: Double.NaN, st?.get(2) ?: Double.NaN)
    }
    private val bandRefused9226 = ConcurrentHashMap<String, AtomicLong>()
    private val bandDemoted9226 = AtomicLong(0L)

    private val MEME_9144 = setOf("SHITCOIN", "EXPRESS", "MOONSHOT", "CORE", "MANIPULATED", "PROJECT_SNIPER")

    /** Refusals resting on an aggregate record, not on this token. */
    private val AGGREGATE_9144 = listOf(
        "SHEET_AVOID_8323", "CELL_PROVEN_LOSING_8136", "SETUP_RECORD_LOSING_8136", "LIVE_SETUP_LOSES_8714", "LIVE_STAGE_LOSES_8626",
        "TIMING_ADVERSE_8136", "TIMING_RECORD_NEGATIVE_8094", "PICKED_SETUP_RECORD_NEGATIVE_8094", "TACTIC_RECORD_LOSING_8094",
        "LANE_REALISED_LOSING_PROBE_OCCUPIED_8424", "LANE_REALISED_LOSING_PROVEN_PROBE_WAIT_8424", "CELL_PROOF_NEGATIVE_7731",
        "STAGE_PROVEN_LOSING_7928", "LIVE_SOURCE_PROVEN_LOSING_8536", "LIVE_NON_POSITIVE_EXPECTANCY_7828",
        "LIVE_DOOR_PROVEN_LOSING_8985", "NO_SUPPORTED_EDGE_8136", "LIVE_UNPROVEN_EDGE_8536",
    )
    /** Never passed, whatever the token's rank. */
    private val NEVER_9144 = listOf("SAFETY", "RUG", "HONEYPOT", "DATA_", "STALE", "LP_", "HOLDER", "KILL_SWITCH", "MEME_BUYS_THE_HIGH",
        "EDGE_FORECAST_LOSS", "EDGE_MODEL_NEGATIVE", "MICRO_CAP", "BIG_LOSER", "STRUCTURAL", "EXECUTION_", "COST_", "WALLET", "HALT")

    /** Pure: does [reason] rest on an aggregate record (and on nothing a token rank may pass)? */
    fun aggregate9144(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val r = reason.uppercase()
        return NEVER_9144.none { r.contains(it) } && AGGREGATE_9144.any { r.contains(it) }
    }

    /** Pure: the verdict for a token at [rank] (0..1, NaN = unranked) with forecast [predPct] (NaN = none). */
    fun verdict9144(rank: Double, predPct: Double): Verdict9144 = when {
        !rank.isFinite() -> Verdict9144.UNRANKED
        rank >= STRONG_PCT_9144 && !(predPct.isFinite() && predPct < 0.0) -> Verdict9144.STRONG
        rank < WEAK_PCT_9144 -> Verdict9144.WEAK
        else -> Verdict9144.MIDDLE
    }

    /** Pure: the token's rank under [lead] from its model rank [pModel] and V3 rank [pV3] (NaN = unread). */
    fun rankUnder9144(lead: Scorer9144, pModel: Double, pV3: Double, ageMin: Double = Double.NaN): Double {
        val m = pModel.takeIf { it.isFinite() }; val v = pV3.takeIf { it.isFinite() }
        val blend = if (m != null && v != null) (m + v) / 2.0 else m ?: v
        return when (lead) {
            Scorer9144.MODEL -> m ?: v
            Scorer9144.V3 -> v ?: m
            Scorer9144.BLEND -> blend
            Scorer9144.BLEND_AGE -> blend?.let { b -> ageScore9152(ageMin).let { a -> if (a.isFinite()) (b + a) / 2.0 else b } }
        } ?: Double.NaN
    }

    /** Pure: Spearman rank correlation of [a] and [b] (NaN under 30 pairs or no variance). */
    fun spearman9144(a: DoubleArray, b: DoubleArray): Double {
        val n = minOf(a.size, b.size)
        if (n < 30) return Double.NaN
        fun ranks(x: DoubleArray): DoubleArray {
            val idx = (0 until n).sortedBy { x[it] }
            val r = DoubleArray(n); var i = 0
            while (i < n) {
                var j = i
                while (j + 1 < n && x[idx[j + 1]] == x[idx[i]]) j++
                val avg = (i + j) / 2.0
                for (k in i..j) r[idx[k]] = avg
                i = j + 1
            }
            return r
        }
        val ra = ranks(a); val rb = ranks(b)
        val ma = ra.average(); val mb = rb.average()
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in 0 until n) { val x = ra[i] - ma; val y = rb[i] - mb; num += x * y; da += x * x; db += y * y }
        return if (da > 0.0 && db > 0.0) num / kotlin.math.sqrt(da * db) else Double.NaN
    }

    // ── per-lane decision windows (sorted copy beside the arrival order) ──
    private class Window9144 {
        val fifo = LinkedHashMap<String, Double>()
        val sorted = ArrayList<Double>()
        @Synchronized fun add(mint: String, v: Double) {
            val oldValue = fifo.remove(mint)
            if (oldValue != null) sorted.removeAt(sorted.binarySearch(oldValue))
            fifo[mint] = v
            val at = sorted.binarySearch(v).let { if (it < 0) -it - 1 else it }
            sorted.add(at, v)
            if (fifo.size > WINDOW_9144) {
                val oldest = fifo.entries.iterator()
                val old = oldest.next().value
                oldest.remove()
                val i = sorted.binarySearch(old)
                if (i >= 0) sorted.removeAt(i)
            }
        }
        @Synchronized fun pct(v: Double): Double {
            if (sorted.size < MIN_WINDOW_9144) return Double.NaN
            val at = sorted.binarySearch(v).let { if (it < 0) -it - 1 else it }
            return at.toDouble() / sorted.size
        }
        @Synchronized fun values(): Map<String, Double> = LinkedHashMap(fifo)
    }
    private val modelWin = ConcurrentHashMap<String, Window9144>()
    private val v3Win = ConcurrentHashMap<String, Window9144>()
    private val lastRecorded = ConcurrentHashMap<String, Long>()

    // ── the league: graded (model, v3, net) per lane ──
    private class League9144 {
        val rows = LinkedHashMap<String, DoubleArray>()
        @Volatile var lead = Scorer9144.BLEND_AGE
        @Volatile var ic = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN)   // BLEND, V3, MODEL, BLEND_AGE
        @Volatile var weakProtects = false
        @Volatile var calibrated = false
        @Volatile var bands: Array<DoubleArray> = emptyArray()   // V5.0.9226 — per cap band (n, mean, SE) of the top fifth
        var sinceSolve = 0
    }
    private val leagues = ConcurrentHashMap<String, League9144>()

    /**
     * V5.0.9153 — owner, 1 Dec ("do all of it": bet bigger on strong tokens). FinalDecisionGate.resolveExecutableSize7835 asks
     * [strongNow9153]: a LIVE STRONG token's proposal is multiplied by [STRONG_SIZE_MULT_9153] and its wallet-share ceiling
     * lifted to [STRONG_WALLET_SHARE_9153] (the configured 18 % baseline; 25 % for a PROVEN record). Every other cap still binds:
     * lane risk budget, pool depth, curve, route floor, kill switch. On a 0.2 SOL wallet the route minimum (~0.044 SOL,
     * ~22 %) already binds, so this mostly engages as the wallet grows.
     */
    const val STRONG_SIZE_MULT_9153 = 1.5
    const val STRONG_WALLET_SHARE_9153 = 0.30
    /** Pure: the size multiplier for a token that is [strong]. */
    fun sizeMult9153(strong: Boolean): Double = if (strong) STRONG_SIZE_MULT_9153 else 1.0

    /** Pure: the wallet-share ceiling for a token that is [strong] given the ordinary ceiling [base]. */
    fun walletShare9153(base: Double, strong: Boolean): Double = if (strong) maxOf(base, STRONG_WALLET_SHARE_9153) else base

    private val strongPassed = AtomicLong(0L)
    private val strongMarked = AtomicLong(0L)
    private val weakRefused = AtomicLong(0L)
    private val unranked = AtomicLong(0L)
    @Volatile private var prefs9144: android.content.SharedPreferences? = null
    private val lastSaveMs = AtomicLong(0L)
    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun lane(raw: String): String = raw.trim().uppercase()

    /** The lane's current lead scorer. */
    fun lead9144(laneRaw: String): Scorer9144 = leagues[lane(laneRaw)]?.lead ?: Scorer9144.BLEND_AGE

    /** Pure-ish: the token's rank in [laneRaw] now (before it is recorded). */
    private fun rankOf9144(laneRaw: String, predPct: Double, v3: Double, ageMin: Double): Double {
        val l = lane(laneRaw)
        val pm = if (predPct.isFinite()) modelWin[l]?.pct(predPct) ?: Double.NaN else Double.NaN
        val pv = if (v3.isFinite()) v3Win[l]?.pct(v3) ?: Double.NaN else Double.NaN
        return rankUnder9144(lead9144(l), pm, pv, ageMin)
    }

    private fun record9144(l: String, mint: String, predPct: Double, v3: Double, nowMs: Long) {
        val key = "$l|$mint"
        val last = lastRecorded[key]
        if (last != null && nowMs - last in 0L until RECORD_EVERY_MS_9144) return
        lastRecorded[key] = nowMs
        if (lastRecorded.size > 20_000) lastRecorded.entries.removeIf { nowMs - it.value > RECORD_EVERY_MS_9144 }
        if (predPct.isFinite()) modelWin.computeIfAbsent(l) { Window9144() }.add(mint, predPct)
        if (v3.isFinite()) v3Win.computeIfAbsent(l) { Window9144() }.add(mint, v3)
        if (prefs9144 != null && nowMs - lastSaveMs.get() >= 60_000L && saving.compareAndSet(false, true)) {
            lastSaveMs.set(nowMs)
            writer.execute { try { persist9144() } finally { saving.set(false) } }
        }
    }

    /** ForwardReturnLabeler7731 (a graded meme label): the decision's model forecast and V3 score against its net. */
    fun grade9144(mint: String, decisionMs: Long, laneRaw: String, predPct: Double, v3: Double, netPct: Double, ageMin: Double = Double.NaN, mcapUsd: Double = Double.NaN) {
        val l = lane(laneRaw)
        if (mint.isBlank() || decisionMs <= 0 || l !in MEME_9144 || !netPct.isFinite() || !(predPct.isFinite() || v3.isFinite())) return
        val g = leagues.computeIfAbsent(l) { League9144() }
        synchronized(g) {
            val prior = g.rows[mint]
            if (prior != null && prior[5] <= decisionMs.toDouble()) return
            g.rows[mint] = doubleArrayOf(predPct, v3, netPct, ageMin, mcapUsd, decisionMs.toDouble())   // V5.0.9226 — + the coin's cap
            while (g.rows.size > LEAGUE_N_9144) g.rows.remove(g.rows.keys.first())
            if (++g.sinceSolve >= 25) { g.sinceSolve = 0; solve9144(g) }
        }
    }

    private fun solve9144(g: League9144) {
        val both = g.rows.values.filter { it[0].isFinite() && it[1].isFinite() }
        g.calibrated = false
        if (both.size < 30) return
        val m = DoubleArray(both.size) { both[it][0] }
        val v = DoubleArray(both.size) { both[it][1] }
        val y = DoubleArray(both.size) { both[it][2] }
        fun pctRanks(x: DoubleArray): DoubleArray { val s = x.sortedArray(); return DoubleArray(x.size) { i -> s.binarySearch(x[i]).let { if (it < 0) -it - 1 else it }.toDouble() / x.size } }
        val pm = pctRanks(m); val pv = pctRanks(v)
        val blend = DoubleArray(both.size) { (pm[it] + pv[it]) / 2.0 }
        val blendAge = DoubleArray(both.size) { i -> ageScore9152(both[i].getOrElse(3) { Double.NaN }).let { a -> if (a.isFinite()) (blend[i] + a) / 2.0 else blend[i] } }
        val ic = doubleArrayOf(spearman9144(blend, y), spearman9144(v, y), spearman9144(m, y), spearman9144(blendAge, y))
        g.ic = ic
        if (both.size < MIN_LEAGUE_N_9144) { g.lead = Scorer9144.BLEND_AGE; return }
        val best = (0..3).filter { ic[it].isFinite() }.maxByOrNull { ic[it] } ?: return
        g.lead = Scorer9144.values()[best]
        g.calibrated = ic[best] > 0.0
        val weak = EdgeTruth9248.Side9248()
        val rest = EdgeTruth9248.Side9248()
        for (i in both.indices) {
            val rank = rankUnder9144(g.lead, pm[i], pv[i], both[i][3])
            if (rank.isFinite()) (if (rank < WEAK_PCT_9144) weak else rest).add(y[i])
        }
        val margin = 2.0 * kotlin.math.sqrt(weak.variance() / weak.n + rest.variance() / rest.n)
        g.weakProtects = weak.n >= 30 && rest.n >= 30 && weak.mean() < 0.0 && rest.mean() - weak.mean() > margin
        g.bands = bandStats9226(g.rows.values.toList(), g.lead)   // V5.0.9226
    }

    /**
     * CandidateAdmission8136.assess8136, after LiveDiscipline8985 and before MicroCapHolders9138: ranks the token, records
     * the decision, and applies the per-token rules to a LIVE meme candidate.
     */
    fun gate9144(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                 nowMs: Long): CandidateAdmission8136.Decision8136 {
        val l = lane(c.lane)
        if (l !in MEME_9144) return d
        if (try { FdgGate8365.shadowOnly8393() } catch (_: Throwable) { true }) return d
        val pred = c.edge8537?.predPct ?: Double.NaN
        val raw = try { EdgeModel8537.rawFor8610(ts, c.lane, nowMs) } catch (_: Throwable) { null }
        val v3 = raw?.v3 ?: Double.NaN
        val age9152 = raw?.ageMin ?: Double.NaN
        val rank = rankOf9144(l, pred, v3, age9152)
        record9144(l, c.mint, pred, v3, nowMs)
        // V5.0.9226 — the coin's own cap band: where its lane's top fifth loses, no buy (paper and live alike)
        val mcap9226 = raw?.mcap?.takeIf { it.isFinite() && it > 0.0 } ?: ts.lastMcap
        val bandLoses = bandLoses9226(l, mcap9226)
        val bandLine = if (bandLoses) "$TRACE_9226 band=${bandName9226(capBand9226(mcap9226))} mcap=${mcap9226.toLong()} loses" else null
        // V5.0.9256 — the band is the lane's pooled record: it binds once graded on the coins it refused (PerCoinTruth9256)
        val fire = c.launchFire9043
        val activeLaunch = c.live && fire != null && fire.mint == c.mint && LaunchSniper8748.fireRecord9043(fire, nowMs) != null
        if (bandLoses && !activeLaunch && d.admitted && !PerCoinTruth9256.asideAt9256(REFUSE_BAND_9226, c.mint, c.lane)) {
            bandRefused9226.computeIfAbsent(l) { AtomicLong(0L) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("${REFUSE_BAND_9226}_${l}_${bandName9226(capBand9226(mcap9226))}") } catch (_: Throwable) {}
            return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = REFUSE_BAND_9226, specific = true, trace = d.trace + bandLine!!)
        }
        if (!c.live) return d
        val v = verdict9144(rank, pred).let { if (bandLoses && it == Verdict9144.STRONG) { bandDemoted9226.incrementAndGet(); Verdict9144.MIDDLE } else it }
        // Before a lane has its own positive forward rank evidence, cold weak ranks are observations.
        // The first 18s also have no calibrated age band; do not use that omission to promote a buy.
        val calibrated = leagues[l]?.calibrated == true
        if (!calibrated && (v == Verdict9144.WEAK || (v == Verdict9144.STRONG && age9152 >= 0.0 && age9152 < 0.3))) return d
        val line = "$TRACE_9144 verdict=$v rank=${if (rank.isFinite()) "%.2f".format(java.util.Locale.US, rank) else "-"} lead=${lead9144(l)}"
        return when (v) {
            Verdict9144.UNRANKED -> { unranked.incrementAndGet(); d }
            Verdict9144.MIDDLE -> d
            Verdict9144.STRONG -> {
                when {
                d.admitted -> { strongMarked.incrementAndGet(); d.copy(trace = d.trace + line) }
                d.terminal == CandidateAdmission8136.Terminal8136.REFUSE && aggregate9144(d.reason) -> {
                    strongPassed.incrementAndGet()
                    try { PipelineHealthCollector.labelInc("PER_TOKEN_STRONG_PASSED_9144_${d.reason.take(48)}") } catch (_: Throwable) {}
                    d.copy(terminal = CandidateAdmission8136.Terminal8136.ADMIT, reason = ADMIT_STRONG_9144, specific = true,
                        trace = d.trace + "$line passed=${d.reason}")
                }
                else -> d
            } }
            // V5.0.9230 — a runner-hunter pick is graded by its own model on this coin: the edge model's rank does not refuse it
            // V5.0.9256 — WEAK is the edge model's rank: it binds once graded on the coins it refused (PerCoinTruth9256)
            Verdict9144.WEAK -> if (d.admitted && !activeLaunch && leagues[l]?.weakProtects == true && !(try { RunnerHunter9230.liveFire9230(c.mint, nowMs) } catch (_: Throwable) { false }) &&
                !PerCoinTruth9256.asideAt9256(REFUSE_WEAK_9144, c.mint, c.lane)) {
                weakRefused.incrementAndGet()
                try { PipelineHealthCollector.labelInc("${REFUSE_WEAK_9144}_$l") } catch (_: Throwable) {}
                d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = REFUSE_WEAK_9144, specific = true, trace = d.trace + line)
            } else d
        }
    }

    /** LaneAuthority8577.advisoryAtGate8577: an aggregate refusal at the gate does not stop an admitted STRONG token. */
    fun passesAtGate9144(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean =
        admission != null && admission.admitted && admission.trace.any { it.startsWith(TRACE_9144) && it.contains("verdict=STRONG") } &&
            aggregate9144(reason)

    // ── persistence (windows and league survive restarts) ──
    @Synchronized fun load9144(ctx: android.content.Context) {
        if (prefs9144 != null) return
        val p = try { ctx.applicationContext.getSharedPreferences("aate_per_token_rank_9144", android.content.Context.MODE_PRIVATE) } catch (_: Throwable) { return }
        prefs9144 = p
        try {
            val o = JSONObject(p.getString("state", null) ?: return)
            fun loadWins(key: String, into: ConcurrentHashMap<String, Window9144>) {
                val w = o.optJSONObject(key + "ByMint") ?: return
                for (l in w.keys()) { val a = w.getJSONObject(l); val win = into.computeIfAbsent(l) { Window9144() }; for (mint in a.keys()) win.add(mint, a.getDouble(mint)) }
            }
            loadWins("model", modelWin); loadWins("v3", v3Win)
            val lg = o.optJSONObject("leagueByMint")
            if (lg != null) for (l in lg.keys()) {
                val a = lg.getJSONObject(l); val g = leagues.computeIfAbsent(l) { League9144() }
                synchronized(g) {
                    for (mint in a.keys()) { val r = a.getJSONArray(mint); if (r.length() == 6) g.rows[mint] = DoubleArray(6) { r.optDouble(it) } }
                    while (g.rows.size > LEAGUE_N_9144) g.rows.remove(g.rows.keys.first())
                    solve9144(g)
                }
            }
        } catch (_: Throwable) {}
    }

    internal fun encodeGrade9162(row: DoubleArray): JSONArray = JSONArray().apply {
        for (value in row) if (value.isFinite()) put(value) else put(JSONObject.NULL)
    }

    private fun persist9144() {
        val p = prefs9144 ?: return
        try {
            val o = JSONObject()
            fun wins(m: ConcurrentHashMap<String, Window9144>) = JSONObject().apply { for ((l, w) in m) put(l, JSONObject(w.values())) }
            o.put("modelByMint", wins(modelWin)); o.put("v3ByMint", wins(v3Win))
            o.put("leagueByMint", JSONObject().apply {
                for ((l, g) in leagues) put(l, JSONObject().apply { synchronized(g) { for ((mint, r) in g.rows) put(mint, encodeGrade9162(r)) } })
            })
            p.edit().putString("state", o.toString()).apply()
        } catch (_: Exception) { PipelineHealthCollector.labelInc("PER_TOKEN_RANK_CHECKPOINT_FAILED_9162") }
    }

    /** DiagnosisBrief8438: the league and what the rules did. */
    fun line9144(): String {
        val lg = leagues.entries.sortedBy { it.key }.joinToString(" ") { (l, g) ->
            fun f(x: Double) = if (x.isFinite()) "%+.2f".format(java.util.Locale.US, x) else "-"
            "$l{lead=${g.lead} n=${g.rows.size} ic[blend=${f(g.ic[0])} v3=${f(g.ic[1])} model=${f(g.ic[2])} blendAge=${f(g.ic.getOrElse(3) { Double.NaN })}] " +
                "top5thByCap9226[${BAND_NAMES_9226.indices.joinToString(" ") { b -> val st = g.bands.getOrNull(b); val n = st?.get(0)?.toInt() ?: 0
                    "${bandName9226(b)}:n$n${if (n > 0) "/" + f(st!![1]) else ""}${if (bandLosesPure9226(b, n, st?.get(1) ?: Double.NaN, st?.get(2) ?: Double.NaN)) (if (n >= BAND_MIN_N_9226) "!LOSES" else "!PRIOR_LOSES") else ""}" }}]}"
        }.ifBlank { "-" }
        val band9226 = bandRefused9226.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "0" }
        return "perTokenRank9144[strongPassedAggregate=${strongPassed.get()} strongAdmitted=${strongMarked.get()} weakRefused=${weakRefused.get()} " +
            "capBandRefused9226=$band9226 capBandNotStrong9226=${bandDemoted9226.get()} " +
            "unranked=${unranked.get()} windows=${modelWin.keys.size}/${v3Win.keys.size} league{$lg} rule=LIVE meme: a token in its lane's top " +
            "${((1 - STRONG_PCT_9144) * 100).toInt()}% on the lead scorer (forecast >= 0) is not stopped by an aggregate record; one in the bottom " +
            "${(WEAK_PCT_9144 * 100).toInt()}% can refuse when that lane’s distinct weak mints proved worse; a current admitted launch fire keeps its own window]"
    }
}
