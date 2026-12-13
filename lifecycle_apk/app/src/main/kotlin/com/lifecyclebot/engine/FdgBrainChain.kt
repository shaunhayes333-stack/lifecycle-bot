package com.lifecyclebot.engine

/**
 * V5.0.6026 — FDG brain-chain agreeability layer.
 *
 * FDG should not be a pile of independent obstruction gates. This tiny brain-chain
 * reconciles the data path: lane/Toolkit score, UnifiedPolicyHead authority,
 * meta-cognition trust, orthogonal signal agreement, capital context,
 * common-sense mechanics, and AntiChoke state.
 *
 * Hard safety remains outside this class. A negative/common-sense objection is a
 * mechanic signal, not an outright obstruction unless the hard-safety layer already
 * blocked. When most of the chain agrees, a lone soft blocker should size-shape or
 * become a probe, not blind-block throughput.
 */
object FdgBrainChain {
    enum class Verdict { ALIGNED, CONFLICTED, BLOCKING }

    data class Report(
        val verdict: Verdict,
        val agreeVotes: Int,
        val disagreeVotes: Int,
        val score: Double,
        val reasons: List<String>,
        val softenSoftBlocks: Boolean,
        val sizeMultiplier: Double,
        val compoundingMultiplier: Double,
        val targetMode: String,
    ) {
        val compact: String
            get() = "verdict=$verdict target=$targetMode agree=$agreeVotes disagree=$disagreeVotes score=${"%.2f".format(score)} soften=$softenSoftBlocks size×${"%.2f".format(sizeMultiplier)} compound×${"%.2f".format(compoundingMultiplier)} reasons=${reasons.joinToString("|").take(220)}"
    }

    fun evaluate(
        lane: String,
        candidateScore: Double,
        laneScore: Double,
        policyAuthority: UnifiedPolicyHead.AuthorityTier,
        metaCogMult: Double,
        orthogonalAgreement: Double?,
        orthogonalComposite: Double?,
        cleanTrades: Int,
        cleanWinRate: Double,
        cleanPnlSol: Double,
        profitFactor: Double,
        commonSenseBlocked: Boolean,
        commonSenseReason: String?,
        antiChokeSoftening: Boolean,
        pricedSetup: Boolean = false,
    ): Report {
        val agree = mutableListOf<String>()
        val disagree = mutableListOf<String>()
        val raw = candidateScore.coerceIn(0.0, 100.0)
        val laneSig = laneScore.coerceIn(0.0, 100.0)

        if (laneSig >= raw + 8.0 && laneSig >= 35.0) agree += "lane_consensus:${laneSig.toInt()}gt_raw:${raw.toInt()}"
        else if (raw < 20.0 && laneSig < 25.0) disagree += "raw_and_lane_weak:${raw.toInt()}/${laneSig.toInt()}"

        // V5.0.7403 — authority tier is metadata, not directional evidence.
        // AUTHORITATIVE means trust the model opinion; it does not mean bullish.
        val policyMature7403 = policyAuthority in setOf(
            UnifiedPolicyHead.AuthorityTier.LEARNED,
            UnifiedPolicyHead.AuthorityTier.AUTHORITATIVE,
        )

        if (metaCogMult >= 1.02) agree += "metacog_trust:${"%.2f".format(metaCogMult)}"
        else if (metaCogMult <= 0.96) disagree += "metacog_damp:${"%.2f".format(metaCogMult)}"

        if (orthogonalAgreement != null && orthogonalAgreement in 0.0..1.0 &&
            orthogonalComposite != null && orthogonalComposite.isFinite()) {
            when {
                orthogonalAgreement >= 0.70 && orthogonalComposite >= -8.0 -> agree += "orthogonal_agree:${(orthogonalAgreement * 100).toInt()}"
                orthogonalAgreement < 0.45 && orthogonalComposite < -10.0 -> disagree += "orthogonal_conflict:${(orthogonalAgreement * 100).toInt()}"
            }
        }

        // The statistics cover the runtime book. They cannot cast a token vote or lift a refusal.
        // They can only cap capital after independent agreement and a priced, specific setup.
        val cleanPositive = pricedSetup && lane.isNotBlank() && cleanTrades >= 5 &&
            cleanPnlSol.isFinite() && cleanPnlSol > 0.0 && profitFactor.isFinite() &&
            profitFactor >= 1.0 && cleanWinRate in 0.0..100.0

        // Current FDG caller does not wire CommonSense here, so no free "clear" vote.
        if (commonSenseBlocked) disagree += "common_sense_blocked:" + commonSenseReason.orEmpty().take(48)

        // Anti-choke is throughput state, never directional alpha.
        if (antiChokeSoftening) {
            try { PipelineHealthCollector.labelInc("FDG_BRAIN_ANTICHOKE_NONVOTING_7403") } catch (_: Throwable) {}
        }

        val agreeVotes = agree.size
        val disagreeVotes = disagree.size
        val score = (agreeVotes.toDouble() - disagreeVotes.toDouble()) / (agreeVotes + disagreeVotes).coerceAtLeast(1).toDouble()
        val aligned = agreeVotes >= 3 && score >= 0.20
        val blocking = disagreeVotes >= 4 && score <= -0.35
        val verdict = when {
            blocking -> Verdict.BLOCKING
            aligned -> Verdict.ALIGNED
            else -> Verdict.CONFLICTED
        }
        val soften = verdict == Verdict.ALIGNED && disagreeVotes <= 2
        val targetMode = when {
            verdict == Verdict.BLOCKING -> "PROTECT"
            verdict == Verdict.CONFLICTED -> "LEARN_SMALL"
            cleanPositive && laneSig >= 55.0 && policyMature7403 -> "COMPOUND"
            cleanPositive && laneSig >= 45.0 -> "QUALITY_VOLUME"
            antiChokeSoftening -> "VOLUME_RECOVERY"
            else -> "NORMAL"
        }
        val compounding = when (targetMode) {
            "COMPOUND" -> if (profitFactor >= 1.15 || cleanPnlSol > 0.0 || cleanWinRate >= 50.0) 1.14 else 1.08
            "QUALITY_VOLUME" -> 1.07
            "VOLUME_RECOVERY" -> 1.0
            "LEARN_SMALL" -> 0.92
            "PROTECT" -> 0.70
            else -> 1.0
        }
        val baseSize = when (verdict) {
            Verdict.ALIGNED -> if (commonSenseBlocked) 0.72 else 1.0
            Verdict.CONFLICTED -> 0.55
            Verdict.BLOCKING -> 0.35
        }
        val size = (baseSize * compounding).coerceIn(0.25, 1.18)
        return Report(verdict, agreeVotes, disagreeVotes, score, agree + disagree, soften, size, compounding, targetMode)
    }

    fun statusLine(report: Report?): String = report?.compact ?: "fdg_brain_chain=unavailable"
}
