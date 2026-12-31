package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8030 — positive EV and net profit, always.
 *
 * Owner: "treasury scalps and all trades need to consider total cost — 3% is dumb, that just costs money ...
 * positive EV and net profit always." At a ~0.027 SOL ticket a round trip costs ~4-8% (venue fee both ways,
 * the priority/sender tip on each leg, slippage, impact in and out). Across the 152 live closes in this chat's
 * logs: 20 wins, average +13.1%, 8 of them under +5% — net losses booked as wins — and TREASURY / CASHGEN took
 * profit at 2.5-4%, profit locks armed at 3.5-4.9%, CYCLIC locked +1% / +3%, EXPRESS / SNIPER / MANIPULATED
 * sold at any green print. No exit read the measured cost.
 *
 * [costPct8030] prices the ticket's itemised trip. Mark gaps are diagnostic.
 *
 *  ENTRY uses [margin8391] to compare the selected move with the ticket's own round trip.
 *        [EDGE_MULT] remains the historical default for callers without a supplied margin.
 *  EXIT  (live, the sell door — Executor): no profit-taking exit below net break-even + [NET_BUFFER_PCT]
 *        ([exitRefusal8030]). A green position under that line keeps its stop and time limit and holds; stops,
 *        rug / liquidity / dev exits, manual, emergency and operational exits are never held.
 */
object NetEdge8030 {
    // V5.0.8197 — owner: 1.5x (was 2.0x). At the live minimum ticket (~0.027 SOL, round trip ~7.8%) 2x asked every entry
    // for a 15.6% expected move, which refused 203 of 317 FDG decisions on 5.0.8196 and capped QUALITY/BLUECHIP (20%
    // mandate) to coins already moving 15.6%/h. 1.5x still requires the move to beat the round trip by half again.
    const val EDGE_MULT = 1.5
    const val NET_BUFFER_PCT = 1.0
    const val DEFAULT_TICKET_SOL = 0.0273
    private val entryRefused = AtomicLong(0)
    private val exitHeld = AtomicLong(0)
    private val partialHeld = AtomicLong(0)
    private val giveBackReleased = AtomicLong(0)
    @Volatile private var lastCostPct = Double.NaN

    // ── pure ──

    /** Compare the expected move with the round-trip cost at the supplied margin. */
    fun entryClears8030(expectedGrossPct: Double, costPct: Double, margin: Double = EDGE_MULT): Boolean =
        expectedGrossPct.isFinite() && costPct.isFinite() && costPct >= 0.0 && margin.isFinite() && margin >= 1.0 &&
            expectedGrossPct >= margin * costPct

    fun margin8391(lane: String, sizeSol: Double, costPct: Double): Double =
        try { CostLedger7962.margin8391(lane, sizeSol, costPct) } catch (_: Throwable) { EDGE_MULT }

    /** The lowest gross gain a profit-taking exit may sell at: the round trip plus the net buffer. */
    /**
     * Pure (V5.0.8169): the cost an exit still has to clear — the round trip [roundTripPct] less the buy leg's fixed cost
     * ([fixedLegSol] on [positionSol], already paid), never under the sell leg's own fixed share, never over the round trip.
     * Unknown fixed leg or size: the round trip as before.
     */
    fun exitCostPct8169(roundTripPct: Double, fixedLegSol: Double, positionSol: Double): Double {
        if (!roundTripPct.isFinite() || !fixedLegSol.isFinite() || fixedLegSol <= 0.0 || !positionSol.isFinite() || positionSol <= 0.0) return roundTripPct
        val legPct = fixedLegSol / positionSol * 100.0
        return (roundTripPct - legPct).coerceAtLeast(minOf(legPct, roundTripPct))
    }

    fun exitFloorPct8030(costPct: Double): Double = (if (costPct.isFinite() && costPct > 0.0) costPct else 0.0) + NET_BUFFER_PCT

    /** An exit that must never be held for profit: stops, safety, operational, manual. */
    fun structural8030(reason: String): Boolean {
        val r = reason.uppercase()
        // A trailing stop or a profit lock on a green position is profit-taking, so "STOP" alone is not structural.
        return listOf("STOP_LOSS", "STRICT_SL", "CATASTROPH", "HARD_FLOOR", "BACKSTOP", "RUG", "DEV_", "DEV SOLD", "LIQUIDITY",
            "HONEYPOT", "FREEZE", "FROZEN", "MANUAL", "EMERGENCY", "KILL", "SHUTDOWN", "QUARANTINE", "ORPHAN", "RESURRECT",
            "STARTUP", "STALE_FEED", "EVICT", "DUST", "ZOMBIE", "RECONCIL", "DEAD_TOKEN", "NO_PRICE", "WALLET", "MAYHEM").any { r.contains(it) }
    }

    /** Is a green exit at [pnlPct] below the net floor (and not structural)? */
    fun profitExitHeld8030(pnlPct: Double, floorPct: Double, structural: Boolean): Boolean =
        !structural && pnlPct.isFinite() && pnlPct > 0.0 && pnlPct < floorPct

    /**
     * V5.0.8048 — a give-back exit (trail, profit lock, peak capture, drawdown) on a position whose peak already cleared
     * the net floor is protecting what is left, not taking a scalp. Holding it only waits for a worse print: 5.0.8046
     * MINERS peaked +15.8%, the trail fired at ~0% and was held; the profit-lock floor (cost+0.5, model cost) always
     * breached under this door's floor (cost+1, measured-or-model), so every lock sold at <= 0% as
     * REALIZED_LOSS_AFTER_PROFIT_SIGNAL. Pure.
     */
    fun giveBackReleased8048(reason: String, peakPct: Double, floorPct: Double): Boolean {
        if (!peakPct.isFinite() || !floorPct.isFinite() || peakPct < floorPct) return false
        val r = reason.uppercase()
        return listOf("TRAIL", "PROFIT_LOCK", "PEAK", "GIVEBACK", "GIVE_BACK", "DRAWDOWN", "BREAKEVEN", "BREAK_EVEN", "LOCK").any { r.contains(it) }
    }

    // ── live ──

    /**
     * The round trip (%) for [lane] at [sizeSol] against [liquidityUsd]: measured or modelled, the higher.
     * V5.0.8151 — the model is built from the trip's measured components (CostMeter8151: network fee per confirmed leg,
     * the tips actually set; the venue's fee for [mint]; the route's fee; the app's own fee; rent the reclaimer could
     * not take back) instead of the 7766 constants (a 1% "platform" fee and 0.000205 SOL a leg).
     */
    fun costPct8030(lane: String, sizeSol: Double, liquidityUsd: Double, mint: String = "", mcapUsd: Double = 0.0): Double {
        // A fallback or failed component read must never expose the prior mint's cost decomposition.
        tlComponents8252.remove()
        val size = if (sizeSol.isFinite() && sizeSol > 0.0) sizeSol else DEFAULT_TICKET_SOL
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val sizeUsd = if (solUsd.isFinite() && solUsd > 0.0) size * solUsd else 0.0
        // V5.0.8037 — unknown depth (0) is not 20% impact here: on 8036 that priced every curve coin at a 23.5% round
        // trip and refused 80 entries. Unobserved liquidity has its own gates (ZERO_LIQUIDITY, Field Manual "no priced
        // liquidity"); this rule charges fees, tips and slippage and the impact only of depth it can see.
        val depthKnown = liquidityUsd.isFinite() && liquidityUsd > 0.0
        if (!depthKnown) unpricedDepth8037.incrementAndGet()
        // V5.0.8337 — impact is priced on the depth a trade actually moves: an active curve's VIRTUAL reserve (30 + real
        // SOL), not its $3 of real SOL (which read as 50%/side). Fees/venue keep the real figure.
        val impactLiq8337 = FieldManual7715.depthUsdForImpact8337(mint, if (depthKnown) liquidityUsd else 0.0, solUsd)
        val components8151 = try { componentsPct8151(size, mint, if (depthKnown) liquidityUsd else 0.0, mcapUsd) } catch (_: Throwable) { Double.NaN }
        // V5.0.8418 — slippage is the REALISED fill vs quote per side once receipts measure it (the 1 % allowance until
        // then), and impact is raised to a fresh quote's own priceImpactPct (RoundTrip8418).
        val depthImpact8418 = FieldManual7715.impactRoundTripPct(if (impactLiq8337 > 0.0) sizeUsd else 0.0, impactLiq8337)
        val impact8418 = try { com.lifecyclebot.engine.RoundTrip8418.impactLive8418(mint, size, depthImpact8418) } catch (_: Throwable) { depthImpact8418 }
        val slip8418 = try { com.lifecyclebot.engine.RoundTrip8418.slipRoundTripPctLive8418() } catch (_: Throwable) { FieldManual7715.SLIPPAGE_ALLOWANCE_PCT_7715 }
        val model = if (components8151.isFinite()) components8151 + slip8418 + impact8418
        else try { FieldManual7715.roundTripCostPct7766(size, if (impactLiq8337 > 0.0) sizeUsd else 0.0, impactLiq8337) } catch (_: Throwable) { 5.0 }
        // V5.0.8418 — the mark-based trip (SOL paid vs the tape 3 s before each fill) lifts the cost only until realised
        // slippage is receipt-measured; after that its gap to the receipts is the market's move, reported, not charged.
        val receipts8418 = try { com.lifecyclebot.engine.RealisedSlip8418.receiptMeasured8418() } catch (_: Throwable) { false }
        val mark8418 = try { CostLedger7962.measuredCostPct7962(lane, size) } catch (_: Throwable) { null }
        val measured = com.lifecyclebot.engine.RoundTrip8418.markLift8418(mark8418, receipts8418)
        try { com.lifecyclebot.engine.Costs8369.noteModel8369(lane, model) } catch (_: Throwable) {}  // V5.0.8369 — model vs measured
        return maxOf(model, measured ?: 0.0).also {
            lastCostPct = it
            // V5.0.9306 — capture this quote now; repeated numeric cost reads need no formatted receipt.
            // Never reread mutable components/measurement state when the diagnostic is finally consumed.
            val components9306 = tlComponents8252.get()?.copyOf()
            val slipMeasured9306 = com.lifecyclebot.engine.RealisedSlip8418.sideMeasured8418("BUY") &&
                com.lifecyclebot.engine.RealisedSlip8418.sideMeasured8418("SELL")
            val diagnostic9306 = CostDiagnostic9306 {
                breakdown8169(lane, size, impactLiq8337, components8151.isFinite(),
                    impact8418, measured, it, components9306) +
                    com.lifecyclebot.engine.RoundTrip8418.breakdownTail8418(slip8418, impact8418, mark8418, receipts8418, slipMeasured9306)
            }
            lastBreakdown8169 = diagnostic9306
            tlBreakdown8209.set(diagnostic9306) // publish the local frame, never another thread's intervening global write
        }
    }

