package com.lifecyclebot.engine

/**
 * V5.9.852 — Multi-lane canonical publish helper.
 *
 * Before this push: only Executor.recordTrade (the meme path) emitted a
 * CanonicalTradeOutcome to the bus. Non-meme traders (Moonshot, ShitCoin,
 * BlueChip, Manipulated, CryptoAlt) all did their own bookkeeping in
 * closePosition() but bypassed CanonicalOutcomeBus entirely — which is
 * why Layer Readiness shows every layer DEGRADED_BAD_EV with rich/incomplete
 * ≈ 50/50. Non-meme outcomes never reached AdaptiveLearningEngine /
 * BehaviorLearning / MetaCognitionAI's rich-feature path.
 *
 * This helper accepts the raw close-time scalars each trader already has and
 * builds a CanonicalTradeOutcome with `featuresIncomplete=true` (the closes
 * don't carry the same TokenState depth that the meme executor does — that's
 * fine; learners can still pattern-match on assetClass/source/mode/pnl/holdSec).
 *
 * DOCTRINE
 * - Pure additive. Does NOT touch any existing local bookkeeping
 *   (V3JournalRecorder, TradingCopilot, BehaviorLearning, etc).
 * - Errors swallowed — never breaks the trader's own close path.
 * - Hard-coded `featuresIncomplete=true` so consumers (e.g. UnifiedScorer
 *   layer health) report these as the legitimate "lite" sample they are.
 */
object CanonicalPublishHelper {

