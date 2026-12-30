package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 🧠 TREASURY BRAIN — V5.0.4599
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * Purpose-built scoring layer for Treasury/CashGen 3-5% scalp setups.
 * Operator directive: Treasury needs its own brain — not a repurposed
 * meme trader.
 *
 * SCALP SETUP CRITERIA:
 *   • 5m momentum ≥ 1.5% (rising, not stalling)
 *   • 15m momentum ≥ 3% (confirmed trend, not one-tick spike)
 *   • Buy pressure ≥ 55% (accumulation, not distribution)
 *   • Tight spread (via liquidity floor from TreasuryScannerFeed)
 *   • No recent -X% wick chop (whipsaw kills scalps)
 *
 * SCORE OUTPUT (0-100):
 *   • 80-100: PREMIUM_SCALP — full size press
 *   • 65-79:  STANDARD_SCALP — normal size
 *   • 50-64:  PROBE_SCALP — half size probe
 *   • <50:    SKIP — setup not clean
 *
 * Doctrine: FLUID. Score feeds CashGenerationAI's size calculation, not
 * a hard veto. Sub-50 tokens still get a tiny learning probe if CashGen
 * daily loss cap hasn't been touched.
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object TreasuryBrain {

    const val VERSION = "V5.0.9894_TREASURY_BRAIN"

    data class ScalpVerdict(
        val score: Double,
        val category: String,
        val sizeMultiplier: Double,
        val reasons: List<String>,
    )

    /**
     * V5.0.9894 §TREASURY_READS_THE_COIN_NOT_A_DEFAULT (R903). Before: the score and the setup proof read ts.meta (momScore,
     * pressScore, velocityScore, emafanAlignment), a composite only the main strategy loop writes; on a coin the specialist
     * bridge reads first it holds the StrategyMeta defaults 50 / 50 / 0 / FLAT, so continuation never confirmed and every
     * coin was SKIP (29 Dec 04:46 report: Hn459m, $59.8M, $506k pool, TREASURY:N:66 neutral_momentum,balanced_book, SKIP).
     * Now every read is the coin's own dated observation: the 5 m change and the executed buy share (5 min freshness,
     * LaneInputTruth8236), the cycle's signed momentum, the move across the bot's own recent price history (the 15 m
     * confirmation the doctrine names), and the liquidity the native read measured. A missing read waits (DEFER); an observed
     * failure refuses. ts.meta is read only for the two flags it raises (exhaustion, spike), never for a number.
     */
    data class Observed9894(
        val change5mPct: Double?,
        val buyPressurePct: Double?,
        val momentumPct: Double?,
        val historyPct: Double?,
        val liquidityUsd: Double,
        val exhaustion: Boolean = false,
        val spike: Boolean = false,
    )

    const val HISTORY_DEFER_9894 = "TREASURY_HISTORY_UNOBSERVED_DEFER_9894"
    private const val BUY_PRESSURE_DEFER_9894 = "NATIVE_BUY_PRESSURE_UNOBSERVED_DEFER_8236"

    /** The specialist cycle's reads for [ts] (the bridge passes the very reads its other lanes used). */
    fun observed9894(ts: TokenState, change5mPct: Double?, buyPressurePct: Double?, momentumPct: Double?,
                     recentPrices: List<Double>, liquidityUsd: Double): Observed9894 =
        Observed9894(change5mPct, buyPressurePct, momentumPct,
            SpecialistMarketInputs8522.historyMomentum8522(recentPrices), liquidityUsd,
            ts.meta.exhaustion, ts.meta.spikeDetected)

    /** Sizing and the Cortex voter outside the specialist cycle: the same dated reads, taken now. */
    fun evaluate(ts: TokenState): ScalpVerdict {
        val now = System.currentTimeMillis()
        val history = try { NativeHistory8521.read8521(ts, now).recentPrices } catch (_: Throwable) { emptyList() }
        val change = LaneInputTruth8236.change5m8491(ts, now)
        return evaluate9894(observed9894(ts, change, LaneInputTruth8236.buyPressure8491(ts, now), change, history, ts.lastLiquidityUsd))
    }

    /** Pure: the scalp verdict on observed reads only. */
    fun evaluate9894(o: Observed9894): ScalpVerdict {
        val reasons = mutableListOf<String>()
        var score = 50.0  // neutral start
        val change = o.change5mPct?.takeIf { it.isFinite() }
        val move = change ?: o.momentumPct?.takeIf { it.isFinite() }
        val pressure = o.buyPressurePct?.takeIf { it in 0.0..100.0 }
        val history = o.historyPct?.takeIf { it.isFinite() }
        val liquidity = o.liquidityUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        when {
            move == null -> reasons += "momentum_unread"
            move >= 3.0 -> { score += 18; reasons += "strong_momentum_${"%.1f".format(move)}pct" }
            move >= 1.5 -> { score += 10; reasons += "positive_momentum_${"%.1f".format(move)}pct" }
            move <= -1.5 -> { score -= 15; reasons += "weak_momentum_${"%.1f".format(move)}pct" }
            else -> reasons += "neutral_momentum_${"%.1f".format(move)}pct"
        }
        when {
            pressure == null -> reasons += "buy_pressure_unread"
            pressure >= 70.0 -> { score += 12; reasons += "strong_buy_pressure_${pressure.toInt()}" }
            pressure >= 55.0 -> { score += 6; reasons += "positive_pressure_${pressure.toInt()}" }
            pressure <= 40.0 -> { score -= 12; reasons += "sell_pressure_${pressure.toInt()}" }
            else -> reasons += "balanced_book_${pressure.toInt()}"
        }
        when {
            history == null -> reasons += "history_unread"
            history > 0.0 -> { score += 8; reasons += "history_rising_${"%.1f".format(history)}pct" }
            history < 0.0 -> { score -= 10; reasons += "history_falling_${"%.1f".format(history)}pct" }
            else -> reasons += "history_flat"
        }
        if (liquidity >= 250_000.0) { score += 8; reasons += "premium_liquidity_${(liquidity / 1000).toInt()}k" }
        else if (liquidity >= 100_000.0) { score += 3; reasons += "good_liquidity" }
        if (o.exhaustion || o.spike) { score -= 15; reasons += "exhaustion_or_spike_top" }
        // V5.0.8535 §P1-05 — a saturated one-sided book is not a scalable scalp (the momentum composite is no longer read).
        val overheat8535 = com.lifecyclebot.v3.scoring.SaturationPenalty8535.treasury8535(pressure ?: 0.0, 0.0)
        if (overheat8535 > 0) { score -= overheat8535; reasons += "overheat8535_$overheat8535" }
        score = score.coerceIn(0.0, 100.0)

        // V5.0.7547 — the lane proves its own scalp setup before it can own a token: rising 5 m move, buyers in charge,
        // the bot's own recent history rising, a real pool, no exhaustion. V5.0.9894: each from its own observation.
        val momentumOk = move != null && move >= 1.5
        val pressureOk = pressure != null && pressure >= 55.0
        val historyOk = history != null && history > 0.0
        val liquidityOk = liquidity >= 10_000.0
        val clean = !o.exhaustion && !o.spike
        val setupConfirmed = momentumOk && pressureOk && historyOk && liquidityOk && clean

        val (category, sizeMult) = if (!setupConfirmed) {
            // A missing read waits only when nothing observed has already failed.
            val failed = (move != null && !momentumOk) || (pressure != null && !pressureOk) ||
                (history != null && !historyOk) || !liquidityOk || !clean
            if (!failed) {
                if (move == null) reasons += LaneInputTruth8236.MOMENTUM_DEFER
                if (pressure == null) reasons += BUY_PRESSURE_DEFER_9894
                if (history == null) reasons += HISTORY_DEFER_9894
            }
            reasons += "NO_CONFIRMED_SCALP_SETUP_7547"
            "SKIP" to 0.15
        } else when {
            score >= 80.0 -> "PREMIUM_SCALP" to 1.35
            score >= 65.0 -> "STANDARD_SCALP" to 1.00
            score >= 50.0 -> "PROBE_SCALP" to 0.55
            else          -> "SKIP" to 0.15
        }
        return ScalpVerdict(score, category, sizeMult, reasons.toList())
    }

    fun statusLine(): String = "$VERSION — scalp-setup brain on dated reads: 5 m move × executed buy share × own price history × measured liquidity × anti-exhaustion"
}
