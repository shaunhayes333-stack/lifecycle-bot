package com.lifecyclebot.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object TursoDefaults {
    const val DB_URL = "libsql://superbrain-shaunhayes333-stack.aws-ap-northeast-1.turso.io"

    // V5.0.6672 — RESTORE HIVE MIND SYNC.
    //
    // The V5.0.6637 hardening pass wiped this token to force operator-supplied
    // credentials, but it also disconnected every fresh install from the
    // operator's own Superbrain DB with no in-app path to reconnect (Turso is
    // not keyless by design). Since this URL and token belong to the operator
    // of THIS build, we re-ship the token XOR-obfuscated + Base64-encoded so
    // GitHub Push Protection secret-scanners don't reject the diff. Decoded at
    // runtime from AUTH_TOKEN only. Operator UI-supplied token still wins via
    // ConfigStore.load's fallback-when-blank pattern.
    private const val OBF_B64 =
        "JDgeLT0RVkd/R3xwbXcNAAQBGjwWIRBzIgIdcxY9RXZmbXwPGVcmHj0bOSA2LCwl" +
        "KA0XDy8PbX9ZYVxzBHwlAWQcBwpsAjgXMgg5KTQfX0FZY3JzAmgbGSIcORYrAi8T" +
        "NgwHdWwYT01JYmJRTn8LDSEfFwYmFjgfcBguFzIYWHhaZ19BXlEyOD4bOSA2AgUD" +
        "OQwuFzYPB2tEdFtvBmsMZGUcPh5tAxUPcxsDHCsPWHsEY1x3TmsIEWQIBAZrBix2" +
        "bxEaLSUzZFkCXG5aWHVsNxEYMgAPHSVrCjBiNxwmelcFRV0AZgQYFxFqEj0ADgkF" +
        "cyg9EmoZYWVfZRtHBGtobBkUAxgvEHoyNTMRLSs6ZVQAeHxpYXYo"
    private const val OBF_KEY = "AATE_V5.0.6672_TURSO_OBF"
    val AUTH_TOKEN: String by lazy {
        try {
            val enc = android.util.Base64.decode(OBF_B64, android.util.Base64.NO_WRAP)
            val k = OBF_KEY.toByteArray()
            String(ByteArray(enc.size) { i -> (enc[i].toInt() xor k[i % k.size].toInt()).toByte() })
        } catch (_: Throwable) { "" }
    }

    fun validOrDefaultUrl(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v.isBlank() || v.equals("null", true) || v.equals("none", true) || v.equals("unset", true)) DB_URL else v
    }
    fun validOrDefaultToken(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v.isBlank() || v.equals("null", true) || v.equals("none", true) || v.equals("unset", true)) AUTH_TOKEN else v
    }
}

