package com.lifecyclebot.engine.chart

import android.content.Context
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7955 — every free market-data source, feeding the chart library.
 *
 * One provider = one pacing gap under its free limit, its own backoff (429 ->
 * escalating minutes; 401/403/Cloudflare challenge -> 6 h; 402 plan -> 24 h) and
 * its own queue. The build thread round-robins over the providers whose next slot
 * is open, so a dead or rate-limited provider never blocks the others; inside a
 * provider's queue, jobs from different discovery origins are interleaved too.
 * Crypto candles may not run far ahead of meme candles (no single family
 * dominates the reservoir). Candle jobs carry stable keys, so the builder's
 * done-set resumes a build after a restart.
 *
 *  No key: Binance, OKX, Bybit, Gate.io, MEXC, KuCoin, Coinbase Exchange, Kraken,
 *          CoinPaprika, CoinGecko, GeckoTerminal (solana/bsc/base/eth), DexScreener
 *          discovery, Raydium v3 / Meteora DLMM discovery, pump.fun frontend,
 *          GMGN (optional, polite; disabled 6 h on a challenge — never circumvented).
 *  Keyed (skipped while the key is blank): CoinMarketCap, Moralis, Bitquery,
 *          SolanaTracker, Codex, CryptoCompare.
 *
 * Live backfill: held positions and chart-reader candidates with fewer than 21
 * live one-minute candles are seeded from the first source that answers, so the
 * reader can read a token the moment it is seen.
 */
object ChartSources7955 {

    // ── providers ──

    private class Prov(val id: String, val gapMs: Long, val keyed: Boolean, val meme: Boolean) {
        val calls = AtomicLong(0)
        val ok = AtomicLong(0)
        val fail = AtomicLong(0)
        val bars = AtomicLong(0)
        val skips = AtomicLong(0)
        /** V5.0.8144 — calls refused by the app's own circuit (never on the wire, never a provider strike). */
        val localBlocks8144 = AtomicLong(0)
        @Volatile var nextAtMs = 0L
        @Volatile var backoffUntilMs = 0L
        @Volatile var strikes = 0
        @Volatile var why = ""
        /** V5.0.8307 — adaptive slot gap after 429s (0 = the provider's base gap). */
        @Volatile var paceMs8307 = 0L
        val okStreak8307 = AtomicLong(0)
    }

    private const val BINANCE = "binance"
    private const val OKX = "okx"
    private const val BYBIT = "bybit"
    private const val GATE = "gate"
    private const val MEXC = "mexc"
    private const val KUCOIN = "kucoin"
    private const val COINBASE = "coinbase"
    private const val KRAKEN = "kraken"
    private const val BITSTAMP = "bitstamp"
    private const val GECKO = "geckoterminal"
    private const val DEXS = "dexscreener"
    private const val PUMP = "pumpfun"
    private const val RAYDIUM = "raydium"
    private const val LAUNCHLAB = "launchlab"
    private const val METEORA = "meteora"
    private const val GMGN = "gmgn"
    private const val PAPRIKA = "coinpaprika"
    private const val COINGECKO = "coingecko"
    private const val CMC = "coinmarketcap"
    private const val CRYPTOCOMPARE = "cryptocompare"
    private const val MORALIS = "moralis"
    private const val SOLTRACKER = "solanatracker"
    private const val CODEX = "codex"
    private const val BITQUERY = "bitquery"

    /** Order matters: the first listing round claims crypto bases in this order (best data first). */
    private val PROVS: List<Prov> = listOf(
        Prov(BINANCE, 350L, false, false),
        Prov(OKX, 250L, false, false),
        Prov(BYBIT, 250L, false, false),
        Prov(GATE, 300L, false, false),
        Prov(MEXC, 300L, false, false),
        Prov(KUCOIN, 500L, false, false),
        Prov(COINBASE, 400L, false, false),
        Prov(KRAKEN, 1_500L, false, false),
        Prov(BITSTAMP, 10_000L, false, false),
        Prov(GECKO, 10_000L, false, true),
        Prov(DEXS, 1_200L, false, true),
        Prov(PUMP, 2_000L, false, true),
        Prov(RAYDIUM, 1_000L, false, true),
        Prov(LAUNCHLAB, 10_000L, false, true),
        Prov(METEORA, 1_000L, false, true),
        Prov(GMGN, 20_000L, false, true),
        Prov(PAPRIKA, 2_500L, false, false),
        Prov(COINGECKO, 15_000L, false, false),
        Prov(CMC, 2_500L, true, false),
        Prov(CRYPTOCOMPARE, 1_000L, true, false),
        Prov(MORALIS, 1_500L, true, true),
        Prov(SOLTRACKER, 1_100L, true, true),
        Prov(CODEX, 3_000L, true, true),
        Prov(BITQUERY, 15_000L, true, true),
    )
    private val byId: Map<String, Prov> = PROVS.associateBy { it.id }

    // ── keys (BotConfig) ──

    private class Keys(
        val cmc: String = "", val moralis: String = "", val bitquery: String = "",
        val solanaTracker: String = "", val codex: String = "", val cryptoCompare: String = "",
    )
    @Volatile private var keys = Keys()
    @Volatile private var keysAtMs = 0L
    @Volatile private var appCtx: Context? = null

