package com.lifecyclebot.network

import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

/**
 * Helius WebSocket client — real-time Solana transaction stream.
 *
 * Uses Helius enhanced websocket which gives:
 *   - Parsed transaction data (not raw bytes)
 *   - Token swap details (amounts, prices)
 *   - Wallet activity
 *
 * Free tier: 100k credits/day. Each transaction ~1 credit.
 * Get a free API key at: https://helius.dev (takes 2 minutes)
 *
 * Endpoint: wss://mainnet.helius-rpc.com/?api-key=YOUR_KEY
 *
 * Falls back gracefully to polling if no Helius key configured.
 */
class HeliusWebSocket(
    private val apiKey: String,
    private val onSwap: (
        mint: String,
        isBuy: Boolean,
        solAmount: Double,
        tokenAmount: Double,
        walletAddress: String,
        signature: String,
    ) -> Unit,
    private val onLargeWalletMove: (
        walletAddress: String,
        mint: String,
        solAmount: Double,
        isBuy: Boolean,
    ) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val client = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        // V5.0.7948 — OkHttp fails the socket (SocketTimeoutException) when a pong
        // is not back within ONE ping interval. Under a 128-mint notification burst
        // the pong queues behind the frames, so 15 s produced 36 reconnects x ~128
        // resubscribes (4,577) in 5.0.7947. 30 s still keeps Helius's 10-minute idle
        // timer far away and detects a dead socket within a minute.
        .pingInterval(HELIUS_PING_INTERVAL_SEC_7948, TimeUnit.SECONDS)
        .build()

    // Keep user callbacks off the socket reader: ACK/pong progress must not
    // wait for downstream token processing. One ordered, bounded worker.
    private val callbacks7863 = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 30L, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(256),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "HeliusCallbacks7863").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    // V5.0.8008 — held positions' trades get their own lane: a burst of launch trades filling the
    // shared 256-slot queue used to drop a held coin's crash print (HELIUS_CALLBACK_QUEUE_FULL_7863).
    private val heldCallbacks8008 = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 30L, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(256),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "HeliusHeldCallbacks8008").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    @Volatile private var heldCache8008: Pair<Long, Set<String>> = 0L to emptySet()

    private fun isHeld8008(mint: String?): Boolean {
        if (mint.isNullOrBlank()) return false
        val now = System.currentTimeMillis()
        var c = heldCache8008
        if (now - c.first > 2_000L) {
            c = now to (try { pinnedMints7807() } catch (_: Throwable) { emptySet() })
            heldCache8008 = c
        }
        return mint in c.second
    }

    private fun dispatchCallback7863(mint: String? = null, callback: () -> Unit) {
        val socket = ws
        val pool = if (isHeld8008(mint)) heldCallbacks8008 else callbacks7863
        try {
            pool.execute {
                if (running && ws === socket) try { callback() } catch (_: Throwable) {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_CALLBACK_FAILED_7863")
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_CALLBACK_QUEUE_FULL_7863")
        }
    }

    @Volatile private var ws: WebSocket? = null
    @Volatile private var running = false
    private val idCounter = AtomicInteger(1)
    // V5.0.7794 — bounded subscription authority.
    // Runtime 5.0.7792 OOM'd inside subscribeToken after the watchlist had churned
    // tens of thousands of mints. A WebSocket subscription is a scarce live resource,
    // not a permanent historical registry. Keep only the freshest launch tape and
    // explicitly unsubscribe the oldest server-side subscription when the cap rolls.
    private companion object {
        // V5.0.7981 — 128 mention-filtered log streams moved 4.7 GB in ~3 h (5.0.7976) and the
        // process died in OkHttp's TLS reader. Held mints are pinned; 64 slots keep every hot launch.
        // V5.0.8066 — 64 -> 16: each logsSubscribe on a busy coin streams every log that mentions it; 5.0.8063 streamed
        // 6.9 GB in 16 minutes (~138k credits) and the month's Helius credits were gone. PumpPortal carries launch tape free.
        // 8666: grow the eight-slot starvation point with measured backpressure. The prior 16-slot static setting
        // OOM'd; 16 is now an absolute CEILING, not the permanent default. Start with 12 and shed to 8 whenever
        // websocket bytes / heap pressure make the old crash likely. Held mints remain pinned.
        const val MAX_TOKEN_SUBSCRIPTIONS_7794 = 16
        const val MIN_TOKEN_SUBSCRIPTIONS_8666 = 8
        const val START_TOKEN_SUBSCRIPTIONS_8666 = 12
        const val WS_LIMIT_BYTES_PER_MIN_8666 = 12_000_000L
        const val WS_GROW_BYTES_PER_MIN_8666 = 6_000_000L
        // V5.0.8096 — a stream whose first 40 frames decoded no trade is released for 30 minutes.
        const val UNDECODED_RELEASE_AFTER_8096 = 40
        const val UNDECODABLE_HOLD_MS_8096 = 30L * 60_000L
        const val MAX_WALLET_SUBSCRIPTIONS_7794 = 64
        // V5.0.7807 — a subscribe request whose ACK never arrives (dropped frame,
        // JSON-RPC error, socket died mid-flight) must not pin a request-map entry
        // and a dead desired slot forever. Field Manual L190: stale is unknown.
        const val REQUEST_ACK_TIMEOUT_MS_7807 = 60_000L
        const val MAX_PENDING_REQUESTS_7807 = 512
        const val MAX_UNSUB_DEDUPE_7807 = 512
        const val HEALTHY_INBOUND_WINDOW_MS_7819 = 120_000L
        const val HELIUS_PING_INTERVAL_SEC_7948 = 30L
        val swapBuyRegex7807 = com.lifecyclebot.engine.Rx9764.of("""Buy\s+([\d.]+)\s+tokens?\s+for\s+([\d.]+)\s+SOL""", RegexOption.IGNORE_CASE)
        val swapSellRegex7807 = com.lifecyclebot.engine.Rx9764.of("""Sell\s+([\d.]+)\s+tokens?\s+for\s+([\d.]+)\s+SOL""", RegexOption.IGNORE_CASE)
        val reconnectScheduler7803: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "AATE-HeliusWS-Reconnect").apply { isDaemon = true }
            }
    }
    @Volatile private var adaptiveTokenCap8666 = START_TOKEN_SUBSCRIPTIONS_8666
    private var minuteStart8666 = 0L
    private var minuteBytes8666 = 0L
    private var noGrowthUntil8666 = 0L
    private var minuteMinHeap8681 = 1.0

    /** Pure (V5.0.8681): the minute's lowest heap reading is the live set; with no sample yet, the current reading. */
    internal fun liveHeapFraction8681(minuteMin: Double, current: Double): Double =
        if (minuteMin.isFinite() && minuteMin in 0.0..1.0 && minuteMin < 1.0) minuteMin else current

    /** Pure backpressure decision: never exceed the old proven emergency ceiling of eight when overloaded. */
    internal fun capForLoad8666(current: Int, bytesPerMin: Long, heapFraction: Double, allowGrowth: Boolean): Int = when {
        heapFraction >= 0.72 || bytesPerMin >= WS_LIMIT_BYTES_PER_MIN_8666 -> MIN_TOKEN_SUBSCRIPTIONS_8666
        allowGrowth && heapFraction < 0.65 && bytesPerMin < WS_GROW_BYTES_PER_MIN_8666 -> (current + 2).coerceAtMost(MAX_TOKEN_SUBSCRIPTIONS_7794)
        else -> current
    }

    /** On the receive path: constant memory, one evaluation a minute; never parse a large frame twice. */
    private fun inboundLoad8666(bytes: Int, nowMs: Long): Boolean {
        synchronized(this) {
            if (minuteStart8666 == 0L) minuteStart8666 = nowMs
            minuteBytes8666 += bytes.coerceAtLeast(0).toLong()
            // V5.0.8681 — sample the heap on every frame and keep the minute's LOW: under ~3 GB/min allocation churn the
            // used heap swings 320 -> 512 MB between collections, so a single instantaneous read at the minute boundary
            // counted uncollected garbage and pinned the cap at 8 for the whole 8680 session (heapPct 75-85%). The
            // minute's minimum approximates the post-GC live set, which is what an extra subscription actually adds to.
            val rtNow = Runtime.getRuntime()
            val heapNow = (rtNow.totalMemory() - rtNow.freeMemory()).toDouble() / rtNow.maxMemory().coerceAtLeast(1L)
            if (heapNow.isFinite() && heapNow < minuteMinHeap8681) minuteMinHeap8681 = heapNow
            val elapsed = nowMs - minuteStart8666
            if (elapsed < 60_000L) return false
            val bytesPerMin = minuteBytes8666 * 60_000L / elapsed.coerceAtLeast(1L)
            minuteStart8666 = nowMs; minuteBytes8666 = 0L
            val heap = liveHeapFraction8681(minuteMinHeap8681, heapNow)
            minuteMinHeap8681 = 1.0
            val oldCap = adaptiveTokenCap8666
            val overBudget = !onFree9723 && try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.exhaustedLatched8094(nowMs) } catch (_: Throwable) { false }
            val next = if (overBudget) MIN_TOKEN_SUBSCRIPTIONS_8666 else capForLoad8666(oldCap, bytesPerMin, heap, nowMs >= noGrowthUntil8666)
            adaptiveTokenCap8666 = next
            HeliusSubscriptionTelemetry7807.cap8666 = next
            HeliusSubscriptionTelemetry7807.bytesPerMin8666 = bytesPerMin
            HeliusSubscriptionTelemetry7807.heapPct8666 = (heap * 100.0).toInt()
            if (next < oldCap) {
                noGrowthUntil8666 = nowMs + 5L * 60_000L
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_SUB_BACKPRESSURE_8666") } catch (_: Throwable) {}
            } else if (next > oldCap) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_SUB_GROWN_8666") } catch (_: Throwable) {}
            }
            return next < oldCap
        }
    }

    // V5.0.9390 — from 3 GB (DataBudget9369.streamsHeld9390) the open per-mint log streams are cut to the held positions', once a minute
    @Volatile private var heldTrimAt9390 = 0L
    private fun trimToHeldIfDue9390(nowMs: Long) {
        if (nowMs - heldTrimAt9390 < 60_000L) return
        heldTrimAt9390 = nowMs
        if (!DataBudget9369.streamsHeld9390(nowMs)) return
        val removed = ArrayList<Pair<String, Int?>>()
        val pinned = pinnedMints7807()
        synchronized(subscriptions) {
            val iter = subscriptions.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key in pinned) continue
                subscriptionStartedAt.remove(entry.key)
                removed.add(entry.key to entry.value)
                iter.remove()
            }
        }
        for ((mint, serverId) in removed) {
            decisionTape8397.release(mint)
            subscriptionToMint7765.entries.removeIf { it.value == mint }
            serverId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        }
        if (removed.isNotEmpty()) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_TRIMMED_TO_HELD_9390") } catch (_: Throwable) {}
    }

    /** V5.0.9515 — a stream slot's rank for [mint] now (GradStream9447.slotRank9515); held mints never reach this. */
    private fun slotRankOf9515(mint: String, nowMs: Long): Int {
        val grad = try { PumpFunWS.pumpSwapMint8307(mint) } catch (_: Throwable) { false }
        val near = try { com.lifecyclebot.engine.DataPipeline8191.seedPriority8191(mint, nowMs) } catch (_: Throwable) { false }
        val promoted = try { com.lifecyclebot.engine.market.LaunchTape7921.promoted(mint) } catch (_: Throwable) { false }
        return GradStream9447.slotRank9515(false, grad, near, promoted)
    }

    // V5.0.9515 — once a minute, a graduated coin's stream that is past its observation lease and neither held nor near a
    //    decision (GradStream9447.releasable9515) is released, so the slot it took by rank goes back. V5.0.9728 — so is any stream
    //    whose trades the free node is bringing (HeliusCurveTape8354.carriedFree9728).
    @Volatile private var gradReleaseAt9515 = 0L
    private fun releaseGraduatedIfDue9515(nowMs: Long) {
        if (nowMs - gradReleaseAt9515 < 60_000L) return
        gradReleaseAt9515 = nowMs
        val removed = ArrayList<Pair<String, Int?>>()
        var graduated9728 = 0
        val pinned = pinnedMints7807()
        synchronized(subscriptions) {
            val iter = subscriptions.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                val m = entry.key
                if (m in pinned) continue
                val copy9728 = HeliusCurveTape8354.carriedFree9728(m, nowMs)
                if (!copy9728) {
                    if (observationLeaseActive(subscriptionStartedAt[m], nowMs)) continue
                    val grad = try { PumpFunWS.pumpSwapMint8307(m) } catch (_: Throwable) { false }
                    if (!grad) continue
                    val near = try { com.lifecyclebot.engine.DataPipeline8191.seedPriority8191(m, nowMs) } catch (_: Throwable) { true }
                    if (!GradStream9447.releasable9515(grad, near)) continue
                    graduated9728++
                }
                subscriptionStartedAt.remove(m)
                removed.add(m to entry.value)
                iter.remove()
            }
        }
        for ((mint, serverId) in removed) {
            decisionTape8397.release(mint)
            subscriptionToMint7765.entries.removeIf { it.value == mint }
            serverId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        }
        GradStream9447.noteReleased9515(graduated9728)
        if (removed.isNotEmpty()) publishGauges7807()
    }

    private fun trimSubscriptions8666() {
        val removed = ArrayList<Pair<String, Int?>>()
        val pinned = pinnedMints7807()
        synchronized(subscriptions) {
            val iter = subscriptions.entries.iterator()
            while (subscriptions.size > adaptiveTokenCap8666 && iter.hasNext()) {
                val entry = iter.next()
                if (entry.key in pinned) continue
                subscriptionStartedAt.remove(entry.key)
                removed.add(entry.key to entry.value)
                iter.remove()
            }
        }
        for ((mint, serverId) in removed) {
            decisionTape8397.release(mint)
            subscriptionToMint7765.entries.removeIf { it.value == mint }
            serverId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        }
        if (removed.isNotEmpty()) publishGauges7807()
    }
    /** V5.0.8269: reserve held slots and leave headroom for one urgent discovery promotion. */
    fun focusCapacity8269(pinnedHeldCount: Int): Int =
        (adaptiveTokenCap8666 - pinnedHeldCount.coerceAtLeast(0)).coerceIn(0, (adaptiveTokenCap8666 - 2).coerceAtLeast(0))

    // Desired membership and server subscription identity are distinct.
    // null means the mint is desired but the current socket has not ACKed it yet.
    private val subscriptions = java.util.LinkedHashMap<String, Int?>(256, 0.75f, true)
    private val watchedWallets = java.util.LinkedHashSet<String>()
    private val requestToWallet7803 = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val subscriptionToWallet7803 = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val walletServerSubscription7803 = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val reconnectScheduled7803 = AtomicBoolean(false)
    // V5.0.7807 — request id -> send time, for both token and wallet requests.
    private val requestSentAtMs7807 = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    // V5.0.7807 — "method:serverId" already unsubscribed on this socket, so an
    // in-flight notification for an evicted sub does not trigger a second send.
    private val recentUnsubscribed7807 = java.util.LinkedHashSet<String>()
    // V5.0.7807 — held positions are subscription-priority. The caller (DataOrchestrator)
    // supplies the held-mint set from canonical position truth; those mints are never
    // the LRU victim, discovery mints are. Field Manual L153: stale launch data costs most.
    @Volatile private var pinnedMintsProvider7807: (() -> Set<String>)? = null
    // V5.0.7819 — Helius is a Solana feed. The owner (DataOrchestrator) supplies the
    // eligibility test (base58 Solana mint AND not a STOCK/FX/METAL/COMMODITY/PERPS/
    // CRYPTO_ALT canonical row). Runtime 5.0.7813 pinned 100 of 128 slots to stock
    // tickers (SPOT, KO, UNH): each logsSubscribe was a JSON-RPC error, released,
    // re-armed 10 s later, and evicted a real meme mint every time (evictions=3214).
    // Field Manual L186: every data source must refer to the same asset and market.
    @Volatile private var mintEligibility7819: ((String) -> Boolean)? = null
    // V5.0.7819 — liveness of the CURRENT socket, so an external "reconnect streams"
    // request does not tear down a healthy subscription set (Field Manual L240).
    @Volatile private var openSocket7819: WebSocket? = null
    @Volatile private var lastInboundMs7819: Long = 0L
    @Volatile private var everOpened7819 = false
    // V5.0.7819 — the socket disconnect() closed on purpose; its close/failure
    // callbacks are not a reconnect cause and must not trip the circuit breaker.
    @Volatile private var clientClosedSocket7819: WebSocket? = null
    private var reconnectDelay = 2_000L
    private val networkRetry = NetworkRetry("HeliusWS", maxRetries = 5, baseDelayMs = 2_000L, maxDelayMs = 30_000L, failureThreshold = 3, openDurationMs = 120_000L)
    private val freeRetry9875 = NetworkRetry("FreeCoinWS", failureThreshold = 3, openDurationMs = 120_000L)
    private val alternateRetry9875 = NetworkRetry("PublicCoinWS", failureThreshold = 3, openDurationMs = 120_000L)
    private val recovery9875 = CoinSocketRecovery9875()
    private val socketGeneration9875 = java.util.concurrent.atomic.AtomicLong()
    private fun useFree9875(nowMs: Long) = OwnFeed9723.useFree(apiKey, nowMs) || recovery9875.trial(nowMs)
    private fun retryFor9875(free: Boolean, url: String): NetworkRetry =
        if (!free) networkRetry else if (url == CoinSocketRecovery9875.PUBLICNODE) alternateRetry9875 else freeRetry9875
    private fun selectedRetry9875(nowMs: Long): NetworkRetry =
        retryFor9875(useFree9875(nowMs), recovery9875.freeEndpoint(nowMs, OwnFeed9723.SOCKET_URL))

    // An HTTP 429 on the WebSocket handshake is a provider credit/quota refusal, not a
    // dropped mobile connection. Keep this deadline across network-change reconnects;
    // otherwise reconnectIfStale7819 tears down the wait and hammers the same quota.
    @Volatile private var quotaRetryAfterMs8790 = 0L
    private var consecutiveQuota4298790 = 0

    /** Pure provider-quota retry policy. A valid Retry-After is a minimum, not a substitute for backoff. */
    internal fun quotaWaitMs8790(consecutive429: Int, retryAfterSeconds: Long?): Long {
        val exponent = (consecutive429 - 1).coerceIn(0, 4)
        val escalatingMs = (60_000L shl exponent).coerceAtMost(900_000L)
        val headerMs = (retryAfterSeconds ?: 0L).coerceIn(0L, 3_600L) * 1_000L
        return maxOf(escalatingMs, headerMs)
    }

    // V5.0.9723 — a Helius quota wait holds Helius, not the free node that carries this socket meanwhile.
    private fun quotaRemainingMs8790(nowMs: Long = System.currentTimeMillis()): Long =
        if (useFree9875(nowMs)) 0L else (quotaRetryAfterMs8790 - nowMs).coerceAtLeast(0L)

    /** V5.0.9723 — is the socket opened (or being opened) by [doConnect] on the free node? */
    @Volatile private var onFree9723 = false

    val isConnected get() = running && ws != null && openSocket7819 === ws

    fun connect() {
        if (apiKey.isBlank()) {
            onLog("Helius: no API key — coin streams use the free Solana node (V5.0.9723)")
        }
        if (running) return
        running = true
        if (quotaRemainingMs8790() > 0L) {
            onLog("Helius: quota cooldown active — reconnect will resume after the provider backoff")
            scheduleReconnect()
            return
        }
        if (selectedRetry9875(System.currentTimeMillis()).isOpen) {
            onLog("Helius: circuit open — backing off after repeated failures")
            // V5.0.7807 — back off, don't die: running=true with no socket and no
            // scheduled retry left every desired subscription unserved until restart.
            scheduleReconnect()
            return
        }
        doConnect()
    }

    fun disconnect() {
        socketGeneration9875.incrementAndGet()
        running = false
        decisionTape8397.clear()
        callbacks7863.queue.clear()
        reconnectScheduled7803.set(false)
        clientClosedSocket7819 = ws
        HeliusSocketShare8191.detach8191(ws)   // V5.0.8191 — the chain launch feed's shared streams die with this socket
        ws?.close(1000, "Bot stopped")
        ws = null
        openSocket7819 = null
        requestToMint7765.clear()
        subscriptionToMint7765.clear()
        requestToWallet7803.clear()
        subscriptionToWallet7803.clear()
        walletServerSubscription7803.clear()
        requestSentAtMs7807.clear()
        synchronized(subscriptions) {
            subscriptions.keys.toList().forEach { subscriptions[it] = null }
        }
        publishGauges7807()
    }

    /**
     * V5.0.7807 — the bounded LRU below is the SOLE token-subscription authority
     * (DataOrchestrator.onTokenRemoved had no production caller and was deleted).
     * The provider returns the mints of currently held positions; they are never
     * evicted to make room for a scanner/discovery mint.
     */
    fun setPinnedMintsProvider7807(provider: () -> Set<String>) { pinnedMintsProvider7807 = provider }

    private fun pinnedMints7807(): Set<String> =
        try {
            val raw7819 = pinnedMintsProvider7807?.invoke() ?: emptySet()
            val gate7819 = mintEligibility7819
            if (gate7819 == null) raw7819 else raw7819.filterTo(LinkedHashSet()) { gate7819(it) }
        } catch (_: Throwable) { emptySet() }

    /** V5.0.7819 — only Solana mints may consume a Helius subscription slot. */
    fun setMintEligibility7819(predicate: (String) -> Boolean) { mintEligibility7819 = predicate }

    private fun admitMint7819(mint: String): Boolean {
        val gate7819 = mintEligibility7819 ?: return true
        val ok7819 = try { gate7819(mint) } catch (_: Throwable) { false }
        if (!ok7819) {
            HeliusSubscriptionTelemetry7807.nonSolanaRejected7819.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_NON_SOLANA_SUB_REJECTED_7819") } catch (_: Throwable) {}
        }
        return ok7819
    }

    /**
     * V5.0.7819 — DataOrchestrator.reconnectStreams (network onAvailable — which
     * Android fires on registration and on every wifi/cell handover — the inert-
     * scanner watchdog, the freeze detector) used to disconnect()+connect() Helius
     * unconditionally: a healthy socket was torn down and all 128 subscriptions
     * re-sent each time. A socket that is open and has delivered a frame within
     * [HEALTHY_INBOUND_WINDOW_MS_7819] is kept; OkHttp's 15 s ping already fails a
     * dead socket into onFailure -> scheduleReconnect.
     */
    fun reconnectIfStale7819(reason: String) {
        if (quotaRemainingMs8790() > 0L) {
            HeliusSubscriptionTelemetry7807.noteReconnect7819("SKIPPED_QUOTA_COOLDOWN_$reason")
            return
        }
        val now7819 = System.currentTimeMillis()
        val open7819 = running && ws != null && openSocket7819 === ws
        if (open7819 && now7819 - lastInboundMs7819 <= HEALTHY_INBOUND_WINDOW_MS_7819) {
            HeliusSubscriptionTelemetry7807.noteReconnect7819("SKIPPED_HEALTHY_$reason")
            return
        }
        HeliusSubscriptionTelemetry7807.noteReconnect7819(reason)
        disconnect()
        connect()
    }

    /**
     * V5.0.7807 — housekeeping tick (DataOrchestrator, every 10 s): expire ACK-less
     * requests, and re-arm any held mint whose subscription was evicted before it
     * was bought (or dropped by an error ACK).
     */
    fun ensurePinnedSubscriptions7807() {
        val now8397 = System.currentTimeMillis()
        // V5.0.9723 — Helius's hold is over: move back to it (a refusal returns the socket to the free node within seconds).
        if (onFree9723 && isConnected && !useFree9875(now8397)) {
            HeliusSubscriptionTelemetry7807.noteReconnect7819("BACK_TO_HELIUS_9723")
            disconnect()
            connect()
            return
        }
        expireStaleRequests7807(now8397)
        decisionTape8397.expire(now8397)
        if (!onFree9723 && com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overBudget8066(now8397)) {
            // Stop optional old subscriptions too; a fallback allowance cannot coexist with an unbounded old stream.
            releaseTokens7948 { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.dailyRoom8397(now8397) &&
                decisionTape8397.active(it, now8397) }
        }
        val pinned = pinnedMints7807()
        HeliusSubscriptionTelemetry7807.pinnedHeld = pinned.size
        // A desired slot is not an ACK. A budget/socket transition can leave a null
        // slot with no request on the wire. Only re-ask an existing lease or position,
        // through subscribeToken's normal data, credit and decoder checks.
        val missing = synchronized(subscriptions) {
            val unfilled = subscriptions.entries.filter { it.value == null &&
                !requestToMint7765.containsValue(it.key) && isConnected }.map { it.key }
            (pinned.filter { it.isNotBlank() && !subscriptions.containsKey(it) && !undecodableNow8096(it) } +
                unfilled.filter { it in pinned || decisionTape8397.active(it, now8397) })
        }
        missing.forEach { mint ->
            if (mint in pinned) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_HELD_SUB_REARMED_7807") } catch (_: Throwable) {}
            subscribeToken(mint)
        }
        publishGauges7807()
    }

    /**
     * V5.0.7948 — release desired token subscriptions the caller no longer needs
     * (left the watchlist, not held, launch tape past use). The LRU used to keep
     * them until a new mint evicted one (730 evictions in 5.0.7947), and every
     * reconnect re-sent them; a freed slot costs one unsubscribe once, and the
     * next admission no longer evicts a live mint. Held mints are never released.
     */
    fun releaseTokens7948(keep: (String) -> Boolean): Int {
        val pinned = pinnedMints7807()
        val released = ArrayList<Pair<String, Int?>>()
        synchronized(subscriptions) {
            val now = System.currentTimeMillis()
            val drop = releasableSubs7948(subscriptions.keys.toList(), pinned, keep)
                .filterNot { observationLeaseActive(subscriptionStartedAt[it], now) }
            for (m in drop) { subscriptionStartedAt.remove(m); released.add(m to subscriptions.remove(m)) }
        }
        if (released.isEmpty()) return 0
        for ((mint, serverId) in released) {
            decisionTape8397.release(mint)
            // Pending request kept, as on eviction: its late ACK finds the mint unwanted and unsubscribes.
            subscriptionToMint7765.entries.removeIf { it.value == mint }
            serverId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_TOKEN_SUB_RELEASED_7948") } catch (_: Throwable) {}
        publishGauges7807()
        return released.size
    }

    fun subscribeTokenState8386(mint: String): HeliusCurveTape8354.TapeState8386 {
        if (ws == null) return HeliusCurveTape8354.TapeState8386.Unavailable("socket_unavailable")
        subscribeToken(mint, decisionEvidence8397 = true)
        return synchronized(subscriptions) {
            when {
                subscriptions[mint] != null -> HeliusCurveTape8354.TapeState8386.Acknowledged
                requestToMint7765.containsValue(mint) -> HeliusCurveTape8354.TapeState8386.Queued
                else -> HeliusCurveTape8354.TapeState8386.Unavailable("not_admitted_or_send_refused")
            }
        }
    }

    /** Subscribe to all swaps for a specific token mint. */
    private val decisionTape8397 = DecisionTapeLeases8397()
    private val subscriptionStartedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Let a selected mint ACK and deliver evidence before rotating discovery. */
    internal fun observationLeaseActive(startedAt: Long?, nowMs: Long): Boolean =
        startedAt != null && nowMs - startedAt in 0L until 60_000L

    // V5.0.9449 — a held or near-decision mint (DataPipeline8191.seedPriority8191, the same test the orchestrator's pinned ask
    //    makes) is asked for its decision by default: CI on 9448 failed Aate8269 on the orchestrator's pinned call, which now
    //    stands verbatim again and still carries the decision this way.
    fun subscribeToken(mint: String, decisionEvidence8397: Boolean = false,
                       decisionAsk9448: Boolean = try { com.lifecyclebot.engine.DataPipeline8191.seedPriority8191(mint) } catch (_: Throwable) { false }) {
        if (mint.isBlank()) return
        // V5.0.9447 — owner 12 Dec: a graduated coin the bot is deciding on or holding streams outside the data budget
        val grad9447 = try { PumpFunWS.pumpSwapMint8307(mint) } catch (_: Throwable) { false }
        if (grad9447) GradStream9447.noteAsk(mint)
        // V5.0.9448 — the 11:37 report: asks=119 denied{DATA_BUDGET=118}: the near-decision seed (DataPipeline8191.seedPriority8191)
        //    and the decision's tape-input refresh asked without a decision flag. [decisionAsk9448] carries it; the credit
        //    leases still read [decisionEvidence8397] alone.
        val exempt9447 = GradStream9447.exempt9447(grad9447, decisionEvidence8397 || decisionAsk9448 || mint in pinnedMints7807())
        val budgetShut9448 = DataBudget9369.spent9369() || (DataBudget9369.streamsHeld9390() && mint !in pinnedMints7807())
        if (grad9447 && budgetShut9448) { if (exempt9447) GradStream9447.noteExempted() else GradStream9447.noteDenied("DATA_BUDGET", mint) }
        if (!exempt9447) {   // V5.0.9447 — only a graduated coin under decision or held passes the day's budget
            if (DataBudget9369.spent9369()) return   // V5.0.9369 — the day's 2 GB is spent: no new per-mint stream
            if (DataBudget9369.streamsHeld9390() && mint !in pinnedMints7807()) return   // V5.0.9390 — from 3 GB only a held position streams
        }
        if (!admitMint7819(mint)) return // V5.0.7819 — Field Manual L186: Solana mints only
        if (undecodableNow8096(mint)) return // V5.0.8096 — its logs never decode into a trade
        // V5.0.9728 — not a second copy of trades the free node is bringing; a held coin keeps its own stream
        if (mint !in pinnedMints7807() && HeliusCurveTape8354.carriedFree9728(mint, System.currentTimeMillis())) return
        expireStaleRequests7807(System.currentTimeMillis())
        val pinned = pinnedMints7807()
        val now8397 = System.currentTimeMillis()
        if (!onFree9723 && mint !in pinned && com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.exhaustedLatched8094(now8397)) return
        // Explicit setup/near-decision asks may use six expiring leases from the protected allowance. The paid
        // PumpPortal policy is untouched, and incoming logs still have to decode into an actual executed trade.
        if (!onFree9723 && mint !in pinned && com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overBudget8066(now8397) &&
            !decisionTape8397.active(mint, now8397) &&
            (!decisionEvidence8397 || !decisionTape8397.admit(mint, now8397))) return
        var evictedMint: String? = null
        var evictedServerId: Int? = null
        var requestId = -1
        var deferred = false
        var overCap = false
        synchronized(subscriptions) {
            if (subscriptions.containsKey(mint)) {
                // Touch the existing seat. Reuse a stranded request without extending its lease.
                if (subscriptions[mint] != null || requestToMint7765.containsValue(mint) || !isConnected) return
                requestId = idCounter.getAndIncrement()
            } else if (subscriptions.size >= adaptiveTokenCap8666) {
                // V5.0.7807 — eldest NON-held mint is the victim; discovery goes first.
                // V5.0.7921 — the coldest launch past its 2-minute grace goes first (hot tapes stay).
                val evictable7921 = subscriptions.keys.filter {
                    it !in pinned && (mint in pinned || !observationLeaseActive(subscriptionStartedAt[it], now8397))
                }
                // V5.0.9515 — when LaunchTape7921 names no cold launch, the slot goes by rank (GradStream9447.slotRank9515):
                //    held > graduated under decision > curve under decision > promoted launch > discovery. The asker takes
                //    the lowest-ranked slot below its own rank (the eldest of equals). This replaces the held-only fallback
                //    (`if (mint in pinned) evictable7921.firstOrNull() else null`), under which a graduated coin under decision
                //    found no victim once every slot held a promoted launch (14 Dec 22:01: denied STREAM_CAP_8=99, STREAM_CAP_12=17).
                val askerRank9515 = GradStream9447.slotRank9515(mint in pinned, grad9447, decisionEvidence8397 || decisionAsk9448, false)
                val victim = (try { com.lifecyclebot.engine.market.LaunchTape7921.evictionVictim(evictable7921) } catch (_: Throwable) { null })
                    ?: GradStream9447.victim9515(evictable7921.map { it to slotRankOf9515(it, now8397) }, askerRank9515)
                if (grad9447) GradStream9447.noteSlot9515(victim != null)
                if (victim != null) {
                    evictedMint = victim
                    evictedServerId = subscriptions.remove(victim)
                    subscriptionStartedAt.remove(victim)
                } else if (mint in pinned) {
                    overCap = true // every slot is a held position; held set is bounded by open positions
                } else {
                    deferred = true
                }
            }
            if (!deferred && requestId < 0) {
                requestId = idCounter.getAndIncrement()
                subscriptions[mint] = null
                subscriptionStartedAt[mint] = now8397
            }
        }
        if (deferred) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_DISCOVERY_SUB_DEFERRED_ALL_HELD_7807") } catch (_: Throwable) {}
            if (grad9447) GradStream9447.noteDenied("STREAM_CAP_${adaptiveTokenCap8666}", mint)   // V5.0.9447 — every slot taken (the cap falls with the heap)
            return
        }
        if (grad9447) GradStream9447.noteOpened(mint)
        if (overCap) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_HELD_SUB_OVER_CAP_7807") } catch (_: Throwable) {}
        evictedMint?.let { old ->
            // V5.0.7807 — the pending request for `old` is deliberately KEPT: its ACK
            // then finds the mint unwanted and unsubscribes server-side immediately.
            subscriptionToMint7765.entries.removeIf { it.value == old }
            HeliusSubscriptionTelemetry7807.evictions.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_TOKEN_SUB_EVICTED_7794") } catch (_: Throwable) {}
        }
        evictedServerId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        sendSubscribe(requestId, listOf(mint))
        publishGauges7807()
    }

    /** Track a wallet address for large moves (dev wallet, top holders). */
    fun watchWallet(address: String) {
        if (address.isBlank()) return
        var evicted: String? = null
        val shouldSubscribe = synchronized(watchedWallets) {
            if (address in watchedWallets) false
            else {
                if (watchedWallets.size >= MAX_WALLET_SUBSCRIPTIONS_7794) {
                    val it = watchedWallets.iterator()
                    if (it.hasNext()) {
                        evicted = it.next()
                        it.remove()
                    }
                }
                watchedWallets.add(address)
                true
            }
        }
        evicted?.let { old ->
            // V5.0.7807 — pending request kept so its late ACK is unsubscribed.
            subscriptionToWallet7803.entries.removeIf { it.value == old }
            walletServerSubscription7803.remove(old)?.let { sendUnsubscribe7803("accountUnsubscribe", it) }
            HeliusSubscriptionTelemetry7807.evictions.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_WALLET_SUB_EVICTED_7794") } catch (_: Throwable) {}
        }
        if (shouldSubscribe) {
            expireStaleRequests7807(System.currentTimeMillis())
            sendAccountSubscribe(idCounter.getAndIncrement(), address)
        }
        publishGauges7807()
    }

    fun unwatchWallet(address: String) {
        synchronized(watchedWallets) { watchedWallets.remove(address) }
        // V5.0.7807 — pending request kept so its late ACK is unsubscribed.
        subscriptionToWallet7803.entries.removeIf { it.value == address }
        walletServerSubscription7803.remove(address)?.let { sendUnsubscribe7803("accountUnsubscribe", it) }
        publishGauges7807()
    }

    private fun doConnect() {
        if (!running) return
        val now9875 = System.currentTimeMillis()
        val free = useFree9875(now9875)
        val baseUrl = if (free) OwnFeed9723.SOCKET_URL else "wss://mainnet.helius-rpc.com/?api-key=$apiKey"
        val url = if (free) recovery9875.freeEndpoint(now9875, baseUrl) else baseUrl
        val retry9875 = retryFor9875(free, url)
        if (!retry9875.allowManualAttempt8077()) {
            scheduleReconnect()
            return
        }
        onFree9723 = free
        val generation9875 = socketGeneration9875.incrementAndGet()
        val req = Request.Builder().url(url).build()

        // V5.0.7807 — the previous socket's server ids and in-flight requests die with
        // it; reset them HERE, before the new socket exists. Clearing in onOpen (old
        // behaviour) also wiped requests already queued on the new socket before open,
        // so their ACKs arrived with unknown ids and became orphan server
        // subscriptions, and onOpen sent a duplicate subscribe for the same mint.
        requestToMint7765.clear()
        subscriptionToMint7765.clear()
        requestToWallet7803.clear()
        subscriptionToWallet7803.clear()
        walletServerSubscription7803.clear()
        requestSentAtMs7807.clear()
        synchronized(recentUnsubscribed7807) { recentUnsubscribed7807.clear() }
        synchronized(subscriptions) { subscriptions.keys.toList().forEach { subscriptions[it] = null; subscriptionStartedAt[it] = System.currentTimeMillis() } }

        val listener7819 = object : WebSocketListener() {
            // V5.0.7819 — set when this socket died before newWebSocket() returned,
            // so doConnect does not park a dead socket in `ws` (which would block
            // every future scheduleReconnect via its `ws == null` check).
            @Volatile var dead7819 = false
            @Volatile var closing7819 = false

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!running || socketGeneration9875.get() != generation9875) {
                    closing7819 = true; dead7819 = true; webSocket.cancel(); return
                }
                ws = webSocket
                openSocket7819 = webSocket
                lastInboundMs7819 = System.currentTimeMillis()
                if (everOpened7819) HeliusSubscriptionTelemetry7807.reconnects7819.incrementAndGet()
                everOpened7819 = true
                // V5.0.8096 — whether the server accepted per-message compression (wire bytes are then a fraction of
                // the metered text): the ws-bytes meter counts decompressed characters.
                HeliusSubscriptionTelemetry7807.deflate8096 =
                    if (response.header("Sec-WebSocket-Extensions").orEmpty().contains("permessage-deflate", true)) "on" else "off"
                OwnFeed9723.coinSocketFree = free
                if (!free) OwnFeed9723.heliusOpened()
                onLog(if (free) "coin streams connected on ${if (url == CoinSocketRecovery9875.PUBLICNODE) "PublicNode" else "the free Solana node"}" else "Helius WebSocket connected")
                HeliusSocketShare8191.attach8191(webSocket)   // V5.0.8191 — ChainLaunchFeed8179's program streams share this socket
                retry9875.recordSuccess()
                consecutiveQuota4298790 = 0
                quotaRetryAfterMs8790 = 0L
                reconnectDelay = 2_000L
                reconnectScheduled7803.set(false)

                // V5.0.7807 — re-register only members with no request already queued
                // on this socket: one registration per desired mint/wallet.
                // V5.0.7867 — held positions first, then newest-first. The access-ordered
                // map iterates eldest first, so on a flapping mobile socket (5.0.7866:
                // 9 SocketTimeout reconnects in 330 s, 8 of 128 subs acked) the freshest
                // launches — the ones whose tape decides an entry — were re-sent last
                // and lost to the next drop.
                val tokenSnapshot = resubscribeOrder7867(
                    synchronized(subscriptions) { subscriptions.keys.toList() }, pinnedMints7807(),
                )
                tokenSnapshot.forEach { mint ->
                    if (!requestToMint7765.containsValue(mint)) {
                        HeliusSubscriptionTelemetry7807.reconnectResubscribes.incrementAndGet()
                        sendSubscribe(idCounter.getAndIncrement(), listOf(mint))
                    }
                }

                val walletSnapshot = synchronized(watchedWallets) { watchedWallets.toList() }
                walletSnapshot.forEach { addr ->
                    if (!requestToWallet7803.containsValue(addr)) {
                        HeliusSubscriptionTelemetry7807.reconnectResubscribes.incrementAndGet()
                        sendAccountSubscribe(idCounter.getAndIncrement(), addr)
                    }
                }
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_RECONNECT_RESUBSCRIBE_PASS_7807") } catch (_: Throwable) {}
                publishGauges7807()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val m9453 = com.lifecyclebot.engine.AllocMeter9261.begin9263(); try {   // V5.0.9453 — this handler's own allocation, metered
                // V5.0.7807 — a late frame from a replaced socket carries that socket's
                // ids; never let it touch the current socket's maps.
                val current = ws
                if (current != null && current !== webSocket) return
                if (!running || socketGeneration9875.get() != generation9875 || closing7819 ||
                    webSocket === clientClosedSocket7819) return
                val nowMs9515 = System.currentTimeMillis()
                lastInboundMs7819 = nowMs9515
                // V5.0.9515 — a frame a shared consumer claims (the curve tape, the chain launch feed) is metered under that
                //    consumer's own stream by HeliusSocketShare8191 and is not per-coin load: it was metered as MINT_LOGS and
                //    counted by inboundLoad8666, so the curve tape's 16.9 MB/min (14 Dec 22:01) held the per-coin cap at 8.
                val shared9515 = HeliusSocketShare8191.offer8191(text)   // V5.0.8191 — the chain launch feed's own reply / stream
                if (!shared9515) try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs("MINT_LOGS", text.length, free9723 = free) } catch (_: Throwable) {}
                if (inboundLoad8666(if (shared9515) 0 else text.length, nowMs9515)) trimSubscriptions8666()
                trimToHeldIfDue9390(System.currentTimeMillis())   // V5.0.9390
                releaseGraduatedIfDue9515(nowMs9515)
                if (shared9515) return
                lastFrameBytes8096 = text.length
                parseMessage(text)
                } finally { com.lifecyclebot.engine.AllocMeter9261.end9263("WS_HELIUS_9453", m9453) }   // V5.0.9453
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                dead7819 = true
                HeliusSocketShare8191.detach8191(webSocket)
                if (socketGeneration9875.get() != generation9875 || closing7819 || webSocket === clientClosedSocket7819) return // already handled / closed by us
                // V5.0.7819 — a superseded socket (closed by disconnect/reconnect) failing
                // late is not a failure of the current connection: it must not trip the
                // circuit breaker or be counted as a reconnect cause.
                val current7819 = ws
                if (current7819 != null && current7819 !== webSocket) return
                ws = null
                if (openSocket7819 === webSocket) openSocket7819 = null
                if (!running) return
                val httpCode8790 = response?.code ?: if (t.message.orEmpty().contains("429")) 429 else 0
                // V5.0.9246 — the reason names a ping timeout (_PONG) apart from a connect timeout (_CONNECT): both were
                //    FAILURE_SocketTimeoutException (21 of 22 reconnects on the 4 Dec 14:15 report)
                HeliusSubscriptionTelemetry7807.noteReconnect7819(
                    HeliusEnhancedWS.downReason9246("FAILURE", httpCode8790, t.javaClass.simpleName, t.message.orEmpty()),
                )
                if (!free && OwnFeed9723.refusesKey(httpCode8790)) {
                    // V5.0.9723 — the key is refused or out of quota, which a retry does not change: the free node takes the socket now.
                    if (httpCode8790 == 429) consecutiveQuota4298790 = (consecutiveQuota4298790 + 1).coerceAtMost(16)
                    val providerWait = if (httpCode8790 != 429) 0L
                        else quotaWaitMs8790(consecutiveQuota4298790, response?.header("Retry-After")?.trim()?.toLongOrNull())
                    OwnFeed9723.heliusRefused(apiKey, httpCode8790, providerWait, System.currentTimeMillis())
                    reconnectDelay = 2_000L
                    scheduleReconnect()
                    return
                }
                if (httpCode8790 == 429) {
                    consecutiveQuota4298790 = (consecutiveQuota4298790 + 1).coerceAtMost(16)
                    val waitMs8790 = quotaWaitMs8790(consecutiveQuota4298790,
                        response?.header("Retry-After")?.trim()?.toLongOrNull())
                    quotaRetryAfterMs8790 = maxOf(quotaRetryAfterMs8790, System.currentTimeMillis() + waitMs8790)
                    onLog("Helius WS quota/credits exhausted (HTTP 429) — retry in ${waitMs8790 / 1000}s, live swaps unavailable")
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_QUOTA_COOLDOWN_8790") } catch (_: Throwable) {}
                } else {
                    onLog("Helius WS error: ${t.message?.take(60)} — reconnecting in ${reconnectDelay/1000}s")
                }
                retry9875.recordFailure()
                val nowLoss9875 = System.currentTimeMillis()
                val transportFailure9875 = httpCode8790 >= 500 || (httpCode8790 == 0 &&
                    (t is java.io.IOException || t is java.net.SocketException))
                val switched9875 = transportFailure9875 && if (free)
                    recovery9875.freeLost(nowLoss9875, url, OwnFeed9723.SOCKET_URL)
                else recovery9875.heliusLost(nowLoss9875)
                if (switched9875) {
                    reconnectDelay = 2_000L
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("COIN_SOCKET_TRANSPORT_FAILOVER_9875") } catch (_: Throwable) {}
                }
                scheduleReconnect()
            }

            // V5.0.7819 — the server's close frame. Without this override OkHttp left the
            // socket half-closed (reader stopped, ws still non-null) until the next ping
            // timed out; and the server's close code — the actual reason Helius dropped
            // us — was never recorded. Complete the close and reconnect now.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                closing7819 = true
                dead7819 = true
                HeliusSocketShare8191.detach8191(webSocket)
                if (socketGeneration9875.get() != generation9875 || webSocket === clientClosedSocket7819) return // reply to our own close
                val current7819 = ws
                if (current7819 != null && current7819 !== webSocket) return
                ws = null
                if (openSocket7819 === webSocket) openSocket7819 = null
                try { webSocket.close(1000, null) } catch (_: Throwable) {}
                if (!running) return
                HeliusSubscriptionTelemetry7807.noteReconnect7819("SERVER_CLOSE_$code")
                onLog("Helius WS closed by server code=$code ${reason.take(60)} — reconnecting")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                dead7819 = true
                HeliusSocketShare8191.detach8191(webSocket)
                if (socketGeneration9875.get() != generation9875 || closing7819 || webSocket === clientClosedSocket7819) return // already handled / closed by us
                val current7819 = ws
                if (current7819 != null && current7819 !== webSocket) return
                ws = null
                if (openSocket7819 === webSocket) openSocket7819 = null
                if (running) {
                    HeliusSubscriptionTelemetry7807.noteReconnect7819("CLOSED_$code")
                    scheduleReconnect()
                }
            }
        }
        val socket7819 = client.newWebSocket(req, listener7819)
        if (socketGeneration9875.get() != generation9875 || !running) {
            socket7819.cancel(); return
        }
        ws = socket7819
        if (listener7819.dead7819 && ws === socket7819) {
            ws = null
            scheduleReconnect()
        }
    }

    // V5.0.7765 §ONE_MINT_PER_LOG_SUBSCRIPTION. logsSubscribe's `mentions` filter takes
    // exactly one address; this sent the mint plus four program ids, and every swap was
    // then emitted with a blank mint and wallet, so DataOrchestrator matched nothing.
    // One subscription per mint; the server's subscription id maps each notification
    // back to its mint (and is what logsUnsubscribe needs).
    private val requestToMint7765 = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val subscriptionToMint7765 = java.util.concurrent.ConcurrentHashMap<Int, String>()

    /** Reconnect, housekeeping and discovery may ask concurrently. One unresolved
     * desired mint owns exactly one pending request and its original ACK clock. */
    internal fun reservePendingMint(mint: String, id: Int, nowMs: Long): Boolean = synchronized(subscriptions) {
        if (id < 0 || nowMs <= 0L || !subscriptions.containsKey(mint) || subscriptions[mint] != null ||
            requestToMint7765.containsValue(mint) || requestToMint7765.putIfAbsent(id, mint) != null) return false
        requestSentAtMs7807[id] = nowMs
        true
    }

    private fun sendSubscribe(id: Int, mints: List<String>) {
        val mint = mints.firstOrNull()?.takeIf { it.isNotBlank() } ?: return
        if (!onFree9723 && mint !in pinnedMints7807() && com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overBudget8066() &&
            !decisionTape8397.active(mint, System.currentTimeMillis())) return
        if (id < 0) return
        // V5.0.7807 — no socket: register nothing; onOpen re-subscribes every
        // desired mint. One in-flight request per mint, never two.
        val socket = ws ?: return
        synchronized(subscriptions) {
            if (ws !== socket || !reservePendingMint(mint, id, System.currentTimeMillis())) return
        }
        val mentions = listOf(mint)
        val sent7807 = socket.send(JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "logsSubscribe")
            put("params", JSONArray().apply {
                put(JSONObject().apply {
                    put("mentions", JSONArray(mentions))
                })
                put(JSONObject().apply {
                    put("commitment", "confirmed")
                })
            })
        }.toString())
        if (!sent7807) {
            requestToMint7765.remove(id); requestSentAtMs7807.remove(id)
            releaseUnackedMint7807(mint)
        }
    }

    private fun sendAccountSubscribe(id: Int, address: String) {
        val socket = ws ?: return
        if (requestToWallet7803.containsValue(address)) return
        requestToWallet7803[id] = address
        requestSentAtMs7807[id] = System.currentTimeMillis()
        val sent7807 = socket.send(JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "accountSubscribe")
            put("params", JSONArray().apply {
                put(address)
                put(JSONObject().apply {
                    put("encoding", "jsonParsed")
                    put("commitment", "confirmed")
                })
            })
        }.toString())
        if (!sent7807) { requestToWallet7803.remove(id); requestSentAtMs7807.remove(id) }
    }

    private fun parseMessage(text: String) {
        try {
            if (fastLogs9962(text)) return
            val msg    = NetParseGuard8305.parseObject8305("HELIUS_LOGS", text, NetParseGuard8305.FRAME_CAP_TX_8305) ?: return  // V5.0.8305
            val method = msg.optString("method", "")
            // V5.0.7803 — request id -> server subscription id. Late ACKs for
            // evicted members are immediately unsubscribed instead of resurrected.
            // V5.0.7807 — a JSON-RPC error reply (or any non-numeric reply to one of our
            // subscribe requests) used to fall through and leave the request entry and a
            // dead null-id desired slot behind forever. Release both now.
            if (method.isBlank() && msg.has("id") && msg.opt("result") !is Number) {
                val failedId = msg.optInt("id", -1)
                requestSentAtMs7807.remove(failedId)
                requestToMint7765.remove(failedId)?.let { mint ->
                    releaseUnackedMint7807(mint)
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_SUB_ERROR_REPLY_7807") } catch (_: Throwable) {}
                }
                requestToWallet7803.remove(failedId)?.let { wallet ->
                    releaseUnackedWallet7807(wallet)
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_SUB_ERROR_REPLY_7807") } catch (_: Throwable) {}
                }
                publishGauges7807()
                return
            }
            if (method.isBlank() && msg.has("id") && msg.opt("result") is Number) {
                val requestId = msg.optInt("id", -1)
                val sub = msg.optInt("result", -1)
                requestSentAtMs7807.remove(requestId)
                requestToMint7765[requestId]?.let { mint ->
                    // V5.0.7807 — accept only into an unfilled desired slot, atomically with
                    // the reverse map. Unwanted (evicted) => late ACK; slot already holds a
                    // server id => duplicate. Both are unsubscribed server-side at once.
                    val verdict = synchronized(subscriptions) {
                        if (!requestToMint7765.remove(requestId, mint)) 1
                        else if (sub < 0) 3
                        else if (!subscriptions.containsKey(mint)) 1
                        else if (subscriptions[mint] != null) 2
                        else {
                            subscriptions[mint] = sub
                            subscriptionToMint7765[sub] = mint
                            0
                        }
                    }
                    if (verdict == 1 || verdict == 2) {
                        sendUnsubscribe7803("logsUnsubscribe", sub)
                        HeliusSubscriptionTelemetry7807.lateAckUnsubscribes.incrementAndGet()
                        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (verdict == 1) "HELIUS_WS_LATE_ACK_UNSUBSCRIBED_7807" else "HELIUS_WS_DUPLICATE_ACK_UNSUBSCRIBED_7807") } catch (_: Throwable) {}
                    }
                    if (verdict == 3) releaseUnackedMint7807(mint)
                    publishGauges7807()
                    return
                }
                requestToWallet7803.remove(requestId)?.let { wallet ->
                    val verdict = synchronized(watchedWallets) {
                        if (sub < 0) 3
                        else if (wallet !in watchedWallets) 1
                        else if (walletServerSubscription7803.containsKey(wallet)) 2
                        else {
                            subscriptionToWallet7803[sub] = wallet
                            walletServerSubscription7803[wallet] = sub
                            0
                        }
                    }
                    if (verdict == 1 || verdict == 2) {
                        sendUnsubscribe7803("accountUnsubscribe", sub)
                        HeliusSubscriptionTelemetry7807.lateAckUnsubscribes.incrementAndGet()
                        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (verdict == 1) "HELIUS_WS_LATE_ACK_UNSUBSCRIBED_7807" else "HELIUS_WS_DUPLICATE_ACK_UNSUBSCRIBED_7807") } catch (_: Throwable) {}
                    }
                    publishGauges7807()
                    return
                }
                return
            }
            val params = msg.optJSONObject("params") ?: return
            val result = params.optJSONObject("result") ?: return
            val value  = result.optJSONObject("value") ?: return

            when (method) {
                "logsNotification" -> {
                    // V5.0.7807 — a notification for a server id we do not own (expired
                    // request, pre-7807 orphan) is a live server subscription nobody
                    // reads: unsubscribe it instead of silently paying for it.
                    if (!subscriptionToMint7765.containsKey(params.optInt("subscription", -1))) unsubscribeOrphan7807("logsUnsubscribe", params.optInt("subscription", -1))
                    val mint8397 = subscriptionToMint7765[params.optInt("subscription", -1)].orEmpty()
                    val logsJ = value.optJSONArray("logs")
                    val failed9962 = value.opt("err") != null && value.opt("err") != JSONObject.NULL
                    if (logsJ != null) parseLogs9962(value.optString("signature", ""), (0 until logsJ.length()).map { logsJ.optString(it, "") },
                        failed9962, mint8397, result.optJSONObject("context")?.optLong("slot") ?: 0L, value.toString().length)
                    if (!onFree9723 && ((decisionTape8397.tracked(mint8397) &&
                        !decisionTape8397.noteBytes(mint8397, text.length, System.currentTimeMillis())) ||
                        !com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.dailyRoom8397()))
                        releaseTokens7948 { it != mint8397 }
                }
                "accountNotification" -> {
                    if (!subscriptionToWallet7803.containsKey(params.optInt("subscription", -1))) unsubscribeOrphan7807("accountUnsubscribe", params.optInt("subscription", -1))
                    parseAccountNotification(
                        value,
                        subscriptionToWallet7803[params.optInt("subscription", -1)].orEmpty(),
                    )
                }
            }
        } catch (_: OutOfMemoryError) { NetParseGuard8305.dropOom8305("HELIUS_LOGS")  // V5.0.8305 — never fatal on the reader thread
        } catch (_: Exception) {}
    }

    /**
     * Parse transaction log notifications.
     * We look for swap-related log messages to extract trade data.
     * Helius enhanced API enriches these with parsed token amounts.
     */
    /**
     * V5.0.9962 (R622) — 5.0.9955: this handler made 80 MB in 21 min (WS_HELIUS_9453, 4 KB a frame, 20,245 frames): every
     * logsNotification was parsed into a JSONObject tree and its logs copied into lists four times. A standard frame is now read
     * without a tree (HeliusCurveTape8354.parseLogsFrame9654: the signature and the log lines, nothing else), with the
     * subscription and the slot read in place; an unusual frame (escaped text, an error) still goes through the tree.
     */
    private fun fastLogs9962(text: String): Boolean {
        if (!text.startsWith("{") || text.indexOf("\"logsNotification\"") !in 0..80) return false
        val f = HeliusCurveTape8354.parseLogsFrame9654(text) ?: return false
        val sub = HeliusCurveTape8354.longAfter9962(text, "\"subscription\":") ?: return false
        val slot = HeliusCurveTape8354.longAfter9962(text, "\"slot\":") ?: 0L
        val subId = sub.toInt()
        if (!subscriptionToMint7765.containsKey(subId)) unsubscribeOrphan7807("logsUnsubscribe", subId)
        val mint8397 = subscriptionToMint7765[subId].orEmpty()
        fastFrames9962.incrementAndGet()
        parseLogs9962(f.sig, f.logs, false, mint8397, slot, text.length)
        if (!onFree9723 && ((decisionTape8397.tracked(mint8397) &&
            !decisionTape8397.noteBytes(mint8397, text.length, System.currentTimeMillis())) ||
            !com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.dailyRoom8397()))
            releaseTokens7948 { it != mint8397 }
        return true
    }

    private val fastFrames9962 = java.util.concurrent.atomic.AtomicLong()
    private val mintBytes9962 = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    private fun parseLogs9962(sig: String, logs: List<String>, failed: Boolean, mint: String, slot: Long, frameBytes: Int) {
        if (sig.isBlank() || mint.isBlank()) return
        if (undecodedStreamSpent8096(mint)) return
        if (failed) return
        // V5.0.7765 — pump.fun emits its TradeEvent as an Anchor `Program data:` log:
        // 8-byte discriminator, mint(32), solAmount u64, tokenAmount u64, isBuy u8,
        // user(32). Decoded here: the real mint, side, size and trader wallet.
        val mintBytes = mintBytes9962[mint] ?: (try { io.github.novacrypto.base58.Base58.base58Decode(mint) } catch (_: Throwable) { null })
            ?.also { if (mintBytes9962.size > 4_096) mintBytes9962.clear(); mintBytes9962[mint] = it }
        for (i in logs.indices) {
            val line = logs[i]
            if (!line.startsWith("Program data: ") || mintBytes == null) continue
            val b = try { android.util.Base64.decode(line.removePrefix("Program data: ").trim(), android.util.Base64.DEFAULT) } catch (_: Throwable) { continue }
            if (b.size < 89 || !b.copyOfRange(8, 40).contentEquals(mintBytes)) continue
            val solAmt = u64le7765(b, 40) / 1_000_000_000.0
            val tokenAmt = u64le7765(b, 48) / 1_000_000.0
            val isBuy = (b[56].toInt() and 0xFF) == 1
            val wallet = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 57) } catch (_: Throwable) { "" }
            if (solAmt > 0.0) {
                noteDecoded8096(mint); dispatchCallback7863(mint) { onSwap(mint, isBuy, solAmt, tokenAmt, wallet, sig) }
                if (slot > 0L && line in SolanaSwapEvidence8506.ownedLogs(logs)[SolanaSwapEvidence8506.PUMP].orEmpty()) {
                    ChainLaunchFeed8179.decodeTradeEvent8179(b)?.let { e ->
                        com.lifecyclebot.engine.market.KineticFlow8506.observe(com.lifecyclebot.engine.market.KineticFlow8506.Swap(
                            e.mint, "CURVE", sig, e.user, e.isBuy, e.sol, e.tokens, e.timestampSec * 1000L, slot, sourceTime = true))
                    }
                }
                ChainLaunchFeed8179.onHeliusTradeEvent8179(mint, sig, b)  // V5.0.8179 — swap provenance + curve reserves
                return
            }
        }
        // V5.0.8191 — a graduated pump coin trades on PumpSwap, whose Buy/SellEvent carries no mint (the pool's base is
        // the subscribed mint); decoded only for a pump-migrated mint (base = the token, quote = WSOL) and only when the
        // swap's own price agrees with the pool reserves it reports (a layout mismatch never becomes a print).
        // V5.0.8801 — a route through several pools carries several events; only the pool chain proved is this mint's
        // (PumpSwapTape8307.mintForPool8307). Any other pool is a hint that asks chain, never a print of this mint.
        var pumpSwapSeen8801 = false
        // V5.0.9861 (R402): a boost buy-and-burn is the protocol buying, never a buyer; its event sets the coin's own boost window
        if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            BoostEvents9857.onLogs9857(mint, sig, logs, frameBytes)) return
        if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) for (i in logs.indices) {
            val line = logs[i]
            if (!line.startsWith("Program data: ")) continue
            val b = try { android.util.Base64.decode(line.removePrefix("Program data: ").trim(), android.util.Base64.DEFAULT) } catch (_: Throwable) { continue }
            val ev = PumpSwapEvents8191.decode8191(b) ?: continue
            pumpSwapSeen8801 = true
            if (PumpSwapTape8307.mintForPool8307(ev.pool) != mint) { PumpSwapTape8307.notePoolMint8307(ev.pool, mint); continue }
            if (PumpSwapTape8307.quoteForPool9100(ev.pool) != ChainLaunchFeed8179.WSOL_8179 &&
                line !in SolanaSwapEvidence8506.ownedLogs(logs)[ChainLaunchFeed8179.PUMPSWAP_AMM_8179].orEmpty()) continue
            val priced = PumpSwapTape8307.pricedSwap9100(ev, System.currentTimeMillis()) ?: continue
            noteDecoded8096(mint)
            HeliusSubscriptionTelemetry7807.pumpSwapDecoded8191.incrementAndGet()
            PumpSwapTape8307.noteDecoded8307(sig, mint, ev.pool, ev.tsSec)   // V5.0.8307 — the print keeps its pool and block time
            dispatchCallback7863(mint) { onSwap(mint, ev.isBuy, priced.sol, priced.tokens, ev.user, sig) }
            return
        }
        if (pumpSwapSeen8801) { noteDecoded8096(mint); return }   // a decodable stream whose pool chain is still proving

        // Detect swap direction from log messages
        val logList = logs
        val isSwap  = logList.any {
            it.contains("Swap") || it.contains("swap") ||
            it.contains("Buy")  || it.contains("Sell")
        }
        if (!isSwap) return

        // Extract amounts from log lines
        // Pump.fun logs format: "Program log: Buy {token_amount} tokens for {sol_amount} SOL"
        // V5.0.7807 — compiled once (companion), not two Pattern compiles per notification.
        val buyPattern  = swapBuyRegex7807
        val sellPattern = swapSellRegex7807

        for (log in logList) {
            val buyMatch = buyPattern.find(log)
            if (buyMatch != null) {
                val tokenAmt = buyMatch.groupValues[1].toDoubleOrNull() ?: continue
                val solAmt   = buyMatch.groupValues[2].toDoubleOrNull() ?: continue
                // V5.0.7765 — the mint is known from the subscription.
                noteDecoded8096(mint)
                dispatchCallback7863(mint) { onSwap(mint, true, solAmt, tokenAmt, "", sig) }
                return
            }
            val sellMatch = sellPattern.find(log)
            if (sellMatch != null) {
                val tokenAmt = sellMatch.groupValues[1].toDoubleOrNull() ?: continue
                val solAmt   = sellMatch.groupValues[2].toDoubleOrNull() ?: continue
                noteDecoded8096(mint)
                dispatchCallback7863(mint) { onSwap(mint, false, solAmt, tokenAmt, "", sig) }
                return
            }
        }
    }

    // ── V5.0.8096 §A_STREAM_THAT_NEVER_DECODES_IS_RELEASED ──
    //
    // The decoder reads pump.fun bonding-curve trades (the TradeEvent `Program data:` line, or the curve's Buy/Sell
    // log). A graduated coin (PumpSwap / Raydium) or an established token's logs never decode, yet every frame that
    // mentions it was downloaded and parsed: the day's MINT_LOGS read 3.5 GB. A subscription whose first
    // [UNDECODED_RELEASE_AFTER_8096] frames decoded nothing is released and kept off the stream for
    // [UNDECODABLE_HOLD_MS_8096] — nothing the bot used came from it. A stream that decodes is never touched.

    @Volatile private var lastFrameBytes8096 = 0
    private val logStats8096 = java.util.concurrent.ConcurrentHashMap<String, IntArray>()   // mint -> [frames, decoded]
    private val undecodableUntil8096 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun noteDecoded8096(mint: String) {
        logStats8096[mint]?.let { it[1]++ }
        HeliusSubscriptionTelemetry7807.logFramesDecoded8096.incrementAndGet()
    }

    /** Count one frame for [mint]; true when the stream proved undecodable and was released (frame dropped). */
    private fun undecodedStreamSpent8096(mint: String): Boolean {
        HeliusSubscriptionTelemetry7807.logFrames8096.incrementAndGet()
        // V5.0.8305 — one row per mint ever subscribed was kept; past 4,096 only currently subscribed mints keep theirs.
        if (logStats8096.size > 4_096) try { val live8305 = synchronized(subscriptions) { subscriptions.keys.toHashSet() }; logStats8096.keys.retainAll(live8305) } catch (_: Throwable) {}
        val st = logStats8096.getOrPut(mint) { IntArray(3) }
        st[0]++
        if (st.size > 2) st[2] = (st[2].toLong() + lastFrameBytes8096).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (st[1] == 0) HeliusSubscriptionTelemetry7807.undecodedBytes8096.addAndGet(lastFrameBytes8096.toLong())
        // V5.0.8191 — one decoded frame used to keep a busy stream forever (5.0.8186: MINT_LOGS 162.8 MB, trade events 0):
        // a stream whose decode yield stays under 2% after 200 frames, or 2 MB, is released the same way.
        if (heliusStreamLowYield8191(st[0], st[1], if (st.size > 2) st[2].toLong() else 0L)) {
            HeliusSubscriptionTelemetry7807.lowYieldReleased8191.incrementAndGet()
            releaseUndecodable8096(mint)
            return true
        }
        if (!heliusStreamUndecodable8096(st[0], st[1], UNDECODED_RELEASE_AFTER_8096)) return false
        releaseUndecodable8096(mint)
        return true
    }

    private fun releaseUndecodable8096(mint: String, nowMs: Long = System.currentTimeMillis()) {
        undecodableUntil8096[mint] = nowMs + UNDECODABLE_HOLD_MS_8096
        if (undecodableUntil8096.size > 2_000) undecodableUntil8096.entries.removeIf { it.value < nowMs }
        logStats8096.remove(mint)
        val serverId = synchronized(subscriptions) { if (subscriptions.containsKey(mint)) subscriptions.remove(mint) else return }
        subscriptionStartedAt.remove(mint)
        subscriptionToMint7765.entries.removeIf { it.value == mint }
        serverId?.let { sendUnsubscribe7803("logsUnsubscribe", it) }
        HeliusSubscriptionTelemetry7807.undecodableReleased8096.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_UNDECODABLE_RELEASED_8096") } catch (_: Throwable) {}
        publishGauges7807()
    }

    private fun undecodableNow8096(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        (undecodableUntil8096[mint] ?: 0L) > nowMs

    private fun u64le7765(b: ByteArray, off: Int): Double {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return if (v < 0) v.toDouble() + 18446744073709551616.0 else v.toDouble()
    }

    /**
     * Parse account change notifications — detect large wallet moves.
     * We track dev wallets and large holders for early warning.
     */
    private fun parseAccountNotification(value: JSONObject, wallet: String) {
        if (wallet.isBlank()) return
        val lamports = value.optLong("lamports", 0L)
        val solBalance = lamports / 1_000_000_000.0
        if (solBalance > 0) dispatchCallback7863 { onLargeWalletMove(wallet, "", solBalance, false) }
    }

    /** V5.0.7807 — drop a desired mint whose subscribe was refused/never ACKed, if still unfilled. */
    private fun releaseUnackedMint7807(mint: String) {
        synchronized(subscriptions) {
            if (!requestToMint7765.containsValue(mint) && subscriptions.containsKey(mint) && subscriptions[mint] == null) {
                subscriptions.remove(mint)
                subscriptionStartedAt.remove(mint)
            }
        }
    }

    /** V5.0.7807 — same for a wallet: free the slot so a later watchWallet can retry. */
    private fun releaseUnackedWallet7807(wallet: String) {
        if (walletServerSubscription7803.containsKey(wallet)) return
        synchronized(watchedWallets) { watchedWallets.remove(wallet) }
    }

    /**
     * V5.0.7807 — pending requests whose ACK never arrived expire after
     * REQUEST_ACK_TIMEOUT_MS_7807; a hard cap trims the oldest ids beyond
     * MAX_PENDING_REQUESTS_7807. Request maps can no longer grow without bound.
     */
    private fun expireStaleRequests7807(now: Long) {
        var expired = 0
        val stale = requestSentAtMs7807.entries.filter { now - it.value > REQUEST_ACK_TIMEOUT_MS_7807 }.map { it.key }
        val overflow = (requestToMint7765.size + requestToWallet7803.size) - MAX_PENDING_REQUESTS_7807
        val trimmed = if (overflow > 0) (requestToMint7765.keys + requestToWallet7803.keys).sorted().take(overflow) else emptyList()
        (stale + trimmed).toSet().forEach { id ->
            requestSentAtMs7807.remove(id)
            requestToMint7765.remove(id)?.let { mint -> releaseUnackedMint7807(mint); expired++ }
            requestToWallet7803.remove(id)?.let { wallet -> releaseUnackedWallet7807(wallet); expired++ }
        }
        if (expired > 0) {
            HeliusSubscriptionTelemetry7807.expiredRequests.addAndGet(expired.toLong())
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_SUB_ACK_EXPIRED_7807") } catch (_: Throwable) {}
        }
    }

    private fun unsubscribeOrphan7807(method: String, serverSubscriptionId: Int) {
        if (serverSubscriptionId < 0) return
        val key = "$method:$serverSubscriptionId"
        val already = synchronized(recentUnsubscribed7807) { key in recentUnsubscribed7807 }
        if (already) return
        HeliusSubscriptionTelemetry7807.orphanUnsubscribes.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_ORPHAN_NOTIFICATION_UNSUBSCRIBED_7807") } catch (_: Throwable) {}
        sendUnsubscribe7803(method, serverSubscriptionId)
    }

    /** V5.0.7807 — cardinality gauges for the PipelineHealthCollector dump. */
    private fun publishGauges7807() {
        try {
            HeliusSubscriptionTelemetry7807.desiredTokenSubs = synchronized(subscriptions) { subscriptions.size }
            HeliusSubscriptionTelemetry7807.serverTokenSubs = subscriptionToMint7765.size
            HeliusSubscriptionTelemetry7807.requestMapSize = requestToMint7765.size + requestToWallet7803.size
            HeliusSubscriptionTelemetry7807.walletSubs = synchronized(watchedWallets) { watchedWallets.size }
            HeliusSubscriptionTelemetry7807.serverWalletSubs = walletServerSubscription7803.size
        } catch (_: Throwable) {}
    }

    private fun sendUnsubscribe7803(method: String, serverSubscriptionId: Int) {
        if (serverSubscriptionId < 0) return
        // V5.0.7807 — remember (bounded) so an in-flight notification for the same id
        // does not trigger a second unsubscribe through the orphan path.
        synchronized(recentUnsubscribed7807) {
            recentUnsubscribed7807.add("$method:$serverSubscriptionId")
            if (recentUnsubscribed7807.size > MAX_UNSUB_DEDUPE_7807) {
                val it = recentUnsubscribed7807.iterator()
                if (it.hasNext()) { it.next(); it.remove() }
            }
        }
        ws?.send(JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", idCounter.getAndIncrement())
            put("method", method)
            put("params", JSONArray().put(serverSubscriptionId))
        }.toString())
    }

    private fun scheduleReconnect() {
        if (!running) return
        if (!reconnectScheduled7803.compareAndSet(false, true)) return
        val delay = maxOf(reconnectDelay, quotaRemainingMs8790())
        reconnectDelay = (reconnectDelay * 2).coerceAtMost(30_000L)
        reconnectScheduler7803.schedule({
            reconnectScheduled7803.set(false)
            if (running && ws == null) {
                if (quotaRemainingMs8790() > 0L) scheduleReconnect() else doConnect()
            }
        }, delay, TimeUnit.MILLISECONDS)
    }
}