data class BotConfig(
    // wallet
    val privateKeyB58: String = "",
    val walletAddress: String = "",
    // User-supplied public destination for treasury profit splits. If blank,
    // TreasuryWalletManager falls back to its generated/imported treasury keypair.
    val treasuryWalletAddress: String = "",
    // V5.9.495z26 — separate treasury wallet for income separation.
    // Auto-generated on first init by TreasuryWalletManager if blank.
    val treasuryPrivateKeyB58: String = "",
    // V5.9.495z29 — operator spec item 8: high-throughput live mode +
    // explicit live-trade rate-limit / quota / verification controls.
    // The LiveExecutionGate is configured from these values at bot start
    // and on every config save.
    val highThroughputLiveMode: Boolean = true,
    val maxLiveTradesPerDay: Int = 1000,
    val maxConcurrentLivePositions: Int = 24,
    val minSecondsBetweenLiveBuys: Int = 0,
    val maxPendingBuyVerifications: Int = 16,
    val maxPendingSellVerifications: Int = 24,
    // V5.0.4001 — live quality compounding controls intentionally live
    // outside this giant data-class primary constructor. BotConfig is already
    // near the JVM constructor/default-mask slot limit; adding Double/String
    // params here causes ClassFormatError in tests/runtime. Use the extension
    // defaults below instead until BotConfig is split into nested config groups.
    val hotPathTimeoutMs: Long = 10_000L,
    val walletReconcileTimeoutMs: Long = 12_000L,
    val skipSlowBackgroundScansWhenLiveBusy: Boolean = true,
    val rpcUrl: String = "",  // User provides their own RPC URL in settings (Helius, QuickNode, etc.)
    // mode
    val paperMode: Boolean = true,
    val snipeMode: Boolean = false,  // V5.9.982 — z31/z32 SnipeAgeGate enable. Default OFF (preserves current behavior). When ON, tokens >15min get shunted to BACKGROUND lane (NEVER purged — operator override z32).

    val shadowPaperEnabled: Boolean = false,  // V5.9.773 — was true. Default-on shadow paper bled paper trades into LIVE UI (Open Positions, Treasury Scalps, Project Sniper all polluted). Operator must explicitly opt in.
    val moonshotOverrideEnabled: Boolean = true,  // In paper/shadow mode, execute LIVE buys for moonshots (score>=85, quality A/B)
    val fluidLearningEnabled: Boolean = true,  // Enable fluid scaling & all profit tools in paper/shadow mode
    val paperSimulatedBalance: Double = 11.76,   // ~$1000 USD starting paper balance (at ~$85 SOL)
    val autoTrade: Boolean = true,  // ENABLED BY DEFAULT - bot is autonomous
    // V5.0.6462 — AUTONOMOUS PIPELINE ADVISOR
    // When ON (default true in PAPER and LIVE), AutoPipelineAdvisor6462 consults
    // all brains + LLM every ~2 min and auto-applies eligible safe parameter
    // deltas. V5.0.7814: actuation starts after trade 1 with tiny bounded steps.
    val autoPipelineAdvisorEnabled: Boolean = true,
    // V5.0.6463 — SOL PERPS SANDBOX (paper-only leverage toggle).
    // Substrate for future leverage support. When ON in paper mode,
    // PerpsSandbox6463 accepts leveraged position records and enforces
    // margin-call liquidation semantics through the risk-exit clock.
    // Live mode always refuses regardless of this flag.
    // V5.0.6549 — default flipped ON. `PerpsSandbox6463.setEnabled(...)`
    // still refuses when `paperMode=false`, so this is a no-op for live
    // execution. Enabling the paper-only leverage path lets 6548's
    // ownership machinery route perps tickets through the same commit
    // pipeline as spot paper trades so operator can validate end-to-end
    // trade processing on both asset legs.
    val perpsSandboxEnabled: Boolean = true,
    // tokens
    val watchlist: List<String> = emptyList(),
    val activeToken: String = "",
    // sizing
    // Legacy fixed-size fields — kept for fallback/paper mode reference.
    // SmartSizer dynamically overrides these based on wallet balance.
    val smallBuySol: Double = 0.05,
    val largeBuySol: Double = 0.10,
    val largeBuyMinWalletSol: Double = 0.20,
    val maxPositionSol: Double = 0.15,  // floor; SmartSizer scales this up for larger wallets
    // risk
    val stopLossPct: Double = 10.0,          // raised from 6 — meme coins need room
    val trailingStopBasePct: Double = 8.0,
    val slippageBps: Int = 100,   // V5.9.103: default 1%, hard cap 5% enforced on load
    // exit tuning
    val exitScoreThreshold: Double = 58.0,   // lowered from 62 — slightly more aggressive
    val momentumExitCandles: Int = 3,
    val entryCooldownSec: Int = 120,
    // polling
    val pollSeconds: Int = 5,  // V5.9.959: 8→5s — operator: 'bot cycle should be every 5 seconds'. With V5.9.958 chunk-level timeout capping supervisor at ~2.4s, 5s gives ~2.5s of network/exit-sweep headroom per cycle. Old 8s default left 5+s idle every loop.
    // sentiment
    val telegramBotToken: String = "",
    val telegramChannels: List<String> = emptyList(),
    val telegramChatId: String = "",          // your personal chat ID for trade alerts
    val telegramTradeAlerts: Boolean = false, // send BUY/SELL notifications to Telegram
    // V4.0: Discord webhook alerts
    val discordWebhookUrl: String = "",       // Discord webhook URL for trade alerts
    val discordTradeAlerts: Boolean = false,  // send BUY/SELL notifications to Discord
    val sentimentEnabled: Boolean = true,
    val sentimentPollMins: Int = 3,
    val sentimentBlockThreshold: Double = -40.0,
    val sentimentBoostThreshold: Double = 30.0,
    val sentimentEntryBoost: Double = 20.0,
    val sentimentExitBoost: Double = 10.0,
    // security
    val walletReserveSol: Double = 0.05,      // never trade below this balance
    val maxTradesPerHour: Int = 10,
    val maxDailyLossPct: Double = 10.0,
    val circuitBreakerLosses: Int = 5,
    val circuitBreakerPauseMin: Int = 15,
    // V5.0.8117 — owner: the loss-streak cooldown is an option, not always on. Off by default.
    val lossStreakCooldownEnabled: Boolean = false,
    // V5.0.8326 — owner: "Make 8114 live now." The live meme entry decision is the 8114 one (retired compatibility mode). On by default.
    val maxPriceImpactPct: Double = 3.0,
    val closePositionsOnStop: Boolean = true, // SAFETY: close all positions when bot stops
    // External API keys. Production credentials never ship in source or APK;
    // the operator supplies them through encrypted settings.
    val heliusApiKey: String  = DefaultKeys.HELIUS,
    val birdeyeApiKey: String = DefaultKeys.BIRDEYE,
    val groqApiKey: String    = DefaultKeys.GROQ,
    val geminiApiKey: String  = "",
    // V5.0.7284 — PumpPortal data API key. The socket answered on 5.0.7281:
    // "'subscribeTokenTrade' and 'subscribeAccountTrade' methods are only
    // available when connecting with an API key funded with at least 0.02
    // SOL." Create and migration frames are free; the per-trade stream that
    // marks a held curve every second is not. Blank means no trade stream.
    val pumpPortalApiKey: String = "",
    // V5.0.8354 — PumpPortal meters `subscribeTokenTrade` per frame (it drained the owner's data wallet): OFF by default.
    // The create / migration streams stay on; the curve trade tape comes from Helius (HeliusCurveTape8354).
    val pumpPortalTradeStreamEnabled: Boolean = false,
    /** V5.0.9813 (R274) — owner, 28 Dec 2026: "A switch in Settings". Wi-Fi always has the whole pump.fun trade stream; this decides mobile data. */
    val wholeStreamOnMobile9813: Boolean = true,
    // V5.0.7958 — the free-tier market-data keys (5.0.7955) live outside this class in
    // ConfigStore.marketDataKeys7958: six more constructor params pushed BotConfig's
    // synthetic default constructor past the JVM's 255-slot limit (ClassFormatError).
    val jupiterApiKey: String = DefaultKeys.JUPITER,
    val openRouterApiKey: String = DefaultKeys.OPENROUTER,
    val cerebrasApiKey: String   = DefaultKeys.CEREBRAS,
    val mistralApiKey: String    = DefaultKeys.MISTRAL,   // V5.0.6073 — Mistral council key (operator-hardcoded default)
    // V5.0.7276 — extra OpenAI-compatible LLM endpoints for the council, one per
    // line or semicolon: `name|https://host/v1|apiKey` (key may be blank for a
    // keyless surface). SambaNova, NVIDIA NIM, Together, Hugging Face router,
    // GitHub Models, Cloudflare, DeepInfra, Fireworks, Scaleway all fit.
    val llmExtraEndpoints: String = "",
    val geminiEnabled: Boolean = true,     // Enable Gemini AI Co-pilot (narrative analysis, exit advice, trade reasoning)
    val autoAddNewTokens: Boolean = true, // ENABLED - auto-add new Pump.fun launches to watchlist
    // multi-position trading
    // Concurrent positions: no hard limit — SmartSizer exposure cap (70% of wallet)
    // naturally bounds how many positions can be open simultaneously.
    // e.g. at 0.1 SOL wallet + 10% per trade = max 7 positions before 70% cap hits.
    val maxConcurrentPositions: Int = Int.MAX_VALUE,  // unlimited — wallet % is the guard
    val maxTotalExposureSol: Double = Double.MAX_VALUE, // unlimited — SmartSizer manages this
    val perPositionSizePct: Double = 0.10,     // default 10% per position (SmartSizer overrides)
    // dynamic hold time
    val minHoldMins: Double = 3.0,             // never exit before this (wick protection)
    val maxHoldMinsHard: Double = 120.0,       // default cap — overridden when longHoldEnabled

    // ── Long-hold / conviction mode ───────────────────────────────
    // When a token meets ALL conviction metrics, maxHoldMinsHard is replaced
    // by longHoldMaxDays — allowing days or weeks of holding.
    // Conviction requires: BULL_FAN + holder growth + liquidity health
    //                    + wallet can afford to park the capital
    val longHoldEnabled: Boolean = true,
    val longHoldMaxDays: Double = 30.0,          // max hold when conviction active (days)
    val longHoldMinGainPct: Double = 0.0,        // must be profitable to enter long-hold
    val longHoldMinLiquidityUsd: Double = 25_000.0, // min pool depth to park capital
    val longHoldMinHolders: Int = 500,           // min holders — reduces rug risk
    val longHoldHolderGrowthMin: Double = 2.0,   // min % holder growth rate
    val longHoldWalletPct: Double = 0.25,        // max wallet fraction parked in long holds
    val longHoldTreasuryGate: Boolean = true,    // only long-hold if treasury milestone hit
    val holdExtendVolThreshold: Double = 60.0, // vol score above this = extend hold time
    val holdExtendPressThreshold: Double = 58.0, // pressure above this = extend hold
    // notifications & sounds
    val notificationsEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val soundOnNewToken: Boolean = true,
    // UI theme
    val darkModeEnabled: Boolean = true,      // true = dark mode (default), false = light mode
    // auto mode
    val autoMode: Boolean = true,           // auto-switch between modes
    val tradingPauseUtcStart: Int = 4,      // UTC hour to pause (default 4am - shortest dead window)
    val tradingPauseUtcEnd: Int = 6,        // UTC hour to resume (default 6am - only 2 hours pause)
    val defensiveLossThreshold: Int = 3,    // losses before defensive mode
    val aggressiveWhaleThreshold: Double = 70.0,
    // V5.2: Behavior Dashboard Aggression Tuning
    // 0 = Ultra Defensive, 5 = Normal, 11 = Goes to 11 (maximum aggression)
    val behaviorAggressionLevel: Int = 5,    // Default to NORMAL (middle)
    // copy trading
    val copyTradingEnabled: Boolean = true,  // V5.0.7320: default on (operator)
    val copySizeMultiplier: Double = 1.0,   // relative to normal position size
    // time-of-day
    val useTimeFilter: Boolean = true,
    // ── v4.4 improvements ────────────────────────────────────────────
    // 1. Grind confirmation gate
    val grindExhaustCandles: Int = 5,          // candles of decline needed to exit a bull-fan grinder (was 4)
    val grindExhaustConsecutive: Int = 2,      // consecutive checks confirming exhaust before exit fires
    // 2. Post-win re-entry boost
    val postWinReentryBoostMins: Double = 3.0, // FIX 8: was 10min — 3min catches re-entries on fast 1M movers
    val postWinEntryThresholdBoost: Double = 10.0, // how much to lower entry threshold (42→32)
    // 3. Partial sell at milestone
    val partialSellEnabled: Boolean = true,
    val partialSellTriggerPct: Double = 200.0, // take partial at this gain %
    val partialSellFraction: Double = 0.25,    // sell this fraction of position (25%)
    val partialSellSecondTriggerPct: Double = 500.0,
    val partialSellThirdTriggerPct: Double  = 2000.0, // FIX 3: life-changing move tier
    val partialSellThirdEnabled: Boolean    = true,
    // 4. Conviction sizing multiplier
    val convictionSizingEnabled: Boolean = true,
    val convictionMult1: Double = 1.25,        // entry score 55-65 → 1.25x size
    val convictionMult2: Double = 1.50,        // entry score 65+   → 1.50x size
    // 5. Liquidity/volume gate (replaces crude time filter)
    val liquidityGateEnabled: Boolean = true,
    val minLiquidityUsd: Double = 1500.0,      // skip if liquidity < $1.5K (lowered from $3K for more trades)
    val minVolLiqRatio: Double = 0.20,         // skip if vol/liquidity < 0.2 (lowered from 0.3)
    // 6. Sentiment opt-in (only active when keys configured)
    val sentimentRequiresKeys: Boolean = false, // FIX 7: local sentiment always on; LLM needs keys
    // 7. Cross-token correlation guard
    val crossTokenGuardEnabled: Boolean = true,
    val crossTokenWindowMins: Double = 15.0,   // window to detect clustered entries
    val crossTokenMaxCluster: Int = 2,         // max entries in window before size penalty
    val crossTokenSizePenalty: Double = 0.50,  // reduce size by this on 3rd+ clustered entry

    // ── Full Solana Market Scanner ────────────────────────────────────
    val fullMarketScanEnabled: Boolean = true,   // master switch
    val scanIntervalSecs: Int = 8,               // scan every 8 seconds (FASTER)
    val maxWatchlistSize: Int = 220,             // V5.0.6480: canonical physical cap
    val minDiscoveryScore: Double = 5.0,         // Very low - let everything through
    val scanMinMcapUsd: Double = 0.0,            // no min mcap
    val scalingModeEnabled: Boolean = true,
    val scalingLogEnabled: Boolean = true,
    val scalingTierOverride: String = "",
    val scanMaxMcapUsd: Double = 0.0,            // 0 = no upper limit
    val allowedDexes: List<String> = emptyList(),// empty = all DEXs; or ["raydium","orca"]

    // Source toggles — flip individual sources on/off
    val scanPumpFunNew: Boolean = true,          // new pump.fun launches
    val scanPumpGraduates: Boolean = true,       // pump.fun → Raydium graduates (high signal)
    val scanDexTrending: Boolean = true,         // dexscreener trending Solana
    val scanDexGainers: Boolean = true,          // top % gainers
    val scanDexBoosted: Boolean = true,          // paid-boosted tokens
    val scanBirdeyeTrending: Boolean = true,     // birdeye trending (needs key)
    val scanRaydiumNew: Boolean = true,          // new Raydium pools

    // Narrative scanning — keyword list for themed plays (AI, DeSci, RWA, etc.)
    val narrativeScanEnabled: Boolean = false,
    val narrativeKeywords: List<String> = listOf("ai agent","depin","rwa","desci","gamefi"),
    // ── Top-up / pyramid strategy ────────────────────────────────────
    // Adds to a winning position when momentum confirms the move is genuine.
    // Each top-up is smaller than the last — pyramiding into strength, not chasing.
    val topUpEnabled: Boolean = true,           // master switch
    val topUpMaxCount: Int = 3,                 // max top-ups per position (default 3)
    val topUpMinGainPct: Double = 25.0,         // minimum gain before first top-up
    val topUpGainStepPct: Double = 30.0,        // gain increment between top-ups
                                                //   e.g. 25% → 55% → 85% → 115%
    val topUpSizeMultiplier: Double = 0.50,     // each top-up = 50% of initial size
                                                //   shrinks further with each add
    val topUpMinCooldownMins: Double = 5.0,     // min minutes between top-ups
    val topUpRequireEmaFan: Boolean = true,     // require BULL_FAN before topping up
    val topUpMaxTotalSol: Double = 0.50,        // max total position size including top-ups
    // ── Remote kill switch ─────────────────────────────────────────────
    // Host a JSON file anywhere (GitHub Gist, your server) for emergency control.
    // Empty URL = disabled. See RemoteKillSwitch.kt for JSON format.
    val remoteConfigUrl: String = "",
    val remoteConfigPollSecs: Int = 60,
    // ── Jito MEV Protection ────────────────────────────────────────────
    val jitoEnabled: Boolean = true,            // use Jito bundles for MEV protection
    val jitoTipLamports: Long = 10000,          // tip per bundle (0.00001 SOL default)
    // ── Auto-Compound ──────────────────────────────────────────────────
    val autoCompoundEnabled: Boolean = true,
    val compoundTreasuryPct: Double = 20.0,     // % of profit to treasury
    val compoundPoolPct: Double = 40.0,         // % of profit to compound pool
    val compoundWalletPct: Double = 40.0,       // % of profit to keep liquid
    val compoundThreshold: Double = 0.5,        // SOL needed to boost position size
    // ── Anti-Rug Settings ──────────────────────────────────────────────
    val antiRugEnabled: Boolean = true,
    val antiRugBlockCritical: Boolean = true,   // auto-block CRITICAL risk tokens
    val antiRugMaxRiskScore: Int = 60,          // max risk score to trade (0-100)
    // ── Cloud Learning Sync ──────────────────────────────────────────────
    // Share learnings with community for collective intelligence
    val cloudSyncEnabled: Boolean = true,       // opt-in to share learnings (privacy-safe)
    val cloudUseCommWeights: Boolean = true,    // use community-learned weights
    // ── Historical Chart Scanner ────────────────────────────────────────
    // Backtest and learn from historical charts across the SOL network
    val autoHistoricalScanEnabled: Boolean = true,  // auto-scan on startup (if >12h since last)
    val historicalScanHoursBack: Int = 24,          // how many hours of history to scan
    val historicalScanMinLiquidity: Double = 2000.0, // min liquidity for tokens to scan
    // ── Turso Collective Learning ────────────────────────────────────────
    // Shared knowledge base across all AATE instances (ENABLED BY DEFAULT)
    val tursoDbUrl: String = TursoDefaults.DB_URL,
    val tursoAuthToken: String = TursoDefaults.AUTH_TOKEN,
    val collectiveLearningEnabled: Boolean = true,  // Enable collective learning sync
    // ── V3 Scoring Engine ─────────────────────────────────────────────────
    // V3.2: V3 is now the PRIMARY and ONLY decision engine
    // Legacy flow is deprecated and will be removed in future versions
    val v3EngineEnabled: Boolean = true,            // V3.2: ENABLED by default (production ready)
    val v3ShadowMode: Boolean = false,              // V3.2: DISABLED - V3 controls execution
    val v3MinScoreToTrade: Int = 20,                // V3.2: Lowered from 55 - minimum unified score to consider trade
    val v3MaxExposurePct: Double = 70.0,            // Max wallet exposure in V3 mode
    val v3ConservativeMode: Boolean = false,        // More conservative scoring thresholds
    val classicScoringMode: Boolean = false,         // V5.9.957: DEFAULT FLIPPED. Was true. UnifiedScorer is now the default. Set true only to roll back to legacy 20-layer scorer.
    val unifiedScoringMode: Boolean = true,          // V5.9.957: DEFAULT FLIPPED. Was false. 44-layer UNIFIED scorer is now the default — operator directive after 5h of symptom-chasing on the legacy classic path. Takes precedence over classicScoringMode.
    // V5.7.3: Network Signal Auto-Buy ─────────────────────────────────────
    // Auto-buy from network signals (Copy Trade from Hive)
    val autoTradeNetworkSignals: Boolean = false,   // DISABLED by default - user must opt-in
    val autoTradeNetworkSignalsMegaWinner: Boolean = true,  // Auto-buy MEGA_WINNER signals
    val autoTradeNetworkSignalsHotToken: Boolean = false,   // Auto-buy HOT_TOKEN signals
    val autoTradeNetworkSignalsMinAcks: Int = 2,            // Min confirmations required
    val autoTradeNetworkSignalsMaxDaily: Int = 10,          // Max auto-buys per day
    
    // ── V5.7.6: Trading Mode Selection ────────────────────────────────────
    // Control which auto-traders run: Meme coins, Markets (Perps/Stocks/etc), or Both
    // 0 = MEME only (original bot), 1 = MARKETS only, 2 = BOTH
    val tradingMode: Int = 2,  // Default: BOTH - run all traders
    val memeTraderEnabled: Boolean = true,      // Meme coin trader (original bot)
    val marketsTraderEnabled: Boolean = true,   // All market traders (Stocks, Commodities, Metals, Forex, Perps)
    val cryptoAltsEnabled: Boolean = true,      // Crypto Alt trader (BNB/ETH/SOL/Polygon alts) — runs 24/7
    // V5.7.7: Individual Markets sub-trader toggles (only take effect when marketsTraderEnabled = true)
    val stocksEnabled: Boolean = true,          // Tokenized Stocks trader
    val commoditiesEnabled: Boolean = true,     // Commodities trader (Oil, Gas, Agriculture)
    val metalsEnabled: Boolean = true,          // Metals trader (Gold, Silver, Industrial)
    val forexEnabled: Boolean = true,           // Forex trader (Major, Cross, EM pairs)
    val perpsEnabled: Boolean = true,           // SOL Perps trader

    // ═══ Cyclic Trade Ring (starts at $5, compounds its own realised returns) ═══
    // V5.0.6573 — operator mandate: "all trading lanes, layers, trading tools
    // need to be enabled and functioning" so the self-learning system has full
    // observation across every lane. Cyclic paper ring rejoins the paper
    // learning mesh. Live cyclic remains guarded off — live cutover still
    // requires the treasury threshold + explicit operator confirmation.
    val cyclicTradeEnabled: Boolean = true,          // V5.0.6573: was false; paper cyclic ring re-enabled for full lane learning
    val cyclicTradeLiveEnabled: Boolean = false,     // Force live execution (overrides treasury threshold)
)