    private fun refreshKeys(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - keysAtMs < 60_000L) return
        keysAtMs = now
        val ctx = appCtx ?: return
        try {
            val k = com.lifecyclebot.data.ConfigStore.marketDataKeys7958(ctx)
            val before = keys
            keys = Keys(k[0], k[1], k[2], k[3], k[4], k[5])
            releaseOnKeyChange8294(before)
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8294 — a provider rested on a 401/403 is released the moment its key changes: 8286 kept a brand-new Codex
     * key locked behind the old key's six-hour auth rest (codex8179 polls=8 failed=8 with the new key saved).
     */
    private fun releaseOnKeyChange8294(before: Keys) {
        for (p in PROVS) {
            if (!p.keyed) continue
            val old = when (p.id) {
                CMC -> before.cmc; MORALIS -> before.moralis; BITQUERY -> before.bitquery
                SOLTRACKER -> before.solanaTracker; CODEX -> before.codex; CRYPTOCOMPARE -> before.cryptoCompare
                else -> ""
            }
            if (keyChanged8294(old, keyOf(p.id))) synchronized(p) {
                p.backoffUntilMs = 0L
                p.strikes = 0
                p.why = ""
                try { ForensicLogger.lifecycle("CHART_SOURCE_KEY_CHANGED_8294", "provider=${p.id} released=true") } catch (_: Throwable) {}
            }
        }
    }

    /** Pure: a new, non-blank key that differs from the one the provider was rested under. */
    fun keyChanged8294(old: String, new: String): Boolean = new.isNotBlank() && new.trim() != old.trim()

    /** Pure: the reason recorded for a failed response — an auth refusal keeps the provider's own message. */
    fun failWhy8294(code: Int, body: String?, challenge: Boolean): String = when {
        challenge -> "cloudflare"
        code < 0 -> "io"
        code == 401 || code == 403 -> {
            val msg = try {
                val j = org.json.JSONObject(body.orEmpty())
                j.optJSONArray("errors")?.optJSONObject(0)?.optString("message", "")?.takeIf { it.isNotBlank() }
                    ?: j.optString("message", "").ifBlank { j.optString("error", "") }
            } catch (_: Throwable) { body.orEmpty().trim() }
            val clean = msg.replace(com.lifecyclebot.engine.Rx9764.of("\\s+"), " ").take(60)
            if (clean.isBlank()) "auth$code" else "auth$code:$clean"
        }
        else -> code.toString()
    }

    private fun keyOf(id: String): String = keys.let {
        when (id) {
            CMC -> it.cmc; MORALIS -> it.moralis; BITQUERY -> it.bitquery
            SOLTRACKER -> it.solanaTracker; CODEX -> it.codex; CRYPTOCOMPARE -> it.cryptoCompare
            else -> ""
        }
    }

    private fun hasKey(p: Prov): Boolean = p.id == CMC || !p.keyed || keyOf(p.id).isNotBlank()  // 9863: documented public CMC listings need no key

    // ── pure policy (unit-tested) ──

    /** Pure: how long a provider rests after a response; 0 = no rest (the job alone fails). */
    fun backoffMs7955(code: Int, strikes: Int, challenge: Boolean): Long {
        val s = strikes.coerceIn(0, 6)
        return when {
            challenge || code == 401 || code == 403 -> 6L * 3_600_000L
            code == 402 -> 24L * 3_600_000L
            // V5.0.8244 — a 429 is a per-minute quota, not an outage: 8241 session rested DexScreener 10 min on its first
            // strike (backoff 418s), 299 OHLCV seeds skipped on provider cooldown, shape/chg unobserved -> DATA_INCOMPLETE.
            // One minute first, doubling per strike, half an hour at most; 401/403/402 and 5xx policies unchanged.
            code == 429 -> (60_000L shl s).coerceAtMost(30L * 60_000L)
            code < 0 || code >= 500 -> (30_000L shl s).coerceAtMost(30L * 60_000L)
            else -> 0L
        }
    }

    /**
     * V5.0.8144 — the code [call] reports for a request HostCircuitInterceptor refused locally (synthetic 599). That is
     * this app declining to ask, not the provider failing: it neither strikes the provider nor spends a job's try.
     */
    const val LOCAL_CIRCUIT_8144 = -599
    /** A provider's excessive response is not a usable chart, nor evidence the mint is illiquid. */
    const val BODY_TOO_LARGE_8375 = -598
    private const val MAX_CHART_BODY_BYTES_8375 = 2 * 1024 * 1024
    private val oversizedResponses8375 = AtomicLong(0)

    /** Never materialise an unbounded provider body before parsing it as JSON. */
    fun boundedBody8375(input: InputStream, limitBytes: Int = MAX_CHART_BODY_BYTES_8375): String? {
        require(limitBytes > 0)
        val out = ByteArrayOutputStream(minOf(limitBytes, 32 * 1024))
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            if (n > limitBytes - out.size()) return null
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }
    private const val LOCAL_CIRCUIT_REST_MS_8144 = 15_000L
    private const val LOCAL_CIRCUIT_REQUEUES_8144 = 20

    /** Pure: what one failed job does next — requeue on the same provider, try its fallback, or drop. */
    fun jobRetry8144(code: Int, tries: Int, localBlocks: Int): String = when {
        // Re-requesting an oversized body just repeats the allocation. Try the job's existing fallback.
        code == BODY_TOO_LARGE_8375 -> "fallback"
        code == LOCAL_CIRCUIT_8144 && localBlocks <= LOCAL_CIRCUIT_REQUEUES_8144 -> "requeue_local"
        code != LOCAL_CIRCUIT_8144 && (code < 0 || code == 429 || code >= 500 || code == 401 || code == 403) && tries < 3 -> "requeue"
        else -> "fallback"
    }

    /** Pure: the first ready provider at or after [cursor] (cyclic), or -1. */
    fun pickNext7955(ready: BooleanArray, cursor: Int): Int {
        val n = ready.size
        if (n == 0) return -1
        for (k in 0 until n) {
            val i = ((cursor % n) + n + k) % n
            if (ready[i]) return i
        }
        return -1
    }

    /**
     * Pure: may a crypto candle job run now? Crypto may lead meme motifs by at most
     * 2x + 3,000 this build, unless every meme source is idle (empty or resting long).
     */
    fun familyAllowed7955(crypto: Boolean, cryptoMotifs: Long, memeMotifs: Long, memeIdle: Boolean): Boolean =
        !crypto || memeIdle || cryptoMotifs <= memeMotifs * 2 + 3_000L

    private const val ORIGIN_TOP_YEAR_8807 = "g-top-1y"

    /** Round-robin over discovery origins: one queue per origin, served in turn; a [prefer8807]red origin is served first. */
    class RoundRobin7955<T> {
        private val queues = LinkedHashMap<String, ArrayDeque<T>>()
        private val first8807 = LinkedHashSet<String>()
        private var cursor = 0

        /** V5.0.8807 — [origin]'s items are served before the round-robin whenever it has any. */
        @Synchronized fun prefer8807(origin: String) { first8807 += origin }

        @Synchronized fun add(origin: String, item: T) { queues.getOrPut(origin) { ArrayDeque() }.addLast(item) }

        @Synchronized fun size(): Int = queues.values.sumOf { it.size }

        @Synchronized fun clear() { queues.clear(); cursor = 0 }

        private fun headKey(): String? {
            for (f in first8807) if (queues[f]?.isNotEmpty() == true) return f
            val keys = queues.keys.toList()
            if (keys.isEmpty()) return null
            for (k in keys.indices) {
                val key = keys[(cursor + k) % keys.size]
                if (queues[key]?.isNotEmpty() == true) return key
            }
            return null
        }

        /** What [poll] would return, without taking it. */
        @Synchronized fun peek(): T? = headKey()?.let { queues[it]?.firstOrNull() }

        @Synchronized fun poll(): T? {
            val key = headKey() ?: return null
            val keys = queues.keys.toList()
            cursor = (keys.indexOf(key) + 1) % keys.size
            return queues[key]?.removeFirstOrNull()
        }
    }

    // ── jobs ──

    private class Out(val bars: List<Bar7950> = emptyList(), val more: List<Job> = emptyList())

    /** [key] null = a listing / discovery call (never recorded as done). */
    private class Job(
        val key: String?, val prov: String, val origin: String, val source: Int, val url: String,
        val headers: Map<String, String> = emptyMap(), val post: String? = null,
        /** V5.0.7959 — tried when this job's endpoint refuses for good (e.g. a moved API). */
        val fallback: Job? = null, val parse: (String) -> Out,
    ) { var tries = 0; var localBlocks8144 = 0 }

    private val queues: Map<String, RoundRobin7955<Job>> = PROVS.associate {
        it.id to RoundRobin7955<Job>().apply { prefer8807(ORIGIN_TOP_YEAR_8807); prefer8807("g-famous") }
    }
    private val cryptoBases: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val pools: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var done: MutableSet<String> = HashSet()

    private val jobsDone = AtomicLong(0)
    private val jobsQueued = AtomicLong(0)
    private val jobsSkippedDone = AtomicLong(0)
    private val cryptoMotifs = AtomicLong(0)
    private val memeMotifs = AtomicLong(0)

    private fun enqueue(j: Job) {
        if (j.key != null && j.key in done) { jobsSkippedDone.incrementAndGet(); return }
        queues[j.prov]?.add(j.origin, j) ?: return
        jobsQueued.incrementAndGet()
    }

    private val STABLES = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "USDP", "BUSD", "EUR", "AEUR", "USDE", "USD1", "PAXG", "XUSD", "BFUSD", "PYUSD", "USDD", "GUSD", "XAUT", "EURC", "USDS")

    private fun leveraged(b: String): Boolean =
        b.length > 4 && (b.endsWith("DOWN") || b.endsWith("BULL") || b.endsWith("BEAR") || b.endsWith("UP") || b.endsWith("3L") || b.endsWith("3S") || b.endsWith("5L") || b.endsWith("5S"))

    /** First [n] listings whose base no earlier exchange has claimed (breadth over duplicate majors). */
    private fun claim(list: List<ChartParsers7955.Listing7955>, n: Int): List<ChartParsers7955.Listing7955> {
        val out = ArrayList<ChartParsers7955.Listing7955>()
        for (l in list) {
            if (out.size >= n) break
            val b = l.base.uppercase()
            if (b.isBlank() || b in STABLES || leveraged(b)) continue
            if (cryptoBases.add(b)) out += l
        }
        return out
    }