    @Volatile private var lastBreakdown8169 = CostDiagnostic9306 { "-" }
    @Volatile private var lastEntryBreakdown8169 = CostDiagnostic9306 { "-" }
    /** V5.0.8204 — the breakdown of the last entry cost (ticket, liquidity, impact, fees) for the refusal that used it. */
    fun lastEntryBreakdown8204(): String = lastEntryBreakdown8169.text()
    /** V5.0.8252 — the components THIS thread's quote priced; the breakdown never mixes another candidate's venue/route. */
    private val tlComponents8252 = ThreadLocal<DoubleArray>()

    /** Fixed network/tip component used by this thread's latest cost calculation, rent excluded. */
    internal fun fixedRoundTripForCurrentCost8521(): Double? = tlComponents8252.get()?.let { components ->
        if (components.size < 4) null else (2.0 * components[3]).takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * V5.0.8271 — the SELL leg's VARIABLE cost only (venue + route + app fee per side, half the slippage allowance and
     * half the depth impact), percent of [sizeSol]. [costPct8030] is an all-in round trip that already carries the fixed
     * legs and rent as a share of size; Executor passed half of it PLUS the fixed sell fee to ProfitEscalation8189, so
     * every fixed lamport was charged twice (0.030 proceeds / 0.0289 basis / 1 % / 0.000205 fixed: 0.000390 instead of
     * 0.000595, keeping an economic full take). Each component is charged once: this here, the fixed fee by the caller.
     */
    fun exitVariablePct8271(lane: String, sizeSol: Double, liquidityUsd: Double, mint: String = "", mcapUsd: Double = 0.0): Double {
        val rt = costPct8030(lane, sizeSol, liquidityUsd, mint, mcapUsd)
        val size = if (sizeSol.isFinite() && sizeSol > 0.0) sizeSol else DEFAULT_TICKET_SOL
        val comps = tlComponents8252.get()
        val fixedShare = if (comps != null && comps.size >= 5) com.lifecyclebot.engine.CostTrim8151.fixedCostSharePct8151(comps[3], comps[4], size) else 0.0
        return exitVariableFromRoundTrip8271(rt, fixedShare)
    }

    /** Pure: one leg's variable share of an all-in round trip whose fixed share of size is [fixedSharePct]. */
    fun exitVariableFromRoundTrip8271(roundTripPct: Double, fixedSharePct: Double): Double {
        if (!roundTripPct.isFinite()) return Double.NaN
        val fixed = if (fixedSharePct.isFinite() && fixedSharePct > 0.0) fixedSharePct else 0.0
        return maxOf(0.0, (roundTripPct - fixed) / 2.0)
    }

    /**
     * V5.0.8949 — Pure: [v] with [places] decimals, rounded half-up, '.' as the separator (as "%.Nf" prints in an English
     * locale) without a Formatter; a non-finite value as Kotlin prints it.
     */
    fun fixed8949(v: Double, places: Int): String =
        if (!v.isFinite()) v.toString() else plain9729(v, places, false) ?: java.math.BigDecimal.valueOf(v).setScale(places, java.math.RoundingMode.HALF_UP).toPlainString()

    /** [fixed8949] that keeps the minus of a negative that rounds to zero, as "%.Nf" prints it. */
    internal fun fixedSigned9729(v: Double, places: Int): String =
        if (!v.isFinite()) v.toString() else plain9729(v, places, true)
            ?: fixed8949(v, places).let { if (v.toRawBits() < 0L && !it.startsWith("-")) "-$it" else it }

    private val POW10_9729 = longArrayOf(1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L)

    /**
     * V5.0.9729 — [v] rounded and printed in whole-number arithmetic: a decimal conversion, a BigDecimal and three Strings per number
     * made the cost line a tenth of every lane admission's memory. Null (the caller's exact path) when the value is large, has more
     * places than the table, or stands too near a rounding tie for its binary value to decide.
     */
    private fun plain9729(v: Double, places: Int, signedZero: Boolean): String? {
        if (places !in 0..6) return null
        val pow = POW10_9729[places]
        val scaled = Math.abs(v) * pow
        if (scaled >= 1e9) return null
        val whole = scaled.toLong()
        val rest = scaled - whole
        if (Math.abs(rest - 0.5) < 1e-5) return null
        val n = if (rest > 0.5) whole + 1 else whole
        val out = StringBuilder(16)
        if (v.toRawBits() < 0L && (n != 0L || signedZero)) out.append('-')
        out.append(n / pow)
        if (places > 0) {
            out.append('.')
            val f = n % pow
            var p = pow / 10
            while (p > 1 && f < p) { out.append('0'); p /= 10 }
            out.append(f)
        }
        return out.toString()
    }

    /** V5.0.8169 — one priced round trip, per side: fees per side, the fixed leg, rent, slippage and impact halves. */
    private fun breakdown8169(lane: String, size: Double, liq: Double, componentModel: Boolean, impactRtPct: Double,
                              measured: Double?, usedPct: Double, components9306: DoubleArray?): String {
        // A component failure has no decomposition; another mint's last successful array is not evidence for this quote.
        val c = components9306 ?: doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
        val perSideFees = if (componentModel) c[0] + c[1] + c[2] else Double.NaN
        val fixedLegPct = if (componentModel && size > 0.0) c[3] / size * 100.0 else Double.NaN
        val rentPct = if (componentModel && size > 0.0) c[4] / size * 100.0 else Double.NaN
        val slipHalf = FieldManual7715.SLIPPAGE_ALLOWANCE_PCT_7715 / 2.0
        val impactHalf = if (impactRtPct.isFinite()) impactRtPct / 2.0 else 0.0
        // V5.0.8418 — the app fee is asymmetric (buy 0.5 %, sell 0): c[2] is its per-side mean, so the buy leg carries the
        // difference and the sell leg does not.
        val appShift8418 = (com.lifecyclebot.engine.CostTrim8151.BUY_APP_FEE_PCT_8418 - com.lifecyclebot.engine.CostTrim8151.SELL_APP_FEE_PCT_8418) / 2.0
        val buySide = perSideFees + appShift8418 + fixedLegPct + slipHalf + impactHalf
        val sellSide = perSideFees - appShift8418 + fixedLegPct + slipHalf + impactHalf + (if (rentPct.isFinite()) rentPct else 0.0)
        // V5.0.8949 — fixed8949, not String.format: the 23:40 CPU sample spent 756 ms of 30 s building a new Formatter and its
        // DecimalFormatSymbols for these digits on every cost computation
        fun p(v: Double) = if (v.isFinite()) fixed8949(v, 2) else "-"
        return "lane=${lane.uppercase().take(14)} size=${fixed8949(size, 4)} liq=${fixed8949(liq, 0)} " +
            "venue=${p(c[0])}+route=${p(c[1])}%/side app=buy${p(com.lifecyclebot.engine.CostTrim8151.BUY_APP_FEE_PCT_8418)}/sell${p(com.lifecyclebot.engine.CostTrim8151.SELL_APP_FEE_PCT_8418)}% fixedLeg=${fixed8949(c[3], 6)}SOL(${p(fixedLegPct)}%) rent=${p(rentPct)}% " +
            "slip=${p(slipHalf)}%/side impact=${p(impactHalf)}%/side buySide=${p(buySide)}% sellSide=${p(sellSide)}% " +
            "measured=${measured?.let { p(it) } ?: "-"} used=${p(usedPct)}%"
    }