/**
 * V5.0.7807 — Helius subscription memory/cardinality telemetry, surfaced as one line
 * in PipelineHealthCollector's dump. Gauges are written by HeliusWebSocket on every
 * membership change; counters are monotonic for the process. Field Manual L240:
 * measure the feed, don't assume it.
 */
object HeliusSubscriptionTelemetry7807 {
    @Volatile internal var desiredTokenSubs: Int = 0
    @Volatile internal var serverTokenSubs: Int = 0
    @Volatile internal var requestMapSize: Int = 0
    @Volatile internal var walletSubs: Int = 0
    @Volatile internal var serverWalletSubs: Int = 0
    @Volatile internal var pinnedHeld: Int = 0
    @Volatile internal var cap8666: Int = 12
    @Volatile internal var bytesPerMin8666: Long = 0L
    @Volatile internal var heapPct8666: Int = 0
    internal val evictions = AtomicInteger(0)
    internal val lateAckUnsubscribes = AtomicInteger(0)
    internal val reconnectResubscribes = AtomicInteger(0)
    internal val expiredRequests = java.util.concurrent.atomic.AtomicLong(0L)
    internal val orphanUnsubscribes = AtomicInteger(0)
    // V5.0.7819 — subscribe attempts refused because the id is not a Solana mint
    // (stock/FX/metal/commodity/perps tickers, non-Solana crypto), held positions
    // dropped from the pinned set for the same reason, socket re-opens after the
    // first, and why each reconnect happened. Field Manual L240: measure the feed.
    internal val nonSolanaRejected7819 = AtomicInteger(0)
    @Volatile internal var pinnedExcludedNonSolana7819: Int = 0
    internal val reconnects7819 = AtomicInteger(0)
    /** V5.0.8096 — log frames received / decoded into a trade, frames' bytes, releases of streams that never decode. */
    internal val logFrames8096 = java.util.concurrent.atomic.AtomicLong(0L)
    internal val logFramesDecoded8096 = java.util.concurrent.atomic.AtomicLong(0L)
    internal val undecodedBytes8096 = java.util.concurrent.atomic.AtomicLong(0L)
    internal val undecodableReleased8096 = AtomicInteger(0)
    /** V5.0.8191 — streams released for a decode yield under 2%, and PumpSwap Buy/Sell events decoded. */
    internal val lowYieldReleased8191 = AtomicInteger(0)
    internal val pumpSwapDecoded8191 = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile internal var deflate8096: String = "unknown"
    private val reconnectReasons7819 = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private const val MAX_REASON_KEYS_7819 = 24

