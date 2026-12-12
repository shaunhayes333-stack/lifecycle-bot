package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient

import kotlinx.coroutines.cancel
import android.content.Context
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.network.BirdeyeApi
import com.lifecyclebot.network.CoinGeckoTrending
import com.lifecyclebot.network.DexscreenerApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * ScannerLearning — Tracks which sources/characteristics produce winners
 */
object ScannerLearning {
    private const val PREFS_NAME = "scanner_learning"
    private var ctx: Context? = null

    private val sourceWins = ConcurrentHashMap<String, Int>()
    private val sourceLosses = ConcurrentHashMap<String, Int>()

    private val liqBucketWins = ConcurrentHashMap<String, Int>()
    private val liqBucketLosses = ConcurrentHashMap<String, Int>()

    private val ageBucketWins = ConcurrentHashMap<String, Int>()
    private val ageBucketLosses = ConcurrentHashMap<String, Int>()

    fun init(context: Context) {
        ctx = context.applicationContext
        load()
        ErrorLogger.info("ScannerLearning", "📊 Loaded state: ${getStats()}")
    }

    fun recordTrade(source: String, liqUsd: Double, ageHours: Double, isWin: Boolean) {
        // V5.0.7331 — ts.source is a provenance list ("DEX_TRENDING,SCANNER_DIRECT,
        // RAYDIUM_NEW_POOL"); the reader asks by one source name. Recorded under
        // the joined string, no key ever matched and every source read 50%.
        val sources7331 = source.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        for (src in sources7331) {
            if (isWin) sourceWins.merge(src, 1) { a, b -> a + b }
            else sourceLosses.merge(src, 1) { a, b -> a + b }
        }

        val liqBucket = liquidityBucket8527(liqUsd)
        if (liqBucket != null) {
            if (isWin) liqBucketWins.merge(liqBucket, 1) { a, b -> a + b }
            else liqBucketLosses.merge(liqBucket, 1) { a, b -> a + b }
        }

        val ageBucket = ageBucket8527(ageHours)
        if (ageBucket != null) {
            if (isWin) ageBucketWins.merge(ageBucket, 1) { a, b -> a + b }
            else ageBucketLosses.merge(ageBucket, 1) { a, b -> a + b }
        }

        save()
        ErrorLogger.info(
            "ScannerLearning",
            "📊 Recorded ${if (isWin) "WIN" else "LOSS"}: src=$source liq=$liqBucket age=$ageBucket"
        )
    }

    data class SourceEvidence8527(val source: String, val wins: Int, val losses: Int) {
        val sampleCount: Long get() = wins.toLong() + losses.toLong()
        val winRate: Double get() = wins.toDouble() / sampleCount.toDouble()
    }

    /**
     * One declared source family, not the sum/best of correlated provenance tags. Writers store each comma-delimited
     * source separately; the first nonblank tag is the decision's primary source. Null means no measured rate yet.
     */
    fun sourceEvidence8527(source: String): SourceEvidence8527? {
        val primary = source.split(',').firstOrNull { it.isNotBlank() }?.trim() ?: return null
        val wins = sourceWins[primary] ?: 0
        val losses = sourceLosses[primary] ?: 0
        if (wins < 0 || losses < 0) return null
        val evidence = SourceEvidence8527(primary, wins, losses)
        return evidence.takeIf { it.sampleCount >= 5L }
    }

    /** Compatibility score-bonus API: neutral is still the fallback, never a measured 50% voter. */
    fun getSourceWinRate(source: String): Double = sourceEvidence8527(source)?.winRate ?: 0.5

    internal fun liquidityBucket8527(liqUsd: Double): String? = when {
        !liqUsd.isFinite() || liqUsd < 0.0 -> null
        liqUsd < 2_000 -> "liq_0_2k"
        liqUsd < 20_000 -> "liq_2k_20k"
        liqUsd < 100_000 -> "liq_20k_100k"
        else -> "liq_100k_plus"
    }

    internal fun ageBucket8527(ageHours: Double): String? = when {
        !ageHours.isFinite() || ageHours < 0.0 -> null
        ageHours < 1.0 -> "age_0_1h"
        ageHours < 6.0 -> "age_1_6h"
        ageHours < 24.0 -> "age_6_24h"
        else -> "age_24h_plus"
    }

    /** V5.0.9465 — source time, receipt time and unknown age remain different facts. */
    internal fun observedAgeHours9465(createdAtMs: Long, nowMs: Long): Double =
        if (createdAtMs > 0L && nowMs >= createdAtMs) (nowMs - createdAtMs) / 3_600_000.0
        else Double.NaN

    internal fun observedAgeSeconds9465(createdAtSec: Long, nowMs: Long): Double =
        if (createdAtSec > 0L && nowMs > 0L && createdAtSec <= nowMs / 1000L)
            observedAgeHours9465(createdAtSec * 1000L, nowMs)
        else Double.NaN // includes seconds/milliseconds confusion and multiplication overflow

    internal fun observedAgeValue9465(ageHours: Double): Double =
        ageHours.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN

    internal fun ageDisplay9465(ageHours: Double, minutes: Boolean = false): String =
        if (!ageHours.isFinite() || ageHours < 0.0) "UNKNOWN"
        else "${(ageHours * if (minutes) 60.0 else 1.0).toInt()}${if (minutes) "m" else "h"}"

    fun getDiscoveryBonus(source: String, liqUsd: Double, ageHours: Double): Double {
        var bonus = 0.0

        val srcRate = getSourceWinRate(source)
        bonus += (srcRate - 0.5) * 20.0

        // superseded by V5.0.9465 — liquidityBucket8527(liqUsd) read a measured shallow-pool prior for sentinel 0.
        // Match Executor's frozen-entry writer: only positive observed depth is cohort evidence.
        liquidityBucket8527(liqUsd.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN)?.let { liqBucket ->
            val liqWins = liqBucketWins[liqBucket] ?: 0
            val liqLosses = liqBucketLosses[liqBucket] ?: 0
            val liqTotal = liqWins + liqLosses
            if (liqTotal >= 5) {
                val liqRate = liqWins.toDouble() / liqTotal
                bonus += (liqRate - 0.5) * 15.0
            }
        }

        ageBucket8527(ageHours)?.let { ageBucket ->
            val ageWins = ageBucketWins[ageBucket] ?: 0
            val ageLosses = ageBucketLosses[ageBucket] ?: 0
            val ageTotal = ageWins + ageLosses
            if (ageTotal >= 5) {
                val ageRate = ageWins.toDouble() / ageTotal
                bonus += (ageRate - 0.5) * 15.0
            }
        }

        return bonus.coerceIn(-20.0, 20.0)
    }

    fun getStats(): String {
        val sources = (sourceWins.keys + sourceLosses.keys).distinct()
        val stats = sources.map { src ->
            val w = sourceWins[src] ?: 0
            val l = sourceLosses[src] ?: 0
            val rate = if (w + l > 0) (w * 100 / (w + l)) else 50
            "$src: ${w}W/${l}L ($rate%)"
        }
        return "ScannerLearning: ${stats.joinToString(" | ")}"
    }

    private fun save() {
        val c = ctx ?: return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("sourceWins", mapToJson(sourceWins))
                putString("sourceLosses", mapToJson(sourceLosses))
                putString("liqBucketWins", mapToJson(liqBucketWins))
                putString("liqBucketLosses", mapToJson(liqBucketLosses))
                putString("ageBucketWinsBirth8527", mapToJson(ageBucketWins))
                putString("ageBucketLossesBirth8527", mapToJson(ageBucketLosses))
                apply()
            }
        } catch (_: Exception) {
        }
    }

    private fun load() {
        val c = ctx ?: return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            jsonToMap(prefs.getString("sourceWins", null)).forEach { (k, v) -> sourceWins[k] = v }
            jsonToMap(prefs.getString("sourceLosses", null)).forEach { (k, v) -> sourceLosses[k] = v }
            jsonToMap(prefs.getString("liqBucketWins", null)).forEach { (k, v) -> liqBucketWins[k] = v }
            jsonToMap(prefs.getString("liqBucketLosses", null)).forEach { (k, v) -> liqBucketLosses[k] = v }
            // Old ageBucketWins/Losses counted watchlist residence at exit. Keep those archives untouched.
            ageBucketWins.clear()
            ageBucketLosses.clear()
            jsonToMap(prefs.getString("ageBucketWinsBirth8527", null)).forEach { (k, v) -> ageBucketWins[k] = v }
            jsonToMap(prefs.getString("ageBucketLossesBirth8527", null)).forEach { (k, v) -> ageBucketLosses[k] = v }
        } catch (_: Exception) {
        }
    }

    private fun mapToJson(map: Map<String, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun jsonToMap(json: String?): Map<String, Int> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(json)
            obj.keys().asSequence().associateWith { obj.optInt(it, 0) }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun clear() {
        sourceWins.clear()
        sourceLosses.clear()
        liqBucketWins.clear()
        liqBucketLosses.clear()
        ageBucketWins.clear()
        ageBucketLosses.clear()
        save()
        ErrorLogger.warn("ScannerLearning", "🧹 Scanner learning cleared")
    }
}

/**
 * ModeLearning — Separate learning instance per trading mode.
 */
object ModeLearning {
    private const val TAG = "ModeLearning"
    private const val PREFS_NAME = "mode_learning_v2"
    private const val MIN_TRADES_FOR_CONFIDENCE = 5
    private const val CRITICAL_LOSS_RATE = 70.0
    private const val HEALTH_CHECK_INTERVAL_MS = 30 * 60 * 1000L

    private var ctx: Context? = null

    data class ModeLearningData(
        var totalTrades: Int = 0,
        var wins: Int = 0,
        var losses: Int = 0,
        var totalPnlPct: Double = 0.0,
        var bestPnlPct: Double = 0.0,
        var worstPnlPct: Double = -100.0,
        var avgHoldTimeMs: Long = 0L,
        var lastTradeMs: Long = 0L,
        var consecutiveLosses: Int = 0,
        var isHealthy: Boolean = true,
        var deactivationReason: String = "",
        val phaseWins: MutableMap<String, Int> = mutableMapOf(),
        val phaseLosses: MutableMap<String, Int> = mutableMapOf(),
        val liqBucketWins: MutableMap<String, Int> = mutableMapOf(),
        val liqBucketLosses: MutableMap<String, Int> = mutableMapOf(),
        val sourceWins: MutableMap<String, Int> = mutableMapOf(),
        val sourceLosses: MutableMap<String, Int> = mutableMapOf(),
        val hourWins: MutableMap<Int, Int> = mutableMapOf(),
        val hourLosses: MutableMap<Int, Int> = mutableMapOf(),
    ) {
        val winRate: Double get() = if (wins + losses > 0) wins.toDouble() / (wins + losses) * 100 else 50.0
        val avgPnl: Double get() = if (totalTrades > 0) totalPnlPct / totalTrades else 0.0
        val lossRate: Double get() = 100.0 - winRate
        val isReliable: Boolean get() = totalTrades >= MIN_TRADES_FOR_CONFIDENCE
    }

    data class ModeScannerPrefs(
        val mode: String,
        val preferredLiqMin: Double,
        val preferredLiqMax: Double,
        val preferredAgeMinHours: Double,
        val preferredAgeMaxHours: Double,
        val preferredSources: List<String>,
        val avoidSources: List<String>,
        val preferredPhases: List<String>,
        val avoidPhases: List<String>,
        val preferredHours: List<Int>,
        val avoidHours: List<Int>,
        val confidence: Double,
        val recipe: String = "LEGACY_UNATTRIBUTED_V2",
        val environment: String = "UNKNOWN",
        val graded: Long = 0L,
        val liquidityObserved: Boolean = false,
    )

    private val modeData = ConcurrentHashMap<String, ModeLearningData>()
    private val lastHealthCheck = ConcurrentHashMap<String, Long>()

    fun init(context: Context) {
        ctx = context.applicationContext
        load()
        archiveLegacy9465()
        // ENTRY_FACTS_9465 hydrates from the existing off-thread persistence-completion callback.
        ErrorLogger.info(TAG, "📊 Initialized: ${modeData.size} modes loaded")
    }

