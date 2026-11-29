package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * BondingCurveTracker v2
 *
 * Pump.fun graduation threshold is 85 SOL raised on the bonding curve —
 * fixed in SOL, NOT in USD. The USD equivalent shifts daily with SOL price.
 *
 * Examples:
 *   SOL @ $100  →  graduation at ~$8,500 USD mcap
 *   SOL @ $126  →  graduation at ~$10,710 USD mcap
 *   SOL @ $150  →  graduation at ~$12,750 USD mcap
 *   SOL @ $200  →  graduation at ~$17,000 USD mcap
 *
 * The old $69K hardcoded figure was from when SOL was ~$812 — completely wrong.
 *
 * How we track this:
 *   1. BotService feeds current SOL/USD price from CurrencyManager
 *   2. Graduation threshold = GRADUATION_SOL_RAISED * solUsdPrice
 *   3. We detect graduation by watching the token's bonding curve SOL balance
 *      via Dexscreener liquidity field (not mcap — mcap is misleading)
 *
 * Bonding curve stages (in SOL raised):
 *   0-30  SOL:  Early stage
 *   30-65 SOL:  Mid stage — momentum building
 *   65-80 SOL:  Pre-graduation zone — acceleration, FOMO buying incoming
 *   80-85 SOL:  Graduating imminently — spike incoming, tighten exit
 *   85+   SOL:  Graduated to Raydium — different dynamics
 *
 * If SOL raised data isn't available (Dexscreener doesn't always expose it),
 * we fall back to % of estimated mcap range using live SOL price.
 */
object BondingCurveTracker {

    // Fixed constants in SOL — these never change regardless of SOL price
    const val GRADUATION_SOL_RAISED = 85.0    // SOL raised to graduate
    const val PRE_GRAD_SOL          = 65.0    // SOL raised — pre-grad warning zone
    const val GRADUATING_SOL        = 80.0    // SOL raised — imminent graduation

    // Fallback: if we only have USD mcap, estimate SOL raised
    // Pump.fun bonding curve starts at ~$4K USD mcap at launch
    // Graduation mcap = GRADUATION_SOL_RAISED * solUsdPrice
    // We need solUsdPrice to compute this — passed in from CurrencyManager

    // Current SOL price — updated from BotService every poll
    @Volatile var currentSolUsd: Double = 130.0   // reasonable default

    // V5.0.9108 — a SOL curve's market cap at a given real SOL raised, by its own invariant (vSol x vTok = 30 x 1.073e9,
    // supply 1e9): cap = (30 + raised)^2 / 32.19 SOL. The old properties read 85 SOL raised as an 85 SOL market cap (~$11k),
    // which the curve passes a fifth of the way up; it completes near a 411 SOL cap.
    private const val K_OVER_SUPPLY_9108 = 32.19
    private fun capSolAtRaised9108(raisedSol: Double): Double = (30.0 + raisedSol) * (30.0 + raisedSol) / K_OVER_SUPPLY_9108

    val graduationMcapUsd: Double
        get() = capSolAtRaised9108(GRADUATION_SOL_RAISED) * currentSolUsd

    val preGradMcapUsd: Double
        get() = capSolAtRaised9108(PRE_GRAD_SOL) * currentSolUsd

    val graduatingMcapUsd: Double
        get() = capSolAtRaised9108(GRADUATING_SOL) * currentSolUsd

    data class CurveState(
        val currentMcap: Double,
        val solRaised: Double,             // SOL raised on bonding curve (-1 if unknown)
        val progressPct: Double,           // 0-100%
        val stage: CurveStage,
        val isGraduated: Boolean,
        val solToGraduation: Double,       // SOL remaining to graduation
        val estimatedMinsToGrad: Double,   // -1 if unknown
        val holdModifier: Double,
        val exitUrgencyBonus: Double,
        val stageLabel: String,
        val graduationMcapUsd: Double,     // what USD mcap graduation is right now
    )

    enum class CurveStage {
        EARLY, MID, PRE_GRAD, GRADUATING, GRADUATED, UNKNOWN
    }

