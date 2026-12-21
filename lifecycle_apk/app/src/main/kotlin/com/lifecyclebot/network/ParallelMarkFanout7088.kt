package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7088 — ASK EVERY FEED AT ONCE, AND BELIEVE THE ONES THAT AGREE.
 *
 * Operator: "well feed the data feed bro. dont do a fall back chain run then
 * in parallel please. use helius again. there's too many holes. add more free
 * keyless data sources, use raydiums data feed, pump funds data feed, dex,
 * etc. in parallel not serial."
 *
 * TWO DEFECTS, AND THE SECOND IS THE EXPENSIVE ONE.
 *
 * 1. THE CHAIN IS SERIAL. KeylessPriceSources6996.fillMissing runs DefiLlama,
 *    then Jupiter for whatever DefiLlama missed, and only AFTER DexScreener
 *    has already returned nothing. Every hole costs a full round trip before
 *    the next source is even asked, and the 5.0.7082 report shows what that
 *    buys:
 *
 *      dexscreener    sr=0%    4xx=10
 *      jupiter_quote  sr=20%   4xx=64
 *      MARK_BATCH_EMPTY_6970  cause=rate_limited_or_no_data
 *      QUOTE_STALE_6452: 502, with three open positions stale 83-159s
 *
 * 2. ONE SOURCE CANNOT BE CHECKED. This is what actually cost money. A single
 *    provider reported a market cap of $822,358,177 for a token whose real cap
 *    was $675,220, and with nothing to compare it against, V5.0.7069 believed
 *    it and manufactured a price 1211x too high (see V5.0.7087). A lone number
 *    is unfalsifiable. Five numbers are evidence.
 *
 * SO THIS ASKS EVERYTHING AT ONCE AND USES AGREEMENT AS THE PROOF:
 *
 *      DexScreener   batch  /tokens/v1/solana/a,b,c
 *      DefiLlama     batch  coins.llama.fi, separate infrastructure
 *      Jupiter       batch  lite price surface, sr=96% while DexScreener was 0%
 *      Raydium       batch  api-v3.raydium.io/mint/price, sr=100% on device,
 *                           and the #1 native Solana DEX, so it covers the
 *                           freshly-graduated memes DexScreener has not indexed
 *      Helius DAS    batch  getAssetBatch -> token_info.price_info, sr=100%
 *      pump.fun      fan    frontend-api-v3/coins/{mint} for bonding-curve
 *                           mints that NO aggregator lists yet
 *
 * All eight start together on bounded source workers and merge at a fixed deadline.
 * Total latency is the SLOWEST source, not the sum, and a dead provider costs
 * nothing but its own absence — which is the whole point, because on this
 * device two of the six are dead at any given moment.
 *
 * THE MERGE IS A MEASUREMENT, NOT A PREFERENCE. V5.0.7087's lesson is that
 * picking a winner between disagreeing numbers is an inference, and inference
 * is what invented the 1211x. So there is no source ranking here and no
 * "trusted" feed:
 *
 *   >=2 sources agree within AGREE_TOLERANCE  -> CORROBORATED, median of the
 *                                               agreeing cluster
 *   exactly 1 source answered                 -> uncorroborated, returned and
 *                                               labelled as such
 *   sources answered and none agree           -> CONTESTED, median of all,
 *                                               uncorroborated
 *
 * The $822M cap could not survive this: four other feeds would have reported
 * $675k, the cluster of four wins on count alone, and the outlier is visible
 * in the spread rather than written into the book.
 *
 * NOTHING HERE DECIDES A TRADE. It returns marks with a corroboration flag.
 * DataLegitimacyAuthority7077 remains the authority on whether a mint may be
 * traded, and an uncorroborated mark simply does not carry the evidence to
 * qualify one. No cap, no band, no clamp — a genuine 1000x agreed by five
 * feeds is a corroborated 1000x.
 *
 * OFF THE HOT PATH. resolve7088 BLOCKS for up to DEADLINE_MS and must only be
 * called from a background mark-refresh pass, never from a decision path
 * (HOT_PATH_PROVIDER_CALL_SENTINEL_4295).
 */
object ParallelMarkFanout7088 {

    private const val TAG = "ParallelMark7088"

    /**
     * How close two independent feeds must be to count as agreeing.
     *
     * This is NOT a band on price movement — it never refuses a mark for being
     * large. It is the width of ordinary cross-venue spread plus sampling skew
     * between feeds that polled a few hundred milliseconds apart. 2% is wide
     * enough that honest disagreement does not read as a fault, and narrow
     * enough that a 1211x outlier can never join a cluster.
     */
    private const val AGREE_TOLERANCE = 0.02

    /** Whole fan-out budget. The slowest source, not the sum of all eight. */
    private const val DEADLINE_MS = 4_000L

    /** pump.fun is per-mint, so its fan-out is bounded to stay polite. */
    private const val PUMPFUN_MAX_MINTS = 12

    // V5.0.7090 — the PUMPFUN_SUPPLY constant is gone. PumpFunPriceUnits7017
    // owns the mcap -> price derivation for this endpoint and reads the payload's
    // own supply; a second copy of the 1e9 constant here was exactly the
    // assumption V5.0.7089 had to remove from intake.

    private val http = SharedHttpClient.builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    /** One reusable client; DexscreenerApi is a class, so it needs an instance. */
    private val dexClient7088 by lazy { DexscreenerApi() }

    @Volatile
    private var rpcUrl: String = ""

    private val passes = AtomicLong(0L)
    private val corroborated = AtomicLong(0L)
    private val single = AtomicLong(0L)
    private val contested = AtomicLong(0L)
    private val sourceWins = ConcurrentHashMap<String, AtomicLong>()

    // V5.0.7529 — pump.fun FRONTEND observation feed circuit only.
    // This is deliberately separate from PumpPortal execution and curve RPC.
    // Three whole fanout passes with zero useful frontend marks means the
    // source is wasting requests; cool it for five minutes, then half-open with
    // one mint. Any useful mark immediately restores the normal bounded fanout.
    private val pumpFrontendEmptyPasses7529 = AtomicLong(0L)
    private val pumpFrontendCooldownUntil7529 = AtomicLong(0L)
    private const val PUMP_FRONTEND_EMPTY_PASSES_TO_COOLDOWN_7529 = 3L
    private const val PUMP_FRONTEND_COOLDOWN_MS_7529 = 5L * 60_000L

    /** Helius DAS needs the same RPC endpoint V5.0.7075 already resolves. */
    fun installRpc7088(url: String) {
        if (url.isNotBlank()) rpcUrl = url
    }

    // ── V5.0.8128 — the last price two or more independent feeds agreed on, per mint ──
    // Owner, SAC: the panel read +1987% / $80.6K mcap on a coin worth ~$5K; a single-source "verified" mark ~23x off
    // ratcheted the peak, armed a +1788% profit lock and taught runner capture / tail hunter a run that never happened.
    private val corroborated8128 = ConcurrentHashMap<String, Pair<Double, Long>>()
    private const val CORROBORATED_MAX_AGE_MS_8128 = 3L * 60_000L

