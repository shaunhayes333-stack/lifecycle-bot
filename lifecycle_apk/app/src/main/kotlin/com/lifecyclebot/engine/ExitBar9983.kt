package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9983 §R515_A_LIVE_COINS_EXIT_BAR_IS_ITS_OWN — owner, 1 Jan 2027 04:39 (Brisbane), asked whether the exit score setting
 * should stay at 55 or go back to 58: "its all meant to be per coin and fluid as the hold developes".
 *
 * LifecycleStrategy's live verdict sold when the coin's exit score passed one setting for every coin (exitScoreThreshold, 55
 * to 58, moved by the advisors' earlier applies) plus the brain's global delta, and its side exits (bear fan, closes under
 * the 8 EMA, distribution, choppy range) at fixed scores 25 to 40. Now each live position's bar is read from its own exit
 * scores in this hold, the way CoinExit9452 reads its stop from its own closes: its usual score (the median of its own) plus
 * [K_9983] of its own score moves (the median change from one score to the next). A side exit needs its signal and a score
 * above its usual by one of its own moves. With fewer than five of its own scores, or scores that never move,
 * the score decides nothing; the coin's own lines (CoinExit9452) and the structural exits still do. Paper is unchanged.
 */
object ExitBar9983 {
    /** CoinExit9452's own multiple for a real move against a coin's own noise (SWING_K_9452). */
    const val K_9983 = 3.0
    private const val MIN_SCORES_9983 = 5
    private const val MAX_SCORES_9983 = 120
    private const val MAX_POSITIONS_9983 = 2_000

    private val scores = ConcurrentHashMap<String, ArrayDeque<Double>>()

    /** Pure: the score [k] of the coin's own moves above its own usual score, from its own earlier scores; null when they can't say. */
    fun bar9983(own: List<Double>, k: Double): Double? {
        val xs = own.filter { it.isFinite() }
        if (xs.size < MIN_SCORES_9983) return null
        val usual = median(xs)
        val moves = xs.zipWithNext { a, b -> kotlin.math.abs(b - a) }
        val move = median(moves)
        if (!(move > 0.0)) return null
        return usual + k * move
    }

    /** The position's own earlier scores in this hold (before [score]); [score] is then kept for the next read. */
    fun note9983(key: String, score: Double): List<Double> {
        if (scores.size >= MAX_POSITIONS_9983 && !scores.containsKey(key)) scores.keys.firstOrNull()?.let { scores.remove(it) }
        val q = scores.computeIfAbsent(key) { ArrayDeque() }
        return synchronized(q) {
            val before = q.toList()
            if (score.isFinite()) { q.addLast(score); while (q.size > MAX_SCORES_9983) q.removeFirst() }
            before
        }
    }

    private fun median(v: List<Double>): Double {
        if (v.isEmpty()) return Double.NaN
        val s = v.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
    }
}
