package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * V5.0.8128 — the holder count's producer.
 *
 * Audit: Candle.holderCount had no producer, so ts.peakHolderCount, holderGrowthRate and every
 * lane / scorer reading history.last().holderCount saw 0 on every token. Jupiter Tokens v2 carries
 * `holderCount` per token: the market sweep already parses it into Row.holders, and a mint the sweep
 * did not list is asked through `/tokens/v2/search` — once per mint per 10 min, at most one request
 * every 3 s overall (the same host serves the sweep's lists). No answer stays null, never a guess.
 *
 * V5.0.9855 §EVERY_WATCHED_COIN_EVERY_3_SECONDS (R400) — research top 10, item 8 (29 Dec): Jupiter's /tokens/v2/search takes up
 * to 100 mints comma-separated in one call (developers.jup.ag/docs/tokens.md), and each answer carries holderCount,
 * organicScore, audit.topHoldersPercentage and stats5m (numBuys, numSells, buyVolume, sellVolume, numOrganicBuyers). This client
 * asked ONE mint per 3 s request and each mint at most once per 10 min. Every mint a caller asks about is now watched for
 * [WATCH_MS_9854]; each 3 s request carries up to [BATCH_9854] watched mints, the stalest first, so with 100 or fewer watched
 * coins each one is refreshed every 3 s at the same request rate. The host is api.jup.ag (Jupiter's documented host; it said it
 * plans to retire lite-api.jup.ag), with the app's Jupiter key when it has one (keyless is 0.5 requests a second; one in 3 s
 * stays under it). Every answer is per coin and stamped with its own time; a miss stays a miss.
 */
object JupiterHolders8128 {
    private const val SEARCH_URL_8128 = "https://api.jup.ag/tokens/v2/search?query="   // V5.0.9855 — was lite-api.jup.ag
    const val REFRESH_MS_8128 = 10L * 60_000L
    private const val MIN_SPACING_MS_8128 = 3_000L
    internal const val BATCH_9854 = 100
    internal const val WATCH_MS_9854 = 2L * 60_000L
    private const val HOST_KEY_9854 = "jupiter-tokens-search-9854"

    /** V5.0.9855 (R400): one coin's Jupiter token read at its own time; every field null when Jupiter gave none. */
    data class Read9854(
        val holders: Int?, val organicScore: Double?, val topHoldersPct: Double?,
        val buys5m: Int?, val sells5m: Int?, val buyVolume5m: Double?, val sellVolume5m: Double?, val organicBuyers5m: Int?,
        val atMs: Long,
    )
    private val cache8128 = ConcurrentHashMap<String, Read9854>()
    private val watched9854 = ConcurrentHashMap<String, Long>()
    private val asks8128 = RequestPacer8128()
    private val batches9854 = java.util.concurrent.atomic.AtomicLong(0L)
    private val coinsRead9854 = java.util.concurrent.atomic.AtomicLong(0L)
    private val misses9854 = java.util.concurrent.atomic.AtomicLong(0L)
    private val started9854 = java.util.concurrent.atomic.AtomicBoolean(false)

    internal class RequestPacer8128 {
        private val askedAt = HashMap<String, Long>()
        private var lastRequestAtMs = 0L

        @Synchronized fun reserve(mint: String, nowMs: Long, refreshMs: Long): Boolean {
            if (!askDue8128(askedAt[mint], lastRequestAtMs, nowMs, refreshMs)) return false
            askedAt[mint] = nowMs
            lastRequestAtMs = nowMs
            return true
        }

        @Synchronized fun rejected(mint: String, nowMs: Long) {
            askedAt.remove(mint, nowMs)
        }

        @Synchronized fun prune(nowMs: Long): Boolean {
            if (askedAt.size <= 5_000) return false
            askedAt.entries.removeIf { nowMs - it.value > REFRESH_MS_8128 }
            return true
        }
    }