    /**
     * V5.0.8151 — fees and fixed costs of one round trip (%), from the components each trade actually pays: the venue
     * fee (PaperVenueCost7287 for [mint]; an AMM's 0.25% when the mint is not known), the route fee (PumpPortal 0.5% on
     * a bonding curve, the aggregator otherwise), the app's fee (V5.0.8418: 0.5% on the buy, 0 on the sell, carried as its
     * per-side mean CostTrim8151.APP_FEE_PCT_PER_SIDE_8151), two measured fixed legs, and the rent share the
     * reclaimer could not take back. Slippage allowance and impact are added by [costPct8030].
     */
    private fun componentsPct8151(sizeSol: Double, mint: String, liquidityUsd: Double, mcapUsd: Double): Double {
        val venueModel8972 = if (mint.isBlank()) 0.25 else PaperVenueCost7287.venueFeePct(mint, liquidityUsd, mcapUsd)
        // V5.0.8972 — a non-pump.fun pool is charged the fee its own quote names (RealisedSlip8418.poolFeePct8972); the pump.fun
        // curve and PumpSwap keep their published schedule (creator fee by cap), which the model already prices exactly.
        val quoted8972 = if (mint.isBlank() || PaperVenueCost7287.venue(mint, liquidityUsd) != PaperVenueCost7287.Venue.AMM) null
            else try { com.lifecyclebot.engine.RealisedSlip8418.quotedPoolFeePct8972(mint) } catch (_: Throwable) { null }
        if (quoted8972 != null) venueQuoted8972.incrementAndGet() else if (mint.isNotBlank()) venueModelled8972.incrementAndGet()
        val venuePct = quoted8972 ?: venueModel8972
        // V5.0.8337 — the route fee follows the ROUTE a pump mint takes (PumpPortal), not the venue the depth classifies.
        // superseded by V5.0.8369 — "is a pump mint" is not the route: a curve buy goes Jupiter when Jupiter quotes it, and the
        // exit's first route follows the venue (Costs8369.modelRouteFeePctPerSide8369: buy route + sell route, per side).
        val routePct = com.lifecyclebot.engine.Costs8369.modelRouteFeePctPerSide8369(mint)
        val rentLoss = try { com.lifecyclebot.engine.RentReclaimer7927.rentLossRate8151() } catch (_: Throwable) { 0.0 }
        val fixedLeg = com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() / 2.0
        val rentSol = com.lifecyclebot.engine.CostTrim8151.ATA_RENT_SOL_8151 * rentLoss
        val rt = com.lifecyclebot.engine.CostTrim8151.roundTripPct8151(
            venuePct, routePct, com.lifecyclebot.engine.CostTrim8151.APP_FEE_PCT_PER_SIDE_8151, fixedLeg, rentSol, sizeSol,
        )
        val components = doubleArrayOf(venuePct, routePct, com.lifecyclebot.engine.CostTrim8151.APP_FEE_PCT_PER_SIDE_8151, fixedLeg, rentSol)
        tlComponents8252.set(components)
        if (mint.isNotBlank() && sizeSol >= DEFAULT_TICKET_SOL * 0.5) com.lifecyclebot.engine.CostMeter8151.noteRoundTrip8151(rt)
        return rt
    }

    private val measuredLifts8329 = AtomicLong(0)
    private val venueQuoted8972 = AtomicLong(0)
    private val venueModelled8972 = AtomicLong(0)
    /** V5.0.8972 brief: how many trips were priced on the quote's own pool fee vs the venue model. */
    fun venueFeeLine8972(): String = "venueFee8972[quoted=${venueQuoted8972.get()} modelled=${venueModelled8972.get()} " +
        "rule=a non-pump.fun pool is charged the pool fee its own Jupiter quote names (6 h); pump.fun curve / PumpSwap keep their schedule]"

    /**
     * V5.0.8329 §COST_TRUTH — the PRE-TRADE round trip: [costPct8030] (model, or the 8-trade measured cost) lifted to the
     * lane's measured median once 2+ live round trips exist (CostLedger7962.measuredMedianPct8329). 8326 live: MOONSHOT
     * measured 14.8 % (n=2) while entries were judged on a 3.7 % model. Exits and labels keep [costPct8030]; wins are never
     * capped — a dearer round trip only raises the move an ENTRY must clear.
     */
    // V5.0.9465 — the 8329 description above is historical. Market-mark gaps are diagnostic;
    // the existing itemized-cost authority decides whether any additional sample is chargeable.
    fun preTradeCostPct8329(lane: String, sizeSol: Double, liquidityUsd: Double, mint: String = "", mcapUsd: Double = 0.0): Double {
        val model = costPct8030(lane, sizeSol, liquidityUsd, mint, mcapUsd)
        // Match entryCost8209. A loss on another mint in the same liquidity
        // band is not a route cost of this ticket. Keep unbound research reads.
        if (mint.isNotBlank()) {
            if (activeSolCurve9459(mint)) curveOwnCost9459.incrementAndGet()
            return model
        }
        // V5.0.8823 — plus the measured loss beyond the stop on the dumps of this liquidity band (PocketLedger8610.gapCostPct8823):
        // the entry must clear what a gap costs where gaps happen, not only the fees, slippage and impact of a clean trip.
        // V5.0.8824 — except on a coin inside an armed replay fire's window: that rule's record is its own net outcome on the
        // same trigger, dumps through the stop included, so the band's average gap would be charged twice
        // (LaunchSniper8748.armedWindow8824). The band gap of a $10k launch is the very cost the replay already measured.
        // V5.0.8830 — this runs in every sizing and economics loop: the band record is looked up first and the stop is computed
        // only when a seeded band has one (lazily, and without the STOP_WIDENED telemetry stopPct8392 counts per call); the
        // replay-fire exemption is read only when there is a gap to exempt. 5.0.8823 and 8824 failed the runtime smoke on a
        // SplashActivity ANR with the app at 158-160 % of the emulator's two cores and the main thread waiting on CPU.
        val banded = try { PocketLedger8610.gapCostPct8823(lane, liquidityUsd) { FieldManual7715.stopPctQuiet8830(lane, model) } } catch (_: Throwable) { 0.0 }
        val gap = if (banded > 0.0 && gapExempt8824(mint, System.currentTimeMillis())) 0.0 else banded
        if (gap > 0.0) gapCharged8823.incrementAndGet()
        // The admission reads the lane's MEASURED round trip (owner: "use measured cost per lane"). It went through
        // RoundTrip8418.markLift8418, a stub that always returns null, so entries were judged on the 3.78 % model while live
        // trips measured 6.8-8.8 % (pipeline report). Exits and labels keep the coin's itemised trip ([costPct8030]).
        // V5.0.9459 — the coin's own venue, not the lane's average over other venues (R104): the lane's measured median is a
        // venue- and size-blind ring of the lane's live round trips (10 Dec: 0 of 64 live trades on a pump.fun curve, 35 PumpSwap,
        // 8 Raydium, bought a median 613 min after the first decision), so a coin on an active SOL pump.fun curve was charged
        // other venues' late fills (6.8-8.8 %) and the runner hunter's picks died PICK:ECONOMICS_1_5X_COST (22:18 report, 4 of
        // 6 picked coins' grab refusals). Such a coin is charged its own curve's itemised trip (fees, tips, the curve fee, the
        // receipt-measured slippage and the impact on its virtual reserves) plus the band gap.
        if (activeSolCurve9459(mint)) { curveOwnCost9459.incrementAndGet(); return model + gap }
        // superseded by V5.0.9465 — val measured = (try { CostLedger7962.measuredMedianPct8329(lane, 2) } catch (_: Throwable) { null }) ?: return model + gap
        // The lane ring compares fills with older market marks: it includes market movement, not just paid cost.
        // Respect the existing 8418 cost owner here too. Current route/venue/size/depth/receipt costs above still bind.
        val mark9465 = try { CostLedger7962.measuredMedianPct8329(lane, 2) } catch (_: Throwable) { null }
        val measured = com.lifecyclebot.engine.RoundTrip8418.markLift8418(mark9465,
            try { com.lifecyclebot.engine.RealisedSlip8418.receiptMeasured8418() } catch (_: Throwable) { false }) ?: return model + gap
        if (measured > model) {
            measuredLifts8329.incrementAndGet()
            try { PipelineHealthCollector.labelInc("COST_TRUTH_MEASURED_LIFTS_MODEL_8329_${lane.uppercase().take(16)}") } catch (_: Throwable) {}
        }
        return maxOf(model, measured) + gap
    }

    private val gapCharged8823 = AtomicLong(0)
    private val curveOwnCost9459 = AtomicLong(0)

