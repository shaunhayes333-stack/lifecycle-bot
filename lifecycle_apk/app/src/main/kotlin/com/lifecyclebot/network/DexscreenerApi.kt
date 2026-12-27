package com.lifecyclebot.network

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.RateLimiter
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PairInfo(
    val pairAddress: String,
    val baseSymbol: String,
    val baseName: String,
    val url: String,
    val candle: Candle,
    val pairCreatedAtMs: Long = 0L,   // epoch ms when pair was created
    val liquidity: Double = 0.0,       // USD liquidity
    val fdv: Double = 0.0,             // fully diluted valuation
    val baseTokenAddress: String = "", // compatibility alias; use tokenAddress for multichain identity
    val quoteTokenAddress: String = "", // compatibility alias; use quoteAddress for multichain identity
    // V5.0.6544 — preserve provider-native multichain pair identity end-to-end.
    val chainId: String = "",
    val dexId: String = "",
    val tokenAddress: String = baseTokenAddress,
    val quoteAddress: String = quoteTokenAddress,
    val pairCreatedAt: Long = pairCreatedAtMs,
    // V5.9.911 — SOCIAL SIGNAL HARVEST. DexScreener already returns these in
    // info.socials / info.websites on every token-pairs response — they were
    // being dropped at parse time (memory #87 #1 "dropped signal = dropped
    // AGI sample"). Surfacing them here enables TokenSocialScorer to apply
    // a soft-shape trust multiplier without burning any new network requests.
    // Defaulted to empty lists so EVERY existing PairInfo call site stays
    // source-compatible.
    val socials: List<String> = emptyList(),     // social platform types: ["twitter","telegram","discord","medium",...]
    val websites: List<String> = emptyList(),    // website urls (deduped)
    val hasImage: Boolean = false,                // imageUrl present in info block
    // V5.0.7758 — the poll already returns the five-minute tape and the price
    // changes the disabled DexScreener socket used to supply. NaN / -1 = absent.
    val buysM5: Int = -1,
    val sellsM5: Int = -1,
    val volumeM5: Double = Double.NaN,
    val priceChangeM5: Double = Double.NaN,
    val priceChangeH1: Double = Double.NaN,
    // The provider also returns h24 change and exact h24 transaction presence.
    // The crypto universe previously dropped both at parse time, leaving a
    // priced token with invented 0% momentum and unobserved buyer flow.
    val priceChangeH24: Double = Double.NaN,
    val txnsH24Observed: Boolean = false,
    // V5.0.8886 — the pair's h6 price change (DexScreener pairs carry m5 / h1 / h6 / h24); NaN = absent. Last, so every
    // positional construction stays source-compatible.
    val priceChangeH6: Double = Double.NaN,
)

/** V5.0.8774 — the one HTTP client every instance shares (was built per instance; several callers build one per call). */
private val DEX_HTTP_8774: OkHttpClient by lazy {
    SharedHttpClient.builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            // V5.9.1030 — readTimeout shrunk 15s → 4s so a wedged DexScreener
            // socket can't tie up a supervisor chunk worker past the 4.5s
            // budget. Cache TTL of 45s + stale-tolerance of 135s mean any
            // dropped fetch is recovered on the next cycle.
            .readTimeout(4, TimeUnit.SECONDS)
            // V5.9.1459 — HARD CALL CEILING on the per-token hot path. getBestPair() is
            // the FIRST network hit inside processTokenCycle (BotService:~12995) and runs
            // under the 8s supervisor worker budget. Without callTimeout, dispatcher
            // queue-wait (48 workers vs maxRequestsPerHost) + connect + read could pin a
            // worker past 8s → it times out but the wedged socket keeps its IO thread →
            // IO-pool starvation cascade (session 9551671c: 526 worker_timeouts/10min,
            // processed=0). callTimeout bounds the WHOLE call (incl. queue wait); 6s < 8s
            // guarantees the worker is freed inside its lease. Cache TTL 45s + stale
            // tolerance recovers any dropped fetch next cycle — no quality loss.
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
}

class DexscreenerApi {

    // V5.0.7771 — provider bodies are untrusted. 5.0.7749 OOMd in JSONTokener
    // after OkHttp materialised a large response. Bound before JSON parsing.
    private companion object {
        const val MAX_DEXSCREENER_RESPONSE_CHARS_7771 = 2_000_000
        const val MAX_DEXSCREENER_CONTENT_BYTES_7771 = 4_000_000L
        /** V5.0.8287 — get8095's code for an answer this app made itself (a local refusal), never a provider reply. */
        const val SYNTHETIC_CODE_8287 = -8287
        /** V5.0.8287 — how long the batch lane waits for the shared 25 ms limiter slot. */
        const val BATCH_SLOT_WAIT_MS_8287 = 400L
        /**
         * V5.0.8287 — ONE pair cache for every instance (BotService, the scanner, the orchestrator, the batch lane each built
         * their own, so a 30-mint batch answer never served the next getBestPair of the same mint).
         */
        private val SHARED_PAIR_CACHE_8287 = java.util.concurrent.ConcurrentHashMap<String, CachedPair>()
    }

    // V5.0.8774 — code audit (discovery F16, F19): one client for every instance (callers build an instance per call).
    private val http: OkHttpClient get() = DEX_HTTP_8774
    
    // Simple cache for getBestPair results - avoids repeated API calls
    private data class CachedPair(val pair: PairInfo?, val timestamp: Long)
    private val pairCache = SHARED_PAIR_CACHE_8287   // V5.0.8287 — shared across instances
    private val CACHE_TTL_MS = 45_000L  // 45 seconds cache (was 15) - reduce API calls

    /**
     * V5.0.7884 — Cortex Phase 0 (Marks C1): how old the Solana pair this
     * instance would serve for [mint] is (Long.MAX_VALUE when not cached).
     * getBestPair can return a cached pair up to 45 s old (135 s when rate
     * limited); a caller that stamps "now" on it must check this first.
     */
    fun pairAgeMs7884(mint: String): Long =
        pairCache["solana|$mint"]?.let { (System.currentTimeMillis() - it.timestamp).coerceAtLeast(0L) } ?: Long.MAX_VALUE

    /** Returns the best-scoring pair for this mint on Solana, or null. */
    // V5.0.6946 — DexPaprika removed (HTTP 402, paid product). Never routed to.
    fun getBestPair(mint: String): PairInfo? = getBestPairInternal("solana", mint, allowDexPaprika = false)

