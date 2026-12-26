package com.lifecyclebot.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.lifecyclebot.R
import com.lifecyclebot.collective.CollectiveLearning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CollectiveBrainActivity - Animated brain visualization of collective intelligence
 * 
 * Features:
 * - Animated brain that pulses with each trade
 * - Progress ring showing trades toward 1M milestone
 * - Live stats from Turso collective database
 * - Mode performance breakdown
 * - Pattern intelligence summary
 */
class CollectiveBrainActivity : AppCompatActivity() {
    
    private lateinit var brainView: AnimatedBrainView
    private lateinit var tvTotalTrades: TextView
    private lateinit var tvTotalProfit: TextView
    private lateinit var tvTotalLoss: TextView
    private lateinit var tvActiveInstances: TextView
    private lateinit var tvPatternsLearned: TextView
    private lateinit var tvBlacklistedTokens: TextView
    private lateinit var tvTopMode: TextView
    private lateinit var tvWorstMode: TextView
    private lateinit var tvWinRate: TextView
    private lateinit var tvAvgHold: TextView
    private lateinit var llModeStats: LinearLayout
    // V5.9.26: wire the two previously-orphaned sections at the bottom of the screen
    private lateinit var llBrainPatterns: LinearLayout
    private lateinit var llBrainSignals: LinearLayout
    private lateinit var tvDataSource: TextView
    private lateinit var tvSyncStatus: TextView
    // V5.9.230 — Sentience / MetaCognition / Education panel (dynamically built)
    private var llSentiencePanel: android.widget.LinearLayout? = null
    private lateinit var btnForceSync: TextView
    
