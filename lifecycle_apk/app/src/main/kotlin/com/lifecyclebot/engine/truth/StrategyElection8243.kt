package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.HandoffRoute8180
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.SpecialistMarketInputs8522
import com.lifecyclebot.engine.market.BuyerFlow8666
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8243 §THE_STRATEGY_WITH_THE_PROVEN_FORWARD_EDGE_OWNS_THE_TRADE.
 *
 * 8241 runner ledger: ZFROG +129,601% — natives MOONSHOT:Y:80, SHITCOIN:Y:37; CandidateAdmission8136 said
 * ADMIT:SPECIFIC_EDGE_PROVEN @SHITCOIN (IGNITION_5M n216 +15.8±10.2, SUPPORTED); the election handed the version to
 * MOONSHOT on native conviction (80 > 37), MOONSHOT's own admission was DATA_INCOMPLETE_DEFER, the FDG refused, and the
 * hand-off expired. 62 live ADMITs this session, 0 FDG allows: the lane that owned the candidate was never the lane
 * whose strategy had the proven forward edge.
 *
 * Every natively qualified lane is appraised with the SAME candidate-specific admission record it will face at the
 * FDG (CandidateAdmission8136: safety > specific negative > specific positive > lane priors). The owner election then
 * ranks in tiers, conviction only breaking ties inside a tier:
 *   1. lanes whose admission is a candidate-specific ADMIT (a SUPPORTED setup / cell / validated Cortex read clearing
 *      the round trip) — the best conservative net of cost first;
 *   2. lanes not yet judged (data deferral, generic prior, no record);
 *   3. lanes whose admission is a candidate-specific REFUSE — they would only end the version as FDG_REFUSED.
 * Nothing is bypassed: the elected lane still runs the full FDG, the live edge gate, sizing, risk and the buy door.
 * Pure ranking in [ownerOrder8243] / [bestStrategy8243]; the admission read is memoised per candidate generation.
 */
object StrategyElection8243 {

    /** One lane's candidate-specific admission read for the election. */
    data class Verdict8243(val lane: String, val terminal: CandidateAdmission8136.Terminal8136?, val specific: Boolean,
                           val netPct: Double, val setup: String?, val reason: String,
                           val entryWitness: Boolean = false,
                           val tokenNetAtSizedCost9553: Double? = null) {
        val provenAdmit: Boolean get() = terminal == CandidateAdmission8136.Terminal8136.ADMIT && specific
        val nativeAdmit: Boolean get() = terminal == CandidateAdmission8136.Terminal8136.ADMIT &&
            reason == "NATIVE_QUALIFIED_ADMIT_8259" && !setup.isNullOrBlank() && setup != "NO_TRIGGER" && netPct.isFinite() && netPct > 0.0
        val specificRefuse: Boolean get() = terminal == CandidateAdmission8136.Terminal8136.REFUSE && specific
    }

    private const val TIER_ADMIT = 0
    private const val TIER_UNJUDGED = 1
    private const val TIER_REFUSE = 2
    internal const val MEMO_MS_8243 = 5_000L
    private const val MAX_MEMO_8243 = 4_000

    internal fun ownMintElection(mint: String, lane: String): Boolean =
        mint.isNotBlank() && !HandoffRoute8180.deskIdentity8180(mint) && CanonicalLaneIdentity6506.desk8392(lane) in EdgeModel8537.LANES

    // One bounded entry per mint/lane/version/mode/policy. A fresh native score or newly
    // identified wallet can change a setup without advancing the provider revision.
    internal class Memo8243(
        val atMs: Long, val featureRevision: Long, val verdict: Verdict8243?,
        val laneScore: Double, val v3Score: Int?, val buyers: Long, val tape: Long, val risk: Int,
    ) {
        fun matches(nowMs: Long, revision: Long, ownMint: Boolean, score: Double, v3: Int?,
                    buyerRevision: Long, tapeRevision: Long, riskFingerprint: Int): Boolean =
            nowMs - atMs in 0L..MEMO_MS_8243 && featureRevision == revision && (!ownMint ||
                (laneScore.toBits() == score.toBits() && v3Score == v3 && buyers == buyerRevision &&
                    tape == tapeRevision && risk == riskFingerprint))
    }
    private val memos8243 = ConcurrentHashMap<String, Memo8243>()