    internal fun freshLocalPair9756(timestamp: Long, now: Long): Boolean =
        timestamp > 0L && now - timestamp in 0L until CACHE_TTL_MS

    /** Cache only. Crypto intake cannot schedule or consume a Meme provider turn. */
    internal fun cachedSolanaPair9773(mint: String, nowMs: Long): PairInfo? =
        pairCache["solana|$mint"]?.takeIf { freshLocalPair9756(it.timestamp, nowMs) }?.pair
            ?.takeIf { freshLocalPair9756(it.candle.ts, nowMs) }

    /**
     * V5.0.9727 — P0-01: the read of a coin whose own tape is complete (OwnTape9727): created in front of us minutes ago and
     * its price a chain tick: every trade it ever had is on its own tape, so its first decision does not wait on this host
     * (5.0.9724: 961 of 9,610 passes waited 0.4-4.8 s here). The answer is asked for in the batch lane and used once it lands.
     */
    fun knownPairElseAsk9727(mint: String, priceAtMs: Long = 0L): PairInfo? {
        val cached = pairCache["solana|$mint"]
        if (cached != null && freshLocalPair9756(cached.timestamp, System.currentTimeMillis())) {
            // Keep the metadata refresh cadence independent of the rate of chain ticks.
            return cached.pair?.takeIf { it.candle.ts >= priceAtMs && it.baseTokenAddress == mint }
        }
        try { com.lifecyclebot.engine.DexBatchLane8287.enqueue8287(mint) } catch (_: Throwable) {}
        // An expired answer must not displace the fresh on-device curve price.
        return null
    }

    /**
     * V5.0.6544 — chain-aware DexScreener hydration for Crypto Universe.
     * This does not change MemeTrader's Solana-specialized getBestPair(mint).
     */
    fun getBestPair(chainId: String, tokenAddress: String, maxCacheAgeMs8870: Long = CACHE_TTL_MS): PairInfo? {
        val chain = chainId.trim().lowercase()
        if (chain.isBlank() || tokenAddress.isBlank()) return null
        return getBestPairInternal(chain, tokenAddress.trim(), allowDexPaprika = false, maxCacheAgeMs8870 = maxCacheAgeMs8870)
    }