    fun evaluate(ts: TokenState): CurveState {
        val mcap = ts.lastMcap.takeIf { it > 0 } ?: 0.0

        // These thresholds and SOL-raised estimates are pump.fun protocol metrics, not generic launchpad stages.
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint))
            return CurveState(mcap, -1.0, 0.0, CurveStage.UNKNOWN, false,
                0.0, -1.0, 1.0, 0.0, "Not a pump.fun curve", 0.0)

        // V5.0.7402 — CURVE STATE MUST COME FROM THE CURVE.
        // The old code called mcap/SOLUSD "SOL raised". A price pump therefore
        // manufactured PRE_GRAD/GRADUATING state after the move — exactly the
        // backwards timing the launch audit is removing. TokenMap already carries
        // the pump.fun real SOL reserve when route/curve hydration has it.
        val realReserve7402 = ts.tokenMap.realSolReserves
            ?.takeIf { it.isFinite() && it > 0.0 }
        val liquidityReserve7402 = ts.tokenMap.liquiditySol
            ?.takeIf { it.isFinite() && it > 0.0 }
        val estimatedSolRaised = when {
            realReserve7402 != null -> realReserve7402
            // liquiditySol is a weaker route observation, but still closer to
            // actual curve depth than price-derived market cap.
            liquidityReserve7402 != null && ts.tokenMap.pumpFunExecutable -> liquidityReserve7402
            mcap > 0 && currentSolUsd > 0 -> {
                try { PipelineHealthCollector.labelInc("BONDING_CURVE_MCAP_FALLBACK_7402") } catch (_: Throwable) {}
                // V5.0.9108 — SOL raised by the curve's own invariant on the cap (was the cap in SOL, called "SOL raised")
                com.lifecyclebot.engine.market.MemeMeta7973.curveProgress7973(mcap, currentSolUsd)
                    .takeIf { it.isFinite() }?.let { it * GRADUATION_SOL_RAISED } ?: -1.0
            }
            else -> -1.0
        }

        // V5.0.9108 — the stage is the curve's, measured on its token side where a reading is held (the same on every quote
        // asset: 1 - real tokens / 793.1M), else the SOL raised over 85 on a SOL curve. Graduation is the chain's (curve
        // account complete, the migration's pool, a proven PumpSwap pool), never a market-cap level: the old
        // `mcap >= 85 SOL in USD` called every coin past ~$11k graduated and gave its open position the post-graduation
        // exit (+28 urgency, +20 exit score).
        val nowMs9108 = System.currentTimeMillis()
        val paired9108 = try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(ts.mint) } catch (_: Throwable) { false }
        val reading9108 = try { com.lifecyclebot.engine.truth.CurveProgress9108.reading9108(ts.mint, nowMs9108) } catch (_: Throwable) { null }
        val tokenFraction9108 = reading9108?.let { com.lifecyclebot.engine.truth.CurveProgress9108.fraction9108(it.realTokens) } ?: Double.NaN
        val fraction9108 = when {
            tokenFraction9108.isFinite() -> tokenFraction9108
            paired9108 -> Double.NaN                                      // a paired curve's reserves are not SOL raised
            estimatedSolRaised >= 0.0 -> (estimatedSolRaised / GRADUATION_SOL_RAISED).coerceIn(0.0, 1.0)
            else -> Double.NaN
        }
        val graduated = ts.tokenMap.migratedOrGraduated ||
            (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint) || com.lifecyclebot.network.PumpSwapTape8307.hasProvenPool8801(ts.mint) } catch (_: Throwable) { false }) ||
            (fraction9108.isFinite() && fraction9108 >= 1.0)
        val progress = when { graduated -> 100.0; fraction9108.isFinite() -> fraction9108 * 100.0; else -> 0.0 }
        // the cap at completion: the price multiplies by (vTok / (vTok - realTok))^2 on any curve; a SOL curve's is also its invariant's
        val multiple9108 = reading9108?.let { com.lifecyclebot.engine.truth.CurveProgress9108.multipleToComplete9108(it.virtualTokens, it.realTokens) } ?: Double.NaN
        val gradMcap = when {
            multiple9108.isFinite() && mcap > 0.0 -> mcap * multiple9108
            !paired9108 -> graduationMcapUsd
            else -> 0.0
        }
        val solRaised  = if (paired9108) -1.0 else if (tokenFraction9108.isFinite()) tokenFraction9108 * GRADUATION_SOL_RAISED else estimatedSolRaised
        val solToGrad  = if (solRaised < 0.0) -1.0 else (GRADUATION_SOL_RAISED - solRaised).coerceAtLeast(0.0)
        val f = fraction9108

        val stage = when {
            graduated                                                   -> CurveStage.GRADUATED
            !f.isFinite()                                               -> CurveStage.UNKNOWN
            f >= GRADUATING_SOL / GRADUATION_SOL_RAISED                 -> CurveStage.GRADUATING
            f >= PRE_GRAD_SOL / GRADUATION_SOL_RAISED                   -> CurveStage.PRE_GRAD
            f >= 30.0 / GRADUATION_SOL_RAISED                           -> CurveStage.MID
            f > 0.0                                                     -> CurveStage.EARLY
            else                                                        -> CurveStage.UNKNOWN
        }

        val minsToGrad = estimateMinsToGrad(ts, mcap, gradMcap)

        val holdMod = when (stage) {
            CurveStage.PRE_GRAD   -> 2.2   // strong extension — spike incoming
            CurveStage.GRADUATING -> 1.8   // still riding but tighten soon
            CurveStage.MID        -> 1.3   // moderate extension
            CurveStage.GRADUATED  -> 0.7   // post-grad — be cautious
            else                  -> 1.0
        }

        val exitBonus = when (stage) {
            CurveStage.GRADUATING -> 18.0  // about to spike — prepare exit
            CurveStage.GRADUATED  -> 28.0  // post-grad dump risk is real
            else                  -> 0.0
        }

        val timeStr = if (minsToGrad > 0 && minsToGrad < 999)
            " ~${minsToGrad.toInt()}min" else ""

        val label = when (stage) {
            CurveStage.EARLY      -> "Early ${progress.toInt()}%"
            CurveStage.MID        -> "Mid ${progress.toInt()}%"
            CurveStage.PRE_GRAD   -> "⚡ Pre-grad ${progress.toInt()}%$timeStr"
            CurveStage.GRADUATING -> "🚀 Graduating!$timeStr"
            CurveStage.GRADUATED  -> "✅ Graduated"
            CurveStage.UNKNOWN    -> "—"
        }

        return CurveState(
            currentMcap         = mcap,
            solRaised           = solRaised,
            progressPct         = progress,
            stage               = stage,
            isGraduated         = graduated,
            solToGraduation     = solToGrad,
            estimatedMinsToGrad = minsToGrad,
            holdModifier        = holdMod,
            exitUrgencyBonus    = exitBonus,
            stageLabel          = label,
            graduationMcapUsd   = gradMcap,
        )
    }

    private fun estimateMinsToGrad(ts: TokenState, currentMcap: Double, gradMcap: Double): Double {
        val hist = ts.history.toList()
        if (hist.size < 3 || currentMcap <= 0 || currentMcap >= gradMcap) return -1.0
        val recent = hist.takeLast(5)
        if (recent.size < 2) return -1.0
        val timeMins   = (recent.last().ts - recent.first().ts) / 60_000.0
        // CRITICAL FIX: Use marketCap directly, not ref (which now returns price)
        val mcapChange = recent.last().marketCap - recent.first().marketCap
        if (timeMins <= 0 || mcapChange <= 0) return -1.0
        val ratePerMin = mcapChange / timeMins
        return ((gradMcap - currentMcap) / ratePerMin).coerceAtMost(999.0)
    }

    /** Called from BotService poll loop to keep SOL price current */
    fun updateSolPrice(solUsd: Double) {
        if (solUsd > 0) currentSolUsd = solUsd
    }
}
