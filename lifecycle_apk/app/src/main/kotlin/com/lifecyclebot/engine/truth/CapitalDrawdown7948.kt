package com.lifecyclebot.engine.truth

/**
 * V5.0.7948 — ONE live drawdown number, ONE truthful capacity sentence, and
 * capital rotation when the wallet cannot fund a single routable order.
 *
 * 5.0.7947 live diag: KillSwitch printed "SIZE_DOWN_NOT_HALT_7864: DD 86%/25%"
 * while the strategy analytics printed a 0.6% max drawdown. Neither was the
 * account drawdown:
 *   - KillSwitch read a peak that only ever rose (persisted across restarts)
 *     against cash plus cost basis, so one spiky read became a permanent "86%"
 *     and, through KillSwitch.pivotReasons7876, a permanent PIVOT that refused
 *     every live lane without proof;
 *   - the analytics curve is closed-trade P&L seeded at the PAPER starting cash.
 * The basis here is the one the owner set: liquid live SOL plus the MARKED value
 * of open live positions, against the rolling-24h peak of that same equity
 * (LiveRiskPolicy7807's sizing window). Cash moved into a position is not a
 * loss; paper never enters.
 */
object CapitalDrawdown7948 {

    private const val BASIS_7948 = "live equity = liquid SOL + marked open live positions vs rolling-24h peak (paper excluded)"
    private const val PEAK_WINDOW_MS_7948 = 24L * 60L * 60_000L

    // ── pure: equity and drawdown ───────────────────────────────────────────

    /** Liquid SOL + (cost basis + unrealized) of open live positions; the open leg never goes below zero. */
    fun markedEquitySol7948(walletSol: Double, openCostBasisSol: Double, openUnrealizedSol: Double): Double {
        val w = if (walletSol.isFinite()) walletSol.coerceAtLeast(0.0) else 0.0
        val cost = if (openCostBasisSol.isFinite()) openCostBasisSol.coerceAtLeast(0.0) else 0.0
        val upnl = if (openUnrealizedSol.isFinite()) openUnrealizedSol else 0.0
        return w + (cost + upnl).coerceAtLeast(0.0)
    }

    data class Peak7948(val peakSol: Double, val atMs: Long)

    /** Rolling high-water: a new high, an expired window or a clock step back re-anchors at [equitySol]. */
    fun rollPeak7948(prior: Peak7948, equitySol: Double, nowMs: Long, windowMs: Long = PEAK_WINDOW_MS_7948): Peak7948 {
        if (!equitySol.isFinite() || equitySol <= 0.0) return prior
        val expired = !prior.peakSol.isFinite() || prior.peakSol <= 0.0 ||
            nowMs < prior.atMs || nowMs - prior.atMs > windowMs
        return if (expired || equitySol >= prior.peakSol) Peak7948(equitySol, nowMs) else prior
    }

    /** Drawdown percent of [equitySol] from the (rolled) peak, 0..100. */
    fun drawdownPct7948(prior: Peak7948, equitySol: Double, nowMs: Long, windowMs: Long = PEAK_WINDOW_MS_7948): Double {
        if (!equitySol.isFinite() || equitySol <= 0.0) return 0.0
        val p = rollPeak7948(prior, equitySol, nowMs, windowMs)
        if (p.peakSol <= 0.0) return 0.0
        return ((p.peakSol - equitySol) / p.peakSol * 100.0).coerceIn(0.0, 100.0)
    }

    // ── runtime authority (live only) ───────────────────────────────────────

    @Volatile private var peak7948 = Peak7948(0.0, 0L)

    /** KillSwitch seeds the persisted peak at init and on reset. */
    fun seed7948(peakSol: Double, atMs: Long) {
        synchronized(this) { peak7948 = Peak7948(peakSol, atMs) }
        try { PeakLedger8188.noteSeed8188(peakSol, atMs) } catch (_: Throwable) {}  // V5.0.8188 — the seeded peak keeps (or names) its event
    }

    fun currentPeak7948(): Peak7948 = peak7948

