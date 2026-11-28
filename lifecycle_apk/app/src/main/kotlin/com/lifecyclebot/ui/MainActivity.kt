package com.lifecyclebot.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.*
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import coil.transform.CircleCropTransformation
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.*
import com.lifecyclebot.R
import com.lifecyclebot.data.*
import com.lifecyclebot.engine.SafetyTier
import com.lifecyclebot.engine.OpenPnlSanity
import com.lifecyclebot.engine.WalletConnectionState
import com.lifecyclebot.engine.WalletManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.pow

class MainActivity : AppCompatActivity() {

    private lateinit var vm: BotViewModel
    private lateinit var currency: com.lifecyclebot.engine.CurrencyManager
    private var pendingLearningBackup: java.io.File? = null

    // 5.0.6637c — explicit Storage Access Framework boundary. Learning backups
    // are written only to a document the operator selects; AATE no longer asks
    // for blanket MANAGE_EXTERNAL_STORAGE access on every launch.
    private val createLearningBackupDocument = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { destination ->
        val source = pendingLearningBackup
        pendingLearningBackup = null
        if (destination != null && source != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val outcome = try {
                    val output = contentResolver.openOutputStream(destination, "wt")
                        ?: throw IllegalStateException("Selected destination is not writable")
                    output.use { out -> source.inputStream().use { input -> input.copyTo(out) } }
                    true to "Learning backup exported"
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.warn(
                        "MainActivity",
                        "LEARNING_BACKUP_EXPORT_FAILED_6637C: ${e.message}"
                    )
                    false to "Export failed: ${e.message ?: "unknown error"}"
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        if (outcome.first) "OK ${outcome.second}" else "FAIL ${outcome.second}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private val openLearningBackupDocument = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { source ->
        if (source != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val staged = java.io.File.createTempFile("aate_learning_import_", ".json", cacheDir)
                val outcome = try {
                    val input = contentResolver.openInputStream(source)
                        ?: throw IllegalStateException("Selected backup is not readable")
                    input.use { stream ->
                        staged.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var total = 0L
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > MAX_LEARNING_BACKUP_BYTES_6637C) {
                                    throw IllegalArgumentException("Backup exceeds 96 MB limit")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    val restored = com.lifecyclebot.engine.PersistentLearning
                        .importFullBackup(this@MainActivity, staged)
                    if (!restored) throw IllegalArgumentException("Backup schema was rejected")
                    true to "Learning backup imported; restart AATE to apply it"
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.warn(
                        "MainActivity",
                        "LEARNING_BACKUP_IMPORT_REJECTED_6637C: ${e.message}"
                    )
                    false to "Import rejected: ${e.message ?: "invalid backup"}"
                } finally {
                    runCatching { staged.delete() }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        if (outcome.first) "OK ${outcome.second}" else "FAIL ${outcome.second}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // top bar
    private lateinit var tvNetworkLabel: TextView
    private lateinit var btnWalletTop: View
    private lateinit var tvWalletDot: View
    private lateinit var tvWalletShort: TextView
    private lateinit var brainContainer: FrameLayout
    private lateinit var pbBrainProgress: ProgressBar
    private lateinit var tvBrainEmoji: TextView

    // V5.9.29: live-readiness banner
    private lateinit var readinessBanner: View
    private lateinit var tvReadinessDot: TextView
    private lateinit var tvReadinessStatus: TextView
    private lateinit var tvReadinessLatency: TextView

    // hero balance
    private lateinit var tvBalanceLarge: TextView
    private lateinit var tvBalanceUsd: TextView
    private lateinit var tvPnlChange: TextView
    private lateinit var tvPnlChangePct: TextView
    private lateinit var tvSolPrice: TextView
    private lateinit var btnCurrencySelector: TextView

    // bot status card
    private lateinit var tvTokenName: TextView
    private lateinit var tvTokenPhase: TextView
    private lateinit var tvSignalChip: TextView
    private lateinit var tvPrice: TextView
    private lateinit var tvMcap: TextView
    private lateinit var tvPosition: TextView
    private lateinit var pbEntry: ProgressBar
    private lateinit var pbExit: ProgressBar
    private lateinit var pbVol: ProgressBar
    private lateinit var pbPress: ProgressBar
    private lateinit var tvEntryVal: TextView
    private lateinit var tvExitVal: TextView
    private lateinit var tvVolVal: TextView
    private lateinit var tvPressVal: TextView

    // chart
    private lateinit var priceChart: LineChart
    private lateinit var tvSafetyChip: TextView

    // safety
    private lateinit var tvSafety: TextView
    private lateinit var tvRugcheck: TextView

    // trades
    private lateinit var llTradeList: LinearLayout
    private lateinit var tvTradeCount: TextView
    private lateinit var tvNoTrades: TextView
    // bonding curve + whale
    private lateinit var pbBondingCurve: android.widget.ProgressBar
    private lateinit var tvCurveStage: android.widget.TextView
    private lateinit var pbWhale: android.widget.ProgressBar
    private lateinit var tvWhaleSummary: android.widget.TextView
    // nav buttons
    private lateinit var btnOpenJournal: android.widget.TextView
    private lateinit var btnOpenAlerts: android.widget.TextView
    private lateinit var cardOpenPositions: android.view.View
    private lateinit var llOpenPositions: LinearLayout
    private lateinit var tvTotalExposure: TextView
    private lateinit var tvTotalUnrealisedPnl: TextView

    // V4.0: Treasury positions panel
    private lateinit var cardTreasuryPositions: android.view.View
    private lateinit var llTreasuryPositions: LinearLayout
    private lateinit var tvTreasuryExposure: TextView
    private lateinit var tvTreasuryPnl: TextView

    // V4.0: Blue Chip positions panel
    private lateinit var cardBlueChipPositions: android.view.View
    private lateinit var llBlueChipPositions: LinearLayout
    private lateinit var tvBlueChipExposure: TextView
    private lateinit var tvBlueChipPnl: TextView

    // Quality positions panel ($100K-$1M mcap)
    private lateinit var cardQualityPositions: android.view.View
    private lateinit var llQualityPositions: LinearLayout
    private lateinit var tvQualityExposure: TextView
    private lateinit var tvQualityPnl: TextView

    // V4.0: ShitCoin positions panel
    private lateinit var cardShitCoinPositions: android.view.View
    private lateinit var llShitCoinPositions: LinearLayout
    private lateinit var tvShitCoinExposure: TextView
    private lateinit var tvShitCoinPnl: TextView
    private lateinit var tvShitCoinMode: TextView
    private lateinit var tvShitCoinWinRate: TextView
    private lateinit var tvShitCoinDailyPnl: TextView

    // V5.9: ShitCoinExpress positions panel
    private lateinit var cardExpressPositions: android.view.View
    private lateinit var llExpressPositions: LinearLayout
    private lateinit var tvExpressExposure: TextView
    private lateinit var tvExpressPnl: TextView
    private lateinit var tvExpressWinRate: TextView
    private lateinit var tvExpressDailyPnl: TextView

    // MANIP The Manipulated positions panel
    private lateinit var cardManipulatedPositions: android.view.View
    private lateinit var llManipPositions: LinearLayout
    private lateinit var tvManipExposure: TextView
    private lateinit var tvManipPnl: TextView
    private lateinit var tvManipWinRate: TextView
    private lateinit var tvManipDailyPnl: TextView
    private lateinit var tvManipCaught: TextView

    // V5.9.222: Cyclic $500→$1M panel
    private var cardCyclicPanel: LinearLayout? = null

    // V5.2: Moonshot positions panel
    private lateinit var cardMoonshotPositions: android.view.View
    private lateinit var llMoonshotPositions: LinearLayout
    private lateinit var tvMoonshotExposure: TextView
    private lateinit var tvMoonshotPnl: TextView
    private lateinit var tvMoonshotMode: TextView
    private lateinit var tvMoonshotWinRate: TextView
    private lateinit var tvMoonshotDailyPnl: TextView
    private lateinit var tvMoonshotLearning: TextView

    // V5.6.29d: Network Signals panel (Collective Intelligence)
    private lateinit var cardNetworkSignals: android.view.View
    private lateinit var llNetworkSignals: LinearLayout
    private lateinit var tvNetworkSignalCount: TextView
    private lateinit var tvNetworkMegaWinners: TextView
    private lateinit var tvNetworkHotTokens: TextView
    private lateinit var tvNetworkAvoid: TextView
    private lateinit var tvNetworkLastSync: TextView

    // V5.6.29d: Project Sniper panel
    private lateinit var cardSniperPositions: android.view.View
    private lateinit var llSniperMissions: LinearLayout
    private lateinit var tvSniperExposure: TextView
    private lateinit var tvSniperRank: TextView
    private lateinit var tvSniperWinRate: TextView
    private lateinit var tvSniperDailyPnl: TextView

    // V5.2: Tile Stats TextViews (show wins/trades on each tile)
    private lateinit var tvV3Stats: TextView
    private lateinit var tvTreasuryStats: TextView
    private lateinit var tvBlueChipStats: TextView
    private lateinit var tvShitCoinStats: TextView
    private lateinit var tvExpressStats: TextView
    private lateinit var tvManipStats: TextView
    private lateinit var tvMoonshotStats: TextView
    private var tvPerpsStats: TextView? = null
    // Note: Below 4 tiles don't have stats TextViews in XML yet
    private var tvAiBrainStats: TextView? = null
    private var tvShadowStats: TextView? = null
    private var tvRegimesStats: TextView? = null
    private var tv25AIsStats: TextView? = null

    // V5.7: Perps Trading UI
    private var cardPerpsTrading: android.view.View? = null
    private var tvPerpsModeBadge: TextView? = null
    private var tvPerpsBalance: TextView? = null
    private var tvPerpsPnl: TextView? = null
    private var tvPerpsWinRate: TextView? = null
    private var tvPerpsTrades: TextView? = null
    private var tvPerpsReadinessPhase: TextView? = null
    private var viewPerpsReadinessBar: android.view.View? = null
    private var tvPerpsReadinessText: TextView? = null
    private var tvPerpsSolPrice: TextView? = null
    private var tvPerpsSolChange: TextView? = null
    private var llPerpsPositions: LinearLayout? = null

    // V5.7.1: Layer Confidence Dashboard
    private var tvLayerSyncCount: TextView? = null
    private var tvLayer1Name: TextView? = null
    private var tvLayer1Score: TextView? = null
    private var tvLayer2Name: TextView? = null
    private var tvLayer2Score: TextView? = null
    private var tvLayer3Name: TextView? = null
    private var tvLayer3Score: TextView? = null
    private var tvLayer4Name: TextView? = null
    private var tvLayer4Score: TextView? = null
    private var tvLayerLearningEvents: TextView? = null
    private var tvLayerCrossSync: TextView? = null

    // V5.7.4: Perps Card - Quick Stock Prices (AAPL, TSLA, NVDA in header)
    private var tvPerpsAaplPrice: TextView? = null
    private var tvPerpsTslaPrice: TextView? = null
    private var tvPerpsNvdaPrice: TextView? = null

    // V1.0: Crypto Alts UI
    private var tvCryptoAltsStats: TextView? = null
    private var cardCryptoAlts: android.view.View? = null
    private var tvCryptoAltsModeBadge: TextView? = null
    private var tvCryptoAltsBalance: TextView? = null
    private var tvCryptoAltsPnl: TextView? = null
    private var tvCryptoAltsWinRate: TextView? = null
    private var tvCryptoAltsTrades: TextView? = null
    private var tvCryptoAltsPhase: TextView? = null
    private var viewCryptoAltsBar: android.view.View? = null
    private var tvCryptoAltsReadiness: TextView? = null
    private var tvCryptoAltsProgress: TextView? = null
    private var tvAltsBtcPrice: TextView? = null
    private var tvAltsBtcChange: TextView? = null
    private var tvAltsEthPrice: TextView? = null
    private var tvAltsEthChange: TextView? = null
    private var tvAltsBnbPrice: TextView? = null
    private var tvAltsBnbChange: TextView? = null
    private var tvAltsXrpPrice: TextView? = null
    private var tvAltsXrpChange: TextView? = null
    private var llCryptoAltsPositions: LinearLayout? = null

    // V5.7.3: Tokenized Stocks UI
    private var cardTokenizedStocks: android.view.View? = null
    private var tvStocksModeBadge: TextView? = null
    private var tvStocksBalance: TextView? = null
    private var tvStocksPnl: TextView? = null
    private var tvStocksWinRate: TextView? = null
    private var tvStocksTrades: TextView? = null
    private var tvStocksStats: TextView? = null
    private var llStocksPositions: LinearLayout? = null
    private var tvStocksMarketHours: TextView? = null
    // Stock price TextViews
    private var tvStocksAaplPrice: TextView? = null
    private var tvStocksAaplChange: TextView? = null
    private var tvStocksTslaPrice: TextView? = null
    private var tvStocksTslaChange: TextView? = null
    private var tvStocksNvdaPrice: TextView? = null
    private var tvStocksNvdaChange: TextView? = null
    private var tvStocksGooglPrice: TextView? = null
    private var tvStocksGooglChange: TextView? = null
    private var tvStocksAmznPrice: TextView? = null
    private var tvStocksMetaPrice: TextView? = null
    private var tvStocksMsftPrice: TextView? = null
    private var tvStocksCoinPrice: TextView? = null

    // V5.7.3: Learning Insights Panel
    private var cardLearningInsights: android.view.View? = null
    private var tvInsightsCount: TextView? = null
    private var tvInsightsPatternsCount: TextView? = null
    private var tvInsightsReplaysCount: TextView? = null
    private var tvInsightsOptimizations: TextView? = null
    private var llRecentInsights: LinearLayout? = null
    private var btnViewAllInsights: TextView? = null

    // V5.2: Side-by-side Treasury + Moonshot row
    private lateinit var rowTreasuryMoonshot: android.view.View
    private lateinit var cardTreasuryMini: android.view.View
    private lateinit var cardMoonshotMini: android.view.View
    private lateinit var llTreasuryMiniPositions: LinearLayout
    private lateinit var llMoonshotMiniPositions: LinearLayout
    private lateinit var tvTreasuryMiniPnl: TextView
    private lateinit var tvMoonshotMiniPnl: TextView

    // V5.2: Chart enhancements
    private lateinit var tvChartSymbol: TextView
    private lateinit var tvChartPrice: TextView
    private lateinit var candleChart: com.github.mikephil.charting.charts.CandleStickChart
    private var selectedChartMint: String? = null
    private var chartTimeRange: String = "5m"
    private var chartType: String = "line"

    // V5.6: DexScreener-style chart metrics
    private var tvChartMcap: TextView? = null
    private var tvChart5mVol: TextView? = null
    private var tvChartLiq: TextView? = null
    private var tvChartHolders: TextView? = null
    private var tvChartBuyPressure: TextView? = null

    // V4.0: AI Status panel
    private lateinit var tvAiHealth: TextView
    private lateinit var tvAiTradingMode: TextView
    private lateinit var tvAiRegime: TextView
    private lateinit var tvAiTreasury: TextView
    private lateinit var tvAiShitCoin: TextView
    private lateinit var tvAiLearning: TextView
    private lateinit var tvAiLayers: TextView

    // decision log
    private lateinit var cardLogScores: android.view.View
    private lateinit var tvLogToken: TextView
    private lateinit var tvLogPhase: TextView
    private lateinit var tvLogSignal: TextView
    private lateinit var tvLogEntry: TextView
    // V5.9.992 — ScoreBarView visual bars (parallel to text rows)
    private var barLogEntry: com.lifecyclebot.ui.ScoreBarView? = null
    private var barLogVol:   com.lifecyclebot.ui.ScoreBarView? = null
    private var barLogPress: com.lifecyclebot.ui.ScoreBarView? = null
    private var barLogMom:   com.lifecyclebot.ui.ScoreBarView? = null
    private lateinit var tvLogExit: TextView
    private lateinit var tvLogVol: TextView
    private lateinit var tvLogPress: TextView
    private lateinit var tvLogMom: TextView
    private lateinit var tvLogEmaFan: TextView
    private lateinit var tvLogFlags: TextView
    private lateinit var tvLogReason: TextView
    private lateinit var tvDecisionLog: TextView
    private lateinit var scrollLog: android.widget.ScrollView
    private lateinit var btnClearLog: TextView
    // V5.9.317: Manual BUY/SELL buttons in active token panel
    private lateinit var btnManualBuy: android.widget.Button
    private lateinit var btnManualSell: android.widget.Button
    private val logLines = ArrayDeque<String>(48)
    private var lastDecisionLogTextHash: Int = 0  // V5.9.1497 — skip no-op StaticLayout relayouts
    private val decisionLogTimeSdf4280 = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
    // V5.0.7285 — was 1200: thirty narrative lines did not fit; the relayout
    // cost the cap guarded is now avoided by the text-hash dedupe instead.
    private val DECISION_LOG_MAX_CHARS_4280 = 3200

    // top-up settings
    private lateinit var switchTopUp: android.widget.Switch
    private lateinit var etTopUpMinGain: EditText
    private lateinit var etTopUpGainStep: EditText
    private lateinit var etTopUpMaxCount: EditText
    private lateinit var etTopUpMaxSol: EditText

    // watchlist
    private lateinit var llTokenList: LinearLayout
    private lateinit var llProbationList: LinearLayout  // V5.0: Side-by-side probation
    private lateinit var llIdleList: LinearLayout       // V5.2: Idle tokens column
    private lateinit var tvProbationHeader: TextView    // V5.0: Probation header
    private lateinit var tvWatchlistHeader: TextView    // V5.2: Watchlist header
    private lateinit var tvIdleHeader: TextView         // V5.2: Idle header
    private lateinit var etAddMint: EditText
    private lateinit var btnAddToken: Button

    // V5.9.672 — Watchlist render throttle. The pollLoop ticks every 2.5s
    // and renderWatchlist tears down + recreates up to 40 token cards on
    // every tick (each card creates ~10 TextViews → AssetManager native
    // applyStyle / theme attribute lookups). Operator pipeline-health dump
    // showed buildTokenCard as the top ANR blocker at 62% main-thread stall.
    // Cheapest non-rewrite fix: throttle the FULL rebuild to ~6s, and skip
    // it entirely when neither the active mint, the open-position count,
    // nor the visible watchlist size changed.
    private var lastWatchlistRenderMs: Long = 0L
    private var lastWatchlistOpenCount: Int = -1
    private var lastWatchlistActiveMint: String = ""

    // V5.2.8: 30-Day Run Stats views
    private lateinit var card30DayRun: View
    private lateinit var tv30DayCounter: TextView
    private lateinit var tv30DayBalance: TextView
    private lateinit var tv30DayReturn: TextView
    private lateinit var tv30DayDrawdown: TextView
    private lateinit var tv30DayTrades: TextView
    private lateinit var tv30DayWLS: TextView
    private lateinit var tv30DayWinRate: TextView
    private lateinit var tv30DayLearning: TextView
    private lateinit var tv30DayAccuracy: TextView
    private lateinit var tv30DayIntegrity: TextView
    private lateinit var btn30DayExport: TextView

    // V5.6.9: Live Readiness Indicator
    private lateinit var cardLiveReadiness: View
    private lateinit var tvLiveReadinessBadge: TextView
    private lateinit var tvReadinessWinRate: TextView
    private lateinit var tvReadinessTrades: TextView
    private lateinit var tvReadinessPhase: TextView
    private lateinit var tvReadinessProgress: TextView
    private lateinit var viewReadinessProgressBar: View
    private lateinit var tvReadinessRecommendation: TextView

    // V5.9.348: Per-trader tabbed readiness ("MEME" | "ALTS" | "PERPS")
    private var currentReadinessTab: String = "MEME"
    private var tvTradersSummary: TextView? = null
    private var tabTraderMeme: TextView? = null
    private var tabTraderAlts: TextView? = null
    private var tabTraderPerps: TextView? = null
    // V5.9.354: Live Readiness card title (updates per tab so the active
    // trader is always visible at a glance — fixes 'cross populating' UX).
    private var tvLiveReadinessTitle: TextView? = null

    // settings
    private lateinit var etActiveToken: EditText
    private lateinit var spMode: Spinner
    private lateinit var spAutoTrade: Spinner
    private lateinit var etStopLoss: EditText
    private lateinit var etExitScore: EditText
    private lateinit var tvAdvancedToggle: TextView
    private lateinit var layoutAdvanced: View
    private lateinit var etSmallBuy: EditText
    private lateinit var etLargeBuy: EditText
    private lateinit var etSlippage: EditText
    private lateinit var etPoll: EditText
    private lateinit var etRpc: EditText
    private lateinit var etTreasuryWalletAddress: EditText
    private lateinit var etTgBotToken: EditText
    private lateinit var etTgChatId: EditText
    private lateinit var etWatchlist: EditText
    private lateinit var etHeliusKey: EditText
    private lateinit var etBirdeyeKey: EditText
    private lateinit var etGroqKey: EditText
    private lateinit var etGeminiKey: EditText
    private lateinit var etJupiterKey: EditText
    private lateinit var switchNotifications: android.widget.Switch
    private lateinit var switchSounds: android.widget.Switch
    private lateinit var switchDarkMode: androidx.appcompat.widget.SwitchCompat
    private lateinit var btnSave: Button

    // bottom bar
    private lateinit var statusDot: View
    private lateinit var tvBotStatus: TextView
    private lateinit var tvMode: TextView
    private lateinit var tvAutoMode: android.widget.TextView
    private lateinit var btnToggle: Button

    // NEW: Pull to refresh
    private lateinit var swipeRefresh: androidx.swiperefreshlayout.widget.SwipeRefreshLayout

    // NEW: Quick stats
    private lateinit var tvStats24hTrades: TextView
    private lateinit var tvStatsWinRate: TextView
    private lateinit var tvStatsOpenPos: TextView
    private lateinit var tvStatsAiConf: TextView

    // NEW: Token logo
    private lateinit var ivTokenLogo: ImageView

    // NEW: Position PnL card
    private lateinit var cardPositionPnl: LinearLayout
    private lateinit var tvPnlSymbol: TextView
    private lateinit var tvPnlEntry: TextView
    private lateinit var tvPnlPercent: TextView
    private lateinit var tvPnlValue: TextView

    // chart data
    private val chartEntries = mutableListOf<Entry>()
    private var chartIdx = 0f
    private var lastChartTokenMint: String? = null  // Track which token's chart is displayed
    // V5.9.1199 — chart redraw throttle. Snapshot 3164/3166 ANR samples show
    // MainActivity.appendChart / TextView/layout churn on Main. Runtime trading
    // does not depend on chart paint, so update the visible chart at low cadence
    // while the bot is active instead of recreating MPAndroidChart datasets every
    // UI emission.
    private var lastChartRenderMs: Long = 0L
    private var lastChartRenderedPrice: Double = 0.0
    private val RUNTIME_CHART_RENDER_MS: Long = 60_000L
    private var runtimeChartSuppressedUntilMs: Long = 0L
    private var advancedExpanded = false
    private var settingsPopulated = false

    // colours
    private val purple  = AateUi.PURPLE
    // ═══════════════════════════════════════════════════════════════
    // V5.9.709 — Render deduplication guards.
    // Heavy render methods (removeAllViews + inflate per token) were
    // firing every 2500ms poll tick regardless of whether the underlying
    // data had changed. With 48 loop ticks/s and position lists, this
    // caused 65%+ main-thread stall time (ANR watchdog confirmed).
    // Each guard stores a lightweight hash of the last rendered data.
    // If the hash is unchanged, the render is skipped entirely.
    // ═══════════════════════════════════════════════════════════════
    private var lastOpenPosHash: Int = -1
    // V5.9.1447 — structural guard for the Manipulated card (mirrors Open Positions).
    private var lastManipPosHash: Int = -1
    private var lastManipRenderMs: Long = 0L
    // V5.9.749 — split the open-positions render into structural-vs-price.
    // The 92.8% main-thread stall was caused by ref-only price ticks (1Hz
    // V5.9.730 loop) blowing the structural hash and forcing a full
    // removeAllViews()/rebuild of every card. Now we use a STRUCTURAL hash
    // (mint + cost + paper flag + qty) for the rebuild path and a
    // minimum 2s interval throttle. Pure price drift no longer rebuilds.
    private var lastOpenPosRenderMs: Long = 0L
    private val OPEN_POS_MIN_RENDER_INTERVAL_MS: Long = 8_000L
    private var lastMoonshotHash: Int = -1
    private var lastMoonshotRenderMs: Long = 0L  // V5.9.1048
    private var lastNetworkSigRenderMs: Long = 0L
    private var lastNetworkSigHash: Int = 0   // V5.9.1456 — structure-hash skip for the network-signals rebuild
    // V5.9.1013 — first-frame/navigation guard. Optional heavy panels and
    // disk/network warmups wait until MainActivity has had a chance to draw.
    private var activityCreatedAtMs: Long = 0L
    private var postFirstFrameWarmupQueued: Boolean = false
    private var lastDecisionLogHash: Int = -1
    private var lastTradesRenderHash: Int = -1
    private var lastWatchlistRenderHash: Int = -1
    private var lastTreasuryRenderMs: Long = 0L   // V5.9.730 ANR debounce
    private var lastTreasuryMints: String = ""      // V5.9.730 dirty-check
    // V5.9.1089 — split Treasury structural render from cheap PnL refresh.
    // ANR dump 5.0.3056 still shows renderTreasuryPositions as top blocker.
    // The old 6s debounce still ran inside updateUi() and still touched live
    // maps + row code. These fields let us rebuild rows only when structure
    // changes and throttle the cheap header PnL refresh separately.
    private var lastTreasuryPnlRefreshMs: Long = 0L
    private var lastTreasuryCachedPnlSol: Double = 0.0
    private var lastCryptoAltsRenderMs: Long = 0L  // V5.9.730 ANR debounce
    private var lastRuntimeBarRenderMs: Long = 0L       // V5.9.1497 — ≤1/sec runtime-bar throttle
    private var lastRuntimeBarCriticalState: Int = -1   // V5.9.1497 — bypass throttle on state change
    private var lastBlueChipHash: Int = -1
    private var lastBlueChipRenderMs: Long = 0L
    private var lastBlueChipCachedPnlSol: Double = 0.0
    private var lastQualityHash: Int = -1
    private var lastShitCoinHash: Int = -1
    private var lastShitCoinCachedPnlSol: Double = 0.0
    // V5.9.1416 — PER-TICK HEAVY-RENDER BUDGET. Each panel already hash/throttle
    // guards itself, but when several panels' structures change on the SAME tick
    // (a burst of opens/closes across lanes) they all removeAllViews()+re-inflate
    // synchronously in one frame — the 53s frame-gap stack the operator reported.
    // This caps the number of heavy panel REBUILDS allowed per updateUi pass.
    // Panels beyond the budget skip their rebuild this tick and request another
    // render shortly after, spreading the work across frames. Cheap header/text
    // updates (setTextIfChanged) are never gated — only full row re-inflation.
    private val HEAVY_RENDER_BUDGET_PER_TICK: Int = 2
    private var heavyRenderBudgetRemaining: Int = 2
    private var deferredHeavyRenderPending: Boolean = false
    // Returns true and consumes one unit if budget remains; else false (defer).
    private fun consumeHeavyRenderBudget(): Boolean {
        return if (heavyRenderBudgetRemaining > 0) { heavyRenderBudgetRemaining--; true }
        else { deferredHeavyRenderPending = true; false }
    }
    private var lastAiStatusRenderMs: Long = 0L
    private var lastTradesRenderMs: Long = 0L
    // V5.9.1229 — dashboard hot-panel throttles. Runtime 3196 showed the
    // scanner/probation fix worked, but MainActivity was still starving the bot
    // via fmtRef/render30DayMeme/updateCyclicPanel/renderOpenPositions.
    private var lastCyclicPanelRenderMs: Long = 0L
    private var lastCyclicPanelHash: Int = -1
    private var last30DayRenderMs: Long = 0L
    private var lastTileStatsRenderMs: Long = 0L
    private var lastDecisionLogRenderMs: Long = 0L
    private data class TrustUiSnapshot(
        val updatedAtMs: Long = 0L,
        val distrustPauses: Int = 0,
        val coachingCount: Int = 0,
        val leaderboardText: String = "",
    )
    @Volatile private var cachedTrustUiSnapshot: TrustUiSnapshot = TrustUiSnapshot()
    private val trustUiRefreshInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val TRUST_UI_REFRESH_MS: Long = 60_000L

    // ─────────────────────────────────────────────────────────────────────
    // V5.9.1474 — P0 MAIN-THREAD OFFLOAD. Operator ANR snapshot: ANR_HINTS=32,
    // max frame gap=5163ms, renderWatchlist TimSort + partition + renderOpenPositions
    // sort all running synchronously on Dispatchers.Main. The UI thread must only
    // CONSUME a precomputed immutable model — never sort/partition/diff 500 tokens.
    //
    // These snapshots hold the ALREADY-partitioned, ALREADY-sorted, ALREADY-capped
    // row lists. The expensive work (the shadowPhase partition + 5-key sortedWith +
    // cap) is done on Dispatchers.Default in precomputeMainRenderModelAsync(); the
    // main thread renderWatchlist/renderOpenPositions just bind the capped rows.
    private data class WatchlistModel(
        val updatedAtMs: Long = 0L,
        // capped, sorted lists ready to bind (immutable copies — safe across threads)
        val activeVisible: List<com.lifecyclebot.data.TokenState> = emptyList(),
        val idleVisible: List<com.lifecyclebot.data.TokenState> = emptyList(),
        val activeTotal: Int = 0,
        val idleTotal: Int = 0,
        // V5.0.4564 — probation must be sorted/capped off Main too. Runtime
        // report showed avgCycle=20s/max=135s with buildProbationCard/StaticLayout
        // on the ANR stack while watchlist/probation churn was 190 rows.
        val probationVisible: List<com.lifecyclebot.engine.GlobalTradeRegistry.ProbationEntry> = emptyList(),
        val probationTotal: Int = 0,
        val structuralHash: Int = 0,
    )
    @Volatile private var cachedWatchlistModel: WatchlistModel = WatchlistModel()
    private data class OpenPositionsModel6078(
        val updatedAtMs: Long = 0L,
        val paperMode8521: Boolean = true,
        val allSorted: List<com.lifecyclebot.data.TokenState> = emptyList(),
        val paperRows8521: List<com.lifecyclebot.engine.truth.PaperPortfolioDisplay8521.Row> = emptyList(),
        val totalExposureSol: Double = 0.0,
        val totalUnrealizedSol: Double = 0.0,
        val laneHeldExtra: Int = 0,
        val structuralHash: Int = 0,
    )
    @Volatile private var cachedOpenPositionsModel6078: OpenPositionsModel6078 = OpenPositionsModel6078()
    private var paperPortfolioRenderer8521: PaperPortfolioRows8521? = null

    private fun openPositionsModelForMode8521(paper: Boolean): OpenPositionsModel6078 =
        cachedOpenPositionsModel6078.takeIf { it.paperMode8521 == paper } ?: OpenPositionsModel6078(paperMode8521 = paper)

    private fun bindOpenHeader8521(model: OpenPositionsModel6078) {
        tvTotalExposure.setTextIfChanged(model.totalExposureSol.fastFixed(3) + "◎ at risk")
        val missing = model.paperRows8521.count { it.pnlSol == null }
        tvTotalUnrealisedPnl.setTextIfChanged(model.totalUnrealizedSol.fastSigned(4) + "◎" +
            if (missing > 0) " · $missing awaiting mark" else "")
        tvTotalUnrealisedPnl.setTextColor(if (model.totalUnrealizedSol >= 0) AateUi.GREEN else AateUi.RED)
    }

    private fun renderPaperPortfolio8521(positions: List<TokenState>): Boolean {
        if (positions.isEmpty() || positions.any { !it.position.isPaperPosition }) return false
        // V5.0.8581 — paper meme positions use the live cards (renderOpenPositions); this renderer is for non-meme books only.
        if (positions.any { com.lifecyclebot.engine.truth.PaperPortfolioDisplay8521.assetClass8521(it) == com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN }) return false
        val ids = positions.mapTo(HashSet()) { it.position.positionId }
        val rows = openPositionsModelForMode8521(true).paperRows8521.filter { it.positionId in ids }
        laneCounts7011 = positions.groupingBy { it.position.tradingMode.ifBlank { "OTHER" }.uppercase() }.eachCount()
        findViewById<TextView>(R.id.tvOpenPositionsModeChip)?.apply {
            text = "PAPER · ALL DESKS"; setTextColor(0xFFB58CFF.toInt())
        }
        findViewById<TextView>("OPEN_POS_LANE_FOOTER".hashCode())?.visibility = View.GONE
        val renderer = paperPortfolioRenderer8521 ?: PaperPortfolioRows8521(this).also { paperPortfolioRenderer8521 = it }
        renderer.render(llOpenPositions, rows, OPENPOS_ROW_CAP, System.currentTimeMillis(), ::openPaperPosition8521)
        lastOpenPosHash = -1 // A subsequent LIVE render must attach its own cached views.
        return true
    }

    private fun openPaperPosition8521(row: com.lifecyclebot.engine.truth.PaperPortfolioDisplay8521.Row) {
        val ts = openPositionsModelForMode8521(true).allSorted.firstOrNull {
            it.position.positionId == row.positionId && it.position.isPaperPosition
        } ?: return
        if (!com.lifecyclebot.engine.truth.CanonicalUiPositionProjection6686.isCurrentPaperOpen8521(ts)) { vm.forceRefresh(); return }
        when (row.assetClass) {
            com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN -> openMemePositionPopout(ts)
            com.lifecyclebot.engine.truth.AssetClass.CRYPTO_ALT -> startActivity(Intent(this, CryptoAltActivity::class.java))
            com.lifecyclebot.engine.truth.AssetClass.UNKNOWN -> AlertDialog.Builder(this)
                .setTitle("${row.symbol} · PAPER")
                .setMessage("Open position · ${row.lane}\nSize ${row.costSol.fastFixed(4)} SOL\nAwaiting its market classification.")
                .setPositiveButton("Close", null).show()
            else -> {
                val tab = when (row.assetClass) {
                    com.lifecyclebot.engine.truth.AssetClass.PERPS -> "PERPS"
                    com.lifecyclebot.engine.truth.AssetClass.FOREX -> "FOREX"
                    com.lifecyclebot.engine.truth.AssetClass.METAL -> "METALS"
                    com.lifecyclebot.engine.truth.AssetClass.COMMODITY -> "COMMODITIES"
                    else -> "STOCKS"
                }
                startActivity(Intent(this, MultiAssetActivity::class.java).putExtra("startTab", tab))
            }
        }
    }
    private val mainModelRefreshInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    // V5.0.6254 — rate-limit the OPEN count divergence diagnostic added in
    // V5.0.6252 to at most one iteration per minute. Original impl ran per
    // dashboard paint, iterating HostWalletTokenTracker.positions +
    // TokenLifecycleTracker.records (both O(n) over up to 38k mints) and
    // triggered an ANR storm.
    @Volatile private var lastOpenDivergenceCheckMs6254: Long = 0L
    // V5.9.1474 — hard global repaint gate. While the bot is running, the live
    // dashboard repaint is observability-only and must never exceed ~1Hz, no
    // matter how many code paths call updateUi(). Start/Stop truth + runtime bar
    // still render every call (they are cheap and gated separately below).
    @Volatile private var lastHeavyRepaintMs: Long = 0L
    @Volatile private var anrHeavyRenderShedUntilMs: Long = 0L
    @Volatile private var lastAnrHeavyRenderShedLogMs: Long = 0L
    // V5.9.1569 — runtime UI must not compete with bot-loop. Snapshot 5.0.3621
    // still showed 18.9s frame gaps with renderWatchlist/renderOpenPositions and
    // TextView highlight/layout work. While running, dashboard rows are observability
    // only; cap them harder and repaint heavy panels slower.
    private val HEAVY_REPAINT_MIN_INTERVAL_MS: Long = 2_500L
    // Row caps live here as single source of truth (was inline magic numbers).
    private val WATCHLIST_ROW_CAP: Int = 6
    private val IDLE_ROW_CAP: Int = 3
    private val OPENPOS_ROW_CAP: Int = 20
    private var lastRuntimeBarForensicMs: Long = 0L
    @Volatile private var forceNextForegroundRender: Boolean = false
    @Volatile private var mainUiActive: Boolean = false
    // V5.9.1316 — bind the start/stop listener exactly once (not per render).
    private var toggleListenerBound: Boolean = false
    private val mainInactiveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val markMainInactiveRunnable = Runnable {
        // V5.9.1164 — navigation/background is render-only. Do NOT flip
        // mainUiActive=false just because the user opened another Activity/app;
        // that flag feeds updateUi skip telemetry and was being interpreted by
        // runtime diagnostics as "UI stopped". Only final destruction/finish may
        // mark the main UI inactive.
        if (isFinishing || isDestroyed) mainUiActive = false
    }
    private val looseMainHandlers = mutableListOf<android.os.Handler>()
    private val looseMainRunnables = mutableListOf<Runnable>()

        private val green   = AateUi.GREEN
    private val red     = AateUi.RED
    private val amber   = AateUi.AMBER
    private val muted   = AateUi.TEXT_MUTED
    private val white   = AateUi.TEXT

    // V5.9.1278 — set TextView text only when it actually changes. A redundant
    // `.text =` assignment still flags the view dirty and schedules a measure/
    // layout/draw pass; on the 5s updateUi loop that is pure main-thread waste
    // and showed up as the top app frame in repeated ANR watchdog captures.
    // V5.9.1281 — skip-guard for the candle chart. updateCandleChart runs every
    // 5s; without this it rebuilds the full CandleEntry list and re-renders the
    // entire MPAndroidChart (main-thread draw) even when no new candle arrived.
    private var lastCandleChartSig: String = ""


    /** V5.0.7315 — (value of wallet-held tokens in SOL, unpriced count). */
    private fun liveHeldTokenValue7315(): Pair<Double, Int> {
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!solUsd.isFinite() || solUsd <= 0.0) return 0.0 to 0
        val now = System.currentTimeMillis()
        var sol = 0.0
        var unpriced = 0
        try {
            for (t in com.lifecyclebot.engine.HostWalletTokenTracker.snapshot()) {
                if (t.uiAmount <= 0.0 || now - t.lastSeenWalletMs > 10 * 60_000L) continue
                // V5.0.8033 — a token is valued only at a FRESH mark (5 min). The tracker's own price could be the
                // last print before a rug: USDP (-99.99% in the wallet app) was still counted at its entry price,
                // and the headline read A$158.95 against a A$66.64 wallet.
                val px = heroFreshPrice8033(t.mint, t.currentPriceUsd, now)
                if (px == null || !px.isFinite() || px <= 0.0) { unpriced++; continue }
                val v = com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(t.uiAmount * px, solUsd)
                if (v.isFinite()) sol += v else unpriced++
            }
        } catch (_: Throwable) {}
        return sol to unpriced
    }

    /** V5.0.8033 — the token's live mark if it is under 5 minutes old, else (no fresh mark) the tracker price only if it agrees. */
    private fun heroFreshPrice8033(mint: String, trackerPx: Double?, nowMs: Long): Double? {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
        val live = ts?.takeIf { it.lastPrice.isFinite() && it.lastPrice > 0.0 && nowMs - it.lastPriceUpdate in 0L..5 * 60_000L }?.lastPrice
        return live ?: if (ts == null) null else trackerPx?.takeIf { ts.lastPrice > 0.0 && it <= ts.lastPrice * 1.5 }
    }

    private fun liveHeroSubtitle7315(cashSol: Double, tokens: Pair<Double, Int>?): String {
        val tok = tokens?.first ?: 0.0
        val unpriced = tokens?.second ?: 0
        return "LIVE · CASH ${"%.4f".format(cashSol)} SOL · TOKENS ${"%.4f".format(tok)} SOL" +
            if (unpriced > 0) " (+$unpriced unpriced)" else ""
    }

    private fun compactHeroBalance(sol: Double): String {
        return try {
            val info = currency.selectedInfo
            val amount = currency.solToDisplay(sol)
            val absAmount = kotlin.math.abs(amount)
            val compact = when {
                absAmount >= 1_000_000_000.0 -> "%.2fB".format(amount / 1_000_000_000.0)
                absAmount >= 1_000_000.0     -> "%.2fM".format(amount / 1_000_000.0)
                absAmount >= 10_000.0        -> "%.1fK".format(amount / 1_000.0)
                currency.selectedCurrency == "SOL" -> "%.4f".format(amount)
                currency.selectedCurrency == "BTC" -> "%.6f".format(amount)
                currency.selectedCurrency == "ETH" -> "%.5f".format(amount)
                else -> "%,.2f".format(amount)
            }
            when (currency.selectedCurrency) {
                "SOL", "BTC", "ETH" -> "${info.symbol} $compact"
                else -> "${info.symbol}$compact"
            }
        } catch (_: Throwable) { currency.format(sol) }
    }

    private fun android.widget.TextView.setTextIfChanged(value: CharSequence) {
        // Dynamic status/position TextViews use the same fast first-frame contract.
        // EditText retains its own insertion-friendly default and selection semantics.
        if (this !is EditText && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (breakStrategy != android.text.Layout.BREAK_STRATEGY_SIMPLE)
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
            if (hyphenationFrequency != android.text.Layout.HYPHENATION_FREQUENCY_NONE)
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        }
        if (this.text?.toString() != value.toString()) this.text = value
    }

    /** V5.0.4280 — bound decision-log TextView layout work; UI-only, no executor authority. */
    private fun setDecisionLogTextBounded4280(value: String) {
        val compact = if (value.length <= DECISION_LOG_MAX_CHARS_4280) value else value.take(DECISION_LOG_MAX_CHARS_4280) + "\n… clipped for UI; full engine logs remain internal"
        val h = compact.hashCode()
        if (h == lastDecisionLogTextHash) return
        lastDecisionLogTextHash = h
        tvDecisionLog.setTextIfChanged(compact)
    }

    // V5.9.1332 — ANR STRUCTURAL FIX (not a throttle): re-applying an IDENTICAL
    // text color / tint / drawable still triggers a full TextView invalidate →
    // StaticLayout + SpanColors rebuild on the main thread. The forensic ANR
    // trace shows SpanColors.<init> (1224ms) and renderRuntimeBar (1188ms)
    // stalling every always-render tick because the runtime bar re-sets the
    // same emoji/colored text + colors ~2.5s unconditionally. Guarding on the
    // *value* eliminates the redundant relayout while still painting on every
    // real change (operator doctrine: always-render, fix at the structural
    // source, never throttle the loop).
    private var _lastTextColors: HashMap<Int, Int> = HashMap()
    private fun android.widget.TextView.setTextColorIfChanged(color: Int) {
        if (this.id == android.view.View.NO_ID) { this.setTextColor(color); return }
        val prev = _lastTextColors[this.id]
        if (prev == null || prev != color) {
            _lastTextColors[this.id] = color
            this.setTextColor(color)
        }
    }
    private var _lastBgColors: HashMap<Int, Int> = HashMap()
    private fun android.view.View.setBackgroundColorIfChanged(color: Int) {
        if (this.id == android.view.View.NO_ID) { this.setBackgroundColor(color); return }
        val prev = _lastBgColors[this.id]
        if (prev == null || prev != color) {
            _lastBgColors[this.id] = color
            this.setBackgroundColor(color)
        }
    }

    private var _lastTintColors: HashMap<Int, Int> = HashMap()
    private fun android.view.View.setBackgroundTintIfChanged(color: Int) {
        if (this.id == android.view.View.NO_ID) { this.backgroundTintList = android.content.res.ColorStateList.valueOf(color); return }
        val prev = _lastTintColors[this.id]
        if (prev == null || prev != color) {
            _lastTintColors[this.id] = color
            this.backgroundTintList = android.content.res.ColorStateList.valueOf(color)
        }
    }
    private var _lastBgRes: HashMap<Int, Int> = HashMap()
    private fun android.view.View.setBackgroundDrawableIfChanged(key: Int, drawable: android.graphics.drawable.Drawable?) {
        if (this.id == android.view.View.NO_ID) { this.background = drawable; return }
        val prev = _lastBgRes[this.id]
        if (prev == null || prev != key) {
            _lastBgRes[this.id] = key
            this.background = drawable
        }
    }

    /**
     * V5.0.8662 — 8661's actual Android ANR was the MAIN thread in
     * LineBreaker.nComputeLineBreaks -> StaticLayout -> TextView.onMeasure,
     * while the massive NestedScrollView was being measured during Splash→Main.
     * TextView defaults to HIGH_QUALITY whole-paragraph optimisation; this
     * dashboard is dense operational data, not print typesetting. Configure
     * its static labels BEFORE their first frame, without hiding content,
     * moving reads onto the UI thread or altering any trading authority.
     */
    private fun useFastDashboardTextLayout8662(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val queue = java.util.ArrayDeque<View>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view is TextView && view !is EditText) {
                if (view.breakStrategy != android.text.Layout.BREAK_STRATEGY_SIMPLE)
                    view.breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                if (view.hyphenationFrequency != android.text.Layout.HYPHENATION_FREQUENCY_NONE)
                    view.hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) queue.addLast(view.getChildAt(i))
            }
        }
    }

    // The scroll view measures every visible descendant, including hundreds below the fold.
    // Bind every control immediately but measure lower sections on successive display frames.
    private var dashboardReady9067 = false
    private var pendingScroll9067: Int? = null

    private fun stageDashboard9067() {
        val scroll = findViewById<androidx.core.widget.NestedScrollView>(R.id.mainScrollView)
        val sections = intArrayOf(R.id.dashboardNavigation9067, R.id.dashboardStats9067,
            R.id.dashboardMarkets9067, R.id.dashboardPositions9067, R.id.dashboardSettings9067)
        var next = 0
        fun afterLayout(action: () -> Unit) {
            scroll.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    scroll.viewTreeObserver.removeOnPreDrawListener(this)
                    scroll.postOnAnimation { if (!isFinishing && !isDestroyed) action() }
                    return true
                }
            })
        }
        fun reveal() {
            if (next == sections.size) {
                dashboardReady9067 = true
                pendingScroll9067?.let { scroll.scrollTo(0, it) }
                pendingScroll9067 = null
                return
            }
            findViewById<View>(sections[next++]).visibility = View.VISIBLE
            afterLayout(::reveal)
        }
        afterLayout(::reveal)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // V5.9.1244 — KILL COLD-START ANR. Forensic 5.0.3211 showed onCreate
        // blocking the main thread up to 3.8s with the stack rooted at
        // setContentView → loadXmlDrawable → LayerDrawable.inflate /
        // GradientDrawable.ensureValidRect / Path.op. activity_main carries
        // dozens of <layer-list>/<gradient> backgrounds (section_card_bg,
        // stats_pill_bg, pill_bg, logo_bg…) that all inflate synchronously on
        // the first setContentView. The theme windowBackground is also the
        // LIGHT #F5F5F7 while the app is dark #0A0A0F → a white flash + an
        // extra window-bg draw. Paint a cheap SOLID dark window background
        // FIRST so the window has an instant first frame and Android stops
        // attributing the heavy inflate to a frozen frame. This is pure
        // cold-start UI; no trading / scanner / FDG / exit path is touched.
        try {
            window.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(0xFF0A0A0F.toInt())
            )
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)
        activityCreatedAtMs = System.currentTimeMillis()
        lastNetworkSigRenderMs = activityCreatedAtMs

        // Ensure ErrorLogger is initialized (backup - App class should have done this)
        try {
            com.lifecyclebot.engine.ErrorLogger.init(applicationContext)
            com.lifecyclebot.engine.ErrorLogger.info("MainActivity", "onCreate started")
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "ErrorLogger init failed: ${e.message}")
        }

        // V5.9.1013 — first frame before warmups. Do not load SQLite, parse
        // learning blobs, fetch SOL price, or restore paper wallet before
        // setContentView(); those were visible as 10-15s black-screen stalls.

        try {
            setContentView(R.layout.activity_main)
            stageDashboard9067()
            // V5.0.8662 — before first measure, avoid many high-quality
            // paragraph layouts under a busy live engine.
            findViewById<View>(R.id.mainScrollView)?.let(::useFastDashboardTextLayout8662)
            supportActionBar?.hide()

            // Transparent status bar
            window.statusBarColor = Color.TRANSPARENT
            // V5.0.6252 — STATUS BAR GHOST FIX. Operator screenshot showed
            // phone clock "9:26" overlapping the balance text "A$8?6.97" on
            // cold-launch renders. Root cause: SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            // tells the app to draw *under* the status bar, but without a
            // WindowInsetsListener adding top-padding the balance TextView
            // renders directly beneath the clock area — producing the "9:2"
            // ghost the operator called out as suspicious. Drop the flag so
            // Android reserves the status-bar row for the system clock. The
            // status bar stays visually transparent (window.statusBarColor)
            // but the app content no longer collides with it.
            window.decorView.systemUiVisibility = 0

            vm       = ViewModelProvider(this)[BotViewModel::class.java]
            currency = try {
                com.lifecyclebot.engine.BotService.instance?.currencyManager
                    ?: com.lifecyclebot.engine.CurrencyManager(applicationContext)
            } catch (_: Exception) {
                com.lifecyclebot.engine.CurrencyManager(applicationContext)
            }
            queuePostFirstFrameWarmups("onCreate")

            // Refresh currency rates immediately
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    currency.refresh()
                    com.lifecyclebot.engine.ErrorLogger.info("MainActivity", "Currency rates refreshed")
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.error("MainActivity", "Currency refresh error: ${e.message}")
                }
            }

            bindViews()
            // V5.9.1085 — regression fix: V5.9.1074 added mainUiActive gating to
            // updateUi(), but repeatOnLifecycle(STARTED) can consume the initial
            // StateFlow value before onResume() flips mainUiActive=true. That skipped
            // the one render that binds Start/Stop and leaves MainActivity looking
            // frozen until another state emission. Mark active immediately after
            // views are bound; onPause/onStop still disable stale background posts.
            mainUiActive = true
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_ACTIVE_PRIMED", "source=onCreate_after_bindViews") } catch (_: Throwable) {}
            // V5.9.1019 — DEFER HEAVY UI SETUP PAST FIRST FRAME.
            // Operator V5.9.1018 ANR snapshot showed 4× MainActivity.onCreate
            // hits totalling ~2.5s, plus 1321ms inside setupChartControls'
            // setOnClickListener chain (ImeFocusController init), plus a
            // 2154ms Cleaner.create on the chart Matrix during setupChart.
            // The chart + click listeners are not needed BEFORE the first
            // frame paints — the user can't tap an invisible UI. Posting
            // them through decorView yields to one vsync (~16ms) so the
            // initial layout draws, then the heavy work runs while the
            // user is still looking at the splash → main transition.
            //
            // bindViews() stays sync because subsequent code (vm.ui.collect,
            // renderReadiness, etc.) reads `chart` / button fields. The
            // expensive parts are inside setupChart (Matrix/Paint init) and
            // setupChartControls (setOnClickListener chains). setupSettings
            // also has heavy SharedPreferences reads in some branches.
            // V5.9.1569 — don't run every deferred setup in one post-frame chunk.
            // 5.0.3621 still attributes 95 ANR samples to onCreate; spread chart,
            // settings, help links, and quick-action listener wiring across frames.
            window.decorView.postDelayed({
                try { setupChartControls() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupChartControls failed: ${e.message}")
                }
            }, 64L)
            window.decorView.postDelayed({
                try { setupChart() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupChart failed: ${e.message}")
                }
            }, 160L)
            window.decorView.postDelayed({
                try { setupSettings() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupSettings failed: ${e.message}")
                }
            }, 320L)
            window.decorView.postDelayed({
                try { setupApiKeyHelpLinks() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupApiKeyHelpLinks failed: ${e.message}")
                }
            }, 480L)
            window.decorView.postDelayed({
                // V5.9.1327 — defer the quick-action button wiring past first frame.
                try { setupQuickActionButtons() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupQuickActionButtons failed: ${e.message}")
                }
            }, 640L)
            // V5.9.1071 — defer permission/battery checks past first frame.
            // Snapshot showed requestNotifPermission blocking Main for 2730ms in
            // Binder/PermissionManager during activity transition. These checks are
            // not required before render; defer to avoid starving BotService/UI handoff.
            window.decorView.postDelayed({
                try { requestNotifPermission() } catch (_: Throwable) {}
            }, 1_500L)

            // V5.9.713 — AUTO-RESTART on cold-open after process kill.
            // When Android kills the process (OEM battery saver, Doze, OOM) and
            // the user re-authenticates via SecurityActivity + Splash, MainActivity
            // is cold-created. The bot may not be running yet even though
            // SecurityActivity already kicked ACTION_START, because BotService
            // can take a few seconds to become running=true. We schedule a short
            // delayed check: if the user had the bot running before the kill
            // AND they haven't manually stopped it AND the bot still isn't up
            // after 4 seconds, we press START BOT on their behalf.
            lifecycleScope.launch {
                try {
                    val rp = getSharedPreferences(
                        com.lifecyclebot.engine.BotService.RUNTIME_PREFS,
                        android.content.Context.MODE_PRIVATE
                    )
                    val wasRunning = rp.getBoolean(com.lifecyclebot.engine.BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
                    val manualStop = rp.getBoolean(com.lifecyclebot.engine.BotService.KEY_MANUAL_STOP_REQUESTED, false)
                    if (wasRunning && !manualStop) {
                        // Grace period: give SecurityActivity's pre-kick time to take effect
                        kotlinx.coroutines.delay(4_000)
                        val isRunning = com.lifecyclebot.engine.BotService.isRuntimeActive()
                        if (!isRunning) {
                            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity",
                                "V5.9.713: bot still stopped 4s after cold-open (wasRunning=true, manualStop=false) — auto-restarting")
                            vm.startBot()
                        } else {
                            com.lifecyclebot.engine.ErrorLogger.info("MainActivity",
                                "V5.9.713: cold-open check — bot already running, no action needed")
                        }
                    }
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity",
                        "V5.9.713: auto-restart check failed: ${'$'}{e.message}")
                }
            }

            // V5.0.3878 — floating diagnostic overlays removed.
            // The previous Universe / Learning / Live Forensics TextViews were
            // injected into decorView and floated over the Live Readiness card,
            // visually breaking the premium 3876/3877 restyle. Those actions now
            // live in Mission Control as normal XML navigation tiles:
            // btnQuickUniverse, btnQuickPhase, btnQuickLearning, btnQuickForensics.
            // Do not re-add decorView overlay buttons here.
            // V5.0.3919 — defer setupOperatorDiagnosticTiles + first-time disclaimer
            // past first frame. Forensic dumps showed 2600ms+ frame gaps and 4.4%
            // uptime stalls inside onCreate; the diagnostic tiles run ~8 findViewById
            // calls plus a Handler+Runnable wiring, and the disclaimer AlertDialog
            // inflate adds another sync chunk. Neither is needed before the first
            // paint — push both behind postDelayed alongside the chart/settings/
            // quick-action wiring so onCreate's main-thread budget stops blowing up.
            window.decorView.postDelayed({
                try { setupOperatorDiagnosticTiles() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred setupOperatorDiagnosticTiles failed: ${e.message}")
                }
                try { showFirstTimeDisclaimer() } catch (e: Throwable) {
                    com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "deferred showFirstTimeDisclaimer failed: ${e.message}")
                }
            }, 220L)

            // ════════════════════════════════════════════════════════════════════════════
            // V3.2: Initialize all 21 AI layers via AIStartupCoordinator
            // This ensures all AI modules are loaded and ready before trading starts
            // ════════════════════════════════════════════════════════════════════════════
            lifecycleScope.launch {
                try {
                    if (com.lifecyclebot.engine.BotService.isRuntimeActive()) {
                        // V5.9.1111 — MainActivity must be render-only while the
                        // trading runtime is active. The 1108/1109 logs showed
                        // onCreate racing live bot execution, followed by learning
                        // init/import churn. Do not let an Activity recreation
                        // mutate AI/runtime state mid-session.
                        try {
                            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                                "MAIN_UI_RUNTIME_RENDER_ONLY",
                                "stage=ai_startup skipped=true reason=runtime_active"
                            )
                        } catch (_: Throwable) {}
                        com.lifecyclebot.engine.ErrorLogger.info(
                            "MainActivity",
                            "AIStartupCoordinator skipped — runtime active; UI render-only"
                        )
                        return@launch
                    }
                    val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        com.lifecyclebot.v3.core.AIStartupCoordinator.initialize(this)
                    }
                    if (result.success) {
                        com.lifecyclebot.engine.ErrorLogger.info("MainActivity",
                            "AI System initialized: ${result.readyLayers} ready, " +
                            "${result.degradedLayers} degraded, ${result.failedLayers} failed")
                    } else {
                        com.lifecyclebot.engine.ErrorLogger.error("MainActivity",
                            "AI System FAILED: ${result.message}")
                        Toast.makeText(this@MainActivity,
                            "WARN Some AI layers failed to initialize", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.error("MainActivity",
                        "AIStartupCoordinator error: ${e.message}")
                }
            }

            // V5.9.731 — UI THROTTLE.
            // Operator dump showed 86.8% main-thread stall with
            // renderOpenPositions / buildTokenCard / renderWatchlist as the
            // top blockers — each emission of vm.ui fires a synchronous
            // re-render of every position card and watchlist row, and the
            // ViewModel was emitting faster than the UI could paint.
            // Coalesce emissions with a 500ms throttle so we render at most
            // 2 frames per second, which is still 2x the operator's "ticks
            // every second" requirement and gives the main thread room to
            // breathe. StateFlow is already conflated by construction
            // (Kotlin actually errors on .conflate() over StateFlow), so the
            // throttle is just a post-render delay — the next state we see
            // after the delay will be the most recent one, never a queued
            // backlog. That's exactly the behaviour we want.
            lifecycleScope.launch {
                // V5.9.1067 — wrap in repeatOnLifecycle(STARTED) to prevent
                // double-emission during Activity recreation. Triage RCA
                // (V5.9.1065 snapshot: 28 ANR samples on MainActivity.onCreate,
                // stall=6.3%, max gap=12.9s) showed: when the user opened
                // PipelineHealthActivity and returned, the OLD vm.ui.collect
                // coroutine was still alive and emitting updateUi() while the
                // NEW Activity's onCreate launched a SECOND collector. Two
                // concurrent updateUi() flows hammered renderTreasuryPositions
                // (ICU/Locale/Bidi clone) until the main thread froze.
                // repeatOnLifecycle cancels the collector at STOPPED, restarts
                // at STARTED — only one collector ever alive.
                repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                    // V5.0.8864 — the first render waits for the lifecycle transaction to end. A StateFlow hands its
                    // current value to a new collector at once, and this block starts inside the activity's ON_START
                    // dispatch: on 5.0.8863 the whole dashboard render ran inside Activity.performStart (the freeze's
                    // stack), before the looper could return to the window's input channel, so the splash's focus hand-
                    // over was not acknowledged until the render finished. yield() posts the rest of this block to the
                    // main looper: start and resume complete, input is read, then the dashboard renders (V5.9.1199 took
                    // the render out of onResume for the same reason).
                    kotlinx.coroutines.yield()
                    vm.ui.collect { state ->
                        updateUi(state)
                        // V5.9.1229 — runtime paint must never compete with the
                        // trading loop. When active, dashboard refresh is observability
                        // only; Start/Stop truth is still updated inside updateUi.
                        val runtimeActive = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
                        kotlinx.coroutines.delay(if (runtimeActive) 5_000L else 2_500L)
                    }
                }
            }

            com.lifecyclebot.engine.ErrorLogger.info("MainActivity", "onCreate completed successfully")
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.crash("MainActivity", "onCreate CRASH: ${e.message}", e)
            throw e  // Re-throw to let the global handler catch it too
        }
    }

    /**
     * V5.0.7007 §COME_BACK_TO_WHERE_I_WAS.
     *
     * Operator: "it automatically resumes to the users screen and text size
     * while maintaining proper structure."
     *
     * MainActivity is a 6,740-line single scroll surface with three trader
     * tabs, so "where I was" is two numbers: which tab, and how far down. The
     * activity is paused every time the operator opens Pipeline, Wallet, Lab
     * or any other screen, and on the way back it reset to MEME at scroll 0 —
     * which on a screen this tall means hunting for your place several times a
     * minute.
     *
     * Deliberately SharedPreferences and not savedInstanceState: the operator
     * comes back after the process has been killed in the background (this app
     * holds a foreground service and gets reaped often), and a Bundle does not
     * survive that. V5.9.1484 also removed view-tree state saving here on
     * purpose to kill an ANR class, so a Bundle round-trip is not available
     * anyway.
     *
     * Scroll is restored with post() so it runs after the first layout pass —
     * setting scrollY before children are measured silently does nothing.
     */
    private val uiSessionPrefs7007 by lazy {
        getSharedPreferences("aate_ui_session_7007", MODE_PRIVATE)
    }

    /**
     * V5.0.7007 — dp, not raw pixels.
     *
     * Views built in Kotlin take PIXELS, while everything authored in XML and
     * every textSize in this file takes dp/sp. Mixing the two is why the
     * open-position rows looked right on one device and wrong on the next, and
     * why raising the system font size pulled the row apart: the type scaled
     * and the boxes did not.
     */
    private fun dp7007(v: Int): Int =
        (v * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /**
     * V5.0.7011 §THE_HERO_HAD_NO_SHAPE — feed the restructured command card.
     *
     * The render's hero answers three questions at a glance: how much (the
     * figure), which way (the curve), how well (the ring and the rail). The app
     * only ever answered the first, so an account that had drifted 4% and one
     * that had run 400% looked identical until the operator opened the journal.
     *
     * Everything here is a projection of state the dashboard already holds —
     * the canonical equity snapshot, the lane funnel, the analytics window. No
     * new fetch, no new authority, and nothing here can affect a trade.
     *
     * Kept cheap deliberately: the equity trail is a bounded 64-point ring,
     * appended only when the value actually moves, and each view no-ops on an
     * unchanged input, so the 1Hz render loop cannot thrash an animation.
     */
    private val equityTrail7011 = ArrayDeque<Float>(64)
    private var lastTrailValue7011 = 0.0

    /**
     * V5.0.7012 — lane occupancy, published by the one function that holds it.
     *
     * renderOpenPositions is handed the canonical open-position list; the hero
     * render is not. Rather than give the hero a second way to reach positions
     * (which is how two surfaces start disagreeing), the list's owner writes
     * the count here and the hero reads it. Empty until the first position
     * render, which is correct: the strip then draws nothing rather than
     * claiming zero lanes are active.
     */
    @Volatile private var laneCounts7011: Map<String, Int> = emptyMap()

    private fun renderHeroShape7011(equitySol: Double) {
        try {
            if (equitySol.isFinite() && equitySol > 0.0 &&
                kotlin.math.abs(equitySol - lastTrailValue7011) > 1e-9
            ) {
                lastTrailValue7011 = equitySol
                equityTrail7011.addLast(equitySol.toFloat())
                while (equityTrail7011.size > 64) equityTrail7011.removeFirst()
            }

            findViewById<SparklineView7009>(R.id.heroEquitySpark)?.let { spark ->
                if (equityTrail7011.size >= 3) {
                    val arr = equityTrail7011.toFloatArray()
                    val up = arr.last() >= arr.first()
                    spark.lineColor = if (up) 0xFF34D399.toInt() else 0xFFFB5E6D.toInt()
                    spark.fillColor = if (up) 0xFF22D3EE.toInt() else 0xFFFB5E6D.toInt()
                    spark.showHead = true
                    // V5.0.7025 — the render's curve is not one flat colour: it
                    // runs violet -> cyan -> green left to right, over three
                    // faint gridlines. Only on the way up; a losing curve stays
                    // a single red trace, because dressing a drawdown in the
                    // winning palette is the sort of flattery 7013 removed from
                    // the ring.
                    spark.showGrid = true
                    spark.strokeGradient = if (up) {
                        intArrayOf(0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), 0xFF34D399.toInt())
                    } else IntArray(0)
                    spark.setSeries(arr, animate = true)
                }
            }

            // Win rate and realised PnL come from the journal's own lifetime
            // snapshot — the same authority the analytics block reports — so the
            // rail can never disagree with the Journal screen.
            val life7011 = try { com.lifecyclebot.engine.TradeHistoryStore.getLifetimeStats() } catch (_: Throwable) { null }
            val wr7011 = life7011?.winRate ?: -1.0
            val decisive7011 = (life7011?.totalWins ?: 0) + (life7011?.totalLosses ?: 0)
            // The render's fourth slot is profit factor, but LifetimeSnapshot
            // does not carry gross loss, so PF cannot be computed here — and a
            // derived stand-in would be exactly the "optimistic default that
            // does not tie to StrategyTruthLedger" V5.0.6078 banned. The slot
            // shows realised PnL instead: same question (is this working), an
            // authority that actually exists, and the number the operator would
            // check next anyway.
            //
            // V5.0.7045 §5 — but it must be the ACCOUNT'S realized, not the
            // trade store's. This chip read TradeHistoryStore lifetime realized
            // while the "ACCOUNT REALIZED" line four dp above it read the
            // account snapshot, and the operator's 7040 screenshot caught them
            // disagreeing on one screen: +423.88 in the chip, +$465.58 on the
            // line. Two independent reconstructions of one quantity is one more
            // than the number that can be right. The chip now consumes the
            // identical snapshot field, and blanks when the account cannot be
            // rendered rather than substituting the trade-store figure.
            val realized7011 = try {
                val acct7045 = com.lifecyclebot.engine.truth.HeroAccountSnapshot7045.read("HERO_RAIL")
                if (acct7045.renderable) acct7045.realizedSol else Double.NaN
            } catch (_: Throwable) { Double.NaN }

            findViewById<RingGaugeView7010>(R.id.heroHealthRing)?.let { ring ->
                // V5.0.7013 §THE_RING_AND_THE_RAIL_DISAGREED.
                //
                // My 7011 binding set the ring to (winRate / 20), the fraction
                // of the doctrine floor reached, and captioned it "WR". The
                // device shows what that produces: RingGaugeView prints
                // (value * 100) as its figure, so a 24% win rate clamped to 1.0
                // and the card read
                //
                //     [ 100 ]            WR
                //       WR               24%
                //
                // — two different answers to the same question, side by side,
                // with the wrong one drawn larger and in green. That is the
                // exact defect class this session exists to remove: a surface
                // that reports something other than what it measures.
                //
                // The gauge now IS the win rate. Arc and figure are the same
                // number as the rail, so they cannot drift. Only the COLOUR
                // still reads against the 20% doctrine floor, because for a
                // strategy whose edge is runner capture a low win rate is not
                // automatically a failure — but the figure must be the truth.
                // V5.0.7027 — the render spins ONE ring, the hero's. 7025 made
                // `orbiting` default to true, which put every gauge in the app
                // into a permanent repaint; the default is now false and the
                // hero opts in here, which is the only place the render asks
                // for it.
                ring.orbiting = true
                if (decisive7011 > 0 && wr7011 >= 0.0) {
                    ring.ringColor = when {
                        wr7011 >= 20.0 -> 0xFF34D399.toInt()
                        wr7011 >= 12.0 -> 0xFFFBBF24.toInt()
                        else -> 0xFFFB5E6D.toInt()
                    }
                    ring.caption = "WIN %"
                    ring.setValue((wr7011 / 100.0).toFloat())
                }
            }

            // The rail's third cell no longer repeats the ring. For a
            // runner-capture strategy the number that makes a low win rate
            // survivable is the size of the wins, so the cell carries average
            // win — the other half of expectancy, from the same snapshot.
            if ((life7011?.totalWins ?: 0) > 0) {
                val avgWin7013 = life7011?.avgWinPct ?: Double.NaN
                if (avgWin7013.isFinite()) {
                    findViewById<TextView>(R.id.tvHeroWr)?.apply {
                        setTextIfChanged(String.format("%+.0f%%", avgWin7013))
                        setTextColor(if (avgWin7013 >= 0.0) 0xFF34D399.toInt() else 0xFFFB5E6D.toInt())
                    }
                }
            }
            if (realized7011.isFinite()) {
                findViewById<TextView>(R.id.tvHeroPf)?.apply {
                    setTextIfChanged(String.format("%+.2f", realized7011))
                    setTextColor(if (realized7011 >= 0.0) 0xFF34D399.toInt() else 0xFFFB5E6D.toInt())
                }
            }

            // V5.0.7025 §WHAT_THE_ENGINE_JUST_DID.
            //
            // The render's Main carries a rotating signal card between the lane
            // strip and the nav deck — the only element on the home screen that
            // reports ACTIONS rather than holdings. The shipped screen had no
            // equivalent; the nearest thing was one static line above the
            // button.
            //
            // Bound to the journal's own recent closes, so it cannot narrate an
            // event that did not happen. Trade has no symbol field, so the mint
            // prefix identifies the token — the same shorthand the execution
            // rows already use. Given nothing to say it is handed an empty set
            // and blanks itself, because a card that shines over no content
            // claims the bot is working when it may not be.
            try {
                val tickerView7025 = findViewById<SignalTickerView7025>(R.id.heroSignalTicker)
                if (tickerView7025 != null) {
                    val recent7025 = try {
                        com.lifecyclebot.engine.TradeHistoryStore
                            .getRecentValidClosedTrades(limit = 6)
                            .sortedByDescending { it.ts }
                            .take(4)
                    } catch (_: Throwable) { emptyList() }

                    if (recent7025.isEmpty()) {
                        tickerView7025.setSignals(emptyArray(), emptyArray(), IntArray(0))
                    } else {
                        val msgs7025 = Array(recent7025.size) { i ->
                            val t = recent7025[i]
                            val who = t.tradingMode.ifBlank { "TRADE" }
                            val what = t.mint.take(6).ifBlank { "—" }
                            val why = t.reason.substringBefore('_').take(14)
                            if (why.isBlank()) "$who · $what" else "$who · $what $why"
                        }
                        val vals7025 = Array(recent7025.size) { i ->
                            "%+.1f%%".format(recent7025[i].pnlPct)
                        }
                        val cols7025 = IntArray(recent7025.size) { i ->
                            if (recent7025[i].pnlSol >= 0.0) 0xFF34D399.toInt() else 0xFFFB5E6D.toInt()
                        }
                        tickerView7025.setSignals(msgs7025, vals7025, cols7025)
                    }
                }
            } catch (_: Throwable) {}

            // Lane pressure: open-position weight per lane, normalised to the
            // busiest lane so the strip shows relative load rather than raw counts.
            // V5.0.7012 — read the snapshot renderOpenPositions publishes.
            //
            // My 7011 draft reached for `status.tokens` here. MainActivity does
            // not own `status` — it RECEIVES the position list as a parameter —
            // so that did not compile, and neither did the TradeHistoryStore
            // call beside it, which is not imported in this file. Both were
            // assumptions I never checked; see the 7012 note on laneCounts7011.
            val byLane7011 = laneCounts7011

            findViewById<LaneBarsView7009>(R.id.heroLaneBars)?.let { bars ->
                if (byLane7011.isNotEmpty()) {
                    val top = byLane7011.entries.sortedByDescending { it.value }.take(9)
                    val max = (top.firstOrNull()?.value ?: 1).coerceAtLeast(1)
                    val palette = intArrayOf(
                        0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), 0xFFF0409C.toInt(),
                        0xFFFBBF24.toInt(), 0xFF34D399.toInt(),
                    )
                    // V5.0.7025 — label each bar. The render tags every lane
                    // (QLTY / BLUE / MOON / SHIT / SNPR …) and without the tag
                    // the strip says something is busy but not WHICH, which is
                    // the only half you can act on. Four characters is what
                    // fits at this width; taken from the lane's own name so a
                    // new lane needs no table here.
                    bars.setTags(Array(top.size) { i -> top[i].key.take(4).uppercase() })
                    bars.setBars(
                        FloatArray(top.size) { i -> top[i].value.toFloat() / max },
                        palette,
                        animate = true,
                    )
                    findViewById<TextView>(R.id.tvLanePressureNote)
                        ?.setTextIfChanged("${byLane7011.values.sum()} OPEN · ${byLane7011.size} LANES")
                }
            }
        } catch (_: Throwable) { /* presentation only — never break the render loop */ }
    }

    private fun saveUiSession7007() {
        try {
            val scroll = pendingScroll9067 ?: try { findViewById<androidx.core.widget.NestedScrollView>(R.id.mainScrollView)?.scrollY ?: 0 } catch (_: Throwable) { 0 }
            uiSessionPrefs7007.edit()
                .putString("tab", currentReadinessTab)
                .putInt("scrollY", scroll)
                .putLong("at", System.currentTimeMillis())
                .apply()
        } catch (_: Throwable) { /* never let a UI convenience break onPause */ }
    }

    private fun restoreUiSession7007() {
        try {
            // A resume hours later should land on a fresh screen, not a stale
            // scroll position into positions that have since closed.
            val age = System.currentTimeMillis() - uiSessionPrefs7007.getLong("at", 0L)
            if (age > 6L * 60L * 60L * 1000L) return

            val tab = uiSessionPrefs7007.getString("tab", null)
            if (!tab.isNullOrBlank() && tab != currentReadinessTab) {
                try { selectReadinessTab(tab) } catch (_: Throwable) {}
            }
            val y = uiSessionPrefs7007.getInt("scrollY", 0)
            if (y > 0) {
                val sv = try { findViewById<androidx.core.widget.NestedScrollView>(R.id.mainScrollView) } catch (_: Throwable) { null }
                if (dashboardReady9067) sv?.post { sv.scrollTo(0, y) } else pendingScroll9067 = y
            }
        } catch (_: Throwable) {}
    }

    override fun onPause() {
        saveUiSession7007()
        try { mainInactiveHandler.removeCallbacks(markMainInactiveRunnable) } catch (_: Throwable) {}
        // V5.9.1164 — do not deactivate UI/runtime truth on ordinary navigation.
        // repeatOnLifecycle already pauses the render collector when Main is not
        // STARTED; the bot runtime and dashboard state must remain logically on.
        if (isFinishing || isDestroyed) mainInactiveHandler.postDelayed(markMainInactiveRunnable, 2_000L)
        try { pipelineTileHandler.removeCallbacks(pipelineTileRefresh) } catch (_: Throwable) {}
        try { looseMainHandlers.zip(looseMainRunnables).forEach { (h, r) -> h.removeCallbacks(r) } } catch (_: Throwable) {}
        // V5.9.1016 — NEVER autosave settings during in-app navigation.
        // Opening PipelineHealthActivity pauses MainActivity; autosave was writing
        // transient/stale settings and previously could restart/stop the bot. Settings
        // are now saved only by explicit Apply/Save actions.
        super.onPause()
    }

    private fun rescueStrandedRuntimeIfNeeded(reason: String) {
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val manualStop = try {
                    getSharedPreferences(com.lifecyclebot.engine.BotService.RUNTIME_PREFS, Context.MODE_PRIVATE)
                        .getBoolean(com.lifecyclebot.engine.BotService.KEY_MANUAL_STOP_REQUESTED, false)
                } catch (_: Throwable) { false }
                if (manualStop) return@launch

                val runtimeActive = com.lifecyclebot.engine.BotService.isRuntimeActive()
                if (runtimeActive) return@launch

                val openCount = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { 0 }
                val lifecycleOpen = try { com.lifecyclebot.engine.TokenLifecycleTracker.openCount() } catch (_: Throwable) { 0 }
                val uiOpen = try { vm.ui.value.openPositions.size } catch (_: Throwable) { 0 }
                val cashGenOpen = try {
                    com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(true).size +
                        com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(false).size
                } catch (_: Throwable) { 0 }
                val held = maxOf(openCount, lifecycleOpen, uiOpen, cashGenOpen)
                if (held <= 0) return@launch

                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "UI_STRANDED_POSITION_RESCUE",
                        "reason=$reason held=$held host=$openCount lifecycle=$lifecycleOpen ui=$uiOpen cashgen=$cashGenOpen runtimeActive=false manualStop=false"
                    )
                } catch (_: Throwable) {}
                try {
                    com.lifecyclebot.engine.ErrorLogger.warn(
                        "MainActivity",
                        "UI_STRANDED_POSITION_RESCUE: held=$held but runtime inactive; issuing ACTION_START ($reason)"
                    )
                } catch (_: Throwable) {}

                val intent = Intent(applicationContext, com.lifecyclebot.engine.BotService::class.java).apply {
                    action = com.lifecyclebot.engine.BotService.ACTION_START
                    putExtra(com.lifecyclebot.engine.BotService.EXTRA_USER_REQUESTED, false)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) applicationContext.startForegroundService(intent)
                else applicationContext.startService(intent)
            } catch (t: Throwable) {
                try { com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "stranded runtime rescue failed: ${t.message}") } catch (_: Throwable) {}
            }
        }
    }

    // V5.0.6300 — screen-off broadcast receiver. When the phone screen turns
    // off (user pressing power button), Android does NOT always fire onStop
    // immediately — activity can stay in RESUMED state with the screen dark
    // for many seconds while frames continue to be scheduled. Belt-and-
    // suspenders: gate mainUiActive by screen state too so nothing paints
    // to a screen the operator cannot see. onScreenOn re-primes rendering.
    private val screenStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
            val act = intent?.action ?: return
            when (act) {
                android.content.Intent.ACTION_SCREEN_OFF -> {
                    mainUiActive = false
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_SCREEN_OFF_INACTIVATED_6300", "action=SCREEN_OFF") } catch (_: Throwable) {}
                    try { pipelineTileHandler.removeCallbacks(pipelineTileRefresh) } catch (_: Throwable) {}
                    try { looseMainHandlers.zip(looseMainRunnables).forEach { (h, r) -> h.removeCallbacks(r) } } catch (_: Throwable) {}
                }
                android.content.Intent.ACTION_SCREEN_ON -> {
                    // Screen came back on, but only re-enable if the Activity is
                    // actually STARTED (visible to user). If user unlocked into a
                    // different app, onStart wasn't called, so leave inactive.
                    if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                        mainUiActive = true
                        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_SCREEN_ON_REACTIVATED_6300", "action=SCREEN_ON") } catch (_: Throwable) {}
                    }
                }
            }
        }
    }
    private var screenReceiverRegistered = false

    override fun onResume() {
        super.onResume()
        try { mainInactiveHandler.removeCallbacks(markMainInactiveRunnable) } catch (_: Throwable) {}
        mainUiActive = true
        restoreUiSession7007()
        // V5.0.6300 — register screen-off/on receiver (idempotent).
        if (!screenReceiverRegistered) {
            try {
                val filter = android.content.IntentFilter().apply {
                    addAction(android.content.Intent.ACTION_SCREEN_OFF)
                    addAction(android.content.Intent.ACTION_SCREEN_ON)
                }
                registerReceiver(screenStateReceiver, filter)
                screenReceiverRegistered = true
            } catch (_: Throwable) {}
        }
        // V5.9.1085 — force one foreground render from the latest UiState.
        // StateFlow does not guarantee a new emission just because Activity resumed;
        // after V5.9.1074's mainUiActive guard, returning from another Activity could
        // leave the main screen inert/stale until the bot emitted a new state.
        try {
            forceNextForegroundRender = true
            vm.forceRefresh()
            // V5.9.1199 — do not synchronously run full updateUi() inside
            // onResume/onCreate transition. 3164 ANR samples repeatedly pinned
            // MainActivity.onCreate/onResume and renderOpenPositions. Let the
            // runtime bar paint through the normal collector, then do one deferred
            // repaint after the first frame. This keeps UI truth without blocking
            // the Activity lifecycle path.
            window.decorView.postDelayed({
                try {
                    forceNextForegroundRender = true
                    updateUi(vm.ui.value)
                    com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_FOREGROUND_REPAINT_REFRESHED", "source=onResume_deferred_only")
                } catch (_: Throwable) {}
            }, 750L)
            com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_FOREGROUND_REPAINT", "source=onResume_deferred")
        } catch (t: Throwable) {
            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "foreground repaint failed: ${t.message}")
        }
        rescueStrandedRuntimeIfNeeded("onResume")
        // Refresh currency rates and wallet balance when returning to activity
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                currency.refresh()
                com.lifecyclebot.engine.WalletManager.getInstance(applicationContext).refreshBalance()
            } catch (e: Exception) {
                com.lifecyclebot.engine.ErrorLogger.error("MainActivity", "onResume refresh error: ${e.message}")
            }
        }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            hydratePaperWalletForColdOpen("onResume")
        }
        // Update currency selector text (user may have changed currency)
        updateCurrencySelectorText()
        // V5.9.666 — start Pipeline tile badge refresher (every 3s).
        try { pipelineTileHandler.post(pipelineTileRefresh) } catch (_: Throwable) {}
        // V5.9.675 — show / hide the battery-optimisation banner depending
        // on current whitelist state. Cheap PowerManager check + at most
        // one TextView attach. See refreshBatteryOptBanner() below for the
        // root-cause explainer.
        try { refreshBatteryOptBanner() } catch (e: Throwable) {
            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "batteryOptBanner refresh err: ${e.message}")
        }
    }

    // ── V5.9.675 — BATTERY OPTIMISATION BANNER ───────────────────────
    //
    // Operator's 7h Pipeline Health dump showed BOT_LOOP_TICK = 4 across
    // 25,891s of uptime — the bot loop was hibernating under Doze whenever
    // the screen was off, then ripping through +2,717 scan callbacks the
    // instant the screen woke. PARTIAL_WAKE_LOCK is ignored by Doze for
    // non-priv apps; the only fix is the user adding the app to the
    // battery-optimisation whitelist. This banner makes that one tap.
    private fun refreshBatteryOptBanner() {
        val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
        val whitelisted = try {
            pm.isIgnoringBatteryOptimizations(packageName)
        } catch (_: Throwable) { true } // fail-open: don't pester if check fails
        val existing = findViewById<android.widget.TextView>(BATTERY_OPT_BANNER_VIEW_ID)
        if (whitelisted) {
            if (existing != null) (existing.parent as? android.view.ViewGroup)?.removeView(existing)
            return
        }
        if (existing != null) return // already attached
        // Anchor: the outer LinearLayout that is the direct child of the
        // NestedScrollView (above topBarContainer). Locate it via topBar.
        val topBar = findViewById<android.view.View>(R.id.topBarContainer) ?: return
        val outer = topBar.parent as? android.widget.LinearLayout ?: return
        val tv = android.widget.TextView(this).apply {
            id = BATTERY_OPT_BANNER_VIEW_ID
            text = "WARN Battery optimisation is ON — bot will freeze when screen turns off. Tap to fix."
            setTextColor(0xFF0A0A0F.toInt())
            setBackgroundColor(AateUi.AMBER)
            setPadding(40, 28, 40, 28)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                try {
                    @android.annotation.SuppressLint("BatteryLife")
                    val intent = android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    ).setData(android.net.Uri.parse("package:$packageName"))
                    startActivity(intent)
                } catch (_: Throwable) {
                    try {
                        startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    } catch (_: Throwable) {}
                }
            }
        }
        val lp = android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        )
        outer.addView(tv, 0, lp)
    }

    companion object {
        private const val BATTERY_OPT_BANNER_VIEW_ID = 0x7F990001
        private const val MAX_LEARNING_BACKUP_BYTES_6637C = 96L * 1024L * 1024L

        // V5.9.1265 — ANR KILL: drawable XML-inflation cache.
        // Build 3231 ANR forensics: renderMemeReadiness + token-card renders
        // called ContextCompat.getDrawable / setBackgroundResource 37× per
        // updateUi emit, each one parsing R.drawable.* XML off the AssetManager
        // ON THE MAIN THREAD (stack: loadXmlDrawable → LayerDrawable.inflate).
        // At ~5s cycle cadence this produced 6-8s main-thread freezes (stall
        // 5.6% of uptime, maxFrameGap 6814ms) that choked the bot loop.
        // FIX: inflate each drawable resource ONCE, cache the ConstantState,
        // and hand out cheap newDrawable() copies forever after. Same pixels,
        // zero re-parse. Process-static so it survives Activity recreation
        // (the ANR log showed repeated onCreate inflations). Fail-open: any
        // miss falls back to the normal loader.
        private val drawableStateCache =
            java.util.concurrent.ConcurrentHashMap<Int, android.graphics.drawable.Drawable.ConstantState>()

        fun cachedDrawable(ctx: android.content.Context, resId: Int): android.graphics.drawable.Drawable? {
            return try {
                drawableStateCache[resId]?.newDrawable(ctx.resources)?.mutate()
                    ?: androidx.core.content.ContextCompat.getDrawable(ctx, resId)?.also { d ->
                        d.constantState?.let { drawableStateCache[resId] = it }
                    }
            } catch (_: Throwable) {
                try { androidx.core.content.ContextCompat.getDrawable(ctx, resId) } catch (_: Throwable) { null }
            }
        }
    }

    // V5.9.1265 — cached background setter; replaces the per-render
    // setBackgroundResource()/getDrawable() XML re-parse on the UI hot path.
    private fun android.view.View.setCachedBackground(resId: Int) {
        try { this.background = cachedDrawable(this@MainActivity, resId) } catch (_: Throwable) {
            try { this.setBackgroundResource(resId) } catch (_: Throwable) {}
        }
    }

    // V5.9.1500 — ANR: Coil re-inflated the ic_token_placeholder VECTOR from XML
    // on every image load (placeholder + error), surfacing as repeated
    // loadColorStateList / XmlBlock.newParser main-thread work in the watchdog
    // traces (renderMoonshotPositions ~779ms). cachedDrawable() returns a fresh
    // newDrawable() from a cached constantState — inflated ONCE, mutated per call
    // (safe for Coil crossfade) — so the XML parse happens a single time total.
    private fun tokenPlaceholderDrawable(): android.graphics.drawable.Drawable? =
        cachedDrawable(this@MainActivity, R.drawable.ic_token_placeholder)

    // V5.9.666 — Pipeline tile badge live updater. Reads
    // PipelineHealthCollector counters and updates the small stat
    // line on the row-2 Pipeline tile (e.g. "ANR 0" when healthy,
    // "ANR 12" amber, "ANR 47" red). Cheap; does not block UI.
    private val pipelineTileHandler = android.os.Handler(android.os.Looper.getMainLooper())
    // V5.9.1046 — operator V5.9.1045 ANR dump showed
    // pipelineTileRefresh hitting 503ms on Main because
    // PipelineHealthCollector.snapshot() walks 12+ ConcurrentHashMaps
    // and was being called inline on the UI thread every 5s. Moved to
    // a dedicated background thread; only the final string post stays
    // on Main.
    private val pipelineTileBgExecutor: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "PipelineTileSnapshot").apply { isDaemon = true }
        }
    }
    private val pipelineTileRefresh = object : Runnable {
        override fun run() {
            if (!mainUiActive || isFinishing || isDestroyed) return
            try {
                pipelineTileBgExecutor.execute {
                    if (!mainUiActive || isFinishing || isDestroyed) return@execute
                    val text: String
                    val color: Int
                    try {
                        // V5.0.8144 — two point reads, not a full snapshot (every map + both rings copied every 5s).
                        val anr = com.lifecyclebot.engine.PipelineHealthCollector.anrHintCountNow()
                        val exec = com.lifecyclebot.engine.PipelineHealthCollector.phaseCountNow8144("EXEC")
                        text = "ANR $anr · EXEC $exec"
                        color = when {
                            anr == 0  -> AateUi.GREEN
                            anr < 5   -> AateUi.AMBER
                            else      -> AateUi.RED
                        }
                    } catch (_: Throwable) {
                        return@execute
                    }
                    pipelineTileHandler.post {
                        if (!mainUiActive || isFinishing || isDestroyed) return@post
                        try {
                            val tv = findViewById<android.widget.TextView>(R.id.tvPipelineTileStats)
                            if (tv != null) {
                                tv.text = text
                                tv.setTextColor(color)
                            }
                        } catch (_: Throwable) { /* never let UI tick crash main */ }
                    }
                }
            } catch (_: Throwable) { /* never let UI tick crash main */ }
            // V5.9.925 — was 3_000L. The ANR/EXEC counters move slowly enough
            // that a 5s cadence is plenty; cuts main-thread snapshot reads by 40%.
            if (mainUiActive && !isFinishing && !isDestroyed) pipelineTileHandler.postDelayed(this, 5_000L)
        }
    }

    override fun onStop() {
        try { mainInactiveHandler.removeCallbacks(markMainInactiveRunnable) } catch (_: Throwable) {}
        // V5.0.6300 — SCREEN-OFF / MINIMISED UI FREEZE.
        // Operator ran V5.0.6299 overnight with app in foreground and
        // accumulated 1783 ANR hints + 38375ms max frame gap. Root cause:
        // onStop was NOT flipping mainUiActive=false, so pipelineTileHandler
        // (5s repost), looseMainHandlers, updateUi posts, and StateFlow
        // observers kept trying to render the invisible UI for hours.
        //
        // Fix: onStop() marks the UI inactive IMMEDIATELY (home button, screen
        // off, other app on top all fire onStop). onStart() below restores it.
        // BotService (foreground) is untouched — it keeps trading. Only the
        // MainActivity render pipeline sleeps while nobody is looking.
        mainUiActive = false
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_STOP_INACTIVATED_6300", "source=onStop") } catch (_: Throwable) {}
        // V5.9.1164 — same as onPause: STOPPED means render collector paused,
        // not bot/UI truth stopped. Only final finish/destroy deactivates Main.
        if (isFinishing || isDestroyed) mainInactiveHandler.postDelayed(markMainInactiveRunnable, 2_000L)
        try { pipelineTileHandler.removeCallbacks(pipelineTileRefresh) } catch (_: Throwable) {}
        try { looseMainHandlers.zip(looseMainRunnables).forEach { (h, r) -> h.removeCallbacks(r) } } catch (_: Throwable) {}
        super.onStop()
        // V5.9.1016 — no lifecycle autosave. Reports/dialogs/other activities must
        // not mutate runtime config or trigger any bot lifecycle side effect.
    }

    override fun onStart() {
        super.onStart()
        // V5.0.6300 — companion to onStop's mainUiActive=false. onStart fires
        // when the activity becomes visible again (home->app, screen wakes,
        // returning from another activity). Re-enable UI render posts here so
        // updateUi() / pipelineTileHandler / looseMainHandlers can resume.
        mainUiActive = true
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_START_REACTIVATED_6300", "source=onStart") } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        mainUiActive = false
        // V5.0.6300 — unregister screen-state receiver to avoid leak.
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenStateReceiver) } catch (_: Throwable) {}
            screenReceiverRegistered = false
        }
        try { pipelineTileHandler.removeCallbacksAndMessages(null) } catch (_: Throwable) {}
        try { looseMainHandlers.forEach { it.removeCallbacksAndMessages(null) } } catch (_: Throwable) {}
        try { looseMainHandlers.clear(); looseMainRunnables.clear() } catch (_: Throwable) {}
        super.onDestroy()
    }

    /** Save current settings from UI fields */
    private fun saveCurrentSettings() {
        try {
            val stored8742 = ConfigStore.load(this)   // V5.0.8742 — the keys as saved now (another screen may have changed them)
            val state = vm.ui.value
            val cfg = state.config.copy(
                heliusApiKey          = key8742(etHeliusKey, stored8742.heliusApiKey),
                birdeyeApiKey         = key8742(etBirdeyeKey, stored8742.birdeyeApiKey),
                groqApiKey            = key8742(etGroqKey, stored8742.groqApiKey),
                geminiApiKey          = key8742(etGeminiKey, stored8742.geminiApiKey),
                jupiterApiKey         = key8742(etJupiterKey, stored8742.jupiterApiKey),
                telegramBotToken      = etTgBotToken.text.toString().trim(),
                telegramChatId        = etTgChatId.text.toString().trim(),
                watchlist             = etWatchlist.text.toString()
                                            .split(",")
                                            .map { it.trim() }
                                            .filter { it.isNotBlank() },
                // V5.2 FIX: TopUp settings were NOT being saved!
                topUpEnabled          = switchTopUp.isChecked,
                topUpMinGainPct       = etTopUpMinGain.text.toString().toDoubleOrNull() ?: state.config.topUpMinGainPct,
                topUpGainStepPct      = etTopUpGainStep.text.toString().toDoubleOrNull() ?: state.config.topUpGainStepPct,
                topUpMaxCount         = etTopUpMaxCount.text.toString().toIntOrNull() ?: state.config.topUpMaxCount,
                topUpMaxTotalSol      = etTopUpMaxSol.text.toString().toDoubleOrNull() ?: state.config.topUpMaxTotalSol,
            )
            vm.saveConfig(cfg, allowRestart = false)
        } catch (_: Exception) {}
    }

    // ── First Time Disclaimer ───────────────────────────────────────────

    private fun showFirstTimeDisclaimer() {
        val prefs = getSharedPreferences("lifecycle_disclaimer", Context.MODE_PRIVATE)
        val agreedAt = prefs.getLong("disclaimer_agreed_at", 0L)

        // Check if current version has been agreed to
        val agreedVersion = prefs.getString("disclaimer_version", null)
        val currentVersion = com.lifecyclebot.collective.LegalAgreementManager.CURRENT_AGREEMENT_VERSION

        // If already agreed to current version, don't show again
        if (agreedAt > 0 && agreedVersion == currentVersion) return

        val disclaimerText = com.lifecyclebot.collective.LegalAgreementManager.DISCLAIMER_TEXT + """


━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

PAPER MODE FIRST — MANDATORY

1. Start the bot in PAPER MODE only
2. Let it run for at least 24-48 hours
3. Watch how it makes decisions
4. Review the trade journal daily
5. Only switch to LIVE after you trust its judgment

By clicking "I AGREE", you acknowledge that you have read, understood,
and accept full responsibility for any outcomes resulting from the use
of this application. Your acceptance will be recorded with timestamp
for legal compliance.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        """.trimIndent()

        val dialog = AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("AATE Risk Disclaimer v$currentVersion")
            .setMessage(disclaimerText)
            .setCancelable(false)  // Cannot dismiss by clicking outside
            .setPositiveButton("I AGREE") { dialogInterface, _ ->
                // Log agreement with timestamp
                val timestamp = System.currentTimeMillis()
                prefs.edit()
                    .putLong("disclaimer_agreed_at", timestamp)
                    .putString("disclaimer_version", currentVersion)
                    .putString("disclaimer_agreed_date",
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.getDefault()).format(Date(timestamp)))
                    .apply()

                // Record in collective database for legal compliance
                lifecycleScope.launch {
                    try {
                        com.lifecyclebot.collective.LegalAgreementManager.recordAgreementAcceptance(
                            context = this@MainActivity,
                            agreementType = com.lifecyclebot.collective.LegalAgreementManager.TYPE_FULL_DISCLAIMER
                        )
                    } catch (e: Exception) {
                        com.lifecyclebot.engine.ErrorLogger.error("Disclaimer", "Failed to record to collective: ${e.message}")
                    }
                }

                // Log to ErrorLogger as well
                com.lifecyclebot.engine.ErrorLogger.info("Disclaimer",
                    "User agreed to disclaimer v$currentVersion at ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestamp))}")

                // Haptic feedback
                performHaptic(HapticFeedbackConstants.CONFIRM)

                dialogInterface.dismiss()

                // Show brief toast confirmation
                Toast.makeText(this, "Agreement recorded. Start in PAPER mode!", Toast.LENGTH_LONG).show()
            }
            .create()

        dialog.show()

        // Style the dialog button
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            setTextColor(green)
            textSize = resources.getDimension(R.dimen.bottom_bar_button_text) / resources.displayMetrics.scaledDensity
        }
    }

    // ── bind ──────────────────────────────────────────────────────────

    private fun bindViews() {
        tvNetworkLabel  = findViewById(R.id.tvNetworkLabel)
        btnWalletTop    = findViewById(R.id.btnWalletTop)
        tvWalletDot     = findViewById(R.id.tvWalletDot)
        tvWalletShort   = findViewById(R.id.tvWalletShort)

        // V5.9.29: Live readiness banner
        readinessBanner    = try { findViewById(R.id.readinessBanner) } catch (_: Exception) { View(this) }
        tvReadinessDot     = try { findViewById(R.id.tvReadinessDot) } catch (_: Exception) { TextView(this) }
        tvReadinessStatus  = try { findViewById(R.id.tvReadinessStatus) } catch (_: Exception) { TextView(this) }
        tvReadinessLatency = try { findViewById(R.id.tvReadinessLatency) } catch (_: Exception) { TextView(this) }
        readinessBanner.setOnClickListener {
            com.lifecyclebot.network.LiveReadinessChecker.triggerCheck()
            android.widget.Toast.makeText(this, "Re-checking live endpoints…", android.widget.Toast.LENGTH_SHORT).show()
            // Repaint in ~500ms after the check likely lands
            readinessBanner.postDelayed({ renderReadiness() }, 500)
        }

        // Brain learning indicator
        brainContainer   = try { findViewById(R.id.brainContainer) } catch (_: Exception) { FrameLayout(this) }
        pbBrainProgress  = try { findViewById(R.id.pbBrainProgress) } catch (_: Exception) { ProgressBar(this) }
        tvBrainEmoji     = try { findViewById(R.id.tvBrainEmoji) } catch (_: Exception) { TextView(this) }

        // Click brain icon to open Collective Brain Activity
        brainContainer.setOnClickListener {
            startActivity(android.content.Intent(this, CollectiveBrainActivity::class.java))
        }

        // Long press to show quick learning stats
        brainContainer.setOnLongClickListener {
            showLearningStats()
            true
        }

        tvBalanceLarge  = findViewById(R.id.tvBalanceLarge)
        tvBalanceUsd    = findViewById(R.id.tvBalanceUsd)
        tvPnlChange     = findViewById(R.id.tvPnlChange)
        tvPnlChangePct  = findViewById(R.id.tvPnlChangePct)
        tvSolPrice      = try { findViewById(R.id.tvSolPrice) } catch (_: Exception) { TextView(this) }
        btnCurrencySelector = try { findViewById(R.id.btnCurrencySelector) } catch (_: Exception) { TextView(this) }
        tvTokenName     = findViewById(R.id.tvTokenName)
        tvTokenPhase    = findViewById(R.id.tvTokenPhase)
        tvSignalChip    = findViewById(R.id.tvSignalChip)
        tvPrice         = findViewById(R.id.tvPrice)
        tvMcap          = findViewById(R.id.tvMcap)
        tvPosition      = findViewById(R.id.tvPosition)
        pbEntry         = findViewById(R.id.pbEntry)
        pbExit          = findViewById(R.id.pbExit)
        pbVol           = findViewById(R.id.pbVol)
        pbPress         = findViewById(R.id.pbPress)
        tvEntryVal      = findViewById(R.id.tvEntryVal)
        tvExitVal       = findViewById(R.id.tvExitVal)
        tvVolVal        = findViewById(R.id.tvVolVal)
        tvPressVal      = findViewById(R.id.tvPressVal)
        priceChart      = findViewById(R.id.priceChart)
        tvSafetyChip    = findViewById(R.id.tvSafetyChip)
        tvSafety        = findViewById(R.id.tvSafety)
        tvRugcheck      = findViewById(R.id.tvRugcheck)
        llTradeList     = findViewById(R.id.llTradeList)
        tvTradeCount    = findViewById(R.id.tvTradeCount)
        tvNoTrades         = findViewById(R.id.tvNoTrades)
        pbBondingCurve     = try { findViewById(R.id.pbBondingCurve) } catch (_:Exception) { android.widget.ProgressBar(this) }
        tvCurveStage       = try { findViewById(R.id.tvCurveStage) } catch (_:Exception) { android.widget.TextView(this) }
        pbWhale            = try { findViewById(R.id.pbWhale) } catch (_:Exception) { android.widget.ProgressBar(this) }
        tvWhaleSummary     = try { findViewById(R.id.tvWhaleSummary) } catch (_:Exception) { android.widget.TextView(this) }
        btnOpenJournal     = try { findViewById(R.id.btnOpenJournal) } catch (_:Exception) { android.widget.TextView(this) }
        btnOpenAlerts      = try { findViewById(R.id.btnOpenAlerts) } catch (_:Exception) { android.widget.TextView(this) }
        btnOpenJournal.setOnClickListener { startActivity(android.content.Intent(this, JournalActivity::class.java)) }
        try {
            findViewById<android.widget.TextView>(R.id.btnOpenBacktest)
                ?.setOnClickListener { startActivity(android.content.Intent(this, BacktestActivity::class.java)) }
        } catch (_: Exception) {}

        // Scanner source toggles — save to config on change
        listOf(
            R.id.switchFullScan to "fullMarketScanEnabled",
            R.id.cbScanGraduates to "scanPumpGraduates",
            R.id.cbScanDexTrending to "scanDexTrending",
            R.id.cbScanGainers to "scanDexGainers",
            R.id.cbScanBoosted to "scanDexBoosted",
            R.id.cbScanRaydium to "scanRaydiumNew",
            R.id.cbScanNarrative to "narrativeScanEnabled",
        ).forEach { (viewId, _) ->
            try {
                val v = findViewById<android.widget.CompoundButton>(viewId)
                v?.setOnCheckedChangeListener { _: android.widget.CompoundButton, _: Boolean -> saveScannerSettings() }
            } catch (_: Exception) {}
        }
        btnOpenAlerts.setOnClickListener  { startActivity(android.content.Intent(this, AlertsActivity::class.java)) }

        // V5.7.8: Watchlist button — long-press alerts to open watchlist
        btnOpenAlerts.setOnLongClickListener {
            startActivity(android.content.Intent(this, WatchlistActivity::class.java))
            true
        }

        // V5.2: Behavior Dashboard button
        try {
            findViewById<android.view.View>(R.id.btnOpenBehavior)
                ?.setOnClickListener { startActivity(android.content.Intent(this, BehaviorActivity::class.java)) }
            // V5.9.350: Long-press opens the Persona Studio (traits / memories / chat / sounds)
            findViewById<android.view.View>(R.id.btnOpenBehavior)
                ?.setOnLongClickListener {
                    startActivity(android.content.Intent(this, PersonaStudioActivity::class.java)); true
                }
        } catch (_: Exception) {}

        // V5.2: Quick Behavior Tile
        try {
            findViewById<android.view.View>(R.id.btnQuickBehavior)
                ?.setOnClickListener { startActivity(android.content.Intent(this, BehaviorActivity::class.java)) }
            // V5.9.350: Long-press the quick tile also opens Persona Studio
            findViewById<android.view.View>(R.id.btnQuickBehavior)
                ?.setOnLongClickListener {
                    startActivity(android.content.Intent(this, PersonaStudioActivity::class.java)); true
                }
        } catch (_: Exception) {}

        // V5.9.359: Persona Studio Tile — direct entry point so the new MP3
        // drag-drop / share-to-app / preview features are discoverable.
        try {
            findViewById<android.view.View>(R.id.btnQuickPersona)
                ?.setOnClickListener { startActivity(android.content.Intent(this, PersonaStudioActivity::class.java)) }
        } catch (_: Exception) {}

        // V5.9.14: Symbolic Telemetry row → opens Tuning (Sentient Mind panel)
        try {
            findViewById<android.view.View>(R.id.rowSymTelemetry)
                ?.setOnClickListener { startActivity(android.content.Intent(this, BehaviorActivity::class.java)) }
        } catch (_: Exception) {}

        // V5.9.320: Copilot ribbon click → open Behavior screen for full
        // life-coach state (mood, learning health, regime, layer adjustments).
        try {
            findViewById<android.view.View>(R.id.tvCopilotRibbon)
                ?.setOnClickListener { startActivity(android.content.Intent(this, BehaviorActivity::class.java)) }
        } catch (_: Exception) {}

        // Collective Brain button
        try {
            findViewById<android.widget.TextView>(R.id.btnOpenCollectiveBrain)
                ?.setOnClickListener { startActivity(android.content.Intent(this, CollectiveBrainActivity::class.java)) }
        } catch (_: Exception) {}

        // Historical Chart Scanner button — manual trigger
        try {
            findViewById<android.widget.TextView>(R.id.btnHistoricalScan)
                ?.setOnClickListener { showHistoricalScanDialog() }
        } catch (_: Exception) {}

        cardOpenPositions  = findViewById(R.id.cardOpenPositions)
        llOpenPositions    = findViewById(R.id.llOpenPositions)
        tvTotalExposure    = try { findViewById(R.id.tvTotalExposure) } catch (_: Exception) { TextView(this) }
        tvTotalUnrealisedPnl = try { findViewById(R.id.tvTotalUnrealisedPnl) } catch (_: Exception) { TextView(this) }

        // V4.0: Treasury positions panel bindings
        cardTreasuryPositions = try { findViewById(R.id.cardTreasuryPositions) } catch (_: Exception) { android.view.View(this) }
        llTreasuryPositions = try { findViewById(R.id.llTreasuryPositions) } catch (_: Exception) { LinearLayout(this) }
        tvTreasuryExposure = try { findViewById(R.id.tvTreasuryExposure) } catch (_: Exception) { TextView(this) }
        tvTreasuryPnl = try { findViewById(R.id.tvTreasuryPnl) } catch (_: Exception) { TextView(this) }

        // V4.0: Blue Chip positions panel bindings
        cardBlueChipPositions = try { findViewById(R.id.cardBlueChipPositions) } catch (_: Exception) { android.view.View(this) }
        llBlueChipPositions = try { findViewById(R.id.llBlueChipPositions) } catch (_: Exception) { LinearLayout(this) }
        tvBlueChipExposure = try { findViewById(R.id.tvBlueChipExposure) } catch (_: Exception) { TextView(this) }
        tvBlueChipPnl = try { findViewById(R.id.tvBlueChipPnl) } catch (_: Exception) { TextView(this) }

        // Quality positions panel bindings
        cardQualityPositions = try { findViewById(R.id.cardQualityPositions) } catch (_: Exception) { android.view.View(this) }
        llQualityPositions = try { findViewById(R.id.llQualityPositions) } catch (_: Exception) { LinearLayout(this) }
        tvQualityExposure = try { findViewById(R.id.tvQualityExposure) } catch (_: Exception) { TextView(this) }
        tvQualityPnl = try { findViewById(R.id.tvQualityPnl) } catch (_: Exception) { TextView(this) }

        // V4.0: ShitCoin positions panel bindings
        cardShitCoinPositions = try { findViewById(R.id.cardShitCoinPositions) } catch (_: Exception) { android.view.View(this) }
        llShitCoinPositions = try { findViewById(R.id.llShitCoinPositions) } catch (_: Exception) { LinearLayout(this) }
        tvShitCoinExposure = try { findViewById(R.id.tvShitCoinExposure) } catch (_: Exception) { TextView(this) }
        tvShitCoinPnl = try { findViewById(R.id.tvShitCoinPnl) } catch (_: Exception) { TextView(this) }
        tvShitCoinMode = try { findViewById(R.id.tvShitCoinMode) } catch (_: Exception) { TextView(this) }
        tvShitCoinWinRate = try { findViewById(R.id.tvShitCoinWinRate) } catch (_: Exception) { TextView(this) }
        tvShitCoinDailyPnl = try { findViewById(R.id.tvShitCoinDailyPnl) } catch (_: Exception) { TextView(this) }

        // V5.9: ShitCoinExpress positions panel bindings
        cardExpressPositions = try { findViewById(R.id.cardExpressPositions) } catch (_: Exception) { android.view.View(this) }
        llExpressPositions = try { findViewById(R.id.llExpressPositions) } catch (_: Exception) { LinearLayout(this) }
        tvExpressExposure = try { findViewById(R.id.tvExpressExposure) } catch (_: Exception) { TextView(this) }
        tvExpressPnl = try { findViewById(R.id.tvExpressPnl) } catch (_: Exception) { TextView(this) }
        tvExpressWinRate = try { findViewById(R.id.tvExpressWinRate) } catch (_: Exception) { TextView(this) }
        tvExpressDailyPnl = try { findViewById(R.id.tvExpressDailyPnl) } catch (_: Exception) { TextView(this) }

        // MANIP The Manipulated positions panel bindings
        cardManipulatedPositions = try { findViewById(R.id.cardManipulatedPositions) } catch (_: Exception) { android.view.View(this) }
        llManipPositions = try { findViewById(R.id.llManipPositions) } catch (_: Exception) { LinearLayout(this) }
        tvManipExposure = try { findViewById(R.id.tvManipExposure) } catch (_: Exception) { TextView(this) }
        tvManipPnl = try { findViewById(R.id.tvManipPnl) } catch (_: Exception) { TextView(this) }
        tvManipWinRate = try { findViewById(R.id.tvManipWinRate) } catch (_: Exception) { TextView(this) }
        tvManipDailyPnl = try { findViewById(R.id.tvManipDailyPnl) } catch (_: Exception) { TextView(this) }
        tvManipCaught = try { findViewById(R.id.tvManipCaught) } catch (_: Exception) { TextView(this) }

        // V5.2: Moonshot positions panel bindings
        cardMoonshotPositions = try { findViewById(R.id.cardMoonshotPositions) } catch (_: Exception) { android.view.View(this) }
        llMoonshotPositions = try { findViewById(R.id.llMoonshotPositions) } catch (_: Exception) { LinearLayout(this) }
        tvMoonshotExposure = try { findViewById(R.id.tvMoonshotExposure) } catch (_: Exception) { TextView(this) }
        tvMoonshotPnl = try { findViewById(R.id.tvMoonshotPnl) } catch (_: Exception) { TextView(this) }
        tvMoonshotMode = try { findViewById(R.id.tvMoonshotMode) } catch (_: Exception) { TextView(this) }
        tvMoonshotWinRate = try { findViewById(R.id.tvMoonshotWinRate) } catch (_: Exception) { TextView(this) }
        tvMoonshotDailyPnl = try { findViewById(R.id.tvMoonshotDailyPnl) } catch (_: Exception) { TextView(this) }
        tvMoonshotLearning = try { findViewById(R.id.tvMoonshotLearning) } catch (_: Exception) { TextView(this) }

        // V5.6.29d: Network Signals panel bindings (Collective Intelligence)
        cardNetworkSignals = try { findViewById(R.id.cardNetworkSignals) } catch (_: Exception) { android.view.View(this) }
        llNetworkSignals = try { findViewById(R.id.llNetworkSignals) } catch (_: Exception) { LinearLayout(this) }
        tvNetworkSignalCount = try { findViewById(R.id.tvNetworkSignalCount) } catch (_: Exception) { TextView(this) }
        tvNetworkMegaWinners = try { findViewById(R.id.tvNetworkMegaWinners) } catch (_: Exception) { TextView(this) }
        tvNetworkHotTokens = try { findViewById(R.id.tvNetworkHotTokens) } catch (_: Exception) { TextView(this) }
        tvNetworkAvoid = try { findViewById(R.id.tvNetworkAvoid) } catch (_: Exception) { TextView(this) }
        tvNetworkLastSync = try { findViewById(R.id.tvNetworkLastSync) } catch (_: Exception) { TextView(this) }

        // V5.6.29d: Project Sniper panel bindings
        cardSniperPositions = try { findViewById(R.id.cardSniperPositions) } catch (_: Exception) { android.view.View(this) }
        llSniperMissions = try { findViewById(R.id.llSniperMissions) } catch (_: Exception) { LinearLayout(this) }
        tvSniperExposure = try { findViewById(R.id.tvSniperExposure) } catch (_: Exception) { TextView(this) }
        tvSniperRank = try { findViewById(R.id.tvSniperRank) } catch (_: Exception) { TextView(this) }
        tvSniperWinRate = try { findViewById(R.id.tvSniperWinRate) } catch (_: Exception) { TextView(this) }
        tvSniperDailyPnl = try { findViewById(R.id.tvSniperDailyPnl) } catch (_: Exception) { TextView(this) }

        // V5.2: Tile stats TextViews - show wins/trades on each tile
        tvV3Stats = try { findViewById(R.id.tvV3Stats) } catch (_: Exception) { TextView(this) }
        tvTreasuryStats = try { findViewById(R.id.tvTreasuryStats) } catch (_: Exception) { TextView(this) }
        tvBlueChipStats = try { findViewById(R.id.tvBlueChipStats) } catch (_: Exception) { TextView(this) }
        tvShitCoinStats = try { findViewById(R.id.tvShitCoinStats) } catch (_: Exception) { TextView(this) }
        tvExpressStats = try { findViewById(R.id.tvExpressStats) } catch (_: Exception) { TextView(this) }
        tvManipStats = try { findViewById(R.id.tvManipStats) } catch (_: Exception) { TextView(this) }
        tvMoonshotStats = try { findViewById(R.id.tvMoonshotStats) } catch (_: Exception) { TextView(this) }
        tvPerpsStats = try { findViewById(R.id.tvPerpsStats) } catch (_: Exception) { null }
        tvAiBrainStats = try { findViewById(R.id.tvAiBrainStats) } catch (_: Exception) { null }
        tvShadowStats = try { findViewById(R.id.tvShadowStats) } catch (_: Exception) { null }
        tvRegimesStats = try { findViewById(R.id.tvRegimesStats) } catch (_: Exception) { null }
        tv25AIsStats = try { findViewById(R.id.tv25AIsStats) } catch (_: Exception) { null }

        // V5.7: Perps Trading UI bindings
        cardPerpsTrading = try { findViewById(R.id.cardPerpsTrading) } catch (_: Exception) { null }
        tvPerpsModeBadge = try { findViewById(R.id.tvPerpsModeBadge) } catch (_: Exception) { null }
        tvPerpsBalance = try { findViewById(R.id.tvPerpsBalance) } catch (_: Exception) { null }
        tvPerpsPnl = try { findViewById(R.id.tvPerpsPnl) } catch (_: Exception) { null }
        tvPerpsWinRate = try { findViewById(R.id.tvPerpsWinRate) } catch (_: Exception) { null }
        tvPerpsTrades = try { findViewById(R.id.tvPerpsTrades) } catch (_: Exception) { null }
        tvPerpsReadinessPhase = try { findViewById(R.id.tvPerpsReadinessPhase) } catch (_: Exception) { null }
        viewPerpsReadinessBar = try { findViewById(R.id.viewPerpsReadinessBar) } catch (_: Exception) { null }
        tvPerpsReadinessText = try { findViewById(R.id.tvPerpsReadinessText) } catch (_: Exception) { null }
        tvPerpsSolPrice = try { findViewById(R.id.tvPerpsSolPrice) } catch (_: Exception) { null }
        tvPerpsSolChange = try { findViewById(R.id.tvPerpsSolChange) } catch (_: Exception) { null }
        llPerpsPositions = try { findViewById(R.id.llPerpsPositions) } catch (_: Exception) { null }

        // V5.7.1: Layer Confidence Dashboard bindings
        tvLayerSyncCount = try { findViewById(R.id.tvLayerSyncCount) } catch (_: Exception) { null }
        tvLayer1Name = try { findViewById(R.id.tvLayer1Name) } catch (_: Exception) { null }
        tvLayer1Score = try { findViewById(R.id.tvLayer1Score) } catch (_: Exception) { null }
        tvLayer2Name = try { findViewById(R.id.tvLayer2Name) } catch (_: Exception) { null }
        tvLayer2Score = try { findViewById(R.id.tvLayer2Score) } catch (_: Exception) { null }
        tvLayer3Name = try { findViewById(R.id.tvLayer3Name) } catch (_: Exception) { null }
        tvLayer3Score = try { findViewById(R.id.tvLayer3Score) } catch (_: Exception) { null }
        tvLayer4Name = try { findViewById(R.id.tvLayer4Name) } catch (_: Exception) { null }
        tvLayer4Score = try { findViewById(R.id.tvLayer4Score) } catch (_: Exception) { null }
        tvLayerLearningEvents = try { findViewById(R.id.tvLayerLearningEvents) } catch (_: Exception) { null }
        tvLayerCrossSync = try { findViewById(R.id.tvLayerCrossSync) } catch (_: Exception) { null }

        // V5.7.4: Perps Card - Quick Stock Prices (AAPL, TSLA, NVDA in header)
        tvPerpsAaplPrice = try { findViewById(R.id.tvPerpsAaplPrice) } catch (_: Exception) { null }
        tvPerpsTslaPrice = try { findViewById(R.id.tvPerpsTslaPrice) } catch (_: Exception) { null }
        tvPerpsNvdaPrice = try { findViewById(R.id.tvPerpsNvdaPrice) } catch (_: Exception) { null }

        // V5.7.3: Tokenized Stocks UI bindings
        cardTokenizedStocks = try { findViewById(R.id.cardTokenizedStocks) } catch (_: Exception) { null }
        tvStocksModeBadge = try { findViewById(R.id.tvStocksModeBadge) } catch (_: Exception) { null }
        tvStocksBalance = try { findViewById(R.id.tvStocksBalance) } catch (_: Exception) { null }
        tvStocksPnl = try { findViewById(R.id.tvStocksPnl) } catch (_: Exception) { null }
        tvStocksWinRate = try { findViewById(R.id.tvStocksWinRate) } catch (_: Exception) { null }
        tvStocksTrades = try { findViewById(R.id.tvStocksTrades) } catch (_: Exception) { null }
        tvStocksStats = try { findViewById(R.id.tvStocksStats) } catch (_: Exception) { null }
        llStocksPositions = try { findViewById(R.id.llStocksPositions) } catch (_: Exception) { null }
        tvStocksMarketHours = try { findViewById(R.id.tvStocksMarketHours) } catch (_: Exception) { null }
        tvStocksAaplPrice = try { findViewById(R.id.tvStocksAaplPrice) } catch (_: Exception) { null }
        tvStocksAaplChange = try { findViewById(R.id.tvStocksAaplChange) } catch (_: Exception) { null }
        tvStocksTslaPrice = try { findViewById(R.id.tvStocksTslaPrice) } catch (_: Exception) { null }
        tvStocksTslaChange = try { findViewById(R.id.tvStocksTslaChange) } catch (_: Exception) { null }
        tvStocksNvdaPrice = try { findViewById(R.id.tvStocksNvdaPrice) } catch (_: Exception) { null }
        tvStocksNvdaChange = try { findViewById(R.id.tvStocksNvdaChange) } catch (_: Exception) { null }
        tvStocksGooglPrice = try { findViewById(R.id.tvStocksGooglPrice) } catch (_: Exception) { null }
        tvStocksGooglChange = try { findViewById(R.id.tvStocksGooglChange) } catch (_: Exception) { null }
        tvStocksAmznPrice = try { findViewById(R.id.tvStocksAmznPrice) } catch (_: Exception) { null }
        tvStocksMetaPrice = try { findViewById(R.id.tvStocksMetaPrice) } catch (_: Exception) { null }
        tvStocksMsftPrice = try { findViewById(R.id.tvStocksMsftPrice) } catch (_: Exception) { null }
        tvStocksCoinPrice = try { findViewById(R.id.tvStocksCoinPrice) } catch (_: Exception) { null }

        // V5.7.3: Learning Insights Panel bindings
        cardLearningInsights = try { findViewById(R.id.cardLearningInsights) } catch (_: Exception) { null }
        tvInsightsCount = try { findViewById(R.id.tvInsightsCount) } catch (_: Exception) { null }
        tvInsightsPatternsCount = try { findViewById(R.id.tvInsightsPatternsCount) } catch (_: Exception) { null }
        tvInsightsReplaysCount = try { findViewById(R.id.tvInsightsReplaysCount) } catch (_: Exception) { null }
        tvInsightsOptimizations = try { findViewById(R.id.tvInsightsOptimizations) } catch (_: Exception) { null }
        llRecentInsights = try { findViewById(R.id.llRecentInsights) } catch (_: Exception) { null }
        btnViewAllInsights = try { findViewById(R.id.btnViewAllInsights) } catch (_: Exception) { null }

        // V5.2: Side-by-side Treasury + Moonshot
        rowTreasuryMoonshot = try { findViewById(R.id.rowTreasuryMoonshot) } catch (_: Exception) { android.view.View(this) }
        cardTreasuryMini = try { findViewById(R.id.cardTreasuryMini) } catch (_: Exception) { android.view.View(this) }
        cardMoonshotMini = try { findViewById(R.id.cardMoonshotMini) } catch (_: Exception) { android.view.View(this) }
        llTreasuryMiniPositions = try { findViewById(R.id.llTreasuryMiniPositions) } catch (_: Exception) { LinearLayout(this) }
        llMoonshotMiniPositions = try { findViewById(R.id.llMoonshotMiniPositions) } catch (_: Exception) { LinearLayout(this) }
        tvTreasuryMiniPnl = try { findViewById(R.id.tvTreasuryMiniPnl) } catch (_: Exception) { TextView(this) }
        tvMoonshotMiniPnl = try { findViewById(R.id.tvMoonshotMiniPnl) } catch (_: Exception) { TextView(this) }

        // V5.2: Chart enhancements
        tvChartSymbol = try { findViewById(R.id.tvChartSymbol) } catch (_: Exception) { TextView(this) }
        tvChartPrice = try { findViewById(R.id.tvChartPrice) } catch (_: Exception) { TextView(this) }
        candleChart = try { findViewById(R.id.candleChart) } catch (_: Exception) { com.github.mikephil.charting.charts.CandleStickChart(this) }

        // V5.6: DexScreener-style chart metrics
        tvChartMcap = try { findViewById(R.id.tvChartMcap) } catch (_: Exception) { null }
        tvChart5mVol = try { findViewById(R.id.tvChart5mVol) } catch (_: Exception) { null }
        tvChartLiq = try { findViewById(R.id.tvChartLiq) } catch (_: Exception) { null }
        tvChartHolders = try { findViewById(R.id.tvChartHolders) } catch (_: Exception) { null }
        tvChartBuyPressure = try { findViewById(R.id.tvChartBuyPressure) } catch (_: Exception) { null }

        // V5.9.1019 — setupChartControls() moved to deferred onCreate post-frame block.
        // It was the #1 ANR offender at 1321ms (setOnClickListener → ImeFocusController init).

        // V4.0: AI Status panel bindings
        tvAiHealth = try { findViewById(R.id.tvAiHealth) } catch (_: Exception) { TextView(this) }
        tvAiTradingMode = try { findViewById(R.id.tvAiTradingMode) } catch (_: Exception) { TextView(this) }
        tvAiRegime = try { findViewById(R.id.tvAiRegime) } catch (_: Exception) { TextView(this) }
        tvAiTreasury = try { findViewById(R.id.tvAiTreasury) } catch (_: Exception) { TextView(this) }
        tvAiShitCoin = try { findViewById(R.id.tvAiShitCoin) } catch (_: Exception) { TextView(this) }
        tvAiLearning = try { findViewById(R.id.tvAiLearning) } catch (_: Exception) { TextView(this) }
        tvAiLayers = try { findViewById(R.id.tvAiLayers) } catch (_: Exception) { TextView(this) }

        // V5.2.8: 30-Day Run Stats bindings
        card30DayRun = try { findViewById(R.id.card30DayRun) } catch (_: Exception) { View(this) }
        tv30DayCounter = try { findViewById(R.id.tv30DayCounter) } catch (_: Exception) { TextView(this) }
        tv30DayBalance = try { findViewById(R.id.tv30DayBalance) } catch (_: Exception) { TextView(this) }
        tv30DayReturn = try { findViewById(R.id.tv30DayReturn) } catch (_: Exception) { TextView(this) }
        tv30DayDrawdown = try { findViewById(R.id.tv30DayDrawdown) } catch (_: Exception) { TextView(this) }
        tv30DayTrades = try { findViewById(R.id.tv30DayTrades) } catch (_: Exception) { TextView(this) }
        tv30DayWLS = try { findViewById(R.id.tv30DayWLS) } catch (_: Exception) { TextView(this) }
        tv30DayWinRate = try { findViewById(R.id.tv30DayWinRate) } catch (_: Exception) { TextView(this) }
        tv30DayLearning = try { findViewById(R.id.tv30DayLearning) } catch (_: Exception) { TextView(this) }
        tv30DayAccuracy = try { findViewById(R.id.tv30DayAccuracy) } catch (_: Exception) { TextView(this) }
        tv30DayIntegrity = try { findViewById(R.id.tv30DayIntegrity) } catch (_: Exception) { TextView(this) }
        btn30DayExport = try { findViewById(R.id.btn30DayExport) } catch (_: Exception) { TextView(this) }

        // V5.6.9: Live Readiness Indicator views
        cardLiveReadiness = try { findViewById(R.id.cardLiveReadiness) } catch (_: Exception) { View(this) }
        tvLiveReadinessBadge = try { findViewById(R.id.tvLiveReadinessBadge) } catch (_: Exception) { TextView(this) }
        tvReadinessWinRate = try { findViewById(R.id.tvReadinessWinRate) } catch (_: Exception) { TextView(this) }
        tvReadinessTrades = try { findViewById(R.id.tvReadinessTrades) } catch (_: Exception) { TextView(this) }
        tvReadinessPhase = try { findViewById(R.id.tvReadinessPhase) } catch (_: Exception) { TextView(this) }
        tvReadinessProgress = try { findViewById(R.id.tvReadinessProgress) } catch (_: Exception) { TextView(this) }
        viewReadinessProgressBar = try { findViewById(R.id.viewReadinessProgressBar) } catch (_: Exception) { View(this) }
        tvReadinessRecommendation = try { findViewById(R.id.tvReadinessRecommendation) } catch (_: Exception) { TextView(this) }

        // V5.9.348: Per-trader tab bindings (Meme/Alts/Perps)
        tvTradersSummary = try { findViewById(R.id.tvTradersSummary) } catch (_: Exception) { null }
        tabTraderMeme    = try { findViewById(R.id.tabTraderMeme) } catch (_: Exception) { null }
        tabTraderAlts    = try { findViewById(R.id.tabTraderAlts) } catch (_: Exception) { null }
        tabTraderPerps   = try { findViewById(R.id.tabTraderPerps) } catch (_: Exception) { null }
        tvLiveReadinessTitle = try { findViewById(R.id.tvLiveReadinessTitle) } catch (_: Exception) { null }
        tabTraderMeme?.setOnClickListener  { selectReadinessTab("MEME") }
        tabTraderAlts?.setOnClickListener  { selectReadinessTab("ALTS") }
        tabTraderPerps?.setOnClickListener { selectReadinessTab("PERPS") }
        applyTabStyles()

        // V5.2.8: Export button click listener
        btn30DayExport.setOnClickListener {
            try {
                com.lifecyclebot.engine.RunTracker30D.exportAllReports()
                Toast.makeText(this, "Reports exported to /reports/", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        // V5.7.5: Long-press 30-day card to reset
        card30DayRun.setOnLongClickListener {
            show30DayResetDialog()
            true
        }

        llTokenList     = findViewById(R.id.llTokenList)
        llProbationList = findViewById(R.id.llProbationList)  // V5.0
        llIdleList      = findViewById(R.id.llIdleList)       // V5.2: Idle column
        tvProbationHeader = findViewById(R.id.tvProbationHeader)  // V5.0
        tvWatchlistHeader = findViewById(R.id.tvWatchlistHeader)  // V5.2
        tvIdleHeader    = findViewById(R.id.tvIdleHeader)     // V5.2
        etAddMint       = findViewById(R.id.etAddMint)
        btnAddToken     = findViewById(R.id.btnAddToken)
        etActiveToken   = findViewById(R.id.etActiveToken)
        spMode          = findViewById(R.id.spMode)
        spAutoTrade     = findViewById(R.id.spAutoTrade)
        etStopLoss      = findViewById(R.id.etStopLoss)
        etExitScore     = findViewById(R.id.etExitScore)
        tvAdvancedToggle = findViewById(R.id.tvAdvancedToggle)
        layoutAdvanced  = findViewById(R.id.layoutAdvanced)
        etSmallBuy      = findViewById(R.id.etSmallBuy)
        etLargeBuy      = findViewById(R.id.etLargeBuy)
        etSlippage      = findViewById(R.id.etSlippage)
        etPoll          = findViewById(R.id.etPoll)
        etRpc           = findViewById(R.id.etRpc)
        etTreasuryWalletAddress = try { findViewById(R.id.etTreasuryWalletAddress) } catch (_: Exception) { EditText(this) }
        etTgBotToken    = findViewById(R.id.etTgBotToken)
        etTgChatId          = findViewById(R.id.etTgChatId)
        etWatchlist     = findViewById(R.id.etWatchlist)
        etHeliusKey     = try { findViewById(R.id.etHeliusKey) } catch (_: Exception) { EditText(this) }
        etBirdeyeKey    = try { findViewById(R.id.etBirdeyeKey) } catch (_: Exception) { EditText(this) }
        etGroqKey       = try { findViewById(R.id.etGroqKey) } catch (_: Exception) { EditText(this) }
        etGeminiKey     = try { findViewById(R.id.etGeminiKey) } catch (_: Exception) { EditText(this) }
        etJupiterKey    = try { findViewById(R.id.etJupiterKey) } catch (_: Exception) { EditText(this) }
        // V5.0.7962 — chart / market-data keys on this card.
        // V5.0.9030 — the card saves on top of the STORED config: vm.ui.value.config is an empty BotConfig() until the first poll
        DataKeysCard7962.bind(this, { ConfigStore.load(this) }) { c -> vm.saveConfig(c, allowRestart = false) }
        switchNotifications = try { findViewById(R.id.switchNotifications) } catch (_: Exception) { android.widget.Switch(this) }
        switchSounds    = try { findViewById(R.id.switchSounds) } catch (_: Exception) { android.widget.Switch(this) }
        switchDarkMode  = try { findViewById(R.id.switchDarkMode) } catch (_: Exception) { androidx.appcompat.widget.SwitchCompat(this) }
        btnSave         = findViewById(R.id.btnSave)

        // Notification toggle listener - save immediately when toggled
        switchNotifications.setOnCheckedChangeListener { _, isChecked ->
            val currentConfig = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            com.lifecyclebot.data.ConfigStore.save(applicationContext, currentConfig.copy(notificationsEnabled = isChecked))
            com.lifecyclebot.engine.ErrorLogger.info("Settings", "Notifications ${if (isChecked) "ENABLED" else "DISABLED"}")
        }

        // Sound toggle listener - save immediately when toggled
        switchSounds.setOnCheckedChangeListener { _, isChecked ->
            val currentConfig = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            com.lifecyclebot.data.ConfigStore.save(applicationContext, currentConfig.copy(soundEnabled = isChecked))
            com.lifecyclebot.engine.ErrorLogger.info("Settings", "Sounds ${if (isChecked) "ENABLED" else "DISABLED"}")
        }

        // Dark mode toggle listener
        switchDarkMode.setOnCheckedChangeListener { _, isChecked ->
            applyTheme(isChecked)
        }

        // V5.9.1019 — setupApiKeyHelpLinks() moved to deferred onCreate post-frame block.
        // Touching N click listeners + Spanned text builders on the main thread.

        // Clear settings button
        setupClearSettingsButton()

        // Test toast button (for debugging notifications)
        setupTestToastButton()

        // Quick action buttons
        // V5.9.1327 — moved to window.decorView.post {} block in onCreate so
        // the 30+ findViewById + setOnClickListener chain doesn't burn 250ms
        // on the main thread before first frame. setupQuickActionButtons()
        // is now invoked from the same post-block that defers setupChart /
        // setupChartControls / setupSettings.
        // setupQuickActionButtons()

        // V5.7.3: Setup perps and stocks card click handlers
        setupPerpsPositionClickHandlers()
        setupStockButtonClickHandlers()

        // V5.7.4: Setup Network Signals / Insider Tracker click handlers
        try {
            cardNetworkSignals.setOnClickListener {
                showNetworkSignalsMenu()
                performHaptic()
            }
        } catch (_: Exception) {}

        // decision log
        cardLogScores = try { findViewById(R.id.cardLogScores) } catch (_: Exception) { android.view.View(this) }
        tvLogToken    = try { findViewById(R.id.tvLogToken)  } catch (_: Exception) { TextView(this) }
        tvLogPhase    = try { findViewById(R.id.tvLogPhase)  } catch (_: Exception) { TextView(this) }
        tvLogSignal   = try { findViewById(R.id.tvLogSignal) } catch (_: Exception) { TextView(this) }
        tvLogEntry    = try { findViewById(R.id.tvLogEntry)  } catch (_: Exception) { TextView(this) }
        // V5.9.992 — visual bars
        barLogEntry = try { findViewById(R.id.barLogEntry) } catch (_: Exception) { null }
        barLogVol   = try { findViewById(R.id.barLogVol)   } catch (_: Exception) { null }
        barLogPress = try { findViewById(R.id.barLogPress) } catch (_: Exception) { null }
        barLogMom   = try { findViewById(R.id.barLogMom)   } catch (_: Exception) { null }
        try {
            barLogEntry?.label = "ENTRY"; barLogEntry?.barColor = AateUi.PURPLE
            barLogVol?.label   = "VOL";   barLogVol?.barColor   = AateUi.BLUE
            barLogPress?.label = "BUY%";  barLogPress?.barColor = AateUi.GREEN
            barLogMom?.label   = "MOM";   barLogMom?.barColor   = AateUi.AMBER
        } catch (_: Throwable) {}
        tvLogExit     = try { findViewById(R.id.tvLogExit)   } catch (_: Exception) { TextView(this) }
        tvLogVol      = try { findViewById(R.id.tvLogVol)    } catch (_: Exception) { TextView(this) }
        tvLogPress    = try { findViewById(R.id.tvLogPress)  } catch (_: Exception) { TextView(this) }
        tvLogMom      = try { findViewById(R.id.tvLogMom)    } catch (_: Exception) { TextView(this) }
        tvLogEmaFan   = try { findViewById(R.id.tvLogEmaFan) } catch (_: Exception) { TextView(this) }
        tvLogFlags    = try { findViewById(R.id.tvLogFlags)  } catch (_: Exception) { TextView(this) }
        tvLogReason   = try { findViewById(R.id.tvLogReason) } catch (_: Exception) { TextView(this) }
        tvDecisionLog = try { findViewById(R.id.tvDecisionLog) } catch (_: Exception) { TextView(this) }
        scrollLog     = try { findViewById(R.id.scrollLog)   } catch (_: Exception) { android.widget.ScrollView(this) }
        btnClearLog   = try { findViewById(R.id.btnClearLog) } catch (_: Exception) { TextView(this) }
        btnClearLog.setOnClickListener { clearDecisionLog() }

        // V5.9.317: Manual BUY/SELL buttons (paper + live, end-to-end)
        btnManualBuy  = try { findViewById(R.id.btnManualBuy)  } catch (_: Exception) { android.widget.Button(this) }
        btnManualSell = try { findViewById(R.id.btnManualSell) } catch (_: Exception) { android.widget.Button(this) }
        btnManualBuy.setOnClickListener { onManualBuyClicked() }
        btnManualSell.setOnClickListener { onManualSellClicked() }

        // top-up
        switchTopUp    = try { findViewById(R.id.switchTopUp)    } catch (_: Exception) { android.widget.Switch(this) }
        etTopUpMinGain = try { findViewById(R.id.etTopUpMinGain) } catch (_: Exception) { EditText(this) }
        etTopUpGainStep= try { findViewById(R.id.etTopUpGainStep)} catch (_: Exception) { EditText(this) }
        etTopUpMaxCount= try { findViewById(R.id.etTopUpMaxCount)} catch (_: Exception) { EditText(this) }
        etTopUpMaxSol  = try { findViewById(R.id.etTopUpMaxSol)  } catch (_: Exception) { EditText(this) }

        statusDot       = findViewById(R.id.statusDot)
        tvBotStatus     = findViewById(R.id.tvBotStatus)
        tvMode          = findViewById(R.id.tvMode)
        tvAutoMode      = try { findViewById(R.id.tvAutoMode) } catch (_:Exception) { android.widget.TextView(this) }
        btnToggle       = findViewById(R.id.btnToggle)

        // NEW: Pull-to-refresh
        swipeRefresh    = try { findViewById(R.id.swipeRefresh) } catch (_: Exception) {
            androidx.swiperefreshlayout.widget.SwipeRefreshLayout(this)
        }
        swipeRefresh.setColorSchemeColors(purple, green, amber)
        swipeRefresh.setOnRefreshListener {
            // Trigger a refresh
            vm.forceRefresh()
            // Haptic feedback
            performHaptic(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            // Stop the animation after a delay
            swipeRefresh.postDelayed({ swipeRefresh.isRefreshing = false }, 1500)
        }

        // NEW: Quick stats
        tvStats24hTrades = try { findViewById(R.id.tvStats24hTrades) } catch (_: Exception) { TextView(this) }
        tvStatsWinRate   = try { findViewById(R.id.tvStatsWinRate) } catch (_: Exception) { TextView(this) }
        tvStatsOpenPos   = try { findViewById(R.id.tvStatsOpenPos) } catch (_: Exception) { TextView(this) }
        tvStatsAiConf    = try { findViewById(R.id.tvStatsAiConf) } catch (_: Exception) { TextView(this) }

        // NEW: Token logo
        ivTokenLogo      = try { findViewById(R.id.ivTokenLogo) } catch (_: Exception) { ImageView(this) }

        // NEW: Position PnL card
        cardPositionPnl  = try { findViewById(R.id.cardPositionPnl) } catch (_: Exception) { LinearLayout(this) }
        tvPnlSymbol      = try { findViewById(R.id.tvPnlSymbol) } catch (_: Exception) { TextView(this) }
        tvPnlEntry       = try { findViewById(R.id.tvPnlEntry) } catch (_: Exception) { TextView(this) }
        tvPnlPercent     = try { findViewById(R.id.tvPnlPercent) } catch (_: Exception) { TextView(this) }
        tvPnlValue       = try { findViewById(R.id.tvPnlValue) } catch (_: Exception) { TextView(this) }

        // V5.0.6517 — command wiring is a view invariant, not a dashboard-render
        // side effect. Bind immediately so a stalled/failed first UiState render can
        // never leave the operator with a disabled no-op Start/Stop button.
        bindRuntimeToggleListener6517()
        btnToggle.isEnabled = true
        btnWalletTop.setOnClickListener {
            startActivity(Intent(this, WalletActivity::class.java))
        }

        // Currency selector - opens currency picker
        btnCurrencySelector.setOnClickListener {
            startActivity(Intent(this, CurrencyActivity::class.java))
        }
        // Update currency selector text on init
        updateCurrencySelectorText()

        btnAddToken.setOnClickListener { addToken() }
        btnSave.setOnClickListener { saveSettings() }

        // V5.1: Export/Import learning data buttons
        findViewById<View>(R.id.btnExportData)?.setOnClickListener { exportLearningData() }
        findViewById<View>(R.id.btnImportData)?.setOnClickListener { importLearningData() }

        tvAdvancedToggle.setOnClickListener {
            try {
                advancedExpanded = !advancedExpanded
                layoutAdvanced.visibility = if (advancedExpanded) View.VISIBLE else View.GONE
                tvAdvancedToggle.text = if (advancedExpanded) "▼ Advanced settings (tap to hide)" else "► Advanced settings (tap to show)"
                tvAdvancedToggle.setTextColor(if (advancedExpanded) AateUi.GREEN else AateUi.TEXT_MUTED)
            } catch (e: Exception) {
                android.widget.Toast.makeText(this, "Error: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        // Initialize text
        tvAdvancedToggle.text = "► Advanced settings (tap to show)"

        // ── V5.9.1484 — KILL onSaveInstanceState ANR CLASS ──────────────────
        // Snapshot 5.0.3490 (623 ANR_HINTS, 0 trades/5h) showed the dominant
        // recurring main-thread stalls (1660ms / 638ms / 386ms, repeated) rooted
        // at: IdentityHashMap.init <- SpannableStringBuilder.restoreInvariants
        //     <- TextView.onSaveInstanceState(TextView.java:7466).
        // Android serialises the text of EVERY TextView in the tree into a
        // SpannableStringBuilder on save/teardown. This tile tree is hundreds of
        // TextViews, all of which are REPAINTED FROM LIVE DATA every render tick —
        // so their saved instance state is pure waste that was stalling Main for
        // ~1.6s a pop and helping drive the activity-recreation ANR spiral
        // (MainActivity.onCreate = top ANR site, 182 hits) that starved the bot
        // loop → supervisor leases force-released (48,982!) → 0 executions.
        // Disabling saved state on the dynamic tile subtree removes the entire
        // stall class. Pure UI; no trading/scanner/FDG/exit path touched. The
        // tiles re-render from StateFlow on next tick regardless of saved state.
        try { disableSavedStateRecursive(findViewById(R.id.mainScrollView)) } catch (_: Throwable) {}

        // V5.0.4591 — ANR follow-up (operator P1 Issue 3). Op dump V5.0.4589
        // showed a 14s startup stall in X.A.getSpans (Spanned.getSpans, called
        // during initial layout of the tile tree with dynamically-inserted
        // TextViews). V5.9.1484 caught the mainScrollView subtree, but any
        // children added AFTER onCreate returned (position cards, probation
        // rows, etc.) were still saving spans. Re-run the recursion once the
        // first draw completes via decorView so late-attached children get
        // covered too. Cheap; runs on Main but only once.
        try {
            findViewById<android.view.View>(android.R.id.content)?.let { content ->
                content.post {
                    try { disableSavedStateRecursive(content.rootView) } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.9.1484 — recursively disable instance-state saving (and text freezing)
     * across a view subtree. Eliminates TextView.onSaveInstanceState /
     * SpannableStringBuilder thrash on activity stop/recreate for views whose
     * content is always rebuilt from live data. Safe: only affects transient
     * saved-state, never live rendering or input.
     */
    private fun disableSavedStateRecursive(root: android.view.View?) {
        if (root == null) return
        try { root.isSaveEnabled = false } catch (_: Throwable) {}
        try { root.isSaveFromParentEnabled = false } catch (_: Throwable) {}
        if (root is android.widget.TextView) {
            try { root.freezesText = false } catch (_: Throwable) {}
        }
        if (root is android.view.ViewGroup) {
            try {
                // Stop the ViewGroup itself from dispatching save to children.
                root.setSaveFromParentEnabled(false)
            } catch (_: Throwable) {}
            for (i in 0 until root.childCount) {
                disableSavedStateRecursive(root.getChildAt(i))
            }
        }
    }

    // ── chart ─────────────────────────────────────────────────────────

    // V5.9.1245 — CHEAP Y-AXIS FORMATTER. Forensic 5.0.3212 showed a 1463ms
    // main-thread stall at java.text.NumberFormat.format ← MPAndroidChart
    // YAxisRenderer.drawYLabels on every chart invalidate(). MPAndroidChart's
    // DefaultAxisValueFormatter builds a DecimalFormat and calls
    // NumberFormat.format per label, per frame — pure allocation churn on the
    // UI thread. Replace it with a tiny branch-formatter (no NumberFormat, no
    // DecimalFormat) and cap label count so each redraw draws far fewer, far
    // cheaper labels. UI-only; no trade/scanner/FDG/exit path touched.
    private val cheapPriceAxisFormatter by lazy {
        object : com.github.mikephil.charting.formatter.ValueFormatter() {
            override fun getFormattedValue(value: Float): String {
                val v = value
                return when {
                    v <= 0f      -> "0"
                    v >= 1f      -> {
                        // 2 decimals max, no grouping NumberFormat
                        val cents = (v * 100f + 0.5f).toLong()
                        "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
                    }
                    v >= 0.0001f -> {
                        val scaled = (v * 1_000_000f + 0.5f).toLong()
                        "0.${scaled.toString().padStart(6, '0').trimEnd('0').ifEmpty { "0" }}"
                    }
                    else         -> {
                        // sub-0.0001: compact scientific-ish, cheap
                        "%.2e".format(v)
                    }
                }
            }
        }
    }

    private fun setupChart() {
        // V5.9.1291 — HARDWARE-LAYER the charts. ANR snapshot 5.0.3258 pinned
        // LineChartRenderer.drawCubicFill → LineRadarRenderer.drawFilledPath →
        // Canvas.drawColor (nDrawColor) at 1299ms on the main thread. With a
        // filled CUBIC_BEZIER set, MPAndroidChart fills a bezier Path region; on
        // a software layer that drawColor runs on the CPU per frame. Promoting the
        // chart View to a hardware layer makes the fill GPU-composited instead —
        // the fill, the cubic line, and the live updates are ALL preserved, they
        // just stop blocking the main thread. This is the canonical MPAndroidChart
        // ANR fix and removes no behaviour.
        // MPAndroidChart v3.1.0 exposes setHardwareAccelerationEnabled on Chart —
        // it promotes the chart to a hardware layer so drawFilledPath is GPU-
        // composited rather than CPU drawColor. Use the library API (not raw
        // setLayerType) so the lib manages the layer lifecycle correctly.
        try { priceChart.setHardwareAccelerationEnabled(true) } catch (_: Throwable) {}
        priceChart.apply {
            setBackgroundColor(Color.TRANSPARENT)
            setDrawGridBackground(false)
            description.isEnabled = false
            legend.isEnabled      = false
            setTouchEnabled(false)
            xAxis.apply {
                isEnabled     = false
                position      = XAxis.XAxisPosition.BOTTOM
            }
            axisLeft.apply {
                setDrawGridLines(true)
                gridColor    = AateUi.SURFACE_3
                textColor    = muted
                textSize     = 9f
                axisLineColor = Color.TRANSPARENT
                setDrawAxisLine(false)
                valueFormatter = cheapPriceAxisFormatter   // V5.9.1245
                setLabelCount(4, false)                     // V5.9.1245 — fewer labels per frame
            }
            axisRight.isEnabled = false
        }
        // V5.8.0: Setup CandleStick chart styling
        try { candleChart.setHardwareAccelerationEnabled(true) } catch (_: Throwable) {}
        candleChart.apply {
            setBackgroundColor(Color.TRANSPARENT)
            setDrawGridBackground(false)
            description.isEnabled = false
            legend.isEnabled      = false
            setTouchEnabled(true)
            setPinchZoom(true)
            setScaleEnabled(true)
            xAxis.apply {
                isEnabled  = false
                position   = XAxis.XAxisPosition.BOTTOM
            }
            axisLeft.apply {
                setDrawGridLines(true)
                gridColor    = AateUi.SURFACE_3
                textColor    = muted
                textSize     = 9f
                axisLineColor = Color.TRANSPARENT
                setDrawAxisLine(false)
                valueFormatter = cheapPriceAxisFormatter   // V5.9.1245
                setLabelCount(4, false)                     // V5.9.1245
            }
            axisRight.isEnabled = false
        }
    }

    private fun appendChart(price: Double) {
        chartEntries.add(Entry(chartIdx++, price.toFloat()))
        if (chartEntries.size > 120) chartEntries.removeAt(0)

        // V5.9.1199 — reuse existing dataset when possible. Recreating
        // LineDataSet/LineData on every UI emission showed up as chart/render
        // pressure in ANR samples. Dataset recreation remains only for cold chart.
        val existing = priceChart.data?.getDataSetByIndex(0) as? LineDataSet
        if (existing != null) {
            existing.values = ArrayList(chartEntries)
            priceChart.data?.notifyDataChanged()
            priceChart.notifyDataSetChanged()
            priceChart.invalidate()
            return
        }
        val ds = LineDataSet(chartEntries, "").apply {
            color           = purple
            lineWidth       = 1.8f
            setDrawCircles(false)
            setDrawValues(false)
            setDrawFilled(true)
            fillColor       = purple
            fillAlpha       = 30
            mode            = LineDataSet.Mode.CUBIC_BEZIER
        }
        priceChart.data = LineData(ds)
        priceChart.invalidate()
    }

    // V5.8.0: Update candle chart from token history with timeframe selection
    private fun updateCandleChart(ts: TokenState?) {
        if (ts == null) {
            candleChart.clear()
            return
        }

        // Pick the right history bucket based on chartTimeRange
        val sourceHistory: List<com.lifecyclebot.data.Candle> = try {
            when (chartTimeRange) {
                "5m"  -> synchronized(ts.history5m) { ts.history5m.toList() }
                "15m" -> synchronized(ts.history15m) { ts.history15m.toList() }
                "1h"  -> synchronized(ts.history15m) { ts.history15m.toList() } // aggregate into hour candles
                else  -> synchronized(ts.history) { ts.history.toList() }       // 1m default
            }
        } catch (_: Exception) { emptyList() }

        if (sourceHistory.isEmpty()) {
            candleChart.clear()
            lastCandleChartSig = ""
            return
        }

        // V5.9.1281 — cheap signature: only rebuild + redraw when the candle set
        // actually changed (token, range, count, or newest candle moved). A no-op
        // updateUi tick on an unchanged chart now costs one string compare instead
        // of a full ArrayList rebuild + CandleData re-render on the main thread.
        val newestCandle = sourceHistory.last()
        val chartSig = "${ts.mint}|$chartTimeRange|${sourceHistory.size}|${newestCandle.priceUsd}|${newestCandle.ts}"
        if (chartSig == lastCandleChartSig) return
        lastCandleChartSig = chartSig

        val entries = ArrayList<com.github.mikephil.charting.data.CandleEntry>()
        sourceHistory.forEachIndexed { idx, candle ->
            val close = candle.priceUsd.toFloat()
            val open  = if (candle.openUsd > 0) candle.openUsd.toFloat() else close
            val high  = if (candle.highUsd > 0) candle.highUsd.toFloat() else maxOf(open, close) * 1.001f
            val low   = if (candle.lowUsd  > 0) candle.lowUsd.toFloat()  else minOf(open, close) * 0.999f
            entries.add(com.github.mikephil.charting.data.CandleEntry(idx.toFloat(), high, low, open, close))
        }

        val ds = com.github.mikephil.charting.data.CandleDataSet(entries, "").apply {
            setDrawIcons(false)
            shadowColor = AateUi.TEXT_MUTED
            shadowWidth = 0.7f
            decreasingColor = AateUi.RED
            decreasingPaintStyle = android.graphics.Paint.Style.FILL
            increasingColor = AateUi.GREEN
            increasingPaintStyle = android.graphics.Paint.Style.FILL
            neutralColor = AateUi.TEXT_MUTED
            setDrawValues(false)
        }

        candleChart.data = com.github.mikephil.charting.data.CandleData(ds)
        candleChart.invalidate()
    }

    private fun queuePostFirstFrameWarmups(reason: String) {
        if (postFirstFrameWarmupQueued) return
        postFirstFrameWarmupQueued = true
        val runWarmups: suspend () -> Unit = warmups@{
            if (com.lifecyclebot.engine.BotService.isRuntimeActive()) {
                // V5.9.1111 — Activity recreation while the bot is active must
                // not re-init learning stores or hydrate paper wallet. BotService
                // owns runtime state; MainActivity only renders it.
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "MAIN_UI_RUNTIME_RENDER_ONLY",
                        "stage=post_frame_warmups skipped=true reason=$reason runtime_active=true"
                    )
                } catch (_: Throwable) {}
                com.lifecyclebot.engine.ErrorLogger.info(
                    "MainActivity",
                    "Post-frame warmups skipped ($reason) — runtime active; UI render-only"
                )
                return@warmups
            }
            try {
                com.lifecyclebot.engine.TradeHistoryStore.init(applicationContext)
                com.lifecyclebot.engine.ErrorLogger.info("MainActivity", "TradeHistoryStore initialized post-frame ($reason)")
            } catch (e: Throwable) {
                com.lifecyclebot.engine.ErrorLogger.error("MainActivity", "TradeHistoryStore post-frame init failed: ${e.message}")
            }
            try { com.lifecyclebot.engine.LearningPersistence.init(applicationContext) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.WalletManager.getInstance(applicationContext).refreshSolPriceEagerly() } catch (_: Throwable) {}
            hydratePaperWalletForColdOpen(reason)
        }
        try {
            window.decorView.post {
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runWarmups() }
            }
        } catch (_: Throwable) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runWarmups() }
        }
    }

    /**
     * V5.9.630 — Cold-open paper balance hydration.
     * MainActivity can render before BotService.startBot() restores the paper wallet,
     * so hydrate BotService.status from the persisted unified paper wallet immediately.
     */
    private fun hydratePaperWalletForColdOpen(reason: String) {
        try {
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            if (!cfg.paperMode) return
            val ledger = com.lifecyclebot.engine.truth.PaperAccountLedger6430
            if (!ledger.isAuthorityInitialized6489()) {
                ledger.initPersistent6487(applicationContext, cfg.paperSimulatedBalance)
            }
            // UI cold-open may initialise persistence, but must never publish a
            // competing balance projection into BotService status. Every screen
            // renders UnifiedAccountSnapshot6635 only.
            com.lifecyclebot.engine.ErrorLogger.info(
                "MainActivity",
                "PAPER_CANONICAL_COLD_OPEN_6489 ($reason): cash=${"%.4f".format(ledger.cashSol())} SOL"
            )
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "canonical paper cold-open hydrate failed: ${e.message}")
        }
    }

    // ── update UI ─────────────────────────────────────────────────────

    /**
     * V5.9.29: Render the live-readiness banner.
     *   OK GREEN   — Jupiter + Pyth both healthy → live trading safe
     *   WARN YELLOW  — Jupiter OK but oracle slow/down → degraded
     *   FAIL RED     — Jupiter unreachable → live swaps WILL fail; stay in paper
     *   INIT UNKNOWN — first check hasn't returned yet
     * Tap the banner to force an immediate re-check.
     */
    private fun renderReadiness() {
        val snap = com.lifecyclebot.network.LiveReadinessChecker.current()
        val (dot, textColor, bgDrawable) = when (snap.state) {
            com.lifecyclebot.network.LiveReadinessChecker.State.GREEN ->
                Triple("OK", AateUi.TEXT_SECONDARY, R.drawable.aate_status_strip_green)
            com.lifecyclebot.network.LiveReadinessChecker.State.YELLOW ->
                Triple("WARN", AateUi.AMBER, R.drawable.aate_status_strip_yellow)
            com.lifecyclebot.network.LiveReadinessChecker.State.RED ->
                Triple("FAIL", 0xFFF87171.toInt(), R.drawable.aate_status_strip_red)
            com.lifecyclebot.network.LiveReadinessChecker.State.UNKNOWN ->
                Triple("INIT", AateUi.TEXT_MUTED, R.drawable.aate_status_strip_unknown)
        }
        tvReadinessDot.setTextIfChanged(dot)
        tvReadinessStatus.setTextIfChanged(snap.summary)
        tvReadinessStatus.setTextColorIfChanged(textColor)
        readinessBanner.setBackgroundDrawableIfChanged(bgDrawable, cachedDrawable(this, bgDrawable))
        tvReadinessLatency.setTextIfChanged(if (snap.jupiterLatencyMs >= 0) {
            val jup = if (snap.jupiterOk) "jup ${snap.jupiterLatencyMs}ms" else "jup ✗"
            val py  = if (snap.pythOk) "pyth ${snap.pythLatencyMs}ms" else "pyth ✗"
            // V5.9.37: append 5-min live-attempt summary so users can see
            // in real time whether the bot is actively hunting.
            val att = try {
                val s = com.lifecyclebot.engine.LiveAttemptStats.snapshot()
                if (s.attempts > 0) " · EXEC ${s.executed}/${s.attempts}" else ""
            } catch (_: Throwable) { "" }
            "$jup · $py$att"
        } else "")
    }


    private fun bindRuntimeToggleListener6517() {
        if (toggleListenerBound) return
        toggleListenerBound = true
        btnToggle.setOnClickListener {
            val pendingNow = try { com.lifecyclebot.engine.BotService.isStartPending6517() } catch (_: Throwable) { false }
            val haltedNow = try {
                val svc = com.lifecyclebot.engine.BotService.instance
                val f = svc?.javaClass?.getDeclaredField("securityGuard")
                f?.isAccessible = true
                (f?.get(svc) as? com.lifecyclebot.engine.SecurityGuard)?.getCircuitBreakerState()?.isHalted ?: false
            } catch (_: Throwable) { false }
            val runningNow = try {
                com.lifecyclebot.engine.BotService.isRuntimeActive() ||
                    com.lifecyclebot.engine.BotRuntimeController.snapshot().runtimeActive
            } catch (_: Throwable) { false }
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "UI_RUNTIME_TOGGLE_TAP_6517",
                    "halted=$haltedNow running=$runningNow pending=$pendingNow enabled=${btnToggle.isEnabled} text=${btnToggle.text}",
                )
            } catch (_: Throwable) {}
            when {
                haltedNow -> {
                    try {
                        val svc = com.lifecyclebot.engine.BotService.instance
                        val f = svc?.javaClass?.getDeclaredField("securityGuard")
                        f?.isAccessible = true
                        (f?.get(svc) as? com.lifecyclebot.engine.SecurityGuard)?.clearHalt()
                    } catch (_: Exception) {}
                    vm.stopBot(source = "halt_reset", uiStopConfirmed = true)
                }
                runningNow || pendingNow -> {
                    val paperNow8521 = com.lifecyclebot.data.ConfigStore.load(applicationContext).paperMode
                    val title = if (pendingNow && !runningNow) "Cancel bot startup?" else "Stop the bot?"
                    val message = if (pendingNow && !runningNow) {
                        "This cancels the queued Start while persisted state is loading."
                    } else if (paperNow8521) {
                        "Stop bot halts scanning and trading and closes paper positions across all trading desks using current market prices.\n\n" +
                            "Positions without a valid current price remain open and visible. Their pending closes retry when the bot runs again."
                    } else {
                        "Stop bot: halts scanning and trading and keeps open positions (their exits resume when you start again).\n\n" +
                            "Stop & sell all: halts the bot and sells every open position back to SOL."
                    }
                    try {
                        AlertDialog.Builder(this)
                            .setTitle(title)
                            .setMessage(message)
                            .setPositiveButton(if (pendingNow && !runningNow) "Cancel start" else "Stop bot") { d, _ ->
                                d.dismiss(); vm.stopBotFromStopButton()
                            }
                            .setNegativeButton("Keep running", null)
                            .apply {
                                if (runningNow && !paperNow8521) setNeutralButton("Stop & sell all") { d, _ ->
                                    d.dismiss(); vm.stopBotAndSellAll7929()
                                }
                            }
                            .show()
                    } catch (_: Throwable) { vm.stopBotFromStopButton() }
                }
                else -> {
                    btnToggle.setTextIfChanged("Starting Bot…")
                    vm.startBot()
                }
            }
        }
    }

    private fun renderRuntimeBar(state: UiState, activeToken: TokenState?, cfg: BotConfig) {
        val serviceActive = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
        val runtimeActive = try { com.lifecyclebot.engine.BotRuntimeController.snapshot().runtimeActive } catch (_: Throwable) { false }
        val running = state.running || serviceActive || runtimeActive
        val startPending6517 = try { com.lifecyclebot.engine.BotService.isStartPending6517() } catch (_: Throwable) { false }
        val startFailure6517 = try { com.lifecyclebot.engine.BotService.startFailure6517() } catch (_: Throwable) { "" }
        val cb      = state.circuitBreaker

        val isHalted  = cb.isHalted
        val isPaused  = cb.isPaused && running
        val isRunning = running && !isHalted && !isPaused

        // V5.9.1497 — SPEC §1: throttle the runtime bar to max ~1 update/sec.
        // Start/Stop truth must NEVER be stale, so we bypass the throttle whenever
        // the critical run-state (running/halted/paused) changes — those render
        // immediately. Only redundant same-state repaints (the ANR-prone case where
        // a 1Hz tick re-runs the whole bar) are gated.
        run {
            val critical = (if (isRunning) 1 else 0) or (if (isHalted) 2 else 0) or
                (if (isPaused) 4 else 0) or (if (startPending6517) 8 else 0) or (if (startFailure6517.isNotBlank()) 16 else 0)
            val nowMs = System.currentTimeMillis()
            if (critical == lastRuntimeBarCriticalState &&
                lastRuntimeBarRenderMs > 0L &&
                nowMs - lastRuntimeBarRenderMs < 1_000L
            ) {
                return
            }
            lastRuntimeBarCriticalState = critical
            lastRuntimeBarRenderMs = nowMs
        }

        btnToggle.setTextIfChanged(when {
            isHalted -> "Halted — Tap to Reset"
            startPending6517 -> "Cancel Start"
            running  -> "Stop Bot"
            startFailure6517.isNotBlank() -> "Start Failed"
            else     -> "Start Bot"
        })
        val commandButtonBg = when {
            isHalted -> R.drawable.aate_command_button_halt
            startPending6517 -> R.drawable.aate_command_button_stop
            running  -> R.drawable.aate_command_button_stop
            else     -> R.drawable.aate_command_button_start
        }
        btnToggle.setBackgroundDrawableIfChanged(commandButtonBg, cachedDrawable(this, commandButtonBg))
        btnToggle.setTextColorIfChanged(white)

        // V5.0.6517 — idempotent safety call only. Functional wiring already
        // happened in bindViews(); rendering can never disable command authority.
        bindRuntimeToggleListener6517()
        btnToggle.isEnabled = true

        val dotKey = when {
            isHalted  -> R.drawable.dot_red
            isPaused  -> R.drawable.dot_bg
            isRunning -> R.drawable.dot_green
            else      -> R.drawable.dot_bg
        }
        statusDot.setBackgroundDrawableIfChanged(dotKey, cachedDrawable(this, dotKey))

        tvBotStatus.setTextIfChanged(when {
            isHalted  -> "HALT · ${cb.haltReason.take(40)}"
            startPending6517 -> "STARTING · loading persisted state off main thread"
            startFailure6517.isNotBlank() -> "START FAILED · ${startFailure6517.take(80)}"
            isPaused  -> "PAUSED · ${cb.pauseRemainingSecs}s  •  ${cb.consecutiveLosses} losses"
            running && activeToken?.signal in listOf("BUY","EXIT","SELL") ->
                "Signal: ${activeToken?.signal}  •  ${activeToken?.symbol ?: ""}"
            running   -> "Scanning  ${activeToken?.symbol ?: ""}  •  ${cb.consecutiveLosses} consec losses"
            else      -> "Bot stopped"
        })
        tvBotStatus.setTextColorIfChanged(when {
            isHalted -> AateUi.RED
            isPaused -> amber
            else     -> AateUi.TEXT_SECONDARY
        })

        tvMode.setTextIfChanged(when {
            cfg.paperMode        -> "PAPER"
            cb.dailyLossSol > 0  -> "LIVE -${"%.3f".format(cb.dailyLossSol)}◎"
            else                 -> "LIVE"
        })
        tvMode.setTextColorIfChanged(if (cfg.paperMode) amber else red)

        val mode = state.currentMode
        tvAutoMode.setTextIfChanged(mode.label)
        tvAutoMode.setTextColorIfChanged(mode.colour)

        // V5.0.6237 — PILOT LOG TICKER (LLM insight scrolling chat bar).
        // Ported forward from 6205 on top of the 6100 rollback base per
        // operator directive ("I like the llm insight scrolling chat bar
        // keep that"). Shows the newest SentienceOrchestrator reflection
        // as a one-line marquee ticker at the top of the main screen.
        try {
            val pilotTicker = findViewById<android.widget.TextView>(R.id.tvPilotTicker)
            if (pilotTicker != null) {
                val refl = com.lifecyclebot.engine.SentienceOrchestrator.latestReflection8144()  // V5.0.8144 — O(1), no deque copy on main
                if (refl != null && refl.monologue.isNotBlank()) {
                    val agoM = (System.currentTimeMillis() - refl.timestamp) / 60_000L
                    pilotTicker.setTextIfChanged("🧠 PILOT [${agoM}m ago] ${refl.monologue}")
                    pilotTicker.visibility = android.view.View.VISIBLE
                    pilotTicker.isSelected = true  // required for marquee scroll
                } else {
                    pilotTicker.visibility = android.view.View.GONE
                }
            }
        } catch (_: Exception) {}

        if (state.blacklistedCount > 0) {
            // V5.0.6261 — ANR FIX. Prior impl appended "  · BLK N" to
            // tvBotStatus EVERY UI tick, so the string grew unbounded:
            // "Bot running · BLK 5  · BLK 5  · BLK 5 ..." After ~100 ticks
            // the TextView held 2000+ chars and LineBreaker.nComputeLineBreaks
            // choked the main thread (op-report V5.0.6260 showed 19813ms
            // max frame gap, LineBreaker at the top of the ANR stack).
            // Now: idempotent single-append via a stripped-then-set pattern.
            val current = tvBotStatus.text?.toString().orEmpty()
            val stripped = current.substringBefore("  · BLK")
            tvBotStatus.setTextIfChanged("$stripped  · BLK ${state.blacklistedCount}")
        }
        // V5.9.1569 — this logger fired 111 times in 52m on the main thread.
        // Keep a low-rate heartbeat only; render truth is visible in UI/state anyway.
        val nowForensic = System.currentTimeMillis()
        if (nowForensic - lastRuntimeBarForensicMs >= 30_000L) {
            lastRuntimeBarForensicMs = nowForensic
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "MAIN_RUNTIME_BAR_RENDER",
                    "running=$running stateRunning=${state.running} serviceActive=$serviceActive runtimeActive=$runtimeActive button=${btnToggle.text}",
                )
            } catch (_: Throwable) {}
        }
    }

    private fun refreshTrustUiSnapshotAsync(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val cached = cachedTrustUiSnapshot
        if (!force && now - cached.updatedAtMs < TRUST_UI_REFRESH_MS) return
        if (!trustUiRefreshInFlight.compareAndSet(false, true)) return
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val snap = try {
                val scores = com.lifecyclebot.v4.meta.StrategyTrustAI.getAllTrustScores()
                val distrustPauses = scores.keys.count { strat ->
                    try { com.lifecyclebot.v4.meta.StrategyTrustAI.isQuarantined(strat) } catch (_: Throwable) { false }
                }
                val coachingCount = scores.values.count { rec ->
                    rec.trustLevel == com.lifecyclebot.v4.meta.TrustLevel.DISTRUSTED
                }
                val leaderboard = scores.values
                    .asSequence()
                    .filter { it.expectancy.isFinite() }
                    .sortedByDescending { it.expectancy }
                    .take(3)
                    .joinToString(" · ") { r ->
                        val ev = kotlin.math.round(r.expectancy * 100.0) / 100.0
                        "${r.strategyName} ${if (ev >= 0.0) "+" else ""}${ev}R"
                    }
                TrustUiSnapshot(
                    updatedAtMs = System.currentTimeMillis(),
                    distrustPauses = distrustPauses,
                    coachingCount = coachingCount,
                    leaderboardText = leaderboard,
                )
            } catch (_: Throwable) {
                cached.copy(updatedAtMs = System.currentTimeMillis())
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                cachedTrustUiSnapshot = snap
                trustUiRefreshInFlight.set(false)
            }
        }
    }

    // V5.9.1474 — P0 main-thread offload. Compute the watchlist partition/sort/cap
    // AND the open-positions sort/cap on Dispatchers.Default, then publish immutable
    // capped row lists for the binders to consume. This removes the TimSort + 500-item
    // partition (the dominant renderWatchlist/renderOpenPositions ANR) from Main.
    // Non-blocking: the binders read whatever snapshot is currently cached (instant),
    // this recompute publishes the next frame in the background. Always coherent,
    // never half-sorted, never stalls the loop.
    private fun precomputeMainRenderModelAsync(state: UiState) {
        if (!mainModelRefreshInFlight.compareAndSet(false, true)) return
        // Snapshot token refs NOW on the calling thread (cheap shallow copy) so the
        // Default worker never iterates the live mutable map.
        val tokensSnapshot: List<com.lifecyclebot.data.TokenState> =
            try { state.tokens.values.toList() } catch (_: Throwable) { emptyList() }
        val active = state.config.activeToken
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val wlResult: WatchlistModel = try {
                // ── Watchlist partition (was inline on Main) ──
                val shadowPhases = setOf(
                    "blocked", "dead", "dying", "rug_likely", "distribution", "distributing",
                    "safety_shadow", "blacklist_shadow", "idle_shadow", "stale_shadow",
                    "timeout_shadow", "wait_shadow", "flat_shadow", "low_liq_shadow",
                    "fresh_zero_liq_shadow", "phase_shadow", "shadow"
                )
                val activeTokens = ArrayList<com.lifecyclebot.data.TokenState>()
                val idleTokens = ArrayList<com.lifecyclebot.data.TokenState>()
                for (ts in tokensSnapshot) {
                    val phase = ts.phase.lowercase()
                    // V5.0.4566 — OPEN POSITION SURFACE PRESERVATION.
                    // Regression report: dashboard showed open slots but live bot rows
                    // disappeared from the active surface. The off-main partition was
                    // still allowed to classify a managed/open token as idle whenever
                    // phase landed in a shadow bucket or safety.isBlocked flipped true.
                    // That is backwards: open/pending/qty-held positions are management
                    // obligations first, scanner candidates second. Keep them active-
                    // visible so exits, holds, and operator visibility do not vanish.
                    val openOrManaged4566 = try {
                        ts.position.isOpen || ts.position.pendingVerify || ts.position.qtyToken > 1.0
                    } catch (_: Throwable) { false }
                    if (openOrManaged4566) activeTokens.add(ts)
                    else if (phase in shadowPhases || ts.safety.isBlocked) idleTokens.add(ts)
                    else activeTokens.add(ts)
                }
                // V5.0.4564 — pull/sort/cap probation on Dispatchers.Default, not
                // inside renderWatchlist() on Main. Keep only the tiny hot slice.
                val probationAll = try { com.lifecyclebot.engine.GlobalTradeRegistry.getProbationEntries() } catch (_: Throwable) { emptyList() }
                val probationVisible4564 = probationAll
                    .sortedWith(compareByDescending<com.lifecyclebot.engine.GlobalTradeRegistry.ProbationEntry> { it.additionalScanners.size }
                        .thenByDescending { it.currentPrice > it.priceAtAdd && it.priceAtAdd > 0.0 }
                        .thenByDescending { it.initialLiquidity }
                        .thenByDescending { it.addedAt })
                    .take(3)
                val activeVisible = activeTokens
                    .sortedWith(compareByDescending<com.lifecyclebot.data.TokenState> { it.mint == active }
                        .thenByDescending { it.position.isOpen }
                        .thenByDescending { it.entryScore }
                        .thenByDescending { it.lastV3Score ?: 0 }
                        .thenByDescending { it.lastLiquidityUsd })
                    .take(WATCHLIST_ROW_CAP)
                val idleVisible = idleTokens
                    .sortedWith(compareByDescending<com.lifecyclebot.data.TokenState> { it.lastLiquidityUsd })
                    .take(IDLE_ROW_CAP)
                val wlHash = (activeVisible.joinToString(",") { it.mint } + "|" +
                              idleVisible.joinToString(",") { it.mint } + "|" +
                              probationVisible4564.joinToString(",") { it.mint } + "|" +
                              activeTokens.size + "|" + idleTokens.size + "|" + probationAll.size).hashCode()
                WatchlistModel(
                    updatedAtMs = System.currentTimeMillis(),
                    activeVisible = activeVisible, idleVisible = idleVisible,
                    activeTotal = activeTokens.size, idleTotal = idleTokens.size,
                    probationVisible = probationVisible4564,
                    probationTotal = probationAll.size,
                    structuralHash = wlHash,
                )
            } catch (_: Throwable) {
                cachedWatchlistModel
            }
            val opResult: OpenPositionsModel6078 = try {
                // V5.0.6078 — source fix: build/sort/cap/exposure for Open Positions
                // off Main as part of the same immutable dashboard model. updateUi()
                // must never call buildUnifiedOpenPositions() synchronously while the
                // bot is running; that was the header/list mismatch + ANR source.
                val rawOpen8521 = buildUnifiedOpenPositions(state)
                val paperRows8521 = if (state.config.paperMode)
                    com.lifecyclebot.engine.truth.PaperPortfolioDisplay8521.snapshot8521(rawOpen8521, System.currentTimeMillis()) else emptyList()
                val byPositionId8521 = rawOpen8521.associateBy { it.position.positionId }
                val allOpen = if (state.config.paperMode) paperRows8521.mapNotNull { byPositionId8521[it.positionId] } else rawOpen8521
                // Counts, exposure and P&L are projections of these exact rows, never a same-count portfolio cache.
                val totalExposure = allOpen.sumOf { it.position.costSol }
                val totalUpnl = if (state.config.paperMode) paperRows8521.sumOf { it.pnlSol ?: 0.0 }
                    else allOpen.sumOf { token ->
                        val truth = com.lifecyclebot.engine.OpenPnlSanity.pricingTruth(
                            token, "MainActivity.precomputeTotalUpnl6636/${token.symbol}/${token.mint.take(8)}", emit = false,
                        )
                        if (truth.trusted) truth.pnlSol else 0.0
                    }
                val h = (allOpen.joinToString("|") { t ->
                    val p = t.position
                    "${t.mint}:${p.costSol}:${p.qtyToken}:${p.isPaperPosition}:${p.pendingVerify}"
                } + ":${allOpen.size}:${totalExposure}:${totalUpnl}").hashCode()
                OpenPositionsModel6078(
                    updatedAtMs = System.currentTimeMillis(),
                    paperMode8521 = state.config.paperMode,
                    allSorted = allOpen,
                    paperRows8521 = paperRows8521,
                    totalExposureSol = totalExposure,
                    totalUnrealizedSol = totalUpnl,
                    laneHeldExtra = countLaneHeldPositions(allOpen),
                    structuralHash = h,
                )
            } catch (_: Throwable) {
                cachedOpenPositionsModel6078
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                cachedWatchlistModel = wlResult
                cachedOpenPositionsModel6078 = opResult
                mainModelRefreshInFlight.set(false)
            }
        }
    }

    private fun liveRuntimeTokenCountForUi(): Int = try {
        // V5.9.1328 — ROOT FIX C: UI Watchlist (0) mismatch.
        // BotService.status.tokens is the in-memory TokenState map keyed by
        // tokens that have been *fully processed* this session. The real
        // watchlist (PumpPortal intakes, scanner-fed mints awaiting processing)
        // lives in GlobalTradeRegistry. Read from there so the dashboard
        // "Watchlist (N)" pill matches the bot's actual tracking footprint
        // (operator snapshot showed WL 0 while bot had watch=500).
        val registrySize = com.lifecyclebot.engine.GlobalTradeRegistry.size()
        val tokenMapSize = com.lifecyclebot.engine.BotService.status.tokens.size
        maxOf(registrySize, tokenMapSize)
    } catch (_: Throwable) { 0 }

    private fun liveFallbackActiveTokenForUi(cfg: BotConfig): TokenState? = try {
        val status = com.lifecyclebot.engine.BotService.status
        status.tokens[cfg.activeToken]
            ?: status.openPositions.maxByOrNull { it.position.entryTime }
            ?: status.tokens.values.asSequence()
                .filter { it.lastPrice > 0.0 || it.history.isNotEmpty() || it.history5m.isNotEmpty() || it.signal != "WAIT" }
                .maxByOrNull { maxOf(it.lastPriceUpdate, it.addedToWatchlistAt) }
            ?: status.tokens.values.maxByOrNull { it.addedToWatchlistAt }
    } catch (_: Throwable) { null }

    private fun runtimeUiTokensForDecisionLog(state: UiState): Collection<TokenState> {
        if (state.tokens.isNotEmpty()) return state.tokens.values
        val runtimeActive = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
        return if (runtimeActive || state.running) {
            try { com.lifecyclebot.engine.BotService.status.tokens.values.toList() } catch (_: Throwable) { emptyList() }
        } else emptyList()
    }

    private fun updateUi(state: UiState) {
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            mainUiActive = true
        }
        if (!mainUiActive || isFinishing || isDestroyed) {
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UPDATE_SKIPPED_INACTIVE", "active=$mainUiActive lifecycle=${lifecycle.currentState} finishing=$isFinishing destroyed=$isDestroyed") } catch (_: Throwable) {}
            return
        }
        val runtimeActiveForUi = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
        val forceForegroundRender = forceNextForegroundRender
        if (forceForegroundRender) {
            forceNextForegroundRender = false
            // V5.9.1171 — do not force-rebuild heavy dashboard panels when
            // returning to Main while the bot is active. 3138 ANR data shows
            // MainActivity.onCreate -> renderOpenPositions/buildTokenCard choking
            // the main thread; the runtime bar renders below first, and heavy
            // card/list refresh can wait for its normal throttle/hash path.
            if (!runtimeActiveForUi) {
                lastOpenPosRenderMs = 0L
                lastWatchlistRenderMs = 0L
                lastTradesRenderMs = 0L
                lastTreasuryRenderMs = 0L
                lastCryptoAltsRenderMs = 0L
                lastAiStatusRenderMs = 0L
                lastNetworkSigRenderMs = 0L
                lastCyclicPanelRenderMs = 0L
                last30DayRenderMs = 0L
                lastTileStatsRenderMs = 0L
                lastDecisionLogRenderMs = 0L
                lastOpenPosHash = -1
                lastTradesRenderHash = -1
                lastWatchlistRenderHash = -1
            } else {
                // V5.9.1314 — no chart suppression. Always paint (era-1000 behavior).
                runtimeChartSuppressedUntilMs = 0L
            }
        }
        val cfg = state.config
        val liveTokenCountForUi = if (runtimeActiveForUi || state.running) liveRuntimeTokenCountForUi() else 0
        val uiTokenCount = if (runtimeActiveForUi || state.running) maxOf(state.tokens.size, liveTokenCountForUi) else state.tokens.size
        val ts  = state.activeToken ?: if ((runtimeActiveForUi || state.running) && state.tokens.isEmpty()) liveFallbackActiveTokenForUi(cfg) else null
        val ws  = state.walletState
        if ((runtimeActiveForUi || state.running) && state.tokens.isEmpty() && liveTokenCountForUi > 0) {
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("MAIN_UI_LIVE_TOKEN_FALLBACK", "stateTokens=0 liveTokens=$liveTokenCountForUi active=${ts?.symbol ?: "none"}") } catch (_: Throwable) {}
        }
        refreshTrustUiSnapshotAsync(force = false)
        // V5.9.1474 — kick the off-thread partition/sort/cap. Non-blocking: the
        // binders below consume the previously-published immutable model. This is
        // the single point that feeds renderWatchlist + renderOpenPositions.
        precomputeMainRenderModelAsync(state)
        val displayedOpen8521 = openPositionsModelForMode8521(cfg.paperMode)

        // V5.9.1416 — reset the per-tick heavy-render budget at the start of each
        // pass. Caps synchronous panel re-inflation per frame; overflow defers.
        heavyRenderBudgetRemaining = HEAVY_RENDER_BUDGET_PER_TICK
        deferredHeavyRenderPending = false

        // V5.9.1168 — render runtime controls FIRST. The bot can be healthy
        // while heavy dashboard panels below are slow/stale; the Start/Stop
        // bar must never be left at XML default "Bot stopped".
        renderRuntimeBar(state, ts, cfg)

        // V5.9.1176 — restore real dashboard rendering while runtime is active.
        // 1173 overcorrected ANR mitigation by returning through a lightweight
        // path, leaving the operator with almost no data. Keep the stop/runtime
        // bar first, but continue into the throttled/hash-guarded dashboard below.

        // V5.9.29: refresh the live-readiness banner every UI tick
        renderReadiness()

        // ── wallet top bar ────────────────────────────────────────────
        when (ws.connectionState) {
            WalletConnectionState.CONNECTED -> {
                tvWalletDot.background   = cachedDrawable(this, R.drawable.dot_green)
                tvWalletShort.setTextIfChanged(ws.shortKey)
                tvWalletShort.setTextColor(white)
            }
            WalletConnectionState.ERROR -> {
                tvWalletDot.background   = cachedDrawable(this, R.drawable.dot_red)
                tvWalletShort.setTextIfChanged("Error")
                tvWalletShort.setTextColor(red)
            }
            else -> {
                tvWalletDot.background   = cachedDrawable(this, R.drawable.dot_bg)
                tvWalletShort.setTextIfChanged("Connect wallet")
                tvWalletShort.setTextColor(muted)
            }
        }

        // ── hero balance — canonical CASH in paper mode (V5.0.6616) ──
        //   V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR
        //   (operator directive Feb 2026: "Do NOT have one screen call
        //   36.3987 'Balance' and another screen call 65.4560 'Balance'.
        //   If all three hero cards are intended to mean spendable
        //   wallet balance, all three must display the SAME cashSol.")
        //   Legacy direct read `CanonicalCapitalAuthority6450.snapshot()` is retired;
        //   the subtitle explicitly labels this row as `PAPER · CASH`
        //   so the big number MUST bind to snapshot.cashSol. Equity is
        //   still surfaced in the contentDescription for screen readers.
        val config = state.config // V5.9.706 — use pre-loaded config from UiState (avoid AES-GCM decrypt on main thread)
        // V5.0.7045 §HERO_CASH_AUTHORITY — ONE atomic account snapshot for the
        // whole hero: cash, reserved, open market value, unrealized, realized,
        // fees, equity and the SOL/USD rate, all captured together under one
        // revision. Replaces the 6635 read whose non-RECONCILED path returned
        // `lastReconciled[mode]` — a snapshot frozen from an earlier tick —
        // with accountAvailable=true, which is the entire $986.20: 8.796 SOL at
        // 112.12, the cash this account held early in the session, while the
        // ledger and CapitalAuthority both read 616.1890.
        //
        // `solPx` used to be read here and never used; the rate now travels
        // inside the snapshot so the hero and its figures cannot be converted
        // at two different prices.
        val account7045 = if (config.paperMode) {
            try { com.lifecyclebot.engine.truth.HeroAccountSnapshot7045.read("MEME") } catch (_: Throwable) { null }
        } else null
        val accountRenderable7045 = account7045?.renderable == true
        // V5.0.6650 — hero MUST render the ledger-authoritative balance
        //   even when the forensic reconciler reports a delta.  Prior
        //   behaviour (V5.0.6640) blanked the whole hero as
        //   "ACCOUNTING ERROR / ACCOUNT UNAVAILABLE / RECONCILIATION
        //   FAILED" whenever ANY of cash/realized/openCost/qty deltas
        //   was > 1e-6 SOL — including startup WARMUP and normal
        //   journal-replay hydration windows.  The operator screenshot
        //   (Feb 2026, 53 open positions, $99 SOL in the header)
        //   showed a plausibly-healthy engine blanked into an error
        //   card.
        //
        //   Operator directive said "UI is a renderer only" — that
        //   means the hero renders LEDGER values (the authoritative
        //   commit-terminated numbers) and surfaces the reconciliation
        //   status as a warning badge below, NOT as a total blank.
        //   The forensic banner still fires; the ledger balance is
        //   still visible.  A FAILED reconcile is now a "reconciling"
        //   annotation, not a wealth-hiding gate.
        // V5.0.7258 — BALANCE means spendable CASH on every paper hero.
        // Markets and Crypto already bind their large balance figure to cash;
        // Main alone switched to totalEquitySol in 7045. With a legacy
        // cross-asset qty=1.000 row, that painted $9,757 while the other two
        // screens correctly painted ~$132 from the same account revision.
        // Equity remains available in the accessibility/account breakdown,
        // but it is not relabelled as spendable balance.
        // V5.0.7315 — LIVE headline is the whole wallet, not SOL alone. The
        // operator's wallet read A$47.66 while the hero read A$29.83: the
        // difference was every token the bot holds (TNSR, CAKE, XMR, POPCAT,
        // open positions). Tokens count at their observed price only if the
        // wallet saw them in the last 10 minutes; unpriced holdings are counted
        // and named, never valued by guess. Paper keeps its 7258 CASH headline.
        val liveTokens7315 = if (config.paperMode) null else liveHeldTokenValue7315()
        val balSol = if (config.paperMode) {
            if (accountRenderable7045) account7045!!.cashSol else 0.0
        } else {
            ws.solBalance + (liveTokens7315?.first ?: 0.0)
        }

        // V5.0.3871 — paper CASH vs EQUITY clarity.
        // V5.0.7258 — headline and subtitle both identify canonical CASH;
        // total equity remains in the detailed account description. The old subtitle simply said "PAPER MODE ◎ X",
        // while the green PnL line below is lifetime journal PnL. That mixed current
        // cash with lifetime realized PnL and made profitable runs look contradictory.
        // V5.0.6451 §WALLET_UI_SPLIT — pull the 5 canonical wallet
        // surfaces from CanonicalCapitalAuthority6450 so cash is never
        // conflated with equity, and expose them in contentDescription
        // for screen readers + operator dump. Full 5-tile visual layout
        // is a follow-up (requires activity_main.xml changes); this pass
        // gives the operator every canonical number in accessible text
        // and adds an emission label so the pipeline dump can quote it.

        // V5.0.7045 §9 — FAIL CLOSED. Paper mode with no renderable account
        // shows "--" and says why. It never falls back to legacy balance
        // arithmetic, a retained snapshot, prefs, or a wallet projection. A
        // frozen figure is worse than a dash: the dash cannot be mistaken for
        // the truth, and $986.20 was believed for an entire session.
        if (config.paperMode && !accountRenderable7045) {
            tvBalanceLarge.setTextIfChanged("--")
            tvBalanceUsd.setTextIfChanged("PAPER · ACCOUNT UNAVAILABLE")
            tvBalanceUsd.contentDescription =
                "Paper account snapshot unavailable. No balance is shown rather than a stale one."
        } else if (balSol > 0.001) {
            tvBalanceLarge.setTextIfChanged(compactHeroBalance(balSol))
            tvBalanceUsd.setTextIfChanged(
                // V5.0.7045 §4 — CASH in SOL, from the same snapshot and the
                // same revision as the equity headline above it.
                if (config.paperMode && account7045 != null)
                    "PAPER · CASH ${"%.4f".format(account7045.cashSol)} SOL"
                else liveHeroSubtitle7315(ws.solBalance, liveTokens7315)
            )
            tvBalanceUsd.contentDescription = if (config.paperMode && account7045 != null) {
                // §2 — every canonical field the operator named, one snapshot.
                "CASH ${"%.4f".format(account7045.cashSol)} SOL · " +
                    "RESERVED ${"%.4f".format(account7045.reservedSol)} SOL · " +
                    "OPEN_MV ${"%.4f".format(account7045.openMarketSol)} SOL · " +
                    "UNREALIZED ${"%.4f".format(account7045.unrealizedSol)} SOL · " +
                    "REALIZED ${"%.4f".format(account7045.realizedSol)} SOL · " +
                    "FEES ${"%.4f".format(account7045.feesSol)} SOL · " +
                    "EQUITY ${"%.4f".format(account7045.totalEquitySol)} SOL · " +
                    "SOL_USD ${"%.2f".format(account7045.solUsd)} · " +
                    "POSITIONS ${account7045.openPositions}"
            } else if (config.paperMode) {
                "Paper cash ${"%.4f".format(balSol)} SOL. Account unavailable until ledger hydration."
            } else "Live wallet ${"%.4f".format(balSol)} SOL total. ${liveHeroSubtitle7315(ws.solBalance, liveTokens7315)}."
            if (config.paperMode) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("WALLET_CASH_SURFACE_RENDERED_7258") } catch (_: Throwable) {}
            }
        } else if (!config.paperMode && ws.isConnected && ws.solBalance > 0) {
            // V5.0.6256 — MODE MIXING FIX AT SOURCE. Prior fallback used
            // ws.solBalance (LIVE wallet) whenever balSol dropped below
            // 0.001 SOL — INCLUDING in paper mode when all paper cash was
            // deployed into open positions. Operator saw "$76 SOL" (live)
            // stitched with "A$29.77" (a paper-mode remnant) and correctly
            // called it out as paper/live mixing on the display. Now the
            // ws.solBalance fallback ONLY fires when config.paperMode is
            // false (live mode) — paper mode always shows the paper cash
            // number even if that number is tiny/zero. One mode → one
            // wallet source, always.
            tvBalanceLarge.setTextIfChanged(compactHeroBalance(ws.solBalance))
            tvBalanceUsd.setTextIfChanged("LIVE")
            tvBalanceUsd.contentDescription = "Live wallet ${"%.4f".format(ws.solBalance)} SOL."
        } else {
            // V5.0.6256 — in paper mode, show 0.0 SOL if paper wallet is
            // empty rather than falling back to live wallet. In live mode,
            // show "—" if wallet is disconnected or empty.
            if (config.paperMode) {
                tvBalanceLarge.setTextIfChanged(compactHeroBalance(0.0))
            } else {
                tvBalanceLarge.setTextIfChanged("—")
            }
            tvBalanceUsd.setTextIfChanged(
                // V5.0.7045 — same snapshot as every other cash surface here.
                if (config.paperMode) "PAPER · CASH ${"%.4f".format(account7045?.cashSol ?: 0.0)} SOL" else "LIVE"
            )
        }

        // V5.0.6616 §HERO_BALANCE_RENDER + PARITY PROBE — every hero
        //   render emits one line the operator can grep across three
        //   screens (MEME/MARKETS/CRYPTO). The probe flags any surface
        //   whose displayed cash diverges from the journal-authoritative
        //   snapshot at render time, so divergence is counted at its
        //   causal origin (not merely reconciled later).
        if (config.paperMode && account7045 != null) {
            try {
                // V5.0.7045 §7 + §8 — RENDER INVARIANT. The hero declares what it
                // actually painted and which snapshot revision it came from, and
                // the authority asserts |ui - canonical| < 1e-6 on cash, equity
                // and realized. A render from legacy or fallback account
                // arithmetic is a counted divergence, not a silent one — the
                // $986.20 survived a whole session precisely because nothing on
                // the render path ever had to justify the figure it drew.
                val displayedCash7045 = if (accountRenderable7045) account7045.cashSol else 0.0
                val displayedEquity7045 = if (accountRenderable7045) account7045.totalEquitySol else 0.0
                val displayedRealized7045 = if (accountRenderable7045) account7045.realizedSol else 0.0
                com.lifecyclebot.engine.truth.HeroAccountSnapshot7045.recordRender(
                    "MEME", account7045, displayedCash7045, displayedEquity7045, displayedRealized7045,
                )
                com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                    .recordHeroRender("MEME", displayedCash7045, displayedEquity7045)
                // V5.0.7807 — HERO_JOURNAL_PARITY_FAIL_6616 root cause: the MEME
                // hero paints MARKED equity (CanonicalCapitalAuthority6450:
                // cash + marked openMV) while the 6616 snapshot is COST-BASIS
                // equity (cash + openCost), so every render with an open
                // position "failed" equity parity, and a non-renderable account
                // probed painted 0.0 against the real cash. Probe cash (the
                // directive's cross-hero invariant; same PaperCapitalAuthority6577
                // source) only when an account was actually painted; marked
                // equity is asserted by HeroAccountSnapshot7045.recordRender above.
                // Field Manual L39: a displayed mark is not executable value.
                if (accountRenderable7045) com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
                    .probeHeroBinding("MEME", displayedCash7045, account7045)

                // V5.0.7011 — feed the render's hero: curve, ring, rail, lanes.
                // Bound to the SAME canonical snapshot the figure above uses, so
                // the shape can never disagree with the number printed beside it.
                renderHeroShape7011(displayedEquity7045)
            } catch (_: Throwable) {}
        }

        // ── Live SOL Price ──────────────────────────────────────────────
        // V5.0.8418 — the header shows the observed rate or "$—", never a fabricated $85.
        val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()
        if (solPrice >= 10) {
            tvSolPrice.setTextIfChanged("$${solPrice.toInt()}")
        } else {
            tvSolPrice.setTextIfChanged("$—")
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val freshPrice = com.lifecyclebot.engine.WalletManager.getInstance(applicationContext).fetchSolPrice()
                    if (freshPrice >= 10) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            tvSolPrice.setTextIfChanged("$${"%.0f".format(freshPrice)}")
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        // V5.9.1248 — UNIFY DASHBOARD P&L WITH THE JOURNAL (source-of-truth).
        // Operator reported three different totals for the same P&L:
        //   dashboard +$10,627  ·  Journal +$10,394  ·  All-Traders +129.80 SOL.
        // Root cause: this header read pnl from WalletState.totalPnlSol — its
        // OWN counter, which drifted from the journal exactly like WalletState
        // .winRate did before V5.9.810 migrated the win% here. Now the big $
        // number reads TradeHistoryStore.getStatsCached().totalPnlSol
        // (= lifetimeRealizedPnlSol — the SAME value the Journal header sums),
        // so $ and win% trace to ONE source. V5.0.3871: the percent label is
        // explicitly paper-start/lifetime-journal based in paper mode; never derive
        // it from current cash, because cash excludes open deployed capital and may
        // be a different wallet epoch than the lifetime journal.
        val portfolioPerformance = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
            com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.PORTFOLIO,
            if (config.paperMode) "paper" else "live",
        )
        // V5.0.7045 §5 — realized comes from the SAME snapshot as cash and
        // equity. Null when the account is not renderable, so the line blanks
        // with the hero rather than quoting a figure the hero just refused.
        val authoritativePnl = if (config.paperMode) {
            if (accountRenderable7045) account7045!!.realizedSol else null
        } else {
            portfolioPerformance.realizedPnlSol
        }
        if (portfolioPerformance.trades > 0 && authoritativePnl != null) {
            tvPnlChange.setTextIfChanged(currency.format(authoritativePnl, showPlus = true))
            tvPnlChange.setTextColor(if (authoritativePnl >= 0) green else red)
            tvPnlChangePct.setTextIfChanged("ACCOUNT REALIZED · ${portfolioPerformance.winRate.toInt()}% PORTFOLIO WR")
            tvPnlChangePct.contentDescription =
                "Reconciled account realized P and L. Portfolio win rate ${portfolioPerformance.winRate.toInt()} percent."
        } else {
            tvPnlChange.setTextIfChanged("")
            tvPnlChangePct.setTextIfChanged("")
        }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.1312 — BACKGROUND HEAVY-RENDER GATE (ANR fix).
        // OPERATOR: Android "AATE isn't responding" dialog fired while the
        // user was in Messenger (app backgrounded) with the bot running.
        // Snapshot 3279: open=28 positions, localTokens=187. ANR top sites are
        // ALL MainActivity heavy renders — renderShitCoinPositions,
        // renderManipPositions, buildTokenCard, renderWatchlist sort,
        // renderTrades. Each updateUi pass rebuilds up to 24 watchlist cards +
        // 5 position panels (removeAllViews + Coil load() per card). At 28 open
        // positions that single pass is heavy enough to trip the ANR watchdog.
        //
        // V5.9.1314 — RESTORED era-1000/2000 always-render behavior. The 1199-1312
        // throttle stack (focus-skip, 60s chart suppression, low-cadence chart
        // cadence) made the dashboard feel frozen / "not trading". Those builds
        // never needed throttling because the bot loop is already decoupled and
        // these renders are setTextIfChanged-guarded. We always render the full
        // dashboard now; the only guard is the isFinishing/isDestroyed crash check
        // already applied at the top of this function.

        // V5.9.14: Symbolic Telemetry row — live mood/edge/risk/health
        try {
            val sc = com.lifecyclebot.engine.SymbolicContext
            val moodEmoji = when (sc.emotionalState) {
                "PANIC"    -> "PANIC"
                "FEARFUL"  -> "FEAR"
                "EUPHORIC" -> "EUPH"
                "GREEDY"   -> "GREED"
                else       -> "STATE"
            }
            val moodColor = when (sc.emotionalState) {
                "PANIC"    -> AateUi.RED
                "FEARFUL"  -> AateUi.AMBER
                "EUPHORIC" -> AateUi.GREEN
                "GREEDY"   -> AateUi.AMBER
                else       -> AateUi.PURPLE
            }
            findViewById<TextView>(R.id.tvSymHomeMood)?.text       = moodEmoji
            findViewById<TextView>(R.id.tvSymHomeMoodLabel)?.apply {
                text = sc.emotionalState
                setTextColor(moodColor)
            }
            findViewById<TextView>(R.id.tvSymHomeStats)?.text =
                "edge ${(sc.edgeStrength * 100).toInt()}%  " +
                "risk ${(sc.overallRisk * 100).toInt()}%  " +
                "health ${(sc.marketHealth * 100).toInt()}%"

            // V5.0.7011 — the same three numbers, promoted into the hero rail.
            // They were already computed here and buried in one 9sp run-on line
            // where nothing could be read at a glance; the render gives edge and
            // risk their own cells. Same authority, no second source, so the rail
            // and the strip can never disagree.
            findViewById<TextView>(R.id.tvHeroEdge)
                ?.setTextIfChanged("${(sc.edgeStrength * 100).toInt()}%")
            findViewById<TextView>(R.id.tvHeroRisk)
                ?.setTextIfChanged("${(sc.overallRisk * 100).toInt()}%")
        } catch (_: Exception) {}

        // V5.9.453: Brain Health pill + Ladder pill + Guards strip + Leaderboard.
        // Each block is fail-soft so a single broken refresh can't choke
        // the whole UI update path.
        try {
            val pill = findViewById<TextView>(R.id.tvBrainHealthPill)
            if (pill != null) {
                val d = com.lifecyclebot.engine.TradingCopilot.current()
                val ageMs = System.currentTimeMillis() - com.lifecyclebot.engine.TradingCopilot.lastUpdated()
                // Only surface once copilot has emitted at least one directive.
                if (com.lifecyclebot.engine.TradingCopilot.lastUpdated() > 0 && ageMs < 30L * 60_000L) {
                    val (label, color) = when (d.learningHealth) {
                        com.lifecyclebot.engine.TradingCopilot.LearningHealth.EXCELLENT -> "EXCELLENT" to AateUi.GREEN
                        com.lifecyclebot.engine.TradingCopilot.LearningHealth.STEADY    -> "STEADY"    to AateUi.TEXT_SECONDARY
                        com.lifecyclebot.engine.TradingCopilot.LearningHealth.DRIFTING  -> "DRIFTING"  to AateUi.AMBER
                        // V5.9.495z35 — never call our own layers POISONED.
                        // Show the coaching curriculum count instead so the
                        // operator sees we're tutoring, not dying.
                        com.lifecyclebot.engine.TradingCopilot.LearningHealth.POISONED  -> {
                            val count = try {
                                com.lifecyclebot.engine.CoachingCurriculum.count()
                            } catch (_: Throwable) { 0 }
                            (if (count > 0) "COACHING ($count)" else "COACHING") to AateUi.PURPLE
                        }
                    }
                    pill.setTextIfChanged(label)
                    pill.setTextColor(color)
                    pill.visibility = android.view.View.VISIBLE
                } else {
                    pill.visibility = android.view.View.GONE
                }
            }
        } catch (_: Exception) {}

        // V5.9.471 — TIER pill / Guards strip / Top-3 leaderboard are
        // ALL meme-trader specific (RunTracker30D, MemeLossStreakGuard,
        // StrategyTrustAI all read from the meme-only data store).
        // Operator: 'the tier information on the live readiness tab is
        // for memes only.' On Crypto / Markets tabs, hide them entirely
        // rather than show MEME numbers under those tabs and mislead the
        // user into thinking they're lane-specific. (When per-lane
        // ladders / guards exist they can render here; for now those
        // lanes don't have an equivalent system.)
        val isMemeTab = currentReadinessTab != "ALTS" && currentReadinessTab != "PERPS"

        try {
            val lp = findViewById<TextView>(R.id.tvLadderPill)
            if (lp != null) {
                if (!isMemeTab) {
                    lp.visibility = android.view.View.GONE
                } else {
                // V5.9.815 — flipped from RunTracker30D to TradeHistoryStore so
                // both halves of the card AND the Journal all agree byte-for-byte.
                // (V5.9.371 originally pinned to RunTracker30D to mirror 30-Day Proof
                // Run; V5.9.462 then aligned ladder pill to the same source so both
                // halves agreed. Now V5.9.809 mandate "journal is source of truth"
                // wins — the Journal source is TradeHistoryStore.getStatsCached().)
                val stats = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
                    com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME,
                )
                val trades = stats.trades
                val meaningful = stats.decisive
                val actual = stats.winRate
                val target = com.lifecyclebot.engine.QualityLadder.targetWrForTrades(trades)
                val tier = com.lifecyclebot.engine.QualityLadder.tier()
                val sizeMult = com.lifecyclebot.engine.QualityLadder.sizeMultiplier()
                val icon = when (tier) {
                    0    -> "T0"
                    1, 2 -> "T1"
                    3, 4 -> "T3"
                    else -> "T5"
                }
                // V5.9.495z32 — augment label with TierState so users can
                // see WHY a high tier is not "ready" (TIER_COUNT_UNLOCKED
                // vs PROFITABILITY_LOCKED vs STREAK_GUARD_ACTIVE).
                val streakBlocks = try {
                    com.lifecyclebot.engine.MemeLossStreakGuard.activeBlockCount()
                } catch (_: Throwable) { 0 }
                val tierStateSnap = com.lifecyclebot.engine.TierState.evaluate(
                    tierCount = tier,
                    tradeCount = trades,
                    winRatePct = actual,
                    targetWrPct = target,
                    streakBlocks = streakBlocks,
                )
                val statusSuffix = when {
                    trades < 5000 -> "LEARNING_OPEN"
                    tierStateSnap.isReady -> "READY"
                    com.lifecyclebot.engine.TierState.Status.STREAK_GUARD_ACTIVE in tierStateSnap.statuses -> "STREAK_GUARD"
                    com.lifecyclebot.engine.TierState.Status.PROFITABILITY_LOCKED in tierStateSnap.statuses -> "PROFITABILITY_LOCKED"
                    else -> "COUNT_UNLOCKED"
                }
                lp.text = "$icon TIER $tier · $statusSuffix · $trades trades · WR=${"%.1f".format(actual)}% " +
                    "(target ${"%.1f".format(target)}%) · size×${"%.2f".format(sizeMult)}"
                val color = when (tier) {
                    0    -> AateUi.TEXT_MUTED
                    1, 2 -> AateUi.AMBER
                    3, 4 -> AateUi.AMBER
                    else -> AateUi.RED
                }
                lp.setTextColor(color)
                lp.visibility = android.view.View.VISIBLE
                }
            }
        } catch (_: Exception) {}

        try {
            val gs = findViewById<TextView>(R.id.tvGuardsStrip)
            if (gs != null) {
                if (!isMemeTab) {
                    gs.visibility = android.view.View.GONE
                } else {
                val streakBlocks = try {
                    com.lifecyclebot.engine.MemeLossStreakGuard.activeBlockCount()
                } catch (_: Throwable) { 0 }
                // V5.9.1177 — StrategyTrustAI.getAllTrustScores() can walk large
                // maps and showed up in MainActivity ANR stacks. Render uses a
                // background-refreshed cache; the dashboard still displays data,
                // but updateUi no longer blocks on trust-score aggregation.
                val trustSnap = cachedTrustUiSnapshot
                val distrustPauses = trustSnap.distrustPauses
                val coachingCount = trustSnap.coachingCount
                // V5.9.495z42 P1 — surface recovery-lock + amount-violation counts.
                // Both locks block live sells; operator needs to see them at a
                // glance instead of digging through forensics.
                val recoveryLocks = try {
                    com.lifecyclebot.engine.sell.RecoveryLockTracker.lockedCount()
                } catch (_: Throwable) { 0 }
                val amountViolations = try {
                    com.lifecyclebot.engine.sell.SellAmountAuditor.lockedCount()
                } catch (_: Throwable) { 0 }
                // V5.9.755 — surface WR-Recovery state on the readiness card.
                // Operator screenshot 2026-05-15 02:58 — WR=29% (below phase
                // target × 0.85) but no visible indicator that the recovery
                // partial trigger had dropped to drive WR back up. Pull the
                // canonical status tag from WrRecoveryPartial.statusTag().
                val wrRecoveryTag = try {
                    // V5.9.797 — operator audit: pull the active-band badge (e.g. F@30%,
                    // M@25%, A@18%, with SIGNAL prefix when predictive escalated) instead of
                    // the stale hardcoded "@9%". When recovery is off the badge is empty.
                    // V5.9.1332 — main-thread ANR fix: route through UiSnapshotCache
                    // (2.5s TTL). Raw shortBadge() scans TradeHistoryStore on every
                    // updateUi() and was producing 1004ms freezes.
                    val short = com.lifecyclebot.ui.UiSnapshotCache.wrShortBadge()
                    if (short == "off") "" else "WR recovery $short"
                } catch (_: Throwable) { "" }

                if (streakBlocks == 0 && distrustPauses == 0 && coachingCount == 0 &&
                    recoveryLocks == 0 && amountViolations == 0 && wrRecoveryTag.isEmpty()) {
                    gs.setTextIfChanged("GUARDS · CLEAR" + appendDeferTile())
                    gs.setTextColor(AateUi.TEXT_MUTED)
                } else {
                    val parts = mutableListOf<String>()
                    if (streakBlocks > 0) parts += "$streakBlocks streak-block${if (streakBlocks == 1) "" else "s"}"
                    if (distrustPauses > 0) parts += "$distrustPauses cooling"
                    if (coachingCount > 0) parts += "$coachingCount coaching"
                    if (recoveryLocks > 0) parts += "$recoveryLocks recovery-lock${if (recoveryLocks == 1) "" else "s"}"
                    if (amountViolations > 0) parts += "$amountViolations amount-violation${if (amountViolations == 1) "" else "s"}"
                    if (wrRecoveryTag.isNotEmpty()) parts += wrRecoveryTag
                    gs.setTextIfChanged("GUARDS · " + parts.joinToString(" · ") + appendDeferTile())
                    gs.setTextColor(if (distrustPauses > 0 || streakBlocks > 0 || amountViolations > 0) AateUi.AMBER else AateUi.TEXT_SECONDARY)
                }
                gs.visibility = android.view.View.VISIBLE
                }
            }
        } catch (_: Exception) {}

        // V5.9.798 — operator audit: WR Recovery Heatmap mini-tile.
        // Renders 5 coloured blocks showing rolling-50 WR slices (newest on
        // the left, oldest on the right). Each block is independently
        // green / amber / red based on that slice's WR vs phase target.
        // Lets the operator see at a glance whether the bot is actively
        // improving, drifting, or already deep in a hole — exactly the
        // 'no more 1469-trade screenshots wondering whether anything's
        // happening' visibility they asked for.
        try {
            val heatmap = findViewById<TextView>(R.id.tvWrHeatmap)
            if (heatmap != null) {
                if (!isMemeTab) {
                    heatmap.visibility = android.view.View.GONE
                } else {
                    renderWrRecoveryHeatmap(heatmap)
                }
            }
        } catch (_: Exception) {}

        try {
            val lb = findViewById<TextView>(R.id.tvStrategyLeaderboard)
            if (lb != null) {
                if (!isMemeTab) {
                    lb.visibility = android.view.View.GONE
                } else {
                val txt = cachedTrustUiSnapshot.leaderboardText
                if (txt.isBlank()) {
                    lb.visibility = android.view.View.GONE
                } else {
                    lb.setTextIfChanged("TOP-3 · $txt")
                    lb.visibility = android.view.View.VISIBLE
                }
                }
            }
        } catch (_: Exception) {}

        // V5.9.320: COPILOT COACHING RIBBON — surface the live life-coach
        // directive on the home screen so the user can SEE the AI thinking.
        // Hidden when no trades observed yet OR mood is plain NORMAL with
        // no advisory; shown whenever Copilot is actively steering.
        try {
            val ribbon = findViewById<TextView>(R.id.tvCopilotRibbon)
            val d = com.lifecyclebot.engine.TradingCopilot.current()
            val ageMs = System.currentTimeMillis() - com.lifecyclebot.engine.TradingCopilot.lastUpdated()
            val moodIcon = when (d.mood) {
                com.lifecyclebot.engine.TradingCopilot.TradeMood.EMERGENCY_BRAKE -> "HALT"
                com.lifecyclebot.engine.TradingCopilot.TradeMood.PROTECT          -> "RISK"
                com.lifecyclebot.engine.TradingCopilot.TradeMood.AGGRESSIVE_HUNT  -> "HUNT"
                else -> "NAV"
            }
            val show = ageMs in 0..(15 * 60_000L) &&
                       (d.mood != com.lifecyclebot.engine.TradingCopilot.TradeMood.NORMAL ||
                        d.regime == "RUNNER_MARKET" ||
                        d.learningHealth == com.lifecyclebot.engine.TradingCopilot.LearningHealth.POISONED)
            if (ribbon != null) {
                if (show) {
                    val moodColor = when (d.mood) {
                        com.lifecyclebot.engine.TradingCopilot.TradeMood.EMERGENCY_BRAKE -> 0xFF7F1D1D.toInt() // dark red
                        com.lifecyclebot.engine.TradingCopilot.TradeMood.PROTECT          -> 0xFF78350F.toInt() // dark amber
                        com.lifecyclebot.engine.TradingCopilot.TradeMood.AGGRESSIVE_HUNT  -> 0xFF064E3B.toInt() // dark green
                        else -> 0xFF3730A3.toInt() // indigo
                    }
                    ribbon.setBackgroundColor(moodColor)
                    ribbon.setTextIfChanged("$moodIcon Copilot · ${d.mood.name.replace('_', ' ')} · ${d.regime} · ${d.advice}")
                    ribbon.visibility = android.view.View.VISIBLE
                } else {
                    ribbon.visibility = android.view.View.GONE
                }
            }
        } catch (_: Exception) {}

        // ── Treasury + ScalingMode tier ──────────────────────────────
        // V4.0: Show PAPER TREASURY balance from CashGenerationAI when in paper mode
        // This ensures paper mode shows the correct simulated treasury balance
        try {
            val isPaper = cfg.paperMode
            val trs: Double
            val trsUsd: Double
            var tierUsd7294 = -1.0

            // V5.6.20: Get SOL price with fallback to prevent $0 display bug
            val solPrice = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice.takeIf { it > 0 }
                ?: ws.solPriceUsd.takeIf { it > 0 }
                ?: 130.0  // Reasonable fallback if all else fails

            if (isPaper) {
                // V5.0.6596 §TREASURY_CAPITAL_AUTHORITY — operator directive Feb 2026:
                //   > "Remove legacy/local/isolated Treasury wallet state.
                //   >  PAPER: Treasury uses canonical PaperCapitalAuthority/
                //   >  CapitalAuthority. All meme lanes, Treasury, sizing and
                //   >  UI must consume the same mode-specific capital snapshot."
                // Snapshot 6595: Tier=None, Next=\$100 while canonical
                // paper cash=1.8741 SOL, total equity=11.5057 SOL, growth
                // system equity=\$1,191.06. The pre-6596 code read
                // TreasuryManager.treasurySol which is the accumulated 70/30
                // profit-split sub-allocation, not the actual wallet equity.
                // The tier ladder is designed against \$50 -> \$1M wallet
                // growth, so it must be measured against canonical total
                // equity, not the treasury sub-account. If canonical is
                // unavailable, fall back to the legacy counter.
                //
                // V5.0.7292 — operator: "one moment it's 5k the next it's $30".
                // Whenever the unified snapshot was momentarily not RECONCILED
                // (mid-reconcile, every few seconds) this fell back to the legacy
                // TreasuryManager.treasurySol sub-account (~0.25 SOL), then back
                // to equity (~40 SOL) on the next repaint. Paper never shows the
                // sub-account now: the last reconciled equity holds until the
                // next reconciled read, and before the first one the capital
                // authority's own equity is used.
                val canonicalPaperEquitySol6596 = try {
                    val snap = com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("TREASURY_TIER")
                    if (snap.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.RECONCILED) snap.equitySol else 0.0
                } catch (_: Throwable) { 0.0 }
                if (canonicalPaperEquitySol6596 > 0.0) lastReconciledTreasuryEquitySol7292 = canonicalPaperEquitySol6596
                // V5.0.7294 — operator: "treasury lane is purely to help build
                // the treasury balance". The tile's AMOUNT is the treasury
                // (TreasuryManager.treasurySol); the TIER ladder stays on wallet
                // equity, which is what the milestones are defined against.
                // 7292 had pinned the amount to equity — the wrong one of the two.
                trs = com.lifecyclebot.engine.TreasuryManager.treasurySol.coerceAtLeast(0.0)
                trsUsd = trs * solPrice
                val tierEquitySol7294 = when {
                    canonicalPaperEquitySol6596 > 0.0 -> canonicalPaperEquitySol6596
                    lastReconciledTreasuryEquitySol7292 > 0.0 -> lastReconciledTreasuryEquitySol7292
                    else -> try {
                        com.lifecyclebot.engine.truth.CanonicalCapitalAuthority6450.snapshot().totalEquitySol.coerceAtLeast(0.0)
                    } catch (_: Throwable) { 0.0 }
                }
                tierUsd7294 = tierEquitySol7294 * solPrice
            } else {
                // V5.0.6687 — live Treasury tile must use the same capped on-chain
                // authority as sizing/WalletActivity, never the persisted raw ledger.
                val liveWalletForTreasury6687 = ws.solBalance.takeIf { it > 0.0 }
                    ?: try { com.lifecyclebot.engine.BotService.status.walletSol.coerceAtLeast(0.0) } catch (_: Throwable) { 0.0 }
                trs = com.lifecyclebot.engine.TreasuryManager.effectiveLockedSol(liveWalletForTreasury6687, isPaperMode = false)
                trsUsd = trs * solPrice
            }

            // V5.6.21: Calculate milestone tier DYNAMICALLY based on actual treasury USD value
            // This fixes the issue where paper mode showed "Max tier reached" with only $780
            val milestones = com.lifecyclebot.engine.TreasuryManager.MILESTONES
            var currentTierIdx = -1
            val ladderUsd7294 = if (tierUsd7294 >= 0.0) tierUsd7294 else trsUsd
            for ((idx, m) in milestones.withIndex()) {
                if (ladderUsd7294 >= m.thresholdUsd) {
                    currentTierIdx = idx
                }
            }

            val tier = if (currentTierIdx >= 0) milestones[currentTierIdx].label else "None"
            val nextMilestone = milestones.getOrNull(currentTierIdx + 1)
            val nextUsd = nextMilestone?.thresholdUsd ?: 0.0
            val modeLabel = if (isPaper) " [PAPER]" else ""

            // Update BOTH old and new treasury views (new views have "2" suffix)
            val tierText = if (ladderUsd7294 > 0.0 && currentTierIdx >= 0) "Tier: $tier$modeLabel" else "Tier: None$modeLabel"
            val amountText = if (trs > 0.001) "${"%.3f".format(trs)} SOL  ($${"%.0f".format(trsUsd)})" else "0.000 SOL"
            val nextText = when {
                nextUsd > 0 -> "Next: $${"%,.0f".format(nextUsd)}"
                ladderUsd7294 > 0 -> "Max tier reached"
                else        -> "First: $500"
            }

            // Old views (hidden but keeping for compatibility)
            findViewById<android.widget.TextView?>(R.id.tvTreasuryTier)?.text = tierText
            findViewById<android.widget.TextView?>(R.id.tvTreasuryAmount)?.text = amountText
            findViewById<android.widget.TextView?>(R.id.tvTreasuryNext)?.text = nextText

            // New visible views (V5.6.8 moved section)
            findViewById<android.widget.TextView?>(R.id.tvTreasuryTier2)?.text = tierText
            findViewById<android.widget.TextView?>(R.id.tvTreasuryAmount2)?.text = amountText
            findViewById<android.widget.TextView?>(R.id.tvTreasuryNext2)?.text = nextText
        } catch (_: Exception) {}

        // ── bot status card ───────────────────────────────────────────
        tvTokenName.setTextIfChanged(ts?.symbol?.ifBlank { "Scanning $uiTokenCount tokens" }
            ?: if (state.running || runtimeActiveForUi) "Scanning $uiTokenCount tokens" else "No token selected")

        // Load token logo from DexScreener
        if (ts != null) {
            val heroLogoUrl = ts.logoUrl.ifBlank { "https://cdn.dexscreener.com/tokens/solana/${ts.mint}.png" }
            ivTokenLogo.load(heroLogoUrl) {
                crossfade(true)
                placeholder(tokenPlaceholderDrawable())
                error(tokenPlaceholderDrawable())
                allowHardware(false)
                transformations(CircleCropTransformation())
            }
        } else {
            ivTokenLogo.setImageResource(R.drawable.ic_token_placeholder)
        }

        val ageMins = if (ts != null && ts.history.isNotEmpty()) {
            (System.currentTimeMillis() - ts.history.first().ts) / 60_000.0
        } else -1.0

        // V3.2: Show ACTUAL trading mode from MarketStructureRouter instead of simple age label
        val modeLabel = if (ts != null) {
            if (runtimeActiveForUi) {
                when {
                    ageMins < 0  -> ""
                    ageMins <= 15 -> " · FRESH"
                    else         -> " · RANGE"
                }
            } else try {
                val classification = com.lifecyclebot.v3.modes.MarketStructureRouter.classify(ts)
                " · ${classification.mode.emoji} ${classification.mode.label}"
            } catch (_: Exception) {
                when {
                    ageMins < 0  -> ""
                    ageMins <= 15 -> " · FRESH"
                    else         -> " · RANGE"
                }
            }
        } else ""
        tvTokenPhase.setTextIfChanged("${ts?.phase ?: "—"}$modeLabel")

        val sig = ts?.signal ?: "WAIT"
        tvSignalChip.setTextIfChanged(sig)
        val (sigBg, sigColor) = when {
            sig == "BUY" ->
                R.drawable.chip_green_bg to green
            sig in listOf("SELL", "EXIT") ->
                R.drawable.chip_red_bg to red
            sig in listOf("WAIT_BUILDING", "WAIT_PULLBACK", "WAIT_CONFIRM", "WAIT_COOLING") ->
                R.drawable.chip_neutral_bg to amber
            else ->
                R.drawable.chip_neutral_bg to muted
        }
        tvSignalChip.background = cachedDrawable(this, sigBg)
        tvSignalChip.setTextColor(sigColor)

        tvPrice.setTextIfChanged(if (ts?.lastPrice != null && ts.lastPrice > 0) currency.formatPrice(ts.lastPrice) else "—")
        // Show market cap with FDV fallback
        val mcapValue = ts?.lastMcap?.takeIf { it > 0 } ?: ts?.lastFdv?.takeIf { it > 0 } ?: 0.0
        tvMcap.setTextIfChanged(mcapValue.fmtMcap())
        tvPosition.text = when {
            ts?.position?.isOpen == true -> "● OPEN"
            else                         -> "FLAT"
        }
        tvPosition.setTextColor(if (ts?.position?.isOpen == true) green else muted)

        // Animated progress bars
        animateProgress(pbEntry, ts?.entryScore?.toInt() ?: 0)
        animateProgress(pbExit, ts?.exitScore?.toInt() ?: 0)
        animateProgress(pbVol, ts?.meta?.volScore?.toInt() ?: 0)
        animateProgress(pbPress, ts?.meta?.pressScore?.toInt() ?: 0)
        tvEntryVal.setTextIfChanged("${ts?.entryScore?.toInt() ?: 0}")
        tvExitVal.setTextIfChanged("${ts?.exitScore?.toInt()  ?: 0}")
        tvVolVal.setTextIfChanged("${ts?.meta?.volScore?.toInt()   ?: 0}")
        tvPressVal.setTextIfChanged("${ts?.meta?.pressScore?.toInt() ?: 0}")

        // ── chart ─────────────────────────────────────────────────────
        // V5.9.1199 — chart paint is UI-only and expensive. While runtime is
        // active, rebuild/append at low cadence unless the selected token changed.
        // V5.9.1314 — RESTORED era-1000 chart behavior: token changed → rebuild,
        // else price moved → append. No suppression / cadence throttle (that stack
        // made the chart look frozen). MPAndroidChart appends are cheap.
        val nowChartMs = System.currentTimeMillis()
        if (ts != null && ts.mint != lastChartTokenMint) {
            // Clear and rebuild chart from history for new token
            chartEntries.clear()
            chartIdx = 0f
            lastChartTokenMint = ts.mint

            // Build chart from historical candles
            synchronized(ts.history) {
                val historyList = ts.history.takeLast(100)
                for (candle in historyList) {
                    if (candle.priceUsd > 0) {
                        chartEntries.add(Entry(chartIdx++, candle.priceUsd.toFloat()))
                    }
                }
            }

            // Update chart display
            if (chartEntries.isNotEmpty()) {
                val ds = LineDataSet(chartEntries, "").apply {
                    color           = purple
                    lineWidth       = 1.8f
                    setDrawCircles(false)
                    setDrawValues(false)
                    setDrawFilled(true)
                    fillColor       = purple
                    fillAlpha       = 30
                    mode            = LineDataSet.Mode.CUBIC_BEZIER
                }
                priceChart.data = LineData(ds)
                priceChart.invalidate()
                lastChartRenderMs = nowChartMs
                lastChartRenderedPrice = ts.lastPrice
            }

            // V5.6: Update DexScreener-style chart metrics
            updateCandleChart(ts)
            updateChartMetrics(ts)
        } else if (ts?.lastPrice != null && ts.lastPrice > 0) {
            // Append new price point
            appendChart(ts.lastPrice)
            updateCandleChart(ts)  // V5.8.0: keep candle chart in sync
            lastChartRenderMs = nowChartMs
            lastChartRenderedPrice = ts.lastPrice

            // V5.6: Update metrics on each tick
            updateChartMetrics(ts)
        } else if (state.running || runtimeActiveForUi) {
            // V5.9.1314 — always show the scanning placeholder (era-1000 behavior).
            priceChart.setNoDataText("Scanning $uiTokenCount tokens — chart auto-fills when the next priced token is evaluated")
            candleChart.setNoDataText("Scanning $uiTokenCount tokens — no selected token candle stream yet")
        }

        // ── Quick Stats Bar ─────────────────────────────────────────
        // FIX: ALWAYS use TradeHistoryStore as PRIMARY source for persisted stats
        // In-memory trades supplement but don't replace persistent storage
        try {
            val now = System.currentTimeMillis()
            val twentyFourHoursAgo = now - (24 * 60 * 60 * 1000L)

            // ═══════════════════════════════════════════════════════════════════
            // USE PERSISTED JOURNAL DATA ONLY
            //
            // The journal (TradeHistoryStore) is the source of truth for stats.
            // Stats are calculated from ALL stored trades, not just 24h.
            // Data persists across app restarts and is never auto-cleared.
            // ═══════════════════════════════════════════════════════════════════
            // V5.0.6084 — DASHBOARD/JOURNAL PARITY.
            // Operator screenshot 2026-07-04: main dashboard showed 35 trades / 20% WR
            // while the Trade Journal showed raw persisted journal totals (581 rows,
            // 53% WR). This panel is the main UI promise, not the strategy-clean
            // report card, so it must mirror the Journal header byte-for-byte. Keep
            // StrategyTruthLedger-clean stats for reports/diagnostics; do not mux them
            // into the dashboard headline and make the app look like two bots.
            val portfolioMode = if (getSharedPreferences("bot_config", MODE_PRIVATE).getBoolean("paper_mode", true)) "paper" else "live"
            val portfolioStats = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
                com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.PORTFOLIO,
                portfolioMode,
            )
            // V5.9.355 — Pull meme WR + W/L/S from RunTracker30D so the hero
            // tile matches the 30-Day Proof card byte-for-byte. User report:
            // "the meme coin 30 day is at 26% the livereadiness is drawing
            // wrong data!!!" Different isLoss/isScratch thresholds between
            // TradeHistoryStore and RunTracker30D were painting 20% vs 26%
            // on the same meme data. RunTracker30D is the proof-run source
            // of truth so we align everything to it.
            // 24H trades from persisted journal
            // V5.9.386 — On MEME tab, match the 30-Day Proof Run card byte-for-byte:
            // use RunTracker30D.totalTrades (same field the card shows) so the
            // top-bar number aligns with the card directly below it. Prior
            // 24h-window source always drifted from the 30-day cumulative count.
            //
            // V5.9.809 — operator mandate: headline number must match Journal
            // (source of truth) regardless of which tab is active. Tabs are
            // for drill-down on the per-lane Live Readiness tiles BELOW.
            // The top-bar is now the cross-lane journal total — same numbers
            // shown when you open the Trade Journal screen.
            val topBarTradeCount = portfolioStats.trades
            // V5.0.6068 — UI STICKINESS: prevent tiles from flashing "0" during
            // initial load or transient store misses (operator P0: "all blank",
            // "main ui isnt locking the data display"). Only display the count
            // when it is a real, positive value. If the store returns 0 while
            // the app is still warming up, keep whatever value was previously
            // displayed instead of replacing with "0".
            if (topBarTradeCount > 0) {
                tvStats24hTrades.setTextIfChanged("$topBarTradeCount")
            } else {
                // Only overwrite with 0 if we currently show nothing meaningful.
                val cur = tvStats24hTrades.text?.toString()?.trim() ?: ""
                if (cur.isEmpty() || cur == "—" || cur == "-") tvStats24hTrades.setTextIfChanged("—")
            }

            // Win rate: Use RunTracker30D meme-trader-specific WR.
            // V5.9.649 — fix data pollution where MEME tab showed e.g. "20%"
            // while the W/L/S subline read "0W 0L 0S". Operator screenshot:
            // "20% winrate?. it hasnt made a single trade in the memetrader
            // yet so that is wrong." The bug was a fallback to
            // persistedStats.winRate24h (TradeHistoryStore 24h-window WR
            // including ALL traders) when meme-decisive was 0. That stale
            // historical/cross-trader % bled into the meme tile and
            // contradicted its own subline. Fix: on MEME tab, never fall
            // through to persistedStats — show 0 so the headline number
            // matches the W/L/S subline byte-for-byte. Other tabs unchanged.
            // V5.9.809 — operator mandate: 'journal win rate (source of truth)
            // shows 22%. 30day and main ui show much much less.' The headline
            // WR was filtered to per-lane data when a tab was active, which
            // contradicted the cross-lane Journal. Operator wants the BIG
            // number on top to match the Journal byte-for-byte. Now we read
            // TradeHistoryStore.winRate (lifetime cross-lane, same source the
            // Journal reads) and show it as the headline regardless of tab.
            // Per-lane Live Readiness tiles below still display their own
            // lane-specific WR for drill-down (those are correct in context).
            val winRate = if (portfolioStats.trades >= 1) portfolioStats.winRate.toInt() else 0

            // V5.0.6068 — UI STICKINESS: don't overwrite an already-displayed
            // WR with "0%" when the store transiently returns 0 trades. Keep
            // the last shown value until we have a real read.
            if (portfolioStats.trades >= 1) {
                tvStatsWinRate.setTextIfChanged("$winRate%")
            } else {
                val cur = tvStatsWinRate.text?.toString()?.trim() ?: ""
                if (cur.isEmpty() || cur == "—%" || cur == "-%") tvStatsWinRate.setTextIfChanged("—%")
            }
            tvStatsWinRate.setTextColor(when {
                winRate >= 60 -> green
                winRate >= 40 -> amber
                winRate > 0 -> red
                else -> muted  // Show muted for 0% (no data)
            })

            // V5.9.266 — W/L/S 3-bucket pill below the WR tile.
            // The WR % alone hides the scratch-bleed (53% of trades land
            // between -2% and +0.5% — pure fee bleed). This sub-line gives
            // the user the full truth at a glance.
            try {
                val parent = tvStatsWinRate.parent as? android.widget.LinearLayout
                if (parent != null) {
                    val tag = "wls_subline"
                    var sub = parent.findViewWithTag<TextView>(tag)
                    if (sub == null) {
                        sub = TextView(this).apply {
                            this.tag = tag
                            textSize = 9f
                            setPadding(0, (2 * resources.displayMetrics.density).toInt(), 0, 0)
                        }
                        parent.addView(sub)
                    }
                    // V5.9.809 — operator mandate: W/L/S subline matches Journal
                    // cross-lane truth, not per-lane RunTracker30D. Headline,
                    // WR, and subline now all agree byte-for-byte with the
                    // Trade Journal screen.
                    val w = portfolioStats.wins
                    val l = portfolioStats.losses
                    val s = portfolioStats.scratches
                    val totalNonScratch = w + l
                    val rawWr = if (totalNonScratch > 0) w * 100.0 / totalNonScratch else 0.0
                    val totalAll = w + l + s
                    val effectiveWr = if (totalAll > 0) w * 100.0 / totalAll else 0.0
                    sub.setTextIfChanged("${w}W ${l}L ${s}S")
                    sub.setTextColor(when {
                        // Scratch share warning — paint the sub-line amber when
                        // > 40% of trades are scratches (fee bleed dominant).
                        s > 0 && totalAll > 0 && s.toDouble() / totalAll > 0.40 -> amber
                        rawWr >= 50 -> green
                        rawWr >= 30 -> amber
                        else -> muted
                    })
                    sub.contentDescription =
                        "Pure WR ${"%.1f".format(rawWr)}% • Effective ${"%.1f".format(effectiveWr)}% (incl scratches)"

                    // ═══════════════════════════════════════════════════════════
                    // V5.9.746 — operator readability fix. The bare "32% WR"
                    // pill is hard to map to action: how far am I from 50%?
                    // and am I actually losing money or is my avg win covering
                    // the loss frequency? Two extra grey sublines below the
                    // W/L/S row solve this:
                    //   • Line 2: "need +N W → 50%"   (concrete distance gap)
                    //   • Line 3: "EV +X% / trade"    (true profitability)
                    // EV = (winRate * avgWin% + lossRate * avgLoss%) — the
                    // expected return per trade given your current win/loss
                    // rates AND your current avg win/loss sizes. This is the
                    // number that actually decides go-live, not bare WR.
                    val gapTag = "wls_gap_subline"
                    var gapSub = parent.findViewWithTag<TextView>(gapTag)
                    if (gapSub == null) {
                        gapSub = TextView(this).apply {
                            this.tag = gapTag
                            textSize = 8f
                            setPadding(0, (1 * resources.displayMetrics.density).toInt(), 0, 0)
                        }
                        parent.addView(gapSub)
                    }
                    if (totalNonScratch > 0 && rawWr < 50.0) {
                        // Solve for delta wins x such that (w+x)/(w+l+x) >= 0.50.
                        // → x >= l - w  (when l > w). When w >= l, gap is 0.
                        val winsNeeded = (l - w).coerceAtLeast(0)
                        gapSub.setTextIfChanged(if (winsNeeded > 0) "need +${winsNeeded}W → 50%" else "AT TARGET")
                        gapSub.setTextColor(muted)
                        gapSub.visibility = android.view.View.VISIBLE
                    } else {
                        gapSub.visibility = android.view.View.GONE
                    }

                    val evTag = "wls_ev_subline"
                    var evSub = parent.findViewWithTag<TextView>(evTag)
                    if (evSub == null) {
                        evSub = TextView(this).apply {
                            this.tag = evTag
                            textSize = 8f
                            setPadding(0, (1 * resources.displayMetrics.density).toInt(), 0, 0)
                        }
                        parent.addView(evSub)
                    }
                    // Realized SOL per accounted position uses the same money and population as PF.
                    val realized8163 = portfolioStats.realizedPnlSol
                    if (portfolioStats.trades >= 5 && realized8163 != null && realized8163.isFinite()) {
                        val meanSol8163 = realized8163 / portfolioStats.trades
                        val sign = if (meanSol8163 >= 0) "+" else ""
                        evSub.setTextIfChanged("Avg ${sign}${"%.5f".format(meanSol8163)} SOL / position")
                        evSub.setTextColor(if (meanSol8163 >= 0.0) green else red)
                        evSub.visibility = android.view.View.VISIBLE
                    } else {
                        evSub.visibility = android.view.View.GONE
                    }
                }
            } catch (_: Exception) { /* never crash on UI sub-injection */ }

            // ═══════════════════════════════════════════════════════════════════
            // OPEN POSITIONS COUNT
            // V5.0.8163 — bot-managed positions and host/manual inventory are different populations.
            val unifiedListSize = displayedOpen8521.allSorted.size
            val heldSet = try { com.lifecyclebot.engine.HostWalletTokenTracker.getActuallyHeldMints() } catch (_: Throwable) { emptySet<String>() }
            val managedOpenCount = unifiedListSize
            tvStatsOpenPos.text = managedOpenCount.toString()
            tvStatsOpenPos.contentDescription = "Displayed $portfolioMode positions across ${if (cfg.paperMode) "all paper desks" else "the Solana portfolio"}"
            tvStatsOpenPos.setTextColor(if (managedOpenCount > 0) purple else muted)
            // V5.0.6252 — OPEN COUNT DIAGNOSTIC (rate-limited by V5.0.6254).
            // Operator saw OPEN=18 pre-repaint and OPEN=0 post-repaint;
            // between-paint closes are legitimate but the divergence-source
            // wasn't observable. Original impl ran on every dashboard paint —
            // each dashboard paint iterated HostWalletTokenTracker.positions
            // AND TokenLifecycleTracker.records (both O(n) over up to 38k
            // mints). ANR storm ensued. Rate-limited to 60s cadence to keep
            // the diagnostic without paying paint-time cost.
            try {
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastOpenDivergenceCheckMs6254 >= 60_000L) {
                    lastOpenDivergenceCheckMs6254 = nowMs
                    val hostOpen4 = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { 0 }
                    val lifecycleOpen4 = try { com.lifecyclebot.engine.TokenLifecycleTracker.openCount() } catch (_: Throwable) { 0 }
                    val uiOpen4 = unifiedListSize
                    val heldOpen4 = heldSet.size
                    val spread = maxOf(hostOpen4, lifecycleOpen4, uiOpen4, heldOpen4) - minOf(hostOpen4, lifecycleOpen4, uiOpen4, heldOpen4)
                    if (spread >= 3) {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "DASHBOARD_OPEN_COUNT_DIVERGENCE_6252",
                            "host=$hostOpen4 lifecycle=$lifecycleOpen4 ui=$uiOpen4 held=$heldOpen4 managed=$managedOpenCount spread=$spread",
                        )
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DASHBOARD_OPEN_COUNT_DIVERGENCE_6252")
                    }
                }
            } catch (_: Throwable) {}

            // ═══════════════════════════════════════════════════════════════════
            // AI CONFIDENCE / MODE DISPLAY (unified - no double-write)
            // Priority: Dashboard mode > Active token entry score > Default
            // ═══════════════════════════════════════════════════════════════════
            val dashboardData = state.dashboardData
            val activeEntryScore = ts?.entryScore?.toInt() ?: 0

            when {
                // If we have an active token being evaluated, show its entry score
                activeEntryScore > 0 -> {
                    tvStatsAiConf.setTextIfChanged("$activeEntryScore")
                    tvStatsAiConf.setTextColor(when {
                        activeEntryScore >= 70 -> green
                        activeEntryScore >= 50 -> amber
                        else -> red
                    })
                }
                // Otherwise show dashboard mode info
                dashboardData != null -> {
                    tvStatsAiConf.setTextIfChanged("${dashboardData.modeEmoji} ${dashboardData.activeMode}")
                    tvStatsAiConf.setTextColor(when (dashboardData.sentiment) {
                        "STRONG_BULL", "BULL" -> green
                        "NEUTRAL" -> amber
                        else -> muted
                    })
                }
                // Fallback: show dash
                else -> {
                    tvStatsAiConf.setTextIfChanged("—")
                    tvStatsAiConf.setTextColor(muted)
                }
            }
        } catch (_: Exception) {}

        // ── Brain Learning Indicator ─────────────────────────────────
        try {
            // Main is the MEME desk. Its learning phase must never ingest
            // Crypto/Markets/Perps outcomes from a global journal projection.
            val memeLearning6649 = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
                com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME,
                if (state.config.paperMode) "paper" else "live",
            )
            val totalTrades = memeLearning6649.trades
            val winRate = memeLearning6649.winRate.toInt()
            val learningProgress = com.lifecyclebot.engine.FinalDecisionGate.getLearningProgress(totalTrades, winRate.toDouble())
            val progressPct = (learningProgress * 100).toInt()

            // Animate progress
            animateProgress(pbBrainProgress, progressPct)

            // Pulse animation when learning
            if (progressPct < 100) {
                tvBrainEmoji.animate()
                    .scaleX(1.1f).scaleY(1.1f)
                    .setDuration(500)
                    .withEndAction {
                        tvBrainEmoji.animate()
                            .scaleX(1.0f).scaleY(1.0f)
                            .setDuration(500)
                            .start()
                    }
                    .start()
            }
        } catch (_: Exception) {}

        // ── Position PnL Floating Card ──────────────────────────────
        // Disabled - users found it annoying
        cardPositionPnl.visibility = View.GONE

        // V5.0.3897 — ANR STORM RENDER SHED.
        // 552 ANR hints means the dashboard itself has become a live-risk source.
        // Keep the mission-critical runtime/wallet/status/header sections above,
        // but temporarily skip row-heavy cards (open positions, sub-lane panels,
        // watchlist, trade rows) while runtime is active and the watchdog is screaming.
        // This removes the repeated main-thread work source instead of letting every
        // updateUi pass add another removeAllViews/TextView/layout storm.
        val anrHintsForRenderShed = try { com.lifecyclebot.engine.PipelineHealthCollector.anrHintCountNow() } catch (_: Throwable) { 0 }
        val nowForRenderShed = System.currentTimeMillis()
        if (runtimeActiveForUi && anrHintsForRenderShed >= 100) {
            anrHeavyRenderShedUntilMs = maxOf(anrHeavyRenderShedUntilMs, nowForRenderShed + 15_000L)
        }
        if (runtimeActiveForUi && nowForRenderShed < anrHeavyRenderShedUntilMs) {
            // V5.0.6040 — ANR shed may skip non-critical heavy panels, but it may
            // NOT blank Open Positions while runtime/tracker says bags are held.
            // Render the capped/cached open panel first, then return before the
            // lower-priority lane/watchlist/report cards.
            val openModelDuringShed6078 = displayedOpen8521
            val openPosDuringShed6040 = openModelDuringShed6078.allSorted
            cardOpenPositions.visibility = if (openPosDuringShed6040.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            if (openPosDuringShed6040.isNotEmpty()) {
                bindOpenHeader8521(openModelDuringShed6078)
                renderOpenPositions(openPosDuringShed6040, preSorted6078 = true)
            }
            if (nowForRenderShed - lastAnrHeavyRenderShedLogMs > 10_000L) {
                lastAnrHeavyRenderShedLogMs = nowForRenderShed
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "MAIN_HEAVY_RENDER_ANR_SHED",
                        "anrHints=$anrHintsForRenderShed shedMs=${anrHeavyRenderShedUntilMs - nowForRenderShed} runtimeActive=$runtimeActiveForUi skip=non_open_heavy_dashboard_rows openRows=${openPosDuringShed6040.size}",
                    )
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MAIN_HEAVY_RENDER_ANR_SHED")
                } catch (_: Throwable) {}
            }
            return
        }

        // ── open positions panel ─────────────────────────────────
        // V5.9.389 — unified render (fixes V5.9.386 regression where sub-
        // trader positions were tacked on below in a stripped-down second
        // list with missing P&L / size / TP-SL). Now every holding —
        // meme-base AND sub-trader (ShitCoin / Quality / BlueChip /
        // Moonshot / Treasury) — flows through the SAME renderOpenPositions
        // row builder in ONE pass, so format + columns + colour bar are
        // identical across the whole card. Deduplication: if a mint is
        // already in state.openPositions it's NOT synthesized a second
        // time, even if a sub-trader also holds it.
        val openModel6078 = displayedOpen8521
        val openPos = openModel6078.allSorted
        cardOpenPositions.visibility = if (openPos.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        if (openPos.isNotEmpty()) {
            // V5.0.7247 — HeroAccountSnapshot is deliberately portfolio-wide,
            // while this is the Solana MemeTrader card. Bind the header to the
            // exact filtered rows so HYPE/XMR/TBTC/WLFI exposure cannot leak in.
            bindOpenHeader8521(openModel6078)
            // V5.0.6078 — header totals and row list now bind the same off-main
            // OpenPositionsModel. No synchronous buildUnifiedOpenPositions() on Main,
            // and no divergent header/list source during ANR shed.
            renderOpenPositions(openPos, preSorted6078 = true)
        }

        // ── V4.0: Treasury positions panel ─────────────────────────────────
        try {
            // V5.9.458 — operator directive: 'treasury when connected and in
            // LIVE mode should display 0 if the balance is 0'. If the user
            // toggled back to live after a previous session left stale
            // livePositions in the map, hide the card so they don't see
            // phantom positions they can't actually sell (0 SOL = can't pay gas).
            val cfgNow = state.config // V5.9.706 — avoid AES-GCM decrypt on main thread
            val liveSol = try {
                com.lifecyclebot.engine.WalletManager.getInstance(applicationContext).state.value.solBalance
            } catch (_: Throwable) { 0.0 }
            val hideForDrainedLive = !cfgNow.paperMode && liveSol < 0.001
            // V5.0.8932 — owner, 22 Nov 05:11: "all these are paper positions displaying open in the live trader" (Treasury
            // Scalps listed 1.61 SOL paper lots beside a 0.29 SOL live wallet). V5.9.495z17 showed both books so a mode toggle
            // never hid a position; since 8872 paper does not run in LIVE (its lots are closed out, not traded), so this card
            // shows the running mode's book only. Paper lots awaiting the LIVE close-out stay counted on the brief's
            // closeOut8872 line, never shown as held here. In PAPER both books show (a live lot held is real money).
            val treasuryPositions = if (hideForDrainedLive) emptyList() else
                uiBook8932({ com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(true) }, { com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(false) })
            cardTreasuryPositions.visibility = if (treasuryPositions.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            if (treasuryPositions.isNotEmpty()) {
                val treasuryExposure = treasuryPositions.sumOf { it.entrySol }
                tvTreasuryExposure.setTextIfChanged("%.3f◎".format(treasuryExposure))
                // V5.9.420 — header PnL was showing realized day-PnL while child
                // rows showed open unrealized → parent and children disagreed
                // (e.g. header -0.1700◎ while all 3 rows said +0.0000◎). Now we
                // sum the children's unrealized PnL during render and use that.
                // V5.9.730 ANR FIX: Treasury render is the #1 main-thread stall
                // (renderTreasuryPositions appears in >15% of ANR samples, stall=74%).
                // It does removeAllViews + full view inflation per position on every
                // 2500ms UI tick. Debounce to 6s max — Treasury positions are long-hold
                // so 6s visual lag is imperceptible while halving main-thread pressure.
                val nowMs = System.currentTimeMillis()
                val treasuryStructKey = treasuryPositions.joinToString(",") { "${it.mint}:${it.entrySol}:${it.isPaper}" }
                val structureChanged = treasuryStructKey != lastTreasuryMints
                val cheapRefreshDue = nowMs - lastTreasuryPnlRefreshMs >= 12_000L
                // V5.9.1089 — the 5.0.3056 dump still had renderTreasuryPositions
                // as the top ANR site. Rebuild rows only on structural changes;
                // otherwise refresh the header PnL at a low cadence using cached
                // child rows. Treasury row visuals can lag; bot execution cannot.
                if (structureChanged || cheapRefreshDue) {
                    lastTreasuryPnlRefreshMs = nowMs
                    if (structureChanged || nowMs - lastTreasuryRenderMs >= 30_000L) {
                        lastTreasuryRenderMs = nowMs
                        val treasuryUnrealized = renderTreasuryPositions(treasuryPositions)
                        lastTreasuryCachedPnlSol = treasuryUnrealized
                    } else {
                        lastTreasuryCachedPnlSol = computeTreasuryUnrealizedPnl(treasuryPositions)
                    }
                    tvTreasuryPnl.setTextIfChanged("%+.4f◎".format(lastTreasuryCachedPnlSol))
                    tvTreasuryPnl.setTextColor(if (lastTreasuryCachedPnlSol >= 0) green else red)
                }
            }
        } catch (_: Exception) {}

        // ── V4.0: Blue Chip positions panel ─────────────────────────────────
        try {
            // V5.9.495z17 — show both paper + live so toggling mode never hides held positions.
            val blueChipPositions = uiBook8932({ com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(false) })
            cardBlueChipPositions.visibility = if (blueChipPositions.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            if (blueChipPositions.isNotEmpty()) {
                val blueChipExposure = blueChipPositions.sumOf { it.entrySol }
                tvBlueChipExposure.setTextIfChanged("%.3f◎".format(blueChipExposure))
                val nowBlueMs = System.currentTimeMillis()
                val runtimeActiveBlue = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
                val blueStructHash = blueChipPositions.map { "${it.mint}|${it.entrySol}|${it.isPaper}" }.hashCode()
                val firstRuntimeBluePass = runtimeActiveBlue && lastBlueChipRenderMs <= 0L
                if (firstRuntimeBluePass) lastBlueChipRenderMs = nowBlueMs
                val blueRenderDue = !firstRuntimeBluePass && (!runtimeActiveBlue || blueStructHash != lastBlueChipHash || (nowBlueMs - lastBlueChipRenderMs) >= 60_000L)
                val blueChipUnrealized = if (blueRenderDue) {
                    renderBlueChipPositions(blueChipPositions).also { lastBlueChipCachedPnlSol = it }
                } else {
                    lastBlueChipCachedPnlSol
                }
                tvBlueChipPnl.setTextIfChanged("%+.4f◎".format(blueChipUnrealized))
                tvBlueChipPnl.setTextColor(if (blueChipUnrealized >= 0) green else red)
            }
        } catch (_: Exception) {}

        // ── Quality positions panel ───────────────────────────────────────
        try {
            // V5.9.495z17 — show both paper + live.
            val qualityPositions = uiBook8932({ com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositionsForMode(false) })
            cardQualityPositions.visibility = if (qualityPositions.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            if (qualityPositions.isNotEmpty()) {
                tvQualityExposure.setTextIfChanged("%.3f◎".format(qualityPositions.sumOf { it.entrySol }))
                // V5.9.1416 — gate the heavy row rebuild through the per-tick budget.
                // renderQualityPositions self-guards on a structure hash, so when
                // nothing changed this is a cheap no-op and we don't spend budget on
                // it; we only consume budget when a rebuild is actually pending.
                val qHash = qualityPositions.map { "${it.mint}|${it.entrySol}|${it.entryScore}" }.hashCode()
                if (qHash == lastQualityHash || consumeHeavyRenderBudget()) {
                    val qualityUnrealized = renderQualityPositions(qualityPositions)  // V5.9.420
                    tvQualityPnl.setTextIfChanged("%+.4f◎".format(qualityUnrealized))
                    tvQualityPnl.setTextColor(if (qualityUnrealized >= 0) green else red)
                }
            }
        } catch (_: Exception) {}

        // ── V4.0: ShitCoin positions panel ─────────────────────────────────
        try {
            // V5.9.495z17 — show both paper + live.
            val shitCoinPositions = uiBook8932({ com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositionsForMode(false) })
            val shitCoinStats = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getStats()
            val showShitCoin = shitCoinPositions.isNotEmpty() || shitCoinStats.dailyTradeCount > 0
            cardShitCoinPositions.visibility = if (showShitCoin) android.view.View.VISIBLE else android.view.View.GONE
            if (showShitCoin) {
                tvShitCoinExposure.setTextIfChanged("%.3f◎".format(shitCoinPositions.sumOf { it.entrySol }))
                val shitCoinDailyPnl = shitCoinStats.dailyPnlSol
                // V5.9.420 — header now shows OPEN unrealized PnL (matches child rows).
                // The "Day:" sub-label below still shows daily realized PnL.
                // V5.9.1416 — gate the heavy row rebuild through the per-tick budget.
                // renderShitCoinPositions self-guards on a structure hash (cheap
                // no-op when unchanged); only consume budget when a rebuild is due.
                val scHashUi = shitCoinPositions.map { "${it.mint}|${it.entrySol}|${it.launchPlatform}" }.hashCode()
                if (scHashUi == lastShitCoinHash || consumeHeavyRenderBudget()) {
                    val shitCoinUnrealized = renderShitCoinPositions(shitCoinPositions)
                    lastShitCoinCachedPnlSol = shitCoinUnrealized
                    tvShitCoinPnl.setTextIfChanged("%+.4f◎".format(shitCoinUnrealized))
                    tvShitCoinPnl.setTextColor(if (shitCoinUnrealized >= 0) green else red)
                }
                val modeEmoji = when (shitCoinStats.mode) {
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.HUNTING -> "TARGET"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.POSITIONED -> "ANALYTICS"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.CAUTIOUS -> "WARN"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.PAUSED -> "⏸️"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.GRADUATION -> "GRAD"
                }
                tvShitCoinMode.setTextIfChanged("$modeEmoji ${shitCoinStats.mode.name}")
                tvShitCoinWinRate.setTextIfChanged("${shitCoinStats.dailyWins}W/${shitCoinStats.dailyLosses}L")
                tvShitCoinDailyPnl.setTextIfChanged("Day: %+.3f◎".format(shitCoinDailyPnl))
                tvShitCoinDailyPnl.setTextColor(if (shitCoinDailyPnl >= 0) green else red)
                // V5.9.420 — renderShitCoinPositions() already invoked above to
                // compute the unrealized sum; second call removed.
            }
        } catch (_: Exception) {}

        // ── V5.9: ShitCoinExpress positions panel (own card, separate from ShitCoin) ──
        try {
            val expressRides = com.lifecyclebot.v3.scoring.ShitCoinExpress.getActiveRides()
            val expressStats = com.lifecyclebot.v3.scoring.ShitCoinExpress.getStats()
            val showExpress = expressRides.isNotEmpty() || expressStats.dailyRides > 0
            cardExpressPositions.visibility = if (showExpress) android.view.View.VISIBLE else android.view.View.GONE
            if (showExpress) {
                tvExpressExposure.setTextIfChanged("%.3f◎".format(expressRides.sumOf { it.entrySol }))
                val expressDailyPnl = expressStats.dailyPnlSol
                // V5.9.420 — header now shows OPEN unrealized PnL (matches child rows).
                val expressUnrealized = renderExpressRides(expressRides)
                tvExpressPnl.setTextIfChanged("%+.4f◎".format(expressUnrealized))
                tvExpressPnl.setTextColor(if (expressUnrealized >= 0) green else red)
                tvExpressWinRate.setTextIfChanged("${expressStats.dailyWins}W/${expressStats.dailyLosses}L")
                tvExpressDailyPnl.setTextIfChanged("Day: %+.3f◎".format(expressDailyPnl))
                tvExpressDailyPnl.setTextColor(if (expressDailyPnl >= 0) green else red)
            }
        } catch (_: Exception) {}

        // ── MANIP The Manipulated positions panel ────────────────────────────
        try {
            val manipPositions = com.lifecyclebot.v3.scoring.ManipulatedTraderAI.getActivePositions()
            val manipStats = com.lifecyclebot.v3.scoring.ManipulatedTraderAI.getStats()
            val showManip = manipPositions.isNotEmpty() || manipStats.dailyWins > 0 || manipStats.dailyLosses > 0
            cardManipulatedPositions.visibility = if (showManip) android.view.View.VISIBLE else android.view.View.GONE
            if (showManip) {
                tvManipExposure.setTextIfChanged("%.3f◎".format(manipPositions.sumOf { it.entrySol }))
                val manipDailyPnl = manipStats.dailyPnlSol
                // V5.9.420 — header now shows OPEN unrealized PnL (matches child rows).
                val manipUnrealized = renderManipPositions(manipPositions)
                tvManipPnl.setTextIfChanged("%+.4f◎".format(manipUnrealized))
                tvManipPnl.setTextColor(if (manipUnrealized >= 0) green else red)
                tvManipWinRate.setTextIfChanged("${manipStats.dailyWins}W/${manipStats.dailyLosses}L")
                tvManipDailyPnl.setTextIfChanged("Day: %+.3f◎".format(manipDailyPnl))
                tvManipDailyPnl.setTextColor(if (manipDailyPnl >= 0) green else red)
                tvManipCaught.setTextIfChanged("Caught: ${manipStats.totalManipCaught}")
            }
        } catch (_: Exception) {}


    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.222: Cyclic $500→$1M Panel
    // Shows only when CyclicTradeEngine is running. Inserted above moonshot panel.
    // ═══════════════════════════════════════════════════════════════════════════

    fun updateCyclicPanel() {  // V5.9.225: removed 'private' — local functions can't use access modifiers
        try {
            val engine = com.lifecyclebot.engine.CyclicTradeEngine
            val cfg = com.lifecyclebot.data.ConfigStore.load(this) // V5.9.706: served from 2s cache
            val isRunning = cfg.cyclicTradeEnabled && engine.isRunning

            // Find or build the container — it lives in the same scroll as moonshotPositions
            // We dynamically create it on first call and attach above cardMoonshotPositions
            if (!isRunning) {
                cardCyclicPanel?.visibility = android.view.View.GONE
                return
            }
            // V5.9.1456 — STRUCTURAL HASH ONLY. statusMessage embeds live PnL%/HW%
            // that mutate every tick (CyclicTradeEngine line 315), so including it
            // defeated the hash-skip: the panel did a full removeAllViews()+rebuild
            // of every row on nearly every render while in a position — a top ANR
            // blocker (updateCyclicPanel 1026ms/764ms in 5.0.3458). Hash on
            // STRUCTURAL identity (what makes the row-set change), not on churning
            // numeric content. Ring balance bucketed to whole-$100 so cent-level
            // drift can't churn the hash either. Live numbers still repaint via the
            // 60s timed path; structural changes (open/close, cycle count, win/loss,
            // mint, mode) rebuild immediately.
            val cyclicHash = listOf(
                (engine.ringBalanceUsd / 100.0).toInt(), engine.cycleCount, engine.winCount,
                engine.lossCount, engine.isInPosition, engine.currentMint, engine.isLiveMode
            ).hashCode()
            val nowCyclic = System.currentTimeMillis()
            val runtimeActive = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
            val minCyclicMs = if (runtimeActive && engine.isInPosition) 8_000L else if (runtimeActive) 60_000L else 10_000L
            if (cardCyclicPanel != null && cyclicHash == lastCyclicPanelHash && nowCyclic - lastCyclicPanelRenderMs < minCyclicMs) return
            if (runtimeActive && lastCyclicPanelRenderMs > 0L && nowCyclic - lastCyclicPanelRenderMs < minCyclicMs) return
            lastCyclicPanelHash = cyclicHash
            lastCyclicPanelRenderMs = nowCyclic

            // Build panel on first run
            if (cardCyclicPanel == null) {
                val parent = cardMoonshotPositions.parent as? android.view.ViewGroup ?: return
                // V5.0.6977 — real card surface: rounded, stroked, gradient, with
                // a lane accent rule. Was a flat square #0D192B rectangle.
                val card = AateUi.card(this, AateUi.PURPLE)
                // Insert BEFORE cardMoonshotPositions
                val idx = parent.indexOfChild(cardMoonshotPositions)
                parent.addView(card, if (idx >= 0) idx else parent.childCount)
                cardCyclicPanel = card
            }

            val card = cardCyclicPanel ?: return
            card.visibility = android.view.View.VISIBLE
            val body = AateUi.cardBody(card)
            body.removeAllViews()

            val ringUsd   = engine.ringBalanceUsd
            val seedUsd = engine.startingUsd9061
            val cycles    = engine.cycleCount
            val wins      = engine.winCount
            val losses    = engine.lossCount
            val totalPnlSol = engine.totalPnlSol
            val isInPos   = engine.isInPosition
            val symbol    = engine.currentSymbol
            val entryTime = engine.entryTimeMs
            val isLive    = engine.isLiveMode
            val status    = engine.statusMessage
            val cyclicEntry = engine.entryPriceSol.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val cyclicCurrent = engine.currentPriceSol.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val cyclicPriceFresh = engine.priceState == "FRESH" || engine.priceState == "ENTRY_FRESH"
            val cyclicDisplayPnlPct = engine.currentPnlPct.takeIf { it.isFinite() } ?: 0.0
            val cyclicStatusDisplay = if (isInPos && symbol.isNotBlank()) {
                val priceTxt = if (cyclicCurrent > 0.0) cyclicCurrent.fmtPrice() else "pricing wait"
                val pnlTxt = if (cyclicCurrent > 0.0 && cyclicEntry > 0.0) "%+.1f%%".format(cyclicDisplayPnlPct) else "basis wait"
                "IN: $symbol | px=$priceTxt | PnL: $pnlTxt | ${engine.priceState.take(22)} | ${if (isLive) "LIVE" else "PAPER"}"
            } else status

            val winRate = if (cycles > 0) (wins * 100 / cycles) else 0
            val growthPct = ((ringUsd - seedUsd) / seedUsd * 100.0)
            val modeColor = if (isLive) AateUi.RED else AateUi.AMBER
            val modeLabel = if (isLive) "LIVE" else "PAPER"

            // ── Header: title + mode pill ────────────────────────────────────
            body.addView(AateUi.headerRow(this, "CYCLIC · \$${seedUsd.fastWhole()} → \$1M+", modeLabel, modeColor))
            body.addView(AateUi.gap(this, 10))

            // ── Headline: ring balance, growth, and a real progress rail ─────
            // V5.0.6977 — the ring's whole purpose is a journey to $1M and the
            // old panel expressed that as a line of text. It is a progress bar.
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.BOTTOM
                addView(AateUi.valueText(
                    this@MainActivity,
                    "$" + ringUsd.fastWhole(),
                    if (ringUsd >= seedUsd) AateUi.GREEN else AateUi.RED,
                    sizeSp = 26f,
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(AateUi.bodyText(
                    this@MainActivity,
                    growthPct.fastSigned(1) + "%",
                    AateUi.signed(growthPct),
                    sizeSp = 13f,
                ).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD })
            })
            body.addView(AateUi.gap(this, 8))
            // log10 progress — $500 to $1,000,000 is 3.3 decades, so a linear
            // bar would read as empty for the entire first half of the run.
            val ringProgress = when {
                ringUsd >= 1_000_000.0 -> 1.0
                seedUsd in 0.0..999_999.0 && ringUsd > seedUsd ->
                    (Math.log10(ringUsd / seedUsd) / Math.log10(1_000_000.0 / seedUsd)).coerceIn(0.0,1.0)
                else -> 0.0
            }
            body.addView(AateUi.progressRail(this, ringProgress, AateUi.PURPLE_BRIGHT))
            body.addView(AateUi.gap(this, 4))
            body.addView(AateUi.labelText(this, "PROGRESS TO \$1M · ${"%.1f".format(ringProgress * 100.0)}%"))

            body.addView(AateUi.labelText(this, "DOUBLINGS: ${engine.milestoneTier} · NEXT: \$${(engine.lockedFloorUsd * 2.0).fastWhole()}"))
            body.addView(AateUi.divider(this))

            // ── KPI tiles, replacing the old "Label: value" text run ─────────
            body.addView(AateUi.kpiRow(this, listOf(
                AateUi.kpiTile(this, "CYCLES", "$cycles", AateUi.TEXT),
                AateUi.kpiTile(this, "W / L", "$wins/$losses", if (wins >= losses) AateUi.GREEN else AateUi.RED),
                AateUi.kpiTile(this, "WIN RATE", "$winRate%", AateUi.rateColor(winRate)),
                AateUi.kpiTile(this, "PNL SOL", totalPnlSol.fastSigned(3), AateUi.signed(totalPnlSol)),
            )))

            // ── Open position block ──────────────────────────────────────────
            if (isInPos && symbol.isNotBlank()) {
                val holdSec = (System.currentTimeMillis() - entryTime) / 1000
                val holdMin = holdSec / 60
                val holdStr = if (holdMin > 0) "${holdMin}m ${holdSec % 60}s" else "${holdSec}s"

                body.addView(AateUi.gap(this, 10))
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = AateUi.tileBackground(
                        this@MainActivity,
                        fill = AateUi.withAlpha(AateUi.CYAN, 0x14),
                        stroke = AateUi.withAlpha(AateUi.CYAN, 0x4D),
                    )
                    setPadding(
                        AateUi.dp(this@MainActivity, 10), AateUi.dp(this@MainActivity, 9),
                        AateUi.dp(this@MainActivity, 10), AateUi.dp(this@MainActivity, 9),
                    )
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        addView(AateUi.sectionTitle(this@MainActivity, symbol, AateUi.CYAN).apply {
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        addView(AateUi.pill(this@MainActivity, holdStr, AateUi.AMBER))
                    })
                    addView(AateUi.gap(this@MainActivity, 6))
                    addView(AateUi.bodyText(
                        this@MainActivity,
                        cyclicStatusDisplay,
                        if (cyclicPriceFresh) AateUi.TEXT_SECONDARY else AateUi.AMBER,
                        sizeSp = 10.5f,
                    ))
                })
            } else {
                body.addView(AateUi.gap(this, 8))
                body.addView(AateUi.bodyText(this, status, AateUi.TEXT_MUTED, sizeSp = 10.5f))
            }

        } catch (_: Exception) {}
    }

        // ── V5.9.222: Cyclic panel — above moonshot ──────────────────────
        updateCyclicPanel()

    // ── V5.2: Moonshot positions panel ────────────────────────────
        try {
            // V5.9.495z17 — show both paper + live so toggling mode never hides positions.
            val moonshotPositions = uiBook8932({ com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositionsForMode(false) })
            val showMoonshot = moonshotPositions.isNotEmpty()

            cardMoonshotPositions.visibility = if (showMoonshot) android.view.View.VISIBLE else android.view.View.GONE

            if (showMoonshot) {
                val moonshotExposure = moonshotPositions.sumOf { it.entrySol }
                tvMoonshotExposure.setTextIfChanged("${String.format("%.3f", moonshotExposure)} SOL")

                // Calculate total P&L
                var totalPnl = 0.0
                for (pos in moonshotPositions) {
                    // V5.9.302: dead-feed guard — ref=0 must NOT count as -100%
                    val currentPrice = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
                    if (currentPrice != null && pos.entryPrice > 0) {
                        val pnlPct = mainUiPnlPct6038(pos.entryPrice, currentPrice, "moonshot_total_6038/${pos.mint.take(8)}")
                        totalPnl += pos.entrySol * (pnlPct / 100)
                    }
                }

                val pnlColor = if (totalPnl >= 0) green else red
                tvMoonshotPnl.setTextIfChanged("${if (totalPnl >= 0) "+" else ""}${String.format("%.4f", totalPnl)} SOL")
                tvMoonshotPnl.setTextColor(pnlColor)

                // Stats
                val winRate = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getWinRatePct()
                val dailyPnl = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyPnlSol()
                val learning = (com.lifecyclebot.v3.scoring.MoonshotTraderAI.getLearningProgress() * 100).toInt()

                tvMoonshotMode.setTextIfChanged(if (moonshotPositions.size >= 3) "RIDING" else "HUNTING")
                tvMoonshotWinRate.setTextIfChanged("${com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyWins()}W/${com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyLosses()}L")
                tvMoonshotDailyPnl.setTextIfChanged("Day: ${if (dailyPnl >= 0) "+" else ""}${String.format("%.3f", dailyPnl)}")
                tvMoonshotDailyPnl.setTextColor(if (dailyPnl >= 0) green else red)
                tvMoonshotLearning.setTextIfChanged("Learn: $learning%")

                renderMoonshotPositions(moonshotPositions)
            }

            // V5.2: Update Treasury+Moonshot side-by-side row (V5.0.8932 — LIVE: the live book only)
            val treasuryPositions = uiBook8932({ com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(true) }, { com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(false) })
            val showTreasuryMini = treasuryPositions.isNotEmpty()
            val showMoonshotMini = moonshotPositions.isNotEmpty()

            if (showTreasuryMini && showMoonshotMini) {
                rowTreasuryMoonshot.visibility = android.view.View.VISIBLE
                cardTreasuryMini.visibility = android.view.View.VISIBLE
                cardMoonshotMini.visibility = android.view.View.VISIBLE

                // Treasury mini P&L
                val treasuryPnl = com.lifecyclebot.v3.scoring.CashGenerationAI.getDailyPnlSol()
                tvTreasuryMiniPnl.setTextIfChanged("${if (treasuryPnl >= 0) "+" else ""}${String.format("%.3f", treasuryPnl)}")
                tvTreasuryMiniPnl.setTextColor(if (treasuryPnl >= 0) green else red)

                // Moonshot mini P&L
                val moonshotDailyPnl = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyPnlSol()
                tvMoonshotMiniPnl.setTextIfChanged("${if (moonshotDailyPnl >= 0) "+" else ""}${String.format("%.3f", moonshotDailyPnl)}")
                tvMoonshotMiniPnl.setTextColor(if (moonshotDailyPnl >= 0) green else red)
            } else {
                rowTreasuryMoonshot.visibility = android.view.View.GONE
            }
        } catch (_: Exception) {}

        // V5.6.29d: Update Network Signals panel (Collective Intelligence)
        try {
            renderNetworkSignals()
        } catch (_: Exception) {}

        // V5.6.29d: Update Project Sniper panel
        try {
            renderSniperMissions()
        } catch (_: Exception) {}

        // ── V4.0: AI Status panel ─────────────────────────────────
        try {
            updateAiStatusPanel(ts)
        } catch (_: Exception) {}

        // ── V5.2: Tile Stats ─────────────────────────────────
        try {
            val nowTile = System.currentTimeMillis()
            val minTileMs = if (runtimeActiveForUi) 60_000L else 10_000L
            val isColdFirst = lastTileStatsRenderMs <= 0L
            if (nowTile - lastTileStatsRenderMs >= minTileMs || isColdFirst) {
                lastTileStatsRenderMs = nowTile
                if (isColdFirst) {
                    // V5.9.1303 — the FIRST tile render after onCreate previously ran inline
                    // and collided with cold layout inflation + lane-lock contention, producing
                    // the 2.7s MoonshotTraderAI.getActivePositions main-thread ANR seen in the
                    // 5.0.3269 snapshot. Defer it one frame so onCreate finishes inflating first;
                    // the per-lane getActivePositions() calls then run without competing for the
                    // same locks the bot loop is hammering during startup. Doctrine: keep heavy
                    // render work off the onCreate critical path. Cheap (just a posted runnable),
                    // fail-open, tiles populate a beat later instead of freezing the screen.
                    tvV3Stats.post { try { updateTileStats() } catch (_: Throwable) {} }
                } else {
                    updateTileStats()
                }
            }
        } catch (_: Exception) {}

        // ── V5.2.8: 30-Day Run Stats ─────────────────────────────────
        try {
            val now30 = System.currentTimeMillis()
            val min30Ms = if (runtimeActiveForUi) 120_000L else 15_000L
            if (now30 - last30DayRenderMs >= min30Ms || last30DayRenderMs <= 0L) {
                last30DayRenderMs = now30
                update30DayRunStats()
            }
        } catch (_: Exception) {}

        // ── V5.6.9: Live Readiness Indicator ─────────────────────────
        try {
            updateLiveReadiness()
        } catch (_: Exception) {}

        // ── safety ────────────────────────────────────────────────────
        val safety = ts?.safety
        if (safety != null && safety.checkedAt > 0) {
            tvSafety.setTextIfChanged(safety.summary)
            tvSafety.setTextColor(when (safety.tier) {
                SafetyTier.HARD_BLOCK -> red
                SafetyTier.CAUTION    -> amber
                else                  -> green
            })
            val rc = safety.rugcheckScore
            tvRugcheck.setTextIfChanged(if (rc >= 0) "RC $rc" else "RC —")
            tvRugcheck.setTextColor(when {
                rc < 0   -> muted
                rc < 70  -> red
                rc < 80  -> amber
                else     -> green
            })
            tvSafetyChip.setTextIfChanged(safety.summary.take(30))
            tvSafetyChip.setTextColor(when (safety.tier) {
                SafetyTier.HARD_BLOCK -> red
                SafetyTier.CAUTION    -> amber
                else                  -> green
            })
        }

        // ── bonding curve ─────────────────────────────────────
        if (ts != null) {
            val curveState = com.lifecyclebot.engine.BondingCurveTracker.evaluate(ts)
            pbBondingCurve.progress = curveState.progressPct.toInt()
            tvCurveStage.setTextIfChanged(curveState.stageLabel)

            // Show graduation mcap dynamically (moves with SOL price)
            val gradMcap = curveState.graduationMcapUsd
            val gradStr  = if (gradMcap > 0) " (grad ≈ \$${"%,.0f".format(gradMcap)})" else ""

            tvCurveStage.setTextIfChanged("${curveState.stageLabel}$gradStr")
            tvCurveStage.setTextColor(when (curveState.stage) {
                com.lifecyclebot.engine.BondingCurveTracker.CurveStage.GRADUATING -> green
                com.lifecyclebot.engine.BondingCurveTracker.CurveStage.PRE_GRAD   -> amber
                com.lifecyclebot.engine.BondingCurveTracker.CurveStage.GRADUATED  -> green
                else                                                               -> muted
            })
        } else {
            pbBondingCurve.progress = 0
            tvCurveStage.setTextIfChanged("—")
        }

        // ── whale indicator ───────────────────────────────────────
        val whaleMeta = if (ts != null && ts.lastPrice > 0) {
            com.lifecyclebot.engine.WhaleDetector.evaluate(ts.mint, ts)
        } else null
        pbWhale.progress     = whaleMeta?.velocityScore?.toInt() ?: 0
        tvWhaleSummary.setTextIfChanged(whaleMeta?.summary?.ifBlank { "—" } ?: "—")
        tvWhaleSummary.setTextColor(when {
            whaleMeta?.hasWhaleActivity == true -> amber
            else                                -> muted
        })

        // ── trades ────────────────────────────────────────────────────
        val trades = ts?.trades ?: emptyList()
        tvTradeCount.setTextIfChanged(if (trades.isNotEmpty()) "${trades.size} trades" else "")
        tvNoTrades.visibility = if (trades.isEmpty()) View.VISIBLE else View.GONE
        if (trades.isNotEmpty()) {
            renderTrades(trades)
        }

        // ── decision log ──────────────────────────────────────────────
        val nowDecision = System.currentTimeMillis()
        // V5.0.7285 §THE DECISION LOG ONLY SPOKE WHEN THE BOT WAS OFF.
        //
        // Operator, screenshot of the log filling the moment the bot stopped:
        // "this only works when the bot is off. its meant to be all the time!"
        // Three gates did that, all here in the render path: with the runtime
        // active this panel repainted at most every 30 s; with no token
        // selected it showed a score table instead of the engine's narrative
        // whenever any token was priced (the narrative was the fallback for an
        // empty table); with a token selected it showed that token's score
        // lines only, and skipped the paint entirely while the token's hash
        // stood still. Stopped, none of the three applied, so the narrative
        // appeared. The panel now paints the engine's decision narrative at
        // the same 2 s cadence in both states; the text-hash guard in
        // setDecisionLogTextBounded4280 already stops a redundant relayout.
        val minDecisionMs = 2_000L
        if (nowDecision - lastDecisionLogRenderMs >= minDecisionMs || lastDecisionLogRenderMs <= 0L) {
            lastDecisionLogRenderMs = nowDecision
            if (ts != null) updateDecisionLog(ts, state) else updateGlobalDecisionLog(state)
        }

        // ── top-up status in bot status text ─────────────────────────
        // Show top-up count on active position
        if (ts?.position?.isOpen == true && ts.position.topUpCount > 0) {
            val gainPct = if (ts.position.entryPrice > 0)
                mainUiPnlPct6038(ts.position.entryPrice, ts.ref, "topup_status_6038/${ts.mint.take(8)}") else 0.0
            val topUpBadge = "TOP-UP×${ts.position.topUpCount}  avg entry ${ts.position.entryPrice.fmtRef()}"
            tvBotStatus.setTextIfChanged("${tvBotStatus.text}  $topUpBadge")
        }

        // ── watchlist ─────────────────────────────────────────────────
        // V5.9.672 — render throttle. Skip the full teardown+rebuild when
        // 6s haven't elapsed AND none of the *structural* signals changed.
        // We deliberately exclude raw token count from the structural check
        // because the scanner intake constantly nudges the count (3-7/s in
        // operator dumps) — using it would defeat the throttle entirely.
        val nowWl = System.currentTimeMillis()
        val openCountWl = state.openPositions.size
        val activeMintWl = state.config.activeToken
        val structuralChange = openCountWl != lastWatchlistOpenCount ||
            activeMintWl != lastWatchlistActiveMint
        val timeElapsed = (nowWl - lastWatchlistRenderMs) >= 12_000L  // V5.9.726 — was 6s, doubled to halve buildTokenCard burden
        // V5.9.1462 — the 20s startup defer (1017) was an ANR guard, but if the
        // Activity ever recreates (resets activityCreatedAtMs) the watchlist can stay
        // EMPTY indefinitely → manual buy/sell impossible (operator: "watchlist is
        // gone, manual trading impossible"). A watchlist that never paints is worse
        // than a one-time startup cost. So: ALWAYS do the FIRST paint immediately
        // (lastWatchlistRenderMs == 0L bypasses the 20s defer); keep the 20s defer
        // only for the throttled subsequent re-renders.
        val firstPaint = lastWatchlistRenderMs == 0L
        val pastStartupDefer = nowWl - activityCreatedAtMs >= 20_000L
        if (firstPaint || (pastStartupDefer && (structuralChange || timeElapsed))) {
            renderWatchlist(state)
            lastWatchlistRenderMs = nowWl
            lastWatchlistOpenCount = openCountWl
            lastWatchlistActiveMint = activeMintWl
        }

        // V5.9.1168 — runtime bar rendered at the TOP of updateUi(). Do not
        // duplicate it here; heavy panels above must never control Start/Stop truth.

        // Settings population (once)
        if (!settingsPopulated) {
            val c = vm.ui.value.config
            switchTopUp.isChecked      = c.topUpEnabled
            switchNotifications.isChecked = c.notificationsEnabled
            switchSounds.isChecked     = c.soundEnabled
            switchDarkMode.isChecked   = c.darkModeEnabled
            etTopUpMinGain.setText(c.topUpMinGainPct.toString())
            etTopUpGainStep.setText(c.topUpGainStepPct.toString())
            etTopUpMaxCount.setText(c.topUpMaxCount.toString())
            etTopUpMaxSol.setText(c.topUpMaxTotalSol.toString())
            populateSettings(cfg)
            settingsPopulated = true

            // Apply theme on startup
            applyTheme(c.darkModeEnabled)
        }

        // V5.9.1416 — if any heavy panel was deferred this tick (budget hit),
        // schedule one more render shortly so the skipped panel rebuilds on the
        // next frame instead of waiting for the next data emission. Single-flight
        // via the flag; the post yields to the main looper so we never recurse
        // synchronously. This spreads burst rebuilds across frames, killing the
        // multi-panel single-frame stack without losing any visual update.
        if (deferredHeavyRenderPending && mainUiActive && !isFinishing && !isDestroyed) {
            deferredHeavyRenderPending = false
            try {
                window.decorView.postDelayed({
                    try {
                        if (mainUiActive && !isFinishing && !isDestroyed) {
                            updateUi(vm.ui.value)
                        }
                    } catch (_: Throwable) {}
                }, 120L)
            } catch (_: Throwable) {}
        }
    }

    // ── trades ────────────────────────────────────────────────────────
    // V5.0.7216 — these two live at CLASS level deliberately. 7213 declared
    // them INSIDE buildUnifiedOpenPositions, where `private` is illegal on a
    // local function and a forward reference to the second one cannot resolve.
    // MainActivity.kt:4689 already carries the same scar from V5.9.225:
    // "removed 'private' — local functions can't use access modifiers". Kept
    // out here so the modifier is legal, declaration order does not matter, and
    // buildUnifiedOpenPositions reads as one function again.
    /**
     * V5.0.7213 §THE_SAME_DEAD_BAG_RENDERED_SIX_TIMES.
     *
     * Operator: "its being weird as shit displaying dead frozen tokens,
     * tokens that aren't in the wallet". The screenshots show
     * RECOVERED_EiTkyg listed THREE times in one refresh and SIX in another —
     * every copy with an identical size (0.0191) and an identical quantity
     * (64.94), while the header read "Showing 5; managed total 5/10" and the
     * snapshot read AUTHORITATIVE LIVE-OPEN POSITIONS: 0 with
     * Host wallet projection: 1.
     *
     * Identical quantity on six supposedly separate positions is the tell:
     * that is ONE wallet balance projected six times, not six buys.
     *
     * The panel de-duplicates everything it ADDS — the alreadyRendered guard
     * at the synth sites below is correct — but that set is SEEDED from this
     * base list (`alreadyRendered = merged.map { it.mint }`), so any duplicate
     * already present in status.openPositions passes straight through. And
     * status.openPositions is a List, not a mint-keyed map, so repeats are
     * structurally possible: one row per positionId, several positionIds
     * resolving to the same mint against the same wallet balance. The guard
     * protects against adding a duplicate and never against arriving with one.
     *
     * One mint is one bag on screen. Where several rows claim the same mint,
     * keep the most useful one and count the rest: a row with a real basis
     * beats a basis-unknown row (a "basis wait" duplicate is exactly the dead
     * frozen row the operator is seeing), then larger held quantity, then the
     * newest entry. Nothing is hidden that is not a duplicate of something
     * still shown, and the 6040 rule that a held bag must never go unshown is
     * preserved — this only collapses copies of the same bag.
     *
     * Display only. No position is closed, no exit suppressed, no canonical
     * record touched; the exit sweep still manages every underlying position.
     */
    private fun dedupeOpenRowsByMint7213(
        rows: List<com.lifecyclebot.data.TokenState>,
    ): List<com.lifecyclebot.data.TokenState> {
        if (rows.size <= 1) return rows
        val best = LinkedHashMap<String, com.lifecyclebot.data.TokenState>(rows.size)
        var collapsed = 0
        for (r in rows) {
            val key = r.mint.trim()
            if (key.isEmpty()) continue
            val prior = best[key]
            if (prior == null) { best[key] = r; continue }
            collapsed++
            if (preferOpenRow7213(r, prior)) best[key] = r
        }
        if (collapsed > 0) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("OPEN_PANEL_DUPLICATE_MINT_ROWS_COLLAPSED_7213")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "OPEN_PANEL_DUPLICATE_MINT_ROWS_COLLAPSED_7213",
                    "inputRows=${rows.size} uniqueMints=${best.size} collapsed=$collapsed " +
                        "action=one_mint_is_one_bag_on_screen",
                )
            } catch (_: Throwable) {}
        }
        return best.values.toList()
    }

    /** V5.0.7213 — true when [cand] is the more useful row to show for a mint. */
    private fun preferOpenRow7213(
        cand: com.lifecyclebot.data.TokenState,
        prior: com.lifecyclebot.data.TokenState,
    ): Boolean {
        fun hasBasis(t: com.lifecyclebot.data.TokenState): Boolean =
            try { t.position.entryPrice > 0.0 || t.position.costSol > 0.0 } catch (_: Throwable) { false }
        val candBasis = hasBasis(cand)
        val priorBasis = hasBasis(prior)
        if (candBasis != priorBasis) return candBasis
        val candQty = try { cand.position.qtyToken } catch (_: Throwable) { 0.0 }
        val priorQty = try { prior.position.qtyToken } catch (_: Throwable) { 0.0 }
        if (candQty != priorQty) return candQty > priorQty
        val candTs = try { cand.position.entryTime } catch (_: Throwable) { 0L }
        val priorTs = try { prior.position.entryTime } catch (_: Throwable) { 0L }
        return candTs > priorTs
    }


    // V5.9.389 — merge base meme + sub-trader holdings into one TokenState
    // list so renderOpenPositions can paint every row in the SAME format.
    // State.openPositions already holds tokens that were evicted AFTER
    // V5.9.385 properly (those stay). For each sub-trader (ShitCoin /
    // Quality / BlueChip / Moonshot / Treasury) we inspect its own
    // paperPositions map and SYNTHESIZE a TokenState for any mint that
    // isn't already represented — this rescues ghost positions that were
    // evicted from status.tokens before V5.9.385 shipped but still live in
    // the sub-trader's own position map. Live P&L populates whenever the
    // sub-trader tracker has a recent price; otherwise falls back to
    // entry price (0% line) rather than the misleading "—".
    private fun buildUnifiedOpenPositions(state: UiState): List<TokenState> {
        // V5.9.771 — EMERGENT-MEME #3 + #4: live ↔ paper UI contamination.
        // Operator screenshot 2026-05-15 21:14 showed LIVE mode active
        // with 40 open positions, the bulk of which were paper.
        // `state.openPositions` is a UNION across modes; the readiness
        // tile / risk bar / "X at risk" must reflect the CURRENT mode
        // only. Filter the source list by `isPaperPosition` against
        // `config.paperMode` BEFORE anything synthesises further rows.
        // Paper trades retain a separate panel; this surface is the
        // live-vs-paper executive view of REAL trading.
        val isPaperMode = state.config.paperMode
        fun liveOpenPanelTruth4570(mint: String): Boolean {
            if (mint.isBlank()) return false
            val ledgerClosed = try { com.lifecyclebot.engine.PositionCloseLedger.isClosed(mint) } catch (_: Throwable) { false }
            if (ledgerClosed) return false
            return try { com.lifecyclebot.engine.HostWalletTokenTracker.isCapCountable(mint) } catch (_: Throwable) { false }
        }
        // V5.0.4570 — REAL OPEN-POSITION PANEL TRUTH.
        // Operator screenshot showed the panel displaying synthetic +3350% live
        // rows while push/finality said a position sold down and journal truth did
        // not contain that open row. The Open Positions panel is not allowed to be
        // an old sub-trader active-map cache. In LIVE mode it must be host-wallet
        // cap/open truth and not closed by PositionCloseLedger. Paper remains the
        // simulator view.
        // V5.0.7132 — canonical proof outranks the tracker's slot arithmetic.
        //
        // 4570 added liveOpenPanelTruth4570 as the live gate when the panel's
        // only other source was a stale sub-trader active-map, and it was right
        // to. But HostWalletTokenTracker.isCapCountable is a CAP predicate: its
        // evidence is time-boxed on purpose (5-minute wallet-proof TTL,
        // 3-minute fresh-buy liability, 45-minute bot-buy liability) because its
        // job is to FREE A SLOT when it can no longer prove the holding. Saying
        // "not countable" is how it declines to reserve a slot; it is not a
        // statement that the position closed.
        //
        // Using it as a display veto means a canonically OPEN live position —
        // one with a locked entry snapshot, a passing quantity invariant, and
        // tokens actually in the wallet — leaves the panel the moment that
        // window lapses, and returns on the next successful wallet read. That is
        // the operator's "it drops them off the display", and the 6070 comment
        // in HostWalletTokenTracker already names this exact coupling.
        //
        // So the order is now: an eligible canonical row is shown on its own
        // proof. PositionCloseLedger keeps its veto — a close is a terminal,
        // monotonic fact, not a time-boxed observation. The tracker keeps its
        // veto over rows with NO canonical proof, which is the phantom case
        // 4570 was written for and which the synthetic upsert() path below
        // still runs through both gates.

        // V5.0.7247 — this is the MemeTrader/Solana dashboard. The cached
        // canonical projection is portfolio-wide, so explicitly classified
        // cross-asset positions belong on Crypto Universe, not this card.
        // Blank legacy rows are resolved against canonical identity (and the
        // isolated crypto lane witness) before admission.
        val merged = state.openPositions
            .filter {
                isPaperMode || com.lifecyclebot.engine.truth.CanonicalUiPositionProjection6686
                    .isMemeDashboardOwned7252(it)
            }
            .filter { it.position.isPaperPosition == isPaperMode }
            .filter { ts ->
                if (isPaperMode) return@filter true
                val canonicalProven7132 = try {
                    com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                        .isRuntimeOpenEligible6636(ts.mint, ts.position)
                } catch (_: Throwable) { false }
                if (!canonicalProven7132) return@filter false
                val ledgerClosed7132 = try {
                    com.lifecyclebot.engine.PositionCloseLedger.isClosed(ts.mint)
                } catch (_: Throwable) { false }
                if (ledgerClosed7132) return@filter false
                val capCountable7132 = try {
                    com.lifecyclebot.engine.HostWalletTokenTracker.isCapCountable(ts.mint)
                } catch (_: Throwable) { false }
                if (!capCountable7132) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_PANEL_SHOWN_ON_CANONICAL_OVER_CAP_7132") } catch (_: Throwable) {}
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "OPEN_PANEL_SHOWN_ON_CANONICAL_OVER_CAP_7132",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol} positionId=${ts.position.positionId.take(24)} " +
                                "reason=canonical_open_proven_tracker_cap_evidence_lapsed action=render_row",
                        )
                    } catch (_: Throwable) {}
                }
                true
            }
            .let { rows7213 -> if (isPaperMode) rows7213.distinctBy { it.position.positionId } else dedupeOpenRowsByMint7213(rows7213) }
            .toMutableList()
        val alreadyRendered = merged.map { it.mint }.toMutableSet()
        var latestBuyByMint: Map<String, com.lifecyclebot.data.Trade>? = null
        fun latestBuy(mint: String): com.lifecyclebot.data.Trade? {
            if (mint.isBlank()) return null
            val cached = latestBuyByMint
            if (cached != null) return cached[mint]
            val built = try {
                com.lifecyclebot.engine.TradeHistoryStore.getLatestBuyByMintSnapshot() // V5.0.7351 — whole journal, not the newest 2,000 rows
            } catch (_: Throwable) { emptyMap() }
            latestBuyByMint = built
            return built[mint]
        }
        fun firstPositive(vararg values: Double?): Double = values.firstOrNull { it != null && it.isFinite() && it > 0.0 } ?: 0.0
        fun journalEntryPrice(t: com.lifecyclebot.data.Trade?): Double = if (t == null) 0.0 else firstPositive(
            t.entryPriceSnapshot,
            if (t.entryCostSol > 0.0 && t.entryQtyToken > 0.0) t.entryCostSol / t.entryQtyToken else 0.0,
            t.price,
        )
        fun recoverRenderablePricing(ts: com.lifecyclebot.data.TokenState) {
            val p0 = ts.position
            // V5.0.3964 — UI is not a price-basis authority. Do not mutate an
            // open position from current refs or journal fallbacks; that created
            // entry=$0 / mega-PnL screenshots when the real mint snapshot was
            // missing. The executor must stamp/persist basis before buy commit.
            if (p0.entryPrice > 0.0 && ts.lastPrice > 0.0 && p0.qtyToken > 0.0 &&
                p0.entryMcap > 0.0 && p0.entryLiquidityUsd > 0.0 &&
                p0.entryPriceSource.isNotBlank() && p0.entryPoolAddress.isNotBlank()) return
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_POSITION_UI_BASIS_WAIT") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("OPEN_POSITION_UI_BASIS_WAIT", "mint=${ts.mint.take(10)} symbol=${ts.symbol} entry=${p0.entryPrice} price=${ts.lastPrice} mcap=${p0.entryMcap} liq=${p0.entryLiquidityUsd} source=${p0.entryPriceSource} pool=${p0.entryPoolAddress.take(16)} action=no_ui_repair") } catch (_: Throwable) {}
        }

        fun upsert(mint: String, symbol: String, layer: String, emoji: String,
                   entryPrice: Double, entrySol: Double, entryTime: Long,
                   peakPct: Double, currentPrice: Double, isPaper: Boolean) {
            if (mint.isBlank() || alreadyRendered.contains(mint)) return
            // V5.0.4570 — synthetic sub-trader rows are display fallbacks only;
            // they may not resurrect sold/closed/unjournaled live positions.
            if (isPaper != isPaperMode) return
            if (!isPaper && !liveOpenPanelTruth4570(mint)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_PANEL_SYNTH_STALE_SKIPPED_4570") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle("OPEN_PANEL_SYNTH_STALE_SKIPPED_4570", "mint=${mint.take(10)} symbol=$symbol layer=$layer reason=host_not_open_or_ledger_closed") } catch (_: Throwable) {}
                return
            }
            val existing = state.tokens[mint] ?: merged.firstOrNull { it.mint == mint }
            val buy = latestBuy(mint)
            val recoveredEntry = firstPositive(entryPrice, existing?.position?.entryPrice, journalEntryPrice(buy))
            val recoveredCurrent = firstPositive(currentPrice, existing?.lastPrice)
            val recoveredCost = firstPositive(entrySol, existing?.position?.costSol, buy?.entryCostSol, buy?.sol)
            val existingPos = existing?.position
            val hasMintMarketSnapshot = (existingPos?.entryMcap ?: 0.0) > 0.0 &&
                (existingPos?.entryLiquidityUsd ?: 0.0) > 0.0 &&
                !(existingPos?.entryPriceSource).isNullOrBlank() &&
                !(existingPos?.entryPoolAddress).isNullOrBlank()
            if (recoveredEntry <= 0.0 || recoveredCost <= 0.0 || recoveredCurrent <= 0.0 || !hasMintMarketSnapshot) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_POSITION_UI_BASIS_WAIT") } catch (_: Throwable) {}
                return
            }
            val recoveredQty = firstPositive(existing?.position?.qtyToken, buy?.entryQtyToken, if (recoveredEntry > 0.0 && recoveredCost > 0.0) recoveredCost / recoveredEntry else 0.0)
            val synth = TokenState(mint = mint, symbol = symbol)
            // Seed a complete Position so renderOpenPositions shows entry,
            // size, token qty, P&L%, SOL PnL, USD value, peak/lock badge.
            synth.position = com.lifecyclebot.data.Position(
                qtyToken        = recoveredQty,
                entryPrice      = recoveredEntry,
                entryTime       = entryTime.takeIf { it > 0 } ?: buy?.ts?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                costSol         = recoveredCost,
                highestPrice    = if (peakPct > 0 && recoveredEntry > 0) recoveredEntry * (1.0 + peakPct / 100.0) else firstPositive(recoveredCurrent, recoveredEntry),
                entryPhase      = "sub_trader",
                entryScore      = 0.0,
                isPaperPosition = isPaper,
                tradingMode     = layer,
                tradingModeEmoji = emoji,
                peakGainPct     = peakPct,
                entryLiquidityUsd = existingPos?.entryLiquidityUsd ?: 0.0,
                entryMcap = existingPos?.entryMcap ?: 0.0,
                entryPriceSource = existingPos?.entryPriceSource ?: "",
                entryPoolAddress = existingPos?.entryPoolAddress ?: "",
                entryDex = existingPos?.entryDex ?: "",
                positionId = existingPos?.positionId ?: buy?.positionId.orEmpty(),
                isShitCoinPosition = (layer == "SHITCOIN"),
                isBlueChipPosition = (layer == "BLUE_CHIP"),
                isTreasuryPosition = (layer == "TREASURY"),
            )
            synth.lastPrice = recoveredCurrent
            synth.lastPriceUpdate = System.currentTimeMillis()
            // V5.0.6636 — sub-trader maps are display mirrors, never OPEN
            // authority. A stale lane map may only synthesize a row when its
            // recovered projection still matches the canonical funded lot.
            val canonicalMatch6636 = try {
                com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                    .isRuntimeOpenEligible6636(mint, synth.position)
            } catch (_: Throwable) { false }
            if (!canonicalMatch6636) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_PANEL_SYNTH_REJECTED_CANONICAL_6636") } catch (_: Throwable) {}
                return
            }
            merged += synth
            alreadyRendered += mint
        }

        try {
            // V5.9.495z17 — operator: "open positions panel is supposed to
            // show all held positions on the meme trader in paper and live
            // mode". `getActivePositions()` only returns the *current* mode's
            // map (legacy behaviour), which hides cross-mode positions when
            // the user toggles. Now we explicitly pull BOTH maps via
            // `getActivePositionsForMode()` so a held token always shows
            // regardless of paper/live toggle.
            val shitCoinAll = uiBook8932({ com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositionsForMode(false) })
            shitCoinAll.forEach {
                upsert(it.mint, it.symbol, "SHITCOIN", "HIGH-RISK",
                    entryPrice = it.entryPrice, entrySol = it.entrySol,
                    entryTime = it.entryTime, peakPct = it.peakPnlPct,
                    currentPrice = it.lastSeenPrice, isPaper = it.isPaper)
            }
        } catch (_: Exception) {}
        try {
            val qualityAll = (
                com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositionsForMode(true)
                    .map { it to true } +
                com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositionsForMode(false)
                    .map { it to false }
            )
            qualityAll.forEach { (it, isPaper) ->
                upsert(it.mint, it.symbol, "QUALITY", "STAR",
                    entryPrice = it.entryPrice, entrySol = it.entrySol,
                    entryTime = it.entryTime, peakPct = it.peakPnlPct,
                    currentPrice = it.lastSeenPrice, isPaper = isPaper)
            }
        } catch (_: Exception) {}
        // V5.9.471 — BlueChip skipped here; it has its own dedicated
        // cardBlueChipPositions card. Listing it both places was a
        // double-count (same mint rendered twice with same entry/size).
        try {
            val moonshotAll = uiBook8932({ com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositionsForMode(false) })
            moonshotAll.forEach {
                upsert(it.mint, it.symbol, "MOONSHOT", "FRESH",
                    entryPrice = it.entryPrice, entrySol = it.entrySol,
                    entryTime = it.entryTime, peakPct = it.peakPnlPct,
                    currentPrice = it.lastSeenPrice, isPaper = it.isPaperMode)
            }
        } catch (_: Exception) {}
        // V5.9.763 — operator screenshot V5.9.761: HIM held by Project
        // Sniper at -16.5% (live mode) was visible in the Sniper card
        // but missing from the unified Open Positions panel. Same gap
        // affected Manipulated. Both lanes now contribute their
        // mission/position rosters so a held token always shows in the
        // unified list regardless of which sub-trader owns it.
        try {
            com.lifecyclebot.v3.scoring.ProjectSniperAI.getActiveMissions().forEach { m ->
                upsert(
                    m.mint, m.symbol, "PROJECT_SNIPER", "TARGET",
                    entryPrice = m.entryPrice,
                    entrySol = m.entrySol,
                    entryTime = m.entryTime,
                    peakPct = if (m.entryPrice > 0)
                        ((m.highestPrice - m.entryPrice) / m.entryPrice * 100.0) else 0.0,
                    currentPrice = m.highestPrice,
                    isPaper = com.lifecyclebot.v3.scoring.ProjectSniperAI.isPaperMode,
                )
            }
        } catch (_: Exception) {}
        try {
            com.lifecyclebot.v3.scoring.ManipulatedTraderAI.getActivePositions().forEach { p ->
                upsert(
                    p.mint, p.symbol, "MANIPULATED", "MANIP",
                    entryPrice = p.entryPrice,
                    entrySol = p.entrySol,
                    entryTime = p.entryTime,
                    peakPct = p.peakPnlPct,
                    currentPrice = p.highWaterMark,
                    isPaper = p.isPaper,
                )
            }
        } catch (_: Exception) {}
        // V5.9.1338 — OPERATOR REQUEST: the main Open Positions panel must
        // show the TOP TEN highest movers across ALL lanes, including
        // BlueChip and Treasury. Previously (V5.9.471) these two were
        // excluded to avoid a mint appearing in BOTH this card and their
        // dedicated lane card. The operator has explicitly chosen to accept
        // that lane-card overlap in exchange for a single unified "top 10
        // movers, all lanes" view. The upsert() above dedupes by mint, so a
        // token still never appears twice *within* this list; the only
        // overlap is unified-card vs dedicated lane-card, which is the
        // intended behaviour now. Dedicated cards remain untouched.
        try {
            val blueChipAll = uiBook8932({ com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(false) })
            blueChipAll.forEach {
                upsert(it.mint, it.symbol, "BLUE_CHIP", "\uD83D\uDD37",
                    entryPrice = it.entryPrice, entrySol = it.entrySol,
                    entryTime = it.entryTime, peakPct = it.peakPnlPct,
                    currentPrice = it.lastSeenPrice, isPaper = it.isPaper)
            }
        } catch (_: Exception) {}
        try {
            val treasuryAll = uiBook8932({ com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositionsForMode(false) })
            treasuryAll.forEach {
                val derivedPeak = if (it.entryPrice > 0.0 && it.highWaterMark > 0.0)
                    ((it.highWaterMark - it.entryPrice) / it.entryPrice * 100.0) else 0.0
                upsert(it.mint, it.symbol, "TREASURY", "\uD83D\uDCB0",
                    entryPrice = it.entryPrice, entrySol = it.entrySol,
                    entryTime = it.entryTime, peakPct = derivedPeak,
                    currentPrice = it.currentPrice, isPaper = it.isPaper)
            }
        } catch (_: Exception) {}

        // V5.0.7253 — Open Positions is canonical bot inventory only. Host
        // wallet rows are external holdings unless a canonical position proves
        // AATE opened them. Never synthesize RECOVERED_* trading positions from
        // AUDIO/POPCAT-style user assets (and frozen accounts are excluded at
        // the RPC boundary before they can reach this view).

        // V5.0.7807 — every managed bag on the panel (Field Manual L252). Rows
        // the canonical protective inventory still manages (funded LIVE
        // QUARANTINED, or OPEN rows whose basis failed the 6636 invariant) were
        // filtered out above, which is how the card read "Showing 1; managed
        // total 1/3". They are shown, one per mint, with their basis state.
        val protective7807 = try {
            com.lifecyclebot.engine.truth.OpenPositionPanel7807.protectiveRowsNotShown7807(
                state.tokens, alreadyRendered.toSet(), isPaperMode,
            )
        } catch (_: Throwable) { emptyList() }
        if (protective7807.isNotEmpty()) {
            merged += protective7807
            protective7807.forEach { alreadyRendered += it.mint }
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("OPEN_PANEL_PROTECTIVE_ROWS_SHOWN_7807") } catch (_: Throwable) {}
        }
        val protectiveMints7807 = protective7807.mapTo(HashSet()) { it.mint }

        merged.forEach { recoverRenderablePricing(it) }

        // V5.9.810 / V5.0.6078 — sort by current unrealized gain % descending
        // (best positive movers through deepest negative losers) so the main UI
        // shows the top 10 held rows while footer preserves still-held remainder.
        // Falls back to entryTime when entryPrice/ref aren't set yet
        // (a fresh open with no tick yet) so newly-opened positions
        // still appear before stale ones at 0%/0%.
        // V5.0.7135 — the last gate was a third copy of the same veto.
        //
        // Every row in `merged` has already passed the canonical test at its own
        // entry point, so re-testing here changed nothing for them — its only
        // effect was to delete the held rows the 6040 pass had just rescued, one
        // statement after rescuing them.
        //
        return merged.filter { ts ->
            // V5.0.7807 — a canonical protective-inventory row is canonical-backed.
            val canonical7253 = if (isPaperMode) com.lifecyclebot.engine.truth.CanonicalUiPositionProjection6686
                .isCurrentPaperOpen8521(ts) else ts.mint in protectiveMints7807 || try {
                com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                    .isRuntimeOpenEligible6636(ts.mint, ts.position)
            } catch (_: Throwable) { false }
            canonical7253 &&
                com.lifecyclebot.engine.truth.CanonicalUiPositionProjection6686.isDashboardOwned8521(ts, isPaperMode) &&
                (isPaperMode || !com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.isFrozen(ts.mint))
        }.sortedWith(
            compareByDescending<com.lifecyclebot.data.TokenState> { ts ->
                if (isPaperMode) return@compareByDescending 0.0
                val verdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(ts, "MainActivity.openSort/${ts.symbol}/${ts.mint.take(8)}", emit = false)
                if (verdict.ok) verdict.pnlPct else Double.NEGATIVE_INFINITY
            }.thenByDescending { it.position.entryTime }
        )
    }

    /**
     * V5.9.495z37 — count positions held by lane traders that are NOT
     * in the unified Open Positions list (BlueChip + Treasury have
     * their own cards and are intentionally excluded above to avoid
     * double-counting). Returned count is what the footer label
     * reports so users can confirm none are abandoned.
     */
    /**
     * V5.0.7807 — footer for the Open Positions card. Null when there is
     * nothing to say. Never claims a hidden bag is managed: it lists the
     * wallet-held lane-map mints that have no canonical position by symbol.
     */
    private fun openPanelFooter7807(positions: List<TokenState>, laneHeld: Int): String? {
        val shown = positions.mapTo(HashSet()) { it.mint }
        val held = try { com.lifecyclebot.engine.HostWalletTokenTracker.getActuallyHeldMints() } catch (_: Throwable) { emptySet<String>() }
        val laneMints = LinkedHashSet<String>()
        try { com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositions().forEach { laneMints.add(it.mint) } } catch (_: Throwable) {}
        try { com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositions().forEach { laneMints.add(it.mint) } } catch (_: Throwable) {}
        try { com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositions().forEach { laneMints.add(it.mint) } } catch (_: Throwable) {}
        try { com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositions().forEach { laneMints.add(it.mint) } } catch (_: Throwable) {}
        try { com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositions().forEach { laneMints.add(it.mint) } } catch (_: Throwable) {}
        val notCanonical = laneMints.filter { it.isNotBlank() && it in held && it !in shown }
        if (notCanonical.isEmpty()) {
            return if (shown.isEmpty()) null else "All ${shown.size} managed position(s) shown (cap $OPENPOS_ROW_CAP)."
        }
        val names = notCanonical.take(6).joinToString(", ") { m ->
            (try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(m)?.symbol } catch (_: Throwable) { null })
                ?.takeIf { it.isNotBlank() } ?: m.take(6)
        }
        return "${shown.size} managed position(s) shown. ${notCanonical.size} wallet-held lane mint(s) have no canonical AATE position (not counted as positions): $names${if (notCanonical.size > 6) " …" else ""}" +
            if (laneHeld > 0) " · lane cards below list their own rows." else ""
    }

    /**
     * V5.0.8932 — the lane books a card shows: in LIVE only the live book (paper does not run in LIVE since 8872; its lots are
     * closed out, never held), in PAPER both (a live lot still held is real money and must stay visible).
     */
    private fun <T> uiBook8932(paper: () -> List<T>, live: () -> List<T>): List<T> {
        val isLive = try { com.lifecyclebot.engine.RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }
        return if (isLive) live() else paper() + live()
    }

    private fun countLaneHeldPositions(unified: List<TokenState>): Int {
        val seen = unified.map { it.mint }.toMutableSet()
        var n = 0
        try {
            val bc = uiBook8932({ com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositionsForMode(false) })
            for (p in bc) if (p.mint !in seen) { seen.add(p.mint); n++ }
        } catch (_: Throwable) {}
        try {
            val tre = uiBook8932({ com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositionsForMode(true) }, { com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositionsForMode(false) })
            for (p in tre) if (p.mint.isNotBlank() && p.mint !in seen) { seen.add(p.mint); n++ }
        } catch (_: Throwable) {}
        return n
    }

    // ════════════════════════════════════════════════════════════════════
    // V5.9.1493 — OPEN-POSITION CARD CACHE (operator design: "build it once,
    // use it until sold, store in token cache on host device"). The previous
    // renderOpenPositions did llOpenPositions.removeAllViews() + a full inline
    // rebuild of EVERY row whenever the structural hash flipped — and ONE
    // position open/close/resize rebuilt ALL 34 cards (146-View construction
    // each) on the main thread → the 12.7s frame gap in snapshot 5.0.3499.
    //
    // Fix: cache each position's row View keyed by mint. Build the heavy static
    // chrome (logo, symbol, entry, size, badges) ONCE when the position first
    // appears; on every subsequent render REUSE the cached View and mutate only
    // the live TextViews in place (PnL%, PnL◎, USD value, trail, lock). Sold
    // mints are evicted (removeView). This is true View recycling — no teardown,
    // no reconstruction, structural source fix (no loop/UI throttles).
    private class OpenPosCard(
        val rowView: android.view.View,
        val pnlPctTv: android.widget.TextView,
        val pnlSolTv: android.widget.TextView,
        val usdTv: android.widget.TextView,
        val trailLockTv: android.widget.TextView?,
        val barView: android.view.View,
        val dividerView: android.view.View,
        var staticHash: Int,
        val markTv7807: android.widget.TextView? = null,
    )
    // Insertion-ordered so we can cheaply diff against the desired sort order.
    private val openPosCardCache = LinkedHashMap<String, OpenPosCard>(48)

    /** V5.0.8080 — the lock the lifecycle hold will actually fire, for the position card (projection only). */
    private fun holdLockText8080(ts: com.lifecyclebot.data.TokenState): String? =
        try { com.lifecyclebot.engine.LifecycleHold8065.displayLock8080(ts)?.let { "hold lock +${it.first.toInt()}%" } } catch (_: Throwable) { null }

    /** V5.0.8979 — the doctrine's own exit for a meme position (rider to 10x / stop / trail line); null when it does not own it. */
    private fun doctrineLockText8979(ts: com.lifecyclebot.data.TokenState, gainPct: Double, peakPct: Double): String? =
        com.lifecyclebot.engine.RunnerDoctrine8584.lockText8979(ts, gainPct, peakPct)

    private fun publishOpenLaneCounts7012(positions: List<TokenState>) {
        try {
            laneCounts7011 = positions.asSequence().filter { it.position.isOpen }
                .groupingBy { it.position.tradingMode.ifBlank { "OTHER" }.uppercase() }.eachCount()
        } catch (_: Throwable) { /* presentation only */ }
    }

    private fun openPositionStructureHash(positions: List<TokenState>): Int = positions.map {
            val p = it.position
            val verdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(it, "MainActivity.openHash/${it.symbol}/${it.mint.take(8)}", emit = false)
            val gainBand = if (verdict.ok) kotlin.math.floor(verdict.pnlPct / 5.0).toInt() else 0
            "${it.mint}|${p.costSol}|${p.qtyToken}|${p.isPaperPosition}|${p.pendingVerify}|$gainBand"
        }.hashCode()

    private fun renderOpenPositions(positionsIn8581: List<TokenState>, preSorted6078: Boolean = false) {
        // V5.0.8581 — owner: "the open positions display on the paper meme trader is totally different to live". A paper
        // session's meme positions render on the SAME cards as live; its other desks' positions (crypto alts, stocks,
        // perps ...) stay on their own desk screens, exactly as in LIVE. The compact portfolio rows remain only for a paper
        // book that holds no meme position.
        val positions = com.lifecyclebot.engine.truth.PaperPortfolioDisplay8521.memeCardsLikeLive8581(positionsIn8581)
        if (renderPaperPortfolio8521(positions)) return
        // V5.0.7012 — publish lane occupancy for the hero's pressure strip.
        // This function is the one place holding the canonical open-position
        // list, so it is the only honest place to count lanes from. Cheap: one
        // grouping over a list already in hand, no new state and no new source.
        publishOpenLaneCounts7012(positions)

        // V5.9.749 — STRUCTURAL-only hash. Excludes ts.ref (live price) on
        // purpose: price drift from the 1Hz tick loop must NOT trigger a
        // full card rebuild — that was the dominant ANR blocker (92.8%
        // stall per pipeline snapshot). Structural rebuild only fires
        // when a position is added/removed/resized or flips paper↔live.
        val runtimeActive = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
        // V5.9.1363 P0.5 — ANR ROOT CAUSE. The previous gainBucket = round(gain%
        // * 1000) is 0.1% resolution — i.e. it IS live price drift, despite the
        // comment claiming to exclude it. Every 1Hz tick moves a live meme
        // position's PnL by >0.1%, flipping this hash, forcing structuralChange=
        // true → a full llOpenPositions.removeAllViews() + 10-card rebuild EVERY
        // TICK. That is the dominant main-thread ANR (snapshot: buildTokenCard 62%
        // stall, frame gaps to 57s). The throttle below never engaged because the
        // hash never matched. Fix: coarsen to a 5% structural band so 1Hz jitter
        // no longer triggers a teardown, while genuine moves (add/remove/resize/
        // paper-flip/big P&L regime shift) still flip the hash and render NOW.
        // Per-row live numbers continue to repaint in-place via the throttled
        // refresh path without a full rebuild. (operator doctrine: fix at the
        // structural source, never throttle the loop.)
        val openHash = openPositionStructureHash(positions)
        // V5.9.1337 — STRUCTURAL CHANGES RENDER IMMEDIATELY; only redundant
        // price-tick repaints are throttled. The previous 20s blanket throttle
        // (while runtimeActive) blacked out the Open Positions LIST for up to
        // 20 seconds after a position opened/closed/resized — the operator
        // screenshot showed "0.332◎ at risk" in the header while the row list
        // below was empty, because the header text and the row rebuild ran on
        // different cadences. Unacceptable: open positions are the single most
        // important thing on screen.
        //
        // The fix preserves the ANR protection that motivated the throttle:
        // openHash is a STRUCTURAL hash (mint/size/qty/paper/gainBucket) that
        // deliberately excludes live price drift, so 1Hz price ticks do NOT
        // change it. Therefore:
        //   - hash UNCHANGED  → nothing structural happened → keep the throttle
        //                       (this is the pure-repaint ANR path we must damp).
        //   - hash CHANGED    → a position was added/removed/resized/flipped
        //                       → render NOW, no time gate. These events are
        //                       rare relative to scan ticks, so they cannot
        //                       ANR the UI, and the user must see them instantly.
        val nowMs = System.currentTimeMillis()
        val structuralChange = openHash != lastOpenPosHash
        if (!structuralChange) {
            // No structural change. Allow an occasional refresh (badges/footer)
            // but never more often than the min interval, and never block forever.
            val minRenderIntervalMs = if (runtimeActive) 8_000L else OPEN_POS_MIN_RENDER_INTERVAL_MS
            if (nowMs - lastOpenPosRenderMs < minRenderIntervalMs && lastOpenPosRenderMs > 0L) {
                return
            }
        }
        lastOpenPosHash = openHash
        lastOpenPosRenderMs = nowMs
        // V5.9.923 — DUP-SYMBOL DISAMBIGUATION. Operator screenshots show
        // two open "Luisa" positions (on different mints, different lanes,
        // different entry prices). Symbol alone is no longer unique — add a
        // mint-suffix in the row title whenever the same symbol appears on
        // multiple positions in this render set. Includes lane-private
        // stores via UnifiedPositionRegistry so the suffix appears even
        // when the duplicate lives on the Treasury / Moonshot / etc. card.
        val duplicateSymbols: Set<String> = try {
            val symbolToMints = HashMap<String, HashSet<String>>(16)
            // Open Positions card contents:
            for (t in positions) {
                if (t.symbol.isNotBlank()) {
                    symbolToMints.getOrPut(t.symbol.uppercase()) { HashSet() }.add(t.mint)
                }
            }
            // V5.9.1017 — do NOT call UnifiedPositionRegistry.snapshotAllOpen()
            // from the UI render path. Snapshot showed it on the main-thread ANR stack.
            symbolToMints.entries.filter { it.value.size >= 2 }.map { it.key }.toSet()
        } catch (_: Throwable) { emptySet() }
        // V5.0.6567 — stable hierarchy: text-only refreshes never detach/re-add
        // cached rows. Rebuild ordering only when the structural hash changes.
        if (structuralChange) llOpenPositions.removeAllViews()
        // V5.9.495z37 — operator-reported confusion: tSpaceX / TCLAW /
        // TripleT / GMAR / MAGA / ROAF appear in lane cards (Blue Chip
        // Trades / Treasury Scalps / Moonshot) but NOT in Open
        // Positions. The bot DOES still manage them — they live in
        // their dedicated trader's position map and TP/SL ticks
        // continue. The Open Positions card omits them only to avoid
        // double-counting the same mint twice on screen. Surface that
        // explicitly so users know nothing has been dropped.
        try {
            val laneHeld = countLaneHeldPositions(positions)
            val laneFooterId = "OPEN_POS_LANE_FOOTER".hashCode()
            // Reuse a single TextView across renders rather than
            // adding one each tick.
            var footer = llOpenPositions.parent?.let { p ->
                (p as? android.view.ViewGroup)?.findViewById<TextView>(laneFooterId)
            }
            if (footer == null) {
                footer = TextView(this).apply {
                    id = laneFooterId
                    textSize = 11f
                    setTextColor(AateUi.TEXT_SECONDARY)
                    setPadding(0, 8, 0, 0)
                }
                (llOpenPositions.parent as? android.view.ViewGroup)?.addView(footer)
            }
            // V5.0.7807 — no "Showing 1; managed total 1/3". Every canonical /
            // protective bag is a row now; the footer names exactly what is
            // wallet-held in a lane map but has no canonical AATE position, or
            // says that everything managed is shown (Field Manual L252).
            val footerText7807 = openPanelFooter7807(positions, laneHeld)
            if (footerText7807 != null) {
                footer.text = footerText7807
                footer.visibility = android.view.View.VISIBLE
            } else {
                footer.visibility = android.view.View.GONE
            }
        } catch (_: Throwable) { /* best-effort */ }
        // V5.9.495z36 — surface a clear PAPER/LIVE/MIXED chip on the
        // Open Positions header. Operator-reported "paper positions
        // polluting live UI" — leave no doubt about which mode each
        // row is in.
        try {
            val chip = findViewById<TextView>(R.id.tvOpenPositionsModeChip)
            if (chip != null) {
                val paperCount = positions.count { it.position.isPaperPosition }
                val liveCount = positions.size - paperCount
                val diamondCount = positions.count { it.position.tradingMode.equals("DIAMOND_HANDS", true) || it.position.isLongHold }
                val sharkCount = positions.count { it.position.tradingMode.equals("INSIDER_SHARK", true) || it.source.contains("INSIDER", true) || it.source.contains("SHARK", true) }
                val laneChip = buildString {
                    if (diamondCount > 0) append(" · DIAMOND $diamondCount expand=3x")
                    if (sharkCount > 0) append(" · SHARK $sharkCount")
                }
                chip.text = when {
                    positions.isEmpty()     -> ""
                    liveCount == 0          -> "PAPER$laneChip"
                    paperCount == 0         -> "LIVE$laneChip"
                    else                    -> "PAPER ${paperCount} paper · LIVE ${liveCount} live$laneChip"
                }
                chip.setTextColor(when {
                    paperCount > 0 && liveCount > 0 -> AateUi.AMBER  // mixed = amber
                    paperCount > 0                  -> 0xFFB58CFF.toInt()  // paper = purple
                    else                            -> AateUi.GREEN  // live = green
                })
            }
        } catch (_: Throwable) { /* best-effort */ }
        val sdf = openPosTimeSdf  // V5.9.1070 — class-field, no ICU init
        val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

        // V5.9.802 — operator audit Fix (b): defensive render cap.
        // Build-5.0.2741 forensic showed 122 open positions × full
        // LinearLayout rebuild → maxFrameGap 30,947 ms, ANR top-site
        // [16] buildTokenCard + [15] renderOpenPositions. The
        // V5.9.749 hash-+-2s-interval dedupe stopped most cardless
        // tick rebuilds but did NOT cap the per-rebuild card count.
        // V5.9.1234 / V5.0.6078 — operator requirement: Open Positions must
        // show exactly the top ten currently held rows when ≥10 exist, ordered
        // from strongest positive gain down toward negative gain. Rows beyond
        // 10 stay held/managed and are surfaced in the footer instead of being
        // silently lost.
        val RENDER_CAP = OPENPOS_ROW_CAP
        // V5.9.810 — sort by current unrealized gain % descending. When
        // we have to cap, the strongest movers always stay visible and
        // the deepest losers fall off the bottom (they're managed by
        // the engine regardless of whether they're painted). Tie-break
        // on entryTime so a fresh 0%/0% open beats a stale 0%/0% open.
        // V5.9.1474 — open-positions sort stays on Main BY DESIGN: it runs over the
        // mode-filtered + synthesized open list (buildUnifiedOpenPositions), which is
        // small (<=~40), NOT the 500-token map. The watchlist 500-item TimSort is the
        // offloaded one. Per-tick rebuild is already prevented by the structural-band
        // hash above; this sort is cheap and must match the exact passed source.
        val sortedByGain = if (preSorted6078) positions else positions.sortedWith(
            compareByDescending<com.lifecyclebot.data.TokenState> { ts ->
                val verdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(ts, "MainActivity.renderSort/${ts.symbol}/${ts.mint.take(8)}", emit = false)
                if (verdict.ok) verdict.pnlPct else Double.NEGATIVE_INFINITY
            }.thenByDescending { it.position.entryTime }
        )
        val capped = if (sortedByGain.size > RENDER_CAP) sortedByGain.take(RENDER_CAP) else sortedByGain
        val hiddenHeld6039 = if (sortedByGain.size > RENDER_CAP) sortedByGain.drop(RENDER_CAP) else emptyList()
        val hiddenCount = positions.size - capped.size
        // V5.9.1493 — track which mints we render this pass so we can evict
        // sold positions from the cache afterwards.
        val renderedMints = HashSet<String>(capped.size * 2)
        capped.forEach { ts ->
            val pos     = ts.position
            // Defense in depth against a snapshot/quarantine race: an
            // invariant-broken row can never authorize PnL, peak, trail, or
            // lock calculations even for the few milliseconds before the
            // next canonical-gated list refresh removes it.
            val invariantBroken6500 = try {
                // QuantityInvariantAuthority6500.check(ts.mint, pos).ok is
                // enforced inside the unified 6636 admission gate below.
                !com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                    .isRuntimeOpenEligible6636(ts.mint, pos)
            } catch (_: Throwable) { true }
            // V5.0.6321 → 6323 — CANONICAL FILL OVERRIDE (§8 continued).
            // If the wallet has verified the fill for this mint, prefer the
            // immutable on-chain entry snapshot over ts.position.entryPrice
            // and ts.position.qtyToken. Closes the Pilly-style "position
            // card shows Entry $0.00000587 while journal has $0.00009761"
            // divergence at the display layer.
            //
            // V5.0.6323 UNITS FIX. ts.position.entryPrice is USD/token
            // (written from proofEntryUsd in completeVerifiedLiveBuyWithProof).
            // The 6321 code preferred entryPriceSol which is SOL/token —
            // that produced a ~1/solPrice (≈1/150) mismatch between the
            // Entry: label on the card and every other USD-priced surface
            // (journal, sell toast, dashboard). Always take USD first.
            val fill6321 = if (pos.isPaperPosition) null else try { com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(ts.mint) } catch (_: Throwable) { null }
            // V5.0.8078 — ONE PRICE, ONE BASIS, EVERY SCREEN: the card and the detail sheet read the same view
            // (canonical remaining qty / entry / remaining cost + the verified exit-economic mark).
            val view8078 = try { com.lifecyclebot.engine.truth.PositionDisplayTruth8078.view(ts) } catch (_: Throwable) { null }
            val entryPriceForCard6321: Double = view8078?.takeIf { it.canonicalBasis }?.entryUsd
                ?: fill6321?.entryPriceUsd?.takeIf { it > 0.0 } ?: pos.entryPrice
            val entryQtyForCard6321: Double = view8078?.takeIf { it.canonicalBasis }?.qty
                ?: fill6321?.walletVerifiedQty?.takeIf { it > 0.0 } ?: pos.qtyToken
            // V5.0.6412 — COST-BASIS REPAIR AUTHORITY.
            // Screenshot showed ANTHROPIC "-100.0% Size 0.0000◎" while the
            // wallet held 4667 tokens at $0.000148 — an actual +277%
            // winner. pos.costSol had gone to zero while qtyToken and
            // entryPrice were intact, so PnL blew up. Reconstruct the
            // trustworthy cost basis from qty × entryPrice / solPrice
            // whenever the ledger value is missing. Read-only; the
            // position record isn't mutated here (SQLite portfolio store
            // repair lands in a follow-up commit).
            val repairedCostSol6412 = view8078?.takeIf { it.canonicalBasis && it.costSol > 0.0 }?.costSol ?: try {
                com.lifecyclebot.engine.truth.PositionCostBasisRepair6412.repairedCostSol(
                    mint = ts.mint, symbol = ts.symbol,
                    qtyToken = entryQtyForCard6321,
                    entryPriceUsd = entryPriceForCard6321,
                    priorCostSol = pos.costSol,
                    solPriceUsd = solPrice,
                )
            } catch (_: Throwable) { pos.costSol }
            val pnlVerdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(ts, "MainActivity.renderRow/${ts.symbol}/${ts.mint.take(8)}", emit = true)
            // V5.0.6323 — CANONICAL BASIS FOR PnL (operator directive: real
            // price data, no clamps). When the canonical registry has a
            // wallet-verified fill for this mint, ALWAYS compute PnL as
            // (currentUsd / canonicalEntryUsd - 1) so the position card
            // math matches the immutable on-chain entry and the journal.
            // OpenPnlSanity.inspect is still used as the trust gate — if
            // it rejects the basis (bad source, extreme ratio, etc.) we
            // fall through to its untrusted verdict. Otherwise we prefer
            // the canonical price over ts.position.entryPrice which can
            // drift from lane reclassification / WebSocket healers.
            var basisTrusted = pnlVerdict.ok && !invariantBroken6500
            var gainPct = if (basisTrusted) pnlVerdict.pnlPct else 0.0
            if (basisTrusted) {
                val canonicalEntryUsd = fill6321?.entryPriceUsd?.takeIf { it > 0.0 } ?: 0.0
                val currentUsd = ts.ref
                if (canonicalEntryUsd > 0.0 && currentUsd.isFinite() && currentUsd > 0.0) {
                    val recomputedPct = (currentUsd / canonicalEntryUsd - 1.0) * 100.0
                    // V5.0.6907 §VALIDATE_THE_PAIR_YOU_ACTUALLY_PAINT.
                    // The comment above says "OpenPnlSanity.inspect is still
                    // used as the trust gate", but the verdict it produced was
                    // for (pos.entryPrice, ts.ref) — and this block then
                    // substitutes a DIFFERENT entry basis, from the canonical
                    // fill registry, that the authority never saw. Approving
                    // one pair and rendering another is how an unvalidated
                    // basis reaches the screen no matter how good the gate is.
                    // Re-inspect the substituted pair; on rejection keep the
                    // verdict's own sanitised value rather than the unproven
                    // recomputation, which also makes the card agree with the
                    // exit engine instead of contradicting it.
                    val canonVerdict6907 = if (recomputedPct.isFinite()) try {
                        com.lifecyclebot.engine.OpenPnlSanity.inspect(
                            entryPrice = canonicalEntryUsd,
                            currentPrice = currentUsd,
                            entrySource = pos.entryPriceSource,
                            currentSource = ts.lastPriceSource,
                            entryPool = pos.entryPoolAddress,
                            currentPool = ts.lastPricePoolAddr,
                            context = "MainActivity.canonicalBasis6907/${ts.symbol}/${ts.mint.take(8)}",
                            emit = false,
                            mint = ts.mint,
                            tokenDecimals = ts.tokenMap.decimals ?: -1,
                        )
                    } catch (_: Throwable) { null } else null
                    if (recomputedPct.isFinite() && canonVerdict6907?.ok == true) {
                        if (kotlin.math.abs(recomputedPct - gainPct) > 1.0) {
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UI_PNL_RECOMPUTED_FROM_CANONICAL_6323") } catch (_: Throwable) {}
                        }
                        gainPct = recomputedPct
                    } else if (recomputedPct.isFinite()) {
                        try {
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UI_CANONICAL_BASIS_REFUSED_6907")
                            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                                "UI_CANONICAL_BASIS_REFUSED_6907",
                                "mint=${ts.mint.take(10)} sym=${ts.symbol} canonEntry=$canonicalEntryUsd " +
                                    "posEntry=${pos.entryPrice} mark=$currentUsd wouldPaint=${"%.1f".format(recomputedPct)}% " +
                                    "keptPct=${"%.1f".format(gainPct)}% reason=${canonVerdict6907?.reason ?: "INSPECT_FAILED"} " +
                                    "action=keep_validated_verdict_do_not_paint_unproven_basis",
                            )
                        } catch (_: Throwable) {}
                    }
                }
            }
            // V5.0.6412 — PHANTOM -100% GUARD.
            // Screenshot showed ANTHROPIC "-100.0%" while the token was at
            // $0.000148 (up +130.94% on the wallet chart). Root cause is
            // a stale/zero ts.ref mark: (0 - entryPrice) / entryPrice = -100%.
            // Refuse to display an extreme -100% loss when we have a real
            // token balance in the position and the mark is either zero or
            // absurdly below the entry (>= -95%). Show "basis wait" so the
            // exit coordinator and learning loop don't act on the phantom.
            if (basisTrusted && gainPct <= -95.0 && entryQtyForCard6321 > 0.0) {
                val currentUsd = ts.ref
                val phantomMark = !currentUsd.isFinite() || currentUsd <= 0.0 ||
                    (entryPriceForCard6321 > 0.0 && currentUsd < entryPriceForCard6321 * 0.01)
                if (phantomMark) {
                    basisTrusted = false
                    gainPct = 0.0
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "UI_PHANTOM_LOSS_SUPPRESSED_6412",
                            "mint=${ts.mint.take(10)} sym=${ts.symbol} entryUsd=$entryPriceForCard6321 markUsd=$currentUsd qty=$entryQtyForCard6321 reason=stale_or_zero_mark",
                        )
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UI_PHANTOM_LOSS_SUPPRESSED_6412")
                    } catch (_: Throwable) {}
                }
            }
            // V5.0.6537 §UI_ECONOMIC_INVARIANT — the operator's TNOS / Morty /
            // SPACES / SRM / POPCAT / MOBILE / Buddy / Pistacia screenshot
            // showed +7592% … +12639% gains with token counts and SOL PnL
            // that only reconcile if the position was minted with units-
            // mismatched math. Reuse the newly-added economic invariant so
            // the UI marks these rows the same way it already marks the
            // canonical-vs-runtime broken rows: hide the astronomical %
            // print and suppress the PnL row until the row is quarantined
            // or repaired by the sweep.
            val economicBroken6537 = try {
                com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                    .economicNotionalCheck6537(pos)
                    ?.let { !it.ok } ?: false
            } catch (_: Throwable) { false }
            if (economicBroken6537 && basisTrusted) {
                basisTrusted = false
                gainPct = 0.0
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "UI_ECONOMIC_INVARIANT_SUPPRESSED_6537",
                        "mint=${ts.mint.take(10)} sym=${ts.symbol} " +
                            "qty=${pos.qtyToken} entryUsd=${pos.entryPrice} " +
                            "costSol=${pos.costSol} action=hide_astronomical_pnl_until_quarantine_sweep",
                    )
                    com.lifecyclebot.engine.PipelineHealthCollector
                        .labelInc("UI_ECONOMIC_INVARIANT_SUPPRESSED_6537")
                } catch (_: Throwable) {}
            }
            if (view8078 != null && !invariantBroken6500 && !economicBroken6537 &&
                !(view8078.pnlPct <= -95.0 && !view8078.markVerified)) {
                basisTrusted = view8078.basisOk
                gainPct = if (view8078.basisOk) view8078.pnlPct else 0.0
            }
            val needsExitQuote = !pos.isPaperPosition && (view8078?.solanaPosition ?: !ts.mint.contains('|'))
            if (needsExitQuote) {
                basisTrusted = basisTrusted && view8078?.canDisplayPnl(false) == true
                gainPct = if (basisTrusted) view8078?.executablePnlPct ?: 0.0 else 0.0
            }
            val pnlPending = if (needsExitQuote && view8078?.basisOk == true &&
                view8078.executablePnlSol == null) "exit quote pending" else "basis wait"
            val gainCol = if (!basisTrusted) muted else if (gainPct >= 0) green else red
            val pnlSol  = if (basisTrusted) view8078?.executablePnlSol ?: (repairedCostSol6412 * gainPct / 100.0) else 0.0

            // V5.6.18: Use actual token quantity from position, not calculated value
            // V5.0.6321 — prefer canonical qty when available (wallet-verified).
            val tokenAmount = entryQtyForCard6321
            val currentValue = if (basisTrusted && needsExitQuote) view8078?.valueSol ?: 0.0 else repairedCostSol6412 + pnlSol  // Current value in SOL (V5.0.6412 uses repaired basis)
            val valueUsd = currentValue * solPrice
            val routeTruth6030 = try { com.lifecyclebot.engine.RealPriceLock.lastRouteTruth(ts.mint) } catch (_: Throwable) { null }
            val entryRoute6100 = listOf(pos.entryPriceSource, pos.entryPoolAddress, ts.lastPricePoolAddr, ts.pairAddress, ts.source, ts.tokenMap.routeStatus)
                .firstOrNull { it.isNotBlank() && !it.equals("UNKNOWN", ignoreCase = true) }
                ?.take(28)
                ?: ""
            val routeTruthText6030 = when {
                !basisTrusted -> pnlPending
                pos.isPaperPosition -> "PAPER unrealized"
                routeTruth6030 != null -> "UNREALIZED · ROUTE ~${"%.1f".format(routeTruth6030.impliedRatio)}x${if (routeTruth6030.ok) " ok" else " claim-mismatch"}"
                gainPct >= 500.0 && entryRoute6100.isNotBlank() -> "UNREALIZED · entry route ${entryRoute6100}"
                gainPct >= 500.0 -> "UNREALIZED · route pending"
                else -> "UNREALIZED"
            }
            renderedMints.add(ts.mint)

            // V5.9.1493 — STATIC-CONTENT HASH. Everything that does NOT change on
            // a price tick: identity, entry, size, paper/live, dup-suffix, active
            // selection. If this matches the cached card, the heavy chrome (logo,
            // symbol, entry, size rows) is identical and we ONLY mutate the live
            // numbers (PnL%/◎/USD/trail/lock + bar colour) in place — no rebuild.
            // V5.0.7807 — basis state, lane and management state on every row,
            // plus the live mark and its age (Field Manual L252 / L372).
            val basis7807 = try {
                com.lifecyclebot.engine.truth.OpenPositionPanel7807.basisFor7807(ts, invariantBroken6500)
            } catch (_: Throwable) { com.lifecyclebot.engine.truth.OpenPositionPanel7807.BasisState7807.BASIS_UNCERTAIN }
            val markLine7807 = if (view8078 != null) {
                val mk = view8078.markUsd.takeIf { it.isFinite() && it > 0.0 }?.fmtPrice() ?: "—"
                val age = if (view8078.markAgeMs >= 0L) "${view8078.markAgeMs / 1000L}s" else "n/a"
                "Mark $mk · ${view8078.markTag} $age"
            } else com.lifecyclebot.engine.truth.OpenPositionPanel7807.markLine7807(
                ts.ref.takeIf { it.isFinite() && it > 0.0 }?.fmtPrice() ?: "—",
                System.currentTimeMillis(), ts.lastPriceUpdate,
            )
            val staticHash = (
                basis7807.ordinal * 101 +
                ts.mint.hashCode() * 31 +
                pos.entryPrice.hashCode() * 17 +
                pos.costSol.hashCode() * 13 +
                pos.qtyToken.hashCode() * 7 +
                (view8078?.entryUsd ?: 0.0).hashCode() * 19 +
                (view8078?.qty ?: 0.0).hashCode() * 23 +
                (view8078?.costSol ?: 0.0).hashCode() * 29 +
                pos.isPaperPosition.hashCode() * 5 +
                invariantBroken6500.hashCode() * 11 +
                (if (duplicateSymbols.contains(ts.symbol.uppercase())) 1 else 0) * 3 +
                (if (pos.entryTime > 0L) 0 else 1)
            )
            val cached = openPosCardCache[ts.mint]
            if (cached != null && cached.staticHash == staticHash) {
                // ── REUSE PATH — update only the live fields, no View construction.
                cached.pnlPctTv.text = if (basisTrusted) "%+.1f%%".format(gainPct) else pnlPending
                cached.pnlPctTv.setTextColor(gainCol)
                cached.pnlSolTv.text = if (basisTrusted) "%+.4f◎".format(pnlSol) else "—"
                cached.pnlSolTv.setTextColor(gainCol)
                cached.usdTv.text = if (basisTrusted && solPrice > 0) "≈\$%.2f · %s".format(valueUsd, routeTruthText6030) else "≈\$— · $pnlPending"
                cached.markTv7807?.text = markLine7807
                cached.barView.setBackgroundColor(gainCol)
                // live trail + lock (mirror the build-path math). Never mutate peak/lock off untrusted basis.
                if (!basisTrusted) {
                    cached.trailLockTv?.visibility = android.view.View.GONE
                } else {
                }
                val holdSecR = ((System.currentTimeMillis() - pos.entryTime) / 1000.0).coerceAtLeast(0.0)
                val volR = ts.volatility ?: 50.0
                val fluidStopR = try {
                    com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                        modeDefaultStop = 20.0, currentPnlPct = gainPct,
                        peakPnlPct = kotlin.math.max(pos.peakGainPct, gainPct),
                        holdTimeSeconds = holdSecR, volatility = volR,
                    )
                } catch (_: Exception) { Double.NaN }
                val fluidTrailR = try {
                    com.lifecyclebot.v3.scoring.FluidLearningAI.fluidTrailPct(gainPct)
                } catch (_: Exception) { Double.NaN }
                if (basisTrusted) run {
                    val doctrineR8979 = doctrineLockText8979(ts, gainPct, kotlin.math.max(pos.peakGainPct, gainPct))
                    val tpTxtR = when {   // V5.0.8979 — a doctrine position's trail is its own line, not the fluid trail
                        !fluidTrailR.isNaN() && gainPct > 3.0 && doctrineR8979 == null -> "trail ${fluidTrailR.toInt()}%"
                        else -> null
                    }
                    val slTxtR = holdLockText8080(ts) ?: doctrineR8979 ?: when { // V5.0.8080 card is a projection: never writes the canonical peak
                        !fluidStopR.isNaN() && fluidStopR > 0.0 -> "lock +${fluidStopR.toInt()}%"
                        !fluidStopR.isNaN() && fluidStopR < 0.0 -> "SL ${fluidStopR.toInt()}%"
                        else -> null
                    }
                    val labelR = listOfNotNull(tpTxtR, slTxtR).joinToString("  ")
                    if (cached.trailLockTv != null) {
                        if (labelR.isNotEmpty()) {
                            cached.trailLockTv.text = labelR
                            cached.trailLockTv.visibility = android.view.View.VISIBLE
                        } else {
                            cached.trailLockTv.visibility = android.view.View.GONE
                        }
                    }
                }
                if (structuralChange) {
                    (cached.rowView.parent as? android.view.ViewGroup)?.removeView(cached.rowView)
                    (cached.dividerView.parent as? android.view.ViewGroup)?.removeView(cached.dividerView)
                    llOpenPositions.addView(cached.rowView)
                    llOpenPositions.addView(cached.dividerView)
                }
                return@forEach
            }
            // ── BUILD PATH — construct once, cache, then reuse on later renders.
            // Live TextView handles captured during build for the reuse path.
            var pnlPctTvRef: android.widget.TextView? = null
            var pnlSolTvRef: android.widget.TextView? = null
            var usdTvRef: android.widget.TextView? = null
            var trailLockTvRef: android.widget.TextView? = null
            var barViewRef: android.view.View? = null

            // V5.0.7007 §THE_ROW_WAS_SIZED_IN_RAW_PIXELS.
            //
            // Operator: "while maintaining proper structure."
            //
            // Every box in this row was a raw PIXEL literal — a 40x40 logo, a
            // 4px accent bar, 12px padding. On a 3x-density phone that draws
            // the logo at about 13dp: a smudge beside 14sp text. And because
            // the text here is set in sp (scale-aware) while the boxes around
            // it were px (not), raising the system font size stretched the type
            // while the containers stayed fixed — the structure came apart
            // exactly when the operator most needed it to hold.
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp7007(9), 0, dp7007(9))
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            // V5.0.7007 §THE_LOGOS_WERE_OFF_WHENEVER_THE_BOT_WAS_ON.
            //
            // Operator: "ensure open positions get their token logos on the
            // displays."
            //
            // They were never going to. Two separate defects sat here:
            //
            // 1. `if (runtimeActive)` swapped every logo for a coloured "●".
            //    V5.9.1229 added that to shed ANR load, and the condition is
            //    "the bot is running" — which is the entire time the operator
            //    is looking at this screen. The logo branch was effectively
            //    dead code. The ANR it was defending against is now measured
            //    at 1 hint and 0.2% of uptime (5.0.7003 snapshot), down from
            //    21.7%, and renderOpenPositions only rebuilds on a STRUCTURAL
            //    change (see the hash at the top of this function), not on the
            //    1Hz price tick — so the load happens when a position opens or
            //    closes, not every second.
            //
            // 2. The DexScreener fallback URL had no file extension:
            //       .../tokens/solana/${ts.mint}      <- 404, always
            //    while the hero card 40 lines up uses the same URL WITH `.png`
            //    and works. So even the rare non-runtime render fell through
            //    to the placeholder. Both call sites now build the URL the
            //    same way.
            //
            // Coil keeps its own memory + disk cache, so a logo is fetched once
            // per mint per session and every later rebuild is a cache read.
            val logoImg = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp7007(36), dp7007(36)).also { it.marginEnd = dp7007(10) }
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                contentDescription = "${ts.symbol.ifBlank { "Token" }} logo"
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                val cachedLogo = try { ts.logoUrl.ifBlank { null } } catch (_: Exception) { null }
                load(cachedLogo ?: "https://cdn.dexscreener.com/tokens/solana/${ts.mint}.png") {
                    crossfade(true); placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable()); allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImg)

            // V5.0.7009 — the render's per-row sparkline.
            //
            // Every position row in the render carries its own price trace, and
            // it is the fastest read on the whole screen: shape before number.
            // ts.history is already a bounded 300-candle deque maintained by the
            // open-position tick, so this is a projection of data the app is
            // holding anyway — no new fetch, no new state.
            //
            // Kept deliberately cheap: last 24 candles, no fill, no pulsing head
            // (those are for the hero curve), and SparklineView7009.setSeries()
            // no-ops on an unchanged series so the 1Hz tick cannot restart a
            // draw animation across a long list. This function only rebuilds on
            // a STRUCTURAL change anyway.
            run {
                val pts = try {
                    val h = ts.history
                    if (h.size >= 4) {
                        val take = h.toList().takeLast(24)
                        FloatArray(take.size) { i -> take[i].priceUsd.toFloat() }
                    } else null
                } catch (_: Throwable) { null }
                if (pts != null && pts.size >= 4) {
                    row.addView(SparklineView7009(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp7007(46), dp7007(22)).also {
                            it.marginEnd = dp7007(9)
                        }
                        lineColor = gainCol
                        strokeWidthDp = 1.6f
                        setSeries(pts, animate = true)
                    })
                }
            }

            // Colour bar on left
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp7007(3), LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginEnd = dp7007(11)
                }
                setBackgroundColor(gainCol)
            }
            barViewRef = bar
            row.addView(bar)

            // Token info (left column)
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            // Symbol + Trading Mode emoji
            val modeEmoji = pos.tradingModeEmoji.ifEmpty { "MARKET" }
            // V5.9.495z36 — operator-reported "paper positions polluting
            // live UI". Make the paper/live distinction visually obvious
            // in the row title so the open-positions card can never be
            // mistaken for a live wallet view.
            val paperBadge = if (pos.isPaperPosition) " PAPER" else ""
            // V5.0.8066 — a lifecycle hold is labelled (it survives Stop and holds for days / weeks).
            val holdBadge8066 = try { com.lifecyclebot.engine.LifecycleHold8065.label8066(ts) } catch (_: Throwable) { "" }.let { if (it.isBlank()) "" else " $it" }
            // V5.9.923 — append mint suffix when symbol is duplicated across
            // the rendered set, so two "Luisa" positions on different mints
            // are visually distinguishable.
            val mintSuffix = if (ts.symbol.isNotBlank() &&
                duplicateSymbols.contains(ts.symbol.uppercase()) &&
                ts.mint.length >= 4) {
                " ·${ts.mint.takeLast(4)}"
            } else ""
            info.addView(TextView(this).apply {
                text = "$modeEmoji ${ts.symbol.ifBlank { ts.mint.take(8) }}$mintSuffix$paperBadge$holdBadge8066"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(if (pos.isPaperPosition) 0xFFB58CFF.toInt() else white)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            // V5.9.495m — SETTLE-IN COUNTDOWN CHIP. Mirrors the 45s post-buy
            // grace (Executor.SETTLE_IN_MS) so the operator can see WHY a
            // freshly bought token isn't being managed yet — gives confidence
            // that exit predicates intentionally don't fire on launch
            // volatility for the first 45 seconds.
            run {
                val ageMs = System.currentTimeMillis() - pos.entryTime
                val settleMs = 45_000L
                if (pos.entryTime > 0L && ageMs in 0L..settleMs) {
                    val remainSec = ((settleMs - ageMs) / 1000L).coerceAtLeast(0L)
                    info.addView(TextView(this).apply {
                        text = "RISK SETTLE 0:${"%02d".format(remainSec)}"
                        textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                        setTextColor(AateUi.AMBER) // amber/gold
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })
                }
            }
            // V5.0.6500 — QUANTITY INVARIANT AUTHORITY. If the position
            // violates qty × entryPrice ≈ costSol × solPrice, do not show
            // phantom qty/notional. Render "INVARIANT_BROKEN" so the
            // operator sees the fault and equity/analytics exclude it.
            // Computed before PnL above so the same verdict controls both the
            // static entry/qty labels and every dynamic money field.
            // V5.0.6634 §DOWNSTREAM_READER — prefer the locked entry
            //   snapshot for the UI's entry-price/qty rendering. When
            //   the buy locked the snapshot at commit time, we render
            //   that; otherwise we fall back to the mutable
            //   Position.entryPriceUsd and stamp a divergence probe.
            val lockedEntry6634 = try {
                com.lifecyclebot.engine.truth.LockedEntryMetrics6634.read6634(pos.positionId)
            } catch (_: Throwable) { null }
            if (lockedEntry6634 != null && entryPriceForCard6321 > 0.0) try {
                com.lifecyclebot.engine.truth.LockedEntryMetrics6634.assertLocked6634(
                    positionId = pos.positionId,
                    fieldName = "entryPriceUsd",
                    currentDoubleValue = entryPriceForCard6321,
                    callSite = "MainActivity.openPositionCard",
                )
            } catch (_: Throwable) {}
            val entryToRender6634 = view8078?.takeIf { it.canonicalBasis }?.entryUsd
                ?: lockedEntry6634?.entryPriceUsd?.takeIf { it > 0.0 } ?: entryPriceForCard6321
            // Entry price per token and time — V5.0.6321 prefer canonical fill
            info.addView(TextView(this).apply {
                // V5.0.7143 — A HELD BAG IS NOT AN ERROR MESSAGE.
                //
                // Operator, three times now: "no held token should have a lost
                // mark", "it makes the user feel like the token is unmanaged and
                // their money is lost".
                //
                // This card printed "INVARIANT_BROKEN_6500" where the entry
                // price goes and "qty INVALID (invariant broken)" where the
                // quantity goes. Both are internal identifiers for one specific
                // condition — the COST BASIS could not be reconstructed — and
                // neither is true of the thing the operator is looking at. The
                // token is held, the wallet knows how much, and nothing is
                // broken about the position itself.
                //
                // Printing a diagnostic code as if it were the entry price is
                // the UI making the same mistake the engine kept making: an
                // absence (no recoverable basis) rendered as a positive claim
                // (this position is damaged). Say the true thing instead —
                // the basis is unknown — and keep the amber so it still reads
                // as needing attention rather than as normal.
                text = if (invariantBroken6500) {
                    "Entry: basis unknown  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                } else {
                    "Entry: ${if (entryToRender6634 > 0.0) entryToRender6634.fmtPrice() else "pricing wait"}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                }
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(if (invariantBroken6500) AateUi.AMBER else muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            // Entry size and token amount
            info.addView(TextView(this).apply {
                val tokenAmtStr = when {
                    tokenAmount >= 1_000_000 -> "%.2fM".format(tokenAmount / 1_000_000)
                    tokenAmount >= 1_000     -> "%.2fK".format(tokenAmount / 1_000)
                    else                     -> "%.2f".format(tokenAmount)
                }
                // V5.0.7143 — show the quantity the WALLET proves, not "INVALID".
                //
                // The quantity was never invalid; it was simply not reconciled
                // into the canonical projection. HostWalletTokenTracker holds
                // the balance that the on-chain read proved, which is the
                // number the operator can verify in Phantom, so print that and
                // mark only what is genuinely unknown.
                val heldQty7143 = try {
                    com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(ts.mint)
                        ?.uiAmount?.takeIf { it.isFinite() && it > 0.0 }
                } catch (_: Throwable) { null }
                val heldQtyStr7143 = heldQty7143?.let {
                    when {
                        it >= 1_000_000 -> "%.2fM".format(it / 1_000_000)
                        it >= 1_000     -> "%.2fK".format(it / 1_000)
                        else            -> "%.2f".format(it)
                    }
                }
                text = if (invariantBroken6500) {
                    if (heldQtyStr7143 != null) {
                        "Size: %.4f◎  ·  %s tokens held  ·  basis unknown"
                            .format(repairedCostSol6412, heldQtyStr7143)
                    } else {
                        "Size: %.4f◎  ·  held  ·  basis unknown".format(repairedCostSol6412)
                    }
                } else {
                    "Size: %.4f◎  ·  %s tokens".format(repairedCostSol6412, tokenAmtStr)
                }
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(if (invariantBroken6500) AateUi.AMBER else muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            // V5.0.7807 — lane · basis state · management state, then the live mark.
            info.addView(TextView(this).apply {
                text = com.lifecyclebot.engine.truth.OpenPositionPanel7807.statusLine7807(
                    pos.tradingMode, basis7807,
                    com.lifecyclebot.engine.truth.OpenPositionPanel7807.managementState7807(
                        pos.pendingVerify, pos.entryTime, System.currentTimeMillis(), basis7807,
                    ),
                )
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(
                    if (basis7807 == com.lifecyclebot.engine.truth.OpenPositionPanel7807.BasisState7807.VERIFIED_BASIS) muted
                    else AateUi.AMBER
                )
                typeface = android.graphics.Typeface.MONOSPACE
            })
            var markTvRef7807: android.widget.TextView? = null
            info.addView(TextView(this).apply {
                text = markLine7807
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                markTvRef7807 = this
            })
            row.addView(info)

            // P&L (right column)
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
                // V5.0.6687 — bound the money column so long TARGET/lock text cannot
                // collapse the weighted symbol/entry column to a few pixels.
                layoutParams = LinearLayout.LayoutParams(
                    (132f * resources.displayMetrics.density).toInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            // PnL percentage
            right.addView(TextView(this).apply {
                text = if (basisTrusted) "%+.1f%%".format(gainPct) else pnlPending
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
                pnlPctTvRef = this
            })
            // PnL in SOL
            right.addView(TextView(this).apply {
                text = if (basisTrusted) "%+.4f◎".format(pnlSol) else "—"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
                pnlSolTvRef = this
            })
            // Current value in USD — only show if we have real price data
            right.addView(TextView(this).apply {
                text = if (basisTrusted && solPrice > 0) "≈\$%.2f · %s".format(valueUsd, routeTruthText6030) else "≈\$— · $pnlPending"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
                usdTvRef = this
            })
            // V5.9.172 — show the FLUID TP/SL the bot is ACTUALLY enforcing
            // right now, not the stale entry-time static ladder. Pull the
            // live values from FluidLearningAI so the UI matches the exit
            // engine. Falls back to the stored static TP/SL if fluid math
            // can't compute (very early position, no peak yet).
            // V5.9.428 — peak fix: sub-traders (Moonshot / ShitCoin) maintain
            // their own internal peakPnlPct but never mirror it back to
            // pos.peakGainPct, so the "TARGET Peak +X%" badge displayed a stale
            // peak (e.g. +252% on a +3198% runner) and the fluid lock was
            // calculated from the stale value. Sync inline on every render
            // so peak always reflects the live high-water mark.
            // V5.0.8080 — the card is a projection: it never writes the canonical peak (chain-verified, PositionDisplayTruth8078.ratchetPeak8080).
            val holdSec = ((System.currentTimeMillis() - pos.entryTime) / 1000.0).coerceAtLeast(0.0)
            val vol = ts.volatility ?: 50.0
            val fluidStop = try {
                com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                    modeDefaultStop = 20.0,
                    currentPnlPct = gainPct,
                    peakPnlPct = kotlin.math.max(pos.peakGainPct, gainPct),
                    holdTimeSeconds = holdSec,
                    volatility = vol,
                )
            } catch (_: Exception) { Double.NaN }
            val fluidTrail = try {
                com.lifecyclebot.v3.scoring.FluidLearningAI.fluidTrailPct(gainPct)
            } catch (_: Exception) { Double.NaN }

            val staticTp = when {
                pos.isTreasuryPosition && pos.treasuryTakeProfit > 0 -> pos.treasuryTakeProfit
                pos.isBlueChipPosition  && pos.blueChipTakeProfit  > 0 -> pos.blueChipTakeProfit
                pos.isShitCoinPosition  && pos.shitCoinTakeProfit  > 0 -> pos.shitCoinTakeProfit
                else -> 0.0
            }
            val staticSl = when {
                pos.isTreasuryPosition && pos.treasuryStopLoss != 0.0 -> pos.treasuryStopLoss
                pos.isBlueChipPosition  && pos.blueChipStopLoss  != 0.0 -> pos.blueChipStopLoss
                pos.isShitCoinPosition  && pos.shitCoinStopLoss  != 0.0 -> pos.shitCoinStopLoss
                else -> 0.0
            }

            // Compose the display: live trail % + live fluid stop %.
            val doctrine8979: String? = if (basisTrusted) doctrineLockText8979(ts, gainPct, kotlin.math.max(pos.peakGainPct, gainPct)) else null; val hold8080 = try { com.lifecyclebot.engine.LifecycleHold8065.displayLock8080(ts) } catch (_: Throwable) { null }
            val tpTxt: String? = if (basisTrusted && doctrine8979 == null) when {   // V5.0.8979 — a doctrine position's trail is its own line
                !fluidTrail.isNaN() && gainPct > 3.0 -> "trail ${fluidTrail.toInt()}%"
                staticTp > 0                          -> "TP +${staticTp.toInt()}%"
                else                                  -> null
            } else null
            val slTxt: String? = if (basisTrusted) when {
                hold8080 != null -> "hold lock +${hold8080.first.toInt()}%"
                doctrine8979 != null -> doctrine8979   // V5.0.8979 — the doctrine's own exit, not the fluid lock
                !fluidStop.isNaN() && fluidStop < 0.0 -> "SL ${fluidStop.toInt()}%"
                !fluidStop.isNaN() && fluidStop > 0.0 -> "lock +${fluidStop.toInt()}%"
                staticSl != 0.0                       -> "SL ${staticSl.toInt()}%"
                else                                  -> null
            } else null
            val label = listOfNotNull(tpTxt, slTxt).joinToString("  ")
            // V5.9.1493 — always build the trail/lock TextView (even if empty now)
            // so the reuse path has a stable handle to mutate in place; just hide it
            // when there's nothing to show.
            right.addView(TextView(this).apply {
                text = label
                textSize = resources.getDimension(R.dimen.card_badge_size) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
                visibility = if (label.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                trailLockTvRef = this
            })

            // V5.9.118: Peak Gain / Profit-Lock badge — shows the peak gain,
            // current give-back, and the dynamic profit-floor lock level so
            // the user can SEE the lock armed on every open position. If this
            // row shows peak=+290% now=+251% lock=+255%, the lock is live.
            if (pos.peakGainPct >= 10.0) {
                val lockLevel = try {
                    val stop = com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                        modeDefaultStop = 20.0,
                        currentPnlPct = gainPct,
                        peakPnlPct = pos.peakGainPct,
                        holdTimeSeconds = ((System.currentTimeMillis() - pos.entryTime) / 1000.0).coerceAtLeast(0.0),
                        volatility = ts.volatility ?: 50.0,
                    )
                    // Positive stop = profit trailing lock. Negative = loss stop (don't show).
                    if (stop > 0.0) stop else null
                } catch (_: Exception) { null }

                val peakCol = if (pos.peakGainPct >= 100.0) 0xFFFACC15.toInt() else muted
                right.addView(TextView(this).apply {
                    val peakTxt = "Peak +${pos.peakGainPct.toInt()}%"
                    text = if (doctrine8979 != null) "TARGET $peakTxt · $doctrine8979" else if (lockLevel != null) "TARGET $peakTxt · lock +${lockLevel.toInt()}%" else "TARGET $peakTxt"   // V5.0.8979 — the doctrine's exit
                    textSize = resources.getDimension(R.dimen.card_badge_size) / resources.displayMetrics.scaledDensity
                    setTextColor(peakCol)
                    typeface = android.graphics.Typeface.MONOSPACE
                    gravity = android.view.Gravity.END
                })
            }
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llOpenPositions.addView(row)
            llOpenPositions.addView(div)
            row.setOnClickListener { openMemePositionPopout(ts) }

            // V5.9.1493 — cache this freshly built row keyed by mint so later
            // renders reuse it (update live fields only) instead of rebuilding.
            // Requires all live handles to have been captured during the build.
            val pctRef = pnlPctTvRef; val solRef = pnlSolTvRef; val usdRef = usdTvRef
            val barRef = barViewRef
            if (pctRef != null && solRef != null && usdRef != null && barRef != null) {
                openPosCardCache[ts.mint] = OpenPosCard(
                    rowView = row,
                    pnlPctTv = pctRef,
                    pnlSolTv = solRef,
                    usdTv = usdRef,
                    trailLockTv = trailLockTvRef,
                    barView = barRef,
                    dividerView = div,
                    staticHash = staticHash,
                    markTv7807 = markTvRef7807,
                )
            }
        }

        // V5.9.1493 — EVICT SOLD POSITIONS. Any cached mint not rendered this
        // pass has been closed/sold → drop it so the cache tracks only live
        // positions (operator: "use it until sold"). Bounds memory at the live
        // open-position count.
        run {
            val heldMints6039 = positions.map { it.mint }.toHashSet()
            val stale = openPosCardCache.keys.filter { it !in heldMints6039 }
            stale.forEach { openPosCardCache.remove(it) }
        }
        // V5.0.6039 — hidden-held note when the cap is applied. The panel
        // must show exactly the top 10 held rows by gain high→low, and must
        // explicitly list the rest as still held/managed in the same order.
        if (hiddenCount > 0 && structuralChange) {
            val hiddenSummary6039 = hiddenHeld6039.take(12).joinToString(" · ") { h ->
                val v = try { com.lifecyclebot.engine.OpenPnlSanity.inspect(h, "MainActivity.hiddenHeld6039/${h.symbol}/${h.mint.take(8)}", emit = false) } catch (_: Throwable) { com.lifecyclebot.engine.OpenPnlSanity.Verdict(false, reason = "INSPECT_THROW") }
                val pct = if (v.ok) "%+.1f%%".format(v.pnlPct) else "basis wait"
                "${h.symbol.ifBlank { h.mint.take(6) }} $pct"
            }
            llOpenPositions.addView(TextView(this).apply {
                text = "+ $hiddenCount still held/managed below top $RENDER_CAP — order high→low: $hiddenSummary6039${if (hiddenCount > 12) " …" else ""}"
                textSize = 11f
                setTextColor(AateUi.AMBER)  // amber so it stands out
                setPadding(0, 12, 0, 4)
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            })
        }
    }

    // Tap an Open Positions row → MEME pop-out (live stats, Add to position,
    // Sell, Close) — the meme-trader counterpart of the Crypto Universe
    // position/token pop-outs. Rows are cached by mint, so the pop-out
    // re-resolves the live TokenState by mint on every refresh rather than
    // trusting the TokenState captured when the row was built.
    private fun openMemePositionPopout(ts: TokenState) {
        try {
            MemePositionPopout.show(this, ts.mint, ts) { mint ->
                cachedOpenPositionsModel6078.allSorted.firstOrNull { it.mint == mint }
            }
        } catch (_: Throwable) {}
    }

    // V5.9.1067 — class-field SimpleDateFormat. ICU Locale.clone() inside
    // SimpleDateFormat.initialize is heavyweight (5+ seconds in V5.9.1065
    // ANR snapshot). Allocating once at class-init avoids that cost on
    // every renderTreasuryPositions call.
    private val treasuryTimeSdf    = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    // V5.9.1070 — same class-field pattern for other lane render functions
    // Each was re-creating SimpleDateFormat locally on every render call →
    // ICU Locale.clone() = 5-10ms overhead × 4 functions × 0.4 Hz = 8-16ms/s
    // of wasted main-thread work. Promoted to class-level vals (zero-cost reuse).
    private val blueChipTimeSdf    = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val moonshotTimeSdf    = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val presaleTimeSdf     = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val dipHunterTimeSdf   = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val openPosTimeSdf     = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val qualityTimeSdf     = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val shitCoinTimeSdf    = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val expressTimeSdf     = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    private val manipTimeSdf       = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)

    // V5.0.3839 — shared Main UI current-price authority. Dedicated cards must
    // never pretend entryPrice is a live quote; that pins rows at +0.0% forever.
    // Use scanner/token history first, then lane-provided current/last-seen values.
    // If nothing real exists, callers show pricing wait / no live feed.
    private fun mainUiCurrentPrice(mint: String, vararg laneCandidates: Double?): Double? {
        fun good(v: Double?): Double? = v?.takeIf { it.isFinite() && it > 0.0 }
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
        // V5.0.4114 — strengthen fallback chain. Operator: "the open
        // position window has to actually show real price data". For
        // wallet-recovered or long-held positions, status.tokens may have
        // been evicted (now protected by V5.0.4113 immunity) — leaving the
        // tile flat at +0.0%. Cascade into the HostWalletTokenTracker
        // entry's last-seen price before giving up.
        return good(ts?.lastPrice)
            ?: good(ts?.ref)
            ?: good(ts?.history?.lastOrNull()?.priceUsd)
            ?: laneCandidates.firstNotNullOfOrNull { good(it) }
            ?: good(try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(mint)?.currentPriceUsd } catch (_: Throwable) { null })
    }

    private fun mainUiPnlPct6038(entryPrice: Double, currentPrice: Double?, context: String): Double {
        val px = currentPrice?.takeIf { it.isFinite() && it > 0.0 } ?: return 0.0
        return try { OpenPnlSanity.inspect(entryPrice, px, context = "MainActivity.$context", emit = false).takeIf { it.ok }?.pnlPct ?: 0.0 } catch (_: Throwable) { 0.0 }
    }

    private fun mainUiPriceFresh(mint: String, maxAgeMs: Long = 90_000L): Boolean {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
        val ageOk = ts?.lastPriceUpdate?.let { it > 0L && System.currentTimeMillis() - it <= maxAgeMs } == true
        return ageOk || mainUiCurrentPrice(mint) != null
    }

    // V5.9.1089 — cheap Treasury PnL refresh without row rebuild.
    private fun computeTreasuryUnrealizedPnl(positions: List<com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryPosition>): Double {
        var sum = 0.0
        val now = System.currentTimeMillis()
        positions.forEach { pos ->
            if (pos.entryPrice <= 0.0 || pos.entrySol <= 0.0) return@forEach
            val currentPrice = mainUiCurrentPrice(pos.mint, com.lifecyclebot.v3.scoring.CashGenerationAI.getTrackedPrice(pos.mint), pos.currentPrice)
            val lastTick = com.lifecyclebot.v3.scoring.CashGenerationAI.getLastPriceUpdateMs(pos.mint) ?: 0L
            val scannerHasMint = try { com.lifecyclebot.engine.BotService.status.tokens[pos.mint]?.ref?.let { it > 0.0 } == true } catch (_: Throwable) { false }
            val hasFresh = scannerHasMint || (lastTick > 0L && (now - lastTick) < 60_000L)
            if (hasFresh) {
                val px = currentPrice ?: return@forEach
                val gainPct = (px - pos.entryPrice) / pos.entryPrice * 100.0
                sum += pos.entrySol * gainPct / 100.0
            }
        }
        return sum
    }

    // V4.0: Render Treasury Mode positions
    private fun renderTreasuryPositions(positions: List<com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryPosition>): Double {
        // V5.9.730 ANR FIX: skip full re-inflate if position list is unchanged.
        // Computing PnL still happens (cheap) but view inflation (expensive) is skipped.
        val mintKey = positions.joinToString(",") { "${it.mint}:${it.entrySol}:${it.isPaper}" }
        val samePositions = mintKey == lastTreasuryMints
        val sdf = treasuryTimeSdf
        if (samePositions) return lastTreasuryCachedPnlSol
        lastTreasuryMints = mintKey
        llTreasuryPositions.removeAllViews()
        val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85
        // V5.9.420 — accumulate children unrealized PnL so the card header
        // matches the visible rows below (was showing daily realized PnL).
        var childrenUnrealizedSum = 0.0

        positions.forEach { pos ->
            // V5.9.188c (fix): 3-tier price lookup for Treasury positions
            // Tier 1: live scanner token map (mint key) — updated every scan cycle
            // Tier 2: CashGenerationAI tracked price — fed from BotService scanner loop
            // No entryPrice-as-current fallback: missing live price shows pricing wait.
            val currentPrice = mainUiCurrentPrice(pos.mint, com.lifecyclebot.v3.scoring.CashGenerationAI.getTrackedPrice(pos.mint), pos.currentPrice)
            val gainPct = if (currentPrice != null && pos.entryPrice > 0.0) mainUiPnlPct6038(pos.entryPrice, currentPrice, "treasury_position_6038/${pos.mint.take(8)}") else 0.0
            val now = System.currentTimeMillis()
            val lastTick = com.lifecyclebot.v3.scoring.CashGenerationAI.getLastPriceUpdateMs(pos.mint) ?: 0L
            val scannerHasMint = mainUiCurrentPrice(pos.mint) != null
            val hasFresh = currentPrice != null && (scannerHasMint || (lastTick > 0L && (now - lastTick) < 60_000L))
            val pnlSol = if (hasFresh) pos.entrySol * gainPct / 100.0 else 0.0
            childrenUnrealizedSum += pnlSol

            // V5.9.1049 ANR FIX: when positions are unchanged, ONLY compute the
            // PnL sum above; skip all view construction, image loads and addView
            // calls. The previous code constructed throwaway LinearLayout/
            // ImageView/TextView per position EVERY tick and appended a divider
            // unconditionally — divider leak grew indefinitely and the per-tick
            // coil.load was the #1 cause of the renderTreasuryPositions ANR
            // (>15% main-thread stall). Now: cheap math when samePositions,
            // full inflate only on actual position-list change.
            if (samePositions) return@forEach

            val gainCol = when {
                !hasFresh    -> muted
                gainPct >= 0 -> green
                else         -> red
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            // V5.9.1089 — Treasury panel is diagnostic-only and was still the
            // top ANR source in 5.0.3056. Avoid per-row Coil/network image work
            // here entirely; coloured bar + symbol is enough for visibility.

            // Colour bar on left (gold for treasury)
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginEnd = 12
                }
                setBackgroundColor(AateUi.AMBER)
            }
            row.addView(bar)

            // Token info (left column)
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "TREASURY ${pos.symbol}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(AateUi.AMBER)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "Entry: ${pos.entryPrice.fmtPrice()}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            info.addView(TextView(this).apply {
                // V4.0: Calculate actual TP% from position data instead of hardcoded 7%
                val tpPct = if (pos.entryPrice > 0 && pos.targetPrice > 0) {
                    ((pos.targetPrice - pos.entryPrice) / pos.entryPrice) * 100
                } else {
                    3.5  // Default to 3.5% if data missing
                }
                text = "Size: %.4f◎  ·  Target: +%.1f%%".format(pos.entrySol, tpPct)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            // P&L (right column)
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                text = if (hasFresh) "%+.1f%%".format(gainPct) else "— stale"
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = if (hasFresh) "%+.4f◎".format(pnlSol) else "no live feed"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llTreasuryPositions.addView(row)
            llTreasuryPositions.addView(div)
        }
        return childrenUnrealizedSum
    }

    // V4.0: Render Blue Chip positions
    private fun renderBlueChipPositions(positions: List<com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipPosition>): Double {
        // V5.9.709 — skip re-render if blue chip list unchanged
        // V5.9.1458 — VIEW RECYCLING (same pattern as ShitCoin V5.9.1457). Structure
        // unchanged → update live %/◎ in place via mint tag instead of teardown.
        val bcVisible = positions.take(4)
        val bcHash = bcVisible.map { "${it.mint}|${it.entrySol}|${it.isPaper}" }.hashCode()
        if (bcHash == lastBlueChipHash && llBlueChipPositions.childCount > 0) {
            var liveSum = 0.0
            bcVisible.forEach { pos ->
                val cp = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
                val hasPrice = cp != null && pos.entryPrice > 0.0
                val g = if (hasPrice) (cp!! - pos.entryPrice) / pos.entryPrice * 100 else 0.0
                val ps = if (hasPrice) pos.entrySol * g / 100.0 else 0.0
                val hm = (System.currentTimeMillis() - pos.entryTime) / 60_000
                liveSum += ps
                val col = if (!hasPrice) muted else if (g >= 0) green else red
                llBlueChipPositions.findViewWithTag<android.widget.TextView>("bcpct_${pos.mint}")
                    ?.let { it.setTextIfChanged(if (hasPrice) "%+.1f%%".format(g) else "pricing wait"); it.setTextColor(col) }
                llBlueChipPositions.findViewWithTag<android.widget.TextView>("bcsol_${pos.mint}")
                    ?.let { it.setTextIfChanged("%+.4f◎  ${hm}m".format(ps)); it.setTextColor(col) }
            }
            lastBlueChipCachedPnlSol = liveSum
            return liveSum
        }
        lastBlueChipHash = bcHash
        lastBlueChipRenderMs = System.currentTimeMillis()
        llBlueChipPositions.removeAllViews()
        val sdf = blueChipTimeSdf  // V5.9.1070 — class-field, no ICU init
        // V5.9.420 — accumulate children unrealized PnL for header parity.
        var childrenUnrealizedSum = 0.0

        positions.take(4).forEach { pos ->
            // V5.8: Use live token price from BotService (consistent with other windows)
            // V5.9.302: dead-feed guard — ref=0 must NOT count as -100%
            val currentPrice = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
            val hasPrice = currentPrice != null && pos.entryPrice > 0.0
            val gainPct = if (hasPrice) mainUiPnlPct6038(pos.entryPrice, currentPrice, "bluechip_position_6038/${pos.mint.take(8)}") else 0.0
            val gainCol = if (!hasPrice) muted else if (gainPct >= 0) green else red
            val pnlSol = if (hasPrice) pos.entrySol * gainPct / 100.0 else 0.0
            childrenUnrealizedSum += pnlSol

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
                tag = "bcrow_${pos.mint}"   // V5.9.1458 recycle row identity
            }

            // V5.8.0: Token logo
            val logoImg = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                load("https://cdn.dexscreener.com/tokens/solana/${pos.mint}") {
                    crossfade(true); placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable()); allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImg)

            // Colour bar on left (blue for Blue Chip)
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginEnd = 12
                }
                setBackgroundColor(AateUi.BLUE) // Blue color
            }
            row.addView(bar)

            // Token info (left column)
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "BLUECHIP ${pos.symbol}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(AateUi.BLUE) // Blue
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "Entry: ${pos.entryPrice.fmtPrice()}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            val mcapM = pos.marketCapUsd / 1_000_000.0
            val mcapLabel = if (mcapM >= 1.0) "\$${String.format("%.2f", mcapM)}M" else "\$${String.format("%.0f", pos.marketCapUsd/1_000)}K"
            info.addView(TextView(this).apply {
                text = "MCap: $mcapLabel  ·  ${String.format("%.3f", pos.entrySol)}◎  TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            // P&L (right column)
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60_000
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                tag = "bcpct_${pos.mint}"   // V5.9.1458 recycle target
                text = "%+.1f%%".format(gainPct)
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                tag = "bcsol_${pos.mint}"   // V5.9.1458 recycle target
                text = "%+.4f◎  ${holdMins}m".format(pnlSol)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llBlueChipPositions.addView(row)
            llBlueChipPositions.addView(div)
        }
        lastBlueChipCachedPnlSol = childrenUnrealizedSum
        return childrenUnrealizedSum
    }

    // Render Quality positions ($100K-$1M mcap)
    private fun renderQualityPositions(positions: List<com.lifecyclebot.v3.scoring.QualityTraderAI.QualityPosition>): Double {
        // V5.9.709 — skip re-render if quality list unchanged
        val qpHash = positions.map { "${it.mint}|${it.entrySol}|${it.entryScore}" }.hashCode()
        if (qpHash == lastQualityHash) return 0.0
        lastQualityHash = qpHash
        llQualityPositions.removeAllViews()
        val sdf = qualityTimeSdf  // V5.9.1070 — class-field
        // V5.9.420 — accumulate children unrealized PnL for header parity.
        var childrenUnrealizedSum = 0.0

        positions.take(4).forEach { pos ->
            // V5.9.411/415 — true-freshness display. We declare a row stale
            // ONLY when no tick has arrived recently (>60s since the last
            // updateLivePrice / checkExit) AND the scanner has no entry for
            // the mint. A current price that legitimately equals entry is
            // NOT stale (just unchanged). Previous heuristic (current ==
            // entry → stale) gave false positives that wiped real 0% rows.
            val tsRef = try {
                com.lifecyclebot.engine.BotService.status.tokens[pos.mint]?.ref ?: 0.0
            } catch (_: Exception) { 0.0 }
            val now = System.currentTimeMillis()
            val lastTick = try {
                com.lifecyclebot.v3.scoring.QualityTraderAI.getLastPriceUpdateMs(pos.mint) ?: 0L
            } catch (_: Exception) { 0L }
            val currentPrice = mainUiCurrentPrice(pos.mint, tsRef, pos.lastSeenPrice)
            val hasFresh = currentPrice != null && ((tsRef > 0.0) ||
                (lastTick > 0L && (now - lastTick) < 60_000L))
            val gainPct = if (currentPrice != null && pos.entryPrice > 0) mainUiPnlPct6038(pos.entryPrice, currentPrice, "quality_position_6038/${pos.mint.take(8)}") else 0.0
            val gainCol = when {
                !hasFresh    -> muted             // stale → grey, no false-zero green
                gainPct >= 0 -> green
                else         -> red
            }
            val pnlSol = pos.entrySol * gainPct / 100.0
            childrenUnrealizedSum += if (hasFresh) pnlSol else 0.0
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60_000

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            // V5.8.0: Token logo
            val logoImg = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                load("https://cdn.dexscreener.com/tokens/solana/${pos.mint}") {
                    crossfade(true); placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable()); allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImg)

            // Amber colour bar for Quality
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginEnd = 12
                }
                setBackgroundColor(AateUi.AMBER)
            }
            row.addView(bar)

            // Token info (left column)
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "STAR ${pos.symbol}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(AateUi.AMBER)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "Entry: ${pos.entryPrice.fmtPrice()}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            val mcapK = pos.entryMcap / 1_000.0
            val mcapLabel = if (mcapK >= 1000) "\$${String.format("%.1f", mcapK/1000)}M" else "\$${String.format("%.0f", mcapK)}K"
            info.addView(TextView(this).apply {
                text = "MCap: $mcapLabel  ·  ${String.format("%.3f", pos.entrySol)}◎  TP:+${pos.takeProfitPct.toInt()}%  SL:${pos.stopLossPct.toInt()}%"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            // P&L (right column)
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                text = if (hasFresh) "%+.1f%%".format(gainPct) else "— stale"
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = if (hasFresh) "%+.4f◎  ${holdMins}m".format(pnlSol) else "no live feed  ${holdMins}m"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llQualityPositions.addView(row)
            llQualityPositions.addView(div)
        }
        return childrenUnrealizedSum
    }

    // V4.0: Render ShitCoin Positions with platform icons
    private fun renderShitCoinPositions(positions: List<com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinPosition>): Double {
        // V5.9.1457 — VIEW RECYCLING. The STRUCTURAL hash (which rows exist) is now
        // separate from the LIVE data (price / % / pnl) that changes ~every tick.
        //   • structure unchanged (95% of ticks) → DO NOT tear down. Walk the existing
        //     rows by mint tag and setText ONLY the moving %/◎ values. ~2 cheap setText
        //     per row, zero re-inflation, zero LineBreaker storm.
        //   • structure changed (open/close) → full rebuild, once.
        val visible = positions.take(4).filter { it.entryPrice > 0 && it.entrySol > 0 && it.mint.isNotBlank() }
        val scHash = visible.map { "${it.mint}|${it.entrySol}|${it.launchPlatform}" }.hashCode()
        val sdf = shitCoinTimeSdf  // V5.9.1070 — class-field

        // ---- FAST PATH: structure identical → update live numbers in place ----
        if (scHash == lastShitCoinHash && llShitCoinPositions.childCount > 0) {
            var liveSum = 0.0
            visible.forEach { pos ->
                val tsState = try { com.lifecyclebot.engine.BotService.status.tokens[pos.mint] } catch (_: Exception) { null }
                val currentPrice = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
                val pnlVerdict = if (tsState != null) {
                    com.lifecyclebot.engine.OpenPnlSanity.inspect(tsState, "MainActivity.shitcoinFast/${pos.symbol}/${pos.mint.take(8)}", emit = true)
                } else if (currentPrice != null) {
                    com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice = pos.entryPrice, currentPrice = currentPrice, context = "MainActivity.shitcoinFast/${pos.symbol}/${pos.mint.take(8)}", emit = true)
                } else {
                    com.lifecyclebot.engine.OpenPnlSanity.Verdict(false, reason = "PRICE_WAIT")
                }
                val basisTrusted = pnlVerdict.ok
                var gainPct = if (basisTrusted) pnlVerdict.pnlPct else 0.0
                if (basisTrusted) {
                    // V5.0.6323 — prefer canonical registry USD entry as
                    // the PnL basis so the ShitCoin mini-tile matches the
                    // main position card and journal.
                    val fill6323f = try { com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(pos.mint) } catch (_: Throwable) { null }
                    val canonUsd = fill6323f?.entryPriceUsd?.takeIf { it > 0.0 } ?: 0.0
                    val curUsd = currentPrice ?: (tsState?.ref ?: 0.0)
                    if (canonUsd > 0.0 && curUsd.isFinite() && curUsd > 0.0) {
                        val rp = (curUsd / canonUsd - 1.0) * 100.0
                        // V5.0.6907 — validate the substituted pair, not the
                        // one the verdict was computed from. See the main card
                        // site for the full rationale.
                        val ok6907 = rp.isFinite() && (try {
                            com.lifecyclebot.engine.OpenPnlSanity.inspect(
                                entryPrice = canonUsd, currentPrice = curUsd,
                                entrySource = tsState?.position?.entryPriceSource ?: "",
                                currentSource = tsState?.lastPriceSource ?: "",
                                entryPool = tsState?.position?.entryPoolAddress ?: "",
                                currentPool = tsState?.lastPricePoolAddr ?: "",
                                context = "MainActivity.scFastCanonical6907/${pos.symbol}/${pos.mint.take(8)}",
                                emit = false, mint = pos.mint,
                                tokenDecimals = tsState?.tokenMap?.decimals ?: -1,
                            ).ok
                        } catch (_: Throwable) { false })
                        if (ok6907) gainPct = rp
                        else if (rp.isFinite()) try {
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UI_CANONICAL_BASIS_REFUSED_6907")
                        } catch (_: Throwable) {}
                    }
                }
                val pnlSol = if (basisTrusted) pos.entrySol * gainPct / 100.0 else 0.0
                liveSum += pnlSol
                val pctTv = llShitCoinPositions.findViewWithTag<android.widget.TextView>("scpct_${pos.mint}")
                val solTv = llShitCoinPositions.findViewWithTag<android.widget.TextView>("scsol_${pos.mint}")
                val col = if (!basisTrusted) muted else if (gainPct >= 0) green else red
                pctTv?.let { it.setTextIfChanged(if (basisTrusted) "%+.1f%%".format(gainPct) else "basis wait"); it.setTextColor(col) }
                solTv?.let { it.setTextIfChanged(if (basisTrusted) "%+.4f◎".format(pnlSol) else "—"); it.setTextColor(col) }
            }
            return liveSum
        }

        // ---- SLOW PATH: structure changed → rebuild once ----
        lastShitCoinHash = scHash
        llShitCoinPositions.removeAllViews()
        // V5.9.420 — accumulate children unrealized PnL for header parity.
        var childrenUnrealizedSum = 0.0

        visible.forEach { pos ->
            if (pos.entryPrice <= 0 || pos.entrySol <= 0 || pos.mint.isBlank()) return@forEach
            val tsState = try { com.lifecyclebot.engine.BotService.status.tokens[pos.mint] } catch (_: Exception) { null }
            val currentPrice = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
            val pnlVerdict = if (tsState != null) {
                com.lifecyclebot.engine.OpenPnlSanity.inspect(tsState, "MainActivity.shitcoinBuild/${pos.symbol}/${pos.mint.take(8)}", emit = true)
            } else if (currentPrice != null) {
                com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice = pos.entryPrice, currentPrice = currentPrice, context = "MainActivity.shitcoinBuild/${pos.symbol}/${pos.mint.take(8)}", emit = true)
            } else {
                com.lifecyclebot.engine.OpenPnlSanity.Verdict(false, reason = "PRICE_WAIT")
            }
            val basisTrusted = pnlVerdict.ok
            var gainPct = if (basisTrusted) pnlVerdict.pnlPct else 0.0
            if (basisTrusted) {
                // V5.0.6323 — prefer canonical registry USD entry as the PnL
                // basis so the ShitCoin build path matches the main position
                // card, journal, and partial-sell PnL. Falls through to
                // pnlVerdict.pnlPct if no canonical fill is registered yet.
                val fill6323s = try { com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(pos.mint) } catch (_: Throwable) { null }
                val canonUsd = fill6323s?.entryPriceUsd?.takeIf { it > 0.0 } ?: 0.0
                val curUsd = currentPrice ?: (tsState?.ref ?: 0.0)
                if (canonUsd > 0.0 && curUsd.isFinite() && curUsd > 0.0) {
                    val rp = (curUsd / canonUsd - 1.0) * 100.0
                    // V5.0.6907 — validate the substituted pair. See the main
                    // card site for the full rationale.
                    val ok6907 = rp.isFinite() && (try {
                        com.lifecyclebot.engine.OpenPnlSanity.inspect(
                            entryPrice = canonUsd, currentPrice = curUsd,
                            entrySource = tsState?.position?.entryPriceSource ?: "",
                            currentSource = tsState?.lastPriceSource ?: "",
                            entryPool = tsState?.position?.entryPoolAddress ?: "",
                            currentPool = tsState?.lastPricePoolAddr ?: "",
                            context = "MainActivity.scBuildCanonical6907/${pos.symbol}/${pos.mint.take(8)}",
                            emit = false, mint = pos.mint,
                            tokenDecimals = tsState?.tokenMap?.decimals ?: -1,
                        ).ok
                    } catch (_: Throwable) { false })
                    if (ok6907) gainPct = rp
                    else if (rp.isFinite()) try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UI_CANONICAL_BASIS_REFUSED_6907")
                    } catch (_: Throwable) {}
                }
            }
            val gainCol = if (!basisTrusted) muted else if (gainPct >= 0) green else red
            val pnlSol = if (basisTrusted) pos.entrySol * gainPct / 100.0 else 0.0
            childrenUnrealizedSum += pnlSol

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
                tag = "scrow_${pos.mint}"   // V5.9.1457 — row identity for recycle path
            }

            // Token logo
            val logoImgSc = android.widget.ImageView(this).apply {
                val lp = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                layoutParams = lp
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                val cachedLogoUrl = try { com.lifecyclebot.engine.BotService.status.tokens[pos.mint]?.logoUrl } catch (_: Exception) { null }
                val logoUrl = if (!cachedLogoUrl.isNullOrBlank()) cachedLogoUrl
                              else "https://cdn.dexscreener.com/tokens/solana/${pos.mint}.png"
                load(logoUrl) {
                    crossfade(true)
                    placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable())
                    allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImgSc)

            // Colour bar on left (orange for ShitCoin)
            val barColor = when (pos.launchPlatform) {
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.LaunchPlatform.PUMP_FUN -> 0xFFFFB800.toInt() // Gold
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.LaunchPlatform.RAYDIUM -> AateUi.BLUE  // Blue
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.LaunchPlatform.MOONSHOT -> 0xFF9333EA.toInt() // Purple
                else -> AateUi.AMBER // Default orange
            }
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also {
                    it.marginEnd = 12
                }
                setBackgroundColor(barColor)
            }
            row.addView(bar)

            // Token info (left column)
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "${pos.launchPlatform.emoji} ${pos.symbol}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(AateUi.AMBER) // Orange
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "${pos.launchPlatform.displayName}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            info.addView(TextView(this).apply {
                val mcapLabel = if (pos.marketCapUsd >= 1000) {
                    "\$${String.format("%.1f", pos.marketCapUsd/1_000)}K"
                } else {
                    "\$${pos.marketCapUsd.toInt()}"
                }
                val bundleWarn = if (pos.bundlePct >= 80) " WARNBUNDLE" else ""
                text = "MCap: $mcapLabel  ·  ${String.format("%.3f", pos.entrySol)}◎$bundleWarn"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            // P&L (right column)
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                tag = "scpct_${pos.mint}"   // V5.9.1457 — live % view (recycle target)
                text = if (basisTrusted) "%+.1f%%".format(gainPct) else "basis wait"
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                tag = "scsol_${pos.mint}"   // V5.9.1457 — live ◎ pnl view (recycle target)
                text = if (basisTrusted) "%+.4f◎".format(pnlSol) else "—"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = "TP ${pos.takeProfitPct.toInt()}% SL ${pos.stopLossPct.toInt()}%"
                textSize = resources.getDimension(R.dimen.card_badge_size) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llShitCoinPositions.addView(row)
            llShitCoinPositions.addView(div)
        }
        return childrenUnrealizedSum
    }

    // V5.9: Render ShitCoinExpress active rides into dedicated Express card
    private fun renderExpressRides(rides: List<com.lifecyclebot.v3.scoring.ShitCoinExpress.ExpressRide>): Double {
        llExpressPositions.removeAllViews()
        val sdf = expressTimeSdf  // V5.9.1070 — class-field
        // V5.9.420 — accumulate children unrealized PnL for header parity.
        var childrenUnrealizedSum = 0.0
        rides.forEach { ride ->
            if (ride.entryPrice <= 0 || ride.entrySol <= 0 || ride.mint.isBlank()) return@forEach
            val currentPrice = mainUiCurrentPrice(ride.mint)
            val hasPrice = currentPrice != null && ride.entryPrice > 0.0
            val gainPct = if (hasPrice) mainUiPnlPct6038(ride.entryPrice, currentPrice, "express_ride_6038/${ride.mint.take(8)}") else 0.0
            val gainCol = if (!hasPrice) muted else if (gainPct >= 0) green else red
            val pnlSol = if (hasPrice) ride.entrySol * gainPct / 100.0 else 0.0
            childrenUnrealizedSum += pnlSol
            val holdMins = (System.currentTimeMillis() - ride.entryTime) / 60_000

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            // Token logo
            val logoImgEx = android.widget.ImageView(this).apply {
                val lp = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                layoutParams = lp
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                val cachedLogoUrlEx = try { com.lifecyclebot.engine.BotService.status.tokens[ride.mint]?.logoUrl } catch (_: Exception) { null }
                val logoUrl = if (!cachedLogoUrlEx.isNullOrBlank()) cachedLogoUrlEx
                              else "https://cdn.dexscreener.com/tokens/solana/${ride.mint}.png"
                load(logoUrl) {
                    crossfade(true)
                    placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable())
                    allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImgEx)

            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also { it.marginEnd = 12 }
                setBackgroundColor(0xFFFF4500.toInt()) // Deep orange for express
            }
            row.addView(bar)

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "RUNNER ${ride.symbol}  ${ride.ridePhase.emoji}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(0xFFFF4500.toInt())
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "Entry: ${ride.entryPrice.fmtPrice()}  ·  ${sdf.format(java.util.Date(ride.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            info.addView(TextView(this).apply {
                text = "Size: %.4f◎  ·  mom=${ride.entryMomentum.toInt()}%  ·  ${holdMins}m".format(ride.entrySol)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                text = "%+.1f%%".format(gainPct)
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = "%+.4f◎".format(pnlSol)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = "TP 30/50/100% SL -8%"
                textSize = resources.getDimension(R.dimen.card_badge_size) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llExpressPositions.addView(row)
            llExpressPositions.addView(div)
        }
        return childrenUnrealizedSum
    }

    // MANIP Render Manipulated positions into the Manip card
    private fun renderManipPositions(positions: List<com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipulatedPosition>): Double {
        // V5.9.1447 — ANR ROOT-CAUSE FIX. This card had NO structural guard (unlike
        // renderOpenPositions): it ran llManipPositions.removeAllViews() + a full
        // per-row rebuild (each row firing a Coil network image load + CircleCrop)
        // on EVERY updateUi tick. With positions stacking, that was the dominant
        // main-thread blocker (snapshot 5.0.3449: maxFrameGap=48946ms, renderManip
        // on the ANR stack). Fix at the structural source — mirror the Open Positions
        // pattern exactly: compute the unrealized PnL sum cheaply every tick (no
        // views), but only tear down + rebuild rows when the STRUCTURAL hash changes
        // (mint/size/5%-gain-band) or the repaint floor elapses. Per-row live numbers
        // continue to update on the next structural change; 1Hz price jitter no
        // longer triggers a teardown. NOT a loop throttle — the heavy view work is
        // gated, the data loop is untouched.
        val manipUnrealizedSum = positions.sumOf { pos ->
            val px = mainUiCurrentPrice(pos.mint, pos.highWaterMark)
            val g = if (px != null && pos.entryPrice > 0) (px - pos.entryPrice) / pos.entryPrice * 100.0 else 0.0
            if (px != null) pos.entrySol * g / 100.0 else 0.0
        }
        val manipHash = positions.map { pos ->
            val ref = try { com.lifecyclebot.engine.BotService.status.tokens[pos.mint]?.ref ?: 0.0 } catch (_: Throwable) { 0.0 }
            val gainBand = if (pos.entryPrice > 0.0 && ref > 0.0)
                kotlin.math.floor((ref - pos.entryPrice) / pos.entryPrice * 100.0 / 5.0).toInt() else 0
            "${pos.mint}|${pos.entrySol}|$gainBand"
        }.hashCode()
        val manipNowMs = System.currentTimeMillis()
        val manipStructuralChange = manipHash != lastManipPosHash
        if (!manipStructuralChange) {
            val floorMs = OPEN_POS_MIN_RENDER_INTERVAL_MS
            if (manipNowMs - lastManipRenderMs < floorMs && lastManipRenderMs > 0L) {
                // No structural change and within repaint floor — skip the expensive
                // teardown/rebuild, but keep the header P&L fresh via the returned sum.
                return manipUnrealizedSum
            }
        }
        lastManipPosHash = manipHash
        lastManipRenderMs = manipNowMs
        llManipPositions.removeAllViews()
        val sdf = manipTimeSdf  // V5.9.1070 — class-field
        // V5.9.420 — accumulate children unrealized PnL for header parity.
        var childrenUnrealizedSum = 0.0
        positions.forEach { pos ->
            // V5.9.302: dead-feed guard — ref=0 must NOT count as -100%
            val currentPrice = mainUiCurrentPrice(pos.mint, pos.highWaterMark)
            val hasPrice = currentPrice != null && pos.entryPrice > 0.0
            val gainPct = if (hasPrice) mainUiPnlPct6038(pos.entryPrice, currentPrice, "manipulated_position_6038/${pos.mint.take(8)}") else 0.0
            val gainCol = if (!hasPrice) muted else if (gainPct >= 0) green else red
            val pnlSol = if (hasPrice) pos.entrySol * gainPct / 100.0 else 0.0
            childrenUnrealizedSum += pnlSol
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60_000

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            // V5.8.0: Token logo
            val logoImg = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                load("https://cdn.dexscreener.com/tokens/solana/${pos.mint}") {
                    crossfade(true); placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable()); allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImg)

            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT).also { it.marginEnd = 12 }
                setBackgroundColor(AateUi.RED) // Dark red for manipulated
            }
            row.addView(bar)

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "MANIP ${pos.symbol}  score=${pos.manipScore}"
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                setTextColor(AateUi.RED)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = "Entry: ${pos.entryPrice.fmtPrice()}  ·  ${sdf.format(java.util.Date(pos.entryTime))}"
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            info.addView(TextView(this).apply {
                text = "Size: %.4f◎  ·  bndl=${pos.bundlePct.toInt()}%  ·  bp=${pos.buyPressure.toInt()}%  ·  ${holdMins}m".format(pos.entrySol)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            row.addView(info)

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
            }
            right.addView(TextView(this).apply {
                text = "%+.1f%%".format(gainPct)
                textSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = "%+.4f◎".format(pnlSol)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                setTextColor(gainCol)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            right.addView(TextView(this).apply {
                text = "TP+25% SL-5% 4min"
                textSize = resources.getDimension(R.dimen.card_badge_size) / resources.displayMetrics.scaledDensity
                setTextColor(muted)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = android.view.Gravity.END
            })
            row.addView(right)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llManipPositions.addView(row)
            llManipPositions.addView(div)
        }
        return childrenUnrealizedSum
    }

    // V5.2: Render Moonshot positions
    private fun renderMoonshotPositions(positions: List<com.lifecyclebot.v3.scoring.MoonshotTraderAI.MoonshotPosition>) {
        // V5.9.709 — skip render if moonshot positions unchanged
        // V5.9.1458 — VIEW RECYCLING (same pattern as ShitCoin V5.9.1457).
        // STRUCTURAL hash = which rows exist (mint|size|mode). When unchanged,
        // do NOT tear down — walk existing rows by mint tag and setText only the
        // live entry→current price, %, and hold-time. Live P&L now updates every
        // tick at the cost of a few setText calls instead of a full re-inflate
        // (renderMoonshotPositions was a 509ms ANR blocker).
        val moonVisible = positions.take(4)
        val moonHash = moonVisible.map { "${it.mint}|${it.entrySol}|${it.isPaperMode}" }.hashCode()
        if (moonHash == lastMoonshotHash && llMoonshotPositions.childCount > 0) {
            moonVisible.forEach { pos ->
                val cp = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)
                val hasPrice = cp != null && pos.entryPrice > 0.0
                val p = if (hasPrice) ((cp!! - pos.entryPrice) / pos.entryPrice * 100) else 0.0
                val hm = (System.currentTimeMillis() - pos.entryTime) / 60000
                val col = if (!hasPrice) muted else if (p >= 0) AateUi.GREEN else AateUi.RED
                llMoonshotPositions.findViewWithTag<android.widget.TextView>("msentry_${pos.mint}")
                    ?.setTextIfChanged(if (hasPrice) "${pos.entryPrice.fmtPrice()} → ${cp!!.fmtPrice()}" else "${pos.entryPrice.fmtPrice()} → pricing wait")
                llMoonshotPositions.findViewWithTag<android.widget.TextView>("mspnl_${pos.mint}")
                    ?.let { it.setTextIfChanged("${if (p >= 0) "+" else ""}${String.format("%.1f", p)}%"); it.setTextColor(col) }
                llMoonshotPositions.findViewWithTag<android.widget.TextView>("mshold_${pos.mint}")
                    ?.setTextIfChanged("${hm}m")
            }
            return
        }
        // V5.9.1048 — also throttle by time. Operator V5.9.1047 dump
        // showed renderMoonshotPositions 509ms ANR. The structural hash
        // skips a no-change rebuild, but when a moonshot position OPENS
        // / CLOSES the rebuild fires inline on Main with up to 4 rows
        // of Coil image loads, custom backgrounds, and TextViews. Add a
        // 2s minimum interval (matches OPEN_POS_MIN_RENDER_INTERVAL_MS
        // on renderOpenPositions). Any rapid sequence of structural
        // changes within 2s collapses to one rebuild; positions are
        // still correct because the LATEST hash is captured.
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastMoonshotRenderMs < OPEN_POS_MIN_RENDER_INTERVAL_MS &&
            lastMoonshotRenderMs > 0L) {
            return
        }
        lastMoonshotHash = moonHash
        lastMoonshotRenderMs = nowMs
        llMoonshotPositions.removeAllViews()

        for (pos in positions.take(4)) {
            // V5.9.302: Guard against dead price feed (ref=0 when token rugs/dies).
            // Without guard: pnlPct = (0 - entryPrice)/entryPrice*100 = -100% even though
            // the engine hasn't closed it. Show ~0% instead while RUG_SAFETY_NET fires.
            val currentPrice = mainUiCurrentPrice(pos.mint, pos.lastSeenPrice)

            val pnlPct = if (currentPrice != null && pos.entryPrice > 0) mainUiPnlPct6038(pos.entryPrice, currentPrice, "moonshot_row_6038/${pos.mint.take(8)}") else 0.0
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60000

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = 6 }

                // V5.2: Click to show chart for this token
                setOnClickListener {
                    selectedChartMint = pos.mint
                    tvChartSymbol.text = pos.symbol
                    // Trigger chart update on next cycle
                }
            }

            // V5.8.0: Token logo
            val logoImgMs = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(40, 40).also { it.marginEnd = 10 }
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                try { background = cachedDrawable(this@MainActivity, R.drawable.token_logo_bg) } catch (_: Exception) {}
                load("https://cdn.dexscreener.com/tokens/solana/${pos.mint}") {
                    crossfade(true); placeholder(tokenPlaceholderDrawable())
                    error(tokenPlaceholderDrawable()); allowHardware(false)
                    transformations(coil.transform.CircleCropTransformation())
                }
            }
            row.addView(logoImgMs)

            // Symbol
            val tvSymbol = TextView(this).apply {
                text = pos.symbol
                setTextColor(AateUi.PURPLE_BRIGHT)  // Purple for moonshots
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            // Entry / Current
            val tvEntry = TextView(this).apply {
                tag = "msentry_${pos.mint}"   // V5.9.1458 recycle target
                text = if (currentPrice != null) "${pos.entryPrice.fmtPrice()} → ${currentPrice!!.fmtPrice()}" else "${pos.entryPrice.fmtPrice()} → pricing wait"
                setTextColor(AateUi.TEXT_MUTED)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
            }

            // P&L
            val tvPnl = TextView(this).apply {
                tag = "mspnl_${pos.mint}"   // V5.9.1458 recycle target
                text = "${if (pnlPct >= 0) "+" else ""}${String.format("%.1f", pnlPct)}%"
                setTextColor(if (pnlPct >= 0) AateUi.GREEN else AateUi.RED)
                textSize = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
                typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.5f)
            }

            // Hold time
            val tvHold = TextView(this).apply {
                tag = "mshold_${pos.mint}"   // V5.9.1458 recycle target
                text = "${holdMins}m"
                setTextColor(AateUi.TEXT_MUTED)
                textSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity
                typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.3f)
            }

            row.addView(tvSymbol)
            row.addView(tvEntry)
            row.addView(tvPnl)
            row.addView(tvHold)

            val div = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1).also { it.topMargin = 6 }
                setBackgroundColor(AateUi.SURFACE_3)
            }
            llMoonshotPositions.addView(row)
            llMoonshotPositions.addView(div)
        }
    }

    // V5.6.29d: Render Network Signals from Collective Intelligence
    private fun renderNetworkSignals() {
        // V5.9.1013 — optional panel; skip during Activity transition. Snapshot
        // showed black-screen stalls in renderNetworkSignals -> TextView/Layout.
        val now = System.currentTimeMillis()
        if (now - activityCreatedAtMs < 12_000L) return
        if (now - lastNetworkSigRenderMs < 12_000L) return
        // V5.9.1323 — UI Refresh Throttle Gate (P0-2 surgical). Defence-in-depth
        // on top of the existing 12s gate above; ensures even forced refresh
        // paths don't fan out within 1s.
        if (!com.lifecyclebot.engine.runtime.UiRefreshGate.shouldRender("Main.networkSignals", minIntervalMs = 1500L)) {
            return
        }
        lastNetworkSigRenderMs = now
        try {
            val rawSignals = com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.getActiveNetworkSignals()

            // V5.7.7: Filter out obviously corrupted signals (price scale bugs can create >10M% values)
            // Real meme pumps can hit 100,000% but anything above 1,000,000% is likely data corruption
            val signals = rawSignals.filter {
                it.pnlPct.isFinite() && it.pnlPct > -101.0 && it.pnlPct < 1_000_000.0
            }

            // Count by type
            val megaCount = signals.count { it.signalType == "MEGA_WINNER" }
            val hotCount = signals.count { it.signalType == "HOT_TOKEN" }
            val avoidCount = signals.count { it.signalType == "AVOID" }
            val totalActive = signals.size

            // Show/hide card based on whether we have signals
            cardNetworkSignals.visibility = if (totalActive > 0) android.view.View.VISIBLE else android.view.View.GONE

            if (totalActive == 0) return

            // Update stats
            tvNetworkSignalCount.text = "$totalActive active"
            tvNetworkMegaWinners.text = "MEGA: $megaCount"
            tvNetworkMegaWinners.setTextColor(if (megaCount > 0) AateUi.AMBER else AateUi.TEXT_MUTED)
            tvNetworkHotTokens.text = "HOT: $hotCount"
            tvNetworkHotTokens.setTextColor(if (hotCount > 0) AateUi.GREEN else AateUi.TEXT_MUTED)
            tvNetworkAvoid.text = "AVOID: $avoidCount"
            tvNetworkAvoid.setTextColor(if (avoidCount > 0) AateUi.RED else AateUi.TEXT_MUTED)

            // Get last sync time from CollectiveIntelligenceAI
            val lastRefresh = com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.getLastRefreshTime()
            val syncAgoSecs = (System.currentTimeMillis() - lastRefresh) / 1000
            tvNetworkLastSync.text = if (syncAgoSecs < 60) "Sync: ${syncAgoSecs}s" else "Sync: ${syncAgoSecs/60}m"

            // V5.9.1456 — STRUCTURE-HASH SKIP. This was the ONE heavy render with no
            // structural guard: it did an unconditional removeAllViews()+rebuild of
            // the signal rows every 12s (renderNetworkSignals 1277ms in 5.0.3458).
            // Sort + cap FIRST, then hash the visible row-set (symbol + type + bucketed
            // pnl). If the visible rows are identical to last paint, skip the teardown
            // entirely — the badge setText calls above already ran (cheap). Bucketing
            // pnl to whole-% stops sub-% drift from forcing a needless rebuild.
            val sortedSignals = signals.sortedWith(compareBy(
                { when (it.signalType) { "MEGA_WINNER" -> 0; "HOT_TOKEN" -> 1; "AVOID" -> 2; else -> 3 } },
                { -it.pnlPct }
            )).take(4)  // V5.9.1013: cap rows to reduce transition/layout work
            val sigHash = sortedSignals.joinToString("|") {
                "${it.signalType}:${it.symbol}:${it.pnlPct.toInt()}"
            }.hashCode()
            if (sigHash == lastNetworkSigHash && llNetworkSignals.childCount > 0) return
            lastNetworkSigHash = sigHash

            // Clear and repopulate list
            llNetworkSignals.removeAllViews()

            for (signal in sortedSignals) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.bottomMargin = 4 }
                }

                // Signal type emoji
                val emoji = when (signal.signalType) {
                    "MEGA_WINNER" -> "HOT"
                    "HOT_TOKEN" -> "GLOBAL"
                    "AVOID" -> "WARN"
                    else -> "RADAR"
                }
                val tvEmoji = TextView(this).apply {
                    text = emoji
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.marginEnd = 8 }
                }

                // Symbol
                val tvSymbol = TextView(this).apply {
                    text = signal.symbol.take(10)
                    setTextColor(when (signal.signalType) {
                        "MEGA_WINNER" -> AateUi.AMBER
                        "HOT_TOKEN" -> AateUi.GREEN
                        "AVOID" -> AateUi.RED
                        else -> AateUi.TEXT
                    })
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.35f)
                }

                // PnL %
                val pnlColor = if (signal.pnlPct >= 0) AateUi.GREEN else AateUi.RED
                val pnlSign = if (signal.pnlPct >= 0) "+" else ""
                val tvPnl = TextView(this).apply {
                    text = "$pnlSign${signal.pnlPct.toInt()}%"
                    setTextColor(pnlColor)
                    textSize = 12f
                    typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.2f)
                }

                // Source (broadcaster truncated)
                val tvSource = TextView(this).apply {
                    text = "from ${signal.broadcasterId.take(6)}..."
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 10f
                    typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.35f)
                }

                // Ack count if > 1
                if (signal.ackCount > 1) {
                    val tvAck = TextView(this).apply {
                        text = "x${signal.ackCount}"
                        setTextColor(0xFF00D4FF.toInt())
                        textSize = 10f
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.marginStart = 4 }
                    }
                    row.addView(tvEmoji)
                    row.addView(tvSymbol)
                    row.addView(tvPnl)
                    row.addView(tvSource)
                    row.addView(tvAck)
                } else {
                    row.addView(tvEmoji)
                    row.addView(tvSymbol)
                    row.addView(tvPnl)
                    row.addView(tvSource)
                }

                llNetworkSignals.addView(row)
            }
        } catch (e: Exception) {
            // Silent fail - don't crash UI for network signals
        }
    }

    // V5.6.29d: Render Project Sniper missions
    private fun renderSniperMissions() {
        try {
            val missions = com.lifecyclebot.v3.scoring.ProjectSniperAI.getActiveMissions()
            val dailyStats = com.lifecyclebot.v3.scoring.ProjectSniperAI.getDailyStats()
            val lifetimeStats = com.lifecyclebot.v3.scoring.ProjectSniperAI.getLifetimeStats()

            // Show/hide card
            cardSniperPositions.visibility = if (missions.isNotEmpty() || dailyStats.missions > 0) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }

            if (cardSniperPositions.visibility == android.view.View.GONE) return

            // Update stats
            tvSniperExposure.text = "${missions.size} missions"
            tvSniperRank.text = "STAR${lifetimeStats.generals} MEDAL${lifetimeStats.colonels + lifetimeStats.majors}"
            tvSniperWinRate.text = "${dailyStats.kills}K/${dailyStats.kia}KIA"

            val pnlColor = if (dailyStats.pnlSol >= 0) AateUi.GREEN else AateUi.RED
            val pnlSign = if (dailyStats.pnlSol >= 0) "+" else ""
            tvSniperDailyPnl.text = "Day: $pnlSign${String.format("%.2f", dailyStats.pnlSol)}"
            tvSniperDailyPnl.setTextColor(pnlColor)

            // Render active missions
            llSniperMissions.removeAllViews()

            for (mission in missions) {
                // V5.9.302: dead-feed guard — ref=0 must NOT count as -100%
                val currentPrice = mainUiCurrentPrice(mission.mint)
                val pnlPct = if (currentPrice != null && mission.entryPrice > 0.0) mainUiPnlPct6038(mission.entryPrice, currentPrice, "sniper_mission_6038/${mission.mint.take(8)}") else 0.0
                val holdTimeSecs = (System.currentTimeMillis() - mission.entryTime) / 1000

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.bottomMargin = 6 }
                }

                // Rank emoji
                val rankEmoji = when {
                    pnlPct >= 100 -> "STAR"
                    pnlPct >= 50 -> "MEDAL"
                    pnlPct >= 25 -> "MEDAL"
                    pnlPct >= 10 -> "MEDAL"
                    pnlPct >= 0 -> "TARGET"
                    else -> "LOSS"
                }
                val tvEmoji = TextView(this).apply {
                    text = rankEmoji
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.marginEnd = 6 }
                }

                // Symbol
                val tvSymbol = TextView(this).apply {
                    text = mission.symbol.take(8)
                    setTextColor(AateUi.RED)
                    textSize = 12f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.3f)
                }

                // PnL
                val pnlTextColor = if (pnlPct >= 0) AateUi.GREEN else AateUi.RED
                val tvPnl = TextView(this).apply {
                    text = "${if (pnlPct >= 0) "+" else ""}${String.format("%.1f", pnlPct)}%"
                    setTextColor(pnlTextColor)
                    textSize = 11f
                    typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.2f)
                }

                // Hold time
                val tvTime = TextView(this).apply {
                    text = "${holdTimeSecs}s"
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 10f
                    typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.15f)
                }

                // Entry age
                val tvAge = TextView(this).apply {
                    text = "@${mission.tokenAgeSecs}s"
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.15f)
                }

                // Size
                val tvSize = TextView(this).apply {
                    text = String.format("%.2f◎", mission.entrySol)
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.2f)
                }

                row.addView(tvEmoji)
                row.addView(tvSymbol)
                row.addView(tvPnl)
                row.addView(tvTime)
                row.addView(tvAge)
                row.addView(tvSize)

                llSniperMissions.addView(row)
            }
        } catch (e: Exception) {
            // Silent fail
        }
    }

    // V5.2: Setup chart time range and type controls
    private fun setupChartControls() {
        val timeButtons = listOf(
            "1m" to try { findViewById<TextView>(R.id.btnChart1m) } catch (_: Exception) { null },
            "5m" to try { findViewById<TextView>(R.id.btnChart5m) } catch (_: Exception) { null },
            "15m" to try { findViewById<TextView>(R.id.btnChart15m) } catch (_: Exception) { null },
            "1h" to try { findViewById<TextView>(R.id.btnChart1h) } catch (_: Exception) { null },
        )

        val typeButtons = listOf(
            "line" to try { findViewById<TextView>(R.id.btnChartLine) } catch (_: Exception) { null },
            "candle" to try { findViewById<TextView>(R.id.btnChartCandle) } catch (_: Exception) { null },
        )

        // Time range buttons
        for ((range, btn) in timeButtons) {
            btn?.setOnClickListener {
                chartTimeRange = range
                // Update button styles
                for ((r, b) in timeButtons) {
                    b?.setTextColor(if (r == range) AateUi.TEXT else AateUi.TEXT_MUTED)
                    b?.setBackgroundColor(if (r == range) AateUi.BLUE else AateUi.SURFACE)
                }
                // V5.8.0: Refresh candle chart for new timeframe
                val activeTs = try {
                    val mint = selectedChartMint
                    if (!mint.isNullOrBlank()) com.lifecyclebot.engine.BotService.status.tokens[mint]
                    else com.lifecyclebot.engine.BotService.status.tokens.values.firstOrNull { it.position.isOpen }
                        ?: com.lifecyclebot.engine.BotService.status.tokens.values.firstOrNull()
                } catch (_: Exception) { null }
                updateCandleChart(activeTs)
            }
        }

        // Chart type buttons
        for ((type, btn) in typeButtons) {
            btn?.setOnClickListener {
                chartType = type
                // Update button styles
                for ((t, b) in typeButtons) {
                    b?.setTextColor(if (t == type) AateUi.TEXT else AateUi.TEXT_MUTED)
                    b?.setBackgroundColor(if (t == type) AateUi.GREEN else AateUi.SURFACE)
                }
                // Toggle chart visibility
                priceChart.visibility = if (type == "line") android.view.View.VISIBLE else android.view.View.GONE
                candleChart.visibility = if (type == "candle") android.view.View.VISIBLE else android.view.View.GONE
            }
        }
    }

    // V5.6: Update DexScreener-style chart metrics
    private fun updateChartMetrics(ts: TokenState?) {
        if (ts == null) return

        // Market Cap
        tvChartMcap?.text = when {
            ts.lastMcap >= 1_000_000 -> "$${(ts.lastMcap / 1_000_000).toInt()}M"
            ts.lastMcap >= 1_000 -> "$${(ts.lastMcap / 1_000).toInt()}K"
            else -> "$${ts.lastMcap.toInt()}"
        }

        // 5m Volume (use recent history to calculate)
        // V5.9.1424 — ANR FIX: do not hold ts.history's lock on the MAIN thread
        // while filtering/summing. The trade loop also writes that list under the
        // same lock, so a UI refresh that lands mid-write blocked the main thread
        // (LineBreaker/render then stalled behind it). Take a fast shallow snapshot
        // under lock, then filter+sum lock-free off the critical section.
        val vol5m = try {
            val snap = synchronized(ts.history) { ts.history.toList() }
            val fiveMinAgo = System.currentTimeMillis() - (5 * 60 * 1000L)
            snap.asSequence().filter { it.ts > fiveMinAgo }.sumOf { it.volumeH1 }
        } catch (_: Exception) { 0.0 }

        tvChart5mVol?.text = when {
            vol5m >= 1_000_000 -> "$${(vol5m / 1_000_000).toInt()}M"
            vol5m >= 1_000 -> "$${(vol5m / 1_000).toInt()}K"
            vol5m > 0 -> "$${vol5m.toInt()}"
            else -> "$0"
        }
        tvChart5mVol?.setTextColor(if (vol5m > 10000) green else if (vol5m > 1000) AateUi.GREEN else AateUi.TEXT_MUTED)

        // Liquidity
        tvChartLiq?.text = when {
            ts.lastLiquidityUsd >= 1_000_000 -> "$${(ts.lastLiquidityUsd / 1_000_000).toInt()}M"
            ts.lastLiquidityUsd >= 1_000 -> "$${(ts.lastLiquidityUsd / 1_000).toInt()}K"
            else -> "$${ts.lastLiquidityUsd.toInt()}"
        }
        tvChartLiq?.setTextColor(when {
            ts.lastLiquidityUsd >= 50000 -> green
            ts.lastLiquidityUsd >= 10000 -> AateUi.BLUE
            else -> amber
        })

        // Holders (from last candle if available)
        val holders = try {
            ts.history.lastOrNull()?.holderCount ?: 0
        } catch (_: Exception) { 0 }
        tvChartHolders?.text = when {
            holders >= 1000 -> "${holders / 1000}K"
            holders > 0 -> "$holders"
            else -> "—"
        }

        // Buy Pressure
        val buyPressure = ts.lastBuyPressurePct
        tvChartBuyPressure?.text = "${buyPressure.toInt()}%"
        tvChartBuyPressure?.setTextColor(when {
            buyPressure >= 65 -> green
            buyPressure >= 50 -> AateUi.GREEN
            buyPressure >= 35 -> amber
            else -> red
        })
    }

    // V4.0: Update AI Status Panel with live data
    private fun updateAiStatusPanel(ts: TokenState?) {
        val nowAi = System.currentTimeMillis()
        if (nowAi - activityCreatedAtMs < 25_000L) return
        if (nowAi - lastAiStatusRenderMs < 20_000L && lastAiStatusRenderMs > 0L) return
        lastAiStatusRenderMs = nowAi
        try {
            // ═══════════════════════════════════════════════════════════════
            // V5.2: EMERGENT PATCH - Add RunTracker30D metrics to AI panel
            // ═══════════════════════════════════════════════════════════════

            // AI Health - show system integrity score if run active
            val integrityScore = try {
                if (com.lifecyclebot.engine.RunTracker30D.isRunActive()) {
                    com.lifecyclebot.engine.RunTracker30D.integrityScore()
                } else null
            } catch (_: Exception) { null }

            if (integrityScore != null) {
                tvAiHealth.text = "Integrity: $integrityScore/100"
                tvAiHealth.setTextColor(when {
                    integrityScore >= 80 -> green
                    integrityScore >= 50 -> amber
                    else -> red
                })
            } else {
                tvAiHealth.text = "41+ layers · MEME+CRYPTO"
                tvAiHealth.setTextColor(green)
            }

            // Trading Mode - from current token or default
            val tradingMode = ts?.position?.tradingMode?.ifEmpty { "SCANNING" } ?: "SCANNING"
            tvAiTradingMode.text = tradingMode.uppercase()
            tvAiTradingMode.setTextColor(when {
                tradingMode.contains("LAUNCH", ignoreCase = true) -> purple
                tradingMode.contains("SNIPE", ignoreCase = true) -> amber
                tradingMode.contains("RANGE", ignoreCase = true) -> green
                else -> muted
            })

            // Market Regime - infer from token phase or liquidity
            val regime = when {
                ts?.phase?.contains("pump", ignoreCase = true) == true -> "MEME_MICRO"
                ts?.lastLiquidityUsd ?: 0.0 > 100_000 -> "MID_CAPS"
                ts?.lastLiquidityUsd ?: 0.0 > 20_000 -> "MAJORS"
                else -> "MEME_MICRO"
            }
            tvAiRegime.text = regime.uppercase()
            tvAiRegime.setTextColor(when {
                regime.contains("MEME", ignoreCase = true) -> purple
                regime.contains("MID", ignoreCase = true) -> green
                regime.contains("MAJOR", ignoreCase = true) -> amber
                else -> muted
            })

            // Treasury Mode Status
            val treasuryStatus = try {
                val positions = com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositions()
                if (positions.isNotEmpty()) "SCALPING (${positions.size})"
                else if (com.lifecyclebot.v3.scoring.CashGenerationAI.getDailyPnlSol() >= 3.33) "TARGET HIT"
                else "HUNTING"
            } catch (_: Exception) { "IDLE" }
            tvAiTreasury.text = treasuryStatus
            tvAiTreasury.setTextColor(AateUi.AMBER)

            // ShitCoin Mode Status
            val shitCoinStatus = try {
                val stats = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getStats()
                when (stats.mode) {
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.HUNTING -> "HUNTING"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.POSITIONED -> "ACTIVE (${stats.activePositions})"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.CAUTIOUS -> "CAUTIOUS"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.PAUSED -> "PAUSED"
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.GRADUATION -> "WATCHING GRAD"
                }
            } catch (_: Exception) { "IDLE" }
            tvAiShitCoin.text = shitCoinStatus
            tvAiShitCoin.setTextColor(AateUi.AMBER) // Orange

            // V5.2: Learning Progress - use RunTracker30D if active, else FluidLearningAI
            val learningPct = try {
                if (com.lifecyclebot.engine.RunTracker30D.isRunActive()) {
                    com.lifecyclebot.engine.RunTracker30D.metrics.learning
                } else {
                    com.lifecyclebot.v3.scoring.FluidLearningAI.getMaturityPercent()
                }
            } catch (_: Exception) { 0.0 }

            // V5.2: Show run day if active
            val runInfo = try {
                if (com.lifecyclebot.engine.RunTracker30D.isRunActive()) {
                    " (Day ${com.lifecyclebot.engine.RunTracker30D.getCurrentDay()})"
                } else ""
            } catch (_: Exception) { "" }

            tvAiLearning.text = "%.1f%% learning$runInfo".format(learningPct)
            tvAiLearning.setTextColor(when {
                learningPct >= 50.0 -> green
                learningPct >= 20.0 -> amber
                else -> AateUi.BLUE // blue
            })

            // V5.6: ML Engine Status - show training progress
            val mlStatus = try {
                com.lifecyclebot.ml.OnDeviceMLEngine.getStatus()
            } catch (_: Exception) { "Not initialized" }

            // Active AI Layers - concise list with ML
            // V5.9.230: Live Education layer health — top performing + muted
            // V5.9.1332 — main-thread ANR fix: getAllLayerMaturity() iterates all
            // layer histories and was producing 1259ms freezes via
            // getLayerLevelProgress(). Route through UiSnapshotCache (2.5s TTL).
            val eduHealthStr = try {
                val maturity = com.lifecyclebot.ui.UiSnapshotCache.eduAllLayerMaturity()
                val top = maturity.entries
                    .filter { it.value.trades >= 10 }
                    .sortedByDescending { it.value.smoothedAccuracy }
                    .take(4)
                    .joinToString(" · ") { "${it.key.take(6)}(${(it.value.smoothedAccuracy*100).toInt()}%)" }
                val muted = maturity.entries
                    .filter { !it.value.isActive }
                    .take(2)
                    .joinToString(", ") { "BLOCK${it.key.take(6)}" }
                val metaConf = try {
                    val mc = com.lifecyclebot.v3.scoring.MetaCognitionAI.calculateMetaConfidence(emptyList())
                    " | Meta:${mc.confidence.toInt()}%"
                } catch (_: Exception) { "" }
                val symCtx = try {
                    " | Sym:${com.lifecyclebot.engine.SymbolicContext.getDiagnostics().take(18)}"
                } catch (_: Exception) { "" }
                val sentLine = try {
                    " | ${com.lifecyclebot.engine.SentientPersonality.getStatusLine().take(24)}"
                } catch (_: Exception) { "" }
                "${if (top.isNotEmpty()) "RANK $top" else "Learning..."}${if (muted.isNotEmpty()) " | $muted" else ""}$metaConf$symCtx$sentLine"
            } catch (_: Exception) {
                "Entry · Exit · Momentum · Liquidity · Regime · ShitCoin · Express · ML($mlStatus)"
            }
            tvAiLayers.text = eduHealthStr
            tvAiLayers.setTextColor(muted)

        } catch (e: Exception) {
            tvAiHealth.text = "Error"
            tvAiHealth.setTextColor(red)
        }
    }

    /**
     * V5.2: Update tile stats with real data from each AI layer
     * Shows wins/trades, win rate, or other relevant stats on each tile
     */
    private fun updateTileStats() {
        // V3 Core - show total open positions across ALL layers and overall learning progress
        try {
            // V5.2.11: V3 represents the CORE ENGINE, show aggregate stats
            val treasuryPos = com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositions().size
            val shitCoinPos = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositions().size
            val expressPos = com.lifecyclebot.v3.scoring.ShitCoinExpress.getActiveRides().size
            val manipPos = com.lifecyclebot.v3.scoring.ManipulatedTraderAI.getActivePositions().size
            val qualityPos = com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositions().size
            val moonshotPos = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositions().size
            val blueChipPos = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositions().size
            val totalOpenPos = treasuryPos + shitCoinPos + expressPos + manipPos + qualityPos + moonshotPos + blueChipPos

            val learningPct = com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() * 100

            // Show: total positions | learning%
            tvV3Stats.text = "$totalOpenPos | ${learningPct.toInt()}%"
            tvV3Stats.setTextColor(when {
                learningPct >= 50 -> green
                learningPct >= 20 -> amber
                else -> AateUi.BLUE // blue (learning)
            })
        } catch (_: Exception) { tvV3Stats.text = "—" }

        // Treasury - show daily P&L and active scalps
        try {
            val positions = com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositions()
            val dailyPnl = com.lifecyclebot.v3.scoring.CashGenerationAI.getDailyPnlSol()
            val posCount = positions.size
            if (posCount > 0 || dailyPnl != 0.0) {
                val pnlStr = if (dailyPnl >= 0) "+${String.format("%.2f", dailyPnl)}" else String.format("%.2f", dailyPnl)
                tvTreasuryStats.text = "$posCount | $pnlStr"
                tvTreasuryStats.setTextColor(if (dailyPnl >= 0) green else red)
            } else {
                tvTreasuryStats.text = "0/0"
                tvTreasuryStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvTreasuryStats.text = "—" }

        // BlueChip - show active positions and win rate
        // V5.2.11: Blue tile shows Quality ($100K-$1M) + BlueChip ($1M+) combined
        try {
            val qualityPos = com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositions()
            val blueChipPos = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositions()
            val qualityWR = com.lifecyclebot.v3.scoring.QualityTraderAI.getWinRate().toInt()
            val blueChipStats = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getStats()

            val totalPos = qualityPos.size + blueChipPos.size
            // Show combined stats: Quality | BlueChip
            if (totalPos > 0 || qualityWR > 0 || blueChipStats.dailyTradeCount > 0) {
                // Format: "Q:2 B:1" or "Q:0 B:3"
                tvBlueChipStats.text = "${qualityPos.size}/${blueChipPos.size}"
                tvBlueChipStats.setTextColor(when {
                    totalPos > 0 -> green
                    else -> amber
                })
            } else {
                tvBlueChipStats.text = "0/0"
                tvBlueChipStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvBlueChipStats.text = "—" }

        // ShitCoin - show active positions and mode
        try {
            val stats = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getStats()
            val posCount = stats.activePositions
            val winRate = stats.winRate.toInt()
            if (posCount > 0 || stats.dailyTradeCount > 0) {
                tvShitCoinStats.text = "$posCount | $winRate%"
                tvShitCoinStats.setTextColor(when {
                    winRate >= 60 -> green
                    winRate >= 45 -> amber
                    else -> red
                })
            } else {
                tvShitCoinStats.text = "0/0"
                tvShitCoinStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvShitCoinStats.text = "—" }

        // ShitCoinExpress - show active rides and win rate
        try {
            val stats = com.lifecyclebot.v3.scoring.ShitCoinExpress.getStats()
            val posCount = stats.activeRides
            val winRate = stats.winRate.toInt()
            if (posCount > 0 || stats.dailyRides > 0) {
                tvExpressStats.text = "$posCount | $winRate%"
                tvExpressStats.setTextColor(when {
                    winRate >= 60 -> green
                    winRate >= 45 -> amber
                    else -> red
                })
            } else {
                tvExpressStats.text = "0/0"
                tvExpressStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvExpressStats.text = "—" }

        // MANIP The Manipulated - show active positions and win rate
        try {
            val manipStats = com.lifecyclebot.v3.scoring.ManipulatedTraderAI.getStats()
            val posCount = manipStats.activeCount
            val totalTrades = manipStats.dailyWins + manipStats.dailyLosses
            val winRate = if (totalTrades > 0) (manipStats.dailyWins * 100 / totalTrades) else 0
            if (posCount > 0 || totalTrades > 0) {
                tvManipStats.text = "$posCount | $winRate%"
                tvManipStats.setTextColor(when {
                    winRate >= 60 -> green
                    winRate >= 45 -> amber
                    else -> red
                })
            } else {
                tvManipStats.text = "0/0"
                tvManipStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvManipStats.text = "—" }

        // Moonshot - show active positions and learning progress
        try {
            val positions = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositions()
            val posCount = positions.size
            val winRate = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getWinRatePct()
            val totalTrades = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyWins() + com.lifecyclebot.v3.scoring.MoonshotTraderAI.getDailyLosses()
            if (posCount > 0 || totalTrades > 0) {
                tvMoonshotStats.text = "$posCount | $winRate%"
                tvMoonshotStats.setTextColor(when {
                    winRate >= 60 -> green
                    winRate >= 45 -> amber
                    else -> red
                })
            } else {
                tvMoonshotStats.text = "0/0"
                tvMoonshotStats.setTextColor(muted)
            }
        } catch (_: Exception) { tvMoonshotStats.text = "—" }

        // V5.7: Perps - show active positions and win rate
        try {
            val perpsAI = com.lifecyclebot.perps.PerpsTraderAI
            val posCount = perpsAI.getPositionCount()
            val winRate = perpsAI.getWinRatePct()
            val totalTrades = perpsAI.getDailyWins() + perpsAI.getDailyLosses()

            if (perpsAI.isEnabled()) {
                if (posCount > 0 || totalTrades > 0) {
                    tvPerpsStats?.text = "$posCount | $winRate%"
                    tvPerpsStats?.setTextColor(when {
                        winRate >= 60 -> green
                        winRate >= 45 -> amber
                        else -> red
                    })
                } else {
                    tvPerpsStats?.text = "0/0"
                    tvPerpsStats?.setTextColor(muted)
                }

                // Update Perps card if visible
                updatePerpsCard(perpsAI)
            } else {
                tvPerpsStats?.text = "OFF"
                tvPerpsStats?.setTextColor(muted)
            }

            // V5.7.6: ALWAYS update Tokenized Stocks card - it has its own engine
            // TokenizedStockTrader is independent of PerpsTraderAI
            updateTokenizedStocksCard()
        updateCryptoAltsCard()
        } catch (_: Exception) { tvPerpsStats?.text = "—" }

        // AI Brain - show active/total layers
        try {
            val diagnostics = com.lifecyclebot.v3.scoring.EducationSubLayerAI.runDiagnostics()
            val activeLayers = diagnostics.count { it.value }
            val totalLayers = diagnostics.size
            tvAiBrainStats?.text = "$activeLayers/$totalLayers"
            tvAiBrainStats?.setTextColor(when {
                activeLayers >= 20 -> green
                activeLayers >= 10 -> amber
                else -> muted
            })
        } catch (_: Exception) { tvAiBrainStats?.text = "—" }

        // Shadow - show shadow trades count
        try {
            val stats = com.lifecyclebot.engine.ShadowLearningEngine.getStats()
            val openTrades = stats.openTrades
            val totalTrades = stats.totalTrades
            tvShadowStats?.text = "$openTrades/$totalTrades"
            tvShadowStats?.setTextColor(if (totalTrades > 0) green else muted)
        } catch (_: Exception) { tvShadowStats?.text = "—" }

        // Regimes - show current regime
        try {
            val regime = com.lifecyclebot.engine.MarketRegimeAI.getCurrentRegime()
            val regimeLabel = regime.label
            val regimeShort = when {
                regimeLabel.contains("MEME", ignoreCase = true) -> "MEME"
                regimeLabel.contains("MID", ignoreCase = true) -> "MID"
                regimeLabel.contains("MAJOR", ignoreCase = true) -> "MAJ"
                regimeLabel.contains("BULL", ignoreCase = true) -> "BULL"
                regimeLabel.contains("BEAR", ignoreCase = true) -> "BEAR"
                regimeLabel.contains("NEUTRAL", ignoreCase = true) -> "NEU"
                else -> regimeLabel.take(4)
            }
            tvRegimesStats?.text = regimeShort
            tvRegimesStats?.setTextColor(when {
                regimeLabel.contains("BULL", ignoreCase = true) -> green
                regimeLabel.contains("BEAR", ignoreCase = true) -> red
                else -> amber
            })
        } catch (_: Exception) { tvRegimesStats?.text = "—" }

        // 25 AIs - show learning progress percentage
        try {
            val learningPct = com.lifecyclebot.v3.scoring.FluidLearningAI.getMaturityPercent()
            tv25AIsStats?.text = "${learningPct.toInt()}%"
            tv25AIsStats?.setTextColor(when {
                learningPct >= 50.0 -> green
                learningPct >= 20.0 -> amber
                else -> AateUi.BLUE // blue
            })
        } catch (_: Exception) { tv25AIsStats?.text = "—" }
    }

    /**
     * V5.7: Update Perps Trading Card UI
     */
    private fun updatePerpsCard(perpsAI: com.lifecyclebot.perps.PerpsTraderAI) {
        try {
            if (!perpsAI.isEnabled() || !perpsAI.hasAcknowledgedRisk()) {
                cardPerpsTrading?.visibility = View.GONE
                return
            }

            // V5.7.6: Perps card moved to MultiAssetActivity - keep hidden
            cardPerpsTrading?.visibility = View.GONE
            return

            // DEPRECATED: All code below is unused - perps card now in Markets UI
            val state = perpsAI.getState()
            val readiness = perpsAI.getLiveReadiness()
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)

            // Mode badge
            tvPerpsModeBadge?.text = if (cfg.paperMode) "PAPER" else "LIVE"
            tvPerpsModeBadge?.setBackgroundResource(
                if (cfg.paperMode) R.drawable.pill_bg_yellow else R.drawable.pill_bg_green
            )

            // V5.0.6593 §SHARED_WALLET_HERO_TRUTH — operator directive Feb 2026:
            // "Trader-specific screens may filter positions/PnL by trader/lane,
            //  but may NOT invent their own wallet balance." The Perps card
            // previously showed state.paperBalanceSol (a trader-local cache
            // that could diverge from the canonical authority — that's how
            // the Meme hero showed 5.09 SOL as BALANCE when total equity
            // was 14.25 SOL). Route through PaperCapitalAuthority6577 so
            // every hero reads the same immutable snapshot.
            val balance = if (cfg.paperMode) {
                try {
                    val snap = com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("PERPS_CARD")
                    if (snap.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.RECONCILED) snap.equitySol else 0.0
                } catch (_: Throwable) { state.paperBalanceSol }
            } else state.liveBalanceSol
            tvPerpsBalance?.text = "%.4f".format(balance)

            // P&L
            val pnlPct = state.dailyPnlPct
            val pnlSign = if (pnlPct >= 0) "+" else ""
            tvPerpsPnl?.text = "$pnlSign${"%.2f".format(pnlPct)}%"
            tvPerpsPnl?.setTextColor(if (pnlPct >= 0) AateUi.GREEN else AateUi.RED)

            // Win Rate
            val winRate = perpsAI.getWinRatePct()
            tvPerpsWinRate?.text = "${winRate}%"
            tvPerpsWinRate?.setTextColor(when {
                winRate >= 55 -> AateUi.GREEN
                winRate >= 45 -> AateUi.AMBER
                else -> AateUi.RED
            })

            // Trades
            tvPerpsTrades?.text = "${state.dailyTrades}"

            // Readiness gauge
            tvPerpsReadinessPhase?.text = readiness.phase.displayName
            tvPerpsReadinessPhase?.setTextColor(android.graphics.Color.parseColor(readiness.phase.color))

            // Progress bar
            val progressPct = readiness.getProgressPct()
            val barWidth = (cardPerpsTrading?.width ?: 300) * progressPct / 100
            viewPerpsReadinessBar?.layoutParams?.width = barWidth.coerceAtLeast(0)
            viewPerpsReadinessBar?.requestLayout()

            tvPerpsReadinessText?.text = readiness.recommendation

            // V5.0.6529 §OFF_MAIN_UI_REFACTOR — was launching on
            // Dispatchers.Main and calling PerpsMarketDataFetcher.getMarketData
            // there. That network call was blocking the UI thread on cold
            // cache and contributing to the operator's ANR hints. Fetch all
            // four markets in parallel on IO, then switch to Main only for
            // the TextView update.
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val sol = try { com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(com.lifecyclebot.perps.PerpsMarket.SOL) } catch (_: Exception) { null }
                val aapl = try { com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(com.lifecyclebot.perps.PerpsMarket.AAPL) } catch (_: Exception) { null }
                val tsla = try { com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(com.lifecyclebot.perps.PerpsMarket.TSLA) } catch (_: Exception) { null }
                val nvda = try { com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(com.lifecyclebot.perps.PerpsMarket.NVDA) } catch (_: Exception) { null }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (sol != null) {
                        tvPerpsSolPrice?.text = "$${"%.2f".format(sol.price)}"
                        val changeSign = if (sol.priceChange24hPct >= 0) "+" else ""
                        tvPerpsSolChange?.text = "$changeSign${"%.1f".format(sol.priceChange24hPct)}%"
                        tvPerpsSolChange?.setTextColor(
                            if (sol.priceChange24hPct >= 0) AateUi.GREEN else AateUi.RED
                        )
                    } else {
                        tvPerpsSolPrice?.text = "$—"
                        tvPerpsSolChange?.text = "—"
                    }
                    tvPerpsAaplPrice?.text = aapl?.let { "$${"%.2f".format(it.price)}" } ?: "$--"
                    tvPerpsTslaPrice?.text = tsla?.let { "$${"%.2f".format(it.price)}" } ?: "$--"
                    tvPerpsNvdaPrice?.text = nvda?.let { "$${"%.2f".format(it.price)}" } ?: "$--"
                }
            }

            // V5.7.1: Update Layer Confidence Dashboard
            updateLayerConfidenceDashboard()

        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "Perps card update error: ${e.message}")
        }
    }

    /**
     * V5.7.1: Update Layer Confidence Dashboard with top performing layers
     */
    private fun updateLayerConfidenceDashboard() {
        try {
            val bridge = com.lifecyclebot.perps.PerpsLearningBridge
            val layerStats = bridge.getLayerPerpsStats()

            // Sort layers by trust score
            val sortedLayers = layerStats.entries
                .sortedByDescending { it.value.first }
                .take(4)

            // Update layer count
            tvLayerSyncCount?.text = "${bridge.getConnectedLayerCount()} layers"

            // Update top 4 layers
            sortedLayers.getOrNull(0)?.let { (name, stats) ->
                tvLayer1Name?.text = name.replace("TraderAI", "").replace("AI", "")
                val score = (stats.first * 100).toInt()
                tvLayer1Score?.text = "$score%"
                tvLayer1Score?.setTextColor(getScoreColor(score))
            }

            sortedLayers.getOrNull(1)?.let { (name, stats) ->
                tvLayer2Name?.text = name.replace("TraderAI", "").replace("AI", "")
                val score = (stats.first * 100).toInt()
                tvLayer2Score?.text = "$score%"
                tvLayer2Score?.setTextColor(getScoreColor(score))
            }

            sortedLayers.getOrNull(2)?.let { (name, stats) ->
                tvLayer3Name?.text = name.replace("TraderAI", "").replace("AI", "")
                val score = (stats.first * 100).toInt()
                tvLayer3Score?.text = "$score%"
                tvLayer3Score?.setTextColor(getScoreColor(score))
            }

            sortedLayers.getOrNull(3)?.let { (name, stats) ->
                tvLayer4Name?.text = name.replace("TraderAI", "").replace("AI", "")
                val score = (stats.first * 100).toInt()
                tvLayer4Score?.text = "$score%"
                tvLayer4Score?.setTextColor(getScoreColor(score))
            }

            // Update learning stats
            tvLayerLearningEvents?.text = "${bridge.getTotalLearningEvents()} learning events"
            tvLayerCrossSync?.text = "${bridge.getCrossLayerSyncs()} cross-syncs"

            // V5.7.3: Update Learning Insights Panel
            updateLearningInsightsPanel()

        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug("MainActivity", "Layer dashboard update error: ${e.message}")
        }
    }

    private fun getScoreColor(score: Int): Int {
        return when {
            score >= 80 -> AateUi.GREEN  // Green
            score >= 60 -> AateUi.AMBER  // Amber
            score >= 40 -> AateUi.BLUE  // Blue
            else -> AateUi.RED          // Red
        }
    }

    /**
     * V5.2.8: Update 30-Day Run Stats Card
     * Shows balance, return, drawdown, trades, W/L/S, win rate, learning metrics, and integrity
     */
    private fun update30DayRunStats() {
        // V5.9.348: Per-trader 30-day / lifetime stats card, driven by currentReadinessTab.
        when (currentReadinessTab) {
            "ALTS"  -> render30DayAlts()
            "PERPS" -> render30DayPerps()
            else    -> render30DayMeme()
        }
    }

    /** V5.9.348: Meme 30-day proof run (native RunTracker30D). */
    private fun render30DayMeme() {
        val tracker = com.lifecyclebot.engine.RunTracker30D

        // Show/hide card based on whether run is active
        if (!tracker.isRunActive()) {
            card30DayRun.visibility = View.GONE
            return
        }
        card30DayRun.visibility = View.VISIBLE

        // Day counter
        val currentDay = tracker.getCurrentDay()
        tv30DayCounter.text = "Day $currentDay/30"

        val account = com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("MEME_30D")
        tv30DayBalance.text = if (account.accountAvailable) String.format("%.4f SOL", account.cashSol) else "ACCOUNT UNAVAILABLE"
        // A desk return cannot divide desk PnL by the shared account balance.
        tv30DayReturn.text = "N/A"
        tv30DayReturn.setTextColor(muted)

        // Max Drawdown
        tv30DayDrawdown.text = "N/A"
        tv30DayDrawdown.setTextColor(muted)

        // V5.0.6086 — operator mandate: main UI displays must match the Journal.
        // The 30D/proof card lives on the main screen, so its headline figures use
        // the same JournalActivity parity snapshot as the Journal header. Strategy-
        // clean/proof-run internals can remain diagnostic, but visible count/WR/PnL
        // must not contradict the Journal.
        val meme = tracker.getLaneStats("MEME")
        val memeTrades = (meme["trades"] as? Int) ?: 0
        val memeWins = (meme["wins"] as? Int) ?: 0
        val memeLosses = (meme["losses"] as? Int) ?: 0
        val memeScratches = (meme["scratches"] as? Int) ?: 0
        tv30DayTrades.text = memeTrades.toString()

        // W/L/S
        tv30DayWLS.text = "$memeWins / $memeLosses / $memeScratches"

        // Win rate - exclude scratches from calculation
        val meaningfulTrades = memeWins + memeLosses
        val winRate = if (meaningfulTrades > 0) {
            (memeWins * 100 / meaningfulTrades)
        } else 0
        tv30DayWinRate.text = "$winRate%"
        tv30DayWinRate.setTextColor(when {
            winRate >= 60 -> green
            winRate >= 45 -> amber
            else -> red
        })

        // Intelligence metrics
        val journalLearningPct = (memeTrades.toDouble() / 5_000.0).coerceIn(0.0, 1.0) * 100.0
        tv30DayLearning.text = String.format("%.1f", journalLearningPct) + "%"
        tv30DayAccuracy.text = "$winRate%"
        tv30DayAccuracy.setTextColor(when {
            winRate >= 60 -> green
            winRate >= 45 -> amber
            else -> red
        })

        // Integrity score
        val integrity = tracker.integrityScore()
        tv30DayIntegrity.text = integrity.toString()
        tv30DayIntegrity.setTextColor(when {
            integrity >= 80 -> green
            integrity >= 60 -> amber
            else -> red
        })
    }

    /** V5.9.348: Alts "Lifetime" proof card (CryptoAltTrader has no 30-day window). */
    private fun render30DayAlts() {
        card30DayRun.visibility = View.VISIBLE
        val stats = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
            com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.CRYPTO,
        )
        val totalTrades = stats.trades
        val wins = stats.wins
        val losses = stats.losses
        val scratches = stats.scratches
        val account = com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.read("CRYPTO_30D")
        val openPositions = try { com.lifecyclebot.perps.CryptoAltTrader.getAllPositions().count { it.closeTime == null } } catch (_: Throwable) { 0 }
        val phaseLabel = com.lifecyclebot.perps.crypto.brain.CryptoBrain.maturity().name

        tv30DayCounter.text = "CRYPTO · LIFETIME"
        tv30DayBalance.text = if (account.accountAvailable) String.format("%.4f SOL", account.cashSol) else "ACCOUNT UNAVAILABLE"
        tv30DayReturn.text = "N/A"
        tv30DayReturn.setTextColor(muted)

        tv30DayDrawdown.text = "N/A"
        tv30DayDrawdown.setTextColor(muted)

        tv30DayTrades.text = totalTrades.toString()
        tv30DayWLS.text = "$wins / $losses / $scratches"

        val meaningful = wins + losses
        val winRate = if (meaningful > 0) (wins * 100 / meaningful) else 0
        tv30DayWinRate.text = "$winRate%"
        tv30DayWinRate.setTextColor(when {
            winRate >= 60 -> green
            winRate >= 45 -> amber
            else -> red
        })

        tv30DayLearning.text = phaseLabel
        tv30DayAccuracy.text = "$winRate%"
        tv30DayAccuracy.setTextColor(when {
            winRate >= 60 -> green
            winRate >= 45 -> amber
            else -> red
        })
        tv30DayIntegrity.text = openPositions.toString()
        tv30DayIntegrity.setTextColor(Color.parseColor("#00BFFF"))
    }

    /** V5.9.348: Perps "Lifetime" proof card (PerpsTraderAI has no native 30-day window). */
    private fun render30DayPerps() {
        card30DayRun.visibility = View.VISIBLE
        val perps = com.lifecyclebot.perps.PerpsTraderAI
        // V5.9.418 — UNIFIED PERPS STAT PARITY.
        // Was: only PerpsTraderAI lifetime stats → top-bar (which sums every
        // markets bucket) and the 30-Day card disagreed (top-bar showed 12
        // trades, card showed 0). Now we sum every markets trader the same
        // way renderPerpsReadiness() and the top-bar do, so all three views
        // tell the same story.
        val jupiterTrades = try { perps.getLifetimeTrades() } catch (_: Exception) { 0 }
        val jupiterWins   = try { perps.getLifetimeWins() } catch (_: Exception) { 0 }
        val jupiterLosses = try { perps.getLifetimeLosses() } catch (_: Exception) { 0 }
        val jupiterPnl    = try { perps.getLifetimePnlSol() } catch (_: Exception) { 0.0 }
        // V5.9.444 — start from Jupiter Perps ONLY. Alts was being added into
        // Markets totals which made CRYPTO and MARKETS tabs show identical
        // numbers when alts was the only sub-trader with trades (user report:
        // both tabs showed 197t / 31% WR / 35/75/87 byte-for-byte). Markets
        // now aggregates Perps + Stocks + Forex + Metals + Commodities only.
        var trades = jupiterTrades
        var wins   = jupiterWins
        var losses = jupiterLosses
        var aggPnlSol = jupiterPnl
        try {
            trades += com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades()
            wins   += com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades()
            // V5.9.419 — no getLosingTrades() on this trader → don't fake
            // losses as (total-wins). The residual surfaces as scratches.
            aggPnlSol += com.lifecyclebot.perps.TokenizedStockTrader.getTotalPnlSol()
        } catch (_: Exception) {}
        try {
            trades += com.lifecyclebot.perps.ForexTrader.getTotalTrades()
            wins   += com.lifecyclebot.perps.ForexTrader.getWinningTrades()
            aggPnlSol += com.lifecyclebot.perps.ForexTrader.getTotalPnlSol()
        } catch (_: Exception) {}
        try {
            trades += com.lifecyclebot.perps.MetalsTrader.getTotalTrades()
            wins   += com.lifecyclebot.perps.MetalsTrader.getWinningTrades()
            aggPnlSol += com.lifecyclebot.perps.MetalsTrader.getTotalPnlSol()
        } catch (_: Exception) {}
        try {
            trades += com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades()
            wins   += com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades()
            aggPnlSol += com.lifecyclebot.perps.CommoditiesTrader.getTotalPnlSol()
        } catch (_: Exception) {}

        val balance      = try { perps.getBalance() } catch (_: Exception) { 0.0 }
        val learningPct  = try { perps.getLearningProgress() } catch (_: Exception) { 0 }
        val discipline   = try { perps.getDisciplineScore() } catch (_: Exception) { 0 }
        val readiness    = try { perps.getLiveReadiness() } catch (_: Exception) { null }

        tv30DayCounter.text = "AATE MARKETS · LIFETIME"
        tv30DayBalance.text = String.format("%.4f SOL", balance)

        // Trade-weighted return: prefer aggregate PnL across all market buckets
        // when present, fall back to Jupiter-perps readiness pct for parity
        // with prior builds.
        val returnPct = if (aggPnlSol != 0.0 && balance > 0.0) {
            (aggPnlSol / balance) * 100.0
        } else {
            readiness?.paperPnlPct ?: 0.0
        }
        val sign = if (returnPct >= 0) "+" else ""
        tv30DayReturn.text = "$sign${String.format("%.2f", returnPct)}%"
        tv30DayReturn.setTextColor(if (returnPct >= 0) green else red)

        val maxDD = readiness?.maxDrawdownPct ?: 0.0
        tv30DayDrawdown.text = String.format("%.1f%%", maxDD)
        tv30DayDrawdown.setTextColor(when {
            maxDD <= 10.0 -> green
            maxDD <= 25.0 -> amber
            else          -> red
        })

        tv30DayTrades.text = trades.toString()
        // V5.9.419 — show real scratches as the residual (trades not flagged
        // as wins or losses, i.e. tiny scratch trades + sub-traders without
        // a separate getLosingTrades() exposing). Was hardcoded to "0".
        val scratches = (trades - wins - losses).coerceAtLeast(0)
        tv30DayWLS.text = "$wins / $losses / $scratches"

        val meaningful = wins + losses
        val winRate = if (meaningful > 0) (wins * 100 / meaningful) else 0
        tv30DayWinRate.text = "$winRate%"
        tv30DayWinRate.setTextColor(when {
            winRate >= 55 -> green
            winRate >= 45 -> amber
            else -> red
        })

        tv30DayLearning.text = "$learningPct%"
        tv30DayAccuracy.text = "$discipline"
        tv30DayAccuracy.setTextColor(when {
            discipline >= 70 -> green
            discipline >= 50 -> amber
            else             -> red
        })
        tv30DayIntegrity.text = (readiness?.readinessScore ?: 0).toString()
        tv30DayIntegrity.setTextColor(when {
            (readiness?.readinessScore ?: 0) >= 70 -> green
            (readiness?.readinessScore ?: 0) >= 50 -> amber
            else                                    -> red
        })
    }

    /**
     * V5.7.5: Show 30-Day Run Reset Dialog
     */
    private fun show30DayResetDialog() {
        val tracker = com.lifecyclebot.engine.RunTracker30D

        val message = """
SYNC RESET 30-DAY RUN TRACKER?

Current Stats:
• Day: ${tracker.getCurrentDay()}/30
• Balance: ${"%.4f".format(tracker.currentBalance)} SOL
• Trades: ${tracker.totalTrades}
• W/L/S: ${tracker.wins}/${tracker.losses}/${tracker.scratches}

WARN This will:
• Clear all trading history
• Reset balance to current wallet
• Start a new 30-day period

This cannot be undone!
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("SYNC Reset 30-Day Tracker")
            .setMessage(message)
            .setPositiveButton("RESET") { dialog, _ ->
                try {
                    // Get current wallet balance for fresh start
                    val currentWalletBalance = com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635
                        .read("RUN_TRACKER_RESET").cashSol

                    // Reset the tracker
                    tracker.reset()

                    // Start a fresh run with current balance
                    tracker.startRun(currentWalletBalance)

                    Toast.makeText(this, "OK 30-Day Tracker Reset! New run started.", Toast.LENGTH_LONG).show()

                    // Update UI
                    update30DayRunStats()

                    performHaptic()
                } catch (e: Exception) {
                    Toast.makeText(this, "Reset failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    /**
     * V5.6.9: Update Live Readiness Indicator
     * Shows when paper trading performance is ready for live mode
     *
     * Criteria for READY status:
     * - 1000+ trades (enough data)
     * - 42%+ win rate (profitable with good R:R)
     * - Mature or Continuous phase
     */
    private fun updateLiveReadiness() {
        try {
            // V5.9.348: Route to the selected trader tab (MEME / ALTS / PERPS)
            updateTradersSummary()
            // V5.9.354: Stamp the active tab onto the card title so cross-tab
            // confusion is impossible — user can read at a glance which
            // trader's stats are showing.
            tvLiveReadinessTitle?.text = when (currentReadinessTab) {
                "ALTS"  -> "LIVE READINESS · CRYPTO"
                "PERPS" -> "LIVE READINESS · MARKETS"  // V5.9.433 — renamed from AATE MARKETS
                else    -> "LIVE READINESS · MEME"
            }
            when (currentReadinessTab) {
                "ALTS"  -> renderAltsReadiness()
                "PERPS" -> renderPerpsReadiness()
                else    -> renderMemeReadiness()
            }

            // Hide card if in live mode (already trading live)
            try {
                val prefs = getSharedPreferences("bot_config", MODE_PRIVATE)
                val isPaperMode = prefs.getBoolean("paper_mode", true)
                cardLiveReadiness.visibility = if (isPaperMode) View.VISIBLE else View.GONE
            } catch (_: Exception) {
                cardLiveReadiness.visibility = View.VISIBLE
            }
        } catch (_: Exception) {
            // Silently fail — non-critical UI
        }
    }

    /** V5.9.348: Meme trader readiness — original TradeHistoryStore logic. */
    private fun renderMemeReadiness() {
            // V5.9.355: Align Meme Live Readiness with RunTracker30D so the
            // numbers match the 30-Day Proof card byte-for-byte. User report:
            // 'the meme coin 30 day is at 26% the livereadiness is drawing
            // wrong data!!!' TradeHistoryStore and RunTracker30D classify
            // scratches vs losses with different thresholds, causing 20% vs
            // 26% drift on the same meme data. RunTracker30D is the
            // source of truth for the proof-run readiness assessment.
            //
            // V5.9.369 attempted to switch this to read from the new
            // RunTracker30D.memeBucket so stock losses wouldn't drag meme
            // WR down. BUT: pre-V5.9.369 trades (the user's 3312 historical
            // trades) were never asset-tagged, so the bucket only had 13
            // trades vs 3312 in the global counter. Result: trade count
            // came from one source (6663) and WR came from the empty
            // bucket (15%) — completely wrong, didn't match 30-Day Proof.
            //
            // V5.9.371 — revert to reading rt.totalTrades / rt.wins /
            // rt.losses directly. This matches 30-Day Proof Run exactly,
            // which is what the user expects. The stock-contamination
            // issue is real but tiny (a few stock trades in 3000+); will
            // be addressed properly when 30-Day Proof Run itself is
            // asset-segregated (so the proof card shows MEME-only too).
            // V5.0.6648: an all-market journal snapshot is not a meme metric.
            // Unknown legacy rows remain UNCLASSIFIED; there is deliberately no
            // global/portfolio fallback for a desk readiness decision.
            val stats = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
                com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME,
            )
            // V5.9.815 — operator screenshot 2026-05-18: Journal shows
            // 21% WR / 100W-355L / 455 decisive + 60 scratch = 515 sells,
            // but Live Readiness MEME card showed 349 trades / 19.1% WR
            // because it was reading from RunTracker30D (started counting
            // late; missing the first ~106 trades that hit the DB before
            // startRun() fired). Per V5.9.809 operator mandate "journal
            // is the source of truth", this tile now reads from
            // TradeHistoryStore.getStatsCached() — the same source the
            // Journal reads from. Numbers will now agree byte-for-byte.
            //
            // V5.9.371b note (now obsolete): the old behaviour pinned this
            // tile to RunTracker30D to match the 30-Day Proof Run card. The
            // 30-Day Proof card still reads RunTracker30D (that's its job),
            // but the Live Readiness tile's purpose is "are we ready to go
            // live?" — that has to use the same lifetime data the Journal
            // reports, otherwise an operator sees one truth in the readiness
            // tile and a different truth in the Journal and can't reconcile.
            val totalTrades = stats.trades
            val meaningfulTrades = stats.decisive
            val winRate = stats.winRate
            val profitFactor = stats.profitFactor
            val accountingAvailable = stats.realizedPnlSol != null
            val totalPnlSol = stats.realizedPnlSol ?: 0.0

            // V5.9.620 — Profitability gates re-baselined to the 5000-trade
            // maturity ladder (V5.9.616 / FDG.LearningPhase). Previously this
            // tab ran on a 500-trade scale and showed "Continuous / READY"
            // while FDG was still in pure bootstrap — the numbers didn't
            // match the brain's actual readiness state.
            val WR_READY      = 50.0     // minimum win rate to go live
            val WR_ALMOST     = 45.0     // almost-there zone
            val PF_READY      = 1.3      // profit factor (gross wins / gross losses)
            val PF_ALMOST     = 1.1
            val TRADES_READY  = 5000     // matches FDG MATURE phase (V5.9.616 ladder)
            val TRADES_ALMOST = 3000     // matches FDG LEARNING→MATURE transition

            val isProfitable   = accountingAvailable && totalPnlSol > 0.0
            val wrOk           = winRate >= WR_READY
            val pfOk           = profitFactor >= PF_READY
            val tradesOk       = meaningfulTrades >= TRADES_READY

            val isReady      = wrOk && pfOk && tradesOk && isProfitable
            val isAlmostReady = winRate >= WR_ALMOST && profitFactor >= PF_ALMOST && meaningfulTrades >= TRADES_ALMOST

            // V5.9.620 — phase boundaries match FDG ladder exactly:
            //   <1000  Bootstrap       (FDG bootstrap floors active)
            //   <3000  Learning        (FDG learning, EV gating off)
            //   <5000  Mature          (FDG mature, EV gating on)
            //   >=5000 Continuous      (full maturity, trusted)
            val phase = when {
                meaningfulTrades < 1000 -> "Bootstrap"
                meaningfulTrades < 3000 -> "Learning"
                meaningfulTrades < 5000 -> "Mature"
                else                    -> "Continuous"
            }

            // V5.9.620 — Readiness score (0-100%) re-weighted for 5000-trade target:
            //   40% from trades (need 5000 decisive — was 500)
            //   35% from win rate (need 50%)
            //   25% from profit factor (need 1.3)
            val tradesScore   = minOf(meaningfulTrades.toDouble() / TRADES_READY.toDouble(), 1.0) * 40.0
            val winRateScore  = minOf(winRate / WR_READY, 1.0) * 35.0
            val pfScore       = minOf(profitFactor / PF_READY, 1.0) * 25.0
            val readinessScore = (tradesScore + winRateScore + pfScore).toInt().coerceIn(0, 100)

            // Win rate colour
            tvReadinessWinRate.text = if (totalTrades > 0) "${winRate.toInt()}%" else "--"
            tvReadinessWinRate.setTextColor(when {
                winRate >= WR_READY  -> green
                winRate >= WR_ALMOST -> amber
                else                 -> red
            })

            tvReadinessTrades.text = totalTrades.toString()
            tvReadinessTrades.setTextColor(when {
                totalTrades >= TRADES_READY  -> green
                totalTrades >= TRADES_ALMOST -> amber
                else                         -> white
            })

            tvReadinessPhase.text = phase
            tvReadinessPhase.setTextColor(when (phase) {
                "Bootstrap"  -> amber
                "Learning"   -> Color.parseColor("#FFD54F")  // V5.9.620 — new mid phase
                "Mature"     -> Color.parseColor("#00BFFF")
                "Continuous" -> green
                else         -> white
            })

            tvReadinessProgress.text = "$readinessScore%"

            // Progress bar
            val params = viewReadinessProgressBar.layoutParams
            val parent = viewReadinessProgressBar.parent as? FrameLayout
            if (parent != null) {
                val maxWidth = parent.width
                if (maxWidth > 0) {
                    params.width = (maxWidth * readinessScore / 100)
                    viewReadinessProgressBar.layoutParams = params
                }
            }

            // Badge + recommendation
            when {
                isReady -> {
                    tvLiveReadinessBadge.text = "READY"
                    tvLiveReadinessBadge.setTextColor(Color.BLACK)
                    tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_green)
                    tvReadinessRecommendation.text = "READY · Paper edge is profitable. Live switch allowed."
                    tvReadinessRecommendation.setTextColor(green)
                }
                isAlmostReady -> {
                    tvLiveReadinessBadge.text = "ALMOST"
                    tvLiveReadinessBadge.setTextColor(Color.BLACK)
                    tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_yellow)
                    val needed = mutableListOf<String>()
                    if (meaningfulTrades < TRADES_READY)  needed.add("${TRADES_READY - meaningfulTrades} more trades")
                    if (winRate < WR_READY)               needed.add("${String.format("%.1f", WR_READY - winRate)}% more WR (need $WR_READY%)")
                    if (profitFactor < PF_READY)          needed.add("PF ${String.format("%.2f", profitFactor)} → need $PF_READY")
                    if (!accountingAvailable)             needed.add("ACCOUNT UNAVAILABLE")
                    else if (!isProfitable)               needed.add("positive total PnL")
                    tvReadinessRecommendation.text = "ALMOST READY · Need: ${needed.joinToString(" · ")}"
                    tvReadinessRecommendation.setTextColor(amber)
                }
                else -> {
                    tvLiveReadinessBadge.text = "NOT READY"
                    tvLiveReadinessBadge.setTextColor(AateUi.TEXT)
                    tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_red)
                    val needed = mutableListOf<String>()
                    if (meaningfulTrades < TRADES_READY)  needed.add("${TRADES_READY - meaningfulTrades} more trades")
                    if (winRate < WR_READY)               needed.add("WR ${winRate.toInt()}% → need $WR_READY%")
                    if (profitFactor < PF_READY)          needed.add("PF ${String.format("%.2f", profitFactor)} → need $PF_READY")
                    if (!accountingAvailable)             needed.add("ACCOUNT UNAVAILABLE")
                    else if (!isProfitable)               needed.add("positive total PnL")
                    tvReadinessRecommendation.text = "NOT READY · ${needed.joinToString(" · ")}"
                    tvReadinessRecommendation.setTextColor(red)
                }
            }
    }

    /** V5.9.348: Crypto Alts trader readiness — uses CryptoAltTrader.getStats(). */
    private fun renderAltsReadiness() {
        val traderMeta = try { com.lifecyclebot.perps.CryptoAltTrader.getStats() } catch (_: Exception) { emptyMap<String, Any>() }
        val stats = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
            com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.CRYPTO,
        )
        val totalTrades    = stats.trades
        val wins           = stats.wins
        val losses         = stats.losses
        val winRate        = stats.winRate
        val accountingAvailable = stats.realizedPnlSol != null
        val totalPnlSol    = stats.realizedPnlSol ?: 0.0
        val phase          = (traderMeta["learningPhase"] as? String) ?: "BOOTSTRAP"
        val layerPolicy    = (traderMeta["layerPolicy"] as? String) ?: "41+ MEME+CRYPTO layers"
        val sizePolicy     = (traderMeta["sizePolicy"] as? String) ?: "MEME_PARITY sizing"

        // Alts readiness thresholds (mirrors CryptoAltTrader.isLiveReady)
        val WR_READY      = 52.0
        val WR_ALMOST     = 48.0
        val TRADES_READY  = 5000
        val TRADES_ALMOST = 1500

        // V5.9.387 — progress now counts every alt trade (was wins+losses only,
        // which caused the gate to never move because scratches dominated and
        // user saw 0/5000 forever even after 40 alt trades had fired).
        val gatingTrades = totalTrades

        val isProfitable   = accountingAvailable && totalPnlSol > 0.0
        val isReady        = gatingTrades >= TRADES_READY && winRate >= WR_READY && isProfitable
        val isAlmostReady  = gatingTrades >= TRADES_ALMOST && winRate >= WR_ALMOST

        val tradesScore  = minOf(gatingTrades.toDouble() / TRADES_READY.toDouble(), 1.0) * 50.0
        val winRateScore = minOf(winRate / WR_READY, 1.0) * 40.0
        val pnlScore     = if (isProfitable) 10.0 else 0.0
        val readinessScore = (tradesScore + winRateScore + pnlScore).toInt().coerceIn(0, 100)

        tvReadinessWinRate.text = if (totalTrades > 0) "${winRate.toInt()}%" else "--"
        tvReadinessWinRate.setTextColor(when {
            winRate >= WR_READY  -> green
            winRate >= WR_ALMOST -> amber
            else                 -> red
        })

        tvReadinessTrades.text = totalTrades.toString()
        tvReadinessTrades.setTextColor(when {
            totalTrades >= TRADES_READY  -> green
            totalTrades >= TRADES_ALMOST -> amber
            else                         -> white
        })

        tvReadinessPhase.text = phase
        tvReadinessPhase.setTextColor(AateUi.PURPLE)

        tvReadinessProgress.text = "$readinessScore%"
        val params = viewReadinessProgressBar.layoutParams
        val parent = viewReadinessProgressBar.parent as? FrameLayout
        if (parent != null) {
            val maxWidth = parent.width
            if (maxWidth > 0) {
                params.width = (maxWidth * readinessScore / 100)
                viewReadinessProgressBar.layoutParams = params
            }
        }

        when {
            isReady -> {
                tvLiveReadinessBadge.text = "READY"
                tvLiveReadinessBadge.setTextColor(Color.BLACK)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_green)
                tvReadinessRecommendation.text = "READY · Crypto paper edge profitable · $sizePolicy"
                tvReadinessRecommendation.setTextColor(green)
            }
            isAlmostReady -> {
                tvLiveReadinessBadge.text = "ALMOST"
                tvLiveReadinessBadge.setTextColor(Color.BLACK)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_yellow)
                val needed = mutableListOf<String>()
                if (gatingTrades < TRADES_READY) needed.add("${TRADES_READY - gatingTrades} more trades")
                if (winRate < WR_READY)              needed.add("WR ${winRate.toInt()}% → need ${WR_READY.toInt()}%")
                if (!accountingAvailable)            needed.add("ACCOUNT UNAVAILABLE")
                else if (!isProfitable)              needed.add("positive PnL")
                tvReadinessRecommendation.text = "ALMOST READY · Need: ${needed.joinToString(" · ")} · $layerPolicy"
                tvReadinessRecommendation.setTextColor(amber)
            }
            else -> {
                tvLiveReadinessBadge.text = "NOT READY"
                tvLiveReadinessBadge.setTextColor(AateUi.TEXT)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_red)
                val needed = mutableListOf<String>()
                if (gatingTrades < TRADES_READY) needed.add("${TRADES_READY - gatingTrades} more trades")
                if (winRate < WR_READY)              needed.add("WR ${winRate.toInt()}% → need ${WR_READY.toInt()}%")
                if (!accountingAvailable)            needed.add("ACCOUNT UNAVAILABLE")
                else if (!isProfitable)              needed.add("positive PnL")
                tvReadinessRecommendation.text = "LEARNING · ${needed.joinToString(" · ")} · $layerPolicy"
                tvReadinessRecommendation.setTextColor(red)
            }
        }
    }

    /**
     * V5.9.387 — PERPS tab now renders the **unified AATE markets**
     * readiness: a single card that sums Perps + CryptoAlts + TokenizedStocks
     * + Forex + Metals + Commodities into one readiness score. User asked
     * for the PERPS tab to represent the entire AATE-markets trader data
     * combined, instead of only Jupiter Perps (which was always 0 because
     * nearly every live trade is Alts/Stocks/Metals rather than raw Perps).
     */
    private fun renderPerpsReadiness() {
        data class BucketStats(
            val emoji: String,
            val shortLabel: String,
            val trades: Int,
            val wins: Int,
            val pnlSol: Double,
            val winRate: Double,
        )

        val buckets = mutableListOf<BucketStats>()

        // V5.9.444 — Alts REMOVED from Markets aggregation. CRYPTO tab owns
        // alts stats entirely (see renderAltsReadiness). Markets tab now
        // reflects Perps + Stocks + Forex + Metals + Commodities only, so
        // the two tabs stop showing byte-identical numbers when alts is the
        // only bucket with activity.

        // Perps (Jupiter Perps proper)
        try {
            val t = com.lifecyclebot.perps.PerpsTraderAI.getLifetimeTrades()
            val w = com.lifecyclebot.perps.PerpsTraderAI.getLifetimeWins()
            val l = com.lifecyclebot.perps.PerpsTraderAI.getLifetimeLosses()
            val pnl = com.lifecyclebot.perps.PerpsTraderAI.getLifetimePnlSol()
            val wl = w + l
            buckets += BucketStats(
                emoji = "SIGNAL", shortLabel = "P",
                trades = t, wins = w, pnlSol = pnl,
                winRate = if (wl > 0) w.toDouble() / wl * 100.0 else 0.0,
            )
        } catch (_: Exception) {}

        // Tokenized Stocks
        try {
            buckets += BucketStats(
                emoji = "MARKET", shortLabel = "S",
                trades = com.lifecyclebot.perps.TokenizedStockTrader.getTotalTrades(),
                wins = com.lifecyclebot.perps.TokenizedStockTrader.getWinningTrades(),
                pnlSol = com.lifecyclebot.perps.TokenizedStockTrader.getTotalPnlSol(),
                winRate = com.lifecyclebot.perps.TokenizedStockTrader.getWinRate(),
            )
        } catch (_: Exception) {}

        // Forex
        try {
            buckets += BucketStats(
                emoji = "FOREX", shortLabel = "FX",
                trades = com.lifecyclebot.perps.ForexTrader.getTotalTrades(),
                wins = com.lifecyclebot.perps.ForexTrader.getWinningTrades(),
                pnlSol = com.lifecyclebot.perps.ForexTrader.getTotalPnlSol(),
                winRate = com.lifecyclebot.perps.ForexTrader.getWinRate(),
            )
        } catch (_: Exception) {}

        // Metals
        try {
            buckets += BucketStats(
                emoji = "METAL", shortLabel = "MT",
                trades = com.lifecyclebot.perps.MetalsTrader.getTotalTrades(),
                wins = com.lifecyclebot.perps.MetalsTrader.getWinningTrades(),
                pnlSol = com.lifecyclebot.perps.MetalsTrader.getTotalPnlSol(),
                winRate = com.lifecyclebot.perps.MetalsTrader.getWinRate(),
            )
        } catch (_: Exception) {}

        // Commodities
        try {
            buckets += BucketStats(
                emoji = "COMMODITY", shortLabel = "CD",
                trades = com.lifecyclebot.perps.CommoditiesTrader.getTotalTrades(),
                wins = com.lifecyclebot.perps.CommoditiesTrader.getWinningTrades(),
                pnlSol = com.lifecyclebot.perps.CommoditiesTrader.getTotalPnlSol(),
                winRate = com.lifecyclebot.perps.CommoditiesTrader.getWinRate(),
            )
        } catch (_: Exception) {}

        // Markets readiness explicitly combines only its child desks. It must
        // not consume the global journal, MEME, or Crypto books.
        val totalTrades = buckets.sumOf { it.trades }
        val totalWins   = buckets.sumOf { it.wins }
        val totalPnlSol = buckets.sumOf { it.pnlSol }

        val wrActive = buckets.filter { it.trades > 0 }
        val unifiedWinRate = if (wrActive.isNotEmpty()) {
            val totalW = wrActive.sumOf { it.trades.toDouble() * it.winRate }
            val totalT = wrActive.sumOf { it.trades.toDouble() }
            if (totalT > 0) totalW / totalT else 0.0
        } else 0.0

        // Unified thresholds (same shape as ALTS so the bar behaviour is
        // predictable across tabs).
        val WR_READY      = 52.0
        val WR_ALMOST     = 48.0
        val TRADES_READY  = 5000
        val TRADES_ALMOST = 1500

        val isProfitable  = totalPnlSol > 0.0
        val isReady       = totalTrades >= TRADES_READY && unifiedWinRate >= WR_READY && isProfitable
        val isAlmostReady = totalTrades >= TRADES_ALMOST && unifiedWinRate >= WR_ALMOST

        val tradesScore    = minOf(totalTrades.toDouble() / TRADES_READY.toDouble(), 1.0) * 50.0
        val winRateScore   = minOf(unifiedWinRate / WR_READY, 1.0) * 40.0
        val pnlScore       = if (isProfitable) 10.0 else 0.0
        val readinessScore = (tradesScore + winRateScore + pnlScore).toInt().coerceIn(0, 100)

        tvReadinessWinRate.text = if (totalTrades > 0) "${unifiedWinRate.toInt()}%" else "--"
        tvReadinessWinRate.setTextColor(when {
            unifiedWinRate >= WR_READY  -> green
            unifiedWinRate >= WR_ALMOST -> amber
            else                        -> red
        })

        tvReadinessTrades.text = totalTrades.toString()
        tvReadinessTrades.setTextColor(when {
            totalTrades >= TRADES_READY  -> green
            totalTrades >= TRADES_ALMOST -> amber
            else                         -> white
        })

        // Phase label reflects combined progress for the unified view.
        val phaseLabel = when {
            totalTrades < 500  -> "BOOTSTRAP"
            totalTrades < 1500 -> "LEARNING"
            totalTrades < 3000 -> "VALIDATING"
            totalTrades < 5000 -> "MATURING"
            unifiedWinRate >= WR_READY -> "READY"
            else               -> "MATURING"
        }
        tvReadinessPhase.text = phaseLabel
        tvReadinessPhase.setTextColor(AateUi.PURPLE)

        tvReadinessProgress.text = "$readinessScore%"
        val params = viewReadinessProgressBar.layoutParams
        val parent = viewReadinessProgressBar.parent as? FrameLayout
        if (parent != null) {
            val maxWidth = parent.width
            if (maxWidth > 0) {
                params.width = (maxWidth * readinessScore / 100)
                viewReadinessProgressBar.layoutParams = params
            }
        }

        // Per-bucket breakdown shown under the recommendation: A 54t/9% · P 0t/-- · …
        val breakdown = buckets.joinToString(" · ") { b ->
            val wr = if (b.trades > 0) "${b.winRate.toInt()}%" else "--"
            "${b.shortLabel} ${b.trades}t/$wr"
        }

        when {
            isReady -> {
                tvLiveReadinessBadge.text = "READY"
                tvLiveReadinessBadge.setTextColor(Color.BLACK)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_green)
                tvReadinessRecommendation.text = "READY · AATE markets paper edge is profitable.\n$breakdown"
                tvReadinessRecommendation.setTextColor(green)
            }
            isAlmostReady -> {
                tvLiveReadinessBadge.text = "ALMOST"
                tvLiveReadinessBadge.setTextColor(Color.BLACK)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_yellow)
                val needed = mutableListOf<String>()
                if (totalTrades < TRADES_READY)    needed.add("${TRADES_READY - totalTrades} more trades")
                if (unifiedWinRate < WR_READY)     needed.add("WR ${unifiedWinRate.toInt()}% → need ${WR_READY.toInt()}%")
                if (!isProfitable)                 needed.add("positive PnL")
                tvReadinessRecommendation.text = "ALMOST READY · ${needed.joinToString(" · ")}\n$breakdown"
                tvReadinessRecommendation.setTextColor(amber)
            }
            else -> {
                tvLiveReadinessBadge.text = "NOT READY"
                tvLiveReadinessBadge.setTextColor(AateUi.TEXT)
                tvLiveReadinessBadge.setCachedBackground(R.drawable.pill_bg_red)
                val needed = mutableListOf<String>()
                if (totalTrades < TRADES_READY)    needed.add("${TRADES_READY - totalTrades} more trades")
                if (unifiedWinRate < WR_READY)     needed.add("WR ${unifiedWinRate.toInt()}% → need ${WR_READY.toInt()}%")
                if (!isProfitable)                 needed.add("positive PnL")
                tvReadinessRecommendation.text = "LEARNING · ${needed.joinToString(" · ")}\n$breakdown"
                tvReadinessRecommendation.setTextColor(red)
            }
        }
    }

    /** V5.9.348: Switch active readiness tab & refresh both readiness + 30-day cards. */
    private fun selectReadinessTab(tab: String) {
        if (currentReadinessTab == tab) return
        currentReadinessTab = tab
        applyTabStyles()
        try { updateLiveReadiness() } catch (_: Exception) { }
        try { update30DayRunStats()  } catch (_: Exception) { }
        try { performHaptic() } catch (_: Exception) { }
    }

    /** V5.9.348: Highlight the selected trader tab pill. */
    private fun applyTabStyles() {
        val tabs = listOf(
            "MEME"  to tabTraderMeme,
            "ALTS"  to tabTraderAlts,
            "PERPS" to tabTraderPerps,
        )
        tabs.forEach { (key, tv) ->
            val t = tv ?: return@forEach
            if (key == currentReadinessTab) {
                t.setBackgroundResource(R.drawable.aate_tab_active_bg)
                t.setTextColor(Color.parseColor("#EFFFF9"))
                t.setTypeface(null, android.graphics.Typeface.BOLD)
            } else {
                t.setBackgroundResource(R.drawable.aate_tab_inactive_bg)
                t.setTextColor(AateUi.TEXT_SECONDARY)
                t.setTypeface(null, android.graphics.Typeface.NORMAL)
            }
        }
    }

    /** V5.9.348: Combined summary line across Meme + Alts + Perps. */
    private fun updateTradersSummary() {
        try {
            val tv = tvTradersSummary ?: return
            // V5.9.1425 — ANR FIX: this method read the ENTIRE trade journal on the
            // MAIN thread. getCanonicalTotals() calls getAssetBreakdown(), which
            // iterates every journal row under lock — and the per-asset line calls
            // getAssetBreakdown() AGAIN, so the full journal (hundreds–thousands of
            // rows) was scanned TWICE per render on Main. Snapshot blockers:
            // TradeHistoryStore.getAssetBreakdown / normalizeTradeModeName on the UI
            // thread. FIX: compute everything on the shared bg executor, then post
            // only the finished string + color to the TextView on Main. Structural
            // source fix, no throttle (operator doctrine). Reuses pipelineTileBgExecutor.
            pipelineTileBgExecutor.execute {
              try {
                computeAndPostTradersSummary(tv)
              } catch (_: Throwable) { /* never crash the render thread */ }
            }
        } catch (_: Exception) { }
    }

    /** V5.9.1425 — heavy journal aggregation, runs OFF the main thread. */
    private fun computeAndPostTradersSummary(tv: android.widget.TextView) {
        try {
            val books = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648
            val mode = if (getSharedPreferences("bot_config", MODE_PRIVATE).getBoolean("paper_mode", true)) "paper" else "live"
            val memeStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME, mode)
            val altsStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.CRYPTO, mode)
            val perpsStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.PERPS, mode)
            val stockStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.STOCKS, mode)
            val forexStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.FOREX, mode)
            val metalStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.METALS, mode)
            val commodityStats = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.COMMODITIES, mode)
            val portfolio = books.accountSnapshot(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.PORTFOLIO, mode)

            // V5.9.1354 — CANONICAL TOTALS from the journal (single source of truth).
            // Was summing memeTrades+altsTrades+perpsTrades from THREE independent
            // per-trader counters that drift from the journal (worker timeouts,
            // async drops) and survive a reset — root cause of "All Traders 82"
            // disagreeing with "24h Trades 94". Now derived from journal rows so
            // the scoreboard can never diverge or carry stale post-reset counts.
            // Per-trader vars above are kept ONLY as a fallback if the journal
            // read throws (defensive); canonical path is authoritative.
            // V5.0.6084 — ALL TRADERS footer mirrors Trade Journal raw cache too.
            // The Journal tab is what the operator uses to audit actual persisted rows;
            // this footer must not silently switch to StrategyTruth-clean rows and print
            // a different trade count / WR / PnL from the Journal screen above it.
            val totalTrades = portfolio.trades
            val totalWins   = portfolio.wins
            val totalLoss   = portfolio.losses
            val totalDecisive = totalWins + totalLoss
            val blendedWR = portfolio.winRate
            val totalPnl  = portfolio.realizedPnlSol

            val wrLabel = if (totalDecisive > 0) "${blendedWR.toInt()}% WR" else "--% WR"
            val pnlSign = if ((totalPnl ?: 0.0) >= 0) "+" else ""
            // V5.9.370 — per-asset breakdown line. Pulls from the V5.9.369
            // RunTracker30D.AssetBucket so MEME/ALT/PERP/STOCK/FOREX/METAL/COMMOD
            // each show their own clean WR and trade count.
            // V5.9.1354 — per-asset line from the SAME canonical journal breakdown
            // as the total above, so the breakdown always sums to the headline
            // count (was RunTracker30D buckets, a separate counter that drifts).
            fun fmt(label: String, s: com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Snapshot): String =
                if (s.trades == 0) "$label —" else "$label ${s.trades}t/${s.winRate.toInt()}%"
            val perAssetLine = listOf(
                fmt("M", memeStats), fmt("C", altsStats), fmt("P", perpsStats),
                fmt("S", stockStats), fmt("FX", forexStats), fmt("MT", metalStats), fmt("CD", commodityStats),
            ).joinToString(" · ")
            val finalText = if (perAssetLine.isNotEmpty()) {
                "PORTFOLIO · $totalTrades trades · $wrLabel · ${if (totalPnl == null) "ACCOUNT UNAVAILABLE" else "$pnlSign${String.format("%.4f", totalPnl)} SOL"}\n$perAssetLine"
            } else {
                "PORTFOLIO · $totalTrades trades · $wrLabel · ${if (totalPnl == null) "ACCOUNT UNAVAILABLE" else "$pnlSign${String.format("%.4f", totalPnl)} SOL"}"
            }
            val finalColor = when {
                blendedWR >= 50.0 -> green
                blendedWR >= 45.0 -> amber
                totalDecisive == 0 -> AateUi.TEXT_SECONDARY
                else              -> red
            }
            // Post the finished string + color to the TextView on the MAIN thread.
            pipelineTileHandler.post {
                if (isFinishing || isDestroyed) return@post
                try { tv.text = finalText; tv.setTextColor(finalColor) } catch (_: Throwable) {}
            }
        } catch (_: Exception) { }
    }

    private fun renderTrades(trades: List<Trade>) {
        // V5.9.709 — skip if trade list unchanged
        val rtHash = (trades.size.toString() + trades.lastOrNull()?.let { it.mint + it.side } ?: "").hashCode()
        val nowTrades = System.currentTimeMillis()
        if (rtHash == lastTradesRenderHash || (nowTrades - lastTradesRenderMs < 12_000L && lastTradesRenderMs > 0L)) return
        lastTradesRenderHash = rtHash
        lastTradesRenderMs = nowTrades
        llTradeList.removeAllViews()
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        val tradeTextSp = resources.getDimension(R.dimen.trade_row_text) / resources.displayMetrics.scaledDensity
        val tradeSubSp  = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity

        trades.reversed().take(3).forEach { t ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 10, 0, 10)
            }

            // Side dot + label
            val sideView = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = 12 }
            }
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(8, 8).also {
                    it.topMargin = 4
                    it.bottomMargin = 4
                }
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    if (t.side == "BUY") R.drawable.dot_green else R.drawable.dot_red
                )
            }
            sideView.addView(dot)
            row.addView(sideView)

            // Info
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val sideLabel = TextView(this).apply {
                val modeEmoji = t.tradingModeEmoji.ifEmpty { "MARKET" }
                text      = "$modeEmoji ${t.side}  ${t.reason.ifBlank { t.mode }}"
                textSize  = tradeTextSp
                setTextColor(if (t.side == "BUY") green else if (t.pnlSol > 0) green else red)
                typeface  = android.graphics.Typeface.DEFAULT_BOLD
            }
            val timeLabel = TextView(this).apply {
                text      = sdf.format(Date(t.ts))
                textSize  = tradeSubSp
                setTextColor(muted)
                typeface  = android.graphics.Typeface.MONOSPACE
            }
            info.addView(sideLabel)
            info.addView(timeLabel)
            row.addView(info)

            // Amount + P&L
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity     = android.view.Gravity.END
            }
            val amtLabel = TextView(this).apply {
                text      = "%.4f◎".format(t.sol)
                textSize  = tradeTextSp
                setTextColor(white)
                typeface  = android.graphics.Typeface.MONOSPACE
                gravity   = android.view.Gravity.END
            }
            right.addView(amtLabel)
            if (t.side == "SELL" && t.pnlSol != 0.0) {
                val pnlLabel = TextView(this).apply {
                    text      = "%+.4f◎  %+.1f%%".format(t.pnlSol, t.pnlPct)
                    textSize  = tradeSubSp
                    setTextColor(if (t.pnlSol > 0) green else red)
                    typeface  = android.graphics.Typeface.MONOSPACE
                    gravity   = android.view.Gravity.END
                }
                right.addView(pnlLabel)
            }
            row.addView(right)

            // Divider
            val divider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1
                ).also { it.topMargin = 10 }
                setBackgroundColor(AateUi.SURFACE_3)
            }

            llTradeList.addView(row)
            llTradeList.addView(divider)
        }
    }

    // ── watchlist ─────────────────────────────────────────────────────

    // ── Decision log ─────────────────────────────────────────────────

    /**
     * V5.9.317: Manual BUY click handler. Prompts user for SOL amount, confirms,
     * routes to BotService.manualBuy which handles paper vs live correctly
     * end-to-end (paperBuy / Jupiter swap pipeline + security guards + fee split).
     */
    private fun onManualBuyClicked() {
        val mint = etActiveToken.text.toString().trim()
        if (mint.isBlank()) {
            Toast.makeText(this, "No active token selected", Toast.LENGTH_SHORT).show()
            return
        }
        val service = com.lifecyclebot.engine.BotService.instance
        if (service == null) {
            Toast.makeText(this, "Bot service not running — start the bot first", Toast.LENGTH_SHORT).show()
            return
        }
        val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
        if (ts == null) {
            Toast.makeText(this, "Token not in watchlist", Toast.LENGTH_SHORT).show()
            return
        }
        if (ts.position.isOpen) {
            Toast.makeText(this, "Position already open — use SELL", Toast.LENGTH_SHORT).show()
            return
        }

        val cfg = com.lifecyclebot.data.ConfigStore.load(this)
        val isPaper = cfg.paperMode
        val modeLabel = if (isPaper) "PAPER" else "LIVE"

        val pad = (16 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "SOL amount (e.g. 0.05)"
            setText("0.05")
            setPadding(pad, pad, pad, pad)
        }

        android.app.AlertDialog.Builder(this)
            .setTitle("Manual BUY — ${ts.symbol}  [$modeLabel]")
            .setMessage("Enter SOL amount to buy.\n\nMode: ${if (isPaper) "Paper trading" else "LIVE — uses real wallet SOL"}")
            .setView(input)
            .setPositiveButton("BUY") { _, _ ->
                val amt = input.text.toString().toDoubleOrNull()
                if (amt == null || amt <= 0.0) {
                    Toast.makeText(this, "Invalid amount", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                // V5.9.495m — ANR FIX: manualBuy now does wallet RPC + 1.5s
                // Thread.sleep in liveBuy (V5.9.495l). Calling on UI thread
                // freezes the app for 3-5+s and triggers Android's "wait/close"
                // dialog. Run on background thread, post toast back to UI.
                Toast.makeText(this, "⏳ BUY submitting…", Toast.LENGTH_SHORT).show()
                Thread {
                    val (ok, msg) = try {
                        service.manualBuy(mint, amt)
                    } catch (e: Exception) {
                        false to "Error: ${e.message ?: e.javaClass.simpleName}"
                    }
                    runOnUiThread {
                        Toast.makeText(this, (if (ok) "OK " else "FAIL ") + msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * V5.9.317: Manual SELL click handler. Confirms with current PnL preview,
     * routes to BotService.manualSell which handles paper vs live correctly.
     */
    private fun onManualSellClicked() {
        val mint = etActiveToken.text.toString().trim()
        if (mint.isBlank()) {
            Toast.makeText(this, "No active token selected", Toast.LENGTH_SHORT).show()
            return
        }
        val service = com.lifecyclebot.engine.BotService.instance
        if (service == null) {
            Toast.makeText(this, "Bot service not running — start the bot first", Toast.LENGTH_SHORT).show()
            return
        }
        val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
        if (ts == null) {
            Toast.makeText(this, "Token not in watchlist", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ts.position.isOpen) {
            Toast.makeText(this, "No open position to sell", Toast.LENGTH_SHORT).show()
            return
        }

        val pos = ts.position
        val currentPrice = mainUiCurrentPrice(mint, ts.lastPrice)
        val pnlVerdict = try { com.lifecyclebot.engine.OpenPnlSanity.inspect(ts, "MainActivity.manualSell/${ts.symbol}/${ts.mint.take(8)}", emit = true) } catch (_: Throwable) { com.lifecyclebot.engine.OpenPnlSanity.Verdict(false, reason = "INSPECT_THROW") }
        val basisTrusted = pnlVerdict.ok && currentPrice != null && pos.entryPrice > 0.0
        val pnlPct = if (basisTrusted) pnlVerdict.pnlPct else 0.0
        val pnlSol = if (basisTrusted) pos.costSol * pnlPct / 100.0 else 0.0
        val nowTxt = if (currentPrice != null && currentPrice > 0.0) currentPrice.fmtPrice() else "pricing wait"
        val entryTxt = if (pos.entryPrice > 0.0) pos.entryPrice.fmtPrice() else "pricing wait"
        val pnlTxt = if (basisTrusted) "%+.2f%%  (${"%+.4f".format(pnlSol)} SOL)" else "BASIS UNTRUSTED (${pnlVerdict.reason.ifBlank { "entry/current price proof missing" }})"

        val cfg = com.lifecyclebot.data.ConfigStore.load(this)
        val modeLabel = if (cfg.paperMode) "PAPER" else "LIVE"

        android.app.AlertDialog.Builder(this)
            .setTitle("Manual SELL — ${ts.symbol}  [$modeLabel]")
            .setMessage(
                "Close position now?\n\n" +
                "Qty: ${"%.4f".format(pos.qtyToken)}\n" +
                "Entry: $entryTxt\n" +
                "Now:   $nowTxt\n" +
                "PnL:   $pnlTxt"
            )
            .setPositiveButton("SELL") { _, _ ->
                // V5.9.495m — ANR FIX: manualSell now triggers wallet RPC
                // (quantityToTokenUnits → getTokenAccountsWithDecimals) on
                // every call. Run off the UI thread to avoid Android's
                // "wait/close" dialog when RPC is slow.
                Toast.makeText(this, "⏳ SELL submitting…", Toast.LENGTH_SHORT).show()
                Thread {
                    val (ok, msg) = try {
                        service.manualSell(mint, expectedPositionId8521 = pos.positionId,
                            expectedPaper8521 = pos.isPaperPosition)
                    } catch (e: Exception) {
                        false to "Error: ${e.message ?: e.javaClass.simpleName}"
                    }
                    runOnUiThread {
                        Toast.makeText(this, (if (ok) "OK " else "FAIL ") + msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** V5.0.8119 — newest [n] tokens in one pass; sorting all ~5k watch rows on the UI thread was an ANR (1.3s). */
    private fun newestTokens8119(tokens: Sequence<TokenState>, n: Int): List<TokenState> {
        val heap = java.util.PriorityQueue<Pair<Long, TokenState>>(n + 1, compareBy { it.first })
        for (t in tokens) {
            heap.add(maxOf(t.lastPriceUpdate, t.addedToWatchlistAt) to t)
            if (heap.size > n) heap.poll()
        }
        return heap.sortedByDescending { it.first }.map { it.second }
    }

    private fun updateGlobalDecisionLog(state: UiState) {
        // V5.9.1172 — if no token is selected yet, show bot-wide activity
        // instead of the misleading static "Waiting for first evaluation…".
        val latest = try {
            runtimeUiTokensForDecisionLog(state)
                .asSequence()
                .filter { it.lastPrice > 0.0 || it.entryScore > 0.0 || it.exitScore > 0.0 || it.signal != "WAIT" }
                .let { newestTokens8119(it, 8) }
        } catch (_: Throwable) { emptyList() }
        val runtimeActiveForLog = try { com.lifecyclebot.engine.BotService.isRuntimeActive() } catch (_: Throwable) { false }
        val tokenCountForLog = if (runtimeActiveForLog || state.running) maxOf(state.tokens.size, liveRuntimeTokenCountForUi()) else state.tokens.size
        // V5.0.7285 — the narrative is the body in both states; the score table
        // is a four-row preface, not a replacement. The hash carries the newest
        // narrative line so a new decision repaints while the table stands still.
        val narrative7285 = decisionNarrative7285(state, DECISION_NARRATIVE_LINES_7285)
        val tableRows7285 = latest.take(4)
        val hash = ((state.running || runtimeActiveForLog).toString() + tokenCountForLog +
            tableRows7285.joinToString { it.mint + it.signal + it.entryScore.toInt() } +
            narrative7285.size + narrative7285.firstOrNull().orEmpty()).hashCode()
        if (hash == lastDecisionLogHash) return
        lastDecisionLogHash = hash
        cardLogScores.visibility = android.view.View.GONE
        val header = if (state.running || runtimeActiveForLog) {
            "BOT RUNNING — scanning $tokenCountForLog tokens"
        } else {
            "Bot stopped — no selected token"
        }
        val table7285 = tableRows7285.map { t ->
            val src = t.source.ifBlank { t.lastPriceSource.ifBlank { "watchlist" } }
            val label = if (t.symbol.isBlank()) t.mint.take(6) else t.symbol
            "${label.padEnd(10)} ${t.signal.padEnd(8)} E:${t.entryScore.toInt().toString().padStart(3)} X:${t.exitScore.toInt().toString().padStart(3)} ${src.take(18)}"
        }
        val body = buildList {
            addAll(table7285)
            if (table7285.isNotEmpty() && narrative7285.isNotEmpty()) add(DECISION_NARRATIVE_RULE_7285)
            addAll(narrative7285)
            if (isEmpty()) add("Waiting for first priced evaluation…")
        }.joinToString("\n")
        setDecisionLogTextBounded4280("$header\n$body")
    }

    // V5.0.7285 — the engine's own decision lines (BotService.log → status.logs),
    // newest first. This is what the operator calls the decision log.
    private val DECISION_NARRATIVE_LINES_7285 = 30
    private val DECISION_NARRATIVE_RULE_7285 = "── decisions ──"

    private fun decisionNarrative7285(state: UiState, maxLines: Int): List<String> =
        try { state.logs.takeLast(maxLines).asReversed() } catch (_: Throwable) { emptyList() }

    private fun updateDecisionLog(ts: TokenState, state: UiState) {
        // V5.9.709 — skip the score card if the token's decision content is
        // unchanged. V5.0.7285 — the skip covers the card and the token's score
        // line only; the narrative below is painted regardless.
        val dlHash = (ts.mint + ts.lastV3Score + ts.trades.size + ts.position.isOpen.hashCode()).hashCode()
        val tokenChanged7285 = dlHash != lastDecisionLogHash
        if (tokenChanged7285) {
        lastDecisionLogHash = dlHash
        val meta   = ts.meta
        val signal = ts.signal
        val phase  = ts.phase

        // Show the score breakdown card
        cardLogScores.visibility = android.view.View.VISIBLE
        tvLogToken.text  = ts.symbol.ifBlank { ts.mint.take(8) + "…" }
        tvLogPhase.text  = phase

        tvLogSignal.text = signal
        val (sigBg, sigCol) = when {
            signal == "BUY"                -> R.drawable.chip_green_bg to green
            signal in listOf("SELL","EXIT") -> R.drawable.chip_red_bg  to red
            signal.startsWith("WAIT_")     -> R.drawable.chip_neutral_bg to amber
            else                           -> R.drawable.chip_neutral_bg to muted
        }
        tvLogSignal.background = ContextCompat.getDrawable(this, sigBg)
        tvLogSignal.setTextColor(sigCol)

        tvLogEntry.text  = "ENTRY  ${ts.entryScore.toInt()}"
        tvLogExit.text   = "EXIT   ${ts.exitScore.toInt()}"
        // V5.0.7327 — a 50 with no candles behind it is the strategy's neutral
        // default, not a reading. Show it as unmeasured.
        val known7327 = try { com.lifecyclebot.v3.bridge.V3Adapter.dataKnowledge7327(ts) } catch (_: Throwable) { null }
        tvLogVol.text    = if (known7327?.volume == false) "VOL    —" else "VOL    ${meta.volScore.toInt()}"
        tvLogPress.text  = if (known7327?.buyPressure == false) "BUY%%   —" else "BUY%%   ${meta.pressScore.toInt()}"
        tvLogMom.text    = if (known7327?.momentum == false) "MOM    —" else "MOM    ${meta.momScore.toInt()}"
        // V5.9.992 — mirror to visual bars
        try {
            barLogEntry?.value = ts.entryScore.toInt()
            barLogVol?.value   = meta.volScore.toInt()
            barLogPress?.value = meta.pressScore.toInt()
            barLogMom?.value   = meta.momScore.toInt()
        } catch (_: Throwable) {}
        tvLogEmaFan.text = "EMA FAN  ${meta.emafanAlignment.ifBlank { "—" }}"

        // Active flag pills — shows which v4 signals fired this tick
        val flags = buildList {
            if (meta.exhaustion)           add("EXHAUST")
            if (phase == "breakdown")      add("BREAKDOWN")
            if (phase == "strong_reclaim") add("RECLAIM✓")
            if (phase == "choppy_range")   add("CHOP")
            if (phase == "micro_cap_wait") add("LOW HOLDERS")
            if (ts.exitScore > 70)         add("EXIT HIGH")
            if (ts.entryScore > 70)        add("ENTRY HIGH")
            if (meta.topUpReady)           add("TOP-UP TOP-UP READY")
            if (meta.spikeDetected)        add("SIGNAL SPIKE")
            if (meta.protectMode)          add("LOCK PROTECT")
            try {
                val regime = com.lifecyclebot.engine.BotService.instance?.botBrain?.currentRegime ?: ""
                if (regime.isNotBlank() && regime != "NEUTRAL" && regime != "UNKNOWN") add("brain:$regime")
            } catch (_: Exception) {}
        }
        tvLogFlags.text = flags.joinToString("  ·  ")
        tvLogFlags.visibility = if (flags.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE

        // Reason line — why did the bot pick this signal?
        tvLogReason.text = buildReasonLine(ts, phase, signal)
        try {
            val insight = com.lifecyclebot.engine.BotService.instance?.botBrain?.lastLlmInsight ?: ""
            if (insight.isNotBlank()) tvLogReason.text = "${tvLogReason.text}\nINSIGHT $insight"
        } catch (_: Exception) {}

        // Show SmartSizer tier + multipliers
        // V5.0.7303 — in live the view model's walletSol is not populated, so
        // this card read "wallet=0.0000" beside a 0.1198 SOL live wallet. Show
        // the figure live sizing actually uses (LIVE_WALLET_AUTHORITY_6686).
        // V5.0.7327 — in paper the sizer works from the paper wallet; the live
        // wallet fields are 0 there, so the card read "wallet=0.0000".
        val paperCard7327 = try { vm.ui.value.config.paperMode } catch (_: Throwable) { false }
        val walletSol = if (paperCard7327) {
            try { com.lifecyclebot.engine.BotService.status.paperWalletSol } catch (_: Throwable) { 0.0 }
        } else vm.ui.value.walletSol.takeIf { it > 0.0 }
            ?: try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { 0.0 }
        val tier = when {
            walletSol < 0.5  -> "MICRO"
            walletSol < 2.0  -> "SMALL"
            walletSol < 10.0 -> "MEDIUM"
            walletSol < 50.0 -> "LARGE"
            else             -> "WHALE"
        }
        val pct = when {
            walletSol < 0.5  -> "5%"
            walletSol < 2.0  -> "6%"
            walletSol < 10.0 -> "7%"
            walletSol < 50.0 -> "6%"
            else             -> "5%"
        }
        tvLogReason.text = "${tvLogReason.text}\nSizer: $tier ${pct}×wallet  " +
            "wallet=${walletSol.fmtRef()}◎"

        // Append a timestamped line to the scrolling log
        val time = decisionLogTimeSdf4280.format(java.util.Date())
        val logLine = "$time  ${ts.symbol.padEnd(8)}  ${phase.padEnd(16)}  " +
            "E:${ts.entryScore.toInt().toString().padStart(3)}  " +
            "X:${ts.exitScore.toInt().toString().padStart(3)}  " +
            signal

        logLines.addFirst(logLine)
        // V5.9.1497 — SPEC §1: cap the on-screen decision log to 40 lines. The
        // previous 200-line buffer was rebuilt into one big String on the main
        // thread every update → StaticLayout.generate / LineBreaker was a named
        // ANR blocking site (35s frame gaps). 40 lines is well inside the 30-50
        // spec band and keeps the text-layout cost trivial.
        while (logLines.size > 40) logLines.removeLast()
        }

        // V5.0.7285 — the scrolling log is the engine's narrative with the
        // selected token's latest score lines above it, painted every pass;
        // setDecisionLogTextBounded4280 declines an unchanged text.
        val narrative7285 = decisionNarrative7285(state, DECISION_NARRATIVE_LINES_7285)
        val joined = buildList {
            addAll(logLines.take(8))
            if (isNotEmpty() && narrative7285.isNotEmpty()) add(DECISION_NARRATIVE_RULE_7285)
            addAll(narrative7285)
        }.joinToString("\n")
        setDecisionLogTextBounded4280(joined)
        // Auto-scroll to top (newest entry) when the token's own line changed.
        if (tokenChanged7285 && ::scrollLog.isInitialized) {
            scrollLog.post { scrollLog.smoothScrollTo(0, 0) }
        }
    }

    private fun buildReasonLine(ts: TokenState, phase: String, signal: String): String {
        val meta = ts.meta
        return when {
            signal == "BUY" -> when (phase) {
                "pre_pump"       -> "Pre-pump: early accumulation, buyer dominance confirmed"
                "pumping"        -> "Active pump: volume + pressure aligned"
                "pump_pullback"  -> "Pullback on active pump: dip entry"
                "range"          -> "Range bottom (${meta.posInRange.toInt()}% in range): buying support"
                "strong_reclaim" -> "Strong reclaim: double-bottom + vol expanding on recovery"
                "reclaim_attempt"-> "Reclaim attempt: price above EMA, buyers returning"
                "cooling"        -> "Post-pump cooling: EMA fan healthy, dip entry"
                else             -> "Entry score ${ts.entryScore.toInt()} · ${dataCompletenessLine7327(ts)}"
            }
            signal in listOf("SELL", "EXIT") -> when {
                meta.exhaustion          -> "Volume exhaustion: 3+ declining candles + buy ratio drop"
                phase == "breakdown"     -> "Breakdown: price below range floor"
                phase == "distribution"  -> "Distribution: lower highs forming, smart money exiting"
                ts.exitScore > 80        -> "Exit score ${ts.exitScore.toInt()}: multiple signals converging"
                else                     -> "Exit score ${ts.exitScore.toInt()} crossed threshold"
            }
            signal == "WAIT_CHOP"      -> "Choppy range: flat EMAs, no volume expansion — skipping"
            meta.topUpReady            -> "TOP-UP Top-up conditions met — will add to position"
            signal == "WAIT_HOLDERS"   -> "Micro-cap: holder count below 150 — waiting for distribution"
            signal == "WAIT_BUILDING"  -> "Pre-pump building: vol accelerating, not yet confirmed"
            signal == "WAIT_PULLBACK"  -> "Pumping: waiting for pullback entry"
            signal == "WAIT_CONFIRM"   -> "Reclaim: waiting for volume confirmation"
            signal == "WAIT_COOLING"   -> "Cooling: EMA fan not yet aligned for entry"
            else                       -> "Monitoring — E:${ts.entryScore.toInt()} X:${ts.exitScore.toInt()} · ${dataCompletenessLine7327(ts)}"
        }
    }

    /** V5.0.7327 — which of the measured inputs behind the score are real. */
    private fun dataCompletenessLine7327(ts: TokenState): String = try {
        val k = com.lifecyclebot.v3.bridge.V3Adapter.dataKnowledge7327(ts)
        val missing = buildList {
            if (!k.volume) add("vol")
            if (!k.buyPressure) add("buy%")
            if (!k.momentum) add("mom")
        }
        if (missing.isEmpty()) "data 100%" else "data ${k.completeness}% (no ${missing.joinToString("/")})"
    } catch (_: Throwable) { "data ?" }

    private fun saveScannerSettings() {
        val cfg = vm.ui.value.config
        try {
            val fullScan = try { findViewById<android.widget.Switch>(R.id.switchFullScan)?.isChecked } catch (_: Exception) { null } ?: cfg.fullMarketScanEnabled
            val graduates = try { findViewById<android.widget.CheckBox>(R.id.cbScanGraduates)?.isChecked } catch (_: Exception) { null } ?: cfg.scanPumpGraduates
            val dexTrend  = try { findViewById<android.widget.CheckBox>(R.id.cbScanDexTrending)?.isChecked } catch (_: Exception) { null } ?: cfg.scanDexTrending
            val gainers   = try { findViewById<android.widget.CheckBox>(R.id.cbScanGainers)?.isChecked } catch (_: Exception) { null } ?: cfg.scanDexGainers
            val boosted   = try { findViewById<android.widget.CheckBox>(R.id.cbScanBoosted)?.isChecked } catch (_: Exception) { null } ?: cfg.scanDexBoosted
            val raydium   = try { findViewById<android.widget.CheckBox>(R.id.cbScanRaydium)?.isChecked } catch (_: Exception) { null } ?: cfg.scanRaydiumNew
            val narrative = try { findViewById<android.widget.CheckBox>(R.id.cbScanNarrative)?.isChecked } catch (_: Exception) { null } ?: cfg.narrativeScanEnabled
            val minMc     = try { findViewById<android.widget.EditText>(R.id.etScanMinMc)?.text?.toString()?.toDoubleOrNull() } catch (_: Exception) { null } ?: cfg.scanMinMcapUsd
            val maxMc     = try { findViewById<android.widget.EditText>(R.id.etScanMaxMc)?.text?.toString()?.toDoubleOrNull() } catch (_: Exception) { null } ?: cfg.scanMaxMcapUsd
            val kwText    = try { findViewById<android.widget.EditText>(R.id.etNarrativeKeywords)?.text?.toString() } catch (_: Exception) { null } ?: ""
            val kws       = if (kwText.isNotBlank()) kwText.split(",").map{it.trim()}.filter{it.isNotBlank()} else cfg.narrativeKeywords
            com.lifecyclebot.data.ConfigStore.save(applicationContext,
                cfg.copy(fullMarketScanEnabled=fullScan, scanPumpGraduates=graduates,
                         scanDexTrending=dexTrend, scanDexGainers=gainers,
                         scanDexBoosted=boosted, scanRaydiumNew=raydium,
                         narrativeScanEnabled=narrative, scanMinMcapUsd=minMc,
                         scanMaxMcapUsd=maxMc, narrativeKeywords=kws))
        } catch (_: Exception) {}
    }

    private fun clearDecisionLog() {
        logLines.clear()
        setDecisionLogTextBounded4280("Log cleared")
        cardLogScores.visibility = android.view.View.GONE
    }

    private fun renderWatchlist(state: UiState) {
        // V5.9.709 — skip watchlist re-render if content unchanged
        // V5.9.1474 — no Main-thread map copy; partition/sort consumed from model.
        // V5.9.1345 — ANR FIX: decouple the EXPENSIVE card rebuild from price ticks.
        // The old hash mixed in lastPrice.toInt(), which changes on nearly every tick,
        // so during active trading wlHash differed almost every 12s render →
        // removeAllViews() + full rebuild of up to ~24 cards (each = 8 addViews + 2
        // Coil image loads + 4 String.format) on the MAIN THREAD. That was the
        // dominant buildTokenCard ANR (18.5s frame gap, ANR_HINTS=74).
        //
        // buildTokenCard bakes text at build time (no in-place setTextIfChanged
        // bindings), so a purely structural hash would freeze displayed prices until
        // the token set changed. Compromise: rebuild when the token SET/ORDER changes
        // (structural) OR when price has moved by a COARSE bucket (±~2% via log2 of a
        // scaled price) — so meaningful moves still refresh the cards, but the
        // thousands of sub-percent micro-ticks no longer trigger a full teardown.
        // This cuts rebuild frequency by ~10x while keeping prices visually current.
        // V5.9.1474 — consume the off-thread model. The expensive partition/sort/cap
        // now runs on Dispatchers.Default (precomputeMainRenderModelAsync); this binder
        // only rebuilds views when the model's STRUCTURAL hash changes. No Main-thread
        // sort/partition of the 500-token map happens here anymore.
        val wlModel = cachedWatchlistModel
        val wlHash = wlModel.structuralHash
        if (wlHash == lastWatchlistRenderHash) return
        lastWatchlistRenderHash = wlHash
        llTokenList.removeAllViews()
        llProbationList.removeAllViews()
        llIdleList.removeAllViews()

        val active = state.config.activeToken
        val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

        // ═══════════════════════════════════════════════════════════════════════
        // V5.2: THREE-COLUMN LAYOUT - Probation | Watchlist | Idle
        // ═══════════════════════════════════════════════════════════════════════

        // V5.9.640 — Watchlist means the upstream qualification bench.
        // Fresh protected-intake tokens default to phase="idle" until the first
        // scoring pass touches them, but they are STILL watchlist candidates.
        // Only true non-qualifying/shadow states belong in the side column.
        // V5.9.1474 — partition done off-thread; read capped lists + true totals
        // from the published model. activeTokensSize/idleTokensSize preserve the
        // header full-count semantics without re-iterating the map on Main.
        val activeVisibleModel = wlModel.activeVisible
        val idleVisibleModel = wlModel.idleVisible
        val activeTokensSize = wlModel.activeTotal
        val idleTokensSize = wlModel.idleTotal

        // V5.0.4564 — use the off-main probation snapshot from WatchlistModel.
        // Do not call/sort GlobalTradeRegistry probation rows on Main.
        val probationVisibleModel = wlModel.probationVisible
        val probationEntriesSize = wlModel.probationTotal

        // Determine column visibility and scaling
        val visibleColumns = listOfNotNull(
            if (probationEntriesSize > 0) "probation" else null,
            "watchlist",  // Always show
            if (idleTokensSize > 0) "idle" else null
        )
        val columnCount = visibleColumns.size
        // Scale text/logos based on how many columns are showing AND screen density
        // Also respect user's system font scaling
        val fontScale = resources.configuration.fontScale  // User's text scaling preference (1.0 = normal)
        val densityScale = resources.displayMetrics.density / 2.0f  // Normalize to ~1.0 on mdpi
        val columnScale = when (columnCount) {
            3 -> 0.85f
            2 -> 0.92f
            else -> 1.0f
        }
        // Combine: smaller on more columns, but respect user font preference
        val scaleFactor = columnScale * fontScale.coerceIn(0.85f, 1.3f)

        // ═══════════════════════════════════════════════════════════════════════
        // PROBATION COLUMN (left)
        // ═══════════════════════════════════════════════════════════════════════
        if (probationEntriesSize > 0) {
            tvProbationHeader.visibility = android.view.View.VISIBLE
            llProbationList.visibility = android.view.View.VISIBLE
            tvProbationHeader.text = "Probation ($probationEntriesSize)"
            // V5.0.4564 — already sorted/capped off-thread; bind only. No
            // GlobalTradeRegistry read, sort, or wide probation iteration on Main.
            val maxProbationRows = if (columnCount >= 3) 3 else 4
            val probationVisible = probationVisibleModel.take(maxProbationRows)
            for (entry in probationVisible) {
                val probationCard = buildProbationCard(entry, scaleFactor)
                llProbationList.addView(probationCard)
            }
            if (probationEntriesSize > probationVisible.size) {
                llProbationList.addView(buildListFooter("showing ${probationVisible.size}/$probationEntriesSize probation — slow lane active"))
            }
        } else {
            tvProbationHeader.visibility = android.view.View.GONE
            llProbationList.visibility = android.view.View.GONE
        }

        // ═══════════════════════════════════════════════════════════════════════
        // WATCHLIST COLUMN (center) - Active tokens only
        // ═══════════════════════════════════════════════════════════════════════
        // V5.9.365 — Funnel Stages tile: piggyback on the watchlist header so
        // the user can see exactly where tokens are dying in the pipeline:
        //   RAW (raw scanner hits) → ENQ (enqueued to merge) → MQ (pending in
        //   merge queue) → WL (active watchlist) plus secondary counters
        //   (probation, liq-rejects, saturated, multi-scanner bypasses).
        val funnelLine = try {
            val tele = com.lifecyclebot.engine.MarketsTelemetry.latestThroughput
            val mqSize = com.lifecyclebot.engine.TokenMergeQueue.getPendingCount()
            val probSize = probationEntriesSize
            val bypassCount = com.lifecyclebot.engine.MarketsTelemetry.multiScannerBypasses.get()
            val insiderBuys = com.lifecyclebot.engine.InsiderCopyEngine.totalCopyBuys.get()
            val insiderExits = com.lifecyclebot.engine.InsiderCopyEngine.totalCopyExits.get()
            val insiderSummary = try { com.lifecyclebot.engine.InsiderCopyEngine.getUiSummary() } catch (_: Throwable) { "" }
            val insiderSuffix = if (insiderBuys > 0 || insiderExits > 0 || insiderSummary.contains("signals=", true)) {
                " · SHARK $insiderBuys/$insiderExits ${insiderSummary.take(96)}"
            } else ""
            val diamondOpen = try {
                cachedOpenPositionsModel6078.allSorted.count { t ->
                    t.position.tradingMode.equals("DIAMOND_HANDS", true) || t.position.isLongHold
                }
            } catch (_: Throwable) { 0 }
            val diamondSuffix = " · DIAMOND open=$diamondOpen expand=3x/70% top-capture=on"
            val scannerPulse = if (tele.src > 0 || tele.ok > 0 || tele.err > 0) {
                "SRC ${tele.src}/${tele.ok}/${tele.err} → RAW ${tele.raw} → ENQ ${tele.enq}"
            } else {
                "RAW ${tele.raw} → ENQ ${tele.enq}"
            }
            "$scannerPulse → MQ $mqSize → WL ${activeTokensSize}  ·  Prob $probSize · LIQ-rej ${tele.liqRej} · SAT ${tele.sat}" +
                (if (!tele.alive && tele.ageSec > 90) " · WARNscan stale ${tele.ageSec}s" else "") +
                (if (bypassCount > 0) " · OKBypass $bypassCount" else "") +
                insiderSuffix + diamondSuffix
        } catch (_: Exception) { "" }
        tvWatchlistHeader.text = if (funnelLine.isNotEmpty()) {
            "Watchlist (${activeTokensSize})\n$funnelLine"
        } else {
            "Watchlist (${activeTokensSize})"
        }

        // V5.9.613 — watchlist UI must be lightweight. The scanner can hold
        // hundreds of candidates, but drawing hundreds of nested cards + images
        // every UI tick OOMs low-memory Android heaps. Render the most relevant
        // slice only; the header still shows the true full count.
        // V5.9.672 — caps lowered (24/32/40 → 16/20/24). Each buildTokenCard
        // creates ~10 fresh TextViews which each trigger native AssetManager
        // theme/attribute parsing. Operator dump showed 62% main-thread stall
        // pinned to buildTokenCard. The header still surfaces the full count.
        val maxWatchlistRows = when (columnCount) {
            3 -> 6
            2 -> 8
            else -> 10
        }
        // V5.9.1474 — already sorted off-thread; just apply the column cap (cheap
        // .take on a <=10 list) and bind. No Main-thread sort.
        val activeVisible = activeVisibleModel.take(maxWatchlistRows)
        activeVisible.forEach { ts ->
            val card = buildTokenCard(ts, active, solPrice, scaleFactor, state)
            llTokenList.addView(card)
        }
        if (activeTokensSize > activeVisible.size) {
            llTokenList.addView(buildListFooter("showing ${activeVisible.size}/${activeTokensSize} — scanner still tracking all"))
        }

        // ═══════════════════════════════════════════════════════════════════════
        // IDLE COLUMN (right) - Idle/blocked/dead tokens
        // ═══════════════════════════════════════════════════════════════════════
        if (idleTokensSize > 0) {
            tvIdleHeader.visibility = android.view.View.VISIBLE
            llIdleList.visibility = android.view.View.VISIBLE
            tvIdleHeader.text = "Idle (${idleTokensSize})"

            val maxIdleRows = 4
            // V5.9.1474 — already sorted off-thread; just cap + bind.
            val idleVisible = idleVisibleModel.take(maxIdleRows)
            idleVisible.forEach { ts ->
                val card = buildTokenCard(ts, active, solPrice, scaleFactor, state, isIdle = true)
                llIdleList.addView(card)
            }
            if (idleTokensSize > idleVisible.size) {
                llIdleList.addView(buildListFooter("showing ${idleVisible.size}/${idleTokensSize} idle"))
            }
        } else {
            tvIdleHeader.visibility = android.view.View.GONE
            llIdleList.visibility = android.view.View.GONE
        }
    }

    private fun buildListFooter(textValue: String): android.view.View {
        return TextView(this).apply {
            text = textValue
            textSize = 10f
            setTextColor(muted)
            gravity = android.view.Gravity.CENTER
            setPadding(0, 6, 0, 8)
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }

    /**
     * Build a probation card with scaled text/elements
     */
    private fun buildProbationCard(entry: com.lifecyclebot.engine.GlobalTradeRegistry.ProbationEntry, scale: Float): android.view.View {
        val elapsed = (System.currentTimeMillis() - entry.addedAt) / 1000
        val elapsedStr = when {
            elapsed < 60 -> "${elapsed}s"
            else -> "${elapsed / 60}m"
        }

        val probationCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * scale).toInt(), (8 * scale).toInt(), (8 * scale).toInt(), (8 * scale).toInt())
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.card_bg)
        }

        // Row 1: Logo + Symbol + Timer
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        // V5.9.1228 — no Coil/image load in probation rows. Probation can hold
        // hundreds of slow-lane mints; decoding logos here was a direct ANR source.
        row1.addView(TextView(this).apply {
            text = "⏳"
            textSize = 13f * scale
            setTextColor(0xFFFF9500.toInt())
            layoutParams = LinearLayout.LayoutParams((24 * scale).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.marginEnd = (4 * scale).toInt()
            }
            gravity = android.view.Gravity.CENTER
        })

        row1.addView(TextView(this).apply {
            text = entry.symbol
            textSize = 11f * scale
            setTextColor(0xFFFF9500.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row1.addView(TextView(this).apply {
            text = elapsedStr
            textSize = 9f * scale
            setTextColor(muted)
        })
        probationCard.addView(row1)

        // Row 2: Reason + RC + Conf
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, (3 * scale).toInt(), 0, 0)
        }
        val reasonShort = when {
            entry.isSingleSource -> "1-src"
            entry.isEstimatedLiquidity -> "est-$"
            entry.initialConfidence < 50 -> "low-c"
            else -> "wait"
        }
        row2.addView(TextView(this).apply {
            text = reasonShort
            textSize = 9f * scale
            setTextColor(0xFFFF9500.toInt())
            setPadding(3, 1, 3, 1)
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.badge_bg)
        })
        if (entry.rcScore >= 0) {
            row2.addView(TextView(this).apply {
                text = " RC:${entry.rcScore}"
                textSize = 9f * scale
                setTextColor(if (entry.rcScore >= 30) green else if (entry.rcScore >= 15) 0xFFFFCC00.toInt() else red)
                typeface = android.graphics.Typeface.MONOSPACE
            })
        }
        if (entry.initialConfidence > 0) {
            row2.addView(TextView(this).apply {
                text = " ${entry.initialConfidence}%"
                textSize = 9f * scale
                setTextColor(muted)
            })
        }
        probationCard.addView(row2)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (4 * scale).toInt())
        }
        wrapper.addView(probationCard)
        return wrapper
    }

    /**
     * Build a token card for watchlist or idle column with scaled text/elements
     */
    private fun buildTokenCard(
        ts: com.lifecyclebot.data.TokenState,
        active: String,
        solPrice: Double,
        scale: Float,
        state: UiState,
        isIdle: Boolean = false
    ): android.view.View {
        val refPrice = when {
            ts.position.isOpen -> ts.position.entryPrice
            ts.history.isNotEmpty() -> ts.history.first().priceUsd
            else -> ts.lastPrice
        }
        val pctChange = if (refPrice > 0 && ts.lastPrice > 0 && ts.lastPrice != refPrice) {
            ((ts.lastPrice - refPrice) / refPrice) * 100.0
        } else 0.0
        val changeCol = if (pctChange >= 0) green else red

        val registryEntry = com.lifecyclebot.engine.GlobalTradeRegistry.getEntry(ts.mint)
        val scannerSource = registryEntry?.addedBy ?: ts.source.ifBlank { "UNKNOWN" }
        val rcScore = ts.safety.rugcheckScore.takeIf { it >= 0 }
        val rcColor = when {
            rcScore == null -> muted
            rcScore <= 10 -> red
            rcScore <= 20 -> 0xFFFF9500.toInt()
            rcScore <= 40 -> 0xFFFFCC00.toInt()
            else -> green
        }
        val v3Score = ts.lastV3Score
        val v3Conf = ts.lastV3Confidence
        val buyPct = ts.lastBuyPressurePct.takeIf { it != 50.0 && it > 0 }
        val entryScr = ts.entryScore.takeIf { it > 0 }

        fun compactUsd(v: Double): String = when {
            v >= 1_000_000 -> "$%.1fM".format(v / 1_000_000.0)
            v >= 1_000 -> "$%.0fK".format(v / 1_000.0)
            v > 0 -> "$%.0f".format(v)
            else -> "—"
        }
        val sourceShort = when {
            scannerSource.contains("PUMP", true) -> "PF"
            scannerSource.contains("RAYDIUM", true) -> "RD"
            scannerSource.contains("DEX", true) -> "DX"
            scannerSource.contains("TREND", true) -> "TR"
            scannerSource.contains("BOOST", true) -> "BS"
            scannerSource.contains("VOLUME", true) -> "VL"
            else -> scannerSource.take(2).uppercase()
        }
        val phaseShort = when (ts.phase.lowercase()) {
            "early_pump" -> "EARLY"
            "accumulation" -> "ACC"
            "distribution" -> "DIST"
            else -> ts.phase.uppercase().take(6).ifBlank { "SCAN" }
        }
        val phaseColor = when (ts.phase.lowercase()) {
            "early_pump", "pump", "breakout" -> green
            "accumulation", "healthy" -> 0xFF00DDFF.toInt()
            "distribution", "decline" -> red
            "idle", "blocked", "dead" -> muted
            else -> white
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * scale).toInt(), (6 * scale).toInt(), (8 * scale).toInt(), (6 * scale).toInt())
            isClickable = true
            isFocusable = true
            background = when {
                ts.mint == active -> ContextCompat.getDrawable(this@MainActivity, R.drawable.card_selected_bg)
                isIdle -> ContextCompat.getDrawable(this@MainActivity, R.drawable.card_bg)?.mutate()?.also { it.alpha = 120 }
                else -> ContextCompat.getDrawable(this@MainActivity, R.drawable.card_bg)
            }
            setOnClickListener {
                // V5.0.9030 — on top of the stored config, not the config this card was drawn with (it wrote that copy's keys back)
                vm.saveConfig(ConfigStore.load(this@MainActivity).copy(activeToken = ts.mint), allowRestart = false)
                etActiveToken.setText(ts.mint)
                settingsPopulated = false
            }
        }

        val baseTextSize = resources.getDimension(R.dimen.token_name_size) / resources.displayMetrics.scaledDensity
        val smallTextSize = resources.getDimension(R.dimen.trade_sub_text) / resources.displayMetrics.scaledDensity

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        row1.addView(TextView(this).apply {
            text = ts.symbol.ifBlank { ts.mint.take(8) }
            textSize = (baseTextSize + 0.5f) * scale
            setTextColor(if (isIdle) muted else white)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row1.addView(TextView(this).apply {
            text = "%+.1f%%".format(pctChange)
            textSize = (baseTextSize - 1f) * scale
            setTextColor(if (isIdle) muted else changeCol)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        card.addView(row1)

        val row2 = TextView(this).apply {
            val rcPart = rcScore?.let { " RC:$it" } ?: ""
            val v3Part = if ((v3Score ?: 0) > 0) " V3:$v3Score" else ""
            val confPart = if ((v3Conf ?: 0) > 0) " C:${v3Conf}%" else ""
            val buyPart = buyPct?.let { " B:${it.toInt()}%" } ?: ""
            val entryPart = entryScr?.let { " E:${it.toInt()}" } ?: ""
            text = "$sourceShort$rcPart$v3Part$confPart$buyPart$entryPart"
            textSize = smallTextSize * scale
            setTextColor(if (isIdle) muted else white)
            typeface = android.graphics.Typeface.MONOSPACE
            maxLines = 1
            setPadding(0, (2 * scale).toInt(), 0, 0)
        }
        card.addView(row2)

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, (2 * scale).toInt(), 0, 0)
        }
        row3.addView(TextView(this).apply {
            text = "MC:${compactUsd(ts.lastMcap)} L:${compactUsd(ts.lastLiquidityUsd)}"
            textSize = smallTextSize * scale
            setTextColor(muted)
            typeface = android.graphics.Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        })
        row3.addView(TextView(this).apply {
            text = phaseShort
            textSize = smallTextSize * scale
            setTextColor(if (isIdle) muted else phaseColor)
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(4, 1, 4, 1)
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.badge_bg)
        })
        card.addView(row3)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (4 * scale).toInt())
        }
        wrapper.addView(card)
        return wrapper
    }

    private fun addToken() {
        val mint = etAddMint.text.toString().trim()
        if (mint.isBlank()) return
        val cfg = ConfigStore.load(this)
        val wl  = cfg.watchlist.toMutableList()
        if (mint !in wl) wl.add(mint)
        vm.saveConfig(cfg.copy(watchlist = wl), allowRestart = false)
        etAddMint.setText("")
        Toast.makeText(this, "Added to watchlist", Toast.LENGTH_SHORT).show()
    }

    // ── settings ─────────────────────────────────────────────────────

    private fun setupSettings() {
        ArrayAdapter.createFromResource(this, R.array.mode_options, R.layout.spinner_item)
            .also { spMode.adapter = it }
        ArrayAdapter.createFromResource(this, R.array.auto_options, R.layout.spinner_item)
            .also { spAutoTrade.adapter = it }
    }

    private fun populateSettings(cfg: BotConfig) {
        etActiveToken.setText(cfg.activeToken)
        spMode.setSelection(if (cfg.paperMode) 0 else 1)
        spAutoTrade.setSelection(if (cfg.autoTrade) 1 else 0)
        etStopLoss.setText(cfg.stopLossPct.toString())
        etExitScore.setText(cfg.exitScoreThreshold.toString())
        etSmallBuy.setText(cfg.smallBuySol.toString())
        etLargeBuy.setText(cfg.largeBuySol.toString())
        etSlippage.setText(cfg.slippageBps.toString())
        etPoll.setText(cfg.pollSeconds.toString())
        etRpc.setText(cfg.rpcUrl)
        etTreasuryWalletAddress.setText(cfg.treasuryWalletAddress)
        etTgBotToken.setText(cfg.telegramBotToken)
        etWatchlist.setText(cfg.watchlist.joinToString(", "))
        etHeliusKey.setText(cfg.heliusApiKey)
        etBirdeyeKey.setText(cfg.birdeyeApiKey)
        etGroqKey.setText(cfg.groqApiKey)
        etGeminiKey.setText(cfg.geminiApiKey)
        etJupiterKey.setText(cfg.jupiterApiKey)
        loadedKeys8742[etHeliusKey] = cfg.heliusApiKey; loadedKeys8742[etBirdeyeKey] = cfg.birdeyeApiKey
        loadedKeys8742[etGroqKey] = cfg.groqApiKey; loadedKeys8742[etGeminiKey] = cfg.geminiApiKey
        loadedKeys8742[etJupiterKey] = cfg.jupiterApiKey
    }

    /**
     * V5.0.8742 — owner: "I have a paid groq key ... same as the gemini ... its there too" while the council read
     * "gemini: no key configured". The main screen's autosave (onPause/onStop) wrote every API key from ITS OWN fields,
     * loaded when it opened: a key saved later in the Settings sheet was overwritten by the stale main-screen value (blank
     * Gemini; blank Groq -> the shipped default key). A key field the owner did not edit on THIS screen (or left blank)
     * now keeps the key as saved; only an edit made here writes. Clear Keys still clears (it saves directly).
     */
    private val loadedKeys8742 = java.util.WeakHashMap<EditText, String>()
    private fun key8742(field: EditText, stored: String): String {
        val typed = field.text.toString().trim()
        return if (typed.isBlank() || typed == loadedKeys8742[field]) stored else typed
    }

    private fun saveSettings() {
        DataKeysCard7962.save(this, { ConfigStore.load(this) }, { c -> vm.saveConfig(c, allowRestart = false) }, includePumpPortal = false)  // V5.0.7962 · V5.0.9030 stored config
        val stored8742 = ConfigStore.load(this)   // V5.0.8742 — the keys as saved now (another screen may have changed them)
        val wl = etWatchlist.text.toString()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }
        val cfg = ConfigStore.load(this).copy(
            activeToken           = etActiveToken.text.toString().trim(),
            paperMode             = spMode.selectedItemPosition == 0,
            autoTrade             = spAutoTrade.selectedItemPosition == 1,
            stopLossPct           = etStopLoss.text.toString().toDoubleOrNull() ?: 10.0,
            exitScoreThreshold    = etExitScore.text.toString().toDoubleOrNull() ?: 58.0,
            smallBuySol           = etSmallBuy.text.toString().toDoubleOrNull() ?: 0.05,
            largeBuySol           = etLargeBuy.text.toString().toDoubleOrNull() ?: 0.10,
            slippageBps           = etSlippage.text.toString().toIntOrNull() ?: 200,
            pollSeconds           = etPoll.text.toString().toIntOrNull() ?: 5,   // V5.0.8772 — the BotConfig default (was 8)
            rpcUrl                = etRpc.text.toString().trim().ifBlank { "https://api.mainnet-beta.solana.com" },
            treasuryWalletAddress = etTreasuryWalletAddress.text.toString().trim(),
            telegramBotToken      = etTgBotToken.text.toString().trim(),
            telegramChatId        = etTgChatId.text.toString().trim(),  // V5.2 FIX: Was missing!
            heliusApiKey          = key8742(etHeliusKey, stored8742.heliusApiKey),
            birdeyeApiKey         = key8742(etBirdeyeKey, stored8742.birdeyeApiKey),
            groqApiKey            = key8742(etGroqKey, stored8742.groqApiKey),
            geminiApiKey          = key8742(etGeminiKey, stored8742.geminiApiKey),
            jupiterApiKey         = key8742(etJupiterKey, stored8742.jupiterApiKey),
            pumpPortalApiKey      = DataKeysCard7962.pumpPortal(this)?.takeIf { it.isNotBlank() } ?: ConfigStore.load(this).pumpPortalApiKey,  // V5.0.7962 · V5.0.8181 a blank card never wipes the key
            watchlist             = wl,
            notificationsEnabled  = switchNotifications.isChecked,
            soundEnabled          = switchSounds.isChecked,
            darkModeEnabled       = switchDarkMode.isChecked,
            // V5.2 FIX: TopUp settings were NOT being saved!
            topUpEnabled          = switchTopUp.isChecked,
            topUpMinGainPct       = etTopUpMinGain.text.toString().toDoubleOrNull() ?: 3.0,
            topUpGainStepPct      = etTopUpGainStep.text.toString().toDoubleOrNull() ?: 2.0,
            topUpMaxCount         = etTopUpMaxCount.text.toString().toIntOrNull() ?: 3,
            topUpMaxTotalSol      = etTopUpMaxSol.text.toString().toDoubleOrNull() ?: 0.5,
        )
        vm.saveConfig(cfg)
        settingsPopulated = false
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.1: EXPORT/IMPORT LEARNING DATA
    // ═══════════════════════════════════════════════════════════════════════════

    private fun exportLearningData() {
        // Show confirmation dialog
        android.app.AlertDialog.Builder(this)
            .setTitle("EXPORT Learning Data")
            .setMessage("This exports learned model parameters only. Wallet keys and API credentials are never included. You will choose the destination.\n\nExport now?")
            .setPositiveButton("Export") { _, _ ->
                try {
                    val backupFile = com.lifecyclebot.engine.PersistentLearning.exportFullBackup(this)
                    if (backupFile != null) {
                        pendingLearningBackup = backupFile
                        createLearningBackupDocument.launch(backupFile.name)
                    } else {
                        Toast.makeText(this, "FAIL Export failed", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "FAIL Export error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun importLearningData() {
        openLearningBackupDocument.launch(arrayOf("application/json", "text/json", "text/plain"))
    }

    // ── permissions ───────────────────────────────────────────────────

    private fun requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }
    }

    /** Setup clickable help links for API key fields */
    private fun setupApiKeyHelpLinks() {
        val apiLinks = mapOf(
            R.id.tvHeliusHelp to "https://dev.helius.xyz/signup",
            R.id.tvBirdeyeHelp to "https://birdeye.so",
            R.id.tvGroqHelp to "https://console.groq.com",
            R.id.tvTelegramHelp to "https://t.me/BotFather"
        )

        apiLinks.forEach { (viewId, url) ->
            try {
                findViewById<TextView>(viewId)?.apply {
                    setOnClickListener {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: Exception) {
                            // Copy URL to clipboard as fallback
                            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", url))
                            android.widget.Toast.makeText(this@MainActivity, "URL copied: $url", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    // Make it look clickable
                    paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                }
            } catch (_: Exception) {}
        }
    }

    /** Setup quick action icon buttons */
    private fun showTokenUniverseDialog() {
        try {
            val altStats = com.lifecyclebot.perps.DynamicAltTokenRegistry.getStats()
            val memeStats = com.lifecyclebot.engine.MemeMintRegistry.stats()
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Token Universe")
                .setMessage("ALT: $altStats\n\nMEME: $memeStats")
                .setPositiveButton("OK", null)
                .show()
        } catch (_: Exception) { /* never crash on stats display */ }
    }

    private fun setupOperatorDiagnosticTiles() {
        try {
            findViewById<View>(R.id.btnQuickUniverse)?.setOnClickListener { showTokenUniverseDialog() }
            findViewById<View>(R.id.btnQuickPhase)?.setOnClickListener { showLearningStats() }
            findViewById<View>(R.id.btnQuickLearning)?.setOnClickListener {
                startActivity(android.content.Intent(this@MainActivity, LearningCounterActivity::class.java))
            }
            findViewById<View>(R.id.btnQuickForensics)?.setOnClickListener {
                startActivity(android.content.Intent(this@MainActivity, LiveTradeLogActivity::class.java))
            }

            val universeStats = try { findViewById<android.widget.TextView>(R.id.tvUniverseTileStats) } catch (_: Exception) { null }
            val phaseStats = try { findViewById<android.widget.TextView>(R.id.tvPhaseTileStats) } catch (_: Exception) { null }
            val learningStats = try { findViewById<android.widget.TextView>(R.id.tvLearningTileStats) } catch (_: Exception) { null }
            val forensicsStats = try { findViewById<android.widget.TextView>(R.id.tvForensicsTileStats) } catch (_: Exception) { null }
            phaseStats?.text = "phase"
            learningStats?.text = "pipeline"
            forensicsStats?.text = "live"

            // Keep the old Universe counter behavior, but update the tile text
            // instead of floating a button over the readiness card.
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val updater = object : Runnable {
                private var lastUniverseText: String = ""
                override fun run() {
                    if (!mainUiActive || isFinishing || isDestroyed) return
                    val self = this
                    lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val next = try {
                            val total = com.lifecyclebot.perps.DynamicAltTokenRegistry.getTokenCount()
                            val memeTotal = com.lifecyclebot.engine.MemeMintRegistry.count()
                            "${total + memeTotal} mints"
                        } catch (_: Throwable) { null }
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (!mainUiActive || isFinishing || isDestroyed) return@withContext
                            if (next != null && next != lastUniverseText) {
                                lastUniverseText = next
                                universeStats?.text = next
                            }
                            handler.postDelayed(self, 30_000L)
                        }
                    }
                }
            }
            looseMainHandlers.add(handler)
            looseMainRunnables.add(updater)
            handler.postDelayed(updater, 3_000L)
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.warn("MainActivity", "Mission Control diagnostics setup failed: ${e.message}")
        }
    }

    private fun setupQuickActionButtons() {
        // Wallet button
        findViewById<View>(R.id.btnQuickWallet)?.setOnClickListener {
            startActivity(Intent(this, WalletActivity::class.java))
        }

        // Journal button
        findViewById<View>(R.id.btnQuickJournal)?.setOnClickListener {
            startActivity(Intent(this, JournalActivity::class.java))
        }

        // Alerts button
        findViewById<View>(R.id.btnQuickAlerts)?.setOnClickListener {
            startActivity(Intent(this, AlertsActivity::class.java))
        }

        // Settings button - opens Settings Bottom Sheet
        findViewById<View>(R.id.btnQuickSettings)?.setOnClickListener {
            showSettingsBottomSheet()
        }

        // Error Logs button
        findViewById<View>(R.id.btnQuickLogs)?.setOnClickListener {
            startActivity(Intent(this, ErrorLogActivity::class.java))
        }
        // V5.9.666 — long-press the Logs button to open the in-app
        // Pipeline Health panel (CI funnel mirror + ANR + recent
        // forensic events, all clipboard-exportable). Power-user
        // shortcut; the proper Pipeline tile in row 2 is the
        // primary discoverable entry point.
        findViewById<View>(R.id.btnQuickLogs)?.setOnLongClickListener {
            startActivity(Intent(this, PipelineHealthActivity::class.java))
            performHaptic()
            true
        }

        // V5.9.666 — Pipeline Health tile (row 2). Primary entry point.
        findViewById<View>(R.id.btnQuickPipeline)?.setOnClickListener {
            startActivity(Intent(this, PipelineHealthActivity::class.java))
            performHaptic()
        }

        // V5.9.1239 — Tuning Console tile. Surfaces decision-quality signals the
        // brains already compute (per-lane expectancy, score-band calibration,
        // exit-reason P&L, danger buckets) so the operator can tune WR/profit.
        findViewById<View>(R.id.btnQuickTuning)?.setOnClickListener {
            startActivity(Intent(this, TuningActivity::class.java))
            performHaptic()
        }
        // V5.9.790 — operator audit Critical Fix 9: long-press the Pipeline
        // tile opens the new AATE Universe Health screen (6-pillar status:
        // Runtime / Scoring / Learning / Execution / Authority / Wallet) so
        // the operator can verify in one tap whether the bot is honestly
        // sentient (MODERN) or running CLASSIC, and which Critical Fix lights
        // are still red.
        findViewById<View>(R.id.btnQuickPipeline)?.setOnLongClickListener {
            startActivity(Intent(this, UniverseHealthActivity::class.java))
            performHaptic()
            true
        }

        // ═══════════════════════════════════════════════════════════════════
        // V3.2 AI FEATURE BUTTONS
        // ═══════════════════════════════════════════════════════════════════

        // AI Brain button → Opens Collective Brain Activity
        findViewById<View>(R.id.btnQuickBrain)?.setOnClickListener {
            startActivity(Intent(this, CollectiveBrainActivity::class.java))
            performHaptic()
        }

        // Shadow Learning button → Shows Shadow Learning status dialog
        findViewById<View>(R.id.btnQuickShadow)?.setOnClickListener {
            showShadowLearningDialog()
            performHaptic()
        }

        // Market Regimes button → Shows current regime and available modes
        findViewById<View>(R.id.btnQuickRegimes)?.setOnClickListener {
            showRegimesDialog()
            performHaptic()
        }

        // 21 AI Layers button → Shows all AI layer statuses
        findViewById<View>(R.id.btnQuickAILayers)?.setOnClickListener {
            showAILayersDialog()
            performHaptic()
        }

        // V5.2: V3 Core Mode button → Shows V3 Engine status
        findViewById<View>(R.id.btnQuickV3)?.setOnClickListener {
            showV3ModeDialog()
            performHaptic()
        }

        // Treasury Mode button → Shows Cash Generation AI status
        findViewById<View>(R.id.btnQuickTreasury)?.setOnClickListener {
            showTreasuryModeDialog()
            performHaptic()
        }

        // V4.20: BlueChip Mode button → Shows BlueChip AI status
        findViewById<View>(R.id.btnQuickBlueChip)?.setOnClickListener {
            showBlueChipModeDialog()
            performHaptic()
        }

        // V4.20: ShitCoin Mode button → Shows ShitCoin AI status
        findViewById<View>(R.id.btnQuickShitCoin)?.setOnClickListener {
            showShitCoinModeDialog()
            performHaptic()
        }

        // V5.2: Moonshot Mode button → Shows Moonshot AI status
        findViewById<View>(R.id.btnQuickMoonshot)?.setOnClickListener {
            showMoonshotModeDialog()
            performHaptic()
        }


        // V5.7.3: Tokenized Stocks button → Opens dedicated Markets UI
        // V5.7.6: Now navigates to MultiAssetActivity for proper Markets AI layers
        findViewById<View>(R.id.btnQuickStocks)?.setOnClickListener {
            startActivity(Intent(this, MultiAssetActivity::class.java))
            performHaptic()
        }

        // V5.0.8804 — owner: "you turned off the whole market trader display, position display everything". The Markets tile
        // is back: crypto alts, the xStocks and Hyperliquid desks' positions, and anything the retired traders still hold.
        findViewById<View>(R.id.btnQuickMarkets)?.setOnClickListener {
            startActivity(Intent(this, MultiAssetActivity::class.java))
            performHaptic()
        }

        // V1.0: Crypto Alts tile (in meme modes row) → opens CryptoAltActivity
        findViewById<View>(R.id.btnQuickCryptoAlts)?.setOnClickListener {
            startActivity(Intent(this, com.lifecyclebot.ui.CryptoAltActivity::class.java))
            performHaptic()
        }

        // V5.9.402: Lab tile → opens LabActivity (LLM sandbox)
        findViewById<View>(R.id.btnQuickLab)?.setOnClickListener {
            startActivity(Intent(this, com.lifecyclebot.ui.LabActivity::class.java))
            performHaptic()
        }

        // V5.0.8795 / 8804: the Hyperliquid & xStocks desks open from the Markets screen and from the Perps button
        findViewById<View>(R.id.btnQuickPerps)?.setOnClickListener {
            startActivity(Intent(this, com.lifecyclebot.ui.HyperliquidActivity::class.java))
            performHaptic()
        }

        // V1.0: "Open Full Crypto Alts Screen" button inside card → same
        cardCryptoAlts?.findViewById<android.view.View>(R.id.btnOpenCryptoAltsMarkets)?.setOnClickListener {
            startActivity(Intent(this, com.lifecyclebot.ui.CryptoAltActivity::class.java))
            performHaptic()
        }
    }

    /** Setup clear settings button with confirmation */
    private fun setupClearSettingsButton() {
        try {
            findViewById<android.widget.Button>(R.id.btnClearSettings)?.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Clear All API Keys?")
                    .setMessage("This will remove:\n\n" +
                        "• Helius API key\n" +
                        "• Birdeye API key\n" +
                        "• Groq API key\n" +
                        "• Telegram bot token\n" +
                        "• Telegram chat ID\n\n" +
                        "Your wallet and trading settings will be kept.")
                    .setPositiveButton("Clear Keys") { dialog: android.content.DialogInterface, _: Int ->
                        clearApiKeys()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        } catch (_: Exception) {}
    }

    /** Clear all API keys from storage and UI */
    private fun clearApiKeys() {
        try {
            // Clear UI fields
            etHeliusKey.setText("")
            etBirdeyeKey.setText("")
            etGroqKey.setText("")
            etGeminiKey.setText("")
            etJupiterKey.setText("")
            etTgBotToken.setText("")
            etTgChatId.setText("")

            // Save empty values
            // V5.0.9030 — on top of the stored config, and named as an erase so the store accepts the blanks
            val cfg = ConfigStore.load(this).copy(
                heliusApiKey = "",
                birdeyeApiKey = "",
                groqApiKey = "",
                geminiApiKey = "",
                jupiterApiKey = "",
                telegramBotToken = "",
                telegramChatId = "",
            )
            vm.saveConfig(cfg, clears9030 = ConfigStore.API_KEY_CLEARS_9030)

            Toast.makeText(this, "API keys cleared", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {}
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.2: SETTINGS BOTTOM SHEET
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * V5.2: Opens the Settings Bottom Sheet dialog.
     * Replaces the inline settings card for cleaner UI.
     */
    private fun showSettingsBottomSheet() {
        val sheet = SettingsBottomSheet.newInstance()
        // V5.0.9030 — the sheet is filled from the STORED config: the screen's copy is an empty BotConfig() until its first
        // poll is built, and a sheet opened then showed blank keys and saved them (the wallet key with them).
        val shown9030 = ConfigStore.load(this)
        sheet.setConfig(shown9030)

        // Wire up callbacks
        sheet.onSettingsSaved = { newConfig ->
            vm.saveConfig(newConfig)
            settingsPopulated = false
            // Refresh UI with new active token if changed
            if (newConfig.activeToken != shown9030.activeToken) {
                etActiveToken.setText(newConfig.activeToken)
            }
            // V5.9.362 — apply Markets Trader per-asset switches (Perps/Stocks/
            // Commodities/Metals/Forex/Alts) immediately so the user doesn't
            // have to restart the bot service to enable/disable a trader.
            try { com.lifecyclebot.engine.BotService.reapplyMarketsTraderSwitches(applicationContext) } catch (_: Exception) {}
        }

        sheet.onExportRequested = {
            exportLearningData()
        }

        sheet.onImportRequested = {
            importLearningData()
        }

        sheet.onClearApiKeys = {
            clearApiKeys()
        }

        sheet.onTestToast = {
            testToastNotifications()
        }

        sheet.show(supportFragmentManager, "SettingsBottomSheet")
    }

    /** V5.2: Test toast notifications - called from settings bottom sheet */
    private fun testToastNotifications() {
        Toast.makeText(this, "OK LIVE BUY: TESTTOKEN\n0.0150 SOL @ 0.00001234", Toast.LENGTH_LONG).show()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Toast.makeText(this, "TREASURY PARTIAL SELL: TESTTOKEN\n+125% | 0.0050 SOL sold", Toast.LENGTH_LONG).show()
        }, 2000)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Toast.makeText(this, "TARGET FULL EXIT: TESTTOKEN\n+85% | 0.0280 SOL profit", Toast.LENGTH_LONG).show()
        }, 4000)
    }

    /** Test toast notifications - simulates live trade toasts */
    private fun setupTestToastButton() {
        try {
            findViewById<android.widget.Button>(R.id.btnTestToast)?.setOnClickListener {
                // Show a series of test toasts to verify they work
                Toast.makeText(this, "OK LIVE BUY: TESTTOKEN\n0.0150 SOL @ 0.00001234", Toast.LENGTH_LONG).show()

                // Schedule follow-up toasts
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    Toast.makeText(this, "DOWNTICK LIVE SELL: TESTTOKEN\nPnL: -5.2% (-0.0008 SOL)", Toast.LENGTH_LONG).show()
                }, 3500)

                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    Toast.makeText(this, "OK Toast notifications working!", Toast.LENGTH_SHORT).show()
                }, 7000)
            }
        } catch (_: Exception) {}

        // V5.2: Wire up the "Open Settings" button to show bottom sheet
        try {
            findViewById<android.widget.Button>(R.id.btnOpenSettingsSheet)?.setOnClickListener {
                showSettingsBottomSheet()
            }
        } catch (_: Exception) {}
    }

    /**
     * Apply dark or light theme to the UI
     */
    private fun applyTheme(isDarkMode: Boolean) {
        // V5.9.1447 — no-op guard. setDefaultNightMode with a CHANGED value forces a
        // full Activity recreate (onCreate re-runs, re-inflating all the heavy layer
        // drawables in setContentView — a multi-second stall). 5.0.3449 ANR stack
        // showed MainActivity.onCreate firing 23× (maxFrameGap=48946ms): the Activity
        // was being recreated repeatedly. Only call setDefaultNightMode when the mode
        // actually differs from the current effective mode, so a redundant apply can
        // never trigger a recreate. Paired with uiMode added to configChanges so even
        // a genuine system night-mode toggle no longer tears down the Activity.
        val desired = if (isDarkMode) androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                      else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        if (androidx.appcompat.app.AppCompatDelegate.getDefaultNightMode() == desired) return
        if (isDarkMode) {
            // Dark mode - default colors (already set in XML)
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            )
        } else {
            // Light mode
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            )
        }
    }

    // ── Haptic Feedback ─────────────────────────────────────────────────
    private fun performHaptic(feedbackType: Int = HapticFeedbackConstants.CONTEXT_CLICK) {
        try {
            window.decorView.performHapticFeedback(feedbackType)
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun vibrate(durationMs: Long = 50) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    vibrator.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {}
    }

    // ── Animated Progress ───────────────────────────────────────────────
    private fun animateProgress(progressBar: ProgressBar, newValue: Int) {
        val currentValue = progressBar.progress
        if (currentValue == newValue) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            progressBar.setProgress(newValue, true)
        } else {
            val animator = android.animation.ObjectAnimator.ofInt(progressBar, "progress", currentValue, newValue)
            animator.duration = 300
            animator.interpolator = android.view.animation.DecelerateInterpolator()
            animator.start()
        }
    }

    // ── Historical Chart Scanner Popup ────────────────────────────────────
    private fun showHistoricalScanDialog() {
        try {
            val stats = com.lifecyclebot.engine.HistoricalChartScanner.getStats()
            val isScanning = com.lifecyclebot.engine.HistoricalChartScanner.isScanning()

            val lastScanStr = if (stats.lastScanTime > 0) {
                val hoursAgo = (System.currentTimeMillis() - stats.lastScanTime) / (1000 * 60 * 60)
                if (hoursAgo < 1) "Just now" else "${hoursAgo}h ago"
            } else "Never"

            val statusEmoji = when {
                isScanning -> "SYNC"
                stats.tokensAnalyzed > 100 -> "OK"
                stats.tokensAnalyzed > 0 -> "ANALYTICS"
                else -> "INIT"
            }

            val message = """
$statusEmoji Historical Chart Scanner

ANALYTICS Tokens Analyzed: ${stats.tokensAnalyzed}
OK Winning Patterns: ${stats.winningPatterns}
FAIL Losing Patterns: ${stats.losingPatterns}
TIME Last Scan: $lastScanStr
${if (isScanning) "SYNC SCAN IN PROGRESS..." else ""}

━━━━━━━━━━━━━━━━━━━━━━━━━

This scanner backtests historical charts to:
• Pre-train trading modes without live trades
• Learn optimal entry/exit conditions
• Improve position sizing models
• Feed learnings to BehaviorLearning

${if (!isScanning) "Tap 'Start Scan' to begin." else "Scan running in background..."}
            """.trimIndent()

            val builder = AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("Historical Scanner")
                .setMessage(message)
                .setNegativeButton("Close") { d, _ -> d.dismiss() }

            if (!isScanning) {
                builder.setPositiveButton("Start Scan") { d, _ ->
                    d.dismiss()
                    startHistoricalScan()
                }
            } else {
                builder.setPositiveButton("Stop Scan") { d, _ ->
                    d.dismiss()
                    com.lifecyclebot.engine.HistoricalChartScanner.stopScan()
                    Toast.makeText(this, "Scan stopped", Toast.LENGTH_SHORT).show()
                }
            }

            builder.show()
            performHaptic()
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startHistoricalScan() {
        try {
            val cfg = vm.ui.value.config

            // Show progress toast
            Toast.makeText(this, "Starting historical scan...", Toast.LENGTH_SHORT).show()

            // Start scan in background
            com.lifecyclebot.engine.HistoricalChartScanner.startScan(
                hoursBack = cfg.historicalScanHoursBack,
                onProgress = { pct, total, msg ->
                    // Update UI periodically (every 10%)
                    if (pct % 10 == 0) {
                        runOnUiThread {
                            try {
                                Toast.makeText(this@MainActivity,
                                    "Scan: $pct% ($total tokens)",
                                    Toast.LENGTH_SHORT).show()
                            } catch (_: Exception) {}
                        }
                    }
                },
                onComplete = { analyzed, learned ->
                    runOnUiThread {
                        try {
                            AlertDialog.Builder(this@MainActivity, R.style.Theme_AATE_Dialog)
                                .setTitle("Scan Complete")
                                .setMessage("""
Analyzed: $analyzed tokens
Patterns Learned: $learned

The AI brain has been updated with new insights from historical data.
                                """.trimIndent())
                                .setPositiveButton("Great!") { d, _ -> d.dismiss() }
                                .show()
                            performHaptic()
                        } catch (_: Exception) {}
                    }
                }
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Scan error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ── Learning Stats Popup ────────────────────────────────────────────
    // ═══════════════════════════════════════════════════════════════════════════
    // V3.2 AI FEATURE DIALOGS
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Shows Shadow Learning Engine status and virtual trade statistics
     */
    private fun showShadowLearningDialog() {
        try {
            // V5.2: Use the ENGINE version (com.lifecyclebot.engine.ShadowLearningEngine)
            // which is the one actually tracking blocked trades, NOT the v3.learning one
            val engine = com.lifecyclebot.engine.ShadowLearningEngine
            val stats = engine.getStats()
            val statusText = engine.getStatus()

            val message = """
SHADOW SHADOW LEARNING ENGINE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Status: OK ACTIVE

ANALYTICS Virtual Trade Statistics:
• Total Shadow Trades: ${stats.totalTrades}
• Open Positions: ${stats.openTrades}
• Wins: ${stats.wins}
• Losses: ${stats.losses}
• Virtual Win Rate: ${"%.1f".format(stats.winRate)}%
• Avg PnL per Trade: ${if (stats.avgPnlPct >= 0) "+" else ""}${"%.2f".format(stats.avgPnlPct)}%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

MARKET Status: $statusText

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

INFO Shadow Learning runs continuous virtual
trades to calibrate AI scoring without
risking real capital.
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("Shadow Learning Engine")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Shadow Learning: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Shows Cash Generation AI (Treasury Mode) status and daily stats.
     * Displays PAPER or LIVE treasury balance based on current mode.
     */
    private fun showTreasuryModeDialog() {
        try {
            val treasuryAI = com.lifecyclebot.v3.scoring.CashGenerationAI
            val stats = treasuryAI.getStats()
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            // Get both paper and live balances for comparison
            val paperBalance = treasuryAI.getTreasuryBalance(true)
            val liveBalance = treasuryAI.getTreasuryBalance(false)

            val modeEmoji = when (stats.mode) {
                com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode.HUNT -> "TARGET"
                com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode.CRUISE -> "CRUISE"
                com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode.DEFENSIVE -> "RISK"
                com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode.PAUSED -> "PAUSED"
                com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode.AGGRESSIVE -> "SIGNAL"
            }

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"
            val currentBalance = stats.treasuryBalanceSol

            val pnlSign = if (stats.dailyPnlSol >= 0) "+" else ""

            val message = """
CASH GENERATION AI · TREASURY MODE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$currentModeLabel
Current Treasury: ${"%.4f".format(currentBalance)} SOL (~$${com.lifecyclebot.engine.SolUsd8418.usdTextOrDash(currentBalance, 0)})

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS DAILY PERFORMANCE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$modeEmoji Mode: ${stats.mode.name}

Daily P&L: $pnlSign${"%.4f".format(stats.dailyPnlSol)} SOL
Max Loss Limit: ${"%.2f".format(stats.dailyMaxLossSol)} SOL (~$50)
Target: UNLIMITED

Trades: ${stats.dailyTradeCount} | W/L: ${stats.dailyWins}/${stats.dailyLosses}
Win Rate: ${"%.1f".format(stats.winRate)}%
Active Positions: ${stats.activePositions}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
MARKET TREASURY BALANCES
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Paper Treasury: ${"%.4f".format(paperBalance)} SOL
Live Treasury:  ${"%.4f".format(liveBalance)} SOL

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

INFO Treasury Mode runs concurrent scalps
aiming for $500-$1000/day with strict
$50 max daily loss protection.
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("Treasury Mode")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNeutralButton("Reset Daily") { d, _ ->
                    treasuryAI.resetDaily()
                    Toast.makeText(this, "Daily stats reset for ${if (cfg.paperMode) "Paper" else "Live"} mode", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Treasury Mode: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /** Helper to build a visual progress bar */
    private fun buildProgressBar(pct: Double): String {
        val filled = ((pct / 100.0) * 10).toInt().coerceIn(0, 10)
        val empty = 10 - filled
        return "▓".repeat(filled) + "░".repeat(empty)
    }

    /**
     * Shows current market regime and available trading modes
     */
    private fun showRegimesDialog() {
        try {
            val regimes = com.lifecyclebot.v3.modes.MarketStructureRouter.MarketRegime.values()
            val modes = com.lifecyclebot.v3.modes.MarketStructureRouter.StructureMode.values()
            val statusText = com.lifecyclebot.v3.modes.MarketStructureRouter.getStatus()
            val regimeTransitionStatus = com.lifecyclebot.v3.scoring.RegimeTransitionAI.getStatus()

            // Build regime summary
            val regimeSummary = regimes.joinToString("\n") { regime ->
                val modeCount = modes.count { it.regime == regime }
                "${regime.emoji} ${regime.label}: $modeCount modes"
            }

            // Build modes list (first 12)
            val modesText = modes.take(12).joinToString("\n") { mode ->
                "${mode.emoji} ${mode.label} (${mode.regime.label})"
            }

            val message = """
ANALYTICS MARKET STRUCTURE ROUTER
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$statusText

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
REGIME Market Regimes (${regimes.size}):

$regimeSummary

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET Trading Modes (${modes.size}):

$modesText
${if (modes.size > 12) "...and ${modes.size - 12} more" else ""}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

MARKET Regime Transition AI:
$regimeTransitionStatus
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("ANALYTICS Market Regimes & Modes")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Regimes: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Shows status of all 41+ AI layers, including MEME and Crypto Universe outer layers
     */
    private fun showAILayersDialog() {
        try {
            val coordinator = com.lifecyclebot.v3.core.AIStartupCoordinator
            val healthReport = coordinator.runHealthCheck()
            val detailedStatus = coordinator.getDetailedStatus()

            val statusEmoji = if (healthReport.overallHealthy) "OK" else "WARN"
            val tradingStatus = if (healthReport.tradingAllowed) "OK ENABLED" else "FAIL DISABLED"

            // Build layer status list
            val layerLines = detailedStatus.take(25).joinToString("\n") { (name, status) ->
                "$status $name"
            }

            val message = """
AI AI SYSTEM STATUS ($statusEmoji)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Trading: $tradingStatus
Critical Issues: ${healthReport.criticalIssues}
Warnings: ${healthReport.warnings}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
LAYERS Layer Status (25 AI Modules):

$layerLines

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Legend:
OK Ready  WARN Degraded  FAIL Failed
⏳ Loading  ⏸️ Pending

Last Check: ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(healthReport.timestamp))}
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("25 AI Layers")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNeutralButton("Refresh") { _, _ ->
                    showAILayersDialog() // Re-run to refresh
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "AI Layers: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * V4.20: Shows BlueChip AI status - similar to Treasury dialog
     */
    private fun showBlueChipModeDialog() {
        try {
            val qualityAI = com.lifecyclebot.v3.scoring.QualityTraderAI
            val blueChipAI = com.lifecyclebot.v3.scoring.BlueChipTraderAI
            val blueChipStats = blueChipAI.getStats()
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"

            // Get Quality positions
            val qualityPositions = qualityAI.getActivePositions()
            val qualityWR = qualityAI.getWinRate()
            val qualityPnl = qualityAI.getDailyPnl()

            // Get BlueChip positions
            val blueChipPositions = blueChipAI.getActivePositions()

            // Build Quality positions list
            val qualityPosList = if (qualityPositions.isEmpty()) {
                "   (none)"
            } else {
                qualityPositions.joinToString("\n") { pos ->
                    val pnl = ((solPrice * pos.entryPrice) - (solPrice * pos.entryPrice)) / (solPrice * pos.entryPrice) * 100
                    val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60000
                    "   • ${pos.symbol} | \$${(pos.entryMcap/1000).toInt()}K | ${holdMins}min"
                }
            }

            // Build BlueChip positions list
            val blueChipPosList = if (blueChipPositions.isEmpty()) {
                "   (none)"
            } else {
                blueChipPositions.joinToString("\n") { pos ->
                    val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60000
                    "   • ${pos.symbol} | \$${(pos.marketCapUsd/1_000_000).toInt()}M | ${holdMins}min"
                }
            }

            val modeEmoji = when (blueChipStats.mode) {
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipMode.HUNTING -> "TARGET"
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipMode.POSITIONED -> "ANALYTICS"
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipMode.CAUTIOUS -> "WARN"
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipMode.PAUSED -> "⏸️"
            }

            val message = """
STAR QUALITY + BLUECHIP BLUECHIP LAYERS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$currentModeLabel

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
STAR QUALITY LAYER ($100K-$1M)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Professional Solana trading
(NOT meme-specific)

Positions: ${qualityPositions.size}
$qualityPosList

Win Rate: ${"%.0f".format(qualityWR)}%
Daily P&L: ${if(qualityPnl>=0)"+" else ""}${"%.4f".format(qualityPnl)} SOL

Entry Criteria:
• MCap: $100K - $1M
• Age: 30+ minutes
• Holders: 50+
• TP: 15-50% | SL: -8%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
BLUECHIP BLUECHIP LAYER ($1M+)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$modeEmoji Mode: ${blueChipStats.mode.name}

Positions: ${blueChipPositions.size}
$blueChipPosList

Win Rate: ${"%.0f".format(blueChipStats.winRate)}%
Daily P&L: ${if(blueChipStats.dailyPnlSol>=0)"+" else ""}${"%.4f".format(blueChipStats.dailyPnlSol)} SOL

Entry Criteria:
• MCap: $1M+
• Liquidity: $200K+
• TP: 10-20% | SL: -8%
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("STAR Quality + BLUECHIP BlueChip")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNeutralButton("Reset Daily") { d, _ ->
                    qualityAI.resetDaily()
                    blueChipAI.resetDaily()
                    Toast.makeText(this, "Quality & BlueChip daily stats reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Quality/BlueChip: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * V4.20: Shows ShitCoin AI status - similar to Treasury dialog
     */
    private fun showShitCoinModeDialog() {
        try {
            val shitCoinAI = com.lifecyclebot.v3.scoring.ShitCoinTraderAI
            val stats = shitCoinAI.getStats()
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"
            val pnlSign = if (stats.dailyPnlSol >= 0) "+" else ""

            val modeEmoji = when (stats.mode) {
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.HUNTING -> "TARGET"
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.POSITIONED -> "PIN"
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.CAUTIOUS -> "WARN"
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.PAUSED -> "⏸️"
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinMode.GRADUATION -> "GRAD"
            }

            val message = """
HIGH-RISK SHITCOIN AI (Degen Plays)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$currentModeLabel
$modeEmoji Mode: ${stats.mode.name}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS DAILY PERFORMANCE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Daily P&L: $pnlSign${"%.4f".format(stats.dailyPnlSol)} SOL (~$${com.lifecyclebot.engine.SolUsd8418.usdTextOrDash(stats.dailyPnlSol, 2)})
Trades: ${stats.dailyTradeCount} | W/L: ${stats.dailyWins}/${stats.dailyLosses}
Win Rate: ${"%.1f".format(stats.winRate)}%
Active Positions: ${stats.activePositions}
Max Loss/Day: ${"%.2f".format(stats.dailyMaxLossSol)} SOL (~$50)

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET TARGET TOKENS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Market Cap: <$30K
Token Age: <6 hours
Max Position: 0.20 SOL
Hold Time: <15 minutes

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

WARN HIGH RISK! ShitCoin AI hunts
pump.fun launches and micro-caps.
Use with caution - moon or zero!
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("HIGH-RISK ShitCoin Mode")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNeutralButton("Reset Daily") { d, _ ->
                    shitCoinAI.resetDaily()
                    Toast.makeText(this, "ShitCoin daily stats reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "ShitCoin Mode: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.2: V3 CORE MODE DIALOG
    // ═══════════════════════════════════════════════════════════════════════════
    private fun showV3ModeDialog() {
        try {
            val tradeStore = com.lifecyclebot.engine.TradeHistoryStore
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"

            // V5.2.11: Get positions from ALL layers
            val treasuryPos = com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePositions()
            val shitCoinPos = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositions()
            val moonshotPos = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositions()
            val blueChipPos = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositions()
            val totalOpenPos = treasuryPos.size + shitCoinPos.size + moonshotPos.size + blueChipPos.size

            // Get ALL trades from 24h (not filtered by mode)
            val allTrades = tradeStore.getTrades24h()
            val wins = allTrades.count { it.pnlPct > 0 }
            val losses = allTrades.count { it.pnlPct < 0 }
            val scratches = allTrades.count { it.pnlPct == 0.0 }
            val totalPnl = allTrades.sumOf { it.pnlSol }
            val winRate = if (allTrades.isNotEmpty()) (wins.toDouble() / allTrades.size * 100) else 0.0

            val pnlSign = if (totalPnl >= 0) "+" else ""

            // Get fluid learning progress
            val learningProgress = try {
                com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress()
            } catch (_: Exception) { 0.0 }

            // Get 30-day run stats if active
            val runStats = try {
                val tracker = com.lifecyclebot.engine.RunTracker30D
                if (tracker.isRunActive()) {
                    "Day ${tracker.getCurrentDay()}/30 | W=${tracker.wins} L=${tracker.losses} S=${tracker.scratches}"
                } else {
                    "Not started"
                }
            } catch (_: Exception) { "N/A" }

            val message = """
TARGET V3 CORE ENGINE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$currentModeLabel
AI Learning: ${"%.0f".format(learningProgress * 100)}%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS OPEN POSITIONS (All Layers)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

TREASURY Treasury: ${treasuryPos.size}
HIGH-RISK ShitCoin: ${shitCoinPos.size}
FRESH Moonshot: ${moonshotPos.size}
MEME BlueChip: ${blueChipPos.size}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
Total Open: $totalOpenPos

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS 24H PERFORMANCE (All Layers)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Daily P&L: $pnlSign${"%.4f".format(totalPnl)} SOL (~$${com.lifecyclebot.engine.SolUsd8418.usdTextOrDash(totalPnl, 2)})
Trades: ${allTrades.size} | W/L/S: $wins/$losses/$scratches
Win Rate: ${"%.1f".format(winRate)}%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SCHEDULE 30-DAY RUN
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$runStats

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
AI V3 AI COMPONENTS (25)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Entry, Exit, Edge, Momentum,
Liquidity, Volume, Behavior,
HoldTime, Whale, Regime + 15 more
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("TARGET V3 Core Engine")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "V3 Mode: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.2: MOONSHOT MODE DIALOG - Space-themed 10x Hunter!
    // ═══════════════════════════════════════════════════════════════════════════
    private fun showMoonshotModeDialog() {
        try {
            val moonshotAI = com.lifecyclebot.v3.scoring.MoonshotTraderAI
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"
            val pnlSign = if (moonshotAI.getDailyPnlSol() >= 0) "+" else ""

            val winRate = moonshotAI.getWinRatePct()
            val learningPct = (moonshotAI.getLearningProgress() * 100).toInt()
            val positionCount = moonshotAI.getPositionCount()

            // Space mode distribution
            val spaceModeStats = moonshotAI.getSpaceModeStats()
            val orbitalCount = spaceModeStats[com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.ORBITAL] ?: 0
            val lunarCount = spaceModeStats[com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.LUNAR] ?: 0
            val marsCount = spaceModeStats[com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.MARS] ?: 0
            val jupiterCount = spaceModeStats[com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.JUPITER] ?: 0

            val message = """
FRESH MOONSHOT AI - TO THE MOON!
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$currentModeLabel
AI Learning: $learningPct%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS DAILY PERFORMANCE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Daily P&L: $pnlSign${"%.4f".format(moonshotAI.getDailyPnlSol())} SOL (~$${com.lifecyclebot.engine.SolUsd8418.usdTextOrDash(moonshotAI.getDailyPnlSol(), 2)})
W/L: ${moonshotAI.getDailyWins()}/${moonshotAI.getDailyLosses()} | Win Rate: $winRate%
10X Today's 10x+: ${moonshotAI.getDailyTenX()}
100X Today's 100x+: ${moonshotAI.getDailyHundredX()}
Active Positions: $positionCount

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
FRESH LIFETIME MILESTONES
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

10X 10x Wins: ${moonshotAI.getLifetimeTenX()}
100X 100x Wins: ${moonshotAI.getLifetimeHundredX()}
DEEP 1000x Wins: ${moonshotAI.getLifetimeThousandX()}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SPACE SPACE MODES (Active)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

SPACE Orbital ($50K-$500K): $orbitalCount
MOON Lunar ($500K-$2M): $lunarCount
FAIL Mars ($2M-$5M): $marsCount
JUPITER Jupiter ($5M-$50M): $jupiterCount

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

FRESH 200%+ gains from other layers
get PROMOTED here to ride for
10x-100x-1000x! LET IT RIDE!
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("FRESH Moonshot Mode")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNeutralButton("Reset Daily") { d, _ ->
                    moonshotAI.resetDaily()
                    Toast.makeText(this, "Moonshot daily stats reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Moonshot Mode: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * V5.7: Shows Perps/Leverage trading mode dialog with risk acknowledgement
     */
    private fun showPerpsModeDialog() {
        try {
            val perpsAI = com.lifecyclebot.perps.PerpsTraderAI
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val solPrice = com.lifecyclebot.engine.WalletManager.freshSolPrice8163()  // V5.0.8418 — 0.0 = unknown, never $85

            // Check if user has acknowledged risk
            if (!perpsAI.hasAcknowledgedRisk()) {
                showPerpsRiskWarning()
                return
            }

            val currentModeLabel = if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"
            val state = perpsAI.getState()
            val readiness = perpsAI.getLiveReadiness()

            val pnlSign = if (state.dailyPnlSol >= 0) "+" else ""

            val streakEmoji = when {
                state.currentStreak >= 5 -> "HOTHOTHOT"
                state.currentStreak >= 3 -> "HOTHOT"
                state.currentStreak > 0 -> "HOT"
                state.currentStreak <= -3 -> "COLD"
                else -> ""
            }

            val message = """
ANALYTICS SOL PERPS & LEVERAGE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${if (cfg.paperMode) "PAPER" else "TREASURY"} $currentModeLabel
AI Learning: ${state.learningProgress.toInt()}% | Discipline: ${perpsAI.getDisciplineScore()}%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
BALANCE BALANCE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Paper: ${"%.4f".format(state.paperBalanceSol)} ◎
Live: ${"%.4f".format(state.liveBalanceSol)} ◎

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS TODAY'S PERFORMANCE
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Day P&L: $pnlSign${"%.4f".format(state.dailyPnlSol)} ◎ (~$${com.lifecyclebot.engine.SolUsd8418.usdTextOrDash(state.dailyPnlSol, 2)})
W/L: ${state.dailyWins}/${state.dailyLosses} | Win Rate: ${perpsAI.getWinRatePct()}%
Trades: ${state.dailyTrades}
Streak: ${state.currentStreak} $streakEmoji

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
MARKET LIFETIME STATS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Total Trades: ${state.lifetimeTrades}
Win Rate: ${perpsAI.getLifetimeWinRatePct()}%
Total P&L: ${if (state.lifetimePnlSol >= 0) "+" else ""}${"%.4f".format(state.lifetimePnlSol)} ◎
Best Win: ${"%.4f".format(state.lifetimeBest)} ◎
Worst Loss: ${"%.4f".format(state.lifetimeWorst)} ◎
Max Win Streak: ${perpsAI.getMaxWinStreak()}
Max Loss Streak: ${perpsAI.getMaxLossStreak()}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET LIVE READINESS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${readiness.phase.emoji} ${readiness.phase.displayName}
Score: ${readiness.readinessScore}% | Discipline: ${readiness.disciplineScore}%
Paper Win Rate: ${"%.1f".format(readiness.paperWinRate)}%
Paper Trades: ${readiness.paperTrades}
Max Drawdown: disabled

${readiness.recommendation}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
WARN RISK TIERS:
TARGET Sniper (2x) | TACTICAL Tactical (5x)
ASSAULT Assault (10x) | NUCLEAR Nuclear (20x)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            """.trimIndent()

            AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
                .setTitle("ANALYTICS Perps & Leverage")
                .setMessage(message)
                .setPositiveButton("Close") { d, _ -> d.dismiss() }
                .setNegativeButton("Reset Daily") { d, _ ->
                    perpsAI.resetDaily()
                    Toast.makeText(this, "Perps daily stats reset", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .setNeutralButton(if (perpsAI.isEnabled()) "Disable" else "Enable") { d, _ ->
                    perpsAI.setEnabled(!perpsAI.isEnabled())
                    // V5.7.6: Perps card moved to Markets UI - keep hidden
                    Toast.makeText(this, "Perps ${if (perpsAI.isEnabled()) "ENABLED" else "DISABLED"} - View in Markets", Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Perps Mode: ${e.message ?: "Not available"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * V5.7: Shows risk warning before enabling Perps trading
     */
    private fun showPerpsRiskWarning() {
        val warningMessage = """
WARN LEVERAGE TRADING RISK WARNING WARN

Leverage trading carries EXTREME risk:

• You can lose MORE than your initial investment
• Positions can be LIQUIDATED within minutes
• Past performance does NOT guarantee future results
• AI recommendations are NOT financial advice

ONLY trade with funds you can afford to lose 100%.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

By proceeding, you acknowledge:

✓ I understand leverage amplifies both gains AND losses
✓ I accept full responsibility for my trading decisions
✓ I will start with PAPER MODE to practice first
✓ I am NOT using funds needed for essential expenses

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("WARN Risk Acknowledgement Required")
            .setMessage(warningMessage)
            .setCancelable(false)
            .setPositiveButton("I UNDERSTAND & ACCEPT") { d, _ ->
                com.lifecyclebot.perps.PerpsTraderAI.acknowledgeRisk()
                com.lifecyclebot.perps.PerpsTraderAI.setEnabled(true)
                // V5.7.6: Perps card moved to Markets UI
                Toast.makeText(this, "ANALYTICS Perps Trading Unlocked - Open Markets to trade!", Toast.LENGTH_LONG).show()
                d.dismiss()
                // Show the full dialog now
                showPerpsModeDialog()
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    // ═══════════════════════════════════════════════════════════════════════════════
    // V5.7.3: PERPS TRADE VISUALIZER & BUY/SELL TRIGGERS
    // ═══════════════════════════════════════════════════════════════════════════════

    /**
     * V5.7.3: Shows the detailed trade visualizer pop-out for a specific position
     */
    private fun showPerpsTradeVisualizerDialog(position: com.lifecyclebot.perps.PerpsPosition) {
        try {
            lifecycleScope.launch {
                // Generate visualization data
                val viz = com.lifecyclebot.perps.PerpsTradeVisualizer.generateVisualization(position)

                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val pred = viz.prediction
                    val risk = viz.riskGauge
                    val momentum = viz.momentumRibbon
                    val pnl = viz.pnlProjection

                    val alertsText = viz.smartAlerts.take(3).joinToString("\n") {
                        "${it.emoji} ${it.message}"
                    }

                    val message = """
${position.market.emoji} ${position.market.displayName}
${position.direction.emoji} ${position.direction.symbol} | ${position.leverage}x
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

TREASURY CURRENT P&L
Entry: $${String.format("%.4f", position.entryPrice)}
Current: $${String.format("%.4f", position.currentPrice)}
P&L: ${position.getDisplayPnl()} ($$${String.format("%.2f", position.getUnrealizedPnlUsd())})

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
PREDICT AI PREDICTION (${pred.layerConsensus} layers)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${pred.emoji} Direction: ${pred.predictedDirection.symbol}
Confidence: ${String.format("%.0f", pred.directionConfidence)}%
Target: $${String.format("%.4f", pred.predictedPriceTarget)}

ANALYTICS Probabilities:
  TARGET TP: ${String.format("%.0f", pred.probabilityOfTP)}%
  HALT SL: ${String.format("%.0f", pred.probabilityOfSL)}%
  LOSS Liquidation: ${String.format("%.0f", pred.probabilityOfLiquidation)}%

${pred.reasoning}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
${risk.emoji} RISK GAUGE: ${risk.riskLevel}/100
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${risk.riskCategory.name} | Dist to Liq: ${String.format("%.1f", risk.distanceToLiquidation)}%
Leverage Health: ${String.format("%.0f", risk.leverageHealth)}%
${risk.warning ?: ""}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
${momentum.emoji} MOMENTUM: ${momentum.strength}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Trend: ${momentum.trend.name}
Direction: ${momentum.direction.symbol}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
MARKET P&L PROJECTION
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Break Even: $${String.format("%.4f", pnl.breakEvenPrice)}
Max Potential: $${String.format("%.2f", pnl.maxGain)}
Max Loss: $${String.format("%.2f", pnl.maxLoss)}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SIGNAL SMART ALERTS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${if (alertsText.isNotEmpty()) alertsText else "No active alerts"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                    """.trimIndent()

                    AlertDialog.Builder(this@MainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("${position.market.emoji} Trade Visualizer")
                        .setMessage(message)
                        .setPositiveButton("Close") { d, _ -> d.dismiss() }
                        .setNegativeButton("Close Position") { d, _ ->
                            showClosePositionConfirmation(position)
                            d.dismiss()
                        }
                        .setNeutralButton("Refresh") { d, _ ->
                            d.dismiss()
                            showPerpsTradeVisualizerDialog(position)
                        }
                        .show()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Visualizer error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * V5.7.3: Shows confirmation dialog before closing a position
     */
    private fun showClosePositionConfirmation(position: com.lifecyclebot.perps.PerpsPosition) {
        val pnlText = position.getDisplayPnl()
        val pnlColor = if (position.getUnrealizedPnlPct() >= 0) "profit" else "loss"

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("WARN Close Position?")
            .setMessage("""
Close ${position.market.symbol} ${position.direction.symbol} position?

Current P&L: $pnlText ($${"%.2f".format(position.getUnrealizedPnlUsd())})

This action cannot be undone.
            """.trimIndent())
            .setPositiveButton("Close Position") { d, _ ->
                lifecycleScope.launch {
                    try {
                        val trade = com.lifecyclebot.perps.PerpsExecutionEngine.manualClose(position.id)
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (trade != null) {
                                Toast.makeText(this@MainActivity,
                                    "${if (trade.pnlPct >= 0) "OK" else "DOWNTICK"} Closed: ${trade.pnlPct.fmt(1)}%",
                                    Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this@MainActivity, "Failed to close position", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                d.dismiss()
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * V5.7.3: Shows manual buy dialog for perps trading
     */
    private fun showPerpsBuyDialog() {
        val perpsAI = com.lifecyclebot.perps.PerpsTraderAI

        if (!perpsAI.isEnabled() || !perpsAI.hasAcknowledgedRisk()) {
            showPerpsRiskWarning()
            return
        }

        val markets = com.lifecyclebot.perps.PerpsMarket.values()
        val marketLabels = markets.map { "${it.emoji} ${it.symbol} (${it.displayName})" }.toTypedArray()
        var selectedMarket = com.lifecyclebot.perps.PerpsMarket.SOL
        var selectedDirection = com.lifecyclebot.perps.PerpsDirection.LONG
        var selectedLeverage = 2.0
        var selectedSizePct = 5.0

        // Build dialog with input fields
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }

        // Market selector
        val marketSpinner = android.widget.Spinner(this)
        val marketAdapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, marketLabels)
        marketSpinner.adapter = marketAdapter
        marketSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedMarket = markets[pos]
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        // Direction buttons
        val directionLayout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
        }
        val btnLong = android.widget.Button(this).apply {
            text = "MARKET LONG"
            setBackgroundColor(AateUi.GREEN)
            setTextColor(AateUi.TEXT)
            setOnClickListener {
                selectedDirection = com.lifecyclebot.perps.PerpsDirection.LONG
                setBackgroundColor(AateUi.GREEN)
                (directionLayout.getChildAt(1) as android.widget.Button).setBackgroundColor(AateUi.TEXT_MUTED)
            }
        }
        val btnShort = android.widget.Button(this).apply {
            text = "DOWNTICK SHORT"
            setBackgroundColor(AateUi.TEXT_MUTED)
            setTextColor(AateUi.TEXT)
            setOnClickListener {
                selectedDirection = com.lifecyclebot.perps.PerpsDirection.SHORT
                setBackgroundColor(AateUi.RED)
                (directionLayout.getChildAt(0) as android.widget.Button).setBackgroundColor(AateUi.TEXT_MUTED)
            }
        }
        directionLayout.addView(btnLong, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        directionLayout.addView(btnShort, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // Leverage input
        val leverageLabel = android.widget.TextView(this).apply {
            text = "Leverage: 2x"
            setTextColor(AateUi.TEXT)
        }
        val leverageSeekBar = android.widget.SeekBar(this).apply {
            max = 19  // 1-20x
            progress = 1  // Default 2x
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedLeverage = (progress + 1).toDouble()
                    leverageLabel.text = "Leverage: ${selectedLeverage.toInt()}x"
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
            })
        }

        // Size input
        val sizeLabel = android.widget.TextView(this).apply {
            text = "Position Size: 5% of balance"
            setTextColor(AateUi.TEXT)
        }
        val sizeSeekBar = android.widget.SeekBar(this).apply {
            max = 24  // 1-25%
            progress = 4  // Default 5%
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedSizePct = (progress + 1).toDouble()
                    sizeLabel.text = "Position Size: ${selectedSizePct.toInt()}% of balance"
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
            })
        }

        layout.addView(android.widget.TextView(this).apply { text = "Market:"; setTextColor(AateUi.TEXT) })
        layout.addView(marketSpinner)
        layout.addView(android.widget.TextView(this).apply { text = "\nDirection:"; setTextColor(AateUi.TEXT) })
        layout.addView(directionLayout)
        layout.addView(android.widget.TextView(this).apply { text = "\n"; setTextColor(AateUi.TEXT) })
        layout.addView(leverageLabel)
        layout.addView(leverageSeekBar)
        layout.addView(android.widget.TextView(this).apply { text = "\n"; setTextColor(AateUi.TEXT) })
        layout.addView(sizeLabel)
        layout.addView(sizeSeekBar)

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("MARKET Open Perps Position")
            .setView(layout)
            .setPositiveButton("Open Position") { d, _ ->
                lifecycleScope.launch {
                    try {
                        val position = com.lifecyclebot.perps.PerpsExecutionEngine.manualOpen(
                            market = selectedMarket,
                            direction = selectedDirection,
                            leverage = selectedLeverage,
                            sizePct = selectedSizePct,
                        )
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (position != null) {
                                Toast.makeText(this@MainActivity,
                                    "${selectedDirection.emoji} Opened ${selectedMarket.symbol} @ ${selectedLeverage.toInt()}x",
                                    Toast.LENGTH_SHORT).show()
                                performHaptic()
                            } else {
                                Toast.makeText(this@MainActivity, "Failed to open position", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                d.dismiss()
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * V5.7.3: Shows AI-recommended perps signals for quick execution
     */
    private fun showPerpsSignalsDialog() {
        val perpsAI = com.lifecyclebot.perps.PerpsTraderAI

        if (!perpsAI.isEnabled() || !perpsAI.hasAcknowledgedRisk()) {
            showPerpsRiskWarning()
            return
        }

        lifecycleScope.launch {
            try {
                // Get current market data and generate signals
                val solData = com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(
                    com.lifecyclebot.perps.PerpsMarket.SOL
                )
                val aggregated = com.lifecyclebot.perps.PerpsLearningBridge.aggregateLayerSignals(
                    com.lifecyclebot.perps.PerpsMarket.SOL, solData
                )

                // Get replay learner recommendation
                val recommendation = com.lifecyclebot.perps.PerpsAutoReplayLearner.getRecommendation(
                    com.lifecyclebot.perps.PerpsMarket.SOL, aggregated.direction
                )

                // Get recent insights
                val insights = com.lifecyclebot.perps.PerpsAutoReplayLearner.getRecentInsights().take(5)
                val insightsText = insights.joinToString("\n") {
                    "${it.type.name}: ${it.insight}"
                }

                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    // V5.9.10: 16-channel symbolic snapshot — every AI module, one view
                    val symSnap = try {
                        com.lifecyclebot.engine.SymbolicExitReasoner.getSignalSnapshot("SOL", "")
                    } catch (_: Exception) { emptyMap() }
                    val symBars = if (symSnap.isEmpty()) "Signals warming up…" else {
                        symSnap.entries.sortedByDescending { it.value }.joinToString("\n") { (name, v) ->
                            val pct = (v.coerceIn(0.0, 1.0) * 100).toInt()
                            val blocks = (pct / 10).coerceIn(0, 10)
                            val bar = "█".repeat(blocks) + "░".repeat(10 - blocks)
                            "${name.padEnd(16)} $bar ${pct.toString().padStart(3)}%"
                        }
                    }
                    val symDiag = try { com.lifecyclebot.engine.SymbolicContext.getDiagnostics() } catch (_: Exception) { "—" }
                    val sentStatus = try { com.lifecyclebot.engine.SentientPersonality.getStatusLine() } catch (_: Exception) { "—" }

                    val message = """
AI AI SIGNAL ANALYSIS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

ANALYTICS SOL-PERP Current: $${String.format("%.2f", solData.price)}
24h Change: ${if (solData.priceChange24hPct >= 0) "+" else ""}${String.format("%.1f", solData.priceChange24hPct)}%
Funding: ${String.format("%.4f", solData.fundingRate * 100)}%

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
AI SENTIENT MIND
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$sentStatus

$symDiag

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET 16-CHANNEL SYMBOLIC FIRING
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$symBars

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET 26-LAYER CONSENSUS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Direction: ${aggregated.direction.emoji} ${aggregated.direction.symbol}
Confidence: ${String.format("%.0f", aggregated.directionConfidence)}%
Layers Voting: ${aggregated.layerConsensus}/${aggregated.totalLayersVoting}
Risk Score: ${aggregated.riskScore.toInt()}/100

Top Layers: ${aggregated.contributingLayers.take(3).joinToString(", ")}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
REPLAY REPLAY LEARNER
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$recommendation

Patterns Identified: ${com.lifecyclebot.perps.PerpsAutoReplayLearner.getPatternsIdentified()}
Total Replays: ${com.lifecyclebot.perps.PerpsAutoReplayLearner.getTotalReplays()}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
INSIGHT RECENT INSIGHTS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${if (insightsText.isNotEmpty()) insightsText else "No recent insights"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                    """.trimIndent()

                    AlertDialog.Builder(this@MainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("AI AI Signals")
                        .setMessage(message)
                        .setPositiveButton("Close") { d, _ -> d.dismiss() }
                        .setNeutralButton("Manual Trade") { d, _ ->
                            d.dismiss()
                            showPerpsBuyDialog()
                        }
                        .show()
                }
            } catch (e: Exception) {
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * V5.7.3: Setup perps card click handlers for positions
     */
    private fun setupPerpsPositionClickHandlers() {
        try {
            // Card click → show full perps dialog
            cardPerpsTrading?.setOnClickListener {
                showPerpsModeDialog()
                performHaptic()
            }

            // Long press → show buy dialog
            cardPerpsTrading?.setOnLongClickListener {
                showPerpsBuyDialog()
                performHaptic()
                true
            }
        } catch (_: Exception) {}
    }

    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)

    // ═══════════════════════════════════════════════════════════════════════════════
    // V5.7.3: TOKENIZED STOCKS TRADING UI
    // ═══════════════════════════════════════════════════════════════════════════════

    /**
     * V5.7.3: Shows the tokenized stocks main dialog
     */
    private fun showTokenizedStocksDialog() {
        val perpsAI = com.lifecyclebot.perps.PerpsTraderAI

        // Check risk acknowledgement
        if (!perpsAI.hasAcknowledgedRisk()) {
            showPerpsRiskWarning()
            return
        }

        val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
        val state = perpsAI.getState()

        // Get stock positions
        val stockPositions = perpsAI.getActivePositions().filter { it.market.isStock }
        val stockTrades = state.lifetimeTrades  // Would ideally filter by stock trades

        val positionsText = if (stockPositions.isEmpty()) {
            "No open stock positions"
        } else {
            stockPositions.joinToString("\n") { pos ->
                "${pos.market.emoji} ${pos.market.symbol}: ${pos.getDisplayPnl()} | ${pos.direction.symbol} ${pos.leverage}x"
            }
        }

        val message = """
MARKET TOKENIZED STOCKS TRADING
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${if (cfg.paperMode) "PAPER" else "TREASURY"} ${if (cfg.paperMode) "PAPER MODE" else "LIVE MODE"}

AVAILABLE MARKETS:
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

AAPL (Apple)     - Max 10x
TSLA (Tesla)     - Max 10x
NVDA (NVIDIA)    - Max 10x
SEARCH GOOGL (Alphabet) - Max 10x
EXPORT AMZN (Amazon)    - Max 10x
META (Meta)      - Max 10x
MSFT (Microsoft) - Max 10x
COIN (Coinbase)  - Max 10x

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS CURRENT POSITIONS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$positionsText

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SCHEDULE MARKET HOURS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Mon-Fri: 9:30 AM - 4:00 PM ET
Pre-market: 4:00 AM - 9:30 AM ET
After-hours: 4:00 PM - 8:00 PM ET

WARN Tokenized stocks follow real market hours!
Trading outside hours may have wider spreads.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("MARKET Tokenized Stocks")
            .setMessage(message)
            .setPositiveButton("Close") { d, _ -> d.dismiss() }
            .setNegativeButton("Open Markets") { d, _ ->
                d.dismiss()
                // V5.7.6: Navigate to Markets UI for stocks trading
                startActivity(Intent(this, MultiAssetActivity::class.java))
            }
            .show()
    }

    /**
     * V5.7.3: Shows manual buy dialog for tokenized stocks
     */
    private fun showStockBuyDialog() {
        val perpsAI = com.lifecyclebot.perps.PerpsTraderAI

        if (!perpsAI.isEnabled() || !perpsAI.hasAcknowledgedRisk()) {
            showPerpsRiskWarning()
            return
        }

        // Only show stock markets
        val stockMarkets = com.lifecyclebot.perps.PerpsMarket.values().filter { it.isStock }
        val marketLabels = stockMarkets.map { "${it.emoji} ${it.symbol} (${it.displayName})" }.toTypedArray()
        var selectedMarket = stockMarkets.firstOrNull() ?: return
        var selectedDirection = com.lifecyclebot.perps.PerpsDirection.LONG
        var selectedLeverage = 2.0
        var selectedSizePct = 5.0

        // Build dialog with input fields
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }

        // Market selector
        val marketSpinner = android.widget.Spinner(this)
        val marketAdapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, marketLabels)
        marketSpinner.adapter = marketAdapter
        marketSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedMarket = stockMarkets[pos]
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        // Direction buttons
        val directionLayout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
        }
        val btnLong = android.widget.Button(this).apply {
            text = "MARKET LONG"
            setBackgroundColor(AateUi.GREEN)
            setTextColor(AateUi.TEXT)
            setOnClickListener {
                selectedDirection = com.lifecyclebot.perps.PerpsDirection.LONG
                setBackgroundColor(AateUi.GREEN)
                (directionLayout.getChildAt(1) as android.widget.Button).setBackgroundColor(AateUi.TEXT_MUTED)
            }
        }
        val btnShort = android.widget.Button(this).apply {
            text = "DOWNTICK SHORT"
            setBackgroundColor(AateUi.TEXT_MUTED)
            setTextColor(AateUi.TEXT)
            setOnClickListener {
                selectedDirection = com.lifecyclebot.perps.PerpsDirection.SHORT
                setBackgroundColor(AateUi.RED)
                (directionLayout.getChildAt(0) as android.widget.Button).setBackgroundColor(AateUi.TEXT_MUTED)
            }
        }
        directionLayout.addView(btnLong, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        directionLayout.addView(btnShort, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // Leverage input (max 10x for stocks)
        val leverageLabel = android.widget.TextView(this).apply {
            text = "Leverage: 2x"
            setTextColor(AateUi.TEXT)
        }
        val leverageSeekBar = android.widget.SeekBar(this).apply {
            max = 9  // 1-10x for stocks
            progress = 1  // Default 2x
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedLeverage = (progress + 1).toDouble()
                    leverageLabel.text = "Leverage: ${selectedLeverage.toInt()}x"
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
            })
        }

        // Size input
        val sizeLabel = android.widget.TextView(this).apply {
            text = "Position Size: 5% of balance"
            setTextColor(AateUi.TEXT)
        }
        val sizeSeekBar = android.widget.SeekBar(this).apply {
            max = 24  // 1-25%
            progress = 4  // Default 5%
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedSizePct = (progress + 1).toDouble()
                    sizeLabel.text = "Position Size: ${selectedSizePct.toInt()}% of balance"
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
            })
        }

        layout.addView(android.widget.TextView(this).apply { text = "Stock:"; setTextColor(AateUi.TEXT) })
        layout.addView(marketSpinner)
        layout.addView(android.widget.TextView(this).apply { text = "\nDirection:"; setTextColor(AateUi.TEXT) })
        layout.addView(directionLayout)
        layout.addView(android.widget.TextView(this).apply { text = "\n"; setTextColor(AateUi.TEXT) })
        layout.addView(leverageLabel)
        layout.addView(leverageSeekBar)
        layout.addView(android.widget.TextView(this).apply { text = "\n"; setTextColor(AateUi.TEXT) })
        layout.addView(sizeLabel)
        layout.addView(sizeSeekBar)

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("MARKET Open Stock Position")
            .setView(layout)
            .setPositiveButton("Open Position") { d, _ ->
                lifecycleScope.launch {
                    try {
                        val position = com.lifecyclebot.perps.PerpsExecutionEngine.manualOpen(
                            market = selectedMarket,
                            direction = selectedDirection,
                            leverage = selectedLeverage,
                            sizePct = selectedSizePct,
                        )
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (position != null) {
                                Toast.makeText(this@MainActivity,
                                    "${selectedMarket.emoji} Opened ${selectedMarket.symbol} ${selectedDirection.symbol} @ ${selectedLeverage.toInt()}x - View in Markets",
                                    Toast.LENGTH_SHORT).show()
                                performHaptic()
                                // V5.7.6: Stocks card moved to Markets UI
                            } else {
                                Toast.makeText(this@MainActivity, "Failed to open position", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                d.dismiss()
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * V5.7.3: Update the tokenized stocks card with current prices and positions
     * V5.7.6: Card moved to Markets UI - this function now just returns early
     */
    private fun updateTokenizedStocksCard() {
        // V5.7.6: Stocks card moved to MultiAssetActivity (Markets UI)
        cardTokenizedStocks?.visibility = View.GONE
        return

        // DEPRECATED: All code below unused - stocks now in Markets UI
        try {
            // V5.7.5: Use dedicated TokenizedStockTrader instead of PerpsTraderAI
            val stockTrader = com.lifecyclebot.perps.TokenizedStockTrader
            val stockPositions = stockTrader.getActivePositions()

            // Always show the stocks card
            cardTokenizedStocks?.visibility = View.VISIBLE

            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)

            // Mode badge
            tvStocksModeBadge?.text = "PAPER"
            tvStocksModeBadge?.setBackgroundResource(R.drawable.pill_bg_yellow)

            // Balance from stock trader
            val balance = stockTrader.getBalance()
            tvStocksBalance?.text = "%.4f".format(balance)

            // Stats from dedicated trader
            val stockPnlPct = stockPositions.sumOf { it.getUnrealizedPnlPct() }
            val stockWins = stockPositions.count { it.getUnrealizedPnlPct() > 0 }
            val stockTotal = stockPositions.size
            val winRate = stockTrader.getWinRate()
            val totalTrades = stockTrader.getTotalTrades()

            tvStocksPnl?.text = "${if (stockPnlPct >= 0) "+" else ""}${"%.2f".format(stockPnlPct)}%"
            tvStocksPnl?.setTextColor(if (stockPnlPct >= 0) AateUi.GREEN else AateUi.RED)

            tvStocksWinRate?.text = "${winRate.toInt()}%"
            tvStocksTrades?.text = "$totalTrades"

            // Update tile stats
            tvStocksStats?.text = "$stockWins/$stockTotal"

            // Fetch stock prices asynchronously
            lifecycleScope.launch {
                try {
                    // Fetch prices for each stock market
                    val stockMarkets = com.lifecyclebot.perps.PerpsMarket.values().filter { it.isStock }

                    for (market in stockMarkets) {
                        try {
                            val data = com.lifecyclebot.perps.PerpsMarketDataFetcher.getMarketData(market)
                            withContext(kotlinx.coroutines.Dispatchers.Main) {
                                when (market) {
                                    com.lifecyclebot.perps.PerpsMarket.AAPL -> {
                                        tvStocksAaplPrice?.text = "$${"%.2f".format(data.price)}"
                                        tvStocksAaplChange?.text = "${if (data.priceChange24hPct >= 0) "+" else ""}${"%.1f".format(data.priceChange24hPct)}%"
                                        tvStocksAaplChange?.setTextColor(if (data.priceChange24hPct >= 0) AateUi.GREEN else AateUi.RED)
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.TSLA -> {
                                        tvStocksTslaPrice?.text = "$${"%.2f".format(data.price)}"
                                        tvStocksTslaChange?.text = "${if (data.priceChange24hPct >= 0) "+" else ""}${"%.1f".format(data.priceChange24hPct)}%"
                                        tvStocksTslaChange?.setTextColor(if (data.priceChange24hPct >= 0) AateUi.GREEN else AateUi.RED)
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.NVDA -> {
                                        tvStocksNvdaPrice?.text = "$${"%.2f".format(data.price)}"
                                        tvStocksNvdaChange?.text = "${if (data.priceChange24hPct >= 0) "+" else ""}${"%.1f".format(data.priceChange24hPct)}%"
                                        tvStocksNvdaChange?.setTextColor(if (data.priceChange24hPct >= 0) AateUi.GREEN else AateUi.RED)
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.GOOGL -> {
                                        tvStocksGooglPrice?.text = "$${"%.2f".format(data.price)}"
                                        tvStocksGooglChange?.text = "${if (data.priceChange24hPct >= 0) "+" else ""}${"%.1f".format(data.priceChange24hPct)}%"
                                        tvStocksGooglChange?.setTextColor(if (data.priceChange24hPct >= 0) AateUi.GREEN else AateUi.RED)
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.AMZN -> {
                                        tvStocksAmznPrice?.text = "$${"%.2f".format(data.price)}"
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.META -> {
                                        tvStocksMetaPrice?.text = "$${"%.2f".format(data.price)}"
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.MSFT -> {
                                        tvStocksMsftPrice?.text = "$${"%.2f".format(data.price)}"
                                    }
                                    com.lifecyclebot.perps.PerpsMarket.COIN -> {
                                        tvStocksCoinPrice?.text = "$${"%.2f".format(data.price)}"
                                    }
                                    else -> {}
                                }
                            }
                        } catch (_: Exception) {}
                    }
                } catch (_: Exception) {}
            }

            // Update positions list with stock trader positions
            updateStockTraderPositionsList(stockPositions)

        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug("MainActivity", "Stocks card update error: ${e.message}")
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // V1.0: CRYPTO ALTS CARD — mirrors updateTokenizedStocksCard pattern
    // ═══════════════════════════════════════════════════════════════════════
    private fun updateCryptoAltsCard() {
        // V5.9.730 ANR FIX: 3s debounce — appeared in 4% of ANR stack samples.
        val nowCa = System.currentTimeMillis()
        if (nowCa - lastCryptoAltsRenderMs < 3_000L) return
        lastCryptoAltsRenderMs = nowCa
        try {
            val altTrader = com.lifecyclebot.perps.CryptoAltTrader
            if (!altTrader.isRunning()) {
                cardCryptoAlts?.visibility = android.view.View.GONE
                return
            }
            cardCryptoAlts?.visibility = android.view.View.VISIBLE

            // Mode badge
            val isLive = altTrader.isLiveMode()
            tvCryptoAltsModeBadge?.text = if (isLive) "LIVE" else "PAPER"
            tvCryptoAltsModeBadge?.setBackgroundResource(
                if (isLive) R.drawable.pill_bg_red else R.drawable.pill_bg_yellow)
            tvCryptoAltsModeBadge?.setTextColor(
                if (isLive) AateUi.TEXT else 0xFF000000.toInt())

            // Balance
            val bal = altTrader.getBalance()
            tvCryptoAltsBalance?.text = "${"%.3f".format(bal)}◎"

            // PnL
            val pnl = altTrader.getTotalPnlSol()
            tvCryptoAltsPnl?.text = "${if (pnl >= 0) "+" else ""}${"%.3f".format(pnl)}◎"
            tvCryptoAltsPnl?.setTextColor(if (pnl >= 0) AateUi.GREEN else AateUi.RED)

            // Win rate
            val wr = altTrader.getWinRate()
            tvCryptoAltsWinRate?.text = "${wr.toInt()}%"
            tvCryptoAltsWinRate?.setTextColor(when {
                wr >= 55 -> AateUi.GREEN
                wr >= 45 -> AateUi.AMBER
                else     -> AateUi.RED
            })

            // Trades
            val totalTrades = altTrader.getTotalTrades()
            tvCryptoAltsTrades?.text = "$totalTrades"

            // Tile stats (positions/trades shown on the meme mode tile)
            val openCount = altTrader.getAllPositions().size
            tvCryptoAltsStats?.text = "$openCount/$totalTrades"

            // Readiness phase
            val trades = altTrader.getTotalTrades()
            val (phase, phasePct, phaseColor, phaseText) = when {
                trades < 500  -> Quadruple("BOOTSTRAP BOOTSTRAP",  trades / 500.0,  AateUi.AMBER, "Learning alt market patterns — paper mode only")
                trades < 1500 -> Quadruple("AI LEARNING",   (trades - 500) / 1000.0,  AateUi.AMBER, "Building alt pattern memory")
                trades < 3000 -> Quadruple("VALIDATING VALIDATING", (trades - 1500) / 1500.0, AateUi.BLUE, "Validating signal reliability")
                trades < 5000 -> Quadruple("SIGNAL MATURING",   (trades - 3000) / 2000.0, AateUi.PURPLE, "Refining alt execution strategy")
                wr >= 55      -> Quadruple("OK READY",       1.0, AateUi.GREEN, "Alt trader is ready for live trading")
                else          -> Quadruple("SIGNAL MATURING",   0.9, AateUi.PURPLE, "Improving win rate before live mode")
            }
            tvCryptoAltsPhase?.text = phase
            tvCryptoAltsPhase?.setTextColor(phaseColor)
            tvCryptoAltsProgress?.text = "${(phasePct * 100).toInt()}%"
            tvCryptoAltsReadiness?.text = phaseText

            // Progress bar width
            viewCryptoAltsBar?.let { bar ->
                val parent = bar.parent as? android.widget.FrameLayout ?: return@let
                bar.post {
                    val params = bar.layoutParams
                    params.width = (parent.width * phasePct.coerceIn(0.0, 1.0)).toInt().coerceAtLeast(8)
                    bar.layoutParams = params
                }
            }

            // Price tickers — async, non-blocking
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val priceTargets = listOf(
                    com.lifecyclebot.perps.PerpsMarket.BTC  to (tvAltsBtcPrice  to tvAltsBtcChange),
                    com.lifecyclebot.perps.PerpsMarket.ETH  to (tvAltsEthPrice  to tvAltsEthChange),
                    com.lifecyclebot.perps.PerpsMarket.BNB  to (tvAltsBnbPrice  to tvAltsBnbChange),
                    com.lifecyclebot.perps.PerpsMarket.XRP  to (tvAltsXrpPrice  to tvAltsXrpChange),
                )
                for ((market, views) in priceTargets) {
                    val (priceView, changeView) = views
                    try {
                        val cached = com.lifecyclebot.perps.PerpsMarketDataFetcher.getCachedPrice(market)
                        if (cached != null && cached.price > 0) {
                            val price  = cached.price
                            val change = cached.priceChange24hPct
                            withContext(kotlinx.coroutines.Dispatchers.Main) {
                                priceView?.text = if (price > 1000) "$${"%.0f".format(price)}"
                                                  else "$${"%.4f".format(price)}"
                                changeView?.text = "${if (change >= 0) "+" else ""}${"%.1f".format(change)}%"
                                changeView?.setTextColor(if (change >= 0) AateUi.GREEN else AateUi.RED)
                            }
                        }
                    } catch (_: Exception) {}
                }
            }

            // Open positions (top 3) — programmatic rows, no separate layout needed
            llCryptoAltsPositions?.removeAllViews()
            val openPositions = altTrader.getAllPositions().take(3)
            for (pos in openPositions) {
                try {
                    val pnlPct = pos.getPnlPct()
                    val pnlColor = if (pnlPct >= 0) AateUi.GREEN else AateUi.RED
                    val row = android.widget.LinearLayout(this).apply {
                        orientation = android.widget.LinearLayout.HORIZONTAL
                        setPadding(0, 4, 0, 4)
                    }
                    val tvSymbol = TextView(this).apply {
                        text = "${pos.market.emoji} ${pos.market.symbol}"
                        textSize = 11f
                        setTextColor(AateUi.TEXT)
                        layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val tvDir = TextView(this).apply {
                        text = "${pos.direction.emoji} ${pos.leverageLabel}"
                        textSize = 10f
                        setTextColor(AateUi.TEXT_SECONDARY)
                        layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val tvPnl = TextView(this).apply {
                        text = "${if (pnlPct >= 0) "+" else ""}${"%.2f".format(pnlPct)}%"
                        textSize = 11f
                        setTextColor(pnlColor)
                        gravity = android.view.Gravity.END
                        layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    row.addView(tvSymbol)
                    row.addView(tvDir)
                    row.addView(tvPnl)
                    llCryptoAltsPositions?.addView(row)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    // Tiny helper for destructuring 4-tuples
    private data class Quadruple<A,B,C,D>(val a:A, val b:B, val c:C, val d:D)
    private operator fun <A,B,C,D> Quadruple<A,B,C,D>.component1() = a
    private operator fun <A,B,C,D> Quadruple<A,B,C,D>.component2() = b
    private operator fun <A,B,C,D> Quadruple<A,B,C,D>.component3() = c
    private operator fun <A,B,C,D> Quadruple<A,B,C,D>.component4() = d


    /**
     * V5.7.5: Update the stocks positions list UI for TokenizedStockTrader
     */
    private fun updateStockTraderPositionsList(positions: List<com.lifecyclebot.perps.TokenizedStockTrader.StockPosition>) {
        llStocksPositions?.removeAllViews()

        if (positions.isEmpty()) return

        for (position in positions) {
            try {
                val livePrice = position.currentPrice.takeIf { it > 0 } ?: position.entryPrice

                // Create a rich position card
                val cardLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.section_card_bg)
                    setPadding(24, 16, 24, 16)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 0, 0, 12)
                    }
                }

                // Header row: Symbol + Direction + Leverage
                val headerRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }

                val headerText = TextView(this).apply {
                    text = "${position.market.emoji} ${position.market.symbol} ${position.direction.symbol} ${position.leverage.toInt()}x"
                    setTextColor(AateUi.TEXT)
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                headerRow.addView(headerText)

                // P&L badge
                val pnlPct = position.getUnrealizedPnlPct()
                val pnlBadge = TextView(this).apply {
                    text = "${if (pnlPct >= 0) "+" else ""}${String.format("%.2f", pnlPct)}%"
                    setTextColor(if (pnlPct >= 0) AateUi.GREEN else AateUi.RED)
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                headerRow.addView(pnlBadge)
                cardLayout.addView(headerRow)

                // Spacer
                cardLayout.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8)
                })

                // Data grid
                val dataGrid = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                // Entry price
                val entryCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                entryCol.addView(TextView(this).apply {
                    text = "Entry"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                entryCol.addView(TextView(this).apply {
                    text = "$${String.format("%.2f", position.entryPrice)}"
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                })
                dataGrid.addView(entryCol)

                // Current price with change indicator
                val currentCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                currentCol.addView(TextView(this).apply {
                    text = "Current"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })

                val priceChangePct = if (position.entryPrice > 0) {
                    ((livePrice - position.entryPrice) / position.entryPrice * 100)
                } else 0.0
                val changeArrow = when {
                    priceChangePct > 0.5 -> "▲"
                    priceChangePct < -0.5 -> "▼"
                    else -> "•"
                }
                val changeColor = when {
                    priceChangePct > 0.1 -> AateUi.GREEN
                    priceChangePct < -0.1 -> AateUi.RED
                    else -> AateUi.TEXT
                }

                currentCol.addView(TextView(this).apply {
                    text = "$${String.format("%.2f", livePrice)} $changeArrow"
                    setTextColor(changeColor)
                    textSize = 12f
                })
                dataGrid.addView(currentCol)

                // Size
                val sizeCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                sizeCol.addView(TextView(this).apply {
                    text = "Size"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                sizeCol.addView(TextView(this).apply {
                    text = "${String.format("%.2f", position.sizeSol)} SOL"
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                })
                dataGrid.addView(sizeCol)

                // P&L SOL
                val pnlCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                pnlCol.addView(TextView(this).apply {
                    text = "P&L"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                val pnlSol = position.getUnrealizedPnlSol()
                pnlCol.addView(TextView(this).apply {
                    text = "${if (pnlSol >= 0) "+" else ""}${String.format("%.4f", pnlSol)}◎"
                    setTextColor(if (pnlSol >= 0) AateUi.GREEN else AateUi.RED)
                    textSize = 12f
                })
                dataGrid.addView(pnlCol)

                cardLayout.addView(dataGrid)

                // Spacer
                cardLayout.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8)
                })

                // TP/SL row
                val tpSlRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                tpSlRow.addView(TextView(this).apply {
                    text = "TP: ${if (position.takeProfitPrice != null) "$${String.format("%.2f", position.takeProfitPrice)}" else "---"}"
                    setTextColor(AateUi.GREEN)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                tpSlRow.addView(TextView(this).apply {
                    text = "SL: ${if (position.stopLossPrice != null) "$${String.format("%.2f", position.stopLossPrice)}" else "---"}"
                    setTextColor(AateUi.RED)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                val holdTime = (System.currentTimeMillis() - position.entryTime) / 60000
                tpSlRow.addView(TextView(this).apply {
                    text = "⏱️ ${holdTime}m"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                cardLayout.addView(tpSlRow)

                llStocksPositions?.addView(cardLayout)
            } catch (e: Exception) {
                com.lifecyclebot.engine.ErrorLogger.debug("MainActivity", "Stock position card error: ${e.message}")
            }
        }
    }

    /**
     * V5.7.5: Update the stocks positions list UI (legacy for PerpsPosition)
     * Uses position's currentPrice which is updated by the monitor loop
     */
    private fun updateStocksPositionsList(positions: List<com.lifecyclebot.perps.PerpsPosition>) {
        llStocksPositions?.removeAllViews()

        if (positions.isEmpty()) return

        for (position in positions) {
            try {
                // Use the position's current price (updated by monitor loop)
                val livePrice = position.currentPrice.takeIf { it > 0 } ?: position.entryPrice

                // Create a rich position card
                val cardLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.section_card_bg)
                    setPadding(24, 16, 24, 16)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 0, 0, 12)
                    }
                }

                // Header row: Symbol + Direction + Leverage
                val headerRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }

                val headerText = TextView(this).apply {
                    text = "${position.market.emoji} ${position.market.symbol} ${position.direction.symbol} ${position.leverage.toInt()}x"
                    setTextColor(AateUi.TEXT)
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                headerRow.addView(headerText)

                // P&L badge - Calculate with current price
                val pnlPct = position.getUnrealizedPnlPct()
                val pnlBadge = TextView(this).apply {
                    text = "${if (pnlPct >= 0) "+" else ""}${String.format("%.2f", pnlPct)}%"
                    setTextColor(if (pnlPct >= 0) AateUi.GREEN else AateUi.RED)
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                headerRow.addView(pnlBadge)
                cardLayout.addView(headerRow)

                // Spacer
                cardLayout.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8)
                })

                // Data grid
                val dataGrid = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                // Entry price
                val entryCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                entryCol.addView(TextView(this).apply {
                    text = "Entry"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                entryCol.addView(TextView(this).apply {
                    text = "$${String.format("%.2f", position.entryPrice)}"
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                })
                dataGrid.addView(entryCol)

                // Current price with change indicator
                val currentCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                currentCol.addView(TextView(this).apply {
                    text = "Current"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })

                // Price change indicator
                val priceChangePct = if (position.entryPrice > 0) {
                    ((livePrice - position.entryPrice) / position.entryPrice * 100)
                } else 0.0
                val changeArrow = when {
                    priceChangePct > 0.5 -> "▲"
                    priceChangePct < -0.5 -> "▼"
                    else -> "•"
                }
                val changeColor = when {
                    priceChangePct > 0.1 -> AateUi.GREEN
                    priceChangePct < -0.1 -> AateUi.RED
                    else -> AateUi.TEXT
                }

                currentCol.addView(TextView(this).apply {
                    text = "$${String.format("%.2f", livePrice)} $changeArrow"
                    setTextColor(changeColor)
                    textSize = 12f
                })
                dataGrid.addView(currentCol)

                // Size
                val sizeCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                sizeCol.addView(TextView(this).apply {
                    text = "Size"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                sizeCol.addView(TextView(this).apply {
                    text = "${String.format("%.2f", position.sizeSol)} SOL"
                    setTextColor(AateUi.TEXT)
                    textSize = 12f
                })
                dataGrid.addView(sizeCol)

                // P&L USD
                val pnlCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                pnlCol.addView(TextView(this).apply {
                    text = "P&L"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                val pnlUsd = position.getUnrealizedPnlUsd()
                pnlCol.addView(TextView(this).apply {
                    text = "${if (pnlUsd >= 0) "+" else ""}$${String.format("%.2f", pnlUsd)}"
                    setTextColor(if (pnlUsd >= 0) AateUi.GREEN else AateUi.RED)
                    textSize = 12f
                })
                dataGrid.addView(pnlCol)

                cardLayout.addView(dataGrid)

                // Spacer
                cardLayout.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8)
                })

                // TP/SL row
                val tpSlRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                tpSlRow.addView(TextView(this).apply {
                    text = "TP: ${if (position.takeProfitPrice != null) "$${String.format("%.2f", position.takeProfitPrice)}" else "---"}"
                    setTextColor(AateUi.GREEN)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                tpSlRow.addView(TextView(this).apply {
                    text = "SL: ${if (position.stopLossPrice != null) "$${String.format("%.2f", position.stopLossPrice)}" else "---"}"
                    setTextColor(AateUi.RED)
                    textSize = 10f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                val holdTime = (System.currentTimeMillis() - position.entryTime) / 60000
                tpSlRow.addView(TextView(this).apply {
                    text = "⏱️ ${holdTime}m"
                    setTextColor(AateUi.TEXT_SECONDARY)
                    textSize = 10f
                })
                cardLayout.addView(tpSlRow)

                // Click to show visualizer
                cardLayout.setOnClickListener {
                    showPerpsTradeVisualizerDialog(position)
                    performHaptic()
                }

                llStocksPositions?.addView(cardLayout)
            } catch (e: Exception) {
                com.lifecyclebot.engine.ErrorLogger.debug("MainActivity", "Position card error: ${e.message}")
            }
        }
    }

    /**
     * V5.7.3: Setup stock button click handlers for direct trading
     */
    private fun setupStockButtonClickHandlers() {
        try {
            // Stock card click handlers
            findViewById<View>(R.id.btnStocksAapl)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.AAPL)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksTsla)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.TSLA)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksNvda)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.NVDA)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksGoogl)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.GOOGL)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksAmzn)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.AMZN)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksMeta)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.META)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksMsft)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.MSFT)
                performHaptic()
            }
            findViewById<View>(R.id.btnStocksCoin)?.setOnClickListener {
                openQuickStockTrade(com.lifecyclebot.perps.PerpsMarket.COIN)
                performHaptic()
            }

            // Card click → V5.7.6: Navigate to MultiAssetActivity for proper Markets AI layers
            cardTokenizedStocks?.setOnClickListener {
                startActivity(Intent(this, MultiAssetActivity::class.java))
                performHaptic()
            }

            // Long press → show trade dialog
            cardTokenizedStocks?.setOnLongClickListener {
                showStockBuyDialog()
                performHaptic()
                true
            }
        } catch (_: Exception) {}
    }

    /**
     * V5.7.3: Quick trade dialog for a specific stock
     */
    private fun openQuickStockTrade(market: com.lifecyclebot.perps.PerpsMarket) {
        val perpsAI = com.lifecyclebot.perps.PerpsTraderAI

        if (!perpsAI.isEnabled() || !perpsAI.hasAcknowledgedRisk()) {
            showPerpsRiskWarning()
            return
        }

        // Check if already have position in this market
        val existingPosition = perpsAI.getActivePositions().find { it.market == market }
        if (existingPosition != null) {
            // Show position details instead
            showPerpsTradeVisualizerDialog(existingPosition)
            return
        }

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("${market.emoji} Trade ${market.symbol}")
            .setMessage("""
${market.displayName}
Max Leverage: ${market.maxLeverage.toInt()}x
Trading Hours: ${market.tradingHours}

Quick trade or open detailed dialog?
            """.trimIndent())
            .setPositiveButton("MARKET LONG") { d, _ ->
                lifecycleScope.launch {
                    try {
                        val position = com.lifecyclebot.perps.PerpsExecutionEngine.manualOpen(
                            market = market,
                            direction = com.lifecyclebot.perps.PerpsDirection.LONG,
                            leverage = 2.0,
                            sizePct = 5.0,
                        )
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (position != null) {
                                Toast.makeText(this@MainActivity, "MARKET Opened ${market.symbol} LONG @ 2x - View in Markets", Toast.LENGTH_SHORT).show()
                                // V5.7.6: Stocks card moved to Markets UI
                            }
                        }
                    } catch (e: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                d.dismiss()
            }
            .setNegativeButton("DOWNTICK SHORT") { d, _ ->
                lifecycleScope.launch {
                    try {
                        val position = com.lifecyclebot.perps.PerpsExecutionEngine.manualOpen(
                            market = market,
                            direction = com.lifecyclebot.perps.PerpsDirection.SHORT,
                            leverage = 2.0,
                            sizePct = 5.0,
                        )
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (position != null) {
                                Toast.makeText(this@MainActivity, "DOWNTICK Opened ${market.symbol} SHORT @ 2x - View in Markets", Toast.LENGTH_SHORT).show()
                                // V5.7.6: Stocks card moved to Markets UI
                            }
                        }
                    } catch (e: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                d.dismiss()
            }
            .setNeutralButton("Custom") { d, _ ->
                d.dismiss()
                showStockBuyDialog()
            }
            .show()
    }

    private fun showLearningStats() {
        // V5.0.8144 — the report reads desk accounting, sorts layer maps and joins six
        // diagnostic blocks; all of that ran on main on the tap. Compose on a worker,
        // show the dialog on main.
        val paper = try { vm.ui.value.config.paperMode } catch (_: Throwable) { return }
        lifecycleScope.launch(Dispatchers.Default) {
            val message = composeLearningStats8144(paper) ?: return@launch
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                try {
                    AlertDialog.Builder(this@MainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("AI AI Consciousness Report")
                        .setMessage(message)
                        .setPositiveButton("Close") { d, _ -> d.dismiss() }
                        .setNeutralButton("Brain Screen") { d, _ ->
                            d.dismiss()
                            startActivity(android.content.Intent(this@MainActivity, CollectiveBrainActivity::class.java))
                        }
                        .show()
                    performHaptic()
                } catch (_: Exception) {}
            }
        }
    }

    /** V5.0.8144 — the consciousness report text, built off-main; null when composition fails. */
    private fun composeLearningStats8144(paper: Boolean): String? {
        // V5.9.230: Full Sentience + MetaCognition + Education + Symbolic dialog
        try {
            val memeLearning6649 = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountSnapshot(
                com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME,
                if (paper) "paper" else "live",
            )
            val totalTrades = memeLearning6649.trades
            val winRate = memeLearning6649.winRate.toInt()
            val learningProgress = com.lifecyclebot.engine.FinalDecisionGate.getLearningProgress(totalTrades, winRate.toDouble())
            val phase = com.lifecyclebot.engine.FinalDecisionGate.getLearningPhase(totalTrades)

            val phaseEmoji = when (phase) {
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.BOOTSTRAP -> "BOOT"
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.LEARNING -> "LEARN"
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.MATURE -> "MATURE"
            }
            val phaseName = when (phase) {
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.BOOTSTRAP -> "Bootstrap"
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.LEARNING -> "Learning"
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.MATURE -> "Mature"
            }
            val tradesNeeded = when (phase) {
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.BOOTSTRAP -> maxOf(0, 50 - totalTrades)
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.LEARNING -> maxOf(0, 500 - totalTrades)
                com.lifecyclebot.engine.FinalDecisionGate.LearningPhase.MATURE -> 0
            }

            // ── Education SubLayer ──────────────────────────────────────────────
            val eduReport = try {
                com.lifecyclebot.v3.scoring.EducationSubLayerAI.getLearningHealthReport()
            } catch (_: Exception) { "N/A" }
            val eduTop = try {
                // V5.9.1332 — main-thread relief via UiSnapshotCache (2.5s TTL).
                val maturity = com.lifecyclebot.ui.UiSnapshotCache.eduAllLayerMaturity()
                maturity.entries.filter { it.value.trades >= 5 }
                    .sortedByDescending { it.value.smoothedAccuracy }.take(5)
                    .joinToString("\n") { "  • ${it.key.padEnd(22)} WR=${(it.value.smoothedAccuracy*100).toInt()}% (${it.value.trades}t)${if (!it.value.isActive) " BLOCKMUTED" else ""}" }
            } catch (_: Exception) { "  (not enough data)" }

            // ── MetaCognition ───────────────────────────────────────────────────
            val metaTop = try {
                val top = com.lifecyclebot.v3.scoring.MetaCognitionAI.getTopPerformingLayers(4)
                val under = com.lifecyclebot.v3.scoring.MetaCognitionAI.getUnderperformingLayers().take(3)
                "  Top: ${top.joinToString(", ") { it.name.take(10) }}\n  Under: ${if (under.isEmpty()) "none" else under.joinToString(", ") { it.name.take(10) }}"
            } catch (_: Exception) { "  N/A" }
            val totalAnalyzed = try { com.lifecyclebot.v3.scoring.MetaCognitionAI.getTotalTradesAnalyzed() } catch (_: Exception) { 0 }

            // ── Symbolic Exit Reasoner ──────────────────────────────────────────
            val symDiag = try {
                com.lifecyclebot.engine.SymbolicContext.getDiagnostics()
            } catch (_: Exception) { "N/A" }
            val symSnap = try {
                val snap = com.lifecyclebot.engine.SymbolicExitReasoner.getSignalSnapshot("SOL", "")
                if (snap.isEmpty()) "  Warming up…" else {
                    snap.entries.sortedByDescending { it.value }.take(6)
                        .joinToString("\n") { (k, v) ->
                            val pct = (v.coerceIn(0.0,1.0)*100).toInt()
                            val bar = "█".repeat(pct/10) + "░".repeat(10-pct/10)
                            "  ${k.padEnd(18)} $bar $pct%"
                        }
                }
            } catch (_: Exception) { "  N/A" }

            // ── Sentience / Personality ─────────────────────────────────────────
            val sentStatus = try { com.lifecyclebot.engine.SentientPersonality.getStatusLine() } catch (_: Exception) { "N/A" }
            val reflections = try {
                com.lifecyclebot.engine.SentienceOrchestrator.recentReflections(3)
                    .joinToString("\n\n") { r ->
                        val ago = (System.currentTimeMillis() - r.timestamp) / 60_000
                        "  [${ago}m ago] ${r.monologue.take(120)}"
                    }
            } catch (_: Exception) { "  No reflections yet — runs every 6 min after boot" }

            val message = """
AI AI CONSCIOUSNESS REPORT
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

$phaseEmoji Phase: $phaseName | ${"%.0f".format(learningProgress * 100)}% mature
MARKET Trades: $totalTrades | WR: $winRate%${if (tradesNeeded > 0) " | ⏳ $tradesNeeded to next phase" else " | OK Fully Mature"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
BOOTSTRAP EDUCATION SUBLAYER (41 layers)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
$eduReport

Top layers by accuracy:
$eduTop

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
VALIDATING METACOGNITION (Layer 20)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
Trades analysed: $totalAnalyzed
$metaTop

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET SYMBOLIC EXIT SIGNALS
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
$symDiag

$symSnap

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
DEEP SENTIENCE ORCHESTRATOR
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
$sentStatus

Recent inner monologues:
$reflections

${com.lifecyclebot.engine.WiringHealth.detailBlock()}

${com.lifecyclebot.engine.SignalQualityTracker.detailBlock()}
            """.trimIndent()

            return message
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * Update the currency selector button text to show current currency
     */
    private fun updateCurrencySelectorText() {
        try {
            val info = currency.selectedInfo
            btnCurrencySelector.text = "${info.code} ▼"
        } catch (_: Exception) {}
    }

    // ═══════════════════════════════════════════════════════════════════════════════
    // V5.7.3: LEARNING INSIGHTS PANEL
    // ═══════════════════════════════════════════════════════════════════════════════

    /**
     * Update the Learning Insights Panel with latest data
     */
    private fun updateLearningInsightsPanel() {
        try {
            // Get insights data
            val totalInsights = com.lifecyclebot.perps.PerpsLearningInsightsPanel.getTotalInsights()
            val patterns = com.lifecyclebot.perps.PerpsLearningInsightsPanel.getPatternsCount()
            val replays = com.lifecyclebot.perps.PerpsAutoReplayLearner.getTotalReplays()
            val optimizations = com.lifecyclebot.perps.PerpsLearningInsightsPanel.getOptimizationsCount()

            // Update counts
            tvInsightsCount?.text = "$totalInsights insights"
            tvInsightsPatternsCount?.text = "$patterns"
            tvInsightsReplaysCount?.text = "$replays"
            tvInsightsOptimizations?.text = "$optimizations"

            // Update recent insights list
            val insights = com.lifecyclebot.perps.PerpsLearningInsightsPanel.getRecentInsights(3)
            llRecentInsights?.removeAllViews()

            for (insight in insights) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.bottomMargin = 4 }
                }

                val tvEmoji = TextView(this).apply {
                    text = insight.type.emoji
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.marginEnd = 6 }
                }

                val tvText = TextView(this).apply {
                    text = insight.title
                    setTextColor(AateUi.TEXT)
                    textSize = 9f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val tvTime = TextView(this).apply {
                    text = insight.getTimeAgo()
                    setTextColor(AateUi.TEXT_MUTED)
                    textSize = 8f
                }

                row.addView(tvEmoji)
                row.addView(tvText)
                row.addView(tvTime)

                row.setOnClickListener {
                    showInsightDetailDialog(insight)
                    performHaptic()
                }

                llRecentInsights?.addView(row)
            }

            // Setup view all button
            btnViewAllInsights?.setOnClickListener {
                showAllInsightsDialog()
                performHaptic()
            }

        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug("MainActivity", "Insights panel update error: ${e.message}")
        }
    }

    /**
     * Show detailed insight dialog
     */
    private fun showInsightDetailDialog(insight: com.lifecyclebot.perps.PerpsLearningInsightsPanel.DisplayInsight) {
        val message = """
${insight.type.emoji} ${insight.type.displayName}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

${insight.title}

${insight.description}

${if (insight.market != null) "ANALYTICS Market: ${insight.market}" else ""}
${if (insight.layerName != null) "AI Layer: ${insight.layerName}" else ""}
${if (insight.impactScore != 0.0) "MARKET Impact: ${String.format("%.1f", insight.impactScore)}" else ""}

TIME ${insight.getTimeAgo()}

${if (insight.actionable && insight.actionText != null) "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\nINSIGHT Suggested Action: ${insight.actionText}" else ""}
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("${insight.type.emoji} Insight Detail")
            .setMessage(message)
            .setPositiveButton("Close") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * Show all insights dialog
     */
    private fun showAllInsightsDialog() {
        lifecycleScope.launch {
            try {
                val panelData = com.lifecyclebot.perps.PerpsLearningInsightsPanel.getPanelData()

                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val insightsText = panelData.recentInsights.take(10).joinToString("\n\n") { insight ->
                        "${insight.type.emoji} ${insight.title}\n   ${insight.description}\n   ${insight.getTimeAgo()}"
                    }

                    val topLayersText = panelData.topPerformingLayers.take(5).joinToString("\n") { (name, score) ->
                        "• $name: ${String.format("%.0f", score)}%"
                    }

                    val message = """
AI LEARNING INSIGHTS DASHBOARD
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

ANALYTICS STATS
───────────────────────────────
Total Insights: ${panelData.totalInsights}
Patterns Found: ${panelData.patternsIdentified}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
RANK TOP PERFORMING LAYERS
───────────────────────────────
${if (topLayersText.isNotEmpty()) topLayersText else "No data yet"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
LOG RECENT INSIGHTS
───────────────────────────────
${if (insightsText.isNotEmpty()) insightsText else "No insights yet. Keep trading!"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
                    """.trimIndent()

                    AlertDialog.Builder(this@MainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("AI All Learning Insights")
                        .setMessage(message)
                        .setPositiveButton("Close") { d, _ -> d.dismiss() }
                        .setNeutralButton("Refresh") { d, _ ->
                            d.dismiss()
                            showAllInsightsDialog()
                        }
                        .show()
                }
            } catch (e: Exception) {
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * V5.7.3: Show Network Signal Auto-Buyer dialog
     */
    @Volatile private var lastReconciledTreasuryEquitySol7292 = 0.0

    private fun showNetworkSignalAutoBuyerDialog() {
        val autoBuyer = com.lifecyclebot.perps.NetworkSignalAutoBuyer
        val stats = autoBuyer.getStats()
        val config = autoBuyer.getConfig()

        val message = """
RADAR NETWORK SIGNAL AUTO-BUYER
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Status: ${if (stats.isEnabled) "OK ACTIVE" else "FAIL DISABLED"}
Mode: ${if (stats.paperModeOnly) "PAPER" else "LIVE"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS TODAY'S STATS
───────────────────────────────
Daily Auto-Buys: ${stats.dailyAutoBuys}/${stats.maxDailyAutoBuys}
Successful: ${stats.successfulBuys}
Failed: ${stats.failedBuys}
Active Cooldowns: ${stats.activeCooldowns}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
CONFIG CONFIGURATION
───────────────────────────────
HOT MEGA_WINNER: ${if (config.autoBuyMegaWinners) "OK Auto" else "FAIL Skip"}
GLOBAL HOT_TOKEN: ${if (config.autoBuyHotTokens) "OK Auto" else "FAIL Skip"}
Min Acks: ${config.minAckCount}
Min Confidence: ${config.minConfidence}%
Min Liquidity: $${String.format("%,.0f", config.minLiquidityUsd)}
Position Size: ${config.positionSizePct}%
Cooldown: ${config.cooldownMinutes} min
AI Confirmation: ${if (config.requireAIConfirmation) "OK" else "FAIL"}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("RADAR Network Signal Auto-Buyer")
            .setMessage(message)
            .setPositiveButton("Close") { d, _ -> d.dismiss() }
            .setNegativeButton(if (stats.isEnabled) "Disable" else "Enable") { d, _ ->
                if (stats.isEnabled) {
                    autoBuyer.stop()
                    Toast.makeText(this, "RADAR Auto-buyer disabled", Toast.LENGTH_SHORT).show()
                } else {
                    autoBuyer.start()
                    Toast.makeText(this, "RADAR Auto-buyer enabled", Toast.LENGTH_SHORT).show()
                }
                d.dismiss()
            }
            .show()
    }

    // ═══════════════════════════════════════════════════════════════════════════════
    // V5.7.4: INSIDER TRACKER DIALOG
    // ═══════════════════════════════════════════════════════════════════════════════

    /**
     * V5.7.4: Show Network Signals menu with options for Auto-Buyer and Insider Tracker
     */
    private fun showNetworkSignalsMenu() {
        val options = arrayOf(
            "RADAR Network Signal Auto-Buyer",
            "SEARCH Insider Tracker (Trump/Pelosi/Whales)",
            "ANALYTICS View All Network Signals",
            "ALERTS Watchlist & Price Alerts"
        )

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("GLOBAL Network Intelligence")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showNetworkSignalAutoBuyerDialog()
                    1 -> showInsiderTrackerDialog()
                    2 -> showAllNetworkSignalsDialog()
                    3 -> startActivity(Intent(this, WatchlistActivity::class.java))
                }
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * V5.7.4: Show all network signals dialog
     */
    private fun showAllNetworkSignalsDialog() {
        val signals = com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.getActiveNetworkSignals()

        if (signals.isEmpty()) {
            Toast.makeText(this, "No active network signals", Toast.LENGTH_SHORT).show()
            return
        }

        val message = signals.sortedByDescending { it.pnlPct }.take(20).joinToString("\n\n") { signal ->
            val emoji = when (signal.signalType) {
                "MEGA_WINNER" -> "HOT"
                "HOT_TOKEN" -> "GLOBAL"
                "AVOID" -> "WARN"
                else -> "RADAR"
            }
            "$emoji ${signal.symbol}\n   PnL: ${String.format("%+.1f", signal.pnlPct)}% | Acks: ${signal.ackCount} | Conf: ${signal.confidence}%"
        }

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("RADAR Active Network Signals (${signals.size})")
            .setMessage(message)
            .setPositiveButton("Close") { d, _ -> d.dismiss() }
            .show()
    }

    private fun showInsiderTrackerDialog() {
        val tracker = com.lifecyclebot.v3.scoring.InsiderTrackerAI
        val stats = tracker.getStats()
        val recentAlpha = tracker.getAlphaSignals(5)
        val preTweet = tracker.getPreTweetSignals()

        val signalsText = if (recentAlpha.isNotEmpty()) {
            recentAlpha.joinToString("\n") { signal ->
                val age = (System.currentTimeMillis() - signal.timestamp) / 60000
                val emoji = when (signal.signalType) {
                    com.lifecyclebot.v3.scoring.InsiderTrackerAI.InsiderSignalType.PRE_TWEET -> "SOCIAL"
                    com.lifecyclebot.v3.scoring.InsiderTrackerAI.InsiderSignalType.ACCUMULATION -> "TREASURY"
                    com.lifecyclebot.v3.scoring.InsiderTrackerAI.InsiderSignalType.DISTRIBUTION -> "ALERT"
                    else -> "SIGNAL"
                }
                "$emoji ${signal.wallet.label}: ${signal.tokenSymbol ?: "?"} (${age}m ago)"
            }
        } else "No recent ALPHA signals"

        val preTweetText = if (preTweet.isNotEmpty()) {
            preTweet.joinToString("\n") { "SOCIAL ${it.wallet.label}: Watch for tweet!" }
        } else "None detected"

        val message = """
SEARCH INSIDER TRACKER
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Status: ${if (stats.isRunning) "OK ACTIVE" else "FAIL STOPPED"}
Wallets Tracked: ${stats.walletsTracked}
ALPHA Wallets: ${stats.alphaWallets}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ANALYTICS SIGNAL STATS
───────────────────────────────
Total Signals: ${stats.totalSignals}
ALPHA Signals: ${stats.alphaSignals}
Pre-Tweet Signals: ${stats.preTweetSignals}
Active Signals: ${stats.recentSignalCount}

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
HOT RECENT ALPHA SIGNALS
───────────────────────────────
$signalsText

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
PRE-TWEET ALERTS
───────────────────────────────
$preTweetText

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
TARGET TRACKED CATEGORIES:
• Politicians (Pelosi)
• Trump Family (Barron, DJT)
• Whales (Jump, Wintermute)
• Influencers (Ansem)
• Exchanges (Coinbase, Binance)
        """.trimIndent()

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("SEARCH Insider Tracker (Trump/Pelosi)")
            .setMessage(message)
            .setPositiveButton("Full View") { d, _ ->
                startActivity(Intent(this, InsiderWalletsActivity::class.java))
                d.dismiss()
            }
            .setNegativeButton(if (stats.isRunning) "Stop" else "Start") { d, _ ->
                if (stats.isRunning) {
                    tracker.stop()
                    Toast.makeText(this, "SEARCH Insider Tracker stopped", Toast.LENGTH_SHORT).show()
                } else {
                    tracker.start()
                    Toast.makeText(this, "SEARCH Insider Tracker started", Toast.LENGTH_SHORT).show()
                }
                d.dismiss()
            }
            .setNeutralButton("Add Wallet") { d, _ ->
                showAddInsiderWalletDialog()
                d.dismiss()
            }
            .show()
    }

    private fun showAddInsiderWalletDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }

        val addressInput = EditText(this).apply {
            hint = "Solana Wallet Address"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }

        val labelInput = EditText(this).apply {
            hint = "Label (e.g., 'My Insider')"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }

        layout.addView(addressInput)
        layout.addView(labelInput)

        AlertDialog.Builder(this, R.style.Theme_AATE_Dialog)
            .setTitle("Add Custom Wallet to Track")
            .setView(layout)
            .setPositiveButton("Add") { d, _ ->
                val address = addressInput.text.toString().trim()
                val label = labelInput.text.toString().trim().ifEmpty { "Custom Wallet" }

                if (address.length >= 32) {
                    val success = com.lifecyclebot.v3.scoring.InsiderTrackerAI.addCustomWallet(
                        address = address,
                        label = label,
                        category = com.lifecyclebot.v3.scoring.InsiderTrackerAI.WalletCategory.WHALE,
                        riskLevel = com.lifecyclebot.v3.scoring.InsiderTrackerAI.RiskLevel.HIGH
                    )
                    if (success) {
                        Toast.makeText(this, "OK Wallet added: $label", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "FAIL Failed to add wallet", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this, "FAIL Invalid address", Toast.LENGTH_SHORT).show()
                }
                d.dismiss()
            }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    /**
     * V5.9.495z34 — defer counter for the Guards strip on the Meme
     * tab. Returns "" when no defer activity in the last 5 minutes,
     * otherwise " · RISK 24 deferred · 3 background-classed · 6 expired".
     */
    private fun appendDeferTile(): String {
        return try {
            val s = com.lifecyclebot.engine.DeferActivityTracker.snapshot()
            val total = s.deferred + s.backgroundClassed + s.expired
            if (total == 0) "" else " · RISK ${s.deferred} deferred · ${s.backgroundClassed} bg · ${s.expired} expired"
        } catch (_: Throwable) { "" }
    }

    /**
     * V5.9.798 — WR Recovery Heatmap. Renders 5 coloured blocks (newest →
     * oldest, left → right) into the [target] TextView. Each block shows
     * a slice of rolling-50 WR, colour-coded vs phase target:
     *   GREEN   — slice WR ≥ target
     *   AMBER   — 0.85 × target ≤ slice WR < target
     *   RED     — slice WR < 0.85 × target
     *   DIM     — not enough sample yet (< 25 decisive trades in the slice)
     */
    private fun renderWrRecoveryHeatmap(target: TextView) {
        try {
            // V5.0.6374 — ANR fix. The full compute path (6× SQLite reads +
            // phaseTargetWr) now runs on Dispatchers.Default via
            // HeatmapRenderCache6374; main thread reads the cached
            // CharSequence and does a single setText. See file docstring for
            // rationale — this is the top blocking call site the operator
            // captured before the 5-hour ANR lockup.
            val cached = com.lifecyclebot.ui.HeatmapRenderCache6374.get()
            if (cached == null) {
                // First call before background compute finished — hide until
                // the cache warms rather than firing a synchronous SQLite pass
                // on main just to render one frame.
                target.visibility = android.view.View.GONE
                return
            }
            target.text = cached
            target.visibility = android.view.View.VISIBLE
        } catch (_: Throwable) {
            target.visibility = android.view.View.GONE
        }
    }
}

// ── extensions ────────────────────────────────────────────────────────────────

private fun Double.fastFixed(decimals: Int): String {
    if (!this.isFinite()) return "0" + if (decimals > 0) "." + "0".repeat(decimals) else ""
    val neg = this < 0.0
    val scale = when (decimals) { 0 -> 1.0; 1 -> 10.0; 2 -> 100.0; 3 -> 1000.0; else -> 10000.0 }
    val rounded = kotlin.math.round(kotlin.math.abs(this) * scale).toLong()
    val whole = rounded / scale.toLong()
    val frac = rounded % scale.toLong()
    val body = if (decimals <= 0) whole.toString() else whole.toString() + "." + frac.toString().padStart(decimals, '0')
    return if (neg) "-$body" else body
}
private fun Double.fastSigned(decimals: Int): String = (if (this >= 0.0) "+" else "") + this.fastFixed(decimals)
private fun Double.fastWhole(): String = kotlin.math.round(this).toLong().toString()
private fun Double.fmtRef(): String = this.fastFixed(4)

private fun Double.fmtTokenPrice(decimals: Int): String {
    if (!this.isFinite() || this <= 0.0) return "—"
    val d = decimals.coerceIn(0, 12)
    val scale = 10.0.pow(d)
    val rounded = kotlin.math.round(this * scale) / scale
    val raw = "%.${d}f".format(java.util.Locale.US, rounded)
    return "$" + raw
}

private fun Double.fmtPrice(): String = when {
    this <= 0.0      -> "—"
    this >= 1.0      -> this.fmtTokenPrice(4)
    this >= 0.001    -> this.fmtTokenPrice(6)
    this >= 0.000001 -> this.fmtTokenPrice(8)
    this >= 0.0000000001 -> this.fmtTokenPrice(10)
    else             -> this.fmtTokenPrice(12)
}

private fun Double.fmtMcap(): String = when {
    this <= 0          -> "—"
    this >= 1_000_000  -> "$%.2fM".format(this / 1_000_000)
    this >= 1_000      -> "$%.1fK".format(this / 1_000)
    else               -> "$%.0f".format(this)
}