    private fun getBestPairInternal(chainId: String, tokenAddress: String, allowDexPaprika: Boolean,
                                   maxCacheAgeMs8870: Long = CACHE_TTL_MS): PairInfo? {
        val cacheKey = "$chainId|$tokenAddress"
        val cached = pairCache[cacheKey]
        val now = System.currentTimeMillis()
        val cacheWindow8870 = maxCacheAgeMs8870.coerceIn(0L, CACHE_TTL_MS)
        val strict8870 = cacheWindow8870 < CACHE_TTL_MS
        val cachedAt8870 = if (strict8870) cached?.pair?.candle?.ts ?: 0L else cached?.timestamp ?: 0L
        val cachedFresh8870 = cachedAt8870 > 0L && now - cachedAt8870 in 0L until cacheWindow8870
        if (cached != null && cachedFresh8870) return cached.pair

        // V5.0.6894 §THE_DEAD_PROVIDER_WAS_FIRST_IN_LINE.
        //
        // DexPaprika used to be attempted BEFORE DexScreener on every Solana
        // hydration. Operator 5.0.6892 measured what that costs:
        //   dexpaprika    sr=0%  4xx=12  5xx=1716
        //   dexscreener   sr=99% s=1491
        // and this function's own header notes it is "the FIRST network hit
        // inside processTokenCycle... under the 8s supervisor worker budget"
        // with a 6s callTimeout. So every token paid up to six seconds on a
        // corpse before reaching the provider that works. That is where
        // workerTimeout=8, avgCycle=7123ms and — because exit marks come
        // through this same call — missingMark=99 of 100 open positions came
        // from.
        //
        // DexScreener is keyless, 300 req/min, and the healthiest provider in
        // the fleet, so it goes first. DexPaprika stays as a genuine fallback
        // for the case DexScreener has no pair, but only while it is actually
        // alive: ApiHealthMonitor.isCircuitBroken already encodes "this host
        // has proven itself dead" (>=30 5xx/net with sr<10%) and was wired for
        // birdeye only. Nothing is removed and no key is required anywhere in
        // this path.
        // V5.0.8287 — a bulk Solana read (not held, not near a decision) with a recent answer joins the 30-mint batch lane
        // and is served the cached pair meanwhile, instead of spending a single call of the shared host budget.
        val prio8287 = if (chainId == "solana") prioHeader8287(tokenAddress) else "BULK"
        if (cacheWindow8870 == CACHE_TTL_MS && chainId == "solana" && prio8287 == "BULK" && cached != null && now - cached.timestamp < CACHE_TTL_MS * 3) {
            try { com.lifecyclebot.engine.DexBatchLane8287.enqueue8287(tokenAddress) } catch (_: Throwable) {}
            return cached.pair
        }
        if (cached != null && now - cached.timestamp < CACHE_TTL_MS * 3) {
            if (!RateLimiter.allowRequest("dexscreener")) return if (strict8870 && !cachedFresh8870) null else cached.pair
        } else if (!RateLimiter.allowRequest("dexscreener")) return null

        val url = "https://api.dexscreener.com/token-pairs/v1/${encode(chainId)}/${encode(tokenAddress)}"
        val code8287 = IntArray(1)
        val body = get8095(url, exit8095 = false, code8285 = code8287, prio8287 = prio8287)
        if (code8287[0] == SYNTHETIC_CODE_8287) {
            // V5.0.8287 — the shared host budget refused (or the host is locked): nothing was asked, so nothing is cached as
            // "no pair"; a Solana mint is answered by the batch lane instead.
            if (chainId == "solana") try { com.lifecyclebot.engine.DexBatchLane8287.enqueue8287(tokenAddress) } catch (_: Throwable) {}
            // A decision asking for a live price must be able to reach its alternative feed. Returning an
            // expired pair here would look like a successful refresh and suppress that existing fallback.
            return if (strict8870 && !cachedFresh8870) null else cached?.pair
        }
        var best: JSONObject? = null
        if (body != null) {
            val pairs = JSONArray(body)
            var bestScore = -1.0
            for (i in 0 until pairs.length()) {
                val row = pairs.getJSONObject(i)
                val baseAddress = row.optJSONObject("baseToken")?.optString("address", "") ?: ""
                if (!baseAddress.equals(tokenAddress, ignoreCase = chainId != "solana")) continue
                if (chainId == "solana") DexPools8285.rowOf8285(row, now)?.let { DexPools8285.record8285(listOf(it)) }  // V5.0.8285 — pool identity kept
                val score = scorePair(row)
                if (score > bestScore) { bestScore = score; best = row }
            }
        }
        var result = best?.let { parsePair(it) }
        if (chainId == "solana") result = result?.let { withHolders8128(it, tokenAddress) }  // V5.0.8128
        // V5.0.8169 — every best pair served is a dated flow reading for the setup inputs (SetupFeatureResolver8169).
        if (chainId == "solana" && best != null) result?.let { p ->
            // V5.0.8285 FEATURE_ARRIVED_POOL_FLOW(mint)
            try { com.lifecyclebot.engine.truth.PairFlow8169.notePair8169(tokenAddress, p, now) } catch (_: Throwable) {}
        }
        // Fallback only — and only to a host that is not circuit-broken.
        if (result == null && allowDexPaprika) {
            // V5.0.8521 — price endpoint health is independent of access to paid/pair-denominated OHLCV.
            val paprikaDead6894 = try {
                com.lifecyclebot.engine.ApiHealthMonitor.isCircuitBroken("dexpaprika")
            } catch (_: Throwable) { false }
            if (paprikaDead6894) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector
                        .labelInc("DEXPAPRIKA_SKIPPED_CIRCUIT_BROKEN_6894")
                } catch (_: Throwable) {}
            } else if (RateLimiter.allowRequest("dexpaprika")) {
                result = fetchDexPaprikaToken6512(tokenAddress)
                if (result != null) {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector
                            .labelInc("DEXPAPRIKA_FALLBACK_HIT_6894")
                    } catch (_: Throwable) {}
                }
            }
        }
        pairCache[cacheKey] = CachedPair(result, System.currentTimeMillis())
        if (pairCache.size > 400) {
            val cutoffNow = System.currentTimeMillis()
            pairCache.entries.removeIf { cutoffNow - it.value.timestamp > CACHE_TTL_MS * 4 }
        }
        return result
    }

    /** Search by query string — used for token discovery */
    fun search(query: String): List<PairInfo> {
        if (!RateLimiter.allowRequest("dexscreener")) {
            // Silently return empty - don't spam logs
            return emptyList()
        }
        val url = "https://api.dexscreener.com/latest/dex/search?q=${encode(query)}"
        val body = get(url) ?: return emptyList()
        val arr  = JSONObject(body).optJSONArray("pairs") ?: return emptyList()
        return (0 until minOf(arr.length(), 20)).mapNotNull { parsePair(arr.getJSONObject(it)) }
            .filter { it.candle.priceUsd > 0 }
    }

    // ── internals ──────────────────────────────────────────

    /** A parent token can have a smaller SOL pool alongside its dominant stablecoin pair. Fetch identities only. */
    internal fun solanaPoolHints9104(mint: String): List<DexPools8285.PoolRow8285> {
        if (!RateLimiter.allowRequest("dexscreener")) return emptyList()
        val url = "https://api.dexscreener.com/token-pairs/v1/solana/${encode(mint)}"
        val body = get8095(url, exit8095 = false, prio8287 = "NEAR") ?: return emptyList()
        val pairs = try { JSONArray(body) } catch (_: org.json.JSONException) { return emptyList() }
        val now = System.currentTimeMillis()
        val rows = (0 until pairs.length()).mapNotNull { i ->
            pairs.optJSONObject(i)?.let { DexPools8285.rowOf8285(it, now) }?.takeIf { it.mint == mint }
        }
        DexPools8285.record8285(rows)
        return rows
    }

    private fun fetchDexPaprikaToken6512(mint: String): PairInfo? {
        val body = get("https://api.dexpaprika.com/networks/solana/tokens/$mint", "dexpaprika") ?: return null
        return try {
            val json = JSONObject(body)
            if (!json.optString("id", "").equals(mint, true)) return null
            val summary = json.optJSONObject("summary") ?: return null
            val h1 = summary.optJSONObject("1h")
            val h24 = summary.optJSONObject("24h")
            val price = summary.optDouble("price_usd", 0.0)
            if (!price.isFinite() || price <= 0.0) return null
            PairInfo(
                pairAddress = "",
                baseSymbol = json.optString("symbol", ""),
                baseName = json.optString("name", ""),
                url = "https://dexpaprika.com/solana/token/$mint",
                candle = Candle(
                    ts = System.currentTimeMillis(), priceUsd = price, marketCap = 0.0,
                    volumeH1 = h1?.optDouble("volume_usd", 0.0) ?: 0.0,
                    volume24h = h24?.optDouble("volume_usd", 0.0) ?: 0.0,
                    buysH1 = h1?.optInt("buys", 0) ?: 0,
                    sellsH1 = h1?.optInt("sells", 0) ?: 0,
                    buys24h = h24?.optInt("buys", 0) ?: 0,
                    sells24h = h24?.optInt("sells", 0) ?: 0,
                ),
                pairCreatedAtMs = try { java.time.Instant.parse(json.optString("added_at", "")).toEpochMilli() } catch (_: Throwable) { 0L },
                liquidity = summary.optDouble("liquidity_usd", 0.0),
                fdv = summary.optDouble("fdv", 0.0),
                baseTokenAddress = mint,
                quoteTokenAddress = "USD",
                chainId = "solana", dexId = "dexpaprika",
                tokenAddress = mint, quoteAddress = "USD",
                pairCreatedAt = try { java.time.Instant.parse(json.optString("added_at", "")).toEpochMilli() } catch (_: Throwable) { 0L },
            )
        } catch (_: Throwable) { null }
    }

    /**
     * V5.0.8128 — DexScreener carries no holder count, and nothing else filled Candle.holderCount, so
     * peakHolderCount / holderGrowthRate read 0 on every token. Jupiter's count (sweep row or paced
     * on-demand search) is stamped on the best pair's candle; no answer leaves it 0 (unknown).
     */
    private fun withHolders8128(pair: PairInfo, mint: String): PairInfo {
        if (pair.candle.holderCount > 0) return pair
        val h = try { JupiterHolders8128.holders8128(mint) } catch (_: Throwable) { null } ?: return pair
        return pair.copy(candle = pair.candle.copy(holderCount = h))
    }

    private fun scorePair(p: JSONObject): Double {
        val liq  = p.optJSONObject("liquidity")?.optDouble("usd",  0.0) ?: 0.0
        val vol  = p.optJSONObject("volume")?.optDouble("h24",     0.0) ?: 0.0
        val txns = p.optJSONObject("txns")?.optJSONObject("h24")
        val cnt  = (txns?.optInt("buys", 0) ?: 0) + (txns?.optInt("sells", 0) ?: 0)
        return liq * 1.5 + vol + cnt * 10.0
    }

    private fun parsePair(p: JSONObject): PairInfo {
        val base    = p.optJSONObject("baseToken")
        val quote   = p.optJSONObject("quoteToken")
        val vol     = p.optJSONObject("volume")
        val txns    = p.optJSONObject("txns")
        val h1      = txns?.optJSONObject("h1")
        val h24     = txns?.optJSONObject("h24")

        val candle = Candle(
            ts          = System.currentTimeMillis(),
            priceUsd    = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0,
            // V5.0.6492 — marketCap and FDV are different economics.
            // Never silently relabel `fdv` as circulating market cap; PairInfo
            // already carries the provider's FDV separately.
            marketCap   = p.optDouble("marketCap", 0.0),
            volumeH1    = vol?.optDouble("h1",  0.0) ?: 0.0,
            volume24h   = vol?.optDouble("h24", 0.0) ?: 0.0,
            buysH1      = h1?.optInt("buys",   0) ?: 0,
            sellsH1     = h1?.optInt("sells",  0) ?: 0,
            buys24h     = h24?.optInt("buys",  0) ?: 0,
            sells24h    = h24?.optInt("sells", 0) ?: 0,
        )

        // V5.9.911 — Harvest social/website signals from info block.
        // DexScreener returns these on every token-pairs response and we
        // were silently discarding them (dropped AGI sample per memory #87).
        val infoBlock = p.optJSONObject("info")
        val socialsList = mutableListOf<String>()
        val websitesList = mutableListOf<String>()
        var imagePresent = false
        if (infoBlock != null) {
            imagePresent = infoBlock.optString("imageUrl", "").isNotBlank()
            val socialsArr = infoBlock.optJSONArray("socials")
            if (socialsArr != null) {
                for (i in 0 until socialsArr.length()) {
                    val s = socialsArr.optJSONObject(i) ?: continue
                    val type = s.optString("type", "").lowercase().trim()
                    if (type.isNotBlank() && type !in socialsList) socialsList += type
                }
            }
            val websitesArr = infoBlock.optJSONArray("websites")
            if (websitesArr != null) {
                for (i in 0 until websitesArr.length()) {
                    val w = websitesArr.optJSONObject(i) ?: continue
                    val url = w.optString("url", "").trim()
                    if (url.isNotBlank() && url !in websitesList) websitesList += url
                }
            }
        }

        // V5.0.7385 — every pair served carries its creation time; record it per
        // base mint (earliest wins, so a graduated token keeps its launch time).
        try {
            val baseAddr7385 = base?.optString("address", "").orEmpty()
            if (p.optString("chainId", "").equals("solana", true) || p.optString("chainId", "").isBlank()) {
                com.lifecyclebot.engine.truth.PoolCreationTime7385.record(
                    baseAddr7385, p.optLong("pairCreatedAt", 0L), "DEXSCREENER",
                )
                // V5.0.8169 — named birth witness: a pump mint's own curve pair is its birth, any other pool a floor.
                com.lifecyclebot.engine.truth.AdmissionBirth8144.notePairCreated8169(baseAddr7385, p.optString("dexId", ""), p.optLong("pairCreatedAt", 0L))
                // V5.0.8809 — the pair's own socials, websites and active boosts are an observation of the coin (0 is a reading)
                DexScreenerSocialSource.observePair8809(baseAddr7385, socialsList.size + websitesList.size,
                    p.optJSONObject("boosts")?.optDouble("active", 0.0) ?: 0.0)
            }
        } catch (_: Throwable) {}
        return PairInfo(
            pairAddress      = p.optString("pairAddress", ""),
            baseSymbol       = base?.optString("symbol", "") ?: "",
            baseName         = base?.optString("name",   "") ?: "",
            url              = p.optString("url", ""),
            candle           = candle,
            pairCreatedAtMs  = p.optLong("pairCreatedAt", 0L),
            liquidity        = (p.optJSONObject("liquidity")?.optDouble("usd", 0.0) ?: 0.0),
            fdv              = p.optDouble("fdv", 0.0),
            baseTokenAddress = base?.optString("address", "") ?: "",
            quoteTokenAddress = quote?.optString("address", "") ?: "",
            chainId          = p.optString("chainId", ""),
            dexId            = p.optString("dexId", ""),
            tokenAddress     = base?.optString("address", "") ?: "",
            quoteAddress     = quote?.optString("address", "") ?: "",
            pairCreatedAt    = p.optLong("pairCreatedAt", 0L),
            socials          = socialsList.toList(),
            websites         = websitesList.toList(),
            hasImage         = imagePresent,
            buysM5           = txns?.optJSONObject("m5")?.optInt("buys", -1) ?: -1,
            sellsM5          = txns?.optJSONObject("m5")?.optInt("sells", -1) ?: -1,
            volumeM5         = vol?.takeIf { it.has("m5") }?.optDouble("m5", Double.NaN) ?: Double.NaN,
            priceChangeM5    = p.optJSONObject("priceChange")?.takeIf { it.has("m5") }?.optDouble("m5", Double.NaN) ?: Double.NaN,
            priceChangeH1    = p.optJSONObject("priceChange")?.takeIf { it.has("h1") }?.optDouble("h1", Double.NaN) ?: Double.NaN,
            priceChangeH24   = p.optJSONObject("priceChange")?.takeIf { it.has("h24") }?.optDouble("h24", Double.NaN) ?: Double.NaN,
            txnsH24Observed  = h24?.let { it.optInt("buys", -1) >= 0 && it.optInt("sells", -1) >= 0 } == true,
            priceChangeH6    = p.optJSONObject("priceChange")?.takeIf { it.has("h6") }?.optDouble("h6", Double.NaN) ?: Double.NaN,
        )
    }

    /**
     * V5.9.730 — Batch price fetch for open-position 1Hz tick loop.
     *
     * DexScreener supports comma-separated mint lists at /tokens/v1/solana/<a>,<b>,<c>
     * with up to 30 mints per call. Returns a map of mint → priceUsd for every
     * pair found; mints with no pair are simply absent from the map.
     *
     * Bypasses the 45s pair cache because the whole point of this call is a
     * fresh tick. Respects the rate-limiter so we cannot hammer DS into a 429.
     * If the rate-limit denies us, returns an empty map (the position monitor
     * will just keep its existing prices for one more cycle — no rug-escape
     * because lastPriceUpdate is not bumped on empty result).
     *
     * Used by BotService.openPositionTickLoop. Do NOT use this for scanner
     * intake — that path has its own caching and scoring needs.
     */
    /**
     * V5.0.7392 — price EXACT pools. The token register seals the pool a position
     * was bought from; this reads that pool and nothing else, so the "best pair"
     * guess (the source of the 283x wrong-pair marks) is never involved.
     * Returns pairAddress -> (baseMint, priceUsd). Up to 30 pools per call.
     */
    fun pairPriceFetch7392(pairAddresses: List<String>): Map<String, Pair<String, Double>> {
        val wanted = pairAddresses.map { it.trim() }.filter { it.length in 32..44 }.distinct()
        if (wanted.isEmpty()) return emptyMap()
        if (!RateLimiter.allowRequest("dexscreener")) return emptyMap()
        val url = "https://api.dexscreener.com/latest/dex/pairs/solana/${wanted.take(30).joinToString(",")}"
        val body = get(url) ?: return emptyMap()
        val out = HashMap<String, Pair<String, Double>>()
        try {
            val root = JSONObject(body)
            val arr = root.optJSONArray("pairs") ?: root.optJSONObject("pair")?.let { JSONArray().put(it) } ?: return emptyMap()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val pairAddr = p.optString("pairAddress", "").trim()
                val base = p.optJSONObject("baseToken")?.optString("address", "")?.trim().orEmpty()
                val px = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                if (pairAddr.isBlank() || base.isBlank() || !px.isFinite() || px <= 0.0) continue
                out[pairAddr] = base to px
            }
        } catch (_: Throwable) {}
        return out
    }

    /**
     * V5.0.8087 §P1.5 — why a held-mark batch came back empty. MARK_BATCH_EMPTY_6970 was logged
     * "cause=rate_limited_or_no_data" 447 times beside riskClockStale=445: the tick could not tell a
     * starved limiter (retry now) from a provider refusal (back off) from an unlisted token (go to
     * chain). An unknown quote is unknown, never zero liquidity; the cause now travels with the batch.
     */
    enum class BatchCause8087 { PRICED, LIMITER_REFUSED, PROVIDER_FAILED, NO_DATA, UNPARSEABLE }
    data class BatchResult8087(val prices: Map<String, Double>, val cause: BatchCause8087, val unlisted: List<String>)

    fun batchPriceFetch(mints: List<String>, slotWaitMs7948: Long = 0L): Map<String, Double> =
        batchPriceFetchTyped8087(mints, slotWaitMs7948).prices

    /** Read EVM horizon marks on the same rate-limited observation transport as Solana research. */
    internal fun researchMarks9085(chain: String,
                                    addresses: List<String>, waitMs: Long, minLiquidity: Double): Map<String, Double> {
        val ids = addresses.distinct().take(30)
        if (!com.lifecyclebot.engine.truth.ResearchAsset9085.validChain(chain) || ids.isEmpty() || !RateLimiter.waitForSlot("dexscreener", waitMs)) return emptyMap()
        val url = "https://api.dexscreener.com/tokens/v1/$chain/${ids.joinToString(",")}"
        val body = get8095(url, exit8095 = false) ?: return emptyMap()
        return com.lifecyclebot.engine.truth.ResearchAsset9085.poolMarks(body, chain, ids.toSet(), minLiquidity)
    }

    fun batchPriceFetchTyped8087(mints: List<String>, slotWaitMs7948: Long = 0L, heldMarkTraffic: Boolean = slotWaitMs7948 > 0L): BatchResult8087 {
        if (mints.isEmpty()) return BatchResult8087(emptyMap(), BatchCause8087.PRICED, emptyList())
        // V5.0.7948 — the held-mark batch (rapid stop-loss tick) waits briefly for
        // the shared 25 ms limiter slot instead of returning an empty batch whenever
        // any scanner call landed in the same instant (MARK_BATCH_EMPTY_6970=681).
        if (!RateLimiter.waitForSlot("dexscreener", slotWaitMs7948)) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARK_BATCH_LIMITER_REFUSED_7948") } catch (_: Throwable) {}
            return BatchResult8087(emptyMap(), BatchCause8087.LIMITER_REFUSED, emptyList())
        }

        // DS hard limit: 30 mints per request. Trim defensively.
        val take = mints.take(30).joinToString(",")
        val url  = "https://api.dexscreener.com/tokens/v1/solana/$take"
        // V5.0.8095 — the held-position batch (the only caller that waits for a slot) is exit traffic: a scanner 429 put
        // the shared "dexscreener" host in OUR lockout and the stop-loss marks came back empty on 1,948 of 2,297 ticks
        // (4abd6b13a, cause=PROVIDER_FAILED). Exit traffic is never refused by our own lockout (ExitHttpScope7314).
        val body = get8095(url, exit8095 = heldMarkTraffic) ?: return BatchResult8087(emptyMap(), BatchCause8087.PROVIDER_FAILED, emptyList())

        val out = HashMap<String, Double>(mints.size)
        val wanted8560 = mints.take(30).map { it.trim() }.toHashSet()
        val rows8560 = HashMap<String, MutableList<Pair<DexPools8285.PoolRow8285, JSONObject>>>(mints.size)
        val batchAtMs8169 = System.currentTimeMillis()
        try {
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val base = p.optJSONObject("baseToken") ?: continue
                val mint = base.optString("address", "") ?: continue
                if (mint.isBlank()) continue
                val priceUsd = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                if (priceUsd <= 0.0) continue
                // V5.0.7026 picked the mint's pool with the highest reported liquidity. V5.0.8560 — that is the wrong pool when
                // the coin also trades against a thin, overvalued token: DexScreener values such a pool's price AND its
                // liquidity through that token's USD price, so "deepest" chose the most overvalued pool (8559 paper: TREASURY /
                // QUALITY / CYCLIC marks +1,577..+2,188 %, OTHER@DEXSCREENER_BATCH unit breaks 421, 136 paper sells refused as
                // uncorroborated). Every pool row is collected; the price comes from the same chooser the lanes use
                // (DexPools8285.choose8285: the pool already in use, else the deepest SOL / stable-quoted pool).
                if (mint !in wanted8560) continue
                val row = DexPools8285.rowOf8285(p, batchAtMs8169) ?: continue
                DexPools8285.record8285(listOf(row))  // V5.0.8285 — every pool's identity kept
                rows8560.getOrPut(mint) { ArrayList(2) }.add(row to p)
            }
            for ((mint, list) in rows8560) {
                val pick = DexPools8285.choose8285(list.map { it.first }, DexPools8285.chosen8285(mint)) ?: continue
                out[mint] = pick.priceUsd
                val json = list.firstOrNull { it.first.pairAddress == pick.pairAddress }?.second ?: continue
                // V5.0.8169 — the same pair's flow (txns / priceChange / liquidity) was dropped after the price.
                try { com.lifecyclebot.engine.truth.PairFlow8169.note8169(mint, com.lifecyclebot.engine.truth.PairFlow8169.fromJson8169(json, batchAtMs8169)) } catch (_: Throwable) {}
                // V5.0.9016 — and so was the pool's type tag ("labels": CPMM / CLMM / DLMM / v2 ...).
                try { DexExtras9016.noteLabels9016(mint, json.optJSONArray("labels")) } catch (_: Throwable) {}
            }
        } catch (_: Exception) {
            // return whatever we have; a body that parsed to nothing is UNPARSEABLE, not "no such token"
            if (out.isEmpty()) return BatchResult8087(emptyMap(), BatchCause8087.UNPARSEABLE, emptyList())
        }

        // Mints the provider answered without a pair are unlisted there: the caller routes them
        // to chain/venue pricing at once instead of re-asking a provider that has no answer.
        val unlisted = mints.take(30).filter { it !in out }
        return BatchResult8087(out, if (out.isEmpty()) BatchCause8087.NO_DATA else BatchCause8087.PRICED, unlisted)
    }

    private fun get(url: String, host: String = "dexscreener"): String? = get8095(url, host, exit8095 = false)

    /**
     * V5.0.8285 — ordinary pair updates in batches: /tokens/v1/solana/{up to 30 mints} (keyless, ~300 req/min, one
     * limiter slot for 30 coins instead of 30). Every pool returned keeps its identity in [DexPools8285]; each mint's
     * flow is read from its deliberately chosen data pool ([DexPools8285.choose8285]: the pool already in use, else the
     * deepest SOL / stable-quoted pool) — never a blend of pools. The HTTP answer feeds the provider's own backoff
     * (ProviderLanes8285): a DexScreener cooldown never touches another provider. Nothing is inferred for a mint the
     * answer did not list.
     */
    fun batchPairs8285(mints: List<String>, nowMs: Long = System.currentTimeMillis()): BatchPairs8285 {
        val want = mints.map { it.trim() }.filter { it.length in 32..44 }.distinct().take(DexPools8285.BATCH_MAX_8285)
        if (want.isEmpty()) return BatchPairs8285(emptySet(), emptyList(), BatchCause8087.NO_DATA)
        val lanes = com.lifecyclebot.engine.ProviderLanes8285
        // V5.0.8287 — the lane waits briefly for the shared 25 ms limiter slot instead of being refused whenever any other
        // DexScreener call landed in the same instant (each refusal re-queued and counted every mint "throttled").
        if (lanes.cooling8285(lanes.DEX_8285, nowMs) || !RateLimiter.waitForSlot("dexscreener", BATCH_SLOT_WAIT_MS_8287))
            return BatchPairs8285(emptySet(), want, BatchCause8087.LIMITER_REFUSED)
        val code = IntArray(1)
        val body = get8095("https://api.dexscreener.com/tokens/v1/solana/${want.joinToString(",")}", exit8095 = false, code8285 = code, prio8287 = "NEAR")
        // V5.0.8287 — a local refusal (host budget / our own lockout) is not the provider's answer: it never climbs the
        // provider's backoff ladder (8286: our synthetic 503s escalated dexscreener to level=2, cooldowns=6).
        if (code[0] == SYNTHETIC_CODE_8287) return BatchPairs8285(emptySet(), want, BatchCause8087.LIMITER_REFUSED)
        try { lanes.noteResult8285(lanes.DEX_8285, code[0], nowMs) } catch (_: Throwable) {}
        if (body == null) return BatchPairs8285(emptySet(), want, BatchCause8087.PROVIDER_FAILED)
        val arr = try { JSONArray(body) } catch (_: Throwable) { return BatchPairs8285(emptySet(), want, BatchCause8087.UNPARSEABLE) }
        val rows = ArrayList<DexPools8285.PoolRow8285>()
        val json = HashMap<String, JSONObject>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val r = DexPools8285.rowOf8285(o, nowMs) ?: continue
            if (r.mint !in want) continue
            rows += r; json[r.pairAddress] = o
            // V5.0.8346 — every pair's creation time is a birth witness (a pump mint's own curve pair: the create event;
            // any other pool: a floor). This lane is the one pair read since 8285 and dropped it (MarketEvidence8346).
            try {
                val created8346 = o.optLong("pairCreatedAt", 0L)
                if (created8346 > 0L) {
                    com.lifecyclebot.engine.truth.AdmissionBirth8144.notePairCreated8169(r.mint, r.dexId, created8346)
                    com.lifecyclebot.engine.truth.MarketEvidence8346.notePairRowDated8346()
                }
            } catch (_: Throwable) {}
        }
        DexPools8285.record8285(rows)
        val prices8287 = HashMap<String, Double>()
        cacheBatchPairs8287(rows, json, nowMs, prices8287)
        val answered = HashSet<String>()
        val liquidity8460 = HashMap<String, Double>()
        for ((mint, mine) in rows.groupBy { it.mint }) {
            val pick = DexPools8285.choose8285(mine, DexPools8285.chosen8285(mint)) ?: continue
            val o = json[pick.pairAddress] ?: continue
            DexPools8285.markChosen8285(mint, pick.pairAddress)
            // V5.0.8285 FEATURE_ARRIVED_POOL_FLOW(mint)
            try { com.lifecyclebot.engine.truth.PairFlow8169.note8169(mint, com.lifecyclebot.engine.truth.PairFlow8169.fromJson8169(o, nowMs)) } catch (_: Throwable) {}
            try { DexExtras9016.noteLabels9016(mint, o.optJSONArray("labels")) } catch (_: Throwable) {}   // V5.0.9016
            if (pick.liquidityUsd.isFinite() && pick.liquidityUsd > 0.0) {
                // V5.0.8285 FEATURE_ARRIVED_LIQUIDITY(mint)
                DexPools8285.liquidityRows8285.incrementAndGet()
                // V5.0.8460 — and it reaches the token (DexBatchLane8287.applyLiquidity8460); a pump.fun curve's depth is its own account.
                if (!pick.dexId.equals("pumpfun", ignoreCase = true)) liquidity8460[mint] = pick.liquidityUsd
            }
            answered += mint
        }
        DexPools8285.batches8285.incrementAndGet()
        val unlisted = want.filter { it !in answered }
        return BatchPairs8285(answered, unlisted, if (answered.isEmpty()) BatchCause8087.NO_DATA else BatchCause8087.PRICED, prices8287, liquidity8460)
    }

    /**
     * V5.0.8285 — a batch answer: mints whose chosen pool's flow was recorded, mints not listed / not asked, and why.
     * V5.0.8287 — [prices8287]: each answered mint's best pair price (the price getBestPair would serve), for the mark refresh.
     */
    data class BatchPairs8285(
        val answered: Set<String>, val notAnswered: List<String>, val cause: BatchCause8087,
        val prices8287: Map<String, Double> = emptyMap(),
        /** V5.0.8460 — each answered mint's chosen pool liquidity (USD, observed; not for a pump.fun curve pair). */
        val liquidity8460: Map<String, Double> = emptyMap(),
    )

    /**
     * V5.0.8287 — the batch answer serves getBestPair too: each mint's best pair (the same score getBestPair ranks by) is
     * cached in the shared pair cache, so a single-mint lookup of a batched mint is answered without its own call.
     */
    private fun cacheBatchPairs8287(rows: List<DexPools8285.PoolRow8285>, json: Map<String, JSONObject>, nowMs: Long, prices: MutableMap<String, Double>) {
        for ((mint, mine) in rows.groupBy { it.mint }) {
            val best = mine.mapNotNull { json[it.pairAddress] }.maxByOrNull { scorePair(it) } ?: continue
            val pair = try { withHolders8128(parsePair(best), mint) } catch (_: Throwable) { null } ?: continue
            if (pair.candle.priceUsd.isFinite() && pair.candle.priceUsd > 0.0) prices[mint] = pair.candle.priceUsd
            pairCache["solana|$mint"] = CachedPair(pair, nowMs)
        }
    }

    /** V5.0.8287 — the shared host budget's class for a Solana mint's read: HELD / NEAR (decision) / BULK. */
    private fun prioHeader8287(mint: String): String = try {
        val p = com.lifecyclebot.engine.ProviderLanes8285.prioFor8285(mint)
        DexHostBudget8287.headerFor8287(p == com.lifecyclebot.engine.ProviderLanes8285.Prio8285.HELD,
            p == com.lifecyclebot.engine.ProviderLanes8285.Prio8285.NEAR_DECISION)
    } catch (_: Throwable) { "BULK" }

    /** V5.0.8095 — [get], optionally as exit traffic (never refused by our own ApiBackoff lockout). */
    private fun get8095(url: String, host: String = "dexscreener", exit8095: Boolean, code8285: IntArray? = null, prio8287: String = ""): String? = try {
        val req  = Request.Builder().url(url)
            .header("User-Agent", "lifecycle-bot-android/6.0")
            .apply { if (exit8095) header(ExitHttpScope7314.HEADER, "held-marks") }
            .apply { if (prio8287.isNotBlank()) header(DexHostBudget8287.PRIO_HEADER_8287, prio8287) }   // V5.0.8287 — host budget class
            .build()
        // V5.0.6495 — never bypass HealthAwareHttp/ApiBackoff with a raw retry.
        // V5.0.7771 — never materialise an unbounded provider body.
        com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = host).use { resp ->
            if (code8285 != null && code8285.isNotEmpty()) code8285[0] = resp.code   // V5.0.8285 — the provider's own backoff
            // V5.0.8287 — our own refusal (host budget, ApiBackoff / circuit lockout) is marked so no caller reads it as the provider's
            if (code8285 != null && code8285.isNotEmpty() && HostCircuitInterceptor.isSyntheticBlock(resp)) code8285[0] = SYNTHETIC_CODE_8287
            if (!resp.isSuccessful) return@use null
            val body = resp.body ?: return@use null
            val contentLength = body.contentLength()
            if (contentLength > MAX_DEXSCREENER_CONTENT_BYTES_7771) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEXSCREENER_RESPONSE_OVERSIZE_REFUSED_7771")
                    com.lifecyclebot.engine.ForensicLogger.lifecycle("DEXSCREENER_RESPONSE_OVERSIZE_REFUSED_7771", "host=$host bytes=$contentLength")
                } catch (_: Throwable) {}
                return@use null
            }
            val reader = body.charStream()
            val initial = if (contentLength in 1..MAX_DEXSCREENER_RESPONSE_CHARS_7771.toLong()) contentLength.toInt() else 16_384
            val out = StringBuilder(initial.coerceAtMost(MAX_DEXSCREENER_RESPONSE_CHARS_7771))
            val buf = CharArray(8_192)
            var total = 0
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_DEXSCREENER_RESPONSE_CHARS_7771) {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEXSCREENER_RESPONSE_STREAM_CAP_7771")
                        com.lifecyclebot.engine.ForensicLogger.lifecycle("DEXSCREENER_RESPONSE_STREAM_CAP_7771", "host=$host chars=$total")
                    } catch (_: Throwable) {}
                    return@use null
                }
                out.append(buf, 0, n)
            }
            out.toString()
        }
    } catch (e: Exception) { null }

    private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}

