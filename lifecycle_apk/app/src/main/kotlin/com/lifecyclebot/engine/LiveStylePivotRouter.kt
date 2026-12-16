package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * V5.0.3968 — profitability-aware live style pivot router.
 *
 * No defensive probes. Live mode is for real quality winning setups. Native
 * bleeder contexts are not disabled and must NOT be dumped into another lane.
 * V5.0.4545 inner-lane doctrine: the original lane owns the lesson; toxic
 * buckets pivot tactic/style/confirmation/hold mode INSIDE the same lane, or
 * defer for missing proof. Cross-lane promotion hides the failure instead of
 * re-educating the lane.
 */
object LiveStylePivotRouter {
    data class Decision(
        val originalLane: String,
        val originalStyle: String,
        val finalLane: String,
        val finalStyle: String,
        val sizeMultiplier: Double,
        val confirmationRequirement: String,
        val expectedEdgePct: Double,
        val requiredEdgePct: Double,
        val basisTrusted: Boolean,
        val routeTrusted: Boolean,
        val holderProof: Boolean,
        val rugProof: Boolean,
        val liquidityUsd: Double,
        val providerProof: Boolean,
        val pivotApplied: Boolean,
        val reasons: List<String>,
        val decision: String, // BUY / DEFER only. No defensive live probes.
        val mintWatchOnly: Boolean = false,
    )