    // ── sizing drawdown: this session only ──
    // The account peak above is persisted across restarts on purpose (the kill switch must not be reset by a restart). Sizing
    // read the same peak, so losses booked by earlier builds cut every new trade to 0.35x (8483: equityPeak 0.3827 vs 0.25 SOL,
    // RISK_BUDGET_DRAWDOWN binding, every order promoted back up to the route minimum). Sizing now measures drawdown from
    // the higher of this session's starting equity and its highs since — never above the account peak, which already carries
    // the deposit / withdrawal rebases — so a loss THIS session still shrinks size and an old one does not.
    @Volatile private var sessionHighSol = 0.0

    /** Pure: drawdown % of [equitySol] from [sessionHigh] capped by the account peak [accountPeak] (0 = none). */
    fun sessionDrawdownPct(equitySol: Double, sessionHigh: Double, accountPeak: Double): Double {
        if (!equitySol.isFinite() || equitySol <= 0.0) return 0.0
        val high = maxOf(if (sessionHigh.isFinite()) sessionHigh else 0.0, equitySol)
        val ref = if (accountPeak.isFinite() && accountPeak > 0.0) minOf(accountPeak, high) else high
        if (!(ref > 0.0)) return 0.0
        return ((ref - equitySol) / ref * 100.0).coerceIn(0.0, 100.0)
    }

    /** LiveRiskPolicy7807 sizing: this session's drawdown of [equitySol] (records the session high). */
    fun sizingDrawdownPct(equitySol: Double): Double {
        if (!equitySol.isFinite() || equitySol <= 0.0) return 0.0
        val high = synchronized(this) { if (equitySol > sessionHighSol) sessionHighSol = equitySol; sessionHighSol }
        return sessionDrawdownPct(equitySol, high, peak7948.peakSol)
    }