/**
 * V5.0.8285 — every DexScreener pool of a mint keeps its identity (pair address, dex, quote, liquidity, flow age), and
 * the pool a mint's flow is read from is chosen deliberately ([choose8285]) and kept stable: the pool already in use
 * while it is still listed with liquidity, else the deepest SOL / stable-quoted pool, else the deepest pool. Bounded.
 */
object DexPools8285 {
    const val BATCH_MAX_8285 = 30
    private const val MAX_MINTS_8285 = 2_000
    private const val WSOL_8285 = "So11111111111111111111111111111111111111112"
    private val STABLE_QUOTES_8285 = setOf(
        WSOL_8285,
        "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",   // USDC
        "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB",   // USDT
    )

    data class PoolRow8285(
        val mint: String, val pairAddress: String, val dexId: String, val quote: String,
        val liquidityUsd: Double, val volumeH24: Double, val priceUsd: Double, val atMs: Long,
    )

    private val pools = java.util.concurrent.ConcurrentHashMap<String, Map<String, PoolRow8285>>()
    private val chosen = java.util.concurrent.ConcurrentHashMap<String, String>()
    val batches8285 = java.util.concurrent.atomic.AtomicLong(0L)
    val liquidityRows8285 = java.util.concurrent.atomic.AtomicLong(0L)
    private val switches8285 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: one DexScreener pair object as a pool row (null without a Solana base mint, a pair address or a price). */
    fun rowOf8285(p: JSONObject, atMs: Long): PoolRow8285? {
        val chain = p.optString("chainId", "")
        if (chain.isNotBlank() && !chain.equals("solana", true)) return null
        val mint = p.optJSONObject("baseToken")?.optString("address", "")?.trim().orEmpty()
        val pair = p.optString("pairAddress", "").trim()
        val px = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
        if (mint.isBlank() || pair.isBlank() || !px.isFinite() || px <= 0.0) return null
        val liq = p.optJSONObject("liquidity")?.takeIf { it.has("usd") }?.optDouble("usd", Double.NaN) ?: Double.NaN
        return PoolRow8285(
            mint, pair, p.optString("dexId", ""), p.optJSONObject("quoteToken")?.optString("address", "")?.trim().orEmpty(),
            liq, p.optJSONObject("volume")?.optDouble("h24", 0.0) ?: 0.0, px, atMs,
        )
    }

