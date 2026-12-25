package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Candle
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8027 — never buy a dead chart.
 *
 * Owner, 5.0.8026 (screenshots, 03:31-03:34): "90% of these have been bought when the token is completely
 * flat." ƙөƙ ran to $0.000063 at 02:52 and was bought at 03:15 at $0.0000034 (-95% off its top); Put-in topped
 * near $0.0000425 at 21:45 and was bought at 02:57 flat at the floor; eCash spiked at 02:15 and was bought
 * flat at 02:56; MINEPAD printed three candles and went flatline before the buy. No setup pays on a chart
 * nobody is trading.
 *
 * Hard check at the executor (every live buy, every lane, every ticket), before any lease or quote:
 *  DEAD_RUNNER — the coin's own recorded top is [DEAD_RATIO]x or more above the price now (it already ran
 *                and is down 80%+ from it).
 *  FLATLINE    — the last [FLAT_WINDOW_MS] holds [FLAT_MIN_BARS]+ real candles and every print in it sits
 *                inside a [FLAT_RANGE_PCT]% band (nothing is trading the coin).
 * A brand-new coin with too few candles is not judged flat; a coin with no history is not judged at all.
 */
object FlatChart8027 {
    const val DEAD_RATIO = 5.0
    const val FLAT_RANGE_PCT = 2.0
    const val FLAT_MIN_BARS = 5
    const val FLAT_WINDOW_MS = 6L * 60_000L
    private val deadRefused = AtomicLong(0)
    private val flatRefused = AtomicLong(0)

    /** Pure: the coin already ran and is down to 1/[DEAD_RATIO] (or less) of its top. */
    fun deadRunner8027(peakPrice: Double, nowPrice: Double): Boolean =
        peakPrice.isFinite() && nowPrice.isFinite() && nowPrice > 0.0 && peakPrice / nowPrice >= DEAD_RATIO

    /** Pure: [prices] (the window's prints) are enough and all inside the flat band. */
    fun flatline8027(prices: List<Double>): Boolean {
        val p = prices.filter { it.isFinite() && it > 0.0 }
        if (p.size < FLAT_MIN_BARS) return false
        val lo = p.min()
        return (p.max() / lo - 1.0) * 100.0 < FLAT_RANGE_PCT
    }

    /** V5.0.9031 — dead by the coin's remembered top: its accepted price AND cap both [DEAD_RATIO]x or more under it. */
    private fun deadByMemory9031(ts: TokenState, count: Boolean = true): Boolean = try {
        com.lifecyclebot.engine.truth.TopMemory9031.dead9031(ts.mint, ts.lastPrice,
            try { com.lifecyclebot.engine.truth.TrustedMcap8019.mcap8019(ts) } catch (_: Throwable) { ts.lastMcap }, DEAD_RATIO, count)
    } catch (_: Throwable) { false }

    /** Count distinct candles, then test their full range and the executable current price. */
    fun flatCandles8076(bars: List<Candle>, nowPrice: Double, nowMs: Long): Boolean {
        if (!nowPrice.isFinite() || nowPrice <= 0.0) return false
        val recent = bars.filter { !it.synthetic && nowMs - it.ts in 0L..FLAT_WINDOW_MS &&
            it.priceUsd.isFinite() && it.priceUsd > 0.0 }
        if (recent.map { it.ts }.distinct().size < FLAT_MIN_BARS) return false
        val prices = recent.flatMap { listOf(it.priceUsd, it.highUsd, it.lowUsd, it.openUsd) } + nowPrice
        return flatline8027(prices)
    }

