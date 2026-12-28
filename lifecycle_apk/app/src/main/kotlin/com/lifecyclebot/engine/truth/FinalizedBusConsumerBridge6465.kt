package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6465 §P0-#2 — CONSUMER BRIDGE for CanonicalFinalizedTradeBus6464.
 *
 * V5.0.6697 — learning exclusion is no longer reported as a successful
 * consumer mutation. Learning-ineligible/quarantined envelopes are explicitly
 * marked EXCLUDED on the canonical bus and return false; the bus treats that as
 * terminal exclusion rather than retry/failure. Dashboard remains non-learning
 * and still receives the exact canonical terminal event.
 *
 * V5.0.6699 — exact terminal proof is restart-safe. Persisted finality rows may
 * recover from the durable typed economic sidecar when the volatile 6635 map
 * was lost to process death. Missing proof is logged once per consumer/event;
 * old permanently-unprovable rows are terminally excluded instead of retried
 * forever.
 */
object FinalizedBusConsumerBridge6465 {

    private val delivered = AtomicLong(0L)
    private val refused = AtomicLong(0L)
    private val excluded = AtomicLong(0L)
    private val exactEventPendingLogged6699 = ConcurrentHashMap.newKeySet<String>()
    private const val EXACT_EVENT_GRACE_MS_6699 = 120_000L

