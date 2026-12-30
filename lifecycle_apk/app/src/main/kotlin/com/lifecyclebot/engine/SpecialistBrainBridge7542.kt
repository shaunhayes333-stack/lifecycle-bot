package com.lifecyclebot.engine

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.cortex.LaneCheatSheet8323
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.v3.scoring.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max

object SpecialistBrainBridge7542 {
    data class Opinion(
        val lane:String,val eligible:Boolean,val score:Int,val confidence:Int,
        val requestedSizeSol:Double,val reason:String,val setup:String,
        val entryStyle:String,val exitStyle:String,val holdMult:Double=1.0,
        val sizeMult:Double=1.0,val tpMult:Double=1.0,val tools:Set<String> = emptySet(),
        val gradeable:Boolean=true,val authoritative:Boolean=true,
        // V5.0.7948 — cross-lane ownership conviction on the lane's own pass bar;
        // null = bar unknown, arbitration keeps the raw score/confidence.
        val ownershipConviction7948:Double?=null,
        val selectionPriority8522:Double?=null,
        /** V5.0.8535 §P0-07 — the lane's native score BEFORE the 0..100 clip (MOONSHOT scores to 150) and its scale top. */
        val rawScore8535:Int=score,
        val scaleMax8535:Int=100,
        /** V5.0.8535 §P0-06 — the playbook predicate that actually fired for this lane at evaluation (null = none). [setup] is the lane's STYLE plan, not the fired strategy. */
        val firedSetup8535:String?=null,
        val signalAtMs8535:Long=0L,
        val dipRow: com.lifecyclebot.engine.market.DipHistory8535.RowRef? = null,
    )
    data class Snapshot(val mint:String,val fingerprint:Int,val evaluatedAtMs:Long,val opinions:Map<String,Opinion>,
                        val marketInputs8522: SpecialistMarketInputs8522.Read? = null,
                        val originalOpinions8522: Map<String,Opinion> = opinions,
                        val opportunityDecisions8522: Map<String,NativeOpportunityPolicy8522.Decision> = emptyMap(),
                        /** V5.0.9465 — the actual hunter event read by this native evaluation, not a renewed window. */
                        val hunterPickKey9465: String? = null)
    /** The assessment clock stays causal; cache freshness starts only after the build completes. */
    private data class Cached(val snapshot: Snapshot, val completedAtMs9638: Long,
                              val paper: Boolean, val shadow: Boolean, val requestedType: ModeRouter.TradeType?) {
        // Several prints may share one throttled tape revision. Do not reuse the
        // deferral when the observed sixth trade has just completed its sample.
        private val pressureDeferred = !paper && !shadow &&
            snapshot.originalOpinions8522.values.any { it.reason == ChartTurn9727.NATIVE_PRESSURE }
        fun pressureLanded(nowMs: Long) = pressureDeferred && ChartTurn9727.pressureAvailable(snapshot.mint, nowMs)
    }
    private fun shadowContext() = com.lifecyclebot.engine.truth.FdgGate8365.shadowOnly8393()
    private val cache=ConcurrentHashMap<String,Cached>()
    private val initialized=AtomicBoolean(false)
    private const val CACHE_MS=2500L
    private val called=ConcurrentHashMap<String,AtomicLong>()
    private val allowed=ConcurrentHashMap<String,AtomicLong>()
    private val rejected=ConcurrentHashMap<String,AtomicLong>()
    private val errors=ConcurrentHashMap<String,AtomicLong>()
    private val lastOpinion=ConcurrentHashMap<String,Opinion>()

    private fun bump(m:ConcurrentHashMap<String,AtomicLong>,lane:String){m.computeIfAbsent(lane){AtomicLong(0)}.incrementAndGet()}
    private val NO_GRADE_TOKENS_9655 = arrayOf(
        "ALREADY_", "MAX_", "DAILY_LIMIT", "RECENT_", "HYDRATING", "DISABLED", "POSITION_ACTIVE", "COOLDOWN", "WAIT_FOR_"
    )
    // V5.0.9662 — hoisted immutable tag sets (avoids 11 LinkedHashSets + vararg arrays per evaluateLocal8522 pass).
    private val TAGS_QUALITY_9662 = setOf("QUALITY_DEPTH", "HOLDER_DISTRIBUTION", "V3")
    private val TAGS_BLUECHIP_9662 = setOf("BLUECHIP_DEPTH", "MCAP_LIQ_SANITY", "SWING")
    private val TAGS_SHITCOIN_9662 = setOf("MEME_EDGE", "BUNDLE", "SOCIAL_CACHE", "GRADUATION")
    private val TAGS_EXPRESS_9662 = setOf("EXPRESS", "MOMENTUM_1H", "PRICE_5M", "VOLUME_ACCELERATION")
    private val TAGS_MOONSHOT_9662 = setOf("MOONSHOT", "RUNNER", "LAUNCH_PHASE", "MFE_TRAIL")
    private val TAGS_SNIPER_9662 = setOf("SNIPER", "LAUNCH_PHASE", "BUYER_BREADTH", "DEV_FLOW")
    private val TAGS_DIP_9662 = setOf("DIP_RECLAIM", "BOUNCE", "VOLUME_RETURN")
    private val TAGS_MANIP_9662 = setOf("MANIPULATION", "BUNDLE", "ORDER_FLOW")
    private val TAGS_TREASURY_9662 = setOf("TREASURY_BRAIN", "MOMENTUM_5M_15M", "EMA_FAN", "DEPTH")
    private val TAGS_CASHGEN_9662 = setOf("CASHGEN", "LIQUIDITY_DEPTH", "ORDER_FLOW", "TURNOVER")
    private val TAGS_CYCLIC_9662 = setOf("CYCLIC", "COMPOUND", "V3", "SELLABILITY")
    private val HISTORY_UNOBSERVED_9662 = listOf("history:UNOBSERVED")
    private fun noGrade(reason: String): Boolean {
        if (NativeLaneConstraints8521.missingData8521(reason)) return true
        for (i in NO_GRADE_TOKENS_9655.indices) {
            if (reason.contains(NO_GRADE_TOKENS_9655[i], ignoreCase = true)) return true
        }
        return false
    }
    // V5.0.8535 §P0-07 — `record` ran inside `op`, as each opinion was first constructed, so NATIVE_BRAIN_ALLOW /
    // nativeAllow counted PRE-review positives that the cap, age, missing-input, retirement, grab-lane and opportunity
    // reviews later rewrote (8529: QUALITY 1,068 "allows", 0 owner-selected). The pre-review count keeps its own name;
    // the 7542 counters and lastOpinion now read the FINAL effective opinion (recordFinal8535, after every review).
    private fun recordPre8535(o:Opinion){try{
        PipelineHealthCollector.labelInc(if(o.eligible)"NATIVE_BRAIN_PRE_REVIEW_ALLOW_8535_${o.lane}" else "NATIVE_BRAIN_PRE_REVIEW_REJECT_8535_${o.lane}")
    }catch(_:Throwable){}}
    private fun recordFinal8535(o:Opinion){lastOpinion[o.lane]=o;bump(called,o.lane);bump(if(o.eligible)allowed else rejected,o.lane);try{
        PipelineHealthCollector.labelInc("NATIVE_BRAIN_CALLED_7542_${o.lane}")
        PipelineHealthCollector.labelInc(if(o.eligible)"NATIVE_BRAIN_ALLOW_7542_${o.lane}" else "NATIVE_BRAIN_REJECT_7542_${o.lane}")
    }catch(_:Throwable){}}
    private fun op(lane:String,eligible:Boolean,score:Int,confidence:Int,size:Double,reason:String,setup:String,entry:String,exit:String,hold:Double=1.0,sizeMult:Double=1.0,tp:Double=1.0,tools:Set<String> = emptySet(),scaleMax:Int=100)=
        Opinion(lane,eligible,score.coerceIn(0,100),confidence.coerceIn(0,100),size.coerceAtLeast(0.0),reason,setup,entry,exit,hold,sizeMult,tp,tools+"NATIVE_BRAIN_7542",!noGrade(reason),true,
            rawScore8535=score.coerceAtLeast(0),scaleMax8535=scaleMax.coerceAtLeast(100)).also(::recordPre8535)

    /**
     * V5.0.8535 §P0-06 — the identity an admission may carry for a native opinion: the playbook predicate that FIRED, else
     * the native rule that decided (its reason text), never the lane's hard-coded style label (VOLUME_IGNITION_SCALP /
     * DIAMOND_HANDS_RUNNER …), which described the exit plan and not the event. Null = nothing fired and nothing decided.
     */
    private fun namesSetup(value: String): Boolean = when (val id = value.trim().uppercase()) {
        "", "NONE", "ALLOW", "UNKNOWN", "NO_SETUP", "NO_TRIGGER" -> false
        else -> !id.endsWith("_NATIVE_ALLOW")
    }

    fun nativeSetupIdentity8535(o: Opinion): String? =
        o.firedSetup8535?.takeIf(::namesSetup)
            ?: o.reason.takeIf(::namesSetup)?.let { "NATIVE_RULE_8535:${it.take(40)}" }

    /** The playbook predicate that fired for [lane] on [ts] now: the selected executable pick, when it fired. */
    private fun firedSetup8535(ts: TokenState, lane: String, nowMs: Long): String? = try {
        val c = com.lifecyclebot.engine.cortex.LanePlaybook7907.classify8084(ts, lane, nowMs)
        val fired = c?.matched.orEmpty().filter { it != com.lifecyclebot.engine.cortex.LanePlaybook7907.NO_TRIGGER }
        if (fired.isEmpty()) null else {
            val pick = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
            pick?.takeIf { it in fired }
        }
    } catch (_: Throwable) { null }

    /** Current native/admission caller context; an earlier cached setup cannot certify a new liquidity decision. */
    internal fun liquidityContext9467(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis(),
                                      expectedSetup: String? = null): LaneAgeLiquidityTruth8140.LearnedContext9467? {
        if (lane !in LaneAgeLiquidityTruth8140.LEARNED_LIQ_LANES_9467) return null
        val setup = firedSetup8535(ts, lane, nowMs) ?: return null
        if (expectedSetup != null && expectedSetup != setup) return null
        return LaneAgeLiquidityTruth8140.learnedContext9467(ts, lane, setup, nowMs)
    }
    /** V5.0.8031 — READY means electable: the TREASURY role floor (mcap / liquidity) the election applies is applied here too.
     *  V5.0.9894 (R903) — on the liquidity the cycle's native read measured ([liquidityUsd], liquidity9467), the same figure
     *  every other lane in this pass reads, not the last value written on the token. */
    internal fun treasuryFloorOk8031(mcapUsd: Double, liquidityUsd: Double): Boolean =
        mcapUsd >= TreasuryScannerFeed.MIN_TREASURY_MCAP && liquidityUsd >= TreasuryScannerFeed.MIN_TREASURY_LIQUIDITY
    /** Pure (V5.0.8048): may the veto audit retire this native refusal? Never safety, rug, dev, bundle or liquidity rules. */
    /**
     * V5.0.8105 §THE_DOOR_HONOURS_THE_RETIREMENT. 8048 retires a native veto the audit proves is refusing winners, but
     * only in this desk snapshot: the coin turns READY, then the lane's own buy branch in BotService re-runs the same
     * trader AI and stops on the very rule that was retired. 5.0.8098: MANIPULATED NATIVE_READY=1745 nativeAllow=0
     * buyIntent=0 (NATIVE_MCAP_TOO_LOW@MANIPULATED retired 1,685 times); EXPRESS 849 ready / 132 allowed / 0 intent
     * (NO_CONTINUATION retired 612, CHASE_EXTENDED 106). The buy door now applies the same rule: a lane-fit refusal
     * (never safety / rug / liquidity, [nativeRuleRetirable8048]) whose own lane audit is proven winning stands down;
     * FDG, edge, sizing and the buy door still decide.
     */
    fun doorRetires8105(lane: String, eligible: Boolean, reason: String, audit: (String, String) -> Boolean): Boolean {
        if (eligible || reason.isBlank() || !nativeRuleRetirable8048(reason)) return false
        return try { audit("NATIVE_${DecisionReasons8031.rule8031(reason)}", lane.uppercase()) } catch (_: Throwable) { false }
    }