    fun route(
        ts: TokenState,
        originalLaneRaw: String,
        originalStyleRaw: String,
        score: Double,
        plannedSizeSol: Double,
        buySlippageBps: Int,
        basisTrusted: Boolean,
    ): Decision {
        val lane = BleederMemoryRouter.canon(originalLaneRaw.ifBlank { ts.position.tradingMode.ifBlank { ts.source.ifBlank { "STANDARD" } } })
        val style = originalStyleRaw.ifBlank { lane }
        val reasons = mutableListOf<String>()
        var finalLane = lane
        var finalStyle = style
        var mult = 1.0
        var confirm = "QUALITY_ROUTE_LIQ_HOLDER_RUG_BASIS_PROOF"
        var decision = "BUY"
        var mintWatchOnly = false

        val providerProof = ts.lastPriceSource.isNotBlank() || ts.source.isNotBlank()
        // V5.0.3984 — align style-router proof with MintEntryMarketSnapshot.
        // 3983 correctly made concrete pool metadata optional for live mint-route
        // execution; keeping pool as mandatory here converted the same condition
        // into LIVE_ENTRY_DEFERRED_BY_STYLE_PIVOT/ROUTE_PROOF_MISSING. Route proof
        // for pre-quote strategy selection is real price + liquidity + provider;
        // Jupiter/executor remains the hard route authority later.
        val routeTrusted = ts.lastPrice > 0.0 && ts.lastLiquidityUsd > 0.0 && providerProof
        val holderProof = try { ts.safety.topHolderPct > 0.0 || ts.holderGrowthRate != 0.0 || ts.peakHolderCount > 0 } catch (_: Throwable) { false }
        val rugProof = try { ts.safety.hardBlockReasons.isEmpty() && !ts.safety.isBlocked } catch (_: Throwable) { false }
        val liq = ts.lastLiquidityUsd
        val scoreBand = scoreBand(score)
        val bleeder = BleederMemoryRouter.statsFor(lane)
        val qualityProof = basisTrusted && routeTrusted && rugProof && providerProof && liq >= 1_000.0
        val highQualityProof = qualityProof && (holderProof || liq >= 15_000.0 || score >= 61.0)

        fun defer(reason: String) {
            decision = "DEFER"
            mult = 0.0
            confirm = "DEFER_RECHECK_WITH_FULL_PROOF"
            reasons += reason
        }
        fun laneLocalStyleFrom(targetStyle: String): String {
            val t = BleederMemoryRouter.canon(targetStyle)
            return when (lane) {
                "MOONSHOT" -> when (t) {
                    "LIQUIDITY_DEPTH_QUALITY", "QUALITY", "BLUECHIP", "TREASURY", "PULLBACK_RECLAIM" -> "MOONSHOT_SMART_WALLET_CONFIRMED"
                    else -> if (t.startsWith("MOONSHOT")) targetStyle else "MOONSHOT_CONFIRMED_BREAKOUT"
                }
                "SHITCOIN" -> when (t) {
                    "LIQUIDITY_DEPTH_QUALITY", "QUALITY", "BLUECHIP", "TREASURY", "PULLBACK_RECLAIM" -> "SHITCOIN_VOLUME_IGNITION_CONFIRMED"
                    else -> if (t.startsWith("SHITCOIN")) targetStyle else "SHITCOIN_ORDER_FLOW_REEDUCATION"
                }
                "EXPRESS" -> if (t == "EXPRESS") targetStyle else "EXPRESS_EXHAUSTION_QUICK_FLIP"
                "MANIPULATED" -> if (t == "MANIPULATED") targetStyle else "MANIPULATED_NARRATIVE_CONFIRMED"
                "PROJECT_SNIPER" -> if (t == "PROJECT_SNIPER" || t == "PRESALE_SNIPE") "PROJECT_SNIPER_GRADUATION_CONFIRMED" else "PROJECT_SNIPER_ROUTE_REEDUCATION"
                "DIP_HUNTER" -> if (t == "DIP_HUNTER") targetStyle else "DIP_HUNTER_RECLAIM_CONFIRMED"
                "TREASURY", "CASHGEN" -> "TREASURY_CASHGEN"
                "QUALITY" -> "QUALITY_DEPTH_CONFIRMED"
                "BLUECHIP", "BLUE_CHIP" -> "BLUECHIP_SWING_CONFIRMED"
                else -> if (targetStyle.isNotBlank()) targetStyle else lane
            }
        }
        fun promoteQuality(targetLane: String, targetStyle: String, maxMult: Double, reason: String) {
            // V5.0.4545 — preserve lane ownership. This function name is legacy;
            // it now means "promote the strategy quality inside the same lane", not
            // route the trade to QUALITY/DIP/TREASURY/BLUECHIP.
            val requested = targetLane.ifBlank { targetStyle }
            finalLane = lane
            finalStyle = laneLocalStyleFrom(targetStyle.ifBlank { requested })
            mult = minOf(mult, maxMult).coerceAtLeast(0.35)
            decision = "BUY"
            confirm = "LANE_LOCAL_ROUTE_LIQ_HOLDER_RUG_BASIS_PROOF"
            reasons += "INNER_LANE_PIVOT:${reason}:requested=$requested"
        }
        fun bestQualityLane(): String = when {
            lane == "BLUECHIP" && qualityProof -> "BLUECHIP"
            lane == "PRESALE_SNIPE" && qualityProof -> "PRESALE_SNIPE"
            lane == "PROJECT_SNIPER" && qualityProof -> "PRESALE_SNIPE"
            (lane == "TREASURY" || lane == "CASHGEN") && qualityProof -> "TREASURY"
            lane == "WALLET_RECOVERED" && basisTrusted && routeTrusted && rugProof -> "WALLET_RECOVERED"
            score >= 61.0 && qualityProof -> "MOONSHOT"
            highQualityProof -> "LIQUIDITY_DEPTH_QUALITY"
            qualityProof && score >= 55.0 -> "QUALITY"
            else -> ""
        }
        val liveMaturity = try { LiveMaturityAuthority.snapshot() } catch (_: Throwable) { null }
        val liveAdaptive = liveMaturity?.adaptive == true
        fun liveBootstrapGreen(): Boolean = try {
            val rows = TradeHistoryStore.getRecentValidClosedTrades(limit = 250, includePartials = false)
                .filter { it.side.equals("SELL", true) }
                .filter { it.mode.equals("live", true) || it.tradingMode.equals("live", true) }
                .take(80) // V5.0.7346 — rows are newest-first; takeLast kept the oldest 80
            val decisive = rows.filter { it.pnlPct >= 0.5 || it.pnlPct <= -2.0 }
            val wr = if (decisive.isNotEmpty()) decisive.count { it.pnlPct >= 0.5 } * 100.0 / decisive.size else 0.0
            val net = rows.sumOf { if (it.netPnlSol != 0.0) it.netPnlSol else it.pnlSol }
            rows.size >= 25 && wr >= 35.0 && net > 0.0
        } catch (_: Throwable) { false }
        val bootstrapGreen = liveBootstrapGreen()
        fun cleanProofForRelease(targetLane: String): Boolean {
            val t = BleederMemoryRouter.canon(targetLane)
            val targetAllowed = t in setOf("MOONSHOT", "LIQUIDITY_DEPTH_QUALITY", "PULLBACK_RECLAIM", "PRESALE_SNIPE", "TREASURY", "BLUECHIP", "WALLET_RECOVERED", "QUALITY")
            val hostileBleederNoProof = lane in setOf("EXPRESS", "CYCLIC", "COPYTRADE", "WHALE_FOLLOW") && !qualityProof
            return targetAllowed && !hostileBleederNoProof && basisTrusted && routeTrusted && rugProof && providerProof && liq >= 1_000.0 && score >= 55.0
        }
        fun qualityReleaseMultiplier(targetLane: String): Double {
            val t = BleederMemoryRouter.canon(targetLane)
            val base = when (t) {
                "BLUECHIP", "PRESALE_SNIPE", "TREASURY", "WALLET_RECOVERED" -> 1.00
                "MOONSHOT" -> if (score >= 70.0 && liq >= 5_000.0) 1.00 else 0.85
                "LIQUIDITY_DEPTH_QUALITY", "PULLBACK_RECLAIM", "QUALITY" -> 0.85
                else -> 0.75
            }
            // Low-liq is still size-reduction by doctrine, never a hard block.
            return when {
                liq < 2_500.0 -> minOf(base, 0.65)
                liq < 5_000.0 -> minOf(base, 0.75)
                else -> base
            }
        }
        fun canLiveAdaptiveRelease(targetLane: String): Boolean {
            val cleanHighConfidenceBootstrap = score >= 70.0 && cleanProofForRelease(targetLane)
            return (liveAdaptive || cleanHighConfidenceBootstrap) && cleanProofForRelease(targetLane)
        }
        fun canGreenBootstrapFullQualityRelease(targetLane: String, be: LiveBreakEvenGuard.Result): Boolean {
            if (!bootstrapGreen || !cleanProofForRelease(targetLane)) return false
            if (decision == "DEFER" && reasons.any { it.contains("BASIS", true) || it.contains("ROUTE_PROOF_MISSING", true) || it.contains("RUG", true) }) return false
            val qualityTarget = BleederMemoryRouter.canon(targetLane) in setOf("MOONSHOT", "LIQUIDITY_DEPTH_QUALITY", "PULLBACK_RECLAIM", "PRESALE_SNIPE", "TREASURY", "BLUECHIP", "WALLET_RECOVERED", "QUALITY")
            val edgeCloseEnough = be.expectedEdgePct >= maxOf(8.0, be.requiredEdgePct * 0.25)
            val strongContext = score >= 62.0 || liq >= 5_000.0 || holderProof
            return qualityTarget && edgeCloseEnough && strongContext
        }
        fun pivotThinDepthToQuality(reason: String, maxMult: Double = 0.45): Boolean {
            val target = bestQualityLane()
            return if (target.isNotBlank() && canLiveAdaptiveRelease(target)) {
                promoteQuality(target, target, maxMult, reason)
                true
            } else false
        }

        if (!basisTrusted) defer("BASIS_UNTRUSTED")
        if (!routeTrusted) defer("ROUTE_PROOF_MISSING")
        if (!rugProof) defer("RUG_PROOF_NOT_CLEAN")

        // V5.0.4151 — DUMP REGIME FRESH-LAUNCH PROOF GATE.
        // score>=0/confidence alone cannot authorize a <=15m fresh launch in DUMP.
        // This is WATCH_PROBATION, not a permanent block: scanner keeps tracking and
        // this router re-evaluates when route, volume, reclaim, or smart-wallet proof arrives.
        try {
            val regimeNow = try { RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" }
            val launch7403 = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts) } catch (_: Throwable) { null }
            val ageMinutes = try { (launch7403?.ageMs ?: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.trueAgeMs(ts)) / 60_000.0 } catch (_: Throwable) { 999.0 }
            val sourceBrainMult = try { ScannerSourceBrain.intakeMultiplier(ts.source) } catch (_: Throwable) { 1.0 }
            val sourceCleanWrOk = try {
                val src = ts.source.uppercase()
                StrategyTelemetry.computeLiveTerminalLeaderboard(limit = 1_500)
                    .filter { it.trades >= 10 }
                    .any { it.strategy.uppercase().contains(src) && it.winRatePct >= 35.0 }
            } catch (_: Throwable) { false }
            val exitCapacityOk = liq > 0.0 || ts.tokenMap.pumpFunExecutable
            val microLiqOk = liq >= 5_000.0
            val normalLiqOk = liq >= 25_000.0
            val momentumOk = (ts.meta.momScore >= 6.0 || (ts.momentum ?: 0.0) >= 6.0)
            val volumeOk = ts.meta.volScore >= 6.0
            val pressureOk = ts.lastBuyPressurePct >= 55.0 || ((ts.history.lastOrNull()?.buyRatio ?: 0.0) * 100.0) >= 55.0
            val sourceOk = sourceBrainMult >= 0.75 || sourceCleanWrOk
            val noHardSafety = rugProof && try { ts.safety.hardBlockReasons.isEmpty() && !ts.safety.isBlocked } catch (_: Throwable) { true }
            val dumpFresh = ageMinutes <= 3.0 && launch7403?.tooLateForSnipe != true && regimeNow.equals("DUMP", true)
            val hasDumpProof = routeTrusted && microLiqOk && exitCapacityOk && momentumOk && volumeOk && pressureOk && noHardSafety && sourceOk
            if (dumpFresh && !hasDumpProof) {
                decision = "DEFER"
                mult = 0.0
                finalLane = lane
                finalStyle = "${lane}_WATCH_PROBATION_RECHECK"
                confirm = "WATCH_PROBATION_DUMP_FRESH_RECHECK"
                reasons += "DUMP_FRESH_LAUNCH_NO_PROOF"
                reasons += "age=${"%.1f".format(ageMinutes)}m route=$routeTrusted liq=${liq.toInt()} exit=$exitCapacityOk mom=${ts.meta.momScore.toInt()} vol=${ts.meta.volScore.toInt()} buy=${ts.lastBuyPressurePct.toInt()} srcMult=${"%.2f".format(sourceBrainMult)}"
                try { PipelineHealthCollector.labelInc("DUMP_FRESH_LAUNCH_NO_PROOF") } catch (_: Throwable) {}
            } else if (dumpFresh && normalLiqOk) {
                reasons += "DUMP_FRESH_LAUNCH_PROOF_NORMAL_READY"
            } else if (dumpFresh) {
                mult = minOf(mult, 0.35)
                reasons += "DUMP_FRESH_LAUNCH_MICRO_PROOF_ONLY"
            }
        } catch (_: Throwable) { /* fail-open: route/safety gates above still apply */ }

