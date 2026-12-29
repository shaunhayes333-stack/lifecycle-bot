package com.lifecyclebot.engine

import com.lifecyclebot.data.*
import com.lifecyclebot.engine.WhaleDetector
import com.lifecyclebot.network.*
import kotlinx.coroutines.*
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521.Frame8521

/**
 * DataOrchestrator — event-driven data layer.
 *
 * Replaces the simple poll-everything loop with a multi-source
 * real-time architecture:
 *
 *   Pump.fun WebSocket  → new token events → auto-add to watchlist + safety check
 *   Helius WebSocket    → real-time swap stream → live candle updates
 *   Birdeye OHLCV       → seed candle history on token add (100 real candles instantly)
 *   Helius Creator DAS  → dev rug history check on every new token
 *   Solscan             → dev wallet sell monitoring while in position
 *   LLM (Groq)          → deep sentiment scoring on batched social text
 *   Dexscreener         → fallback polling + pair metadata
 *
 * The poll loop still runs as a fallback but only updates tokens that
 * haven't had a WebSocket event in the last 15 seconds.
 */
class DataOrchestrator(
    private val copyTradeEngine: com.lifecyclebot.engine.CopyTradeEngine? = null,
    private val cfg: () -> BotConfig,
    private val status: BotStatus,
    private val onLog: (String, String) -> Unit,
    private val onNotify: (String, String, com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType) -> Unit,
    private val onNewTokenDetected: (mint: String, symbol: String, name: String) -> Unit,
    private val onDevSell: (mint: String, pct: Double) -> Unit,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("DataOrchestrator"))

    // ── data sources ──────────────────────────────────────────────────
    private val dex         = DexscreenerApi()
    // BirdeyeApi is lazy so it always uses the latest configured key
    private val birdeye get() = BirdeyeApi(cfg().birdeyeApiKey)
    private val devTracker  = SolscanDevTracker()
    private val llmEngine get() = LlmSentimentEngine(cfg().groqApiKey)

    private var pumpWs: PumpFunWebSocket? = null
    private var heliusWs: HeliusWebSocket? = null
    @Volatile private var heliusFocus8269: Set<String> = emptySet()
    @Volatile private var heliusFocusRotateAt8269: Long = 0L
    private var dexWs: DexScreenerWebSocket? = null  // V5.6: Real-time price feed
    private var creatorChecker: HeliusCreatorHistory? = null

    // Last WS event per mint — used to decide if polling is needed
    // V5.0.7807 — concurrent (written from OkHttp reader threads and IO coroutines;
    // a plain HashMap there can corrupt) and pruned by pruneLocalMintCaches7807.
    private val lastWsEventMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Dev wallet for each token — set on token add
    private val tokenDevWallets = java.util.concurrent.ConcurrentHashMap<String, String>()

    // ── startup ───────────────────────────────────────────────────────

    fun start() {
        // V5.0.8085 — the playbook's DATA_INCOMPLETE classifications request their missing inputs here: the next
        // shouldPoll() for the mint bypasses the 15 s socket throttle (REST price/flow/liquidity refresh) and a missing
        // candle shape re-seeds history, both off the hot path.
        com.lifecyclebot.engine.cortex.LanePlaybook7907.inputRefresher8085 = { mint, symbol, missing ->
            refreshMissingInputs8087(mint, symbol, missing)
        }
        // V5.0.9757 — a buy waiting only on trades nobody read asks for them ahead of the other pool-trade reads
        com.lifecyclebot.engine.truth.ChartDirection9607.askTrades9757 = { mint ->
            // V5.0.9760 — from its own pool on chain first; GeckoTerminal's six a minute for a coin that reader cannot take
            val now = System.currentTimeMillis()
            val inHand = status.tokens[mint]?.let { com.lifecyclebot.engine.truth.HeliusSwapCandles7819.requestTrades9760(it, now) } == true
            if (!inHand && com.lifecyclebot.network.SolanaOhlcvFeed6916.tradesDue9757(mint, now) &&
                com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint)) geckoTradesFallback8285(mint, buyWaits9757 = true)
        }
        // V5.0.9769 — a coin at its live buy, or qualified and waiting only on its own trades, has turns of its own
        com.lifecyclebot.engine.truth.ChartDirection9607.askBuying9769 = { mint ->
            val now = System.currentTimeMillis()
            // Reuse the phone's own witnessed exact-venue history as well as the provider.
            com.lifecyclebot.network.HeliusCurveTape8354.requestLocalHistory9877(mint, now)
            val inHand = status.tokens[mint]?.let { com.lifecyclebot.engine.truth.HeliusSwapCandles7819.requestTrades9760(it, now, buying9769 = true, onUnanswered = ::retryMissingBuyFlow9878) } == true
            inHand || (com.lifecyclebot.network.SolanaOhlcvFeed6916.tradesDue9757(mint, now) &&
                com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint)).also { if (it) geckoTradesFallback8285(mint, buyWaits9757 = true, qualified9878 = true) }
        }
        val c = cfg()
        // V5.0.4169 — DUPLICATE PUMP WS REMOVED.
        // BotService.kt:7242 already starts the primary PumpFunWS client.
        // DataOrchestrator was starting a SECOND connection to the same
        // wss://pumpportal.fun/api/data endpoint (PumpFunWebSocket),
        // which doubled WS bandwidth for every pump.fun create/buy/sell
        // event the bot received. Operator confirmed 281 GB of mobile
        // data in 29 days — most of which was redundant WS streaming.
        // The primary PumpFunWS path is sufficient for new-token intake;
        // BuyTradeStreamFollower / dev-wallet monitoring previously
        // bridged here re-bind to the primary WS path via BotService.
        // startPumpFunWebSocket()  // disabled in V5.0.4169
        startHeliusWebSocket(c.heliusApiKey)
        // V5.0.4169 — DexScreener WS now starts in DEMAND-ONLY mode:
        // it opens the wss firehose only when at least one token is
        // actively subscribed. Idle connection (which still received
        // the full Solana pair stream every second) is closed.
        startDexScreenerWebSocket()
        if (c.heliusApiKey.isNotBlank()) {
            creatorChecker = HeliusCreatorHistory(c.heliusApiKey)
        }
        startDevWalletMonitor()
        startSubscriptionHousekeeping7807()
        onLog("DataOrchestrator started (Helius+DexScreener WS — PumpFun handled by BotService primary)", "")
    }

    fun stop() {
        pumpWs?.disconnect()
        heliusWs?.disconnect()
        dexWs?.disconnect()
        scope.cancel()
        onLog("DataOrchestrator stopped", "")
    }

    suspend fun reconnectStreams() {
        try {
            // V5.0.7819 — a healthy Helius socket is kept (no 128-sub re-send); see reconnectIfStale7819.
            heliusWs?.reconnectIfStale7819("EXTERNAL_STREAM_RECONNECT")
            pumpWs?.disconnect();  delay(500);   pumpWs?.connect()
            dexWs?.disconnect();   delay(500);   dexWs?.connect()
        } catch (e: Exception) { onLog("Stream reconnect: ${e.message?.take(40)}", "") }
    }

    private val mtfStarted8521 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val mtfAttempts8521 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val mtfNextDue8521 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val mtfBackupAt8521 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    companion object {
        /** No observation must not acquire a successful hourly/four-hour refresh delay. Provider budgets still bind. */
        internal fun mtfRetryGap8521(frame: Frame8521, observed: Boolean): Long =
            if (observed) MultiTimeframeCharts8521.refreshGap8521(frame) else 30_000L

        /**
         * 8791: repair the missing 1m entry chart without increasing the refresh
         * worker's four-request budget. The original higher-frame-only loop left
         * a coin with an empty initial seed unable to regain closed 1m bars unless
         * another component explicitly requested history. At most two slots go
         * to held/near-decision one-minute gaps; unused slots remain available
         * for 5m/15m/1h/4h. This does not synthesize bars or waive quality.
         */
        internal fun mtfSlotSplit8791(minuteDemand: Int, total: Int = 4): Pair<Int, Int> {
            val budget = total.coerceAtLeast(0)
            val minute = minOf(minuteDemand.coerceAtLeast(0), 2, budget)
            return minute to (budget - minute)
        }

        /** A nonempty stale/open/wrong-frame response cannot hide an independent usable source. */
        internal fun mtfEligibleRows8521(rows: List<Candle>, frame: Frame8521, nowMs: Long,
                                         source: String, pool: String = ""): List<Candle> {
            val bars = MultiTimeframeCharts8521.stamp8521(rows, frame, source, pool, provider8521 = true)
                .filter { c -> MultiTimeframeCharts8521.valid8521(c, frame, nowMs) &&
                    (pool.isBlank() || com.lifecyclebot.engine.truth.CandleCoverage8284.tagOf8284(c)?.pool
                        .orEmpty().let { it.isBlank() || it == pool }) }
                .sortedByDescending { com.lifecyclebot.engine.truth.CandleCoverage8284.qualityOf8284(it).rank }
                .distinctBy { it.ts }.sortedBy { it.ts }.takeLast(frame.capacity)
            val close = bars.lastOrNull()?.let { it.ts + frame.intervalMs } ?: return emptyList()
            return if (nowMs - close in 0L..(2L * frame.intervalMs)) bars else emptyList()
        }
    }

    /** One bounded queue of real charts: held positions, near decisions, then rotating discovery rows. */
    fun startMtfRefresh() {
        if (!mtfStarted8521.compareAndSet(false, true)) return
        scope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val tokens = synchronized(status.tokens) { status.tokens.values.toList() }
                for (ts in tokens.filter { DataPipeline8191.seedPriority8191(it.mint, now) }.take(32))
                    MultiTimeframeCharts8521.refreshLocal8521(ts, now)
                val solana = tokens.filter { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(it.mint) }
                // A one-minute gap on a held or near-decision coin is urgent for
                // the pattern brains; ordinary background mints keep their
                // initial seed and can wait. Priority is captured before sort.
                val missingMinute8791 = solana.asSequence()
                    .filter { DataPipeline8191.seedPriority8191(it.mint, now) }
                    .filter { mtfDue8521(it, Frame8521.M1, now) }
                    .map { ts -> Triple(ts to Frame8521.M1,
                        if (ts.position.isOpen) 2 else 1,
                        mtfAttempts8521["${ts.mint}|1m"] ?: 0L) }
                    .toList()
                    .sortedWith(compareByDescending<Triple<Pair<TokenState, Frame8521>, Int, Long>> { it.second }.thenBy { it.third })
                val (minuteSlots8791, higherSlots8791) = mtfSlotSplit8791(missingMinute8791.size)
                val minuteJobs8791 = missingMinute8791.take(minuteSlots8791).map { it.first }
                val higherJobs8791 = solana.asSequence()
                    .flatMap { ts -> MultiTimeframeCharts8521.higherFrames8521.asSequence().map { ts to it } }
                    .filter { (ts, frame) -> mtfDue8521(ts, frame, now) }
                    // V5.0.8523 — 8522 RUNTIME_CRASH "Comparison method violates its general contract": the comparator read
                    // live state (open position, near-decision, attempt counts) that other workers change mid-sort. Keys are
                    // snapshotted once per job, so the sort sees one consistent value per element.
                    .map { (ts, frame) -> Triple(ts to frame,
                        if (ts.position.isOpen) 2 else if (DataPipeline8191.nearDecision8191(ts.mint, now)) 1 else 0,
                        mtfAttempts8521["${ts.mint}|${frame.label}"] ?: 0L) }
                    .toList()
                    .sortedWith(compareByDescending<Triple<Pair<TokenState, Frame8521>, Int, Long>> { it.second }.thenBy { it.third })
                    .take(higherSlots8791).map { it.first }
                if (minuteJobs8791.isNotEmpty())
                    PipelineHealthCollector.labelInc("CHART_M1_REPAIR_SCHEDULED_8791")
                for ((ts, frame) in minuteJobs8791 + higherJobs8791) {
                    try { refreshMtfFrame8521(ts, frame) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { PipelineHealthCollector.labelInc("CHART_MTF_REFRESH_ERROR_8521") }
                }
                delay(15_000L)
            }
        }
    }

    private fun mtfDue8521(ts: TokenState, frame: Frame8521, now: Long): Boolean {
        val age = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts, now) }
            catch (_: Throwable) { null }
        if (!MultiTimeframeCharts8521.fetchPossible8521(frame, age)) return false
        val key = "${ts.mint}|${frame.label}"
        val lastAttempt = mtfAttempts8521[key] ?: 0L
        if (now >= lastAttempt && now < (mtfNextDue8521[key] ?: 0L)) return false
        val bars = MultiTimeframeCharts8521.snapshot8521(ts, frame, now)
        val latestClosedOpen = now / frame.intervalMs * frame.intervalMs - frame.intervalMs
        return bars.size < 8 || (bars.lastOrNull()?.ts ?: 0L) < latestClosedOpen
    }

    private suspend fun refreshMtfFrame8521(ts: TokenState, frame: Frame8521) {
        val now = System.currentTimeMillis()
        MultiTimeframeCharts8521.refreshLocal8521(ts, now)
        if (!mtfDue8521(ts, frame, now)) return
        val key = "${ts.mint}|${frame.label}"
        if (!SolanaOhlcvFeed6916.claimAttemptWindow8402(mtfAttempts8521, key, now, 15_000L)) return
        var observed = false
        try {
            val priority = DataPipeline8191.seedPriority8191(ts.mint, now)
            val pool = ts.pairAddress.ifBlank { ts.lastPricePoolAddr }
            var source = "keyless_cache8521"
            var rows = mtfEligibleRows8521(SolanaOhlcvFeed6916.cachedCandles8253(ts.mint, frame.label, frame.capacity),
                frame, now, source, pool)
            // The same healthy, paced Codex source already used for one-minute setups can answer 1h and 4h.
            if (rows.isEmpty() && priority) {
                source = "codex8521"
                val response = try { com.lifecyclebot.engine.chart.ChartSources7955.codexCandles8521(ts.mint,
                    (frame.intervalMs / 60_000L).toInt(), frame.capacity, now).orEmpty() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                rows = mtfEligibleRows8521(response, frame, System.currentTimeMillis(), source)
            }
            if (rows.isEmpty()) {
                source = "keyless8521"
                val response = SolanaOhlcvFeed6916.queuedAnswer8402(ts.mint, frame.label, frame.capacity, pool,
                    attempts = 1, timeoutMs = 8_000L)
                rows = mtfEligibleRows8521(response.rows, frame, System.currentTimeMillis(), source, pool)
            }
            val birdeyeAvailable = cfg().birdeyeApiKey.isNotBlank() && !com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402
                .isAuthTerminal(com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402.Provider.BIRDEYE)
            if (rows.isEmpty() && priority && birdeyeAvailable && BirdeyeBudgetGate.canAffordScannerLane() &&
                SolanaOhlcvFeed6916.claimAttemptWindow8402(mtfBackupAt8521, ts.mint, now, 60_000L)) {
                source = "birdeye8521"
                rows = mtfEligibleRows8521(birdeye.getCandles(ts.mint, frame.label, frame.capacity),
                    frame, System.currentTimeMillis(), source)
            }
            val changed = MultiTimeframeCharts8521.install8521(ts, frame, rows, System.currentTimeMillis(), source,
                if (source.startsWith("keyless")) pool else "", provider8521 = true)
            observed = rows.isNotEmpty() && MultiTimeframeCharts8521.snapshot8521(ts, frame, System.currentTimeMillis()).isNotEmpty()
            if (changed > 0) {
                MultiTimeframeCharts8521.refreshLocal8521(ts, System.currentTimeMillis())
                PipelineHealthCollector.labelInc("CHART_MTF_${frame.label.uppercase()}_MERGED_8521")
            }
            PipelineHealthCollector.labelInc("CHART_MTF_${frame.label.uppercase()}_${if (observed) "OBSERVED" else "UNAVAILABLE"}_8521")
        } finally {
            mtfNextDue8521[key] = System.currentTimeMillis() + mtfRetryGap8521(frame, observed)
        }
    }

    // ── token management ──────────────────────────────────────────────

    /**
     * Called when a token is added to the watchlist.
     * Seeds its candle history from Birdeye immediately so the strategy
     * has real data to work with from the first poll.
     */
    fun onTokenAdded(mint: String, symbol: String) {
        scope.launch {
            // V5.0.7401 — LIVE FIRST, HISTORY SECOND.
            // The old order awaited candle enrichment before Pump/Helius
            // subscriptions. On a new launch those first seconds contain the
            // dev/bundle/buyer-acceleration signal; missing them turns an early
            // detector into a post-pump chart follower.
            pumpWs?.subscribeToken(mint)
            // V5.0.8269: Helius logsSubscribe costs credits on every busy mint. Do NOT
            // subscribe the entire firehose (8268: 634 evictions / 407s). Reserve the
            // bounded Helius slots for held and near-decision mints; PumpPortal remains
            // responsible for the bulk launch stream.
            if (DataPipeline8191.seedPriority8191(mint)) heliusWs?.subscribeToken(mint)   // V5.0.9449 — a near-decision ask carries its decision by subscribeToken's default (decisionAsk9448)
            else try { PipelineHealthCollector.labelInc("HELIUS_WS_COLD_DISCOVERY_NOT_SUBSCRIBED_8269") } catch (_: Throwable) {}

            val ts = status.tokens[mint]
            if (ts != null && ts.pairAddress.isNotBlank()) {
                dexWs?.subscribeToken(mint, ts.pairAddress)
            }
            try { PipelineHealthCollector.labelInc("LAUNCH_LIVE_STREAMS_ARMED_BEFORE_HISTORY_7401") } catch (_: Throwable) {}
            onLog("$symbol: live subscriptions requested · seeding chart history", mint)

            // Historical enrichment is confirmation. It must never delay the
            // first-minute launch tape.
            seedCandleHistory(mint, symbol)
            status.tokens[mint]?.let { MultiTimeframeCharts8521.refreshLocal8521(it, System.currentTimeMillis()) }
        }
    }

    // V5.0.7807 §ONE_SUBSCRIPTION_AUTHORITY — onTokenRemoved(mint) is deleted. It had
    // no production caller, while status.tokens is pruned from 8+ independent sites
    // (BotService, Executor, AntiChokeManager, DataPipeline, GlobalTradeRegistry), so
    // explicit eviction would be a second, racing, half-wired model. HeliusWebSocket's
    // bounded LRU (MAX_TOKEN_SUBSCRIPTIONS_7794) is the sole token-subscription
    // authority; held positions are pinned through setPinnedMintsProvider7807, and the
    // housekeeping tick below garbage-collects this class's per-mint caches.
    // Field Manual L153: launch data goes stale fastest, so held mints keep the feed.

    /**
     * V5.0.7807 — mints the risk engine must protect (canonical protective inventory:
     * open/partial with qty + funded LIVE quarantines) ∪ the in-memory book.
     */
    private fun heldMintsForSubscriptions7807(): Set<String> {
        val out = HashSet<String>()
        // V5.0.7819 — Helius is a Solana feed. Only SOLANA_TOKEN rows with a real
        // base58 mint are pinned; 5.0.7813 pinned 100 of 128 slots to stock tickers
        // and the in-memory book's cross-asset rows. Field Manual L186.
        val nonSolana7819 = HashSet<String>()
        try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807(if (RuntimeModeAuthority.isPaper()) "paper" else "live").forEach { p ->
                if (p.mint.isBlank()) return@forEach
                if (p.assetClass == com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN) out.add(p.mint) else nonSolana7819.add(p.mint)
            }
        } catch (_: Throwable) {}
        try {
            // V5.0.9722 — an old saved live row with no canonical row takes no stream slot from a coin being decided (LeftoverHold9722)
            val now9722 = System.currentTimeMillis()
            status.tokens.values.forEach { ts ->
                val pos = ts.position
                if (pos.isOpen && pos.isPaperPosition == RuntimeModeAuthority.isPaper() && (pos.isPaperPosition || LeftoverHold9722.streams9722(
                        pos.entryTime, pos.pendingVerify,
                        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasUnfinishedLive9722(ts.mint), now9722))) out.add(ts.mint)
            }
        } catch (_: Throwable) {}
        val pinned7819 = out.filterTo(HashSet()) { it !in nonSolana7819 && com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(it) }
        com.lifecyclebot.network.HeliusSubscriptionTelemetry7807.pinnedExcludedNonSolana7819 = (out + nonSolana7819).size - pinned7819.size
        return pinned7819
    }

    /**
     * V5.0.7819 — eligibility for any Helius subscription: a base58 Solana mint that
     * no canonical row classifies as STOCK/FOREX/METAL/COMMODITY/PERPS/CRYPTO_ALT.
     * (UNKNOWN is not treated as non-Solana here: a mis-tagged meme bag keeps its tape.)
     */
    private fun heliusMintEligible7819(mint: String): Boolean {
        if (!com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint)) return false
        return try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807().none { p ->
                p.mint == mint &&
                    p.assetClass != com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN &&
                    p.assetClass != com.lifecyclebot.engine.truth.AssetClass.UNKNOWN
            }
        } catch (_: Throwable) { true }
    }

    private fun startSubscriptionHousekeeping7807() {
        scope.launch {
            while (isActive) {
                delay(10_000L)
                val now = System.currentTimeMillis()
                try { rotateHeliusFocus8269(now) } catch (_: Throwable) {}
                try { heliusWs?.ensurePinnedSubscriptions7807() } catch (_: Throwable) {}
                try { pruneLocalMintCaches7807(now) } catch (_: Throwable) {}
            }
        }
    }

    /**
     * V5.0.8269 — reserve scarce Helius logs subscriptions for canonical holdings
     * and recently evaluated, near-executable candidates. Keep the same focus for
     * 90 seconds rather than replacing it with every scanner arrival. Every new
     * focus cycle explicitly releases old desired subscriptions; the socket
     * handles late ACKs and unsubscribes without resurrecting stale mints.
     */
    private fun rotateHeliusFocus8269(nowMs: Long) {
        val socket = heliusWs ?: return
        val held = heldMintsForSubscriptions7807()
        syncHeliusTape8307(held, nowMs)   // V5.0.8307 — the parsed trade tape for held + near-decision mints
        val capacity = socket.focusCapacity8269(held.size)
        val activeOld = heliusFocus8269.filter {
            it in status.tokens && it !in held && heliusMintEligible7819(it) &&
                DataPipeline8191.nearDecision8191(it, nowMs)
        }.take(capacity)
        if (nowMs < heliusFocusRotateAt8269 && activeOld.isNotEmpty()) return
        // V5.0.8307 — a migrated coin PumpPortal refuses PumpSwap data for takes a Helius slot first.
        val focus = com.lifecyclebot.network.PumpSwapTape8307.migratedFirst8307(DataPipeline8191.recentNearDecisionMints8269(capacity * 3, nowMs))
            .asSequence()
            .filter { it in status.tokens && it !in held && heliusMintEligible7819(it) }
            .take(capacity).toSet()
        socket.releaseTokens7948 { it in held || it in focus }
        for (mint in focus) socket.subscribeToken(mint, decisionEvidence8397 = true)
        heliusFocus8269 = focus
        heliusFocusRotateAt8269 = nowMs + 90_000L
        try { PipelineHealthCollector.labelInc("HELIUS_WS_FOCUS_ROTATED_8269") } catch (_: Throwable) {}
    }

    /**
     * V5.0.8307 — the Enhanced socket's parsed-transaction subscription follows held coins (always) and near-decision coins
     * (migrated first, bounded by the byte governor's width; held only past the day's Helius pace).
     */
    private fun syncHeliusTape8307(held: Set<String>, nowMs: Long) {
        try {
            val tape = com.lifecyclebot.network.PumpSwapTape8307
            val near = DataPipeline8191.recentNearDecisionMints8269(tape.TAPE_MAX_8307, nowMs)
                .filter { it in status.tokens && it !in held && heliusMintEligible7819(it) }
            val over = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overBudget8066(nowMs) } catch (_: Throwable) { false }
            // V5.0.8399 — the parsed tape is decision evidence: only the HARD day cap switches it off (HeliusCreditEconomy7881.
            // overHardBudget8399). The pro-rated pace still governs the optional DAS authority batch below.
            val tapeOver8399 = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overHardBudget8399(nowMs) } catch (_: Throwable) { false }
            // V5.0.9728 — not a second copy of trades the free node is bringing, nor a stream that brought this coin nothing
            val ask9728 = near.filter { !com.lifecyclebot.network.HeliusCurveTape8354.carriedFree9728(it, nowMs) && tape.worthStreaming9728(it, nowMs) }
            val set = tape.tapeSet8307(held, tape.migratedFirst8307(ask9728), tape.tapeWidth8307(), tapeOver8399)
            // V5.0.8399 — 5.0.8398 ran with tapeSub=NONE tapeMints=0 while 462 coins were near a decision and every lane
            // answered tape8100:NO_PRINTS. The empty set names its cause (the only way the per-mint parsed tape goes dark).
            if (set.isEmpty()) {
                val why = when {
                    tapeOver8399 -> "OVER_HARD_BUDGET"
                    near.isEmpty() && DataPipeline8191.recentNearDecisionMints8269(tape.TAPE_MAX_8307, nowMs).isEmpty() -> "NEAR0"
                    near.isEmpty() -> "NEAR_FILTERED"
                    ask9728.isEmpty() -> "NOTHING_TO_ADD_9728"
                    else -> "NON_SOLANA"
                }
                try { PipelineHealthCollector.labelInc("HELIUS_TAPE_SET_EMPTY_8399_$why") } catch (_: Throwable) {}
            }
            com.lifecyclebot.network.HeliusEnhancedWS.updateTapeAccounts8307(set, nowMs)
            tape.noteTapeSet8307(set, if (tapeOver8399) "HARD_OVER" else if (over) "PACE_OVER_TAPE_KEPT" else "OK")
            // V5.0.8354 — the program-wide bonding-curve tape: who the bot cares about, and the per-mint fallback.
            com.lifecyclebot.network.HeliusCurveTape8354.sync8354(held, near, nowMs, { m -> status.tokens.containsKey(m) }) { m -> heliusWs?.subscribeTokenState8386(m) ?: com.lifecyclebot.network.HeliusCurveTape8354.TapeState8386.Unavailable("socket_unavailable") }
            // The same coins' DAS authority facts, batched and cached (one getAssetBatch for every new mint, none while fresh).
            if (!over) com.lifecyclebot.network.HeliusDasAuthority8307.request8307(*set.toTypedArray())
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 — these maps were keyed by every mint ever seen and never shrank.
     * Time-keyed entries are dropped only once they are past the window their reader
     * uses (shouldPoll 15 s, PumpPortal priority 20 s), so behaviour is unchanged.
     */
    private fun pruneLocalMintCaches7807(now: Long) {
        lastWsEventMs.entries.removeIf { now - it.value > 60_000L }
        lastPumpPortalTradeMs7773.entries.removeIf { now - it.value > 60_000L }
        lastHeliusTradeMs8252.entries.removeIf { now - it.value > 60_000L }
        val live = HashSet<String>(status.tokens.keys)
        live.addAll(heldMintsForSubscriptions7807())
        // V5.0.7819 — the pinned set is now Solana-only; per-mint caches still cover every held row.
        try { live.addAll(com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventoryMints7807()) } catch (_: Throwable) {}
        tokenDevWallets.keys.removeIf { it !in live }
        tapeEvidenceState9685.entries.removeIf { it.key !in live && it.value.get() == 0 }
        mtfAttempts8521.keys.removeIf { it.substringBefore('|') !in live }
        mtfNextDue8521.keys.removeIf { it.substringBefore('|') !in live }
        mtfBackupAt8521.keys.removeIf { it !in live }
        synchronized(pendingTrades) { pendingTrades.keys.removeIf { it !in live } }
        dexWs?.let { d -> d.subscribedMints7807().filter { it !in live }.forEach { d.unsubscribeToken(it) } }
        // V5.0.7948 — Helius slots held by mints that left the watchlist (and whose
        // launch tape is past use) are released instead of waiting to be evicted.
        try {
            heliusWs?.releaseTokens7948 { m -> m in live || com.lifecyclebot.engine.market.LaunchTape7921.tapeInUse7948(m, now) }
        } catch (_: Throwable) {}
    }

    /**
     * Set the dev wallet for a token (from Pump.fun new token event).
     * Starts monitoring it for sells.
     */
    fun setDevWallet(mint: String, devWallet: String) {
        if (devWallet.isBlank()) return
        tokenDevWallets[mint] = devWallet
        heliusWs?.watchWallet(devWallet)
        // V5.9.357 — mirror into OperatorRegistry so OperatorFingerprintAI's
        // trade-close hook can resolve the creator without touching the scanner.
        try { OperatorRegistry.set(mint, devWallet) } catch (_: Exception) {}
    }

    // ── candle seeding ────────────────────────────────────────────────

    private val SEED_RETRY_FLOOR_MS_7809 = 2_600L
    private val SEED_JITTER_MS_7809 = 1_500L
    /** V5.0.8201 — the longest provider cooldown a first seed attempt waits out instead of returning no bars. */
    private val SEED_COOLDOWN_WAIT_MAX_MS_8201 = 15_000L

    /**
     * V5.0.7809 — one keyless OHLCV read that waits for the provider's request
     * slot instead of being declined by it, retried at most [attempts] times.
     * Retries are spaced past the feed's 2.5 s same-key coalesce window, and a
     * provider in 429/5xx cooldown ends the attempt rather than queueing behind
     * it. A provider-answered empty is negative-cached by the feed, so a retry
     * after one costs no request. Never fabricates: empty means no bars.
     */
    internal suspend fun keylessFetch7809(
        mint: String,
        timeframe: String,
        limit: Int,
        poolHint: String,
        attempts: Int,
        cached: () -> List<Candle> = { SolanaOhlcvFeed6916.cachedCandles8253(mint, timeframe, limit) },
        fetch: (() -> List<Candle>)? = null,
        slotWait: () -> SolanaOhlcvFeed6916.SlotWait7809 = { SolanaOhlcvFeed6916.providerSlotWait7809() },
    ): List<Candle> {
        if (attempts <= 0) return emptyList()
        cached().takeIf { it.isNotEmpty() }?.let { return it }
        if (fetch == null) return SolanaOhlcvFeed6916.queuedCandles8401(mint, timeframe, limit, poolHint, attempts)
        // Compatibility injection for existing deterministic provider tests; production uses the shared queue above.
        var tries = 0
        while (tries < attempts) {
            tries++
            val slot: com.lifecyclebot.network.SolanaOhlcvFeed6916.SlotWait7809 =
                slotWait()
            if (slot.cooldown) {
                // The feed owns per-provider gates. A Gecko cooldown cannot hide its cache or an independent source.
                val alternative = fetch()
                if (alternative.isNotEmpty()) return alternative
                // V5.0.8201 — a cooldown about to end is waited out once (bounded), not converted into "no bars": 5.0.8200
                // skipped 1,950 seeds on cooldown and 27% of FDG decisions deferred on DATA_INCOMPLETE. A long cooldown
                // still ends the attempt (the per-mint DataDeferFetch8180 retry owns it). Never fabricates.
                if (tries == 1 && slot.waitMs in 1L..SEED_COOLDOWN_WAIT_MAX_MS_8201) {
                    try { PipelineHealthCollector.labelInc("OHLCV_SEED_WAITED_SHORT_COOLDOWN_8201") } catch (_: Throwable) {}
                    delay(slot.waitMs + kotlin.random.Random.nextLong(0L, SEED_JITTER_MS_7809))
                    continue
                }
                try { PipelineHealthCollector.labelInc("OHLCV_SEED_SKIPPED_PROVIDER_COOLDOWN_7809") } catch (_: Throwable) {}
                return emptyList()
            }
            if (tries > 1 || slot.waitMs > 0L) {
                val floor = if (tries > 1) SEED_RETRY_FLOOR_MS_7809 else 0L
                delay(maxOf(slot.waitMs, floor) + kotlin.random.Random.nextLong(0L, SEED_JITTER_MS_7809))
            }
            val got = fetch()
            if (got.isNotEmpty()) {
                if (tries > 1) try { PipelineHealthCollector.labelInc("OHLCV_SEED_SERVED_ON_RETRY_7809") } catch (_: Throwable) {}
                return got
            }
        }
        if (attempts > 0) try { PipelineHealthCollector.labelInc("OHLCV_SEED_EMPTY_AFTER_SLOTTED_TRIES_7809_${timeframe.uppercase()}") } catch (_: Throwable) {}
        return emptyList()
    }

    /**
     * V5.0.8169 — the setup shape repair's Codex rung. 5.0.8168: the repair ended unresolved 295 times (GeckoTerminal
     * cooling, Birdeye out of budget) while Codex answered 63 of 63 chart calls. Codex one-minute candles replace only an
     * unobserved shape and only when they are themselves a valid, fresh, ordered shape (SetupHistoryRepair8168). Each
     * mint asks at most once per [SetupFeatureResolver8169.CODEX_REPAIR_GAP_MS_8169]; a resting Codex is never waited on.
     */
    private fun repairShapeFromCodex8169(ts: TokenState): Boolean {
        val r = com.lifecyclebot.engine.truth.SetupFeatureResolver8169
        if (!r.claimCodexRepair8169(ts.mint)) return false
        val bars = try { com.lifecyclebot.engine.chart.ChartSources7955.codexCandles8169(ts.mint) } catch (_: Throwable) { null }
        if (bars == null || bars.size < 3) { r.noteShapeRepair8169("codex", "none"); return false }
        val now = System.currentTimeMillis()
        val canRepair = synchronized(ts.history) { SetupHistoryRepair8168.canReplace(ts.history.toList(), bars, now) }
        val installed = canRepair && MultiTimeframeCharts8521.install8521(ts, Frame8521.M1, bars, now,
            "codex", provider8521 = true) > 0
        r.noteShapeRepair8169("codex", if (installed) "ok" else "rejected")
        if (installed) try { PipelineHealthCollector.labelInc("SETUP_SHAPE_REPAIRED_CODEX_8169") } catch (_: Throwable) {}
        return installed
    }

    private suspend fun seedCandleHistory(mint: String, symbol: String, repairShape8168: Boolean = false) {
        val ts = status.tokens[mint] ?: return
        var seeded = 0
        // V5.0.8418 — the Helius on-chain trade history (100-credit pages) is no longer asked FIRST: it is the
        // fallback after the keyless seed below came back empty (HeliusCandleGate8418). See the call after that seed.

        // V5.0.4186 — BIRDEYE = BACKUP, not primary. Operator P0 mandate:
        // "we can get the data birdeye provides free. its meant to be
        // deprioritised to basically just be a back up". This seed function
        // hits Birdeye 3-4 times per new watchlist token (1m + 5m + 15m +
        // optional 4H candles). With 500+ pump.fun firehose tokens per
        // session that's ~2,000 Birdeye calls just for seeding — the dominant
        // CU sink that pushes the daily budget past the lockdown threshold
        // and silences the bot's whole data layer. Solution: gate every
        // Birdeye seed call behind canAffordScannerLane(). When the budget
        // is tight, SKIP seeding entirely — real-time DexScreener/PumpFun WS
        // feeds will populate ts.history naturally on their first tick.
        // V5.0.6916 §KEYLESS_SEED_FIRST — the mandate quoted directly above
        // ("we can get the data birdeye provides free. its meant to be
        // deprioritised to basically just be a back up") was only half
        // implemented: Birdeye was deprioritised by BUDGET, but it was still
        // the ONLY source, so throttling it meant no candles at all. The
        // early `return` below used to end this function, so both the budget
        // throttle (BIRDEYE_SEED_SKIPPED_BUDGET=483) and the 401 key death
        // (birdeye sr=0% 4xx=60) left ts.history/history5m/history15m empty —
        // and every pattern engine needs 3-5 bars minimum
        // (MovementPatternSignal <4, HistoricalChartScanner <5,
        // SmartChartScanner <5). The whole chart-shape layer has therefore
        // been receiving zero bars, which is why it looks "untouched".
        //
        // GeckoTerminal pool OHLCV is keyless and on a host this app already
        // uses (geckoterminal sr=71%). Seed from it FIRST, unconditionally, so
        // the pattern stack is fed whether or not Birdeye is alive. Birdeye
        // then tops up only when affordable — genuinely a backup now.
        val poolHint6916 = try {
            ts.pairAddress.ifBlank { ts.lastPricePoolAddr }
        } catch (_: Throwable) { "" }
        // V5.0.8191 — held / near-decision coins ask Codex getBars first (keyed, healthy); the keyless feed and the
        // Birdeye backup follow. An ordinary new token never spends Birdeye (DataPipeline8191.seedOrder8191).
        val priority8191 = DataPipeline8191.seedPriority8191(mint)
        val codexFirst8191 = priority8191 && (if (repairShape8168) repairShapeFromCodex8169(ts) else codexSeed8191(ts))
        if (repairShape8168 && codexFirst8191) return
        var keylessSeeded6916 = 0
        try {
            // V5.0.7809 §THE_SEED_ASKED_THREE_TIMES_INSIDE_ONE_SLOT. The 1m/5m/15m
            // reads went out back to back against a 2.5 s provider gate, so 5m
            // and 15m were always declined locally, and the 1m read was declined
            // whenever any other token had seeded in the last 2.5 s — one shot
            // per token, never retried: thousands of "fetches", almost no bars.
            // The 1m read (the one TradePlan7739 needs) now waits for the slot
            // and retries a bounded number of times; 5m/15m get one slotted read
            // only when the pool answered 1m. A provider in cooldown is never
            // queued behind (Field Manual L404).
            val k1m = if (codexFirst8191) emptyList() else keylessFetch7809(mint, "1m", 120, poolHint6916, attempts = 3)
            val k1mOk7809 = k1m.size >= 2
            if (k1mOk7809) {
                val now = System.currentTimeMillis()
                val canSeed = !repairShape8168 || synchronized(ts.history) {
                    SetupHistoryRepair8168.canReplace(ts.history.toList(), k1m, now)
                }
                if (canSeed) keylessSeeded6916 += MultiTimeframeCharts8521.install8521(ts, Frame8521.M1,
                    k1m, now, "keyless", poolHint6916, provider8521 = true)
                if (repairShape8168 && keylessSeeded6916 > 0) PipelineHealthCollector.labelInc("SETUP_SHAPE_REPAIRED_KEYLESS_8168")
            }
            if (repairShape8168 && keylessSeeded6916 > 0) return
            // V5.0.8169 — a cooling or empty keyless feed hands the shape repair to Codex before the budget-gated backup.
            if (repairShape8168 && repairShapeFromCodex8169(ts)) return
            val k5m = keylessFetch7809(mint, "5m", 60, poolHint6916, attempts = if ((k1mOk7809 || codexFirst8191) && !repairShape8168) 1 else 0)
            keylessSeeded6916 += MultiTimeframeCharts8521.install8521(ts, Frame8521.M5, k5m,
                System.currentTimeMillis(), "keyless8521", poolHint6916, provider8521 = true)
            val k15m = keylessFetch7809(mint, "15m", 48, poolHint6916, attempts = if ((k1mOk7809 || codexFirst8191) && !repairShape8168) 1 else 0)
            keylessSeeded6916 += MultiTimeframeCharts8521.install8521(ts, Frame8521.M15, k15m,
                System.currentTimeMillis(), "keyless8521", poolHint6916, provider8521 = true)
            MultiTimeframeCharts8521.refreshLocal8521(ts, System.currentTimeMillis())
        } catch (_: Throwable) {}
        // V5.0.8418 — Helius history only when the free seed (and Codex) delivered nothing. Asynchronous; it never waits in
        // scanner/FDG. V5.0.8284 — no history.size < 6 shortcut: held, near-decision and hand-off mints ask; request7819
        // decides on 1 m coverage after its own free pass.
        val heliusAfterKeyless8418 = keylessSeeded6916 == 0 && !codexFirst8191
        if (heliusAfterKeyless8418) if (com.lifecyclebot.engine.truth.HeliusSwapCandles7819.priority8284(mint) > 0) try {
            com.lifecyclebot.engine.truth.HeliusSwapCandles7819.request7819(ts)
        } catch (_: Throwable) {}
        if (keylessSeeded6916 > 0) {
            seeded += keylessSeeded6916
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANDLE_SEED_KEYLESS_6916")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "CANDLE_SEED_KEYLESS_6916",
                    "mint=${mint.take(10)} symbol=$symbol bars=$keylessSeeded6916 " +
                        "h1m=${ts.history.size} h5m=${ts.history5m.size} h15m=${ts.history15m.size} " +
                        "source=geckoterminal_pool_ohlcv keyless=true " +
                        "action=pattern_stack_now_has_bars",
                )
            } catch (_: Throwable) {}
            onLog("$symbol: seeded $keylessSeeded6916 keyless candles (GeckoTerminal)", mint)
        }

        if (keylessSeeded6916 > 0) DataPipeline8191.noteSeed8191(DataPipeline8191.SRC_KEYLESS, "ok")
        // V5.0.8191 — an ordinary (not held, not near a decision) token: Codex while its per-minute share lasts, then
        // stop. Birdeye is the backup for held and near-decision coins only.
        if (!priority8191) {
            if (ts.history.size < 10 && DataPipeline8191.claimCodexOrdinary8191()) codexSeed8191(ts)
            if (ts.history.size < 10) DataPipeline8191.noteSeed8191(DataPipeline8191.SRC_BIRDEYE, "skipped_not_priority")
            return
        }

        // V5.0.6947 §REPORT_THE_REAL_REASON. This path checked the BUDGET gate
        // and never the circuit, so a permanently dead 401 key surfaced as
        // BIRDEYE_SEED_SKIPPED_BUDGET x662 in the operator snapshot — "budget
        // throttled" when the truth is "the key is dead and no budget will ever
        // fix it". A misleading reason is worse than no reason: it sends the
        // operator to raise a quota instead of rotating a credential.
        val authDead6947 = try {
            com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402
                .isAuthTerminal(com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402.Provider.BIRDEYE)
        } catch (_: Throwable) { false }
        if (authDead6947) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BIRDEYE_SEED_SKIPPED_AUTH_DEAD_6947")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "BIRDEYE_SEED_SKIPPED_AUTH_DEAD_6947",
                    "mint=${mint.take(10)} symbol=$symbol reason=birdeye_401_key_dead " +
                        "keylessBars=$keylessSeeded6916 recovery=rotate_key_in_settings " +
                        "note=not_a_budget_problem",
                )
            } catch (_: Throwable) {}
            return
        }

        val budgetOk = try {
            com.lifecyclebot.engine.BirdeyeBudgetGate.canAffordScannerLane()
        } catch (_: Throwable) { true }
        if (!budgetOk) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BIRDEYE_SEED_SKIPPED_BUDGET")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "BIRDEYE_SEED_SKIPPED_BUDGET",
                    "mint=${mint.take(10)} symbol=$symbol reason=birdeye_scanner_throttled " +
                        "keylessBars=$keylessSeeded6916 — keyless seed already ran (V5.0.6916)",
                )
            } catch (_: Throwable) {}
            onLog("$symbol: skipping Birdeye top-up (budget throttled; keyless bars=$keylessSeeded6916)", mint)
            return
        }
        // V5.0.6916 — if the keyless seed already filled every timeframe there
        // is nothing for Birdeye to add, so do not spend the CU. This is what
        // finally makes Birdeye a true backup rather than the primary.
        if (keylessSeeded6916 > 0 && ts.history.size >= 30 &&
            ts.history5m.size >= 5 && ts.history15m.size >= 5) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BIRDEYE_SEED_UNNEEDED_KEYLESS_SUFFICIENT_6916")
            } catch (_: Throwable) {}
            onLog("$symbol: keyless candles sufficient (${ts.history.size}/1m) — Birdeye not called", mint)
            return
        }

        // Seed 1m candles (primary strategy timeframe)
        // Keep the primary one-minute series intact at every token age; higher frames live separately.
        try {
            // V5.0.8191 — a timeframe another source already filled is never bought again from Birdeye.
            val candles1m = if (ts.history.size >= 10 && !repairShape8168) emptyList() else birdeye.getCandles(mint, "1m", 120)
            if (candles1m.isNotEmpty()) {
                val now = System.currentTimeMillis()
                val canSeed = !repairShape8168 || synchronized(ts.history) {
                    SetupHistoryRepair8168.canReplace(ts.history.toList(), candles1m, now)
                }
                if (canSeed) seeded += MultiTimeframeCharts8521.install8521(ts, Frame8521.M1,
                    candles1m, now, "birdeye", provider8521 = true)
                if (repairShape8168 && seeded > 0) PipelineHealthCollector.labelInc("SETUP_SHAPE_REPAIRED_BACKUP_8168")
            }
        } catch (_: Exception) {}

        if (repairShape8168) {
            if (seeded == 0) PipelineHealthCollector.labelInc("SETUP_SHAPE_REPAIR_UNRESOLVED_8168")
            return
        }

        // Missing higher frames are topped up independently, without duplicating overlapping candles.
        for (frame in listOf(Frame8521.M5, Frame8521.M15)) {
            if (MultiTimeframeCharts8521.snapshot8521(ts, frame, System.currentTimeMillis()).size >= 5) continue
            try {
                val bars = birdeye.getCandles(mint, frame.label, frame.capacity)
                seeded += MultiTimeframeCharts8521.install8521(ts, frame, bars, System.currentTimeMillis(),
                    "birdeye8521", provider8521 = true)
            } catch (_: Exception) {}
        }
        // Hourly charts are refreshed by the bounded priority queue, even with no Birdeye key or short 1m history.
        MultiTimeframeCharts8521.refreshLocal8521(ts, System.currentTimeMillis())

        if (seeded > 0)
            onLog("$symbol: seeded $seeded candles (tf=${ts.candleTimeframeMinutes}m/5m/15m)", mint)
        else
            onLog("$symbol: history top-up added no bars · live subscriptions continue", mint)
    }

    // ── Pump.fun WebSocket ────────────────────────────────────────────

    private fun startPumpFunWebSocket() {
        pumpWs = PumpFunWebSocket(
            onNewToken  = { mint, symbol, name, devWallet ->
                handleNewPumpToken(mint, symbol, name, devWallet)
            },
            onTrade     = { mint, isBuy, solAmount, wallet ->
                val safeSol = normalizeTradeSolAmount(solAmount, "pumpfun_ws", mint)
                if (safeSol != null) {
                    handlePumpTrade(mint, isBuy, safeSol, wallet)
                    // Feed into copy trade engine with canonical UI SOL only.
                    try {
                        com.lifecyclebot.engine.BotService.instance
                            ?.copyTradeEngine?.onSwapDetected(mint, wallet, safeSol, isBuy)
                    } catch (_: Exception) {}
                }
            },
            onGraduation = { mint ->
                onLog("Token graduated to Raydium: ${mint.take(12)}…", mint)
                val ts = status.tokens[mint]
                if (ts != null) {
                    // V5.0.6852 §GRADUATION_FLAG_HAD_ZERO_WRITERS — this callback KNEW the
                    // curve had completed and did nothing but log it. The canonical flag
                    // that Executor:138 uses to pick the sell route stayed false, so we
                    // kept aiming exits at the dead bonding curve. Stamp it the moment
                    // the WS says so; RouteTruthHydrator also derives it from the venue,
                    // this is just the earliest and most authoritative signal.
                    com.lifecyclebot.engine.truth.TokenFacts.markGraduated(mint, "DEX_WS_MIGRATION", ts)   // V5.0.8553 — both graduation truths, one write
                    try { PipelineHealthCollector.labelInc("GRADUATION_DETECTED_PUMP_WS") } catch (_: Throwable) {}
                    onNotify("🎓 Graduated", "${ts.symbol} moved to Raydium", com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                }
            },
            onLog = { msg -> onLog("PumpFun: $msg", "") },
        )
        pumpWs?.connect()
    }

    private fun handleNewPumpToken(mint: String, symbol: String, name: String, devWallet: String) {
        scope.launch {
            // Store dev wallet
            tokenDevWallets[mint] = devWallet
            // V5.9.357 — mirror into OperatorRegistry for trade-close lookup.
            try { OperatorRegistry.set(mint, devWallet) } catch (_: Exception) {}

            // Check creator history in background
            val creatorReport = try {
                creatorChecker?.getCreatorReport(devWallet)
            } catch (_: Exception) { null }

            val creatorRisk = creatorReport?.let {
                when {
                    it.isKnownRugger -> "⚠️ KNOWN RUGGER (${it.ruggedTokens}/${it.tokensCreated} rugged)"
                    it.rugRate > 0.3 -> "⚠️ HIGH RUG RATE (${(it.rugRate * 100).toInt()}%)"
                    else             -> "Creator: ${it.riskLevel}"
                }
            } ?: ""

            onLog("🆕 NEW: $symbol | dev=${devWallet.take(8)}… | $creatorRisk", mint)

            // Alert if known rugger — AND hard-block the mint so it can never
            // reach a LIVE buy. V5.9.1502: operator breach — "Known Rugger"
            // toasts were INFO-only and the token still flowed to live
            // execution (LarpTube/TEST live buys despite "dev has rugged Nx").
            // The known-rugger / high-rug-rate status is now a persistent veto
            // via TokenBlacklist, enforced at the final liveBuy gate.
            val isRugger = creatorReport?.isKnownRugger == true
            val highRug  = (creatorReport?.rugRate ?: 0.0) > 0.3
            if (isRugger || highRug) {
                val why = if (isRugger)
                    "KNOWN_RUGGER dev=${devWallet.take(8)} rugged=${creatorReport?.ruggedTokens}/${creatorReport?.tokensCreated}"
                else
                    "HIGH_RUG_RATE dev=${devWallet.take(8)} rate=${((creatorReport?.rugRate ?: 0.0) * 100).toInt()}%"
                try { com.lifecyclebot.engine.TokenBlacklist.block(mint, why) } catch (_: Throwable) {}
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "RUGGER_HARD_BLOCKED", "mint=${mint.take(10)} symbol=$symbol $why")
                } catch (_: Throwable) {}
                onNotify("🚨 Known Rugger", "$symbol — dev has rugged ${creatorReport?.ruggedTokens}x before · BLACKLISTED", com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.WARNING)
                // Do NOT feed a known rugger into the candidate pipeline at all.
                return@launch
            }

            // Notify the bot to consider adding this token
            onNewTokenDetected(mint, symbol, name)
        }
    }


    /**
     * V5.9.1113 — canonical trade feed amount guard. All downstream components
     * expect UI SOL. Raw lamports/micro-SOL leaks must not reach whale, copy,
     * or real-time candle volume logic.
     */
    private fun normalizeTradeSolAmount(raw: Double, source: String, mint: String): Double? {
        if (!raw.isFinite() || raw <= 0.0) return null
        val scaled = when {
            raw > 100_000.0 -> raw / 1_000_000_000.0
            raw > 10_000.0  -> raw / 1_000_000.0
            else -> raw
        }
        if (!scaled.isFinite() || scaled <= 0.0 || scaled > 1_000.0) {
            try {
                ForensicLogger.lifecycle(
                    "TRADE_SOL_AMOUNT_REJECTED",
                    "src=$source mint=${mint.take(10)} raw=$raw scaled=$scaled"
                )
            } catch (_: Throwable) {}
            return null
        }
        if (scaled != raw) {
            try {
                ForensicLogger.lifecycle(
                    "TRADE_SOL_AMOUNT_NORMALIZED",
                    "src=$source mint=${mint.take(10)} raw=$raw sol=$scaled"
                )
            } catch (_: Throwable) {}
        }
        return scaled
    }

    /**
     * V5.0.7743 — PumpPortal trade frames, routed into the consumers this class
     * already has for them: WhaleDetector's launch tape and the 8-second
     * real-time candle builder (handlePumpTrade, reachable before only from the
     * disabled startPumpFunWebSocket), and the dev-sell exit when the seller is
     * the mint's creator (OperatorRegistry, written by PumpFunWS on create).
     */
    fun onPumpPortalTrade7743(mint: String, wallet: String, solAmount: Double, isBuy: Boolean, soldFractionOfHolding: Double) {
        if (mint.isBlank()) return
        lastPumpPortalTradeMs7773[mint] = System.currentTimeMillis()
        onTapeTrade7773(mint, wallet, solAmount, isBuy, soldFractionOfHolding)
    }

    /**
     * V5.0.7773 §ONE_TAPE_TWO_FEEDS. PumpPortal's per-token trade stream needs an
     * API key funded with 0.02 SOL; the Helius websocket decodes the same pump.fun
     * TradeEvent (mint, side, SOL, wallet) on the operator's existing key. Both now
     * land here, so the launch tape, whale tracker, dev-sell exit and buy pressure
     * keep working when either feed is down. While PumpPortal delivers a mint, the
     * Helius copy of its trades is skipped so no trade is counted twice.
     */
    fun onHeliusTrade7773(mint: String, wallet: String, solAmount: Double, isBuy: Boolean) {
        if (mint.isBlank()) return
        lastHeliusTradeMs8252[mint] = System.currentTimeMillis()
        val pp = lastPumpPortalTradeMs7773[mint] ?: 0L
        if (System.currentTimeMillis() - pp < PUMPPORTAL_PRIORITY_MS_7773) return
        try { PipelineHealthCollector.labelInc("TAPE_TRADE_FROM_HELIUS_7773") } catch (_: Throwable) {}
        // Helius carries no holding size, so a dev sell's fraction is unknown (0).
        onTapeTrade7773(mint, wallet, solAmount, isBuy, 0.0)
    }

    /** Curve reserve deltas preserve the observed price; they cannot identify an executed transaction or its buyers. */
    fun onCurveTrade8252(mint: String, priceSol: Double, sol: Double, isBuy: Boolean): Boolean {
        if (mint.isBlank() || !sol.isFinite() || sol <= 0.0 || !priceSol.isFinite() || priceSol <= 0.0) return false
        val now = System.currentTimeMillis()
        val streamed = now - (lastPumpPortalTradeMs7773[mint] ?: 0L) < PUMPPORTAL_PRIORITY_MS_7773 ||
            now - (lastHeliusTradeMs8252[mint] ?: 0L) < PUMPPORTAL_PRIORITY_MS_7773
        if (streamed) {
            try { PipelineHealthCollector.labelInc("CURVE_TRADE_STREAM_COVERED_8252") } catch (_: Throwable) {}
            return false
        }
        try { com.lifecyclebot.engine.truth.TradeTape8100.note8100(mint, priceSol, sol, isBuy, now, com.lifecyclebot.engine.truth.TradeTape8100.SRC_CURVE_8169) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("TAPE_TRADE_FROM_CURVE_8252") } catch (_: Throwable) {}
        // Reserve deltas are observations, not identified executed swaps.
        // The executed tape alone supplies transaction counts and demand.
        return true
    }

    /**
     * V5.0.7819 §EVERY_REAL_PRINT_FEEDS_THE_BARS. A real executed trade price
     * (SOL per token) for a watched mint — the Helius-decoded pump.fun
     * TradeEvent here, the PumpPortal curve trade from BotService — binned at
     * its arrival time into LocalCandleSynthesis7055. Before this the tape fed
     * launch flow, whales and buy pressure but never the one-minute bars
     * TradePlan7739 reads. USD at the cached SOL/USD, the mark the rest of the
     * book uses (Field Manual L186: one basis for every source).
     */
    fun onTradePrint7819(mint: String, priceSolPerToken: Double, executed: Boolean = true) {
        if (!priceSolPerToken.isFinite() || priceSolPerToken <= 0.0) return
        // V5.0.8800 — a price far outside the coin's own recent prints sets no bar, peak or low (PrintWitness8750 consensus).
        if (!com.lifecyclebot.engine.truth.PrintWitness8750.consensusAllows8800(mint, priceSolPerToken)) {
            try { PipelineHealthCollector.labelInc("TRADE_PRINT_BAR_REFUSED_CONSENSUS_8800") } catch (_: Throwable) {}
            return
        }
        // V5.0.7921 — the launch tape keeps each launch's price path since birth.
        try { com.lifecyclebot.engine.market.LaunchTape7921.onPrice(mint, priceSolPerToken) } catch (_: Throwable) {}
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!solUsd.isFinite() || solUsd <= 0.0) return
        // V5.0.7948 — a launch's prints reach its mark tape before it is admitted,
        // so TradePlan7739 reads its bars since birth, not since admission.
        try { com.lifecyclebot.engine.truth.MarkBars7948.note7948(mint, priceSolPerToken * solUsd, System.currentTimeMillis()) } catch (_: Throwable) {}
        val ts = status.tokens[mint] ?: return
        try {
            if (executed) com.lifecyclebot.engine.truth.LocalCandleSynthesis7055.noteTrade7819(
                ts, priceSolPerToken * solUsd, ts.lastMcap, System.currentTimeMillis(),
            ) else com.lifecyclebot.engine.truth.LocalCandleSynthesis7055.note(ts, priceSolPerToken * solUsd, ts.lastMcap)
        } catch (_: Throwable) {}
    }

    private val lastPumpPortalTradeMs7773 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastHeliusTradeMs8252 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val PUMPPORTAL_PRIORITY_MS_7773 = 20_000L

    fun onValidatorTrade8506(event: com.lifecyclebot.engine.market.KineticFlow8506.Swap): Boolean {
        val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(
            event.mint, event.signature, event.buyer, event.isBuy, event.sol, 0.0, 0.0)
        if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(event.mint, key)) return false
        onTapeTrade7773(event.mint, event.buyer, event.sol, event.isBuy, 0.0)
        onTradePrint7819(event.mint, event.sol / event.qty)
        return true
    }

    private val tapeResearchDispatcher9684 = Dispatchers.IO.limitedParallelism(2) + com.lifecyclebot.engine.AllocOwner9462.of("DataOrchestratorTapeFanout")
    // 0 = idle, 1 = in-flight, 2 = dirty rerun needed (prevents lost wakeups while bounded to 1 coroutine/mint).
    private val tapeEvidenceState9685 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val whaleFanoutPermits9685 = java.util.concurrent.Semaphore(64)

    private fun onTapeTrade7773(mint: String, wallet: String, solAmount: Double, isBuy: Boolean, soldFractionOfHolding: Double) {
        // 8666: make executed buyer arrivals/volume visible BEFORE waking a waiting decision.
        // Walletless curve-snapshot inferences are ignored by BuyerFlow8666; they cannot
        // establish independent buyers or genuine executed trade volume.
        // BuyerFlow is published once by TradeTape at the signed swap boundary.
        // V5.0.7921 — the launch tape since birth (crowd, flow, heat, promotion).
        try { com.lifecyclebot.engine.market.LaunchTape7921.onTrade(mint, wallet, solAmount, isBuy) } catch (_: Throwable) {}
        // V5.0.7950 — the chart reader's buy/sell volume split and dev-sold flag.
        try {
            // V5.0.7951 review — a dev dust sale (a known fraction under 20%) is not a dump; an unknown
            // fraction (the Helius path passes 0.0) still counts.
            val dev7950 = if (!isBuy && wallet.isNotBlank() && !(soldFractionOfHolding > 0.0 && soldFractionOfHolding < 0.2)) (try { OperatorRegistry.getDevWallet(mint) } catch (_: Throwable) { null }) == wallet else false
            com.lifecyclebot.engine.chart.ChartReader7950.onTrade(mint, solAmount, isBuy, dev7950)
        } catch (_: Throwable) {}
        try { synchronized(pendingTrades) { handlePumpTrade(mint, isBuy, solAmount, wallet) } } catch (_: Throwable) {}
        try { applyTapeBuyPressure7773(mint) } catch (_: Throwable) {}
        if (!isBuy && wallet.isNotBlank()) {
            val dev = try { OperatorRegistry.getDevWallet(mint) } catch (_: Throwable) { null }
            if (dev != null && dev == wallet) {
                try {
                    PipelineHealthCollector.labelInc("DEV_SELL_FROM_TRADE_STREAM_7743")
                    ForensicLogger.lifecycle("DEV_SELL_FROM_TRADE_STREAM_7743", "mint=${mint.take(10)} soldPct=${(soldFractionOfHolding * 100).toInt()} sol=$solAmount")
                } catch (_: Throwable) {}
                try { onDevSell(mint, soldFractionOfHolding) } catch (_: Throwable) {}
            }
        }
        // V5.0.9684 / V5.0.9685 / V5.0.9690 — coalesce non-critical admission wakeups with dirty-flag rerun and race-safe cancellation recovery.
        scheduleTapeEvidenceWakeup9690(mint)
        continueWhaleFanout9690(mint, wallet, solAmount, isBuy)
    }

    internal fun scheduleTapeEvidenceWakeup9690(
        mint: String,
        targetScope: kotlinx.coroutines.CoroutineScope = scope,
        dispatcher: kotlin.coroutines.CoroutineContext = tapeResearchDispatcher9684,
        onEvidence: (String) -> Unit = { m ->
            com.lifecyclebot.engine.truth.CandidateAdmission8136.evidenceArrived8252(
                m,
                com.lifecyclebot.engine.truth.CandidateAdmission8136.TAPE_FEATURES_8252,
            )
        },
    ) {
        val state9685 = tapeEvidenceState9685.computeIfAbsent(mint) { java.util.concurrent.atomic.AtomicInteger(0) }
        if (state9685.getAndSet(2) == 0) {
            targetScope.launch(dispatcher) {
                var completedNormal = false
                try {
                    while (true) {
                        state9685.set(1)
                        try {
                            onEvidence(mint)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Throwable) {}
                        if (state9685.compareAndSet(1, 0)) {
                            completedNormal = true
                            break
                        }
                    }
                } finally {
                    val hadPendingDirty9690 = if (!completedNormal) state9685.getAndSet(0) == 2 else false
                    if (state9685.get() == 0 && tapeEvidenceState9685.size > 4_000) tapeEvidenceState9685.remove(mint, state9685)
                    if (hadPendingDirty9690 && targetScope.coroutineContext[kotlinx.coroutines.Job]?.isActive == true) {
                        scheduleTapeEvidenceWakeup9690(mint, targetScope, dispatcher, onEvidence)
                    }
                }
            }
        }
    }

    private fun continueWhaleFanout9690(mint: String, wallet: String, solAmount: Double, isBuy: Boolean) {
        val solUsd7747 = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        if (wallet.isNotBlank() && solUsd7747.isFinite() && solUsd7747 > 0.0 && solAmount * solUsd7747 >= WHALE_TRADE_MIN_USD_7747 &&
            whaleFanoutPermits9685.tryAcquire()) {
            scope.launch(tapeResearchDispatcher9684) {
                try {
                    val ts7747 = status.tokens[mint]
                    WhaleTrackerAI.recordWhaleActivity(
                        whaleAddress = wallet,
                        mint = mint,
                        symbol = ts7747?.symbol ?: mint.take(6),
                        action = if (isBuy) WhaleTrackerAI.WhaleAction.BUY else WhaleTrackerAI.WhaleAction.SELL,
                        amountSol = solAmount,
                        priceAtAction = ts7747?.lastPrice ?: 0.0,
                    )
                    PipelineHealthCollector.labelInc(if (isBuy) "WHALE_BUY_FROM_TRADE_STREAM_7747" else "WHALE_SELL_FROM_TRADE_STREAM_7747")
                } catch (_: Throwable) {}
                finally { whaleFanoutPermits9685.release() }
            }
        }
    }

    /**
     * V5.0.7773 — buy pressure from the trade tape. ts.lastBuyPressurePct was
     * written only by DexScreener (5-minute txns), so a bonding-curve launch with
     * no DexScreener pair sat at the 50.0 default and MoonshotFreshLaunchAdmission
     * declined it as NO_DEMAND_SIGNAL (744 on 5.0.7771) however hard it was being
     * bought. With 3+ trades in the last 60 s the tape's buy share is the reading.
     * Field Manual §3.4: read participation from the tape, not a default.
     */
    private fun applyTapeBuyPressure7773(mint: String) {
        val ts = status.tokens[mint] ?: return
        val flow = WhaleDetector.launchFlow7401(mint)
        val bp = WhaleDetector.tapeBuyPressure7773(flow.buyTx60s, flow.sellTx60s, flow.buySharePct) ?: return
        // V5.0.8084 — tape-measured; V5.0.8553 — executed swaps are a CHAIN fact of the store (a poll waits out the hold)
        val now8553 = System.currentTimeMillis()
        com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.BUY_PRESSURE_PCT, bp, "TAPE_FLOW_7401", com.lifecyclebot.engine.truth.TokenFacts.Rank.CHAIN, now8553)
        com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.SELL_PRESSURE_PCT, 100.0 - bp, "TAPE_FLOW_7401", com.lifecyclebot.engine.truth.TokenFacts.Rank.CHAIN, now8553)
    }

    /** V5.0.7747 — BirdeyeWhaleFeeder's MIN_VOLUME_USD_TO_CLASSIFY, the same whale bar. */
    private val WHALE_TRADE_MIN_USD_7747 = 1_000.0

    private fun handlePumpTrade(mint: String, isBuy: Boolean, solAmount: Double, wallet: String) {
        lastWsEventMs[mint] = System.currentTimeMillis()
        // V5.0.8190 — a launch not yet in the map keeps its first-minute flow (the launch window reads it on admission).
        val ts = status.tokens[mint] ?: run { WhaleDetector.recordLaunchOnly8190(mint, wallet, solAmount, isBuy); return }

        // Feed into whale detector
        WhaleDetector.recordTrade(mint, wallet, solAmount, isBuy)

        // Build a synthetic candle from the trade event for real-time updates
        updateRealtimeCandle(ts, isBuy, solAmount)
    }

    // ── Helius WebSocket ──────────────────────────────────────────────

    private fun startHeliusWebSocket(apiKey: String) {
        // V5.0.9723 — no key no longer means no coin streams: the socket then uses the free Solana node (OwnFeed9723).
        if (apiKey.isBlank()) onLog("Helius: no API key — coin streams use the free Solana node", "")
        heliusWs = HeliusWebSocket(
            apiKey            = apiKey,
            onSwap            = { mint, isBuy, solAmt, tokenAmt, wallet, sig ->
                val safeSol = normalizeTradeSolAmount(solAmt, "helius_ws", mint) ?: return@HeliusWebSocket
                val receivedMs8663 = System.currentTimeMillis()
                lastWsEventMs[mint] = receivedMs8663
                // Keep curve-inference dedupe aware of this streamed trade even
                // while the price-critical consumers below are still running.
                lastHeliusTradeMs8252[mint] = receivedMs8663
                // V5.0.7787 — a decoded pump.fun TradeEvent (wallet present) carries the
                // exact SOL and token amounts, so its executed price is a live mark for a
                // HELD position. Without the PumpPortal trade stream (no key) held curve
                // tokens were priced by polling only: riskClockNoMark=1043 /
                // riskClockStale=177 on 5.0.7783, and stops landed at -46% against a
                // -15% floor. Field Manual §7: in a fast market stale quotes cost most.
                if (wallet.isNotBlank() && tokenAmt.isFinite() && tokenAmt > 0.0) {
                    val held7787 = try { status.tokens[mint]?.position?.isOpen == true } catch (_: Throwable) { false }
                    // 8663: put the genuine executable swap in the tape FIRST.
                    // Previously copy-trading and the broad onHeliusTrade callback
                    // ran before this record, delaying early shape/flow and stops
                    // behind unrelated downstream work in the single WS worker.
                    try { com.lifecyclebot.engine.truth.ProofDataSwapTape8144.noteHelius8144(mint, sig, safeSol, tokenAmt, isBuy, lastPumpPortalTradeMs7773[mint] ?: 0L, wallet = wallet) } catch (_: Throwable) {}
                    // V5.0.7819 — the same executed price is a candidate's candle print.
                    if (!held7787) onTradePrint7819(mint, safeSol / tokenAmt)
                }
                // Keep every existing consumer, after the price-critical path.
                if (isBuy && wallet.isNotBlank()) {
                    copyTradeEngine?.onSwapDetected(mint, wallet, safeSol, isBuy = true)
                }
                onHeliusTrade7773(mint, wallet, safeSol, isBuy)
            },
            onLargeWalletMove = { wallet, mint, solAmt, isBuy ->
                // Check if this is a dev wallet selling
                val tokenMint = tokenDevWallets.entries.find { it.value == wallet }?.key
                if (tokenMint != null && !isBuy) {
                    onLog("🚨 Dev wallet move: ${wallet.take(8)}… sent ${solAmt.fmt(4)} SOL", tokenMint)
                    onNotify("🚨 Dev Activity", "Dev wallet is moving SOL — possible rug prep", com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                }
            },
            onLog = { msg -> onLog("Helius: $msg", "") },
        )
        // V5.0.7807 — held positions are subscription-priority (never the LRU victim).
        heliusWs?.setPinnedMintsProvider7807 { heldMintsForSubscriptions7807() }
        // V5.0.7819 — Helius subscriptions are for Solana mints only (Field Manual L186).
        heliusWs?.setMintEligibility7819 { m -> heliusMintEligible7819(m) }
        heliusWs?.connect()
    }

    // ── DexScreener WebSocket ─────────────────────────────────────────
    // V5.6: Real-time price feed for ALL Solana tokens (graduated + Raydium)

    private fun startDexScreenerWebSocket() {
        dexWs = DexScreenerWebSocket(
            onPriceUpdate = { mint, priceUsd, priceChange5m, priceChange1h, 
                             volume5m, volume1h, liquidity, mcap, buys5m, sells5m, txns5m ->
                lastWsEventMs[mint] = System.currentTimeMillis()
                
                val ts = synchronized(status.tokens) {
                    status.tokens.values.find { it.mint == mint }
                } ?: return@DexScreenerWebSocket

                // V5.0.6701 — PRICE + PROVENANCE ARE ONE ATOMIC FACT.
                // Before this fix the WS callback overwrote lastPrice but left the
                // previous provider's lastPriceSource/lastPricePoolAddr/lastPriceDex
                // in place. OpenPnlSanity could therefore see a new DexScreener
                // number wearing stale same-source/same-pool proof and authorize a
                // 10^6 decimal/basis jump as real PnL. Stamp the actual WS source and
                // concrete subscribed pair at the same time as the price mutation.
                val dexPair6701 = ts.pairAddress.ifBlank {
                    ts.tokenMap.poolAddress.ifBlank { ts.tokenMap.pairAddress }
                }
                val acceptedPrice8851 = com.lifecyclebot.engine.truth.TokenFacts.writePrice(ts, priceUsd, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, System.currentTimeMillis(),
                    pool = dexPair6701, dex = ts.tokenMap.dexId.ifBlank { "DEXSCREENER" })  // V5.0.8552 — the one price write
                // 8851: the local candle binner feeds both TokenState.history and MarkBars7948.
                // It used to run even on a REJECTED provider quote, inventing stage-changing
                // peaks and reversals against a newer, higher-rank chain price. Let it run
                // only after this source has won the canonical price arbitration below.
                com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.MCAP_USD, mcap, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, System.currentTimeMillis())   // V5.0.8553 — a 0 frame is no reading
                // V5.0.7807 — a WS frame without a liquidity figure carries 0.0;
                // that is DATA UNKNOWN, not a drained pool. Overwriting a real
                // reading with it fed HARD_BLOCK_ZERO_LIQUIDITY and the
                // liquidity-distress exit evidence (Field Manual L190).
                if (LiquidityDepthAI.isLiquidityEvidence7807(liquidity)) HydrationReeval8343.writeTick8345(ts, liquidity, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER)  // V5.0.8345 — a first fill resumes the deferred hand-off task
                // V5.0.8851 — the old callback unconditionally rewrote tokenMap.priceUsd with a
                // REJECTED lower-rank WS frame, while the canonical TokenFacts/TokenState mark stayed
                // at the chain price. A false divergence could then drive the wrong stage/cap decision.
                // The canonical writer above already mirrors accepted price and timestamp atomically.
                if (acceptedPrice8851) {
                    ts.tokenMap.poolAddress = dexPair6701
                    ts.tokenMap.pairAddress = ts.tokenMap.pairAddress.ifBlank { dexPair6701 }
                    ts.tokenMap.dexId = ts.lastPriceDex
                    ts.tokenMap.venue = ts.lastPriceDex
                    ts.tokenMap.updatedAtMs = ts.lastPriceUpdate
                }
                // V5.0.8084 — a 5m window with no trades is no reading: it used to overwrite a measured tape with the
                // 50/50 default. Only a counted window writes (and stamps) pressure.
                val wsAt8553 = System.currentTimeMillis()
                if (txns5m > 0) {
                    com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.BUY_PRESSURE_PCT, (buys5m.toDouble() / txns5m) * 100, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, wsAt8553)
                    // V5.9.827 — wire previously-dropped distribution + hourly signals
                    com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.SELL_PRESSURE_PCT, (sells5m.toDouble() / txns5m) * 100, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, wsAt8553)
                }
                // These changes are measured against THIS provider's price. If a stronger mark
                // rejected it, attaching its relative changes to the canonical price can also
                // falsely stage an ignition/dump. Flow counts and depth remain independent facts.
                if (acceptedPrice8851) {
                    if (priceChange5m.isFinite()) com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.CHANGE_5M_PCT, priceChange5m, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, wsAt8553)
                    if (priceChange1h.isFinite()) com.lifecyclebot.engine.truth.TokenFacts.writeSnapshot(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.CHANGE_1H_PCT, priceChange1h, "DEXSCREENER_WS", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, wsAt8553)
                }
                
                // Update volume scores in meta (copy with new values)
                ts.meta = ts.meta.copy(
                    volScore = when {
                        volume5m > 50_000 -> 90.0
                        volume5m > 20_000 -> 75.0
                        volume5m > 10_000 -> 60.0
                        volume5m > 5_000 -> 45.0
                        else -> 30.0
                    },
                    pressScore = if (txns5m > 0) (buys5m.toDouble() / txns5m) * 100 else 50.0
                )

                // V5.0.7819 — a live websocket pair price is an observed tick,
                // the same kind Executor.getActualPrice bins (WS_LIVE provenance).
                // A rejected provider quote must not appear in the candle history either: the
                // stage router reads TokenState.history, while 7948 reads the independent bars.
                if (acceptedPrice8851) try {
                    com.lifecyclebot.engine.truth.LocalCandleSynthesis7055.note(ts, ts.lastPrice, mcap)
                    PipelineHealthCollector.labelInc("ENTRY_LIVE_WS_BAR_8851")
                } catch (_: Throwable) {}

                // V5.0.7777 — feed the existing market sweep's bounded temporal
                // opportunity tape. This is local/cache-only; no network call
                // and no admission authority on the websocket hot path.
                if (acceptedPrice8851) try {
                    com.lifecyclebot.engine.market.MarketSweep7297.recordRealtime7777(
                        mint = ts.mint,
                        priceUsd = ts.lastPrice,
                        mcapUsd = mcap,
                        liquidityUsd = liquidity,
                        buyPressurePct = ts.lastBuyPressurePct,
                        priceChange5mPct = priceChange5m,
                        priceChange1hPct = priceChange1h,
                        volume5mUsd = volume5m,
                        txCount5m = txns5m, buys5m = buys5m, sells5m = sells5m,
                    )
                } catch (_: Throwable) {}
                
                // Log significant price moves
                if (kotlin.math.abs(priceChange5m) >= 10.0) {
                    val emoji = if (priceChange5m > 0) "📈" else "📉"
                    onLog("$emoji ${ts.symbol}: ${priceChange5m.toInt()}% (5m) | \$${(mcap/1000).toInt()}K mcap", mint)
                }
            },
            onLog = { msg -> onLog("DexScreener: $msg", "") },
        )
        dexWs?.connect()
    }

    // ── Real-time candle builder ──────────────────────────────────────
    // Accumulates trade events and periodically flushes to a candle

    private val pendingTrades = mutableMapOf<String, PendingCandle>()

    private data class PendingCandle(
        val startMs: Long = System.currentTimeMillis(),
        var buyVol: Double = 0.0,
        var sellVol: Double = 0.0,
        var buys: Int = 0,
        var sells: Int = 0,
        var high: Double = 0.0,   // real-time high within this candle window
        var low: Double = Double.MAX_VALUE,  // real-time low
        var open: Double = 0.0,   // price at candle open
    )

    private fun updateRealtimeCandle(ts: TokenState, isBuy: Boolean, solAmount: Double) {
        val price   = ts.lastPrice.coerceAtLeast(0.0)
        val pending = pendingTrades.getOrPut(ts.mint) {
            PendingCandle(open = price, high = price, low = price)
        }
        if (isBuy) { pending.buyVol += solAmount; pending.buys++ }
        else       { pending.sellVol += solAmount; pending.sells++ }

        // Track real-time OHLC within the candle window
        if (price > 0) {
            if (pending.open == 0.0) pending.open = price
            if (price > pending.high) pending.high = price
            if (price < pending.low || pending.low == Double.MAX_VALUE) pending.low = price
        }

        // Flush to a candle every 8 seconds (matches pollSeconds default)
        val age = System.currentTimeMillis() - pending.startMs
        if (age >= 8_000L && ts.lastPrice > 0) {
            val close = ts.lastPrice
            val candle = Candle(
                ts          = System.currentTimeMillis(),
                priceUsd    = close,
                marketCap   = ts.lastMcap,
                volumeH1    = pending.buyVol + pending.sellVol,
                volume24h   = ts.history.lastOrNull()?.volume24h ?: 0.0,
                buysH1      = pending.buys,
                sellsH1     = pending.sells,
                // Real OHLC from live trade stream
                highUsd     = pending.high.takeIf { it > 0 } ?: close,
                lowUsd      = pending.low.takeIf { it < Double.MAX_VALUE } ?: close,
                openUsd     = pending.open.takeIf { it > 0 } ?: close,
            )
            synchronized(ts.history) {
                ts.history.addLast(candle)
                if (ts.history.size > 300) ts.history.removeFirst()
                // V5.0.7402 — MomentumPredictorAI had many live consumers but
                // zero production writers. Feed it from the same normalized
                // 8-second trade candle so acceleration/coiling/accumulation
                // becomes real evidence instead of permanent NEUTRAL.
                try {
                    val txN7402 = pending.buys + pending.sells
                    val bp7402 = if (txN7402 > 0) pending.buys.toDouble() / txN7402.toDouble() * 100.0 else 50.0
                    MomentumPredictorAI.recordPricePoint(
                        mint = ts.mint,
                        symbol = ts.symbol,
                        price = close,
                        volume = pending.buyVol + pending.sellVol,
                        buyPressure = bp7402,
                        txCount = txN7402,
                    )
                    PipelineHealthCollector.labelInc("MOMENTUM_PREDICTOR_LIVE_POINT_7402")
                } catch (_: Throwable) {}
                // V5.0.6852 §SILENT_DEFAULTS_FED_THE_WHOLE_BOOK — TokenState.volatility and
                // TokenState.momentum had ZERO writers tree-wide while carrying 39 and
                // several readers respectively, every one of them a fallback:
                //   BotService:9558 `ts.volatility ?: 50.0`, MainActivity:5523/5758/5822,
                //   ToolkitSignalSheet:224 `?: 0.0`,
                //   RegimeVolatilityExecutorBridge:28-29 `?: ts.meta.volScore / momScore`.
                // So every token in the book was priced as median volatility and neutral
                // momentum: stops, TP widening and regime routing treated a 5%/hr bluechip
                // and a 400%/hr pump.fun launch identically. This is the candle series that
                // should have been feeding them all along.
                // Both are 0..100 scores, matching their meta siblings (volScore/momScore)
                // and the 50.0 "median" the readers assume.
                val recent6852 = ts.history.takeLast(12)
                if (recent6852.size >= 3) {
                    val ranges6852 = recent6852.mapNotNull { c ->
                        val p = c.priceUsd
                        if (!p.isFinite() || p <= 0.0) null else {
                            val hi = if (c.highUsd > 0.0) c.highUsd else p
                            val lo = if (c.lowUsd > 0.0) c.lowUsd else p
                            (((hi - lo) / p) * 100.0).takeIf { it.isFinite() && it >= 0.0 }
                        }
                    }
                    if (ranges6852.isNotEmpty()) {
                        // mean per-candle true range as % of price; ~5%/candle maps to the
                        // 50 midpoint the readers already treat as median, 10% saturates.
                        ts.volatility = (ranges6852.average() * 10.0).coerceIn(0.0, 100.0)
                    }
                    val first6852 = recent6852.first().priceUsd
                    val last6852 = recent6852.last().priceUsd
                    if (first6852.isFinite() && first6852 > 0.0 && last6852.isFinite() && last6852 > 0.0) {
                        // net % change across the window. V5.0.7758 — the same signed
                        // percent the pair poll writes (BotService) and every reader
                        // expects (Express >= 3, pivot >= 6); the old 50-centred score
                        // read as +50% momentum on a flat token.
                        val chg6852 = ((last6852 - first6852) / first6852) * 100.0
                        ts.momentum = chg6852.coerceIn(-100.0, 1000.0)
                    }
                }
            }
            pendingTrades[ts.mint] = PendingCandle(open = close, high = close, low = close)
        }
    }

    // ── Dev wallet sell monitor ───────────────────────────────────────

    private fun startDevWalletMonitor() {
        scope.launch {
            while (isActive) {
                delay(30_000L)  // check every 30 seconds
                val activeToken = cfg().activeToken
                val devWallet   = tokenDevWallets[activeToken] ?: continue
                val ts          = status.tokens[activeToken] ?: continue

                if (!ts.position.isOpen) continue  // only monitor when in position

                try {
                    val activity = devTracker.checkDevWallet(devWallet, activeToken)
                    if (activity != null && activity.isSelling) {
                        val pct = (activity.sellPct * 100).toInt()
                        onLog("⚠️ Dev selling: $pct% of position sold", activeToken)

                        when (activity.alertLevel) {
                            "warning", "critical" -> {
                                onNotify(
                                    "🚨 Dev Selling",
                                    "${ts.symbol}: dev sold ${pct}% of their tokens — consider exiting"
                                , com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                                onDevSell(activeToken, activity.sellPct)
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    // ── LLM sentiment scoring ─────────────────────────────────────────

    /**
     * Score a set of mention events using the LLM.
     * Falls back to null if Groq not configured.
     */
    fun scoreSentimentWithLlm(
        symbol: String,
        mint: String,
        events: List<MentionEvent>,
    ): LlmSentimentEngine.LlmSentiment? {
        return try {
            llmEngine.score(symbol, mint, events)
        } catch (_: Exception) { null }
    }

    // ── Polling fallback ──────────────────────────────────────────────

    /**
     * Should we poll this token this tick?
     * If we've had a WebSocket event in the last 15 seconds, skip polling —
     * the WS data is more current anyway.
     */
    fun shouldPoll(mint: String): Boolean {
        if (forcePoll8085.remove(mint)) {
            try { PipelineHealthCollector.labelInc("SETUP_INPUT_FORCED_POLL_8085") } catch (_: Throwable) {}
            return true
        }
        if (PendingLiveBuy8094.isPending8094(mint)) return true  // V5.0.8094 — a deferred live buy is retried next cycle
        val lastEvent = lastWsEventMs[mint] ?: return true
        val now = System.currentTimeMillis()
        if (now - lastEvent > 15_000L) return true
        // V5.0.7762 — the callers skip the whole processTokenCycle, not just the REST
        // price fetch, so a launch trading more often than every 15 s never got an
        // entry evaluation or a liquidity/mcap/flow refresh. A socket-active token is
        // now cycled at most once per 15 s instead of never.
        val last = lastWsCycleAllowedMs7762[mint] ?: 0L
        if (now - last < 15_000L) return false
        lastWsCycleAllowedMs7762[mint] = now
        if (lastWsCycleAllowedMs7762.size > 4_000) lastWsCycleAllowedMs7762.entries.removeIf { now - it.value > 600_000L }
        try { PipelineHealthCollector.labelInc("WS_ACTIVE_TOKEN_CYCLED_7762") } catch (_: Throwable) {}
        return true
    }

    /** A supervisor that yielded before running must return the poll permission it consumed.
     * The existing one-shot set retries on a regular tick; it schedules no event worker. */
    internal fun restorePollAfterCoalesced9302(mint: String) {
        forcePoll8085.add(mint)
    }

    /**
     * V5.0.8087 — each missing setup input is refreshed from its own source (8085 only re-seeded candles for
     * "shape" and forced a poll for everything else). Only the affected inputs are requested; a failed provider
     * request leaves the input unobserved (the playbook re-classifies the same candidate when fresh data lands).
     *   bp / chg / liq / mcap  -> forced REST poll on the next cycle (price, flow, liquidity)
     *   shape                  -> candle history re-seed
     *   tape / buy flow        -> trade-stream subscriptions (PumpPortal + Helius), plus the pair stream when known
     *   opp                    -> recomputed by the scanner from the refreshed poll (forced poll)
     */
    internal fun refreshMissingInputs8087(mint: String, symbol: String, missing: List<String>) {
        val keys = missing.map { it.substringBefore(':').trim().lowercase() }.toSet()
        fun lbl(k: String) { try { PipelineHealthCollector.labelInc("SETUP_INPUT_REFRESH_${k.uppercase()}_8087") } catch (_: Throwable) {} }
        // V5.0.8399 — a Crypto Universe id ("robinhood|0x…", "solana|…") is not a Solana mint: DexScreener's Solana pair
        // lane, GeckoTerminal trades, PumpPortal and the Helius tape cannot answer for it, and 5.0.8398 spent those lanes'
        // quota on such ids (CORE / CYCLIC / MOONSHOT / SHITCOIN classified robinhood|0x8c0e… DATA_INCOMPLETE on every
        // cycle). Its own chain-aware poll (forcePoll8085) still runs; the Solana sources are not asked.
        if (!com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint)) {
            forcePoll8085.add(mint)
            try { PipelineHealthCollector.labelInc("SETUP_INPUT_REFRESH_NON_SOLANA_POLL_ONLY_8399") } catch (_: Throwable) {}
            return
        }
        refreshSources8191(mint, keys)
        if (keys.any { it in POLL_INPUTS_8087 }) { forcePoll8085.add(mint); keys.filter { it in POLL_INPUTS_8087 }.forEach(::lbl) }
        if ("shape" in keys) scope.launch {
            try { seedCandleHistory(mint, symbol, repairShape8168 = true) } catch (_: Throwable) {}
            lbl("shape")
        }
        if (keys.any { it in TAPE_INPUTS_8087 }) {
            forcePoll8085.add(mint)
            scope.launch {
                try { pumpWs?.subscribeToken(mint) } catch (_: Throwable) {}
                try { heliusWs?.subscribeToken(mint, decisionAsk9448 = true) } catch (_: Throwable) {}   // V5.0.9448 — the decision's tape inputs
                try {
                    val ts = status.tokens[mint]
                    if (ts != null && ts.pairAddress.isNotBlank()) dexWs?.subscribeToken(mint, ts.pairAddress)
                } catch (_: Throwable) {}
                lbl("tape")
            }
        }
        // V5.0.8185 — holders: ask the holder client now; the forced poll stamps its answer on the next candle.
        if (HolderFetch8185.holderInput8185(keys)) { HolderFetch8185.request8185(mint); forcePoll8085.add(mint); lbl("holders") }
        val unknown = keys - POLL_INPUTS_8087 - TAPE_INPUTS_8087 - "shape" - HolderFetch8185.HOLDER_INPUTS_8185
        if (unknown.isNotEmpty()) { forcePoll8085.add(mint); lbl("other") }
    }

    /**
     * V5.0.8191 — the sources behind the refresh. A coin asking for its inputs is near a decision (Birdeye / candle
     * priority); bp / chg / shape / tape come from executed trades, so the coin joins PumpPortal's keyed trade stream
     * (pumpWs above has been null since 4169: that subscribe never reached a socket); a DexScreener pair that is
     * NOT_FETCHED or stale is fetched once a minute at most (the answer lands in PairFlow8169). Nothing is inferred.
     */
    private fun refreshSources8191(mint: String, keys: Set<String>) {
        DataPipeline8191.noteNearDecision8191(mint)
        if (keys.any { it in TRADE_FED_INPUTS_8191 }) try { PumpFunWS.watchForSetup8191(mint) } catch (_: Throwable) {}
        // V5.0.8285 — the pair fetch joins the DexScreener batch lane (30 mints per call, priority held > near decision >
        // hand-off > bulk, one pending request per mint across every lane asking) instead of one call per mint.
        if (keys.any { it in PAIR_FED_INPUTS_8191 } && DataPipeline8191.claimPairFetch8191(mint) &&
            ProviderLanes8285.enqueue8285(ProviderLanes8285.DEX_8285, ProviderLanes8285.KIND_PAIR_8285, mint, ProviderLanes8285.prioFor8285(mint))) drainPairLane8285()
        if (keys.any { it in TRADE_FED_INPUTS_8191 }) geckoTradesFallback8285(mint)
    }

    /**
     * V5.0.8285 — the DexScreener pair lane, batches of 30.
     * V5.0.8287 — superseded by DexBatchLane8287: this drained the moment a mint arrived (one-mint "batches"), shared a
     * 25 ms limiter slot with every caller, re-queued refusals up to 8 times and counted each mint throttled every time.
     * The lane now collects up to 30 mints per call on a steady cadence (<= 60 calls / min) and waits out the provider's
     * own cooldown; an answered mint still wakes the held defer that asked for it (V5.0.8252).
     */
    private fun drainPairLane8285() = DexBatchLane8287.kick8287()

    /**
     * V5.0.8285 — a held / near-decision coin missing its trade inputs with NO live print on the tape (no stream
     * delivers it) asks GeckoTerminal for its data pool's recent trades: bounded by the feed's per-mint gap and its own
     * adaptive slot, never waited on while that provider cools. The pool is the DexScreener data pool (identity kept)
     * or the token's own pair address; nothing is asked without a pool.
     */
    private fun retryMissingBuyFlow9878(mint: String) {
        if (!scope.isActive || status.tokens[mint]?.mint != mint) return
        if (!com.lifecyclebot.network.SolanaOhlcvFeed6916.tradesDue9757(mint, System.currentTimeMillis())) return
        geckoTradesFallback8285(mint, buyWaits9757 = true, qualified9878 = true)
    }

    private fun geckoTradesFallback8285(mint: String, buyWaits9757: Boolean = false, qualified9878: Boolean = false) {
        val own = ProviderLanes8285.prioFor8285(mint)
        val prio = if (buyWaits9757 && own != ProviderLanes8285.Prio8285.HELD) ProviderLanes8285.Prio8285.NEAR_DECISION else own
        if (prio != ProviderLanes8285.Prio8285.HELD && prio != ProviderLanes8285.Prio8285.NEAR_DECISION) return
        if (ProviderLanes8285.cooling8285(ProviderLanes8285.GECKO_8285)) {
            FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.THROTTLED); return
        }
        val why = try { com.lifecyclebot.engine.truth.TradeTape8100.absentWhy8169(mint) } catch (_: Throwable) { "NO_PRINTS" }
        // A recent print alone need not give readable buyer pressure. The worker checks bp again at dispatch.
        if (!com.lifecyclebot.engine.truth.BuyTradeReads9760.shouldRequestPool9878(why, buyWaits9757, qualified9878)) return
        if (tradesPool8285(mint).isBlank()) return
        ProviderLanes8285.enqueue8285(ProviderLanes8285.GECKO_8285, ProviderLanes8285.KIND_TRADES_8285, mint,
                if (prio != own || buyWaits9757 && own == ProviderLanes8285.Prio8285.NEAR_DECISION) ProviderLanes8285.Prio8285.BUY_WAITS else prio)
        // A coalesced key retains its place and can also wake an idle lane.
        wakePendingTrades()
    }

    private fun wakePendingTrades() {
        if (!scope.isActive) return
        if (!tradesLaneRunning8285.compareAndSet(false, true)) return
        scope.launch {
            val provider = ProviderLanes8285.GECKO_8285
            var reads = 0
            while (isActive) {
                if (ProviderLanes8285.pendingTotal8289() == 0 || !ProviderLanes8285.hasPendingTrades9761()) break
                val backoff = ProviderLanes8285.coolingLeftMs8287(provider)
                if (backoff == Long.MAX_VALUE) break
                if (backoff > 0L) {
                    delay(backoff)
                    continue
                }
                if (++reads > 16) break
                delay(com.lifecyclebot.network.SolanaOhlcvFeed6916.tradesShareWaitMs9757())
                if (!isActive || ProviderLanes8285.cooling8285(provider)) continue
                val m = ProviderLanes8285.drain8285(ProviderLanes8285.GECKO_8285, ProviderLanes8285.KIND_TRADES_8285, 1).firstOrNull() ?: break
                // A single fresh print may still be insufficient. Skip only a readable local
                // sample or a coin this provider has already read inside its normal gap.
                if (!com.lifecyclebot.network.SolanaOhlcvFeed6916.tradesDue9757(m, System.currentTimeMillis())) continue
                if (try { com.lifecyclebot.engine.truth.TradeTape8100.read8100(m)?.bp != null } catch (_: Exception) { false }) continue
                val taped = try { com.lifecyclebot.network.SolanaOhlcvFeed6916.fetchPoolTrades8285(m, tradesPool8285(m)) } catch (_: Throwable) { 0 }
                if (taped > 0) {
                    FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.REPAIRED)
                    // V5.0.9757 — the trades it waited for are here: the coin is checked again on them, every gate as it stands
                    try { com.lifecyclebot.engine.truth.ChartTurn9727.onTrade(m, System.currentTimeMillis()) } catch (_: Throwable) {}
                }
                delay(com.lifecyclebot.network.SolanaOhlcvFeed6916.providerSlotWait7809().waitMs.coerceIn(0L, 6_000L))
            }
        }.invokeOnCompletion { failure ->
            // Release even when cancellation beat the coroutine's first instruction.
            tradesLaneRunning8285.set(false)
            if (failure == null && scope.isActive &&
                ProviderLanes8285.coolingLeftMs8287(ProviderLanes8285.GECKO_8285) != Long.MAX_VALUE &&
                ProviderLanes8285.hasPendingTrades9761()) {
                wakePendingTrades()
            }
        }
    }

    private val tradesLaneRunning8285 = java.util.concurrent.atomic.AtomicBoolean(false)

    /** V5.0.8285 — the pool a trades fallback reads: the DexScreener data pool (identity kept), else the token's pair. */
    private fun tradesPool8285(mint: String): String =
        (try { com.lifecyclebot.network.DexPools8285.dataPool8285(mint)?.pairAddress } catch (_: Throwable) { null })
            ?: status.tokens[mint]?.pairAddress.orEmpty()

    private val TRADE_FED_INPUTS_8191 = setOf("bp", "chg", "shape", "tape", "flow", "buyers", "tx", "swaps")
    private val PAIR_FED_INPUTS_8191 = setOf("bp", "chg", "liq", "mcap", "opp", "vol")

    /** V5.0.8191 — Codex one-minute candles as a seed (not a repair): installed only into a short history. */
    private fun codexSeed8191(ts: TokenState): Boolean {
        val bars = try { com.lifecyclebot.engine.chart.ChartSources7955.codexCandles8169(ts.mint) } catch (_: Throwable) { null }
        if (bars == null || bars.size < 2) { DataPipeline8191.noteSeed8191(DataPipeline8191.SRC_CODEX, "none"); return false }
        val installed = MultiTimeframeCharts8521.install8521(ts, Frame8521.M1, bars,
            System.currentTimeMillis(), "codex", provider8521 = true) > 0
        DataPipeline8191.noteSeed8191(DataPipeline8191.SRC_CODEX, if (installed) "ok" else "unneeded")
        return installed
    }

    private val POLL_INPUTS_8087 = setOf("bp", "chg", "liq", "mcap", "opp", "vol")
    private val TAPE_INPUTS_8087 = setOf("tape", "flow", "buyers", "tx")

    private val lastWsCycleAllowedMs7762 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** V5.0.8085 — mints whose next poll must not be throttled (missing setup inputs). Bounded by the 30 s/mint request gap. */
    private val forcePoll8085 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
}

private fun Double.fmt(d: Int = 4) = "%.${d}f".format(this)