    /**
     * V5.0.8112 — this lane's native refusal of [mint] was retired by the veto audit (8048) in the fresh desk snapshot:
     * the coin belongs to a refused population proven to win in this lane (40+ graded, mean - SE > +2% net).
     */
    fun nativeRetiredFor8112(mint: String, lane: String): Boolean = try {
        val snapshot = cachedSnapshot7650(mint)
        val r = snapshot?.opinions?.get(lane.uppercase())?.reason
        // V5.0.8343 — a grab-lane admit (forming runner on its own evidence) is not held back by the generic score floor either.
        (opportunityDecision8522(mint, lane, snapshot)?.action == NativeOpportunityPolicy8522.Action.TAKE_CANDIDATE) ||
            (r != null && (r.startsWith("NATIVE_VETO_RETIRED_8048") || r.startsWith(RunnerGrabLane8343.REASON_PREFIX_8343) ||
                r.startsWith(EDGE_RETIRED_PREFIX_8869)))   // V5.0.8869
    } catch (_: Throwable) { false }

    /** The immutable operator decision is shared by the elected sheet, lane door and generic soft-score floor. */
    fun opportunityDecision8522(mint: String, lane: String, snapshot: Snapshot? = cachedSnapshot7650(mint),
                                nowMs: Long = System.currentTimeMillis(), token: TokenState? = null): NativeOpportunityPolicy8522.Decision? {
        val key = lane.trim().uppercase().replace("BLUE_CHIP", "BLUECHIP")
        val mode = if (RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE"
        val decision = NativeOpportunityPolicy8522.current8522(snapshot?.opportunityDecisions8522?.get(key), mint, key, mode,
            LaneExecutionCoordinator.candidateVersionFor(mint), com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(mint), nowMs) ?: return null
        val source = decision.source8522 ?: return null
        val current = token ?: HandoffRoute8180.tokenFor8180(mint) ?: return null
        return decision.takeIf { com.lifecyclebot.engine.cortex.Cortex7885.operatorSourceCurrent8522(current, source, nowMs) }
    }

    private fun opportunityReview8522(ts: TokenState, original: Map<String,Opinion>, nowMs: Long, paper: Boolean):
        Pair<Map<String,Opinion>, Map<String,NativeOpportunityPolicy8522.Decision>> {
        val mode = if (paper) "PAPER" else "LIVE"
        val version = LaneExecutionCoordinator.candidateVersionFor(ts.mint)
        val constraints = !ts.position.isOpen && !ts.safety.isBlocked && ts.safety.tier != SafetyTier.HARD_BLOCK &&
            ts.safety.hardBlockReasons.isEmpty() && ts.lastMcap.isFinite() && ts.lastMcap > 0.0 &&
            ts.lastLiquidityUsd.isFinite() && ts.lastLiquidityUsd > 0.0 && ts.lastPrice.isFinite() && ts.lastPrice > 0.0
        val decisions = linkedMapOf<String,NativeOpportunityPolicy8522.Decision>()
        var committee: Map<String, Opinion>? = null
        val effective = original.mapValues { (lane, opinion) ->
            if (!constraints || !NativeOpportunityPolicy8522.canConsider8522(opinion)) opinion else {
                val captured = committee ?: com.lifecyclebot.engine.cortex.FrozenOpinions9645.freeze(original).also { committee = it }
                val projected = com.lifecyclebot.engine.cortex.Cortex7885.operatorOpportunity8522(ts, lane, mode, nowMs, captured)
                val decision = NativeOpportunityPolicy8522.decision8522(opinion, projected.decision.name, projected.rawEdgePct,
                    projected.mint, projected.mode, projected.candidateVersion, projected.featureRevision, nowMs, projected.assessmentAtMs,
                    projected.inputAtMs, projected.mint == ts.mint && projected.lane == lane && projected.candidateVersion == version)
                    ?.copy(source8522 = projected.source8522)
                if (decision != null) decisions[lane] = decision
                NativeOpportunityPolicy8522.apply8522(opinion, decision)
            }
        }
        return effective to decisions
    }

    internal fun nativeScoreReview(opinions: Collection<Opinion>): Boolean {
        if (opinions.any { it.authoritative && it.eligible }) return false
        return opinions.any { o ->
            o.authoritative && o.gradeable && when (o.lane) {
                "MOONSHOT", "EXPRESS" -> o.reason.startsWith("score_", ignoreCase = true) &&
                    o.reason.contains("_below_", ignoreCase = true)
                "SHITCOIN" -> o.reason.startsWith("THRESHOLD_FAIL: score=") &&
                    o.reason.substringAfter("failed=", "") in setOf("score", "score+conf")
                else -> false
            }
        }
    }

    fun nativeRuleRetirable8048(reason:String):Boolean = NativeLaneConstraints8521.mayAdapt8521(reason)

    // ── V5.0.8869 §A_PROVEN_FORECAST_ANSWERS_A_LANE_PREFERENCE ──
    // Owner's 19 Nov dataset (46,000 labelled coins, 15-minute net after cost), every meme lane on 1,000-5,000 coins: the
    // busiest fifth by buys in the last 15 s loses -13 to -20 % against -4 to -8 % for the rest; the biggest run-up fifth
    // -14 to -22 %; the learned forecast ranks the other way round from the tape (+0.19 to +0.28 rank correlation with the
    // outcome) and its +10 % calls paid in every main lane (MOONSHOT n84 +11.8 %, EXPRESS n63 +20.9 %, SHITCOIN n78 +13.6 %,
    // CORE n69 +21.3 %). The lanes' adaptable refusals ask for the tape that loses: EXPRESS NO_CONTINUATION 4,681 and
    // WEAK_BUYS 1,356, SHITCOIN's score floor 2,217 (its refused coins +36.3 %, n31 on the veto audit), TREASURY
    // WEAK_MOMENTUM 741, CASHGEN REJECTED_BUY 728 in the 15:21 session. 8048 retires such a rule for a whole lane once its
    // refused coins are proven winners; this answers it for one coin, when the forecast for that coin in that lane is a
    // proven call (EdgeModel8537.callOf POSITIVE: the lane's own conviction-tier or picks record). Only the refusals 8048
    // may retire (never safety, rug, dev, liquidity, cap, age, data, lifecycle or lane scope); the FDG, the admission, the
    // economics and the buy door still decide.
    const val EDGE_RETIRED_PREFIX_8869 = "NATIVE_EDGE_MODEL_RETIRED_8869:"

    /** Pure: may the forecast answer this native opinion? An authoritative, gradeable no on an adaptable rule. */
    fun edgeMayAnswer8869(o: Opinion): Boolean =
        !o.eligible && o.authoritative && o.gradeable && nativeRuleRetirable8048(o.reason)

    /** Pure: the opinion the forecast's call makes of [o]: eligible on a POSITIVE call it may answer, else null (unchanged). */
    fun edgeStandDown8869(o: Opinion, v: com.lifecyclebot.engine.truth.EdgeModel8537.Verdict?): Opinion? {
        if (v == null || !edgeMayAnswer8869(o) || com.lifecyclebot.engine.truth.EdgeModel8537.callOf(v) != com.lifecyclebot.engine.truth.EdgeModel8537.Call.POSITIVE) return null
        val pred = v.predPct
        val tier = v.conviction8868.takeIf { it.isFinite() }?.let { "tier+${it.toInt()}" } ?: "picks"
        return o.copy(eligible = true, reason = "$EDGE_RETIRED_PREFIX_8869${"%+.1f".format(pred)}%/$tier:${o.reason.take(48)}")
    }

    /** V5.0.8869 — this lane's native no on [mint] was answered by the forecast in the fresh desk snapshot. */
    fun edgeRetiredFor8869(mint: String, lane: String): Boolean = try {
        cachedSnapshot7650(mint)?.opinions?.get(lane.uppercase().replace("BLUE_CHIP", "BLUECHIP"))?.reason?.startsWith(EDGE_RETIRED_PREFIX_8869) == true
    } catch (_: Throwable) { false }
    /**
     * V5.0.9895 §R942 — CORE's voters are the specialists that would take the coin: a lane whose FDG refused THIS coin in the
     * last [SpecialistElection8136.lastFdgRefusal8136] window on its own lane's judgement (not a token-wide wall or a token
     * verdict, [SpecialistOwnership7951.refusalIsJudgement8136]) no longer votes in CORE's ensemble and is no longer the
     * specialist CORE yields to. Before, CORE kept CORE_YIELD_CLEAR_SPECIALIST_OWNER (ineligible) for as long as that lane's
     * native opinion stayed eligible, so the coin had no buyer after the lane it yielded to was refused (29 Dec: AY1MCg
     * +559 %, CORE yielded to EXPRESS, EXPRESS refused at the gate). CORE then reads the coin on its own grounds, and its
     * existing READY claim is the rescue (SpecialistElection8136.cyclePrimary8136). A wall refusal keeps the yield: CORE
     * would meet the same wall.
     */
    internal fun refusedOnOwnJudgement9895(mint: String, lane: String, nowMs: Long): Boolean {
        if (lane == "CORE") return false
        val why = try { SpecialistElection8136.lastFdgRefusal8136(mint, lane, nowMs) } catch (_: Throwable) { null } ?: return false
        return !SpecialistOwnership7951.refusalIsJudgement8136(why, fdg = true)
    }

    /** CORE is formed after the specialist veto review; only its own measured refusal can rescue it. */
    internal fun reviewCoreYield8077(o: Opinion, ownLaneProof: (String, String) -> Boolean): Opinion {
        // V5.0.8343 — CORE's own-ensemble refusal (no specialist took the coin) is audited the same way.
        if (o.lane != "CORE" || o.eligible || !o.authoritative || !o.gradeable ||
            (o.reason != "CORE_YIELD_CLEAR_SPECIALIST_OWNER" && o.reason != RunnerGrabLane8343.CORE_OWN_BAR_8343) || o.score <= 0) return o
        val rule = "NATIVE_${DecisionReasons8031.rule8031(o.reason)}"
        if (!ownLaneProof(rule, o.lane)) return o
        return o.copy(eligible = true, reason = "NATIVE_VETO_RETIRED_8048:${o.reason}")
    }

    /** V5.0.7948 — SHITCOIN passes at score 15-48 while MOONSHOT needs 30-60; arbitrate on each lane's own bar. */
    // V5.0.8535 §P0-07 — the conviction reads the RAW score on the lane's own scale (identical to 7948 on a 100 scale).
    private fun onLaneBar7948(o:Opinion,scoreBar:Int,confBar:Int):Opinion=
        o.copy(ownershipConviction7948=SpecialistExecution7948.laneRelativeConvictionOnScale8535(o.rawScore8535,o.confidence,scoreBar,confBar,o.scaleMax8535))
    private fun err(lane:String,t:Throwable):Opinion{bump(called,lane);bump(errors,lane);try{
        PipelineHealthCollector.labelInc("NATIVE_BRAIN_CALLED_7542_$lane");PipelineHealthCollector.labelInc("NATIVE_BRAIN_ERROR_7542_$lane")
        ForensicLogger.lifecycle("NATIVE_BRAIN_ERROR_7542","lane=$lane error=${t.javaClass.simpleName} message=${t.message?.take(100)?:""}")
    }catch(_:Throwable){};return Opinion(lane,false,0,0,0.0,"BRAIN_ERROR_${t.javaClass.simpleName}","NONE","brain_error","brain_error",gradeable=false,authoritative=false).also{lastOpinion[lane]=it}}

    /**
     * V5.0.7650 - read-only access for higher-order reasoning.
     * Returns only the already-evaluated specialist snapshot; never invokes a
     * trader brain or provider from the oracle/planner path.
     */
    fun cachedSnapshot7650(mint:String, nowMs:Long=System.currentTimeMillis()):Snapshot? {
        val c=cache[mint]?:return null
        if (c.paper != RuntimeModeAuthority.isPaper() || c.shadow != shadowContext()) return null
        return if(completedCacheReadable9638(c.completedAtMs9638,nowMs))c.snapshot else null
    }

    /**
     * 8196: native specialists run upstream of Cortex capture and CandidateAdmission.
     * Warm the two most convincing qualified lanes and request missing observations
     * BEFORE later FDG deferral. Never fabricates market values or grants a trade.
     * The per-mint source coalescer and bounded Cortex pool preserve hot-path budgets.
     */
    /** Qualified native evidence is a 12-lane contract; the Cortex warm pool is separately bounded. */
    internal fun nativeEvidenceLanes8197(snap: Snapshot): List<Opinion> =
        snap.originalOpinions8522.values.filter { NativeOpportunityPolicy8522.canConsider8522(it) }
            .sortedWith(compareByDescending<Opinion> {
                it.ownershipConviction7948?.takeIf { c -> c.isFinite() }
                    ?: maxOf(it.score, it.confidence).toDouble()
            }.thenBy { it.lane })

    /** Warm-cache hits do not spend the two-job budget. Otherwise the same leading two brains are warmed on
     * every pass while qualified lower-ranked lanes never receive a decision-time Cortex assessment. */
    internal fun warmNativeLanes8417(qualified: List<Opinion>, request: (Opinion) -> Boolean): Int {
        var queued = 0
        for (opinion in qualified) {
            if (request(opinion)) queued++
            if (queued >= 2) break
        }
        return queued
    }

    private val primedAt8196 = ConcurrentHashMap<String, Long>()
    private const val PRIME_GAP_MS_8196 = 15_000L
    private fun primeDecisionData8196(ts: TokenState, snap: Snapshot) {
        val nowMs = System.currentTimeMillis()
        val prior = primedAt8196[ts.mint]
        if (prior != null && nowMs - prior in 0L until PRIME_GAP_MS_8196) return
        primedAt8196[ts.mint] = nowMs
        if (primedAt8196.size > 2048) primedAt8196.entries.removeIf { nowMs - it.value > PRIME_GAP_MS_8196 * 4L }
        val qualified = nativeEvidenceLanes8197(snap)
        // At most two NEW jobs; cached or already queued leaders leave room for the next qualified brain.
        warmNativeLanes8417(qualified) { o ->
            try { com.lifecyclebot.engine.cortex.Cortex7885.prewarmNative8196(ts, o.lane) } catch (_: Throwable) { false }
        }
        // All natively qualified specialists, not just those two, require their
        // own missing setup features. Coalesce by mint + feature before asking
        // the existing provider-budgeted refresher; don't fabricate values.
        val missingByFeature = linkedMapOf<String, String>()
        // A lane missing its required history/age/flow cannot qualify yet. It must request that
        // evidence here as well; otherwise only already-qualified lanes ever reach the refresher.
        SpecialistMarketInputs8522.missingNativeInputs8522(snap.opinions.values).forEach { raw ->
            missingByFeature.putIfAbsent(raw.substringBefore(':').lowercase(), raw)
        }
        qualified.forEach { o ->
            try {
                val missing = com.lifecyclebot.engine.cortex.LanePlaybook7907.dataIncomplete8136(ts, o.lane, nowMs).orEmpty()
                if (missing.isNotEmpty()) {
                    missing.forEach { raw ->
                        val key = raw.substringBefore(':').trim().lowercase()
                        if (key.isNotBlank()) missingByFeature.putIfAbsent(key, raw)
                    }
                    PipelineHealthCollector.labelInc("SPECIALIST_UPSTREAM_EVIDENCE_REQUEST_8196_" + o.lane)
                }
            } catch (_: Throwable) {}
        }
        if (missingByFeature.isNotEmpty()) try {
            com.lifecyclebot.engine.cortex.LanePlaybook7907.requestEvidence8153(ts, missingByFeature.values.toList(), nowMs)
        } catch (_: Throwable) {}

    }

    // ── V5.0.8169 — memory: one snapshot per mint ever evaluated stayed resident for the whole process ──
    // No reader trusts a snapshot older than 2 x CACHE_MS (cachedSnapshot7650; evaluate itself only CACHE_MS), so an
    // older one can never be served again: dropping it changes no read. Pruned on insert (at most every 5 s) and by
    // MemoryGuard7977's registry trim ("nativeSnapshots").
    private const val PRUNE_AT_8169=256
    @Volatile private var lastPrune8169=0L
    /** Pure: may a snapshot evaluated at [evaluatedAtMs] still be served at [nowMs]? */
    fun snapshotReadable8169(evaluatedAtMs:Long,nowMs:Long):Boolean=evaluatedAtMs>0L && nowMs-evaluatedAtMs in 0L..CACHE_MS*2L
    internal fun completedCacheReadable9638(completedAtMs:Long,nowMs:Long):Boolean=
        completedAtMs>0L && nowMs-completedAtMs in 0L..CACHE_MS*2L
    fun snapshotCount8169():Int=cache.size
    fun pruneUnreadable8169(nowMs:Long=System.currentTimeMillis()):Int{
        val before=cache.size
        cache.entries.removeIf{!completedCacheReadable9638(it.value.completedAtMs9638,nowMs)}
        return (before-cache.size).coerceAtLeast(0)
    }
    private fun pruneOnInsert8169(nowMs:Long){
        if(cache.size<PRUNE_AT_8169||nowMs-lastPrune8169<5_000L)return
        lastPrune8169=nowMs
        try{pruneUnreadable8169(nowMs)}catch(_:Throwable){}
    }

    data class LaneRuntime7542(val lane:String,val called:Long,val allowed:Long,val rejected:Long,val errors:Long,val eligible:Boolean,val score:Int,val confidence:Int,val authoritative:Boolean,val reason:String)
    fun laneRuntime7542(lane:String):LaneRuntime7542 { val k=lane.uppercase(); val o=lastOpinion[k]; return LaneRuntime7542(k,called[k]?.get()?:0L,allowed[k]?.get()?:0L,rejected[k]?.get()?:0L,errors[k]?.get()?:0L,o?.eligible?:false,o?.score?:0,o?.confidence?:0,o?.authoritative?:false,o?.reason.orEmpty()) }

    private fun ensureInitialized(paper:Boolean){
        val ctx=AATEApp.appContextOrNull()
        if(ctx!=null&&initialized.compareAndSet(false,true)){
            try{QualityTraderAI.init(ctx)}catch(_:Throwable){}
            try{BlueChipTraderAI.init(paper)}catch(_:Throwable){}
            try{ShitCoinTraderAI.init(paper)}catch(_:Throwable){}
            try{ShitCoinExpress.init(paper)}catch(_:Throwable){}
            try{MoonshotTraderAI.init(ctx)}catch(_:Throwable){}
            try{DipHunterAI.init(paper)}catch(_:Throwable){}
            try{ManipulatedTraderAI.init(paper)}catch(_:Throwable){}
            try{CashGenerationAI.init(ctx)}catch(_:Throwable){}
            try{ProjectSniperAI.init(ctx)}catch(_:Throwable){}
            try{CyclicTradeEngine.init(ctx)}catch(_:Throwable){}
            try{PipelineHealthCollector.labelInc("NATIVE_SPECIALIST_RUNTIME_INITIALIZED_7542")}catch(_:Throwable){}
        }
        try{QualityTraderAI.setTradingMode(paper)}catch(_:Throwable){}
        try{BlueChipTraderAI.setTradingMode(paper)}catch(_:Throwable){}
        try{ShitCoinTraderAI.setTradingMode(paper)}catch(_:Throwable){}
        try{ShitCoinExpress.setTradingMode(paper)}catch(_:Throwable){}
        try{MoonshotTraderAI.setTradingMode(paper)}catch(_:Throwable){}
        try{DipHunterAI.setTradingMode(paper)}catch(_:Throwable){}
        try{ManipulatedTraderAI.setTradingMode(paper)}catch(_:Throwable){}
        try{CashGenerationAI.setTradingMode(paper)}catch(_:Throwable){}
    }

    // V5.0.7547 — cache identity must cover the evidence the now-authoritative
    // native brains actually consume. The old fingerprint omitted momentum,
    // volatility, holder/bundle state and Treasury meta fields, allowing a
    // 2.5-second stale ALLOW/VETO to survive a fast lifecycle change.
    // superseded by V5.0.9465 — the old market-only fingerprint omitted a newly armed, replaced or expired hunter event.
    private fun fp(ts: TokenState, paper: Boolean, residents8168: Set<String>, birthFingerprint8521: Int, recentMove: Double?, hunterPickKey9465: String?, nowMs: Long): Int {
        // V5.0.9655 — exact same Int as listOf(...).hashCode() without allocating a 48-slot Object[] or boxing ~24 primitives.
        var h = 1
        h = 31 * h + ts.mint.hashCode()
        h = 31 * h + paper.hashCode()
        h = 31 * h + (try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }).hashCode()
        h = 31 * h + ts.history.size.hashCode()
        h = 31 * h + ts.buyPressureObservedAtMs8084.hashCode()
        h = 31 * h + ts.priceChangeObservedAtMs8084.hashCode()
        // A provider fallback can expire during the native cache window without another write.
        h = 31 * h + LaneInputTruth8236.fresh8491(ts.priceChangeObservedAtMs8084, nowMs).hashCode()
        h = 31 * h + LaneInputTruth8236.fresh8491(ts.buyPressureObservedAtMs8084, nowMs).hashCode()
        h = 31 * h + birthFingerprint8521.hashCode()
        h = 31 * h + (recentMove?.hashCode() ?: 0)
        h = 31 * h + (hunterPickKey9465?.hashCode() ?: 0)
        h = 31 * h + com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(ts.mint).hashCode()
        h = 31 * h + residents8168.hashCode()
        h = 31 * h + (if (ts.lastPrice > 0) (kotlin.math.ln(ts.lastPrice) * 10000).toLong() else 0L).hashCode()
        h = 31 * h + ts.lastMcap.toLong().hashCode()
        h = 31 * h + ts.lastLiquidityUsd.toLong().hashCode()
        h = 31 * h + ts.lastBuyPressurePct.toInt().hashCode()
        h = 31 * h + ts.lastSellPressurePct.toInt().hashCode()
        h = 31 * h + ts.lastPriceChange5m.toInt().hashCode()
        h = 31 * h + (ts.lastV3Score?.hashCode() ?: 0)
        h = 31 * h + (ts.lastV3Confidence?.hashCode() ?: 0)
        h = 31 * h + ts.hourChangeObservedAtMs8506.hashCode()
        h = 31 * h + ts.lastPriceChange1h.hashCode()
        h = 31 * h + ts.lastPriceChange5m.hashCode()
        h = 31 * h + (ts.volatility?.hashCode() ?: 0)
        h = 31 * h + (ts.topHolderPct?.hashCode() ?: 0)
        h = 31 * h + ts.peakHolderCount.hashCode()
        h = 31 * h + ts.meta.momScore.toInt().hashCode()
        h = 31 * h + ts.meta.pressScore.toInt().hashCode()
        h = 31 * h + ts.meta.velocityScore.hashCode()
        h = 31 * h + ts.meta.emafanAlignment.hashCode()
        h = 31 * h + ts.meta.exhaustion.hashCode()
        h = 31 * h + ts.meta.spikeDetected.hashCode()
        h = 31 * h + ts.meta.curveProgress.toInt().hashCode()
        h = 31 * h + ts.safety.checkedAt.hashCode()
        if (com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.inBand9751(ts.lastMcap)) {
            h = 31 * h + PreTradeHardGate.moonshotHolder9751(ts, nowMs).hashCode()
        }
        h = 31 * h + ts.safety.rugcheckScore.hashCode()
        h = 31 * h + ts.safety.firstBlockSupplyPct.toInt().hashCode()
        h = 31 * h + ts.safety.isBlocked.hashCode()
        h = 31 * h + ts.safety.hardBlockReasons.hashCode()
        h = 31 * h + ts.safety.bundleReason.hashCode()
        h = 31 * h + SpecialistMarketInputs8522.riskFingerprint8522(ts)
        h = 31 * h + SpecialistInputParity8527.moonshotInputsHash9655(ts)
        h = 31 * h + ts.sentiment.score.toInt().hashCode()
        h = 31 * h + ts.toolAffinity.hashCode()
        h = 31 * h + ts.source.hashCode()
        h = 31 * h + ts.lastPriceSource.hashCode()
        h = 31 * h + ts.lastPriceDex.hashCode()
        h = 31 * h + ts.tokenMap.creatorOrDevWallet.hashCode()
        h = 31 * h + ts.tokenMap.migratedOrGraduated.hashCode()
        h = 31 * h + (OperatorRegistry.getDevWallet(ts.mint)?.hashCode() ?: 0)
        h = 31 * h + ts.sentiment.isStale.hashCode()
        // V5.0.7556 — cached social metadata presence bits (exact listOf(b1, b2, b3).hashCode(), zero allocation).
        val socialHash = try {
            BirdeyeMetaDataProvider.peekCached(ts.mint)?.let {
                var sh = 1
                sh = 31 * sh + it.twitter.isNotBlank().hashCode()
                sh = 31 * sh + it.telegram.isNotBlank().hashCode()
                sh = 31 * sh + it.website.isNotBlank().hashCode()
                sh
            } ?: 0
        } catch (_: Throwable) { 0 }
        h = 31 * h + socialHash
        return h
    }

