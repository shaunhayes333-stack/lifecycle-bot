package com.lifecyclebot.engine.truth

import kotlinx.coroutines.launch

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

/**
 * V5.0.6464 §P0-#7 — CANONICAL FINALIZED TRADE BUS (single source; parity).
 *
 * OPERATOR MANDATE:
 *   "LearnerRewardBridge queries=373 wins=117 losses=256. LosingStreakReflex
 *    totalTrips=0. GrowthRewardShaper shaped=0. Still disconnected. Create
 *    exactly one canonical FINALIZED_TRADE event bus. Every unique
 *    finalized trade fans out to LearnerRewardBridge, LosingStreakReflex,
 *    GrowthRewardShaper, TacticSwitcher, Governor, CapitalCreed, EV
 *    estimator, dashboard. Add parity: canonicalFinalizedUnique,
 *    learnerUnique, reflexUnique, shaperUnique, tacticUnique,
 *    governorUnique. Report missing tradeIds per consumer. No enabled
 *    consumer may silently remain at zero."
 *
 * DESIGN
 * ──────
 * A dedup'd sink that consumers register with. `publish(tradeId, ...)`
 * increments the canonical counter and fans out to every registered
 * consumer. Each consumer maintains its own dedup so a slow consumer
 * cannot lose events on restart.
 *
 * Parity report exposes `canonicalUnique` + per-consumer unique counts.
 * `missingByConsumer(name)` returns tradeIds seen by the bus but not
 * yet acknowledged by that consumer.
 *
 * V5.0.6485: this is the parity/fanout projection of the single rich
 * `CanonicalTradeFinalizedBus6450` publication. Terminal reducers publish
 * only to 6450; 6450 forwards the identical event identity here once.
 *
 * V5.0.6697: ACK means actual consumer mutation only. A trade that is
 * deliberately excluded from learning is recorded separately as EXCLUDED;
 * it is neither retried forever nor counted as successfully learned.
 */
object CanonicalFinalizedTradeBus6464 {

    data class Envelope(
        val tradeId: String,
        val atMs: Long,
        val realizedPnlSol: Double,
        val realizedReturnPct: Double,
        val mint: String,
        val lane: String,
        val positionId: String = tradeId,
        val mode: String = "unknown",
        val proofState: String = "unknown",
        val holdingTimeMs: Long = 0L,
        val entryScore: Int = 0,
        val entryTactic: String = "",
        // V5.0.7427 — exact immutable strategy identity from entry snapshot.
        val entryTradeType: String = "",
        val entrySetup: String = "",
        val entryStyle: String = "",
        val entryEntryStyle: String = "",
        val entryExitStyle: String = "",
        val entryStrategyVariantId: String = "",
        val entrySource: String = "",
        val marketRegime: String = "",
        val scoreBand: String = "",
        // V5.0.8082 — unknown excursion is NaN, never an observed 0.
        val mfePct: Double = Double.NaN,
        val maePct: Double = Double.NaN,
        val terminal: Boolean = true,
        val learningEligible: Boolean = true,
        val learningEligibilityReason: String = "ELIGIBLE",
        val assetClassTag: String = AssetClass.fromLane(lane).tag,
        val economicEventId: String = "",
        val exitReason: String = "",
        // V5.0.8082 §TYPED_ECONOMIC_FINALITY — proofState is the economic finality; quality/integrity travel typed.
        val dataQuality: String = "",
        val priceIntegrity: String = "",
    )

    private val canonicalSeen = ConcurrentHashMap<String, Envelope>()
    private val consumerAcks = ConcurrentHashMap<String, MutableSet<String>>() // consumer -> actually processed tradeIds
    private val consumerExcluded = ConcurrentHashMap<String, MutableSet<String>>() // consumer -> intentionally not mutated
    // V5.0.9540 — exact unresolved identities, not a second envelope/history store.
    // The former retry pass walked canonicalSeen x every consumer every 31 s (5,494 x 29 in the
    // 9446/9494 evidence) and pending() allocated the complete missing list before taking 32.
    // A LinkedHashSet keeps only unresolved IDs, de-duplicates publication/replay, and provides a
    // fair rotation after a failed/backed-off attempt. Immutable envelopes remain authoritative in
    // canonicalSeen; ACK/exclusion durability remains authoritative in 6486 persistence.
    private val pendingRetries9540 = ConcurrentHashMap<String, MutableSet<String>>()
    private val exclusionReasons = ConcurrentHashMap<String, String>() // consumer|tradeId -> reason
    internal class ConsumerHydration8076 {
        private val loaded = HashSet<String>()
        @Synchronized fun once(consumer: String, ready: Boolean, load: () -> Unit) {
            if (!ready || consumer in loaded) return
            load()
            loaded.add(consumer)
        }
        @Synchronized fun clear() { loaded.clear() }
    }
    private val hydration8076 = ConsumerHydration8076()
    private val publishes = AtomicLong(0L)
    private val duplicates = AtomicLong(0L)
    private val positionTerminals8136 = PositionTerminalOnce8136()
    private val positionDuplicates8136 = AtomicLong(0L)
    // V5.0.7493 — monotonic revision of UNIQUE canonical bus population.
    private val canonicalRevision7493 = AtomicLong(0L)
    // V5.0.7494 — ACK/exclusion population revision for exact parity caching.
    private val consumerParityRevision7494 = AtomicLong(0L)
    private val retryIdsVisited9540 = AtomicLong(0L)
    private val retryIdsSelected9540 = AtomicLong(0L)
    private const val RETRY_BATCH_9540 = 32

    fun canonicalRevision7493(): Long = canonicalRevision7493.get()
    private val retryRunning6486 = AtomicBoolean(false)

    private fun retrySet9540(consumer: String): MutableSet<String> =
        pendingRetries9540.computeIfAbsent(consumer) {
            java.util.Collections.synchronizedSet(LinkedHashSet())
        }

    private fun rememberPending9540(consumer: String, tradeId: String) {
        if (consumer.isNotBlank() && tradeId.isNotBlank()) retrySet9540(consumer).add(tradeId)
    }

    private fun settlePending9540(consumer: String, tradeId: String) {
        pendingRetries9540[consumer]?.remove(tradeId)
        retryAfter7863.remove(consumer to tradeId)
    }