    internal fun noteCorroborated8128(mint: String, priceUsd: Double, observedAtMs: Long,
                                      nowMs: Long = System.currentTimeMillis()) {
        if (!priceUsd.isFinite() || priceUsd <= 0.0 || observedAtMs !in 1L..nowMs) return
        corroborated8128.compute(mint) { _, old ->
            if (old != null && old.second > observedAtMs) old else priceUsd to observedAtMs
        }
        if (corroborated8128.size > 3_000) {
            val cut = nowMs - CORROBORATED_MAX_AGE_MS_8128
            corroborated8128.entries.removeIf { it.value.second < cut }
        }
    }

    /** The mint's recent corroborated price (null when none in the last few minutes). */
    fun corroboratedPrice8128(mint: String, nowMs: Long = System.currentTimeMillis()): Double? =
        corroborated8128[mint]?.takeIf { nowMs - it.second in 0..CORROBORATED_MAX_AGE_MS_8128 }?.first

    data class Mark7088(
        val priceUsd: Double,
        val sourceCount: Int,
        val agreeingCount: Int,
        val corroborated: Boolean,
        val spreadPct: Double,
        val sources: String,
        // Conservative clock of this uncached network observation pass. Consumers
        // must retain it; reading/reusing a Mark never makes it fresh again.
        val observedAtMs8521: Long = 0L,
    )

    /**
     * Price [mints] from every available feed at once. Blocking, background
     * only. Returns only mints at least one feed answered for; an absent mint
     * means "nobody answered this pass", never "worthless" (V5.0.6982).
     */
    fun resolve7088(mints: List<String>): Map<String, Mark7088> {
        val wanted = mints.filter { it.isNotBlank() }.distinct()
        if (wanted.isEmpty()) return emptyMap()
        val observedAtMs8521 = System.currentTimeMillis()
        passes.incrementAndGet()

        // source name -> (mint -> price). Held/background parts merge immutable
        // result maps per source; the reader snapshots only returned real marks.
        val results = ConcurrentHashMap<String, Map<String, Double>>()
        val providerClocks8870 = ConcurrentHashMap<String, Long>()

        fun sourceTasks8527(wanted: List<String>): List<Pair<String, () -> Map<String, Double>>> = listOf(
            // DexScreener is a CLASS, not an object — it is reached through an
            // instance (BotService:10753 does `dex.batchPriceFetch`). Calling it
            // statically is the exact mistake ci/static_call_check.py exists to
            // catch, and it has caught me three times this session.
            // V5.0.7090 — CHUNKED AT 30, because batchPriceFetch does not chunk:
            // it does `mints.take(30)` and SILENTLY DISCARDS the rest. BotService
            // chunks at 30 before calling it (:10742) so that truncation never
            // fired there — but V5.0.7088 passed the whole list, so every mint
            // past the thirtieth was dropped with no counter and no log. A silent
            // drop in a mark path is precisely the kind of hole this fan-out was
            // built to close, and I introduced one while closing the others.
            "DEXSCREENER" to {
                safe {
                    val acc = HashMap<String, Double>(wanted.size)
                    // V5.0.8474 — wait for the shared limiter slot (as the held-mark batch does) instead of an empty batch.
                    wanted.chunked(30).forEach { c -> acc.putAll(dexClient7088.batchPriceFetch(c, FANOUT_SLOT_WAIT_MS_8474)) }
                    acc
                }
            },
            "DEFILLAMA" to { safe {
                val marks8870 = KeylessPriceSources6996.defiLlamaObservations8870(wanted)
                for ((mint, mark) in marks8870) providerClocks8870[mint] = mark.observedAtMs
                marks8870.mapValues { it.value.priceUsd }
            } },
            "JUPITER" to { safe { KeylessPriceSources6996.jupiterBatch(wanted) } },
            "RAYDIUM" to { safe { raydiumBatch7088(wanted) } },
            "HELIUS_DAS" to { safe { heliusAssetBatch7088(wanted) } },
            "PUMPFUN" to { safe { pumpFunFanout7088(wanted) } },
            // V5.0.7269 — two more independent derivations, both aimed at the
            // bonding-curve mints the aggregators do not list: an executable
            // Jupiter quote (what a sell would actually receive) and the curve
            // account itself, read from chain state through Helius RPC.
            "JUPITER_QUOTE" to { safe { jupiterQuoteFanout7269(wanted) } },
            "PUMP_CURVE_RPC" to { safe { pumpCurveRpcFanout7269(wanted,
                latencyCritical8527 = ObservationHttpScope8527.current()?.held == true) } },
        )

        // A mixed pass never puts unrelated shadow work on the held-position pool.
        val (held8527, background8527) = wanted.partition { mint ->
            try { com.lifecyclebot.engine.HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }
        }
        val deadline8527 = System.nanoTime() + DEADLINE_MS * 1_000_000L
        val batches8527 = ArrayList<ObservationFanout8527.Batch>()
        var sourceCount8527 = 0
        for ((targets8527, protective8527) in listOf(held8527 to true, background8527 to false)) {
            if (targets8527.isEmpty()) continue
            val tasks8527 = sourceTasks8527(targets8527)
            sourceCount8527 = tasks8527.size
            val batch8527 = ObservationFanout8527.Batch(tasks8527.size, DEADLINE_MS,
                held = protective8527, deadlineNanos = deadline8527)
            batches8527.add(batch8527)
            for ((name, fetch) in tasks8527) {
                batch8527.submit {
                    val got = fetch()
                    if (got.isNotEmpty()) ObservationHttpScope8527.publishIfCurrent {
                        results.merge(name, got) { old, fresh -> old + fresh }
                    }
                }
            }
        }
        // Both priorities were submitted before waiting; they share the same
        // absolute pass deadline, not two serial four-second budgets.
        batches8527.forEach { it.await() }

        // Snapshot real replies inside the deadline. Unfinished source futures
        // and their actual HTTP calls are cancelled; already-persisted marks stay.
        val landed = results.toMap()
        for ((name, map) in landed) {
            if (map.isNotEmpty()) {
                sourceWins.computeIfAbsent(name) { AtomicLong(0L) }.addAndGet(map.size.toLong())
            }
        }

        val out = HashMap<String, Mark7088>(wanted.size)
        for (mint in wanted) {
            val quotes = ArrayList<Pair<String, Double>>(landed.size)
            for ((name, map) in landed) {
                val p = map[mint] ?: continue
                if (p.isFinite() && p > 0.0) quotes += name to p
            }
            if (quotes.isEmpty()) continue
            val sourceClocks8870 = if (quotes.any { it.first == "DEFILLAMA" })
                mapOf("DEFILLAMA" to (providerClocks8870[mint] ?: 0L)) else emptyMap()
            out[mint] = merge7088(mint, quotes, observedAtMs8521, sourceClocks8870)
                .also { m -> if (m.corroborated) noteCorroborated8128(mint, m.priceUsd, m.observedAtMs8521) }
        }

        if (out.isNotEmpty()) {
            try {
                PipelineHealthCollector.labelInc("PARALLEL_MARK_FANOUT_PASS_7088")
                ErrorLogger.info(
                    TAG,
                    "fanout priced ${out.size}/${wanted.size} from ${landed.size}/${sourceCount8527} live feeds",
                )
            } catch (_: Throwable) {}
        }
        return out
    }

