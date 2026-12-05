package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9256 §EVERY_RECORD_DOOR_IS_GRADED_ON_THE_COINS_IT_REFUSED
 *
 * Owner, 4 Dec 18:40: "the edge model is built off the wrong data. i need you to do a full code sweep of the meme trader and
 * fix where you built code on aggregate data instead of per coin grading."
 *
 * The sweep (DATA_MAP section 361): after hard safety, the meme admission's binding refusals that rest on a pooled record —
 * a setup, cell, timing band, cheat-sheet AVOID, repeat READY, falling hour, the live stage / setup / origin-cohort records,
 * the lane's cap band, and the two refusals built on the edge model's rank — were each "proven" on the hour labeler's
 * sampled marks (section 353: 4.7 points under the real path; 2,453 filed losses ran +100 %). None was ever graded on what
 * the coins it refused actually did. Measured on the coins' real prints (29,842 decisions 22 Nov - 4 Dec, one managed unit
 * each: stop 15 %, trail 15 % from +25 %, 30 min, 3 % cost): admitted n4,416 +0.29 % vs refused n25,426 +0.81 % (-0.51 +/-
 * 1.20); in every meme lane the admitted coins did worse than the refused ones (SHITCOIN -2.8, EXPRESS -6.7, CORE -1.4,
 * MOONSHOT -4.2, PROJECT_SNIPER -3.1 points).
 *
 * So each such door is graded per coin: every coin a door refuses (or would refuse while it stands aside) and every coin the
 * admission admits is played on that coin's own prints (LaunchHour8628.prints9248, EdgeTruth9248.managedNet9248). A door
 * binds only once the coins it refused did worse than the admitted ones by two standard errors (each side [MIN_N_9256]+);
 * until then it stands aside and its refusal is traced, never the verdict. Safety, structure, executable economics, the
 * coin's own data, its own chart reads (the high, a spike fade, a staircase down) and the live-close discipline door
 * (LiveDiscipline8985: real fills) are not record doors and are untouched. Without an app (a test process) every door keeps
 * its existing authority.
 *
 * Superseded by V5.0.9265 (owner, 5 Dec 10:27): a record door keeps binding until it is proven wrong on the coins' own prints
 * ([provenWrongPure9265]); grading per coin is unchanged.
 */
object PerCoinTruth9256 {
    private const val MIN_N_9256 = 200
    private const val DEDUPE_MS_9256 = 10 * 60_000L
    private const val PENDING_CAP_9256 = 20_000
    private const val GRADE_EVERY_MS_9256 = 5 * 60_000L
    private const val HORIZON_MS_9256 = 30 * 60_000L + 2 * 60_000L
    private const val FILE_9256 = "per_coin_truth_9256.txt"
    internal const val ADMITTED_9256 = "ADMITTED"
    internal const val TRACE_9256 = "perCoinTruth9256"

    /** Refusals resting on a pooled record (matched on the upper-cased reason). */
    internal val RECORD_DOORS_9256: List<String> = listOf(
        "SETUP_RECORD_LOSING_8136", "TIMING_ADVERSE_8136", "CELL_PROVEN_LOSING_8136", "SHEET_AVOID_8323",
        RepeatReady9176.REASON_9176, CandidateAdmission8136.FALLING_HOUR_PROVEN_LOSING_8418,
        LaneAuthority8577.LIVE_ORIGIN_COHORT_LOSES_8703, LaneAuthority8577.LIVE_STAGE_LOSES_8626, LaneAuthority8577.LIVE_SETUP_LOSES_8714,
        "PER_TOKEN_CAP_BAND_LOSES_9226", PerTokenRank9144.REFUSE_WEAK_9144, LaneAuthority8577.ROLE_NOT_STRONG_9225,
        "LIVE_PROVEN_SETUP_ONLY_8059", "PICKED_SETUP_RECORD_NEGATIVE_8094", "TIMING_RECORD_NEGATIVE_8094", "TACTIC_RECORD_LOSING_8094",
        "CELL_PROOF_NEGATIVE_7731", "STAGE_PROVEN_LOSING_7928", "LIVE_SOURCE_PROVEN_LOSING_8536", "LIVE_NON_POSITIVE_EXPECTANCY_7828",
        "LIVE_LANE_LABELS_NOT_POSITIVE_8325",
    )