    /** The existing cache may be reused only for the same current hunter event. Full identity also protects hash collisions. */
    internal fun snapshotReusable9465(snapshot: Snapshot, fingerprint: Int, nowMs: Long, hunterPickKey: String?): Boolean =
        snapshot.fingerprint == fingerprint && nowMs - snapshot.evaluatedAtMs in 0L..CACHE_MS &&
            snapshot.hunterPickKey9465 == hunterPickKey

    /** Cache reuse starts at completion while [Snapshot.evaluatedAtMs] retains the original evidence clock. */
    internal fun completedCacheReusable9638(snapshot: Snapshot, completedAtMs: Long, fingerprint: Int,
                                              nowMs: Long, hunterPickKey: String?): Boolean =
        snapshot.fingerprint == fingerprint && completedAtMs > 0L && nowMs - completedAtMs in 0L..CACHE_MS &&
            snapshot.hunterPickKey9465 == hunterPickKey

    /** Never publish a slow result under a token/mode/hunter identity that changed during its build. */
    internal fun stableNativePublication9638(startFingerprint: Int, completedFingerprint: Int,
                                              startPaper: Boolean, completedPaper: Boolean,
                                              startHunter: String?, completedHunter: String?): Boolean =
        startFingerprint == completedFingerprint && startPaper == completedPaper && startHunter == completedHunter

