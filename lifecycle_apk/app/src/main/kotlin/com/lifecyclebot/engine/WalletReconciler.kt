/*
 * V5.9.495z6 — Wallet Reconciliation (operator spec May 2026, items D/E/F).
 *
 * Source-of-truth synchroniser. The bot maintains state across multiple
 * unsynchronised systems:
 *   - status.tokens[mint].position.isOpen     (in-memory PositionStore)
 *   - LiveTradeLogStore terminalForKey/Sig    (forensic state)
 *   - Wallet on-chain token balances          (truth)
 *
 * When these drift, the operator sees:
 *   • wallet contains 46013 SELLOR + 5072 Goblin
 *   • forensics shows BUY_VERIFIED_LANDED + TX_PARSE qty=46013
 *   • main loop reports positions=0
 *   • V3 eligibility says "ALREADY_OPEN" for both
 *
 * This reconciler resolves the drift by treating the on-chain wallet as
 * canonical truth: any mint with a non-dust raw balance MUST have a
 * corresponding open Position in status.tokens. Orphan balances are
 * recovered via OPEN_POSITION_RECOVERED_FROM_WALLET. Open positions
 * with zero wallet balance are closed via POSITION_CLOSED_BY_WALLET_ZERO.
 */
package com.lifecyclebot.engine

import com.lifecyclebot.data.BotStatus
import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.network.SolanaWallet
import java.util.concurrent.atomic.AtomicLong

object WalletReconciler {
    private const val TAG = "WalletReconciler"
    /** Treat balances below this raw threshold as dust (will not recover/keep open). */
    private const val DUST_RAW = 1L
    /** Minimum spacing between full reconciles to avoid hammering RPC. */
    private const val MIN_INTERVAL_MS = 15_000L
    // V5.0.7691 — operator: a Flash perps collateral funding swap left USDC in
    // the wallet, and this reconciler adopted it as a tracked "position"
    // (symbol=RECOVERED_EPjFWd, trackerStatus=OPEN_TRACKING, no_sell_requeue)
    // that then sat forever with no exit — the wallet balance it reported
    // (2.9 -> 17.6 -> 2.9 -> 8.8 -> 5.9) was ordinary collateral funding/spend
    // movement misread as a position whose "price" the bot had no model for.
    // USDC is collateral, never a tradable position; exclude it from orphan
    // recovery and zombie-closure here so no downstream consumer of this
    // wallet snapshot ever sees it as one.
    private const val USDC_MINT_7691 = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    private val lastRunMs = AtomicLong(0L)
    private val lastDigestMs = AtomicLong(0L)
    private val knownMints = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val zeroSeen9973 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** V5.0.9973 (R511) — pure but for [seen] (mint -> the first complete snapshot without it): the second distinct complete
     *  snapshot without [mint], read after its entry [entryMs], proves the holding gone; null [observedAtMs] proves nothing. */
    internal fun zeroProven9973(seen: MutableMap<String, Long>, mint: String, observedAtMs: Long?, entryMs: Long): Boolean {
        if (observedAtMs == null || observedAtMs <= entryMs) return false
        val first = seen.putIfAbsent(mint, observedAtMs) ?: return false
        return observedAtMs > first
    }

