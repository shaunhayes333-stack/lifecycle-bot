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
 *
 * V5.0.9310 owner correction: prior profit on this same mint is not a learning prerequisite. Legacy pooled summaries
 * below remain diagnostic only. LearnedDoorProof9310 holds identifiable distinct-mint paths in the same mode/lane/setup;
 * complete durable evidence may generalize to a new token while its native signal and hard gates still decide.
 * Fixed24h enrollment epochs and whole-context retirement after all retry horizons bound the working memory lifetime.
 */
object PerCoinTruth9256 {
    private const val MIN_N_9256 = 200
    private const val DEDUPE_MS_9256 = 10 * 60_000L
    private const val PENDING_CAP_9256 = 20_000
    private const val GRADE_EVERY_MS_9256 = 5 * 60_000L
    private const val HORIZON_MS_9256 = 30 * 60_000L + 2 * 60_000L
    private const val FILE_9256 = "per_coin_truth_9256.txt" // retained, read-only legacy path labels
    private const val FILE_9308 = "per_coin_truth_9308.txt"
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
        "PLAYBOOK_SETUP_PROVEN_LOSING_7907", "PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948", "PLAYBOOK_NO_TRIGGER_PROVEN_LOSING_7907",
        "WATCH_FIRST_8019_BAND_NEGATIVE", "WATCH_FIRST_7994_CELL_NEGATIVE", "LANE_PROVEN_LOSING_7938",
        "RUNNER_CELL_PROVEN_NEGATIVE", "RUNNER_COHORT_PROVEN_LOSING", "CELL_EDGE_BELOW_MARGIN",
        "CELL_MOSTLY_UNPRICED_8022", "CELL_OUTLIER_SUSPECT_8290",
        // V5.0.9461 — the entry-timing verdicts are learned doors too (FLUID_TIMING_9461)
        "MEME_BUYS_THE_HIGH_8582", "CHASING_SPIKE_8065", "LIVE_RUNNER_STALE_COIN_8627",
        "CANONICAL_V3_SCORE_FLOOR_7243",   // V5.0.9462 — the generic score floor, for a coin its own admission passed
        "LANE_LIQ_BAND_PATH_LOSING_9467", // exact lane/mode/setup/market/band/recipe path evidence, never pool depth
        "MANDATE_MOVE_SPENT_9526",        // V5.0.9526 — the lane mandate minus the coin's own run (SpentMove9526.DOOR_9526)
    )

    /**
     * V5.0.9461 §ENTRY_TIMING_IS_LEARNED_NOT_LOCKED — owner, 13 Dec 00:33: "everything is meant to be built from a first trade
     * mindset and then self improve from there. we seem to be locking in behaviour instead of it staying fluid." The buy-the-high
     * door (8582: 2,105 decisions, net at the lane's horizon, one aggregate), the chase rule (8065/8468: kept in 9455/9456 on
     * first-decision replays) and the runner lane's day-old refusal (8627) bound on every coin forever, outside every record. The
     * target behaviour buys ignition and base breakouts - by construction at a high (the tape: buying every first close over a
     * 45-80 SOL cap, unselected, on the trail exit, +10-11 % a trade on 12 of 12 days). Each is now a record door: the coins it
     * refuses are filed and graded on their own paths under the target exit (EdgeTruth9248), and it binds once that record proves
     * they lose (binds9256), exactly like every other learned door. NEVER_9256 no longer hides them.
     */
    internal val FLUID_TIMING_9461: List<String> = listOf("MEME_BUYS_THE_HIGH_8582", "CHASING_SPIKE_8065", "LIVE_RUNNER_STALE_COIN_8627",
        "CANONICAL_V3_SCORE_FLOOR_7243")   // V5.0.9462 — and the generic V3 score floor (FinalDecisionGate.playbookClearsFloor7937)

    /**
     * V5.0.9708 (R194) — owner, 23 Dec 2026, directive rules 3 and 4: "Never reject an individual token because other tokens
     * performed poorly. Never use lane, setup, route, stage, cell or cohort profitability as independent entry rejection
     * authority." A pooled-record door bound once the coins it had refused graded worse on their own paths: still the verdict
     * of OTHER coins, laid on this one. In the live app those doors now file the coin and grade it (the record keeps growing,
     * per coin) and never refuse it. The doors that read THIS coin's own chart, run, route or liquidity path stay as they were.
     * [pooledRecordOnly9708] is the switch (the tests that exercise the retained mechanism set it false).
     */
    @Volatile internal var pooledRecordOnly9708: Boolean = true
    internal val OWN_COIN_DOORS_9708: Set<String> = setOf("MEME_BUYS_THE_HIGH_8582", "CHASING_SPIKE_8065", "LIVE_RUNNER_STALE_COIN_8627",
        "CANONICAL_V3_SCORE_FLOOR_7243", "LANE_LIQ_BAND_PATH_LOSING_9467", "MANDATE_MOVE_SPENT_9526")
    internal fun pooledRecordDoor9708(door: String): Boolean = door.substringBefore("@CTX9325:").uppercase() !in OWN_COIN_DOORS_9708

    /**
     * V5.0.9727 (R194) — 9708 left one way back in: GateOutcome8418.doorProtects8715 let a learned door bind again once the MEAN of
     * the coins it had refused was below zero, so WATCH_FIRST / playbook / cell / source / "no proven record" refusals could still
     * stop a coin on other coins' closes. A refusal whose subject is a group's record never binds that way: neither the
     * pooled-record doors nor LIVE_UNPROVEN_EDGE_8536, which says only that no group this coin belongs to is proven (it was the
     * final gate on De6f5U +883 % and 3NB4NW +314 %). A door about the coin's OWN facts (nobody has bought its curve, it is too flat
     * for the trade) may still earn its place on its graded record.
     */
    internal fun groupVerdict9727(reason: String): Boolean = pooledRecordOnly9708 &&
        (reason.uppercase().contains(CandidateAdmission8136.LIVE_UNPROVEN_EDGE_8536) ||
            GROUP_DOORS_9810.any { reason.uppercase().contains(it) } ||
            (namedDoor9727(reason) ?: door9256(reason))?.let { pooledRecordDoor9708(it) } == true)

    /**
     * V5.0.9810 (R271) — owner, 28 Dec 2026: "the paper meme trader used to hit wins into the thousands of per cent"; paper's
     * admission binds no learned door (decide8136 { false }) and live's did. These live-only doors refuse a coin because its
     * lane's or stage's pooled record is not proven: the stage at the high (8545), the launch stage (8559) and a native opinion
     * with no proven group (8536). The coin's own reads (R265 at its high, R267 its stage, R243 hardly traded, its holders,
     * safety) still refuse it.
     */
    internal val GROUP_DOORS_9810: List<String> = listOf(CandidateAdmission8136.LIVE_INTO_HIGH_UNPROVEN_8545,
        CandidateAdmission8136.LIVE_LAUNCH_UNPROVEN_8559, CandidateAdmission8136.LIVE_NATIVE_OPINION_UNPROVEN_8536)

    /**
     * The record door [reason] opens with. A refusal carries the group it judged in its tail, and [NEVER_9256] read that name as
     * the subject: PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948_QUALITY_LP_LOCKED_BASE passed for an LP safety refusal, so a setup named
     * after its LP lock, its holders or a rug check kept the group veto. Used only to deny a group's record its veto.
     */
    private fun namedDoor9727(reason: String): String? = reason.uppercase().removePrefix("CANDIDATE_ADMISSION_8136_")
        .let { r -> RECORD_DOORS_9256.firstOrNull { r.startsWith(it) } }

    private const val CONTEXT_9325 = "@CTX9325:"
    private val contextChars9325 = Regex("[A-Z0-9_|@.\\-]+")

    /** Preserve the actual cell/band/tactic identity; legacy bare-door trials cannot certify this narrower context. */
    internal fun contextualDoor9325(reason: String, context: String): String? {
        val base = door9256(reason)?.substringBefore(CONTEXT_9325) ?: return null
        val facts = context.trim().uppercase()
        if (facts.isBlank() || !contextChars9325.matches(facts)) return null
        val exact = "$base$CONTEXT_9325$facts"
        if (exact.length <= 128) return exact
        // Composite runner cohorts can exceed the persisted door limit. Hash the complete normalized
        // identity instead of truncating/colliding it or silently making its proof impossible to earn.
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(facts.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it.toInt() and 255) }
        return "$base${CONTEXT_9325}SHA256_$digest".takeIf { it.length <= 128 }
    }

    /** Never a record door, whatever else the reason carries: safety, the coin's own facts and reads, money, live fills. */
    private val NEVER_9256: List<String> = listOf(
        "SAFETY", "RUG", "HONEYPOT", "LP_", "HOLDER", "KILL_SWITCH", "MEME_BUYS_THE_HIGH", "STRUCTURAL", "EXECUTION_", "COST_",
        "WALLET", "HALT", "DATA_", "STALE", "BIG_LOSER", "MICRO_CAP", "MINT_AUTH", "FREEZE", "SELLAB", "LIVE_DOOR_PROVEN_LOSING_8985",
        "LANE_REALISED",
    )

    /** Pure: the record door [reason] rests on, or null when it is not a record door. */
    fun door9256(reason: String?): String? {
        if (reason.isNullOrBlank()) return null
        // The shape owner's exact, fully parsed reason is a statistic even for its holder/rug-score bins.
        // Current safety/holder checks are not shape reasons and still hit NEVER_9256 below.
        TradeShapeLearner7883.learnedDoor9325(reason)?.let { return it }
        val r = reason.uppercase()
        // Only an exact known statistical door may carry an owner-supplied cohort identity. Do not collapse it
        // to the bare rule: that would let a losing cap/age/source band certify every other band in the setup.
        if (CONTEXT_9325 in r) {
            val base = r.substringBefore(CONTEXT_9325)
            val facts = r.substringAfter(CONTEXT_9325)
            return r.takeIf { base in RECORD_DOORS_9256 && contextChars9325.matches(facts) && it.length <= 128 }
        }
        FLUID_TIMING_9461.firstOrNull { r.contains(it) }?.let { return it }   // V5.0.9461 — before the never-list
        if (NEVER_9256.any { r.contains(it) }) return null
        return RECORD_DOORS_9256.firstOrNull { r.contains(it) }
    }

    enum class Grade9256 { UNGRADED, SEPARATES, DOES_NOT_SEPARATE }

    private val sides = ConcurrentHashMap<String, EdgeTruth9248.Side9248>()
    private val legacySides9308 = ConcurrentHashMap<String, EdgeTruth9248.Side9248>()
    @Volatile private var pathStoreWritable9308 = true
    private fun side(door: String) = sides.computeIfAbsent(door) { EdgeTruth9248.Side9248() }

    // Correctly observed outcomes can generalize between tokens in the same lane and named setup.
    // The old anonymous sums and exact-mint previous-win waivers are not learned-door authority.
    private val recordProof9310 = LearnedDoorProof9310()
    private val recordOffers9310 = java.util.concurrent.ArrayBlockingQueue<LearnedDoorProof9310.Trial>(2048)
    @Volatile private var recordLoad9310 = "NOT_LOADED"
    @Volatile private var recordWritten9310 = 0L
    private val recordOfferDropped9310 = AtomicLong()
    private const val RECORD_FILE_9310 = "learned_door_trials_9310.json"

    private fun recordMode9310(): String = when {
        FdgGate8365.shadowOnly8393() -> "SHADOW"
        FdgGate8365.paperContext8393() == true || !com.lifecyclebot.engine.RuntimeModeAuthority.isLive() -> "PAPER"
        else -> "LIVE"
    }

    internal fun currentRecordMode9325(): String = recordMode9310()

    // BEGIN LIQUIDITY_PATH_CONTEXT_9467 — retained in the existing distinct-mint proof book.
    internal const val LIQUIDITY_DOOR_9467 = "LANE_LIQ_BAND_PATH_LOSING_9467"
    private const val LIQUIDITY_SETUP_SCOPE_9467 = "|LIQ9467_"

    // Immutable model identities, not observations or another authority store. Construct/hash only once.
    private val liquidityRecipes9467 by lazy {
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LEARNED_LIQ_LANES_9467.associateWith { lane ->
            val d = LaneGrade9077.DESIGNS_9077.getValue(lane)
            "LANE_NET9274_V9467|${PathCompletion9308.BASIS}|PRINT_DELAY5000|VAULT_DELAY0|ENTRY60000|" +
                "WITNESS${PathCompletion9308.HORIZON_WITNESS_MS}|VAULT_GAP${3L * VaultFollow9076.cadenceMs9076(d.holdMs)}|" +
                "TP${d.tp}|SL${d.sl}|HOLD${d.holdMs}|ARM${d.trailArm}|TRAIL${d.trail}|DEAD${d.deadMin}_${d.deadPct}|COST$LANE_COST_9274"
        }
    }
    /** Identity of the existing laneNet9274 model, not the 30-minute pump target or a realized fill. */
    internal fun liquidityRecipe9467(lane: String): String? = liquidityRecipes9467[lane]

    private fun liquidityRecipeId9467(recipe: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(recipe.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it.toInt() and 255) }

    private val liquidityRecipeIds9467 by lazy { liquidityRecipes9467.mapValues { liquidityRecipeId9467(it.value) } }

    /** Both sides share the full context. Old broad ADMITTED rows cannot certify this learned refusal. */
    internal fun liquidityKey9467(c: com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LearnedContext9467,
                                  nowMs: Long, actualMode: String, door: String = LIQUIDITY_DOOR_9467): LearnedDoorProof9310.Key? {
        if (door != LIQUIDITY_DOOR_9467 && door != LearnedDoorProof9310.ADMITTED) return null
        if (com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.learnedContextProblem9467(c, c.mint, c.lane,
                c.liquidityUsd, nowMs, actualMode) != null) return null
        val band = com.lifecyclebot.engine.LearnedLiquidityFloor8539.band(c.liquidityUsd)
        val scopedSetup = c.setup + LIQUIDITY_SETUP_SCOPE_9467 + c.market + "_" + band + "_" + liquidityRecipeIds9467.getValue(c.lane)
        return LearnedDoorProof9310.key(c.mode, c.lane, scopedSetup, door)
    }

    /** A future lane recipe must not label pending old-recipe trials with its changed exit. */
    internal fun liquidityRecipeCurrent9467(key: LearnedDoorProof9310.Key): Boolean {
        if (LIQUIDITY_SETUP_SCOPE_9467 !in key.setup) return true
        val recipeId = liquidityRecipeIds9467[key.lane] ?: return false
        return key.setup.substringAfterLast('_') == recipeId
    }

    internal fun liquidityBinds9467(c: com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LearnedContext9467,
                                    nowMs: Long): Boolean {
        val key = liquidityKey9467(c, nowMs, currentRecordMode9325()) ?: return false
        if (!live9256()) return false
        noteRecord9310(key, c.mint, c.evaluatedAtMs)
        val binds = recordReady9310() && recordProof9310.protects(key, nowMs, recordWritten9310)
        (if (binds) bound else stoodAside).computeIfAbsent(LIQUIDITY_DOOR_9467) { AtomicLong(0L) }.incrementAndGet()
        return binds
    }

    private val qualifiedLiquidityDetail9467 = Regex("\\$[0-9]+ band=L[1-5] qualified=LANE_PATH_9467")

    internal fun qualifiedLiquidityRefusal9467(reason: String?, lane: String?): Boolean {
        if (reason == null || lane !in com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LEARNED_LIQ_LANES_9467) return false
        // The DIP owner appends this exact reference-high basis to its native reason. It does not revoke path proof.
        val native = if (lane == "DIP_HUNTER") reason.removeSuffix(" basis=ROW_REF_8535") else reason
        val prefix = "LANE_LIQ_BAND_PROVEN_LOSING_8539_$lane: "
        return native.startsWith(prefix) && qualifiedLiquidityDetail9467.matches(native.removePrefix(prefix))
    }
    // END LIQUIDITY_PATH_CONTEXT_9467

    private fun recordSetup9310(mint: String, lane: String, at: Long): String? =
        com.lifecyclebot.engine.SpecialistBrainBridge7542.cachedSnapshot7650(mint, at)?.takeIf {
            it.mint == mint && at - it.evaluatedAtMs in 0L..5_000L
        }?.originalOpinions8522?.get(lane)?.firedSetup8535

    private fun recordKey9310(door: String, mint: String, lane: String, at: Long, setup: String? = null,
                              mode: String? = null): LearnedDoorProof9310.Key? =
        LearnedDoorProof9310.key(LearnedDoorProof9310.mode(mode, recordMode9310()), lane, setup ?: recordSetup9310(mint, lane, at), door)

    private fun noteRecord9310(key: LearnedDoorProof9310.Key?, mint: String, at: Long) {
        if (key == null || !live9256()) return
        val design = LaneGrade9077.DESIGNS_9077[key.lane] ?: return
        val trial = LearnedDoorProof9310.Trial(key, mint, at, at + 5_000L + design.holdMs + 2 * 60_000L)
        if (recordLoad9310 == "LOADED") recordProof9310.offer(trial)
        else if (!recordOffers9310.offer(trial)) recordOfferDropped9310.incrementAndGet()
        if (worker == null) start9256()
    }

    /** The existing background grader owns restore/write; a live decision never parses this history. */
    private fun loadRecord9310() {
        if (recordLoad9310 == "LOADED") return
        val file = file9256(RECORD_FILE_9310) ?: return
        try {
            if (file.exists() && !recordProof9310.restore(file.readText())) { recordLoad9310 = "LOAD_FAILED"; return }
            recordWritten9310 = recordProof9310.revision()
            recordLoad9310 = "LOADED"
            while (true) recordProof9310.offer(recordOffers9310.poll() ?: break)
        } catch (_: Exception) { recordLoad9310 = "LOAD_FAILED" }
    }

    private fun saveRecord9310() {
        if (recordLoad9310 != "LOADED" || recordProof9310.revision() <= recordWritten9310) return
        try {
            val file = file9256(RECORD_FILE_9310) ?: return
            val (revision, text) = recordProof9310.snapshot()
            val temp = File(file.parentFile, "$RECORD_FILE_9310.tmp")
            java.io.FileOutputStream(temp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
            if (temp.renameTo(file)) recordWritten9310 = revision else temp.delete()
        } catch (_: Exception) { /* preserve the preceding durable book; uncommitted outcomes cannot bind */ }
    }

    private fun recordReady9310(): Boolean = recordLoad9310 == "LOADED"

    private fun gradeRecords9310(nowMs: Long, laneNet: (String, String, Long) -> Double?) {
        loadRecord9310()
        if (recordLoad9310 != "LOADED") return
        while (true) recordProof9310.offer(recordOffers9310.poll() ?: break)
        for (trial in recordProof9310.due(nowMs)) {
            if (!liquidityRecipeCurrent9467(trial.key)) continue
            val net = try { laneNet(trial.key.lane, trial.mint, trial.at) } catch (_: Exception) { null }
            if (!recordProof9310.complete(trial, net, nowMs)) continue
            CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(trial.mint, trial.key.mode, trial.key.lane, trial.key.setup),
                trial.at, "LEARNED_DOOR_PATH", trial.key.door, nowMs, org.json.JSONObject()
                    .put("basis", LearnedDoorProof9310.BASIS).put("pathBasis", EdgeTruth9248.PATH_BASIS_9308)
                    .put("door", trial.key.door).put("modeledNet", net?.takeIf { it.isFinite() })
                    .put("completed", net != null).toString(), net))
        }
        // A full missing cohort must not freeze future learning. Expire the entire mode/lane/setup together,
        // only after every member's retry horizon; preserve unknown identities as unknown in permanent history.
        for (trial in recordProof9310.retireExpired(nowMs)) {
            CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(trial.mint, trial.key.mode, trial.key.lane, trial.key.setup),
                trial.at, "LEARNED_DOOR_WINDOW_EXPIRED", trial.key.door, nowMs, org.json.JSONObject()
                    .put("basis", LearnedDoorProof9310.BASIS).put("pathBasis", EdgeTruth9248.PATH_BASIS_9308)
                    .put("door", trial.key.door).put("completed", trial.net != null).put("retiredWholeContext", true)
                    .put("modeledNet", trial.net).toString(), trial.net))
        }
        saveRecord9310()
    }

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

    internal fun priorDoorWouldStandAside9290(reason: String): String? = door9256(reason)?.takeIf { standsAside9267(it) }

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
    private fun holderBindsForMint9286(key: String, mint: String, nowMs: Long): Boolean {
        note9256(mint,key,nowMs)
        bound.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        return true
    }

    /** Optional R13 forming-run exception only; never a prerequisite for a new mint's native or learned-pattern route. */
    private fun priorFormingException9286(mint: String, lane: String, reason: String, nowMs: Long): Boolean {
        if (reason.isBlank() || FdgGate8365.shadowOnly8393() || FdgGate8365.paperContext8393() == true ||
            !com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) return false
        val ts = com.lifecyclebot.engine.BotService.status.tokens[mint] ?: return false
        val snapshot = com.lifecyclebot.engine.SpecialistBrainBridge7542.cachedSnapshot7650(mint) ?: return false
        if (snapshot.mint != mint || nowMs - snapshot.evaluatedAtMs !in 0L..5_000L) return false
        val setup = snapshot.originalOpinions8522[lane]?.firedSetup8535?.takeIf { it.isNotBlank() } ?: return false
        val price = TokenFacts.priceFact(ts)?.takeIf { nowMs - it.observedAtMs in 0L..5_000L } ?: return false
        val prior = CoinGrades9286.prior(CoinGrades9286.Key(mint,"LIVE",lane,setup),nowMs) ?: return false
        if (prior.net == null || prior.net <= 0.0) return false
        val data = org.json.JSONObject(prior.payload)
        return data.optJSONArray("clearedDoors")?.let { a -> (0 until a.length()).any { a.optString(it) == reason } } == true &&
            com.lifecyclebot.engine.cortex.CortexCombiner9122.comparable(data,price.value,ts.lastLiquidityUsd,ts.lastMcap)
    }

    /**
     * BotService's lane door and the desk snapshot: a lane's refusal [reason] stands aside for [mint] on its own record.
     * Superseded by V5.0.9272: every adaptable lane refusal, not only the two floors (was FLUID_FLOORS_9270 matched in [reason]).
     */
    fun floorAside9270(reason: String?, mint: String, lane: String?, nowMs: Long = System.currentTimeMillis(),
                        setup: String? = null, mode: String? = null): Boolean =
        !qualifiedLiquidityRefusal9467(reason, lane) && nativeAside9272(reason, mint, lane, nowMs, setup, mode)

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
    private fun nativeAside9272(reason: String?, mint: String, lane: String?, nowMs: Long = System.currentTimeMillis(),
                                setup: String? = null, mode: String? = null): Boolean {
        if (mint.length !in 32..44 || !live9256()) return false
        val key = nativeKey9272(reason, lane) ?: return false
        return laneAside9274(key, mint, nowMs, setup, mode)   // superseded by V5.0.9274 — graded on the lane's own design; was !fluidBinds9270(key, mint, MIN_N_POINT_9267, nowMs)
    }

    // ── V5.0.9274 §EACH_LANE_IS_GRADED_ON_ITS_OWN_DESIGN — owner, 5 Dec 13:22: "its not meant to grade every thing like pumpfun
    //    tho .... solana is an entire ecosystem". 9271 / 9272 graded every lane's refusals on one pump.fun unit (stop 15 /
    //    trail 15 from +25 / 30 min), so a BLUECHIP refusal was scored as a 30-minute launch scalp. Each lane is now graded on
    //    its own design (LaneGrade9077.DESIGNS_9077: its trader class's TP, SL, trail, dead-check and hold — BLUECHIP 8 h,
    //    DIP_HUNTER 6 h, CORE 2 h, MANIPULATED 4 min ...) on the coin's own path wherever it trades: its pump.fun prints while
    //    the hold sits inside the recorded launch hour, else its on-chain follow (VaultFollow9076, curve or pool vaults, three
    //    cadences the longest gap). Refused coins are compared with the SAME lane's admitted coins (L9274:ADMITTED@<lane>),
    //    not one pooled admitted side. A lane refusal stands aside only while its refused coins made money on the lane's own
    //    design by at least one standard error (n50+) and did at least as well as that lane's admitted coins.
    //    The same 20 Nov - 5 Dec history, re-graded on each lane's design over the 10 s launch bars (`ci/lane_design_bars_9274.py`,
    //    10 s fill delay on stops, 3.2 % cost): every lane's passed coins lose (EXPRESS -12.17, SHITCOIN -9.84, MOONSHOT -5.69,
    //    CORE -11.76, PROJECT_SNIPER -13.58) and no refusal's refused coins made money (MOONSHOT liquidity floor +0.70 +- 7.41:
    //    noise). So on install no lane refusal opens; each opens when the phone's own coins, graded on its lane's design across
    //    every venue it follows, earn it. The 9271 / 9272 pump-unit seeds stay in the source and are no longer loaded. ──
    internal const val LANE_PREFIX_9274 = "L9274:"
    internal const val LANE_COST_9274 = 3.0
    private const val LANE_PENDING_FILE_9274 = "per_coin_truth_pending_9274.txt"
    internal val SEEDS_9274: Map<String, Triple<Long, Double, Double>> = mapOf(
        "L9274:NATIVE_MCAP_TOO_LOW@BLUECHIP" to Triple(4069L, -51623.6806, 3975517.6259),   // -12.69 (halves -11.70 / -13.67)
        "L9274:NATIVE_TREASURY_LIQ_FLOOR@CASHGEN" to Triple(1554L, -21445.2219, 1271644.2010),   // -13.80 (halves -13.37 / -14.23)
        "L9274:NATIVE_CORE_NO_NAMED_SETUP@CORE" to Triple(649L, -8495.0664, 622485.8482),   // -13.09 (halves -11.88 / -14.30)
        "L9274:NATIVE_CORE_OWN_ENSEMBLE_BELOW@CORE" to Triple(1009L, -11937.4446, 750708.7131),   // -11.83 (halves -11.95 / -11.71)
        "L9274:NATIVE_CORE_YIELD_CLEAR_SPECIALIST@CORE" to Triple(2257L, -29962.0253, 1962340.4689),   // -13.28 (halves -12.61 / -13.94)
        "L9274:ADMITTED@CORE" to Triple(1872L, -22023.2354, 1474196.3877),   // -11.76 (halves -10.80 / -12.73)
        "L9274:NATIVE_NATIVE_AGE_BELOW_MIN@CYCLIC" to Triple(156L, -1348.1571, 79399.4953),   // -8.64 (halves -7.76 / -9.52)
        "L9274:NATIVE_DIP_STATIC_MCAP_LOW@DIP_HUNTER" to Triple(2087L, -31934.4618, 2170000.7461),   // -15.30 (halves -13.48 / -17.12)
        "L9274:NATIVE_DIP_STATIC_TOO_YOUNG@DIP_HUNTER" to Triple(163L, -1056.2850, 119577.6432),   // -6.48 (halves -9.75 / -3.25)
        "L9274:NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS" to Triple(99L, -642.6113, 104443.4318),   // -6.49 (halves -6.40 / -6.58)
        "L9274:NATIVE_NO_CONTINUATION@EXPRESS" to Triple(803L, -7196.4340, 620842.5049),   // -8.96 (halves -8.96 / -8.97)
        "L9274:NATIVE_WEAK_BUYS@EXPRESS" to Triple(697L, -8426.1943, 620989.2139),   // -12.09 (halves -10.57 / -13.61)
        "L9274:ADMITTED@EXPRESS" to Triple(4356L, -53018.9510, 4756118.0192),   // -12.17 (halves -10.98 / -13.36)
        "L9274:NATIVE_LANE_LIQ_BELOW_FLOOR@MANIPULATED" to Triple(92L, -1273.6643, 102269.0615),   // -13.84 (halves -13.96 / -13.73)
        "L9274:NATIVE_MCAP_TOO_LOW@MANIPULATED" to Triple(65L, -495.9572, 32807.8994),   // -7.63 (halves -8.19 / -7.09)
        "L9274:NATIVE_TOKEN_TOO_OLD@MANIPULATED" to Triple(754L, -5502.3717, 320443.0082),   // -7.30 (halves -7.33 / -7.26)
        "L9274:NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT" to Triple(81L, 56.5765, 359925.2152),   // +0.70 (halves +2.62 / -1.18)
        "L9274:NATIVE_NEAR_HIGH@MOONSHOT" to Triple(1056L, -3532.8107, 13636549.3226),   // -3.35 (halves -2.00 / -4.69)
        "L9274:NATIVE_SCORE@MOONSHOT" to Triple(1881L, -8843.9258, 30680095.6550),   // -4.70 (halves -6.94 / -2.47)
        "L9274:ADMITTED@MOONSHOT" to Triple(2797L, -15909.0418, 18563782.6992),   // -5.69 (halves -5.90 / -5.48)
        "L9274:NATIVE_PREIGNITION_FLOW_NOT_PROVEN@PROJECT_SNIPER" to Triple(574L, -7770.6881, 609413.6189),   // -13.54 (halves -14.36 / -12.72)
        "L9274:NATIVE_SNIPER_TERMINAL@PROJECT_SNIPER" to Triple(998L, -13211.8019, 982561.6149),   // -13.24 (halves -12.15 / -14.33)
        "L9274:ADMITTED@PROJECT_SNIPER" to Triple(313L, -4251.7639, 377218.3159),   // -13.58 (halves -14.30 / -12.87)
        "L9274:NATIVE_LANE_LIQ_BAND_PROVEN@QUALITY" to Triple(112L, -902.8439, 105714.1413),   // -8.06 (halves -11.08 / -5.04)
        "L9274:NATIVE_MCAP_TOO_LOW@QUALITY" to Triple(4569L, -58199.2650, 4578252.8045),   // -12.74 (halves -11.63 / -13.85)
        "L9274:NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN" to Triple(93L, -1127.6480, 110852.7393),   // -12.13 (halves -13.11 / -11.17)
        "L9274:NATIVE_THRESHOLD_FAIL_SCORE@SHITCOIN" to Triple(3681L, -47014.3524, 3640041.9125),   // -12.77 (halves -12.35 / -13.20)
        "L9274:ADMITTED@SHITCOIN" to Triple(2291L, -22542.9594, 1939107.8009),   // -9.84 (halves -10.27 / -9.41)
    )

    /** Pure: the lane's admitted side key. */
    internal fun laneAdmittedKey9274(lane: String): String = "${LANE_PREFIX_9274}ADMITTED@${lane.trim().uppercase()}"

    /**
     * Pure (V5.0.9274): a lane refusal stands aside only while its refused coins made money on the lane's own design by one
     * standard error (n[MIN_N_POINT_9267]+) and did at least as well as that lane's admitted coins (when it has n50 of them).
     */
    internal fun laneAsidePure9274(refused: EdgeTruth9248.Side9248?, laneAdmitted: EdgeTruth9248.Side9248?): Boolean {
        if (refused == null || refused.n < MIN_N_POINT_9267) return false
        val se = Math.sqrt(refused.variance() / refused.n)
        if (!se.isFinite() || refused.mean() - se <= 0.0) return false
        return laneAdmitted == null || laneAdmitted.n < MIN_N_POINT_9267 || refused.mean() >= laneAdmitted.mean()
    }

    /**
     * Pure (V5.0.9274): lane [lane]'s own design walked over a coin's [path] (time, USD) from a decision at [atMs], net of
     * [LANE_COST_9274]. [fromPrints]: pump.fun prints — entry the first print 5 s+ after the decision. A completed exit
     * needs witnessed path coverage; no invented future print can close a short tape. For the on-chain follow, three
     * cadences remain the longest gap.
     * Null when the lane has no design or the path cannot carry the hold.
     */
    internal fun laneNet9274(lane: String, path: List<Pair<Long, Double>>, atMs: Long, fromPrints: Boolean): Double? {
        val d = LaneGrade9077.DESIGNS_9077[lane.trim().uppercase()] ?: return null
        val from = atMs + if (fromPrints) 5_000L else 0L
        val until = from + d.holdMs + 2 * 60_000L
        val pts = ArrayList<Pair<Long, Double>>(path.size)
        for (q in path) if (q.first in from..until) {
            pts.add(q)
        }
        if (pts.isEmpty()) return null
        // The grader validates the causal prefix. An invalid or ambiguous later
        // observation cannot erase an independently witnessed earlier exit.
        // superseded by V5.0.9308: do not append (until, lastPrice); that manufactured completion from a single print.
        val gap = if (fromPrints) Long.MAX_VALUE else 3L * VaultFollow9076.cadenceMs9076(d.holdMs)
        return LaneGrade9077.grade9077(d, pts, from, until, LANE_COST_9274, gap)?.net
    }

    /** A coin's lane grade on the phone: its launch prints while the hold sits inside the recorded launch hour, else its follow. */
    private fun laneGradeLive9274(lane: String, mint: String, atMs: Long): Double? {
        val d = LaneGrade9077.DESIGNS_9077[lane] ?: return null
        val until = atMs + 5_000L + d.holdMs + 2 * 60_000L
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, atMs) } catch (_: Throwable) { null }
        if (born != null && atMs >= born && until <= born + 3_600_000L) {
            val prints = try { LaunchHour8628.prints9248(mint, atMs, until) } catch (_: Throwable) { null }
            if (!prints.isNullOrEmpty()) laneNet9274(lane, prints, atMs, true)?.let { return it }
        }
        val vault = try { VaultFollow9076.points9077(mint) } catch (_: Throwable) { null } ?: return null
        return laneNet9274(lane, vault, atMs, false)?.also { vaultGraded9273.incrementAndGet() }
    }

    /** Lane refusal [key] (nativeKey9272) for [mint]: filed to be graded on its lane's design; stands aside on that record. */
    private fun laneAside9274(key: String, mint: String, nowMs: Long, setup: String? = null, mode: String? = null): Boolean {
        val lane = key.substringAfterLast('@')
        val lk = LANE_PREFIX_9274 + key
        noteLane9274(mint, lk, lane, nowMs)
        load9256()
        val context = recordKey9310(key, mint, lane, nowMs, setup, mode)
        noteRecord9310(context, mint, nowMs)
        // A qualified pattern can transfer to a new mint. No historical return relaxes a hard native role or safety rule.
        val aside = context != null && recordReady9310() && recordProof9310.allowsNativeFloor(context, nowMs, recordWritten9310)
        (if (aside) stoodAside else bound).computeIfAbsent(lk) { AtomicLong(0L) }.incrementAndGet()
        return aside
    }

    /** CandidateAdmission8136: lane [lane] admitted [mint] — the side that lane's refusals are graded against. */
    fun noteLaneAdmitted9274(mint: String, lane: String?, nowMs: Long = System.currentTimeMillis(),
                             setup: String? = null, mode: String? = null,
                             liquidityContext9467: com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LearnedContext9467? = null) {
        if (!live9256() || lane.isNullOrBlank()) return
        val l = lane.trim().uppercase()
        noteLane9274(mint, laneAdmittedKey9274(l), l, nowMs)
        noteRecord9310(recordKey9310(LearnedDoorProof9310.ADMITTED, mint, l, nowMs, setup, mode), mint, nowMs)
        // Add only the same current admitted decision to the scoped comparison. Ordinary admissions above
        // remain unchanged; another mint, setup, mode, market or observation contributes no scoped proof.
        liquidityContext9467?.takeIf { it.mint == mint && it.lane == l && it.setup == setup && it.mode == mode }
            ?.let { liquidityKey9467(it, nowMs, currentRecordMode9325(), LearnedDoorProof9310.ADMITTED) }
            ?.let { noteRecord9310(it, mint, nowMs) }
    }

    /** PreTradeHardGate: does a refusing holder reading bind for [mint]? (No app, or no band: yes.) */
    fun holderBinds9270(top10Pct: Double, singlePct: Double, singleLimit: Double, top10Limit: Double, mint: String,
                        nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!live9256() || mint.length !in 32..44) return true
        val band = holderBand9270(top10Pct, singlePct, singleLimit, top10Limit) ?: return true
        return holderBindsForMint9286(band, mint, nowMs)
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
    fun binds9256(reason: String, mint: String, lane: String, nowMs: Long = System.currentTimeMillis(),
                  setup: String? = null, mode: String? = null): Boolean =
        bindingState9527(reason, mint, lane, nowMs, setup, mode).binds

    /** Same proof and side effects as binds9256; an enum keeps the actual absence reason without allocating per read. */
    internal fun bindingState9527(reason: String, mint: String, lane: String, nowMs: Long,
                                  setup: String? = null, mode: String? = null): SpentMove9526.Proof9527 {
        val door = door9256(reason) ?: return SpentMove9526.Proof9527.NOT_RECORD_DOOR
        if (!live9256()) return SpentMove9526.Proof9527.NO_APP
        note9256(mint, door, nowMs)
        val context = recordKey9310(door, mint, lane, nowMs, setup, mode)
        noteRecord9310(context, mint, nowMs)
        // Only comparable, complete, identity-bearing lane/setup trials can certify a learned refusal.
        // Missing/corrupt/legacy evidence is advisory; it is not an additional first-mint buy requirement.
        val binds = context != null && recordReady9310() && recordProof9310.protects(context, nowMs, recordWritten9310)
        // V5.0.9708 (R194): a pooled record has proven the door, and it still refuses nothing; the coin is filed and graded.
        val pooledOnly9708 = binds && pooledRecordOnly9708 && pooledRecordDoor9708(door)
        val bindsNow9708 = binds && !pooledOnly9708
        if (pooledOnly9708) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("POOLED_RECORD_ONLY_9708_${door.substringBefore("@CTX9325:")}") } catch (_: Throwable) {}
        (if (bindsNow9708) bound else stoodAside).computeIfAbsent(door) { AtomicLong(0L) }.incrementAndGet()
        if (!bindsNow9708) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PER_COIN_TRUTH_STOOD_ASIDE_9256_$door") } catch (_: Throwable) {}
        return when {
            bindsNow9708 -> SpentMove9526.Proof9527.CERTIFIED
            context == null -> SpentMove9526.Proof9527.MISSING_CONTEXT
            else -> SpentMove9526.Proof9527.LIVE_UNGRADED
        }
    }

    /** Read-only composition check. A generic positive exemption cannot erase an actually certified negative. */
    fun certified9325(reason: String?, mint: String, lane: String, nowMs: Long,
                      setup: String? = null, mode: String? = null): Boolean {
        val door = door9256(reason) ?: return false
        if (pooledRecordOnly9708 && pooledRecordDoor9708(door)) return false   // V5.0.9708 (R194): a pooled record certifies no refusal
        if (!live9256() || !recordReady9310()) return false
        val context = recordKey9310(door, mint, lane, nowMs, setup, mode) ?: return false
        return recordProof9310.protects(context, nowMs, recordWritten9310)
    }

    /** A record door's refusal at [reason] stands aside for this coin (the inverse of [binds9256]); null / blank: false. */
    fun asideAt9256(reason: String?, mint: String, lane: String, nowMs: Long = System.currentTimeMillis(),
                    setup: String? = null, mode: String? = null): Boolean =
        !reason.isNullOrBlank() && !binds9256(reason, mint, lane, nowMs, setup, mode)

    /** The admission admitted [mint]: filed as the side every record door is graded against. */
    fun noteAdmitted9256(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (!live9256()) return
        note9256(mint, ADMITTED_9256, nowMs)
    }

    /** V5.0.9257 — a coin passed under an exemption on trial ([door]): filed to be played on its own prints. */
    fun notePassed9257(mint: String, door: String, nowMs: Long = System.currentTimeMillis(),
                       lane: String? = null, setup: String? = null, mode: String? = null) {
        if (!live9256()) return
        note9256(mint, door, nowMs)
        if (lane != null) door9256(door)?.let {
            noteRecord9310(recordKey9310(it, mint, lane, nowMs, setup, mode), mint, nowMs)
        }
    }

    /** Pure (V5.0.9257): did the passed coins pay on their own prints — n >= 100 and mean - 2 SE > 0 (net of the 3 % cost)? */
    internal fun passProvenPure9257(s: EdgeTruth9248.Side9248?): Boolean {
        if (s == null || s.n < 100L) return false
        val se = Math.sqrt(s.variance() / s.n)
        return se.isFinite() && s.mean() - 2.0 * se > 0.0
    }

    /** R13: only this lane's unique PAPER passes can establish its forming-run trial. */
    private val formingProof9302 = FormingRunProof9302()
    private val formingIo9302 = Any()
    private const val FORMING_FILE_9302 = "forming_run_proof_9302.txt" // original evidence remains untouched
    private const val FORMING_FILE_9308 = "forming_run_proof_9308.txt"
    @Volatile private var formingLoaded9302 = false
    @Volatile private var formingLoadFailure9308: String? = null
    private val formingWritten9302 = AtomicLong(0L)
    private val formingWriteQueued9302 = java.util.concurrent.atomic.AtomicBoolean(false)
    // At most one coalesced write is queued/running; no decision thread performs file writes.
    private val formingWriter9302 by lazy {
        com.lifecyclebot.util.SharedClock9730.lane("forming-proof-writer-9302")
    }

    internal fun noteFormingPass9302(mint: String, lane: String, nowMs: Long, paper: Boolean) {
        load9256()
        if (!loadForming9302()) { if (worker == null) start9256(); return }
        if (!formingProof9302.offer(mint, lane, nowMs, paper)) return
        // V5.0.9845 (R304): a member is followed on chain to its horizon, so its grade does not hang on the tape staying in memory
        try { VaultFollow9076.follow9076(mint, lane, nowMs) } catch (_: Throwable) {}
        queueFormingWrite9302()
        if (worker == null) start9256()
    }

    /**
     * V5.0.9526 — a forming coin that LIVE refused at the chase rule joins R13's trial as a shadow member (LiveEdgeGate7877.
     * formingRunTrial9302): one first decision per full mint and lane, exactly like a paper pass, never bought on this call.
     * Returns whether a new member was enrolled.
     */
    internal fun noteFormingShadow9526(mint: String, lane: String, nowMs: Long): Boolean {
        load9256()
        if (!loadForming9302()) { if (worker == null) start9256(); return false }
        if (!formingProof9302.offer(mint, lane, nowMs, true)) return false
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FORMING_RUN_SHADOW_ENROLLED_9526_$lane") } catch (_: Throwable) {}
        try { VaultFollow9076.follow9076(mint, lane, nowMs) } catch (_: Throwable) {}   // V5.0.9845 (R304)
        queueFormingWrite9302()
        if (worker == null) start9256()
        return true
    }

    /** Keep a valid exact-mint legacy clearance; otherwise R13 consumes the trial it actually produces. */
    fun passProven9257(door: String, mint: String, lane: String, nowMs: Long): Boolean {
        if (door != FormingRunProof9302.DOOR || lane !in FormingRunProof9302.LANES ||
            !FormingRunProof9302.fullMint(mint) || nowMs <= 0L) return false
        load9256()
        loadForming9302()
        if (formingTrialProven9302(lane, nowMs)) return true
        return live9256() && priorFormingException9286(mint, lane, door, nowMs)
    }

    private fun formingTrialProven9302(lane: String, nowMs: Long): Boolean {
        if (!formingLoaded9302) return false
        val e = formingProof9302.evidence(lane, nowMs)
        return e.unresolvedMatured == 0 && (!live9256() || e.revision <= formingWritten9302.get()) && passProvenPure9257(e.side)
    }

    internal data class FormingLaneDiagnostics9302(
        val lane: String, val n: Long, val meanNetPct: Double?, val lowerBoundNetPct: Double?,
        val pending: Int, val missing: Int, val unresolvedMatured: Int,
        val latestObservedAtMs: Long?, val nextMaturityAtMs: Long?, val evidenceRevision: Long,
        val statisticallyProven: Boolean, val durable: Boolean, val proven: Boolean,
        val legacyAwaitingReplay: Int = 0,
    )

    internal data class FormingDiagnostics9302(
        val sampledAtMs: Long, val loaded: Boolean, val bookRevision: Long, val writtenRevision: Long,
        val writePending: Boolean, val writeQueuedOrRunning: Boolean, val lanes: List<FormingLaneDiagnostics9302>,
        val state: String = if (loaded) "LOADED" else "NOT_LOADED", val loadFailure: String? = null,
        val entries: Int? = null, val capacity: Int = 20_000, val capacityRefusals: Long = 0L,
        val pathBasis: String = EdgeTruth9248.PATH_BASIS_9308,
    )

    /**
     * Read only: never loads a file, starts a worker, grades a path or queues a write. The existing book monitor keeps
     * all three lane reads on one book revision. Warm evidence is reused; cold/expired evidence scans at most the
     * existing global book of at most 20,000 identities without copying any entries or paths. JSON/text formatting happens outside
     * this lock. A concurrent writer can advance after the atomic written-revision read; this sample then conservatively
     * reports the earlier durable state. A queued writer and an outstanding revision are deliberately separate facts.
     */
    internal fun formingDiagnostics9302(nowMs: Long = System.currentTimeMillis()): FormingDiagnostics9302 =
        synchronized(formingProof9302) {
            val ready = formingLoaded9302
            val revision = formingProof9302.revision()
            val written = formingWritten9302.get()
            val queued = formingWriteQueued9302.get()
            val lanes = if (!ready) emptyList() else FormingRunProof9302.LANES.sorted().map { lane ->
                val e = formingProof9302.evidence(lane, nowMs)
                val mean = e.side.mean()
                val se = Math.sqrt(e.side.variance() / e.side.n)
                val lower = (mean - 2.0 * se).takeIf { se.isFinite() && it.isFinite() }
                val statistical = passProvenPure9257(e.side)
                val durable = e.revision <= written
                FormingLaneDiagnostics9302(lane, e.side.n, mean.takeIf { it.isFinite() }, lower,
                    e.pending, e.missing, e.unresolvedMatured,
                    e.latestObservedMs.takeIf { it > 0L }, e.nextMaturityMs.takeIf { it != Long.MAX_VALUE },
                    e.revision, statistical, durable, e.unresolvedMatured == 0 && durable && statistical, e.legacyAwaitingReplay)
            }
            val book = formingProof9302.diagnostics9308()
            val failure = formingLoadFailure9308
            FormingDiagnostics9302(nowMs, ready, revision, written, revision > written, queued, lanes,
                if (ready) "LOADED" else if (failure != null) "LOAD_FAILED" else "NOT_LOADED", failure,
                book.entries.takeIf { ready }, book.capacity, book.capacityRefusals)
        }

    /** Fixed three-lane status; its report caller must keep this separate from the clipped pooled-door summary. */
    internal fun formingStatusLine9302(snapshot: FormingDiagnostics9302): String {
        if (!snapshot.loaded) return "formingRunProof9302[sampledAtMs=${snapshot.sampledAtMs} state=${snapshot.state} loadFailure=${snapshot.loadFailure ?: "-"} legacyPooledAuthority=false]"
        fun number(value: Double?) = value?.let { String.format(java.util.Locale.ROOT, "%.6g", it) } ?: "unknown"
        val lanes = snapshot.lanes.joinToString(" ") { lane ->
            "${lane.lane}{n=${lane.n} meanNetPct=${number(lane.meanNetPct)} lower2SE=${number(lane.lowerBoundNetPct)} " +
                "pending=${lane.pending} missing=${lane.missing} unresolvedMatured=${lane.unresolvedMatured} legacyAwaitingReplay=${lane.legacyAwaitingReplay} " +
                "evidenceRevision=${lane.evidenceRevision} statisticsPass=${lane.statisticallyProven} durable=${lane.durable} proven=${lane.proven}}"
        }
        return "formingRunProof9302[sampledAtMs=${snapshot.sampledAtMs} state=LOADED bookRevision=${snapshot.bookRevision} " +
            "writtenRevision=${snapshot.writtenRevision} writePending=${snapshot.writePending} writeQueuedOrRunning=${snapshot.writeQueuedOrRunning} " +
            "entries=${snapshot.entries}/${snapshot.capacity} capacityRefusals=${snapshot.capacityRefusals} pathBasis=${snapshot.pathBasis} " +
            "legacyPooledAuthority=false $lanes modelCostPct=3 currentExecutableCostStillBinds=true]"
    }

    internal fun formingStatusLine9302(nowMs: Long = System.currentTimeMillis()): String =
        formingStatusLine9302(formingDiagnostics9302(nowMs))

    private fun formingFile9302(name: String = FORMING_FILE_9308): File? = try {
        com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, name) }
    } catch (_: Throwable) { null }

    /** A failed load is unknown, never a new empty trial. Only the background grade tick retries failed I/O. */
    private fun loadForming9302(retryFailed: Boolean = false): Boolean {
        if (formingLoaded9302) return true
        if (formingLoadFailure9308 != null && !retryFailed) return false
        synchronized(formingIo9302) {
            if (formingLoaded9302) return true
            if (formingLoadFailure9308 != null && !retryFailed) return false
            val current = formingFile9302() ?: return false
            try {
                val source = if (current.exists()) current else formingFile9302(FORMING_FILE_9302)?.takeIf { it.exists() }
                if (source != null && !formingProof9302.restore(source.readText())) {
                    formingLoadFailure9308 = "INVALID_SNAPSHOT"
                    return false
                }
                formingLoadFailure9308 = null
                formingLoaded9302 = true
            } catch (_: Throwable) {
                formingLoadFailure9308 = "READ_FAILED"
                return false
            }
        }
        // Legacy import retains identities and old outcomes but must persist the new path-basis snapshot separately.
        queueFormingWrite9302()
        return true
    }

    private fun queueFormingWrite9302() {
        if (!formingLoaded9302 || !live9256() || formingProof9302.revision() <= formingWritten9302.get() ||
            !formingWriteQueued9302.compareAndSet(false, true)) return
        try {
            formingWriter9302.schedule({
                var saved = false
                try {
                    val f = formingFile9302()
                    if (f != null && formingLoaded9302) {
                        val (revision, body) = formingProof9302.snapshot()
                        val temp = File(f.parentFile, "$FORMING_FILE_9308.tmp")
                        java.io.FileOutputStream(temp).use { out -> out.write(body.toByteArray(Charsets.UTF_8)); out.fd.sync() }
                        if (temp.renameTo(f)) { formingWritten9302.set(revision); saved = true } else temp.delete()
                    }
                } catch (_: Throwable) {
                    // A failed write leaves proof ineligible; the next enrollment or grade tick retries it.
                } finally {
                    formingWriteQueued9302.set(false)
                    if (saved) queueFormingWrite9302()
                }
            }, 250L, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { formingWriteQueued9302.set(false) }
    }

    private fun gradeForming9302(nowMs: Long, prints: (String, Long, Long) -> List<Pair<Long, Double>>?) {
        if (!loadForming9302(retryFailed = true)) return
        formingProof9302.dueForGrading9308(nowMs).forEach { p ->
            val end = EdgeTruth9248.pathEnd9308(p.atMs)
            val path = try { prints(p.mint, p.atMs, end) } catch (_: Throwable) { null }
            val net = path?.takeIf { it.isNotEmpty() && it.all { tick -> tick.first in p.atMs..minOf(nowMs, end) } &&
                it.indices.all { i -> i == 0 || it[i - 1].first <= it[i].first } }
                ?.let { EdgeTruth9248.managedNet9248(it, p.atMs, requireCompleteHorizon = true) }
            formingProof9302.complete(p, net, nowMs)
        }
        queueFormingWrite9302()
    }

    // ── the coins waiting for their path ──
    private class Pending9256(val mint: String, val door: String, val atMs: Long, val lane: String? = null) {   // V5.0.9274 — lane: graded on its design
        val dueMs: Long get() = lane?.let { LaneGrade9077.DESIGNS_9077[it] }?.let { atMs + 5_000L + it.holdMs + 2 * 60_000L }
            ?: (atMs + HORIZON_MS_9256 + 60_000L)
    }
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

    /** V5.0.9274 — file [mint] under lane key [key], graded on [lane]'s own design once its hold has passed (once per hold). */
    private fun noteLane9274(mint: String, key: String, lane: String, nowMs: Long) {
        if (mint.length !in 32..44) return
        val d = LaneGrade9077.DESIGNS_9077[lane] ?: run { noDesign9274.incrementAndGet(); return }
        val dk = "$mint|$key"
        val last = lastByKey[dk]
        if (last != null && nowMs - last < maxOf(DEDUPE_MS_9256, d.holdMs)) return
        lastByKey[dk] = nowMs
        if (pendingN.get() >= PENDING_CAP_9256) return
        pending.add(Pending9256(mint, key, nowMs, lane)); pendingN.incrementAndGet(); recorded.incrementAndGet()
        if (worker == null) start9256()
    }
    private val noDesign9274 = AtomicLong(0L)
    private val laneGraded9274 = AtomicLong(0L)

    /**
     * V5.0.9273 — the coin's path for grading: its pump.fun prints (LaunchHour8628) where the phone recorded them, else the
     * on-chain follow every decided coin gets for 24 h (VaultFollow9076: curve or pool vaults, 30 s cadence in the first hour),
     * at three points or more. Established coins (BLUECHIP, QUALITY, TREASURY, CASHGEN, DIP_HUNTER) have no pump.fun prints, so
     * until 9273 their refusals could never be graded on the phone.
     */
    internal class ObservedPath9320(
        private val points: List<Pair<Long, Double>>,
        val source9320: String,
        val denomination9320: String,
        val tapeState9320: String,
    ) : List<Pair<Long, Double>> by points

    /**
     * A short tape does not prove that the independently observed follow has no outcome. Keep a completed tape exit,
     * invalid evidence and ambiguous ordering as recorded. Only missing entry/unfinished coverage may use a separately
     * completed follow; its return's sign never selects the source. The two price denominations must never be joined.
     * The List-compatible wrapper carries the chosen basis to existing export consumers without a second price cache.
     */
    internal fun pathChoice9320(
        fromMs: Long, toMs: Long, prints: List<Pair<Long, Double>>?,
        vaultRead: () -> List<Pair<Long, Double>>?,
        solUsd: Double = Double.NaN,   // NaN keeps the legacy USD follow; production passes the SOL/USD rate so every path is SOL_PER_TOKEN
    ): ObservedPath9320? {
        if (fromMs < 0L || toMs <= fromMs || fromMs > Long.MAX_VALUE - 3_600_000L) return null
        val hasTape = !prints.isNullOrEmpty()
        val tapeReplay = if (hasTape) EdgeTruth9248.replay9308(prints!!, fromMs) else null
        val tapeState = when {
            !hasTape -> "NO_TAPE"
            tapeReplay != null -> tapeReplay.status
            !PathCompletion9308.ordered(prints!!) || prints.any { !it.second.isFinite() || it.second <= 0.0 } -> "INVALID_TAPE"
            else -> "NO_ENTRY"
        }
        fun tape() = prints?.takeIf { it.isNotEmpty() }?.let {
            ObservedPath9320(it, "LAUNCH_HOUR_8628", "SOL_PER_TOKEN", tapeState)
        }
        if (hasTape && (tapeReplay?.completedNet != null ||
                tapeState != "NO_ENTRY" && tapeState != "OPEN" && tapeState != "STALE_HORIZON")) return tape()
        val raw = try { vaultRead() } catch (_: Throwable) { null } ?: return tape()
        val vault = raw.filter { it.first in fromMs..toMs }
        if (vault.size < 3) return tape()
        // Let the replay validate the causal prefix. A bad quote after an independently witnessed exit cannot erase it.
        val replay = EdgeTruth9248.replay9308(vault, fromMs)
        // This bound is for overriding an existing unfinished tape only; it is not the follow's variable-age cadence.
        if (hasTape && (replay?.completedNet == null || replay.maxGapMs > 90_000L)) return tape()
        if (solUsd.isNaN()) return ObservedPath9320(vault, "VAULT_FOLLOW_9076", "USD_PER_TOKEN", tapeState)
        val sol = PathCompletion9308.toSolPerToken(vault, "USD_PER_TOKEN", solUsd) ?: return tape()
        return ObservedPath9320(sol, "VAULT_FOLLOW_9076", PathCompletion9308.UNIT, tapeState)
    }

    /** Collapsed chain times (gap 0) on a >= 10 print launch-hour row are re-read from the tape's receipt times, not aborted as AMBIGUOUS_TIME. */
    private fun restampCollapsed9308(mint: String, fromMs: Long, prints: List<Pair<Long, Double>>): List<Pair<Long, Double>>? {
        if (prints.size < PathCompletion9308.MIN_PRINTS_FOR_RESTAMP || prints.map { it.first }.distinct().size != 1) return null
        val hist = try { LaunchHour8628.history9257(mint, fromMs, prints.size) } catch (_: Throwable) { null } ?: return null
        return PathCompletion9308.restampFromReceipts(prints, hist.map { it.recvMs })
    }

    internal fun pathOf9273(mint: String, fromMs: Long, toMs: Long): List<Pair<Long, Double>>? {
        val raw = try { LaunchHour8628.prints9248(mint, fromMs, toMs) } catch (_: Throwable) { null }
        val prints = raw?.let { restampCollapsed9308(mint, fromMs, it) } ?: raw
        val solUsd = try { com.lifecyclebot.engine.WalletManager.labelSolPrice8580() } catch (_: Throwable) { 0.0 }
        return pathChoice9320(fromMs, toMs, prints, { VaultFollow9076.points9077(mint) }, solUsd)
            ?.also { if (it.source9320 == "VAULT_FOLLOW_9076") vaultGraded9273.incrementAndGet() }
    }
    private val vaultGraded9273 = AtomicLong(0L)

    @Synchronized private fun start9256() {
        if (worker != null || !live9256()) return
        worker = Thread({
            loadRecord9310()
            saveRecord9310()
            while (true) {
                try { Thread.sleep(GRADE_EVERY_MS_9256) } catch (_: InterruptedException) {}
                // V5.0.9273 — a coin off pump.fun's tape is graded on its on-chain follow (VaultFollow9076), so the established lanes' refusals grade too
                try { gradeDue9256(System.currentTimeMillis()) { m, a, b -> pathOf9273(m, a, b) } } catch (_: Throwable) {}
            }
        }, "per-coin-truth-9256").apply { isDaemon = true; start() }
    }

    /** Play every filed coin whose horizon has passed on its own prints ([prints] = mint, from, to -> prints or null). */
    internal fun gradeDue9256(nowMs: Long, laneNet: (String, String, Long) -> Double? = { l, m, a -> laneGradeLive9274(l, m, a) },
                              prints: (String, Long, Long) -> List<Pair<Long, Double>>?) {
        load9256()
        gradeForming9302(nowMs, prints)
        gradeRecords9310(nowMs, laneNet)
        val keep = ArrayList<Pending9256>()
        var changed = false
        while (true) {
            val p = pending.poll() ?: break
            pendingN.decrementAndGet()
            if (nowMs < p.dueMs) { keep.add(p); continue }   // superseded by V5.0.9274 — each entry's own due time; was nowMs - p.atMs < HORIZON_MS_9256 + 60_000L
            if (p.lane != null) {   // V5.0.9274 — a lane key: the lane's own design on the coin's own path
                val net = try { laneNet(p.lane, p.mint, p.atMs) } catch (_: Throwable) { null }
                CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(p.mint,"MARKET",p.lane,"UNKNOWN"),
                    p.atMs,"LANE_PATH",p.door,nowMs,org.json.JSONObject().put("door",p.door)
                        .put("modeledNet",net?.takeIf { it.isFinite() }).put("priced",net?.isFinite() == true)
                        .put("pathBasis9308", EdgeTruth9248.PATH_BASIS_9308).toString()))
                if (net == null) { noTape.incrementAndGet(); continue }
                side(p.door).add(net); laneGraded9274.incrementAndGet(); changed = true
                continue
            }
            val path = try { prints(p.mint, p.atMs, EdgeTruth9248.pathEnd9308(p.atMs)) } catch (_: Throwable) { null }
            if (path.isNullOrEmpty()) { noTape.incrementAndGet(); continue }
            val net = EdgeTruth9248.managedNet9248(path, p.atMs)
            if (net == null) { unfilled.incrementAndGet(); continue }
            side(p.door).add(net); changed = true
        }
        keep.forEach { pending.add(it); pendingN.incrementAndGet() }
        if (changed) save9256()
        savePending9274(keep)
    }

    /** V5.0.9274 — lane entries with an hour's hold or more survive a restart (BLUECHIP 8 h, DIP_HUNTER 6 h, CORE 2 h ...). */
    private fun savePending9274(keep: List<Pending9256>) {
        val long = keep.filter { p -> p.lane != null && (LaneGrade9077.DESIGNS_9077[p.lane]?.holdMs ?: 0L) >= 3_600_000L }
        try {
            val f = com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, LANE_PENDING_FILE_9274) } ?: return
            if (long.isEmpty()) { if (f.exists()) f.delete(); return }
            f.writeText(long.joinToString("") { "${it.mint},${it.door},${it.atMs},${it.lane}\n" })
        } catch (_: Throwable) {}
    }

    private fun loadPending9274() {
        try {
            val f = com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, LANE_PENDING_FILE_9274) } ?: return
            if (!f.exists()) return
            var n = 0
            f.forEachLine { l ->
                val v = l.trim().split(',')
                if (v.size == 4 && pendingN.get() < PENDING_CAP_9256) {
                    pending.add(Pending9256(v[0], v[1], v[2].toLong(), v[3])); pendingN.incrementAndGet(); lastByKey["${v[0]}|${v[1]}"] = v[2].toLong(); n++
                }
            }
            if (n > 0) start9256()
        } catch (_: Throwable) {}
    }

    // ── persistence: the grades survive restarts ──
    @Volatile private var loaded = false
    private fun file9256(name: String = FILE_9308): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, name) } } catch (_: Throwable) { null }

    private fun load9256() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            try {
                file9256()?.takeIf { it.exists() }?.readText()?.let { text ->
                    val restored = PerCoinPathStore9308.decode(text)
                    if (restored == null) pathStoreWritable9308 = false else sides.putAll(restored)
                }
            } catch (_: Throwable) { pathStoreWritable9308 = false }
            // superseded by V5.0.9308: anonymous old path totals and seeds retain their legacy basis, never current
            // completion authority. The original file is read only; no financial receipts or learning owners are reset.
            try { file9256(FILE_9256)?.takeIf { it.exists() }?.readText()?.let { text ->
                PerCoinPathStore9308.decodeLegacy(text)?.let { legacySides9308.putAll(it) }
            } } catch (_: Throwable) {}
            SEEDS_9274.forEach { (k, v) ->
                if (legacySides9308[k] == null) { legacySides9308[k] = EdgeTruth9248.Side9248(v.first, v.second, v.third); seeded9271.add(k) }
            }
            loadPending9274()
            loadForming9302()
            if (formingLoadFailure9308 != null || formingProof9302.due(Long.MAX_VALUE).isNotEmpty()) start9256()
        }
    }

    private fun save9256() {
        if (!pathStoreWritable9308) return
        try {
            val target = file9256() ?: return
            val body = PerCoinPathStore9308.encode(sides)
            val temp = File(target.parentFile, "$FILE_9308.tmp")
            java.io.FileOutputStream(temp).use { out -> out.write(body.toByteArray(Charsets.UTF_8)); out.fd.sync() }
            if (!temp.renameTo(target)) temp.delete()
        } catch (_: Throwable) {}

    }

    fun statusLine9256(): String {
        load9256()
        loadForming9302()
        val adm = sides[ADMITTED_9256]
        fun s(x: EdgeTruth9248.Side9248?) = if (x != null && x.n > 0L) "n${x.n}/${"%+.1f".format(x.mean())}%" else "n0"
        val passes = sides.keys.filter { it.startsWith("FORMING_RUN_PASS") }.toSet()   // V5.0.9257 — exemptions on trial
        // V5.0.9274 — lane keys (each lane's own design) print apart; the 9271 / 9272 pump-unit lane keys no longer grade
        val laneKeys = (sides.keys + stoodAside.keys + bound.keys).filter { it.startsWith(LANE_PREFIX_9274) || it.startsWith("NATIVE_") }.toSet()
        val lanes = laneKeys.filter { it.startsWith(LANE_PREFIX_9274) && !it.contains(":ADMITTED@") }.sorted().joinToString(",") { k ->
            val lane = k.substringAfterLast('@')
            "${k.removePrefix(LANE_PREFIX_9274)}{observationalOnly=true refused=${s(sides[k])} laneAdmitted=${s(sides[laneAdmittedKey9274(lane)])}}"
        }.ifBlank { "-" }
        val doors = (sides.keys - ADMITTED_9256 - passes - laneKeys + stoodAside.keys + bound.keys - laneKeys).sorted().joinToString(",") { d ->
            "$d{observationalOnly=true refused=${s(sides[d])}}"
        }.ifBlank { "-" } + passes.sorted().joinToString("") { d -> ",$d{legacyPooled=${s(sides[d])} authority=false}" }
        val forming = FormingRunProof9302.LANES.sorted().joinToString(",") { lane ->
            val e = formingProof9302.evidence(lane, System.currentTimeMillis())
            "$lane{uniquePaper=${s(e.side)} pending=${e.pending} missing=${e.missing} unresolvedMatured=${e.unresolvedMatured} trialProven=${formingTrialProven9302(lane, System.currentTimeMillis())}}"
        }
        return "perCoinTruth9256[pathBasis=${EdgeTruth9248.PATH_BASIS_9308} legacyAggregateSides=${legacySides9308.size} legacyAggregateAuthority=false pathStoreWritable=$pathStoreWritable9308 admitted=${s(adm)} pooledDiagnosticsOnly{authority=false doors{$doors} lanes9274{$lanes}} laneGraded9274=${laneGraded9274.get()} noDesign9274=${noDesign9274.get()} seeded9271=${seeded9271.size} vaultGraded9273=${vaultGraded9273.get()} recorded=${recorded.get()} pending=${pendingN.get()} " +
            "noTape=${noTape.get()} unfilled=${unfilled.get()} forming9302{$forming; modelCost=3%; currentExecutableCostStillBinds} " +
            "learnedDoors9310{basis=${LearnedDoorProof9310.BASIS} state=$recordLoad9310 cohorts=${recordProof9310.cohorts()} " +
            "distinctTrials=${recordProof9310.size()} revision=${recordProof9310.revision()} durable=$recordWritten9310 queued=${recordOffers9310.size} dropped=${recordOfferDropped9310.get()} capacityDeclined=${recordProof9310.capacityRejected()}} " +
            "rule=soft learned refusals need complete observed paths from distinct mints in this mode/lane/setup; refused outcomes negative and worse than admitted by two SE, n50 each. " +
            "Legacy pooled summaries are observational only with no authority; matured missing outcomes block learned certainty. A new mint needs its current native signal, not a previous win. Holder, safety, data, money and execution gates remain independent.]"
    }

    internal fun resetForTest9256() { sides.clear(); legacySides9308.clear(); pathStoreWritable9308 = true; stoodAside.clear(); bound.clear(); pending.clear(); pendingN.set(0); lastByKey.clear(); formingProof9302.clear(); formingWritten9302.set(0L); formingLoaded9302 = true; formingLoadFailure9308 = null; recordProof9310.clearForTest(); recordOffers9310.clear(); recordLoad9310 = "NOT_LOADED"; recordWritten9310 = 0L; recordOfferDropped9310.set(0L); loaded = true }
    internal fun sideForTest9256(door: String): EdgeTruth9248.Side9248 = side(door)
    internal fun noteForTest9256(mint: String, door: String, atMs: Long) = note9256(mint, door, atMs)
    internal fun noteLaneForTest9274(mint: String, key: String, lane: String, atMs: Long) = noteLane9274(mint, key, lane, atMs)
}
