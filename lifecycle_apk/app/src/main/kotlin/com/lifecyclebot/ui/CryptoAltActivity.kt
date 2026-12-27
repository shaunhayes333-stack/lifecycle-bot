package com.lifecyclebot.ui

import com.lifecyclebot.data.ConfigStore
import com.lifecyclebot.engine.BotService
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.RuntimeConfigOverlay
import com.lifecyclebot.engine.RuntimeModeAuthority
import com.lifecyclebot.engine.ToxicModeCircuitBreaker
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil.load
import coil.transform.CircleCropTransformation
import com.lifecyclebot.R
import com.lifecyclebot.engine.OpenPnlSanity
import com.lifecyclebot.engine.RunTracker30D
import com.lifecyclebot.engine.UniversalBridgeEngine
import com.lifecyclebot.engine.ShadowLearningEngine
import com.lifecyclebot.engine.TreasuryManager
import com.lifecyclebot.engine.CyclicTradeEngine
import com.lifecyclebot.engine.AICrossTalk
import com.lifecyclebot.engine.AdaptiveLearningEngine
import com.lifecyclebot.engine.BehaviorLearning
import com.lifecyclebot.collective.CollectiveLearning
import com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI
import com.lifecyclebot.v4.meta.CrossTalkFusionEngine
import com.lifecyclebot.perps.PerpsLearningBridge
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.perps.CryptoAltScannerAI
import com.lifecyclebot.perps.CryptoAltTrader
import com.lifecyclebot.perps.DynamicAltTokenRegistry
import com.lifecyclebot.perps.DynamicAltTokenRegistry.DynToken
import com.lifecyclebot.perps.DynamicAltTokenRegistry.SortMode
import com.lifecyclebot.perps.PerpsMarket
import com.lifecyclebot.perps.PerpsMarketDataFetcher
import com.lifecyclebot.perps.WatchlistEngine
import com.lifecyclebot.v3.scoring.BlueChipTraderAI
import com.lifecyclebot.v3.scoring.FluidLearningAI
import com.lifecyclebot.v3.scoring.ManipulatedTraderAI
import com.lifecyclebot.v3.scoring.MoonshotTraderAI
import com.lifecyclebot.v3.scoring.QualityTraderAI
import com.lifecyclebot.v3.scoring.ShitCoinExpress
import com.lifecyclebot.v3.scoring.ShitCoinTraderAI
import com.lifecyclebot.network.BirdeyeApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** Display the saved buy switch independently of scanner health. Neither grants a trade. */
internal data class CryptoEntryPanel9764(
    val allowLive: Boolean,
    val paper: Boolean,
    val botRunning: Boolean,
    val scannerHealthy: Boolean,
    val hasRuntime: Boolean,
    val autoTrade: Boolean,
    val paused: Boolean,
    val consistent: Boolean,
    val epoch: Long,
) {
    val status: String get() = when {
        !botRunning -> "AATE stopped"
        !hasRuntime -> "Meme & Markets off"
        !consistent -> "Mode changing"
        !scannerHealthy -> "Scanner inactive"
        paper -> "Paper study"
        !allowLive -> "Live buys off"
        !autoTrade -> "Auto trade off"
        paused -> "Entries paused"
        else -> "Scanning"
    }

    val mode: String get() = if (!consistent) "SYNC" else if (paper) "PAPER" else "LIVE"

    // A dialog left open across a restart or book change must be confirmed again.
    fun acceptsConfirmation(current: CryptoEntryPanel9764): Boolean =
        !allowLive && !current.allowLive && consistent && current.consistent &&
            paper == current.paper && epoch == current.epoch
}

internal fun cryptoEntryPanel9764(ctx: android.content.Context): CryptoEntryPanel9764 {
    val cfg = ConfigStore.load(ctx)
    val mode = RuntimeModeAuthority.current()
    val paper = mode.authority == RuntimeModeAuthority.Mode.PAPER
    return CryptoEntryPanel9764(
        allowLive = cfg.cryptoAltsEnabled,
        paper = paper,
        botRunning = BotService.isRuntimeActive() && !BotService.stopInProgress && !BotService.isShuttingDown,
        scannerHealthy = CryptoAltTrader.isHealthy(),
        hasRuntime = cfg.memeTraderEnabled || cfg.marketsTraderEnabled,
        autoTrade = cfg.autoTrade && mode.autoTrade,
        paused = !paper && (RuntimeConfigOverlay.isTradingPaused() || RuntimeConfigOverlay.isPreAuthDisabled() ||
            ToxicModeCircuitBreaker.currentEntryPause().active),
        consistent = cfg.paperMode == paper && RuntimeModeAuthority.detectDesync() == null,
        epoch = mode.bookEpoch9553,
    )
}

/**
 * ═══════════════════════════════════════════════════════════════════════
 * CRYPTO ALTS ACTIVITY — V4.0  (Dynamic Token Universe)
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Displays ALL discovered alt tokens via DynamicAltTokenRegistry:
 *   • DexScreener boosted + latest profiles (live)
 *   • DexScreener keyword search (rotating 33 keywords)
 *   • CoinGecko top 500 by volume + trending 10
 *   • Jupiter verified strict token list (all Solana tokens with metadata)
 *   • Static PerpsMarket enum (56 tokens, always present)
 *
 * Total: potentially thousands of tokens, auto-refreshed every 5 minutes.
 *
 * Scanner tab: search + sort + sector filter, paginated list (50/page)
 * New tab: tokens discovered in last 24h
 * Trending tab: CoinGecko + boosted spotlight
 * Positions + Settings remain as before.
 */
class CryptoAltActivity : AppCompatActivity() {

    // ─── Palette ─────────────────────────────────────────────────────────────
    //
    // V5.0.7013 — bound to AateUi, which is bound to res/values/colors.xml.
    //
    // This screen carried its own fifteen-colour scheme, invented before there
    // was a design system and never revisited. It is the single largest reason
    // the operator reported the restyle "kind of landed": the Crypto Alts tabs
    // are ~470 addView calls that all read THESE constants, so retuning
    // colors.xml and the drawables could not touch one pixel of them. The
    // screen kept a warmer purple, a mint green and a near-black ground while
    // every XML screen moved to the render's palette.
    //
    // Same names, same call sites, now the same colours as the rest of the app.
    private val bg      = AateUi.BG
    private val card    = AateUi.SURFACE
    private val card2   = AateUi.SURFACE_2
    private val divBg   = AateUi.SURFACE_3
    private val white   = AateUi.TEXT
    private val muted   = AateUi.TEXT_MUTED
    private val green   = AateUi.GREEN
    private val red     = AateUi.RED
    private val amber   = AateUi.AMBER
    private val purple  = AateUi.PURPLE_BRIGHT
    private val blue    = AateUi.BLUE
    private val teal    = AateUi.CYAN
    private val pink    = AateUi.PINK
    private val orange  = 0xFFFB923C.toInt()
    private val indigo  = AateUi.PURPLE
    private val sdf     = SimpleDateFormat("MMM dd HH:mm", Locale.US)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    // ─── Views ───────────────────────────────────────────────────────────────
    private lateinit var progressBar : ProgressBar
    private lateinit var llContent   : LinearLayout
    private lateinit var tabScanner  : TextView
    private lateinit var tabWatchlist: TextView
    private lateinit var tabPositions: TextView
    private lateinit var tabSettings : TextView

    // Hero
    private lateinit var tvHeroBalance : TextView
    private lateinit var tvHeroPnl     : TextView
    private lateinit var tvHeroWinRate : TextView
    private lateinit var tvHeroTrades  : TextView
    private lateinit var tvHeroPhase   : TextView

    // Bottom bar + Brain + Wallet (mirrors MainActivity)
    private lateinit var swipeRefresh       : SwipeRefreshLayout
    private lateinit var btnToggle          : Button
    private lateinit var tvBotStatus        : TextView
    private lateinit var statusDot          : PulseDotView7009
    private lateinit var tvMode             : TextView
    private lateinit var tvAutoMode         : TextView
    private lateinit var pbBrainProgress    : ProgressBar
    private lateinit var tvWalletShort      : TextView
    private lateinit var tvWalletDot        : View

    // State
    private var settingsEntryPanel9764: CryptoEntryPanel9764? = null
    private var savingEntrySwitch9764 = false
    private var currentTab       = 0
    private var scannerSortMode  = SortMode.QUALITY
    private var scannerSector    = "All"
    private var scannerSearch    = ""
    private var scannerPage      = 0
    // V5.0.6905 — was 75. Each rendered page rebuilds PAGE_SIZE rows PLUS
    // PAGE_SIZE dividers from scratch, so 75 meant 150 view inflations with
    // full text measurement per render. Operator 5.0.6899 measured the result:
    // stall=27.5% of uptime, maxFrameGap=59454ms, with
    // CryptoAltActivity.renderTokenList and buildDynTokenRow as the top two
    // blocking sites. 25 keeps the list useful (pagination is unchanged, there
    // are simply more pages) at a third of the view churn.
    private val PAGE_SIZE        = 25

    // V5.0.6373 — CONTENT-DIFF SKIP for renderTokenList (source-of-creation
    // ANR cure). Operator snapshot ranked CryptoAltActivity.buildDynTokenRow
    // at lines 542 / 621 / 1322 as top main-thread blockers. UiRefreshGate
    // already 1 Hz-throttles the invocation, but the full rebuild fires
    // every tick even when the underlying token page/sort/filter did not
    // change (e.g. the scanner is idle between ticks). Skip when the hash
    // of the current page snapshot equals the previously rendered hash so
    // steady-state scanning stops rebuilding LinearLayouts on Main. Cache
    // key includes tab + sort + sector + search + page so any operator
    // interaction still forces a fresh render.
    private var lastRenderedTokenListHash: Long = Long.MIN_VALUE

    // ═══════════════════════════════════════════════════════════════════════════
    // LIFECYCLE
    // ═══════════════════════════════════════════════════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crypto_alt)
        supportActionBar?.hide()

        llContent    = findViewById(R.id.llCryptoAltContent)
        progressBar  = findViewById(R.id.progressCryptoAlt)
        tabScanner   = findViewById(R.id.tabCryptoAltScanner)
        tabWatchlist = findViewById(R.id.tabCryptoAltWatchlist)
        tabPositions = findViewById(R.id.tabCryptoAltPositions)
        tabSettings  = findViewById(R.id.tabCryptoAltSettings)

        // New elements matching main AATE layout
        swipeRefresh    = findViewById(R.id.swipeRefreshCryptoAlt)
        btnToggle       = findViewById(R.id.btnToggleCryptoAlt)
        tvBotStatus     = findViewById(R.id.tvBotStatusCryptoAlt)
        statusDot       = findViewById(R.id.statusDotCryptoAlt)
        tvMode          = findViewById(R.id.tvModeCryptoAlt)
        tvAutoMode      = findViewById(R.id.tvAutoModeCryptoAlt)
        pbBrainProgress = findViewById(R.id.pbBrainProgressCryptoAlt)
        tvWalletShort   = findViewById(R.id.tvWalletShortCryptoAlt)
        tvWalletDot     = findViewById(R.id.tvWalletDotCryptoAlt)

        WatchlistEngine.init(applicationContext)
        // V5.9.2: BlueChipTraderAI requires init() for SharedPreferences — without it getStats() NPEs
        try { BlueChipTraderAI.init(applicationContext) } catch (_: Exception) {}