    /**
     * Single full reconcile pass. Safe to call from the main loop.
     * Returns the count of positions that were CHANGED (created/closed/reconciled).
     * Throttled internally so calling every loop tick is fine.
     */
    fun reconcileWalletHoldings(status: BotStatus, wallet: SolanaWallet, isPaperMode: Boolean): Int {
        if (isPaperMode) return 0  // paper accounting is its own truth source
        val now = System.currentTimeMillis()
        val prev = lastRunMs.get()
        if (now - prev < MIN_INTERVAL_MS) return 0
        if (!lastRunMs.compareAndSet(prev, now)) return 0
        try { ReconcileRunner8144.ensureStarted8144() } catch (_: Throwable) {} // V5.0.8144 — periodic chain reconciliation, off the main thread

        val walletMints: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount> = try {
            // V5.0.7691 — USDC is collateral, never a tradable position; drop it
            // before any consumer of this snapshot (orphan recovery, zombie
            // closure, HostWalletTokenTracker, LiveCanonicalRecovery6686) can
            // adopt it as one. See the USDC_MINT_7691 comment above for why.
            wallet.getTokenAccountsWithDecimalsBounded().filterKeys { it != USDC_MINT_7691 }
        } catch (t: Throwable) {
            ErrorLogger.debug(TAG, "wallet read failed: ${t.message?.take(80)}")
            return 0
        }
        // V5.0.7253 — parsed RPC `state=frozen` is an explicit non-tradable
        // classification. Remove legacy recovered tracker rows and quarantine
        // any old canonical row so exits/slots/UI cannot operate on it.
        val frozen7253 = com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.snapshot()
        if (frozen7253.isNotEmpty()) {
            try { HostWalletTokenTracker.ignoreFrozenMints7253(frozen7253) } catch (_: Throwable) {}
            try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions()
                    .filter { it.mint in frozen7253 }
                    .forEach {
                        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.quarantine(
                            it.positionId,
                            "FROZEN_TOKEN_ACCOUNT_7253",
                        )
                    }
            } catch (_: Throwable) {}
        }
        // V5.9.495t empty-map defence — never wipe positions on RPC failure.
        if (walletMints.isEmpty()) {
            // A failed/partial read still proves nothing. Two distinct complete
            // observations can retire protective inventory even when truly empty.
            try { ReconcileRunner8144.noteWalletSnapshot8144(walletMints) } catch (_: Throwable) {}  // V5.0.8304 — proven-complete only
            return try { LiveCanonicalRecovery6686.retireProtectiveQuarantinesOnWalletZero7807(walletMints) }
                catch (_: Throwable) { 0 }
        }

        // V5.9.495z10 — feed the canonical HostWalletTokenTracker with the
        // live wallet snapshot BEFORE we touch status.tokens. The tracker
        // is the single source of truth used by watchlist cleanup and the
        // exit-engine fallback loop, so it must converge on wallet-truth
        // every reconcile pass even if the legacy PositionStore drift
        // recovery logic below is short-circuited.
        try { HostWalletTokenTracker.applyWalletSnapshot(walletMints) } catch (_: Throwable) {}
        try { ReconcileRunner8144.noteWalletSnapshot8144(walletMints) } catch (_: Throwable) {}

        var changes = 0

        // ── Pass 1: orphan recovery ─────────────────────────────────────────
        // Every mint in the wallet with raw>dust must have an open position.
        for ((mint, pair) in walletMints) {
            val uiAmount = pair.uiDoubleForDisplay()
            val decimals = pair.decimals
            val rawExact = pair.raw
            if (rawExact <= java.math.BigInteger.valueOf(DUST_RAW)) continue
            if (!LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(mint, pair)) continue
            // V5.0.7714 — dust the routes refused is not re-stubbed every pass.
            if (try { LiveCanonicalRecovery6686.isDustUnroutable7714(mint) } catch (_: Throwable) { false }) continue
            val ts = status.tokens[mint]
            if (ts != null && ts.position.isOpen) {
                // Already tracked — bring qty up to wallet truth if drifted.
                if (kotlin.math.abs(ts.position.qtyToken - uiAmount) > (ts.position.qtyToken * 0.01)) {
                    ts.position = ts.position.copy(qtyToken = uiAmount)
                    LiveTradeLogStore.log(
                        tradeKey = "RECONCILE_${mint.take(16)}",
                        mint = mint, symbol = ts.symbol, side = "BUY",
                        phase = LiveTradeLogStore.Phase.POSITION_RECONCILED_FROM_WALLET,
                        message = "🔄 Position qty drifted from wallet — synced ${ts.symbol}: tracker=${ts.position.qtyToken} → wallet=$uiAmount",
                    )
                    changes++
                }
                continue
            }
            // ts is missing or position.isOpen == false → orphan recovery.
            // V5.0.8144 — only for a holding the bot has evidence it bought. The owner's hand buys were stubbed as
            // WALLET_RECOVERED bot positions, sold by the legacy exits, and journaled as orphan sells (no BUY anywhere).
            if (!LiveCanonicalRecovery6686.botOwnedEvidence8144(mint)) continue
            recoverOrphanPosition(status, mint, uiAmount, ts)
            changes++
        }