    /** Never a record door, whatever else the reason carries: safety, the coin's own facts and reads, money, live fills. */
    private val NEVER_9256: List<String> = listOf(
        "SAFETY", "RUG", "HONEYPOT", "LP_", "HOLDER", "KILL_SWITCH", "MEME_BUYS_THE_HIGH", "STRUCTURAL", "EXECUTION_", "COST_",
        "WALLET", "HALT", "DATA_", "STALE", "BIG_LOSER", "MICRO_CAP", "MINT_AUTH", "FREEZE", "SELLAB", "LIVE_DOOR_PROVEN_LOSING_8985",
        "LANE_REALISED",
    )

    /** Pure: the record door [reason] rests on, or null when it is not a record door. */
    fun door9256(reason: String?): String? {
        if (reason.isNullOrBlank()) return null
        val r = reason.uppercase()
        if (NEVER_9256.any { r.contains(it) }) return null
        return RECORD_DOORS_9256.firstOrNull { r.contains(it) }
    }

    enum class Grade9256 { UNGRADED, SEPARATES, DOES_NOT_SEPARATE }

    private val sides = ConcurrentHashMap<String, EdgeTruth9248.Side9248>()
    private fun side(door: String) = sides.computeIfAbsent(door) { EdgeTruth9248.Side9248() }

    /** Pure: did the coins a door refused do worse than the admitted ones by two standard errors (each side [MIN_N_9256]+)? */
    internal fun grade9256(refused: EdgeTruth9248.Side9248?, admitted: EdgeTruth9248.Side9248?): Grade9256 {
        if (refused == null || admitted == null || refused.n < MIN_N_9256 || admitted.n < MIN_N_9256) return Grade9256.UNGRADED
        val se = Math.sqrt(refused.variance() / refused.n + admitted.variance() / admitted.n)
        return if (se.isFinite() && admitted.mean() - refused.mean() - 2.0 * se > 0.0) Grade9256.SEPARATES else Grade9256.DOES_NOT_SEPARATE
    }

    private fun gradeOf9256(door: String): Grade9256 { load9256(); return grade9256(sides[door], sides[ADMITTED_9256]) }

    /**
     * V5.0.9265 §AN_UNGRADED_DOOR_KEEPS_ITS_AUTHORITY — owner, 5 Dec 10:27: "yes do everything that will fix it". The 9256
     * default stood every record door aside until it was graded (n200 each side), so a door the phone had not yet finished
     * grading let its coins through. The phone's own grades (5 Dec 10:03, real prints, managed unit) showed several of those
     * refusals were right: admitted n100 -4.2 % vs FALLING_HOUR_PROVEN_LOSING_8418 refused n63 -8.2 % (stood aside 29),
     * SETUP_RECORD_LOSING_8136 n189 -5.2 % (82), PER_TOKEN_CAP_BAND_LOSES_9226 n19 -7.2 % (22), PICKED_SETUP_RECORD_NEGATIVE_8094
     * n25 -13.6 %; MOONSHOT went from 7 live trades in ~26 h (-0.0078 SOL each) to 19 after the 4 Dec evening builds (-0.0061
     * each; 25 live, 3 wins, pf 0.04). A door now keeps its authority until the coins it refused did BETTER on their own
     * prints than the admitted coins by two standard errors (each side n[MIN_N_9256]+): then it is proven wrong and stands
     * aside. Still per coin, still graded on the phone; only who carries the burden of proof changed (DATA_MAP section 371).
     */
    internal fun provenWrongPure9265(refused: EdgeTruth9248.Side9248?, admitted: EdgeTruth9248.Side9248?): Boolean {
        if (refused == null || admitted == null || refused.n < MIN_N_9256 || admitted.n < MIN_N_9256) return false
        val se = Math.sqrt(refused.variance() / refused.n + admitted.variance() / admitted.n)
        return se.isFinite() && refused.mean() - admitted.mean() - 2.0 * se > 0.0
    }

    private fun provenWrong9265(door: String): Boolean { load9256(); return provenWrongPure9265(sides[door], sides[ADMITTED_9256]) }

