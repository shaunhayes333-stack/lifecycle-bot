package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit

/**
 * V5.9.483 — Dynamic Jito tip fetcher.
 *
 * Operator earlier-session log showed repeated:
 *   ⚠️ Jito failed: transaction #0 could not be decoded, falling back to normal RPC
 *   ⚠️ Jito failed: Network congested. Endpoint is globally rate limited.
 *
 * Static `c.jitoTipLamports` (default 10_000) is too low during congestion;
 * Jito's relay rejects the bundle and we fall back to plain RPC, which is
 * slow → tx lands late → on-chain price has moved → 0x1788/0x1789 slippage
 * fail.
 *
 * Solution per Jito docs: fetch live tip floor from
 *   https://bundles.jito.wtf/api/v1/bundles/tip_floor
 * and use the 75th percentile (`landed_tips_75th_percentile`) as the actual
 * tip amount. Auto-rises during congestion, drops back during quiet periods,
 * always landing in the top 25% of bundles.
 *
 * We cache the value for 30 seconds — Jito's API is rate-limited and tip
 * floors don't move that fast. On API failure we fall back to a static
 * default (caller-supplied), so this is purely an optimization with zero
 * downside risk.
 */
object JitoTipFetcher {
    private const val TAG = "JitoTipFetcher"
    private const val URL_STR = "https://bundles.jito.wtf/api/v1/bundles/tip_floor"
    private const val CACHE_TTL_MS = 30_000L  // 30s

    @Volatile private var cachedTipLamports: Long = -1L
    @Volatile private var cacheTimestampMs: Long = 0L
    private val fetchInFlight = AtomicLong(0L)
    private val httpClient = SharedHttpClient.builder()
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    /**
     * Returns the current 75th-percentile Jito bundle tip in lamports.
     * Caches for 30s. On API failure or before first successful fetch,
     * returns `staticFallback` so callers keep working.
     */
    fun getDynamicTip(staticFallback: Long): Long {
        val now = System.currentTimeMillis()
        val cached = cachedTipLamports
        val cacheAge = now - cacheTimestampMs

        // Cache hit — return immediately.
        if (cached > 0 && cacheAge < CACHE_TTL_MS) {
            return cached
        }

        // V5.0.9231 — superseded the synchronous refresh: the live buy path called this up to five times per buy (plan,
        // ticket args, the Jupiter leg, the sign, the Sender tip) and a stale cache made each call a blocking GET of up to
        // 4 s; a failed fetch never stamped the cache, so every later call blocked again. The refresh now runs off the
        // caller's thread; the caller always gets the last landed tip (or its static fallback) at once.
        refreshAsync9231(now)
        servedStale9231.incrementAndGet()
        return if (cached > 0) cached else staticFallback
    }

    // ── V5.0.9231 §A_BUY_NEVER_WAITS_ON_THE_TIP — the tip floor refreshes in the background; a failure backs off 15 s. ──
    private const val FAIL_BACKOFF_MS_9231 = 15_000L
    @Volatile private var failedAtMs9231 = 0L
    private val servedStale9231 = AtomicLong(0L)
    private val refreshOk9231 = AtomicLong(0L)
    private val refreshFail9231 = AtomicLong(0L)
    @Volatile private var lastMs9231 = -1L

    /** Pure: may a refresh start at [nowMs] (the cache is stale, and the last failure is older than the back-off)? */
    internal fun refreshDue9231(nowMs: Long, cacheAtMs: Long, failedAtMs: Long): Boolean =
        nowMs - cacheAtMs >= CACHE_TTL_MS && nowMs - failedAtMs >= FAIL_BACKOFF_MS_9231

    private fun refreshAsync9231(now: Long) {
        if (!refreshDue9231(now, cacheTimestampMs, failedAtMs9231)) return
        if (!fetchInFlight.compareAndSet(0L, now)) return
        try {
            Thread({
                val t0 = System.currentTimeMillis()
                try {
                    val prev = cachedTipLamports
                    val fresh = fetchFromApi()
                    if (fresh > 0) {
                        cachedTipLamports = fresh
                        cacheTimestampMs = System.currentTimeMillis()
                        refreshOk9231.incrementAndGet()
                        if (prev <= 0 || kotlin.math.abs(fresh - prev) > 5000) {
                            ErrorLogger.info(TAG, "🎯 Jito tip refreshed: ${fresh}lamp (~${fresh / 1_000_000_000.0} SOL) [75th pct, cached 30s]")
                        }
                    }
                } catch (e: Exception) {
                    failedAtMs9231 = System.currentTimeMillis()
                    refreshFail9231.incrementAndGet()
                    ErrorLogger.warn(TAG, "⚠️ Jito tip fetch failed: ${e.message?.take(80)} — serving the last tip; retry in 15 s")
                } finally {
                    lastMs9231 = System.currentTimeMillis() - t0
                    fetchInFlight.set(0L)
                }
            }, "AATE-jito-tip-9231").apply { isDaemon = true }.start()
        } catch (_: Throwable) { fetchInFlight.set(0L) }
    }

    fun statusLine9231(): String =
        "jitoTip9231[tip=${cachedTipLamports}lamp age=${if (cacheTimestampMs > 0L) "${(System.currentTimeMillis() - cacheTimestampMs) / 1000}s" else "-"} " +
            "refreshOk=${refreshOk9231.get()} refreshFail=${refreshFail9231.get()} lastFetch=${lastMs9231}ms servedWhileRefreshing=${servedStale9231.get()} " +
            "rule=the tip floor refreshes off the buy thread; a buy never waits on it]"

    private fun fetchFromApi(): Long {
        val request = Request.Builder().url(URL_STR)
            .header("Accept", "application/json")
            .header("User-Agent", "LifecycleBot/5.9 JitoTipFetcher")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RuntimeException("HTTP ${response.code}")
            val body = response.body?.string() ?: throw RuntimeException("empty response")
            val arr = JSONArray(body)
            if (arr.length() == 0) {
                throw RuntimeException("empty array response")
            }
            val first = arr.getJSONObject(0)
            // Jito returns floats in SOL — convert to lamports.
            val tipSol = first.optDouble("landed_tips_75th_percentile", 0.00001)
            val lamports = (tipSol * 1_000_000_000.0).toLong()
            // Sanity bound: 1k - 1M lamports (0.000001 - 0.001 SOL).
            return lamports.coerceIn(1_000L, 1_000_000L)
        }
    }
}
