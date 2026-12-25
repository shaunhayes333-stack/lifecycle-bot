package com.lifecyclebot.engine

import android.content.Context

/**
 * KillSwitch — Account Protection System
 * ═══════════════════════════════════════════════════════════════════════
 * 
 * CRITICAL safety mechanisms:
 * 1. Max Daily Loss - Stop trading after X% daily loss
 * 2. Max Drawdown - Stop trading after X% drawdown from peak
 * 3. Max Consecutive Losses - Stop after N losses in a row
 * 4. Auto Shutdown - Completely halt bot when triggered
 * 
 * Without this, one bad cycle = account wiped
 */
object KillSwitch {

    private const val PREFS_NAME = "kill_switch"
    
    // Default limits
    private const val DEFAULT_MAX_DAILY_LOSS_PCT = 15.0      // Stop after 15% daily loss
    private const val DEFAULT_MAX_DRAWDOWN_PCT = 25.0        // Stop after 25% drawdown from peak
    private const val DEFAULT_MAX_CONSECUTIVE_LOSSES = 5     // Stop after 5 losses in a row
    // V5.9.495z12 — operator mandate: "200-500 trades/day minimum live when
    // learnt". Pre-fix `DEFAULT_MAX_TRADES_PER_HOUR = 10` capped live at
    // ~240/day in absolute best case and was the direct cause of the
    // observed "3 trades an hour if I'm lucky" choke in live mode. Bumped
    // to 100/hour so the bot can sustain 200–500/day with normal pacing,
    // bursts to 1000+ during volatile sessions, while the daily-loss /
    // drawdown / consecutive-loss circuit breakers still protect capital.
    private const val DEFAULT_MAX_TRADES_PER_HOUR = 100      // Rate limit (live)
    // V5.0.7993 — no hourly trade cap on live entries. 5.0.7835 wired BotConfig.maxTradesPerHour
    // (a legacy default of 10) into the live entry gate; the owner never set one, and 5.0.7991
    // stopped buying with "RATE_LIMITED: 10 trades this hour". Loss / drawdown brakes stay.
    private const val NO_HOURLY_CAP_7993 = Int.MAX_VALUE
    
    // V5.7.8: Paper mode — no limits, let it learn freely
    private const val PAPER_MAX_DAILY_LOSS_PCT = 999.0
    private const val PAPER_MAX_DRAWDOWN_PCT = 999.0
    private const val PAPER_MAX_CONSECUTIVE_LOSSES = 999
    private const val PAPER_MAX_TRADES_PER_HOUR = 999
    
    // Paper mode flag
    var isPaperMode: Boolean
        get() = RuntimeModeAuthority.isPaper()
        set(@Suppress("UNUSED_PARAMETER") value) { /* RuntimeModeAuthority owns this fact. */ }
    private var context7835: Context? = null
    private var initializedLive7835 = false
    private var config7835 = com.lifecyclebot.data.BotConfig()
    private val canonicalOutcomes7835 = mutableSetOf<String>()
    private var outcomeBaselineAt7837 = 0L

    internal fun outcomeIsCurrent7837(atMs: Long, baselineMs: Long, nowMs: Long): Boolean =
        atMs >= baselineMs && atMs <= nowMs && atMs > 0L

    /** Repair only a legacy computed latch whose own baseline was reset after
     * it fired and whose current equity has fully recovered that baseline. */
    internal fun staleBaselineLatch7837(reason: String, killedAt: Long, baselineAt: Long,
        peak: Double, daily: Double, equity: Double): Boolean =
        (reason.startsWith("MAX_DRAWDOWN:") || reason.startsWith("MAX_DAILY_LOSS:")) &&
            killedAt > 0L && baselineAt > killedAt && equity.isFinite() && equity > 0.0 &&
            peak.isFinite() && daily.isFinite() && peak > 0.0 && daily > 0.0 &&
            equity + 1e-8 >= peak && equity + 1e-8 >= daily

    /**
     * V5.0.7843 — persisted wallet peaks are account-history, not necessarily
     * trading P&L. A withdrawal, funding move, or an old larger wallet must not
     * become a synthetic 25%+ bot drawdown on the next build. One schema
     * migration starts the live risk window from the actual realised live
     * equity; canonical LIVE closes rebuild the loss/streak authority from
     * there. Hard/manual kills are not silently cleared.
     */
    internal fun shouldRebaseLiveBaseline7843(storedSchema: Int, equity: Double): Boolean =
        storedSchema < 7843 && equity.isFinite() && equity > 0.0

    /**
     * V5.0.7857 — a persisted daily-loss latch from the shared PAPER/LIVE
     * baseline is not live loss evidence. Retire only that computed latch on
     * migration and anchor the new daily window to observed LIVE equity.
     * Manual and drawdown kills remain latched.
     */
    internal fun shouldRebasePaperContaminatedDailyLatch7857(
        storedSchema: Int, reason: String, equity: Double,
    ): Boolean = storedSchema < 7857 && reason.startsWith("MAX_DAILY_LOSS:") &&
        equity.isFinite() && equity > 0.0