    /**
     * @param tradeIdSeed unique per-trade identifier — use "{mint}_{exitTimeMs}"
     * @param source which trader (Moonshot/ShitCoin/BlueChip/Manip/CryptoAlt/...)
     * @param isPaper paper-mode flag
     * @param entryTimeMs original open timestamp (millis)
     * @param exitTimeMs close timestamp (millis)
     * @param entryPrice price at open
     * @param exitPrice  price at close
     * @param entrySol   SOL committed at open
     * @param exitSol    SOL returned at close (gross)
     * @param realizedPnlSol net SOL P&L (after fees)
     * @param realizedPnlPct % P&L (computed against entryPrice)
     * @param maxGainPct optional — highest-water mark P&L %
     * @param maxDrawdownPct optional — worst drawdown P&L %
     * @param closeReason short reason string (e.g. "MOONSHOT_FLAT_EXIT")
     * @param assetClass MEME / BLUECHIP / etc (default MEME)
     * @param entryScore optional — score at open if available
     */
    fun publishExit(
        tradeIdSeed: String,
        mint: String,
        symbol: String,
        source: TradeSource,
        isPaper: Boolean,
        entryTimeMs: Long,
        exitTimeMs: Long,
        entryPrice: Double,
        exitPrice: Double,
        entrySol: Double,
        exitSol: Double,
        realizedPnlSol: Double,
        realizedPnlPct: Double,
        maxGainPct: Double? = null,
        maxDrawdownPct: Double? = null,
        closeReason: String? = null,
        assetClass: AssetClass = AssetClass.MEME,
        entryScore: Double = 0.0,
        // ── V5.9.896 — OPTIONAL lane-aware candidate construction ──
        // When the caller passes a non-blank entryPattern, this helper builds
        // a minimal CandidateFeatures payload and flips featuresIncomplete=false.
        // That stops BehaviorLearning.onCanonicalOutcome from skipping the
        // sample at line 880, finally exposing non-meme lanes to the
        // behavioral learner. Empty fields fall through to "?" in
        // richSignature/broadSignature — safe by design.
        //
        // Backward-compatible: legacy call sites pass nothing → behavior
        // identical to V5.9.852 (featuresIncomplete=true, candidate=null).
        entryPattern: String = "",          // e.g. "BLUECHIP_ENTRY", "MOONSHOT_VERTICAL_GREEN"
        liqBucket: String = "",             // optional — LIQ_LOW / LIQ_MED / ...
        mcapBucket: String = "",            // optional
        holderConcentrationBucket: String = "",  // optional
        safetyTier: String = "",            // optional
        venue: String = "",                 // optional — RAYDIUM / JUPITER / ...
        parentPositionId: String = "",      // exact canonical lot when the caller owns one
    ) {
        try {
            val tradeId = tradeIdSeed
            // Idempotency — if Executor.recordTrade somehow also published this
            // tradeId, don't double-fan.
            if (CanonicalOutcomeBus.isRichPublished(tradeId)) return

            // V5.9.1513 — P0 FIX 1: classify by REALIZED NET SOL, not % and not
            // exit-reason text. Operator audit: "WIN/LOSS must be based on realized
            // PnL, not exit_reason text". exit_reason is metadata only (already
            // true here — this site never read the string). The remaining defect
            // was the ±1.0% GROSS band: after the 1% round-trip bot fee + ~0.6%
            // protocol swap (~1.6% breakeven), a +1.0% gross close is a NET LOSS
            // yet was booked WIN. Reclassify on realizedPnlSol against a fee-aware
            // epsilon so the BREAKEVEN bucket absorbs sub-fee scratches instead of
            // poisoning WR. epsilon = max(absolute dust floor, fee cost on entry).
            // A close only counts WIN if it cleared the round-trip fee in SOL.
            val feeCostSol = (entrySol * 0.016).coerceAtLeast(0.0)   // ~1.6% round-trip on notional
            val epsilonSol = maxOf(0.0002, feeCostSol)               // dust floor OR fee cost
            val resultEnum = when {
                realizedPnlSol >  epsilonSol -> TradeResult.WIN
                realizedPnlSol < -epsilonSol -> TradeResult.LOSS
                else -> TradeResult.BREAKEVEN
            }
            val executionEnum = ExecutionResult.EXECUTED
            val envEnum = if (isPaper) TradeEnvironment.PAPER else TradeEnvironment.LIVE
            // V5.9.1236 — derive the strategy lane from the source the caller
            // already passed. Hardcoding UNKNOWN here made every specialist-lane
            // close (ShitCoin/Moonshot/BlueChip/Manip/CryptoAlt) normalise to
            // UNKNOWN_LANE and get rejected from learning — the dominant cause of
            // canonicalRaw≫settled-trainable. trader field also reflects it.
            val modeEnum = CanonicalOutcomeBus.modeFromSource(source)
            val holdSec = if (entryTimeMs > 0) (exitTimeMs - entryTimeMs) / 1000 else null

            val features = mapOf(
                "entryScore"      to entryScore,
                "entryConfidence" to entryScore,
                "tradeSize"       to entrySol,
                "holdSec"         to (holdSec?.toDouble() ?: 0.0),
            )

            // V5.9.896 — minimal lane-aware candidate. When entryPattern is
            // non-blank, the caller is telling us "I have enough lane context
            // to be a real training sample" — build a CandidateFeatures with
            // identity + the fields we know, leave the rest blank (signature
            // builders write "?" for blanks; the rich/broad keys still
            // partition per-lane). Empty entryPattern → keep legacy lite
            // behavior (candidate=null, featuresIncomplete=true).
            val laneCandidate: CandidateFeatures? = if (entryPattern.isNotBlank()) {
                CandidateFeatures(
                    assetClass = assetClass.name,
                    runtimeMode = envEnum.name,
                    trader = modeEnum.name,
                    venue = venue,
                    entryPattern = entryPattern,
                    liqBucket = liqBucket,
                    mcapBucket = mcapBucket,
                    holderConcentration = holderConcentrationBucket,
                    safetyTier = safetyTier,
                    fdgReasonFamily = closeReason?.takeIf { it.isNotBlank() } ?: "",
                    sizeBucket = CanonicalSizeContext.bucket(entrySol.takeIf { it > 0.0 }),
                )
            } else null

            val entrySizeSol = entrySol.takeIf { it > 0.0 }
            val rich = CanonicalTradeOutcome(
                tradeId          = tradeId,
                mint             = mint,
                symbol           = symbol,
                assetClass       = assetClass,
                mode             = modeEnum,
                source           = source,
                environment      = envEnum,
                entryTimeMs      = entryTimeMs,
                exitTimeMs       = exitTimeMs,
                entryPrice       = entryPrice,
                exitPrice        = exitPrice,
                entrySol         = entrySizeSol,
                entrySizeSol     = entrySizeSol,
                sizeBucket       = CanonicalSizeContext.bucket(entrySizeSol),
                solWeightedReturn = CanonicalSizeContext.solWeightedReturn(entrySizeSol, realizedPnlSol, realizedPnlPct),
                exitSol          = exitSol,
                realizedPnlSol   = realizedPnlSol,
                realizedPnlPct   = realizedPnlPct,
                maxGainPct       = maxGainPct,
                maxDrawdownPct   = maxDrawdownPct,
                holdSeconds      = holdSec,
                result           = resultEnum,
                executionResult  = executionEnum,
                closeReason      = closeReason?.ifBlank { null },
                featuresAtEntry  = features,
                candidate        = laneCandidate,                // V5.9.896
                featuresIncomplete = (laneCandidate == null),    // V5.9.896 — true only on legacy lite
                isPartial        = closeReason?.contains("partial", ignoreCase = true) == true,
                parentPositionId = parentPositionId.ifBlank { mint },
                costBasisSol     = entrySol.takeIf { it > 0.0 },
                proceedsSol      = exitSol?.coerceAtLeast(0.0),
                isTrainable      = entryPrice > 0.0 && (exitPrice ?: 0.0) > 0.0 && entrySol > 0.0,
                invalidReason    = if (entryPrice <= 0.0 || (exitPrice ?: 0.0) <= 0.0 || entrySol <= 0.0) "INVALID_ACCOUNTING" else null,
                bcSimOnly        = false,
            )
            CanonicalOutcomeBus.markRichPublished(tradeId)
            CanonicalOutcomeBus.publishUnchecked(rich)
        } catch (e: Exception) {
            ErrorLogger.debug("CanonicalPublishHelper", "publish failed: ${e.message?.take(80)}")
        }
    }