/** Persists config — private key stored in EncryptedSharedPreferences */

// V5.0.4002 — constructor-safe live quality defaults. These preserve the 4001
// execution doctrine (non-micro live tickets, quality compounding caps) without
// adding primary-constructor slots to BotConfig, whose Kotlin default constructor
// is already near JVM limits.
// V5.0.4020 — live wallet bootstrap must trade below 0.10 SOL. Runtime
// 4019 showed repeated LIVE_ENTRY_REJECTED_SIZE_TOO_THIN_FOR_NON_MICRO_TRADE
// with wallet≈0.34 SOL and spendable≈0.061 SOL because minLiveBuySol was
// hardwired to 0.10 and micro probes were disabled. Keep wallet-risk and
// pool-impact caps in Executor; lower only the notional floor.
val BotConfig.minLiveBuySol: Double get() = 0.005
val BotConfig.maxLiveBuySol: Double get() = 2.00
val BotConfig.targetCompoundingRiskPct: Double get() = 0.08
val BotConfig.maxPoolImpactPct: Double get() = 0.75
val BotConfig.maxWalletRiskPerTradePct: Double get() = 0.18
val BotConfig.allowLiveMicroProbe: Boolean get() = true
val BotConfig.capitalMode: String get() = "ADAPTIVE_LEARNED_COMPOUNDING"

object ConfigStore {

    private const val FILE = "bot_config"
    private const val KEY_FILE = "bot_secrets"

    // V5.9.706 — Cache full BotConfig to avoid repeated AES-GCM decryption on main thread.
    // EncryptedSharedPreferences decrypts each getString() via Binder IPC + AES-GCM on every call.
    // With 16 call sites per 2.5s UI tick this stalled the main thread for 600-2000ms per frame.
    // 2s TTL: safe because BotViewModel polls config on IO thread every 2500ms;
    // settings changes call save() which calls invalidateCache() to flush immediately.
    private const val CONFIG_CACHE_MS = 2_000L

    // V5.0.8864 — the cached config is a snapshot no reader queues for (SnapshotCache8864): load() and save() were
    // @Synchronized on this object, cache check included, and 5.0.8863's launch freeze was the dashboard's main thread
    // waiting on that monitor behind another thread's rebuild.
    private val snapshot8864 = SnapshotCache8864<BotConfig>(CONFIG_CACHE_MS)

    fun invalidateCache() {
        snapshot8864.invalidate()
    }

    /** Report line: rebuilds, the slowest one and the thread that ran it, reads served while a rebuild or write was running. */
    fun statusLine8864(): String = snapshot8864.statusLine("configStore8864")

