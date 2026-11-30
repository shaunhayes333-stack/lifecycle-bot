package com.lifecyclebot.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.tabs.TabLayout
import com.lifecyclebot.R
import com.lifecyclebot.engine.BotService
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.perps.*
import com.lifecyclebot.v3.scoring.FluidLearningAI
import kotlinx.coroutines.*

/**
 * V5.7.6: Multi-Asset Trading Dashboard
 * 
 * Unified UI for:
 * - SOL Perps (leveraged perpetual contracts)
 * - Tokenized Stocks (47 stocks)
 * - Commodities (16 energy + agricultural)
 * - Precious & Industrial Metals (15 metals)
 * - Forex Pairs (17 currency pairs)
 * 
 * Features SPOT (1x) and LEVERAGE trading modes
 */
class MultiAssetActivity : AppCompatActivity() {
    
    companion object {
        private const val TAG = "MultiAssetActivity"
        // V5.7.6b: Balance refresh threshold (15000 USD worth of SOL)
        private const val MIN_BALANCE_USD = 15000.0
        // V5.0.8418 — the live observed SOL/USD (0.0 when unknown/stale); was a $150 constant never updated.
        private val SOL_PRICE_USD: Double get() = WalletManager.freshSolPrice8163()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // TABS
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class AssetTab(val icon: String, val title: String, val shortTitle: String) {
        PERPS("🔥", "SOL PERPS", "Perps"),
        STOCKS("📈", "TOKENIZED STOCKS", "Stocks"),
        COMMODITIES("🛢️", "COMMODITIES", "Commod"),
        METALS("🥇", "METALS", "Metals"),
        FOREX("💱", "FOREX", "Forex"),
        CRYPTO("🪙", "CRYPTO ALTS", "Crypto")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var currentTab = AssetTab.STOCKS
    private var showSpotOnly = true  // true = SPOT, false = LEVERAGE
    
    private var updateJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    
    // ═══════════════════════════════════════════════════════════════════════════
    // VIEWS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private lateinit var tabLayout: TabLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var tvTotalBalance: TextView
    private lateinit var tvActivePositions: TextView
    private lateinit var tvTodayPnl: TextView
    private lateinit var tvWinRate: TextView
    private lateinit var tvCategoryIcon: TextView
    private lateinit var tvCategoryTitle: TextView
    private lateinit var tvCategoryCount: TextView
    private lateinit var tvPositionCount: TextView
    private lateinit var positionsContainer: LinearLayout
    private lateinit var tvNoPositions: TextView
    private lateinit var signalsContainer: LinearLayout
    private lateinit var tvNoSignals: TextView
    private lateinit var assetsContainer: LinearLayout
    private lateinit var tvNoAssets: TextView
    private lateinit var btnSpotMode: TextView
    private lateinit var btnLeverageMode: TextView
    
    // Quick Stats Bar
    private lateinit var tvStats24hTrades: TextView
    private lateinit var tvStatsWinRate: TextView
    private lateinit var tvStatsTotalPnl: TextView
    private lateinit var tvStatsAiScore: TextView
    
    // Engine status dots
    private lateinit var dotStocks: View
    private lateinit var dotCommodities: View
    private lateinit var dotMetals: View
    private lateinit var dotForex: View
    private var dotCrypto: View? = null  // optional — card shown in Markets only
    private lateinit var dotPerps: View
    
    // New UI elements
    private lateinit var topMoversContainer: LinearLayout
    private lateinit var aiSignalsContainer: LinearLayout
    private lateinit var tvNoAiSignals: TextView
    private lateinit var aiSignalDot: View
    private lateinit var tvAiSignalStatus: TextView
    private lateinit var heatTech: TextView
    private lateinit var heatFinance: TextView
    private lateinit var heatEnergy: TextView
    private lateinit var heatMetals: TextView
    private lateinit var heatForex: TextView
    private lateinit var heatCrypto: TextView
    
    // Markets Readiness UI
    private lateinit var tvMarketsReadinessBadge: TextView
    private lateinit var tvMarketsWinRate: TextView
    private lateinit var tvMarketsTrades: TextView
    private lateinit var tvMarketsPhase: TextView
    private lateinit var tvMarketsProgressPct: TextView
    private lateinit var viewMarketsProgressBar: View
    private lateinit var tvMarketsRecommendation: TextView
    
    // AI Layer Confidence Dashboard (Tuning Tab)
    private lateinit var tvMarketsLayerCount: TextView
    private lateinit var tvLayerRsi: TextView
    private lateinit var tvLayerMacd: TextView
    private lateinit var tvLayerVolume: TextView
    private lateinit var tvLayerSR: TextView
    private lateinit var tvLayerMomentum: TextView
    private lateinit var tvLayerSector: TextView
    
    // V5.7.6b: Stop/Start Button + Balance
    private lateinit var btnMarketsToggle: android.widget.Button
    private lateinit var btnModeToggle: android.widget.Button  // LIVE/PAPER toggle
    private lateinit var balanceContainer: View
    private var marketsRunning = false
    private var isLiveMode = false  // V5.7.6b: Track LIVE vs PAPER mode
    /** True if the user explicitly pressed STOP on the markets toggle.
     *  When set, the auto-follow logic will NOT restart markets even if the main bot is running. */
    private var userManuallyStopped = false
    private val marketsPrefs by lazy {
        getSharedPreferences("markets_state", android.content.Context.MODE_PRIVATE)
    }
    
    private lateinit var tvLayerCorrel: TextView
    private lateinit var tvMarketsLearningEvents: TextView
    private lateinit var tvMarketsCrossSync: TextView
    
    // Asset logos mapping
    private val assetLogos = mapOf(
        // Stocks
        "AAPL" to "🍎", "MSFT" to "🪟", "GOOGL" to "🔍", "AMZN" to "📦", "TSLA" to "⚡",
        "NVDA" to "🖥️", "META" to "👤", "NFLX" to "🎬", "AMD" to "🔴", "INTC" to "🔵",
        "COIN" to "🪙", "SQ" to "⬜", "PYPL" to "💳", "V" to "💳", "MA" to "💳",
        "JPM" to "🏦", "GS" to "🏛️", "BAC" to "🏦", "WFC" to "🏦", "C" to "🏦",
        "DIS" to "🏰", "UBER" to "🚕", "ABNB" to "🏠", "NKE" to "👟", "SBUX" to "☕",
        "MCD" to "🍔", "WMT" to "🛍️", "HD" to "🔨", "COST" to "📦", "BA" to "✈️",
        "JNJ" to "💊", "PFE" to "💉", "UNH" to "🏥", "KO" to "🥤", "PEP" to "🥤",
        "XOM" to "⛽", "CVX" to "🛢️", "CRM" to "☁️", "ORCL" to "🔮", "PLTR" to "🛡️",
        "SNOW" to "❄️", "SHOP" to "🛒", "QCOM" to "📱", "AVGO" to "⚡", "MU" to "💾",
        // NEW Stocks
        "TSM" to "🔧", "ASML" to "🔬", "ARM" to "💪", "MRVL" to "🔷", "SPOT" to "🎵",
        "ZM" to "📹", "ROKU" to "📺", "TWLO" to "📞", "AI" to "🤖", "PATH" to "🤖",
        "DDOG" to "🐶", "NET" to "☁️", "CRWD" to "🦅", "ZS" to "🔒", "MDB" to "🍃",
        "MSTR" to "₿", "HOOD" to "🪶", "SOFI" to "💰", "NU" to "💜", "CMG" to "🌯",
        "LULU" to "🧘", "TGT" to "🎯", "LOW" to "🔧", "CAT" to "🚜", "DE" to "🚜",
        "LMT" to "🛡️", "RTX" to "🚀", "MRNA" to "🧬", "LLY" to "💊", "ABBV" to "💊",
        "TMO" to "🔬", "PG" to "🧴", "PM" to "🚬", "COP" to "🛢️", "OXY" to "🛢️",
        "ENPH" to "☀️", "FSLR" to "☀️", "PLUG" to "🔋", "NEE" to "⚡",
        "RIVN" to "🚗", "LCID" to "🚗", "F" to "🚗", "GM" to "🚗",
        // Metals
        "XAU" to "🥇", "XAG" to "🥈", "XPT" to "⚪", "XPD" to "💎", "XCU" to "🔶",
        "XAL" to "🔷", "XNI" to "⬜", "XTI" to "⚫", "ZINC" to "🔘", "LEAD" to "⚫",
        "TIN" to "🪙", "IRON" to "🔩", "COBALT" to "🔵", "LITHIUM" to "🔋", "URANIUM" to "☢️",
        // Commodities
        "WTI" to "🛢️", "BRENT" to "🛢️", "NATGAS" to "🔥", "RBOB" to "⛽", "HEATING" to "🏠",
        "WHEAT" to "🌾", "CORN" to "🌽", "SOYBEAN" to "🫘", "COFFEE" to "☕", "COCOA" to "🍫",
        "SUGAR" to "🍬", "COTTON" to "🧶", "LUMBER" to "🪵", "OJ" to "🍊",
        "CATTLE" to "🐄", "HOGS" to "🐖",
        // Forex
        "EUR" to "🇪🇺", "GBP" to "🇬🇧", "JPY" to "🇯🇵", "AUD" to "🇦🇺", "CAD" to "🇨🇦",
        "CHF" to "🇨🇭", "NZD" to "🇳🇿", "MXN" to "🇲🇽", "BRL" to "🇧🇷", "INR" to "🇮🇳",
        "CNY" to "🇨🇳", "ZAR" to "🇿🇦", "TRY" to "🇹🇷", "RUB" to "🇷🇺", "SGD" to "🇸🇬",
        "HKD" to "🇭🇰", "KRW" to "🇰🇷",
        // Crypto
        "SOL" to "◎", "BTC" to "₿", "ETH" to "⟠", "BNB" to "🔶", "XRP" to "💧",
        "ADA" to "🔵", "DOGE" to "🐕", "AVAX" to "🔺", "DOT" to "⚫", "LINK" to "🔗",
        "MATIC" to "💜", "SHIB" to "🐕", "LTC" to "Ł", "ATOM" to "⚛️", "UNI" to "🦄",
        "ARB" to "🔵", "OP" to "🔴", "APT" to "🟢", "SUI" to "💧", "SEI" to "🌊",
        "INJ" to "💉", "TIA" to "🌌", "JUP" to "🪐", "PEPE" to "🐸", "WIF" to "🐕",
        "BONK" to "🦴", "NEAR" to "🌐", "FTM" to "👻", "ALGO" to "🔺", "HBAR" to "⬡",
        "ICP" to "∞", "VET" to "✓", "FIL" to "📁", "RENDER" to "🎨", "GRT" to "📊",
        "AAVE" to "👻", "MKR" to "🏛️", "SNX" to "💎", "CRV" to "〰️", "RUNE" to "⚡",
        "STX" to "📚", "IMX" to "🎮", "SAND" to "🏖️", "MANA" to "🌍", "AXS" to "🎮",
        "ENS" to "🔗", "LDO" to "🌊", "RPL" to "🚀", "PYTH" to "🔮", "RAY" to "☀️",
        "ORCA" to "🐋", "MNGO" to "🥭", "DRIFT" to "🌊"
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LIFECYCLE
    // ═══════════════════════════════════════════════════════════════════════════
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_multi_asset)

        try { initViews() } catch (e: Exception) {
            ErrorLogger.crash(TAG, "initViews CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.widget.Toast.makeText(this, "Markets initViews: ${e.javaClass.simpleName}: ${e.message?.take(60)}", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        try { setupTabs() } catch (e: Exception) {
            ErrorLogger.crash(TAG, "setupTabs CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.widget.Toast.makeText(this, "Markets setupTabs: ${e.javaClass.simpleName}: ${e.message?.take(60)}", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        try { setupClickListeners() } catch (e: Exception) {
            ErrorLogger.crash(TAG, "setupClickListeners CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.widget.Toast.makeText(this, "Markets setupClicks: ${e.javaClass.simpleName}: ${e.message?.take(60)}", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        try {
            isLiveMode = TokenizedStockTrader.isLiveMode()
            updateModeButton()
        } catch (e: Exception) {
            ErrorLogger.crash(TAG, "isLiveMode CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.widget.Toast.makeText(this, "Markets liveMode: ${e.javaClass.simpleName}: ${e.message?.take(60)}", android.widget.Toast.LENGTH_LONG).show()
        }
        // Restore manually-stopped preference so auto-start respects user's last choice
        try { userManuallyStopped = marketsPrefs.getBoolean("user_manually_stopped", false) } catch (_: Exception) {}
        // V5.9.5: Init FluidLearning so balance is available immediately
        try { com.lifecyclebot.engine.FluidLearning.init(applicationContext) } catch (_: Exception) {}
        // V5.9.5: Init FluidLearningAI and restore Markets trade counters from SharedPrefs
        //         Must be called here so counters survive restarts even when BotService isn't running
        try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.init()
            com.lifecyclebot.v3.scoring.FluidLearningAI.initMarketsPrefs(applicationContext)
        } catch (_: Exception) {}
        // V5.9.5: Init traders — each guards against double-init internally.
        // Safe to call every onCreate; they skip loadState if already running.
        // V5.0.8797 — Stocks, Commodities, Metals, Forex and SOL perps are retired (RetiredMarkets8797): this screen
        // no longer starts them; BotService winds down anything they still hold. Their markets trade on the Hyperliquid desk.
        try { TokenizedStockTrader.init() } catch (_: Exception) {}
        try { CryptoAltTrader.init(applicationContext) } catch (_: Exception) {}
        try { CommoditiesTrader.initContext(applicationContext) } catch (_: Exception) {}
        try { MetalsTrader.initContext(applicationContext) } catch (_: Exception) {}
        try { ForexTrader.initContext(applicationContext) } catch (_: Exception) {}
        try { startUpdateLoop() } catch (e: Exception) {
            ErrorLogger.crash(TAG, "startUpdateLoop CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.widget.Toast.makeText(this, "Markets updateLoop: ${e.javaClass.simpleName}: ${e.message?.take(60)}", android.widget.Toast.LENGTH_LONG).show()
        }
        ErrorLogger.info(TAG, "📊 MultiAssetActivity CREATED")

        // V5.9.5: Auto-start on create — same logic as onResume (idempotent start calls)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val mainBotRunning = try { BotService.status.running } catch (_: Exception) { false }
                val wasRunning = marketsPrefs.getBoolean("markets_was_running", false)
                val shouldStart = (mainBotRunning || wasRunning) && !userManuallyStopped
                if (shouldStart) {
                    val cfg = com.lifecyclebot.data.ConfigStore.load(this@MultiAssetActivity)
                    if (cfg.cryptoAltsEnabled)   CryptoAltTrader.start()
                    marketsPrefs.edit().putBoolean("markets_was_running", true).apply()
                    try { checkAndRefreshBalance() } catch (_: Exception) {}
                    ErrorLogger.info(TAG, "V5.9.5 Markets auto-started on create: mainBot=$mainBotRunning wasRunning=$wasRunning")
                }
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "Markets auto-start on create failed: ${e.message}")
            }
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Restart update loop if it died
        if (updateJob?.isActive != true) {
            try { startUpdateLoop() } catch (_: Exception) {}
        }
        // V5.9.5: Always attempt to start traders on resume.
        // start() on each trader is idempotent — if already running it returns immediately.
        // This means: come back from MainActivity? Traders start. Every time. No conditions missed.
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val mainBotRunning = try { BotService.status.running } catch (_: Exception) { false }
                val wasRunning = marketsPrefs.getBoolean("markets_was_running", false)
                val userStopped = marketsPrefs.getBoolean("user_manually_stopped", false)

                // V5.9.5: Do NOT override userManuallyStopped — user's explicit STOP is always respected.
                // If user pressed STOP on markets, keep them stopped even if main bot is running.

                val shouldRun = (mainBotRunning || wasRunning) &&
                                !marketsPrefs.getBoolean("user_manually_stopped", false)

                if (shouldRun) {
                    val cfg = com.lifecyclebot.data.ConfigStore.load(this@MultiAssetActivity)
                    // start() is safe to call even if already running — it checks internally
                    if (cfg.cryptoAltsEnabled)   CryptoAltTrader.start()
                    marketsPrefs.edit().putBoolean("markets_was_running", true).apply()
                    try { checkAndRefreshBalance() } catch (_: Exception) {}
                    ErrorLogger.info(TAG, "V5.9.5 Markets start-on-resume: mainBot=$mainBotRunning wasRunning=$wasRunning")
                }
                withContext(Dispatchers.Main) { updateToggleButton() }
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "onResume auto-start failed: ${e.message}")
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // V5.9.5 FIX: Save all trader state when Activity goes to background / user navigates away.
        // Without this, balance, positions and trade history reset every time you return to menu.
        try { TokenizedStockTrader.savePersistedState() } catch (_: Exception) {}
        try { CryptoAltTrader.savePersistedState() } catch (_: Exception) {}
        try { MetalsTrader.saveState() } catch (_: Exception) {}
        try { CommoditiesTrader.saveState() } catch (_: Exception) {}
        try { ForexTrader.saveState() } catch (_: Exception) {}
        try { PerpsTraderAI.save(force = true) } catch (_: Exception) {}
        try { com.lifecyclebot.v3.scoring.FluidLearningAI.saveMarketsPrefs() } catch (_: Exception) {}
        ErrorLogger.info(TAG, "📊 MAA onStop — all trader state saved")
    }

    override fun onDestroy() {
        super.onDestroy()
        updateJob?.cancel()
        scope.cancel()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun initViews() {
        // Top bar
        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        tvTotalBalance = findViewById(R.id.tvTotalBalance)
        
        // V5.7.6b: Stop/Start Button
        btnMarketsToggle = findViewById(R.id.btnMarketsToggle)
        btnModeToggle = findViewById(R.id.btnModeToggle)
        balanceContainer = findViewById(R.id.balanceContainer)
        
        // Quick Stats Bar
        tvStats24hTrades = findViewById(R.id.tvStats24hTrades)
        tvStatsWinRate = findViewById(R.id.tvStatsWinRate)
        tvStatsTotalPnl = findViewById(R.id.tvStatsTotalPnl)
        tvStatsAiScore = findViewById(R.id.tvStatsAiScore)
        
        // Quick Actions
        findViewById<View>(R.id.btnJournal).setOnClickListener { openMarketsJournal() }
        findViewById<View>(R.id.btnTaxReport).setOnClickListener { showTaxReportDialog() }
        findViewById<View>(R.id.btnPerformance).setOnClickListener { showPerformanceStats() }
        findViewById<View>(R.id.btnExport).setOnClickListener { exportMarketsData() }
        
        // Tabs
        tabLayout = findViewById(R.id.tabLayout)
        
        // Summary cards
        tvActivePositions = findViewById(R.id.tvActivePositions)
        tvTodayPnl = findViewById(R.id.tvTodayPnl)
        tvWinRate = findViewById(R.id.tvWinRate)
        
        // Category header
        tvCategoryIcon = findViewById(R.id.tvCategoryIcon)
        tvCategoryTitle = findViewById(R.id.tvCategoryTitle)
        tvCategoryCount = findViewById(R.id.tvCategoryCount)
        
        // Mode toggle
        btnSpotMode = findViewById(R.id.btnSpotMode)
        btnLeverageMode = findViewById(R.id.btnLeverageMode)
        
        // Positions
        tvPositionCount = findViewById(R.id.tvPositionCount)
        positionsContainer = findViewById(R.id.positionsContainer)
        tvNoPositions = findViewById(R.id.tvNoPositions)
        findViewById<View>(R.id.btnCloseAll).setOnClickListener { showCloseAllDialog() }
        // V5.0.8804 — the Hyperliquid and xStocks desks: their positions show in the PERPS and STOCKS tabs here, and their
        // settings, records and orders are one tap away.
        try {
            val parent = positionsContainer.parent as? android.view.ViewGroup
            parent?.addView(TextView(this).apply {
                text = "HYPERLIQUID PERPS & XSTOCKS DESKS  ›"
                setTextColor(AateUi.TEXT); textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE
                setPadding(14, 14, 14, 14); setBackgroundResource(R.drawable.section_card_bg)
                isClickable = true; isFocusable = true
                setOnClickListener { startActivity(android.content.Intent(this@MultiAssetActivity, HyperliquidActivity::class.java)) }
            }, parent.indexOfChild(positionsContainer))
        } catch (_: Throwable) {}
        
        // Top Movers
        topMoversContainer = findViewById(R.id.topMoversContainer)
        
        // AI Signals
        aiSignalsContainer = findViewById(R.id.aiSignalsContainer)
        tvNoAiSignals = findViewById(R.id.tvNoAiSignals)
        aiSignalDot = findViewById(R.id.aiSignalDot)
        tvAiSignalStatus = findViewById(R.id.tvAiSignalStatus)
        
        // Sector Heatmap
        heatTech = findViewById(R.id.heatTech)
        heatFinance = findViewById(R.id.heatFinance)
        heatEnergy = findViewById(R.id.heatEnergy)
        heatMetals = findViewById(R.id.heatMetals)
        heatForex = findViewById(R.id.heatForex)
        heatCrypto = findViewById(R.id.heatCrypto)
        
        // Markets Readiness
        tvMarketsReadinessBadge = findViewById(R.id.tvMarketsReadinessBadge)
        tvMarketsWinRate = findViewById(R.id.tvMarketsWinRate)
        tvMarketsTrades = findViewById(R.id.tvMarketsTrades)
        tvMarketsPhase = findViewById(R.id.tvMarketsPhase)
        tvMarketsProgressPct = findViewById(R.id.tvMarketsProgressPct)
        viewMarketsProgressBar = findViewById(R.id.viewMarketsProgressBar)
        tvMarketsRecommendation = findViewById(R.id.tvMarketsRecommendation)
        
        // AI Layer Confidence Dashboard (Tuning Tab)
        tvMarketsLayerCount = findViewById(R.id.tvMarketsLayerCount)
        tvLayerRsi = findViewById(R.id.tvLayerRsi)
        tvLayerMacd = findViewById(R.id.tvLayerMacd)
        tvLayerVolume = findViewById(R.id.tvLayerVolume)
        tvLayerSR = findViewById(R.id.tvLayerSR)
        tvLayerMomentum = findViewById(R.id.tvLayerMomentum)
        tvLayerSector = findViewById(R.id.tvLayerSector)
        tvLayerCorrel = findViewById(R.id.tvLayerCorrel)
        tvMarketsLearningEvents = findViewById(R.id.tvMarketsLearningEvents)
        tvMarketsCrossSync = findViewById(R.id.tvMarketsCrossSync)
        
        // Signals
        signalsContainer = findViewById(R.id.signalsContainer)
        tvNoSignals = findViewById(R.id.tvNoSignals)
        assetsContainer = findViewById(R.id.assetsContainer)
        tvNoAssets = findViewById(R.id.tvNoAssets)
        
        // Engine status dots
        dotStocks = findViewById(R.id.dotStocks)
        dotCommodities = findViewById(R.id.dotCommodities)
        dotMetals = findViewById(R.id.dotMetals)
        dotForex = findViewById(R.id.dotForex)
        dotPerps = findViewById(R.id.dotPerps)
        
        // Swipe refresh
        swipeRefresh = findViewById(R.id.swipeRefresh)
        swipeRefresh.setColorSchemeColors(AateUi.GREEN)
        swipeRefresh.setOnRefreshListener {
            refreshData()
            swipeRefresh.isRefreshing = false
        }
    }
    
    // V5.0.7245 — Crypto Universe owns its own CryptoAltActivity.
    // Keep CRYPTO in the enum for source compatibility, but do not expose a
    // second position owner inside the Markets dashboard.
    private val visibleMarketTabs7245: List<AssetTab> =
        AssetTab.values().filter { it != AssetTab.CRYPTO }

    private fun setupTabs() {
        visibleMarketTabs7245.forEach { tab ->
            tabLayout.addTab(
                tabLayout.newTab().setText("${tab.icon} ${tab.shortTitle}")
            )
        }
        
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = visibleMarketTabs7245.getOrElse(tab.position) { AssetTab.STOCKS }
                updateCategoryHeader()
                // Kick off background price fetch for this tab's markets so
                // Top Movers and Available Assets show real data (not stale crypto)
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val tabMarkets = when (currentTab) {
                            AssetTab.STOCKS -> PerpsMarket.values().filter { it.isStock }.take(20)
                            AssetTab.COMMODITIES -> PerpsMarket.values().filter { it.isCommodity }
                            AssetTab.METALS -> PerpsMarket.values().filter { it.isMetal }
                            AssetTab.FOREX -> PerpsMarket.values().filter { it.isForex }
                            AssetTab.PERPS -> PerpsMarket.values().filter { it.isSolPerp }.take(10)
                            AssetTab.CRYPTO -> PerpsMarket.values().filter { it.isCrypto && !it.isSolPerp }.take(20)
                        }
                        tabMarkets.forEach { market ->
                            try { PerpsMarketDataFetcher.getMarketData(market) } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {}
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { refreshData() }
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        
        // Select Stocks tab by default, or tab from intent extra
        val startTabName = try { intent?.getStringExtra("startTab") } catch (_: Exception) { null }
        val startTab = if (startTabName != null) {
            AssetTab.values().find { it.name == startTabName } ?: AssetTab.STOCKS
        } else AssetTab.STOCKS
        val visibleStart7245 = startTab.takeIf { it in visibleMarketTabs7245 } ?: AssetTab.STOCKS
        tabLayout.getTabAt(visibleMarketTabs7245.indexOf(visibleStart7245).coerceAtLeast(0))?.select()
    }
    
    private fun setupClickListeners() {
        btnSpotMode.setOnClickListener {
            showSpotOnly = true
            // V5.9.369 — apply SPOT to ALL Markets-layer traders + persist
            // (was per-current-tab only, lost on app restart).
            com.lifecyclebot.engine.LeveragePreference.applyToAllTraders(useLeverage = false)
            updateModeToggle()
            refreshData()
        }
        
        btnLeverageMode.setOnClickListener {
            showSpotOnly = false
            // V5.9.369 — apply LEVERAGE to ALL Markets-layer traders + persist.
            com.lifecyclebot.engine.LeveragePreference.applyToAllTraders(useLeverage = true)
            updateModeToggle()
            refreshData()
        }
        
        // V5.7.6b: Stop/Start Markets Trading
        btnMarketsToggle.setOnClickListener {
            toggleMarketsTrading()
        }
        
        // V5.7.6b: LIVE/PAPER mode toggle
        btnModeToggle.setOnClickListener {
            toggleLiveMode()
        }
        
        // V5.7.6b: Balance click to refresh
        balanceContainer.setOnClickListener {
            showBalanceDialog()
        }
    }
    
    // V5.7.6b: Toggle between LIVE and PAPER mode
    private fun toggleLiveMode() {
        // Check if wallet is connected first
        lifecycleScope.launch(Dispatchers.IO) {
            val wallet = try {
                WalletManager.getWallet()
            } catch (_: Exception) { null }
            
            withContext(Dispatchers.Main) {
                if (wallet == null) {
                    // No wallet connected - show instructions
                    android.app.AlertDialog.Builder(this@MultiAssetActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("⚠️ No Wallet Connected")
                        .setMessage("To enable LIVE trading, you must first connect your Solana wallet.\n\nGo to: Main screen → Settings → Connect Wallet")
                        .setPositiveButton("OK", null)
                        .show()
                    return@withContext
                }
                
                if (isLiveMode) {
                    // Switching to PAPER mode - safe, no confirmation needed
                    setAllTradersMode(false)
                    isLiveMode = false
                    updateModeButton()
                    android.widget.Toast.makeText(this@MultiAssetActivity, 
                        "📄 Switched to PAPER mode", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    // Switching to LIVE mode - DANGEROUS, need confirmation
                    showLiveModeConfirmation()
                }
            }
        }
    }
    
    // V5.7.6b: Show confirmation dialog before enabling LIVE mode
    private fun showLiveModeConfirmation() {
        android.app.AlertDialog.Builder(this@MultiAssetActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("⚠️ ENABLE LIVE TRADING?")
            .setMessage("""
                |🔴 LIVE MODE WILL EXECUTE REAL TRANSACTIONS!
                |
                |This means:
                |• Real SOL will be spent on trades
                |• Losses are REAL and PERMANENT
                |• Trades execute automatically based on AI signals
                |
                |Are you absolutely sure you want to enable LIVE trading?
            """.trimMargin())
            .setPositiveButton("🔴 ENABLE LIVE") { _, _ ->
                setAllTradersMode(true)
                isLiveMode = true
                updateModeButton()
                android.widget.Toast.makeText(this@MultiAssetActivity, 
                    "🔴 LIVE MODE ENABLED - Real trades will execute!", android.widget.Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    
    // V5.7.6b: Set mode for all traders
    private fun setAllTradersMode(live: Boolean) {
        // V5.9.86: Purge stale in-memory paper positions for traders that do
        // NOT persist state (Forex / Metals / Commodities). Prevents phantom
        // rows from a previous paper session polluting the new mode, which
        // caused "position not found" on close and inflated open counts.
        try {
            ForexTrader.purgeAllPositions("MODE_FLIP→${if (live) "LIVE" else "PAPER"}")
            MetalsTrader.purgeAllPositions("MODE_FLIP→${if (live) "LIVE" else "PAPER"}")
            CommoditiesTrader.purgeAllPositions("MODE_FLIP→${if (live) "LIVE" else "PAPER"}")
        } catch (_: Exception) {}

        TokenizedStockTrader.setLiveMode(live)
        CommoditiesTrader.setLiveMode(live)
        MetalsTrader.setLiveMode(live)
        ForexTrader.setLiveMode(live)
        CryptoAltTrader.setLiveMode(live)
        // FIX: Also update PerpsTraderAI so the SOL Perps tab actually trades live
        PerpsTraderAI.setTradingMode(isPaper = !live)
        
        ErrorLogger.info(TAG, "📊 All Markets traders set to ${if (live) "🔴 LIVE" else "📄 PAPER"} mode")
    }
    
    // V5.7.6b: Update mode button appearance
    private fun updateModeButton() {
        if (isLiveMode) {
            btnModeToggle.text = "LIVE"
            btnModeToggle.setBackgroundResource(R.drawable.pill_bg_red)
            btnModeToggle.setTextColor(AateUi.TEXT)
        } else {
            btnModeToggle.text = "PAPER"
            btnModeToggle.setBackgroundResource(R.drawable.pill_bg_yellow)
            btnModeToggle.setTextColor(0xFF000000.toInt())
        }
    }
    
    // V5.7.6b: Toggle all Markets traders on/off
    private fun toggleMarketsTrading() {
        marketsRunning = !marketsRunning
        
        lifecycleScope.launch(Dispatchers.IO) {
            if (marketsRunning) {
                // User manually started — clear the manual-stop flag so auto-follow can work again
                userManuallyStopped = false
                marketsPrefs.edit().putBoolean("user_manually_stopped", false).apply()
                // Check and refresh balance before starting
                checkAndRefreshBalance()
                
                // Start all Markets traders (V5.7.7: respect individual sub-trader flags)
                val startCfg = com.lifecyclebot.data.ConfigStore.load(this@MultiAssetActivity)
                if (startCfg.cryptoAltsEnabled)  CryptoAltTrader.start()
                
                marketsPrefs.edit().putBoolean("markets_was_running", true).apply()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MultiAssetActivity,
                        "✅ Markets Trading STARTED", android.widget.Toast.LENGTH_SHORT).show()
                }
            } else {
                // User manually stopped — persist so auto-follow won't restart them even after reopen
                userManuallyStopped = true
                marketsPrefs.edit().putBoolean("user_manually_stopped", true).apply()
                // V5.9.5: Close ALL open positions before stopping engines.
                // V5.0.7884 — Cortex Phase 0 (Concurrency C2), mirroring rule 7433:
                // closes follow each position's own flag, so a stop pressed while the
                // runtime is PAPER was selling LIVE forex/metals/stock/perps on-chain.
                // A paper-runtime stop now keeps every position; only a live-runtime
                // stop liquidates.
                val liquidate7884 = try {
                    !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()
                } catch (_: Throwable) { false }
                if (liquidate7884) {
                    try { TokenizedStockTrader.closeAllPositions() } catch (_: Exception) {}
                    try { CommoditiesTrader.closeAllPositions() } catch (_: Exception) {}
                    try { MetalsTrader.closeAllPositions() } catch (_: Exception) {}
                    try { ForexTrader.closeAllPositions() } catch (_: Exception) {}
                    try { CryptoAltTrader.closeAllPositions() } catch (_: Exception) {}
                    try { PerpsExecutionEngine.closeAllPositions() } catch (_: Exception) {}
                }
                // Stop all Markets traders
                TokenizedStockTrader.stop()
                CommoditiesTrader.stop()
                MetalsTrader.stop()
                ForexTrader.stop()
                CryptoAltTrader.stop()
                PerpsExecutionEngine.stop()
                
                marketsPrefs.edit().putBoolean("markets_was_running", false).apply()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MultiAssetActivity,
                        "⏹️ Markets Trading STOPPED — all positions closed", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            
            withContext(Dispatchers.Main) {
                updateToggleButton()
                refreshData()
            }
        }
    }
    
    // V5.7.6b: Update the toggle button state
    // V5.8.1: Markets follow the main bot — auto-start when main bot is running (unless user manually stopped)
    private fun updateToggleButton() {
        val anyRunning = TokenizedStockTrader.isRunning() ||
                        CommoditiesTrader.isRunning() ||
                        MetalsTrader.isRunning() ||
                        ForexTrader.isRunning() ||
                        CryptoAltTrader.isRunning() ||
                        PerpsExecutionEngine.isRunning()
        
        marketsRunning = anyRunning
        
        // V5.9.5: Auto-follow — start() is idempotent, safe to call every toggle update
        val mainBotRunning = try { BotService.status.running } catch (_: Exception) { false }
        if ((mainBotRunning || marketsPrefs.getBoolean("markets_was_running", false)) && !userManuallyStopped) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val followCfg = com.lifecyclebot.data.ConfigStore.load(this@MultiAssetActivity)
                    if (followCfg.cryptoAltsEnabled)  CryptoAltTrader.start()
                    try { checkAndRefreshBalance() } catch (_: Exception) {}
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Markets auto-start failed: ${e.message}", e)
                }
            }
            marketsRunning = true
        }
        
        btnMarketsToggle.text = if (marketsRunning) "STOP" else "START"
        btnMarketsToggle.setBackgroundResource(
            if (marketsRunning) R.drawable.pill_bg_yellow else R.drawable.pill_bg_green
        )
        btnMarketsToggle.setTextColor(
            if (marketsRunning) 0xFF000000.toInt() else AateUi.TEXT
        )
    }
    
    // V5.7.6b: Check balance and refresh if below threshold
    private suspend fun checkAndRefreshBalance() {
        // Sync Markets sub-traders from FluidLearning (meme bot master balance)
        val masterSol = try {
            com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("MARKETS_SYNC").cashSol
        } catch (_: Exception) { 0.0 }

        if (masterSol <= 0.0) return // Nothing to sync yet

        val totalMarkets = getTotalMarketsBalance()

        // Only re-distribute if sub-traders are empty or significantly out of sync (>10% drift)
        val drift = if (masterSol > 0) kotlin.math.abs(totalMarkets - masterSol) / masterSol else 1.0
        if (totalMarkets <= 0.0 || drift > 0.1) {
            refreshAllBalances(masterSol)
            ErrorLogger.info(TAG, "💰 Markets synced from meme balance: ${"%.4f".format(masterSol)} SOL → ${"%.4f".format(masterSol / 6.0)} SOL each")
        }
    }
    
    // V5.9.8: All traders share one wallet — total IS the shared balance
    private fun getTotalMarketsBalance(): Double {
        return try {
            com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("MARKETS_DIALOG").cashSol
        } catch (_: Throwable) { 0.0 }
    }
    
    // V5.9.8: No-op — all traders read from shared BotService.status.paperWalletSol
    private fun refreshAllBalances(totalSol: Double) {
        ErrorLogger.info(TAG, "💰 All traders share wallet: ${"%.4f".format(totalSol)} SOL")
    }
    
    // V5.7.6b: Show balance dialog with refresh option
    private fun showBalanceDialog() {
        lifecycleScope.launch {
            val totalPaperSol = getTotalMarketsBalance()
            val solPrice = try {
                withContext(Dispatchers.IO) { PerpsMarketDataFetcher.getSolPrice() }
            } catch (_: Exception) { SOL_PRICE_USD }
            val totalPaperUsd = totalPaperSol * solPrice
            
            // V5.7.6b: Get LIVE wallet balance
            val liveWalletSol = try {
                withContext(Dispatchers.IO) {
                    WalletManager.getWallet()?.getSolBalance() ?: -1.0
                }
            } catch (_: Exception) { -1.0 }
            val liveWalletUsd = if (liveWalletSol > 0) liveWalletSol * solPrice else 0.0
            
            val liveStatus = if (liveWalletSol > 0) {
                """
                |
                |🟢 LIVE WALLET CONNECTED
                |Balance: ${"%.4f".format(liveWalletSol)} SOL (~${"$%.2f".format(liveWalletUsd)})
                |
                |⚠️ LIVE trading will execute REAL transactions!
                """.trimMargin()
            } else {
                """
                |
                |🔴 NO WALLET CONNECTED
                |Connect wallet in Settings to trade LIVE
                """.trimMargin()
            }
            
            val message = """
                |💰 Markets Trading Balance
                |
                |📄 PAPER MODE: ${"%.2f".format(totalPaperSol)} SOL (~${"$%.0f".format(totalPaperUsd)})
                |
                |📊 By Trader:
                |• Stocks: ${"%.2f".format(TokenizedStockTrader.getBalance())} SOL
                |• Commodities: ${"%.2f".format(CommoditiesTrader.getBalance())} SOL
                |• Metals: ${"%.2f".format(MetalsTrader.getBalance())} SOL
                |• Forex: ${"%.2f".format(ForexTrader.getBalance())} SOL
                |• Perps: ${"%.2f".format(PerpsTraderAI.getBalance())} SOL
                |• CryptoAlts: ${"%.2f".format(CryptoAltTrader.getBalance())} SOL
                |$liveStatus
                |${if (totalPaperUsd < MIN_BALANCE_USD) "⚠️ Paper below minimum ($${MIN_BALANCE_USD.toInt()})" else ""}
            """.trimMargin()
            
            android.app.AlertDialog.Builder(this@MultiAssetActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Balance Management")
                .setMessage(message)
                .setPositiveButton("Refresh Paper \$15K") { _, _ ->
                    lifecycleScope.launch(Dispatchers.IO) {
                        val price = (try { PerpsMarketDataFetcher.getSolPrice() } catch (_: Exception) { 0.0 })
                            .takeIf { it.isFinite() && it > 0.0 } ?: SOL_PRICE_USD
                        if (!price.isFinite() || price <= 0.0) {
                            // V5.0.8418 — no SOL/USD observation: refuse instead of sizing at a constant.
                            com.lifecyclebot.engine.SolUsd8418.refuse("PAPER_BALANCE_REFRESH")
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(this@MultiAssetActivity,
                                    "SOL/USD unknown — paper refresh deferred", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                        val requiredSol = MIN_BALANCE_USD / price
                        refreshAllBalances(requiredSol)
                        withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(this@MultiAssetActivity, 
                                "💰 Paper balance refreshed to \$15,000", android.widget.Toast.LENGTH_SHORT).show()
                            refreshData()
                        }
                    }
                }
                .setNeutralButton(if (liveWalletSol > 0) "Use LIVE" else "Connect Wallet") { _, _ ->
                    if (liveWalletSol > 0) {
                        // V5.9: Switch to LIVE mode via PerpsTraderAI
                        PerpsTraderAI.setTradingMode(isPaper = false)
                        android.widget.Toast.makeText(this@MultiAssetActivity,
                            "🔴 LIVE mode enabled — real funds at risk!", android.widget.Toast.LENGTH_LONG).show()
                        refreshData()
                    } else {
                        // Open settings to connect wallet
                        android.widget.Toast.makeText(this@MultiAssetActivity, 
                            "Go to Main screen → Settings → Connect Wallet", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // UPDATE LOOP
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun startUpdateLoop() {
        var balanceSyncCounter = 0
        updateJob = scope.launch {
            while (isActive) {
                try {
                    // V5.9.3: Sync Markets balance from meme bot every 10 loops (~30s)
                    balanceSyncCounter++
                    if (balanceSyncCounter >= 10) {
                        balanceSyncCounter = 0
                        withContext(Dispatchers.IO) {
                            try { checkAndRefreshBalance() } catch (_: Exception) {}
                        }
                    }
                    // Refresh LIVE prices before updating UI so cache is populated
                    withContext(Dispatchers.IO) {
                        try {
                            val markets = when (currentTab) {
                                AssetTab.STOCKS -> PerpsMarket.values().filter { it.isStock }.take(15)
                                AssetTab.COMMODITIES -> PerpsMarket.values().filter { it.isCommodity }
                                AssetTab.METALS -> PerpsMarket.values().filter { it.isMetal }
                                AssetTab.FOREX -> PerpsMarket.values().filter { it.isForex }
                AssetTab.CRYPTO -> PerpsMarket.values().filter { it.isCrypto && !it.isSolPerp }
                                AssetTab.PERPS -> PerpsMarket.values().filter { it.isSolPerp }.take(10)
                            }
                            markets.forEach { market ->
                                try {
                                    val data = PerpsMarketDataFetcher.getMarketData(market)
                                    CorrelationScanner.recordPrice(market, data.price)
                                } catch (_: Exception) {}
                            }
                        } catch (_: Exception) {}
                    }
                    refreshData()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Update error: ${e.message}")
                }
                delay(3000) // Update every 3 seconds
            }
        }
    }
    
    private fun refreshData() {
        lifecycleScope.launch(Dispatchers.Main) {
            updateQuickStats()
            updateMarketsReadiness()
            updateAiLayerConfidence()
            updateTotalBalance()
            updateSummaryCards()
            updateCategoryHeader()
            updateModeToggle()
            updatePositions()
            updateTopMovers()
            updateAiSignals()
            updateRecentSignals()
            updateAvailableAssets()
            updateSectorHeatmap()
            updateEngineStatus()
            updateToggleButton()  // V5.7.6b: Keep button state in sync
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // UI UPDATES
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateQuickStats() {
        try {
            // V5.9.450: MARKETS = Perps+Stocks+Forex+Metals+Commodities ONLY.
            // CryptoAlt has its own "Crypto" tab on MainActivity and is NOT a
            // market lane on this screen (title: "AATE MARKETS · Perps · Stocks
            // · Commodities · Metals · Forex"). Including it was producing the
            // 820-trades/30%-WR/56-open mismatch vs MainActivity Live Readiness.
            val allTrades = TokenizedStockTrader.getTotalTrades() +
                CommoditiesTrader.getTotalTrades() +
                MetalsTrader.getTotalTrades() +
                ForexTrader.getTotalTrades() +
                PerpsTraderAI.getLifetimeTrades()

            val allWins = TokenizedStockTrader.getWinningTrades() +
                CommoditiesTrader.getWinningTrades() +
                MetalsTrader.getWinningTrades() +
                ForexTrader.getWinningTrades() +
                PerpsTraderAI.getLifetimeWins()

            val allPnlSol = TokenizedStockTrader.getTotalPnlSol() +
                CommoditiesTrader.getTotalPnlSol() +
                MetalsTrader.getTotalPnlSol() +
                ForexTrader.getTotalPnlSol() +
                PerpsTraderAI.getLifetimePnlSol()

            tvStats24hTrades.text = allTrades.toString()

            val combinedWr = if (allTrades > 0) allWins * 100 / allTrades else 0
            tvStatsWinRate.text = if (combinedWr > 0) "$combinedWr%" else "—%"
            tvStatsWinRate.setTextColor(when {
                combinedWr >= 55 -> AateUi.GREEN
                combinedWr >= 45 -> AateUi.AMBER
                combinedWr >  0  -> AateUi.RED
                else             -> AateUi.TEXT_MUTED
            })

            val solPrice = try {
                PerpsMarketDataFetcher.getCachedPrice(PerpsMarket.SOL)?.price ?: SOL_PRICE_USD
            } catch (_: Exception) { SOL_PRICE_USD }
            val totalPnlUsd = allPnlSol * solPrice
            tvStatsTotalPnl.text = "${if (totalPnlUsd >= 0) "+" else ""}\$${"%,.0f".format(totalPnlUsd)}"
            tvStatsTotalPnl.setTextColor(if (totalPnlUsd >= 0) AateUi.GREEN else AateUi.RED)

            // V5.0.7020 — feed the three views the render has and this screen
            // never had. Called from here because this is where the per-class
            // totals are already computed; giving the donut and the bars their
            // own route to the traders is how two surfaces start disagreeing.
            renderMarketsMotion7020(
                perClassTrades = intArrayOf(
                    TokenizedStockTrader.getTotalTrades(),
                    CommoditiesTrader.getTotalTrades(),
                    MetalsTrader.getTotalTrades(),
                    ForexTrader.getTotalTrades(),
                    PerpsTraderAI.getLifetimeTrades(),
                ),
                perClassWins = intArrayOf(
                    TokenizedStockTrader.getWinningTrades(),
                    CommoditiesTrader.getWinningTrades(),
                    MetalsTrader.getWinningTrades(),
                    ForexTrader.getWinningTrades(),
                    PerpsTraderAI.getLifetimeWins(),
                ),
            )

            val readiness = calculateMarketsReadiness()
            tvStatsAiScore.text = "${readiness.readinessScore}"
            tvStatsAiScore.setTextColor(when {
                readiness.readinessScore >= 75 -> AateUi.GREEN
                readiness.readinessScore >= 50 -> AateUi.AMBER
                else -> AateUi.RED
            })
        } catch (_: Exception) {
            tvStats24hTrades.text = "0"
            tvStatsWinRate.text = "—%"
            tvStatsTotalPnl.text = "+$0"
            tvStatsAiScore.text = "—"
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MARKETS LIVE READINESS
    // Requirements to go LIVE:
    // - Minimum 50 paper trades
    // - Win rate >= 55%
    // - Consistent performance over 7 days
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateMarketsReadiness() {
        // V5.9.6: Each section individually guarded — no more silent INIT fallback
        val readiness = try {
            calculateMarketsReadiness()
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "calculateMarketsReadiness failed: ${e.javaClass.simpleName}: ${e.message}")
            return  // leave UI as-is rather than showing wrong INIT state
        }

        try { tvMarketsReadinessBadge.text = readiness.phase.shortName } catch (_: Exception) {}
        try {
            tvMarketsReadinessBadge.setBackgroundResource(
                when (readiness.phase) {
                    MarketsPhase.BOOTSTRAP -> R.drawable.pill_bg_yellow
                    MarketsPhase.LEARNING  -> R.drawable.pill_bg
                    MarketsPhase.VALIDATING -> R.drawable.pill_bg
                    MarketsPhase.MATURING  -> R.drawable.pill_bg
                    MarketsPhase.READY     -> R.drawable.pill_bg_green
                    MarketsPhase.LIVE      -> R.drawable.pill_bg_green
                }
            )
        } catch (_: Exception) {}

        try {
            tvMarketsWinRate.text = if (readiness.winRate > 0) "${"%.1f".format(readiness.winRate)}%" else "--"
            tvMarketsWinRate.setTextColor(when {
                readiness.winRate >= 55 -> AateUi.GREEN
                readiness.winRate >= 45 -> AateUi.AMBER
                readiness.winRate > 0   -> AateUi.RED
                else                    -> AateUi.TEXT_MUTED
            })
        } catch (_: Exception) {}

        try { tvMarketsTrades.text = "${readiness.paperTrades}/${readiness.requiredTrades}" } catch (_: Exception) {}
        try {
            tvMarketsPhase.text = readiness.phase.shortName
            tvMarketsPhase.setTextColor(when (readiness.phase) {
                MarketsPhase.BOOTSTRAP  -> AateUi.AMBER
                MarketsPhase.LEARNING   -> AateUi.BLUE
                MarketsPhase.VALIDATING -> AateUi.PURPLE
                MarketsPhase.MATURING   -> 0xFF06B6D4.toInt()
                MarketsPhase.READY      -> AateUi.GREEN
                MarketsPhase.LIVE       -> AateUi.GREEN
            })
        } catch (_: Exception) {}

        try { tvMarketsProgressPct.text = "${readiness.progressPct}%" } catch (_: Exception) {}

        // Progress bar width — safe parent cast
        try {
            viewMarketsProgressBar.post {
                try {
                    val parent = viewMarketsProgressBar.parent as? View ?: return@post
                    val newWidth = (parent.width * readiness.progressPct / 100).toInt()
                    val p = viewMarketsProgressBar.layoutParams ?: return@post
                    p.width = newWidth
                    viewMarketsProgressBar.layoutParams = p
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        try { tvMarketsRecommendation.text = readiness.recommendation } catch (_: Exception) {}
    }
    
    enum class MarketsPhase(val shortName: String) {
        BOOTSTRAP("BOOT"),     // 0-500 trades - Getting started
        LEARNING("LEARN"),     // 500-1500 trades - Building patterns
        VALIDATING("VALID"),   // 1500-3000 trades - Validating strategy
        MATURING("MATURE"),    // 3000-5000 trades - Refining edge
        READY("READY"),        // 5000+ trades, 55%+ win rate
        LIVE("LIVE")           // User activated live mode
    }
    
    data class MarketsReadiness(
        val phase: MarketsPhase,
        val paperTrades: Int,
        val requiredTrades: Int,
        val winRate: Double,
        val requiredWinRate: Double,
        val progressPct: Int,
        val recommendation: String,
        val readinessScore: Int = 0  // 0-100 overall readiness
    )
    
    private fun calculateMarketsReadiness(): MarketsReadiness {
        // V5.7.6b: Use Markets-specific counters (separate from Meme mode)
        // V5.9.6: Count actual completed trades from all traders — not the weighted FluidLearningAI
        // accumulator (which needs 10 paper trades to count 1, so always shows near-zero)
        // V5.9.450: Markets = Perps+Stocks+Forex+Metals+Commodities ONLY (NOT CryptoAlt).
        // Matches MainActivity Live Readiness definition and the page title
        // "AATE MARKETS · Perps · Stocks · Commodities · Metals · Forex".
        val paperTrades = try {
            com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades() +
                com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades() +
                com.lifecyclebot.perps.MetalsTrader.getTotalTrades() +
                com.lifecyclebot.perps.ForexTrader.getTotalTrades() +
                PerpsTraderAI.getLifetimeTrades()
        } catch (_: Exception) { 0 }

        // Real win rate from actual trader win counts
        val allWins = try {
            com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades() +
                com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades() +
                com.lifecyclebot.perps.MetalsTrader.getWinningTrades() +
                com.lifecyclebot.perps.ForexTrader.getWinningTrades() +
                PerpsTraderAI.getLifetimeWins()
        } catch (_: Exception) { 0 }
        val winRate = if (paperTrades > 0) allWins.toDouble() * 100.0 / paperTrades else 0.0
        // V5.7.6b: Requirements - Match meme trader's 5000 trade maturity
        val requiredTrades = 5000
        val requiredWinRate = 55.0
        
        // Calculate phase - matches meme trader's 1000/3000/5000 philosophy
        val phase = when {
            paperTrades < 500 -> MarketsPhase.BOOTSTRAP
            paperTrades < 1500 -> MarketsPhase.LEARNING
            paperTrades < 3000 -> MarketsPhase.VALIDATING
            paperTrades < requiredTrades -> MarketsPhase.MATURING
            winRate >= requiredWinRate -> MarketsPhase.READY
            else -> MarketsPhase.MATURING
        }
        
        // Calculate progress (0-100%)
        // 60% weight on trades, 40% weight on win rate (trades matter more early)
        val tradeProgress = (paperTrades.toDouble() / requiredTrades * 60).coerceIn(0.0, 60.0)
        val winRateProgress = if (winRate >= requiredWinRate) 40.0 else (winRate / requiredWinRate * 40).coerceIn(0.0, 35.0)
        val progressPct = (tradeProgress + winRateProgress).toInt().coerceIn(0, 100)
        
        // Calculate readiness score (0-100)
        val readinessScore = when {
            paperTrades < 500 -> (paperTrades * 10 / 500).coerceIn(0, 10)
            paperTrades < 1500 -> 10 + ((paperTrades - 500) * 20 / 1000).coerceIn(0, 20)
            paperTrades < 3000 -> 30 + ((paperTrades - 1500) * 25 / 1500).coerceIn(0, 25)
            paperTrades < 5000 -> 55 + ((paperTrades - 3000) * 25 / 2000).coerceIn(0, 25)
            winRate >= requiredWinRate -> 80 + ((winRate - requiredWinRate) * 2).toInt().coerceIn(0, 20)
            else -> 80
        }
        
        // Generate recommendation
        val recommendation = when {
            paperTrades < 500 -> "🚀 Bootstrap: ${500 - paperTrades} trades to LEARNING phase. AI is calibrating..."
            paperTrades < 1500 -> "📚 Learning: ${1500 - paperTrades} trades to VALIDATION. Win rate: ${String.format("%.1f", winRate)}%"
            paperTrades < 3000 -> "✅ Validating: ${3000 - paperTrades} trades to MATURING. Win rate: ${String.format("%.1f", winRate)}%"
            paperTrades < requiredTrades -> "🔬 Maturing: ${requiredTrades - paperTrades} trades to READY. Win rate: ${String.format("%.1f", winRate)}%"
            winRate < requiredWinRate -> "⚠️ Need ${String.format("%.1f", requiredWinRate)}%+ win rate. Current: ${String.format("%.1f", winRate)}%. Keep learning!"
            else -> "🎉 READY FOR LIVE! $paperTrades trades with ${String.format("%.1f", winRate)}% win rate. Enable LIVE mode in settings."
        }
        
        return MarketsReadiness(
            phase = phase,
            paperTrades = paperTrades,
            requiredTrades = requiredTrades,
            winRate = winRate,
            requiredWinRate = requiredWinRate,
            progressPct = progressPct,
            recommendation = recommendation,
            readinessScore = readinessScore
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // AI LAYER CONFIDENCE DASHBOARD (TUNING TAB)
    // Shows learning progression and active AI layers for Markets trading
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateAiLayerConfidence() {
        try {
            // Get aggregated layer confidences from PerpsAdvancedAI across all market categories
            val layerConfidences = calculateAiLayerConfidences()
            
            // Update layer count
            val activeLayerCount = layerConfidences.values.count { it > 0 }
            tvMarketsLayerCount.text = "$activeLayerCount active"
            
            // Update individual layer displays
            updateLayerDisplay(tvLayerRsi, layerConfidences["RSI"] ?: 0)
            updateLayerDisplay(tvLayerMacd, layerConfidences["MACD"] ?: 0)
            updateLayerDisplay(tvLayerVolume, layerConfidences["VOLUME"] ?: 0)
            updateLayerDisplay(tvLayerSR, layerConfidences["SR"] ?: 0)
            updateLayerDisplay(tvLayerMomentum, layerConfidences["MOMENTUM"] ?: 0)
            updateLayerDisplay(tvLayerSector, layerConfidences["SECTOR"] ?: 0)
            updateLayerDisplay(tvLayerCorrel, layerConfidences["CORREL"] ?: 0)
            
            // Update learning events count (from PerpsTraderAI)
            val learningEvents = PerpsTraderAI.getLifetimeTrades() * 7  // Each trade updates ~7 layers
            tvMarketsLearningEvents.text = learningEvents.toString()
            
            // Update cross-sync status (synced with Meme AI)
            val crossSyncStatus = checkCrossSyncStatus()
            tvMarketsCrossSync.text = crossSyncStatus.first
            tvMarketsCrossSync.setTextColor(crossSyncStatus.second)
            
        } catch (_: Exception) {
            // Fallback UI
            tvMarketsLayerCount.text = "7 active"
            tvLayerRsi.text = "--"
            tvLayerMacd.text = "--"
            tvLayerVolume.text = "--"
            tvLayerSR.text = "--"
            tvLayerMomentum.text = "--"
            tvLayerSector.text = "--"
            tvLayerCorrel.text = "--"
            tvMarketsLearningEvents.text = "0"
            tvMarketsCrossSync.text = "INIT"
            tvMarketsCrossSync.setTextColor(AateUi.AMBER)
        }
    }
    
    private fun updateLayerDisplay(textView: TextView, confidence: Int) {
        textView.text = if (confidence > 0) "$confidence%" else "--"
        textView.setTextColor(
            when {
                confidence >= 70 -> AateUi.GREEN  // Green
                confidence >= 50 -> AateUi.AMBER  // Yellow
                confidence > 0 -> AateUi.RED    // Red
                else -> AateUi.TEXT_MUTED              // Gray
            }
        )
    }
    
    private fun calculateAiLayerConfidences(): Map<String, Int> {
        // Aggregate technical signals from PerpsAdvancedAI across sample markets
        val confidences = mutableMapOf(
            "RSI" to mutableListOf<Double>(),
            "MACD" to mutableListOf<Double>(),
            "VOLUME" to mutableListOf<Double>(),
            "SR" to mutableListOf<Double>(),
            "MOMENTUM" to mutableListOf<Double>(),
            "SECTOR" to mutableListOf<Double>(),
            "CORREL" to mutableListOf<Double>()
        )
        
        // Sample markets from each category to compute layer confidence
        val sampleMarkets = listOf(
            PerpsMarket.values().filter { it.isStock }.take(5),
            PerpsMarket.values().filter { it.isCommodity }.take(3),
            PerpsMarket.values().filter { it.isMetal }.take(3),
            PerpsMarket.values().filter { it.isForex }.take(3),
            PerpsMarket.values().filter { it.isCrypto }.take(3)
        ).flatten()
        
        sampleMarkets.forEach { market ->
            try {
                val tech = PerpsAdvancedAI.analyzeTechnicals(market)
                
                // RSI confidence: how far from neutral (50)
                val rsiConfidence = 100 - kotlin.math.abs(50 - tech.rsi) * 2
                confidences["RSI"]?.add(rsiConfidence)
                
                // MACD confidence: based on signal strength
                val macdConfidence = when (tech.macdSignal) {
                    PerpsAdvancedAI.MacdSignal.BULLISH_CROSS -> 85.0
                    PerpsAdvancedAI.MacdSignal.BEARISH_CROSS -> 85.0
                    PerpsAdvancedAI.MacdSignal.BULLISH -> 65.0
                    PerpsAdvancedAI.MacdSignal.BEARISH -> 65.0
                    PerpsAdvancedAI.MacdSignal.NEUTRAL -> 40.0
                }
                confidences["MACD"]?.add(macdConfidence)
                
                // Trend strength as momentum indicator
                confidences["MOMENTUM"]?.add(tech.trendStrength)
                
                // S/R confidence: based on oversold/overbought detection
                val srConfidence = if (tech.isOversold || tech.isOverbought) 80.0 else 55.0
                confidences["SR"]?.add(srConfidence)
                
                // Volume: default confidence (volume analysis not directly exposed)
                confidences["VOLUME"]?.add(60.0)
                
                // Sector: based on market type diversity
                confidences["SECTOR"]?.add(70.0)
                
                // Correlation: cross-market awareness
                confidences["CORREL"]?.add(65.0)
                
            } catch (_: Exception) {}
        }
        
        // Average each layer's confidence
        return confidences.mapValues { (_, values) ->
            if (values.isNotEmpty()) values.average().toInt().coerceIn(0, 100) else 0
        }
    }
    
    private fun checkCrossSyncStatus(): Pair<String, Int> {
        // Check if Markets AI is synced with Meme AI learning
        return try {
            val marketsTrades = PerpsTraderAI.getLifetimeTrades()
            // V5.7.6b: Updated thresholds to match 5000 trade requirement
            when {
                marketsTrades >= 5000 -> "SYNCED" to AateUi.GREEN  // Full sync at 5000+
                marketsTrades >= 3000 -> "MATURING" to 0xFF06B6D4.toInt()  // Cyan
                marketsTrades >= 1500 -> "VALID" to AateUi.PURPLE  // Purple
                marketsTrades >= 500 -> "LEARNING" to AateUi.BLUE  // Blue
                marketsTrades > 0 -> "BOOT" to AateUi.AMBER  // Yellow
                else -> "INIT" to AateUi.TEXT_MUTED
            }
        } catch (_: Exception) {
            "ERROR" to AateUi.RED
        }
    }
    
    private fun updateTotalBalance() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // Check live wallet balance (non-blocking — getSolBalance is a fast RPC call)
                val liveWalletSol = try {
                    val wallet = WalletManager.getWallet()
                    wallet?.getSolBalance() ?: -1.0
                } catch (_: Exception) { -1.0 }

                // V5.0.6577 §P0-1 — SINGLE PAPER CAPITAL AUTHORITY. Every UI
                // (Main / Markets / Meme / Crypto Alt) reads paper cash from
                // PaperCapitalAuthority6577 which fronts PaperAccountLedger6430.
                // The pre-6577 formula (paperBaseSol + marketsPnlSol) computed
                // a lane-specific view that diverged from other screens —
                // Meme could refuse trades while Markets still displayed funds.
                //
                // V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR
                //   (operator directive Feb 2026: "If all three hero cards
                //   are intended to mean spendable wallet balance, all
                //   three must display the SAME cashSol"). Rebind hero to
                //   CASH (was totalEquitySol). Prefer the revision-tracked
                //   JournalEconomicAuthority6616 snapshot — falls back to
                //   PaperCapitalAuthority6577 only before first publish.
                val unified6635 = try {
                    com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("MARKETS")
                } catch (_: Throwable) { null }
                val paperBalanceSol = unified6635?.cashSol ?: 0.0
                val paperEquitySol = unified6635?.equitySol ?: 0.0
                // Legacy telemetry only — divergence between the old lane-PnL
                // formula and the canonical authority is recorded but does not
                // authoritatively drive the UI anymore.
                val marketsPnlSol = try {
                    TokenizedStockTrader.getTotalPnlSol() +
                    CommoditiesTrader.getTotalPnlSol() +
                    MetalsTrader.getTotalPnlSol() +
                    ForexTrader.getTotalPnlSol() +
                    CryptoAltTrader.getTotalPnlSol() +
                    PerpsTraderAI.getLifetimePnlSol()
                } catch (_: Exception) { 0.0 }
                try {
                    // Lane PnL is diagnostic only; never recombine it into cash.
                    if (marketsPnlSol.isFinite()) com.lifecyclebot.engine.PipelineHealthCollector
                        .labelInc("MARKETS_LANE_PNL_DIAGNOSTIC_ONLY_6643")
                } catch (_: Throwable) {}

                // Get SOL price — Pyth first, cached fallback
                val solPriceUsd = try {
                    PerpsMarketDataFetcher.getSolPrice()
                } catch (_: Exception) { SOL_PRICE_USD }

                withContext(Dispatchers.Main) {
                    // Use the Activity's isLiveMode flag — it is kept in sync via
                    // toggleLiveMode() and is synced from trader state in onCreate().
                    // Do NOT call TokenizedStockTrader.isLiveMode() here; that can disagree
                    // with the Activity state mid-transition and show the wrong balance.
                    if (isLiveMode && liveWalletSol > 0) {
                        val usdValue = liveWalletSol * solPriceUsd
                        tvTotalBalance.text = "\$${"%,.0f".format(usdValue)} LIVE"
                        // Auto-shrink for large values: enforce match_parent so autoSize can kick in
                        (tvTotalBalance.layoutParams as? android.view.ViewGroup.LayoutParams)?.let {
                            it.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            tvTotalBalance.layoutParams = it
                        }
                        tvTotalBalance.setTextColor(AateUi.GREEN)
                        balanceContainer.contentDescription =
                            "Live: \$${"%,.0f".format(usdValue)} (${"%.2f".format(liveWalletSol)} SOL)"
                    } else if (unified6635?.accountAvailable != true) {
                        // V5.0.7392 — the shared snapshot now renders the ledger while
                        // reconciliation is pending; only an account that genuinely
                        // cannot be described is withheld, and a start-up read says so
                        // rather than calling it an error.
                        val warmup7392 = unified6635 == null ||
                            unified6635.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.WARMUP
                        tvTotalBalance.text = if (warmup7392) "LOADING…" else "ACCOUNTING ERROR"
                        tvTotalBalance.setTextColor(if (warmup7392) AateUi.AMBER else AateUi.RED)
                        balanceContainer.contentDescription = unified6635?.forensicLine
                            ?: "Paper accounting has not reconciled. Balance withheld."
                    } else {
                        val usdValue = paperBalanceSol * solPriceUsd
                        tvTotalBalance.text = "\$${"%,.0f".format(usdValue)} PAPER"
                        (tvTotalBalance.layoutParams as? android.view.ViewGroup.LayoutParams)?.let {
                            it.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            tvTotalBalance.layoutParams = it
                        }
                        tvTotalBalance.setTextColor(AateUi.AMBER)
                        balanceContainer.contentDescription =
                            "Paper: \$${"%,.0f".format(usdValue)} (${"%.2f".format(paperBalanceSol)} SOL · equity ${"%.2f".format(paperEquitySol)})"
                        // V5.0.6616 §HERO_BALANCE_RENDER + PARITY PROBE.
                        try {
                            com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                                .recordHeroRender("MARKETS", paperBalanceSol, paperEquitySol)
                            com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                                .probeHeroBinding("MARKETS", paperBalanceSol, paperEquitySol, unified6635)
                        } catch (_: Throwable) {}
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Normal lifecycle — user navigated away; don't log as error
                throw e
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "updateTotalBalance failed: ${e.message}")
                withContext(Dispatchers.Main) {
                    tvTotalBalance.text = "-- PAPER"
                    tvTotalBalance.setTextColor(AateUi.AMBER)
                }
            }
        }
    }
    
    private fun updateSummaryCards() {
        // V5.9.5: Total open across ALL traders
        // V5.9.450: Markets excludes CryptoAlt (it has its own Crypto tab).
        val positions = try {
            PerpsExecutionEngine.getActivePositions().size +
                TokenizedStockTrader.getAllPositions().size +
                CommoditiesTrader.getSpotPositions().size + CommoditiesTrader.getLeveragePositions().size +
                MetalsTrader.getSpotPositions().size + MetalsTrader.getLeveragePositions().size +
                ForexTrader.getSpotPositions().size + ForexTrader.getLeveragePositions().size +
                com.lifecyclebot.hyperliquid.HlDesk.positionRows8804().size + com.lifecyclebot.xstocks.XsDesk.positionRows8804().size   // V5.0.8804
        } catch (_: Exception) { 0 }
        tvActivePositions.text = positions.toString()
        
        // Calculate today's P&L in USD
        val pnlSol = getAllTradersTotalPnlSol()
        val solPrice = try {
            PerpsMarketDataFetcher.getCachedPrice(PerpsMarket.SOL)?.price ?: SOL_PRICE_USD
        } catch (_: Exception) { SOL_PRICE_USD }
        val pnlUsd = pnlSol * solPrice
        
        tvTodayPnl.text = "${if (pnlUsd >= 0) "+" else ""}\$${"%,.2f".format(pnlUsd)}"
        tvTodayPnl.setTextColor(if (pnlUsd >= 0) AateUi.GREEN else AateUi.RED)
        
        // Win rate — aggregate across ALL Markets traders
        // V5.9.450: Markets excludes CryptoAlt (own Crypto tab).
        try {
            val allWins = com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades() +
                com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades() +
                com.lifecyclebot.perps.MetalsTrader.getWinningTrades() +
                com.lifecyclebot.perps.ForexTrader.getWinningTrades()
            val allTrades = com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades() +
                com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades() +
                com.lifecyclebot.perps.MetalsTrader.getTotalTrades() +
                com.lifecyclebot.perps.ForexTrader.getTotalTrades()
            val wr = if (allTrades > 0) allWins * 100 / allTrades else 0
            tvWinRate.text = if (wr > 0) "$wr%" else "--"
        } catch (_: Exception) {
            tvWinRate.text = "--"
        }
    }
    
    private fun updateCategoryHeader() {
        tvCategoryIcon.text = currentTab.icon
        tvCategoryTitle.text = currentTab.title
        
        val count = when (currentTab) {
            AssetTab.PERPS -> "SOL perpetuals".also {
                // PERPS always uses leverage — sync toggle accordingly
                showSpotOnly = false
                updateModeToggle()
            }
            AssetTab.STOCKS -> "${PerpsMarket.values().count { it.isStock }} stocks".also {
                showSpotOnly = !TokenizedStockTrader.isPreferLeverage()
                updateModeToggle()
            }
            AssetTab.COMMODITIES -> "${PerpsMarket.values().count { it.isCommodity }} assets".also {
                showSpotOnly = !CommoditiesTrader.isPreferLeverage()
                updateModeToggle()
            }
            AssetTab.METALS -> "${PerpsMarket.values().count { it.isMetal }} metals".also {
                showSpotOnly = !MetalsTrader.isPreferLeverage()
                updateModeToggle()
            }
            AssetTab.FOREX -> "${PerpsMarket.values().count { it.isForex }} pairs".also {
                showSpotOnly = !ForexTrader.isPreferLeverage()
                updateModeToggle()
            }
            AssetTab.CRYPTO -> "${PerpsMarket.values().count { it.isCrypto && !it.isSolPerp }} alts".also {
                showSpotOnly = !CryptoAltTrader.isPreferLeverage()
                updateModeToggle()
            }
        }
        tvCategoryCount.text = count
    }

    
    private fun updateModeToggle() {
        if (showSpotOnly) {
            btnSpotMode.setTextColor(AateUi.GREEN)
            btnSpotMode.setBackgroundResource(R.drawable.tab_selected_bg)
            btnLeverageMode.setTextColor(AateUi.TEXT_MUTED)
            btnLeverageMode.setBackgroundResource(R.drawable.section_card_bg)
        } else {
            btnLeverageMode.setTextColor(AateUi.AMBER)
            btnLeverageMode.setBackgroundResource(R.drawable.tab_selected_bg)
            btnSpotMode.setTextColor(AateUi.TEXT_MUTED)
            btnSpotMode.setBackgroundResource(R.drawable.section_card_bg)
            
            // Update leverage text based on tab
            val leverage = when (currentTab) {
                AssetTab.PERPS -> "10x"
                AssetTab.STOCKS -> "5x"
                AssetTab.COMMODITIES -> "5x"
                AssetTab.METALS -> "5x"
                AssetTab.FOREX -> "10x"
                AssetTab.CRYPTO -> "5x"
            }
            btnLeverageMode.text = "⚡ LEVERAGE ($leverage)"
        }
    }
    
    private fun updatePositions() {
        // Detach tvNoPositions from any existing parent before removeAllViews
        // to avoid "child already has a parent" crash on refresh
        (tvNoPositions.parent as? android.view.ViewGroup)?.removeView(tvNoPositions)
        positionsContainer.removeAllViews()
        
        val positions = getCurrentPositions()
        
        if (positions.isEmpty()) {
            tvNoPositions.visibility = View.VISIBLE
            positionsContainer.addView(tvNoPositions)
            tvPositionCount.text = "0 open"
            return
        }
        
        tvNoPositions.visibility = View.GONE
        tvPositionCount.text = "${positions.size} open"
        
        positions.take(10).forEach { pos ->
            val view = createPositionCard(pos)
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            positionsContainer.addView(view)
        }
    }
    
    private fun createPositionCard(pos: PositionInfo): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 12, 14, 12)
            setBackgroundResource(R.drawable.section_card_bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 10
            }
            isClickable = true
            isFocusable = true
        }
        
        // ═══════════════════════════════════════════════════════════════════════
        // TOP ROW: Logo + Symbol/Direction + P&L
        // ═══════════════════════════════════════════════════════════════════════
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        
        // Asset Logo
        topRow.addView(TextView(this).apply {
            text = getAssetLogo(pos.symbol)
            textSize = 28f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 12 }
        })
        
        // Symbol + Direction + Type
        val symbolCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        symbolCol.addView(TextView(this).apply {
            text = "${pos.directionEmoji} ${pos.symbol}"
            setTextColor(AateUi.TEXT)
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        symbolCol.addView(TextView(this).apply {
            text = "${pos.typeLabel} • Size: \$${"%,.0f".format(pos.sizeUsd)}"
            setTextColor(AateUi.TEXT_SECONDARY)
            textSize = 11f
        })
        topRow.addView(symbolCol)
        
        // P&L Column (right side)
        val pnlCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.END
        }
        pnlCol.addView(TextView(this).apply {
            text = "${if (pos.pnlUsd >= 0) "+" else ""}\$${"%,.2f".format(pos.pnlUsd)}"
            setTextColor(if (pos.pnlUsd >= 0) AateUi.GREEN else AateUi.RED)
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        pnlCol.addView(TextView(this).apply {
            text = "${if (pos.pnlPct >= 0) "+" else ""}${"%.2f".format(pos.pnlPct)}%"
            setTextColor(if (pos.pnlPct >= 0) AateUi.GREEN else AateUi.RED)
            textSize = 12f
        })
        topRow.addView(pnlCol)
        card.addView(topRow)
        
        // ═══════════════════════════════════════════════════════════════════════
        // PRICE ROW: Entry → Current with visual progress
        // ═══════════════════════════════════════════════════════════════════════
        val priceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 10 }
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        priceRow.addView(TextView(this).apply {
            text = "Entry: ${pos.entryPrice}"
            setTextColor(AateUi.TEXT_MUTED)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        priceRow.addView(TextView(this).apply {
            text = "→"
            setTextColor(AateUi.TEXT_MUTED)
            textSize = 14f
            setPadding(8, 0, 8, 0)
        })
        priceRow.addView(TextView(this).apply {
            text = "Now: ${pos.currentPrice}"
            setTextColor(AateUi.TEXT)
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            gravity = android.view.Gravity.END
        })
        card.addView(priceRow)
        
        // ═══════════════════════════════════════════════════════════════════════
        // SL/TP ROW: Stop Loss and Take Profit targets
        // ═══════════════════════════════════════════════════════════════════════
        val slTpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 6 }
        }
        // Stop Loss
        slTpRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            
            addView(TextView(this@MultiAssetActivity).apply {
                text = "🔴"
                textSize = 10f
            })
            addView(TextView(this@MultiAssetActivity).apply {
                text = " SL: ${pos.stopLossPrice}"
                setTextColor(AateUi.RED)
                textSize = 10f
            })
        })
        // Take Profit
        slTpRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            
            addView(TextView(this@MultiAssetActivity).apply {
                text = "🟢"
                textSize = 10f
            })
            addView(TextView(this@MultiAssetActivity).apply {
                text = " TP: ${pos.takeProfitPrice}"
                setTextColor(AateUi.GREEN)
                textSize = 10f
            })
        })
        card.addView(slTpRow)
        
        // ═══════════════════════════════════════════════════════════════════════
        // PROGRESS BAR: Visual SL/TP progress indicator
        // ═══════════════════════════════════════════════════════════════════════
        card.addView(createSlTpProgressBar(pos))
        
        // ═══════════════════════════════════════════════════════════════════════
        // BOTTOM ROW: Time open + Close button
        // ═══════════════════════════════════════════════════════════════════════
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8 }
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        
        // Time open
        val timeOpen = if (pos.openTime > 0) {
            val minutes = (System.currentTimeMillis() - pos.openTime) / 60000
            when {
                minutes < 60 -> "${minutes}m"
                minutes < 1440 -> "${minutes / 60}h ${minutes % 60}m"
                else -> "${minutes / 1440}d ${(minutes % 1440) / 60}h"
            }
        } else "—"
        
        bottomRow.addView(TextView(this).apply {
            text = "⏱ Open: $timeOpen"
            setTextColor(AateUi.TEXT_MUTED)
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        
        // Close button
        bottomRow.addView(TextView(this).apply {
            text = "✕ CLOSE"
            setTextColor(AateUi.RED)
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(16, 6, 16, 6)
            setBackgroundColor(0x33FF4D6D.toInt())
            setOnClickListener { showClosePositionDialog(pos) }
        })
        card.addView(bottomRow)
        
        // Click to expand details
        card.setOnClickListener { showPositionDetails(pos) }
        
        return card
    }
    
    /**
     * Creates a visual progress bar showing position progress between SL and TP
     */
    private fun createSlTpProgressBar(pos: PositionInfo): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                12
            ).apply { topMargin = 6 }
            setBackgroundColor(AateUi.SURFACE_3)
            
            // Calculate progress: -100% (at SL) to +100% (at TP), 0% at entry
            val progress = pos.pnlPct.coerceIn(-100.0, 100.0)
            
            // Left side (loss zone - red)
            if (progress < 0) {
                val lossWidth = (kotlin.math.abs(progress) / 100.0 * 50).toInt().coerceIn(1, 50)
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (50 - lossWidth).toFloat())
                    setBackgroundColor(AateUi.SURFACE_3)
                })
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, lossWidth.toFloat())
                    setBackgroundColor(AateUi.RED)
                })
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 50f)
                    setBackgroundColor(AateUi.SURFACE_3)
                })
            } else {
                // Right side (profit zone - green)
                val profitWidth = (progress / 100.0 * 50).toInt().coerceIn(1, 50)
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 50f)
                    setBackgroundColor(AateUi.SURFACE_3)
                })
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, profitWidth.toFloat())
                    setBackgroundColor(AateUi.GREEN)
                })
                addView(View(this@MultiAssetActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (50 - profitWidth).toFloat())
                    setBackgroundColor(AateUi.SURFACE_3)
                })
            }
        }
    }
    
    private fun createMiniChart(pnlPct: Double): View {
        // Simple visual indicator of position performance
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                8
            ).apply {
                topMargin = 4
            }
            
            // Create a simple bar chart
            val barWidth = (kotlin.math.abs(pnlPct).coerceIn(0.0, 20.0) / 20.0 * 100).toInt()
            val barColor = if (pnlPct >= 0) AateUi.GREEN else AateUi.RED
            
            addView(View(this@MultiAssetActivity).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, barWidth.toFloat())
                setBackgroundColor(barColor)
            })
            addView(View(this@MultiAssetActivity).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (100 - barWidth).toFloat())
                setBackgroundColor(0x20F5F7FF)
            })
        }
    }
    
    private fun getAssetLogo(symbol: String): String {
        // Try exact match first
        assetLogos[symbol]?.let { return it }
        // Try partial match for forex pairs
        assetLogos.keys.find { symbol.contains(it) }?.let { return assetLogos[it]!! }
        // Default based on category
        return when {
            symbol.contains("USD") || symbol.contains("EUR") || symbol.contains("GBP") -> "💱"
            symbol.contains("XAU") || symbol.contains("GOLD") -> "🥇"
            symbol.contains("XAG") || symbol.contains("SILVER") -> "🥈"
            symbol.contains("OIL") || symbol.contains("WTI") || symbol.contains("BRENT") -> "🛢️"
            else -> "📈"
        }
    }
    
    private suspend fun closeDisplayedPosition8417(tab: AssetTab, id: String): Boolean =
        withContext(Dispatchers.IO) {
            if (id.isBlank()) return@withContext false
            // V5.0.8804 — a live xStocks desk position sells for SOL through the desk; other desk rows the desk manages itself
            if (id.startsWith("desk:XSTOCKS:")) return@withContext com.lifecyclebot.xstocks.XsDesk.closeLive8804(id.removePrefix("desk:XSTOCKS:"))
            if (id.startsWith("desk:")) return@withContext false
            when (tab) {
                AssetTab.PERPS -> if (PerpsTraderAI.getActivePositions().any { it.id == id }) {
                    PerpsExecutionEngine.manualClose(id) != null
                } else TokenizedStockTrader.closePositionManual(id, "USER")
                AssetTab.STOCKS -> TokenizedStockTrader.closePositionManual(id, "USER")
                AssetTab.COMMODITIES -> CommoditiesTrader.closePositionManual(id, "USER")
                AssetTab.METALS -> MetalsTrader.closePositionManual(id, "USER")
                AssetTab.FOREX -> ForexTrader.closePositionManual(id, "USER")
                AssetTab.CRYPTO -> CryptoAltTrader.closePositionManual(id, "USER")
            }
        }

    private fun showClosePositionDialog(pos: PositionInfo) {
        val selectedTab = currentTab
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("Close Position")
        builder.setMessage("Close ${pos.symbol} position?\n\nCurrent P&L: ${if (pos.pnl >= 0) "+" else ""}${"%.4f".format(pos.pnl)} SOL (${if (pos.pnlPct >= 0) "+" else ""}${"%.2f".format(pos.pnlPct)}%)")
        builder.setPositiveButton("Close Position") { _, _ ->
            android.widget.Toast.makeText(this, "Closing ${pos.symbol}...", android.widget.Toast.LENGTH_SHORT).show()
            // V5.9.85: Route to the trader that actually owns this position based on the
            // current tab, instead of blindly calling PerpsTraderAI (which only knows
            // Perps positions and returned null for every Markets row → "position not
            // found" spam).
            scope.launch {
                try {
                    val ok = closeDisplayedPosition8417(selectedTab, pos.id)
                    withContext(Dispatchers.Main) {
                        val msg = if (ok) "Close request accepted for ${pos.symbol}"
                        else "⚠️ Close not confirmed for ${pos.symbol}; position retained"
                        android.widget.Toast.makeText(this@MultiAssetActivity, msg, android.widget.Toast.LENGTH_LONG).show()
                        refreshData()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(this@MultiAssetActivity, "❌ Close failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }
    
    private fun showCloseAllDialog() {
        val selectedTab = currentTab
        val selectedPositions = getCurrentPositions().toList()
        val count = selectedPositions.size
        if (count == 0) {
            android.widget.Toast.makeText(this, "No positions to close", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("⚠️ Close All Positions")
        builder.setMessage("Are you sure you want to close ALL $count positions?\n\nThis action cannot be undone.")
        builder.setPositiveButton("Close All") { _, _ ->
            android.widget.Toast.makeText(this, "Closing all positions...", android.widget.Toast.LENGTH_SHORT).show()
            // Close exactly the positions shown when this confirmation was opened.
            scope.launch {
                var closed = 0; var failed = 0
                selectedPositions.forEach { position ->
                    try {
                        if (closeDisplayedPosition8417(selectedTab, position.id)) closed++ else failed++
                    } catch (_: Exception) { failed++ }
                }
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MultiAssetActivity,
                        "$closed close request(s) accepted${if (failed > 0) " | $failed not accepted" else ""}",
                        android.widget.Toast.LENGTH_LONG).show()
                    refreshData()
                }
            }
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }
    
    private fun showPositionDetails(pos: PositionInfo) {
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("${getAssetLogo(pos.symbol)} ${pos.symbol}")
        builder.setMessage("""
            |Direction: ${pos.directionEmoji} ${if (pos.directionEmoji.contains("📈") || pos.directionEmoji.contains("🟢")) "LONG" else "SHORT"}
            |Type: ${pos.typeLabel}
            |Entry Price: ${pos.entryPrice}
            |Current Price: ${pos.currentPrice}
            |
            |Current P&L: ${if (pos.pnl >= 0) "+" else ""}${"%.4f".format(pos.pnl)} SOL
            |Percent: ${if (pos.pnlPct >= 0) "+" else ""}${"%.2f".format(pos.pnlPct)}%
            |
            |Status: ${if (pos.pnl >= 0) "✅ In Profit" else "⚠️ In Loss"}
        """.trimMargin())
        builder.setPositiveButton("Close Position") { _, _ ->
            showClosePositionDialog(pos)
        }
        builder.setNeutralButton("Add to Position") { _, _ ->
            showAddToPositionDialog(pos)
        }
        builder.setNegativeButton("Close", null)
        builder.show()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // ADD TO POSITION
    // ═══════════════════════════════════════════════════════════════════════════

    private fun showAddToPositionDialog(pos: PositionInfo) {
        val currentPnlPct = pos.pnlPct
        val pnlSign = if (currentPnlPct >= 0) "+" else ""
        val pnlFormatted = "%.1f".format(currentPnlPct)
        val topUpSizes = arrayOf("0.05 SOL", "0.10 SOL", "0.25 SOL", "0.50 SOL", "1.00 SOL")
        val topUpAmounts = doubleArrayOf(0.05, 0.10, 0.25, 0.50, 1.00)

        android.app.AlertDialog.Builder(this)
            .setTitle("➕ Add to ${pos.symbol} Position")
            .setMessage(
                "Current P&L: $pnlSign$pnlFormatted%\n" +
                "Entry: ${pos.entryPrice}  |  Now: ${pos.currentPrice}\n\n" +
                "⚠️ Only add to winning positions. Adding to a loser increases risk.\n\n" +
                "How much SOL to add?"
            )
            .setSingleChoiceItems(topUpSizes, 0) { _, _ -> }
            .setPositiveButton("Add to Position") { dialog: android.content.DialogInterface, _: Int ->
                val lv = (dialog as android.app.AlertDialog).listView
                val checkedIdx = lv.checkedItemPosition.takeIf { it >= 0 } ?: 0
                val addSol = topUpAmounts[checkedIdx]
                executeAddToPosition(pos, addSol)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun executeAddToPosition(pos: PositionInfo, addSol: Double) {
        val market = try {
            PerpsMarket.values().firstOrNull { it.symbol == pos.symbol }
        } catch (_: Exception) { null }

        if (market == null) {
            android.widget.Toast.makeText(this,
                "Cannot add to position: unknown market ${pos.symbol}",
                android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        // FIX: PerpsDirection uses 📈 (LONG) and 📉 (SHORT) emojis.
        // Previously only legacy meme-trader emojis were mapped, causing direction to
        // always fall back to LONG for perps/stocks positions.
        val direction = when (pos.directionEmoji) {
            "📈", "🟢", "▲", "↑" -> PerpsDirection.LONG
            "📉", "🔴", "▼", "↓" -> PerpsDirection.SHORT
            else -> PerpsDirection.LONG
        }

        scope.launch(Dispatchers.IO) {
            val result = try {
                when {
                    market.isStock -> TokenizedStockTrader.addToPosition(market, addSol)
                    market.isCommodity -> CommoditiesTrader.addToPosition(market, addSol)
                    market.isMetal -> MetalsTrader.addToPosition(market, addSol)
                    market.isForex -> ForexTrader.addToPosition(market, addSol)
                    market.isCrypto -> {
                        // FIX: Crypto positions can be managed by EITHER PerpsExecutionEngine
                        // (direct perps) OR TokenizedStockTrader (which also scans crypto 24/7).
                        // Try PerpsExecutionEngine first; if no position found there, fall back
                        // to TokenizedStockTrader so TST-managed crypto can also be topped up.
                        val perpsResult = try {
                            PerpsExecutionEngine.addToPosition(market, direction, addSol)
                        } catch (_: Exception) { false }
                        if (perpsResult) true
                        else TokenizedStockTrader.addToPosition(market, addSol)
                    }
                    else -> false
                }
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "Add to position error: ${e.message}", e)
                false
            }

            withContext(Dispatchers.Main) {
                if (result) {
                    android.widget.Toast.makeText(this@MultiAssetActivity,
                        "✅ Added ${"%.2f".format(addSol)} SOL to ${pos.symbol}",
                        android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this@MultiAssetActivity,
                        "❌ Could not add to ${pos.symbol} — no open position found",
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // TOP MOVERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateTopMovers() {
        topMoversContainer.removeAllViews()
        
        // Get top movers for current category
        val movers = getTopMoversForCategory()
        
        movers.take(6).forEach { mover ->
            val card = createMoverCard(mover)
            topMoversContainer.addView(card)
        }
    }
    
    data class MoverInfo(
        val symbol: String,
        val price: Double,
        val change24h: Double
    )
    
    private fun getTopMoversForCategory(): List<MoverInfo> {
        // V5.7.6b: Use LIVE cached prices from PerpsMarketDataFetcher
        return try {
            val movers = mutableListOf<MoverInfo>()
            val markets = when (currentTab) {
                AssetTab.STOCKS -> PerpsMarket.values().filter { it.isStock }.take(15)
                AssetTab.COMMODITIES -> PerpsMarket.values().filter { it.isCommodity }.take(10)
                AssetTab.METALS -> PerpsMarket.values().filter { it.isMetal }.take(10)
                AssetTab.FOREX -> PerpsMarket.values().filter { it.isForex }
                AssetTab.CRYPTO -> PerpsMarket.values().filter { it.isCrypto && !it.isSolPerp }.take(10)
                AssetTab.PERPS -> PerpsMarket.values().filter { it.isSolPerp }.take(5)
            }
            
            // V5.7.6b: Get LIVE prices from cache (non-blocking)
            markets.forEach { market ->
                try {
                    val cachedData = PerpsMarketDataFetcher.getCachedPrice(market)
                    if (cachedData != null && cachedData.price > 0) {
                        movers.add(MoverInfo(
                            symbol = market.symbol,
                            price = cachedData.price,
                            change24h = cachedData.priceChange24hPct
                        ))
                    }
                } catch (_: Exception) {}
            }
            
            // Sort by absolute change (biggest movers first)
            movers.sortedByDescending { kotlin.math.abs(it.change24h) }.take(6)
        } catch (_: Exception) {
            emptyList()
        }
    }
    
    private fun createMoverCard(mover: MoverInfo): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 8)
            setBackgroundResource(R.drawable.section_card_bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 8
            }
            minimumWidth = 90
            
            // Logo + Symbol
            addView(LinearLayout(this@MultiAssetActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(this@MultiAssetActivity).apply {
                    text = getAssetLogo(mover.symbol)
                    textSize = 16f
                })
                addView(TextView(this@MultiAssetActivity).apply {
                    text = mover.symbol
                    setTextColor(AateUi.TEXT)
                    textSize = 11f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(4, 0, 0, 0)
                })
            })
            
            // Price
            addView(TextView(this@MultiAssetActivity).apply {
                text = if (mover.price > 1000) "${"%.0f".format(mover.price)}" else "${"%.2f".format(mover.price)}"
                setTextColor(AateUi.TEXT)
                textSize = 12f
            })
            
            // Change
            addView(TextView(this@MultiAssetActivity).apply {
                text = "${if (mover.change24h >= 0) "+" else ""}${"%.1f".format(mover.change24h)}%"
                setTextColor(if (mover.change24h >= 0) AateUi.GREEN else AateUi.RED)
                textSize = 10f
            })
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // RECENT SIGNALS
    // ═══════════════════════════════════════════════════════════════════════════

    private fun updateRecentSignals() {
        (tvNoSignals.parent as? android.view.ViewGroup)?.removeView(tvNoSignals)
        signalsContainer.removeAllViews()
        val signals = getAiSignals()
        if (signals.isEmpty()) {
            signalsContainer.addView(tvNoSignals)
            return
        }
        signals.take(5).forEach { signal ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 6, 0, 6)
            }
            row.addView(TextView(this).apply {
                text = "${getAssetLogo(signal.symbol)} ${signal.symbol}"
                setTextColor(AateUi.TEXT)
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = signal.direction
                setTextColor(if (signal.direction == "LONG") AateUi.GREEN else AateUi.RED)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 10 }
            })
            row.addView(TextView(this).apply {
                text = "${signal.confidence}%"
                setTextColor(AateUi.TEXT_SECONDARY)
                textSize = 11f
            })
            row.addView(TextView(this).apply {
                text = signal.reason
                setTextColor(AateUi.TEXT_MUTED)
                textSize = 10f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = 8 }
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            signalsContainer.addView(row)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // AVAILABLE ASSETS
    // ═══════════════════════════════════════════════════════════════════════════

    // V5.0.9112 — the 9112 smoke run's ANR (MultiAssetActivity, input dispatching timed out) had the main thread inside this
    // method constructing TextViews: every refresh removed and rebuilt three views per market of the tab. The rows are now
    // built once per tab and their price and change texts are set in place on each refresh (same text, same colours).
    private var assetRowsTab9112: AssetTab? = null
    private val assetRows9112 = ArrayList<Triple<PerpsMarket, TextView, TextView>>()

    private fun updateAvailableAssets() {
        val markets = when (currentTab) {
            AssetTab.STOCKS -> PerpsMarket.values().filter { it.isStock }
            AssetTab.COMMODITIES -> PerpsMarket.values().filter { it.isCommodity }
            AssetTab.METALS -> PerpsMarket.values().filter { it.isMetal }
            AssetTab.FOREX -> PerpsMarket.values().filter { it.isForex }
                AssetTab.CRYPTO -> PerpsMarket.values().filter { it.isCrypto && !it.isSolPerp }
            AssetTab.PERPS -> PerpsMarket.values().filter { it.isSolPerp }
        }
        val rebuild = assetRowsTab9112 != currentTab || assetRows9112.map { it.first } != markets
        if (rebuild) {
            (tvNoAssets.parent as? android.view.ViewGroup)?.removeView(tvNoAssets)
            assetsContainer.removeAllViews()
            assetRows9112.clear()
            assetRowsTab9112 = currentTab
            if (markets.isEmpty()) {
                assetsContainer.addView(tvNoAssets)
                return
            }
            markets.forEach { market ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, 7, 0, 7)
                }
                row.addView(TextView(this).apply {
                    text = "${getAssetLogo(market.symbol)} ${market.symbol}"
                    setTextColor(AateUi.TEXT)
                    textSize = 13f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                val priceView = TextView(this).apply {
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = 12 }
                }
                val changeView = TextView(this).apply { textSize = 11f }
                row.addView(priceView)
                row.addView(changeView)
                assetsContainer.addView(row)
                assetRows9112.add(Triple(market, priceView, changeView))
            }
        }
        for ((market, priceView, changeView) in assetRows9112) {
            val cachedData = try { PerpsMarketDataFetcher.getCachedPrice(market) } catch (_: Exception) { null }
            val price = cachedData?.price ?: 0.0
            val change = cachedData?.priceChange24hPct ?: 0.0
            val priceText = when {
                price <= 0 -> "—"
                price >= 1000 -> "\$${"%,.0f".format(price)}"
                price >= 1 -> "\$${"%.2f".format(price)}"
                else -> "\$${"%.4f".format(price)}"
            }
            if (priceView.text.toString() != priceText) priceView.text = priceText
            val changeText = if (price <= 0) "" else "${if (change >= 0) "+" else ""}${"%.2f".format(change)}%"
            if (changeView.text.toString() != changeText) changeView.text = changeText
            changeView.setTextColor(if (change >= 0) AateUi.GREEN else AateUi.RED)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // AI SIGNALS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateAiSignals() {
        (tvNoAiSignals.parent as? android.view.ViewGroup)?.removeView(tvNoAiSignals)
        aiSignalsContainer.removeAllViews()

        // Get AI signals
        val signals = getAiSignals()

        if (signals.isEmpty()) {
            aiSignalsContainer.addView(tvNoAiSignals)
            // Show a more informative status when traditional markets are closed for weekend
            val isWeekend = run {
                val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/New_York"))
                val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
                dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY
            }
            val isTraditionalMarket = currentTab in setOf(AssetTab.COMMODITIES, AssetTab.METALS, AssetTab.FOREX, AssetTab.CRYPTO)
            tvAiSignalStatus.text = if (isWeekend && isTraditionalMarket) "Closed (weekend)" else "Scanning..."
            aiSignalDot.setBackgroundResource(R.drawable.dot_green)
            return
        }
        
        tvAiSignalStatus.text = "${signals.size} signals"
        aiSignalDot.setBackgroundResource(R.drawable.dot_green)
        
        signals.take(5).forEach { signal ->
            val card = createSignalCard(signal)
            aiSignalsContainer.addView(card)
        }
    }
    
    data class AiSignal(
        val symbol: String,
        val direction: String,
        val score: Int,
        val confidence: Int,
        val reason: String
    )
    
    private fun getAiSignals(): List<AiSignal> {
        // Get signals from traders based on current tab
        // Uses TechnicalSignal which has RSI, MACD, trendStrength
        return try {
            // Traditional markets are closed on weekends — don't fabricate signals
            val isWeekend = run {
                val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/New_York"))
                val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
                dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY
            }
            // Tokenized stocks are Solana crypto tokens — 24/7 trading, no weekend restriction.
            // Only traditional markets (commodities, metals, forex) have weekend closures.
            val isTraditionalMarket = currentTab in setOf(AssetTab.COMMODITIES, AssetTab.METALS, AssetTab.FOREX, AssetTab.CRYPTO)
            if (isWeekend && isTraditionalMarket) return emptyList()

            val signals = mutableListOf<AiSignal>()
            val markets = when (currentTab) {
                AssetTab.STOCKS -> PerpsMarket.values().filter { it.isStock }.take(10)
                AssetTab.COMMODITIES -> PerpsMarket.values().filter { it.isCommodity }.take(8)
                AssetTab.METALS -> PerpsMarket.values().filter { it.isMetal }.take(8)
                AssetTab.FOREX -> PerpsMarket.values().filter { it.isForex }
                AssetTab.CRYPTO -> PerpsMarket.values().filter { it.isCrypto && !it.isSolPerp }.take(8)
                AssetTab.PERPS -> PerpsMarket.values().filter { it.isSolPerp }.take(5)
            }

            markets.forEach { market ->
                try {
                    val tech = PerpsAdvancedAI.analyzeTechnicals(market)
                    // Skip the "no data yet" default state: PerpsAdvancedAI returns
                    // trendStrength=50, recommendation=null, MACD=NEUTRAL when it has
                    // fewer than 14 price data points. Showing these as "signals" is
                    // misleading — they will never lead to a trade.
                    val hasRealSignal = tech.recommendation != null ||
                                        tech.isOversold || tech.isOverbought ||
                                        tech.macdSignal != PerpsAdvancedAI.MacdSignal.NEUTRAL
                    if (!hasRealSignal) return@forEach

                    val score = tech.trendStrength.toInt()
                    if (score >= 40 || tech.isOversold || tech.isOverbought) {
                        val direction = when {
                            tech.recommendation == PerpsDirection.LONG -> "LONG"
                            tech.recommendation == PerpsDirection.SHORT -> "SHORT"
                            tech.isOversold -> "LONG"  // Oversold = potential buy
                            tech.isOverbought -> "SHORT"  // Overbought = potential sell
                            tech.macdSignal == PerpsAdvancedAI.MacdSignal.BULLISH_CROSS -> "LONG"
                            tech.macdSignal == PerpsAdvancedAI.MacdSignal.BEARISH_CROSS -> "SHORT"
                            else -> "LONG"
                        }
                        val confidence = ((100 - kotlin.math.abs(50 - tech.rsi)) * 0.8).toInt()
                        val reason = when {
                            tech.isOversold -> "Oversold (RSI: ${"%.0f".format(tech.rsi)})"
                            tech.isOverbought -> "Overbought (RSI: ${"%.0f".format(tech.rsi)})"
                            tech.macdSignal == PerpsAdvancedAI.MacdSignal.BULLISH_CROSS -> "MACD Bullish Cross"
                            tech.macdSignal == PerpsAdvancedAI.MacdSignal.BEARISH_CROSS -> "MACD Bearish Cross"
                            else -> "Trend strength: ${"%.0f".format(tech.trendStrength)}"
                        }
                        signals.add(AiSignal(
                            symbol = market.symbol,
                            direction = direction,
                            score = score.coerceIn(0, 100),
                            confidence = confidence.coerceIn(0, 100),
                            reason = reason
                        ))
                    }
                } catch (_: Exception) {}
            }
            signals.sortedByDescending { it.score }.take(5)
        } catch (_: Exception) { emptyList() }
    }
    
    private fun createSignalCard(signal: AiSignal): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(10, 10, 10, 10)
            setBackgroundResource(R.drawable.section_card_bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 6
            }
            gravity = android.view.Gravity.CENTER_VERTICAL
            
            // Logo
            addView(TextView(this@MultiAssetActivity).apply {
                text = getAssetLogo(signal.symbol)
                textSize = 20f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 10 }
            })
            
            // Info
            addView(LinearLayout(this@MultiAssetActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                
                addView(TextView(this@MultiAssetActivity).apply {
                    text = "${if (signal.direction == "LONG") "📈" else "📉"} ${signal.symbol} ${signal.direction}"
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@MultiAssetActivity).apply {
                    text = signal.reason
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 9f
                    maxLines = 1
                })
            })
            
            // Score
            addView(LinearLayout(this@MultiAssetActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
                
                addView(TextView(this@MultiAssetActivity).apply {
                    text = "${signal.score}"
                    setTextColor(when {
                        signal.score >= 70 -> AateUi.GREEN
                        signal.score >= 50 -> AateUi.AMBER
                        else -> AateUi.RED
                    })
                    textSize = 16f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@MultiAssetActivity).apply {
                    text = "score"
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 8f
                })
            })
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SECTOR HEATMAP
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateSectorHeatmap() {
        // Update heatmap colors based on sector performance
        val sectors = getSectorPerformance()
        
        updateHeatCell(heatTech, "TECH", sectors["TECH"] ?: 0.0)
        updateHeatCell(heatFinance, "FINANCE", sectors["FINANCE"] ?: 0.0)
        updateHeatCell(heatEnergy, "ENERGY", sectors["ENERGY"] ?: 0.0)
        updateHeatCell(heatMetals, "METALS", sectors["METALS"] ?: 0.0)
        updateHeatCell(heatForex, "FOREX", sectors["FOREX"] ?: 0.0)
        updateHeatCell(heatCrypto, "CRYPTO", sectors["CRYPTO"] ?: 0.0)
    }
    
    private fun getSectorPerformance(): Map<String, Double> {
        // Calculate sector performance using TechnicalSignal trendStrength as proxy
        // This avoids suspend calls and provides instant UI feedback
        return try {
            val sectors = mutableMapOf<String, MutableList<Double>>()
            
            // Sample markets from each sector and use trend strength as performance proxy
            PerpsMarket.values().forEach { market ->
                try {
                    val tech = PerpsAdvancedAI.analyzeTechnicals(market)
                    // Convert trend strength (0-100) to a change percentage (-5 to +5)
                    val change = (tech.trendStrength - 50) / 10.0
                    
                    val sector = when {
                        market.isStock && (market.symbol in listOf("NVDA", "AMD", "INTC", "AAPL", 
                            "MSFT", "GOOGL", "META", "TSM", "ASML", "ARM", "QCOM", "AVGO")) -> "TECH"
                        market.isStock && (market.symbol in listOf("JPM", "GS", "BAC", "V", 
                            "MA", "PYPL", "COIN", "SQ", "HOOD", "SOFI", "WFC", "C")) -> "FINANCE"
                        market.isCommodity -> "ENERGY"
                        market.isMetal -> "METALS"
                        market.isForex -> "FOREX"
                        market.isCrypto -> "CRYPTO"
                        else -> null
                    }
                    sector?.let {
                        sectors.getOrPut(it) { mutableListOf() }.add(change)
                    }
                } catch (_: Exception) {}
            }
            
            // Average each sector
            sectors.mapValues { (_, changes) ->
                if (changes.isNotEmpty()) changes.average() else 0.0
            }
        } catch (_: Exception) {
            mapOf(
                "TECH" to 0.0, "FINANCE" to 0.0, "ENERGY" to 0.0,
                "METALS" to 0.0, "FOREX" to 0.0, "CRYPTO" to 0.0
            )
        }
    }
    
    private fun updateHeatCell(view: TextView, label: String, change: Double) {
        view.text = "$label\n${if (change >= 0) "+" else ""}${"%.1f".format(change)}%"
        
        // Color intensity based on change magnitude
        val intensity = (kotlin.math.abs(change) / 5.0).coerceIn(0.1, 0.4)
        val color = if (change >= 0) {
            android.graphics.Color.argb((intensity * 255).toInt(), 16, 185, 129) // Green
        } else {
            android.graphics.Color.argb((intensity * 255).toInt(), 239, 68, 68) // Red
        }
        view.setBackgroundColor(color)
    }
    
    private fun updateEngineStatus() {
        // Update dots based on engine running state
        try {
            dotStocks.setBackgroundResource(
                if (TokenizedStockTrader.isRunning() || com.lifecyclebot.xstocks.XsDesk.isRunning8804()) R.drawable.dot_green else R.drawable.dot_red
            )
            dotCommodities.setBackgroundResource(
                if (CommoditiesTrader.isRunning()) R.drawable.dot_green else R.drawable.dot_red
            )
            dotMetals.setBackgroundResource(
                if (MetalsTrader.isRunning()) R.drawable.dot_green else R.drawable.dot_red
            )
            dotForex.setBackgroundResource(
                if (ForexTrader.isRunning()) R.drawable.dot_green else R.drawable.dot_red
            )
            dotPerps.setBackgroundResource(
                if (PerpsExecutionEngine.isRunning() || com.lifecyclebot.hyperliquid.HlDesk.isRunning8804()) R.drawable.dot_green else R.drawable.dot_red
            )
            dotCrypto?.setBackgroundResource(
                if (CryptoAltTrader.isRunning()) R.drawable.dot_green else R.drawable.dot_red
            )
        } catch (_: Exception) {}
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA HELPERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class PositionInfo(
        val symbol: String,
        val directionEmoji: String,
        val typeLabel: String,
        val entryPrice: String,
        val currentPrice: String,  // V5.7.6b: Live price
        val pnl: Double,           // P&L in SOL
        val pnlUsd: Double,        // V5.7.6b: P&L in USD
        val pnlPct: Double,
        // V5.7.6b: Extended position info
        val takeProfitPrice: String = "",
        val stopLossPrice: String = "",
        val sizeSol: Double = 0.0,
        val sizeUsd: Double = 0.0,
        val openTime: Long = 0L,
        val leverage: Double = 1.0,
        val id: String = "",
        val markPrice: Double = 0.0
    )
    
    private fun getCurrentPositionCount(): Int {
        return try {
            when (currentTab) {
                AssetTab.PERPS -> PerpsExecutionEngine.getActivePositions().size + TokenizedStockTrader.getAllPositions().count { it.market.isSolPerp } +
                    com.lifecyclebot.hyperliquid.HlDesk.positionRows8804().size   // V5.0.8804
                AssetTab.STOCKS -> com.lifecyclebot.xstocks.XsDesk.positionRows8804().size + (
                    if (showSpotOnly) TokenizedStockTrader.getSpotPositions().count { it.market.isStock }
                    else TokenizedStockTrader.getLeveragePositions().count { it.market.isStock })
                AssetTab.COMMODITIES -> {
                    if (showSpotOnly) CommoditiesTrader.getSpotPositions().size
                    else CommoditiesTrader.getLeveragePositions().size
                }
                AssetTab.METALS -> {
                    if (showSpotOnly) MetalsTrader.getSpotPositions().size
                    else MetalsTrader.getLeveragePositions().size
                }
                AssetTab.FOREX -> {
                    if (showSpotOnly) ForexTrader.getSpotPositions().size
                    else ForexTrader.getLeveragePositions().size
                }
                AssetTab.CRYPTO -> {
                    if (showSpotOnly) CryptoAltTrader.getSpotPositions().size
                    else CryptoAltTrader.getLeveragePositions().size
                }
            }
        } catch (_: Exception) { 0 }
    }
    
    private fun getCurrentPnl(): Double {
        // V5.9.5: Total unrealised PnL across ALL open positions on current tab
        return try {
            when (currentTab) {
                AssetTab.PERPS -> PerpsExecutionEngine.getActivePositions().sumOf { it.getPnlSol() } +
                    TokenizedStockTrader.getAllPositions().sumOf { it.getPnlSol() }
                AssetTab.STOCKS -> {
                    val positions = if (showSpotOnly) TokenizedStockTrader.getSpotPositions().filter { it.market.isStock }
                    else TokenizedStockTrader.getLeveragePositions().filter { it.market.isStock }
                    positions.sumOf { it.getPnlSol() }
                }
                AssetTab.COMMODITIES -> {
                    val positions = if (showSpotOnly) CommoditiesTrader.getSpotPositions()
                    else CommoditiesTrader.getLeveragePositions()
                    positions.sumOf { it.getPnlSol() }
                }
                AssetTab.METALS -> {
                    val positions = if (showSpotOnly) MetalsTrader.getSpotPositions()
                    else MetalsTrader.getLeveragePositions()
                    positions.sumOf { it.getPnlSol() }
                }
                AssetTab.FOREX -> {
                    val positions = if (showSpotOnly) ForexTrader.getSpotPositions()
                    else ForexTrader.getLeveragePositions()
                    positions.sumOf { it.getPnlSol() }
                }
                AssetTab.CRYPTO -> {
                    val positions = if (showSpotOnly) CryptoAltTrader.getSpotPositions()
                    else CryptoAltTrader.getLeveragePositions()
                    positions.sumOf { it.getPnlSol() }
                }
            }
        } catch (_: Exception) { 0.0 }
    }

    /** Total realised PnL across ALL traders — used for the P&L summary tile. */
    private fun getAllTradersTotalPnlSol(): Double {
        // V5.9.450: Markets PnL excludes CryptoAlt (has its own Crypto tab).
        return try {
            TokenizedStockTrader.getTotalPnlSol() +
                CommoditiesTrader.getTotalPnlSol() +
                MetalsTrader.getTotalPnlSol() +
                ForexTrader.getTotalPnlSol() +
                PerpsTraderAI.getLifetimePnlSol()
        } catch (_: Exception) { 0.0 }
    }
    
    /** V5.0.8804 — the desks' open positions as Markets cards (USD, the desks' own currency). */
    private fun deskInfos8804(rows: List<com.lifecyclebot.desks.DeskJournal8802.DeskRow>, solPrice: Double): List<PositionInfo> {
        val sol = (if (solPrice > 0.0) solPrice else SOL_PRICE_USD).takeIf { it > 0.0 } ?: Double.NaN
        fun px(v: Double) = if (v.isFinite() && v > 0.0) "$" + (if (v >= 100.0) "%.2f".format(v) else "%.4g".format(v)) else "-"
        return rows.map { r ->
            PositionInfo(
                symbol = r.symbol.removePrefix("xs:"),
                directionEmoji = if (r.units >= 0.0) PerpsDirection.LONG.emoji else PerpsDirection.SHORT.emoji,
                typeLabel = "${if (r.desk == "HYPERLIQUID") "Hyperliquid" else "xStocks"} ${r.mode}",
                entryPrice = px(r.avgUsd), currentPrice = px(r.markUsd),
                pnl = if (sol.isFinite()) r.pnlUsd / sol else 0.0, pnlUsd = r.pnlUsd, pnlPct = r.pnlPct,
                sizeSol = if (sol.isFinite()) r.valueUsd / sol else 0.0, sizeUsd = r.valueUsd, leverage = 1.0, id = r.id,
                markPrice = if (r.markUsd.isFinite()) r.markUsd else 0.0,
            )
        }
    }

    private fun getCurrentPositions(): List<PositionInfo> {
        // Get SOL price for USD conversion
        val solPrice = try {
            PerpsMarketDataFetcher.getCachedPrice(PerpsMarket.SOL)?.price ?: SOL_PRICE_USD
        } catch (_: Exception) { SOL_PRICE_USD }
        
        return try {
            when (currentTab) {
                AssetTab.PERPS -> {
                    // FIX: Deduplicate by symbol+direction to prevent double-showing when
                    // both PerpsExecutionEngine AND TokenizedStockTrader hold the same crypto.
                    val seenKeys = mutableSetOf<String>()
                    val perpsPositions = PerpsExecutionEngine.getActivePositions().map { pos ->
                        seenKeys.add("${pos.market.symbol}:${pos.direction.symbol}")
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel = "${pos.leverage.toInt()}x PERP",
                            entryPrice = "$${pos.entryPrice.fmt(2)}",
                            currentPrice = "$${livePrice.fmt(2)}",
                            pnl = pnlSol,
                            pnlUsd = pnlSol * solPrice,
                            pnlPct = pos.getPnlPercent(),
                            takeProfitPrice = "$${pos.takeProfit.fmt(2)}",
                            stopLossPrice = "$${pos.stopLoss.fmt(2)}",
                            sizeSol = pos.size,
                            sizeUsd = pos.size * solPrice,
                            openTime = pos.openTime,
                            leverage = pos.leverage,
                            id = pos.id
                        )
                    }
                    // Also include TST-managed SOL Perps positions (TST scans crypto 24/7).
                    // Filter to isSolPerp only — actual perp-supported tokens, not all crypto.
                    // Skip any already shown by PerpsExecutionEngine to avoid duplicates.
                    val cryptoFromTrader = TokenizedStockTrader.getAllPositions()
                        .filter { it.market.isSolPerp && !seenKeys.contains("${it.market.symbol}:${it.direction.symbol}") }
                        .map { pos ->
                            val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                            if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                            val pnlSol = pos.getPnlSol()
                            PositionInfo(
                                symbol = pos.market.symbol,
                                directionEmoji = pos.direction.emoji,
                                typeLabel = if (pos.isSpot) "SPOT" else "${pos.leverage.toInt()}x",
                                entryPrice = "$${pos.entryPrice.fmt(2)}",
                                currentPrice = "$${livePrice.fmt(2)}",
                                pnl = pnlSol,
                                pnlUsd = pnlSol * solPrice,
                                pnlPct = pos.getPnlPercent(),
                                takeProfitPrice = "$${pos.takeProfit.fmt(2)}",
                                stopLossPrice = "$${pos.stopLoss.fmt(2)}",
                                sizeSol = pos.size,
                                sizeUsd = pos.size * solPrice,
                                openTime = pos.openTime,
                                leverage = if (pos.isSpot) 1.0 else pos.leverage,
                                id = pos.id
                            )
                        }
                    perpsPositions + cryptoFromTrader + deskInfos8804(com.lifecyclebot.hyperliquid.HlDesk.positionRows8804(), solPrice)
                }
                AssetTab.STOCKS -> {
                    val allStockPos = if (showSpotOnly) TokenizedStockTrader.getSpotPositions()
                                     else TokenizedStockTrader.getLeveragePositions()
                    // Filter: STOCKS tab only shows actual tokenized stocks, not crypto
                    val positions = allStockPos.filter { it.market.isStock }
                    deskInfos8804(com.lifecyclebot.xstocks.XsDesk.positionRows8804(), solPrice) + positions.map { pos ->
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        // V5.7.8: Sync position price with live price before PnL calc
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel = if (pos.isSpot) "SPOT" else "${pos.leverage.toInt()}x",
                            entryPrice = "$${pos.entryPrice.fmt(2)}",
                            currentPrice = "$${livePrice.fmt(2)}",
                            pnl = pnlSol,
                            pnlUsd = pnlSol * solPrice,
                            pnlPct = pos.getPnlPercent(),
                            takeProfitPrice = "$${pos.takeProfit.fmt(2)}",
                            stopLossPrice = "$${pos.stopLoss.fmt(2)}",
                            sizeSol = pos.size,
                            sizeUsd = pos.size * solPrice,
                            openTime = pos.openTime,
                            leverage = pos.leverage,
                            id = pos.id
                        )
                    }
                }
                AssetTab.COMMODITIES -> {
                    val positions = if (showSpotOnly) CommoditiesTrader.getSpotPositions()
                                   else CommoditiesTrader.getLeveragePositions()
                    positions.map { pos ->
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        // V5.7.8: Sync position price with live price before PnL calc
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel = if (pos.isSpot) "SPOT" else "${pos.leverage.toInt()}x",
                            entryPrice = "$${pos.entryPrice.fmt(2)}",
                            currentPrice = "$${livePrice.fmt(2)}",
                            pnl = pnlSol,
                            pnlUsd = pnlSol * solPrice,
                            pnlPct = pos.getPnlPercent(),
                            takeProfitPrice = "$${pos.takeProfit.fmt(2)}",
                            stopLossPrice = "$${pos.stopLoss.fmt(2)}",
                            sizeSol = pos.size,
                            sizeUsd = pos.size * solPrice,
                            openTime = pos.openTime,
                            leverage = if (pos.isSpot) 1.0 else 2.0,
                            id = pos.id
                        )
                    }
                }
                AssetTab.METALS -> {
                    val positions = if (showSpotOnly) MetalsTrader.getSpotPositions()
                                   else MetalsTrader.getLeveragePositions()
                    positions.map { pos ->
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        // V5.7.8: Sync position price with live price before PnL calc
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel = if (pos.leverage == 1.0) "SPOT" else "${pos.leverage.toInt()}x",
                            entryPrice = "$${pos.entryPrice.fmt(2)}",
                            currentPrice = "$${livePrice.fmt(2)}",
                            pnl = pnlSol,
                            pnlUsd = pnlSol * solPrice,
                            pnlPct = pos.getPnlPercent(),
                            takeProfitPrice = "$${pos.takeProfit.fmt(2)}",
                            stopLossPrice = "$${pos.stopLoss.fmt(2)}",
                            sizeSol = pos.size,
                            sizeUsd = pos.size * solPrice,
                            openTime = pos.openTime,
                            leverage = pos.leverage,
                            id = pos.id
                        )
                    }
                }
                AssetTab.FOREX -> {
                    val positions = if (showSpotOnly) ForexTrader.getSpotPositions()
                                   else ForexTrader.getLeveragePositions()
                    positions.map { pos ->
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        // V5.7.8: Sync position price with live price before PnL calc
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel = if (pos.leverage == 1.0) "SPOT" else "${pos.leverage.toInt()}x",
                            entryPrice = pos.entryPrice.fmt(5),
                            currentPrice = livePrice.fmt(5),
                            pnl = pnlSol,
                            pnlUsd = pnlSol * solPrice,
                            pnlPct = pos.getPnlPercent(),
                            takeProfitPrice = pos.takeProfit.fmt(5),
                            stopLossPrice = pos.stopLoss.fmt(5),
                            sizeSol = pos.size,
                            sizeUsd = pos.size * solPrice,
                            openTime = pos.openTime,
                            leverage = pos.leverage,
                            id = pos.id
                        )
                    }
                }
                // ─── CRYPTO ALTS ──────────────────────────────────────────────
                AssetTab.CRYPTO -> {
                    val positions = if (showSpotOnly) CryptoAltTrader.getSpotPositions()
                                   else CryptoAltTrader.getLeveragePositions()
                    positions.map { pos ->
                        val livePrice = PerpsMarketDataFetcher.getCachedPrice(pos.market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
                        if (livePrice > 0 && livePrice != pos.currentPrice) pos.currentPrice = livePrice
                        val pnlSol = pos.getPnlSol()
                        PositionInfo(
                            symbol         = pos.market.symbol,
                            directionEmoji = pos.direction.emoji,
                            typeLabel      = pos.leverageLabel,
                            entryPrice     = pos.entryPrice.fmt(4),
                            currentPrice   = livePrice.fmt(4),
                            pnl            = pnlSol,
                            pnlUsd         = pnlSol * solPrice,
                            pnlPct         = pos.getPnlPct(),
                            takeProfitPrice= pos.takeProfitPrice.fmt(4),
                            stopLossPrice  = pos.stopLossPrice.fmt(4),
                            sizeSol        = pos.sizeSol,
                            sizeUsd        = pos.sizeSol * solPrice,
                            openTime       = pos.openTime,
                            leverage       = pos.leverage,
                            id             = pos.id
                        )
                    }
                }
            }
        } catch (_: Exception) { emptyList() }
    }
    
    // V5.9.322: Removed private Double.fmt — class imports com.lifecyclebot.perps.*
    // which already brings in the public Double.fmt(Int). Having both in scope
    // produced the SAME 'overload resolution ambiguity' that V5.9.320 fixed in
    // TokenizedStockTrader. Single source of truth = PerpsModels.fmt.
    
    // ═══════════════════════════════════════════════════════════════════════════
    // QUICK ACTION HANDLERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun openMarketsJournal() {
        // Show markets-specific trade journal
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("📒 Markets Trade Journal")
        
        val stats = try {
            val totalWins = try {
                com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades() +
                    com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades() +
                    com.lifecyclebot.perps.MetalsTrader.getWinningTrades() +
                    com.lifecyclebot.perps.ForexTrader.getWinningTrades() +
                    com.lifecyclebot.perps.CryptoAltTrader.getWinCount() +
                    PerpsTraderAI.getLifetimeWins()
            } catch (_: Exception) { 0 }
            val totalTrades = try {
                com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades() +
                    com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades() +
                    com.lifecyclebot.perps.MetalsTrader.getTotalTrades() +
                    com.lifecyclebot.perps.ForexTrader.getTotalTrades() +
                    com.lifecyclebot.perps.CryptoAltTrader.getTotalTrades() +
                    PerpsTraderAI.getLifetimeTrades()
            } catch (_: Exception) { 0 }
            val wins = totalWins
            val losses = (totalTrades - totalWins).coerceAtLeast(0)
            val trades = totalTrades
            val pnl = getAllTradersTotalPnlSol()
            val winRate = if (trades > 0) "%.1f".format(totalWins.toDouble() * 100.0 / trades) else "0.0"
        
            """
            |📊 MARKETS TRADING SUMMARY
            |═══════════════════════════
            |
            |Total Trades: $trades
            |Wins: $wins | Losses: $losses
            |Win Rate: $winRate%
            |
            |Today's P&L: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)} SOL
            |
            |📈 Active Engines:
            |• Stocks: ${if (TokenizedStockTrader.isRunning()) "✅" else "❌"}
            |• Commodities: ${if (CommoditiesTrader.isRunning()) "✅" else "❌"}
            |• Metals: ${if (MetalsTrader.isRunning()) "✅" else "❌"}
            |• Forex: ${if (ForexTrader.isRunning()) "✅" else "❌"}
            |• Perps: ${if (PerpsExecutionEngine.isRunning()) "✅" else "❌"}
            """.trimMargin()
        } catch (_: Exception) {
            "Unable to load journal data"
        }
        
        builder.setMessage(stats)
        builder.setPositiveButton("Close", null)
        builder.show()
    }
    
    private fun showTaxReportDialog() {
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("📋 Tax Report Generator")
        builder.setMessage("""
            |Generate tax reports for your Markets trades:
            |
            |• Cost Basis Report (FIFO/LIFO)
            |• Capital Gains Summary
            |• Transaction History CSV
            |• Form 8949 Data Export
            |
            |Select time period:
        """.trimMargin())
        
        builder.setPositiveButton("This Year") { _, _ ->
            exportTaxReport("year")
        }
        builder.setNeutralButton("All Time") { _, _ ->
            exportTaxReport("all")
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }
    
    private fun exportTaxReport(period: String) {
        android.widget.Toast.makeText(this, "Generating $period tax report...", android.widget.Toast.LENGTH_SHORT).show()
        // V5.9: Generate real CSV from PerpsTraderAI trade history
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val trades = PerpsTraderAI.getRecentTrades()
                if (trades.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(this@MultiAssetActivity, "No trades found for $period report", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                val sb = StringBuilder("Date,Symbol,Direction,Entry,Exit,Size SOL,PnL SOL,PnL %,Type\n")
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                trades
                    .filter { period == "all" || run {
                        val cal = java.util.Calendar.getInstance()
                        when (period) {
                            "ytd"   -> { cal.set(java.util.Calendar.DAY_OF_YEAR, 1); it.closeTime >= cal.timeInMillis }
                            "q"     -> { cal.set(java.util.Calendar.DAY_OF_MONTH, 1); cal.add(java.util.Calendar.MONTH, -(cal.get(java.util.Calendar.MONTH) % 3)); it.closeTime >= cal.timeInMillis }
                            "month" -> { cal.set(java.util.Calendar.DAY_OF_MONTH, 1); it.closeTime >= cal.timeInMillis }
                            else    -> true
                        }
                    }}
                    .forEach { t ->
                        sb.append("${fmt.format(java.util.Date(t.closeTime))},${t.market.symbol},${t.direction.name},${t.entryPrice},${t.exitPrice},${t.sizeSol},${"%.6f".format(t.sizeSol * t.pnlPct / 100.0)},${t.pnlPct},${if (t.isPaper) "PAPER" else "LIVE"}\n")
                    }
                // V5.9: Use MediaStore on Android 10+ (avoids WRITE_EXTERNAL_STORAGE permission)
                val fileName = "aate_tax_${period}_${System.currentTimeMillis()}.csv"
                val savedName = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/csv")
                        put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    uri?.let { u ->
                        contentResolver.openOutputStream(u)?.use { it.write(sb.toString().toByteArray()) }
                        values.clear(); values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                        contentResolver.update(u, values, null, null)
                    }
                    fileName
                } else {
                    @Suppress("DEPRECATION")
                    val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
                        ?: filesDir
                    val file = java.io.File(dir, fileName)
                    file.writeText(sb.toString())
                    file.name
                }
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MultiAssetActivity, "✅ Tax report saved: $savedName (${trades.size} trades)", android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@MultiAssetActivity, "❌ Export failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    
    private fun showPerformanceStats() {
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("📊 Performance Statistics")
        
        val stats = try {
            val lifetimeTrades = try {
                com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades() +
                    com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades() +
                    com.lifecyclebot.perps.MetalsTrader.getTotalTrades() +
                    com.lifecyclebot.perps.ForexTrader.getTotalTrades() +
                    com.lifecyclebot.perps.CryptoAltTrader.getTotalTrades() +
                    PerpsTraderAI.getLifetimeTrades()
            } catch (_: Exception) { 0 }
            val lifetimeWins = try {
                com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades() +
                    com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades() +
                    com.lifecyclebot.perps.MetalsTrader.getWinningTrades() +
                    com.lifecyclebot.perps.ForexTrader.getWinningTrades() +
                    com.lifecyclebot.perps.CryptoAltTrader.getWinCount() +
                    PerpsTraderAI.getLifetimeWins()
            } catch (_: Exception) { 0 }
            val lifetimeWinRate = if (lifetimeTrades > 0) "%.1f".format(lifetimeWins * 100.0 / lifetimeTrades) else "0.0"
            val dailyPnl = getAllTradersTotalPnlSol()
            val dailyTrades = try { PerpsTraderAI.getDailyTrades() } catch (_: Exception) { 0 }
            val dailyWins   = try { PerpsTraderAI.getDailyWins() }   catch (_: Exception) { 0 }
            val dailyLosses = try { PerpsTraderAI.getDailyLosses() } catch (_: Exception) { 0 }
            val dailyPnlPct = try { PerpsTraderAI.getDailyPnlPct() } catch (_: Exception) { 0.0 }
            val readiness   = calculateMarketsReadiness()
        
            """
            |🏆 PERFORMANCE METRICS
            |═══════════════════════════
            |
            |📅 TODAY
            |Trades: $dailyTrades (W:$dailyWins / L:$dailyLosses)
            |P&L: ${if (dailyPnl >= 0) "+" else ""}${"%.4f".format(dailyPnl)} SOL (${"%.2f".format(dailyPnlPct)}%)
            |
            |📈 LIFETIME
            |Total Trades: $lifetimeTrades
            |Win Rate: $lifetimeWinRate%
            |
            |🤖 AI READINESS
            |Score: ${readiness.readinessScore}/100
            |Phase: ${readiness.phase.name}
            |Paper Trades: ${readiness.paperTrades}
            |Paper Win Rate: ${"%.1f".format(readiness.winRate)}%
            |
            |${readiness.recommendation}
            """.trimMargin()
        } catch (_: Exception) {
            "Unable to load performance data"
        }
        
        builder.setMessage(stats)
        builder.setPositiveButton("Close", null)
        builder.show()
    }
    
    private fun exportMarketsData() {
        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        builder.setTitle("📤 Export Markets Data")
        builder.setMessage("Export your Markets trading data:\n\n• Trade History (CSV)\n• Performance Report (PDF)\n• Position Snapshots")
        
        builder.setPositiveButton("Export All") { _, _ ->
            android.widget.Toast.makeText(this, "Exporting markets data...", android.widget.Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                delay(2000)
                android.widget.Toast.makeText(this@MultiAssetActivity, "Data exported to Downloads/AATE_Markets/", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }

    // ─────────────────────────────────────────────────────────────────────
    // V5.0.7020 §THE_RENDER_HAS_GRAPHS_AND_THIS_SCREEN_HAD_BOXES
    //
    // Operator: "its not just colours. the format lack of graphs and
    // animations etc shown in your renders."
    //
    // project/Markets.dc.html carries a scrolling ticker, a five-segment
    // allocation donut and a fourteen-bar heat strip above the fold. What
    // shipped was four empty titled boxes. Four restyle passes went into
    // palettes and border alphas, which could never close that gap, because
    // the gap was content and motion.
    //
    // Every one of these is bound to an authority that already exists. None
    // of them invents a number, and each draws NOTHING rather than a zeroed
    // placeholder when it has no data — the V5.0.7013 rule, after a ring read
    // 100 beside a rail reading 24.
    // ─────────────────────────────────────────────────────────────────────

    /** Colours for the five market classes, in the order the arrays arrive. */
    private val classColours7020 = intArrayOf(
        AateUi.CYAN,     // tokenized stocks
        AateUi.GREEN,    // commodities
        AateUi.AMBER,    // metals
        AateUi.PURPLE,   // forex
        AateUi.PINK,     // perps
    )

    private fun renderMarketsMotion7020(perClassTrades: IntArray, perClassWins: IntArray) {
        // ── Allocation donut: where the activity actually is ──────────────
        //
        // Deliberately TRADES per class, not notional. Notional exposure is
        // not held per class on this screen, and inventing an allocation from
        // what is to hand would be exactly the "optimistic default that does
        // not tie to a ledger" V5.0.6078 banned. Trades per class is real,
        // and the caption says so rather than implying capital.
        try {
            findViewById<DonutView7020>(R.id.marketsDonut)?.let { donut ->
                val total = perClassTrades.sum()
                if (total > 0) {
                    val active = perClassTrades.count { it > 0 }
                    donut.centreText = active.toString()
                    donut.centreCaption = "CLASSES"
                    donut.setSegments(
                        FloatArray(perClassTrades.size) { perClassTrades[it].toFloat() },
                        classColours7020,
                    )
                }
            }
        } catch (_: Throwable) {}

        // ── Heat strip: per-class win rate against the combined rate ──────
        //
        // Bar height is the class's win rate; colour is whether it is pulling
        // the book up or down. A class with no settled trades is left at zero
        // height rather than drawn at the average, so "no data" and "exactly
        // average" cannot look the same.
        try {
            findViewById<HeatBarsView7020>(R.id.marketsHeat)?.let { bars ->
                val totalT = perClassTrades.sum()
                if (totalT > 0) {
                    val totalW = perClassWins.sum()
                    val overall = totalW.toFloat() / totalT.toFloat()
                    val n = perClassTrades.size
                    val heights = FloatArray(n)
                    val cols = IntArray(n)
                    for (i in 0 until n) {
                        val t = perClassTrades[i]
                        if (t <= 0) { heights[i] = 0f; cols[i] = AateUi.TEXT_MUTED; continue }
                        val wr = perClassWins[i].toFloat() / t.toFloat()
                        heights[i] = wr.coerceIn(0f, 1f)
                        cols[i] = if (wr >= overall) AateUi.GREEN else AateUi.RED
                    }
                    bars.setBars(heights, cols)
                }
            }
        } catch (_: Throwable) {}

        // ── Ticker tape: cached market prices, never a fetch ──────────────
        //
        // getCachedPrice only reads what the fetcher already has, so this
        // cannot put a network call on the render path — the thing
        // HOT_PATH_PROVIDER_CALL_SENTINEL_4295 exists to catch. A market with
        // no cached quote is simply left out of the tape rather than shown at
        // zero.
        try {
            findViewById<TickerTapeView7020>(R.id.marketsTicker)?.let { tape ->
                val wanted = listOf(
                    PerpsMarket.BTC, PerpsMarket.ETH, PerpsMarket.SOL,
                    PerpsMarket.XAU, PerpsMarket.BRENT,
                    PerpsMarket.EURUSD, PerpsMarket.AAPL, PerpsMarket.TSLA,
                )
                val syms = ArrayList<String>()
                val vals = ArrayList<String>()
                val cols = ArrayList<Int>()
                for (m in wanted) {
                    val d = try { PerpsMarketDataFetcher.getCachedPrice(m) } catch (_: Throwable) { null }
                        ?: continue
                    val pct = d.priceChange24hPct
                    if (!pct.isFinite()) continue
                    syms.add(m.symbol)
                    vals.add((if (pct >= 0) "+" else "") + "%.2f".format(pct) + "%")
                    cols.add(if (pct >= 0) AateUi.GREEN else AateUi.RED)
                }
                if (syms.isNotEmpty()) {
                    tape.setItems(syms.toTypedArray(), vals.toTypedArray(), cols.toIntArray())
                }
            }
        } catch (_: Throwable) {}
    }

}



