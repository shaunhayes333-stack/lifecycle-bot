package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Trade

/**
 * V5.9.67: Central profitability helpers — pure, side-effect-free checks
 * called from Executor & SmartSizer. Focused on squeezing more EV out of
 * the trades the scanner already decides to take, without changing entry
 * criteria, scanner behaviour, or trade count.
 *
 * All methods are defensively null/exception safe so a bug in any layer
 * never blocks the existing execution pipeline.
 */
object ProfitabilityLayer {

    // ════════════════════════════════════════════════════════════════════
    // 1. TRAILING STOP
    //    Once unrealized PnL passes an activation threshold, convert the
    //    static SL into a trailing stop pegged to peak − giveback.
    //    Returns an exit reason if the trailing stop has been hit, else
    //    null. Only fires if the position is ALREADY in profit territory.
    // ════════════════════════════════════════════════════════════════════
    fun checkTrailingStop(ts: TokenState): String? {
        return try {
            val pos = ts.position
            if (!pos.isOpen || pos.entryPrice <= 0 || ts.lastPrice <= 0) return null
            val profit9465 = if (pos.isPaperPosition) null else
                com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts)
            if (ts.position !== pos || (!pos.isPaperPosition && profit9465 == null)) return null
            val pnlPct = if (pos.isPaperPosition) (ts.lastPrice / pos.entryPrice - 1.0) * 100.0 else profit9465!!.pnlPct

            // V5.0.6591 — MEMETRADER PROFIT-LOCK RECALIBRATION.
            //
            // Prior (activate=12/give=8 for memes, 4/3 for bluechip) was too
            // narrow: a 12% peak that pulls back 8% exits at +4% — after a
            // ~2% round-trip in fees + Jupiter slippage the position closes
            // near breakeven. Snapshot 5.0.6590 showed every "winner"
            // scratching to pnl=+0.000 via trail_stop_peak6..14.
            //
            // Doctrine: never fire a trail-stop that locks in less than
            // MIN_LOCKED_NET_PCT (fees + slippage). Widen activation so
            // memes have room to run before the trail arms. Bluechips
            // (bigger caps, smoother tapes) still get an earlier arm.
            val isBluechip = pos.isBlueChipPosition ||
                pos.tradingMode.contains("BLUE", ignoreCase = true)
            val activate = if (isBluechip) 8.0 else 25.0
            val giveback = if (isBluechip) 4.0 else 12.0

            // We need peakGainPct to be meaningful. It's updated by Executor
            // on every poll via the existing highestPrice tracking.
            // V5.0.9465 supersedes comparing the shared economic peak with raw token-price gain.
            val peakPct = if (pos.isPaperPosition) pos.peakGainPct else profit9465!!.peakPct
            if (peakPct < activate) return null

            // Trailing hit when pullback from peak exceeds giveback budget.
            val pullback = peakPct - pnlPct
            if (pullback < giveback) return null

            // V5.0.6591 — FEE-AWARE MIN LOCK. Only trigger if the effective
            // exit pnl still nets a real win after fees + slippage. The
            // effective locked gain is peakPct - pullback (≈ current pnlPct);
            // require it to clear MIN_LOCKED_NET_PCT (default 6%). If not,
            // let the position continue running (hard floor / drain exit /
            // rug guards still protect the downside).
            val MIN_LOCKED_NET_PCT = 6.0
            val effectiveLockedPct = peakPct - pullback
            if (effectiveLockedPct < MIN_LOCKED_NET_PCT) return null

            "trail_stop_peak${peakPct.toInt()}_pull${pullback.toInt()}"
        } catch (_: Throwable) { null }
    }

    // ════════════════════════════════════════════════════════════════════
    // 2. SCALE-OUT LADDER
    //    Returns a Pair<fractionToSell, reason> to indicate a partial
    //    exit. Targets: 33% at TP/3, 33% at TP*0.66, 34% at TP.
    //    Uses Position.partialSoldPct to remember which rung fired.
    // ════════════════════════════════════════════════════════════════════
    data class ScaleOutSignal(val fraction: Double, val reason: String)

    fun checkScaleOut(ts: TokenState, takeProfitPct: Double): ScaleOutSignal? {
        return try {
            val pos = ts.position
            if (!pos.isOpen || pos.entryPrice <= 0 || ts.lastPrice <= 0) return null
            if (takeProfitPct <= 0) return null

            val pnlPct = (ts.lastPrice / pos.entryPrice - 1.0) * 100.0
            val already = pos.partialSoldPct
            val tp1 = takeProfitPct / 3.0
            val tp2 = takeProfitPct * 0.66

            when {
                pnlPct >= tp2 && already < 0.66 ->
                    ScaleOutSignal(fraction = 0.50, reason = "scale_out_tp2_${pnlPct.toInt()}pct")
                pnlPct >= tp1 && already < 0.33 ->
                    ScaleOutSignal(fraction = 0.33, reason = "scale_out_tp1_${pnlPct.toInt()}pct")
                else -> null
            }
        } catch (_: Throwable) { null }
    }

    // ════════════════════════════════════════════════════════════════════
    // 3. DRAIN-EXIT
    //    If liquidity is draining while we hold, bail before the dump.
    //    Already-existing LiquidityDepthAI signals are used; we just act
    //    on them for OPEN positions (previously only used as entry-skip).
    // ════════════════════════════════════════════════════════════════════
    fun checkDrainExit(ts: TokenState): String? {
        return try {
            val pos = ts.position
            if (!pos.isOpen) return null
            val sig = LiquidityDepthAI.getSignal(ts.mint, ts.symbol, isOpenPosition = true)
            val collapsing = sig.signal in listOf(
                LiquidityDepthAI.SignalType.LIQUIDITY_COLLAPSE,
                LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING
            )
            if (!collapsing) return null

            // Require some age so we don't exit on the first noisy tick.
            val ageSec = (System.currentTimeMillis() - pos.entryTime) / 1000L
            if (ageSec < 60) return null

            "drain_exit_${sig.signal.name.lowercase()}"
        } catch (_: Throwable) { null }
    }

    // ════════════════════════════════════════════════════════════════════
    // 3b. CATASTROPHIC GAP GUARD (V5.9.1293)
    //     Closes the -82% gap-through class. The unconditional -15% hard
    //     floor (Executor.riskCheck) only fires AFTER a tick observes price
    //     past the floor — but a rugging token gaps 0%→-80% in ONE poll
    //     interval, so no intermediate tick ever sees -15%. By the time the
    //     floor fires the damage is done. This guard fires PRE-EMPTIVELY on
    //     the liquidity-drain rug signature BEFORE price gaps, using the
    //     operator's standing drain heuristic:
    //         ≥2 hits + ( ≥40% liquidity drop over ≤60s  OR  <$800 total liq )
    //     It bypasses min-hold (a draining-liquidity rug is a true emergency)
    //     and does NOT touch the -15% floor — it is an ADDITIONAL early exit,
    //     never a loosening. Pure profit-factor recovery, zero volume cost:
    //     it only fires on tokens that are actively rugging.
    private val drainHitCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val drainHitLastMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun checkCatastrophicGapGuard(ts: TokenState): String? {
        return try {
            val pos = ts.position
            if (!pos.isOpen) return null
            val mint = ts.mint
            val now = System.currentTimeMillis()

            // Reset the per-mint hit counter if hits stopped arriving (>90s
            // gap) so an old, recovered token doesn't carry stale hits.
            val last = drainHitLastMs[mint] ?: 0L
            if (now - last > 90_000L) drainHitCounts.remove(mint)

            // ---- Heuristic inputs ----
            val liqNow = ts.lastLiquidityUsd
            // (a) absolute thin-liquidity floor: <$800 total liquidity.
            val thinLiq = liqNow > 0.0 && liqNow < 800.0
            // (b) ≥40% liquidity drop over ≤60s window. Use LiquidityDepthAI's
            //     windowed changePercent (negative = drop) and confirm the
            //     window is recent (velocity is per-minute so a 60s window
            //     change ≈ velocity). changePercent <= -40 = ≥40% drop.
            var fastDrop = false
            try {
                // analyzeTrend() carries the windowed % change (changePercent) and the
                // COLLAPSE classification. getSignal() only exposes the Trend enum, so we
                // read the trend directly for the real drop magnitude.
                val lt = LiquidityDepthAI.analyzeTrend(mint)
                val changePct = lt.changePercent            // % over window (neg=drop)
                val collapsing = lt.trend == LiquidityDepthAI.Trend.COLLAPSE
                // ≥40% drop over the window, or an outright COLLAPSE classification.
                if (changePct <= -40.0 || collapsing) fastDrop = true
            } catch (_: Throwable) { /* signal unavailable — rely on thinLiq */ }

            if (!thinLiq && !fastDrop) {
                return null
            }

            // ---- Hit accumulation: require ≥2 confirming hits ----
            val hits = (drainHitCounts[mint] ?: 0) + 1
            drainHitCounts[mint] = hits
            drainHitLastMs[mint] = now
            if (hits < 2) return null

            // Confirmed rug-in-progress: fire pre-emptively.
            drainHitCounts.remove(mint)
            drainHitLastMs.remove(mint)
            val why = when {
                thinLiq && fastDrop -> "thin<\$800+drop"
                thinLiq             -> "thin<\$800"
                else                -> "drop>=40%/60s"
            }
            "catastrophic_gap_guard_$why"
        } catch (_: Throwable) { null }
    }

    // ════════════════════════════════════════════════════════════════════
    // 4. FEE-AWARE MIN-PROFIT BAND
    //    Prevents scratches (-0.8% … +0.8%) from being exited by weak
    //    signals. If unrealized PnL is in the band AND position is
    //    younger than the idle window, block the exit. SL still wins.
    // ════════════════════════════════════════════════════════════════════
    /**
     * V5.0.6948 §BLOCKLIST_INVERTED_TO_AN_ALLOWLIST.
     *
     * V5.0.6855 left this function with zero callers and wrote down exactly why,
     * in Executor: it decided "is this a hard exit?" from a keyword BLOCKLIST —
     * stop / sl / trail / drain / rug / v8 / circuit / force — which does not
     * match the exit vocabulary riskCheck actually returns. Enumerated, that
     * vocabulary is: accelerating_loss, crosstalk_coordinated_dump, dev_dump,
     * gemini_exit_soon, gemini_immediate_exit, liquidity_collapse,
     * liquidity_drain, reflex_abort, reflex_liq_drain, stop_loss, trailing_stop,
     * velocity_dump, whale_dump. Only stop_loss, trailing_stop and the two
     * *_drain reasons hit a blocklist keyword. The other NINE — every dump and
     * rug signature the bot has — would have been deferred for the first 15
     * minutes of a position's life to save a spread. That guard was correctly
     * refused, and the note set the condition for wiring it: invert the
     * blocklist into an allowlist.
     *
     * Inverted here. The default is now "this exit proceeds": a reason must be
     * affirmatively recognised as ADVISORY before the fee band may defer it, so
     * an unrecognised or newly-added reason fails SAFE (exit allowed) instead of
     * fails SILENT (risk exit suppressed). The band itself is real — a ±0.8%
     * exit is a certain net loss against a ~1.6% live round trip — but it may
     * only ever hold back an exit that carries no risk content.
     *
     * Still deliberately called from nowhere in riskCheck, because as enumerated
     * above that path emits no advisory reason at all. It is now safe to wire
     * from an advisory exit path the day one exists, which the previous form
     * was not.
     */
    fun shouldBlockFeeBandExit(ts: TokenState, reason: String): Boolean {
        return try {
            val pos = ts.position
            if (!pos.isOpen || pos.entryPrice <= 0 || ts.lastPrice <= 0) return false
            if (!isAdvisoryExitReason6948(reason)) return false

            val pnlPct = (ts.lastPrice / pos.entryPrice - 1.0) * 100.0
            if (pnlPct < -0.8 || pnlPct > 0.8) return false

            // In-band: only block if the position is younger than the
            // idle budget (15 min). After that we accept the scratch.
            val ageMin = (System.currentTimeMillis() - pos.entryTime) / 60_000L
            ageMin < 15L
        } catch (_: Throwable) { false }
    }

    /**
     * The allowlist. An exit reason is ADVISORY only when it carries no risk
     * content — a score/conviction fade, an idle or stagnation timeout, a
     * rebalance. Anything expressing a dump, drain, rug, gap, stop, protective
     * trigger or emergency is NOT advisory and is never deferred.
     *
     * Deliberately matched on whole tokens rather than substrings: "sl" as a
     * substring matches "slippage" and "consolidation", which is how the
     * original blocklist would have misfired even on the reasons it did cover.
     */
    fun isAdvisoryExitReason6948(reason: String): Boolean {
        val r = reason.lowercase()
        if (r.isBlank()) return false
        // Hard veto first — any risk marker disqualifies, whatever else matches.
        val riskMarkers = listOf(
            "dump", "drain", "rug", "collapse", "stop", "abort", "emergency",
            "catastroph", "gap_guard", "protective", "circuit", "force",
            "accelerating_loss", "reflex", "floor", "backstop", "liquidation",
        )
        if (riskMarkers.any { r.contains(it) }) return false
        val advisoryMarkers = listOf(
            "score_decay", "conviction_fade", "signal_fade", "idle", "stagnant",
            "stagnation", "max_hold", "time_exit", "rebalance", "scratch",
        )
        return advisoryMarkers.any { r.contains(it) }
    }

    // ════════════════════════════════════════════════════════════════════
    // 5. CONFLUENCE SIZE BOOST
    //    Multiplier applied by SmartSizer when many independent layers
    //    agree. Doesn't change whether we enter — only the size.
    //    Returns a multiplier in [1.0 .. 1.3], centred at 1.0.
    // ════════════════════════════════════════════════════════════════════
    fun confluenceMultiplier(
        quality: String?,
        source: String?,
        entryAiRisk: String?,
        momentumBuilding: Boolean,
    ): Double {
        return try {
            var score = 0
            if (quality?.uppercase() in setOf("A", "B", "ORBITAL")) score++
            if (source?.uppercase() in setOf("PUMP_FUN_GRADUATE", "RAYDIUM_NEW_POOL",
                    "DEX_BOOSTED", "COINGECKO_TRENDING")) score++
            if (entryAiRisk?.uppercase() == "LOW") score++
            if (momentumBuilding) score++
            when (score) {
                4 -> 1.30
                3 -> 1.15
                else -> 1.00
            }
        } catch (_: Throwable) { 1.0 }
    }

    // ════════════════════════════════════════════════════════════════════
    // 6. HOT-STREAK SIZE SCALING
    //    Tracks last-N closed trades to identify hot/cold regimes.
    //    Applied as a SmartSizer multiplier in [0.8 .. 1.2].
    // ════════════════════════════════════════════════════════════════════
    fun streakMultiplier(): Double {
        return try {
            val trades = TradeHistoryStore.getStrategySells9865().takeLast(6)
            if (trades.size < 3) return 1.0
            val recent = trades.takeLast(3)
            val wins = recent.count { it.pnlPct > 0.5 }
            val losses = recent.count { it.pnlPct < -0.5 }
            when {
                wins >= 3 -> 1.20
                losses >= 3 -> 0.80
                wins >= 2 -> 1.10
                losses >= 2 -> 0.90
                else -> 1.0
            }
        } catch (_: Throwable) { 1.0 }
    }

    // ════════════════════════════════════════════════════════════════════
    // 7. DYNAMIC TP/SL FROM COHORT (light-weight)
    //    Returns (tpPct, slPct) inferred from recent closed trades with
    //    similar tradingMode. Falls back to the static input if we don't
    //    have enough history.
    // ════════════════════════════════════════════════════════════════════
    data class DynamicTargets(val tpPct: Double, val slPct: Double, val src: String)

    fun dynamicTargets(staticTp: Double, staticSl: Double, mode: String?): DynamicTargets {
        return try {
            val history = TradeHistoryStore.getStrategySells9865().takeLast(200)
                .filter { it.tradingMode.equals(mode ?: "", ignoreCase = true) }
            if (history.size < 20) {
                return DynamicTargets(staticTp, staticSl, "static_fallback")
            }
            val winners = history.filter { it.pnlPct > 1.0 }.map { it.pnlPct }.sorted()
            val losers  = history.filter { it.pnlPct < -1.0 }.map { it.pnlPct }.sorted()
            if (winners.size < 5 || losers.size < 5) {
                return DynamicTargets(staticTp, staticSl, "thin_cohort")
            }
            // p75 of winners = typical-upper-win; p25 of losers = typical
            // stop-loss depth.
            val p75Win = winners[(winners.size * 3 / 4).coerceAtMost(winners.size - 1)]
            val p25Los = losers[(losers.size / 4).coerceAtMost(losers.size - 1)]
            // Clamp so absurd history can't push extremes.
            val tp = p75Win.coerceIn(staticTp * 0.5, staticTp * 2.0)
            val sl = p25Los.coerceIn(staticSl * 2.0, staticSl * 0.5) // sl is negative
            DynamicTargets(tp, sl, "cohort_n${history.size}")
        } catch (_: Throwable) {
            DynamicTargets(staticTp, staticSl, "err_fallback")
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // 8. DEAD-PRICE WATCHLIST EVICTION
    //    Tracks consecutive price=0 returns per symbol. Three strikes →
    //    caller should drop the symbol from the watchlist for 1h.
    // ════════════════════════════════════════════════════════════════════
    private val deadPriceCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val evictedUntil    = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Call on each poll with whether the price fetch succeeded. */
    fun notePriceFetch(symbol: String, gotPrice: Boolean) {
        try {
            if (gotPrice) {
                deadPriceCounts.remove(symbol)
            } else {
                val n = deadPriceCounts.getOrDefault(symbol, 0) + 1
                deadPriceCounts[symbol] = n
                if (n >= 3) {
                    evictedUntil[symbol] = System.currentTimeMillis() + 3_600_000L
                    deadPriceCounts.remove(symbol)
                }
            }
        } catch (_: Throwable) {}
    }

    fun isEvicted(symbol: String): Boolean {
        return try {
            val until = evictedUntil[symbol] ?: return false
            if (System.currentTimeMillis() < until) true
            else { evictedUntil.remove(symbol); false }
        } catch (_: Throwable) { false }
    }
}