    // ──────────────────────────────────────────────────────────────────────
    // V5.9.897 — Public bucket helpers (centralised so every lane's
    // lite→rich publish uses the same convention as
    // CanonicalFeaturesBuilder.liqBucket/mcapBucket. Replicating thresholds
    // would risk drift — make them shared.)
    // ──────────────────────────────────────────────────────────────────────
    fun liqBucketFromUsd(liqUsd: Double): String = when {
        liqUsd <= 0.0       -> "LIQ_DUST"
        liqUsd < 2_000.0    -> "LIQ_TINY"
        liqUsd < 20_000.0   -> "LIQ_LOW"
        liqUsd < 50_000.0   -> "LIQ_MED"
        liqUsd < 100_000.0  -> "LIQ_GOOD"
        else                -> "LIQ_DEEP"
    }

    fun mcapBucketFromUsd(mcapUsd: Double): String = when {
        mcapUsd <= 0.0       -> "MCAP_MICRO"
        mcapUsd < 20_000.0   -> "MCAP_MICRO"
        mcapUsd < 50_000.0   -> "MCAP_TINY"
        mcapUsd < 100_000.0  -> "MCAP_SMALL"
        mcapUsd < 500_000.0  -> "MCAP_MED"
        else                 -> "MCAP_LARGE"
    }

    fun ageBucketFromMs(ageMs: Long): String = when {
        ageMs <= 0L            -> "UNDER_24H"
        ageMs < 2 * 60_000L    -> "UNDER_2M"
        ageMs < 10 * 60_000L   -> "UNDER_10M"
        ageMs < 60 * 60_000L   -> "UNDER_1H"
        ageMs < 24 * 3600_000L -> "UNDER_24H"
        else                   -> "OLDER"
    }
}
