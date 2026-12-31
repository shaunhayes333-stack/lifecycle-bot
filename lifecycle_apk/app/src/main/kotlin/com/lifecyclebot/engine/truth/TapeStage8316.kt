package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.TokenMetricStageRouter.Stage
import com.lifecyclebot.engine.market.LaunchTape7921

/**
 * V5.0.8316 §A_STAGE_FROM_THE_PRINTS — the lifecycle stage of a young coin whose metric stage never formed.
 *
 * Owner, 5.0.8314: "are we hitting tokens early as they build, not dumping?" TokenMetricStageRouter.snapshot reads
 * UNKNOWN exactly when bp / chg / shape are missing (no pair poll yet), and judgeStage7928 returns null on UNKNOWN (no
 * stage evidence), so the cheat sheet's "peak exhaustion and dumping need a confirmed reclaim" rule could not stop a
 * buy on a coin whose stage data never arrived — the coins the launch lanes buy most. The coin's OWN executed prints
 * (TradeTape8100, one venue; else the 45-minute launch tape LaunchTape7921) say what the metrics would have said:
 *
 *  - DUMPING: at least [DUMP_OFF_PEAK_PCT_8316] off its recent peak with a sell-dominated tape over the last
 *    [FLOW_WINDOW_MS_8316] (buy share under [SELL_DOMINATED_BUY_SHARE_PCT_8316] or net SOL out).
 *  - PEAK_EXHAUSTION: extended (at least [EXHAUSTED_FROM_FIRST_PCT_8316] over its first print), off the peak but not
 *    yet a dump, and the tape has turned sell-dominated.
 *  - FRESH_LAUNCH (under 3 min) / BASE_START: early buying is building (LaunchTape7921.earlyPass8165's bars — buy share
 *    at least [BUILD_BUY_SHARE_PCT_8316], price at most [BUILD_MAX_FROM_FIRST_PCT_8316] over its first print, at most
 *    [BUILD_MAX_OFF_PEAK_PCT_8316] off its peak, net SOL in).
 *
 * Fewer than [MIN_PRINTS_8316] executed prints or no flow in the window: null (V5.0.9922: at any age) — the
 * stage stays UNKNOWN. Nothing is fabricated: no prints, no stage. The read only feeds the stage sheet (laneFit /
 * judgeStage7928) the way a metric stage would; every other gate decides as before.
 */
object TapeStage8316 {
    private const val FLOW_WINDOW_MS_8316 = 3L * 60_000L
    private const val PEAK_WINDOW_MS_8316 = 15L * 60_000L
    const val MIN_PRINTS_8316 = 6
    private const val MIN_FLOW_PRINTS_8316 = 3
    private const val FRESH_MAX_AGE_MIN_8316 = 3.0
    /** V5.0.9922 — the launch tape's whole-life features still name a stage only in its first 20 minutes (its own window). */
    private const val LAUNCH_MAX_AGE_MIN_8316 = 20.0
    private const val DUMP_OFF_PEAK_PCT_8316 = 25.0
    private const val EXHAUSTED_OFF_PEAK_PCT_8316 = 10.0
    private const val EXHAUSTED_FROM_FIRST_PCT_8316 = 70.0
    private const val SELL_DOMINATED_BUY_SHARE_PCT_8316 = 45.0
    private const val BUILD_BUY_SHARE_PCT_8316 = 60.0
    private const val BUILD_MAX_FROM_FIRST_PCT_8316 = 60.0
    private const val BUILD_MAX_OFF_PEAK_PCT_8316 = 20.0

    /** One tape-derived stage read: the stage and the prints it rests on. */
    data class Read8316(
        val stage: Stage,
        val offPeakPct: Double,
        val fromFirstPct: Double,
        val buySharePct: Double,
        val netSol: Double,
        val prints: Int,
        val source: String,
    ) {
        val compact: String get() = "stageFromTape8316=${stage.name} src=$source prints=$prints offPeak=${"%.0f".format(offPeakPct)}% " +
            "fromFirst=${"%+.0f".format(fromFirstPct)}% buyShare=${"%.0f".format(buySharePct)}% net=${"%.2f".format(netSol)}SOL"
    }