        when (lane) {
            "EXPRESS" -> {
                if (bleeder.provenBleeder || (bleeder.n50 >= 5 && (bleeder.wr50 < 25.0 || bleeder.ev50Pct < 0.0))) {
                    val target = bestQualityLane()
                    if (target.isNotBlank()) promoteQuality(target, target, 0.85, "EXPRESS_BLEEDER_INNER_LANE_PIVOT")
                    else defer("EXPRESS_BLEEDER_AWAIT_QUALITY_PROOF")
                }
            }
            "CYCLIC" -> {
                val movement7403 = try { MovementPatternSignal.from(ts) } catch (_: Throwable) { null }
                val trendVolumeConfirms = movement7403?.pattern in setOf("PULLBACK_RECLAIM", "ACCUMULATION_COMPRESSION") &&
                    ts.lastBuyPressurePct >= 50.0 && ts.lastSellPressurePct <= 52.0
                if (bleeder.provenBleeder || bleeder.wr50 < 25.0 || bleeder.ev50Pct < 0.0) {
                    val target = bestQualityLane()
                    if (trendVolumeConfirms && highQualityProof) promoteQuality("PULLBACK_RECLAIM", "PULLBACK_RECLAIM", 0.85, "CYCLIC_PULLBACK_RECLAIM_INNER_LANE_PIVOT")
                    else if (target.isNotBlank()) promoteQuality(target, target, 0.85, "CYCLIC_BLEEDER_INNER_LANE_PIVOT")
                    else defer("CYCLIC_BLEEDER_AWAIT_QUALITY_PROOF")
                }
            }
            "COPYTRADE", "WHALE_FOLLOW" -> {
                val repeatWin = try { StrategyTelemetry.computeLiveTerminalLeaderboard().any { it.strategy == "WALLET_RECOVERED" && it.trades >= 5 && it.totalSolPnl > 0.0 && it.winRatePct >= 50.0 } } catch (_: Throwable) { false }
                if (repeatWin && routeTrusted && holderProof && rugProof && basisTrusted) promoteQuality("WALLET_RECOVERED", "WALLET_RECOVERED", 1.0, "WALLET_RECOVERED_PROVEN_PROMOTION")
                else if (highQualityProof) promoteQuality("LIQUIDITY_DEPTH_QUALITY", "LIQUIDITY_DEPTH_QUALITY", 0.75, "WHALE_COPY_INNER_LANE_CONFIRMATION_NO_DIRECT_TRIGGER")
                else defer("WHALE_COPY_AWAIT_REPEAT_WIN_AND_PROOF")
            }
            "SHITCOIN" -> {
                val s = BleederMemoryRouter.statsFor("SHITCOIN")
                if (liq < 1_000.0 || !routeTrusted) defer("SHITCOIN_THIN_ROUTE_DEPTH")
                else if (liq < 5_000.0) {
                    // V5.0.3984 — LIVE_ADAPTIVE tuning. After >=500 live terminal
                    // closes, 1k-5k fresh launches should no longer be treated as
                    // bootstrap data starvation or hard-deferred by default. If proof
                    // is clean, pivot to quality with liquidity-aware reduced size; true sub-1k/route-missing
                    // still defers.
                    if (!pivotThinDepthToQuality("SHITCOIN_THIN_ROUTE_DEPTH_LIVE_ADAPTIVE_REEDUCATE_4545", 0.45)) defer("SHITCOIN_THIN_ROUTE_DEPTH")
                }
                // V5.0.4545 — if it bleeds, re-educate the lane. Do not quarantine
                // the whole bucket and do not route it to another lane. Keep SHITCOIN
                // ownership, change the tactic to confirmed volume/order-flow.
                if (s.n50 >= 10 && s.netPnl50Sol <= 0.0) {
                    finalLane = lane
                    finalStyle = "SHITCOIN_REEDUCATE_VOLUME_IGNITION"
                    mult = minOf(mult, 0.55)
                    reasons += "SHITCOIN_LIVE_BLEED_REEDUCATE_VOLUME_IGNITION"
                } else if (s.n50 < 10 && decision != "DEFER") {
                    mult = minOf(mult, if (liveAdaptive) 0.50 else 0.35)
                    reasons += "SHITCOIN_LIVE_ADAPTIVE_FEE_GIVEBACK_AWARE_SIZE"
                }
            }
            "MOONSHOT" -> {
                if (scoreBand == "S41-60") {
                    // V5.0.4153 — SOURCE FIX: MOONSHOT S41-60 is live-toxic.
                    // Operator 22:16 snapshot: losses=49 wins=1 meanPnL=-94.95%,
                    // lane WR=10%, net=-2.114 SOL. Earlier builds kept S55-60 native
                    // release paths alive, so the read-only danger report screamed but
                    // execution still bled. No native MOONSHOT exposure in S41-60 now.
                    // Only independent liquidity-depth quality proof may rescue it into
                    // a DIFFERENT quality lane; otherwise defer/train off executed closes.
                    if (bestQualityLane() == "LIQUIDITY_DEPTH_QUALITY" && highQualityProof) {
                        promoteQuality("LIQUIDITY_DEPTH_QUALITY", "LIQUIDITY_DEPTH_QUALITY", 0.50, "MOONSHOT_S41_60_INNER_LANE_SMART_CONFIRMATION_V4545")
                    } else {
                        defer("MOONSHOT_S41_60_LIVE_TOXIC_DEFER_V4153")
                    }
                } else if (score >= 61.0 && routeTrusted && basisTrusted) { mult = maxOf(mult, 1.0); reasons += "MOONSHOT_NATIVE_CONFIRMED" }
            }
            "QUALITY" -> {
                val qualityStructure7403 = liq >= 7_500.0 && (holderProof || ts.lastMcap >= 75_000.0)
                if (score < 50.0) defer("QUALITY_LOW_SCORE_LIVE_DEFER")
                else if (!qualityStructure7403) defer("QUALITY_AWAIT_DEPTH_OR_HOLDER_STRUCTURE_7403")
                else if (routeTrusted && basisTrusted && rugProof) { mult = maxOf(mult, 0.85); reasons += "QUALITY_STRUCTURE_CONFIRMED_7403" }
            }
            // V5.0.4118 — MISSING LANE PIVOTS. Operator: "all lanes return to
            // trader and pivot correctly into the right strategies." STANDARD,
            // MANIPULATED, and DIP_HUNTER had NO when-branch — they fell through
            // with no promotion path, starving volume. Now each pivots into its
            // correct AgenticStyleRouter strategy when proof is clean.
            "STANDARD" -> {
                // STANDARD is the default lane for most volume. If proof is clean,
                // let it trade native. If bleeder stats are poor, pivot to quality.
                if (bleeder.provenBleeder || bleeder.weakPerformer) {
                    val target = bestQualityLane()
                    if (target.isNotBlank()) promoteQuality(target, target, 0.85, "STANDARD_BLEEDER_INNER_LANE_PIVOT")
                    else { mult = maxOf(mult, 0.65); reasons += "STANDARD_BLEEDER_SIZE_SHAPED_NATIVE" }
                } else if (routeTrusted && basisTrusted && rugProof) {
                    mult = maxOf(mult, 1.0); reasons += "STANDARD_NATIVE_CONFIRMED"
                }
            }
            "MANIPULATED" -> {
                // V5.0.7403 — manipulation lane needs manipulation evidence.
                // Route/basis/rug cleanliness only says "tradeable", not "manipulation".
                val launch = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts) } catch (_: Throwable) { null }
                val toolProof = try {
                    ts.toolAffinity.any {
                        val u = it.uppercase()
                        u.contains("MANIP") || u.contains("BUNDLE") || u.contains("DEV")
                    }
                } catch (_: Throwable) { false }
                val boundedBundle = try { ts.safety.firstBlockSupplyPct in 1.0..15.0 } catch (_: Throwable) { false }
                val causalManip = launch != null && !launch.tooLateForSnipe &&
                    (launch.devBuyTx60s > 0 || boundedBundle) &&
                    (launch.accelerationRising || launch.buySharePct >= 58.0)
                val manipProof7403 = toolProof || causalManip
                if (!manipProof7403) {
                    mintWatchOnly = true // This setup is absent on this mint; not a lane-history warning.
                    defer("MANIPULATED_AWAIT_CAUSAL_MANIPULATION_PROOF_7403")
                } else if (bleeder.provenBleeder || (bleeder.n50 >= 5 && bleeder.wr50 < 25.0)) {
                    mult = minOf(mult, 0.55)
                    finalStyle = "MANIPULATED_CAUSAL_RETRAIN"
                    reasons += "MANIPULATED_BLEEDER_CAUSAL_RETRAIN_7403"
                } else if (routeTrusted && basisTrusted && rugProof && liq >= 2_000.0 &&
                    ts.lastBuyPressurePct >= 55.0 && ts.lastSellPressurePct < 50.0) {
                    mult = maxOf(mult, 0.85)
                    finalStyle = "MANIPULATED_CAUSAL_IGNITION"
                    reasons += "MANIPULATED_CAUSAL_IGNITION_CONFIRMED_7403"
                } else {
                    mult = minOf(mult, 0.50)
                    reasons += "MANIPULATED_PROOF_PRESENT_BUT_FLOW_WEAK_7403"
                }
            }
            "DIP_HUNTER" -> {
                // V5.0.7403 — momentum is not a reclaim. Require price-structure
                // evidence before a falling asset can receive live dip exposure.
                val movement7403 = try { MovementPatternSignal.from(ts) } catch (_: Throwable) { null }
                val reclaim7403 = movement7403?.pattern == "PULLBACK_RECLAIM" ||
                    (try {
                        val prices = ts.history.toList().takeLast(6).map { it.priceUsd }.filter { it.isFinite() && it > 0.0 }
                        if (prices.size < 4) false else {
                            val low = prices.minOrNull() ?: 0.0
                            low > 0.0 && prices.last() >= low * 1.03 &&
                                ts.lastBuyPressurePct >= 52.0 && ts.lastSellPressurePct < 50.0
                        }
                    } catch (_: Throwable) { false })
                if (!reclaim7403) {
                    mintWatchOnly = true // This setup is absent on this mint; not a lane-history warning.
                    defer("DIP_HUNTER_AWAIT_ACTUAL_RECLAIM_7403")
                } else if (bleeder.provenBleeder || (bleeder.n50 >= 5 && bleeder.wr50 < 25.0)) {
                    if (highQualityProof) promoteQuality("PULLBACK_RECLAIM", "PULLBACK_RECLAIM", 0.70, "DIP_HUNTER_RECLAIM_RETRAIN_7403")
                    else { mult = minOf(mult, 0.50); reasons += "DIP_HUNTER_BLEEDER_RECLAIM_SIZE_SHAPED_7403" }
                } else if (routeTrusted && basisTrusted && rugProof && liq >= 3_000.0) {
                    mult = maxOf(mult, 0.85)
                    finalStyle = "DIP_HUNTER_RECLAIM_CONFIRMED"
                    reasons += "DIP_HUNTER_ACTUAL_RECLAIM_CONFIRMED_7403"
                }
            }
            "BLUECHIP" -> {
                val blueStructure7403 = (ts.lastMcap >= 1_000_000.0 || liq >= 50_000.0) && liq >= 20_000.0 && highQualityProof
                if (routeTrusted && basisTrusted && rugProof && blueStructure7403) {
                    mult = maxOf(mult, 1.0); reasons += "BLUECHIP_STRUCTURE_DEPTH_CONFIRMED_7403"
                } else defer("BLUECHIP_AWAIT_LARGECAP_DEPTH_STRUCTURE_7403")
            }
            "PRESALE_SNIPE", "PROJECT_SNIPER" -> {
                val ps = BleederMemoryRouter.statsFor("PRESALE_SNIPE")
                val presaleBleeding = ps.n20 >= 3 && (ps.wr20 <= 0.0 || ps.ev20Pct < 0.0 || ps.netPnl50Sol <= 0.0)
                if (presaleBleeding) { finalLane = lane; finalStyle = laneLocalStyleFrom("PRESALE_SNIPE_REEDUCATE_ROUTE_PROOF"); mult = minOf(mult, 0.55); reasons += "PRESALE_SNIPE_LIVE_BLEED_REEDUCATE_ROUTE_PROOF" }
                else if (routeTrusted && liq >= 5_000.0 && basisTrusted && rugProof) { finalLane = lane; finalStyle = laneLocalStyleFrom("PRESALE_SNIPE"); mult = maxOf(mult, 1.0); reasons += "PRESALE_ROUTE_LIQ_LANE_LOCAL_PROMOTED" }
                else defer("PRESALE_AWAIT_MIN_DEPTH_AND_PROOF")
            }
            "TREASURY", "CASHGEN" -> {
                val movement7403 = try { MovementPatternSignal.from(ts) } catch (_: Throwable) { null }
                val conservativeStructure7403 = movement7403?.pattern in setOf("PULLBACK_RECLAIM", "ACCUMULATION_COMPRESSION") ||
                    (liq >= 25_000.0 && ts.lastSellPressurePct <= 50.0 && ts.lastBuyPressurePct >= 50.0)
                if (routeTrusted && liq >= 7_500.0 && basisTrusted && rugProof && score >= 40.0 && conservativeStructure7403) {
                    finalLane = lane; finalStyle = "TREASURY_CASHGEN"; mult = maxOf(mult, 0.85); reasons += "TREASURY_CASHGEN_CONSERVATIVE_STRUCTURE_7403"
                } else defer("TREASURY_CASHGEN_AWAIT_CONSERVATIVE_STRUCTURE_7403")
            }
            "WALLET_RECOVERED" -> { if (!basisTrusted) defer("WALLET_RECOVERED_REQUIRES_TRUSTED_BASIS") else reasons += "WALLET_RECOVERED_TRUSTED_BASIS" }
        }

        // V5.0.4151 — MOONSHOT PIVOT-NOT-DISABLE arbiter. This runs before
        // break-even so toxic MOONSHOT contexts are converted to micro/retrain
        // or watch-probation with explicit pivot telemetry instead of being
        // normal-size/live-paused/disabled.
        if (lane == "MOONSHOT") {
            val regime = try { RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" }
            val arb = MoonshotPivotArbiter.decide(
                ts = ts,
                lane = lane,
                regime = regime,
                score = score,
                routeProof = routeTrusted,
                basisTrusted = basisTrusted,
                rugProof = rugProof,
                holderProof = holderProof,
                liquidityUsd = liq,
                plannedSizeSol = plannedSizeSol,
            )
            reasons += arb.reasons
            reasons += "MOONSHOT_CLEAN_WR=${"%.1f".format(arb.cleanWrPct)}"
            reasons += "MOONSHOT_CLEAN_PNL=${"%+.4f".format(arb.cleanPnlSol)}"
            finalLane = arb.finalLane
            finalStyle = arb.finalStyle
            mintWatchOnly = arb.mintWatchOnly
            if (!arb.allowBuy) {
                decision = "DEFER"
                mult = 0.0
                confirm = "WATCH_PROBATION_RECHECK_ROUTE_RECLAIM"
            } else if (arb.sizeCapSol != null) {
                val capMult = (arb.sizeCapSol / plannedSizeSol.coerceAtLeast(0.000001)).coerceIn(0.001, 1.0)
                mult = minOf(mult, capMult)
                confirm = "MICRO_RETRAIN_ROUTE_PROOF"
            }
        }

        val targetAfterLane = bestQualityLane()
        if (bleeder.noWinsOverEight && targetAfterLane.isBlank()) defer("ZERO_WINS_OVER_8_AWAIT_QUALITY_PROOF")
        if (bleeder.repeatedDeepLoss && targetAfterLane.isBlank()) defer("THREE_DEEP_LOSSES_LAST50_AWAIT_QUALITY_PROOF")
        if ((bleeder.failedBasisCount > 0 || bleeder.orphanCount > 0) && !basisTrusted) defer("BASIS_OR_ORPHAN_RECENT_AWAIT_BASIS")

        val be = LiveBreakEvenGuard.check(ts, finalLane, finalStyle, score, buySlippageBps, plannedSizeSol * mult)
        try {
            ForensicLogger.lifecycle(
                "LIVE_BREAK_EVEN_CHECK",
                "mint=${ts.mint.take(10)} lane=$finalLane style=$finalStyle expectedEdge=${"%.1f".format(be.expectedEdgePct)} requiredEdge=${"%.1f".format(be.requiredEdgePct)} decision=${if (be.pass) "PASS" else "DEFER_QUALITY_EDGE"} pivotReason=${reasons.joinToString("|")}"
            )
            PipelineHealthCollector.labelInc("LIVE_BREAK_EVEN_CHECK")
        } catch (_: Throwable) {}
        // Recheck this mint on future evaluations, not via a generic edge/size fallback now.
        if (!be.pass && !mintWatchOnly) {
            val adaptiveRelease = canLiveAdaptiveRelease(finalLane) &&
                be.expectedEdgePct >= (be.requiredEdgePct * 0.55) &&
                (score >= 61.0 || liq >= 5_000.0 || finalStyle.contains("CONFIRMED", true) || finalStyle.contains("REEDUCATE", true))
            val bootstrapRelease = canGreenBootstrapFullQualityRelease(finalLane, be)
            if (adaptiveRelease || bootstrapRelease) {
                // LIVE quality release: do not let a green live-bootstrap system
                // self-starve because lane-local edge samples are still sparse. Clean
                // proof + quality target + bounded edge gap returns to real quality
                // sizing, so the live policy can compound from real closes. This is NOT
                // a safety bypass: basis/route/rug/provider proof remain mandatory above.
                decision = "BUY"
                val qualityMult = qualityReleaseMultiplier(finalLane)
                mult = maxOf(if (mult <= 0.0) qualityMult else mult, qualityMult).coerceIn(0.65, 1.00)
                reasons += if (bootstrapRelease) "BREAK_EVEN_GREEN_BOOTSTRAP_FULL_QUALITY_RELEASE" else "BREAK_EVEN_LIVE_ADAPTIVE_FULL_QUALITY_RELEASE"
            } else {
                decision = "DEFER"
                mult = 0.0
                reasons += "BREAK_EVEN_DEFER_QUALITY_EDGE_NOT_CONFIRMED"
            }
        }
        return finish(lane, style, finalLane, finalStyle, mult, confirm, be, basisTrusted, routeTrusted, holderProof, rugProof, liq, providerProof, reasons.ifEmpty { listOf("NATIVE_QUALITY_ALLOWED") }, decision, mintWatchOnly)
    }

    fun scoreBand(score: Double): String = when {
        score < 21.0 -> "S0-20"
        score < 41.0 -> "S21-40"
        score < 61.0 -> "S41-60"
        score < 81.0 -> "S61-80"
        else -> "S81-100"
    }

    private fun finish(
        originalLane: String, originalStyle: String, finalLane: String, finalStyle: String,
        mult: Double, confirm: String, be: LiveBreakEvenGuard.Result,
        basisTrusted: Boolean, routeTrusted: Boolean, holderProof: Boolean, rugProof: Boolean,
        liq: Double, providerProof: Boolean, reasons: List<String>, decision: String, mintWatchOnly: Boolean,
    ) = Decision(
        originalLane, originalStyle, finalLane, finalStyle,
        if (decision == "DEFER") 0.0 else mult.coerceIn(0.001, 1.25),
        confirm, be.expectedEdgePct, be.requiredEdgePct, basisTrusted, routeTrusted,
        holderProof, rugProof, liq, providerProof,
        finalLane != originalLane || finalStyle != originalStyle || mult < 0.999 || reasons.any { it.contains("PROMOTION", true) || it.contains("PIVOT", true) },
        reasons.distinct(), decision, mintWatchOnly,
    )
}