    /**
     * Pure: the data pool among [rows] (one mint's pools). [preferred] — the pool already in use — stays while listed with
     * liquidity (a stable identity, no flapping between pools); else the deepest SOL / stable-quoted pool (ties by 24 h
     * volume); else the deepest pool. Null for no rows.
     */
    fun choose8285(rows: List<PoolRow8285>, preferred: String?): PoolRow8285? {
        if (rows.isEmpty()) return null
        if (!preferred.isNullOrBlank()) rows.firstOrNull { it.pairAddress == preferred && it.liquidityUsd.isFinite() && it.liquidityUsd > 0.0 }?.let { return it }
        val depth = compareBy<PoolRow8285>({ if (it.liquidityUsd.isFinite()) it.liquidityUsd else -1.0 }, { it.volumeH24 })
        return rows.filter { it.quote in STABLE_QUOTES_8285 }.maxWithOrNull(depth) ?: rows.maxWithOrNull(depth)
    }

    fun record8285(rows: List<PoolRow8285>) {
        // V5.0.8307 — a PumpSwap pool's base mint, observed: its swaps on the chain stream can reach that mint's tape.
        for (r in rows) if (r.dexId.equals("pumpswap", ignoreCase = true)) try { PumpSwapTape8307.notePoolMint8307(r.pairAddress, r.mint) } catch (_: Throwable) {}
        for ((mint, mine) in rows.groupBy { it.mint }) {
            pools.merge(mint, mine.associateBy { it.pairAddress }) { old, new -> old + new }
        }
        if (pools.size > MAX_MINTS_8285) {
            val drop = pools.entries.sortedBy { e -> e.value.values.maxOfOrNull { it.atMs } ?: 0L }.take(MAX_MINTS_8285 / 10)
            for (e in drop) { pools.remove(e.key); chosen.remove(e.key) }
        }
    }

