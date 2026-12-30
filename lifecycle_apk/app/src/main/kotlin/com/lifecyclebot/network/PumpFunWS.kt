package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.484 — pump.fun WebSocket firehose via PumpPortal.
 *
 * Catches new pump.fun launches and migrations 5-30 seconds before
 * DexScreener / Birdeye see them — massive edge for the meme lane.
 *
 * Endpoint: wss://pumpportal.fun/api/data
 * Free subscriptions: subscribeNewToken + subscribeMigration
 * Keyed subscriptions: subscribeTokenTrade, subscribeAccountTrade — the
 * socket said so on 5.0.7281: "only available when connecting with an API
 * key funded with at least 0.02 SOL." (V5.0.7278 read them as free; that
 * was wrong, and it cost three builds of zero trade frames.) With a key in
 * BotConfig.pumpPortalApiKey the socket connects as ?api-key= and the held
 * curves are marked on every trade; without one, launches only.
 *
 * Usage:
 *   PumpFunWS.start(
 *     onNewToken = { mint, symbol, name, marketCapSol -> ... },
 *     onMigration = { mint -> ... },
 *   )
 *   PumpFunWS.stop()
 *
 * Auto-reconnects on disconnect with exponential backoff capped at 30s.
 * One persistent connection (per pump.fun rate limits — keep below 15
 * total connections per IP).
 */
object PumpFunWS {
    private const val TAG = "PumpFunWS"
    private const val URL = "wss://pumpportal.fun/api/data"

    private val running = AtomicBoolean(false)
    private val reconnectAttempt = AtomicLong(0L)
    @Volatile private var ws: WebSocket? = null
    @Volatile private var client: OkHttpClient? = null
    @Volatile private var onNewTokenCb: ((String, String, String, Double) -> Unit)? = null
    @Volatile private var onMigrationCb: ((String) -> Unit)? = null

    // V5.0.7278 §THE CURVE PRICES ITSELF ON EVERY TRADE.
    //
    // 5.0.7277: 31 of 32 open positions had no fresh mark. They were
    // bonding-curve launches the fast lane bought within seconds of the
    // create event; no aggregator lists them, the pump.fun frontend answered
    // 9% of calls, and the curve read from chain produced nothing. Yet the
    // same socket that announced each launch streams every buy and sell on
    // it, with the curve's virtual reserves in the payload — the spot price,
    // sub-second. V5.0.7284: 7278 called `subscribeTokenTrade` a free
    // subscription; the server's own reply on 5.0.7281 says it needs an API
    // key funded with 0.02 SOL. The header above is right now; 7278 was not.
    @Volatile private var onTradeCb: ((mint: String, priceSolPerToken: Double, marketCapSol: Double, isBuy: Boolean) -> Unit)? = null
    private val tradeSubscriptions7278 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val firstUntypedLogged7279 = AtomicBoolean(false)
    @Volatile private var lastUntypedFrame7280: String = ""
    private val untypedFrames7280 = AtomicLong(0L)
    // V5.0.7284 — the data key the socket connected with; blank = no trade stream.
    @Volatile private var apiKey7284: String = ""
    private val tradeSubscribeSkippedNoKey7284 = AtomicLong(0L)
    // V5.0.7485 — unsupported subscription demand is state, not an event every
    // supervisor tick. Track wanted mints while trade-stream capability is
    // unavailable so repeated syncs do not re-expand the same work/counters.
    private val unsupportedTradeDemand7485 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val unsupportedTradeDemandCoalesced7485 = AtomicLong(0L)
    private val tradeAuthDenied7432 = AtomicBoolean(false)

    /** A key is set and PumpPortal refused its metered trade stream; the app has NOT measured the key wallet's balance. */
    fun keyedStreamDenied8439(): Boolean = apiKey7284.isNotBlank() && tradeAuthDenied7432.get()
    // V5.0.8094 — owner: "it is funded". The denial latched for the whole process: a key funded AFTER PumpPortal's
    // "only available when ... funded with at least 0.02 SOL" refusal stayed locked out (8093: tradeStream=AUTH_DENIED,
    // subscribeSkippedNoKey=1014). The same key is re-probed every [AUTH_REPROBE_MS_8094].
    @Volatile private var tradeAuthDeniedAtMs8094 = 0L
    @Volatile private var connectedKeyed8094 = false
    internal const val AUTH_REPROBE_MS_8094 = 10L * 60_000L

    /** Pure (V5.0.8094): has a trade-stream auth denial at [deniedAtMs] aged out for a re-probe at [nowMs]? */
    internal fun authReprobeDue8094(denied: Boolean, deniedAtMs: Long, nowMs: Long, delayMs: Long = AUTH_REPROBE_MS_8094): Boolean =
        denied && deniedAtMs > 0L && nowMs - deniedAtMs >= delayMs

    // V5.0.8182 — a refusal no longer locks the stream for 10 minutes: re-check on a fresh connection after 1, 2, 4, 8,
    // then every 10 minutes; the first real trade frame resets the ladder.
    private val authDenials8182 = AtomicLong(0L)
    @Volatile private var tradeConfirmedAtMs8182 = 0L
    private val tradeFramesSinceConnect8182 = AtomicLong(0L)

    /** Pure: the wait before re-checking after the [denials]th consecutive refusal (1 → 60 s, doubling, capped at 10 min). */
    internal fun reprobeDelayMs8182(denials: Long): Long =
        (60_000L shl (denials - 1).coerceIn(0L, 4L).toInt()).coerceAtMost(AUTH_REPROBE_MS_8094)

    private fun maybeReprobeAuth8094(nowMs: Long = System.currentTimeMillis()) {
        if (!tradeStreamEnabled8354 && !SELECTIVE_8952) return   // V5.0.8354 / 8952 — no metered stream wanted: never re-probed
        refreshKey8181(nowMs)
        if (apiKey7284.isBlank() || !authReprobeDue8094(tradeAuthDenied7432.get(), tradeAuthDeniedAtMs8094, nowMs,
                reprobeDelayMs8182(authDenials8182.get()))) return
        tradeAuthDenied7432.set(false)
        tradeAuthDeniedAtMs8094 = 0L
        unsupportedTradeDemand7485.clear()
        authReprobes8181.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TOKEN_TRADE_AUTH_REPROBE_8094") } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "re-probing the token trade stream with the configured key")
        // V5.0.8181 — PumpPortal checks the key's linked-wallet balance when the socket CONNECTS; 8094 re-subscribed on the
        // same keyed socket, so a wallet funded after start stayed refused all session (5.0.8175: reconnects=0, AUTH_DENIED).
        // Every re-probe reconnects keyed.
        try { ws?.close(1000, "reprobe keyed 8181") } catch (_: Throwable) {}
    }

    // ── V5.0.8181 — the key is re-read from settings: start() read it once, so a key saved later never reached the socket ──
    @Volatile private var keySupplier8181: (() -> String)? = null
    @Volatile private var keyReadAtMs8181 = 0L
    private val authReprobes8181 = AtomicLong(0L)
    private val keyChanges8181 = AtomicLong(0L)
    private const val KEY_REREAD_MS_8181 = 60_000L

    fun setKeySupplier8181(supplier: () -> String) { keySupplier8181 = supplier }

    /** Pure: the settings key differs from the connected one (blank settings never erase a working key mid-session). */
    internal fun keyChanged8181(current: String, fromSettings: String): Boolean =
        fromSettings.isNotBlank() && fromSettings != current

    private fun refreshKey8181(nowMs: Long) {
        val supplier = keySupplier8181 ?: return
        if (nowMs - keyReadAtMs8181 < KEY_REREAD_MS_8181) return
        keyReadAtMs8181 = nowMs
        val fresh = try { supplier().trim() } catch (_: Throwable) { return }
        if (!keyChanged8181(apiKey7284, fresh)) return
        apiKey7284 = fresh
        keyChanges8181.incrementAndGet()
        tradeAuthDenied7432.set(false)
        tradeAuthDeniedAtMs8094 = 0L
        authDenials8182.set(0L)
        unsupportedTradeDemand7485.clear()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TOKEN_TRADE_KEY_RELOADED_8181") } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "PumpPortal data key changed in settings — reconnecting keyed")
        try { ws?.close(1000, "key reloaded 8181") } catch (_: Throwable) {}
    }

    /** Pure: what the owner must know about the trade stream's key, without printing the key. */
    internal fun keyState8181(key: String, denied: Boolean, connectedKeyed: Boolean): String = when {
        key.isBlank() -> "NONE(enter the PumpPortal data key in Settings)"
        denied -> "SET(..${key.takeLast(4)}) connectedKeyed=$connectedKeyed ACTION=PumpPortal REFUSED keyed trade subscriptions " +
            "(server reports a 0.02 SOL API-key funding requirement; actual linked-wallet balance NOT VERIFIED). " +
            "Check that Settings uses the intended paid key and that its data entitlement/billing state is active; " +
            "the app retries on fresh keyed connections"
        else -> "SET(..${key.takeLast(4)}) connectedKeyed=$connectedKeyed"
    }
    private val createStreamObserved7432 = AtomicBoolean(false)
    private val migrationStreamObserved7432 = AtomicBoolean(false)
    private val tokenTradeStreamObserved7432 = AtomicBoolean(false)
    private val rpcFallbackObserved7432 = AtomicBoolean(false)
    fun tokenTradeAuthDenied7432(): Boolean = tradeAuthDenied7432.get()
    fun observeRpcFallback7432() { if (tradeAuthDenied7432.get()) rpcFallbackObserved7432.set(true) }
    fun tokenTradeStreamActive7432(): Boolean = running.get() && ws != null &&
        !tradeAuthDenied7432.get() && tokenTradeStreamObserved7432.get()
    /**
     * V5.0.8136 — true only while the keyed trade stream is demonstrably live AND [mint] is on it: only then is an
     * empty swap window an observed zero. AUTH_DENIED, no key, a dropped socket or an unsubscribed mint = unknown.
     */
    fun tradeStreamCoversMint8136(mint: String): Boolean =
        mint.isNotBlank() && tokenTradeStreamActive7432() && tradeSubscriptions7278.contains(mint) &&
            mint !in coverageSuspect8307 && !pumpSwapParkedNow8307(mint)   // V5.0.8307 — a refused PumpSwap mint is unknown, never zero
    internal fun isTradeAuthRefusal7432(message: String): Boolean {
        val e = message.lowercase()
        return ((e.contains("subscribetokentrade") || e.contains("subscribeaccounttrade")) &&
            (e.contains("api key") || e.contains("funded") || e.contains("only available"))) ||
            // V5.0.8307 — "Minimum balance not met for PumpSwap websocket data" gates PumpSwap (post-migration) data only;
            // 8181 read it as the whole keyed stream's refusal, so one migrated mint cost every bonding-curve coin its tape.
            (e.contains("minimum balance not met") && !e.contains("pumpswap"))
    }

    // ── V5.0.8307 §THE_PUMPSWAP_REFUSAL_IS_SCOPED ──
    //
    // PumpPortal meters PumpSwap (post-migration) trade data behind its own balance requirement. Its refusal now marks only
    // migrated mints (a migrate frame, or a completed curve: PumpCurveKeys7269.isGraduated7392) as PumpSwap-unavailable: they
    // leave the subscription set, are not re-sent every tick, are not "covered" (an empty window is unknown, not zero), and
    // are retried on a slow ladder (15 min doubling to 4 h). The keyed bonding-curve stream, its socket and its auth state
    // are untouched: no reconnect, no AUTH_DENIED. A bonding-curve mint is never parked by it (no migration evidence = not
    // PumpSwap); one sent in the refused frame without a print yet is only not claimed as covered until its first print.
    // Post-migration tape comes from Helius (HeliusWebSocket's PumpSwap decode, PumpSwapTape8307).
    internal const val PUMPSWAP_RETRY_BASE_MS_8307 = 15L * 60_000L
    internal const val PUMPSWAP_RETRY_MAX_MS_8307 = 4L * 60L * 60_000L
    private const val PUMPSWAP_BURST_MS_8307 = 5_000L
    private const val SUSPECT_FRAME_MS_8307 = 10_000L
    private val pumpSwapRefusals8307 = AtomicLong(0L)
    @Volatile private var pumpSwapRefusedAtMs8307 = 0L
    @Volatile private var pumpSwapObserved8307 = false
    private val pumpSwapSkipped8307 = AtomicLong(0L)
    private val pumpSwapFrames8307 = AtomicLong(0L)
    private val pumpSwapParked8307 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val migratedSeen8307 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val coverageSuspect8307 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var lastSubscribeKeys8307: List<String> = emptyList()
    @Volatile private var lastSubscribeAtMs8307 = 0L