    /** An explicitly requested clean learning/proof run starts a NEW risk comparison
     * window without deleting chain-confirmed losses or economic history. Reset
     * in-memory valuation/flow observations too, otherwise the next observation
     * compares against pre-reset equity and invents an external-flow event. */
    @Synchronized fun reanchorExplicitRun8093(equitySol: Double, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!equitySol.isFinite() || equitySol <= 0.0) return false
        peak7948 = Peak7948(equitySol, nowMs)
        sessionHighSol = equitySol
        try { PeakLedger8188.noteReanchor8188(equitySol, nowMs) } catch (_: Throwable) {}  // V5.0.8188
        pending7986 = null
        prevRev7986 = -1L
        prevEq7981 = Double.NaN
        prevReal7981 = Double.NaN
        prevUpnl7981 = Double.NaN
        prevPeakObs7990 = Double.NaN
        realCache7981 = null
        prevUpnl8136 = Double.NaN
        prevLiq8188 = Double.NaN
        prevPrin8188 = Double.NaN
        return true
    }


    // ── V5.0.7981 — money that moved in or out without a bot trade is not a drawdown ──
    //
    // The owner trades by hand in the bot's wallet and moves SOL in and out. 5.0.7976 read a
    // 93.8% drawdown (equity 0.0503 vs a 24 h peak of 0.8127) with almost no bot trades in
    // between, and every size shrank to nothing. An equity change that the bot's own realised
    // live P&L and unrealised marks do not explain is an external flow: the peak moves by the
    // same amount, so the drawdown measures the bot's trading only.

    /** Pure: the part of an equity change the bot's realised and unrealised P&L do not explain. */
    fun externalFlow7981(dEquitySol: Double, dRealisedSol: Double, dUnrealisedSol: Double): Double =
        if (!dEquitySol.isFinite()) 0.0 else dEquitySol - (if (dRealisedSol.isFinite()) dRealisedSol else 0.0) -
            (if (dUnrealisedSol.isFinite()) dUnrealisedSol else 0.0)

    /** Pure: is [flowSol] large enough to be a deposit / withdrawal / manual trade (>= 0.005 SOL and >= 3% of equity)? */
    fun isExternal7981(flowSol: Double, equitySol: Double): Boolean =
        flowSol.isFinite() && kotlin.math.abs(flowSol) >= maxOf(0.005, 0.03 * equitySol.coerceAtLeast(0.0))

    /** Pure: the peak after an external flow (never below current equity). */
    fun rebasedPeak7981(prior: Peak7948, flowSol: Double, equitySol: Double, nowMs: Long): Peak7948 {
        if (prior.peakSol <= 0.0) return Peak7948(equitySol, nowMs)
        return Peak7948(maxOf(prior.peakSol + flowSol, equitySol), prior.atMs)
    }

    // V5.0.7986 — a flow is only external if it stands for [CONFIRM_MS_7986] with no journal write
    // in between. 5.0.7985 counted 22 "external flows" in 13 minutes: the wallet moves on a bot
    // buy/sell before the position and realised P&L catch up, which read as a deposit/withdrawal.
    private const val CONFIRM_MS_7986 = 45_000L
    private class Pending7986(val eq: Double, val real: Double, val upnl: Double, val rev: Long, val atMs: Long, val liq: Double = Double.NaN, val prin: Double = Double.NaN)
    @Volatile private var pending7986: Pending7986? = null
    @Volatile private var prevRev7986 = -1L
    private val cancelled7986 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: confirm a pending flow? Only when no journal write happened and it has stood long enough. */
    fun confirmFlow7986(revAtPending: Long, revNow: Long, pendingAtMs: Long, nowMs: Long): Boolean? = when {
        revNow != revAtPending -> false
        nowMs - pendingAtMs >= CONFIRM_MS_7986 -> true
        else -> null
    }

    @Volatile private var prevEq7981 = Double.NaN
    @Volatile private var prevReal7981 = Double.NaN
    @Volatile private var prevUpnl7981 = Double.NaN
    @Volatile private var realCache7981: Pair<Long, Double>? = null
    private val externalFlows7981 = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var netExternal7981 = 0.0
    /** V5.0.8319 — confirmed inflows that did NOT rebase the peak (only outflows rebase; a deposit sets a NEW_HIGH by itself). */
    private val inflowNotRebased8319 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure (V5.0.8319): may a confirmed external [flowSol] rebase the peak? Only a withdrawal (flow < 0) does. */
    fun flowRebasesPeak8319(flowSol: Double, equitySol: Double): Boolean = isExternal7981(flowSol, equitySol) && flowSol < 0.0

    private fun realisedLiveSol7981(nowMs: Long): Double {
        realCache7981?.let { (at, v) -> if (nowMs - at in 0L..20_000L) return v }
        val v = try {
            com.lifecyclebot.engine.StrategyTelemetry.computeCleanLiveTerminalLeaderboard().sumOf { it.totalSolPnl }
        } catch (_: Throwable) { Double.NaN }
        realCache7981 = nowMs to v
        return v
    }

    /** V5.0.8223 — the bot's own live legs journaled in [fromMs, toMs]: sells' SOL in, buys' SOL out (net, + = in). */
    private fun liveLegsNetSol8223(fromMs: Long, toMs: Long): Double = try {
        com.lifecyclebot.engine.TradeHistoryStore.getRecentValidTrades(250)
            .filter { it.ts in fromMs..toMs && it.mode.equals("live", ignoreCase = true) && it.sol.isFinite() && it.sol > 0.0 }
            .sumOf { t ->
                val s = t.side.uppercase()
                when {
                    s == "SELL" || s == "PARTIAL_SELL" -> t.sol
                    s == "BUY" -> -t.sol
                    else -> 0.0
                }
            }
    } catch (_: Throwable) { 0.0 }

    /** Observes [equitySol] (moves the peak) and returns the drawdown percent. */
    fun observePct7948(equitySol: Double, nowMs: Long = System.currentTimeMillis()): Double = synchronized(this) {
        if (equitySol.isFinite() && equitySol > 0.0) {
            val real = realisedLiveSol7981(nowMs)
            val upnl = try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: 0.0 } catch (_: Throwable) { 0.0 }
            val rev = try { com.lifecyclebot.engine.TradeHistoryStore.journalRevision7343() } catch (_: Throwable) { -1L }
            val liq8188 = liquidNow8188()
            val prin8188 = try { LiveRiskPolicy7807.liveEquitySol(0.0) } catch (_: Throwable) { Double.NaN }
            val p = pending7986
            if (p != null) {
                when (confirmFlow7986(p.rev, rev, p.atMs, nowMs)) {
                    false -> { pending7986 = null; cancelled7986.incrementAndGet() }
                    true -> {
                        pending7986 = null
                        val residual8188 = if (real.isFinite()) externalFlow7981(equitySol - p.eq, real - p.real, upnl - p.upnl) else 0.0
                        // V5.0.8188 — only money that moved through the wallet rebases the peak (PeakLedger8188).
                        val flow = PeakLedger8188.corroborate8188(residual8188, liq8188 - p.liq, prin8188 - p.prin, peak7948.peakSol, nowMs) { isExternal7981(it, equitySol) }
                        // V5.0.8223 — a wallet-corroborated flow the bot's own live legs explain (a sell's proceeds landing
                        // after its journal row, a buy's spend before) is settlement lag, not a deposit / withdrawal.
                        val netLegs8223 = liveLegsNetSol8223(p.atMs - PeakLedger8188.SETTLEMENT_LAG_MS_8223, nowMs)
                        if (isExternal7981(flow, equitySol) && PeakLedger8188.settlementExplains8223(flow, netLegs8223)) {
                            cancelled7986.incrementAndGet()
                            PeakLedger8188.refuseSettlement8223(residual8188, liq8188 - p.liq, netLegs8223, peak7948.peakSol, nowMs)
                        } else if (isExternal7981(flow, equitySol) && flow > 0.0) {
                            // V5.0.8319 §AN_INFLOW_NEVER_RAISES_THE_PEAK — 8316: six "deposits" (+0.1671 SOL) lifted the peak from the
                            // recorded NEW_HIGH 0.3217 to 0.4888 and read a 33% drawdown on a flat book. A sell whose proceeds the
                            // clean-close leaderboard never booked (quarantined / emergency / unjournaled) reads dRealised=0,
                            // dUpnl=-mark, so residual=+mark. A real deposit needs no rebase: equity above the peak sets a NEW_HIGH
                            // by itself. Withdrawals (flow < 0) still rebase below.
                            cancelled7986.incrementAndGet()
                            inflowNotRebased8319.incrementAndGet()
                            noteInflowSeen9730(flow, nowMs)
                            try {
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DRAWDOWN_INFLOW_NOT_REBASED_8319")
                                com.lifecyclebot.engine.ForensicLogger.lifecycle("DRAWDOWN_INFLOW_NOT_REBASED_8319", "flow=${"%.4f".format(flow)} equity=${"%.4f".format(equitySol)} peak=${"%.4f".format(peak7948.peakSol)}")
                            } catch (_: Throwable) {}
                        } else if (isExternal7981(flow, equitySol)) {
                            val before8188 = peak7948
                            peak7948 = rebasedPeak7981(peak7948, flow, equitySol, nowMs)
                            PeakLedger8188.noteRebase8188(before8188, peak7948, residual8188, flow, liq8188 - p.liq, nowMs)
                            externalFlows7981.incrementAndGet()
                            netExternal7981 += flow
                            noteExternalFlow8136(flow, nowMs)
                            try {
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (flow > 0) "DRAWDOWN_EXTERNAL_INFLOW_7981" else "DRAWDOWN_EXTERNAL_OUTFLOW_7981")
                                com.lifecyclebot.engine.ForensicLogger.lifecycle("DRAWDOWN_EXTERNAL_FLOW_7981", "flow=${"%.4f".format(flow)} equity=${"%.4f".format(equitySol)} peak=${"%.4f".format(peak7948.peakSol)}")
                            } catch (_: Throwable) {}
                        }
                    }
                    null -> {}
                }
            } else if (prevEq7981.isFinite() && real.isFinite() && prevReal7981.isFinite() && rev == prevRev7986) {
                val flow = externalFlow7981(equitySol - prevEq7981, real - prevReal7981, upnl - prevUpnl7981)
                if (isExternal7981(flow, equitySol)) pending7986 = Pending7986(prevEq7981, prevReal7981, prevUpnl7981, rev, nowMs, prevLiq8188, prevPrin8188)
            }
            prevEq7981 = equitySol; prevReal7981 = real; prevUpnl7981 = upnl; prevRev7986 = rev
            prevLiq8188 = liq8188; prevPrin8188 = prin8188
        }
        // V5.0.7990 — a new high must hold for two observations: one inflated mark set a 24 h peak of
        // 0.6266 against 0.28 equity (5.0.7989, "54.5%" drawdown shrinking every size).
        // V5.0.8130 — the 24 h peak is set from equity without unrealized GAINS: 8127's peak24h=1.0777 against
        // ~0.40 real equity came from SAC's phantom +1988% mark (DD 64%, every size cut). A sold gain is liquid SOL.
        val upnl8130 = try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: 0.0 } catch (_: Throwable) { 0.0 }
        // V5.0.8188 — and only from verified live components (no paper; no principal the wallet tracker has never seen).
        val confirmed7990 = PeakLedger8188.verifiedPeakCandidate8188(peakCandidate7990(gainFreeEquity8130(equitySol, upnl8130), prevPeakObs7990))
        if (equitySol.isFinite() && equitySol > 0.0) prevPeakObs7990 = equitySol
        // V5.0.8169 — while an unexplained equity change is pending (a deposit, or a sell's SOL credited before its
        // position closed — 5.0.8168 tradeLagCancelled7986=2 beside a 0.4541 peak no report before it had seen) the
        // peak does not rise; the change either confirms as an external flow (peak rebased) or resolves as a trade.
        val frozen8169 = pending7986 != null
        if (frozen8169 && confirmed7990.isFinite() && confirmed7990 > peak7948.peakSol) peakFrozen8169.incrementAndGet()
        val beforeRoll8188 = peak7948
        peak7948 = rollPeak7948(peak7948, com.lifecyclebot.engine.CostLanding8169.peakCandidate8169(confirmed7990, frozen8169), nowMs)
        PeakLedger8188.noteMove8188(beforeRoll8188, peak7948, nowMs)  // V5.0.8188 — a new peak is recorded with its components
        // V5.0.8136 — the drawdown is read on the SAME gain-free basis as the peak (CashEquityBook8136): an unsold gain
        // can no longer mask a real drawdown (and waive its shrink), and a one-read crash mark cannot invent one.
        drawdownPct7948(peak7948, observedDrawdownEquity8136(equitySol, upnl8130), nowMs)
    }

    // ── V5.0.8136 — gain-free drawdown basis, external-flow log, the capital split ──

    @Volatile private var prevUpnl8136 = Double.NaN
    private val flowLog8136 = java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, Double>>()

    /** Caller holds the lock: the drawdown equity of this observation; remembers this read's unrealised P&L. */
    private fun observedDrawdownEquity8136(equitySol: Double, upnlSol: Double): Double {
        val dd = CashEquityBook8136.drawdownEquitySol8136(equitySol, upnlSol, prevUpnl8136)
        if (equitySol.isFinite() && equitySol > 0.0 && upnlSol.isFinite()) prevUpnl8136 = upnlSol
        return dd
    }

    /** A confirmed deposit / withdrawal: logged with its time (daily P&L nets it) and the reward-hack high moves with it. */
    private fun noteExternalFlow8136(flowSol: Double, nowMs: Long) {
        if (!flowSol.isFinite()) return
        flowLog8136.addLast(nowMs to flowSol)
        while (flowLog8136.size > FLOWS_KEPT_9730) flowLog8136.pollFirst()
        saveFlows9730()
        try { AntiRewardHackingGuard6439.noteExternalFlow8136(flowSol) } catch (_: Throwable) {}
    }

    // ── V5.0.9730 §A_WITHDRAWAL_IS_STILL_A_WITHDRAWAL_AFTER_A_RESTART ── the confirmed flows lived in memory only. On
    // 25 Dec the 5.0.9728 report carried a withdrawal of 0.0663 SOL; the next report, the same UTC day after the update,
    // read flows +0.0000, so the day's profit and loss (the scorecard's and KillSwitch's) counted money taken out as money
    // lost. They are now saved with the peak they belong to and come back with it. Money that arrives is kept apart: 8319
    // showed a sell's late proceeds can look like a deposit, so an arrival is shown beside the day's split and is never
    // added to the profit and loss or to the peak. ──
    private const val FLOWS_KEPT_9730 = 200
    private const val INFLOWS_KEPT_9730 = 50
    const val FLOWS_KEY_9730 = "external_flows_9730"
    const val INFLOWS_KEY_9730 = "wallet_arrivals_9730"
    private val inflowsSeen9730 = java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, Double>>()

    private fun saveFlows9730() { try { PeakLedger8188.persist8188?.invoke() } catch (_: Throwable) {} }

    private fun noteInflowSeen9730(flowSol: Double, nowMs: Long) {
        if (!flowSol.isFinite()) return
        inflowsSeen9730.addLast(nowMs to flowSol)
        while (inflowsSeen9730.size > INFLOWS_KEPT_9730) inflowsSeen9730.pollFirst()
        saveFlows9730()
    }

    /** SOL seen arriving in the wallet at or after [sinceMs] that no trade explains; report only. */
    fun inflowsSeenSince9730(sinceMs: Long): Double = inflowsSeenSince9730(sinceMs, Long.MAX_VALUE)
    internal fun inflowsSeenSince9730(sinceMs: Long, throughMs: Long): Double =
        inflowsSeen9730.sumOf { if (it.first in sinceMs..throughMs) it.second else 0.0 }

    internal fun encodeFlows9730(rows: List<Pair<Long, Double>>): String = rows.joinToString(";") { "${it.first},${it.second}" }

    internal fun decodeFlows9730(s: String?, max: Int = FLOWS_KEPT_9730): List<Pair<Long, Double>> =
        s.orEmpty().split(";").mapNotNull { r ->
            val f = r.split(",")
            val at = f.getOrNull(0)?.toLongOrNull()
            val sol = f.getOrNull(1)?.toDoubleOrNull()
            if (f.size != 2 || at == null || at <= 0L || sol == null || !sol.isFinite()) null else at to sol
        }.takeLast(max)

    fun encodedFlows9730(): String = encodeFlows9730(flowLog8136.toList())
    fun encodedInflows9730(): String = encodeFlows9730(inflowsSeen9730.toList())

    /** KillSwitch init, before the peak is seeded. A flow this process already holds is never added twice. */
    fun restoreFlows9730(flows: String?, inflows: String?) = synchronized(this) {
        restoreInto9730(flowLog8136, decodeFlows9730(flows))
        restoreInto9730(inflowsSeen9730, decodeFlows9730(inflows, INFLOWS_KEPT_9730))
    }

    private fun restoreInto9730(into: java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, Double>>, saved: List<Pair<Long, Double>>) {
        val merged = (saved + into.toList()).distinct().sortedBy { it.first }
        into.clear()
        into.addAll(merged)
    }

    /** Net external flow (deposits +) confirmed at or after [sinceMs] (kept across a restart since 9730; KillSwitch's daily P&L). */
    fun flowsSince8136(sinceMs: Long): Double = flowsSince8136(sinceMs, Long.MAX_VALUE)
    internal fun flowsSince8136(sinceMs: Long, throughMs: Long): Double =
        flowLog8136.sumOf { if (it.first in sinceMs..throughMs) it.second else 0.0 }

    private fun heroUpnl8136(): Double =
        try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: 0.0 } catch (_: Throwable) { 0.0 }

    /** The live capital in its separate parts (report; CashEquity8136). */
    private fun cashEquity8136(walletSol: Double, nowMs: Long): CashEquity8136 = CashEquity8136(
        liquidSol = walletSol,
        reservedTxSol = try { LiveSpendReserveAuthority7255.RESERVE_SOL } catch (_: Throwable) { 0.0 },
        openPrincipalSol = try { LiveRiskPolicy7807.liveEquitySol(0.0) } catch (_: Throwable) { 0.0 },
        validatedUnrealisedSol = heroUpnl8136(),
        settledRealisedSol = realisedLiveSol7981(nowMs),
        netExternalFlowSol = netExternal7981,
    )

    @Volatile private var prevPeakObs7990 = Double.NaN
    @Volatile private var prevLiq8188 = Double.NaN
    @Volatile private var prevPrin8188 = Double.NaN

    /** V5.0.8188 — liquid live SOL at this observation (the wallet leg a deposit / withdrawal must show up in). */
    private fun liquidNow8188(): Double = try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { Double.NaN }
    private val peakFrozen8169 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure (V5.0.8130): marked equity less any unrealized gain (losses stay in). */
    fun gainFreeEquity8130(equitySol: Double, unrealizedSol: Double): Double =
        if (unrealizedSol.isFinite() && unrealizedSol > 0.0) equitySol - unrealizedSol else equitySol

    /** Pure. V5.0.7990 — the equity a new peak may take: the lower of this and the previous observation. */
    fun peakCandidate7990(equitySol: Double, prevEquitySol: Double): Double =
        if (prevEquitySol.isFinite()) minOf(equitySol, prevEquitySol) else equitySol

    /** Reads the drawdown percent without moving the peak (reports, preflight). */
    fun peekPct7948(equitySol: Double, nowMs: Long = System.currentTimeMillis()): Double =
        drawdownPct7948(peak7948, CashEquityBook8136.drawdownEquitySol8136(equitySol, heroUpnl8136(), prevUpnl8136), nowMs)

    /** Live marked equity: liquid SOL + canonical live cost basis + the hero's live-only unrealized. */
    fun liveMarkedEquitySol7948(walletSol: Double): Double {
        val deployed = try { LiveRiskPolicy7807.liveEquitySol(0.0) } catch (_: Throwable) { 0.0 }
        val upnl = try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: 0.0 } catch (_: Throwable) { 0.0 }
        return markedEquitySol7948(walletSol, deployed, upnl)
    }

    /** The one drawdown line every display prints, with its basis. */
    fun line7948(equitySol: Double, nowMs: Long = System.currentTimeMillis()): String {
        val p = rollPeak7948(peak7948, equitySol, nowMs)
        return "liveDD=${"%.1f".format(peekPct7948(equitySol, nowMs))}% equity=${"%.4f".format(equitySol)} " +
            "peak24h=${"%.4f".format(p.peakSol)} peakAgeMin8169=${if (p.atMs > 0L) ((nowMs - p.atMs) / 60_000L).toString() else "-"} " +
            "peakRiseFrozen8169=${peakFrozen8169.get()} pendingFlow8169=${pending7986 != null} externalFlows7981=${externalFlows7981.get()} tradeLagCancelled7986=${cancelled7986.get()} inflowNotRebased8319=${inflowNotRebased8319.get()} netExternal=${"%+.4f".format(netExternal7981)} basis=[$BASIS_7948]" +
            " ${try { CashEquityBook8136.line8136(cashEquity8136(com.lifecyclebot.engine.BotService.status.walletSol, nowMs)) } catch (_: Throwable) { "equity8136=-" }}" +
            " ${try { PeakLedger8188.line8188(peak7948, nowMs) } catch (_: Throwable) { "peakEvent8188=-" }}"
    }

    // ── pure: routable capacity sentence ────────────────────────────────────

    /**
     * The REFUSE sentence for LivePreflight7222's ROUTABLE_CAPACITY. Capacity 0
     * means liquid tradeable SOL is below one routable order: no share guard is
     * involved (the single-position rule applies at capacity 0 and 1), so the
     * only honest remedy is the shortfall to one order.
     */
    fun routableRefusalReason7948(capacity: Int, tradeableSol: Double, routableMinSol: Double): String =
        if (capacity <= 0) "tradeable ${"%.4f".format(tradeableSol)} SOL is below one routable order " +
            "${"%.5f".format(routableMinSol)} SOL (single-position rule; no share cap applies)"
        else "one routable position exceeds the share guard"

    /** SOL the wallet needs to add before one routable order can be funded (>= 0). */
    fun shortfallSol7948(walletSol: Double, reserveSol: Double, routableMinSol: Double): Double =
        (routableMinSol + reserveSol - walletSol).coerceAtLeast(0.0)

    // ── pure: capital rotation ──────────────────────────────────────────────

    data class RotationInput7948(
        val walletSol: Double,
        val reserveSol: Double,
        val routableMinSol: Double,
        val positionValueSol: Double,
        val pnlPct: Double,
        val peakGainPct: Double,
        val ageMs: Long,
        val laneMaxHoldMinutes: Int,
        /** -1 when this position's last new high is unknown. */
        val msSinceNewHigh: Long,
        val markAgeMs: Long,
        /** Partial sold, capital recovered, profit locked or house money. */
        val banked: Boolean,
        val msSinceLastRotation: Long,
    )

    /** Above this the position is green: never rotated. */
    private const val ROTATE_MAX_PNL_PCT_7948 = 1.0
    /** PeakDrawdownLock arms here; its trail owns the exit. */
    private const val ROTATE_PEAK_EXEMPT_PCT_7948 = 20.0
    private const val ROTATE_NO_NEW_HIGH_MS_7948 = 15L * 60_000L
    private const val ROTATE_MARK_MAX_AGE_MS_7948 = 120_000L
    /** One rotation at a time; the freed SOL gets a chance to buy first. */
    private const val ROTATE_COOLDOWN_MS_7948 = 5L * 60_000L
    /** Exit cost allowance when testing whether selling frees one order. */
    private const val ROTATE_EXIT_HAIRCUT_7948 = 0.95

    /**
     * A position's useful hold: its lane's reference hold, bounded to 45..90
     * minutes. Below 45 the 30-minute culls and the 60-minute labels have not
     * spoken; above 90 nothing in the 5m..60m label evidence says holding pays.
     */
    fun usefulHoldMs7948(laneMaxHoldMinutes: Int): Long =
        laneMaxHoldMinutes.coerceIn(45, 90).toLong() * 60_000L

    /**
     * Null = rotate (sell this position so its SOL funds a proven setup).
     * V5.0.7951 — the Executor passes "a candidate is waiting on capital"
     * (CapitalThroughput7951.demandWaiting7951) as [provenSetupWaiting].
     * Otherwise the first reason it is kept. [provenSetupWaiting] is evaluated
     * last, only when every cheaper condition already holds.
     */
    fun rotationBlocker7948(i: RotationInput7948, provenSetupWaiting: () -> Boolean): String? {
        val tradeable = (i.walletSol - i.reserveSol).coerceAtLeast(0.0)
        return when {
            !i.routableMinSol.isFinite() || i.routableMinSol <= 0.0 -> "NO_ROUTABLE_MIN"
            tradeable >= i.routableMinSol -> "NOT_CAPITAL_STARVED"
            !i.positionValueSol.isFinite() || i.positionValueSol <= 0.0 -> "NO_VALUE"
            tradeable + i.positionValueSol * ROTATE_EXIT_HAIRCUT_7948 < i.routableMinSol -> "WOULD_NOT_FUND_ONE_ORDER"
            i.banked -> "BANKED"
            !i.pnlPct.isFinite() || i.pnlPct > ROTATE_MAX_PNL_PCT_7948 -> "GREEN"
            i.peakGainPct >= ROTATE_PEAK_EXEMPT_PCT_7948 -> "RUNNER_LOCK_ARMED"
            i.ageMs < usefulHoldMs7948(i.laneMaxHoldMinutes) -> "WITHIN_USEFUL_HOLD"
            i.msSinceNewHigh < 0L || i.msSinceNewHigh < ROTATE_NO_NEW_HIGH_MS_7948 -> "STILL_MAKING_HIGHS"
            i.markAgeMs < 0L || i.markAgeMs > ROTATE_MARK_MAX_AGE_MS_7948 -> "STALE_MARK"
            i.msSinceLastRotation in 0L until ROTATE_COOLDOWN_MS_7948 -> "ROTATION_COOLDOWN"
            !provenSetupWaiting() -> "NO_PROVEN_SETUP"
            else -> null
        }
    }

    @Volatile private var lastRotationAtMs7948 = 0L

    fun msSinceLastRotation7948(nowMs: Long = System.currentTimeMillis()): Long =
        if (lastRotationAtMs7948 <= 0L) Long.MAX_VALUE else nowMs - lastRotationAtMs7948

    fun noteRotation7948(nowMs: Long = System.currentTimeMillis()) { lastRotationAtMs7948 = nowMs }

    /** True when at least one live lane's own evidence is PROVEN (LivePivotAuthority7876's test). */
    fun anyLiveLaneProven7948(): Boolean = try {
        LiveRiskPolicy7807.LaneRiskBudget7807.keys.any {
            LivePivotAuthority7876.laneVerdict(it) == LivePivotAuthority7876.Evidence.PROVEN
        }
    } catch (_: Throwable) { false }
}