    private val CANONICAL_CONSUMERS_6485 = listOf(
        "RewardPurity", "LearnerRewardBridge", "LosingStreakReflex", "GrowthRewardShaper", "TacticSwitcher",
        "Governor", "CapitalCreed", "EVEstimator", "AatePolicyReward", "StrategyHypothesisEngine", "ExactStrategyPerformance7429", "MemeCausalLearning6568",
        "ForwardOutcomeModel", "UnifiedExitPolicyHead", "CausalFeedback6715", "SuperIntelligenceCalibration7636", "QuantMetrics7665", "Dashboard",
        // V5.0.7074 — operator/deployer reputation. See
        // FinalizedBusConsumerBridge6465.deliverToOperatorFingerprint7074.
        "OperatorFingerprint7074", "KillSwitch7835", "CortexExit7897", "CostLedger7962",
        // V5.0.8198 — the Cortex OutcomeTruth close is a registered, retryable consumer like every learner
        // (deliverOne6734 ack/backoff; quarantine / reset-epoch / exact-economics gates in the bridge) —
        // no longer a swallowed direct call inside publish.
        "CortexOutcome7885",
        "V4TradeLesson8492",
        "LiveWinDNAStore",
        "AdaptiveLearningEngine8527",
        "CopyTrade9311",
        // V5.0.9465: entry-fact mode learning consumes this same whole-position terminal and retry owner.
        "ModeLearning9465",
        // Paper correspondence shares this exact terminal/retry owner instead of the old one-shot runner callback.
        PaperCorrespondence9018.CONSUMER_9864,
        com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER,
    )
    fun ensureCanonicalConsumers6485() { CANONICAL_CONSUMERS_6485.forEach(::registerConsumer) }

    /** Consumers register once at startup. Registration is idempotent. */
    fun registerConsumer(name: String) {
        val firstRegistration9540 = !consumerAcks.containsKey(name)
        val beforeAck7494 = consumerAcks[name]?.size ?: -1
        val beforeEx7494 = consumerExcluded[name]?.size ?: -1
        val acks = consumerAcks.computeIfAbsent(name) { java.util.Collections.synchronizedSet(HashSet()) }
        val exclusions = consumerExcluded.computeIfAbsent(name) { CompactIdMap9729().asSet() }   // V5.0.9729
        // getAll() copies the full preference map. Registration is called again
        // on each ACK/exclusion/retry; durable history only needs hydration once.
        // Registration before the store opens must not latch an empty history.
        hydration8076.once(name, CanonicalFinalityPersistence6486.isReady8076()) {
            exclusions.addAll(CanonicalFinalityPersistence6486.excludedIds6734(name))
            acks.addAll(CanonicalFinalityPersistence6486.ackedIds6486(name).filterNot { isExcluded(name, it) })
        }
        val pending9540 = retrySet9540(name)
        // A consumer registered after replay still receives every unresolved immutable envelope.
        // The publish/register race is closed from both sides: publish adds to all existing names;
        // a newly inserted name seeds every already-published ID here.
        if (firstRegistration9540) {
            for (id in canonicalSeen.keys) {
                if (id !in acks && id !in exclusions && !CanonicalFinalityPersistence6486.hasAck6486(name, id) &&
                    !CanonicalFinalityPersistence6486.hasExclusion8858(name, id)) pending9540.add(id)
            }
        }
        // Registration before persistence readiness may have provisionally queued durable terminals.
        // Once hydration becomes ready, remove those exact identities without dropping real misses.
        if (acks.isNotEmpty() || exclusions.isNotEmpty()) synchronized(pending9540) {
            pending9540.removeAll(acks)
            pending9540.removeAll(exclusions)
        }
        if (beforeAck7494 != acks.size || beforeEx7494 != (consumerExcluded[name]?.size ?: 0)) {
            consumerParityRevision7494.incrementAndGet()
        }
    }

    /** Mark a canonical event as intentionally excluded for one consumer.
     * This is terminal for retry purposes but is NOT an ACK and therefore does
     * not inflate the consumer's learned/processed population. */
    fun exclude(consumer: String, tradeId: String, reason: String) {
        if (consumer.isBlank() || tradeId.isBlank()) return
        registerConsumer(consumer)
        val addedEx7494 = consumerExcluded[consumer]?.add(tradeId) == true
        val removedAck7494 = consumerAcks[consumer]?.remove(tradeId) == true
        exclusionReasons["$consumer|$tradeId"] = reason
        settlePending9540(consumer, tradeId)
        if (addedEx7494 || removedAck7494) consumerParityRevision7494.incrementAndGet()
        CanonicalFinalityPersistence6486.recordExclusion6734(consumer, tradeId, reason)
        try {
            PipelineHealthCollector.labelInc("FINALIZED_BUS_CONSUMER_EXCLUDED_${consumer}_6697".take(60))
            ForensicLogger.lifecycle(
                "FINALIZED_BUS_CONSUMER_EXCLUDED_6697",
                "consumer=$consumer tradeId=${tradeId.take(24)} reason=${reason.take(120)}",
            )
        } catch (_: Throwable) {}
    }

    fun isExcluded(consumer: String, tradeId: String): Boolean =
        consumerExcluded[consumer]?.contains(tradeId) == true

    /**
     * V5.0.7097 — mark one canonical event terminally ineligible for EVERY
     * canonical consumer, in one call, before any delivery is attempted.
     *
     * A terminal that cannot be learned from must still be accounted for:
     * AcceptanceInvariantAudit6441 §4 requires canonical CLOSED to equal the
     * bus population AND to equal processed + excluded. The alternative that
     * producers reached for instead — not publishing at all — makes the first
     * of those two permanently unsatisfiable and loses the trade.
     *
     * The consumer list is private on purpose (one authority over who the
     * canonical consumers are); this is how a producer addresses all of them
     * without keeping a second copy of that list.
     */
    fun excludeForAllCanonicalConsumers7097(tradeId: String, reason: String) {
        if (tradeId.isBlank()) return
        CANONICAL_CONSUMERS_6485.forEach { exclude(it, tradeId, reason) }
    }