    /**
     * V5.0.9267 §A_DOOR_FOLLOWS_ITS_OWN_RECORD — owner, 5 Dec 12:36: "its over blocking again tho". 5.0.9265 made every record
     * door bind until proven wrong at two SE and n200 a side, which no door has reached, so every one bound (34.5 min: evidence
     * 717 -> admitted 32 -> bought 1), including the doors whose refused coins were doing BETTER than the admitted ones on the
     * phone's own grades (12:03, admitted n105 -4.2 %): PER_TOKEN_RANK_LOW_9144 n131 -3.5 % (refused 532 times),
     * LIVE_SETUP_LOSES_8714 n51 -2.8 % (376), LIVE_STAGE_LOSES_8626 n184 -1.5 %, CELL_PROVEN_LOSING_8136 n102 -2.8 %. Each door
     * now follows its own record once both sides hold [MIN_N_POINT_9267] graded coins: it refuses while the coins it refused
     * are doing worse than the admitted ones (SETUP_RECORD_LOSING_8136 n200 -5.7 %, FALLING_HOUR_PROVEN_LOSING_8418 n65
     * -7.7 %) and stands aside while they are doing as well or better. Under [MIN_N_POINT_9267] a door keeps its authority
     * (9265); proven wrong at two SE it always stands aside. Re-read on every refusal, so a door flips as its record moves.
     */
    internal const val MIN_N_POINT_9267 = 50L

    internal fun standsAsidePure9267(refused: EdgeTruth9248.Side9248?, admitted: EdgeTruth9248.Side9248?): Boolean {
        if (provenWrongPure9265(refused, admitted)) return true
        if (refused == null || admitted == null || refused.n < MIN_N_POINT_9267 || admitted.n < MIN_N_POINT_9267) return false
        return refused.mean() >= admitted.mean()
    }

    private fun standsAside9267(door: String): Boolean { load9256(); return standsAsidePure9267(sides[door], sides[ADMITTED_9256]) }

    // ── V5.0.9270 §FLUID_BLOCKERS — owner, 5 Dec 12:58: "cant we be smarter about the blockers? surely we have data to support
    //    fluid changes". The runners lost in the 12:03 report (161 coins 4x+ in 24 h, 4 held): lane gates 107 — the lanes'
    //    liquidity floor 18 and cap floor 16 the largest — and safety 30, seven of the ten biggest (+602 % .. +5,503 %) on
    //    TOP_HOLDER_CONCENTRATION. Those floors and the holder limit were fixed numbers that no record could move:
    //    FilterLedger9078 grades hand-set filters but may never adapt liquidity, cap or holder rules, and grades on sampled
    //    research rows. Measured on the coins' own trades (launch-hour exports 4-5 Dec, 2,709 pump.fun launches with their
    //    largest unnamed wallet at 30 s, stop 15 / trail 15 from +25 / 30 min / 3 % cost): under 5 % n2,263 +5.5 % +- 2.2,
    //    4x+ 6.1 %; 5-10 % n267 -3.1 +- 3.9, 4x+ 9.0 %; 10-20 % n117 +2.5 +- 7.2, 6.8 %; 20 %+ n62 -19.9 +- 7.1, 4.8 % (at
    //    60 s: +2.8 / +3.0 / -0.0 / -19.4). So each of these blockers is now graded like a record door, per coin on its own
    //    prints, and follows its own record: the lane floors per lane (NATIVE_LANE_LIQ_BELOW_FLOOR@<lane>,
    //    NATIVE_MCAP_TOO_LOW@<lane>, n50 a side as 9267), the holder limit per band of the reading that refused (one unnamed
    //    wallet 5-10 / 10-20 / 20 %+, the top-10 share 35-50 / 50 %+), at n100 a side because it guards against rugs. A
    //    blocker refuses while the coins it refused do worse than the admitted coins and stands aside while they do as well or
    //    better; under its n it keeps its authority. Freeze / mint authority, sellability, LP custody, the risk text, exit
    //    depth and the launch-fire one-wallet read are unchanged. ──
    internal val FLUID_FLOORS_9270: List<String> = listOf("NATIVE_LANE_LIQ_BELOW_FLOOR", "NATIVE_MCAP_TOO_LOW")