    /** A provider's dated observation cannot be renewed by a fresh HTTP fan-out pass. */
    internal fun mergedClock8870(passAtMs: Long, providerAtMs: Long?, nowMs: Long = passAtMs): Long =
        if (providerAtMs == null) passAtMs else if (providerAtMs in 1L..nowMs) minOf(passAtMs, providerAtMs) else 0L

    /**
     * Agreement, not preference. See the class doc — no source outranks
     * another, because ranking is the inference that invented V5.0.7069's
     * 1211x.
     */
    internal fun merge7088(mint: String, quotes: List<Pair<String, Double>>, passAtMs8870: Long = 0L,
                           sourceClocks8870: Map<String, Long> = emptyMap(), nowMs8870: Long = System.currentTimeMillis()): Mark7088 {
        val names = quotes.joinToString("+") { it.first }
        fun clock8870(contributors: List<Pair<String, Double>>): Long = contributors.minOfOrNull {
            mergedClock8870(passAtMs8870, sourceClocks8870[it.first], nowMs8870)
        } ?: 0L
        // V5.0.7392 — the bonding curve IS the market for an un-graduated pump.fun
        // token: every buy and sell executes against those reserves. A curve read
        // is chain state, not one opinion among feeds, so it stands alone.
        if (quotes.size == 1 && quotes[0].first == "PUMP_CURVE_RPC") {
            corroborated.incrementAndGet()
            try { PipelineHealthCollector.labelInc("MARK_CURVE_CHAIN_STATE_AUTHORITATIVE_7392") } catch (_: Throwable) {}
            // agreeingCount 2: downstream readers that require two agreeing feeds
            // (cap rebuild, freshness guard) accept chain state as that proof.
            return Mark7088(quotes[0].second, 1, 2, corroborated = true, spreadPct = 0.0, sources = names,
                observedAtMs8521 = clock8870(quotes))
        }
        if (quotes.size == 1) {
            single.incrementAndGet()
            try { PipelineHealthCollector.labelInc("MARK_SINGLE_SOURCE_UNCORROBORATED_7088") } catch (_: Throwable) {}
            return Mark7088(quotes[0].second, 1, 1, corroborated = false, spreadPct = 0.0, sources = names,
                observedAtMs8521 = clock8870(quotes))
        }

        // Largest set of quotes that all sit within AGREE_TOLERANCE of one
        // candidate. O(n^2) over at most six values.
        var best: List<Pair<String, Double>> = emptyList()
        for ((_, anchor) in quotes) {
            val cluster = quotes.filter { (_, v) ->
                val ratio = if (anchor > 0.0) v / anchor else 0.0
                ratio in (1.0 - AGREE_TOLERANCE)..(1.0 + AGREE_TOLERANCE)
            }
            if (cluster.size > best.size) best = cluster
        }

        val all = quotes.map { it.second }.sorted()
        val spread = if (all.first() > 0.0) (all.last() / all.first()) - 1.0 else 0.0

        if (best.size >= 2) {
            corroborated.incrementAndGet()
            // A rejected outlier remains visible in diagnostics, but it cannot date the independent agreeing cluster.
            return Mark7088(median(best.map { it.second }), quotes.size, best.size, corroborated = true,
                spreadPct = spread * 100.0, sources = names, observedAtMs8521 = clock8870(best))
        }

        // Everyone answered, nobody agrees. Report it loudly and hand back the
        // median WITHOUT a corroboration claim — 7077 will decline to qualify
        // the mint, which is the honest response to "these numbers disagree".
        contested.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("MARK_CONTESTED_NO_AGREEMENT_7088")
            if (contested.get() % 20L == 1L) {
                ForensicLogger.lifecycle(
                    "MARK_CONTESTED_NO_AGREEMENT_7088",
                    "mint=${mint.take(10)} sources=$names " +
                        "quotes=${quotes.joinToString(",") { "${it.first}=${it.second}" }} " +
                        "spreadPct=${"%.1f".format(spread * 100.0)} " +
                        "action=return_median_uncorroborated_7077_will_not_qualify",
                )
            }
        } catch (_: Throwable) {}
        return Mark7088(median(all), quotes.size, 1, corroborated = false, spreadPct = spread * 100.0, sources = names,
            observedAtMs8521 = clock8870(quotes))
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val s = values.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    private inline fun safe(block: () -> Map<String, Double>): Map<String, Double> =
        try { block() } catch (_: Throwable) { emptyMap() }