    fun recordTrade(
        mode: String,
        isWin: Boolean,
        pnlPct: Double,
        holdTimeMs: Long,
        entryPhase: String,
        liquidityUsd: Double,
        source: String,
        hourOfDay: Int,
    ) {
        try {
            val data = modeData.getOrPut(mode) { ModeLearningData() }

            data.totalTrades++
            if (isWin) {
                data.wins++
                data.consecutiveLosses = 0
            } else {
                data.losses++
                data.consecutiveLosses++
            }

            data.totalPnlPct += pnlPct
            data.lastTradeMs = System.currentTimeMillis()

            if (pnlPct > data.bestPnlPct) data.bestPnlPct = pnlPct
            if (pnlPct < data.worstPnlPct) data.worstPnlPct = pnlPct

            data.avgHoldTimeMs = if (data.totalTrades == 1) {
                holdTimeMs
            } else {
                ((data.avgHoldTimeMs * (data.totalTrades - 1)) + holdTimeMs) / data.totalTrades
            }

            val liqBucket = getLiquidityBucket(liquidityUsd)

            if (isWin) {
                data.phaseWins.merge(entryPhase, 1) { a, b -> a + b }
                data.liqBucketWins.merge(liqBucket, 1) { a, b -> a + b }
                data.sourceWins.merge(source, 1) { a, b -> a + b }
                data.hourWins.merge(hourOfDay, 1) { a, b -> a + b }
            } else {
                data.phaseLosses.merge(entryPhase, 1) { a, b -> a + b }
                data.liqBucketLosses.merge(liqBucket, 1) { a, b -> a + b }
                data.sourceLosses.merge(source, 1) { a, b -> a + b }
                data.hourLosses.merge(hourOfDay, 1) { a, b -> a + b }
            }

            val emoji = if (isWin) "✅" else "❌"
            ErrorLogger.info(
                TAG,
                "$emoji [$mode] Trade #${data.totalTrades}: WR=${data.winRate.toInt()}% | PnL=${pnlPct.toInt()}% | Phase=$entryPhase"
            )

            if (data.totalTrades % 5 == 0) save()
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "recordTrade error: ${e.message}")
        }
    }

    fun getScannerPrefs(mode: String): ModeScannerPrefs {
        val data = modeData[mode]
        if (data == null || !data.isReliable) return getDefaultPrefs(mode)

        val preferredPhases = data.phaseWins.keys.filter { phase ->
            val wins = data.phaseWins[phase] ?: 0
            val losses = data.phaseLosses[phase] ?: 0
            val total = wins + losses
            total >= 3 && wins.toDouble() / total >= 0.6
        }

        val avoidPhases = data.phaseLosses.keys.filter { phase ->
            val wins = data.phaseWins[phase] ?: 0
            val losses = data.phaseLosses[phase] ?: 0
            val total = wins + losses
            total >= 3 && losses.toDouble() / total >= 0.7
        }

        val preferredSources = data.sourceWins.keys.filter { src ->
            val wins = data.sourceWins[src] ?: 0
            val losses = data.sourceLosses[src] ?: 0
            val total = wins + losses
            total >= 3 && wins.toDouble() / total >= 0.6
        }

        val avoidSources = data.sourceLosses.keys.filter { src ->
            val wins = data.sourceWins[src] ?: 0
            val losses = data.sourceLosses[src] ?: 0
            val total = wins + losses
            total >= 3 && losses.toDouble() / total >= 0.7
        }

        val preferredHours = data.hourWins.keys.filter { hour ->
            val wins = data.hourWins[hour] ?: 0
            val losses = data.hourLosses[hour] ?: 0
            val total = wins + losses
            total >= 2 && wins.toDouble() / total >= 0.65
        }

        val avoidHours = data.hourLosses.keys.filter { hour ->
            val wins = data.hourWins[hour] ?: 0
            val losses = data.hourLosses[hour] ?: 0
            val total = wins + losses
            total >= 2 && losses.toDouble() / total >= 0.75
        }

        val bestLiqBucket = data.liqBucketWins.maxByOrNull { (bucket, wins) ->
            val losses = data.liqBucketLosses[bucket] ?: 0
            if (wins + losses >= 3) wins.toDouble() / (wins + losses) else 0.0
        }?.key

        val (liqMin, liqMax) = when (bestLiqBucket) {
            "0-2k" -> 0.0 to 2_000.0
            "2k-20k" -> 2_000.0 to 20_000.0
            "20k-100k" -> 20_000.0 to 100_000.0
            "100k+" -> 100_000.0 to Double.MAX_VALUE
            else -> getDefaultLiqRange(mode)
        }

        val confidence = data.totalTrades.toDouble().coerceAtMost(50.0) / 50.0

        return ModeScannerPrefs(
            mode = mode,
            preferredLiqMin = liqMin,
            preferredLiqMax = liqMax,
            preferredAgeMinHours = 0.0,
            preferredAgeMaxHours = 24.0,
            preferredSources = preferredSources,
            avoidSources = avoidSources,
            preferredPhases = preferredPhases,
            avoidPhases = avoidPhases,
            preferredHours = preferredHours,
            avoidHours = avoidHours,
            confidence = confidence,
        )
    }

    /** Compatibility/diagnostic LEGACY_UNATTRIBUTED_V2 only; live readers use getScoreBonus9465. */
    fun getScoreBonus(
        mode: String,
        entryPhase: String,
        liquidityUsd: Double,
        source: String,
        hourOfDay: Int,
    ): Int {
        val data = modeData[mode] ?: return 0
        if (!data.isReliable) return 0

        var bonus = 0.0

        val phaseWins = data.phaseWins[entryPhase] ?: 0
        val phaseLosses = data.phaseLosses[entryPhase] ?: 0
        val phaseTotal = phaseWins + phaseLosses
        if (phaseTotal >= 3) {
            val phaseWinRate = phaseWins.toDouble() / phaseTotal
            bonus += (phaseWinRate - 0.5) * 20
        }

        val liqBucket = getLiquidityBucket(liquidityUsd)
        val liqWins = data.liqBucketWins[liqBucket] ?: 0
        val liqLosses = data.liqBucketLosses[liqBucket] ?: 0
        val liqTotal = liqWins + liqLosses
        if (liqTotal >= 3) {
            val liqWinRate = liqWins.toDouble() / liqTotal
            bonus += (liqWinRate - 0.5) * 15
        }

        val srcWins = data.sourceWins[source] ?: 0
        val srcLosses = data.sourceLosses[source] ?: 0
        val srcTotal = srcWins + srcLosses
        if (srcTotal >= 3) {
            val srcWinRate = srcWins.toDouble() / srcTotal
            bonus += (srcWinRate - 0.5) * 10
        }

        val hourWins = data.hourWins[hourOfDay] ?: 0
        val hourLosses = data.hourLosses[hourOfDay] ?: 0
        val hourTotal = hourWins + hourLosses
        if (hourTotal >= 2) {
            val hourWinRate = hourWins.toDouble() / hourTotal
            bonus += (hourWinRate - 0.5) * 10
        }

        return bonus.toInt().coerceIn(-20, 20)
    }

    fun selfHealingCheckForMode(mode: String): Boolean {
        val now = System.currentTimeMillis()
        val lastCheck = lastHealthCheck[mode] ?: 0L
        if (now - lastCheck < HEALTH_CHECK_INTERVAL_MS) return false
        lastHealthCheck[mode] = now

        val data = modeData[mode] ?: return false
        if (data.totalTrades < MIN_TRADES_FOR_CONFIDENCE) return false

        if (data.lossRate >= CRITICAL_LOSS_RATE) {
            ErrorLogger.warn(TAG, "🚨 [$mode] POISONED: ${data.lossRate.toInt()}% loss rate - RESETTING")
            resetMode(mode)
            return true
        }

        if (data.consecutiveLosses >= 5) {
            ErrorLogger.warn(TAG, "⚠️ [$mode] 5+ consecutive losses - partial reset")
            data.totalTrades = (data.totalTrades * 0.5).toInt()
            data.wins = (data.wins * 0.5).toInt()
            data.losses = (data.losses * 0.5).toInt()
            data.consecutiveLosses = 0
        }

        return false
    }

    fun resetMode(mode: String) {
        if (!archiveLegacy9465()) return // Do not erase the only original copy on storage failure.
        modeData[mode] = ModeLearningData()
        save()
        ErrorLogger.warn(TAG, "🧹 [$mode] Learning reset")
    }

    fun clear() {
        if (!archiveLegacy9465()) return
        // ENTRY_FACTS_9465 is evidence: automatic health clearing only affects the archived legacy working copy.
        // Explicit RESET ALL LEARNING uses LearningEpoch8164 for the new cohort.
        modeData.clear()
        lastHealthCheck.clear()
        save()
        ErrorLogger.warn(TAG, "🧹 All mode learning cleared")
    }

    fun getStats(mode: String): String {
        val data = modeData[mode] ?: return "[$mode] No data"
        return "[$mode] ${data.totalTrades} trades | WR=${data.winRate.toInt()}% | AvgPnL=${data.avgPnl.toInt()}% | Best=${data.bestPnlPct.toInt()}%"
    }

    fun getAllStatsSorted(): List<Pair<String, ModeLearningData>> {
        return modeData.entries
            .filter { it.value.isReliable }
            .sortedByDescending { it.value.winRate }
            .map { it.key to it.value }
    }

    data class ModeStatsSnapshot(
        val totalTrades: Int,
        val wins: Int,
        val losses: Int,
        val avgPnlPct: Double,
        val avgHoldMins: Double,
    )

    fun getAllModeStats(): Map<String, ModeStatsSnapshot> {
        return modeData.entries
            .filter { it.value.totalTrades >= 3 }
            .associate { (mode, data) ->
                mode to ModeStatsSnapshot(
                    totalTrades = data.totalTrades,
                    wins = data.wins,
                    losses = data.losses,
                    avgPnlPct = data.avgPnl,
                    avgHoldMins = (data.avgHoldTimeMs / 60_000.0),
                )
            }
    }

    fun getBestMode(): String? {
        return modeData.entries
            .filter { it.value.isReliable && it.value.winRate >= 55.0 }
            .maxByOrNull { it.value.winRate * it.value.avgPnl }
            ?.key
    }

    fun getWorstMode(): String? {
        return modeData.entries
            .filter { it.value.isReliable }
            .minByOrNull { it.value.winRate }
            ?.key
    }

    private fun getLiquidityBucket(liqUsd: Double): String {
        return when {
            liqUsd < 2_000 -> "0-2k"
            liqUsd < 20_000 -> "2k-20k"
            liqUsd < 100_000 -> "20k-100k"
            else -> "100k+"
        }
    }

    private fun getDefaultPrefs(mode: String): ModeScannerPrefs {
        val (liqMin, liqMax) = getDefaultLiqRange(mode)
        return ModeScannerPrefs(
            mode = mode,
            preferredLiqMin = liqMin,
            preferredLiqMax = liqMax,
            preferredAgeMinHours = 0.0,
            preferredAgeMaxHours = when (mode) {
                "MOONSHOT", "PUMP_SNIPER" -> 6.0
                "MICRO_CAP" -> 12.0
                "LONG_HOLD", "WHALE_FOLLOW" -> 48.0
                else -> 24.0
            },
            preferredSources = emptyList(),
            avoidSources = emptyList(),
            preferredPhases = emptyList(),
            avoidPhases = emptyList(),
            preferredHours = emptyList(),
            avoidHours = emptyList(),
            confidence = 0.0,
        )
    }

    private fun getDefaultLiqRange(mode: String): Pair<Double, Double> {
        return when (mode) {
            "MICRO_CAP" -> 2_000.0 to 20_000.0
            "MOONSHOT", "PUMP_SNIPER" -> 10_000.0 to 50_000.0
            "LONG_HOLD", "WHALE_FOLLOW" -> 50_000.0 to Double.MAX_VALUE
            "REVIVAL" -> 10_000.0 to 100_000.0
            else -> 2_000.0 to 100_000.0
        }
    }

    /** One immutable original payload before any legacy health/reset writer can replace it. Not a lane migration. */
    private fun archiveLegacy9465(): Boolean {
        val c = ctx ?: return false
        return try {
            val old = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString("modeData", null) ?: return true
            val archive = c.getSharedPreferences("mode_learning_legacy_archive_9465", Context.MODE_PRIVATE)
            if (archive.getString("originalModeData", null) != null) true
            else archive.edit().putString("originalModeData", old).putString("source", "mode_learning_v2:LEGACY_UNATTRIBUTED")
                .putString("capturedAtMs", System.currentTimeMillis().toString()).commit()
        } catch (_: Exception) { false }
    }

    private fun save() {
        val c = ctx ?: return
        if (!archiveLegacy9465()) return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val json = JSONObject()

            modeData.forEach { (mode, data) ->
                val modeJson = JSONObject().apply {
                    put("totalTrades", data.totalTrades)
                    put("wins", data.wins)
                    put("losses", data.losses)
                    put("totalPnlPct", data.totalPnlPct)
                    put("bestPnlPct", data.bestPnlPct)
                    put("worstPnlPct", data.worstPnlPct)
                    put("avgHoldTimeMs", data.avgHoldTimeMs)
                    put("lastTradeMs", data.lastTradeMs)
                    put("consecutiveLosses", data.consecutiveLosses)
                    put("isHealthy", data.isHealthy)
                    put("phaseWins", JSONObject(data.phaseWins as Map<*, *>))
                    put("phaseLosses", JSONObject(data.phaseLosses as Map<*, *>))
                    put("liqBucketWins", JSONObject(data.liqBucketWins as Map<*, *>))
                    put("liqBucketLosses", JSONObject(data.liqBucketLosses as Map<*, *>))
                    put("sourceWins", JSONObject(data.sourceWins as Map<*, *>))
                    put("sourceLosses", JSONObject(data.sourceLosses as Map<*, *>))
                }
                json.put(mode, modeJson)
            }

            prefs.edit().putString("modeData", json.toString()).apply()
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "save error: ${e.message}")
        }
    }

    private fun load() {
        val c = ctx ?: return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val jsonStr = prefs.getString("modeData", null) ?: return
            val json = JSONObject(jsonStr)

            json.keys().forEach { mode ->
                val modeJson = json.optJSONObject(mode) ?: return@forEach
                val data = ModeLearningData(
                    totalTrades = modeJson.optInt("totalTrades", 0),
                    wins = modeJson.optInt("wins", 0),
                    losses = modeJson.optInt("losses", 0),
                    totalPnlPct = modeJson.optDouble("totalPnlPct", 0.0),
                    bestPnlPct = modeJson.optDouble("bestPnlPct", 0.0),
                    worstPnlPct = modeJson.optDouble("worstPnlPct", -100.0),
                    avgHoldTimeMs = modeJson.optLong("avgHoldTimeMs", 0L),
                    lastTradeMs = modeJson.optLong("lastTradeMs", 0L),
                    consecutiveLosses = modeJson.optInt("consecutiveLosses", 0),
                    isHealthy = modeJson.optBoolean("isHealthy", true),
                )

                modeJson.optJSONObject("phaseWins")?.let { obj ->
                    obj.keys().forEach { k -> data.phaseWins[k] = obj.optInt(k, 0) }
                }
                modeJson.optJSONObject("phaseLosses")?.let { obj ->
                    obj.keys().forEach { k -> data.phaseLosses[k] = obj.optInt(k, 0) }
                }
                modeJson.optJSONObject("liqBucketWins")?.let { obj ->
                    obj.keys().forEach { k -> data.liqBucketWins[k] = obj.optInt(k, 0) }
                }
                modeJson.optJSONObject("liqBucketLosses")?.let { obj ->
                    obj.keys().forEach { k -> data.liqBucketLosses[k] = obj.optInt(k, 0) }
                }
                modeJson.optJSONObject("sourceWins")?.let { obj ->
                    obj.keys().forEach { k -> data.sourceWins[k] = obj.optInt(k, 0) }
                }
                modeJson.optJSONObject("sourceLosses")?.let { obj ->
                    obj.keys().forEach { k -> data.sourceLosses[k] = obj.optInt(k, 0) }
                }

                modeData[mode] = data
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "load error: ${e.message}")
        }
    }

    /**
     * V5.0.9465 — separate, entry-witnessed, whole-position evidence. The old mode_learning_v2 bytes
     * remain a readable LEGACY_UNATTRIBUTED cohort; the cleared paper projection cannot identify its lanes.
     * No automatic health reset touches this book. The existing explicit LearningEpoch8164 reset starts a
     * new cohort. Existing support/score limits and the paper writer's symmetric +/-1.5% classification stay.
     */
    internal const val ENTRY_RECIPE_9465 = "ENTRY_FACTS_9465"
    internal const val ENTRY_BOOK_9465 = "mode_entry_facts_9465"
    internal const val MAX_COHORTS_9465 = 128
    internal const val MAX_SOURCES_9465 = 64
    internal const val MAX_PHASES_9465 = 32
    private const val MAX_FEATURE_CHARS_9465 = 256
    internal const val MAX_LANE_CHARS_9465 = 128
    internal const val MAX_FEATURE_KEY_UNITS_9465 = 64 * 1024 // UTF-16 units across phase/source maps, not a trading threshold.
    private val entryLock9465 = Any()

    internal interface EntryStore9465 {
        fun ready(): Boolean
        fun read(key: String): String?
        fun commit(receipt: String, rows: Map<String, String>): LearningPersistence.Commit8090
    }
    private object DurableEntryStore9465 : EntryStore9465 {
        override fun ready() = LearningPersistence.currentStoreReady9465()
        override fun read(key: String): String? {
            val raw = LearningPersistence.load(key)
            check(!LearningPersistence.readFailed8086(key)) { "MODE_ENTRY_STORE_UNREAD_9465" }
            return raw
        }
        override fun commit(receipt: String, rows: Map<String, String>) = LearningPersistence.commitOnce8090(receipt, rows)
    }

    internal data class Feature9465(val wins: Long = 0L, val losses: Long = 0L) {
        val n: Long get() = wins + losses
        fun add(win: Boolean) = if (win) copy(wins = wins + 1L) else copy(losses = losses + 1L)
        fun rate() = if (n > 0L) wins.toDouble() / n else 0.5
    }
    internal data class EntryCohort9465(
        val environment: String, val lane: String,
        val completed: Long = 0L, val wins: Long = 0L, val losses: Long = 0L, val scratch: Long = 0L,
        val sumNetPct: Double = 0.0, val minNetPct: Double = 0.0, val maxNetPct: Double = 0.0,
        val holdSumMs: Double = 0.0, val lastAtMs: Long = 0L,
        val target25To200: Long = 0L, val above200: Long = 0L, val atLeast100x: Long = 0L,
        val unknownPhase: Long = 0L, val unknownSource: Long = 0L, val unknownLiquidity: Long = 0L,
        val overflowPhase: Long = 0L, val overflowSource: Long = 0L,
        val phases: Map<String, Feature9465> = emptyMap(), val sources: Map<String, Feature9465> = emptyMap(),
        val liquidity: Map<String, Feature9465> = emptyMap(), val hoursUtc: Map<String, Feature9465> = emptyMap(),
    ) { val graded: Long get() = wins + losses }
    internal data class EntryBook9465(val epoch: Long, val cohorts: Map<String, EntryCohort9465> = emptyMap(), val cohortOverflow: Long = 0L)
    @Volatile private var entryBook9465: EntryBook9465? = null

    // Length prefixes preserve complete identity, including delimiters and UTF-16 code units; hashes never decide equality.
    internal fun exactTuple9465(vararg fields: String): String = fields.joinToString("") { "${it.length}:$it" }
    // Environment is a closed PAPER/LIVE namespace; the complete lane follows one fixed prefix.
    private fun cohortKey9465(environment: String, lane: String) = "$environment|$lane"
    internal fun entryReceipt9465(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope) =
        "mode_entry_receipt_9465:" + escapeSurrogates9465(JSONObject.quote(exactTuple9465(ENTRY_RECIPE_9465, env.mode.uppercase(java.util.Locale.US), env.positionId, env.tradeId, env.economicEventId)))
    private fun lane9465(lane: String) = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)
    private fun knownText9465(raw: String): String? = raw.takeIf {
        it.isNotBlank() && !it.equals("UNKNOWN", true) && !it.equals("NONE", true) && !it.equals("N/A", true) && !it.equals("NULL", true)
    }
    /** Same exact source precedence as Executor.captureLearningEntry8527; no price-feed or exit-tag substitute. */
    fun decisionSource9465(source: String, sourceScanner: String): String = source.ifBlank { sourceScanner }
    private val hoursUtc9465 = Array(24) { it.toString() }
    private fun contribution9465(f: Feature9465?, minimum: Int, weight: Int): Double =
        if (f != null && f.n >= minimum) (f.rate() - 0.5) * weight else Double.NaN
    private fun field9465(raw: String, key: String): String = raw.split(';').firstOrNull { it.startsWith("$key=") }?.substringAfter('=').orEmpty()
    private fun hourUtc9465(atMs: Long): Int? = atMs.takeIf { it > 0L }?.let { ((it / 3_600_000L) % 24L).toInt() }

    fun terminalExclusion9465(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope): String? {
        val mode = env.mode.uppercase(java.util.Locale.US)
        val proof = com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.economicFinality8082(env.mode, env.proofState)
        return when {
            !env.terminal -> "MODE_NON_TERMINAL_9465"
            !env.learningEligible -> "MODE_LEARNING_INELIGIBLE_9465"
            mode != "PAPER" && mode != "LIVE" -> "MODE_UNKNOWN_ENVIRONMENT_9465"
            env.assetClassTag != com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag -> "MODE_CROSS_ASSET_9465"
            env.positionId.isBlank() || env.tradeId.isBlank() || env.economicEventId.isBlank() || env.mint.isBlank() || knownText9465(env.lane) == null -> "MODE_MISSING_IDENTITY_9465"
            env.atMs <= 0L -> "MODE_UNKNOWN_TERMINAL_CLOCK_9465"
            !env.realizedPnlSol.isFinite() || !env.realizedReturnPct.isFinite() -> "MODE_NONFINITE_ECONOMICS_9465"
            (env.realizedPnlSol > 0.0) != (env.realizedReturnPct > 0.0) || (env.realizedPnlSol < 0.0) != (env.realizedReturnPct < 0.0) -> "MODE_SIGN_CONFLICT_9465"
            env.exitReason == "DEAD_TOKEN_NO_PRICE_EXIT" -> "MODE_UNPRICED_TERMINAL_9465"
            mode == "PAPER" && proof != "PAPER_SIMULATED" -> "MODE_UNVERIFIED_PAPER_9465"
            mode == "LIVE" && !com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.chainFinalized8419(proof) -> "MODE_UNVERIFIED_LIVE_9465"
            com.lifecyclebot.engine.truth.LearningEpoch8164.preEpoch8164(env.atMs) -> "MODE_PRE_RESET_EPOCH_9465"
            else -> null
        }
    }
    fun entryExclusion9465(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope,
        entry: com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot): String? = when {
        entry.positionId != env.positionId || entry.mint != env.mint || !entry.mode8090.equals(env.mode, true) ||
            knownText9465(entry.entryLane) == null || lane9465(entry.entryLane) != lane9465(env.lane) -> "MODE_ENTRY_IDENTITY_CONFLICT_9465"
        entry.entryTimestampMs <= 0L || entry.entryTimestampMs > env.atMs -> "MODE_ENTRY_CLOCK_UNKNOWN_9465"
        else -> null
    }

    fun onCanonicalTerminal9465(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        val entry = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(env.positionId) ?: return false
        return recordTerminal9465(env, entry, DurableEntryStore9465)
    }

    /** Existing terminal-bus side-effect worker is the only writer; every retry reloads durable book+receipt. */
    internal fun recordTerminal9465(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope,
        entry: com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot, store: EntryStore9465): Boolean = synchronized(entryLock9465) {
        if (terminalExclusion9465(env) != null || entryExclusion9465(env, entry) != null || !store.ready()) return@synchronized false
        try {
            val epoch = com.lifecyclebot.engine.truth.LearningEpoch8164.epochMs8164()
            val restored = decodeEntryBook9465(store.read(ENTRY_BOOK_9465))
            val old = if (restored.epoch == epoch) restored else EntryBook9465(epoch)
            val receipt = entryReceipt9465(env)
            if (store.read(receipt) != null) { entryBook9465 = old; return@synchronized true }
            val environment = env.mode.uppercase(java.util.Locale.US)
            val lane = lane9465(entry.entryLane)
            val key = cohortKey9465(environment, lane)
            val v3Phase = knownText9465(field9465(entry.v3Components, "phase"))
            val metaPhase = knownText9465(field9465(entry.metaPolicyContext, "phase"))
            val phase = if (v3Phase != null && metaPhase != null && v3Phase != metaPhase) null else v3Phase ?: metaPhase
            // This exact scanner witness is also queried with the decision's ts.source. A price-feed source is a different key.
            val source = knownText9465(field9465(entry.entryThresholdSnapshot, "scanner"))
            val depth = field9465(entry.entryThresholdSnapshot, "liq").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                ?: entry.entryLiquidityUsd.takeIf { it.isFinite() && it > 0.0 }
            val previous = old.cohorts[key]
            val cohortOverflow = lane.length > MAX_LANE_CHARS_9465 || (previous == null && old.cohorts.size >= MAX_COHORTS_9465)
            val next = if (cohortOverflow) old.copy(cohortOverflow = old.cohortOverflow + 1L) else {
                val c = previous ?: EntryCohort9465(environment, lane)
                val net = env.realizedReturnPct // Canonical WHOLE-position net, including every partial and actual fees. Never capped.
                val win = net >= 1.5
                val loss = net <= -1.5
                val graded = win || loss
                var keyUnits = featureKeyUnits9465(old)
                fun add(map: Map<String, Feature9465>, value: String?, cap: Int, budgeted: Boolean = false): Map<String, Feature9465> {
                    if (!graded || value == null || value.length > MAX_FEATURE_CHARS_9465 || (value !in map && map.size >= cap)) return map
                    if (value !in map && budgeted) {
                        if (keyUnits + value.length > MAX_FEATURE_KEY_UNITS_9465) return map
                        keyUnits += value.length
                    }
                    return LinkedHashMap(map).also { it[value] = (map[value] ?: Feature9465()).add(win) }
                }
                val phases = add(c.phases, phase, MAX_PHASES_9465, budgeted = true)
                val sources = add(c.sources, source, MAX_SOURCES_9465, budgeted = true)
                val phaseOverflow = if (graded && phase != null && phase !in phases) 1L else 0L
                val sourceOverflow = if (graded && source != null && source !in sources) 1L else 0L
                val n = c.copy(completed = c.completed + 1, wins = c.wins + if (win) 1 else 0, losses = c.losses + if (loss) 1 else 0,
                    scratch = c.scratch + if (!graded) 1 else 0, sumNetPct = c.sumNetPct + net,
                    minNetPct = if (c.completed == 0L) net else minOf(c.minNetPct, net), maxNetPct = if (c.completed == 0L) net else maxOf(c.maxNetPct, net),
                    holdSumMs = c.holdSumMs + (env.atMs - entry.entryTimestampMs), lastAtMs = maxOf(c.lastAtMs, env.atMs),
                    target25To200 = c.target25To200 + if (net in 25.0..200.0) 1 else 0,
                    above200 = c.above200 + if (net > 200.0) 1 else 0, atLeast100x = c.atLeast100x + if (net >= 9_900.0) 1 else 0,
                    unknownPhase = c.unknownPhase + if (phase == null) 1 else 0, unknownSource = c.unknownSource + if (source == null) 1 else 0,
                    unknownLiquidity = c.unknownLiquidity + if (depth == null) 1 else 0,
                    overflowPhase = c.overflowPhase + phaseOverflow, overflowSource = c.overflowSource + sourceOverflow,
                    phases = phases, sources = sources,
                    liquidity = add(c.liquidity, depth?.let(::getLiquidityBucket), 4), hoursUtc = add(c.hoursUtc, hourUtc9465(entry.entryTimestampMs)?.toString(), 24))
                check(n.sumNetPct.isFinite() && n.holdSumMs.isFinite())
                old.copy(cohorts = LinkedHashMap(old.cohorts).also { it[key] = n })
            }
            val evidence = JSONObject().put("recipe", ENTRY_RECIPE_9465).put("epoch", epoch).put("environment", environment)
                .put("positionId", env.positionId).put("tradeId", env.tradeId).put("economicEventId", env.economicEventId).put("mint", env.mint)
                .put("lane", lane).put("entryAtMs", entry.entryTimestampMs).put("terminalAtMs", env.atMs).put("hourUtc", hourUtc9465(entry.entryTimestampMs))
                .put("scanner", source ?: JSONObject.NULL).put("phase", phase ?: JSONObject.NULL).put("liquidityUsd", depth ?: JSONObject.NULL)
                .put("netReturnPct", env.realizedReturnPct).put("netPnlSol", env.realizedPnlSol)
                .put("basis", "CANONICAL_WHOLE_POSITION_INCLUDING_PARTIALS_AND_FEES").put("sourceBasis", "FROZEN_SCANNER_POLICY")
                .put("cohortCapacityUnknown", cohortOverflow)
                .put("phaseCapacityUnknown", phase != null && (env.realizedReturnPct >= 1.5 || env.realizedReturnPct <= -1.5) && next.cohorts[key]?.phases?.containsKey(phase) != true)
                .put("sourceCapacityUnknown", source != null && (env.realizedReturnPct >= 1.5 || env.realizedReturnPct <= -1.5) && next.cohorts[key]?.sources?.containsKey(source) != true).toString()
            val result = store.commit(receipt, mapOf(ENTRY_BOOK_9465 to encodeEntryBook9465(next), "$receipt|evidence" to escapeSurrogates9465(evidence)))
            when (result) {
                LearningPersistence.Commit8090.COMMITTED -> { entryBook9465 = next; true }
                LearningPersistence.Commit8090.ALREADY_COMMITTED -> { entryBook9465 = decodeEntryBook9465(store.read(ENTRY_BOOK_9465)); true }
                LearningPersistence.Commit8090.RETRY -> false
            }
        } catch (_: Exception) { false }
    }

    internal fun hydrate9465(store: EntryStore9465 = DurableEntryStore9465): Boolean = synchronized(entryLock9465) {
        if (!store.ready()) return@synchronized false
        try { entryBook9465 = decodeEntryBook9465(store.read(ENTRY_BOOK_9465)); true } catch (_: Exception) { false }
    }
    private fun currentCohort9465(lane: String, environment: String): EntryCohort9465? {
        val b = entryBook9465 ?: return null
        if (b.epoch != com.lifecyclebot.engine.truth.LearningEpoch8164.epochMs8164()) return null
        return b.cohorts[cohortKey9465(environment.uppercase(java.util.Locale.US), lane9465(lane))]
    }
    internal fun cohortForTest9465(lane: String, environment: String) = currentCohort9465(lane, environment)
    internal fun forgetResident9465() { synchronized(entryLock9465) { entryBook9465 = null } }

    /** Null means absent/immature evidence. A measured neutral score remains exactly zero. No I/O on readers. */
    fun getScoreBonus9465(mode: String, environment: String, entryPhase: String, liquidityUsd: Double, source: String, decisionAtMs: Long): Int? {
        val c = currentCohort9465(mode, environment) ?: return null
        if (c.graded < MIN_TRADES_FOR_CONFIDENCE) return null
        val phase = contribution9465(knownText9465(entryPhase)?.let { c.phases[it] }, 3, 20)
        val depth = contribution9465(liquidityUsd.takeIf { it.isFinite() && it > 0.0 }?.let { c.liquidity[getLiquidityBucket(it)] }, 3, 15)
        val scanner = contribution9465(knownText9465(source)?.let { c.sources[it] }, 3, 10)
        val hour = contribution9465(hourUtc9465(decisionAtMs)?.let { c.hoursUtc[hoursUtc9465[it]] }, 2, 10)
        if (phase.isNaN() && depth.isNaN() && scanner.isNaN() && hour.isNaN()) return null
        val bonus = (if (phase.isNaN()) 0.0 else phase) + (if (depth.isNaN()) 0.0 else depth) +
            (if (scanner.isNaN()) 0.0 else scanner) + (if (hour.isNaN()) 0.0 else hour)
        return bonus.toInt().coerceIn(-20, 20)
    }
    fun getScannerPrefs9465(mode: String, environment: String): ModeScannerPrefs {
        val fallback = getDefaultPrefs(mode).copy(recipe = ENTRY_RECIPE_9465, environment = environment.uppercase(java.util.Locale.US))
        val c = currentCohort9465(mode, environment) ?: return fallback
        if (c.graded < MIN_TRADES_FOR_CONFIDENCE) return fallback
        fun preferred(m: Map<String, Feature9465>, min: Int, rate: Double) = m.filterValues { it.n >= min && it.rate() >= rate }.keys.toList()
        fun avoided(m: Map<String, Feature9465>, min: Int, rate: Double) = m.filterValues { it.n >= min && 1.0 - it.rate() >= rate }.keys.toList()
        val best = c.liquidity.filterValues { it.n >= 3 }.maxByOrNull { it.value.rate() }?.key
        val range = when (best) { "0-2k" -> 0.0 to 2_000.0; "2k-20k" -> 2_000.0 to 20_000.0; "20k-100k" -> 20_000.0 to 100_000.0; "100k+" -> 100_000.0 to Double.MAX_VALUE; else -> getDefaultLiqRange(mode) }
        return fallback.copy(preferredLiqMin = range.first, preferredLiqMax = range.second,
            preferredSources = preferred(c.sources, 3, 0.6), avoidSources = avoided(c.sources, 3, 0.7),
            preferredPhases = preferred(c.phases, 3, 0.6), avoidPhases = avoided(c.phases, 3, 0.7),
            preferredHours = preferred(c.hoursUtc, 2, 0.65).map(String::toInt), avoidHours = avoided(c.hoursUtc, 2, 0.75).map(String::toInt),
            confidence = c.graded.coerceAtMost(50).toDouble() / 50.0, graded = c.graded, liquidityObserved = best != null)
    }

    private fun escapeSurrogates9465(raw: String): String = buildString(raw.length) {
        raw.forEach { ch -> if (ch.isSurrogate()) append("\\u" + ch.code.toString(16).padStart(4, '0')) else append(ch) }
    }

    internal fun encodeEntryBook9465(book: EntryBook9465): String = JSONObject().apply {
        put("recipe", ENTRY_RECIPE_9465); put("epoch", book.epoch); put("cohortOverflow", book.cohortOverflow)
        put("cohorts", org.json.JSONArray().also { rows -> book.cohorts.values.forEach { c ->
            fun features(m: Map<String, Feature9465>) = org.json.JSONArray().also { a -> m.forEach { (key, v) -> a.put(org.json.JSONArray().put(key).put(v.wins).put(v.losses)) } }
            rows.put(JSONObject().put("environment", c.environment).put("lane", c.lane)
                .put("counts", org.json.JSONArray().put(c.completed).put(c.wins).put(c.losses).put(c.scratch).put(c.lastAtMs)
                    .put(c.target25To200).put(c.above200).put(c.atLeast100x).put(c.unknownPhase).put(c.unknownSource).put(c.unknownLiquidity).put(c.overflowPhase).put(c.overflowSource))
                .put("net", org.json.JSONArray().put(c.sumNetPct).put(c.minNetPct).put(c.maxNetPct).put(c.holdSumMs))
                .put("phase", features(c.phases)).put("source", features(c.sources)).put("liquidity", features(c.liquidity)).put("hourUtc", features(c.hoursUtc)))
        } })
    }.toString().let { raw -> buildString(raw.length) { raw.forEach { ch -> if (ch.isSurrogate()) append("\\u" + ch.code.toString(16).padStart(4, '0')) else append(ch) } } }

    internal fun featureKeyUnits9465(book: EntryBook9465): Int = book.cohorts.values.sumOf { c ->
        c.phases.keys.sumOf { it.length } + c.sources.keys.sumOf { it.length }
    }

    internal fun decodeEntryBook9465(raw: String?): EntryBook9465 {
        if (raw == null) return EntryBook9465(com.lifecyclebot.engine.truth.LearningEpoch8164.epochMs8164())
        val root = JSONObject(raw); require(root.getString("recipe") == ENTRY_RECIPE_9465)
        val epoch = root.getLong("epoch"); val overflow = root.getLong("cohortOverflow"); require(epoch >= 0L && overflow >= 0L)
        val rows = root.getJSONArray("cohorts"); require(rows.length() <= MAX_COHORTS_9465)
        val out = LinkedHashMap<String, EntryCohort9465>()
        for (i in 0 until rows.length()) {
            val j = rows.getJSONObject(i); val environment = j.getString("environment"); val lane = j.getString("lane")
            require(environment in setOf("LIVE", "PAPER") && knownText9465(lane) != null && lane.length <= MAX_LANE_CHARS_9465 && lane9465(lane) == lane)
            val a = j.getJSONArray("counts"); val v = j.getJSONArray("net"); require(a.length() == 13 && v.length() == 4)
            val n = LongArray(13) { a.getLong(it).also { value -> require(value >= 0L) } }
            val d = DoubleArray(4) { v.getDouble(it).also { value -> require(value.isFinite()) } }
            require(n[0] == n[1] + n[2] + n[3] && n[5] + n[6] <= n[0] && n[7] <= n[6] && d[3] >= 0.0)
            fun features(key: String, cap: Int): Map<String, Feature9465> {
                val array = j.getJSONArray(key); require(array.length() <= cap)
                val m = LinkedHashMap<String, Feature9465>()
                for (k in 0 until array.length()) {
                    val row = array.getJSONArray(k); require(row.length() == 3)
                    val name = row.getString(0); val f = Feature9465(row.getLong(1), row.getLong(2))
                    require(name.isNotBlank() && name.length <= MAX_FEATURE_CHARS_9465 && f.wins >= 0 && f.losses >= 0 && f.n <= n[1] + n[2] && name !in m)
                    if (key == "hourUtc") require(name.toIntOrNull() in 0..23)
                    if (key == "liquidity") require(name in setOf("0-2k", "2k-20k", "20k-100k", "100k+"))
                    m[name] = f
                }
                return m
            }
            val c = EntryCohort9465(environment, lane, n[0], n[1], n[2], n[3], d[0], d[1], d[2], d[3], n[4],
                n[5], n[6], n[7], n[8], n[9], n[10], n[11], n[12], features("phase", MAX_PHASES_9465), features("source", MAX_SOURCES_9465), features("liquidity", 4), features("hourUtc", 24))
            require(out.put(cohortKey9465(environment, lane), c) == null)
        }
        return EntryBook9465(epoch, out, overflow).also { require(featureKeyUnits9465(it) <= MAX_FEATURE_KEY_UNITS_9465) }
    }

    fun status9465(): String {
        val b = entryBook9465 ?: return "modeEntry9465[recipe=$ENTRY_RECIPE_9465 coverage=UNLOADED legacy=UNATTRIBUTED_V2]"
        return "modeEntry9465[recipe=$ENTRY_RECIPE_9465 timezone=UTC epoch=${b.epoch} cohorts=${b.cohorts.size} keyUnits=${featureKeyUnits9465(b)}/$MAX_FEATURE_KEY_UNITS_9465 overflow=${b.cohortOverflow} " +
            listOf("PAPER", "LIVE").joinToString(" ") { mode -> val rows = b.cohorts.values.filter { it.environment == mode }
                "$mode completed=${rows.sumOf { it.completed }} graded=${rows.sumOf { it.graded }} scratch=${rows.sumOf { it.scratch }} target25to200=${rows.sumOf { it.target25To200 }} above200=${rows.sumOf { it.above200 }}" } + "]"
    }

}

/**
 * SolanaMarketScanner — full Solana DEX opportunity discovery
 */