        // V5.0.6686 — after status/HostWallet recovery, bind every wallet-positive
        // LIVE holding with proven economic basis back into the canonical authority.
        // This closes the HostWalletTokenTracker > canonical LIVE gap that made real
        // bags disappear from canonical exit/UI management after token-map drift.
        try {
            val canonicalRecovered6686 = LiveCanonicalRecovery6686.recoverWalletSnapshot(status, walletMints)
            changes += canonicalRecovered6686
            if (canonicalRecovered6686 > 0) {
                ForensicLogger.lifecycle("LIVE_CANONICAL_RECOVERY_6686", "recovered=$canonicalRecovered6686 walletMints=${walletMints.size}")
            }
        } catch (t: Throwable) {
            try { ForensicLogger.lifecycle("LIVE_CANONICAL_RECOVERY_FAILED_6686", "err=${t.message?.take(120)} action=retain_wallet_tracking") } catch (_: Throwable) {}
        }
        // V5.0.7807 — protective quarantine rows leave management only on a
        // proven-zero wallet (two complete snapshots) (Field Manual L39).
        try { changes += LiveCanonicalRecovery6686.retireProtectiveQuarantinesOnWalletZero7807(walletMints) } catch (_: Throwable) {}
        // V5.0.7948 — a confirmed LIVE buy (incl. wallet-promoted) still without its BUY row is journaled from its canonical fill.
        try { com.lifecyclebot.engine.truth.AccountingIntegrity7948.sweepLiveBuyJournal7948() } catch (_: Throwable) {}

        // ── Pass 2: zombie closure ──────────────────────────────────────────
        // Every open position with zero wallet balance must be closed —
        // unless a sell is actively VERIFYING (we let the verifier own it).
        // V5.0.7374 — a partial snapshot (Token-2022 unread, or the known-mints
        // fallback) proves what is held, never what is gone.
        val partial7374 = try { com.lifecyclebot.engine.truth.WalletSnapshotCompleteness7140.isLastPartial() } catch (_: Throwable) { true }
        // V5.0.9973 §ONE_EMPTY_SNAPSHOT_IS_NOT_A_SOLD_BAG (R511) — 31 Dec 23:55 (5.0.9969 live), Ho6Q8Q (CORE): its trail sale had
        // its quote at +4.0 s; at +13.4 s one wallet snapshot without the coin closed the open position (qty 0), the sale failed
        // at +13.8 s, was asked again at +24.4 s and sold all 336,948 tokens it still held at +39.9 s (+14.1 %, trigger +18.6 %).
        // A holding now leaves management only on two distinct complete snapshots without it, both read after its last fill,
        // like the protective rows (7807). A real sale is closed by its own verifier first; this only waits one more pass.
        val evidence9973 = try {
            WalletAccountCache.evidence()?.takeIf { it.complete && it.owner == WalletManager.currentPubkey() &&
                TicketExec8304.sameWalletTokens8304(it.tokens, walletMints) && now - it.observedAtMs in 0L..60_000L }
        } catch (_: Throwable) { null }
        zeroSeen9973.keys.retainAll(status.openPositions.mapTo(HashSet()) { it.mint })
        for (ts in status.openPositions.toList()) {
            val pair = walletMints[ts.mint]
            val walletUi = pair?.first ?: 0.0
            if (walletUi > 0.0) { zeroSeen9973.remove(ts.mint); continue }
            if (partial7374) continue
            if (!zeroProven9973(zeroSeen9973, ts.mint, evidence9973?.observedAtMs, ts.position.entryTime)) continue
            // Wallet has zero — but defer if a sell verification is in flight
            // and TradeVerifier hasn't yet reached a terminal state.
            if (LiveTradeLogStore.isTerminallyResolved(
                    tradeKey = "RECONCILE_${ts.mint.take(16)}",
                    sig = null,
                ) ||
                LiveTradeLogStore.isTerminallyResolved(tradeKey = ts.mint, sig = null)
            ) continue

            // Zero wallet, no terminal yet — close the position via reconciler.
            ts.position = ts.position.copy(qtyToken = 0.0)
            knownMints.remove(ts.mint)
            LiveTradeLogStore.log(
                tradeKey = "RECONCILE_${ts.mint.take(16)}",
                mint = ts.mint, symbol = ts.symbol, side = "SELL",
                phase = LiveTradeLogStore.Phase.POSITION_CLOSED_BY_WALLET_ZERO,
                message = "🧹 Wallet shows 0 ${ts.symbol} — closing position via reconciler",
            )
            changes++
        }