    /**
     * V5.0.8180 — the lane an open hand-off names for [mint] reads the coin natively (a hand-off whose receiver is never
     * asked can only expire NAMED_<lane>_NEVER_EVALUATED). Its own rules still decide.
     */
    internal fun handoffScope8180(mint: String): Set<String> = try {
        val h = com.lifecyclebot.engine.truth.AdmissionHandoff8144.handoffOf8144(mint)
        val lane = h?.takeIf { it.open }?.let { it.receiver ?: it.named }
        if (lane.isNullOrBlank()) emptySet() else setOf(lane)
    } catch (_: Throwable) { emptySet() }

    /** V5.0.9655 — avoids allocating 2 intermediate LinkedHashSets when extra scopes are empty. */
    internal fun mergeScopes9655(a: Set<String>, b: Set<String>, c: Set<String>): Set<String> {
        val aEmpty = a.isEmpty()
        val bEmpty = b.isEmpty()
        val cEmpty = c.isEmpty()
        if (bEmpty && cEmpty) return a
        if (aEmpty && cEmpty) return b
        if (aEmpty && bEmpty) return c
        val out = LinkedHashSet<String>(a.size + b.size + c.size)
        if (!aEmpty) out.addAll(a)
        if (!bEmpty) out.addAll(b)
        if (!cEmpty) out.addAll(c)
        return out
    }

    private val launchReaders9296 = setOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED", "CORE")
    private val discoveryBands9296 = LaneCheatSheet8323.LANES_8323.associateWith { lane ->
        LaneCheatSheet8323.mcapMin8323(lane)..LaneCheatSheet8323.mcapMax8323(lane)
    }

    /**
     * V5.0.9894 (R906) — Pure: may a generic desk guess put [lane] on a coin of [mcap] as QUALIFIED? The same band the native
     * scope reads for a coin nobody has nominated: a launch reader owns its fluid minimum (only its ceiling binds, and an
     * unread cap is its to read); every other lane needs a known cap inside its own cheat-sheet band. CORE is a voter of
     * every coin. A real nomination (hunter claim, handoff, wave) still gets its own read through [nativeScope8168].
     */
    internal fun inDiscoveryBand9894(lane: String, mcap: Double): Boolean {
        val key = lane.trim().uppercase().replace("BLUE_CHIP", "BLUECHIP")
        if (key == "CORE") return true
        val band = discoveryBands9296[key] ?: return false
        val knownCap = mcap.isFinite() && mcap > 0.0
        if (!knownCap) return key in launchReaders9296
        if (mcap > band.endInclusive) return false
        return mcap >= band.start || key in launchReaders9296
    }

    /** A mint can reach each fitting native reader before the election. A nomination always gets its own read. */
    internal fun nativeScope8168(mcap: Double, residents: Set<String>, ageMinutes: Double = Double.NaN): Set<String> {
        val knownCap = mcap.isFinite() && mcap > 0.0
        val readers = linkedSetOf<String>()
        for ((lane, band) in discoveryBands9296) {
            if (lane in residents || lane == "CORE") {
                readers += lane
                continue
            }
            if (!knownCap) {
                if (lane in launchReaders9296) readers += lane
                continue
            }
            // Launch scorers own their fluid minimum. A rising launch may first be seen below that floor.
            if (mcap > band.endInclusive || (mcap < band.start && lane !in launchReaders9296)) continue
            if (lane == "CYCLIC" && !(ageMinutes >= LaneCheatSheet8323.CYCLIC_MIN_AGE_HOURS_8323 * 60.0)) continue
            if (lane == "MANIPULATED" && ageMinutes > ManipulatedTraderAI.MAX_AGE_MINUTES_BOOTSTRAP) continue
            readers += lane
        }
        return readers
    }

    fun evaluate(ts:TokenState, classification9686: ModeRouter.Classification? = null):Snapshot {
        val mode = when {
            com.lifecyclebot.engine.truth.FdgGate8365.shadowOnly8393() -> "SHADOW"
            RuntimeModeAuthority.isLive() -> "LIVE"
            RuntimeModeAuthority.isPaper() -> "PAPER"
            else -> "UNKNOWN"
        }
        return com.lifecyclebot.engine.cortex.CortexCoinStack9287.signals(ts.mint,mode) {
            SpecialistBuild8522.local8522(ts.mint) { evaluateLocal8522(ts, classification9686) }
        }
    }

    /** Pure (V5.0.8549): a crypto-desk overlay or any identity that is not a Solana mint key. */
    fun cryptoDeskIdentity8549(mint: String, priceSource: String): Boolean =
        NativeDecisionEnrollment8372.isCryptoDesk(priceSource) ||
            !(try { com.lifecyclebot.network.KeylessRpc8359.solanaKey8458(mint) } catch (_: Throwable) { false })

    /** V5.0.8549 — the lanes the crypto desk reads (CryptoLaneDesk7391); launch-only lanes need Solana chain facts. */
    val CRYPTO_DESK_SCOPE_8549 = setOf("CORE", "EXPRESS", "DIP_HUNTER", "TREASURY", "CASHGEN", "QUALITY", "BLUECHIP", "SHITCOIN", "MOONSHOT")

    /** Pure (V5.0.8549): a crypto-desk identity is read only by the crypto desk's lanes. */
    fun cryptoDeskScope8549(cryptoDesk: Boolean, scope: Set<String>): Set<String> =
        if (cryptoDesk) scope.intersect(CRYPTO_DESK_SCOPE_8549) else scope