    /** Pure: the stage the shape and flow numbers name (null = no stage from them). */
    fun stageOf8316(offPeakPct: Double, fromFirstPct: Double, buySharePct: Double, netSol: Double, ageMin: Double): Stage? {
        if (!offPeakPct.isFinite() || !fromFirstPct.isFinite() || !buySharePct.isFinite() || !netSol.isFinite()) return null
        val sellDominated = buySharePct < SELL_DOMINATED_BUY_SHARE_PCT_8316 || netSol < 0.0
        return when {
            offPeakPct >= DUMP_OFF_PEAK_PCT_8316 && sellDominated -> Stage.DUMPING
            offPeakPct >= EXHAUSTED_OFF_PEAK_PCT_8316 && fromFirstPct >= EXHAUSTED_FROM_FIRST_PCT_8316 && sellDominated -> Stage.PEAK_EXHAUSTION
            buySharePct >= BUILD_BUY_SHARE_PCT_8316 && netSol > 0.0 &&
                fromFirstPct <= BUILD_MAX_FROM_FIRST_PCT_8316 && offPeakPct <= BUILD_MAX_OFF_PEAK_PCT_8316 ->
                if (ageMin.isFinite() && ageMin <= FRESH_MAX_AGE_MIN_8316) Stage.FRESH_LAUNCH else Stage.BASE_START
            // V5.0.9967 (R407 amended) — owner 31 Dec on 5.0.9955: "its interpreting that data wrong". A coin its own buyers
            //    were carrying up (buy share 60 %+, net SOL in, within 20 % of its high) but already more than 60 % over its
            //    first print in the window matched no case here and was left UNKNOWN, so R267 refused it as a coin nobody read
            //    (9955: stageUnread9806 refused=968 in 21 min). Its own trades name it: a markup.
            buySharePct >= BUILD_BUY_SHARE_PCT_8316 && netSol > 0.0 && fromFirstPct > BUILD_MAX_FROM_FIRST_PCT_8316 &&
                offPeakPct <= BUILD_MAX_OFF_PEAK_PCT_8316 -> Stage.CONTROLLED_MARKUP
            else -> null
        }
    }

    /**
     * Pure: the stage read from [prints] (oldest first, one venue, executed prints only). Price from the peak and from the
     * first print over the whole list; buy share and net SOL over the last [FLOW_WINDOW_MS_8316] before [nowMs].
     */
    fun classify8316(prints: List<TradeTape8100.Print8128>, nowMs: Long, ageMin: Double): Read8316? {
        // V5.0.9922 (R407) — at any age: the 20-minute cap (MAX_AGE_MIN_8316) left an older coin with few stored price rows UNKNOWN
        //   while its own trades were on the tape, and the admission parked it as missing data that no arrival could answer (31 Dec
        //   05:12 report, 5.0.9902: Adobmp +469 % deferred on "shape,chg,bp" with 416 of its own trades heard, first decision 2.5 h
        //   in; CZ64Zh +5180 %, prGVMC +357 % the same). The life read (CoinLife9603: past its life peak) still outranks this read in
        //   TokenMetricStageRouter, so an old coin under its old high is not named a base here.
        // V5.0.9727 — one pass over the shared prints; it used to build four filtered lists per read (P0-02)
        var n = 0
        var first = 0.0
        var last = 0.0
        var peak = 0.0
        var flowN = 0
        var buySol = 0.0
        var sellSol = 0.0
        for (i in prints.indices) {
            val p = prints[i]
            if (p.priceOnly || !p.priceSol.isFinite() || p.priceSol <= 0.0) continue
            if (n == 0) first = p.priceSol
            n++
            last = p.priceSol
            if (p.priceSol > peak) peak = p.priceSol
            if (nowMs - p.atMs !in 0L..FLOW_WINDOW_MS_8316 || !p.sol.isFinite() || p.sol <= 0.0) continue
            flowN++
            if (p.isBuy) buySol += p.sol else sellSol += p.sol
        }
        if (n < MIN_PRINTS_8316) return null
        val offPeak = ((1.0 - last / peak) * 100.0).coerceAtLeast(0.0)
        val fromFirst = (last / first - 1.0) * 100.0
        if (flowN < MIN_FLOW_PRINTS_8316) return null
        if (!(buySol + sellSol > 0.0)) return null
        val buyShare = buySol / (buySol + sellSol) * 100.0
        val stage = stageOf8316(offPeak, fromFirst, buyShare, buySol - sellSol, ageMin) ?: return null
        return Read8316(stage, offPeak, fromFirst, buyShare, buySol - sellSol, n, "tape8100")
    }

