package com.lifecyclebot.network

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.ApiHealthMonitor
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.FeatureSourceCounters8285
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6916 §THE_PATTERN_STACK_WAS_STARVED_BY_ONE_DEAD_KEY.
 *
 * OPERATOR QUESTION (5.0.6915):
 *
 *   "does the brain network actually get fed enough information to truly be
 *    predictive in a live state? ... it has the full crypto cheet sheet, a
 *    list of patterns and chart shapes a fuck load of things im certain are
 *    untouched"
 *
 * They are untouched, and this is why. An audit of every OHLCV path in the
 * codebase found exactly one data source behind all of them:
 *
 *   DataOrchestrator.seedCandleHistory   birdeye.getCandles(mint,"1m",120)
 *                                        birdeye.getCandles(mint,"5m",60)
 *                                        birdeye.getCandles(mint,"15m",48)
 *                                        birdeye.getCandles(mint,"4H",120)
 *   HistoricalChartScanner:400           $BIRDEYE_BASE/defi/ohlcv
 *   ChartHistoryFetcher.fetchCandles     BirdeyeApi().getCandles(...) first,
 *                                        then CoinGecko (only for "cg:"
 *                                        prefixed ids) and Yahoo (perps only)
 *                                        — no keyless path for a Solana mint
 *
 * And Birdeye has been dead all session: `birdeye sr=0% 4xx=60`, credential
 * verdict `http=401 BIRDEYE_UNHEALTHY`, plus `BIRDEYE_SEED_SKIPPED_BUDGET=483`
 * throttling the seed even when the key worked.
 *
 * So ts.history / history5m / history15m are empty, and every pattern engine
 * has a minimum bar count it can never reach:
 *
 *   MovementPatternSignal     size < 4  -> no signal
 *   HistoricalChartScanner    size < 5  -> no scan
 *   SmartChartScanner         size < 5  -> no scan (three separate guards)
 *   PatternClassifier / SemanticPatternGraph setups — nothing to classify
 *
 * That is the honest answer to the question: the brain network is NOT fed
 * enough to be predictive, because the chart-shape and pattern layer — the
 * largest single block of intelligence in the app — receives zero bars. It was
 * never disabled and never wrong. It was starved by one expired API key, and
 * ChartHistoryFetcher (which exists to solve exactly this) is called only from
 * a UI screen and never from the trading path.
 *
 * THIS ADDS THE MISSING KEYLESS SOURCE. GeckoTerminal publishes pool OHLCV
 * without a key, on a host this app already uses successfully
 * (`geckoterminal sr=71%` in the same snapshot, and SolanaMarketScanner:3311
 * already reads `/networks/solana/pools`). Endpoint shape:
 *
 *   /api/v2/networks/solana/pools/{pool}/ohlcv/{timeframe}?aggregate=N&limit=M
 *   -> { data: { attributes: { ohlcv_list: [[ts,o,h,l,c,vol], ...] } } }
 *
 * UNVERIFIED FROM THE BUILD HOST, AND HANDLED AS SUCH. This environment's
 * egress policy answers 403 to CONNECT for api.geckoterminal.com, so the
 * response shape could not be probed here. Three consequences, all deliberate:
 *   * Birdeye is still tried FIRST by the caller, so nothing regresses if the
 *     key is ever rotated back in.
 *   * Every request is recorded to ApiHealthMonitor under "geckoterminal", so a
 *     wrong path or shape surfaces as a failing provider in the operator's API
 *     health table instead of silently returning nothing forever.
 *   * The parser accepts the documented nesting AND a bare top-level
 *     `ohlcv_list`, and validates every row, so a shape change degrades to
 *     "no candles" rather than to garbage bars feeding the pattern engines.
 *
 * Garbage bars would be worse than no bars: OpenPnlSanity, the peak tracker
 * and every chart shape read this history. So validation here is strict —
 * a row must have 6 finite numeric fields with positive OHLC and
 * low <= min(o,c) <= max(o,c) <= high, or it is dropped.
 */
object SolanaOhlcvFeed6916 {

    private const val TAG = "SolanaOhlcv6916"
    private const val HOST = "geckoterminal"
    private const val BASE = "https://api.geckoterminal.com/api/v2/networks/solana"

    /** Candle sets are reused across the 5s scan cadence; 90s keeps them fresh
     *  without re-fetching per tick. Pattern shapes do not change in 90s. */
    private const val CACHE_TTL_MS = 90_000L
    private const val MAX_CACHE_KEYS = 1_500
    /** Pool resolution is immutable per mint in practice; cache it for longer. */
    private const val POOL_CACHE_TTL_MS = 30L * 60_000L

    private val http = SharedHttpClient.builder()
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private class Cached(val candles: List<Candle>, val atMs: Long)
    private val cache = ConcurrentHashMap<String, Cached>()
    private class PoolRef(val pool: String, val atMs: Long)
    private val poolCache = ConcurrentHashMap<String, PoolRef>()

    /* ══════ V5.0.6944 — RATE LIMIT. This was missing and it broke the feed. ══
     *
     * Operator snapshot: geckoterminal sr=1% 5xx=1921, fetches=2008 served=18
     * empty=1990. 2008 requests over 560s of uptime is 215/min against
     * GeckoTerminal's free-tier allowance of roughly 30/min — SEVEN TIMES over.
     * The host was shedding essentially everything, so the pattern stack stayed
     * starved exactly as it was before V5.0.6916 tried to feed it.
     *
     * I shipped that build without a limiter because the egress proxy here
     * returns 403 for api.geckoterminal.com, so I could not probe the endpoint
     * and did not think about call volume. Writing the parser defensively while
     * ignoring the request budget was the wrong half to be careful about.
     *
     * MIN_INTERVAL_MS is 2500 => 24/min, under the limit with headroom. Callers
     * that arrive while the gate is closed get null immediately rather than
     * queueing: this is a best-effort enrichment feed on a 5s scan cadence, so
     * a skipped fetch costs one stale cache entry, while a queue would pile up
     * coroutines behind a shared lock on the hot path.
     */
    private const val MIN_INTERVAL_MS = 2_500L
    private val lastCallAtMs = AtomicLong(0L)

    /**
     * Sustained rejection backoff. A 429 or 5xx storm means the host is
     * actively refusing us; continuing to knock makes it worse and buries the
     * real signal in ApiHealthMonitor.
     */
    private const val COOLDOWN_MS = 60_000L
    private val cooldownUntilMs = AtomicLong(0L)
    private val consecutiveRejects = AtomicLong(0L)

    /**
     * Negative cache. 1990 of 2008 results were empty, and without this the
     * same mints are re-requested every scan pass forever — which is most of
     * how the budget got burned. A mint with no GeckoTerminal pool is a stable
     * fact for minutes, not something to rediscover every 5 seconds.
     */
    private const val NEGATIVE_TTL_MS = 10L * 60_000L
    private val negativeCache = ConcurrentHashMap<String, Long>()