    internal fun noteReconnect7819(reason: String) {
        val key7819 = reason.take(48)
        val slot7819 = reconnectReasons7819[key7819]
            ?: if (reconnectReasons7819.size < MAX_REASON_KEYS_7819) reconnectReasons7819.getOrPut(key7819) { AtomicInteger(0) }
            else reconnectReasons7819.getOrPut("OTHER") { AtomicInteger(0) }
        slot7819.incrementAndGet()
    }

    internal fun reconnectReasonsText7819(): String =
        reconnectReasons7819.entries.sortedByDescending { it.value.get() }
            .joinToString(",", "[", "]") { "${it.key}=${it.value.get()}" }

    fun line7807(): String =
        "desiredTokenSubs=$desiredTokenSubs serverTokenSubs=$serverTokenSubs requestMapSize=$requestMapSize " +
            "adaptiveCap8666=$cap8666 wsMBpm8666=${"%.1f".format(bytesPerMin8666 / 1_000_000.0)} heapPct8666=$heapPct8666 " +
            "walletSubs=$walletSubs serverWalletSubs=$serverWalletSubs pinnedHeld=$pinnedHeld " +
            "evictions=${evictions.get()} lateAckUnsubscribes=${lateAckUnsubscribes.get()} " +
            "reconnectResubscribes=${reconnectResubscribes.get()} expiredRequests=${expiredRequests.get()} " +
            "orphanUnsubscribes=${orphanUnsubscribes.get()} " +
            "nonSolanaRejected=${nonSolanaRejected7819.get()} pinnedExcludedNonSolana=$pinnedExcludedNonSolana7819 " +
            "reconnects=${reconnects7819.get()} reconnectReasons=${reconnectReasonsText7819()} " +
            "logFrames8096=${logFrames8096.get()} decoded=${logFramesDecoded8096.get()} undecodedMB=${"%.1f".format(undecodedBytes8096.get() / 1_048_576.0)} " +
            "undecodableReleased=${undecodableReleased8096.get()} wireDeflate=$deflate8096 " +
            "lowYieldReleased8191=${lowYieldReleased8191.get()} pumpSwapDecoded8191=${pumpSwapDecoded8191.get()}"
}

