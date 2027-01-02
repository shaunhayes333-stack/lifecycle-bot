package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8577 §LANE_AUTHORITY — owner, 8575 log: LIVE evaluated ~800 candidates, admitted 13, bought 0, while the same
 * strategies in the paper book beside LIVE closed SHITCOIN n8 +558 % (post-guard). "Before the Cortex the bot made money on
 * pretty much the whole meme trader."
 *
 * LIVE admission is the designed authority again: the V3 scorer and the lane's own qualification decide; hard safety,
 * structural selling risk, the executable minimum (fresh price, every critical fact, a known cost / route / size) and the
 * kill switch veto. Every learned or proof door added since — the 8136 data / economics defers, the 8418 falling hour, the
 * 8506 entry waits, the 8536 / 8545 / 8559 / 8546 proof doors, the 8238 generic-prior lock, the 8094 record negatives, the
 * 8555 chase sweep, Cortex vetoes, the edge model's NEGATIVE, lane evidence holds and realised locks — is ADVISORY for a
 * lane-qualified LIVE candidate: still evaluated, counted (`LANE_AUTHORITY_ADVISORY_8577_<door>`), traced on the decision
 * and filed on the door's own forward record (GateOutcome8418), so every door keeps learning; none of them refuses.
 * Paper is untouched (its book never had these doors; it is the comparison).
 */
object LaneAuthority8577 {
    const val REASON_8577 = "LANE_AUTHORITY_8577"
    @Volatile var enabled8577: Boolean = true

    /** A refusal the designed authority keeps: hard safety, structure, the executable minimum, the kill switch. */
    private val BINDING_8577 = listOf(
        // V5.0.8626 — the live entry-state refusals (memeEntryRefusal8626) bind.
        // superseded by V5.0.9456 — LIVE_STAGE_UNREAD_8711 bound here (8708: 17 admits at an UNKNOWN stage, none won). An unread stage
        // is "not read yet", not a verdict; graded per coin under the trail exit the target design sells with (10 % stop, 15 %
        // trail, 1 h paths, admitted first decisions on the curve / PumpSwap / Raydium) stage UNKNOWN n5,304 +0.3 +-1.0 % at the
        // line, -5.1 % at a 9-point fill gap, against a read stage n5,388 +0.5 +-1.6 % / -6.1 %: it refuses coins no worse than
        // the ones it passes. It is advisory (counted, traced, graded on its own record; GateOutcome8418 may still earn it back).
        "MEME_BUYS_THE_HIGH_8582", "LIVE_STAGE_LOSES_8626", "LIVE_ORIGIN_COHORT_LOSES_8703", "LIVE_SETUP_LOSES_8714",
        // V5.0.8627 — a runner lane's live buy of a coin more than a day old binds too (memeEntryRefusal8626).
        "LIVE_RUNNER_STALE_COIN_8627", "EXECUTION_NET_NONPOSITIVE_8629", "EXECUTION_ECONOMICS_8136", "COST_LEDGER_7962_ABOVE_GROSS",
        // V5.0.9603 — the coin's life read (CoinLife9603): past its own peak, or its life not read yet. Never advisory.
        "LIFE_SPENT_9603", "LIFE_LOOKUP_9603",
        // V5.0.9607, V5.0.9609 — the coin's own chart (ChartDirection9607): its trade history reads red, or stalled at its own
        // high. Binding for a lane's own buy and a model pick; an armed launch fire is not stopped by it ([FIRE_ADVISORY_9025]).
        "CHART_NOT_GREEN_9607",
        "SAFETY_REFUSED", "STRUCTURAL_RISK", "RUG", "FREEZE", "MINT_AUTH", "TOKEN_2022", "TOKEN2022", "T22_", "HOSTILE",
        "HONEYPOT", "SELLAB", "UNSELLABLE", "MAYHEM", "BLACKLIST", "HARD_BLOCK", "LIQ_TOO_LOW", "LIQUIDITY_FLOOR",
        "LIQUIDITY_COLLAPSE", "LANE_LIQ", "EXIT_SAFE", "IDENTITY", "PRICE_BASIS", "BASIS_PROOF", "UNTRUSTED_MARK", "WALLET",
        "BLIND", "BALANCE", "LEDGER_REJECT", "LEDGER_COMMIT", "LEDGER_BASIS", "LEDGER_PRECHECK", "DUPLICATE", "SINGLE_FLIGHT", "KILL_SWITCH", "HALT", "AT_LAUNCH_CAP", "DEAD_LAUNCH",
        "EMPTY_CURVE", "EARLY_LAUNCH", "ROUTE_MIN", "SIZE_NOT_EXECUTABLE", "NON_ECONOMIC_APPROVAL", "QUARANT", "REBUY",
        // V5.0.8606 — this bot's own 24 h loss locks bind at the gate as they do at PreTradeHardGate: 19:23 dump, admitted locked
        // mints were ticketed, refused PRETRADE_BIG_LOSER_8130 after the ticket, backed off and re-ticketed (56 BACKOFF_ENDS_TICKET).
        "BIG_LOSER", "REPEAT_LOSER", "LIVE_COIN_STATE_UNPAID", "LIVE_POCKET_",
        "DATA_", "STALE", "_FAILED", "GENERIC_SCORE_FLOOR",
        // V5.0.8869 — the shadow's timing verdict delays a live buy until its entry (a pullback / a confirm) and drops a coin
        // that never offers it inside the wait (no trade, as the verdict counts it). 8687 meant it to bind; as an unlisted
        // learned door 8577 made it advisory, and live bought now (runner admits: 82 bought the top of 120).
        "ENTRY_TIMING_WAIT_", "ENTRY_TIMING_EXPIRED_",
        // superseded by V5.0.8604 — 8582 re-bound "INTO_HIGH", "CHASING_SPIKE", "CHASE_EXTENDED", "NEAR_HIGH",
        // "MEME_BUYS_THE_HIGH_8582" here. LIVE now decides like the paper book beside it, which never had those doors and is
        // the profitable book; they are learned opinions (advisory, still counted on their own forward records), not walls.
        // The bot's own refused-coin record agreed for two of them: LIVE_INTO_HIGH_UNPROVEN refused +20.6 % (n8) and
        // CHASING_SPIKE refused +0.7 % (n16) vs admitted -5.7 % / -15.0 %.
    )

    /**
     * V5.0.8604 — learned waits whose names happen to contain a binding word ("DATA_"). The paper book needs only a fresh
     * mark and a known cost; these wait for a move history / a turned hour it never asks for. The executable minimum
     * (DATA_INCOMPLETE_DEFER_8136: unknown cost / no price) still binds via [bindingAdmission8577].
     */
    const val PAPER_LOSING_8608 = "PAPER_LANE_PROVEN_LOSING_8608"
    const val COIN_STATE_8609 = "LIVE_COIN_STATE_UNPAID_8609"
    const val POCKET_UNPROVEN_8610 = "LIVE_POCKET_UNPROVEN_8610"
    const val POCKET_LOSES_8610 = "LIVE_POCKET_PROVEN_LOSING_8610"

    /** Pure-ish (V5.0.8609): null when a LIVE buy in [lane] at [launchPhase] is inside the market's measured paying state. */
    // V5.0.8610 — the learned PocketLedger8610 decides once it is seeded: a coin whose cells have proven they pay (and none
    // proven a loss) is bought in ANY state — a mature bounce, a post-pump base, a day-old coin — and a coin in an unproven or
    // losing pocket is left to the paper book. The hard-coded 8609 EXPANDING rule is only the fallback before the seed.
    private fun liveCoinStateRefusal8609(lane: String, launchPhase: String?, pocket: PocketLedger8610.Call?): String? {
        val l = lane.trim().uppercase()
        // V5.0.8770 — code audit (learning 2): an unproven pocket is not a refusal (it was counted as one, advisory, since 8620).
        if (pocket != null) return if (pocket == PocketLedger8610.Call.LOSES) POCKET_LOSES_8610 else null
        return if (coinStatePays8609(l, launchPhase)) null else COIN_STATE_8609
    }

    /** Pure (V5.0.8609): EXPANDING for every lane; PRE_IGNITION too for the sniper. */
    fun coinStatePays8609(lane: String, launchPhase: String?): Boolean {
        val p = launchPhase?.trim()?.uppercase().orEmpty()
        return p == "EXPANDING" || (p == "PRE_IGNITION" && lane.trim().uppercase() == "PROJECT_SNIPER")
    }

    private val LEARNED_WAITS_8604 = listOf("DATA_INCOMPLETE_MOVE_HISTORY", "FALLING_HOUR", "DATA_WAIT_SPENT")