    private val http = SharedHttpClient.builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val ticker9854: java.util.concurrent.ScheduledExecutorService by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "jup-holders-8128").apply { isDaemon = true } }
    }

    /** Pure: [mint]'s holderCount in a `/tokens/v2/search` body; null when absent or not positive. */
    fun parseHolders8128(body: String?, mint: String): Int? = parseAll9854(body, 0L)[mint]?.holders

    /** Pure (V5.0.9855): every coin's read in one `/tokens/v2/search` body, by mint; a field Jupiter left out stays null. */
    fun parseAll9854(body: String?, atMs: Long): Map<String, Read9854> {
        if (body.isNullOrBlank()) return emptyMap()
        val arr = try { JSONArray(body.trim()) } catch (_: Throwable) { return emptyMap() }
        val out = HashMap<String, Read9854>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            if (id.isBlank()) continue
            fun posInt(x: Any?): Int? = (x as? Number)?.toInt()?.takeIf { it > 0 }
            fun num(x: Any?): Double? = (x as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 }
            fun count(x: Any?): Int? = (x as? Number)?.toInt()?.takeIf { it >= 0 }
            val audit = o.optJSONObject("audit")
            val s5 = o.optJSONObject("stats5m")
            out[id] = Read9854(
                holders = posInt(o.opt("holderCount")),
                organicScore = num(o.opt("organicScore")),
                topHoldersPct = audit?.let { num(it.opt("topHoldersPercentage")) },
                buys5m = s5?.let { count(it.opt("numBuys")) }, sells5m = s5?.let { count(it.opt("numSells")) },
                buyVolume5m = s5?.let { num(it.opt("buyVolume")) }, sellVolume5m = s5?.let { num(it.opt("sellVolume")) },
                organicBuyers5m = s5?.let { count(it.opt("numOrganicBuyers")) },
                atMs = atMs,
            )
        }
        return out
    }

    /** Pure: a mint may be asked again only [REFRESH_MS_8128] after its last ask, and the host only every 3 s. */
    fun askDue8128(lastAskMs: Long?, lastAnyRequestMs: Long, nowMs: Long, refreshMs: Long = REFRESH_MS_8128): Boolean =
        (lastAskMs == null || nowMs - lastAskMs >= refreshMs) && nowMs - lastAnyRequestMs >= MIN_SPACING_MS_8128

    /**
     * Pure (V5.0.9855, R400): the mints the next 3 s request carries: those asked about in the last [WATCH_MS_9854], the
     * stalest read first (never read before anything read), at most [BATCH_9854].
     */
    fun batch9854(watched: Map<String, Long>, readAt: (String) -> Long?, nowMs: Long): List<String> =
        watched.entries.asSequence()
            .filter { nowMs - it.value in 0L..WATCH_MS_9854 }
            .map { it.key }
            .sortedBy { readAt(it) ?: Long.MIN_VALUE }
            .take(BATCH_9854)
            .toList()

    /**
     * [mint]'s holder count: the latest market sweep row first, else this cache. Never blocks; asking watches the coin, and the
     * 3 s request reads it with the other watched coins.
     */
    fun holders8128(mint: String, nowMs: Long = System.currentTimeMillis(), refreshMs: Long = REFRESH_MS_8128): Int? {
        if (mint.length < 32) return null
        watch9854(mint, nowMs)
        val swept = try { com.lifecyclebot.engine.market.MarketSweep7297.holdersFor8128(mint, nowMs) } catch (_: Throwable) { null }
        if (swept != null) return swept
        val e = cache8128[mint] ?: return null
        if (nowMs - e.atMs >= 3 * maxOf(refreshMs, MIN_SPACING_MS_8128)) return null
        return e.holders
    }

    /**
     * V5.0.8798 — a launch's holder count moves by the minute: LanePlaybook7907 asks a coin under an hour old every
     * [YOUNG_REFRESH_MS_8798] (the host's 3 s spacing still bounds the total), so two counts minutes apart give its velocity.
     */
    const val YOUNG_REFRESH_MS_8798 = 2L * 60_000L

    private fun watch9854(mint: String, nowMs: Long) {
        watched9854[mint] = nowMs
        if (watched9854.size > 4 * BATCH_9854) watched9854.entries.removeIf { nowMs - it.value > WATCH_MS_9854 }
        if (started9854.compareAndSet(false, true)) try {
            ticker9854.scheduleWithFixedDelay({ try { tick9854(System.currentTimeMillis()) } catch (_: Throwable) {} },
                0L, MIN_SPACING_MS_8128, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { started9854.set(false) }
    }

    private fun tick9854(nowMs: Long) {
        val mints = batch9854(watched9854, { cache8128[it]?.atMs }, nowMs)
        if (mints.isEmpty() || !asks8128.reserve(HOST_KEY_9854, nowMs, MIN_SPACING_MS_8128)) return
        val at = System.currentTimeMillis()
        val reads = parseAll9854(get8128(SEARCH_URL_8128 + mints.joinToString(",")), at)
        batches9854.incrementAndGet()
        for (mint in mints) {
            val r = reads[mint]
            if (r == null) { misses9854.incrementAndGet(); continue }
            coinsRead9854.incrementAndGet()
            cache8128[mint] = r
            // V5.0.8798 — every answer is a holder fact at its own time (the velocity reads two of them)
            val h = r.holders ?: continue
            try { com.lifecyclebot.engine.truth.TokenFacts.writeHolders8798(mint, h, "JUPITER_SEARCH_8128", at) } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc(if (reads.isEmpty()) "JUP_HOLDERS_MISS_8128" else "JUP_HOLDERS_HIT_8128") } catch (_: Throwable) {}
        if (asks8128.prune(nowMs) || cache8128.size > 5_000) cache8128.entries.removeIf { nowMs - it.value.atMs > 3 * REFRESH_MS_8128 }
    }

    /** V5.0.9855 (R400): requests made, coins read, coins asked and not answered, coins watched now. */
    fun line9854(nowMs: Long = System.currentTimeMillis()): String =
        "jupiterTokens9854[batches=${batches9854.get()} coinsRead=${coinsRead9854.get()} missed=${misses9854.get()} " +
            "watched=${watched9854.values.count { nowMs - it in 0L..WATCH_MS_9854 }} cached=${cache8128.size}]"

    private fun get8128(url: String): String? = try {
        val key = try { com.lifecyclebot.data.DefaultKeys.JUPITER } catch (_: Throwable) { "" }
        val req = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AATE")
            .apply { if (key.isNotBlank()) header("x-api-key", key) }
            .build()
        http.newCall(req).execute().use { resp ->
            if (HostCircuitInterceptor.isSyntheticBlock(resp) || !resp.isSuccessful) {
                try { PipelineHealthCollector.labelInc("JUP_HOLDERS_8128_HTTP_${resp.code}") } catch (_: Throwable) {}
                null
            } else resp.body?.string()
        }
    } catch (e: Exception) {
        ErrorLogger.debug("JupiterHolders8128", "search failed: ${e.message}")
        null
    }
}
