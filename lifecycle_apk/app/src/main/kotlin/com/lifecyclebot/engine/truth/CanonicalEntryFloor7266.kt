package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LaneExpectancyDamper
import com.lifecyclebot.engine.LiveEntrySafetyHold
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.ScoreExpectancyTracker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7266, rewritten in V5.0.9727 — the score bar of each lane, one number the final gate, the live pre-order check and
 * the lane election all read.
 *
 * Until 9727 a lane's losing closes raised its bar for every new coin. 5.0.9724, 24 Dec: 15 in ten lanes' settings, but 50
 * in EXPRESS (21 closes) and 50 in MOONSHOT (26 closes); GENERIC_SCORE_FLOOR_8136 was the largest single refusal (1,063).
 * Each coin graded on its own next hour or more (17-18 Dec and 23-24 Dec exports, Mayhem left out), EXPRESS, 23-24 Dec:
 *     score under 0    480 coins,  66 reached +100 %,  8 reached +800 %
 *     0 to 15        4,380 coins, 470 reached +100 %, 48 reached +800 %
 *     15 to 30         878 coins,  91 reached +100 %,  5 reached +800 %
 *     30 to 50         418 coins,  46 reached +100 %,  4 reached +800 %
 *     50 to 75          77 coins,  16 reached +100 %,  1 reached +800 %
 *     75 and over       20 coins,   3 reached +100 %,  none +800 %; 18 of the 20 fell more than 30 %
 * The bar of 50 kept 97 coins and refused 6,156. The score is no proof that a coin runs, in either direction, so lowering
 * the bar adds no edge of its own: the coin's own chart, life, flow, cost and safety reads decide.
 */
object CanonicalEntryFloor7266 {

    /** 7243's mature boundary: the comparison the report prints, and the most the bot's own minimum may be. */
    const val MATURE_DEFAULT_FLOOR_7243 = 30.0

    /** Closes a 10-point bucket needs before it can move the target. */
    private const val LEARNED_MIN_SAMPLES = 15

    private const val FLOOR_MIN = 0.0
    private const val FLOOR_MAX = 60.0

    data class Resolution(
        val lane: String,
        val floor: Double,
        val waitFloor: Double,
        val bootstrap: Double,
        val learnedFloor: Double?,
        val closes: Int,
    ) {
        val compact: String
            get() = "lane=$lane floor=${"%.1f".format(floor)} wait=${"%.1f".format(waitFloor)} " +
                "boot=${"%.1f".format(bootstrap)} learned=${learnedFloor?.let { "%.0f".format(it) } ?: "-"} n=$closes"
    }

    private val lastByLane = ConcurrentHashMap<String, Resolution>()
    private val resolves = AtomicLong(0L)
    private val belowMature = AtomicLong(0L)
    private val aboveMature = AtomicLong(0L)

    // Closed score-band outcomes already include execution costs. Require supported positive net evidence.
    private fun learnedFloor(lane: String): Double? = try {
        var found: Double? = null
        var bucket = 0
        while (bucket <= 9) {
            val score = bucket * 10
            val n = ScoreExpectancyTracker.bucketSamples(lane, score)
            if (n >= LEARNED_MIN_SAMPLES) {
                val mean = ScoreExpectancyTracker.bucketMean(lane, score)
                if (EntryFloorEvidence8528.profitableNetBand(n, mean)) { found = score.toDouble(); break }
            }
            bucket++
        }
        found
    } catch (_: Throwable) { null }

    /**
     * V5.0.7267 — the learned floor alone, for lane scorers whose own minimum
     * score should follow the same evidence (MoonshotTraderAI). Null when the
     * lane has no 10-point bucket with enough profitable closes yet.
     */
    /**
     * V5.0.7378 — a lane is proven by its learned score band when the journal
     * cannot say. ScoreExpectancyTracker keeps its own store (paper and live
     * closes) and survives a journal clear; OracleTradeHistory7287 reads the
     * journal, so after the operator cleared it every meme lane read unproven and
     * the ~1000 paper trades behind PROJECT_SNIPER/CORE/QUALITY/MOONSHOT stopped
     * counting at the last live step. Proven here = a profitable 10-point bucket
     * with >= LEARNED_MIN_SAMPLES closes (the learned floor) and >= 20 closes in
     * the lane overall.
     */
    fun bandProvesLane7378(rawLane: String?): Boolean {
        val lane = rawLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return false
        if (learnedFloor(lane) == null) return false
        val n = try { (0..9).sumOf { ScoreExpectancyTracker.bucketSamples(lane, it * 10) } } catch (_: Throwable) { 0 }
        return n >= 20
    }