    /**
     * V5.0.7864 — operator doctrine "never pause trading; size down instead"
     * (FIELD_MANUAL §risk: drawdown cuts size, it does not stop the desk).
     * 5.0.7863 live proved the computed latch halting every lane
     * (KILL_SWITCH_7835 on MOONSHOT/BLUECHIP/CASHGEN/TREASURY/SHITCOIN) on a
     * "40% drawdown" while LiveRiskPolicy7807's own rolling peak read ~18%.
     * Drawdown, daily loss and loss streaks are already priced into size by
     * LiveRiskPolicy7807 (drawdownMultiplier → 0.35x floor, lane daily-loss
     * cap → 0.3x, expectancy shrink). Here they are warnings only; manual /
     * explicit kills, the hourly rate limit and missing equity stay hard.
     */
    internal fun computedLimitLatch7864(reason: String): Boolean =
        reason.startsWith("MAX_DRAWDOWN:") || reason.startsWith("MAX_DAILY_LOSS:") ||
            reason.startsWith("MAX_CONSECUTIVE_LOSSES:")

    /** V5.0.7876 — the live loss limits breached at the last entry check (empty = none). */
    @Volatile var pivotReasons7876: List<String> = emptyList()
        private set

    /** Pure: which loss limits are breached (each at its full limit). */
    internal fun limitBreaches7876(
        dailyPnlPct: Double, maxDailyLossPct: Double,
        drawdownPct: Double, maxDrawdownPct: Double,
        consecutiveLosses: Int, maxConsecutiveLosses: Int,
    ): List<String> = buildList {
        if (maxDailyLossPct > 0.0 && dailyPnlPct <= -maxDailyLossPct) add("DAILY_LOSS")
        if (maxDrawdownPct > 0.0 && drawdownPct >= maxDrawdownPct) add("DRAWDOWN")
        if (maxConsecutiveLosses > 0 && consecutiveLosses >= maxConsecutiveLosses) add("LOSS_STREAK")
    }

    /** Bounded cooldown only after confirmed economic closes, not marked-equity spikes. */
    internal fun verifiedLossCooldown8081(losses: Int, limit: Int, lastLossMs: Long, nowMs: Long, pauseMinutes: Int): Boolean =
        limit > 0 && losses >= limit && lastLossMs > 0L &&
            nowMs - lastLossMs in 0L until (pauseMinutes.coerceIn(1, 180) * 60_000L)

    fun initConfigured7835(context: Context, config: com.lifecyclebot.data.BotConfig) {
        config7835 = config
        init(context, com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(BotService.status.walletSol))
        try { RemoteKillSwitch.ensurePolling7884(config.remoteConfigUrl, config.remoteConfigPollSecs * 1000L) } catch (_: Throwable) {}
    }

    @Synchronized
    fun checkEntry7835(paper: Boolean, config: com.lifecyclebot.data.BotConfig? = null): String? {
        if (paper) return null
        if (RuntimeModeAuthority.isPaper()) return "LIVE_ENTRY_WHILE_RUNTIME_PAPER_7835"
        if (RemoteKillSwitch.isKilled) return "REMOTE_KILL_7884:${RemoteKillSwitch.killReason.take(60)}"
        if (config != null) config7835 = config
        val equity = com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(BotService.status.walletSol)
        if (!equity.isFinite() || equity <= 0.0) return "KILL_SWITCH_EQUITY_UNAVAILABLE_7835"
        if (!initializedLive7835) context7835?.let { init(it, equity) } else observePeak7948(equity)
        val now = System.currentTimeMillis()
        if (!isSameDay(dailyStartDate, now)) { dailyStartBalance = equity; dailyStartDate = now }
        if (isKilled && killReason.startsWith("MAX_CONSECUTIVE_LOSSES") &&
            now - killTime >= config7835.circuitBreakerPauseMin.coerceAtLeast(1) * 60_000L) {
            isKilled = false; killReason = ""; consecutiveLosses = 0
            context7835?.let { save(it) }
        }
        val verdict = canTrade(equity, maxDailyLossPct = config7835.maxDailyLossPct,
            maxConsecutiveLosses = config7835.circuitBreakerLosses,
            maxTradesPerHour = NO_HOURLY_CAP_7993)
        return if (verdict.first) null else "KILL_SWITCH_7835:${verdict.second}"
    }

    /** Same limits as entry, without changing the risk state during report generation. */
    @Synchronized
    fun preflight7863(): Pair<Boolean, String> {
        if (RuntimeModeAuthority.isPaper()) return true to "PAPER_MODE"
        if (!initializedLive7835) return false to "RISK_STATE_NOT_INITIALIZED"
        val equity = com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(BotService.status.walletSol)
        if (!equity.isFinite() || equity <= 0.0) return false to "EQUITY_UNAVAILABLE"
        val verdict = canTrade(equity, maxDailyLossPct = config7835.maxDailyLossPct,
            maxConsecutiveLosses = config7835.circuitBreakerLosses,
            maxTradesPerHour = NO_HOURLY_CAP_7993)
        // V5.0.7948 — the report always carries the one drawdown number and its basis.
        return verdict.first to "${verdict.second} | ${com.lifecyclebot.engine.truth.CapitalDrawdown7948.line7948(equity)}"
    }

