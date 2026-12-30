package com.lifecyclebot.network

import com.lifecyclebot.engine.ApiBackoff
import com.lifecyclebot.engine.ErrorLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.484 — Helius Enhanced WebSocket for whale-wallet activity streaming.
 *
 * Replaces polling-based InsiderWalletTracker with push notifications. As
 * soon as a tracked whale wallet emits a transaction, Helius's LaserStream
 * pushes the parsed tx over WebSocket — typically 200-500ms before
 * normal RPC confirmations propagate. This gives the bot a meaningful
 * head-start on copy-trading insider flows.
 *
 * Endpoint: wss://atlas-mainnet.helius-rpc.com/?api-key=<KEY>
 * Method: transactionSubscribe with accountInclude filter (up to 50k addrs)
 * Free on Helius Developer tier (already in env via cfg.heliusApiKey).
 *
 * Usage:
 *   HeliusEnhancedWS.start(apiKey, watchedWallets) { signature, accounts, fee, ... -> ... }
 *   HeliusEnhancedWS.updateWatchlist(newAccountList)  // hot-swap without disconnect
 *   HeliusEnhancedWS.stop()
 */
object HeliusEnhancedWS {
    private const val TAG = "HeliusEnhancedWS"
    private const val URL_TEMPLATE = "wss://atlas-mainnet.helius-rpc.com/?api-key=%s"

