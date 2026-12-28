package com.lifecyclebot.network

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Dns
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class SwapQuote(
    val raw: JSONObject,
    val outAmount: Long,
    val priceImpactPct: Double,

    // Jupiter v2 / Ultra-style fields
    val requestId: String = "",
    val swapTransaction: String = "",
    val isUltra: Boolean = false,

    // original request params
    val inputMint: String = "",
    val outputMint: String = "",
    val inAmount: Long = 0L,

    // route metadata
    val router: String = "unknown",
    val isRfqRoute: Boolean = false,

    // V5.9.481 — when an Ultra binding-order request was rejected by the
    // RFQ market makers and we fell back to v6, this carries the reason
    // string so callers can surface it in forensics ('Ultra rejected →
    // Metis fallback') instead of leaving the operator wondering why the
    // sell didn't go through Ultra like the buy did.
    val ultraRejectedReason: String = "",
    /** Local receipt time, preserved through copy/rebuild. An old response is not a fresh executable quote. */
    val receivedAtMs8521: Long = System.currentTimeMillis(),
)

data class SwapTxResult(
    val txBase64: String,
    val requestId: String = "",
    val router: String = "unknown",
    val isRfqRoute: Boolean = false,
    // V5.9.482 — surface Jupiter's dynamicSlippageReport so callers can
    // log into LiveTradeLogStore (Forensics tile). picked = the slippageBps
    // Jupiter chose via simulation; incurred = the actual simulated slip.
    val dynSlipPickedBps: Int = -1,
    val dynSlipIncurredBps: Int = -1,
    // True only after the binary v0 transaction proves a CU price and carries
    // the locally-appended Helius tip transfer required by Sender.
    val senderCompatible: Boolean = false,
    val senderTipLamports: Long = 0L,
    /** The exact quote/order represented by txBase64 (Ultra may replace an indicative quote while building). */
    val executionQuote8521: SwapQuote? = null,
    /** Dynamic report's simulated output, not a decoded transaction minimum. */
    val dynSlipOtherAmountRaw8521: Long? = null,
)

/** A local pause covers every observation host. A real provider error still uses the route ladder. */
internal class ObservationDeferred9743(message: String) : RuntimeException(message) {
    override fun fillInStackTrace(): Throwable = this
}

internal inline fun <T> withQuoteFallback9743(request: () -> T, fallback: (Exception) -> T): T =
    try { request() }
    catch (pause: ObservationDeferred9743) { throw pause }
    catch (failure: Exception) { fallback(failure) }