    @Synchronized
    fun recordCanonical7835(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        if (!env.mode.equals("LIVE", true) || !env.terminal) return true
        val ctx = context7835 ?: return false
        val equity = com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(BotService.status.walletSol)
        if (!equity.isFinite() || equity <= 0.0) return false
        if (!initializedLive7835) initLive7835(ctx, equity)
        val key = env.economicEventId.ifBlank { env.tradeId }
        if (key.isBlank()) return false
        if (key in canonicalOutcomes7835) return true
        // Durable bus replay teaches learners, but is not a new loss streak or
        // an hourly trade in today's risk window. Equity checks run at entry.
        if (!outcomeIsCurrent7837(env.atMs, outcomeBaselineAt7837, System.currentTimeMillis())) {
            PipelineHealthCollector.labelInc("KILL_SWITCH_HISTORICAL_REPLAY_EXCLUDED_7837")
            return true
        }
        if (!env.realizedReturnPct.isFinite()) return false
        // Chain-verified terminal economic events alone may arm the loss-streak brake.
        val chainProven8081 = env.proofState.equals("LIVE_FINALIZED", true) ||
            env.proofState.equals("LIVE_RECONCILED", true)
        // Risk counts ALL proven economic losses. A trade excluded from Cortex
        // learning (missing exact strategy stamp, for example) still lost SOL.
        if (!chainProven8081) {
            try { PipelineHealthCollector.labelInc("KILL_SWITCH_NONCHAIN_OUTCOME_EXCLUDED_8081") } catch (_: Throwable) {}
            return true
        }
        recordTrade(ctx, env.realizedReturnPct, equity,
            maxDailyLossPct = config7835.maxDailyLossPct,
            maxConsecutiveLosses = config7835.circuitBreakerLosses,
            paperOutcome7835 = false)
        if (env.realizedReturnPct <= -2.0) lastProvenLossAt8081 = env.atMs
        else if (env.realizedReturnPct >= 0.5) lastProvenLossAt8081 = 0L
        canonicalOutcomes7835.add(key)
        save(ctx)
        return true
    }
    
    // State tracking
    private var peakBalance: Double = 0.0
    /** V5.0.7948 — when [peakBalance] was set; the peak is a rolling-24h high-water. */
    private var peakAt7948: Long = 0L

    /**
     * V5.0.7948 — the drawdown peak lives in CapitalDrawdown7948 (marked live
     * equity, rolling 24h, shared with LiveRiskPolicy7807's size multiplier);
     * KillSwitch mirrors it only to persist it.
     */
    private fun observePeak7948(equity: Double): Double {
        val dd = com.lifecyclebot.engine.truth.CapitalDrawdown7948.observePct7948(equity)
        val p = com.lifecyclebot.engine.truth.CapitalDrawdown7948.currentPeak7948()
        peakBalance = p.peakSol
        peakAt7948 = p.atMs
        return dd
    }
    private var dailyStartBalance: Double = 0.0
    private var dailyStartDate: Long = 0
    private var consecutiveLosses: Int = 0
    @Volatile private var lastProvenLossAt8081: Long = 0L
    private var tradesThisHour: Int = 0
    private var hourStart: Long = 0
    private var isKilled: Boolean = false
    private var killReason: String = ""
    private var killTime: Long = 0
    
    // Callbacks
    var onKillTriggered: ((String) -> Unit)? = null
    var onWarning: ((String) -> Unit)? = null
    
    data class KillSwitchState(
        val isKilled: Boolean,
        val killReason: String,
        val dailyPnlPct: Double,
        val drawdownPct: Double,
        val consecutiveLosses: Int,
        val tradesThisHour: Int,
        val warningLevel: WarningLevel,
    )
    
    enum class WarningLevel {
        NONE,
        CAUTION,    // 50% of limit
        WARNING,    // 75% of limit
        CRITICAL,   // 90% of limit
        KILLED,     // Limit hit
    }
    
    /**
     * Initialize with current balance
     */
    @Synchronized
    fun init(context: Context, currentBalance: Double) {
        context7835 = context.applicationContext
        if (RuntimeModeAuthority.isPaper()) return
        initLive7835(context, currentBalance)
    }

