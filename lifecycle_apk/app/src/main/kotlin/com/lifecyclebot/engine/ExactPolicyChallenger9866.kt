package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450

/**
 * Exact terminal feature learner; same six-input logistic update as the incumbent.
 * Separate per-mode SQLite book, no serving read, no veto or trade dependency.
 * Every update and its terminal receipt are one transaction on the existing retry worker.
 */
internal object ExactPolicyChallenger9866 {
    const val CONSUMER = "UnifiedPolicyExact9866"
    enum class Delivery { APPLIED, DUPLICATE, RETRY, EXCLUDED }
    data class Receipt(val delivery: Delivery, val reason: String = "")

    /** Caller already owns canonical exact economic proof and eligibility. Missing
     * original predictions are not estimated. Historical inputs cannot be relabelled. */
    @Synchronized fun deliver(env: CanonicalFinalizedTradeBus6464.Envelope): Receipt {
        if (!env.learningEligible || !env.terminal || env.tradeId.isBlank() || !env.realizedReturnPct.isFinite())
            return Receipt(Delivery.EXCLUDED,"EXACT_POLICY_TERMINAL_INELIGIBLE_9866")
        val mode=env.mode.uppercase()
        if(mode!="PAPER" && mode!="LIVE") return Receipt(Delivery.EXCLUDED,"EXACT_POLICY_NON_TRADING_MODE_9866")
        val stamp=ForecastEntryCredit9553.fromTerminal(env)
        val vector=stamp?.policySignals9866
        if(vector==null) {
            if(stamp==null && System.currentTimeMillis()-env.atMs in 0L..120_000L &&
                EntryStrategySnapshot6450.snapshot(env.positionId)==null)
                return Receipt(Delivery.RETRY)
            return Receipt(Delivery.EXCLUDED,"EXACT_POLICY_ORIGINAL_VECTOR_UNAVAILABLE_9866")
        }
        if(!LearningPersistence.ready()) return Receipt(Delivery.RETRY)
        CanonicalFinalizedTradeBus6464.noteExactPolicyWrite9866()
        val key="UNIFIED_POLICY_EXACT_9866|$mode"
        val receipt="UNIFIED_POLICY_EXACT_RECEIPT_9866|${env.tradeId}"
        if(LearningPersistence.receiptCommitted8818(receipt)) return Receipt(Delivery.DUPLICATE)
        val raw=LearningPersistence.load(key)
        if(LearningPersistence.readFailed8086(key)) return Receipt(Delivery.RETRY)
        val next=ExactPolicyBook9866.decode(raw) ?: return Receipt(Delivery.RETRY)
        val lane=stamp?.lane?.trim()?.uppercase() ?: return Receipt(Delivery.EXCLUDED,"EXACT_POLICY_ORIGINAL_VECTOR_UNAVAILABLE_9866")
        if(!next.update(lane,vector,env.realizedReturnPct,StrategyTelemetry.LEARNABLE_GAIN_CEILING_PCT_7349))
            return Receipt(Delivery.EXCLUDED,"EXACT_POLICY_VECTOR_OR_LANE_INVALID_9866")
        return when(LearningPersistence.commitOnce8090(receipt,mapOf(key to next.encode()))) {
            LearningPersistence.Commit8090.COMMITTED -> {
                try { PipelineHealthCollector.labelInc("EXACT_POLICY_CHALLENGER_APPLIED_9866_$mode") } catch (_:Throwable) {}
                Receipt(Delivery.APPLIED)
            }
            LearningPersistence.Commit8090.ALREADY_COMMITTED -> Receipt(Delivery.DUPLICATE)
            LearningPersistence.Commit8090.RETRY -> Receipt(Delivery.RETRY)
        }
    }
}
