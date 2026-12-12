package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.TokenLifecycleTracker
import com.lifecyclebot.network.SolanaWallet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.495z43 — operator spec item E.
 *
 * Forensics export showed `reconciler.totalChecked = 0` even with 14 open
 * positions — the live wallet state was never being reconciled into bot
 * state after buys/sells. Result: every host_tracker position had
 * `last_sell_signature = ""` and many had `currentPriceUsd = 0`.
 *
 * This worker is the canonical "pull on-chain → push into trackers" loop.
 * It runs:
 *   • on bot start
 *   • after every buy verification (caller invokes scheduleAfterBuy)
 *   • after every sell broadcast (caller invokes scheduleAfterSell)
 *   • on a fixed periodic tick (caller invokes onCycleTick)
 *
 * Updates:
 *   • TokenLifecycleTracker.onTokenLanded(mint, walletUiAmount)
 *     — lazy-creates the record if missing, transitions BUY_CONFIRMED → HELD,
 *       updates currentWalletTokenQty.
 *   • Increments totalChecked / totalUpdated / lastRunMs counters.
 *
 * NEVER closes a live position based on a paper-mode signal — that's
 * operator spec item E ("PAPER_EXIT must never close or confirm a live
 * host wallet position"). Reconciler ONLY transitions on chain-confirmed
 * data.
 */
object LiveWalletReconciler {

    private const val TAG = "LiveWalletReconciler"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("LiveWalletReconciler"))

    // V5.9.777 — EMERGENT MEME-ONLY periodic tick.
    // Operator forensics: reconciler.totalChecked=0 / tickAtMs=0 because
    // the reconciler was only invoked on demand via reconcileNow(), which
    // is throttled. There was no background tick keeping the host tracker
    // in sync. We now start a periodic loop (5–8 s in LIVE mode, off in
    // PAPER) that pulls wallet truth into the trackers continuously.
    @Volatile private var isStarted = false
    @Volatile private var tickJob: kotlinx.coroutines.Job? = null
    @Volatile var lastTickAtMs: Long = 0L
        private set
    private const val LIVE_TICK_INTERVAL_MS = 6_000L

    // ── Operator-facing telemetry (drives the forensics export) ────────────
    private val totalChecked = AtomicInteger(0)
    private val totalUpdated = AtomicInteger(0)
    private val totalRuns    = AtomicInteger(0)
    // V5.9.1540 — ZOMBIE REAPER: consecutive empty-map reads. The "empty map ≠
    // wallet empty" rule is correct for a transient RPC blip but became a trap:
    // MARS sat OPEN_TRACKING for 16.5h (age=59437s) at -37% because every read
    // returned an empty map, so the position never reconciled closed — keeping
    // SellOnlySafeMode active (pendingSellQueue/activeJobs/workerTimeoutStorm)
    // and globally blocking ALL live buys. Past a threshold of CONSECUTIVE empty
    // reads (persistently empty = wallet genuinely drained, not a 1-tick blip)
    // we reap aged OPEN_TRACKING live positions to CLOSED_OR_DUST.
    private val consecutiveEmptyMaps = AtomicInteger(0)
    private const val EMPTY_MAP_REAP_THRESHOLD = 5
    private const val ZOMBIE_AGE_MS = 10 * 60 * 1000L  // 10 min OPEN_TRACKING = zombie
    // V5.0.3791 — raw base-unit dust floor for reaping. Matches WalletReconciler.DUST_RAW.
    // A tracked-open mint whose CURRENT wallet balance is <= this is economically
    // empty/unsellable and must be reaped, not kept open (SELL_ONLY_SAFE_MODE source).
    private const val DUST_RAW_REAP = 1L
    private val lastRunMs    = AtomicLong(0L)
    private val lastSellSig  = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val lastBuySig   = java.util.concurrent.ConcurrentHashMap<String, String>()

    // V5.9.495z49 — operator log 17:03 evidence:
    //   "🟡 reconcile(cycle_xxx): RPC returned empty map" × 25 in 5s.
    // BotService.processTokenCycle calls reconcileNow once per watchlisted
    // token (≥70 calls/cycle). Calls 2..N hit RPC rate-limit, return empty,
    // and ALSO starve the actual liveBuy RPC budget — silently choking the
    // meme trader. Throttle to one real reconcile per 30 s; subsequent
    // per-token nudges become no-ops at the entry of reconcileNow.
    private const val MIN_RECONCILE_GAP_MS = 30_000L
    private val lastReconcileStartMs = AtomicLong(0L)
    private val skippedDueToCooldown = AtomicInteger(0)

    fun totalChecked(): Int  = totalChecked.get()
    fun totalUpdated(): Int  = totalUpdated.get()
    fun totalRuns(): Int     = totalRuns.get()
    fun lastRunMs(): Long    = lastRunMs.get()
    fun lastSellSignature(mint: String): String = lastSellSig[mint] ?: ""
    fun lastBuySignature(mint: String): String  = lastBuySig[mint]  ?: ""

    fun recordSellSignature(mint: String, sig: String) {
        if (mint.isNotBlank() && sig.isNotBlank()) lastSellSig[mint] = sig
    }
    fun recordBuySignature(mint: String, sig: String) {
        if (mint.isNotBlank() && sig.isNotBlank()) lastBuySig[mint] = sig
    }

    /** Trigger one reconciliation pass. Non-blocking — runs on IO. */
    fun reconcileNow(wallet: SolanaWallet?, reason: String) {
        val w = wallet ?: return
        // V5.9.495z49 — throttle: per-token callers (BotService.processTokenCycle)
        // would fire 70+ reconciles per cycle, causing RPC rate-limit cascade
        // that starved the actual liveBuy. Allow at most one real reconcile
        // per 30 s; collapse the rest into a no-op with a count.
        val now = System.currentTimeMillis()
        val last = lastReconcileStartMs.get()
        if (now - last < MIN_RECONCILE_GAP_MS && last > 0L) {
            skippedDueToCooldown.incrementAndGet()
            return
        }
        // CAS so two threads can't both pass the gap check.
        if (!lastReconcileStartMs.compareAndSet(last, now)) {
            skippedDueToCooldown.incrementAndGet()
            return
        }
        scope.launch {
            try { reconcileBlocking(w, reason) }
            catch (e: Throwable) { ErrorLogger.warn(TAG, "reconcile threw: ${e.message}") }
        }
    }

    /** Operator/test diagnostic for the throttle. */
    fun skippedDueToCooldown(): Int = skippedDueToCooldown.get()

    /** V5.9.777 — diagnostic for ForensicReportExporter. */
    fun isStarted(): Boolean = isStarted

    /**
     * V5.9.777 — start the periodic LIVE wallet-truth tick.
     *
     * Called from BotService.startBot() when paperMode == false. Pulls
     * wallet token accounts every 6 s on Dispatchers.IO and pushes the
     * snapshot through HostWalletTokenTracker.applyWalletSnapshot() +
     * TokenLifecycleTracker. Bypasses the 30 s reconcileNow() throttle
     * (which was designed to suppress 70+ per-token bursts from
     * processTokenCycle, not a single coordinated periodic tick).
     */
    fun start(walletProvider: () -> SolanaWallet?) {
        if (isStarted) return
        isStarted = true
        tickJob = scope.launch {
            try {
                ErrorLogger.info(TAG, "🔄 LiveWalletReconciler periodic tick STARTED (interval=${LIVE_TICK_INTERVAL_MS}ms)")
                // Warm-up: one immediate reconcile so first FDG cycle has truth.
                walletProvider()?.let {
                    try { reconcileBlocking(it, "tick_warmup") } catch (_: Throwable) {}
                }
                while (isStarted) {
                    try { kotlinx.coroutines.delay(LIVE_TICK_INTERVAL_MS) } catch (_: Throwable) {}
                    if (!isStarted) break
                    val w = walletProvider() ?: continue
                    try {
                        reconcileBlocking(w, "tick")
                        lastTickAtMs = System.currentTimeMillis()
                    } catch (e: Throwable) {
                        ErrorLogger.warn(TAG, "periodic tick threw: ${e.message?.take(80)}")
                    }
                }
            } finally {
                ErrorLogger.info(TAG, "🛑 LiveWalletReconciler periodic tick STOPPED")
            }
        }
    }

    /** Stop the periodic tick. Idempotent. */
    fun stop() {
        isStarted = false
        try { tickJob?.cancel() } catch (_: Throwable) {}
        tickJob = null
    }

    /** Synchronous variant used by tests + bot-start path. */
    fun reconcileBlocking(wallet: SolanaWallet, reason: String): Int {
        totalRuns.incrementAndGet()
        lastRunMs.set(System.currentTimeMillis())
        val balances: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount> = try {
            wallet.getTokenAccountsWithDecimalsBounded()
        } catch (e: Throwable) {
            ErrorLogger.warn(TAG, "wallet read failed during reconcile: ${e.message}")
            return 0
        }
        if (balances.isEmpty()) {
            // V5.0.7228 — an empty owner-token map is inconclusive forever.
            // It can be RPC lag, a partial response, timeout masking, or provider
            // truncation; repetition does not turn absence into explicit raw zero.
            val empties = consecutiveEmptyMaps.incrementAndGet()
            ErrorLogger.warn(TAG, "🟡 reconcile($reason): RPC returned empty map (consecutive=$empties) — BALANCE_UNKNOWN; no close/reap authority.")
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("WALLET_SNAPSHOT_INCONCLUSIVE_7228",
                "generation=${totalRuns.get()} empty=true consecutive=$empties reason=$reason action=preserve_open") } catch (_: Throwable) {}
            return 0
        }
        // Non-empty read → wallet RPC is healthy again; reset the empty streak.
        consecutiveEmptyMaps.set(0)
        // V5.0.4551 — STALE_RECOVERY_UNPROVEN REVIVE before reconcile.
        // On a healthy non-empty wallet read, any stale-unproven bot-buy
        // position is a candidate for revival. The wallet snapshot below
        // will either confirm presence (→ OPEN_TRACKING) or absence (→
        // CLOSED via the dust-zombie reap). Either way, having them in
        // OPEN_BALANCE_PROOF_PENDING during this snapshot ensures they
        // get reconciled instead of sitting silently stale.
        try {
            val revived = com.lifecyclebot.engine.HostWalletTokenTracker.reviveStaleUnprovenBotBuys()
            if (revived > 0) {
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "RECONCILER_STALE_REVIVE",
                    "revived=$revived reason=$reason — re-enrolling pre-reconcile",
                ) } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        val trackedOpenBeforeSnapshot = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { 0 }
        try { com.lifecyclebot.engine.HostWalletTokenTracker.applyWalletSnapshot(balances) } catch (_: Throwable) {}

        // V5.0.7844 — the always-on reconciler must promote wallet-proven bot buys
        // into canonical LIVE inventory. Previously only the legacy reconciler called
        // LiveCanonicalRecovery6686, leaving accepted CryptoAlt buys visible in the
        // wallet but absent from HeldPositionSupervisor / risk clock / exit scheduling.
        val canonicalRecovered7844 = try {
            com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoverWalletSnapshot(
                com.lifecyclebot.engine.BotService.status,
                balances,
            )
        } catch (_: Throwable) { 0 }
        // V5.0.7948 — confirmed LIVE buys still without a BUY journal row get one from their canonical fill.
        try { com.lifecyclebot.engine.truth.AccountingIntegrity7948.sweepLiveBuyJournal7948() } catch (_: Throwable) {}
        if (canonicalRecovered7844 > 0) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_RECONCILER_CANONICAL_RECOVERY_7844")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "LIVE_RECONCILER_CANONICAL_RECOVERY_7844",
                    "recovered=$canonicalRecovered7844 reason=$reason walletMints=${balances.size} action=wallet_proof_to_canonical_held_exit_scope",
                )
                com.lifecyclebot.engine.HeldPositionSupervisor7246.reconcileDiscoveryResidency()
                com.lifecyclebot.engine.sell.SellReconciler.requestImmediateTick()
            } catch (_: Throwable) {}
        }
        // V5.0.3758 — diagnostics/source fix: a healthy non-empty wallet snapshot
        // also checks tracked positions that are ABSENT from the wallet map. Counting
        // only returned positive token accounts made Recon.totalChecked stay 0 while
        // HostTracker held dead/manual-sold mints, hiding the tracker↔reconciler split.
        if (trackedOpenBeforeSnapshot > balances.size) {
            totalChecked.addAndGet(trackedOpenBeforeSnapshot - balances.size)
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("RECONCILER_ABSENT_TRACKED_CHECKED", "trackedOpen=$trackedOpenBeforeSnapshot returned=${balances.size} absent=${trackedOpenBeforeSnapshot - balances.size} reason=$reason") } catch (_: Throwable) {}
        }
        // V5.9.495z45 — operator forensics_20260508_143519 spec item G:
        // re-evaluate UI safety flags after every successful wallet snapshot.
        try { LiveSafetyFlags.reevaluate(balances) } catch (_: Throwable) {}
        // V5.0.3791 — DUST-ZOMBIE REAP on a HEALTHY (non-empty) wallet read.
        // The empty-map reaper never fires when the wallet returns the mint at dust
        // (ui=1e-6 / raw<=1): the loop below saw ui>0 and kept the position OPEN,
        // so phantom dust rows (UPLON/WSOLP) stranded canonicalOpen>walletHeld,
        // latching SELL_ONLY_SAFE_MODE (pendingSellQueue/openCountMismatch) and
        // hard-blocking every live buy. A trusted non-empty read that shows a
        // tracked mint at dust is a confirmed-empty proof for THAT mint — reap it.
        run {
            val now = System.currentTimeMillis()
            val tracked = try { com.lifecyclebot.engine.HostWalletTokenTracker.snapshot() } catch (_: Throwable) { emptyList() }
            for (p in tracked) {
                if (p.status != com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.OPEN_TRACKING) continue
                val pair = balances[p.mint] ?: continue  // missing mint = UNKNOWN, never ZERO
                val walletRawExact = pair.raw
                if (walletRawExact.signum() > 0) continue // positive dust is still wallet-held   // genuinely held; leave it
                val ageMs = now - (p.buyTimeMs ?: p.firstSeenWalletMs)
                if (ageMs < ZOMBIE_AGE_MS) continue              // too fresh; not-yet-visible buy
                val closed = try {
                    // Trusted non-empty wallet snapshot shows this tracked-open mint at
                    // raw<=dust. Record an actual wallet-zero proof; do NOT fake a sell
                    // signature. This closes only because the current wallet read is
                    // authoritative dust-zero, not because a fabricated sig flag bypassed
                    // the state machine.
                    com.lifecyclebot.engine.HostWalletTokenTracker.recordIndependentZeroBalanceProof(
                        p.mint,
                        setOf("SELL_RECONCILER_NONEMPTY_SNAPSHOT", "CURRENT_WALLET_DUST_ZERO"),
                        "DUST_ZOMBIE_REAP",
                    )
                    com.lifecyclebot.engine.HostWalletTokenTracker.confirmZeroBalanceClose(
                        p.mint, hasConfirmedSellSig = false, reason = "DUST_ZOMBIE_REAP",
                    )
                } catch (_: Throwable) { null }
                if (closed != null) {
                    try { com.lifecyclebot.engine.sell.LivePositionCloseAuthority.finalizeClosed(p.mint, p.symbol ?: p.mint.take(6), null, "DUST_ZOMBIE_REAP", source = "live_wallet_reconciler_dust") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.CloseLease.release(p.mint, terminal = "DUST_ZOMBIE_REAP") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.SellJobRegistry.markLanded(p.mint, signature = null) } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.BotService.purgeGhostLivePosition(p.mint, "DUST_ZOMBIE_REAP") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("DUST_ZOMBIE_POSITION_REAPED", "mint=${p.mint.take(10)} symbol=${p.symbol} walletRaw=$walletRawExact ageMs=$ageMs reason=$reason") } catch (_: Throwable) {}
                }
            }
        }
        // V5.0.3792 — BotService-side ghost sweep against the TRUSTED non-empty wallet
        // read. A live TokenState (status.tokens) can exist with a phantom qtyToken
        // (RECOVERED row) while the wallet holds nothing for that mint. The tracker reap
        // above only covers mints the host tracker knows about; this covers ghosts that
        // live only as a BotService TokenState. Any LIVE position whose mint is absent or
        // dust in the trusted wallet read, and which is not a fresh-buy liability, is
        // purged so the wallet stays the single source of truth.
        run {
            val now = System.currentTimeMillis()
            val ghostMints = try {
                com.lifecyclebot.engine.BotService.status.tokens.values
                    .asSequence()
                    .filter { !it.position.isPaperPosition && it.position.qtyToken > 0.0 }
                    .map { it.mint }
                    .filter { m ->
                        val pair = balances[m] ?: return@filter false
                        pair.raw.signum() == 0
                    }
                    .toList()
            } catch (_: Throwable) { emptyList() }
            for (m in ghostMints) {
                // Protect a genuinely fresh buy whose wallet hasn't hydrated yet.
                val fresh = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(m)?.let { e ->
                    val anchor = e.buyTimeMs ?: e.firstSeenWalletMs
                    (now - anchor) < ZOMBIE_AGE_MS
                } ?: false } catch (_: Throwable) { false }
                if (fresh) continue
                try { com.lifecyclebot.engine.HostWalletTokenTracker.confirmZeroBalanceClose(m, hasConfirmedSellSig = false, reason = "GHOST_TOKENSTATE_EXPLICIT_RAW_ZERO") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.LivePositionCloseAuthority.finalizeClosed(m, m.take(6), null, "GHOST_TOKENSTATE_EXPLICIT_RAW_ZERO", source = "live_wallet_reconciler_ghost") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.CloseLease.release(m, terminal = "GHOST_TOKENSTATE_EXPLICIT_RAW_ZERO") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.BotService.purgeGhostLivePosition(m, "GHOST_TOKENSTATE_EXPLICIT_RAW_ZERO") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle("GHOST_TOKENSTATE_REAPED", "mint=${m.take(10)} reason=$reason") } catch (_: Throwable) {}
            }
        }
        var updated = 0
        for ((mint, pair) in balances) {
            totalChecked.incrementAndGet()
            // V5.0.7245 — this loop is iterating a positive wallet balance.
            // Quarantine can suppress learning, never refresh attempts or ownership.
            if (try { com.lifecyclebot.engine.DeadTokenQuarantine.isDead(mint) } catch (_: Throwable) { false }) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_WALLET_HELD_QUARANTINE_REFRESH_7245") } catch (_: Throwable) {}
            }
            val uiAmount = pair.uiDoubleForDisplay()
            val decimals = pair.decimals
            if (pair.raw.signum() <= 0) continue
            if (!com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(mint, pair)) continue
            // V5.0.3791 — do not re-open / keep dust as a live held token; the
            // dust-zombie reaper above owns finality for these.
            val rawExact = pair.raw
            if (rawExact <= java.math.BigInteger.valueOf(DUST_RAW_REAP)) continue
            try {
                // Lazy-create if missing — ALL live wallet tokens must be tracked.
                if (TokenLifecycleTracker.get(mint) == null) {
                    TokenLifecycleTracker.autoImportFromWallet(
                        mint = mint, symbol = mint.take(4),
                        walletUiAmount = uiAmount, venue = "reconciler",
                    )
                    updated++
                } else {
                    TokenLifecycleTracker.onTokenLanded(mint, uiAmount)
                    updated++
                }
                val price = try {
                    // V5.9.495z48 — operator P0 (Message 472): full fallback chain.
                    // Prevents stop-losses and trailing stops from silently failing
                    // when one source has an outage.
                    // V5.0.6914 — the chain is no longer a fixed
                    // DexScreener → GeckoTerminal → Jupiter sequence. It is six
                    // keyless sources (DexScreener, Jupiter price v3, Raydium v3,
                    // pump.fun, GeckoTerminal, Jupiter quote) tried in descending
                    // measured health, then cached, then entry.
                    val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice }
                                 catch (_: Throwable) { 0.0 }
                    val resolved = PriceResolverFallback.resolve(mint, solUsd)
                    if (resolved != null) {
                        // Surface source so operators can see WHICH chain step won.
                        if (resolved.source != PriceResolverFallback.Source.DEXSCREENER) {
                            ErrorLogger.info(TAG,
                                "🪙 price ${mint.take(8)}… → ${"%.6f".format(resolved.priceUsd)} via ${resolved.source}")
                        }
                        resolved.priceUsd
                    } else {
                        // Final hop: legacy DynamicAltTokenRegistry blocking refresh.
                        com.lifecyclebot.perps.DynamicAltTokenRegistry.refreshPriceForMintBlocking(mint).takeIf { it > 0.0 } ?: 0.0
                    }
                } catch (_: Throwable) { 0.0 }
                if (price > 0.0) {
                    com.lifecyclebot.engine.HostWalletTokenTracker.recordPriceUpdate(mint, price, 0.0)
                }
            } catch (e: Throwable) {
                ErrorLogger.warn(TAG, "reconcile update failed for ${mint.take(8)}…: ${e.message}")
            }
        }
        totalUpdated.addAndGet(updated)
        ErrorLogger.info(TAG,
            "🔄 reconcile($reason): checked=${balances.size} updated=$updated runs=${totalRuns.get()}")
        return updated
    }

    /**
     * V5.9.1540 — ZOMBIE REAPER. Terminally close aged OPEN_TRACKING live
     * positions when the wallet is persistently empty (caller guarantees the
     * empty-map threshold has been crossed). Clears EVERY store so a dead mint
     * cannot keep SellOnlySafeMode active and block the entire buy path:
     *   - confirmZeroBalanceClose (stamps PositionCloseLedger via CanonicalCloseAuthority)
     *   - CloseLease.release  (frees the lease; ends SELL_DUPLICATE_SUPPRESSED loop)
     *   - SellJobRegistry.markLanded  (clears in-flight sell job)
     * Only reaps positions older than ZOMBIE_AGE_MS to avoid touching a fresh
     * buy that simply hasn't shown up in the wallet read yet.
     */
    private fun reapZombieLivePositions(reason: String): Int {
        var reaped = 0
        val now = System.currentTimeMillis()
        val tracked = try { com.lifecyclebot.engine.HostWalletTokenTracker.snapshot() } catch (_: Throwable) { emptyList() }
        for (p in tracked) {
            if (p.status != com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.OPEN_TRACKING) continue
            if (p.uiAmount > 0.000001) continue   // tracker still thinks it holds — don't force
            val ageMs = now - (p.buyTimeMs ?: p.firstSeenWalletMs)
            if (ageMs < ZOMBIE_AGE_MS) continue    // too fresh; could be a not-yet-visible buy
            // Force the close. confirmZeroBalanceClose needs 2 confirms OR a sig;
            // bump the confirm once here so a genuinely-drained zombie terminates
            // deterministically on the reap pass.
            val closed = try {
                // Persistent empty wallet has crossed EMPTY_MAP_REAP_THRESHOLD and this
                // stale row is past ZOMBIE_AGE_MS. Record terminal zero proof from the
                // persistent wallet-empty observation; do NOT fake a sell signature.
                com.lifecyclebot.engine.HostWalletTokenTracker.recordIndependentZeroBalanceProof(
                    p.mint,
                    setOf("SELL_RECONCILER_NONEMPTY_SNAPSHOT", "MINT_ABSENT_FROM_TOKEN_ACCOUNTS"),
                    "ZOMBIE_REAP_$reason",
                )
                com.lifecyclebot.engine.HostWalletTokenTracker.confirmZeroBalanceClose(
                    p.mint, hasConfirmedSellSig = false, reason = "ZOMBIE_REAP_$reason",
                )
            } catch (_: Throwable) { null }
            if (closed != null) {
                try { com.lifecyclebot.engine.sell.CloseLease.release(p.mint, terminal = "ZOMBIE_REAP") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.SellJobRegistry.markLanded(p.mint, signature = null) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.BotService.purgeGhostLivePosition(p.mint, "ZOMBIE_REAP") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "ZOMBIE_POSITION_REAPED",
                    "mint=${p.mint.take(10)} symbol=${p.symbol} ageMs=$ageMs reason=$reason") } catch (_: Throwable) {}
                reaped++
            }
        }
        return reaped
    }
}