    @Synchronized
    private fun initLive7835(context: Context, currentBalance: Double) {
        if (initializedLive7835 || !currentBalance.isFinite() || currentBalance <= 0.0) return
        initializedLive7835 = true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        
        canonicalOutcomes7835.addAll(prefs.getStringSet("canonical_outcomes_7835", emptySet()).orEmpty())
        outcomeBaselineAt7837 = prefs.getLong("outcome_baseline_at_7837", System.currentTimeMillis())
        val storedSchema7843 = prefs.getInt("environment_schema", 0)
        // Load persisted state
        peakBalance = prefs.getFloat("peak_balance", currentBalance.toFloat()).toDouble()
        peakAt7948 = prefs.getLong("peak_at_7948", 0L)
        dailyStartBalance = prefs.getFloat("daily_start_balance", currentBalance.toFloat()).toDouble()
        dailyStartDate = prefs.getLong("daily_start_date", System.currentTimeMillis())
        consecutiveLosses = prefs.getInt("consecutive_losses", 0)
        lastProvenLossAt8081 = prefs.getLong("last_proven_loss_at_8081", 0L)
        isKilled = prefs.getBoolean("is_killed", false)
        killReason = prefs.getString("kill_reason", "") ?: ""
        killTime = prefs.getLong("kill_time", 0)
        if (storedSchema7843 < 7835) {
            // Prior baselines could contain PAPER cash. Preserve an explicit kill,
            // retire unattributable balances/streaks before live admission.
            peakBalance = currentBalance; dailyStartBalance = currentBalance
            dailyStartDate = System.currentTimeMillis(); consecutiveLosses = 0
        }

        // V5.0.7843 — 7842 runtime proved the persisted peak was still acting
        // as live P&L authority: wallet 0.2016 SOL was refused as a 39% drawdown
        // before a single canonical live close existed. Rebase once on schema
        // migration. A prior drawdown/daily-loss computed latch belongs to that
        // retired baseline; manual and other explicit kill reasons remain hard.
        if (shouldRebaseLiveBaseline7843(storedSchema7843, currentBalance)) {
            val priorPeak7843 = peakBalance
            val priorDaily7843 = dailyStartBalance
            val priorReason7843 = killReason
            peakBalance = currentBalance
            peakAt7948 = System.currentTimeMillis()  // V5.0.8188
            dailyStartBalance = currentBalance
            dailyStartDate = System.currentTimeMillis()
            consecutiveLosses = 0
            outcomeBaselineAt7837 = dailyStartDate
            if (isKilled && (killReason.startsWith("MAX_DRAWDOWN:") || killReason.startsWith("MAX_DAILY_LOSS:"))) {
                isKilled = false
                killReason = ""
                killTime = 0L
            }
            try {
                PipelineHealthCollector.labelInc("KILL_SWITCH_ACCOUNT_BASELINE_REBASED_7843")
                ForensicLogger.lifecycle(
                    "KILL_SWITCH_ACCOUNT_BASELINE_REBASED_7843",
                    "schema=$storedSchema7843 equity=$currentBalance priorPeak=$priorPeak7843 priorDaily=$priorDaily7843 " +
                        "priorReason=${priorReason7843.take(80)} action=retire_external_account_delta_as_trading_drawdown",
                )
            } catch (_: Throwable) {}
        }

        if (isKilled && computedLimitLatch7864(killReason)) {
            val priorReason7864 = killReason
            isKilled = false; killReason = ""; killTime = 0L
            peakBalance = currentBalance
            peakAt7948 = System.currentTimeMillis()  // V5.0.8188 — a new peak value is a new peak event, never an old time revalued
            try {
                PipelineHealthCollector.labelInc("KILL_SWITCH_COMPUTED_LATCH_RETIRED_SIZE_DOWN_7864")
                ForensicLogger.lifecycle(
                    "KILL_SWITCH_COMPUTED_LATCH_RETIRED_SIZE_DOWN_7864",
                    "schema=$storedSchema7843 equity=$currentBalance priorReason=${priorReason7864.take(80)} " +
                        "action=size_down_via_LiveRiskPolicy7807_not_halt",
                )
            } catch (_: Throwable) {}
        }

        if (shouldRebasePaperContaminatedDailyLatch7857(storedSchema7843, killReason, currentBalance)) {
            val priorDaily7857 = dailyStartBalance
            val priorReason7857 = killReason
            dailyStartBalance = currentBalance
            dailyStartDate = System.currentTimeMillis()
            outcomeBaselineAt7837 = dailyStartDate
            isKilled = false
            killReason = ""
            killTime = 0L
            try {
                PipelineHealthCollector.labelInc("KILL_SWITCH_PAPER_DAILY_LATCH_REBASED_7857")
                ForensicLogger.lifecycle(
                    "KILL_SWITCH_PAPER_DAILY_LATCH_REBASED_7857",
                    "schema=$storedSchema7843 liveEquity=$currentBalance priorDaily=$priorDaily7857 " +
                        "priorReason=${priorReason7857.take(80)} action=rebase_daily_loss_to_live_equity",
                )
            } catch (_: Throwable) {}
        }
        
        if (storedSchema7843 < 7837 && isKilled &&
            staleBaselineLatch7837(killReason, killTime, dailyStartDate, peakBalance, dailyStartBalance, currentBalance)) {
            PipelineHealthCollector.labelInc("KILL_SWITCH_STALE_BASELINE_LATCH_REPAIRED_7837")
            ErrorLogger.info("KillSwitch", "Retired legacy latch against a replaced baseline: $killReason")
            isKilled = false; killReason = ""; killTime = 0L
        }

        // V5.0.7948 — the drawdown basis changed from cash + cost basis against a
        // peak that never fell to MARKED live equity against a rolling-24h peak
        // (5.0.7947: "DD 86%/25%" beside a 0.6% strategy DD). A baseline recorded
        // on the old basis is not comparable, so the window restarts here.
        // V5.0.7981 — the stored peak predates external-flow rebasing: owner deposits,
        // withdrawals and manual trades inflated it (5.0.7976: 0.8127 peak vs 0.0503 equity,
        // "93.8%" with almost no bot trades). Restart the window once on the new basis.
        // V5.0.7990 — once more: a one-tick mark spike set the stored peak (see CapitalDrawdown7948).
        // V5.0.7992 — and again: phantom live rows had set the peak (LiveRiskPolicy7807.walletHolds7992).
        if (storedSchema7843 < 7992) {
            peakBalance = currentBalance
            peakAt7948 = System.currentTimeMillis()
            dailyStartBalance = currentBalance
            dailyStartDate = peakAt7948
            try { PipelineHealthCollector.labelInc("KILL_SWITCH_MARKED_EQUITY_BASELINE_7948") } catch (_: Throwable) {}
        }
        // V5.0.8130 — peaks saved before 8130 could carry an unsold (SAC: phantom) mark's gain; re-anchor once.
        if (!prefs.getBoolean("peak_gain_free_8130", false)) {
            // V5.0.8136 — the re-anchor itself is gain-free: [currentBalance] is MARKED equity and may carry the very
            // phantom gain this block retires.
            peakBalance = com.lifecyclebot.engine.truth.CapitalDrawdown7948.gainFreeEquity8130(currentBalance, heroUpnl8136())
            peakAt7948 = System.currentTimeMillis()
            prefs.edit().putBoolean("peak_gain_free_8130", true).apply()
            try { PipelineHealthCollector.labelInc("KILL_SWITCH_PEAK_REANCHORED_8130") } catch (_: Throwable) {}
        }
        // V5.0.8188 — the peak's recorded event and rebases come back with it (PeakLedger8188); never revalued here.
        com.lifecyclebot.engine.truth.PeakLedger8188.restore8188(prefs.getString(com.lifecyclebot.engine.truth.PeakLedger8188.EVENT_KEY_8188, null), prefs.getString(com.lifecyclebot.engine.truth.PeakLedger8188.REBASES_KEY_8188, null), prefs.getString(com.lifecyclebot.engine.truth.PeakLedger8188.RECONCILED_KEY_8188, null))
        // V5.0.9730 — the day's withdrawals come back too, before anything can save an empty list over them.
        com.lifecyclebot.engine.truth.CapitalDrawdown7948.restoreFlows9730(prefs.getString(com.lifecyclebot.engine.truth.CapitalDrawdown7948.FLOWS_KEY_9730, null), prefs.getString(com.lifecyclebot.engine.truth.CapitalDrawdown7948.INFLOWS_KEY_9730, null))
        com.lifecyclebot.engine.truth.PeakLedger8188.persist8188 = { persistPeak8188(context.applicationContext) }
        com.lifecyclebot.engine.truth.CapitalDrawdown7948.seed7948(peakBalance, peakAt7948)
        // V5.0.8188 — a legacy peak (no recorded components) is RECONCILED against independent witnesses, not reset.
        reconcileLegacyPeak8188(prefs, currentBalance)
        observePeak7948(currentBalance)
        
        // Reset daily tracking if new day
        val now = System.currentTimeMillis()
        if (!isSameDay(dailyStartDate, now)) {
            dailyStartBalance = currentBalance
            dailyStartDate = now
            // Don't auto-reset kill switch - require manual reset
        }
        
        // Reset hourly tracking
        if (!isSameHour(hourStart, now)) {
            tradesThisHour = 0
            hourStart = now
        }
        
        save(context)
        
        ErrorLogger.info("KillSwitch", "Initialized: peak=$${peakBalance.toInt()} daily=$${dailyStartBalance.toInt()} losses=$consecutiveLosses killed=$isKilled")
    }
    
