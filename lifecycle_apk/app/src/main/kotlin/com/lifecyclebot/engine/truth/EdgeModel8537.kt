package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8537 — a LEARNED expected-net scorer per lane, judged only on predictions it made before the outcome existed.
 *
 * Owner: "I need a lot more edge from everything". 8535 showed why gates never produced it: the lanes qualified 98-100 % of
 * candidates, V3 stacked hand-set bonuses (+35 fresh-launch on a $167-liquidity coin), and admitted coins fell 9.3 % in
 * 5 minutes against 6.9 % for the refused. Every later gate filtered the output of a scorer that could not rank.
 *
 * This model learns, from the forward labels the bot already books for EVERY coin it judges (bought or refused), what a
 * coin's features predict about its executable net return after cost:
 *   - features: the coin's observed state at the decision, binned (liquidity, cap, age, run from the low, position under the
 *     peak, drawdown, buy pressure, 5-minute and 1-hour change, volume acceleration, top-holder share, launch phase,
 *     discovery source, lane) plus the round-trip cost and the V3 score. An unobserved value is its own bin, never a zero.
 *   - target: the label's net % (ForwardReturnLabeler7731 slot60 read, cost already charged), clipped to [-60, +200].
 *   - model: ridge regression on sufficient statistics with exponential forgetting, one global model (lane one-hot) and one
 *     per lane once that lane has [LANE_OWN_MIN_N] labels.
 *   - WALK-FORWARD: the prediction for a decision is stored when the decision is made; when its label lands the pair
 *     (prediction, outcome) is scored BEFORE the model learns from it. Authority is earned only by that out-of-sample record:
 *     the coins it would have bought ([MIN_EDGE_PCT]+ predicted net) must have paid on 30+ labels with mean - SE > 0, and
 *     beaten the lane's unselected average.
 * The model never overrides hard safety. Until it has authority it decides nothing; with authority it refuses coins it
 * expects to lose (paper and live) and its positive picks count as proven evidence for live.
 */
object EdgeModel8537 {

    const val MIN_EDGE_PCT = 1.0
    const val WARM_N = 300
    const val LANE_OWN_MIN_N = 600
    const val AUTH_MIN_N = 30
    private const val FORGET = 0.9997
    private const val RIDGE = 4.0
    /**
     * V5.0.8567 — the model learns the LOG return, uncapped: was netPct.coerceIn(-60, 200), so a 20x runner taught the same
     * as a 3x and the model could not learn what a big winner looks like. ln(1 + net) keeps a 50x from swamping the ridge
     * while it still counts far more than a 3x; below -99.9 % (a total loss) is the floor of the log. Small returns are almost
     * unchanged (+10 % -> +9.5, -10 % -> -10.5), so the stored model keeps learning without a reset.
     */
    fun target8567(netPct: Double): Double = 100.0 * kotlin.math.ln(1.0 + netPct.coerceAtLeast(-99.9) / 100.0)
    /**
     * V5.0.8722 §THE_MODEL_LEARNS_WHAT_THE_LANE_BANKS — owner (8720, live, 70 minutes, no trade): "its totally dead now".
     * The model learned [target8567], the LOG return. A log return charges variance: a -60 % coin is -92, a +400 % coin is
     * +161, so the launch coins that hold every 4x average far below zero and the model's positive picks are the quiet coins
     * that cannot move. 8720 dataset, 75,931 labels walk-forward: the coins it predicted >= +1 % banked -4.4 % each
     * (the round trip) and 0.1 % of them ran 100 %; 1.6 % of the coins it refused did. 8715 then gave that prediction the
     * right to refuse live, and live could only be offered the coins that do not run.
     *
     * The target is now the outcome the lane's own exits bank on the label (ManagedBands8719.managed8719: the loss stops
     * at the lane's stop plus a round trip unless the label fell through twice that distance, the gain is kept to the
     * pocket cap), in net %. Same data, same walk-forward, with the three structure crosses below.
     * V5.0.8724 correction: the 8722 note here read -1.0 % / +1.9 % for the kept coins; that counted every pulled pool as
     * a filled stop. With a pull counted as it printed the kept coins bank -3 .. -5 % each (2 - 3.7 % running, against
     * 0.1 % under the log target) and the refused coins -8 % (1.3 % running). The model keeps the runners and names the
     * losers; it is not by itself a profitable selector. Predictions,
     * the out-of-sample records and both authorities are in this unit; the epoch moves so the stored log model is rebuilt
     * from the device's own dataset and earns its records again.
     */
    fun managedTarget8722(lane: String, netPct: Double, costPct: Double): Double =
        ManagedBands8719.managed8719(netPct, try { FieldManual7715.laneStopPct8392(lane.trim().uppercase()) } catch (_: Throwable) { Double.NaN }, costPct)

    /** Exact recorded targets replay unchanged; legacy rows remain readable but explicitly approximate. */
    fun trainingTarget9043(row: org.json.JSONObject): Double {
        if (FrozenEdgeTarget9043.hasReceipt9043(row))
            return FrozenEdgeTarget9043.read9043(row)?.value ?: Double.NaN
        return managedTarget8722(row.optString("lane"), row.optDouble("net", Double.NaN), row.optDouble("cost", Double.NaN))
    }
    fun frozenStop9043(row: org.json.JSONObject): Double? = FrozenEdgeTarget9043.frozenStop9043(row)
    fun targetClassification9043(row: org.json.JSONObject): String = FrozenEdgeTarget9043.classification9043(row)
    private val decisionTargets9043 = AtomicLong(0L)
    private val legacyTargets9043 = AtomicLong(0L)
    private val invalidTargets9043 = AtomicLong(0L)

    private fun targetReceipt9043(s: Snap, net: Double): FrozenEdgeTarget9043.Receipt? {
        if (s.targetRecipe9043.isNotBlank() && s.targetRecipe9043 != FrozenEdgeTarget9043.RECIPE) return null
        if (s.targetRecipe9043 == FrozenEdgeTarget9043.RECIPE && (!s.targetStopPct9043.isFinite() || s.targetStopPct9043 <= 0.0)) return null
        if (s.labelRecipe9043.isNotBlank()) {
            val recipe = try { ForwardLabelRecipe9043.decode9043(org.json.JSONObject(s.labelRecipe9043)) } catch (_: Exception) { null }
            if (recipe == null || recipe.decidedAtMs != s.atMs) return null
        }
        val frozen = s.targetRecipe9043 == FrozenEdgeTarget9043.RECIPE && s.targetStopPct9043.isFinite() && s.targetStopPct9043 > 0.0
        val stop = if (frozen) s.targetStopPct9043 else
            try { FieldManual7715.laneStopPct8392(s.raw.lane.trim().uppercase()) } catch (_: Throwable) { Double.NaN }
        return FrozenEdgeTarget9043.receipt9043(net, stop, s.raw.costPct,
            if (frozen) FrozenEdgeTarget9043.DECISION_FROZEN else FrozenEdgeTarget9043.LEGACY_LABEL_TIME_STOP)
    }
    /** The learned log return as the net % it means. */
    fun netOf8567(target: Double): Double = if (target.isFinite()) 100.0 * (kotlin.math.exp(target / 100.0) - 1.0) else target
    private const val SOLVE_EVERY = 50
    private const val SAVE_EVERY = 400
    private const val DATASET_MAX_LINES = 60_000
    // Keep the pre-8658 curve-tainted sufficient statistics intact for inspection; never load them as authority.
    private const val MODEL_FILE = "edge_model_8722.bin"
    private const val REFUSAL_BLOCK_8715 = 8715
    private const val KEEP_SPREAD_BLOCK_8750 = 8750
    private const val DATASET_FILE = "edge_dataset_8537.jsonl"
    // V5.0.8642 — the old binary included false-priced/seed-basis outcomes before 8617 started excluding them.
    // DIM alone cannot attest the model's evidence quality, so a validated epoch is now part of the format.
    // V5.0.8660: 8657/8658 fixed non-pump PumpPortal frames priced with pump.fun's curve, but the 8650 model
    // remained loaded with those phantom 2,900% labels and reported CORE/TREASURY authority. A fresh model
    // must replay only venue-scoped rows and earn OOS authority again, never inherit the poisoned old OOS bar.
    // V5.0.8801: every row before 8801 read its run-up / peak / drawdown off a tape that took foreign pools' swaps
    // (PumpSwapTape8307 guessed a pool's coin) and prints far off the coin's own market; the ridge is rebuilt from the
    // dataset with those columns unknown on old rows ([column8801]) and earns its authority again.
    internal const val MODEL_EPOCH_8642 = 8801
    internal const val SHAPE_EPOCH_8801 = 8801
    private val SHAPE_COLUMNS_8801 = setOf("runup", "pxPeak", "dd", "fromPeak", "fromFirst", "runupFromLow", "volatility")

    /**
     * Pure: one numeric column of a dataset row, as every learner of the dataset reads it (EdgeModel8537, TreeRanker8737,
     * LearnerColumns8798, StrategyLab8755). A price-shape column of a row recorded before [SHAPE_EPOCH_8801] reads unknown:
     * 15.7 % of the 5.0.8797 rows (235 of 950 coins) carried a price path > 2.5x off the coin's own cap, so an old
     * "78-96 % under its peak" is not evidence. The label (net) and every non-price column stand.
     */
    /** V5.0.8825 — a decision's signal by its dataset column name (SignalTruth8825); NaN when the row never observed it. */
    internal fun signal8825(r: Raw, k: String): Double = when (k) {
        "liq" -> r.liq; "mcap" -> r.mcap; "age" -> r.ageMin; "runup" -> r.runup; "pxPeak" -> r.pxPeak; "dd" -> r.dd; "bp" -> r.bp
        "chg5m" -> r.chg5m; "chg1h" -> r.chg1h; "top" -> r.top; "txVel" -> r.txVel; "turnover" -> r.turnover; "volAccel" -> r.volAccel
        "newBuyers15s8666" -> r.newBuyers15s8666; "v3" -> r.v3
        else -> LearnerColumns8798.NAMES.indexOf(k).let { i -> if (i >= 0 && i < r.ext.size) r.ext[i] else Double.NaN }
    }

    internal fun column8801(o: org.json.JSONObject, key: String): Double {
        if (!o.has(key) || o.isNull(key)) return Double.NaN
        if (key in SHAPE_COLUMNS_8801 && o.optInt("modelEpoch", 0) < SHAPE_EPOCH_8801) return Double.NaN
        return o.optDouble(key, Double.NaN)
    }
    internal const val VENUE_SCOPE_EPOCH_8660 = 8660
    private val SOLANA_MINT_8660 = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
    private fun unscopedSolana8661(mint: String, scopeEpoch: Int): Boolean =
        SOLANA_MINT_8660.matches(mint) &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            scopeEpoch < VENUE_SCOPE_EPOCH_8660

    /** Same venue-price provenance gate for every downstream learner, not only this model's private replay. */
    internal fun venueScopedForLearning8663(mint: String, modelEpoch: Int?): Boolean =
        !unscopedSolana8661(mint, if (modelEpoch != null && modelEpoch >= VENUE_SCOPE_EPOCH_8660) VENUE_SCOPE_EPOCH_8660 else 0)

    // ── features ─────────────────────────────────────────────────────────────────────────────────────────────────────

    /** The raw, human-readable observation (also the exported dataset row). NaN / "" = unobserved. */
    data class Raw(
        val lane: String, val source: String, val liq: Double, val mcap: Double, val ageMin: Double, val runup: Double,
        val pxPeak: Double, val dd: Double, val bp: Double, val chg5m: Double, val chg1h: Double, val volAccel: Double,
        val top: Double, val phase: String, val v3: Double, val costPct: Double,
        val holderVel: Double = Double.NaN, val txVel: Double = Double.NaN, val curve: Double = Double.NaN,
        val turnover: Double = Double.NaN, val flags: Int = 0,
        // The persisted model schema includes buyer arrivals and observed demand/reclaim.
        val newBuyers15s8666: Double = Double.NaN,
        val sustainedDemand: Boolean = false,
        val marketReclaim: Boolean = false,
        /** V5.0.8798 — every other learner column (LearnerColumns8798.NAMES order; empty for a row older than 8798). */
        val ext: DoubleArray = DoubleArray(0),
        val scoreOrigin9645: String = "LEGACY_UNKNOWN",
        val mode9645: String = "UNKNOWN",
    )

    /** Boolean facts the coin carried at the decision (bit flags in [Raw.flags]). */
    val FLAGS = listOf("EXPERT_ENTRY", "LIVE_OR_KOTH", "COPYCAT_BETA", "MIGRATED", "HL_RECLAIM", "SECOND_WAVE", "CROWD_FORMING")