    fun learnedLaneFloor(rawLane: String?): Double? {
        val lane = rawLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
        return learnedFloor(lane)
    }

    /**
     * Pure (V5.0.9727): the score a coin must show in a lane. The bot's own minimum for every lane; a lane that has made
     * money at a lower score keeps that lower bar. A lane's past closes never raise it (owner: no coin is refused because
     * other coins lost). superseded: bootstrap + (target - bootstrap) x maturity + regime and damper raises.
     */
    internal fun ownBar9727(bootstrap: Double, learned: Double?): Double =
        EntryFloorEvidence8528.preserveProfitableBand(bootstrap, learned).coerceIn(FLOOR_MIN, FLOOR_MAX)

    /** How far above the bar a WAIT must score to be taken: one number for every lane (was 10, or 25 once a lane had lost). */
    internal const val WAIT_MARGIN_9727 = 10.0

    fun resolve(rawLane: String?): Resolution {
        val lane = CanonicalLaneIdentity6506.desk8392(rawLane).ifBlank { "STANDARD" }
        val bootstrap = try {
            LiveEntrySafetyHold.minLiveCandidateScore.takeIf { it.isFinite() } ?: 15.0
        } catch (_: Throwable) { 15.0 }.coerceIn(FLOOR_MIN, MATURE_DEFAULT_FLOOR_7243)
        // Apply the same configured bar before FDG, at FDG and before sending. A profitable
        // band of other mints cannot buy a lower floor for the next meme.
        val learned = if (lane in EdgeModel8537.LANES) null else learnedFloor(lane)
        val closes = try { LaneExpectancyDamper.sameModeCloses7265(lane) } catch (_: Throwable) { 0 }
        val floor = ownBar9727(bootstrap, learned)
        val r = Resolution(lane = lane, floor = floor, waitFloor = floor + WAIT_MARGIN_9727,
            bootstrap = bootstrap, learnedFloor = learned, closes = closes)
        lastByLane[lane] = r
        resolves.incrementAndGet()
        try {
            if (floor < MATURE_DEFAULT_FLOOR_7243 - 0.5) {
                belowMature.incrementAndGet()
                PipelineHealthCollector.labelInc("CANONICAL_FLOOR_FLUID_BELOW_MATURE_7266")
            } else if (floor > MATURE_DEFAULT_FLOOR_7243 + 0.5) {
                aboveMature.incrementAndGet()
                PipelineHealthCollector.labelInc("CANONICAL_FLOOR_FLUID_ABOVE_MATURE_7266")
            }
        } catch (_: Throwable) {}
        return r
    }

    fun statusLine(): String = try {
        val lanes = lastByLane.values.sortedBy { it.lane }
            .joinToString(" · ") { "${it.lane}=${"%.0f".format(it.floor)}/${"%.0f".format(it.waitFloor)}(n=${it.closes}${it.learnedFloor?.let { l -> " L${"%.0f".format(l)}" } ?: ""})" }
        "resolves=${resolves.get()} belowMature=${belowMature.get()} aboveMature=${aboveMature.get()} " +
            "mature=${"%.0f".format(MATURE_DEFAULT_FLOOR_7243)} " +
            (if (lanes.isBlank()) "lanes=none_yet" else lanes) +
            // V5.0.8136 — the one admission record's terminals (FLOOR / LIVE / PLAN), counted per reason.
            " " + CandidateAdmission8136.statusLine8136() + " " + NativeScoreFloor8528.statusLine()
    } catch (_: Throwable) { "CanonicalEntryFloor7266: unavailable" }
}