/** Pure (V5.0.8191): a stream whose decode yield is under 2% after 200 frames or 2 MB of frames is not worth its bytes. */
internal fun heliusStreamLowYield8191(frames: Int, decoded: Int, bytes: Long): Boolean =
    (frames >= 200 || (bytes >= 2L * 1_048_576L && frames >= 40)) && decoded.toLong() * 50L < frames.toLong()

/** Decoder scale is 1e9 quote and 1e6 base. Pool identity determines the economic units. */
internal class PumpSwapEvent8191(
    val isBuy: Boolean, val sol: Double, val tokens: Double, val user: String,
    /** V5.0.8307 — the pool the swap executed on and the event's own block timestamp (seconds; 0 = unstated). */
    val pool: String = "", val tsSec: Long = 0L,
    /** V5.0.9754 — the pool's own price before and after this swap, from the reserves the event states; null when unstated. */
    val moved9754: com.lifecyclebot.engine.truth.PrintWitness8750.Moved9754? = null,
) {
    fun inSol9100(baseDecimals: Int, quoteDecimals: Int, quoteSol: Double): PumpSwapEvent8191? {
        if (baseDecimals !in 0..18 || quoteDecimals !in 0..18 || !quoteSol.isFinite() || quoteSol <= 0.0) return null
        val valueSol = sol * Math.pow(10.0, (9 - quoteDecimals).toDouble()) * quoteSol
        val quantity = tokens * Math.pow(10.0, (6 - baseDecimals).toDouble())
        if (!valueSol.isFinite() || valueSol <= 0 || !quantity.isFinite() || quantity <= 0) return null
        val k = (valueSol / quantity) / (sol / tokens)
        return PumpSwapEvent8191(isBuy, valueSol, quantity, user, pool, tsSec,
            moved9754?.let { com.lifecyclebot.engine.truth.PrintWitness8750.Moved9754(it.before * k, it.after * k) })
    }
}