    /**
     * Publish a finalized trade. Returns true when this is a first
     * observation; false when duplicate. Consumers pull via `pending()`
     * or acknowledge one-shot via `ack(consumer, tradeId)`.
     */
    fun publish(given: Envelope): Boolean {
        if (given.tradeId.isBlank() || given.positionId.isBlank() || !given.terminal) return false
        // V5.0.9727 (P1-10) — the owner's own buy or sale is settled, counted and never a lesson about the bot's choices.
        val owners9727 = given.learningEligible && ManualTrade9727.ownersTrade9727(given.exitReason, given.entrySource)
        val accounting9865 = AccountingCorrection9865.isCorrection(given.exitReason, given.economicEventId)
        // A corrected inventory/cash row still belongs to accounting and dashboard, never to a strategy.
        // Stamp at publication so the direct hooks and canonical consumer bridge see the same eligibility.
        val env = when {
            accounting9865 -> given.copy(learningEligible = false, learningEligibilityReason = AccountingCorrection9865.EXCLUDED)
            owners9727 -> given.copy(learningEligible = false, learningEligibilityReason = ManualTrade9727.WHY_9727)
            else -> given
        }
        // V5.0.8136 — one whole-position terminal per positionId, whatever tradeId a later producer stamps.
        if (!positionTerminals8136.admit(env.positionId, env.tradeId)) {
            positionDuplicates8136.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("FINALIZED_BUS_DUPLICATE_POSITION_8136")
                ForensicLogger.lifecycle("FINALIZED_BUS_DUPLICATE_POSITION_8136",
                    "positionId=${env.positionId.take(24)} tradeId=${env.tradeId.take(24)} action=refused_second_terminal_for_position")
            } catch (_: Throwable) {}
            return false
        }
        val prev = canonicalSeen.putIfAbsent(env.tradeId, env)
        publishes.incrementAndGet()
        // V5.0.9738 — a coin sold in profit goes back to probation (GreenExitReturn9738); once per unique terminal, in its own mode
        if (prev == null) try { GreenExitReturn9738.noteClose9738(env.mint, env.mode, env.realizedPnlSol, env.realizedReturnPct, env.exitReason, accounting9865) } catch (_: Throwable) {}
        if (prev != null) {
            duplicates.incrementAndGet()
            try { PipelineHealthCollector.labelInc("FINALIZED_BUS_DUPLICATE_6464") } catch (_: Throwable) {}
            // V5.0.7232 §SELL_OK_TRUTH — a duplicate publish is a
            //   redispatch, not a unique successful sell. Feed the
            //   observation into SellFinalityUniqueCounter7231 so the
            //   operator's SELL_FINALITY_UNIQUE_7231 counter separates
            //   re-entrant traffic from real terminal events (the
            //   diagnosis was 920 SELL_OK vs 492 canonical closes).
            try {
                com.lifecyclebot.engine.truth.SellFinalityUniqueCounter7231.recordFinality(
                    transactionSignature = env.economicEventId,
                    canonicalCloseId = env.tradeId,
                )
            } catch (_: Throwable) {}
            return false
        }
        canonicalRevision7493.incrementAndGet()
        // Publication owns the unresolved identity until a real ACK or explicit exclusion settles it.
        // deliverToConsumers normally settles it immediately; a crash/refusal remains retryable.
        for (name in consumerAcks.keys) rememberPending9540(name, env.tradeId)
        try { PipelineHealthCollector.labelInc("FINALIZED_BUS_PUBLISHED_6464") } catch (_: Throwable) {}
        // V5.0.7955 — the realised close (peak, exit, hold) teaches its (lane, setup) exit profile.
        try { com.lifecyclebot.engine.ExitProfile7955.onClose7955(env) } catch (_: Throwable) {}
        try { RunnerCapture8017.onClose8017(env) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.RunnerGrabLane8343.onClose8343(env) } catch (_: Throwable) {}  // V5.0.8343 — the grab lane's own closes
        try { com.lifecyclebot.engine.RunnerPlay8018.onClose8018(env) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.LossRecovery9593.onClose9593(env) } catch (_: Throwable) {}  // V5.0.9593 — the last automatic live loss
        try { com.lifecyclebot.engine.cortex.FirstSight8026.onClose8026(env) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.DecisionReasons8031.sell8031(env) } catch (_: Throwable) {}
        val exitTruthSaved8521 = try { com.lifecyclebot.engine.cortex.CortexExit7897.onClosePartials8153(env) } catch (_: Throwable) { false }
        // Only housekeeping waits for this learner's durable enrollment; sell finality never does.
        // On storage failure the registered CortexExit consumer retries while fallback proceeds remain recoverable.
        if (exitTruthSaved8521) try { com.lifecyclebot.engine.TailBag8034.onClose8034(env) } catch (_: Throwable) {}
        if (env.terminal && env.mode.equals("live", true)) MissingMarkExitVeto6835.finalized9292(env.mint, env.atMs)
        if (env.terminal && env.mode.equals("live", true)) try {
            if (com.lifecyclebot.engine.RebuyLockout8019.hasEntryForLoss9100(env.mint, env.positionId))
                com.lifecyclebot.engine.RebuyLockout8019.onClose8019(env.mint, env.atMs, env.realizedReturnPct, env.exitReason, env.positionId)
            else com.lifecyclebot.engine.RebuyLockout8019.onClose8019(env.mint, env.atMs)
        } catch (_: Throwable) {}
        // V5.0.7885 — Cortex OutcomeTruth cross-check: realised outcome by entry verdict.
        // V5.0.8198 — Cortex7885 OutcomeTruth no longer runs as a swallowed direct call here (a failure never entered
        // the per-consumer ACK/backoff path and a mid-grade failure destroyed the entry read: cortex-wiring-review).
        // It is the registered consumer "CortexOutcome7885", delivered after this publish like every other learner.
        // V5.0.7962 — the realised close grades its decision cell (live and paper books apart).
        try { com.lifecyclebot.engine.CellAllocator7962.onClose7962(env) } catch (_: Throwable) {}
        // V5.0.7232 §SELL_OK_TRUTH — record the unique finality at the
        //   canonical publish point. Redispatch handled in the prev != null
        //   branch above.
        try {
            com.lifecyclebot.engine.truth.SellFinalityUniqueCounter7231.recordFinality(
                transactionSignature = env.economicEventId,
                canonicalCloseId = env.tradeId,
            )
        } catch (_: Throwable) {}
        // V5.0.6831 §EXPRESS_EXIT_PRICE_INTEGRITY — if the EXPRESS exit
        //   integrity gate stamped this position non-trainable (bad quote,
        //   epsilon fill, price discontinuity, unresolved decimals, etc.)
        //   override learningEligible so the finalized envelope does not
        //   poison EXPRESS expectancy / WR / LaneExpectancyDamper /
        //   UnifiedPolicyHead. Reward-purity contract for item #6 of the
        //   6828 diagnosis and the operator's Feb 2026 EXPRESS repair
        //   directive.
        val expressIntegrityNonTrainable6831 = try {
            ExpressExitPriceIntegrity6831.isNonTrainable(env.positionId)
        } catch (_: Throwable) { false }
        val finalLearningEligible6831 = env.learningEligible && !expressIntegrityNonTrainable6831
        if (expressIntegrityNonTrainable6831) {
            try {
                PipelineHealthCollector.labelInc("FINALIZED_LEARNING_EXCLUDED_EXPRESS_EXIT_INTEGRITY_6831")
                val verdict = ExpressExitPriceIntegrity6831.verdictFor(env.positionId)
                if (verdict != null) {
                    PipelineHealthCollector.labelInc(
                        "FINALIZED_LEARNING_EXCLUDED_EXPRESS_EXIT_INTEGRITY_6831_${verdict.name}"
                    )
                }
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "FINALIZED_LEARNING_EXCLUDED_EXPRESS_EXIT_INTEGRITY_6831",
                    "positionId=${env.positionId.take(24)} mint=${env.mint.take(10)} " +
                        "lane=${env.lane} exitReason=${env.exitReason.take(40)} " +
                        "action=excluded_from_all_learners"
                )
            } catch (_: Throwable) {}
        }
        // V5.0.6829 §SELECTION_QUALITY — feed the rolling WR authority on
        //   every clean terminal publish so intake score-floor deltas
        //   track actual lane performance. Only train from
        //   learningEligible closes to avoid poisoning WR with stale-mark
        //   scratches (V5.0.6829 §STALE_MARK_RUNNER_PROTECTION contract).
        //   V5.0.6831 additionally gates on EXPRESS exit-price integrity.
        //   Fail-silent.
        try {
            // V5.0.8858 — this ring is rebuilt from the replayed closes at every start and is fed here, not through the
            // consumer bridge, so it never met the 8164 line: after RESET ALL LEARNING it kept raising intake floors on
            // closes the reset had retired for every other learner. A close settled before the line is history here too.
            // V5.0.9727 — the owner's sale of a coin the bot bought keeps its own follow-up book (9648); it teaches nothing else.
            if (owners9727 && !expressIntegrityNonTrainable6831 && !ManualTrade9727.ownersTrade9727("", given.entrySource) &&
                ExitEvidence9483.operatorOutcome9648(given.exitReason, given.entrySource, given.realizedPnlSol, given.realizedReturnPct) &&
                env.lane.isNotBlank() && !LearningEpoch8164.preEpoch8164(env.atMs)) try { ExitRegret7752.onClose(given) } catch (_: Throwable) {}
            if (finalLearningEligible6831 && env.lane.isNotBlank() && !LearningEpoch8164.preEpoch8164(env.atMs)) {
                // V5.0.9483 — exit learning honours the same integrity exclusions and reset epoch.
                try { com.lifecyclebot.v3.scoring.SealedLayerTrust.terminal(env) } catch (_: Exception) { PipelineHealthCollector.labelInc("SEALED_LAYER_FAILED") }
                try { ExitRegret7752.onClose(env) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.AICrossTalk.recordStampedEntryOutcome(env) }
                catch (_: Exception) { PipelineHealthCollector.labelInc("CROSS_TALK_TERMINAL_ERROR") }
                val won = env.realizedPnlSol > 0.0
                SelectionQualityAuthority6829.recordTerminal(env.mode, env.lane, won, env.atMs)
            }
        } catch (_: Throwable) {}
        // V5.0.6829 — release CausalDedupGate6829 claim on terminal.
        try {
            if (env.lane.isNotBlank() && env.mint.isNotBlank()) {
                CausalDedupGate6829.releaseIntent(env.mode, env.mint, env.lane, env.tradeId)
            }
        } catch (_: Throwable) {}
        // V5.0.6475 — never ACK at publish time. An ACK means the named
        // consumer actually accepted/processed this envelope. Delivery is
        // responsible for adding it; missing/unwired consumers must remain
        // visible in parity instead of reporting a false zero-free bus.
        try { PipelineHealthCollector.labelInc("FINALIZED_BUS_AWAITING_CONSUMER_ACK_6475") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.6465 §P0-#2 — publish + drive per-consumer work.
     *
     * `deliver(consumer, env)` is called for each registered consumer;
     * a `false` return means the consumer refused the delivery unless it
     * explicitly marked the trade EXCLUDED. Only TRUE creates an ACK.
     */
    private val deliveryInFlight6734 = ConcurrentHashMap.newKeySet<Pair<String, String>>()

    private val retryAfter7863 = ConcurrentHashMap<Pair<String, String>, Long>()

    // V5.0.9465: initial publication and commit listeners can run on the sell caller.
    // Supersedes the assumption that adding a canonical consumer made its I/O off-thread.
    // Only this new checkpoint consumer defers to the EXISTING retry worker; no new queue/worker.
    private class ModeRetryPass9465(val held: Boolean, var bookAttempted: Boolean = false, var correspondenceAttempts9864: Int = 0, var correspondenceWrites9864: Int = 0, var exactPolicyAttempts9866: Int = 0, var exactPolicyWrites9866: Int = 0)
    private val retryWorker9465 = ThreadLocal<ModeRetryPass9465>()
    internal fun modeLearningWorkerEligible9465(): Boolean =
        retryWorker9465.get()?.let { !it.held && !it.bookAttempted } == true

    internal fun reserveModeBookAttempt9465(): Boolean {
        val pass = retryWorker9465.get() ?: return false
        if (pass.held || pass.bookAttempted) return false
        pass.bookAttempted = true
        return true
    }

    // A small independent budget; never add checkpoint fsync to a SELL caller or commit callback.
    private const val PAPER_CORRESPONDENCE_BATCH_9864 = 32
    private const val PAPER_CORRESPONDENCE_WRITES_9864 = 8
    internal fun paperCorrespondenceWorkerEligible9864(): Boolean =
        retryWorker9465.get()?.let { !it.held && it.correspondenceAttempts9864 < PAPER_CORRESPONDENCE_BATCH_9864 &&
            it.correspondenceWrites9864 < PAPER_CORRESPONDENCE_WRITES_9864 } == true

    private fun reservePaperCorrespondence9864(): Boolean {
        val pass = retryWorker9465.get() ?: return false
        if (!paperCorrespondenceWorkerEligible9864()) return false
        pass.correspondenceAttempts9864++
        return true
    }

    /** The bridge has passed all cheap exclusions and may attempt a durable grade. */
    internal fun notePaperCorrespondenceWriteAttempt9864() {
        retryWorker9465.get()?.let { it.correspondenceWrites9864++ }
    }

    // Exact policy learner has its own bounded retry budget; no SELL caller runs SQLite.
    private fun exactPolicyWorkerEligible9866(): Boolean =
        retryWorker9465.get()?.let { !it.held && it.exactPolicyAttempts9866 < 32 && it.exactPolicyWrites9866 < 4 } == true

    private fun reserveExactPolicy9866(): Boolean {
        val pass = retryWorker9465.get() ?: return false
        if (!exactPolicyWorkerEligible9866()) return false
        pass.exactPolicyAttempts9866++
        return true
    }
    internal fun noteExactPolicyWrite9866() { retryWorker9465.get()?.let { it.exactPolicyWrites9866++ } }

    /** Read-only protection for any still-unsettled canonical position's stamp. No extra queue or envelope store. */
    internal fun paperCorrespondenceSettled9864(positionId: String): Boolean =
        consumerAcks[PaperCorrespondence9018.CONSUMER_9864]?.contains(positionId) == true ||
            isExcluded(PaperCorrespondence9018.CONSUMER_9864, positionId)

    /** Synchronous scope only: no suspension may retain permission on a pooled coroutine thread. */
    internal fun <T> withRetryWorker9465(block: () -> T): T {
        val previous = retryWorker9465.get()
        retryWorker9465.set(ModeRetryPass9465(com.lifecyclebot.engine.LiveFirst9269.holds9453(
            "mode_entry9465", 31_000L, path = false)))
        return try { block() } finally {
            if (previous == null) retryWorker9465.remove() else retryWorker9465.set(previous)
        }
    }

    private fun deliverOne6734(name: String, env: Envelope, deliver: (String, Envelope) -> Boolean) {
        // Pending remains on the same immutable bus until requestRetry6486 drives this consumer.
        // Pressure/quota deferral is not a delivery failure. Check before even the durable ACK lookup;
        // every other consumer keeps its original path, and a real attempted failure retains its backoff.
        if (name == "ModeLearning9465" && !modeLearningWorkerEligible9465()) rememberPending9540(name, env.tradeId)
        if (name == "ModeLearning9465" && !modeLearningWorkerEligible9465()) return
        // Most of a replay is already terminal. Avoid a Pair, in-flight node and
        // persistence lookups for each settled consumer. Pending work still rechecks
        // under the delivery claim, including persisted exclusions before ACKs.
        if (isExcluded(name, env.tradeId) || consumerAcks[name]?.contains(env.tradeId) == true) {
            settlePending9540(name, env.tradeId)
            return
        }
        if (name == PaperCorrespondence9018.CONSUMER_9864 && !reservePaperCorrespondence9864()) {
            rememberPending9540(name, env.tradeId)
            return
        }
        if (name == com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER && !reserveExactPolicy9866()) {
            rememberPending9540(name, env.tradeId)
            return
        }
        val key = name to env.tradeId
        if ((retryAfter7863[key] ?: 0L) > System.currentTimeMillis()) {
            rememberPending9540(name, env.tradeId)
            return
        }
        if (!deliveryInFlight6734.add(key)) {
            rememberPending9540(name, env.tradeId)
            return
        }
        try {
            val acks = consumerAcks[name] ?: run {
                rememberPending9540(name, env.tradeId)
                return
            }
            if (isExcluded(name, env.tradeId)) {
                settlePending9540(name, env.tradeId)
                return
            }
            // V5.0.8858 — an exclusion already on disk is terminal, exactly as a durable ACK is on the next line.
            if (CanonicalFinalityPersistence6486.hasExclusion8858(name, env.tradeId)) {
                if (consumerExcluded[name]?.add(env.tradeId) == true) consumerParityRevision7494.incrementAndGet()
                settlePending9540(name, env.tradeId)
                return
            }
            if (env.tradeId in acks || CanonicalFinalityPersistence6486.hasAck6486(name, env.tradeId)) {
                acks.add(env.tradeId)
                settlePending9540(name, env.tradeId)
                return
            }
            val ok = try { deliver(name, env) } catch (_: Throwable) { false }
            when {
                isExcluded(name, env.tradeId) -> { settlePending9540(name, env.tradeId); acks.remove(env.tradeId) }
                ok -> {
                    settlePending9540(name, env.tradeId)
                    acks.add(env.tradeId)
                    CanonicalFinalityPersistence6486.recordAck6486(name, env.tradeId)
                    try { PipelineHealthCollector.labelInc("FINALIZED_BUS_CONSUMER_ACKED_${name}_6475") } catch (_: Throwable) {}
                }
                else -> {
                    retryAfter7863[key] = System.currentTimeMillis() + 30_000L
                    acks.remove(env.tradeId)
                    // Reinsert at the tail. A permanently failing consumer cannot starve later
                    // immutable terminals, while its own identity remains retryable after backoff.
                    rememberPending9540(name, env.tradeId)
                    try { PipelineHealthCollector.labelInc("FINALIZED_BUS_CONSUMER_DELIVERY_FAILED_${name}_6465") } catch (_: Throwable) {}
                }
            }
        } finally {
            deliveryInFlight6734.remove(key)
        }
    }

    fun deliverToConsumers(env: Envelope, deliver: (String, Envelope) -> Boolean) {
        if (env.tradeId.isBlank()) return
        val canonical = canonicalSeen[env.tradeId] ?: return
        // A retry must deliver the exact first-published immutable envelope.
        for (name in consumerAcks.keys) deliverOne6734(name, canonical, deliver)
    }

    /**
     * Remove at most [limit] due identities from one consumer's unresolved queue.
     * Selection is round-robin and allocation is proportional to the batch, never retained history.
     * Delivery either settles the ID or puts a refusal at the tail.
     */
    internal fun retryBatch9540(name: String, now: Long = System.currentTimeMillis(), limit: Int = RETRY_BATCH_9540): List<Envelope> {
        if (limit <= 0) return emptyList()
        val pending = pendingRetries9540[name] ?: return emptyList()
        val batchLimit = minOf(limit, RETRY_BATCH_9540)
        val selected = ArrayList<Envelope>(batchLimit)
        synchronized(pending) {
            val population = pending.size
            var visited = 0
            while (visited < population && selected.size < batchLimit) {
                val iterator = pending.iterator()
                if (!iterator.hasNext()) break
                val id = iterator.next()
                iterator.remove()
                visited++
                retryIdsVisited9540.incrementAndGet()
                val env = canonicalSeen[id]
                val settled = env == null || isExcluded(name, id) || consumerAcks[name]?.contains(id) == true
                when {
                    settled -> retryAfter7863.remove(name to id)
                    (retryAfter7863[name to id] ?: 0L) > now -> pending.add(id)
                    else -> {
                        selected.add(env!!)
                        retryIdsSelected9540.incrementAndGet()
                    }
                }
            }
        }
        return selected
    }

    fun redeliverPending6486() {
        for (name in consumerAcks.keys) {
            // Mode preserves its owner-priority/budget ordering below. Every other consumer receives
            // a fair bounded queue slice instead of the former complete history cross-product.
            if (name == "ModeLearning9465") continue
            if (name == PaperCorrespondence9018.CONSUMER_9864 && !paperCorrespondenceWorkerEligible9864()) continue
            if (name == com.lifecyclebot.engine.ExactPolicyChallenger9866.CONSUMER && !exactPolicyWorkerEligible9866()) continue
            val limit = if (name == PaperCorrespondence9018.CONSUMER_9864) PAPER_CORRESPONDENCE_BATCH_9864 else RETRY_BATCH_9540
            for (env in retryBatch9540(name, limit = limit))
                deliverOne6734(name, env, FinalizedBusConsumerBridge6465::deliver)
        }
        if (retryWorker9465.get()?.held == false) {
            for (env in modeRetryBatch9465())
                deliverOne6734("ModeLearning9465", env, FinalizedBusConsumerBridge6465::deliver)
        }
    }

    private data class ModeRetryCandidate9465(val env: Envelope, val due: Long, val excludedByOwner: Boolean)

    /** Same 32-attempt scale as pending(); only one may mutate the Mode book. No retained queue or dropped row. */
    private fun modeRetryBatch9465(): List<Envelope> {
        val acks = consumerAcks["ModeLearning9465"] ?: return emptyList()
        val pending = pendingRetries9540["ModeLearning9465"] ?: return emptyList()
        val now = System.currentTimeMillis()
        val batch = ArrayList<ModeRetryCandidate9465>(32)
        synchronized(pending) {
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val id = iterator.next()
                val env = canonicalSeen[id]
                if (env == null || id in acks || isExcluded("ModeLearning9465", id)) {
                    iterator.remove()
                    retryAfter7863.remove("ModeLearning9465" to id)
                    continue
                }
                val due = retryAfter7863["ModeLearning9465" to id] ?: 0L
                if (due > now) continue
                // Use this owner's existing pure eligibility, not return sign or a new admission policy.
                val excluded = !env.learningEligible || LearningEpoch8164.preEpoch8164(env.atMs) ||
                    com.lifecyclebot.engine.ModeLearning.terminalExclusion9465(env) != null
                var at = 0
                while (at < batch.size) {
                    val earlier = batch[at]
                    val comesFirst = when {
                        earlier.excludedByOwner != excluded -> !earlier.excludedByOwner
                        earlier.due != due -> earlier.due < due
                        earlier.env.atMs != env.atMs -> earlier.env.atMs > env.atMs
                        else -> earlier.env.tradeId <= env.tradeId
                    }
                    if (!comesFirst) break
                    at++
                }
                if (at < 32) {
                    if (batch.size == 32) batch.removeAt(31)
                    batch.add(at, ModeRetryCandidate9465(env, due, excluded))
                }
            }
        }
        return batch.map { it.env }
    }

    private fun modeRetryPending9465(): Boolean {
        val pending = pendingRetries9540["ModeLearning9465"] ?: return false
        return synchronized(pending) { pending.isNotEmpty() }
    }

    private fun retryPending9540(): Boolean {
        for (pending in pendingRetries9540.values) {
            if (synchronized(pending) { pending.isNotEmpty() }) return true
        }
        return false
    }

    fun requestRetry6486() {
        if (!retryRunning6486.compareAndSet(false, true)) return
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                do {
                    // The former 2/4/6/8-second loop ended before the 30-second
                    // consumer backoff, permanently stranding recoverable outcomes.
                    kotlinx.coroutines.delay(31_000L)
                    withRetryWorker9465 { redeliverPending6486() }
                } while (retryPending9540())
            } finally {
                retryRunning6486.set(false)
                // V5.0.9465: a Mode terminal can arrive after the last scan but before this reset.
                // Handoff through the same CAS/scheduled 31-second worker; never redeliver inline or spin.
                if (modeRetryPending9465()) requestRetry6486()
                if (!modeRetryPending9465() && retryPending9540()) requestRetry6486()
            }
        }
    }

    fun ack(consumer: String, tradeId: String) {
        if (tradeId.isBlank()) return
        registerConsumer(consumer)
        val removedEx7494 = consumerExcluded[consumer]?.remove(tradeId) == true
        exclusionReasons.remove("$consumer|$tradeId")
        val addedAck7494 = consumerAcks[consumer]?.add(tradeId) == true
        if (removedEx7494 || addedAck7494) consumerParityRevision7494.incrementAndGet()
        settlePending9540(consumer, tradeId)
        CanonicalFinalityPersistence6486.recordAck6486(consumer, tradeId)
    }

    /** Trade IDs the bus has seen but this consumer has neither processed nor explicitly excluded. */
    fun pending(consumer: String, limit: Int = 32): List<String> {
        // ConcurrentHashMap's inherited contains() has ambiguous value semantics in Kotlin.
        // Ask for the key explicitly so release compilation and pending ownership agree.
        if (limit <= 0 || !consumerAcks.containsKey(consumer)) return emptyList()
        val pending = pendingRetries9540[consumer] ?: return emptyList()
        return synchronized(pending) { pending.take(limit) }
    }

    fun canonicalUnique(): Int = canonicalSeen.size

    /** Has the bus already accepted this terminal (tradeId)? */
    fun seen(tradeId: String): Boolean = tradeId.isNotBlank() && canonicalSeen.containsKey(tradeId)

    /** Unique completed positions, never predicate-read or replay counters. */
    // V5.0.9026 — built once per bus revision and mode (it was filtered, sorted and de-duplicated over every stored close
    // on each call: EntryEconomics8329.laneCloses8329 asks per candidate — 1.4 s of the owner's 30 s CPU sample). The
    // newest envelope of a position is the same whether "since" is applied before or after the de-duplication.
    fun terminalEnvelopes7863(mode: String, sinceMs: Long = 0L): List<Envelope> {
        val key = mode.trim().lowercase()
        val revision = canonicalRevision7493.get()
        val cached = terminals9026[key]?.takeIf { it.revision == revision }?.list
        val all = cached ?: terminalsOf9026(mode).also { if (canonicalRevision7493.get() == revision) terminals9026[key] = Terminals9026(revision, it) }
        if (cached != null) terminalReuse9026.incrementAndGet() else terminalBuilds9026.incrementAndGet()
        return if (sinceMs <= 0L) all else all.filter { it.atMs >= sinceMs }
    }

    private class Terminals9026(val revision: Long, val list: List<Envelope>)
    private val terminals9026 = ConcurrentHashMap<String, Terminals9026>()
    private val terminalReuse9026 = AtomicLong(0L); private val terminalBuilds9026 = AtomicLong(0L)
    // Session-only and bounded even during cold start. No whole-history sort or
    // per-mint pooling. Each slot is one terminal, including unavailable economics.
    internal fun advisorCloses9482(from: Long, now: Long, source: Collection<Envelope> = canonicalSeen.values): String {
        if (from !in 1L..now) return ""
        val recent = ArrayList<Envelope>(8)
        for (row in source) {
            if (!row.terminal || !row.mode.equals("LIVE", true) || row.atMs !in from..now) continue
            val id = row.positionId.ifBlank { row.tradeId }
            if (id.isBlank()) continue
            val same = recent.indexOfFirst { it.positionId.ifBlank { it.tradeId } == id }
            if (same >= 0) {
                if (recent[same].atMs >= row.atMs) continue
                recent.removeAt(same)
            }
            val at = recent.indexOfFirst { it.atMs < row.atMs }.let { if (it < 0) recent.size else it }
            if (at >= 8) continue
            if (recent.size == 8) recent.removeAt(7)
            recent.add(at, row)
        }
        return recent.joinToString("\n") { r ->
            val valid = r.learningEligible && r.realizedReturnPct.isFinite() && r.realizedPnlSol.isFinite()
            val outcome = when {
                r.exitReason.startsWith("MANUAL", ignoreCase = true) -> "manual exit excluded from automatic exit evaluation"
                valid -> "returnPct=${r.realizedReturnPct}"
                else -> "unavailable"
            }
            "realised: LIVE ageMs=${now - r.atMs} lane=${r.lane.take(32)} holdMs=${r.holdingTimeMs} $outcome"
        }
    }

    private fun terminalsOf9026(mode: String): List<Envelope> =
        canonicalSeen.values.asSequence().filter {
            it.terminal && it.mode.equals(mode, true) && it.realizedPnlSol.isFinite() && it.realizedReturnPct.isFinite()
        }.sortedByDescending { it.atMs }.distinctBy { it.positionId.ifBlank { it.tradeId } }.toList()
    fun terminalCacheLine9026(): String = "terminals9026[reused=${terminalReuse9026.get()} built=${terminalBuilds9026.get()}]"

    /**
     * Reporting-only census of retained terminal positions, including unknown SOL or return.
     * Missing economics must remain visible in counts and make incomplete report totals unavailable.
     * Trading and learning readers retain the finite-economics contract of [terminalEnvelopes7863].
     */
    internal fun reportTerminalCensus9330(mode: String, sinceMs: Long = 0L): List<Envelope> {
        // Match the predicate's case-insensitive mode equality; whitespace is not a different mode's alias.
        val key = mode.lowercase()
        val revision = canonicalRevision7493.get()
        val cached = reportTerminals9330[key]?.takeIf { it.revision == revision }?.list
        val all = cached ?: canonicalSeen.values.asSequence()
            .filter { it.terminal && it.mode.equals(mode, true) }
            .sortedByDescending { it.atMs }
            .distinctBy { it.positionId.ifBlank { it.tradeId } }
            .toList().also {
                if (canonicalRevision7493.get() == revision) reportTerminals9330[key] = ReportTerminals9330(revision, it)
            }
        return if (sinceMs <= 0L) all else all.filter { it.atMs >= sinceMs }
    }

    private class ReportTerminals9330(val revision: Long, val list: List<Envelope>)
    private val reportTerminals9330 = ConcurrentHashMap<String, ReportTerminals9330>()

    /** Report only. The live terminal publisher keys the entry snapshot by the closed position ID. */
    internal fun reportEntrySetup9886(positionId: String, mint: String, rows: Map<String, Envelope> = canonicalSeen): String? {
        if (positionId.isBlank() || mint.isBlank()) return null
        val row = rows[positionId] ?: return null
        if (!row.terminal || !row.mode.equals("live", true) || row.proofState != "LIVE_FINALIZED" ||
            row.tradeId != positionId || row.positionId != positionId || row.mint != mint) return null
        return row.entrySetup.takeIf { it.isNotBlank() }
    }


    /**
     * V5.0.7018 — the positionIds this bus has actually seen.
     *
     * AcceptanceInvariantAudit6441 compares closedPositions().size against
     * canonicalUnique() and, when they differ, reports "closed=174, bus=173".
     * Twenty-three audit runs in the operator's 5.0.7012 snapshot, twenty-three
     * failures, and not one of them says WHICH closed position never reached
     * the bus — so the same one trade has been un-findable for the whole
     * session. Envelope has carried positionId since 6464; nothing exposed it.
     */
    private data class CanonicalProjectionCache7497(
        val revision: Long,
        val positionIds: Set<String>,
        val earliestAtMs: Long?,
    )
    private val canonicalProjectionCache7497 =
        java.util.concurrent.atomic.AtomicReference<CanonicalProjectionCache7497?>(null)

    private fun canonicalProjection7497(): CanonicalProjectionCache7497 {
        val revision7497 = canonicalRevision7493.get()
        canonicalProjectionCache7497.get()?.let { c ->
            if (c.revision == revision7497) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_CANONICAL_PROJECTION_REUSED_7497") } catch (_: Throwable) {}
                return c
            }
        }
        val values7497 = canonicalSeen.values.toList()
        val built7497 = CanonicalProjectionCache7497(
            revision = revision7497,
            positionIds = values7497.mapNotNullTo(HashSet()) { it.positionId.ifBlank { null } },
            earliestAtMs = values7497.asSequence().map { it.atMs }.filter { it > 0L }.minOrNull(),
        )
        if (canonicalRevision7493.get() == revision7497) canonicalProjectionCache7497.set(built7497)
        return built7497
    }

    fun canonicalPositionIds7018(): Set<String> = canonicalProjection7497().positionIds

    /** V5.0.7433 — lower bound of surviving finalized-bus history. */
    fun earliestCanonicalAtMs7433(): Long? = canonicalProjection7497().earliestAtMs
    fun consumerUnique(name: String): Int = canonicalSeen.keys.count {
        consumerAcks[name]?.contains(it) == true && !isExcluded(name, it)
    }
    fun consumerExcludedUnique(name: String): Int = canonicalSeen.keys.count { isExcluded(name, it) }

    /** V5.0.7809 — per-POSITION parity inside an explicit position scope. */
    data class ScopedParity7809(val busPositions: Int, val processed: Int, val excluded: Int)

    /**
     * V5.0.7809 — AcceptanceInvariantAudit6441 §4 compares canonical CLOSED
     * positions to the bus. The bus is keyed by tradeId and can also hold
     * envelopes whose canonical row no longer exists (paper rebuild, aborted
     * entry), so whole-bus counts are not comparable to a position population.
     * Count distinct positionIds inside [scope] instead; a position is
     * processed when some envelope for it is ACKed (not excluded) by
     * [consumer], excluded when it is explicitly EXCLUDED.
     */
    fun scopedParity7809(consumer: String, scope: Set<String>): ScopedParity7809 {
        val bus = HashSet<String>(); val processed = HashSet<String>(); val excluded = HashSet<String>()
        for ((tradeId, env) in canonicalSeen) {
            val pid = env.positionId
            if (pid !in scope) continue
            bus.add(pid)
            if (isExcluded(consumer, tradeId)) excluded.add(pid)
            else if (consumerAcks[consumer]?.contains(tradeId) == true) processed.add(pid)
        }
        processed.removeAll(excluded)
        return ScopedParity7809(bus.size, processed.size, excluded.size)
    }

    data class Parity(
        val canonicalUnique: Int,
        val perConsumer: Map<String, Int>,
        val excludedByConsumer: Map<String, Int>,
        val missingByConsumer: Map<String, List<String>>,
        val zeroConsumers: List<String>,
    )

    private data class ParityCache7494(val canonicalRevision: Long, val consumerRevision: Long, val value: Parity)
    private val parityCache7494 = java.util.concurrent.atomic.AtomicReference<ParityCache7494?>(null)

    fun parity(): Parity {
        val canonicalRev7494 = canonicalRevision7493.get()
        val consumerRev7494 = consumerParityRevision7494.get()
        parityCache7494.get()?.let { c ->
            if (c.canonicalRevision == canonicalRev7494 && c.consumerRevision == consumerRev7494) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_PARITY_REUSED_7494") } catch (_: Throwable) {}
                return c.value
            }
        }
        val perConsumer = consumerAcks.keys.associateWith(::consumerUnique)
        val excludedCounts = consumerExcluded.keys.associateWith(::consumerExcludedUnique)
        val missing = consumerAcks.mapValues { (name, acks) ->
            val excluded = consumerExcluded[name] ?: emptySet<String>()
            canonicalSeen.keys.filter { it !in acks && it !in excluded }.take(10).map { it.take(20) }
        }
        val zeros = consumerAcks.filter { it.value.isEmpty() && canonicalSeen.isNotEmpty() }.keys.toList()
        if (zeros.isNotEmpty()) {
            try {
                ForensicLogger.lifecycle(
                    "FINALIZED_BUS_ZERO_CONSUMERS_6464",
                    "canonical=${canonicalSeen.size} zeroConsumers=${zeros.joinToString(",")} excluded=${excludedCounts.entries.joinToString(",") { "${it.key}:${it.value}" }}",
                )
                PipelineHealthCollector.labelInc("FINALIZED_BUS_ZERO_CONSUMERS_6464")
            } catch (_: Throwable) {}
        }
        val built7494 = Parity(
            canonicalUnique = canonicalSeen.size,
            perConsumer = perConsumer,
            excludedByConsumer = excludedCounts,
            missingByConsumer = missing,
            zeroConsumers = zeros,
        )
        if (canonicalRevision7493.get() == canonicalRev7494 &&
            consumerParityRevision7494.get() == consumerRev7494
        ) parityCache7494.set(ParityCache7494(canonicalRev7494, consumerRev7494, built7494))
        return built7494
    }

    private fun recentExclusions8167(): String {
        val cutoff = System.currentTimeMillis() - 15L * 60_000L
        return canonicalSeen.values.filter { it.mode.equals("live", true) && it.atMs >= cutoff }
            .sortedByDescending { it.atMs }.take(6).joinToString(";") { e ->
                val reasons = consumerExcluded.keys.mapNotNull { c ->
                    exclusionReasons["$c|${e.tradeId}"]?.let { reason -> c to reason }
                }.groupBy({ it.second }, { it.first })
                "${e.positionId.takeLast(20)}:" + reasons.entries.joinToString("|") {
                    "${it.key.take(100)}[${it.value.sorted().joinToString(",")}]"
                }.ifBlank { "none" }
            }.ifBlank { "none" }
    }

    fun statusLine(): String {
        val p = parity()
        val pending9540 = pendingRetries9540.values.sumOf { pending ->
            synchronized(pending) { pending.size }
        }
        return "canonical=${p.canonicalUnique} publishes=${publishes.get()} duplicates=${duplicates.get()} duplicatePositions8136=${positionDuplicates8136.get()} " +
            "processed=${p.perConsumer.entries.joinToString(",") { "${it.key}=${it.value}" }} " +
            "excluded=${p.excludedByConsumer.entries.joinToString(",") { "${it.key}=${it.value}" }} " +
            "retry9540[pending=$pending9540 visited=${retryIdsVisited9540.get()} selected=${retryIdsSelected9540.get()} batch=$RETRY_BATCH_9540] " +
            "zeroConsumers=${p.zeroConsumers.joinToString(",")} recentLiveExclusions8167=[${recentExclusions8167()}]"
    }

    internal fun resetForTest() {
        hydration8076.clear()
        retryAfter7863.clear()
        pendingRetries9540.clear()
        canonicalSeen.clear(); consumerAcks.clear(); consumerExcluded.clear(); exclusionReasons.clear()
        publishes.set(0L); duplicates.set(0L); canonicalRevision7493.set(0L)
        retryIdsVisited9540.set(0L); retryIdsSelected9540.set(0L)
        positionTerminals8136.clear(); positionDuplicates8136.set(0L)
        consumerParityRevision7494.set(0L); parityCache7494.set(null); canonicalProjectionCache7497.set(null); terminals9026.clear()
        reportTerminals9330.clear()
        retryRunning6486.set(false); deliveryInFlight6734.clear()
    }
}