    /**
     * Record a trade result
     * @return true if trading should continue, false if killed
     */
    @Synchronized
    fun recordTrade(
        context: Context,
        pnlPct: Double,
        currentBalance: Double,
        maxDailyLossPct: Double = DEFAULT_MAX_DAILY_LOSS_PCT,
        maxDrawdownPct: Double = DEFAULT_MAX_DRAWDOWN_PCT,
        maxConsecutiveLosses: Int = DEFAULT_MAX_CONSECUTIVE_LOSSES,
        paperOutcome7835: Boolean = isPaperMode,
    ): Boolean {
        
        // V5.7.8: Paper mode — never kill, always continue
        if (paperOutcome7835) {
            return true
        }
        
        if (isKilled) {
            ErrorLogger.warn("KillSwitch", "Already killed: $killReason")
            return false
        }
        
        val now = System.currentTimeMillis()
        
        // Update peak balance (V5.0.7948: rolling-24h marked-equity authority)
        observePeak7948(currentBalance)
        
        // Track trades per hour
        if (!isSameHour(hourStart, now)) {
            tradesThisHour = 0
            hourStart = now
        }
        tradesThisHour++
        
        // Track consecutive losses
        // V5.9.729 — asymmetric scratch band: only real losses count.
        // Fee-drag scratches (-2% < pnl < +0.5%) don't bump the streak,
        // wins reset it to zero. Previously every -0.04 SOL stale-price
        // rug-escape was incrementing the "20 consec losses" badge,
        // freaking the operator out and (more importantly) tripping
        // the consec-loss kill switch on what was actually fee noise.
        when {
            pnlPct <= -2.0 -> consecutiveLosses++
            pnlPct >= 0.5  -> consecutiveLosses = 0
            else           -> { /* scratch — streak unchanged */ }
        }
        
        // Reset daily if new day
        if (!isSameDay(dailyStartDate, now)) {
            dailyStartBalance = currentBalance
            dailyStartDate = now
        }
        
        // ════════════════════════════════════════════════════════════════
        // CHECK KILL CONDITIONS
        // ════════════════════════════════════════════════════════════════
        
        // 1. Max Daily Loss
        val dailyPnlPct = if (dailyStartBalance > 0) {
            dailyPnlPct8136(currentBalance)
        } else 0.0
        
        if (dailyPnlPct <= -maxDailyLossPct) {
            sizeDownNotice7864("MAX_DAILY_LOSS",
                "Daily loss ${dailyPnlPct.toInt()}% exceeded limit -${maxDailyLossPct.toInt()}%")
        }
        
        // 2. Max Drawdown
        val drawdownPct = com.lifecyclebot.engine.truth.CapitalDrawdown7948.peekPct7948(currentBalance)
        
        if (drawdownPct >= maxDrawdownPct) {
            sizeDownNotice7864("MAX_DRAWDOWN",
                "Drawdown ${drawdownPct.toInt()}% exceeded limit ${maxDrawdownPct.toInt()}%")
        }
        
        // 3. Max Consecutive Losses
        if (consecutiveLosses >= maxConsecutiveLosses) {
            sizeDownNotice7864("MAX_CONSECUTIVE_LOSSES",
                "$consecutiveLosses consecutive losses exceeded limit $maxConsecutiveLosses")
        }
        
        // ════════════════════════════════════════════════════════════════
        // WARNINGS (not kills)
        // ════════════════════════════════════════════════════════════════
        
        val warningLevel = getWarningLevel(dailyPnlPct, drawdownPct, consecutiveLosses,
            maxDailyLossPct, maxDrawdownPct, maxConsecutiveLosses)
        
        if (warningLevel >= WarningLevel.WARNING) {
            val warning = buildWarningMessage(dailyPnlPct, drawdownPct, consecutiveLosses,
                maxDailyLossPct, maxDrawdownPct, maxConsecutiveLosses)
            onWarning?.invoke(warning)
            ErrorLogger.warn("KillSwitch", "⚠️ $warning")
        }
        
        save(context)
        return true
    }
    
