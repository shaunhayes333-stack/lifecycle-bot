package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.market.BuyerFlow8666
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8546 §EVENT_STRATEGY_FAMILIES — owner: "take everything you suggested, improve, upgrade or expand on the ideas and
 * implement them".
 *
 * Why a new layer: the evidence (8302 .. 8542 logs) says the meme stack buys strength. 28 of 48 runner-style live buys were
 * tops; at / near the high 0 of 8 live wins in 8542; BREAKOUT / PEAK / DUMP stage records -12 .. -22 % in every runner lane;
 * BASE the only paying stage. The 26 lane brains qualify on hard-coded price / cap / age snapshots, and the evidence is
 * split over so many cells (n ~7 each) that nothing ever proves. So: five event families, each a specific, testable
 * market event read from the coin's own 1-minute bars and its buyers, shared across every lane so evidence accumulates.
 *
 *  PULLBACK_RECLAIM   impulse (+25 % .. +400 % from its base inside 30 bars) -> pullback 15 .. 55 % off the peak -> a higher
 *                     low held for 2 bars -> the last bar reclaims (closes above the low bar's high and the prior close) while
 *                     still >= 12 % under the peak; buyers in control (2-min buy share of SOL >= 55 %, net SOL > 0).
 *  BASE_BREAKOUT_FLOW a tight base (8 .. 20 bars inside a 15 % range) broken by 2 .. 12 % (not extended), confirmed by
 *                     buyers: >= 6 buys in 2 min, buy share >= 60 %, buy size not shrinking (trend >= 0.8).
 *  GRADUATION_RETEST  a pump.fun coin first seen graduated <= 60 min ago that pulled back >= 10 % from its post-migration
 *                     high, held a higher low and reclaimed with buyers in control.
 *  WALLET_CLUSTER     >= 2 distinct tracked proven wallets bought in 5 min, the price <= 30 % over its 15-min low (not a
 *                     chase), and the tape is not being dumped on (2-min buy share >= 50 %).
 *  RANGE_LOW          established coins (liquidity >= $100k, >= 24 h old): a 12-hour 15-minute range 15 .. 60 % wide, price
 *                     in its lowest quarter, the range low not broken in the last 3 bars, net SOL flowing in over 5 min.
 *
 * Every signal opens a PAPER position in MemePaperTrader8544's book (both runtime modes; it never touches a live slot),
 * exits on the family's exit style (runner families on a born-runner lane's levers for young / small coins, the scalp
 * ladder otherwise) and books net of the priced round trip. V5.0.8687 — a family's paper record is reported (statusLine
 * "paperProven"), never a LIVE edge: the paper book's exits are not live's (8680: 40% of its closes LOST_MARK, its stops
 * averaging -23% against live's -4..-13%), so its record cannot carry a coin past a live door.
 * Hard safety (HARD_BLOCK tier) is never traded, paper or live.
 */
object MemeStrategies8546 {
    // V5.0.8650 — the initial curve move is often over before nine CLOSED 1m candles exist.
    // Preserve the older families' minute-scale evidence and learn this early episode separately.
    // V5.0.8692 — DIP_BUY_VOLUME and FOLLOW_SIZE: the expert playbook's dip-buy and follow-size entries (ExpertSetups8692).
    enum class Family8546 { PULLBACK_RECLAIM, BASE_BREAKOUT_FLOW, GRADUATION_RETEST, WALLET_CLUSTER, RANGE_LOW, EARLY_FLOW_RECLAIM,
        DIP_BUY_VOLUME, FOLLOW_SIZE, SIGNED_DEMAND_FORMING_8845 }

    data class Signal8546(val family: Family8546, val exitLane: String, val why: String)

    private const val PROVEN_MIN_N_8546 = 30
    private const val PROVEN_MIN_PF_8546 = 1.3
    private const val EVAL_GAP_MS_8546 = 15_000L
    private const val PER_TICK_8546 = 120
    // 8663: reserve a bounded first look at executed-print mints; the original
    // round-robin still gets the rest of its budget each cycle.
    private const val PRIORITY_TAPE_PER_TICK_8663 = 48
    private const val SIGNAL_TTL_MS_8546 = 120_000L

    // ── pure detectors (closed 1-minute bars, oldest first) ──

    private fun hi(c: Candle) = if (c.highUsd > 0.0) c.highUsd else c.priceUsd
    private fun lo(c: Candle) = if (c.lowUsd > 0.0) c.lowUsd else c.priceUsd

    /** Pure: impulse -> pullback -> higher low -> reclaim, on [bars]; the why, or null. */
    fun pullbackReclaim8546(bars: List<Candle>): String? {
        val b = bars.takeLast(30).filter { it.priceUsd > 0.0 }
        if (b.size < 8) return null
        val peakIdx = b.indices.maxByOrNull { hi(b[it]) } ?: return null
        if (peakIdx < 2 || peakIdx > b.size - 4) return null
        val base = b.subList(0, peakIdx).minOf { lo(it) }
        val peak = hi(b[peakIdx])
        val impulse = peak / base
        if (!impulse.isFinite() || impulse < 1.25 || impulse > 5.0) return null
        val after = b.subList(peakIdx + 1, b.size)
        val lowIdxInAfter = after.indices.minByOrNull { lo(after[it]) } ?: return null
        val low = lo(after[lowIdxInAfter])
        val depth = 1.0 - low / peak
        if (depth < 0.15 || depth > 0.55) return null
        // the low must be at least 2 bars old and the bars since must hold above it (a higher low)
        if (lowIdxInAfter > after.size - 3) return null
        val since = after.subList(lowIdxInAfter + 1, after.size)
        if (since.any { lo(it) <= low }) return null
        val last = b.last(); val prev = b[b.size - 2]
        if (last.priceUsd <= hi(after[lowIdxInAfter]) || last.priceUsd <= prev.priceUsd) return null
        if (last.priceUsd > peak * 0.88) return null   // still under the high: never bought at the top
        return "impulse=${"%.0f".format((impulse - 1) * 100)}% pullback=${"%.0f".format(depth * 100)}% reclaim=${"%.0f".format((1 - last.priceUsd / peak) * 100)}%offPeak"
    }

    /** Pure: a tight base broken by 2 .. 12 % on the last bar; the why, or null. */
    fun baseBreakout8546(bars: List<Candle>): String? {
        val b = bars.filter { it.priceUsd > 0.0 }
        if (b.size < 9) return null
        val last = b.last()
        for (len in 20 downTo 8) {
            if (b.size < len + 1) continue
            val base = b.subList(b.size - 1 - len, b.size - 1)
            val top = base.maxOf { hi(it) }; val bottom = base.minOf { lo(it) }
            if (bottom <= 0.0 || top / bottom > 1.15) continue
            val brk = last.priceUsd / top
            if (brk < 1.02 || brk > 1.12) continue
            return "base=${len}bars range=${"%.0f".format((top / bottom - 1) * 100)}% break=+${"%.1f".format((brk - 1) * 100)}%"
        }
        return null
    }

    /** A migration starts a new pool. Only its own bars can establish and reclaim the retest low. */
    fun graduationRetest(bars: List<Candle>, graduatedAtMs: Long): String? {
        val post = bars.filter { it.ts >= graduatedAtMs && it.priceUsd.isFinite() && it.priceUsd > 0.0 }
        if (post.size < 4) return null
        val peakIdx = post.indices.maxByOrNull { hi(post[it]) } ?: return null
        if (peakIdx > post.size - 4) return null
        val peak = hi(post[peakIdx])
        val after = post.subList(peakIdx + 1, post.size)
        val lowIdx = after.indices.minByOrNull { lo(after[it]) } ?: return null
        val low = lo(after[lowIdx])
        if (lowIdx > after.size - 3 || low > peak * 0.90) return null
        if (after.subList(lowIdx + 1, after.size).any { lo(it) <= low }) return null
        val close = after.last().priceUsd
        if (close >= peak || close <= hi(after[lowIdx]) || close <= after[after.lastIndex - 1].priceUsd) return null
        return "postMigration peak=$peak retest=$low reclaim=$close"
    }

    /** Pure: established-coin range low on 15-minute [bars]; the why, or null. */
    fun rangeLow8546(bars: List<Candle>): String? {
        val b = bars.takeLast(48).filter { it.priceUsd > 0.0 }
        if (b.size < 16) return null
        val top = b.maxOf { hi(it) }; val bottom = b.minOf { lo(it) }
        val width = top / bottom - 1.0
        if (width < 0.15 || width > 0.60) return null
        val last = b.last().priceUsd
        val pos = (last - bottom) / (top - bottom)
        if (pos > 0.25) return null
        if (b.takeLast(3).any { lo(it) <= bottom }) return null
        return "range=${"%.0f".format(width * 100)}% pos=${"%.0f".format(pos * 100)}%"
    }

    /**
     * V5.0.8650: an executable young-curve setup from REAL, one-venue swaps. The tape's 15-second
     * event buckets are NOT presented as completed 1-minute candles, nor mixed into the older
     * families' proof. Requires an initial impulse, a real 10-45% retrace, a held higher low and
     * a fresh reclaim still below the high. At least ten executed, sized prints across >=45 seconds;
     * price-only snapshots cannot establish either shape or buying pressure for this family.
     */
    fun earlyFlowReclaim8650(prints: List<TradeTape8100.Print8128>, nowMs: Long): String? {
        val executed = prints.asSequence().filter {
            !it.priceOnly && it.sol.isFinite() && it.sol > 0.0 && it.priceSol.isFinite() && it.priceSol > 0.0 &&
                nowMs - it.atMs in 0L..180_000L
        }.sortedBy { it.atMs }.toList().takeLast(120)
        // 8848 had 450 early-print-ready reads but no family signal. This
        // path unnecessarily depended on FlowRead's general readiness, too.
        // Confirm directly from the actual
        // same-venue executed tape instead; no missing candles or buyer
        // identities are manufactured. This remains an evidence-graded PAPER
        // family until its executable forward cohort proves live edge.
        if (!independentEarlyFlow8849(executed, nowMs)) return null
        if (executed.size < 10 || nowMs - executed.last().atMs > 15_000L ||
            executed.last().atMs - executed.first().atMs < 45_000L) return null
        data class TickBar(val at: Long, val high: Double, val low: Double, val close: Double)
        val bars = executed.groupBy { it.atMs / 15_000L }.toSortedMap().map { (bucket, xs) ->
            TickBar(bucket * 15_000L, xs.maxOf { it.priceSol }, xs.minOf { it.priceSol }, xs.last().priceSol)
        }
        if (bars.size < 5 || bars.zipWithNext().any { (a, b) -> b.at - a.at > 45_000L }) return null
        val peakIdx = bars.indices.maxByOrNull { bars[it].high } ?: return null
        if (peakIdx < 1 || peakIdx > bars.size - 3) return null
        val base = bars.take(peakIdx).minOf { it.low }
        val peak = bars[peakIdx].high
        if (peak / base !in 1.20..6.0) return null
        val after = bars.drop(peakIdx + 1)
        val troughIdx = after.indices.minByOrNull { after[it].low } ?: return null
        val trough = after[troughIdx].low
        val depth = 1.0 - trough / peak
        if (depth !in 0.10..0.45 || troughIdx > after.size - 3) return null
        if (after.drop(troughIdx + 1).any { it.low <= trough }) return null
        val last = bars.last().close
        if (last <= after[troughIdx].high || last <= bars[bars.lastIndex - 1].close || last >= peak * 0.92) return null
        val recovery = executed.filter { it.atMs >= after[troughIdx].at + 15_000L }
        if (recovery.none { it.isBuy } ||
            recovery.filter { it.isBuy }.sumOf { it.sol } <= recovery.filterNot { it.isBuy }.sumOf { it.sol }) return null
        return "realSwaps=${executed.size} 15sBars=${bars.size} dip=${"%.0f".format(depth * 100)}% belowPeak=${"%.0f".format((1 - last / peak) * 100)}%"
    }

    /** Same-venue, actually executed 2-minute buy/SOL proof; NOT a provider's unknown 2/5-minute flow read. */
    internal fun independentEarlyFlow8849(prints: List<TradeTape8100.Print8128>, nowMs: Long): Boolean {
        val executed = prints.filter { !it.priceOnly && it.priceSol.isFinite() && it.priceSol > 0.0 &&
            it.sol.isFinite() && it.sol > 0.0 && nowMs - it.atMs in 0L..120_000L }
        val buyTx = executed.count { it.isBuy }
        val buySol = executed.filter { it.isBuy }.sumOf { it.sol }
        val sellSol = executed.filterNot { it.isBuy }.sumOf { it.sol }
        return buyTx >= 4 && buySol > sellSol && buySol / (buySol + sellSol) >= 0.58
    }

    /** Pure: the buyers are in control enough for [family]. */
    fun flowConfirms8546(family: Family8546, f: FlowRead8546.Flow8546): Boolean = when (family) {
        Family8546.PULLBACK_RECLAIM, Family8546.GRADUATION_RETEST ->
            f.known && f.netSol2m > 0.0 && (f.buyShareSol2m >= 0.55 || f.absorbing)
        Family8546.BASE_BREAKOUT_FLOW ->
            f.known && f.buys2m >= 6 && f.buyShareSol2m >= 0.60 && (!f.buySizeTrend.isFinite() || f.buySizeTrend >= 0.8)
        Family8546.WALLET_CLUSTER -> f.smartWallets5m >= 2 && (!f.known || f.buyShareSol2m >= 0.50)
        Family8546.RANGE_LOW -> f.known && f.netSol5m > 0.0
        Family8546.EARLY_FLOW_RECLAIM -> f.known && f.buys2m >= 4 && f.netSol2m > 0.0 && f.buyShareSol2m >= 0.58
        // V5.0.8692 — a flush is a sell-off by definition and the size buys are the flow: neither needs a buy-share read.
        // SIGNED_DEMAND_FORMING is independently confirmed by BuyerFlow's *60-second*
        // signed-swap observation. FlowRead's 2/5-minute fields must stay unknown.
        Family8546.DIP_BUY_VOLUME, Family8546.FOLLOW_SIZE, Family8546.SIGNED_DEMAND_FORMING_8845 -> true
    }

    /**
     * A pre-chart, signed-swap buyer formation hypothesis. These are *not*
     * candles, not a 5-minute flow read, and not proof of a profitable trade.
     * The forward-label cohort must independently demonstrate executable
     * after-cost edge before its signal can be used by a live strategy.
     */
    fun signedDemandForming8845(flow: BuyerFlow8666.View?, ageMin: Double?): String? {
        if (signedDemandGate8849(flow, ageMin) != "READY") return null
        flow ?: return null
        ageMin ?: return null
        return "signed60s buyers=${flow.distinctBuyers60s} new15s=${flow.newBuyers15s} " +
            "buyShare=${"%.0f".format(flow.buySharePct)}% accel=${"%.0f".format(flow.volumeAccelScore)} " +
            "age=${"%.1f".format(ageMin)}m"
    }

    /** Diagnose wallet-side failure independently of birth age: the 8848 birth hydrator resolved only 42/768. */
    internal fun signedDemandPulse8849(flow: BuyerFlow8666.View?): String = when {
        flow == null -> "NO_SIGNED_PRINTS"
        !flow.sustainedDemand -> "NO_SUSTAINED_WALLET_DEMAND"
        flow.distinctBuyers60s < 4 -> "TOO_FEW_DISTINCT_BUYERS"
        flow.newBuyers15s < 2 -> "TOO_FEW_NEW_BUYERS"
        !flow.buySharePct.isFinite() || flow.buySharePct < 60.0 -> "BUY_SHARE_WEAK_OR_UNKNOWN"
        flow.netSol60s <= 0.0 -> "NET_FLOW_NONPOSITIVE"
        flow.buyTxPrev15s < 2 -> "NO_SIGNED_PRIOR_BUYS"
        flow.buyTx15s <= flow.buyTxPrev15s -> "BUY_COUNT_NOT_ACCELERATING"
        !flow.volumeAccelScore.isFinite() || flow.volumeAccelScore <= 0.0 -> "VOLUME_NOT_ACCELERATING"
        else -> "READY"
    }

    /** The joint verdict is still age-bound; an unresolved birth is NEVER silently declared a young launch. */
    internal fun signedDemandGate8849(flow: BuyerFlow8666.View?, ageMin: Double?): String = when {
        flow == null -> "NO_SIGNED_PRINTS"
        ageMin == null || !ageMin.isFinite() -> "BIRTH_UNRESOLVED"
        ageMin !in 0.0..15.0 -> "AGE_OUTSIDE_LAUNCH"
        else -> signedDemandPulse8849(flow)
    }

    private val SIGNED_PULSE_REASONS_8849 = listOf("NO_SIGNED_PRINTS", "NO_SUSTAINED_WALLET_DEMAND",
        "TOO_FEW_DISTINCT_BUYERS", "TOO_FEW_NEW_BUYERS", "BUY_SHARE_WEAK_OR_UNKNOWN",
        "NET_FLOW_NONPOSITIVE", "NO_SIGNED_PRIOR_BUYS", "BUY_COUNT_NOT_ACCELERATING",
        "VOLUME_NOT_ACCELERATING", "READY")
    private val SIGNED_AGE_REASONS_8849 = listOf("NO_SIGNED_PRINTS", "BIRTH_UNRESOLVED", "AGE_OUTSIDE_LAUNCH")

    /** Pure (V5.0.8756): a follow-size signal stands only with at least one graded, proven wallet among the last minute's buyers. */
    fun followProven8756(why: String?, provenBuyers: Int): String? = if (why != null && provenBuyers >= 1) "$why provenWallets=$provenBuyers" else null

    /** Pure: the exit style (lane whose levers the paper position rides) for [family] on a coin of [mcapUsd]. */
    fun exitLane8546(family: Family8546, mcapUsd: Double): String = when (family) {
        Family8546.RANGE_LOW -> "QUALITY"
        else -> if (mcapUsd.isFinite() && mcapUsd in 1.0..1_000_000.0) "SHITCOIN" else "EXPRESS"
    }

    // ── live evaluation ──

    private val lastEvalAt = ConcurrentHashMap<String, Long>()
    private val lastSignal = ConcurrentHashMap<String, Map<Family8546, Long>>()
    private val fired = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    /** Bounded funnel counts: distinguish no chart setup, no executed buy/sell flow, and a genuine flow-confirmed entry. */
    private val probe8644 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun note8644(key: String) { probe8644.computeIfAbsent(key) { java.util.concurrent.atomic.AtomicLong(0) }.incrementAndGet() }
    private fun count8644(key: String) = probe8644[key]?.get() ?: 0L
    @Volatile private var cursor = 0

    /** Early paper observation only. The live route, economics and safety gates remain separate. */
    internal fun earlyTapeLiquidityEligible8663(mint: String, liquidityUsd: Double, routeStatus: String, executedPrints: Int): Boolean =
        liquidityUsd.isFinite() && liquidityUsd >= 500.0 && executedPrints >= 10 &&
            (routeStatus.uppercase() == "DEX_ROUTABLE" ||
                (routeStatus.uppercase() == "PUMPFUN_BONDING_CURVE_EXECUTABLE" &&
                    com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)))

    /** Every signal [ts] shows now (no side effects). */
    private fun signals8546(ts: TokenState, nowMs: Long): List<Signal8546> {
        val out = ArrayList<Signal8546>(2)
        val m1 = try { MultiTimeframeCharts8521.snapshot8521(ts, MultiTimeframeCharts8521.Frame8521.M1, nowMs) }
            catch (_: Throwable) { note8644("M1_ERROR"); emptyList() }
        val flow = FlowRead8546.read8546(ts.mint, nowMs)
        val signed60s8845 = BuyerFlow8666.read(ts.mint, nowMs)
        note8644(if (m1.size >= 9) "M1_READY" else if (m1.isEmpty()) "M1_EMPTY" else "M1_SHORT")
        note8644(if (flow.known) "FLOW_KNOWN" else "FLOW_UNKNOWN")
        note8644(if (signed60s8845 != null) "SIGNED_60S_FRESH_8845" else "SIGNED_60S_MISSING_8845")
        if (signed60s8845 == null) {
            // V5.0.9652 — distinguish missing provider coverage from stale prints (never treat missing flow as verified zero demand).
            val lastEv = try { TradeTape8100.latestValidEvent8386(ts.mint) } catch (_: Throwable) { 0L }
            note8644(when {
                lastEv <= 0L -> "SIGNED_60S_NO_TAPE_9652"
                nowMs - lastEv > 60_000L -> "SIGNED_60S_STALE_9652"
                else -> "SIGNED_60S_UNDECODED_OR_LAGGED_9652"
            })
        }
        val mcap = ts.lastMcap
        fun add(f: Family8546, why: String?, independentlyConfirmed8849: Boolean = false) {
            if (why == null) return
            note8644("RAW_${f.name}")
            if (flowConfirms8546(f, flow) || (f == Family8546.EARLY_FLOW_RECLAIM && independentlyConfirmed8849))
                out += Signal8546(f, exitLane8546(f, mcap), why)
            else note8644("FLOW_REFUSED_${f.name}")
        }
        add(Family8546.PULLBACK_RECLAIM, pullbackReclaim8546(m1))
        add(Family8546.BASE_BREAKOUT_FLOW, baseBreakout8546(m1))
        // The launch's first 45-180s cannot pass a 9-closed-minute strategy. Read only
        // actual executed prints from the canonical same-venue tape; never infer buy-side volume.
        val early = try { TradeTape8100.prints8128(ts.mint, nowMs, 180_000L) } catch (_: Throwable) { emptyList() }
        note8644(if (early.size >= 10) "EARLY_PRINTS_READY_8650" else "EARLY_PRINTS_SHORT_8650")
        val earlyConfirmed8849 = independentEarlyFlow8849(early, nowMs)
        note8644(if (earlyConfirmed8849) "EARLY_EXECUTED_FLOW_CONFIRMED_8849" else "EARLY_EXECUTED_FLOW_NOT_CONFIRMED_8849")
        add(Family8546.EARLY_FLOW_RECLAIM, earlyFlowReclaim8650(early, nowMs), earlyConfirmed8849)
        // V5.0.8692 — the expert playbook's dip buy (closed 1m bars with real volume) and follow-size (executed prints).
        add(Family8546.DIP_BUY_VOLUME, ExpertSetups8692.dipBuyVolume8692(m1))
        val ageMin8692 = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null }
        note8644("SIGNED_DEMAND_PULSE_8849_${signedDemandPulse8849(signed60s8845)}")
        note8644("SIGNED_DEMAND_GATE_8849_${signedDemandGate8849(signed60s8845, ageMin8692)}")
        add(Family8546.SIGNED_DEMAND_FORMING_8845, signedDemandForming8845(signed60s8845, ageMin8692))
        // V5.0.8756 — follow size only where a PROVEN wallet is among the buyers (SmartMoney8756): a large buy in the first
        // minutes is a sniper or a bundle by default (8755 paper: FAM_FOLLOW_SIZE stops -60.8 % after 1.9 min).
        val proven8756 = try { SmartMoney8756.provenBuyers8756(ts.mint, 60_000L, nowMs) } catch (_: Throwable) { 0 }
        if (ageMin8692 != null && ageMin8692 < 5.0)
            add(Family8546.FOLLOW_SIZE, followProven8756(ExpertSetups8692.followSize8692(
                try { TradeTape8100.prints8128(ts.mint, nowMs, 60_000L) } catch (_: Throwable) { emptyList() }, nowMs, ageMin8692), proven8756))
        val gradAt = try { com.lifecyclebot.network.PumpCurveKeys7269.graduatedAtMs8546(ts.mint) } catch (_: Throwable) { null }
        if (gradAt != null && nowMs - gradAt in 0L..3_600_000L)
            add(Family8546.GRADUATION_RETEST, graduationRetest(m1, gradAt)?.let { "graduated ${(nowMs - gradAt) / 60_000L}m ago $it" })
        if (flow.smartWallets5m >= 2) {
            val low15 = m1.takeLast(15).filter { it.priceUsd > 0.0 }.minOfOrNull { lo(it) }
            val px = ts.lastPrice
            if (low15 != null && px > 0.0 && px <= low15 * 1.30) add(Family8546.WALLET_CLUSTER, "wallets=${flow.smartWallets5m} over15mLow=${"%.0f".format((px / low15 - 1) * 100)}%")
        }
        val ageH = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null }?.div(60.0)
        if (ts.lastLiquidityUsd >= 100_000.0 && ageH != null && ageH >= 24.0) {
            val m15 = try { MultiTimeframeCharts8521.snapshot8521(ts, MultiTimeframeCharts8521.Frame8521.M15, nowMs) } catch (_: Throwable) { emptyList() }
            add(Family8546.RANGE_LOW, rangeLow8546(m15))
        }
        return out
    }

    /** BotService loop: scan a round-robin slice of [tokens]; every signal opens a paper position in the book. */
    fun tick8546(tokens: Map<String, TokenState>, nowMs: Long = System.currentTimeMillis()) {
        val all = tokens.values.toList()
        if (all.isEmpty()) return
        var done = 0
        fun evaluate(ts: TokenState, priority: Boolean): Boolean {
            if (nowMs - (lastEvalAt[ts.mint] ?: 0L) < EVAL_GAP_MS_8546) return false
            if (!eligible8546(ts, nowMs)) {
                lastSignal.remove(ts.mint)
                return false
            }
            note8644("EVALUATED")
            if (priority) note8644("TAPE_PRIORITY_EVALUATED_8663")
            lastEvalAt[ts.mint] = nowMs
            val sigs = try { signals8546(ts, nowMs) } catch (_: Throwable) { note8644("SIGNALS_ERROR"); emptyList() }
            if (sigs.isEmpty()) lastSignal.remove(ts.mint)
            else lastSignal[ts.mint] = sigs.associate { it.family to nowMs }
            for (s in sigs) {
                fired.computeIfAbsent(s.family.name) { java.util.concurrent.atomic.AtomicLong(0) }.incrementAndGet()
                // V5.0.8692 — every setup signal is graded on executable marks under its own cohort, independent of the
                // paper book's exits; that record alone can make it a LIVE edge ([measuredProven8692]).
                try { ForwardReturnLabeler7731.observe(ts, ExpertSetups8692.cohort8692(s.family.name), false, "SETUP_SIGNAL_8692", nowMs) } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("MEME_FAMILY_SIGNAL_8546_${s.family}") } catch (_: Throwable) {}
                try { MemePaperTrader8544.openFamily8546(ts, s, nowMs) } catch (_: Throwable) {}
            }
            return true
        }
        // The tape holds at most 400 mints. Only active *executed* swaps earn
        // priority; price-only polling cannot starve either these mints or the
        // rest of the round-robin. No second worker or additional execution gate.
        val tape = try { TradeTape8100.activeMints8293(nowMs, 120_000L) } catch (_: Throwable) { emptyList() }
        var tapeDone = 0
        for (mint in tape) {
            if (tapeDone >= PRIORITY_TAPE_PER_TICK_8663) break
            val ts = tokens[mint] ?: continue
            if (evaluate(ts, true)) { done++; tapeDone++ }
        }
        // V5.0.8845: the signed stream contains fresh wallet/side/size evidence
        // for many mints not yet present in the *price-bearing* TradeTape.
        // Reserve only part of the normal evaluation budget for them; the
        // existing tape and round-robin scanners keep their budgets intact.
        var signedDone8845 = 0
        for (mint in BuyerFlow8666.activeMints8845(nowMs, PRIORITY_TAPE_PER_TICK_8663)) {
            if (signedDone8845 >= PRIORITY_TAPE_PER_TICK_8663 || done >= PER_TICK_8546) break
            val ts = tokens[mint] ?: continue
            if (evaluate(ts, true)) { done++; signedDone8845++ }
        }
        var i = cursor % all.size
        var visited = 0
        while (done < PER_TICK_8546 && visited < all.size) {
            val ts = all[i]; i = (i + 1) % all.size; visited++
            if (evaluate(ts, false)) done++
        }
        cursor = i
        if (lastEvalAt.size > 6_000) lastEvalAt.entries.removeIf { nowMs - it.value > 600_000L }
        if (lastSignal.size > 3_000) lastSignal.entries.removeIf { it.value.values.none { at -> nowMs - at in 0L..SIGNAL_TTL_MS_8546 } }
    }

    private fun eligible8546(ts: TokenState, nowMs: Long): Boolean {
        if (ts.mint.isBlank() || !(ts.lastPrice > 0.0) || nowMs - ts.lastPriceUpdate > 60_000L) {
            note8644("SKIP_PRICE"); return false
        }
        if (ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) {
            note8644("SKIP_HARD_BLOCK"); return false
        }
        if (!(ts.lastLiquidityUsd >= 3_000.0)) {
            val executed = try { TradeTape8100.executedCount8287(ts.mint, nowMs, 180_000L) ?: 0 } catch (_: Throwable) { 0 }
            if (!earlyTapeLiquidityEligible8663(ts.mint, ts.lastLiquidityUsd, ts.tokenMap.routeStatus, executed)) {
                note8644("SKIP_LIQUIDITY"); return false
            }
            note8644("EARLY_EXECUTED_TAPE_PAPER_ELIGIBLE_8663")
        }
        val solana = try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) }
            catch (_: Throwable) { false }
        if (!solana) note8644("SKIP_NON_SOLANA")
        return solana
    }

    /** Pure: may a family's paper record carry LIVE money? */
    fun provenRecord8546(n: Int, meanPct: Double, sePct: Double, profitFactor: Double): Boolean =
        n >= PROVEN_MIN_N_8546 && meanPct.isFinite() && sePct.isFinite() && meanPct - sePct > 0.0 &&
            profitFactor >= PROVEN_MIN_PF_8546

    /**
     * V5.0.9825 §THE_FAMILIES_ARE_THE_COINS_SETUPS (R282) — owner, 29 Dec 02:23: "ensure the already built trading tools are
     * actually put to use". These nine detectors read the coin's own bars and executed prints and fired 119 times in the 00:41
     * report's two hours (PULLBACK_RECLAIM 16, BASE_BREAKOUT_FLOW 8, GRADUATION_RETEST 51, DIP_BUY_VOLUME 24,
     * SIGNED_DEMAND_FORMING 18, EARLY_FLOW_RECLAIM 2). Each fire opened a paper position; live used one only once its pooled
     * cohort was proven (paperProven{none yet}), and the admission's named-setup checks (NO_SETUP, DUMPING reversal, R229)
     * never saw them. The families that fired on [mint] in the last [SIGNAL_TTL_MS_8546] are its setups at admission, by name;
     * the chart and buyer reads (R276) still decide the buy.
     */
    fun firedNow9824(mint: String, nowMs: Long): Set<String> = firedWithin9824(lastSignal[mint], nowMs)

    /** Pure: the families in [recent] (family to last fire) that fired inside the signal's two minutes before [nowMs]. */
    internal fun firedWithin9824(recent: Map<Family8546, Long>?, nowMs: Long): Set<String> =
        recent?.entries?.filter { nowMs - it.value in 0L until SIGNAL_TTL_MS_8546 }?.mapTo(HashSet()) { it.key.name } ?: emptySet()

    /** The latest evaluation saw the pullback hold and reclaim on same-venue swaps or closed bars. */
    fun currentMarketReclaim(mint: String, nowMs: Long): Boolean {
        val signals = lastSignal[mint] ?: return false
        return listOf(Family8546.EARLY_FLOW_RECLAIM, Family8546.PULLBACK_RECLAIM).any { family ->
            signals[family]?.let { nowMs - it in 0L until EVAL_GAP_MS_8546 } == true
        }
    }

    /**
     * V5.0.8692 — LiveEdgeGate7877: the setup that signalled on [mint] in the last two minutes whose own forward-label cohort
     * (executable marks, net of cost) is proven positive, else null. Measured, not the paper book's P&L.
     */
    fun measuredProven8692(mint: String, nowMs: Long = System.currentTimeMillis()): String? {
        val recent = lastSignal[mint]?.entries?.filter { nowMs - it.value in 0L..SIGNAL_TTL_MS_8546 } ?: return null
        val proven = recent.sortedByDescending { it.value }.firstOrNull { (family, _) ->
            LiveEdgeGate7877.cohortProvenPositive7948(
                try { ForwardReturnLabeler7731.laneStatFor7737(ExpertSetups8692.cohort8692(family.name)) } catch (_: Throwable) { null })
        } ?: return null
        return "SETUP_MEASURED_8692:${proven.key.name}"
    }

    fun statusLine8546(): String =
        "memeFamilies8546[signals{" + Family8546.values().joinToString(",") { "${it.name}=${fired[it.name]?.get() ?: 0}" } +
            "} paperProven{" + Family8546.values().filter { MemePaperTrader8544.familyProven8546(it.name) }.joinToString(",").ifBlank { "none yet" } +
            "} funnel8644{evaluated=${count8644("EVALUATED")} tapePriority8663=${count8644("TAPE_PRIORITY_EVALUATED_8663")} earlyLowLiq8663=${count8644("EARLY_EXECUTED_TAPE_PAPER_ELIGIBLE_8663")} skipped=price:${count8644("SKIP_PRICE")}/safety:${count8644("SKIP_HARD_BLOCK")}/liq:${count8644("SKIP_LIQUIDITY")}/chain:${count8644("SKIP_NON_SOLANA")} " +
            "m1=empty:${count8644("M1_EMPTY")}/short:${count8644("M1_SHORT")}/ready:${count8644("M1_READY")}/error:${count8644("M1_ERROR")} " +
            "flow=known:${count8644("FLOW_KNOWN")}/unknown:${count8644("FLOW_UNKNOWN")} signed60s=fresh:${count8644("SIGNED_60S_FRESH_8845")}/missing:${count8644("SIGNED_60S_MISSING_8845")} early=ready:${count8644("EARLY_PRINTS_READY_8650")}/short:${count8644("EARLY_PRINTS_SHORT_8650")} " +
            "earlyExecuted8849=confirmed:${count8644("EARLY_EXECUTED_FLOW_CONFIRMED_8849")}/notConfirmed:${count8644("EARLY_EXECUTED_FLOW_NOT_CONFIRMED_8849")} " +
            "signedPulse8849{" + SIGNED_PULSE_REASONS_8849.filter { count8644("SIGNED_DEMAND_PULSE_8849_$it") > 0L }
                .joinToString(",") { "$it=${count8644("SIGNED_DEMAND_PULSE_8849_$it")}" } + "} " +
            "signedAge8849{" + SIGNED_AGE_REASONS_8849.filter { count8644("SIGNED_DEMAND_GATE_8849_$it") > 0L }
                .joinToString(",") { "$it=${count8644("SIGNED_DEMAND_GATE_8849_$it")}" } + "} raw{" +
            Family8546.values().joinToString(",") { "${it.name}=${count8644("RAW_${it.name}")}/${count8644("FLOW_REFUSED_${it.name}")}noFlow" } +
            "} errors=${count8644("SIGNALS_ERROR")}}] " +
            MemeRegime8546.statusLine8546()
}