class SolanaMarketScanner(
    private val cfg: () -> BotConfig,
    // V5.0.7147 — mcapUsd added. The scanner MEASURES a real market cap
    // (pair.candle.marketCap / pair.fdv, resolved at the source walkers and
    // carried on the token as mcapUsd — it is handed to LiquidityDepthAI two
    // lines above the emit) and then dropped it at this boundary. Every
    // consumer downstream was therefore forced to invent one, and all three
    // intake call sites in BotService settled on `liquidityUsd * 10.0`. That
    // made market cap a pure function of liquidity, which (a) made liq=0 imply
    // mcap=0 mechanically and broke the intake's own "double zeros means NO
    // DATA, not no liquidity" detector, and (b) made the pump.fun
    // bonding-curve price seed — which requires lastMcap > 0 — structurally
    // unreachable for exactly the tokens it was written for, since a bonding
    // curve has no DEX pool and reads zero liquidity. Carry the measurement.
    private val onTokenFound: (mint: String, symbol: String, name: String, source: TokenSource, score: Double, liquidityUsd: Double, volumeH1: Double, mcapUsd: Double) -> Unit,
    private val onLog: (String) -> Unit,
    private val getBrain: () -> BotBrain? = { null },
) {
    enum class TokenSource {
        PUMP_FUN_NEW,
        PUMP_FUN_GRADUATE,
        DEX_TRENDING,
        DEX_GAINERS,
        DEX_BOOSTED,
        BIRDEYE_TRENDING,
        BIRDEYE_MEME_LIST,    // V5.9.906 — birdeye v3 meme/list, no API key required
        BIRDEYE_MARKETS,      // V5.9.907 — birdeye v2 markets, no API key required, exposes trade+wallet velocity
        BIRDEYE_NEW_LISTING,  // V5.9.908 — birdeye v2 new_listing, no API key required, earliest possible signal
        COINGECKO_TRENDING,
        COINGECKO_ESTABLISHED,  // V5.0.4097 — top-mcap Solana ecosystem feeder for BLUECHIP/DIP_HUNTER/QUALITY lanes
        SOLANA_BLUECHIP_WATCHLIST,  // V5.0.4589 — hard-coded canonical Solana blue-chip mints, resolved every deep-scan cycle (no API rate-limit dependency)
        JUPITER_NEW,
        RAYDIUM_NEW_POOL,
        NARRATIVE_SCAN,
        MANUAL,
        // V5.0.7297 — lane-hunted rows from the MarketSweep7297 market view.
        // The name carries the hunting lane (LaneHunter7297.laneFromSource).
        MARKET_HUNT_SHITCOIN,
        MARKET_HUNT_QUALITY,
        MARKET_HUNT_BLUECHIP,
        MARKET_HUNT_DIP_HUNTER,
        MARKET_HUNT_MOONSHOT,
        MARKET_HUNT_TREASURY,
        MARKET_HUNT_CASHGEN,
        // V5.0.7807 — LaneHunter7297 profiles exist for these five lanes (7796)
        // but they had no TokenSource, so TokenSource.valueOf threw and their
        // hunted rows were skipped at the emit loop: claims/books without intake.
        // Field Manual L337 — every specialist receives the shared snapshot.
        MARKET_HUNT_EXPRESS,
        MARKET_HUNT_PROJECT_SNIPER,
        MARKET_HUNT_MANIPULATED,
        MARKET_HUNT_CYCLIC,
        MARKET_HUNT_CORE,
        // V5.0.7830 — verified mints from GroqTokenScout7830 (Groq compound web
        // search). Candidates only: same intake, no bonus. Field Manual L201.
        LLM_SCOUT,
        // V5.0.7830 — contract addresses called in public Telegram channels
        // (engine.market.TelegramCallSweeper7830), each verified as an SPL mint
        // with a DexScreener market before intake. Candidates only: same intake,
        // no bonus, no bypass. Field Manual L201 / L309.
        TELEGRAM_CALL,
        // V5.0.8633 — D6: the endpoint's own name (SourceTruth8633). DexScreener token-profiles/latest is
        // DEX_PROFILES whichever scanner reads it (it was DEX_TRENDING / PUMP_FUN_NEW / PUMP_FUN_GRADUATE /
        // RAYDIUM_NEW_POOL by scanner and pair age); GeckoTerminal Meteora pools are METEORA_POOL (were
        // RAYDIUM_NEW_POOL); MarketSweep7297 snapshot rows on the emergency fallback are MARKET_SWEEP (were
        // DEX_TRENDING). Boosts keep DEX_BOOSTED; Gecko trending_pools keeps COINGECKO_TRENDING.
        DEX_PROFILES,
        METEORA_POOL,
        MARKET_SWEEP,
    }

    data class ScannedToken(
        val mint: String,
        val symbol: String,
        val name: String,
        val source: TokenSource,
        val liquidityUsd: Double,
        val volumeH1: Double,
        val mcapUsd: Double,
        val pairCreatedHoursAgo: Double,
        val dexId: String,
        val priceChangeH1: Double,
        val txCountH1: Int,
        val score: Double,
        // V5.9.907 — Velocity signals from birdeye v2 markets. Default 0.0 so
        // every existing call site stays source-compatible. Lanes that don't
        // expose velocity simply contribute zero. Used by the SCANNER itself
        // (not the downstream callback) to apply a soft-shape boost to
        // `score` before emit(), so the boundary callback signature stays
        // unchanged. Per doctrine memory #87 #1: dropped signal = dropped
        // AGI sample. These values flow through the boost path so the
        // ScannerLearning + AISourceBoost layers see them indirectly via
        // the boosted score, then SourceTimingRegistry can correlate.
        val tradeVelocity24h: Double = 0.0,    // (trade24hChangePercent)
        val walletVelocity24h: Double = 0.0,   // (uniqueWallet24hChangePercent)
        val uniqueWallet24h: Int = 0,          // raw distinct wallets, anti-bot signal
        // V5.0.6959 §THE_FIRST_SEEN_PRICE_THAT_WAS_NEVER_CAPTURED.
        //
        // emit() records every discovered token into SourceTimingRegistry with
        // `price = null`, and that was not carelessness — this type carried no
        // price for it to pass. The consequence is that
        // SourceTimingRegistry.getPriceChangeSinceFirstSeen can NEVER return a
        // value on the main discovery path: it reads first.price, finds null and
        // returns null every time. That is why it has zero callers; it is not an
        // unwired consumer, it is a consumer whose input was never supplied.
        //
        // "How far has this token already run since we first saw it" is the
        // chase-detector for a meme book — entering a token already +200% off
        // its discovery price is a different trade from entering it flat, and
        // the bot could not tell the two apart.
        //
        // Defaulted to 0.0 so all 27 existing construction sites stay
        // source-compatible; buildScannedToken (the shared builder, which
        // already holds pair.candle.priceUsd and validated it > 0 on entry)
        // populates it, and 0.0 continues to mean "unknown" at the sites that
        // construct the type directly.
        val priceUsd: Double = 0.0,
        val poolAddress9278: String = "",
    )

    // V5.9.1080 — REMOVE the per-scanner Dispatcher override.
    //
    // The override used to be useful (April 3, 2026 commit 07107cc35) when
    // SharedHttpClient had maxRequests=32/maxRequestsPerHost=5; the scanner
    // wanted MORE serialization for OOM mitigation.
    //
    // V5.9.1030 (May 20, 2026) raised SharedHttpClient.base to
    // maxRequests=64 / maxRequestsPerHost=16. The scanner still installed
    // a brand-new Dispatcher() of maxRequests=6 / maxRequestsPerHost=1,
    // which silently OVERRODE the V5.9.1030 fix only for scanner calls.
    //
    // Operator's V5.9.1078 snapshot proved the result:
    //   SCANNER_HEARTBEAT src=1 ok=0 err=0  (telemetry cumulative since boot)
    //   ApiHealth pumpfun: sr=80% s=4   (4 successful calls in 1095s)
    // scanPumpFunDirect issues 5 sequential pump.fun URLs; maxRequestsPerHost=1
    // serializes them through the queue and slow API responses ate the entire
    // 18-minute window on the FIRST scanLoop iteration. All 16 deep-scan
    // sources (DexScreener / Birdeye / Gecko / CoinGecko / Meteora / Raydium
    // / pump.fun variants) were skipped because scanLoop never advanced past
    // its first runScan call. Operator: "the scanner only returns 4
    // candidates per cycle... its meant to be scanning the entire sol network
    // for tokens. its fucking not obviously".
    //
    // Removing the override lets the scanner inherit the shared 64/16
    // dispatcher (the same one BotService / DexscreenerApi / BirdeyeApi
    // already use). Per-host concurrency goes from 1 to 16; scanner can
    // fan out 16 sources in parallel and complete a full deep scan in
    // seconds instead of "permanently stuck on source 1".
    private val http = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(0, 1, TimeUnit.SECONDS))
        .cache(null)
        .build()

    private val dex = DexscreenerApi()
    private val coingecko = CoinGeckoTrending()
    // V5.0.4097 — top-mcap Solana ecosystem feeder. Refreshes every 30 min.
    private val coingeckoEstablished = com.lifecyclebot.network.CoinGeckoSolanaTopMcap()

    // ═══════════════════════════════════════════════════════════════════════
    // V5.9.1307 — GECKOTERMINAL RATE GOVERNOR (broad-network feed revival).
    // ROOT CAUSE of the pump-centric feed: GeckoTerminal is the ONLY source
    // that surfaces established Raydium/Orca/Meteora mid-caps (the liquid
    // universe TREASURY/QUALITY/BLUECHIP need). Its free tier is 30 calls/min,
    // but the loop fired ~6 GT calls every ~10s = ~36/min → constant 429s →
    // 40% success rate (snapshot 3274). So the broad feed died and pump.fun
    // (unlimited websocket) flooded unopposed. Add a strict client-side token
    // bucket (28/min, headroom under 30) + a 429 cooldown so GT requests pace
    // themselves and actually succeed. When GT is cooling down, callers skip
    // cleanly (return null) instead of burning the budget on guaranteed-429s.
    private val geckoCallTimestamps = java.util.ArrayDeque<Long>()
    @Volatile private var geckoCooldownUntilMs = 0L
    private val geckoLock = Any()
    private fun geckoBudgetAvailable(): Boolean {
        synchronized(geckoLock) {
            val now = System.currentTimeMillis()
            if (now < geckoCooldownUntilMs) return false
            while (geckoCallTimestamps.isNotEmpty() && now - (geckoCallTimestamps.peekFirst() ?: 0L) > 60_000L) {
                geckoCallTimestamps.pollFirst()
            }
            if (geckoCallTimestamps.size >= 28) return false   // 28/min, headroom under the 30 cap
            geckoCallTimestamps.addLast(now)
            return true
        }
    }
    private fun geckoNote429() {
        synchronized(geckoLock) {
            // Back off for 20s on a 429 so the minute-window can fully drain.
            geckoCooldownUntilMs = System.currentTimeMillis() + 20_000L
        }
    }
    /** Gecko-aware fetch: respects the shared ApiBackoff host lockout + the
     *  per-minute token bucket + 429 cooldown. Returns null when blocked.
     *  V5.9.1479 — reverted the disastrous in-lock Thread.sleep spacing that
     *  wedged the scanner (meme trader went dead). Kept ONLY the non-blocking
     *  ApiBackoff sync: don't feed a host HealthAwareHttp already parked, and
     *  share 429/success signals so the two backoff systems agree. No change
     *  to call volume vs. the known-good pre-1478 path. */
    private fun getGecko(url: String): String? {
        if (try { com.lifecyclebot.engine.ApiBackoff.isLockedOut("geckoterminal") } catch (_: Throwable) { false }) {
            ErrorLogger.debug("Scanner", "[GECKO_BUDGET] skip (ApiBackoff lockout) ${url.take(50)}")
            return null
        }
        if (!geckoBudgetAvailable()) {
            ErrorLogger.debug("Scanner", "[GECKO_BUDGET] skip (bucket full or cooling) ${url.take(50)}")
            return null
        }
        // V5.9.1567 — GeckoTerminal v2 prefers the version-pinned Accept
        // header (lifts 4xx rate from ~47% → green in field testing). The
        // base `get()` already sets plain `Accept: application/json`; this
        // OVERRIDES via extraHeaders for the gecko-specific routes only.
        val geckoHeaders = mapOf("Accept" to "application/json;version=20230302")
        val body = getWithRetry(url, maxRetries = 1, extraHeaders = geckoHeaders)
        if (body == null) {
            geckoNote429()
            try { com.lifecyclebot.engine.ApiBackoff.markFailure("geckoterminal", 429) } catch (_: Throwable) {}
        } else {
            try { com.lifecyclebot.engine.ApiBackoff.markSuccess("geckoterminal") } catch (_: Throwable) {}
        }
        return body
    }

    private val rcScoreCache = ConcurrentHashMap<String, Int>()

    private var scope: CoroutineScope? = null
    private var scanJob: Job? = null

    private val birdeye: BirdeyeApi
        get() = BirdeyeApi(cfg().birdeyeApiKey)

    // V5.0.4350 — revive TokenRefreshPolicy at the scanner fallback source.
    // Birdeye overview is dynamic/liquidity data; avoid repeated refreshes for
    // the same mint across overlapping scanners while preserving first-minute
    // launch refresh and open-position emergency paths.
    private suspend fun getBirdeyeOverviewIfRefreshDue4350(
        mint: String,
        score: Double = 0.0,
        firstSeenMs: Long = System.currentTimeMillis(),
        lastActivityMs: Long = System.currentTimeMillis(),
        hasOpenPosition: Boolean = false,
    ) = if (TokenRefreshPolicy.shouldRefreshDynamic(mint, firstSeenMs, lastActivityMs, score, hasOpenPosition)) {
        withContext(Dispatchers.IO) { birdeye.getTokenOverview(mint) }
    } else {
        try { PipelineHealthCollector.labelInc("TOKEN_REFRESH_POLICY_OVERVIEW_SKIP_4350") } catch (_: Throwable) {}
        null
    }

    private val seenMints = ConcurrentHashMap<String, Long>()
    // V5.9.44: Unified TTLs across paper/live. Per V5.9.34 the scanner is
    // meant to be wide open — classification is the decision gate's job.
    // Previous 2x-longer live TTLs starved the scanner of fresh tokens
    // (user: "Scanner in live nulled").
    // V5.9.363 — wider funnel: cut seen TTL 20s→12s so re-discovered tokens
    // can be re-emitted to the watchlist faster.
    private fun getSeenTtl(): Long = 12_000L

    private val rejectedMints = ConcurrentHashMap<String, Long>()
    // V5.9.495h — operator forensics: 8s TTL was too short. A rejected
    // token re-appeared in the very next scan, hit phase=distribution on
    // tick 1-2 again, got re-rejected. Operator: "sweep is killing tokens
    // as soon as they land nothing can run". 60s TTL gives the upstream
    // rejection a meaningful cooldown without permanently banishing a
    // mint that might genuinely turn around within a couple of cycles.
    private fun getRejectedTtl(): Long = 60_000L

    private val cooldownHitCount = ConcurrentHashMap<String, Int>()
    private val saturatedMints = ConcurrentHashMap<String, Long>()
    private fun getMaxCooldownHits(): Int = 20
    private fun getSaturationTtl(): Long = 30_000L

    @Volatile private var telemetryRawScanned = 0
    @Volatile private var telemetryCooldownHits = 0
    @Volatile private var telemetryRugRejects = 0
    @Volatile private var telemetryLiqRejects = 0
    @Volatile private var telemetryEnqueued = 0
    @Volatile private var telemetryStaleDrops = 0
    @Volatile private var telemetrySaturatedDrops = 0
    @Volatile private var telemetrySourceAttempts = 0
    @Volatile private var telemetrySourceSuccesses = 0
    @Volatile private var telemetrySourceErrors = 0
    @Volatile private var lastScanCycleMs = 0L
    @Volatile private var lastSourceAttemptMs = 0L
    private var lastTelemetryLogMs = 0L

    private val semaphore = Semaphore(8)  // V5.9.1432 6->8: more concurrent sources, full-parallel batch (was serial chunked groups)

    // V5.9.1471 — 12_000 -> 6_000. Throughput root-cause: the scan cycle is
    // FULL-PARALLEL (V5.9.1432) and gated by the single slowest source. With dead
    // endpoints (geckoterminal sr=56%, helius sr=0%, groq sr=0%) each burned the
    // full 12s timeout, pinning avg cycle at ~12.5s (target <=12s) -> "buys then
    // idles" because exit sweeps + new-buy decisions only get a fresh window every
    // 12.5s. Healthy sources respond in 300-1000ms (birdeye 466 / dex 379 / cg 344),
    // so a 6s ceiling never truncates a live source but halves the cycle when one is
    // dead. Doctrine: serves volume (more cycles/min) with zero quality cost.
    // V5.0.4175 — 6_000 -> 5_000. Field log 20:53:57 showed simultaneous timeout
    // streak (scanPumpFunDirect streak=27, four other sources streak=3-9) burning
    // ~30s of cycle time. Healthy sources finish in 300–1500ms; trimming 1s off the
    // per-source ceiling cuts ~5s off worst-case parallel cycles when 5 sources hang.
    private val SOURCE_SCAN_TIMEOUT_MS = 5_000L

    // V5.9.1497 — SCANNER LOOP BUDGET (spec 5.0.3502 §2). Hard wall-clock
    // ceiling for the whole parallel deep-scan batch. Even if several sources
    // hang at their 6s per-source timeout AND queue behind the concurrency
    // permit, the batch CANNOT exceed this — the cycle returns and the loop
    // continues. Target: avg cycle <10s, no cycle >30s. Healthy sources finish
    // in 300-1000ms so this never truncates a good cycle.
    // V5.0.4175 — 14_000 -> 8_000. Field snapshot 20:53:57 showed cycle 17–48s
    // with all five poll sources timing out simultaneously (streak=27/9/4/4/3),
    // dragging avg cycle to 7288ms and triggering EXIT_COORDINATOR_STALE_RESET
    // (22× in 1394s session). 8s is still 1.6× the slowest healthy source —
    // PumpPortal WS firehose runs on a separate path and is NOT affected.
    private val SCAN_BATCH_BUDGET_MS = 8_000L
    // Per-source consecutive-timeout history → adaptive deprioritization. A
    // source that times out repeatedly is SKIPPED on a rotating basis (1 in N
    // cycles) so it stops eating the batch budget, but is NEVER permanently
    // banned — the 500-token intake pool must stay fed (operator rule).
    private val sourceTimeoutStreak = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val SOURCE_DEPRIORITIZE_AFTER = 3   // consecutive timeouts before skipping
    private val SOURCE_SKIP_EVERY = 3           // when deprioritized, run 1 of every 3 cycles

    @Volatile private var memorySafeMode = false
    @Volatile private var oomCount = 0
    @Volatile private var scanRotation = 0
    @Volatile private var isRunning = false
    @Volatile private var lastNewTokenFoundMs = System.currentTimeMillis()
    @Volatile private var lastStalenessCheckMs = System.currentTimeMillis()

    private val STALENESS_THRESHOLD_MS = 60_000L

    fun getCachedRcScore(mint: String): Int? = rcScoreCache[mint]

    fun getThroughputTelemetry(): String {
        return "SRC=$telemetrySourceAttempts OK=$telemetrySourceSuccesses ERR=$telemetrySourceErrors RAW=$telemetryRawScanned CD=$telemetryCooldownHits RUG=$telemetryRugRejects LIQ=$telemetryLiqRejects ENQ=$telemetryEnqueued STALE=$telemetryStaleDrops SAT=$telemetrySaturatedDrops"
    }

    /**
     * V5.9.365 — structured snapshot for UI rendering. The string getter above
     * is convenient for log lines but UIs need typed numbers.
     */
    data class ThroughputSnapshot(
        val raw: Int,
        val cd: Int,
        val rug: Int,
        val liqRej: Int,
        val enq: Int,
        val stale: Int,
        val sat: Int,
        val src: Int = 0,
        val ok: Int = 0,
        val err: Int = 0,
        val alive: Boolean = false,
        val ageSec: Long = 9999L,
    )
    fun getThroughputTelemetrySnapshot(): ThroughputSnapshot = ThroughputSnapshot(
        raw     = telemetryRawScanned,
        cd      = telemetryCooldownHits,
        rug     = telemetryRugRejects,
        liqRej  = telemetryLiqRejects,
        enq     = telemetryEnqueued,
        stale   = telemetryStaleDrops,
        sat     = telemetrySaturatedDrops,
        src     = telemetrySourceAttempts,
        ok      = telemetrySourceSuccesses,
        err     = telemetrySourceErrors,
        alive   = isAlive(),
        ageSec  = (System.currentTimeMillis() - maxOf(lastScanCycleMs, lastSourceAttemptMs, lastNewTokenFoundMs)) / 1000L,
    )

    fun resetTelemetry() {
        telemetryRawScanned = 0
        telemetryCooldownHits = 0
        telemetryRugRejects = 0
        telemetryLiqRejects = 0
        telemetryEnqueued = 0
        telemetryStaleDrops = 0
        telemetrySaturatedDrops = 0
        telemetrySourceAttempts = 0
        telemetrySourceSuccesses = 0
        telemetrySourceErrors = 0
    }

    private fun isSaturated(mint: String): Boolean {
        val saturatedAt = saturatedMints[mint] ?: return false
        return System.currentTimeMillis() - saturatedAt < getSaturationTtl()
    }

    private fun recordCooldownHit(mint: String) {
        telemetryCooldownHits++
        val hits = cooldownHitCount.merge(mint, 1) { a, b -> a + b } ?: 1
        if (hits >= getMaxCooldownHits()) {
            saturatedMints[mint] = System.currentTimeMillis()
            cooldownHitCount.remove(mint)
            telemetrySaturatedDrops++
            ErrorLogger.debug("Scanner", "🔇 SATURATED: $mint (hit ${getMaxCooldownHits()}x in cooldown)")
        }
    }

    fun getStatus(): String {
        val staleSeconds = (System.currentTimeMillis() - lastNewTokenFoundMs) / 1000
        return "Scanner: running=$isRunning alive=${isAlive()} seenMints=${seenMints.size} rejectedMints=${rejectedMints.size} scanRotation=$scanRotation stale=${staleSeconds}s src=$telemetrySourceAttempts ok=$telemetrySourceSuccesses err=$telemetrySourceErrors"
    }

    fun isAlive(): Boolean {
        val jobActive = scanJob?.isActive == true
        val recentPulse = System.currentTimeMillis() - maxOf(lastScanCycleMs, lastSourceAttemptMs, lastNewTokenFoundMs) < 90_000L
        return isRunning && jobActive && recentPulse
    }

    fun hasZeroOutputFor(ms: Long): Boolean {
        val age = System.currentTimeMillis() - maxOf(lastSourceAttemptMs, lastNewTokenFoundMs, lastScanCycleMs)
        return isRunning && age > ms && telemetryRawScanned == 0 && telemetryEnqueued == 0
    }

    fun recordNewTokenFound() {
        lastNewTokenFoundMs = System.currentTimeMillis()
    }

    fun checkAndResetIfStale(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastStalenessCheckMs < 10_000L) return false
        lastStalenessCheckMs = now

        val staleDuration = now - lastNewTokenFoundMs
        if (staleDuration > STALENESS_THRESHOLD_MS) {
            telemetryStaleDrops++
            ErrorLogger.warn("Scanner", "⚠️ Scanner STALE for ${staleDuration / 1000}s - forcing soft reset")
            onLog("⚠️ Scanner stale for ${staleDuration / 1000}s - soft reset")
            forceReset()
            lastNewTokenFoundMs = now
            return true
        }
        return false
    }

    fun forceReset() {
        cooldownHitCount.clear()
        saturatedMints.clear()
        resetTelemetry()
        scanRotation = 0
        lastNewTokenFoundMs = System.currentTimeMillis()
        lastScanCycleMs = System.currentTimeMillis()
        ErrorLogger.info("Scanner", "Force reset - cleared transient state only")
        onLog("🔄 Scanner soft reset - preserved seen/rejected cooldowns")
        try { MarketsTelemetry.latestThroughput = getThroughputTelemetrySnapshot() } catch (_: Exception) {}
    }

    private val scannerExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) {
            ErrorLogger.info("Scanner", "Scanner coroutine cancelled (normal shutdown)")
            return@CoroutineExceptionHandler
        }
        ErrorLogger.error(
            "Scanner",
            "Scanner coroutine exception: ${throwable.javaClass.simpleName}: ${throwable.message}",
            throwable
        )
        onLog("⚠️ Scanner error: ${throwable.javaClass.simpleName} - ${throwable.message?.take(50)}")
    }

    private suspend fun runScan(name: String, block: suspend () -> Unit) {
        // V5.0.6363 — Scanner source circuit breaker. If the source has hit
        // TRIP_THRESHOLD consecutive timeouts, skip it for COOLDOWN_MS ms
        // so it stops burning the batch budget. Auto-heals on first success.
        if (!ScannerSourceCircuitBreaker6363.shouldRun(name)) {
            try { PipelineHealthCollector.labelInc("SCANNER_SOURCE_CIRCUIT_BREAKER_SKIP_6363") } catch (_: Throwable) {}
            try { ScannerSourceCircuitBreaker6363.noteSkipped8924(name) } catch (_: Throwable) {}   // V5.0.8924
            return
        }
        telemetrySourceAttempts++
        lastSourceAttemptMs = System.currentTimeMillis()
        val startedAt = System.currentTimeMillis()
        val rawBefore = telemetryRawScanned
        val enqBefore = telemetryEnqueued
        try {
            if (!ScannerSourceWindow9320.completed(SOURCE_SCAN_TIMEOUT_MS, block)) {
                telemetrySourceErrors++
                val streak = (sourceTimeoutStreak[name] ?: 0) + 1  // V5.9.1497
                sourceTimeoutStreak[name] = streak
                // V5.0.6363 — feed the breaker; may trip after TRIP_THRESHOLD consecutive.
                val tripped = ScannerSourceCircuitBreaker6363.onTimeout(name)
                try { ScannerSourceCircuitBreaker6363.noteTimeout8924(name, (telemetryEnqueued - enqBefore).toLong(), tripped) } catch (_: Throwable) {}   // V5.0.8924
                ErrorLogger.warn("Scanner", "$name timed out after ${SOURCE_SCAN_TIMEOUT_MS}ms (streak=$streak)")
                try { ForensicLogger.lifecycle("SCANNER_SOURCE_TIMEOUT", "name=$name raw=${telemetryRawScanned - rawBefore} enq=${telemetryEnqueued - enqBefore} durMs=${System.currentTimeMillis() - startedAt}") } catch (_: Throwable) {}
                if (tripped) {
                    try { ForensicLogger.lifecycle("SCANNER_SOURCE_CIRCUIT_BREAKER_TRIPPED_6363", "name=$name streak=$streak cooldownMs=${ScannerSourceCircuitBreaker6363.COOLDOWN_MS}") } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("SCANNER_SOURCE_CIRCUIT_BREAKER_TRIPPED_6363") } catch (_: Throwable) {}
                }
                return
            }
            telemetrySourceSuccesses++
            sourceTimeoutStreak.remove(name)  // V5.9.1497 — healthy → reset deprioritization
            ScannerSourceCircuitBreaker6363.onSuccess(name)  // V5.0.6363 — clear breaker on success
            try { ScannerSourceCircuitBreaker6363.noteDone8924(name, System.currentTimeMillis() - startedAt) } catch (_: Throwable) {}   // V5.0.8924
            try {
                ForensicLogger.lifecycle(
                    "SCANNER_SOURCE_DONE",
                    "name=$name raw=${telemetryRawScanned - rawBefore} enq=${telemetryEnqueued - enqBefore} durMs=${System.currentTimeMillis() - startedAt}"
                )
            } catch (_: Throwable) {}
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            telemetrySourceErrors++
            // V5.0.6363 — non-timeout errors don't count toward the trip streak
            // (the request completed with a definitive answer).
            ScannerSourceCircuitBreaker6363.onError(name)
            ErrorLogger.warn("Scanner", "$name error: ${e.message}")
            try { ForensicLogger.lifecycle("SCANNER_SOURCE_ERROR", "name=$name err=${e.javaClass.simpleName}:${e.message?.take(80)}") } catch (_: Throwable) {}
        } finally {
            try { MarketsTelemetry.latestThroughput = getThroughputTelemetrySnapshot() } catch (_: Exception) {}
        }
    }

    private suspend fun runScanBatch(vararg scans: Pair<String, suspend () -> Unit>) = coroutineScope {
        // V5.9.1432 — FULL-PARALLEL SCAN BATCH (root-cause fix for 27s cycle).
        // OLD: chunked(cap) ran sources in SERIAL GROUPS — each group blocked on
        // awaitAll() of its slowest source (12s timeout) before the next group
        // even started. With ~16 sources / cap 6 = 3 serial groups ≈ 3×9s ≈ 27s,
        // which is exactly the observed avg-cycle 27038ms (target 12000ms).
        // NEW: fire ALL sources at once, bounded only by a global permit count,
        // so the whole cycle is gated by the single slowest source (~12s), not the
        // SUM of the groups. A permit semaphore still caps concurrent in-flight
        // calls to protect API rate limits; the protected PumpPortal WS firehose
        // is a separate path and untouched.
        val overlayCap = try { RuntimeConfigOverlay.scannerConcurrencyCap() } catch (_: Throwable) { 0 }
        // V5.0.6017 — source-breadth fairness. The batch contains 16-20 scanner
        // sources, but the old 8-12 permit cap plus 8s batch wall let early noisy
        // Pump/Raydium calls occupy permits while later Dex/Gecko/CoinGecko/Birdeye
        // sources were cancelled before they could admit candidates. Start the full
        // source set immediately (still bounded by SharedHttpClient, Gecko bucket,
        // BirdeyeBudgetGate and per-source timeouts) so all scanner sources get a
        // real chance every cycle. This fixes source collapse without hard-blocking
        // Pump/Raydium or adding hot-path LLM/API work.
        val requestedPermits6017 = if (overlayCap > 0) overlayCap else scans.size
        val permits = requestedPermits6017.coerceIn(12, 24).coerceAtLeast(scans.size.coerceAtMost(24))
        val gate = kotlinx.coroutines.sync.Semaphore(permits)
        // V5.9.1497 — ADAPTIVE DEPRIORITIZATION (spec §2): a source that has timed
        // out SOURCE_DEPRIORITIZE_AFTER+ consecutive cycles is skipped on a rotating
        // basis (run 1 in SOURCE_SKIP_EVERY cycles) so it stops burning the batch
        // budget. Never permanently banned — it re-enters on its cadence so the
        // intake pool keeps refilling. Healthy sources (streak<threshold) always run.
        // V5.0.3686 — SOURCE API RESTORE.
        // The adaptive deprioritizer was the wrong failure mode for token-source APIs:
        // after 3 timeouts it skipped 2 of every 3 cycles. In field logs this looked
        // exactly like "Pump=0 / Dex=0" and let PumpPortal WS dominate by default.
        // Per source-balanced doctrine, timeout history may be telemetry, not an intake
        // veto. Run every source every cycle; per-source withTimeout still caps damage.
        val active = scans.toList().also { all ->
            try {
                val bad = sourceTimeoutStreak.entries
                    .filter { it.value >= SOURCE_DEPRIORITIZE_AFTER }
                    .joinToString(",") { "${it.key}:${it.value}" }
                if (bad.isNotBlank()) ForensicLogger.lifecycle(
                    "SCANNER_SOURCE_TIMEOUT_HISTORY",
                    "attemptingAllSources=true timedOut=$bad total=${all.size}"
                )
            } catch (_: Throwable) {}
        }
        // V5.9.1497 — HARD BATCH BUDGET (spec §2): the whole batch can never exceed
        // SCAN_BATCH_BUDGET_MS. withTimeoutOrNull cancels any still-in-flight source
        // and lets the loop continue — a hung source degrades priority (streak++ via
        // its own per-source timeout) instead of stalling loop exit. No cycle >30s.
        val batchStart = System.currentTimeMillis()
        // V5.0.7152 §A PRIORITY ORDER PLUS A PERMIT CAP IS A STARVATION MACHINE.
        //
        // Operator's 5.0.7145 intake, one session:
        //
        //   MEME_REGISTRY_RESTORE 160   PUMP_PORTAL_WS 139   (WS stream, not
        //   batched)  ...  SCANNER_DIRECT_PUMP_FUN_NEW 5   PUMP_FUN_NEW 5
        //   SCANNER_DIRECT_PUMP_FUN_GRADUATE 2
        //
        // A Solana memecoin bot whose fresh-launch feeds deliver five
        // candidates a session is not discovering; it is recycling its own
        // registry. The cause is the interaction of three separate limits
        // that were each reasonable alone:
        //
        //   Semaphore(8)             — at most 8 sources in flight
        //   SOURCE_SCAN_TIMEOUT_MS   — each may hold a permit for 5s
        //   SCAN_BATCH_BUDGET_MS     — the whole batch is cancelled at 8s
        //
        // and this comparator, which sorted STRICTLY by tier with the launch
        // feeds at tier 2. With ~16-20 sources the first eight permits all go
        // to tier 0. On this device tier 0 contains geckoterminal at sr=26%
        // with 44 fifth-hundreds — a source that reliably burns its whole 5s.
        // Several such sources hold every permit for 5 of the 8 budgeted
        // seconds; the launch feeds acquire what is left, and the batch is
        // cancelled out from under them before they answer. They are not slow
        // and they are not failing. They are queued behind the dead, every
        // cycle, by construction — which is why the batch-cancel path does not
        // even feed onTimeout, so they never trip the breaker, never get
        // deprioritised, and the starvation is invisible.
        //
        // The comparator's own stated intent is "a cycle never spends its
        // first permits only on Pump/Raydium". Strict tiering achieves the
        // exact mirror of that: it spends them only on NOT-Pump. Interleave
        // instead — round-robin across tiers so the first eight permits carry
        // a mix. Tier order is preserved WITHIN each round, so the broad
        // sources still go first; they simply no longer go first eight times.
        val tiered7152 = active.groupBy {
            val n = it.first.uppercase()
            when {
                n.contains("DEX") || n.contains("GECKO") || n.contains("BIRDEYE") || n.contains("BLUECHIP") || n.contains("TOPVOLUME") || n.contains("NARRATIVE") -> 0
                n.contains("RAYDIUM") || n.contains("METEORA") -> 1
                n.contains("PUMP") || n.contains("FRESH") -> 2
                else -> 1
            }
        }.toSortedMap().mapValues { (_, v) -> v.sortedBy { it.first } }
        val balancedActive6017 = buildList {
            val cursors = tiered7152.keys.associateWith { 0 }.toMutableMap()
            var remaining = active.size
            while (remaining > 0) {
                var progressed = false
                for (tier in tiered7152.keys) {
                    val rows = tiered7152[tier] ?: continue
                    val i = cursors[tier] ?: 0
                    if (i >= rows.size) continue
                    add(rows[i])
                    cursors[tier] = i + 1
                    remaining--
                    progressed = true
                }
                if (!progressed) break
            }
        }
        try {
            ForensicLogger.lifecycle(
                "SCANNER_TIER_INTERLEAVED_7152",
                "sources=${active.size} tiers=${tiered7152.keys.joinToString("/")} " +
                    "first8=${balancedActive6017.take(8).joinToString(",") { it.first }}",
            )
        } catch (_: Throwable) {}
        // V5.0.7152 — record which sources actually finished, so a batch
        // cancellation can name the ones it cut off. The old log said only
        // "slow sources cancelled", which reads as a property of the sources;
        // when the real cause is permit starvation the cancelled source was
        // never slow, it was never started. Naming them is the difference
        // between a diagnosis and a shrug.
        val completed7152 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val finished = kotlinx.coroutines.withTimeoutOrNull(SCAN_BATCH_BUDGET_MS) {
            balancedActive6017.map { (name, block) ->
                async(Dispatchers.IO) {
                    // V5.0.9273 — an established-coin source runs on its own clock, off this batch (EstablishedIntake9273)
                    if (EstablishedIntake9273.detached9273(name, block)) { completed7152.add(name); return@async }
                    gate.acquire()
                    try { runScan(name, block); completed7152.add(name) } finally { gate.release() }
                }
            }.awaitAll()
            true
        }
        if (finished == null) {
            val durMs = System.currentTimeMillis() - batchStart
            val cut7152 = balancedActive6017.map { it.first }.filterNot { completed7152.contains(it) }
            ErrorLogger.warn("Scanner", "⏱ SCAN_BATCH_BUDGET_EXCEEDED durMs=$durMs budget=$SCAN_BATCH_BUDGET_MS — batch cancelled, loop continues")
            try {
                ForensicLogger.lifecycle(
                    "SCANNER_BATCH_BUDGET_EXCEEDED",
                    "durMs=$durMs budget=$SCAN_BATCH_BUDGET_MS sources=${balancedActive6017.size} permits=$permits " +
                        "completed=${completed7152.size} cutOff=${cut7152.joinToString(",").take(240)}",
                )
                // A cancelled source is an ABSENCE — we stopped waiting. It is
                // deliberately NOT fed to onTimeout (that would trip the
                // breaker for our own impatience, and is why these never
                // showed up in SCANNER_SOURCE_TIMEOUT). Counted separately so
                // the starvation is visible without being blamed on the source.
                for (name in cut7152) {
                    PipelineHealthCollector.labelInc("SCANNER_SOURCE_CUT_BY_BATCH_BUDGET_7152")
                    PipelineHealthCollector.labelInc("SCANNER_SOURCE_CUT_BY_BATCH_BUDGET_7152|$name".take(60))
                }
            } catch (_: Throwable) {}
        }
    }

    fun start() {
        if (isRunning) {
            ErrorLogger.warn("Scanner", "Scanner already running, ignoring start()")
            return
        }

        ErrorLogger.info("Scanner", "SolanaMarketScanner.start() called")
        isRunning = true
        val now = System.currentTimeMillis()
        lastScanCycleMs = now
        lastSourceAttemptMs = now
        lastNewTokenFoundMs = now
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scannerExceptionHandler + com.lifecyclebot.engine.AllocOwner9462.of("SolanaMarketScanner"))
        scope?.let { EstablishedIntake9273.start9320(it) }

        // V5.9.639 — 2461 scanner-authority restore.
        // Do NOT run the cold API test before the real scan loop. On device,
        // runTestScan can stall on external Dex/Pump/profile calls; when it
        // sits ahead of scanLoop the UI shows Scanning but MarketsTelemetry
        // stays at its default snapshot: RAW 0 / ENQ 0 / scan stale 9999s.
        // Publish a heartbeat immediately, start the real loop first, and run
        // the diagnostic probe in a separate best-effort coroutine.
        try { MarketsTelemetry.latestThroughput = getThroughputTelemetrySnapshot() } catch (_: Exception) {}
        scanJob = scope?.launch {
            ErrorLogger.info("Scanner", "scanLoop starting immediately (cold test is non-blocking)...")
            scanLoop()
        }
        scope?.launch {
            try { runTestScan() } catch (t: Throwable) {
                ErrorLogger.warn("Scanner", "non-blocking test scan failed: ${t.message}")
            }
        }
        onLog("SolanaMarketScanner started")
    }

    fun stop() {
        ErrorLogger.info("Scanner", "SolanaMarketScanner.stop() called")
        isRunning = false
        EstablishedIntake9273.stop9320()
        scanJob?.cancel()
        scanJob = null
        scope?.cancel()
        scope = null
        onLog("SolanaMarketScanner stopped")
    }

    private suspend fun runTestScan() {
        try {
            onLog("🧪 Running lifecycle test scan...")
            val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
            ErrorLogger.info("Scanner", "TEST: Fetching newest token profiles...")

            // V5.9.365 — DexScreener cold-start is flaky. Was 1-shot with no
            // retries → routinely produced a single `TEST FAILED` ERROR on first
            // boot. Now retries 4× with backoff and downgrades to WARN so the
            // Errors panel stays clean. Real scanning resumes next cycle anyway.
            val body = getWithRetry(url, maxRetries = 4) ?: run {
                ErrorLogger.warn("Scanner", "TEST: cold-start fetch failed (DexScreener unreachable) — will retry next scan cycle")
                onLog("⚠️ Cold-start API probe failed (transient) — scanner will retry on next cycle")
                return
            }

            val profiles = if (body.startsWith("[")) JSONArray(body) else {
                ErrorLogger.warn("Scanner", "TEST: cold-start got non-array response — will retry next scan cycle")
                onLog("⚠️ Cold-start API probe got bad format (transient)")
                return
            }

            ErrorLogger.info("Scanner", "TEST OK: Got ${profiles.length()} token profiles")
            onLog("✅ API OK: ${profiles.length()} profiles received")

            var added = 0
            var checked = 0
            for (i in 0 until minOf(profiles.length(), 50)) {
                if (added >= 5) break

                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue

                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue

                checked++

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue

                val liq = pair.liquidity
                if (liq < 1000) continue

                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis())

                val token = ScannedToken(
                    mint = mint,
                    symbol = pair.baseSymbol,
                    name = pair.baseName,
                    source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was RAYDIUM_NEW_POOL)
                    liquidityUsd = liq,
                    volumeH1 = pair.candle.volumeH1,
                    mcapUsd = pair.candle.marketCap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = pair.candle.buysH1 + pair.candle.sellsH1,
                    score = 20.0,
                )

                if (!passesFilter(token)) {
                    ErrorLogger.info("Scanner", "TEST: ${pair.baseSymbol} rejected by filters")
                    continue
                }

                emitWithRugcheck(token)
                added++
                ErrorLogger.info("Scanner", "TEST: Added ${pair.baseSymbol} (age=${ScannerLearning.ageDisplay9465(ageHours)})")
                onLog("🎯 Test: ${pair.baseSymbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liq.toInt()}")
            }

            if (added == 0) onLog("⚠️ Test: No tokens passed (checked $checked)")
            else onLog("✅ Test: $added diverse tokens added")
        } catch (e: CancellationException) {
            ErrorLogger.info("Scanner", "TEST: Scan cancelled")
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "TEST ERROR: ${e.message}", e)
            onLog("❌ Test error: ${e.message?.take(50)}")
        }
    }

    private suspend fun scanLoop() {
        ErrorLogger.info("Scanner", "scanLoop() entered")
        while (isRunning) {
            val c = cfg()
            // V5.0.8772 — code audit (discovery F4): the LLM tuner could set scanIntervalSecs to 60 s and nothing clamped it
            // (8756 log: 6 deep-scan batches in 333 s), so every non-WS feed arrived ~5x late. The interval is clamped to the
            // designed cadence and run at a fixed rate: the batch's own duration is subtracted from the wait.
            val scanIntervalMs = ScanCadence8772.scanIntervalMs8772(c.scanIntervalSecs)
            val batchStart8772 = System.currentTimeMillis()
            ErrorLogger.debug("Scanner", "Scan interval: ${scanIntervalMs}ms")

            try {
                cleanupSeenMaps()

                val sScanTier = ScalingMode.activeTier(
                    TreasuryManager.treasurySol * WalletManager.lastKnownSolPrice
                )
                val tn = if (sScanTier != ScalingMode.Tier.MICRO) {
                    " ${sScanTier.icon}${sScanTier.label}"
                } else {
                    ""
                }

                lastScanCycleMs = System.currentTimeMillis()
                val cycleStartedAtMs = lastScanCycleMs  // V5.9.793 — operator audit Item 6 timing
                try { MarketsTelemetry.latestThroughput = getThroughputTelemetrySnapshot() } catch (_: Exception) {}
                scanRotation = (scanRotation + 1) % 4

                if (scanRotation == 0 && seenMints.size > 200) {
                    cleanupSeenMaps()
                    onLog("🔄 Scanner refresh: recycled expired cooldown entries")
                    ErrorLogger.info("Scanner", "Forced refresh: recycled expired cooldown entries only")
                }

                onLog("🌐 Scan #$scanRotation$tn - Starting scan cycle")
                ErrorLogger.info("Scanner", "Scan cycle #$scanRotation starting")

                // V5.9.663e — operator-approved BACKPRESSURE throttle.
                // Smoke logs proved the scanner was outrunning the loop:
                //   'Watchlist processing deferred 204 token(s);
                //    processed=96 total=300'
                // When the watchlist is at/near the loop's per-tick
                // cap (250, set by V5.9.663d in BotService.kt), running
                // all 13 scan sources just dumps more mints onto a
                // fully-saturated loop, starving the main thread and
                // tripping ANR. While saturated, only run the priority
                // Pump.fun scans (those produce the highest-quality
                // candidates the bot actually trades). Once the loop
                // drains via TTL/churn below the threshold, full
                // 13-source scanning auto-resumes — no manual reset.
                // V5.9.693 — Remove scanner backpressure gate.
                // Threshold was 200 but the protected intake pool operates at
                // 500-3000 tokens; watchlist routinely sits at 700-800 which
                // caused EVERY cycle to skip DEX_TRENDING, DEX_BOOSTED, BirdEye,
                // CoinGecko etc., starving BlueChip / Quality / Moonshot of the
                // $75K+ mcap tokens they need. The 250-token per-tick processing
                // cap in BotService already throttles the main loop — the scanner
                // running all sources does NOT increase main-thread pressure, it
                // only adds tokens to the registry that the loop picks up across
                // multiple ticks. Disable backpressure completely; rely on the
                // per-tick cap and natural TTL churn to self-regulate.
                val watchlistNow = GlobalTradeRegistry.size()
                val backpressure = false  // V5.9.693: disabled — see comment above
                if (watchlistNow > 2000) {
                    // Log only as informational; never skip sources
                    ErrorLogger.info("Scanner", "REGISTRY_SIZE: watchlist=$watchlistNow (no action — backpressure gate removed)")
                }

                // V5.9.1421 — DE-PRIVILEGE PUMP.FUN (operator: "this isnt a pumpfun
                // bot ... its the full sol network"). Pump.fun was running FIRST as
                // a dedicated PRIORITY fanout every cycle, which — on top of the
                // always-on PumpPortal WS firehose — made pump.fun ~68% of intake and
                // skewed the whole trader toward fresh-launch rugs. Demote pump.fun to
                // a PEER inside the parallel deep-scan batch so Raydium new pools, DEX
                // trending/boosted, Gecko and Birdeye sources compete on equal footing
                // and the watchlist reflects the FULL Solana network, not just pump.fun.
                onLog("🔍 Scanning ALL Solana sources (EQUAL-WEIGHT PARALLEL DEEP SCAN)...")
                if (!backpressure || true) {
                    // V5.0.4097 — starvation detector for established lanes.
                    // If BLUECHIP/DIP_HUNTER/QUALITY produced ≤5 lane evals in
                    // the last cycle window, signal the ScannerSourceBrain so
                    // established-asset feeders get a 1.5x intake boost for the
                    // next 60s. Soft-shape only — no source ever disabled.
                    try {
                        val laneStats = PipelineHealthCollector.laneEvalCountsLight8081()
                        val established = (laneStats["BLUECHIP"] ?: 0L) +
                            (laneStats["DIP_HUNTER"] ?: 0L) +
                            (laneStats["QUALITY"] ?: 0L)
                        val memes = (laneStats["MOONSHOT"] ?: 0L) +
                            (laneStats["SHITCOIN"] ?: 0L) +
                            (laneStats["EXPRESS"] ?: 0L) +
                            (laneStats["PROJECT_SNIPER"] ?: 0L)
                        if (established <= 5L && memes >= 30L) {
                            ScannerSourceBrain.signalStarvation(established = true)
                        }
                    } catch (_: Throwable) { /* fail-open */ }

                    val birdeyeOk = com.lifecyclebot.engine.BirdeyeBudgetGate.canAffordScannerLane()
                    // V5.0.4560 — FULL SOLANA SOURCE BREADTH RESTORE.
                    // Operator: "why are we so source limited for tokens? full solana network".
                    // Runtime 4538 intake was dominated by SCANNER_DIRECT_RAYDIUM_NEW_POOL,
                    // SCANNER_DIRECT_PUMP_FUN_NEW and tiny Dex boosted/trending counts while
                    // CASHGEN/TREASURY/BLUECHIP needed established Solana liquidity. The old
                    // V5.0.4171 data-conservation policy literally disabled GeckoTerminal,
                    // Meteora and CoinGecko established feeders and staggered DexScreener so
                    // only one DEX endpoint ran per four cycles. That preserved bandwidth but
                    // amputated source breadth. Restore broad Solana coverage while keeping
                    // existing per-source timeout, Gecko 28/min token bucket, Birdeye budget
                    // gate, batch budget and BotService per-tick processing cap intact.
                    val rot = scanRotation
                    val deepScans = mutableListOf<Pair<String, suspend () -> Unit>>(
                        // Real-time launch/meme sources remain peers, not privileged owners.
                        "scanPumpFunDirect" to { scanPumpFunDirect() },
                        "scanPumpFunActive" to { scanPumpFunActive() },
                        "scanPumpGraduates" to { scanPumpGraduates() },
                        "scanFreshLaunches" to { scanFreshLaunches() },
                        "scanPumpFunVolume" to { scanPumpFunVolume() },
                        // DexScreener public Solana surfaces every cycle. These are the
                        // broadest no-key discovery endpoints already wired in-app; running
                        // all of them avoids first-minute source monoculture after restarts.
                        "scanDexBoosted" to { scanDexBoosted() },
                        "scanDexTrending" to { scanDexTrending() },
                        "scanDexGainers" to { scanDexGainers() },
                        "scanTopVolumeTokens" to { scanTopVolumeTokens() },
                        // Raydium new-pool feeder every cycle; 4559 routes fresh Raydium
                        // candidates through PumpPortal auto before Jupiter quote fallback.
                        "scanRaydiumNewPools" to { scanRaydiumNewPools() },
                        // V5.0.4589 — Solana blue-chip watchlist feeder EVERY cycle
                        // (not gated by rot%4). Feeds established assets like JUP/WIF/
                        // BONK/JITO/PYTH/RENDER into BLUECHIP/DIP_HUNTER/QUALITY lanes
                        // so the whole-Solana-network trader actually gets flow beyond
                        // pump.fun new-mints. Operator P1: quality/bluechip lanes were
                        // starving because the CoinGecko-established feed is
                        // rate-limited and only ran every 4th cycle.
                        "scanSolanaBlueChipWatchlist" to { scanSolanaBlueChipWatchlist() },
                        // V5.0.7807 — the market-sweep source was removed from this batch.
                        // Its 7-provider sweep (26 s/provider) could never finish
                        // inside SOURCE_SCAN_TIMEOUT_MS (5 s) / SCAN_BATCH_BUDGET_MS
                        // (8 s), so "no sweep yet" / hunted=0 forever. The sweep now
                        // runs in engine.market.ResidentHunterWorker7807 on its own
                        // cadence and hands hunts back via emitResidentHunt7807.
                        // Field Manual L412.
                    )
                    // GeckoTerminal / CoinGecko full-network feeders are re-enabled but
                    // staggered through the existing Gecko budget so they cannot wedge the
                    // hot scanner loop or exceed free-tier limits. This wakes Orca/Meteora/
                    // established Solana assets that Dex profile/boost endpoints miss.
                    // V5.0.8703 — Meteora's own keyless pool API, every rotation and off the Gecko budget (MeteoraPools8703).
                    deepScans += "scanMeteoraPools8703" to { scanMeteoraPools8703() }
                    when (rot % 4) {
                        0 -> deepScans += "scanGeckoTrendingPools" to { scanGeckoTrendingPools() }
                        1 -> deepScans += "scanGeckoTopPoolsByVolume" to { scanGeckoTopPoolsByVolume() }
                        2 -> deepScans += "scanMeteoraPoolsViaGecko" to { if (meteoraDirectFound8703 == 0) scanMeteoraPoolsViaGecko() }
                        3 -> {
                            deepScans += "scanCoinGeckoTrending" to { scanCoinGeckoTrending() }
                            deepScans += "scanCoinGeckoEstablished" to { scanCoinGeckoEstablished() }
                        }
                    }
                    if (birdeyeOk) {
                        deepScans += "scanBirdeyeTrending" to { scanBirdeyeTrending() }
                        deepScans += "scanBirdeyeMemeList" to { scanBirdeyeMemeList() }
                        deepScans += "scanBirdeyeMarkets" to { scanBirdeyeMarkets() }
                        deepScans += "scanBirdeyeNewListing" to { scanBirdeyeNewListing() }
                        deepScans += "scanBirdeyeNarratives" to { scanBirdeyeNarratives() }
                    }
                    try {
                        PipelineHealthCollector.labelInc("SCAN_FULL_SOLANA_SOURCE_BREADTH_4560")
                        ForensicLogger.lifecycle("SCAN_FULL_SOLANA_SOURCE_BREADTH_4560", "sources=${deepScans.joinToString(",") { it.first }} rot=$rot birdeye=$birdeyeOk geckoBudgeted=true dexEveryCycle=true")
                    } catch (_: Throwable) {}
                    runScanBatch(*deepScans.toTypedArray())
                }

                // V5.9.639 — hard fallback for the 2461 scanner-authority path.
                // If every rich source returned before constructing a ScannedToken,
                // RAW remains unchanged. Do a minimal direct profile pass so the
                // Meme universe cannot sit at RAW 0 / WL 0 while the bot is running.
                if (telemetryRawScanned == 0 && telemetryEnqueued == 0) {
                    runScan("scanEmergencyDexProfiles") { scanEmergencyDexProfiles() }
                }

                onLog("✅ Scan cycle #$scanRotation complete")

                // V5.9.793 — operator audit Item 6: record cycle duration so
                // the Universe Health screen can show avg/p95/max vs the
                // <12s / <30s targets. Logs but never blocks the scanner.
                try {
                    val cycleDurMs = System.currentTimeMillis() - cycleStartedAtMs
                    com.lifecyclebot.engine.CycleTimingTracker.recordCycle(cycleDurMs)
                    if (cycleDurMs > 30_000L) {
                        ErrorLogger.warn(
                            "Scanner",
                            "⏱ CYCLE_OVER_HARD_LIMIT durMs=$cycleDurMs (target<12000 hard<30000)",
                        )
                    }
                } catch (_: Throwable) { /* timing is best-effort */ }

                cleanupSeenMaps()

                val watchlistSize = GlobalTradeRegistry.size()
                if (scanRotation == 0) {
                    ErrorLogger.info(
                        "Scanner",
                        "Discovery health: seen=${seenMints.size} rejected=${rejectedMints.size} watchlist=$watchlistSize (GlobalTradeRegistry)"
                    )
                    onLog("📊 Discovery: seen=${seenMints.size} rejected=${rejectedMints.size} watchlist=$watchlistSize")
                }

                // Auto-recovery: if watchlist is thin, clear churn state so tokens can re-enter
                // V5.4: Raised threshold from ≤2 to ≤10 — 2 tokens wasn't catching pipeline drains early enough
                // V5.9.363: Raised threshold from ≤10 to ≤30 — fire churn-clear earlier so the watchlist refills faster
                // V5.9.1114: Raise thin threshold to <100. Live-readiness target needs
                // a deep bench; <50 active tokens means scanner/watchlist is choked.
                if (watchlistSize < 100 && seenMints.size > 20) {
                    onLog("⚠️ Watchlist thin ($watchlistSize tokens) - clearing churn state to refill")
                    ErrorLogger.warn(
                        "Scanner",
                        "Auto-recovery: watchlist=$watchlistSize (<100), clearing cooldown/saturation maps"
                    )
                    cooldownHitCount.clear()
                    saturatedMints.clear()
                }

            } catch (e: OutOfMemoryError) {
                oomCount++
                memorySafeMode = true
                ErrorLogger.crash("Scanner", "OutOfMemoryError #$oomCount", Exception(e.message))
                onLog("⚠️ Memory critical #$oomCount - pausing")
                System.gc()
                delay(10_000)
                if (oomCount >= 5) {
                    onLog("⛔ Too many OOM errors - scanner pausing. Restart to retry.")
                    ErrorLogger.error("Scanner", "Scanner paused after $oomCount OOM errors")
                    delay(300_000)
                    oomCount = 0
                    memorySafeMode = false
                }
            } catch (e: CancellationException) {
                ErrorLogger.info("Scanner", "Scanner coroutine cancelled (normal shutdown)")
                throw e
            } catch (e: Exception) {
                ErrorLogger.error("Scanner", "Scanner error: ${e.message}", e)
                onLog("Scanner: ${e.message?.take(50)}")
            }

            delay(ScanCadence8772.fixedRateWaitMs8772(scanIntervalMs, System.currentTimeMillis() - batchStart8772))
        }
    }

    /**
     * V5.0.8128 — the empty-scan fallback asked DexScreener profiles, the provider most scans had just failed on.
     * The market sweep's last snapshot (Jupiter / Raydium / Helius rows, no request made here) is asked first;
     * its figures are the providers' own, 0 stays unknown. Returns the candidates emitted.
     */
    private suspend fun scanEmergencySweepRows8128(): Int {
        val rows = try { com.lifecyclebot.engine.market.MarketSweep7297.emergencyRows8128() } catch (_: Throwable) { emptyList() }
        var found = 0
        for (r in rows) {
            if (isSeen(r.mint)) continue
            if (r.symbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue
            // superseded by V5.0.9465 — the former 24h fallback was fabricated age, not an established-token observation.
            // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
            // val ageHours = if (r.ageHours > 0.0) r.ageHours else 24.0
            val ageHours = ScannerLearning.observedAgeValue9465(r.ageHours)
            val token = ScannedToken(
                mint = r.mint,
                symbol = r.symbol.ifBlank { r.mint.take(6) },
                name = r.name.ifBlank { r.symbol.ifBlank { r.mint.take(6) } },
                source = TokenSource.MARKET_SWEEP,  // V5.0.8633 — the market sweep snapshot (was DEX_TRENDING)
                liquidityUsd = r.liquidityUsd,
                volumeH1 = r.volumeH1Usd,
                mcapUsd = r.mcapUsd,
                pairCreatedHoursAgo = ageHours,
                dexId = "sweep-emergency-8128",
                priceChangeH1 = r.priceChangeH1Pct,
                txCountH1 = r.txCountH1,
                score = scoreToken(r.liquidityUsd, r.volumeH1Usd, r.txCountH1, r.mcapUsd, r.priceChangeH1Pct, ageHours).coerceAtLeast(10.0),
                priceUsd = r.priceUsd,
            )
            if (passesFilter(token)) {
                emitWithRugcheck(token)
                found++
            }
        }
        if (found > 0) {
            ErrorLogger.warn("Scanner", "🛟 Emergency scanner fallback (market sweep 8128) emitted $found candidates")
            onLog("🛟 Emergency scanner fallback (market sweep) emitted $found candidates")
        }
        return found
    }

    private suspend fun scanEmergencyDexProfiles() {
        if (scanEmergencySweepRows8128() > 0) return  // V5.0.8128 — sweep rows first; DexScreener profiles only after
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
        ErrorLogger.warn("Scanner", "🛟 Emergency scanner fallback: fetching latest Solana token profiles")
        val body = getWithRetry(url, maxRetries = 2) ?: return
        try {
            val profiles = if (body.trim().startsWith("[")) JSONArray(body) else return
            var found = 0
            for (i in 0 until minOf(profiles.length(), 220)) {
                if (found >= 100) break
                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue
                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) }
                val symbol = pair?.baseSymbol?.takeIf { it.isNotBlank() }
                    ?: profile.optString("symbol", "").ifBlank { mint.take(6) }
                if (symbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue
                val name = pair?.baseName?.takeIf { it.isNotBlank() }
                    ?: profile.optString("name", "").ifBlank { symbol }
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val liq = (pair?.liquidity ?: 0.0).let { if (it > 0.0) it else 500.0 }
                val liq = pair?.liquidity?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                val vol = pair?.candle?.volumeH1 ?: 0.0
                // V5.0.7147 — an unmeasured market cap is 0.0 (unknown), not
                // a multiple of liquidity. Every other walker in this file
                // already uses `?: 0.0`; this one alone fabricated a figure,
                // and downstream that figure is indistinguishable from a
                // measurement. Note `liq` itself is floored to 500.0 two lines
                // up, so the old fallback could invent a $5,000 market cap for
                // a token whose liquidity was never read at all.
                val mcap = pair?.candle?.marketCap ?: 0.0
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = pair?.pairCreatedAtMs?.let { (System.currentTimeMillis() - it) / 3_600_000.0 } ?: 24.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair?.pairCreatedAtMs ?: 0L, System.currentTimeMillis())
                val tx = pair?.candle?.let { it.buysH1 + it.sellsH1 } ?: 0

                val token = ScannedToken(
                    mint = mint,
                    symbol = symbol,
                    name = name,
                    source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was DEX_TRENDING)
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana-emergency",
                    priceChangeH1 = 0.0,
                    txCountH1 = tx,
                    score = scoreToken(liq, vol, tx, mcap, 0.0, ageHours).coerceAtLeast(10.0),
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                }
            }
            if (found > 0) {
                ErrorLogger.warn("Scanner", "🛟 Emergency scanner fallback emitted $found candidates")
                onLog("🛟 Emergency scanner fallback emitted $found candidates")
            } else {
                ErrorLogger.warn("Scanner", "🛟 Emergency scanner fallback found 0 candidates")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.warn("Scanner", "Emergency scanner fallback error: ${e.message}")
        }
    }

    private suspend fun scanPumpFunActive() {
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
        ErrorLogger.info("Scanner", "scanPumpFunActive: fetching newest token profiles...")
        val body = getWithRetry(url) ?: return

        try {
            val profiles = if (body.startsWith("[")) JSONArray(body) else return
            val now = System.currentTimeMillis()
            var found = 0
            var checked = 0

            for (i in 0 until minOf(profiles.length(), 250)) {
                if (found >= 120) break

                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue

                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                checked++

                // V5.9.1586 — try getBestPair but don't require it. DexScreener profiles
                // endpoint returns tokens that may not have a dex pair yet (pre-bonding-curve).
                // Null pair = still admit with mcap-based liq estimate so fresh launches aren't dropped.
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) }
                val rawSym = pair?.baseSymbol ?: profile.optString("symbol", "")
                if (rawSym.isBlank()) continue
                val sym = rawSym
                if (sym.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue

                val liq = if (pair != null && pair.liquidity > 0) pair.liquidity
                          else (pair?.fdv ?: 0.0).let { if (it > 0) it * 0.05 else 0.0 }
                val vol = pair?.candle?.volumeH1 ?: 0.0
                val mcap = pair?.candle?.marketCap ?: 0.0
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (pair != null && pair.pairCreatedAtMs > 0) (now - pair.pairCreatedAtMs) / 3_600_000.0 else 0.5
                val ageHours = ScannerLearning.observedAgeHours9465(pair?.pairCreatedAtMs ?: 0L, now)
                val buys = pair?.candle?.buysH1 ?: 0
                val sells = pair?.candle?.sellsH1 ?: 0

                val ageBonus = when {
                    // V5.0.9465 — no observed age means no age-derived ranking contribution.
                    !ageHours.isFinite() || ageHours < 0.0 -> 0.0
                    ageHours < 0.5 -> 35.0
                    ageHours < 1 -> 30.0
                    ageHours < 3 -> 25.0
                    ageHours < 6 -> 20.0
                    ageHours < 12 -> 15.0
                    ageHours < 24 -> 10.0
                    else -> 5.0
                }

                val token = ScannedToken(
                    mint = mint,
                    symbol = sym,
                    name = pair?.baseName ?: sym,
                    source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was RAYDIUM_NEW_POOL)
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + ageBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    val freshIcon = if (ageHours < 1) "🆕" else if (ageHours < 6) "📈" else "📊"
                    onLog("$freshIcon NEW: $sym | ${ScannerLearning.ageDisplay9465(ageHours)} old | liq=\$${liq.toInt()}")
                }
            }
            ErrorLogger.info("Scanner", "scanPumpFunActive: found $found tokens (checked $checked)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanPumpFunActive error: ${e.message}")
        }
    }

    private suspend fun scanPumpFunDirect() {
        val now7530 = System.currentTimeMillis()
        val cooldown7530 = pumpDirectCooldownUntil7530.get()
        if (now7530 < cooldown7530) {
            try { PipelineHealthCollector.labelInc("PUMPFUN_DIRECT_SCANNER_CIRCUIT_SKIP_7530") } catch (_: Throwable) {}
            return
        }
        val halfOpen7530 = cooldown7530 > 0L
        if (halfOpen7530) {
            try { PipelineHealthCollector.labelInc("PUMPFUN_DIRECT_SCANNER_HALF_OPEN_7530") } catch (_: Throwable) {}
        }

        // V5.0.4594 — QUALITY-FIRST INTAKE (operator P0: "quality vs
        // quantity situation"). Reordered so market_cap DESC + reply_count
        // DESC (best-quality candidates) fetch FIRST, and a global 75-token
        // cap short-circuits once the budget is filled — preventing the
        // 166-token intake floods that pushed cycle time to 36s and made
        // exits arrive late. Prior order fetched created_timestamp first
        // and burned the intake budget on freshest-but-lowest-quality
        // spam. Cap chosen per operator directive (75, quality-first).
        val urls = listOf(
            "https://frontend-api-v3.pump.fun/coins?offset=0&limit=50&sort=market_cap&order=DESC&includeNsfw=false",
            "https://frontend-api-v3.pump.fun/coins?offset=0&limit=50&sort=reply_count&order=DESC&includeNsfw=false",
            "https://frontend-api-v3.pump.fun/coins?offset=0&limit=100&sort=last_trade_timestamp&order=DESC&includeNsfw=false",
            "https://frontend-api-v3.pump.fun/coins?offset=0&limit=100&sort=created_timestamp&order=DESC&includeNsfw=false",
            "https://frontend-api-v3.pump.fun/coins?offset=100&limit=100&sort=created_timestamp&order=DESC&includeNsfw=false",
        )

        val activeUrls7530 = if (halfOpen7530) urls.take(1) else urls
        ErrorLogger.info("Scanner", "scanPumpFunDirect: fetching from ${activeUrls7530.size} pump.fun endpoints (quality-first, cap=75, halfOpen=$halfOpen7530)...")
        var totalFound = 0
        var validJsonResponses7530 = 0
        val globalCap = 75  // V5.0.4594 — total tokens emitted per scan pass

        for (url in activeUrls7530) {
            if (totalFound >= globalCap) {
                ErrorLogger.info("Scanner", "scanPumpFunDirect: global cap $globalCap reached; skipping remaining URLs (quality-first)")
                break
            }
            try {
                val body = getWithRetry(url) ?: continue
                val coins: JSONArray = when {
                    body.startsWith("[") -> JSONArray(body)
                    body.startsWith("{") -> {
                        val obj = JSONObject(body)
                        obj.optJSONArray("coins") ?: obj.optJSONArray("data") ?: continue
                    }
                    else -> continue
                }
                validJsonResponses7530++

                val now = System.currentTimeMillis()
                var found = 0

                for (i in 0 until minOf(coins.length(), 100)) {
                    if (found >= 30) break
                    if (totalFound >= globalCap) break  // V5.0.4594 — global cap short-circuit

                    val coin = coins.optJSONObject(i) ?: continue
                    val mint = coin.optString("mint", "")
                        .ifBlank { coin.optString("address", "") }
                        .ifBlank { coin.optString("token_address", "") }

                    if (mint.isBlank() || isSeen(mint)) continue
                    // The pump.fun API can surface non-pump launches; its virtual reserves are not their liquidity.
                    if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) continue

                    val symbol = coin.optString("symbol", "")
                        .ifBlank { coin.optString("ticker", "") }
                    val name = coin.optString("name", "")
                    if (symbol.isBlank()) continue

                    // V5.9.1586 — remove getBestPair() per-coin secondary call from scanPumpFunDirect.
                    // pump.fun coins are pre-bonding-curve / just graduated; they have NO dex pair yet.
                    // The secondary call was timing out the entire 5-URL scan (streak=42+ deprioritized).
                    // Use coin metadata directly: usd_market_cap * 0.05 for liq estimate.
                    // virtual_sol_reserves (lamports) / 1e9 * ~$170 SOL ≈ reasonable liq floor.
                    val mcap = coin.optDouble("usd_market_cap", 0.0)
                    val virtualSolReserves = coin.optDouble("virtual_sol_reserves", 0.0) / 1_000_000_000.0
                    // V5.0.8048 — real SOL in the curve (virtual - 30) at the live SOL price; was virtual x a hard-coded $170.
                    val solUsd8048 = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
                    val liq = if (virtualSolReserves > 0.0 && solUsd8048 > 0.0) (virtualSolReserves - 30.0).coerceAtLeast(0.0) * solUsd8048
                        else if (solUsd8048 > 0.0) com.lifecyclebot.engine.truth.LiquidityTruth8037.capDerived8418(mint, com.lifecyclebot.engine.truth.LiquidityTruth8037.curveRealSolFromCap8048(com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(mcap, solUsd8048)) * solUsd8048) else 0.0  // V5.0.8418 — tagged
                    val vol = 0.0

                    val createdTs = coin.optLong("created_timestamp", 0L)
                    try { com.lifecyclebot.engine.truth.AdmissionBirth8144.notePumpCoinRecord8144(mint, createdTs) } catch (_: Throwable) {}  // V5.0.8144 — the launch's birth
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                    // val ageHours = if (createdTs > 0) {
                    // (now - createdTs) / 3_600_000.0
                    // } else {
                    // 24.0
                    // }
                    // The birth owner already supports the API's documented seconds-or-ms field; ranking uses the same conversion.
                    val ageHours = ScannerLearning.observedAgeHours9465(
                        com.lifecyclebot.engine.truth.AdmissionBirth8144.epochMs8144(createdTs), now)

                    if (ageHours > 48) continue

                    val pumpBonus = when {
                        // V5.0.9465 — no observed age means no age-derived ranking contribution.
                        !ageHours.isFinite() || ageHours < 0.0 -> 0.0
                        ageHours < 0.25 -> 50.0
                        ageHours < 0.5 -> 45.0
                        ageHours < 1 -> 40.0
                        ageHours < 3 -> 30.0
                        ageHours < 6 -> 20.0
                        else -> 10.0
                    }

                    val token = ScannedToken(
                        mint = mint,
                        symbol = symbol,
                        name = name,
                        source = TokenSource.PUMP_FUN_NEW,
                        liquidityUsd = liq,
                        volumeH1 = vol,
                        mcapUsd = mcap,
                        pairCreatedHoursAgo = ageHours,
                        dexId = "pump.fun",
                        priceChangeH1 = 0.0,
                        txCountH1 = 0,
                        score = scoreToken(liq, vol, 0, mcap, 0.0, ageHours) + pumpBonus,
                    )

                    if (passesFilter(token)) {
                        emitWithRugcheck(token)
                        found++
                        totalFound++
                        val freshIcon = when {
                            ageHours < 0.25 -> "🔥"
                            ageHours < 1 -> "🆕"
                            ageHours < 6 -> "📈"
                            else -> "📊"
                        }
                        onLog("$freshIcon PUMP: $symbol | ${ScannerLearning.ageDisplay9465(ageHours, minutes = true)} old | mcap=\$${mcap.toInt()}")
                    }
                }

                ErrorLogger.info("Scanner", "scanPumpFunDirect: found $found from ${url.take(50)}...")
                delay(100)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLogger.warn("Scanner", "scanPumpFunDirect error: ${e.message}")
            }
        }

        if (validJsonResponses7530 > 0) {
            pumpDirectEmptyWirePasses7530.set(0L)
            pumpDirectCooldownUntil7530.set(0L)
            try {
                PipelineHealthCollector.labelInc(
                    if (halfOpen7530) "PUMPFUN_DIRECT_SCANNER_HALF_OPEN_RECOVERED_7530"
                    else "PUMPFUN_DIRECT_SCANNER_WIRE_OK_7530"
                )
            } catch (_: Throwable) {}
        } else {
            val emptyPasses7530 = pumpDirectEmptyWirePasses7530.incrementAndGet()
            if (emptyPasses7530 >= PUMP_DIRECT_EMPTY_PASSES_TO_COOLDOWN_7530) {
                pumpDirectEmptyWirePasses7530.set(0L)
                pumpDirectCooldownUntil7530.set(
                    System.currentTimeMillis() + PUMP_DIRECT_COOLDOWN_MS_7530
                )
                try {
                    PipelineHealthCollector.labelInc("PUMPFUN_DIRECT_SCANNER_CIRCUIT_OPEN_7530")
                    ForensicLogger.lifecycle(
                        "PUMPFUN_DIRECT_SCANNER_CIRCUIT_OPEN_7530",
                        "urls=${activeUrls7530.size} halfOpen=$halfOpen7530 cooldownMs=$PUMP_DIRECT_COOLDOWN_MS_7530 " +
                            "action=bench_frontend_list_only_pumpportal_ws_and_execution_unchanged",
                    )
                } catch (_: Throwable) {}
            }
        }

        if (totalFound > 0) {
            onLog("🚀 Pump.fun direct: $totalFound new tokens found")
        }
    }

    private suspend fun scanPumpFunVolume() {
        val url = "https://api.dexscreener.com/token-boosts/top/v1?chainIds=solana"
        ErrorLogger.info("Scanner", "scanPumpFunVolume: fetching boosted tokens...")
        val body = getWithRetry(url) ?: return

        try {
            val boosted = if (body.startsWith("[")) JSONArray(body) else return
            val now = System.currentTimeMillis()
            var found = 0
            var checked = 0

            for (i in 0 until minOf(boosted.length(), 80)) {
                if (found >= 30) break

                val item = boosted.optJSONObject(i) ?: continue
                val mint = item.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                checked++

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue

                var liq = pair?.liquidity ?: 0.0
                if (liq <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    liq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                if (liq < 1000) continue

                val vol = pair?.candle?.volumeH1 ?: 0.0
                val mcap = pair?.candle?.marketCap ?: 0.0
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (pair != null && pair.pairCreatedAtMs > 0) (now - pair.pairCreatedAtMs) / 3_600_000.0 else 0.5
                val ageHours = ScannerLearning.observedAgeHours9465(pair?.pairCreatedAtMs ?: 0L, now)
                val buys = pair?.candle?.buysH1 ?: 0
                val sells = pair?.candle?.sellsH1 ?: 0
                val boostBonus = 20.0

                val token = ScannedToken(
                    mint = mint,
                    symbol = pair?.baseSymbol ?: item.optString("tokenAddress", mint.take(8)),
                    name = pair?.baseName ?: "",
                    source = TokenSource.DEX_BOOSTED,
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + boostBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    onLog("💎 BOOST: ${pair.baseSymbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liq.toInt()}")
                }
            }

            ErrorLogger.info("Scanner", "scanPumpFunVolume: found $found boosted tokens (checked $checked)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanPumpFunVolume error: ${e.message}")
        }
    }

    private suspend fun scanFreshLaunches() {
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
        ErrorLogger.info("Scanner", "scanFreshLaunches: looking for tokens < 30 mins old...")
        val body = getWithRetry(url) ?: return

        try {
            val profiles = if (body.startsWith("[")) JSONArray(body) else return
            val now = System.currentTimeMillis()
            var found = 0

            for (i in 0 until minOf(profiles.length(), 60)) {
                if (found >= 30) break

                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue

                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue

                // V5.9.1586 — don't drop on null pair; fresh tokens may not have DEX pair yet
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) }
                if (pair != null && pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT")) continue

                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (pair != null && pair.pairCreatedAtMs > 0) (now - pair.pairCreatedAtMs) / 3_600_000.0 else 0.1
                val ageHours = ScannerLearning.observedAgeHours9465(pair?.pairCreatedAtMs ?: 0L, now)
                val ageMinutes = ageHours * 60.0
                if (ageHours > 8) continue

                var liq = pair?.liquidity ?: 0.0
                if (liq <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    liq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                val vol = pair?.candle?.volumeH1 ?: 0.0
                val mcap = pair?.candle?.marketCap ?: 0.0
                val buys = pair?.candle?.buysH1 ?: 0
                val sells = pair?.candle?.sellsH1 ?: 0
                val sym = pair?.baseSymbol ?: profile.optString("tokenAddress", mint.take(8))

                val freshnessBonus = when {
                    // V5.0.9465 — no observed age means no age-derived ranking contribution.
                    !ageMinutes.isFinite() || ageMinutes < 0.0 -> 0.0
                    ageMinutes < 5 -> 40.0
                    ageMinutes < 10 -> 35.0
                    ageMinutes < 15 -> 30.0
                    ageMinutes < 30 -> 25.0
                    ageMinutes < 60 -> 20.0
                    else -> 15.0
                }

                val token = ScannedToken(
                    mint = mint,
                    symbol = sym,
                    name = pair?.baseName ?: sym,
                    source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was RAYDIUM_NEW_POOL)
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + freshnessBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    onLog("🆕 FRESH: $sym | ${ScannerLearning.ageDisplay9465(ageHours, minutes = true)} old | liq=\$${liq.toInt()}")
                }
            }

            ErrorLogger.info("Scanner", "scanFreshLaunches: found $found fresh tokens")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanFreshLaunches error: ${e.message}")
        }
    }

    private val huntRequeuedAt7301 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val EMIT_PARALLELISM_7807 = 4

    /**
     * V5.0.7807 — hand-off from engine.market.ResidentHunterWorker7807. The
     * worker owns sweep + hunt + momentum claims on its own cadence (this was scanMarketSweep7297, cancelled every cycle by
     * the 5 s source / 8 s batch budget). Here only the existing intake path
     * runs: requeue seen-but-unwatched picks, or filter + rugcheck + emit, with
     * at most EMIT_PARALLELISM_7807 rugchecks in flight. No provider call.
     * Field Manual L412.
     */
    suspend fun emitResidentHunt7807(
        snap: com.lifecyclebot.engine.market.MarketSweep7297.Snapshot,
        picks: Map<String, List<com.lifecyclebot.engine.market.MarketSweep7297.Row>>,
    ): Int = coroutineScope {
        huntRequeuedAt7301.entries.removeIf { System.currentTimeMillis() - it.value > 60L * 60 * 1000 }
        // Treasury recirculation is intake (merge-queue re-enqueue), so it stays with the scanner.
        try { TreasuryScannerFeed.recirculate7299() } catch (_: Throwable) {}
        val gate7807 = Semaphore(EMIT_PARALLELISM_7807)
        val emittedCount7807 = java.util.concurrent.atomic.AtomicInteger(0)
        val pending7807 = ArrayList<kotlinx.coroutines.Deferred<Unit>>()
        val queuedThisHunt7807 = HashSet<String>()
        // V5.0.8293 — every lane that picked a mint this hunt; the first lane hands it off once, carrying them all.
        val lanesByMint8293 = com.lifecyclebot.engine.market.HuntDelivery8293.lanesByMint8293(picks.mapValues { (_, rs) -> rs.map { it.mint } })
        for ((lane, rows) in picks) {
            val source = try {
                TokenSource.valueOf(com.lifecyclebot.engine.market.LaneHunter7297.SOURCE_PREFIX + lane)
            } catch (_: Throwable) {
                try { PipelineHealthCollector.labelInc("MARKET_HUNT_7807_NO_TOKEN_SOURCE_$lane") } catch (_: Throwable) {}
                continue
            }
            for (r in rows) {
                // V5.0.8293 — one hand-off per mint per hunt, seen or not (8286: one requeue then a "cooldown" per extra lane).
                if (!queuedThisHunt7807.add(r.mint)) {
                    try { PipelineHealthCollector.labelInc("MARKET_HUNT_7807_MULTI_LANE_CLAIM_$lane") } catch (_: Throwable) {}
                    continue
                }
                // Claimed either way: a mint another source already surfaced
                // still belongs to this lane while it stays in band.
                if (isSeen(r.mint)) {
                    // V5.0.7301 — 7297 dropped a seen pick here, so on 5.0.7300
                    // ~280 hunts produced 3 MARKET_HUNT intakes: most hunted rows
                    // (GMGN smart money, Raydium top volume) had already been
                    // seen by another source and were no longer on the watchlist,
                    // so the claim pointed at a token nobody evaluated. A seen
                    // pick that is not being watched is re-queued with its lane.
                    val watching = try { GlobalTradeRegistry.isWatching(r.mint) } catch (_: Throwable) { true }
                    val now7301 = System.currentTimeMillis()
                    // V5.0.8293 — the cooldown escalates 10/20/40/60 min while the intake keeps bouncing the requeue.
                    if (!watching && com.lifecyclebot.engine.market.HuntDelivery8293.requeueDue8293(r.mint, now7301)) {
                        huntRequeuedAt7301[r.mint] = now7301
                        com.lifecyclebot.engine.market.HuntDelivery8293.noteRequeued8293(r.mint, now7301)
                        try { com.lifecyclebot.engine.market.LaneHunter7297.noteRequeued8169(r.mint, now7301) } catch (_: Throwable) {}  // V5.0.8169
                        try {
                            TokenMergeQueue.enqueue(
                                mint = r.mint,
                                symbol = r.symbol.ifBlank { r.mint.take(6) },
                                scanner = source.name,
                                marketCapUsd = r.mcapUsd,
                                liquidityUsd = r.liquidityUsd,
                                volumeH1 = r.volumeH1Usd,
                                laneAffinity = lanesByMint8293[r.mint] ?: setOf(lane),  // V5.0.8293
                            )
                            PipelineHealthCollector.labelInc("MARKET_HUNT_7301_REQUEUED_$lane")
                        } catch (_: Throwable) {}
                    } else {
                        if (watching) com.lifecyclebot.engine.market.HuntDelivery8293.noteWatched8293(r.mint)
                        try { PipelineHealthCollector.labelInc(if (watching) "MARKET_HUNT_7301_ALREADY_WATCHED_$lane" else "MARKET_HUNT_7301_REQUEUE_COOLDOWN_$lane") } catch (_: Throwable) {}
                    }
                    continue
                }
                // V5.0.7807 — 7803 lets several lanes hunt the same mint; emission
                // is now concurrent, so one emit (one rugcheck) per mint per hunt.
                // The other lanes keep their LaneHunter7297 claims and books.
                // (V5.0.8293: the once-per-hunt check now runs before the seen branch above.)
                val token = ScannedToken(
                    mint = r.mint,
                    symbol = r.symbol.ifBlank { r.mint.take(6) },
                    name = r.name.ifBlank { r.symbol },
                    source = source,
                    liquidityUsd = r.liquidityUsd,
                    volumeH1 = r.volumeH1Usd,
                    mcapUsd = r.mcapUsd,
                    pairCreatedHoursAgo = r.ageHours,
                    dexId = "solana",
                    priceChangeH1 = r.priceChangeH1Pct,
                    txCountH1 = r.txCountH1,
                    score = scoreToken(r.liquidityUsd, r.volumeH1Usd, r.txCountH1, r.mcapUsd, r.priceChangeH1Pct, r.ageHours),
                    priceUsd = r.priceUsd,
                )
                if (passesFilter(token)) {
                    pending7807 += async(Dispatchers.IO) {
                        gate7807.acquire()
                        try { emitWithRugcheck(token) } finally { gate7807.release() }
                        emittedCount7807.incrementAndGet()
                        try { PipelineHealthCollector.labelInc("MARKET_HUNT_7301_EMITTED_$lane") } catch (_: Throwable) {}
                    }
                } else {
                    try { PipelineHealthCollector.labelInc("MARKET_HUNT_7301_FILTER_REJECTED_$lane") } catch (_: Throwable) {}
                }
            }
        }
        pending7807.awaitAll()
        val emitted = emittedCount7807.get()
        ErrorLogger.info("Scanner", "emitResidentHunt7807: rows=${snap.rows.size} picks=${picks.values.sumOf { it.size }} emitted=$emitted")
        emitted
    }

    /**
     * V5.0.7830 — hand-off from engine.market.GroqTokenScout7830. Every row is
     * already a verified SPL mint with a live DexScreener pair (the LLM text
     * itself is never trusted). Here only the ordinary intake runs, exactly as
     * for other sources: seen-but-unwatched mints are re-queued with the
     * LLM_SCOUT scanner tag, new ones go buildScannedToken -> passesFilter ->
     * emitWithRugcheck. No score bonus, no gate bypass. Each handed-in mint is
     * stamped for SignalSourceProof7291.LLM_SCOUT so the source's results are
     * measured. Field Manual L201 / L309.
     */
    suspend fun emitLlmScout7830(rows: List<com.lifecyclebot.engine.market.GroqTokenScout7830.Verified7830>): Int {
        var emitted = 0
        val now = System.currentTimeMillis()
        for (r in rows) {
            if (isSeen(r.mint)) {
                val watching = try { GlobalTradeRegistry.isWatching(r.mint) } catch (_: Throwable) { true }
                if (!watching && now - (huntRequeuedAt7301[r.mint] ?: 0L) >= 10L * 60 * 1000) {
                    huntRequeuedAt7301[r.mint] = now
                    try {
                        TokenMergeQueue.enqueue(
                            mint = r.mint,
                            symbol = r.symbol.ifBlank { r.mint.take(6) },
                            scanner = TokenSource.LLM_SCOUT.name,
                            marketCapUsd = r.pair.candle.marketCap,
                            liquidityUsd = r.pair.liquidity,
                            volumeH1 = r.pair.candle.volumeH1,
                        )
                        PipelineHealthCollector.labelInc("LLM_SCOUT_REQUEUED_7830")
                        stampLlmScout7830(r.mint)
                        emitted++
                    } catch (_: Throwable) {}
                } else {
                    try { PipelineHealthCollector.labelInc(if (watching) "LLM_SCOUT_ALREADY_WATCHED_7830" else "LLM_SCOUT_REQUEUE_COOLDOWN_7830") } catch (_: Throwable) {}
                }
                continue
            }
            val token = buildScannedToken(r.mint, r.pair, TokenSource.LLM_SCOUT)
            if (token == null || !passesFilter(token)) {
                try { PipelineHealthCollector.labelInc("LLM_SCOUT_FILTER_REJECTED_7830") } catch (_: Throwable) {}
                continue
            }
            emitWithRugcheck(token)
            stampLlmScout7830(r.mint)
            emitted++
            try { PipelineHealthCollector.labelInc("LLM_SCOUT_EMITTED_7830") } catch (_: Throwable) {}
            ErrorLogger.info("Scanner", "LLM_SCOUT_7830 emitted ${token.symbol} ${r.mint.take(8)} narrative=${r.narrative.take(60)} src=${r.sourceUrl.take(80)}")
        }
        return emitted
    }

    /**
     * V5.0.7830 — hand-off from engine.market.TelegramCallSweeper7830. [pair] is
     * the DexScreener pair that verified [mint] as a real SPL mint (the channel
     * text itself is never trusted). Only the ordinary intake runs: a
     * hard-rejected mint is refused, a seen-but-unwatched mint is re-queued
     * with the TELEGRAM_CALL tag, a new one goes buildScannedToken ->
     * passesFilter -> emitWithRugcheck. No bonus, no bypass, no special size.
     * Returns the outcome label the sweeper counts. Field Manual L201 / L309.
     */
    suspend fun emitTelegramCall7830(mint: String, pair: com.lifecyclebot.network.PairInfo): String {
        if (ScannerHardRejectStore.isRejected(mint)) return "HARD_REJECTED"
        if (isSeen(mint)) {
            val watching = try { GlobalTradeRegistry.isWatching(mint) } catch (_: Throwable) { true }
            if (watching) return "WATCHED"
            val now = System.currentTimeMillis()
            if (now - (huntRequeuedAt7301[mint] ?: 0L) < 10L * 60 * 1000) return "REQUEUE_COOLDOWN"
            huntRequeuedAt7301[mint] = now
            return try {
                TokenMergeQueue.enqueue(
                    mint = mint,
                    symbol = pair.baseSymbol.ifBlank { mint.take(6) },
                    scanner = TokenSource.TELEGRAM_CALL.name,
                    marketCapUsd = pair.candle.marketCap,
                    liquidityUsd = pair.liquidity,
                    volumeH1 = pair.candle.volumeH1,
                )
                "REQUEUED"
            } catch (_: Throwable) { "ERROR" }
        }
        val token = buildScannedToken(mint, pair, TokenSource.TELEGRAM_CALL) ?: return "NO_TOKEN"
        if (!passesFilter(token)) return "FILTER_REJECTED"
        emitWithRugcheck(token)
        return "EMITTED"
    }

    private fun stampLlmScout7830(mint: String) {
        try {
            com.lifecyclebot.engine.truth.SignalSourceProof7291.stampIfUnclaimed7830(
                com.lifecyclebot.engine.truth.SignalSourceProof7291.Source.LLM_SCOUT, mint,
            )
        } catch (_: Throwable) {}
    }

    private suspend fun scanDexTrending() {
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
        ErrorLogger.info("Scanner", "scanDexTrending: fetching from DexScreener...")
        val body = getWithRetry(url) ?: run {
            ErrorLogger.warn("Scanner", "scanDexTrending: no response from API")
            return
        }

        try {
            if (!body.trim().startsWith("[")) {
                ErrorLogger.warn("Scanner", "scanDexTrending: invalid response format")
                return
            }

            val arr = JSONArray(body)
            ErrorLogger.info("Scanner", "scanDexTrending: got ${arr.length()} token profiles")
            var processed = 0
            var passed = 0

            for (i in 0 until minOf(arr.length(), 80)) {
                val item = arr.optJSONObject(i) ?: continue
                val mint = item.optString("tokenAddress", "").trim()
                if (mint.isBlank() || mint.length < 32 || mint.startsWith("0x") || isSeen(mint)) continue
                processed++

                // V5.9.1586 — pair may be null for brand-new profiles not yet on DEX.
                // Don't drop them — emit with available metadata so V3/FDG can evaluate.
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) }
                if (pair != null && pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT")) continue
                if (pair == null) {
                    // No pair yet — emit a minimal token so it gets into watchlist discovery
                    val symbol = item.optString("tokenAddress", mint.take(8))
                    val token = ScannedToken(
                        mint = mint, symbol = symbol, name = symbol,
                        source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was DEX_TRENDING)
                        liquidityUsd = 0.0, volumeH1 = 0.0, mcapUsd = 0.0,
                        // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                        // pairCreatedHoursAgo = 0.5, dexId = "solana",
                        pairCreatedHoursAgo = Double.NaN, dexId = "solana",
                        priceChangeH1 = 0.0, txCountH1 = 0,
                        score = 20.0, // minimal signal; V3 will score properly
                    )
                    if (passesFilter(token)) { emitWithRugcheck(token); passed++ }
                    continue
                }

                var fallbackLiq = 0.0
                if (pair.liquidity <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    fallbackLiq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                val token = buildScannedToken(mint, pair, TokenSource.DEX_PROFILES, fallbackLiq) ?: continue  // V5.0.8633 — was DEX_TRENDING
                if (passesFilter(token)) {
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis())
                    emitWithRugcheck(token)
                    passed++
                    onLog("📈 Trending: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${token.liquidityUsd.toInt()}")
                }
            }

            ErrorLogger.info("Scanner", "scanDexTrending: processed=$processed passed=$passed")
        } catch (e: OutOfMemoryError) {
            ErrorLogger.error("Scanner", "OOM in scanDexTrending", Exception(e.message))
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanDexTrending error: ${e.message}")
        }
    }

    private suspend fun scanDexGainers() {
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"
        ErrorLogger.info("Scanner", "scanDexGainers: fetching newest token profiles...")
        val body = getWithRetry(url) ?: run {
            ErrorLogger.warn("Scanner", "scanDexGainers: no response from API")
            return
        }

        try {
            val profiles = if (body.startsWith("[")) JSONArray(body) else return
            if (profiles.length() == 0) {
                ErrorLogger.warn("Scanner", "scanDexGainers: no profiles in response")
                return
            }

            ErrorLogger.info("Scanner", "scanDexGainers: got ${profiles.length()} token profiles")
            val now = System.currentTimeMillis()
            var found = 0
            var checked = 0

            for (i in 0 until minOf(profiles.length(), 60)) {
                if (found >= 30) break

                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue

                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                checked++

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) }
                if (pair != null && pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue

                var liq = pair?.liquidity ?: 0.0
                if (liq <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    liq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                val vol = pair?.candle?.volumeH1 ?: 0.0
                val mcap = pair?.candle?.marketCap ?: 0.0
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (pair != null && pair.pairCreatedAtMs > 0) (now - pair.pairCreatedAtMs) / 3_600_000.0 else 0.5
                val ageHours = ScannerLearning.observedAgeHours9465(pair?.pairCreatedAtMs ?: 0L, now)
                val buys = pair?.candle?.buysH1 ?: 0
                val sells = pair?.candle?.sellsH1 ?: 0
                val sym = pair?.baseSymbol ?: profile.optString("tokenAddress", mint.take(8))

                val ageBonus = when {
                    // V5.0.9465 — no observed age means no age-derived ranking contribution.
                    !ageHours.isFinite() || ageHours < 0.0 -> 0.0
                    ageHours < 1 -> 30.0
                    ageHours < 6 -> 25.0
                    ageHours < 12 -> 20.0
                    ageHours < 24 -> 15.0
                    ageHours < 48 -> 10.0
                    else -> 5.0
                }

                val token = ScannedToken(
                    mint = mint,
                    symbol = sym,
                    name = pair?.baseName ?: sym,
                    // V5.0.8633 — superseded the label-by-age (PUMP_FUN_NEW < 6 h, PUMP_FUN_GRADUATE < 24 h, else
                    // RAYDIUM_NEW_POOL): this is the token-profiles/latest feed whatever the pair's age or venue.
                    source = TokenSource.DEX_PROFILES,
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + ageBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    val src = when {
                        ageHours < 1 -> "🚀 FRESH"
                        ageHours < 6 -> "🆕 NEW"
                        ageHours < 24 -> "📈 YOUNG"
                        else -> "📊 TOKEN"
                    }
                    onLog("$src: $sym | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liq.toInt()}")
                }
            }

            if (found > 0) {
                ErrorLogger.info("Scanner", "scanDexGainers: found $found tokens (checked $checked)")
            } else {
                ErrorLogger.info("Scanner", "scanDexGainers: no tokens passed filters (checked $checked)")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanDexGainers error: ${e.message}")
        }
    }

    private suspend fun scanDexBoosted() {
        scanDexBoostedFrom8179("https://api.dexscreener.com/token-boosts/top/v1?chainIds=solana", 30)
        // V5.0.8179 — the LATEST boosts too (token-profiles/latest is read by scanPumpFunActive; boosts/latest was not).
        // Same shared 30 s feed cache and dexscreener_discovery circuit; other chains are dropped below.
        scanDexBoostedFrom8179("https://api.dexscreener.com/token-boosts/latest/v1", 20)
    }

    private suspend fun scanDexBoostedFrom8179(url: String, maxItems: Int) {
        val body = getWithRetry(url) ?: return

        try {
            if (!body.trim().startsWith("[")) {
                ErrorLogger.warn("Scanner", "scanDexBoosted: invalid response format")
                return
            }

            val arr = JSONArray(body)
            for (i in 0 until minOf(arr.length(), maxItems)) {
                val item = arr.optJSONObject(i) ?: continue
                val mint = item.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                if (item.optString("chainId", "solana") != "solana") continue   // V5.0.8179 — boosts/latest spans every chain

                // scanDexBoosted: boosted tokens must have a live dex pair for price/liq data
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT")) continue

                var fallbackLiq = 0.0
                if (pair.liquidity <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    fallbackLiq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis())
                val token = buildScannedToken(mint, pair, TokenSource.DEX_BOOSTED, fallbackLiq) ?: continue
                // V5.0.8292 — a paid boost earns its +15 only while DEX_BOOSTED's forward record is not proven losing.
                val boostBonus8292 = if (ScannerSourceQuality8292.provenLosing8292(ScannerSourceQuality8292.record8292(TokenSource.DEX_BOOSTED.name))) 0.0 else 15.0
                val boostedToken = token.copy(score = (token.score + boostBonus8292).coerceAtMost(100.0))

                if (passesFilter(boostedToken)) {
                    emit(boostedToken)
                    onLog("💎 Boosted: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${token.liquidityUsd.toInt()}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanDexBoosted error: ${e.message}")
        }
    }

    private suspend fun scanPumpGraduates() {
        val url = "https://api.dexscreener.com/token-boosts/top/v1?chainIds=solana"
        ErrorLogger.info("Scanner", "scanPumpGraduates: fetching boosted tokens for graduates...")
        val body = getWithRetry(url) ?: return

        try {
            val boosted = if (body.startsWith("[")) JSONArray(body) else return
            val now = System.currentTimeMillis()
            var found = 0
            var checked = 0

            for (i in 0 until minOf(boosted.length(), 80)) {
                if (found >= 30) break

                val item = boosted.optJSONObject(i) ?: continue
                val mint = item.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                checked++

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY")) continue

                var liq = pair.liquidity
                if (liq <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    liq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                if (liq < 1500) continue

                val vol = pair.candle.volumeH1
                val mcap = pair.candle.marketCap
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (now - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, now)
                val buys = pair.candle.buysH1
                val sells = pair.candle.sellsH1

                val graduateBonus = when {
                    // V5.0.9465 — no observed age means no age-derived ranking contribution.
                    !ageHours.isFinite() || ageHours < 0.0 -> 0.0
                    ageHours < 1 -> 30.0
                    ageHours < 6 -> 25.0
                    ageHours < 12 -> 20.0
                    ageHours < 24 -> 15.0
                    else -> 10.0
                }

                val token = ScannedToken(
                    mint = mint,
                    symbol = pair.baseSymbol,
                    name = pair.baseName,
                    source = TokenSource.DEX_BOOSTED,  // V5.0.8633 — token-boosts/top (was PUMP_FUN_GRADUATE)
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + graduateBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    val label = when {
                        ageHours < 1 -> "🎓 JUST GRAD"
                        ageHours < 6 -> "🎓 GRADUATE"
                        else -> "📊 PROMOTED"
                    }
                    onLog("$label: ${pair.baseSymbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liq.toInt()}")
                }
            }

            if (found > 0) {
                ErrorLogger.info("Scanner", "scanPumpGraduates: found $found tokens (checked $checked)")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanPumpGraduates error: ${e.message}")
        }
    }

    private suspend fun scanBirdeyeTrending() {
        val c = cfg()
        if (c.birdeyeApiKey.isBlank()) return
        // V5.0.6257 — skip when birdeye has been circuit-broken by auth/rate failures.
        if (com.lifecyclebot.engine.ApiHealthMonitor.isCircuitBroken("birdeye")) return

        val url = "https://public-api.birdeye.so/defi/token_trending?sort_by=rank&sort_type=asc&offset=0&limit=50"
        com.lifecyclebot.engine.BirdeyeBudgetGate.recordCalls(1)
        val body = getWithRetry(url, apiKey = c.birdeyeApiKey) ?: return

        try {
            val items = JSONObject(body).optJSONObject("data")?.optJSONArray("items") ?: return
            for (i in 0 until minOf(items.length(), 50)) {
                val item = items.optJSONObject(i) ?: continue
                val mint = item.optString("address", "")
                if (mint.isBlank() || isSeen(mint)) continue

                // scanBirdeyeTrending: trending tokens need a live dex pair
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT")) continue

                var fallbackLiq = 0.0
                if (pair.liquidity <= 0) {
                    val overview = getBirdeyeOverviewIfRefreshDue4350(mint, score = 70.0)
                    fallbackLiq = overview?.liquidity ?: 0.0
                    // V5.0.8292 — no mcap x 10% liquidity estimate (superseded by V5.0.8292): an unmeasured pool depth stays 0 (unknown), never fabricated.
                }

                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis())
                val token = buildScannedToken(mint, pair, TokenSource.BIRDEYE_TRENDING, fallbackLiq) ?: continue
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    onLog("🦅 Birdeye: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${token.liquidityUsd.toInt()}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanBirdeye error: ${e.message}")
        }
    }

    private suspend fun scanTopVolumeTokens() {
        val url = "https://api.dexscreener.com/token-profiles/latest/v1?chainId=solana"

        try {
            val body = getWithRetry(url) ?: return
            val profiles = if (body.startsWith("[")) JSONArray(body) else return

            ErrorLogger.info("Scanner", "scanTopVolume: got ${profiles.length()} token profiles")
            val now = System.currentTimeMillis()
            var found = 0
            var checked = 0

            for (i in 0 until minOf(profiles.length(), 220)) {
                if (found >= 100) break

                val profile = profiles.optJSONObject(i) ?: continue
                if (profile.optString("chainId", "") != "solana") continue

                val mint = profile.optString("tokenAddress", "")
                if (mint.isBlank() || mint.startsWith("0x") || isSeen(mint)) continue
                checked++

                val pair = withContext(Dispatchers.IO) { dex.getBestPair(mint) } ?: continue
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "RAY", "JUP")) continue

                val liq = pair.liquidity
                if (liq < 500) continue

                val vol = pair.candle.volumeH1
                val mcap = pair.candle.marketCap
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (now - pair.pairCreatedAtMs) / 3_600_000.0
                val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, now)
                val buys = pair.candle.buysH1
                val sells = pair.candle.sellsH1

                val volBonus = when {
                    vol > 50000 -> 25.0
                    vol > 20000 -> 20.0
                    vol > 10000 -> 15.0
                    vol > 5000 -> 10.0
                    else -> 5.0
                }

                val token = ScannedToken(
                    mint = mint,
                    symbol = pair.baseSymbol,
                    name = pair.baseName,
                    source = TokenSource.DEX_PROFILES,  // V5.0.8633 — token-profiles/latest (was DEX_TRENDING)
                    liquidityUsd = liq,
                    volumeH1 = vol,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = "solana",
                    priceChangeH1 = 0.0,
                    txCountH1 = buys + sells,
                    score = scoreToken(liq, vol, buys + sells, mcap, 0.0, ageHours) + volBonus,
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    onLog("📊 ACTIVE: ${pair.baseSymbol} | vol=\$${vol.toInt()} | liq=\$${liq.toInt()}")
                }
            }

            if (found > 0) {
                ErrorLogger.info("Scanner", "scanTopVolume: found $found tokens (checked $checked)")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.error("Scanner", "scanTopVolume error: ${e.message}")
        }
    }

    private suspend fun scanCoinGeckoTrending() {
        // GeckoTerminal trending Solana pools — completely free, no API key required
        try {
            val url = "https://api.geckoterminal.com/api/v2/networks/solana/trending_pools?page=1"
            val body = getGecko(url) ?: run {
                ErrorLogger.debug("Scanner", "scanCoinGeckoTrending: no response")
                return
            }
            val pools = JSONObject(body).optJSONArray("data") ?: return
            var found = 0
            for (i in 0 until minOf(pools.length(), 50)) {
                if (found >= 30) break
                val pool = pools.optJSONObject(i) ?: continue
                val attrs = pool.optJSONObject("attributes") ?: continue
                val relationships = pool.optJSONObject("relationships") ?: continue
                val baseTokenId = relationships.optJSONObject("base_token")
                    ?.optJSONObject("data")?.optString("id", "") ?: continue
                // GeckoTerminal token IDs are "solana_<mint>"
                val mint = baseTokenId.removePrefix("solana_")
                if (mint.isBlank() || mint == baseTokenId || isSeen(mint)) continue
                val name = attrs.optString("name", "")
                if (name.substringBefore("/").trim().uppercase() in setOf("SOL", "WSOL", "USDC", "USDT")) continue // Exclude quote assets themselves, not tokens paired with them.

                val liqUsd = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                val volH1 = attrs.optJSONObject("volume_usd")?.optString("h1", "0")?.toDoubleOrNull() ?: 0.0
                val buysH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("buys", 0) ?: 0
                val sellsH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("sells", 0) ?: 0
                val mcap = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
                val createdAt = attrs.optString("pool_created_at", "")
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (createdAt.isNotBlank()) {
                // try {
                // val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                // (System.currentTimeMillis() - ms) / 3_600_000.0
                // } catch (_: Exception) { 24.0 }
                // } else 24.0
                val ageHours = if (createdAt.isNotBlank()) {
                    try {
                        val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                        ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                    } catch (_: Exception) { Double.NaN }
                } else Double.NaN

                val hourChange = attrs.optJSONObject("price_change_percentage")?.optDouble("h1", Double.NaN) ?: Double.NaN
                val token = ScannedToken(
                    mint = mint,
                    symbol = name.substringBefore("/").trim(),
                    name = name,
                    source = TokenSource.COINGECKO_TRENDING,
                    liquidityUsd = liqUsd,
                    volumeH1 = volH1,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = relationships.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty(),
                    poolAddress9278 = attrs.optString("address"),
                    priceUsd = attrs.optDouble("base_token_price_usd", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                    priceChangeH1 = hourChange,
                    txCountH1 = buysH1 + sellsH1,
                    score = scoreToken(liqUsd, volH1, buysH1 + sellsH1, mcap, hourChange, ageHours),
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    ErrorLogger.info("Scanner", "🦎 GeckoTerminal trending: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liqUsd.toInt()}")
                }
            }
            if (found > 0) ErrorLogger.info("Scanner", "scanCoinGeckoTrending: found $found tokens")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanCoinGeckoTrending error: ${e.message}")
        }
    }

    /**
     * V5.0.4097 — COINGECKO SOLANA TOP-MCAP ESTABLISHED FEEDER.
     *
     * Operator P0: lane-eval starvation. The deepScan batch was dominated
     * by pump.fun / raydium-new-pool / dex-boosted sources, all of which
     * surface fresh-launch / sub-microcap memes. BLUECHIP / DIP_HUNTER /
     * QUALITY lanes saw 0–1 lane evals per cycle in the V5.0.4096 op
     * report because no scanner was actually feeding established Solana
     * mid/large-cap assets. This feeder hits CoinGecko's
     * /coins/markets?category=solana-ecosystem (free, no key) and
     * resolves Solana mint addresses via the platform map. Routes the
     * top 100 by mcap into the pipeline so TokenMetricStageRouter's
     * established-token override actually has tokens to work with.
     *
     * Each emitted token is tagged source=COINGECKO_ESTABLISHED so
     * ScannerSourceBrain learns its win rate over time and the AGI
     * feedback loop closes.
     */
    private var establishedCursor9279 = 0

    private suspend fun scanCoinGeckoEstablished() {
        try {
            val tokens = withContext(Dispatchers.IO) { coingeckoEstablished.getEstablished() }
            if (tokens.isEmpty()) {
                ErrorLogger.debug("Scanner", "scanCoinGeckoEstablished: empty (cache or API)")
                return
            }
            var found = 0
            for (offset in 0 until minOf(tokens.size, 60)) {
                if (found >= 30) break
                val t = tokens[establishedCursor9279 % tokens.size]
                establishedCursor9279 = (establishedCursor9279 + 1) % tokens.size
                if (isSeen(t.mint)) continue
                if (t.symbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT", "USDH")) continue
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(t.mint) } ?: continue
                val token = buildScannedToken(t.mint, pair, TokenSource.COINGECKO_ESTABLISHED) ?: continue
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    ErrorLogger.info(
                        "Scanner",
                        "📈 CG-ESTABLISHED: ${token.symbol} | mcapRank=${t.mcapRank} | mcap=\$${(t.marketCapUsd / 1_000_000).toInt()}M | vol24h=\$${(t.volume24hUsd / 1000).toInt()}K"
                    )
                }
            }
            if (found > 0) {
                ErrorLogger.info("Scanner", "scanCoinGeckoEstablished: found $found established Solana tokens")
                onLog("📈 Established: $found top-mcap Solana tokens fed to BLUECHIP/DIP_HUNTER")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanCoinGeckoEstablished error: ${e.message}")
        }
    }

    /**
     * V5.0.4589 — SOLANA BLUE-CHIP WATCHLIST scanner (operator P1).
     *
     * Iterates the hard-coded SolanaBlueChipWatchlist and enriches each
     * mint via DexScreener's getBestPair(). Runs every deep-scan cycle
     * (not gated by rot%4 like scanCoinGeckoEstablished, and no external
     * cache/rate-limit path).
     *
     * These tokens feed the BLUECHIP / DIP_HUNTER / QUALITY lanes so the
     * whole-Solana-network trader actually has established asset flow
     * instead of 100% pump.fun new-mints. Each emission is tagged
     * source=SOLANA_BLUECHIP_WATCHLIST so ScannerSourceBrain learns its
     * WR independently and closes the learning loop.
     *
     * Cost: 20 DexScreener HTTP calls per deep-scan cycle. isSeen()
     * dedup prevents re-emission within the watchlist TTL so most cycles
     * these are all short-circuited (SharedHttpClient cache does not
     * fire external requests when TTL is fresh).
     */
    private var blueChipCursor9278 = 0

    private suspend fun scanSolanaBlueChipWatchlist() {
        try {
            var found = 0
            val coins = SolanaBlueChipWatchlist.WATCHLIST
            for (offset in coins.indices) {
                if (found >= 12) break  // cap emissions per cycle so we don't overload one intake tick
                val bc = coins[blueChipCursor9278]
                blueChipCursor9278 = (blueChipCursor9278 + 1) % coins.size
                if (isSeen(bc.mint)) continue
                val pair = try { withContext(Dispatchers.IO) { dex.getBestPair(bc.mint) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: continue
                if (pair.candle.priceUsd <= 0.0) continue
                val token = buildScannedToken(
                    mint = bc.mint,
                    pair = pair,
                    source = TokenSource.SOLANA_BLUECHIP_WATCHLIST,
                    fallbackLiquidity = if (pair.liquidity > 0.0) 0.0 else getBirdeyeOverviewIfRefreshDue4350(bc.mint, score = 70.0)?.liquidity ?: 0.0,
                ) ?: continue
                // Blue chips override the ScoreToken minimum. If it's on the
                // watchlist and DexScreener has a live pair with positive price,
                // it's admissible for BLUECHIP/DIP_HUNTER/QUALITY routing.
                if (!passesFilter(token)) continue
                emitWithRugcheck(token)
                found++
                ErrorLogger.info(
                    "Scanner",
                    "🏦 BLUECHIP-WATCHLIST: ${token.symbol} (${bc.category.name}) | mcap=\$${(token.mcapUsd / 1_000_000).toInt()}M | liq=\$${(token.liquidityUsd / 1_000).toInt()}K | age=${ScannerLearning.ageDisplay9465(token.pairCreatedHoursAgo)}",
                )
            }
            if (found > 0) {
                onLog("🏦 BlueChip: $found Solana ecosystem assets fed to BLUECHIP/DIP_HUNTER/QUALITY")
                try {
                    PipelineHealthCollector.labelInc("SCAN_SOLANA_BLUECHIP_WATCHLIST_EMIT_${found}_4589")
                    ForensicLogger.lifecycle("SCAN_SOLANA_BLUECHIP_WATCHLIST_4589", "found=$found watchlistSize=${SolanaBlueChipWatchlist.WATCHLIST.size}")
                } catch (_: Throwable) {}
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanSolanaBlueChipWatchlist error: ${e.message}")
        }
    }


    /**
     * V5.9.906 — BIRDEYE v3 MEME LIST (no API key required).
     *
     * Endpoint:
     *   GET https://public-api.birdeye.so/defi/v3/token/meme/list
     *       ?sort_by=progress_percent&sort_type=desc&source=all&offset=0&limit=100
     *   Headers: x-chain: solana
     *
     * The operator verified (V5.9.906 paste) that this endpoint returns full
     * pump.fun-style meme data WITHOUT requiring an x-api-key header. This
     * gives us a free, key-less intake lane that complements the existing
     * (key-gated) scanBirdeyeTrending.
     *
     * Per-token fields used:
     *   address, symbol, name, market_cap, liquidity,
     *   volume_1h_usd, trade_1h_count, price_change_1h_percent,
     *   holder, recent_listing_time, meme_info.progress_percent,
     *   meme_info.graduated, meme_info.creator
     *
     * Skipped if graduated == true (those go via PUMP_FUN_GRADUATE lane).
     *
     * Doctrine: complies with memory #20 (no scanner pool pruning) — this
     * ADDS a source, never removes one. ADDS samples to the 500-token
     * intake. Score-only effects downstream.
     */
    private suspend fun scanBirdeyeMemeList() {
        try {
            val url = "https://public-api.birdeye.so/defi/v3/token/meme/list?" +
                "sort_by=progress_percent&sort_type=desc&source=all&offset=0&limit=100"
            com.lifecyclebot.engine.BirdeyeBudgetGate.recordCalls(1)
            val body = getWithRetry(url, extraHeaders = mapOf("x-chain" to "solana")) ?: run {
                ErrorLogger.debug("Scanner", "scanBirdeyeMemeList: no response")
                return
            }

            val root = JSONObject(body)
            if (!root.optBoolean("success", false)) {
                ErrorLogger.debug("Scanner", "scanBirdeyeMemeList: success=false")
                return
            }
            val items = root.optJSONObject("data")?.optJSONArray("items") ?: return

            var found = 0
            var skippedGraduated = 0
            var skippedSeen = 0
            var skippedFilter = 0

            for (i in 0 until items.length()) {
                if (found >= 50) break  // cap per cycle to avoid swamping the intake
                val item = items.optJSONObject(i) ?: continue

                val mint = item.optString("address", "")
                if (mint.isBlank()) continue
                if (isSeen(mint)) { skippedSeen++; continue }

                val symbol = item.optString("symbol", "").ifBlank { item.optString("name", "") }
                val name = item.optString("name", symbol)

                // Skip graduated memes — they belong to the PUMP_FUN_GRADUATE lane
                // which has its own scoring (post-grad behaviour is different).
                val memeInfo = item.optJSONObject("meme_info")
                if (memeInfo?.optBoolean("graduated", false) == true) {
                    skippedGraduated++
                    continue
                }

                val liqUsd = item.optDouble("liquidity", 0.0).let { if (it.isFinite()) it else 0.0 }
                val mcap = item.optDouble("market_cap", 0.0).let { if (it.isFinite()) it else 0.0 }
                val volH1 = item.optDouble("volume_1h_usd", 0.0).let { if (it.isFinite()) it else 0.0 }
                val priceChH1 = item.optDouble("price_change_1h_percent", 0.0).let { if (it.isFinite()) it else 0.0 }
                val txH1 = item.optInt("trade_1h_count", 0)

                // Age from recent_listing_time (epoch seconds)
                val createdSec = item.optLong("recent_listing_time", 0L)
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (createdSec > 0L) {
                // (System.currentTimeMillis() / 1000.0 - createdSec) / 3600.0
                // } else 24.0
                val ageHours = ScannerLearning.observedAgeSeconds9465(createdSec, System.currentTimeMillis())

                val token = ScannedToken(
                    mint = mint,
                    symbol = symbol,
                    name = name,
                    source = TokenSource.BIRDEYE_MEME_LIST,
                    liquidityUsd = liqUsd,
                    volumeH1 = volH1,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = memeInfo?.optString("source", "pump_dot_fun") ?: "pump_dot_fun",
                    priceChangeH1 = priceChH1,
                    txCountH1 = txH1,
                    score = scoreToken(liqUsd, volH1, txH1, mcap, priceChH1, ageHours),
                )

                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                } else {
                    skippedFilter++
                }
            }

            if (found > 0) {
                ErrorLogger.info(
                    "Scanner",
                    "🐦 scanBirdeyeMemeList: found $found (seen=$skippedSeen, " +
                    "graduated=$skippedGraduated, filter=$skippedFilter, total=${items.length()})"
                )
            } else {
                ErrorLogger.debug(
                    "Scanner",
                    "scanBirdeyeMemeList: 0 new (seen=$skippedSeen, " +
                    "graduated=$skippedGraduated, filter=$skippedFilter, total=${items.length()})"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanBirdeyeMemeList error: ${e.message}")
        }
    }

    /**
     * V5.9.907 — BIRDEYE v2 MARKETS (no API key required).
     *
     * Endpoint:
     *   GET https://public-api.birdeye.so/defi/v2/markets
     *       ?sort_type=desc&sort_by=liquidity&offset=N&limit=50
     *   Headers: x-chain: solana
     *
     * Operator verified (V5.9.907 paste) the endpoint returns full pool
     * data WITHOUT an API key, total=1523 markets available.
     *
     * Critical fields harvested:
     *   • base.address (mint) + base.symbol
     *   • quote.address (SOL/USDC filter)
     *   • liquidity (USD, real pool depth)
     *   • volume24h (USD)
     *   • trade24h + trade24hChangePercent  ← TRADE VELOCITY
     *   • uniqueWallet24h + uniqueWallet24hChangePercent  ← WALLET VELOCITY
     *   • createdAt (ISO timestamp, true pool age)
     *   • source (DEX label: Raydium, Meteora, Orca, Stake Pool, etc)
     *
     * Filtering:
     *   - SKIP if quote is not SOL/WSOL/USDC (we only buy mint-vs-quote pairs)
     *   - SKIP if source == "Stake Pool" (LST pools, not where we trade)
     *   - SKIP if base is in known-stable allowlist (USDC/USDT/USDH/etc)
     *   - SKIP if liquidity < \$5000 (too thin)
     *
     * Pagination: pulls 6 pages (offset 0..250, 50 each) = up to 300 markets/cycle.
     * Cap of 120 emissions per cycle; source-balanced supervisor selection bounds hot work.
     *
     * Velocity is plumbed via the new ScannedToken.tradeVelocity24h /
     * walletVelocity24h fields, then consumed inside emit() as a
     * soft-shape additive score bump. Boundary callback unchanged.
     *
     * Memory #20 compliance: ADDS intake source; does not prune existing
     * pool. Caps per cycle prevent queue overrun.
     */
    private suspend fun scanBirdeyeMarkets() {
        // V5.0.6257 — CIRCUIT BREAKER for dead providers. Report 6256 showed
        // birdeye 0% sr with 237 4xx (auth broken) hammering every cycle
        // (avg cycle 15s+). Skip the call entirely when the host has proven
        // itself dead so the scanner cycle stops paying its timeout cost.
        if (com.lifecyclebot.engine.ApiHealthMonitor.isCircuitBroken("birdeye")) {
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "SCANNER_SOURCE_SKIPPED_CIRCUIT_BROKEN_6257",
                "name=scanBirdeyeMarkets host=birdeye reason=isCircuitBroken"
            ) } catch (_: Throwable) {}
            return
        }
        val SOL = "So11111111111111111111111111111111111111112"
        val USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        val USDT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
        val USDH = "USDH1SM1ojwWUga67PGrgFWUHibbjqMvuMaDkRJTgkX"
        val stableSet = setOf(SOL, USDC, USDT, USDH)
        val acceptedQuotes = setOf(SOL, USDC)

        var totalEmitted = 0
        var pageScanned = 0
        var skippedNonSolQuote = 0
        var skippedLstSource = 0
        var skippedStableBase = 0
        var skippedSeen = 0
        var skippedFilter = 0
        var skippedThin = 0

        try {
            // Six pages × 50 markets = 300 per cycle for broader Solana network coverage.
            for (offset in listOf(0, 50, 100, 150, 200, 250)) {
                if (totalEmitted >= 120) break
                val url = "https://public-api.birdeye.so/defi/v2/markets?" +
                    "sort_type=desc&sort_by=liquidity&offset=$offset&limit=50"
                com.lifecyclebot.engine.BirdeyeBudgetGate.recordCalls(1)
                val body = getWithRetry(url, extraHeaders = mapOf("x-chain" to "solana")) ?: continue

                val root = JSONObject(body)
                if (!root.optBoolean("success", false)) continue
                val items = root.optJSONObject("data")?.optJSONArray("items") ?: continue
                pageScanned += items.length()

                for (i in 0 until items.length()) {
                    if (totalEmitted >= 120) break
                    val item = items.optJSONObject(i) ?: continue

                    val baseObj = item.optJSONObject("base") ?: continue
                    val quoteObj = item.optJSONObject("quote") ?: continue
                    val quoteAddr = quoteObj.optString("address", "")
                    if (quoteAddr !in acceptedQuotes) { skippedNonSolQuote++; continue }

                    val source = item.optString("source", "")
                    if (source.contains("Stake Pool", ignoreCase = true) ||
                        source.contains("Stable", ignoreCase = true)) {
                        skippedLstSource++
                        continue
                    }

                    val mint = baseObj.optString("address", "")
                    if (mint.isBlank() || mint in stableSet) { skippedStableBase++; continue }
                    if (isSeen(mint)) { skippedSeen++; continue }

                    val symbol = baseObj.optString("symbol", "")
                    val name = item.optString("name", symbol)

                    val liqUsd = item.optDouble("liquidity", 0.0).let { if (it.isFinite()) it else 0.0 }
                    if (liqUsd < 5000.0) { skippedThin++; continue }

                    val vol24h = item.optDouble("volume24h", 0.0).let { if (it.isFinite()) it else 0.0 }
                    val tradeVelocity = item.optDouble("trade24hChangePercent", 0.0)
                        .let { if (it.isFinite()) it else 0.0 }
                    val walletVelocity = item.optDouble("uniqueWallet24hChangePercent", 0.0)
                        .let { if (it.isFinite()) it else 0.0 }
                    val uniqueWallets = item.optInt("uniqueWallet24h", 0)
                    val trade24h = item.optInt("trade24h", 0)

                    // True pool age from ISO timestamp
                    val createdAtStr = item.optString("createdAt", "")
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                    // val ageHours = if (createdAtStr.isNotBlank()) {
                    // try {
                    // val ms = java.time.Instant.parse(createdAtStr).toEpochMilli()
                    // ((System.currentTimeMillis() - ms) / 3_600_000.0).coerceAtLeast(0.0)
                    // } catch (_: Exception) { 24.0 }
                    // } else 24.0
                    val ageHours = if (createdAtStr.isNotBlank()) {
                        try {
                            val ms = java.time.Instant.parse(createdAtStr).toEpochMilli()
                            ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                        } catch (_: Exception) { Double.NaN }
                    } else Double.NaN

                    // Estimate volH1 from vol24h (best available; markets endpoint
                    // doesn't expose H1 directly). Conservative /24 split.
                    val volH1Est = vol24h / 24.0

                    val baseScore = scoreToken(liqUsd, volH1Est, trade24h / 24, 0.0, 0.0, ageHours)

                    val token = ScannedToken(
                        mint = mint,
                        symbol = symbol,
                        name = name,
                        source = TokenSource.BIRDEYE_MARKETS,
                        liquidityUsd = liqUsd,
                        volumeH1 = volH1Est,
                        mcapUsd = 0.0,  // markets endpoint doesn't expose mcap directly
                        pairCreatedHoursAgo = ageHours,
                        dexId = source.lowercase().replace(" ", "_"),
                        priceChangeH1 = 0.0,
                        txCountH1 = (trade24h / 24).coerceAtLeast(0),
                        score = baseScore,
                        tradeVelocity24h = tradeVelocity,
                        walletVelocity24h = walletVelocity,
                        uniqueWallet24h = uniqueWallets,
                    )

                    if (passesFilter(token)) {
                        emitWithRugcheck(token)
                        totalEmitted++
                    } else {
                        skippedFilter++
                    }
                }
            }

            if (totalEmitted > 0) {
                ErrorLogger.info(
                    "Scanner",
                    "🌊 scanBirdeyeMarkets: emitted $totalEmitted from $pageScanned markets " +
                    "(non-sol-quote=$skippedNonSolQuote, lst=$skippedLstSource, " +
                    "stable=$skippedStableBase, seen=$skippedSeen, thin=$skippedThin, filter=$skippedFilter)"
                )
            } else {
                ErrorLogger.debug(
                    "Scanner",
                    "scanBirdeyeMarkets: 0 emitted from $pageScanned (non-sol-quote=$skippedNonSolQuote, " +
                    "lst=$skippedLstSource, stable=$skippedStableBase, seen=$skippedSeen, thin=$skippedThin)"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanBirdeyeMarkets error: ${e.message}")
        }
    }

    /**
     * V5.9.908 — BIRDEYE v2 NEW LISTING (no API key required).
     *
     * Endpoint:
     *   GET https://public-api.birdeye.so/defi/v2/tokens/new_listing
     *       ?limit=50&meme_platform_enabled={true|false}
     *   Headers: x-chain: solana
     *
     * Operator verified (V5.9.908 paste) the endpoint returns full listing
     * data with NO API key required:
     *
     * Per-token fields:
     *   address (mint), symbol, name, decimals
     *   source (DEX where liquidity was added: raydium/orca/meteora/etc)
     *   liquidityAddedAt (ISO timestamp — true t=0 age clock)
     *   liquidity (USD at moment of listing)
     *
     * Why this lane is unique:
     *   This is the EARLIEST possible signal — captured at the moment
     *   liquidity is first added to a pool, before any trading history,
     *   before any trend, before any volume accumulation. Every other
     *   intake source sees tokens AFTER they've moved; this one sees
     *   them at t=0.
     *
     * Two-variant strategy:
     *   1) meme_platform_enabled=false → catches Raydium-direct launches
     *      that skip pump.fun entirely (often the more 'serious' launches
     *      that don't need bonding curve gimmicks)
     *   2) meme_platform_enabled=true  → catches pump.fun graduations
     *      and meme-platform listings
     *   Both surface different opportunity classes; we want both.
     *
     * Safety:
     *   - Brand-new pools have HIGHEST rug risk. rugcheck stays in loop
     *     via emitWithRugcheck (existing pattern, no bypass).
     *   - 6h freshness gate prevents stale results contaminating fresh signal
     *   - 5K liquidity floor (same as markets lane) — too thin = ignored
     *   - Cap at 40 emissions total (per cycle) to avoid swamping
     *
     * Doctrine:
     *   - Memory #20: ADDS source, no pruning
     *   - Memory #86: lower BASE score (50 vs 70 typical) because t=0
     *     pools should compete on their own merit downstream, not be
     *     pre-boosted. The earliness is the signal; let FDG + AI rank.
     *   - Memory #87: maximally early signal = maximum training data
     *     for runners. The bot LEARNS by seeing tokens before they move.
     */
    private suspend fun scanBirdeyeNewListing() {
        var totalEmitted = 0
        var totalScanned = 0
        var skippedUnknownAge9465 = 0
        var skippedStale = 0
        var skippedSeen = 0
        var skippedThin = 0
        var skippedFilter = 0

        try {
            for ((_, includeMeme) in listOf("raydium-direct" to false, "meme-platform" to true)) {
                if (totalEmitted >= 40) break

                val url = "https://public-api.birdeye.so/defi/v2/tokens/new_listing?" +
                    "limit=50&meme_platform_enabled=$includeMeme"
                com.lifecyclebot.engine.BirdeyeBudgetGate.recordCalls(1)
                val body = getWithRetry(url, extraHeaders = mapOf("x-chain" to "solana")) ?: continue

                val root = JSONObject(body)
                if (!root.optBoolean("success", false)) continue
                val items = root.optJSONObject("data")?.optJSONArray("items") ?: continue
                totalScanned += items.length()

                for (i in 0 until items.length()) {
                    if (totalEmitted >= 40) break
                    val item = items.optJSONObject(i) ?: continue

                    val mint = item.optString("address", "")
                    if (mint.isBlank()) continue
                    if (isSeen(mint)) { skippedSeen++; continue }

                    val liq = item.optDouble("liquidity", 0.0).let { if (it.isFinite()) it else 0.0 }
                    if (liq < 5000.0) { skippedThin++; continue }

                    // Freshness gate — only emit listings under 6 hours old.
                    // Older entries here are stale (the bot has seen them via
                    // other lanes by now anyway).
                    val addedAtStr = item.optString("liquidityAddedAt", "")
                    val ageHours = if (addedAtStr.isNotBlank()) {
                        try {
                            // The format from operator paste was "2024-09-18T17:59:23"
                            // (no timezone suffix). Treat as UTC.
                            val withZ = if (addedAtStr.endsWith("Z") || addedAtStr.contains("+")) {
                                addedAtStr
                            } else addedAtStr + "Z"
                            val ms = java.time.Instant.parse(withZ).toEpochMilli()
                            // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                            // ((System.currentTimeMillis() - ms) / 3_600_000.0).coerceAtLeast(0.0)
                            // } catch (_: Exception) { 999.0 }
                            // } else 999.0
                            // if (ageHours > 6.0) { skippedStale++; continue }
                            ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                        } catch (_: Exception) { Double.NaN }
                    } else Double.NaN
                    if (!ageHours.isFinite()) { skippedUnknownAge9465++; continue }
                    if (ageHours > 6.0) { skippedStale++; continue }

                    val symbol = item.optString("symbol", "").ifBlank { item.optString("name", "") }
                    val name = item.optString("name", symbol)
                    val source = item.optString("source", "unknown")

                    // BASE score 50 (below typical lane baseline) because
                    // at t=0 we have ZERO trading history — the score should
                    // reflect 'high uncertainty, qualify downstream' not
                    // 'high conviction'. The earliness itself is the signal.
                    // Soft +5 if variant is raydium-direct (the rarer, often
                    // higher-quality launch path).
                    val baseScore = 50.0 + (if (!includeMeme) 5.0 else 0.0)

                    val token = ScannedToken(
                        mint = mint,
                        symbol = symbol,
                        name = name,
                        source = TokenSource.BIRDEYE_NEW_LISTING,
                        liquidityUsd = liq,
                        volumeH1 = 0.0,         // no trading yet, by definition
                        mcapUsd = 0.0,          // not exposed by this endpoint
                        pairCreatedHoursAgo = ageHours,
                        dexId = source.lowercase(),
                        priceChangeH1 = 0.0,    // no price history
                        txCountH1 = 0,          // no trades yet
                        score = baseScore,
                        // velocity fields stay at default 0.0 — they don't
                        // exist at t=0 by definition. The MARKETS lane will
                        // pick the same token up later with real velocity.
                    )

                    if (passesFilter(token)) {
                        emitWithRugcheck(token)
                        totalEmitted++
                    } else {
                        skippedFilter++
                    }
                }
            }

            if (totalEmitted > 0) {
                ErrorLogger.info(
                    "Scanner",
                    "🆕 scanBirdeyeNewListing: emitted $totalEmitted from $totalScanned listings " +
                    "(stale=$skippedStale unknownAge=$skippedUnknownAge9465, seen=$skippedSeen, thin=$skippedThin, filter=$skippedFilter)"
                )
            } else {
                ErrorLogger.debug(
                    "Scanner",
                    "scanBirdeyeNewListing: 0 emitted from $totalScanned (stale=$skippedStale unknownAge=$skippedUnknownAge9465, " +
                    "seen=$skippedSeen, thin=$skippedThin, filter=$skippedFilter)"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanBirdeyeNewListing error: ${e.message}")
        }
    }

    /**
     * V5.9.942 — BIRDEYE NARRATIVE SCAN (searchTokens, requires Starter key).
     *
     * Endpoint:
     *   GET /defi/v3/search?keyword=X&target=token&sort_by=volume_24h_usd&sort_type=desc
     *
     * Activates the previously-INERT NARRATIVE_SCAN TokenSource (defined in
     * the enum + ScalingMode.Tier.scanSources whitelist for GROWTH tier
     * but never fed by any producer). Live-probed 2026-05-19 — returns rich
     * per-token data (mcap, volume24h, liquidity, trade count, unique wallets,
     * 24h % change) with high signal-to-noise.
     *
     * Hot narrative keywords rotated per cycle (one per cycle to keep CU
     * budget tight). Each keyword returns up to 10 results sorted by 24h
     * volume, so even one cycle harvests 10 fresh candidates the trending
     * lanes wouldn't surface.
     *
     * Per memory #128 ('500 minimum a day' doctrine): this is a NEW
     * additive intake source — does not prune or replace any existing
     * lane. Per V5.9.941 Phase 6: source-tag is NARRATIVE_SCAN so the
     * tier-source-match shaper natively routes these to GROWTH tier.
     *
     * Budget: 1 search call per cycle × ~50s cycle = ~72 calls/hr =
     * ~52K calls/month × ~10 CU = ~520K CU/month. Well under 5M Starter.
     *
     * Fail-open: if Birdeye key missing or call fails, NO-OP.
     */
    private suspend fun scanBirdeyeNarratives() {
        try {
            val cfgSnap = cfg()
            val apiKey = cfgSnap.birdeyeApiKey
            if (apiKey.isBlank()) {
                ErrorLogger.debug("Scanner", "scanBirdeyeNarratives: no birdeye key, skipping")
                return
            }

            // Hot narrative keywords. Rotated per scan cycle to spread the
            // search across themes without burning CU.
            val narratives = listOf(
                "AI", "meme", "dog", "cat", "pepe", "moon", "trump",
                "bonk", "wif", "agent", "wojak", "frog", "chad", "boden",
            )
            val keyword = narratives[(scanRotation.toInt() % narratives.size).coerceAtLeast(0)]

            val results = withContext(Dispatchers.IO) {
                try { birdeye.searchTokens(keyword, limit = 15) } catch (_: Throwable) { emptyList() }
            }
            if (results.isEmpty()) {
                ErrorLogger.debug("Scanner", "scanBirdeyeNarratives[$keyword]: 0 results")
                return
            }

            var emitted = 0
            var skippedSeen = 0
            var skippedThin = 0
            var skippedFilter = 0
            var skippedNoPair = 0

            for (r in results) {
                if (r.mint.isBlank()) continue
                if (isSeen(r.mint)) { skippedSeen++; continue }
                // Liquidity sanity gate. Birdeye search returns raw liquidity
                // numbers; reject obvious dust (the AI/AIA result had liq=0.0004
                // for a $11K mcap token — that's a non-tradeable phantom pool).
                if (r.liquidity < 1_000.0 && r.volume24hUsd < 5_000.0) {
                    skippedThin++
                    continue
                }
                // V5.9.944 — ABSOLUTE MCAP FLOOR.
                // Operator pipeline dump showed NARRATIVE_SCAN emitting
                // tokens with mcap=$0.000003 (dust). The OR-style thin
                // gate above lets vol-driven dust through (high churn,
                // zero real mcap). Hard floor at $5K mcap kills the
                // phantom-pool junk regardless of how much wash-volume
                // is sloshing through it.
                if (r.marketCapUsd > 0 && r.marketCapUsd < 5_000.0) {
                    skippedThin++
                    continue
                }

                // Hit DexScreener for the canonical pair (rich pool info, volume H1, etc).
                val pair = withContext(Dispatchers.IO) { dex.getBestPair(r.mint) }
                if (pair == null) { skippedNoPair++; continue }
                if (pair.baseSymbol.uppercase() in listOf("SOL", "WSOL", "USDC", "USDT")) continue

                // Fallback liquidity if DexScreener has none — use Birdeye's mcap × 10% heuristic.
                var fallbackLiq = 0.0
                if (pair.liquidity <= 0) {
                    fallbackLiq = if (r.liquidity > 0) r.liquidity
                                  else 0.0  // V5.0.8292 — no mcap x 10% liquidity estimate (fabricated depth)
                }

                val token = buildScannedToken(r.mint, pair, TokenSource.NARRATIVE_SCAN, fallbackLiq) ?: continue
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    emitted++
                } else {
                    skippedFilter++
                }
            }

            if (emitted > 0) {
                ErrorLogger.info(
                    "Scanner",
                    "🎯 scanBirdeyeNarratives[$keyword]: emitted $emitted from ${results.size} " +
                    "(seen=$skippedSeen, thin=$skippedThin, noPair=$skippedNoPair, filter=$skippedFilter)"
                )
            } else {
                ErrorLogger.debug(
                    "Scanner",
                    "scanBirdeyeNarratives[$keyword]: 0 emitted from ${results.size} " +
                    "(seen=$skippedSeen, thin=$skippedThin, noPair=$skippedNoPair, filter=$skippedFilter)"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanBirdeyeNarratives error: ${e.message}")
        }
    }

    /**
     * V5.0.8128 — scanRaydiumNewPools was GeckoTerminal new_pools under a Raydium name, so a GeckoTerminal 429
     * killed this source too. Raydium api-v3 (sr=100%) lists the pools itself: SOL/USDC-paired, opened in the
     * last 48 h, newest first. True when Raydium served pools; GeckoTerminal remains an independent discovery source.
     */
    private suspend fun scanRaydiumApiNewPools8128(): Boolean {
        try {
            val pools = withContext(Dispatchers.IO) { com.lifecyclebot.network.RaydiumMintPools8128.fetchNewPools8128() }
            if (pools.isEmpty()) return false
            val nowSec = System.currentTimeMillis() / 1000L
            var found = 0
            for (p in pools) {
                if (found >= 30) break
                if (isSeen(p.mint)) continue
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = (nowSec - p.openTimeSec) / 3_600.0
                val ageHours = ScannerLearning.observedAgeSeconds9465(p.openTimeSec, nowSec * 1000L)
                val token = ScannedToken(
                    mint = p.mint,
                    symbol = p.symbol.ifBlank { p.mint.take(6) },
                    name = p.name.ifBlank { p.symbol.ifBlank { p.mint.take(6) } },
                    source = TokenSource.RAYDIUM_NEW_POOL,
                    liquidityUsd = p.tvlUsd,
                    volumeH1 = 0.0,      // Raydium reports a day's volume only; an hour is not derived from it
                    mcapUsd = 0.0,       // unknown here (0 = unmeasured)
                    pairCreatedHoursAgo = ageHours,
                    dexId = "raydium",
                    priceChangeH1 = 0.0,
                    txCountH1 = 0,
                    score = scoreToken(p.tvlUsd, 0.0, 0, 0.0, 0.0, ageHours),
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                }
            }
            ErrorLogger.info("Scanner", "scanRaydiumNewPools (Raydium api-v3 8128): ${pools.size} new pools, emitted $found")
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanRaydiumApiNewPools8128 error: ${e.message}")
            return false
        }
    }

    private suspend fun scanRaydiumNewPools() {
        scanRaydiumApiNewPools8128()  // V5.0.8163 — independent venues complement each other; seen Raydium pools cannot starve new-pool discovery.
        // GeckoTerminal NEW Solana pools — free, no API key, catches launches before they trend
        try {
            val url = "https://api.geckoterminal.com/api/v2/networks/solana/new_pools?page=1"
            val body = getGecko(url) ?: return
            val pools = JSONObject(body).optJSONArray("data") ?: return
            var found = 0
            for (i in 0 until minOf(pools.length(), 60)) {
                if (found >= 30) break
                val pool = pools.optJSONObject(i) ?: continue
                val attrs = pool.optJSONObject("attributes") ?: continue
                val relationships = pool.optJSONObject("relationships") ?: continue
                val baseTokenId = relationships.optJSONObject("base_token")
                    ?.optJSONObject("data")?.optString("id", "") ?: continue
                val mint = baseTokenId.removePrefix("solana_")
                if (mint.isBlank() || mint == baseTokenId || isSeen(mint)) continue
                val name = attrs.optString("name", "")
                if (name.substringBefore("/").trim().uppercase() in setOf("SOL", "WSOL", "USDC", "USDT")) continue // Exclude quote assets themselves, not tokens paired with them.

                val liqUsd = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                val volH1 = attrs.optJSONObject("volume_usd")?.optString("h1", "0")?.toDoubleOrNull() ?: 0.0
                val buysH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("buys", 0) ?: 0
                val sellsH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("sells", 0) ?: 0
                val mcap = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
                val createdAt = attrs.optString("pool_created_at", "")
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (createdAt.isNotBlank()) {
                // try {
                // val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                // (System.currentTimeMillis() - ms) / 3_600_000.0
                // } catch (_: Exception) { 1.0 }
                // } else 1.0
                val ageHours = if (createdAt.isNotBlank()) {
                    try {
                        val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                        ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                    } catch (_: Exception) { Double.NaN }
                } else Double.NaN

                val hourChange = attrs.optJSONObject("price_change_percentage")?.optDouble("h1", Double.NaN) ?: Double.NaN
                val token = ScannedToken(
                    mint = mint,
                    symbol = name.substringBefore("/").trim(),
                    name = name,
                    source = TokenSource.RAYDIUM_NEW_POOL,
                    liquidityUsd = liqUsd,
                    volumeH1 = volH1,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = relationships.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty(),
                    poolAddress9278 = attrs.optString("address"),
                    priceUsd = attrs.optDouble("base_token_price_usd", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                    priceChangeH1 = hourChange,
                    txCountH1 = buysH1 + sellsH1,
                    score = scoreToken(liqUsd, volH1, buysH1 + sellsH1, mcap, hourChange, ageHours),
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    ErrorLogger.info("Scanner", "🦎 GeckoTerminal new: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours, minutes = true)} | liq=\$${liqUsd.toInt()}")
                }
            }
            if (found > 0) ErrorLogger.info("Scanner", "scanRaydiumNewPools (GeckoTerminal): found $found tokens")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanRaydiumNewPools error: ${e.message}")
        }
    }

    // V5.9.373 — NEW SCANNER SOURCES (expand watchlist toward ~500 idle tokens).
    // Previous 11 sources all used DexScreener / Pump.fun / GeckoTerminal new_pools,
    // causing heavy deduplication (62 enqueued → 9 watchlisted). The three scanners
    // below target genuinely distinct universes:
    //   1) GeckoTerminal trending_pools — engagement-sorted, not creation-sorted
    //   2) GeckoTerminal top pools (pages 1-3) — volume-leaders, deep paginated
    //   3) GeckoTerminal Meteora DEX-filtered pools — different DEX token set
    private suspend fun scanGeckoTrendingPools() {
        try {
            val url = "https://api.geckoterminal.com/api/v2/networks/solana/trending_pools?page=1"
            val body = getGecko(url) ?: return
            val pools = JSONObject(body).optJSONArray("data") ?: return
            var found = 0
            for (i in 0 until minOf(pools.length(), 40)) {
                if (found >= 30) break
                val pool = pools.optJSONObject(i) ?: continue
                val attrs = pool.optJSONObject("attributes") ?: continue
                val relationships = pool.optJSONObject("relationships") ?: continue
                val baseTokenId = relationships.optJSONObject("base_token")
                    ?.optJSONObject("data")?.optString("id", "") ?: continue
                val mint = baseTokenId.removePrefix("solana_")
                if (mint.isBlank() || mint == baseTokenId || isSeen(mint)) continue
                val name = attrs.optString("name", "")
                if (name.substringBefore("/").trim().uppercase() in setOf("SOL", "WSOL", "USDC", "USDT")) continue // Exclude quote assets themselves, not tokens paired with them.

                val liqUsd = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                val volH1 = attrs.optJSONObject("volume_usd")?.optString("h1", "0")?.toDoubleOrNull() ?: 0.0
                val buysH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("buys", 0) ?: 0
                val sellsH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("sells", 0) ?: 0
                val mcap = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
                val createdAt = attrs.optString("pool_created_at", "")
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (createdAt.isNotBlank()) {
                // try {
                // val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                // (System.currentTimeMillis() - ms) / 3_600_000.0
                // } catch (_: Exception) { 24.0 }
                // } else 24.0
                val ageHours = if (createdAt.isNotBlank()) {
                    try {
                        val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                        ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                    } catch (_: Exception) { Double.NaN }
                } else Double.NaN

                val trendingBonus = 15.0
                val hourChange = attrs.optJSONObject("price_change_percentage")?.optDouble("h1", Double.NaN) ?: Double.NaN
                val token = ScannedToken(
                    mint = mint,
                    symbol = name.substringBefore("/").trim(),
                    name = name,
                    source = TokenSource.COINGECKO_TRENDING,  // V5.0.8633 — the same trending_pools endpoint scanCoinGeckoTrending reads (was DEX_TRENDING)
                    liquidityUsd = liqUsd,
                    volumeH1 = volH1,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = relationships.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty(),
                    poolAddress9278 = attrs.optString("address"),
                    priceUsd = attrs.optDouble("base_token_price_usd", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                    priceChangeH1 = hourChange,
                    txCountH1 = buysH1 + sellsH1,
                    score = scoreToken(liqUsd, volH1, buysH1 + sellsH1, mcap, hourChange, ageHours) + trendingBonus,
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    onLog("🔥 GeckoTrend: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liqUsd.toInt()}")
                }
            }
            if (found > 0) ErrorLogger.info("Scanner", "scanGeckoTrendingPools: found $found tokens")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanGeckoTrendingPools error: ${e.message}")
        }
    }

    private suspend fun scanGeckoTopPoolsByVolume() {
        // Paginate top pools by volume — brings in mid-cap/high-volume tokens
        // that aren't fresh enough to appear in new_pools but are highly active.
        var totalFound = 0
        for (page in 1..3) {
            try {
                val url = "https://api.geckoterminal.com/api/v2/networks/solana/pools?page=$page"
                val body = getGecko(url) ?: continue
                val pools = JSONObject(body).optJSONArray("data") ?: continue
                var found = 0
                for (i in 0 until minOf(pools.length(), 30)) {
                    if (found >= 20) break
                    val pool = pools.optJSONObject(i) ?: continue
                    val attrs = pool.optJSONObject("attributes") ?: continue
                    val relationships = pool.optJSONObject("relationships") ?: continue
                    val baseTokenId = relationships.optJSONObject("base_token")
                        ?.optJSONObject("data")?.optString("id", "") ?: continue
                    val mint = baseTokenId.removePrefix("solana_")
                    if (mint.isBlank() || mint == baseTokenId || isSeen(mint)) continue
                    val name = attrs.optString("name", "")
                    if (name.substringBefore("/").trim().uppercase() in setOf("SOL", "WSOL", "USDC", "USDT")) continue // Exclude quote assets themselves, not tokens paired with them.

                    val liqUsd = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                    val volH1 = attrs.optJSONObject("volume_usd")?.optString("h1", "0")?.toDoubleOrNull() ?: 0.0
                    val buysH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("buys", 0) ?: 0
                    val sellsH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("sells", 0) ?: 0
                    val mcap = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
                    val createdAt = attrs.optString("pool_created_at", "")
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                    // val ageHours = if (createdAt.isNotBlank()) {
                    // try {
                    // val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                    // (System.currentTimeMillis() - ms) / 3_600_000.0
                    // } catch (_: Exception) { 24.0 }
                    // } else 24.0
                    val ageHours = if (createdAt.isNotBlank()) {
                        try {
                            val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                            ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                        } catch (_: Exception) { Double.NaN }
                    } else Double.NaN

                    val hourChange = attrs.optJSONObject("price_change_percentage")?.optDouble("h1", Double.NaN) ?: Double.NaN
                    val token = ScannedToken(
                        mint = mint,
                        symbol = name.substringBefore("/").trim(),
                        name = name,
                        source = TokenSource.DEX_TRENDING,
                        liquidityUsd = liqUsd,
                        volumeH1 = volH1,
                        mcapUsd = mcap,
                        pairCreatedHoursAgo = ageHours,
                        dexId = relationships.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty(),
                        poolAddress9278 = attrs.optString("address"),
                        priceUsd = attrs.optDouble("base_token_price_usd", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                        priceChangeH1 = hourChange,
                        txCountH1 = buysH1 + sellsH1,
                        score = scoreToken(liqUsd, volH1, buysH1 + sellsH1, mcap, hourChange, ageHours),
                    )
                    if (passesFilter(token)) {
                        emitWithRugcheck(token)
                        found++
                        totalFound++
                    }
                }
                if (found > 0) ErrorLogger.info("Scanner", "scanGeckoTopPoolsByVolume p$page: found $found tokens")
                delay(150)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLogger.debug("Scanner", "scanGeckoTopPoolsByVolume p$page error: ${e.message}")
            }
        }
        if (totalFound > 0) onLog("📊 GeckoTop: $totalFound tokens across 3 pages")
    }

    /** Coins the last [scanMeteoraPools8703] pass emitted; the GeckoTerminal page is asked only while this is 0. */
    @Volatile private var meteoraDirectFound8703 = 0
    private var meteoraFeedCursor9279 = 0

    /** V5.0.8703 — Meteora DAMM v2 / DLMM pools from Meteora's own API (see MeteoraPools8703). Same intake as every scanner source. */
    private suspend fun scanMeteoraPools8703() {
        var found = 0
        val now = System.currentTimeMillis()
        val feeds = com.lifecyclebot.network.MeteoraPools8703.REQUESTS_8703
        for (index in feeds.indices) {
            val (feed, url) = feeds[meteoraFeedCursor9279]
            meteoraFeedCursor9279 = (meteoraFeedCursor9279 + 1) % feeds.size
            try {
                val body = get(url)
                if (body.isNullOrBlank()) { PipelineHealthCollector.labelInc("METEORA_DIRECT_8703_CALL_EMPTY_$feed"); continue }
                val pools = com.lifecyclebot.network.MeteoraPools8703.parse8703(body, now)
                if (pools.isEmpty()) PipelineHealthCollector.labelInc("METEORA_DIRECT_8703_NO_POOLS_$feed")
                for (p in pools) {
                    if (found >= 40) break
                    if (isSeen(p.mint)) continue
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                    // val ageHours = if (p.ageHours.isFinite()) p.ageHours else 6.0   // unknown age: the Gecko path's same neutral figure
                    val ageHours = ScannerLearning.observedAgeValue9465(p.ageHours)
                    val token = ScannedToken(
                        mint = p.mint, symbol = p.symbol, name = p.name, source = TokenSource.METEORA_POOL,
                        liquidityUsd = p.liquidityUsd, volumeH1 = p.volumeH1Usd, mcapUsd = p.mcapUsd,
                        pairCreatedHoursAgo = ageHours, dexId = "meteora", poolAddress9278 = p.pool, priceChangeH1 = Double.NaN, txCountH1 = 0,
                        score = scoreToken(p.liquidityUsd, p.volumeH1Usd, 0, p.mcapUsd, 0.0, ageHours),
                    )
                    if (passesFilter(token)) {
                        emitWithRugcheck(token)
                        found++
                        PipelineHealthCollector.labelInc("METEORA_DIRECT_8703_EMITTED_$feed")
                        onLog("🌊 Meteora: ${token.symbol} | $feed${if (p.launchpad.isNotBlank()) " via ${p.launchpad}" else ""} | liq=\$${p.liquidityUsd.toInt()}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PipelineHealthCollector.labelInc("METEORA_DIRECT_8703_CALL_FAILED_$feed")
                ErrorLogger.debug("Scanner", "scanMeteoraPools8703 $feed error: ${e.message}")
            }
        }
        meteoraDirectFound8703 = found
    }

    private suspend fun scanMeteoraPoolsViaGecko() {
        // Meteora is a distinct Solana DEX (DLMM pools) with a token set that
        // barely overlaps with Raydium/Pump.fun. This brings fresh variety to
        // the watchlist.
        try {
            val url = "https://api.geckoterminal.com/api/v2/networks/solana/dexes/meteora/pools?page=1"
            val body = getGecko(url) ?: return
            val pools = JSONObject(body).optJSONArray("data") ?: return
            var found = 0
            for (i in 0 until minOf(pools.length(), 40)) {
                if (found >= 25) break
                val pool = pools.optJSONObject(i) ?: continue
                val attrs = pool.optJSONObject("attributes") ?: continue
                val relationships = pool.optJSONObject("relationships") ?: continue
                val baseTokenId = relationships.optJSONObject("base_token")
                    ?.optJSONObject("data")?.optString("id", "") ?: continue
                val mint = baseTokenId.removePrefix("solana_")
                if (mint.isBlank() || mint == baseTokenId || isSeen(mint)) continue
                val name = attrs.optString("name", "")
                if (name.substringBefore("/").trim().uppercase() in setOf("SOL", "WSOL", "USDC", "USDT")) continue // Exclude quote assets themselves, not tokens paired with them.

                val liqUsd = attrs.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
                val volH1 = attrs.optJSONObject("volume_usd")?.optString("h1", "0")?.toDoubleOrNull() ?: 0.0
                val buysH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("buys", 0) ?: 0
                val sellsH1 = attrs.optJSONObject("transactions")?.optJSONObject("h1")?.optInt("sells", 0) ?: 0
                val mcap = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
                val createdAt = attrs.optString("pool_created_at", "")
                // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                // val ageHours = if (createdAt.isNotBlank()) {
                // try {
                // val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                // (System.currentTimeMillis() - ms) / 3_600_000.0
                // } catch (_: Exception) { 6.0 }
                // } else 6.0
                val ageHours = if (createdAt.isNotBlank()) {
                    try {
                        val ms = java.time.Instant.parse(createdAt).toEpochMilli()
                        ScannerLearning.observedAgeHours9465(ms, System.currentTimeMillis())
                    } catch (_: Exception) { Double.NaN }
                } else Double.NaN

                val hourChange = attrs.optJSONObject("price_change_percentage")?.optDouble("h1", Double.NaN) ?: Double.NaN
                val token = ScannedToken(
                    mint = mint,
                    symbol = name.substringBefore("/").trim(),
                    name = name,
                    source = TokenSource.METEORA_POOL,  // V5.0.8633 — GeckoTerminal Meteora pools (was RAYDIUM_NEW_POOL)
                    liquidityUsd = liqUsd,
                    volumeH1 = volH1,
                    mcapUsd = mcap,
                    pairCreatedHoursAgo = ageHours,
                    dexId = relationships.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty(),
                    poolAddress9278 = attrs.optString("address"),
                    priceUsd = attrs.optDouble("base_token_price_usd", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                    priceChangeH1 = hourChange,
                    txCountH1 = buysH1 + sellsH1,
                    score = scoreToken(liqUsd, volH1, buysH1 + sellsH1, mcap, hourChange, ageHours),
                )
                if (passesFilter(token)) {
                    emitWithRugcheck(token)
                    found++
                    onLog("🌊 Meteora: ${token.symbol} | age=${ScannerLearning.ageDisplay9465(ageHours)} | liq=\$${liqUsd.toInt()}")
                }
            }
            if (found > 0) ErrorLogger.info("Scanner", "scanMeteoraPoolsViaGecko: found $found tokens")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "scanMeteoraPoolsViaGecko error: ${e.message}")
        }
    }

    private suspend fun scanNarratives(keywords: List<String>) {
        keywords.forEach { kw ->
            if (kw.isBlank()) return@forEach

            val results = withContext(Dispatchers.IO) { dex.search(kw) }
            results.take(15).forEach { pair ->
                val mint = pair.pairAddress
                if (mint.isBlank() || isSeen(mint)) return@forEach

                val token = ScannedToken(
                    mint = mint,
                    symbol = pair.baseSymbol,
                    name = pair.baseName,
                    source = TokenSource.NARRATIVE_SCAN,
                    liquidityUsd = pair.liquidity,
                    volumeH1 = pair.candle.volumeH1,
                    mcapUsd = pair.candle.marketCap,
                    // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
                    // pairCreatedHoursAgo = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0,
                    pairCreatedHoursAgo = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis()),
                    dexId = "unknown",
                    priceChangeH1 = 0.0,
                    txCountH1 = pair.candle.buysH1 + pair.candle.sellsH1,
                    score = scoreToken(
                        pair.liquidity,
                        pair.candle.volumeH1,
                        pair.candle.buysH1 + pair.candle.sellsH1,
                        pair.candle.marketCap,
                        0.0,
                        (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
                    ),
                )
                if (passesFilter(token)) emitWithRugcheck(token)
            }
            delay(500)
        }
    }

    private fun scoreToken(
        liqUsd: Double,
        volH1: Double,
        txH1: Int,
        mcap: Double,
        priceChangeH1: Double,
        ageHours: Double,
    ): Double {
        var s = 0.0

        s += when {
            liqUsd > 1_000_000 -> 10.0
            liqUsd > 500_000 -> 20.0
            liqUsd > 100_000 -> 35.0
            liqUsd > 25_000 -> 45.0
            liqUsd > 10_000 -> 35.0
            liqUsd > 2_000 -> 20.0
            else -> 5.0
        }

        val volLiqRatio = if (liqUsd > 0) volH1 / liqUsd else 0.0
        s += when {
            volLiqRatio > 5.0 -> 25.0
            volLiqRatio > 2.0 -> 20.0
            volLiqRatio > 1.0 -> 15.0
            volLiqRatio > 0.5 -> 10.0
            volLiqRatio > 0.2 -> 5.0
            else -> 0.0
        }

        s += when {
            txH1 > 500 -> 20.0
            txH1 > 200 -> 15.0
            txH1 > 100 -> 10.0
            txH1 > 50 -> 5.0
            txH1 > 20 -> 2.0
            else -> 0.0
        }

        s += when {
            priceChangeH1 > 100 -> 15.0
            priceChangeH1 > 50 -> 12.0
            priceChangeH1 > 20 -> 8.0
            priceChangeH1 > 10 -> 5.0
            priceChangeH1 < 0 -> -10.0
            else -> 0.0
        }

        s += when {
            // V5.0.9465 — unknown previously fell through to an invented oldest-age contribution.
            !ageHours.isFinite() || ageHours < 0.0 -> 0.0
            ageHours < 0.5 -> 5.0
            ageHours < 2.0 -> 15.0
            ageHours < 6.0 -> 20.0
            ageHours < 24.0 -> 15.0
            ageHours < 72.0 -> 10.0
            ageHours < 168.0 -> 5.0
            else -> 2.0
        }

        // V5.9.892 — mcap finally consumed in scoreToken
        s += when {
            mcap > 10_000_000 -> 5.0
            mcap > 1_000_000  -> 10.0
            mcap > 250_000    -> 15.0
            mcap > 50_000     -> 20.0
            mcap > 5_000      -> 12.0
            mcap > 0          -> 2.0
            else              -> 0.0
        }

        return s.coerceIn(0.0, 100.0)
    }

    private fun getAISourceBoost(source: TokenSource): Double {
        val brain = getBrain() ?: return 0.0
        val boost = brain.getSourceBoost(source.name)
        return when {
            boost >= 15.0 -> 15.0
            boost >= 10.0 -> 10.0
            boost >= 5.0 -> 5.0
            boost <= -15.0 -> -15.0
            boost <= -10.0 -> -10.0
            boost <= -5.0 -> -5.0
            else -> 0.0
        }
    }

    private fun aiShouldSkipToken(mint: String, symbol: String, liquidity: Double, mcap: Double): Boolean {
        val tokenHistory = TradingMemory.getTokenLossHistory(mint)
        if (tokenHistory != null && tokenHistory.lossCount >= 2) {
            onLog("🤖 AI SKIP: $symbol — ${tokenHistory.lossCount} prior losses")
            return true
        }
        return false
    }

    private fun passesFilter(token: ScannedToken): Boolean {
        telemetryRawScanned++

        // V5.9.637 — operator forensic: V5.9.636 restored build-2488 hard-drop
        // semantics in this method, but at the same time PumpPortal admits
        // (the ~70 mints/min firehose) bypass passesFilter via
        // admitProtectedMemeIntake, so the watchlist relies on this method
        // mostly for DexScreener / Raydium / GeckoTerminal contributions.
        // 2488-era source data was richer; today's discovery output trips
        // the EfficiencyLayer / passesFilterInternal floors aggressively
        // and the watchlist starved out completely. Reverting to V5.9.626
        // shadow-telemetry-only — every token reaches the merge queue, the
        // downstream V3 / FDG / sub-trader gates do the real quality
        // filtering. INFO logs and EfficiencyLayer rejection counters are
        // kept so forensics still works.
        if (EfficiencyLayer.isLiquiditySuppressed(token.mint)) {
            telemetryLiqRejects++
            ErrorLogger.debug("Scanner", "🛡 INTAKE_SHADOW liquidity-suppressed ${token.symbol} — emitting anyway")
        }

        val decision = EfficiencyLayer.shouldFullProcess(
            mint = token.mint,
            source = token.source.name,
            liquidity = token.liquidityUsd,
            score = token.score.toInt()
        )

        if (!decision.shouldProcess) {
            ErrorLogger.debug("Scanner", "🛡 INTAKE_SHADOW efficiency-skip ${token.symbol}: ${decision.reason} — emitting anyway")
        }

        val liqQuality = when (token.source) {
            TokenSource.RAYDIUM_NEW_POOL, TokenSource.METEORA_POOL -> EfficiencyLayer.LiqSourceQuality.DIRECT_POOL  // V5.0.8633 — Meteora: a pool read
            TokenSource.DEX_BOOSTED, TokenSource.DEX_TRENDING, TokenSource.DEX_PROFILES, TokenSource.MARKET_SWEEP -> EfficiencyLayer.LiqSourceQuality.DEX_AGGREGATOR
            TokenSource.MARKET_HUNT_SHITCOIN, TokenSource.MARKET_HUNT_QUALITY, TokenSource.MARKET_HUNT_BLUECHIP,
            TokenSource.MARKET_HUNT_DIP_HUNTER, TokenSource.MARKET_HUNT_MOONSHOT, TokenSource.MARKET_HUNT_TREASURY,
            TokenSource.MARKET_HUNT_CASHGEN, TokenSource.MARKET_HUNT_EXPRESS, TokenSource.MARKET_HUNT_PROJECT_SNIPER,
            TokenSource.MARKET_HUNT_MANIPULATED, TokenSource.MARKET_HUNT_CYCLIC,
            TokenSource.MARKET_HUNT_CORE -> EfficiencyLayer.LiqSourceQuality.DEX_AGGREGATOR
            // V5.0.7830 — every LLM_SCOUT mint carries a verified DexScreener pair.
            TokenSource.LLM_SCOUT -> EfficiencyLayer.LiqSourceQuality.DEX_AGGREGATOR
            // V5.0.7830 — every TELEGRAM_CALL mint carries the DexScreener pair that verified it.
            TokenSource.TELEGRAM_CALL -> EfficiencyLayer.LiqSourceQuality.DEX_AGGREGATOR
            TokenSource.PUMP_FUN_NEW, TokenSource.PUMP_FUN_GRADUATE -> EfficiencyLayer.LiqSourceQuality.VERIFIED_PAIR
            else -> EfficiencyLayer.LiqSourceQuality.ESTIMATED_MCAP
        }

        EfficiencyLayer.recordLiquidity(token.mint, token.liquidityUsd, token.source.name, liqQuality)

        val passed = passesFilterInternal(token)
        if (!passed) {
            ErrorLogger.debug("Scanner", "🛡 INTAKE_SHADOW filter-fail ${token.symbol} — emitting anyway")
            val liqFloor = 100.0
            if (token.liquidityUsd < liqFloor && token.liquidityUsd > 0) {
                telemetryLiqRejects++
                EfficiencyLayer.registerLiquidityRejection(token.mint, token.liquidityUsd, liqFloor)
            }
        } else {
            ErrorLogger.info(
                "Scanner",
                "FILTER PASS ${token.symbol}: liq=\$${token.liquidityUsd.toInt()} score=${token.score.toInt()} (${decision.reason})"
            )
        }

        seenMints[token.mint] = System.currentTimeMillis()
        // V5.0.6856 §SAFETY_REJECTS_WERE_SHADOWED_ALONG_WITH_QUALITY_REJECTS —
        // this used to `return true` unconditionally. The V5.9.637 decision behind
        // that is correct and is preserved above: EfficiencyLayer suppression and
        // the liquidity floors are shadow-telemetry only, because hard-dropping on
        // them starved the watchlist and the real quality judgement belongs to V3 /
        // FDG / the sub-traders downstream.
        //
        // But `passesFilterInternal` no longer contains any quality filter. V5.9.34
        // already stripped those out and says so in its own comment: "Kept below:
        // basic mcap sanity (< 0), explicit scam words, infra impersonation — those
        // are factual data-quality guards, not opinion filters." What the blanket
        // `return true` was actually discarding is the five identity/safety rejects:
        // a PERMANENTLY BANNED mint, an impossible negative market cap, a scam word
        // in the symbol or name, a reserved-symbol impersonation (sol/usdc/ray/jup)
        // and an infrastructure-name impersonation. Three of them even wrote to
        // ScannerHardRejectStore on the way out — and were then emitted anyway, so
        // the store only caught them on a LATER sighting, and BannedTokens and the
        // negative-mcap case were never caught at all.
        //
        // Honouring these cannot starve intake: they drop counterfeits and corrupt
        // rows, not thin pools.
        return passed
    }

    private fun passesFilterInternal(token: ScannedToken): Boolean {
        val c = cfg()
        val isPaperMode = c.paperMode

        // V5.6.29d: Banned tokens blocked in both modes
        if (BannedTokens.isBanned(token.mint)) {
            ErrorLogger.debug("Scanner", "FILTER REJECT ${token.symbol}: PERMANENTLY BANNED")
            // V5.0.6856 — persist it like the other identity rejects below, so a
            // banned mint is also short-circuited by isSeen()/ScannerHardRejectStore
            // on subsequent sightings instead of being re-evaluated every pass.
            ScannerHardRejectStore.mark(token.mint, token.symbol, "SCANNER_PERMANENTLY_BANNED", token.source.name)
            return false
        }

        // V5.9.34: SCANNER IS WIDE OPEN
        // User correction: 'the scanner is meant to be wide open and the watchlist
        // and decision gate etc is meant to classify the tokens'.
        // Removed: V5.9.20/V5.9.31 liquidity floor — downstream V3 scoring already
        //   penalises low liq; hard scanner reject was double-taxing thin pools.
        // Removed: V5.9.20 non-ASCII filter — the decision gate sees the symbol and
        //   can factor it. Scanner's job is to surface candidates, not judge them.
        // Removed: V5.9.20 typosquat hard-reject — downstream Rug detection + V3
        //   narrative scoring already handles impersonation risk.
        //
        // Kept below: basic mcap sanity (< 0), explicit scam words, infra impersonation —
        // those are factual data-quality guards, not opinion filters.

        // Basic mcap sanity check. V5.0.6856 — a negative or non-finite market cap
        // is a corrupt provider row, not a cheap token; mark it so the same bad row
        // is not re-ingested on every scan pass.
        if (token.mcapUsd < 0 || !token.mcapUsd.isFinite()) {
            ErrorLogger.debug("Scanner", "FILTER REJECT ${token.symbol}: impossible mcap=${token.mcapUsd}")
            ScannerHardRejectStore.mark(token.mint, token.symbol, "SCANNER_IMPOSSIBLE_MCAP", token.source.name)
            return false
        }

        
        // Scam pattern detection (both modes)
        val sym = token.symbol.lowercase()
        val name = token.name.lowercase()
        val scamPatterns = listOf("test", "fake", "scam", "rug", "honeypot", "xxx", "porn")
        if (scamPatterns.any { sym.contains(it) || name.contains(it) }) {
            onLog("🚫 BLOCK: ${token.symbol} - scam pattern")
            ErrorLogger.info("Scanner", "FILTER REJECT ${token.symbol}: scam pattern detected")
            ScannerHardRejectStore.mark(token.mint, token.symbol, "SCANNER_SCAM_PATTERN", token.source.name)
            return false
        }
        
        // Block impersonation of infrastructure tokens (both modes)
        val blockedSymbols = listOf("sol", "wsol", "usdt", "usdc", "ray", "jup")
        val symLower = token.symbol.lowercase().trim()
        if (symLower in blockedSymbols) {
            onLog("🚫 BLOCK: ${token.symbol} - reserved symbol")
            ErrorLogger.info("Scanner", "FILTER REJECT ${token.symbol}: blocked symbol '$symLower'")
            ScannerHardRejectStore.mark(token.mint, token.symbol, "SCANNER_RESERVED_SYMBOL_$symLower", token.source.name)
            return false
        }
        
        val infrastructureTokens = listOf(
            "solana", "wrapped sol", "wrapped solana",
            "raydium", "jupiter", "jito", "pyth", "marinade", "orca",
            "pump", "pumpfun", "pump.fun"
        )
        val nameLower = token.name.lowercase().trim()
        for (infra in infrastructureTokens) {
            if (nameLower == infra || nameLower.startsWith("$infra ")) {
                onLog("🚫 BLOCK: ${token.symbol} - impersonates $infra")
                ErrorLogger.info("Scanner", "FILTER REJECT ${token.symbol}: impersonates '$infra' (name='${token.name}')")
                ScannerHardRejectStore.mark(token.mint, token.symbol, "SCANNER_INFRA_IMPERSONATION_$infra", token.source.name)
                return false
            }
        }

        // V5.9.68: dedupe — outer passesFilter already logs FILTER PASS with
        // the decision.reason so we don't need this near-identical second line.
        return true
    }

    private fun buildScannedToken(
        mint: String,
        pair: com.lifecyclebot.network.PairInfo,
        source: TokenSource,
        fallbackLiquidity: Double = 0.0,
    ): ScannedToken? {
        if (!pair.candle.priceUsd.isFinite() || pair.candle.priceUsd <= 0) return null
        if (pair.tokenAddress.isNotBlank() && pair.tokenAddress != mint) return null
        if (pair.chainId.isNotBlank() && !pair.chainId.equals("solana", true)) return null

        val liquidity = if (pair.liquidity > 0) pair.liquidity else fallbackLiquidity
        if (!liquidity.isFinite() || liquidity <= 0) {
            ErrorLogger.debug("Scanner", "Skipping ${pair.baseSymbol}: \$0 liquidity from all sources")
            return null
        }

        // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
        // val ageHours = (System.currentTimeMillis() - pair.pairCreatedAtMs) / 3_600_000.0
        val ageHours = ScannerLearning.observedAgeHours9465(pair.pairCreatedAtMs, System.currentTimeMillis())
        return ScannedToken(
            mint = mint,
            symbol = pair.baseSymbol,
            name = pair.baseName,
            source = source,
            liquidityUsd = liquidity,
            volumeH1 = pair.candle.volumeH1,
            mcapUsd = pair.candle.marketCap,
            // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
            // pairCreatedHoursAgo = ageHours.coerceAtLeast(0.0),
            pairCreatedHoursAgo = ageHours,
            dexId = pair.dexId,
            poolAddress9278 = pair.pairAddress,
            priceChangeH1 = pair.priceChangeH1,
            // V5.0.6959 — validated > 0 by the guard at the top of this function.
            priceUsd = pair.candle.priceUsd,
            txCountH1 = pair.candle.buysH1 + pair.candle.sellsH1,
            score = scoreToken(
                liquidity,
                pair.candle.volumeH1,
                pair.candle.buysH1 + pair.candle.sellsH1,
                pair.candle.marketCap,
                pair.priceChangeH1,
                ageHours
            ),
        )
    }

    private fun isSeen(mint: String): Boolean {
        val now = System.currentTimeMillis()
        if (ScannerHardRejectStore.isRejected(mint)) {
            recordCooldownHit(mint)
            telemetryRugRejects++
            return true
        }
        val registryHasMint = try { GlobalTradeRegistry.isWatching(mint) } catch (_: Throwable) { false }

        if (isSaturated(mint)) {
            telemetrySaturatedDrops++
            if (registryHasMint) return true
            ErrorLogger.debug("Scanner", "🛡 INTAKE_REPAIR: saturated mint ${mint.take(8)} not in registry — allowing re-emit")
        }

        rejectedMints[mint]?.let { rejectedAt ->
            val age = now - rejectedAt
            if (age < getRejectedTtl()) {
                recordCooldownHit(mint)
                if (registryHasMint) return true
                // V5.9.626 — rejectedMints is scanner memory only. It must not
                // keep a candidate out of protected intake if registry/status
                // never hydrated, which was one route to Meme Trader = 0 tokens.
                ErrorLogger.debug("Scanner", "🛡 INTAKE_REPAIR: rejected memory for ${mint.take(8)} but registry missing — allowing re-emit")
            } else {
                rejectedMints.remove(mint)
            }
        }

        seenMints[mint]?.let { seenAt ->
            val age = now - seenAt
            if (age < getSeenTtl()) {
                recordCooldownHit(mint)
                if (registryHasMint) return true
                ErrorLogger.debug("Scanner", "🛡 INTAKE_REPAIR: seen memory for ${mint.take(8)} but registry missing — allowing re-emit")
            } else {
                seenMints.remove(mint)
            }
        }

        if (mint in cfg().watchlist) {
            if (registryHasMint) return true
            ErrorLogger.debug("Scanner", "🛡 INTAKE_REPAIR: config watchlist has ${mint.take(8)} but registry missing — allowing re-emit")
        }

        return false
    }

    private fun markRejected(mint: String) {
        rejectedMints[mint] = System.currentTimeMillis()
    }

    fun markTokenRejected(mint: String) {
        rejectedMints[mint] = System.currentTimeMillis()
        ErrorLogger.info("Scanner", "Token ${mint.take(12)} marked as rejected for ${getRejectedTtl() / 1000}s")
    }

    private fun cleanupSeenMaps() {
        val now = System.currentTimeMillis()
        val seenBefore = seenMints.size
        val rejectedBefore = rejectedMints.size

        val seenToRemove = seenMints.entries.filter { now - it.value > getSeenTtl() }.map { it.key }
        seenToRemove.forEach { seenMints.remove(it) }

        val rejectedToRemove = rejectedMints.entries.filter { now - it.value > getRejectedTtl() }.map { it.key }
        rejectedToRemove.forEach { rejectedMints.remove(it) }

        val saturatedToRemove = saturatedMints.entries.filter { now - it.value > getSaturationTtl() }.map { it.key }
        saturatedToRemove.forEach { saturatedMints.remove(it) }

        val hitCountsToRemove = cooldownHitCount.keys.filter { mint ->
            !seenMints.containsKey(mint) && !rejectedMints.containsKey(mint)
        }
        hitCountsToRemove.forEach { cooldownHitCount.remove(it) }

        val seenRemoved = seenBefore - seenMints.size
        val rejectedRemoved = rejectedBefore - rejectedMints.size

        if (now - lastTelemetryLogMs > 60_000L) {
            ErrorLogger.info("Scanner", "📊 TELEMETRY: ${getThroughputTelemetry()}")
            onLog("📊 ${getThroughputTelemetry()}")
            lastTelemetryLogMs = now
        }

        // V5.9.365 — push snapshot to MarketsTelemetry singleton so the main UI's
        // Funnel Stages tile can read fresh counters without holding a scanner ref.
        try {
            MarketsTelemetry.latestThroughput = getThroughputTelemetrySnapshot()
        } catch (_: Exception) {}

        if (seenRemoved > 0 || rejectedRemoved > 0) {
            ErrorLogger.info(
                "Scanner",
                "Cleanup: removed $seenRemoved seen, $rejectedRemoved rejected. Remaining: ${seenMints.size} seen, ${rejectedMints.size} rejected, ${saturatedMints.size} saturated"
            )
            onLog("🧹 Map cleanup: seen=${seenMints.size} rejected=${rejectedMints.size} sat=${saturatedMints.size}")
        }

        if (seenMints.size > 50_000) {
            val toKeep = seenMints.entries.sortedByDescending { it.value }.take(10_000).map { it.key }
            seenMints.keys.retainAll(toKeep.toSet())
            ErrorLogger.warn("Scanner", "Aggressive seen cleanup: reduced to ${seenMints.size}")
            onLog("⚠️ Seen map trimmed to ${seenMints.size}")
        }

        if (rejectedMints.size > 20_000) {
            val toKeep = rejectedMints.entries.sortedByDescending { it.value }.take(5_000).map { it.key }
            rejectedMints.keys.retainAll(toKeep.toSet())
            ErrorLogger.warn("Scanner", "Aggressive rejected cleanup: reduced to ${rejectedMints.size}")
            onLog("⚠️ Rejected map trimmed to ${rejectedMints.size}")
        }
    }

    /** V5.0.8292 — a watched mint re-served by the same source inside 5 min is no new evidence (ScannerReemitGate8292). */
    private fun watchedReemitSuppressed8292(token: ScannedToken): Boolean {
        val watched = try { GlobalTradeRegistry.isWatching(token.mint) } catch (_: Throwable) { false }
        if (!ScannerReemitGate8292.shouldSuppress8292(token.mint, token.source.name, watched)) return false
        try { PipelineHealthCollector.labelInc("SCANNER_WATCHED_REEMIT_SUPPRESSED_8292") } catch (_: Throwable) {}
        return true
    }

    private fun emit(token: ScannedToken) {
        if (watchedReemitSuppressed8292(token)) return
        if (RuntimeConfigOverlay.isScannerSourceDisabled(token.source.name)) {
            val q = QuarantineStore.quarantine(token.mint, token.symbol, "SOURCE_DISABLED_${token.source.name}")
            if (q.telemetryDue) try { ForensicLogger.lifecycle("INTAKE_QUARANTINED", "symbol=${token.symbol} mint=${token.mint.take(10)} src=${token.source.name} reason=RUNTIME_OVERLAY_SOURCE_DISABLED") } catch (_: Throwable) {}
            markRejected(token.mint)
            return
        }
        val quarantine = QuarantineStore.evaluate(
            mint = token.mint,
            symbol = token.symbol,
            source = token.source.name,
            liquidityUsd = token.liquidityUsd,
            marketCapUsd = token.mcapUsd,
        )
        if (quarantine.quarantined) {
            markRejected(token.mint)
            if (quarantine.telemetryDue) {
                try { ForensicLogger.lifecycle("INTAKE_QUARANTINED", "symbol=${token.symbol} mint=${token.mint.take(10)} src=${token.source.name} reason=${quarantine.reason} stage=scanner_emit") } catch (_: Throwable) {}
                ErrorLogger.info("Scanner", "🧯 QUARANTINE_DROP: ${token.symbol} reason=${quarantine.reason}")
            }
            return
        }
        // V5.9.626 — protected intake starts inside the scanner. AI skip is
        // execution/priority advice, not an intake drop. Returning here can make
        // BotService/Meme Trader show 0 tokens even while raw scanner sources are
        // alive. Emit anyway and let downstream FDG/safety/sub-traders qualify.
        if (aiShouldSkipToken(token.mint, token.symbol, token.liquidityUsd, token.mcapUsd)) {
            ErrorLogger.debug("Scanner", "🛡 INTAKE_SHADOW_AI_SKIP: ${token.symbol} — emitted anyway")
        }

        val aiBoost = getAISourceBoost(token.source)
        val scannerLearningBoost = ScannerLearning.getDiscoveryBonus(
            source = token.source.name,
            liqUsd = token.liquidityUsd,
            // superseded by V5.0.9465 — unobserved age/depth is not a measured candidate fact.
            // ageHours = if (token.pairCreatedHoursAgo > 0) token.pairCreatedHoursAgo else 1.0
            ageHours = token.pairCreatedHoursAgo
        )

        // V5.9.907 — VELOCITY BOOST.
        // Soft-shape additive score bump for tokens showing accelerating
        // engagement on both trade-count AND distinct-wallet axes. Either
        // signal alone is noisy; both together is the viral-takeoff signature.
        // Capped at +10 to compose multiplicatively with other boosts.
        // Default 0.0 means lanes without velocity data contribute zero,
        // and the existing scoring pipeline is unchanged.
        val velocityBoost = run {
            val tv = token.tradeVelocity24h
            val wv = token.walletVelocity24h
            // Both must be positive AND meaningful (>= 25%) to count
            if (tv >= 25.0 && wv >= 25.0) {
                // Linear scale: tv+wv = 50 → +2.5, = 200 → +10
                ((tv + wv) / 20.0).coerceAtMost(10.0)
            } else if (tv >= 50.0 || wv >= 50.0) {
                // Either-or strong move → smaller bump
                2.5
            } else 0.0
        }

        val totalBoost = aiBoost + scannerLearningBoost + velocityBoost
        // V5.0.4097 — ScannerSourceBrain multiplier (per-source AGI head).
        // Authority graduates from BOOTSTRAP (×1.0) to AUTHORITATIVE (×0.4‒1.8)
        // as the brain learns which sources actually produce winners. Applied
        // as a multiplicative shape on top of the additive boosts, but clamped
        // so a poor brain can never zero a score (doctrine: soft-shape only).
        val brainMult = try {
            // V5.0.8755 — times the source's measured runner rate against the tape's (StrategyLab8755, 0.5..2.0, 1.0 unmeasured)
            ScannerSourceBrain.intakeMultiplier(token.source.name) *
                (try { com.lifecyclebot.engine.lab.StrategyLab8755.sourceFactor8755(token.source.name) } catch (_: Throwable) { 1.0 })
        } catch (_: Throwable) { 1.0 }
        val brainShaped = (token.score + totalBoost) * brainMult
        val adjustedScore = brainShaped.coerceIn(0.0, 100.0)
        val adjustedToken = token.copy(score = adjustedScore)

        seenMints[token.mint] = System.currentTimeMillis()
        telemetryEnqueued++

        val boostIndicator = if (totalBoost != 0.0) {
            " AI${if (totalBoost > 0) "+" else ""}${totalBoost.toInt()}"
        } else {
            ""
        }

        onLog(
            "🔍 Found: ${token.symbol} (${token.source.name}$boostIndicator) liq=\$${(token.liquidityUsd / 1000).toInt()}K vol=\$${(token.volumeH1 / 1000).toInt()}K score=${adjustedScore.toInt()}"
        )

        try {
            com.lifecyclebot.v3.arb.SourceTimingRegistry.record(
                mint = token.mint,
                source = token.source.name,
                // V5.0.6959 — was hard-coded null, which made
                // getPriceChangeSinceFirstSeen structurally incapable of ever
                // returning a value on this path. Still null when the price is
                // genuinely unknown (0.0 from a direct construction site), so
                // the registry never records a fabricated first-seen price.
                price = token.priceUsd.takeIf { it > 0.0 },
                liquidityUsd = token.liquidityUsd,
                buyPressurePct = null
            )
        } catch (_: Exception) {
        }

        LiquidityDepthAI.recordSnapshot(
            mint = token.mint,
            liquidityUsd = token.liquidityUsd,
            mcapUsd = token.mcapUsd,
            holderCount = 0
        )

        ScannerReemitGate8292.note8292(token.mint, token.source.name)  // V5.0.8292
        onTokenFound(
            adjustedToken.mint,
            adjustedToken.symbol,
            adjustedToken.name,
            adjustedToken.source,
            adjustedToken.score,
            adjustedToken.liquidityUsd,
            adjustedToken.volumeH1,
            adjustedToken.mcapUsd,
        )
    }

    private val rugcheckHttp = SharedHttpClient.builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .build()

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.6.9 FIX: RELAXED RC SCORE HANDLING
    // 
    // PROBLEM: RC score=1 means "pending/calculating" (unknown), NOT dangerous!
    // The API returns score=1 when Rugcheck hasn't fully processed the token yet.
    // Old logic blocked score < 2, which starved the bot of entries on new tokens.
    // 
    // NEW BEHAVIOR:
    //   - score=0: Confirmed dangerous → HARD BLOCK
    //   - score=1: Unknown/pending → ALLOW with soft penalty (let bot evaluate)
    //   - score 2-9: Very risky → ALLOW with penalty
    //   - score >= 10: Normal processing
    //   - rugged=true: Always HARD BLOCK
    // 
    // This ensures the bot can find entries while still learning danger signals.
    // ═══════════════════════════════════════════════════════════════════════════
    private fun quickRugcheck(mint: String): Boolean {
        try {
            val url = "https://api.rugcheck.xyz/v1/tokens/$mint/report/summary"
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()

            val resp = rugcheckHttp.newCall(request).execute()
            if (!resp.isSuccessful) {
                resp.close()   // V5.0.8773 — code audit (discovery F6): an error response is closed
                ErrorLogger.debug("Scanner", "Rugcheck API failed for ${mint.take(8)}, passing through")
                return true
            }

            val body = resp.body?.string() ?: return true
            val json = JSONObject(body)

            // V5.0.8399 — the provider's RISK score becomes the app's SAFETY score here too (RugcheckScore8399); unfetched -> 50 neutral.
            val scoreNormalized = RugcheckScore8399.safety8399(json).let { if (it < 0) 50 else it }
            val rugged = json.optString("rugged", "").lowercase()
            rcScoreCache[mint] = scoreNormalized

            // ABSOLUTE BLOCK: Confirmed rug
            if (rugged == "true" || rugged == "yes") {
                telemetryRugRejects++
                QuarantineStore.quarantine(mint, reason = "RUGCHECK_RUGGED_TRUE")
                onLog("🚫 RUG CONFIRMED: ${mint.take(8)}... (tokens worthless)")
                ErrorLogger.info("Scanner", "quickRugcheck FATAL: ${mint.take(12)} rugged=true")
                return false
            }

            val isPaper = cfg().paperMode

            // V5.6.9 FIX: Only score=0 is a hard block (confirmed dangerous)
            // Score=1 means "unknown/pending" and should be allowed through for evaluation
            if (scoreNormalized == 0) {
                telemetryRugRejects++
                QuarantineStore.quarantine(mint, reason = "RUGCHECK_0")
                onLog("🚫 RC HARD BLOCK: ${mint.take(8)}... score=0 (confirmed dangerous)")
                ErrorLogger.info("Scanner", "RC HARD_BLOCK: ${mint.take(12)} score=0 (confirmed dangerous)")
                return false
            }

            // Score=1: Unknown/pending — ALLOW with logging
            // The token is too new for Rugcheck to fully analyze. Let the bot evaluate
            // using other signals (liquidity, buy pressure, etc.)
            if (scoreNormalized == 1) {
                ErrorLogger.info("Scanner", "RC PENDING: ${mint.take(12)} score=1 (unknown/calculating) — allowing for evaluation")
                onLog("⏳ RC PENDING: ${mint.take(8)}... score=1 (unknown) — proceeding with other checks")
                return true  // V5.6.9: Allow through — other safety layers will catch truly bad tokens
            }

            // Scores 2-9: Very risky but not auto-blocked at scanner level
            // Let TokenSafetyChecker apply appropriate penalties
            if (scoreNormalized in 2..9) {
                ErrorLogger.debug("Scanner", "RC ${mint.take(8)}: score=$scoreNormalized (risky but passing scanner)")
                return true
            }

            // Scores >= 10: Normal range
            if (scoreNormalized in 10..100) {
                ErrorLogger.debug("Scanner", "RC ${mint.take(8)}: score=$scoreNormalized (OK)")
            }

            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "RC exception for ${mint.take(8)}: ${e.message}, passing")
            return true
        }
    }

    private suspend fun emitWithRugcheck(token: ScannedToken) {
        if (watchedReemitSuppressed8292(token)) return  // V5.0.8292 — before the 2 s RugCheck cost
        // V5.0.7446 — dedupe BEFORE the 2s RugCheck/enrichment boundary.
        // The old queue merge happened after this cost had already been paid.
        // Same mint + same source family within one 5s discovery epoch is one
        // observation. Independent source families still pass and corroborate.
        val enrich7446 = try {
            com.lifecyclebot.engine.truth.ScannerCanonicalDedupe6411.shouldEnrich(
                mint = token.mint,
                pool = token.poolAddress9278.ifBlank { token.dexId },
                source = token.source.name,
            )
        } catch (_: Throwable) { true }
        if (!enrich7446) {
            try {
                PipelineHealthCollector.labelInc("SCANNER_PRE_RUGCHECK_DEDUPE_7446")
            } catch (_: Throwable) {}
            return
        }

        val passed = try {
            withContext(Dispatchers.IO) {
                try {
                    withTimeout(2000L) { quickRugcheck(token.mint) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorLogger.debug("Scanner", "RC error for ${token.symbol}: ${e.message}, passing through")
                    true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLogger.debug("Scanner", "RC outer error for ${token.symbol}: ${e.message}, passing through")
            true
        }

        if (!passed) {
            val q = QuarantineStore.quarantine(token.mint, token.symbol, "RUGCHECK_FATAL")
            if (q.telemetryDue) {
                try { ForensicLogger.lifecycle("INTAKE_QUARANTINED", "symbol=${token.symbol} mint=${token.mint.take(10)} reason=${q.reason} stage=quick_rugcheck") } catch (_: Throwable) {}
            }
            ErrorLogger.info("Scanner", "🧯 INTAKE_QUARANTINED_RUGCHECK: ${token.symbol} quickRugcheck=false — no watchlist/lane/FDG")
            return
        }

        emit(token)
    }

    // V5.0.7381 — DexScreener's token-profiles / token-boosts / community-takeovers
    // feeds allow 60 requests a minute; its pair and token endpoints allow 300.
    // Eight scanner passes read the same two feed URLs every cycle, drew 429s, and
    // the 429 locked out the whole "dexscreener" host, so the 300/min enrichment
    // (getBestPair, /tokens/v1) that every candidate needs was skipped too. Feed
    // reads now share one response for 30s and back off under their own label.
    private val dexFeedCache7381 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
    private val DEX_FEED_TTL_MS_7381 = 30_000L

    // V5.0.7530 — direct PumpFun LIST scanner circuit. This is discovery-only;
    // PumpPortal WS, PumpPortal execution and curve RPC are separate authorities.
    // Circuit on whole passes with zero valid JSON bodies, not zero emitted
    // tokens, so a healthy feed that simply has nothing new is never benched.
    private val pumpDirectEmptyWirePasses7530 = java.util.concurrent.atomic.AtomicLong(0L)
    private val pumpDirectCooldownUntil7530 = java.util.concurrent.atomic.AtomicLong(0L)
    private val PUMP_DIRECT_EMPTY_PASSES_TO_COOLDOWN_7530 = 3L
    private val PUMP_DIRECT_COOLDOWN_MS_7530 = 5L * 60_000L

    private fun isDexFeed7381(url: String): Boolean = url.contains("api.dexscreener.com/token-profiles/") ||
        url.contains("api.dexscreener.com/token-boosts/") || url.contains("api.dexscreener.com/community-takeovers/")

    private fun getWithRetry(url: String, apiKey: String = "", maxRetries: Int = 2, extraHeaders: Map<String, String> = emptyMap()): String? {
        if (isDexFeed7381(url)) {
            val now = System.currentTimeMillis()
            dexFeedCache7381[url]?.let { (at, body) ->
                if (now - at < DEX_FEED_TTL_MS_7381) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEX_FEED_CACHE_HIT_7381") } catch (_: Throwable) {}
                    return body
                }
            }
            val fresh = getWithRetryWire7381(url, apiKey, maxRetries, extraHeaders)
            if (fresh != null) dexFeedCache7381[url] = now to fresh
            return fresh ?: dexFeedCache7381[url]?.takeIf { now - it.first < 5 * 60_000L }?.second
        }
        return getWithRetryWire7381(url, apiKey, maxRetries, extraHeaders)
    }

    private fun getWithRetryWire7381(url: String, apiKey: String, maxRetries: Int, extraHeaders: Map<String, String>): String? {
        // V5.9.1469 — SCANNER BACKOFF SHORT-CIRCUIT. The scanner path never consulted
        // ApiBackoff, so a failing host (snapshot: geckoterminal sr=56%, helius/groq
        // sr=0%) kept getting hit + retried INSIDE supervisor workers — each dead call
        // blocking the worker until the 8s lease timeout, producing the
        // SUPERVISOR_LEASE_FORCE_RELEASED:460 churn that chokes real candidates. Skip
        // the wire entirely while the host is in its backoff window. Fail-open.
        try {
            val host = hostLabel(try { com.lifecyclebot.engine.AutoEndpointMigrator.rewrite(url) } catch (_: Throwable) { url })
            if (com.lifecyclebot.engine.ApiBackoff.isLockedOut(host)) {
                ErrorLogger.debug("Scanner", "[BACKOFF] skip $host (lockout ${com.lifecyclebot.engine.ApiBackoff.lockoutRemainingMs(host)}ms) ${url.take(40)}")
                return null
            }
        } catch (_: Throwable) { /* fail-open */ }
        // V5.0.7809 — a Birdeye key the circuit has latched auth-terminal (401/403)
        // answers nothing until the operator rotates it; every discovery page
        // here was still paying a round trip plus retries for a guaranteed 401.
        // Field Manual L404: provider health is checked before relying on it.
        if (url.contains("birdeye", ignoreCase = true) && try {
                com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402
                    .isAuthTerminal(com.lifecyclebot.engine.truth.ProviderCircuitBreaker6402.Provider.BIRDEYE)
            } catch (_: Throwable) { false }
        ) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BIRDEYE_SCANNER_SKIPPED_AUTH_DEAD_7809") } catch (_: Throwable) {}
            return null
        }
        var lastError: Exception? = null

        repeat(maxRetries.coerceAtLeast(1)) { attempt ->
            try {
                val result = get(url, apiKey, extraHeaders)
                if (result != null) return result

                if (attempt < maxRetries - 1) {
                    Thread.sleep(150L * (attempt + 1))
                }
            } catch (e: Exception) {
                lastError = e
                ErrorLogger.debug(
                    "Scanner",
                    "[NETWORK] Retry ${attempt + 1}/$maxRetries failed for ${url.take(40)}: ${e.message?.take(40)}"
                )

                if (attempt < maxRetries - 1) {
                    Thread.sleep(250L * (attempt + 1))
                }
            }
        }

        if (lastError != null) {
            ErrorLogger.warn("Scanner", "[NETWORK] All retries failed for ${url.take(50)}: ${lastError?.message?.take(30)}")
        } else {
            ErrorLogger.warn("Scanner", "[NETWORK] All retries returned null for ${url.take(50)}")
        }

        return null
    }

    /** V5.9.859 — derive short host label for ApiHealthMonitor records. */
    private fun hostLabel(url: String): String = when {
        isDexFeed7381(url)                 -> "dexscreener_feeds"
        url.contains("dexscreener.com")    -> "dexscreener"
        url.contains("pump.fun")           -> "pumpfun"
        url.contains("jup.ag")             -> "jupiter"
        url.contains("helius")             -> "helius"
        url.contains("birdeye")            -> "birdeye"
        url.contains("geckoterminal")      -> "geckoterminal"
        url.contains("coingecko")          -> "coingecko"
        url.contains("solana.com")         -> "solana_rpc"
        url.contains("pyth")               -> "pyth"
        url.contains("pumpportal")         -> "pumpportal"
        url.contains("groq.com")           -> "groq"
        url.contains("googleapis")         -> "gemini"
        else                               -> {
            try { java.net.URI(url).host?.lowercase() ?: "unknown" } catch (_: Throwable) { "unknown" }
        }
    }

    private fun get(url: String, apiKey: String = "", extraHeaders: Map<String, String> = emptyMap()): String? = try {
        // V5.9.859 — interpose AutoEndpointMigrator before the wire so dead
        // hosts get swapped transparently (e.g. frontend-api.pump.fun → V3).
        val effectiveUrl = try { com.lifecyclebot.engine.AutoEndpointMigrator.rewrite(url) } catch (_: Throwable) { url }
        val host = hostLabel(effectiveUrl)
        val builder = Request.Builder().url(effectiveUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Connection", "keep-alive")

        if (apiKey.isNotBlank()) builder.header("X-API-KEY", apiKey)
        // V5.9.906 — allow per-call extra headers (e.g. x-chain: solana for
        // birdeye v3 endpoints that key off the chain header instead of an
        // API key).
        for ((k, v) in extraHeaders) builder.header(k, v)

        ErrorLogger.debug("Scanner", "HTTP GET: ${effectiveUrl.take(60)}...")
        val httpStart = System.currentTimeMillis()
        val resp = http.newCall(builder.build()).execute()
        val httpLatency = System.currentTimeMillis() - httpStart
        // V5.0.6976 — same rule as HealthAwareHttp: a synthetic circuit block is
        // this app declining to call, not a provider failing. Recording it here
        // let one provider's lockout spread into every other label the scanner
        // uses, and kept those labels locked out on their own echo.
        val synthetic6976 = try {
            com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)
        } catch (_: Throwable) { false }
        if (!synthetic6976) {
            try { com.lifecyclebot.engine.ApiHealthMonitor.record(host, resp.code, httpLatency) } catch (_: Throwable) {}
            try {
                if (resp.code in 200..299) com.lifecyclebot.engine.ApiBackoff.markSuccess(host)
                else if (resp.code in 400..599) com.lifecyclebot.engine.ApiBackoff.markFailure(host, resp.code)
            } catch (_: Throwable) {}
        } else {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SYNTHETIC_BLOCK_NOT_RECORDED_6976") } catch (_: Throwable) {}
        }

        // V5.0.8773 — code audit (discovery F6): the error branches returned without closing the response, so every
        // 429 / 403 / 5xx held a pooled connection and its body until GC. The response is closed on every path.
        resp.use {
        if (resp.isSuccessful) {
            val body = resp.body?.string()
            if (body != null && (body.trim().startsWith("{") || body.trim().startsWith("["))) {
                ErrorLogger.debug("Scanner", "HTTP OK: ${body.length} bytes from ${url.take(40)}")
                body
            } else {
                ErrorLogger.warn("Scanner", "[NETWORK] Non-JSON response from ${url.take(50)}")
                null
            }
        } else {
            when (resp.code) {
                429 -> ErrorLogger.debug("Scanner", "[NETWORK/RATE_LIMIT] 429 from ${url.take(40)}")
                530, 503 -> ErrorLogger.debug("Scanner", "[NETWORK/DNS] ${resp.code} from ${url.take(40)}")
                403 -> ErrorLogger.debug("Scanner", "[NETWORK/BLOCKED] 403 from ${url.take(40)}")
                else -> ErrorLogger.warn("Scanner", "[NETWORK] HTTP ${resp.code} from ${url.take(50)}")
            }
            null
        }
        }
    } catch (e: java.net.SocketTimeoutException) {
        ErrorLogger.debug("Scanner", "[NETWORK/TIMEOUT] ${url.take(50)}")
        try { com.lifecyclebot.engine.ApiHealthMonitor.recordNetworkError(hostLabel(url), "timeout") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.ApiBackoff.markFailure(hostLabel(url), 0) } catch (_: Throwable) {}
        null
    } catch (e: java.net.UnknownHostException) {
        ErrorLogger.warn("Scanner", "[NETWORK/DNS_FAIL] Cannot resolve ${url.take(50)}")
        try { com.lifecyclebot.engine.ApiHealthMonitor.recordNetworkError(hostLabel(url), "dns_fail") } catch (_: Throwable) {}
        null
    } catch (e: java.net.ConnectException) {
        ErrorLogger.warn("Scanner", "[NETWORK/CONN_FAIL] ${url.take(50)}")
        null
    } catch (e: Exception) {
        ErrorLogger.warn("Scanner", "[NETWORK/ERROR] ${e.javaClass.simpleName}: ${e.message?.take(30)}")
        null
    }
}