    private val rateLimited = AtomicLong(0L)
    private val cooldownSkips = AtomicLong(0L)
    private val negativeHits = AtomicLong(0L)

    /**
     * V5.0.6982 — attempts the local rate gate declined, so nothing reached the
     * provider. Kept separate from [emptyResults] because "we did not ask" and
     * "there is nothing there" are different facts and only one of them is
     * evidence about a mint.
     */
    private val localSkips6982 = AtomicLong(0L)
    private val providerErrors8078 = AtomicLong(0L)  // V5.0.8078 — asked, errored, NOT cached as absence

    /** True when a call may proceed now; also claims the slot. */
    private fun rateGateOpen6944(): Boolean {
        val now = System.currentTimeMillis()
        if (now < cooldownUntilMs.get()) { cooldownSkips.incrementAndGet(); return false }
        val prev = lastCallAtMs.get()
        if (now - prev < geckoIntervalMs8285.get()) { rateLimited.incrementAndGet(); return false }
        return lastCallAtMs.compareAndSet(prev, now)
    }

    // ══════ V5.0.8285 — adaptive GeckoTerminal pacing (free tier ~10-30 calls/min) ══════
    // The slot starts at [MIN_INTERVAL_MS] (24/min). A 429 widens it x1.5 up to [MAX_INTERVAL_MS_8285] (10/min); every
    // [NARROW_AFTER_OK_8285] consecutive 2xx narrow it 250 ms back toward the floor. The 7819 cooldown ladder is unchanged.
    private const val MAX_INTERVAL_MS_8285 = 6_000L
    private const val NARROW_AFTER_OK_8285 = 20L
    private val geckoIntervalMs8285 = AtomicLong(MIN_INTERVAL_MS)
    private val okStreak8285 = AtomicLong(0L)