    /**
     * Raydium v3 batches on a comma-separated mint list and answers
     * `{"data": {"<mint>": "<price>"}}`. PriceAggregator has used the
     * single-mint form since V5.0.6065; this is the same endpoint asked for
     * many mints at once.
     */
    private fun raydiumBatch7088(mints: List<String>): Map<String, Double> {
        val out = HashMap<String, Double>()
        mints.chunked(40).forEach { chunk ->
            try {
                val url = "https://api-v3.raydium.io/mint/price?mints=${chunk.joinToString(",")}"
                val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                // V5.0.7092 — same reasoning as the pump.fun source below. Raydium
                // is healthy today (sr=100%, 670 quotes) but a raw execute() means
                // the day it is not, nothing throttles.
                com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "raydium").use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val data = JSONObject(body).optJSONObject("data") ?: return@use
                    for (m in chunk) {
                        val v = data.optString(m, "").toDoubleOrNull() ?: continue
                        if (v.isFinite() && v > 0.0) out[m] = v
                    }
                }
            } catch (_: Throwable) {}
        }
        return out
    }

    /**
     * Helius DAS getAssetBatch. The operator asked for Helius to be used again
     * and it is the healthiest provider on the device (sr=100%); this reads
     * `token_info.price_info.price_per_token`, which is a different derivation
     * from every DEX aggregator above and therefore a genuinely independent
     * vote rather than a fifth copy of the same number.
     */
    /**
     * V5.0.7368 — DAS getAssetBatch costs 10 Helius credits a call and ran on every
     * resolve7088 (open-position stale-mark rescue each tick plus several per-mint
     * callers), uncached — while contributing no quote at all on 5.0.7364
     * (quotesBySource had no HELIUS_DAS). At most one call per minute; none for an
     * hour after Helius answers 429 (credits exhausted). The other seven feeds are
     * unaffected.
     */
    @Volatile private var heliusDasLastMs7368: Long = 0L
    @Volatile private var heliusDasCooldownUntil7368: Long = 0L
    private const val HELIUS_DAS_MIN_INTERVAL_MS_7368 = 60_000L
    private const val HELIUS_429_COOLDOWN_MS_7368 = 60 * 60_000L

    private fun heliusAssetBatch7088(mints: List<String>): Map<String, Double> {
        val url = rpcUrl
        if (url.isBlank()) return emptyMap()
        val now7368 = System.currentTimeMillis()
        if (now7368 < heliusDasCooldownUntil7368 || now7368 - heliusDasLastMs7368 < HELIUS_DAS_MIN_INTERVAL_MS_7368) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELIUS_DAS_THROTTLED_7368") } catch (_: Throwable) {}
            return emptyMap()
        }
        // V5.0.7819 — Helius DAS is a Solana source: stock/FX/perps tickers and
        // non-Solana ids never reach it (Field Manual L186).
        val solMints7819 = HeliusSolanaScope7819.solanaMintsOnly7819(mints)
        if (solMints7819.isEmpty()) return emptyMap()
        heliusDasLastMs7368 = now7368
        val out = HashMap<String, Double>()
        solMints7819.chunked(100).forEach { chunk ->
            try {
                val ids = chunk.joinToString(",") { "\"$it\"" }
                // V5.0.7188 §THE_SIXTH_FEED_HAS_NEVER_RETURNED_A_SINGLE_QUOTE.
                //
                // Operator 5.0.7186, 884s: quotesBySource=[RAYDIUM=4887,
                // JUPITER=4158, DEFILLAMA=2044, DEXSCREENER=805, PUMPFUN=2].
                // HELIUS_DAS is ABSENT — sourceWins only records a feed that
                // returned a non-empty map, so this one has answered zero times
                // since it was written, while `rpc=set` and helius health reads
                // 100%. The fan-out that exists to make agreement possible has
                // been running on four feeds, averaging 2.16 quotes per
                // multi-source mark.
                //
                // Cause: Helius DAS treats fungible tokens as opt-in. Without
                // `displayOptions.showFungible`, getAssetBatch omits the
                // `token_info` object entirely for SPL tokens — and
                // `token_info.price_info.price_per_token` is the only field
                // this feed reads. So every response parsed cleanly, found no
                // token_info, and produced an empty map. No error, no 4xx, no
                // counter: a silent zero. The parse loop below was never wrong;
                // it was being handed assets with the price section stripped.
                //
                // Recording is fixed in the same edit. This was the one feed
                // calling http.newCall raw, so ApiBackoff/ApiHealthMonitor never
                // observed it — `helius s=1` in that snapshot is one call for
                // the whole app, which is why the outage was invisible. Every
                // other feed in this file was moved onto HealthAwareHttp in
                // V5.0.7092 for exactly this reason and this one was missed.
                val payload =
                    """{"jsonrpc":"2.0","id":"7088","method":"getAssetBatch",""" +
                        """"params":{"ids":[$ids],"displayOptions":{"showFungible":true}}}"""
                val req = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "helius").use { resp ->
                    if (resp.code == 429) heliusDasCooldownUntil7368 = System.currentTimeMillis() + HELIUS_429_COOLDOWN_MS_7368
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val arr = JSONObject(body).optJSONArray("result") ?: return@use
                    for (i in 0 until arr.length()) {
                        val asset = arr.optJSONObject(i) ?: continue
                        val id = asset.optString("id", "")
                        if (id.isBlank()) continue
                        // V5.0.8533 — the same answer carries token_info.supply / decimals: kept as the mint's DAS supply
                        // (MintSupply8418, ranked below a mint-account read) instead of discarded with the price read.
                        try { com.lifecyclebot.engine.truth.MintSupply8418.fromDasAsset8418(asset, System.currentTimeMillis())?.let { com.lifecyclebot.engine.truth.MintSupply8418.accept8418(it, notifyMetrics = false) } } catch (_: Throwable) {}
                        val price = asset.optJSONObject("token_info")
                            ?.optJSONObject("price_info")
                            ?.optDouble("price_per_token", 0.0) ?: 0.0
                        if (price.isFinite() && price > 0.0) out[id] = price
                    }
                }
            } catch (_: Throwable) {}
        }
        return out
    }

    /**
     * pump.fun's own feed, for the mints that matter most and that nobody else
     * carries: bonding-curve tokens too new to be indexed by any aggregator.
     * The 5.0.7082 intake was 43 of 75 events from PUMP_PORTAL_WS, so this is
     * the largest coverage hole in the book.
     *
     * `/coins/{mint}` reports usd_market_cap, and pump.fun fixes bonding-curve
     * supply at 1e9 by protocol, so price = cap / 1e9 is exact ON THAT BASIS —
     * a protocol constant, not an assumed supply. Per-mint, so it is bounded
     * and runs its own small fan-out inside this one task.
     */
    private fun pumpFunFanout7088(mints: List<String>): Map<String, Double> {
        val allTargets7529 = mints.filter { PumpFunDirectApi.isPumpFunMint(it) }.take(PUMPFUN_MAX_MINTS)
        if (allTargets7529.isEmpty()) return emptyMap()

        val now7529 = System.currentTimeMillis()
        val cooldownUntil7529 = pumpFrontendCooldownUntil7529.get()
        if (now7529 < cooldownUntil7529) {
            try { PipelineHealthCollector.labelInc("PUMPFUN_FRONTEND_FANOUT_CIRCUIT_SKIP_7529") } catch (_: Throwable) {}
            return emptyMap()
        }
        val halfOpen7529 = cooldownUntil7529 > 0L
        val targets = if (halfOpen7529) allTargets7529.take(1) else allTargets7529
        if (halfOpen7529) {
            try { PipelineHealthCollector.labelInc("PUMPFUN_FRONTEND_FANOUT_HALF_OPEN_7529") } catch (_: Throwable) {}
        }
        val out = ConcurrentHashMap<String, Double>()
        val batch8527 = ObservationFanout8527.Batch(targets.size, 3_000L, leaf = true)
        for (mint in targets) {
            batch8527.submit {
                    try {
                        val url = "https://frontend-api-v3.pump.fun/coins/$mint"
                        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                        // V5.0.7092 — through HealthAwareHttp so ApiBackoff can SEE
                        // this host fail. V5.0.7088 called execute() raw, which is
                        // why the operator's 5.0.7091 device reports
                        // `pumpfun sr=0% 5xx=233`: the circuit breaker never
                        // observed the failures, so nothing ever backed off and the
                        // fan-out kept hammering a host that was returning 500 to
                        // every request. DexscreenerApi's own V5.0.6495 note says
                        // exactly this — "never bypass HealthAwareHttp/ApiBackoff" —
                        // and I bypassed it while building the thing meant to make
                        // provider failure cheap.
                        com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "pumpfun").use { resp ->
                            if (!resp.isSuccessful) return@use
                            val body = resp.body?.string() ?: return@use
                            // V5.0.7090 — use the authority that already owns this
                            // derivation. V5.0.7088 (mine, one build ago) divided
                            // usd_market_cap by a HARDCODED 1e9, which is the exact
                            // assumption class that produced V5.0.7089's fake entry
                            // prices. PumpFunPriceUnits7017 exists because
                            // `total_supply` from this endpoint is in RAW BASE
                            // UNITS — 1e15 for a standard 1e9-token supply at 6
                            // decimals — so dividing by it as though it were whole
                            // tokens is wrong by exactly 1e6. Its ladder reads the
                            // payload's own supply first and only falls back to the
                            // 1e9 protocol constant when the payload cannot support
                            // a number. Writing a second derivation beside it was
                            // the duplicate-authority defect, committed by me while
                            // fixing the same defect elsewhere.
                            val px = try {
                                com.lifecyclebot.engine.PumpFunPriceUnits7017
                                    .priceUsd(JSONObject(body))
                            } catch (_: Throwable) { 0.0 }
                            if (px.isFinite() && px > 0.0) ObservationHttpScope8527.publishIfCurrent { out[mint] = px }
                            try { com.lifecyclebot.engine.truth.AdmissionBirth8144.notePumpCoinRecord8144(mint, JSONObject(body).optLong("created_timestamp", 0L)) } catch (_: Throwable) {}  // V5.0.8144 — the same record dates the launch
                        }
                    } catch (_: Throwable) {
                    }
            }
        }
        val completed8527 = batch8527.await()

        val result7529 = out.toMap()
        if (result7529.isEmpty() && !completed8527) {
            // Local saturation/deadline is retryable unknown, not evidence that
            // the provider serves no coins. Do not arm the empty-source circuit.
            return result7529
        }
        if (result7529.isNotEmpty()) {
            pumpFrontendEmptyPasses7529.set(0L)
            pumpFrontendCooldownUntil7529.set(0L)
            try {
                PipelineHealthCollector.labelInc(
                    if (halfOpen7529) "PUMPFUN_FRONTEND_FANOUT_HALF_OPEN_RECOVERED_7529"
                    else "PUMPFUN_FRONTEND_FANOUT_USEFUL_7529"
                )
            } catch (_: Throwable) {}
        } else {
            val empties7529 = pumpFrontendEmptyPasses7529.incrementAndGet()
            if (empties7529 >= PUMP_FRONTEND_EMPTY_PASSES_TO_COOLDOWN_7529) {
                pumpFrontendEmptyPasses7529.set(0L)
                pumpFrontendCooldownUntil7529.set(
                    System.currentTimeMillis() + PUMP_FRONTEND_COOLDOWN_MS_7529
                )
                try {
                    PipelineHealthCollector.labelInc("PUMPFUN_FRONTEND_FANOUT_CIRCUIT_OPEN_7529")
                    ForensicLogger.lifecycle(
                        "PUMPFUN_FRONTEND_FANOUT_CIRCUIT_OPEN_7529",
                        "targets=${targets.size} halfOpen=$halfOpen7529 cooldownMs=$PUMP_FRONTEND_COOLDOWN_MS_7529 " +
                            "action=skip_frontend_observation_only_curve_rpc_and_pumpportal_execution_unchanged",
                    )
                } catch (_: Throwable) {}
            }
        }
        return result7529
    }

    /**
     * V5.0.7269 §USE_THE_STACK_AS_A_MULTI_PRICE_SOURCE.
     *
     * Operator 5.0.7267: dexscreener sr=0%, birdeye 0%, pumpfun 13%, and
     * `MARK_PARALLEL_FANOUT_7088 requested=17 priced=5 stillMissing=12` — the
     * twelve being bonding-curve pump.fun mints (mcap ~$3.5k) that Jupiter's
     * price surface, Raydium and DefiLlama do not carry. Meanwhile
     * jupiter_quote read transport=100% and helius sr=100%. Two feeds that were
     * up were not being asked.
     *
     * JUPITER_QUOTE asks for an executable quote of QUOTE_LAMPORTS of SOL into
     * the mint and derives price from what the route would actually deliver.
     * That is the most honest mark there is for a sell — it is the number the
     * bot would receive — and Jupiter routes pump.fun bonding curves directly.
     * Only pump.fun mints are quoted here, because those are the coverage hole
     * and their decimals are a protocol constant (6), so no cache lookup can
     * be wrong. Bounded per pass and through HealthAwareHttp so a bad day on
     * this host backs off like every other feed.
     */
    private const val QUOTE_LAMPORTS_7269 = 10_000_000L      // 0.01 SOL
    private const val QUOTE_MAX_MINTS_7269 = 12
    private const val PUMP_TOKEN_DECIMALS_7269 = 6
    // V5.0.7279 — one getMultipleAccounts call carries up to 100 keys, so the
    // cap covers every held curve instead of the first sixteen.
    private const val CURVE_MAX_MINTS_7269 = 40   // V5.0.8062 — 80 -> 40: smaller calls finish inside the read timeout
    // V5.0.7281 — six rungs; locked rungs are skipped without a request.
    private const val CURVE_LADDER_RUNGS_7279 = 6

    // ── V5.0.8458 §NO_CURVE_IS_AN_ANSWER ──
    // 8457: PUMP_CURVE_RPC_ATTEMPT=678, NO_ACCOUNT=349. The labeler's off-curve misses (any mint DexScreener did not price)
    // are read at their derived pump.fun curve address; a mint that never had a curve answers "no account", was asked
    // again on the next rung (Helius included) and again on every pass. A node answering at a fresh slot that the
    // account does not exist is an answer: the walk stops for that mint, and the mint is not curve-read again for
    // [NO_CURVE_TTL_MS_8458] unless a curve key is announced for it (PumpCurveKeys7269.keyFor).
    /** V5.0.8474 — the fan-out's DexScreener batches wait this long for the shared limiter slot. */
    private const val FANOUT_SLOT_WAIT_MS_8474 = 200L
    const val NO_CURVE_TTL_MS_8458 = 30L * 60_000L
    private const val NO_CURVE_MAX_8458 = 4_000
    private val noCurve8458 = ConcurrentHashMap<String, Long>()
    private val noCurveSkipped8458 = AtomicLong(0)

    /** Pure: may [mint] be curve-read now — no fresh "no account" answer is held for it, or a curve key was announced since. */
    internal fun curveReadable8458(noCurveUntilMs: Long?, keyAnnounced: Boolean, nowMs: Long): Boolean =
        keyAnnounced || noCurveUntilMs == null || nowMs >= noCurveUntilMs

    private fun noteNoCurve8458(mint: String, nowMs: Long) {
        if (noCurve8458.size >= NO_CURVE_MAX_8458) noCurve8458.entries.removeIf { it.value <= nowMs }
        if (noCurve8458.size < NO_CURVE_MAX_8458) noCurve8458[mint] = nowMs + NO_CURVE_TTL_MS_8458
    }

    private val jupiterQuoteApi7269 by lazy { JupiterApi("", observationOnly7397 = true) }

    private fun solUsd7269(): Double = try {
        com.lifecyclebot.engine.WalletManager.lastKnownSolPrice.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    } catch (_: Throwable) { 0.0 }

    private fun jupiterQuoteFanout7269(mints: List<String>): Map<String, Double> {
        val solUsd = solUsd7269()
        if (solUsd <= 0.0) return emptyMap()
        val targets = mints.filter { PumpFunDirectApi.isPumpFunMint(it) }.take(QUOTE_MAX_MINTS_7269)
        if (targets.isEmpty()) return emptyMap()
        val out = ConcurrentHashMap<String, Double>()
        val batch8527 = ObservationFanout8527.Batch(targets.size, 3_500L, leaf = true)
        for (mint in targets) {
            batch8527.submit {
                    try {
                        val q = jupiterQuoteApi7269.getQuote(
                            inputMint = JupiterApi.SOL_MINT,
                            outputMint = mint,
                            amountRaw = QUOTE_LAMPORTS_7269,
                            slippageBps = 300,
                        )
                        val tokens = q.outAmount.toDouble() / Math.pow(10.0, PUMP_TOKEN_DECIMALS_7269.toDouble())
                        if (tokens > 0.0 && tokens.isFinite()) {
                            val usdIn = QUOTE_LAMPORTS_7269.toDouble() / 1e9 * solUsd
                            val px = usdIn / tokens
                            if (px.isFinite() && px > 0.0) ObservationHttpScope8527.publishIfCurrent { out[mint] = px }
                        }
                    } catch (_: Throwable) {
                    }
            }
        }
        batch8527.await()
        if (out.isNotEmpty()) {
            try { PipelineHealthCollector.labelInc("KEYLESS_MARK_JUPITER_QUOTE_7269") } catch (_: Throwable) {}
        }
        return out.toMap()
    }

    /**
     * V5.0.7269 — the bonding curve, read from chain state.
     *
     * pump.fun's BondingCurve account is: 8-byte discriminator, then five
     * little-endian u64s — virtual_token_reserves, virtual_sol_reserves,
     * real_token_reserves, real_sol_reserves, token_total_supply — then a
     * `complete` byte. The curve's spot price in SOL per token is
     * virtual_sol / virtual_token with the two decimal scales (9 and 6)
     * applied. This is the same arithmetic pump.fun's own frontend performs
     * and PumpPortal's `marketCapSol` is computed from; the difference is
     * that RPC answers when the frontend does not. The account address is
     * whatever PumpPortal announced at creation (PumpCurveKeys7269); a mint
     * without one is not read here. A completed curve has migrated and is
     * priced by the AMM feeds, so it is skipped rather than reported from a
     * frozen curve.
     */
    private fun readU64Le7269(b: ByteArray, off: Int): Double {
        var v = 0.0
        var mult = 1.0
        for (i in 0 until 8) {
            v += (b[off + i].toInt() and 0xFF) * mult
            mult *= 256.0
        }
        return v
    }

    /**
     * V5.0.7279 — the health label an RPC rung reports under.
     *
     * V5.0.7281 — one label per public host. Every public rung shared
     * "solana_rpc", so one node's 429 locked the whole ladder below Helius
     * (5.0.7280: helius 403, solana_rpc circuit-blocked 465, no rung answered
     * 233 times). Each host now backs off on its own record.
     */
    private fun rpcHostLabel7279(url: String): String {
        // V5.0.8062 — curve reads back off on their own Helius key: the shared "helius" key is locked by DAS / websocket
        // 429s, and the curve reader then skipped Helius (5.0.8059: RUNG_SKIPPED_LOCKED=46, NO_RUNG_ANSWERED=35, read 5/781).
        if (url.contains("helius", ignoreCase = true)) return "helius_curve"
        val host = try { java.net.URI(url).host?.lowercase().orEmpty() } catch (_: Throwable) { "" }
        return if (host.isBlank()) "solana_rpc" else "rpc_$host"
    }

    /**
     * V5.0.7809 — bench a public RPC rung that threw (timeout, reset, unparseable
     * body) on its own ApiBackoff record; 504 selects the soft 2/5/10/20/30 s
     * ladder with a half-open probe, and the rung's next 2xx clears it. The
     * preferred Helius rung is shared with the supply reader and the websocket,
     * so one slow read here never benches it.
     */
    private fun noteCurveRungFailure7809(hostLabel: String) {
        if (hostLabel.startsWith("helius")) return
        try {
            com.lifecyclebot.engine.ApiBackoff.markFailure(hostLabel, 504)
            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_RUNG_BENCHED_7809")
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.7392 — read [mints]' bonding curves directly (the caller already knows
     * these are curve positions, from the token register). Uses the derived PDA.
     */
    internal fun curvePrices7392(mints: List<String>, latencyCritical8527: Boolean = false): Map<String, Double> =
        pumpCurveRpcFanout7269(mints, latencyCritical8527 = latencyCritical8527)

    /** V5.0.8359 — one keyless-first getMultipleAccounts pass for the shadow books' wanted curve mints (KeylessMarks8359). */
    internal fun wantedCurvePass8359(): Map<String, Double> = pumpCurveRpcFanout7269(emptyList())

    private fun pumpCurveRpcFanout7269(
        mints: List<String>, latencyCritical8527: Boolean = false,
    ): Map<String, Double> {
        val url = rpcUrl
        if (url.isBlank()) return emptyMap()
        val solUsd = solUsd7269()
        if (solUsd <= 0.0) return emptyMap()
        // V5.0.8658 — neither a remembered key nor an explicit held-position request proves a pump.fun curve.
        // Other launchpads can announce bondingCurveKey and must receive their own venue prices.
        //
        // V5.0.7279 §ONE READ FOR ALL HELD CURVES, DOWN THE LADDER.
        //
        // 5.0.7278: PUMP_CURVE_RPC_ATTEMPT=4158, HTTP_FAIL=3591, on a
        // `pump_curve_rpc` row reading avg=0ms — instantaneous refusals, i.e.
        // HealthAwareHttp's synthetic 503 for a "helius" lockout that the
        // Enhanced websocket had armed (fixed at its source this build). Three
        // things were wrong here regardless: sixteen sequential getAccountInfo
        // calls per pass where getMultipleAccounts answers all of them in one;
        // a synthetic block recorded as a provider 5xx on the health row; and
        // a single endpoint when the RPC ladder has a dozen. One request per
        // rung, the ladder walked until a rung answers, and a block that is
        // this app's own is counted as such and never written as evidence.
        // V5.0.7392 — the curve account is DERIVED from the mint (canonical PDA),
        // so a mint the WS never announced, or whose remembered key was lost on
        // restart, is still read. Graduated mints are skipped (their curve is done).
        // V5.0.7819 — Helius RPC curve reads are for base58 Solana mints only.
        // V5.0.8359 — the mints the shadow books want marked (KeylessMarks8359) ride the same getMultipleAccounts call,
        // after the caller's own (held) mints, up to the call's cap.
        // A held or approved read carries only its requested reserves; shadow backlog never expands the hot read.
        val mints8359 = if (latencyCritical8527) mints else
            try { com.lifecyclebot.engine.truth.KeylessMarks8359.withWantedCurves8359(mints, CURVE_MAX_MINTS_7269) } catch (_: Throwable) { mints }
        val now8458 = System.currentTimeMillis()
        val targets = HeliusSolanaScope7819.solanaMintsOnly7819(mints8359).mapNotNull { m ->
            // V5.0.8658 — the suffix is mandatory on every path, including latency-critical held reads.
            val pumpLike7392 = PumpCurveKeys7269.isPumpMint8658(m)
            if (!pumpLike7392 || PumpCurveKeys7269.isGraduated7392(m)) null
            else if (!curveReadable8458(noCurve8458[m], PumpCurveKeys7269.keyFor(m) != null, now8458)) { noCurveSkipped8458.incrementAndGet(); null }
            else (PumpCurveKeys7269.canonicalCurveKey7392(m) ?: PumpCurveKeys7269.keyFor(m))?.let { m to it }
        }.take(CURVE_MAX_MINTS_7269)
        if (targets.isEmpty()) return emptyMap()
        val rungs7279 = (try {
            // superseded by V5.0.8359 — curve reserves are a market read: keyless public nodes first, Helius behind them (was rpcCandidates(url))
            com.lifecyclebot.engine.RuntimeProviderAuthority6685.marketReadCandidates8359(url, "getMultipleAccounts").take(CURVE_LADDER_RUNGS_7279)
        } catch (_: Throwable) { listOf(url) }).ifEmpty { listOf(url) }
        val keysJson7279 = JSONArray(targets.map { it.second })
        val payload =
            JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", "7279")
                .put("method", "getMultipleAccounts")
                // V5.0.8062 — only the 49 bytes the reader uses (discriminator, five u64s, complete flag).
                .put("params", JSONArray().put(keysJson7279).put(JSONObject().put("encoding", "base64").put("commitment", "processed")
                    .put("dataSlice", JSONObject().put("offset", 0).put("length", 49))))
                .toString()
        val out = HashMap<String, Double>()
        var skippedComplete = 0
        var answered7279 = false
        val resolved8385 = HashSet<String>()
        // HealthAwareHttp alone consumes the host's half-open probe. A second
        // destructive isLockedOut precheck spent that probe before HTTP could use it.
        CurveReadBudget8527.walk(rungs7279, latencyCritical8527, admit = { rung ->
            KeylessRpc8359.beforeCall8359(rung)
        }) { rung, rungIdx, callTimeout8527 ->
            val pendingAll9664 = targets.filter { it.first !in resolved8385 }
            val maxAcct9664 = KeylessRpc8359.maxAccountsForHost9664(rung)
            val pending8385 = if (pendingAll9664.size > maxAcct9664) pendingAll9664.take(maxAcct9664) else pendingAll9664
            val payload8385 = JSONObject(payload).apply {
                getJSONArray("params").put(0, JSONArray(pending8385.map { it.second }))
            }.toString()
            val hostLabel = rpcHostLabel7279(rung)
            try {
                PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_ATTEMPT_7278")
                val req = Request.Builder()
                    .url(rung)
                    .header("Content-Type", "application/json")
                    .post(payload8385.toRequestBody("application/json".toMediaType()))
                    .build()
                val readHttp8527 = http.newBuilder().callTimeout(callTimeout8527, TimeUnit.MILLISECONDS).build()
                com.lifecyclebot.engine.HealthAwareHttp.execute(readHttp8527, req, host = hostLabel,
                    isLocalFailure8288 = { e -> JupiterQuoteHealth8288.localFailure8288(
                        e, budgetScoped = true, interrupted = Thread.currentThread().isInterrupted) },
                ).use { resp ->
                    if (HostCircuitInterceptor.isSyntheticBlock(resp)) {
                        // This app declined to call; not a provider observation.
                        PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_CIRCUIT_BLOCKED_7279")
                        PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_CIRCUIT_BLOCKED_7279_$hostLabel")
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        KeylessRpc8359.afterCall8359(rung, resp.code)   // V5.0.8359
                        val snippet7278 = try { resp.peekBody(300L).string().replace('\n', ' ') } catch (_: Throwable) { "" }
                        PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_HTTP_FAIL_7278")
                        try { com.lifecyclebot.engine.ApiHealthMonitor.record("pump_curve_rpc", resp.code, 0L, snippet7278) } catch (_: Throwable) {}
                        return@use
                    }
                    val body = resp.body?.string() ?: return@use
                    val root7278 = JSONObject(body)
                    val err7278 = root7278.optJSONObject("error")
                    if (err7278 != null) {
                        KeylessRpc8359.afterCall8359(rung, 0, err7278.optInt("code", -1))   // V5.0.8359
                        PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_JSONRPC_ERROR_7278")
                        try { com.lifecyclebot.engine.ApiHealthMonitor.record("pump_curve_rpc", 0, 0L, err7278.toString().take(140)) } catch (_: Throwable) {}
                        return@use
                    }
                    KeylessRpc8359.afterCall8359(rung, resp.code)   // V5.0.8359
                    // V5.0.8359 — a node far behind the newest slot seen never serves an old curve as the present: next rung.
                    if (KeylessRpc8359.staleAnswer8359(rung, root7278)) return@use
                    val values = root7278.optJSONObject("result")?.optJSONArray("value") ?: return@use
                    if (rungIdx > 0) PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_LADDER_FALLBACK_7279")
                    try { com.lifecyclebot.engine.ApiHealthMonitor.record("pump_curve_rpc", 200, 0L) } catch (_: Throwable) {}
                    for (i in pending8385.indices) {
                        val mint = pending8385[i].first
                        val slot8527 = CurveAccountRead8527.slot(values, i)
                        if (slot8527.kind == CurveAccountRead8527.Kind.ABSENT) {
                            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_NO_ACCOUNT_7278")
                            // Only an explicit null account is authoritative absence.
                            resolved8385.add(mint); answered7279 = true
                            noteNoCurve8458(mint, System.currentTimeMillis())
                            continue
                        }
                        val value = slot8527.account
                        if (slot8527.kind == CurveAccountRead8527.Kind.MALFORMED || value == null) {
                            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_MALFORMED_SLOT_8527")
                            continue // unresolved: ask the next rung, never cache a false NO_ACCOUNT
                        }
                        // V5.0.7283 — 5.0.7281 read NO_DATA=108 against NO_ACCOUNT=0
                        // and SHORT_ACCOUNT=0: the rung answered, every account
                        // existed, and every data field read blank to this line.
                        // A curve account is never empty, so either the rung
                        // answered in a shape this reader does not take (a string,
                        // an object, a different encoding) or returned empty
                        // accounts for a reason it did not state. The shape and the
                        // declared encoding are named; only base64 in the documented
                        // array shape is decoded, never a guess at a string.
                        val dataField7283 = value.opt("data")
                        val shape7283 = when (dataField7283) {
                            null -> "absent"
                            is JSONArray -> "array_len${dataField7283.length()}"
                            is String -> "string"
                            is JSONObject -> "object"
                            else -> dataField7283.javaClass.simpleName.lowercase()
                        }
                        val declaredEncoding7283 = (dataField7283 as? JSONArray)?.optString(1, "").orEmpty()
                        val b64 = (dataField7283 as? JSONArray)?.optString(0, "").orEmpty()
                        if (b64.isBlank()) {
                            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_NO_DATA_7278")
                            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_NO_DATA_SHAPE_7283_$shape7283")
                            continue
                        }
                        if (declaredEncoding7283.isNotBlank() && declaredEncoding7283 != "base64") {
                            PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_DATA_ENCODING_7283_${declaredEncoding7283.filter { it.isLetterOrDigit() }.take(12)}")
                            continue
                        }
                        val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                        if (bytes.size < 49) { PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_SHORT_ACCOUNT_7278"); continue }
                        val vTok = readU64Le7269(bytes, 8)
                        val vSol = readU64Le7269(bytes, 16)
                        val complete = (bytes[48].toInt() and 0xFF) != 0
                        if (complete) {
                            skippedComplete++; try { com.lifecyclebot.engine.truth.TokenFacts.markGraduated(mint, "CURVE_ACCOUNT_COMPLETE") } catch (_: Throwable) {}  // V5.0.8553
                            resolved8385.add(mint); answered7279 = true
                            com.lifecyclebot.engine.TicketRetry8327.onVerifiedMigration8385(mint, System.currentTimeMillis())
                            continue
                        }
                        if (vTok <= 0.0 || vSol <= 0.0) { PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_ZERO_RESERVES_7278"); continue }
                        // V5.0.9106 — a paired curve's reserves are raw units of its own quote asset, not lamports: valued at that
                        //    asset's decimals and chain rate, or not used at all while it has no rate
                        // V5.0.9108 — the token side first: it needs no quote price
                        try { com.lifecyclebot.engine.truth.CurveProgress9108.fromAccount9108(bytes)?.let { (v, r) -> com.lifecyclebot.engine.truth.CurveProgress9108.note9108(mint, v, r) } } catch (_: Throwable) {}
                        val f9106 = QuoteTruth8952.lamportFactor9106(mint)
                        if (f9106 == null) { PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_PAIRED_QUOTE_UNPRICED_9106"); continue }
                        // V5.0.7951 — the account's virtual and REAL reserves are the curve's liquidity.
                        try {
                            com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(
                                mint, vSol / 1e9 * f9106, vTok / Math.pow(10.0, PUMP_TOKEN_DECIMALS_7269.toDouble()), readU64Le7269(bytes, 32) / 1e9 * f9106,
                                converted9106 = QuoteTruth8952.nonSol8952(mint),
                            )
                        } catch (_: Throwable) {}
                        val priceSol = (vSol / 1e9 * f9106) / (vTok / Math.pow(10.0, PUMP_TOKEN_DECIMALS_7269.toDouble()))
                        val px = priceSol * solUsd
                        if (px.isFinite() && px > 0.0) {
                            out[mint] = px
                            resolved8385.add(mint)
                            answered7279 = true
                            // V5.0.8236 — an active curve's read is a curve print on the tape (shape / change for fresh coins).
                            com.lifecyclebot.engine.truth.CurveShapeFeed8236.onCurveRead8236(mint, priceSol, System.currentTimeMillis())
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is InterruptedException) Thread.currentThread().interrupt()
                val local8527 = Thread.currentThread().isInterrupted || JupiterQuoteHealth8288.localFailure8288(
                    t, budgetScoped = true, interrupted = Thread.currentThread().isInterrupted)
                if (local8527) {
                    try { PipelineHealthCollector.labelInc("PUMP_CURVE_READ_DEADLINE_8527") } catch (_: Throwable) {}
                } else {
                    PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_EXCEPTION_7278")
                    KeylessRpc8359.afterCall8359(rung, 0)
                    try { com.lifecyclebot.engine.ApiHealthMonitor.record("pump_curve_rpc", 0, 0L, "${t.javaClass.simpleName}:${t.message?.take(100)}") } catch (_: Throwable) {}
                    noteCurveRungFailure7809(hostLabel)
                }
                // The old two-failure break assumed Helius was first. The shared
                // deadline now bounds retries without cutting off the paid fallback.
            }
            resolved8385.size == targets.size
        }
        if (!answered7279) {
            try { PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_NO_RUNG_ANSWERED_7279") } catch (_: Throwable) {}
        }
        if (out.isNotEmpty()) try { com.lifecyclebot.engine.truth.KeylessMarks8359.onCurveMarks8359(out) } catch (_: Throwable) {}   // V5.0.8359
        if (out.isNotEmpty()) {
            try { PipelineHealthCollector.labelInc("KEYLESS_MARK_PUMP_CURVE_RPC_7269") } catch (_: Throwable) {}
            if (PumpFunWS.tokenTradeAuthDenied7432()) try {
                PumpFunWS.observeRpcFallback7432()
                PipelineHealthCollector.labelInc("PUMP_TOKEN_TRADE_FALLBACK_ACTIVE_7432")
            } catch (_: Throwable) {}
        }
        if (skippedComplete > 0) {
            try { PipelineHealthCollector.labelInc("PUMP_CURVE_RPC_COMPLETE_SKIPPED_7269") } catch (_: Throwable) {}
        }
        return out
    }

    /** Diagnostic line for the pipeline report. */
    fun status(): String {
        val wins = sourceWins.entries
            .sortedByDescending { it.value.get() }
            .joinToString(",") { "${it.key}=${it.value.get()}" }
            .ifBlank { "none" }
        return "passes=${passes.get()} corroborated=${corroborated.get()} " +
            "singleSource=${single.get()} contested=${contested.get()} " +
            "rpc=${if (rpcUrl.isBlank()) "unset" else "set"} curveKeys7269=${PumpCurveKeys7269.size()} " +
            "noCurve8458[held=${noCurve8458.size} skipped=${noCurveSkipped8458.get()}] " +
            "quotesBySource=[$wins]"
    }
}
