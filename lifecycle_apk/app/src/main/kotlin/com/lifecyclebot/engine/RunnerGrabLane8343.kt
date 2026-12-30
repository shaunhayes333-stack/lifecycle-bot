package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.ChainConfirm8950
import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.LaunchSniper8748
import com.lifecyclebot.engine.truth.EntryEconomics8329
import com.lifecyclebot.engine.truth.NetEdge8030
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8343 §IF_IT_SEES_A_100X_OPPORTUNITY_TAKE_IT — the grab lane: a forming runner is admitted on ITS OWN evidence,
 * not on any lane's mcap / age / score / continuation mandate.
 *
 * 5.0.8341 report, 24 h: 37 runners >= 4x, 4 held (paper), 33 missed. The misses died at NATIVE lane mandates before any
 * admission or the evidence hold's exception door ever saw them: LUCIA +99,169 % NATIVE_CORE_YIELD_CLEAR_SPECIALIST (CORE
 * yielded to specialists who all refused on mcap / liq), JDuval +73,321 % NATIVE_MCAP_TOO_LOW, XMR +16,779 %
 * NATIVE_LANE_LIQ_BELOW_FLOOR, DARK +14,114 % / James +2,305 % NATIVE_LANE_LIQ_UNHYDRATED_DEFER (never re-evaluated after
 * the curve hydrated), Moneko +13,604 % NATIVE_THRESHOLD_FAIL_SCORE, SSP +402 % NATIVE_NO_CONTINUATION. RunTape8293
 * detected 14 / handed 13, "runners >= +400 %: caught = 0". Grab admissions existed (heldAdmits7970 = 107) only for coins
 * that had already passed a lane's mandate.
 *
 * THE LANE. Attribution tag [LANE_8343] ("RUNNER_GRAB"); the position is hosted by the detecting runner lane (MOONSHOT /
 * SHITCOIN / EXPRESS — [GRAB_LANES_8343]), because the exits already treat those lanes as runner lanes
 * (TradeExitContract8077.runnerFromEntryLane8104, the 8331 ladder) and the hold is latched through
 * RunnerGrab7967.holdAsRunner7972 (RunnerLive8153 basis -> the 7967 ladder, the soft-exit deferral, structure exits).
 *
 * THE LEGS ([refusal8343], pure) — each missing one refuses by name, all present admit:
 *   - no open position in the mint; at most [MAX_OPEN_8343] grabs open at once;
 *   - hard safety: a FULL TokenSafetyChecker verdict (checked, not HARD_BLOCK, mint AND freeze authority proven disabled,
 *     not stale) — never a cached-unknown ([safetyLeg8343]); Mayhem's live refusal binds;
 *   - venue exit-safe: an active pump.fun curve under the 8320 rule (LaneAgeLiquidityTruth8140.activeCurveExitSafe8319,
 *     >= 0.5 real SOL inside the curve TTL) or a pool whose hydrated depth (LiquidityTruth8037.hydrate8037) meets the
 *     $500 live exit floor; a curve the bot knows but cannot read as active is NOT a pool;
 *   - the forming-run evidence itself: RunnerGrab7967.grab7967 (proven cell + firming / standing) or
 *     RunnerGrab7967.formingNative8260 (an observed firming structure or a fresh RunTape8293 detection on an unlearned book);
 *   - economics at the GRAB SIZE (the route minimum): NetEdge8030.entryClears8030 at the ticket's margin on
 *     NetEdge8030.preTradeCostPct8329 at that size and the hydrated depth;
 *   - the 8329 chase cap for the launch-breakout tactic (EntryEconomics8329.CAP_LAUNCH_PCT_8329) against the decision
 *     price when one is recorded (the executor's pre-broadcast re-quote still binds at fill);
 *   - LIVE only: EvidenceHold8336.refusal8336(ts, lane, paper = false) must pass — it consults exceptional8336 (the
 *     owner's 8337 exception door, called, never re-implemented). PAPER trades paper: that is how the hold builds evidence.
 * V5.0.8521: the host's cap, age, liquidity, lifecycle and required-data refusal
 * remains binding. A runner may adapt the host's soft score/continuation read;
 * it cannot make an out-of-mandate token eligible for that host.
 *
 * WHERE IT ACTS. SpecialistBrainBridge7542.evaluate hands the native opinions to [reviewNative8343]: the first grab lane
 * whose refusal is a MANDATE (never safety / rug / dev / bundle / freeze / zero-liquidity — [mandateRefusal8343]) is
 * re-asked here and, admitted, turns eligible with reason `RUNNER_GRAB_8343:<evidence>` and setup RUNNER_FORMING_8260
 * (CandidateAdmission8136 reads it as the forming runner). The lane's own buy door (BotService.laneDoor8105) honours the
 * same admit for [ADMIT_TTL_MS_8343] ([admitted8343]) so the trader AI's re-run of the mandate does not stop it; the
 * route-minimum promotion takes the 8329 reason EARLY_RUNNER; FDG's generic score floor stands aside as it does for a
 * retired veto. Everything else on the path — CandidateAdmission, FDG, sizing, PreTradeHardGate, the executor's chase
 * check, every hard-safety wall — still decides.
 *
 * Counted: RUNNER_GRAB_ADMIT_8343 / RUNNER_GRAB_REFUSED_8343_<why>; the report line [statusLine8343].
 */
object RunnerGrabLane8343 {
    const val LANE_8343 = "RUNNER_GRAB"
    val GRAB_LANES_8343: List<String> = listOf("MOONSHOT", "SHITCOIN", "EXPRESS")
    // V5.0.9253 — owner, 4 Dec 18:23: "we need more slots. open it up". 12 (was 3): the hunter makes about 213 picks a day
    //    (walk-forward +15.3 % +/- 2.8 a pick) and three open grabs turned the rest away; the wallet's funded size, the live
    //    reserve and the global live cap still bound how many are open at once.
    const val MAX_OPEN_8343 = 12
    const val ADMIT_TTL_MS_8343 = 90_000L
    const val OPEN_WINDOW_MS_8343 = 6L * 3_600_000L
    const val SAFETY_MAX_AGE_MS_8343 = 10L * 60_000L
    private const val VERDICT_CACHE_MS_8343 = 5_000L
    const val ADMIT_LABEL_8343 = "RUNNER_GRAB_ADMIT_8343"
    const val REFUSED_PREFIX_8343 = "RUNNER_GRAB_REFUSED_8343_"
    const val REASON_PREFIX_8343 = "RUNNER_GRAB_8343:"
    const val SETUP_8343 = "RUNNER_FORMING_8260"
    const val VENUE_CURVE_8343 = "ACTIVE_CURVE_REAL_SOL_8319"
    const val VENUE_POOL_8343 = "POOL_EXIT_FLOOR_500"
    const val EVIDENCE_GRAB_8343 = "GRAB_7967"
    const val EVIDENCE_FORMING_8343 = "FORMING_8260"
    /** V5.0.9240 — the forming-run evidence of a live runner-hunter pick. */
    const val EVIDENCE_HUNTER_9240 = "HUNTER_9230"
    const val CORE_OWN_BAR_8343 = "CORE_OWN_ENSEMBLE_BELOW_BAR_8343"

    /** A refusal that is a token-wide wall, never a mandate the grab lane may look past. */
    private val BINDING_WORDS_8343 = listOf(
        "RUG", "SAFETY", "HONEYPOT", "BLOCK", "DEV", "BUNDLE", "SCAM", "FREEZE", "FROZEN", "MINT_AUTH", "BLACKLIST",
        "ERROR", "TOXIC", "QUARANTIN", "ZERO_LIQ", "NO_LIQ", "LIQ_ZERO", "IDENTITY", "SELLAB", "TOKEN_2022", "TOKEN2022",
        "MAYHEM", "CANNOT_SELL",
    )

    data class Legs8343(
        val positionOpen: Boolean,
        val safety: String?,
        val mayhem: Boolean,
        val venue: String?,
        val evidence: String?,
        val expectedGrossPct: Double,
        val costPct: Double,
        val movePct: Double,
        val openGrabs: Int,
        val liveHoldRefusal: String?,
        val costMargin8391: Double = NetEdge8030.EDGE_MULT,
    )

    data class Verdict8343(val admitted: Boolean, val why: String, val evidence: String, val venue: String, val atMs: Long,
                           val candidateVersion8397: Long = 0L, val paper8397: Boolean = true, val hunterPickAt: Long? = null,
                           val pickKey9499: String? = null)

    private class Admit8343(val atMs: Long, val lane: String, val paper: Boolean, val evidence: String)

    private val admits = ConcurrentHashMap<String, Admit8343>()               // mint -> the admit
    private val verdicts = ConcurrentHashMap<String, Verdict8343>()           // mint|lane -> last verdict (5 s)
    private val detectedSeen = ConcurrentHashMap<String, Long>()              // mint -> first forming read
    private val refusedBy = ConcurrentHashMap<String, AtomicLong>()
    private val closes = java.util.ArrayDeque<Triple<String, Double, Double>>() // (mode, returnPct, pnlSol)
    private val detected = AtomicLong(0)
    private val admitted = AtomicLong(0)
    private val paperAdmits = AtomicLong(0)
    private val liveAdmits = AtomicLong(0)
    private val notForming = AtomicLong(0)
    private val coreYieldFallback = AtomicLong(0)

    // ── pure ──

    /** A soft native judgement the runner may re-ask, within the host's own constraints. */
    fun mandateRefusal8343(reason: String?): Boolean {
        val r = reason?.trim()?.uppercase()?.replace(' ', '_').orEmpty()
        return NativeLaneConstraints8521.mayAdapt8521(r) && BINDING_WORDS_8343.none { r.contains(it) }
    }

    // ── V5.0.9249 §THE_MONEY_IS_UNDER_THE_LANES_FLOORS ──────────────────────────────────────────────────────────────────
    // Owner, 4 Dec 18:01: "stop blaming entries ... engineer the full stack to exploit exactly what the data tells us".
    // Every first close of a pump.fun launch over a market-cap level, 57,077 launches on the bot's own tape (22 Nov - 4 Dec),
    // bought at the next print, stop -15 %, trail 15 % off the high from +25 %, 3 % round trip, no selection at all:
    //   35 SOL cap  1,362 a day  +9.0 %    60 SOL  875 a day  +11.1 %   100 SOL  512 a day  +8.0 %    300 SOL  131 a day  +7.7 %
    //   45 SOL cap  1,120 a day  +10.0 %   80 SOL  666 a day  +11.3 %   200 SOL  235 a day  +6.7 %    600+ SOL          -0.6 .. -2.4 %
    // positive on 12 of 12 days at 45 / 60 / 80 SOL filled 10, 20 and 30 s late (+6.9 .. +11.3 %), half of them reach +25 %,
    // a quarter +100 %, one in twenty +400 %. That zone is a market cap of about $2,400-$5,400, under every lane's
    // NATIVE_MCAP_TOO_LOW / NATIVE_LANE_LIQ_BELOW_FLOOR, and 8521 kept those floors binding on the grab lane: the
    // runner hunter's picks there (walk-forward n683 +15.5 % +/- 4.1) were turned away by the host lane's floor
    // (firstGate NATIVE_MCAP_TOO_LOW / LIQ_BELOW_FLOOR on the 4 Dec reports). For a LIVE runner-hunter pick the host's
    // cap, age and liquidity floors are mandates the grab lane may look past; safety, rug, dev, bundle, freeze, zero
    // liquidity, missing data and every grab leg (full safety verdict, exit-safe venue, economics, chase) bind as before.

    /** Pure: a host refusal of the cap / age / liquidity kind that names no token-wide wall. */
    fun pickAdapts9249(reason: String?): Boolean {
        val r = reason?.trim()?.uppercase()?.replace(' ', '_').orEmpty()
        val k = NativeLaneConstraints8521.kind8521(r)
        return (k == NativeLaneConstraints8521.Kind.CAP || k == NativeLaneConstraints8521.Kind.AGE || k == NativeLaneConstraints8521.Kind.LIQUIDITY) &&
            BINDING_WORDS_8343.none { r.contains(it) }
    }

    /** A mandate the grab lane may look past for [mint] now: the 8343 rule, or a floor ([pickAdapts9249]) on a live runner-hunter pick. */
    fun pickMandate9249(reason: String?, mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        mandateRefusal8343(reason) || (pickAdapts9249(reason) &&
            (try { com.lifecyclebot.engine.truth.RunnerHunter9230.earnedFire9727(mint, nowMs) } catch (_: Throwable) { false }).also { if (it) floorsPassed9249.incrementAndGet() })
    private val floorsPassed9249 = AtomicLong(0)
    fun floorsLine9249(): String = "pickFloors9249[hostFloorsLookedPast=${floorsPassed9249.get()} rule=a live runner-hunter pick is not stopped by its host lane's cap / age / liquidity floor]"

    /**
     * Pure: the hard-safety leg. A full verdict is one the checker wrote ([checkedAtMs] > 0) that is not HARD_BLOCK, proves
     * BOTH authorities disabled, and is not stale. A cached-unknown (never checked, authority null) refuses by name.
     */
    /** Pure (V5.0.9458): an authority flag, read when read; unread on a pump.fun program-made coin it is revoked by construction. */
    fun byConstruction9458(read: Boolean?, pumpBuilt: Boolean): Boolean? = read ?: if (pumpBuilt) true else null

    fun safetyLeg8343(checkedAtMs: Long, tier: SafetyTier, mintDisabled: Boolean?, freezeDisabled: Boolean?, nowMs: Long): String? = when {
        checkedAtMs <= 0L -> "SAFETY_UNCHECKED"
        tier == SafetyTier.HARD_BLOCK -> "SAFETY_HARD_BLOCK"
        mintDisabled != true || freezeDisabled != true -> "SAFETY_AUTHORITY_UNPROVEN"
        nowMs - checkedAtMs !in 0L..SAFETY_MAX_AGE_MS_8343 -> "SAFETY_STALE"
        else -> null
    }

    /** Pure: the 8329 chase leg for the launch-breakout tactic — null passes, else the consumed-edge why. */
    fun chaseLeg8343(movePct: Double, expectedGrossPct: Double, costPct: Double, margin: Double = NetEdge8030.EDGE_MULT): String? =
        EntryEconomics8329.consumed8329(movePct, EntryEconomics8329.CAP_LAUNCH_PCT_8329, expectedGrossPct, costPct, margin)

    /** Pure: why the legs refuse, else null (admit). Nothing here reads a mandate. */
    fun refusal8343(l: Legs8343): String? {
        if (l.positionOpen) return "POSITION_OPEN"
        if (l.safety != null) return l.safety
        if (l.mayhem) return "MAYHEM"
        if (l.venue.isNullOrBlank()) return "VENUE_NOT_EXIT_SAFE"
        if (l.evidence.isNullOrBlank()) return "NO_FORMING_RUN"
        if (!l.expectedGrossPct.isFinite()) return "MOVE_UNVERIFIED"
        if (!NetEdge8030.entryClears8030(l.expectedGrossPct, l.costPct, l.costMargin8391)) {
            if (!l.costPct.isFinite() || l.costPct < 0.0 || !l.costMargin8391.isFinite() || l.costMargin8391 < 1.0)
                return "ECONOMICS_UNVERIFIED"
            return "ECONOMICS_${l.costMargin8391.toString().replace('.', '_')}X_COST"
        }
        val chase = chaseLeg8343(l.movePct, l.expectedGrossPct, l.costPct, l.costMargin8391)
        if (chase != null) return "CHASE_$chase"
        if (l.openGrabs >= MAX_OPEN_8343) return "OPEN_BOUND_$MAX_OPEN_8343"
        if (l.liveHoldRefusal != null) return "LIVE_${l.liveHoldRefusal}"
        return null
    }

    /**
     * Pure: CORE's yield falls back to CORE when NO specialist took the coin ([eligibleSpecialists] == 0) and every
     * specialist refusal was a mandate (never safety): a clear owner that does not exist is not a clear.
     */
    fun coreYieldFalls8343(eligibleSpecialists: Int, specialistRefusals: List<String>): Boolean =
        eligibleSpecialists == 0 && specialistRefusals.isNotEmpty() && specialistRefusals.all { reason ->
            // Another desk's cap/age/liquidity floor does not become CORE's
            // mandate. CORE must still produce and pass its own native read.
            val r = reason.trim().uppercase().replace(' ', '_')
            r.isNotBlank() && BINDING_WORDS_8343.none { r.contains(it) }
        }

    /** Pure: the native reason a grab lane carries once admitted. */
    fun grabReason8343(evidence: String, venue: String): String = "$REASON_PREFIX_8343$evidence venue=$venue"

    /** Pure (V5.0.8345): the grab lane's legs as the evidence hold's exception reads them (null when the forming-run leg is missing). */
    fun grabLegs8345(evidence: String?, venue: String?, margin: Double = NetEdge8030.EDGE_MULT): String? =
        if (evidence.isNullOrBlank()) null else "$evidence venue=${venue?.ifBlank { null } ?: "-"} safety=FULL economics=${margin}x chase=CAP_LAUNCH"

    // ── runtime legs ──

    private fun canon(lane: String?): String = try { com.lifecyclebot.engine.truth.LiveRiskPolicy7807.canonicalLane(lane) } catch (_: Throwable) { lane.orEmpty().trim().uppercase() }

    private fun evidenceLeg(ts: TokenState, nowMs: Long): String? {
        // V5.0.9240 — a live runner-hunter pick is forming-run evidence: its trees were graded walk-forward on every launch
        //    whatever a lane's mandate said (picks n683 +15.5 % +/- 4.1 filled 20 s after); 01:35 report firstGate
        //    NATIVE_THRESHOLD_FAIL_SCORE stopped one of its two judged picks at a lane mandate
        if (try { com.lifecyclebot.engine.truth.RunnerHunter9230.earnedFire9727(ts.mint, nowMs) } catch (_: Throwable) { false }) return EVIDENCE_HUNTER_9240
        if (try { RunnerGrab7967.grab7967(ts.mint, nowMs) } catch (_: Throwable) { false }) return EVIDENCE_GRAB_8343
        return if ((try { RunnerGrab7967.formingNative8260(ts, nowMs) } catch (_: Throwable) { null }) != null) EVIDENCE_FORMING_8343 else null
    }

    private val pickVenueByWitness9462 = AtomicLong(0L)
    internal fun pickVenueLine9462(): String = "pickVenue9462[byWitness=${pickVenueByWitness9462.get()} rule=a live SOL pick's venue is the curve its own bar printed on (real SOL from the cap), or pump.fun's canonical pool past the completion cap]"
    /** Pure (V5.0.9462): the venue a live pick's own cap witnesses; null when there is no pick or the curve holds under the exit bar. */
    internal fun pickVenue9462(capSol: Double?): String? {
        if (capSol == null || !capSol.isFinite() || capSol <= 0.0) return null
        if (capSol >= CURVE_COMPLETE_CAP_SOL_9462) return VENUE_POOL_8343
        val real = com.lifecyclebot.engine.truth.LiquidityTruth8037.curveRealSolFromCap8048(capSol)
        return if (real >= com.lifecyclebot.engine.truth.LearntBars9515.curveBarNow9515()) VENUE_CURVE_8343 else null   // V5.0.9515 — the bar follows the stake
    }
    internal const val CURVE_COMPLETE_CAP_SOL_9462 = 411.0

    private fun venueLeg(ts: TokenState, nowMs: Long): String? {
        val mint = ts.mint
        val activeCurve = (try { com.lifecyclebot.engine.truth.CurveReserves7951.realSolIfActive8046(mint, nowMs) } catch (_: Throwable) { null }) != null
        if (activeCurve) {
            val safe = try { LaneAgeLiquidityTruth8140.activeCurveExitSafe8319(mint, nowMs) } catch (_: Throwable) { false }
            return if (safe) VENUE_CURVE_8343 else null
        }
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        // V5.0.9462 §A_PICK_WITNESSES_ITS_OWN_VENUE — the 00:46 report (5.0.9460): PICK:VENUE_NOT_EXIT_SAFE 30, the largest refusal
        // of the runner hunter's picks. A pick is made on a bar of the coin's own pump.fun prints that closed seconds ago, so the
        // hunter has witnessed the venue trading at a known cap; this leg read only the curve-reserve store and the pool's
        // hydrated liquidity, and returned null when neither had been written yet. The curve's real SOL follows from the cap
        // by the curve's own arithmetic (LiquidityTruth8037.curveRealSolFromCap8048); past the curve's completion cap the coin
        // trades in pump.fun's own canonical pool, which opens with ~85 SOL a side.
        if (!graduated) pickVenue9462(try { com.lifecyclebot.engine.truth.RunnerHunter9230.activePickCapSol9462(mint, nowMs) } catch (_: Throwable) { null })?.let {
            pickVenueByWitness9462.incrementAndGet(); return it }
        val known = try { com.lifecyclebot.engine.truth.CurveReserves7951.known7951(mint) } catch (_: Throwable) { false }
        if (!graduated && known) return null
        val liq = try { com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { 0.0 }
        return if (liq.isFinite() && liq >= LaneAgeLiquidityScope8140.EXIT_SAFE_HARD_FLOOR_USD_8140) VENUE_POOL_8343 else null
    }

    /** The grab size: the route minimum of the live wallet (never a paper balance), else the default ticket. */
    fun grabSizeSol8343(): Double = try {
        val tradeable = (BotService.status.walletSol - com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL).coerceAtLeast(0.0)
        val solUsd = WalletManager.lastKnownSolPrice
        val min = com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(tradeable, solUsd).routableMinSol
        if (min.isFinite() && min > 0.0) min else NetEdge8030.DEFAULT_TICKET_SOL
    } catch (_: Throwable) { NetEdge8030.DEFAULT_TICKET_SOL }

    private fun movePct(ts: TokenState, nowMs: Long): Double {
        val d = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.decisionPx8094(ts.mint) } catch (_: Throwable) { null } ?: return Double.NaN
        if (nowMs - d.second !in 0L..(10L * 60_000L)) return Double.NaN
        return EntryEconomics8329.quoteMovePct8329(d.first, ts.lastPrice, 0.0) ?: Double.NaN
    }

    /** Grabs admitted inside the hold window whose mint holds an open position now. */
    fun openGrabs8343(nowMs: Long = System.currentTimeMillis(), paper: Boolean = RuntimeModeAuthority.isPaper()): Int {
        var n = 0
        for ((mint, a) in admits) {
            if (a.paper != paper || nowMs - a.atMs !in 0L..OPEN_WINDOW_MS_8343) continue
            val ts = try { BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: continue
            if (ts.position.isOpen && ts.position.isPaperPosition == paper && ts.position.entryTime >= a.atMs - 5L * 60_000L) n++
        }
        return n
    }

    private fun count(why: String) {
        refusedBy.computeIfAbsent(why) { AtomicLong(0) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("$REFUSED_PREFIX_8343$why") } catch (_: Throwable) {}
    }

    /**
     * The grab lane's verdict on [ts] for host [lane] now. Idempotent inside [ADMIT_TTL_MS_8343] for an admit, cached
     * [VERDICT_CACHE_MS_8343] otherwise. The evidence hold is consulted only once every other leg has passed, so its
     * qualification is cached without spending an exception slot. The executor reserves/submits the exact attempt.
     */
    fun admit8343(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): Verdict8343 {
        val mint = ts.mint
        val l = canon(lane)
        if (mint.isBlank()) return Verdict8343(false, "NO_MINT", "", "", nowMs)
        val version8397 = try { LaneExecutionCoordinator.candidateVersionFor(mint) } catch (_: Throwable) { 0L }
        val paper8397 = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }
        val key = "$mint|$l"
        val pickAt = RunnerHunter9230.activePickAt(mint, nowMs)
        val pickKey = RunnerHunter9230.activePickKey9311(mint, nowMs)
        verdicts[key]?.let { v ->
            val ttl = if (v.admitted) ADMIT_TTL_MS_8343 else VERDICT_CACHE_MS_8343
            if (nowMs - v.atMs in 0L..ttl && v.candidateVersion8397 == version8397 && v.paper8397 == paper8397 && v.hunterPickAt == pickAt &&
                v.pickKey9499 == pickKey && !venueChanged9499(ts, v, nowMs)) return v
        }
        if (verdicts.size > 2_000) verdicts.entries.removeIf { nowMs - it.value.atMs > ADMIT_TTL_MS_8343 }
        val v = decide(ts, l, nowMs, version8397, live = !paper8397).copy(candidateVersion8397 = version8397, paper8397 = paper8397, hunterPickAt = pickAt, pickKey9499 = pickKey)
        if (pickKey != null && v.evidence == EVIDENCE_HUNTER_9240) {
            DecisionEpisode8535.grab9499(pickKey, l, version8397, v.why, nowMs)
            if (!paper8397 && !v.admitted && v.why == "VENUE_NOT_EXIT_SAFE" && claimDepth9224(pickKey)) {
                try { ChainConfirm8950.confirm8950(ts, listOf("LIQUIDITY"), "DECISION", nowMs) }
                catch (_: Exception) { PipelineHealthCollector.labelInc("RUNNER_DEPTH_UNAVAILABLE_9499") }
            }
        }
        verdicts[key] = v
        return v
    }

    // A depth answer can land before the native snapshot or grab verdict expires. Recompute
    // the entire verdict on a changed venue. Evidence never authorises a buy on its own.
    internal fun changed9499(v: Verdict8343, currentVenue: String?): Boolean =
        v.evidence == EVIDENCE_HUNTER_9240 && v.pickKey9499 != null &&
            (v.admitted || v.why == "VENUE_NOT_EXIT_SAFE") && v.venue != currentVenue.orEmpty()

    private fun venueChanged9499(ts: TokenState, v: Verdict8343, nowMs: Long): Boolean =
        v.pickKey9499 != null && (v.admitted || v.why == "VENUE_NOT_EXIT_SAFE") &&
            changed9499(v, venueLeg(ts, nowMs))

    internal fun refreshNative9499(ts: TokenState, key: String, nowMs: Long): Boolean =
        GRAB_LANES_8343.any { host ->
            val v = verdicts["${ts.mint}|$host"]
            v != null && v.pickKey9499 == key && nowMs - v.atMs in 0L..ADMIT_TTL_MS_8343 &&
                venueChanged9499(ts, v, nowMs)
        }

    private fun decide(ts: TokenState, l: String, nowMs: Long, version8397: Long, live: Boolean): Verdict8343 {
        val mint = ts.mint
        if (ts.position.isOpen) return Verdict8343(false, "POSITION_OPEN", "", "", nowMs)
        val evidence = evidenceLeg(ts, nowMs)
        if (evidence == null) { notForming.incrementAndGet(); return Verdict8343(false, "NO_FORMING_RUN", "", "", nowMs) }
        if (detectedSeen.putIfAbsent(mint, nowMs) == null) {
            detected.incrementAndGet()
            if (detectedSeen.size > 4_000) detectedSeen.entries.removeIf { nowMs - it.value > 24L * 3_600_000L }
        }
        val s = ts.safety
        // V5.0.9458 — a coin the pump.fun program made has no mint or freeze authority by construction (the program sets both to
        // none at create); an unread cached flag is "not read yet", not a risk. The buy door still proves both on chain before
        // a lamport is spent (FreezeAuthorityHardBlock7238, R07). A read that says an authority is active still refuses.
        val pumpBuilt9458 = try { com.lifecyclebot.engine.truth.PumpFunCoin9032.programKnows9032(mint) } catch (_: Throwable) { false }
        val safety = safetyLeg8343(s.checkedAt, s.tier, byConstruction9458(s.mintAuthorityDisabled, pumpBuilt9458),
            byConstruction9458(s.freezeAuthorityDisabled, pumpBuilt9458), nowMs)
        val mayhem = (try { MayhemMode7943.liveRefusal(ts, nowMs) } catch (_: Throwable) { null }) != null
        val venue = venueLeg(ts, nowMs)
        val size = grabSizeSol8343()
        val liq = try { com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }
        val cost = try { NetEdge8030.preTradeCostPct8329(l, size, liq, mint, ts.lastMcap) } catch (_: Throwable) { Double.NaN }
        // A hunter pick supplies formation evidence, not an executable price forecast.
        // Its walk-forward return stays in research; both paths price this mint at this ticket's cost.
        val gross = try { NetEdge8030.expectedGrossFor8153(ts, l, SETUP_8343, cost) } catch (_: Throwable) { Double.NaN }
        val legs = Legs8343(false, safety, mayhem, venue, evidence, gross, cost, movePct(ts, nowMs), openGrabs8343(nowMs, !live), null, NetEdge8030.margin8391(l, size, cost))
        var why = refusal8343(legs)
        if (why == "MOVE_UNVERIFIED") {
            try { com.lifecyclebot.engine.cortex.LanePlaybook7907.requestEvidence8153(ts, listOf("shape:HISTORY_SPARSE", "chg:UNOBSERVED")) } catch (_: Throwable) {}
        }
        if (why == null && live) {
            // V5.0.8345 — every grab leg passed: the hold is asked WITH the grab lane's own forming-run evidence, which satisfies
            // the exception door's legs (a)+(c) (EvidenceHold8336.exceptionalViaGrab8345; venue, lane-open and the rate bounds
            // still bind inside the hold). superseded: refusal8336(ts, l, false, nowMs) — the door only knew a proven grab cell.
            val hold = try { com.lifecyclebot.engine.truth.EvidenceHold8336.refusal8336(ts, l, false, nowMs,
                grabLegs8345 = grabLegs8345(evidence, venue, legs.costMargin8391), candidateVersion8397 = version8397) } catch (_: Throwable) { "EVIDENCE_HOLD_ERROR" }
            why = refusal8343(legs.copy(liveHoldRefusal = hold))
            // V5.0.8345 — refused by the hold alone: the evidence shadow trades it on the HOST lane so the hold can unlock on it.
            if (hold != null && hold.startsWith("EVIDENCE_HOLD_8336_")) {
                try { com.lifecyclebot.engine.truth.EvidenceShadow8344.open8344(ts, l, nowMs, com.lifecyclebot.engine.truth.EvidenceShadow8344.SOURCE_GRAB_8345) } catch (_: Throwable) {}
            }
        }
        if (why != null) {
            count(if (evidence == EVIDENCE_HUNTER_9240) "PICK:$why" else why)   // V5.0.9341 — a pick's refusals are counted apart
            try {
                ForensicLogger.lifecycle("RUNNER_GRAB_REFUSED_8343", "mint=${mint.take(10)} sym=${ts.symbol} lane=$l why=$why evidence=$evidence venue=${venue ?: "-"} " +
                    "gross=${"%.1f".format(gross)}% cost=${"%.1f".format(cost)}% size=${"%.4f".format(size)} open=${legs.openGrabs} action=refuse_by_name")
            } catch (_: Throwable) {}
            return Verdict8343(false, why, evidence, venue ?: "", nowMs)
        }
        val paper = !live
        admits[mint] = Admit8343(nowMs, l, paper, evidence)
        if (admits.size > 500) admits.entries.removeIf { nowMs - it.value.atMs > OPEN_WINDOW_MS_8343 }
        admitted.incrementAndGet()
        if (paper) paperAdmits.incrementAndGet() else liveAdmits.incrementAndGet()
        try { RunnerGrab7967.holdAsRunner7972(ts, nowMs) } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc(ADMIT_LABEL_8343)
            PipelineHealthCollector.labelInc("${ADMIT_LABEL_8343}_$l")
            SpecialistOwnership7951.notePreIntent7951(l, "RUNNER_GRAB_ADMIT_8343")
            ForensicLogger.lifecycle(ADMIT_LABEL_8343, "mint=${mint.take(10)} sym=${ts.symbol} lane=$LANE_8343@$l mode=${if (paper) "paper" else "live"} evidence=$evidence venue=${venue!!} " +
                "gross=${"%.1f".format(gross)}% cost=${"%.1f".format(cost)}% size=${"%.4f".format(size)} mcap=${ts.lastMcap.toInt()} liq=${liq.toInt()} action=admit_on_own_evidence_downstream_gates_still_bind")
        } catch (_: Throwable) {}
        return Verdict8343(true, "ADMIT", evidence, venue!!, nowMs)
    }

    /** BotService.laneDoor8105 / EntryEconomics8329: was [mint] admitted by the grab lane for host [lane] inside the TTL? */
    fun admitted8343(mint: String, lane: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val a = admits[mint] ?: return false
        if (a.lane != canon(lane) || a.paper != RuntimeModeAuthority.isPaper()) return false
        val verdict = verdicts["$mint|${a.lane}"] ?: return false
        return verdict.atMs == a.atMs && verdict.admitted &&
            verdict.paper8397 == a.paper &&
            (verdict.evidence != EVIDENCE_HUNTER_9240 || (verdict.hunterPickAt != null && verdict.hunterPickAt == RunnerHunter9230.activePickAt(mint, nowMs) &&
                verdict.pickKey9499 != null && verdict.pickKey9499 == RunnerHunter9230.activePickKey9311(mint, nowMs))) &&
            nowMs - verdict.atMs in 0L..ADMIT_TTL_MS_8343 &&
            verdict.candidateVersion8397 > 0L && verdict.candidateVersion8397 == LaneExecutionCoordinator.candidateVersionFor(mint)
    }

    private val depthFires9224 = LinkedHashMap<String, Unit>()

    @Synchronized internal fun claimDepth9224(fireId: String): Boolean {
        if (fireId.isBlank() || depthFires9224.put(fireId, Unit) != null) return false
        if (depthFires9224.size > 512) depthFires9224.remove(depthFires9224.keys.first())
        return true
    }

    internal fun lowDepth9224(reason: String): Boolean = reason.contains("LANE_LIQ_BELOW_FLOOR", ignoreCase = true)

    /** Verify a low native observation once within this launch opportunity. The market answer re-runs the full cycle. */
    private fun verifyLaunchDepth9224(ts: TokenState, opinions: Collection<SpecialistBrainBridge7542.Opinion>, nowMs: Long) {
        if (!RuntimeModeAuthority.isLive() || opinions.none { it.authoritative && !it.eligible && lowDepth9224(it.reason) }) return
        val rule = LaunchSniper8748.capturedFire9043(ts.mint, nowMs)?.takeIf { LaunchSniper8748.liveFire8959(it, nowMs) }
        val ageFire = if (rule == null && LaunchAge9073.firing9219(ts.mint, nowMs)) LaunchAge9073.activeFireId9073(ts.mint, nowMs) else null
        val id = rule?.opportunityId9043 ?: ageFire ?: RunnerHunter9230.activePickKey9311(ts.mint, nowMs)
        if (id == null || !claimDepth9224(id)) return
        ChainConfirm8950.confirm8950(ts, listOf("LIQUIDITY"), "DECISION", nowMs)
        PipelineHealthCollector.labelInc("ARMED_LOW_DEPTH_REQUEST_9224")
        ForensicLogger.lifecycle("ARMED_LOW_DEPTH_REQUEST_9224", "mint=${ts.mint} fire=$id tickUsd=${ts.lastLiquidityUsd}")
    }

    /**
     * SpecialistBrainBridge7542.evaluate, after the native opinions are formed: (1) every UNHYDRATED_DEFER refusal is
     * remembered for the hydration re-evaluation (HydrationReeval8343); (2) the first grab lane refused on a MANDATE is
     * re-asked on the grab's own legs and, admitted, turns eligible; (3) a hydration-queued mint counts its evaluation.
     */
    fun reviewNative8343(ts: TokenState, out: MutableMap<String, SpecialistBrainBridge7542.Opinion>, nowMs: Long) {
        verifyLaunchDepth9224(ts, out.values, nowMs)
        var version: Long? = null
        var running9941: Boolean? = null
        for ((lane, o) in out) {
            if (!o.eligible && o.authoritative && ContinuationRead8348.dataDefer8348(o.reason)) {   // V5.0.8348 — the momentum deferral too
                val v: Long = version ?: (try { LaneExecutionCoordinator.candidateVersionFor(ts.mint) } catch (_: Throwable) { -1L }).also { version = it }
                HydrationReeval8343.noteDeferred8343(ts.mint, lane, o.reason, v, nowMs)
            } else if (!o.eligible && o.authoritative && HydrationReeval8343.scoreRefusal9941(o.reason)) {
                // V5.0.9941 (R937) — refused on its read: asked again when the coin's own wave starts
                val v: Long = version ?: (try { LaneExecutionCoordinator.candidateVersionFor(ts.mint) } catch (_: Throwable) { -1L }).also { version = it }
                val running = running9941 ?: (try { com.lifecyclebot.engine.truth.ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }).also { running9941 = it }
                HydrationReeval8343.noteQuiet9941(ts.mint, lane, o.reason, v, running, nowMs)
            }
        }
        val host = GRAB_LANES_8343.firstOrNull { l -> out[l]?.let { !it.eligible && it.authoritative && pickMandate9249(it.reason, ts.mint, nowMs) } == true }
        if (host != null) {
            val o = out[host]!!
            val v = admit8343(ts, host, nowMs)
            if (v.admitted) out[host] = o.copy(eligible = true, reason = grabReason8343(v.evidence, v.venue), setup = SETUP_8343, gradeable = true)
        }
        HydrationReeval8343.onEvaluated8343(ts.mint, out, nowMs)
    }

    /**
     * V5.0.9919 (R608) §CORE_WAITS_WHILE_ITS_VOTERS_WAIT — 5.0.9902: CORE refused Ck1sZx (Supertrump, +6,380 %) with
     * CORE_OWN_ENSEMBLE_BELOW_BAR 1 s after birth while SHITCOIN, EXPRESS, MOONSHOT and MANIPULATED were all still waiting on its
     * liquidity (LANE_LIQ_UNHYDRATED_DEFER) and the read held core=NO_VOTERS(): an ensemble of voters that have not read the coin
     * is not an ensemble below its bar. When no specialist took the coin and one or more of them is waiting on the coin's own data,
     * CORE waits with them ([CORE_VOTERS_WAIT_9919], an unhydrated defer the hydration re-evaluation asks again when the data
     * lands). A coin every specialist read and turned away keeps CORE's own bar.
     */
    const val CORE_VOTERS_WAIT_9919 = "CORE_VOTERS_UNHYDRATED_DEFER_9919"
    private val coreVotersWait9919 = AtomicLong(0)

    /**
     * V5.0.9929 (R611) §CORE_WAITS_FOR_THE_COINS_OWN_TAPE — 5.0.9902: CORE refused MIL (+1,495 %) with its own bar 6 s after birth,
     * on 5 trades (1 buy, 4 sells); its run came from 76 s. An ensemble score on a tape that thin reads nothing yet. When CORE would
     * fall to its own bar and the coin's own record holds under [THIN_TRADES_9929] trades or under [THIN_SEC_9929] s of them, CORE
     * waits on the coin's tape ([OwnTape9893.waitReason9893], asked again on the coin's next print), for at most [THIN_MAX_SEC_9929]
     * s from its first trade; after that, or on a coin with a real tape, its own bar stands.
     */
    internal const val THIN_TRADES_9929 = 8
    internal const val THIN_SEC_9929 = 20.0
    internal const val THIN_MAX_SEC_9929 = 180.0
    private val coreTapeWait9929 = AtomicLong(0)

    /** Pure: does a coin with [trades] own trades over [sinceFirstSec] s read too thin for CORE's own bar? */
    fun tapeThin9929(trades: Int, sinceFirstSec: Double): Boolean =
        sinceFirstSec.isFinite() && sinceFirstSec < THIN_MAX_SEC_9929 && (trades < THIN_TRADES_9929 || sinceFirstSec < THIN_SEC_9929)

    /** SpecialistBrainBridge7542: CORE's refusal name when no specialist took the coin (counted), else the yield-clear. */
    fun coreYieldReason8343(noEligibleSpecialist: Boolean, specialists: Collection<SpecialistBrainBridge7542.Opinion>,
                            mint: String? = null, nowMs: Long = System.currentTimeMillis()): String {
        val refusals = specialists.filter { it.lane != "CORE" && it.authoritative && !it.eligible }.map { it.reason }
        if (noEligibleSpecialist && refusals.any { ContinuationRead8348.dataDefer8348(it) }) {
            coreVotersWait9919.incrementAndGet()
            try { PipelineHealthCollector.labelInc("CORE_VOTERS_WAIT_9919") } catch (_: Throwable) {}
            return CORE_VOTERS_WAIT_9919
        }
        if (!coreYieldFalls8343(if (noEligibleSpecialist) 0 else 1, refusals)) {
            try { PipelineHealthCollector.labelInc(if (noEligibleSpecialist) "CORE_NO_ELIGIBLE_OWNER_9291" else "CORE_NAMED_SPECIALIST_OWNER_9291") } catch (_: Exception) {}
            return "CORE_YIELD_CLEAR_SPECIALIST_OWNER"
        }
        if (mint != null) {
            val life = try { com.lifecyclebot.engine.truth.CoinRecord9909.life9909(mint, nowMs) } catch (_: Throwable) { null }
            if (life != null && life.state >= 0 && tapeThin9929(life.trades, life.sinceFirstMin * 60.0)) {
                coreTapeWait9929.incrementAndGet()
                try { PipelineHealthCollector.labelInc("CORE_TAPE_WAIT_9929") } catch (_: Throwable) {}
                return com.lifecyclebot.engine.truth.OwnTape9893.waitReason9893("CORE", "TAPE_THIN_9929:${life.trades}t")
            }
        }
        coreYieldFallback.incrementAndGet()
        try { PipelineHealthCollector.labelInc("CORE_YIELD_FALLBACK_8343") } catch (_: Throwable) {}
        return CORE_OWN_BAR_8343
    }

    /** CanonicalFinalizedTradeBus6464: a terminal close of a grabbed mint joins the grab's own record. */
    internal fun ownClose9499(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope): Boolean =
        env.learningEligible && com.lifecyclebot.engine.truth.RunnerFunnel8297.automatic9499(env) &&
            canon(env.lane) in GRAB_LANES_8343 &&
            (env.entrySetup == SETUP_8343 || env.entryTactic.startsWith("RUNNER_GRAB", true))

    fun onClose8343(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope) {
        if (!ownClose9499(env)) return
        synchronized(closes) {
            closes.addLast(Triple(env.mode.lowercase(), env.realizedReturnPct, env.realizedPnlSol))
            while (closes.size > 200) closes.removeFirst()
        }
        try { PipelineHealthCollector.labelInc("RUNNER_GRAB_CLOSE_8343_${env.mode.uppercase().take(8)}") } catch (_: Throwable) {}
    }

    /** Pure: "n/mean%/pf" over (mode, returnPct, pnlSol) rows, or "-" for none. */
    fun closesLine8343(rows: List<Triple<String, Double, Double>>): String {
        val r = rows.filter { it.second.isFinite() }
        if (r.isEmpty()) return "-"
        val mean = r.map { it.second.coerceIn(-100.0, 1_000.0) }.average()
        val wins = r.filter { it.third > 0.0 }.sumOf { it.third }
        val losses = -r.filter { it.third < 0.0 }.sumOf { it.third }
        val pf = if (losses > 0.0) wins / losses else if (wins > 0.0) Double.POSITIVE_INFINITY else 0.0
        val paper = r.count { it.first == "paper" }
        return "n${r.size}/${"%+.1f".format(mean)}%/pf${if (pf.isInfinite()) "inf" else "%.2f".format(pf)} (paper $paper, live ${r.size - paper})"
    }

    fun coreYieldFallbackCount8343(): Long = coreYieldFallback.get()

    fun statusLine8343(nowMs: Long = System.currentTimeMillis()): String {
        val refused = refusedBy.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val rows = synchronized(closes) { closes.toList() }
        return "runnerGrab8343[detected=${detected.get()} admitted=${admitted.get()} refused=[$refused] open=${openGrabs8343(nowMs)}/$MAX_OPEN_8343 " +
            "paper=${paperAdmits.get()} live=${liveAdmits.get()} closes=${closesLine8343(rows)} notForming=${notForming.get()} " +
            "coreYieldFallback8343=${coreYieldFallback.get()} coreVotersWait9919=${coreVotersWait9919.get()} coreTapeWait9929=${coreTapeWait9929.get()} lane=$LANE_8343@${GRAB_LANES_8343.joinToString("|")}] ${HydrationReeval8343.statusLine8343(nowMs)}" +
            ContinuationRead8348.statusLine8348() + " " + pickVenueLine9462()   // V5.0.8348 / 9462
    }

    internal fun resetForTests8343() {
        admits.clear(); verdicts.clear(); detectedSeen.clear(); refusedBy.clear(); synchronized(closes) { closes.clear() }
        detected.set(0); admitted.set(0); paperAdmits.set(0); liveAdmits.set(0); notForming.set(0); coreYieldFallback.set(0)
    }
}
