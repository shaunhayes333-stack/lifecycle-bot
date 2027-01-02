package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9230 §THE_RUNNER_HUNTER — owner, 3 Dec 22:46: "I want an entire separate module ... built and trained and wired
 * specifically to identify, learn, isolate and push these profitable coins into the buy flow ... access the llm stack on
 * board to classify and grade tokens ... it has to work seamlessly live"; "we have to fully rebuild the buy hold and stop sell
 * logic obviously where it's failing". The coins: of 7,894 lane picks on the 2 Dec launch-hour paths, 2,716 ran past +25 %,
 * 1,136 past +100 %, 571 past +200 %, 49 past +1,000 % after entry (docs/DATA_MAP.md section 334).
 *
 * TRAINED (offline, on every launch-hour export the owner sent: 46,537 pump.fun launches with first-hour 10 s bars, 18,311
 * with chain facts; 24,406 decision moments). A decision moment is a launch's 10 s bar closing at or above a curve cap of
 * [THR_SOL_9230] (60 .. 1,100 SOL, about $4k - $77k), each once. [features9230] (45 columns: the tape — returns, run-up,
 * drawdown, volatility, buys / sells / SOL by window, flow shares, acceleration — and the chain facts at the last fact cut:
 * bundle / sniper / top-holder shares, unique buyers, the creator's prior launches / runners / dumps). Target: the net of
 * buying at the next bar's close under this module's exit ([simExit9230]) less 3 % cost. Model: 150 gradient-boosted
 * regression trees (asset runner_hunter_9230.json, exported node by node and checked equal to the trainer's predictions).
 * Walk-forward by Brisbane day (each day scored by a model fitted on the days before it only), the top tenth of scores, first
 * pick per coin: filled 20 s after the decision n683 +15.5 % +/- 4.1 (without the best pick +13.9 %, 43 % win, 25 % reach 2x)
 * on every day (+22.0 / +18.8 / +8.3 / +15.7 / +11.2 %), against +1.9 % for every first cross; filled 10 s after +21.8 %;
 * 30 s +7.0 %; 70 s -2.3 %. The chain facts carry most of it (tape-only +2.9 % at 20 s). Published work agrees: holder
 * concentration, bundles, early-buyer share and how fast a launch accumulates are the predictors, and boosted trees the
 * strongest model class (arXiv 2602.14860, 2602.13480, 2601.08641).
 *
 * LIVE (every witnessed pump.fun print, TradeTape8100, beside RunnerModel8861 / LaunchAge9073): the same 10 s bars are built
 * from the prints by chain time, the chain facts are snapshot at the same cuts the export writes, and a bar that closes over
 * a cap is scored at once. A score at or above the model's own cut (its training top tenth) is a PICK:
 *  - it is seated on the watchlist and heads the decision cycle (GlobalTradeRegistry.seatFloorCross8856, [targets9230]);
 *  - for [FIRE_WINDOW_MS_9230] it is market-cell evidence of kind [KIND_9230] (CandidateAdmission8136) and an armed fire
 *    (LaneAuthority8577.fireDecision9025): the learned short-term refusals are advisory, the never-list (safety, data,
 *    RugCheck / LP / holder / authority proofs, structure, the kill switch) and sizing still bind;
 *  - its price band is its own ([bandAnswer9230]: -10 % .. +40 % from its decision price; measured: every move inside it
 *    paid +17 .. +28 %, the 2 % band would have refused 538 of 753 picks);
 *  - its hold is its own ([trailDue9230]): the lane's stops stand; from a +25 % peak it sells on a 15 % fall from the peak.
 * GRADED: every scored moment is graded on its own coin's bars an hour after birth ([simExit9230], one bar late), picks and
 * every cross side by side; the module DISARMS itself when its own picks are proven losing ([MIN_FORWARD_N_9230]+, mean +
 * 2 SE < 0) and its evidence then carries its own record, never the shipped one.
 * LLM: the onboard council (KeylessLlmClient: Grok / Groq / Gemini / ...) grades each launch that reaches the first cap from
 * its name, symbol and chain facts ([RunnerLlm9230]); the grade rides with the pick and is graded against the pick's own
 * outcome; it filters picks only once its own record proves the higher-graded half beats the lower ([llmAdopted9230]).
 */
private typealias Scored = HunterTape9384.Scored9465

object RunnerHunter9230 {
    const val KIND_9230 = "RUNNER_HUNTER_9230"
    const val TRAIL_REASON_9230 = "RUNNER_HUNTER_TRAIL_9230"
    const val ASSET_9230 = "runner_hunter_9230.json"
    // V5.0.9251 §THE_LEVELS_START_WHERE_THE_MONEY_IS — superseded `doubleArrayOf(60.0 .. 1_100.0)` (8 levels). Every first close
    //    over 35 / 45 SOL of cap, bought unselected, paid +9.0 / +10.0 % (57,077 launches, section 354) and the hunter never
    //    looked below 60. Retrained on 62,263 crossings of 22 Nov - 4 Dec with 35 and 45 added, walk-forward over the last 9
    //    days, filled 20 s after: picks n1,605 (178 a day) +12.8 % +/- 2.9, 8 of 9 days, against n1,099 (122 a day)
    //    +13.0 % +/- 3.5 on the old levels — the same edge on 46 % more picks.
    // V5.0.9252 §FROM_THE_FIRST_BAR — owner, 4 Dec 18:16: "the Hunter needs to start at the min market cap". Superseded the
    //    9251 list starting at 35.0. A launch bought at its first closed 10 s bar, whatever its cap (median 35 SOL, a quarter
    //    under 28), unselected: n24,673 (1,898 a day) +11.8 % +/- 0.8, 13 of 13 days, 27 % reach +100 %, 6 % +400 %. Level
    //    0.0 is that first bar. Retrained on 89,539 crossings; walk-forward 9 days, filled 20 s after: picks n1,914 (213 a
    //    day) +15.3 % +/- 2.8, 9 of 9 days (35..1,100: n1,605 +12.8 % +/- 2.9, 8 of 9); filled 30 s after +11.4 %, 9 of 9.
    internal val THR_SOL_9230 = doubleArrayOf(0.0, 35.0, 45.0, 60.0, 100.0, 150.0, 220.0, 330.0, 500.0, 750.0, 1_100.0)
    /** The level whose first cross asks the onboard LLM about the coin (60 SOL, as before the lower levels were added). */
    private val LLM_LEVEL_9252 = THR_SOL_9230.indexOfFirst { it == 60.0 }
    internal val CUTS_S_9230 = longArrayOf(15, 30, 60, 120, 300, 600, 1_800)
    internal const val BAR_MS_9230 = 10_000L
    private const val HOUR = 3_600_000L
    const val FIRE_WINDOW_MS_9230 = 30_000L
    data class EntryPick(val mint: String, val atMs: Long, val priceUsd: Double, val identity9326: Long = 0L)
    internal const val BAND_LOW_9230 = -0.10
    internal const val BAND_HIGH_9230 = 0.40
    internal const val TRAIL_ARM_PCT_9230 = 25.0
    internal const val TRAIL_GIVE_9230 = 0.15
    internal const val STOP_FRAC_9230 = 0.15
    internal const val COST_PCT_9230 = 3.0
    const val MIN_FORWARD_N_9230 = 60
    /** The shipped walk-forward record of the picks (filled 20 s after the decision): n, mean %, SE %, 2x share. */
    internal const val SHIPPED_N_9230 = 1_914   // V5.0.9251 (was 683 / +15.49 / 4.13 / 0.253 on the 60..1,100 levels, 5 days)
    const val SHIPPED_MEAN_9230 = 15.35
    internal const val SHIPPED_SE_9230 = 2.85
    internal const val SHIPPED_2X_9230 = 0.252
    private const val MAX_COINS_9230 = 1_500
    private const val SUPPLY = 1.0e9
    @Volatile internal var enabled9230: Boolean = true

    // ── the model ─────────────────────────────────────────────────────────────────────────────────────────────

    /** The trained trees, node arrays per tree. A missing input follows the trainer's missing branch. */
    internal class Model9230(val names: List<String>, val base: Double, val cut: Double,
                    private val feat: Array<IntArray>, private val thr: Array<DoubleArray>, private val missLeft: Array<BooleanArray>,
                    private val left: Array<IntArray>, private val right: Array<IntArray>, private val leaf: Array<BooleanArray>,
                    private val value: Array<DoubleArray>) {
        val trees: Int get() = feat.size
        /** V5.0.9765 — these trees as native/aate_core reads them: trees, base, roots, then 3 words a node. Null when it cannot hold them. */
        fun packed9765(): java.nio.ByteBuffer? {
            val nodes = feat.sumOf { it.size }
            val b = java.nio.ByteBuffer.allocateDirect((2 + feat.size + nodes * 3) * 8).order(java.nio.ByteOrder.nativeOrder())
            val d = b.asDoubleBuffer()
            d.put(feat.size.toDouble()).put(base)
            var at = 2 + feat.size
            for (t in feat.indices) { d.put(at.toDouble()); at += feat[t].size * 3 }
            at = 2 + feat.size
            for (t in feat.indices) {
                for (k in feat[t].indices) {
                    val lf = leaf[t][k]
                    if (!lf && (feat[t][k] !in 0..255 || left[t][k] !in feat[t].indices || right[t][k] !in feat[t].indices)) return null
                    d.put(if (lf) value[t][k] else thr[t][k])
                    d.put(((if (lf) 512 else feat[t][k]) or (if (missLeft[t][k]) 256 else 0)).toDouble())
                    d.put(if (lf) 0.0 else ((at + left[t][k] * 3).toLong() or ((at + right[t][k] * 3).toLong() shl 24)).toDouble())
                }
                at += feat[t].size * 3
            }
            return b
        }
        fun predict(x: DoubleArray): Double {
            var s = base
            for (t in feat.indices) {
                var k = 0
                val f = feat[t]; val th = thr[t]; val ml = missLeft[t]; val l = left[t]; val r = right[t]; val lf = leaf[t]
                while (!lf[k]) {
                    val v = x[f[k]]
                    k = if (v.isNaN()) (if (ml[k]) l[k] else r[k]) else (if (v <= th[k]) l[k] else r[k])
                }
                s += value[t][k]
            }
            return s
        }
    }

    /** Pure: the model in [json] (the trainer's export: names, base, cut, trees of [feature, threshold, missLeft, left, right, leaf, value]). */
    internal fun parseModel9230(json: String): Model9230 {
        val o = JSONObject(json)
        val names = o.getJSONArray("names").let { a -> List(a.length()) { a.getString(it) } }
        val ts = o.getJSONArray("trees")
        val n = ts.length()
        val feat = Array(n) { IntArray(0) }; val thr = Array(n) { DoubleArray(0) }; val ml = Array(n) { BooleanArray(0) }
        val l = Array(n) { IntArray(0) }; val r = Array(n) { IntArray(0) }; val lf = Array(n) { BooleanArray(0) }; val v = Array(n) { DoubleArray(0) }
        for (t in 0 until n) {
            val nodes = ts.getJSONArray(t); val m = nodes.length()
            val ft = IntArray(m); val tt = DoubleArray(m); val mt = BooleanArray(m); val lt = IntArray(m); val rt = IntArray(m)
            val leafT = BooleanArray(m); val vt = DoubleArray(m)
            for (k in 0 until m) {
                val nd = nodes.getJSONArray(k)
                ft[k] = nd.getInt(0); tt[k] = nd.optDouble(1, Double.NaN); mt[k] = nd.getInt(2) == 1
                lt[k] = nd.getInt(3); rt[k] = nd.getInt(4); leafT[k] = nd.getInt(5) == 1; vt[k] = nd.getDouble(6)
            }
            feat[t] = ft; thr[t] = tt; ml[t] = mt; l[t] = lt; r[t] = rt; lf[t] = leafT; v[t] = vt
        }
        return Model9230(names, o.getDouble("base"), o.getDouble("cut"), feat, thr, ml, l, r, lf, v)
    }

    @Volatile private var model: Model9230? = null
    @Volatile private var modelTried = false
    private val modelFailed = AtomicLong(0L)

    /** The shipped model, read once from the app's assets; null when it cannot be read (the module then scores nothing). */
    internal fun model9230(): Model9230? {
        model?.let { return it }
        if (modelTried) return null
        synchronized(this) {
            model?.let { return it }
            if (modelTried) return null
            modelTried = true
            model = try {
                val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: run { modelTried = false; return null }
                parseModel9230(ctx.assets.open(ASSET_9230).bufferedReader().use { it.readText() })
            } catch (_: Throwable) { modelFailed.incrementAndGet(); null }
            return model
        }
    }

    internal fun installForTest9230(m: Model9230?) { model = m; modelTried = m != null }

    // ── the features (pure; the trainer's reference, column for column) ─────────────────────────────────────

    /** Bars: [startSec, open, high, low, close, buys, sells, buySol, sellSol]. */
    internal const val FACT_COLS_9230 = 8

    /** Pure: the facts columns of a fact snapshot, rounded as the export writes them. */
    internal fun factRow9230(f: LaunchFacts8840.Facts): DoubleArray {
        fun r3(v: Double) = if (v.isFinite()) Math.round(v * 1000.0) / 1000.0 else Double.NaN
        return doubleArrayOf(r3(f.bundlePct), r3(f.sniperPct), f.uniqueBuyers.toDouble(), f.bundleBuyers.toDouble(), f.sniperBuyers.toDouble(),
            r3(f.top1Pct), r3(f.top5Pct), f.prints.toDouble())
    }

    /**
     * Pure: the 45 inputs at decision bar [i] of [bars] (finalized), for cap threshold [thrIdx]; [fact] = [factRow9230] at the
     * last cut at or before the decision (null = none), [dev] = the creator's prior launches, runners, dumps (null = unknown).
     */
    fun features9230(bars: List<DoubleArray>, i: Int, thrIdx: Int, fact: DoubleArray?, dev: DoubleArray?): DoubleArray {
        val b = bars[i]; val sec = b[0] + 10.0; val c = b[4]
        fun win(w: Double): DoubleArray {
            val s = DoubleArray(4)
            for (k in 0..i) { val x = bars[k]; if (x[0] + 10.0 > sec - w) { s[0] += x[5]; s[1] += x[6]; s[2] += x[7]; s[3] += x[8] } }
            return s
        }
        fun ret(w: Double): Double {
            var p: DoubleArray? = null
            for (k in 0..i) { val x = bars[k]; if (x[0] + 10.0 <= sec - w) p = x }
            return if (p != null && p[4] > 0.0) c / p[4] - 1.0 else Double.NaN
        }
        val cum = DoubleArray(4); var lo = Double.POSITIVE_INFINITY; var hi = 0.0; var pk = 0.0; var dd = 0.0; var ih = 0
        for (k in 0..i) {
            val x = bars[k]
            cum[0] += x[5]; cum[1] += x[6]; cum[2] += x[7]; cum[3] += x[8]
            lo = minOf(lo, x[3])
            if (x[2] > hi) { hi = x[2]; ih = k }
            pk = maxOf(pk, x[2]); dd = maxOf(dd, 1.0 - x[3] / pk)
        }
        val w30 = win(30.0); val w60 = win(60.0); val w120 = win(120.0)
        var pb = 0.0; var ps = 0.0
        for (k in 0..i) { val e = bars[k][0] + 10.0; if (e > sec - 120.0 && e <= sec - 60.0) { pb += bars[k][5]; ps += bars[k][7] } }
        val closes = ArrayList<Double>()
        for (k in 0..i) if (bars[k][0] + 10.0 > sec - 120.0) closes.add(bars[k][4])
        val rets = DoubleArray(maxOf(0, closes.size - 1)) { closes[it + 1] / closes[it] - 1.0 }
        val vol = if (rets.size > 1) { val m = rets.average(); kotlin.math.sqrt(rets.sumOf { (it - m) * (it - m) } / rets.size) } else Double.NaN
        val span = maxOf(sec, 10.0); val tot = cum[2] + cum[3]
        val nan = Double.NaN
        val f = doubleArrayOf(thrIdx.toDouble(), kotlin.math.ln(c * SUPPLY), sec, ret(10.0), ret(30.0), ret(60.0), ret(120.0), ret(300.0),
            c / lo - 1.0, c / hi, dd, vol,
            cum[0], cum[1], cum[2], cum[3], w30[0], w30[1], w30[2], w30[3], w60[0], w60[2], w60[3], w120[0], w120[2],
            if (tot > 0.0) (cum[2] - cum[3]) / tot else nan, if (cum[0] + cum[1] > 0.0) cum[0] / (cum[0] + cum[1]) else nan,
            if (cum[0] > 0.0) cum[2] / cum[0] else nan, (cum[0] + cum[1]) / span * 60.0,
            (w60[0] - pb) / (pb + 1.0), (w60[2] - ps) / (ps + 0.1), (i + 1) / (span / 10.0),
            if (i > 0) b[0] - bars[i - 1][0] else nan, (i - ih).toDouble())
        val d = dev ?: doubleArrayOf(nan, nan, nan)
        val fa = fact ?: DoubleArray(FACT_COLS_9230) { nan }
        return f + d + fa
    }

    /** Pure: this module's exit on [bars] from entry bar [i0] at [entry]: the stop, then a 15 % fall from a +25 % peak, sold one bar late. */
    fun simExit9230(bars: List<DoubleArray>, i0: Int, entry: Double): Double {
        var peak = entry
        for (j in i0 + 1 until bars.size) {
            val b = bars[j]
            var trig = b[3] <= entry * (1.0 - STOP_FRAC_9230)
            if (!trig) { peak = maxOf(peak, b[2]); trig = peak / entry - 1.0 >= TRAIL_ARM_PCT_9230 / 100.0 && b[3] <= peak * (1.0 - TRAIL_GIVE_9230) }
            if (trig) return (bars[minOf(j + 1, bars.size - 1)][4] / entry - 1.0) * 100.0
        }
        return (bars.last()[4] / entry - 1.0) * 100.0
    }

    // ── live state ──────────────────────────────────────────────────────────────────────────────────────────

    // superseded by V5.0.9465 — the four-field restart projection lost lag/features/source; Scored is the versioned typed receipt.
    private val receiptGeneration9465 = java.util.UUID.randomUUID().toString()
    private val receiptSequence9465 = AtomicLong()
    internal val shippedProducer9465 = HunterTape9384.Model9465(HunterTape9384.Source9465.SHIPPED,
        "SHIPPED/runner_hunter_9230/9252", HunterSelf9462.FEATURE_RECIPE_9465, SHIPPED_N_9230, SHIPPED_MEAN_9230, SHIPPED_SE_9230, SHIPPED_2X_9230)
    private val pairedProducer9465 = shippedProducer9465.copy(source = HunterTape9384.Source9465.PAIRED)
    private class Coin(val mint: String, val bornMs: Long, @Volatile var paired: Boolean = false) {
        val bars = ArrayList<DoubleArray>()
        var open: DoubleArray? = null
        var openBucket = -1L
        val endpoints9499 = RunnerTapeClock9499()
        var crossed = 0
        var cutIdx = 0
        val cuts = arrayOfNulls<DoubleArray>(CUTS_S_9230.size)
        var dev: DoubleArray? = null
        val scored = ArrayList<Scored>(4)
        var picked = false
        var lastSeen = 0L
        var copyBits9377 = 0   // V5.0.9377 — copy thresholds already reached by the reference position
        var graded15m9383 = false   // V5.0.9383 — booked in the shadow book's 15-minute book
        var pick9465: Pick9230? = null
        var cut15AgeMs9570 = -1L   // V5.0.9570 — the coin's age when its 15 s facts were read (the first print past 15 s)
        // Guarded by RunnerHunter9230, not the coin monitor: pruning never reverses the coin -> record lock order.
        val pendingModels9465 = HashSet<ModelKey9465>()
    }
    private val pickSequence9311 = AtomicLong()
    class Pick9230(val atMs: Long, val decisionPxUsd: Double, val score: Double, val thrIdx: Int, val capSol: Double,
                   /** V5.0.9377 — a shadow-proven fire (setup match or copy): its own cell's record, not the hunter's. */
                   val shadow9377: HunterShadow9375.Proof? = null,
                   val receipt9465: HunterTape9384.Scored9465? = null, savedIdentity9465: Long? = null) {
        /** New picks keep their process-local sequence; a restored receipt keeps its original identity. */
        // superseded by V5.0.9465 — internal val dispatchIdentity9311 = pickSequence9311.incrementAndGet()
        internal val dispatchIdentity9311 = savedIdentity9465 ?: pickSequence9311.incrementAndGet()
        /** V5.0.9234 — the pick's bar close in SOL per token (its cap over the 1e9 pump supply). */
        val priceSol9234: Double get() = capSol / SUPPLY
        // Set only before publication. A later pick, prune or restore cannot change this pick's quote book.
        internal var pairedAtDispatch = receipt9465?.producer9465?.source == HunterTape9384.Source9465.PAIRED
            private set
        internal fun markPairedBeforeSeat() { pairedAtDispatch = true }
    }

    /**
     * V5.0.9234 §A_PICK_IS_DECIDED_WHILE_IT_IS_A_PICK — 00:55 report: heardToDecision9075 PRINT p50 never (155 of 184 never
     * decided), CREATE p50 239 s; launchPrints8942 notWatched=109 intakeAdmitted8945=2; INTAKE_LIQ_UNREAD_PROBATION_8418=334,
     * WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735=93, PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364=179. Read-only trace:
     * a pick was only seated in the registry (no TokenState), so it waited for DexScreener to list the pair and for the
     * supervisor (a printing coin cycled at most every 15 s), past its 30 s window. The walk-forward record prices that wait:
     * +21.8 % filled 10 s after the decision, +15.5 % at 20 s, +7.0 % at 30 s, -2.3 % at 70 s. BotService sets this hook.
     */
    const val ORIGIN_9234 = "RUNNER_PICK_9230"
    @Volatile var dispatch9234: ((String, Pick9230) -> Unit)? = null
    @Volatile internal var review9499: ((RunnerReview9499.Event) -> Unit)? = null
    private val dispatched9234 = AtomicLong()
    private val undispatched9234 = AtomicLong()

    private val coins = ConcurrentHashMap<String, Coin>()

    /** The verified, immutable birth used for this mint's own ten-second bars. No lookup outside the hunter. */
    internal fun barBirthMs(mint: String): Long = coins[mint]?.bornMs ?: 0L

    private val picks = ConcurrentHashMap<String, Pick9230>()
    private val chainTime9499 = AtomicLong(0L)
    private val chainNowMs: Long get() = chainTime9499.get()
    @Volatile private var lastSweepMs = 0L

    private val printsIn = AtomicLong(); private val notPump = AtomicLong(); private val nonSol = AtomicLong(); private val noBirth = AtomicLong()
    private val scoredN = AtomicLong(); private val picksN = AtomicLong(); private val producerOutlookAdvisory9564 = AtomicLong(); private val llmSkips = AtomicLong()

    /**
     * V5.0.9460 §THE_PICK_RUNS_ON_THE_CHAIN_CLOCK — owner, 12 Dec 23:31: "rebuild the fucking runner hunter and scanners"; R104: a
     * moment is buyable on the tape's own clock. The model's record is a fill measured from the bar's close on the chain clock:
     * +21.8 % filled 10 s after, +15.5 % at 20 s, +7.0 % at 30 s, -2.3 % at 70 s. A bar closed only when the tape delivered the
     * next print, and a pick's 30 s window counted from that moment: on the 22:18 report (5.0.9454) the tape ran sniper8748
     * tapeLag p50 20 s / p75 30 s / p90 60 s (latePrints 5,293 against livePrints 4,174), so a pick could be dispatched 20-60 s
     * after its bar closed and filled later still - the moments the record says lose. A pick whose bar closed more than
     * [PICK_MAX_LAG_MS_9460] ago on the chain clock when it is scored is not dispatched (V5.0.9570: each one a named row in HunterCoins9570, still graded on its
     * own coin's bars like every scored moment; the coin may still be picked at a later cap). Every pick's lag is reported.
     */
    internal const val PICK_MAX_LAG_MS_9460 = 15_000L
    // superseded by V5.0.9570 — latePicks9460 / lagHist9460 counted picks with no names; each pick is now a row in
    // HunterCoins9570 (full mint, lag, allowance, outcome) and this line counts those rows.
    /** Pure (V5.0.9460): a pick scored [lagMs] after its bar closed on the chain clock is still buyable. */
    internal fun pickFresh9460(lagMs: Long): Boolean = lagMs <= PICK_MAX_LAG_MS_9460
    internal fun lagLine9460(): String = HunterCoins9570.lagLine9570() + " " + lagLine9461()

    // ── V5.0.9461 §THE_PICK_LAG_IS_LEARNED — owner, 13 Dec 00:33: "everything is meant to be built from a first trade mindset and
    // then self improve from there. we seem to be locking in behaviour instead of it staying fluid." 9460 fixed the allowance at
    // 15 s. It is now the first-trade default only: every pick (bought or not) is graded at the price its lag would really have
    // paid (entry at the close of the bar its own lag reaches, not the next bar) on its own coin's bars, filed by lag bucket.
    // A bucket past the default opens once its own graded picks pay (n >= [LAG_MIN_N_9461], mean - SE > 0); a bucket inside the
    // default closes once its picks lose (n >= [LAG_MIN_N_9461], mean + SE < 0). The allowance is the end of the last open
    // bucket reached without a closed one. The record survives restarts. ──
    // V5.0.9724 — superseded as authority: other coins' picks no longer move the allowance (owner: no pooled record refuses a token).
    // The buckets are still graded and reported; the live limit is [PICK_MAX_LAG_MS_9460] on the pick's own clock.
    internal val LAG_EDGES_MS_9461 = longArrayOf(10_000L, 15_000L, 20_000L, 30_000L, 45_000L, 70_000L)
    internal const val LAG_MIN_N_9461 = 30
    private val lagRec9461 = Array(LAG_EDGES_MS_9461.size) { Rec9230() }
    internal fun lagBucket9461(lagMs: Long): Int = LAG_EDGES_MS_9461.indexOfFirst { lagMs < it }.let { if (it < 0) LAG_EDGES_MS_9461.size - 1 else it }

    /** Pure (V5.0.9461): the learned allowance from each bucket's (n, mean, se); [defaultMs] is the first-trade allowance. */
    internal fun allowedLagPure9461(defaultMs: Long, recs: List<Triple<Int, Double, Double>>): Long {
        var allowed = 0L
        for ((b, edge) in LAG_EDGES_MS_9461.withIndex()) {
            val (n, mean, se) = recs.getOrNull(b) ?: Triple(0, Double.NaN, Double.NaN)
            val graded = n >= LAG_MIN_N_9461 && mean.isFinite() && se.isFinite()
            val open = if (edge <= defaultMs) !(graded && mean + se < 0.0) else graded && mean - se > 0.0
            if (!open) break
            allowed = edge
        }
        return allowed
    }
    internal fun allowedLag9461(): Long = allowedLagPure9461(PICK_MAX_LAG_MS_9460,
        synchronized(this) { lagRec9461.map { Triple(it.n, it.mean, it.se) } })
    /** V5.0.9461 — the live test: a pick scored [lagMs] after its bar closed is buyable inside [allowMs] (V5.0.9724: never the pooled record). */
    internal fun pickFresh9461(lagMs: Long, allowMs: Long = PICK_MAX_LAG_MS_9460): Boolean = lagMs >= 0L && lagMs < allowMs
    private fun lagLine9461(): String = synchronized(this) {
        "pickLagLearned9461{allowMs=${PICK_MAX_LAG_MS_9460} pooledRecordOnly9724=${allowedLag9461()} " + LAG_EDGES_MS_9461.indices.joinToString(" ") { b ->
            val r = lagRec9461[b]; "<${LAG_EDGES_MS_9461[b] / 1000}s:n${r.n}/${if (r.n > 0) "%.1f".format(r.mean) else "-"}" } + "}"
    }
    /** V5.0.9461 — the hunter's graded picks counted in the owner's target bands (realised exit net, not the peak). */
    internal fun targetLine9461(): String = synchronized(this) {
        fun observed(r: Rec9230) = "targetObserved=${r.targetObserved9465} legacyUnknown=${(r.n - r.targetObserved9465).coerceAtLeast(0)} " +
            "observedWon25-200%=${r.targetWon25to2009465} observedOver200%=${r.targetWon200plus9465}"
        // superseded by V5.0.9465 — lifetime n beside 9461's new band counters was not a known target-band denominator.
        // Preserve the original n/raw counters; only observedWon/targetObserved form a supported rate.
        "hunterTarget9461{picks n${pickRec.n} ${observed(pickRec)} receiptV3SimulatedBands{won25-200%=${pickRec.win25to200} over200%=${pickRec.win200plus}} | " +
            "every first cross n${allRec.n} ${observed(allRec)} receiptV3SimulatedBands{won25-200%=${allRec.win25to200} over200%=${allRec.win200plus}} | " +
            "selfPicks9462 n${selfPickRec9462.n} ${observed(selfPickRec9462)} receiptV3SimulatedBands{won25-200%=${selfPickRec9462.win25to200} " +
            "over200%=${selfPickRec9462.win200plus}}} " + HunterSelf9462.line9462()
    }
    internal fun gradeLagForTest9461(lagMs: Long, net: Double) { synchronized(this) { lagRec9461[lagBucket9461(lagMs)].add(net, 0.0) } }
    private val seatedBy = ConcurrentHashMap<String, AtomicLong>()

    /** TradeTape8100, beside RunnerModel8861.onPrint8861: one witnessed pump.fun print, as the tape stores it. Never throws. */
    fun onPrint9230(mint: String, eventMs: Long, recvMs: Long, priceSol: Double, sol: Double, isBuy: Boolean) {
        if (!enabled9230) return
        try {
            if (!(priceSol > 0.0) || !priceSol.isFinite() || eventMs <= 0L) return
            printsIn.incrementAndGet()
            if (eventMs > recvMs || recvMs <= 0L) return
            if (eventMs > chainNowMs) chainTime9499.updateAndGet { maxOf(it, eventMs) }
            val c: Coin = coins[mint] ?: run {
                if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) { notPump.incrementAndGet(); return }
                // V5.0.9231 — superseded the skip: a Custom Pair coin (quoted in an xStock, wrapped BTC, another pump.fun coin,
                // USDC) is tracked and scored on its own SOL-converted bars, its picks kept in shadow under the paired record.
                val paired = try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) } catch (_: Throwable) { false }
                val born = CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs) ?: run { noBirth.incrementAndGet(); noBirth9416(mint); return }
                birthRecovery9499.resolved(mint)
                if (eventMs - born !in 0L..HOUR) return
                firstPrintAge9416(eventMs - born)
                if (coins.size >= MAX_COINS_9230) sweep9230(recvMs, force = true)
                if (coins.size >= MAX_COINS_9230) return
                if (paired) nonSol.incrementAndGet()
                coins.computeIfAbsent(mint) { Coin(mint, born, paired) }
                    .also { CopyLaunch9844.noteBorn9844(mint, born) }   // V5.0.9844 (R306, R307) — the launch's birth on its copy row
            }
            val finalized = synchronized(c) {
                val age = eventMs - c.bornMs
                if (age !in 0L..HOUR) return
                val bucket = age / BAR_MS_9230
                // superseded by V5.0.9570 — the dropped print was not counted: if (bucket < c.openBucket || (c.open == null && bucket == c.openBucket)) return
                if (bucket < c.openBucket || (c.open == null && bucket == c.openBucket)) { HunterCoins9570.noteOutOfOrder9570(); return }
                c.lastSeen = maxOf(c.lastSeen, recvMs)
                takeCuts(mint, c, age)
                var done: DoubleArray? = null
                val open = c.open
                if (open == null || bucket > c.openBucket) {
                    if (open != null) { c.bars.add(open); done = open
                        if (c.bars.size == 1) CopyLaunch9844.noteCap9844(mint, open[4] * SUPPLY) }   // V5.0.9844 (R306) — its opening cap (HunterCoins9570's cap1)
                    c.open = doubleArrayOf((bucket * BAR_MS_9230 / 1000L).toDouble(), priceSol, priceSol, priceSol, priceSol, 0.0, 0.0, 0.0, 0.0)
                    c.openBucket = bucket
                    c.endpoints9499.begin(eventMs)
                }
                c.endpoints9499.trade(c.open!!, eventMs, priceSol, isBuy, sol)
                // Score under the same coin lock as the append. A sweep or
                // second print must not replace the triggering bar before scoring.
                if (done != null) scoreClosed9499(c) else null
            }
            if (finalized != null) deliverClosed9499(mint, c, finalized)
            if (recvMs - lastSweepMs >= 1_000L) { lastSweepMs = recvMs; sweep9230(recvMs) }
        } catch (_: Throwable) {}
    }

    /** The fact cuts the export writes: the snapshot at the first print past each cut. */
    private fun takeCuts(mint: String, c: Coin, ageMs: Long) {
        while (c.cutIdx < CUTS_S_9230.size && ageMs > CUTS_S_9230[c.cutIdx] * 1000L) {
            val snap = try { LaunchFacts8840.snapshot8840(mint) } catch (_: Throwable) { null }
            if (snap != null) {
                if (c.cutIdx == 0) c.cut15AgeMs9570 = ageMs
                c.cuts[c.cutIdx] = factRow9230(snap.first)
                if (c.cutIdx == 0) CopyLaunch9844.noteBuyers9844(mint, snap.first.uniqueBuyers)   // V5.0.9844 (R307) — its 15 s buyers
                if (c.dev == null) c.dev = doubleArrayOf(snap.second.first.toDouble(), snap.second.second.toDouble(), snap.second.third.toDouble())
            }
            c.cutIdx++
        }
    }

    /** Pure: the fact row at the last cut at or before [sec] seconds of life, or null. */
    private fun factAt(c: Coin, sec: Double): DoubleArray? {
        var out: DoubleArray? = null
        for (k in CUTS_S_9230.indices) if (CUTS_S_9230[k] <= sec && c.cuts[k] != null) out = c.cuts[k]
        return out
    }

    private data class Closed9499(val index: Int, val firstCross: Boolean, val pick: Pick9230?)

    // Caller owns the coin. Registry, LLM and launch callbacks run after release.
    private fun scoreClosed9499(c: Coin, observedAtMs9465: Long = System.currentTimeMillis(),
                                solUsd9465: Double? = null): Closed9499? {
        val m = model9230() ?: return null
        var pick: Pick9230? = null
        var firstCross = false
        val i = c.bars.size - 1
        if (i < 0) return null
        val close = c.bars[i][4]
        val cap = close * SUPPLY
        for (t in THR_SOL_9230.indices) {
            if (c.crossed and (1 shl t) != 0 || cap < THR_SOL_9230[t]) continue
            c.crossed = c.crossed or (1 shl t)
            if (t == LLM_LEVEL_9252) firstCross = true
            // V5.0.9765 — the same 45 readings and score, from the Rust core once this phone has proven it bit for bit
            val read9765 = NativeHunter9765.read(m, c.bars, t, factAt(c, c.bars[i][0] + 10.0), c.dev)
            val x = read9765.x
            val score = read9765.score
            scoredN.incrementAndGet()
            // V5.0.9462 — the self-trained trees serve the pick while their walk-forward on this tape says they select
            val self9462: HunterSelf9462.Self9462? = if (c.paired) null else synchronized(this) {
                HunterSelf9462.serving9462()?.also { retainProducer9465(c, it.producer9465) }
            }
            val actualScore9465 = self9462?.model?.predict(x) ?: score
            val actualCut9465 = self9462?.cut ?: m.cut
            val isPick = actualScore9465 >= actualCut9465 && !c.picked
            // V5.0.9460 — the pick's clock is the chain's: a bar the tape delivered late is a moment already gone
            val decisionMs9465 = c.bornMs + (c.bars[i][0] * 1000.0).toLong() + BAR_MS_9230
            // superseded by V5.0.9465 — val lag9460 = System.currentTimeMillis() - (c.bornMs + (c.bars[i][0] * 1000.0).toLong() + BAR_MS_9230)
            val lag9460 = observedAtMs9465 - decisionMs9465
            // V5.0.9724 — the pick's own clock decides. The allowance used to be learned from every coin's past picks pooled by lag
            // (allowedLag9461); on the phone that average had closed all buckets, allowMs=0, and no hunter pick was sent at all.
            val allow9570 = PICK_MAX_LAG_MS_9460
            val timely9465 = pickFresh9461(lag9460, allow9570) // one allowance for every pick, frozen also for counterfactual scores
            // superseded by V5.0.9465 — val late9460 = isPick && !pickFresh9461(lag9460)
            val late9460 = isPick && !timely9465   // same allowance, frozen once for this exact scored receipt
            if (isPick) {   // V5.0.9570 — every pick, on time or late, is its own row (replaces noteLag9460 / latePicks9460)
                val solUsd9570 = solUsd9465 ?: com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
                HunterCoins9570.notePick9570(HunterCoins9570.Pick9570(c.mint, c.bornMs, decisionMs9465, observedAtMs9465, lag9460, allow9570,
                    actualScore9465, actualCut9465, cap, close * (if (solUsd9570 > 0.0) solUsd9570 else Double.NaN), timely9465,
                    if (self9462 != null) "HUNTER_SELF" else "HUNTER"))
            }
            // superseded by V5.0.9465 — Scored(..., if (isPick) lag else 0, ..., self != null) could not survive restart or bind a generation.
            val receipt = Scored(i, t, score, isPick, lag9460.coerceAtLeast(0L), x,
                self9462?.producer9465 ?: if (c.paired) pairedProducer9465 else shippedProducer9465,
                decisionMs9465, observedAtMs9465, actualScore9465, actualCut9465,
                "$receiptGeneration9465:${receiptSequence9465.incrementAndGet()}", timely9465, false)
            c.scored.add(receipt)
            if (isPick && !late9460 && pick == null) {
                c.picked = true
                val solUsd = solUsd9465 ?: com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
                pick = Pick9230(observedAtMs9465, close * (if (solUsd > 0.0) solUsd else Double.NaN), actualScore9465, t, cap, receipt9465 = receipt)
                c.pick9465 = pick
            }
        }
        return Closed9499(i, firstCross, pick)
    }

    // Only schedule an ordinary read when no armed or proven shadow pick owns
    // this bar. Do not write picks, opportunities, candidate evidence or prices.
    private fun reviewClosed9499(c: Coin, index: Int) {
        val submit = review9499 ?: return
        if (index < 1) return
        val e = synchronized(c) {
            if (!ordinaryReviewAvailable(c) || c.bars.lastIndex != index || c.bars[index][0] > 110.0) return
            RunnerReview9499.live.signal(c.mint, c.bornMs, c.bars[index - 1], c.bars[index], System.currentTimeMillis())
        } ?: return
        if (reviewCurrent9499(e, System.currentTimeMillis())) submit(e)
    }

    // A shadow-only model pick is not a trade and must not consume a real breakout review.
    private fun ordinaryReviewAvailable(c: Coin): Boolean = !c.picked ||
        (c.paired && c.pick9465?.receipt9465?.dispatched9465 == false && !picks.containsKey(c.mint))

    internal fun marketForReview(mint: String, paired: Boolean, now: Long): Boolean {
        if (com.lifecyclebot.network.MayhemMark9726.banned(mint)) return false
        val markets = com.lifecyclebot.network.MarketKey9107
        val market = markets.of9107(mint)
        if (!paired) return market == markets.PUMP_SOL || market == markets.PUMP_SOL_NS
        if (!markets.paired9107(market)) return false
        val q = com.lifecyclebot.network.QuoteTruth8952
        val quote = q.quoteMintOf9105(mint) ?: return false
        // Eligibility to read only. Never use this cached conversion as an order price.
        return quote != mint && q.pairRate9290(quote, now).let { it.isFinite() && it > 0.0 }
    }

    internal fun reviewCurrent9499(e: RunnerReview9499.Event, now: Long): Boolean {
        if (!e.fresh(now) || RunnerLlm9230.filters9230(e.mint) || activePickAt(e.mint, now) != null) return false
        val c = coins[e.mint] ?: return false
        if (c.bornMs != e.birth || !marketForReview(e.mint, pairedNow9231(c), now)) return false
        return synchronized(c) {
            val last = c.bars.lastOrNull() ?: return@synchronized false
            ordinaryReviewAvailable(c) && c.bornMs + last[0].toLong() * 1_000L + BAR_MS_9230 == e.close &&
                last[4] > e.high && (c.open?.get(4) ?: last[4]) > e.high
        }
    }

    private fun deliverClosed9499(mint: String, c: Coin, closed: Closed9499) {
        val firstCross = closed.firstCross
        val pick = closed.pick
        if (pick == null && synchronized(c) { closed.index != c.bars.lastIndex }) return
        if (firstCross && !c.paired) RunnerLlm9230.request9230(mint, c.bornMs)
        val p = pick ?: shadowFire9377(mint, c) ?: return reviewClosed9499(c, closed.index)
        if (p.shadow9377 != null) { dispatchPick9377(mint, p); return }
        if (pairedNow9231(c)) {
            // V5.0.9764 (R240) — R155 for a paired coin too: its own score on its own SOL-converted bars dispatches it. The record of
            // other paired coins' picks still grades and prints; it was a veto on every one of them (superseded: PAIRED_BOOK_UNARMED).
            if (!ownScore9561(p.score)) {
                HunterCoins9570.noteHeld9570(mint, p.atMs, "OWN_SCORE_OUTSIDE_BAND_R155")
                return reviewClosed9499(c, closed.index)
            }
            if (!pairedArmed9231()) pairedShadowPicks.incrementAndGet()
            p.markPairedBeforeSeat()
        } else {
            // R155 must apply at seating as well as activePick9311. The pooled
            // producer book is a diagnostic, not another coin's dispatch veto.
            if (!ownScore9561(p.score)) HunterCoins9570.noteHeld9570(mint, p.atMs, "OWN_SCORE_OUTSIDE_BAND_R155")
            if (!ownScore9561(p.score)) return
            if (!armedProducer9465(p.receipt9465?.producer9465)) producerOutlookAdvisory9564.incrementAndGet()
        }
        if (RunnerLlm9230.filters9230(mint)) HunterCoins9570.noteHeld9570(mint, p.atMs, "LLM_FILTER")
        if (RunnerLlm9230.filters9230(mint)) { llmSkips.incrementAndGet(); return }
        dispatchPick9377(mint, p)
    }

    /**
     * V5.0.9377 §THE_SHADOW_FIRES_LIVE_WHERE_IT_HAS_PROVEN_ITSELF — owner, 10 Dec 20:13: "build out all ten and the new 7 points".
     * At each bar close of a SOL-quoted tracked coin not yet picked: (1) the setup match — the coin has just reached an entry
     * arm's moment (W+1 at its first bar, W+2 / W+3 / W+4 / W+7, or a 35 / 45 / 60 / 100 SOL crossing) and HunterShadow9375 proves
     * that arm's best exit (n >= 60, mean - 2 SE > 0 at live costs, recent ring not losing); (2) the copy — the reference shadow
     * position (bought at bar 1) has just first reached +25 / +50 / +100 / +200 % and that threshold x age cell is proven. The
     * fire is a pick carrying its own cell's record, dispatched through the pick path (same band, window and gates; R23's one
     * dispatch per fire key), at most [SHADOW_FIRES_PER_MIN_9377] a minute. Nothing fires until a cell is proven.
     */
    private const val SHADOW_FIRES_PER_MIN_9377 = 2
    private val fireWindow9377 = java.util.concurrent.ConcurrentLinkedDeque<Long>()

    private fun shadowFire9377(mint: String, c: Coin): Pick9230? {
        if (!enabled9230 || picks.containsKey(mint)) return null
        val snap = synchronized(c) {
            if (c.picked || c.paired || c.bars.isEmpty()) return null
            val i = c.bars.size - 1
            val close = c.bars[i][4]
            val newCross = c.scored.lastOrNull { it.barIdx == i }?.thrIdx
            val bar = c.bars[i]
            val closedAt = c.bornMs + (bar[0] * 1000.0).toLong() + BAR_MS_9230
            // No pooled lag extension for shadow copies. Use the existing first-trade window.
            if (System.currentTimeMillis() - closedAt !in 0L..PICK_MAX_LAG_MS_9460) return null
            val copyK = HunterShadow9375.freshCopy9470(c.bars, c.copyBits9377)
            if (copyK >= 0) c.copyBits9377 = c.copyBits9377 or (1 shl copyK)
            Triple(i, close, Triple(newCross, copyK, HunterShadow9375.copyAge9470(bar)))
        }
        val (i, close, cross) = snap
        val (newCross, copyK, copyAge) = cross
        val entryArm = when (i) { 0 -> 0; 1 -> 1; 2 -> 2; 3 -> 3; 6 -> 4; else -> null }
        val levelArm = when (newCross) { 1 -> 5; 2 -> 6; 3 -> 7; 4 -> 8; else -> null }
        // A current cap crossing is more specific than the generic watch arm on the same close.
        val proof = levelArm?.let { HunterShadow9375.provenEntry9377(it) }
            ?: entryArm?.let { HunterShadow9375.provenEntry9377(it) }
            ?: copyK.takeIf { it >= 0 }?.let { k -> HunterShadow9375.provenCopy9377(k, copyAge) }
            ?: return null
        val now = System.currentTimeMillis()
        synchronized(fireWindow9377) {
            while (fireWindow9377.peekFirst()?.let { now - it > 60_000L } == true) fireWindow9377.pollFirst()
            if (fireWindow9377.size >= SHADOW_FIRES_PER_MIN_9377) return null
            fireWindow9377.addLast(now)
        }
        synchronized(c) {
            if (c.picked || c.paired || c.bars.lastIndex != i) return null
            val closedAt = c.bornMs + (c.bars[i][0] * 1000.0).toLong() + BAR_MS_9230
            if (now - closedAt !in 0L..PICK_MAX_LAG_MS_9460) return null
            c.picked = true
        }
        HunterShadow9375.noteFire9377(proof.cell)
        val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        return Pick9230(now, close * (if (solUsd > 0.0) solUsd else Double.NaN), Double.NaN, -1, close * SUPPLY, proof)
    }

    // ── V5.0.9416 §THE_HUNTERS_CLOCK_FROM_PICK_TO_FILL — owner, 11 Dec 05:09 ("work thru every item"; Base44 P0-7). The model's
    //    edge is a clock: picks filled 10 s after the decision bar paid +21.8 %, 20 s +15.5 %, 30 s +7.0 %, 70 s -2.3 % (walk-
    //    forward, this file's header). Live, the counters stop at the first labeler verdict (countersStage=FIRST_LABELER_VERDICT_
    //    NOT_FDG_OR_FILL) and the 05:08 report's live fills ran decision -> fill p50 28.3 s, heard -> fill 76.6 s: whether a pick is
    //    filled inside its paying window was never measured. Also: noBirth counted prints (2,929 in 10 min), not coins, and a
    //    coin first heard well after its first bar is scored on cumulative features (buys, run-up, low since birth) that miss
    //    its start. Measurement plus one read: each live fill of a pick is timed from the pick (p50 / p90 and inside 10 / 20 /
    //    30 / 70 s); noBirth is counted by coin and the coin's birth is asked once (TokenBirthHydrator7441, off the print
    //    thread) so its later prints can be tracked; the first tracked print's age after birth is bucketed (a first print past
    //    the first bar means the hunter joined late). Nothing a pick decides changes. ──
    private val noBirthCoins9416 = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val birthAsked9416 = AtomicLong(0L)
    private val firstPrintAge9416 = LongArray(5)   // <10 s, <30 s, <60 s, <300 s, later
    private val pickFills9416 = java.util.concurrent.ConcurrentLinkedDeque<Long>()

    private val birthRecovery9499 = HunterBirthRequests9499()

    private fun noBirth9416(mint: String) {
        // The distinct-mint counter must never act as a permanent refusal.
        when (birthRecovery9499.claim(mint, System.currentTimeMillis())) {
            HunterBirthRequests9499.Result.WAIT, HunterBirthRequests9499.Result.PACED -> return
            else -> Unit
        }
        if (noBirthCoins9416.size > 20_000) noBirthCoins9416.clear()
        noBirthCoins9416.add(mint)
        birthAsked9416.incrementAndGet()
        try { TokenBirthHydrator7441.request(mint) } catch (_: Throwable) {}
    }

    /** Pure: the bucket of a first tracked print [ageMs] after birth. */
    internal fun ageBucket9416(ageMs: Long): Int = when { ageMs < 10_000L -> 0; ageMs < 30_000L -> 1; ageMs < 60_000L -> 2; ageMs < 300_000L -> 3; else -> 4 }

    private fun firstPrintAge9416(ageMs: Long) { synchronized(firstPrintAge9416) { firstPrintAge9416[ageBucket9416(ageMs)]++ } }

    /** HeardClock9075.filled9080: a live buy of [mint] landed at [atMs]; timed from its pick when it was one. */
    fun filled9416(mint: String, atMs: Long) {
        val p = picks[mint] ?: return
        val d = atMs - p.atMs
        if (d !in 0L..HOUR) return
        pickFills9416.addLast(d)
        HunterCoins9570.noteLanded9570(mint, atMs)   // V5.0.9570 — the pick's own row says it landed
        while (pickFills9416.size > 500) pickFills9416.pollFirst()
    }

    internal fun line9416(): String {
        val w = pickFills9416.toList().sorted()
        fun q(f: Double) = if (w.isEmpty()) "-" else "${w[((w.size - 1) * f).toInt()] / 1000}s"
        fun within(s: Long) = w.count { it <= s * 1000L }
        val a = synchronized(firstPrintAge9416) { firstPrintAge9416.copyOf() }
        return "pickToFill9416{n=${w.size} p50=${q(0.5)} p90=${q(0.9)} in10s=${within(10)} in20s=${within(20)} in30s=${within(30)} in70s=${within(70)}} " +
            "noBirthCoins9416=${noBirthCoins9416.size} birthAsked9416=${birthAsked9416.get()} ${birthRecovery9499.line()} firstPrintAge9416{<10s=${a[0]} <30s=${a[1]} <60s=${a[2]} <5m=${a[3]} later=${a[4]}}"
    }

    /** The pick path: seat, ask the tape, dispatch (V5.0.9377: shared by the hunter's picks and the shadow's fires). */
    private fun dispatchPick9377(mint: String, p: Pick9230) {
        picks[mint] = p
        picksN.incrementAndGet()
        try { EarlyDesk9600.onSignal(mint, "RUNNER_HUNTER", System.currentTimeMillis(), ownPass = dispatch9234 != null) } catch (_: Throwable) {}   // V5.0.9600
        try {
            val rt = com.lifecyclebot.engine.BotRuntimeController.snapshot()
            com.lifecyclebot.engine.DecisionEpisode8535.noteRunnerPick9326(mint, p.atMs, p.dispatchIdentity9311,
                p.decisionPxUsd, if (rt.paperMode) "PAPER" else "LIVE", rt.runtimeGeneration)
        } catch (_: Throwable) {}
        if (picks.size > 5_000) picks.entries.removeIf { p.atMs - it.value.atMs > 6L * HOUR }
        val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        val how = try { com.lifecyclebot.engine.GlobalTradeRegistry.seatFloorCross8856(mint, p.capSol * maxOf(solUsd, 0.0), p.atMs) } catch (_: Throwable) { "ERROR" }
        seatedBy.computeIfAbsent(how.substringBefore(':')) { AtomicLong() }.incrementAndGet()
        try { com.lifecyclebot.network.HeliusCurveTape8354.ask8354(mint, p.atMs) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("RUNNER_HUNTER_PICK_9230_T${p.thrIdx}") } catch (_: Throwable) {}
        // V5.0.9234 — the pick is run through the full pipeline now (BotService: a row priced at the pick's own bar, then the
        //    fast lane on the armed reserve); the registry seat alone left it waiting on the supervisor and DexScreener.
        val go = dispatch9234
        if (go != null) {
            p.receipt9465?.dispatched9465 = true // attempt, not a wallet fill; the original identity is never renewed
            // V5.0.9570 — the pick's row says it was sent; a shadow fire gets its own row
            val sentMs9570 = System.currentTimeMillis()
            HunterCoins9570.noteSent9570(mint, p.atMs, sentMs9570, p.shadow9377?.let { sh -> {
                HunterCoins9570.Pick9570(mint, coins[mint]?.bornMs ?: 0L, p.atMs, p.atMs, 0L, 0L, Double.NaN, Double.NaN, p.capSol, p.decisionPxUsd,
                    true, "SHADOW:${sh.cell}") } })
            dispatched9234.incrementAndGet()
            try { com.lifecyclebot.engine.DecisionEpisode8535.noteRunnerDispatch9326(mint, p.atMs, p.dispatchIdentity9311,
                "CALLBACK_INVOKED", System.currentTimeMillis()) } catch (_: Throwable) {}
            try {
                go(mint, p)
            } catch (_: Throwable) {
                try { com.lifecyclebot.engine.DecisionEpisode8535.noteRunnerDispatch9326(mint, p.atMs, p.dispatchIdentity9311,
                    "CALLBACK_THROWN", System.currentTimeMillis()) } catch (_: Throwable) {}
            }
        } else {
            undispatched9234.incrementAndGet()
            try { com.lifecyclebot.engine.DecisionEpisode8535.noteRunnerDispatch9326(mint, p.atMs, p.dispatchIdentity9311,
                "CALLBACK_ABSENT", System.currentTimeMillis()) } catch (_: Throwable) {}
        }
    }

    /** V5.0.9570 — is [mint] still on the hunter's books (inside its first hour)? */
    internal fun tracked9570(mint: String): Boolean = coins.containsKey(mint)

    /** Closes bars the chain clock has passed and grades coins past their hour. Bounded by the tracked set. */
    internal fun sweep9230(nowMs: Long, force: Boolean = false) {
        val chainNow = chainNowMs
        for ((mint, c) in coins) {
            var closed: Closed9499? = null
            var grade = false
            var snap15m9383: Triple<List<DoubleArray>, Map<Int, Int>, Int?>? = null
            synchronized(c) {
                val o = c.open
                if (o != null && chainNow > 0L && chainNow - c.bornMs >= (c.openBucket + 1) * BAR_MS_9230) {
                    c.bars.add(o); c.open = null; closed = scoreClosed9499(c)
                }
                if (chainNow - c.bornMs > HOUR + BAR_MS_9230 || (force && nowMs - c.lastSeen > 10L * 60_000L)) grade = true
                // V5.0.9383 — the 15-minute book: graded inside the session the coin was born in (a restart drops the hour book's coins)
                if (!c.graded15m9383 && chainNow - c.bornMs > HunterShadow9375.QUARTER_MS_9383 + BAR_MS_9230 && c.bars.size >= 3 && !pairedNow9231(c)) {
                    c.graded15m9383 = true
                    snap15m9383 = Triple(window9470(c.bars, HunterShadow9375.QUARTER_MS_9383), c.scored.associate { it.thrIdx to it.barIdx }, c.scored.firstOrNull { it.pick }?.barIdx)
                }
            }
            snap15m9383?.let { HunterShadow9375.grade15m9383(it.first, it.second, it.third) }
            closed?.let { deliverClosed9499(mint, c, it) }
            if (grade && coins.remove(mint, c)) grade9230(c)
        }
        saveSoon9384(nowMs)
    }

    // ── V5.0.9384 — the tracked coins outlive a restart (HunterTape9384) ──
    @Volatile private var lastTapeSaveMs9384 = 0L
    private val tapeSaving9384 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val tapeSaves9384 = AtomicLong(); private val tapeRestored9384 = AtomicLong(); private val tapeStale9384 = AtomicLong()
    private val tapeIo9384: java.util.concurrent.ExecutorService by lazy {
        com.lifecyclebot.util.IdleThreads9728.single { r -> Thread(r, "hunter-tape-9384").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }

    internal fun enqueueTapeIo9465(work: () -> Unit) { tapeIo9384.execute(work) }

    /** Every [HunterTape9384.SAVE_EVERY_MS_9384]: the tracked coins' closed bars and crossings, written off the print thread. */
    private fun saveSoon9384(nowMs: Long) {
        if (nowMs - lastTapeSaveMs9384 < HunterTape9384.SAVE_EVERY_MS_9384 || !tapeSaving9384.compareAndSet(false, true)) return
        lastTapeSaveMs9384 = nowMs
        try {
            tapeIo9384.execute {
                try {
                    val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
                    if (ctx != null) {
                        // superseded by V5.0.9465 — four-field scored projection and openBucket-1 lost the actual continuation state.
                        val snap = coins.values.map { snapshotCoin9465(it) }
                        val tmp = java.io.File(ctx.filesDir, HunterTape9384.FILE_9384 + ".tmp")
                        java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 64 * 1024)).use {
                            HunterTape9384.write(it, System.currentTimeMillis(), chainNowMs, snap)
                        }
                        if (tmp.renameTo(java.io.File(ctx.filesDir, HunterTape9384.FILE_9384))) tapeSaves9384.incrementAndGet()
                    }
                } catch (_: Throwable) {} finally { tapeSaving9384.set(false) }
            }
        } catch (_: Throwable) { tapeSaving9384.set(false) }
    }

    /** At start: the coins saved within [HunterTape9384.MAX_GAP_MS_9384] go back on the books; an older save is dropped. */
    private fun restore9384(ctx: android.content.Context) {
        try {
            val f = java.io.File(ctx.applicationContext.filesDir, HunterTape9384.FILE_9384)
            if (!f.exists()) return
            val r = java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f), 64 * 1024)).use { HunterTape9384.read(it) } ?: return
            if (!HunterTape9384.restorable(r.savedAtMs, System.currentTimeMillis())) { tapeStale9384.addAndGet(r.coins.size.toLong()); return }
            chainTime9499.updateAndGet { maxOf(it, r.chainNowMs) }
            val largest = r.coins.mapNotNull { it.pick9465?.dispatchIdentity }.maxOrNull() ?: 0L
            pickSequence9311.accumulateAndGet(largest) { a, b -> maxOf(a, b) }
            for (s in r.coins) {
                if (coins.size >= MAX_COINS_9230 || coins.containsKey(s.mint)) continue
                // superseded by V5.0.9465 — Scored(...four fields) assigned unknown lag=0/source=SHIPPED and omitted cuts/dev/open.
                val c = coinFromSnapshot9465(s)
                if (coins.putIfAbsent(s.mint, c) == null) {
                    retainPendingCoin9465(c)
                    tapeRestored9384.incrementAndGet()
                    c.pick9465?.let { p ->
                        if (System.currentTimeMillis() - p.atMs in 0L..FIRE_WINDOW_MS_9230 && p.receipt9465?.dispatched9465 == true) {
                            if (c.paired) p.markPairedBeforeSeat()
                            picks.putIfAbsent(s.mint, p) // preserve the original remaining window; do not redispatch
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun snapshotCoin9465(c: Coin): HunterTape9384.Saved = synchronized(c) {
        val scores = c.scored.map { it.snapshot9465() }
        val p = c.pick9465
        HunterTape9384.Saved(c.mint, c.bornMs, c.paired, c.crossed, c.picked, c.copyBits9377, c.graded15m9383, c.lastSeen,
            c.openBucket, c.bars.map { it.copyOf() }, scores.map { doubleArrayOf(it.barIdx.toDouble(), it.thrIdx.toDouble(), it.score, if (it.pick) 1.0 else 0.0) },
            scores, c.cutIdx, c.cuts.map { it?.copyOf() }, c.dev?.copyOf(), c.open?.copyOf(),
            p?.receipt9465?.receipt9465?.let { HunterTape9384.Pick9465(p.atMs, p.decisionPxUsd, p.score, p.thrIdx, p.capSol, p.dispatchIdentity9311, it) })
    }

    private fun coinFromSnapshot9465(s: HunterTape9384.Saved): Coin {
        val c = Coin(s.mint, s.bornMs, s.paired)
        c.bars.addAll(s.bars.map { it.copyOf() }); c.openBucket = s.openBucket; c.open = s.open9465?.copyOf()
        if (c.open != null) c.endpoints9499.restore(s.lastSeen)
        c.crossed = s.crossed; c.picked = s.picked; c.copyBits9377 = s.copyBits; c.graded15m9383 = s.graded15m; c.lastSeen = s.lastSeen
        c.cutIdx = s.cutIdx9465?.coerceIn(0, CUTS_S_9230.size) ?: CUTS_S_9230.size // legacy unknown cuts stay unknown
        for (k in c.cuts.indices) c.cuts[k] = s.cuts9465.getOrNull(k)?.copyOf()
        c.dev = s.dev9465?.copyOf()
        if (s.scored9465.isNotEmpty()) c.scored.addAll(s.scored9465.map { it.snapshot9465() })
        else for (x in s.scored) c.scored.add(Scored(x[0].toInt(), x[1].toInt(), x[2], x[3] != 0.0))
        s.pick9465?.let { p ->
            c.scored.firstOrNull { it.receipt9465 == p.receipt }?.let { score ->
                // Older tape snapshots duplicated the shipped comparator in p.score. Only the
                // bound scored receipt knows which model actually selected this pick.
                val selectedScore = score.actualScore9465
                if (score.pick && score.thrIdx == p.thrIdx && score.producer9465 != null &&
                    selectedScore != null && selectedScore.isFinite()) {
                    c.pick9465 = Pick9230(p.atMs, p.priceUsd, selectedScore, p.thrIdx, p.capSol,
                        receipt9465 = score, savedIdentity9465 = p.dispatchIdentity)
                }
            }
        }
        return c
    }

    internal fun roundTripStateForTest9465(s: HunterTape9384.Saved): HunterTape9384.Saved = snapshotCoin9465(coinFromSnapshot9465(s))
    internal fun scoreStateForTest9465(s: HunterTape9384.Saved, observedMs: Long): HunterTape9384.Saved {
        val c = coinFromSnapshot9465(s)
        try { synchronized(c) { scoreClosed9499(c, observedMs, solUsd9465 = 100.0) }; return snapshotCoin9465(c) }
        finally { releasePendingCoin9465(c) }
    }
    internal fun gradeStateForTest9465(s: HunterTape9384.Saved, availableMs: Long) { grade9230(coinFromSnapshot9465(s), availableMs, notify9465 = false) }

    // ── the forward record ──────────────────────────────────────────────────────────────────────────────────

    internal class Rec9230 { var n = 0; var sum = 0.0; var sq = 0.0; var best = Double.NEGATIVE_INFINITY; var twoX = 0
        var win25to200 = 0; var win200plus = 0   // V5.0.9461 — the owner's target bands, on the realised exit net
        // Lifetime n predates the 9461 band counters. Never infer their denominator from the old wins alone.
        var targetObserved9465 = 0; var targetWon25to2009465 = 0; var targetWon200plus9465 = 0
        fun add(v: Double, peak: Double) { n++; sum += v; sq += v * v; if (v > best) best = v; if (peak >= 1.0) twoX++
            if (v > 200.0) win200plus++ else if (v >= 25.0) win25to200++
            targetObserved9465++
            if (v > 200.0) targetWon200plus9465++ else if (v >= 25.0) targetWon25to2009465++ }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        val exBest: Double get() = if (n > 1) (sum - best) / (n - 1) else Double.NaN
    }
    private val priorPick9468 = Rec9230()
    private val pickRec = Rec9230()
    // Preserve a pre-upgrade loss brake and conservative prior until the new book matures.
    private fun shippedBook9468(): Rec9230 =
        if (pickRec.n < MIN_FORWARD_N_9230 && priorPick9468.n >= MIN_FORWARD_N_9230) priorPick9468 else pickRec
    private val allRec = Rec9230()
    private val selfPickRec9462 = Rec9230()   // V5.0.9462 — retained aggregate diagnostic, never another generation's authority
    private data class ModelKey9465(val source: HunterTape9384.Source9465, val generation: String, val recipe: String)
    private fun modelKey9465(m: HunterTape9384.Model9465) = ModelKey9465(m.source, m.generation, m.featureRecipe)
    private class ModelRecord9465(val record: Rec9230 = Rec9230(), var lastGradeMs: Long = 0L)
    private val modelRecs9465 = LinkedHashMap<ModelKey9465, ModelRecord9465>()
    private val pendingModelPins9465 = HashMap<ModelKey9465, Int>()
    internal const val MAX_INACTIVE_MODELS_9465 = 64
    internal const val INACTIVE_MODEL_AGE_MS_9465 = 7L * 24L * HOUR
    private val legacyUnknownRec9465 = Rec9230()
    private data class GradeKey9465(val mint: String, val bornMs: Long, val firstReceipt: String)
    private val graded9465 = LinkedHashSet<GradeKey9465>()

    /** Only inactive evidence expires. Current/pending generations retain their own complete record, never another one's.
     * The inactive budget is 64 books; protected books are bounded by the existing 1,500 coins x 11 crossings plus the
     * current model and original 30-second fires. These are storage bounds, not a trading or model-promotion rule. */
    private fun retainProducer9465(c: Coin, producer: HunterTape9384.Model9465) = synchronized(this) {
        if (producer.source == HunterTape9384.Source9465.SELF) {
            val key = modelKey9465(producer)
            if (c.pendingModels9465.add(key)) pendingModelPins9465[key] = (pendingModelPins9465[key] ?: 0) + 1
        }
    }
    private fun retainPendingCoin9465(c: Coin) {
        val producers = synchronized(c) { c.scored.mapNotNull { it.producer9465 } }
        synchronized(this) { producers.forEach { retainProducer9465(c, it) } }
    }
    private fun releasePendingCoin9465(c: Coin) = synchronized(this) {
        for (key in c.pendingModels9465) {
            val left = (pendingModelPins9465[key] ?: 0) - 1
            if (left > 0) pendingModelPins9465[key] = left else pendingModelPins9465.remove(key)
        }
        c.pendingModels9465.clear()
    }
    internal fun pruneModelRecords9465(nowMs: Long) = synchronized(this) {
        val current = HunterSelf9462.serving9462()?.producer9465?.let(::modelKey9465)
        // Retained live-fire payloads are read atomically from the existing map; no coin monitor is taken here.
        val firing = picks.values.asSequence().filter { nowMs - it.atMs in 0L..FIRE_WINDOW_MS_9230 }
            .mapNotNull { it.receipt9465?.producer9465?.takeIf { p -> p.source == HunterTape9384.Source9465.SELF }?.let(::modelKey9465) }.toSet()
        fun protected(key: ModelKey9465) = key == current || key in pendingModelPins9465 || key in firing
        val inactive = modelRecs9465.entries.filter { !protected(it.key) }.sortedBy { it.value.lastGradeMs }
        var kept = inactive.size
        for ((key, book) in inactive) {
            val expired = book.lastGradeMs > 0L && nowMs - book.lastGradeMs > INACTIVE_MODEL_AGE_MS_9465
            if (expired || kept > MAX_INACTIVE_MODELS_9465) { modelRecs9465.remove(key); kept-- }
        }
    }
    internal fun retainPendingForTest9465(s: HunterTape9384.Saved): () -> Unit {
        val c = coinFromSnapshot9465(s); retainPendingCoin9465(c); return { releasePendingCoin9465(c) }
    }
    internal fun modelGenerationsForTest9465(): Set<String> = synchronized(this) { modelRecs9465.keys.map { it.generation }.toSet() }


    internal fun forwardForTest9465(producer: HunterTape9384.Model9465?): Triple<Int, Double, Double> = synchronized(this) {
        val rec = when (producer?.source) {
            HunterTape9384.Source9465.SELF -> modelRecs9465[modelKey9465(producer)]?.record
            HunterTape9384.Source9465.SHIPPED -> pickRec
            HunterTape9384.Source9465.PAIRED -> pairedPickRec
            else -> legacyUnknownRec9465
        }
        Triple(rec?.n ?: 0, rec?.mean ?: Double.NaN, rec?.se ?: Double.NaN)
    }
    internal fun lagSamplesForTest9465(): Int = synchronized(this) { lagRec9461.sumOf { it.n } }

    /** First retained close strictly after receipt. Missing buckets must not
     * count as trades. Require another completed bar to observe an outcome. */
    internal fun entry9468(bars: List<DoubleArray>, born: Long, s: HunterTape9384.Scored9465, available: Long): Int {
        val observed = s.observedMs9465 ?: return -1
        val decision = s.decisionMs9465 ?: return -1
        if (born <= 0L || decision < born || observed < decision || available < observed ||
            s.lagMs9461 != observed - decision || s.barIdx !in bars.indices) return -1
        var prior = -1L
        var entry = -1
        for (i in s.barIdx until bars.size) {
            val b = bars[i]
            if (b.size < 5 || !b[0].isFinite() || b[0] < 0.0 || b[0] % 10.0 != 0.0 ||
                !b[4].isFinite() || b[4] <= 0.0 || !b[2].isFinite() || !b[3].isFinite() ||
                b[3] <= 0.0 || b[4] !in b[3]..b[2]) return -1
            val end = (b[0] * 1000.0).toLong() + BAR_MS_9230
            if (end <= prior || end > available - born) return -1
            if (i == s.barIdx && end != decision - born) return -1
            if (entry < 0 && end > observed - born) entry = i
            prior = end
        }
        return if (entry < bars.lastIndex) entry else -1
    }

    // Bars are labelled by bucket START in seconds from birth. A mark is usable at its close.
    internal fun window9470(bars: List<DoubleArray>, durationMs: Long): List<DoubleArray> =
        bars.takeWhile { it.isNotEmpty() && it[0] >= 0.0 && it[0] * 1000.0 + BAR_MS_9230 <= durationMs }

    internal data class Exit9470(val lineNet: Double, val saleNet: Double, val peak: Double,
        val triggerIndex: Int, val saleIndex: Int)

    /** The trained rule sells at the next close. Do not supply a missing close from the
     * trigger bar or use a later rally as the peak of an already stopped position.
     * If high/low order can change the trigger or the line, the path is unidentified. */
    internal fun exit9470(bars: List<DoubleArray>, entryIndex: Int): Exit9470? {
        if (entryIndex < 0 || entryIndex >= bars.lastIndex) return null
        val entry = bars[entryIndex][4]
        if (!entry.isFinite() || entry <= 0.0) return null
        fun net(px: Double) = (px / entry - 1.0) * 100.0 - COST_PCT_9230
        fun floorAt(high: Double) = if (high >= entry * (1.0 + TRAIL_ARM_PCT_9230 / 100.0))
            high * (1.0 - TRAIL_GIVE_9230) else entry * (1.0 - STOP_FRAC_9230)
        var peak = entry
        for (j in entryIndex + 1 until bars.size) {
            val bar = bars[j]
            if (bar.size < 5 || bar[1] !in bar[3]..bar[2] || bar[0] * 1000.0 + BAR_MS_9230 > HOUR) return null
            val openingPeak = maxOf(peak, bar[1])
            val oldLine = floorAt(openingPeak)
            val high = maxOf(peak, bar[2])
            val line = floorAt(high)
            if (bar[3] <= line) {
                val triggerLine = when {
                    bar[1] <= oldLine -> oldLine
                    oldLine == line -> line
                    bar[3] > oldLine && bar[4] <= line -> line
                    else -> return null
                }
                val sale = bars.getOrNull(j + 1) ?: return null
                if (sale[0] != bar[0] + BAR_MS_9230 / 1000.0 || sale[0] * 1000.0 + BAR_MS_9230 > HOUR) return null
                val certainPeak = if (bar[1] <= oldLine || oldLine == line) openingPeak else high
                return Exit9470(net(triggerLine), net(sale[4]), certainPeak / entry - 1.0, j, j + 1)
                    .takeIf { it.lineNet.isFinite() && it.saleNet.isFinite() }
            }
            peak = high
        }
        val last = bars.last()
        if (last[0] * 1000.0 + BAR_MS_9230 != HOUR.toDouble()) return null
        val mark = net(last[4]).takeIf { it.isFinite() } ?: return null
        return Exit9470(mark, mark, peak / entry - 1.0, bars.lastIndex, bars.lastIndex)
    }

    private fun grade9230(c: Coin, availableMs9465: Long = System.currentTimeMillis(), notify9465: Boolean = true) {
        retainPendingCoin9465(c)
        try {
        val exitByReceipt9470 = HashMap<String, Exit9470>()
        val graded = synchronized(c) {
            c.scored.mapNotNull { s ->
                val i0 = if (s.producer9465 == null && s.receipt9465 == null) s.barIdx + 1
                    else entry9468(c.bars, c.bornMs, s, availableMs9465)
                if (i0 < 0 || i0 >= c.bars.size - 1) return@mapNotNull null
                val entry = c.bars[i0][4]
                if (!(entry > 0.0)) return@mapNotNull null
                if (s.producer9465 != null || s.receipt9465 != null) {
                    val exit = exit9470(c.bars, i0) ?: return@mapNotNull null
                    s.receipt9465?.let { exitByReceipt9470[it] = exit }
                    return@mapNotNull Triple(s, exit.saleNet, exit.peak)
                }
                // Legacy bars have no receipt. Their isolated diagnostic book keeps the original recipe.
                var peak = entry; for (j in i0 + 1 until c.bars.size) peak = maxOf(peak, c.bars[j][2])
                Triple(s, simExit9230(c.bars, i0, entry) - COST_PCT_9230, peak / entry - 1.0)
            }
        }
        val paired = pairedNow9231(c)
        if (!paired) {
            val byReceipt = graded.associateBy { it.first.receipt9465 }
            for (s in synchronized(c) { c.scored.toList() }) {
                val outcome = s.receipt9465?.let { byReceipt[it] }
                val exit = s.receipt9465?.let { exitByReceipt9470[it] }
                HunterSelf9462.addObservation9465(c.mint, c.bornMs, s, outcome?.second ?: Double.NaN,
                    outcome?.third ?: Double.NaN, availableMs9465, exit?.lineNet ?: Double.NaN)
            }
        }
        val gradeKey = GradeKey9465(c.mint, c.bornMs, c.scored.firstNotNullOfOrNull { it.receipt9465 } ?: "LEGACY_UNKNOWN")
        if (synchronized(this) { gradeKey in graded9465 }) return
        // V5.0.9375 — the hunter's shadow book: every tracked SOL coin, from its first closed bar, every entry x exit arm and the
        //    copy moments, graded on these bars before they are dropped (HunterShadow9375; measurement only)
        if (notify9465 && !pairedNow9231(c)) {
            val snap9375 = synchronized(c) { Triple(c.bars.toList(), c.scored.associate { it.thrIdx to it.barIdx }, c.scored.firstOrNull { it.pick }?.barIdx) }
            HunterShadow9375.grade9375(snap9375.first, snap9375.second, snap9375.third, c.mint)
            HunterShadow9375.persistSoon9375()
            // V5.0.9570 — the coin's own row (HunterCoins9570): its facts, signals, the hunter's view and two trades on its bars
            var bars9570: List<DoubleArray> = emptyList(); var cut9570: DoubleArray? = null; var dev9570 = -1; var cutAt9570 = -1L
            var score9570 = Double.NaN; var cap9570 = Double.NaN; var picked9570 = false; var fire9570 = "-"
            synchronized(c) {
                val best = c.scored.maxByOrNull { it.actualScore9465 ?: it.score }
                bars9570 = window9470(c.bars, HOUR); cut9570 = c.cuts[0]?.copyOf(); cutAt9570 = c.cut15AgeMs9570
                dev9570 = c.dev?.get(0)?.toInt() ?: -1
                score9570 = best?.let { it.actualScore9465 ?: it.score } ?: Double.NaN
                cap9570 = best?.let { THR_SOL_9230.getOrNull(it.thrIdx) } ?: Double.NaN
                picked9570 = c.scored.any { it.pick } || c.pick9465 != null
                fire9570 = c.pick9465?.shadow9377?.cell ?: "-"
            }
            HunterCoins9570.onGraded9570(c.mint, c.bornMs, bars9570, cut9570, dev9570, score9570, cap9570, picked9570, fire9570, cut15AgeMs = cutAt9570)
        } else if (notify9465) HunterCoins9570.notePaired9570()
        // V5.0.9461 — the pick graded at the price its own lag paid, filed by lag bucket (SOL coins)
        val lagGrade9461 = if (pairedNow9231(c)) null else synchronized(c) {
            c.scored.firstOrNull { it.pick }?.let { s ->
                val lag = s.lagMs9461 ?: return@let null // unknown legacy latency cannot become the good-latency bucket
                if (lag !in 0L until LAG_EDGES_MS_9461.last()) return@let null
                graded.firstOrNull { it.first === s }?.let { lag to it.second }
            }
        }
        if (graded.isEmpty()) return
        // superseded by V5.0.9465 — addRow9462(x,net,birth) lacked mint/clocks; pooled SELF and first late qualified pick were not the producing timely pick.
        synchronized(this) {
            if (!graded9465.add(gradeKey)) return
            while (graded9465.size > MAX_COINS_9230 * 6) graded9465.remove(graded9465.first())
            if (lagGrade9461 != null) lagRec9461[lagBucket9461(lagGrade9461.first)].add(lagGrade9461.second, 0.0)
            graded.firstOrNull { it.first === c.scored.firstOrNull() }?.let { (if (paired) pairedAllRec else allRec).add(it.second, it.third) }
            val firstPick = c.scored.firstOrNull { it.pick && it.timely9465 == true }
                ?: c.scored.firstOrNull { it.pick && it.timely9465 == null }
            val selected = graded.firstOrNull { it.first === firstPick }
            selected?.let { (sc, net, peak) ->
                // A later decoded quote can prove the coin was paired all along. Preserve the producer receipt but
                // keep that market's outcome out of SOL authority, as pairedNow9231 has always required.
                when (if (paired && sc.producer9465?.source in setOf(HunterTape9384.Source9465.SHIPPED,
                    HunterTape9384.Source9465.SELF, HunterTape9384.Source9465.PAIRED)) HunterTape9384.Source9465.PAIRED else sc.producer9465?.source) {
                    HunterTape9384.Source9465.PAIRED -> pairedPickRec.add(net, peak)
                    HunterTape9384.Source9465.SELF -> {
                        selfPickRec9462.add(net, peak)
                        val book = modelRecs9465.getOrPut(modelKey9465(requireNotNull(sc.producer9465))) { ModelRecord9465() }
                        book.record.add(net, peak); book.lastGradeMs = availableMs9465
                    }
                    HunterTape9384.Source9465.SHIPPED -> { pickRec.add(net, peak); if (notify9465) RunnerLlm9230.note9230(RunnerLlm9230.grade9230(c.mint), net) }
                    else -> legacyUnknownRec9465.add(net, peak)
                }
            }
        }
        } finally {
            releasePendingCoin9465(c)
            // At most one book is added per finalized coin; prune only here/off the per-print score path.
            pruneModelRecords9465(availableMs9465)
        }
        persistSoon9230()
    }

    // ── V5.0.9231 §THE_PAIRED_MARKET_EARNS_ITS_OWN_ARMING ──
    // Measured before this build (4 Dec, walk-forward, 20 s fill, this exit): the trees' picks on SOL pump coins n166 +28.0 %
    // ± 9.8; on coins paired with an asset n51 -13.3 % ± 5.6, every day negative; a model trained on paired coins alone also
    // lost (-9 .. -22 %). So a paired coin's picks are graded in their own record and only reach the buy flow once that record
    // is proven paying: [MIN_FORWARD_N_9230] picks with mean - 2 SE > 0. A coin first heard on a SOL tape and later named
    // paired (its quote decoded after its first prints) is graded as paired.
    private val pairedPickRec = Rec9230()
    private val pairedAllRec = Rec9230()
    private val pairedShadowPicks = AtomicLong()


    private fun pairedNow9231(c: Coin): Boolean {
        if (!c.paired && (try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(c.mint) } catch (_: Throwable) { false })) c.paired = true
        return c.paired
    }

    /** Pure: does a paired record of [n] picks at [mean] ± [se] arm the paired market? */
    internal fun pairedProves9231(n: Int, mean: Double, se: Double): Boolean =
        n >= MIN_FORWARD_N_9230 && mean.isFinite() && se.isFinite() && mean - 2.0 * se > 0.0

    /** Paired coins' picks reach the buy flow only on their own proven record. */
    fun pairedArmed9231(): Boolean = synchronized(this) { pairedProves9231(pairedPickRec.n, pairedPickRec.mean, pairedPickRec.se) }

    internal fun gradePairedForTest9231(net: Double, peak: Double) { synchronized(this) { pairedPickRec.add(net, peak) } }

    /** Armed unless its own picks are proven losing. */
    // superseded by V5.0.9561 (R155) — the pooled pick record is reported, never a live switch for another coin.
    fun armed9230(): Boolean = synchronized(this) { shippedBook9468().let { !(it.n >= MIN_FORWARD_N_9230 && it.mean + 2.0 * it.se < 0.0) } }

    /** The record a pick carries: its own once it has [MIN_FORWARD_N_9230] picks, else the shipped walk-forward one. */
    // superseded by V5.0.9465 — record9230 consulted today's serving9462() and the pooled SELF book for yesterday's pick.
    internal fun record9230(): DoubleArray = recordProducer9465(shippedProducer9465)

    internal fun recordProducer9465(producer: HunterTape9384.Model9465?): DoubleArray = synchronized(this) {
        val p = producer ?: shippedProducer9465 // compatibility constructor means a newly made default/shipped pick
        val rec = when (p.source) {
            HunterTape9384.Source9465.SELF -> modelRecs9465[modelKey9465(p)]?.record
            HunterTape9384.Source9465.PAIRED -> pairedPickRec
            HunterTape9384.Source9465.SHIPPED -> shippedBook9468()
            else -> null
        }
        if (rec != null && rec.n >= MIN_FORWARD_N_9230)
            doubleArrayOf(rec.n.toDouble(), rec.mean, rec.se, rec.twoX.toDouble() / rec.n)
        else doubleArrayOf(p.n.toDouble(), p.mean, p.se, p.peak2xRate)
    }

    internal fun armedProducer9465(producer: HunterTape9384.Model9465?): Boolean = synchronized(this) {
        when (producer?.source) {
            HunterTape9384.Source9465.SELF -> modelRecs9465[modelKey9465(producer)]?.record?.let {
                !(it.n >= MIN_FORWARD_N_9230 && it.mean + 2.0 * it.se < 0.0)
            } ?: true // the generation already passed the existing validation gate; no new live veto
            HunterTape9384.Source9465.PAIRED -> pairedArmed9231()
            else -> armed9230()
        }
    }

    // ── the buy flow ────────────────────────────────────────────────────────────────────────────────────────

    /** Is [mint] inside a live pick's window at [nowMs]? */
    fun liveFire9230(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        activePickAt(mint, nowMs) != null

    /**
     * V5.0.9895 §R943 (amends R208; owner 30 Dec 2026 "3 yes own score") — a tree pick earns its passes on its OWN coin: it is
     * this coin's current pick, inside its window, and its own model score on its own bars cleared the cut and is positive
     * ([activePick9311] / [ownScore9561], R155). 9727 also required the producing model's pooled forward book (60+ graded picks
     * with mean - 2 SE > 0; 29 Dec: n22), so no pick ever earned: SPEED +659 %, Starknet +858 %, Porsche +790 % and GKiNVV
     * +406 % were picked on their own bars and each was then refused by a lane's own scoring (95 sent, 0 landed). The pooled
     * books still grade and print (statusLine9230) and never switch a pick on or off. A shadow fire (a replay cell over other
     * launches, never this coin's reading) still earns nothing. Every safety, holder, chart, sizing and loss gate still binds.
     */
    fun earnedFire9727(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val pick = activePick9311(mint, nowMs) ?: return false
        return pick.shadow9377 == null && ownScore9561(pick.score)
    }

    // ── V5.0.10018 §RUNNER_FAST_PATH — an armed live-tape runner pick is not held by these three waits; only its hard safety and an executable size bind.
    const val FAST_PATH_COPY_WAIT_10018 = "COPY_WAIT_OWN_FACTS_9844"
    const val FAST_PATH_STAGE_UNREAD_10018 = "LIVE_STAGE_UNREAD_8711"
    const val FAST_PATH_CONSENSUS_10018 = "BRAIN_CONSENSUS_VETO"
    private const val FAST_PATH_FORWARD_N_MAX_10018 = 30
    private val FORWARD_N_10018 = Regex("""\bn=(\d+)""")

    /**
     * Pure. [reason] is the wait or veto; [objections] are the consensus veto's objections. The consensus veto is bypassed only
     * when every objection is FORWARD_COMPONENT_NEGATIVE read on fewer than 30 closes (an uncalibrated forecast); any other
     * objection keeps the veto.
     */
    internal fun fastPathBypass10018(reason: String?, armed: Boolean, hardSafetyPassed: Boolean, executableSize: Boolean,
                                     objections: List<String> = emptyList()): Boolean {
        if (reason == null || !armed || !hardSafetyPassed || !executableSize) return false
        return when {
            reason.startsWith(FAST_PATH_COPY_WAIT_10018) || reason.startsWith(FAST_PATH_STAGE_UNREAD_10018) -> true
            reason.startsWith(FAST_PATH_CONSENSUS_10018) -> objections.isNotEmpty() && objections.all { o ->
                o.startsWith("FORWARD_COMPONENT_NEGATIVE") &&
                    (FORWARD_N_10018.find(o)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE) < FAST_PATH_FORWARD_N_MAX_10018
            }
            else -> false
        }
    }

    /** The coin is armed on its own live tape velocity (an earned fire inside its window), not on a shadow replay. */
    internal fun fastPath10018(mint: String, reason: String?, hardSafetyPassed: Boolean, executableSize: Boolean = true,
                               objections: List<String> = emptyList(), nowMs: Long = System.currentTimeMillis()): Boolean =
        try { fastPathBypass10018(reason, earnedFire9727(mint, nowMs), hardSafetyPassed, executableSize, objections) } catch (_: Throwable) { false }

    private fun activePick9311(mint: String, nowMs: Long): Pick9230? {
        if (!enabled9230) return null
        val pick = picks[mint] ?: return null
        if (nowMs - pick.atMs !in 0L..FIRE_WINDOW_MS_9230) return null
        // superseded by V5.0.9465 — val armed = pick.shadow9377 != null || if (mint in pairedPickMints) pairedArmed9231() else armed9230()
        // superseded by V5.0.9561 (R155, owner 16 Dec: "only that coin's own live evidence") — was
        //   val armed = pick.shadow9377 != null || if (mint in pairedPickMints) pairedArmed9231() else armedProducer9465(pick.receipt9465?.producer9465)
        // A pick stands on its own coin: its score on its own bars cleared the cut, inside its own window and band. The
        // pooled pick books still grade and print (statusLine9230) but never switch another coin's pick on or off.
        if (pick.shadow9377 == null && !ownScore9561(pick.score)) return null
        return pick.takeIf { picks[mint] === pick }
    }

    internal fun activePickAt(mint: String, nowMs: Long): Long? = activePick9311(mint, nowMs)?.atMs

    /** V5.0.9462 — a live SOL-quoted pick's market cap in SOL at its bar's close (the hunter's own witnessed print); else null. */
    fun activePickCapSol9462(mint: String, nowMs: Long = System.currentTimeMillis()): Double? =
        activePick9311(mint, nowMs)?.takeIf { !it.pairedAtDispatch }?.capSol?.takeIf { it.isFinite() && it > 0.0 }

    private fun pickKey9311(mint: String, pick: Pick9230): String = "$mint|9234|${pick.atMs}|${pick.dispatchIdentity9311}"

    internal fun activePickKey9311(mint: String, nowMs: Long): String? =
        activePick9311(mint, nowMs)?.let { pickKey9311(mint, it) }

    /** A delayed producer callback keeps its own immutable price and clock; it cannot borrow a replacement pick's key. */
    internal fun dispatchKey9311(mint: String, pick: Pick9230, nowMs: Long): String? {
        if (FastLaneWindow9311.remainingMs(pick.atMs, nowMs, FIRE_WINDOW_MS_9230) <= 0L ||
            activePick9311(mint, nowMs) !== pick) return null
        return pickKey9311(mint, pick)
    }

    internal fun remainingPickMs9311(mint: String, key: String, nowMs: Long): Long {
        val pick = activePick9311(mint, nowMs) ?: return 0L
        if (pickKey9311(mint, pick) != key) return 0L
        return FastLaneWindow9311.remainingMs(pick.atMs, nowMs, FIRE_WINDOW_MS_9230)
    }

    /** V5.0.9231: the record [mint]'s pick carries: the paired market's own for a paired pick, else [record9230]. */
    internal fun recordFor9231(mint: String): DoubleArray = recordOfPick(picks[mint])

    private fun recordOfPick(p: Pick9230?): DoubleArray {
        val shadow = p?.shadow9377?.let { s -> doubleArrayOf(s.n.toDouble(), s.mean, s.se, s.runRate) }   // V5.0.9377 — a shadow fire's own cell
        if (shadow != null) return shadow
        val model = if (p?.pairedAtDispatch == true) synchronized(this) {
            doubleArrayOf(pairedPickRec.n.toDouble(), pairedPickRec.mean, pairedPickRec.se, if (pairedPickRec.n > 0) pairedPickRec.twoX.toDouble() / pairedPickRec.n else 0.0)
        } else recordProducer9465(p?.receipt9465?.producer9465)
        // V5.0.9561 (R155) — the expected net a pick carries is its own coin's score; the model's record supplies only the spread.
        return if (p != null && ownScore9561(p.score)) doubleArrayOf(model[0], p.score, model[2], model[3]) else model
    }

    /** Pure (V5.0.9561): a coin's own model score that can carry a live pick (finite and positive, % net of cost). */
    internal fun ownScore9561(score: Double): Boolean = score.isFinite() && score > 0.0

    /** LaneAuthority8577.fireDecision9025: the pick's expected net (net of cost) inside its window, else null. */
    fun fireRecord9230(mint: String, nowMs: Long = System.currentTimeMillis()): Double? {
        val p = activePick9311(mint, nowMs) ?: return null
        val net = p.shadow9377?.mean ?: p.score
        return net.takeIf { it.isFinite() && it > 0.0 && picks[mint] === p }
    }

    private val served = AtomicLong()
    /** CandidateAdmission8136: the live pick as market-cell evidence (its record: own once measured, else shipped), or null. */
    fun evidence9230(mint: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        val p = picks[mint] ?: return null
        if (activePick9311(mint, nowMs) !== p || !p.decisionPxUsd.isFinite() || p.decisionPxUsd <= 0.0) return null
        val r = recordOfPick(p)
        if (picks[mint] !== p) return null
        served.incrementAndGet()
        return CandidateAdmission8136.Evidence8136(KIND_9230, "runner hunter pick, cap threshold ${p.thrIdx}",
            r[0].toInt(), r[1], r[2], runnerRate = r[3], netOfCost = true, hunterPick = EntryPick(mint, p.atMs, p.decisionPxUsd, p.dispatchIdentity9311))
    }

    /** HunterWindow8293: the live picks among [pool], newest first. */
    /**
     * V5.0.9374 — owner, 10 Dec 19:56: the runner hunter's watch signal decides what the bot watches. True for a coin this
     * hunter tracks that has crossed its first scoring level (a cap past [THR_SOL_9230][1]) or been picked, inside its hour.
     */
    fun watching9374(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (picks[mint]?.let { nowMs - it.atMs in 0L..HOUR } == true) return true
        val c = coins[mint] ?: return false
        return c.crossed and 0b10 != 0 && nowMs - c.bornMs in 0L..HOUR
    }

    fun targets9230(pool: Collection<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (picks.isEmpty() || pool.isEmpty()) return emptyList()
        val set = if (pool is Set<*>) pool else pool.toHashSet()
        return picks.entries.filter { nowMs - it.value.atMs in 0L..FIRE_WINDOW_MS_9230 && it.key in set }
            .sortedByDescending { it.value.atMs }.map { it.key }.take(8)
    }

    /** Pure: is a fill [move] (fraction from the pick's decision price) inside the pick's own band? */
    private fun inBand9230(move: Double): Boolean = move.isFinite() && move >= BAND_LOW_9230 && move <= BAND_HIGH_9230

    private val bandIn = AtomicLong(); private val bandOut = AtomicLong()
    /**
     * The buy path's price-move guards (DecisionWindow9145, EntryEconomics8329, EntryContinuity8418): null when [mint] carries
     * no live pick (the guard decides as before); true when [execPxUsd] is inside the pick's band; false outside it.
     */
    fun bandAnswer9230(pick: EntryPick?, mint: String, execPxUsd: Double, nowMs: Long = System.currentTimeMillis()): Boolean? {
        if (pick == null) return null
        val active = activePick9311(mint, nowMs)
        val ok = active != null && pick.mint == mint && active.atMs == pick.atMs &&
            active.dispatchIdentity9311 == pick.identity9326 && active.decisionPxUsd == pick.priceUsd &&
            pick.priceUsd.isFinite() && pick.priceUsd > 0.0 &&
            inBand9230(execPxUsd / pick.priceUsd - 1.0)
        (if (ok) bandIn else bandOut).incrementAndGet()
        return ok
    }

    /** Pure: has a position at [pnlPct] after a [peakPct] peak fallen to its trail line? */
    fun trailBreached9230(pnlPct: Double, peakPct: Double): Boolean =
        pnlPct.isFinite() && peakPct.isFinite() && peakPct >= TRAIL_ARM_PCT_9230 &&
            1.0 + pnlPct / 100.0 <= (1.0 + peakPct / 100.0) * (1.0 - TRAIL_GIVE_9230)

    private class TwoMark(var prevPnl: Double, var prevAt: Long)
    private val marks = ConcurrentHashMap<String, TwoMark>()
    private val trails = AtomicLong()

    /** BotService.doctrineTrail8630: a runner-hunter position's trail is due (two consecutive distinct marks under the line). */
    fun trailDue9230(key: String, pnlPct: Double, peakPct: Double, markAtMs: Long): Boolean {
        if (key.isBlank() || markAtMs <= 0L) return false
        if (marks.size > 2_000) marks.clear()
        val s = marks.getOrPut(key) { TwoMark(Double.NaN, 0L) }
        synchronized(s) {
            // A delayed quote must not replace a newer breach or make its replay look distinct.
            if (markAtMs <= s.prevAt) return false
            val prev = s.prevPnl
            val paired = prev.isFinite() && markAtMs - s.prevAt in 1L..30_000L
            s.prevPnl = pnlPct; s.prevAt = markAtMs
            val due = paired && trailBreached9230(pnlPct, peakPct) && trailBreached9230(prev, peakPct)
            if (due) trails.incrementAndGet()
            return due
        }
    }

    // ── what met the picks ──────────────────────────────────────────────────────────────────────────────────

    private val firstGate = ConcurrentHashMap<String, AtomicLong>()
    private val decided = ConcurrentHashMap.newKeySet<String>()
    private val admitted = AtomicLong()

    /** ForwardReturnLabeler7731.observe: a decision on [mint]; the first one inside a pick's window is filed by its gate. */
    fun onDecision9230(mint: String, admittedNow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis(), lane9326: String = "UNKNOWN") {
        // V5.0.9377 — every tracked coin's first live refusal is billed with its shadow outcome (HunterShadow9375.refusalCost9377)
        if (!admittedNow && reason != null && coins.containsKey(mint)) HunterShadow9375.noteRefusal9377(mint, reason)
        val p = picks[mint] ?: return
        if (nowMs - p.atMs !in 0L..FIRE_WINDOW_MS_9230) return
        if (!decided.add(pickKey9311(mint, p))) return
        try { com.lifecyclebot.engine.DecisionEpisode8535.noteRunnerLabeler9326(mint, p.atMs, p.dispatchIdentity9311,
            lane9326, admittedNow, reason, nowMs) } catch (_: Throwable) {}
        if (decided.size > 5_000) decided.clear()
        if (admittedNow) admitted.incrementAndGet()
        val k = if (admittedNow) "ADMITTED" else (reason ?: "-").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(44)
        if (firstGate.size < 128 || firstGate.containsKey(k)) firstGate.computeIfAbsent(k) { AtomicLong() }.incrementAndGet()
    }

    // ── persistence of the forward record ───────────────────────────────────────────────────────────────────

    internal fun encodeRecord9465(r: Rec9230): JSONArray = JSONArray().put(r.n).put(r.sum).put(r.sq)
        .put(if (r.best.isFinite()) r.best else 0.0).put(r.twoX).put(r.win25to200).put(r.win200plus)
        .put(r.targetObserved9465).put(r.targetWon25to2009465).put(r.targetWon200plus9465)

    internal fun decodeRecord9465(r: Rec9230, a: JSONArray?) {
        if (a == null) return
        r.n = a.optInt(0); r.sum = a.optDouble(1); r.sq = a.optDouble(2); r.best = a.optDouble(3); r.twoX = a.optInt(4)
        r.win25to200 = a.optInt(5); r.win200plus = a.optInt(6) // original raw counters, unchanged
        // Legacy losses/0..25 returns have no band-counting start marker. All old n therefore stays legacyUnknown.
        val observed = a.optInt(7, 0); val won25 = a.optInt(8, 0); val won200 = a.optInt(9, 0)
        val known = a.length() >= 10 && observed in 0..r.n && won25 >= 0 && won200 >= 0 && won25.toLong() + won200 <= observed
        r.targetObserved9465 = if (known) observed else 0
        r.targetWon25to2009465 = if (known) won25 else 0; r.targetWon200plus9465 = if (known) won200 else 0
    }

    @Volatile private var lastPersistMs = 0L
    private fun persistSoon9230() {
        val now = System.currentTimeMillis()
        if (now - lastPersistMs < 60_000L) return
        lastPersistMs = now
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: return
            val o = JSONObject()
            synchronized(this) {
                // superseded by V5.0.9465 — seven-field rec retained lifetime n but no target-counting denominator.
                fun rec(r: Rec9230) = encodeRecord9465(r)
                o.put("picks", rec(pickRec)); o.put("all", rec(allRec))
                o.put("pairedPicks", rec(pairedPickRec)); o.put("pairedAll", rec(pairedAllRec))
                o.put("lag9461", JSONArray().apply { lagRec9461.forEach { put(rec(it)) } })   // V5.0.9461
                o.put("self9462", rec(selfPickRec9462))   // V5.0.9462, retained diagnostic
                o.put("unknown9465", rec(legacyUnknownRec9465))
                o.put("models9465", JSONArray().apply { modelRecs9465.forEach { (key, value) ->
                    put(JSONArray().put(key.source.name).put(key.generation).put(key.recipe).put(rec(value.record)).put(value.lastGradeMs))
                } })
                o.put("graded9465", JSONArray().apply { graded9465.forEach { put(JSONArray().put(it.mint).put(it.bornMs).put(it.firstReceipt)) } })
            }
            ctx.getSharedPreferences("aate_runner_hunter_9230", android.content.Context.MODE_PRIVATE).edit().putString("recReceipt9470", o.toString()).apply()
        } catch (_: Throwable) {}
    }

    @Volatile private var loaded = false
    /** LearningResetSweep7781 (startup): the forward record survives restarts. */
    fun load9230(ctx: android.content.Context) {
        if (loaded) return
        loaded = true
        try {
            // superseded by V5.0.9465 — ?: return skipped a valid young tape before any forward record existed.
            val prefs = ctx.applicationContext.getSharedPreferences("aate_runner_hunter_9230", android.content.Context.MODE_PRIVATE)
            // Original records remain readable in place. Never pool old recipes with V3.
            val saved = prefs.getString("recReceipt9470", null)
            (prefs.getString("recReceipt9468", null) ?: prefs.getString("rec", null))?.let { prior ->
                decodeRecord9465(priorPick9468, JSONObject(prior).optJSONArray("picks"))
            }
            val o = if (saved == null) JSONObject() else JSONObject(saved)
            // superseded by V5.0.9465 — absent 9461 band fields defaulted to zero beside an older lifetime n.
            fun into(r: Rec9230, a: JSONArray?) = decodeRecord9465(r, a)
            synchronized(this) {
                into(pickRec, o.optJSONArray("picks")); into(allRec, o.optJSONArray("all"))
                into(pairedPickRec, o.optJSONArray("pairedPicks")); into(pairedAllRec, o.optJSONArray("pairedAll"))
                o.optJSONArray("lag9461")?.let { a -> lagRec9461.indices.forEach { b -> into(lagRec9461[b], a.optJSONArray(b)) } }   // V5.0.9461
                into(selfPickRec9462, o.optJSONArray("self9462"))   // V5.0.9462
                into(legacyUnknownRec9465, o.optJSONArray("unknown9465"))
                o.optJSONArray("models9465")?.let { a -> for (k in 0 until a.length()) {
                    val row = a.optJSONArray(k) ?: continue
                    val source = try { HunterTape9384.Source9465.valueOf(row.getString(0)) } catch (_: Throwable) { continue }
                    if (source == HunterTape9384.Source9465.SELF) modelRecs9465[ModelKey9465(source, row.getString(1), row.getString(2))] =
                        ModelRecord9465(Rec9230().also { into(it, row.optJSONArray(3)) }, row.optLong(4, 0L))
                } }
                o.optJSONArray("graded9465")?.let { a -> for (k in 0 until a.length()) {
                    val row = a.optJSONArray(k) ?: continue
                    graded9465.add(GradeKey9465(row.getString(0), row.getLong(1), row.getString(2)))
                } }
            }
        } catch (_: Throwable) {}
        restore9384(ctx)   // V5.0.9384
        try { HunterSelf9462.load9462() } catch (_: Throwable) {}   // V5.0.9462
        pruneModelRecords9465(System.currentTimeMillis()) // pending producers are protected only after the tape is restored
        model9230()
    }

    internal fun resetForTest9230() {
        coins.clear(); picks.clear(); marks.clear(); firstGate.clear(); decided.clear()
        synchronized(this) { (listOf(priorPick9468, pickRec, allRec, pairedPickRec, pairedAllRec, selfPickRec9462, legacyUnknownRec9465) + lagRec9461).forEach {
            it.n = 0; it.sum = 0.0; it.sq = 0.0; it.best = Double.NEGATIVE_INFINITY; it.twoX = 0; it.win25to200 = 0; it.win200plus = 0
            it.targetObserved9465 = 0; it.targetWon25to2009465 = 0; it.targetWon200plus9465 = 0
        }; modelRecs9465.clear(); pendingModelPins9465.clear(); graded9465.clear() }
        loaded = false; chainTime9499.set(0L); lastSweepMs = 0L
    }

    internal fun pickForTest9230(mint: String, p: Pick9230) { picks[mint] = p }
    internal fun pairedPickForTest9231(mint: String, p: Pick9230) { p.markPairedBeforeSeat(); picks[mint] = p }
    internal fun gradeForTest9230(net: Double, peak: Double) { synchronized(this) { pickRec.add(net, peak) } }

    fun statusLine9230(): String {
        val m = model
        fun f(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"
        val (pr, ar) = synchronized(this) { Triple(pickRec.n, pickRec.mean, pickRec.se) to Triple(allRec.n, allRec.mean, allRec.se) }
        val (ppr, par) = synchronized(this) { Triple(pairedPickRec.n, pairedPickRec.mean, pairedPickRec.se) to Triple(pairedAllRec.n, pairedAllRec.mean, pairedAllRec.se) }
        val gates = firstGate.entries.sortedByDescending { it.value.get() }.take(10).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        return "runnerHunter9230[${if (armed9230()) "ARMED" else "DISARMED"} model=${if (m != null) "${m.trees}trees cut=${"%.1f".format(java.util.Locale.US, m.cut)}" else if (modelFailed.get() > 0) "UNREADABLE" else "NOT_LOADED"} " +
            "shipped{picks n$SHIPPED_N_9230/${f(SHIPPED_MEAN_9230)}±${"%.1f".format(java.util.Locale.US, SHIPPED_SE_9230)}% 2x ${(SHIPPED_2X_9230 * 100).toInt()}% walk-forward, filled 20 s after, Mayhem coins not separated: not proof for ordinary coins} " +
            "forward{picks n${pr.first}/${f(pr.second)}±${f(pr.third)}% withoutBest ${f(synchronized(this) { pickRec.exBest })}% of every first cross n${ar.first}/${f(ar.second)}±${f(ar.third)}%} " +
            "tape9384{saves=${tapeSaves9384.get()} restored=${tapeRestored9384.get()} staleDropped=${tapeStale9384.get()}} live{prints=${printsIn.get()} tracked=${coins.size} scored=${scoredN.get()} picks=${picksN.get()} producerOutlookAdvisory=${producerOutlookAdvisory9564.get()} llmSkips=${llmSkips.get()} " +
            "seated{${seatedBy.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} evidenceServed=${served.get()} admitted=${admitted.get()} firstGate{$gates} countersStage=FIRST_LABELER_VERDICT_NOT_FDG_OR_FILL " +
            "band{in=${bandIn.get()} out=${bandOut.get()}} trailSells=${trails.get()} skipped{notPump=${notPump.get()} noBirth=${noBirth.get()}} " + line9416() + " " +
            "dispatched9234=${dispatched9234.get()} undispatched9234=${undispatched9234.get()}} " + lagLine9460() + " " +
            NativeHunter9765.line() + " " + EdCurve9765.line() + " " + NativeTrees9765.line() + " " + NativeRows9765.line() + " " + HoursSlim9597.line9792() + " " + com.lifecyclebot.engine.CompiledAhead9765.line() + " paired9231{OWN_SCORE_R240 bookProven=${pairedArmed9231()} tracked=${nonSol.get()} picksBeforeBookProven=${pairedShadowPicks.get()} forward{picks n${ppr.first}/${f(ppr.second)}±${f(ppr.third)}% " +
            "of every first cross n${par.first}/${f(par.second)}±${f(par.third)}%} measured{walk-forward picks n51/-13.3±5.6% vs SOL n166/+28.0±9.8%} " +
            "arms at n$MIN_FORWARD_N_9230 with mean-2SE>0} " +
            "${RunnerLlm9230.line9230()} rule=pump.fun launches: a launch's first 10 s bar and each bar closing over a cap (35..1,100 SOL) is scored by trees trained on 57,077 launches' paths; " +
            "a score in the model's top tenth is a pick: seated at the head of the cycle, an armed fire for ${FIRE_WINDOW_MS_9230 / 1000}s, its own price band " +
            "(${(BAND_LOW_9230 * 100).toInt()}%..+${(BAND_HIGH_9230 * 100).toInt()}%) and its own trail (from +${TRAIL_ARM_PCT_9230.toInt()}% sells on a ${(TRAIL_GIVE_9230 * 100).toInt()}% fall); " +
            "safety, proofs and sizing still bind; disarms on its own losing record] " +
            com.lifecyclebot.engine.DecisionEpisode8535.runnerPickLine9326()
    }
}