        if (changes > 0) {
            ErrorLogger.info(TAG, "✅ Reconcile pass: $changes change(s) | wallet has ${walletMints.size} mints | tracker has ${status.openPositionCount} open")
        }

        // V5.9.495z7 — wallet-truth digest (operator-requested improvement).
        // One-line snapshot every 60s so the operator gets a single-glance
        // proof that on-chain state, the position store, and the V3 known-mint
        // registry are aligned. The instant drift creeps back in this line
        // surfaces it.
        val nowDigest = System.currentTimeMillis()
        if (nowDigest - lastDigestMs.get() >= 60_000L) {
            lastDigestMs.set(nowDigest)
            val walletCount = walletMints.size
            val openCount = status.openPositionCount
            val knownCount = knownMints.size
            val drift = kotlin.math.abs(walletCount - openCount) + kotlin.math.abs(walletCount - knownCount)
            ErrorLogger.info(
                TAG,
                "🔄 Wallet truth: $walletCount mints held · $openCount tracked open · $knownCount in registry · drift=$drift"
            )
        }
        return changes
    }

    /**
     * Public helper — true if this mint is currently held in the wallet OR
     * tracked as an open position. Used by V3 eligibility / ALREADY_OPEN
     * gates to avoid the positions=0 + ALREADY_OPEN drift bug.
     */
    fun isHeldOrOpen(status: BotStatus, mint: String): Boolean {
        if (mint.isBlank()) return false
        val ts = status.tokens[mint]
        if (ts != null && ts.position.isOpen) return true
        return knownMints.contains(mint)
    }

    /**
     * V5.9.495z6 — Exposed for V3 ExposureGuard.isTokenAlreadyOpen() so the
     * V3 eligibility check can see wallet-recovered orphans even when the
     * V3-local openMints set has drifted out of sync.
     */
    fun knownMintContains(mint: String): Boolean = knownMints.contains(mint)

    private fun recoverOrphanPosition(
        status: BotStatus,
        mint: String,
        uiAmount: Double,
        existing: TokenState?,
    ) {
        // Use existing TokenState if present (preserves symbol, history, etc.),
        // else create a minimal stub keyed by mint with the mint as a fallback symbol.
        val ts = existing ?: TokenState(
            mint = mint,
            symbol = "RECOVERED_${mint.take(6)}",
            name = "Wallet Recovered",
        ).also {
            synchronized(status.tokens) { status.tokens[mint] = it }
        }
        // V5.0.6076 — METADATA REUNIFICATION (operator P0: "recovered positions
        // show up with invalid entry prices and end up in WALLET_RECOVERED
        // lane"). The durable PositionPersistence store is now the PRIMARY
        // source for orphan recovery; the zero-basis wallet-scan stub is the
        // FALLBACK only. If a saved row exists for this mint, restore the
        // ORIGINAL entry price, cost basis, lane, score and timestamps.
        val saved6076 = try { PositionPersistence.loadPositions()[mint] } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        if (saved6076 != null && saved6076.entryPrice > 0.0 && saved6076.costSol > 0.0 && !saved6076.isPaperPosition) {
            ts.position = Position(
                qtyToken = uiAmount,
                entryPrice = saved6076.entryPrice,
                entryTime = saved6076.entryTime.takeIf { it > 0L } ?: now,
                costSol = saved6076.costSol,
                highestPrice = maxOf(saved6076.highestPrice, saved6076.entryPrice),
                lowestPrice = saved6076.lowestPrice.takeIf { it > 0.0 } ?: saved6076.entryPrice,
                entryPhase = saved6076.entryPhase.ifBlank { "RESTORED" },
                entryScore = saved6076.entryScore,
                isPaperPosition = false,
                tradingMode = saved6076.tradingMode.ifBlank { "STANDARD" },
                tradingModeEmoji = saved6076.tradingModeEmoji.ifBlank { "💾" },
                pendingVerify = false,
            )
            try {
                ForensicLogger.lifecycle(
                    "ORPHAN_RECOVERY_METADATA_REUNIFIED_6076",
                    "mint=${mint.take(10)} symbol=${ts.symbol} lane=${saved6076.tradingMode} entry=${saved6076.entryPrice} cost=${saved6076.costSol} — original lane/basis restored, not WALLET_RECOVERED",
                )
                PipelineHealthCollector.labelInc("ORPHAN_RECOVERY_METADATA_REUNIFIED_6076")
            } catch (_: Throwable) {}
        } else {
        // Use last known price if available, else 0 (lastPrice will be filled
        // by the regular price feed loop next tick and PnL will reflect from
        // there). Entry price is unknown — operator spec says "mark unknown"
        // by leaving entryPrice=0; this keeps PnL math safe (we treat 0 entry
        // as "do not compute %" in checkProfitLock / strict SL).
        val recoveredEntry = if (ts.lastPrice > 0.0) ts.lastPrice else 0.0
        ts.position = Position(
            qtyToken = uiAmount,
            entryPrice = recoveredEntry,
            entryTime = now,
            costSol = 0.0,           // unknown — recovery doesn't know cost
            highestPrice = recoveredEntry,
            lowestPrice = recoveredEntry,
            entryPhase = "WALLET_RECOVERED",
            entryScore = 0.0,
            isPaperPosition = false,
            tradingMode = "WALLET_RECOVERED",
            tradingModeEmoji = "🔄",
            pendingVerify = false,
        )
        }
        knownMints.add(mint)
        // V5.0.4104 — Wave D: 15-min recovered-hold-grace per operator spec.
        // Suppresses non-emergency sells while the bot gathers price proof
        // and decides whether to manage or exit the recovered inventory.
        try { RecoveredHoldGuard.markRecovered(mint) } catch (_: Throwable) { }
        LiveTradeLogStore.log(
            tradeKey = "RECONCILE_${mint.take(16)}",
            mint = mint, symbol = ts.symbol, side = "BUY",
            phase = LiveTradeLogStore.Phase.OPEN_POSITION_RECOVERED_FROM_WALLET,
            message = "🆘 Recovered orphan: ${ts.symbol} qty=$uiAmount mint=${mint.take(16)}… entry=${if (ts.position.entryPrice > 0) ts.position.entryPrice else "unknown"} lane=${ts.position.tradingMode}",
            tokenAmount = uiAmount,
        )
        ErrorLogger.warn(
            TAG,
            "🆘 RECOVERED orphan position: ${ts.symbol} qty=$uiAmount mint=${mint.take(16)}…"
        )
    }
}