internal object PumpSwapEvents8191 {
    private val PUMPSWAP_BUY_DISC_8191 = byteArrayOf(103, 244.toByte(), 82, 31, 44, 245.toByte(), 119, 119)
    private val PUMPSWAP_SELL_DISC_8191 = byteArrayOf(62, 47, 55, 10, 165.toByte(), 3, 220.toByte(), 42)

    private fun u64At8191(b: ByteArray, off: Int): Double {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return if (v < 0) v.toDouble() + 18446744073709551616.0 else v.toDouble()
    }

    /**
     * 8870: PumpSwap's appended virtual_quote_reserves is signed i128, not another SOL amount or a u64.
     * The official pump_amm IDL puts it after four cashback/buyback u64s; BuyEvent also has an earlier Borsh
     * ix_name string at 401, whereas SellEvent's fee tail starts at 360. Older complete event variants end before
     * this append and mean zero. A partially present field is not an older version and cannot be guessed as zero.
     */
    internal fun virtualQuoteReserves8870(b: ByteArray, buy: Boolean): java.math.BigInteger? {
        var at = if (buy) 401 else 360
        if (b.size <= at) return java.math.BigInteger.ZERO // legacy common / creator / volume tails
        if (buy) {
            if (b.size - at < 4) return null
            var nameLength = 0L
            for (i in 0 until 4) nameLength = nameLength or ((b[at + i].toLong() and 0xFF) shl (8 * i))
            at += 4
            if (nameLength > b.size - at) return null
            at += nameLength.toInt()
        }
        val feeTailBytes = b.size - at
        if (feeTailBytes <= 32) return if (feeTailBytes % 8 == 0) java.math.BigInteger.ZERO else null
        at += 32
        if (b.size - at < 16) return null
        val value = java.math.BigInteger(b.copyOfRange(at, at + 16).reversedArray())
        // Known later appends: can_boost bool, base_supply u64, and three fee/reward u64s. EOF at a field
        // boundary stays compatible with older revisions; a partial known field is malformed, future appends are ignored.
        val after = b.size - at - 16
        if (after > 0 && (b[at + 16].toInt() and 0xFF) !in 0..1) return null
        if (after in 2..33 && (after - 1) % 8 != 0) return null
        return value
    }