    /**
     * Check if trading is allowed (without recording a trade)
     */
    fun canTrade(
        currentBalance: Double,
        maxDailyLossPct: Double = DEFAULT_MAX_DAILY_LOSS_PCT,
        maxDrawdownPct: Double = DEFAULT_MAX_DRAWDOWN_PCT,
        maxConsecutiveLosses: Int = DEFAULT_MAX_CONSECUTIVE_LOSSES,
        maxTradesPerHour: Int = DEFAULT_MAX_TRADES_PER_HOUR,
    ): Pair<Boolean, String> {
        
        // V5.7.8: Paper mode — always allow trading, no limits
        if (isPaperMode) {
            return Pair(true, "PAPER_MODE: no limits")
        }
        
        if (isKilled && !computedLimitLatch7864(killReason)) {
            return Pair(false, "KILLED: $killReason")
        }
        
        // Check hourly rate limit
        val now = System.currentTimeMillis()
        // V5.0.8117 — owner: an option in Settings (off by default), not on all the time.
        if (config7835.lossStreakCooldownEnabled && verifiedLossCooldown8081(consecutiveLosses, maxConsecutiveLosses,
                lastProvenLossAt8081, now, config7835.circuitBreakerPauseMin)) {
            return Pair(false, "CHAIN_FINALIZED_LOSS_STREAK_COOLDOWN_8081: $consecutiveLosses/$maxConsecutiveLosses")
        }
        if (isSameHour(hourStart, now) && tradesThisHour >= maxTradesPerHour) {
            return Pair(false, "RATE_LIMITED: $tradesThisHour trades this hour (max $maxTradesPerHour)")
        }
        
        // Check daily loss
        val dailyPnlPct = if (dailyStartBalance > 0) {
            dailyPnlPct8136(currentBalance)
        } else 0.0
        
        val notes7864 = ArrayList<String>(3)
        if (dailyPnlPct <= -maxDailyLossPct * 0.9) {
            notes7864 += "DAILY_LOSS ${dailyPnlPct.toInt()}%/-${maxDailyLossPct.toInt()}%"
        }
        
        // Check drawdown
        val drawdownPct = com.lifecyclebot.engine.truth.CapitalDrawdown7948.peekPct7948(currentBalance)
        
        if (drawdownPct >= maxDrawdownPct * 0.9) {
            notes7864 += "DD ${drawdownPct.toInt()}%/${maxDrawdownPct.toInt()}% (marked live equity vs 24h peak)"
        }
        
        // Check consecutive losses
        if (consecutiveLosses >= maxConsecutiveLosses - 1) {
            notes7864 += "LOSSES $consecutiveLosses/$maxConsecutiveLosses"
        }
        
        // V5.0.7876 — a breached limit (at the limit, not the 90% warning) puts
        // the live desk into PIVOT (LivePivotAuthority7876): it keeps trading,
        // but only on strategies whose own evidence is positive.
        pivotReasons7876 = limitBreaches7876(dailyPnlPct, maxDailyLossPct, drawdownPct, maxDrawdownPct,
            consecutiveLosses, maxConsecutiveLosses)
        // Limits reached are priced into size by LiveRiskPolicy7807; never a halt.
        return if (notes7864.isEmpty()) Pair(true, "OK")
        else Pair(true, "SIZE_DOWN_NOT_HALT_7864: ${notes7864.joinToString(" | ")}")
    }
    
    /**
     * Get current state
     */
    fun getState(
        currentBalance: Double,
        maxDailyLossPct: Double = DEFAULT_MAX_DAILY_LOSS_PCT,
        maxDrawdownPct: Double = DEFAULT_MAX_DRAWDOWN_PCT,
        maxConsecutiveLosses: Int = DEFAULT_MAX_CONSECUTIVE_LOSSES,
    ): KillSwitchState {
        
        val dailyPnlPct = if (dailyStartBalance > 0) {
            dailyPnlPct8136(currentBalance)
        } else 0.0
        
        val drawdownPct = com.lifecyclebot.engine.truth.CapitalDrawdown7948.peekPct7948(currentBalance)
        
        val warningLevel = if (isKilled) WarningLevel.KILLED else {
            getWarningLevel(dailyPnlPct, drawdownPct, consecutiveLosses,
                maxDailyLossPct, maxDrawdownPct, maxConsecutiveLosses)
        }
        
        return KillSwitchState(
            isKilled = isKilled,
            killReason = killReason,
            dailyPnlPct = dailyPnlPct,
            drawdownPct = drawdownPct,
            consecutiveLosses = consecutiveLosses,
            tradesThisHour = tradesThisHour,
            warningLevel = warningLevel,
        )
    }
    