    // V5.0.8645 — one PumpPortal socket can emit both a PumpSwap-specific refusal and the generic subscribeTokenTrade
    // funding text. The latter may really reject the *entire* keyed stream; a correlated error pair alone cannot prove
    // which scope failed. Once per keyed connection, ask for ONE eligible, non-migrated bonding-curve mint in isolation.
    // The reply can still deny global auth, and only an actual trade print proves stream availability. No invented flow.
    private const val PAIRED_DENIAL_WINDOW_MS_8645 = 5_000L
    private val curveProbeUsed8645 = AtomicBoolean(false)
    private val curveProbeFrames8645 = AtomicLong(0L)
    private val curveProbeDenied8645 = AtomicLong(0L)
    private val curveProbeConfirmedOnSocket8645 = AtomicBoolean(false)
    private val curveProbeDeniedOnSocket8645 = AtomicBoolean(false)
    @Volatile private var lastPumpSwapErrorAtMs8645 = 0L
    @Volatile private var lastGenericErrorAtMs8645 = 0L
    @Volatile private var curveProbeMint8645 = ""
    @Volatile private var curveProbeAtMs8645 = 0L

    /** Pure: a close-together refusal pair warrants one scoped check, not automatic permission or permanent lockout. */
    internal fun pairedDenialsNeedCurveProbe8645(genericAtMs: Long, swapAtMs: Long, nowMs: Long, alreadyTried: Boolean): Boolean =
        !alreadyTried && genericAtMs > 0L && swapAtMs > 0L &&
            kotlin.math.abs(genericAtMs - swapAtMs) <= PAIRED_DENIAL_WINDOW_MS_8645 &&
            nowMs - maxOf(genericAtMs, swapAtMs) in 0L..PAIRED_DENIAL_WINDOW_MS_8645

