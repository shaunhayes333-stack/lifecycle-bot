package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient

import android.content.Context
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.ConfigStore
import com.lifecyclebot.data.Trade
import com.lifecyclebot.network.SolanaWallet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

// ── Wallet state ──────────────────────────────────────────────────────────────

enum class WalletConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class WalletState(
    val connectionState: WalletConnectionState = WalletConnectionState.DISCONNECTED,
    val publicKey: String = "",
    val solBalance: Double = 0.0,
    val balanceUsd: Double = 0.0,       // SOL balance × SOL/USD price
    val solPriceUsd: Double = 0.0,
    val errorMessage: String = "",
    // P&L tracking
    val totalTrades: Int = 0,
    val winningTrades: Int = 0,
    val losingTrades: Int = 0,
    val totalPnlSol: Double = 0.0,
    val totalPnlPct: Double = 0.0,
    val bestTradePnl: Double = 0.0,
    val worstTradePnl: Double = 0.0,
    val pnlHistory: List<PnlPoint> = emptyList(),  // for chart
    val lastRefreshed: Long = 0L,
    val treasurySol: Double = 0.0,
    val treasuryUsd: Double = 0.0,
    val highestMilestoneName: String = "",
    val nextMilestoneUsd: Double = 0.0,
) {
    val isConnected get() = connectionState == WalletConnectionState.CONNECTED
    val shortKey get() = if (publicKey.length >= 12)
        "${publicKey.take(6)}…${publicKey.takeLast(4)}" else publicKey
    val winRate get() = if (totalTrades > 0)
        (winningTrades.toDouble() / totalTrades * 100).toInt() else 0
}

data class PnlPoint(
    val tradeIndex: Int,
    val cumulativePnlSol: Double,
    val ts: Long,
    val isBuy: Boolean,
    val isWin: Boolean,
)

// ── Manager ───────────────────────────────────────────────────────────────────

class WalletManager private constructor(private val ctx: Context) {

    private val _state = MutableStateFlow(WalletState())
    val state: StateFlow<WalletState> = _state

    @Volatile private var wallet: SolanaWallet? = null
    private val reads get() = EfficiencyLayer.walletReads
    private var currentRpcUrl: String = ""
    