    /** Executor.liveBuy: the refusal label when [ts]'s chart is dead or flat, else null. */
    fun refusal8027(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        val now = ts.lastPrice
        if (!(now > 0.0)) return null
        val bars = try { synchronized(ts.history) { ts.history.filter { !it.synthetic }.toList() } } catch (_: Throwable) { return null }
        if (bars.isEmpty()) {   // V5.0.9031 — no candle held (a restart): the remembered top still answers
            if (!deadByMemory9031(ts)) return null
            deadRefused.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("LIVE_BUY_REFUSED_DEAD_RUNNER_8027"); PipelineHealthCollector.labelInc("DEAD_RUNNER_BY_MEMORY_9031")
                ForensicLogger.lifecycle("LIVE_BUY_REFUSED_DEAD_RUNNER_8027", "mint=${ts.mint.take(10)} sym=${ts.symbol} now=$now bars=0 by=TOP_MEMORY_9031")
            } catch (_: Throwable) {}
            return "DEAD_RUNNER_8027"
        }
        // The second-highest bar is the top: one rogue print cannot call a coin dead.
        val peak = bars.map { maxOf(it.highUsd, it.priceUsd) }.sortedDescending().let { if (it.size >= 2) it[1] else it[0] }
        val why = when {
            deadRunner8027(peak, now) -> { deadRefused.incrementAndGet(); "DEAD_RUNNER_8027" }
            // V5.0.9031 — the same verdict from the top the bot remembers across restarts (TopMemory9031): the candles above
            // forget a run from the morning (26 Nov: GFmaQA bought 46x under the top it had made 13 h earlier).
            deadByMemory9031(ts) -> { deadRefused.incrementAndGet(); "DEAD_RUNNER_8027" }
            flatCandles8076(bars, now, nowMs) && deadTape8476(ts.mint, nowMs) -> {
                flatRefused.incrementAndGet(); "FLATLINE_8027"
            }
            quietHour9730(ts, nowMs) -> { quietRefused.incrementAndGet(); QUIET_HOUR_9730 }
            // V5.0.8036 — USDP (CASHGEN, entry "$204M"): a market cap climbing $140M -> $250M in a straight line
            // with no pullback, on depth nowhere near that size, then rugged to -99.99%. Organic charts breathe.
            manufacturedClimb8036(bars.filter { nowMs - it.ts in 0L..CLIMB_WINDOW_MS_8036 }.sortedBy { it.ts }.map { it.priceUsd }) -> {
                climbRefused.incrementAndGet(); "MANUFACTURED_CLIMB_8036"
            }
            thinDepthForCap8036(try { com.lifecyclebot.engine.truth.TrustedMcap8019.mcap8019(ts) } catch (_: Throwable) { ts.lastMcap }, try { com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }) -> {
                thinRefused.incrementAndGet(); "THIN_DEPTH_FOR_CAP_8036"
            }
            else -> return null
        }
        try {
            PipelineHealthCollector.labelInc("LIVE_BUY_REFUSED_$why")
            ForensicLogger.lifecycle("LIVE_BUY_REFUSED_$why", "mint=${ts.mint.take(10)} sym=${ts.symbol} now=$now peak=$peak ratio=${"%.1f".format(peak / now)} bars=${bars.size}")
        } catch (_: Throwable) {}
        return why
    }

    /**
     * V5.0.8304 — the same DEAD_RUNNER / FLATLINE verdict as [refusal8027], pure (no counters, no log), so TradeAuthorizer
     * can refuse a dead or flat chart before it seals a ticket the executor would refuse a moment later.
     */
    fun preSealRefusal8304(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        val now = ts.lastPrice
        if (!(now > 0.0)) return null
        val bars = try { synchronized(ts.history) { ts.history.filter { !it.synthetic }.toList() } } catch (_: Throwable) { return null }
        if (bars.isEmpty()) return if (deadByMemory9031(ts, count = false)) "DEAD_RUNNER_8027" else null   // V5.0.9031
        val peak = bars.map { maxOf(it.highUsd, it.priceUsd) }.sortedDescending().let { if (it.size >= 2) it[1] else it[0] }
        return when {
            deadRunner8027(peak, now) -> "DEAD_RUNNER_8027"
            deadByMemory9031(ts, count = false) -> "DEAD_RUNNER_8027"   // V5.0.9031 — the remembered top (the executor's check counts it)
            flatCandles8076(bars, now, nowMs) && deadTape8476(ts.mint, nowMs) -> "FLATLINE_8027"
            quietHour9730(ts, nowMs) -> QUIET_HOUR_9730
            else -> null
        }
    }

    /**
     * V5.0.8476 — a flat chart is DEAD only when nothing trades on it: a coin with executed prints flowing inside a 2 % range
     * is a base (the scalp and accumulation desks' own setup), not a flatline. 8471: CASHGEN's 14 sealed tickets all died
     * AUTH_PRESEAL_FLATLINE_8027_8304 — every one a range the desk exists to trade. Pure on the tape's executed prints.
     */
    const val DEAD_TAPE_MAX_PRINTS_8476 = 3
    // A live tape trades across the window, not in one burst: 8483 bought COLORS / ANON, flat for hours, on the one candle
    // whose few prints cleared the 3-print bar. The prints must fall in at least [DEAD_TAPE_MAX_PRINTS_8476] distinct minutes.
    fun deadTapePrints8476(executedPrints: Int, distinctMinutes: Int = DEAD_TAPE_MAX_PRINTS_8476): Boolean =
        executedPrints < DEAD_TAPE_MAX_PRINTS_8476 || distinctMinutes < DEAD_TAPE_MAX_PRINTS_8476
    internal fun deadTape8476(mint: String, nowMs: Long): Boolean = try {
        tapeBlindVerdict8539(mint, nowMs) ?: deadTapeOnPrints8476(mint, nowMs)
    } catch (_: Throwable) { false }  // V5.0.8539 — a read that failed proves nothing: unknown is not dead

    /**
     * V5.0.8539 — the tape is BLIND for a mint it has no executed print of in the last hour (the PumpPortal per-coin stream is
     * denied, a pool no tape covers): "no prints" there means "not watching", not "nobody trades". 8538 run: 27 sealed
     * tickets (SHITCOIN 9, EXPRESS 15, CORE 3) died AUTH_PRESEAL_FLATLINE_8027_8304 and the stage router named no BASE.
     * Then the venue's own hour of trades decides ([DEAD_TX_H1_8539]+ buys and sells = alive). Null when the tape can see.
     */
    const val DEAD_TX_H1_8539 = 12
    internal fun tapeBlindVerdict8539(mint: String, nowMs: Long): Boolean? {
        val seen = com.lifecyclebot.engine.truth.TradeTape8100.executedCount8287(mint, nowMs, 60L * 60_000L)
        if (seen != null && seen > 0) return null
        val h = try { HandoffRoute8180.tokenFor8180(mint)?.let { t -> hourRow9730(t, nowMs) } } catch (_: Throwable) { null }
        val dead = venueTradesDead8539(h?.buysH1, h?.sellsH1, h?.volumeH1)
        try { PipelineHealthCollector.labelInc(if (dead) "FLATLINE_TAPE_BLIND_VENUE_QUIET_8539" else "FLATLINE_WAIVED_VENUE_TRADES_8539") } catch (_: Throwable) {}
        return dead
    }

    /**
     * Pure (V5.0.8539): the venue's hour of trades is dead. Unread is not dead: a Candle defaults its counts to 0 when the
     * source did not fill them (8539 run: TAPE_BLIND_VENUE_QUIET_8539 x18,870 on unfilled 0 / 0 rows), so 0 / 0 is a
     * reading only beside the hour's volume; 0 / 0 with volume traded is alive, 0 / 0 without volume is unread.
     */
    fun venueTradesDead8539(buysH1: Int?, sellsH1: Int?, volumeH1: Double? = null): Boolean {
        if (buysH1 == null && sellsH1 == null) return false
        val tx = (buysH1 ?: 0) + (sellsH1 ?: 0)
        if (tx == 0) return false
        return tx < DEAD_TX_H1_8539 && !(volumeH1 != null && volumeH1.isFinite() && volumeH1 >= DEAD_VOLUME_H1_USD_8539)
    }
    /** An hour with this much USD volume traded is alive whatever its counted trades. */
    const val DEAD_VOLUME_H1_USD_8539 = 2_000.0

    // ── V5.0.9730 — a coin nobody is trading, read by the dollars its own hour traded ──
    // FLATLINE needs a price inside 2 % as well, so one stray trade on an empty market passed it. The owner's 110 live buys of
    // 15-24 December with candles, read one coin at a time, the hour's dollars summed over up to six of each coin's pools: 33
    // were an hour old or more and had traded under $5,000 in the hour before the buy. 28 of the 33 lost; the five that won
    // made +6.3, +4.1, +1.8, +1.2 and +0.3 %; none of the eight that doubled was among them. 15-18 December: 20 refused, 17
    // lost; 23-24 December: 13 refused, 11 lost. An hour that was not read is unread, never quiet; a coin that wakes passes.
    const val QUIET_HOUR_9730 = "QUIET_HOUR_9730"
    const val QUIET_HOUR_USD_9730 = 5_000.0
    private const val HOUR_MS_9730 = 60L * 60_000L
    private const val HOUR_ROW_MAX_AGE_MS_9730 = 15L * 60_000L
    private val quietRefused = AtomicLong(0)

    /**
     * Pure: [c] is a market's rolling reading, at most 15 minutes old. The same field holds one bar's volume in the bars built
     * from the coin's own trades; only a rolling reading also carries the day's trade counts.
     */
    internal fun isHourRow9730(c: Candle, nowMs: Long): Boolean =
        !c.synthetic && c.buys24h + c.sells24h > 0 && nowMs - c.ts in 0L..HOUR_ROW_MAX_AGE_MS_9730

    private fun hourRow9730(ts: TokenState, nowMs: Long): Candle? =
        synchronized(ts.history) { ts.history.lastOrNull { isHourRow9730(it, nowMs) } }

    /** Pure: the dollars the hour of [row] traded; null when the row counts trades but carries no volume (unread). */
    internal fun hourUsd9730(row: Candle?): Double? = when {
        row == null || !row.volumeH1.isFinite() || row.volumeH1 < 0.0 -> null
        row.volumeH1 == 0.0 && row.buysH1 + row.sellsH1 > 0 -> null
        else -> row.volumeH1
    }

    /**
     * Pure: [row] shows trades from before its own last hour (so the coin is over an hour old, whatever its birth record says),
     * and both the market's hour and the coin's own tape ([ownSol] at [solUsd]) are under the bar. Trades on the tape with no
     * SOL price to value them are unread, so they never call a coin quiet.
     */
    internal fun quietHourOf9730(row: Candle?, ownSol: Double, solUsd: Double): Boolean {
        val usd = hourUsd9730(row) ?: return false
        if (row == null || row.buys24h + row.sells24h <= row.buysH1 + row.sellsH1 || usd >= QUIET_HOUR_USD_9730) return false
        if (ownSol == 0.0) return true
        return ownSol > 0.0 && solUsd > 0.0 && ownSol * solUsd < QUIET_HOUR_USD_9730
    }

    private fun quietHour9730(ts: TokenState, nowMs: Long): Boolean = try {
        quietHourOf9730(hourRow9730(ts, nowMs),
            com.lifecyclebot.engine.truth.TradeTape8100.executedSol9352(ts.mint, nowMs, HOUR_MS_9730), WalletManager.lastKnownSolPrice)
    } catch (_: Throwable) { false }

    private fun deadTapeOnPrints8476(mint: String, nowMs: Long): Boolean = try {
        // V5.0.9727 — trades in enough different minutes prove the tape alive without copying it (that many minutes hold at
        // least that many prints, so both of [deadTapePrints8476]'s bars are met); only a quiet tape is read print by print.
        val alive9727 = com.lifecyclebot.engine.truth.TradeTape8100.tradesAcrossMinutes9727(mint, nowMs, FLAT_WINDOW_MS, DEAD_TAPE_MAX_PRINTS_8476)
        if (alive9727) try { PipelineHealthCollector.labelInc("FLATLINE_WAIVED_TRADES_FLOWING_8476") } catch (_: Throwable) {}
        if (alive9727) false else deadOnFullRead9727(mint, nowMs)
    } catch (_: Throwable) { true }

    private fun deadOnFullRead9727(mint: String, nowMs: Long): Boolean = try {
        val exec = com.lifecyclebot.engine.truth.TradeTape8100.prints8128(mint, nowMs, FLAT_WINDOW_MS).filter { !it.priceOnly }
        val dead = deadTapePrints8476(exec.size, exec.map { it.atMs / 60_000L }.distinct().size)
        if (!dead) try { PipelineHealthCollector.labelInc("FLATLINE_WAIVED_TRADES_FLOWING_8476") } catch (_: Throwable) {}
        dead
    } catch (_: Throwable) { true }

    // ── V5.0.8036 — fake charts ──
    private const val CLIMB_WINDOW_MS_8036 = 60L * 60_000L
    const val CLIMB_MIN_BARS_8036 = 20
    const val CLIMB_MIN_RISE_PCT_8036 = 30.0
    const val CLIMB_MAX_DOWN_SHARE_8036 = 0.10
    const val MAX_CAP_TO_DEPTH_8036 = 200.0
    private val climbRefused = AtomicLong(0)
    private val thinRefused = AtomicLong(0)

    /** Pure: [closes] (oldest first, the last hour) rise 30%+ with almost no down bars — a laddered, wash-built climb. */
    fun manufacturedClimb8036(closes: List<Double>): Boolean {
        val c = closes.filter { it.isFinite() && it > 0.0 }
        if (c.size < CLIMB_MIN_BARS_8036) return false
        val rise = (c.last() / c.first() - 1.0) * 100.0
        if (rise < CLIMB_MIN_RISE_PCT_8036) return false
        val downs = c.zipWithNext().count { (a, b) -> b < a * 0.995 }
        return downs.toDouble() / (c.size - 1) <= CLIMB_MAX_DOWN_SHARE_8036
    }

    /** Pure: a market cap 200x+ its pool depth is a number nobody can sell into. Unknown depth (0) is not judged. */
    fun thinDepthForCap8036(capUsd: Double, liqUsd: Double): Boolean =
        capUsd.isFinite() && liqUsd.isFinite() && capUsd > 0.0 && liqUsd > 0.0 && capUsd / liqUsd > MAX_CAP_TO_DEPTH_8036

    fun statusLine(): String = "deadRunnerRefused=${deadRefused.get()} flatlineRefused=${flatRefused.get()} quietHourRefused9730=${quietRefused.get()} manufacturedClimb=${climbRefused.get()} thinDepth=${thinRefused.get()} bar=top>=${DEAD_RATIO.toInt()}x now | ${FLAT_MIN_BARS}+ bars in ${FLAT_WINDOW_MS / 60_000}m inside ${FLAT_RANGE_PCT}%"
}