    /** This check never subscribes a migrated mint, bypasses the metered budget, or declares auth successful. */
    private fun probeCurveOnly8645(nowMs: Long): Boolean {
        if (!tradeStreamEnabled8354 || !connectedKeyed8094 || curveProbeUsed8645.get()) return false
        val mint = (heldMints8192.asSequence() + setupMints8191.keys.asSequence() +
            lifecycleMints7420.keys.asSequence() + tradeSubscriptions7278.asSequence())
            .firstOrNull { it.isNotBlank() && !pumpSwapMint8307(it) && meteredSubAllowed8193(it, setup8317 = true) }
            ?: return false
        if (!curveProbeUsed8645.compareAndSet(false, true)) return false
        val sent = try {
            ws?.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray().put(mint)).toString()) == true
        } catch (_: Throwable) { false }
        if (!sent) return false
        curveProbeMint8645 = mint
        curveProbeAtMs8645 = nowMs
        // If the generic text arrived first, undo its *tentative* latch only for this one bounded verification frame.
        // A second generic refusal on this same socket re-latches immediately.
        tradeAuthDenied7432.set(false)
        tradeAuthDeniedAtMs8094 = 0L
        tradeSubscriptions7278.add(mint)
        noteSubscribeFrame8307(listOf(mint))
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_CURVE_AUTH_SCOPE_PROBE_8645")
            ErrorLogger.warn(TAG, "PumpPortal emitted paired PumpSwap/general refusals; one curve-only auth probe sent (no trade-frame proof yet)")
        } catch (_: Throwable) {}
        return true
    }

    /** Pure: is [message] PumpPortal's PumpSwap-data balance refusal (scoped to post-migration mints)? */
    internal fun isPumpSwapRefusal8307(message: String): Boolean {
        val e = message.lowercase()
        return e.contains("pumpswap") && (e.contains("minimum balance") || e.contains("not met") || e.contains("funded"))
    }

    /** Pure: the wait before PumpSwap data is asked for again after the [refusals]th refusal (15 min doubling, max 4 h). */
    internal fun pumpSwapRetryDelayMs8307(refusals: Long): Long =
        (PUMPSWAP_RETRY_BASE_MS_8307 shl (refusals - 1).coerceIn(0L, 4L).toInt()).coerceAtMost(PUMPSWAP_RETRY_MAX_MS_8307)

    /** Pure: is PumpSwap data still refused at [nowMs] after [refusals] refusals, the last at [refusedAtMs]? */
    internal fun pumpSwapBlocked8307(refusals: Long, refusedAtMs: Long, nowMs: Long): Boolean =
        refusals > 0L && refusedAtMs > 0L && nowMs - refusedAtMs < pumpSwapRetryDelayMs8307(refusals)

    /** Pure: the report state of PumpSwap data on the keyed socket. */
    internal fun pumpSwapStateOf8307(refusals: Long, blocked: Boolean, observed: Boolean): String = when {
        refusals == 0L -> if (observed) "OBSERVED" else "UNPROBED"
        blocked -> "REFUSED_MIN_BALANCE"
        else -> "RETRY_DUE"
    }

    /** Pure: of [mints], the ones PumpPortal may be asked for now (a migrated mint waits out the PumpSwap ladder). */
    internal fun pumpSwapAdmit8307(mints: Collection<String>, blocked: Boolean, migrated: (String) -> Boolean): List<String> =
        if (!blocked) mints.toList() else mints.filter { !migrated(it) }

    /** Migration evidence only: a migrate frame on this socket, or a completed curve. Never a guess from a pool. */
    fun pumpSwapMint8307(mint: String): Boolean =
        mint.isNotBlank() && (mint in migratedSeen8307 || (try { PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }))

    private fun pumpSwapBlockedNow8307(nowMs: Long = System.currentTimeMillis()): Boolean =
        pumpSwapBlocked8307(pumpSwapRefusals8307.get(), pumpSwapRefusedAtMs8307, nowMs)

    /** True while [mint] is a migrated mint PumpPortal refuses PumpSwap data for (Helius carries its tape). */
    fun pumpSwapParkedNow8307(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        pumpSwapBlockedNow8307(nowMs) && pumpSwapMint8307(mint)

    private fun pumpSwapState8307(nowMs: Long = System.currentTimeMillis()): String =
        pumpSwapStateOf8307(pumpSwapRefusals8307.get(), pumpSwapBlockedNow8307(nowMs), pumpSwapObserved8307)

    /** Filter a subscribe request; parked mints are counted once each (never re-sent every tick). */
    private fun admitForSubscribe8307(mints: Collection<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        val blocked = pumpSwapBlockedNow8307(nowMs)
        if (!blocked) { if (pumpSwapParked8307.isNotEmpty()) pumpSwapParked8307.clear(); return mints.toList() }
        val ok = pumpSwapAdmit8307(mints, true) { pumpSwapMint8307(it) }
        if (ok.size < mints.size) for (m in mints) if (m !in ok && pumpSwapParked8307.add(m)) {
            pumpSwapSkipped8307.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMPSWAP_SUB_PARKED_8307") } catch (_: Throwable) {}
        }
        if (pumpSwapParked8307.size > 2_000) pumpSwapParked8307.clear()
        return ok
    }

    private fun noteSubscribeFrame8307(keys: Collection<String>) {
        lastSubscribeKeys8307 = keys.take(64)
        lastSubscribeAtMs8307 = System.currentTimeMillis()
    }

    /** The socket said PumpSwap data is refused: park migrated mints, keep the bonding-curve stream exactly as it is. */
    private fun notePumpSwapRefusal8307(nowMs: Long) {
        if (pumpSwapRefusals8307.get() > 0L && nowMs - pumpSwapRefusedAtMs8307 in 0L until PUMPSWAP_BURST_MS_8307) return
        pumpSwapRefusals8307.incrementAndGet()
        pumpSwapRefusedAtMs8307 = nowMs
        val migrated = tradeSubscriptions7278.filter { pumpSwapMint8307(it) }
        if (migrated.isNotEmpty()) { tradeSubscriptions7278.removeAll(migrated.toSet()); pumpSwapParked8307.addAll(migrated) }
        // A mint of the refused frame with no migration evidence keeps its subscription; until its first print it is not
        // claimed as covered (the refusal names no mint, so an empty window there is unknown, not an observed zero).
        if (nowMs - lastSubscribeAtMs8307 in 0L..SUSPECT_FRAME_MS_8307) {
            for (m in lastSubscribeKeys8307) if (!pumpSwapMint8307(m) && (framesByMint8192[m]?.get() ?: 0L) == 0L) coverageSuspect8307.add(m)
            if (coverageSuspect8307.size > 512) coverageSuspect8307.clear()
        }
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMPSWAP_REFUSED_MIN_BALANCE_8307")
            ErrorLogger.warn(TAG, "PumpSwap data refused (minimum balance): ${migrated.size} migrated mint(s) parked; bonding-curve trade stream unchanged")
        } catch (_: Throwable) {}
    }

    /** A PumpSwap trade frame arrived: PumpSwap data is served on this key. */
    private fun notePumpSwapFrame8307() {
        pumpSwapFrames8307.incrementAndGet()
        pumpSwapObserved8307 = true
        if (pumpSwapRefusals8307.get() > 0L) { pumpSwapRefusals8307.set(0L); pumpSwapRefusedAtMs8307 = 0L; pumpSwapParked8307.clear() }
    }

    /** Pure: the execution price (SOL per token) of a PumpSwap frame, from the trade's own SOL and token sizes. */
    internal fun ammFramePrice8307(sol: Double, tokens: Double): Double =
        if (sol.isFinite() && tokens.isFinite() && sol > 0.0 && tokens > 0.0) sol / tokens else Double.NaN

    /** A PumpSwap frame onto the executed-trade tape only (no curve reserves, no curve mark: it is not the curve). */
    private fun ammFrame8307(j: JSONObject, mint: String, isBuy: Boolean) {
        val sol = j.optDouble("solAmount", 0.0)
        val tok = j.optDouble("tokenAmount", 0.0)
        val px = ammFramePrice8307(sol, tok)
        if (!px.isFinite()) return
        coverageSuspect8307.remove(mint)
        val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(
            mint, j.optString("signature", ""), j.optString("traderPublicKey", ""), isBuy, sol, 0.0, 0.0,
        )
        if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, key)) return
        tapeFrame8285(j, mint, px, sol, tok, isBuy)
    }

    fun noteMigrationFrame8307(mint: String) {
        if (mint.isBlank()) return
        if (migratedSeen8307.size > 4_000) migratedSeen8307.clear()
        migratedSeen8307.add(mint)
    }

    private fun pumpSwapLine8307(nowMs: Long = System.currentTimeMillis()): String {
        val left = if (pumpSwapBlockedNow8307(nowMs))
            ((pumpSwapRefusedAtMs8307 + pumpSwapRetryDelayMs8307(pumpSwapRefusals8307.get()) - nowMs) / 1000L).coerceAtLeast(0L) else 0L
        return "curveAuthScope8645[probed=${curveProbeUsed8645.get()} frameProof=${curveProbeFrames8645.get()} " +
            "probeDenied=${curveProbeDenied8645.get()} pending=${curveProbeMint8645.isNotBlank() && !curveProbeConfirmedOnSocket8645.get() && !curveProbeDeniedOnSocket8645.get()} ageS=${if (curveProbeAtMs8645 > 0L) (nowMs - curveProbeAtMs8645).coerceAtLeast(0L) / 1000L else 0L}] " +
            "pumpswap=${pumpSwapState8307(nowMs)} pumpSwap8307[refusals=${pumpSwapRefusals8307.get()} nextRetryS=$left " +
            "parked=${pumpSwapParked8307.size} skippedSubs=${pumpSwapSkipped8307.get()} frames=${pumpSwapFrames8307.get()} " +
            "coverageSuspect=${coverageSuspect8307.size} migratedSeen=${migratedSeen8307.size}]"
    }
    // V5.0.8192 — PumpPortal meters trade data (0.01 SOL / 10k messages). 96 launches x 15 min streamed ~450-500k
    // messages a day (~$50). Fewer, shorter launch subscriptions, a per-launch frame cap and a daily budget below.
    private const val LIFECYCLE_MAX_7420 = 24
    private const val LIFECYCLE_TTL_MS_7420 = 6L * 60_000L
    private val lifecycleMints7420 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val subRequested7420 = AtomicLong(0L)
    private val subOk7420 = AtomicLong(0L)
    private val subFail7420 = AtomicLong(0L)
    private val eventBuy7420 = AtomicLong(0L)
    private val eventSell7420 = AtomicLong(0L)
    private val unsub7420 = AtomicLong(0L)

    // ── V5.0.8354 §THE_METERED_STREAM_IS_OPT_IN ──
    //
    // PumpPortal charges per trade frame; 5.0.8352's per-mint subscriptions drained the owner's data wallet (~$40 in a
    // day). The token trade stream is OFF unless BotConfig.pumpPortalTradeStreamEnabled (Settings: "PumpPortal token trade
    // stream (paid per frame)") is on: no `subscribeTokenTrade` is ever sent, the 8182 denial is never re-probed, and the
    // setup refresher's ask (watchForSetup8191) goes to the Helius program tape (HeliusCurveTape8354). The create and
    // migration streams stay on: they are the launch tape and the birth witness. ON = today's behaviour.
    const val TRADE_STREAM_SETTING_KEY_8354 = "pump_portal_trade_stream_enabled_8354"
    const val TRADE_STREAM_DEFAULT_8354 = false
    @Volatile private var tradeStreamEnabled8354: Boolean = TRADE_STREAM_DEFAULT_8354
    private val lifecycleSkippedOff8354 = AtomicLong(0L)
    private val setupRoutedHelius8354 = AtomicLong(0L)
    // ── V5.0.8814 §A_SETUP_THE_OTHER_SOURCE_CANNOT_CARRY ──
    // Launches stop subscribing at 80 % of the day's frames (launchSubAllowed8192) so the rest stays for coins the bot is
    // deciding on and holding. Before 8814 a setup past that mark went to Helius only, so with Helius refusing (plan usage
    // spent, socket 429) the reserved 20 % sat unused while every decision coin had no tape. Now: setups may use frames up to
    // [SETUP_TOP_PCT_8814] % when Helius answered Unavailable for that coin; held coins keep everything above it.
    internal const val SETUP_TOP_PCT_8814 = 95L
    private val setupOverflow8814 = AtomicLong(0L)
    private val setupUnserved8814 = AtomicLong(0L)

    /** Pure: may a setup Helius could not carry ([heliusUnavailable]) take PumpPortal's keyed stream with [framesToday] streamed? */
    internal fun setupOverflow8814(heliusUnavailable: Boolean, keyed: Boolean, framesToday: Long, budget: Long = DAILY_FRAME_BUDGET_8192): Boolean =
        heliusUnavailable && keyed && framesToday < budget * SETUP_TOP_PCT_8814 / 100L
    private val markSource8354 = ThreadLocal<String>()

    /** ConfigStore load / save publish the persisted switch here. */
    fun noteTradeStreamConfig8354(on: Boolean) {
        if (tradeStreamEnabled8354 != on) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (on) "PUMP_TRADE_STREAM_ON_8354" else "PUMP_TRADE_STREAM_OFF_8354") } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "PumpPortal token trade stream ${if (on) "ON (paid per frame)" else "OFF — curve tape from Helius"}")
        }
        tradeStreamEnabled8354 = on
    }

    fun tradeStreamEnabled8354(): Boolean = tradeStreamEnabled8354

    // ── V5.0.8462 §A_SWITCH_IS_NOT_A_STREAM ──
    // 8457: the PumpPortal trade switch was ON, but its data wallet was under the minimum ("Minimum balance not met",
    // TOKEN_TRADE_STREAM_UNAVAILABLE_AUTH x3, subscribeSkippedNoKey=114, 40 trade frames), and HeliusCurveTape8354 stood
    // its program tape down on the switch alone — no pump.fun trades with a wallet reached WhaleTrackerAI. The tape
    // defers to PumpPortal only while PumpPortal is keyed and trade frames are actually arriving.
    const val DELIVERING_MS_8462 = 5L * 60_000L
    @Volatile private var lastTradeFrameMs8462 = 0L

    /** Pure: a keyed stream whose last trade frame arrived within [DELIVERING_MS_8462] of [nowMs]. */
    fun delivering8462(keyed: Boolean, lastFrameMs: Long, nowMs: Long): Boolean =
        keyed && lastFrameMs > 0L && nowMs - lastFrameMs in 0L..DELIVERING_MS_8462

    /** HeliusCurveTape8354: PumpPortal is carrying the curve tape now (switch on, keyed, frames arriving). */
    fun tradeStreamDelivering8462(nowMs: Long = System.currentTimeMillis()): Boolean =
        delivering8462(tradeStreamKeyed7284(), lastTradeFrameMs8462, nowMs)

    /** HeliusCurveTape8354's keep filter: a mint this socket's bookkeeping cares about (held, launch, setup watch, subscribed). */
    fun caresAbout8354(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        mint in heldMints8192 || tradeSubscriptions7278.contains(mint) || setupWatched8191(mint, nowMs) ||
            (lifecycleMints7420[mint]?.let { nowMs - it <= LIFECYCLE_TTL_MS_7420 } ?: false) ||
            PumpDataCost9513.freeCare9513(mint, nowMs)   // V5.0.9513 — a launch the paid budget skipped is still read free

    /** BotService's mark callback: the source of the print being emitted on this thread (PumpPortal unless a Helius curve print). */
    fun currentMarkSource8354(): String = markSource8354.get() ?: "PUMP_PORTAL_TRADE_WS_7278"

    private val markAt9729 = ThreadLocal<Long>()
    /** V5.0.9729 — the chain time of the print being emitted on this thread; now for a frame that states none. */
    fun currentMarkAt9729(): Long = markAt9729.get() ?: System.currentTimeMillis()

    /**
     * HeliusCurveTape8354: a decoded, kept bonding-curve trade fires the same callbacks a PumpPortal trade frame does —
     * the mark (band entry, position mark, candles) and the detail (launch tape, candles). The seller's remaining balance
     * is not in the TradeEvent, so soldFractionOfHolding is 0 (unknown), never estimated.
     */
    fun emitHeliusCurve8354(mint: String, priceSol: Double, marketCapSol: Double, isBuy: Boolean, wallet: String, solAmount: Double, vSolInCurve: Double,
                            /** V5.0.9729 — the trade's place in time; 0 = the curve is already known later: who traded is news, its price is not. */
                            tradeAt9729: Long = System.currentTimeMillis()) {
        if (!PumpCurveKeys7269.isPumpMint8658(mint) || !priceSol.isFinite() || priceSol <= 0.0) return
        markSource8354.set(HeliusCurveTape8354.SRC_HELIUS_CURVE_8354)
        markAt9729.set(tradeAt9729)
        try {
            try { onTradeDetailCb7743?.invoke(mint, wallet, if (solAmount.isFinite() && solAmount > 0.0) solAmount else 0.0, isBuy, 0.0, vSolInCurve) } catch (_: Throwable) {}
            if (tradeAt9729 > 0L) onTradeCb?.invoke(mint, priceSol, marketCapSol, isBuy)
        } catch (_: Throwable) {
        } finally { markSource8354.remove(); markAt9729.remove() }
    }

    private fun tradeStreamKeyed7284(): Boolean = tradeStreamEnabled8354 && apiKey7284.isNotBlank() && !tradeAuthDenied7432.get()   // V5.0.8354 — opt-in

    // ── V5.0.8952 §THE_PAID_TAPE_GOES_TO_THE_COINS_THAT_EARN_IT ──
    //
    // Owner, 23 Nov 00:18 / 00:31: "pumpfun can literally provide the data for pumpfun coins ... it costs money so only
    // subscribe to coins it genuinely thinks are deserving not a blanket open feed" and "add runner sensitive token streaming
    // to the selective list. when it identifies a runner forming or is following one sub to the token". The blanket stream
    // (every fresh launch, every setup ask) stays behind the 8354 switch. With the switch OFF and a working key, PumpPortal's
    // per-trade stream (subscribeTokenTrade, metered 0.01 SOL per 10k frames) carries ONLY the coins that earned it:
    //   HELD            a held pump.fun position (its exits read every print);
    //   LAUNCH_RULE     an armed fire of the launch replay's proven rule (LaunchSniper8748);
    //   PROVEN_WAIT     a proven-evidence coin waiting on its data (EvidenceWait8948);
    //   RUN_FORMING     the run tape detected a runner forming (RunTape8293: base break or run, past safety and stand-down);
    //   RUN_FOLLOWED    a coin the bot followed confirmed its run (RunnerPlay8018).
    // At most [DESERVE_MAX_8952] at once (the eldest non-held reason leaves first), each for [DESERVE_TTL_MS_8952] from its
    // latest reason (a held coin for as long as it is held), inside the persisted daily frame budget (new subscriptions stop
    // at 80 %, held coins keep the rest). A lapsed coin is unsubscribed on its next frame. The Helius program tape is never
    // stood down for this set (that needs the blanket switch): both tapes write, the dedup keys drop the second copy.
    private const val SELECTIVE_8952 = true
    private const val DESERVE_MAX_8952 = 16
    private const val DESERVE_TTL_MS_8952 = 15L * 60_000L
    private val deserving8952 = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()   // mint -> (reason, at)
    private val deserveAsked8952 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val deserveSubscribed8952 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val deserveFrames8952 = AtomicLong(0L)
    private val deserveReleased8952 = AtomicLong(0L)
    private val deserveSkippedBudget8952 = AtomicLong(0L)
    private val deserveSkippedNoKey8952 = AtomicLong(0L)
    private val deservePaper8952 = AtomicLong(0L)

    /** Keyed for any metered use: the blanket switch, or the selective set (V5.0.8952). */
    private fun keyedAny8952(): Boolean =
        (tradeStreamEnabled8354 || SELECTIVE_8952) && apiKey7284.isNotBlank() && !tradeAuthDenied7432.get()

    private fun selectiveKeyed8952(): Boolean = !tradeStreamEnabled8354 && SELECTIVE_8952 && apiKey7284.isNotBlank() && !tradeAuthDenied7432.get()

    /** Pure: is a deserving entry taken at [atMs] still live at [nowMs] ([held] never lapses)? */
    internal fun deservingLive8952(atMs: Long, nowMs: Long, held: Boolean): Boolean = held || (atMs > 0L && nowMs - atMs in 0L..DESERVE_TTL_MS_8952)

    /** Pure: the deserving mints to release to admit [mint]: lapsed first, then the eldest non-held while over [cap]. */
    internal fun deserveEvictions8952(set: Map<String, Long>, mint: String, nowMs: Long, cap: Int, held: (String) -> Boolean): List<String> {
        val lapsed = set.filter { it.key != mint && !deservingLive8952(it.value, nowMs, held(it.key)) }.keys
        val live = set.filter { it.key != mint && it.key !in lapsed }
        val over = (live.size + (if (set.containsKey(mint)) 0 else 1) - cap).coerceAtLeast(0)
        return lapsed.toList() + live.filter { !held(it.key) }.entries.sortedBy { it.value }.take(over).map { it.key }
    }

    private fun deservingNow8952(mint: String, nowMs: Long): Boolean =
        deserving8952[mint]?.let { deservingLive8952(it.second, nowMs, mint in heldMints8192) } == true

    private fun deservedFrame8952(mint: String) { if (deserving8952.containsKey(mint)) deserveFrames8952.incrementAndGet() }

    /** A frame of a lapsed deserving coin (not held, setup-watched or a fresh lifecycle launch): it leaves the stream. */
    private fun releaseDeserving8952(mint: String, nowMs: Long): Boolean {
        val e = deserving8952[mint] ?: return false
        if (deservingLive8952(e.second, nowMs, false)) return false
        deserving8952.remove(mint)
        if (setupWatched8191(mint, nowMs) || lifecycleMints7420.containsKey(mint)) return false
        if (!tradeSubscriptions7278.remove(mint)) return false
        try { ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray().put(mint)).toString()) } catch (_: Throwable) {}
        deserveReleased8952.incrementAndGet()
        return true
    }

    /**
     * [mint] earned PumpPortal's per-trade stream for [reason] (HELD / LAUNCH_RULE / PROVEN_WAIT / RUN_FORMING /
     * RUN_FOLLOWED). True when it is on the stream after this call. Pump.fun coins only; never with the blanket switch on
     * (that stream already carries them); never without a working key; never past the day's budget.
     */
    fun deserve8952(mint: String, reason: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val m = mint.trim()
        if (!QuoteTruth8952.quoteIdentityReady9320(m)) return false
        if (!PumpCurveKeys7269.isPumpMint8658(m) || QuoteTruth8952.nonSol8952(m)) return false
        deserveAsked8952.computeIfAbsent(reason.take(16)) { AtomicLong(0L) }.incrementAndGet()
        if (tradeStreamEnabled8354) return tradeSubscriptions7278.contains(m)
        // paid data is spent on LIVE decisions only (paper never steers live, and never spends for it)
        if (try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }) { deservePaper8952.incrementAndGet(); return false }
        if (!selectiveKeyed8952()) { deserveSkippedNoKey8952.incrementAndGet(); return false }
        rollDay8192(nowMs)
        val held = m in heldMints8192
        if (!held && !launchSubAllowed8192(framesToday8192.get())) { deserveSkippedBudget8952.incrementAndGet(); return false }
        val atMap = deserving8952.mapValues { it.value.second }
        for (out in deserveEvictions8952(atMap, m, nowMs, DESERVE_MAX_8952) { it in heldMints8192 }) {
            deserving8952.remove(out)
            if (out in heldMints8192 || setupWatched8191(out, nowMs) || lifecycleMints7420.containsKey(out)) continue
            if (tradeSubscriptions7278.remove(out)) {
                try { ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray().put(out)).toString()) } catch (_: Throwable) {}
                deserveReleased8952.incrementAndGet()
            }
        }
        // the newest reason renews the window (a held coin keeps HELD as its reason)
        deserving8952[m] = (if (held) "HELD" else reason.take(16)) to nowMs
        if (tradeSubscriptions7278.contains(m)) return true
        if (admitForSubscribe8307(listOf(m), nowMs).isEmpty()) return false   // a migrated coin PumpPortal refuses: Helius carries it
        if (!tradeSubscriptions7278.add(m)) return true
        noteSubscribeFrame8307(listOf(m))
        val sent = ws?.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray().put(m)).toString()) == true
        if (sent) deserveSubscribed8952.computeIfAbsent(reason.take(16)) { AtomicLong(0L) }.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (sent) "PUMP_TRADE_DESERVED_8952_${reason.take(16)}" else "PUMP_TRADE_DESERVED_QUEUED_8952") } catch (_: Throwable) {}
        return true   // a queued mint is sent by the next onOpen's re-arm
    }

    private fun selectiveLine8952(nowMs: Long = System.currentTimeMillis()): String {
        val live = deserving8952.entries.filter { deservingLive8952(it.value.second, nowMs, it.key in heldMints8192) }
        return "selective8952[on=${selectiveKeyed8952()} live=${live.size}/$DESERVE_MAX_8952 byReason{" +
            live.groupingBy { it.value.first }.eachCount().entries.joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" } +
            "} asked{" + deserveAsked8952.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} subscribed{" + deserveSubscribed8952.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} frames=${deserveFrames8952.get()} released=${deserveReleased8952.get()} skippedBudget=${deserveSkippedBudget8952.get()} " +
            "skippedNoKey=${deserveSkippedNoKey8952.get()} paperNotSpent=${deservePaper8952.get()} ttlMin=${DESERVE_TTL_MS_8952 / 60_000L} rule=with the blanket switch off, only " +
            "held coins, armed launch-rule fires, proven-evidence waits, forming and followed runners take the paid per-trade stream]"
    }

    // ── V5.0.8191 §THE_EVALUATED_COIN_GETS_THE_TAPE ──
    //
    // 5.0.8186: tape8169 held 9,768 prints (PumpPortal 9,263) while the setup features read swaps tape8100:NO_PRINTS
    // 17,412 times. The keyed trade stream carried fresh creates (15-minute lifecycle) and held mints only; the setup
    // refresher's "subscribe the tape" went to DataOrchestrator's PumpFunWebSocket, which has been disabled since 4169
    // (pumpWs is null), so an evaluated coin that was not a fresh create never had a trade stream. A coin whose setup
    // misses bp / chg / shape / tape now joins the keyed stream for [SETUP_TTL_MS_8191] (bounded, eldest first out); its
    // executed trades reach TradeTape8100 like any other. Nothing is inferred: a coin nobody trades stays NO_PRINTS.
    private const val SETUP_MAX_8191 = 64
    private const val SETUP_TTL_MS_8191 = 10L * 60_000L
    private val setupMints8191 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val setupRequested8191 = AtomicLong(0L)
    private val setupSubscribed8191 = AtomicLong(0L)
    private val setupNoKey8191 = AtomicLong(0L)

    private fun setupWatched8191(mint: String, nowMs: Long): Boolean = (setupMints8191[mint] ?: 0L).let { it > 0L && nowMs - it <= SETUP_TTL_MS_8191 }

    /** Pure: a paid switch is not an authenticated stream. The existing Helius per-mint ask must serve denied/missing keys. */
    internal fun setupNeedsHeliusFallback8646(paidEnabled: Boolean, keyedCapability: Boolean): Boolean =
        !paidEnabled || !keyedCapability

    /**
     * Pure: the setup set after admitting [mint] at [nowMs]: expired entries out, then the eldest while over [cap].
     * Returns the mints to unsubscribe (never one that [keep] still needs).
     */
    fun setupEvictions8191(watched: Map<String, Long>, mint: String, nowMs: Long, cap: Int, ttlMs: Long, keep: (String) -> Boolean): List<String> {
        val live = watched.filter { nowMs - it.value <= ttlMs && it.key != mint }.entries.sortedBy { it.value }.map { it.key }
        val expired = watched.keys.filter { it != mint && it !in live }
        val over = (live.size + 1 - cap).coerceAtLeast(0)
        return (expired + live.take(over)).filter { !keep(it) }
    }

    /** DataOrchestrator.refreshMissingInputs8087: put [mint] on the keyed trade stream for a while. True when subscribed now. */
    fun watchForSetup8191(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!HeliusSolanaScope7819.isSolanaMint7819(mint)) return false
        // V5.0.8646 — the metered switch can be ON while the provider refuses the current key (8632: 640 no-key setup
        // skips and zero Helius fallback asks). An unverified switch must not starve the already-built, bounded Helius
        // program/per-mint tape. This is an authentic decoded-trade request, not a synthetic buy-pressure substitute.
        if (setupNeedsHeliusFallback8646(tradeStreamEnabled8354, tradeStreamKeyed7284())) {
            setupRoutedHelius8354.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_SETUP_HELIUS_FALLBACK_8646") } catch (_: Throwable) {}
            val st = HeliusCurveTape8354.askState8386(mint, nowMs)
            if (st is HeliusCurveTape8354.TapeState8386.Unavailable) setupUnserved8814.incrementAndGet()   // V5.0.8814 — no source carries it
            return st is HeliusCurveTape8354.TapeState8386.Delivering
        }
        setupRequested8191.incrementAndGet()
        // V5.0.8193 — the metered stream's budget governs setup watches too (one budget, one per-coin cap).
        if (!meteredSubAllowed8193(mint, setup8317 = true)) {
            // PumpPortal's daily cap must not silently disable the independently bounded Helius source.
            setupRoutedHelius8354.incrementAndGet()
            // V5.0.8814 — ...and Helius refusing the coin must not leave it with no tape at all (5815972e: Helius "max usage
            // reached", 1,618 setups routed there, 1,758 per-mint asks unavailable, 0 PumpPortal trade subscriptions while 5.7k
            // of the day's frames were still unspent). A setup Helius cannot carry takes PumpPortal's stream up to the
            // setup mark; held coins keep everything above it.
            val st = HeliusCurveTape8354.askState8386(mint, nowMs)
            if (st is HeliusCurveTape8354.TapeState8386.Delivering) return true
            if (!setupOverflow8814(st is HeliusCurveTape8354.TapeState8386.Unavailable, tradeStreamKeyed7284(), framesToday8192.get())) {
                if (st is HeliusCurveTape8354.TapeState8386.Unavailable) setupUnserved8814.incrementAndGet()
                return false
            }
            setupOverflow8814.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_SETUP_OVERFLOW_8814") } catch (_: Throwable) {}
        }   // V5.0.8317 — a setup watch is exempt from the per-coin cap
        val drop = setupEvictions8191(setupMints8191, mint, nowMs, SETUP_MAX_8191, SETUP_TTL_MS_8191) { m -> lifecycleMints7420.containsKey(m) }
        for (m in drop) setupMints8191.remove(m)
        val unsub = drop.filter { it !in heldMints8192 && tradeSubscriptions7278.remove(it) }
        if (unsub.isNotEmpty() && tradeStreamKeyed7284()) ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray(unsub)).toString())
        setupMints8191[mint] = nowMs
        if (!tradeStreamKeyed7284()) { setupNoKey8191.incrementAndGet(); return false }
        if (admitForSubscribe8307(listOf(mint), nowMs).isEmpty()) return false   // V5.0.8307 — PumpSwap refused: Helius carries it
        if (!tradeSubscriptions7278.add(mint)) return false
        noteSubscribeFrame8307(listOf(mint))
        val sent = ws?.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray().put(mint)).toString()) == true
        if (sent) setupSubscribed8191.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (sent) "PUMP_TRADE_SETUP_SUBSCRIBED_8191" else "PUMP_TRADE_SETUP_QUEUED_NO_SOCKET_8191") } catch (_: Throwable) {}
        return sent
    }
    fun lifecycleStreamCapable7420(): Boolean = tokenTradeStreamActive7432()
    fun lifecycleSubscribedMints7420(): Int = lifecycleMints7420.size
    fun lifecycleEvents7420(): Long = eventBuy7420.get() + eventSell7420.get()
    fun lifecycleSubscriptionFailures7420(): Long = subFail7420.get()

    // V5.0.7286 — 5.0.7284: keyed, 30 subscribe frames sent, 53 message
    // frames, one error frame, zero trade frames, and the only text kept was
    // the newest ("Unsubscribed."). The server's answer to the subscribe — the
    // acknowledgement or the refusal — had scrolled off. The last error frame
    // is kept on its own, and the last four DISTINCT untyped texts are kept,
    // so the report shows what the socket said to the subscription.
    @Volatile private var lastErrorFrame7286: String = ""
    private val recentUntyped7286 = java.util.ArrayDeque<String>()
    private const val RECENT_UNTYPED_KEEP_7286 = 4

    private fun rememberUntyped7286(text: String, isError: Boolean) {
        val t = text.take(160).replace('\n', ' ')
        if (isError) lastErrorFrame7286 = t
        synchronized(recentUntyped7286) {
            if (recentUntyped7286.contains(t)) return
            recentUntyped7286.addLast(t)
            while (recentUntyped7286.size > RECENT_UNTYPED_KEEP_7286) recentUntyped7286.removeFirst()
        }
    }

    /** V5.0.7280 — one line for the pipeline report: what the socket is doing. */
    fun status7280(): String {
        val recent = synchronized(recentUntyped7286) { recentUntyped7286.toList() }
        return "${costLine8192()} key8181=${keyState8181(apiKey7284, tradeAuthDenied7432.get(), connectedKeyed8094)} reprobes8181=${authReprobes8181.get()} keyReloads8181=${keyChanges8181.get()} " +
            "denials8182=${authDenials8182.get()} nextRecheckS8182=${if (tradeAuthDenied7432.get()) ((tradeAuthDeniedAtMs8094 + reprobeDelayMs8182(authDenials8182.get()) - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L) else 0L} " +
            "tradeFramesThisConnection8182=${tradeFramesSinceConnect8182.get()} tradeConfirmed8182=${if (tradeConfirmedAtMs8182 > 0L) "YES" else "NO"} " +
            "running=${running.get()} socket=${if (ws != null) "open" else "none"} reconnects=${reconnectAttempt.get()} " +
            "tradeStream=${if (!tradeStreamEnabled8354) "OFF_8354" else if (tradeAuthDenied7432.get()) "AUTH_DENIED" else if (tokenTradeStreamActive7432()) "OBSERVED" else if (tradeStreamKeyed7284()) "KEYED_UNVERIFIED" else "NO_KEY_LAUNCHES_ONLY"} " +
            "${selectiveLine8952()} " +
            "off8354[lifecycleSkipped=${lifecycleSkippedOff8354.get()} setupRoutedHelius=${setupRoutedHelius8354.get()}] " +
            "setup8814[overflowToPump=${setupOverflow8814.get()} unserved=${setupUnserved8814.get()} topPct=$SETUP_TOP_PCT_8814] " +
            "${try { HeliusCurveTape8354.statusLine8354() } catch (_: Throwable) { "curveTape8354[unavailable]" }} " +
            "${pumpSwapLine8307()} " +
            "PUMP_LIFECYCLE_STREAM_CAPABLE=${lifecycleStreamCapable7420()} " +
            "CREATE_STREAM_AVAILABLE=${running.get() && ws != null && createStreamObserved7432.get()} " +
            "MIGRATION_STREAM_AVAILABLE=${running.get() && ws != null && migrationStreamObserved7432.get()} " +
            "TOKEN_TRADE_STREAM_AVAILABLE=${tokenTradeStreamActive7432()} ACCOUNT_TRADE_STREAM_AVAILABLE=false " +
            "PUMP_TOKEN_TRADE_FALLBACK_ACTIVE=${tradeAuthDenied7432.get() && rpcFallbackObserved7432.get()} " +
            "tradeSubscribedMints=${tradeSubscriptions7278.size} lifecycleMints=${lifecycleMints7420.size} " +
            "setup8191[watched=${setupMints8191.size} requested=${setupRequested8191.get()} subscribed=${setupSubscribed8191.get()} noKey=${setupNoKey8191.get()}] " +
            "unsupportedDemand7485=${unsupportedTradeDemand7485.size} coalescedDemand7485=${unsupportedTradeDemandCoalesced7485.get()} " +
            "subscriptionFailures=${subFail7420.get()} subscribeSkippedNoKey=${tradeSubscribeSkippedNoKey7284.get()} " +
            "untypedFrames=${untypedFrames7280.get()} " +
            "lastUntyped=${lastUntypedFrame7280.ifBlank { "-" }} " +
            "lastError7286=${lastErrorFrame7286.ifBlank { "-" }} " +
            "recentDistinct7286=${recent.joinToString(" | ").ifBlank { "-" }}"
    }

    fun setOnTrade7278(cb: (mint: String, priceSolPerToken: Double, marketCapSol: Double, isBuy: Boolean) -> Unit) {
        onTradeCb = cb
    }

    /**
     * V5.0.7743 — the rest of the trade frame. 7278 kept only the price; the
     * trader wallet, SOL size, side and the seller's remaining balance were
     * dropped, so WhaleDetector's launch tape, the real-time candle builder and
     * the dev-sell exit (all built for exactly this data) never received any.
     * [soldFractionOfHolding] is tokenAmount / (tokenAmount + newTokenBalance)
     * on a sell, else 0.
     */
    @Volatile private var onTradeDetailCb7743: ((mint: String, wallet: String, solAmount: Double, isBuy: Boolean, soldFractionOfHolding: Double, vSolInCurve: Double) -> Unit)? = null

    fun setOnTradeDetail7743(cb: (mint: String, wallet: String, solAmount: Double, isBuy: Boolean, soldFractionOfHolding: Double, vSolInCurve: Double) -> Unit) {
        onTradeDetailCb7743 = cb
    }

    /**
     * V5.0.7744 — pump.fun curves start with 30 SOL of virtual reserves, so the
     * SOL a curve has actually raised is vSolInBondingCurve minus this.
     */
    const val PUMP_INITIAL_VIRTUAL_SOL_7744 = 30.0

    // ── V5.0.8192 — trade-stream cost control ──
    /** Daily trade-frame budget (0.01 SOL per 10k): 100k ~= 0.10 SOL/day. Held positions are always kept on the stream. */
    internal const val DAILY_FRAME_BUDGET_8192 = 100_000L
    /** A launch (not held) is unsubscribed after this many frames: early-launch evidence is complete; curve RPC carries on. */
    internal const val LAUNCH_FRAME_CAP_8192 = 250L
    private val heldMints8192 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val framesByMint8192 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val framesToday8192 = AtomicLong(0L)
    @Volatile private var frameDay8192 = 0L
    private val launchSubsSkippedBudget8192 = AtomicLong(0L)
    private val launchCapUnsubs8192 = AtomicLong(0L)
    private val budgetUnsubs8192 = AtomicLong(0L)

    /** Pure: may a NEW launch be subscribed with [framesToday] already streamed (stop at 80% to leave room for holds)? */
    internal fun launchSubAllowed8192(framesToday: Long, budget: Long = DAILY_FRAME_BUDGET_8192): Boolean =
        framesToday < budget * 8 / 10

    /** Pure: should a non-held launch leave the stream after [mintFrames] frames, or because the day's budget is spent? */
    internal fun dropLaunch8192(held: Boolean, mintFrames: Long, framesToday: Long, budget: Long = DAILY_FRAME_BUDGET_8192): Boolean =
        !held && (mintFrames >= LAUNCH_FRAME_CAP_8192 || framesToday >= budget)

    /**
     * Pure (V5.0.8317): [dropLaunch8192] with a setup-watched coin exempt from the per-coin frame cap — the setup
     * refresher asked for its tape (watchForSetup8191), and 8314's busiest coins passed 250 frames and went STALE first.
     * The day's budget still binds every non-held coin.
     */
    internal fun dropLaunch8317(held: Boolean, setupWatched: Boolean, mintFrames: Long, framesToday: Long, budget: Long = DAILY_FRAME_BUDGET_8192): Boolean =
        !held && (framesToday >= budget || (!setupWatched && mintFrames >= LAUNCH_FRAME_CAP_8192))

    /** Pure (V5.0.8317): does the per-coin cap refuse a (re)subscription after [mintFrames] today? Never a held or setup-watched coin. */
    internal fun capBlocks8317(mintFrames: Long, held: Boolean, setupWatched: Boolean): Boolean =
        mintFrames >= LAUNCH_FRAME_CAP_8192 && !held && !setupWatched

    /** Pure: estimated SOL cost of [frames] metered messages. */
    internal fun frameCostSol8192(frames: Long): Double = frames / 10_000.0 * 0.01

    private fun rollDay8192(nowMs: Long) {
        val day = nowMs / 86_400_000L
        if (day != frameDay8192) {
            // V5.0.8691 — a process start is not a new day: the count resumes from what this UTC day already streamed.
            val restored = if (frameDay8192 == 0L) restoreFrames8691(day) else 0L
            frameDay8192 = day; framesToday8192.set(restored); framesByMint8192.clear()
        }
    }

    // ── V5.0.8691 §THE_DAILY_DATA_BUDGET_SURVIVES_A_RESTART ──
    // 8689 (key funded, keyed stream confirmed): 9,037 frames in ~14 minutes across 88 subscriptions, ~0.9 SOL/day at the
    // provider's 0.01 SOL per 10k frames. The 100k-frame (0.10 SOL) day cap was an in-memory counter, so every app start
    // reset it to zero and the cap never bound across the restarts a day of debugging makes. It is now persisted per UTC day.
    private const val FRAME_PERSIST_EVERY_8691 = 250L
    private fun frameFile8691(): java.io.File? =
        com.lifecyclebot.AATEApp.appContextOrNull()?.let { java.io.File(it.filesDir, "pump_frame_budget_8691.txt") }

    /** Pure: the frames already streamed on [today] by an earlier process ("day,frames"), else 0. */
    internal fun restoredFrames8691(saved: String?, today: Long): Long {
        val parts = saved?.trim()?.split(',') ?: return 0L
        if (parts.size != 2) return 0L
        val day = parts[0].toLongOrNull() ?: return 0L
        val frames = parts[1].toLongOrNull() ?: return 0L
        return if (day == today) frames.coerceAtLeast(0L) else 0L
    }

    private fun restoreFrames8691(today: Long): Long = try {
        restoredFrames8691(frameFile8691()?.takeIf { it.isFile }?.readText(), today)
    } catch (_: Throwable) { 0L }

    private fun persistFrames8691(day: Long, frames: Long) {
        try { frameFile8691()?.writeText("$day,$frames") } catch (_: Throwable) {}
    }

    private fun noteTradeFrame8192(mint: String) {
        val now = System.currentTimeMillis()
        rollDay8192(now)
        val today = framesToday8192.incrementAndGet()
        if (today % FRAME_PERSIST_EVERY_8691 == 0L) persistFrames8691(frameDay8192, today)
        if (framesByMint8192.size > 2_000) framesByMint8192.keys.retainAll(tradeSubscriptions7278 + heldMints8192)
        val mintFrames = framesByMint8192.computeIfAbsent(mint) { AtomicLong(0L) }.incrementAndGet()
        val held = mint in heldMints8192
        deservedFrame8952(mint)
        // V5.0.8952 — a selective (deserving) subscription leaves when its reason lapses
        if (!held && !tradeStreamEnabled8354 && releaseDeserving8952(mint, now)) return
        if (!dropLaunch8317(held, setupWatched8191(mint, now) || deservingNow8952(mint, now), mintFrames, today)) return   // V5.0.8317 / 8952 — setup watch and a deserving coin exempt from the cap
        if (today >= DAILY_FRAME_BUDGET_8192) {
            // Budget spent: everything but held positions leaves the stream until the UTC day rolls.
            val drop = (tradeSubscriptions7278 - heldMints8192).toList()
            if (drop.isEmpty()) return
            tradeSubscriptions7278.removeAll(drop.toSet()); lifecycleMints7420.keys.removeAll(drop.toSet())
            try { ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray(drop)).toString()) } catch (_: Throwable) {}
            budgetUnsubs8192.addAndGet(drop.size.toLong())
            setupMints8191.keys.removeAll(drop.toSet())
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_BUDGET_UNSUB_8192") } catch (_: Throwable) {}
            return
        }
        if (!tradeSubscriptions7278.remove(mint)) return
        lifecycleMints7420.remove(mint)
        try { ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray().put(mint)).toString()) } catch (_: Throwable) {}
        launchCapUnsubs8192.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_LAUNCH_CAP_UNSUB_8192") } catch (_: Throwable) {}
    }

    /** V5.0.9513 — PumpDataCost9513's per-launch line: PumpPortal frames today, launch subscriptions asked, launches skipped for budget. */
    internal fun launchCost9513(): LongArray {
        rollDay8192(System.currentTimeMillis())
        return longArrayOf(framesToday8192.get(), subRequested7420.get(), launchSubsSkippedBudget8192.get())
    }

    fun costLine8192(): String {
        rollDay8192(System.currentTimeMillis())
        val f = framesToday8192.get()
        return "cost8192[framesToday=$f estSolToday=${"%.4f".format(frameCostSol8192(f))} budget=$DAILY_FRAME_BUDGET_8192 " +
            "(${"%.2f".format(frameCostSol8192(DAILY_FRAME_BUDGET_8192))} SOL) held=${heldMints8192.size} launchCapUnsubs=${launchCapUnsubs8192.get()} " +
            "budgetUnsubs=${budgetUnsubs8192.get()} launchSubsSkippedBudget=${launchSubsSkippedBudget8192.get()} maxLaunches=$LIFECYCLE_MAX_7420 ttlMin=${LIFECYCLE_TTL_MS_7420 / 60_000L}]"
    }

    /**
     * V5.0.8190 — a launch inside PROJECT_SNIPER's window that reached the bot by another path (its lane hunter's sweep, a
     * throttled create frame) had no trade subscription, so its launch flow read FLOW_UNKNOWN and the sniper handed it on
     * as BIRTH. It joins the bounded fresh-lifecycle set (same cap and TTL as launches, inside the 8192 cost budget).
     */
    fun watchLaunch8190(mint: String) {
        if (mint.isBlank() || lifecycleMints7420.containsKey(mint) || tradeSubscriptions7278.contains(mint)) return
        registerFreshLifecycle7420(mint)
    }

    /**
     * V5.0.8193 — budget left today, and [mint] has not already used its frame cap today (never re-subscribed after it).
     * V5.0.8317 — a setup watch ([setup8317]: the refresher's own request, or a coin already setup-watched) is exempt from
     * the per-coin cap; the day's budget still governs it.
     */
    private fun meteredSubAllowed8193(mint: String, setup8317: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        rollDay8192(now)
        if (capBlocks8317(framesByMint8192[mint]?.get() ?: 0L, mint in heldMints8192, setup8317 || setupWatched8191(mint, now))) return false
        if (!launchSubAllowed8192(framesToday8192.get())) { launchSubsSkippedBudget8192.incrementAndGet(); return false }
        return true
    }

    internal fun releaseLifecycleSub8506(held: Boolean, setupWatched: Boolean): Boolean = !held && !setupWatched

    private fun releaseLifecycleSub8506(mint: String, nowMs: Long): Boolean =
        releaseLifecycleSub8506(mint in heldMints8192, setupWatched8191(mint, nowMs))

    private fun registerFreshLifecycle7420(mint: String) {
        if (mint.isBlank()) return
        // V5.0.9513 — every launch joins the free program tape's care first: PumpPortal's paid frame budget and per-launch
        // cap below decide only the paid trade subscription, never whether the bot reads the launch's prints.
        PumpDataCost9513.careLaunch9513(mint)
        rollDay8192(System.currentTimeMillis())
        if ((framesByMint8192[mint]?.get() ?: 0L) >= LAUNCH_FRAME_CAP_8192) return  // V5.0.8193 — capped today: stays off
        if (!launchSubAllowed8192(framesToday8192.get())) {
            launchSubsSkippedBudget8192.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_LAUNCH_SKIPPED_BUDGET_8192") } catch (_: Throwable) {}
            return
        }
        val now = System.currentTimeMillis()
        val expired = lifecycleMints7420.entries.filter { now - it.value > LIFECYCLE_TTL_MS_7420 }.map { it.key }
        if (expired.isNotEmpty()) {
            lifecycleMints7420.keys.removeAll(expired.toSet())
            // V5.0.8191 — a launch that is now a setup candidate keeps its trade stream past the lifecycle TTL.
            val unsub8191 = expired.filter { releaseLifecycleSub8506(it, now) }
            tradeSubscriptions7278.removeAll(unsub8191.toSet())
            if (tradeStreamKeyed7284() && unsub8191.isNotEmpty()) ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray(unsub8191)).toString())
            unsub7420.addAndGet(unsub8191.size.toLong())
            try { repeat(unsub8191.size) { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_UNSUBSCRIBED") } } catch (_: Throwable) {}
        }
        if (lifecycleMints7420.size >= LIFECYCLE_MAX_7420 && !lifecycleMints7420.containsKey(mint)) {
            val oldest = lifecycleMints7420.entries.minByOrNull { it.value }?.key
            if (oldest != null) {
                lifecycleMints7420.remove(oldest)
                if (releaseLifecycleSub8506(oldest, now) && tradeSubscriptions7278.remove(oldest)) {
                    if (tradeStreamKeyed7284()) ws?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray().put(oldest)).toString())
                    unsub7420.incrementAndGet()
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_UNSUBSCRIBED") } catch (_: Throwable) {}
                }
            }
        }
        lifecycleMints7420[mint] = now
        subRequested7420.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUB_REQUESTED") } catch (_: Throwable) {}
        if (!tradeStreamEnabled8354) { lifecycleSkippedOff8354.incrementAndGet(); return }   // V5.0.8354 — the launch is remembered (keep filter), never subscribed
        if (!tradeStreamKeyed7284()) {
            tradeSubscribeSkippedNoKey7284.incrementAndGet()
            return
        }
        if (admitForSubscribe8307(listOf(mint), now).isNotEmpty() && tradeSubscriptions7278.add(mint)) {
            noteSubscribeFrame8307(listOf(mint))
            val sent = ws?.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray().put(mint)).toString()) == true
            if (sent) {
                subOk7420.incrementAndGet()
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUB_OK") } catch (_: Throwable) {}
            } else {
                subFail7420.incrementAndGet()
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUB_FAIL") } catch (_: Throwable) {}
            }
        }
    }

    /**
     * Keep the trade subscription equal to [mints]: subscribe the new ones,
     * unsubscribe the ones no longer held. Idempotent; safe every tick.
     */
    fun syncTradeSubscriptions7278(mints: Set<String>) {
        val wanted = mints.filter { it.isNotBlank() }.toSet()
        maybeReprobeAuth8094()
        // V5.0.8192 — held positions are exempt from the launch cap and the daily budget.
        heldMints8192.retainAll(wanted); heldMints8192.addAll(wanted)
        // V5.0.8354 — the metered stream is off: held mints are remembered (HeliusCurveTape8354's keep filter), no frame is built.
        // V5.0.8952 — with the blanket switch off, a held pump.fun coin is the first coin that deserves the paid tape
        if (!tradeStreamEnabled8354) for (m in wanted) try { deserve8952(m, "HELD") } catch (_: Throwable) {}
        if (!tradeStreamEnabled8354) { unsupportedTradeDemand7485.clear(); return }

        // V5.0.7485 — when token-trade capability is unavailable there is no
        // executable subscription set to diff against. Maintain the desired
        // unsupported set directly: count newly wanted mints once, remove
        // demand that is no longer held, and return before frame construction.
        if (!tradeStreamKeyed7284()) {
            var newlyWanted7485 = 0
            for (mint in wanted) {
                if (unsupportedTradeDemand7485.add(mint)) newlyWanted7485++
                else unsupportedTradeDemandCoalesced7485.incrementAndGet()
            }
            unsupportedTradeDemand7485.removeIf { it !in wanted }
            if (newlyWanted7485 > 0) {
                tradeSubscribeSkippedNoKey7284.addAndGet(newlyWanted7485.toLong())
                try {
                    repeat(newlyWanted7485) {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUBSCRIBE_SKIPPED_NO_KEY_7284")
                    }
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_UNSUPPORTED_DEMAND_NEW_7485")
                } catch (_: Throwable) {}
            }
            return
        }

        // Capability became available: the real subscription set takes over.
        unsupportedTradeDemand7485.clear()
        val add = admitForSubscribe8307(wanted - tradeSubscriptions7278).toSet()   // V5.0.8307 — parked PumpSwap mints wait their ladder
        // V5.0.7743 — fresh-launch subscriptions (registerFreshLifecycle7420) are
        // not the held set and expire on their own 15-minute TTL. This diff used
        // to drop them on the next tick of the open-position loop (it passes held
        // curve mints only), which is why 5.0.7741 showed tradeSubscribedMints=3
        // against lifecycleMints=96 and every launch tape was empty.
        val drop = tradeSubscriptions7278 - wanted - lifecycleMints7420.keys - setupMints8191.keys   // V5.0.8191 — setup candidates keep theirs
        if (add.isEmpty() && drop.isEmpty()) return
        val sock = ws
        if (add.isNotEmpty()) {
            tradeSubscriptions7278.addAll(add)
            noteSubscribeFrame8307(add)
            val sent7279 = sock?.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray(add.toList())).toString()) == true
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUBSCRIBED_7278")
                // V5.0.7279 — 7278 counted sync calls (17) and could not say how
                // many mints were on the stream, nor whether the frame reached a
                // live socket. Mints and frames are counted separately now.
                repeat(add.size) { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_SUBSCRIBED_MINTS_7279") }
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (sent7279) "PUMP_TRADE_SUBSCRIBE_FRAME_SENT_7279" else "PUMP_TRADE_SUBSCRIBE_FRAME_QUEUED_NO_SOCKET_7279",
                )
            } catch (_: Throwable) {}
        }
        if (drop.isNotEmpty()) {
            tradeSubscriptions7278.removeAll(drop)
            sock?.send(JSONObject().put("method", "unsubscribeTokenTrade").put("keys", JSONArray(drop.toList())).toString())
        }
    }

    fun start(
        onNewToken: (mint: String, symbol: String, name: String, marketCapSol: Double) -> Unit,
        onMigration: (mint: String) -> Unit,
        apiKey7284: String = "",
    ) {
        if (!running.compareAndSet(false, true)) {
            // V5.0.8182 — a restart with a different key used to be ignored while the socket ran; now it reconnects keyed.
            if (keyChanged8181(this.apiKey7284, apiKey7284.trim())) {
                this.apiKey7284 = apiKey7284.trim()
                keyChanges8181.incrementAndGet()
                tradeAuthDenied7432.set(false)
                tradeAuthDeniedAtMs8094 = 0L
                authDenials8182.set(0L)
                unsupportedTradeDemand7485.clear()
                ErrorLogger.info(TAG, "already running — key changed, reconnecting keyed")
                try { ws?.close(1000, "key changed 8182") } catch (_: Throwable) {}
            } else ErrorLogger.warn(TAG, "already running — start() ignored")
            return
        }
        onNewTokenCb = onNewToken
        onMigrationCb = onMigration
        if (this.apiKey7284 != apiKey7284.trim()) {
            tradeAuthDenied7432.set(false)
            rpcFallbackObserved7432.set(false)
            unsupportedTradeDemand7485.clear()
        }
        this.apiKey7284 = apiKey7284.trim()
        tokenTradeStreamObserved7432.set(false)
        createStreamObserved7432.set(false)
        migrationStreamObserved7432.set(false)
        ErrorLogger.info(TAG, "trade stream ${if (tradeStreamKeyed7284()) "KEYED" else "NO_KEY — launches only (Settings > PumpPortal data key)"}")
        client = SharedHttpClient.wsBuilder()
            .socketFactory(WireSockets9391.factory)   // V5.0.9391
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        connect()
    }

    fun stop() {
        running.set(false)
        try { ws?.close(1000, "client stop") } catch (_: Exception) {}
        ws = null
        // V5.0.9650 — dispatcher is shared via SharedHttpClient.wsBuilder(); never shut it down from one stream.
        client = null
        ErrorLogger.info(TAG, "stopped")
    }

    private fun connect() {
        if (!running.get()) return
        // V5.0.7284 — the key rides the connection URL, never a log line.
        val url7284 = if (keyedAny8952()) "$URL?api-key=${java.net.URLEncoder.encode(apiKey7284, "UTF-8")}" else URL
        val req = Request.Builder().url(url7284).build()
        // V5.0.8182 — PumpPortal allows one connection: a socket being replaced is closed first, never left open beside it.
        ws?.let { old -> ws = null; try { old.close(1000, "replaced 8182") } catch (_: Throwable) {} }
        tradeFramesSinceConnect8182.set(0L)
        connectedKeyed8094 = keyedAny8952()
        ErrorLogger.info(TAG, "🔌 connecting to $URL${if (keyedAny8952()) " (keyed)" else ""} (attempt ${reconnectAttempt.get() + 1})")
        ws = client?.newWebSocket(req, listener)
    }

    // V5.0.9723 — launches and graduations now arrive from two sources (PumpPortal and the bot's own free feed, OwnFeed9723). Both
    // use the one reader below; the first to name a coin admits it and the second adds nothing.
    private val heardFirst9723 = object : LinkedHashMap<String, Boolean>(1_024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 8_192
    }
    private fun firstHeard9723(key: String): Boolean = synchronized(heardFirst9723) { heardFirst9723.put(key, true) == null }

    /** V5.0.9723 — a launch read from the chain, in PumpPortal's create-frame fields. True when it was the first to bring the coin. */
    fun offerCreate9723(frame: JSONObject): Boolean = running.get() && try { launchFrame9723(frame, fromPumpPortal = false) } catch (_: Throwable) { false }

    /** V5.0.9723 — a graduation read from the chain. True when it was the first to report it. */
    fun offerMigration9723(mint: String): Boolean = running.get() && try { graduationFrame9723(mint, fromPumpPortal = false) } catch (_: Throwable) { false }

    // V5.0.9726 — owner, 24 Dec: "not all pumpfun coins end in pump anymore". PumpPortal's frame usually lands first, and a
    // coin without the ending is not pump.fun's until the program itself has named it, so that frame was filed with no curve
    // address and no price; the program's own frame a second later held both and was thrown away as a repeat. 24 Dec, on chain:
    // 308 of 411 launches in five minutes had no `pump` ending. The program's frame now completes such a launch.
    private val filedUnpriced9726 = object : LinkedHashMap<String, Boolean>(256, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 4_096
    }
    private val launchesCompleted9726 = AtomicLong(0L)
    fun completedLine9726(): String = "launchesCompleted9726=${launchesCompleted9726.get()}"

    /** Pure: does the program's frame add anything to a launch the other source already filed? */
    internal fun completes9726(filedUnpriced: Boolean, paired: Boolean, vSol: Double, vTokens: Double): Boolean =
        (filedUnpriced || paired) && vSol.isFinite() && vTokens.isFinite() && vSol > 0.0 && vTokens > 0.0

    /** The curve's reserves in a launch frame: a paired curve's are stated with their real side; a SOL curve's follow from 30 SOL. */
    private fun fileReserves9726(mint: String, j: JSONObject, vSol: Double, vTokens: Double) {
        val real = j.optDouble("realSolInCurve9726", Double.NaN)
        if (real.isFinite()) com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(mint, vSol, vTokens, real, converted9106 = true)
        else com.lifecyclebot.engine.truth.CurveReserves7951.noteFrame7951(mint, vSol, vTokens)
    }

    private fun completeLaunch9726(mint: String, j: JSONObject) {
        val paired = j.has("realSolInCurve9726")
        val vSol = j.optDouble("vSolInBondingCurve", 0.0)
        val vTokens = j.optDouble("vTokensInBondingCurve", 0.0)
        val unpriced = synchronized(filedUnpriced9726) { filedUnpriced9726.remove(mint) != null }
        if (!pumpCurveFrame8657(j.optString("pool", ""), mint) || !completes9726(unpriced, paired, vSol, vTokens)) return
        val price = vSol / vTokens
        launchesCompleted9726.incrementAndGet()
        try { PumpCurveKeys7269.remember(mint, j.optString("bondingCurveKey", "")) } catch (_: Throwable) {}
        try { PumpCurveKeys7269.rememberCreate7280(mint, price, System.currentTimeMillis()) } catch (_: Throwable) {}
        try { fileReserves9726(mint, j, vSol, vTokens) } catch (_: Throwable) {}
        val mark = onTradeCb
        runCreateIntake8773 { mark?.invoke(mint, price, j.optDouble("marketCapSol", 0.0), true) }   // after the launch's own intake, in order
    }

    /**
     * Pure (V5.0.9895 §R941): the creator a create frame names. The chain decode (OwnFeed9723.createFrame) writes `creator`;
     * PumpPortal's create frame has no `creator` field, its creator is the frame's `traderPublicKey` (the create's signer, the
     * same key OperatorRegistry already files as the dev wallet). 8840 read only `creator`, so every launch PumpPortal heard
     * first reached LaunchFacts8840 with a blank creator and was dropped there: 29 Dec report, creates=284 against
     * sniperUnread NO_CREATE_HEARD_9348=927, and no first-block (bundle) read for MANIPULATED on those coins.
     */
    internal fun createCreator9895(creator: String, traderPublicKey: String): String =
        creator.trim().takeIf { it.length in 32..44 } ?: traderPublicKey.trim().takeIf { it.length in 32..44 }.orEmpty()

    /**
     * V5.0.9895 §R941 — every create frame, from either source and in either order, gives LaunchFacts8840 the launch's creator
     * and create signature (onCreate8840 keeps the first creator and only fills a missing signature / chain time). Before,
     * the second source's frame went to completeLaunch9726 and its creator and signature were never filed. A PumpPortal
     * frame's own creator buy is also put on the tape by the same rule as its trade frames (tapeFrame8285: its signature,
     * venue and stated time), so the create transaction's own print is in the launch fold when the frame states its time.
     */
    private fun createFacts9895(mint: String, j: JSONObject, fromPumpPortal: Boolean) {
        val creator = createCreator9895(j.optString("creator", ""), j.optString("traderPublicKey", ""))
        try { com.lifecyclebot.engine.truth.LaunchFacts8840.onCreate8840(mint, creator, j.optString("signature", "").trim()) } catch (_: Throwable) {}
        if (!fromPumpPortal || !pumpCurveFrame8657(j.optString("pool", ""), mint)) return
        val sol = j.optDouble("solAmount", 0.0)
        val tokens = j.optDouble("initialBuy", 0.0)
        val vSol = j.optDouble("vSolInBondingCurve", 0.0)
        val vTokens = j.optDouble("vTokensInBondingCurve", 0.0)
        if (!(sol > 0.0 && tokens > 0.0 && vSol > 0.0 && vTokens > 0.0) || !sol.isFinite() || !tokens.isFinite() ||
            !vSol.isFinite() || !vTokens.isFinite() || j.optString("signature", "").isBlank()) return
        try { tapeFrame8285(j, mint, vSol / vTokens, sol, tokens, isBuy = true) } catch (_: Throwable) {}
    }

    private fun launchFrame9723(j: JSONObject, fromPumpPortal: Boolean): Boolean {
        val mint = j.optString("mint", "")
        val symbol = j.optString("symbol", "?")
        val name = j.optString("name", "?")
        val marketCapSol = j.optDouble("marketCapSol", 0.0)
        if (mint.isBlank()) return false
        if (MayhemMark9726.banned(mint)) return false   // V5.0.9726
        createFacts9895(mint, j, fromPumpPortal)   // V5.0.9895 §R941 — each source's creator and create signature, first or second
        if (!firstHeard9723(mint)) {   // the other source already brought this launch: admitted once, on the first frame
            if (fromPumpPortal) PumpDataCost9513.heard9513(mint, PumpDataCost9513.Heard9513.PUMPPORTAL)
            else completeLaunch9726(mint, j)   // V5.0.9726
            return false
        }
        // V5.0.7401 — creator identity is launch timing evidence.
        // Persist it on the fastest create socket BEFORE any
        // adaptive create throttle or downstream enrichment.
        try {
            com.lifecyclebot.engine.OperatorRegistry.set(
                mint, j.optString("traderPublicKey", "")
            )
        } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.RunnerLlm9230.onCreate9230(mint, name, symbol) } catch (_: Throwable) {}   // V5.0.9230 — the LLM grade's name and ticker
        // V5.0.7269 — the curve address rides in this payload; keep
        // it so the mark fan-out can read the curve from chain state
        // when no aggregator lists the mint. Recorded before the
        // throttle so a held mint is never left without its key.
        val curveFrame8657 = pumpCurveFrame8657(j.optString("pool", ""), mint)  // V5.0.8657
        if (!curveFrame8657) nonPumpCurveFrame8657("CREATE")
        if (curveFrame8657) try {
                            PumpCurveKeys7269.remember(mint, j.optString("bondingCurveKey", ""))
        } catch (_: Throwable) {}
        // V5.0.4168 — PumpPortal WS adaptive throttle. Drops
        // dust-mcap creates BEFORE they trigger the cascade
        // (provider proofs, rugcheck, Birdeye/DexScreener
        // enrichment) that drives the bulk of mobile-data
        // burn. Threshold rises when watchlist saturates.
        // V5.0.7279 — the create frame carries the curve's virtual
        // reserves after the dev buy: the spot price at t=0, from
        // the same field pair every trade frame carries. Delivered
        // through the trade callback after intake has created the
        // token row, so the first mark exists before the first
        // evaluation instead of after the first aggregator poll.
        // V5.0.7280 — and remembered as the launch price before the
        // throttle, so a later ticket's multiple over it is known.
        // V5.0.9726 — a paired coin's frame prices it only when the reserves are stated in SOL (OwnFeed9723.pricePaired9726)
        val pairedUnstated9726 = !j.has("realSolInCurve9726") && (try { QuoteTruth8952.nonSol8952(mint) } catch (_: Throwable) { false })
        val vSol0 = if (pairedUnstated9726) 0.0 else j.optDouble("vSolInBondingCurve", 0.0)
        val vTok0 = j.optDouble("vTokensInBondingCurve", 0.0)
        val priceSol0 = if (curveFrame8657 && vSol0.isFinite() && vTok0.isFinite() && vSol0 > 0.0 && vTok0 > 0.0) vSol0 / vTok0 else 0.0
        if (!(priceSol0.isFinite() && priceSol0 > 0.0)) synchronized(filedUnpriced9726) { filedUnpriced9726.put(mint, true) }   // V5.0.9726
        try { com.lifecyclebot.engine.truth.AdmissionBirth8144.noteCreateFrame8144(mint) } catch (_: Throwable) {}  // V5.0.8144 — every frame's birth, before the throttle
        try { com.lifecyclebot.engine.truth.LaunchCohort8173.noteCreateIntake8173(mint, priceSol0.isFinite() && priceSol0 > 0.0) } catch (_: Throwable) {}  // V5.0.8173 — no reserves in the frame: read the curve now
        if (priceSol0.isFinite() && priceSol0 > 0.0) {
            try { PumpCurveKeys7269.rememberCreate7280(mint, priceSol0, System.currentTimeMillis()) } catch (_: Throwable) {}
            // V5.0.7951 — the create frame's reserves are the curve's first liquidity reading.
            try { fileReserves9726(mint, j, vSol0, vTok0) } catch (_: Throwable) {}   // V5.0.9726
            // V5.0.8136 — the create frame is a PRICE observation (the dev's seed buy is no crowd buyer).
            try { com.lifecyclebot.engine.truth.LaunchEvidence8136.notePrice8136(mint) } catch (_: Throwable) {}
        }
        // V5.0.8118 — remembered for a later admission when the launch enters the proven $10k-$100k band.
        try { com.lifecyclebot.engine.truth.PumpBandEntry8118.noteCreate8118(mint, symbol, name) } catch (_: Throwable) {}
        if (fromPumpPortal) PumpDataCost9513.heard9513(mint, PumpDataCost9513.Heard9513.PUMPPORTAL)   // V5.0.9513 — launches heard today
        if (!com.lifecyclebot.engine.PumpPortalThrottle.allowCreate(marketCapSol)) return true
        if (fromPumpPortal) createStreamObserved7432.set(true)
        registerFreshLifecycle7420(mint)
        if (fromPumpPortal) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_CREATE_STREAM_ACTIVE_7432") } catch (_: Throwable) {}
        // V5.0.8773 — code audit (discovery F5): the create intake (~1,000 lines, global monitors) ran on this
        // WebSocket reader thread, so while a scanner or the bot loop held the registry / token-map monitor every
        // frame queued behind it (creates and held-coin marks late). It runs on its own single thread, in order;
        // the create's mark follows its admission there. A full queue runs it here, as before (never dropped).
        val createCb8773 = onNewTokenCb
        val tradeCb8773 = onTradeCb
        runCreateIntake8773 {
            createCb8773?.invoke(mint, symbol, name, marketCapSol)
            if (priceSol0.isFinite() && priceSol0 > 0.0) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_CREATE_MARK_EMITTED_7279") } catch (_: Throwable) {}
                // V5.0.8136 — a mark only: the trade callback's side flag is ignored by its reader and this
                // emission never reaches the buyer tape (onTradeDetailCb7743 / TradeTape8100 get swaps only).
                tradeCb8773?.invoke(mint, priceSol0, marketCapSol, true)
            }
        }
        return true
    }

    private fun graduationFrame9723(mint: String, fromPumpPortal: Boolean): Boolean {
        if (mint.isBlank() || !firstHeard9723("GRADUATED:$mint")) return false
        com.lifecyclebot.engine.PumpPortalThrottle.allowMigrate()
        if (fromPumpPortal) migrationStreamObserved7432.set(true)
        noteMigrationFrame8307(mint)   // V5.0.8307 — migration evidence for the PumpSwap scope
        if (fromPumpPortal) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_MIGRATION_STREAM_ACTIVE_7432") } catch (_: Throwable) {}
        onMigrationCb?.invoke(mint)
        return true
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            reconnectAttempt.set(0)
            tokenTradeStreamObserved7432.set(false)
            // This scope check is bounded per *socket*, including the scheduled auth re-probes.
            curveProbeUsed8645.set(false)
            curveProbeMint8645 = ""
            curveProbeAtMs8645 = 0L
            lastPumpSwapErrorAtMs8645 = 0L
            lastGenericErrorAtMs8645 = 0L
            curveProbeConfirmedOnSocket8645.set(false)
            curveProbeDeniedOnSocket8645.set(false)
            ErrorLogger.info(TAG, "✅ connected — subscribing to subscribeNewToken + subscribeMigration (free)")
            webSocket.send(JSONObject().put("method", "subscribeNewToken").toString())
            webSocket.send(JSONObject().put("method", "subscribeMigration").toString())
            // V5.0.7278 — re-arm the held-mint trade stream after a reconnect.
            val held7278 = tradeSubscriptions7278.toList()
            if (held7278.isNotEmpty() && tradeStreamKeyed7284()) {
                noteSubscribeFrame8307(held7278)
                webSocket.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray(held7278)).toString())
            } else if (held7278.isNotEmpty() && keyedAny8952()) {   // V5.0.8952 — the selective (deserving) set re-arms too
                noteSubscribeFrame8307(held7278)
                webSocket.send(JSONObject().put("method", "subscribeTokenTrade").put("keys", JSONArray(held7278)).toString())
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val m9453 = com.lifecyclebot.engine.AllocMeter9261.begin9263(); try {   // V5.0.9453 — this handler's own allocation, metered
            try { NetBytes9368.ws("PUMPPORTAL_WS", text.length) } catch (_: Throwable) {}   // V5.0.9368
            // V5.0.8136 — every frame is also the band watch's clock (throttled inside): a launch that crosses into the
            // $10k-$100k band on an executed-trade mark or the curve's reserves is admitted even with no trade stream.
            try { com.lifecyclebot.engine.truth.PumpBandEntry8118.maybeSweep8136() } catch (_: Throwable) {}
            try {
                val j = NetParseGuard8305.parseObject8305("PUMP_PORTAL", text) ?: return  // V5.0.8305
                val txType = j.optString("txType", "")
                // A socket write is not a subscription acceptance. An auth/funding
                // refusal disables keyed methods for this credential state, while
                // free create/migration and the independent RPC curve ladder remain.
                val error7432 = listOf(j.optString("message"), j.optString("error"),
                    j.optString("errors")).joinToString(" ").lowercase()
                if (isPumpSwapRefusal8307(error7432)) {
                    val now8645 = System.currentTimeMillis()
                    lastPumpSwapErrorAtMs8645 = now8645
                    notePumpSwapRefusal8307(now8645) // V5.0.8307 — migrated mints only
                    // The generic error may have arrived *before* this PumpSwap error. Verify its scope once.
                    if (pairedDenialsNeedCurveProbe8645(lastGenericErrorAtMs8645, now8645, now8645, curveProbeUsed8645.get()))
                        probeCurveOnly8645(now8645)
                } else if (isTradeAuthRefusal7432(error7432)) {
                    val now8645 = System.currentTimeMillis()
                    lastGenericErrorAtMs8645 = now8645
                    val ambiguous8645 = pairedDenialsNeedCurveProbe8645(now8645, lastPumpSwapErrorAtMs8645, now8645,
                        curveProbeUsed8645.get()) && probeCurveOnly8645(now8645)
                    if (!ambiguous8645 && !tradeAuthDenied7432.get()) {
                        // A generic denial to the *isolated curve-only request* confirms this is not just PumpSwap.
                        if (curveProbeMint8645.isNotBlank() && !curveProbeConfirmedOnSocket8645.get() &&
                            curveProbeDeniedOnSocket8645.compareAndSet(false, true)) curveProbeDenied8645.incrementAndGet()
                        tradeAuthDenied7432.set(true)
                        tradeAuthDeniedAtMs8094 = now8645
                        authDenials8182.incrementAndGet()
                        tokenTradeStreamObserved7432.set(false)
                        tradeSubscriptions7278.clear()
                        subFail7420.incrementAndGet()
                        try {
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TOKEN_TRADE_STREAM_UNAVAILABLE_AUTH_7432")
                            ErrorLogger.warn(TAG, "PumpPortal refused keyed token trades; separate key billing/entitlement confirmation is needed; RPC fallback continues")
                        } catch (_: Throwable) {}
                    }
                }
                // V5.0.7279 — every frame is counted by its own type, so a stream
                // that delivers no buy/sell frames is distinguishable from one
                // whose frames arrive under a name this parser does not read.
                // 5.0.7278: 17 subscriptions, 0 trade events, and nothing to say
                // which of the two it was.
                try {
                    val kind7279 = if (txType.isBlank()) {
                        if (j.has("message")) "message" else if (j.has("errors")) "error" else "untyped"
                    } else txType.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(16)
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_WS_FRAME_7279_$kind7279")
                    if (txType.isBlank() && firstUntypedLogged7279.compareAndSet(false, true)) {
                        ErrorLogger.info(TAG, "first untyped frame: ${text.take(220)}")
                    }
                    // V5.0.7280 — 5.0.7279: 85 `message` frames, 50 mints subscribed,
                    // zero trade frames, and the frame text never reached the
                    // snapshot. The last one is kept for the status line.
                    if (txType.isBlank()) {
                        lastUntypedFrame7280 = text.take(200).replace('\n', ' ')
                        untypedFrames7280.incrementAndGet()
                        rememberUntyped7286(text, isError = j.has("errors") || j.has("error"))
                    }
                } catch (_: Throwable) {}
                when {
                    // V5.0.7278 — a trade on a held curve is a mark.
                    txType == "buy" || txType == "sell" -> {
                        val mint = j.optString("mint", "")
                        if (mint.isBlank()) return
                        noteTradeFrame8192(mint)  // V5.0.8192 — metered: per-launch cap and daily budget
                        // V5.0.8307 — a PumpSwap frame carries no curve reserves: its own sizes price it, onto the tape only.
                        if (venue8285(j.optString("pool", "")) == com.lifecyclebot.engine.truth.TradeTape8100.VENUE_AMM_8285) {
                            notePumpSwapFrame8307(); ammFrame8307(j, mint, txType == "buy"); return
                        }
                        // V5.0.8657 — pump.fun curve math (vSol / vTok, the curve-account layout) only for a pump.fun curve frame.
                        if (!pumpCurveFrame8657(j.optString("pool", ""), mint)) { nonPumpCurveFrame8657("TRADE"); return }
                        // V5.0.8952 — a curve quoted in USDC or another pump.fun coin: its frame's "SOL" fields are not lamports
                        // (the program tape decodes and converts it from the event's own quote mint)
                        if (!QuoteTruth8952.quoteIdentityReady9320(mint)) { nonPumpCurveFrame8657("QUOTE_IDENTITY_UNAVAILABLE_9320"); return }
                        if (QuoteTruth8952.nonSol8952(mint)) { nonPumpCurveFrame8657("NON_SOL_QUOTE_8952"); return }
                        try { PumpCurveKeys7269.remember(mint, j.optString("bondingCurveKey", "")) } catch (_: Throwable) {}
                        val vSol = j.optDouble("vSolInBondingCurve", 0.0)
                        val vTok = j.optDouble("vTokensInBondingCurve", 0.0)
                        val mcapSol = j.optDouble("marketCapSol", 0.0)
                        if (!vSol.isFinite() || !vTok.isFinite() || vSol <= 0.0 || vTok <= 0.0) return
                        // V5.0.7951 — the curve's reserves, kept by mint even before a token row exists.
                        try { com.lifecyclebot.engine.truth.CurveReserves7951.noteFrame7951(mint, vSol, vTok) } catch (_: Throwable) {}
                        val priceSol = vSol / vTok
                        if (!priceSol.isFinite() || priceSol <= 0.0) return
                        // A true executed curve swap on the isolated mint is the sole positive proof of the probe.
                        if (mint == curveProbeMint8645 && connectedKeyed8094 &&
                            curveProbeConfirmedOnSocket8645.compareAndSet(false, true)) {
                            curveProbeFrames8645.incrementAndGet()
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_CURVE_PROBE_FRAME_CONFIRMED_8645") } catch (_: Throwable) {}
                        }
                        if (!tradeAuthDenied7432.get()) tokenTradeStreamObserved7432.set(true)
                        coverageSuspect8307.remove(mint)   // V5.0.8307 — its first print: the stream does carry it
                        // V5.0.8182 — an actual trade frame is the only proof the paid stream works.
                        tradeFramesSinceConnect8182.incrementAndGet()
                        lastTradeFrameMs8462 = System.currentTimeMillis()
                        if (tradeConfirmedAtMs8182 == 0L) tradeConfirmedAtMs8182 = System.currentTimeMillis()
                        authDenials8182.set(0L)
                        // V5.0.8136 — one swap is one swap: a repeated or re-sent frame (same signature, or the same
                        // signer, side, size and post-trade reserves) stops here, before any buyer tape or counter.
                        val swapKey8136 = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(
                            mint, j.optString("signature", ""), j.optString("traderPublicKey", ""), txType == "buy",
                            j.optDouble("solAmount", 0.0), vSol, vTok,
                        )
                        if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, swapKey8136)) {
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_DUPLICATE_FRAME_8136") } catch (_: Throwable) {}
                            return
                        }
                        try {
                            if (tokenTradeStreamActive7432())
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TOKEN_TRADE_STREAM_ACTIVE_7432")
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_EVENT_7278")
                            if (txType == "buy") {
                                eventBuy7420.incrementAndGet()
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_EVENT_BUY")
                            } else {
                                eventSell7420.incrementAndGet()
                                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_TRADE_EVENT_SELL")
                            }
                        } catch (_: Throwable) {}
                        try {
                            val sol7743 = j.optDouble("solAmount", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                            val tok7743 = j.optDouble("tokenAmount", 0.0)
                            val left7743 = j.optDouble("newTokenBalance", -1.0)
                            val soldFrac7743 = if (txType == "sell" && tok7743.isFinite() && tok7743 > 0.0 && left7743.isFinite() && left7743 >= 0.0)
                                tok7743 / (tok7743 + left7743) else 0.0
                            // The detail callback can release a deferred evaluation. Publish this swap first.
                            try { tapeFrame8285(j, mint, priceSol, sol7743, tok7743, txType == "buy") } catch (_: Throwable) {}
                            onTradeDetailCb7743?.invoke(mint, j.optString("traderPublicKey", ""), sol7743, txType == "buy", soldFrac7743, vSol)
                        } catch (_: Throwable) {}
                        onTradeCb?.invoke(mint, priceSol, mcapSol, txType == "buy")
                    }
                    txType == "create" || j.has("name") && j.has("symbol") && j.has("mint") -> {
                        launchFrame9723(j, fromPumpPortal = true)
                    }
                    txType == "migrate" || j.optString("event", "") == "migration" -> {
                        graduationFrame9723(j.optString("mint", j.optString("address", "")), fromPumpPortal = true)
                    }
                }
            } catch (_: OutOfMemoryError) { NetParseGuard8305.dropOom8305("PUMP_PORTAL")  // V5.0.8305 — never fatal on the reader thread
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "parse error: ${e.message?.take(80)}")
            }
            } finally { com.lifecyclebot.engine.AllocMeter9261.end9263("WS_PUMPPORTAL_9453", m9453) }   // V5.0.9453
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (ws === webSocket) { ws = null; tokenTradeStreamObserved7432.set(false) }
            ErrorLogger.info(TAG, "closing code=$code reason=$reason")
            webSocket.close(1000, null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val current8182 = ws === webSocket || ws == null
            if (ws === webSocket) { ws = null; tokenTradeStreamObserved7432.set(false) }
            ErrorLogger.warn(TAG, "❌ failure: ${t.message?.take(100)} — will reconnect")
            if (current8182) scheduleReconnect()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            // V5.0.8182 — only the CURRENT socket's close reconnects; a replaced one closing must not open a second.
            val current8182 = ws === webSocket || ws == null
            if (ws === webSocket) { ws = null; tokenTradeStreamObserved7432.set(false) }
            ErrorLogger.info(TAG, "closed code=$code")
            if (running.get() && current8182) scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        if (!running.get()) return
        val attempt = reconnectAttempt.incrementAndGet()
        val delayMs = (1000L * (1 shl (attempt.coerceAtMost(5).toInt()))).coerceAtMost(30_000L)
        Thread {
            try { Thread.sleep(delayMs) } catch (_: InterruptedException) { return@Thread }
            connect()
        }.start()
    }

    // ── V5.0.8285 — trade-frame provenance (the 8192 frame budget above is untouched) ──

    /** Pure: the venue a PumpPortal trade frame executed on, from its `pool` field (blank / "pump" = the bonding curve). */
    /**
     * V5.0.8657 §PUMP_CURVE_MATH_ONLY_ON_PUMP_CURVES — the 8655 edge export held ~96 PumpPortal launches whose 5-minute
     * label read the same +2,9xx % from a ~$2,450 cap on different coins, none a "...pump" mint and none fillable. PumpPortal
     * also streams other launchpads (bonk / LaunchLab / ...), and every frame was priced as vSol / vTok, its
     * `bondingCurveKey` remembered as a pump.fun curve and later decoded with pump.fun's account layout. A frame is
     * priced as a pump.fun curve only when its pool is the pump curve ("" or "pump") AND the mint is a pump.fun mint.
     * Other launchpads' coins are priced by the venues that list them (DexScreener / Jupiter / pool vaults).
     */
    const val CREATE_QUEUE_8773 = 4_096

    /** V5.0.8773 — the create intake's own single thread (bounded queue; a full queue runs the work on the caller). */
    private val createIntake8773: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(4_096),
            java.util.concurrent.ThreadFactory { r -> Thread(r, "pumpportal-create-8773").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy()).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    internal fun runCreateIntake8773(work: () -> Unit) {
        try {
            createIntake8773.execute {
                try { work() } catch (t: Throwable) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMPPORTAL_CREATE_INTAKE_ERROR_8773") } catch (_: Throwable) {} }
            }
        } catch (_: Throwable) { try { work() } catch (_: Throwable) {} }
    }

    internal fun pumpCurveFrame8657(pool: String, mint: String): Boolean {
        val p = pool.trim().lowercase()
        // V5.0.9105 — a suffix-less coin passes once the pump.fun program itself vouched for it (PumpMints9105, from the
        //    program tape's own events); PumpPortal's pool label alone does not (8657: it streams other launchpads too)
        return (p.isEmpty() || p == "pump") && PumpCurveKeys7269.isPumpMint8658(mint)
    }

    private fun nonPumpCurveFrame8657(kind: String) {
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMPPORTAL_NON_PUMP_CURVE_FRAME_UNPRICED_8657_$kind") } catch (_: Throwable) {}
    }

    internal fun venue8285(pool: String): String = when (pool.trim().lowercase()) {
        "", "pump" -> com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285
        "pump-amm", "pumpswap" -> com.lifecyclebot.engine.truth.TradeTape8100.VENUE_AMM_8285
        else -> "pumpportal:" + pool.trim().lowercase().take(24)
    }

    /** Pure: a frame timestamp as epoch ms (seconds or ms accepted), 0 when the frame states none. */
    internal fun frameEventMs8285(raw: Long): Long = when {
        raw <= 0L -> 0L
        raw < 100_000_000_000L -> raw * 1_000L
        else -> raw
    }

    /** One PumpPortal trade frame onto the executed-trade tape with its signature, venue, token size and timestamps. */
    private fun tapeFrame8285(j: JSONObject, mint: String, priceSol: Double, sol: Double, tokenQty: Double, isBuy: Boolean) {
        val recv = System.currentTimeMillis()
        val at = frameEventMs8285(j.optLong("timestamp", 0L))
        val venue = when (val v = venue8285(j.optString("pool", ""))) {
            com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285 -> "CURVE"
            com.lifecyclebot.engine.truth.TradeTape8100.VENUE_AMM_8285 -> "PUMPSWAP"
            else -> v
        }
        HeliusCurveTape8354.notePumpPortalPrint8354()   // V5.0.8354 — prints{pumpportal=} on the curve-tape line
        com.lifecyclebot.engine.truth.TradeTape8100.note8285(
            mint, priceSol, sol, tokenQty, isBuy, com.lifecyclebot.engine.truth.TradeTape8100.SRC_PUMPPORTAL_8285,
            pool = venue8285(j.optString("pool", "")), signature = j.optString("signature", ""),
            eventMs = frameEventMs8285(j.optLong("timestamp", 0L)), recvMs = System.currentTimeMillis(),
            wallet = j.optString("traderPublicKey", ""),
            // V5.0.8750 — the frame itself declares the price basis: a bonding-curve frame carrying its reserves fields is priced
            // from them (vSol / vTokens); every other frame (the AMM's) prices itself from its own SOL / tokens
            priceBasis8750 = if (venue8285(j.optString("pool", "")) == com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285 &&
                j.optDouble("vSolInBondingCurve", 0.0) > 0.0 && j.optDouble("vTokensInBondingCurve", 0.0) > 0.0)
                com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES else com.lifecyclebot.engine.truth.PrintWitness8750.Basis.TRADE_RATIO,
        )
        com.lifecyclebot.engine.market.KineticFlow8506.observe(com.lifecyclebot.engine.market.KineticFlow8506.Swap(
            mint, venue, j.optString("signature"), j.optString("traderPublicKey"), isBuy, sol, tokenQty,
            at.takeIf { it > 0 } ?: recv, j.optLong("slot"), sourceTime = at > 0), recv)
    }
}
