package com.lifecyclebot.engine

import android.content.Context
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.Trade
import com.lifecyclebot.network.SwapQuote
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

// ─────────────────────────────────────────────────────────────────────────────
// Result types
// ─────────────────────────────────────────────────────────────────────────────

sealed class GuardResult {
    object Allow : GuardResult()
    data class Block(val reason: String, val fatal: Boolean = false) : GuardResult()
}

data class CircuitBreakerState(
    val consecutiveLosses: Int = 0,
    val pausedUntilMs: Long = 0L,
    val dailyLossSol: Double = 0.0,
    val dailyLossResetMs: Long = 0L,

    val totalBlockedTrades: Int = 0,
    val isHalted: Boolean = false,         // manual full halt — only human can clear
    val haltReason: String = "",
) {
    val isPaused get() = System.currentTimeMillis() < pausedUntilMs
    val pauseRemainingMs get() = (pausedUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
    val pauseRemainingSecs get() = pauseRemainingMs / 1000
}

// ─────────────────────────────────────────────────────────────────────────────
// Audit log entry — append-only with hash chain
// ─────────────────────────────────────────────────────────────────────────────

data class AuditEntry(
    val ts: Long,
    val event: String,
    val detail: String,
    val prevHash: String,
    val hash: String,
)

// ─────────────────────────────────────────────────────────────────────────────
// SecurityGuard
// ─────────────────────────────────────────────────────────────────────────────

class SecurityGuard(
    private val ctx: Context,
    private val cfg: () -> BotConfig,
    private val onLog: (String) -> Unit,
    private val onAlert: (String, String) -> Unit,
) {

    // ── circuit breaker state ─────────────────────────────────────────
    @Volatile private var cbState = CircuitBreakerState(
        dailyLossResetMs = nextMidnightMs(),
    )

    // ── audit trail ───────────────────────────────────────────────────
    private val auditLog   = mutableListOf<AuditEntry>()
    private var lastHash   = "genesis"

    // ── price anomaly tracking ────────────────────────────────────────
    // mint → last valid price
    private val lastValidPrice = mutableMapOf<String, Double>()
    private val lastValidPriceMs = mutableMapOf<String, Long>()   // V5.9.1536 — basis freshness
    private val lastValidVol   = mutableMapOf<String, Double>()

    // ── rate limiting ─────────────────────────────────────────────────
    // mint → last buy timestamp
    private val lastBuyMs = mutableMapOf<String, Long>()

    // Constants matching user's choices
    companion object {
        const val MAX_CONSECUTIVE_LOSSES  = 5
        const val PAUSE_DURATION_MS       = 30_000L           // V5.2: 30 seconds pause for paper mode fast learning
        const val DAILY_LOSS_LIMIT_PCT    = 20.0  // 20% — tighter losses caught by drawdown CB

        const val MIN_WALLET_RESERVE_SOL  = 0.05
        const val MAX_OWNERSHIP_PCT       = 0.04   // never own >4% of a token pool
        const val MAX_PRICE_IMPACT_PCT    = 3.0
        const val MIN_OUTPUT_RATIO        = 0.90              // output must be ≥ 90% of expected
        const val MAX_PRICE_MOVE_PCT      = 50.0              // anomaly: >50% move between polls
        const val MAX_VOL_SPIKE_MULTIPLE  = 100.0             // anomaly: 100x volume spike
        const val MIN_TX_INTERVAL_MS      = 500L              // 0.5s between txns — multi-token bot
        // V5.0.8009 — 0 (was 500 ms): signing is local and the delay only aged the transaction's
        // blockhash and the quote it was built on; every buy and most sells paid it.
        const val SIGN_BROADCAST_DELAY_MS = 0L
        const val MAX_POSITION_SOL_HARD   = Double.MAX_VALUE  // no hard cap — SmartSizer manages size
    }

    private var lastTxMs = AtomicLong(0L)

    // ─────────────────────────────────────────────────────────────────
    // Pre-flight: check BEFORE attempting a BUY
    // ─────────────────────────────────────────────────────────────────

    fun checkBuy(
        mint: String,
        symbol: String,
        solAmount: Double,
        walletSol: Double,
        currentPrice: Double,
        currentVol: Double,
        liquidityUsd: Double = 0.0,
    ): GuardResult {

        // ── 0. Remote kill switch check ────────────────────────────────
        if (RemoteKillSwitch.isKilled) {
            ErrorLogger.warn("Security", "REMOTE KILL: ${RemoteKillSwitch.killReason}")
            return GuardResult.Block("REMOTE KILL: ${RemoteKillSwitch.killReason}", fatal = true)
        }

        // ── 1. Full halt check ────────────────────────────────────────
        if (cbState.isHalted) {
            ErrorLogger.warn("Security", "BOT HALTED: ${cbState.haltReason}")
            return GuardResult.Block("BOT HALTED: ${cbState.haltReason}", fatal = true)
        }

        // ── 2. Circuit breaker pressure ────────────────────────────────
        // V5.0.4025 — GROWTH DOCTRINE FIX.
        // Consecutive-loss/daily-loss state is telemetry/adaptive pressure only.
        // It must NEVER globally pause live buys, because a global pause strands
        // lifecycle state, lets exits/reconciler drift into ghost positions, and
        // chokes the 2x→5x daily live-wallet growth objective. True hard safety
        // remains above/below this path: remote kill, manual halt, wallet floor,
        // key integrity, fatal mint/rug/liquidity blocks, and sell hard floors.
        if (cbState.isPaused && !cfg().paperMode) {
            audit("CIRCUIT_BREAKER_PRESSURE_OBSERVED",
                "loss_streak=${cbState.consecutiveLosses} remaining=${cbState.pauseRemainingSecs}s — live entries not halted")
            try { PipelineHealthCollector.labelInc("DAILY_DRAWDOWN_PRESSURE_SOFT_ALLOW") } catch (_: Throwable) {}
        }

        // ── 3. Daily loss pressure ─────────────────────────────────────
        // V5.7.8: Skip daily loss accounting in paper mode.
        // V5.0.4025: live daily loss does not call halt() and does not return a
        // fatal GuardResult. Sizing/FDG/SmartSizer may adapt, but lifecycle must
        // keep buying/selling so the wallet can recover instead of freezing.
        resetDailyCountersIfNeeded()
        val c = cfg()
        if (!c.paperMode) {
            val dailyLimitSol = walletSol * (DAILY_LOSS_LIMIT_PCT / 100.0)
            if (dailyLimitSol > 0.0 && cbState.dailyLossSol >= dailyLimitSol) {
                val msg = "Daily drawdown pressure: ${cbState.dailyLossSol.fmt(4)} SOL >= ${DAILY_LOSS_LIMIT_PCT}% (${dailyLimitSol.fmt(4)} SOL) — soft-allow for growth recovery"
                audit("DAILY_DRAWDOWN_PRESSURE_SOFT_ALLOW", msg)
                onLog("⚠️ $msg")
                try { PipelineHealthCollector.labelInc("DAILY_DRAWDOWN_PRESSURE_SOFT_ALLOW") } catch (_: Throwable) {}
            }
        }

        // ── 4. Wallet reserve floor ───────────────────────────────────
        // Available = gross balance minus operating reserve
        // Treasury lock is now OPTIONAL and only applies if milestones were actually hit
        // V5.0.7294 — paper cash already excludes the paper treasury (a real
        // ledger transfer since 7294); subtracting it again double-counts.
        val treasuryLocked = if (c.paperMode) 0.0 else if (TreasuryManager.highestMilestoneHit >= 0) {
            TreasuryManager.liveTradingLockSol7395(walletSol) // V5.0.7395 — live split already left the wallet
        } else {
            0.0  // No milestones hit = no lock
        }
        val availableSol = (walletSol - MIN_WALLET_RESERVE_SOL - treasuryLocked).coerceAtLeast(0.0)
        if (availableSol <= 0) {
            // Don't completely block - allow trading with minimum reserve
            val emergencyAvailable = (walletSol - MIN_WALLET_RESERVE_SOL).coerceAtLeast(0.0)
            if (emergencyAvailable <= 0) {
                return GuardResult.Block(
                    "Insufficient balance: wallet ${walletSol.fmt(4)} SOL, " +
                    "need at least ${MIN_WALLET_RESERVE_SOL} SOL reserve"
                )
            }
            // Log warning but allow trading
            onLog("⚠️ Treasury lock overridden: using full balance for trading")
        }

        // ── 5a. Liq cap (ScalingMode tier-aware) ─────────────────────
        var effectiveSol = solAmount
        val solPxGuard = WalletManager.lastKnownSolPrice
        if (liquidityUsd > 0.0 && solPxGuard > 0.0) {
            val trsGuard = TreasuryManager.effectiveLockedSol(walletSol, c.paperMode) * solPxGuard // V5.0.6687
            val (gTier, hardCapSol) = ScalingMode.maxPositionForToken(
                liquidityUsd = liquidityUsd, mcapUsd = 0.0,
                treasuryUsd  = trsGuard,     solPriceUsd = solPxGuard,
            )
            if (effectiveSol > hardCapSol) {
                audit("LIQ_CAP_GUARD", "$symbol: ${effectiveSol.fmt(4)} capped to " +
                      "${hardCapSol.fmt(4)} SOL (${(gTier.ownershipCapPct*100).toInt()}%, ${gTier.label})")
                onLog("${gTier.icon} Liq cap: $symbol ${hardCapSol.fmt(4)} SOL (${gTier.label})")
                effectiveSol = hardCapSol
            }
        }

        // ── 5b. Position size vs available balance ────────────────────
        val cappedSol = effectiveSol.coerceAtMost(availableSol)
        if (cappedSol < solAmount) {
            audit("SIZE_ADJUSTED", "$symbol: ${solAmount.fmt(4)} → ${cappedSol.fmt(4)} SOL (wallet/liq limit)")
            onLog("⚠ Size adjusted to ${cappedSol.fmt(4)} SOL (wallet/liq limit)")
        }

        // ── 6. Trades-per-hour: no hard cap ────────────────────────────
        // Rate limiting is handled by MIN_TX_INTERVAL_MS (3s between txns)
        // and SmartSizer's drawdown protection. No artificial hourly ceiling.

        // ── 7. Minimum interval between transactions ──────────────────
        val msSinceLastTx = System.currentTimeMillis() - lastTxMs.get()
        if (msSinceLastTx < MIN_TX_INTERVAL_MS) {
            return GuardResult.Block("Too soon after last transaction (${msSinceLastTx}ms < ${MIN_TX_INTERVAL_MS}ms)")
        }

        // ── 8. Price anomaly detection (V5.9.1536 — basis-aware) ──────
        // ROOT FIX: fresh pump.fun launches (bonding-curve → migration) seed
        // lastValidPrice from an EARLY, still-settling poll. A normal entry then
        // reads as a huge "move between polls" against a corrupt/stale baseline —
        // exactly the case the Executor PHANTOM_MULTIPLE_GUARD already flags
        // ("basis likely corrupt"). The old code hard-BLOCKED the live buy on that
        // artifact (LIVE_PRECHECK_BLOCK → no_open_committed), parking the trader.
        // We now: (a) ignore a STALE basis (>60s old — not a valid between-polls
        // pair); (b) on an implausible jump, treat it as a corrupt baseline →
        // refresh the basis and ALLOW (size-cap + -15% floor own the risk), rather
        // than vetoing the entry. Genuine in-stream manipulation is still caught by
        // the volume-spike guard below, the hard floor, and PHANTOM_MULTIPLE_GUARD.
        val prevPrice = lastValidPrice[mint]
        val prevPriceMs = lastValidPriceMs[mint] ?: 0L
        val basisAgeMs = System.currentTimeMillis() - prevPriceMs
        val basisFresh = prevPriceMs > 0L && basisAgeMs in 0..60_000L
        if (basisFresh && prevPrice != null && prevPrice > 0 && currentPrice > 0) {
            val movePct = Math.abs((currentPrice - prevPrice) / prevPrice * 100.0)
            if (movePct > MAX_PRICE_MOVE_PCT) {
                // Corrupt/launch-volatility basis — do NOT veto the entry. Re-seed
                // the basis from the current price and allow it through.
                audit("PRICE_ANOMALY_BASIS_REFRESH",
                    "$symbol: ${movePct.toInt()}% vs ${basisAgeMs}ms-old basis — basis corrupt, refreshing not blocking")
                onLog("ℹ️ $symbol: ${movePct.toInt()}% basis jump (age=${basisAgeMs}ms) — refreshing basis, allowing")
                lastValidPrice[mint] = currentPrice
                lastValidPriceMs[mint] = System.currentTimeMillis()
            }
        }

        // ── 9. Volume spike detection ─────────────────────────────────
        val prevVol = lastValidVol[mint]
        if (prevVol != null && prevVol > 0 && currentVol > 0) {
            val spike = currentVol / prevVol
            if (spike > MAX_VOL_SPIKE_MULTIPLE) {
                audit("VOL_ANOMALY", "$symbol: ${spike.toInt()}x volume spike — possible manipulation")
                onLog("⚠ Volume spike on $symbol: ${spike.toInt()}x — not trading")
                return GuardResult.Block("Volume spike: ${spike.toInt()}x — possible manipulation")
            }
        }

        // Update valid price/vol tracking
        if (currentPrice > 0) { lastValidPrice[mint] = currentPrice; lastValidPriceMs[mint] = System.currentTimeMillis() }
        if (currentVol   > 0) lastValidVol[mint]   = currentVol

        audit("BUY_ALLOWED", "$symbol ${cappedSol.fmt(4)} SOL")
        return GuardResult.Allow
    }

    // ─────────────────────────────────────────────────────────────────
    // Quote validation: check AFTER getting Jupiter quote, BEFORE signing
    // ─────────────────────────────────────────────────────────────────

    fun validateQuote(
        quote: SwapQuote,
        isBuy: Boolean,
        inputSol: Double,
    ): GuardResult {

        // ── 1. Price impact check ─────────────────────────────────────
        if (quote.priceImpactPct > MAX_PRICE_IMPACT_PCT) {
            val msg = "Price impact too high: ${quote.priceImpactPct.fmt(2)}% > ${MAX_PRICE_IMPACT_PCT}% max"
            audit("QUOTE_BLOCKED_IMPACT", msg)
            onLog("🚫 Quote rejected: $msg")
            onAlert("Trade Blocked", msg)
            return GuardResult.Block(msg)
        }

        // ── 2. Output sanity check ─────────────────────────────────────
        // For buys: we're spending SOL, outAmount is token units — skip SOL comparison
        // For sells: we're getting SOL back — verify it's reasonable
        if (!isBuy) {
            val solBack = quote.outAmount / 1_000_000_000.0
            val minExpected = inputSol * MIN_OUTPUT_RATIO
            if (solBack < minExpected && inputSol > 0.001) {
                val msg = "Output too low: ${solBack.fmt(4)} SOL < ${minExpected.fmt(4)} SOL expected (${(MIN_OUTPUT_RATIO * 100).toInt()}% minimum)"
                audit("QUOTE_BLOCKED_OUTPUT", msg)
                onLog("🚫 Quote rejected: $msg")
                onAlert("Trade Blocked", msg)
                return GuardResult.Block(msg)
            }
        }

        // ── 3. Zero output sanity ─────────────────────────────────────
        if (quote.outAmount <= 0L) {
            val msg = "Jupiter returned zero output amount — rejecting"
            audit("QUOTE_BLOCKED_ZERO", msg)
            return GuardResult.Block(msg)
        }

        audit("QUOTE_VALID", "impact=${quote.priceImpactPct.fmt(2)}% out=${quote.outAmount}")
        return GuardResult.Allow
    }

    // ─────────────────────────────────────────────────────────────────
    // Enforce sign → broadcast delay
    // ─────────────────────────────────────────────────────────────────

    fun enforceSignDelay() {
        if (SIGN_BROADCAST_DELAY_MS > 0L) Thread.sleep(SIGN_BROADCAST_DELAY_MS)
    }

    // ─────────────────────────────────────────────────────────────────
    // Record a completed trade (updates circuit breaker counters)
    // ─────────────────────────────────────────────────────────────────

    fun recordTrade(trade: Trade) {
        lastTxMs.set(System.currentTimeMillis())
        resetDailyCountersIfNeeded()

        if (trade.side == "SELL") {
            val pnl = trade.pnlSol
            // V5.0.3681 — P0 ROOT-CAUSE FIX: paper trades MUST NOT touch ANY
            // live-mode safety state. Doctrine of Parity (mirrors V5.0.3679
            // treasury-drain fix): virtual events never pollute real-mode
            // circuit breakers, daily-loss accountants, or wallet halts.
            //
            // Pre-fix: paper trades incremented dailyLossSol and
            // consecutiveLosses globally; when the operator switched to live,
            // checkBuy() read the polluted dailyLossSol against the live
            // wallet and tripped the old daily-loss full halt on the
            // first buy attempt → 0 live trades executed. V5.0.4025 removes
            // that full-halt behavior entirely; daily loss is pressure only.
            //
            // Determine paper-ness from the trade itself (authoritative)
            // rather than cfg().paperMode (which can drift mid-trade if the
            // operator toggles modes during a session).
            val isPaper = trade.mode.equals("paper", ignoreCase = true) ||
                          (trade.mode.isBlank() && try { cfg().paperMode } catch (_: Exception) { true })

            if (isPaper) {
                // Audit-only — keep observability without mutating live state.
                audit("PAPER_TRADE_OBSERVED",
                    "pnl=${pnl.fmt(4)} SOL pnlPct=${trade.pnlPct.fmt(2)} mint=${trade.mint} — live state UNCHANGED")
                return
            }

            synchronized(this) {
                if (pnl < 0) {
                    val newLosses  = cbState.consecutiveLosses + 1
                    val newDaily   = cbState.dailyLossSol + (-pnl)
                    val shouldPause = newLosses >= MAX_CONSECUTIVE_LOSSES

                    cbState = cbState.copy(
                        consecutiveLosses = newLosses,
                        dailyLossSol      = newDaily,
                        pausedUntilMs     = if (shouldPause)
                            System.currentTimeMillis() + PAUSE_DURATION_MS else cbState.pausedUntilMs,
                    )

                    if (shouldPause) {
                        val msg = "Circuit breaker pressure: $newLosses consecutive losses — telemetry only, live entries stay enabled"
                        audit("CIRCUIT_BREAKER_PRESSURE", msg)
                        onLog("⚠️ $msg")
                        try { PipelineHealthCollector.labelInc("LOSS_STREAK_PRESSURE_SOFT_ALLOW") } catch (_: Throwable) {}
                    }

                    audit("LOSS_RECORDED", "pnl=${pnl.fmt(4)} SOL consecutive=$newLosses daily=${newDaily.fmt(4)} paper=false live_halt=false")
                } else {
                    // Win — reset consecutive loss counter
                    cbState = cbState.copy(consecutiveLosses = 0)
                    audit("WIN_RECORDED", "pnl=+${pnl.fmt(4)} SOL")
                }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Stale data protection — call before each strategy evaluation
    // ─────────────────────────────────────────────────────────────────

    fun checkDataFreshness(lastSuccessfulPollMs: Long): GuardResult {
        val staleSecs = (System.currentTimeMillis() - lastSuccessfulPollMs) / 1000
        return if (staleSecs > 60) {
            GuardResult.Block("Data stale: last successful poll ${staleSecs}s ago — pausing trades")
        } else {
            GuardResult.Allow
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Key protection utilities
    // ─────────────────────────────────────────────────────────────────

    /**
     * Verify that a keypair's public key matches the stored wallet address.
     * Call before every live transaction.
     */
    fun verifyKeypairIntegrity(
        derivedPubkey: String,
        storedPubkey: String,
    ): Boolean {
        if (storedPubkey.isBlank()) return true   // nothing stored yet — first connect
        val match = derivedPubkey == storedPubkey
        if (!match) {
            halt("KEYPAIR INTEGRITY FAILURE: derived pubkey does not match stored address")
            audit("INTEGRITY_FAIL", "derived=$derivedPubkey stored=$storedPubkey")
        }
        return match
    }

    /**
     * Zero out a sensitive byte array after use.
     * Call immediately after keypair is loaded into memory.
     */
    fun wipeBytes(bytes: ByteArray) {
        bytes.fill(0x00)
    }

    /**
     * Sanitise a string before logging — redact anything that looks like
     * a base58 private key (>44 chars, only base58 alphabet)
     */
    fun sanitiseForLog(input: String): String {
        return input.replace(
            com.lifecyclebot.engine.Rx9764.of("""[1-9A-HJ-NP-Za-km-z]{44,88}"""),
            "[REDACTED]"
        )
    }

    // ─────────────────────────────────────────────────────────────────
    // Full halt — only clearable via manual restart
    // ─────────────────────────────────────────────────────────────────

    fun halt(reason: String) {
        synchronized(this) {
            cbState = cbState.copy(isHalted = true, haltReason = reason)
        }
        audit("HALT", reason)
        onLog("🛑 BOT HALTED: $reason")
        onAlert("🛑 Bot Halted", reason)
    }

    fun clearHalt() {
        synchronized(this) {
            cbState = cbState.copy(isHalted = false, haltReason = "")
        }
        audit("HALT_CLEARED", "Manual restart")
        onLog("✅ Halt cleared — bot resumed")
    }

    // ─────────────────────────────────────────────────────────────────
    // State accessors
    // ─────────────────────────────────────────────────────────────────

    fun getCircuitBreakerState(): CircuitBreakerState = cbState

    fun getAuditLog(): List<AuditEntry> = synchronized(auditLog) { auditLog.toList() }

    // ─────────────────────────────────────────────────────────────────
    // Internal helpers
    // ─────────────────────────────────────────────────────────────────

    private fun resetDailyCountersIfNeeded() {
        val now = System.currentTimeMillis()
        if (now >= cbState.dailyLossResetMs) {
            synchronized(this) {
                cbState = cbState.copy(
                    dailyLossSol      = 0.0,
                    dailyLossResetMs  = nextMidnightMs(),
                )
            }
            audit("DAILY_RESET", "Daily counters reset at midnight")
        }
    }

    // hour counter removed

    private fun nextMidnightMs(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // ── Tamper-evident audit trail ────────────────────────────────────

    private fun audit(event: String, detail: String) {
        val ts      = System.currentTimeMillis()
        val content = "$ts|$event|$detail|$lastHash"
        val hash    = sha256(content).take(16)
        val entry   = AuditEntry(ts, event, detail, lastHash, hash)

        synchronized(auditLog) {
            auditLog.add(entry)
            if (auditLog.size > 500) auditLog.removeAt(0)
        }
        lastHash = hash
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}

private fun Double.fmt(d: Int = 4) = "%.${d}f".format(this)