    /**
     * V5.0.8582 §BUY_THE_PULLBACK — the 8577 edge report (2,105 decisions, 26 h, net at the lane's target horizon), meme lanes:
     *   at the high (within 3 % of the peak) n119 -26.9 % PF 0.02 · up >= 10 % in 5 min n175 ~-24 % PF ~0.1 ·
     *   buy pressure >= 60 % n187 -17..-31 % PF <= 0.03 · ran up 5-60 % n83 ~-35 %
     *   10-25 % off the peak n63 +12.5 % PF 1.81 · buy pressure < 40 % n115 +9.4 % PF 1.72 · down > 10 % in 5 min n105 +2.2 %.
     * 8577 made the chase doors advisory and LIVE went 8W/9L PF 0.64 buying tops. A LIVE meme entry at the high is refused
     * whatever else admitted it; pullbacks and dips are what the meme lanes buy. Pure; unknown features never refuse.
     *
     * V5.0.8603 — the "spiking" leg (up >= 10 % in 5 min) is removed. On 18,735 labelled decisions (edge 1794038024285,
     * managed stop -20 / ride +400) the coins it refused were the RUNNERS: 3.1 % went +100 % vs 1.7 % of the coins it passed
     * (all meme lanes 3.0 % vs 1.7 %). A launch being bought is up in its first 5 minutes by definition.
     * V5.0.8642 — buy pressure alone is not an at-the-high signal. BASE_BREAKOUT_FLOW requires >=60% buy share,
     * and the November 9 filled-horizon export does not justify vetoing that feature independently of price.
     * Keep the actual price-versus-peak chase guard; leave tape quality to the setup.
     */
    const val MEME_BUYS_THE_HIGH_8582 = "MEME_BUYS_THE_HIGH_8582"
    private val MEME_LANES_8582 = setOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED", "DIP_HUNTER",
        "QUALITY", "BLUECHIP", "CORE", "CYCLIC")

    fun memeBuysTheHigh8582(lane: String, pxPeak: Double, runupPct: Double, buyPressurePct: Double): Boolean {
        if (lane.trim().uppercase() !in MEME_LANES_8582) return false
        val atHigh = pxPeak.isFinite() && pxPeak >= 0.97 && runupPct.isFinite() && runupPct >= 5.0
        return atHigh
    }

    // superseded by V5.0.8626 — 8604 deleted the runtime read that fed [memeBuysTheHigh8582] into LIVE so live would "decide
    // like the paper book". That book's profit was lost-mark closes at stale marks (8622: 198 of 241 closes, +6.3 SOL, while
    // every priced exit lost -0.6 SOL; fixed 8623), and live went on buying tops: 14:12 dump runnerAdmits8297 live
    // LOSS_BOUGHT_TOP=40 of 63. The read is restored below as [memeEntryRefusal8626], with the coin's stage.

    /**
     * V5.0.8706 §A_STAGE_IS_REFUSED_ON_ITS_OWN_RECORD — the live stage door, rewritten. 8626 named two stages by hand
     * (PEAK_EXHAUSTION, DUMPING: refused until proven positive) from one dump in which "LAUNCH and BREAKOUT were the positive
     * cells", and every other stage was never refused whatever its record said. The 8704 capture, same lanes, 5-min net:
     *   MOONSHOT  LAUNCH n287 -17.3 %  BASE n192 -0.2 % (16 % ran)  BREAKOUT n135 -3.0 %  PULLBACK n72 -8.7 %  PEAK n773 -12.3 %  DUMP n1007 -24.7 %
     *   SHITCOIN  LAUNCH n403 -24.9 %  EXPRESS LAUNCH n371 -22.2 %  — and live runner admits LOSS_BOUGHT_TOP=76 of 110.
     * LAUNCH was unlisted, so live kept buying the worst cell on the board. There is no list now: a live meme entry at a known
     * stage is refused when that lane's own forward record AT THAT STAGE is proven losing (n >= 30, mean + se < 0), and at no
     * other time. A thin record, an unknown stage and a stage that stops losing never refuse; paper trades every stage, so
     * every record keeps moving. The door retires on the one selection-gate rule (memeEntryRefusal8626).
     */
    const val LIVE_STAGE_LOSES_8626 = "LIVE_STAGE_LOSES_8626"
    private const val STAGE_RECORD_MIN_N_8706 = 30

    /** Pure: is a live entry at [stage] refused, given the lane's own record there (n, mean %, se %)? */
    fun stageLoses8626(stage: String?, n: Int, mean: Double, se: Double): Boolean {
        if (stage.isNullOrBlank()) return false
        return n >= STAGE_RECORD_MIN_N_8706 && mean.isFinite() && se.isFinite() && mean + se < 0.0
    }

    /**
     * V5.0.8627 §RUNNER_LANES_BUY_YOUNG_COINS — 8537 edge export (14:12 / 8622, 33,008 rows, age in minutes, 5-min executable
     * net, the 13 seed-basis labels excluded): the runner lanes' decisions on coins more than 24 h old were n1,541 mean -6.2 %
     * PF 0.24 with two 2x moves in 1,541; LIVE admitted 202 of them (28 % of its runner-lane admits: MOONSHOT, EXPRESS) and
     * none went 2x — the "chip trades". Coins under 24 h held every other runner. A runner lane does not buy a coin whose
     * known launch age is over [RUNNER_MAX_AGE_MS_8627]; an unknown age never refuses.
     */
    const val LIVE_RUNNER_STALE_COIN_8627 = "LIVE_RUNNER_STALE_COIN_8627"
    const val RUNNER_MAX_AGE_MS_8627 = 24L * 3_600_000L
    // superseded by V5.0.8631 — the runner lanes are the keys of the one per-lane age table (DiscoveryFresh8631), whose
    // tighter caps stop those lanes evaluating older coins at BotService.laneEvaluationAllowed7951; this 24 h live refusal
    // stays as the outer bound at the gate. was: setOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED")
    private val RUNNER_LANES_8627: Set<String> = com.lifecyclebot.engine.DiscoveryFresh8631.RUNNER_LANE_MAX_AGE_MS_8631.keys

    /** Pure: is a live buy in [lane] of a coin [launchAgeMs] old refused as stale? */
    fun runnerCoinStale8627(lane: String, launchAgeMs: Long?): Boolean =
        com.lifecyclebot.engine.cortex.LaneCheatSheet8323.key8323(lane) in RUNNER_LANES_8627 && launchAgeMs != null && launchAgeMs > RUNNER_MAX_AGE_MS_8627

    /** CandidateAdmission8136.assess8136 (LIVE): the refusal of a meme entry at the high or at a losing stage, else null. */
    fun memeEntryRefusal8626(ts: com.lifecyclebot.data.TokenState, lane: String, stage: String?, nowMs: Long, pocket8874: Boolean = false): String? {
        val first8724 = memeEntryState8696(ts, lane, stage, nowMs) ?: return null
        if (first8724 == LIVE_STAGE_UNREAD_8711) return first8724   // V5.0.9806 (R267) — the coin's own missing reading: no record answers it
        // V5.0.8723 / 8724 — the lane's own record of the coin's market cell (PayingCell8723) answers the lane-wide and broader
        // entry-state priors ([CELL_ANSWERS_8724]). The coin's own chart shapes and the losing record of the setup it trades
        // as are narrower evidence: they are read again and still refuse.
        // V5.0.8874 — a coin carrying its lane's proven agreement pocket ([pocket8874], [answersPriors8874]) answers the same
        // priors: the same per-lane, per-label proof over a narrower group of coins than the lane-wide and origin-wide records.
        val why = if (first8724 in CELL_ANSWERS_8724 && (pocket8874 || (try { PayingCell8723.pays8723(ts, lane, nowMs) } catch (_: Throwable) { false }))) {
            try { PipelineHealthCollector.labelInc("${first8724}_ANSWERED_BY_MARKET_CELL_8724") } catch (_: Throwable) {}
            narrowerRefusal8724(ts, lane.trim().uppercase(), nowMs) ?: return null
        } else first8724
        // V5.0.8895 — the no-setup cohort is the lane's residual, not a strategy: a coin carrying proven pocket evidence is answered
        // there too ([residualAnswered8895]); a named losing setup and the expert avoid shapes still refuse.
        if (why == LIVE_SETUP_LOSES_8714 && residualAnswered8895(ts, lane, nowMs, pocket8874)) return null
        // V5.0.8696 — every entry-state door is learned by the one rule: it stands aside once its own graded refusals prove
        // it refuses winners.
        if (GateOutcome8418.selectionGateRetired8696("CANDIDATE_ADMISSION_8136_$why", lane)) return null
        try { PipelineHealthCollector.labelInc("${why}_BOUND_8696") } catch (_: Throwable) {}
        return why
    }

    /**
     * V5.0.8874 — the market-cell evidence kinds, besides a paying cell, that answer the same priors: a per-lane record proven
     * on its own labels over a narrower group of coins than the lane-wide and origin-wide records.
     */
    private val PRIOR_ANSWERING_KINDS_8874: Set<String> = setOf(AgreementPocket8874.KIND_8874, LlmBands8875.KIND_8875,   // V5.0.8875: the LLM's proven band
        BasePocket8904.KIND_8904,   // V5.0.8904: the proven base pocket
        LanePocket8934.KIND_8934,   // V5.0.8934: the lane's own proven in-band cell
        LaunchSniper8748.KIND_8748, // V5.0.8949: the launch replay's proven rule, armed on this coin's own prints
        RunnerModel8861.KIND_8861,  // V5.0.8987: the runner model's armed pick (the note below)
        BaseBreakout8995.KIND_8995, // V5.0.8995: the base breakout armed on its own forward record for the coin's venue class
        CatchHead9069.KIND_9069,    // V5.0.9069: the catch head armed on its held-out record (+25% before its stop)
        LaunchAge9073.KIND_9073,    // V5.0.9073: the launch-age head armed on its held-out launches
        ReadyPocket9161.KIND_9161,  // V5.0.9161: the READY pocket (liq >= $8.7k, V3 >= 35, forecast >= +2.1 %), proven per lane
        DeepPool9569.KIND_9569,     // V5.0.9569: the deep pool, graded per token
        EarlyReLook9589.KIND_9589,  // V5.0.9589: the early re-look whose own readings match
        RunnerHunter9230.KIND_9230) // V5.0.9230: the runner hunter's pick

    /*
     * V5.0.8987 §THE_ARMED_RUNNER_PICK_ANSWERS_THE_LANE_PRIORS — owner, 24 Nov 22:14: "where's the runner capture gone????
     * theres still heaps of tokens and coins moving thousands of percent a day and we still entirely ignore those". The
     * research rows to 24 Nov (3,435 decisions read at 4 h, an unpriced read counted -100 %): 1.2 % of everything the bot
     * saw was 4x+ four hours on, and the cohort that holds them is pump.fun coins under a $5k cap (n228, +37.3 % mean,
     * 5.3 % at 4x+) — the launch floor, where RunnerModel8861 picks (tape features at the $5,000 cross -> doubled before a
     * 20 % stop). That model was ARMED on its own forward record (picks n1984 +13.5 % +/- 3.5, 2x+ 9 %; every cross n5683
     * +5.5 %) and in 103 min made 38 armed picks: of the 184 candidate episodes carrying them 2 were admitted and none
     * bought — 36 refused LIVE_STAGE_LOSES_8626, the lane-wide record of the launch stage, which the pick is a proven
     * narrower group of (8874 gave the pockets that standing and left the model without it; 8949 gave it to the launch
     * rule). The armed pick now answers the same entry-state priors the pockets do. It is served only while the model is
     * armed (n>=100, mean - 2 SE > 0, positive without its best pick). Safety, structure (RUG_PRONE), economics, the buy
     * door and a NAMED losing setup still refuse it.
     */

    /** Pure (V5.0.8874): does market-cell evidence of [kind] answer the lane-wide entry-state priors? */
    fun answersPriors8874(kind: String?): Boolean = kind != null && kind in PRIOR_ANSWERING_KINDS_8874

    /** The entry-state doors a lane's paying market cell answers: priors over more coins than the cell holds. */
    private val CELL_ANSWERS_8724: Set<String> get() = setOf(LIVE_ORIGIN_COHORT_LOSES_8703, MEME_BUYS_THE_HIGH_8582, LIVE_STAGE_UNREAD_8711, LIVE_STAGE_LOSES_8626)

    /**
     * V5.0.8895 §THE_RESIDUAL_COHORT_IS_NOT_A_STRATEGY — owner, 20 Nov: "how do we improve the trade selection logic??". On 5.0.8893
     * the paying cell's coins were refused 72 times by LIVE_SETUP_LOSES_8714 (payCell8732 admission{...}) and bought 0 times.
     * 8714 refuses the strategy a coin trades as when its lane record loses — and a coin no named setup fired trades as the
     * lane's NO-SETUP cohort (NO_TRIGGER, or OUTSIDE_ENVELOPE_8383): every coin of the lane that matched nothing, the widest
     * record there is. 8724 / 8874 already let a coin's proven paying cell or agreement pocket answer the lane-wide priors,
     * because the cell is proven over a narrower group of coins than they are; the no-setup cohort is the same kind of prior.
     * It is answered for a carried coin ([pocket8874], or the lane's paying cell); a NAMED losing setup still refuses, as do
     * the expert avoid shapes, and every safety, LP, sellability and economics check after this is unchanged. Counted per
     * lane and cohort so the next report says how often it decided.
     */
    private val RESIDUAL_COHORTS_8895: Set<String> = setOf(
        com.lifecyclebot.engine.cortex.LanePlaybook7907.NO_TRIGGER, com.lifecyclebot.engine.cortex.LanePlaybook7907.OUTSIDE_ENVELOPE_8383)
    private val residualCounts8895 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /** Pure: is [setup] a lane's no-setup cohort rather than a named strategy? */
    fun residualCohort8895(setup: String?): Boolean = setup != null && setup in RESIDUAL_COHORTS_8895

    private fun residualAnswered8895(ts: com.lifecyclebot.data.TokenState, lane: String, nowMs: Long, pocket8874: Boolean): Boolean {
        val l = lane.trim().uppercase()
        val setup = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.losingSetup8714(ts, l, nowMs) } catch (_: Throwable) { null }
        if (!residualCohort8895(setup)) return false
        if (!(pocket8874 || (try { PayingCell8723.pays8723(ts, lane, nowMs) } catch (_: Throwable) { false }))) return false
        val k = "$l|$setup"
        if (residualCounts8895.size < 64 || residualCounts8895.containsKey(k))
            residualCounts8895.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LIVE_SETUP_LOSES_8714_RESIDUAL_ANSWERED_8895_$l") } catch (_: Throwable) {}
        return true
    }

    /** Brief (V5.0.8895): how often a carried coin's losing no-setup cohort was answered, by lane and cohort. */
    fun residualLine8895(): String = "residual8895{" + residualCounts8895.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}"

    private val aggregateCohortShadow9651 = java.util.concurrent.atomic.AtomicLong(0L)
    private val aggregateStageShadow9651 = java.util.concurrent.atomic.AtomicLong(0L)
    private val aggregateSetupShadow9651 = java.util.concurrent.atomic.AtomicLong(0L)

    /** V5.0.9651 — token-specific avoid shapes bind; aggregate setup means are advisory telemetry only. */
    private fun narrowerRefusal8724(ts: com.lifecyclebot.data.TokenState, l: String, nowMs: Long): String? {
        if (l !in MEME_LANES_8582) return null
        expertAvoid8692(ts, nowMs)?.let { return it }
        if (setupLoses8714(ts, l, nowMs) != null) aggregateSetupShadow9651.incrementAndGet()
        return null
    }

    private fun memeEntryState8696(ts: com.lifecyclebot.data.TokenState, lane: String, stage: String?, nowMs: Long): String? {
        val l = lane.trim().uppercase()
        val age8627 = try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) } catch (_: Throwable) { null }
        if (runnerCoinStale8627(l, age8627)) return LIVE_RUNNER_STALE_COIN_8627
        // V5.0.9651 — 21 Dec directive §13 & owner per-token grading rule: unrelated cohort/stage/setup aggregate
        // means never veto an individual token. Track as advisory shadow telemetry only.
        if (originLoses8703(ts, l, nowMs)) aggregateCohortShadow9651.incrementAndGet()
        if (l !in MEME_LANES_8582) return null
        val f = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, nowMs) } catch (_: Throwable) { null }
        if (f != null && memeBuysTheHigh8582(l, f.pxPeak, f.runup, f.bp)) return MEME_BUYS_THE_HIGH_8582
        // V5.0.8692 — the expert playbook's avoid shapes (spike-and-fade, staircase down).
        expertAvoid8692(ts, nowMs)?.let { return it }
        val unread9590 = stageUnread8711(stage)
        // V5.0.9806 §NO_STAGE_NO_BUY (R267, brings 8711 back over 9590) — owner, 28 Dec 2026 23:14: "we have to have setup and
        //    stage at time of buy, during hold and at time of sell". 9590 made an unread stage a count only, and live bought
        //    94gHQf (stage UNKNOWN, -16.6 %) and 2H3oWMkN (UNKNOWN, -0.3 %) blind of it. A launch whose stage is not read yet is
        //    read by its launch phase (LanePlaybook7907.features), the reading 9590 was missing for 63hc4n3M at 3 s old; with
        //    neither read, a LIVE buy waits. Downside, owner-chosen: CM8HcX49 (+0.5 %, stage UNKNOWN) waits.
        if (stageRefuses9806(stage, f?.launchPhase) && !tapeActive10019(ts.mint, nowMs)) {
            stageUnreadRefused9806.incrementAndGet()
            return LIVE_STAGE_UNREAD_8711
        }
        if (unread9590) stageUnreadPassed9590.incrementAndGet()
        val st = if (unread9590) null else try { ForwardReturnLabeler7731.stageStatFor7928(l, stage.orEmpty()) } catch (_: Throwable) { null }
        if (stageLoses8626(stage, st?.n60 ?: 0, st?.meanNet60Pct ?: Double.NaN, st?.stderr60Pct ?: Double.NaN)) aggregateStageShadow9651.incrementAndGet()
        if (setupLoses8714(ts, l, nowMs) != null) aggregateSetupShadow9651.incrementAndGet()
        return null
    }

    /**
     * V5.0.8714 §LIVE_DOES_NOT_BUY_THE_SETUP_ITS_OWN_RECORD_SAYS_LOSES — owner: "cortex and setups still show signs of being
     * completely backwards pretty much everywhere". The Cortex setups panel, 8712: MOONSHOT RS_LEADER n12 -29.2 % ±7.4,
     * BREAKOUT_RUNNER n12 -17.6 % ±4.1, HIGHER_LOW_PULLBACK -23.4 %, no-setup (NO_TRIGGER) n22 -13.5 % ±6.6 — and live bought
     * them: a setup's record refused only through the playbook's own doors, which stopped binding with 8577/8696, and those
     * waited for 30 labels. The strategy a coin trades as now refuses a live entry when its own record in that lane is
     * losing by the mirror of the cold-start proof (LanePlaybook7907.coldLosing8714: the same 12 labels, mean + 1.5 SE below
     * zero). Paper keeps trading every setup, so a record that turns stops refusing, and the door retires on the one
     * selection-gate rule if the coins it refuses win (memeEntryRefusal8626).
     */
    const val LIVE_SETUP_LOSES_8714 = "LIVE_SETUP_LOSES_8714"

    private fun setupLoses8714(ts: com.lifecyclebot.data.TokenState, lane: String, nowMs: Long): String? {
        val setup = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.losingSetup8714(ts, lane, nowMs) } catch (_: Throwable) { null } ?: return null
        try { PipelineHealthCollector.labelInc("LIVE_SETUP_LOSES_8714_${lane}_${setup.take(32)}") } catch (_: Throwable) {}
        return LIVE_SETUP_LOSES_8714
    }

    /**
     * V5.0.8711 §A_COIN_WHOSE_STAGE_NOBODY_READ_IS_NOT_BOUGHT_LIVE — 8708 live, every admit by the stage it was bought at
     * (runnerAdmits8297 byStage): MOONSHOT|UNKNOWN n7 0 wins, 7 bought the top; CASHGEN|UNKNOWN n2 0 wins; EXPRESS / MOONSHOT
     * NO_SETUP n4 0 wins — all through NATIVE_QUALIFIED_ADMIT_8259, 17 of 17 at the top. The stage door "never refuses an
     * unknown stage", so the coins it could say nothing about were the ones live bought, while the only stage that pays on
     * the bot's own record (BASE: MOONSHOT +2.2 %, SHITCOIN +2.3 %, MANIPULATED +4.5 %, 14-16 % running) needs the stage
     * read to be recognised at all. A live meme entry whose stage is unread is refused until it is read; the coin is
     * judged again every cycle, and the door retires on the one selection-gate rule if the coins it refuses win.
     */
    const val LIVE_STAGE_UNREAD_8711 = "LIVE_STAGE_UNREAD_8711"
    private val stageUnreadPassed9590 = java.util.concurrent.atomic.AtomicLong(0L)
    private val stageUnreadRefused9806 = java.util.concurrent.atomic.AtomicLong(0L)
    /** DiagnosisBrief8438: coins whose stage was unread at the entry-state check and were not refused for it (5.0.9590). */
    fun stageUnreadLine9590(): String = "stageUnread9806[refused=${stageUnreadRefused9806.get()} readByLaunchPhase=${stageUnreadPassed9590.get()} rule=a LIVE meme buy needs the coin's stage read, or a launch's launch phase; with neither it waits (R267)]"

    /** Pure (V5.0.9806, R267): does a LIVE meme buy wait for its stage? Neither the stage nor a launch's launch phase is read. */
    internal fun stageRefuses9806(stage: String?, launchPhase: String?): Boolean = stageUnread8711(stage) && stageUnread8711(launchPhase)

    // V5.0.10019 — owner: a coin printing live (5+ trades in 30 s) has a readable stage of its own tape; it is not held unread.
    internal const val LIVE_PRINTS_10019 = 5
    private const val LIVE_WINDOW_MS_10019 = 30_000L

    private fun tapeActive10019(mint: String, nowMs: Long): Boolean = try {
        var n = 0
        TradeTape8100.onTape9737(mint) { q ->
            var k = q.size - 1
            while (k >= 0 && n < LIVE_PRINTS_10019) {
                if (!q.isPriceOnlyAt(k) && nowMs - q.atMsAt(k) in 0L..LIVE_WINDOW_MS_10019) n++
                k--
            }
        }
        n >= LIVE_PRINTS_10019
    } catch (_: Throwable) { false }

    /** Pure: is [stage] unread (absent or the UNKNOWN placeholder)? */
    fun stageUnread8711(stage: String?): Boolean = stage.isNullOrBlank() || stage.trim().equals("UNKNOWN", ignoreCase = true)

    const val LIVE_ORIGIN_COHORT_LOSES_8703 = "LIVE_ORIGIN_COHORT_LOSES_8703"

    /**
     * V5.0.8703 — owner: "it's meant to be the entire sol network, not just pump fun". 8689: 73 % of everything judged was
     * pump.fun-minted and every band of it lost (-4 .. -20 % net), so the wallet's one or two slots filled with it. A coin
     * whose origin x pool-depth cohort is proven losing on its own forward record takes LIVE capital only when it carries a
     * proven edge of its own (LiveEdgeGate7877.edge8114Live8538: proven setup / cell / kind, measured edge, runner forming,
     * shadow audit, chart BUY, Cortex strong).
     */
    /**
     * Pure (V5.0.8770 §A_CELL_VETO_BEATS_THE_LANE_NOT_ZERO) — code audit (learning 2): the cohort door compared its cell's mean
     * with zero. In a market whose base rate is negative nearly every cell is below zero (log: marketCohort LOSING in almost
     * every band; the door n259 PROTECTING), so it vetoed every candidate the lane picked whatever the lane's own record. It
     * binds now only when the cohort does worse than the coins the lane keeps ([kept]: its admitted record) by more than two
     * standard errors of the difference — the bar refusalAuthority8715 holds the edge model to. No kept record of 30, no veto.
     */
    fun cohortWorseThanKept8770(cohort: ForwardReturnLabeler7731.CellStat?, kept: ForwardReturnLabeler7731.CellStat?): Boolean {
        if (cohort == null || kept == null || kept.n60 < 30) return false
        val se = kotlin.math.hypot(cohort.stderr60Pct, kept.stderr60Pct)
        return se.isFinite() && cohort.meanNet60Pct.isFinite() && kept.meanNet60Pct.isFinite() &&
            cohort.meanNet60Pct < kept.meanNet60Pct - 2.0 * se
    }

    private fun originLoses8703(ts: com.lifecyclebot.data.TokenState, lane: String, nowMs: Long): Boolean {
        val cohort = try { MarketCohort8701.provenLosing8703(ts) } catch (_: Throwable) { null } ?: return false
        val kept8770 = try { ForwardReturnLabeler7731.laneDecisionStats8094(lane).first } catch (_: Throwable) { null }
        if (!cohortWorseThanKept8770(try { ForwardReturnLabeler7731.laneStatFor7737(cohort) } catch (_: Throwable) { null }, kept8770)) {
            try { PipelineHealthCollector.labelInc("ORIGIN_COHORT_NOT_WORSE_THAN_LANE_8770_$cohort") } catch (_: Throwable) {}
            return false
        }
        val ownEdge = try { LiveEdgeGate7877.edge8114Live8538(ts, lane, nowMs, ticket = false) } catch (_: Throwable) { null }
        try { PipelineHealthCollector.labelInc("ORIGIN_COHORT_LOSING_8703_${cohort}_${if (ownEdge != null) "OWN_EDGE_$ownEdge" else "REFUSED"}") } catch (_: Throwable) {}
        return ownEdge == null
    }

    private fun expertAvoid8692(ts: com.lifecyclebot.data.TokenState, nowMs: Long): String? {
        val m1 = try { MultiTimeframeCharts8521.snapshot8521(ts, MultiTimeframeCharts8521.Frame8521.M1, nowMs) } catch (_: Throwable) { return null }
        val flow = try { FlowRead8546.read8546(ts.mint, nowMs) } catch (_: Throwable) { null }
        val sellDominant = flow?.takeIf { it.known }?.let { it.sellSol2m > it.buySol2m }
        return when {
            ExpertSetups8692.spikeFade8692(m1, sellDominant) -> ExpertSetups8692.SPIKE_FADE_8692
            ExpertSetups8692.staircaseDown8692(m1) -> ExpertSetups8692.STAIRCASE_DOWN_8692
            else -> null
        }
    }

    /** Does [reason] bind under lane authority? The listed integrity doors always; a learned door once its record protects (8715). */
    fun binding8577(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val r = reason.uppercase()
        // V5.0.8650 — the single admission's actual negative setup/cell/timing verdict cannot
        // be reversed by a generic native score at this layer or again at LiveEdgeGate.
        if (CandidateAdmission8136.verifiedRecordDoor8650(r.removePrefix("CANDIDATE_ADMISSION_8136_"))) return true
        if (LEARNED_WAITS_8604.any { r.contains(it) }) return false
        if (BINDING_8577.any { r.contains(it) }) return true
        // V5.0.8715 — a learned door binds once its own graded record proves the coins it says no to lose.
        return try { GateOutcome8418.doorProtects8715(r) } catch (_: Throwable) { false }
    }

    /**
     * Pure: the admission-level refusals that stay binding. A DATA_INCOMPLETE defer binds only as the executable minimum
     * (stale price, a critical fact unobserved, unknown cost); the entry-wait / move-unread variants and the falling-hour
     * wait are learned doors. [costKnown]: the candidate's round-trip cost is a finite, non-negative figure.
     */
    fun bindingAdmission8577(d: CandidateAdmission8136.Decision8136, costKnown: Boolean): Boolean {
        if (d.reason == "DATA_INCOMPLETE_DEFER_8136") {
            // V5.0.8649 — a known fee is not a known, executable forecast.
            // 8648 promoted a native-qualified DATA defer with cost=known,
            // expected move=NaN to LIVE ADMIT, only to fail at the send boundary.
            if (!costKnown || !d.expectedNetPct.isFinite()) return true
            return d.trace.any { line ->
                line.startsWith("criticalUnobserved8170=") ||
                    (line.startsWith("missing=") && line.removePrefix("missing=").split(',').any { it.trim() == "price" })
            }
        }
        if (d.reason == CandidateAdmission8136.FALLING_HOUR_DEFER_8418) return false
        return binding8577(d.reason)
    }

    internal fun withPaperPrior(d: CandidateAdmission8136.Decision8136, losing: Boolean): CandidateAdmission8136.Decision8136 =
        if (losing) d.copy(trace = d.trace + "paperLanePrior=$PAPER_LOSING_8608") else d

    /**
     * CandidateAdmission8136.assess8136 (LIVE): the lane-qualified candidate's refusal by a learned door becomes an ADMIT
     * carrying that door as advisory; a binding refusal and a paper / unqualified candidate pass through unchanged. Every
     * decision of a qualified LIVE candidate is marked [CandidateAdmission8136.Decision8136.laneQualified8577] for the gate.
     */
    fun apply8577(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                  highRefusal8582: String? = null, launchPhase8609: String? = null,
                  pocket8610: PocketLedger8610.Call? = null, nowMs9325: Long = System.currentTimeMillis()): CandidateAdmission8136.Decision8136 {
        val r = applyLane8577(c, d, highRefusal8582, nowMs9325)
        if (!enabled8577 || !c.live || !r.admitted) return r
        val why = liveCoinStateRefusal8609(c.lane, launchPhase8609, pocket8610) ?: return r
        // V5.0.8620 §REPORT_ONLY_UNTIL_PROVEN — owner (8616 live): "still has 0 live buys". 8607 traded live and was net positive
        // (10 closes, PF 1.15); 8608 / 8609 / 8610 then each refused nearly every live candidate in a cold market. The coin-state /
        // pocket verdict is now counted and traced on the admit (the tuning report shows what it would have refused and how those
        // coins did), never a refusal, until its record against live closes earns it the right to bind.
        try { PipelineHealthCollector.labelInc("${why}_ADVISORY_8620_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return r.copy(trace = r.trace + "advisory8620=$why coinState8609=${launchPhase8609 ?: "-"}")
    }

    // ── V5.0.9022 §THE_MODELS_PICK_IS_BOUGHT ─────────────────────────────────────────────────────────────────────────────
    // Owner, 26 Nov 01:07: "the model has to buy the winning trades". 5.0.9020 research rows, pump.fun mints, one worst read
    // per coin-hour, under an approximation of the bot's own exits: forecast >= +5 % n473 +18.6 % +/- 14.4 with 8.0 % reaching
    // +100 % and 2.1 % +400 %; forecast < 0 n2257 +0.4 % +/- 3.1 with 3.6 % / 0.5 %. The model finds where the runners are —
    // and its picks met the same learned short-term refusals as every other candidate (24 h: ~110 pump.fun coins picked, 0
    // bought in the capture's session). A pick is a LIVE candidate the model calls POSITIVE (its own out-of-sample authority,
    // or an earned conviction tier) with a forecast of [PICK_MIN_PRED_PCT_9022]+. For a pick the learned short-term
    // refusals ([PICK_ADVISORY_9022]: the coin's own move against cost, setup / cell / timing / stage records, the lane's
    // probe slot, watch-first, the chase door) are carried as advisory, at the admission and at the gate. Everything else
    // binds as before: safety, structural risk, the buy-the-high refusal, critical data, LP / RugCheck / holder / authority
    // proofs at the door, the kill switch, sizing and the wallet. Inside the noise on the record above — the owner's call;
    // every pick is counted by what happened to it ([pickLine9022]).
    const val PICK_MIN_PRED_PCT_9022 = 5.0
    const val PICK_TRACE_9022 = "modelPick9022"
    private val PICK_ADVISORY_9022 = listOf(
        "EXECUTION_ECONOMICS_8136", "EXECUTION_NET_NONPOSITIVE_8629", "SHEET_AVOID_8323", "CELL_PROVEN_LOSING_8136",
        "SETUP_RECORD_LOSING_8136", "LIVE_SETUP_LOSES_8714", "LIVE_STAGE_LOSES_8626", "TIMING_ADVERSE_8136",
        "TIMING_RECORD_NEGATIVE_8094", "PICKED_SETUP_RECORD_NEGATIVE_8094", "TACTIC_RECORD_LOSING_8094",
        "NET_EDGE_COIN_TOO_SLOW_8035", "NET_EDGE_SCALP_COIN_TOO_FLAT_8054", "LANE_REALISED_LOSING_PROBE_OCCUPIED_8424",
        "LANE_REALISED_LOSING_PROVEN_PROBE_WAIT_8424", "WATCH_FIRST_7994", "CELL_PROOF_NEGATIVE_7731",
        "STAGE_PROVEN_LOSING_7928", "LIVE_SOURCE_PROVEN_LOSING_8536", "CHASING_SPIKE_8065", "LIVE_NON_POSITIVE_EXPECTANCY_7828",
        "EDGE_7877",
        // superseded by V5.0.9151 — owner, 1 Dec ("do all of it", deep dive recommendation): a pick no longer passes this
        //    coin's own big loss (BIG_LOSER_8130: the mint lost big minutes ago) or its rug-prone stage (STRUCTURAL_RISK_8136,
        //    9023); both are per-token facts, not aggregate records. Was: "BIG_LOSER_8130", ... "STRUCTURAL_RISK_8136".
    )
    // V5.0.9609 — "CHART_NOT_GREEN_9607" stood on this list in 9607, and [fireAdvisory9025] reads the list too, so the chart
    //    wait stopped armed launch fires (18 Dec 02:33, 5.0.9607: launchFires9025 STOPPED:CHART_NOT_GREEN_9607_NO_CHART_YET=95,
    //    STALLED_AT_HIGH=9, ADMITTED=15, no fill). A model pick is still stopped by it: the reason is on no pick-advisory
    //    list, and [BINDING_8577] holds it. The fire's own list ([FIRE_ADVISORY_9025]) now carries it.
    private val PICK_NEVER_9022 = listOf("SAFETY", "MEME_BUYS_THE_HIGH", "DATA_INCOMPLETE", "RUGCHECK", "RUG_DRAIN", "HONEYPOT", "LP_", "HOLDER", "KILL_SWITCH",
        "LIFE_SPENT_9603", "LIFE_LOOKUP_9603")   // V5.0.9603 — a pick never buys a coin past its own peak (CoinLife9603)

    /** Pure: is [c] a pick — LIVE, the model's POSITIVE call, a forecast of [PICK_MIN_PRED_PCT_9022]+? */
    fun modelPick9022(c: CandidateAdmission8136.Candidate8136): Boolean =
        c.live && EdgeModel8537.callOf(c.edge8537) == EdgeModel8537.Call.POSITIVE && (c.edge8537?.predPct ?: Double.NaN) >= PICK_MIN_PRED_PCT_9022

    /** Pure: is [reason] a learned short-term refusal a pick is not stopped by? */
    fun pickAdvisory9022(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val r = reason.uppercase()
        return PICK_NEVER_9022.none { r.contains(it) } && PICK_ADVISORY_9022.any { r.contains(it) }
    }

    /** LiveEdgeGate7877: the gate's learned refusal [reason] does not stop an admitted pick; counted either way. */
    fun pickPassesAtGate9022(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (admission == null || admission.trace.none { it.startsWith(PICK_TRACE_9022) }) return false
        val pass = pickAdvisory9022(reason)
        notePick9022(if (pass) "GATE_PASSED" else "GATE_STOPPED", reason)
        return pass
    }

    private val picks9022 = ConcurrentHashMap<String, AtomicLong>()
    private val lastPicks9022 = java.util.concurrent.ConcurrentLinkedDeque<String>()
    private fun notePick9022(outcome: String, reason: String?) {
        val why = (reason ?: "").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(44)
        picks9022.computeIfAbsent(if (why.isBlank()) outcome else "$outcome:$why") { AtomicLong() }.incrementAndGet()
    }

    /** The decision a pick leaves the admission with: its learned short-term refusal carried as advisory; marked for the gate. */
    internal fun pickDecision9022(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136): CandidateAdmission8136.Decision8136 {
        if (!modelPick9022(c)) return d
        val pred = c.edge8537?.predPct ?: return d
        val net = if (d.expectedNetPct.isFinite()) maxOf(d.expectedNetPct, pred) else pred
        val out = when {
            d.admitted -> { notePick9022("ADMITTED", null); d.copy(expectedNetPct = net, trace = d.trace + "$PICK_TRACE_9022 pred=$pred") }
            pickAdvisory9022(d.reason) -> {
                notePick9022("ADMITTED_PAST", d.reason)
                d.copy(terminal = CandidateAdmission8136.Terminal8136.ADMIT, reason = CandidateAdmission8136.EDGE_MODEL_PROVEN_8537,
                    specific = true, expectedNetPct = net, trace = d.trace + "$PICK_TRACE_9022 pred=$pred advisory=${d.reason}")
            }
            else -> { notePick9022("STOPPED", d.reason); d }
        }
        val why = if (out.admitted) "ADMIT" else d.reason
        val missing = if (out.terminal == CandidateAdmission8136.Terminal8136.DEFER_DATA)
            CandidateAdmission8136.deferCauses8700(out.trace).take(6).joinToString(",") else ""
        lastPicks9022.addLast("${c.mint.take(6)}|${c.lane}|${"%+.0f".format(pred)}|$why|mint=${c.mint}" +
            if (missing.isEmpty()) "" else "|missing=$missing")
        while (lastPicks9022.size > 8) lastPicks9022.pollFirst()
        return out
    }

    /** Brief: what happened to the model's picks this session, by outcome and refusal, and the last eight. */
    fun pickLine9022(): String =
        "modelPicks9022[min=+${PICK_MIN_PRED_PCT_9022.toInt()}% {" + picks9022.entries.sortedByDescending { it.value.get() }.take(14)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} last{" + lastPicks9022.joinToString(" ").ifBlank { "-" } +
            "} rule=a LIVE model pick is not stopped by a learned short-term refusal at the admission or the gate; safety, structure, the high, critical data, the door's proofs and sizing bind; counted per decision, not per coin]"

    // ── V5.0.9221 §EACH_LANE_TRADES_ITS_OWN_ROLE ─────────────────────────────────────────────────────────────
    // Owner, 3 Dec 13:50: "there are about 30 individual traders, lanes, specialists ... before I over complicated it with
    // gates and vetoes it was making profitable trades across the full meme trader"; 14:14, confirmed: each lane trades its
    // own role, and the veto wall comes back to what keeps money safe.
    // Measured (owner's exports of 3 Dec 10:16, research rows 30 Nov-3 Dec, first decision per lane per coin per Brisbane
    // day, 11+ marks; RUN = +25 % before -15 %, STOP = the reverse; DATA_MAP section 327):
    //   coins a lane's own scorer admitted   SHITCOIN 125 / 71, MOONSHOT 204 / 154, EXPRESS 240 / 228, CORE 104 / 86
    //   coins its own scorer refused         SHITCOIN 208 / 266, MOONSHOT 133 / 191, EXPRESS 78 / 121, CORE 236 / 250
    //   by stage, every lane: BASE_START 79 / 14 (SHITCOIN) .. 81 / 14 (CORE); FRESH_LAUNCH 52 / 74; DUMPING 19 / 38
    // and the 12:50 report (5.0.9216): MOONSHOT qualified 122, final gate 4 allowed / 81 blocked, 0 bought; EXPRESS 99, 0 / 70;
    // SHITCOIN 64, 0 / 50; the lanes' own stage records BASE +13.4 % .. +20.3 % on n360 .. n1178, every other stage negative.
    // A LIVE candidate its own lane's scorer qualified (CandidateAdmission8136.specialistQualified8539), at a read stage whose
    // record in THAT lane is proven positive (n >= [ROLE_MIN_N_9221], mean - 2 SE > 0), is a role pick: the learned
    // short-term refusals an armed fire passes ([fireAdvisory9025]: the coin's move against cost, setup / cell / timing /
    // stage / source records, the probe slot, watch-first, the chase door, the plan wait, the V3 score floor, the edge
    // model) are carried as advisory at the admission, the edge gate and the final gate, and its expected net is the stage
    // record's mean. The never-list binds exactly as for a pick or a fire: safety, the buy-the-high refusal, critical data,
    // RugCheck / LP / holder / authority proofs at the door, the kill switch; then sizing and the wallet. A danger stage
    // (DUMPING / RUG_PRONE / PEAK_EXHAUSTION) is never a role pick. A stage whose record is not proven changes nothing.
    const val ROLE_TRACE_9221 = "rolePick9221"
    internal const val ROLE_MIN_N_9221 = 60

    /** Pure: the lane's stage record as a role pick's expected net, or null when it does not prove (n, mean - 2 SE > 0, not a danger stage). */
    internal fun roleRecord9221(stage: String, n: Int, meanPct: Double, sePct: Double): Double? {
        if (stage.isBlank() || stageUnread8711(stage)) return null
        val st = stage.trim().uppercase()
        if (DANGER_STAGES_9074.any { st.contains(it) }) return null
        return if (n >= ROLE_MIN_N_9221 && meanPct.isFinite() && sePct.isFinite() && sePct >= 0.0 && meanPct - 2.0 * sePct > 0.0) meanPct else null
    }

    private val roles9221 = ConcurrentHashMap<String, AtomicLong>()
    private fun noteRole9221(lane: String, outcome: String, reason: String?) {
        val why = (reason ?: "").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(40)
        val k = lane.trim().uppercase() + ":" + (if (why.isBlank()) outcome else "$outcome:$why")
        if (roles9221.size < 256 || roles9221.containsKey(k)) roles9221.computeIfAbsent(k) { AtomicLong() }.incrementAndGet()
    }

    // A verified rule record qualifies the setup for consideration. Pricing
    // that decision still needs independent evidence for this mint and setup.
    internal fun candidateNet9549(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136): Double? {
        val chosen = d.chosenSetup ?: c.selectedSetup ?: return null
        val gross = if (chosen == c.selectedSetup) c.expectedGrossPct else c.expectedGrossBySetup[chosen] ?: return null
        val net = gross - c.costPct
        return net.takeIf { it.isFinite() && it > 0.0 && NetEdge8030.entryClears8030(gross, c.costPct, c.costMargin8391) }
    }

    /** The decision a LIVE role pick ([stageRecord]: the lane's own record at the candidate's stage) leaves the admission with. */
    internal fun roleDecision9221(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                                  stageRecord: ForwardReturnLabeler7731.CellStat? = try {
                                      if (c.stage.isBlank()) null else ForwardReturnLabeler7731.stageStatFor7928(c.lane, c.stage)
                                  } catch (_: Throwable) { null },
    ): CandidateAdmission8136.Decision8136 {
        if (!c.live || !CandidateAdmission8136.specialistQualified8539(c)) return d
        val stageRec = stageRecord?.let { roleRecord9221(c.stage, it.n60, it.meanNet60Pct, it.stderr60Pct) }
        val setup9227 = if (stageRec == null) setupPick9227(c) else null   // V5.0.9227 — the 8114 door: the coin's proven setup
        val rec = stageRec ?: setup9227?.meanPct ?: return d
        val what = if (stageRec != null) c.stage.trim().uppercase() else "$SETUP_TAG_9227${setup9227!!.id}"
        val tag = "$ROLE_TRACE_9221 $what rec=${"%.1f".format(java.util.Locale.US, rec)}"
        val k9227 = if (stageRec != null) "" else SETUP_TAG_9227.dropLast(1) + "_"   // V5.0.9227 — setup picks counted apart
        return when {
            d.admitted -> { noteRole9221(c.lane, "${k9227}ADMITTED", null); d.copy(trace = d.trace + tag) }
            roleAdvisory9610(d.reason) -> {
                // The role record can answer an advisory; it cannot quote
                // the move for this mint or borrow another setup's move.
                val chosen = d.chosenSetup ?: c.selectedSetup
                val net = candidateNet9549(c, d)
                if (net == null) {
                    noteRole9221(c.lane, "${k9227}TOKEN_ECONOMICS_REQUIRED", d.reason)
                    return d.copy(trace = d.trace + "roleTokenEconomicsRequired setup=${chosen ?: "-"}")
                }
                noteRole9221(c.lane, "${k9227}ADMITTED_PAST", d.reason)
                d.copy(terminal = CandidateAdmission8136.Terminal8136.ADMIT, reason = "SPECIFIC_EDGE_PROVEN_8136",
                    specific = true, expectedNetPct = net, trace = d.trace + "$tag advisory=${d.reason}")
            }
            else -> { noteRole9221(c.lane, "${k9227}STOPPED", d.reason); d }
        }
    }

    // ── V5.0.9227 §THE_8114_DOOR_GRADED_PER_COIN ──────────────────────────────────────────────────────────────
    // Owner, 3 Dec 22:07: "the last version that actually traded with quality returns was around apk v5.0.8112 ... I want how
    // it traded ... it was able to pick tokens that were running". 8113 / 8114 (379ad2fa0, 15 Oct: ~40 % wins, 0.195 -> 0.434
    // SOL, AUDIT_REGRESSION_8298 section 2) bought through LIVE_PROVEN_SETUP_ONLY_8059: the coin fired a setup whose record in
    // its lane was proven (30+ labels, mean - SE > 0; LanePlaybook7907.provenSetup8056). 8136 put CandidateAdmission in front
    // of that door, and its learned refusals now stop a coin before its proven setup is read.
    // Measured on the owner's 21:42 research rows, per coin, first decision, 1 h, clean labels, walk-forward: lane setups
    // proven on 1 Dec (CORE LAUNCH_CONTINUATION / OPP_CONTINUATION, EXPRESS and SHITCOIN LAUNCH_CONTINUATION, MANIPULATED
    // IGNITION_5M, MOONSHOT and PROJECT_SNIPER LAUNCH_LADDER_PROVEN) applied to 2 Dec coins: alone n282 -6.2 % (33 % win);
    // with a forecast >= 0 n60 +28.2 %, median +12.3 %, 73 % win; and under $100k n58 +30.5 %, median +13.8 %, 74 % win
    // (every coin on 2 Dec -8.0 %, 23 % win). So the door is the 8114 door and the coin is still graded on itself: a setup
    // pick is a role pick (carried past the same advisory refusals, never past the never-list), then 9225 keeps it only when
    // the per-coin rank makes it STRONG (lane top fifth, forecast >= 0) and 9226 only outside a losing cap band.
    internal const val SETUP_MIN_N_9227 = 30
    private const val SETUP_TAG_9227 = "SETUP:"

    /** Pure: does [e] prove as the 8114 door read it (30+ labels, mean - SE > 0, net of cost, not outlier-suspect)? */
    internal fun setupProves9227(e: CandidateAdmission8136.Evidence8136): Boolean =
        !e.suspect8290 && e.netOfCost && e.n >= SETUP_MIN_N_9227 && e.lowerPct.isFinite() && e.lowerPct > 0.0

    /** Pure: the coin's best proven fired setup in its lane (highest mean - SE), none at a danger stage. */
    internal fun setupPick9227(c: CandidateAdmission8136.Candidate8136): CandidateAdmission8136.Evidence8136? {
        val st = c.stage.trim().uppercase()
        if (st.isNotBlank() && DANGER_STAGES_9074.any { st.contains(it) }) return null
        return c.setups.filter { setupProves9227(it) }.maxByOrNull { it.lowerPct }
    }

    // ── V5.0.9225 §AN_AVERAGE_NEVER_BUYS_A_COIN_ON_ITS_OWN — owner, 3 Dec 21:42: "it's choked out buying the wrong waves
    //    again ... not grading per coin, still on averages". 18:29-21:13 on 5.0.9223 / 9224: ten live buys, six closed, all
    //    six losses (-0.032 SOL): EXPRESS at $145k / $153k / $171k caps (-4.8 %, -15.3 %, -11.1 %), MOONSHOT $83k / $158k
    //    (-15.5 %, -4.2 %), SHITCOIN $75k (-13.7 %). 21:33 report: rolePicks9221 MOONSHOT:ADMITTED_PAST:EDGE_MODEL_NEGATIVE
    //    =318, EXPRESS 86, SHITCOIN 63 + 76; the base pocket graded under the lanes' own exits on pump.fun coins:
    //    UNPROVEN n102 +4.1 % +/- 4.5, held -14.2 %. 9221 / 9223 let a lane's 60-minute STAGE AVERAGE (n1173 +14.9 % for
    //    MOONSHOT at BASE) carry every coin that lane qualified at that stage; the per-coin rank (PerTokenRank9144: the
    //    lane's lead scorer, forward rank IC +0.25 .. +0.45 per lane) was asked only to refuse its bottom half.
    //    A role pick admitted past a refusal, or a move priced from the stage record (grossFromRoleStage9223), now stands
    //    only when the per-coin rank judged the coin STRONG (its lane's top 20 % on the lead scorer, forecast >= 0);
    //    otherwise the refusal it was carried past is restored (DATA_MAP section 330). ──
    private val roleNotStrong9225 = java.util.concurrent.atomic.AtomicLong(0L)
    fun roleNotStrongCount9225(): Long = roleNotStrong9225.get()

    /** Pure: does [trace] carry the stage average past a refusal (9221) or into the move (9223) without a STRONG per-coin rank? */
    internal fun averageCarriedWithoutRank9225(trace: List<String>): Boolean {
        val carried = trace.any { (it.startsWith(ROLE_TRACE_9221) && it.contains("advisory=")) || it.startsWith("grossFromRoleStage9223") }
        val strong = trace.any { it.startsWith(PerTokenRank9144.TRACE_9144) && it.contains("verdict=STRONG") }
        return carried && !strong && !PerTokenRank9144.nativeRead9286(trace)
    }

    /**
     * After the per-coin rank, restore an average-carried refusal unless the established positive grade or the current
     * native witness has already answered it. The latter is restricted to classified records for this chosen setup.
     */
    fun rolePerCoin9225(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                       nowMs9325: Long = System.currentTimeMillis()): CandidateAdmission8136.Decision8136 {
        if (!c.live || !d.admitted) return d
        val was = d.trace.lastOrNull { it.startsWith(ROLE_TRACE_9221) && it.contains("advisory=") }?.substringAfter("advisory=")?.trim()
        val restored = was?.takeIf { it.isNotBlank() } ?: ROLE_NOT_STRONG_9225
        val certified = PerCoinTruth9256.certified9325(restored, c.mint, c.lane, nowMs9325,
            d.chosenSetup ?: c.nativeSetup8213 ?: "UNKNOWN", "LIVE")
        if (certified && was != null) return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE,
            reason = restored, specific = true, trace = d.trace + "certifiedRecord9325 restored=$restored")
        if (!averageCarriedWithoutRank9225(d.trace)) return d
        // A current native witness can already have answered this pooled record in admission. Carry that exact
        // setup's answer through the downstream role check even when the advisory model has no positive forecast.
        // The restored refusal must itself be a classified record: money, safety and authoritative negatives stand.
        val nativeWitness9302 = d.trace.any { it.startsWith("${NativeRecordPolicy9302.TRACE} ") }
        if (!certified && entryRecordAdvisory9302(c, d, restored, nativeWitness9302)) {
            PerCoinTruth9256.notePassed9257(c.mint, restored, nowMs9325,
                lane = c.lane, setup = d.chosenSetup ?: c.nativeSetup8213, mode = "LIVE")
            return d.copy(trace = d.trace + "${NativeRecordPolicy9302.TRACE} roleRecord=${was ?: ROLE_NOT_STRONG_9225} setup=${c.nativeSetup8213}")
        }
        // V5.0.9256 — "not STRONG" is the edge model's rank (graded on the labeler's marks): it binds once graded per coin
        if (!certified && PerCoinTruth9256.asideAt9256(ROLE_NOT_STRONG_9225, c.mint, c.lane, nowMs9325,
                setup = d.chosenSetup ?: c.nativeSetup8213, mode = "LIVE")) return d.copy(trace = d.trace + "${PerCoinTruth9256.TRACE_9256} stoodAside=$ROLE_NOT_STRONG_9225")
        roleNotStrong9225.incrementAndGet()
        noteRole9221(c.lane, "NOT_STRONG_9225", was)
        return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = was?.takeIf { it.isNotBlank() } ?: ROLE_NOT_STRONG_9225,
            specific = true, trace = d.trace + "roleNotStrong9225 restored=${was ?: ROLE_NOT_STRONG_9225}")
    }
    const val ROLE_NOT_STRONG_9225 = "ROLE_PICK_NOT_STRONG_PER_COIN_9225"

    /** LiveEdgeGate7877 (through [advisoryAtGate8577]): the gate's learned refusal does not stop an admitted role pick; counted. */
    fun rolePassesAtGate9221(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (!enabled8577 || admission == null || !admission.admitted || reason.isNullOrBlank() ||
            admission.trace.none { it.startsWith(ROLE_TRACE_9221) }) return false
        val pass = roleAdvisory9610(reason)
        noteRole9221("ALL", if (pass) "GATE_PASSED" else "GATE_STOPPED", reason)
        return pass
    }

    /** Brief: what each lane's role picks met this session, by lane, outcome and refusal. */
    fun roleLine9221(): String =
        "rolePicks9221[min n$ROLE_MIN_N_9221 {" + roles9221.entries.sortedByDescending { it.value.get() }.take(18)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} rule=a LIVE candidate its own lane qualified, at a stage that lane's own record proves (mean-2SE>0), is not stopped by a learned short-term refusal at the admission or the gates; safety, the high, critical data, the door's proofs, a danger stage and sizing bind]"

    // ── V5.0.9025 §AN_ARMED_FIRE_IS_TRADED_AS_IT_WAS_GRADED ─────────────────────────────────────────────
    // The 03:49 capture's LAUNCH_RULE_8748 funnel (23 coins carrying an armed fire of the proven rule, forward n5913
    // +7.7 +-2.2 %): admitted 16, the gate allowed 2, bought 0. Apart from safety (9 — the holder rule, unchanged) the
    // endings were the learned short-term records: EXECUTION_ECONOMICS 5, TIMING_RECORD_NEGATIVE 2, CHASING_SPIKE 2, the
    // lane's probe slot 2, NO_PLAN_WAIT 1, LIVE_SOURCE_PROVEN_LOSING 1. The replay graded the rule on every fire of its
    // trigger, the ones those records refuse included, and every pass through them is seconds the launch-hour export
    // prices at about 13 points per ten (LaunchSniper8748.fireRecord9025). Inside the fire's own graded window a LIVE
    // candidate is a pick exactly as the model's is (9022): the same advisory list, plus the two plan / score judgements
    // the replay never applied ([FIRE_ADVISORY_9025]); the same never-list binds (safety, the high, critical data,
    // RugCheck / LP / holder proofs, the kill switch), and sizing and the wallet after it. Outside the window nothing
    // changes: the coin is judged on its own record like any other (8968).
    const val FIRE_TRACE_9025 = "launchFire9025"
    // V5.0.9213 §THE_EDGE_MODEL_DOES_NOT_VETO_AN_ARMED_FIRE — owner, 3 Dec: "the edge model needs to be rewritten ... we should
    //    not be ignoring pump like we do". The edge model's refusal was the largest stopper of armed fires inside their own
    //    window (3 Dec 03:08: launchFires9025 STOPPED:EDGE_MODEL_NEGATIVE_8537=93, STOPPED:EDGE_FORECAST_LOSS_LIVE_9140=16,
    //    ADMITTED=14). On pump.fun coins (edge dataset, first 15-min decision per coin per day) it forecast negative for
    //    1,060 of 1,073 on 2 Dec and 223 of 225 on 3 Dec, and its highest-ranked fifth ended up / down 46 / 420 (1 Dec),
    //    41 / 174 (2 Dec), 4 / 41 (3 Dec): what it ranks is how far the losers fall, not which coins pay (docs/DATA_MAP.md
    //    section 319). It is a learned short-term record like the others on the advisory list, and an armed fire carries its
    //    own graded record (the replay at the bot's delay; the launch-age head's held-out picks). Inside the fire's window
    //    the model's two refusals are advisory. The model's own pick is unchanged ([pickAdvisory9022]); safety, structure,
    //    the high, critical data, the door's proofs, the kill switch and sizing bind as before.
    // V5.0.9609 §THE_CHART_WAIT_DOES_NOT_STOP_AN_ARMED_FIRE — R20 (the launch door, owner 5 Dec) passes a launch on its own
    //    graded record and changes only on his word; 9607's chart wait stopped 104 armed fire decisions in 630 s. The chart
    //    wait is advisory inside a fire's window, as it already was for a launch door pass (LaunchEdge9275).
    private val FIRE_ADVISORY_9025 = listOf("NO_PLAN_WAIT_7739", "CANONICAL_V3_SCORE_FLOOR_7243",
        "EDGE_MODEL_NEGATIVE_8537", "EDGE_FORECAST_LOSS_LIVE_9140",
        // V5.0.9727 — was the whole CHART_NOT_GREEN_9607. A coin whose own trades are falling is not bought by a fire either: the
        // 24 Dec report shows 113 fire decisions admitted past a RED chart, on a rule's record over other launches. The trade
        // that turns the coin green runs it again at once (ChartTurn9727). A coin holding at its high still passes, as before.
        ChartDirection9607.HIGH_REASON_9607)

    /**
     * V5.0.9610 §A_ROLE_PICK_WAITS_FOR_A_GREEN_CHART — 9609 put CHART_NOT_GREEN_9607 on the armed launch fire's advisory list, and
     * a lane's role pick ([roleDecision9221], [rolePassesAtGate9221]) reads that same list, so lane picks walked past the
     * coin's own chart: in 130 s of 5.0.9609 MOONSHOT and EXPRESS were admitted past "stalled at its own high" 109 times.
     * R177 makes the chart wait binding for a lane's own buy; a role pick is a lane's own buy. Only an armed launch fire (R20,
     * owner 5 Dec) keeps the chart wait advisory.
     */
    fun roleAdvisory9610(reason: String?): Boolean =
        fireAdvisory9025(reason) && !reason!!.uppercase().contains(ChartDirection9607.REASON_9607)

    /** Pure: is [reason] a learned short-term refusal an armed fire inside its window is not stopped by? */
    fun fireAdvisory9025(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val r = reason.uppercase()
        return PICK_NEVER_9022.none { r.contains(it) } && (PICK_ADVISORY_9022.any { r.contains(it) } || FIRE_ADVISORY_9025.any { r.contains(it) })
    }

    private val fires9025 = ConcurrentHashMap<String, AtomicLong>()
    private fun noteFire9025(outcome: String, reason: String?) {
        val why = (reason ?: "").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(44)
        fires9025.computeIfAbsent(if (why.isBlank()) outcome else "$outcome:$why") { AtomicLong() }.incrementAndGet()
    }

    /** The decision a LIVE candidate carrying an armed fire's record ([fireNetPct], net of cost; null = no live fire) leaves the admission with. */
    internal fun fireDecision9025(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                                  fireNetPct: Double? = try {
                                      if (c.launchSnapshotCaptured9043) LaunchSniper8748.fireRecord9043(c.launchFire9043, System.currentTimeMillis())
                                      else LaunchSniper8748.fireRecord9025(c.mint, System.currentTimeMillis())
                                  } catch (_: Throwable) { null },
    ): CandidateAdmission8136.Decision8136 {
        // V5.0.9074 — a launch-age fire (9073) is an armed fire graded at the bot's own delay: its held-out record is its rule's
        val fire9074 = fireNetPct ?: c.marketCell8723?.takeIf { it.kind == LaunchAge9073.KIND_9073 }?.meanPct
            ?: (try { if (RunnerHunter9230.earnedFire9727(c.mint)) RunnerHunter9230.fireRecord9230(c.mint) else null } catch (_: Throwable) { null })   // V5.0.9230 — a runner-hunter pick is an armed fire; V5.0.9727 — once its own model has proven itself forward
        if (!c.live || fire9074 == null || !fire9074.isFinite() || fire9074 <= 0.0) return d
        val fireNetPct = fire9074
        if (d.trace.any { it.startsWith(PICK_TRACE_9022) }) return d   // already carried as the model's pick
        return when {
            d.admitted || fireAdvisory9025(d.reason) -> {
                val net = candidateNet9549(c, d)
                if (net == null) {
                    noteFire9025("TOKEN_ECONOMICS_REQUIRED", d.reason)
                    return d
                }
                if (d.admitted) {
                    noteFire9025("ADMITTED", null)
                    return d.copy(trace = d.trace + "$FIRE_TRACE_9025 rec=$fireNetPct")
                }
                noteFire9025("ADMITTED_PAST", d.reason)
                d.copy(terminal = CandidateAdmission8136.Terminal8136.ADMIT, reason = "SPECIFIC_EDGE_PROVEN_8136",
                    specific = true, expectedNetPct = net, trace = d.trace + "$FIRE_TRACE_9025 rec=$fireNetPct advisory=${d.reason}")
            }
            else -> { noteFire9025("STOPPED", d.reason); d }
        }
    }

    /** LiveEdgeGate7877: the gate's learned refusal [reason] does not stop an admitted armed fire; counted either way. */
    fun firePassesAtGate9025(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (admission == null || !admission.admitted || admission.trace.none { it.startsWith(FIRE_TRACE_9025) }) return false
        val pass = fireAdvisory9025(reason)
        noteFire9025(if (pass) "GATE_PASSED" else "GATE_STOPPED", reason)
        return pass
    }

    /*
     * V5.0.9074 §THE_FIRE_WINDOW_HOLDS_AT_THE_FINAL_GATE — the 29 Nov 15:03 report (5.0.9073): fireClock9025 fires=9,
     * admittedInWindow=4, landed=0, ended GATE:NO_PLAN_WAIT_7739=2 and GATE:CANONICAL_V3_SCORE_FLOOR_7243=2 — the two
     * judgements 9025 lists as advisory inside a fire's window. The edge gate asks [firePassesAtGate9025]; the final gate's
     * hard score floor and its trade-plan wait never did, so the fire was admitted on its record and refused by a rule the
     * replay never applied. Both now ask here. A danger stage (DUMPING / RUG_PRONE / PEAK_EXHAUSTION, 9027) still binds.
     */
    private val DANGER_STAGES_9074 = listOf("DUMPING", "RUG_PRONE", "PEAK_EXHAUSTION", "PAST_PEAK")

    /** Pure: may [reason] at the final gate pass an admission whose trace carries an armed fire? */
    internal fun fireWindowAnswers9074(reason: String?, admitted: Boolean, trace: List<String>): Boolean {
        // V5.0.9221: a role pick too. V5.0.9222: and the model's pick — 9022 made its learned refusals advisory "at the admission
        // or the gate", but the final gate's plan wait and score floor asked only for a fire (14:36 on 5.0.9220: modelPicks9022
        // ADMITTED=172 decisions, final gate NO_PLAN_WAIT_7739=265, CANONICAL_V3_SCORE_FLOOR_7243=23; DATA_MAP section 328)
        if (!admitted || reason.isNullOrBlank() ||
            trace.none { it.startsWith(FIRE_TRACE_9025) || it.startsWith(ROLE_TRACE_9221) || it.startsWith(PICK_TRACE_9022) }) return false
        val r = reason.uppercase()
        // V5.0.9611 — only an armed fire passes the chart wait here; a role or model pick waits for a green chart (R177)
        val fire = trace.any { it.startsWith(FIRE_TRACE_9025) }
        return DANGER_STAGES_9074.none { r.contains(it) } && (if (fire) fireAdvisory9025(reason) else roleAdvisory9610(reason))
    }

    /** FinalDecisionGate: the armed fire's window answers [reason] (counted as FINAL_GATE_PASSED). */
    fun fireAnswersAtFinalGate9074(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (admission == null) return false
        val pass = fireWindowAnswers9074(reason, admission.admitted, admission.trace)
        if (pass) noteFire9025("FINAL_GATE_PASSED", reason)
        return pass || LaunchEdge9275.passesAtGate9277(reason, admission)   // V5.0.9277 — a launch that passes the launch edge
    }

    /** Brief: what happened to the armed fires' decisions this session, by outcome and refusal. */
    fun fireLine9025(): String =
        "launchFires9025[{" + fires9025.entries.sortedByDescending { it.value.get() }.take(14)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} rule=a LIVE candidate inside an armed fire's graded window is not stopped by a learned short-term refusal at the admission or the gate; safety, the high, critical data, the door's proofs and sizing bind; counted per decision, not per coin]"

    private fun applyLane8577(c: CandidateAdmission8136.Candidate8136, d0In9221: CandidateAdmission8136.Decision8136,
                              highRefusal8582: String?, nowMs9325: Long): CandidateAdmission8136.Decision8136 {
        if (!enabled8577 || !c.live) return d0In9221
        // A current, durably verified record is not the anonymous historical prior answered by
        // a role/model/fire or a bounded learning probe. Preserve the exact chosen setup and clock.
        val certified = certifiedAdmissionDoor9325(c, d0In9221, nowMs9325)
        if (certified != null) return d0In9221.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE,
            reason = certified, specific = true, laneQualified8577 = CandidateAdmission8136.specialistQualified8539(c),
            trace = d0In9221.trace + "certifiedRecord9325 kept=$certified")
        val d0 = roleDecision9221(c, d0In9221)   // V5.0.9221 — the lane's own role at a stage its own record proves
        val d = fireDecision9025(c, pickDecision9022(c, d0))   // V5.0.9022, V5.0.9025
        val qualified = CandidateAdmission8136.specialistQualified8539(c)
        val costKnown = c.costPct.isFinite() && c.costPct >= 0.0
        if (!d.admitted && bindingAdmission8577(d, costKnown)) return d.copy(laneQualified8577 = qualified)
        // V5.0.8649 — lane authority changes only the WEIGHT of learned refusals;
        // it must not reverse CandidateAdmission's immutable executable economics.
        // The native opinion does not create a missing move forecast or waive the
        // same net-at-size/margin requirement the executor checks at broadcast.
        if (!d.admitted && !NetEdge8030.entryClears8030(
                d.expectedNetPct + d.costPct, d.costPct, d.costMargin8391)) {
            try { PipelineHealthCollector.labelInc("LANE_AUTHORITY_ECONOMICS_STILL_BIND_8649_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return d.copy(laneQualified8577 = qualified)
        }
        if (costKnown && d.expectedNetPct.isFinite() && d.expectedNetPct <= 0.0 &&
            d.reason != CandidateAdmission8136.EARLY_DESK_FIRST_9619) {
            return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = "EXECUTION_NET_NONPOSITIVE_8629",
                specific = true, trace = d.trace + "netAfterCost=${d.expectedNetPct} cost=${c.costPct}", laneQualified8577 = qualified)
        }
        // A paper lane aggregate describes experiments across many setups. It
        // cannot replace this candidate's safety, setup, timing and cost verdict.
        // Keep it in the record so its counterfactual remains measurable.
        val paperLosing = try { MemePaperTrader8544.laneProvenLosing8608(c.lane) } catch (_: Throwable) { false }
        val resolved = withPaperPrior(d, paperLosing)
        // V5.0.9043 — this argument carries ALL entry-state refusals, not only the current-high guard.
        // 9022/9025 already adjudicated their learned priors. Reapplying LIVE_STAGE_LOSES here reversed the
        // model/fire's ADMIT after its counter had recorded success. Preserve the actual high, safety and data guards.
        // V5.0.9806 (R267) — an unread stage is this coin's own missing reading: no advisory, record or pick stands it aside.
        if (highRefusal8582 == LIVE_STAGE_UNREAD_8711 && c.live) {
            try { PipelineHealthCollector.labelInc("${LIVE_STAGE_UNREAD_8711}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = LIVE_STAGE_UNREAD_8711, specific = true,
                trace = d.trace + "entryState=$LIVE_STAGE_UNREAD_8711")
        }
        if (highRefusal8582 != null) {
            val certifiedHigh = PerCoinTruth9256.certified9325(highRefusal8582, c.mint, c.lane, nowMs9325,
                resolved.chosenSetup ?: c.nativeSetup8213 ?: "UNKNOWN", "LIVE")
            if (!certifiedHigh && entryStateAdvisory9043(highRefusal8582, d)) {
                try { PipelineHealthCollector.labelInc("ENTRY_STATE_PRIOR_ANSWERED_9043_${highRefusal8582}_${c.lane.uppercase()}") } catch (_: Throwable) {}
                return resolved.copy(trace = resolved.trace + "entryStateAdvisory9043=$highRefusal8582",
                    laneQualified8577 = qualified)
            }
            // 9286 answered record doors in decide8136 but reapplied the same pooled stage/setup
            // refusal here unless this exact mint already had a profitable exception. A first
            // entry can carry the same current native witness through the composed verdict.
            if (!certifiedHigh && entryRecordAdvisory9302(c, resolved, highRefusal8582, true) &&
                    CandidateAdmission8136.nativeRecordWitness9302(c, nowMs9325, gross = resolved.expectedNetPct + resolved.costPct)) {
                PerCoinTruth9256.notePassed9257(c.mint, highRefusal8582, nowMs9325,
                    lane = c.lane, setup = resolved.chosenSetup ?: c.nativeSetup8213 ?: "UNKNOWN", mode = "LIVE")
                return resolved.copy(trace = resolved.trace + "${NativeRecordPolicy9302.TRACE} stoodAside=$highRefusal8582 setup=${c.nativeSetup8213}",
                    laneQualified8577 = qualified)
            }
            // V5.0.9256 — a live stage / setup / origin-cohort record binds only once graded on the coins it refused
            if (PerCoinTruth9256.asideAt9256(highRefusal8582, c.mint, c.lane, nowMs9325,
                    setup = resolved.chosenSetup ?: c.nativeSetup8213 ?: "UNKNOWN", mode = "LIVE"))
                return resolved.copy(trace = resolved.trace + "${PerCoinTruth9256.TRACE_9256} stoodAside=$highRefusal8582", laneQualified8577 = qualified)
            try { PipelineHealthCollector.labelInc("${highRefusal8582}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = highRefusal8582, specific = true,
                trace = d.trace + "entryState=$highRefusal8582", laneQualified8577 = qualified)
        }
        return if (qualified) resolved.copy(laneQualified8577 = true) else resolved
    }

    /** Preserve a consulted certified record, including one traced by the legacy one-position probe. */
    internal fun certifiedAdmissionDoor9325(c: CandidateAdmission8136.Candidate8136,
                                            d: CandidateAdmission8136.Decision8136, nowMs: Long): String? {
        if (!c.live) return null
        val reasons = if (d.admitted) d.trace.filter { it.startsWith("probe8429=") }.map { it.substringAfter('=') }
            else listOf(d.reason)
        return reasons.firstOrNull { PerCoinTruth9256.certified9325(it, c.mint, c.lane, nowMs,
            d.chosenSetup ?: c.selectedSetup ?: c.nativeSetup8213 ?: "UNKNOWN", "LIVE") }
    }

    internal fun entryRecordAdvisory9302(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                                       reason: String, nativeSupports: Boolean): Boolean =
        c.live && d.admitted && nativeSupports && PerCoinTruth9256.door9256(reason) != null &&
            (d.chosenSetup == null || d.chosenSetup == c.nativeSetup8213)

    /** The composed admission keeps precisely the exemptions already earned by its model/fire, never a new bypass. */
    internal fun entryStateAdvisory9043(reason: String, admission: CandidateAdmission8136.Decision8136): Boolean =
        admission.admitted &&
            ((admission.trace.any { it.startsWith(PICK_TRACE_9022) } && pickAdvisory9022(reason)) ||
                (admission.trace.any { it.startsWith(FIRE_TRACE_9025) } && fireAdvisory9025(reason)) ||
                (admission.trace.any { it.startsWith(ROLE_TRACE_9221) } && roleAdvisory9610(reason)))   // V5.0.9221; V5.0.9611 chart binds

    /** LiveEdgeGate7877.liveRefusal (LIVE): is the gate's refusal [reason] advisory for this lane-qualified candidate? */
    // V5.0.8604 — advisory for every ADMITTED LIVE candidate (the paper-equivalent admission), not only a specialist-qualified
    // one: the paper book buys generic-prior admits too, and the gate's learned doors are the layer it never had.
    fun advisoryAtGate8577(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean =
        enabled8577 && admission?.admitted == true && !reason.isNullOrBlank() &&
            (!binding8577(reason) || PaperMirror8757.passesAtGate8757(reason, admission) || pickPassesAtGate9022(reason, admission) ||
                firePassesAtGate9025(reason, admission) || PerTokenRank9144.passesAtGate9144(reason, admission) ||   // V5.0.8757, V5.0.9022, V5.0.9025, V5.0.9144
                LaunchEdge9275.passesAtGate9277(reason, admission)) ||   // V5.0.9277 — a launch that passes the launch edge
            rolePassesAtGate9221(reason, admission)   // V5.0.9221

    private val advisory8577 = ConcurrentHashMap<String, AtomicLong>()
    private val admittedByLane8577 = ConcurrentHashMap<String, AtomicLong>()
    private val total8577 = AtomicLong(0L)

    fun noteAdvisory8577(reason: String, lane: String) {
        val door = reason.substringBefore(':').take(60)
        advisory8577.computeIfAbsent(door) { AtomicLong() }.incrementAndGet()
        admittedByLane8577.computeIfAbsent(lane.trim().uppercase()) { AtomicLong() }.incrementAndGet()
        total8577.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LANE_AUTHORITY_ADVISORY_8577_$door") } catch (_: Throwable) {}
    }

    fun advisoryCount8577(door: String): Long = advisory8577[door]?.get() ?: 0L

    /** Brief: the doors lane authority overrode this session, most often first, and the lanes it admitted through them. */
    fun statusLine8577(): String {
        val doors = advisory8577.entries.sortedByDescending { it.value.get() }.take(10)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val lanes = admittedByLane8577.entries.sortedByDescending { it.value.get() }
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        return "laneAuthority8577[on=$enabled8577 overrides=${total8577.get()} doors{$doors} lanes{$lanes} rule=V3+lane qualify; safety/structure/minimum/kill veto; a learned door binds once its own record protects (8715)]"
    }
}
