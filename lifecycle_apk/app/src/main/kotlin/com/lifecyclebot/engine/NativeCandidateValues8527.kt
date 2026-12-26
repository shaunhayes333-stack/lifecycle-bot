package com.lifecyclebot.engine

import com.lifecyclebot.data.CandidateDecision

/** Transfer the executing desk's observations, not maxima borrowed from a different strategy.
 * Admission floors and inverse selection priority are decisions, not confidence or expected return.
 * This helper never grants BUY, removes a veto, or changes the observed EdgeOptimizer/strategy metadata. */
internal object NativeCandidateValues8527 {
    private fun observed8527(value: Double): Double = value.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 0.0

    fun apply8527(base: CandidateDecision, nativeScore: Double, nativeConfidence: Double): CandidateDecision =
        base.copy(entryScore = observed8527(nativeScore), aiConfidence = observed8527(nativeConfidence))

    /**
     * V5.0.8651 — CORE compares voters on the same 0..100 scale. MOONSHOT scores to 150;
     * its clipped `Opinion.score=100` used to outrank a 90/100 specialist even when
     * MOONSHOT had only 105/150 (70%) conviction. The ensemble then inherited
     * 100 instead of 70, mis-ranking both CORE ownership and its forecast input.
     */
    fun coreScorePct8651(opinion: SpecialistBrainBridge7542.Opinion): Double =
        (opinion.rawScore8535.toDouble() * 100.0 / opinion.scaleMax8535.coerceAtLeast(100)).coerceIn(0.0, 100.0)

    fun coreRank8651(opinion: SpecialistBrainBridge7542.Opinion): Double =
        maxOf(coreScorePct8651(opinion), opinion.confidence.toDouble().coerceIn(0.0, 100.0))

    /** A missing buy-pressure observation (the bridge's default 50%) never qualifies the CORE fallback. */
    fun coreFallback8651(qualifiedSpecialists: Int, v3Score: Int, v3Confidence: Int,
                         observedBuyPressurePct: Double?, liquidityUsd: Double, safetyBlocked: Boolean): Boolean =
        qualifiedSpecialists == 0 && v3Score >= 40 && v3Confidence >= 45 &&
            observedBuyPressurePct != null && observedBuyPressurePct.isFinite() && observedBuyPressurePct >= 50.0 &&
            liquidityUsd.isFinite() && liquidityUsd > 0.0 && !safetyBlocked

    // A small lane ballot. Preserve encounter order on ties, including below the
    // top four where a fired setup may still be inherited. No rank needed for a singleton.
    inline fun sortCoreVoters(voters: ArrayList<SpecialistBrainBridge7542.Opinion>,
                              rank: (SpecialistBrainBridge7542.Opinion) -> Double): DoubleArray? {
        if (voters.size < 2) return null
        val ranks = DoubleArray(voters.size)
        for (i in voters.indices) {
            val voter = voters[i]
            val value = rank(voter)
            var j = i
            while (j > 0 && ranks[j - 1].compareTo(value) < 0) {
                ranks[j] = ranks[j - 1]
                voters[j] = voters[j - 1]
                j--
            }
            voters[j] = voter
            ranks[j] = value
        }
        return ranks
    }

    fun coreTools(voters: List<SpecialistBrainBridge7542.Opinion>): Set<String> {
        if (voters.isEmpty()) return setOf("CORE_ENSEMBLE")
        val tools = LinkedHashSet<String>()
        for (i in 0 until minOf(4, voters.size)) tools.addAll(voters[i].tools)
        tools.add("CORE_ENSEMBLE")
        return tools
    }

    /** Keep the existing ensemble's voters; average the normalized score and actual confidence independently. */
    fun coreEnsemble8527(voters: List<SpecialistBrainBridge7542.Opinion>, fallbackScore: Int,
                         fallbackConfidence: Int): Pair<Int, Int> {
        val n = minOf(4, voters.size)
        var scoreSum = 0.0
        var confidenceSum = 0.0
        for (i in 0 until n) {
            val voter = voters[i]
            scoreSum += coreScorePct8651(voter)
            confidenceSum += voter.confidence
        }
        val score = if (n == 0) fallbackScore else (scoreSum / n).toInt()
        val confidence = if (n == 0) fallbackConfidence else (confidenceSum / n).toInt()
        return score.coerceIn(0, 100) to confidence.coerceIn(0, 100)
    }
}