    fun invalidateEvidence(mint: String) {
        val prefix8289 = "$mint|"  // V5.0.8289 — one prefix per call (the template allocated a string per memo key)
        memos8243.keys.removeIf { it.startsWith(prefix8289) }
    }

    /** Pure: the election tier of [v] (null = no read = unjudged). */
    fun tier8243(v: Verdict8243?): Int = when {
        v == null -> TIER_UNJUDGED
        v.provenAdmit -> TIER_ADMIT
        v.specificRefuse -> TIER_REFUSE
        else -> TIER_UNJUDGED
    }

    /** READY is a scheduling state. It must not hide a natively qualified,
     * independently admitted strategy before the edge ranking can inspect it. */
    internal fun contestLanes(ready: Set<String>, qualified: Set<String>, verdicts: Map<String, Verdict8243?>): Set<String> =
        ready + qualified.filter { verdicts[it]?.let { v -> v.provenAdmit || v.nativeAdmit } == true }

    /** Pure: the lane that owns the candidate — best tier, then (ADMIT tier) best net of cost, then conviction, then name. */
    fun ownerOrder8243(scores: Map<String, Double>, verdicts: Map<String, Verdict8243?>,
                       currentTokenScores9553: Map<String, Double> = scores): String? {
        if (scores.isEmpty()) return null
        fun v(l: String) = verdicts[l] ?: verdicts[l.uppercase()]
        fun net(l: String): Double = v(l)?.netPct?.takeIf { it.isFinite() } ?: Double.NEGATIVE_INFINITY
        return scores.keys.sortedWith(
            compareBy<String> { tier8243(v(it)) }
                .thenByDescending { tier8243(v(it)) != TIER_ADMIT && v(it)?.nativeAdmit == true }
                .thenByDescending { tier8243(v(it)) != TIER_ADMIT && v(it)?.let { candidate -> candidate.nativeAdmit && candidate.entryWitness } == true }
                .thenByDescending { v(it)?.tokenNetAtSizedCost9553?.takeIf(Double::isFinite) ?: Double.NEGATIVE_INFINITY }
                .thenByDescending { if (tier8243(v(it)) == TIER_ADMIT && v(it)?.tokenNetAtSizedCost9553 == null) net(it) else 0.0 }
                .thenByDescending { currentTokenScores9553[it]?.takeIf(Double::isFinite) ?: Double.NEGATIVE_INFINITY }
                .thenByDescending { scores[it] ?: Double.NEGATIVE_INFINITY }
                .thenBy { it },
        ).firstOrNull()
    }

    /** Pure: the best proven strategy among [verdicts] (highest finite net of cost), or null when no lane admits. */
    fun bestStrategy8243(verdicts: Collection<Verdict8243?>): Verdict8243? =
        verdicts.filterNotNull().filter { it.provenAdmit }
            .sortedWith(compareByDescending<Verdict8243> { it.netPct.takeIf { n -> n.isFinite() } ?: Double.NEGATIVE_INFINITY }.thenBy { it.lane })
            .firstOrNull()

    /** Pure: did the strategy election move ownership away from the conviction winner? */
    fun electedOverConviction8243(owner: String?, convictionWinner: String?): Boolean =
        owner != null && convictionWinner != null && !owner.equals(convictionWinner, true)