    /**
     * V5.0.9271 §THE_BLOCKERS_START_FROM_THE_DATA_WE_HAVE — owner, 5 Dec 13:04: "can we not build the required data rules from
     * the data sets we already have here??" Every research row the owner exported 20 Nov - 5 Dec (40 files, 115,060 distinct
     * lane decisions on 61,857 pump.fun launches the phone recorded to the print), first decision per coin, lane and reason,
     * played on the coin's own 10 s path from 5 s after the decision (stop 15 / trail 15 from +25 / 30 min / 3 % cost;
     * `ci/floor_seed_join_9271.py`, `ci/floor_seed_grade_9271.py`), in the lanes whose passed coins are in the same data:
     *   EXPRESS  liquidity floor refused n99  +16.58 +- 10.96 (halves +17.11 / +16.06) vs passed n4,356 -4.54 +- 1.13
     *   MOONSHOT liquidity floor refused n81   +5.09 +-  8.02 (halves  +4.82 /  +5.36) vs passed n2,797 -3.02 +- 1.32
     *   SHITCOIN liquidity floor refused n93   +9.34 +-  9.23 (halves  +2.23 / +16.30) vs passed n2,291 -2.92 +- 1.36
     *   MOONSHOT cap floor       refused n21   -2.57 +- 11.90 (under n50: keeps its authority)
     * Those records seed the floors' graded sides (n, sum, sum of squares, the same managed unit the phone grades with); the
     * phone's own coins add to them from the first refusal. Not seeded: lanes with no passed coins in the data (BLUECHIP,
     * QUALITY, MANIPULATED), the holder bands (their record from the launch facts is mixed: one wallet 5-10 % -3.1 at 30 s,
     * +3.0 at 60 s; they grade on the phone at n100), and the record doors (graded on the phone since 9256).
     */
    internal val SEEDS_9271: Map<String, Triple<Long, Double, Double>> = mapOf(
        "NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS" to Triple(99L, 1641.2447, 1204139.6523),
        "NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT" to Triple(81L, 412.4865, 423999.9659),
        "NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN" to Triple(93L, 868.6984, 745137.6984),
        "NATIVE_MCAP_TOO_LOW@MOONSHOT" to Triple(21L, -53.9136, 62543.322),
    )
    private val seeded9271: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    internal const val HOLDER_MIN_N_9270 = 100L

    /** Pure: the holder band door of a refusing reading ([top10Pct] judged, [singlePct] NaN = unread); null when neither refuses. */
    internal fun holderBand9270(top10Pct: Double, singlePct: Double, singleLimit: Double, top10Limit: Double): String? {
        val single = singlePct.takeIf { it.isFinite() && it >= 0.0 }
        return when {
            single != null && single >= 20.0 -> "HOLDER_ONE_WALLET_20P_9270"
            single != null && single >= 10.0 && single >= singleLimit -> "HOLDER_ONE_WALLET_10_20_9270"
            single != null && single >= singleLimit -> "HOLDER_ONE_WALLET_5_10_9270"
            top10Pct.isFinite() && top10Pct >= 50.0 && top10Pct >= top10Limit -> "HOLDER_TOP10_50P_9270"
            top10Pct.isFinite() && top10Pct >= top10Limit -> "HOLDER_TOP10_35_50_9270"
            else -> null
        }
    }

    /** Pure (V5.0.9270): a fluid blocker stands aside on its own record at [minN] graded coins a side. */
    internal fun fluidAsidePure9270(refused: EdgeTruth9248.Side9248?, admitted: EdgeTruth9248.Side9248?, minN: Long): Boolean {
        if (provenWrongPure9265(refused, admitted)) return true
        if (refused == null || admitted == null || refused.n < minN || admitted.n < minN) return false
        return refused.mean() >= admitted.mean()
    }

    /** Does the fluid blocker [key] bind for [mint]? The coin is filed under it to be graded on its own prints either way. */
    private fun fluidBinds9270(key: String, mint: String, minN: Long, nowMs: Long): Boolean {
        note9256(mint, key, nowMs)
        load9256()
        val binds = !moneyAsidePure9272(sides[key], sides[ADMITTED_9256], minN)   // superseded by V5.0.9272 — opens only on money; was !fluidAsidePure9270(...)
        (if (binds) bound else stoodAside).computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        return binds
    }

    /**
     * BotService's lane door and the desk snapshot: a lane's refusal [reason] stands aside for [mint] on its own record.
     * Superseded by V5.0.9272: every adaptable lane refusal, not only the two floors (was FLUID_FLOORS_9270 matched in [reason]).
     */
    fun floorAside9270(reason: String?, mint: String, lane: String?, nowMs: Long = System.currentTimeMillis()): Boolean =
        nativeAside9272(reason, mint, lane, nowMs)

