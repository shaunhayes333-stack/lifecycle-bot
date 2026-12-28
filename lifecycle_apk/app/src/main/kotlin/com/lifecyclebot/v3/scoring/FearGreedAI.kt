package com.lifecyclebot.v3.scoring

import com.lifecyclebot.network.SharedHttpClient

import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.scanner.CandidateSnapshot
import com.lifecyclebot.engine.ErrorLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * V3 Fear & Greed Index AI
 * 
 * Uses the Alternative.me Crypto Fear & Greed Index (FREE, no API key required)
 * https://alternative.me/crypto/fear-and-greed-index/
 * 
 * The index ranges from 0-100:
 *   0-24:  Extreme Fear (historically good buying opportunity)
 *   25-44: Fear
 *   45-55: Neutral
 *   56-75: Greed
 *   76-100: Extreme Greed (historically time to be cautious)
 * 
 * TRADING LOGIC:
 * - Extreme Fear + good setup = bonus points (buy when others are fearful)
 * - Extreme Greed + weak setup = penalty (don't FOMO)
 * - Neutral = no adjustment
 * 
 * API: GET https://api.alternative.me/fng/?limit=1
 * Rate limit: ~30 requests/minute (we cache for 5 minutes)
 */
class FearGreedAI : ScoringModule {
    override val name = "feargreed"
    
    companion object {
        private const val TAG = "FearGreedAI"
        private const val API_URL = "https://api.alternative.me/fng/?limit=1"
        private const val CACHE_DURATION_MS = 5 * 60 * 1000L  // 5 minutes

        // V5.0.4111 — class-level learning brain.
        private val brain = com.lifecyclebot.engine.LayerBrain.register("FearGreedAI", nFeatures = 3)
        
        private val client = SharedHttpClient.builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        
        // Cached data
        private data class FearGreedData(
            val value: Int,
            val classification: String,
            val timestamp: Long
        )
        
        private val cachedData = AtomicReference<FearGreedData?>(null)
        internal class RefreshGate9793 {
            private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
            @Volatile private var attemptedAt = 0L

            // Reserve before sampling the clock. A preempted caller must not reuse
            // a due verdict after another worker has already finished the fetch.
            fun claim(clock: () -> Long): Boolean {
                if (!busy.compareAndSet(false, true)) return false
                var reserved = false
                try {
                    val now = clock()
                    if (!due9793(attemptedAt, now)) return false
                    attemptedAt = now
                    reserved = true
                    return true
                } finally {
                    if (!reserved) busy.set(false)
                }
            }

            fun finish() { busy.set(false) }
        }
        private val refreshGate9793 = RefreshGate9793()
        private val behindReads9793 = java.util.concurrent.atomic.AtomicLong(0)

        /** Pure (V5.0.9793): is a read due, [CACHE_DURATION_MS] after the last attempt, answered or not? */
        internal fun due9793(lastAttemptMs: Long, nowMs: Long): Boolean = lastAttemptMs <= 0L || nowMs - lastAttemptMs !in 0L until CACHE_DURATION_MS

        /**
         * V5.0.9793 — the index is read behind the caller, one read at a time, at most once every [CACHE_DURATION_MS] whether it
         * answered or not. Before, a failed read set no time, so every decision pass read it again on its own thread (his 16:20
         * CPU sample: 8 reads inside the decision pass, 37.0 s of wall time, 4.6 s each).
         */
        private fun refreshBehind9793() {
            if (!refreshGate9793.claim { System.currentTimeMillis() }) return
            try {
                Thread({ try { fetchIndex() } finally { refreshGate9793.finish() } }, "fear-greed-9793").apply { isDaemon = true }.start()
                behindReads9793.incrementAndGet()
            } catch (_: Throwable) { refreshGate9793.finish() }
        }

        /** Fetch the Fear & Greed Index; called only from [refreshBehind9793]. */
        private fun fetchIndex(): FearGreedData? {
            val cached = cachedData.get()
            return try {
                val request = Request.Builder()
                    .url(API_URL)
                    .get()
                    .build()
                
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        ErrorLogger.debug(TAG, "API error: ${response.code}")
                        return cached
                    }
                    
                    val body = response.body?.string() ?: return cached
                    val json = JSONObject(body)
                    val dataArray = json.optJSONArray("data")
                    
                    if (dataArray == null || dataArray.length() == 0) {
                        ErrorLogger.debug(TAG, "No data in response")
                        return cached
                    }
                    
                    val item = dataArray.getJSONObject(0)
                    val value = item.optString("value", "50").toIntOrNull() ?: 50
                    val classification = item.optString("value_classification", "Neutral")
                    val ts = item.optString("timestamp", "0").toLongOrNull() ?: 0L
                    
                    val data = FearGreedData(value, classification, ts)
                    cachedData.set(data)
                    ErrorLogger.debug(TAG, "Fetched F&G: $value ($classification)")
                    data
                }
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "Fetch error: ${e.message}")
                cached
            }
        }

        fun line9793(): String = "fearGreed9793{held=${cachedData.get()?.value ?: "-"} readsBehind=${behindReads9793.get()} decides=0}"
    }
    
    /**
     * V5.0.9793 §A_MARKET_INDEX_IS_NOT_THIS_COINS_EVIDENCE (R256) — owner, 28 Dec 2026: "0 averages should have influence. aggregate
     * data and scoring is banned"; "it cant go backwards the longer it runs". This component blended the market-wide crypto Fear
     * & Greed index (alternative.me, one number for the whole market, 70 %) with BehaviorAI's internal sentiment (a running read
     * of the bot's own past outcomes, 30 %) and a pooled layer bias, and moved every coin's score by up to 10 points on them. None
     * of the three is the coin's own evidence, and the internal one moved with how the run had gone. It now scores 0 for every
     * coin; the index is still read, behind the call, and named in the reason. Nothing is fetched on the decision thread.
     */
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        refreshBehind9793()
        val held = cachedData.get()
        return ScoreComponent(
            name = name,
            value = 0,
            reason = "F&G ${held?.let { "${it.value} ${it.classification}" } ?: "N/A"}: market-wide, not this coin's evidence (R256)",
        )
    }
}