    internal fun effectiveQuoteReserves8870(b: ByteArray, buy: Boolean): Double? {
        if (b.size < 184) return null
        val virtual = virtualQuoteReserves8870(b, buy) ?: return null
        // Add in integer base units first: subtracting signed fee reserves after Double conversion can lose the
        // remaining balance (or turn a nonpositive result positive) near the u64 boundary.
        val raw = java.math.BigInteger(1, b.copyOfRange(56, 64).reversedArray())
        val effective = raw.add(virtual)
        if (effective.signum() <= 0) return null
        return effective.toDouble().takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Pure (V5.0.8191): PumpSwap (pump AMM) BuyEvent / SellEvent — discriminator(8) timestamp i64, base amount u64, max/min
     * quote u64, user base / quote reserves u64 x2, pool base / quote reserves u64 x2, quote amount u64, lp fee bps, lp fee,
     * protocol fee bps, protocol fee, quote with/without lp fee, user quote amount (u64 each), pool(32), user(32). Null for
     * any other event, a short buffer, or a swap whose own price is more than 25% from the effective pool reserves' price
     * and (V5.0.9754) from the price a swap of its size gets from those reserves: they are the reserves BEFORE the swap (five
     * live events matched the vaults' pre-balances exactly), so a sale that took half the pool was refused as unreadable.
     * Unit conversion is only for the existing verified wSOL/pump.fun pool domain. Callers must prove the pool's
     * base/quote mapping before publishing; decoding alone does not prove either mint or its decimals.
     */
    fun decode8191(b: ByteArray): PumpSwapEvent8191? {
        if (b.size < 184) return null
        val buy = (0 until 8).all { b[it] == PUMPSWAP_BUY_DISC_8191[it] }
        val sell = !buy && (0 until 8).all { b[it] == PUMPSWAP_SELL_DISC_8191[it] }
        if (!buy && !sell) return null
        val baseRaw = u64At8191(b, 16)
        val poolBase = u64At8191(b, 48)
        val poolQuote = effectiveQuoteReserves8870(b, buy) ?: return null
        val quoteRaw = u64At8191(b, 64)
        if (!(baseRaw > 0.0 && quoteRaw > 0.0 && poolBase > 0.0 && poolQuote > 0.0)) return null
        val px = quoteRaw / baseRaw
        val poolPx = poolQuote / poolBase
        if (!(px.isFinite() && poolPx.isFinite()) || px <= 0.0) return null
        val baseAfter = if (buy) poolBase - baseRaw else poolBase + baseRaw
        val quoteAfter = if (buy) poolQuote + quoteRaw else poolQuote - quoteRaw
        val sized = baseAfter > 0.0 && quoteAfter > 0.0 && kotlin.math.abs(px / (poolQuote / baseAfter) - 1.0) <= 0.25   // V5.0.9754
        if (kotlin.math.abs(px / poolPx - 1.0) > 0.25 && !sized) return null
        val user = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 152) } catch (_: Throwable) { "" }
        val pool = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 120) } catch (_: Throwable) { "" }   // V5.0.8307
        var ts = 0L
        for (k in 7 downTo 0) ts = (ts shl 8) or (b[8 + k].toLong() and 0xFF)
        // V5.0.8952 — the pool's virtual quote reserves as of this swap: the vault-balance price reads it (OnChainDepth8038)
        try { virtualQuoteReserves8870(b, buy)?.let { PoolVirtualQuote8952.note8952(pool, it.toDouble()) } } catch (_: Throwable) {}
        return PumpSwapEvent8191(buy, quoteRaw / 1e9, baseRaw / 1e6, user, pool, if (ts > 0L) ts else 0L,
            if (sized) com.lifecyclebot.engine.truth.PrintWitness8750.Moved9754(poolPx / 1e3, quoteAfter / baseAfter / 1e3) else null)
    }
}