    val LANES = listOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED", "DIP_HUNTER", "QUALITY", "BLUECHIP",
        "TREASURY", "CASHGEN", "CYCLIC", "CORE")
    val SOURCES = listOf("RAYDIUM_NEW_POOL", "PUMP_PORTAL", "PUMP_FUN_NEW", "PUMP_FUN_GRADUATE", "DEX_TRENDING", "DEX_BOOSTED",
        "WATCHLIST", "MARKET_HUNT", "SOLANA_BLUECHIP_WATCHLIST")
    val PHASES = listOf("PRE_IGNITION", "IGNITION", "EXPANDING", "POST_PUMP_FADE")

    // bin edges (upper bounds); a value >= the last edge lands in the last bin; NaN lands in the unknown bin (index 0)
    val LIQ_EDGES = doubleArrayOf(3_000.0, 10_000.0, 50_000.0, 250_000.0)
    val MCAP_EDGES = doubleArrayOf(10_000.0, 50_000.0, 250_000.0, 1_000_000.0, 5_000_000.0)
    val AGE_EDGES = doubleArrayOf(5.0, 30.0, 120.0, 720.0, 4_320.0)
    val RUNUP_EDGES = doubleArrayOf(10.0, 40.0, 100.0, 300.0)
    val PEAK_EDGES = doubleArrayOf(0.5, 0.75, 0.9, 0.97)
    val DD_EDGES = doubleArrayOf(5.0, 15.0, 35.0, 60.0)
    val BP_EDGES = doubleArrayOf(45.0, 55.0, 65.0, 80.0)
    val CHG5_EDGES = doubleArrayOf(-10.0, -2.0, 2.0, 10.0, 30.0)
    val CHG1H_EDGES = doubleArrayOf(-30.0, -5.0, 5.0, 30.0, 100.0)
    val VOLACC_EDGES = doubleArrayOf(30.0, 55.0, 80.0)
    val TOP_EDGES = doubleArrayOf(10.0, 20.0, 35.0)
    val HOLDERVEL_EDGES = doubleArrayOf(0.5, 2.0, 6.0, 15.0)
    val TXVEL_EDGES = doubleArrayOf(2.0, 10.0, 40.0, 150.0)
    val CURVE_EDGES = doubleArrayOf(0.2, 0.5, 0.8, 0.98)
    val TURNOVER_EDGES = doubleArrayOf(0.1, 0.5, 2.0, 6.0)

    val NEW_BUYER_EDGES = doubleArrayOf(1.0, 2.0, 5.0, 10.0)

    private val NUMERIC_BINS: List<DoubleArray> = listOf(LIQ_EDGES, MCAP_EDGES, AGE_EDGES, RUNUP_EDGES, PEAK_EDGES, DD_EDGES,
        BP_EDGES, CHG5_EDGES, CHG1H_EDGES, VOLACC_EDGES, TOP_EDGES, HOLDERVEL_EDGES, TXVEL_EDGES, CURVE_EDGES, TURNOVER_EDGES, NEW_BUYER_EDGES)

    /**
     * V5.0.8722 — the pairs read together (indices into [NUMERIC_BINS]): age x pool, curve x distance from the high, top
     * holder x pool. A sum of single-feature bins cannot say "a deep pool on a five-minute-old coin"; the 8712 dataset paid
     * on exactly those three pairs (+35 %, +10 %, +11 % banked) and on neither feature alone.
     */
    private val CROSSES_8722: List<Pair<Int, Int>> = listOf(2 to 0, 13 to 4, 10 to 0)

    /** Width of the feature vector: bias + every binned block (+1 unknown each) + phase + source + lane (+1 other each) + flags + 2 numerics. */
    val DIM: Int = 1 + NUMERIC_BINS.sumOf { it.size + 2 } + (PHASES.size + 1) + (SOURCES.size + 1) + (LANES.size + 1) + FLAGS.size + 4 +
        CROSSES_8722.sumOf { (a, b) -> (NUMERIC_BINS[a].size + 2) * (NUMERIC_BINS[b].size + 2) }

    /** Pure: the bin of [v] for [edges] — 0 unknown, 1..edges.size+1 by value. */
    fun binOf(v: Double, edges: DoubleArray): Int {
        if (!v.isFinite()) return 0
        for ((i, e) in edges.withIndex()) if (v < e) return i + 1
        return edges.size + 1
    }

    /** Pure: the source family bucket of a discovery source string. */
    fun sourceBucket(source: String): Int {
        val s = source.uppercase()
        val i = SOURCES.indexOfFirst { s.contains(it) }
        return if (i >= 0) i else SOURCES.size
    }

    /** Pure: the feature vector of [r]. */
    fun vectorOf(r: Raw): DoubleArray {
        val x = DoubleArray(DIM)
        var o = 0
        x[o++] = 1.0
        val values = doubleArrayOf(r.liq, r.mcap, r.ageMin, r.runup, r.pxPeak, r.dd, r.bp, r.chg5m, r.chg1h, r.volAccel, r.top,
            r.holderVel, r.txVel, r.curve, r.turnover, r.newBuyers15s8666)
        val bins = IntArray(NUMERIC_BINS.size)
        for ((k, edges) in NUMERIC_BINS.withIndex()) {
            bins[k] = binOf(values[k], edges)
            x[o + bins[k]] = 1.0
            o += edges.size + 2
        }
        val ph = PHASES.indexOf(r.phase.trim().uppercase()).let { if (it < 0) PHASES.size else it }
        x[o + ph] = 1.0; o += PHASES.size + 1
        x[o + sourceBucket(r.source)] = 1.0; o += SOURCES.size + 1
        val ln = LANES.indexOf(r.lane.trim().uppercase()).let { if (it < 0) LANES.size else it }
        x[o + ln] = 1.0; o += LANES.size + 1
        for (b in FLAGS.indices) { if (r.flags and (1 shl b) != 0) x[o + b] = 1.0 }
        o += FLAGS.size
        x[o++] = if (r.costPct.isFinite()) (r.costPct / 10.0).coerceIn(0.0, 3.0) else 0.5
        x[o++] = if (r.v3.isFinite()) (r.v3 / 100.0).coerceIn(-1.0, 1.5) else 0.0
        x[o++] = if (r.sustainedDemand) 1.0 else 0.0
        x[o++] = if (r.marketReclaim) 1.0 else 0.0
        for ((a, b) in CROSSES_8722) {
            val wb = NUMERIC_BINS[b].size + 2
            x[o + bins[a] * wb + bins[b]] = 1.0
            o += (NUMERIC_BINS[a].size + 2) * wb
        }
        return x
    }

    // ── model ────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** Ridge regression on decayed sufficient statistics; [weights] re-solved every [SOLVE_EVERY] updates. */
    private class Ridge(val dim: Int) {
        val xtx = DoubleArray(dim * dim)
        val xty = DoubleArray(dim)
        var n = 0.0
        var count = 0L
        var weights: DoubleArray? = null
        private var sinceSolve = 0
        // V5.0.8722 — the decay is carried as one factor (the statistics are stored / gain) instead of multiplying the whole
        // matrix on every label: a 60,000-row replay of the wider vector was 7 billion multiplications on the first read.
        private var gain = 1.0

        /** Bring the stored statistics back to their true scale (before a write, and before the factor underflows). */
        fun fold8722() {
            if (gain == 1.0) return
            for (i in xtx.indices) xtx[i] *= gain
            for (i in xty.indices) xty[i] *= gain
            gain = 1.0
        }

        fun learn(x: DoubleArray, y: Double, forget: Double = FORGET, solveNow: Boolean = true) {
            if (forget < 1.0) { gain *= forget; n *= forget; if (gain < 1e-120) fold8722() }
            val inc = 1.0 / gain
            val on = IntArray(dim); var m = 0
            for (i in 0 until dim) if (x[i] != 0.0) on[m++] = i
            for (a in 0 until m) {
                val i = on[a]; val xi = x[i] * inc
                xty[i] += xi * y
                val row = i * dim
                for (b in 0 until m) { val j = on[b]; xtx[row + j] += xi * x[j] }
            }
            n += 1.0; count++
            sinceSolve++
            if (solveNow && (sinceSolve >= SOLVE_EVERY || weights == null)) { weights = solve(); sinceSolve = 0 }
        }

        fun finishReplay8642() { weights = solve(); sinceSolve = 0 }

        fun clear8642() {
            java.util.Arrays.fill(xtx, 0.0); java.util.Arrays.fill(xty, 0.0)
            n = 0.0; count = 0; weights = null; sinceSolve = 0; gain = 1.0
        }

        fun predict(x: DoubleArray): Double {
            val w = weights ?: return Double.NaN
            var s = 0.0
            for (i in 0 until dim) if (x[i] != 0.0) s += w[i] * x[i]
            return s
        }

        /** (X'X + λI) w = X'y by Cholesky; the bias (index 0) is barely penalised. */
        fun solve(lambda: Double = RIDGE): DoubleArray? {
            val a = DoubleArray(xtx.size) { xtx[it] * gain }
            for (i in 0 until dim) a[i * dim + i] += if (i == 0) 1e-3 else lambda
            val l = DoubleArray(dim * dim)
            for (i in 0 until dim) for (j in 0..i) {
                var s = a[i * dim + j]
                for (k in 0 until j) s -= l[i * dim + k] * l[j * dim + k]
                if (i == j) { if (s <= 0.0) return weights; l[i * dim + i] = kotlin.math.sqrt(s) }
                else l[i * dim + j] = s / l[j * dim + j]
            }
            val z = DoubleArray(dim)
            for (i in 0 until dim) { var s = xty[i] * gain; for (k in 0 until i) s -= l[i * dim + k] * z[k]; z[i] = s / l[i * dim + i] }
            val w = DoubleArray(dim)
            for (i in dim - 1 downTo 0) { var s = z[i]; for (k in i + 1 until dim) s -= l[k * dim + i] * w[k]; w[i] = s / l[i * dim + i] }
            return if (w.all { it.isFinite() }) w else weights
        }
    }

    /** Out-of-sample tally: predictions scored against outcomes that did not exist when they were made. */
    internal class Oos {
        var selN = 0; var selSum = 0.0; var selSq = 0.0; var selWin = 0
        var allN = 0; var allSum = 0.0
        var negN = 0; var negSum = 0.0
        // V5.0.8715 — the refusal record: what the coins it predicted to lose ([refN]) and the rest ([keepN]) went on to do.
        var refN = 0; var refSum = 0.0; var refSq = 0.0
        var keepN = 0; var keepSum = 0.0; var keepSq = 0.0   // V5.0.8750 keepSq: the kept cohort's own spread
        // V5.0.8868 — the picks at each conviction tier ([CONVICTION_TIERS_8868]), outcome clipped as the refusal record's is
        val tierN = IntArray(CONVICTION_TIERS_8868.size); val tierSum = DoubleArray(CONVICTION_TIERS_8868.size)
        val tierSq = DoubleArray(CONVICTION_TIERS_8868.size)
        /** [pred] and [net] in the model's unit since 8722: the net % the lane banks ([managedTarget8722]). */
        fun add(pred: Double, net: Double) {
            allN++; allSum += net
            if (pred >= MIN_EDGE_PCT) { selN++; selSum += net; selSq += net * net; if (net > 0.0) selWin++ }
            else if (pred < 0.0) { negN++; negSum += net }
            // the outcome is clipped as the model's own target is, so one runner cannot acquit a cohort
            val clipped = net.coerceIn(-100.0, REFUSAL_CLIP_PCT_8715)
            if (pred < 0.0) { refN++; refSum += clipped; refSq += clipped * clipped } else { keepN++; keepSum += clipped; keepSq += clipped * clipped }
            addTier8868(pred, net)
        }
        /** V5.0.8868 — one outcome into every conviction tier its frozen prediction reached. */
        fun addTier8868(pred: Double, net: Double) {
            if (!pred.isFinite() || !net.isFinite()) return
            val clipped = net.coerceIn(-100.0, REFUSAL_CLIP_PCT_8715)
            for (i in CONVICTION_TIERS_8868.indices) if (pred >= CONVICTION_TIERS_8868[i]) {
                tierN[i]++; tierSum[i] += clipped; tierSq[i] += clipped * clipped
            }
        }
        fun tierMean8868(i: Int): Double = if (tierN[i] > 0) tierSum[i] / tierN[i] else Double.NaN
        fun tierSe8868(i: Int): Double = if (tierN[i] > 1)
            kotlin.math.sqrt(((tierSq[i] / tierN[i]) - tierMean8868(i).let { it * it }).coerceAtLeast(0.0) / tierN[i]) else Double.POSITIVE_INFINITY
        val refMean: Double get() = if (refN > 0) refSum / refN else Double.NaN
        val refSe: Double get() = if (refN > 1) kotlin.math.sqrt(((refSq / refN) - refMean * refMean).coerceAtLeast(0.0) / refN) else Double.POSITIVE_INFINITY
        val keepMean: Double get() = if (keepN > 0) keepSum / keepN else Double.NaN
        val keepSe: Double get() = if (keepN > 1) kotlin.math.sqrt(((keepSq / keepN) - keepMean * keepMean).coerceAtLeast(0.0) / keepN) else Double.POSITIVE_INFINITY
        val selMean: Double get() = if (selN > 0) selSum / selN else Double.NaN
        val selSe: Double get() = if (selN > 1) kotlin.math.sqrt(((selSq / selN) - selMean * selMean).coerceAtLeast(0.0) / selN) else Double.POSITIVE_INFINITY
        val allMean: Double get() = if (allN > 0) allSum / allN else Double.NaN
        val negMean: Double get() = if (negN > 0) negSum / negN else Double.NaN
    }

    // ── V5.0.8868 §A_CALL_IS_JUDGED_AT_ITS_OWN_STRENGTH ──
    // Owner's dataset export of 19 Nov (model epoch 8801, deciding model MIND8842, filled rows, managed unit with the stop
    // at each row's own cost, outcome clipped at +200 % as the refusal record is), by the forecast frozen at the decision:
    //   lane      all     picks >= +1 %      >= +5 %            >= +10 %           >= +15 %
    //   MOONSHOT  -6.9 %  n345 -1.7 +/- 2.3  n164 +5.1 +/- 3.7  n84 +11.8 +/- 5.8  n44 +13.5 +/- 6.6
    //   EXPRESS   -8.9 %  n260 +1.6 +/- 2.8  n121 +8.6 +/- 4.8  n63 +20.9 +/- 7.7  n36 +20.8 +/- 9.5
    //   SHITCOIN  -8.1 %  n360 +1.7 +/- 3.0  n175 +6.2 +/- 4.0  n78 +13.6 +/- 7.0  n51 +18.5 +/- 8.0
    //   CORE      -7.0 %  n367 +0.2 +/- 2.2  n172 +4.4 +/- 3.8  n69 +21.3 +/- 6.7  n42 +31.8 +/- 7.9
    //   QUALITY   -7.8 %  n261 -2.9 +/- 2.4  n110 +2.6 +/- 4.7  n47 +10.7 +/- 8.4  n28
    //   PROJECT_SNIPER -12.9 %  n101 -11.1  n56 -11.4  n36 -12.3  (no tier pays: none earns)
    // A lane's authority was judged only on all its picks from +1 %, so none of the five main lanes could act on a +25 %
    // forecast. Between 14:51 and 15:22 the model forecast twelve coins at +17 to +44 %; every one paid (+6.8 to +120 %)
    // and live bought none.
    //
    // The out-of-sample record is now also kept per conviction tier (the picks whose frozen forecast reached +5 / +10 / +15
    // / +20 %), in the model's own unit and clipped as the refusal record is, so one runner cannot carry a tier. A forecast
    // inside a tier that has earned the same bar as the lane's picks (30+, mean - SE > 0, above the lane's average) is a
    // proven call, read at the highest such tier it reached (the narrowest proven record that holds it). The grid is where
    // the record is read; which tier binds, and in which lane, is the device's own outcomes.
    val CONVICTION_TIERS_8868 = doubleArrayOf(5.0, 10.0, 15.0, 20.0)
    private const val CONVICTION_BLOCK_8868 = 8868

    /** Pure: the highest conviction tier at or below [pred] whose record has earned authority, or NaN. */
    fun convictionTier8868(pred: Double, n: IntArray, mean: DoubleArray, se: DoubleArray, allMean: Double): Double {
        if (!pred.isFinite()) return Double.NaN
        var tier = Double.NaN
        for (i in CONVICTION_TIERS_8868.indices) {
            if (pred < CONVICTION_TIERS_8868[i]) break
            if (i < n.size && authority(n[i], mean[i], se[i], allMean)) tier = CONVICTION_TIERS_8868[i]
        }
        return tier
    }

    /** Pure: the proven lower bound (mean - SE) of [tier]'s record, or NaN. */
    fun convictionLower8868(tier: Double, mean: DoubleArray, se: DoubleArray): Double {
        val i = CONVICTION_TIERS_8868.indexOfFirst { it == tier }
        return if (i < 0 || i >= mean.size || !mean[i].isFinite() || !se[i].isFinite()) Double.NaN else mean[i] - se[i]
    }

    /** Pure: has an out-of-sample record earned authority? Picks paid after one SE and beat the lane's average. */
    fun authority(selN: Int, selMean: Double, selSe: Double, allMean: Double): Boolean =
        selN >= AUTH_MIN_N && selMean.isFinite() && selSe.isFinite() && selMean - selSe > 0.0 &&
            (!allMean.isFinite() || selMean > allMean)

    /**
     * V5.0.8715 §THE_MODEL_REFUSES_ON_ITS_REFUSAL_RECORD — the 8712 edge dataset (72,220 labelled decisions, 3 days): the
     * prediction made before each outcome ranks it (rank IC +0.31; worst fifth -22 % net, best fifth -3 %), and LIVE-side
     * admission ignored it — 53 % of everything admitted carried a prediction of -20 % or worse and averaged -18.7 %; the
     * admitted coins predicted >= 0 averaged 0.0 %. The model could refuse only after its positive PICKS had paid
     * ([authority]); in a market where nothing pays that never happens, so the part of the model that works was switched
     * off by the part that has nothing to find. The right to refuse is now earned on the refusal's own out-of-sample
     * record: [AUTH_MIN_N]+ coins it predicted to lose, proven losing (mean + SE < 0) and worse than the coins it kept.
     */
    fun refusalAuthority8715(refN: Int, refMean: Double, refSe: Double, keepN: Int, keepMean: Double, keepSe: Double): Boolean =
        refN >= AUTH_MIN_N && refMean.isFinite() && refSe.isFinite() && refMean + REFUSAL_Z_8839 * refSe < 0.0

    /**
     * V5.0.8839 §A_REFUSAL_IS_EARNED_BY_WHAT_IT_REFUSES — supersedes 8750's separation and the kept cohort. 5.0.8837 report
     * (530 s after restart, the record restored): in EVERY lane the coins the model predicted to lose went on to lose —
     * BLUECHIP -8.8 % ± 2.0 (n474), CASHGEN -10.3 ± 1.5 (n248), CORE -11.4 ± 1.5 (n983), EXPRESS -13.0 ± 1.8 (n850),
     * MANIPULATED -12.3 ± 1.9 (n755), MOONSHOT -12.0 ± 1.7 (n864), PROJECT_SNIPER -17.9 ± 2.4 (n521), QUALITY -9.3 ± 1.8,
     * SHITCOIN -12.2 ± 1.7 (n900), TREASURY -8.6 ± 2.1 — and not one lane held the refusal, because the model keeps so few
     * coins (n0-15 a lane) that the kept side never reached [AUTH_MIN_N]. The gate counted 655 negative predictions bought
     * (edgeRefusal8827 letThrough, all UNEARNED). The owner's dataset to 17 Nov (51,545 15-minute labels): 89 % of admitted
     * decisions carried a negative prediction and averaged -9.5 %; the 676 admitted with a prediction >= 0 averaged +3.9 %.
     * Declining a trade returns zero. A cohort proven to lose money (its mean two standard errors below zero, net of the
     * round trip) is refused whatever the kept coins do; how well the kept coins pay is the PICKS' authority ([authority]),
     * a separate question.
     */
    private const val REFUSAL_Z_8839 = 2.0

    /**
     * V5.0.8865 §A_FORECAST_LOSS_THE_RECORD_ANSWERS — pure: have the coins the model forecast to lose paid? The mirror of
     * [authority] on the refusal record: [AUTH_MIN_N]+ of them, their mean one standard error above zero. Where that holds
     * the forecast is wrong on its own record and decides nothing for live money (CandidateAdmission8136.edgeModelRefusal8537).
     * It cannot hold together with [refusalAuthority8715] (mean two standard errors BELOW zero).
     */
    fun forecastLossPays8865(refN: Int, refMean: Double, refSe: Double): Boolean =
        refN >= AUTH_MIN_N && refMean.isFinite() && refSe.isFinite() && refMean - refSe > 0.0

    // superseded by V5.0.8839 — 8750 required the refused coins to SEPARATE from the kept ones (two SE of the difference,
    // AUTH_MIN_N each side). Two losing groups are both worth declining; the kept side's record still gates the picks.
    const val REFUSAL_CLIP_PCT_8715 = 200.0

    private val global = Ridge(DIM)
    private val byLane = HashMap<String, Ridge>()
    // Legacy records used log outcomes and pooled global and specialist predictions.
    private fun recordKey(lane: String, model: String) = "net|$lane|$model"
    /** V5.0.8722 — a lane the vector names keeps its own model; every other label (crypto, EVM, shadow tags) learns the global one. */
    private fun ownModel8722(l: String): Ridge? = if (l in LANES) byLane.getOrPut(l) { Ridge(DIM) } else null
    private fun activeModel(l: String) = if ((byLane[l]?.count ?: 0L) >= LANE_OWN_MIN_N) l else "GLOBAL"

    /** V5.0.8767 — the model whose verdict [predict8737] returns for [l] now: the mind once warm, else the tree, else the ridge. */
    private fun decidingKey8767(l: String): String = when {
        try { Mind8746.warm8767() } catch (_: Throwable) { false } -> Mind8746.KEY_8746
        TreeRanker8737.trainedRows8737() > 0L -> TreeRanker8737.KEY_8737
        else -> activeModel(l)
    }
    private val oos = HashMap<String, Oos>()
    private val learned = AtomicLong(0)
    private val skippedCold = AtomicLong(0)
    private val oldPredictionsIgnored8642 = AtomicLong(0)
    @Volatile private var replayStatus8642 = "not-needed"
    @Volatile private var loaded = false
    private val io = com.lifecyclebot.util.AppDispatchers.lowPriorityHeavyIo
    // Initialization owns the same model monitor as before, but a decision must never
    // wait for its binary/dataset read. A cold observation still freezes every input.
    private class LoadAttempt9329 { val started = java.util.concurrent.atomic.AtomicBoolean(false) }
    private val loadAttempt9329 = java.util.concurrent.atomic.AtomicReference<LoadAttempt9329?>()
    @Volatile private var loadOutcome9329 = "NOT_STARTED"
    @Volatile private var loadSubmitForTest9329: ((Runnable) -> Unit)? = null
    @Volatile private var loadBeforeReadForTest9329: (() -> Unit)? = null
    @Volatile private var loadDirectoryForTest9329: File? = null

    /** A decision's frozen features and the prediction made at that moment. */
    class Snap(val raw: Raw, x: DoubleArray, val pred: Double, val modelKey: String, val atMs: Long, val mint: String,
               val admitted: Boolean, val horizonMs: Long = 0L, val modelEpoch: Int = MODEL_EPOCH_8642,
               val targetStopPct9043: Double = Double.NaN, val targetRecipe9043: String = "",
               val targetStopBasis9043: String = "LEGACY_NOT_CAPTURED", val labelRecipe9043: String = "") {
        @Volatile private var vector9333: Any = x

        /** Public construction retains the caller's array; an expanded frozen vector also has stable identity. */
        val x: DoubleArray get() {
            val current = vector9333
            if (current is DoubleArray) return current
            return synchronized(this) {
                val latest = vector9333
                if (latest is DoubleArray) latest else
                    (latest as FrozenFeatureVector9333).materialize().also { vector9333 = it }
            }
        }

        /** Only the two owner factories call this, before publishing their privately built vector. */
        internal fun compactBeforePublication9333(): Snap = apply {
            val current = vector9333
            if (current is DoubleArray) FrozenFeatureVector9333.compactOrNull(current)?.let { vector9333 = it }
        }

        internal val vectorSize9333: Int get() = when (val current = vector9333) {
            is DoubleArray -> current.size
            else -> (current as FrozenFeatureVector9333).size
        }

        /** Called under the model monitor; the model consumes the scratch vector without retaining it. */
        internal fun trainingVector9333(scratch: DoubleArray): DoubleArray = when (val current = vector9333) {
            is DoubleArray -> current
            else -> (current as FrozenFeatureVector9333).copyInto(scratch)
        }
    }

    // Reused only inside synchronized(this) in learn; pending snapshots never own this array.
    private val trainingVector9333 = DoubleArray(DIM)

    // V5.0.8571 — the frozen decision snapshot travels with the labeler's pending checkpoint. It was memory-only, so every
    // observation restored after a restart (2,414 in the 8562 session) could never train the model: an hour-graded meme
    // lane rarely survives an hour of uptime, which is why the dataset held 1-10 rows per meme lane. NaN is "unobserved"
    // and JSON has no NaN, so doubles travel as strings.
    private fun d8571(v: Double): String = v.toString()
    private fun d8571(j: org.json.JSONObject, k: String): Double = CheckpointNumber9485.read(j.optString(k))

    fun encodeSnap8571(s: Snap): org.json.JSONObject {
        val r = s.raw
        val raw = org.json.JSONObject().put("lane", r.lane).put("source", r.source).put("phase", r.phase).put("flags", r.flags)
        listOf("liq" to r.liq, "mcap" to r.mcap, "ageMin" to r.ageMin, "runup" to r.runup, "pxPeak" to r.pxPeak, "dd" to r.dd,
            "bp" to r.bp, "chg5m" to r.chg5m, "chg1h" to r.chg1h, "volAccel" to r.volAccel, "top" to r.top, "v3" to r.v3,
            "costPct" to r.costPct, "holderVel" to r.holderVel, "txVel" to r.txVel, "curve" to r.curve, "turnover" to r.turnover,
            "newBuyers15s8666" to r.newBuyers15s8666,
        ).forEach { (k, v) -> raw.put(k, d8571(v)) }
        raw.put("scoreOrigin9645", r.scoreOrigin9645).put("mode9645", r.mode9645)
        raw.put("sustainedDemand", r.sustainedDemand).put("marketReclaim", r.marketReclaim)
        if (r.ext.size == LearnerColumns8798.SIZE) raw.put("ext8798", LearnerColumns8798.toJson(r.ext))
        return org.json.JSONObject().put("raw", raw).put("pred", d8571(s.pred)).put("horizonMs", s.horizonMs)
            .put("modelEpoch", s.modelEpoch)
            .put("targetStopPct9043", d8571(s.targetStopPct9043)).put("targetRecipe9043", s.targetRecipe9043)
            .put("targetStopBasis9043", s.targetStopBasis9043)
            .put("labelRecipe9043", s.labelRecipe9043)
            .put("key", s.modelKey).put("at", s.atMs).put("mint", s.mint).put("admitted", s.admitted)
            .also { o -> try { Mind8746.frozenFor8767(s.mint, r.lane, s.atMs)?.let { o.put("mind8767", org.json.JSONArray(it.map { v -> d8571(v) })) } } catch (_: Throwable) {} }
    }

    /** The feature vector is rebuilt from the frozen raw features ([vectorOf] is pure), so it is never stored. */
    fun decodeSnap8571(j: org.json.JSONObject?): Snap? {
        if (j == null) return null
        return try {
            val r = j.getJSONObject("raw")
            val raw = Raw(r.optString("lane"), r.optString("source"), d8571(r, "liq"), d8571(r, "mcap"), d8571(r, "ageMin"),
                d8571(r, "runup"), d8571(r, "pxPeak"), d8571(r, "dd"), d8571(r, "bp"), d8571(r, "chg5m"), d8571(r, "chg1h"),
                d8571(r, "volAccel"), d8571(r, "top"), r.optString("phase"), d8571(r, "v3"), d8571(r, "costPct"),
                d8571(r, "holderVel"), d8571(r, "txVel"), d8571(r, "curve"), d8571(r, "turnover"), r.optInt("flags"),
                d8571(r, "newBuyers15s8666"), r.optBoolean("sustainedDemand"), r.optBoolean("marketReclaim"),
                LearnerColumns8798.fromJson(r.optJSONObject("ext8798")),
                r.optString("scoreOrigin9645", "LEGACY_UNKNOWN"), r.optString("mode9645", "UNKNOWN"))
            j.optJSONArray("mind8767")?.let { a ->   // V5.0.8767 — the mind's frozen voters return with the pending decision
                try { Mind8746.restoreFrozen8767(j.optString("mint"), raw.lane, j.optLong("at"), DoubleArray(a.length()) { a.optDouble(it, Double.NaN) }) } catch (_: Throwable) {}
            }
            Snap(raw, vectorOf(raw), d8571(j, "pred"), j.optString("key"), j.optLong("at"), j.optString("mint"),
                j.optBoolean("admitted"), j.optLong("horizonMs"), j.optInt("modelEpoch", 0),
                d8571(j, "targetStopPct9043"), j.optString("targetRecipe9043"), j.optString("targetStopBasis9043", "LEGACY_NOT_CAPTURED"),
                j.optString("labelRecipe9043")).compactBeforePublication9333()
        } catch (_: Throwable) { null }
    }

    data class Verdict(val predPct: Double, val authority: Boolean, val modelKey: String, val trainedN: Long,
                       val oosSelN: Int, val oosSelMeanPct: Double, val oosSelSePct: Double, val oosAllMeanPct: Double,
                       /** V5.0.8715 — the model's refusals have earned authority on their own record ([refusalAuthority8715]). */
                       val refuses8715: Boolean = false,
                       /** V5.0.8865 — the coins it forecast to lose here have paid on their own record ([forecastLossPays8865]). */
                       val lossPays8865: Boolean = false,
                       /** V5.0.8868 — the conviction tier this forecast sits in that has earned authority (NaN = none). */
                       val conviction8868: Double = Double.NaN,
                       /** V5.0.8868 — that tier's proven lower bound (mean - SE), in the model's net %. */
                       val convictionLower8868: Double = Double.NaN)

    private fun lane(l: String) = l.trim().uppercase()

    /** V5.0.8747 — the paying-cell voter read at most once a minute per coin and lane (it rebuilds the playbook frame). */
    private val cellCache8747 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Double>>()
    private fun cellCached8747(ts: TokenState?, lane: String, now: Long): Double? {
        ts ?: return null
        val k = ts.mint + "|" + lane
        cellCache8747[k]?.let { if (now - it.first in 0L..60_000L) return it.second.takeIf { v -> v.isFinite() } }
        val v = try { PayingCell8723.evidence8723(ts, lane, now)?.meanPct } catch (_: Throwable) { null }
        if (cellCache8747.size > 20_000) cellCache8747.clear()
        cellCache8747[k] = now to (v ?: Double.NaN)
        return v
    }

    /**
     * V5.0.8737 — the boosted-tree ranker predicts once it has trained on this device's dataset; its record key is its own,
     * so it earns authority from nothing on its own out-of-sample picks and refusals. Until then the ridge answers.
     */
    private fun predict8737(raw: Raw, x: DoubleArray, mint: String, ts: TokenState? = null, freezeAtMs: Long? = null,
                            quiet8869: Boolean = false, ridgeReady9329: Boolean = true): Pair<Double, String> {
        val now = System.currentTimeMillis()
        if (!quiet8869) try { TreeRanker8737.maybeRetrain8737(dir()?.let { File(it, DATASET_FILE) }, now) } catch (_: Throwable) {}
        val tree = try { TreeRanker8737.predict8737(raw, mint) } catch (_: Throwable) { null }
        // V5.0.8746 — the mind: every voter, stacked; it answers only once it has learned (else tree / ridge as before).
        // A cold ridge cannot take the loader's monitor. The other voters still belong
        // to this decision and must be frozen now for their own later learning.
        val ridge = if (ridgeReady9329) predictLocked(x, raw.lane) else Double.NaN to "COLD"
        val cell = cellCached8747(ts, raw.lane, now)
        if (!quiet8869 && tree != null && tree >= 0.0) try { LlmAnalyst8746.request8746(raw, mint, now) } catch (_: Throwable) {}
        val llmP = try { LlmAnalyst8746.prob8746(mint, raw.lane, now) } catch (_: Throwable) { null }
        val f = Mind8746.features8746(tree ?: Double.NaN, ridge.first, cell ?: Double.NaN, llmP ?: Double.NaN)
        if (freezeAtMs != null) try { Mind8746.freeze8746(mint, raw.lane, freezeAtMs, f) } catch (_: Throwable) {}
        val mind = try { Mind8746.predict8746(f) } catch (_: Throwable) { null }
        if (!quiet8869) try { Mind8746.note8746(mint, raw.lane, f, mind, now) } catch (_: Throwable) {}
        return when {
            mind != null -> mind to Mind8746.KEY_8746
            tree != null -> tree to TreeRanker8737.KEY_8737
            else -> ridge
        }
    }

    @Synchronized private fun predictLocked(x: DoubleArray, laneKey: String): Pair<Double, String> {
        val own = byLane[laneKey]
        if (own != null && own.count >= LANE_OWN_MIN_N) return own.predict(x) to laneKey
        if (global.count >= WARM_N) return global.predict(x) to "GLOBAL"
        return Double.NaN to "COLD"
    }

    /**
     * Pure (V5.0.8553): the dataset's phase when the launch selector names none — it names a phase only for a dated coin under
     * 30 minutes, so 418 of 559 exported rows read "" for both "mature" and "age unknown". Both stay in the model's "other"
     * bucket (PHASES unchanged); the export now says which.
     */
    fun phaseOf8553(ageMin: Double): String = if (ageMin.isFinite() && ageMin > 30.0) "MATURE" else "UNKNOWN_AGE"

    /** V5.0.8610 — PocketLedger8610.verdict8610: the same observation the ledger learned from, read now. */
    fun rawFor8610(ts: TokenState, laneRaw: String, nowMs: Long): Raw = uncosted9729(ts, laneRaw, nowMs)

    /**
     * V5.0.9729 — the coin's observation is the coin's, not the lane's: about five questions in each of ten lane admissions built it again
     * (feature copy, learner columns, tape reads). One decision builds it once and every lane reads it under its own name, while the
     * coin's inputs, score and source stand.
     */
    private fun uncosted9729(ts: TokenState, laneRaw: String, nowMs: Long): Raw {
        val key = com.lifecyclebot.engine.cortex.LanePlaybook7907.inputStamp9729(ts)
        if (key == 0L) return rawOf(ts, laneRaw, Double.NaN, nowMs)
        val stamp = ((key * 31 + (ts.lastV3Score ?: Int.MIN_VALUE)) * 31 + ts.entryScore.toRawBits()) * 31 +
            ts.source.ifBlank { ts.tokenMap.sourceScanner }.hashCode()
        val shared = com.lifecyclebot.engine.DecisionAnswers9727.of(com.lifecyclebot.engine.DecisionAnswers9727.Metric.OBSERVATION,
            ts.mint, ts, stamp, nowMs) { rawOf(ts, laneRaw, Double.NaN, nowMs) }!!
        val own = lane(laneRaw)
        return if (shared.lane == own) shared else shared.copy(lane = own)
    }

    /** V5.0.9069 — CatchHead9069: the same observation at the entry's cost, as the dataset row it trained on recorded it. */
    fun rawCosted9069(ts: TokenState, laneRaw: String, costPct: Double, nowMs: Long): Raw = rawOf(ts, laneRaw, costPct, nowMs)

    /** Pure-ish: the raw observation of [ts] in [laneRaw] at [costPct] (playbook feature frame; unobserved stays NaN). */
    private fun rawOf(ts: TokenState, laneRaw: String, costPct: Double, nowMs: Long, freeze: Boolean = false): Raw {
        val cached = ts.lastV3Score
        val entry = ts.entryScore.takeIf { it != 0.0 } ?: Double.NaN
        val mode = if (freeze) com.lifecyclebot.engine.RuntimeModeAuthority.authority().name else "UNKNOWN"
        val current = if (freeze) com.lifecyclebot.engine.cortex.CortexCoinStack9287.v3(ts.mint, mode, nowMs) else null
        val f = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, nowMs) } catch (_: Throwable) { null }
        fun pos(v: Double?) = v?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
        return Raw(
            lane = lane(laneRaw), source = ts.source.ifBlank { ts.tokenMap.sourceScanner },
            liq = pos(f?.liq ?: ts.lastLiquidityUsd), mcap = pos(f?.mcap ?: ts.lastMcap), ageMin = f?.age ?: Double.NaN,
            runup = f?.runup ?: Double.NaN, pxPeak = f?.pxPeak ?: Double.NaN, dd = f?.dd ?: Double.NaN, bp = f?.bp ?: Double.NaN,
            chg5m = f?.chg5m ?: Double.NaN, chg1h = f?.chg1h ?: Double.NaN, volAccel = f?.volAccel ?: Double.NaN,
            top = f?.top ?: Double.NaN, phase = f?.launchPhase.orEmpty().ifBlank { phaseOf8553(f?.age ?: Double.NaN) },
            // V5.0.8803 — a coin V3 never scored has no score (47 % of the 5.0.8797 rows read v3 = 0, the default)
            v3 = cached?.toDouble() ?: entry.takeIf { it.isFinite() } ?: Double.NaN, costPct = costPct,
            scoreOrigin9645 = EdgeScoreSource9645.origin(cached, entry, current?.state, current?.score),
            mode9645 = mode,
            holderVel = f?.holderVel7978 ?: Double.NaN, txVel = f?.txVelocity ?: Double.NaN, curve = f?.curve7978 ?: Double.NaN,
            turnover = f?.turnover7978 ?: Double.NaN,
            flags = if (f == null) 0 else flagsOf(f.expertEntry7962, f.live7978, f.beta7978, f.migrated8308, f.structureHlReclaim,
                f.secondWave7974, f.crowdForming),
            newBuyers15s8666 = f?.newBuyers15s8666 ?: Double.NaN,
            sustainedDemand = f?.sustainedDemand == true, marketReclaim = f?.marketReclaim == true,
            ext = try { LearnerColumns8798.extract(ts, f, nowMs) } catch (_: Throwable) { DoubleArray(0) },
        )
    }

    /** Pure: the bit flags of the boolean facts, in [FLAGS] order. */
    fun flagsOf(vararg on: Boolean): Int { var m = 0; for ((i, b) in on.withIndex()) if (b && i < FLAGS.size) m = m or (1 shl i); return m }

    /** ForwardReturnLabeler7731.observe: freeze this decision's features and the model's prediction now. */
    fun snapshot(ts: TokenState, laneRaw: String, costPct: Double, admitted: Boolean, nowMs: Long = System.currentTimeMillis(),
                 labelRecipe9043: String = ""): Snap? = try {
        val ready9329 = ensureLoaded()
        val raw = rawOf(ts, laneRaw, costPct, nowMs, freeze = true)
        val x = vectorOf(raw)
        // The unavailable ridge contributes NaN; independently ready voters and their
        // frozen inputs retain this decision's clock. Nothing is rescored after restore.
        val (p, key) = predict8737(raw, x, ts.mint, ts, freezeAtMs = nowMs, ridgeReady9329 = ready9329)
        val stop = try { FieldManual7715.laneStopPct8392(raw.lane) } catch (_: Throwable) { Double.NaN }
        Snap(raw, x, p, key, nowMs, ts.mint, admitted, PocketLedger8610.targetHorizon(raw.lane),
            targetStopPct9043 = FrozenEdgeTarget9043.effectiveStop9043(stop), targetRecipe9043 = FrozenEdgeTarget9043.RECIPE,
            targetStopBasis9043 = if (stop.isFinite() && stop > 0.0) "LANE_POLICY" else "DEFAULT_STOP_UNAVAILABLE",
            labelRecipe9043 = labelRecipe9043).compactBeforePublication9333()
    } catch (_: Throwable) { null }

    /**
     * V5.0.8650: a cap at the DECISION instant cannot impose a 100%-400% ceiling on a FUTURE realised runner.
     * That 8617 outlier filter correctly rejected the old +518,638% and +1.4-billion-percent basis errors, but
     * silently dropped legitimate 500%-1,100% opportunities from every setup, sheet, model and forward learner.
     * A real same-venue chain price witness can validate a still larger move; without it the conservative 12x/50x
     * ceilings remain. An unknown market cap by itself supplies no evidence for a large win.
     */
    fun plausible8617(mcapUsd: Double, netPct: Double, chainWitness: Boolean = false): Boolean {
        // A spot position cannot lose more than the entire cost basis. Reject broken quote/basis
        // arithmetic from ALL learners; the log transform's -99.9% mathematical floor is not proof.
        if (!netPct.isFinite() || netPct < -100.0) return false
        // V5.0.8766 — code audit (data P0-5): a $50 M coin was allowed +1,200 % in minutes with no witness. A coin of ten
        // million or more is allowed +300 % unwitnessed (4x); a larger move needs the chain witness. The small-cap tiers stay:
        // their artifacts were removed at the source (8657 non-pump curve frames, 8764 seed bases), and a fresh pump launch
        // can 20x for real.
        val unwitnessedCap = when {
            !mcapUsd.isFinite() || mcapUsd <= 0.0 -> 400.0
            mcapUsd < 100_000.0 -> 5_000.0
            mcapUsd < LARGE_CAP_USD_8766 -> 1_200.0
            else -> LARGE_CAP_UNWITNESSED_PCT_8766
        }
        return netPct <= unwitnessedCap || (chainWitness && netPct <= 10_000.0)
    }
    const val LARGE_CAP_USD_8766 = 10_000_000.0
    const val LARGE_CAP_UNWITNESSED_PCT_8766 = 300.0
    private val implausible8617 = AtomicLong(0L)

    /**
     * Pure (V5.0.8803): a label whose exit mark IS its entry mark (gross exactly 0) with no chain print behind it saw no new
     * price in its horizon — a feed that did not move, not a market that did. 8.0 % of the 5.0.8797 dataset's labels (4,553;
     * 3,490 of them "fillable", 1,695 from Meteora pools) were exactly -cost this way: every one taught "this setup loses
     * its cost". It is not an outcome; no learner takes it.
     */
    fun noNewPrice8803(netPct: Double, costPct: Double, witnessed: Boolean): Boolean =
        !witnessed && netPct.isFinite() && costPct.isFinite() && kotlin.math.abs(netPct + costPct) <= 1e-6 * maxOf(1.0, kotlin.math.abs(costPct))
    private val noNewPriceCount8803 = AtomicLong(0L)

    /** ForwardReturnLabeler7731.book (slot60): score the frozen prediction out of sample, THEN learn from the outcome. */
    private val observations9645 = EdgeObservationBook9645()

    /** Model lock held. The later label remains available in the evidence store,
     * isolated from every reader of the training dataset. */
    private fun firstObservation9645(s: Snap, net: Double, target: Double, filled: Boolean, witnessed: Boolean): Boolean {
        val key = EdgeObservationBook9645.Key(s.mint, s.raw.lane.trim().uppercase(), s.atMs, s.horizonMs, s.raw.mode9645, s.modelEpoch)
        val outcome = EdgeObservationBook9645.Outcome(filled, net, target, LabelSight9204.seen9204(), witnessed)
        val result = observations9645.record(key, outcome)
        if (result == EdgeObservationBook9645.Result.FIRST) return true
        try {
            PipelineHealthCollector.labelInc("EDGE_LABEL_9645_" + result.name)
            val received = System.currentTimeMillis()
            val receipt = org.json.JSONObject().put("lane", key.lane).put("setup", "UNKNOWN")
                .put("decisionMs", key.at).put("horizonMs", key.horizon).put("recordedMs", received)
                .put("mode", key.mode).put("filled", filled).put("net", net).put("witness", witnessed)
                .put("seen", outcome.seen).put("disposition", result.name)
            if (target.isFinite()) receipt.put("target", target)
            archiveOrder9472(s, receipt, "EDGE_LABEL_9645")
        } catch (_: Throwable) { archiveMiss9472() }
        return false
    }

    fun learn(s: Snap, netPct: Double, chainWitness: Boolean = false) {
        if (!netPct.isFinite()) return
        // V5.0.8842 — a pending label may arrive after a clean-learning reset. Its pre-reset timestamp and
        // feature vector cannot re-teach a model that was rebuilt on the new, price-proven learning epoch.
        if (LearningEpoch8164.preEpoch8164(s.atMs) || s.modelEpoch != MODEL_EPOCH_8642) {
            oldPredictionsIgnored8642.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EDGE_PRE_EPOCH_LABEL_IGNORED_8842") } catch (_: Throwable) {}
            return
        }
        if (noNewPrice8803(netPct, s.raw.costPct, chainWitness)) {
            noNewPriceCount8803.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EDGE_LABEL_NO_NEW_PRICE_8803") } catch (_: Throwable) {}
            return
        }
        // An in-flight decision captured before the curve fix can arrive AFTER the new
        // model's first boot. Its stored prediction epoch identifies that old price basis;
        // never reintroduce its phantom outcome through the live learn path or pocket ledger.
        if (!venueScopedForLearning8663(s.mint, s.modelEpoch)) {
            try { PipelineHealthCollector.labelInc("EDGE_LEGACY_NONPUMP_UNSCOPED_8661") } catch (_: Throwable) {}
            return
        }
        // V5.0.8617 — an implausible 5-minute outcome never trains anything (the model, the pocket ledger, the dataset's
        // training rows). The 03:50 export held a $2.96 M day-old coin at +1,406,280,000 % with a -1.9 % 5 m move and a
        // $112 k coin at +518,638 %: 13 rows over 5 mints, each a mark from the wrong basis. The model learns ln(1 + net),
        // so one such row weighed ~1,650 against a normal label's single digits.
        if (!plausible8617(s.raw.mcap, netPct, chainWitness)) {
            implausible8617.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EDGE_LABEL_IMPLAUSIBLE_8617") } catch (_: Throwable) {}
            return
        }
        val target9043 = targetReceipt9043(s, netPct)
        if (target9043 == null) {
            invalidTargets9043.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EDGE_INVALID_TARGET_RECEIPT_9043") } catch (_: Throwable) {}
            return
        }
        val y = target9043.value
        // Labels retain their original caller/order. Unlike a decision, this background
        // mutation must finish initialization before adding a label that restore could erase.
        // The existing no-app-context path still learns in memory; it cannot claim a restored file.
        // Initialize inline when necessary: never await a task queued on this same IO worker.
        loadBlocking9329()
        // V5.0.8875 — the analyst's answer frozen with this decision, read before the mind consumes the frozen voters
        val llmP8875 = try { LlmBands8875.frozenP8875(Mind8746.frozenFor8767(s.mint, s.raw.lane, s.atMs)) } catch (_: Throwable) { Double.NaN }
        synchronized(this) {
            if (!firstObservation9645(s, netPct, y, true, chainWitness)) return
            if (target9043.origin == FrozenEdgeTarget9043.DECISION_FROZEN) decisionTargets9043.incrementAndGet() else legacyTargets9043.incrementAndGet()
            // A pending observation from the old model can teach its verified outcome, but its prediction
            // was made under a contaminated model. It must never earn walk-forward authority in this epoch.
            if (s.modelEpoch != MODEL_EPOCH_8642) oldPredictionsIgnored8642.incrementAndGet()
            else if (s.pred.isFinite()) oos.getOrPut(recordKey(s.raw.lane, s.modelKey)) { Oos() }.add(s.pred, y)
            else skippedCold.incrementAndGet()
            // V5.0.9204 — the pick / conviction authority files only a label that saw its coin (LabelSight9204)
            if (s.modelEpoch == MODEL_EPOCH_8642 && s.pred.isFinite() && LabelSight9204.seen9204())
                seen9204.getOrPut(recordKey(s.raw.lane, s.modelKey)) { Oos() }.add(s.pred, y)
            val x = if (s.modelEpoch == MODEL_EPOCH_8642 && s.vectorSize9333 == DIM) s.trainingVector9333(trainingVector9333) else vectorOf(s.raw)
            if (onceAcrossLanes8776(s.mint, s.atMs)) global.learn(x, y)   // V5.0.8776 — one coin decision, once
            ownModel8722(s.raw.lane)?.learn(x, y)
        }
        try { Mind8746.learn8746(s.mint, s.raw.lane, s.atMs, y) } catch (_: Throwable) {}
        val k = learned.incrementAndGet()
        appendDataset(s, netPct, witnessed = chainWitness, llmP8875 = llmP8875, target9043 = target9043)   // retain independently provable multi-X outcomes
        try { SignalTruth8825.note8825(s.mint, s.raw.ageMin, netPct, s.admitted) { k -> if (k == "pred") s.pred else signal8825(s.raw, k) } } catch (_: Throwable) {}   // V5.0.8825 / 8827
        try { PocketLedger8610.learn8610(s, netPct) } catch (_: Throwable) {}   // V5.0.8610 — the learned pocket ledger
        try { ManagedBands8719.learn8719(s.raw.lane, s.raw.liq, s.raw.mcap, netPct, s.raw.costPct,
            stopPct9043 = target9043.stopPct,
            decisionKey9043 = s.mint + "|" + s.atMs + "|" + s.raw.lane.trim().uppercase() + "|" + s.horizonMs) } catch (_: Throwable) {}
        try { PayingCell8723.learn8723(s.mint, s.raw.lane, s.raw.ageMin, s.raw.liq, netPct, s.atMs) } catch (_: Throwable) {}   // V5.0.8723
        // V5.0.9955 (R955): the agreement pocket no longer files labels; no pooled pocket record is read by a decision
        try { ReadyPocket9161.learn9161(s.mint, s.raw.lane, s.raw.liq, s.raw.ageMin, s.pred, s.admitted, netPct, s.atMs) } catch (_: Throwable) {}   // V5.0.9161 (9177: launch age, not V3)
        try { RepeatReady9176.learn9176(s.mint, s.raw.lane, s.pred, s.admitted, netPct, s.atMs) } catch (_: Throwable) {}   // V5.0.9176
        try { LlmBands8875.learn8875(s.mint, s.raw.lane, llmP8875, netPct, s.atMs) } catch (_: Throwable) {}   // V5.0.8875
        if (k % SAVE_EVERY == 0L) saveAsync()
        try { PipelineHealthCollector.labelInc("EDGE_MODEL_LEARNED_8537") } catch (_: Throwable) {}
    }

    /** The current verdict for [ts] in [laneRaw]: the prediction and whether this lane's model has earned authority. */
    fun verdict(ts: TokenState, laneRaw: String, costPct: Double, nowMs: Long = System.currentTimeMillis()): Verdict? = try {
        if (!ensureLoaded()) null else
            verdictOfRaw8869(ts, rawOf(ts, laneRaw, costPct, nowMs), try { TrajectoryVerdict8855.stageOf8855(ts, nowMs) } catch (_: Throwable) { "UNKNOWN" }, quiet = false)
    } catch (_: Throwable) { null }

    /**
     * V5.0.8869 — the same verdict for several lanes of one coin, read without the read's side effects (no tree retrain
     * check, no analyst request, no mind note): for SpecialistBrainBridge7542, which asks it of every lane whose native brain
     * said no on an adaptable rule. The coin's feature frame and stage are read once; each lane is costed at the current
     * entry ticket. The admission still reads [verdict] for the lane it decides.
     */
    fun quietVerdicts8869(ts: TokenState, lanes: Collection<String>, nowMs: Long = System.currentTimeMillis()): Map<String, Verdict> {
        if (lanes.isEmpty()) return emptyMap()
        return try {
            if (!ensureLoaded()) return emptyMap()
            val base = rawOf(ts, lanes.first(), Double.NaN, nowMs)
            val stage = try { TrajectoryVerdict8855.stageOf8855(ts, nowMs) } catch (_: Throwable) { "UNKNOWN" }
            val out = LinkedHashMap<String, Verdict>()
            for (l in lanes) {
                val cost = try { NetEdge8030.previewCostPct8869(ts, l) } catch (_: Throwable) { Double.NaN }
                verdictOfRaw8869(ts, base.copy(lane = lane(l), costPct = cost), stage, quiet = true)?.let { out[l] = it }
            }
            out
        } catch (_: Throwable) { emptyMap() }
    }

    private fun verdictOfRaw8869(ts: TokenState, raw: Raw, stage8865: String, quiet: Boolean): Verdict? = try {
        val x = vectorOf(raw)
        // V5.0.8747 — the voters (tree, paying cell, LLM cache, the mind) are read BEFORE the model lock; only the ridge
        // read inside predict8737 takes it (predictLocked). 8746 held the lock across the paying-cell feature read.
        val (p, key) = predict8737(raw, x, ts.mint, ts, quiet8869 = quiet)
        val stageAuthority8855 = try { TrajectoryVerdict8855.authority8855(raw.lane, stage8865) } catch (_: Throwable) { null }
        val stagePays8865 = try { TrajectoryVerdict8855.forecastLossPays8865(raw.lane, stage8865) } catch (_: Throwable) { null }
        synchronized(this) {
            val o = oos[recordKey(raw.lane, key)]
            // V5.0.9204 — a POSITIVE call (the lane's pick authority, a conviction tier) rests only on labels that saw the coin;
            //   the refusal records ([o]) keep every label (an optimistic label never acquits a loser)
            val sv = seen9204[recordKey(raw.lane, key)]
            val tier8868 = tierOf8868(p, sv)
            val trained = when (key) {
                TreeRanker8737.KEY_8737 -> TreeRanker8737.trainedRows8737()
                Mind8746.KEY_8746 -> TreeRanker8737.trainedRows8737()
                raw.lane -> byLane[raw.lane]?.count ?: 0L
                else -> global.count
            }
            // superseded by V5.0.9204 — authority and the pick record read [sv]; was "o != null && authority(o.selN, ...)" and o's picks
            Verdict(p, p.isFinite() && sv != null && authority(sv.selN, sv.selMean, sv.selSe, sv.allMean), key, trained,
                sv?.selN ?: 0, sv?.selMean ?: Double.NaN, sv?.selSe ?: Double.NaN, sv?.allMean ?: Double.NaN,
                // V5.0.8855 — a lane-stage that has earned its own trajectory record decides the refusal there; the lane's
                // single-read label record decides only until it has (TrajectoryVerdict8855.authority8855)
                refuses8715 = p.isFinite() && (stageAuthority8855 ?: (o != null && refusalAuthority8715(o.refN, o.refMean, o.refSe, o.keepN, o.keepMean, o.keepSe))),
                // V5.0.8865 — the same record, the other question: have the coins forecast to lose there paid?
                lossPays8865 = p.isFinite() && (stagePays8865 ?: (o != null && forecastLossPays8865(o.refN, o.refMean, o.refSe))),
                conviction8868 = tier8868,
                convictionLower8868 = if (sv == null || !tier8868.isFinite()) Double.NaN else
                    convictionLower8868(tier8868, DoubleArray(sv.tierN.size) { sv.tierMean8868(it) }, DoubleArray(sv.tierN.size) { sv.tierSe8868(it) }))
        }
    } catch (_: Throwable) { null }

    /**
     * Pure (V5.0.8868): the proven lower bound (mean - SE, the model's managed net %) of the record that makes [v] a
     * POSITIVE call — its conviction tier when that is what proves it, else the lane's picks — or NaN when it is not one.
     */
    fun provenLower8868(v: Verdict?): Double {
        if (v == null || callOf(v) != Call.POSITIVE) return Double.NaN
        if (v.conviction8868.isFinite() && v.predPct >= v.conviction8868 && v.convictionLower8868.isFinite()) return v.convictionLower8868
        return if (v.oosSelMeanPct.isFinite() && v.oosSelSePct.isFinite()) v.oosSelMeanPct - v.oosSelSePct else Double.NaN
    }

    private fun tierOf8868(p: Double, o: Oos?): Double = if (o == null) Double.NaN else
        convictionTier8868(p, o.tierN, DoubleArray(o.tierN.size) { o.tierMean8868(it) }, DoubleArray(o.tierN.size) { o.tierSe8868(it) }, o.allMean)

    /** Pure: the decision a verdict supports — NEGATIVE refuses, POSITIVE is proven evidence, NONE decides nothing. */
    enum class Call { NEGATIVE, POSITIVE, NONE }
    fun callOf(v: Verdict?): Call = when {
        v == null || !v.predPct.isFinite() -> Call.NONE
        // V5.0.9248 — graded on the coins' real paths and not separating them: the model's calls stand aside (EdgeTruth9248)
        EdgeTruth9248.standsAside9248() -> Call.NONE
        v.predPct < 0.0 && (v.authority || v.refuses8715) -> Call.NEGATIVE
        v.authority && v.predPct >= MIN_EDGE_PCT -> Call.POSITIVE
        // V5.0.8868 — or the forecast sits in a conviction tier that has earned the same bar on its own record
        v.conviction8868.isFinite() && v.predPct >= v.conviction8868 -> Call.POSITIVE
        else -> Call.NONE
    }

    // ── persistence and dataset ──────────────────────────────────────────────────────────────────────────────────────

    private fun dir(): File? = loadDirectoryForTest9329 ?: try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir } catch (_: Throwable) { null }

    /** V5.0.9069 — CatchHead9069 reads the labelled dataset beside the hour research rows. */
    fun datasetFile9069(): File? = dir()?.let { File(it, DATASET_FILE) }

    /** V5.0.8755 — StrategyLab8755 grades lab strategies on the same labelled decisions the edge model and the trees learn from. */
    internal fun datasetFile8755(): File? = dir()?.let { File(it, DATASET_FILE) }

    /** Schedule at most one cold load; decision readers never acquire the model's loading monitor. */
    private fun ensureLoaded(): Boolean {
        if (loaded) return true
        val attempt = LoadAttempt9329()
        if (!loadAttempt9329.compareAndSet(null, attempt)) return false
        val task = Runnable {
            if (attempt.started.compareAndSet(false, true)) {
                try { loadBlocking9329() }
                finally { loadAttempt9329.compareAndSet(attempt, null) }
            }
        }
        try { (loadSubmitForTest9329 ?: { work: Runnable -> io.execute(work) })(task) }
        catch (_: Exception) {
            // If submission queued then threw, a cancelled unstarted task becomes a no-op.
            // A task that actually started keeps ownership until its own finally completes.
            if (attempt.started.compareAndSet(false, true)) loadAttempt9329.compareAndSet(attempt, null)
            try { PipelineHealthCollector.labelInc("EDGE_MODEL_LOAD_SUBMIT_FAILED_9329") } catch (_: Throwable) {}
        }
        return loaded
    }

    /** Existing exclusive restore/replay body, also used inline by learning and synchronous saves. */
    private fun loadBlocking9329() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                loadBeforeReadForTest9329?.invoke()
                val f = File(dir() ?: return, MODEL_FILE)
                val current = f.exists() && DataInputStream(f.inputStream().buffered()).use { readLocked(it) }
                if (!current) {
                    // No opaque pre-8617 sufficient statistics or OOS verdicts survive. Original file remains
                    // untouched until a clean replay is saved; the raw labelled dataset is never deleted.
                    clearModel8642()
                    val (seen, used) = com.lifecyclebot.engine.JobCost8813.measureBackground8817("edgeReplay") { replayDataset8642(File(f.parentFile, DATASET_FILE)) }
                    replayStatus8642 = "rebuilt:$used/$seen"
                    try { PipelineHealthCollector.labelInc("EDGE_MODEL_REPLAY_VERIFIED_8642") } catch (_: Throwable) {}
                } else if (!conviction8868Loaded) {
                    com.lifecyclebot.engine.JobCost8813.measureBackground8817("edgeConvictionSeed") { seedConviction8868(File(f.parentFile, DATASET_FILE)) }
                }
                // V5.0.9005 — the age record is memory only and the replay above runs only when the model is rebuilt
                // ("replay8642=not-needed" on the 18:23 capture left it at 8 labels), so it is read from the dataset on its own
                if (current) { val ds9005 = File(f.parentFile, DATASET_FILE); io.execute { seedAgeProof9005(ds9005) } } else AgeProof9001.noteSeed9005("replayed")
                // V5.0.9204 — the seen-label authority is rebuilt from the dataset's "sawLow9204" rows on every load
                com.lifecyclebot.engine.JobCost8813.measureBackground8817("edgeSeenSeed9204") { seedSeen9204(File(f.parentFile, DATASET_FILE)) }
                loadOutcome9329 = if (current) "RESTORED" else "REPLAYED"
                loaded = true
                if (!current || convictionSeed8868.startsWith("seeded")) saveAsync()
            } catch (_: Throwable) {
                // Preserve the existing failure-to-cold policy, but do not describe a
                // cleared failed restore as restored authority or expose partial books.
                clearModel8642(); loadOutcome9329 = "FAILED_COLD"; loaded = true; replayStatus8642 = "failed-cold"
                try { PipelineHealthCollector.labelInc("EDGE_MODEL_LOAD_FAILED_8537") } catch (_: Throwable) {}
            }
        }
    }

    private fun clearModel8642() {
        observations9645.clear()
        global.clear8642(); byLane.clear(); oos.clear(); seen9204.clear()
    }

    /** Only real, fillable, plausible labels at the lane's intended horizon can seed a prediction model. */
    internal fun replayAccept8642(row: org.json.JSONObject): Boolean {
        if (!row.optBoolean("fill", false)) return false
        // The older export has no captured venue-price provenance. Its non-pump Solana mints
        // could have received a pump.fun curve mark from PumpPortal, RPC, Helius or cache,
        // regardless of their later discovery label. Reject those old observations from ALL
        // learned authorities; keep their raw JSONL untouched. Other chains are unaffected.
        val mint8660 = row.optString("mint")
        if (mint8660.isBlank()) return false
        // V5.0.8819 — the learning line applies to the dataset too: after a reset (or the clean rebuild) every learner that
        // replays this file (edge model, trees, pockets, paying cells, managed bands, strategy lab) reads only rows
        // recorded from the line on. Before, a reset re-seeded them from the whole file.
        if (LearningEpoch8164.preEpoch8164(row.optLong("t", 0L))) return false
        if (unscopedSolana8661(mint8660, row.optInt("venueScopeEpoch", 0))) return false
        val lane = row.optString("lane")
        val horizon = row.optLong("horizonMs", 0L)
        if (lane.isBlank() || horizon <= 0L || horizon != PocketLedger8610.targetHorizon(lane)) return false
        val net = row.optDouble("net", Double.NaN)
        if (FrozenEdgeTarget9043.hasReceipt9043(row) && FrozenEdgeTarget9043.read9043(row) == null) return false
        if (noNewPrice8803(net, row.optDouble("cost", Double.NaN), row.optBoolean("witness", false))) return false   // V5.0.8803
        return plausible8617(row.optDouble("mcap", Double.NaN), net, row.optBoolean("witness", false))
    }

    // ── V5.0.8863 §A_ROW_ITS_OWN_TEXT_REFUSES_IS_NOT_PARSED ──
    // Owner's phone on 5.0.8856, 185 s after start (report of 19 Nov 05:24, dataset export of the same minute, 57,955 rows,
    // 80 MB): the job meter lists five passes over this one file inside the first three minutes — treeParse 5.6 s of CPU,
    // pocketLedgerSeed 6.8 s, payingCellSeed 6.3 s, managedBandsSeed 6.7 s, strategyLab 3.6 s; the first four each ran for 14
    // to 20 s of wall time, while the process allocated about 5.4 GB a minute and its collector thread used 22 s of CPU a
    // minute. Every one of them builds a JSONObject for each line it reads and then asks [replayAccept8642], which refuses
    // a row on its first facts: "fill" is false, or its decision time "t" is before the learning line. On that export
    // 57,373 rows are before the line of 03:59 and 55 more are unfilled: 57,428 of 57,955 rows (99.1 %) were parsed only
    // to be refused, by each reader that reached them. With no reset line the unfilled rows alone are 12,323 (21 %).
    //
    // [datasetLine] writes "t" first and both as bare literals, so those two facts are read from the line's text. The test
    // answers true ONLY where replayAccept8642 would answer false for the object that line parses to (or the line does not
    // parse at all, which every reader also skips); anything it is not certain of is parsed as before. Checked against
    // every row of that export: 57,428 refused unparsed, none wrongly, none missed.
    private const val T_PREFIX_8863 = "{\"t\":"
    private const val T_KEY_8863 = "\"t\":"
    private const val FILL_KEY_8863 = "\"fill\""
    /** 18 digits always fit a Long; a longer number is left to the parser. */
    private const val T_MAX_DIGITS_8863 = 18

    /**
     * Pure: is [line] certain to be refused by [replayAccept8642], judged from its text alone?
     *  - its first key is "t", written once, a plain decimal with no leading zero (the parser reads a leading zero as
     *    octal) ending at a comma, and that time is before the learning line [epochMs]; or
     *  - the root's "fill" is written once, as the literal false.
     * Frozen recipes add nested objects to every current row. They do not change an unfilled row's replay eligibility.
     * A bounded text walk verifies the root fields without constructing those objects. Escaped root keys, duplicate
     * relevant keys and nonstandard or incomplete JSON fall back to the real parser, which remains authoritative.
     * [requireFilled] is false for age-coverage replay: that consumer must retain admitted, unfilled observations.
     */
    internal fun refusedUnparsed8863(line: String, epochMs: Long = LearningEpoch8164.epochMs8164(),
                                    requireFilled: Boolean = true): Boolean {
        val from = T_PREFIX_8863.length
        var beforeEpoch = false
        if (line.startsWith(T_PREFIX_8863) && line.indexOf(T_KEY_8863, from) < 0) {
            var i = from
            var t = 0L
            while (i < line.length && i - from < T_MAX_DIGITS_8863 && line[i] in '0'..'9') { t = t * 10L + (line[i] - '0'); i++ }
            beforeEpoch = i > from && line[from] != '0' && i < line.length && line[i] == ',' && LearningEpoch8164.preEpoch8164(t, epochMs)
        }
        if (!beforeEpoch) {
            if (!requireFilled) return false
            val f = line.indexOf(FILL_KEY_8863)
            if (f < 0) return false
            val colon = jsonSpace9316(line, f + FILL_KEY_8863.length)
            if (colon >= line.length || line[colon] != ':') return false
            if (!line.startsWith("false", jsonSpace9316(line, colon + 1))) return false
        }
        return DatasetRefusalText9316(line).refused(beforeEpoch, requireFilled)
    }

    private fun jsonSpace9316(line: String, start: Int): Int {
        var i = start
        while (i < line.length && (line[i] == ' ' || line[i] == '\t' || line[i] == '\r' || line[i] == '\n')) i++
        return i
    }

    /** Strict text recognition only; unsupported input is parsed by the existing consumer, never treated as a refusal. */
    private class DatasetRefusalText9316(private val line: String) {
        private var at = 0
        private var timeKeys = 0
        private var fillKeys = 0
        private var unfilled = false

        fun refused(beforeEpoch: Boolean, requireFilled: Boolean): Boolean {
            space()
            if (!objectValue(0, root = true)) return false
            space()
            return at == line.length && ((beforeEpoch && timeKeys == 1) || (requireFilled && fillKeys == 1 && unfilled))
        }

        private fun space() { at = jsonSpace9316(line, at) }
        private fun take(c: Char): Boolean {
            if (at >= line.length || line[at] != c) return false
            at++
            return true
        }

        private fun objectValue(depth: Int, root: Boolean = false): Boolean {
            if (depth > 32 || !take('{')) return false
            space()
            if (take('}')) return true
            while (at < line.length) {
                val keyStart = at + 1
                if (!stringValue(rootKey = root)) return false
                val keyLength = at - keyStart - 1
                val isTime = root && keyLength == 1 && line[keyStart] == 't'
                val isFill = root && keyLength == 4 && line.regionMatches(keyStart, "fill", 0, 4)
                if (isTime && ++timeKeys > 1 || isFill && ++fillKeys > 1) return false
                space()
                if (!take(':')) return false
                space()
                if (isFill) unfilled = line.startsWith("false", at)
                if (!value(depth + 1)) return false
                space()
                if (take('}')) return true
                if (!take(',')) return false
                space()
            }
            return false
        }

        private fun arrayValue(depth: Int): Boolean {
            if (depth > 32 || !take('[')) return false
            space()
            if (take(']')) return true
            while (at < line.length) {
                if (!value(depth + 1)) return false
                space()
                if (take(']')) return true
                if (!take(',')) return false
                space()
            }
            return false
        }

        private fun value(depth: Int): Boolean {
            if (depth > 32 || at >= line.length) return false
            return when (line[at]) {
                '{' -> objectValue(depth)
                '[' -> arrayValue(depth)
                '"' -> stringValue()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                '-', in '0'..'9' -> numberValue()
                else -> false
            }
        }

        private fun literal(text: String): Boolean {
            if (!line.startsWith(text, at)) return false
            at += text.length
            return true
        }

        private fun stringValue(rootKey: Boolean = false): Boolean {
            if (!take('"')) return false
            while (at < line.length) {
                val c = line[at++]
                if (c == '"') return true
                if (c < ' ') return false
                if (c == '\\') {
                    // An escaped root key may be another spelling of t/fill. Let JSONObject resolve it.
                    if (rootKey || at >= line.length) return false
                    when (line[at++]) {
                        '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                        'u' -> repeat(4) {
                            if (at >= line.length) return false
                            val hex = line[at++]
                            if (hex !in '0'..'9' && hex !in 'a'..'f' && hex !in 'A'..'F') return false
                        }
                        else -> return false
                    }
                }
            }
            return false
        }

        private fun numberValue(): Boolean {
            take('-')
            if (at >= line.length) return false
            if (line[at] == '0') at++ else {
                if (line[at] !in '1'..'9') return false
                while (at < line.length && line[at] in '0'..'9') at++
            }
            if (take('.')) {
                val begin = at
                while (at < line.length && line[at] in '0'..'9') at++
                if (at == begin) return false
            }
            if (take('e') || take('E')) {
                if (!take('+')) take('-')
                val begin = at
                while (at < line.length && line[at] in '0'..'9') at++
                if (at == begin) return false
            }
            return true
        }
    }

    /**
     * V5.0.8863 — the number of lines a line reader yields for [file], counted on its bytes: a line ends at \n, \r or \r\n
     * and a last line without a terminator counts (java.io.BufferedReader.readLine's rule; neither byte occurs inside a
     * UTF-8 multi-byte character). The readers that keep only the newest rows counted the file by decoding all 80 MB into
     * 58,000 strings and dropping them.
     */
    internal fun countLines8863(file: File): Int {
        if (!file.isFile) return 0
        val lf = 10.toByte()   // \n
        val cr = 13.toByte()   // \r
        var lines = 0
        var partial = false   // bytes read since the last terminator
        var afterCr = false    // the previous byte was \r: a \n now belongs to the same terminator
        val buf = ByteArray(1 shl 16)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                for (i in 0 until n) {
                    val b = buf[i]
                    if (b == lf) {
                        if (!afterCr) lines++
                        partial = false; afterCr = false
                    } else if (b == cr) {
                        lines++
                        partial = false; afterCr = true
                    } else {
                        partial = true; afterCr = false
                    }
                }
            }
        }
        return if (partial) lines + 1 else lines
    }

    /**
     * V5.0.8776 §ONE_COIN_ONCE — code audit (data P1-10): one decision pass observes a coin in every lane at the same instant,
     * and the global ridge learned it once per lane (up to 12x), so a single runner shrank the standard errors that gate
     * authority. The global model learns each (mint, decision instant) once; a lane's own model still learns its own label.
     */
    private val globalSeen8776 = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    internal fun onceAcrossLanes8776(mint: String, atMs: Long): Boolean {
        if (mint.isBlank() || atMs <= 0L) return true
        if (globalSeen8776.size > 200_000) globalSeen8776.clear()
        return globalSeen8776.putIfAbsent("$mint|$atMs", true) == null
    }

    /**
     * V5.0.8844 — replay the NEWEST rows within the dataset cap, not the first rows in the file.
     * The 17 Nov export contained 61,087 lines; the previous `seen++ >= DATASET_MAX_LINES`
     * discarded its last 1,087 rows, including 372 marked fillable and four labelled 500%+.
     * An unfilled-heavy dataset can grow past the cap between trim milestones. Two sequential
     * passes bound heap use without materialising 60,000 JSON strings or seeking by byte offset.
     * The callback observes the last [maxRows] physical lines in their original order.
     */
    internal fun streamLatestDatasetRows8844(file: File, maxRows: Int = DATASET_MAX_LINES, consume: (String) -> Unit): Int {
        require(maxRows > 0)
        if (!file.isFile) return 0
        val total = countLines8863(file)   // V5.0.8863 — counted on the bytes, no string per line
        val skip = (total - maxRows).coerceAtLeast(0)
        var index = 0
        file.forEachLine { line -> if (index++ >= skip) consume(line) }
        return total
    }

    /** One streaming replay, not readLines(): the dataset cannot be copied wholesale onto Android's heap. */
    private fun replayDataset8642(file: File): Pair<Int, Int> {
        if (!file.isFile) return 0 to 0
        var used = 0
        val seen = streamLatestDatasetRows8844(file) row8844@{ line ->
            try {
                if (refusedUnparsed8863(line)) return@row8844   // V5.0.8863 — refused by its own text: no object built
                val o = ResearchRow9729.of(line)
                if (!replayAccept8642(o)) return@row8844
                fun d(k: String) = column8801(o, k)
                val r = Raw(o.optString("lane").trim().uppercase(), o.optString("src"), d("liq"), d("mcap"), d("age"),
                    d("runup"), d("pxPeak"), d("dd"), d("bp"), d("chg5m"), d("chg1h"), d("volAccel"), d("top"),
                    o.optString("phase"), d("v3"), d("cost"), d("holderVel"), d("txVel"), d("curve"), d("turnover"), o.optInt("flags"),
                    d("newBuyers15s8666"), o.optBoolean("sustainedDemand"), o.optBoolean("marketReclaim"))
                val x = vectorOf(r)
                val y = trainingTarget9043(o)
                if (!y.isFinite()) return@row8844
                if (observations9645.record(o, y) != EdgeObservationBook9645.Result.FIRST) return@row8844
                if (onceAcrossLanes8776(o.optString("mint"), o.optLong("t", 0L))) global.learn(x, y, solveNow = false)   // V5.0.8776
                try { SignalTruth8825.note8825(o.optString("mint"), r.ageMin, d("net"), if (o.has("admitted")) o.optBoolean("admitted") else null) { k -> d(k) } } catch (_: Throwable) {}   // V5.0.8825 / 8827
                try { AgeProof9001.note9001(r.lane, r.ageMin, d("net"), o.optBoolean("admitted"), o.optBoolean("fill", true)) } catch (_: Throwable) {}   // V5.0.9001
                ownModel8722(r.lane)?.learn(x, y, solveNow = false)
                used++
            } catch (_: Throwable) { /* corrupted dataset row is excluded, never used as an outcome */ }
        }
        if (used > 0) { global.finishReplay8642(); byLane.values.forEach { it.finishReplay8642() } }
        // Historical predictions cannot supply a valid OOS bar; newly issued epochs earn authority afresh.
        oos.clear()
        return seen to used
    }

    private fun writeRidge(o: DataOutputStream, r: Ridge) {
        r.fold8722()
        o.writeDouble(r.n); o.writeLong(r.count)
        for (v in r.xtx) o.writeDouble(v)
        for (v in r.xty) o.writeDouble(v)
    }

    private fun readRidge(i: DataInputStream, r: Ridge) {
        r.n = i.readDouble(); r.count = i.readLong()
        for (k in r.xtx.indices) r.xtx[k] = i.readDouble()
        for (k in r.xty.indices) r.xty[k] = i.readDouble()
        r.weights = r.solve()
    }

    private fun readLocked(i: DataInputStream): Boolean {
        if (i.readInt() != DIM || i.readInt() != MODEL_EPOCH_8642) return false
        readRidge(i, global)
        repeat(i.readInt()) { val l = i.readUTF(); readRidge(i, byLane.getOrPut(l) { Ridge(DIM) }) }
        repeat(i.readInt()) {
            val l = i.readUTF(); val o = Oos()
            if (l.startsWith("net|")) oos[l] = o
            o.selN = i.readInt(); o.selSum = i.readDouble(); o.selSq = i.readDouble(); o.selWin = i.readInt()
            o.allN = i.readInt(); o.allSum = i.readDouble(); o.negN = i.readInt(); o.negSum = i.readDouble()
        }
        // V5.0.8715 — the refusal records follow the 8675 body; a file written before them simply ends here.
        try {
            if (i.readInt() == REFUSAL_BLOCK_8715) repeat(i.readInt()) {
                val l = i.readUTF(); val refN = i.readInt(); val refSum = i.readDouble(); val refSq = i.readDouble()
                val keepN = i.readInt(); val keepSum = i.readDouble()
                oos[l]?.let { o -> o.refN = refN; o.refSum = refSum; o.refSq = refSq; o.keepN = keepN; o.keepSum = keepSum }
            }
        } catch (_: java.io.EOFException) {}
        // V5.0.8750 — the kept cohort's spread; a file without it restarts every kept record (its separation is unknowable)
        var spread8750 = false
        try {
            if (i.readInt() == KEEP_SPREAD_BLOCK_8750) {
                repeat(i.readInt()) { val l = i.readUTF(); val sq = i.readDouble(); oos[l]?.keepSq = sq }
                spread8750 = true
            }
        } catch (_: java.io.EOFException) {}
        if (!spread8750) for (o in oos.values) { o.keepN = 0; o.keepSum = 0.0; o.keepSq = 0.0 }
        // V5.0.8868 — the conviction tiers; a file written before them is seeded from the dataset's frozen forecasts
        conviction8868Loaded = false
        try {
            if (i.readInt() == CONVICTION_BLOCK_8868) {
                val tiers = i.readInt()
                repeat(i.readInt()) {
                    val l = i.readUTF(); val o = oos[l]
                    for (t in 0 until tiers) {
                        val n = i.readInt(); val sum = i.readDouble(); val sq = i.readDouble()
                        if (o != null && t < o.tierN.size) { o.tierN[t] = n; o.tierSum[t] = sum; o.tierSq[t] = sq }
                    }
                }
                conviction8868Loaded = tiers == CONVICTION_TIERS_8868.size
            }
        } catch (_: java.io.EOFException) {}
        observations9645.restore(i)
        return true
    }

    @Volatile private var conviction8868Loaded = true
    @Volatile private var convictionSeed8868 = "-"

    /**
     * Pure (V5.0.8868): one dataset row as a tier outcome for the record key it was forecast under — (key, frozen forecast,
     * outcome in the model's unit) — or null: not accepted for learning, another model epoch, no frozen forecast.
     */
    /**
     * V5.0.9204 §THE_EDGE_MODEL_PROVES_A_PICK_ON_LABELS_THAT_SAW_THE_COIN — the pick authority and conviction tiers ([seen9204]),
     * filed live from labels LabelSight9204 calls seen and rebuilt here from the dataset rows that carry that verdict. The
     * 00:19 report's AUTHORITY (CORE, MANIPULATED) and every starred conviction tier (MOONSHOT 20: n46 +27.5 %, EXPRESS 20:
     * n51 +22.0 %, SHITCOIN 20: n43 +24.2 %) were read on labels that never saw their coin; none of the rows before 9204
     * carries the verdict, so the record starts empty and earns its bar (n30, mean - SE above zero and above the lane) anew.
     */
    private val seen9204 = HashMap<String, Oos>()
    @Volatile private var seenSeed9204 = "not-read"
    private fun seedSeen9204(file: File) {
        if (!file.isFile) { seenSeed9204 = "no-dataset"; return }
        val buckets = HashMap<String, Oos>()
        val seed = EdgeObservationBook9645()
        var used = 0
        // V5.0.9448 — the 11:37 report (5.0.9447, 7.7 min after a start): this job's own thread allocated 887 MB in one run
        //    (67 s wall, 18.7 s CPU) — every line of the window decoded to a String and every seen row parsed into a full
        //    JSONObject (~102 keys and its nested paths) on every start. The same rows, in the same order, through the same
        //    checks: only a line whose bytes hold the seen marker is decoded, and it is read into an object of the keys those
        //    checks read (seenRow9448; a line the light reader cannot read whole falls back to the full parse).
        val total9448 = countLines8863(file)
        val skip9448 = (total9448 - DATASET_MAX_LINES).coerceAtLeast(0)
        val row: (String) -> Unit = row@{ line ->
            try {
                if (refusedUnparsed8863(line)) return@row
                val o = seenRow9448(line) ?: org.json.JSONObject(line)
                if (LabelSight9204.rowSeen9204(o)) tierSeedRow8868(o)?.let {
                    if (seed.record(o, it.third) != EdgeObservationBook9645.Result.FIRST) return@row
                    buckets.getOrPut(it.first) { Oos() }.add(it.second, it.third); used++
                }
            } catch (_: Throwable) {}
        }
        // V5.0.10010 (R638) — while the whole file is the window (at most DATASET_MAX_LINES lines: no skip), the seed of the
        // rows up to the last complete line is kept beside the dataset (DatasetSeedCheckpoint9043: the file's prefix digest,
        // this build's version and the epochs), and a start reads only the rows appended since: the same rows through the
        // same checks in the same order. A trimmed or longer file, another build or a failed check reads it all as before.
        // 1 Jan 13:57 report (5.0.10004): edgeSeenSeed9204 own=360 MB, 21.7 s, inside the model load.
        var state10010 = "cold"
        if (skip9448 == 0) {
            val ckpt = File(file.parentFile, SEEN_CHECKPOINT_10010)
            val policy = seenPolicy10010()
            var from = 0L; var lines = 0L
            try {
                val c = DatasetSeedCheckpoint9043.restore(ckpt, file, policy) { input -> readSeen10010(input, buckets, seed) }
                if (c != null && c.lines <= DATASET_MAX_LINES) { from = c.offset; lines = c.lines; used = c.accepted.toInt(); state10010 = "restored" }
                else { buckets.clear(); seed.clear() }
            } catch (e: Throwable) {
                buckets.clear(); seed.clear(); used = 0; from = 0L; lines = 0L; state10010 = "rebuild"
                if (e is InterruptedException) { Thread.currentThread().interrupt(); throw e }
            }
            val end = DatasetSeedCheckpoint9043.completePrefix(file)
            lines += forEachMarkedLineRange10010(file, from, end, 0, SEEN_MARK_9448, row)
            if (end > from && lines <= DATASET_MAX_LINES) try {
                DatasetSeedCheckpoint9043.save(ckpt, file, policy, DatasetSeedCheckpoint9043.Cursor(end, lines, 0L, used.toLong(), used.toLong())) { out ->
                    writeSeen10010(out, buckets, seed)
                }
                state10010 += "/saved"
            } catch (e: Throwable) {
                state10010 += "/saveFailed:${e.javaClass.simpleName}"
                if (e is InterruptedException) { Thread.currentThread().interrupt(); throw e }
            }
            forEachMarkedLineRange10010(file, end, Long.MAX_VALUE, 0, SEEN_MARK_9448, row)   // an in-progress last line, as before
        } else forEachMarkedLine9448(file, skip9448, SEEN_MARK_9448, row)
        val seen = total9448
        synchronized(this) {
            seen9204.clear()
            seen9204.putAll(buckets)
        }
        seenSeed9204 = "seeded:$used/$seen checkpoint10010=$state10010"
    }

    private const val SEEN_CHECKPOINT_10010 = "seen_seed_10010.bin"
    private fun seenPolicy10010(): String = "seen=10010;build=${try { com.lifecyclebot.BuildConfig.VERSION_NAME } catch (_: Throwable) { "?" }};" +
        "edge=$MODEL_EPOCH_8642;venue=$VENUE_SCOPE_EPOCH_8660;epoch=${LearningEpoch8164.epochMs8164()};max=$DATASET_MAX_LINES"

    /** V5.0.10010 — every field of each seen record and the observation book, in their iteration order. */
    internal fun writeSeen10010(out: java.io.DataOutputStream, buckets: Map<String, Oos>, seed: EdgeObservationBook9645) {
        out.writeInt(buckets.size)
        for ((k, o) in buckets) {
            out.writeUTF(k)
            out.writeInt(o.selN); out.writeDouble(o.selSum); out.writeDouble(o.selSq); out.writeInt(o.selWin)
            out.writeInt(o.allN); out.writeDouble(o.allSum); out.writeInt(o.negN); out.writeDouble(o.negSum)
            out.writeInt(o.refN); out.writeDouble(o.refSum); out.writeDouble(o.refSq)
            out.writeInt(o.keepN); out.writeDouble(o.keepSum); out.writeDouble(o.keepSq)
            out.writeInt(o.tierN.size); for (t in o.tierN.indices) { out.writeInt(o.tierN[t]); out.writeDouble(o.tierSum[t]); out.writeDouble(o.tierSq[t]) }
        }
        seed.write(out)
    }

    internal fun readSeen10010(input: java.io.DataInputStream, buckets: MutableMap<String, Oos>, seed: EdgeObservationBook9645) {
        buckets.clear()
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val k = input.readUTF(); val o = Oos()
            o.selN = input.readInt(); o.selSum = input.readDouble(); o.selSq = input.readDouble(); o.selWin = input.readInt()
            o.allN = input.readInt(); o.allSum = input.readDouble(); o.negN = input.readInt(); o.negSum = input.readDouble()
            o.refN = input.readInt(); o.refSum = input.readDouble(); o.refSq = input.readDouble()
            o.keepN = input.readInt(); o.keepSum = input.readDouble(); o.keepSq = input.readDouble()
            require(input.readInt() == o.tierN.size) { "seen tiers changed" }
            for (t in o.tierN.indices) { o.tierN[t] = input.readInt(); o.tierSum[t] = input.readDouble(); o.tierSq[t] = input.readDouble() }
            buckets[k] = o
        }
        seed.restore(input)
    }

    // ── V5.0.9448 §THE_SEEN_SEED_READS_ONLY_WHAT_IT_USES ──
    /** The seen marker's bytes (ASCII): a line without them is not decoded. */
    internal val SEEN_MARK_9448: ByteArray = ("\"" + LabelSight9204.FIELD_9204 + "\":true").toByteArray(Charsets.US_ASCII)

    /** Every key the seen seed's checks read: rowSeen9204, tierSeedRow8868 -> replayAccept8642 (and its gates), trainingTarget9043,
     *  FrozenEdgeTarget9043's receipt (with its nested labelRecipe9043), managedTarget8722. */
    internal val SEEN_KEYS_9448: Set<String> = hashSetOf(LabelSight9204.FIELD_9204, "fill", "mint", "t", "venueScopeEpoch", "lane", "mode9645",
        "horizonMs", "net", "cost", "witness", "mcap", "modelEpoch", "model", "pred", "targetRecipe9043", "targetOrigin9043",
        "targetInputNet9043", "targetStopPct9043", "targetCostPct9043", "trainingTarget9043", "labelRecipe9043")

    /**
     * Pure: the raw JSON text of each top-level member of [line] named in [keys] (nested objects / arrays whole), in the line's
     * order, the last of a repeated key winning as a full parse would; null when the line is not one well-formed top-level object
     * this reader can walk (the caller then parses it whole).
     */
    internal fun topLevelValues9448(line: String, keys: Set<String>): LinkedHashMap<String, String>? {
        val out = LinkedHashMap<String, String>()
        val n = line.length
        fun ws(i0: Int): Int { var i = i0; while (i < n && (line[i] == ' ' || line[i] == '\t' || line[i] == '\n' || line[i] == '\r')) i++; return i }
        fun endOfString(i0: Int): Int {   // i0 at the opening quote; returns the index after the closing quote, -1 if unterminated
            var i = i0 + 1
            while (i < n) { val c = line[i]; if (c == '\\') i += 2 else if (c == '"') return i + 1 else i++ }
            return -1
        }
        fun endOfValue(i0: Int): Int {
            if (i0 >= n) return -1
            return when (line[i0]) {
                '"' -> endOfString(i0)
                '{', '[' -> {
                    var depth = 0; var i = i0
                    while (i < n) {
                        when (line[i]) {
                            '"' -> { i = endOfString(i); if (i < 0) return -1; continue }
                            '{', '[' -> depth++
                            '}', ']' -> { depth--; if (depth == 0) return i + 1 }
                        }
                        i++
                    }
                    -1
                }
                else -> { var i = i0; while (i < n && line[i] != ',' && line[i] != '}' && line[i] != ' ' && line[i] != '\t' && line[i] != '\r' && line[i] != '\n') i++; if (i == i0) -1 else i }
            }
        }
        var i = ws(0)
        if (i >= n || line[i] != '{') return null
        i = ws(i + 1)
        if (i < n && line[i] == '}') return if (ws(i + 1) == n) out else null
        while (true) {
            if (i >= n || line[i] != '"') return null
            val ke = endOfString(i); if (ke < 0) return null
            val key = line.substring(i + 1, ke - 1)
            if (key.indexOf('\\') >= 0) return null   // an escaped name: the full parse reads it
            i = ws(ke); if (i >= n || line[i] != ':') return null
            val vs = ws(i + 1); val ve = endOfValue(vs); if (ve < 0) return null
            if (key in keys) { out.remove(key); out[key] = line.substring(vs, ve) }
            i = ws(ve)
            if (i < n && line[i] == ',') { i = ws(i + 1); continue }
            if (i < n && line[i] == '}') return if (ws(i + 1) == n) out else null
            return null
        }
    }

    /** The seen seed's row: an object of [SEEN_KEYS_9448] only, or null to fall back to the full parse. */
    internal fun seenRow9448(line: String): org.json.JSONObject? {
        val raw = topLevelValues9448(line, SEEN_KEYS_9448) ?: return null
        val sb = StringBuilder(raw.values.sumOf { it.length + 24 } + 2).append('{')
        var first = true
        for ((k, v) in raw) { if (!first) sb.append(','); first = false; sb.append('"').append(k).append("\":").append(v) }
        return org.json.JSONObject(sb.append('}').toString())
    }

    /** Pure on the file: true when [line] (bytes [from, until) of [buf]) holds [mark]. */
    private fun holds9448(buf: ByteArray, from: Int, until: Int, mark: ByteArray): Boolean {
        val last = until - mark.size
        var i = from
        outer@ while (i <= last) {
            for (j in mark.indices) if (buf[i + j] != mark[j]) { i++; continue@outer }
            return true
        }
        return false
    }

    /**
     * The lines of [file] from index [skip] on, split exactly as File.forEachLine / countLines8863 split them (\n, \r, \r\n; a
     * last unterminated line counts), decoded (UTF-8) and handed to [consume] only when their bytes hold [mark].
     */
    internal fun forEachMarkedLine9448(file: File, skip: Int, mark: ByteArray, consume: (String) -> Unit) {
        forEachMarkedLineRange10010(file, 0L, Long.MAX_VALUE, skip, mark, consume)
    }

    /**
     * V5.0.10010 — [forEachMarkedLine9448] over the bytes from [fromByte] (a line start) up to [toByte]: the same line
     * splitting and the same decode; answers the lines it passed (skipped or not).
     */
    internal fun forEachMarkedLineRange10010(file: File, fromByte: Long, toByte: Long, skip: Int, mark: ByteArray, consume: (String) -> Unit): Long {
        var line = ByteArray(8_192); var len = 0
        var index = 0L; var afterCr = false; var partial = false
        fun emit() {
            if (index++ >= skip && holds9448(line, 0, len, mark)) consume(String(line, 0, len, Charsets.UTF_8))
            len = 0; partial = false
        }
        val buf = ByteArray(1 shl 16)
        java.io.FileInputStream(file).use { input ->
            if (fromByte > 0L) input.channel.position(fromByte)
            var remaining = if (toByte == Long.MAX_VALUE) Long.MAX_VALUE else (toByte - fromByte).coerceAtLeast(0L)
            while (remaining > 0L) {
                val r = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (r < 0) break
                if (remaining != Long.MAX_VALUE) remaining -= r
                for (k in 0 until r) {
                    val b = buf[k]
                    if (b == 10.toByte()) { if (!afterCr) emit(); afterCr = false; continue }
                    afterCr = false
                    if (b == 13.toByte()) { emit(); afterCr = true; continue }
                    if (len == line.size) line = line.copyOf(line.size * 2)
                    line[len++] = b; partial = true
                }
            }
        }
        if (partial) emit()
        return index
    }

    internal fun seenLine9204(): String {
        if (!loaded) return "seenAuthority9204[state=${loadState9329()} records=UNKNOWN picks=UNKNOWN]"
        return synchronized(this) {
            "seenAuthority9204[$seenSeed9204 records=${seen9204.size} picks=${seen9204.values.sumOf { it.selN }} " +
                "rule=a POSITIVE call (pick authority, conviction tier) rests only on labels that saw the coin (>3 marks); refusals read every label]"
        }
    }

    internal fun tierSeedRow8868(o: org.json.JSONObject): Triple<String, Double, Double>? {
        if (!replayAccept8642(o)) return null
        if (o.optInt("modelEpoch", 0) != MODEL_EPOCH_8642) return null
        val model = o.optString("model").trim()
        val pred = o.optDouble("pred", Double.NaN)
        val net = o.optDouble("net", Double.NaN)
        val lane = o.optString("lane").trim().uppercase()
        if (model.isEmpty() || lane.isEmpty() || !pred.isFinite() || !net.isFinite()) return null
        val target = trainingTarget9043(o)
        return if (target.isFinite()) Triple(recordKey(lane, model), pred, target) else null
    }

    /**
     * V5.0.8868 — a model file from before the tiers starts them from the dataset: every accepted row of this model epoch
     * since the learning line, its forecast frozen when it was decided and its outcome observed after. Those are the same
     * pairs the live record adds (out of sample by construction); only the tiers are filled, the picks and refusal records
     * already hold them.
     */
    private fun seedConviction8868(file: File) {
        val seed = EdgeObservationBook9645()
        // a block from another tier grid was read only in part: the seed rebuilds every tier from nothing
        for (o in oos.values) { o.tierN.fill(0); o.tierSum.fill(0.0); o.tierSq.fill(0.0) }
        if (!file.isFile) { convictionSeed8868 = "no-dataset"; return }
        var used = 0
        val seen = streamLatestDatasetRows8844(file) row@{ line ->
            try {
                if (refusedUnparsed8863(line)) return@row
                val observation = ResearchRow9729.of(line)
                val r = tierSeedRow8868(observation) ?: return@row
                if (seed.record(observation, r.third) != EdgeObservationBook9645.Result.FIRST) return@row
                oos.getOrPut(r.first) { Oos() }.addTier8868(r.second, r.third)
                used++
            } catch (_: Throwable) {}
        }
        convictionSeed8868 = "seeded:$used/$seen"
        try { PipelineHealthCollector.labelInc("EDGE_CONVICTION_SEEDED_8868") } catch (_: Throwable) {}
    }

    /** V5.0.9005 — one background read of the labelled dataset into AgeProof9001 (the same rows the replay accepts). */
    private fun seedAgeProof9005(file: File) {
        if (!file.isFile) { AgeProof9001.noteSeed9005("no-dataset"); return }
        var used = 0
        val seen = try {
            streamLatestDatasetRows8844(file) row@{ line ->
                try {
                    if (refusedUnparsed8863(line, requireFilled = false)) return@row
                    val o = ResearchRow9729.of(line)
                    if (LearningEpoch8164.preEpoch8164(o.optLong("t", 0L))) return@row
                    if (!o.optBoolean("admitted")) return@row
                    if (!o.optBoolean("fill", false)) { AgeProof9001.note9001(o.optString("lane"), column8801(o, "age"), Double.NaN, true, false); return@row }   // V5.0.9006
                    if (!replayAccept8642(o)) return@row
                    AgeProof9001.note9001(o.optString("lane"), column8801(o, "age"), column8801(o, "net"), true, true)
                    used++
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) { -1 }
        AgeProof9001.noteSeed9005(if (seen < 0) "failed" else "seeded:$used/$seen")
        try { PipelineHealthCollector.labelInc("AGE_PROOF_SEEDED_9005") } catch (_: Throwable) {}
    }

    private fun saveAsync() { io.execute { saveNow() } }

    /** Persist the model and its out-of-sample record (also called when the service stops). */
    private val checkpointWriter = Any()

    fun saveNow() {
        loadBlocking9329()
        synchronized(checkpointWriter) { saveFrozen9290() }
    }

    private fun saveFrozen9290() {
        try {
            val d = dir() ?: return
            val tmp = File(d, "$MODEL_FILE.tmp")
            val bytes = java.io.ByteArrayOutputStream()
            DataOutputStream(bytes).use { o ->
                synchronized(this) {
                    o.writeInt(DIM)
                    o.writeInt(MODEL_EPOCH_8642)
                    writeRidge(o, global)
                    o.writeInt(byLane.size); for ((l, r) in byLane) { o.writeUTF(l); writeRidge(o, r) }
                    o.writeInt(oos.size); for ((l, s) in oos) {
                        o.writeUTF(l); o.writeInt(s.selN); o.writeDouble(s.selSum); o.writeDouble(s.selSq); o.writeInt(s.selWin)
                        o.writeInt(s.allN); o.writeDouble(s.allSum); o.writeInt(s.negN); o.writeDouble(s.negSum)
                    }
                    o.writeInt(REFUSAL_BLOCK_8715); o.writeInt(oos.size); for ((l, s) in oos) {
                        o.writeUTF(l); o.writeInt(s.refN); o.writeDouble(s.refSum); o.writeDouble(s.refSq); o.writeInt(s.keepN); o.writeDouble(s.keepSum)
                    }
                    o.writeInt(KEEP_SPREAD_BLOCK_8750); o.writeInt(oos.size); for ((l, s) in oos) { o.writeUTF(l); o.writeDouble(s.keepSq) }
                    // V5.0.8868 — the conviction tiers
                    o.writeInt(CONVICTION_BLOCK_8868); o.writeInt(CONVICTION_TIERS_8868.size); o.writeInt(oos.size)
                    for ((l, s) in oos) {
                        o.writeUTF(l)
                        for (t in CONVICTION_TIERS_8868.indices) { o.writeInt(s.tierN[t]); o.writeDouble(s.tierSum[t]); o.writeDouble(s.tierSq[t]) }
                    }
                    observations9645.write(o)
                }
            }
            tmp.outputStream().buffered().use { bytes.writeTo(it) }
            if (!tmp.renameTo(File(d, MODEL_FILE))) tmp.delete()
        } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("EDGE_MODEL_SAVE_FAILED_8537") } catch (_: Throwable) {} }
    }

    /** Pure: one dataset row (JSON) — the raw observation, the frozen prediction and the outcome. */
    fun datasetLine(s: Snap, net: Double, filled: Boolean = true, witnessed: Boolean = false, labelObservedAtMs: Long? = null,
                    llmP8875: Double = Double.NaN, target9043: FrozenEdgeTarget9043.Receipt? = targetReceipt9043(s, net)): String {
        fun n(v: Double) = if (v.isFinite()) "%.6g".format(java.util.Locale.US, v) else "null"
        val r = s.raw
        // The device may still be delivering decisions frozen on a PRE-fix APK. An 8661
        // serializer must never retroactively stamp those old observations as venue-safe.
        val venueScope8661 = if (s.modelEpoch >= VENUE_SCOPE_EPOCH_8660) VENUE_SCOPE_EPOCH_8660 else 0
        return "{\"t\":${s.atMs},\"horizonMs\":${s.horizonMs},\"mint\":${org.json.JSONObject.quote(s.mint)},\"lane\":\"${r.lane}\",\"src\":\"${r.source.replace("\"", "").take(60)}\"," +
            "\"liq\":${n(r.liq)},\"mcap\":${n(r.mcap)},\"age\":${n(r.ageMin)},\"runup\":${n(r.runup)},\"pxPeak\":${n(r.pxPeak)}," +
            "\"dd\":${n(r.dd)},\"bp\":${n(r.bp)},\"chg5m\":${n(r.chg5m)},\"chg1h\":${n(r.chg1h)},\"volAccel\":${n(r.volAccel)}," +
            "\"top\":${n(r.top)},\"holderVel\":${n(r.holderVel)},\"txVel\":${n(r.txVel)},\"curve\":${n(r.curve)},\"turnover\":${n(r.turnover)},\"newBuyers15s8666\":${n(r.newBuyers15s8666)},\"sustainedDemand\":${r.sustainedDemand},\"marketReclaim\":${r.marketReclaim}," +
            "\"flags\":${r.flags},\"phase\":\"${r.phase}\",\"v3\":${n(r.v3)},\"cost\":${n(r.costPct)},\"admitted\":${s.admitted}," +
            "\"scoreOrigin9645\":${org.json.JSONObject.quote(r.scoreOrigin9645)},\"mode9645\":${org.json.JSONObject.quote(r.mode9645)}," +
            "\"pred\":${n(s.pred)},\"llmP\":${n(llmP8875)},\"model\":\"${s.modelKey}\",\"modelEpoch\":${s.modelEpoch},\"venueScopeEpoch\":$venueScope8661,\"net\":${n(net)},\"fill\":$filled,\"witness\":$witnessed,\"labelObservedAtMs\":${labelObservedAtMs ?: "null"}" +
            (target9043?.fields9043() ?: ",\"targetRecipe9043\":\"INVALID\",\"targetOrigin9043\":\"INVALID_RECEIPT\"") +
            ",\"targetStopBasis9043\":" + org.json.JSONObject.quote(s.targetStopBasis9043) +
            (if (s.labelRecipe9043.isNotBlank()) ",\"labelRecipe9043\":" + s.labelRecipe9043 + ",\"labelRecipeOrigin9043\":\"DECISION_FROZEN\""
             else ",\"labelRecipeOrigin9043\":" + org.json.JSONObject.quote(ForwardLabelRecipe9043.LEGACY)) +
            LabelSight9204.field9204() +   // V5.0.9204 — whether this label saw its coin
            LearnerColumns8798.toRow(r.ext) + "}"
    }

    /**
     * V5.0.8546 — a 5-minute outcome whose entry could not be rebased to a fillable mark (fast meme coins: no reachable mark
     * inside the rebase window) is written to the dataset flagged "fill":false — research coverage of every meme lane — and
     * never trains the model (its entry price is not one a buy could have got). 8537 exports held TREASURY / CASHGEN / crypto
     * only: not one SHITCOIN, MOONSHOT or EXPRESS decision.
     */
    fun recordUnfilled8546(s: Snap, netPct: Double, chainWitness: Boolean = false) {
        if (!netPct.isFinite()) return
        loadBlocking9329()
        synchronized(this) {
            if (!firstObservation9645(s, netPct, Double.NaN, false, chainWitness)) return
        }
        unfilled8546.incrementAndGet()
        appendDataset(s, netPct, filled = false, witnessed = chainWitness)
    }
    private val pending9472 = AtomicLong()
    internal fun archiveMiss9472() {
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ORDER_ARCHIVE_MISS_9472") } catch (_: Throwable) {}
    }

    /** Permanent, exportable evidence only. No managed net and no path into the legacy training loader. */
    internal fun archiveOrder9472(s: Snap, receipt: org.json.JSONObject, kind: String = "ORDER_SIGNALS_9472") {
        if (pending9472.incrementAndGet() > 32) {
            pending9472.decrementAndGet()
            archiveMiss9472()
            return
        }
        try {
            io.execute {
                try {
                    val mode = if (kind == "EDGE_LABEL_9645") s.raw.mode9645 else "UNKNOWN"
                    val key = CoinGrades9286.Key(s.mint, mode, receipt.getString("lane"), receipt.getString("setup"))
                    val body = receipt.put("snapshot", encodeSnap8571(s)).toString()
                    CoinGrades9286.note(CoinGrades9286.Event(key, receipt.getLong("decisionMs"), kind,
                        receipt.getLong("horizonMs").toString(), receipt.getLong("recordedMs"), body))
                } catch (_: Exception) { archiveMiss9472() } finally { pending9472.decrementAndGet() }
            }
        } catch (_: Exception) { pending9472.decrementAndGet(); archiveMiss9472() }
    }

    private val unfilled8546 = AtomicLong(0)
    private val lastTrimMilestone8642 = AtomicLong(0)
    // V5.0.8844 — unfillable observations are exported too. Their volume can exceed the 60k replay cap
    // without `learned` advancing, so physical writes must trigger the periodic bounded trim as well.
    private val datasetAppends8844 = AtomicLong(0)

    private fun appendDataset(s: Snap, net: Double, filled: Boolean = true, witnessed: Boolean = false, llmP8875: Double = Double.NaN,
                              target9043: FrozenEdgeTarget9043.Receipt? = targetReceipt9043(s, net)) {
        val line = try { datasetLine(s, net, filled, witnessed, System.currentTimeMillis(), llmP8875, target9043) } catch (_: Throwable) { return }
        try { NetworkTier8873.note8873(s.mint, s.raw.ageMin, s.raw.mcap, LearnerColumns8798.valueOf8873(s.raw.ext, "venue"), net, filled) } catch (_: Throwable) {}   // V5.0.8873
        try { AgeProof9001.note9001(s.raw.lane, s.raw.ageMin, net, s.admitted, filled) } catch (_: Throwable) {}   // V5.0.9001
        io.execute {
            try {
                val f = File(dir() ?: return@execute, DATASET_FILE)
                // V5.0.9264 — the row also carries its coin's real path from the decision (TruePathLabel9264), on this IO thread
                val line9264 = try { TruePathLabel9264.withColumns9264(line, TruePathLabel9264.columnsFor9264(s.mint, s.atMs)) } catch (_: Throwable) { line }
                f.appendText(line9264 + "\n")
                try { TruePathLabel9264.queue9266(s.mint, s.atMs) } catch (_: Throwable) {}   // V5.0.9266 — its full hour, read 61 min after the decision
                // Count/check every 5k physical appends, even when every new label is unfillable.
                // Run on the model's single IO worker; stream the retained tail without readLines().
                val physicalCheck8844 = datasetAppends8844.incrementAndGet() % 5_000L == 0L
                val milestone = learned.get() / 5_000L
                val learnedCheck8642 = milestone > lastTrimMilestone8642.get() && lastTrimMilestone8642.getAndSet(milestone) < milestone
                if (physicalCheck8844 || learnedCheck8642) {
                    trimDataset8642(f)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun trimDataset8642(file: File) {
        var lines = 0
        file.forEachLine { lines++ }
        if (lines <= DATASET_MAX_LINES) return
        val skip = lines - 45_000
        val tmp = File(file.parentFile, "$DATASET_FILE.trim")
        var idx = 0
        tmp.bufferedWriter().use { out ->
            file.forEachLine { line -> if (idx++ >= skip) out.appendLine(line) }
        }
        if (!tmp.renameTo(file)) tmp.delete() // preserve the original if replacement fails
    }

    /** The dataset file (for the report's Save to Downloads), or null. */
    fun datasetFile(): File? {
        val d = dir() ?: return null
        return try { File(d, DATASET_FILE).takeIf { it.exists() && it.length() > 0 } } catch (_: Throwable) { null }
    }

    /** Brief: per lane, the out-of-sample record and authority. */
    fun statusLine(): String {
        if (!ensureLoaded()) return "edge8537[state=${loadState9329()} authority=UNAVAILABLE replay8642=$replayStatus8642]"
        return synchronized(this) {
        val lanes = byLane.keys.toSortedSet()
        val rows = lanes.joinToString(" · ") { l ->
            // V5.0.8767 — code audit (learning 5, buy 5): the line printed the ridge's record while the mind (or the tree)
            // decided, so the record refusing live coins was invisible. It prints the deciding model's record, named.
            val key8767 = decidingKey8767(l)
            val o = oos[recordKey(l, key8767)]; val r = byLane[l]
            val auth = o != null && authority(o.selN, o.selMean, o.selSe, o.allMean)
            "$l[by=$key8767 n${r?.count ?: 0} oosPicks=n${o?.selN ?: 0}/${pct(o?.selMean)}±${pct(o?.selSe)} all=${pct(o?.allMean)} avoid=${pct(o?.negMean)} refuse8715=n${o?.refN ?: 0}/${pct(o?.refMean)}±${pct(o?.refSe)}vsKept=n${o?.keepN ?: 0}/${pct(o?.keepMean)}±${pct(o?.keepSe)} conv8868=${convictionLine8868(o)} ${if (auth) "AUTHORITY" else if (o != null && refusalAuthority8715(o.refN, o.refMean, o.refSe, o.keepN, o.keepMean, o.keepSe)) "REFUSES" else "learning"}]"
        }
        seenLine9204() + " " + "edge8537[trained=${global.count} learned=${learned.get()} cold=${skippedCold.get()} implausible8617=${implausible8617.get()} noNewPrice8803=${noNewPriceCount8803.get()} oldPredIgnored8642=${oldPredictionsIgnored8642.get()} replay8642=$replayStatus8642 convSeed8868=$convictionSeed8868 target9043=decision:${decisionTargets9043.get()}/legacyLabelTime:${legacyTargets9043.get()}/invalid:${invalidTargets9043.get()} legacyReplay=LEGACY_RECOMPUTED minEdge=+${MIN_EDGE_PCT}% authBar=n$AUTH_MIN_N,mean-se>0,>lane state=${loadState9329()}] ${rows.ifBlank { "no labels yet" }}"
        }
    }

    internal fun loadState9329(): String = if (loaded) loadOutcome9329 else
        if (loadAttempt9329.get() != null) "LOADING" else "NOT_STARTED"

    /** Actual-owner IO boundary controls; tests retain the production decoder, learner and writer. */
    internal fun coldLoadForTest9329(directory: File, submit: ((Runnable) -> Unit)? = null, beforeRead: (() -> Unit)? = null) {
        check(loadAttempt9329.get() == null) { "Prior load still owns its claim" }
        synchronized(this) {
            resetForTest8537()
            globalSeen8776.clear()
            loadDirectoryForTest9329 = directory
            loadSubmitForTest9329 = submit
            loadBeforeReadForTest9329 = beforeRead
            loadOutcome9329 = "NOT_STARTED"
            loaded = false
        }
    }

    internal fun ioForTest9329(task: () -> Unit) = io.submit(task)
    internal fun clearLoadPortsForTest9329() {
        check(loadAttempt9329.get() == null) { "Prior load still owns its claim" }
        loadSubmitForTest9329 = null; loadBeforeReadForTest9329 = null; loadDirectoryForTest9329 = null
        resetForTest8537()
    }

    private fun pct(v: Double?) = if (v != null && v.isFinite()) "%+.1f%%".format(v) else "-"

    /** V5.0.8868 — each conviction tier's record, a tier that has earned authority marked with `*`. */
    private fun convictionLine8868(o: Oos?): String = if (o == null) "-" else CONVICTION_TIERS_8868.indices.joinToString("/") { t ->
        val ok = authority(o.tierN[t], o.tierMean8868(t), o.tierSe8868(t), o.allMean)
        "${CONVICTION_TIERS_8868[t].toInt()}:n${o.tierN[t]}${pct(o.tierMean8868(t))}${if (ok) "*" else ""}"
    }

    internal fun resetForTest8537() = synchronized(this) {
        observations9645.clear()
        byLane.clear(); oos.clear(); seen9204.clear(); learned.set(0); skippedCold.set(0); loaded = true
        global.clear8642(); oldPredictionsIgnored8642.set(0); replayStatus8642 = "test"; loadOutcome9329 = "TEST_READY"
    }

    /** Test seam: learn one labelled raw observation directly (no file IO). */
    internal fun learnRawForTest8537(r: Raw, net: Double) = synchronized(this) {
        val x = vectorOf(r)
        val (p, key) = predictLocked(x, r.lane)
        val y = managedTarget8722(r.lane, net, r.costPct)
        if (p.isFinite()) oos.getOrPut(recordKey(r.lane, key)) { Oos() }.add(p, y)
        global.learn(x, y)
        ownModel8722(r.lane)?.learn(x, y)
        learned.incrementAndGet()
        key
    }

    internal fun predictRawForTest8537(r: Raw): Pair<Double, String> = predictLocked(vectorOf(r), r.lane)

    internal fun oosForTest8537(lane: String): Oos? = synchronized(this) { oos[recordKey(lane(lane), activeModel(lane(lane)))] }
}