    fun chosen8285(mint: String): String? = chosen[mint]

    fun markChosen8285(mint: String, pair: String) {
        val prior = chosen.put(mint, pair)
        try { com.lifecyclebot.engine.market.PocketRecovery8961.poolAvailable(mint, pair, System.currentTimeMillis()) } catch (_: Throwable) {}
        if (prior != null && prior != pair) switches8285.incrementAndGet()
        if (chosen.size > MAX_MINTS_8285) chosen.keys.retainAll(pools.keys)  // V5.0.8289 — a chosen pool only for a mint still held
    }

    /** V5.0.8289 — memory census: mints, pool rows (~420 B each: pair / quote / mint / dex strings + row), chosen keys. */
    fun mintCount8289(): Int = pools.size
    internal fun chosenCount8289(): Int = chosen.size
    fun estBytes8289(): Long = pools.values.sumOf { it.size } * 420L + chosen.size * 200L + pools.size * 96L

    /** V5.0.8289 — pressure trim: rows not refreshed for [staleMs] (and mints left with none) go; chosen follows pools. */
    fun trim8289(staleMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val before = pools.size
        pools.entries.removeIf { e -> e.value.values.all { nowMs - it.atMs > staleMs } }
        chosen.keys.retainAll(pools.keys)
        return (before - pools.size).coerceAtLeast(0)
    }

    /** The data pool for [mint] now ([hint] = a pool the caller already trades / reads), or null when none is known. */
    fun dataPool8285(mint: String, hint: String = ""): PoolRow8285? =
        choose8285(pools[mint]?.values?.toList().orEmpty(), hint.ifBlank { chosen[mint] })

    fun poolsOf8285(mint: String): List<PoolRow8285> = pools[mint]?.values?.toList().orEmpty()

    fun statusLine8285(): String =
        "dexPools8285[mints=${pools.size} chosen=${chosen.size} batches=${batches8285.get()} liqRows=${liquidityRows8285.get()} switches=${switches8285.get()}]"

    internal fun resetForTests8285() { pools.clear(); chosen.clear(); batches8285.set(0L); liquidityRows8285.set(0L); switches8285.set(0L) }
}