    private fun evaluateLocal8522(ts:TokenState, classification9686: ModeRouter.Classification? = null):Snapshot{
        val pre9413 = AllocMeter9261.begin9263()   // V5.0.9413 — measurement only: SHEET_NATIVE_9367 split into its parts
        // V5.0.8399 — a curve token's market cap comes from its own reserves before any specialist judges "mcap unknown".
        // V5.0.8400 §CAPTURED_WITH_THE_TOKEN_AT_DISCOVERY — the one resolver (DiscoveryCapture8400: reserves, price x supply,
        // curve-from-liquidity, else the batched chain read) runs at intake for every source; this is the backstop for a
        // row that reached a specialist still uncapped. 5.0.8399: MOONSHOT NATIVE_MCAP_UNHYDRATED_DEFER=925 with zero
        // MCAP_HYDRATED_FROM_CURVE_8399 — the deferred coins had no reserve observation and nothing else was tried.
        // V5.0.8549 — a crypto-desk identity ("solana|<mint>", CryptoLaneDesk7391) is not a Solana mint: no Solana reader can
        // hydrate it, so none is asked (8542: discoveryMcap uncapped BRIDGE=1807, heliusSupply nonSolana=1807 — the same coins
        // counted as MOONSHOT / MANIPULATED NATIVE_MCAP_UNHYDRATED_DEFER=1807 and sniper BIRTH_METADATA_HYDRATING=1608).
        val cryptoDesk8549 = cryptoDeskIdentity8549(ts.mint, ts.lastPriceSource)
        if (!cryptoDesk8549) try { com.lifecyclebot.engine.truth.DiscoveryCapture8400.captureMcap8400(ts, "BRIDGE") } catch (_: Throwable) {}
        val paper=try{RuntimeModeAuthority.isPaper()}catch(_:Throwable){try{BotRuntimeController.snapshot().paperMode}catch(_:Throwable){true}};ensureInitialized(paper)
        // V5.0.8037 — every native scorer reads ts.lastLiquidityUsd; fill it from the observed value first (LiquidityTruth8037).
        if (!cryptoDesk8549) try { com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) {}
        // V5.0.8094 — a candidate priced more than 15 s ago gets a fresh mark requested before the next cycle.
        if (!cryptoDesk8549) try { com.lifecyclebot.engine.truth.CandidateMarkFresh8094.ensureFresh8094(ts) } catch (_: Throwable) {}
        val now = System.currentTimeMillis()
        // V5.0.9765 — the tape's own buy pressure and 5 m change are written to the coin when first read (LaneInputTruth8236). Read
        // after the fingerprint, they changed it during the build, so a coin's first answer after a trade was never kept and the
        // next question ran every lane again. Read here, the fingerprint already holds what the lanes will read.
        if (!cryptoDesk8549) { LaneInputTruth8236.buyPressure8491(ts, now); LaneInputTruth8236.change5m8491(ts, now) }
        val wave = com.lifecyclebot.engine.market.KineticFlow8506.current(ts.mint, now)
        val residentLanes9655 = try {
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.residentLanes(ts.mint)
        } catch (_: Throwable) { emptySet() }
        val handoff9655 = handoffScope8180(ts.mint)
        val waveReaders9655 = com.lifecyclebot.engine.market.LaneHunter7297.waveReaders8506(ts.mint, now, wave)
        val residentScope7828 = mergeScopes9655(residentLanes9655, handoff9655, waveReaders9655)
        val birthRead8521 = try { com.lifecyclebot.engine.truth.AdmissionBirth8144.readFor8144(ts, now) }
            catch (_: Throwable) { null }
        val hunterPickKey9465 = try { com.lifecyclebot.engine.truth.RunnerHunter9230.activePickKey9311(ts.mint, now) } catch (_: Throwable) { null }
        val f = fp(ts, paper, residentScope7828, NativeLaneAge8521.fingerprint8521(birthRead8521, now), wave?.recentMovePct, hunterPickKey9465, now)
        // superseded by V5.0.9465 — cache[ts.mint]?.snapshot?.let { if (it.fingerprint == f && now - it.evaluatedAtMs in 0L..CACHE_MS) return it }
        // The supplied trade type can change the fresh-launch runner input even
        // when fp is unchanged. A missing classifier requests local classification.
        val shadow = shadowContext()
        val requestedType = classification9686?.tradeType
        try {
            cache[ts.mint]?.let { cached9638 ->
                if (cached9638.paper != paper || cached9638.shadow != shadow ||
                    cached9638.requestedType != requestedType) return@let
                val it = cached9638.snapshot
                if (hunterPickKey9465 == null || it.hunterPickKey9465 != hunterPickKey9465 ||
                    !RunnerGrabLane8343.refreshNative9499(ts, hunterPickKey9465, now)) {
                    if (!cached9638.pressureLanded(now)) {
                        if (completedCacheReusable9638(it, cached9638.completedAtMs9638, f, now, hunterPickKey9465)) return it
                    }
                }
            }
        } finally {
            AllocMeter9261.end9263("NATIVE_PRE_9413", pre9413)
        }
        val inputs9413 = AllocMeter9261.begin9263()
        val marketInputs8522 = SpecialistMarketInputs8522.read8522(ts, now, birthRead8521, wave = wave)
        AllocMeter9261.end9263("NATIVE_INPUTS_9413", inputs9413)
        val lanes9413 = AllocMeter9261.begin9263()
        val nativeHistory8521 = marketInputs8522.history
        val prices = nativeHistory8521.prices
        val recentPrices = nativeHistory8521.recentPrices
        val price = marketInputs8522.price
        val measuredVolume = nativeHistory8521.volumeRatio
        val volVs = measuredVolume ?: 1.0
        val ageEvidence8521 = marketInputs8522.age
        val ageMin = ageEvidence8521.inputMinutes
        val observedBp8491 = marketInputs8522.buyPressurePct
        val observedChange8491 = marketInputs8522.change5mPct
        val bp = observedBp8491 ?: 50.0
        // Native BlueChip/ShitCoin/Express/Manip/CashGen APIs expect signed percent.
        // Producers fixed the historical centered-score bug in 7758; the shared read
        // now also keeps their window/freshness identical to the actual entry doors.
        // V5.0.8348 — ONE continuation read with provenance (ContinuationRead8348): the tape over the coin's own age inside the
        // launch hour, else the 1 h change, the history move, the move since the create price, a 5 m change; else UNOBSERVED.
        val cont8348 = marketInputs8522.continuation
        val mom = marketInputs8522.momentumPct ?: 0.0
        // V5.0.7555 — Express has two directional inputs by design:
        // broad momentum + acute 5m change. Feed the authoritative 1h drift
        // into momentum so the same 5m print is not scored twice.
        // V5.0.8348 — the same order as 7555/8190 (1 h, history, launch price), with the tape first inside the launch hour.
        val expressMomentum7555 = cont8348.pct
        // volatility intentionally stays on its existing 0..100 score scale:
        // DataOrchestrator and these native lanes already use score-like bands.
        val vol=ts.volatility?.takeIf{it.isFinite()}?:abs(ts.meta.avgAtr)
        val v3=marketInputs8522.v3Score;val v3c=marketInputs8522.v3Confidence
        val liquidity9467 = marketInputs8522.nativeRead9645?.liquidity ?: ts.lastLiquidityUsd
        val firedSetups9467 = linkedMapOf<String, String?>()
        fun liquidityContext9467(lane: String): LaneAgeLiquidityTruth8140.LearnedContext9467? {
            val setup = firedSetup8535(ts, lane, now)
            firedSetups9467[lane] = setup
            return LaneAgeLiquidityTruth8140.learnedContext9467(ts, lane, setup, now)
        }
        // V5.0.7552 — unknown data must stay neutral/pending, never masquerade
        // as best-possible holder distribution or a fabricated confirmed RC.
        val top = SpecialistInputParity8527.topHolderPct8527(ts)
        val holders=ts.peakHolderCount.coerceAtLeast(0)
        val rug=ts.safety.rugcheckScore.takeIf{it>=0}?:1
        val shitcoinInputs8527 = SpecialistInputParity8527.shitcoinInputs8527(marketInputs8522, ts.safety.firstBlockSupplyPct)
        val shitcoinEvidence8527 = SpecialistInputParity8527.shitcoinEvidence8527(ts, marketInputs8522)
        val devSelling = SpecialistInputParity8527.namedDevSelling8527(ts)
        val moonshotInputs8527 = SpecialistInputParity8527.moonshotInputs8527(ts)
        val src=ts.source.uppercase();val trending=src.contains("TREND")||ts.toolAffinity.any{it.contains("TREND",true)};val boosted=src.contains("BOOST")||ts.toolAffinity.any{it.contains("BOOST",true)}
        val platform=when{com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) || src.contains("PUMP")->ShitCoinTraderAI.LaunchPlatform.PUMP_FUN;src.contains("RAYDIUM")->ShitCoinTraderAI.LaunchPlatform.RAYDIUM;src.contains("MOONSHOT")->ShitCoinTraderAI.LaunchPlatform.MOONSHOT;src.contains("BONK")->ShitCoinTraderAI.LaunchPlatform.BONK_BOT;else->ShitCoinTraderAI.LaunchPlatform.UNKNOWN}
        val bounce = nativeHistory8521.bounce8521(price, observedBp8491 ?: Double.NaN)
        val cls = classification9686 ?: try{ModeRouter.classify(ts)}catch(_:Throwable){null};val runner=try{com.lifecyclebot.engine.truth.MoonshotFreshLaunchAdmission7044.isRunnerShaped(ts,cls?.tradeType?:ModeRouter.TradeType.UNKNOWN)}catch(_:Throwable){false}

        // 8168 — resident claims augment bounded native discovery; execution election remains separate.
        // V5.0.8169 — a token proven past the sniper's launch window leaves its scope before the native call (handed on, counted).
        val nativeScope7828 = cryptoDeskScope8549(cryptoDesk8549, com.lifecyclebot.engine.truth.LaunchBirth8169.sniperScoped8169(ts, nativeScope8168(ts.lastMcap, residentScope7828, ageMin)))
        fun owns7828(lane: String): Boolean = lane in nativeScope7828
        try {
            PipelineHealthCollector.labelInc(
                if (residentScope7828.isNotEmpty()) "SPECIALIST_NATIVE_RESIDENT_SCOPE_7828"
                else "SPECIALIST_NATIVE_BOUNDED_BOOTSTRAP_SCOPE_7828"
            )
        } catch (_: Throwable) {}

