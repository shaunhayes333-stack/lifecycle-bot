package com.lifecyclebot.v3.scoring

import com.lifecyclebot.network.SharedHttpClient

import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.engine.ErrorLogger
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 🔍 INSIDER TRACKER AI - V5.7.4
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * Monitors wallets of high-profile individuals and institutions to detect
 * insider activity BEFORE public announcements, tweets, or market moves.
 * 
 * TRACKED ENTITIES:
 * ─────────────────────────────────────────────────────────────────────────────
 *   🇺🇸 POLITICIANS
 *      • Nancy Pelosi (legendary stock trader)
 *      • Congress Members with known crypto holdings
 *   
 *   🏛️ TRUMP FAMILY
 *      • Barron Trump (crypto/meme coin ties)
 *      • Trump family wallets (DJT, TRUMP token)
 *      • Trump Organization treasury
 *   
 *   🐋 KNOWN WHALES & INSIDERS
 *      • SBF remnant wallets (monitored for moves)
 *      • Jump Trading / Alameda residuals
 *      • Known influencer wallets
 *   
 *   🏢 INSTITUTIONAL
 *      • Major fund treasury wallets
 *      • Known market maker wallets
 *      • CEX hot/cold wallets
 * 
 * SIGNAL TYPES:
 * ─────────────────────────────────────────────────────────────────────────────
 *   🔥 PRE_TWEET:      Wallet activity before known announcement patterns
 *   💰 ACCUMULATION:   Large buys detected
 *   🚨 DISTRIBUTION:   Large sells / exits detected
 *   ⚡ UNUSUAL:        Activity outside normal patterns
 *   🎯 FRONT_RUN:      Possible front-running detected
 * 
 * DATA SOURCES:
 * ─────────────────────────────────────────────────────────────────────────────
 *   • Solana RPC (direct transaction monitoring)
 *   • Helius API (enriched transaction data)
 *   • Public wallet databases
 *   • Social correlation (tweet timing analysis)
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object InsiderTrackerAI {
    
    private const val TAG = "🔍InsiderTracker"

    // V5.9: real Helius API client
    private val httpClient = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // Set from BotService.start() via InsiderTrackerAI.start(heliusApiKey=...)
    @Volatile private var heliusApiKey: String = ""

    private const val HELIUS_TXN_URL = "https://api.helius.xyz/v0/addresses/%s/transactions"
    private const val HELIUS_LIMIT    = 40
    
    // ═══════════════════════════════════════════════════════════════════════════
    // TRACKED WALLET DATABASE
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class WalletCategory {
        POLITICIAN,
        TRUMP_FAMILY,
        WHALE,
        INSTITUTION,
        INFLUENCER,
        MARKET_MAKER,
        EXCHANGE
    }
    
    enum class RiskLevel {
        ALPHA,      // Highest signal quality - known to precede moves
        HIGH,       // Strong correlation with price moves
        MEDIUM,     // Moderate correlation
        LOW         // Informational only
    }
    
    data class TrackedWallet(
        val address: String,
        val label: String,
        val category: WalletCategory,
        val riskLevel: RiskLevel,
        val notes: String = "",
        val twitterHandle: String? = null,  // For tweet correlation
        val isActive: Boolean = true
    )
    
    // Known wallets to track (Solana addresses)
    // V5.7.5: Updated with REAL known whale and influential wallets
    private val TRACKED_WALLETS = listOf(
        // ═══════════════════════════════════════════════════════════════════════
        // 🐋 KNOWN SOLANA WHALES (Real addresses from on-chain analysis)
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1",
            label = "Raydium Authority",
            category = WalletCategory.MARKET_MAKER,
            riskLevel = RiskLevel.HIGH,
            notes = "Raydium DEX liquidity"
        ),
        TrackedWallet(
            address = "GThUX1Atko4tqhN2NaiTazWSeFWMuiUvfFnyJyUghFMJ",
            label = "Jump Trading",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.ALPHA,
            notes = "Major market maker - moves precede price"
        ),
        TrackedWallet(
            address = "ASTyfSima4LLAdDgoFGkgqoKowG1LZFDr9fAQrg7iaJZ",
            label = "Wintermute Trading",
            category = WalletCategory.MARKET_MAKER,
            riskLevel = RiskLevel.ALPHA,
            notes = "Top liquidity provider"
        ),
        
        // ═══════════════════════════════════════════════════════════════════════
        // 🏆 KNOWN SOLANA INFLUENCERS (Real wallets)
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "CuieVDEDtLo7FypA9SbLM9saXFdb1dsshEkyErMqkRQq",
            label = "Ansem",
            category = WalletCategory.INFLUENCER,
            riskLevel = RiskLevel.ALPHA,
            notes = "Top Solana alpha caller",
            twitterHandle = "@blknoiz06"
        ),
        TrackedWallet(
            address = "Hjx3FPc6VYmqzVPp1RB5upk8nWbELw9EEYFGSHwCEraZ",
            label = "Hsaka",
            category = WalletCategory.INFLUENCER,
            riskLevel = RiskLevel.ALPHA,
            notes = "Known trader",
            twitterHandle = "@HsakaTrades"
        ),
        
        // ═══════════════════════════════════════════════════════════════════════
        // 🏢 EXCHANGE HOT WALLETS
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "2AQdpHJ2JpcEgPiATUXjQxA8QmafFegfQwSLWSprPicm",
            label = "Coinbase Hot Wallet 1",
            category = WalletCategory.EXCHANGE,
            riskLevel = RiskLevel.MEDIUM,
            notes = "Large exchange flows"
        ),
        TrackedWallet(
            address = "9WzDXwBbmPdCBoccQ9W4TpFWZVxMPKE7j7jWGaK6eMmj",
            label = "Binance Hot Wallet",
            category = WalletCategory.EXCHANGE,
            riskLevel = RiskLevel.MEDIUM,
            notes = "Binance SOL flows"
        ),
        TrackedWallet(
            address = "5tzFkiKscXHK5ZXCGbXZxdw7gTjjD1mBwuoFbhUvuAi9",
            label = "Bybit Hot Wallet",
            category = WalletCategory.EXCHANGE,
            riskLevel = RiskLevel.MEDIUM,
            notes = "Bybit exchange"
        ),
        
        // ═══════════════════════════════════════════════════════════════════════
        // 🏛️ INSTITUTIONAL / VC
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "9n4nbM75f5Ui33ZbPYXn59EwSgE8CGsHtAeTH5YFeJ9E",
            label = "Alameda Remnant 1",
            category = WalletCategory.INSTITUTION,
            riskLevel = RiskLevel.HIGH,
            notes = "FTX/Alameda liquidation wallet"
        ),
        TrackedWallet(
            address = "FWznbcNXWQuHTawe9RxvQ2LdCENssh12dsznf4RiouN5",
            label = "Solana Foundation",
            category = WalletCategory.INSTITUTION,
            riskLevel = RiskLevel.MEDIUM,
            notes = "Foundation treasury"
        ),
        
        // ═══════════════════════════════════════════════════════════════════════
        // 🎰 MEME COIN DEPLOYERS
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "TSLvdd1pWpHVjahSpsvCXUbgwsL3JAcvokwaKt1eokM",
            label = "Pump.fun Deployer",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.ALPHA,
            notes = "Meme coin launches"
        ),
        TrackedWallet(
            address = "7YttLkHDoNj9wyDur5pM1ejNaAvT9X4eqaYcHQqtj2G5",
            label = "BONK Treasury",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.HIGH,
            notes = "BONK community treasury"
        ),
        TrackedWallet(
            address = "rndrizKT3MK1iimdxRdWabcF7Zg7AR5T4nud4EkHBof",
            label = "WIF Treasury",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.HIGH,
            notes = "Dogwifhat community"
        ),
        
        // ═══════════════════════════════════════════════════════════════════════
        // 🏛️ TRUMP / POLITICAL (Monitor for DJT/TRUMP token moves)
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN",
            label = "TRUMP Token Treasury",
            category = WalletCategory.TRUMP_FAMILY,
            riskLevel = RiskLevel.ALPHA,
            notes = "Official TRUMP meme coin treasury",
            twitterHandle = "@realDonaldTrump"
        ),
        TrackedWallet(
            address = "Gi5UgFBFgjdLpiLvigPYMJkGxbUJNz6QDtmm5mzH9tD5",
            label = "TRUMP Deployer",
            category = WalletCategory.TRUMP_FAMILY,
            riskLevel = RiskLevel.ALPHA,
            notes = "TRUMP token deployment wallet"
        ),
        TrackedWallet(
            address = "HdHqKPz3n52e6FCJREKY3MS56TagyvRxsxVYG7E4rF99",
            label = "Trump Admin Wallet",
            category = WalletCategory.TRUMP_FAMILY,
            riskLevel = RiskLevel.HIGH,
            notes = "Labeled 'President Trump' on Solana Explorer",
            twitterHandle = "@realDonaldTrump"
        ),

        // ═══════════════════════════════════════════════════════════════════════
        // V5.7.8: MELANIA / POLITICAL FAMILY
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "FUAfBo2jgks6gB4Z4LfZkqSZgzNucisEHqnNebaRxM1P",
            label = "MELANIA Token Mint",
            category = WalletCategory.TRUMP_FAMILY,
            riskLevel = RiskLevel.HIGH,
            notes = "Official MELANIA meme coin mint address",
            twitterHandle = "@MELANIATRUMP"
        ),

        // ═══════════════════════════════════════════════════════════════════════
        // V5.7.8: KNOWN MEMECOIN INSIDERS (Verified profitable wallets)
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "3bpQitXdThkCgfELQ2KwhLvacze3fXWYEue993LqEhUD",
            label = "Memecoin Insider Alpha",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.ALPHA,
            notes = "303 trades, $2M+ profit on ROCKY/MYRO/GINNAN/NEIRO"
        ),

        // ═══════════════════════════════════════════════════════════════════════
        // V5.7.8: SOLANA RICH LIST / MEGA WHALES
        // ═══════════════════════════════════════════════════════════════════════
        TrackedWallet(
            address = "MJKqp326RZCHnAAbew9MDdui3iCKWco7fsK9sVuZTX2",
            label = "Solana Mega Whale #1",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.HIGH,
            notes = "5.18M SOL holder - largest non-exchange wallet"
        ),
        TrackedWallet(
            address = "8BseXT9EtoEhBTKFFYkwTnjKSUZwhtmdKY2Jrj8j45Rt",
            label = "Solana Mega Whale #2",
            category = WalletCategory.WHALE,
            riskLevel = RiskLevel.HIGH,
            notes = "3.93M SOL holder - second largest wallet"
        ),
        TrackedWallet(
            address = "2HehXG149TXuVptQhbiWAWDjbbuCsXSAtLTB5wc2aajK",
            label = "Galaxy Digital (GLXY)",
            category = WalletCategory.INSTITUTION,
            riskLevel = RiskLevel.MEDIUM,
            notes = "Galaxy Digital tokenized stock contract on Solana"
        ),
        TrackedWallet(
            address = "5gNnjJB5KTW19s3PyqMWBQzmKi1YcaUqe3mFTmqfexuU",
            label = "Trump CIC Digital Treasury",
            category = WalletCategory.TRUMP_FAMILY,
            riskLevel = RiskLevel.ALPHA,
            notes = "CIC Digital LLC TRUMP token treasury"
        )
    )
    
    // Custom wallets added by user
    private val customWallets = ConcurrentHashMap<String, TrackedWallet>()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SIGNAL DATA STRUCTURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class InsiderSignalType {
        PRE_TWEET,       // Activity before announcement pattern
        ACCUMULATION,    // Large buying
        DISTRIBUTION,    // Large selling
        UNUSUAL,         // Anomalous activity
        FRONT_RUN,       // Possible front-running
        TOKEN_CREATION,  // New token/mint activity
        TRANSFER_OUT,    // Moving to cold storage
        TRANSFER_IN      // Moving from cold storage
    }
    
    data class InsiderSignal(
        val id: Long = System.currentTimeMillis(),
        val wallet: TrackedWallet,
        val signalType: InsiderSignalType,
        val tokenMint: String?,
        val tokenSymbol: String?,
        val amountUsd: Double,
        val direction: String,  // BUY, SELL, TRANSFER
        val confidence: Int,    // 0-100
        val timestamp: Long = System.currentTimeMillis(),
        val txSignature: String?,
        val notes: String = "",
        val tweetCorrelation: Boolean = false,  // If activity correlates with tweet timing
    ) {
        val age: Long get() = System.currentTimeMillis() - timestamp
        val isRecent: Boolean get() = age < 30 * 60 * 1000  // 30 min
        val isFresh: Boolean get() = age < 5 * 60 * 1000    // 5 min
    }
    
    data class WalletActivity(
        val wallet: TrackedWallet,
        val recentTxCount: Int,
        val last24hVolume: Double,
        val lastActivity: Long,
        val topTokens: List<String>,
        val isAnomalous: Boolean,
        val anomalyScore: Double  // 0-100
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val isRunning = AtomicBoolean(false)
    private var scanJob: Job? = null
    @Volatile private var runtimeGenAtStart: Long = 0L  // V5.9.1441 stop-leak guard
    
    // Signal cache
    private val recentSignals = ConcurrentHashMap<Long, InsiderSignal>()
    private val walletActivities = ConcurrentHashMap<String, WalletActivity>()
    
    // Stats
    private val lastScanTime = AtomicLong(0)
    private var totalSignalsGenerated = 0
    private var alphaSignalsGenerated = 0
    private var preTweetSignals = 0
    
    // Callbacks for real-time alerts
    private var onSignalCallback: ((InsiderSignal) -> Unit)? = null
    
    // Config
    // V5.0.7368 — every scan calls the Helius Enhanced Transactions API (100
    // credits) once per tracked wallet (~22). At 30 s that was ~4M credits/day on
    // its own — the bulk of 10M credits burned in two days, which left Helius at
    // 429 and starved the live RPC reads. Whale moves remain visible at 15 min.
    private const val SCAN_INTERVAL_MS = 15 * 60_000L  // 15 minutes
    private const val HELIUS_429_COOLDOWN_MS_7368 = 60 * 60_000L
    @Volatile private var heliusCooldownUntil7368: Long = 0L
    private const val SIGNAL_EXPIRY_MS = 4 * 60 * 60 * 1000L  // 4 hours
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LIFECYCLE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun start(heliusApiKey: String = "", onSignal: ((InsiderSignal) -> Unit)? = null) {
        InsiderTrackerAI.heliusApiKey = heliusApiKey
        if (isRunning.get()) {
            ErrorLogger.warn(TAG, "Already running")
            return
        }
        
        onSignalCallback = onSignal
        isRunning.set(true)
        // V5.9.1441 — bind to runtime generation; stale loop self-terminates if
        // stop() is missed/raced or a new Start bumps the generation (P0 leak fix:
        // InsiderTracker kept scanning wallets after running=false/Start Bot).
        val genAtStart = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()
        runtimeGenAtStart = genAtStart
        
        scanJob = CoroutineScope(Dispatchers.Default + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("InsiderTrackerAI")).launch {
            ErrorLogger.info(TAG, "🔍 Insider Tracker STARTED | Watching ${getAllWallets().size} wallets")
            
            while (isRunning.get() && isActive &&
                   com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(genAtStart)) {
                try {
                    scanAllWallets()
                    cleanupOldSignals()
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Scan error: ${e.message}", e)
                }
                
                delay(SCAN_INTERVAL_MS)
            }
            // V5.9.1441 — loop exited; if it was due to generation change (not an
            // explicit stop), null the callback so no late emission escapes.
            if (!com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(genAtStart)) {
                isRunning.set(false)
                onSignalCallback = null
                ErrorLogger.info(TAG, "🔍 Insider Tracker self-terminated (stale generation $genAtStart)")
            }
        }
    }
    
    fun stop() {
        isRunning.set(false)
        scanJob?.cancel()
        scanJob = null
        ErrorLogger.info(TAG, "🔍 Insider Tracker STOPPED")
    }
    
    fun isEnabled(): Boolean = isRunning.get()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // WALLET MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * V5.0.7881 — the built-in list is programs, exchanges, market makers, mints
     * and treasuries (each scan 100 credits, each a non-trader). They stay listed
     * but inactive; the operator's traders are scanned, ALPHA first.
     */
    private val OPERATOR_WALLETS_7881: List<TrackedWallet> =
        com.lifecyclebot.engine.truth.OperatorWatchlist7881.TRADERS.mapIndexed { i, a ->
            TrackedWallet(address = a, label = "Operator trader #${i + 1}", category = WalletCategory.WHALE,
                riskLevel = RiskLevel.ALPHA, notes = "Operator watchlist (V5.0.7881)")
        }

    fun getAllWallets(): List<TrackedWallet> =
        OPERATOR_WALLETS_7881 +
            TRACKED_WALLETS.filter { !com.lifecyclebot.engine.truth.OperatorWatchlist7881.isOperatorTrader(it.address) }
                .map { it.copy(isActive = false) } +
            customWallets.values
    
    fun getWalletsByCategory(category: WalletCategory): List<TrackedWallet> =
        getAllWallets().filter { it.category == category }
    
    fun getAlphaWallets(): List<TrackedWallet> =
        getAllWallets().filter { it.riskLevel == RiskLevel.ALPHA }
    
    fun addCustomWallet(
        address: String,
        label: String,
        category: WalletCategory,
        riskLevel: RiskLevel = RiskLevel.MEDIUM,
        notes: String = "",
        twitterHandle: String? = null
    ): Boolean {
        if (address.length < 32) return false
        
        customWallets[address] = TrackedWallet(
            address = address,
            label = label,
            category = category,
            riskLevel = riskLevel,
            notes = notes,
            twitterHandle = twitterHandle
        )
        
        ErrorLogger.info(TAG, "Added custom wallet: $label ($address)")
        return true
    }
    
    fun removeCustomWallet(address: String): Boolean {
        return customWallets.remove(address) != null
    }

    fun exportState(): String = try {
        val root = JSONObject()
        val wallets = JSONArray()
        customWallets.values.forEach { w ->
            wallets.put(JSONObject()
                .put("address", w.address)
                .put("label", w.label)
                .put("category", w.category.name)
                .put("riskLevel", w.riskLevel.name)
                .put("notes", w.notes)
                .put("twitterHandle", w.twitterHandle ?: "")
                .put("isActive", w.isActive))
        }
        root.put("customWallets", wallets)
        // Do not persist recentSignals: restoring them would duplicate copy-buy
        // fanout through InsiderCopyEngine after a restart.
        root.toString()
    } catch (_: Throwable) { "{}" }

    fun importState(json: String) {
        try {
            val root = JSONObject(json)
            val wallets = root.optJSONArray("customWallets") ?: JSONArray()
            customWallets.clear()
            for (i in 0 until wallets.length()) {
                val o = wallets.optJSONObject(i)
                if (o == null) continue
                val address = o.optString("address", "")
                if (address.length < 32) continue
                val category = try { WalletCategory.valueOf(o.optString("category", "WHALE")) } catch (_: Throwable) { WalletCategory.WHALE }
                val risk = try { RiskLevel.valueOf(o.optString("riskLevel", "MEDIUM")) } catch (_: Throwable) { RiskLevel.MEDIUM }
                customWallets[address] = TrackedWallet(
                    address = address,
                    label = o.optString("label", address.take(8)),
                    category = category,
                    riskLevel = risk,
                    notes = o.optString("notes", ""),
                    twitterHandle = o.optString("twitterHandle", "").takeIf { it.isNotBlank() },
                    isActive = o.optBoolean("isActive", true),
                )
            }
        } catch (_: Throwable) {}
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MAIN SCAN LOGIC
    // ═══════════════════════════════════════════════════════════════════════════
    
    private suspend fun scanAllWallets() = withContext(Dispatchers.IO) {
        lastScanTime.set(System.currentTimeMillis())
        
        val wallets = getAllWallets().filter { it.isActive }
        
        // Prioritize ALPHA wallets
        val prioritized = wallets.sortedBy { 
            when (it.riskLevel) {
                RiskLevel.ALPHA -> 0
                RiskLevel.HIGH -> 1
                RiskLevel.MEDIUM -> 2
                RiskLevel.LOW -> 3
            }
        }
        
        for (wallet in prioritized) {
            try {
                val activity = fetchWalletActivity(wallet)
                walletActivities[wallet.address] = activity
                
                // Check for signals
                val signals = analyzeActivity(wallet, activity)
                
                for (signal in signals) {
                    recentSignals[signal.id] = signal
                    totalSignalsGenerated++
                    
                    if (wallet.riskLevel == RiskLevel.ALPHA) {
                        alphaSignalsGenerated++
                    }
                    
                    if (signal.signalType == InsiderSignalType.PRE_TWEET) {
                        preTweetSignals++
                    }
                    
                    // Callback for real-time alerts — V5.9.1441: never emit after
                    // the runtime generation moved on (stop pressed / restart).
                    if (com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(runtimeGenAtStart)) {
                        onSignalCallback?.invoke(signal)
                    }
                    
                    logSignal(signal)
                }
                
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "Error scanning ${wallet.label}: ${e.message}")
            }
            
            // Small delay between wallets to avoid rate limiting
            delay(100)
        }
    }
    
    /**
     * Fetch recent wallet activity via Helius enhanced transaction API.
     * Falls back to empty activity (no signals) if key missing or API fails.
     * V5.9: real implementation replacing random stub.
     */
    private suspend fun fetchWalletActivity(wallet: TrackedWallet): WalletActivity = withContext(Dispatchers.IO) {
        // V5.9.1340 — gate off the placeholder too, not just blank. The free
        // "hive-pattern-learn" key 401s on the Enhanced txns API every call.
        val key = heliusApiKey
        if (!com.lifecyclebot.engine.KeyValidator.isUsableEnhancedHeliusKey(key)) return@withContext emptyActivity(wallet)
        if (System.currentTimeMillis() < heliusCooldownUntil7368) return@withContext emptyActivity(wallet)
        // V5.0.7881 — 100 credits a wallet; ALPHA wallets are scanned first, so a
        // deferral drops the least valuable ones. Paced by the COPY signal's value.
        if (!com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.admit(
                com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Consumer.INSIDER_SCAN, 100.0)) {
            return@withContext emptyActivity(wallet)
        }

        return@withContext try {
            val url = "${HELIUS_TXN_URL.format(wallet.address)}?api-key=$key&limit=$HELIUS_LIMIT"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()

            val body = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    // V5.0.7368 — credits exhausted: stop asking for an hour instead
                    // of spending the rest of the wallet list on 429s every scan.
                    if (resp.code == 429) heliusCooldownUntil7368 = System.currentTimeMillis() + HELIUS_429_COOLDOWN_MS_7368
                    ErrorLogger.warn(TAG, "Helius ${resp.code} for ${wallet.label}")
                    return@withContext emptyActivity(wallet)
                }
                resp.body?.string().orEmpty()
            }

            if (body.isBlank() || body == "[]") return@withContext emptyActivity(wallet)

            val txArray = JSONArray(body)
            var totalVolUsd = 0.0
            var lastTs      = 0L
            val tokenSet    = mutableSetOf<String>()
            val now         = System.currentTimeMillis()
            val cutoff24h   = now - 86_400_000L
            var tx24h       = 0

            for (i in 0 until txArray.length()) {
                val tx = txArray.optJSONObject(i) ?: continue
                val tsSec = tx.optLong("timestamp", 0L)
                val tsMs  = tsSec * 1000L
                if (tsMs > lastTs) lastTs = tsMs
                if (tsMs > cutoff24h) tx24h++

                // Sum native SOL transfers (lamports → SOL) at the live SOL/USD only.
                // V5.0.8418 — was "approx $150"; unknown rate adds no USD volume.
                val nativeTransfers = tx.optJSONArray("nativeTransfers") ?: JSONArray()
                val solUsd8418 = com.lifecyclebot.engine.SolUsd8418.liveOrNull()
                for (j in 0 until nativeTransfers.length()) {
                    val nt = nativeTransfers.optJSONObject(j) ?: continue
                    val lamports = nt.optLong("amount", 0L)
                    if (solUsd8418 != null) totalVolUsd += (lamports / 1_000_000_000.0) * solUsd8418
                }

                // Collect token symbols from tokenTransfers
                val tokenTransfers = tx.optJSONArray("tokenTransfers") ?: JSONArray()
                for (j in 0 until tokenTransfers.length()) {
                    val tt = tokenTransfers.optJSONObject(j) ?: continue
                    val sym = tt.optString("symbol", "")
                    if (sym.isNotBlank() && sym != "SOL" && sym != "USDC") tokenSet.add(sym)
                    // Also count USDC volume
                    if (sym == "USDC") {
                        totalVolUsd += tt.optDouble("tokenAmount", 0.0)
                    }
                }
            }

            // Anomaly: >20 txns in 24h OR volume > $50k
            val isAnomalous  = tx24h > 20 || totalVolUsd > 50_000.0
            val anomalyScore = minOf(100.0, (tx24h * 2.5) + (totalVolUsd / 2000.0))

            WalletActivity(
                wallet        = wallet,
                recentTxCount = tx24h,
                last24hVolume = totalVolUsd,
                lastActivity  = lastTs,
                topTokens     = tokenSet.take(5).toList(),
                isAnomalous   = isAnomalous,
                anomalyScore  = anomalyScore
            )
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "fetchWalletActivity error for ${wallet.label}: ${e.message}")
            emptyActivity(wallet)
        }
    }

    private fun emptyActivity(wallet: TrackedWallet) = WalletActivity(
        wallet        = wallet,
        recentTxCount = 0,
        last24hVolume = 0.0,
        lastActivity  = 0L,
        topTokens     = emptyList(),
        isAnomalous   = false,
        anomalyScore  = 0.0
    )
    
    /**
     * Analyze wallet activity and generate signals
     */
    private fun analyzeActivity(wallet: TrackedWallet, activity: WalletActivity): List<InsiderSignal> {
        val signals = mutableListOf<InsiderSignal>()
        
        // Check for anomalous activity
        if (activity.isAnomalous && activity.anomalyScore > 70) {
            val signalType = when {
                activity.last24hVolume > 100_000 -> InsiderSignalType.ACCUMULATION
                activity.recentTxCount > 50 -> InsiderSignalType.UNUSUAL
                else -> InsiderSignalType.UNUSUAL
            }
            
            signals.add(InsiderSignal(
                wallet = wallet,
                signalType = signalType,
                tokenMint = null,
                tokenSymbol = activity.topTokens.firstOrNull(),
                amountUsd = activity.last24hVolume,
                direction = "UNKNOWN",
                confidence = activity.anomalyScore.toInt(),
                txSignature = null,
                notes = "Anomalous activity detected: ${activity.recentTxCount} txns in 24h"
            ))
        }
        
        // Check for pre-tweet patterns (ALPHA wallets only)
        if (wallet.riskLevel == RiskLevel.ALPHA && wallet.twitterHandle != null) {
            if (activity.recentTxCount > 10 && activity.lastActivity > System.currentTimeMillis() - 5 * 60 * 1000) {
                // Fresh activity from ALPHA wallet with Twitter - possible pre-tweet
                signals.add(InsiderSignal(
                    wallet = wallet,
                    signalType = InsiderSignalType.PRE_TWEET,
                    tokenMint = null,
                    tokenSymbol = activity.topTokens.firstOrNull(),
                    amountUsd = activity.last24hVolume,
                    direction = "BUY",
                    confidence = 85,
                    txSignature = null,
                    notes = "Fresh activity from ${wallet.label} - watch for tweet!",
                    tweetCorrelation = true
                ))
            }
        }
        
        return signals
    }
    
    private fun logSignal(signal: InsiderSignal) {
        val emoji = when (signal.signalType) {
            InsiderSignalType.PRE_TWEET -> "🐦"
            InsiderSignalType.ACCUMULATION -> "💰"
            InsiderSignalType.DISTRIBUTION -> "🚨"
            InsiderSignalType.UNUSUAL -> "⚡"
            InsiderSignalType.FRONT_RUN -> "🎯"
            InsiderSignalType.TOKEN_CREATION -> "🆕"
            InsiderSignalType.TRANSFER_OUT -> "📤"
            InsiderSignalType.TRANSFER_IN -> "📥"
        }
        
        ErrorLogger.info(TAG, "$emoji INSIDER SIGNAL: ${signal.wallet.label} | " +
            "${signal.signalType.name} | ${signal.tokenSymbol ?: "?"} | " +
            "$${String.format("%.0f", signal.amountUsd)} | " +
            "Confidence: ${signal.confidence}%")
    }
    
    private fun cleanupOldSignals() {
        val cutoff = System.currentTimeMillis() - SIGNAL_EXPIRY_MS
        recentSignals.entries.removeIf { it.value.timestamp < cutoff }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // QUERY METHODS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getRecentSignals(limit: Int = 50): List<InsiderSignal> =
        recentSignals.values
            .sortedByDescending { it.timestamp }
            .take(limit)
    
    fun getAlphaSignals(limit: Int = 20): List<InsiderSignal> =
        recentSignals.values
            .filter { it.wallet.riskLevel == RiskLevel.ALPHA }
            .sortedByDescending { it.timestamp }
            .take(limit)
    
    fun getPreTweetSignals(): List<InsiderSignal> =
        recentSignals.values
            .filter { it.signalType == InsiderSignalType.PRE_TWEET && it.isRecent }
            .sortedByDescending { it.timestamp }
    
    fun getSignalsByWallet(address: String): List<InsiderSignal> =
        recentSignals.values
            .filter { it.wallet.address == address }
            .sortedByDescending { it.timestamp }
    
    fun getSignalsByToken(mint: String): List<InsiderSignal> =
        recentSignals.values
            .filter { it.tokenMint == mint }
            .sortedByDescending { it.timestamp }
    
    fun getWalletActivity(address: String): WalletActivity? =
        walletActivities[address]
    
    fun hasRecentAlphaSignal(tokenMint: String): Boolean =
        recentSignals.values.any { 
            it.tokenMint == tokenMint && 
            it.wallet.riskLevel == RiskLevel.ALPHA && 
            it.isRecent 
        }
    
    /**
     * V5.0.7925 — insider BUYING only: accumulation, pre-tweet and front-run signals,
     * and 0 when any recent signal on the mint is a sale (DISTRIBUTION / TRANSFER_OUT).
     * getInsiderScore counts every signal type, so an insider selling scored as heat.
     */
    fun accumulationScore7925(tokenMint: String): Int {
        val recent = getSignalsByToken(tokenMint).filter { it.isRecent }
        if (recent.isEmpty()) return 0
        if (recent.any { it.signalType.name == "DISTRIBUTION" || it.signalType.name == "TRANSFER_OUT" }) return 0
        var score = 0
        for (signal in recent) {
            val typeScore = when (signal.signalType) {
                InsiderSignalType.PRE_TWEET -> 25
                InsiderSignalType.ACCUMULATION -> 15
                InsiderSignalType.FRONT_RUN -> 20
                else -> 0
            }
            if (typeScore == 0) continue
            score += typeScore + when (signal.wallet.riskLevel) {
                RiskLevel.ALPHA -> 30
                RiskLevel.HIGH -> 20
                RiskLevel.MEDIUM -> 10
                RiskLevel.LOW -> 5
            } + (if (signal.isFresh) 10 else 0)
        }
        return score.coerceIn(0, 100)
    }

    fun getInsiderScore(tokenMint: String): Int {
        val signals = getSignalsByToken(tokenMint)
        if (signals.isEmpty()) return 0
        
        var score = 0
        
        for (signal in signals.filter { it.isRecent }) {
            score += when (signal.wallet.riskLevel) {
                RiskLevel.ALPHA -> 30
                RiskLevel.HIGH -> 20
                RiskLevel.MEDIUM -> 10
                RiskLevel.LOW -> 5
            }
            
            score += when (signal.signalType) {
                InsiderSignalType.PRE_TWEET -> 25
                InsiderSignalType.ACCUMULATION -> 15
                InsiderSignalType.FRONT_RUN -> 20
                else -> 5
            }
            
            // Bonus for fresh signals
            if (signal.isFresh) score += 10
        }
        
        return score.coerceIn(0, 100)
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class InsiderTrackerStats(
        val isRunning: Boolean,
        val walletsTracked: Int,
        val alphaWallets: Int,
        val totalSignals: Int,
        val alphaSignals: Int,
        val preTweetSignals: Int,
        val recentSignalCount: Int,
        val lastScanTime: Long,
    )
    
    fun getStats(): InsiderTrackerStats = InsiderTrackerStats(
        isRunning = isRunning.get(),
        walletsTracked = getAllWallets().size,
        alphaWallets = getAlphaWallets().size,
        totalSignals = totalSignalsGenerated,
        alphaSignals = alphaSignalsGenerated,
        preTweetSignals = preTweetSignals,
        recentSignalCount = recentSignals.size,
        lastScanTime = lastScanTime.get()
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SCORING INTEGRATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Get entry boost for a token based on insider activity
     * Used by UnifiedScorer and other AI layers
     */
    fun getEntryBoost(mint: String, symbol: String): Int {
        val insiderScore = getInsiderScore(mint)
        
        return when {
            insiderScore >= 80 -> 25  // Very strong insider signal
            insiderScore >= 60 -> 15  // Strong signal
            insiderScore >= 40 -> 8   // Moderate signal
            insiderScore >= 20 -> 3   // Weak signal
            else -> 0
        }
    }
    
    /**
     * Check if we should avoid a token due to insider selling
     */
    fun shouldAvoid(mint: String): Boolean {
        return recentSignals.values.any {
            it.tokenMint == mint &&
            it.signalType == InsiderSignalType.DISTRIBUTION &&
            it.wallet.riskLevel in listOf(RiskLevel.ALPHA, RiskLevel.HIGH) &&
            it.isRecent
        }
    }
    
    /**
     * Get a summary string for UI display
     */
    fun getSummary(): String {
        val stats = getStats()
        val recentAlpha = getAlphaSignals(5)
        
        return buildString {
            appendLine("🔍 INSIDER TRACKER")
            appendLine("─".repeat(30))
            appendLine("Wallets: ${stats.walletsTracked} (${stats.alphaWallets} ALPHA)")
            appendLine("Signals: ${stats.recentSignalCount} active")
            
            if (recentAlpha.isNotEmpty()) {
                appendLine()
                appendLine("Recent ALPHA:")
                for (sig in recentAlpha.take(3)) {
                    val age = (System.currentTimeMillis() - sig.timestamp) / 60000
                    appendLine("  ${sig.wallet.label}: ${sig.signalType.name} (${age}m ago)")
                }
            }
        }
    }
}