    /** V5.0.9459 — a coin on an active, SOL-quoted pump.fun curve (keyed, not graduated): its trip is its own curve's. */
    internal fun activeSolCurve9459(mint: String): Boolean = mint.isNotBlank() && try {
        com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) != null &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) &&
            !com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint)
    } catch (_: Throwable) { false }

    fun curveOwnCostLine9459(): String = "curveOwnCost9459[n=${curveOwnCost9459.get()} rule=an active SOL pump.fun curve is charged its own " +
        "itemised trip, never the lane's venue-blind measured median]"
    private val gapExempted8824 = AtomicLong(0)

    /**
     * V5.0.9359 — the band gap [preTradeCostPct8329] adds for this coin (0 when exempt), without counting a charge: the cost
     * tests count it once (LiveRiskPolicy7807.costVerdictOnce9359).
     */
    fun gapPct9359(lane: String, liquidityUsd: Double, mint: String): Double {
        // No band charge in this mint's model, so never deduct a phantom gap.
        if (mint.isNotBlank()) return 0.0
        val model = try { costPct8030(lane, 0.0, liquidityUsd, mint, 0.0) } catch (_: Throwable) { return 0.0 }
        val banded = try { PocketLedger8610.gapCostPct8823(lane, liquidityUsd) { FieldManual7715.stopPctQuiet8830(lane, model) } } catch (_: Throwable) { 0.0 }
        return if (banded > 0.0 && gapExemptQuiet9359(mint, System.currentTimeMillis())) 0.0 else banded.coerceAtLeast(0.0)
    }

    /**
     * V5.0.9359 — the exemption without its counter. A live runner-hunter pick is exempt as a replay fire is: RunnerHunter9230
     * admits a pick on its own record net of cost (netOfCost = true), dumps through the stop included, so the band's average
     * gap would be charged twice (5.0.9352 live: runner-hunter picks sized to zero 4 times).
     */
    private fun gapExemptQuiet9359(mint: String, nowMs: Long): Boolean =
        (try { LaunchSniper8748.armedWindow8824(mint, nowMs) } catch (_: Throwable) { false }) ||
            (try { LaunchEdge9275.gapExempt9437(mint, nowMs) } catch (_: Throwable) { false }) ||   // V5.0.9437 — a launch the edge rule passes
            (try { RunnerHunter9230.earnedFire9727(mint, nowMs) } catch (_: Throwable) { false })   // V5.0.9727 — was every pick

    /** V5.0.8824 — true (and counted) when [mint] is inside an armed launch / base replay fire's evidence window. */
    internal fun gapExempt8824(mint: String, nowMs: Long): Boolean {
        val armed = gapExemptQuiet9359(mint, nowMs)   // V5.0.9359 — and a live runner-hunter pick
        if (armed) gapExempted8824.incrementAndGet()
        return armed
    }
    /** V5.0.8823 — entry costs that carried a band's gap cost, and the band ledger. */
    fun gapLine8823(): String = "charged=${gapCharged8823.get()} replayFireExempt8824=${gapExempted8824.get()} " + (try { PocketLedger8610.gapLine8823() } catch (_: Throwable) { "gap8823[-]" })

    /** Live entry uses the current margin. Keep the historical NET_EDGE_BELOW_2X_COST_8030 routing key. */
    fun entryRefusal8030(ts: TokenState, lane: String): String? {
        val assessedAt8870 = System.currentTimeMillis()
        val mandate = try { FieldManual7715.mandateFor(lane).expectedGrossPct } catch (_: Throwable) { return null }
        // V5.0.8035 — owner: "why is it buying bonk ... wouldn't this be common sense everywhere". The lane's textbook
        // move (20% for quality / bluechip) let BLUECHIP buy BONK ($300M cap) whose hour moves 1-3%. Every lane now
        // expects no more than the coin itself is actually moving: its last hour's range (or 1h change).
        // V5.0.8329 — at the lane's measured round trip once 2+ live trips exist (preTradeCostPct8329), never under the model.
        val cost = preTradeCostPct8329(lane, entryTicket8151(), liquidity8037(ts), ts.mint, ts.lastMcap)
        // V5.0.8153 — the move judged is the SELECTED strategy's own executable move when its record supports one, else the
        // mandate capped by a dense range / the 1h change; a fresh launch with only a sparse range defers for evidence
        // (bounded, coalesced per mint) instead of being refused as slow on two candles (StrategyMove8153).
        val move = executableMove8153(ts, lane, mandate, cost)
        val waitMode8870 = CandidateAdmission8136.dataWaitMode8870()
        if (!StrategyMove8153.needsDefer8153(move, cost, margin8391(lane, entryTicket8151(), cost)) && move.expectedGrossPct.isFinite())
            CandidateAdmission8136.completeDataWait8870(ts.mint, lane, waitMode8870,
                owner = CandidateAdmission8136.DataWaitOwner8870.MOVE, assessedAtMs = assessedAt8870)
        if (StrategyMove8153.needsDefer8153(move, cost, margin8391(lane, entryTicket8151(), cost)) &&
            CandidateAdmission8136.deferBudgetForLane8870(ts.mint, lane, waitMode8870, listOf(StrategyMove8153.DEFER_FEATURE_8153),
                nowMs = assessedAt8870, owner = CandidateAdmission8136.DataWaitOwner8870.MOVE)) {
            historyDeferred8153.incrementAndGet()
            // The evidence the deferral waits for is asked for now: the candle seed and a forced poll (1h change, depth).
            try { com.lifecyclebot.engine.cortex.LanePlaybook7907.requestEvidence8153(ts, listOf("shape:HISTORY_SPARSE", "chg:UNOBSERVED", "liq:REFRESH")) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("NET_EDGE_MOVE_HISTORY_DEFER_8153_${lane.uppercase().take(16)}") } catch (_: Throwable) {}
            return StrategyMove8153.DEFER_REASON_8153
        }
        val expected = move.expectedGrossPct
        if (entryClears8030(expected, cost, margin8391(lane, entryTicket8151(), cost))) return null
        entryRefused.incrementAndGet()
        // V5.0.8418 — a sparse range whose wait is spent is still not the coin's hour: the refusal says so, not "too slow".
        if (move.deferForHistory && (move.basis == "RANGE_SPARSE" || move.basis == "HISTORY_UNOBSERVED")) {
            try { PipelineHealthCollector.labelInc("${MOVE_UNOBSERVED_8418}_${lane.uppercase().take(16)}") } catch (_: Throwable) {}
            return MOVE_UNOBSERVED_8418
        }
        val slow = move.basis != "MANDATE" && move.basis != "STRATEGY" && expected < mandate
        if (slow) slowRefused8035.incrementAndGet()
        try { PipelineHealthCollector.labelInc("NET_EDGE_ENTRY_REFUSED_8030_${lane.uppercase().take(16)}") } catch (_: Throwable) {}
        return if (slow) "NET_EDGE_COIN_TOO_SLOW_8035" else "NET_EDGE_BELOW_2X_COST_8030"
    }

    /**
     * V5.0.8136 — CandidateAdmission8136: the same expected executable move [entryRefusal8030] judges, or NaN when the lane
     * has no mandate. V5.0.8153 — of [setup] (the strategy the admission selected), at [costPct]; NaN while a fresh launch's
     * sparse history defers the move (the admission then defers on economics, never refuses on two candles).
     */
    fun expectedGrossFor8153(
        ts: TokenState, lane: String, setup: String?, costPct: Double, ticketSol: Double = entryTicket8151(),
    ): Double {
        val m = expectedMove8418(ts, lane, setup, costPct) ?: return Double.NaN
        return if (StrategyMove8153.needsDefer8153(m, costPct, margin8391(lane, ticketSol, costPct))) Double.NaN else m.expectedGrossPct
    }

    /**
     * V5.0.8418 — the whole move read [expectedGrossFor8153] reduces to a number (its basis says WHY a NaN is NaN: a sparse
     * history to wait for, or a falling hour that more history will not change); null when the lane has no mandate.
     */
    fun expectedMove8418(ts: TokenState, lane: String, setup: String?, costPct: Double): StrategyMove8153.Move8153? {
        val mandate = try { FieldManual7715.mandateFor(lane).expectedGrossPct } catch (_: Throwable) { return null }
        return executableMove8153(ts, lane, mandate, costPct, setup)
    }

    /** Pure (V5.0.8418): why [m] gives the admission no number at [costPct] — [MOVE_WAIT_HISTORY_8418], [MOVE_WAIT_FALLING_8418] or null. */
    fun moveWait8418(m: StrategyMove8153.Move8153?, costPct: Double, margin: Double = EDGE_MULT): String? = when {
        m == null || !StrategyMove8153.needsDefer8153(m, costPct, margin) -> null
        m.basis == "FALLING_HOUR_UNPROVEN" -> MOVE_WAIT_FALLING_8418
        else -> MOVE_WAIT_HISTORY_8418
    }
    private const val MOVE_UNOBSERVED_8418 = "NET_EDGE_MOVE_UNOBSERVED_8418"
    const val MOVE_WAIT_HISTORY_8418 = "HISTORY_SPARSE"
    const val MOVE_WAIT_FALLING_8418 = "FALLING_HOUR_UNPROVEN"

    /**
     * V5.0.9731 (R022) §A_DUST_PRINT_IS_NOT_WHERE_THE_RUN_BEGAN — BoM2DJ was read as +406,797 % off a print of an emptied pool; DqCGfY's
     * kept chart (25 Dec) has one 0.0009 SOL sale at 1.7 % of the price before it, and the next trade is back over half of it. The
     * low of [bars], leaving out a bar at 5 % or less of BOTH the bar before it and one of the three after it: nobody could
     * buy there. A coin that fell and stayed down, or climbed back over more bars, keeps its real low.
     */
    internal fun standingLow9731(bars: List<Candle>): Double {
        fun lowOf(c: Candle) = minOf(c.lowUsd.takeIf { it > 0.0 } ?: c.priceUsd, c.priceUsd)
        val sorted = if ((1 until bars.size).all { bars[it - 1].ts <= bars[it].ts }) bars else bars.sortedBy { it.ts }
        var low = Double.POSITIVE_INFINITY
        for (i in sorted.indices) {
            val at = lowOf(sorted[i])
            if (at >= low) continue
            val before = if (i > 0) sorted[i - 1].priceUsd else 0.0
            var after = 0.0
            for (k in i + 1..minOf(i + 3, sorted.lastIndex)) after = maxOf(after, sorted[k].priceUsd)
            if (before > 0.0 && after > 0.0 && at <= DUST_PRINT_SHARE_9731 * minOf(before, after)) {
                try { PipelineHealthCollector.labelInc("DUST_PRINT_NOT_THE_LOW_9731") } catch (_: Throwable) {}
                continue
            }
            low = at
        }
        return if (low.isFinite()) low else sorted.minOfOrNull { lowOf(it) } ?: Double.NaN
    }
    private const val DUST_PRINT_SHARE_9731 = 0.05

    /**
     * V5.0.9922 (R407) — the coin's last hour from its own executed trades (TradeTape8100, one venue, kept 65 min), for a coin
     * whose stored price rows are too few to be its hour. Range, high and low are the second most extreme trade price, so one
     * odd print makes none of them (as TapeStage8316.shape9727). Prices are in the coin's own quote, so the range and the
     * position are read in that one unit and never mixed with the stored USD rows. Null under the same density bar the stored
     * rows meet (StrategyMove8153.dense8153: 6 trades over 15 min): a few minutes of trades are still not the coin's hour.
     */
    class OwnHour9922(val rangePct: Double, val trades: Int, val spanMs: Long, val position: Pair<Double, Double>?)

    /** Pure: [prints] oldest first. */
    internal fun ownHour9922(prints: List<TradeTape8100.Print8128>, nowMs: Long): OwnHour9922? {
        var n = 0; var firstAt = 0L; var lastAt = 0L; var last = 0.0
        var hi = 0.0; var hi2 = 0.0; var lo = Double.MAX_VALUE; var lo2 = Double.MAX_VALUE
        for (i in prints.indices) {
            val p = prints[i]
            if (p.priceOnly || !p.priceSol.isFinite() || p.priceSol <= 0.0 || p.atMs > nowMs || nowMs - p.atMs > 3_600_000L) continue
            if (n++ == 0) firstAt = p.atMs
            lastAt = p.atMs; last = p.priceSol
            val x = p.priceSol
            if (x > hi) { hi2 = hi; hi = x } else if (x > hi2) hi2 = x
            if (x < lo) { lo2 = lo; lo = x } else if (x < lo2) lo2 = x
        }
        val span = lastAt - firstAt
        if (!StrategyMove8153.dense8153(n, span) || !(hi2 > 0.0) || lo2 == Double.MAX_VALUE || !(lo2 > 0.0)) return null
        val high = maxOf(hi2, last); val low = minOf(lo2, last)
        return OwnHour9922((high / low - 1.0) * 100.0, n, span, StrategyMove8153.hourPosition8529(low, high, last))
    }

    /** V5.0.8153 — the expected executable move of [setup] (default: the strategy the coin trades as) for this entry. */
    fun executableMove8153(ts: TokenState, lane: String, mandatePct: Double, costPct: Double, setup: String? = null): StrategyMove8153.Move8153 {
        val nowMs = System.currentTimeMillis()
        val bars = synchronized(ts.history) { ts.history.filter { !it.synthetic && nowMs - it.ts in 0L..3_600_000L } }
        val barSpanMs = if (bars.size >= 2) bars.maxOf { it.ts } - bars.minOf { it.ts } else 0L
        // V5.0.9922 (R407) — stored rows too few to be the coin's hour: its own trades are its hour when they are dense enough.
        //   31 Dec 05:12 report (5.0.9902): coins deferred on "move:HISTORY_SPARSE" with their own trades on the tape.
        val own9922 = if (StrategyMove8153.dense8153(bars.size, barSpanMs) || ts.mint.isBlank()) null
            else try { ownHour9922(TradeTape8100.prints8128(ts.mint, nowMs, 3_600_000L), nowMs) } catch (_: Throwable) { null }
        if (own9922 != null) try { PipelineHealthCollector.labelInc("MOVE_FROM_OWN_TRADES_9922") } catch (_: Throwable) {}
        val range = own9922?.rangePct ?: rangeBars8035(bars)
        val spanMs = own9922?.spanMs ?: barSpanMs
        // V5.0.8399 — the same dated hour move the setup classifier resolved (LanePlaybook7907.features: the row's reading
        // only while OBSERVED, else the tape / DexScreener pair / sweep fallback). 5.0.8398 read the raw row scalar here:
        // a stale or defaulted negative hour became FALLING_HOUR_UNPROVEN on a coin whose fresh pair reading was positive.
        val hour8399 = com.lifecyclebot.engine.cortex.LanePlaybook7907.resolvedChg1h8399(ts, nowMs)
        val h1 = StrategyMove8153.positiveHour8153(hour8399)
        // V5.0.8535 §P1-07 — the strategy this move is costed for decides whether a falling hour is adverse (EntryClock8535).
        val strategy8535 = setup ?: try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
        val age = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null }
        // V5.0.8529 — where the price sits in the hour it just moved through (StrategyMove8153.remaining8529).
        val price8529 = ts.lastPrice
        val hourPos9727 = if (own9922 != null) own9922.position else if (bars.isEmpty()) null else StrategyMove8153.hourPosition8529(
            standingLow9731(bars),
            maxOf(bars.maxOf { maxOf(it.highUsd, it.priceUsd) }, price8529.takeIf { it.isFinite() } ?: 0.0),
            price8529.takeIf { it.isFinite() && it > 0.0 } ?: bars.maxByOrNull { it.ts }!!.priceUsd)
        // V5.0.9727 — a coin that has built a base starts a new move: the run into the base is not taken off it (basedOnBars9727)
        val based9727 = own9922 == null && hourPos9727 != null && TokenBase9727.basedOnBars9727(bars, price8529, nowMs)   // V5.0.9922: own trades keep the run cut
        val pos8529 = if (based9727) null else hourPos9727
        if (based9727) try { PipelineHealthCollector.labelInc("BASE_STARTS_NEW_MOVE_9727") } catch (_: Throwable) {}
        // Freeze both numbers from this observation. The unspent target is a shadow comparison only.
        val points8529 = StrategyMove8153.expectedFromToken8153(
            mandatePct = mandatePct, rangePct = range, rangeDense = own9922 != null || StrategyMove8153.dense8153(bars.size, spanMs), h1Pct = h1,
            costPct = costPct, freshLaunch = StrategyMove8153.fresh8153(age),
            signedHourPct = hour8399, momentumEntry = StrategyMove8153.momentumEntry8535(lane, strategy8535),
            inLaunchWindow8418 = FallingHourCohort8418.inLaunchWindow8418(age),
            runupFromHourLowPct8529 = pos8529?.first, roomToHourHighPct8529 = pos8529?.second,
        )
        val read = StrategyMove8153.executableRemainder9645(points8529, pos8529)
        val m = spentCutGraded9526(ts, lane, setup, costPct, read, pos8529, nowMs)
        val effective9683 = unshadowMandateMove9683(ts.mint, lane, setup, m, nowMs)
        // The isolated 8521 setup book already uses the decision's frozen target horizon.
        // Its measured estimate must not be raised by a historical range or lane mandate.
        if (ts.mint.isNotBlank()) {
            if (moves8153.size > 4_000) moves8153.clear()
            moves8153[ts.mint] = "${effective9683.basis}:${"%.1f".format(effective9683.expectedGrossPct)}/bars${bars.size}" + (own9922?.let { "/ownTrades${it.trades}" } ?: "")
        }
        return effective9683
    }

    /** V5.0.9683 — shadow-only MANDATE_MOVE_SPENT_9526 (proof.binds == false) must not bind any live consumer of executableMove8153/expectedGrossFor8153/entryRefusal8030. */
    internal fun unshadowMandateMove9683(
        mint: String,
        lane: String,
        setup: String?,
        m: StrategyMove8153.Move8153,
        nowMs: Long = System.currentTimeMillis(),
        proofOverride9685: SpentMove9526.Proof9527? = null,
    ): StrategyMove8153.Move8153 {
        // V5.0.9698 — R151: a move priced on the coin's own hour (RANGE, H1, RANGE_SPARSE) keeps its cut. The 9526 door only ever
        // grades MANDATE cuts (SpentMove9526.cutDecides9526), so 9697's RANGE extension could never be certified: it switched the
        // coin's own remaining move off for good and costed a coin at its hour high on the whole hour it had already run.
        if (m.basis != "MANDATE" || !m.uncutGrossPct.isFinite() || m.uncutGrossPct <= m.expectedGrossPct) return m
        // V5.0.9956 (R151 amended) — owner 31 Dec on 5.0.9955 LIVE: "its not fixed dude by any means", "its interpreting that data
        //    wrong". The cut took the coin's own run off the lane's fixed mandate and called the rest its remaining move: a coin
        //    that had already run the lane's number read 0 % left and could never clear its cost. It bound only where the lane has
        //    no graded record (STANDARD) and refused, at its own start of a run still going: New_year (m53ZCH, run +609.4 %, left
        //    +0.0 %), HcweHz/ZOLO (+2964.9 %, left +1.8 %; +2242 % in the runners table), ZMASK (5cR3u3, +1700.9 %, left +1.1 %),
        //    4UcMRg (+785.9 %), DARSEY (+323.0 %), P27 (+85.6 %). A run already made is the coin's own momentum, not a used-up
        //    target. The lane's mandate is the move priced, uncut, for every lane; the cut stays on the record (spentCutGraded9526).
        //    A move priced on the coin's own hour (RANGE, H1, RANGE_SPARSE) keeps its own room to its own high, as before.
        return m.copy(expectedGrossPct = m.uncutGrossPct)
    }

    /**
     * A sparse launch and a measured move capped at the lane mandate can both carry basis MANDATE.
     * Preserve the original spent read in both cases. Continue to grade missed runners on a separate path.
     * A missing refusal record cannot turn a target into an after-cost forecast.
     */
    private fun spentCutGraded9526(ts: TokenState, lane: String, setup: String?, costPct: Double, read: StrategyMove8153.Move8153,
                                   pos: Pair<Double, Double>?, nowMs: Long): StrategyMove8153.Move8153 {
        if (pos == null || !costPct.isFinite()) return read
        return try {
            val margin = margin8391(lane, entryTicket8151(), costPct)
            val decides = SpentMoveDecision9527.cutDecides9527(read, costPct, margin, positionKnown = true)
            if (!decides) return read
            val l = lane.trim().uppercase()
            val laneGraded = LaneGrade9077.DESIGNS_9077.containsKey(l)
            val proof = if (!laneGraded) SpentMove9526.Proof9527.LANE_NOT_GRADED else
                PerCoinTruth9256.bindingState9527(SpentMove9526.DOOR_9526, ts.mint, l, nowMs, setup)
            val shadowGross = SpentMoveDecision9527.shadowGross9529(read, proof)
            SpentMove9526.note9526(ts.mint, ts.symbol, l, pos.first, pos.second, read.uncutGrossPct, read.expectedGrossPct,
                costPct, true, nowMs, PerCoinBind9520.Facts9526(ts.lastPrice, ts.lastLiquidityUsd, ts.lastMcap,
                    ts.lastPricePoolAddr.ifBlank { ts.pairAddress }, ts.lastPriceDex.ifBlank { ts.source }),
                setup9527 = setup, proof9527 = proof, margin9527 = margin,
                watchlistMs9527 = ts.addedToWatchlistAt, lastExitMs9527 = ts.lastExitTs, shadowGross9529 = shadowGross)
            if (!proof.binds) {
                try { PipelineHealthCollector.labelInc("MANDATE_SHADOW_ONLY_9529_${l.take(16)}") } catch (_: Throwable) {}
            }
            read
        } catch (_: Throwable) { read }
    }

    private val moves8153 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val historyDeferred8153 = AtomicLong(0)

    /** V5.0.8153 — AdmissionRunnerTrace8144: the basis of the last expected move judged for [mint] ("" = none). */
    fun moveBasis8153(mint: String): String = moves8153[mint].orEmpty()

    /** V5.0.8136 — the round trip [entryRefusal8030] charges this entry: the default ticket against the observed depth. */
    fun entryCostPct8136(ts: TokenState, lane: String): Double =
        costPct8030(lane, entryTicket8151(), liquidity8037(ts), ts.mint, ts.lastMcap).also {
            lastEntryBreakdown8169 = tlBreakdown8209.get() ?: CostDiagnostic9306 { "COST_BREAKDOWN_UNAVAILABLE" }
        }

    /**
     * V5.0.8869 — the round trip a lane would pay on this coin at the current entry ticket, for a forecast read before a
     * candidate exists (EdgeModel8537.quietVerdict8869). It does not move the report's last entry breakdown.
     */
    fun previewCostPct8869(ts: TokenState, lane: String): Double =
        costPct8030(lane, entryTicket8151(), liquidity8037(ts), ts.mint, ts.lastMcap)

    /** V5.0.8209 — the cost record of ONE quote: cost %, the size it priced (SOL), and its breakdown read on this thread. */
    data class EntryCost8209(val costPct: Double, val sizeSol: Double, val breakdown: String)

    /**
     * V5.0.8209 — the candidate's pre-admission cost at ITS proposed executable size. Pre-8209 every candidate was costed at
     * CostMeter8151's last sealed ticket (whatever lane or mint sealed last) and the refusal breakdown was a global last-write,
     * so EXECUTION_ECONOMICS_8136 refused or admitted on another trade's numbers. With no proposed size yet (callers without
     * a sizing read), a deterministic, capacity-bounded preview is used; the final size still re-quotes and seals.
     */
    /**
     * V5.0.8212: admission is an estimate of the eventual routable ticket, not a
     * permanently unexecutable sub-$3 request. This DOES NOT authorize an increase:
     * the FDG sizer, route share, live loss budget and exact sealed re-quote all
     * remain downstream. If one routable ticket is unaffordable, keep the
     * original requested size so it still refuses.
     */
    fun admissionQuoteSize8212(proposed: Double, tradeableSol: Double, solUsd: Double): Double {
        if (!proposed.isFinite() || proposed <= 0.0 || !tradeableSol.isFinite() ||
            tradeableSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) return proposed
        val p = try {
            com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(tradeableSol, solUsd)
        } catch (_: Throwable) { return proposed }
        val min = p.routableMinSol
        return if (!p.wouldRefuse && min.isFinite() && min > 0.0 && proposed < min &&
            min <= p.safeShareCapSol && min <= p.tradeableSol) min else proposed
    }

    /**
     * V5.0.8976 §A_CRYPTO_TICKET_THAT_CAN_CLEAR_ITS_FIXED_LEGS — owner, 24 Nov 04:09: "its meant to be sizing aware. it can lift
     * the min size to .05". The crypto desk sized 6 % of the balance times its conviction multipliers: on a 0.26 SOL wallet
     * about 0.016 SOL, where the fixed legs alone (0.000253 SOL a round trip, roundTrip8418) were ~1.6 % — while established
     * coins move ~0 % in an hour and +1.5-1.8 % in a day (§157), so no crypto trade could clear its own fees. The crypto lane's
     * minimum executable ticket is now [CRYPTO_MIN_TICKET_SOL_8976] (fixed legs ~0.5 %). It is a MINIMUM handed to the
     * canonical resolver (OrderSizeResolver6441), so it stays sizing-aware: a smaller request is lifted only when the fee-aware
     * available cash AND the lane's risk cap fund it, never when the evidence shrank the trade (6909 conviction collapse,
     * 7877 live edge) — then the trade is skipped, not taken at a size that cannot pay its fees. A larger request is honoured
     * as asked. The crypto desk's admission is costed at the ticket it will trade at (the larger of its own and this one).
     */
    const val CRYPTO_MIN_TICKET_SOL_8976 = 0.05
    fun cryptoMinTicketSol8976(crypto: Boolean): Double = if (crypto) CRYPTO_MIN_TICKET_SOL_8976 else 0.0
    internal fun cryptoLane8976(lane: String): Boolean = lane.trim().uppercase().startsWith("CRYPTO")

    fun entryCost8209(ts: TokenState, lane: String, proposedSizeSol: Double = Double.NaN): EntryCost8209 {
        val size0 = if (proposedSizeSol.isFinite() && proposedSizeSol > 0.0) proposedSizeSol else entryTicket8151()
        val size = if (cryptoLane8976(lane)) maxOf(size0, CRYPTO_MIN_TICKET_SOL_8976) else size0   // V5.0.8976
        val cost = costPct8030(lane, size, liquidity8037(ts), ts.mint, ts.lastMcap)
        val bd = (tlBreakdown8209.get()?.text() ?: "COST_BREAKDOWN_UNAVAILABLE") +
            if (proposedSizeSol.isFinite() && proposedSizeSol > 0.0) " sizeAuthority=CANDIDATE" else " sizeAuthority=PREVIEW"
        lastEntryBreakdown8169 = CostDiagnostic9306 { bd }
        return EntryCost8209(cost, size, bd)
    }
    private val tlBreakdown8209 = ThreadLocal<CostDiagnostic9306>()

    private val slowRefused8035 = AtomicLong(0)

    // ── V5.0.8054 — lane fit: scalp lanes need a coin that moves; swing lanes don't buy the top of a moonshot ──
    //
    // Owner (wallet screenshot, 5.0.8051): CASHGEN bought NEET ($53.6M cap), OTC ($4.6M) and SLOPCORE ($1.9M) — two
    // stopped out within minutes; QUALITY bought Normie at a $364K cap after a +4,576% day (now -17%). "yes!!" to:
    // stop CASHGEN buying big caps that barely move, stop QUALITY buying coins that just made a huge run.
    private val SCALP_LANES_8054 = setOf("CASHGEN", "TREASURY")
    private val SWING_LANES_8054 = setOf("QUALITY", "BLUECHIP")
    private const val SCALP_EDGE_MULT_8054 = 3.0
    private const val OVEREXTENDED_1H_PCT_8054 = 100.0
    private const val OVEREXTENDED_LAUNCH_MULT_8054 = 50.0
    private const val OVEREXTENDED_MAX_AGE_MIN_8054 = 48.0 * 60.0
    private const val LAUNCH_CAP_SOL_8054 = 28.0
    private val scalpRefused8054 = AtomicLong(0)
    private val overextendedRefused8054 = AtomicLong(0)

    /** Pure: a scalp lane needs the coin's own last-hour move (known) at 3x the round trip. */
    fun scalpMoveTooSmall8054(
        realizedPct: Double?, costPct: Double,
        admission: CandidateAdmission8136.Decision8136? = null,
    ): Boolean {
        // superseded by V5.0.8418 (buy-path review of 76565f9ca) — a supported setup's PREDICTED net (label books) replaced the
        // coin's MEASURED last-hour move here, and filled in for an unknown one. The 8054 rule is a measured fact: the coin must
        // have moved 3x the round trip. The prediction is no longer the move; the admission's quote at the candidate's own size
        // is still the cost it is judged at.
        val quoted = admission?.takeIf { it.admitted && it.costPct.isFinite() && it.costPct > 0.0 &&
            it.costSizeSol.isFinite() && it.costSizeSol > 0.0 }
        val move = realizedPct
        val cost = quoted?.costPct ?: costPct
        return move == null || !move.isFinite() || !(cost.isFinite() && cost > 0.0) ||
            move < SCALP_EDGE_MULT_8054 * cost
    }

    const val SCALP_MOVE_UNOBSERVED_8418 = "NET_EDGE_SCALP_MOVE_UNOBSERVED_8418"

    /**
     * Pure (V5.0.8418): the scalp-lane wait when the coin's own move is unobserved: [StrategyMove8153.DEFER_REASON_8153] while
     * [budgetOpen], else [SCALP_MOVE_UNOBSERVED_8418] (a named terminal). Null when the move is known ([scalpMoveTooSmall8054]
     * decides).
     * 8416: SCALP_COIN_TOO_FLAT refused 1,397 — every unknown move among them was called "flat".
     */
    fun scalpWait8418(realizedPct: Double?, admission: CandidateAdmission8136.Decision8136?, budgetOpen: () -> Boolean): String? {
        if (realizedPct != null && realizedPct.isFinite()) return null
        // superseded by V5.0.8418 (buy-path review) — the admission's own-setup prediction no longer stands in for an unobserved
        // move: the scalp test is the coin's MEASURED hour, so an unknown one waits / ends by name ([admission] is not read).
        return if (budgetOpen()) StrategyMove8153.DEFER_REASON_8153 else SCALP_MOVE_UNOBSERVED_8418
    }

    private fun scalpUnobserved8418(ts: TokenState, lane: String, realized: Double?, admission: CandidateAdmission8136.Decision8136?): String? {
        val assessedAt8870 = System.currentTimeMillis()
        val waitMode8870 = CandidateAdmission8136.dataWaitMode8870()
        if (realized != null && realized.isFinite())
            CandidateAdmission8136.completeDataWait8870(ts.mint, lane, waitMode8870,
                owner = CandidateAdmission8136.DataWaitOwner8870.MOVE, assessedAtMs = assessedAt8870)
        val why = scalpWait8418(realized, admission) {
            CandidateAdmission8136.deferBudgetForLane8870(ts.mint, lane, waitMode8870, listOf(StrategyMove8153.DEFER_FEATURE_8153),
                nowMs = assessedAt8870, owner = CandidateAdmission8136.DataWaitOwner8870.MOVE)
        } ?: return null
        if (why == StrategyMove8153.DEFER_REASON_8153) {
            try { com.lifecyclebot.engine.cortex.LanePlaybook7907.requestEvidence8153(ts, listOf("shape:HISTORY_SPARSE", "chg:UNOBSERVED")) } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("${if (why == SCALP_MOVE_UNOBSERVED_8418) why else "NET_EDGE_SCALP_MOVE_WAIT_8418"}_$lane") } catch (_: Throwable) {}
        return why
    }


    /**
     * Pure: a coin that already made its run — up 100%+ in the last hour, or a launchpad coin under 48 h old already
     * at 50x+ its launch cap (pump.fun opens at ~28 SOL; Normie $364K = ~83x).
     */
    fun overextended8054(change1hPct: Double, launchpad: Boolean, ageMin: Double?, capSol: Double): Boolean =
        (change1hPct.isFinite() && change1hPct >= OVEREXTENDED_1H_PCT_8054) ||
            (launchpad && ageMin != null && ageMin.isFinite() && ageMin <= OVEREXTENDED_MAX_AGE_MIN_8054 &&
                capSol.isFinite() && capSol >= OVEREXTENDED_LAUNCH_MULT_8054 * LAUNCH_CAP_SOL_8054)

    /** LiveEdgeGate7877 (live): the scalp-lane and swing-lane fit refusals, or null. */
    fun laneFitRefusal8054(ts: TokenState, laneRaw: String, admission: CandidateAdmission8136.Decision8136? = null): String? {
        val lane = laneRaw.trim().uppercase()
        if (lane in SCALP_LANES_8054) {
            // V5.0.8535 §P1-06 — the strategy's style decides which realised figure proves TRADABILITY (ScalpStyle8535): the
            // signed hour move for a momentum scalp, the dense hour range for a range / reclaim scalp that acts before the
            // hour turns. Entry VALUE stays the admission's forward move at the quoted cost.
            val style8535 = ScalpStyle8535.of8535(try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane) } catch (_: Throwable) { null })
            val realized = try { ScalpStyle8535.tradabilityPct8535(style8535, realizedMovePct8035(ts), denseRangePct8535(ts)) } catch (_: Throwable) { null }
            try { PipelineHealthCollector.labelInc("NET_EDGE_SCALP_STYLE_8535_${style8535.name}_$lane") } catch (_: Throwable) {}
            val cost = costPct8030(lane, entryTicket8151(), liquidity8037(ts), ts.mint, ts.lastMcap)
            scalpUnobserved8418(ts, lane, realized, admission)?.let { return it }   // V5.0.8418 — unobserved is not flat
            if (scalpMoveTooSmall8054(realized, cost, admission)) {
                scalpRefused8054.incrementAndGet()
                try { PipelineHealthCollector.labelInc("NET_EDGE_SCALP_COIN_TOO_FLAT_8054_$lane") } catch (_: Throwable) {}
                return "NET_EDGE_SCALP_COIN_TOO_FLAT_8054"
            }
        }
        if (lane in SWING_LANES_8054) {
            val launchpad = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) || ts.mint.endsWith("bonk", true) ||
                (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(ts.mint) } catch (_: Throwable) { null }) != null
            val age = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts) } catch (_: Throwable) { null }
            val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
            val capSol = try { EconomicUnitInvariant7061.usdToSol(TrustedMcap8019.mcap8019(ts), solUsd) } catch (_: Throwable) { Double.NaN }
            val hour = com.lifecyclebot.engine.cortex.LanePlaybook7907.resolvedChg1h8399(ts, System.currentTimeMillis())
            if (overextended8054(hour, launchpad, age, capSol)) {
                overextendedRefused8054.incrementAndGet()
                try { PipelineHealthCollector.labelInc("SWING_LANE_OVEREXTENDED_8054_$lane") } catch (_: Throwable) {}
                return "SWING_LANE_ALREADY_RAN_8054"
            }
        }
        return null
    }
    private val unpricedDepth8037 = AtomicLong(0)

    /** Price the candidate's expected impact from the same dated, positive
     * pair/sweep observation that CandidateAdmission8136 reads when its own
     * token scalar has not hydrated. It is COST ESTIMATION ONLY — never a
     * liquidity safety permit, an on-chain depth proof, or an entry quote.
     * A real canonical liquidity reading always takes priority.
     */
    fun pricingDepth8171(canonicalUsd: Double, datedObservedUsd: Double?): Double =
        if (canonicalUsd.isFinite() && canonicalUsd > 0.0) canonicalUsd
        else datedObservedUsd?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

    private fun liquidity8037(ts: TokenState): Double {
        val canonical = try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }
        if (canonical.isFinite() && canonical > 0.0) return canonical
        val now = System.currentTimeMillis()
        val age = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, now) ?: Double.NaN } catch (_: Throwable) { Double.NaN }
        val dated = try { SetupFeatureResolver8169.observedLiquidity8170(ts.mint, age, now) } catch (_: Throwable) { null }
        if (dated != null && dated > 0.0) try { PipelineHealthCollector.labelInc("NET_EDGE_OBSERVED_DEPTH_COST_ONLY_8171") } catch (_: Throwable) {}
        return pricingDepth8171(canonical, dated)
    }

    /** A lane target caps a measured move. Without a measurement it supplies no estimate. */
    fun expectedMove8035(mandatePct: Double, realizedPct: Double?): Double =
        if (realizedPct != null && realizedPct.isFinite() && realizedPct >= 0.0) minOf(mandatePct, realizedPct) else Double.NaN

    /** Pure: the range (%) of [prices] (the last hour's prints), or null with fewer than [minPrints]. */
    fun rangePct8035(prices: List<Double>, minPrints: Int = 6): Double? {
        val p = prices.filter { it.isFinite() && it > 0.0 }
        if (p.size < minPrints) return null
        return (p.max() / p.min() - 1.0) * 100.0
    }

    /** Same valid OHLC prints and density, without boxing and flattening every bar. */
    internal fun rangeBars8035(bars: List<Candle>): Double? {
        var count = 0
        var low = Double.POSITIVE_INFINITY
        var high = Double.NEGATIVE_INFINITY
        for (bar in bars) {
            for (field in 0..2) {
                val price = when (field) {
                    0 -> bar.priceUsd
                    1 -> bar.highUsd
                    else -> bar.lowUsd
                }
                if (!price.isFinite() || price <= 0.0) continue
                count++
                low = minOf(low, price)
                high = maxOf(high, price)
            }
        }
        return if (count >= 6) (high / low - 1.0) * 100.0 else null
    }

    /** V5.0.8535 §P1-06 — the coin's DENSE last-hour high-low range (either direction); null when sparse / unobserved. */
    private fun denseRangePct8535(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double? {
        val bars = synchronized(ts.history) { ts.history.filter { !it.synthetic && nowMs - it.ts in 0L..3_600_000L }.toList() }
        val range = rangeBars8035(bars) ?: return null
        val spanMs = if (bars.size >= 2) bars.maxOf { it.ts } - bars.minOf { it.ts } else 0L
        return if (StrategyMove8153.dense8153(bars.size, spanMs)) range else null
    }

    /** The coin's own recent move: the last hour's high-low range from its real candles, or its 1h change; null if unknown. */
    private fun realizedMovePct8035(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double? {
        val bars = synchronized(ts.history) { ts.history.filter { !it.synthetic && nowMs - it.ts in 0L..3_600_000L }.toList() }
        val range = rangeBars8035(bars)
        val spanMs = if (bars.size >= 2) bars.maxOf { it.ts } - bars.minOf { it.ts } else 0L
        val h1 = StrategyMove8153.positiveHour8153(com.lifecyclebot.engine.cortex.LanePlaybook7907.resolvedChg1h8399(ts, nowMs))   // V5.0.8399 — same dated reading
        return realizedMove8418(range, StrategyMove8153.dense8153(bars.size, spanMs), h1)
    }

    /**
     * Pure (V5.0.8418 §SPARSE_RANGE_IS_PRE_HISTORY): the coin's own last-hour move for the scalp test — the range only when it
     * is DENSE (StrategyMove8153.dense8153); a sparse range (two candles at intake) is not the hour and only counts beside a
     * measured hour change, never alone. Null = unobserved (the caller waits for history, it does not call the coin flat).
     */
    fun realizedMove8418(rangePct: Double?, rangeDense: Boolean, h1Pct: Double?): Double? {
        val range = rangePct?.takeIf { it.isFinite() && it >= 0.0 }
        val h1 = h1Pct?.takeIf { it.isFinite() && it > 0.0 }
        return when {
            range != null && rangeDense -> if (h1 != null) maxOf(range, h1) else range
            h1 != null -> if (range != null) maxOf(range, h1) else h1
            else -> null
        }
    }

    /** Executor sell door (live): true holds a green profit-taking exit that would not clear the net floor. */
    fun exitRefusal8030(ts: TokenState, reason: String, markPrice: Double, partial: Boolean): Boolean {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || !(pos.entryPrice > 0.0) || !(markPrice > 0.0)) return false
        val pnl = (markPrice / pos.entryPrice - 1.0) * 100.0
        if (!(pnl > 0.0)) return false
        // V5.0.8337 — a protective exit (ranks 1-3) is never held by the cost model.
        if (try { com.lifecyclebot.engine.ExitTruthArbiter8144.protective8144(reason) } catch (_: Throwable) { false }) return false
        // V5.0.8363 — a profit lock / give-back / trail is protective (ProfitLock8363, the one classification): never held.
        if (try { com.lifecyclebot.engine.ProfitLock8363.profitLock8363(reason) } catch (_: Throwable) { false }) return false
        // V5.0.8468 — a fast lane's own designed exit (momentum death, time exit, take-profit, ...) before promotion acts:
        // holding a fading +3 % for cost + 1 % rode it down to the stop (LaneExitContract8468).
        if (try { com.lifecyclebot.engine.LaneExitContract8468.acts8468(ts, reason) } catch (_: Throwable) { false }) return false
        // V5.0.9731 (R036) §A_BANK_PROVEN_NET_IS_NOT_JUDGED_AGAIN_ON_A_GUESS — phone, 25 Dec 21:04-21:05 (5.0.9729): Depxqk (MOONSHOT)
        // asked to bank a quarter seven times in 19 s and was refused NET_PROFIT each time; it was sent 40 s later. A runner bank
        // fires only while the lot is up on what its own sale returns net of costs (RunnerBank9499.valid, checked on this
        // request just before this door, and again before signing). This door then took a second price and a modelled cost
        // off a gain already net of both. Its quote, slice-cost and finality checks still answer for it.
        if (partial && com.lifecyclebot.engine.RunnerBank9499.bank(reason)) return false
        val structural = structural8030(reason)
        if (structural) return false
        try { OnChainDepth8038.request8038(ts) } catch (_: Throwable) {}
        // V5.0.8169 — the buy leg's fixed cost is already paid (sunk): an exit is charged the round trip less that leg. On a
        //    ~0.001 SOL remainder both legs read ~59%, so every profit exit of a small remainder was held.
        val roundTrip = costPct8030(pos.tradingMode.ifBlank { "UNKNOWN" }, pos.costSol, liquidity8037(ts), ts.mint, ts.lastMcap)
        val cost = exitCostPct8169(roundTrip, try { com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() / 2.0 } catch (_: Throwable) { Double.NaN }, pos.costSol)
        val floor = exitFloorPct8030(cost)
        if (!profitExitHeld8030(pnl, floor, structural)) return false
        val peak = if (pos.highestPrice > 0.0) (pos.highestPrice / pos.entryPrice - 1.0) * 100.0 else Double.NaN
        if (giveBackReleased8048(reason, peak, floor)) {
            giveBackReleased.incrementAndGet()
            try { PipelineHealthCollector.labelInc("NET_PROFIT_GIVEBACK_RELEASED_8048") } catch (_: Throwable) {}
            return false
        }
        if (partial) partialHeld.incrementAndGet() else exitHeld.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc(if (partial) "NET_PROFIT_PARTIAL_HELD_8030" else "NET_PROFIT_EXIT_HELD_8030")
            if (com.lifecyclebot.engine.ForensicEmitRateLimiter6356.shouldEmit("NET_PROFIT_8030", ts.mint)) {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "NET_PROFIT_EXIT_HELD_8030",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${pos.tradingMode} pnl=${"%.2f".format(pnl)} cost=${"%.2f".format(cost)} floor=${"%.2f".format(floor)} partial=$partial reason=${reason.take(50)}",
                )
            }
        } catch (_: Throwable) {}
        return true
    }

    fun statusLine(): String =
        "entryRefused=${entryRefused.get()} coinTooSlow=${slowRefused8035.get()} moveHistoryDeferred8153=${historyDeferred8153.get()} scalpTooFlat8054=${scalpRefused8054.get()} swingAlreadyRan8054=${overextendedRefused8054.get()} depthUnknown=${unpricedDepth8037.get()} profitExitsHeld=${exitHeld.get()} giveBackReleased8048=${giveBackReleased.get()} partialsHeld=${partialHeld.get()} lastCost=${if (lastCostPct.isFinite()) "%.2f".format(lastCostPct) + "%" else "-"} " +
            "rule=entry move>=${margin8391("", Double.NaN, Double.NaN)}x cost · exit only at >= cost+${NET_BUFFER_PCT}% (stops never held)" +
            " · lastCost8169=[$lastBreakdown8169] lastEntryCost8169=[$lastEntryBreakdown8169]" +
            " · cost8151 " + com.lifecyclebot.engine.CostMeter8151.statusLine8151(DEFAULT_TICKET_SOL)

    /** V5.0.8151 — the entry is costed at the last live ticket that actually sealed (TradeVerifier), else the default. */
    // Pre-size evaluations use the configured preview notional promoted only within
    // current wallet capacity. Another mint's last sealed ticket is never input.
    // V5.0.8491 — internal: V3 LiquidityExitPathAI prices its round trip at this same ticket (was a fixed \$75).
    internal fun entryTicket8151(paperMode: Boolean = com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()): Double = try {
        if (paperMode) paperTicket8399()
        else admissionQuoteSize8212(DEFAULT_TICKET_SOL,
            (com.lifecyclebot.engine.BotService.status.walletSol - LiveSpendReserveAuthority7255.RESERVE_SOL).coerceAtLeast(0.0),
            com.lifecyclebot.engine.WalletManager.lastKnownSolPrice)
    } catch (_: Throwable) { DEFAULT_TICKET_SOL }

    /** Paper previews cost at a meaningful share of the PAPER ledger, never at the live wallet's dust ticket. */
    const val PAPER_TICKET_WALLET_PCT_8399 = 5.0

    /**
     * V5.0.8399 §PAPER_COST_AT_LIVE_DUST — the admission cost preview priced every paper candidate at the LIVE wallet's
     * routable minimum (0.31 SOL wallet -> ~0.027 SOL tickets, 15–25% round trips from fixed fees + ATA rent), so paper
     * refused EXECUTION_ECONOMICS_8136 on exactly the setups it exists to learn (374 in ten minutes on 5.0.8398) and never
     * produced the closes the evidence hold needs. Paper is a live-economics mirror at wallet-percent size: 5% of the
     * paper ledger, floored at the default ticket, capped by the routable preflight's safe share when it is known.
     */
    fun paperTicket8399(
        paperWalletSol: Double = try { com.lifecyclebot.engine.BotService.status.paperWalletSol } catch (_: Throwable) { Double.NaN },
        solUsd: Double = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { Double.NaN },
    ): Double {
        if (!paperWalletSol.isFinite() || paperWalletSol <= 0.0) return DEFAULT_TICKET_SOL
        val share = (paperWalletSol * PAPER_TICKET_WALLET_PCT_8399 / 100.0).coerceAtLeast(DEFAULT_TICKET_SOL)
        val cap = try {
            if (solUsd.isFinite() && solUsd > 0.0) com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(paperWalletSol, solUsd).safeShareCapSol else Double.NaN
        } catch (_: Throwable) { Double.NaN }
        val t = if (cap.isFinite() && cap > 0.0) minOf(share, cap).coerceAtLeast(DEFAULT_TICKET_SOL) else share
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PAPER_TICKET_WALLET_PCT_8399") } catch (_: Throwable) {}
        return t
    }
}