    // ── V5.0.9272 §EVERY_LANE_REFUSAL_FOLLOWS_ITS_RECORD_AND_OPENS_ONLY_ON_MONEY — owner, 5 Dec 13:10: "bluechip quality and
    //    manipulated never see coins to grade neither are multiple other lanes". The 5 Dec 10:20 research export, per lane:
    //    BLUECHIP 4,809 coins / 21 passed (NATIVE_MCAP_TOO_LOW 13,528), QUALITY 5,106 / 197 (MCAP_TOO_LOW 10,634),
    //    MANIPULATED 5,954 / 4 (NO_KNOWN_MANIPULATION_EVIDENCE 8,414, TOKEN_TOO_OLD 5,084), DIP_HUNTER 1,522 / 0, TREASURY
    //    2,817 / 90, PROJECT_SNIPER 3,407 / 218. Every lane refusal of 20 Nov - 5 Dec played on the coin's own path (115,060
    //    lane decisions, 61,857 recorded launches; `ci/lane_refusals_9272.py`): the lanes' passed coins together n11,658
    //    -3.50 %. A refusal whose refused coins also lose adds only losing trades when it opens, so a lane refusal now stands
    //    aside only while its refused coins MADE money (mean > 0, net of the 3 % cost) and did at least as well as the admitted
    //    coins (n50 a side). Graded per lane on the phone from the first refusal, seeded with that history ([SEEDS_9272]).
    //    Adaptable = what NativeLaneConstraints8521 calls a cap, liquidity, age or plain lane-fit rule; never safety, data,
    //    lifecycle or the lane's own scope (PHASE_HANDOFF, ROLE_FLOOR, NO_KNOWN_MANIPULATION_EVIDENCE ...). The holder bands
    //    and the floors of 9270 take the same money test. ──
    internal val SEEDS_9272: Map<String, Triple<Long, Double, Double>> = mapOf(
        "NATIVE_MCAP_TOO_LOW@BLUECHIP" to Triple(4069L, -15805.6067, 22829959.2266),   // -3.88 (halves -3.64 / -4.13)
        "NATIVE_TREASURY_LIQ_FLOOR@CASHGEN" to Triple(1554L, -14891.0786, 4859595.2009),   // -9.58 (halves -6.40 / -12.77)
        "NATIVE_CORE_NO_NAMED_SETUP@CORE" to Triple(649L, -4517.4386, 2578688.4044),   // -6.96 (halves -1.09 / -12.82)
        "NATIVE_CORE_OWN_ENSEMBLE_BELOW@CORE" to Triple(1009L, -255.4890, 7772977.8237),   // -0.25 (halves +0.67 / -1.17)
        "NATIVE_CORE_YIELD_CLEAR_SPECIALIST@CORE" to Triple(2257L, -9741.6389, 14545086.5695),   // -4.32 (halves -2.50 / -6.13)
        "NATIVE_NATIVE_AGE_BELOW_MIN@CYCLIC" to Triple(156L, 847.9308, 615317.9513),   // +5.44 (halves +9.41 / +1.46)
        "NATIVE_DIP_STATIC_MCAP_LOW@DIP_HUNTER" to Triple(2087L, -22777.0661, 6017009.8230),   // -10.91 (halves -7.39 / -14.43)
        "NATIVE_DIP_STATIC_TOO_YOUNG@DIP_HUNTER" to Triple(163L, -588.6764, 249607.9929),   // -3.61 (halves -8.64 / +1.36)
        "NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS" to Triple(99L, 1641.2447, 1204139.6523),   // +16.58 (halves +17.11 / +16.06)
        "NATIVE_NO_CONTINUATION@EXPRESS" to Triple(803L, 209.9365, 4930852.7036),   // +0.26 (halves -0.99 / +1.51)
        "NATIVE_WEAK_BUYS@EXPRESS" to Triple(697L, -1473.5007, 6424080.2208),   // -2.11 (halves -3.15 / -1.08)
        "NATIVE_LANE_LIQ_BELOW_FLOOR@MANIPULATED" to Triple(92L, 291.6256, 702420.1140),   // +3.17 (halves -2.05 / +8.39)
        "NATIVE_MCAP_TOO_LOW@MANIPULATED" to Triple(65L, 528.6280, 224301.7311),   // +8.13 (halves +9.70 / +6.61)
        "NATIVE_TOKEN_TOO_OLD@MANIPULATED" to Triple(754L, -2871.9224, 1828686.8891),   // -3.81 (halves -3.40 / -4.22)
        "NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT" to Triple(81L, 412.4865, 423999.9659),   // +5.09 (halves +4.82 / +5.36)
        "NATIVE_NEAR_HIGH@MOONSHOT" to Triple(1056L, -2006.8283, 9193455.3970),   // -1.90 (halves -3.30 / -0.50)
        "NATIVE_SCORE@MOONSHOT" to Triple(1881L, -11135.9112, 9986798.8755),   // -5.92 (halves -4.49 / -7.35)
        "NATIVE_PREIGNITION_FLOW_NOT_PROVEN@PROJECT_SNIPER" to Triple(574L, -3866.9286, 3961271.7904),   // -6.74 (halves -13.47 / -0.00)
        "NATIVE_SNIPER_TERMINAL@PROJECT_SNIPER" to Triple(998L, -5626.3821, 4311280.5307),   // -5.64 (halves -6.19 / -5.09)
        "NATIVE_LANE_LIQ_BAND_PROVEN@QUALITY" to Triple(112L, -45.0557, 226188.4849),   // -0.40 (halves -1.90 / +1.09)
        "NATIVE_MCAP_TOO_LOW@QUALITY" to Triple(4569L, -21600.3085, 24511293.6785),   // -4.73 (halves -4.51 / -4.94)
        "NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN" to Triple(93L, 868.6984, 745137.6984),   // +9.34 (halves +2.23 / +16.30)
        "NATIVE_THRESHOLD_FAIL_SCORE@SHITCOIN" to Triple(3681L, -11895.4024, 31898965.8989),   // -3.23 (halves -2.00 / -4.46)
    )