    /**
     * 8093: operator's EXPLICIT new proof/learning run may re-anchor the
     * marked-equity high-water used for sizing. Never erase canonical losses,
     * loss-streak cooldown, manual halt, or on-chain history here.
     */
    @Synchronized fun reanchorExplicitProofRun8093(context: Context): Boolean {
        if (RuntimeModeAuthority.isPaper()) return false
        val equity = try {
            com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(BotService.status.walletSol)
        } catch (_: Throwable) { Double.NaN }
        if (!equity.isFinite() || equity <= 0.0) return false
        if (!initializedLive7835) initLive7835(context.applicationContext, equity)
        val oldPeak = peakBalance
        val now = System.currentTimeMillis()
        if (!com.lifecyclebot.engine.truth.CapitalDrawdown7948.reanchorExplicitRun8093(equity, now)) return false
        peakBalance = equity
        peakAt7948 = now
        dailyStartBalance = equity
        dailyStartDate = now
        // Preserve genuine chain-verified loss streak and operator safety latch.
        save(context.applicationContext)
        try {
            PipelineHealthCollector.labelInc("EXPLICIT_LIVE_RISK_BASELINE_REANCHORED_8093")
            ForensicLogger.lifecycle("EXPLICIT_LIVE_RISK_BASELINE_REANCHORED_8093",
                "previousPeak=$oldPeak newMarkedEquity=$equity chainLossStreak=$consecutiveLosses manualOrSafetyHalt=$isKilled")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * Reset kill switch (manual reset required)
     */
    fun reset(context: Context, newBalance: Double) {
        isKilled = false
        killReason = ""
        killTime = 0
        consecutiveLosses = 0
        lastProvenLossAt8081 = 0L
        peakBalance = newBalance
        peakAt7948 = System.currentTimeMillis()
        if (!isPaperMode) com.lifecyclebot.engine.truth.CapitalDrawdown7948.seed7948(newBalance, peakAt7948)
        dailyStartBalance = newBalance
        dailyStartDate = System.currentTimeMillis()
        tradesThisHour = 0
        hourStart = System.currentTimeMillis()
        outcomeBaselineAt7837 = hourStart
        
        save(context)
        ErrorLogger.info("KillSwitch", "Reset with balance $${newBalance.toInt()}")
    }
    
    // ════════════════════════════════════════════════════════════════
    // Private helpers
    // ════════════════════════════════════════════════════════════════
    
    /**
     * V5.0.8136 — today's P&L percent net of the deposits / withdrawals CapitalDrawdown7948 confirmed since the day
     * started (CashEquityBook8136.dailyPnlPct8136): moving SOL in or out is not a trading gain or a daily loss.
     */
    private fun dailyPnlPct8136(currentBalance: Double): Double {
        val flows = try { com.lifecyclebot.engine.truth.CapitalDrawdown7948.flowsSince8136(dailyStartDate) } catch (_: Throwable) { 0.0 }
        return com.lifecyclebot.engine.truth.CashEquityBook8136.dailyPnlPct8136(currentBalance, dailyStartBalance, flows)
    }

    private fun heroUpnl8136(): Double = try {
        com.lifecyclebot.engine.truth.HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: 0.0
    } catch (_: Throwable) { 0.0 }

    private fun sizeDownNotice7864(reason: String, details: String) {
        try { PipelineHealthCollector.labelInc("KILL_SWITCH_LIMIT_SIZE_DOWN_7864:$reason") } catch (_: Throwable) {}
        ErrorLogger.warn("KillSwitch", "⚠️ $reason: $details — sizing down (LiveRiskPolicy7807), not halting")
        onWarning?.invoke("$reason: $details (size down)")
    }

    private fun triggerKill(context: Context, reason: String, details: String) {
        isKilled = true
        killReason = "$reason: $details"
        killTime = System.currentTimeMillis()
        
        save(context)
        
        ErrorLogger.error("KillSwitch", "🛑 KILL SWITCH TRIGGERED: $killReason")
        onKillTriggered?.invoke(killReason)
    }
    
    private fun getWarningLevel(
        dailyPnlPct: Double,
        drawdownPct: Double,
        consecutiveLosses: Int,
        maxDailyLossPct: Double,
        maxDrawdownPct: Double,
        maxConsecutiveLosses: Int,
    ): WarningLevel {
        
        val dailyRatio = if (dailyPnlPct < 0) (-dailyPnlPct / maxDailyLossPct) else 0.0
        val drawdownRatio = drawdownPct / maxDrawdownPct
        val lossRatio = consecutiveLosses.toDouble() / maxConsecutiveLosses
        
        val maxRatio = maxOf(dailyRatio, drawdownRatio, lossRatio)
        
        return when {
            maxRatio >= 1.0 -> WarningLevel.KILLED
            maxRatio >= 0.9 -> WarningLevel.CRITICAL
            maxRatio >= 0.75 -> WarningLevel.WARNING
            maxRatio >= 0.5 -> WarningLevel.CAUTION
            else -> WarningLevel.NONE
        }
    }
    
    private fun buildWarningMessage(
        dailyPnlPct: Double,
        drawdownPct: Double,
        consecutiveLosses: Int,
        maxDailyLossPct: Double,
        maxDrawdownPct: Double,
        maxConsecutiveLosses: Int,
    ): String {
        val parts = mutableListOf<String>()
        
        if (dailyPnlPct < 0 && -dailyPnlPct >= maxDailyLossPct * 0.5) {
            parts.add("Daily: ${dailyPnlPct.toInt()}%/${-maxDailyLossPct.toInt()}%")
        }
        if (drawdownPct >= maxDrawdownPct * 0.5) {
            parts.add("DD: ${drawdownPct.toInt()}%/${maxDrawdownPct.toInt()}%")
        }
        if (consecutiveLosses >= maxConsecutiveLosses / 2) {
            parts.add("Losses: $consecutiveLosses/$maxConsecutiveLosses")
        }
        
        return parts.joinToString(" | ")
    }
    
    private fun isSameDay(ts1: Long, ts2: Long): Boolean {
        val day1 = ts1 / (24 * 60 * 60 * 1000)
        val day2 = ts2 / (24 * 60 * 60 * 1000)
        return day1 == day2
    }
    
    private fun isSameHour(ts1: Long, ts2: Long): Boolean {
        val hour1 = ts1 / (60 * 60 * 1000)
        val hour2 = ts2 / (60 * 60 * 1000)
        return hour1 == hour2
    }
    
    /**
     * V5.0.8188 — the peak is persisted the moment it (or a rebase) is recorded, together with its event, so a restart
     * restores the event that set it instead of a bare number. Lock-free on purpose: called from inside
     * CapitalDrawdown7948's observation (KillSwitch -> CapitalDrawdown7948 -> PeakLedger8188 is the only lock order).
     */
    private fun persistPeak8188(context: Context) {
        val p = com.lifecyclebot.engine.truth.CapitalDrawdown7948.currentPeak7948()
        val ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putFloat("peak_balance", p.peakSol.toFloat())
            .putLong("peak_at_7948", p.atMs)
        putLedger8188(ed)
        ed.apply()
    }

    /** V5.0.8188 — the peak's event, rebases, reconciliation and the anti-reward-hack high witness (only when set). */
    private fun putLedger8188(ed: android.content.SharedPreferences.Editor) {
        ed.putString(com.lifecyclebot.engine.truth.PeakLedger8188.EVENT_KEY_8188, com.lifecyclebot.engine.truth.PeakLedger8188.encodedEvent8188())
        ed.putString(com.lifecyclebot.engine.truth.PeakLedger8188.REBASES_KEY_8188, com.lifecyclebot.engine.truth.PeakLedger8188.encodedRebases8188())
        ed.putString(com.lifecyclebot.engine.truth.CapitalDrawdown7948.FLOWS_KEY_9730, com.lifecyclebot.engine.truth.CapitalDrawdown7948.encodedFlows9730())
        ed.putString(com.lifecyclebot.engine.truth.CapitalDrawdown7948.INFLOWS_KEY_9730, com.lifecyclebot.engine.truth.CapitalDrawdown7948.encodedInflows9730())
        ed.putString(com.lifecyclebot.engine.truth.PeakLedger8188.RECONCILED_KEY_8188, com.lifecyclebot.engine.truth.PeakLedger8188.encodedReconciled8188())
        com.lifecyclebot.engine.truth.PeakLedger8188.antiRewardHigh8188()?.let { (h, at) -> ed.putFloat(com.lifecyclebot.engine.truth.PeakLedger8188.ARH_HIGH_KEY_8188, h.toFloat()); ed.putLong(com.lifecyclebot.engine.truth.PeakLedger8188.ARH_HIGH_AT_KEY_8188, at) }
    }

    /** V5.0.8188 — reconciles a legacy peak at load; the value changes, its time does not (the window still expires on time). */
    private fun reconcileLegacyPeak8188(prefs: android.content.SharedPreferences, currentBalance: Double) {
        val r = com.lifecyclebot.engine.truth.PeakLedger8188.reconcileLegacyAtLoad8188(
            prefs.getFloat(com.lifecyclebot.engine.truth.PeakLedger8188.ARH_HIGH_KEY_8188, 0f).toDouble(), prefs.getLong(com.lifecyclebot.engine.truth.PeakLedger8188.ARH_HIGH_AT_KEY_8188, 0L), currentBalance) ?: return
        peakBalance = r.reconciledSol
        com.lifecyclebot.engine.truth.CapitalDrawdown7948.seed7948(peakBalance, peakAt7948)
    }

    private fun save(context: Context) {
        // V5.0.8188 — the mirror follows the one peak authority, so the saved peak and its saved event describe the same peak.
        if (initializedLive7835 && !isPaperMode) com.lifecyclebot.engine.truth.CapitalDrawdown7948.currentPeak7948().takeIf { it.atMs > 0L }?.let { peakBalance = it.peakSol; peakAt7948 = it.atMs }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
            putInt("environment_schema", 7992)
            putLedger8188(this)
            putLong("peak_at_7948", peakAt7948)
            putLong("outcome_baseline_at_7837", outcomeBaselineAt7837)
            putStringSet("canonical_outcomes_7835", canonicalOutcomes7835.toSet())
            putFloat("peak_balance", peakBalance.toFloat())
            putFloat("daily_start_balance", dailyStartBalance.toFloat())
            putLong("daily_start_date", dailyStartDate)
            putInt("consecutive_losses", consecutiveLosses)
            putLong("last_proven_loss_at_8081", lastProvenLossAt8081)
            putBoolean("is_killed", isKilled)
            putString("kill_reason", killReason)
            putLong("kill_time", killTime)
            apply()
        }
    }
}