    /** The lane's candidate-specific admission read for this generation (memoised [MEMO_MS_8243]); null = no read. */
    private fun verdictFor8243(ts: TokenState, lane: String, candidateVersion: Long, nowMs: Long, laneScore: Double): Verdict8243? {
        val l = lane.trim().uppercase()
        val paper = FdgGate8365.paperContext8393() ?: com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()
        val key = "${ts.mint}|$l|$candidateVersion|$paper|${FdgGate8365.policyKey8393()}"
        val revision = FeatureRevision8283.revision8283(ts.mint)
        val ownMint = ownMintElection(ts.mint, l)
        val v3 = ts.lastV3Score
        val buyers = if (ownMint) BuyerFlow8666.revision9302(ts.mint) else 0L
        val tape = if (ownMint) TradeTape8100.revision9302(ts.mint) else 0L
        val risk = if (ownMint) SpecialistMarketInputs8522.riskFingerprint8522(ts) else 0
        memos8243[key]?.takeIf { it.matches(nowMs, revision, ownMint, laneScore, v3, buyers, tape, risk) }
            ?.let { return it.verdict }
        // V5.0.9727 — on the lane's own score of this coin (superseded: assess8136 with no score, which cannot admit a native setup).
        val d = try { CandidateAdmission8136.assessOnLaneScore9727(ts, l, laneScore, nowMs, candidateVersion) } catch (_: Throwable) { null }
        val v = d?.let { Verdict8243(l, it.terminal, it.specific, it.expectedNetPct, it.chosenSetup, it.reason,
            it.nativePhaseWitness8528 || it.strategyClockWitness8535, it.tokenNetAtSizedCost9553) }
        if (memos8243.size > MAX_MEMO_8243) memos8243.entries.removeIf { nowMs - it.value.atMs > MEMO_MS_8243 }
        // A lookup spanning a new observation cannot label the previous answer with that observation.
        if (!ownMint || (v != null && revision == FeatureRevision8283.revision8283(ts.mint) &&
                v3 == ts.lastV3Score && buyers == BuyerFlow8666.revision9302(ts.mint) &&
                tape == TradeTape8100.revision9302(ts.mint) && risk == SpecialistMarketInputs8522.riskFingerprint8522(ts))) {
            memos8243[key] = Memo8243(nowMs, revision, v, laneScore, v3, buyers, tape, risk)
        }
        if (v?.provenAdmit == true) try { com.lifecyclebot.engine.SpecialistElection8136.noteStrategyAdmit8243(ts.mint, l) } catch (_: Throwable) {}
        return v
    }

    /** The election's verdict map for [lanes] (one memoised admission read per lane). [scores]: each lane's own score of this coin, by upper-case lane. */
    fun verdictsFor8243(ts: TokenState, lanes: Collection<String>, candidateVersion: Long, nowMs: Long = System.currentTimeMillis(),
                        scores: Map<String, Double> = emptyMap()): Map<String, Verdict8243?> =
        lanes.associate { it.uppercase() to verdictFor8243(ts, it, candidateVersion, nowMs, scores[it.uppercase()] ?: Double.NaN) }

    /** Counts a strategy-elected owner (and the demoted conviction winner) for the pipeline health report. */
    fun noteElection8243(owner: String?, convictionWinner: String?, verdicts: Map<String, Verdict8243?>) {
        try {
            if (electedOverConviction8243(owner, convictionWinner)) {
                PipelineHealthCollector.labelInc("STRATEGY_ELECTED_OVER_CONVICTION_8243")
                PipelineHealthCollector.labelInc("STRATEGY_ELECTED_OVER_CONVICTION_8243_${owner}_OVER_$convictionWinner")
                if (verdicts[convictionWinner?.uppercase()]?.specificRefuse == true) PipelineHealthCollector.labelInc("STRATEGY_REFUSING_LANE_DEMOTED_8243_$convictionWinner")
            }
            if (owner != null && verdicts[owner.uppercase()]?.provenAdmit == true) PipelineHealthCollector.labelInc("STRATEGY_OWNER_PROVEN_ADMIT_8243_$owner")
        } catch (_: Throwable) {}
    }

    fun statusLine8243(): String = "memo=${memos8243.size}"
}