    /** Pure: the graded key of lane [lane]'s refusal [reason] (the native audit's own name), or null when it may not adapt. */
    internal fun nativeKey9272(reason: String?, lane: String?): String? {
        if (reason.isNullOrBlank()) return null
        val k = try { com.lifecyclebot.engine.NativeLaneConstraints8521.kind8521(reason) } catch (_: Throwable) { return null }
        if (k != null && k != com.lifecyclebot.engine.NativeLaneConstraints8521.Kind.CAP &&
            k != com.lifecyclebot.engine.NativeLaneConstraints8521.Kind.LIQUIDITY &&
            k != com.lifecyclebot.engine.NativeLaneConstraints8521.Kind.AGE) return null
        val rule = try { com.lifecyclebot.engine.NativeDecisionEnrollment8372.rule(reason) } catch (_: Throwable) { return null }
        if (rule == "UNKNOWN" || rule == "READY") return null
        return "NATIVE_$rule@${lane?.trim()?.uppercase()?.ifBlank { "ANY" } ?: "ANY"}"
    }

    /** Pure (V5.0.9272): a fluid blocker stands aside only while its refused coins made money and did as well as admitted. */
    internal fun moneyAsidePure9272(refused: EdgeTruth9248.Side9248?, admitted: EdgeTruth9248.Side9248?, minN: Long): Boolean =
        refused != null && refused.n >= minN && refused.mean() > 0.0 && fluidAsidePure9270(refused, admitted, minN)