    private val running = AtomicBoolean(false)
    private val queuedChars9291 = java.util.concurrent.atomic.AtomicLong()
    private val droppedFrames9291 = java.util.concurrent.atomic.AtomicLong()
    private val programWorker9291 by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 15L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(96),
            { r -> Thread(r, "enhanced-tape").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy()).apply { allowCoreThreadTimeOut(true) }
    }
    private val reconnectAttempt = AtomicLong(0L)
    private val reconnectPending8795 = AtomicBoolean(false)
    private val lifecycleEpoch8795 = AtomicLong(0L)
    private val nextRpcId = AtomicLong(420L)
    // A superseded/expired subscribe request can still create a server stream. Retire only
    // its exact numeric ACK; unsubscribe RPC IDs are never candidates for this cleanup.
    private val subscribeRequests9863 = LinkedHashSet<Long>()
    private val orphanAttempt9863 = LinkedHashMap<Long, Long>()

    private fun trackSubscribe9863(id: Long) = synchronized(subscribeRequests9863) {
        subscribeRequests9863.add(id)
        while (subscribeRequests9863.size > 256) subscribeRequests9863.remove(subscribeRequests9863.first())
    }

    private fun finishSubscribe9863(id: Long): Boolean = synchronized(subscribeRequests9863) {
        subscribeRequests9863.remove(id)
    }

    @Synchronized
    private fun retireUnknown9863(socket: WebSocket, id: Long, exactLateAck: Boolean) {
        if (!socketOpen8795 || ws !== socket ||
            !EnhancedSubscriptionFence9863.retireUnknown(id, curveSubId8354, tapeSubId8307, subscriptionId,
                curveReqId8354 >= 0L || tapeReqId8307 >= 0L || whaleReqId8307 >= 0L, exactLateAck)) return
        val now = System.currentTimeMillis()
        synchronized(orphanAttempt9863) {
            val last = orphanAttempt9863[id]
            if (last != null && now - last in 0L until 5_000L) return
            if (!socket.send(JSONObject().put("jsonrpc", "2.0").put("id", nextRpcId.getAndIncrement())
                    .put("method", "transactionUnsubscribe").put("params", JSONArray().put(id)).toString())) return
            orphanAttempt9863[id] = now
            while (orphanAttempt9863.size > 128) orphanAttempt9863.remove(orphanAttempt9863.keys.first())
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_ENHANCED_ORPHAN_UNSUBSCRIBE_9863") } catch (_: Throwable) {}
    }

    @Volatile private var ws: WebSocket? = null
    // 8795 — a non-null OkHttp WebSocket is not proof it is connected.
    // onFailure/onClosed formerly left the dead socket object and ACK ids
    // visible for the entire reconnect backoff (up to 15 min after a 429).
    @Volatile private var socketOpen8795 = false
    @Volatile private var client: OkHttpClient? = null
    @Volatile private var apiKey: String = ""
    @Volatile private var watchedAccounts: List<String> = emptyList()
    /** V5.0.7881 — every wallet asked for, in priority order; watchedAccounts is the affordable prefix. */
    @Volatile private var requestedAccounts: List<String> = emptyList()
    @Volatile private var lastWidthCheckMs7881 = 0L
    private const val WIDTH_CHECK_MS_7881 = 5L * 60_000L
    @Volatile private var subscriptionId: Long = -1L
    @Volatile private var onTxCb: ((sig: String, accounts: List<String>, raw: JSONObject) -> Unit)? = null

    // ── V5.0.8307 — the parsed trade tape for held / near-decision mints rides this socket (PumpSwapTape8307) ──
    @Volatile private var tapeAccounts8307: List<String> = emptyList()
    @Volatile private var tapeIncluded8307: Set<String> = emptySet()
    @Volatile private var tapeSubId8307: Long = -1L
    @Volatile private var tapeReqId8307: Long = -1L
    @Volatile private var whaleReqId8307: Long = -1L
    @Volatile private var tapeReqAtMs8795 = 0L
    @Volatile private var whaleReqAtMs8795 = 0L
    @Volatile private var tapeSubscribedAtMs8307 = 0L
    @Volatile private var tapeRetryAtMs8794 = 0L
    @Volatile private var capability8307 = "UNPROBED"
    @Volatile private var lastError8307 = "-"
    private val tapeResubs8307 = AtomicLong(0L)
    private const val TAPE_RESUB_MIN_MS_8307 = 60_000L

    /** Pure: the plan capability an Enhanced-WS JSON-RPC error states (UNSUPPORTED for a method / plan refusal, else ERROR). */
    internal fun capabilityFromError8307(code: Int, message: String): String {
        val m = message.lowercase()
        // 8794: a provider message such as "monthly plan credits exhausted"
        // contains "plan" but is NOT evidence that transactionSubscribe is
        // unsupported. Misclassifying it permanently disabled tape re-subscribe.
        if (retryableSubscriptionRefusal8794(code, message)) return "RETRYABLE_QUOTA"
        return if (code == -32601 || m.contains("not supported") || m.contains("not available") || m.contains("plan") ||
            m.contains("upgrade") || m.contains("method not found")) "UNSUPPORTED_PLAN" else "ERROR"
    }

    /** Pure: may the tape subscription be re-sent now ([last] = previous send; an empty previous set re-sends at once)? */
    internal fun tapeResubDue8307(prevEmpty: Boolean, lastMs: Long, nowMs: Long): Boolean =
        prevEmpty || nowMs - lastMs >= TAPE_RESUB_MIN_MS_8307

    fun capabilityLine8307(): String =
        "enhancedWs=$capability8307 socket=${if (connectedFeed8795(running.get(), socketOpen8795, ws != null)) "OPEN" else "DOWN"} whaleSub=${if (whaleSubLive8361()) "ACK" else if (whaleReqId8307 >= 0L && socketOpen8795) "PENDING" else "NONE"} whaleAccounts=${watchedAccounts.size} whaleDetail9887=$whaleDetail9887 whaleFellBack9887=${whaleFellBack9887.get()} " +
            "tapeSub=${if (socketOpen8795 && tapeSubId8307 >= 0L) "ACK" else if (tapeReqId8307 >= 0L && socketOpen8795) "PENDING" else "NONE"} programQueuedChars=${queuedChars9291.get()} programDropped=${droppedFrames9291.get()} tapeMints=${tapeAccounts8307.size} tapeResubs=${tapeResubs8307.get()} lastError=$lastError8307 " +
            "curveSub8354=${curveSubState8354()} curveRetryS8794=${((curveRetryAtMs8794 - System.currentTimeMillis()).coerceAtLeast(0L) / 1000L)} " +
            "tapeRetryS8794=${((tapeRetryAtMs8794 - System.currentTimeMillis()).coerceAtLeast(0L) / 1000L)}"

    // ── V5.0.8354 — ONE program-wide subscription on the pump.fun bonding-curve program (HeliusCurveTape8354) ──
    @Volatile private var curveWanted8354 = false
    @Volatile private var curveReqId8354 = -1L
    @Volatile private var curveSubId8354 = -1L
    @Volatile private var curveRefused8354 = "-"
    @Volatile private var curveReqAtMs8794 = 0L
    // 8794: subscription-level quota refusals do not close the websocket.
    // Previously a 429 stuck in curveRefused8354 forever, even after the user
    // replenished credits: the curve transport never re-probed. Keep permanent
    // plan/invalid-request refusals parked, but retry transient provider faults.
    @Volatile private var curveRetryAtMs8794 = 0L
    private const val CURVE_RETRY_MS_8794 = 15L * 60_000L

    internal fun retryableSubscriptionRefusal8794(code: Int, message: String): Boolean {
        val m = message.lowercase()
        return code == 429 || code == -32005 || code in 500..599 ||
            m.contains("quota") || m.contains("credit") || m.contains("rate limit") ||
            m.contains("too many requests") || m.contains("temporarily unavailable")
    }

    internal fun retryDue8794(untilMs: Long, nowMs: Long): Boolean =
        untilMs > 0L && nowMs >= untilMs

    /** Lost subscribe ACK must not leave a program stream PENDING forever. */
    internal fun curveAckOverdue8794(requestId: Long, sentAtMs: Long, nowMs: Long): Boolean =
        requestId >= 0L && sentAtMs > 0L && nowMs - sentAtMs >= 90_000L

    @Synchronized
    private fun recoverTransientCurveRefusal8794(nowMs: Long = System.currentTimeMillis()) {
        if (curveAckOverdue8794(curveReqId8354, curveReqAtMs8794, nowMs)) {
            curveReqId8354 = -1L
            curveReqAtMs8794 = 0L
            curveRefused8354 = "ACK_TIMEOUT_8794"
            curveRetryAtMs8794 = nowMs + 60_000L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_CURVE_ACK_TIMEOUT_8794") } catch (_: Throwable) {}
        }
        // A tape/whale 429 marks the entire enhanced capability retryable.
        // Clearing only the curve-specific refusal is insufficient: when no
        // tape account is queued there may never be another ACK to turn a
        // RETRYABLE_QUOTA capability back into a probeable one.
        if (capability8307 == "RETRYABLE_QUOTA" && retryDue8794(tapeRetryAtMs8794, nowMs)) {
            capability8307 = "UNPROBED"
            tapeRetryAtMs8794 = 0L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WS_QUOTA_REPROBE_8794") } catch (_: Throwable) {}
        }
        if (retryDue8794(curveRetryAtMs8794, nowMs)) {
            curveRetryAtMs8794 = 0L
            curveRefused8354 = "-"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_CURVE_QUOTA_REPROBE_8794") } catch (_: Throwable) {}
        }
    }

    internal fun enhancedCanProbe8794(capability: String): Boolean =
        capability == "OK" || capability == "UNPROBED"

    internal fun connectedFeed8795(running: Boolean, open: Boolean, socketPresent: Boolean): Boolean =
        running && open && socketPresent

    /**
     * A 429 at the WebSocket handshake can be a burst limit OR exhausted credits. A fixed 15-minute
     * wait hid the owner's credit refill for the entire cooldown. Respect Retry-After when present;
     * otherwise probe infrequently with a bounded exponential delay (1, 2, 4, 8, 15 minutes).
     * The reconnect lease below ensures only one outstanding probe for each socket generation.
     */
    internal fun retry429DelayMs8797(failures: Long, retryAfter: String?): Long {
        val serverMs = retryAfter?.trim()?.toLongOrNull()?.takeIf { it > 0L }?.let { s ->
            if (s > 900L) 900_000L else s * 1000L
        }
        if (serverMs != null) return serverMs.coerceIn(15_000L, 900_000L)
        val shift = (failures - 1L).coerceIn(0L, 4L).toInt()
        return (60_000L shl shift).coerceAtMost(900_000L)
    }

    /**
     * A connected but unprobed socket may try its FIRST program subscription.
     * Previously capability=UNPROBED required another whale/tape ACK before
     * selecting the curve transport; when neither feed had an ACK, nothing
     * ever sent the request that could establish capability in the first place.
     * Explicit plan and quota refusals remain excluded until recovered.
     */
    fun enhancedOk8354(): Boolean {
        recoverTransientCurveRefusal8794()
        return connectedFeed8795(running.get(), socketOpen8795, ws != null) && enhancedCanProbe8794(capability8307) &&
            curveRefused8354 == "-"
    }

    fun curveSubState8354(): String = when {
        curveSubId8354 >= 0L -> "ACK"
        curveReqId8354 >= 0L -> "PENDING"
        curveRefused8354 != "-" -> "REFUSED_$curveRefused8354"
        else -> "NONE"
    }

    /** HeliusCurveTape8354: the program subscription on (sent once, re-sent on every new socket) or off. */
    @Synchronized
    fun setCurveProgram8354(on: Boolean) {
        val was = curveWanted8354
        curveWanted8354 = on
        val sock = ws?.takeIf { socketOpen8795 } ?: return
        try {
            if (on && curveSubId8354 < 0L && curveReqId8354 < 0L) sendCurveSubscribe8354(sock)
            else if (!on && was) sendCurveUnsubscribe8354(sock)
        } catch (_: Throwable) {}
    }

    @Synchronized
    private fun sendCurveSubscribe8354(socket: WebSocket) {
        if (capability8307 == "UNSUPPORTED_PLAN" || curveRefused8354 != "-") return
        val id = nextRpcId.getAndIncrement()
        curveReqId8354 = id
        curveReqAtMs8794 = System.currentTimeMillis()
        trackSubscribe9863(id)
        val queued8794 = socket.send(JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "transactionSubscribe")
            put("params", JSONArray().apply {
                put(JSONObject().put("accountInclude", JSONArray().put(HeliusCurveTape8354.PUMP_PROGRAM_8354)).put("vote", false).put("failed", false))
                put(JSONObject().apply {
                    put("commitment", "processed")
                    // V5.0.8829 — base64, not jsonParsed: the program tape reads only the signature, meta.err and meta.logMessages
                    // (HeliusCurveTape8354.onEnhancedTx8354), which stay JSON either way; the parsed message and parsed inner
                    // instructions were most of each frame. The 8820 run held the tape in its per-mint fallback (stepDowns=6)
                    // while the day's Helius credits stood at 21 % of the plan: the bytes, not the credits, switched it off.
                    put("encoding", "base64")
                    put("transactionDetails", "full")
                    put("showRewards", false)
                    put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)
                })
            })
        }.toString())
        // OkHttp returns false when a frame was never queued. An unacknowledged
        // request ID otherwise leaves the program subscription PENDING forever.
        if (!queued8794) {
            finishSubscribe9863(id)
            curveReqId8354 = -1L
            curveReqAtMs8794 = 0L
            curveRefused8354 = "SOCKET_SEND_NOT_QUEUED_8794"
            curveRetryAtMs8794 = System.currentTimeMillis() + 60_000L
        }
    }

    @Synchronized
    private fun sendCurveUnsubscribe8354(socket: WebSocket) {
        val sub = curveSubId8354
        curveSubId8354 = -1L
        curveReqId8354 = -1L
        curveReqAtMs8794 = 0L
        if (sub < 0L) return
        socket.send(JSONObject().put("jsonrpc", "2.0").put("id", nextRpcId.getAndIncrement())
            .put("method", "transactionUnsubscribe").put("params", JSONArray().put(sub)).toString())
    }

    /**
     * DataOrchestrator (every 10 s): the mints whose every swap should arrive parsed. Re-subscribes at most once a minute
     * (a set that only reorders never re-subscribes). No socket / not running: remembered for the next open.
     */
    @Synchronized
    fun updateTapeAccounts8307(accounts: List<String>, nowMs: Long = System.currentTimeMillis()) {
        // V5.0.9369 — the per-mint full-transaction tape runs only while the day is under its 2 GB pace (DataBudget9369)
        val next = if (!DataBudget9369.perMintTapeAllowed9369(nowMs)) emptyList()
            else accounts.filter { it.isNotBlank() }.distinct().take(PumpSwapTape8307.TAPE_MAX_8307 + 8)
        // This is invoked by the orchestrator every 10 seconds. A live socket
        // with a lost whale ACK cannot otherwise recover: whale filters may
        // remain unchanged indefinitely after the original request.
        recoverMissingSubscriptionAcks8795(nowMs)
        if (next.toSet() == tapeAccounts8307.toSet() && (EnhancedSubscriptionFence9863.liveOrPending(tapeSubId8307, tapeReqId8307) || next.isEmpty())) return
        if (!tapeResubDue8307(tapeAccounts8307.isEmpty(), tapeSubscribedAtMs8307, nowMs)) return
        tapeAccounts8307 = next
        val sock = ws?.takeIf { socketOpen8795 } ?: return
        try { sendTapeSubscribe8307(sock, nowMs) } catch (_: Throwable) {}
    }

    @Synchronized
    private fun sendTapeSubscribe8307(socket: WebSocket, nowMs: Long = System.currentTimeMillis()) {
        if (capability8307 == "UNSUPPORTED_PLAN") return
        if (nowMs < tapeRetryAtMs8794) return // Quota refill retry, not a permanent plan refusal.
        if (tapeSubId8307 >= 0) {
            socket.send(JSONObject().put("jsonrpc", "2.0").put("id", nextRpcId.getAndIncrement())
                .put("method", "transactionUnsubscribe").put("params", JSONArray().put(tapeSubId8307)).toString())
            tapeSubId8307 = -1L
        }
        tapeReqId8307 = -1L
        tapeReqAtMs8795 = 0L
        tapeIncluded8307 = tapeAccounts8307.toSet()
        tapeSubscribedAtMs8307 = nowMs
        if (tapeAccounts8307.isEmpty()) return
        val id = nextRpcId.getAndIncrement()
        tapeReqId8307 = id
        tapeReqAtMs8795 = nowMs
        tapeResubs8307.incrementAndGet()
        trackSubscribe9863(id)
        val queued8795 = socket.send(JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "transactionSubscribe")
            put("params", JSONArray().apply {
                put(JSONObject().put("accountInclude", JSONArray(tapeAccounts8307)).put("vote", false).put("failed", false))
                put(JSONObject().apply {
                    put("commitment", "confirmed")
                    put("encoding", "jsonParsed")
                    put("transactionDetails", "full")
                    put("showRewards", false)
                    put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)
                })
            })
        }.toString())
        if (!queued8795) {
            finishSubscribe9863(id)
            tapeReqId8307 = -1L
            tapeReqAtMs8795 = 0L
            tapeRetryAtMs8794 = nowMs + 60_000L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_TAPE_SEND_NOT_QUEUED_8795") } catch (_: Throwable) {}
        }
    }

    /** A missing JSON-RPC ACK is not a live subscription. Re-probe at most
     * once per 90 seconds, observing provider quota/plan backoff on the same
     * connected socket, and ignore any late ACK from an expired request. */
    @Synchronized
    private fun recoverMissingSubscriptionAcks8795(nowMs: Long) {
        val sock = ws?.takeIf { connectedFeed8795(running.get(), socketOpen8795, true) } ?: return
        if (capability8307 == "UNSUPPORTED_PLAN" || nowMs < tapeRetryAtMs8794) return
        if (curveAckOverdue8794(whaleReqId8307, whaleReqAtMs8795, nowMs)) {
            whaleReqId8307 = -1L
            whaleReqAtMs8795 = 0L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WHALE_ACK_TIMEOUT_8795") } catch (_: Throwable) {}
        }
        if (curveAckOverdue8794(tapeReqId8307, tapeReqAtMs8795, nowMs)) {
            tapeReqId8307 = -1L
            tapeReqAtMs8795 = 0L
            tapeSubscribedAtMs8307 = 0L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_TAPE_ACK_TIMEOUT_8795") } catch (_: Throwable) {}
        }
        if (watchedAccounts.isNotEmpty() && subscriptionId < 0L && whaleReqId8307 < 0L) {
            try { sendSubscribe(sock, nowMs) } catch (_: Throwable) {}
        }
    }

    @Synchronized
    fun start(
        heliusApiKey: String,
        watchAccounts: List<String>,
        onTransaction: (signature: String, accounts: List<String>, raw: JSONObject) -> Unit,
    ) {
        if (heliusApiKey.isBlank()) {
            ErrorLogger.warn(TAG, "no Helius API key — push subscription not started")
            return
        }
        if (!running.compareAndSet(false, true)) {
            ErrorLogger.warn(TAG, "already running — start() ignored")
            return
        }
        lifecycleEpoch8795.incrementAndGet()
        reconnectPending8795.set(false)
        // An explicit stop/start (including after a credit refill or key change)
        // must re-probe the new socket. Old subscription IDs and sticky refusals
        // belong to the old connection, never the new one.
        capability8307 = "UNPROBED"
        socketOpen8795 = false
        lastError8307 = "-"
        subscriptionId = -1L
        tapeSubId8307 = -1L
        tapeReqId8307 = -1L
        tapeReqAtMs8795 = 0L
        tapeRetryAtMs8794 = 0L
        whaleReqId8307 = -1L
        whaleReqAtMs8795 = 0L
        curveSubId8354 = -1L
        curveReqId8354 = -1L
        curveReqAtMs8794 = 0L
        curveRefused8354 = "-"
        curveRetryAtMs8794 = 0L
        apiKey = heliusApiKey
        requestedAccounts = watchAccounts.distinct()
        watchedAccounts = affordable7881(requestedAccounts)
        onTxCb = onTransaction
        client = SharedHttpClient.wsBuilder()
            .socketFactory(WireSockets9391.factory)   // V5.0.9391
            // V5.0.9247 — 30 s (was 20): the 4 Dec 15:48 report read falls=7 of 8 opens, every one
            //    FAILURE_SocketTimeoutException_PONG, mean open 40 s — the pong queued behind the frames, as on the standard
            //    socket at 15 s in 5.0.7947 (HeliusWebSocket's 30 s, 7948). A dead socket is still found within a minute.
            .pingInterval(30, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        connect()
    }

    /** V5.0.8361 — the smart-money subscription (whales + alpha list) is acknowledged on an open socket. */
    fun whaleSubLive8361(): Boolean = connectedFeed8795(running.get(), socketOpen8795, ws != null) && subscriptionId >= 0L

    /** V5.0.7277 — so a later discovery can tell whether to start or to update. */
    fun isRunning(): Boolean = running.get()
    fun watchedAccounts7277(): List<String> = watchedAccounts

    /**
     * V5.0.7881 — the stream is billed by the bytes it delivers. Its width is the
     * affordable prefix of the requested list (HeliusCreditEconomy7881.streamWidth:
     * the COPY signal's measured value, narrowed when the stream's spend runs ahead
     * of its paced share).
     */
    private fun affordable7881(requested: List<String>): List<String> = try {
        // V5.0.7962 — OWNER and top-trader wallets first, so the affordable prefix always watches them.
        // V5.0.9020 — the owner's named traders are watched whole; the width the copy book's record sets applies to the rest
        // (5.0.9016: 3 of 26 wallets subscribed, the list would have been cut to a fifth).
        com.lifecyclebot.engine.truth.NamedTraders9020.streamList9020(
            com.lifecyclebot.engine.ExpertWallets7962.prioritise7962(requested)) { n -> com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.streamWidth(n) }
    } catch (_: Throwable) { requested }

    // V5.0.9887 — the watched-wallet subscription's detail level (TxShape9887); "full" only after a frame lacked the balances
    @Volatile private var whaleDetail9887: String = TxShape9887.ACCOUNTS_9887
    private val whaleFellBack9887 = java.util.concurrent.atomic.AtomicLong(0L)

    /** V5.0.9887 — the same retire-then-subscribe as a watchlist change, on the full shape. */
    @Synchronized
    private fun resubscribeWhales9887(sock: WebSocket) {
        try {
            val retired = subscriptionId
            subscriptionId = -1L
            whaleReqId8307 = -1L
            whaleReqAtMs8795 = 0L
            if (retired >= 0) sock.send(JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", nextRpcId.getAndIncrement())
                put("method", "transactionUnsubscribe")
                put("params", JSONArray().put(retired))
            }.toString())
            sendSubscribe(sock)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun updateWatchlist(newAccounts: List<String>) {
        requestedAccounts = newAccounts.distinct()
        val next = affordable7881(requestedAccounts)
        if (next == watchedAccounts && EnhancedSubscriptionFence9863.liveOrPending(subscriptionId, whaleReqId8307)) return
        watchedAccounts = next
        // Re-subscribe with new filter (Helius doesn't support live filter mutation
        // on an existing subscription — easiest is unsubscribe + subscribe).
        ws?.takeIf { socketOpen8795 }?.let { sock ->
            try {
                val retired = subscriptionId
                subscriptionId = -1L
                whaleReqId8307 = -1L
                whaleReqAtMs8795 = 0L
                if (retired >= 0) {
                    sock.send(JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", nextRpcId.getAndIncrement())
                        put("method", "transactionUnsubscribe")
                        put("params", JSONArray().put(retired))
                    }.toString())
                }
                sendSubscribe(sock)
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "watchlist update failed: ${e.message?.take(80)}")
            }
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        lifecycleEpoch8795.incrementAndGet()
        reconnectPending8795.set(false)
        socketOpen8795 = false
        try { ws?.close(1000, "client stop") } catch (_: Exception) {}
        ws = null
        // V5.0.9650 — dispatcher is shared via SharedHttpClient.wsBuilder(); never shut it down from one stream.
        client = null
        ErrorLogger.info(TAG, "stopped")
    }

    @Synchronized
    private fun connect() {
        if (!running.get()) return
        socketOpen8795 = false
        val url = URL_TEMPLATE.format(apiKey)
        val req = Request.Builder().url(url).build()
        ErrorLogger.info(TAG, "🔌 connecting (attempt ${reconnectAttempt.get() + 1}, watching ${watchedAccounts.size} accounts)")
        ws = client?.newWebSocket(req, listener)
    }

    @Synchronized
    private fun sendSubscribe(socket: WebSocket, nowMs: Long = System.currentTimeMillis()) {
        if (watchedAccounts.isEmpty()) return
        // V5.0.9369 — the watched-wallet firehose (SMART_MONEY_STREAM 2,236 MB in 6.25 h, 4 buys seen) never streams (DataBudget9369)
        if (!DataBudget9369.firehoseAllowed9369()) return
        val params = JSONArray().apply {
            // V5.0.9368 — failed and vote transactions are not sent: every whale reader (HeliusPushSwapParser7277.parse,
            // HeliusCadence8361.swapsOf8361) drops a transaction whose meta.err is set, so they were downloaded only to be
            // thrown away (SMART_MONEY_STREAM 2,236 MB by 06:15 UTC on 10 Dec). The tape and program subscriptions above already ask this.
            put(JSONObject().put("accountInclude", JSONArray(watchedAccounts)).put("vote", false).put("failed", false))
            put(JSONObject().apply {
                put("commitment", "processed")
                put("encoding", "jsonParsed")
                // V5.0.9887 — the readers read keys and balances only: "accounts" carries those without instructions or logs (TxShape9887)
                put("transactionDetails", whaleDetail9887)
                put("showRewards", false)
                put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)
            })
        }
        val whaleId8307 = nextRpcId.getAndIncrement()
        whaleReqId8307 = whaleId8307
        whaleReqAtMs8795 = nowMs
        val req = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", whaleId8307)
            put("method", "transactionSubscribe")
            put("params", params)
        }
        trackSubscribe9863(whaleId8307)
        if (!socket.send(req.toString())) {
            finishSubscribe9863(whaleId8307)
            whaleReqId8307 = -1L
            whaleReqAtMs8795 = 0L
            tapeRetryAtMs8794 = nowMs + 60_000L
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WHALE_SEND_NOT_QUEUED_8795") } catch (_: Throwable) {}
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(HeliusEnhancedWS) {
                if (!running.get()) { try { webSocket.close(1000, "stopped") } catch (_: Throwable) {}; return }
                if (ws !== webSocket) { try { webSocket.close(1000, "obsolete") } catch (_: Throwable) {}; return }
                // Clear the old generation BEFORE publishing OPEN. DataOrchestrator can configure the
                // program/tape during this callback; it must never send a request then have startup erase it.
                synchronized(subscribeRequests9863) { subscribeRequests9863.clear() }
                synchronized(orphanAttempt9863) { orphanAttempt9863.clear() }
                subscriptionId = -1L; whaleReqId8307 = -1L; whaleReqAtMs8795 = 0L
                tapeSubId8307 = -1L; tapeReqId8307 = -1L; tapeReqAtMs8795 = 0L
                curveSubId8354 = -1L; curveReqId8354 = -1L; curveReqAtMs8794 = 0L
                socketOpen8795 = true
                reconnectAttempt.set(0)
                opens9246.incrementAndGet(); openedAtMs9246 = System.currentTimeMillis()
                ErrorLogger.info(TAG, "✅ connected — subscribing to ${watchedAccounts.size} whale wallets")
                sendSubscribe(webSocket)
                try { sendTapeSubscribe8307(webSocket) } catch (_: Throwable) {}
                if (curveWanted8354) try { sendCurveSubscribe8354(webSocket) } catch (_: Throwable) {}
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!socketOpen8795 || ws !== webSocket) return
            val id = HeliusSocketShare8191.subscriptionId8191(text)
            if (id != null && id >= 0L && (id == curveSubId8354 || id == tapeSubId8307)) {
                val chars = text.length.toLong()
                if (queuedChars9291.addAndGet(chars) > 2_000_000L) {
                    queuedChars9291.addAndGet(-chars)
                    droppedFrames9291.incrementAndGet()
                    return
                }
                try {
                    programWorker9291.execute {
                        try {
                            if (ws === webSocket && socketOpen8795 && (id == curveSubId8354 || id == tapeSubId8307))
                                handleFrame9291(webSocket, text, id)
                        } finally { queuedChars9291.addAndGet(-chars) }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    queuedChars9291.addAndGet(-chars)
                    droppedFrames9291.incrementAndGet()
                }
                return
            }
            handleFrame9291(webSocket, text, id)
        }

        fun handleFrame9291(webSocket: WebSocket, text: String, subId8354: Long?) {
            val m9453 = com.lifecyclebot.engine.AllocMeter9261.begin9263(); try {   // V5.0.9453 — this handler's own allocation, metered
            if (!socketOpen8795 || ws !== webSocket) return
            val t9208 = System.nanoTime()   // Worker parse and trade fan-out time; socket ack/control frames still execute inline.
            val tape8307 = tapeSubId8307 >= 0 && subId8354 == tapeSubId8307
            // V5.0.8354 — the program subscription's bytes are metered on their own stream (its governor's clock).
            val curve8354 = curveSubId8354 >= 0L && subId8354 == curveSubId8354
            if (curve8354) {
                try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs("HELIUS_CURVE_8354", text.length) } catch (_: Throwable) {}
                HeliusCurveTape8354.noteBytes8354(text.length)
            } else if (tape8307) {
                try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs("HELIUS_TAPE_8307", text.length) } catch (_: Throwable) {}
                PumpSwapTape8307.noteTapeBytes8307(text.length)
            } else try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs("SMART_MONEY_STREAM", text.length) } catch (_: Throwable) {}
            val now7881 = System.currentTimeMillis()
            if (now7881 - lastWidthCheckMs7881 >= WIDTH_CHECK_MS_7881) {
                lastWidthCheckMs7881 = now7881
                try { if (affordable7881(requestedAccounts) != watchedAccounts) updateWatchlist(requestedAccounts) } catch (_: Throwable) {}
            }
            try {
                // V5.0.8305 — oversize / out-of-heap frames are dropped (NetParseGuard8305), never fatal on the reader thread.
                val msg = NetParseGuard8305.parseObject8305("SMART_MONEY_STREAM", text, NetParseGuard8305.FRAME_CAP_TX_8305) ?: return
                val parsed9209 = System.nanoTime()   // V5.0.9209 — the parse is one timed step of a program frame
                // Subscription confirmation
                if (msg.has("result") && msg.opt("result") is Number) {
                    synchronized(HeliusEnhancedWS) {
                        if (!socketOpen8795 || ws !== webSocket) return
                        // V5.0.8307 — the tape subscription's ack is told apart by its request id.
                        // V5.0.8354 — and the program subscription's by its own.
                        val ackId8354 = msg.optLong("id", -1L)
                        val exactSubscribe9863 = finishSubscribe9863(ackId8354)
                        if (curveReqId8354 >= 0L && ackId8354 == curveReqId8354) {
                            curveSubId8354 = msg.getLong("result"); curveReqId8354 = -1L; curveReqAtMs8794 = 0L
                        } else if (tapeReqId8307 >= 0L && ackId8354 == tapeReqId8307) {
                            tapeSubId8307 = msg.getLong("result"); tapeReqId8307 = -1L; tapeReqAtMs8795 = 0L
                        } else if (whaleReqId8307 >= 0L && ackId8354 == whaleReqId8307) {
                            subscriptionId = msg.getLong("result"); whaleReqId8307 = -1L; whaleReqAtMs8795 = 0L
                        } else {
                            // A delayed ACK for an expired request is not proof
                            // that the whale stream subscribed. Previously EVERY
                            // unmatched numeric result became subscriptionId.
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_STALE_SUB_ACK_8794") } catch (_: Throwable) {}
                            if (exactSubscribe9863)
                                retireUnknown9863(webSocket, msg.optLong("result", -1L), exactLateAck = true)
                            return
                        }
                        capability8307 = "OK"
                        tapeRetryAtMs8794 = 0L
                        return
                    }
                }
                // V5.0.8307 — a refused subscribe names the plan capability (reported, and the tape is not re-sent).
                if (msg.has("error") && msg.has("id")) {
                    synchronized(HeliusEnhancedWS) {
                        if (!socketOpen8795 || ws !== webSocket) return
                        finishSubscribe9863(msg.optLong("id", -1L))
                        val e8307 = msg.optJSONObject("error")
                        val code8307 = e8307?.optInt("code", 0) ?: 0
                        val m8307 = e8307?.optString("message", "").orEmpty()
                        lastError8307 = "$code8307:${m8307.take(48).replace(' ', '_')}"
                        // V5.0.8354 — a refused program subscription parks only itself (the whale and tape streams stand).
                        if (curveReqId8354 >= 0L && msg.optLong("id", -1L) == curveReqId8354) {
                            curveRefused8354 = "$code8307:${m8307.take(32).replace(' ', '_')}"
                            curveReqId8354 = -1L
                            curveReqAtMs8794 = 0L
                            curveRetryAtMs8794 = if (retryableSubscriptionRefusal8794(code8307, m8307))
                                System.currentTimeMillis() + CURVE_RETRY_MS_8794 else 0L
                            if (curveRetryAtMs8794 > 0L) try {
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_CURVE_QUOTA_RETRY_SCHEDULED_8794")
                            } catch (_: Throwable) {}
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CURVE_TAPE_ENHANCED_SUB_REFUSED_8354") } catch (_: Throwable) {}
                            return
                        }
                        val refusedId8794 = msg.optLong("id", -1L)
                        if ((tapeReqId8307 >= 0L && refusedId8794 == tapeReqId8307) ||
                            (whaleReqId8307 >= 0L && refusedId8794 == whaleReqId8307)) {
                            if (refusedId8794 == tapeReqId8307) { tapeReqId8307 = -1L; tapeReqAtMs8795 = 0L }
                            if (refusedId8794 == whaleReqId8307) { whaleReqId8307 = -1L; whaleReqAtMs8795 = 0L }
                            capability8307 = capabilityFromError8307(code8307, m8307)
                            if (retryableSubscriptionRefusal8794(code8307, m8307))
                                tapeRetryAtMs8794 = System.currentTimeMillis() + CURVE_RETRY_MS_8794
                        }
                        return
                    }
                }
                // Transaction notification
                if (msg.optString("method", "") != "transactionNotification") return
                val params = msg.optJSONObject("params") ?: return
                val result = params.optJSONObject("result") ?: return
                if (tapeSubId8307 >= 0 && params.optLong("subscription", -2L) == tapeSubId8307) {
                    PumpSwapTape8307.onEnhancedTx8307(result, tapeIncluded8307)   // V5.0.8307 — onto the trade tape, never the whale callback
                    ValidatorMarket8506.enhanced(result, params)
                    return
                }
                if (curveSubId8354 >= 0L && params.optLong("subscription", -2L) == curveSubId8354) {
                    com.lifecyclebot.engine.truth.FanoutClock9209.add(com.lifecyclebot.engine.truth.FanoutClock9209.PARSE, parsed9209 - t9208)
                    HeliusCurveTape8354.onEnhancedTx8354(result)   // V5.0.8354 — the program tape: filtered, then the curve tape
                    HeliusCurveTape8354.noteFrameWork9208(System.nanoTime() - t9208)   // V5.0.9208 — parse + the whole fan-out, on this thread
                    return
                }
                // A retired/unacknowledged transaction stream is not a whale trade. Keep all
                // acknowledged stream events and ask the server to retire only unknown IDs.
                val observedSubscription9863 = params.optLong("subscription", -1L)
                if (EnhancedSubscriptionFence9863.owner(observedSubscription9863, curveSubId8354,
                        tapeSubId8307, subscriptionId) != EnhancedSubscriptionFence9863.Owner.WHALE) {
                    retireUnknown9863(webSocket, observedSubscription9863, exactLateAck = false)
                    return
                }
                val sig = result.optString("signature", "")
                // V5.0.9887 — a watched-wallet frame in the "accounts" shape that lacks the balances its readers need puts the
                // subscription back on the full shape once; the readers read either shape (TxShape9887).
                if (whaleDetail9887 == TxShape9887.ACCOUNTS_9887 && !TxShape9887.carriesBalances(result)) {
                    whaleDetail9887 = TxShape9887.FULL_9887
                    whaleFellBack9887.incrementAndGet()
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_WHALE_ACCOUNTS_SHAPE_FELL_BACK_9887") } catch (_: Throwable) {}
                    resubscribeWhales9887(webSocket)
                }
                if (sig.isNotBlank()) onTxCb?.invoke(sig, TxShape9887.keys(result).filter { it.isNotBlank() }, result)
            } catch (_: OutOfMemoryError) { NetParseGuard8305.dropOom8305("SMART_MONEY_STREAM")  // V5.0.8305 — never fatal on the reader thread
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "parse error: ${e.message?.take(80)}")
            }
            } finally { com.lifecyclebot.engine.AllocMeter9261.end9263("WS_HELIUS_ENHANCED_9453", m9453) }   // V5.0.9453
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronized(HeliusEnhancedWS) {
                if (ws !== webSocket) return // obsolete connection must not clear the replacement's health.
                socketOpen8795 = false
                subscriptionId = -1L   // V5.0.8361 — a dead socket holds no subscription (whaleSubLive8361 reads false)
                tapeSubId8307 = -1L; tapeReqId8307 = -1L; whaleReqId8307 = -1L
                tapeReqAtMs8795 = 0L; whaleReqAtMs8795 = 0L
                curveSubId8354 = -1L; curveReqId8354 = -1L; curveReqAtMs8794 = 0L
            }
            val msg = t.message ?: ""
            noteDown9246(downReason9246("FAILURE", response?.code ?: 0, t.javaClass.simpleName, msg))
            // V5.9.953 — auth-fatal detection. 403 Forbidden means the API
            // key is wrong/restricted; reconnecting every 30s for hours
            // (operator dump: attempt 222 in 6700s) burns battery + log
            // noise for zero recovery chance. Detect 401/403 and back off
            // to 10 minutes — gives the operator time to rotate the key
            // without spamming.
            val code = response?.code ?: when {
                msg.contains("429") -> 429
                msg.contains("403") -> 403
                msg.contains("401") -> 401
                else -> 0
            }
            // V5.0.7279 — the websocket's handshake refusals used to arm the
            // shared "helius" REST backoff, so an Enhanced-WS 401/403 (a plan
            // tier, not the key) short-circuited every HealthAwareHttp call
            // labelled helius — 3,591 synthetic 503s on the pump-curve read on
            // 5.0.7278 while the helius REST row read 95% with zero 4xx/5xx.
            // The socket backs itself off (below); the REST key stays clean.
            try { if (code in 400..599) ApiBackoff.markFailure("helius_ws", code) } catch (_: Throwable) {}
            if (code == 401 || code == 403) capability8307 = "REFUSED_$code"   // V5.0.8307 — the plan / key refused the Enhanced socket
            val isRateLimited = code == 429 || msg.contains("429")
            val isAuthFatal = code == 403 || code == 401 || msg.contains("403") || msg.contains("401")
            if (isRateLimited) {
                val delay = retry429DelayMs8797(reconnectAttempt.get() + 1L, response?.header("Retry-After"))
                ErrorLogger.warn(TAG, "🛑 Helius 429: ${msg.take(100)} — retry in ${delay / 1000L}s (credit-refill aware)")
                scheduleReconnect(forceDelayMs = delay)
            } else if (isAuthFatal) {
                ErrorLogger.warn(TAG, "🛑 AUTH-FATAL failure: ${msg.take(100)} — backing off 10min (rotate Helius key)")
                scheduleReconnect(forceDelayMs = 600_000L)
            } else {
                ErrorLogger.warn(TAG, "❌ failure: ${msg.take(100)} — will reconnect")
                scheduleReconnect()
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            synchronized(HeliusEnhancedWS) {
                if (ws !== webSocket) return
                socketOpen8795 = false
                subscriptionId = -1L   // V5.0.8361
                tapeSubId8307 = -1L; tapeReqId8307 = -1L; whaleReqId8307 = -1L
                tapeReqAtMs8795 = 0L; whaleReqAtMs8795 = 0L
                curveSubId8354 = -1L; curveReqId8354 = -1L; curveReqAtMs8794 = 0L
            }
            noteDown9246("CLOSED_$code")
            if (running.get()) scheduleReconnect()
        }
    }

    // ── V5.0.9246 §THE_SOCKET_SAYS_WHY_IT_FELL ───────────────────────────────────────────────────────────────────────────
    // 4 Dec 14:15 report: helius8307 capabilities{enhancedWs=OK socket=DOWN ... tapeResubs=44} — the Enhanced socket opened and
    // fell some 44 times in 33 minutes and the report could not say why (the standard socket's line names its reasons; this one
    // named none). Each fall is now counted by its reason (an OkHttp ping timeout reads _PONG, a connect timeout _CONNECT), with
    // the socket's state now and how long its opens lasted.
    private val opens9246 = AtomicInteger(0)
    @Volatile private var openedAtMs9246 = 0L
    private val openMsTotal9246 = java.util.concurrent.atomic.AtomicLong(0L)
    private val downs9246 = ConcurrentHashMap<String, AtomicInteger>()

    /** Pure: the reason key of a socket fall: [kind]_[HTTPcode_][exception][_PONG|_CONNECT]. */
    internal fun downReason9246(kind: String, httpCode: Int, exception: String, message: String): String {
        val m = message.lowercase()
        val tail = when {
            m.contains("pong") -> "_PONG"
            m.contains("connect") -> "_CONNECT"
            else -> ""
        }
        return kind + "_" + (if (httpCode > 0) "HTTP${httpCode}_" else "") + exception + tail
    }

    private fun noteDown9246(reason: String) {
        val at = openedAtMs9246
        if (at > 0L) { openMsTotal9246.addAndGet(System.currentTimeMillis() - at); openedAtMs9246 = 0L }
        val slot = downs9246[reason] ?: if (downs9246.size < 12) downs9246.getOrPut(reason) { AtomicInteger(0) } else downs9246.getOrPut("OTHER") { AtomicInteger(0) }
        slot.incrementAndGet()
    }

    fun socketLine9246(nowMs: Long = System.currentTimeMillis()): String {
        val state = when {
            !running.get() -> "NOT_RUNNING"
            connectedFeed8795(true, socketOpen8795, ws != null) -> "OPEN"
            reconnectPending8795.get() -> "RECONNECT_PENDING"
            else -> "CONNECTING"
        }
        val opens = opens9246.get()
        val openNow = openedAtMs9246.takeIf { it > 0L }?.let { nowMs - it } ?: 0L
        val falls = downs9246.values.sumOf { it.get() }
        val meanOpenS = if (falls > 0) openMsTotal9246.get() / falls / 1000L else -1L
        return "enhancedSocket9246[state=$state opens=$opens falls=$falls meanOpenS=${if (meanOpenS >= 0L) meanOpenS.toString() else "-"} " +
            "openNowS=${openNow / 1000L} reasons{${downs9246.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }}} " +
            "curve=${curveSubState8354()} capability=$capability8307 rule=the Enhanced socket's falls by reason (OkHttp ping timeout _PONG, connect timeout _CONNECT)]"
    }

    private fun scheduleReconnect(forceDelayMs: Long = -1L) {
        if (!running.get() || !reconnectPending8795.compareAndSet(false, true)) return
        // onFailure followed by onClosed used to schedule two reconnects,
        // doubling program subscriptions and wasting scarce Helius credits.
        // An old delayed reconnect also must not re-open after stop/start.
        val epoch8795 = lifecycleEpoch8795.get()
        val attempt = reconnectAttempt.incrementAndGet()
        val delayMs = if (forceDelayMs > 0L) {
            forceDelayMs
        } else {
            (1000L * (1 shl (attempt.coerceAtMost(5).toInt()))).coerceAtMost(30_000L)
        }
        Thread {
            try { Thread.sleep(delayMs) } catch (_: InterruptedException) {
                reconnectPending8795.set(false)
                return@Thread
            }
            if (!running.get() || lifecycleEpoch8795.get() != epoch8795) return@Thread
            reconnectPending8795.set(false)
            connect()
        }.start()
    }
}