        val out=linkedMapOf<String,Opinion>()
        if (owns7828("QUALITY")) out["QUALITY"]=try{val x=QualityTraderAI.evaluate(ts.mint,ts.symbol,price,ts.lastMcap,liquidity9467,bp.toInt(),ageMin,holders,top,v3,false,liquidityContext9467("QUALITY"));op("QUALITY",x.shouldEnter,x.qualityScore,x.qualityScore,x.positionSizeSol,x.reason,"LIQUIDITY_DEPTH_QUALITY","quality_native_entry","quality_native_exit",1.35,0.95,1.15,TAGS_QUALITY_9662)}catch(t:Throwable){err("QUALITY",t)}
        if (owns7828("BLUECHIP")) out["BLUECHIP"]=try{val x=BlueChipTraderAI.evaluate(ts.mint,ts.symbol,price,ts.lastMcap,liquidity9467,top,bp,v3,v3c,mom,vol,liquidityContext9467("BLUECHIP"));op("BLUECHIP",x.shouldEnter,if(x.entryScore>0)x.entryScore else x.confidence,x.confidence,x.positionSizeSol,x.reason,"MAINSTREAM_CRYPTO_SWING","bluechip_native_swing","bluechip_native_exit",2.1,1.0,1.35,TAGS_BLUECHIP_9662)}catch(t:Throwable){err("BLUECHIP",t)}
        if (owns7828("SHITCOIN")) out["SHITCOIN"]=try{val x=ShitCoinTraderAI.evaluate(mint=ts.mint,symbol=ts.symbol,currentPrice=price,marketCapUsd=ts.lastMcap,liquidityUsd=liquidity9467,topHolderPct=top,buyPressurePct=shitcoinEvidence8527.buyPressurePct,momentum=shitcoinInputs8527.momentumPct,volatility=shitcoinEvidence8527.volatility,tokenAgeMinutes=ageMin,launchPlatform=platform,devWallet=shitcoinEvidence8527.devWallet,devHoldPct=shitcoinEvidence8527.devHoldPct,bundlePct=shitcoinInputs8527.bundlePct,socialScore=shitcoinEvidence8527.socialScore,hasWebsite=shitcoinEvidence8527.hasWebsite,hasTwitter=shitcoinEvidence8527.hasTwitter,hasTelegram=shitcoinEvidence8527.hasTelegram,hasGithub=false,isDexBoosted=boosted,dexTrendingRank=if(trending)1 else 0,graduationProgress=shitcoinEvidence8527.graduationProgress,recordEducationScores=true,tokenState8077=ts);op("SHITCOIN",x.shouldEnter,if(x.entryScore>0)x.entryScore else x.confidence,x.confidence,x.positionSizeSol,x.reason,"VOLUME_IGNITION_SCALP","shitcoin_native_meme_entry","shitcoin_native_exit",0.9,0.8,1.0,TAGS_SHITCOIN_9662).let{onLaneBar7948(it,ShitCoinTraderAI.getFluidScoreThreshold(),ShitCoinTraderAI.getFluidConfidenceThreshold())}}catch(t:Throwable){err("SHITCOIN",t)}
        if (owns7828("EXPRESS")) out["EXPRESS"]=try{val x=SpecialistInputParity8527.express8527(ts, marketInputs8522);op("EXPRESS",x.shouldRide,x.confidence,x.confidence,x.positionSizeSol,x.reason,"VOLUME_IGNITION_SCALP","express_native_${x.rideType.name.lowercase()}","express_native_exit",0.55,0.75,0.95,TAGS_EXPRESS_9662)}catch(t:Throwable){err("EXPRESS",t)}
        if (owns7828("MOONSHOT")) out["MOONSHOT"]=try{val bp = observedBp8491 ?: Double.NaN; val x=MoonshotTraderAI.scoreToken(ts.mint,ts.symbol,ts.lastMcap,liquidity9467,moonshotInputs8527.volumeScore,bp,rug,v3.toDouble(),v3c.toDouble(),moonshotInputs8527.phase,paper,runner);op("MOONSHOT",x.eligible,x.score,x.confidence.toInt(),x.suggestedSizeSol,x.rejectReason.ifBlank{"MOONSHOT_NATIVE_ALLOW"},"DIAMOND_HANDS_RUNNER","moonshot_native_runner","moonshot_native_runner_exit",2.8,0.92,1.55,TAGS_MOONSHOT_9662,scaleMax=x.scaleMax8535)
            // V5.0.8535 §P0-07 — MOONSHOT's conviction on ITS pass bar and 150 scale: 101 / 120 / 150 no longer tie at 100.
            .let{if(x.effectiveFloor8535>0)onLaneBar7948(it,x.effectiveFloor8535,(x.effectiveFloor8535*100.0/x.scaleMax8535).toInt()) else it}}catch(t:Throwable){err("MOONSHOT",t)}
        if (owns7828("PROJECT_SNIPER")) out["PROJECT_SNIPER"]=try{val x=ProjectSniperAI.assessTarget(ts,price);op("PROJECT_SNIPER",x.shouldEngage,x.confidence,x.confidence,x.positionSizeSol,x.reason,"DEGEN_MICRO_SNIPE","sniper_native_pre_ignition","sniper_native_fast_exit",0.45,0.55,0.85,TAGS_SNIPER_9662)}catch(t:Throwable){err("PROJECT_SNIPER",t)}
        if (owns7828("DIP_HUNTER")) out["DIP_HUNTER"]=try{
            // V5.0.8535 §P0-10 — no observed high is not a 0 % dip (`high = max(price, history.high ?: price)` guaranteed
            // NOT_A_DIP 0 % on every unhydrated coin: 8529 PRICE_HISTORY_UNOBSERVED 735, 0 allows). The lane either waits
            // for its history and asks for it (WAIT_FOR_DIP_HISTORY_8535, a data state, not a market judgement), or reads
            // the hunter's dated row reference as a lower-bound prior high; the bounce witness still needs the bot's own tape.
            // V5.0.9894 (R905) — a proven lower bound is an age only when it already proves the lane's minimum; below that the
            //    age is unread (NaN: never "too young"), the birth is asked for, and NativeLaneAge8521 defers the lane on it.
            val dipAgeHours9894 = DipHunterAI.ageHours9894(ageEvidence8521.exactMinutes, ageEvidence8521.minimumMinutes)
            if (dipAgeHours9894.isNaN()) try { com.lifecyclebot.engine.truth.TokenBirthHydrator7441.request(ts.mint) } catch (_: Throwable) {}
            val static8555 = DipHunterAI.staticRefusal8555(ts.lastMcap, liquidity9467, dipAgeHours9894)   // V5.0.8555 — static gates first
            val dipRef8535 = com.lifecyclebot.engine.market.DipHistory8535.ref(ts.mint, now)
            val dipState8535 = com.lifecyclebot.engine.market.DipHistory8535.stateOf(nativeHistory8521.high, nativeHistory8521.bouncePrices.size, dipRef8535, price)
            if (static8555 != null) {
                op("DIP_HUNTER",false,0,0,0.0,static8555,"PANIC_REVERSION_BOUNCE","dip_native_reclaim","dip_native_recovery_exit",1.25,1.0,1.05)
            } else if (dipState8535 == com.lifecyclebot.engine.market.DipHistory8535.State.WAIT) {
                try { DataDeferFetch8180.request8180(ts, HISTORY_UNOBSERVED_9662, now) } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("DIP_HUNTER_WAIT_FOR_HISTORY_8535") } catch (_: Throwable) {}
                op("DIP_HUNTER",false,0,0,0.0,com.lifecyclebot.engine.market.DipHistory8535.WAIT_REASON+":bounce="+nativeHistory8521.bouncePrices.size+" high="+(nativeHistory8521.high?.let{"%.6g".format(it)}?:"-")+" ref="+(if(dipRef8535!=null)"row" else "-"),"PANIC_REVERSION_BOUNCE","dip_native_reclaim","dip_native_recovery_exit")
            } else {
                val dipHigh8535 = if (dipState8535 == com.lifecyclebot.engine.market.DipHistory8535.State.OBSERVED_HIGH) max(price, nativeHistory8521.high ?: price)
                    else (com.lifecyclebot.engine.market.DipHistory8535.referenceHigh(dipRef8535, price) ?: price)
                if (nativeHistory8521.bouncePrices.size < com.lifecyclebot.engine.market.DipHistory8535.MIN_BOUNCE_POINTS)
                    try { DataDeferFetch8180.request8180(ts, HISTORY_UNOBSERVED_9662, now) } catch (_: Throwable) {}   // V5.0.9894 — the bounce witness's points
                val x=DipHunterAI.evaluate(ts.mint,ts.symbol,price,dipHigh8535,ts.lastMcap,liquidity9467,bp,volVs,dipAgeHours9894,holders,null,devSelling,bounce,liquidityContext9467("DIP_HUNTER"))
                val basis8535 = if (dipState8535 == com.lifecyclebot.engine.market.DipHistory8535.State.ROW_REFERENCE) " basis=ROW_REF_8535" else ""
                op("DIP_HUNTER",x.shouldBuy,x.confidence,x.confidence,x.positionSizeSol,x.reason+basis8535,"PANIC_REVERSION_BOUNCE","dip_native_reclaim","dip_native_recovery_exit",1.25,x.dipQuality.sizeMult.coerceIn(0.3,1.15),1.05,TAGS_DIP_9662)
                    .copy(dipRow = dipRef8535?.takeIf { x.shouldBuy && bounce &&
                        dipState8535 == com.lifecyclebot.engine.market.DipHistory8535.State.ROW_REFERENCE })
            }}catch(t:Throwable){err("DIP_HUNTER",t)}
        if (owns7828("MANIPULATED")) out["MANIPULATED"]=try{val x=SpecialistInputParity8527.manipulated8527(ts, marketInputs8522, paper);op("MANIPULATED",x.shouldEnter,x.manipScore,x.manipScore,x.positionSizeSol,x.reason,"VOLUME_IGNITION_SCALP","manipulated_native_pump_ride","manipulated_native_fast_exit",0.4,0.6,0.82,TAGS_MANIP_9662)}catch(t:Throwable){err("MANIPULATED",t)}
        if (owns7828("TREASURY")) out["TREASURY"]=try{val x=TreasuryBrain.evaluate9894(TreasuryBrain.observed9894(ts, observedChange8491, observedBp8491, marketInputs8522.momentumPct, recentPrices, liquidity9467));val floor8031=treasuryFloorOk8031(ts.lastMcap, liquidity9467);val ok=x.category!="SKIP"&&x.score>=50.0&&floor8031;op("TREASURY",ok,x.score.toInt(),x.score.toInt(),0.0,if(!floor8031)"TREASURY_ROLE_FLOOR_8031" else x.reasons.joinToString(";").ifBlank{x.category},"CASHFLOW_SCALP","treasury_native_confirmed_scalp","treasury_native_bank",0.75,x.sizeMultiplier.coerceIn(0.3,1.15),0.9,TAGS_TREASURY_9662)}catch(t:Throwable){err("TREASURY",t)}
        if (owns7828("CASHGEN")) out["CASHGEN"]=try{val x=CashGenerationAI.evaluate(ts.mint,ts.symbol,price,liquidity9467,top,bp,v3,v3c,mom,vol,ts.source,ts.lastPriceSource,ts.lastPriceDex,ageMin,ownerLane="CASHGEN");op("CASHGEN",x.shouldEnter,if(x.entryScore>0)x.entryScore else x.confidence,x.confidence,x.positionSizeSol,x.reason,"CASHFLOW_SCALP","cashgen_native_cashflow","cashgen_native_quick_bank",0.55,0.82,0.78,TAGS_CASHGEN_9662)}catch(t:Throwable){err("CASHGEN",t)}
        if (owns7828("CYCLIC")) out["CYCLIC"]=try{val x=CyclicTradeEngine.evaluateCandidate7542(ts,!paper);op("CYCLIC",x.eligible,x.score,x.confidence,0.0,x.reason,"CYCLIC_COMPOUND","cyclic_native_compound_pick","cyclic_inherit_owner_exit",1.35,0.72,1.18,TAGS_CYCLIC_9662)}catch(t:Throwable){err("CYCLIC",t)}

        AllocMeter9261.end9263("NATIVE_LANES_9413", lanes9413)
        // V5.0.9433 — measurement only: the 16:29 report read SHEET_NATIVE_9367 1,634 KB a run, of which PRE+INPUTS+LANES are
        //    ~222 KB; the rest (setups, reviews, edge verdicts, runner grab, snapshot) is now metered in two parts.
        val review9433 = AllocMeter9261.begin9263()
        // V5.0.8535 §P0-06 — every opinion carries the playbook predicate that actually fired for its lane (or none) and the
        // signal time; the hard-coded style label stays what it is: the exit plan, not the strategy identity.
        for ((lane, opinion) in out) out[lane] = opinion.copy(
            firedSetup8535 = if (lane in firedSetups9467) firedSetups9467[lane] else firedSetup8535(ts, lane, now), signalAtMs8535 = now)
        // V5.0.8535 §P1-09 — CORE / CYCLIC READY must name a fired strategy of its own menu: a score band, a sellability pass or
        // an ensemble vote is a voter, not an entry event. CORE may inherit the fired setup of a specialist it ensembles.
        for ((lane, opinion) in out) {
            if (!opinion.eligible || !com.lifecyclebot.engine.cortex.SetupAuthority8535.requiresNamedSetup8535(lane) || opinion.firedSetup8535 != null) continue
            if (lane == "CORE" && out.values.any { it.lane != "CORE" && it.authoritative && it.eligible && it.firedSetup8535 != null }) continue
            try { PipelineHealthCollector.labelInc("${lane}_READY_WITHOUT_NAMED_SETUP_8535") } catch (_: Throwable) {}
            out[lane] = opinion.copy(eligible = false, reason = "${lane}_NO_NAMED_SETUP_8535:" + opinion.reason.take(60))
        }
        // Birth evidence is shared; each desk applies only its own age rule.
        // A fresh watchlist insertion cannot make an old, unresolved token young.
        for ((lane, opinion) in out) {
            val capped = NativeLaneConstraints8521.requireCashflowRole8522(
                NativeLaneConstraints8521.requireCap8521(opinion, ts.lastMcap), ts.lastMcap, ts.lastLiquidityUsd)
            out[lane] = NativeLaneAge8521.review8521(capped, ageEvidence8521)
        }

        // V5.0.8236 — every specialist: a native rule that fired on an unobserved input (mcap $0, momentum 0 with no
        // price change observed, buy pressure at its 50 default, no price history, V3 never scored) is a DEFER, not a
        // refusal. Not gradeable: the veto audit grades refusals, and this one was never a judgement of the coin.
        val inputs8236 = LaneInputTruth8236.observed8236(ts, prices.size).copy(
            buyPressure = observedBp8491 != null, momentum = observedChange8491 != null || recentPrices.size >= 2 || cont8348.observed)
        for ((lane, o) in out) {
            if (o.eligible || !o.authoritative) continue
            val defer8236 = LaneInputTruth8236.deferFor8236(lane, o.reason, inputs8236) ?: continue
            out[lane] = o.copy(reason = defer8236, gradeable = false)
        }
        // V5.0.8535 §P0-05 — the loop above skips ELIGIBLE opinions: a lane that scored the 50.0 buy-pressure default or the
        // 1.0 volume default as a reading could still qualify the coin. An eligible opinion built on an unobserved required
        // witness is a DEFER (re-evaluated when the input lands), never a READY / native-qualified observation.
        for ((lane, o) in out) {
            if (!o.eligible || !o.authoritative) continue
            val defer8535 = LaneInputTruth8236.eligibleOnUnobserved8535(lane, inputs8236, volumeObserved = measuredVolume != null) ?: continue
            out[lane] = o.copy(eligible = false, reason = defer8535, gradeable = false)
            if (defer8535 == ChartTurn9727.NATIVE_PRESSURE && !paper && !shadow && !cryptoDesk8549 &&
                !ts.safety.isBlocked && ts.safety.tier != SafetyTier.HARD_BLOCK && ts.safety.hardBlockReasons.isEmpty() &&
                !ts.position.isOpen && RuntimeModeAuthority.isLive()) ChartTurn9727.refused(ts.mint, defer8535, now)
        }
        // V5.0.9411 — remember which inputs the lanes deferred on: a landed supply / curve reading / birth re-runs the coin
        try { com.lifecyclebot.engine.truth.InputLanded9411.noteOpinions9411(ts.mint, out.values.map { it.reason }, now) } catch (_: Throwable) {}
        // V5.0.8951 — a lane deferred on an unobserved input: that input is read from the chain now (LIVE)
        if (out.values.any { it.reason.contains("_DEFER") }) try {
            com.lifecyclebot.engine.truth.ChainConfirm8950.confirm8950(ts, LaneInputTruth8236.missing8951(inputs8236), "LANE")
        } catch (_: Throwable) {}
        // V5.0.8348 — a momentum mandate that fired on an UNOBSERVED continuation defers (whatever buy pressure says); an
        // observed read below the bar refuses. Before the grab-lane review so the deferral is remembered for hydration.
        ContinuationRead8348.reviewMomentum8348(out, cont8348.observed, observedChange8491 != null || recentPrices.size >= 2 || (cont8348.observed && cont8348.source == ContinuationRead8348.Source8348.FROM_TAPE))
        // A pooled result for a market or a lane cannot turn another meme mint's NO into a YES.
        // Leave the separate crypto desk unchanged. A meme score miss may instead earn a new
        // assessment on subsequent signed demand below, after the final opinions are known.
        if (cryptoDesk8549) for ((lane, o) in out) {
            if (o.eligible || !o.authoritative || !o.gradeable || !nativeRuleRetirable8048(o.reason)) continue
            val rule = "NATIVE_${DecisionReasons8031.rule8031(o.reason)}"
            // V5.0.9078 — or the lane's own graded record (FilterLedger9078: the lane's exit, both halves, 100+ coins)
            if ((try { com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006(rule, lane) } catch (_: Throwable) { false }) ||
                (try { com.lifecyclebot.engine.truth.FilterLedger9078.refusesWinners9078(rule, lane, mint9110 = ts.mint) } catch (_: Throwable) { false })) {   // V5.0.9110 — on the coin's own market
                out[lane] = o.copy(eligible = true, reason = "NATIVE_VETO_RETIRED_8048:${o.reason.take(60)}")
                try { PipelineHealthCollector.labelInc("NATIVE_VETO_RETIRED_8048_$lane") } catch (_: Throwable) {}
            }
        }
        // V5.0.9270 — a lane's liquidity / cap floor follows its own per-coin record (PerCoinTruth9256.floorAside9270): it stands
        // aside while the coins it refused do as well as the admitted ones on their own prints (n50 a side); the buy door agrees
        for ((lane, o) in out) {
            if (o.eligible || !o.authoritative) continue
            // The new snapshot is published below; use this evaluation's fired setup, not a previous cached decision.
            if (try { com.lifecyclebot.engine.truth.PerCoinTruth9256.floorAside9270(o.reason, ts.mint, lane, now,
                    o.firedSetup8535 ?: "UNKNOWN", if (paper) "PAPER" else "LIVE") } catch (_: Throwable) { false }) {
                out[lane] = o.copy(eligible = true, reason = "NATIVE_FLOOR_STOOD_ASIDE_9270:${o.reason.take(60)}")
                try { PipelineHealthCollector.labelInc("NATIVE_FLOOR_STOOD_ASIDE_9270_$lane") } catch (_: Throwable) {}
            }
        }
        // V5.0.8869 — the learned forecast's proven call answers a lane's adaptable no for THIS coin (edgeStandDown8869).
        if (!OwnershipChain8364.cryptoAssetKey8869(ts.mint)) {
            var asked8869: ArrayList<String>? = null
            for ((lane, o) in out) {
                if (edgeMayAnswer8869(o)) {
                    if (asked8869 == null) asked8869 = ArrayList(4)
                    asked8869.add(lane)
                }
            }
            if (asked8869 != null) {
                val verdicts8869 = try { com.lifecyclebot.engine.truth.EdgeModel8537.quietVerdicts8869(ts, asked8869, now) } catch (_: Throwable) { emptyMap() }
                for (i in 0 until asked8869.size) {
                    val lane = asked8869[i]
                    val retired = out[lane]?.let { edgeStandDown8869(it, verdicts8869[lane]) } ?: continue
                    out[lane] = retired
                    try { PipelineHealthCollector.labelInc("NATIVE_EDGE_MODEL_RETIRED_8869_$lane") } catch (_: Throwable) {}
                }
            }
        }
        // V5.0.8343 — the grab lane: a forming runner refused only on a lane MANDATE is re-asked on its own legs (hard safety,
        // exit-safe venue, forming-run evidence, economics at the route minimum, chase cap; live: the evidence hold's door);
        // UNHYDRATED_DEFER refusals are remembered for the hydration re-evaluation. Safety / rug / dev refusals are never re-asked.
        try { RunnerGrabLane8343.reviewNative8343(ts, out, now) } catch (_: Throwable) {}
        AllocMeter9261.end9263("NATIVE_REVIEW_9433", review9433)   // V5.0.9433
        val post9433 = AllocMeter9261.begin9263()
        // V5.0.8651 — MOONSHOT's native score has a 150-point scale. The old CORE
        // consensus sorted and compared its CLIPPED 100-point value, which could
        // override a stronger 100-scale specialist and suppress CORE's own vote.
        // V5.0.9663 — collect authoritative eligible opinions directly without intermediate filter+sort copies when size <= 1.
        val s = ArrayList<Opinion>(4)
        for (o in out.values) {
            if (o.authoritative && o.eligible && !refusedOnOwnJudgement9895(ts.mint, o.lane, now)) s.add(o)
        }
        val ranks = NativeCandidateValues8527.sortCoreVoters(s) { NativeCandidateValues8527.coreRank8651(it) }
        val a = s.getOrNull(0); val b = s.getOrNull(1)
        val av = ranks?.get(0) ?: 0.0
        val bv = ranks?.get(1) ?: 0.0
        val ensemble = a != null && b != null && av < 75.0 && (av - bv <= 10.0 || av < 65.0)
        // 50% was the default for a MISSING buy-pressure reading, not an observed
        // vote. The fallback must never turn that default into a live native BUY.
        val fallback = NativeCandidateValues8527.coreFallback8651(s.size, v3, v3c, observedBp8491,
            ts.lastLiquidityUsd, ts.safety.isBlocked)
        // V5.0.9608 — owner: "core should be hitting anything moving in a green direction". The coin's own chart
        // (ChartDirection9607, the same read every live buy waits on) is CORE's third native ground.
        val chart9608 = try { com.lifecyclebot.engine.truth.ChartDirection9607.readOf9608(ts, now) } catch (_: Throwable) { null }
        val green9608 = chart9608 != null && !ensemble && !fallback &&
            com.lifecyclebot.engine.truth.ChartDirection9607.coreGreen9608(chart9608, s.size, ts.lastLiquidityUsd, ts.safety.isBlocked)
        val coreOk = ensemble || fallback || green9608
        val (coreScore, coreConfidence) = NativeCandidateValues8527.coreEnsemble8527(s, v3, v3c)
        if (owns7828("CORE")) {
            // CORE was constructed AFTER the common fired-setup/signal-time and
            // native-age passes. Its READY verdict was therefore never stamped
            // with the actual trigger, and CandidateAdmission could not bind it.
            // 9608: a green chart is itself the named event CORE bought; a playbook setup that fired still names it first.
            val fired8651 = firedSetup8535(ts, "CORE", now) ?: s.firstNotNullOfOrNull { it.firedSetup8535 }
                ?: com.lifecyclebot.engine.truth.ChartDirection9607.GREEN_SETUP_9608.takeIf { green9608 }
            if (green9608) com.lifecyclebot.engine.truth.ChartDirection9607.noteCoreGreen9608()
            val base8651 = op("CORE", coreOk, coreScore, coreConfidence, 0.0,
                when { ensemble -> "CORE_ENSEMBLE_${s.take(4).joinToString("+") { it.lane }}"
                    fallback -> "CORE_GENERALIST_NO_SPECIALIST_FIT"
                    green9608 -> com.lifecyclebot.engine.truth.ChartDirection9607.CORE_GREEN_REASON_9608
                    else -> RunnerGrabLane8343.coreYieldReason8343(s.isEmpty(), out.values, ts.mint, now) },
                a?.setup ?: "MAINSTREAM_CRYPTO_SWING", "core_native_ensemble", "core_inherit_ensemble_exit",
                1.0, 0.8, 1.0, NativeCandidateValues8527.coreTools(s))
                .copy(firedSetup8535 = fired8651, signalAtMs8535 = now)
            val triggered8651 = if (base8651.eligible && fired8651 == null &&
                com.lifecyclebot.engine.cortex.SetupAuthority8535.requiresNamedSetup8535("CORE")) {
                base8651.copy(eligible = false, reason = "CORE_NO_NAMED_SETUP_8535")
            } else base8651
            out["CORE"] = NativeLaneAge8521.review8521(triggered8651, ageEvidence8521)
        }
        if (cryptoDesk8549) out["CORE"]?.let { original ->
            val reviewed = reviewCoreYield8077(original) { rule, lane ->
                try { com.lifecyclebot.engine.cortex.Cortex7885.ownLaneVetoRefusesWinners8076(rule, lane) }
                catch (_: Throwable) { false }
            }
            if (reviewed !== original) {
                out["CORE"] = reviewed
                lastOpinion["CORE"] = reviewed
                try { PipelineHealthCollector.labelInc("CORE_YIELD_RESCUED_8077") } catch (_: Throwable) {}
            }
        }
        // V5.0.8372 — publish the FULL immutable native snapshot before any observer can ask cachedSnapshot7650.
        // Previously enrollment/Explore could capture the preceding decision (or no native context), because this
        // assignment happened only in the return expression after both callbacks. No new assessment/compute lock.
        AllocMeter9261.end9263("POST_RANK_CORE_9448", post9433)   // V5.0.9448 — measurement only: NATIVE_POST in parts
        val scale9448 = AllocMeter9261.begin9263()
        val original8522 = SpecialistOwnership7951.onCommonScale7951(ts.mint, out.toMap())
        AllocMeter9261.end9263("POST_COMMON_SCALE_9448", scale9448)
        val opp9448 = AllocMeter9261.begin9263()
        val (effective8522, opportunity8522) = opportunityReview8522(ts, original8522, now, paper)
        AllocMeter9261.end9263("POST_OPPORTUNITY_9448", opp9448)
        // V5.0.8535 §P0-07 — the 7542 counters count the FINAL opinion each lane publishes, after every review.
        if (!paper && !shadow && !cryptoDesk8549 && !ts.position.isOpen &&
            !ts.safety.isBlocked && ts.safety.tier != SafetyTier.HARD_BLOCK && ts.safety.hardBlockReasons.isEmpty() &&
            RuntimeModeAuthority.isLive() && nativeScoreReview(effective8522.values)) {
            ChartTurn9727.requestRecheck(ts.mint, "NATIVE_SCORE_REVIEW", now)
        }
        effective8522.values.forEach(::recordFinal8535)
        val tail9448 = AllocMeter9261.begin9263()
        // superseded by V5.0.9465 — Snapshot(ts.mint, f, now, effective8522, marketInputs8522, original8522, opportunity8522)
        val snapshot8372 = Snapshot(ts.mint, f, now, effective8522, marketInputs8522, original8522, opportunity8522, hunterPickKey9465)
        // V5.0.9638 — 9637 produced 7 lock-free hits against 6,472 locked paths because this cache used the
        // pre-build clock. Preserve `now` as the causal assessment clock, but begin freshness at completion.
        // A result whose authority-bearing identity changed during the build is returned to its current caller but
        // is not cached for a later decision.
        val completedAt9638 = System.currentTimeMillis()
        val completedHunter9638 = try { com.lifecyclebot.engine.truth.RunnerHunter9230.activePickKey9311(ts.mint, completedAt9638) } catch (_: Throwable) { null }
        val completedWave9638 = try { com.lifecyclebot.engine.market.KineticFlow8506.current(ts.mint, completedAt9638) } catch (_: Throwable) { null }
        val completedResidents9638 = (try {
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.residentLanes(ts.mint)
        } catch (_: Throwable) { emptySet<String>() }) + handoffScope8180(ts.mint) +
            com.lifecyclebot.engine.market.LaneHunter7297.waveReaders8506(ts.mint, completedAt9638, completedWave9638)
        val completedBirth9638 = try { com.lifecyclebot.engine.truth.AdmissionBirth8144.readFor8144(ts, completedAt9638) } catch (_: Throwable) { null }
        val completedFingerprint9638 = fp(ts, paper, completedResidents9638,
            NativeLaneAge8521.fingerprint8521(completedBirth9638, completedAt9638), completedWave9638?.recentMovePct, completedHunter9638, completedAt9638)
        val completedPaper9638 = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { paper }
        if (stableNativePublication9638(f, completedFingerprint9638, paper, completedPaper9638,
                hunterPickKey9465, completedHunter9638) && shadow == shadowContext()) {
            cache[ts.mint] = Cached(snapshot8372, completedAt9638, paper, shadow, requestedType)
        } else try { PipelineHealthCollector.labelInc("NATIVE_CACHE_PUBLICATION_CHANGED_9638") } catch (_: Throwable) {}
        pruneOnInsert8169(now)
        // Every gradeable native YES and NO is offered from this same published decision.
        AllocMeter9261.end9263("POST_SNAPSHOT_9448", tail9448)
        val verdicts9448 = AllocMeter9261.begin9263()
        try { DecisionReasons8031.nativeVerdicts8031(ts, snapshot8372.originalOpinions8522.values) } catch (_: Throwable) {}
        AllocMeter9261.end9263("POST_VERDICTS_9448", verdicts9448)
        // V5.0.8347 — every specialist explores in shadow on its own opinion, whatever the downstream gates decide.
        val explore9448 = AllocMeter9261.begin9263()
        try { com.lifecyclebot.engine.truth.ExploreShadow8347.onOpinions8347(ts, snapshot8372.originalOpinions8522, now) } catch (_: Throwable) {}
        AllocMeter9261.end9263("POST_EXPLORE_9448", explore9448)
        val register9448 = AllocMeter9261.begin9263()
        // V5.0.7951 — every eligible lane's ownership conviction on ONE common scale (+ chart BUY evidence).
        return snapshot8372.also { registerElection8136(it);primeDecisionData8196(ts,it); AllocMeter9261.end9263("POST_REGISTER_PRIME_9448", register9448); AllocMeter9261.end9263("NATIVE_POST_9433", post9433) }
    }

    /**
     * V5.0.8136 — every fresh native assessment opens / refreshes the candidate version's election record
     * (SpecialistElection8136): each assessed lane is Discovered, each eligible one a NativeQualified proposal on its OWN
     * scale (the 7948 / 7951 ownership conviction), and an eligible lane whose trader cannot own execution ends INELIGIBLE.
     */
    internal fun handoffRead8527(o: Opinion) =
        com.lifecyclebot.engine.truth.AdmissionHandoff8144.LaneRead8144(
            o.lane, o.eligible, maxOf(o.score, o.confidence), o.reason,
            NativeOpportunityPolicy8522.selectionPriority8522(o), o.firedSetup8535, o.signalAtMs8535)

    private fun registerElection8136(s: Snapshot) {
        try {
            val version = try { LaneExecutionCoordinator.candidateVersionFor(s.mint) } catch (_: Throwable) { -1L }
            val views = s.opinions.mapValues { (lane, o) ->
                val eligible = o.eligible && o.authoritative
                // V5.0.8535 §P2-01 — the native signed score and fired strategy open the candidate's decision episode.
                try { DecisionEpisode8535.noteNative8535(lane, s.mint, version, o.rawScore8535.toDouble(), o.scaleMax8535.toDouble(), eligible, o.firedSetup8535, s.evaluatedAtMs) } catch (_: Throwable) {}
                // V5.0.8535 §P0-07 — proof that a FINAL eligible opinion was offered to the election (and whether it could own).
                if (eligible) try {
                    val ownable8535 = LaneExecutionCoordinator.laneCanOwnExecution6910(lane)
                    PipelineHealthCollector.labelInc(if (ownable8535) "NATIVE_FINAL_ELIGIBLE_OFFERED_8535_$lane" else "NATIVE_FINAL_ELIGIBLE_UNOWNABLE_8535_$lane")
                    // V5.0.8535 §P0-08 — the candidate's chain: fired, final, offered (OwnershipChain8364 carries it to the FDG and beyond).
                    OwnershipChain8364.onStage8535(OwnershipChain8364.Step8364.NATIVE_FIRED, lane, s.mint, version, s.evaluatedAtMs)
                    OwnershipChain8364.onStage8535(OwnershipChain8364.Step8364.READY_FINAL, lane, s.mint, version, s.evaluatedAtMs)
                    if (ownable8535) OwnershipChain8364.onStage8535(OwnershipChain8364.Step8364.OWNER_OFFERED, lane, s.mint, version, s.evaluatedAtMs)
                } catch (_: Throwable) {}
                SpecialistElection8136.NativeView8136(
                    eligible = eligible,
                    normalised = NativeOpportunityPolicy8522.selectionPriority8522(o),
                    reason = o.reason,
                    ownable = !eligible || LaneExecutionCoordinator.laneCanOwnExecution6910(lane),
                )
            }
            SpecialistElection8136.registerNative8136(s.mint, version, s.evaluatedAtMs, views)
            s.hunterPickKey9465?.let { pickKey ->
                val ownable = views.filterValues { it.eligible && it.ownable }.keys.joinToString(",")
                DecisionEpisode8535.native9499(pickKey, version, ownable, s.evaluatedAtMs)
            }
            if (version > 0L && views.values.any { it.eligible && it.ownable } && RuntimeModeAuthority.isLive()) {
                val generation = BotRuntimeController.currentGeneration()
                if (BotRuntimeController.isLiveGeneration(generation)) {
                    val proof = s.marketInputs8522?.nativeRead9645
                    val earlyUntil = if (proof != null && proof.earlyUntil > 0L && proof.mode == "LIVE" &&
                        proof.generation == generation && proof.version == version && proof.matches(s.mint, s.evaluatedAtMs) &&
                        s.originalOpinions8522.values.any { o ->
                            o.authoritative && o.eligible && views[o.lane]?.let { it.eligible && it.ownable } == true &&
                                OfferWake9499.earlyLane(o.lane, o.firedSetup8535, o.signalAtMs8535, s.evaluatedAtMs)
                        }) proof.earlyUntil else 0L
                    OfferWake9499.live.offer(OfferWake9499.Offer(s.mint, version, generation, s.evaluatedAtMs, earlyUntil))
                }
            }
        } catch (_: Throwable) {}
        // V5.0.8144 — a sniper hand-off arrives only when its receiver has judged the token (and the runner trace's first read).
        try { com.lifecyclebot.engine.truth.AdmissionHandoff8144.onNativeSnapshot8144(s.mint, s.evaluatedAtMs, s.opinions.values.filter { it.authoritative }.map { handoffRead8527(it) },
            s.marketInputs8522?.nativeRead9645, s.originalOpinions8522) } catch (_: Throwable) {}
    }
}