    /** A lane's adaptable refusal [reason] stands aside for [mint] on its own money record (graded either way). */
    private fun nativeAside9272(reason: String?, mint: String, lane: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.length !in 32..44 || !live9256()) return false
        val key = nativeKey9272(reason, lane) ?: return false
        return !fluidBinds9270(key, mint, MIN_N_POINT_9267, nowMs)
    }

    /** PreTradeHardGate: does a refusing holder reading bind for [mint]? (No app, or no band: yes.) */
    fun holderBinds9270(top10Pct: Double, singlePct: Double, singleLimit: Double, top10Limit: Double, mint: String,
                        nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!live9256() || mint.length !in 32..44) return true
        val band = holderBand9270(top10Pct, singlePct, singleLimit, top10Limit) ?: return true
        return fluidBinds9270(band, mint, HOLDER_MIN_N_9270, nowMs)
    }

    private val stoodAside = ConcurrentHashMap<String, AtomicLong>()
    private val bound = ConcurrentHashMap<String, AtomicLong>()
    private val recorded = AtomicLong(0L)
    private val noTape = AtomicLong(0L)
    private val unfilled = AtomicLong(0L)

    private fun live9256(): Boolean = try { com.lifecyclebot.AATEApp.appContextOrNull() != null } catch (_: Throwable) { false }

    /**
     * Does the refusal [reason] bind for this coin? Not a record door: yes (nothing changes). A record door: the coin is filed
     * under it to be graded on its own path, and it binds only while graded SEPARATES. No app (a test process): yes.
     */
    fun binds9256(reason: String, mint: String, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val door = door9256(reason) ?: return true
        if (!live9256()) return true
        note9256(mint, door, nowMs)
        val binds = !standsAside9267(door)   // superseded by V5.0.9267 — follows its own record (n50 a side); 9265: !provenWrong9265(door); 9256: gradeOf9256(door) == Grade9256.SEPARATES
        (if (binds) bound else stoodAside).computeIfAbsent(door) { AtomicLong(0L) }.incrementAndGet()
        if (!binds) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PER_COIN_TRUTH_STOOD_ASIDE_9256_$door") } catch (_: Throwable) {}
        return binds
    }

    /** A record door's refusal at [reason] stands aside for this coin (the inverse of [binds9256]); null / blank: false. */
    fun asideAt9256(reason: String?, mint: String, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        !reason.isNullOrBlank() && !binds9256(reason, mint, lane, nowMs)

    /** The admission admitted [mint]: filed as the side every record door is graded against. */
    fun noteAdmitted9256(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (!live9256()) return
        note9256(mint, ADMITTED_9256, nowMs)
    }

    /** V5.0.9257 — a coin passed under an exemption on trial ([door]): filed to be played on its own prints. */
    fun notePassed9257(mint: String, door: String, nowMs: Long = System.currentTimeMillis()) {
        if (!live9256()) return
        note9256(mint, door, nowMs)
    }

    /** Pure (V5.0.9257): did the passed coins pay on their own prints — n >= 100 and mean - 2 SE > 0 (net of the 3 % cost)? */
    internal fun passProvenPure9257(s: EdgeTruth9248.Side9248?): Boolean {
        if (s == null || s.n < 100L) return false
        val se = Math.sqrt(s.variance() / s.n)
        return se.isFinite() && s.mean() - 2.0 * se > 0.0
    }

    /** V5.0.9257 — the exemption [door] has earned LIVE: its passed coins paid (see [passProvenPure9257]). */
    fun passProven9257(door: String): Boolean { load9256(); return passProvenPure9257(sides[door]) }

    // ── the coins waiting for their path ──
    private class Pending9256(val mint: String, val door: String, val atMs: Long)
    private val pending = ConcurrentLinkedQueue<Pending9256>()
    private val pendingN = AtomicInteger(0)
    private val lastByKey = ConcurrentHashMap<String, Long>()
    @Volatile private var worker: Thread? = null

    private fun note9256(mint: String, door: String, nowMs: Long) {
        if (mint.length !in 32..44) return
        val key = "$mint|$door"
        val last = lastByKey[key]
        if (last != null && nowMs - last < DEDUPE_MS_9256) return
        lastByKey[key] = nowMs
        if (lastByKey.size > 60_000) lastByKey.entries.removeIf { nowMs - it.value > DEDUPE_MS_9256 }
        if (pendingN.get() >= PENDING_CAP_9256) return
        pending.add(Pending9256(mint, door, nowMs)); pendingN.incrementAndGet(); recorded.incrementAndGet()
        if (worker == null) start9256()
    }

    /**
     * V5.0.9273 — the coin's path for grading: its pump.fun prints (LaunchHour8628) where the phone recorded them, else the
     * on-chain follow every decided coin gets for 24 h (VaultFollow9076: curve or pool vaults, 30 s cadence in the first hour),
     * at three points or more. Established coins (BLUECHIP, QUALITY, TREASURY, CASHGEN, DIP_HUNTER) have no pump.fun prints, so
     * until 9273 their refusals could never be graded on the phone.
     */
    internal fun pathOf9273(mint: String, fromMs: Long, toMs: Long): List<Pair<Long, Double>>? {
        val prints = try { LaunchHour8628.prints9248(mint, fromMs, toMs) } catch (_: Throwable) { null }
        if (!prints.isNullOrEmpty()) return prints
        val vault = try { VaultFollow9076.points9077(mint) } catch (_: Throwable) { null } ?: return null
        return vault.filter { it.first in fromMs..toMs && it.second.isFinite() && it.second > 0.0 }.takeIf { it.size >= 3 }
            ?.also { vaultGraded9273.incrementAndGet() }
    }
    private val vaultGraded9273 = AtomicLong(0L)

    @Synchronized private fun start9256() {
        if (worker != null || !live9256()) return
        worker = Thread({
            while (true) {
                try { Thread.sleep(GRADE_EVERY_MS_9256) } catch (_: InterruptedException) {}
                // V5.0.9273 — a coin off pump.fun's tape is graded on its on-chain follow (VaultFollow9076), so the established lanes' refusals grade too
                try { gradeDue9256(System.currentTimeMillis()) { m, a, b -> pathOf9273(m, a, b) } } catch (_: Throwable) {}
            }
        }, "per-coin-truth-9256").apply { isDaemon = true; start() }
    }

    /** Play every filed coin whose horizon has passed on its own prints ([prints] = mint, from, to -> prints or null). */
    internal fun gradeDue9256(nowMs: Long, prints: (String, Long, Long) -> List<Pair<Long, Double>>?) {
        load9256()
        val keep = ArrayList<Pending9256>()
        var changed = false
        while (true) {
            val p = pending.poll() ?: break
            pendingN.decrementAndGet()
            if (nowMs - p.atMs < HORIZON_MS_9256 + 60_000L) { keep.add(p); continue }
            val path = try { prints(p.mint, p.atMs, p.atMs + HORIZON_MS_9256) } catch (_: Throwable) { null }
            if (path.isNullOrEmpty()) { noTape.incrementAndGet(); continue }
            val net = EdgeTruth9248.managedNet9248(path, p.atMs)
            if (net == null) { unfilled.incrementAndGet(); continue }
            side(p.door).add(net); changed = true
        }
        keep.forEach { pending.add(it); pendingN.incrementAndGet() }
        if (changed) save9256()
    }

    // ── persistence: the grades survive restarts ──
    @Volatile private var loaded = false
    private fun file9256(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9256) } } catch (_: Throwable) { null }

    private fun load9256() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            try {
                file9256()?.takeIf { it.exists() }?.forEachLine { l ->
                    val v = l.trim().split(',')
                    if (v.size == 4) sides[v[0]] = EdgeTruth9248.Side9248(v[1].toLong(), v[2].toDouble(), v[3].toDouble())
                }
            } catch (_: Throwable) {}
            // V5.0.9271 — a blocker the bot's own history already graded starts from that record (SEEDS_9271)
            (SEEDS_9271 + SEEDS_9272).forEach { (k, v) ->   // V5.0.9272 — every adaptable lane refusal's history
                if (sides[k] == null) { sides[k] = EdgeTruth9248.Side9248(v.first, v.second, v.third); seeded9271.add(k) }
            }
        }
    }

    private fun save9256() {
        try { file9256()?.writeText(sides.entries.joinToString("") { "${it.key},${it.value.n},${it.value.sum},${it.value.sumSq}\n" }) } catch (_: Throwable) {}
    }

    fun statusLine9256(): String {
        load9256()
        val adm = sides[ADMITTED_9256]
        fun s(x: EdgeTruth9248.Side9248?) = if (x != null && x.n > 0L) "n${x.n}/${"%+.1f".format(x.mean())}%" else "n0"
        val passes = sides.keys.filter { it.startsWith("FORMING_RUN_PASS") }.toSet()   // V5.0.9257 — exemptions on trial
        val doors = (sides.keys - ADMITTED_9256 - passes + stoodAside.keys + bound.keys).sorted().joinToString(",") { d ->
            "$d{${gradeOf9256(d)}${if (provenWrong9265(d)) " PROVEN_WRONG" else if (standsAside9267(d)) " REFUSED_DO_BETTER" else ""} refused=${s(sides[d])} aside=${stoodAside[d]?.get() ?: 0} bound=${bound[d]?.get() ?: 0}}"
        }.ifBlank { "-" } + passes.sorted().joinToString("") { d -> ",$d{passed=${s(sides[d])} live=${passProvenPure9257(sides[d])}}" }
        return "perCoinTruth9256[admitted=${s(adm)} doors{$doors} seeded9271=${seeded9271.size} vaultGraded9273=${vaultGraded9273.get()} recorded=${recorded.get()} pending=${pendingN.get()} " +
            "noTape=${noTape.get()} unfilled=${unfilled.get()} rule=a refusal resting on a pooled record binds only once the coins " +
            "it refused did worse on their own prints than the admitted coins (two SE, n$MIN_N_9256 each; stop 15 %, trail 15 % " +
            "from +25 %, 30 min, 3 % cost); superseded by V5.0.9265: a door keeps its authority until the coins it refused did " +
            "BETTER than the admitted coins by two SE (n$MIN_N_9256 each), then it stands aside (PROVEN_WRONG); superseded by V5.0.9267: " +
            "with n$MIN_N_POINT_9267+ graded a side a door refuses while its refused coins do worse than the admitted ones and stands " +
            "aside while they do as well or better (REFUSED_DO_BETTER)]"
    }

    internal fun resetForTest9256() { sides.clear(); stoodAside.clear(); bound.clear(); pending.clear(); pendingN.set(0); lastByKey.clear(); loaded = true }
    internal fun sideForTest9256(door: String): EdgeTruth9248.Side9248 = side(door)
    internal fun noteForTest9256(mint: String, door: String, atMs: Long) = note9256(mint, door, atMs)
}