    fun deliver(consumer: String, env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        // V5.0.6713 — canonical terminal publication owns FINALIZE. This is
        // independent of learner eligibility: a position can be economically
        // finalized while deliberately excluded from training.
        try {
            SpecialistCausalFunnel6625.latestUnfinalizedOpenKey6713(env.mint, env.lane)?.let { key ->
                SpecialistCausalFunnel6625.stamp6625(key, SpecialistCausalFunnel6625.Stage.FINALIZE, "CANONICAL_TERMINAL_6464")
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_FINALIZE_CANONICAL_6713_${env.lane.uppercase().take(24)}")
            }
        } catch (_: Throwable) {}

        // Learning purity metadata applies only to actual learning consumers.
        // Dashboard must still observe the same canonical terminal cohort.
        if (!env.learningEligible && consumer !in NON_LEARNING_CONSUMERS) {
            try {
                CanonicalFinalizedTradeBus6464.exclude(
                    consumer, env.tradeId,
                    "LEARNING_INELIGIBLE:${env.learningEligibilityReason}",
                )
                excluded.incrementAndGet()
                releaseExcludedBinding7809(consumer, env)
                PipelineHealthCollector.labelInc("FINALIZED_LEARNING_INELIGIBLE_EXCLUDED_6697")
                ForensicLogger.lifecycle(
                    "FINALIZED_LEARNING_INELIGIBLE_EXCLUDED_6697",
                    "consumer=$consumer positionId=${env.positionId} mint=${env.mint.take(10)} reason=${env.learningEligibilityReason.take(120)}",
                )
            } catch (_: Throwable) {}
            return false
        }

        if (consumer == PaperCorrespondence9018.CONSUMER_9864) {
            PaperCorrespondence9018.earlyExclusion9864(env)?.let { reason ->
                CanonicalFinalizedTradeBus6464.exclude(consumer, env.tradeId, reason)
                excluded.incrementAndGet()
                return false
            }
        }

        // Paper analytics and learning share the same exact committed event
        // cohort. Dashboard is intentionally included: it must not race ahead
        // and display a WR that the learners cannot consume.
        if (env.mode.equals("paper", true) || env.economicEventId.isNotBlank()) {
            val proof6699 = try {
                CanonicalTerminalProof6699.resolve(env.positionId, env.economicEventId)
            } catch (_: Throwable) { null }
            val pendingKey6699 = "$consumer|${env.tradeId}|${env.economicEventId}"
            if (proof6699 == null) {
                val ageMs6699 = (System.currentTimeMillis() - env.atMs).coerceAtLeast(0L)
                if (ageMs6699 > EXACT_EVENT_GRACE_MS_6699) {
                    try {
                        CanonicalFinalizedTradeBus6464.exclude(
                            consumer,
                            env.tradeId,
                            "UNPROVABLE_EXACT_TERMINAL_ECONOMICS_6699",
                        )
                        excluded.incrementAndGet()
                        releaseExcludedBinding7809(consumer, env)
                        // V5.0.7489 — exclusion is terminal on the canonical bus,
                        // so this pending-log identity is no longer needed after
                        // the exclusion is recorded. Keep the key only during the
                        // grace/retry window where exact proof can still arrive.
                        exactEventPendingLogged6699.remove(pendingKey6699)
                        PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_UNPROVABLE_EXCLUDED_6699")
                        PipelineHealthCollector.labelInc("FINALIZED_PENDING_IDENTITY_RELEASED_7489")
                        ForensicLogger.lifecycle(
                            "FINALIZED_CONSUMER_UNPROVABLE_EXCLUDED_6699",
                            "consumer=$consumer positionId=${env.positionId} economicEventId=${env.economicEventId.take(40)} ageMs=$ageMs6699 action=terminal_exclusion_release_pending_identity",
                        )
                    } catch (_: Throwable) {}
                    return false
                }
                if (exactEventPendingLogged6699.add(pendingKey6699)) {
                    try {
                        PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_EXACT_EVENT_PENDING_6651")
                        ForensicLogger.lifecycle(
                            "FINALIZED_CONSUMER_EXACT_EVENT_PENDING_6651",
                            "consumer=$consumer positionId=${env.positionId} economicEventId=${env.economicEventId.take(40)} ageMs=$ageMs6699 action=no_mutation_retry_bounded",
                        )
                    } catch (_: Throwable) {}
                }
                return false
            }
            exactEventPendingLogged6699.remove(pendingKey6699)
        }

        // V5.0.8164 — a close settled before the last RESET ALL LEARNING is history, not education for this run.
        if (consumer !in NON_LEARNING_CONSUMERS && LearningEpoch8164.preEpoch8164(env.atMs)) {
            try {
                CanonicalFinalizedTradeBus6464.exclude(consumer, env.tradeId, "PRE_LEARNING_RESET_EPOCH_8164")
                excluded.incrementAndGet()
                releaseExcludedBinding7809(consumer, env)
                PipelineHealthCollector.labelInc("FINALIZED_PRE_RESET_EPOCH_EXCLUDED_8164")
            } catch (_: Throwable) {}
            return false
        }

        // V5.0.8219 — a quarantined pre-7032 contaminated partial is a TERMINAL learning exclusion, not a failed delivery.
        // 8218: RewardPurity returned false for it -> FINALIZED_BUS_CONSUMER_DELIVERY_FAILED_RewardPurity_6465=236 retries for
        // a handful of trades, every cycle. Excluded once, durably, for every learning consumer; never ACKed as learned.
        if (consumer !in NON_LEARNING_CONSUMERS &&
            (try { ContaminatedPartialQuarantine7032.isContaminated(env.positionId) } catch (_: Throwable) { false })
        ) {
            try {
                CanonicalFinalizedTradeBus6464.exclude(consumer, env.tradeId, "CONTAMINATED_PARTIAL_7032")
                excluded.incrementAndGet()
                releaseExcludedBinding7809(consumer, env)
                PipelineHealthCollector.labelInc("FINALIZED_BUS_EXCLUDED_CONTAMINATED_8219")
            } catch (_: Throwable) {}
            return false
        }
        if (consumer !in NON_LEARNING_CONSUMERS &&
            LearningQuarantineGate6470.shouldDropForLearning(positionId = env.positionId, mint = env.mint)
        ) {
            val reason = try {
                LearningQuarantineGate6470.quarantineReason(env.positionId, env.mint) ?: "LEARNING_QUARANTINE"
            } catch (_: Throwable) { "LEARNING_QUARANTINE" }
            try {
                CanonicalFinalizedTradeBus6464.exclude(consumer, env.tradeId, reason)
                excluded.incrementAndGet()
                releaseExcludedBinding7809(consumer, env)
                PipelineHealthCollector.labelInc("LEARNING_QUARANTINE_EXCLUDED_NO_MUTATION_6697")
            } catch (_: Throwable) {}
            return false
        }

        val ok = com.lifecyclebot.engine.LearningEnvironment7835.withMode(env.mode, canonical = true) {
          when (consumer) {
            "KillSwitch7835" -> com.lifecyclebot.engine.KillSwitch.recordCanonical7835(env)
            "RewardPurity"       -> deliverToRewardPurity(env)
            "LearnerRewardBridge" -> deliverToLearnerRewardBridge(env)
            "LosingStreakReflex"  -> deliverToLosingStreakReflex(env)
            "GrowthRewardShaper"  -> deliverToGrowthRewardShaper(env)
            "TacticSwitcher"      -> deliverToTacticSwitcher(env)
            "Governor"            -> deliverToGovernor(env)
            "CapitalCreed"        -> deliverToCapitalCreed(env)
            "EVEstimator"         -> deliverToEvEstimator(env)
            "AatePolicyReward"    -> deliverToAatePolicyReward(env)
            "StrategyHypothesisEngine" -> deliverToStrategyHypothesis(env)
            "CostLedger7962" -> CostLedger7962.onLiveFinalized(env)
            "CortexExit7897" -> com.lifecyclebot.engine.cortex.CortexExit7897.onCanonicalClose8082(env)
            "CortexOutcome7885" -> deliverToCortexOutcome7885(env)
            "V4TradeLesson8492" -> com.lifecyclebot.v4.meta.TradeLessonRecorder.onCanonicalMeme8492(env)
            "LiveWinDNAStore" -> com.lifecyclebot.engine.LiveWinDNAStore.recordCanonical8417(env)
            "AdaptiveLearningEngine8527" -> deliverToAdaptive8527(env)
            "CopyTrade9311" -> deliverToCopy9311(env)
            "ModeLearning9465" -> deliverToMode9465(env)
            PaperCorrespondence9018.CONSUMER_9864 -> deliverToPaperCorrespondence9864(env)
            com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER -> deliverToExactPolicy9866(env)
            "ExactStrategyPerformance7429" -> deliverToExactStrategyPerformance7429(env)
            "MemeCausalLearning6568" -> deliverToMemeCausalLearning6568(env)
            "ForwardOutcomeModel" -> deliverToForwardOutcomeModel6696(env)
            "UnifiedExitPolicyHead" -> deliverToUnifiedExitPolicyHead6696(env)
            "CausalFeedback6715"  -> deliverToCausalFeedback6715(env)
            "SuperIntelligenceCalibration7636" -> deliverToSuperIntelligenceCalibration7636(env)
            "QuantMetrics7665" -> deliverToQuantMetrics7665(env)
            "Dashboard"           -> deliverToDashboard(env)
            "OperatorFingerprint7074" -> deliverToOperatorFingerprint7074(env)
            else -> false
          }
        }
        if (ok) delivered.incrementAndGet() else refused.incrementAndGet()
        // Correspondence owns its exact seal/confirmed-missing decision. Do not allocate another
        // per-ID refusal streak for its already bounded canonical retry.
        if (consumer != PaperCorrespondence9018.CONSUMER_9864 && consumer != com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER)
            retireIfPermanentlyRefused7169(consumer, env, ok)
        // V5.0.7154 — per-consumer tallies the report can actually print.
        // The operator's snapshot said only "delivered=400 refused=522", which
        // names no consumer and no cause; the per-consumer labels below have
        // existed all along but sit in the unprinted tail of ~1900 counters,
        // so in practice nobody has ever seen which learner is refusing.
        try {
            (if (ok) deliveredBy7154 else refusedBy7154)
                .computeIfAbsent(consumer) { java.util.concurrent.atomic.AtomicLong(0L) }
                .incrementAndGet()
            PipelineHealthCollector.labelInc(
                if (ok) "FINALIZED_CONSUMER_DELIVERED_${consumer}_6465"
                else "FINALIZED_CONSUMER_REFUSED_${consumer}_6465"
            )
        } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.7169 — attribution is a fact about a trade, so it happens once per
     * trade however many times the envelope is redelivered. Bounded: the book
     * holds hundreds of closes, not thousands, and if the cap is ever reached
     * the worst case is one extra attribution pass, never a stuck consumer.
     */
    private val attributionApplied7169 = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun firstAttribution7169(tradeId: String): Boolean {
        if (tradeId.isBlank()) return true
        if (attributionApplied7169.size > 8192) attributionApplied7169.clear()
        return attributionApplied7169.putIfAbsent(tradeId, true) == null
    }

    /**
     * V5.0.7169 §A REFUSAL REPEATED IS A VERDICT, NOT A TRANSIENT.
     *
     * deliverOne6734 only acks on success, and redeliverPending6486 re-walks
     * every unacked envelope against every consumer on every economic commit.
     * That is the right shape for a learner waiting on durability — and the
     * wrong shape for one that has already decided. MemeCausalLearning6568
     * refuses a close whose positionId has no entry snapshot; the snapshot is
     * written once, at entry, so it will never appear. That row is retried
     * for the life of the process.
     *
     * The operator's 5.0.7166 pays for it twice: 521 refusals against 368
     * deliveries, and a redelivery sweep that is 329 envelopes x 16 consumers
     * per commit, on a device already reporting workerTimeout=57 and a
     * 29,590 ms worst cycle.
     *
     * After three identical refusals the bus is told so explicitly. Exclusion
     * is the mechanism the bridge already uses for a row a consumer will
     * never take (learning-ineligible, quarantined), it is reported in the
     * audit's excluded= column rather than hidden, and deliverOne6734 skips
     * excluded rows — so the sweep shrinks to the envelopes still genuinely
     * waiting. The consumer keeps its verdict; it just stops being asked.
     */
    private const val REFUSALS_BEFORE_RETIRE_7169 = 3
    private val refusalStreak7169 =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()

    private fun retireIfPermanentlyRefused7169(
        consumer: String,
        env: CanonicalFinalizedTradeBus6464.Envelope,
        ok: Boolean,
    ) {
        try {
            val key = "$consumer|${env.tradeId}"
            if (ok) { refusalStreak7169.remove(key); return }
            if (env.tradeId.isBlank()) return
            val n = refusalStreak7169
                .computeIfAbsent(key) { java.util.concurrent.atomic.AtomicInteger(0) }
                .incrementAndGet()
            if (n < REFUSALS_BEFORE_RETIRE_7169) return
            // A temporary dependency failure is not a permanent exclusion.
            // Only legacy entry-bound learners with no immutable entry can be retired.
            if (consumer !in setOf("MemeCausalLearning6568", "UnifiedExitPolicyHead", "LiveWinDNAStore", "V4TradeLesson8492") ||
                EntryStrategySnapshot6450.snapshot(env.positionId) != null ||
                System.currentTimeMillis() - env.atMs < EXACT_EVENT_GRACE_MS_6699) return
            CanonicalFinalizedTradeBus6464.exclude(
                consumer, env.tradeId, "CONSUMER_REFUSED_${n}_TIMES_7169",
            )
            excluded.incrementAndGet()
            refusalStreak7169.remove(key)
            // V5.0.8308 — a retirement is never silent: counted per consumer and cause, printed in statusLine.
            retiredBy8308.computeIfAbsent("$consumer:${retireCause8308(env)}") { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
            PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_RETIRED_AFTER_REFUSALS_7169")
            PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_RETIRED_7169_$consumer")
            ForensicLogger.lifecycle(
                "FINALIZED_CONSUMER_RETIRED_AFTER_REFUSALS_7169",
                "consumer=$consumer tradeId=${env.tradeId.take(24)} mint=${env.mint.take(10)} " +
                    "lane=${env.lane} refusals=$n action=stop_redelivering",
            )
        } catch (_: Throwable) {}
    }

    /** V5.0.8308 — retired (consumer:cause) -> count; printed in [statusLine]. */
    private val retiredBy8308 =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /** V5.0.8308 — why a position-bound learner could never take this close (the retire branch requires no entry snapshot). */
    internal fun retireCause8308(env: CanonicalFinalizedTradeBus6464.Envelope): String {
        val elsewhere = try { EntryStrategySnapshot6450.mintHasAnySnapshot7164(env.mint) } catch (_: Throwable) { null }
        val recovered = env.lane.uppercase().contains("RECOVER") || env.entrySource.uppercase().contains("RECOVER")
        return when {
            recovered -> "NO_ENTRY_SNAPSHOT_RECOVERED_INVENTORY"
            elsewhere != null -> "NO_ENTRY_SNAPSHOT_KEYED_ELSEWHERE"
            else -> "NO_ENTRY_SNAPSHOT"
        }
    }

    private val deliveredBy7154 =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val refusedBy7154 =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /**
     * V5.0.7154 §A THROW AND A DECLINE ARE NOT THE SAME ANSWER.
     *
     * Every one of the fifteen delivery handlers ended `catch (_: Throwable)
     * { false }`. A learner that crashed and a learner that legitimately said
     * "not mine" therefore produced the identical outcome, and both landed in
     * one `refused` total. On the operator's 5.0.7145 device that total is
     * 522 against 400 delivered — more than half of every finalized trade
     * failing to reach a learner, with no way to tell a bug from a policy.
     *
     * Swallowing the throwable also destroyed the one thing that would have
     * identified the handler, since the dispatch is a `when` over a string
     * and the stack was the only evidence of which arm ran. This records the
     * exception type and the first com.lifecyclebot frame — enough to name
     * the handler and the line — and still returns false, so behaviour is
     * unchanged and only the silence is removed.
     */
    private fun threw7154(t: Throwable): Boolean {
        try {
            val frame = t.stackTrace.firstOrNull { it.className.startsWith("com.lifecyclebot") }
            val at = frame?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: "unknown"
            PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_THREW_7154")
            PipelineHealthCollector.labelInc("FINALIZED_CONSUMER_THREW_7154|$at".take(60))
            ForensicLogger.lifecycle(
                "FINALIZED_CONSUMER_THREW_7154",
                "error=${t.javaClass.simpleName} msg=${t.message?.take(140)} at=$at " +
                    "action=counted_as_refused_but_it_is_a_crash",
            )
        } catch (_: Throwable) {}
        return false
    }

    /** Consumers that are NOT learning targets — quarantine does not gate them. */
    private val NON_LEARNING_CONSUMERS = setOf("Dashboard", "CausalFeedback6715", "KillSwitch7835")

    /**
     * V5.0.8198 — the Cortex OutcomeTruth close delivery. ACK only on a durable, replay-safe outcome: the receiver
     * gates on an in-transaction receipt (graded state + per-trade receipt commit together), peeks the entry read
     * until the grade is applied, and answers RETRY (unacked, redelivered) when the store refuses the checkpoint.
     * A throw inside the delivery is caught by deliverOne6734 and retried on the consumer backoff path like any
     * other consumer — never silently dropped the way the old direct publish call was.
     */
    private fun deliverToAdaptive8527(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        val reason = com.lifecyclebot.engine.AdaptiveLearningEngine.terminalExclusion8527(env)
        if (reason != null) {
            CanonicalFinalizedTradeBus6464.exclude("AdaptiveLearningEngine8527", env.tradeId, reason)
            return false
        }
        return com.lifecyclebot.engine.AdaptiveLearningEngine.onCanonicalTerminal8527(env)
    }

    /** V5.0.9465 — the original entry must remain available until this canonical consumer ACKs or excludes. */
    internal fun deliverToMode9465(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        // Defensive boundary for direct delivery: only the existing canonical retry worker may do book I/O.
        if (!CanonicalFinalizedTradeBus6464.modeLearningWorkerEligible9465()) return false
        val terminalReason = com.lifecyclebot.engine.ModeLearning.terminalExclusion9465(env)
        if (terminalReason != null) {
            CanonicalFinalizedTradeBus6464.exclude("ModeLearning9465", env.tradeId, terminalReason)
            return false
        }
        val entry = EntryStrategySnapshot6450.snapshot(env.positionId)
        if (entry == null) {
            if (System.currentTimeMillis() - env.atMs > EXACT_EVENT_GRACE_MS_6699)
                CanonicalFinalizedTradeBus6464.exclude("ModeLearning9465", env.tradeId, "MODE_NO_FROZEN_ENTRY_9465")
            return false
        }
        val entryReason = com.lifecyclebot.engine.ModeLearning.entryExclusion9465(env, entry)
        if (entryReason != null) {
            CanonicalFinalizedTradeBus6464.exclude("ModeLearning9465", env.tradeId, entryReason)
            return false
        }
        // A retained cold backlog cannot rewrite the whole book thousands of times in one worker pass.
        // Budget/pressure is pending, never an exclusion or an ACK; the existing retry owns the next attempt.
        if (!CanonicalFinalizedTradeBus6464.reserveModeBookAttempt9465()) return false
        return com.lifecyclebot.engine.ModeLearning.onCanonicalTerminal9465(env)
    }

    /** Superseded by V5.0.9311: the Executor's mutable-position/per-sale hook is now an exact terminal consumer. */
    private fun deliverToCopy9311(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        val entry = EntryStrategySnapshot6450.snapshot(env.positionId)
        if (entry == null) {
            if (System.currentTimeMillis() - env.atMs > EXACT_EVENT_GRACE_MS_6699)
                CanonicalFinalizedTradeBus6464.exclude("CopyTrade9311", env.tradeId, "NO_IMMUTABLE_COPY_ENTRY_9311")
            return false
        }
        if (entry.copyEntry9311 == null) {
            CanonicalFinalizedTradeBus6464.exclude("CopyTrade9311", env.tradeId, "NO_COPY_SIGNAL_AT_ENTRY_9311")
            return false
        }
        val engine = try { com.lifecyclebot.engine.BotService.instance?.copyTradeEngine } catch (_: Throwable) { null }
            ?: return false
        val result = engine.onCanonicalFinalized9311(env, entry)
        return when (result) {
            com.lifecyclebot.engine.CopyOutcomeLedger9311.Result.APPLIED,
            com.lifecyclebot.engine.CopyOutcomeLedger9311.Result.DUPLICATE -> true
            com.lifecyclebot.engine.CopyOutcomeLedger9311.Result.RETRY -> false
            else -> {
                CanonicalFinalizedTradeBus6464.exclude("CopyTrade9311", env.tradeId, "COPY_OUTCOME_${result.name}_9311")
                false
            }
        }
    }

    private fun deliverToPaperCorrespondence9864(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        CanonicalFinalizedTradeBus6464.notePaperCorrespondenceWriteAttempt9864()
        val receipt = PaperCorrespondence9018.deliverTerminal9864(env)
        return when (receipt.result) {
            PaperCorrespondence9018.Delivery9864.APPLIED, PaperCorrespondence9018.Delivery9864.DUPLICATE -> true
            PaperCorrespondence9018.Delivery9864.EXCLUDED -> {
                CanonicalFinalizedTradeBus6464.exclude(PaperCorrespondence9018.CONSUMER_9864, env.tradeId, receipt.reason)
                excluded.incrementAndGet()
                false
            }
            PaperCorrespondence9018.Delivery9864.RETRY -> false
        }
    }

    private fun deliverToExactPolicy9866(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        val head = com.lifecyclebot.engine.ExactPolicyChallenger9866
        val result = head.deliver(env)
        return when(result.delivery) {
            com.lifecyclebot.engine.ExactPolicyChallenger9866.Delivery.APPLIED,
            com.lifecyclebot.engine.ExactPolicyChallenger9866.Delivery.DUPLICATE -> true
            com.lifecyclebot.engine.ExactPolicyChallenger9866.Delivery.EXCLUDED -> {
                CanonicalFinalizedTradeBus6464.exclude(head.CONSUMER, env.tradeId, result.reason)
                false
            }
            com.lifecyclebot.engine.ExactPolicyChallenger9866.Delivery.RETRY -> false
        }
    }

    private fun deliverToCortexOutcome7885(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean =
        (com.lifecyclebot.engine.cortex.Cortex7885.onCanonicalClose(env) ==
            com.lifecyclebot.engine.cortex.Cortex7885.CloseDelivery8198.ACKED).also { acked ->
            try { EpisodeTrace8395.onAck(env.positionId, "Cortex7885", acked, System.currentTimeMillis()) } catch (_: Throwable) {}
        }

    private fun deliverToCausalFeedback6715(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        CausalFeedbackAuthority6715.onTerminal(env)
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToRewardPurity(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean =
        RewardPurityGate6441.outcomeOf(env.positionId) != null ||
            RewardPurityGate6441.acceptFinalizedClose(
                env.positionId, env.realizedPnlSol, env.economicEventId,
            )

    private fun deliverToLearnerRewardBridge(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.truth.LearnerRewardBridge6440.acceptFinalized6486(
            env.positionId, env.mint, env.lane, env.entryTactic, env.mode,
            env.realizedReturnPct, env.realizedPnlSol, env.holdingTimeMs / 60_000.0,
        )
    } catch (t: Throwable) { threw7154(t) }

    /**
     * V5.0.7074 — THE TRADE-CLOSE HOOK THAT WAS NEVER WRITTEN.
     *
     * OperatorFingerprintAI scores a candidate by its DEPLOYER's win/loss
     * record — in this asset class the single most predictive thing knowable
     * before entry, because a wallet that has rugged repeatedly is telling you
     * what it does for a living.
     *
     * It has never scored anything. Its own source says so:
     *   "Scanner rarely populates candidate.extra[creator] ... which kept this
     *    layer 100% DEAD (z=1530 nz=0)"
     *
     * Dead at BOTH ends, the same shape as the creator blacklist V5.0.7070
     * fixed:
     *   WRITE  recordOutcome() had ZERO callers, so `records` was permanently
     *          empty and every lookup returned NEW_OPERATOR / 0.
     *   READ   score() keys on the first 8 chars of the MINT as an "operator
     *          proxy", which for pump.fun is effectively unique per token — so
     *          even a populated map would have been keyed wrong.
     *
     * DataOrchestrator:166 has said since V5.9.357 that OperatorRegistry exists
     * "so OperatorFingerprintAI's trade-close hook can resolve the creator".
     * That hook is this function. It was never written; the registry has been
     * filled and unread for hundreds of builds.
     *
     * A finalized trade is exactly the right moment: the outcome is settled,
     * the mint is known, and OperatorRegistry already holds the deployer from
     * the pump.fun create event. No IO, no provider call, no new gate — one
     * in-memory map write per closed trade.
     */
    private fun deliverToOperatorFingerprint7074(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        val creator7074 = com.lifecyclebot.engine.OperatorRegistry.getDevWallet(env.mint)
        if (creator7074.isNullOrBlank()) {
            try { PipelineHealthCollector.labelInc("OPERATOR_FINGERPRINT_NO_CREATOR_7074") } catch (_: Throwable) {}
        } else {
            com.lifecyclebot.v3.scoring.OperatorFingerprintAI
                .recordOutcome(creator7074, env.realizedPnlSol > 0.0)
            try { PipelineHealthCollector.labelInc("OPERATOR_FINGERPRINT_RECORDED_7074") } catch (_: Throwable) {}
        }
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToLosingStreakReflex(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.truth.LosingStreakReflex6439.onTradeClosed(env.realizedPnlSol, env.mint, env.mode, env.lane)
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToGrowthRewardShaper(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.truth.GrowthAlignedRewardShaper6439.shape(
            env.realizedPnlSol, (env.atMs - env.holdingTimeMs).coerceAtLeast(0L), env.atMs, env.mint,
            realizedReturnPct = env.realizedReturnPct,
        )
        true
    } catch (t: Throwable) { threw7154(t) }

    /**
     * V5.0.7809 — Field Manual L416. A terminal exclusion of a position-bound
     * learner (inferred basis, quarantine, ineligible paper, unprovable
     * economics) must also release the entry that learner froze at the
     * canonical open, or it reads as a pending/missing causal outcome forever.
     * Nothing is trained; the binding is simply retired.
     */
    private fun releaseExcludedBinding7809(consumer: String, env: CanonicalFinalizedTradeBus6464.Envelope) {
        try {
            when (consumer) {
                "AatePolicyReward" -> com.lifecyclebot.engine.UnifiedPolicyHead.releasePosition7809(env.positionId)
                "StrategyHypothesisEngine" -> com.lifecyclebot.engine.StrategyHypothesisEngine.releasePosition7809(env.positionId)
                else -> Unit
            }
        } catch (_: Throwable) {}
    }

    /** V5.0.7809 — TacticSwitcher tactics exist only for Solana meme entries. */
    private val crossAssetTags7809 = setOf("STOCK", "FOREX", "COMMODITY", "METAL", "CRYPTO_ALT", "PERPS")

    private fun deliverToTacticSwitcher(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        // V5.0.7809 — cross-asset opens (CanonicalPaperTransaction6486.open) stamp
        // tactic=lane ("FOREX", "STOCK_SPOT"...): no TacticSwitcher election ever
        // happened, so the row is not an invalid meme attribution and must not be
        // counted as TACTIC_ENTRY_ATTRIBUTION_INVALID_6568 (Field Manual L356).
        if (env.assetClassTag.trim().uppercase() in crossAssetTags7809) {
            try { PipelineHealthCollector.labelInc("TACTIC_NOT_APPLICABLE_CROSS_ASSET_7809") } catch (_: Throwable) {}
        } else {
            val band = env.scoreBand.ifBlank { com.lifecyclebot.engine.LosingPatternMemory.scoreBand(env.entryScore) }
            com.lifecyclebot.engine.learning.TacticSwitcher.onCanonicalTradeClosed6486(
                env.lane, band, env.entryTactic, ReturnMagnitude8419.provenCloseForPctBook9729(env.realizedReturnPct), env.tradeId,
            )
        }
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToGovernor(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.LiveLaneGovernor.recordBypassOutcome(env.mint, env.realizedReturnPct)
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToCapitalCreed(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.truth.CapitalPreservationCreed6439.recordFinalized6486(env.positionId, env.realizedPnlSol)
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToEvEstimator(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        // V5.0.7441 — EVEstimator is a legacy alias of ForwardOutcomeModel.
        // Keep the bus consumer name for parity/backward compatibility, but do
        // not mutate the same learner twice for one terminal.
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EV_ESTIMATOR_ALIAS_ACK_ONLY_7441") } catch (_: Throwable) {}
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToAatePolicyReward(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        AateDecisionFabric6512.onFinalized(env)
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToStrategyHypothesis(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        // V5.0.7429 — terminal credit follows the exact strategy/variant that
        // was sealed to the position at entry. The legacy mint-only path can
        // be overwritten by later fanout evaluations of the same mint and
        // therefore cannot be canonical learning authority.
        com.lifecyclebot.engine.StrategyHypothesisEngine.recordOutcomeForPosition7428(
            env.positionId,
            env.realizedReturnPct,
        )
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToExactStrategyPerformance7429(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        ExactStrategyPerformance7429.record(env)
    } catch (t: Throwable) { threw7154(t) }


    private fun deliverToMemeCausalLearning6568(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        val memeLane = CausalFeedbackAuthority6715.isMemeOwnerLane(env.lane) ||
            env.lane.uppercase() in setOf("MEME", "STANDARD")
        if (memeLane) {
            // V5.0.6707 — restore the original V3 close-side attribution
            // consumers at the canonical terminal source. 6485+ moved terminal
            // ownership into this bus, but these four existing learners were
            // left behind in V3JournalRecorder.recordClose(). They therefore
            // stopped seeing ordinary Executor closes even though the code was
            // still present. This is wiring restoration only: no new policy,
            // thresholds, sizing authority or log-derived override.
            val pnlPctLearn6707 = when {
                !env.realizedReturnPct.isFinite() -> 0.0
                env.realizedReturnPct > 5000.0 -> 5000.0
                env.realizedReturnPct < -100.0 -> -100.0
                else -> env.realizedReturnPct
            }
            val holdMinutes6707 = (env.holdingTimeMs / 60_000L).coerceAtLeast(0L)
            val peakPct6707 = when {
                !env.mfePct.isFinite() -> 0.0
                env.mfePct < 0.0 -> 0.0
                env.mfePct > 5000.0 -> 5000.0
                else -> env.mfePct
            }
            // V5.0.7169 §A REFUSAL AT THE END OF THIS FUNCTION REPLAYED
            // EVERYTHING AT THE START OF IT.
            //
            // The six learners below are unconditional side effects. The
            // function's RETURN VALUE, forty lines down, is whatever
            // MemeCausalLearning6568.record() says — and that refuses any
            // close whose positionId has no entry snapshot. A false return is
            // not an ack, so deliverOne6734:237 removes the tradeId from the
            // ack set, redeliverPending6486:254 walks every unacked envelope
            // on every economic commit, and requestRetry6486 fires it four
            // more times. The close comes back, and these six run again.
            // Forever.
            //
            // The operator's 5.0.7166, 765 seconds in:
            //
            //   Lane Exit Tuner lifetimes: PRESALE_SNIPE 1542 · STANDARD 1490
            //     · MOONSHOT 688 · CYCLIC 836 · EXPRESS 677   (sum ~5,289)
            //   Lifetime completed trades: 344
            //   consumerBridge: delivered=368 refused=521
            //     refusedBy7154=[MemeCausalLearning6568=521]
            //
            // Five thousand recorded closes from three hundred and forty-four
            // real ones. And the amplification is not uniform — it multiplies
            // exactly the closes that get refused, which are the ones with no
            // entry snapshot: recovered inventory and write-offs, the worst
            // rows in the book. That is why the tuner's window says a lane is
            // bleeding while the strategy table says CYCLIC earns +45.95% and
            // PROJECT_SNIPER +44.22%. Two builds of tuner fixes (7164, 7167)
            // were reading a feed that counts the bad closes fifteen times.
            //
            // It reaches further than the tuner. ColdStreakDamper.noteOutcome
            // is in this same block, so a cold streak is re-declared on every
            // retry, and the sizing stack answers with CRYPTO_LEV x0.23 and
            // MOONSHOT x0.26 — dust orders whose fixed round-trip cost is now
            // 1.09 SOL against 1.71 realised. The fee problem and the tuner
            // problem are the same bug.
            //
            // Attribution is a fact about a trade, so it applies once per
            // trade. The causal learner below still retries on its own terms;
            // only the side effects are made idempotent.
            if (firstAttribution7169(env.tradeId)) {
                try { NativeScoreFloor8528.record(env) } catch (_: Throwable) {}
                // Preserve the settled live return in the score record. Risk models below use a bounded response.
                val scoreReturn = if (env.mode.equals("LIVE", true)) ReturnMagnitude8419.provenCloseForPctBook9729(env.realizedReturnPct) else pnlPctLearn6707
                if (env.realizedReturnPct.isFinite()) {
                    try { com.lifecyclebot.engine.ScoreExpectancyTracker.record(env.lane, env.entryScore, scoreReturn) } catch (_: Throwable) {}
                }
                try { com.lifecyclebot.engine.HoldDurationTracker.record(env.lane, holdMinutes6707, pnlPctLearn6707, mode = env.mode) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ExitReasonTracker.record(env.lane, env.exitReason, pnlPctLearn6707, mode = env.mode) } catch (_: Throwable) {}
                try {
                    com.lifecyclebot.engine.learning.LaneExitTuner.recordClose(
                        lane = env.lane,
                        pnlPct = pnlPctLearn6707,
                        peakPct = peakPct6707,
                        exitReason = env.exitReason,
                    )
                } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("MEME_ORIGINAL_ATTRIBUTION_RESTORED_6707_${env.lane.uppercase().take(24)}") } catch (_: Throwable) {}

                val win = pnlPctLearn6707 > 0.5; val loss = pnlPctLearn6707 < -0.5
                com.lifecyclebot.engine.runtime.ColdStreakDamper.noteOutcome(env.lane, env.mode.equals("paper", true), win, loss)
                com.lifecyclebot.engine.runtime.DamageControlGate.noteOutcome(pnlPctLearn6707)
            } else {
                try { PipelineHealthCollector.labelInc("MEME_ATTRIBUTION_REPLAY_SUPPRESSED_7169") } catch (_: Throwable) {}
            }
            val learned6713 = MemeCausalLearning6568.record(env)
            if (learned6713) {
                try {
                    SpecialistCausalFunnel6625.latestFinalizedUnlearnedKey6713(env.mint, env.lane)?.let { key ->
                        SpecialistCausalFunnel6625.stamp6625(key, SpecialistCausalFunnel6625.Stage.LEARN, "MEME_CAUSAL_ACK_6568")
                        PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_LEARN_ACK_6713_${env.lane.uppercase().take(24)}")
                    }
                } catch (_: Throwable) {}
            }
            learned6713
        } else true
    } catch (t: Throwable) { threw7154(t) }

    // V5.0.6696 — these two heads previously depended on Executor's
    // synchronous REWARD_PURITY outcome lookup. RewardPurity cannot accept until
    // the exact economic event is committed, so that lookup raced finality and
    // permanently dropped valid samples. 6465 runs only after the exact-event
    // check above succeeds and retries until durability is visible.
    private fun deliverToForwardOutcomeModel6696(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        val stamp9553 = com.lifecyclebot.engine.ForecastEntryCredit9553.fromTerminal(env)
        if (stamp9553 == null) {
            CanonicalFinalizedTradeBus6464.exclude("ForwardOutcomeModel", env.tradeId, "FORWARD_OUTCOME_EXACT_ENTRY_UNAVAILABLE_9553")
            false
        } else {
            if (com.lifecyclebot.engine.ForwardOutcomeModel.recordExactOutcome9553(stamp9553, env.realizedReturnPct, env.tradeId)) {
                com.lifecyclebot.engine.SignalQualityTracker.recordExact9553(
                    "${stamp9553.mode}:${stamp9553.lane}", stamp9553.predictedPWin, stamp9553.expectedPnl, env.realizedReturnPct)
            }
            true
        }
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToUnifiedExitPolicyHead6696(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        // Neither MFE nor a raw post-exit print prices the exact residual alternative.
        // Keep this a terminal exclusion, not a successful learning acknowledgement.
        com.lifecyclebot.engine.UnifiedExitPolicyHead.archiveUnlabeledClose9553(env)
        CanonicalFinalizedTradeBus6464.exclude("UnifiedExitPolicyHead", env.tradeId, "EXIT_TIMING_EXECUTABLE_ALTERNATIVE_UNOBSERVED_9553")
        false
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToSuperIntelligenceCalibration7636(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.SuperIntelligenceCalibration7636.onFinalized(env)
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToQuantMetrics7665(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.quant.QuantMetrics.recordTrade(
            symbol = env.mint.take(12),
            mint = env.mint,
            pnlSol = env.realizedPnlSol,
            pnlPct = env.realizedReturnPct,
            holdTimeMinutes = (env.holdingTimeMs.coerceAtLeast(0L) / 60_000.0),
            entryPhase = env.marketRegime,
            quality = env.scoreBand,
            timestamp = env.atMs,
        )
        try { PipelineHealthCollector.labelInc("QUANT_METRICS_CANONICAL_TRADE_7665") } catch (_: Throwable) {}
        true
    } catch (t: Throwable) { threw7154(t) }

    private fun deliverToDashboard(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean = try {
        com.lifecyclebot.engine.DashboardDataProvider.onCanonicalTradeFinalized6485(env)
        true
    } catch (t: Throwable) { threw7154(t) }

    fun statusLine(): String {
        // V5.0.7154 — name the refusers. A bare refused=522 is a number the
        // operator cannot act on; the same 522 attributed to two consumers is
        // a bug report.
        val worst7154 = refusedBy7154.entries
            .sortedByDescending { it.value.get() }
            .take(6)
            .joinToString(",") { "${it.key}=${it.value.get()}" }
            .ifBlank { "none" }
        val retired8308 = retiredBy8308.entries.sortedByDescending { it.value.get() }.take(6)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }
        return "delivered=${delivered.get()} refused=${refused.get()} excluded=${excluded.get()} " +
            "refusedBy7154=[$worst7154] retired8308=[$retired8308] exactRefusals8308=[${try { ExactStrategyPerformance7429.refusalLine8308() } catch (_: Throwable) { "-" }}] " +
            (try { ProtectiveBasisProof8308.statusLine8308() } catch (_: Throwable) { "protectiveProof8308[-]" })
    }

    internal fun resetForTest() {
        delivered.set(0L); refused.set(0L); excluded.set(0L)
        exactEventPendingLogged6699.clear()
    }
}