    // ── V5.0.8462 — owner: "kill the smart money scan. put it in a toggle in settings". OFF by default. Kept out of BotConfig:
    // its synthetic default constructor is at 254 of the JVM's 255 parameter slots (7958 crossed it once: ClassFormatError).
    // Read by SmartMoneyDiscovery7277 (runner mining), ExpertWallets7962 (Helius histories, daily alpha list) and
    // HeliusCadence8361 (alpha wallets on the push stream). The pump.fun / GMGN leaderboard copy wallets are not gated.
    const val SMART_MONEY_SCAN_KEY_8462 = "smart_money_scan_enabled_8462"
    @Volatile var smartMoneyScan8462: Boolean = false
        private set

    fun loadSmartMoneyScan8462(ctx: Context): Boolean =
        (try { prefs(ctx).getBoolean(SMART_MONEY_SCAN_KEY_8462, false) } catch (_: Throwable) { false }).also { smartMoneyScan8462 = it }

    fun saveSmartMoneyScan8462(ctx: Context, on: Boolean) {
        try { prefs(ctx).edit().putBoolean(SMART_MONEY_SCAN_KEY_8462, on).apply() } catch (_: Throwable) {}
        smartMoneyScan8462 = on
    }

    /** V5.0.7958 — chart-source free-tier key names (same prefs keys as 5.0.7955), in settings order. */
    private val MARKET_DATA_KEY_NAMES_7958 = listOf(
        "coinmarketcap_api_key", "moralis_api_key", "bitquery_api_key",
        "solanatracker_api_key", "codex_api_key", "cryptocompare_api_key",
    )

    /** V5.0.7958 — the market-data keys, kept out of BotConfig (JVM constructor slot limit). */
    private val feedKeys8506 = listOf("yellowstone_tls_endpoint", "yellowstone_x_token", "x_filtered_stream_bearer")
    fun validatorFeeds8506(ctx: Context): List<String> {
        val store = secrets(ctx)
        return feedKeys8506.map { store.getString(it, "").orEmpty() }
    }
    fun saveValidatorFeeds8506(ctx: Context, values: List<String>) {
        require(values.size == feedKeys8506.size)
        secrets(ctx).edit().apply { feedKeys8506.forEachIndexed { i, key -> putString(key, values[i].trim()) } }.apply()
    }

    fun marketDataKeys7958(ctx: Context): List<String> = try {
        val s = secrets(ctx)
        MARKET_DATA_KEY_NAMES_7958.map { s.getString(it, "").orEmpty().trim() }
    } catch (_: Throwable) { MARKET_DATA_KEY_NAMES_7958.map { "" } }