    /** Pure: the next pacing interval after an answer [code] at [currentMs] with [okStreak] consecutive 2xx before it. */
    internal fun nextIntervalMs8285(currentMs: Long, code: Int, okStreak: Long): Long = when {
        code == 429 -> (currentMs * 3 / 2).coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS_8285)
        code in 200..299 && (okStreak + 1) % NARROW_AFTER_OK_8285 == 0L -> (currentMs - 250L).coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS_8285)
        else -> currentMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS_8285)
    }

    private fun pace8285(code: Int) {
        val streak = if (code in 200..299) okStreak8285.get() else 0L
        geckoIntervalMs8285.set(nextIntervalMs8285(geckoIntervalMs8285.get(), code, streak))
        if (code in 200..299) okStreak8285.incrementAndGet() else okStreak8285.set(0L)
        try { com.lifecyclebot.engine.ProviderLanes8285.noteResult8285(com.lifecyclebot.engine.ProviderLanes8285.GECKO_8285, code) } catch (_: Throwable) {}
    }

    /**
     * V5.0.7809 — how long until the provider's request gate may open, without
     * claiming the slot. [cooldown] true means the host is actively refusing us
     * (429/5xx storm), so a caller must not queue behind it (Field Manual L404:
     * check provider health before relying on its data).
     */
    data class SlotWait7809(val waitMs: Long, val cooldown: Boolean)

    fun providerSlotWait7809(nowMs: Long = System.currentTimeMillis()): SlotWait7809 {
        val cd = cooldownUntilMs.get() - nowMs
        if (cd > 0L) return SlotWait7809(cd, cooldown = true)
        // V5.0.8332 — a dead source is a cooldown to its callers: one routed read (local candles), no waiting on its probe.
        val probe8332 = OhlcvRoute8332.probeWaitMs8332(OhlcvRoute8332.GECKO_8332, nowMs)
        if (probe8332 > 0L) return SlotWait7809(probe8332, cooldown = true)
        val gap = geckoIntervalMs8285.get() - (nowMs - lastCallAtMs.get())
        return SlotWait7809(gap.coerceAtLeast(0L), cooldown = false)
    }

    /**
     * V5.0.8307 — pure: the cooldown after a GeckoTerminal 429 / 5xx streak: the provider's own Retry-After when it states
     * one (5 s .. 15 min), else the 7819 escalation ladder for [level].
     */
    internal fun cooldownMs8307(level: Long, retryAfterSec: Long?): Long =
        if (retryAfterSec != null && retryAfterSec > 0L) (retryAfterSec * 1000L).coerceIn(5_000L, MAX_COOLDOWN_MS_7819)
        else escalatedCooldownMs7819(level)

    private fun noteResponse6944(code: Int, retryAfterSec8307: Long? = null) {
        pace8285(code)  // V5.0.8285 — adaptive pacing + this provider's own lane backoff
        if (code == 429 || code >= 500) {
            // V5.0.7819 §BACK_OFF_LIKE_YOU_MEAN_IT (Field Manual L404). 5.0.7813:
            // geckoterminal sr=15% 5xx=82 — a flat 60 s cooldown after five
            // rejects let the feed walk straight back into the same wall every
            // minute. A 429 is the host saying stop, so it cools down at once;
            // a 5xx streak cools after three. Each consecutive cooldown doubles
            // (60 s -> 15 min); one 2xx resets the ladder.
            if (code == 429 || consecutiveRejects.incrementAndGet() >= 3L) {
                val level = cooldownLevel7819.getAndIncrement()
                cooldownUntilMs.set(System.currentTimeMillis() + cooldownMs8307(level, if (code == 429) retryAfterSec8307 else null))  // V5.0.8307 — Retry-After honoured
                consecutiveRejects.set(0L)
                cooldowns7819.incrementAndGet()
            }
        } else if (code in 200..299) {
            consecutiveRejects.set(0L)
            cooldownLevel7819.set(0L)
        }
    }

    private const val MAX_COOLDOWN_MS_7819 = 15L * 60_000L
    private val cooldownLevel7819 = AtomicLong(0L)
    private val cooldowns7819 = AtomicLong(0L)
    private val geckoServed7819 = AtomicLong(0L)
    private val geckoBars7819 = AtomicLong(0L)

    /** V5.0.7819 — pure: cooldown for the [level]-th consecutive provider cooldown. */
    fun escalatedCooldownMs7819(level: Long): Long =
        (COOLDOWN_MS shl level.coerceIn(0L, 4L).toInt()).coerceAtMost(MAX_COOLDOWN_MS_7819)

    private val fetches = AtomicLong(0L)
    private val served = AtomicLong(0L)
    private val cacheHits = AtomicLong(0L)
    private val emptyResults = AtomicLong(0L)
    private val poolResolves = AtomicLong(0L)
    private val barsDelivered = AtomicLong(0L)
    private val rowsRejected = AtomicLong(0L)
    // V5.0.7484 — coalesce identical OHLCV demand inside the provider's own
    // minimum request interval. This is work suppression, not data suppression:
    // the next provider-eligible request still traverses the complete stack.
    private val sameKeyLastAttempt7484 = ConcurrentHashMap<String, Long>()
    private val sameKeyCoalesced7484 = AtomicLong(0L)
    private const val SAME_KEY_COALESCE_MS_7484 = 2_500L
    private const val SAME_KEY_MAX_7484 = 8_000

    /**
     * GeckoTerminal expresses timeframes as a base unit plus an aggregate, not
     * as free-form strings: minute/1, minute/5, minute/15, hour/4. The app's
     * internal labels are Birdeye-style ("1m","5m","15m","4H"), so translate
     * rather than pass through.
     */
    private fun tfFor(label: String): Pair<String, Int>? = when (label.trim().lowercase()) {
        "1m" -> "minute" to 1
        "5m" -> "minute" to 5
        "15m" -> "minute" to 15
        "1h" -> "hour" to 1
        "4h" -> "hour" to 4
        "1d", "1day" -> "day" to 1
        else -> null
    }

    private fun sweep(nowMs: Long) {
        if (cache.size > MAX_CACHE_KEYS) {
            try { cache.entries.removeIf { nowMs - it.value.atMs > CACHE_TTL_MS } } catch (_: Throwable) {}
        }
        if (poolCache.size > MAX_CACHE_KEYS) {
            try { poolCache.entries.removeIf { nowMs - it.value.atMs > POOL_CACHE_TTL_MS } } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.6982 — the outcome of an ATTEMPT, which is not the outcome of a CALL.
     *
     * [askedProvider] is false when the local rate gate declined and nothing
     * went on the wire. A null [json] then carries no information whatsoever
     * about the mint or the provider, and must never be recorded as if it did.
     */
    // V5.0.8078 — [failed8078]: the provider was asked but errored (HTTP error, empty body, transport). That is NOT
    // confirmed absence and must never be negative-cached as "this mint has no pool".
    private val requestState8401 = ThreadLocal<OhlcvRequestQueue8401.State?>()
    private val seedQueue8401 by lazy {
        OhlcvRequestQueue8401<Candle>(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("SolanaOhlcvFeed6916")))
    }

    internal suspend fun queuedCandles8401(mint: String, timeframe: String, limit: Int, poolHint: String, attempts: Int): List<Candle> =
        queuedAnswer8402(mint, timeframe, limit, poolHint, attempts).rows

    internal suspend fun queuedAnswer8402(mint: String, timeframe: String, limit: Int, poolHint: String, attempts: Int, timeoutMs: Long = 60_000L): OhlcvRequestQueue8401.Answer<Candle> {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(1L, 60_000L)
        val answer = seedQueue8401.request("$mint|$timeframe|$limit", deadline, attempts,
            waitMs = { providerSlotWait7809().waitMs },
            fetch = { fetchAnswer8527(mint, timeframe, limit, poolHint) })
        try { PipelineHealthCollector.labelInc("OHLCV_QUEUE_8401_${answer.state}") } catch (_: Exception) {}
        return answer
    }

    /**
     * One typed read for both queued chart consumers and restart-label recovery. An empty return is not an answer:
     * local budget/dead-source/coalescing waits and malformed/failed responses must remain retriable. Only branches
     * which actually establish absence set ANSWERED_EMPTY. The thread-local belongs to this read, including exceptions.
     */
    internal fun fetchAnswer8527(mint: String, timeframe: String, limit: Int, poolHint: String = ""): OhlcvRequestQueue8401.Answer<Candle> =
        typedAnswer8527 { fetchCandles6916(mint, timeframe, limit, poolHint) }

    internal fun typedAnswer8527(fetch: () -> List<Candle>): OhlcvRequestQueue8401.Answer<Candle> {
        requestState8401.set(OhlcvRequestQueue8401.State.PROVIDER_FAILURE)
        return try {
            val rows = fetch()
            OhlcvRequestQueue8401.Answer(if (rows.isNotEmpty()) OhlcvRequestQueue8401.State.ANSWERED_BARS
                else requestState8401.get() ?: OhlcvRequestQueue8401.State.PROVIDER_FAILURE, rows)
        } finally { requestState8401.remove() }
    }

    private class Fetched6982(val json: JSONObject?, val askedProvider: Boolean, val failed8078: Boolean = false) {
        init {
            if (!askedProvider) requestState8401.set(OhlcvRequestQueue8401.State.WAIT_BUDGET)
            else if (failed8078) requestState8401.set(OhlcvRequestQueue8401.State.PROVIDER_FAILURE)
        }
    }

    /**
     * V5.0.8191 §THE_POOL_RESOLVE_ATE_THE_CANDLE_SLOT — 5.0.8186: fetches=347 poolResolves=326 barsDelivered=0
     * rateLimited6944=74 localSkips. A mint without a pool hint spent the 2.5 s slot on /tokens/{mint}/pools, and the
     * OHLCV request right behind it was then declined by the same slot every time: the pool resolved, the candles were
     * never asked for. The OHLCV request that follows a fresh resolve now waits for the next slot (bounded by
     * [maxWaitMs]); a host in 429/5xx cool-down is still never waited on. Callers are background workers.
     */
    private fun awaitSlot8191(maxWaitMs: Long): Boolean {
        // A successful pool lookup owns the previous slot. At the wider
        // 429 pacing interval the original 3 s deadline could never reach the
        // next one. This wait is bounded and never crosses a cooldown.
        val deadline = System.currentTimeMillis() + maxOf(maxWaitMs, geckoIntervalMs8285.get().coerceAtMost(MAX_INTERVAL_MS_8285))
        var spins = 0
        while (spins++ < 64) {
            val now = System.currentTimeMillis()
            if (now < cooldownUntilMs.get()) return false
            val gap = geckoIntervalMs8285.get() - (now - lastCallAtMs.get())
            if (gap <= 0L) return true
            if (now + gap > deadline) return false
            try { Thread.sleep(gap.coerceIn(10L, MAX_INTERVAL_MS_8285)) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return false }
        }
        return false
    }

    private val slotWaits8191 = AtomicLong(0L)

    private fun fetch6982(url: String, waited9757: Boolean = false): Fetched6982 {
        val trades = url.endsWith("/trades")
        if (trades && !waited9757) return readTrades9757(url)
        val started = System.currentTimeMillis()
        // A capped Gecko history read cannot go on the wire. Return the same
        // local wait before consuming a provider slot. Cached and independent
        // tape fallbacks retain their own paths and source timestamps.
        if (DataBudget9369.spent9369(started)) {
            try { PipelineHealthCollector.labelInc("OHLCV_GECKO_DATA_WAIT_9645") } catch (_: Throwable) {}
            return Fetched6982(null, askedProvider = false)
        }
        // The version-pinned Accept header and a real User-Agent are required:
        // V5.9.1567 recorded that plain `Accept: application/json` was 4xx'ing
        // about 47% of GeckoTerminal calls from Android.
        val req = Request.Builder().url(url)
            .header("Accept", "application/json;version=20230302")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        // V5.0.6944 — the request budget gate. Without this the feed ran 7x over
        // GeckoTerminal's free-tier allowance and the host shed ~99% of calls.
        if (!trades && tradesTurn9757(tradesWaitingAt9757, lastSlotTrades9757, started)) {
            candlesYielded9757.incrementAndGet()
            return Fetched6982(null, askedProvider = false)
        }
        if (!rateGateOpen6944()) return Fetched6982(null, askedProvider = false)
        lastSlotTrades9757 = trades
        return try {
            http.newCall(req).execute().use { resp ->
                // V5.0.8382 — a local host-budget refusal (GeckoHostBudget8382 / the circuit's synthetic 599) is not the
                // provider's answer: it never reaches the health table, the pacing ladder or the 7819 cooldown.
                if (resp.header(HostCircuitInterceptor.SYNTHETIC_HEADER_6969) != null) {
                    try { PipelineHealthCollector.labelInc("OHLCV_GECKO_LOCAL_BUDGET_WAIT_8382") } catch (_: Throwable) {}
                    return Fetched6982(null, askedProvider = false)
                }
                try {
                    ApiHealthMonitor.record(HOST, resp.code, System.currentTimeMillis() - started)
                } catch (_: Throwable) {}
                noteResponse6944(resp.code, resp.header("Retry-After")?.trim()?.toLongOrNull())
                if (!resp.isSuccessful) return Fetched6982(null, askedProvider = true, failed8078 = true)
                val body = resp.body?.string()
                if (body.isNullOrBlank()) return Fetched6982(null, askedProvider = true, failed8078 = true)
                Fetched6982(JSONObject(body), askedProvider = true)
            }
        } catch (e: Throwable) {
            // Cancellation belongs to the caller, not the provider's failure/negative-cache history.
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is InterruptedException || Thread.currentThread().isInterrupted) {
                Thread.currentThread().interrupt()
                throw InterruptedException("OHLCV read interrupted").also { it.initCause(e) }
            }
            try { ApiHealthMonitor.recordNetworkError(HOST, e.message) } catch (_: Throwable) {}
            Fetched6982(null, askedProvider = true, failed8078 = true)
        }
    }

    /**
     * Resolve the deepest pool for a mint. Prefers a caller-supplied pool
     * address (the TokenState already carries `pairAddress` /
     * `lastPricePoolAddr` for most tokens, so the common path costs no extra
     * request at all).
     */
    internal class PoolLookup6982(val pool: String?, val askedProvider: Boolean, val failed8078: Boolean = false)

    private fun resolvePool(mint: String, poolHint: String): PoolLookup6982 {
        val hint = poolHint.trim()
        // A MINT_ROUTE:/UNKNOWN/PLACEHOLDER alias is not a pool address.
        if (hint.length in 32..64 && !hint.contains(':') && !hint.equals("UNKNOWN", true)) {
            return PoolLookup6982(hint, askedProvider = false)
        }
        poolCache[mint]?.let {
            if (System.currentTimeMillis() - it.atMs <= POOL_CACHE_TTL_MS) {
                return PoolLookup6982(it.pool, askedProvider = false)
            }
        }
        // V5.0.8285 — the data pool DexScreener already named for this mint (identity kept, chosen deliberately) costs no
        // GeckoTerminal request; the /tokens/{mint}/pools resolve is spent only for a mint no batch has listed.
        val dexPool8285 = try { DexPools8285.dataPool8285(mint)?.pairAddress } catch (_: Throwable) { null }
        if (dexPool8285 != null) {
            poolCache[mint] = PoolRef(dexPool8285, System.currentTimeMillis())
            return PoolLookup6982(dexPool8285, askedProvider = false)
        }
        poolResolves.incrementAndGet()
        val fetched = fetch6982("$BASE/tokens/$mint/pools?page=1")
        val json = fetched.json ?: return PoolLookup6982(null, fetched.askedProvider, fetched.failed8078)
        val answer = poolResponse8527(json)
        answer.pool?.let { poolCache[mint] = PoolRef(it, System.currentTimeMillis()) }
        return answer
    }

    /** A syntactically valid empty list proves absence; a nonempty malformed list does not. */
    internal fun poolResponse8527(json: JSONObject): PoolLookup6982 {
        val resolved = try {
            val arr = json.optJSONArray("data")
                ?: return PoolLookup6982(null, askedProvider = true, failed8078 = true)  // malformed answer, not an empty list
            if (arr.length() == 0) return PoolLookup6982(null, askedProvider = true)
            var best: String? = null
            var bestLiq = -1.0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val attrs = o.optJSONObject("attributes") ?: continue
                val addr = attrs.optString("address", "").ifBlank { o.optString("id", "") }
                    .substringAfter("solana_", "").ifBlank { attrs.optString("address", "") }
                if (addr.isBlank()) continue
                val liq = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                if (liq > bestLiq) { bestLiq = liq; best = addr }
            }
            best
        } catch (_: Throwable) { null }
        // A nonempty but malformed pool list is not proof that this token has no pool.
        return PoolLookup6982(resolved, askedProvider = true, failed8078 = resolved == null)
    }

    /**
     * Real OHLCV bars for a Solana mint, keyless. Empty list on any failure —
     * callers must treat empty as "no history", never as a flat chart.
     *
     * @param poolHint pool/pair address if already known (free path)
     */
    fun cachedCandles8253(mint: String, timeframeLabel: String, limit: Int,
                           nowMs: Long = System.currentTimeMillis()): List<Candle> {
        val (unit, aggregate) = tfFor(timeframeLabel) ?: return emptyList()
        val key = "$mint|$unit|$aggregate|${limit.coerceIn(2, 1000)}"
        val row = cache[key] ?: return emptyList()
        if (nowMs - row.atMs !in 0L..CACHE_TTL_MS) return emptyList()
        cacheHits.incrementAndGet()
        return row.candles
    }

    /** A refused read must not extend its own wait window forever under repeated polling. */
    internal fun claimAttemptWindow8402(attempts: java.util.concurrent.ConcurrentHashMap<String, Long>,
                                        key: String, nowMs: Long, gapMs: Long): Boolean {
        var claimed = false
        attempts.compute(key) { _, prior ->
            if (prior == null || nowMs - prior >= gapMs || nowMs < prior) {
                claimed = true
                nowMs
            } else prior
        }
        return claimed
    }

    fun fetchCandles6916(
        mint: String,
        timeframeLabel: String,
        limit: Int,
        poolHint: String = "",
    ): List<Candle> {
        if (mint.isBlank() || mint.length < 32) return emptyList()
        val (unit, aggregate) = tfFor(timeframeLabel) ?: return emptyList()
        val n = limit.coerceIn(2, 1000)
        val now = System.currentTimeMillis()
        try { sweep(now) } catch (_: Throwable) {}
        val key = "$mint|$unit|$aggregate|$n"
        cachedCandles8253(mint, timeframeLabel, n, now).takeIf { it.isNotEmpty() }?.let { return it }

        // V5.0.7484 — if another lane requested this exact OHLCV key inside
        // the existing 2.5s provider budget window, a second provider request
        // cannot legally be made yet. Avoid repeating pool/fallback work.
        if (!claimAttemptWindow8402(sameKeyLastAttempt7484, key, now, SAME_KEY_COALESCE_MS_7484)) {
            sameKeyCoalesced7484.incrementAndGet()
            requestState8401.set(OhlcvRequestQueue8401.State.WAIT_BUDGET)
            try { PipelineHealthCollector.labelInc("OHLCV_SAME_KEY_WINDOW_COALESCED_7484") } catch (_: Throwable) {}
            return emptyList()
        }
        if (sameKeyLastAttempt7484.size > SAME_KEY_MAX_7484) {
            val cutoff7484 = now - maxOf(CACHE_TTL_MS, NEGATIVE_TTL_MS)
            sameKeyLastAttempt7484.entries.removeIf { it.value < cutoff7484 }
            if (sameKeyLastAttempt7484.size > SAME_KEY_MAX_7484) sameKeyLastAttempt7484.clear()
        }
        fetches.incrementAndGet()
        // V5.0.6982 §WE_WROTE_DOWN_OUR_OWN_SILENCE_AS_THE_TOKEN_HAVING_NO_CHART.
        //
        // This used to be:
        //
        //     val pool = resolvePool(mint, poolHint) ?: run {
        //         emptyResults.incrementAndGet()
        //         negativeCache[mint] = now        // <-- poison
        //         return emptyList()
        //     }
        //
        // resolvePool returned null for two completely different reasons, and
        // the caller could not tell them apart:
        //
        //   1. GeckoTerminal answered and this mint genuinely has no pool.
        //      Negative-caching that is correct and is what 6944 added it for.
        //   2. OUR OWN rate gate declined and nothing went on the wire. We
        //      learned nothing. Negative-caching that records an answer we
        //      never received.
        //
        // Case 2 dominates. The operator's 5.0.6972 snapshot:
        //
        //     fetches=895 served=1 empty=894 poolResolves=447
        //     rateLimited6944=574 cooldownSkips6944=285
        //     negCached6944=446 negativeHits6944=1654
        //
        // 574 + 285 = 859 of 895 attempts never reached the network, and
        // negCached (446) tracks poolResolves (447) almost exactly — i.e.
        // essentially every pool resolve that got throttled then marked its
        // mint as chartless. Those 446 entries went on to refuse 1654 further
        // requests without asking anyone. One mint in 895 got candles.
        //
        // That is why ts.history is empty across the board and every pattern
        // engine downstream sees a flat chart: not because the data is absent,
        // but because we told ourselves it was after declining to look.
        //
        // A local decline is the absence of an observation. Return empty for
        // now — there genuinely are no bars this instant — but write nothing
        // down, and count it as a skip rather than as an empty result.
        // V5.0.8521 — only USD candles for this mint enter Candle.priceUsd. DexPaprika's public pool OHLCV
        // is a pair ratio, sub-hour bars require a paid plan, and it has no 4h interval. Use Gecko's explicitly
        // denominated USD endpoint here; Codex and Birdeye remain priority history sources in DataOrchestrator.
        // DexPaprika's independent USD token-price/metadata fallback remains available in DexscreenerApi.

        // Only GeckoTerminal established this absence; independent local trade candles remain available.
        // V5.0.6944 — negative cache. 1990 of 2008 results came back empty, and
        // without this the same poolless mints are re-requested every scan pass,
        // which is most of how the request budget was burned.
        negativeCache[mint]?.let {
            if (now - it <= NEGATIVE_TTL_MS) {
                negativeHits.incrementAndGet()
                requestState8401.set(OhlcvRequestQueue8401.State.ANSWERED_EMPTY)
                return localTapeCandles8285(mint, timeframeLabel, n, now) ?: emptyList()
            }
            negativeCache.remove(mint)
        }
        // V5.0.8285 — GeckoTerminal cooling down is THIS provider's state: the coin's own executed prints (one venue) are an
        // independent local source of one-minute candles and are served instead of nothing.
        if (now < cooldownUntilMs.get()) {
            FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.THROTTLED)
            localTapeCandles8285(mint, timeframeLabel, n, now)?.let { return it }
        }
        // V5.0.8332 — a DEAD source (OhlcvRoute8332: consecutive zero-bar answers; 5.0.8326 gecko 0 bars / 1,615 attempts) is
        // not asked on every read: the coin's own local candles (Helius swap backfill + venue prints on the tape) are served
        // and the source is probed once per back-off interval. Nothing is cached as the provider's answer.
        if (OhlcvRoute8332.dead8332(OhlcvRoute8332.GECKO_8332) && !OhlcvRoute8332.probeDue8332(OhlcvRoute8332.GECKO_8332, now)) {
            requestState8401.set(OhlcvRequestQueue8401.State.WAIT_BUDGET)
            OhlcvRoute8332.noteRoutedAroundDead8332(OhlcvRoute8332.GECKO_8332)
            FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.THROTTLED)
            return localTapeCandles8285(mint, timeframeLabel, n, now) ?: emptyList()
        }
        FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.ATTEMPT)
        val lookup6982 = resolvePool(mint, poolHint)
        val pool = lookup6982.pool
        if (pool == null) {
            if (lookup6982.askedProvider && lookup6982.failed8078) {
                requestState8401.set(OhlcvRequestQueue8401.State.PROVIDER_FAILURE)
                providerErrors8078.incrementAndGet()
            } else if (lookup6982.askedProvider) {
                requestState8401.set(OhlcvRequestQueue8401.State.ANSWERED_EMPTY)
                emptyResults.incrementAndGet()
                negativeCache[mint] = now
                // superseded by V5.0.8359 — a mint GeckoTerminal lists no pool for (most fresh curve coins) is that mint's
                // absence (negative cache above), not the source going dead: it no longer lengthens the 8332 zero-bar streak,
                // so a run of pool-less launches cannot leave GeckoTerminal routed around for the day. Only a resolved pool
                // that answers with no bar counts (below). (was noteAnswer8332(GECKO_8332, 0, now) here)
                OhlcvRoute8332.notePoolMiss8359(OhlcvRoute8332.GECKO_8332)
            } else {
                localSkips6982.incrementAndGet()
            }
            return localTapeCandles8285(mint, timeframeLabel, n, now) ?: emptyList()   // V5.0.8285 — the local alternate
        }
        val url = "$BASE/pools/$pool/ohlcv/$unit?aggregate=$aggregate&limit=$n&currency=usd&token=$mint&include_empty_intervals=false"
        // V5.0.8191 — the pool was just resolved on the wire: wait for the next slot instead of being declined by it.
        if (lookup6982.askedProvider && awaitSlot8191(MIN_INTERVAL_MS + 500L)) slotWaits8191.incrementAndGet()
        val candles6982 = fetch6982(url)
        if (!candles6982.askedProvider) FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.THROTTLED)
        val json = candles6982.json ?: run {
            if (candles6982.failed8078) providerErrors8078.incrementAndGet()
            else if (candles6982.askedProvider) emptyResults.incrementAndGet()
            else localSkips6982.incrementAndGet()
            return localTapeCandles8285(mint, timeframeLabel, n, now) ?: emptyList()   // V5.0.8285 — the local alternate
        }
        val list = try {
            json.optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list")
                ?: json.optJSONArray("ohlcv_list")
        } catch (_: Throwable) { null } ?: run { emptyResults.incrementAndGet(); return emptyList() }

        val intervalMs8521 = when (unit) { "minute" -> 60_000L; "hour" -> 3_600_000L; else -> 86_400_000L } * aggregate
        val meta8521 = json.optJSONObject("meta")
        val base8521 = meta8521?.optJSONObject("base")?.optString("address").orEmpty()
        val quote8521 = meta8521?.optJSONObject("quote")?.optString("address").orEmpty()
        if (base8521.isNotBlank() && quote8521.isNotBlank() && mint != base8521 && mint != quote8521) {
            rowsRejected.incrementAndGet()
            return emptyList()
        }
        val out = ArrayList<Candle>(list.length())
        for (i in 0 until list.length()) {
            val row = list.optJSONArray(i) ?: continue
            val candle = candleRow8521(row, intervalMs8521)
            if (candle == null || candle.ts > now) { rowsRejected.incrementAndGet(); continue }
            out.add(candle)
        }
        // GeckoTerminal returns newest-first; the app's history is oldest-first
        // (addLast + removeFirst on overflow), and every pattern engine reads it
        // chronologically. Reversing here is not cosmetic — a backwards series
        // inverts every trend, breakout and wick the classifiers look for.
        val chronological = out.sortedBy { it.ts }.distinctBy { it.ts }.onEach { c ->
            com.lifecyclebot.engine.truth.CandleCoverage8284.tag8284(c,
                com.lifecyclebot.engine.truth.CandleCoverage8284.Quality8284.VALID_POOL_OHLCV, "gecko", pool)
        }
        if (chronological.isEmpty()) {
            requestState8401.set(if (list.length() == 0) OhlcvRequestQueue8401.State.ANSWERED_EMPTY
                else OhlcvRequestQueue8401.State.PROVIDER_FAILURE)
            if (list.length() > 0) FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.INVALID)
            OhlcvRoute8332.noteAnswer8332(OhlcvRoute8332.GECKO_8332, 0, now)   // V5.0.8332 — answered, no sane bar
            emptyResults.incrementAndGet(); return localTapeCandles8285(mint, timeframeLabel, n, now) ?: emptyList()
        }
        FeatureSourceCounters8285.note8285("shape", "gecko", FeatureSourceCounters8285.RETURNED)
        OhlcvRoute8332.noteAnswer8332(OhlcvRoute8332.GECKO_8332, chronological.size, now)   // V5.0.8332 — a served answer revives the source
        OhlcvRoute8332.served8332(OhlcvRoute8332.GECKO_8332, mint, chronological, now, (intervalMs8521 / 60_000L).toInt())
        cache[key] = Cached(chronological, now)
        served.incrementAndGet()
        barsDelivered.addAndGet(chronological.size.toLong())
        geckoServed7819.incrementAndGet()
        geckoBars7819.addAndGet(chronological.size.toLong())
        try {
            PipelineHealthCollector.labelInc("OHLCV_KEYLESS_SERVED_6916")
            PipelineHealthCollector.labelInc("OHLCV_KEYLESS_SERVED_6916_${timeframeLabel.uppercase()}")
        } catch (_: Throwable) {}
        return chronological
    }

    /** Typed USD provider row. A missing volume is unknown, while an explicitly reported zero stays zero. */
    internal fun candleRow8521(row: org.json.JSONArray, intervalMs: Long): Candle? {
        if (row.length() < 5 || intervalMs <= 0L) return null
        val stamp = row.optLong(0, 0L)
        val o = row.optDouble(1, Double.NaN)
        val h = row.optDouble(2, Double.NaN)
        val l = row.optDouble(3, Double.NaN)
        val c = row.optDouble(4, Double.NaN)
        val volume = if (row.length() > 5 && !row.isNull(5))
            row.optDouble(5, Double.NaN).takeIf { it.isFinite() && it >= 0.0 } else null
        if (stamp <= 0L || listOf(o, h, l, c).any { !it.isFinite() || it <= 0.0 } ||
            l > minOf(o, c) || h < maxOf(o, c) || h < l) return null
        return Candle(ts = if (stamp > 4_000_000_000L) stamp else stamp * 1000L,
            priceUsd = c, marketCap = 0.0, volumeH1 = 0.0, volume24h = volume ?: 0.0,
            highUsd = h, lowUsd = l, openUsd = o, intervalMs8521 = intervalMs, periodVolumeUsd8521 = volume)
    }

    fun statusLine(): String =
        "fetches=${fetches.get()} served=${served.get()} cacheHits=${cacheHits.get()} " +
            "empty=${emptyResults.get()} poolResolves=${poolResolves.get()} " +
            "barsDelivered=${barsDelivered.get()} rowsRejected=${rowsRejected.get()} " +
            "cached=${cache.size} keyless=true host=$HOST " +
            "rateLimited6944=${rateLimited.get()} cooldownSkips6944=${cooldownSkips.get()} " +
            "negativeHits6944=${negativeHits.get()} negCached6944=${negativeCache.size} " +
            "sameKeyCoalesced7484=${sameKeyCoalesced7484.get()} " +
            "localSkips6982=${localSkips6982.get()} providerErrors8078=${providerErrors8078.get()} " +
            "minIntervalMs=$MIN_INTERVAL_MS slotWaits8191=${slotWaits8191.get()} " +
            "| paprikaOhlcv8521=pair_units_not_USD " +
            "| perSource7819[gecko served=${geckoServed7819.get()} bars=${geckoBars7819.get()} " +
            "heliusSwaps ${com.lifecyclebot.engine.truth.HeliusSwapCandles7819.servedBars7819()}] " +
            "geckoBackoff7819[level=${cooldownLevel7819.get()} cooldowns=${cooldowns7819.get()} " +
            "cooldownLeftMs=${(cooldownUntilMs.get() - System.currentTimeMillis()).coerceAtLeast(0L)}] " +
            "note7819=rateLimited6944_is_our_own_slot_gate_not_provider_429 " +
            "gecko8285[intervalMs=${geckoIntervalMs8285.get()} localTapeServed=${localServed8285.get()} " +
            "trades{candlesYielded9757=${candlesYielded9757.get()} asked=${tradesAsked8285.get()} taped=${tradesTaped8285.get()} invalid=${tradesInvalid8285.get()} " +
            "skipped=${tradesSkipped8285.get()}}] " + OhlcvRoute8332.statusLine8332()

    internal fun resetForTest() {
        OhlcvRoute8332.resetForTest8332()
        cache.clear(); poolCache.clear()
        fetches.set(0L); served.set(0L); cacheHits.set(0L); emptyResults.set(0L)
        poolResolves.set(0L); barsDelivered.set(0L); rowsRejected.set(0L)
        negativeCache.clear(); lastCallAtMs.set(0L); cooldownUntilMs.set(0L)
        cooldownLevel7819.set(0L); cooldowns7819.set(0L); geckoServed7819.set(0L); geckoBars7819.set(0L)
        consecutiveRejects.set(0L); rateLimited.set(0L); cooldownSkips.set(0L); negativeHits.set(0L); localSkips6982.set(0L); providerErrors8078.set(0L)
        sameKeyLastAttempt7484.clear(); sameKeyCoalesced7484.set(0L)
        geckoIntervalMs8285.set(MIN_INTERVAL_MS); okStreak8285.set(0L); localServed8285.set(0L)
        tradesAsked8285.set(0L); tradesTaped8285.set(0L); tradesInvalid8285.set(0L); tradesSkipped8285.set(0L); tradesAt8285.clear()
        synchronized(tradesMinute8285) { tradesMinute8285.clear() }
    }

    // ══════ V5.0.8285 — the local alternate and the GeckoTerminal pool-trades fallback ══════

    private val localServed8285 = AtomicLong(0L)

    /**
     * One-minute candles from the coin's own executed prints (TradeTape8100, one venue, real sizes), when a provider
     * cannot serve: null for any other timeframe, without a fresh SOL price, or under LocalTapeBars8128's minimum of
     * traded minutes. Never cached as the provider's answer; never interpolated (a minute nobody traded stays absent).
     */
    private fun localTapeCandles8285(mint: String, timeframeLabel: String, n: Int, nowMs: Long): List<Candle>? {
        if (timeframeLabel.trim().lowercase() != "1m") return null
        FeatureSourceCounters8285.note8285("shape", "localTape", FeatureSourceCounters8285.ATTEMPT)
        // V5.0.8287 — 8286 localTape a=1475 r=0: executed prints only (every curve snapshot is price-only since 8285), >= 10
        // traded minutes whatever the token's age, and a SOL price seen in the last 5 minutes. Now: the venue's observed
        // prices (price-only minutes are MARK_ONLY bars, zero volume), the minutes the token's lifecycle needs, and the last
        // observed SOL price as the USD level. Nothing interpolated: an unobserved minute has no bar.
        val c = observedCandles8287(mint, n, nowMs) ?: return pumpFunStep8359(mint, n, nowMs)   // V5.0.8359 — pump.fun behind the tape
        localServed8285.incrementAndGet()
        FeatureSourceCounters8285.note8285("shape", "localTape", FeatureSourceCounters8285.RETURNED)
        try { PipelineHealthCollector.labelInc("OHLCV_LOCAL_TAPE_ALTERNATE_8285") } catch (_: Throwable) {}
        val served8332 = c.takeLast(n)
        OhlcvRoute8332.served8332(OhlcvRoute8332.LOCAL_8332, mint, served8332, nowMs)   // V5.0.8332 — source + newest-bar stamp
        return served8332
    }

    /**
     * V5.0.8359 — a curve coin whose own tape has no series: pump.fun's keyless one-minute candles (PumpFunCandles8359,
     * own back-off, off-thread, units checked against the observed price), stamped as their own source. Null = none.
     */
    private fun pumpFunStep8359(mint: String, n: Int, nowMs: Long): List<Candle>? {
        val bars = try { PumpFunCandleStep8359.forCurveCoin8359(mint, n, nowMs) } catch (_: Throwable) { null } ?: return null
        FeatureSourceCounters8285.note8285("shape", "pumpfun8359", FeatureSourceCounters8285.RETURNED)
        val served = bars.takeLast(n)
        OhlcvRoute8332.served8332("pumpfun", mint, served, nowMs)
        return served
    }

    /** V5.0.8287 — one-minute candles from the mint's observed prices (PriceShapeBars8287), lifecycle-aware minimum, or null. */
    private fun observedCandles8287(mint: String, n: Int, nowMs: Long): List<Candle>? {
        val prints = try { com.lifecyclebot.engine.truth.TradeTape8100.observedPrints8287(mint, nowMs, n.coerceIn(2, 65) * 60_000L) } catch (_: Throwable) { null }
            ?: return null
        val shape = com.lifecyclebot.engine.truth.PriceShapeBars8287
        return try { shape.series8287(prints, shape.solUsd8287(nowMs), shape.minMinutes8287(shape.ageMin8287(mint, nowMs))) } catch (_: Throwable) { null }
    }

    /** Pure: executed prints -> one-minute USD candles (LocalTapeBars8128's rule: >= its minimum traded minutes), or null. */
    internal fun candlesFromPrints8285(prints: List<com.lifecyclebot.engine.truth.TradeTape8100.Print8128>, solUsd: Double): List<Candle>? {
        val bars = com.lifecyclebot.engine.chart.LocalTapeBars8128.fromPrints8128(prints, solUsd) ?: return null
        return bars.map { b ->
            Candle(ts = b.t, priceUsd = b.c, marketCap = 0.0, volumeH1 = 0.0,
                volume24h = if (b.v.isFinite() && b.v >= 0.0) b.v else 0.0, highUsd = b.h, lowUsd = b.l, openUsd = b.o,
                intervalMs8521 = 60_000L, periodVolumeUsd8521 = b.v.takeIf { it.isFinite() && it >= 0.0 })
        }.takeIf { it.isNotEmpty() }
    }

    private const val WSOL_8285 = "So11111111111111111111111111111111111111112"
    private const val TRADES_GAP_MS_8285 = 90_000L
    private val tradesAt8285 = ConcurrentHashMap<String, Long>()
    private val tradesAsked8285 = AtomicLong(0L)
    private val tradesTaped8285 = AtomicLong(0L)
    private val tradesInvalid8285 = AtomicLong(0L)
    private val tradesSkipped8285 = AtomicLong(0L)
    /** The pool-trades fallback's share of the GeckoTerminal budget: at most this many asks a minute (OHLCV keeps the rest). */
    const val TRADES_PER_MIN_8285 = 6
    private val tradesMinute8285 = java.util.ArrayDeque<Long>()

    /** Pure: may one more ask be made at [nowMs] given the asks [recent] (oldest first) of the last minute? */
    internal fun tradesSlotFree8285(recent: List<Long>, nowMs: Long, perMin: Int = TRADES_PER_MIN_8285): Boolean =
        recent.count { nowMs - it in 0L until 60_000L } < perMin

    private fun claimTradesSlot8285(nowMs: Long): Boolean = synchronized(tradesMinute8285) {
        while (tradesMinute8285.isNotEmpty() && nowMs - tradesMinute8285.peekFirst() >= 60_000L) tradesMinute8285.pollFirst()
        if (!tradesSlotFree8285(tradesMinute8285.toList(), nowMs)) false else { tradesMinute8285.addLast(nowMs); true }
    }

    // ── V5.0.9757 §THE_TRADES_A_BUY_WAITS_ON_ARE_READ — phone, 27 Dec, 278 s: 25 pool-trade reads were wanted and none was sent. A
    //    declined slot dropped the read ("the next caller may ask") while candle reads took every slot, so a coin no stream carries
    //    waited for buyers nobody had looked for. The read now waits for its slot, and candles give up every other one to it.
    private const val TRADES_WAIT_MS_9757 = 15_000L
    @Volatile private var tradesWaitingAt9757 = 0L
    @Volatile private var lastSlotTrades9757 = false
    private val candlesYielded9757 = AtomicLong(0L)

    /** Pure: does the next slot belong to the pool-trade read waiting since [waitingAt] (0 = none)? */
    internal fun tradesTurn9757(waitingAt: Long, lastSlotTrades: Boolean, nowMs: Long): Boolean =
        waitingAt > 0L && nowMs - waitingAt in 0L..TRADES_WAIT_MS_9757 && !lastSlotTrades

    /** How long until one more pool-trade read fits its share of the minute. */
    fun tradesShareWaitMs9757(nowMs: Long = System.currentTimeMillis()): Long = synchronized(tradesMinute8285) {
        val recent = tradesMinute8285.filter { nowMs - it in 0L until 60_000L }
        if (recent.size < TRADES_PER_MIN_8285) 0L else 60_000L - (nowMs - recent[recent.size - TRADES_PER_MIN_8285])
    }

    /** Is a pool-trade read of [mint] due (not asked inside [TRADES_GAP_MS_8285])? */
    fun tradesDue9757(mint: String, nowMs: Long): Boolean = tradesAt8285[mint]?.let { nowMs - it !in 0L until TRADES_GAP_MS_8285 } ?: true

    /** Runs on the trades lane's own worker, one read at a time. */
    private fun readTrades9757(url: String): Fetched6982 {
        val since = System.currentTimeMillis()
        tradesWaitingAt9757 = since
        try {
            while (true) {
                val f = fetch6982(url, waited9757 = true)
                val now = System.currentTimeMillis()
                val slot = providerSlotWait7809(now)
                if (f.askedProvider || slot.cooldown || DataBudget9369.spent9369(now)) return f
                val wait = slot.waitMs.coerceIn(250L, 6_000L)
                if (now + wait - since > TRADES_WAIT_MS_9757) return f
                Thread.sleep(wait)
            }
        } finally { tradesWaitingAt9757 = 0L }
    }

    /** One GeckoTerminal pool trade with its provenance (SOL side and token side observed; price = SOL / tokens). */
    data class PoolTrade8285(val signature: String, val eventMs: Long, val isBuy: Boolean, val sol: Double, val tokens: Double)

    /**
     * Pure: GeckoTerminal /pools/{pool}/trades rows for [mint] against WSOL. A row is kept only when its side, its
     * signature, its block time and BOTH amounts are stated and the swap is mint<->WSOL (a USD-only row has no SOL size).
     * Returns the trades and the number of rows refused.
     */
    internal fun parsePoolTrades8285(json: JSONObject, mint: String): Pair<List<PoolTrade8285>, Int> {
        val arr = json.optJSONArray("data") ?: return emptyList<PoolTrade8285>() to 0
        val out = ArrayList<PoolTrade8285>(arr.length())
        var bad = 0
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i)?.optJSONObject("attributes")
            if (a == null) { bad++; continue }
            val kind = a.optString("kind", "").lowercase()
            val sig = a.optString("tx_hash", "").trim()
            val at = try { java.time.Instant.parse(a.optString("block_timestamp", "")).toEpochMilli() } catch (_: Throwable) { 0L }
            val from = a.optString("from_token_address", "").trim()
            val to = a.optString("to_token_address", "").trim()
            val fromAmt = a.optString("from_token_amount", "").toDoubleOrNull() ?: Double.NaN
            val toAmt = a.optString("to_token_amount", "").toDoubleOrNull() ?: Double.NaN
            val buy = kind == "buy" && from == WSOL_8285 && to == mint
            val sell = kind == "sell" && from == mint && to == WSOL_8285
            val sol = if (buy) fromAmt else toAmt
            val tok = if (buy) toAmt else fromAmt
            if (!(buy || sell) || sig.isBlank() || at <= 0L || !sol.isFinite() || sol <= 0.0 || !tok.isFinite() || tok <= 0.0) { bad++; continue }
            out += PoolTrade8285(sig, at, buy, sol, tok)
        }
        return out.sortedBy { it.eventMs } to bad
    }

    /**
     * A bounded fallback for a held / near-decision coin with no live trade stream: the pool's recent trades from
     * GeckoTerminal onto the executed-trade tape (source gecko, the pool's identity, signature, block time — the tape
     * refuses a transaction another feed already delivered). One ask per mint per [TRADES_GAP_MS_8285], through the
     * provider's own adaptive slot; a provider in cooldown is never waited on. Returns the prints taped.
     */
    fun fetchPoolTrades8285(mint: String, pool: String, nowMs: Long = System.currentTimeMillis()): Int {
        val p = pool.trim()
        if (mint.length < 32 || p.length !in 32..64 || p.contains(':')) return 0
        val last = tradesAt8285[mint]
        if (last != null && nowMs - last in 0L until TRADES_GAP_MS_8285) { tradesSkipped8285.incrementAndGet(); return 0 }
        if (nowMs < cooldownUntilMs.get()) {
            tradesSkipped8285.incrementAndGet()
            FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.THROTTLED)
            return 0
        }
        if (!claimTradesSlot8285(nowMs)) {
            tradesSkipped8285.incrementAndGet()
            FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.THROTTLED)
            return 0
        }
        tradesAt8285[mint] = nowMs
        if (tradesAt8285.size > MAX_CACHE_KEYS) tradesAt8285.entries.removeIf { nowMs - it.value > TRADES_GAP_MS_8285 }
        FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.ATTEMPT)
        val f = fetch6982("$BASE/pools/$p/trades")
        val answeredAt9757 = maxOf(nowMs, System.currentTimeMillis())   // the read may have waited: trades since the ask are not from the future
        if (!f.askedProvider) {
            tradesAt8285.remove(mint)   // our own slot declined: nothing was asked, the next caller may ask
            FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.THROTTLED)
            return 0
        }
        tradesAsked8285.incrementAndGet()
        val json = f.json ?: return 0
        val (trades, bad) = try { parsePoolTrades8285(json, mint) } catch (_: Throwable) { emptyList<PoolTrade8285>() to 1 }
        tradesInvalid8285.addAndGet(bad.toLong())
        if (bad > 0 && trades.isEmpty()) FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.INVALID)
        var taped = 0
        for (t in trades) {
            val ok = try {
                com.lifecyclebot.engine.truth.TradeTape8100.note8285(mint, t.sol / t.tokens, t.sol, t.tokens, t.isBuy,
                    com.lifecyclebot.engine.truth.TradeTape8100.SRC_GECKO_8285, pool = p, signature = t.signature,
                    eventMs = t.eventMs, recvMs = answeredAt9757)
            } catch (_: Throwable) { false }
            if (ok) taped++
        }
        tradesTaped8285.addAndGet(taped.toLong())
        if (taped > 0) FeatureSourceCounters8285.note8285("tape", "geckoTrades", FeatureSourceCounters8285.RETURNED)
        return taped
    }
}