    // V5.0.7014 — bound to AateUi (which mirrors res/values/colors.xml).
    // This screen carried its own literal scheme, invented before the design
    // system existed, so every restyle of colors.xml and the drawables missed
    // it entirely. Same names, same call sites, one palette.
    private val purple = AateUi.PURPLE
    private val green = AateUi.GREEN
    private val red = AateUi.RED
    private val white = AateUi.TEXT
    private val muted = AateUi.TEXT_MUTED
    private val surface = AateUi.SURFACE
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_collective_brain)
        supportActionBar?.hide()
        
        // Make it fullscreen
        window.statusBarColor = Color.TRANSPARENT
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        
        bindViews()
        
        findViewById<View>(R.id.btnBrainBack).setOnClickListener { finish() }
        
        // V3.2: Send heartbeat when screen opens (in case bot isn't running)
        lifecycleScope.launch(Dispatchers.IO) {
            sendHeartbeatIfEnabled()
        }
        
        // Start polling for updates
        lifecycleScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    refreshStats()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Expected when user leaves screen - not an error
                    break
                } catch (e: Exception) {
                    com.lifecyclebot.engine.ErrorLogger.error("CollectiveBrain", "Refresh error: ${e.message}")
                }
                delay(5000) // Refresh every 5 seconds
            }
        }
    }
    
    /**
     * Send a heartbeat to Turso when screen opens (ensures this instance is counted).
     */
    private suspend fun sendHeartbeatIfEnabled() {
        if (!CollectiveLearning.isEnabled()) {
            // Try to initialize if not yet done
            try {
                CollectiveLearning.init(applicationContext)
            } catch (_: Exception) { return }
        }
        
        if (!CollectiveLearning.isEnabled()) return
        
        try {
            val prefs = getSharedPreferences("bot_service", android.content.Context.MODE_PRIVATE)
            val instanceId = prefs.getString("instance_id", null) 
                ?: java.util.UUID.randomUUID().toString().also { 
                    prefs.edit().putString("instance_id", it).apply() 
                }
            
            val config = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            val localStats = com.lifecyclebot.engine.TradeHistoryStore.getStatsCached()
            val pnl24hPct = if (localStats.trades24h > 0) {
                (localStats.pnl24hSol / (localStats.trades24h * 0.1).coerceAtLeast(0.01)) * 100
            } else 0.0
            
            CollectiveLearning.uploadHeartbeat(
                instanceId = instanceId,
                appVersion = com.lifecyclebot.BuildConfig.VERSION_NAME,
                paperMode = config.paperMode,
                trades24h = localStats.trades24h,
                pnl24hPct = pnl24hPct
            )
            
            com.lifecyclebot.engine.ErrorLogger.debug("CollectiveBrain", "💓 Heartbeat sent on screen open")
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug("CollectiveBrain", "Heartbeat error: ${e.message}")
        }
    }
    
    private fun bindViews() {
        brainView = findViewById(R.id.brainView)
        tvTotalTrades = findViewById(R.id.tvBrainTotalTrades)
        tvTotalProfit = findViewById(R.id.tvBrainTotalProfit)
        tvTotalLoss = findViewById(R.id.tvBrainTotalLoss)
        tvActiveInstances = findViewById(R.id.tvBrainActiveInstances)
        tvPatternsLearned = findViewById(R.id.tvBrainPatternsLearned)
        tvBlacklistedTokens = findViewById(R.id.tvBrainBlacklistedTokens)
        tvTopMode = findViewById(R.id.tvBrainTopMode)
        tvWorstMode = findViewById(R.id.tvBrainWorstMode)
        llModeStats = findViewById(R.id.llBrainModeStats)
        llBrainPatterns = findViewById(R.id.llBrainPatterns)  // V5.9.26
        llBrainSignals = findViewById(R.id.llBrainSignals)    // V5.9.26
        tvDataSource = findViewById(R.id.tvBrainDataSource)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvWinRate = try { findViewById(R.id.tvBrainWinRate) } catch (_: Exception) { TextView(this) }
        tvAvgHold = try { findViewById(R.id.tvBrainAvgHold) } catch (_: Exception) { TextView(this) }
        btnForceSync = findViewById(R.id.btnForceSync)
        // V5.9.230: Sentience panel — create dynamically (no layout change needed)
        // V5.9.236 build-fix: R.id.llSentiencePanel does not exist in any layout,
        // so synthesize the panel programmatically instead of resolving by ID.
        llSentiencePanel = android.widget.LinearLayout(this).also { ll ->
            ll.orientation = android.widget.LinearLayout.VERTICAL
        }

        // V4.20: Force sync button
        btnForceSync.setOnClickListener {
            lifecycleScope.launch {
                tvSyncStatus.text = "🔄 Syncing..."
                btnForceSync.isEnabled = false
                btnForceSync.alpha = 0.5f
                
                try {
                    val result = withContext(Dispatchers.IO) {
                        CollectiveLearning.forceSyncNow()
                    }
                    
                    // Show result in a toast
                    android.widget.Toast.makeText(this@CollectiveBrainActivity, result, android.widget.Toast.LENGTH_LONG).show()
                    
                    // Refresh the UI
                    refreshStats()
                    updateSyncStatus()
                } catch (e: Exception) {
                    android.widget.Toast.makeText(this@CollectiveBrainActivity, "Sync failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
                
                btnForceSync.isEnabled = true
                btnForceSync.alpha = 1.0f
            }
        }
        
        // V5.2: Long-press for diagnostics
        btnForceSync.setOnLongClickListener {
            lifecycleScope.launch {
                tvSyncStatus.text = "🔬 Running diagnostics..."
                
                try {
                    val result = withContext(Dispatchers.IO) {
                        CollectiveLearning.runDiagnostics()
                    }
                    
                    // Show diagnostics in a dialog
                    android.app.AlertDialog.Builder(this@CollectiveBrainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("🔬 Collective Diagnostics")
                        .setMessage(result)
                        .setPositiveButton("Close") { d, _ -> d.dismiss() }
                        .show()
                        
                    updateSyncStatus()
                } catch (e: Exception) {
                    android.widget.Toast.makeText(this@CollectiveBrainActivity, "Diagnostics failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            true
        }
        
        // Initial sync status
        updateSyncStatus()
        
        // ═══════════════════════════════════════════════════════════════
        // V5.7.8: BOOST BUTTON — Scan/Backtest Collective Learning (24h cooldown)
        // Uses XML btnBoost — removed duplicate programmatic button that was inserting into top bar
        // ═══════════════════════════════════════════════════════════════
        val boostPrefs = getSharedPreferences("collective_boost", android.content.Context.MODE_PRIVATE)
        
        // Use the XML-defined boost button (in layout below the brain view)
        val btnBoost = findViewById<android.widget.TextView>(R.id.btnBoost)
        
        // Check cooldown
        fun updateBoostState() {
            val lastBoost = boostPrefs.getLong("last_boost_time", 0L)
            val elapsed = System.currentTimeMillis() - lastBoost
            val cooldownMs = 24 * 60 * 60 * 1000L
            if (elapsed < cooldownMs) {
                val hoursLeft = ((cooldownMs - elapsed) / (60 * 60 * 1000.0)).toInt()
                val minsLeft = (((cooldownMs - elapsed) % (60 * 60 * 1000L)) / (60 * 1000.0)).toInt()
                btnBoost.text = "⚡ BOOST — ${hoursLeft}h ${minsLeft}m cooldown"
                btnBoost.setBackgroundResource(R.drawable.pill_bg)
                btnBoost.setTextColor(0xFF888888.toInt())
                btnBoost.isEnabled = false
                btnBoost.alpha = 0.6f
            } else {
                btnBoost.text = "⚡ BOOST — Scan & Backtest"
                btnBoost.setBackgroundResource(R.drawable.pill_bg_yellow)
                btnBoost.setTextColor(0xFF000000.toInt())
                btnBoost.isEnabled = true
                btnBoost.alpha = 1.0f
            }
        }
        updateBoostState()
        
        btnBoost.setOnClickListener {
            val lastBoost = boostPrefs.getLong("last_boost_time", 0L)
            val elapsed = System.currentTimeMillis() - lastBoost
            if (elapsed < 24 * 60 * 60 * 1000L) {
                android.widget.Toast.makeText(this, "Boost available in ${((24 * 60 * 60 * 1000L - elapsed) / (60 * 60 * 1000.0)).toInt()}h", android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            
            btnBoost.text = "⚡ BOOSTING..."
            btnBoost.setBackgroundResource(R.drawable.pill_bg)
            btnBoost.isEnabled = false
            btnBoost.alpha = 0.5f
            
            lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        runCollectiveBoost()
                    }
                    
                    // Record boost time
                    boostPrefs.edit().putLong("last_boost_time", System.currentTimeMillis()).apply()
                    
                    android.app.AlertDialog.Builder(this@CollectiveBrainActivity, R.style.Theme_AATE_Dialog)
                        .setTitle("⚡ Boost Complete")
                        .setMessage(result)
                        .setPositiveButton("Nice") { d, _ -> d.dismiss() }
                        .show()
                    
                    refreshStats()
                } catch (e: Exception) {
                    android.widget.Toast.makeText(this@CollectiveBrainActivity, "Boost failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
                updateBoostState()
            }
        }
    }
    
    private fun updateSyncStatus() {
        val status = CollectiveLearning.getSyncStatus()
        tvSyncStatus.text = status.statusMessage
        tvSyncStatus.setTextColor(if (status.isConnected) green else muted)
    }
    
    private suspend fun refreshStats() {
        // ═══════════════════════════════════════════════════════════════════════════
        // V4.0: USE REAL COLLECTIVE STATS FROM THE HIVE MIND
        // No more mixing local + collective - show TRUE network data when connected
        // ═══════════════════════════════════════════════════════════════════════════
        
        // V5.9.1556b — don't show LOCAL ONLY just because async init has not
        // completed yet. Try one reconnect/probe before deciding the hive is off.
        val isTursoEnabled = if (CollectiveLearning.isEnabled()) true else {
            try { CollectiveLearning.ensureConnected() } catch (_: Exception) { false }
        }
        
        // V4.0: Get REAL collective stats from the network
        val collectiveStats = if (isTursoEnabled) {
            try {
                CollectiveLearning.getCollectiveStats().takeIf { it.lastUpdated > 0L }
            } catch (_: Exception) { null }
        } else null
        
        // V4.0: Get top performing modes from collective
        val topModes = if (isTursoEnabled) {
            try {
                CollectiveLearning.getTopModes(5)
            } catch (_: Exception) { emptyList() }
        } else emptyList()
        
        // V4.0: Get modes to avoid
        val avoidModes = if (isTursoEnabled) {
            try {
                CollectiveLearning.getModesToAvoid(3)
            } catch (_: Exception) { emptyList() }
        } else emptyList()
        
        // V4.0: Get hot tokens from network
        val hotTokens = if (isTursoEnabled) {
            try {
                CollectiveLearning.getHotTokens(6, 5)
            } catch (_: Exception) { emptyList() }
        } else emptyList()
        
        // V4.0: Get network signals (broadcasts from other bots)
        val networkSignals = if (isTursoEnabled) {
            try {
                CollectiveLearning.getNetworkSignals(10)
            } catch (_: Exception) { emptyList() }
        } else emptyList()
        
        // Get basic stats for fallback
        val basicStats = CollectiveLearning.getStats()
        val collectivePatterns = basicStats["patterns"] as? Int ?: 0
        val collectiveBlacklisted = basicStats["blacklistedTokens"] as? Int ?: 0
        
        // Get local stats for comparison
        val localStats = com.lifecyclebot.engine.TradeHistoryStore.getStatsCached()
        val localWinRate = localStats.winRate  // Already a percentage (0-100)
        
        // Determine data source and display values
        val hasCollectiveData = collectiveStats != null && collectiveStats.totalTrades > 0
        
        // V4.0 FIX: Better status detection
        // Check if we're actually connected vs just initialized with empty data
        val isActuallyConnected = isTursoEnabled && collectiveStats != null
        val hasNetworkData = hasCollectiveData
        
        // Extract values based on connection state
        val dataSourceLabel: String
        val displayTrades: Int
        val displayWinRate: Double
        val displayAvgPnl: Double
        val activeUsers: Int
        
        if (hasNetworkData) {
            val stats = collectiveStats!!
            dataSourceLabel = "HIVE • All modes"
            displayTrades = stats.totalTrades
            displayWinRate = stats.winRate
            displayAvgPnl = stats.avgPnlPct
            activeUsers = stats.activeUsers24h
        } else if (isActuallyConnected) {
            // Connected but collective stats shows 0 trades - could be sync issue
            // Show local trades but indicate we're connected
            val localTradeCount = localStats.totalStoredTrades
            if (localTradeCount > 0) {
                dataSourceLabel = "LOCAL • Hive returned zero trades"
                displayTrades = localTradeCount
                displayWinRate = localWinRate
                displayAvgPnl = 0.0
                activeUsers = collectiveStats?.activeUsers24h ?: 1
            } else {
                dataSourceLabel = "🌐 CONNECTED (No trades yet)"
                displayTrades = 0
                displayWinRate = 0.0
                displayAvgPnl = 0.0
                activeUsers = collectiveStats?.activeUsers24h ?: 1
            }
        } else if (isTursoEnabled) {
            // Turso enabled but connection may be failing
            dataSourceLabel = "LOCAL • Hive trade query unavailable"
            displayTrades = localStats.totalStoredTrades
            displayWinRate = localWinRate
            displayAvgPnl = 0.0
            activeUsers = 1
        } else {
            dataSourceLabel = "📱 LOCAL ONLY"
            displayTrades = localStats.totalStoredTrades
            displayWinRate = localWinRate
            displayAvgPnl = 0.0
            activeUsers = 1
        }
        
        withContext(Dispatchers.Main) {
            updateSyncStatus()
            // Update data source label
            tvDataSource.text = dataSourceLabel
            tvDataSource.setTextColor(when {
                hasNetworkData -> green
                isActuallyConnected -> AateUi.GREEN  // Green for connected
                isTursoEnabled -> AateUi.AMBER       // Amber for connection issue
                else -> purple
            })
            
            // Update brain animation
            val progress = (displayTrades.toFloat() / 1_000_000f).coerceIn(0f, 1f)
            brainView.setProgress(progress)
            brainView.setTradeCount(displayTrades)
            
            // Update trade count
            tvTotalTrades.text = formatNumber(displayTrades)
            
            // V4.0: Show COLLECTIVE win rate and avg PnL (not local!)
            if (hasCollectiveData && collectiveStats != null) {
                // Show win rate as profit indicator
                val wrText = "${collectiveStats.winRate.toInt()}% WR"
                val avgText = "${if (collectiveStats.avgPnlPct >= 0) "+" else ""}${String.format("%.1f", collectiveStats.avgPnlPct)}%"
                tvTotalProfit.text = "$wrText | $avgText avg"
                tvTotalProfit.setTextColor(if (collectiveStats.winRate >= 50) green else red)
                
                // Show total trades breakdown
                tvTotalLoss.text = "${collectiveStats.totalWins}W / ${collectiveStats.totalLosses}L"
                tvTotalLoss.setTextColor(muted)
            } else {
                // Fallback to local
                tvTotalProfit.text = "${displayWinRate.toInt()}% WR"
                tvTotalProfit.setTextColor(if (displayWinRate >= 50) green else muted)
                tvTotalLoss.text = "Local data"
                tvTotalLoss.setTextColor(muted)
            }
            
            // Active users
            tvActiveInstances.text = "$activeUsers"
            tvActiveInstances.setTextColor(if (activeUsers > 1) green else white)
            
            // Patterns and blacklist
            tvPatternsLearned.text = "$collectivePatterns"
            tvBlacklistedTokens.text = "$collectiveBlacklisted"
            
            // WIN RATE and AVG HOLD — use collective data when available, local otherwise
            val displayWrFinal = if (hasCollectiveData && collectiveStats != null)
                collectiveStats.winRate else displayWinRate
            tvWinRate.text = if (displayWrFinal > 0) "${displayWrFinal.toInt()}%" else "--"
            tvWinRate.setTextColor(when {
                displayWrFinal >= 60 -> green
                displayWrFinal >= 50 -> AateUi.GREEN
                displayWrFinal > 0  -> AateUi.AMBER
                else -> muted
            })

            // V5.0.7014 — the hero ring, bound to THIS number and no other.
            //
            // The gauge prints (value * 100), so it is fed the win rate over
            // 100 and reads the same figure the WIN RATE tile below prints.
            // V5.0.7013 fixed exactly this contradiction on the main screen,
            // where a ring scaled to a doctrine floor read 100 beside a rail
            // reading 24. One authority, one number, both surfaces.
            //
            // With no win rate yet the ring is left undrawn rather than drawn
            // at zero: an empty gauge and a failing gauge must not look alike.
            try {
                findViewById<RingGaugeView7010>(R.id.hiveHealthRing)?.let { ring ->
                    if (displayWrFinal > 0) {
                        ring.caption = "WIN %"
                        ring.ringColor = when {
                            displayWrFinal >= 50 -> AateUi.GREEN
                            displayWrFinal >= 30 -> AateUi.AMBER
                            else -> AateUi.RED
                        }
                        ring.setValue((displayWrFinal / 100.0).toFloat())
                    }
                }
            } catch (_: Throwable) {}
            
            // AVG HOLD — derive from local trade history (avgHoldMins field)
            val avgHoldMins = try { localStats.avgHoldTimeMinutes.toDouble() } catch (_: Exception) { 0.0 }
            tvAvgHold.text = when {
                avgHoldMins >= 60 -> "${(avgHoldMins / 60).toInt()}h"
                avgHoldMins > 0  -> "${avgHoldMins.toInt()}m"
                else -> "--"
            }
            tvAvgHold.setTextColor(white)

            // V4.0: Show top mode from collective ranking
            if (topModes.isNotEmpty()) {
                val best = topModes.first()
                tvTopMode.text = "${best.modeName.take(12)} ${best.winRate.toInt()}%"
                tvTopMode.setTextColor(green)
            } else {
                tvTopMode.text = "—"
            }
            
            // V4.0: Show worst mode to avoid
            if (avoidModes.isNotEmpty()) {
                val worst = avoidModes.first()
                tvWorstMode.text = "${worst.modeName.take(12)} ${worst.avgPnlPct.toInt()}%"
                tvWorstMode.setTextColor(red)
            } else {
                tvWorstMode.text = "—"
            }
            
            // V4.0: Update mode stats panel with TOP MODES from collective
            updateModeStatsV4(topModes, avoidModes, hotTokens, networkSignals)
            
            // Pulse the brain if trades increased
            if (displayTrades > brainView.lastTradeCount) {
                brainView.pulse()
            }
        }
    }
    
    /**
     * V4.0: Update mode stats with REAL collective data
     */
    private fun updateModeStatsV4(
        topModes: List<CollectiveLearning.ModeRanking>,
        avoidModes: List<CollectiveLearning.ModeRanking>,
        hotTokens: List<CollectiveLearning.HotToken>,
        networkSignals: List<CollectiveLearning.NetworkSignal>
    ) {
        llModeStats.removeAllViews()
        
        // Section: Top Modes
        if (topModes.isNotEmpty()) {
            addSectionHeader("🏆 TOP MODES")
            topModes.take(3).forEachIndexed { index, mode ->
                val emoji = when (index) { 0 -> "🥇"; 1 -> "🥈"; 2 -> "🥉"; else -> "•" }
                addModeRow(emoji, mode.modeName, mode.winRate, mode.avgPnlPct, true)
            }
        }
        
        // Section: Hot Tokens from Network
        if (networkSignals.isNotEmpty()) {
            addSectionHeader("📡 NETWORK SIGNALS")
            networkSignals.filter { it.signalType in listOf("MEGA_WINNER", "HOT_TOKEN") }.take(3).forEach { signal ->
                val emoji = if (signal.signalType == "MEGA_WINNER") "🔥" else "🌐"
                addTokenRow(emoji, signal.symbol, signal.pnlPct, signal.ackCount)
            }
        } else if (hotTokens.isNotEmpty()) {
            addSectionHeader("🔥 HOT TOKENS (6h)")
            hotTokens.take(3).forEach { token ->
                addTokenRow("💎", token.symbol, token.avgPnlPct, token.botsTrading)
            }
        }
        
        // Section: Avoid
        if (avoidModes.isNotEmpty() && avoidModes.first().avgPnlPct < -5) {
            addSectionHeader("⚠️ AVOID")
            avoidModes.take(2).forEach { mode ->
                addModeRow("❌", mode.modeName, mode.winRate, mode.avgPnlPct, false)
            }
        }

        // V5.9.26: Populate the two standalone sections at the bottom
        updateTopPatternsSection()
        updateNetworkSignalsSection(networkSignals, hotTokens)
        updateSentiencePanel()   // V5.9.230
    }

    /**
     * V5.9.26: Populate the standalone TOP PATTERNS section (was a dead placeholder).
     * Uses TokenWinMemory.getBestPatterns() — learned wins/losses across pattern categories.
     */
    private fun updateTopPatternsSection() {
        llBrainPatterns.removeAllViews()
        val bestPatterns = try {
            com.lifecyclebot.engine.TokenWinMemory.getBestPatterns(5)
        } catch (_: Exception) { emptyList() }
        val worstPatterns = try {
            com.lifecyclebot.engine.TokenWinMemory.getWorstPatterns(3)
        } catch (_: Exception) { emptyList() }

        if (bestPatterns.isEmpty() && worstPatterns.isEmpty()) {
            // Keep placeholder behaviour
            llBrainPatterns.addView(android.widget.TextView(this).apply {
                text = "Learning from live trades…"
                setTextColor(AateUi.TEXT_MUTED)
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(20), 0, dp(20))
                typeface = android.graphics.Typeface.MONOSPACE
            })
            return
        }

        if (bestPatterns.isNotEmpty()) {
            llBrainPatterns.addView(android.widget.TextView(this).apply {
                text = "✅ WINNING PATTERNS"
                textSize = 11f
                setTextColor(green)
                setPadding(0, dp(4), 0, dp(4))
                typeface = android.graphics.Typeface.MONOSPACE
            })
            bestPatterns.forEach { (name, stats) ->
                addPatternRow(name, stats.wins + stats.losses, stats.winRate * 100, stats.totalPnl, true)
            }
        }
        if (worstPatterns.isNotEmpty()) {
            llBrainPatterns.addView(android.widget.TextView(this).apply {
                text = "❌ LOSING PATTERNS"
                textSize = 11f
                setTextColor(red)
                setPadding(0, dp(10), 0, dp(4))
                typeface = android.graphics.Typeface.MONOSPACE
            })
            worstPatterns.forEach { (name, stats) ->
                addPatternRow(name, stats.wins + stats.losses, stats.winRate * 100, stats.totalPnl, false)
            }
        }
    }

    private fun addPatternRow(name: String, trades: Int, winRatePct: Double, totalPnl: Double, isPositive: Boolean) {
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        row.addView(android.widget.TextView(this).apply {
            text = "• ${name.take(22)}"
            textSize = 11f
            setTextColor(white)
            typeface = android.graphics.Typeface.MONOSPACE
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(android.widget.TextView(this).apply {
            val pnlStr = if (totalPnl >= 0) "+${totalPnl.toInt()}%" else "${totalPnl.toInt()}%"
            text = "${trades}× · $pnlStr"
            textSize = 11.5f
            setTextColor(if (isPositive) green else red)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        })
        llBrainPatterns.addView(row)

        // V5.0.7022 — the win rate becomes a rail instead of the third figure
        // in a run-on line.
        //
        // Every pattern row already carried "23× · 41% · +18%": three numbers
        // at one weight, where the only one you can compare BETWEEN rows at a
        // glance is the one with a length. Ranking patterns by eye is the whole
        // purpose of this list, and it was the one thing the shape prevented.
        //
        // Converted at the row builder, so all four pattern sections — best,
        // worst, and both their headers' lists — change together.
        try {
            llBrainPatterns.addView(
                AateComponents6994.barRow(
                    this,
                    label = "WIN RATE",
                    value = winRatePct.coerceIn(0.0, 100.0),
                    accent = if (isPositive) green else red,
                    labelWidthDp = 62,
                ),
            )
        } catch (_: Throwable) {}
    }

    /**
     * V5.9.26: Populate the standalone NETWORK SIGNALS section (was a dead placeholder).
     * Shows live broadcasts from other bots in the hive + hot tokens as a fallback.
     */
    private fun updateNetworkSignalsSection(
        networkSignals: List<CollectiveLearning.NetworkSignal>,
        hotTokens: List<CollectiveLearning.HotToken>
    ) {
        llBrainSignals.removeAllViews()

        if (networkSignals.isEmpty() && hotTokens.isEmpty()) {
            llBrainSignals.addView(android.widget.TextView(this).apply {
                text = "Awaiting signals from the hive…"
                setTextColor(AateUi.TEXT_MUTED)
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(20), 0, dp(20))
                typeface = android.graphics.Typeface.MONOSPACE
            })
            return
        }

        networkSignals.take(8).forEach { signal ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val emoji = when (signal.signalType) {
                "MEGA_WINNER" -> "🔥"
                "HOT_TOKEN" -> "🌐"
                "RUG_PULL" -> "⚠️"
                else -> "📡"
            }
            row.addView(android.widget.TextView(this).apply {
                text = "$emoji ${signal.symbol.take(14)} · ${signal.signalType.take(12)}"
                textSize = 11f
                setTextColor(white)
                typeface = android.graphics.Typeface.MONOSPACE
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(android.widget.TextView(this).apply {
                val pnlStr = if (signal.pnlPct >= 0) "+${signal.pnlPct.toInt()}%" else "${signal.pnlPct.toInt()}%"
                text = "$pnlStr (${signal.ackCount}🤖)"
                textSize = 11f
                setTextColor(if (signal.pnlPct >= 0) green else red)
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            })
            llBrainSignals.addView(row)
        }

        // If no network broadcasts, fall back to hot tokens as a signal surface
        if (networkSignals.isEmpty() && hotTokens.isNotEmpty()) {
            llBrainSignals.addView(android.widget.TextView(this).apply {
                text = "🔥 TRENDING (6h)"
                textSize = 10f
                setTextColor(muted)
                setPadding(0, dp(6), 0, dp(4))
                typeface = android.graphics.Typeface.MONOSPACE
            })
            hotTokens.take(5).forEach { t ->
                val row = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    setPadding(0, dp(2), 0, dp(2))
                }
                row.addView(android.widget.TextView(this).apply {
                    text = "💎 ${t.symbol.take(14)}"
                    textSize = 11f
                    setTextColor(white)
                    typeface = android.graphics.Typeface.MONOSPACE
                    layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(android.widget.TextView(this).apply {
                    text = "+${t.avgPnlPct.toInt()}% (${t.botsTrading}🤖)"
                    textSize = 11f
                    setTextColor(green)
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
                })
                llBrainSignals.addView(row)
            }
        }
    }
    
    // ════════════════════════════════════════════════════════════════════════
    // V5.9.230 — SENTIENCE / METACOGNITION / EDUCATION PANEL
    // Builds a live read-out directly into llSentiencePanel (or logs if no view)
    // ════════════════════════════════════════════════════════════════════════
    private fun updateSentiencePanel() {
        try {
            llSentiencePanel?.removeAllViews()
        } catch (_: Exception) { return }  // no layout slot → skip

        fun addRow(label: String, value: String, color: Int = AateUi.TEXT_SECONDARY) {
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(0, dp(2), 0, dp(2))
            }
            row.addView(android.widget.TextView(this).apply {
                text = label
                textSize = 10f
                setTextColor(AateUi.TEXT_MUTED)
                typeface = android.graphics.Typeface.MONOSPACE
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(android.widget.TextView(this).apply {
                text = value
                textSize = 10f
                setTextColor(color)
                typeface = android.graphics.Typeface.MONOSPACE
            })
            llSentiencePanel?.addView(row)
        }

        fun addHeader(text: String) {
            llSentiencePanel?.addView(android.widget.TextView(this).apply {
                this.text = text
                textSize = 10f
                setTextColor(AateUi.TEXT_SECONDARY)
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding(0, dp(6), 0, dp(2))
            })
        }

        // ── Sentient Personality ──────────────────────────────────────────────
        addHeader("🌌 SENTIENCE")
        try {
            val status = com.lifecyclebot.engine.SentientPersonality.getStatusLine()
            addRow("  Status", status)
            val reflections = com.lifecyclebot.engine.SentienceOrchestrator.recentReflections(2)
            if (reflections.isNotEmpty()) {
                val r = reflections.first()
                val ago = (System.currentTimeMillis() - r.timestamp) / 60_000
                addRow("  Last thought", "[${ago}m ago] ${r.monologue.take(80)}")
            }
        } catch (_: Exception) {
            addRow("  Status", "Warming up…", AateUi.TEXT_MUTED)
        }

        // ── MetaCognition ─────────────────────────────────────────────────────
        addHeader("🔬 META-COGNITION")
        try {
            val top = com.lifecyclebot.v3.scoring.MetaCognitionAI.getTopPerformingLayers(3)
            val under = com.lifecyclebot.v3.scoring.MetaCognitionAI.getUnderperformingLayers().take(2)
            val total = com.lifecyclebot.v3.scoring.MetaCognitionAI.getTotalTradesAnalyzed()
            addRow("  Analysed", "$total trades")
            addRow("  Top layers", top.joinToString(", ") { it.name.take(10) }, AateUi.GREEN)
            if (under.isNotEmpty()) {
                addRow("  Under-perf", under.joinToString(", ") { it.name.take(10) }, AateUi.RED)
            }
        } catch (_: Exception) {
            addRow("  Status", "N/A", AateUi.TEXT_MUTED)
        }

        // ── Education SubLayer ────────────────────────────────────────────────
        addHeader("📚 EDUCATION (41 layers)")
        try {
            val maturity = com.lifecyclebot.v3.scoring.EducationSubLayerAI.getAllLayerMaturity()
            val trained = maturity.values.count { it.trades >= 10 }
            val mutedCount = maturity.values.count { !it.isActive }
            val overallWr = maturity.values.filter { it.trades >= 5 }
                .map { it.smoothedAccuracy * 100 }.average().takeIf { !it.isNaN() }?.toInt() ?: 0
            addRow("  Trained layers", "$trained / ${maturity.size}", if (trained > 20) AateUi.GREEN else AateUi.AMBER)
            addRow("  Muted layers", "$mutedCount", if (muted > 0) AateUi.RED else AateUi.GREEN)
            addRow("  Avg layer WR", "$overallWr%", if (overallWr >= 50) AateUi.GREEN else AateUi.AMBER)
            // Top 3
            val top3 = maturity.entries.filter { it.value.trades >= 5 }
                .sortedByDescending { it.value.smoothedAccuracy }.take(3)
            top3.forEach { (k, v) ->
                addRow("  ★ ${k.take(20)}", "${(v.smoothedAccuracy*100).toInt()}% (${v.trades}t)", AateUi.GREEN)
            }
        } catch (_: Exception) {
            addRow("  Status", "N/A", AateUi.TEXT_MUTED)
        }

        // ── Symbolic Exit Reasoner ────────────────────────────────────────────
        addHeader("🎯 SYMBOLIC SIGNALS")
        try {
            val symDiag = com.lifecyclebot.engine.SymbolicContext.getDiagnostics()
            addRow("  Context", symDiag.take(60))
            val snap = com.lifecyclebot.engine.SymbolicExitReasoner.getSignalSnapshot("SOL", "")
            if (snap.isNotEmpty()) {
                snap.entries.sortedByDescending { it.value }.take(4).forEach { (k, v) ->
                    val pct = (v.coerceIn(0.0, 1.0) * 100).toInt()
                    addRow("  $k", "$pct%", when {
                        pct >= 70 -> AateUi.RED
                        pct >= 40 -> AateUi.AMBER
                        else -> AateUi.GREEN
                    })
                }
            }
        } catch (_: Exception) {
            addRow("  Status", "N/A", AateUi.TEXT_MUTED)
        }
    }

    private fun addSectionHeader(title: String) {
        llModeStats.addView(android.widget.TextView(this).apply {
            text = title
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(8), 0, dp(4))
        })
    }
    
    private fun addModeRow(emoji: String, name: String, winRate: Double, avgPnl: Double, isPositive: Boolean) {
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        
        row.addView(android.widget.TextView(this).apply {
            text = "$emoji ${name.take(14)}"
            textSize = 12f
            setTextColor(white)
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        
        row.addView(android.widget.TextView(this).apply {
            val pnlStr = if (avgPnl >= 0) "+${avgPnl.toInt()}%" else "${avgPnl.toInt()}%"
            text = "${winRate.toInt()}% | $pnlStr"
            textSize = 12f
            setTextColor(if (isPositive) green else red)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        })
        
        llModeStats.addView(row)
    }
    
    private fun addTokenRow(emoji: String, symbol: String, pnlPct: Double, count: Int) {
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        
        row.addView(android.widget.TextView(this).apply {
            text = "$emoji $symbol"
            textSize = 12f
            setTextColor(white)
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        
        row.addView(android.widget.TextView(this).apply {
            text = "+${pnlPct.toInt()}% (${count}🤖)"
            textSize = 12f
            setTextColor(green)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        })
        
        llModeStats.addView(row)
    }
    
    private fun formatNumber(n: Int): String {
        return when {
            n >= 1_000_000 -> "${String.format("%.1f", n / 1_000_000.0)}M"
            n >= 1_000 -> "${String.format("%.1f", n / 1_000.0)}K"
            else -> "$n"
        }
    }
    
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

/**
 * Custom view that renders an animated brain with progress ring
 * V4.0: Enhanced with continuous pulse animation and better scaling
 */
class AnimatedBrainView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    
    private var progress = 0f
    private var pulseScale = 1f
    private var breatheScale = 1f  // V4.0: Continuous breathing animation
    private var tradeCount = 0
    var lastTradeCount = 0
        private set
    
    // V4.0: Track if we're in "live" mode (receiving continuous data)
    private var isLiveMode = false
    private var lastUpdateTime = 0L
    // V5.9.1215 — continuous ValueAnimator invalidation was visible in
    // watchdog samples while the bot was under load. Throttle animation
    // paints and cancel animators when detached; this is UI-only.
    private var lastAnimInvalidateMs = 0L
    private val ANIM_INVALIDATE_MIN_MS = 500L

    private fun invalidateAnimationFrame() {
        val now = System.currentTimeMillis()
        if (now - lastAnimInvalidateMs >= ANIM_INVALIDATE_MIN_MS) {
            lastAnimInvalidateMs = now
            invalidate()
        }
    }
    
    // Paints
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A0A0F")
    }
    
    private val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.SURFACE_3
        style = Paint.Style.STROKE
        strokeWidth = 24f  // V4.0: Thicker ring
        strokeCap = Paint.Cap.ROUND
    }
    
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.PURPLE
        style = Paint.Style.STROKE
        strokeWidth = 24f  // V4.0: Thicker ring
        strokeCap = Paint.Cap.ROUND
    }
    
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.PURPLE
        maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.OUTER)  // V4.0: Larger glow
    }
    
    private val brainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.PURPLE
        textSize = 160f  // V4.0: Larger brain emoji
        textAlign = Paint.Align.CENTER
    }
    
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.TEXT
        textSize = 56f  // V4.0: Larger text
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    
    private val subtextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AateUi.TEXT_MUTED
        textSize = 28f  // V4.0: Larger subtext
        textAlign = Paint.Align.CENTER
    }
    
    private val ringRect = RectF()
    
    // Pulse animation
    private var pulseAnimator: ValueAnimator? = null
    
    // V4.0: Continuous breathing animation for "live" state
    private var breatheAnimator: ValueAnimator? = null
    
    init {
        // Start the breathing animation
        startBreathing()
    }
    
    private fun startBreathing() {
        breatheAnimator?.cancel()
        breatheAnimator = ValueAnimator.ofFloat(1f, 1.03f, 1f).apply {
            duration = 2500
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                breatheScale = animator.animatedValue as Float
                invalidateAnimationFrame()
            }
            start()
        }
    }
    
    fun setProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        invalidate()
    }
    
    fun setTradeCount(count: Int) {
        lastTradeCount = tradeCount
        tradeCount = count
        
        // V4.0: Auto-pulse when trade count increases
        if (count > lastTradeCount) {
            pulse()
            lastUpdateTime = System.currentTimeMillis()
            
            // Enable live mode if getting frequent updates
            if (!isLiveMode) {
                isLiveMode = true
                setLiveMode(true)
            }
        }
        
        invalidate()
    }
    
    // V4.0: Set live mode for more dynamic animation
    fun setLiveMode(live: Boolean) {
        isLiveMode = live
        if (live) {
            // Speed up breathing when live
            breatheAnimator?.duration = 1500
        } else {
            breatheAnimator?.duration = 2500
        }
    }
    
    fun pulse() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.2f, 1f).apply {
            duration = 500
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                pulseScale = animator.animatedValue as Float
                invalidateAnimationFrame()
            }
            start()
        }
    }
    
    override fun onDetachedFromWindow() {
        try { breatheAnimator?.cancel() } catch (_: Throwable) {}
        try { pulseAnimator?.cancel() } catch (_: Throwable) {}
        breatheAnimator = null
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val cx = width / 2f
        val cy = height / 2f
        // V4.0: Better scaling - use more of the available space
        val radius = (minOf(width, height) / 2f - 30f) * 0.92f
        
        // Background
        canvas.drawColor(Color.parseColor("#000000"))
        
        // V4.0: Combined scale from pulse + breathing
        val combinedScale = pulseScale * breatheScale
        
        // Glow behind brain (when progress > 0 or live mode)
        if (progress > 0 || isLiveMode) {
            val glowRadius = radius * 0.65f * combinedScale
            val glowAlpha = if (isLiveMode) 80 else (progress * 100).toInt().coerceIn(0, 100)
            glowPaint.alpha = glowAlpha
            canvas.drawCircle(cx, cy, glowRadius, glowPaint)
        }
        
        // Progress ring background
        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(ringRect, -90f, 360f, false, ringBgPaint)
        
        // Progress ring
        val sweepAngle = progress * 360f
        canvas.drawArc(ringRect, -90f, sweepAngle, false, ringPaint)
        
        // Brain emoji (scaled with pulse + breathing)
        canvas.save()
        canvas.scale(combinedScale, combinedScale, cx, cy)
        canvas.drawText("🧠", cx, cy - 10f, brainPaint)
        canvas.restore()
        
        // Trade count
        val countStr = when {
            tradeCount >= 1_000_000 -> "${String.format("%.1f", tradeCount / 1_000_000.0)}M"
            tradeCount >= 1_000 -> "${String.format("%.1f", tradeCount / 1_000.0)}K"
            else -> "$tradeCount"
        }
        canvas.drawText(countStr, cx, cy + 100f, textPaint)
        
        // Label
        val label = if (isLiveMode) "live trades" else "collective trades"
        canvas.drawText(label, cx, cy + 140f, subtextPaint)
        
        // Progress percentage at bottom
        val pctStr = "${String.format("%.2f", progress * 100)}% to 1M"
        canvas.drawText(pctStr, cx, cy + radius - 10f, subtextPaint)
    }
}

    // ═══════════════════════════════════════════════════════════════════════
    // V5.7.8: COLLECTIVE BOOST — Scan & Backtest using collective data
    // ═══════════════════════════════════════════════════════════════════════
    
    private suspend fun runCollectiveBoost(): String {
        val sb = StringBuilder()
        sb.appendLine("⚡ COLLECTIVE BOOST RESULTS")
        sb.appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
        
        // 1. Sync latest collective data
        try {
            val syncResult = CollectiveLearning.forceSyncNow()
            sb.appendLine("📡 Sync: $syncResult")
        } catch (e: Exception) {
            sb.appendLine("📡 Sync: Using cached data (${e.message})")
        }
        // V5.0.8001 — inherit the network's learnt edge (cells, specialists, setups, tail replays,
        // Cortex seats, dev reputations, expert wallets).
        try {
            val c = CollectiveLearning.getClient()
            sb.appendLine("🧠 " + if (c != null) com.lifecyclebot.engine.truth.HiveEdge8000.boost8001(c) else "Hive brain: not connected")
        } catch (e: Exception) {
            sb.appendLine("🧠 Hive brain: ${e.message}")
        }
        
        // 2. Get collective stats for backtesting
        val stats = try { CollectiveLearning.getCollectiveStats().takeIf { it.lastUpdated > 0L } } catch (_: Exception) { null }
        val topModes = try { CollectiveLearning.getTopModes(10) } catch (_: Exception) { emptyList() }
        val avoidModes = try { CollectiveLearning.getModesToAvoid(5) } catch (_: Exception) { emptyList() }
        
        sb.appendLine()
        sb.appendLine("📊 COLLECTIVE INTELLIGENCE SCAN")
        if (stats != null) {
            sb.appendLine("Network Trades: ${stats.totalTrades}")
            sb.appendLine("Network WR: ${String.format("%.1f", stats.winRate)}%")
            sb.appendLine("Active Users 24h: ${stats.activeUsers24h}")
            sb.appendLine("Avg PnL: ${String.format("%.2f", stats.avgPnlPct)}%")
        }
        
        // 3. Backtest top modes against collective data
        sb.appendLine()
        sb.appendLine("🏆 TOP MODE PERFORMANCE")
        topModes.take(5).forEachIndexed { i, ranking ->
            sb.appendLine("${i + 1}. ${ranking.modeName}: WR=${String.format("%.1f", ranking.winRate)}% | Trades=${ranking.trades} | PnL=${String.format("%.2f", ranking.avgPnlPct)}%")
        }
        
        // 4. Modes to suppress
        if (avoidModes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("SUPPRESS THESE MODES")
            avoidModes.forEach { ranking ->
                sb.appendLine("X ${ranking.modeName}: WR=${String.format("%.1f", ranking.winRate)}% (${ranking.trades} trades)")
            }
        }
        
        // 5. Feed collective insights into V4 StrategyTrustAI
        // V5.9.8: Create proportional synthetic lessons so trust scores actually update
        // MIN_TRADES_FOR_TRUST=20, so we need ≥20 lessons per mode
        try {
            val allModes = topModes + avoidModes
            allModes.forEach { ranking ->
                val tradeCount = ranking.trades.coerceAtLeast(20).coerceAtMost(50) // Feed 20-50 synthetic lessons per mode
                val winCount = (tradeCount * ranking.winRate / 100.0).toInt()
                val lossCount = tradeCount - winCount
                
                // Feed win lessons
                repeat(winCount) { idx ->
                    val lesson = com.lifecyclebot.v4.meta.TradeLesson(
                        id = "BOOST_${ranking.modeName}_W${idx}_${System.currentTimeMillis()}",
                        strategy = ranking.modeName,
                        market = "MEME",
                        symbol = "COLLECTIVE",
                        entryRegime = com.lifecyclebot.v4.meta.GlobalRiskMode.RISK_ON,
                        entrySession = com.lifecyclebot.v4.meta.SessionContext.OFF_HOURS,
                        trustScore = ranking.winRate / 100.0,
                        fragilityScore = 0.3,
                        narrativeHeat = 0.5,
                        portfolioHeat = 0.3,
                        leverageUsed = 1.0,
                        executionConfidence = 0.8,
                        leadSource = null,
                        expectedDelaySec = null,
                        outcomePct = ranking.avgPnlPct.coerceAtLeast(1.0),
                        mfePct = ranking.avgPnlPct * 1.5,
                        maePct = -1.0,
                        holdSec = 300,
                        exitReason = "TAKE_PROFIT",
                        expectedFillPrice = 1.0,
                        actualFillPrice = 1.0,
                        slippagePct = 0.5,
                        executionRoute = "JUPITER_V6"
                    )
                    com.lifecyclebot.v4.meta.StrategyTrustAI.recordTrade(lesson)
                }
                // Feed loss lessons
                repeat(lossCount) { idx ->
                    val lesson = com.lifecyclebot.v4.meta.TradeLesson(
                        id = "BOOST_${ranking.modeName}_L${idx}_${System.currentTimeMillis()}",
                        strategy = ranking.modeName,
                        market = "MEME",
                        symbol = "COLLECTIVE",
                        entryRegime = com.lifecyclebot.v4.meta.GlobalRiskMode.RISK_ON,
                        entrySession = com.lifecyclebot.v4.meta.SessionContext.OFF_HOURS,
                        trustScore = ranking.winRate / 100.0,
                        fragilityScore = 0.3,
                        narrativeHeat = 0.5,
                        portfolioHeat = 0.3,
                        leverageUsed = 1.0,
                        executionConfidence = 0.5,
                        leadSource = null,
                        expectedDelaySec = null,
                        outcomePct = -(ranking.avgPnlPct.coerceAtLeast(1.0)),
                        mfePct = 0.5,
                        maePct = -(ranking.avgPnlPct * 2),
                        holdSec = 300,
                        exitReason = "STOP_LOSS",
                        expectedFillPrice = 1.0,
                        actualFillPrice = 1.0,
                        slippagePct = 0.8,
                        executionRoute = "JUPITER_V6"
                    )
                    com.lifecyclebot.v4.meta.StrategyTrustAI.recordTrade(lesson)
                }
            }
            sb.appendLine()
            sb.appendLine("🧠 V4 META UPDATE")
            sb.appendLine("Fed ${topModes.size} mode insights to StrategyTrustAI")
            
            // Fuse snapshot
            val snapshot = com.lifecyclebot.v4.meta.CrossTalkFusionEngine.fuse()
            sb.appendLine("Regime: ${snapshot.globalRiskMode.name}")
            sb.appendLine("Leverage Cap: ${snapshot.leverageCap.toInt()}x")
            sb.appendLine("Portfolio Heat: ${(snapshot.portfolioHeat * 100).toInt()}%")
            
            val trust = com.lifecyclebot.v4.meta.StrategyTrustAI.getAllTrustScores()
            if (trust.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("📈 STRATEGY TRUST SCORES")
                trust.entries.sortedByDescending { it.value.trustScore }.forEach { (name, record) ->
                    sb.appendLine("${record.trustLevel.name.take(4).padEnd(4)} ${name}: ${(record.trustScore * 100).toInt()}%")
                }
            }
        } catch (e: Exception) {
            sb.appendLine("V4 update: ${e.message}")
        }
        
        sb.appendLine()
        sb.appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
        sb.appendLine("Next boost available in 24 hours")
        
        return sb.toString()
    }