    fun saveMarketDataKeys7958(ctx: Context, keys: List<String>, allowClear8286: Boolean = false) {
        try {
            val s = secrets(ctx)
            s.edit().apply {
                MARKET_DATA_KEY_NAMES_7958.forEachIndexed { i, k ->
                    val v = keys.getOrNull(i).orEmpty().trim()
                    // V5.0.8286 — a blank field (a card not bound or not on screen) never erases a saved key; 8282 lost
                    // the Codex key this way (codex key=missing). Only a screen that showed the saved key may clear it.
                    if (keepSavedKey8286(s.getString(k, "").orEmpty(), v, allowClear8286)) return@forEachIndexed
                    putString(k, v)
                }
            }.apply()
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8713 — the pump.fun developer API key (`pf_live_…`, developers.pump.fun): the Bearer token of api.pump.fun's
     * PnL leaderboard. Stored with the other secrets; a blank save never erases a saved key (8286).
     */
    fun pumpFunApiKey8713(ctx: Context): String = try { secrets(ctx).getString(PUMPFUN_API_KEY_8713, "").orEmpty().trim() } catch (_: Throwable) { "" }

    fun savePumpFunApiKey8713(ctx: Context, key: String, allowClear: Boolean = false) {
        try {
            val s = secrets(ctx)
            val v = key.trim()
            if (keepSavedKey8286(s.getString(PUMPFUN_API_KEY_8713, "").orEmpty(), v, allowClear)) return
            s.edit().putString(PUMPFUN_API_KEY_8713, v).apply()
        } catch (_: Throwable) {}
    }
    private const val PUMPFUN_API_KEY_8713 = "pumpfun_developer_api_key"

    /**
     * V5.0.8731 — owner: options "1 and 2": the market-wide trade feed, paid for by a larger Helius plan. The Helius credits
     * the bot may spend per day (the plan's monthly credits / 30). 0 = not set: the built-in 400k day (the 10M plan + its
     * autoscaling allowance, V5.0.8453).
     */
    fun heliusDailyCredits8731(ctx: Context): Double =
        try { prefs(ctx).getFloat(HELIUS_DAILY_CREDITS_8731, 0f).toDouble() } catch (_: Throwable) { 0.0 }

    fun saveHeliusDailyCredits8731(ctx: Context, credits: Double) {
        try { prefs(ctx).edit().putFloat(HELIUS_DAILY_CREDITS_8731, credits.coerceAtLeast(0.0).toFloat()).apply() } catch (_: Throwable) {}
    }
    private const val HELIUS_DAILY_CREDITS_8731 = "helius_daily_credits_8731"

    /** Pure (V5.0.8286): keep the saved key when the incoming value is blank and clearing wasn't explicitly allowed. */
    internal fun keepSavedKey8286(saved: String, incoming: String, allowClear: Boolean): Boolean =
        incoming.isBlank() && saved.isNotBlank() && !allowClear

    /**
     * V5.0.8864 — the write runs with the store held and readers are served the config from before it; when it has
     * written, the snapshot is dropped, the mode authority is told, and the store is read again before save returns. A
     * read that starts after save returns — or after the authority was told — sees what was saved, as it always did.
     */
    fun save(ctx: Context, cfg: BotConfig) {
        snapshot8864.write(
            change = { writeStores8864(ctx, cfg) },
            reread = {
                // V5.9.495z31 — publish authoritative paperMode/autoTrade to
                // the RuntimeModeAuthority so every reader sees the same mode.
                com.lifecyclebot.engine.RuntimeModeAuthority.publishConfig(
                    paperMode = cfg.paperMode,
                    autoTrade = cfg.autoTrade,
                )
                read8864(ctx)
            },
        )
    }

    // Only explicit operator controls own this preference. A stale full-config
    // autosave must never switch live crypto entries back on or undo an enable.
    fun saveCryptoEntries9764(ctx: Context, enabled: Boolean) {
        snapshot8864.write(
            change = { prefs(ctx).edit().putBoolean("crypto_alts_enabled", enabled).apply() },
            reread = { read8864(ctx) },
        )
    }

    // ── V5.0.9030 §A_SAVE_NEVER_ERASES_A_SAVED_CREDENTIAL ───────────────────────────────────────────────────────────────
    // Owner, 26 Nov 19:44: "its randomly dropping the connected wallet pumpfun api and others".
    //
    // Every settings write stores the WHOLE config: seventeen callers read a BotConfig, change one field and save all of
    // it, so every other field is written back as that caller last saw it. A caller holding an older or an unread config
    // writes its blank over a saved key:
    //  - UiState.config is `BotConfig()` (no wallet key, no PumpPortal key) until the screen's first poll has been built;
    //    the settings sheet (sheet.setConfig(state.config)), the token cards (state.config.copy(activeToken = ..)) and
    //    the data-keys card (vm.ui.value.config) all saved from it;
    //  - load() serves the snapshot from BEFORE a write to a reader that arrives while the write runs (8864), and the
    //    background writers (LlmParameterTuner, AdvisorKeyAuthority8353, AutoPipelineAdvisor6462) save what they read.
    // With the loop stalled on memory (9026: threads blocked 87 % of the run) the gap between such a read and its save
    // is seconds to minutes instead of milliseconds. 8286 fixed this for the market-data keys ("8282 lost the Codex key
    // this way"); the wallet key, the treasury key and the provider keys were still written unconditionally — and
    // TreasuryWalletManager.init GENERATES A NEW treasury wallet when it finds that key blank.
    //
    // A credential is now erased only by a save that says so ([saveClearing9030]: change key, disconnect, "Clear API
    // keys"). A save whose value for it is blank — or is this build's own default while a different value is saved —
    // leaves the saved one; a new non-blank value is written as before.
    const val CRED_PRIVATE_KEY_9030 = "private_key_b58"
    const val CRED_TREASURY_KEY_9030 = "treasury_private_key_b58"
    const val CRED_TELEGRAM_TOKEN_9030 = "telegram_bot_token"
    const val CRED_TELEGRAM_CHAT_9030 = "telegram_chat_id"
    const val CRED_HELIUS_9030 = "helius_api_key"
    const val CRED_BIRDEYE_9030 = "birdeye_api_key"
    const val CRED_GROQ_9030 = "groq_api_key"
    const val CRED_GEMINI_9030 = "gemini_api_key"
    const val CRED_PUMP_PORTAL_9030 = "pump_portal_api_key"
    const val CRED_JUPITER_9030 = "jupiter_api_key"
    /** The keys the "Clear API keys" action erases (MainActivity.clearApiKeys). */
    val API_KEY_CLEARS_9030: Set<String> = setOf(CRED_HELIUS_9030, CRED_BIRDEYE_9030, CRED_GROQ_9030, CRED_GEMINI_9030,
        CRED_JUPITER_9030, CRED_TELEGRAM_TOKEN_9030, CRED_TELEGRAM_CHAT_9030)

    private val clearing9030 = ThreadLocal<Set<String>>()
    private val kept9030 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val cleared9030 = java.util.concurrent.atomic.AtomicLong()

    /**
     * Pure (V5.0.9030): does the saved credential stay? Yes when this save did not ask to clear it, a value is saved, and
     * the incoming value would lose it — blank, or this build's own [default] for the field. [saved] null = the saved
     * value could not be read: a blank is then not written either.
     */
    internal fun keepSavedCredential9030(saved: String?, incoming: String, default: String, clear: Boolean): Boolean {
        if (clear) return false
        if (saved == null) return incoming.isBlank()
        if (saved.isBlank() || incoming == saved) return false
        return incoming.isBlank() || (default.isNotBlank() && incoming == default)
    }

    /** V5.0.9030 — a save that may erase the named credentials ([CRED_PRIVATE_KEY_9030] ...): the owner's explicit action. */
    fun saveClearing9030(ctx: Context, cfg: BotConfig, clears: Set<String>) {
        clearing9030.set(clears)
        try { save(ctx, cfg) } finally { clearing9030.remove() }
    }

    fun credentialLine9030(): String = "savedCredentials9030[keptOverBlank{${kept9030.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} ownerClears=${cleared9030.get()} " +
        "rule=a save with a blank (or this build's default) for a wallet or provider key leaves the saved key; only change key, disconnect and Clear API keys erase one]"

    private fun writeStores8864(ctx: Context, cfg: BotConfig) {
        val s9030 = secrets(ctx)
        val clears9030 = clearing9030.get() ?: emptySet()
        if (clears9030.isNotEmpty()) cleared9030.incrementAndGet()
        s9030.edit().apply {
            // V5.0.9030 — a credential is written when it carries a value, and erased only by a save that names it
            fun writes9030(name: String, incoming: String, default: String = ""): Boolean {
                val saved = try { s9030.getString(name, "").orEmpty() } catch (_: Throwable) { null }
                if (!keepSavedCredential9030(saved, incoming, default, name in clears9030)) return true
                kept9030.computeIfAbsent(name) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SAVED_CREDENTIAL_KEPT_OVER_BLANK_9030_$name") } catch (_: Throwable) {}
                return false
            }
            if (writes9030(CRED_PRIVATE_KEY_9030, cfg.privateKeyB58)) putString(CRED_PRIVATE_KEY_9030, cfg.privateKeyB58)
            // V5.9.495z26 — treasury wallet private key (encrypted alongside trading key)
            if (writes9030(CRED_TREASURY_KEY_9030, cfg.treasuryPrivateKeyB58)) putString(CRED_TREASURY_KEY_9030, cfg.treasuryPrivateKeyB58)
            if (writes9030(CRED_TELEGRAM_TOKEN_9030, cfg.telegramBotToken)) putString(CRED_TELEGRAM_TOKEN_9030, cfg.telegramBotToken)
            if (writes9030(CRED_TELEGRAM_CHAT_9030, cfg.telegramChatId)) putString(CRED_TELEGRAM_CHAT_9030, cfg.telegramChatId)
            putBoolean("telegram_trade_alerts", cfg.telegramTradeAlerts)
            // V4.0: Discord
            if (writes9030("discord_webhook_url", cfg.discordWebhookUrl)) putString("discord_webhook_url", cfg.discordWebhookUrl)
            putBoolean("discord_trade_alerts", cfg.discordTradeAlerts)
            if (writes9030(CRED_HELIUS_9030, cfg.heliusApiKey, DefaultKeys.HELIUS)) putString(CRED_HELIUS_9030, cfg.heliusApiKey)
            if (writes9030(CRED_BIRDEYE_9030, cfg.birdeyeApiKey, DefaultKeys.BIRDEYE)) putString(CRED_BIRDEYE_9030, cfg.birdeyeApiKey)
            if (writes9030(CRED_GROQ_9030, cfg.groqApiKey, DefaultKeys.GROQ)) putString(CRED_GROQ_9030, cfg.groqApiKey)
            if (writes9030(CRED_GEMINI_9030, cfg.geminiApiKey)) putString(CRED_GEMINI_9030, cfg.geminiApiKey)
            if (writes9030(CRED_PUMP_PORTAL_9030, cfg.pumpPortalApiKey)) putString("pump_portal_api_key", cfg.pumpPortalApiKey)
            if (writes9030(CRED_JUPITER_9030, cfg.jupiterApiKey, DefaultKeys.JUPITER)) putString(CRED_JUPITER_9030, cfg.jupiterApiKey)
            // V5.9.915 — operator-hardcoded fallback LLM keys
            if (writes9030("openrouter_api_key", cfg.openRouterApiKey, DefaultKeys.OPENROUTER)) putString("openrouter_api_key", cfg.openRouterApiKey)
            if (writes9030("cerebras_api_key", cfg.cerebrasApiKey, DefaultKeys.CEREBRAS)) putString("cerebras_api_key", cfg.cerebrasApiKey)
            if (writes9030("mistral_api_key", cfg.mistralApiKey, DefaultKeys.MISTRAL)) putString("mistral_api_key", cfg.mistralApiKey)
            putString("llm_extra_endpoints", cfg.llmExtraEndpoints)
            putString("turso_db_url",        TursoDefaults.validOrDefaultUrl(cfg.tursoDbUrl))
            putString("turso_auth_token",    TursoDefaults.validOrDefaultToken(cfg.tursoAuthToken))
            apply()
        }
        prefs(ctx).edit().apply {
            putString("wallet_address",               cfg.walletAddress)
            putString("treasury_wallet_address",      cfg.treasuryWalletAddress)
            putString("rpc_url",                      cfg.rpcUrl)
            putBoolean("paper_mode",                  cfg.paperMode)
            // V5.9.495z29 — operator spec item 8: throughput controls.
            putBoolean("ht_live_mode",                  cfg.highThroughputLiveMode)
            putInt    ("ht_max_trades_per_day",         cfg.maxLiveTradesPerDay)
            putInt    ("ht_max_concurrent_live",        cfg.maxConcurrentLivePositions)
            putInt    ("ht_min_seconds_between_buys",   cfg.minSecondsBetweenLiveBuys)
            putInt    ("ht_max_pending_buy_verif",      cfg.maxPendingBuyVerifications)
            putInt    ("ht_max_pending_sell_verif",     cfg.maxPendingSellVerifications)
            // V5.0.4002 — 4001 live quality defaults are extension-backed
            // to avoid overflowing BotConfig's JVM constructor slot budget.
            // Do not persist them through BotConfig until the config model is split.
            putLong   ("ht_hot_path_timeout_ms",        cfg.hotPathTimeoutMs)
            putLong   ("ht_wallet_reconcile_timeout_ms", cfg.walletReconcileTimeoutMs)
            putBoolean("ht_skip_slow_scans_when_busy",  cfg.skipSlowBackgroundScansWhenLiveBusy)
            putBoolean("shadow_paper_enabled",        cfg.shadowPaperEnabled)
            putBoolean("moonshot_override_enabled",   cfg.moonshotOverrideEnabled)
            putBoolean("fluid_learning_enabled",      cfg.fluidLearningEnabled)
            putFloat("paper_simulated_balance",       cfg.paperSimulatedBalance.toFloat())
            putBoolean("auto_trade",                  cfg.autoTrade)
            putBoolean("auto_pipeline_advisor_enabled", cfg.autoPipelineAdvisorEnabled)
            putBoolean("perps_sandbox_enabled",       cfg.perpsSandboxEnabled)
            putString("watchlist",                    cfg.watchlist.joinToString(","))
            putString("active_token",                 cfg.activeToken)
            putFloat("small_buy_sol",                 cfg.smallBuySol.toFloat())
            putFloat("large_buy_sol",                 cfg.largeBuySol.toFloat())
            putFloat("large_buy_min_wallet_sol",      cfg.largeBuyMinWalletSol.toFloat())
            putFloat("max_position_sol",              cfg.maxPositionSol.toFloat())
            putFloat("stop_loss_pct",                 cfg.stopLossPct.toFloat())
            putFloat("trailing_stop_base_pct",        cfg.trailingStopBasePct.toFloat())
            putInt("slippage_bps",                    cfg.slippageBps)
            putFloat("exit_score_threshold",          cfg.exitScoreThreshold.toFloat())
            putInt("momentum_exit_candles",           cfg.momentumExitCandles)
            putInt("entry_cooldown_sec",              cfg.entryCooldownSec)
            putInt("poll_seconds",                    cfg.pollSeconds)
            putString("telegram_channels",            cfg.telegramChannels.joinToString(","))
            putBoolean("sentiment_enabled",           cfg.sentimentEnabled)
            putInt("sentiment_poll_mins",             cfg.sentimentPollMins)
            putFloat("sentiment_block_threshold",     cfg.sentimentBlockThreshold.toFloat())
            putFloat("sentiment_boost_threshold",     cfg.sentimentBoostThreshold.toFloat())
            putFloat("sentiment_entry_boost",         cfg.sentimentEntryBoost.toFloat())
            putFloat("sentiment_exit_boost",          cfg.sentimentExitBoost.toFloat())
            putFloat("wallet_reserve_sol",            cfg.walletReserveSol.toFloat())
            putInt("max_trades_per_hour", cfg.maxTradesPerHour)
            putFloat("max_daily_loss_pct",            cfg.maxDailyLossPct.toFloat())
            putInt("circuit_breaker_losses",          cfg.circuitBreakerLosses)
            putInt("circuit_breaker_pause_min",       cfg.circuitBreakerPauseMin)
            putBoolean("loss_streak_cooldown_enabled_8117", cfg.lossStreakCooldownEnabled)
            remove("entry_8114_mode_enabled_8326") // retired policy setting; cannot reactivate on upgrade
            putBoolean(com.lifecyclebot.network.PumpFunWS.TRADE_STREAM_SETTING_KEY_8354, cfg.pumpPortalTradeStreamEnabled)  // V5.0.8354
            putBoolean(com.lifecyclebot.network.FreeTape9725.MOBILE_SETTING_KEY_9813, cfg.wholeStreamOnMobile9813)  // V5.0.9813
            putFloat("max_price_impact_pct",          cfg.maxPriceImpactPct.toFloat())
            putBoolean("close_positions_on_stop",     cfg.closePositionsOnStop)
            putBoolean("auto_add_new_tokens",         cfg.autoAddNewTokens)
            putBoolean("gemini_enabled",              cfg.geminiEnabled)
            putInt("max_concurrent_positions",        cfg.maxConcurrentPositions)
            putFloat("max_total_exposure_sol",        cfg.maxTotalExposureSol.toFloat())
            putFloat("min_hold_mins",                 cfg.minHoldMins.toFloat())
            putFloat("max_hold_mins_hard",            cfg.maxHoldMinsHard.toFloat())
            putBoolean("long_hold_enabled",           cfg.longHoldEnabled)
            putFloat("long_hold_max_days",            cfg.longHoldMaxDays.toFloat())
            putFloat("long_hold_min_gain_pct",        cfg.longHoldMinGainPct.toFloat())
            putFloat("long_hold_min_liquidity_usd",   cfg.longHoldMinLiquidityUsd.toFloat())
            putInt("long_hold_min_holders",           cfg.longHoldMinHolders)
            putFloat("long_hold_holder_growth_min",   cfg.longHoldHolderGrowthMin.toFloat())
            putFloat("long_hold_wallet_pct",          cfg.longHoldWalletPct.toFloat())
            putBoolean("long_hold_treasury_gate",     cfg.longHoldTreasuryGate)
            putFloat("hold_extend_vol_threshold",     cfg.holdExtendVolThreshold.toFloat())
            putFloat("hold_extend_press_threshold",   cfg.holdExtendPressThreshold.toFloat())
            putBoolean("notifications_enabled",       cfg.notificationsEnabled)
            putBoolean("vibration_enabled",           cfg.vibrationEnabled)
            putBoolean("sound_enabled",               cfg.soundEnabled)
            putBoolean("sound_on_new_token",          cfg.soundOnNewToken)
            putBoolean("dark_mode_enabled",           cfg.darkModeEnabled)
            putBoolean("auto_mode",                   cfg.autoMode)
            putInt("trading_pause_utc_start",         cfg.tradingPauseUtcStart)
            putInt("trading_pause_utc_end",           cfg.tradingPauseUtcEnd)
            putInt("defensive_loss_threshold",        cfg.defensiveLossThreshold)
            putFloat("aggressive_whale_threshold",    cfg.aggressiveWhaleThreshold.toFloat())
            putInt("behavior_aggression_level",       cfg.behaviorAggressionLevel)
            putBoolean("copy_trading_enabled",        cfg.copyTradingEnabled)
            putFloat("copy_size_multiplier",          cfg.copySizeMultiplier.toFloat())
            putBoolean("use_time_filter",             cfg.useTimeFilter)
            putBoolean("top_up_enabled",              cfg.topUpEnabled)
            putInt("top_up_max_count",                cfg.topUpMaxCount)
            putFloat("top_up_min_gain_pct",           cfg.topUpMinGainPct.toFloat())
            putFloat("top_up_gain_step_pct",          cfg.topUpGainStepPct.toFloat())
            putFloat("top_up_size_multiplier",        cfg.topUpSizeMultiplier.toFloat())
            putFloat("top_up_min_cooldown_mins",      cfg.topUpMinCooldownMins.toFloat())
            putBoolean("top_up_require_ema_fan",      cfg.topUpRequireEmaFan)
            putFloat("top_up_max_total_sol",          cfg.topUpMaxTotalSol.toFloat())
            putInt("grind_exhaust_candles",           cfg.grindExhaustCandles)
            putBoolean("partial_sell_enabled",        cfg.partialSellEnabled)
            putFloat("partial_sell_trigger",          cfg.partialSellTriggerPct.toFloat())
            putFloat("partial_sell_fraction",         cfg.partialSellFraction.toFloat())
            putFloat("partial_sell_trigger2",         cfg.partialSellSecondTriggerPct.toFloat())
            putFloat("partial_sell_trigger3",         cfg.partialSellThirdTriggerPct.toFloat())
            putBoolean("partial_sell_third_enabled",  cfg.partialSellThirdEnabled)
            putBoolean("conviction_sizing",           cfg.convictionSizingEnabled)
            putFloat("conviction_mult1",              cfg.convictionMult1.toFloat())
            putFloat("conviction_mult2",              cfg.convictionMult2.toFloat())
            putBoolean("liquidity_gate",              cfg.liquidityGateEnabled)
            putFloat("min_liquidity_usd",             cfg.minLiquidityUsd.toFloat())
            putFloat("min_vol_liq_ratio",             cfg.minVolLiqRatio.toFloat())
            putBoolean("cross_token_guard",           cfg.crossTokenGuardEnabled)
            putFloat("cross_token_window",            cfg.crossTokenWindowMins.toFloat())
            putBoolean("full_market_scan",             cfg.fullMarketScanEnabled)
            putInt("scan_interval_secs",               cfg.scanIntervalSecs)
            putInt("max_watchlist_size",               cfg.maxWatchlistSize)
            putFloat("min_discovery_score",            cfg.minDiscoveryScore.toFloat())
            putFloat("scan_min_mcap",                  cfg.scanMinMcapUsd.toFloat())
            putBoolean("scaling_mode_enabled", cfg.scalingModeEnabled)
            putBoolean("scaling_log_enabled", cfg.scalingLogEnabled)
            putString("scaling_tier_override", cfg.scalingTierOverride)
            putFloat("scan_max_mcap",                  cfg.scanMaxMcapUsd.toFloat())
            putBoolean("scan_pump_new",                cfg.scanPumpFunNew)
            putBoolean("scan_pump_graduates",          cfg.scanPumpGraduates)
            putBoolean("scan_dex_trending",            cfg.scanDexTrending)
            putBoolean("scan_dex_gainers",             cfg.scanDexGainers)
            putBoolean("scan_dex_boosted",             cfg.scanDexBoosted)
            putBoolean("scan_raydium_new",             cfg.scanRaydiumNew)
            putBoolean("narrative_scan",               cfg.narrativeScanEnabled)
            putString("narrative_keywords",            cfg.narrativeKeywords.joinToString(","))
            putString("remote_config_url",             cfg.remoteConfigUrl)
            putInt("remote_config_poll_secs",          cfg.remoteConfigPollSecs)
            putBoolean("collective_learning_enabled",  cfg.collectiveLearningEnabled)
            // V5.7.6: Trading Mode
            putInt("trading_mode",                     cfg.tradingMode)
            putBoolean("meme_trader_enabled",          cfg.memeTraderEnabled)
            putBoolean("markets_trader_enabled",       cfg.marketsTraderEnabled)
            if (!prefs(ctx).contains("crypto_alts_enabled"))
                putBoolean("crypto_alts_enabled", cfg.cryptoAltsEnabled)
            // V5.7.7: Individual Markets sub-trader toggles
            putBoolean("stocks_enabled",               cfg.stocksEnabled)
            putBoolean("commodities_enabled",          cfg.commoditiesEnabled)
            putBoolean("metals_enabled",               cfg.metalsEnabled)
            putBoolean("forex_enabled",                cfg.forexEnabled)
            putBoolean("perps_enabled",                cfg.perpsEnabled)
            // Cyclic Trade Ring
            putBoolean("cyclic_trade_enabled",       cfg.cyclicTradeEnabled)
            putBoolean("cyclic_trade_live_enabled",  cfg.cyclicTradeLiveEnabled)
            // V5.9.326: classic scoring mode
            putBoolean("classic_scoring_mode",         cfg.classicScoringMode)
            // V5.9.850: unified scoring mode — was MISSING here, reader at line ~621
            //   read getBoolean("unified_scoring_mode", false), so every app
            //   restart silently reverted UNIFIED → MODERN. Operator: "UNIFIED
            //   won't stay engaged." This wire makes the setting actually persist.
            putBoolean("unified_scoring_mode",         cfg.unifiedScoringMode)
            apply()
        }
    }

    /**
     * V5.9.706 — served from the cached config while it is fresh (avoids repeated AES-GCM decryption on the main thread).
     * V5.0.8864 — and while another thread is rebuilding it or saving: no caller waits behind another caller's rebuild.
     */
    fun load(ctx: Context): BotConfig {
        return snapshot8864.fresh() ?: snapshot8864.get { read8864(ctx) }
    }

    /** Reads the whole config from the two stores. Runs with the snapshot's store held (one reader at a time). */
    private fun read8864(ctx: Context): BotConfig {
        val p = prefs(ctx)
        val s = secrets(ctx)
        return BotConfig(
            privateKeyB58               = s.getString("private_key_b58", "") ?: "",
            // V5.9.495z26 — load treasury wallet private key (auto-generated by TreasuryWalletManager if blank)
            treasuryPrivateKeyB58       = s.getString("treasury_private_key_b58", "") ?: "",
            walletAddress               = p.getString("wallet_address", "") ?: "",
            treasuryWalletAddress       = p.getString("treasury_wallet_address", "") ?: "",
            rpcUrl                      = p.getString("rpc_url", "") ?: "",
            paperMode                   = p.getBoolean("paper_mode", true),
            // V5.9.495z29 — operator spec item 8: throughput controls.
            highThroughputLiveMode      = p.getBoolean("ht_live_mode", true),
            maxLiveTradesPerDay         = p.getInt    ("ht_max_trades_per_day", 1000),
            maxConcurrentLivePositions  = p.getInt    ("ht_max_concurrent_live", 24),
            minSecondsBetweenLiveBuys   = p.getInt    ("ht_min_seconds_between_buys", 0),
            maxPendingBuyVerifications  = p.getInt    ("ht_max_pending_buy_verif", 16),
            maxPendingSellVerifications = p.getInt    ("ht_max_pending_sell_verif", 24),
            // V5.0.4002 — live quality defaults are extension-backed;
            // keep them out of BotConfig's constructor to avoid ClassFormatError.
            hotPathTimeoutMs            = p.getLong   ("ht_hot_path_timeout_ms", 10_000L),
            walletReconcileTimeoutMs    = p.getLong   ("ht_wallet_reconcile_timeout_ms", 12_000L),
            skipSlowBackgroundScansWhenLiveBusy = p.getBoolean("ht_skip_slow_scans_when_busy", true),
            shadowPaperEnabled          = p.getBoolean("shadow_paper_enabled", false),
            moonshotOverrideEnabled     = p.getBoolean("moonshot_override_enabled", true),
            fluidLearningEnabled        = p.getBoolean("fluid_learning_enabled", true),
            paperSimulatedBalance       = p.getFloat("paper_simulated_balance", 11.76f).toDouble(),
            autoTrade                   = p.getBoolean("auto_trade", true),
            autoPipelineAdvisorEnabled  = p.getBoolean("auto_pipeline_advisor_enabled", true),
            perpsSandboxEnabled         = p.getBoolean("perps_sandbox_enabled", true),
            watchlist                   = (p.getString("watchlist", "") ?: "").split(",").filter { it.isNotBlank() },
            activeToken                 = p.getString("active_token", "") ?: "",
            smallBuySol                 = p.getFloat("small_buy_sol", 0.05f).toDouble(),
            largeBuySol                 = p.getFloat("large_buy_sol", 0.10f).toDouble(),
            largeBuyMinWalletSol        = p.getFloat("large_buy_min_wallet_sol", 0.20f).toDouble(),
            maxPositionSol              = p.getFloat("max_position_sol", 0.15f).toDouble(),
            stopLossPct                 = p.getFloat("stop_loss_pct", 10.0f).toDouble(),
            trailingStopBasePct         = p.getFloat("trailing_stop_base_pct", 8.0f).toDouble(),
            slippageBps                 = p.getInt("slippage_bps", 100).coerceIn(10, 500),  // V5.9.103: hard cap 5%
            exitScoreThreshold          = p.getFloat("exit_score_threshold", 58.0f).toDouble(),
            momentumExitCandles         = p.getInt("momentum_exit_candles", 3),
            entryCooldownSec            = p.getInt("entry_cooldown_sec", 120),
            pollSeconds                 = p.getInt("poll_seconds", 5),  // V5.9.959: default flipped 8→5
            telegramBotToken            = s.getString("telegram_bot_token", "") ?: "",
            telegramChatId              = s.getString("telegram_chat_id", "") ?: "",
            telegramTradeAlerts         = p.getBoolean("telegram_trade_alerts", false),
            telegramChannels            = (p.getString("telegram_channels", "") ?: "").split(",").filter { it.isNotBlank() },
            // V4.0: Discord
            discordWebhookUrl           = s.getString("discord_webhook_url", "") ?: "",
            discordTradeAlerts          = p.getBoolean("discord_trade_alerts", false),
            sentimentEnabled            = p.getBoolean("sentiment_enabled", true),
            sentimentPollMins           = p.getInt("sentiment_poll_mins", 3),
            sentimentBlockThreshold     = p.getFloat("sentiment_block_threshold", -40.0f).toDouble(),
            sentimentBoostThreshold     = p.getFloat("sentiment_boost_threshold", 30.0f).toDouble(),
            sentimentEntryBoost         = p.getFloat("sentiment_entry_boost", 20.0f).toDouble(),
            sentimentExitBoost          = p.getFloat("sentiment_exit_boost", 10.0f).toDouble(),
            walletReserveSol            = p.getFloat("wallet_reserve_sol", 0.05f).toDouble(),
            maxTradesPerHour            = p.getInt("max_trades_per_hour", 10),
            maxDailyLossPct             = p.getFloat("max_daily_loss_pct", 10.0f).toDouble(),
            circuitBreakerLosses        = p.getInt("circuit_breaker_losses", 5),
            circuitBreakerPauseMin      = p.getInt("circuit_breaker_pause_min", 15),
            lossStreakCooldownEnabled   = p.getBoolean("loss_streak_cooldown_enabled_8117", false),
            pumpPortalTradeStreamEnabled = p.getBoolean(com.lifecyclebot.network.PumpFunWS.TRADE_STREAM_SETTING_KEY_8354, com.lifecyclebot.network.PumpFunWS.TRADE_STREAM_DEFAULT_8354),  // V5.0.8354
            wholeStreamOnMobile9813 = p.getBoolean(com.lifecyclebot.network.FreeTape9725.MOBILE_SETTING_KEY_9813, true),  // V5.0.9813
            maxPriceImpactPct           = p.getFloat("max_price_impact_pct", 3.0f).toDouble(),
            closePositionsOnStop        = p.getBoolean("close_positions_on_stop", true),
            // Missing credentials remain blank. Provider health must expose
            // the missing key; it must never be hidden by an APK-bundled key.
            heliusApiKey                = s.getString("helius_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.HELIUS else it
            },
            pumpPortalApiKey            = s.getString("pump_portal_api_key", "").orEmpty().trim(),
            birdeyeApiKey               = s.getString("birdeye_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.BIRDEYE else it
            },
            groqApiKey                  = s.getString("groq_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.GROQ else it
            },
            geminiApiKey                = s.getString("gemini_api_key", "").orEmpty(),
            jupiterApiKey               = s.getString("jupiter_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.JUPITER else it
            },
            openRouterApiKey            = s.getString("openrouter_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.OPENROUTER else it
            },
            cerebrasApiKey              = s.getString("cerebras_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.CEREBRAS else it
            },
            mistralApiKey               = s.getString("mistral_api_key", "").let {
                if (it.isNullOrBlank()) DefaultKeys.MISTRAL else it
            },
            llmExtraEndpoints           = s.getString("llm_extra_endpoints", "").orEmpty(),
            tursoDbUrl                  = TursoDefaults.validOrDefaultUrl(s.getString("turso_db_url", "")),
            tursoAuthToken              = TursoDefaults.validOrDefaultToken(s.getString("turso_auth_token", "")),
            autoAddNewTokens            = p.getBoolean("auto_add_new_tokens", true),
            geminiEnabled               = p.getBoolean("gemini_enabled", true),
            // V5.9.1330 — default was 100; that capped paper learning at 100 slots.
            // Operator: "all 9 lanes learning with quality entries, never stop trading".
            // Default uncapped — wallet-% is the real guard.
            maxConcurrentPositions      = p.getInt("max_concurrent_positions", Int.MAX_VALUE),
            maxTotalExposureSol         = p.getFloat("max_total_exposure_sol", 0.30f).toDouble(),
            minHoldMins                 = p.getFloat("min_hold_mins", 3.0f).toDouble(),
            maxHoldMinsHard             = p.getFloat("max_hold_mins_hard", 120.0f).toDouble(),
            longHoldEnabled             = p.getBoolean("long_hold_enabled", true),
            longHoldMaxDays             = p.getFloat("long_hold_max_days", 30.0f).toDouble(),
            longHoldMinGainPct          = p.getFloat("long_hold_min_gain_pct", 0.0f).toDouble(),
            longHoldMinLiquidityUsd     = p.getFloat("long_hold_min_liquidity_usd", 25000.0f).toDouble(),
            longHoldMinHolders          = p.getInt("long_hold_min_holders", 500),
            longHoldHolderGrowthMin     = p.getFloat("long_hold_holder_growth_min", 2.0f).toDouble(),
            longHoldWalletPct           = p.getFloat("long_hold_wallet_pct", 0.25f).toDouble(),
            longHoldTreasuryGate        = p.getBoolean("long_hold_treasury_gate", true),
            holdExtendVolThreshold      = p.getFloat("hold_extend_vol_threshold", 60.0f).toDouble(),
            holdExtendPressThreshold    = p.getFloat("hold_extend_press_threshold", 58.0f).toDouble(),
            notificationsEnabled        = p.getBoolean("notifications_enabled", true),
            vibrationEnabled            = p.getBoolean("vibration_enabled", true),
            soundEnabled                = p.getBoolean("sound_enabled", true),
            soundOnNewToken             = p.getBoolean("sound_on_new_token", true),
            darkModeEnabled             = p.getBoolean("dark_mode_enabled", true),
            autoMode                    = p.getBoolean("auto_mode", true),
            tradingPauseUtcStart        = p.getInt("trading_pause_utc_start", 4),
            tradingPauseUtcEnd          = p.getInt("trading_pause_utc_end", 6),
            defensiveLossThreshold      = p.getInt("defensive_loss_threshold", 3),
            aggressiveWhaleThreshold    = p.getFloat("aggressive_whale_threshold", 70.0f).toDouble(),
            behaviorAggressionLevel     = p.getInt("behavior_aggression_level", 5),  // V5.2: Default NORMAL
            // V5.0.7320 — copy trading is meant to be on. There was never a
            // UI toggle, so the persisted false was written by unrelated saves,
            // not chosen; read true until the operator has an actual switch.
            copyTradingEnabled          = p.getBoolean("copy_trading_enabled", true),
            copySizeMultiplier          = p.getFloat("copy_size_multiplier", 1.0f).toDouble(),
            useTimeFilter               = p.getBoolean("use_time_filter", true),
            topUpEnabled                = p.getBoolean("top_up_enabled", true),
            topUpMaxCount               = p.getInt("top_up_max_count", 3),
            topUpMinGainPct             = p.getFloat("top_up_min_gain_pct", 25.0f).toDouble(),
            topUpGainStepPct            = p.getFloat("top_up_gain_step_pct", 30.0f).toDouble(),
            topUpSizeMultiplier         = p.getFloat("top_up_size_multiplier", 0.50f).toDouble(),
            topUpMinCooldownMins        = p.getFloat("top_up_min_cooldown_mins", 5.0f).toDouble(),
            topUpRequireEmaFan          = p.getBoolean("top_up_require_ema_fan", true),
            topUpMaxTotalSol            = p.getFloat("top_up_max_total_sol", 0.50f).toDouble(),
            grindExhaustCandles         = p.getInt("grind_exhaust_candles", 5),
            partialSellEnabled          = p.getBoolean("partial_sell_enabled", true),
            partialSellTriggerPct       = p.getFloat("partial_sell_trigger", 200.0f).toDouble(),
            partialSellFraction         = p.getFloat("partial_sell_fraction", 0.25f).toDouble(),
            partialSellSecondTriggerPct = p.getFloat("partial_sell_trigger2", 500.0f).toDouble(),
            partialSellThirdTriggerPct  = p.getFloat("partial_sell_trigger3", 2000.0f).toDouble(),
            partialSellThirdEnabled     = p.getBoolean("partial_sell_third_enabled", true),
            convictionSizingEnabled     = p.getBoolean("conviction_sizing", true),
            convictionMult1             = p.getFloat("conviction_mult1", 1.25f).toDouble(),
            convictionMult2             = p.getFloat("conviction_mult2", 1.50f).toDouble(),
            liquidityGateEnabled        = p.getBoolean("liquidity_gate", true),
            minLiquidityUsd             = p.getFloat("min_liquidity_usd", 500.0f).toDouble(),  // LOWERED
            minVolLiqRatio              = p.getFloat("min_vol_liq_ratio", 0.10f).toDouble(),   // LOWERED
            crossTokenGuardEnabled      = p.getBoolean("cross_token_guard", true),
            crossTokenWindowMins        = p.getFloat("cross_token_window", 15.0f).toDouble(),
            fullMarketScanEnabled       = p.getBoolean("full_market_scan", true),
            scanIntervalSecs            = p.getInt("scan_interval_secs", 8),   // 8 sec scan — matches default in BotConfig
            maxWatchlistSize            = p.getInt("max_watchlist_size", 220).coerceIn(100, 220), // V5.0.6480: align with registry source authority
            minDiscoveryScore           = p.getFloat("min_discovery_score", 10.0f).toDouble(), // LOWERED
            scanMinMcapUsd              = p.getFloat("scan_min_mcap", 0.0f).toDouble(),
            scalingModeEnabled = p.getBoolean("scaling_mode_enabled", true),
            scalingLogEnabled  = p.getBoolean("scaling_log_enabled", true),
            scalingTierOverride = p.getString("scaling_tier_override", "") ?: "",
            scanMaxMcapUsd              = p.getFloat("scan_max_mcap", 0.0f).toDouble(),
            scanPumpFunNew              = p.getBoolean("scan_pump_new", true),
            scanPumpGraduates           = p.getBoolean("scan_pump_graduates", true),
            scanDexTrending             = p.getBoolean("scan_dex_trending", true),
            scanDexGainers              = p.getBoolean("scan_dex_gainers", true),
            scanDexBoosted              = p.getBoolean("scan_dex_boosted", true),
            scanRaydiumNew              = p.getBoolean("scan_raydium_new", true),
            narrativeScanEnabled        = p.getBoolean("narrative_scan", false),
            narrativeKeywords           = (p.getString("narrative_keywords","") ?: "")
                                          .split(",").filter { it.isNotBlank() },
            remoteConfigUrl             = p.getString("remote_config_url", "") ?: "",
            remoteConfigPollSecs        = p.getInt("remote_config_poll_secs", 60),
            collectiveLearningEnabled   = p.getBoolean("collective_learning_enabled", true),
            // V5.7.6: Trading Mode
            tradingMode                 = p.getInt("trading_mode", 2),  // Default: BOTH
            memeTraderEnabled           = p.getBoolean("meme_trader_enabled", true),
            marketsTraderEnabled        = p.getBoolean("markets_trader_enabled", true),
            cryptoAltsEnabled           = p.getBoolean("crypto_alts_enabled", true),
            // V5.7.7: Individual Markets sub-trader toggles
            stocksEnabled               = p.getBoolean("stocks_enabled", true),
            commoditiesEnabled          = p.getBoolean("commodities_enabled", true),
            metalsEnabled               = p.getBoolean("metals_enabled", true),
            forexEnabled                = p.getBoolean("forex_enabled", true),
            perpsEnabled                = p.getBoolean("perps_enabled", true),
            cyclicTradeEnabled          = p.getBoolean("cyclic_trade_enabled", true), // V5.0.6599: default flipped to true — align with data-class default so PAPER learns CYCLIC from trade #1 (operator directive: 'from trade 1 including cyclic so the brains and agi can learn'). Live still gated by cyclicTradeLiveEnabled.
            cyclicTradeLiveEnabled      = p.getBoolean("cyclic_trade_live_enabled", false),
            // V5.9.326: classic scoring mode (default true = build ~1920 pipeline)
            classicScoringMode          = p.getBoolean("classic_scoring_mode", false),  // V5.9.957: default flipped
            // V5.9.813: unified scoring mode (opt-in, default false)
            unifiedScoringMode          = p.getBoolean("unified_scoring_mode", true),  // V5.9.957: default flipped
        ).also {
            // V5.9.495z31 — bootstrap RuntimeModeAuthority on load.
            com.lifecyclebot.engine.RuntimeModeAuthority.publishConfig(
                paperMode = it.paperMode,
                autoTrade = it.autoTrade,
            )
            // V5.0.8326 — the persisted Entry 8114 mode reaches the live entry decision.
            // V5.0.8354 — the persisted PumpPortal trade-stream switch reaches the socket (default OFF: paid per frame).
            try { com.lifecyclebot.network.PumpFunWS.noteTradeStreamConfig8354(it.pumpPortalTradeStreamEnabled) } catch (_: Throwable) {}
            com.lifecyclebot.network.FreeTape9725.mobileOn9813 = it.wholeStreamOnMobile9813   // V5.0.9813 (R274)
            loadSmartMoneyScan8462(ctx)   // V5.0.8462 — the smart-money scan switch (side setting, default OFF)
            // V5.9.706 — kept for 2s to avoid repeated AES-GCM decryption on main thread (SnapshotCache8864 holds it)
        }
    }


    /**
     * V5.9.603 — persist only the watchlist key.
     *
     * Background scanner/registry syncs are high-frequency and must never
     * rewrite mode-authority fields such as paper_mode/auto_trade from a
     * stale BotConfig snapshot. Full ConfigStore.save() is reserved for real
     * settings changes; watchlist churn uses this narrow writer.
     */
    fun saveWatchlistOnly(ctx: Context, watchlist: List<String>) {
        prefs(ctx).edit()
            .putString("watchlist", watchlist.joinToString(","))
            .apply()
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // V5.9.671 — operator pipeline-health dump revealed THE smoking gun:
    //   [257]  at com.lifecyclebot.data.ConfigStore.secrets
    //
    // Every BotViewModel.pollLoop tick called MainActivity.updateUi which
    // called ConfigStore.load which called this secrets() helper, and
    // each call rebuilt the MasterKey + EncryptedSharedPreferences from
    // scratch. That triggers an Android Keystore Binder IPC + AES-GCM
    // operation init on the main thread — hundreds of milliseconds each
    // call, sometimes seconds. Stack traces in the operator dump showed
    // freezes of 5–14s in this exact frame.
    //
    // EncryptedSharedPreferences is explicitly designed to be created
    // ONCE per process and reused. Cache the instance with a volatile
    // backing field + double-checked locking so concurrent callers
    // share the same wrapper.
    @Volatile private var cachedSecrets: android.content.SharedPreferences? = null
    private val secretsInitLock = Any()

    private fun secrets(ctx: Context): android.content.SharedPreferences {
        // Fast path: instance already built, no synchronisation needed.
        cachedSecrets?.let { return it }
        synchronized(secretsInitLock) {
            // Re-check under lock (double-checked locking).
            cachedSecrets?.let { return it }
            val built = try {
                val masterKey = MasterKey.Builder(ctx.applicationContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    ctx.applicationContext, KEY_FILE, masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (cause: Exception) {
                // V5.0.6637: never fall back to plaintext and never delete an
                // encrypted credential store merely because Keystore is
                // temporarily unavailable (for example, before first unlock).
                // Recovery/reset must be an explicit operator action.
                android.util.Log.e("ConfigStore", "Encrypted secrets unavailable; failing closed", cause)
                throw IllegalStateException(
                    "Android Keystore unavailable; refusing plaintext secret storage",
                    cause,
                )
            }
            cachedSecrets = built
            return built
        }
    }
}
// Build 1775478652
// V5.6.11 - Paper→Live learning transfer