        // Self-init: ensure CryptoAltTrader is ready even if BotService hasn't started it
        if (!CryptoAltTrader.isRunning()) {
            try { CryptoAltTrader.init(applicationContext) } catch (_: Exception) {}
        }
        // V5.9.1: Sync real wallet balance immediately on open
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (RuntimeModeAuthority.isLive()) {
                    // Live mode — always fetch real on-chain balance
                    val sol = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                    if (sol > 0.0) {
                        CryptoAltTrader.updateLiveBalance(sol)
                        ErrorLogger.info("CryptoAltActivity", "Synced live wallet: ${"%.4f".format(sol)} SOL")
                    }
                } else {
                    // Paper mode — only set fallback if genuinely zero (never been set)
                    if (CryptoAltTrader.getBalance() <= 0.0) {
                        CryptoAltTrader.setBalance(5.0) // Real paper default matches BotConfig default
                    }
                }
            } catch (e: Exception) {
                ErrorLogger.warn("CryptoAltActivity", "Balance sync error: ${e.message}")
            }
            withContext(Dispatchers.Main) {
                if (::tvHeroBalance.isInitialized) refreshHeroStats()
            }
        }
        // Restore Markets FluidLearning counters from prefs so UI never shows "INIT"
        try { FluidLearningAI.initMarketsPrefs(applicationContext) } catch (_: Exception) {}

        // Seed static tokens immediately so scanner isn't blank on first open
        DynamicAltTokenRegistry.seedStaticTokens()

        findViewById<View>(R.id.btnCryptoAltBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnCryptoAltScan).setOnClickListener {
            // V5.9.1: Force fresh discovery — bypasses TTL so button always works
            val btn = it
            btn.isEnabled = false
            btn.alpha = 0.5f
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    DynamicAltTokenRegistry.forceDiscoveryCycle()
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.error("CryptoAltActivity", "Scan error: ${e.message}", e)
                }
                withContext(Dispatchers.Main) {
                    btn.isEnabled = true
                    btn.alpha = 1.0f
                    buildFullDashboard()
                    android.widget.Toast.makeText(this@CryptoAltActivity, "🔄 Universe refreshed: ${DynamicAltTokenRegistry.getTokenCount()} tokens", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        findViewById<View>(R.id.btnCryptoAltAdd).setOnClickListener { showAddToWatchlistDialog() }

        tabScanner.setOnClickListener   { selectTab(0) }
        tabWatchlist.setOnClickListener { selectTab(1) }
        tabPositions.setOnClickListener { selectTab(2) }
        tabSettings.setOnClickListener  { selectTab(3) }

        // Swipe-to-refresh
        swipeRefresh.setColorSchemeColors(AateUi.PURPLE_BRIGHT, AateUi.PURPLE)
        swipeRefresh.setOnRefreshListener {
            // V5.9.1: Force bypass TTL on pull-to-refresh too
            lifecycleScope.launch(Dispatchers.IO) {
                try { DynamicAltTokenRegistry.forceDiscoveryCycle() } catch (_: Exception) {}
                withContext(Dispatchers.Main) {
                    buildFullDashboard()
                    swipeRefresh.isRefreshing = false
                    android.widget.Toast.makeText(this@CryptoAltActivity, "🔄 ${DynamicAltTokenRegistry.getTokenCount()} tokens loaded", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Wallet pill tap → show wallet info
        findViewById<View>(R.id.btnWalletTopCryptoAlt).setOnClickListener {
            refreshWalletCapacityAsync()
        }

        // Brain indicator tap → show learning details
        findViewById<View>(R.id.brainContainerCryptoAlt).setOnClickListener {
            showReadinessDetailDialog()
        }

        buildFullDashboard()
        updateBottomBar()
        updateBrainIndicator()
        updateWalletPill()
        startAutoRefresh()

        // V5.9.495p — operator: "full live buy and sell forensics as well
        // attached to its stop start button". Inject a "🔬 Live Forensics"
        // FAB that opens the same LiveTradeLogActivity used by the meme
        // trader. MarketsLiveExecutor now writes BUY_QUOTE_TRY /
        // BUY_VERIFIED_LANDED / BUY_FAILED / SELL_VERIFY_SOL_RETURNED /
        // SELL_FAILED events with traderTag="PERPS_CRYPTOALT" so this
        // view shows end-to-end crypto-alt activity.
        try {
            val fab = android.widget.TextView(this).apply {
                text = "🔬 Live Forensics"
                setTextColor(AateUi.TEXT)
                textSize = 12f
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                setBackgroundColor(AateUi.PURPLE_BRIGHT)
                val pad = (10 * resources.displayMetrics.density).toInt()
                setPadding(pad + pad / 2, pad / 2 + 2, pad + pad / 2, pad / 2 + 2)
                elevation = 12f * resources.displayMetrics.density
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    startActivity(android.content.Intent(this@CryptoAltActivity, LiveTradeLogActivity::class.java))
                }
            }
            val flp = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = android.view.Gravity.BOTTOM or android.view.Gravity.END
                val mPx = (16 * resources.displayMetrics.density).toInt()
                rightMargin = mPx
                bottomMargin = (96 * resources.displayMetrics.density).toInt()
            }
            val rootDecor = window.decorView as? android.view.ViewGroup
            rootDecor?.addView(fab, flp)
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.warn("CryptoAltActivity", "Forensics FAB inject failed: ${e.message}")
        }

        // Kick off first discovery cycle in background
        lifecycleScope.launch(Dispatchers.IO) {
            DynamicAltTokenRegistry.runDiscoveryCycle()
            withContext(Dispatchers.Main) {
                if (currentTab == 0) buildFullDashboard()
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // AUTO REFRESH
    // ═══════════════════════════════════════════════════════════════════════════

    private fun startAutoRefresh() {
        // Fast refresh: hero stats + live PnL on active tab every 10s
        lifecycleScope.launch {
            while (isActive) {
                delay(10_000L)
                withContext(Dispatchers.Main) {
                    if (::tvHeroBalance.isInitialized) refreshHeroStats()
                    updateBottomBar()
                    updateBrainIndicator()
                    updateWalletPill()
                    val hasOpenPos = CryptoAltTrader.getAllPositions().any { it.closeTime == null }
                    when {
                        currentTab == 2                      -> selectTab(2)      // positions always
                        hasOpenPos && currentTab in 0..1     -> buildTabContent() // scanner/watchlist: live PnL
                    }
                }
            }
        }
        // Discovery cycle every 5 min
        lifecycleScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(5 * 60_000L)
                DynamicAltTokenRegistry.runDiscoveryCycle()
                withContext(Dispatchers.Main) {
                    if (currentTab == 0) buildTabContent()
                }
            }
        }
    }

    private fun refreshHeroStats() {
        // V5.9.1: Keep live balance in sync — fetch wallet in background, update when ready
        if (RuntimeModeAuthority.isLive()) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val sol = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                    if (sol > 0.0) CryptoAltTrader.updateLiveBalance(sol)
                } catch (_: Exception) {}
                withContext(Dispatchers.Main) { applyHeroStats() }
            }
        } else {
            applyHeroStats()
        }
    }

    private fun applyHeroStats() {
        // V5.9.5: reads from FluidLearning shared pool — same balance as main AATE
        //
        // V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR — prefer
        //   the revision-tracked JournalEconomicAuthority6616 cashSol so
        //   this hero, the Meme hero, and the Markets hero all render
        //   the same journal revision. CryptoAltTrader.getBalance()
        //   already delegates to PaperCapitalAuthority6577 in paper
        //   mode, so the fallback preserves live-mode behaviour.
        val isLive = RuntimeModeAuthority.isLive()
        val unified = if (!isLive) try {
            com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("CRYPTO")
        } catch (_: Throwable) { null } else null
        val bal = if (isLive) CryptoAltTrader.getBalance() else unified?.cashSol ?: 0.0
        val equity = if (isLive) bal else unified?.equitySol ?: bal
        val performance = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
            com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.CRYPTO,
            if (isLive) "live" else "paper",
        )
        val pnl    = performance.realizedPnlSol ?: 0.0
        val wr     = performance.winRate
        val trades = performance.trades
        val phase  = getPhaseLabel()
        // V5.9.5: Show USD as main balance
        val solUsdPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85
        // V5.0.7392 — the shared snapshot decides availability (ledger renders
        // while reconciliation is pending); this screen no longer re-derives it.
        val paperSafe = isLive || unified?.accountAvailable == true
        val performanceSafe = performance.realizedPnlSol != null
        // V5.0.6830 §HERO_BINDING_PARITY — see line ~927 for the full note.
        //   Suppress ACCOUNTING ERROR when the ledger already reports a
        //   credible positive balance; reconciler catches up in-background.
        val hasCredibleBalance6830 = try { bal > 0.0 && bal.isFinite() } catch (_: Throwable) { false }
        val displayReady6830 = paperSafe || hasCredibleBalance6830
        val warmup7392 = !isLive && (unified == null ||
            unified.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.WARMUP)
        tvHeroBalance.text = if (!displayReady6830 && warmup7392) "LOADING…"
            else if (!displayReady6830) "ACCOUNTING ERROR"
            else if (solUsdPrice >= 50.0) "$${"%,.0f".format(bal * solUsdPrice)}"
            else "◎ ${"%.4f".format(bal)}"
        tvHeroBalance.contentDescription = if (!displayReady6830) unified?.forensicLine
            ?: "Paper accounting has not reconciled. Balance withheld."
        else "Cash ${"%.4f".format(bal)} SOL, equity ${"%.4f".format(equity)} SOL"
        val pnlUsdText8418 = if (solUsdPrice > 0.0) "${if (pnl >= 0) "+" else ""}$${"%.2f".format(pnl * solUsdPrice)}" else "$—"
        tvHeroPnl.text     = if (performanceSafe || hasCredibleBalance6830) "$pnlUsdText8418 (${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)} SOL)" else "ACCOUNT UNAVAILABLE"
        tvHeroPnl.setTextColor(if (pnl >= 0) green else red)
        tvHeroWinRate.text = "${"%.1f".format(wr)}% WR"
        // V5.9.358 — show W/L/S breakdown so the previous "62% WR / -13 SOL"
        // data drift cannot hide again. The WR shown above now uses the
        // honest contract: wins (≥1%) / decisive (wins + losses).
        val wins = performance.wins
        val losses = performance.losses
        val scratches = performance.scratches
        tvHeroTrades.text  = "$trades · ${wins}W / ${losses}L / ${scratches}S"
        tvHeroPhase.text   = phase
        tvHeroPhase.setTextColor(phaseColor(phase))
        // V5.0.6616 §HERO_BALANCE_RENDER + PARITY PROBE.
        try {
            com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                .recordHeroRender("CRYPTO", bal, equity)
            // V5.0.7807 — the 6616 authority is PAPER-only; in live mode `bal`
            // is the live wallet and was probed against the paper snapshot
            // (guaranteed HERO_JOURNAL_PARITY_FAIL_CRYPTO_6616). Probe only a
            // painted paper account. Field Manual L403: verify system mode.
            if (!isLive && displayReady6830 && unified != null) com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                .probeHeroBinding("CRYPTO", bal, equity, unified)
        } catch (_: Throwable) {}
    }

    private fun refreshWalletCapacityAsync() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val wallet = com.lifecyclebot.engine.WalletManager.getWallet() ?: return@launch
                val cap    = UniversalBridgeEngine.scanWalletCapacity(wallet)
                withContext(Dispatchers.Main) {
                    val msg = "💼 \$${cap.totalUsdValue.let { "%.0f".format(it) }} across ${cap.allBalances.size} tokens"
                    Toast.makeText(this@CryptoAltActivity, msg, Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {}
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // BOTTOM BAR, BRAIN INDICATOR, WALLET PILL — mirrors MainActivity
    // ═══════════════════════════════════════════════════════════════════════════

    private fun updateBottomBar() {
        val state = cryptoEntryPanel9764(applicationContext)
        val open = CryptoAltTrader.getAllPositions().count { it.closeTime == null }
        statusDot.setStatus(state.botRunning && state.scannerHealthy)
        tvBotStatus.text = "${state.status} · $open open"
        tvBotStatus.setTextColor(if (state.botRunning && state.scannerHealthy) green else muted)
        tvMode.text = state.mode
        tvMode.setTextColor(if (state.paper || !state.consistent) amber else green)
        tvAutoMode.text = if (state.autoTrade) "AUTO" else "AUTO OFF"
        btnToggle.text = when {
            savingEntrySwitch9764 -> "Saving…"
            state.allowLive -> "Disable live crypto buys"
            else -> "Allow live crypto buys"
        }
        btnToggle.isEnabled = !savingEntrySwitch9764
        btnToggle.backgroundTintList = android.content.res.ColorStateList.valueOf(if (state.allowLive) red else purple)
        btnToggle.setOnClickListener { requestEntries9764(!state.allowLive) }
        if (currentTab == 3 && settingsEntryPanel9764 != state) selectTab(3)
    }

    private fun requestEntries9764(enable: Boolean) {
        if (savingEntrySwitch9764) return
        val shown = cryptoEntryPanel9764(applicationContext)
        if (shown.allowLive == enable) {
            updateBottomBar()
            return
        }
        if (!enable) {
            saveEntries9764(false, shown)
            return
        }
        if (!shown.consistent) {
            Toast.makeText(this, "Wait for AATE to finish changing mode.", Toast.LENGTH_LONG).show()
            updateBottomBar()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Allow live crypto buys?")
            .setMessage("AATE is in ${shown.mode} mode. This setting stays on across restarts. " +
                "When AATE runs in LIVE with auto trade on, the crypto trader can spend real SOL. " +
                "You can lose the entire amount. This switch leaves the global mode and all limits unchanged.")
            .setPositiveButton("Allow live buys") { _, _ -> saveEntries9764(true, shown) }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { if (!savingEntrySwitch9764 && !isFinishing && !isDestroyed) updateBottomBar() }
            .show()
    }

    private fun saveEntries9764(enable: Boolean, shown: CryptoEntryPanel9764) {
        if (savingEntrySwitch9764) return
        savingEntrySwitch9764 = true
        btnToggle.isEnabled = false
        val ctx = applicationContext
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (enable && !shown.acceptsConfirmation(cryptoEntryPanel9764(ctx))) {
                        return@withContext "AATE changed. Review the current settings and try again."
                    }
                    ConfigStore.saveCryptoEntries9764(ctx, enable)
                    check(ConfigStore.load(ctx).cryptoAltsEnabled == enable)
                    // Service owns the scanner and exit monitor, including when new live buys are off.
                    if (BotService.isRuntimeActive() && !BotService.isShuttingDown)
                        CryptoAltTrader.reapplySettings9764(ctx)
                    if (enable) "Live crypto permission saved." else "New live crypto buys disabled."
                }
                Toast.makeText(this@CryptoAltActivity, result, Toast.LENGTH_LONG).show()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@CryptoAltActivity, "Check the live crypto setting. Update could not be verified.", Toast.LENGTH_LONG).show()
            } finally {
                savingEntrySwitch9764 = false
                if (!isFinishing && !isDestroyed) updateBottomBar()
            }
        }
    }

    private fun updateBrainIndicator() {
        val progress = com.lifecyclebot.perps.crypto.brain.CryptoBrain.progressPct()
        pbBrainProgress.progress = progress.coerceIn(0, 100)
    }

    private fun updateWalletPill() {
        val wallet = WalletManager.getWallet()
        if (wallet != null) {
            val addr = wallet.publicKeyB58
            tvWalletShort.text = "${addr.take(4)}..${addr.takeLast(4)}"
            tvWalletShort.setTextColor(AateUi.GREEN)
            tvWalletDot.setBackgroundResource(R.drawable.dot_green)
        } else {
            tvWalletShort.text = "Connect"
            tvWalletShort.setTextColor(AateUi.TEXT_MUTED)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // FULL DASHBOARD
    // ═══════════════════════════════════════════════════════════════════════════

    private fun formatMcap(usd: Double): String = when {
        usd >= 1_000_000 -> "$%.2fM".format(usd / 1_000_000)
        usd >= 1_000     -> "$%.1fK".format(usd / 1_000)
        else             -> "$%.0f".format(usd)
    }


    // V5.0.4479 — open-position display/wallet correspondence guard.
    // Display only. Keeps raw marks unless an extreme feed-price gain
    // contradicts market-cap basis, preventing phantom +2000% panel gains from
    // being shown as wallet-realizable moments before a quote lands at a loss.
    private fun uiComparableOpenPrice4479(mint: String, entryPrice: Double, entryMcapUsd: Double = 0.0): Double {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
        val raw: Double = try { ts?.ref?.takeIf { it > 0.0 && it.isFinite() } } catch (_: Throwable) { null }
            ?: entryPrice
        if (entryPrice <= 0.0 || raw <= 0.0 || !entryPrice.isFinite() || !raw.isFinite()) return entryPrice
        val currentMcap = try { ts?.lastMcap?.takeIf { it > 0.0 && it.isFinite() } } catch (_: Throwable) { null }
        if (entryMcapUsd > 0.0 && currentMcap != null) {
            val rawGain = ((raw - entryPrice) / entryPrice) * 100.0
            val mcapGain = ((currentMcap - entryMcapUsd) / entryMcapUsd) * 100.0
            val contradiction = kotlin.math.abs(rawGain - mcapGain) >= 250.0 && kotlin.math.abs(rawGain) >= 500.0
            val oppositeSign = (rawGain > 250.0 && mcapGain < 0.0) || (rawGain < -80.0 && mcapGain > 250.0)
            if (contradiction || oppositeSign) {
                val comparable = entryPrice * (currentMcap / entryMcapUsd)
                if (comparable > 0.0 && comparable.isFinite()) {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_POSITION_UI_BASIS_REBASED_4479")
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "OPEN_POSITION_UI_BASIS_REBASED_4479",
                            "mint=${mint.take(10)} rawGain=${"%.1f".format(rawGain)} mcapGain=${"%.1f".format(mcapGain)} raw=$raw comparable=$comparable entry=$entryPrice entryMcap=${entryMcapUsd.toInt()} currentMcap=${currentMcap.toInt()} action=display_only_wallet_correspondence"
                        )
                    } catch (_: Throwable) {}
                    return comparable
                }
            }
        }
        return raw
    }

    private fun uiGainPct4479(entryPrice: Double, currentPrice: Double): Double =
        if (entryPrice > 0.0 && currentPrice > 0.0) OpenPnlSanity.inspect(entryPrice, currentPrice, context = "CryptoAltActivity.uiGainPct4479_6038", emit = false).takeIf { it.ok }?.pnlPct ?: 0.0 else 0.0

    private fun buildFullDashboard() {
        llContent.removeAllViews()
        // V5.9.5: each section wrapped so one crash shows error label instead of killing app
        fun safe(name: String, block: () -> Unit) {
            try { block() } catch (e: Exception) {
                android.util.Log.e("CryptoAltAct", "CRASH ${'$'}name: ${'$'}{e.message}", e)
                try {
                    llContent.addView(tv("\u26a0\ufe0f ${'$'}name: ${'$'}{e.javaClass.simpleName}: ${'$'}{e.message?.take(80)}",
                        10f, AateUi.RED).apply { setPadding(16,4,16,4) })
                } catch (_: Exception) {}
            }
        }
        safe("HeroSection")       { buildHeroSection() }
        when (currentTab) {
            0 -> {
                safe("ReadinessTile")     { buildReadinessTile() }
                safe("ProofRunTile")      { buildProofRunTile() }
                safe("ModuleIconGrid")    { buildModuleIconGrid() }
                safe("TopStatusBar")      { buildTopStatusBar() }
                safe("TreasuryTierPanel") { buildTreasuryTierPanel() }
                safe("CyclicRingPanel")    { buildCyclicRingPanel() }
                // V5.9.240: Meme trader tiles — were defined but never wired in
                safe("ShitCoinTile")      { buildShitCoinTile() }
                safe("ExpressTile")       { buildExpressTile() }
                safe("MoonshotTile")      { buildMoonshotTile() }
                // V5.0.7235 §UI_HEALTH_PANEL — surface the 7229/7230/7231/6835/
                //   7232 counters as a monospace card so the operator can see
                //   the recovery without a full pipeline-health log pull.
                safe("RuntimeHealth7235") { buildRuntimeHealthPanel7235() }
                safe("OpenPositions")     { buildOpenPositionsPanel() }
                safe("TabContent")        { buildTabContent() }
            }
            1 -> safe("TabContent") { buildTabContent() }
            2 -> safe("TabContent") { buildTabContent() }
            else -> safe("TabContent") { buildTabContent() }
        }
    }



    // ═══════════════════════════════════════════════════════════════════════════
    // HERO
    // ═══════════════════════════════════════════════════════════════════════════

    // ═══════════════════════════════════════════════════════════════════════════
    // TOP STATUS BAR  —  HIVE MIND · SHADOW · REGIMES · LAYERS pills
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildTopStatusBar() {
        val bar = hBox(0xFF0A0A14.toInt(), 0, 0).apply {
            layoutParams = llp(match, wrap).apply { bottomMargin = 4 }
            gravity = Gravity.CENTER_VERTICAL
        }

        // Hive Mind
        val ciStats = CollectiveIntelligenceAI.getStats()
        bar.addView(buildStatusPill(
            "🐝 HIVE MIND",
            "${ciStats.cachedPatterns}/${ciStats.cachedModes}",
            if (ciStats.isEnabled) amber else muted
        ))

        // Shadow
        val shadow = ShadowLearningEngine.getBlockedTradeStats()
        bar.addView(buildStatusPill(
            "👁 SHADOW",
            "${shadow.wouldHaveWon}/${shadow.totalTracked}",
            if (shadow.totalTracked > 0) indigo else muted
        ))

        // Regimes
        val dominance = CryptoAltScannerAI.getDominanceCycleSignal()
        val regShort = when {
            dominance.contains("BULL", ignoreCase=true) -> "BULL"
            dominance.contains("BEAR", ignoreCase=true) -> "BEAR"
            dominance.contains("MEME", ignoreCase=true) -> "MEME"
            dominance.contains("MID",  ignoreCase=true) -> "MID"
            dominance.contains("NEU",  ignoreCase=true) -> "NEU"
            else -> dominance.take(4).uppercase()
        }
        val regColor = when {
            dominance.contains("BULL", ignoreCase=true) -> green
            dominance.contains("BEAR", ignoreCase=true) -> red
            else -> amber
        }
        bar.addView(buildStatusPill("📊 REGIMES", regShort, regColor))

        // Layers
        val plbLayers = PerpsLearningBridge.getConnectedLayerCount()
        bar.addView(buildStatusPill(
            "🔗 LAYERS",
            "${plbLayers}L",
            if (plbLayers > 0) blue else muted
        ))

        llContent.addView(bar)
    }

    private fun buildStatusPill(label: String, value: String, valueColor: Int): LinearLayout {
        return vBox(card, 6, 0).apply {
            layoutParams = llp(0, wrap, 1f).apply { marginEnd = 2 }
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 8)
            addView(tv(label, 7f, muted, bold = true).apply { gravity = Gravity.CENTER })
            addView(tv(value, 10f, valueColor, mono = true, bold = true).apply { gravity = Gravity.CENTER })
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // OPEN POSITIONS PANEL  —  inline position cards
    // ═══════════════════════════════════════════════════════════════════════════

    // V5.0.7235 §UI_HEALTH_PANEL — surface the RuntimeHealthPanel7234
    //   snapshot as a monospace card so operator can see:
    //     BASIS  sealed refused veto agree
    //     SELL   unique redispatch alreadyClosing reconciler
    //     WALLET pnlAllowed pnlSuppressed buckets
    //     MARK   broken uncorroborated venueMissing suppressed
    //     FANOUT fdgCapped laneCapped chains
    private fun buildRuntimeHealthPanel7235() {
        val tile = buildTile(card2, "Runtime Health", "7229/7230/7231/6835/7232", white)
        val text = try {
            com.lifecyclebot.engine.truth.RuntimeHealthPanel7234.render()
        } catch (e: Throwable) {
            "RuntimeHealthPanel7234 unavailable: ${e.message?.take(80)}"
        }
        tile.addView(tv(text, 9f, amber, mono = true).apply { setPadding(0, 2, 0, 4) })
    }

    private fun buildOpenPositionsPanel() {
        val openPos    = CryptoAltTrader.getAllPositions().filter { it.closeTime == null }
        val totalRisk  = openPos.sumOf { it.sizeSol }
        // V5.0.4563 — UI WALLET TRUTH: open-position PnL is a mark/route estimate,
        // not realized wallet money. Only finalized SELL/PARTIAL_SELL journal rows
        // and wallet deltas are allowed to represent banked profit.
        val totalPnl   = openPos.sumOf { it.getPnlSol() }
        val solPrice   = WalletManager.lastKnownSolPrice

        val tile = buildTile(card2, "Open Positions", "${openPos.size} open", white)

        val headerRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
        headerRow.addView(tv("${"%.3f".format(totalRisk)}◎ at risk", 10f, muted, mono=true).apply { layoutParams = llp(0, wrap, 1f) })
        headerRow.addView(tv("est ${if (totalPnl >= 0) "+" else ""}${"%.4f".format(totalPnl)}◎ unrealized",
            10f, if (totalPnl >= 0) amber else red, mono=true))
        tile.addView(headerRow)
        tile.addView(tv("Open PnL is mark/route estimate only — wallet money appears only after finalized journaled sell.", 8f, muted, mono = true).apply { setPadding(0, 2, 0, 2) })

        if (openPos.isEmpty()) {
            tile.addView(tv("No open positions", 11f, muted).apply { setPadding(0, 8, 0, 4) })
        } else {
            openPos.forEach { pos ->
                val pnlSol = pos.getPnlSol()
                val pnlPct = pos.getPnlPct()
                val elapsed = (System.currentTimeMillis() - pos.openTime) / 60_000

                val row = hBox().apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 6 }
                    gravity = Gravity.CENTER_VERTICAL
                }

                // Logo
                val dynTok = pos.dynMint?.let { DynamicAltTokenRegistry.getTokenByMint(it) }
                    ?: if (pos.dynMint == null) DynamicAltTokenRegistry.getTokenBySymbol(pos.marketSymbol) else null
                val logoUrl2 = when {
                    dynTok != null && dynTok.mint.length > 20 && !dynTok.mint.startsWith("static:") && !dynTok.mint.startsWith("cg:") ->
                        "https://cdn.dexscreener.com/tokens/solana/${dynTok.mint}.png"
                    dynTok?.logoUrl?.isNotBlank() == true -> dynTok.logoUrl
                    else -> DynamicAltTokenRegistry.getCoinGeckoLogoUrl(pos.marketSymbol)
                }
                val logoImg2 = android.widget.ImageView(this).apply {
                    val sz = (36 * resources.displayMetrics.density).toInt()
                    layoutParams = LinearLayout.LayoutParams(sz, sz).also { it.marginEnd = 8 }
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                    if (logoUrl2.isNotBlank()) {
                        load(logoUrl2) {
                            crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                            error(R.drawable.ic_token_placeholder); allowHardware(false)
                            transformations(CircleCropTransformation())
                        }
                    } else setImageResource(R.drawable.ic_token_placeholder)
                }
                row.addView(logoImg2)

                // Left: market + entry info
                val leftCol = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                leftCol.addView(hBox().apply {
                    addView(tv(pos.market.displayName, 13f, white, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono=true))
                })
                val entryStr  = if (pos.entryPrice > 0.01) "${"$%.4f".format(pos.entryPrice)}" else "${"$%.6f".format(pos.entryPrice)}"
                val currentStr = dynTok?.let { t -> if (t.price > 0) " → ${fmtPrice(t.price)}" else "" } ?: ""
                val sizeStr   = "${"%.4f".format(pos.sizeSol)}◎"
                leftCol.addView(tv("Entry: $entryStr$currentStr", 9f, muted, mono = true))
                leftCol.addView(tv("$sizeStr  TP:+${((pos.takeProfitPrice/pos.entryPrice - 1)*100).toInt()}%  SL:-${((1 - pos.stopLossPrice/pos.entryPrice)*100).toInt()}%",
                    8f, muted, mono = true))
                row.addView(leftCol)

                // Right: PnL + current value
                val currentValueSol = pos.sizeSol + pnlSol
                val currentValueUsd = currentValueSol * solPrice
                val rightCol = vBox(0, 0, 0).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    layoutParams = llp(wrap, wrap)
                }
                rightCol.addView(tv("est ${if (pnlPct >= 0) "+" else ""}${"%.1f".format(pnlPct)}%",
                    13f, if (pnlPct >= 0) amber else red, mono=true, bold=true).apply { gravity = Gravity.END })
                rightCol.addView(tv("unrealized ${if (pnlSol >= 0) "+" else ""}${"%.4f".format(pnlSol)}◎",
                    10f, if (pnlSol >= 0) amber else red, mono=true).apply { gravity = Gravity.END })
                if (solPrice > 0) {
                    rightCol.addView(tv("mark ≈\$${"%.2f".format(currentValueUsd)}", 9f, muted, mono=true).apply { gravity = Gravity.END })
                }
                // V5.0.6832 — advisory mark-freshness probe. Renders a
                // per-row "quote LIVE / 15s / 2m FROZEN" tag so operator can
                // see at a glance whether these prices are actually moving
                // or whether the DEX route is silently carrying forward.
                try {
                    val markKey6832 = pos.canonicalAssetKey
                    if (markKey6832.isNotBlank()) {
                        val snap6832 = com.lifecyclebot.engine.truth
                            .MarkPriceFreshnessTelemetry6832.snapshot(markKey6832)
                        val probe6832 = snap6832.probe
                        val col6832 = when (probe6832) {
                            com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832.Probe.FRESH -> green
                            com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832.Probe.MOVING -> amber
                            com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832.Probe.STALLING -> red
                            com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832.Probe.FROZEN -> red
                            com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832.Probe.UNSEEN -> muted
                        }
                        rightCol.addView(tv(snap6832.shortLabel, 8f, col6832, mono = true).apply { gravity = Gravity.END })
                    }
                } catch (_: Throwable) {}
                row.addView(rightCol)
                tile.addView(row)

                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // TREASURY TIER PANEL
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildTreasuryTierPanel() {
        // V5.9.495g — LIVE treasury linked to on-chain wallet.
        // Operator forensics (06 May 2026): UI showed LOCKED 5.908 SOL while
        // wallet held only 0.1197 SOL — phantom from paper accumulator. The
        // effectiveLockedSol() cap floats with the live wallet so display
        // always matches reality and the bot never claims to lock SOL it
        // doesn't own. As the wallet grows past milestone thresholds the
        // cap rises in lockstep, freeing locked SOL for compounding.
        val cfg          = com.lifecyclebot.data.ConfigStore.load(this)
        val walletSolNow = try {
            com.lifecyclebot.engine.BotService.status.walletSol.takeIf { it > 0.0 } ?: 0.0
        } catch (_: Exception) { 0.0 }
        val treasurySol  = TreasuryManager.effectiveLockedSol(walletSolNow, cfg.paperMode)
        if (treasurySol <= 0.0) return   // nothing locked yet

        val solPrice    = WalletManager.lastKnownSolPrice
        val usd         = treasurySol * solPrice
        val mIdx        = TreasuryManager.highestMilestoneHit
        val milestones  = TreasuryManager.MILESTONES
        val currentLabel = if (mIdx >= 0) milestones[mIdx].label else "No milestone"
        val nextLabel    = if (mIdx + 1 < milestones.size) "Next: ${"$"}${milestones[mIdx+1].thresholdUsd.toLong()}" else "MAX TIER"

        val tile = buildTile(amber, "🏦 Treasury Tier", "Tier: $currentLabel", amber)
        val row  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 8 } }
        val lockedCol = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
        lockedCol.addView(tv("LOCKED", 9f, muted, bold=true))
        lockedCol.addView(tv("${"%.3f".format(treasurySol)} SOL", 16f, white, bold=true))
        lockedCol.addView(tv("($${"%.0f".format(usd)})", 11f, muted, mono=true))
        row.addView(lockedCol)
        val nextCol = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
        nextCol.addView(tv("NEXT UNLOCK", 9f, muted, bold=true).apply { gravity = Gravity.END })
        nextCol.addView(tv(nextLabel, 13f, green, bold=true).apply { gravity = Gravity.END })
        row.addView(nextCol)
        tile.addView(row)
        llContent.addView(tile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // CYCLIC TRADE RING PANEL
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildCyclicRingPanel() {
        val cfg = com.lifecyclebot.data.ConfigStore.load(this)
        if (!cfg.cyclicTradeEnabled) return

        val stats       = CyclicTradeEngine.getStats()
        val ringUsd     = stats["ring_usd"] as? Double ?: 500.0
        val ringPnlSol  = stats["total_pnl_sol"] as? Double ?: 0.0
        val cycles      = stats["cycles"] as? Int ?: 0
        val wins        = stats["wins"] as? Int ?: 0
        val losses      = stats["losses"] as? Int ?: 0
        val inPos       = stats["in_position"] as? Boolean ?: false
        val live        = stats["live_mode"] as? Boolean ?: false
        val status      = stats["status"] as? String ?: "Idle"
        val wr          = if (cycles > 0) (wins.toDouble() / cycles * 100).toInt() else 0
        val modeLabel   = if (live) "🔴 LIVE" else "📄 PAPER"
        val ringGrowth  = ringUsd - 500.0
        val growthColor = if (ringGrowth >= 0) green else red
        val tileColor   = if (inPos) amber else blue

        val tile = buildTile(tileColor, "🔄 CYCLIC RING", "${"$"}${ringUsd.toInt()} | $modeLabel", growthColor)

        val row1 = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 8 } }
        val col1 = vBox(0,0,0).apply { layoutParams = llp(0, wrap, 1f) }
        col1.addView(tv("RING BALANCE", 9f, muted, bold=true))
        col1.addView(tv("${"$"}${ringUsd.toInt()}", 18f, white, bold=true))
        col1.addView(tv("${"%+.0f".format(ringGrowth)} vs \$500", 11f, growthColor, mono=true))
        row1.addView(col1)

        val col2 = vBox(0,0,0).apply { layoutParams = llp(0, wrap, 1f) }
        col2.addView(tv("CYCLES", 9f, muted, bold=true))
        col2.addView(tv("$cycles", 18f, white, bold=true))
        col2.addView(tv("W:$wins L:$losses", 11f, muted, mono=true))
        row1.addView(col2)

        val col3 = vBox(0,0,0).apply { gravity = android.view.Gravity.END; layoutParams = llp(0, wrap, 1f) }
        col3.addView(tv("WIN RATE", 9f, muted, bold=true).apply { gravity = android.view.Gravity.END })
        col3.addView(tv("$wr%", 18f, if (wr >= 50) green else red, bold=true).apply { gravity = android.view.Gravity.END })
        col3.addView(tv("PnL: ${"%+.3f".format(ringPnlSol)} SOL", 11f, if (ringPnlSol >= 0) green else red, mono=true).apply { gravity = android.view.Gravity.END })
        row1.addView(col3)
        tile.addView(row1)

        if (status.isNotBlank()) {
            val statusRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
            statusRow.addView(tv(status, 11f, if (inPos) amber else muted, mono=true))
            tile.addView(statusRow)
        }

        llContent.addView(tile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // NETWORK SIGNALS PANEL
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildNetworkSignalsPanel() {
        val rawSignals = CollectiveIntelligenceAI.getActiveNetworkSignals()
        val signals    = rawSignals.filter {
            it.pnlPct.isFinite() && it.pnlPct > -101.0 && it.pnlPct < 1_000_000.0
        }
        if (signals.isEmpty()) return

        val megaCount  = signals.count { it.signalType == "MEGA_WINNER" }
        val hotCount   = signals.count { it.signalType == "HOT_TOKEN" }
        val avoidCount = signals.count { it.signalType == "AVOID" }

        val lastRefresh  = CollectiveIntelligenceAI.getLastRefreshTime()
        val syncAgoSecs  = (System.currentTimeMillis() - lastRefresh) / 1000
        val syncStr      = if (syncAgoSecs < 60) "Sync: ${syncAgoSecs}s" else "Sync: ${syncAgoSecs/60}m"

        val tile = buildTile(blue, "📡 NETWORK SIGNALS", "${signals.size} active", green)

        val statsRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        statsRow.addView(tv("MEGA: $megaCount",  10f, if (megaCount  > 0) amber else muted, mono=true).apply { layoutParams = llp(0,wrap,1f) })
        statsRow.addView(tv("HOT: $hotCount",    10f, if (hotCount   > 0) green else muted, mono=true).apply { layoutParams = llp(0,wrap,1f) })
        statsRow.addView(tv("AVOID: $avoidCount",10f, if (avoidCount > 0) red   else muted, mono=true).apply { layoutParams = llp(0,wrap,1f) })
        statsRow.addView(tv(syncStr,             9f,  muted, mono=true))
        tile.addView(statsRow)
        tile.addView(thinDivider())

        val sorted = signals.sortedWith(compareBy(
            { when (it.signalType) { "MEGA_WINNER"->0; "HOT_TOKEN"->1; "AVOID"->2; else->3 } },
            { -it.pnlPct }
        )).take(10)

        sorted.forEach { sig ->
            val emoji = when (sig.signalType) { "MEGA_WINNER" -> "🔥"; "AVOID" -> "⚠️"; else -> "🌐" }
            val sigColor = when (sig.signalType) {
                "MEGA_WINNER" -> amber; "AVOID" -> red; else -> green
            }
            val pnlSign = if (sig.pnlPct >= 0) "+" else ""
            val pnlCol  = if (sig.pnlPct >= 0) green else red

            val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 }; gravity = Gravity.CENTER_VERTICAL }
            row.addView(tv(emoji, 13f, white).apply { layoutParams = llp(wrap, wrap).apply { marginEnd = 6 } })
            row.addView(tv(sig.symbol.take(10), 12f, sigColor, bold=true).apply { layoutParams = llp(0, wrap, 0.35f) })
            row.addView(tv("$pnlSign${sig.pnlPct.toInt()}%", 11f, pnlCol, mono=true, bold=true).apply { layoutParams = llp(0, wrap, 0.2f) })
            row.addView(tv("from ${sig.broadcasterId.take(6)}...", 9f, muted, mono=true).apply { layoutParams = llp(0, wrap, 0.35f) })
            if (sig.ackCount > 1) {
                row.addView(tv("×${sig.ackCount}", 9f, blue, mono=true))
            }
            tile.addView(row)
        }
        llContent.addView(tile)
    }

    private fun buildHeroSection() {
        val isLive = RuntimeModeAuthority.isLive()
        val unified = if (!isLive) try {
            com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("CRYPTO")
        } catch (_: Throwable) { null } else null
        val bal    = if (isLive) CryptoAltTrader.getBalance() else unified?.cashSol ?: 0.0
        val performance = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
            com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.CRYPTO,
            if (isLive) "live" else "paper",
        )
        val pnl    = performance.realizedPnlSol ?: 0.0
        val wr     = performance.winRate
        val trades = performance.trades
        val phase  = getPhaseLabel()
        val dynCnt = DynamicAltTokenRegistry.getTokenCount()
        val open   = CryptoAltTrader.getAllPositions().count { it.closeTime == null }
        val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice

        // ── BALANCE label ──────────────────────────────────────────────────────
        llContent.addView(tv("BALANCE", 10f, muted, mono = true).apply {
            letterSpacing = 0.12f
            setPadding(20, 14, 20, 0)
        })

        // ── Balance row: large number + PAPER/LIVE badge + SOL/USD price ─────
        val balRow = hBox().apply {
            setPadding(20, 4, 20, 0)
            gravity = Gravity.BOTTOM
        }
        // V5.9.5: Show USD as main balance (same as main AATE), SOL in badge
        // V5.0.6830 §HERO_BINDING_PARITY — the operator has reported this
        //   recurring balance-divergence bug where the hero says "ACCOUNT
        //   UNAVAILABLE" while the same panel simultaneously shows a live
        //   positive balance (e.g. 13.4499 SOL / $97). Root cause: the
        //   `accountReady` check only trusted `unified.status == RECONCILED`,
        //   but the reconciliation is a background verifier — the paper
        //   ledger authority can hold a credible balance well BEFORE the
        //   reconciler flag flips. Extend the ready check: if a positive
        //   balance is present via the canonical ledger path, treat the
        //   account as available for display. Reconciliation continues to
        //   run its own status counters; this only fixes the render path.
        val hasCredibleBalance6830 = try {
            bal > 0.0 && bal.isFinite()
        } catch (_: Throwable) { false }
        val accountReady = isLive ||
            unified?.accountAvailable == true ||  // V5.0.7392 — shared availability
            hasCredibleBalance6830
        val balUsdStr = if (!accountReady && !isLive && (unified == null ||
                unified.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.WARMUP)) "LOADING…"
            else if (!accountReady) "ACCOUNT UNAVAILABLE" else if (solUsd >= 1.0) "$${"%,.0f".format(bal * solUsd)}" else "◎ ${"%.4f".format(bal)}"
        tvHeroBalance = tv(balUsdStr, 28f, white, bold = true).apply {
            layoutParams = llp(0, wrap, 1f)
        }
        balRow.addView(tvHeroBalance)

        // PAPER / LIVE badge — V5.9.1: show "LIVE" in green, "PAPER" in amber
        val modeLabel  = if (isLive) "LIVE" else "PAPER"
        val modeBg     = if (isLive) 0xFF052E16.toInt() else 0xFF1C1400.toInt()
        val badgeColor = if (isLive) green else amber
        val midCol = vBox().apply {
            layoutParams = llp(wrap, wrap).apply { marginEnd = 8; bottomMargin = 4 }
            gravity = Gravity.END
        }
        midCol.addView(tv("${if (isLive) "🟢" else "📝"} $modeLabel ◎ ${"%.4f".format(bal)}", 10f, badgeColor, mono = true).apply {
            setBackgroundColor(modeBg); setPadding(6, 3, 6, 3)
        })
        balRow.addView(midCol)

        // SOL/USD price top-right
        val solPriceStr = if (solUsd >= 10) "$${"%.0f".format(solUsd)}" else "$—"
        val priceCol = vBox().apply {
            layoutParams = llp(wrap, wrap).apply { bottomMargin = 4 }
            gravity = Gravity.END
        }
        priceCol.addView(tv(solPriceStr, 18f, 0xFF2DD4BF.toInt(), bold = true, mono = true).apply { gravity = Gravity.END })
        priceCol.addView(tv("SOL/USD", 9f, muted, mono = true).apply { gravity = Gravity.END })
        balRow.addView(priceCol)
        llContent.addView(balRow)

        // ── PnL row: "$ -143.00  -2319.8%  •  29% wins" ────────────────────
        val pnlUsd = pnl * solUsd
        // V5.9.5: Use initialBalance for pnl% — dividing by current balance gives wrong %
        val initBal = CryptoAltTrader.getInitialBalance().takeIf { it > 0.0 } ?: bal
        val pnlPct = if (initBal > 0) (pnl / initBal) * 100.0 else 0.0
        val winPct = wr.toInt()
        val pnlColor = if (pnl >= 0) green else red
        tvHeroPnl = tv(
            // V5.0.6830 §HERO_BINDING_PARITY — mirror the balance-row fix:
            //   if the ledger already has a credible balance, don't show
            //   "ACCOUNT UNAVAILABLE" in the PnL row while the balance row
            //   is showing a live number. Use realized-PnL null OR
            //   no-credible-balance as the unavailable condition.
            if (performance.realizedPnlSol == null && !hasCredibleBalance6830) "ACCOUNT UNAVAILABLE · ${winPct}% CRYPTO wins" else "${if (pnlUsd >= 0) "" else ""}${"$"}${"%.2f".format(pnlUsd)}  ${if (pnlPct >= 0) "+" else ""}${"%.1f".format(pnlPct)}%  •  ${winPct}% CRYPTO wins",
            12f, pnlColor, mono = true
        ).apply { setPadding(20, 4, 20, 8) }
        tvHeroWinRate = TextView(this)  // unused — data merged into pnl row
        tvHeroTrades  = TextView(this)  // unused — data merged into pnl row
        llContent.addView(tvHeroPnl)

        // ── 4 Stat pills ───────────────────────────────────────────────────
        val pillRow = hBox().apply { setPadding(16, 4, 16, 8) }
        fun statPill(value: String, label: String, valColor: Int, last: Boolean = false): LinearLayout {
            return vBox(0xFF111827.toInt(), 8, 8).apply {
                layoutParams = llp(0, wrap, 1f).apply { if (!last) marginEnd = 6 }
                gravity = Gravity.CENTER
                addView(tv(value, 16f, valColor, bold = true).apply { gravity = Gravity.CENTER })
                addView(tv(label, 9f, muted).apply { gravity = Gravity.CENTER })
            }
        }
        val aiConf = try { CryptoAltScannerAI.getCryptoFearGreed() } catch (_: Exception) { 0 }
        pillRow.addView(statPill("$trades", "24h Trades", white))
        pillRow.addView(statPill("${"%.0f".format(wr)}%", "Win Rate",
            if (wr >= 60) green else if (wr >= 40) amber else red))
        pillRow.addView(statPill("$open", "Open", if (open > 0) AateUi.PURPLE_BRIGHT else muted))
        pillRow.addView(statPill(
            if (aiConf > 0) "$aiConf" else phase,
            "Fear/Greed",
            if (aiConf >= 60) green else if (aiConf >= 40) amber else phaseColor(phase),
            last = true
        ))
        llContent.addView(pillRow)

        // ── Token universe + chain chips ───────────────────────────────────
        val chainRow = hBox().apply { setPadding(16, 0, 16, 10) }
        chainRow.addView(tv("🌐 $dynCnt tokens", 10f, 0xFF2DD4BF.toInt(), mono = true).apply {
            layoutParams = llp(0, wrap, 1f)
            gravity = Gravity.CENTER_VERTICAL
        })
        listOf("BNB" to amber, "ETH" to 0xFF60A5FA.toInt(), "SOL" to AateUi.PURPLE_BRIGHT, "POLY" to 0xFF818CF8.toInt()).forEach { (label, col) ->
            chainRow.addView(tv(label, 9f, col).apply {
                setBackgroundColor(0xFF0D0D1A.toInt()); setPadding(8, 3, 8, 3)
                layoutParams = llp(wrap, wrap).apply { marginStart = 4 }
                gravity = Gravity.CENTER
            })
        }
        llContent.addView(chainRow)

        // ── Phase strip (small, like main UI's phase label) ────────────────
        tvHeroPhase = tv(phase, 10f, phaseColor(phase), bold = true).apply {
            setPadding(16, 0, 16, 6)
        }
        llContent.addView(tvHeroPhase)
    }



    // ═══════════════════════════════════════════════════════════════════════════
    // TRADER TILES (same as v3, collapsed for brevity)
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildReadinessTile() {
        val brain    = com.lifecyclebot.perps.crypto.brain.CryptoBrain
        val trades   = brain.tradeCount()
        val wr       = brain.winRate()
        val spotFloor = brain.getSpotScoreFloor()
        val levFloor = brain.getLevScoreFloor()
        val phase    = getPhaseLabel()
        val tile     = buildTile(phaseColor(phase), "🚦 Live Readiness", phase, phaseColor(phase)) { showReadinessDetailDialog() }
        tile.addView(progressBar(phaseColor(phase), brain.progressPct()))
        val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(row, "Crypto Trades", "$trades", white, 1f)
        addStatChip(row, "Crypto WR", "${"%.1f".format(wr)}%", teal, 1f)
        addStatChip(row, "Spot Floor", "$spotFloor", purple, 1f)
        addStatChip(row, "Lev Floor", "$levFloor", amber, 1f)
        tile.addView(row); llContent.addView(tile)
    }

    private fun buildProofRunTile() {
        val isActive  = RunTracker30D.isRunActive()
        val day       = if (isActive) RunTracker30D.getCurrentDay() else 0
        val lane      = RunTracker30D.getLaneStats("CRYPTO_ALT")
        val total     = (lane["trades"] as? Int) ?: 0
        val wr        = (lane["winRate"] as? Double) ?: 0.0
        val pnl       = (lane["pnlSol"] as? Double) ?: 0.0
        val integrity = if (isActive) RunTracker30D.integrityScore() else 0
        val tile      = buildTile(teal, "📈 30-Day Proof Run", if (isActive) "Day $day / 30" else "NOT STARTED", if (isActive) teal else muted) { showProofRunDetailDialog() }
        val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(row, "Trades",    "$total", white, 1f)
        addStatChip(row, "Win Rate",  "${"%.1f".format(wr)}%", if (wr >= 55) green else amber, 1f)
        addStatChip(row, "Realized",  "${if (pnl >= 0) "+" else ""}${"%.3f".format(pnl)}◎", if (pnl >= 0) green else red, 1f)
        addStatChip(row, "Integrity", "$integrity/100", if (integrity >= 80) green else amber, 1f)
        tile.addView(row); llContent.addView(tile)
    }

    private fun buildShitCoinTile() {
        val stats     = ShitCoinTraderAI.getStats()
        val mode      = ShitCoinTraderAI.getCurrentMode()
        val positions = ShitCoinTraderAI.getActivePositions()
        val modeLabel = "${mode.name}  ${if (stats.winRate > 0) "· ${"%.1f".format(stats.winRate)}% WR" else ""}"
        val tile      = buildTile(red, "💩 ShitCoin Degen", modeLabel, if (mode == ShitCoinTraderAI.ShitCoinMode.HUNTING) orange else muted) { showShitCoinDetailDialog() }

        val statsRow  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Balance",  "◎${"%.3f".format(stats.balanceSol)}", white, 1f)
        addStatChip(statsRow, "Day PnL",  "${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(stats.dailyPnlSol)}◎", if (stats.dailyPnlSol >= 0) green else red, 1f)
        addStatChip(statsRow, "Open",     "${positions.size}", blue, 1f)
        tile.addView(statsRow)

        if (positions.isNotEmpty()) {
            tile.addView(thinDivider())
            positions.forEach { pos ->
                val currentPrice = uiComparableOpenPrice4479(pos.mint, pos.entryPrice, pos.marketCapUsd)
                val gainPct = uiGainPct4479(pos.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = pos.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - pos.entryTime) / 60_000
                val mcapLabel = formatMcap(pos.marketCapUsd)

                val row = hBox().apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 8 }
                    gravity = Gravity.CENTER_VERTICAL
                }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("${pos.launchPlatform.emoji} ${pos.symbol}", 13f, orange, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("Entry: ${fmtPrice(pos.entryPrice)}  ·  MCap: $mcapLabel", 9f, muted, mono = true))
                left.addView(tv("Mark estimate only — not wallet-realized until sell finality", 8f, muted, mono = true))
                left.addView(tv("TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("est %+.1f%%".format(gainPct), 13f, if (gainPct >= 0) amber else red, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("unrealized %+.4f◎".format(pnlSol),  9f,  if (pnlSol >= 0) amber else red, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    private fun buildQualityTile() {
        val wr        = QualityTraderAI.getWinRate()
        val pnl       = QualityTraderAI.getDailyPnl()
        val positions = QualityTraderAI.getActivePositions()
        val tile      = buildTile(teal, "💎 Quality Mode", "MCap \$100K–\$1M", teal) { showQualityDetailDialog() }

        val statsRow  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Win Rate",  "${"%.1f".format(wr)}%", if (wr >= 55) green else amber, 1f)
        addStatChip(statsRow, "Day PnL",   "${if (pnl >= 0) "+" else ""}${"%.3f".format(pnl)}◎", if (pnl >= 0) green else red, 1f)
        addStatChip(statsRow, "Open",      "${positions.size}", blue, 1f)
        addStatChip(statsRow, "TP/SL",     "+${QualityTraderAI.getFluidTakeProfit().toInt()}%/-${QualityTraderAI.getFluidStopLoss().toInt()}%", muted, 1f)
        tile.addView(statsRow)

        if (positions.isNotEmpty()) {
            tile.addView(thinDivider())
            positions.forEach { pos ->
                val currentPrice = uiComparableOpenPrice4479(pos.mint, pos.entryPrice, pos.entryMcap)
                val gainPct = uiGainPct4479(pos.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = pos.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - pos.entryTime) / 60_000

                val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 8 }; gravity = Gravity.CENTER_VERTICAL }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("💎 ${pos.symbol}", 13f, teal, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("Entry: ${fmtPrice(pos.entryPrice)}  ·  MCap: ${formatMcap(pos.entryMcap)}", 9f, muted, mono = true))
                left.addView(tv("${"%.3f".format(pos.entrySol)}◎  TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("%+.1f%%".format(gainPct), 13f, gainCol, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("%+.4f◎".format(pnlSol), 9f, gainCol, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    private fun buildBlueChipTile() {
        val stats     = BlueChipTraderAI.getStats()
        val wr        = BlueChipTraderAI.getWinRatePct().toDouble()
        val bal       = CryptoAltTrader.getBalance()  // V5.9.5: shared wallet
        val pnl       = BlueChipTraderAI.getDailyPnlSol()
        val positions = BlueChipTraderAI.getActivePositions()
        val totalRisk = positions.sumOf { it.entrySol }
        val bcTotalPnlSol = positions.sumOf { p ->
            val cp = uiComparableOpenPrice4479(p.mint, p.entryPrice, p.marketCapUsd)
            p.entrySol * (cp - p.entryPrice) / p.entryPrice
        }
        val tile      = buildTile(blue, "🔵 Blue Chip Trades", "${"%.3f".format(totalRisk)}◎  ${if (bcTotalPnlSol >= 0) "+" else ""}${"%.4f".format(bcTotalPnlSol)}◎", blue)

        val statsRow  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Balance",  "◎${"%.3f".format(bal)}", white, 1f)
        addStatChip(statsRow, "Day PnL",  "${if (pnl >= 0) "+" else ""}${"%.3f".format(pnl)}◎", if (pnl >= 0) green else red, 1f)
        addStatChip(statsRow, "Win Rate", "${"%.1f".format(wr)}%", if (wr >= 55) green else amber, 1f)
        addStatChip(statsRow, "Open",     "${positions.size}", blue, 1f)
        tile.addView(statsRow)

        if (positions.isNotEmpty()) {
            tile.addView(thinDivider())
            positions.forEach { pos ->
                val currentPrice = uiComparableOpenPrice4479(pos.mint, pos.entryPrice, pos.marketCapUsd)
                val gainPct = uiGainPct4479(pos.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = pos.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - pos.entryTime) / 60_000
                val mcapLabel = formatMcap(pos.marketCapUsd)

                val row = hBox().apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 8 }
                    gravity = Gravity.CENTER_VERTICAL
                }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("🔵 ${pos.symbol}", 13f, blue, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("Entry: ${fmtPrice(pos.entryPrice)}  ·  MCap: $mcapLabel", 9f, muted, mono = true))
                left.addView(tv("${"%.3f".format(pos.entrySol)}◎  TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("%+.1f%%".format(gainPct), 13f, gainCol, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("%+.4f◎".format(pnlSol),  9f,  gainCol, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    private fun buildExpressTile() {
        val stats = ShitCoinExpress.getStats()
        val rides = ShitCoinExpress.getActiveRides()
        val tile  = buildTile(orange, "⚡ Express Mode", "High Velocity  ${rides.size} riding", orange) { showExpressDetailDialog() }

        val statsRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Win Rate",  "${"%.1f".format(stats.winRate)}%", if (stats.winRate >= 55) green else amber, 1f)
        addStatChip(statsRow, "Day PnL",   "${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(stats.dailyPnlSol)}◎", if (stats.dailyPnlSol >= 0) green else red, 1f)
        addStatChip(statsRow, "Open",      "${rides.size}", blue, 1f)
        addStatChip(statsRow, "Speed",     "FAST", orange, 1f)
        tile.addView(statsRow)

        if (rides.isNotEmpty()) {
            tile.addView(thinDivider())
            rides.forEach { ride ->
                val currentPrice = uiComparableOpenPrice4479(ride.mint, ride.entryPrice, 0.0)
                val gainPct = uiGainPct4479(ride.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = ride.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - ride.entryTime) / 60_000

                val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 8 }; gravity = Gravity.CENTER_VERTICAL }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("⚡ ${ride.symbol}", 13f, orange, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("Entry: ${fmtPrice(ride.entryPrice)}  ·  Mom: ${"%.0f".format(ride.entryMomentum)}", 9f, muted, mono = true))
                left.addView(tv("${"%.3f".format(ride.entrySol)}◎  BP: ${"%.0f".format(ride.entryBuyPressure)}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("%+.1f%%".format(gainPct), 13f, gainCol, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("%+.4f◎".format(pnlSol), 9f, gainCol, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    private fun buildMoonshotTile() {
        val wr        = MoonshotTraderAI.getWinRatePct().toDouble()
        val pnl       = MoonshotTraderAI.getDailyPnlSol()
        val positions = MoonshotTraderAI.getActivePositions()
        val msSubtitle = if (positions.isNotEmpty()) "${positions.size}W/${positions.size}L  ·  ${positions.first().spaceMode.displayName}" else "10x / 100x Hunters"
        val tile      = buildTile(purple, "🌙 Moonshot", msSubtitle, purple) { showMoonshotDetailDialog() }

        val statsRow  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Win Rate",  "${"%.1f".format(wr)}%", if (wr >= 55) green else amber, 1f)
        addStatChip(statsRow, "Day PnL",   "${if (pnl >= 0) "+" else ""}${"%.3f".format(pnl)}◎", if (pnl >= 0) green else red, 1f)
        addStatChip(statsRow, "Open",      "${positions.size}", blue, 1f)
        addStatChip(statsRow, "10x Hits",  "${MoonshotTraderAI.getLifetimeTenX()}", purple, 1f)
        tile.addView(statsRow)

        if (positions.isNotEmpty()) {
            tile.addView(thinDivider())
            positions.forEach { pos ->
                val currentPrice = uiComparableOpenPrice4479(pos.mint, pos.entryPrice, pos.marketCapUsd)
                val gainPct = uiGainPct4479(pos.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = pos.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - pos.entryTime) / 60_000
                val mcapLabel = formatMcap(pos.marketCapUsd)

                val row = hBox().apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 8 }
                    gravity = Gravity.CENTER_VERTICAL
                }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("${pos.spaceMode.emoji} ${pos.symbol}", 13f, purple, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("${fmtPrice(pos.entryPrice)} → ${fmtPrice(currentPrice)}  ·  MCap: $mcapLabel", 9f, muted, mono = true))
                left.addView(tv("TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("%+.1f%%".format(gainPct), 13f, gainCol, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("%+.4f◎".format(pnlSol),  9f,  gainCol, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    private fun buildManipTile() {
        val stats     = ManipulatedTraderAI.getStats()
        val positions = ManipulatedTraderAI.getActivePositions()
        val manipWr   = if (stats.dailyWins + stats.dailyLosses > 0) (stats.dailyWins.toDouble() / (stats.dailyWins + stats.dailyLosses) * 100) else 0.0
        val tile      = buildTile(pink, "🎭 Manip Catch", "Caught: ${stats.totalManipCaught}  ${if (positions.isNotEmpty()) "· ${positions.size} open" else ""}", pink)

        val statsRow  = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(statsRow, "Win Rate",  "${"%.1f".format(manipWr)}%", if (manipWr >= 55) green else amber, 1f)
        addStatChip(statsRow, "Day PnL",   "${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(stats.dailyPnlSol)}◎", if (stats.dailyPnlSol >= 0) green else red, 1f)
        addStatChip(statsRow, "Open",      "${positions.size}", blue, 1f)
        addStatChip(statsRow, "Caught",    "${stats.totalManipCaught}", pink, 1f)
        tile.addView(statsRow)

        if (positions.isNotEmpty()) {
            tile.addView(thinDivider())
            positions.forEach { pos ->
                val currentPrice = uiComparableOpenPrice4479(pos.mint, pos.entryPrice, 0.0)
                val gainPct = uiGainPct4479(pos.entryPrice, currentPrice)
                val gainCol = if (gainPct >= 0) green else red
                val pnlSol  = pos.entrySol * gainPct / 100.0
                val elapsed = (System.currentTimeMillis() - pos.entryTime) / 60_000

                val row = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 8 }; gravity = Gravity.CENTER_VERTICAL }
                val left = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
                left.addView(hBox().apply {
                    addView(tv("🎭 ${pos.symbol}", 13f, pink, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
                    addView(tv("${elapsed}m", 9f, muted, mono = true))
                })
                left.addView(tv("Entry: ${fmtPrice(pos.entryPrice)}  ·  Manip: ${pos.manipScore}", 9f, muted, mono = true))
                left.addView(tv("${"%.3f".format(pos.entrySol)}◎  TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%", 8f, muted, mono = true))
                row.addView(left)
                val right = vBox(0, 0, 0).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; layoutParams = llp(wrap, wrap) }
                right.addView(tv("%+.1f%%".format(gainPct), 13f, gainCol, bold = true, mono = true).apply { gravity = Gravity.END })
                right.addView(tv("%+.4f◎".format(pnlSol), 9f, gainCol, mono = true).apply { gravity = Gravity.END })
                row.addView(right)
                tile.addView(row)
                tile.addView(thinDivider())
            }
        }
        llContent.addView(tile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE ICON GRID  —  mirrors AATE main screen 2-row tile grid
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildModuleIconGrid() {
        val grid = vBox(card, 12, 12).apply {
            layoutParams = llp(match, wrap).apply { bottomMargin = 6 }
        }

        // ── Row 1: Active Traders ──────────────────────────────────────────────
        val row1 = hBox().apply { layoutParams = llp(match, wrap) }

        val scStats = ShitCoinTraderAI.getStats()
        row1.addView(buildIconTile("💩", "Shit",
            "${scStats.activePositions} | ${scStats.winRate.toInt()}%",
            if (scStats.winRate >= 55) green else if (scStats.winRate >= 40) amber else red
        ) { showAiDialog("💩 ShitCoin Degen",
            buildString {
                append("Mode: ${scStats.mode.name}\n")
                append("Balance: ${"%.3f".format(scStats.balanceSol)}◎\n")
                append("Daily PnL: ${if (scStats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(scStats.dailyPnlSol)}◎\n")
                append("Win Rate: ${"%.1f".format(scStats.winRate)}%\n")
                append("Open Positions: ${scStats.activePositions}\n")
                append("Trades Today: ${scStats.dailyTradeCount}\n")
                append("Daily W/L: ${scStats.dailyWins}W / ${scStats.dailyLosses}L")
            }) })

        val qWr   = QualityTraderAI.getWinRate()
        val qOpen = QualityTraderAI.getActivePositions().size
        row1.addView(buildIconTile("💎", "Quality",
            "$qOpen | ${qWr.toInt()}%",
            if (qWr >= 55) green else if (qWr >= 40) amber else red
        ) { showAiDialog("💎 Quality Mode",
            buildString {
                append("MCap Range: \$100K–\$1M\n")
                append("Win Rate: ${"%.1f".format(qWr)}%\n")
                append("Daily PnL: ${if (QualityTraderAI.getDailyPnl() >= 0) "+" else ""}${"%.3f".format(QualityTraderAI.getDailyPnl())}◎\n")
                append("Open Positions: $qOpen\n")
                append("TP: +${QualityTraderAI.getFluidTakeProfit().toInt()}%  SL: -${QualityTraderAI.getFluidStopLoss().toInt()}%")
            }) })

        val bcStats = BlueChipTraderAI.getStats()
        row1.addView(buildIconTile("🔵", "Blue",
            "${bcStats.activePositions} | ${bcStats.winRate.toInt()}%",
            if (bcStats.winRate >= 55) green else if (bcStats.winRate >= 40) amber else red
        ) { showAiDialog("🔵 Blue Chip",
            buildString {
                append("MCap Range: \$1M+\n")
                append("Balance (shared): ${"%.4f".format(CryptoAltTrader.getBalance())}◎\n")
                append("Daily PnL: ${if (BlueChipTraderAI.getDailyPnlSol() >= 0) "+" else ""}${"%.3f".format(BlueChipTraderAI.getDailyPnlSol())}◎\n")
                append("Win Rate: ${BlueChipTraderAI.getWinRatePct()}%\n")
                append("Open Positions: ${bcStats.activePositions}")
            }) })

        val exStats = ShitCoinExpress.getStats()
        row1.addView(buildIconTile("⚡", "Express",
            "${exStats.activeRides} | ${exStats.winRate.toInt()}%",
            if (exStats.winRate >= 55) green else if (exStats.winRate >= 40) amber else red
        ) { showAiDialog("⚡ Express Mode",
            buildString {
                append("Strategy: High Velocity / Momentum\n")
                append("Win Rate: ${"%.1f".format(exStats.winRate)}%\n")
                append("Daily PnL: ${if (exStats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(exStats.dailyPnlSol)}◎\n")
                append("Active Rides: ${exStats.activeRides}\n")
                append("Daily Rides: ${exStats.dailyRides}")
            }) })

        val maStats = ManipulatedTraderAI.getStats()
        val maWr    = if (maStats.dailyWins + maStats.dailyLosses > 0)
            (maStats.dailyWins.toDouble() / (maStats.dailyWins + maStats.dailyLosses) * 100).toInt() else 0
        row1.addView(buildIconTile("🎭", "Manip",
            "${maStats.activeCount} | $maWr%",
            if (maWr >= 55) green else if (maWr >= 40) amber else red
        ) { showAiDialog("🎭 Manip Catch",
            buildString {
                append("Strategy: Manipulation Detector\n")
                append("Win Rate: $maWr%\n")
                append("Daily PnL: ${if (maStats.dailyPnlSol >= 0) "+" else ""}${"%.3f".format(maStats.dailyPnlSol)}◎\n")
                append("Active Positions: ${maStats.activeCount}\n")
                append("Total Caught: ${maStats.totalManipCaught}")
            }) })

        val moWr   = MoonshotTraderAI.getWinRatePct()
        val moOpen = MoonshotTraderAI.getActivePositions().size
        row1.addView(buildIconTile("🌙", "Moon",
            "$moOpen | $moWr%",
            if (moWr >= 55) green else if (moWr >= 40) amber else purple
        ) { showAiDialog("🌙 Moonshot",
            buildString {
                append("Strategy: 10x / 100x Hunters\n")
                append("Win Rate: $moWr%\n")
                append("Daily PnL: ${if (MoonshotTraderAI.getDailyPnlSol() >= 0) "+" else ""}${"%.3f".format(MoonshotTraderAI.getDailyPnlSol())}◎\n")
                append("Open Positions: $moOpen\n")
                append("10x Lifetime: ${MoonshotTraderAI.getLifetimeTenX()}")
            }) })

        val cryptoBrain = com.lifecyclebot.perps.crypto.brain.CryptoBrain
        val flTrades = cryptoBrain.tradeCount()
        val flPct    = cryptoBrain.progressPct()
        row1.addView(buildIconTile("🧠", "Learn",
            "$flTrades | $flPct%",
            if (flPct >= 80) green else if (flPct >= 40) blue else muted
        ) { showAiDialog("🧠 Fluid Learning",
            buildString {
                append("Learning Phase: ${getPhaseLabel()}\n")
                append("Progress: $flPct%\n")
                append("Total Trades: $flTrades\n")
                append("Data Book: CRYPTO (isolated)\n")
                append("Spot / Lev Floors: ${cryptoBrain.getSpotScoreFloor()} / ${cryptoBrain.getLevScoreFloor()}")
            }) })

        grid.addView(row1)
        grid.addView(View(this).apply {
            setBackgroundColor(divBg)
            layoutParams = llp(match, 1).apply { topMargin = 8; bottomMargin = 8 }
        })

        // ── Row 2: Intelligence Modules ────────────────────────────────────────
        val row2 = hBox().apply { layoutParams = llp(match, wrap) }

        val ciStats = CollectiveIntelligenceAI.getStats()
        row2.addView(buildIconTile("🐝", "Hive",
            "${ciStats.cachedPatterns}/${ciStats.cachedModes}",
            if (ciStats.isEnabled) amber else muted
        ) { showAiDialog("🐝 Hive Mind",
            buildString {
                append("Collective Intelligence AI\n")
                append("Enabled: ${ciStats.isEnabled}\n")
                append("Cached Patterns: ${ciStats.cachedPatterns}\n")
                append("Cached Modes: ${ciStats.cachedModes}\n")
                append("Consensus: ${ciStats.cachedConsensus}")
            }) })

        val shadow = ShadowLearningEngine.getBlockedTradeStats()
        row2.addView(buildIconTile("👁️", "Shadow",
            "${shadow.wouldHaveWon}/${shadow.totalTracked}",
            if (shadow.totalTracked > 0) indigo else muted
        ) { showAiDialog("👁️ Shadow FDG",
            buildString {
                append("Blocked Trade Analysis\n")
                append("Total Tracked: ${shadow.totalTracked}\n")
                append("Would Have Won: ${shadow.wouldHaveWon}\n")
                append("Would Have Lost: ${shadow.wouldHaveLost}\n")
                append("Top Mode: ${ShadowLearningEngine.getTopTrackedMode() ?: "—"}")
            }) })

        val dominance   = CryptoAltScannerAI.getDominanceCycleSignal()
        val regimeShort = when {
            dominance.contains("BULL", ignoreCase = true) -> "BULL"
            dominance.contains("BEAR", ignoreCase = true) -> "BEAR"
            dominance.contains("MEME", ignoreCase = true) -> "MEME"
            dominance.contains("MID",  ignoreCase = true) -> "MID"
            else -> dominance.take(4)
        }
        val regimeColor = when {
            dominance.contains("BULL", ignoreCase = true) -> green
            dominance.contains("BEAR", ignoreCase = true) -> red
            else -> amber
        }
        row2.addView(buildIconTile("📊", "Regimes", regimeShort, regimeColor
        ) { showAiDialog("📊 Regimes",
            buildString {
                append("Market Dominance Cycle\n")
                append("Signal: $dominance\n")
                append("Fear & Greed: ${CryptoAltScannerAI.getCryptoFearGreed()}/100\n")
                append("Sector Dominance: $dominance")
            }) })

        val plbLayers = PerpsLearningBridge.getConnectedLayerCount()
        val plbSyncs  = PerpsLearningBridge.getCrossLayerSyncs()
        row2.addView(buildIconTile("🔗", "Layers",
            "${plbSyncs}s/${plbLayers}L",
            if (plbLayers > 0) blue else muted
        ) { showAiDialog("🔗 Perps Learning Bridge",
            buildString {
                append("Cross-Layer Sync Engine\n")
                append("Connected Layers: $plbLayers\n")
                append("Cross-Layer Syncs: $plbSyncs\n")
                append("Status: ${if (plbLayers > 0) "Active" else "Idle"}")
            }) })

        val alCount = AdaptiveLearningEngine.getTradeCount()
        row2.addView(buildIconTile("📐", "Adapt",
            if (alCount > 0) "$alCount" else "NEW",
            if (alCount > 100) green else if (alCount > 0) amber else muted
        ) { showAiDialog("📐 Adaptive Learning",
            buildString {
                append("Adaptive Learning Engine\n")
                append("LIVE model terminals: $alCount\n")
                append("Excludes legacy, PAPER/SHADOW and partial-leg history.\n")
                append("Status: ${if (alCount > 100) "Mature" else if (alCount > 0) "Learning" else "New"}")
            }) })

        val fg = CryptoAltScannerAI.getCryptoFearGreed()
        row2.addView(buildIconTile("🌡️", "F&G",
            "$fg/100",
            if (fg > 60) green else if (fg < 30) red else amber
        ) { showAiDialog("🌡️ Fear & Greed",
            buildString {
                append("Crypto Fear & Greed Index\n")
                append("Current: $fg/100\n")
                append("Sentiment: ${when { fg > 75 -> "Extreme Greed"; fg > 60 -> "Greed"; fg < 25 -> "Extreme Fear"; fg < 40 -> "Fear"; else -> "Neutral" }}\n")
                append("Sector Dominance: $dominance")
            }) })

        val dynCount = DynamicAltTokenRegistry.getTokenCount()
        row2.addView(buildIconTile("🌐", "Tokens",
            "$dynCount",
            if (dynCount > 100) teal else amber
        ) { showAiDialog("🌐 Token Registry",
            buildString {
                append("Dynamic Alt Token Registry\n")
                append("Total Tokens: $dynCount\n")
                append("Dynamic: ${DynamicAltTokenRegistry.getDynamicCount()}\n")
                append("Trending: ${DynamicAltTokenRegistry.getTrendingTokens().size}\n")
                append("Boosted: ${DynamicAltTokenRegistry.getBoostedTokens().size}")
            }) })

        grid.addView(row2)
        llContent.addView(grid)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // AI DETAIL DIALOG
    // ═══════════════════════════════════════════════════════════════════════════
    private fun showAiDialog(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun buildIconTile(emoji: String, label: String, stat: String, color: Int, onClick: (() -> Unit)? = null): LinearLayout {
        return vBox(card, 10, 8).apply {
            layoutParams = llp(0, wrap, 1f).apply { marginEnd = 6 }
            gravity = android.view.Gravity.CENTER
            addView(tv(emoji, 20f, white).apply { gravity = android.view.Gravity.CENTER })
            addView(tv(label, 10f, muted).apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = llp(wrap, wrap).apply { topMargin = 2 }
            })
            addView(tv(stat, 9f, color, mono = true).apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = llp(wrap, wrap).apply { topMargin = 1 }
            })
            if (onClick != null) {
                isClickable = true; isFocusable = true
                setOnClickListener { onClick() }
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33F5F7FF), null, null)
            }
        }
    }

    private fun buildShadowFDGPanel() {
        val shadow  = ShadowLearningEngine.getBlockedTradeStats()
        val topMode = ShadowLearningEngine.getTopTrackedMode() ?: "—"
        val tile    = buildTile(indigo, "👁️ Shadow FDG", "Blocked Trade Analysis", indigo) { showShadowFDGDetailDialog() }
        val row     = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(row, "Tracked",   "${shadow.totalTracked}", white, 1f)
        addStatChip(row, "Would Win", "${shadow.wouldHaveWon}", green, 1f)
        addStatChip(row, "Would Lose","${shadow.wouldHaveLost}", red,  1f)
        addStatChip(row, "Top Mode",  topMode, indigo, 1f)
        tile.addView(row); llContent.addView(tile)
    }

    private fun buildHiveMindPanel() {
        // ── Collective Intelligence AI ─────────────────────────────────────────
        val ci      = CollectiveIntelligenceAI.getStats()
        val tile    = buildTile(amber, "🐝 Hive Mind", "Collective Intelligence", amber) { showHiveMindDetailDialog() }
        val row1    = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(row1, "Patterns",   "${ci.cachedPatterns}",   white,  1f)
        addStatChip(row1, "Modes",      "${ci.cachedModes}",      amber,  1f)
        addStatChip(row1, "Consensus",  "${ci.cachedConsensus}",  green,  1f)
        addStatChip(row1, "Anomalies",  "${ci.anomaliesDetected}",red,    1f)
        tile.addView(row1)

        val row2    = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
        addStatChip(row2, "Conf Thresh","${ci.dynamicConfThreshold}%", purple, 1f)
        val enabled = if (ci.isEnabled) "LIVE" else "OFFLINE"
        val enabledCol = if (ci.isEnabled) green else muted
        addStatChip(row2, "Network",    enabled,                  enabledCol, 1f)
        val hotMints = CollectiveIntelligenceAI.getNetworkHotMints().size
        addStatChip(row2, "Hot Mints",  "$hotMints",              orange, 1f)
        val activeSignals = CollectiveIntelligenceAI.getActiveNetworkSignals().size
        addStatChip(row2, "Signals",    "$activeSignals",         blue,   1f)
        tile.addView(row2)
        llContent.addView(tile)

        // ── AI Cross-Talk ──────────────────────────────────────────────────────
        val ctStats  = AICrossTalk.getStats()          // returns a formatted String
        val ctTile   = buildTile(indigo, "🔗 AI Cross-Talk", "Multi-AI Coordination", indigo)
        ctTile.addView(tv(ctStats, 10f, muted, mono = true).apply {
            setPadding(0, 6, 0, 4)
        })

        // Cross-Talk Fusion snapshot
        val snap = CrossTalkFusionEngine.getSnapshot()
        if (snap != null) {
            val snapRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
            val fusionSources = CrossTalkFusionEngine.getStats()["activeSources"] ?: 0
            val fusionSignals = CrossTalkFusionEngine.getStats()["totalSignals"] ?: 0
            addStatChip(snapRow, "Sources",  "$fusionSources",  blue,  1f)
            addStatChip(snapRow, "Signals",  "$fusionSignals",  amber, 1f)
            ctTile.addView(snapRow)
        }
        llContent.addView(ctTile)

        // ── Adaptive Learning Engine ───────────────────────────────────────────
        val alTile  = buildTile(teal, "📐 Adaptive Learning", "Observed LIVE terminal model", teal)
        val alRow   = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        val alCount = AdaptiveLearningEngine.getTradeCount()
        val alStatus = AdaptiveLearningEngine.getStatus()
        addStatChip(alRow, "Model closes",  "$alCount",   white, 1f)
        addStatChip(alRow, "Status",  alStatus.take(8), teal, 2f)
        alTile.addView(alRow)
        alTile.addView(tv("Excludes legacy, PAPER/SHADOW and partial-leg history.", 11f, muted))

        // Top feature weights
        val weights = try { AdaptiveLearningEngine.getDetailedWeights() } catch (_: Exception) { emptyMap<String, Double>() }
        if (weights.isNotEmpty()) {
            val wRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
            weights.entries.sortedByDescending { it.value }.take(4).forEach { (k, v) ->
                val col = when {
                    v > 1.5  -> green
                    v > 1.0  -> amber
                    v < 0.5  -> red
                    else     -> muted
                }
                addStatChip(wRow, k.take(6), "${"%.2f".format(v)}×", col, 1f)
            }
            alTile.addView(wRow)
        }
        llContent.addView(alTile)

        // ── Behavior Learning ──────────────────────────────────────────────────
        val bl       = BehaviorLearning.getInsights()
        val blTile   = buildTile(pink, "🧬 Behavior Learning", "Pattern Recognition", pink)
        val blRow    = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(blRow, "Trades",    "${BehaviorLearning.getTradeCount()}", white,  1f)
        addStatChip(blRow, "Good Pat",  "${bl.totalGoodPatterns}",             green,  1f)
        addStatChip(blRow, "Bad Pat",   "${bl.totalBadPatterns}",              red,    1f)
        addStatChip(blRow, "Best Mode", bl.bestTradingMode.take(7),            amber,  1f)
        blTile.addView(blRow)
        if (bl.topGoodPatterns.isNotEmpty()) {
            val top = bl.topGoodPatterns.first()
            blTile.addView(tv("Best: ${top.signature.take(28)} → WR ${"%.0f".format(top.winRate)}% avg ${"%.1f".format(top.avgPnl)}%", 9f, muted, mono = true).apply {
                setPadding(0, 4, 0, 2)
            })
        }
        llContent.addView(blTile)

        // ── Perps Learning Bridge ──────────────────────────────────────────────
        val plbTile  = buildTile(orange, "🌉 Learning Bridge", "Cross-Layer Sync", orange)
        val plbRow   = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        val plbEvents= PerpsLearningBridge.getTotalLearningEvents()
        val plbSyncs = PerpsLearningBridge.getCrossLayerSyncs()
        val plbLayers= PerpsLearningBridge.getConnectedLayerCount()
        addStatChip(plbRow, "Events",  "$plbEvents", white,  1f)
        addStatChip(plbRow, "Syncs",   "$plbSyncs",  green,  1f)
        addStatChip(plbRow, "Layers",  "$plbLayers", blue,   1f)
        val plbStats = PerpsLearningBridge.getLayerPerpsStats()
        val bestLayer = plbStats.maxByOrNull { it.value.first }
        if (bestLayer != null) {
            addStatChip(plbRow, bestLayer.key.take(5), "${"%.0f".format(bestLayer.value.first)}%WR", orange, 1f)
        }
        plbTile.addView(plbRow)
        llContent.addView(plbTile)
    }

    private fun buildSectorHeatPanel() {
        val sectors  = CryptoAltScannerAI.getSectorHeatSummary()
        val dominant = CryptoAltScannerAI.getDominanceCycleSignal()
        val fg       = CryptoAltScannerAI.getCryptoFearGreed()
        val tile     = buildTile(teal, "🌡️ Sector Heat", dominant, teal)
        val fgRow    = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
        addStatChip(fgRow, "Fear & Greed", "$fg", if (fg > 60) green else if (fg < 40) red else amber, 1f)
        addStatChip(fgRow, "Dominance", dominant, teal, 3f)
        tile.addView(fgRow)
        if (sectors.isNotEmpty()) {
            val sRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
            sectors.entries.take(4).forEach { (name, heat) ->
                addStatChip(sRow, name.take(6), "${"%.0f".format(heat*100)}%", when { heat > 0.7 -> green; heat > 0.4 -> amber; else -> red }, 1f)
            }
            tile.addView(sRow)
        }
        llContent.addView(tile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // TAB ROUTER
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildTabContent() {
        listOf(tabScanner, tabWatchlist, tabPositions, tabSettings).forEachIndexed { i, tv ->
            tv.setBackgroundColor(if (i == currentTab) card else 0)
            tv.setTextColor(if (i == currentTab) white else muted)
        }
        when (currentTab) {
            0    -> buildScannerTab()
            1    -> buildWatchlistTab()
            2    -> buildPositionsTab()
            else -> buildSettingsTab()
        }
    }

    private fun selectTab(index: Int) {
        currentTab = index
        buildFullDashboard()
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // SCANNER TAB — dynamic token universe with search/sort/sector/pagination
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildScannerTab() {
        val total    = DynamicAltTokenRegistry.getTokenCount()
        val trending = DynamicAltTokenRegistry.getTrendingTokens().size
        val boosted  = DynamicAltTokenRegistry.getBoostedTokens().size

        // ── Thin stats strip (compact, no duplication with hero chain row) ─
        val statsRow = hBox(0xFF0D0D14.toInt(), 12, 6).apply { gravity = Gravity.CENTER_VERTICAL }
        statsRow.addView(tv("🔥 $trending trending", 10f, orange).apply { layoutParams = llp(0, wrap, 1f) })
        statsRow.addView(tv("⚡ $boosted boosted", 10f, purple))
        llContent.addView(statsRow)

        // ── Search bar ─────────────────────────────────────────────────────
        val searchBox = EditText(this).apply {
            hint = "Search tokens..."
            setHintTextColor(muted)
            setTextColor(white)
            setBackgroundColor(card)
            setPadding(16, 10, 16, 10)
            textSize = 13f
            setText(scannerSearch)
            layoutParams = llp(match, wrap).apply { topMargin = 2; bottomMargin = 2 }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    scannerSearch = s?.toString() ?: ""
                    scannerPage   = 0
                    renderTokenList()
                }
            })
        }
        llContent.addView(searchBox)

        // ── Sort chips ─────────────────────────────────────────────────────
        val hScroll = HorizontalScrollView(this).apply { layoutParams = llp(match, wrap) }
        val sortInner = hBox().apply { setPadding(12, 4, 12, 4) }
        val sortOptions = listOf(
            "Quality" to SortMode.QUALITY,
            "Trending" to SortMode.TRENDING,
            "Volume" to SortMode.VOLUME,
            "MCap" to SortMode.MCAP,
            "% Change" to SortMode.CHANGE,
            "Newest" to SortMode.NEW,
            "Boosted" to SortMode.BOOSTED,
        )
        for ((label, mode) in sortOptions) {
            val isActive = scannerSortMode == mode
            val chip = tv(label, 10f, if (isActive) white else muted, bold = isActive)
            chip.setBackgroundColor(if (isActive) indigo else card)
            chip.setPadding(10, 4, 10, 4)
            chip.layoutParams = llp(wrap, wrap).apply { marginEnd = 4 }
            chip.setOnClickListener {
                scannerSortMode = mode
                scannerPage     = 0
                renderTokenList()
            }
            sortInner.addView(chip)
        }
        hScroll.addView(sortInner)
        llContent.addView(hScroll)

        // ── Sector filter chips ────────────────────────────────────────────
        val sectors = listOf("All") + DynamicAltTokenRegistry.getAllTokens().map { it.sector }.filter { it.isNotEmpty() }.distinct().sorted()
        val secScroll = HorizontalScrollView(this).apply { layoutParams = llp(match, wrap) }
        val secInner  = hBox().apply { setPadding(12, 2, 12, 6) }
        for (sec in sectors) {
            val isActive = sec == scannerSector
            val chip = tv(sec, 9f, if (isActive) white else muted)
            chip.setBackgroundColor(if (isActive) 0xFF6D28D9.toInt() else 0xFF111827.toInt())
            chip.setPadding(8, 3, 8, 3)
            chip.layoutParams = llp(wrap, wrap).apply { marginEnd = 3 }
            chip.setOnClickListener {
                scannerSector = sec
                scannerPage   = 0
                renderTokenList()
            }
            secInner.addView(chip)
        }
        secScroll.addView(secInner)
        llContent.addView(secScroll)

        // ── Token list ─────────────────────────────────────────────────────
        renderTokenList()
    }


    // Token list anchor tag — we re-add from this index
    private var tokenListStartIdx = -1

    /**
     * V5.0.6905 — log-bucket a price into ~0.25% relative steps.
     *
     * Relative rather than absolute because this registry spans identities
     * priced from 7.4e-11 to 1602.22 in the same list; a fixed epsilon is
     * meaningless across that range. 0.25% is finer than any row displays, so
     * quantising cannot hide a visible change, and it is coarse enough that
     * ordinary feed jitter no longer forces a 150-view teardown.
     */
    private fun quantisePriceForRender6905(v: Double): Long {
        if (!v.isFinite() || v == 0.0) return 0L
        val a = kotlin.math.abs(v)
        return Math.round(kotlin.math.ln(a) / kotlin.math.ln(1.0025))
    }

    private fun renderTokenList() {
        // V5.9.1323 — UI Refresh Throttle Gate (P0-1 surgical).
        // Operator §1: full token list rebuilds were hammering the main thread
        // (buildDynTokenRow + TextView.maybeUpdateHighlightPaths top ANR sites).
        // The gate enforces 1Hz max while bot is active; user taps bypass via
        // force=true elsewhere (search/sort/sector handlers).
        if (!com.lifecyclebot.engine.runtime.UiRefreshGate.shouldRender("CryptoAlt.tokenList")) {
            return
        }

        // V5.0.6373 — SOURCE-OF-CREATION content-diff early-out. Operator snapshot
        // ranked buildDynTokenRow (lines 542/621/1322) at the top of ANR blocking
        // sites. Compute the page signature FIRST (cheap: hashCode of the page's
        // token symbol + price + priceChange + mcap + tab/sort/sector/search/page)
        // and skip the entire remove-and-rebuild pass if identical to the last
        // rendered state. This preserves the 1 Hz refresh cadence for genuine
        // updates while eliminating steady-state Main-thread churn.
        val tokensAll6373 = DynamicAltTokenRegistry.getAllTokens(scannerSortMode)
        val tokensFiltered6373 = tokensAll6373.let { list ->
            var out = list
            if (scannerSector != "All") out = out.filter { it.sector.equals(scannerSector, ignoreCase = true) }
            if (scannerSearch.isNotBlank()) {
                val q = scannerSearch.uppercase()
                out = out.filter { it.symbol.contains(q) || it.name.uppercase().contains(q) || it.sector.uppercase().contains(q) }
            }
            out
        }
        val total6373    = tokensFiltered6373.size
        val fromIdx6373  = scannerPage * PAGE_SIZE
        val toIdx6373    = minOf(fromIdx6373 + PAGE_SIZE, total6373)
        val page6373     = tokensFiltered6373.subList(fromIdx6373.coerceAtMost(total6373), toIdx6373)
        val pageHash6373: Long = run {
            var h = 1125899906842597L // large prime seed
            h = h * 31 + currentTab.toLong()
            h = h * 31 + scannerSortMode.ordinal.toLong()
            h = h * 31 + scannerSector.hashCode().toLong()
            h = h * 31 + scannerSearch.hashCode().toLong()
            h = h * 31 + scannerPage.toLong()
            h = h * 31 + total6373.toLong()
            // V5.0.6905 §THE_EARLY_OUT_COULD_NEVER_FIRE.
            //
            // This hash existed to skip the whole remove-and-rebuild pass when
            // nothing visible changed, and it never skipped once:
            // CRYPTO_ALT_TOKEN_LIST_RENDER_SKIPPED_6373 is absent from the
            // 5.0.6899 counters entirely. The reason is doubleToLongBits on raw
            // prices — every live tick on any one of the rows changes the hash
            // by a fraction the row does not even render, so the guard was
            // invalidated continuously and 150 views were rebuilt at 1Hz.
            //
            // Quantising to buckets coarser than the display means the hash
            // changes only when the rendered output would actually differ. The
            // list still updates on real moves; it stops rebuilding itself over
            // feed jitter.
            for (t in page6373) {
                h = h * 31 + t.symbol.hashCode().toLong()
                h = h * 31 + quantisePriceForRender6905(t.price)
                // priceChange renders to one decimal, so bucket at 0.1
                h = h * 31 + Math.round(t.priceChange24h * 10.0)
                // mcap renders in whole dollars at most
                h = h * 31 + Math.round(t.mcap)
            }
            h
        }
        // Only skip when we already have views laid out for this state (avoids
        // skipping the very first render before the anchor is even set).
        if (pageHash6373 == lastRenderedTokenListHash && tokenListStartIdx >= 0 && llContent.childCount > tokenListStartIdx) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_ALT_TOKEN_LIST_RENDER_SKIPPED_6373") } catch (_: Throwable) {}
            return
        }
        lastRenderedTokenListHash = pageHash6373

        // Remove everything after the controls (search+sort+sector = 4 views added by buildScannerTab)
        // Find the anchor and remove from there
        if (tokenListStartIdx >= 0) {
            while (llContent.childCount > tokenListStartIdx) {
                llContent.removeViewAt(llContent.childCount - 1)
            }
        } else {
            tokenListStartIdx = llContent.childCount
        }

        val tokens = tokensFiltered6373

        val total    = total6373
        val fromIdx  = fromIdx6373
        val toIdx    = toIdx6373
        val page     = page6373

        // Result count
        llContent.addView(tv("$total results  (page ${scannerPage + 1} of ${(total + PAGE_SIZE - 1) / PAGE_SIZE})", 10f, muted).apply {
            setPadding(16, 8, 16, 4)
        })

        if (page.isEmpty()) {
            addEmptyState("No tokens found. Tap 🔄 to refresh.")
            return
        }

        page.forEach { tok ->
            llContent.addView(buildDynTokenRow(tok))
            llContent.addView(thinDivider())
        }

        // Pagination buttons
        val pageRow = hBox(0, 16, 8).apply { gravity = Gravity.CENTER_VERTICAL }
        if (scannerPage > 0) {
            pageRow.addView(tv("← Prev", 12f, blue).apply {
                setBackgroundColor(card); setPadding(12, 6, 12, 6)
                layoutParams = llp(0, wrap, 1f)
                setOnClickListener { scannerPage--; renderTokenList() }
            })
        } else {
            pageRow.addView(View(this).apply { layoutParams = llp(0, 1, 1f) })
        }
        pageRow.addView(tv("${scannerPage + 1} / ${(total + PAGE_SIZE - 1).coerceAtLeast(1) / PAGE_SIZE}", 11f, muted).apply {
            gravity = Gravity.CENTER; layoutParams = llp(0, wrap, 1f)
        })
        if (toIdx < total) {
            pageRow.addView(tv("Next →", 12f, blue).apply {
                setBackgroundColor(card); setPadding(12, 6, 12, 6)
                gravity = Gravity.END
                layoutParams = llp(0, wrap, 1f)
                setOnClickListener { scannerPage++; renderTokenList() }
            })
        } else {
            pageRow.addView(View(this).apply { layoutParams = llp(0, 1, 1f) })
        }
        llContent.addView(pageRow)
    }

    private fun buildDynTokenRow(tok: DynToken): LinearLayout {
        val change    = tok.priceChange24h
        val changeCol = if (change >= 0) green else red
        val openPos   = CryptoAltTrader.getAllPositions().filter {
            it.closeTime == null && (
                it.canonicalAssetKey.equals(tok.canonicalIdentity6544, ignoreCase = true) ||
                (it.dynMint != null && it.dynMint.equals(tok.mint, ignoreCase = true))
            )
        }
        val hasPos = openPos.isNotEmpty()

        // Scale factor (single column, full width)
        val scale = 1.0f

        // ── Card root ──────────────────────────────────────────────────────────
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pH = (10 * scale).toInt(); val pV = (10 * scale).toInt()
            setPadding(pH, pV, pH, pV)
            isClickable = true; isFocusable = true
            background = try {
                if (hasPos)
                    ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_selected_bg)
                else
                    ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_bg)
            } catch (_: Exception) {
                null.also { setBackgroundColor(if (hasPos) 0xFF0D1F2D.toInt() else 0xFF0C1018.toInt()) }
            }
            setOnClickListener { showTokenDetailDialog(tok, openPos) }
        }

        // ── Row 1: Logo | Symbol+MCap | % Change ──────────────────────────────
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        // Logo — exact same as MainActivity
        val logoSize = (32 * scale).toInt()
        val logoView = android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(logoSize, logoSize).also {
                it.marginEnd = (8 * scale).toInt()
            }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = try {
                ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg)
            } catch (_: Exception) { null }
            // Use dexscreener CDN if we have a real mint, else fallback to logoUrl
            val logoUrl = when {
                tok.mint.length > 20 && !tok.mint.startsWith("static:") && !tok.mint.startsWith("cg:") ->
                    "https://cdn.dexscreener.com/tokens/solana/${tok.mint}.png"
                tok.logoUrl.isNotBlank() -> tok.logoUrl
                else -> DynamicAltTokenRegistry.getCoinGeckoLogoUrl(tok.symbol)
            }
            if (logoUrl.isNotBlank()) {
                load(logoUrl) {
                    crossfade(true)
                    placeholder(R.drawable.ic_token_placeholder)
                    error(R.drawable.ic_token_placeholder)
                    allowHardware(false)
                    transformations(CircleCropTransformation())
                }
            } else {
                setImageResource(R.drawable.ic_token_placeholder)
            }
        }
        row1.addView(logoView)

        // Symbol + MCap/Vol column
        val symbolCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        symbolCol.addView(TextView(this).apply {
            text = tok.symbol
            textSize = 16f * scale
            setTextColor(white)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val mcapStr = tok.fmtMcap()
        val liqStr  = when {
            tok.liquidityUsd >= 1_000_000 -> "${"$"}%.1fM".format(tok.liquidityUsd / 1_000_000)
            tok.liquidityUsd >= 1_000     -> "${"$"}%.0fK".format(tok.liquidityUsd / 1_000)
            tok.liquidityUsd > 0          -> "${"$"}%.0f".format(tok.liquidityUsd)
            else                           -> "—"
        }
        symbolCol.addView(TextView(this).apply {
            text = "MC:$mcapStr L:$liqStr"
            textSize = 11f * scale
            setTextColor(muted)
        })
        row1.addView(symbolCol)

        // % change (right-aligned, bold)
        row1.addView(TextView(this).apply {
            text = if (change != 0.0) "%+.1f%%".format(change) else "—"
            textSize = 15f * scale
            setTextColor(if (change != 0.0) changeCol else muted)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        card.addView(row1)

        // V5.0.7022 §A_BAR_YOU_CAN_COMPARE_BETWEEN_ROWS.
        //
        // Every row already ended in a signed percentage. Scanning a list of
        // signed percentages to find the movers is precisely the job a length
        // does better than a numeral, and this is the app's highest-traffic
        // list.
        //
        // NOT A SPARKLINE, deliberately. DynToken carries price,
        // priceChange24h, mcap and volume — and no price HISTORY. A sparkline
        // here would have to be synthesised from a single number, which is
        // drawing a shape the data cannot support. The 24h change is real, so
        // that is what gets drawn.
        //
        // Mapped on a FIXED +/-50% scale rather than normalised per row, because
        // a bar normalised to its own row is only comparable with itself — and
        // comparing rows is the entire point. Past 50% it saturates, and the
        // numeral beside it still carries the exact figure.
        if (change != 0.0 && change.isFinite()) {
            try {
                card.addView(
                    AateComponents6994.barRow(
                        this,
                        label = if (change >= 0) "24H UP" else "24H DOWN",
                        value = (kotlin.math.abs(change) / 50.0 * 100.0).coerceIn(0.0, 100.0),
                        accent = changeCol,
                        showValue = false,
                        labelWidthDp = 58,
                    ),
                )
            } catch (_: Throwable) {}
        }

        // ── Row 2: Source badge | RC | trending/boosted tags ──────────────────
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, (4 * scale).toInt(), 0, 0)
        }

        // Source badge — same style as MainActivity (green, badge_bg)
        val sourceShort = when {
            tok.source.contains("dex_boosted",   true) -> "BS"
            tok.source.contains("jupiter",        true) -> "JUP"
            tok.source.contains("coingecko",      true) -> "CG"
            tok.source.contains("trending",       true) -> "TR"
            tok.source.contains("keyword",        true) -> "DX"
            tok.source.contains("static",         true) -> "ST"
            else -> tok.source.take(3).uppercase()
        }
        row2.addView(TextView(this).apply {
            text = sourceShort
            textSize = 8f * scale
            setTextColor(AateUi.GREEN)   // same green as MainActivity
            setPadding(3, 1, 3, 1)
            background = try {
                ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.badge_bg)
            } catch (_: Exception) { null.also { setBackgroundColor(0xFF0A2A1A.toInt()) } }
        })

        // Sector
        if (tok.sector.isNotBlank() && tok.sector != "Other") {
            row2.addView(TextView(this).apply {
                text = " ${tok.sector}"
                textSize = 9f * scale
                setTextColor(teal)
                typeface = android.graphics.Typeface.MONOSPACE
            })
        }

        // Volume
        if (tok.volume24h > 0) {
            val volStr = when {
                tok.volume24h >= 1_000_000 -> "V:${"$"}%.1fM".format(tok.volume24h / 1_000_000)
                tok.volume24h >= 1_000     -> "V:${"$"}%.0fK".format(tok.volume24h / 1_000)
                else                        -> "V:${"$"}%.0f".format(tok.volume24h)
            }
            row2.addView(TextView(this).apply {
                text = " $volStr"
                textSize = 9f * scale
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
        }

        // Trending rank
        if (tok.isTrending && tok.trendingRank >= 0) {
            row2.addView(TextView(this).apply {
                text = " 🔥#${tok.trendingRank + 1}"
                textSize = 9f * scale
                setTextColor(orange)
            })
        } else if (tok.isBoosted) {
            row2.addView(TextView(this).apply {
                text = " ⚡"
                textSize = 9f * scale
                setTextColor(purple)
            })
        }

        // Open position indicator
        if (hasPos) {
            row2.addView(TextView(this).apply {
                text = "  ● OPEN"
                textSize = 8f * scale
                setTextColor(green)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
        }
        card.addView(row2)

        // ── Row 3: Phase / PnL (only when relevant) ───────────────────────────
        if (hasPos) {
            val pct = openPos.sumOf { it.getPnlPct() } / openPos.size
            val sol = openPos.sumOf { it.getPnlSol() }
            val pnlCol = if (pct >= 0) green else red
            val row3 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, (3 * scale).toInt(), 0, 0)
            }
            row3.addView(TextView(this).apply {
                text = "${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%  ${if (sol >= 0) "+" else ""}${"%.4f".format(sol)}◎"
                textSize = 9f * scale
                setTextColor(pnlCol)
                typeface = android.graphics.Typeface.MONOSPACE
                android.graphics.Typeface.DEFAULT_BOLD
            })
            card.addView(row3)
        }

        // ── Wrapper with bottom margin (same as MainActivity) ─────────────────
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (6 * scale).toInt())
        }
        wrapper.addView(card)
        return wrapper
    }



    private fun showTokenDetailDialog(tok: DynToken, openPositions: List<CryptoAltTrader.AltPosition>) {
        val solPrice = WalletManager.lastKnownSolPrice
        val change   = tok.priceChange24h
        val changeCol = if (change >= 0) green else red

        // ── Root scroll layout ──────────────────────────────────────────────
        val scroll = android.widget.ScrollView(this).apply {
            setBackgroundColor(bg)
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val root = vBox(bg, 0, 0)

        // ── Header: logo + symbol + close button ───────────────────────────
        val header = hBox(0xFF0D0D1A.toInt(), 16, 14).apply { gravity = Gravity.CENTER_VERTICAL }
        val logoSz = (44 * resources.displayMetrics.density).toInt()
        val logoImg = android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(logoSz, logoSz).also { it.marginEnd = 12 }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
            val logoUrl = tok.logoUrl.ifBlank { DynamicAltTokenRegistry.getCoinGeckoLogoUrl(tok.symbol) }
            if (logoUrl.isNotBlank()) load(logoUrl) {
                crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                error(R.drawable.ic_token_placeholder); allowHardware(false)
                transformations(CircleCropTransformation())
            } else setImageResource(R.drawable.ic_token_placeholder)
        }
        header.addView(logoImg)
        val titleCol = vBox().apply { layoutParams = llp(0, wrap, 1f) }
        titleCol.addView(tv("${tok.emoji} ${tok.symbol}", 20f, white, bold = true))
        titleCol.addView(tv(tok.name.take(24), 11f, muted))
        if (tok.sector.isNotBlank()) titleCol.addView(tv(tok.sector, 10f, teal))
        header.addView(titleCol)
        root.addView(header)

        // ── Live price section ─────────────────────────────────────────────
        val priceSection = vBox(card2, 20, 14)
        val priceRow = hBox().apply { gravity = Gravity.BOTTOM }
        priceRow.addView(tv(fmtPrice(tok.price), 26f, white, bold = true, mono = true).apply { layoutParams = llp(0, wrap, 1f) })
        val changeBg = if (change >= 0) 0xFF052E16.toInt() else 0xFF2E0A0A.toInt()
        priceRow.addView(tv("${if (change >= 0) "▲" else "▼"}${"%.2f".format(kotlin.math.abs(change))}%",
            13f, changeCol, bold = true).apply {
            setBackgroundColor(changeBg); setPadding(8, 4, 8, 4)
        })
        priceSection.addView(priceRow)

        // Stats grid
        val statsGrid = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 12 } }
        fun statBox(label: String, value: String, col: Int = white) = vBox(0xFF0F0F1E.toInt(), 8, 8).apply {
            layoutParams = llp(0, wrap, 1f).apply { marginEnd = 4 }
            gravity = Gravity.CENTER
            addView(tv(label, 8f, muted).apply { gravity = Gravity.CENTER })
            addView(tv(value, 12f, col, mono = true, bold = true).apply { gravity = Gravity.CENTER })
        }
        statsGrid.addView(statBox("MCap", tok.fmtMcap(), blue))
        statsGrid.addView(statBox("Volume", tok.volume24h.fmtVol(), teal))
        statsGrid.addView(statBox("Liquidity", tok.liquidityUsd.fmtVol(), purple))
        statsGrid.addView(statBox("Buys/Sells", "${tok.buys24h}/${tok.sells24h}",
            if (tok.buys24h > tok.sells24h) green else red))
        priceSection.addView(statsGrid)
        root.addView(priceSection)
        root.addView(thinDivider())

        // ── Mini price chart (canvas) ──────────────────────────────────────
        val chartContainer = vBox(0xFF08080F.toInt(), 12, 8)
        chartContainer.addView(tv("📊 Price Chart  (loading…)", 10f, muted, bold = true).apply {
            tag = "chartLabel"
        })
        val chartView = MiniPriceChartView(this).apply {
            val dp = resources.displayMetrics.density
            layoutParams = llp(match, (120 * dp).toInt())
        }
        chartContainer.addView(chartView)

        // Timeframe buttons
        val tfRow = hBox().apply {
            layoutParams = llp(match, wrap).apply { topMargin = 6 }
            gravity = Gravity.CENTER
        }
        val timeframes = listOf("1m", "5m", "15m", "1H")
        var selectedTf = "15m"
        val tfBtns = mutableListOf<TextView>()

        fun loadChart(tf: String) {
            selectedTf = tf
            tfBtns.forEach { btn ->
                val isSelected = btn.text == tf
                btn.setTextColor(if (isSelected) green else muted)
                btn.setBackgroundColor(if (isSelected) 0xFF0D2E1A.toInt() else 0x00000000)
            }
            val labelTv = chartContainer.findViewWithTag<TextView>("chartLabel")
            labelTv?.text = "📊 Price Chart  ($tf)"
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    // V5.9.57: Unified multi-source chart fetcher.
                    // Tries Birdeye (Solana mints) → CoinGecko (cg:<id>) →
                    // Yahoo (known tickers) → synth (current price + 24h chg).
                    // Previously BirdeyeApi was the only source and silently
                    // failed to rate-limit (no key, 10 req/min), leaving every
                    // chart stuck on "Waiting for price data…".
                    // V5.9.943 — Use fetchCandles() to get full OHLCV (open/high/low/close/vol)
                    // and feed setCandles() so the chart renders REAL candlesticks + volume bars,
                    // not a flat collapsed line. fetchCandles falls back through Birdeye → CG →
                    // Yahoo → synth, so this is strictly an upgrade over fetch().
                    val candles = com.lifecyclebot.network.ChartHistoryFetcher.fetchCandles(
                        mint          = tok.mint,
                        symbol        = tok.symbol,
                        timeframe     = tf,
                        currentPrice  = tok.price,
                        change24hPct  = tok.priceChange24h,
                        count         = 60,
                    )

                    withContext(Dispatchers.Main) {
                        if (candles.size >= 2) {
                            chartView.setCandles(candles)
                            val hasVol = candles.any { it.volumeH1 > 0 || it.volume24h > 0 }
                            val volTag = if (hasVol) " +vol" else ""
                            val label = when {
                                candles.size > 10 -> "📊 Price Chart  ($tf)  ${candles.size} candles$volTag"
                                else              -> "📊 Price Chart  (24h snapshot)"
                            }
                            labelTv?.text = label
                        } else {
                            labelTv?.text = "📊 Price Chart  (no data)"
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        for (tf in timeframes) {
            val btn = tv(tf, 11f, muted)
            btn.setPadding(14, 6, 14, 6)
            btn.setOnClickListener { loadChart(tf) }
            tfBtns.add(btn)
            tfRow.addView(btn)
        }
        chartContainer.addView(tfRow)
        root.addView(chartContainer)
        root.addView(thinDivider())

        // ── Open Positions ─────────────────────────────────────────────────
        if (openPositions.isNotEmpty()) {
            val posSection = vBox(card, 16, 12)
            posSection.addView(tv("📍 Open Positions (${openPositions.size})", 13f, green, bold = true).apply {
                layoutParams = llp(match, wrap).apply { bottomMargin = 8 }
            })
            openPositions.forEach { pos ->
                val pnlPct  = pos.getPnlPct()
                val pnlSol  = pos.getPnlSol()
                val pnlUsd  = pnlSol * solPrice
                val valSol  = pos.sizeSol + pnlSol
                val valUsd  = valSol * solPrice
                val pnlCol  = if (pnlPct >= 0) green else red
                val elapsed = (System.currentTimeMillis() - pos.openTime) / 60_000

                // Direction badge
                val posHeader = hBox().apply { gravity = Gravity.CENTER_VERTICAL }
                posHeader.addView(tv("${pos.direction.emoji} ${pos.leverageLabel}", 12f,
                    if (pos.direction.name == "LONG") green else red, bold = true).apply {
                    layoutParams = llp(0, wrap, 1f)
                })
                posHeader.addView(tv("${elapsed}m ago", 10f, muted, mono = true))
                posSection.addView(posHeader)

                // Entry → current price
                val entryCurrentRow = hBox().apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 4 }
                    gravity = Gravity.CENTER_VERTICAL
                }
                entryCurrentRow.addView(tv("Entry", 9f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                entryCurrentRow.addView(tv("${fmtPrice(pos.entryPrice)}  →  ${fmtPrice(tok.price)}", 11f, white, mono = true))
                posSection.addView(entryCurrentRow)

                // P&L row — big and prominent
                val pnlBlock = vBox(if (pnlPct >= 0) 0xFF052E16.toInt() else 0xFF2E0A0A.toInt(), 8, 10).apply {
                    layoutParams = llp(match, wrap).apply { topMargin = 6 }
                }
                val pnlMainRow = hBox().apply { gravity = Gravity.CENTER_VERTICAL }
                pnlMainRow.addView(tv("P&L", 10f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                pnlMainRow.addView(tv("${if (pnlPct >= 0) "+" else ""}${"%.2f".format(pnlPct)}%",
                    18f, pnlCol, bold = true, mono = true))
                pnlBlock.addView(pnlMainRow)

                val pnlSubRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 2 } }
                pnlSubRow.addView(tv("Unrealised", 9f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                val pnlDetail = "${if (pnlSol >= 0) "+" else ""}${"%.4f".format(pnlSol)}◎" +
                    if (solPrice > 0) "  ≈\$${"%.2f".format(pnlUsd)}" else ""
                pnlSubRow.addView(tv(pnlDetail, 10f, pnlCol, mono = true))
                pnlBlock.addView(pnlSubRow)
                posSection.addView(pnlBlock)

                // Current value row
                val valRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 6 } }
                valRow.addView(tv("Current Value", 10f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                val valStr = "${"%.4f".format(valSol)}◎" + if (solPrice > 0) "  ≈\$${"%.2f".format(valUsd)}" else ""
                valRow.addView(tv(valStr, 11f, white, mono = true))
                posSection.addView(valRow)

                // TP / SL row
                val tpPct = if (pos.entryPrice > 0) ((pos.takeProfitPrice / pos.entryPrice - 1) * 100).toInt() else 0
                val slPct = if (pos.entryPrice > 0) ((1 - pos.stopLossPrice / pos.entryPrice) * 100).toInt() else 0
                val tpSlRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 4 } }
                tpSlRow.addView(tv("TP: +$tpPct%", 10f, green, mono = true).apply { layoutParams = llp(0, wrap, 1f) })
                tpSlRow.addView(tv("SL: -$slPct%", 10f, red, mono = true))
                posSection.addView(tpSlRow)

                // V5.9.118: Peak Gain / Profit-Lock badge — same visual as the
                // main meme trader tile. Shows the peak pnl the position has
                // reached and where the fluid profit-floor lock is armed, so
                // the user can SEE locks at a glance in the alts trader too.
                if (pos.highestPnlPct >= 10.0) {
                    val holdSecs = ((System.currentTimeMillis() - pos.openTime) / 1000.0).coerceAtLeast(0.0)
                    val lockLevel = try {
                        val stop = com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                            modeDefaultStop = 20.0,
                            currentPnlPct = pnlPct,
                            peakPnlPct = pos.highestPnlPct,
                            holdTimeSeconds = holdSecs,
                            volatility = 50.0,
                        )
                        if (stop > 0.0) stop else null
                    } catch (_: Exception) { null }

                    val peakCol = if (pos.highestPnlPct >= 100.0) 0xFFFACC15.toInt() else muted
                    val peakTxt = "Peak +${pos.highestPnlPct.toInt()}%"
                    val lockTxt = if (lockLevel != null) " · lock +${lockLevel.toInt()}%" else ""
                    val peakRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 2 } }
                    peakRow.addView(tv("🎯 $peakTxt$lockTxt", 10f, peakCol, mono = true).apply {
                        layoutParams = llp(match, wrap)
                        gravity = Gravity.END
                    })
                    posSection.addView(peakRow)
                }

                // Size row
                val sizeRow = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 2 } }
                sizeRow.addView(tv("Size", 10f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                sizeRow.addView(tv("${"%.4f".format(pos.sizeSol)}◎", 10f, muted, mono = true))
                posSection.addView(sizeRow)

                posSection.addView(thinDivider())
            }

            // V5.9.293: Removed "Close All" button — bot manages all exits.
            root.addView(posSection)
            root.addView(thinDivider())
        }

        // ── Market Details section ─────────────────────────────────────────
        val detailSection = vBox(card, 16, 12)
        detailSection.addView(tv("📈 Market Details", 12f, muted, bold = true).apply {
            layoutParams = llp(match, wrap).apply { bottomMargin = 6 }
        })
        fun detailRow(label: String, value: String, col: Int = white) {
            val r = hBox().apply { layoutParams = llp(match, wrap).apply { topMargin = 3 } }
            r.addView(tv(label, 10f, muted).apply { layoutParams = llp(0, wrap, 1f) })
            r.addView(tv(value, 10f, col, mono = true))
            detailSection.addView(r)
        }
        detailRow("Price", fmtPrice(tok.price))
        detailRow("24h Change", "${if (change >= 0) "+" else ""}${"%.2f".format(change)}%", changeCol)
        detailRow("Market Cap", tok.fmtMcap(), blue)
        detailRow("Liquidity", tok.liquidityUsd.fmtVol(), teal)
        detailRow("Volume 24h", tok.volume24h.fmtVol())
        detailRow("Buys 24h", tok.buys24h.toString(), green)
        detailRow("Sells 24h", tok.sells24h.toString(), red)
        detailRow("Buy/Sell Ratio", if ((tok.buys24h + tok.sells24h) > 0)
            "${"%.1f".format(tok.buys24h.toDouble() / (tok.buys24h + tok.sells24h) * 100)}% buys" else "—",
            if (tok.buys24h > tok.sells24h) green else red)
        if (tok.sector.isNotBlank()) detailRow("Sector", tok.sector, teal)
        if (tok.ageHours > 0) detailRow("Age", "${"%.1f".format(tok.ageHours)}h")
        detailRow("Source", tok.source)
        root.addView(detailSection)

        // ── Bottom action buttons ──────────────────────────────────────────
        val actionRow = hBox(0xFF0D0D1A.toInt(), 16, 14)
        val watchBtn = tv("📌 Watch", 13f, blue, bold = true).apply {
            setBackgroundColor(0xFF0A1929.toInt()); setPadding(16, 10, 16, 10)
            layoutParams = llp(0, wrap, 1f).apply { marginEnd = 8 }
            gravity = Gravity.CENTER
        }
        actionRow.addView(watchBtn)
        root.addView(actionRow)

        scroll.addView(root)

        // ── Build & show dialog ────────────────────────────────────────────
        val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(scroll)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Wire buttons now that dialog exists
        watchBtn.setOnClickListener {
            WatchlistEngine.addToWatchlist(tok.symbol, tok.mint)
            Toast.makeText(this, "📌 ${tok.symbol} added to watchlist", Toast.LENGTH_SHORT).show()
        }
        // V5.9.293: Close All wiring removed — bot manages all exits automatically.

        // Close on back tap anywhere outside content
        scroll.setOnClickListener { /* consume */ }
        dialog.show()

        // Kick off chart load
        loadChart("15m")

        // V5.9.3: Live data refresh for static_enum tokens — they start with 0 price/mcap
        // until PerpsMarketDataFetcher and discovery cycle populate them.
        // Fetch price now so the dialog shows real data immediately.
        if (tok.source.contains("static") || tok.price <= 0.0) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    // Find the PerpsMarket for this symbol
                    val market = com.lifecyclebot.perps.PerpsMarket.values()
                        .firstOrNull { it.symbol.equals(tok.symbol, ignoreCase = true) }
                    if (market != null) {
                        val data = com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(market)
                        if (data.price > 0) {
                            // Feed back into registry
                            DynamicAltTokenRegistry.updateStaticPrice(
                                symbol    = market.symbol,
                                price     = data.price,
                                change24h = data.priceChange24hPct,
                                mcap      = 0.0,
                                vol24h    = data.volume24h,
                                priceObservedAtMs8372 = data.lastUpdate,
                            )
                            // Update dialog UI
                            val livePrice     = data.price
                            val liveChange    = data.priceChange24hPct
                            val liveChangeCol = if (liveChange >= 0) green else red
                            withContext(Dispatchers.Main) {
                                // Refresh price row — find the big price TextView (first child of priceSection)
                                (priceSection.getChildAt(0) as? android.view.ViewGroup)?.let { row ->
                                    (row.getChildAt(0) as? TextView)?.text = fmtPrice(livePrice)
                                    (row.getChildAt(1) as? TextView)?.apply {
                                        text = "${if (liveChange >= 0) "▲" else "▼"}${"%.2f".format(kotlin.math.abs(liveChange))}%"
                                        setTextColor(liveChangeCol)
                                    }
                                }
                                // Refresh detail rows — find by position in detailSection
                                // detailSection children: header(0), price-row(1), change-row(2), ...
                                fun updateDetailRow(idx: Int, newVal: String, col: Int = white) {
                                    (detailSection.getChildAt(idx) as? android.view.ViewGroup)
                                        ?.let { (it.getChildAt(1) as? TextView)?.apply { text = newVal; setTextColor(col) } }
                                }
                                updateDetailRow(1, fmtPrice(livePrice))
                                updateDetailRow(2, "${if (liveChange >= 0) "+" else ""}${"%.2f".format(liveChange)}%", liveChangeCol)
                                if (data.volume24h > 0)
                                    updateDetailRow(4, data.volume24h.fmtVol())
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Simple canvas line/sparkline chart for token price display.
     * Draws last N close prices as a smooth line with gradient fill.
     */
    /**
     * V5.9.943 — Full OHLCV candlestick + volume chart.
     *
     * Backwards compatible:
     *   - setSimpleLine(List<Double>) — legacy line/sparkline mode (used by
     *     callers that still pass close-price-only data).
     *   - setCandles(List<Candle>)     — REAL candle mode. Each candle renders
     *     as body (open→close, green if up else red) + wick (high→low).
     *     Volume sub-panel at the bottom takes ~24% of canvas height.
     *
     * Indicators (when in candle mode):
     *   - SMA20 overlay (orange thin line)
     *   - Last-price tag right-edge (highlighted close color)
     *   - High/low Y-axis labels
     *   - Faint horizontal grid
     */
    inner class MiniPriceChartView @JvmOverloads constructor(
        ctx: android.content.Context, attrs: android.util.AttributeSet? = null
    ) : android.view.View(ctx, attrs) {

        private var prices: List<Double> = emptyList()
        private var candles: List<com.lifecyclebot.data.Candle> = emptyList()

        private val linePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.5f * resources.displayMetrics.density
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
        private val wickPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 1.2f * resources.displayMetrics.density
            style = android.graphics.Paint.Style.STROKE
        }
        private val bodyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
        private val smaPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFA500.toInt()
            strokeWidth = 1.5f * resources.displayMetrics.density
            style = android.graphics.Paint.Style.STROKE
        }
        private val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color     = AateUi.TEXT_MUTED
            textSize  = 9f * resources.displayMetrics.scaledDensity
            typeface  = android.graphics.Typeface.MONOSPACE
        }
        private val priceTagPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize  = 10f * resources.displayMetrics.scaledDensity
            typeface  = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.RIGHT
        }
        private val gridPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1A2632.toInt()
            strokeWidth = 0.7f
            style = android.graphics.Paint.Style.STROKE
        }

        fun setCandles(cs: List<com.lifecyclebot.data.Candle>) {
            candles = cs.filter { it.priceUsd > 0 }
            prices  = emptyList()
            invalidate()
        }

        fun setSimpleLine(pts: List<Double>) {
            prices = pts.filter { it > 0 }
            candles = emptyList()
            invalidate()
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            if (candles.size >= 2) {
                drawCandleChart(canvas)
            } else if (prices.size >= 2) {
                drawLineChart(canvas)
            } else {
                val p = android.graphics.Paint().apply {
                    color = AateUi.STROKE_SOFT
                    textSize = 12f * resources.displayMetrics.scaledDensity
                    isAntiAlias = true
                }
                canvas.drawText("Waiting for price data…", 16f, height / 2f, p)
            }
        }

        private fun drawCandleChart(canvas: android.graphics.Canvas) {
            val padL = 56f; val padR = 56f; val padT = 12f; val padB = 24f
            val totalH = height.toFloat() - padT - padB
            val priceH = totalH * 0.76f
            val volGap = 4f
            val volH   = totalH - priceH - volGap
            val w = width.toFloat() - padL - padR

            val pMin = candles.minOf { if (it.lowUsd > 0) it.lowUsd else it.priceUsd }
            val pMax = candles.maxOf { if (it.highUsd > 0) it.highUsd else it.priceUsd }
            val pRange = if (pMax > pMin) pMax - pMin else (pMin.coerceAtLeast(1.0) * 0.01)

            val vols = candles.map { if (it.volumeH1 > 0) it.volumeH1 else it.volume24h }
            val vMax = vols.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0

            val n = candles.size
            val candleSlot = w / n
            val bodyW = (candleSlot * 0.70f).coerceAtLeast(1f)

            fun xCenter(i: Int) = padL + candleSlot * (i + 0.5f)
            fun yPrice(v: Double) = padT + priceH - ((v - pMin) / pRange * priceH).toFloat()
            fun yVolBase() = padT + priceH + volGap + volH
            fun yVol(v: Double) = yVolBase() - ((v / vMax) * volH).toFloat()

            for (k in 1..3) {
                val y = padT + priceH * k / 4f
                canvas.drawLine(padL, y, padL + w, y, gridPaint)
            }

            val greenC = AateUi.GREEN
            val redC   = AateUi.RED

            for ((i, c) in candles.withIndex()) {
                val o = if (c.openUsd > 0) c.openUsd else c.priceUsd
                val cl = c.priceUsd
                val hi = if (c.highUsd > 0) c.highUsd else maxOf(o, cl)
                val lo = if (c.lowUsd  > 0) c.lowUsd  else minOf(o, cl)
                val up = cl >= o
                val col = if (up) greenC else redC

                val cx = xCenter(i)
                wickPaint.color = col
                canvas.drawLine(cx, yPrice(hi), cx, yPrice(lo), wickPaint)

                val yo = yPrice(o)
                val yc = yPrice(cl)
                val top = minOf(yo, yc)
                val bot = maxOf(yo, yc)
                val left = cx - bodyW / 2f
                val right = cx + bodyW / 2f
                val bodyTop = top
                val bodyBot = if ((bot - top) < 1f) top + 1f else bot
                bodyPaint.color = col
                canvas.drawRect(left, bodyTop, right, bodyBot, bodyPaint)

                if (vMax > 0 && volH > 0) {
                    val v = if (c.volumeH1 > 0) c.volumeH1 else c.volume24h
                    if (v > 0) {
                        val barTop = yVol(v)
                        val barBot = yVolBase()
                        val translucentCol = (col and 0x00F5F7FF.toInt()) or (0x80 shl 24)
                        bodyPaint.color = translucentCol
                        canvas.drawRect(left, barTop, right, barBot, bodyPaint)
                    }
                }
            }

            if (n >= 20) {
                val sma = ArrayList<Float>(n)
                var sum = 0.0
                val closes = candles.map { it.priceUsd }
                for (i in 0 until n) {
                    sum += closes[i]
                    if (i >= 20) sum -= closes[i - 20]
                    if (i >= 19) {
                        sma.add(yPrice(sum / 20.0))
                    }
                }
                val path = android.graphics.Path()
                var first = true
                for ((j, y) in sma.withIndex()) {
                    val i = j + 19
                    val xc = xCenter(i)
                    if (first) { path.moveTo(xc, y); first = false }
                    else        { path.lineTo(xc, y) }
                }
                canvas.drawPath(path, smaPaint)
            }

            fun fmt(v: Double) = when {
                v >= 1000  -> "$%.0f".format(v)
                v >= 1     -> "$%.4f".format(v)
                v >= 0.001 -> "$%.6f".format(v)
                else       -> "$%.8f".format(v)
            }
            labelPaint.textAlign = android.graphics.Paint.Align.LEFT
            canvas.drawText(fmt(pMax), 2f, padT + 10, labelPaint)
            canvas.drawText(fmt(pMin), 2f, padT + priceH, labelPaint)
            if (volH > 4f && vMax > 0) {
                val vLab = when {
                    vMax >= 1_000_000 -> "%.1fM".format(vMax / 1_000_000)
                    vMax >= 1_000     -> "%.1fK".format(vMax / 1_000)
                    else              -> "%.0f".format(vMax)
                }
                canvas.drawText("V:$vLab", 2f, padT + priceH + volGap + 10, labelPaint)
            }

            val last = candles.last()
            val lastUp = last.priceUsd >= (if (last.openUsd > 0) last.openUsd else last.priceUsd)
            priceTagPaint.color = if (lastUp) greenC else redC
            val tagY = yPrice(last.priceUsd) + 4f
            canvas.drawText(fmt(last.priceUsd), padL + w + padR - 2f, tagY, priceTagPaint)

            val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lastUp) greenC else redC
                style = android.graphics.Paint.Style.FILL
            }
            canvas.drawCircle(xCenter(n - 1), yPrice(last.priceUsd), 3f * resources.displayMetrics.density, dotPaint)
        }

        private fun drawLineChart(canvas: android.graphics.Canvas) {
            val padL = 48f; val padR = 12f; val padT = 12f; val padB = 24f
            val w = width.toFloat() - padL - padR
            val h = height.toFloat() - padT - padB
            val mn = prices.min()
            val mx = prices.max()
            val range = if (mx > mn) mx - mn else mn * 0.01

            val isPositive = prices.last() >= prices.first()
            val lineColor  = if (isPositive) AateUi.GREEN else AateUi.RED
            val fillColor  = if (isPositive) 0x1416E6A1.toInt() else 0x14FF4D6D.toInt()
            linePaint.color = lineColor
            fillPaint.color = fillColor

            fun px(i: Int) = padL + i.toFloat() / (prices.size - 1) * w
            fun py(v: Double) = padT + h - ((v - mn) / range * h).toFloat()

            val fillPath = android.graphics.Path()
            fillPath.moveTo(px(0), padT + h)
            prices.forEachIndexed { i, v -> fillPath.lineTo(px(i), py(v)) }
            fillPath.lineTo(px(prices.size - 1), padT + h)
            fillPath.close()
            canvas.drawPath(fillPath, fillPaint)

            val linePath = android.graphics.Path()
            prices.forEachIndexed { i, v ->
                if (i == 0) linePath.moveTo(px(i), py(v)) else linePath.lineTo(px(i), py(v))
            }
            canvas.drawPath(linePath, linePaint)

            fun fmtLabel(v: Double) = when {
                v >= 1000 -> "$%.0f".format(v)
                v >= 1    -> "$%.4f".format(v)
                v >= 0.001 -> "$%.6f".format(v)
                else       -> "$%.8f".format(v)
            }
            canvas.drawText(fmtLabel(mx), 2f, padT + 4, labelPaint)
            canvas.drawText(fmtLabel(mn), 2f, padT + h, labelPaint)
            val lastY = py(prices.last())
            val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = lineColor
                style = android.graphics.Paint.Style.FILL
            }
            canvas.drawCircle(px(prices.size - 1), lastY, 4f * resources.displayMetrics.density, dotPaint)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // WATCHLIST TAB
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildWatchlistTab() {
        val watchlistItems   = WatchlistEngine.getWatchlist()
        val probationEntries = com.lifecyclebot.engine.GlobalTradeRegistry.getProbationEntries()

        // ── Column visibility (mirrors MainActivity 3-column layout) ───────────
        val openPositions = CryptoAltTrader.getAllPositions().filter { it.closeTime == null }
        val hasProb  = probationEntries.isNotEmpty()
        val hasOpen  = openPositions.isNotEmpty()
        val colCount = listOfNotNull(
            if (hasProb) "prob" else null,
            "watch",
            if (hasOpen) "pos" else null
        ).size
        val scaleFactor = when (colCount) { 3 -> 0.85f; 2 -> 0.92f; else -> 1.0f }

        // ── Header row: Probation(n) | Watchlist(n) | Positions(n) ───────────
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = llp(match, wrap).apply { bottomMargin = 4 }
        }
        if (hasProb) {
            headerRow.addView(TextView(this).apply {
                text = "⏳ Probation (${probationEntries.size})"
                textSize = 11f * scaleFactor
                setTextColor(amber); typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
            })
        }
        headerRow.addView(TextView(this).apply {
            text = "⭐ Watchlist (${watchlistItems.size})"
            textSize = 11f * scaleFactor
            setTextColor(blue); typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, wrap, 1.4f)
        })
        if (hasOpen) {
            headerRow.addView(TextView(this).apply {
                text = "🟢 Positions (${openPositions.size})"
                textSize = 11f * scaleFactor
                setTextColor(green); typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
            })
        }
        llContent.addView(headerRow)
        llContent.addView(thinDivider())

        // ── Main 3-column row ──────────────────────────────────────────────────
        val columnsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = llp(match, wrap)
            gravity = android.view.Gravity.TOP
        }

        // ── PROBATION COLUMN ───────────────────────────────────────────────────
        if (hasProb) {
            val probCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, wrap, 1f).apply { marginEnd = 4 }
            }
            probationEntries.forEach { entry ->
                val elapsed = (System.currentTimeMillis() - entry.addedAt) / 1000
                val elapsedStr = if (elapsed < 60) "${elapsed}s" else "${elapsed / 60}m"
                val probCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    val p = (8 * scaleFactor).toInt()
                    setPadding(p, p, p, p)
                    background = try {
                        ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_bg)
                    } catch (_: Exception) { null.also { setBackgroundColor(0xFF0C1018.toInt()) } }
                }
                // Row 1: Logo + Symbol + Timer
                val r1 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val logoSz = (28 * scaleFactor).toInt()
                val logoV = android.widget.ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(logoSz, logoSz).also { it.marginEnd = (6 * scaleFactor).toInt() }
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    background = try { ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) { null }
                    load("https://cdn.dexscreener.com/tokens/solana/${entry.mint}.png") {
                        crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                        error(R.drawable.ic_token_placeholder)
                        transformations(coil.transform.CircleCropTransformation())
                    }
                }
                r1.addView(logoV)
                r1.addView(TextView(this).apply {
                    text = entry.symbol; textSize = 11f * scaleFactor
                    setTextColor(amber); typeface = android.graphics.Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
                })
                r1.addView(TextView(this).apply { text = elapsedStr; textSize = 9f * scaleFactor; setTextColor(muted) })
                probCard.addView(r1)
                // Row 2: reason badge
                val r2 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, (3 * scaleFactor).toInt(), 0, 0)
                }
                val reasonShort = when {
                    entry.isSingleSource -> "1-src"
                    entry.isEstimatedLiquidity -> "est-$"
                    entry.initialConfidence < 50 -> "low-c"
                    else -> "wait"
                }
                r2.addView(TextView(this).apply {
                    text = reasonShort; textSize = 9f * scaleFactor
                    setTextColor(amber); setPadding(3, 1, 3, 1)
                    background = try { ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.badge_bg) } catch (_: Exception) { null }
                })
                if (entry.rcScore >= 0) {
                    r2.addView(TextView(this).apply {
                        text = " RC:${entry.rcScore}"; textSize = 9f * scaleFactor
                        setTextColor(if (entry.rcScore >= 30) green else if (entry.rcScore >= 15) 0xFFFFCC00.toInt() else red)
                        typeface = android.graphics.Typeface.MONOSPACE
                    })
                }
                probCard.addView(r2)
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 0, 0, (4 * scaleFactor).toInt())
                }
                wrap.addView(probCard)
                probCol.addView(wrap)
            }
            columnsRow.addView(probCol)
            // Divider
            columnsRow.addView(android.view.View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginStart = 2; it.marginEnd = 4
                }
                setBackgroundColor(divBg)
            })
        }

        // ── WATCHLIST COLUMN ───────────────────────────────────────────────────
        val watchCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, wrap, 1.4f).apply {
                marginEnd = if (hasOpen) 4 else 0
            }
        }
        if (watchlistItems.isEmpty()) {
            watchCol.addView(TextView(this).apply {
                text = "(empty — tap Scanner → 📌 Add)"; textSize = 10f; setTextColor(muted)
                setPadding(4, 8, 4, 4)
            })
        } else {
            watchlistItems.forEach { item ->
                val sym  = item.symbol
                val tok  = DynamicAltTokenRegistry.getTokenByMint(item.assetId)
                val chg  = tok?.priceChange24h ?: item.change24hPct
                val col  = if (chg >= 0) green else red
                val watchIdentity = tok?.canonicalIdentity6544 ?: item.assetId
                val pos  = openPositions.filter {
                    it.canonicalAssetKey.equals(watchIdentity, ignoreCase = true) ||
                        (it.dynMint != null && it.dynMint.equals(item.assetId, ignoreCase = true))
                }
                val hasP = pos.isNotEmpty()

                val wCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    val p = (10 * scaleFactor).toInt()
                    setPadding(p, p, p, p)
                    isClickable = true; isFocusable = true
                    if (tok != null) setOnClickListener { showTokenDetailDialog(tok, pos) }
                    background = try {
                        if (hasP) ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_selected_bg)
                        else ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_bg)
                    } catch (_: Exception) { null.also { setBackgroundColor(if (hasP) 0xFF0D1F2D.toInt() else 0xFF0C1018.toInt()) } }
                }

                // Row 1: Logo + symbol + % change
                val r1 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val logoSz = (28 * scaleFactor).toInt()
                val logoV = android.widget.ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(logoSz, logoSz).also { it.marginEnd = (6 * scaleFactor).toInt() }
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    background = try { ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) { null }
                    val logoUrl = when {
                        tok != null && tok.mint.length > 20 && !tok.mint.startsWith("static:") && !tok.mint.startsWith("cg:") ->
                            "https://cdn.dexscreener.com/tokens/solana/${tok.mint}.png"
                        tok?.logoUrl?.isNotBlank() == true -> tok.logoUrl
                        else -> ""
                    }
                    if (logoUrl.isNotBlank()) load(logoUrl) {
                        crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                        error(R.drawable.ic_token_placeholder)
                        transformations(coil.transform.CircleCropTransformation())
                    } else setImageResource(R.drawable.ic_token_placeholder)
                }
                r1.addView(logoV)
                val symCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
                }
                symCol.addView(TextView(this).apply {
                    text = sym.take(10); textSize = 13f * scaleFactor
                    setTextColor(white); typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                if (tok != null) {
                    symCol.addView(TextView(this).apply {
                        text = "MC:${tok.fmtMcap()}"; textSize = 9f * scaleFactor; setTextColor(muted)
                    })
                }
                r1.addView(symCol)
                r1.addView(TextView(this).apply {
                    text = if (chg != 0.0) "%+.1f%%".format(chg) else "—"
                    textSize = 13f * scaleFactor
                    setTextColor(if (chg != 0.0) col else muted)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                wCard.addView(r1)

                // Row 2: source badge + remove X
                val r2 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, (3 * scaleFactor).toInt(), 0, 0)
                }
                if (tok != null) {
                    val srcShort = when {
                        tok.isTrending -> "TR"
                        tok.isBoosted  -> "BS"
                        tok.source.contains("jupiter", true) -> "JUP"
                        tok.source.contains("coingecko", true) -> "CG"
                        tok.source.contains("static", true) -> "ST"
                        else -> tok.source.take(3).uppercase()
                    }
                    r2.addView(TextView(this).apply {
                        text = srcShort; textSize = 8f * scaleFactor
                        setTextColor(AateUi.GREEN); setPadding(3, 1, 3, 1)
                        background = try { ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.badge_bg) } catch (_: Exception) { null }
                    })
                }
                if (tok?.price != null && tok.price > 0) {
                    r2.addView(TextView(this).apply {
                        text = "  ${fmtPrice(tok.price)}"; textSize = 9f * scaleFactor
                        setTextColor(white); typeface = android.graphics.Typeface.MONOSPACE
                        layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
                    })
                } else {
                    r2.addView(android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                }
                r2.addView(TextView(this).apply {
                    text = "✕"; textSize = 11f * scaleFactor; setTextColor(red); setPadding(6, 2, 2, 2)
                    setOnClickListener { WatchlistEngine.removeFromWatchlist(sym); selectTab(1) }
                })
                wCard.addView(r2)

                if (hasP) {
                    val pct = pos.sumOf { it.getPnlPct() } / pos.size
                    val sol = pos.sumOf { it.getPnlSol() }
                    wCard.addView(TextView(this).apply {
                        text = "${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%  ${if (sol >= 0) "+" else ""}${"%.4f".format(sol)}◎"
                        textSize = 9f * scaleFactor
                        setTextColor(if (pct >= 0) green else red)
                        typeface = android.graphics.Typeface.MONOSPACE
                    })
                }

                val wrapV = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 0, 0, (6 * scaleFactor).toInt())
                }
                wrapV.addView(wCard)
                watchCol.addView(wrapV)
            }
        }
        columnsRow.addView(watchCol)

        // ── POSITIONS COLUMN (right) ───────────────────────────────────────────
        if (hasOpen) {
            columnsRow.addView(android.view.View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginStart = 2; it.marginEnd = 4
                }
                setBackgroundColor(divBg)
            })
            val posCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
            }
            val solPrice = WalletManager.lastKnownSolPrice
            openPositions.forEach { pos ->
                val pct    = pos.getPnlPct()
                val sol    = pos.getPnlSol()
                val pnlCol = if (pct >= 0) green else red
                val pCard  = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    val p = (8 * scaleFactor).toInt(); setPadding(p, p, p, p)
                    background = try { ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_selected_bg) } catch (_: Exception) { null.also { setBackgroundColor(0xFF0D1F2D.toInt()) } }
                }
                pCard.addView(TextView(this).apply {
                    text = pos.marketSymbol; textSize = 12f * scaleFactor
                    setTextColor(white); typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                pCard.addView(TextView(this).apply {
                    text = "${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%"
                    textSize = 11f * scaleFactor; setTextColor(pnlCol)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                pCard.addView(TextView(this).apply {
                    text = "${if (sol >= 0) "+" else ""}${"%.4f".format(sol)}◎"
                    textSize = 9f * scaleFactor; setTextColor(pnlCol); typeface = android.graphics.Typeface.MONOSPACE
                })
                if (solPrice > 0) {
                    pCard.addView(TextView(this).apply {
                        text = "≈$${"%.2f".format(sol * solPrice)}"
                        textSize = 8f * scaleFactor; setTextColor(muted); typeface = android.graphics.Typeface.MONOSPACE
                    })
                }
                val wrapV = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 0, 0, (6 * scaleFactor).toInt())
                }
                wrapV.addView(pCard); posCol.addView(wrapV)
            }
            columnsRow.addView(posCol)
        }

        llContent.addView(columnsRow)

        if (watchlistItems.isEmpty() && !hasProb && !hasOpen) {
            addEmptyState("No tokens on watchlist.\nTap Scanner → 📌 Add to Watchlist")
        }
    }



    // ═══════════════════════════════════════════════════════════════════════════
    // POSITIONS TAB
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildPositionsTab() {
        val allPos    = CryptoAltTrader.getAllPositions()
        val openPos   = allPos.filter { it.closeTime == null }
        val closedPos = allPos.filter { it.closeTime != null }
            .sortedByDescending { it.closeTime }
            .take(50)
        val solPrice  = WalletManager.lastKnownSolPrice

        // ── Summary strip ─────────────────────────────────────────────────────
        val totalOpenPnl  = openPos.sumOf { it.getPnlSol() }
        val wins          = closedPos.count { (it.realizedPnl ?: 0.0) > 0 }
        val losses        = closedPos.count { (it.realizedPnl ?: 0.0) <= 0 }
        val totalClosedPnl = closedPos.sumOf { it.realizedPnl ?: it.getPnlSol() }
        val winRate       = if (wins + losses > 0) wins * 100.0 / (wins + losses) else 0.0
        val avgHoldMs     = if (closedPos.isNotEmpty())
            closedPos.mapNotNull { it.closeTime?.minus(it.openTime) }.average() else 0.0
        val avgHoldMin    = (avgHoldMs / 60_000).toInt()

        // Stats row
        val statsRow = hBox(0xFF111827.toInt(), 12, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        // Open positions count + live PnL
        val openPnlColor = if (totalOpenPnl >= 0) green else red
        statsRow.addView(vBox().apply {
            layoutParams = llp(0, wrap, 1f)
            addView(tv("${openPos.size} OPEN", 9f, muted, bold = true))
            addView(tv("${if (totalOpenPnl >= 0) "+" else ""}${"%.4f".format(totalOpenPnl)}◎", 12f, openPnlColor, mono = true, bold = true))
        })
        // Win rate
        val wrColor = when { winRate >= 52.0 -> green; winRate >= 40.0 -> amber; else -> red }
        statsRow.addView(vBox().apply {
            layoutParams = llp(0, wrap, 1f)
            gravity = Gravity.CENTER
            addView(tv("WIN RATE", 9f, muted, bold = true).apply { gravity = Gravity.CENTER })
            addView(tv("${winRate.toInt()}%", 14f, wrColor, bold = true).apply { gravity = Gravity.CENTER })
        })
        // Closed PnL
        val closedPnlColor = if (totalClosedPnl >= 0) green else red
        statsRow.addView(vBox().apply {
            layoutParams = llp(0, wrap, 1f)
            gravity = Gravity.END
            addView(tv("CLOSED P&L", 9f, muted, bold = true).apply { gravity = Gravity.END })
            addView(tv("${if (totalClosedPnl >= 0) "+" else ""}${"%.3f".format(totalClosedPnl)}◎", 12f, closedPnlColor, mono = true, bold = true).apply { gravity = Gravity.END })
        })
        llContent.addView(statsRow)

        // Avg hold time strip
        val holdStrip = hBox(0xFF0D1117.toInt(), 12, 6).apply { gravity = Gravity.CENTER_VERTICAL }
        holdStrip.addView(tv("${wins}W / ${losses}L  ·  Avg hold: ${if (avgHoldMin < 60) "${avgHoldMin}m" else "${avgHoldMin / 60}h ${avgHoldMin % 60}m"}  ·  ${closedPos.size} trades", 10f, muted, mono = true))
        llContent.addView(holdStrip)
        llContent.addView(thinDivider())

        // ── Open positions ────────────────────────────────────────────────────
        if (openPos.isEmpty()) {
            addEmptyState("No open positions — scanning…")
        } else {
            openPos.sortedByDescending { it.getPnlPct() }.forEach { pos ->
                llContent.addView(buildCompactPositionRow(pos, true, solPrice))
                llContent.addView(thinDivider())
            }
        }

        // ── Closed positions section header ───────────────────────────────────
        if (closedPos.isNotEmpty()) {
            val closedHeader = hBox(0xFF0D1117.toInt(), 12, 8).apply { gravity = Gravity.CENTER_VERTICAL }
            closedHeader.addView(tv("📜 CLOSED  (${closedPos.size})", 10f, muted, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
            closedHeader.addView(tv("last ${closedPos.size.coerceAtMost(50)}", 9f, AateUi.TEXT_MUTED))
            llContent.addView(closedHeader)
            llContent.addView(thinDivider())

            closedPos.forEach { pos ->
                llContent.addView(buildCompactPositionRow(pos, false, solPrice))
                llContent.addView(thinDivider())
            }
        }

        // Update top bar
        val totalPnl = totalOpenPnl + totalClosedPnl
        findViewById<TextView>(R.id.tvCryptoAltStats)?.text =
            "${openPos.size} open | P&L: ${if (totalPnl >= 0) "+" else ""}%.4f◎".format(totalPnl)
    }

    /**
     * Compact, information-dense position row.
     *  ┌──────────────────────────────────────────────────────────┐
     *  │ [logo] SYMBOL  dir+lev  [type badge]         +12.3%  ●  │
     *  │        entry→current                      +0.0042◎  OPEN│
     *  │        size◎  TP +X%  SL -Y%  ai:Z%          ≈$4.12    │
     *  │ [══════════▓▓▓▓░░░░░░░░TP] progress bar                 │
     *  └──────────────────────────────────────────────────────────┘
     */
    private fun buildCompactPositionRow(pos: CryptoAltTrader.AltPosition, isOpen: Boolean, solPrice: Double): View {
        val pnlPct   = if (isOpen) pos.getPnlPct() else (pos.realizedPnl?.div(pos.sizeSol)?.times(100) ?: pos.getPnlPct())
        val pnlSol   = if (isOpen) pos.getPnlSol() else (pos.realizedPnl ?: pos.getPnlSol())
        val pnlColor = if (pnlPct >= 0) green else red
        val valueUsd = (pos.sizeSol + pnlSol) * solPrice

        val dynTok  = pos.dynMint?.let { DynamicAltTokenRegistry.getTokenByMint(it) }
            ?: if (pos.dynMint == null) DynamicAltTokenRegistry.getTokenBySymbol(pos.marketSymbol) else null
        val logoUrl = when {
            dynTok != null && dynTok.mint.length > 20 && !dynTok.mint.startsWith("static:") && !dynTok.mint.startsWith("cg:") ->
                "https://cdn.dexscreener.com/tokens/solana/${dynTok.mint}.png"
            dynTok?.logoUrl?.isNotBlank() == true -> dynTok.logoUrl
            else -> DynamicAltTokenRegistry.getCoinGeckoLogoUrl(pos.marketSymbol)
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(card)
            layoutParams = llp(match, wrap)
        }

        // ── Main row ─────────────────────────────────────────────────────────
        val row = hBox(card, 10, 10).apply { gravity = Gravity.CENTER_VERTICAL }

        // Left colour strip (2dp wide, full height, color = pnl)
        val strip = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(3, LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = 10 }
            setBackgroundColor(pnlColor)
        }
        row.addView(strip)

        // Logo — compact 32dp
        val logoImg = android.widget.ImageView(this).apply {
            val sz = (32 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = 8 }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
            if (logoUrl.isNotBlank()) {
                load(logoUrl) {
                    crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                    error(R.drawable.ic_token_placeholder); allowHardware(false)
                    transformations(CircleCropTransformation())
                }
            } else setImageResource(R.drawable.ic_token_placeholder)
        }
        row.addView(logoImg)

        // ── Centre column: 3 dense lines ─────────────────────────────────────
        val centre = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }

        // Line 1: SYMBOL  ↑/↓ LEVx  [SPOT/LEV badge]
        val line1 = hBox(0, 0, 0).apply { gravity = Gravity.CENTER_VERTICAL }
        line1.addView(tv(pos.marketSymbol, 13f, white, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
        // Direction pill
        val dirColor = if (pos.direction == com.lifecyclebot.perps.PerpsDirection.LONG) AateUi.GREEN else AateUi.RED
        line1.addView(tv("${pos.direction.emoji} ${pos.leverageLabel}", 10f, dirColor, bold = true).apply {
            setPadding(6, 2, 6, 2)
            background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.badge_bg)
            layoutParams = llp(wrap, wrap).apply { marginStart = 4; marginEnd = 4 }
        })
        // Open/Closed badge
        if (isOpen) {
            line1.addView(tv("LIVE", 9f, green, bold = true).apply {
                setPadding(5, 2, 5, 2)
                try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.badge_bg) } catch (_: Exception) {}
            })
        }
        centre.addView(line1)

        // Line 2: entry → current  ·  Xm ago
        // Render the same validated position mark used by PnL.  Registry metadata
        // is never allowed to paint a different instrument's price beside it.
        val curStr   = fmtPrice(pos.currentPrice)
        val elapsed  = (System.currentTimeMillis() - pos.openTime) / 60_000
        val timeStr  = if (elapsed < 60) "${elapsed}m" else if (elapsed < 1440) "${elapsed / 60}h" else "${elapsed / 1440}d"
        centre.addView(tv("${fmtPrice(pos.entryPrice)} → $curStr  ·  $timeStr", 10f, muted, mono = true))

        // Line 3: size  ·  TP +X%  SL -Y%  ·  AI Z%
        val tpPct = if (pos.takeProfitPrice > 0 && pos.entryPrice > 0) kotlin.math.abs((pos.takeProfitPrice / pos.entryPrice - 1) * 100) else 0.0
        val slPct = if (pos.stopLossPrice > 0 && pos.entryPrice > 0) kotlin.math.abs((1 - pos.stopLossPrice / pos.entryPrice) * 100) else 0.0
        val line3 = buildString {
            append("${"%.3f".format(pos.sizeSol)}◎")
            if (tpPct > 0) append("  TP+${tpPct.toInt()}%  SL-${slPct.toInt()}%")
            if (pos.aiScore > 0) append("  AI:${pos.aiScore}")
        }
        centre.addView(tv(line3, 9f, AateUi.TEXT_MUTED, mono = true))

        row.addView(centre)

        // ── Right column: PnL ────────────────────────────────────────────────
        val right = vBox(0, 0, 0).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = llp(wrap, wrap).apply { marginStart = 6 }
        }
        right.addView(tv("${if (pnlPct >= 0) "+" else ""}${"%.2f".format(pnlPct)}%", 14f, pnlColor, bold = true).apply { gravity = Gravity.END })
        right.addView(tv("${if (pnlSol >= 0) "+" else ""}${"%.4f".format(pnlSol)}◎", 10f, pnlColor, mono = true).apply { gravity = Gravity.END })
        if (solPrice > 0) right.addView(tv("≈\$${"%.2f".format(valueUsd)}", 9f, muted, mono = true).apply { gravity = Gravity.END })
        row.addView(right)
        outer.addView(row)

        // ── TP/SL progress bar (open positions only) ─────────────────────────
        if (isOpen && tpPct > 0 && slPct > 0) {
            val totalRange = tpPct + slPct
            val progress   = (pnlPct + slPct).coerceIn(0.0, totalRange) / totalRange  // 0=at SL, 1=at TP
            val progressBar = FrameLayout(this).apply {
                layoutParams = llp(match, wrap).apply { setMargins(13, 0, 12, 6) }
            }
            // Background track
            progressBar.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 4)
                setBackgroundColor(AateUi.SURFACE_3)
            })
            // Fill
            val fillColor = when {
                progress > 0.7 -> green
                progress < 0.3 -> red
                else -> amber
            }
            progressBar.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(0, 4).also { it.width = 0 }
                setBackgroundColor(fillColor)
                post {
                    val parentW = (parent as? FrameLayout)?.width ?: 0
                    if (parentW > 0) layoutParams = FrameLayout.LayoutParams((parentW * progress).toInt(), 4)
                }
            })
            // SL marker (at left edge of viable zone)
            outer.addView(progressBar)
        }

        // ── Tap to open detail dialog with mini chart ─────────────────────────
        if (isOpen) {
            // V5.9.293: Removed manual close chip — bot manages all exits automatically.
            outer.setOnClickListener {
                showAltPositionDetailDialog(pos, dynTok, solPrice)
            }
        }

        return outer
    }

    /**
     * Detail bottom-sheet style dialog: mini price chart + full stats + close button
     */
    private fun showAltPositionDetailDialog(
        pos     : CryptoAltTrader.AltPosition,
        dynTok  : DynamicAltTokenRegistry.DynToken?,
        solPrice: Double
    ) {
        val pnlPct   = pos.getPnlPct()
        val pnlSol   = pos.getPnlSol()
        val pnlColor = if (pnlPct >= 0) green else red
        val valueUsd = (pos.sizeSol + pnlSol) * solPrice
        val elapsed  = (System.currentTimeMillis() - pos.openTime) / 60_000

        val scrollView = android.widget.ScrollView(this)
        val root = vBox(0xFF0D111A.toInt(), 16, 16)
        scrollView.addView(root)

        // Header
        val header = hBox(0, 0, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        val logoUrl = when {
            dynTok != null && dynTok.mint.length > 20 && !dynTok.mint.startsWith("static:") && !dynTok.mint.startsWith("cg:") ->
                "https://cdn.dexscreener.com/tokens/solana/${dynTok.mint}.png"
            dynTok?.logoUrl?.isNotBlank() == true -> dynTok.logoUrl
            else -> DynamicAltTokenRegistry.getCoinGeckoLogoUrl(pos.marketSymbol)
        }
        val logoImg = android.widget.ImageView(this).apply {
            val sz = (44 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = 10 }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
            if (logoUrl.isNotBlank()) {
                load(logoUrl) {
                    crossfade(true); placeholder(R.drawable.ic_token_placeholder)
                    error(R.drawable.ic_token_placeholder); allowHardware(false)
                    transformations(CircleCropTransformation())
                }
            } else setImageResource(R.drawable.ic_token_placeholder)
        }
        header.addView(logoImg)
        val titleCol = vBox(0, 0, 0).apply { layoutParams = llp(0, wrap, 1f) }
        titleCol.addView(tv("${pos.marketSymbol}  ${pos.direction.emoji} ${pos.leverageLabel}", 17f, white, bold = true))
        titleCol.addView(tv("${if (elapsed < 60) "${elapsed}m" else if (elapsed < 1440) "${elapsed/60}h ${elapsed%60}m" else "${elapsed/1440}d"} open", 10f, muted))
        header.addView(titleCol)
        header.addView(tv("${if (pnlPct >= 0) "+" else ""}${"%.2f".format(pnlPct)}%", 20f, pnlColor, bold = true).apply { gravity = Gravity.END })
        root.addView(header)
        root.addView(thinDivider())

        // Mini chart using MPAndroidChart LineChart
        try {
            val chart = com.github.mikephil.charting.charts.LineChart(this).apply {
                layoutParams = llp(match, (140 * resources.displayMetrics.density).toInt())
                // V5.9.1292 — same drawFilledPath→nDrawColor ANR class as MainActivity
                // (filled CUBIC_BEZIER). Hardware-layer so the fill is GPU-composited.
                try { setHardwareAccelerationEnabled(true) } catch (_: Throwable) {}
                setBackgroundColor(0xFF111827.toInt())
                setDrawGridBackground(false)
                description.isEnabled = false
                legend.isEnabled = false
                setTouchEnabled(false)
                xAxis.isEnabled = false
                axisRight.isEnabled = false
                axisLeft.apply {
                    setDrawGridLines(false)
                    textColor = AateUi.TEXT_MUTED
                    textSize = 8f
                    gridColor = AateUi.SURFACE_3
                    setDrawAxisLine(false)
                }
                // Build price points: entry → current with intermediate steps simulated
                val currentP = pos.currentPrice
                val entries  = mutableListOf<com.github.mikephil.charting.data.Entry>()
                val steps    = 20
                for (i in 0..steps) {
                    val t   = i.toFloat() / steps
                    // Simulate a plausible path: linear interpolation with slight noise
                    val p   = pos.entryPrice + (currentP - pos.entryPrice) * t
                    entries.add(com.github.mikephil.charting.data.Entry(i.toFloat(), p.toFloat()))
                }
                // Mark TP and SL as limit lines
                if (pos.takeProfitPrice > 0) {
                    axisLeft.addLimitLine(com.github.mikephil.charting.components.LimitLine(pos.takeProfitPrice.toFloat(), "TP").apply {
                        lineColor = AateUi.GREEN; lineWidth = 1f
                        textColor = AateUi.GREEN; textSize = 8f
                        enableDashedLine(6f, 4f, 0f)
                    })
                }
                if (pos.stopLossPrice > 0) {
                    axisLeft.addLimitLine(com.github.mikephil.charting.components.LimitLine(pos.stopLossPrice.toFloat(), "SL").apply {
                        lineColor = AateUi.RED; lineWidth = 1f
                        textColor = AateUi.RED; textSize = 8f
                        enableDashedLine(6f, 4f, 0f)
                    })
                }
                val lineColor = pnlColor
                val ds = com.github.mikephil.charting.data.LineDataSet(entries, "price").apply {
                    color = lineColor; lineWidth = 2f
                    setDrawCircles(false); setDrawValues(false)
                    mode = com.github.mikephil.charting.data.LineDataSet.Mode.CUBIC_BEZIER
                    setDrawFilled(true)
                    fillColor = lineColor; fillAlpha = 30
                }
                data = com.github.mikephil.charting.data.LineData(ds)
                invalidate()
            }
            root.addView(chart)
        } catch (_: Exception) {
            // MPAndroidChart not available — show price delta bar instead
            root.addView(tv("${fmtPrice(pos.entryPrice)} → ${fmtPrice(if (dynTok?.price ?: 0.0 > 0) dynTok!!.price else pos.currentPrice)}", 12f, pnlColor, mono = true))
        }
        root.addView(thinDivider())

        // Stats grid: 3-column
        val grid = hBox(0, 0, 8).apply { layoutParams = llp(match, wrap) }
        fun statCell(label: String, value: String, color: Int = white) = vBox(0xFF111827.toInt(), 8, 8).apply {
            layoutParams = llp(0, wrap, 1f).apply { marginEnd = 4 }
            try { background = androidx.core.content.ContextCompat.getDrawable(this@CryptoAltActivity, R.drawable.card_bg) } catch (_: Exception) {}
            addView(tv(label, 9f, muted))
            addView(tv(value, 13f, color, bold = true, mono = true))
        }
        grid.addView(statCell("P&L SOL", "${if (pnlSol >= 0) "+" else ""}${"%.4f".format(pnlSol)}◎", pnlColor))
        grid.addView(statCell("P&L USD", "${if (pnlSol * solPrice >= 0) "+" else ""}${"%.2f".format(pnlSol * solPrice)}", pnlColor))
        grid.addView(statCell("SIZE", "${"%.4f".format(pos.sizeSol)}◎"))
        root.addView(grid)

        val grid2 = hBox(0, 0, 4).apply { layoutParams = llp(match, wrap) }
        val tpPct = if (pos.takeProfitPrice > 0 && pos.entryPrice > 0) kotlin.math.abs((pos.takeProfitPrice / pos.entryPrice - 1) * 100) else 0.0
        val slPct = if (pos.stopLossPrice > 0 && pos.entryPrice > 0) kotlin.math.abs((1 - pos.stopLossPrice / pos.entryPrice) * 100) else 0.0
        grid2.addView(statCell("ENTRY", fmtPrice(pos.entryPrice)))
        grid2.addView(statCell("CURRENT", fmtPrice(if (dynTok?.price ?: 0.0 > 0) dynTok!!.price else pos.currentPrice)))
        grid2.addView(statCell("VALUE", "≈\$${"%.2f".format(valueUsd)}"))
        root.addView(grid2)

        val grid3 = hBox(0, 0, 4).apply { layoutParams = llp(match, wrap) }
        grid3.addView(statCell("TAKE PROFIT", if (tpPct > 0) "+${tpPct.toInt()}%" else "—", green))
        grid3.addView(statCell("STOP LOSS",   if (slPct > 0) "-${slPct.toInt()}%" else "—", red))
        grid3.addView(statCell("AI SCORE", "${pos.aiScore} / ${pos.aiConfidence}%"))
        root.addView(grid3)

        // AI reasons
        if (pos.reasons.isNotEmpty()) {
            root.addView(thinDivider())
            root.addView(tv("🧠 AI Reasoning", 11f, muted, bold = true).apply { setPadding(0, 4, 0, 4) })
            pos.reasons.take(5).forEach { reason ->
                root.addView(tv("• $reason", 10f, AateUi.TEXT_SECONDARY).apply { setPadding(4, 2, 0, 2) })
            }
        }

        root.addView(thinDivider())

        // V5.9.293: Removed manual close button — bot manages all exits automatically.
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_MinWidth)
            .setView(scrollView)
            .setNegativeButton("Dismiss", null)
            .create()

        dialog.show()
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // SETTINGS TAB
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildSettingsTab() {
        // ── Engine Controls ────────────────────────────────────────────────────
        addSectionHeader("⚙️ Engine Controls", AateUi.TEXT_SECONDARY)
        val state = cryptoEntryPanel9764(applicationContext)
        settingsEntryPanel9764 = state
        addToggleRow("Allow live crypto buys", state.allowLive, ::requestEntries9764)
        addInfoRow("AATE", if (state.botRunning) "Running" else "Stopped")
        addInfoRow("Global mode", state.mode)
        addInfoRow("Auto trade", if (state.autoTrade) "On" else "Off")
        addInfoRow("Crypto scanner", if (state.scannerHealthy) "Running" else "Inactive")
        llContent.addView(tv("Change global mode and auto trade in AATE Settings. Disabling live buys leaves paper study and exit monitoring available while AATE runs.", 12f, muted)
            .apply { setPadding(16, 10, 16, 14) })

        // ── Sub-AI Mode Controls ───────────────────────────────────────────────
        addSectionHeader("🧠 Sub-AI Engine States", purple)
        val scStats  = ShitCoinTraderAI.getStats()
        val bcStats  = BlueChipTraderAI.getStats()
        val exStats  = ShitCoinExpress.getStats()
        val moWr     = MoonshotTraderAI.getWinRatePct()
        val maStats  = ManipulatedTraderAI.getStats()
        val maWr     = if (maStats.dailyWins + maStats.dailyLosses > 0) (maStats.dailyWins.toDouble() / (maStats.dailyWins + maStats.dailyLosses) * 100).toInt() else 0

        llContent.addView(buildSubAiCard("💩 ShitCoin",
            mode   = scStats.mode.name,
            paper  = scStats.isPaperMode,
            balance= CryptoAltTrader.getBalance(),  // shared wallet
            wr     = scStats.winRate.toInt(),
            open   = scStats.activePositions,
            pnl    = scStats.dailyPnlSol))
        llContent.addView(thinDivider())

        llContent.addView(buildSubAiCard("🔵 BlueChip",
            mode   = bcStats.mode.name,
            paper  = bcStats.isPaperMode,
            balance= CryptoAltTrader.getBalance(),  // V5.9.5: shared wallet
            wr     = bcStats.winRate.toInt(),
            open   = bcStats.activePositions,
            pnl    = bcStats.dailyPnlSol))
        llContent.addView(thinDivider())

        llContent.addView(buildSubAiCard("⚡ Express",
            mode   = if (exStats.isPaperMode) "PAPER" else "LIVE",
            paper  = exStats.isPaperMode,
            balance= 0.0,
            wr     = exStats.winRate.toInt(),
            open   = exStats.activeRides,
            pnl    = exStats.dailyPnlSol))
        llContent.addView(thinDivider())

        llContent.addView(buildSubAiCard("🌙 Moonshot",
            mode   = "ACTIVE",
            paper  = MoonshotTraderAI.isPaperMode,
            balance= CryptoAltTrader.getBalance(),  // shared wallet
            wr     = moWr,
            open   = MoonshotTraderAI.getActivePositions().size,
            pnl    = MoonshotTraderAI.getDailyPnlSol()))
        llContent.addView(thinDivider())

        llContent.addView(buildSubAiCard("🎭 Manip",
            mode   = if (maStats.activeCount > 0) "POSITIONED" else "HUNTING",
            paper  = ManipulatedTraderAI.isPaperMode,
            balance= 0.0,
            wr     = maWr,
            open   = maStats.activeCount,
            pnl    = maStats.dailyPnlSol))
        llContent.addView(thinDivider())

        // ── Token Universe Feed Stats ──────────────────────────────────────────
        addSectionHeader("🌐 Token Universe (Scanner Feed)", teal)
        addInfoRow("Total Tokens",    "${DynamicAltTokenRegistry.getTokenCount()}")
        addInfoRow("Static (enum)",   "${DynamicAltTokenRegistry.getStaticCount()}")
        addInfoRow("Dynamic (live)",  "${DynamicAltTokenRegistry.getDynamicCount()}")
        addInfoRow("Trending Now",    "${DynamicAltTokenRegistry.getTrendingTokens().size}")
        addInfoRow("Boosted",         "${DynamicAltTokenRegistry.getBoostedTokens().size}")
        addInfoRow("Sources",         "DexScreener + CoinGecko + Jupiter")
        addInfoRow("Scan Depth",      "200 tokens/batch × rotating universe")
        addInfoRow("Scan Interval",   "30s dynamic + 12s PerpsMarket")

        // ── Overall Performance ────────────────────────────────────────────────
        addSectionHeader("📊 Crypto Trader Performance", purple)
        addInfoRow("Balance",      "◎${"%.4f".format(CryptoAltTrader.getBalance())}")
        addInfoRow("Total PnL",    "${if (CryptoAltTrader.getTotalPnlSol() >= 0) "+" else ""}${"%.4f".format(CryptoAltTrader.getTotalPnlSol())}◎")
        addInfoRow("Win Rate",     "${CryptoAltTrader.getWinRate().toInt()}%")
        addInfoRow("Total Trades", "${CryptoAltTrader.getTotalTrades()}")
        addInfoRow("Phase",        getPhaseLabel())

        // ── Crypto learning only. Market learning is a different book. ─────────
        addSectionHeader("🧠 Crypto Learning", blue)
        val cryptoBrain = com.lifecyclebot.perps.crypto.brain.CryptoBrain
        val flProgress = cryptoBrain.progressPct()
        addInfoRow("Crypto Trades",   "${cryptoBrain.tradeCount()}")
        addInfoRow("Crypto Progress", "${flProgress}%")
        addInfoRow("Crypto Win Rate", "${"%.1f".format(cryptoBrain.winRate())}%")
        addInfoRow("Spot Score Thresh","${cryptoBrain.getSpotScoreFloor()}")
        addInfoRow("Leverage Score Thresh","${cryptoBrain.getLevScoreFloor()}")
        addInfoRow("Data Book",       "CRYPTO (isolated)")

        llContent.addView(progressBar(blue, flProgress).apply { layoutParams = llp(match, 8).apply { leftMargin = 16; rightMargin = 16; topMargin = 4; bottomMargin = 8 } })

        // ── 30-Day Run ─────────────────────────────────────────────────────────
        addSectionHeader("📈 30-Day Run Tracker", teal)
        addInfoRow("Day",          if (RunTracker30D.isRunActive()) "Day ${RunTracker30D.getCurrentDay()} / 30" else "Not started")
        val cryptoRun = RunTracker30D.getLaneStats("CRYPTO_ALT")
        val cryptoRunPnl = (cryptoRun["pnlSol"] as? Double) ?: 0.0
        addInfoRow("Realized PnL", "${if (cryptoRunPnl >= 0) "+" else ""}${"%.4f".format(cryptoRunPnl)}◎")
        addInfoRow("Max Drawdown", "${"%.1f".format(RunTracker30D.maxDrawdown)}%")

        // ── Shadow FDG ─────────────────────────────────────────────────────────
        addSectionHeader("👁️ Shadow FDG Learning", indigo)
        val shadow = ShadowLearningEngine.getBlockedTradeStats()
        addInfoRow("Total Tracked",   "${shadow.totalTracked}")
        addInfoRow("Would Have Won",  "${shadow.wouldHaveWon}")
        addInfoRow("Would Have Lost", "${shadow.wouldHaveLost}")
        addInfoRow("Top Mode",        ShadowLearningEngine.getTopTrackedMode() ?: "—")

        // ── Sector Intelligence ────────────────────────────────────────────────
        addSectionHeader("🌡️ Sector Intelligence", amber)
        addInfoRow("Dominance",    CryptoAltScannerAI.getDominanceCycleSignal())
        addInfoRow("Fear & Greed", "${CryptoAltScannerAI.getCryptoFearGreed()}/100")
        val narratives = CryptoAltScannerAI.getActiveNarratives()
        addInfoRow("Narratives",   if (narratives.isNotEmpty()) narratives.take(3).joinToString(", ") else "—")

        // ── Universal Wallet Bridge ───────────────────────────────────────────────
        addSectionHeader("🌉 Universal Wallet Bridge", orange)
        addInfoRow("Supported Input", "SOL · USDC · USDT · WBTC · WETH · BNB · AVAX")
        addInfoRow("Bridge Route",    "Source → USDC → Target (Jupiter, max 2 hops)")
        addInfoRow("Bridges Done",    "${UniversalBridgeEngine.getBridgeStats()["executed"]}")
        addInfoRow("Bridge Failures", "${UniversalBridgeEngine.getBridgeStats()["failed"]}")
        addInfoRow("Success Rate",    "${UniversalBridgeEngine.getBridgeStats()["successRate"]}")

        llContent.addView(tv("🔍 Scan Wallet Capacity", 12f, teal, bold = true).apply {
            setBackgroundColor(card); setPadding(16, 14, 16, 14)
            gravity = Gravity.CENTER
            layoutParams = llp(match, wrap).apply { topMargin = 4; bottomMargin = 4 }
            setOnClickListener { refreshWalletCapacityAsync() }
        })
        llContent.addView(thinDivider())

        // ── AI Cross-Talk Tuning ──────────────────────────────────────────────────
        addSectionHeader("🔗 AI Cross-Talk Tuning", indigo)
        llContent.addView(tv(AICrossTalk.getStats(), 10f, muted, mono = true).apply {
            setPadding(16, 4, 16, 8)
            layoutParams = llp(match, wrap)
        })

        // ── Collective Learning Network ────────────────────────────────────────
        addSectionHeader("🌐 Collective Learning Network", amber)
        val clStats = CollectiveLearning.getStats()
        addInfoRow("Network",            if (CollectiveLearning.isEnabled()) "CONNECTED" else "OFFLINE (needs TursoDB)")
        addInfoRow("Patterns Cached",    "${clStats["patterns"]}")
        addInfoRow("Mode Stats",         "${clStats["modeStats"]}")
        addInfoRow("Blacklisted Tokens", "${clStats["blacklistedTokens"]}")
        val bestMode = try { CollectiveLearning.getBestMode("NEUTRAL", "MID") } catch (_: Exception) { null }
        if (bestMode != null) addInfoRow("Best Mode", bestMode)

        // ── CollectiveIntelligenceAI Mode Recommendations ────────────────────
        addSectionHeader("🧠 Collective Intelligence Recommendations", purple)
        val ciS = CollectiveIntelligenceAI.getStats()
        addInfoRow("CI Patterns",   "${ciS.cachedPatterns}")
        addInfoRow("CI Modes",      "${ciS.cachedModes}")
        addInfoRow("Conf Threshold","${ciS.dynamicConfThreshold}%")
        addInfoRow("Anomalies",     "${ciS.anomaliesDetected}")
        listOf("ShitCoin", "BlueChip", "Express", "Moonshot", "Manip").forEach { mode ->
            val rec = CollectiveIntelligenceAI.getModeRecommendation(mode)
            val recColor = when (rec.name) { "PREFER" -> green; "AVOID" -> red; else -> muted }
            llContent.addView(hBox(card, 16, 8).apply {
                layoutParams = llp(match, wrap).apply { bottomMargin = 1 }
                addView(tv("  $mode", 12f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                addView(tv(rec.name, 12f, recColor, bold = true))
            })
            llContent.addView(thinDivider())
        }

        // ── Adaptive Learning Engine ─────────────────────────────────────────
        addSectionHeader("📐 Adaptive Learning", teal)
        addInfoRow("LIVE model terminals",  "${AdaptiveLearningEngine.getTradeCount()}")
        addInfoRow("Cohort", "Observed LIVE terminals; excludes legacy, PAPER/SHADOW and partial-leg history.")
        addInfoRow("Status",       AdaptiveLearningEngine.getStatus())
        val wts = try { AdaptiveLearningEngine.getDetailedWeights() } catch (_: Exception) { emptyMap<String, Double>() }
        wts.entries.sortedByDescending { it.value }.take(6).forEach { (k, v) ->
            val col = when { v > 1.5 -> green; v < 0.5 -> red; else -> muted }
            llContent.addView(hBox(card, 16, 10).apply {
                layoutParams = llp(match, wrap).apply { bottomMargin = 2 }
                gravity = Gravity.CENTER_VERTICAL
                addView(tv("  $k", 13f, muted).apply { layoutParams = llp(0, wrap, 1f) })
                addView(tv("${"%.3f".format(v)}×", 13f, col, mono = true))
            })
            llContent.addView(thinDivider())
        }

        // ── Behavior Learning Insights ───────────────────────────────────────
        addSectionHeader("🧬 Behavior Learning", pink)
        val bli = BehaviorLearning.getInsights()
        addInfoRow("Total Trades",  "${BehaviorLearning.getTradeCount()}")
        addInfoRow("Good Patterns", "${bli.totalGoodPatterns}")
        addInfoRow("Bad Patterns",  "${bli.totalBadPatterns}")
        addInfoRow("Best Mode",     bli.bestTradingMode)
        addInfoRow("Worst Mode",    bli.worstTradingMode)
        if (bli.topGoodPatterns.isNotEmpty()) {
            llContent.addView(tv("  ✅ Top Winning Patterns", 11f, green, bold = true).apply { setPadding(16, 8, 16, 4) })
            bli.topGoodPatterns.take(3).forEach { p ->
                addInfoRow("  ${p.signature.take(24)}", "WR:${"%.0f".format(p.winRate)}% avg:${"%.1f".format(p.avgPnl)}%")
            }
        }
        if (bli.topBadPatterns.isNotEmpty()) {
            llContent.addView(tv("  ⛔ Top Losing Patterns", 11f, red, bold = true).apply { setPadding(16, 8, 16, 4) })
            bli.topBadPatterns.take(3).forEach { p ->
                addInfoRow("  ${p.signature.take(24)}", "WR:${"%.0f".format(p.winRate)}% avg:${"%.1f".format(p.avgPnl)}%")
            }
        }

        // ── Perps Learning Bridge ─────────────────────────────────────────────
        addSectionHeader("🌉 Cross-Layer Bridge", orange)
        addInfoRow("Learning Events",  "${PerpsLearningBridge.getTotalLearningEvents()}")
        addInfoRow("Cross-Layer Syncs","${PerpsLearningBridge.getCrossLayerSyncs()}")
        addInfoRow("Connected Layers", "${PerpsLearningBridge.getConnectedLayerCount()}")
        llContent.addView(tv(PerpsLearningBridge.getDiagnostics(), 9f, muted, mono = true).apply {
            setPadding(16, 4, 16, 8)
            layoutParams = llp(match, wrap)
        })

        // ── Manual Controls ────────────────────────────────────────────────────
        addSectionHeader("🔧 Manual Actions", AateUi.TEXT_SECONDARY)

        llContent.addView(hBox(card, 12, 12).apply {
            layoutParams = llp(match, wrap).apply { topMargin = 4; bottomMargin = 4 }

            addView(tv("🔄 Refresh Universe", 12f, teal, bold = true).apply {
                setBackgroundColor(0xFF0D2020.toInt()); setPadding(12, 10, 12, 10)
                gravity = Gravity.CENTER
                layoutParams = llp(0, wrap, 1f).apply { marginEnd = 4 }
                setOnClickListener {
                    lifecycleScope.launch(Dispatchers.IO) {
                        DynamicAltTokenRegistry.runDiscoveryCycle()
                        withContext(Dispatchers.Main) { selectTab(3) }
                    }
                }
            })

            addView(tv("🔄 Refresh UI", 12f, blue, bold = true).apply {
                setBackgroundColor(0xFF0D1020.toInt()); setPadding(12, 10, 12, 10)
                gravity = Gravity.CENTER
                layoutParams = llp(0, wrap, 1f)
                setOnClickListener { buildFullDashboard() }
            })
        })
    }

    private fun buildSubAiCard(name: String, mode: String, paper: Boolean, balance: Double, wr: Int, open: Int, pnl: Double): LinearLayout {
        val pnlColor = if (pnl >= 0) green else red
        val wrColor  = if (wr >= 55) green else if (wr >= 40) amber else red
        return hBox(card, 14, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(name, 12f, white, bold = true).apply { layoutParams = llp(0, wrap, 2f) })
            addView(tv(if (paper) "PAPER" else "LIVE", 9f, if (paper) amber else green, bold = true).apply {
                setBackgroundColor(if (paper) 0xFF2D1A00.toInt() else 0xFF002D0D.toInt())
                setPadding(5, 2, 5, 2); layoutParams = llp(wrap, wrap).apply { marginEnd = 6 }
            })
            addView(tv("$wr%WR", 11f, wrColor, mono = true).apply { layoutParams = llp(wrap, wrap).apply { marginEnd = 6 } })
            addView(tv("$open open", 10f, blue, mono = true).apply { layoutParams = llp(wrap, wrap).apply { marginEnd = 6 } })
            if (balance > 0) addView(tv("◎${"%.2f".format(balance)}", 10f, white, mono = true))
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // DIALOGS
    // ═══════════════════════════════════════════════════════════════════════════

    private fun showAddToWatchlistDialog() {
        val topTokens = DynamicAltTokenRegistry.getAllTokens(SortMode.QUALITY).take(100)
        val labels    = topTokens.map { "${it.emoji} ${it.symbol} — ${it.name.take(16)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Add Token to Watchlist")
            .setItems(labels) { _, which ->
                val tok = topTokens[which]
                WatchlistEngine.addToWatchlist(tok.symbol, tok.mint)
                Toast.makeText(this, "📌 ${tok.symbol} added", Toast.LENGTH_SHORT).show()
                if (currentTab == 1) selectTab(1)
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // UI FACTORY HELPERS
    // ═══════════════════════════════════════════════════════════════════════════

    private fun buildTile(accentColor: Int, title: String, badge: String, badgeColor: Int, onClick: (() -> Unit)? = null): LinearLayout {
        return vBox(card, 16, 14).apply {
            addView(View(this@CryptoAltActivity).apply {
                setBackgroundColor(accentColor)
                layoutParams = llp(match, 2).apply { bottomMargin = 8 }
            })
            val header = hBox().apply { gravity = Gravity.CENTER_VERTICAL }
            header.addView(tv(title, 13f, white, bold = true).apply { layoutParams = llp(0, wrap, 1f) })
            header.addView(tv(badge, 9f, badgeColor, bold = true).apply {
                setBackgroundColor(0xFF0D0D1A.toInt()); setPadding(6, 3, 6, 3)
            })
            if (onClick != null) {
                header.addView(tv(" ›", 16f, AateUi.TEXT_MUTED).apply { setPadding(4, 0, 0, 0) })
            }
            addView(header)
            if (onClick != null) {
                isClickable = true; isFocusable = true
                setOnClickListener { onClick() }
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22F5F7FF), null, null)
            }
        }
    }

    private fun addStatChip(parent: LinearLayout, label: String, value: String, valueColor: Int, weight: Float) {
        parent.addView(vBox(0xFF111827.toInt(), 8, 6).apply {
            layoutParams = llp(0, wrap, weight).apply { marginEnd = 3 }
            gravity = Gravity.CENTER
            addView(tv(value, 13f, valueColor, mono = true, bold = true).apply { gravity = Gravity.CENTER })
            addView(tv(label, 8f, muted).apply { gravity = Gravity.CENTER })
        })
    }

    private fun addSectionHeader(text: String, color: Int) {
        llContent.addView(tv(text, 12f, color, bold = true).apply { setPadding(16, 14, 16, 6) })
    }

    private fun addEmptyState(msg: String) {
        llContent.addView(tv(msg, 13f, muted).apply {
            gravity = Gravity.CENTER; setPadding(16, 32, 16, 32)
            layoutParams = llp(match, wrap)
        })
    }

    private fun addDivider() {
        llContent.addView(View(this).apply {
            setBackgroundColor(divBg)
            layoutParams = llp(match, 1).apply { topMargin = 8; bottomMargin = 8 }
        })
    }

    private fun thinDivider() = View(this).apply {
        setBackgroundColor(divBg); layoutParams = llp(match, 1)
    }

    private fun addToggleRow(label: String, current: Boolean, onChange: (Boolean) -> Unit) {
        llContent.addView(hBox(card, 16, 12).apply {
            layoutParams = llp(match, wrap).apply { bottomMargin = 2 }
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(label, 13f, white).apply { layoutParams = llp(0, wrap, 1f) })
            addView(Switch(this@CryptoAltActivity).apply {
                isChecked = current
                contentDescription = label
                setOnClickListener {
                    // Only a verified save can move the switch, including after a cancelled confirmation.
                    isChecked = current
                    onChange(!current)
                }
            })
        })
        llContent.addView(thinDivider())
    }

    private fun addInfoRow(label: String, value: String) {
        llContent.addView(hBox(card, 16, 10).apply {
            layoutParams = llp(match, wrap).apply { bottomMargin = 2 }
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(label, 13f, muted).apply { layoutParams = llp(0, wrap, 1f) })
            addView(tv(value, 13f, white, mono = true))
        })
        llContent.addView(thinDivider())
    }

    private fun progressBar(color: Int, pct: Int) = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100; progress = pct
        progressTintList = android.content.res.ColorStateList.valueOf(color)
        layoutParams = llp(match, 6).apply { topMargin = 2; bottomMargin = 2 }
    }

    private fun fmtPrice(price: Double): String = when {
        price == 0.0  -> "—"
        price > 1000  -> "$%.0f".format(price)
        price > 1     -> "$%.4f".format(price)
        price > 0.001 -> "$%.6f".format(price)
        else          -> "$%.8f".format(price)
    }

    private fun Double.fmtVol(): String = when {
        this == 0.0 -> "—"
        this >= 1e9  -> "$%.1fB".format(this / 1e9)
        this >= 1e6  -> "$%.1fM".format(this / 1e6)
        this >= 1e3  -> "$%.0fK".format(this / 1e3)
        else         -> "$%.0f".format(this)
    }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false, mono: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        if (mono) typeface = android.graphics.Typeface.MONOSPACE
    }

    /**
     * V5.0.7013 §THE_TWO_FUNCTIONS_THAT_ARE_THIS_SCREEN.
     *
     * Almost every panel, row, tile and strip in Crypto Alts is an hBox or a
     * vBox. Both painted a FLAT, SQUARE, hard-edged rectangle —
     * setBackgroundColor and nothing else — which is precisely the shape the
     * renders do not have and the shape the operator kept seeing after three
     * restyle passes. Restyling here restyles the screen; restyling anywhere
     * else restyles one panel.
     *
     * Two changes, both at this one site:
     *
     *  1. SURFACE. A flat fill becomes the render's card: 14dp radius, a
     *     top-to-bottom gradient so the slab has a light source, and the
     *     hairline stroke that separates it from the aurora ground behind it.
     *
     *  2. PADDING UNITS. Every call site passes its padding as raw PIXELS
     *     (`hBox(card, 12, 6)`), so on a 3x phone a "12" gutter was 4dp and the
     *     whole screen read as a dense table. The numbers were always meant as
     *     dp — they were written on a 1x mental model — so they are converted
     *     here rather than edited at 470 call sites. This is most of the
     *     breathing room the renders have and this screen did not.
     */
    private fun boxSurface(fill: Int): android.graphics.drawable.GradientDrawable =
        AateUi.cardBackground(
            this,
            top = fill,
            bottom = AateUi.withAlpha(fill, 0xE6),
            stroke = AateUi.withAlpha(AateUi.STROKE_SOFT, 0xCC),
            radiusDp = 14f,
        )

    private fun hBox(bg: Int = 0, padH: Int = 0, padV: Int = 0) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        if (bg != 0) background = boxSurface(bg)
        if (padH > 0 || padV > 0) {
            setPadding(AateUi.dp(context, padH), AateUi.dp(context, padV), AateUi.dp(context, padH), AateUi.dp(context, padV))
        }
        layoutParams = llp(match, wrap)
    }

    private fun vBox(bg: Int = 0, padH: Int = 0, padV: Int = 0) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        if (bg != 0) background = boxSurface(bg)
        if (padH > 0 || padV > 0) {
            setPadding(AateUi.dp(context, padH), AateUi.dp(context, padV), AateUi.dp(context, padH), AateUi.dp(context, padV))
        }
        // Cards need a gap between them to read as separate cards at all. The
        // old 3px margin was a hairline on every real device.
        layoutParams = llp(match, wrap).apply {
            bottomMargin = AateUi.dp(context, if (bg != 0) 8 else 3)
        }
    }

    private val match = LinearLayout.LayoutParams.MATCH_PARENT
    private val wrap  = LinearLayout.LayoutParams.WRAP_CONTENT
    private fun llp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun getPhaseLabel(): String {
        val brain = com.lifecyclebot.perps.crypto.brain.CryptoBrain
        val trades = brain.tradeCount()
        val wr     = brain.winRate()
        return when {
            trades == 0    -> "INIT — tap ▶ Run"
            trades < 50    -> "SEEDING ($trades/50)"
            trades < 1000  -> "BOOTSTRAP ($trades/1000)"
            trades < 3000  -> "LEARNING ($trades/3000)"
            trades < 5000  -> "VALIDATING ($trades/5000)"
            wr >= 55.0     -> "READY ✅"
            else           -> "MATURITY ($trades)"
        }
    }
    private fun phaseColor(phase: String) = when (phase) {
        "BOOTSTRAP"  -> muted
        "LEARNING"   -> blue
        "VALIDATING" -> amber
        "MATURING"   -> orange
        "READY"      -> green
        else         -> muted
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODE DETAIL DIALOGS — tap any tile to see full stats
    // ═══════════════════════════════════════════════════════════════════════════

    private fun showReadinessDetailDialog() {
        try {
            val phase      = getPhaseLabel()
            val brain      = com.lifecyclebot.perps.crypto.brain.CryptoBrain
            val wr         = brain.winRate()
            val trades     = brain.tradeCount()
            val flProgress = brain.progressPct()
            val threshold  = brain.getSpotScoreFloor()
            val msg = buildString {
                appendLine("🚦 LIVE READINESS — ALT TRADER")
                appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("Phase: $phase")
                appendLine("Win Rate: ${"%.1f".format(wr)}%")
                appendLine("Trades: $trades")
                appendLine()
                appendLine("📚 FLUID LEARNING")
                appendLine("━━━━━━━━━━━━━━━━━")
                appendLine("Progress: $flProgress%")
                appendLine("Data Book: CRYPTO (isolated)")
                appendLine("Score Threshold: $threshold")
                appendLine()
                appendLine("Requirements to go LIVE:")
                appendLine("• 1000+ trades")
                appendLine("• 55%+ win rate")
                appendLine("• 30-day proof run complete")
            }
            AlertDialog.Builder(this)
                .setTitle("🚦 Live Readiness")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Readiness: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showProofRunDetailDialog() {
        try {
            val isActive  = RunTracker30D.isRunActive()
            val day       = RunTracker30D.getCurrentDay()
            val lane      = RunTracker30D.getLaneStats("CRYPTO_ALT")
            val pnl       = (lane["pnlSol"] as? Double) ?: 0.0
            val maxDD     = RunTracker30D.maxDrawdown
            val integrity = RunTracker30D.integrityScore()
            val msg = buildString {
                appendLine("📈 30-DAY PROOF RUN")
                appendLine("━━━━━━━━━━━━━━━━━━")
                appendLine()
                if (isActive) {
                    appendLine("Day: $day / 30")
                    appendLine("Realized PnL: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)}◎")
                    appendLine("Max Drawdown: ${"%.1f".format(maxDD)}%")
                    appendLine("Integrity: $integrity / 100")
                } else {
                    appendLine("Status: NOT STARTED")
                    appendLine()
                    appendLine("Complete 30 consecutive trading")
                    appendLine("days to qualify for live mode.")
                }
                appendLine()
                appendLine("The proof run validates that the")
                appendLine("AI is ready for real money.")
            }
            AlertDialog.Builder(this)
                .setTitle("📈 30-Day Proof Run")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "ProofRun: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showShitCoinDetailDialog() {
        try {
            val stats   = ShitCoinTraderAI.getStats()
            val mode    = ShitCoinTraderAI.getCurrentMode()
            val modeEmoji = when (mode) {
                ShitCoinTraderAI.ShitCoinMode.HUNTING    -> "🎯"
                ShitCoinTraderAI.ShitCoinMode.POSITIONED -> "📍"
                ShitCoinTraderAI.ShitCoinMode.CAUTIOUS   -> "⚠️"
                ShitCoinTraderAI.ShitCoinMode.PAUSED     -> "⏸️"
                ShitCoinTraderAI.ShitCoinMode.GRADUATION -> "🎓"
            }
            val msg = buildString {
                appendLine("💩 SHITCOIN DEGEN")
                appendLine("━━━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("$modeEmoji Mode: ${mode.name}")
                appendLine("Balance: ${"%.4f".format(stats.balanceSol)}◎")
                appendLine()
                appendLine("📊 DAILY STATS")
                appendLine("W/L: ${stats.dailyWins} / ${stats.dailyLosses}")
                appendLine("Trades: ${stats.dailyTradeCount}")
                appendLine("Win Rate: ${"%.1f".format(stats.winRate)}%")
                appendLine("Day PnL: ${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.4f".format(stats.dailyPnlSol)}◎")
                appendLine("Open: ${stats.activePositions}")
                appendLine()
                appendLine("🎰 TARGETS")
                appendLine("MCap: < \$30K")
                appendLine("Age: < 6 hours")
                appendLine("Max Size: 0.20◎")
                appendLine("Hold: < 15 min")
            }
            AlertDialog.Builder(this)
                .setTitle("💩 ShitCoin Degen")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .setNeutralButton("Reset Daily") { d, _ ->
                    ShitCoinTraderAI.resetDaily()
                    Toast.makeText(this, "ShitCoin daily reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "ShitCoin: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showQualityDetailDialog() {
        try {
            val wr        = QualityTraderAI.getWinRate()
            val pnl       = QualityTraderAI.getDailyPnl()
            val positions = QualityTraderAI.getActivePositions()
            val tp        = QualityTraderAI.getFluidTakeProfit()
            val sl        = QualityTraderAI.getFluidStopLoss()
            val posList   = if (positions.isEmpty()) "  (none)" else
                positions.joinToString("\n") { pos ->
                    "  • ${pos.symbol}  \$${(pos.entryMcap / 1_000).toInt()}K  ${((System.currentTimeMillis() - pos.entryTime) / 60_000)}m"
                }
            val msg = buildString {
                appendLine("💎 QUALITY MODE  (\$100K–\$1M)")
                appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("Win Rate: ${"%.1f".format(wr)}%")
                appendLine("Day PnL: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)}◎")
                appendLine("Open: ${positions.size}")
                appendLine("TP: +${tp.toInt()}%  SL: -${sl.toInt()}%")
                appendLine()
                appendLine("📍 POSITIONS")
                appendLine(posList)
                appendLine()
                appendLine("CRITERIA")
                appendLine("• MCap: \$100K – \$1M")
                appendLine("• Age: 30+ min")
                appendLine("• Holders: 50+")
            }
            AlertDialog.Builder(this)
                .setTitle("💎 Quality Mode")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Quality: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBlueChipDetailDialog() {
        try {
            val stats     = BlueChipTraderAI.getStats()
            val wr        = BlueChipTraderAI.getWinRatePct()
            val pnl       = BlueChipTraderAI.getDailyPnlSol()
            val bal       = CryptoAltTrader.getBalance()  // V5.9.5: shared wallet
            val positions = BlueChipTraderAI.getActivePositions()
            val modeEmoji = when (stats.mode) {
                BlueChipTraderAI.BlueChipMode.HUNTING    -> "🎯"
                BlueChipTraderAI.BlueChipMode.POSITIONED -> "📊"
                BlueChipTraderAI.BlueChipMode.CAUTIOUS   -> "⚠️"
                BlueChipTraderAI.BlueChipMode.PAUSED     -> "⏸️"
            }
            val posList = if (positions.isEmpty()) "  (none)" else
                positions.joinToString("\n") { pos ->
                    val mcapM = pos.marketCapUsd / 1_000_000
                    val mcapStr = if (mcapM >= 1) "${"%.1f".format(mcapM)}M" else "${(pos.marketCapUsd / 1_000).toInt()}K"
                    "  • ${pos.symbol}  \$$mcapStr  ${((System.currentTimeMillis() - pos.entryTime) / 60_000)}m"
                }
            val msg = buildString {
                appendLine("🔵 BLUE CHIP TRADES  (\$1M+)")
                appendLine("━━━━━━━━━━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("$modeEmoji Mode: ${stats.mode.name}")
                appendLine("Balance: ${"%.4f".format(bal)}◎")
                appendLine("Win Rate: $wr%")
                appendLine("Day PnL: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)}◎")
                appendLine("Open: ${positions.size}")
                appendLine()
                appendLine("📍 POSITIONS")
                appendLine(posList)
                appendLine()
                appendLine("CRITERIA")
                appendLine("• MCap: \$1M+")
                appendLine("• Liq: \$200K+")
                appendLine("• TP: 10-20%  SL: -8%")
            }
            AlertDialog.Builder(this)
                .setTitle("🔵 Blue Chip Trades")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .setNeutralButton("Reset Daily") { d, _ ->
                    BlueChipTraderAI.resetDaily()
                    Toast.makeText(this, "BlueChip daily reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "BlueChip: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showExpressDetailDialog() {
        try {
            val stats = ShitCoinExpress.getStats()
            val rides = ShitCoinExpress.getActiveRides()
            val msg = buildString {
                appendLine("⚡ EXPRESS MODE")
                appendLine("━━━━━━━━━━━━━━")
                appendLine()
                appendLine("Strategy: High Velocity Momentum")
                appendLine("Win Rate: ${"%.1f".format(stats.winRate)}%")
                appendLine("Day PnL: ${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.4f".format(stats.dailyPnlSol)}◎")
                appendLine("Daily Rides: ${stats.dailyRides}")
                appendLine("Active Rides: ${rides.size}")
                appendLine()
                if (rides.isNotEmpty()) {
                    appendLine("🏇 ACTIVE RIDES")
                    rides.forEach { r ->
                        appendLine("  • ${r.symbol}  Mom:${"%.0f".format(r.entryMomentum)}  BP:${"%.0f".format(r.entryBuyPressure)}%  ${((System.currentTimeMillis()-r.entryTime)/60000)}m")
                    }
                }
                appendLine()
                appendLine("Exits on momentum fade or")
                appendLine("buy pressure drop below 40%")
            }
            AlertDialog.Builder(this)
                .setTitle("⚡ Express Mode")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Express: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMoonshotDetailDialog() {
        try {
            val wr        = MoonshotTraderAI.getWinRatePct()
            val pnl       = MoonshotTraderAI.getDailyPnlSol()
            val positions = MoonshotTraderAI.getActivePositions()
            val tenX      = MoonshotTraderAI.getLifetimeTenX()
            val hundredX  = MoonshotTraderAI.getLifetimeHundredX()
            val thousandX = MoonshotTraderAI.getLifetimeThousandX()
            val learn     = (MoonshotTraderAI.getLearningProgress() * 100).toInt()
            val spaceModeStats = MoonshotTraderAI.getSpaceModeStats()
            val posList = if (positions.isEmpty()) "  (none)" else
                positions.joinToString("\n") { "  ${it.spaceMode.emoji} ${it.symbol}  ${((System.currentTimeMillis() - it.entryTime) / 60_000)}m  TP:+${it.takeProfitPct.toInt()}%" }
            val msg = buildString {
                appendLine("🌙 MOONSHOT MODE")
                appendLine("━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("Learning: $learn%")
                appendLine("Win Rate: $wr%")
                appendLine("Day PnL: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)}◎")
                appendLine("W/L: ${MoonshotTraderAI.getDailyWins()}/${MoonshotTraderAI.getDailyLosses()}")
                appendLine()
                appendLine("🏆 LIFETIME HITS")
                appendLine("🔟 10x: $tenX   💯 100x: $hundredX   🌌 1000x: $thousandX")
                appendLine()
                appendLine("📍 POSITIONS (${positions.size})")
                appendLine(posList)
                appendLine()
                appendLine("SPACE MODES")
                spaceModeStats.forEach { (mode, cnt) ->
                    if (cnt > 0) appendLine("  ${mode.emoji} ${mode.displayName}: $cnt")
                }
            }
            AlertDialog.Builder(this)
                .setTitle("🌙 Moonshot Mode")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .setNeutralButton("Reset Daily") { d, _ ->
                    MoonshotTraderAI.resetDaily()
                    Toast.makeText(this, "Moonshot daily reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Moonshot: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showManipDetailDialog() {
        try {
            val stats     = ManipulatedTraderAI.getStats()
            val positions = ManipulatedTraderAI.getActivePositions()
            val manipWr   = if (stats.dailyWins + stats.dailyLosses > 0)
                (stats.dailyWins.toDouble() / (stats.dailyWins + stats.dailyLosses) * 100) else 0.0
            val posList = if (positions.isEmpty()) "  (none)" else
                positions.joinToString("\n") { "  🎭 ${it.symbol}  Score:${it.manipScore}  ${((System.currentTimeMillis() - it.entryTime) / 60_000)}m" }
            val msg = buildString {
                appendLine("🎭 MANIP CATCH")
                appendLine("━━━━━━━━━━━━━")
                appendLine()
                appendLine("Strategy: Manipulation Detector")
                appendLine("Total Caught: ${stats.totalManipCaught}")
                appendLine("Win Rate: ${"%.1f".format(manipWr)}%")
                appendLine("Day PnL: ${if (stats.dailyPnlSol >= 0) "+" else ""}${"%.4f".format(stats.dailyPnlSol)}◎")
                appendLine("W/L: ${stats.dailyWins}/${stats.dailyLosses}")
                appendLine("Open: ${stats.activeCount}")
                appendLine()
                appendLine("📍 POSITIONS")
                appendLine(posList)
                appendLine()
                appendLine("Catches pump & dump patterns,")
                appendLine("wash trading, and fake volume.")
            }
            AlertDialog.Builder(this)
                .setTitle("🎭 Manip Catch")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Manip: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showShadowFDGDetailDialog() {
        try {
            val shadow  = ShadowLearningEngine.getBlockedTradeStats()
            val topMode = ShadowLearningEngine.getTopTrackedMode() ?: "—"
            val msg = buildString {
                appendLine("👁️ SHADOW FDG LEARNING")
                appendLine("━━━━━━━━━━━━━━━━━━━━━")
                appendLine()
                appendLine("Blocked Trade Analysis")
                appendLine("Total Tracked: ${shadow.totalTracked}")
                appendLine("Would Have Won: ${shadow.wouldHaveWon}")
                appendLine("Would Have Lost: ${shadow.wouldHaveLost}")
                appendLine("Top Mode: $topMode")
                appendLine()
                val whr = if (shadow.totalTracked > 0)
                    (shadow.wouldHaveWon.toDouble() / shadow.totalTracked * 100).toInt() else 0
                appendLine("Shadow Win Rate: $whr%")
                appendLine()
                appendLine("Shadow learning tracks trades")
                appendLine("that were blocked by FDG filters")
                appendLine("to improve AI decision making.")
            }
            AlertDialog.Builder(this)
                .setTitle("👁️ Shadow FDG")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Shadow: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showHiveMindDetailDialog() {
        try {
            val ciStats = com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.getStats()
            val clStats = com.lifecyclebot.collective.CollectiveLearning.getStats()
            val msg = buildString {
                appendLine("🐝 HIVE MIND")
                appendLine("━━━━━━━━━━━")
                appendLine()
                appendLine("Collective Intelligence AI")
                appendLine("Enabled: ${ciStats.isEnabled}")
                appendLine("Cached Patterns: ${ciStats.cachedPatterns}")
                appendLine("Cached Modes: ${ciStats.cachedModes}")
                appendLine("Consensus: ${ciStats.cachedConsensus}")
                appendLine("Conf Threshold: ${ciStats.dynamicConfThreshold}%")
                appendLine("Anomalies: ${ciStats.anomaliesDetected}")
                appendLine()
                appendLine("🌐 COLLECTIVE LEARNING")
                appendLine("Network: ${if (com.lifecyclebot.collective.CollectiveLearning.isEnabled()) "CONNECTED" else "OFFLINE"}")
                appendLine("Patterns: ${clStats["patterns"]}")
                appendLine("Blacklisted: ${clStats["blacklistedTokens"]}")
                appendLine()
                appendLine("MODE RECOMMENDATIONS")
                listOf("ShitCoin","BlueChip","Express","Moonshot","Manip").forEach { mode ->
                    val rec = com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.getModeRecommendation(mode)
                    appendLine("  $mode → ${rec.name}")
                }
            }
            AlertDialog.Builder(this)
                .setTitle("🐝 Hive Mind")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "HiveMind: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

}