/** Pure (V5.0.8096): a log stream that delivered [frames] frames and decoded none once [after] is reached. */
internal fun heliusStreamUndecodable8096(frames: Int, decoded: Int, after: Int = 40): Boolean = decoded == 0 && frames >= after

/**
 * V5.0.7819 — Helius (WS logsSubscribe, DAS getAssetBatch, pump-curve RPC) is a
 * Solana data source. A base58 32–44 char id is the backstop identity test: stock,
 * FX, metal, commodity and perps tickers, `solana|`-prefixed alt identities, `cg:`
 * ids and EVM 0x addresses all fail it. Field Manual L186.
 */
object HeliusSolanaScope7819 {
    /** V5.0.9728 — asked many times per coin check: the 32-44 base58 letters are read in place (was a regex Matcher each time). */
    fun isSolanaMint7819(id: String?): Boolean {
        if (id == null || id.length !in 32..44) return false
        for (c in id) if (!(c in '1'..'9' || c in 'A'..'Z' && c != 'I' && c != 'O' || c in 'a'..'z' && c != 'l')) return false
        return true
    }

    /** Filter a batch to Solana mints; counts what was dropped. */
    fun solanaMintsOnly7819(ids: List<String>): List<String> {
        val kept7819 = ids.filter { isSolanaMint7819(it) }
        val dropped7819 = ids.size - kept7819.size
        if (dropped7819 > 0) {
            HeliusSubscriptionTelemetry7807.nonSolanaRejected7819.addAndGet(dropped7819)
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_RPC_NON_SOLANA_ID_DROPPED_7819") } catch (_: Throwable) {}
        }
        return kept7819
    }
}

/** V5.0.7948 — pure: desired subscriptions that are neither pinned (held) nor still wanted by [keep]. */
internal fun releasableSubs7948(desired: List<String>, pinned: Set<String>, keep: (String) -> Boolean): List<String> =
    desired.filter { it !in pinned && !keep(it) }

/** V5.0.7867 — pure: held mints first, then the rest newest-first ([eldestFirst] is map order). */
internal fun resubscribeOrder7867(eldestFirst: List<String>, held: Set<String>): List<String> {
    val newestFirst = eldestFirst.asReversed()
    return newestFirst.filter { it in held } + newestFirst.filterNot { it in held }
}