    /** The coin's position against its own recent high and low, read from the trades that made it. */
    class Shape9727(val prints: Int, val vsPeak: Double, val runupPct: Double, val ddPct: Double)
    private const val SHAPE_MIN_SPAN_MS_9727 = 60_000L

    /**
     * Pure (V5.0.9727): the chart position from [prints] (oldest first), for a coin whose stored price rows are still too few.
     * 24 Dec report: "stage unresolved" held coins 1,931 times on four lanes while their own trades were on the tape. The high
     * and the low are the second most extreme trade, so one odd print makes neither; under a minute of trades is no chart.
     * [Shape9727.prints] counts the trades inside [windowMs], the same window the stored rows are counted over.
     */
    fun shape9727(prints: List<TradeTape8100.Print8128>, nowMs: Long, windowMs: Long): Shape9727? {
        var n = 0; var recent = 0
        var firstAt = 0L; var lastAt = 0L
        var last = 0.0
        var hi = 0.0; var hi2 = 0.0
        var lo = Double.MAX_VALUE; var lo2 = Double.MAX_VALUE
        for (i in prints.indices) {
            val p = prints[i]
            if (p.priceOnly || !p.priceSol.isFinite() || p.priceSol <= 0.0 || p.atMs > nowMs) continue
            if (n++ == 0) firstAt = p.atMs
            lastAt = p.atMs
            if (nowMs - p.atMs <= windowMs) recent++
            last = p.priceSol
            if (last >= hi) { hi2 = hi; hi = last } else if (last > hi2) hi2 = last
            if (last <= lo) { lo2 = lo; lo = last } else if (last < lo2) lo2 = last
        }
        if (n < MIN_PRINTS_8316 || lastAt - firstAt < SHAPE_MIN_SPAN_MS_9727) return null
        val peak = maxOf(hi2, last)
        val low = minOf(lo2, last)
        return Shape9727(recent, last / peak, (last / low - 1.0) * 100.0, (1.0 - last / peak) * 100.0)
    }

    /** Pure: the same read from the launch tape's features (its whole-life buy share / net and price from first / peak). */
    fun classifyLaunch8316(f: LaunchTape7921.Feat?): Read8316? {
        if (f == null || f.trades8287 < MIN_PRINTS_8316 || !f.fromPeakPct.isFinite() || !f.fromFirstPct.isFinite()) return null
        if (f.ageMin.isFinite() && f.ageMin > LAUNCH_MAX_AGE_MIN_8316) return null
        val offPeak = (-f.fromPeakPct).coerceAtLeast(0.0)
        val share = if (f.bpAll8287.isFinite()) f.bpAll8287 else f.buySharePct
        val stage = stageOf8316(offPeak, f.fromFirstPct, share, f.crowdNetSol, f.ageMin) ?: return null
        return Read8316(stage, offPeak, f.fromFirstPct, share, f.crowdNetSol, f.trades8287, "launchTape7921")
    }

    /**
     * Runtime (TokenMetricStageRouter.snapshot, the UNKNOWN arm only): the coin's stage from its own prints, counted as
     * STAGE_FROM_TAPE_8316_<stage>. Null (UNKNOWN stays) without enough prints (the launch-tape fallback only in a coin's first 20 minutes).
     */
    fun stageFromTape8316(mint: String, ageMin: Double, nowMs: Long = System.currentTimeMillis()): Read8316? = try {
        if (mint.isBlank()) null else {   // V5.0.9922 (R407) — any age, as classify8316
            val launch = try { LaunchTape7921.features(mint, nowMs) } catch (_: Throwable) { null }
            val age = if (ageMin.isFinite()) ageMin else launch?.ageMin ?: Double.NaN
            val read = classify8316(TradeTape8100.prints8128(mint, nowMs, PEAK_WINDOW_MS_8316), nowMs, age) ?: classifyLaunch8316(launch)
            if (read != null) try { PipelineHealthCollector.labelInc("STAGE_FROM_TAPE_8316_${read.stage.name}") } catch (_: Throwable) {}
            read
        }
    } catch (_: Throwable) { null }
}