    private fun json(body: String): Any = body.trimStart().let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }

    private fun crypto(prov: String, key: String, url: String, headers: Map<String, String> = emptyMap(), parse: (String) -> List<Bar7950>) =
        Job(key, prov, prov, ChartLibrary7950.SRC_CRYPTO, url, headers) { Out(parse(it)) }

    private fun listing(prov: String, origin: String, url: String, headers: Map<String, String> = emptyMap(), post: String? = null, parse: (String) -> List<Job>) =
        Job(null, prov, origin, -1, url, headers, post) { Out(more = parse(it)) }

    private fun sourceFor(network: String): Int = if (network == "solana") ChartLibrary7950.SRC_SOL_MEME else ChartLibrary7950.SRC_BSC_MEME

    private const val GECKO_API = "https://api.geckoterminal.com/api/v2"
    private val GECKO_FULL = listOf("minute" to 1, "minute" to 5, "minute" to 15, "hour" to 1, "day" to 1)
    private val GECKO_SHORT = listOf("minute" to 1, "minute" to 5, "minute" to 15)

    /** GeckoTerminal candle jobs for a pool (keys match 5.0.7950's "G|net|addr|tfN"). */
    private fun geckoPool(network: String, address: String, origin: String, full: Boolean = false): List<Job> {
        if (address.isBlank() || !pools.add("$network|$address")) return emptyList()
        return (if (full) GECKO_FULL else GECKO_SHORT).map { (tf, agg) ->
            // V5.0.8807 — Solana 1-minute and 5-minute charts are fetched once more under a new key: ColourShape8807 scores
            // every candle of them by what a trade made, which the 40 stored fingerprints of an earlier download cannot give.
            val gen = if (network == "solana" && tf == "minute" && agg <= 5) "G8807" else "G"
            Job("$gen|$network|$address|$tf$agg", GECKO, origin, sourceFor(network), "$GECKO_API/networks/$network/pools/$address/ohlcv/$tf?aggregate=$agg&limit=1000") {
                Out(ChartLibraryBuilder7950.parseGecko(JSONObject(it)))
            }
        }
    }

    /** The famous runners, found by name on Solana (pump.fun era and its peers). */
    private val FAMOUS = listOf(
        "fartcoin", "goat", "pnut", "moodeng", "chillguy", "pippin", "zerebro", "griffain", "act",
        "fwog", "michi", "retardio", "swarms", "arc", "vine", "house", "troll", "jailstool", "butthole",
        "alch", "useless", "aura", "titcoin", "ban", "luce", "lockin", "gork", "pwease", "nub", "wojak",
        "giga", "popcat", "wif", "bonk", "bome", "mew", "ponke", "slerf", "myro", "boden",
    )

    private val pumpMints: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun nowSec(): Long = System.currentTimeMillis() / 1000L

    private const val PUMP_API = "https://frontend-api-v3.pump.fun"
    private const val PUMP_SWAP_API = "https://swap-api.pump.fun"
    private const val PUMP_ADV_API_7968 = "https://advanced-api-v2.pump.fun"

    /** V5.0.7959 — swap-api candles come as a bare array or wrapped ({candles|data:[...]}). */
    private fun pumpCandleArray7959(body: String): JSONArray {
        val t = body.trimStart()
        if (t.startsWith("[")) return JSONArray(t)
        val o = JSONObject(t)
        return o.optJSONArray("candles") ?: o.optJSONArray("data") ?: JSONArray()
    }
    private const val MORALIS_API = "https://solana-gateway.moralis.io"
    private const val SOL_MINT = "So11111111111111111111111111111111111111112"
    private const val CODEX_SOLANA = 1399811149

    private val JSON_MT = "application/json".toMediaType()

    private fun codexBody(mint: String, fromSec: Long, toSec: Long, resolution: String = "1"): String =
        JSONObject().put("query",
            "query B(\$s: String!, \$f: Int!, \$t: Int!, \$r: String!) { getBars(symbol: \$s, from: \$f, to: \$t, resolution: \$r, currencyCode: \"USD\", symbolType: TOKEN, removeEmptyBars: true) { t o h l c volume buyVolume } }")
            .put("variables", JSONObject().put("s", "$mint:$CODEX_SOLANA").put("f", fromSec).put("t", toSec).put("r", resolution))
            .toString()

    private fun bitqueryBody(mint: String, sinceMs: Long): String =
        JSONObject().put("query",
            "query B(\$m: String!, \$since: DateTime!) { Solana { DEXTradeByTokens(orderBy: {descendingByField: \"Block_Timefield\"}, " +
                "where: {Trade: {Currency: {MintAddress: {is: \$m}}, Side: {Currency: {MintAddress: {is: \"$SOL_MINT\"}}}}, Block: {Time: {since: \$since}}}, limit: {count: 300}) { " +
                "Block { Timefield: Time(interval: {in: minutes, count: 1}) } volume: sum(of: Trade_Side_Amount) " +
                "buyVolume: sum(of: Trade_Side_Amount, if: {Trade: {Side: {Type: {is: buy}}}}) " +
                "Trade { high: Price(maximum: Trade_Price) low: Price(minimum: Trade_Price) open: Price(minimum: Block_Slot) close: Price(maximum: Block_Slot) } } } }")
            .put("variables", JSONObject().put("m", mint).put("since", java.time.Instant.ofEpochMilli(sinceMs).toString()))
            .toString()

    private fun codexHeaders(): Map<String, String> = mapOf("Authorization" to keys.codex, "content-type" to "application/json")
    private fun bitqueryHeaders(): Map<String, String> = mapOf("Authorization" to "Bearer ${keys.bitquery}", "content-type" to "application/json")
    private fun moralisHeaders(): Map<String, String> = mapOf("X-API-Key" to keys.moralis)
    private fun solTrackerHeaders(): Map<String, String> = mapOf("x-api-key" to keys.solanaTracker)

    /** Keyed per-mint candle jobs for a pump.fun-discovered mint (Codex, Bitquery: both carry the buy split). */
    private fun keyedMintJobs(mint: String): List<Job> {
        if (!pumpMints.add(mint)) return emptyList()
        val out = ArrayList<Job>()
        val to = nowSec()
        if (keys.codex.isNotBlank() && pumpMints.size <= 20) {
            out += Job("CX|$mint|1", CODEX, PUMP, ChartLibrary7950.SRC_SOL_MEME, "https://graph.codex.io/graphql", codexHeaders(), codexBody(mint, to - 24 * 3600, to)) {
                Out(ChartParsers7955.codex7955(JSONObject(it)))
            }
        }
        if (keys.bitquery.isNotBlank() && pumpMints.size <= 10) {
            out += Job("BQ|$mint|1", BITQUERY, PUMP, ChartLibrary7950.SRC_SOL_MEME, "https://streaming.bitquery.io/eap", bitqueryHeaders(),
                bitqueryBody(mint, System.currentTimeMillis() - 6 * 3_600_000L)) { Out(ChartParsers7955.bitquery7955(JSONObject(it))) }
        }
        return out
    }

    /** Every provider's first calls (listing / discovery). Keyed providers only when their key is set. */
    private fun seedJobs(): List<Job> {
        val out = ArrayList<Job>()
        val bin = "https://data-api.binance.vision/api/v3"
        out += listing(BINANCE, BINANCE, "$bin/ticker/24hr") { body ->
            claim(ChartParsers7955.rankObjects7955(JSONArray(body), "symbol", "quoteVolume", "USDT"), 200).flatMap { l ->
                listOf("1m", "5m", "15m", "1h", "4h", "1d").map { iv ->
                    crypto(BINANCE, "B|${l.id}|$iv", "$bin/klines?symbol=${l.id}&interval=$iv&limit=1000") { ChartLibraryBuilder7950.parseBinance(JSONArray(it)) }
                }
            }
        }
        out += listing(OKX, OKX, "https://www.okx.com/api/v5/market/tickers?instType=SPOT") { body ->
            claim(ChartParsers7955.okxTickers7955(JSONObject(body)), 80).flatMap { l ->
                listOf("1m", "5m", "15m", "1H", "4H", "1D").map { b ->
                    crypto(OKX, "OKX|${l.id}|$b", "https://www.okx.com/api/v5/market/history-candles?instId=${l.id}&bar=$b&limit=100") { ChartParsers7955.okx7955(JSONObject(it)) }
                }
            }
        }
        out += listing(BYBIT, BYBIT, "https://api.bybit.com/v5/market/tickers?category=spot") { body ->
            claim(ChartParsers7955.bybitTickers7955(JSONObject(body)), 80).flatMap { l ->
                listOf("1", "5", "15", "60", "240", "D").map { iv ->
                    crypto(BYBIT, "BY|${l.id}|$iv", "https://api.bybit.com/v5/market/kline?category=spot&symbol=${l.id}&interval=$iv&limit=1000") { ChartParsers7955.bybit7955(JSONObject(it)) }
                }
            }
        }
        out += listing(GATE, GATE, "https://api.gateio.ws/api/v4/spot/tickers") { body ->
            claim(ChartParsers7955.rankObjects7955(JSONArray(body), "currency_pair", "quote_volume", "USDT"), 80).flatMap { l -> gateJobs(l.id, GATE, listOf("1m", "5m", "15m", "1h", "4h", "1d")) }
        }
        out += listing(MEXC, MEXC, "https://api.mexc.com/api/v3/ticker/24hr") { body ->
            claim(ChartParsers7955.rankObjects7955(JSONArray(body), "symbol", "quoteVolume", "USDT"), 80).flatMap { l ->
                listOf("1m", "5m", "15m", "60m", "4h", "1d").map { iv ->
                    crypto(MEXC, "MX|${l.id}|$iv", "https://api.mexc.com/api/v3/klines?symbol=${l.id}&interval=$iv&limit=1000") { ChartLibraryBuilder7950.parseBinance(JSONArray(it)) }
                }
            }
        }
        out += listing(KUCOIN, KUCOIN, "https://api.kucoin.com/api/v1/market/allTickers") { body ->
            claim(ChartParsers7955.kucoinTickers7955(JSONObject(body)), 60).flatMap { l ->
                listOf("1min", "5min", "15min", "1hour", "4hour", "1day").map { t ->
                    crypto(KUCOIN, "KC|${l.id}|$t", "https://api.kucoin.com/api/v1/market/candles?type=$t&symbol=${l.id}") { ChartParsers7955.kucoin7955(JSONObject(it)) }
                }
            }
        }
        out += listing(COINBASE, COINBASE, "https://api.exchange.coinbase.com/products") { body ->
            claim(ChartParsers7955.coinbaseProducts7955(JSONArray(body)), 60).flatMap { l ->
                listOf(60, 300, 900, 3600, 21600, 86400).map { g ->
                    crypto(COINBASE, "CB|${l.id}|$g", "https://api.exchange.coinbase.com/products/${l.id}/candles?granularity=$g") { ChartParsers7955.coinbase7955(JSONArray(it)) }
                }
            }
        }
        out += listing(KRAKEN, KRAKEN, "https://api.kraken.com/0/public/Ticker") { body ->
            claim(ChartParsers7955.krakenTickers7955(JSONObject(body)), 40).flatMap { l ->
                listOf(1, 5, 15, 60, 240, 1440).map { iv ->
                    crypto(KRAKEN, "KR|${l.id}|$iv", "https://api.kraken.com/0/public/OHLC?pair=${l.id}&interval=$iv") { ChartParsers7955.kraken7955(JSONObject(it)) }
                }
            }
        }
        // Additional keyless, closed-candle research coverage for the crypto trader.
        // Exact USD market identities, limited to established pairs and bounded jobs.
        for (base in listOf("BTC", "ETH", "SOL")) for (step in listOf(300L, 3600L, 86400L)) {
            val pair = "${base.lowercase()}usd"
            out += crypto(BITSTAMP, "BS|$pair|$step",
                "https://www.bitstamp.net/api/v2/ohlc/$pair/?step=$step&limit=300&exclude_current_candle=true") {
                ChartParsers7955.bitstamp9863(JSONObject(it), "$base/USD", step, System.currentTimeMillis())
            }
        }
        out += geckoSeeds()
        out += dexScreenerSeeds()
        out += listing(PUMP, PUMP, "$PUMP_API/coins/currently-live?offset=0&limit=60&sort=currently_live&order=DESC&includeNsfw=false") { pumpCoins(it) }
        out += listing(PUMP, PUMP, "$PUMP_API/coins/king-of-the-hill?includeNsfw=false") { pumpCoins(it) }
        out += listing(RAYDIUM, RAYDIUM, "https://api-v3.raydium.io/pools/info/list?poolType=all&poolSortField=volume24h&sortType=desc&pageSize=100&page=1") { body ->
            ChartParsers7955.raydiumPools7955(JSONObject(body)).take(60).flatMap { geckoPool("solana", it, RAYDIUM) }
        }
        // Keyless LaunchLab discovery and historical USD-quoted candles. SOL-quoted history is deliberately
        // not mislabeled as USD, and this provider never seeds live marks or controls admission.
        out += listing(LAUNCHLAB, LAUNCHLAB, "https://launch-mint-v1.raydium.io/get/list?sort=hotToken") { body ->
            ChartParsers7955.launchLabUsdPools9863(JSONObject(body)).take(12).map { pool ->
                Job("LL|$pool|1m", LAUNCHLAB, LAUNCHLAB, ChartLibrary7950.SRC_SOL_MEME,
                    "https://launch-history-v1.raydium.io/kline?poolId=$pool&interval=1m&limit=300") {
                    Out(ChartParsers7955.launchLab9863(JSONObject(it), pool))
                }
            }
        }
        out += listing(METEORA, METEORA, "https://dlmm-api.meteora.ag/pair/all_with_pagination?page=0&limit=60&sort_key=volume&order_by=desc") { body ->
            ChartParsers7955.meteoraPools7955(JSONObject(body)).take(60).flatMap { geckoPool("solana", it, METEORA) }
        }
        out += listing(GMGN, GMGN, "https://gmgn.ai/defi/quotation/v1/rank/sol/swaps/1h?orderby=volume&direction=desc") { body ->
            val to = nowSec()
            ChartParsers7955.gmgnRank7955(JSONObject(body)).take(25).map { a ->
                Job("GM|$a|1m", GMGN, GMGN, ChartLibrary7950.SRC_SOL_MEME, "https://gmgn.ai/api/v1/token_kline/sol/$a?resolution=1m&from=${to - 24 * 3600}&to=$to") {
                    Out(ChartParsers7955.gmgn7955(JSONObject(it)))
                }
            }
        }
        out += listing(PAPRIKA, PAPRIKA, "https://api.coinpaprika.com/v1/tickers") { body ->
            val start = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(364).toString()
            claim(ChartParsers7955.paprikaTickers7955(JSONArray(body)), 60).map { l ->
                crypto(PAPRIKA, "CP|${l.id}|1d", "https://api.coinpaprika.com/v1/coins/${l.id}/ohlcv/historical?start=$start&interval=1d&limit=366") { ChartParsers7955.paprika7955(JSONArray(it)) }
            }
        }
        out += listing(COINGECKO, COINGECKO, "https://api.coingecko.com/api/v3/coins/markets?vs_currency=usd&order=volume_desc&per_page=250&page=1") { body ->
            claim(ChartParsers7955.coingeckoMarkets7955(JSONArray(body)), 250).flatMap { l ->
                listOf(1, 30).map { d ->
                    crypto(COINGECKO, "CG|${l.id}|$d", "https://api.coingecko.com/api/v3/coins/${l.id}/ohlc?vs_currency=usd&days=$d") { ChartParsers7955.coingecko7955(JSONArray(it)) }
                }
            }
        }
        out += keyedSeeds()
        return out
    }

    private fun gateJobs(pair: String, origin: String, intervals: List<String>): List<Job> = intervals.map { iv ->
        Job("GT|$pair|$iv", GATE, origin, ChartLibrary7950.SRC_CRYPTO, "https://api.gateio.ws/api/v4/spot/candlesticks?currency_pair=$pair&interval=$iv&limit=1000") {
            Out(ChartParsers7955.gate7955(JSONArray(it)))
        }
    }

    private fun geckoSeeds(): List<Job> {
        val out = ArrayList<Job>()
        fun pages(network: String, path: String, n: Int, full: Boolean, origin: String) {
            for (p in 1..n) out += listing(GECKO, origin, "$GECKO_API/$path${if (path.contains('?')) '&' else '?'}page=$p") { body ->
                ChartParsers7955.geckoPools7955(JSONObject(body)).flatMap { geckoPool(network, it, origin, full) }
            }
        }
        // 5.0.7950's lists (all timeframes), then 5.0.7955's new networks and new pools.
        pages("solana", "networks/solana/dexes/pumpswap/pools", 5, true, "g-pumpswap")
        pages("solana", "networks/solana/dexes/pump-fun/pools", 3, true, "g-pumpfun")
        pages("solana", "networks/solana/trending_pools", 3, true, "g-sol-trending")
        pages("solana", "networks/solana/pools", 3, true, "g-sol-top")
        pages("bsc", "networks/bsc/trending_pools", 3, true, "g-bsc-trending")
        pages("bsc", "networks/bsc/pools", 2, true, "g-bsc-top")
        pages("solana", "networks/solana/new_pools", 3, false, "g-sol-new")
        pages("bsc", "networks/bsc/new_pools", 2, false, "g-bsc-new")
        pages("base", "networks/base/trending_pools", 3, false, "g-base-trending")
        pages("base", "networks/base/new_pools", 2, false, "g-base-new")
        pages("eth", "networks/eth/trending_pools", 2, false, "g-eth-trending")
        pages("eth", "networks/eth/new_pools", 1, false, "g-eth-new")
        // V5.0.8807 — owner: "the top 50 performing sol coins of the last 12 months": CoinGecko's Solana meme list ranked by
        // one-year gain, each found on Solana by name; these and the famous runners are served before every other origin.
        out += listing(COINGECKO, ORIGIN_TOP_YEAR_8807, "https://api.coingecko.com/api/v3/coins/markets?vs_currency=usd&category=solana-meme-coins" +
            "&order=market_cap_desc&per_page=250&page=1&price_change_percentage=1y") { body ->
            ColourShape8807.topByYear8807(JSONArray(body), 50).map { name ->
                listing(GECKO, ORIGIN_TOP_YEAR_8807, "$GECKO_API/search/pools?query=${java.net.URLEncoder.encode(name, "UTF-8")}&network=solana") { b ->
                    ChartParsers7955.geckoPools7955(JSONObject(b)).take(1).flatMap { geckoPool("solana", it, ORIGIN_TOP_YEAR_8807, true) }
                }
            }
        }
        for (name in FAMOUS) out += listing(GECKO, "g-famous", "$GECKO_API/search/pools?query=$name&network=solana") { body ->
            ChartParsers7955.geckoPools7955(JSONObject(body)).take(1).flatMap { geckoPool("solana", it, "g-famous", true) }
        }
        return out
    }

    private fun dexScreenerSeeds(): List<Job> {
        val out = ArrayList<Job>()
        val api = "https://api.dexscreener.com"
        for (path in listOf("token-boosts/latest/v1", "token-boosts/top/v1", "token-profiles/latest/v1")) {
            out += listing(DEXS, DEXS, "$api/$path") { body ->
                ChartParsers7955.dexTokens7955(JSONArray(body)).groupBy({ it.first }, { it.second }).flatMap { (chain, addrs) ->
                    addrs.distinct().chunked(30).map { chunk ->
                        listing(DEXS, DEXS, "$api/tokens/v1/$chain/${chunk.joinToString(",")}") { b2 ->
                            ChartParsers7955.dexPairs7955(json(b2)).flatMap { geckoPool(it.network, it.address, DEXS) }
                        }
                    }
                }
            }
        }
        for (q in listOf("pump", "bonk", "solana", "bnb", "base")) {
            out += listing(DEXS, DEXS, "$api/latest/dex/search?q=$q") { body ->
                ChartParsers7955.dexPairs7955(json(body)).take(30).flatMap { geckoPool(it.network, it.address, DEXS) }
            }
        }
        return out
    }

    private fun pumpCoins(body: String): List<Job> {
        val out = ArrayList<Job>()
        val created = try { ChartParsers7955.pumpCreated7968(json(body)) } catch (_: Throwable) { emptyMap() }
        for ((mint, pool) in ChartParsers7955.pumpCoins7955(json(body))) {
            // V5.0.7959 — the v3 candlestick route failed 64/65 live; pump.fun's swap API serves
            // the same candles. Try it first, fall back to v3 once it refuses.
            val v3 = Job("PF|$mint|1m", PUMP, PUMP, ChartLibrary7950.SRC_SOL_MEME, "$PUMP_API/candlesticks/$mint?offset=0&limit=1000&timeframe=1") {
                Out(ChartParsers7955.pumpFun7955(JSONArray(it)))
            }
            val swap = Job("PF|$mint|1m", PUMP, PUMP, ChartLibrary7950.SRC_SOL_MEME, "$PUMP_SWAP_API/v2/coins/$mint/candles?interval=1m&limit=1000&currency=USD", fallback = v3) {
                Out(ChartParsers7955.pumpFun7955(pumpCandleArray7959(it)))
            }
            // V5.0.7968 — the documented candle route (advanced-api-v2, createdTs required) first.
            val c = created[mint] ?: 0L
            out += if (c > 0L) Job("PF|$mint|1m", PUMP, PUMP, ChartLibrary7950.SRC_SOL_MEME, "$PUMP_ADV_API_7968/v2/coins/$mint/candles?interval=1m&limit=1000&currency=USD&createdTs=$c", fallback = swap) {
                Out(ChartParsers7955.pumpFun7955(pumpCandleArray7959(it)))
            } else swap
            if (pool.isNotBlank()) out += geckoPool("solana", pool, PUMP)
            out += keyedMintJobs(mint)
        }
        return out
    }

    internal fun cmcBase9863(key: String): String = "https://pro-api.coinmarketcap.com" + if (key.isBlank()) "/public-api" else ""

    private fun keyedSeeds(): List<Job> {
        val out = ArrayList<Job>()
        val k = keys
        // 9863: one bounded keyless listing request in a library build, not a live admission read.
        // The public endpoint shares IP limits; normal 429/backoff handling still owns the request.
        val cmcBase = cmcBase9863(k.cmc)
        val cmcHeaders = if (k.cmc.isBlank()) emptyMap() else mapOf("X-CMC_PRO_API_KEY" to k.cmc)
        val cmcLimit = if (k.cmc.isBlank()) 20 else 300
        out += listing(CMC, CMC, "$cmcBase/v3/cryptocurrency/listings/latest?limit=$cmcLimit&sort=volume_24h&convert=USD", cmcHeaders) { body ->
            claim(ChartParsers7955.cmcListings7955(JSONObject(body)), if (k.cmc.isBlank()) 10 else 60).flatMap { l -> gateJobs("${l.base}_USDT", CMC, listOf("5m", "1h", "4h")) }
        }
        // The public DEX endpoint is documented but our smoke request was rate-limited. Keep it out of the keyless path until witnessed.
        if (k.cmc.isNotBlank()) {
            out += listing(CMC, CMC, "$cmcBase/v4/dex/spot-pairs/latest?network_slug=solana&dex_slug=raydium&sort=volume_24h&limit=100", cmcHeaders) { body ->
                ChartParsers7955.cmcDexPairs7955(JSONObject(body)).take(40).flatMap { geckoPool("solana", it, CMC) }
            }
        }
        if (k.cryptoCompare.isNotBlank()) {
            val h = mapOf("authorization" to "Apikey ${k.cryptoCompare}")
            out += listing(CRYPTOCOMPARE, CRYPTOCOMPARE, "https://min-api.cryptocompare.com/data/top/totalvolfull?limit=100&tsym=USD", h) { body ->
                claim(ChartParsers7955.cryptoCompareTop7955(JSONObject(body)), 60).flatMap { l ->
                    listOf("histominute", "histohour").map { ep ->
                        crypto(CRYPTOCOMPARE, "CC|${l.id}|$ep", "https://min-api.cryptocompare.com/data/v2/$ep?fsym=${l.id}&tsym=USD&limit=2000", h) { ChartParsers7955.cryptoCompare7955(JSONObject(it)) }
                    }
                }
            }
        }
        if (k.moralis.isNotBlank()) {
            for (kind in listOf("graduated", "new")) {
                out += listing(MORALIS, MORALIS, "$MORALIS_API/token/mainnet/exchange/pumpfun/$kind?limit=25", moralisHeaders()) { body ->
                    ChartParsers7955.moralisTokens7955(JSONObject(body)).take(25).map { mint ->
                        listing(MORALIS, MORALIS, "$MORALIS_API/token/mainnet/$mint/pairs", moralisHeaders()) { b2 ->
                            val pair = ChartParsers7955.moralisBestPair7955(JSONObject(b2)) ?: return@listing emptyList()
                            val to = nowSec()
                            listOf(Job("MO|$pair|1min", MORALIS, MORALIS, ChartLibrary7950.SRC_SOL_MEME, moralisOhlcvUrl(pair, to - 24 * 3600, to), moralisHeaders()) {
                                Out(ChartParsers7955.moralis7955(JSONObject(it)))
                            })
                        }
                    }
                }
            }
        }
        if (k.solanaTracker.isNotBlank()) {
            out += listing(SOLTRACKER, SOLTRACKER, "https://data.solanatracker.io/tokens/trending", solTrackerHeaders()) { body ->
                val to = nowSec()
                ChartParsers7955.solanaTrackerTrending7955(JSONArray(body)).take(30).flatMap { mint ->
                    listOf("1m", "5m").map { t ->
                        Job("ST|$mint|$t", SOLTRACKER, SOLTRACKER, ChartLibrary7950.SRC_SOL_MEME,
                            "https://data.solanatracker.io/chart/$mint?type=$t&time_from=${to - 3 * 86400}&time_to=$to", solTrackerHeaders()) {
                            Out(ChartParsers7955.solanaTracker7955(JSONObject(it)))
                        }
                    }
                }
            }
        }
        return out
    }

    private fun moralisOhlcvUrl(pair: String, fromSec: Long, toSec: Long): String =
        "$MORALIS_API/token/mainnet/pairs/$pair/ohlcv?timeframe=1min&currency=usd&fromDate=$fromSec&toDate=$toSec&limit=1000"

    // ── HTTP ──

    private val http by lazy { com.lifecyclebot.network.SharedHttpClient.base }
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private class Res(val code: Int, val body: String?, val retryAfterSec: Long? = null, val resetHeader: String? = null)

    // ── V5.0.8307 §A_SPENT_QUOTA_WAITS_FOR_ITS_RESET ──
    //
    // 5.0.8306: Codex answered "usage limit" all session and was asked again every rest window; GeckoTerminal 429s were
    // rested on a fixed ladder that ignored Retry-After. A provider's spent quota now rests it until the quota resets (the
    // provider's reset / Retry-After header, else the next UTC day) with no calls in between; a 429 honours Retry-After and
    // widens that provider's own slot gap (narrowed again by successes). Each rest is the provider's own: no other source
    // is touched (pump.fun hosts cool down per host in HostCircuitInterceptor).
    private const val QUOTA_WHY_8307 = "QUOTA_EXHAUSTED"
    private const val PACE_MAX_MULT_8307 = 6L
    private const val PACE_NARROW_AFTER_OK_8307 = 10L

    /** Pure: does this answer say the plan's usage quota (not a per-minute rate) is spent? */
    fun quotaExhausted8307(code: Int, body: String?): Boolean {
        if (code != 200 && code != 402 && code != 403 && code != 429) return false
        val b = body.orEmpty().lowercase()
        if (b.isBlank()) return code == 402
        return b.contains("usage limit") || b.contains("quota") ||
            (b.contains("exceeded") && (b.contains("monthly") || b.contains("credits")))
    }

    /** Pure: when a spent quota resets — the provider's own reset (epoch seconds/ms, or seconds from now), else the next UTC day. */
    fun quotaResetMs8307(nowMs: Long, retryAfterSec: Long?, resetHeader: String?): Long {
        val nextUtcDay = (nowMs / 86_400_000L + 1L) * 86_400_000L
        val r = resetHeader?.trim()?.toLongOrNull()
        val fromHeader = when {
            r == null || r <= 0L -> null
            r > 100_000_000_000L -> r                      // epoch ms
            r > 1_000_000_000L -> r * 1000L                // epoch seconds
            else -> nowMs + r * 1000L                      // seconds from now
        }
        val fromRetry = retryAfterSec?.takeIf { it > 0L }?.let { nowMs + it * 1000L }
        val candidate = fromHeader ?: fromRetry ?: return nextUtcDay
        // A stated reset in the past or more than 31 days out is not believable: the next UTC day stands.
        return if (candidate <= nowMs || candidate - nowMs > 31L * 86_400_000L) nextUtcDay else candidate
    }

    /** Pure: the rest after a 429 — the provider's Retry-After when stated (5 s .. 1 h), else the strike ladder. */
    fun rateLimitRestMs8307(strikes: Int, retryAfterSec: Long?): Long =
        if (retryAfterSec != null && retryAfterSec > 0L) (retryAfterSec * 1000L).coerceIn(5_000L, 3_600_000L)
        else backoffMs7955(429, strikes, false)

    /** Pure: the provider's slot gap after an answer: a 429 doubles it (max [PACE_MAX_MULT_8307]x base); every 10 successes halve the excess. */
    fun nextPaceMs8307(baseGapMs: Long, currentPaceMs: Long, code: Int, okStreak: Long): Long {
        val cur = maxOf(baseGapMs, currentPaceMs)
        return when {
            code == 429 -> (cur * 2).coerceAtMost(baseGapMs * PACE_MAX_MULT_8307)
            code in 200..299 && (okStreak + 1) % PACE_NARROW_AFTER_OK_8307 == 0L -> maxOf(baseGapMs, baseGapMs + (cur - baseGapMs) / 2)
            else -> cur
        }
    }

    private fun pace8307(p: Prov, code: Int) {
        val streak = if (code in 200..299) p.okStreak8307.get() else 0L
        p.paceMs8307 = nextPaceMs8307(p.gapMs, p.paceMs8307, code, streak)
        if (code in 200..299) p.okStreak8307.incrementAndGet() else p.okStreak8307.set(0L)
    }

    /** V5.0.8307 — Codex's plan quota is spent: no Codex call until its reset (the new-token poll and shape repair skip). */
    fun codexQuotaExhausted8307(nowMs: Long = System.currentTimeMillis()): Boolean =
        byId[CODEX]?.let { it.why == QUOTA_WHY_8307 && it.backoffUntilMs > nowMs } ?: false

    fun codexQuotaResetsAtMs8307(): Long = byId[CODEX]?.takeIf { it.why == QUOTA_WHY_8307 }?.backoffUntilMs ?: 0L

    /** Claim [p]'s next slot now (true) or not (false); shared by the build and backfill threads. */
    private fun tryClaim(p: Prov, now: Long): Boolean {
        synchronized(p) {
            if (!hasKey(p) || now < p.backoffUntilMs || now < p.nextAtMs) return false
            p.nextAtMs = now + maxOf(p.gapMs, p.paceMs8307)   // V5.0.8307 — adaptive after 429s
            return true
        }
    }

    /** Wait at most [maxWaitMs] for [p]'s slot (backfill: never queue behind a resting provider). */
    private fun claimWithin(p: Prov, maxWaitMs: Long): Boolean {
        val until = System.currentTimeMillis() + maxWaitMs
        while (true) {
            val now = System.currentTimeMillis()
            if (tryClaim(p, now)) return true
            if (!hasKey(p) || p.backoffUntilMs > now || now >= until) return false
            Thread.sleep((p.nextAtMs - now).coerceIn(50L, 1_000L))
        }
    }

    /** One call on an already-claimed slot; counts it and applies the provider's backoff. */
    private fun call(p: Prov, url: String, headers: Map<String, String>, post: String?): Res {
        p.calls.incrementAndGet()
        val r = try {
            val b = Request.Builder().url(url).header("accept", "application/json").header("user-agent", UA)
                .header(com.lifecyclebot.network.HostCircuitInterceptor.LANE_HEADER_8125, "chart") // V5.0.8125 — own lockout
            for ((k, v) in headers) b.header(k, v)
            if (post != null) b.post(post.toRequestBody(JSON_MT))
            http.newCall(b.build()).execute().use { resp ->
                if (com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)) Res(LOCAL_CIRCUIT_8144, null)
                else {
                    val body = resp.body
                    val tooLarge = body != null && body.contentLength() > MAX_CHART_BODY_BYTES_8375
                    val read = if (tooLarge) null else body?.byteStream()?.use { boundedBody8375(it) }
                    if (body != null && (tooLarge || read == null)) Res(BODY_TOO_LARGE_8375, null)
                    else Res(resp.code, read, resp.header("Retry-After")?.trim()?.toLongOrNull(),
                        resp.header("X-RateLimit-Reset") ?: resp.header("RateLimit-Reset"))   // V5.0.8307
                }
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (_: Throwable) {
            Res(-1, null)
        }
        if (r.code == LOCAL_CIRCUIT_8144) {
            // V5.0.8144 — the local circuit is resting this lane: wait out a short slot, no strike, no backoff climb.
            p.localBlocks8144.incrementAndGet()
            synchronized(p) { p.nextAtMs = maxOf(p.nextAtMs, System.currentTimeMillis() + LOCAL_CIRCUIT_REST_MS_8144) }
            return r
        }
        if (r.code == BODY_TOO_LARGE_8375) {
            oversizedResponses8375.incrementAndGet()
            try { PipelineHealthCollector.labelInc("CHART_SOURCE_OVERSIZE_REFUSED_8375_${p.id.uppercase()}") } catch (_: Throwable) {}
            return r
        }
        val challenge = ChartParsers7955.isChallenge7955(r.code, r.body)
        // V5.0.8307 — a spent plan quota (Codex answers it even inside a 200 GraphQL body) rests the provider until it resets.
        if (p.keyed && !challenge && quotaExhausted8307(r.code, r.body)) {
            p.fail.incrementAndGet()
            val until = quotaResetMs8307(System.currentTimeMillis(), r.retryAfterSec, r.resetHeader)
            synchronized(p) { p.backoffUntilMs = maxOf(p.backoffUntilMs, until); p.why = QUOTA_WHY_8307 }
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CHART_SOURCE_QUOTA_EXHAUSTED_8307_${p.id.uppercase()}")
                ForensicLogger.lifecycle("CHART_SOURCE_QUOTA_EXHAUSTED_8307", "provider=${p.id} restsUntilMs=$until")
            } catch (_: Throwable) {}
            return Res(429, null)
        }
        pace8307(p, r.code)
        if (r.code in 200..299 && !challenge && r.body != null) {
            p.ok.incrementAndGet()
            p.strikes = 0
            return r
        }
        p.fail.incrementAndGet()
        val rest = if (r.code == 429 && !challenge) rateLimitRestMs8307(p.strikes, r.retryAfterSec) else backoffMs7955(r.code, p.strikes, challenge)
        if (rest > 0L) {
            synchronized(p) {
                p.backoffUntilMs = maxOf(p.backoffUntilMs, System.currentTimeMillis() + rest)
                p.strikes = (p.strikes + 1).coerceAtMost(6)
                p.why = failWhy8294(r.code, r.body, challenge)
            }
            if (rest >= 6L * 3_600_000L) try {
                ForensicLogger.lifecycle("CHART_SOURCE_DISABLED_7955", "provider=${p.id} why=${p.why} hours=${rest / 3_600_000L}")
            } catch (_: Throwable) {}
        }
        return Res(if (challenge) 403 else r.code, null)
    }

    // ── build ──

    private const val LONG_REST_MS = 20L * 60_000L

    /**
     * Run every provider's jobs into the library. [done] holds finished candle-job
     * keys (resumable). Returns true when every queue drained, false when the only
     * work left belongs to providers resting longer than 20 minutes (resume later).
     */
    fun build7955(done: MutableSet<String>, checkpoint: () -> Unit, tick: () -> Unit): Boolean {
        refreshKeys(force = true)
        this.done = done
        queues.values.forEach { it.clear() }
        cryptoBases.clear(); pools.clear(); pumpMints.clear()
        cryptoMotifs.set(0); memeMotifs.set(0)
        seedJobs().forEach { enqueue(it) }
        val n = PROVS.size
        var cursor = 0
        var sinceSave = 0
        while (true) {
            tick()
            refreshKeys()
            val now = System.currentTimeMillis()
            val memeIdle = PROVS.none { it.meme && queues[it.id]?.peek() != null && it.backoffUntilMs - now <= LONG_REST_MS }
            val ready = BooleanArray(n) { i ->
                val p = PROVS[i]
                val head = queues[p.id]?.peek()
                head != null && hasKey(p) && now >= p.backoffUntilMs && now >= p.nextAtMs &&
                    (head.key == null || familyAllowed7955(head.source == ChartLibrary7950.SRC_CRYPTO, cryptoMotifs.get(), memeMotifs.get(), memeIdle))
            }
            val i = pickNext7955(ready, cursor)
            if (i < 0) {
                val pending = PROVS.filter { queues[it.id]?.peek() != null }
                // A provider that rests 6 h+ (403 / challenge / plan) or lost its key drops this build's jobs.
                pending.filter { !hasKey(it) || it.backoffUntilMs - now >= 6L * 3_600_000L }.forEach { queues[it.id]?.clear() }
                val live = PROVS.filter { queues[it.id]?.peek() != null }
                if (live.isEmpty()) return true
                if (live.all { it.backoffUntilMs - now > LONG_REST_MS }) return false
                val wait = live.minOf { maxOf(it.nextAtMs, it.backoffUntilMs) - now }
                Thread.sleep(wait.coerceIn(250L, 5_000L))
                continue
            }
            cursor = (i + 1) % n
            val p = PROVS[i]
            if (p.id == GECKO && !geckoFeedReady(p, now)) continue
            if (!tryClaim(p, now)) continue
            val job = queues[p.id]?.poll() ?: continue
            sinceSave += runJob(p, job)
            if (sinceSave >= 2_000) { sinceSave = 0; checkpoint() }
        }
    }

    /** The live candle feed owns GeckoTerminal: never call while it is cooling down or holding its slot. */
    private fun geckoFeedReady(p: Prov, now: Long): Boolean {
        val slot = try { com.lifecyclebot.network.SolanaOhlcvFeed6916.providerSlotWait7809(now) } catch (_: Throwable) { null } ?: return true
        if (!slot.cooldown && slot.waitMs <= 0L) return true
        p.nextAtMs = now + slot.waitMs.coerceIn(1_000L, 15_000L)
        p.skips.incrementAndGet()
        return false
    }

    /** Run one job; returns motifs added. */
    private fun runJob(p: Prov, job: Job): Int {
        val r = call(p, job.url, job.headers, job.post)
        val body = r.body
        if (body == null) {
            if (r.code == LOCAL_CIRCUIT_8144) job.localBlocks8144++ else job.tries++
            when (jobRetry8144(r.code, job.tries, job.localBlocks8144)) {
                "requeue_local", "requeue" -> queues[job.prov]?.add(job.origin, job)
                else -> job.fallback?.let { queues[it.prov]?.add(it.origin, it) }
            }
            return 0
        }
        val out = try { job.parse(body) } catch (_: Throwable) { p.fail.incrementAndGet(); Out() }
        out.more.forEach { enqueue(it) }
        if (job.key == null) return 0
        var motifs = 0
        if (out.bars.size > ChartMotif7950.WINDOW + ChartMotif7950.HORIZON + 2 && job.source >= 0) {
            motifs = ChartLibrary7950.ingestSeries(out.bars, job.source, 40)
            // V5.0.8807 — a meme chart also teaches the colour-run / candle / chart-shape table, one outcome per chart per pattern
            if (job.source == ChartLibrary7950.SRC_SOL_MEME || job.source == ChartLibrary7950.SRC_BSC_MEME)
                ColourShape8807.learnSeries8807(job.key.substringBeforeLast('|'), out.bars)
            if (job.source == ChartLibrary7950.SRC_CRYPTO) cryptoMotifs.addAndGet(motifs.toLong()) else memeMotifs.addAndGet(motifs.toLong())
        }
        p.bars.addAndGet(out.bars.size.toLong())
        done += job.key
        jobsDone.incrementAndGet()
        return motifs
    }

    // ── live backfill ──

    private const val BACKFILL_TICK_MS = 8_000L
    private const val BACKFILL_RETRY_MS = 10L * 60_000L
    private const val BACKFILL_MINUTES = 90
    private val backfillTried = ConcurrentHashMap<String, Long>()
    private val backfillAsked = AtomicLong(0)
    private val backfillSeeded = AtomicLong(0)
    private val backfillBars = AtomicLong(0)
    private val backfillBySource = ConcurrentHashMap<String, AtomicLong>()
    /**
     * V5.0.8144 — a short tape that no source could fill was re-asked every [BACKFILL_RETRY_MS] for as long as it stayed
     * short (every rung, every time). Per mint: one backfill at a time, exponential back-off after a futile one, at most
     * [BACKFILL_ATTEMPTS_PER_HOUR_8144] per hour.
     */
    private const val BACKFILL_ATTEMPTS_PER_HOUR_8144 = 4
    private val backfillGate8144 = com.lifecyclebot.engine.ProofDataCoalescer8144(
        windowMs = 60L * 60_000L, maxAttemptsPerWindow = BACKFILL_ATTEMPTS_PER_HOUR_8144,
        baseRetryMs = BACKFILL_RETRY_MS, maxRetryMs = 60L * 60_000L,
    )
    @Volatile private var backfillStarted = false

    /** BotService start (via ChartLibraryBuilder7950): remember the context for keys and start the backfill thread. */
    fun start7955(context: Context) {
        appCtx = context.applicationContext
        refreshKeys(force = true)
        if (backfillStarted) return
        backfillStarted = true
        Thread({
            try {
                Thread.sleep(45_000L)
                while (true) {
                    try { backfillOnce() } catch (e: InterruptedException) { throw e } catch (_: Throwable) {}
                    Thread.sleep(BACKFILL_TICK_MS)
                }
            } catch (_: InterruptedException) {}
        }, "chart-backfill-7955").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun heldMints(): List<String> = try {
        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807().map { it.mint }.distinct()
    } catch (_: Throwable) { emptyList() }

    /** Pure: the next mint to backfill — held first, then candidates — that is short and not tried recently. */
    fun nextBackfill7955(held: List<String>, candidates: List<String>, liveBars: (String) -> Int, triedAt: (String) -> Long, nowMs: Long, retryMs: Long = BACKFILL_RETRY_MS): String? {
        for (m in held + candidates) {
            if (!com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(m)) continue
            if (nowMs - triedAt(m) < retryMs) continue
            if (liveBars(m) >= ChartMotif7950.WINDOW + 1) continue
            return m
        }
        return null
    }

    private fun backfillOnce() {
        refreshKeys()
        val now = System.currentTimeMillis()
        val mint = nextBackfill7955(heldMints(), ChartReader7950.shortTapes7955(), { ChartReader7950.liveBars7955(it) },
            { m -> if (backfillGate8144.peek8144(m, now) != com.lifecyclebot.engine.ProofDataCoalescer8144.Admit8144.RUN) now else backfillTried[m] ?: 0L }, now) ?: return
        if (backfillGate8144.admit8144(mint, now) != com.lifecyclebot.engine.ProofDataCoalescer8144.Admit8144.RUN) return
        var seeded8144 = false
        try { backfillMint8144(mint, now) { seeded8144 = true } } finally { backfillGate8144.done8144(mint, seeded8144, System.currentTimeMillis()) }
    }

    /** One backfill pass for [mint]; [onSeeded] runs when a source seeded live bars. */
    private fun backfillMint8144(mint: String, now: Long, onSeeded: () -> Unit) {
        backfillTried[mint] = now
        if (backfillTried.size > 3_000) backfillTried.entries.removeIf { now - it.value > BACKFILL_RETRY_MS }
        backfillAsked.incrementAndGet()
        val fromSec = now / 1000L - BACKFILL_MINUTES * 60L
        val toSec = now / 1000L
        val sources: List<Pair<String, () -> List<Bar7950>?>> = listOf(
            // Available local evidence must not wait behind a remote provider's budget.
            "localTape8128" to { LocalTapeBars8128.bars8128(mint, now, BACKFILL_MINUTES * 60_000L, solUsd()) },
            "geckoFeed" to { feedBars(mint) },
            MORALIS to { moralisBars(mint, fromSec, toSec) },
            SOLTRACKER to { keyedBars(SOLTRACKER, "https://data.solanatracker.io/chart/$mint?type=1m&time_from=$fromSec&time_to=$toSec", solTrackerHeaders(), null) { ChartParsers7955.solanaTracker7955(JSONObject(it)) } },
            CODEX to { keyedBars(CODEX, "https://graph.codex.io/graphql", codexHeaders(), codexBody(mint, fromSec, toSec)) { ChartParsers7955.codex7955(JSONObject(it)) } },
            BITQUERY to { keyedBars(BITQUERY, "https://streaming.bitquery.io/eap", bitqueryHeaders(), bitqueryBody(mint, now - BACKFILL_MINUTES * 60_000L)) { ChartParsers7955.bitquery7955(JSONObject(it)) } },
        )
        for ((name, fetch) in sources) {
            val bars = try { fetch() } catch (e: InterruptedException) { throw e } catch (_: Throwable) { null }
            if (bars == null || bars.size < 5) continue
            // Live tape volumes are SOL; Bitquery already reports the SOL side, but its PRICES are
            // SOL per token (V5.0.7955 review) and the tape is USD: convert, or skip with no SOL price.
            val sol = solUsd()
            val ready = if (name == BITQUERY) {
                if (!(sol > 0.0)) continue
                bars.map { it.copy(o = it.o * sol, h = it.h * sol, l = it.l * sol, c = it.c * sol) }
            } else usdBarsToSol7955(bars, sol)
            val seeded = ChartReader7950.seedBars7955(mint, ready, now)
            if (seeded > 0) {
                onSeeded()
                backfillSeeded.incrementAndGet()
                backfillBars.addAndGet(seeded.toLong())
                backfillBySource.computeIfAbsent(name) { AtomicLong(0) }.incrementAndGet()
                try { PipelineHealthCollector.labelInc("CHART_BACKFILL_7955_${name.uppercase()}") } catch (_: Throwable) {}
            }
            return
        }
    }

    private fun solUsd(): Double = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }

    /** Pure: USD-volume candles -> SOL-volume candles (no SOL price -> zero volume, no split). */
    fun usdBarsToSol7955(bars: List<Bar7950>, solUsdPrice: Double): List<Bar7950> = bars.map { b ->
        val v = com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(b.v, solUsdPrice)
        val bv = com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(b.buyV, solUsdPrice)
        if (v.isFinite()) b.copy(v = v, buyV = if (bv.isFinite()) bv else Double.NaN) else b.copy(v = 0.0, buyV = Double.NaN)
    }

    /** The app's USD candle feed (GeckoTerminal and observed local bars), paced by its own gate. */
    private fun feedBars(mint: String): List<Bar7950>? {
        val c = kotlinx.coroutines.runBlocking {
            com.lifecyclebot.network.SolanaOhlcvFeed6916.queuedAnswer8402(mint, "1m", BACKFILL_MINUTES, "", 2, timeoutMs = 3_000L).rows
        }
        if (c.isEmpty()) return null
        return c.mapNotNull { k ->
            ChartParsers7955.bar7955(k.ts, if (k.openUsd > 0.0) k.openUsd else k.priceUsd, if (k.highUsd > 0.0) k.highUsd else k.priceUsd,
                if (k.lowUsd > 0.0) k.lowUsd else k.priceUsd, k.priceUsd, k.vol)
        }
    }

    private fun keyedBars(id: String, url: String, headers: Map<String, String>, post: String?, parse: (String) -> List<Bar7950>): List<Bar7950>? {
        val p = byId[id] ?: return null
        if (!hasKey(p) || !claimWithin(p, 3_000L)) return null
        val body = call(p, url, headers, post).body ?: return null
        return parse(body).also { p.bars.addAndGet(it.size.toLong()) }
    }

    /**
     * V5.0.8169 — Codex one-minute candles for [mint] (USD prices, traded minutes only) as app candles, for the setup
     * shape repair when the keyless feed is cooling / empty and Birdeye is out of budget (5.0.8168: codex 63/63 ok while
     * the shape repair ended unresolved 295 times). Null when Codex has no key, is resting, or its slot is not free
     * within 3 s (never queued behind a resting provider). Preserve the provider's USD interval volume.
     */
    fun codexCandles8169(mint: String, minutes: Int = 90, nowMs: Long = System.currentTimeMillis()): List<com.lifecyclebot.data.Candle>? {
        return codexCandles8521(mint, 1, minutes, nowMs)
    }

    /** The same paced, existing chart source for each actual requested timeframe. */
    fun codexCandles8521(mint: String, timeframeMinutes: Int, count: Int,
                         nowMs: Long = System.currentTimeMillis()): List<com.lifecyclebot.data.Candle>? {
        if (mint.isBlank()) return null
        if (timeframeMinutes !in setOf(1, 5, 15, 60, 240)) return null
        refreshKeys()
        val toSec = nowMs / 1000L
        val intervalSec = timeframeMinutes * 60L
        val provider = byId[CODEX] ?: return null
        if (!hasKey(provider) || !claimWithin(provider, 3_000L)) return null
        val body = call(provider, "https://graph.codex.io/graphql", codexHeaders(),
            codexBody(mint, toSec - count.coerceIn(2, 300) * intervalSec, toSec, timeframeMinutes.toString())).body ?: return null
        return codexCandlesFromJson8521(JSONObject(body), timeframeMinutes).also { provider.bars.addAndGet(it.size.toLong()) }
    }

    internal fun codexCandlesFromJson8521(root: JSONObject, timeframeMinutes: Int): List<com.lifecyclebot.data.Candle> {
        if (timeframeMinutes !in setOf(1, 5, 15, 60, 240)) return emptyList()
        val raw = root.optJSONObject("data")?.optJSONObject("getBars") ?: return emptyList()
        val times = raw.optJSONArray("t") ?: return emptyList()
        val volumes = raw.optJSONArray("volume")
        val observedVolumes = HashMap<Long, Double>()
        for (i in 0 until times.length()) {
            val seconds = times.optLong(i, 0L)
            val at = if (seconds in 1L..99_999_999_999L) seconds * 1000L else seconds
            val v = volumes?.optString(i)?.toDoubleOrNull()
            if (at > 0L && v != null && v.isFinite() && v >= 0.0) observedVolumes[at] = v
        }
        return ChartParsers7955.codex7955(root).map { b ->
            val volume = observedVolumes[b.t]
            com.lifecyclebot.data.Candle(
                ts = b.t, priceUsd = b.c, marketCap = 0.0, volumeH1 = 0.0, volume24h = volume ?: 0.0,
                highUsd = b.h, lowUsd = b.l, openUsd = b.o,
                intervalMs8521 = timeframeMinutes * 60_000L, periodVolumeUsd8521 = volume,
            )
        }
    }

    /**
     * V5.0.8179 — one Codex GraphQL POST ([query] = the JSON body) on Codex's own slot, key and backoff, for
     * ChainLaunchFeed8179's new-token poll. The raw body, or null when Codex has no key, is resting, its slot is not free
     * within 3 s, or the call failed.
     */
    /** V5.0.8287 — is a Codex key configured? (no key: callers report NO_KEY and do not poll) */
    fun codexKeyed8287(): Boolean = try {
        refreshKeys()
        byId[CODEX]?.let { hasKey(it) } ?: false
    } catch (_: Throwable) { false }

    fun codexGraphql8179(query: String): String? {
        refreshKeys()
        val p = byId[CODEX] ?: return null
        if (!hasKey(p) || !claimWithin(p, 3_000L)) return null
        return call(p, "https://graph.codex.io/graphql", codexHeaders(), query).body
    }

    private fun moralisBars(mint: String, fromSec: Long, toSec: Long): List<Bar7950>? {
        val p = byId[MORALIS] ?: return null
        if (!hasKey(p) || !claimWithin(p, 3_000L)) return null
        val pairs = call(p, "$MORALIS_API/token/mainnet/$mint/pairs", moralisHeaders(), null).body ?: return null
        val pair = ChartParsers7955.moralisBestPair7955(JSONObject(pairs)) ?: return null
        return keyedBars(MORALIS, moralisOhlcvUrl(pair, fromSec, toSec), moralisHeaders(), null) { ChartParsers7955.moralis7955(JSONObject(it)) }
    }

    // ── diag ──

    /** One line per provider: calls, ok, fail, bars, rest / disabled, key. */
    fun diagLines7955(nowMs: Long = System.currentTimeMillis()): List<String> {
        val out = ArrayList<String>(PROVS.size + 2)
        out += "chart sources (§7955): jobsDone=${jobsDone.get()} queued=${jobsQueued.get()} skippedDone=${jobsSkippedDone.get()} " +
            "pending=${queues.values.sumOf { it.size() }} motifs[crypto=${cryptoMotifs.get()} meme=${memeMotifs.get()}] " +
            "oversizeRefused8375=${oversizedResponses8375.get()} maxBodyBytes8375=$MAX_CHART_BODY_BYTES_8375"
        for (p in PROVS) {
            val state = when {
                p.keyed && !hasKey(p) -> "no key"
                p.backoffUntilMs - nowMs >= 6L * 3_600_000L -> "disabled ${(p.backoffUntilMs - nowMs) / 60_000L}m (${p.why})"
                p.backoffUntilMs > nowMs -> "backoff ${(p.backoffUntilMs - nowMs) / 1_000L}s (${p.why})"
                else -> "ok"
            }
            val key = if (p.id == CMC && keyOf(p.id).isBlank()) "keyless" else if (!p.keyed) "free" else if (hasKey(p)) "present" else "missing"
            out += "  ${p.id.padEnd(14)} calls=${p.calls.get()} ok=${p.ok.get()} fail=${p.fail.get()} bars=${p.bars.get()} " +
                "skips=${p.skips.get()} local=${p.localBlocks8144.get()} queue=${queues[p.id]?.size() ?: 0} state=$state key=$key"
        }
        out += "  backfill       asked=${backfillAsked.get()} seeded=${backfillSeeded.get()} bars=${backfillBars.get()} " +
            "by=${backfillBySource.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} short=${ChartReader7950.shortTapes7955().size}"
        // V5.0.8144 — futile-call coalescing, local-circuit refusals, traffic lanes, the Helius tape and missing features.
        out += "  backfillGate8144 ${backfillGate8144.line8144()} localBlocks=${PROVS.sumOf { it.localBlocks8144.get() }}"
        out += "  " + (try { com.lifecyclebot.network.ProofDataLanes8144.statusLine8144() } catch (_: Throwable) { "lanes8144 -" })
        out += "  " + (try { com.lifecyclebot.network.HeliusRateGate8191.statusLine8191(nowMs) } catch (_: Throwable) { "heliusRps8191 -" })
        out += "  " + (try { com.lifecyclebot.engine.DataPipeline8191.statusLine8191() } catch (_: Throwable) { "pipeline8191 -" })
        out += "  " + (try { com.lifecyclebot.engine.truth.ProofDataSwapTape8144.statusLine8144() } catch (_: Throwable) { "heliusTape8144 -" })
        out += "  " + (try { com.lifecyclebot.network.PumpSwapTape8307.statusLine8307() } catch (_: Throwable) { "pumpSwapTape8307 -" })
        out += "  " + (try { com.lifecyclebot.engine.ProofDataFeatureCoverage8144.statusLine8144(nowMs) } catch (_: Throwable) { "features8144 -" })
        // V5.0.8169 — which source filled each setup input (or why none could), and which feeds reached the trade tape.
        out += "  " + (try { com.lifecyclebot.engine.truth.SetupFeatureResolver8169.statusLine8169() } catch (_: Throwable) { "features8169 -" })
        out += "  " + (try { com.lifecyclebot.engine.truth.TradeTape8100.statusLine8169(nowMs) } catch (_: Throwable) { "tape8169 -" })
        out += "  " + (try { com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.deferralLine8144() } catch (_: Throwable) { "deferrals8144 -" })
        return out
    }

    /** Short summary for the builder's status line. */
    fun summary7955(): String =
        "jobsDone=${jobsDone.get()} pending=${queues.values.sumOf { it.size() }} skippedDone=${jobsSkippedDone.get()} " +
            "geckoFeedBusy=${byId[GECKO]?.skips?.get() ?: 0} oversize=${oversizedResponses8375.get()} " +
            "live=${PROVS.count { it.calls.get() > 0 && it.ok.get() > 0 }}/${PROVS.size}"
}