    // Fallback public RPC endpoints (free, no API key needed)
    companion object {
        @Volatile var lastKnownSolPrice: Double = 0.0
        @Volatile private var lastObservedSolAt8163: Long = 0L
        /**
         * V5.0.8512 — an observation stamped AFTER the caller's clock read is fresh, not unknown. Pyth Hermes notes a rate
         * every ~400 ms, while callers capture `nowMs` once per batch (the off-watch label batch averaged 2.3 s, max 16 s):
         * `nowMs - observedAt` was negative for nearly every such batch, so `in 0..300_000` answered 0.0 and the labeler
         * dropped the curve mark (8511 report: markNoSolRate8508=5149, curve marks 1543 seen / 75 used, labels 33 % priced).
         * Age is now `nowMs - observedAt <= 300 s`, accepting an observation up to [SOL_PRICE_FUTURE_SKEW_MS_8512] newer than
         * the caller's clock; older than 5 minutes is still unknown and still refused.
         */
        fun freshSolPrice8163(nowMs: Long = System.currentTimeMillis()): Double {
            val fresh = lastKnownSolPrice.takeIf { it.isFinite() && it > 0.0 && solPriceFresh8512(nowMs, lastObservedSolAt8163) } ?: 0.0
            if (fresh <= 0.0) refreshStaleSol8543(nowMs)
            return fresh
        }

        /**
         * V5.0.8543 — a stale rate asks the fetch chain (CoinGecko / Binance / Jupiter) in the background, at most every 30 s.
         * 8542: markNoSolRate8508=1,092 curve marks and chainHistory NO_SOL_RATE=186 dropped while the Pyth stream was quiet:
         * nothing re-fetched the rate between wallet refreshes. Unknown stays unknown for this read; the next one is fresh.
         */
        private val solRefreshAt8543 = java.util.concurrent.atomic.AtomicLong(0L)
        private fun refreshStaleSol8543(nowMs: Long) {
            val last = solRefreshAt8543.get()
            if (nowMs - last < 30_000L || !solRefreshAt8543.compareAndSet(last, nowMs)) return
            val ctx = try { com.lifecyclebot.AATEApp.appContextOrNull() } catch (_: Throwable) { null } ?: return
            try {
                Thread({ try { getInstance(ctx).fetchSolPrice() } catch (_: Throwable) {} }, "sol-refresh-8543").apply { isDaemon = true }.start()
            } catch (_: Throwable) {}
        }

        internal const val SOL_PRICE_FUTURE_SKEW_MS_8512 = 60_000L

        /**
         * V5.0.8580 — the rate a forward LABEL may use: the 5-minute fresh rate, else the last observed rate up to
         * [SOL_PRICE_LABEL_MAX_AGE_MS_8580] old (counted SOL_RATE_LABEL_AGED_8580, the fetch chain asked). A label compares
         * two marks of the same coin converted at nearly the same rate, so a 30-minute-old SOL/USD moves the net by well under
         * one percent; 8577 device run: markNoSolRate8508=1,770 curve / tape / vault marks dropped and 760 of 921 due labels
         * unpriced while the fetch chain (CoinGecko, Binance, Jupiter) was failing. Execution keeps [freshSolPrice8163].
         */
        const val SOL_PRICE_LABEL_MAX_AGE_MS_8580 = 30L * 60_000L
        fun labelSolPrice8580(nowMs: Long = System.currentTimeMillis()): Double {
            val fresh = freshSolPrice8163(nowMs)
            if (fresh > 0.0) return fresh
            val px = lastKnownSolPrice
            val at = lastObservedSolAt8163
            if (!px.isFinite() || px <= 0.0 || at <= 0L || nowMs - at !in 0L..SOL_PRICE_LABEL_MAX_AGE_MS_8580) return 0.0
            try { PipelineHealthCollector.labelInc("SOL_RATE_LABEL_AGED_8580") } catch (_: Throwable) {}
            return px
        }

        /** Pure: the rate observed at [observedAtMs] is fresh at [nowMs] (at most 5 minutes old, or newer than the read). */
        internal fun solPriceFresh8512(nowMs: Long, observedAtMs: Long): Boolean =
            observedAtMs > 0L && nowMs - observedAtMs in -SOL_PRICE_FUTURE_SKEW_MS_8512..300_000L

        /**
         * V5.0.7042 §THE_RATE_WAS_OBSERVED_AND_THEN_FORGOTTEN_EVERY_LAUNCH.
         *
         * lastKnownSolPrice starts at 0.0 on every process start and only warms
         * once a fetch lands. Nothing persisted it, so "last known" was only
         * ever last known WITHIN a session.
         *
         * That was survivable until V5.0.7029 made the sell path refuse to
         * convert USD marks to SOL without a trustworthy rate — correctly, since
         * booking USD as SOL is the defect that cost 92 SOL of fictional profit.
         * But the operator's 5.0.7040 capture shows what refusing costs when the
         * rate is simply cold:
         *
         *   PROCEEDS_SOL_UNCONVERTIBLE_7029             163
         *   PAPER_PROFIT_LOCK_DECLINED_UNCONVERTIBLE_7029  122
         *   PAPER_PARTIAL_DECLINED_UNCONVERTIBLE_7029       11
         *
         * 122 profit locks declined in 161 seconds. I stopped the bot inventing
         * proceeds and in exchange stopped it banking them, which is its own
         * kind of wrong.
         *
         * The repair is NOT to invent a rate — fetchSolPrice's 140.0 last resort
         * is deliberately never written here, because a hardcoded number sitting
         * in a field called "last known" would read as an observation and is
         * exactly the class of defect this session has spent its time removing.
         * What is persisted is a rate this device actually OBSERVED, with the
         * time it was observed, so a cold start begins from real evidence rather
         * than from zero.
         */
        private const val PREFS_SOL_7042 = "aate_sol_price_7042"
        private const val KEY_SOL_PRICE_7042 = "last_observed_sol_usd"
        private const val KEY_SOL_PRICE_AT_7042 = "last_observed_at_ms"
        /** Beyond this an observation is too old to price a sale from. */
        private const val SOL_PRICE_MAX_AGE_MS_7042 = 5L * 60L * 1000L

        @Volatile private var solPrefs7042: android.content.SharedPreferences? = null

        /**
         * V5.0.8541 — the rate (and when) this device last observed before the process started, read once at restore and
         * never overwritten by later observations. ChainHistoryMark8541 prices a horizon inside the downtime only when this
         * and the fresh rate agree (no rate is invented for a time the app did not see).
         */
        @Volatile var bootPriorSol8541: Pair<Double, Long>? = null
            private set

        /**
         * Record a rate this device really saw. Only called from the fetch
         * chain's genuine successes, never from its fallback.
         */
        fun noteObservedSolPrice7042(price: Double, observedAtMs: Long = System.currentTimeMillis()) {
            // V5.0.8512 — Pyth publish_time can lead the device clock by a little skew; it is clamped to now, not dropped.
            val nowObs8512 = System.currentTimeMillis()
            if (!price.isFinite() || price !in 50.0..1000.0 || nowObs8512 - observedAtMs !in -SOL_PRICE_FUTURE_SKEW_MS_8512..120_000L) return
            val at8512 = minOf(observedAtMs, nowObs8512)
            if (at8512 < lastObservedSolAt8163) return
            lastKnownSolPrice = price
            lastObservedSolAt8163 = at8512
            try { com.lifecyclebot.engine.truth.LaunchHour8628.rate9291(price, at8512) } catch (_: Exception) {}
            try { SolRateHistory8543.note8543(price, at8512) } catch (_: Throwable) {}   // V5.0.8543
            try {
                solPrefs7042?.edit()
                    ?.putFloat(KEY_SOL_PRICE_7042, price.toFloat())
                    ?.putLong(KEY_SOL_PRICE_AT_7042, observedAtMs)
                    ?.apply()
            } catch (_: Throwable) {}
        }

        /**
         * Restore the last observed rate at process start. Refuses an
         * observation older than a day: a stale rate is still a guess, and the
         * guard would rather decline than price a sale from one.
         */
        fun restoreObservedSolPrice7042(ctx: Context) {
            try {
                val p = ctx.applicationContext.getSharedPreferences(PREFS_SOL_7042, Context.MODE_PRIVATE)
                solPrefs7042 = p
                if (bootPriorSol8541 == null) bootPriorSol8541 = p.getFloat(KEY_SOL_PRICE_7042, 0f).toDouble()
                    .takeIf { it in 50.0..1000.0 }?.let { it to p.getLong(KEY_SOL_PRICE_AT_7042, 0L) }?.takeIf { it.second > 0L }
                if (freshSolPrice8163() > 0.0) return
                val v = p.getFloat(KEY_SOL_PRICE_7042, 0f).toDouble()
                val at = p.getLong(KEY_SOL_PRICE_AT_7042, 0L)
                val ageMs = System.currentTimeMillis() - at
                if (v in 50.0..1000.0 && at > 0L && ageMs in 0..SOL_PRICE_MAX_AGE_MS_7042) {
                    lastKnownSolPrice = v
                    lastObservedSolAt8163 = at
                    try {
                        PipelineHealthCollector.labelInc("SOL_PRICE_RESTORED_7042")
                        ForensicLogger.lifecycle(
                            "SOL_PRICE_RESTORED_7042",
                            "solUsd=$v ageMin=${ageMs / 60000L} " +
                                "note=observed_rate_not_a_fallback_constant",
                        )
                    } catch (_: Throwable) {}
                } else if (at > 0L) {
                    try { PipelineHealthCollector.labelInc("SOL_PRICE_RESTORE_TOO_STALE_7042") } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }
        
        // Public RPC fallbacks (no API key required)
        // User should configure their own premium RPC (Helius, QuickNode) for better performance
        // These are sorted by reliability - Helius free tier is best
        // V5.9.1524 — paid Helius key as the FIRST fallback so a primary-RPC
        // blip never silently downgrades broadcast to the rate-limited free tier
        // (root cause of stuck sells). Falls back to the legacy free key only if
        // the paid key somehow fails to decode.
        // V5.0.6051 — expanded free public RPC fallback fleet. Operator report
        // 2026-07-03 showed HELIUS_RATE_LIMIT_429 ("max usage") + cycle stalls
        // to 133s while paid Helius was 429'd. Added 5 more free/no-auth
        // public RPCs so the fallback chain has multiple layers to survive
        // any single-provider quota exhaustion.
        // V5.0.6065 — API REDUNDANCY EXPLOSION. Operator directive: "there
        // should never be a downgraded api issue." Added 5 more free/no-auth
        // Solana RPC endpoints so a single-provider 429 becomes invisible.
        // Total fallback layers: 12 -> 17. All new endpoints are keyless and
        // documented as public (BlastAPI, BlockPI, OmniaTech, Jito, BlockEden).
        // V5.0.6685 — compatibility surface only. Credentialed providers
        // are resolved from encrypted runtime config by RuntimeProviderAuthority6685.
        // Never manufacture Helius/Alchemy URLs from blank DefaultKeys.
        val FALLBACK_RPCS: List<String> get() = RuntimeProviderAuthority6685.PUBLIC_SOLANA_RPCS

        

        private fun sanitizeWalletRpcUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.equals("https://solana.public-rpc.com", ignoreCase = true) ||
                trimmed.contains("solana.public-rpc.com", ignoreCase = true)) {
                try { ForensicLogger.lifecycle("WALLET_RPC_ENDPOINT_SKIPPED_BAD_TLS", "endpoint=solana.public-rpc.com action=use_fallback_rpc") } catch (_: Throwable) {}
                return ""
            }
            return trimmed
        }

        // SINGLETON: One wallet manager for the entire app
        @Volatile private var INSTANCE: WalletManager? = null

        /** One uncached balance observation per accepted live leg. No trade amount is credited locally. */
        internal fun onSettledWalletLeg() {
            val manager = INSTANCE ?: return
            val generation = BotRuntimeController.currentGeneration()
            fun current() = RuntimeModeAuthority.isLive() && BotRuntimeController.isLiveGeneration(generation)
            if (!current()) return
            val read = synchronized(manager.reads) {
                val owner = manager.wallet ?: return
                manager.reads.afterFill(owner)
            }
            GlobalScope.launch(Dispatchers.IO) {
                val owner = read.owner as SolanaWallet
                if (!current() || manager.wallet !== owner) return@launch
                val sol = try { owner.getSolBalanceOf7694(owner.publicKeyB58) } catch (_: Exception) { null }
                if (sol == null) {
                    // A lost first poll should not strand all lanes until the next service cycle.
                    kotlinx.coroutines.delay(300L)
                    if (current() && manager.reads.current(read, manager.wallet)) manager.refreshBalance(force = true)
                    return@launch
                }
                synchronized(manager.reads) {
                    if (!current() || manager.state.value.publicKey != owner.publicKeyB58) return@synchronized
                    manager.reads.publish(read, manager.wallet, sol, System.currentTimeMillis()) {
                        val old = manager._state.value
                        manager._state.value = old.copy(solBalance = it.sol, balanceUsd = it.sol * old.solPriceUsd, lastRefreshed = it.atMs)
                        BotService.status.walletSol = it.sol
                    }
                }
            }
        }

        /** Only a settled live leg can leave an account waiting for a fresh balance. */
        internal fun liveBuyBalancePending(): Boolean {
            val manager = INSTANCE ?: return false
            return synchronized(manager.reads) { manager.reads.pending(manager.wallet) } && RuntimeModeAuthority.isLive()
        }

        /** For a report, missing or pre-fill cash stays unknown. Never fall back to a past sizing decision. */
        internal fun reportBalance(nowMs: Long): Double? {
            val manager = INSTANCE ?: return null
            return synchronized(manager.reads) {
                manager.reads.cached(manager.wallet, nowMs)?.sol?.takeIf { it == BotService.status.walletSol }
            }
        }
        
        fun getInstance(ctx: Context): WalletManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WalletManager(ctx.applicationContext).also {
                    INSTANCE = it
                    // V5.0.7042 — warm the rate from the last real observation
                    // before anything tries to price a sale with it.
                    restoreObservedSolPrice7042(ctx)
                }
            }
        }

        /**
         * V5.0.6395 — context-free accessor for the current wallet pubkey.
         * Returns "" when no wallet is initialised. Safe from any thread.
         * Callers that need Position identity (canonicalId = wallet+network+mint)
         * use this so the fill ledger positionId matches across BUY and SELL.
         */
        fun currentPubkey(): String = INSTANCE?._state?.value?.publicKey.orEmpty()
        
        /**
         * V5.7.3: Get wallet from singleton instance (no context required)
         * Used by perps system for live transaction signing
         */
        fun getWallet(): SolanaWallet? = INSTANCE?.getWallet()

        /** V5.9.1502 — cached live SOL balance from the singleton state, for
         *  static callers (e.g. treasury sweep floor) that have no instance. */
        fun cachedSolBalance(): Double = try { INSTANCE?.state?.value?.solBalance ?: 0.0 } catch (_: Throwable) { 0.0 }
        
        /**
         * CRITICAL FIX: Attempt to reconnect wallet using saved credentials.
         * Called when wallet is null during a sell attempt.
         * Returns the reconnected SolanaWallet or null if reconnect fails.
         * 
         * Uses the singleton's internal context - no need to pass context.
         */
        fun attemptReconnect(): SolanaWallet? {
            val instance = INSTANCE
            if (instance == null) {
                ErrorLogger.warn("Wallet", "❌ attemptReconnect: WalletManager not initialized")
                return null
            }
            
            ErrorLogger.info("Wallet", "🔄 attemptReconnect: Checking for saved credentials...")
            
            return try {
                // Get saved config with credentials using instance's context
                val config = ConfigStore.load(instance.ctx)
                val savedKey = config.privateKeyB58
                val savedRpc = RuntimeProviderAuthority6685.preferredRpc(config.rpcUrl, instance.ctx)
                
                if (savedKey.isBlank()) {
                    ErrorLogger.warn("Wallet", "❌ attemptReconnect: No saved private key")
                    return null
                }
                
                ErrorLogger.info("Wallet", "🔄 attemptReconnect: Found saved key, attempting reconnect...")
                
                // Try to connect using the singleton instance
                val success = instance.connect(savedKey, savedRpc)
                
                if (success) {
                    ErrorLogger.info("Wallet", "✅ attemptReconnect: SUCCESS!")
                    instance.getWallet()
                } else {
                    ErrorLogger.warn("Wallet", "❌ attemptReconnect: Connect failed")
                    null
                }
            } catch (e: Exception) {
                ErrorLogger.error("Wallet", "❌ attemptReconnect exception: ${e.message}")
                null
            }
        }
    }

    // ── multi-chain wallet generation ─────────────────────────────────

    /**
     * Creates one deterministic multi-chain wallet and stores its recovery
     * material in the encrypted wallet vault. Existing imported Solana wallets
     * are not replaced; the caller must explicitly choose this operation.
     */
    fun generateMultiChainWallet(passphrase: String = ""): MultiChainWalletGenerator6546.GeneratedWallet {
        val generated = MultiChainWalletGenerator6546.generate(passphrase = passphrase)
        MultiChainWalletVault6546.save(ctx, generated)
        return generated
    }

    /** Returns the encrypted multi-chain wallet, if one has been generated. */
    fun loadMultiChainWallet(): MultiChainWalletVault6546.StoredWallet? =
        MultiChainWalletVault6546.load(ctx)

    /**
     * Promotes the staged recovery wallet to the sole main signer only after
     * the operator has acknowledged backup. Existing connected/imported keys
     * are never overwritten by this method.
     */
    fun activateStagedMultiChainAsMain(rpcUrl: String = ""): Boolean {
        val current = ConfigStore.load(ctx)
        check(current.privateKeyB58.isBlank()) {
            "MAIN_WALLET_ALREADY_CONFIGURED_MIGRATION_REQUIRED"
        }
        val activated = MultiChainWalletVault6546.confirmBackupAndActivate(ctx)
        val chosenRpc = RuntimeProviderAuthority6685.preferredRpc(rpcUrl, ctx)
        if (!connect(activated.solanaPrivateKeyB58, chosenRpc)) return false
        ConfigStore.save(ctx, current.copy(
            privateKeyB58 = activated.solanaPrivateKeyB58,
            rpcUrl = chosenRpc,
            walletAddress = activated.solanaAddress,
        ))
        try {
            ForensicLogger.lifecycle(
                "MULTICHAIN_MAIN_WALLET_ACTIVATED_6645",
                "solana=${activated.solanaAddress.take(12)} evm=${activated.ethereumAddress.take(12)} btc=${activated.bitcoinAddress.take(12)} backupConfirmed=true",
            )
        } catch (_: Throwable) {}
        return true
    }

    // ── connect / disconnect ──────────────────────────────────────────

    fun connect(privateKeyB58: String, rpcUrl: String): Boolean {
        ErrorLogger.info("Wallet", "connect() called; resolving runtime RPC authority")
        val previousWallet = wallet
        val previousState = _state.value
        _state.value = previousState.copy(
            connectionState = WalletConnectionState.CONNECTING,
            errorMessage = "",
        )

        if (privateKeyB58.isBlank()) {
            val msg = "Private key is empty"
            ErrorLogger.warn("Wallet", msg)
            _state.value = if (previousWallet != null) previousState.copy(errorMessage = msg)
                else WalletState(connectionState = WalletConnectionState.ERROR, errorMessage = msg)
            return false
        }

        val rpcsToTry = RuntimeProviderAuthority6685.rpcCandidates(rpcUrl, ctx)
        if (rpcsToTry.isEmpty()) {
            val msg = "No usable Solana RPC endpoints configured"
            _state.value = if (previousWallet != null) previousState.copy(errorMessage = msg)
                else WalletState(connectionState = WalletConnectionState.ERROR, errorMessage = msg)
            return false
        }

        // V5.0.6685 — validate signer exactly once, outside all network/price
        // try/catch blocks. An RPC/price IllegalArgumentException can never be
        // misreported as an invalid private key, and a mistyped replacement key
        // never destroys an already-connected funded wallet.
        val pubkey = try {
            SolanaWallet(privateKeyB58, rpcsToTry.first()).publicKeyB58
        } catch (e: IllegalArgumentException) {
            ErrorLogger.warn("Wallet", "Signer validation failed: ${e.message}")
            val msg = "Invalid private key format"
            _state.value = if (previousWallet != null) previousState.copy(errorMessage = msg)
                else WalletState(connectionState = WalletConnectionState.ERROR, errorMessage = msg)
            return false
        } catch (e: Throwable) {
            val msg = "Wallet signer initialization failed: ${e.message ?: e.javaClass.simpleName}"
            ErrorLogger.error("Wallet", msg, e)
            _state.value = if (previousWallet != null) previousState.copy(errorMessage = msg)
                else WalletState(connectionState = WalletConnectionState.ERROR, errorMessage = msg)
            return false
        }

        var lastError = "Unknown RPC error"
        for (tryRpc in rpcsToTry) {
            try {
                val candidate = SolanaWallet(privateKeyB58, tryRpc)
                // One endpoint, one probe. WalletManager owns connect-time failover;
                // SolanaWallet must not recursively walk the whole fallback fleet.
                val testBalance = candidate.getSolBalancePrimaryOnly6685()

                currentRpcUrl = tryRpc
                synchronized(reads) {
                    reads.accountChanged()
                    wallet = candidate
                }
                // V5.0.8085 — a restart with unresolved signed transactions resumes their finality reads now.
                candidate.restoreSignedLedger8085()

                // Price discovery is presentation/accounting enrichment, not signer
                // connectivity. Never disconnect a valid wallet because CoinGecko/
                // another SOL/USD source is temporarily unavailable.
                var solPrice = lastKnownSolPrice.takeIf { it in 50.0..1000.0 } ?: 0.0
                try {
                    val fresh = fetchSolPrice()
                    if (fresh in 50.0..1000.0) {
                        solPrice = fresh
                        lastKnownSolPrice = fresh
                    }
                } catch (priceErr: Throwable) {
                    ErrorLogger.debug("Wallet", "SOL price refresh non-fatal: ${priceErr.message}")
                }

                synchronized(reads) {
                    if (wallet !== candidate) return false
                    _state.value = previousState.copy(
                        connectionState = WalletConnectionState.CONNECTED,
                        publicKey = pubkey,
                        solBalance = testBalance,
                        balanceUsd = testBalance * solPrice,
                        solPriceUsd = solPrice,
                        lastRefreshed = System.currentTimeMillis(),
                        errorMessage = "",
                    )
                }
                try {
                    ForensicLogger.lifecycle(
                        "WALLET_CONNECTED_RUNTIME_RPC_6685",
                        "pubkey=${pubkey.take(12)} provider=${if (tryRpc.contains("helius", true)) "helius" else "fallback"} balanceRead=true",
                    )
                    PipelineHealthCollector.labelInc("WALLET_CONNECTED_RUNTIME_RPC_6685")
                } catch (_: Throwable) {}
                try { TreasuryManager.handleWalletChange(ctx, pubkey) }
                catch (e: Throwable) { ErrorLogger.warn("Wallet", "treasury wallet-change hook failed: ${e.message}") }
                return true
            } catch (e: Throwable) {
                lastError = e.message ?: e.javaClass.simpleName
                ErrorLogger.warn(
                    "Wallet",
                    "RPC connect probe failed provider=${if (tryRpc.contains("helius", true)) "helius" else "fallback"}: ${lastError.take(120)}",
                )
            }
        }

        val msg = "All ${rpcsToTry.size} RPC endpoints failed: ${lastError.take(120)}"
        ErrorLogger.error("Wallet", msg + if (previousWallet != null) " — preserving previous wallet" else "")
        _state.value = if (previousWallet != null) previousState.copy(errorMessage = msg)
            else WalletState(connectionState = WalletConnectionState.ERROR, errorMessage = msg)
        return false
    }

    fun disconnect() = synchronized(reads) {
        reads.accountChanged()
        wallet = null
        currentRpcUrl = ""
        _state.value = WalletState(connectionState = WalletConnectionState.DISCONNECTED)
    }

    fun getWallet(): SolanaWallet? = wallet
    
    fun getCurrentRpcUrl(): String = currentRpcUrl

    // ── balance refresh ───────────────────────────────────────────────

    internal fun publishCurrentBalance(write: (Double) -> Unit): Double? = synchronized(reads) {
        val fresh = reads.cached(wallet, System.currentTimeMillis()) ?: return@synchronized null
        fresh.sol.also(write)
    }

    suspend fun refreshBalance(force: Boolean = false) {
        val w = wallet ?: return
        val read = reads.begin(w)
        try {
            val cached = if (force) null else reads.cached(w, System.currentTimeMillis())
            val solBal = cached?.sol ?: withContext(Dispatchers.IO) {
                // A fill can land while the shorter planner cache is still warm.
                if (!force && !reads.pending(w)) w.getSolBalance()
                else w.getSolBalanceOf7694(w.publicKeyB58) ?: error("No wallet balance returned")
            }
            val observedAt = cached?.atMs ?: System.currentTimeMillis()
            val cachedPrice = if (force) null else EfficiencyLayer.getCachedPrice()
            val solPrice = cachedPrice?.solPriceUsd ?: withContext(Dispatchers.IO) { fetchSolPrice() }
                .also { EfficiencyLayer.updatePriceCache(it) }
            if (solPrice in 50.0..1000.0) WalletManager.lastKnownSolPrice = solPrice
            synchronized(reads) {
                if (_state.value.publicKey != w.publicKeyB58) return
                fun update(fresh: WalletReadWindow.Balance) {
                    if (reads.pending(w) && RuntimeModeAuthority.isLive()) BotService.status.walletSol = fresh.sol
                    _state.value = _state.value.copy(
                        solBalance = fresh.sol,
                        balanceUsd = fresh.sol * solPrice,
                        solPriceUsd = solPrice,
                        lastRefreshed = fresh.atMs,
                        treasurySol = TreasuryManager.treasurySol,
                        treasuryUsd = TreasuryManager.treasurySol * solPrice,
                        highestMilestoneName = TreasuryManager.MILESTONES.getOrNull(TreasuryManager.highestMilestoneHit)?.label ?: "—",
                        nextMilestoneUsd = TreasuryManager.MILESTONES.getOrNull(TreasuryManager.highestMilestoneHit + 1)?.thresholdUsd ?: 0.0,
                    )
                }
                if (cached != null) {
                    if (reads.cached(wallet, System.currentTimeMillis()) !== cached) return
                    update(cached)
                } else if (!reads.publish(read, wallet, solBal, observedAt, ::update)) return
            }
            if (cached != null && cachedPrice != null) return
            ErrorLogger.info("Wallet", "Balance refresh complete: $solBal SOL ($${"%.2f".format(solBal * solPrice)})")
            // V5.0.6256 — feed live wallet balance into the MEME compound
            // target tracker. Operator directive: "meme trader must target
            // 2x-5x live wallet balance growth compound daily".
            try { com.lifecyclebot.engine.MemeCompoundTarget6256.observeLiveWallet(solBal) } catch (_: Throwable) {}
            // V5.0.6304 — also feed the paper compound basis so the meme
            // compound target actually engages in paper mode (operator report
            // 2026-07 showed start=0/progress=0). Uses RealizedWalletCompounding's
            // clean cumulative PnL — same source the executive snapshot trusts.
            try {
                val cleanPnl = com.lifecyclebot.engine.RealizedWalletCompoundingGovernor.snapshot().cleanPnlSol
                com.lifecyclebot.engine.MemeCompoundTarget6256.observePaperBasis(cleanPnl)
            } catch (_: Throwable) {}
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Silently ignore cancellation - this is expected during bot stop
            ErrorLogger.debug("Wallet", "refreshBalance cancelled (expected during shutdown)")
        } catch (e: Exception) {
            ErrorLogger.error("Wallet", "refreshBalance FAILED: ${e.message}", e)
            synchronized(reads) {
                if (reads.current(read, wallet)) _state.value = _state.value.copy(errorMessage = "Balance refresh failed: ${e.message}")
            }
        }
    }
    
    /**
     * V4.20: Force refresh before order placement or after fill.
     * Invalidates cache and fetches fresh data.
     */
    suspend fun forceRefresh() {
        EfficiencyLayer.invalidateCaches()
        refreshBalance(force = true)
    }

    // ── SOL price (free, no key) ──────────────────────────────────────
    // Multiple fallback sources for reliability
    
    /**
     * V5.7.7: Public method to eagerly fetch SOL price on app startup.
     * Call this early in MainActivity.onCreate() so USD values display correctly.
     */
    fun refreshSolPriceEagerly() {
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val price = fetchSolPrice()
                if (price > 0) {
                    ErrorLogger.info("Wallet", "Eager SOL price fetch: \$${String.format("%.2f", price)}")
                }
            } catch (e: Exception) {
                ErrorLogger.warn("Wallet", "Eager SOL price fetch failed: ${e.message}")
            }
        }
    }

    internal fun fetchSolPrice(): Double {
        // Try CoinGecko first (most reliable)
        val coinGeckoPrice = tryCoinGecko()
        if (coinGeckoPrice > 50.0) {  // Sanity check: SOL should be > $50
            noteObservedSolPrice7042(coinGeckoPrice)
            return coinGeckoPrice
        }
        
        // Try Binance as second source
        val binancePrice = tryBinance()
        if (binancePrice > 50.0) {
            noteObservedSolPrice7042(binancePrice)
            return binancePrice
        }
        
        // Try Jupiter price API as third source
        val jupiterPrice = tryJupiter()
        if (jupiterPrice > 50.0) {
            noteObservedSolPrice7042(jupiterPrice)
            return jupiterPrice
        }
        
        // Unknown is not an observed SOL price. Preserve a real cached value;
        // callers must defer conversion when a cold start has no observation.
        ErrorLogger.warn("Wallet", "All SOL price sources failed; using observed cache if available")
        // V5.0.8418 — a failed fetch chain never erases the last OBSERVED rate: zeroing it stopped every SOL-denominated
        // mark (applyPumpTradeMark7278 returns on solUsd <= 0), wrote $0.00 on the journal export and quarantined closes.
        // Freshness is a separate question (freshSolPrice8163 / SolUsd8418 answer it for sizing); the observation stands.
        return freshSolPrice8163()
    }
    
    private fun tryCoinGecko(): Double {
        return try {
            val http = com.lifecyclebot.network.SharedHttpClient.builder()
                .connectTimeout(1, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val req  = okhttp3.Request.Builder()
                .url("https://api.coingecko.com/api/v3/simple/price?ids=solana&vs_currencies=usd&include_last_updated_at=true")
                .header("Accept", "application/json")
                .build()
            val resp = http.newCall(req).execute()
            val body = resp.body?.string() ?: return 0.0
            val json = org.json.JSONObject(body)
            val sol = json.optJSONObject("solana") ?: return 0.0
            val observed = sol.optLong("last_updated_at", 0L) * 1000L
            if (observed <= 0L || System.currentTimeMillis() - observed !in 0L..120_000L) return 0.0
            val price = sol.optDouble("usd", 0.0)
            if (price > 50.0) {
                ErrorLogger.info("Wallet", "SOL price from CoinGecko: $${String.format("%.2f", price)}")
            }
            price
        } catch (e: Exception) {
            ErrorLogger.debug("Wallet", "CoinGecko SOL price error: ${e.message}")
            0.0
        }
    }
    
    private fun tryBinance(): Double {
        return try {
            val http = com.lifecyclebot.network.SharedHttpClient.builder()
                .connectTimeout(1, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val req = okhttp3.Request.Builder()
                .url("https://api.binance.com/api/v3/ticker/price?symbol=SOLUSDT")
                .header("Accept", "application/json")
                .build()
            val resp = http.newCall(req).execute()
            val body = resp.body?.string() ?: return 0.0
            val json = org.json.JSONObject(body)
            val price = json.optString("price", "0").toDoubleOrNull() ?: 0.0
            if (price > 50.0) {
                ErrorLogger.info("Wallet", "SOL price from Binance: $${String.format("%.2f", price)}")
            }
            price
        } catch (e: Exception) {
            ErrorLogger.debug("Wallet", "Binance SOL price error: ${e.message}")
            0.0
        }
    }
    
    private fun tryJupiter(): Double {
        // V5.9.854 — price.jup.ag is DNS-dead (live probe 2026-05-18).
        // New endpoint: lite-api.jup.ag/price/v3?ids=<mint>. Schema changed too:
        //   OLD v6: {"data": {"<mint>": {"price": "X", ...}}}
        //   NEW v3: {"<mint>": {"usdPrice": X, "blockId": ..., "decimals": ...}}
        // No key required for the lite tier. Parser supports both shapes so a
        // future Jupiter rollback doesn't break us.
        return try {
            val http = com.lifecyclebot.network.SharedHttpClient.builder()
                .connectTimeout(1, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val solMint = "So11111111111111111111111111111111111111112"
            // V5.9.861 — health-aware execute
            val origUrl = "https://lite-api.jup.ag/price/v3?ids=$solMint"
            val effectiveUrl = try { com.lifecyclebot.engine.AutoEndpointMigrator.rewrite(origUrl) } catch (_: Throwable) { origUrl }
            val req = okhttp3.Request.Builder()
                .url(effectiveUrl)
                .header("Accept", "application/json")
                .build()
            val jupStart = System.currentTimeMillis()
            val resp = try {
                http.newCall(req).execute()
            } catch (e: Exception) {
                try { com.lifecyclebot.engine.ApiHealthMonitor.recordNetworkError("jupiter", e.message) } catch (_: Throwable) {}
                throw e
            }
            try { com.lifecyclebot.engine.ApiHealthMonitor.record("jupiter", resp.code, System.currentTimeMillis() - jupStart) } catch (_: Throwable) {}
            val body = resp.body?.string() ?: return 0.0
            val json = org.json.JSONObject(body)
            // V3 shape (flat, no data wrapper)
            var price = json.optJSONObject(solMint)?.optDouble("usdPrice", 0.0) ?: 0.0
            // Legacy v4/v6 fallback (in case Jupiter ever rolls back or proxies)
            if (price <= 0.0) {
                val legacyData = json.optJSONObject("data")
                price = legacyData?.optJSONObject(solMint)?.optDouble("price", 0.0) ?: 0.0
            }
            if (price > 50.0) {
                ErrorLogger.info("Wallet", "SOL price from Jupiter lite-api/v3: $${String.format("%.2f", price)}")
            }
            price
        } catch (e: Exception) {
            ErrorLogger.debug("Wallet", "Jupiter SOL price error: ${e.message}")
            0.0
        }
    }
    
    // Legacy fallback removed - now using multiple sources above

    // ── P&L calculation from trade history ───────────────────────────

    fun updatePnl(allTrades: List<Trade>) {
        val sells = allTrades.filter { it.side == "SELL" }
        if (sells.isEmpty()) {
            _state.value = _state.value.copy(
                totalTrades   = 0,
                winningTrades = 0,
                losingTrades  = 0,
                totalPnlSol   = 0.0,
                pnlHistory    = emptyList(),
            )
            return
        }

        // V5.9.849 — wallet P&L was being computed from `allTrades` which is
        // gathered from `status.tokens.values.flatMap{ it.trades }`. That map
        // shrinks: AntiChokeManager + DataPipeline evict tokens once they're
        // done. Every big win that came in early and got cleaned out of the
        // watchlist silently dropped from the wallet number — operator was
        // seeing top-bar $-175 while the Journal showed +$16,489.
        //
        // Fix: when TradeHistoryStore (the journal — persisted to disk, never
        // evicted) holds more decisive trades than the in-memory window, trust
        // it. The journal IS the source of truth (memory #126). Local pnl
        // history chart still uses `allTrades` so the curve stays animated.
        val sellsWins   = sells.count { it.pnlSol > 0 }
        val sellsLosses = sells.count { it.pnlSol < 0 }
        val sellsPnl    = sells.sumOf { it.pnlSol }
        val sellsBest   = sells.maxOfOrNull { it.pnlSol } ?: 0.0
        val sellsWorst  = sells.minOfOrNull { it.pnlSol } ?: 0.0

        val journalStats = try {
            com.lifecyclebot.engine.TradeHistoryStore.getStatsCached()
        } catch (_: Throwable) { null }

        // Prefer journal when it has *more* decisive trades than in-memory.
        // (Equal or fewer = trust in-memory — handles cold-boot before journal hydrates.)
        val useJournal = journalStats != null &&
            (journalStats.totalWins + journalStats.totalLosses) > (sellsWins + sellsLosses)
        val wins     = if (useJournal) journalStats!!.totalWins else sellsWins
        val losses   = if (useJournal) journalStats!!.totalLosses else sellsLosses
        val totalPnl = if (useJournal) journalStats!!.totalPnlSol else sellsPnl
        val best     = sellsBest    // best/worst from current window — historical extremes don't matter
        val worst    = sellsWorst
        val startSol  = allTrades.firstOrNull()?.sol ?: 1.0

        // Build cumulative P&L history for chart
        var cumulative = 0.0
        val history   = mutableListOf<PnlPoint>()
        var idx       = 0

        for (trade in allTrades.sortedBy { it.ts }) {
            if (trade.side == "SELL") {
                cumulative += trade.pnlSol
                history.add(PnlPoint(
                    tradeIndex       = idx++,
                    cumulativePnlSol = cumulative,
                    ts               = trade.ts,
                    isBuy            = false,
                    isWin            = trade.pnlSol > 0,
                ))
            } else {
                history.add(PnlPoint(
                    tradeIndex       = idx++,
                    cumulativePnlSol = cumulative,
                    ts               = trade.ts,
                    isBuy            = true,
                    isWin            = false,
                ))
            }
        }

        val totalPct = if (startSol > 0) (totalPnl / startSol) * 100.0 else 0.0

        // V5.9.849 — also reflect journal totalTrades when journal is authoritative
        val totalTradesFinal = if (useJournal)
            (journalStats!!.totalWins + journalStats.totalLosses + journalStats.totalScratches)
        else sells.size
        _state.value = _state.value.copy(
            totalTrades   = totalTradesFinal,
            winningTrades = wins,
            losingTrades  = losses,
            totalPnlSol   = totalPnl,
            totalPnlPct   = totalPct,
            bestTradePnl  = best,
            worstTradePnl = worst,
            pnlHistory    = history,
        )
    }
}