class JupiterApi(
    apiKey: String = "",
    // V5.0.7397 — price/mark lookups only. They yield the Jupiter quota to
    // exits and buys for a short window after any 429.
    private val observationOnly7397: Boolean = false,
) {

    // V5.0.7321 — keyless callers (mark fan-out, identity repair, price
    // fallback, crypto, bridge) hit api.jup.ag without a key, got 401, and
    // armed the shared jupiter_quote/jupiter lockout that then refused the
    // LIVE BUY quote before it was sent (quoteReq=66 quoteOk=1). A blank key
    // now resolves to the app's Jupiter key.
    private val apiKey: String = apiKey.ifBlank {
        try { com.lifecyclebot.data.DefaultKeys.JUPITER } catch (_: Throwable) { "" }
    }

    companion object {
        private const val SIM_HEDGE_MS_9757 = 600L
        private const val SIM_BUDGET_MS_9757 = 12_000L
        private val simPool9757 = java.util.concurrent.ThreadPoolExecutor(0, 8, 30L, TimeUnit.SECONDS,
            java.util.concurrent.SynchronousQueue(), java.util.concurrent.ThreadFactory { r -> Thread(r, "AATE-sim-9757").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy())

        // ── V5.0.9239 §A_BUY_IS_BUILT_IN_ONE_CALL ─────────────────────────────────────────────────────────────────────────────
        // Jupiter's Swap V2 docs (developers.jup.ag/docs/swap/build): GET /swap/v2/build returns the route (inAmount, outAmount,
        // otherAmountThreshold, routePlan), computeBudgetInstructions (unit price only), setupInstructions, swapInstruction,
        // cleanupInstruction, otherInstructions, addressesByLookupTableAddress and blockhashWithMetadata {blockhash: bytes,
        // lastValidBlockHeight}; "single call instead of two" for Metis /quote + /swap-instructions; legacy /swap/v1 is "no longer
        // actively maintained"; /build carries no Jupiter swap fee. The live buy took a v6 /quote, then a POST /swap per host (up
        // to three tries with 1.5 s / 3 s sleeps on a 12 s call) before it could sign.
        const val ROUTER_BUILD_9239 = "metis_build9239"
        private const val BUILD_CU_LIMIT_9239 = 400_000
        internal val build9239 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
        internal fun build9239Inc(k: String) { build9239.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet() }
        fun statusLine9239(): String = "build9239{" + build9239.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            " rule=a live buy is quoted and built by Jupiter /swap/v2/build in one call and compiled here; any failure takes the v6 quote}"

        /** Pure: /build's blockhash (a byte array, or base58 text) as 32 bytes, or null. */
        internal fun blockhash9239(o: JSONObject?): ByteArray? {
            val v = o?.opt("blockhash") ?: return null
            val b = when (v) {
                is org.json.JSONArray -> ByteArray(v.length()) { v.optInt(it).toByte() }
                is String -> try { io.github.novacrypto.base58.Base58.base58Decode(v) } catch (_: Throwable) { null }
                else -> null
            }
            return b?.takeIf { it.size == 32 }
        }

        /** Pure: the /build response's instructions in order: our compute-unit limit, its unit price, setup, swap, cleanup, other. */
        internal fun buildIxs9239(json: JSONObject): List<PairedBuy9124.Ix> {
            val out = ArrayList<PairedBuy9124.Ix>()
            out += PairedBuy9124.Ix("ComputeBudget111111111111111111111111111111", emptyList(),
                byteArrayOf(2) + ByteArray(4) { ((BUILD_CU_LIMIT_9239 ushr (8 * it)) and 0xff).toByte() })
            fun arr(k: String) { json.optJSONArray(k)?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { out += PairedBuy9124.jupiterIx9124(it) } } }
            arr("computeBudgetInstructions")
            arr("setupInstructions")
            out += PairedBuy9124.jupiterIx9124(json.getJSONObject("swapInstruction"))
            json.optJSONObject("cleanupInstruction")?.let { out += PairedBuy9124.jupiterIx9124(it) }
            arr("otherInstructions")
            return out
        }

        /** Pure: addressesByLookupTableAddress as table -> its keys. */
        internal fun tables9239(json: JSONObject): Map<String, List<String>> {
            val o = json.optJSONObject("addressesByLookupTableAddress") ?: return emptyMap()
            val m = LinkedHashMap<String, List<String>>()
            for (k in o.keys()) { val a = o.optJSONArray(k) ?: continue; m[k] = List(a.length()) { a.getString(it) } }
            return m
        }


        const val SOL_MINT = "So11111111111111111111111111111111111111112"
        /** V5.0.8045 — route account cap so the swap plus our CU-price / tip instructions fits one transaction. */
        const val MAX_ROUTE_ACCOUNTS_8045 = 48

        internal fun retryableSlippageSimulation7688(error: String?): Boolean {
            if (error == null || !error.startsWith("Simulate failed:")) return false
            // Custom codes belong to the failing program, not to all routed DEXes.
            return error.contains("Program JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4 failed:") &&
                (com.lifecyclebot.engine.Rx9764.of("(?i)\\b0x1771\\b").containsMatchIn(error) ||
                    com.lifecyclebot.engine.Rx9764.of("\\\"Custom\\\"\\s*:\\s*6001\\b").containsMatchIn(error))
        }

        private const val TAG = "JupiterApi"

        // V5.9.28 (live-trading fix): migrated from dead quote-api.jup.ag/v6.
        // User logs showed 'Unable to resolve host quote-api.jup.ag' across Cloudflare,
        // Google, Quad9, and system DNS — Jupiter is retiring that host before Jan 31 2026.
        // New free tier endpoint (no API key) is lite-api.jup.ag/swap/v1.
        // Paths /quote and /swap stay the same.
        private const val BASE_V6 = "https://lite-api.jup.ag/swap/v1"
        // V5.0.7397 — keyed Metis host (same /quote and /swap paths). The exit
        // v6 quote used only the keyless lite host, which the bot's own mark
        // lookups rate-limit: 5.0.7394 sells died on "Jupiter v6 quote exhausted
        // adaptive fallbacks: Jupiter GET 429" at every rung up to 9999bps.
        private const val KEYED_V6_7397 = "https://api.jup.ag/swap/v1"
        private const val OBSERVATION_YIELD_MS_7397 = 30_000L
        @Volatile private var last429AtMs7397 = 0L
        private val observationAuth9867 = JupiterObservationAuth9867()
        private const val BASE_URL = "https://api.jup.ag"
        // V5.0.8089 — Jupiter POST 5xx (503 Service Unavailable on /swap and /execute) is a provider outage, not a
        // candidate fault. Three 5xx within the window mark the builder degraded so live buys go venue-first
        // (Raydium / Pump direct) for a short while instead of burning the buy window on a dead builder.
        private const val POST_5XX_WINDOW_MS_8089 = 90_000L
        private const val POST_5XX_DEGRADED_N_8089 = 3
        private const val POST_5XX_DEGRADED_HOLD_MS_8089 = 60_000L
        private val post5xxAt8089 = java.util.concurrent.ConcurrentLinkedDeque<Long>()
        @Volatile private var swapBuildDegradedUntil8089 = 0L
        fun isPost5xx8089(code: Int) = code == 500 || code == 502 || code == 503 || code == 504
        /** True while Jupiter's swap builder has recently answered 5xx; advisory venue ordering only, never a block. */
        fun swapBuildDegraded8089(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs < swapBuildDegradedUntil8089
        internal fun notePost5xx8089(endpoint: String, code: Int, nowMs: Long = System.currentTimeMillis()) {
            post5xxAt8089.addLast(nowMs)
            while (post5xxAt8089.size > 32) post5xxAt8089.pollFirst()
            while ((post5xxAt8089.peekFirst() ?: nowMs) < nowMs - POST_5XX_WINDOW_MS_8089) post5xxAt8089.pollFirst()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_POST_5XX_8089_${endpoint}_$code") } catch (_: Throwable) {}
            if (post5xxAt8089.size >= POST_5XX_DEGRADED_N_8089 && !swapBuildDegraded8089(nowMs)) {
                swapBuildDegradedUntil8089 = nowMs + POST_5XX_DEGRADED_HOLD_MS_8089
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_BUILD_DEGRADED_VENUE_FIRST_8089")
                    com.lifecyclebot.engine.ForensicLogger.lifecycle("JUPITER_BUILD_DEGRADED_VENUE_FIRST_8089", "endpoint=$endpoint code=$code n=${post5xxAt8089.size} holdMs=$POST_5XX_DEGRADED_HOLD_MS_8089")
                } catch (_: Throwable) {}
            }
        }
        /** V5.0.8089 — a Jupiter POST failure that says nothing about the candidate (5xx / timeout / network / host). */
        fun isTransientPostFailure8089(msg: String?): Boolean {
            val m = msg ?: return false
            return com.lifecyclebot.engine.Rx9764.of("Jupiter POST (500|502|503|504|429)").containsMatchIn(m) || m.contains("Jupiter POST timeout") ||
                m.contains("Jupiter POST network error") || m.contains("Cannot resolve Jupiter host") || m.contains("Empty Jupiter POST response") ||
                m.contains("Jupiter POST LOCAL_LOCKOUT")   // V5.0.8169 — our own refusal: pivot venue, the candidate is fine
        }
        // V5.0.9333 — owner, 8 Dec: every buy, partial and sell inside 5 s. A v6 swap build had no deadline of its own: 12 s
        // a call, three tries with 1.5 s and 3 s sleeps, per host (two hosts with a key) — tens of seconds on the send
        // thread. One build now has one budget across its tries and hosts; when it is spent the build fails as the same
        // transient "Jupiter POST timeout" the venue pivot and the sell ladder already handle. /execute is untouched.
        internal const val BUILD_BUDGET_MS_9333 = 3_500L
        internal const val BUILD_ATTEMPT_MS_9333 = 2_000L
        internal const val BUILD_RETRY_GAP_MS_9333 = 250L
        /** Pure: this try's call timeout inside the build's deadline (0 = the budget is spent, do not send). */
        internal fun buildAttemptMs9333(deadlineAtMs: Long, nowMs: Long): Long {
            val left = deadlineAtMs - nowMs
            return if (left < 150L) 0L else minOf(left, BUILD_ATTEMPT_MS_9333)
        }
        private const val ORDER_ENDPOINT = "$BASE_URL/swap/v2/order"
        /** V5.0.9839 (R296): Jupiter made Dynamic Swap the /build default from 21 Dec 2026; this keeps real, provable pools. */
        internal const val DYNAMIC_SWAP_OFF_9836 = "&dynamicSwap=false"
        private const val EXECUTE_ENDPOINT = "$BASE_URL/swap/v2/execute"

        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val READ_TIMEOUT_MS = 20_000L
        private const val WRITE_TIMEOUT_MS = 15_000L
        // V5.0.7528 — observation-only Jupiter is optional evidence inside
        // parallel mark/repair paths. It must fit inside those paths' budget
        // and must never park them behind the serial DoH fallback chain.
        private const val OBS_CONNECT_TIMEOUT_MS_7528 = 1_200L
        private const val OBS_READ_TIMEOUT_MS_7528 = 1_500L
        private const val OBS_CALL_TIMEOUT_MS_7528 = 1_800L

        @Volatile
        private var dnsStatusLogged = false
    }

    init {
        if (!dnsStatusLogged) {
            val keyStatus = if (apiKey.isNotBlank()) "API key configured" else "NO API KEY"
            log("🌐 JupiterApi initialized | DoH enabled | $keyStatus")
            dnsStatusLogged = true
        }
    }

    private val http = SharedHttpClient.builder()
        // V5.0.7528 — execution retains the resilient DoH chain. Observation
        // callers (ParallelMarkFanout/mark repair/price fallback) use OS DNS:
        // DoH's internal CountDownLatch is not reliably interruptible by the
        // outer Future timeout and was captured wedged for ~31s in the held
        // mark/risk path. Observation is optional parallel evidence, so a fast
        // miss is safer than occupying a protective worker.
        // V5.0.9216 — observation asks the cached resolver (was the system resolver on every new connection): a held answer
        //   is returned at once and refreshed behind the call, so a slow getaddrinfo no longer spends the 1.8 s budget
        .dns(if (observationOnly7397) CachedDns9157 else CloudflareDns.INSTANCE)
        .connectTimeout(
            if (observationOnly7397) OBS_CONNECT_TIMEOUT_MS_7528 else CONNECT_TIMEOUT_MS,
            TimeUnit.MILLISECONDS,
        )
        .readTimeout(
            if (observationOnly7397) OBS_READ_TIMEOUT_MS_7528 else READ_TIMEOUT_MS,
            TimeUnit.MILLISECONDS,
        )
        .writeTimeout(
            if (observationOnly7397) OBS_READ_TIMEOUT_MS_7528 else WRITE_TIMEOUT_MS,
            TimeUnit.MILLISECONDS,
        )
        .callTimeout(
            if (observationOnly7397) OBS_CALL_TIMEOUT_MS_7528 else 12_000L,
            TimeUnit.MILLISECONDS,
        )
        .retryOnConnectionFailure(!observationOnly7397)
        .build()

    private val JSON = "application/json".toMediaType()

    // V5.0.8288 — a trade quote is one short read, not a 12 s call: one stalled host must leave time for the other
    // (JupiterQuoteHealth8288). Observation lookups keep their own (shorter) clock on [http].
    private val quoteHttp8288 = if (observationOnly7397) http else http.newBuilder()
        .connectTimeout(JupiterQuoteHealth8288.QUOTE_CONNECT_MS_8288, TimeUnit.MILLISECONDS)
        .readTimeout(JupiterQuoteHealth8288.QUOTE_READ_MS_8288, TimeUnit.MILLISECONDS)
        .callTimeout(JupiterQuoteHealth8288.QUOTE_CALL_MS_8288, TimeUnit.MILLISECONDS)
        .build()

    /**
     * amountRaw:
     * - SOL input => lamports
     * - token input => raw token units (already decimal-scaled)
     */
    fun getQuote(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
    ): SwapQuote = timedQuote8489 { getQuoteUntimed8489(inputMint, outputMint, amountRaw, slippageBps) }

    /** V5.0.8489 — every quote is timed into JupiterLatency (the route choice reads it). */
    private inline fun timedQuote8489(block: () -> SwapQuote): SwapQuote {
        val t0 = System.currentTimeMillis()
        try {
            val q = block()
            // V5.0.8496 — only TRADE quotes time Jupiter for routing; observation quotes (short timeouts, shed under load)
            // are not evidence of how fast a buy or sell quote is answered.
            if (!observationOnly7397) try { JupiterLatency.record(System.currentTimeMillis() - t0, true) } catch (_: Throwable) {}
            return q
        } catch (e: Exception) {
            if (!observationOnly7397) try { JupiterLatency.record(System.currentTimeMillis() - t0, false, e.message) } catch (_: Throwable) {}
            throw e
        }
    }

    // Only the exact live holding can use the executor's unsigned quote when
    // general observations are paused. One GET, no taker or build, no route ladder,
    // and no latency sample attributed to an actual order.
    internal fun observationPaused9499(now: Long): Boolean = observationOnly7397 &&
        (now - last429AtMs7397 in 0L until OBSERVATION_YIELD_MS_7397 ||
            try { com.lifecyclebot.engine.ApiBackoff.isLockedOut("jupiter_quote") } catch (_: Exception) { false })

    internal fun heldEstimate9499(mint: String, raw: Long): SwapQuote {
        require(!observationOnly7397 && raw > 0L && mint.isNotBlank() && mint != SOL_MINT)
        val budget = ExitQuoteBudget7863.begin(budgetMs = ExitQuoteBudget7863.HOP_CAP_MS)
        try {
            val q = getUltraQuote(mint, SOL_MINT, raw)
            // SwapQuote's convenience fields reflect the REQUEST. Check the response itself.
            require(q.raw.optString("inputMint") == mint && q.raw.optString("outputMint") == SOL_MINT &&
                q.raw.optString("inAmount").toLongOrNull() == raw && q.outAmount > 0L) { "Held quote identity mismatch" }
            return q
        } finally { budget.close() }
    }

    private fun getQuoteUntimed8489(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
    ): SwapQuote {
        require(inputMint.isNotBlank()) { "inputMint blank" }
        require(outputMint.isNotBlank()) { "outputMint blank" }
        require(amountRaw > 0L) { "amountRaw must be > 0" }

        // Skip URL building and logging while the observation quota is known to be paused.
        // Keep the GET guard as well for a 429 racing an active lookup.
        yieldObservation9743()
        return withQuoteFallback9743({
            getUltraQuote(
                inputMint = inputMint,
                outputMint = outputMint,
                amountRaw = amountRaw,
            )
        }) { e ->
            log("⚠️ v2 quote failed, falling back to v6: ${e.message}")
            getQuoteV6(
                inputMint = inputMint,
                outputMint = outputMint,
                amountRaw = amountRaw,
                slippageBps = slippageBps,
            )
        }
    }

    /**
     * V5.9.468 — TAKER-BOUND BINDING ORDER for execution.
     *
     * Operator-reported RCA: Jupiter Ultra v2 has a 2-phase design.
     * Phase 1: /order WITHOUT taker = non-binding quote (always succeeds
     *          even when RFQ provider would reject the trade).
     * Phase 2: /order WITH taker = binding order. THIS is where iris /
     *          dflow / okx RFQ providers can refuse to take the other
     *          side (e.g. when the token is in RAPID_CATASTROPHE_STOP
     *          freefall).
     *
     * Old flow: getQuote (no taker) → SUCCESS → buildSwapTx (with taker)
     *           → FAIL → silent kill (forensics frozen at SELL_QUOTE_OK).
     * New flow: getQuoteWithTaker (with taker) → SUCCESS or FAIL surfaces
     *           AT QUOTE TIME → user sees SELL_QUOTE_FAIL with the real
     *           reason. If it succeeds, the binding tx + requestId are
     *           already on the SwapQuote → buildSwapTx short-circuits.
     *
     * Falls back to the legacy v6 quote on RFQ rejection so the slippage
     * escalation loop can still try non-RFQ routes (Metis).
     */
    fun getQuoteWithTaker(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
        taker: String,
    ): SwapQuote = timedQuote8489 { getQuoteWithTakerUntimed8489(inputMint, outputMint, amountRaw, slippageBps, taker) }

    private fun getQuoteWithTakerUntimed8489(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
        taker: String,
    ): SwapQuote {
        require(inputMint.isNotBlank()) { "inputMint blank" }
        require(outputMint.isNotBlank()) { "outputMint blank" }
        require(amountRaw > 0L) { "amountRaw must be > 0" }
        require(taker.isNotBlank()) { "taker blank" }

        // V5.0.9116 — a trade quote (buy or exit) is hedged (QuoteHedge9116): v6 first — the order both already had in the
        //    execution scope (liveBuy and every exit run here inside ExitHttpScope7314) — and the Ultra binding order beside it
        //    once v6 failed or is 800 ms old; the first good answer is used and the whole quote is bounded at 3 s (or the
        //    exit's remaining quote budget, if shorter). It was v6 with its own retry, then Ultra twice, one after another.
        //    Each worker carries this thread's execution scope and exit budget.
        if (!observationOnly7397) {
            val scoped9116 = ExitHttpScope7314.active()
            val started9116 = System.nanoTime()
            val left9116 = ExitQuoteBudget7863.leftMs9116(started9116)
            fun <T> carried9116(f: () -> T): T {
                val budget = left9116?.let { ExitQuoteBudget7863.begin(started9116, it.coerceIn(1L, 60_000L)) }
                try {
                    if (budget != null) ExitQuoteBudget7863.remainingMs()
                    return if (scoped9116) ExitHttpScope7314.run { f() } else f() } finally { budget?.close() }
            }
            val won = QuoteHedge9116.race9116(
                // V5.0.9239 — a buy (SOL in, not an exit) asks Jupiter's one-call /swap/v2/build first: route, instructions, lookup
                //    tables and a blockhash in one response, compiled here (no /swap build round trip, no Jupiter swap fee);
                //    any failure falls back to the v6 quote exactly as before
                primary = { carried9116 {
                    if (inputMint == SOL_MINT && left9116 == null && apiKey.isNotBlank()) {
                        QuoteHedge9116.race9116(
                            primary = { carried9116 {
                                try { getBuildV2_9239(inputMint, outputMint, amountRaw, slippageBps, taker) }
                                catch (e: Exception) { build9239Failed(e); throw e }
                            } },
                            secondary = { carried9116 { getQuoteV6(inputMint, outputMint, amountRaw, slippageBps) } },
                            hedgeAfterMs = 0L,
                            exec = QuoteHedge9116.nestedPool9676,
                        ).value
                    } else getQuoteV6(inputMint = inputMint, outputMint = outputMint, amountRaw = amountRaw, slippageBps = slippageBps)
                } },
                secondary = { carried9116 {
                    if (inputMint == SOL_MINT && left9116 == null && System.nanoTime() < ultraBuyRetryAfterNs)
                        throw IllegalStateException("Ultra buy quote cooling down after HTTP 429")
                    getUltraOrder(inputMint = inputMint, outputMint = outputMint, amountRaw = amountRaw, taker = taker)
                } },
                // V5.0.9127 — an exit's quote keeps its whole remaining exit budget (ExitQuoteBudget7863, 6 s per ladder) as it
                //    had before 9116; the 3 s cap cut off a slow-but-good quote in the moments a coin is dumping (17:08 report:
                //    good quotes up to 3.3 s) and the sell fell to a slower route. A buy keeps the 3 s bound.
                deadlineMs = left9116 ?: QuoteHedge9116.DEADLINE_MS_9116,
            )
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc((if (left9116 != null) "EXIT" else "BUY") +
                    (if (won.secondary) "_QUOTE_HEDGE_ULTRA_WON_9116" else "_QUOTE_HEDGE_V6_WON_9116"))
            } catch (_: Throwable) {}
            return won.value
        }

        // V5.0.7314 — EXITS GO v6 + HELIUS SENDER FIRST. A v6 swap is built by
        // our own builder with the CU price + Helius tip envelope, so the sell
        // is broadcast Helius Sender first (then Jito / RPC). Ultra orders are
        // landed by Jupiter's /execute and never reach Sender — and, per the
        // note below, RFQ makers usually decline dumping meme inventory, so
        // Ultra-first cost two failed round trips before v6 on every stop.
        // Ultra remains the fallback if v6 has no route.
        if (ExitHttpScope7314.active()) {
            try {
                val exitV6 = getQuoteV6(
                    inputMint = inputMint,
                    outputMint = outputMint,
                    amountRaw = amountRaw,
                    slippageBps = slippageBps,
                )
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_QUOTE_V6_SENDER_FIRST_7314") } catch (_: Throwable) {}
                return exitV6
            } catch (e: Exception) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_QUOTE_V6_MISS_ULTRA_FALLBACK_7314") } catch (_: Throwable) {}
                log("⚠️ Exit v6 quote failed (${e.message?.take(80)}) — trying Ultra binding order")
            }
        }

        // V5.9.481 — try Ultra binding order TWICE before falling back to v6.
        // RFQ providers (iris/dflow/okx) are bursty under load; a one-shot
        // failure is often network-side. Double-tap Ultra so we don't dump
        // every sell to the slippage-vulnerable Metis path.
        var lastUltraEx: Exception? = null
        for (attempt in 1..2) {
            try {
                return getUltraOrder(
                    inputMint = inputMint,
                    outputMint = outputMint,
                    amountRaw = amountRaw,
                    taker = taker,
                )
            } catch (e: Exception) {
                lastUltraEx = e
                if (attempt == 1) {
                    log("⚠️ Ultra binding order attempt 1 failed (${e.message?.take(80)}) — retrying once before v6 fallback…")
                    Thread.sleep(250)
                }
            }
        }

        // Both Ultra attempts failed — RFQ providers truly declined. Surface
        // this in callers' forensics by tagging the returned v6 quote so the
        // sell ladder logs 'router=metis (Ultra rejected)' instead of just
        // 'router=metis'. This answers the operator question 'is it not
        // trying to sell via Ultra?': yes, but Ultra's market makers refuse
        // to take dumping-meme inventory, so we land on Metis v6 every
        // time on volatile sells.
        log("⚠️ Ultra REJECTED both attempts (${lastUltraEx?.message?.take(80)}) — falling back to Metis v6 (no RFQ MM willing to take side)")
        val v6Quote = getQuoteV6(
            inputMint = inputMint,
            outputMint = outputMint,
            amountRaw = amountRaw,
            slippageBps = slippageBps,
        )
        return v6Quote.copy(
            ultraRejectedReason = lastUltraEx?.message?.take(120) ?: "RFQ MM declined",
        )
    }

    /**
     * Quote only, no taker. Good for estimation.
     */
    private fun getUltraQuote(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
    ): SwapQuote {
        val startMs = System.currentTimeMillis()

        val url = buildString {
            append(ORDER_ENDPOINT)
            append("?inputMint=").append(inputMint)
            append("&outputMint=").append(outputMint)
            append("&amount=").append(amountRaw)
            append(com.lifecyclebot.engine.RouteVenues9767.query(inputMint, outputMint))
        }

        log("🚀 V2 QUOTE: ${shortMint(inputMint)} -> ${shortMint(outputMint)} | amountRaw=$amountRaw")

        val body = getOrThrow(url)
        val elapsed = System.currentTimeMillis() - startMs
        val json = JSONObject(body)

        if (json.has("error")) {
            val error = json.optString("error", "unknown")
            throw RuntimeException("Jupiter v2 quote error: $error")
        }

        val outAmount = parseLongSafely(
            json.opt("outAmount") ?: json.opt("outputAmount")
        )

        if (outAmount <= 0L) {
            throw RuntimeException("Jupiter v2 quote returned outAmount=0")
        }

        val priceImpactPct = JupiterImpact8730.pctPoints8730(json)   // V5.0.8730 — percentage points, one reader

        val router = json.optString("router", "unknown")
        val isRfqRoute = isRfqRouter(router)

        log(
            "✅ V2 QUOTE OK: out=$outAmount impact=${fmt2(priceImpactPct)}% " +
                "router=$router rfq=$isRfqRoute (${elapsed}ms)"
        )

        com.lifecyclebot.engine.Costs8369.noteJupiterQuote8391(inputMint, outputMint, json, v2 = true)
        return SwapQuote(
            raw = json,
            outAmount = outAmount,
            priceImpactPct = priceImpactPct,
            requestId = "",
            swapTransaction = "",
            isUltra = true,
            inputMint = inputMint,
            outputMint = outputMint,
            inAmount = amountRaw,
            router = router,
            isRfqRoute = isRfqRoute,
        )
    }

    /**
     * Build a taker-bound order and return tx + requestId.
     * This is what should be used for actual execution.
     */
    private fun getUltraOrder(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        taker: String,
    ): SwapQuote {
        require(taker.isNotBlank()) { "taker blank" }
        require(amountRaw > 0L) { "amountRaw must be > 0" }

        val startMs = System.currentTimeMillis()

        val url = buildString {
            append(ORDER_ENDPOINT)
            append("?inputMint=").append(inputMint)
            append("&outputMint=").append(outputMint)
            append("&amount=").append(amountRaw)
            append("&taker=").append(taker)
            append(com.lifecyclebot.engine.RouteVenues9767.query(inputMint, outputMint))   // V5.0.9767
        }

        log(
            "🚀 V2 ORDER: ${shortMint(inputMint)} -> ${shortMint(outputMint)} " +
                "| amountRaw=$amountRaw | taker=${taker.take(8)}..."
        )

        val body = getOrThrow(url)
        val elapsed = System.currentTimeMillis() - startMs
        val json = JSONObject(body)

        if (json.has("error")) {
            val error = json.optString("error", "unknown")
            throw RuntimeException("Jupiter v2 order error: $error")
        }

        val outAmount = parseLongSafely(
            json.opt("outAmount") ?: json.opt("outputAmount")
        )
        if (outAmount <= 0L) {
            throw RuntimeException("Jupiter v2 order returned outAmount=0")
        }

        val requestId = json.optString("requestId", "")
        val swapTx = json.optString("transaction", "")
        val priceImpactPct = JupiterImpact8730.pctPoints8730(json)   // V5.0.8730 — percentage points, one reader
        val router = json.optString("router", "unknown")
        val isRfqRoute = isRfqRouter(router)

        if (requestId.isBlank()) {
            throw RuntimeException("Jupiter v2 order returned empty requestId")
        }
        if (swapTx.isBlank()) {
            throw RuntimeException("Jupiter v2 order returned empty transaction")
        }

        log(
            "✅ V2 ORDER OK: out=$outAmount reqId=${requestId.take(12)}... " +
                "txLen=${swapTx.length} router=$router rfq=$isRfqRoute (${elapsed}ms)"
        )

        com.lifecyclebot.engine.Costs8369.noteJupiterQuote8391(inputMint, outputMint, json, v2 = true)
        return SwapQuote(
            raw = json,
            outAmount = outAmount,
            priceImpactPct = priceImpactPct,
            requestId = requestId,
            swapTransaction = swapTx,
            isUltra = true,
            inputMint = inputMint,
            outputMint = outputMint,
            inAmount = amountRaw,
            router = router,
            isRfqRoute = isRfqRoute,
        )
    }

    /**
     * Legacy v6 fallback.
     */
    /** Pure (V5.0.8062): a buy's widest slippage — its own tolerance, never above 500 bps (5%). */
    private fun buyMaxSlippageBps8062(requestedBps: Int): Int = requestedBps.coerceIn(50, 500)

    private fun getQuoteV6(
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
    ): SwapQuote {
        val startMs = System.currentTimeMillis()

        val quotePath = buildString {
            append("/quote?inputMint=").append(inputMint)
            append("&outputMint=").append(outputMint)
            append("&amount=").append(amountRaw)
            append(com.lifecyclebot.engine.RouteVenues9767.query(inputMint, outputMint))
        }
        // V5.0.8045 — owner's notifications: "LIVE_BUY_BLOCKED_SIM_UNAVAILABLE: RPC error: base64 encoded
        // solana_transaction::... too large" — a multi-hop route plus our CU-price and sender-tip instructions went past
        // Solana's 1,232-byte limit, so the transaction could never be sent. Routes are capped at
        // [MAX_ROUTE_ACCOUNTS_8045] accounts (Jupiter's maxAccounts), leaving room for the envelope; the direct-route
        // attempt stays last.
        // V5.0.8062 — a BUY (SOL in) never widens past the caller's own tolerance: the 1500 / 2500 bps fallbacks are for
        // exits that must land. 5.0.8059 measured buy-side cost at 5-7.5% on CASHGEN / QUALITY (a quote that fails at
        // 200 bps was re-quoted at 15-25%); paying that to enter eats the whole move. Sells keep the escalation.
        val buy8062 = inputMint == SOL_MINT || FundingQuote.stableEntry(inputMint, outputMint, SOL_MINT)
        val firstBps = if (buy8062) FundingQuote.entryBps(slippageBps) else slippageBps.coerceIn(50, 2500)
        val widen1 = if (buy8062) firstBps else maxOf(slippageBps, 1500).coerceIn(50, 5000)
        val widen2 = if (buy8062) firstBps else maxOf(slippageBps, 2500).coerceIn(50, 8000)
        val attempts = listOf(
            "slippageBps=$firstBps&restrictIntermediateTokens=true&maxAccounts=$MAX_ROUTE_ACCOUNTS_8045",
            "slippageBps=$widen1&restrictIntermediateTokens=false&maxAccounts=$MAX_ROUTE_ACCOUNTS_8045",
            "slippageBps=$widen2&onlyDirectRoutes=true",
        )
        var lastErr: Exception? = null
        var body: String? = null
        var picked = ""
        hosts@ for (base in v6Hosts7397()) {
          for (params in attempts) {
            val url = "$base$quotePath&$params"
            try {
                log("📊 V6 QUOTE: ${shortMint(inputMint)} -> ${shortMint(outputMint)} | amountRaw=$amountRaw params=$params")
                body = getOrThrow(url)
                picked = params
                break@hosts
            } catch (pause: ObservationDeferred9743) {
                throw pause
            } catch (e: Exception) {
                lastErr = e
                val msg = e.message.orEmpty()
                log("⚠️ V6 quote attempt failed params=$params err=${msg.take(100)}")
                // A 429 is the host's quota, not the route: try the next host.
                if (msg.contains(" 429")) continue@hosts
                // V5.0.8079 — a timeout is the host, not the route: wider slippage on the same stalled host cannot
                // help and only spent the exit budget Ultra needed. Stop the v6 ladder and let the caller's next
                // endpoint (Ultra binding order) use the time that is left.
                if (msg.contains("timeout", ignoreCase = true) || msg.contains("budget exhausted", ignoreCase = true)) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_V6_TIMEOUT_YIELDS_NEXT_ENDPOINT_8079") } catch (_: Throwable) {}
                    // V5.0.8288 — the other host first when the exit budget still affords one hop (keyed <-> lite).
                    val left8288 = try { ExitQuoteBudget7863.remainingMs() } catch (_: Throwable) { 0L }
                    if (JupiterQuoteHealth8288.failoverAffordable8288(left8288)) continue@hosts
                    break@hosts
                }
                // V5.0.8288 — DNS / network / 401-403 (key) / 5xx: the host is unusable, not the route — next host.
                if (JupiterQuoteHealth8288.hostFailover8288(msg)) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_V6_HOST_FAILOVER_8288") } catch (_: Throwable) {}
                    continue@hosts
                }
                // 4xx from route constraints is often recoverable by changing route params;
                // keep trying the adaptive ladder. Network/5xx also gets the next attempt.
            }
          }
          // A route refusal is the same on every host; only a rate limit moves on.
          break@hosts
        }
        val elapsed = System.currentTimeMillis() - startMs
        val json = JSONObject(body ?: throw RuntimeException("Jupiter v6 quote exhausted adaptive fallbacks: ${lastErr?.message}"))

        if (json.has("error")) {
            val error = json.optString("error", "unknown")
            throw RuntimeException("Jupiter v6 quote error: $error")
        }

        val outAmount = parseLongSafely(json.opt("outAmount"))
        if (outAmount <= 0L) {
            throw RuntimeException("Jupiter v6 quote returned outAmount=0")
        }

        val priceImpactPct = JupiterImpact8730.pctPoints8730(json)   // V5.0.8730 — was the raw fraction

        log("✅ V6 QUOTE OK: out=$outAmount impact=${fmt2(priceImpactPct)}% params=$picked (${elapsed}ms)")

        com.lifecyclebot.engine.Costs8369.noteJupiterQuote8391(inputMint, outputMint, json, v2 = false)
        return SwapQuote(
            raw = json,
            outAmount = outAmount,
            priceImpactPct = priceImpactPct,
            isUltra = false,
            inputMint = inputMint,
            outputMint = outputMint,
            inAmount = amountRaw,
            router = "metis",
            isRfqRoute = false,
        )
    }

    @Volatile private var ultraBuyRetryAfterNs = 0L

    private fun build9239Failed(e: Exception) {
        val message = e.message.orEmpty()
        val failure = when {
            "429" in message -> "429"
            com.lifecyclebot.engine.Rx9764.of("""GET 5[0-9]{2}""").containsMatchIn(message) -> "5xx"
            e is java.io.InterruptedIOException || message.contains("timeout", true) -> "timeout"
            else -> "buildOrCompile"
        }
        build9239Inc(failure)
        build9239Inc("fellBackToV6")
        log("⚠️ V2 BUILD failed, v6 quote follows: ${e.message?.take(100)}")
    }

    private fun getBuildV2_9239(inputMint: String, outputMint: String, amountRaw: Long, slippageBps: Int, taker: String): SwapQuote {
        val t0 = System.currentTimeMillis()
        build9239Inc("asked")
        val url = "$BASE_URL/swap/v2/build?inputMint=$inputMint&outputMint=$outputMint&amount=$amountRaw&taker=$taker" +
            "&slippageBps=${buyMaxSlippageBps8062(slippageBps).coerceIn(50, 2500)}&mode=fast&maxAccounts=$MAX_ROUTE_ACCOUNTS_8045" +
            "&computeUnitPricePercentile=high" + DYNAMIC_SWAP_OFF_9836 + com.lifecyclebot.engine.RouteVenues9767.query(inputMint, outputMint)
        val json = JSONObject(getOrThrow(url))
        if (json.has("error")) throw RuntimeException("Jupiter v2 build error: ${json.optString("error", "unknown")}")
        val outAmount = parseLongSafely(json.opt("outAmount"))
        if (outAmount <= 0L) throw RuntimeException("Jupiter v2 build returned outAmount=0")
        val hash = blockhash9239(json.optJSONObject("blockhashWithMetadata")) ?: throw RuntimeException("Jupiter v2 build returned no blockhash")
        val tx = PairedBuy9124.compileV0WithLookups9124(taker, buildIxs9239(json), tables9239(json), hash)
        build9239Inc("built")
        log("✅ V2 BUILD OK: out=$outAmount txLen=${tx.length} (${System.currentTimeMillis() - t0}ms)")
        com.lifecyclebot.engine.Costs8369.noteJupiterQuote8391(inputMint, outputMint, json, v2 = false)
        return SwapQuote(raw = json, outAmount = outAmount, priceImpactPct = JupiterImpact8730.pctPoints8730(json),
            swapTransaction = tx, isUltra = false, inputMint = inputMint, outputMint = outputMint, inAmount = amountRaw,
            router = ROUTER_BUILD_9239, isRfqRoute = false)
    }

    /**
     * Always rebuild a fresh taker-bound order for execution.
     * Do NOT trust stale prebuilt transactions for real execution.
     */
    fun buildSwapTx(
        quote: SwapQuote,
        userPublicKey: String,
        dynamicSlippageMaxBps: Int? = null,
        senderTipLamports: Long = 0L,
        senderComputeUnitPriceMicroLamports: Long = 25_000L,
        ordinary8151: Boolean = false,   // V5.0.8151 — discretionary trade: medium CU price capped to its size
    ): SwapTxResult {
        require(userPublicKey.isNotBlank()) { "userPublicKey blank" }
        // V5.0.8426 — this quote is the one the transaction is built from: the fill is measured against it and nothing else.
        try { com.lifecyclebot.engine.RealisedSlip8418.noteExecuted8426(quote.inputMint, quote.outputMint, quote.inAmount, quote.outAmount, quote.priceImpactPct) } catch (_: Throwable) {}

        if (quote.isUltra) {
            // Ultra v2 binding orders already encode their own slippage
            // protection at order-creation time; dynamic slippage is a v6
            // /swap concept and does not apply here.
            return buildUltraTx(quote, userPublicKey)
        }

        // V5.0.9239 — a /build quote already carries its compiled transaction (its own blockhash, CU limit and unit price)
        val built9239 = quote.router == ROUTER_BUILD_9239 && quote.swapTransaction.isNotBlank() && quote.inputMint == SOL_MINT
        if (built9239) build9239Inc("usedForSend")
        val v6 = if (built9239) V6BuildDetails8521(quote.swapTransaction, -1, -1, parseLongSafely(quote.raw.opt("otherAmountThreshold")).takeIf { it > 0L })
        else buildSwapTxV6Detailed(
            quote = quote,
            userPublicKey = userPublicKey,
            dynamicSlippageMaxBps = dynamicSlippageMaxBps,
            senderTipLamports = senderTipLamports,
            senderComputeUnitPriceMicroLamports = senderComputeUnitPriceMicroLamports,
            ordinary8151 = ordinary8151,
        )
        val senderEnvelope = if (senderTipLamports >= HeliusSenderEnvelope7250.MIN_SWQOS_TIP_LAMPORTS) {
            try {
                HeliusSenderEnvelope7250.build(v6.first, userPublicKey, senderTipLamports).also {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_SENDER_ENVELOPE_PROVED_7250")
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "HELIUS_SENDER_ENVELOPE_PROVED_7250",
                            "tipLamports=${it.tipLamports} tipAccount=${it.tipAccount.take(10)} " +
                                "cuPrice=${it.hasComputeUnitPrice} wireBytes=${it.wireBytes}",
                        )
                    } catch (_: Throwable) {}
                }
            } catch (t: Throwable) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_SENDER_ENVELOPE_REFUSED_7250")
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "HELIUS_SENDER_ENVELOPE_REFUSED_7250",
                        "reason=${t.message?.replace(' ', '_')?.take(100)} action=normal_jupiter_jito_rpc_fallback",
                    )
                } catch (_: Throwable) {}
                null
            }
        } else null
        return SwapTxResult(
            txBase64 = senderEnvelope?.txBase64 ?: v6.first,
            requestId = "",
            router = if (built9239) ROUTER_BUILD_9239 else "metis",
            isRfqRoute = false,
            dynSlipPickedBps = v6.second,
            dynSlipIncurredBps = v6.third,
            senderCompatible = senderEnvelope?.hasComputeUnitPrice == true,
            senderTipLamports = senderEnvelope?.tipLamports ?: 0L,
            executionQuote8521 = quote,
            dynSlipOtherAmountRaw8521 = v6.otherAmountRaw,
        )
    }

    private fun buildUltraTx(quote: SwapQuote, userPublicKey: String): SwapTxResult {
        // V5.9.468 — SHORT-CIRCUIT: if the quote is already a binding
        // taker-bound order (requestId + swapTransaction populated by
        // getQuoteWithTaker / getUltraOrder), use it directly. Avoids
        // a second /order roundtrip that previously failed silently
        // when the RFQ provider rejected the trade post-quote.
        if (quote.requestId.isNotBlank() && quote.swapTransaction.isNotBlank()) {
            log("✅ V2 BUILD (cached binding order): reqId=${quote.requestId.take(12)}... " +
                "txLen=${quote.swapTransaction.length} router=${quote.router} rfq=${quote.isRfqRoute}")
            return SwapTxResult(
                txBase64 = quote.swapTransaction,
                requestId = quote.requestId,
                router = quote.router,
                isRfqRoute = quote.isRfqRoute,
                executionQuote8521 = quote,
            )
        }

        val inputMint = quote.inputMint.ifBlank {
            quote.raw.optString("inputMint", "")
        }
        val outputMint = quote.outputMint.ifBlank {
            quote.raw.optString("outputMint", "")
        }
        val amountRaw = when {
            quote.inAmount > 0L -> quote.inAmount
            else -> parseLongSafely(
                quote.raw.opt("amount") ?: quote.raw.opt("inAmount")
            )
        }

        if (inputMint.isBlank() || outputMint.isBlank() || amountRaw <= 0L) {
            throw RuntimeException(
                "Jupiter buildUltraTx missing params: " +
                    "inputMint=$inputMint outputMint=$outputMint amountRaw=$amountRaw"
            )
        }

        val freshOrder = getUltraOrder(
            inputMint = inputMint,
            outputMint = outputMint,
            amountRaw = amountRaw,
            taker = userPublicKey,
        )
        try { com.lifecyclebot.engine.RealisedSlip8418.noteExecuted8426(freshOrder.inputMint, freshOrder.outputMint,
            freshOrder.inAmount, freshOrder.outAmount, freshOrder.priceImpactPct) } catch (_: Throwable) {}

        return SwapTxResult(
            txBase64 = freshOrder.swapTransaction,
            requestId = freshOrder.requestId,
            router = freshOrder.router,
            isRfqRoute = freshOrder.isRfqRoute,
            executionQuote8521 = freshOrder,
        )
    }

    private fun buildSwapTxV6(
        quote: SwapQuote,
        userPublicKey: String,
        dynamicSlippageMaxBps: Int? = null,
    ): String = buildSwapTxV6Detailed(quote, userPublicKey, dynamicSlippageMaxBps).first

    /** V5.0.8151 — the SOL side of a quote in lamports (input on a buy, output on a sell); 0 when neither side is SOL. */
    private fun solSideLamports8151(quote: SwapQuote): Long {
        val input = quote.inputMint.ifBlank { quote.raw.optString("inputMint", "") }
        val output = quote.outputMint.ifBlank { quote.raw.optString("outputMint", "") }
        return when {
            input == SOL_MINT -> quote.inAmount.coerceAtLeast(0L)
            output == SOL_MINT -> quote.outAmount.coerceAtLeast(0L)
            else -> 0L
        }
    }

    private data class V6BuildDetails8521(val first: String, val second: Int, val third: Int, val otherAmountRaw: Long?)

    /**
     * V5.9.482 — same as buildSwapTxV6 but returns txBase64, dynSlipPickedBps, dynSlipIncurredBps.
     * Jupiter's response includes a `dynamicSlippageReport` JSON when dynamicSlippage was requested;
     * we extract `slippageBps` (picked) + `simulatedIncurredSlippageBps` for forensics. Returns -1 / -1
     * when dynamicSlippage was not requested or the report is missing.
     */
    private fun buildSwapTxV6Detailed(
        quote: SwapQuote,
        userPublicKey: String,
        dynamicSlippageMaxBps: Int? = null,
        senderTipLamports: Long = 0L,
        senderComputeUnitPriceMicroLamports: Long = 25_000L,
        ordinary8151: Boolean = false,
    ): V6BuildDetails8521 {
        val startMs = System.currentTimeMillis()

        val payload = JSONObject().apply {
            put("quoteResponse", quote.raw)
            put("userPublicKey", userPublicKey)
            put("wrapAndUnwrapSol", true)
            put("dynamicComputeUnitLimit", true)
            if (senderTipLamports >= HeliusSenderEnvelope7250.MIN_SWQOS_TIP_LAMPORTS) {
                // Sender needs BOTH a CU price and a Helius tip. Jupiter /swap
                // can encode one prioritization mode, so it builds the CU price;
                // HeliusSenderEnvelope7250 appends the tip locally before signing.
                // V5.0.8009 — the network's current High estimate when it is above the caller's price.
                put("computeUnitPriceMicroLamports", if (ordinary8151) PriorityFee8009.ordinaryJupiterMicroLamports8151(solSideLamports8151(quote))
                    else if (quote.outputMint.ifBlank { quote.raw.optString("outputMint", "") } == SOL_MINT)   // V5.0.9839 (R297) — an urgent sale
                        PriorityFee8009.sellJupiterMicro9837(quote.inputMint.ifBlank { quote.raw.optString("inputMint", "") }, senderComputeUnitPriceMicroLamports.coerceAtLeast(1L))
                    else PriorityFee8009.jupiterMicroLamports(senderComputeUnitPriceMicroLamports.coerceAtLeast(1L)))
            } else {
                put("prioritizationFeeLamports", "auto")
            }

            // V5.9.490 — DROP dynamicSlippage on aggressive escalations.
            //
            // Operator forensics (V5.9.487 build): attempts 1-2 honoured the
            // minBps floor (picked=200bps, picked=400bps), but starting at
            // attempt 3 Jupiter's Metis simulator silently CAPPED picked at
            // 500bps regardless of our minBps=600/1000/2000. The on-chain
            // tx then reverted 0x1788 because the pool moved >5% between
            // simulation and landing.
            //
            // Root cause: Jupiter's dynamicSlippage simulator has an internal
            // hardcap (~500bps) on Metis-routed memecoin sells. minBps is
            // accepted but ignored when the simulator decides the pool 'looks
            // healthy enough' for tighter slip. There's no way to override
            // this from the public API.
            //
            // FIX: when the operator's escalation ladder reaches ≥600bps,
            // STOP using dynamicSlippage entirely. Pass slippageBps as a
            // top-level field so Jupiter computes minOutAmount = quote.outAmount
            // × (1 - slippageBps/10000) and enforces it LITERALLY on-chain
            // — no simulator, no override. This is exactly what the operator
            // intended when they widened the ladder to 600/1000/2000bps.
            //
            // Below 600bps we keep dynamicSlippage on (it's safer for
            // healthy pairs), so attempts 1-2 still benefit from Jupiter's
            // pool-aware simulation.
            val quoteSlipBps = quote.raw.optInt("slippageBps", 50)
            val useStaticSlip = quoteSlipBps >= 600 ||
                FundingQuote.stableEntry(quote.inputMint, quote.outputMint, SOL_MINT)
            if (useStaticSlip) {
                // No dynamicSlippage — Jupiter falls back to honouring the
                // quote's own slippageBps literally (minOutAmount in the
                // swap is computed from quote.outAmount × (1 - quoteSlipBps/10000)).
                // The on-chain instruction enforces that bound directly.
            } else if (dynamicSlippageMaxBps != null && dynamicSlippageMaxBps > 0) {
                val effectiveMin = quoteSlipBps.coerceAtLeast(50)
                val effectiveMax = dynamicSlippageMaxBps.coerceAtMost(9999)
                    .coerceAtLeast(effectiveMin)  // never collapse the band
                val ds = JSONObject().apply {
                    put("minBps", effectiveMin)
                    put("maxBps", effectiveMax)
                }
                put("dynamicSlippage", ds)
            }
        }

        log("🔧 V6 BUILD TX for ${userPublicKey.take(8)}... senderTip=$senderTipLamports cuPrice=$senderComputeUnitPriceMicroLamports " +
            (if (quote.raw.optInt("slippageBps", 0) >= 600)
                "[STATIC slip=${quote.raw.optInt("slippageBps", 0)}bps  V5.9.490]"
             else if (dynamicSlippageMaxBps != null)
                "[dynamicSlippage maxBps=$dynamicSlippageMaxBps minBps=${quote.raw.optInt("slippageBps", 50).coerceAtLeast(50)}]"
             else ""))
        var swapErr7397: Exception? = null
        var body: String? = null
        val buildDeadline9333 = System.currentTimeMillis() + BUILD_BUDGET_MS_9333
        for (base in v6Hosts7397()) {
            try { body = postOrThrow("$base/swap", payload.toString(), buildDeadline9333); break } catch (e: Exception) { swapErr7397 = e }
        }
        if (body == null) throw swapErr7397 ?: RuntimeException("Jupiter v6 swap build failed")
        val elapsed = System.currentTimeMillis() - startMs
        val json = JSONObject(body)

        if (json.has("error")) {
            val error = json.optString("error", "unknown")
            throw RuntimeException("Jupiter v6 buildSwapTx error: $error")
        }

        val swapTx = json.optString("swapTransaction", "")
        if (swapTx.isBlank()) {
            throw RuntimeException("Jupiter v6 returned empty swapTransaction")
        }

        val dsReport = json.optJSONObject("dynamicSlippageReport")
        val picked = dsReport?.optInt("slippageBps", -1) ?: -1
        val incurred = dsReport?.optInt("simulatedIncurredSlippageBps", -1) ?: -1
        val otherAmount8521 = dsReport?.opt("otherAmount")?.toString()?.toLongOrNull()
        val dsLog = if (dsReport != null) " | dyn-slip picked=${picked}bps incurred=${incurred}bps" else ""
        log("✅ V6 BUILD TX OK: txLen=${swapTx.length} (${elapsed}ms)$dsLog")
        return V6BuildDetails8521(swapTx, picked, incurred, otherAmount8521)
    }

    /**
     * Execute signed v2 transaction through Jupiter.
     */
    fun executeUltra(signedTxB64: String, requestId: String): String {
        require(signedTxB64.isNotBlank()) { "signedTxB64 blank" }
        require(requestId.isNotBlank()) { "requestId blank" }

        val startMs = System.currentTimeMillis()
        log("🚀 V2 EXECUTE: reqId=${requestId.take(12)}...")

        val payload = JSONObject().apply {
            put("signedTransaction", signedTxB64)
            put("requestId", requestId)
        }

        val body = postOrThrow(EXECUTE_ENDPOINT, payload.toString())
        val elapsed = System.currentTimeMillis() - startMs
        val json = JSONObject(body)

        if (json.has("error")) {
            val error = json.optString("error", "unknown")
            throw RuntimeException("Jupiter v2 execute error: $error")
        }

        val signature = json.optString("signature", json.optString("txid", ""))
        val status = json.optString("status", "unknown")
        val code = json.optInt("code", 0)

        val inputAmountResult = parseLongSafely(json.opt("inputAmountResult"))
        val outputAmountResult = parseLongSafely(json.opt("outputAmountResult"))

        if (status.equals("Failed", ignoreCase = true) || code < 0) {
            val errorMsg = when (code) {
                -1 -> "Missing cached order / requestId expired"
                -2 -> "Invalid signed transaction"
                -3 -> "Invalid message bytes"
                -4 -> "Missing requestId"
                -5 -> "Missing signed transaction"
                -1000 -> "Failed to land on network"
                -1001 -> "Unknown execute failure"
                -1002 -> "Invalid transaction"
                -1005 -> "Transaction expired"
                -1006 -> "Transaction timed out"
                else -> "Execute failed (status=$status code=$code)"
            }
            throw RuntimeException(
                "Jupiter v2 execute failed: $errorMsg | sig=${signature.take(24)}"
            )
        }

        if (signature.isBlank()) {
            throw RuntimeException("Jupiter v2 execute returned empty signature")
        }

        if (status.equals("Success", ignoreCase = true) && code == 0) {
            log(
                "✅ V2 EXECUTE OK: sig=${signature.take(20)}... " +
                    "in=$inputAmountResult out=$outputAmountResult (${elapsed}ms)"
            )
        } else {
            log(
                "⚠️ V2 EXECUTE uncertain: sig=${signature.take(20)}... " +
                    "status=$status code=$code (${elapsed}ms)"
            )
        }

        return signature
    }

    /**
     * V5.9.1525 — preflight must NOT die on a single throttled RPC.
     * The screenshot failure "LIVE_BUY_BLOCKED_SIM_UNAVAILABLE: RPC error:
     * max usage reached" was the simulation hitting a rate-limited endpoint.
     * We now try the caller's RPC first, then the PAID Helius RPC as a second
     * attempt whenever the first returns an RPC/usage error (not a real
     * simulation failure — those are returned immediately as before).
     */
    fun simulateSwap(swapTxB64: String, rpcUrl: String): String? {
        // V5.9.1534 — REGRESSION FIX (live buys all blocked by SIM_UNAVAILABLE).
        // V5.9.1524/1525 forced preflight onto the paid Helius RPC and, when the
        // caller RPC was ALREADY Helius, the retry short-circuited (`return first`)
        // — so a single Helius hiccup (max-usage / 429 / transient RPC error) hard-
        // blocked EVERY live buy (EXEC_LIVE_ATTEMPT=0). Restore the working
        // multi-RPC failover: walk caller → paid Helius → public RPCs on TRANSIENT
        // errors only. A GENUINE simulation reject (bad accounts, insufficient
        // funds, slippage, custom program error) is returned immediately and still
        // blocks the broadcast — the no-preflight-skip safety (V5.9.753) is intact.
        val paidRpc = com.lifecyclebot.engine.RuntimeProviderAuthority6685.configuredHeliusRpc()
        // V5.0.6685 — caller first, encrypted configured Helius second, then
        // keyless public RPCs. Blank credential URLs never enter the ladder.
        val ladder = com.lifecyclebot.engine.RuntimeProviderAuthority6685
            .rpcCandidates(rpcUrl)
            .let { candidates ->
                if (paidRpc.isBlank()) candidates
                else LinkedHashSet<String>().apply {
                    if (rpcUrl.isNotBlank()) add(rpcUrl)
                    add(paidRpc)
                    candidates.forEach(::add)
                }.toList()
            }

        fun isTransient(err: String): Boolean =
            err.startsWith("RPC error:") && (
                err.contains("max usage", true) || err.contains("rate", true) ||
                err.contains("429", true) || err.contains("empty response", true) ||
                err.contains("timeout", true) || err.contains("limit", true) ||
                err.contains("unavailable", true) || err.contains("503", true) ||
                err.contains("502", true) || err.contains("500", true) ||
                err.contains("blockhash", true) || err.contains("Method not found", true) ||
                err.contains("failed to", true) || err.contains("connection", true))

        // V5.0.9757 — the next RPC is asked SIM_HEDGE_MS_9757 after the one before when that one has not answered, not after it has
        // timed out: a first live build is always simulated, and a hung RPC held it for seconds with the price moving. The first
        // pass or genuine reject still decides; an RPC that does not answer still proves nothing.
        var lastErr: String? = null
        val answers = java.util.concurrent.LinkedBlockingQueue<Pair<String, String?>>()
        val deadline = System.currentTimeMillis() + SIM_BUDGET_MS_9757
        var next = 0
        var open = 0
        while (System.currentTimeMillis() < deadline && (next < ladder.size || open > 0)) {
            if (next < ladder.size) {
                val rpc = ladder[next++]
                try { simPool9757.execute { answers.offer(rpc to simulateSwapOnce(swapTxB64, rpc)) }; open++ }
                catch (_: java.util.concurrent.RejectedExecutionException) { if (open == 0) { answers.offer(rpc to simulateSwapOnce(swapTxB64, rpc)); open++ } }
            }
            val wait = if (next < ladder.size) SIM_HEDGE_MS_9757 else deadline - System.currentTimeMillis()
            val (rpc, res) = answers.poll(wait.coerceAtLeast(0L), TimeUnit.MILLISECONDS) ?: continue
            open--
            if (res == null) return null            // sim OK — preflight passed
            lastErr = res
            if (!isTransient(res)) return res       // genuine reject → block (safety)
            log("🔁 SIMULATE transient on ${rpc.take(32)} (${res.take(40)}) → next RPC $next/${ladder.size}")
        }
        if (lastErr == null) lastErr = "RPC error: simulate timeout: unavailable"
        // Every RPC in the ladder returned a TRANSIENT error. We still must not skip
        // preflight, so we report unavailable — but this is now only reached after a
        // full multi-RPC failover, not on a single Helius blip.
        return lastErr
    }

    private fun simulateSwapOnce(swapTxB64: String, rpcUrl: String): String? {
        val startMs = System.currentTimeMillis()
        log("🧪 SIMULATE via ${rpcUrl.take(36)}...")

        return try {
            val payload = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "simulateTransaction")
                .put(
                    "params",
                    JSONArray()
                        .put(swapTxB64)
                        .put(
                            JSONObject()
                                .put("encoding", "base64")
                                .put("commitment", "confirmed")
                                .put("sigVerify", false)
                        )
                )
                .toString()

            val req = Request.Builder()
                .url(rpcUrl)
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(JSON))
                .build()

            com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "helius_rpc").use { resp ->
                val body = resp.body?.string()
                val elapsed = System.currentTimeMillis() - startMs

                if (body.isNullOrBlank()) {
                    log("⚠️ SIMULATE empty response (${elapsed}ms)")
                    return "RPC error: empty response"
                }

                val json = JSONObject(body)

                if (json.has("error")) {
                    val rpcError = json.optJSONObject("error")?.optString("message", "unknown")
                        ?: json.optString("error", "unknown")
                    log("❌ SIMULATE RPC ERROR: $rpcError (${elapsed}ms)")
                    return "RPC error: $rpcError"
                }

                val err = json.optJSONObject("result")
                    ?.optJSONObject("value")
                    ?.opt("err")

                if (err != null && err.toString() != "null") {
                    val logs = json.optJSONObject("result")
                        ?.optJSONObject("value")
                        ?.optJSONArray("logs")

                    val lastLog = (0 until (logs?.length() ?: 0))
                        .mapNotNull { logs?.optString(it) }
                        .lastOrNull {
                            it.contains("Error", ignoreCase = true) ||
                                it.contains("failed", ignoreCase = true) ||
                                it.contains("insufficient", ignoreCase = true)
                        }

                    val msg = "Simulate failed: $err${if (lastLog != null) " | $lastLog" else ""}"
                    log("❌ $msg (${elapsed}ms)")
                    return msg
                }

                log("✅ SIMULATE PASSED (${elapsed}ms)")
                null
            }
        } catch (e: Exception) {
            log("⚠️ SIMULATE exception: ${e.javaClass.simpleName} - ${e.message?.take(80)}")
            // superseded by V5.0.9235 — was null (a timeout or a dropped connection read as "simulation passed"): the simulator did
            //    not answer, so the ladder moves on and, with no answer anywhere, the unproven build it guards is not sent
            "RPC error: simulate exception ${e.javaClass.simpleName} (timeout / connection: unavailable)"
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // HTTP HELPERS
    // ─────────────────────────────────────────────────────────────────────────────

    /** V5.0.7397 — keyed host first when a key is configured, keyless lite as fallback. */
    /**
     * V5.0.9124 — PairedBuy9124: a v6 (Metis) quote of [amountRaw] [inputMint] -> [outputMint] and Jupiter's swap as separate
     * INSTRUCTIONS (`/swap-instructions`: computeBudget, setup, swap, cleanup, address lookup tables), so the swap can share
     * one transaction with the pump curve buy it pays for. Wrapped SOL in and out is handled by Jupiter's own setup / cleanup.
     */
    internal fun quoteAndInstructions9124(inputMint: String, outputMint: String, amountRaw: Long, slippageBps: Int, userPublicKey: String): Pair<SwapQuote, JSONObject> {
        val quote = getQuoteV6(inputMint = inputMint, outputMint = outputMint, amountRaw = amountRaw, slippageBps = slippageBps)
        val payload = JSONObject().put("quoteResponse", quote.raw).put("userPublicKey", userPublicKey).put("wrapAndUnwrapSol", true)
            .put("dynamicComputeUnitLimit", false)
        var err: Exception? = null
        val buildDeadline9333 = System.currentTimeMillis() + BUILD_BUDGET_MS_9333
        for (base in v6Hosts7397()) {
            try { return quote to JSONObject(postOrThrow("$base/swap-instructions", payload.toString(), buildDeadline9333)) } catch (e: Exception) { err = e }
        }
        throw err ?: RuntimeException("Jupiter swap-instructions failed")
    }

    private fun v6Hosts7397(): List<String> =
        if (apiKey.isNotBlank()) listOf(KEYED_V6_7397, BASE_V6) else listOf(BASE_V6)

    private fun yieldObservation9743() {
        if (observationOnly7397 && !ExitHttpScope7314.active() &&
            System.currentTimeMillis() - last429AtMs7397 < OBSERVATION_YIELD_MS_7397
        ) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_OBSERVATION_YIELDED_TO_TRADES_7397") } catch (_: Throwable) {}
            throw ObservationDeferred9743("Jupiter observation quote yielded after 429 (quota reserved for trades)")
        }
    }

    private val observationReads = ObservationReads()

    private fun getOrThrow(url: String): String {
        yieldObservation9743()
        if (!observationOnly7397 || ExitHttpScope7314.active() || ExitQuoteBudget7863.remainingMs() != null ||
            url.contains("taker=") || !url.substringBefore('?').endsWith("/quote")) return getWireReply(url)
        return observationReads.read(url, OBS_CALL_TIMEOUT_MS_7528.toLong()) { getWireReply(url) }
    }

    private fun getWireReply(url: String): String {
        val endpoint = "JUPITER_QUOTE"
        yieldObservation9743()
        // V5.0.3959 — Jupiter quote is core Solana routing and must never be
        // endpoint-disabled. Transient 429/503s are retried/fail this candidate,
        // not cached as a global/silent provider backoff.
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "lifecycle-bot-android/6.0")
            .header("Accept", "application/json")
        // V5.0.8496 — a trade quote is marked so the shared host circuit never sheds it on another caller's backoff.
        if (!observationOnly7397) reqBuilder.header(HostCircuitInterceptor.TRADE_HEADER_8496, "1")

        if (apiKey.isNotBlank() && JupiterQuoteHealth8288.keyedHost8288(url)) {  // V5.0.8288 — never to keyless lite-api
            reqBuilder.header("x-api-key", apiKey)
        }

        val req = reqBuilder.build()

        // V5.0.6053 — API CASCADE FAIL-FAST DOCTRINE.
        // Operator report: 133s cycle stalls due to Birdeye 401 → Jupiter
        // Quote 4xx → Helius 429 cascades. Root cause here: the retry
        // loop ran three attempts with 1.5s+3s sleeps AND a 20s read
        // timeout each — worst case ~65s inside jupiter_quote alone.
        // Cut to two attempts, 300ms sleep, and bail immediately if
        // ApiBackoff has already locked jupiter_quote out. jupiter_send
        // and dexscreener_pair_poll remain fully available for exit price
        // routing while quote is silent.
        val quoteLockedOut: Boolean = try {
            com.lifecyclebot.engine.ApiBackoff.isLockedOut("jupiter_quote")
        } catch (_: Throwable) { false }
        // V5.0.8496 — a TRADE quote is never skipped by the shared backoff (V5.0.3959: Jupiter quote is core routing and must
        // never be endpoint-disabled). 5.0.8492 live: QUOTE_TRY->FAILED n=4 avg=1 ms — buys failed every slippage rung in
        // one millisecond on "GET skipped: backoff lockout" while jupiter_quote transport read 100%, and 7 FDG-approved
        // MOONSHOT tickets ended unopened. The lockout still sheds OBSERVATION quotes (marks / labels); a trade quote goes
        // to the wire and fails only on Jupiter's real answer.
        if (quoteLockedOut && observationOnly7397 && !ExitHttpScope7314.active()) {
            throw ObservationDeferred9743("Jupiter GET skipped: jupiter_quote in backoff lockout")
        }
        if (quoteLockedOut && !observationOnly7397) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_TRADE_QUOTE_THROUGH_LOCKOUT_8496") } catch (_: Throwable) {}
        if (quoteLockedOut && ExitHttpScope7314.active()) ExitHttpScope7314.noteBypass("JUPITER_QUOTE_PRECHECK")

        // Only the unsigned observation route is eligible: never delay or reuse a trade,
        // held exit estimate, binding order, or swap/build response.
        val background9867 = observationOnly7397 && !ExitHttpScope7314.active() &&
            JupiterObservationAuth9867.backgroundUnsigned(true, false, req.url.host, req.url.encodedPath, req.url.queryParameter("taker") != null)
        val wireKey9867 = if (background9867) req.header("x-api-key").orEmpty() else ""
        if (background9867 && observationAuth9867.resting(req.url.host, req.url.encodedPath, wireKey9867, System.nanoTime()))
            throw RuntimeException(JupiterObservationAuth9867.LOCAL_AUTH_REST)

        var lastErr: RuntimeException = RuntimeException("Jupiter GET failed")
        for (attempt in 0..(if (ExitQuoteBudget7863.remainingMs() != null) 0 else 1)) {
            if (attempt > 0) Thread.sleep(JupiterQuoteHealth8288.retrySleepMs8288(attempt, kotlin.random.Random.nextLong(0L, 200L)))  // V5.0.8288 — jitter
            // Another reader may have seen 429 while this reader was between tries.
            if (background9867) yieldObservation9743()
            try {
                val quoteClient7863 = ExitQuoteBudget7863.remainingMs()?.let { remaining ->
                    quoteHttp8288.newBuilder().callTimeout(remaining, TimeUnit.MILLISECONDS).build()
                } ?: quoteHttp8288
                // V5.0.8288 — observation lookups keep their own health row; our own budget / cancel is never the provider's failure.
                val budgetScoped8288 = observationOnly7397 || quoteClient7863 !== quoteHttp8288
                com.lifecyclebot.engine.HealthAwareHttp.execute(
                    quoteClient7863, req, host = if (observationOnly7397) JupiterQuoteHealth8288.OBS_HOST_8288 else "jupiter_quote",
                    isLocalFailure8288 = { e -> JupiterQuoteHealth8288.localFailure8288(e, budgetScoped8288, Thread.currentThread().isInterrupted) },
                ).use { resp ->
                    val code = resp.code
                    val action9867 = JupiterObservationAuth9867.action(background9867, code,
                        background9867 && HostCircuitInterceptor.isSyntheticBlock(resp))
                    // A synthetic refusal is not a real route/credential/price answer.
                    // Changing maxAccounts or slippage cannot reopen a locally blocked host.
                    if (action9867 == JupiterObservationAuth9867.Action.BACKGROUND_HOST_MISS)
                        throw RuntimeException(JupiterObservationAuth9867.LOCAL_HOST_FAILURE)
                    if (background9867) observationAuth9867.observe(req.url.host, req.url.encodedPath, wireKey9867, code, false, System.nanoTime())
                    val body = resp.body?.string()
                    if (code == 429) {
                        last429AtMs7397 = System.currentTimeMillis()
                        if (req.url.encodedPath.endsWith("/order")) ultraBuyRetryAfterNs = System.nanoTime() + 30_000_000_000L
                        // The existing pause is global for ordinary quote observations. Do not
                        // burn another GET here before getQuote's next yield check.
                        if (action9867 == JupiterObservationAuth9867.Action.BACKGROUND_QUOTA_PAUSE)
                            throw ObservationDeferred9743("Jupiter observation quote yielded after 429 (quota reserved for trades)")
                        val msg = "Jupiter GET $code: ${body?.take(300) ?: "no body"}"
                        lastErr = RuntimeException(msg)
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        if (code == 401) throw RuntimeException("Jupiter API 401: API key required")
                        val msg = "Jupiter GET $code: ${body?.take(300) ?: "no body"}"
                        throw RuntimeException(msg)
                    }
                    if (body.isNullOrBlank()) throw RuntimeException("Empty Jupiter GET response")
                    // V5.0.7310 — any successful Jupiter call closes the exit breaker.
                    try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordJupiterAnyOk() } catch (_: Throwable) {}
                    return body
                }
            } catch (e: UnknownHostException) {
                lastErr = RuntimeException("Cannot resolve Jupiter host")
            } catch (e: SocketTimeoutException) {
                throw RuntimeException("Jupiter GET timeout")
            } catch (e: java.io.IOException) {
                throw RuntimeException("Jupiter GET network error: ${e.message}")
            }
        }
        throw lastErr
    }

    private fun postOrThrow(url: String, json: String, buildDeadlineAtMs9333: Long = 0L): String {
        val endpoint = if (url.contains("/execute", true)) "JUPITER_SEND" else "JUPITER_SWAP_BUILD"
        // V5.0.3959 — Jupiter quote is core Solana routing and must never be
        // endpoint-disabled. Transient 429/503s are retried/fail this candidate,
        // not cached as a global/silent provider backoff.
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "lifecycle-bot-android/6.0")
            .header("Accept", "application/json")
            // V5.0.8169 — a swap build / execute is a live trade, not background traffic: our own lockout must never
            // answer it (owner 5.0.8168 log: "Jupiter POST 503: {}" twice per buy was ApiBackoff's synthetic reply).
            .header(HostCircuitInterceptor.EXECUTION_HEADER_8169, "1")
            .post(json.toRequestBody(JSON))

        if (apiKey.isNotBlank() && JupiterQuoteHealth8288.keyedHost8288(url)) {  // V5.0.8288
            reqBuilder.header("x-api-key", apiKey)
        }

        val req = reqBuilder.build()

        var lastErr: RuntimeException = RuntimeException("Jupiter POST failed")
        for (attempt in 0..2) {
            // V5.0.9333 — a build with a deadline: a short gap between tries, each try timed inside what is left
            val client9333 = if (buildDeadlineAtMs9333 > 0L) {
                if (attempt > 0) Thread.sleep(BUILD_RETRY_GAP_MS_9333)
                val ms = buildAttemptMs9333(buildDeadlineAtMs9333, System.currentTimeMillis())
                if (ms <= 0L) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_BUILD_BUDGET_SPENT_9333") } catch (_: Throwable) {}
                    throw RuntimeException("Jupiter POST timeout (build budget ${BUILD_BUDGET_MS_9333}ms)")
                }
                http.newBuilder().callTimeout(ms, TimeUnit.MILLISECONDS).build()
            } else { if (attempt > 0) Thread.sleep(1500L * attempt); http }
            try {
                com.lifecyclebot.engine.HealthAwareHttp.execute(client9333, req, host = endpoint.lowercase(), allowDuringLockout = true).use { resp ->
                    val code = resp.code
                    val body = resp.body?.string()
                    // V5.0.8169 — a local refusal is not Jupiter's reply: never a 5xx for the gauge, never retried here.
                    if (HostCircuitInterceptor.isSyntheticBlock(resp)) {
                        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JUPITER_POST_LOCAL_LOCKOUT_8169") } catch (_: Throwable) {}
                        throw RuntimeException("Jupiter POST LOCAL_LOCKOUT ($code): ${resp.message.take(120)}")
                    }
                    if (code == 429) {
                        val msg = "Jupiter POST $code: ${body?.take(300) ?: "no body"}"
                        lastErr = RuntimeException(msg)
                        return@use
                    }
                    // V5.0.8089 — 5xx is Jupiter's outage: retry this host with backoff, then the next host; the
                    // caller sees a transient failure (isTransientPostFailure8089) and may pivot venue, not abort.
                    if (isPost5xx8089(code)) {
                        notePost5xx8089(endpoint, code)
                        lastErr = RuntimeException("Jupiter POST $code: ${body?.take(300) ?: "no body"}")
                        if (attempt >= 1) throw lastErr   // two tries per host, then the next host / venue pivot
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        if (code == 401) throw RuntimeException("Jupiter API 401: API key required")
                        val msg = "Jupiter POST $code: ${body?.take(300) ?: "no body"}"
                        throw RuntimeException(msg)
                    }
                    if (body.isNullOrBlank()) throw RuntimeException("Empty Jupiter POST response")
                    return body
                }
            } catch (e: UnknownHostException) {
                lastErr = RuntimeException("Cannot resolve Jupiter host")
            } catch (e: SocketTimeoutException) {
                throw RuntimeException("Jupiter POST timeout")
            } catch (e: java.io.IOException) {
                throw RuntimeException("Jupiter POST network error: ${e.message}")
            }
        }
        throw lastErr
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // PARSING HELPERS
    // ─────────────────────────────────────────────────────────────────────────────

    private fun parseLongSafely(value: Any?): Long {
        return when (value) {
            null -> 0L
            is Long -> value
            is Int -> value.toLong()
            is Double -> value.toLong()
            is Float -> value.toLong()
            is Number -> value.toLong()
            is String -> value.toLongOrNull()
                ?: value.toDoubleOrNull()?.toLong()
                ?: 0L
            else -> 0L
        }
    }

    private fun isRfqRouter(router: String): Boolean {
        // Legacy transport flag: retain conservative managed execution for the earlier
        // third-party router set. JupiterZ is the actual RFQ router and MUST never be
        // self-broadcast with its market-maker signature missing. Pool safety separately
        // recognizes only the explicit JupiterZ route as maker inventory (8522).
        return router.lowercase() in setOf("jupiterz", "iris", "dflow", "okx", "hashflow", "rfq")
    }

    private fun shortMint(mint: String): String {
        return if (mint.length <= 8) mint else mint.take(8)
    }

    private fun fmt2(value: Double): String = String.format("%.2f", value)

    private fun log(msg: String) {
        try {
            Log.d(TAG, msg)
        } catch (_: Exception) {
            println("[$TAG] $msg")
        }
    }
}
