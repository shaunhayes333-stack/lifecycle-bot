package com.lifecyclebot.engine.learning

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.LosingPatternMemory
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.ScoreExpectancyTracker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.1333 — TACTIC SWITCHER (Fluid Constantly-Learnt Tactic Rotation).
 *
 * Operator mandate: "if they aren't successful they need to change tactics
 * in a fluid constantly learnt state". This module fulfills that exactly.
 *
 *   NEVER DISABLE A BUCKET. ALWAYS ROTATE ITS TACTIC.
 *
 * Each (lane, scoreBand) tuple gets a current Tactic. When the bucket's
 * recent N closes are net-negative beyond a threshold, the tactic rotates
 * to the next in the cycle. Each new tactic gets a fresh sample window
 * (TRIAL_WINDOW) to prove itself; if it underperforms, rotate again.
 *
 * Tactics (canonical 4-cycle):
 *   MOMENTUM      — enter on positive price velocity + buy pressure  (default)
 *   PULLBACK      — enter on -3% to -8% retracement from local high
 *   REACCUMULATION — enter on sideways consolidation + sustained buys
 *   BREAKOUT      — enter only on confirmed structure break (new HH)
 *
 * Train-First doctrine:
 *   - Bucket NEVER stops trading.
 *   - Score floors / soft-size already protect capital.
 *   - The tactic switch changes WHAT signal qualifies a buy, not WHETHER.
 *
 * Persistence: each tactic written to LearningPersistence as JSON blob
 * "tactic_${LANE}|${BAND}" so the rotation state survives restarts.
 */
object TacticSwitcher {

    private const val TAG = "TacticSwitcher"

    enum class Tactic { MOMENTUM, PULLBACK, REACCUMULATION, BREAKOUT, LAB_PROPOSED }

    /** Fresh trades required before a rotated tactic is judged. */
    private const val TRIAL_WINDOW = 25

    /** Bucket sample size threshold before rotation considered. */
    private const val MIN_SAMPLES = 25

    /** Loss-rate threshold (75%+) to trigger rotation. */
    private const val LOSS_RATE_TRIGGER = 0.75

    /** Mean PnL threshold (-5%+ net-negative) to trigger rotation. */
    private const val MEAN_PNL_TRIGGER = -5.0

    // V5.9.1448 — FAST ROTATION (operator: "lanes need to self pivot sooner").
    // The 25-trade TRIAL_WINDOW meant a catastrophic bucket (e.g. SHITCOIN|S41-60
    // at 1W/22L = 96% loss) bled for ~650 minutes before rotating. Catch obvious
    // disasters EARLY: as few as FAST_MIN_SAMPLES closes at FAST_LOSS_RATE wipeout
    // with a clearly-negative mean rotates immediately — no need to wait for 25.
    // Still sample-gated enough that 2-3 unlucky losses cannot trip it.
    private const val FAST_MIN_SAMPLES   = 10     // evaluate as early as 10 closes
    private const val FAST_LOSS_RATE     = 0.85   // 85%+ losses = clearly broken, not noise
    private const val FAST_MEAN_PNL      = -4.0   // and net-negative

    // V5.9.1563 — Bayesian early-stop. If the posterior probability that the
    // current tactic's loss-rate is above BAYES_LOSS_RATE_TARGET exceeds 85%,
    // rotate before waiting for the full trial window. This catches obvious
    // meme-cycle failures after ~8 decisive closes while still filtering noise.
    private const val BAYES_MIN_SAMPLES = 8
    private const val BAYES_LOSS_RATE_TARGET = 0.70
    private const val BAYES_TRIGGER_PROB = 0.85
    private const val BAYES_MEAN_PNL = -2.0

    // V5.9.1370 — persistent-bleed (second) rotation condition. Catches buckets
    // that sit just under the hard trigger and used to reset every TRIAL_WINDOW.
    private const val PERSIST_WINDOW       = 40     // longer accumulation window
    private const val PERSIST_LOSS_RATE    = 0.70   // 70%+ losses
    private const val PERSIST_MEAN_PNL     = -3.0   // mildly-but-consistently negative

    // V5.0.3821 — POST-PIVOT FAIL-FAST.
    // Operator doctrine: lanes NEVER disable; strategies must pivot. Report 3820
    // showed MOONSHOT|S41-60 already pivoted MOMENTUM→PULLBACK, then the new tactic
    // went 0W/4L at μ=-48.8% but was still waiting for the generic 8/25-close gates.
    // Once a bucket has already pivoted away from its initial tactic, four decisive
    // losses are enough evidence that THIS tactic is wrong too. Rotate again; never
    // suppress the lane.
    private const val POST_PIVOT_FAST_MIN_SAMPLES = 4
    private const val POST_PIVOT_FAST_LOSS_RATE = 1.00
    private const val POST_PIVOT_FAST_MEAN_PNL = -8.0

    // V5.0.6367 — MAGNITUDE-TRIGGERED ROTATION (source-of-creation self-learning fix).
    // Operator directive (verbatim): "the bots meant to be self adjusting in real time.
    //   we aren't meant to have to touch trading or tuning ever. its meant to learn
    //   adjustments pivot strategize in real time from trade 1."
    //
    // Snapshot showed SHITCOIN|S0-10 MOMENTUM n=3 W/L=0/3 μ=-57.9% still sitting
    // on MOMENTUM because all previous gates (POST_PIVOT n>=4, BAYES n>=8, FAST n>=10,
    // PERSIST n>=40, TRIAL_WINDOW n>=25) count TRADES rather than LOSS MAGNITUDE.
    // A single -95% catastrophic close is 20× the evidence of one -3% loss but
    // takes the same 1 unit of sample-count credit. Fix: rotate immediately when
    // even a small handful of trades show catastrophic mean pnl. Gated at
    // MAGNITUDE_MIN_SAMPLES=2 so a single unlucky rug can't false-trigger.
    // V5.0.6373 — TRADE-ONE CATASTROPHIC ROTATION. Operator: "self-learning
    // from trade 1... investigate full data set". V5.0.6367a restricted the
    // magnitude trigger to initial MOMENTUM only + n>=2, so operator snapshot
    // showed lanes stuck at:
    //   SHITCOIN|S26-40 PULLBACK n=1 W/L=0/1 μ=-97.4%
    //   MOONSHOT|S61+ REACCUMULATION n=1 W/L=0/1 μ=-95.8%
    // These are catastrophic single-close losses that never rotated because
    // the tactic had already pivoted from MOMENTUM and n<MAGNITUDE_MIN_SAMPLES.
    // TRADE_ONE_CATASTROPHIC bypasses BOTH restrictions: any tactic that takes
    // a single severe CLEAN canonical close rotates immediately. V5.0.6715
    // moves this from rug-only (-90%) to policy-failure magnitude (-25%). Ordinary
    // first losses do NOT panic-rotate: the trade-one score/lane soft shapers trim
    // the next exposure instead. A <=-25% clean close is already beyond normal
    // stop intent and is strong evidence that this tactic/context is wrong NOW.
    private const val TRADE_ONE_CATASTROPHIC_PNL = -25.0
    private const val MAGNITUDE_MIN_SAMPLES = 2
    private const val MAGNITUDE_MEAN_PNL    = -25.0
    private const val MAGNITUDE_LOSS_RATE   = 0.80

    // V5.0.6374 — AGGREGATE-BAD-BAND ROTATION (operator directive):
    //   "Moonshot Tactic Rotation: force MOONSHOT|S41-60 to rotate."
    //
    // Snapshot showed MOONSHOT|S41-60 REACCUMULATION at n=67 W/L=15/52
    // (WR=22.4%) sitting for 1014m because:
    //   - LOSS_RATE_TRIGGER (0.75) requires 75% losses; 52/67=77.6% barely
    //     clears, but the PERSIST_WINDOW / hardBleed math measures
    //     tradesSinceRotation, and REACCUMULATION had been pivoted-into.
    //   - meanPnl was +59.5% (a few big wins masked catastrophic base rate),
    //     so MEAN_PNL_TRIGGER (-5%) never fired.
    //
    // The correct signal is BAND HEALTH: over any long-tail sample the WR
    // alone cannot justify discarding a profitable asymmetric runner strategy.
    // With >= 50 closes, WR < 30%, AND nonpositive net expectancy, rotate.
    // Positive-EV low-WR strategies remain intact. This is the
    // "clinging bleeder" gate. Rotation, never disable.
    private const val AGG_BAD_BAND_MIN_SAMPLES = 50
    private const val AGG_BAD_BAND_MAX_WR      = 0.30
    // WR<30% <=> lossRate>0.70; we require STRICTLY greater to exclude the
    // borderline WR=30.0% case from tripping the gate.
    private const val AGG_BAD_BAND_MIN_LOSS_RATE = 0.70

    private data class Cell(
        val tactic: AtomicInteger,
        val trialStartedAt: AtomicLong,          // ms
        val tradesSinceRotation: AtomicInteger,
        val pnlSumSinceRotation: AtomicLong,     // in basis-points (×100)
        val winsSinceRotation: AtomicInteger,
        val lossesSinceRotation: AtomicInteger,
        val lastRotationReason: java.util.concurrent.atomic.AtomicReference<String>,
    )

    private val cells = ConcurrentHashMap<String, Cell>()
    // V5.0.7439 — quiet persisted poison buckets must still self-pivot.
    // Sweep on a bounded terminal cadence rather than adding bot-loop work.
    private val memorySweepCloseCadence7439 = AtomicLong(0L)
    private data class HistoricalTacticOutcome6486(
        val trades: AtomicInteger = AtomicInteger(0),
        val wins: AtomicInteger = AtomicInteger(0),
        val pnlBps: AtomicLong = AtomicLong(0L),
    )
    private val historicalTacticOutcomes6486 = ConcurrentHashMap<String, HistoricalTacticOutcome6486>()
    private fun historicalRow6567(histKey: String): HistoricalTacticOutcome6486 =
        historicalTacticOutcomes6486.computeIfAbsent(histKey) {
            val row = HistoricalTacticOutcome6486()
            try {
                val raw = LearningPersistence.load("tactic_hist_$histKey")
                if (raw != null) {
                    com.lifecyclebot.engine.Rx9764.of(""""n":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { row.trades.set(it) }
                    com.lifecyclebot.engine.Rx9764.of(""""w":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { row.wins.set(it) }
                    com.lifecyclebot.engine.Rx9764.of(""""pnl":(-?\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { row.pnlBps.set(it) }
                }
            } catch (_: Throwable) {}
            row
        }
    private fun persistHistorical6567(histKey: String, row: HistoricalTacticOutcome6486) {
        try { LearningPersistence.save("tactic_hist_$histKey", "{\"n\":${row.trades.get()},\"w\":${row.wins.get()},\"pnl\":${row.pnlBps.get()}}") } catch (_: Throwable) {}
    }
    private val mutex = Any()

    private fun key(lane: String, scoreBand: String): String =
        "${com.lifecyclebot.engine.LearningEnvironment7835.mode()}|${com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)}|${scoreBand.uppercase().take(8)}"

    private fun getOrCreate(lane: String, scoreBand: String): Cell {
        val k = key(lane, scoreBand)
        return cells.computeIfAbsent(k) {
            val cell = Cell(
                tactic = AtomicInteger(Tactic.MOMENTUM.ordinal),
                trialStartedAt = AtomicLong(System.currentTimeMillis()),
                tradesSinceRotation = AtomicInteger(0),
                pnlSumSinceRotation = AtomicLong(0L),
                winsSinceRotation = AtomicInteger(0),
                lossesSinceRotation = AtomicInteger(0),
                lastRotationReason = java.util.concurrent.atomic.AtomicReference("initial"),
            )
            loadFromPersistenceIfAny(k, cell)
            seed8049(lane, k, cell)
            cell
        }
    }

    // ── V5.0.8049 — each lane starts in its own tactic ──
    //
    // Owner: "everything is buying momentum tho. thats not right for every lane to start in the same tactics surely".
    // Every (lane, band) cell was created on MOMENTUM, and in 5.0.8046 every live cohort still sat there (rotation needs
    // 8+ closes). A cell that never rotated on evidence (reason "initial") now starts on the tactic of its lane's best
    // setup in LanePlaybook7907 (cheat-sheet prior + graded labels + hive): SHITCOIN pre-ignition base -> REACCUMULATION,
    // MOONSHOT breakout runner -> BREAKOUT, a pullback/reclaim setup -> PULLBACK; the lane's native style when unknown.
    private val seeded8049 = AtomicInteger(0)

    private fun seed8049(lane: String, k: String, cell: Cell) {
        val prior8052 = cell.lastRotationReason.get().orEmpty()
        // 8077: refresh old defaults only before completed-trade evidence exists; preserve learned tactics.
        if (!com.lifecyclebot.engine.cortex.LaneEvidence8077.refreshUntrainedSeed(prior8052, cell.tradesSinceRotation.get())) return
        val best = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.bestSetup8049(lane) } catch (_: Throwable) { null }
        val t = seedTactic8049(lane, best?.first)
        val reason = "seed8049:${best?.first ?: "lane_default"}|8077"
        synchronized(mutex) {
            if (t.ordinal != cell.tactic.get()) {
                cell.tactic.set(t.ordinal)
                cell.tradesSinceRotation.set(0); cell.pnlSumSinceRotation.set(0L)
                cell.winsSinceRotation.set(0); cell.lossesSinceRotation.set(0)
                cell.trialStartedAt.set(System.currentTimeMillis())
            }
            cell.lastRotationReason.set(reason)
            persist(k, cell)
        }
        seeded8049.incrementAndGet()
        try { PipelineHealthCollector.labelInc("TACTIC_SEEDED_8049_${t.name}") } catch (_: Throwable) {}
    }

    /**
     * V5.0.8050 — the tactic a TRADE is, read from the token: the shape of the setup the coin is actually showing in
     * this lane (LanePlaybook7907.classify — pullback, base, breakout, tape). Owner: "shouldn't that be how its all
     * graded? perhaps token?" The (lane, band) cell tactic stays the lane's preference (ShitCoin's fit bias, rotation);
     * the stamp on the trade — and so every cohort, causal size book and journal row graded by tactic — is the token's.
     * Unnamed proof setups and missing setups use the token's trade classification, never a lane-wide pin.
     */
    fun tacticForToken8050(ts: com.lifecyclebot.data.TokenState, lane: String, score: Int): Tactic {
        // V5.0.8094 — a coin admitted on a PROVEN setup trades as that setup's tactic (the one its labels were graded on),
        // not as whatever the token-wide classification maps to; the stamp, the style and the tactic record then agree.
        // V5.0.8153 — the strategy the admission selected (StrategyIdentity8153 / StrategyRank8153) is the tactic's setup.
        val setup = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane) } catch (_: Throwable) { null }
        return tacticForSetup(ts, lane, setup)
    }

    fun tacticForSetup(ts: com.lifecyclebot.data.TokenState, lane: String, setup: String?): Tactic {
        if (!setup.isNullOrBlank() && setup !in setOf("NO_TRIGGER", "SPECIALIST_EDGE", "EXPERT_ENTRY", "LAUNCH_LADDER_PROVEN")) {
            try { PipelineHealthCollector.labelInc("TACTIC_FROM_TOKEN_8050") } catch (_: Throwable) {}
            return seedTactic8049(lane, setup)
        }
        return tacticForTradeType8077(com.lifecyclebot.engine.ModeRouter.classify(ts).tradeType)
    }

    private val SCORE_BANDS_8094 = listOf("S0-10", "S11-25", "S26-40", "S41-60", "S61+")

    /** V5.0.8094 — the current mode's realised record of [tactic] in [lane] over every score band: (n, wins, mean %). */
    fun tacticRecord8094(lane: String, tactic: Tactic): Triple<Int, Int, Double> {
        var n = 0; var w = 0; var bps = 0L
        for (b in SCORE_BANDS_8094) {
            val row = try { historicalRow6567("${key(lane, b)}|${tactic.name}") } catch (_: Throwable) { continue }
            n += row.trades.get(); w += row.wins.get(); bps += row.pnlBps.get()
        }
        return Triple(n, w, if (n > 0) bps / 100.0 / n else 0.0)
    }

    /**
     * Pure (V5.0.8094): a tactic proven losing on its realised closes — mean < 0, P(loss rate > 50%) >= 0.85.
     * V5.0.8164 — on [TACTIC_LOSING_MIN_N_8164] closes, the same bar CandidateAdmission8136 sets for any losing verdict
     * (LOSING_MIN_N_8136): three closes refused MOONSHOT 896 times and CASHGEN 267 times on a fresh run while the
     * positive side needs 30 labels. A lane trades its cheat-sheet base until its own record says otherwise.
     */
    fun tacticLosing8094(n: Int, wins: Int, meanPct: Double): Boolean =
        n >= TACTIC_LOSING_MIN_N_8164 && meanPct < 0.0 && posteriorLossProbAbove(n - wins, wins, 0.5) >= 0.85

    private const val TACTIC_LOSING_MIN_N_8164 = 12

    /**
     * V5.0.8094 — the tactic this token would be stamped and traded as (tacticForToken8050) when that tactic's own
     * realised record in this lane is losing (8094 live: SHITCOIN MOMENTUM 0W/3L -15.6% kept being stamped). Null otherwise.
     */
    fun losingTacticFor8094(ts: com.lifecyclebot.data.TokenState, lane: String,
                           setup: String? = com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane)): String? = try {
        val t = tacticForSetup(ts, lane, setup)
        val (n, w, mean) = tacticRecord8094(lane, t)
        if (tacticLosing8094(n, w, mean)) t.name else null
    } catch (_: Throwable) { null }

    internal fun tacticForTradeType8077(type: com.lifecyclebot.engine.ModeRouter.TradeType): Tactic = when (type) {
        com.lifecyclebot.engine.ModeRouter.TradeType.BREAKOUT_CONTINUATION,
        com.lifecyclebot.engine.ModeRouter.TradeType.GRADUATION -> Tactic.BREAKOUT
        com.lifecyclebot.engine.ModeRouter.TradeType.REVERSAL_RECLAIM,
        com.lifecyclebot.engine.ModeRouter.TradeType.TREND_PULLBACK -> Tactic.PULLBACK
        com.lifecyclebot.engine.ModeRouter.TradeType.WHALE_ACCUMULATION -> Tactic.REACCUMULATION
        else -> Tactic.MOMENTUM
    }

    /** Pure (V5.0.8049): a lane's starting tactic — its best setup's shape, else the lane's native style. */
    fun seedTactic8049(lane: String, bestSetup: String?): Tactic {
        val s = bestSetup.orEmpty().uppercase()
        val fromSetup = when {
            s.isBlank() || s == "NO_TRIGGER" || s == "SPECIALIST_EDGE" || s == "EXPERT_ENTRY" || s == "LAUNCH_LADDER_PROVEN" -> null
            // V5.0.8384: explicit family for new names without a legacy keyword. Shared tools retain receiving-lane books.
            s == "RUNUP_HOLD_8383" -> Tactic.BREAKOUT
            s == "SWEET_SPOT_8383" || s == "DEEP_RATIO_8383" -> Tactic.REACCUMULATION
            // BASE_BREAKOUT describes a breakout, not accumulation merely because it contains BASE.
            s.contains("BREAKOUT") -> Tactic.BREAKOUT
            listOf("PULLBACK", "DIP", "RECLAIM", "BOUNCE").any { s.contains(it) } -> Tactic.PULLBACK
            listOf("BASE", "ACCUM", "LADDER", "PRE_IGNITION", "COIL", "CONSOLID").any { s.contains(it) } -> Tactic.REACCUMULATION
            listOf("BREAKOUT", "RS_LEADER", "RELATIVE_STRENGTH", "RS_IN", "GRADUATION", "NEW_HIGH", "RUNNER", "FLAG").any { s.contains(it) } -> Tactic.BREAKOUT
            else -> Tactic.MOMENTUM
        }
        if (fromSetup != null) return fromSetup
        val l = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)
        return when {
            listOf("QUALITY", "BLUECHIP", "DIP", "CORE", "CYCLIC").any { l.contains(it) } -> Tactic.PULLBACK
            listOf("SHITCOIN", "CASHGEN", "PROJECT_SNIPER").any { l.contains(it) } -> Tactic.REACCUMULATION
            l.contains("MOONSHOT") -> Tactic.BREAKOUT
            else -> Tactic.MOMENTUM   // EXPRESS, MANIPULATED, TREASURY: tape / momentum lanes
        }
    }

    /** Public read API — sub-traders call this at entry-decision time. */
    fun currentTactic(lane: String, scoreBand: String): Tactic =
        Tactic.values()[getOrCreate(lane, scoreBand).tactic.get()]

    /**
     * V5.0.6377 — FORENSIC SNAPSHOT (read-only). Emits a flat list of
     * (key, meanPnlPct, tradesInWindow) triples for every cell currently
     * loaded, so ForensicReconciler6377 can cross-check the persisted
     * μ against the journal μ per lane. Returns empty list if TacticSwitcher
     * has not initialised yet.
     *
     * The meanPnl is derived from `pnlSumSinceRotation / (tradesSinceRotation
     * × 100)` — matching the units the switcher itself uses internally.
     */
    fun dumpForensicSnapshot6377(): List<Triple<String, Double, Int>> {
        return try {
            cells.entries.mapNotNull { (k, cell) ->
                val n = cell.tradesSinceRotation.get()
                if (n <= 0) return@mapNotNull null
                val meanPnl = cell.pnlSumSinceRotation.get() / 100.0 / n
                Triple(k, meanPnl, n)
            }
        } catch (_: Throwable) { emptyList() }
    }

    /** Convenience overload accepting raw score. */
    fun currentTactic(lane: String, score: Int): Tactic {
        val band = try { LosingPatternMemory.scoreBand(score) } catch (_: Throwable) { "" }
        return currentTactic(lane, band)
    }

    /** V5.0.6481 — explicit lane-local pivot before secondary size damping. */
    fun rotateForLanePressure(lane: String, score: Int, reason: String): Tactic {
        val band = try { LosingPatternMemory.scoreBand(score) } catch (_: Throwable) { "UNKNOWN" }
        val cell = getOrCreate(lane, band)
        synchronized(mutex) {
            if (cell.tradesSinceRotation.get() > 0 && System.currentTimeMillis() - cell.trialStartedAt.get() >= 60_000L) {
                rotate(lane, band, cell, "lane-local-pressure:$reason")
            }
        }
        return Tactic.values()[cell.tactic.get()]
    }

    private fun posteriorLossProbAbove(losses: Int, wins: Int, threshold: Double = BAYES_LOSS_RATE_TARGET): Double {
        // Loss probability p ~ Beta(losses+1, wins+1). For integer parameters,
        // P(p > x) = sum_{j=0}^{a-1} C(a+b-1,j) x^j (1-x)^(a+b-1-j).
        val a = (losses + 1).coerceAtLeast(1)
        val b = (wins + 1).coerceAtLeast(1)
        val n = a + b - 1
        val x = threshold.coerceIn(0.001, 0.999)
        var sum = 0.0
        var comb = 1.0
        for (j in 0 until a) {
            if (j > 0) comb *= (n - (j - 1)).toDouble() / j.toDouble()
            sum += comb * Math.pow(x, j.toDouble()) * Math.pow(1.0 - x, (n - j).toDouble())
        }
        return sum.coerceIn(0.0, 1.0)
    }

    // V5.0.7948 — pooled-lane rotation bar: at least 8 pooled closes, a mean at or
    // below -2%, and P(loss rate > 60%) >= 85% under the Beta posterior. The 60% target
    // (the per-cohort Bayes gate uses 70%) is the pooled read's: more closes, and a
    // momentum book losing 6 of 10 at a negative mean is already paying to be wrong.
    private const val POOLED_MIN_SAMPLES_7948 = 8
    private const val POOLED_MEAN_PNL_7948 = -2.0
    private const val POOLED_LOSS_RATE_TARGET_7948 = 0.60

    /** Pure: does the pooled (lane, tactic) record call for a rotation? */
    internal fun pooledRotationDue7948(wins: Int, losses: Int, trades: Int, meanPnlPct: Double): Boolean {
        if (trades < POOLED_MIN_SAMPLES_7948 || !meanPnlPct.isFinite() || meanPnlPct > POOLED_MEAN_PNL_7948) return false
        return posteriorLossProbAbove(losses, wins, POOLED_LOSS_RATE_TARGET_7948) >= BAYES_TRIGGER_PROB
    }

    /** The lane's cohorts on [cell]'s tactic, pooled; a rotation reason when the pool is bleeding. */
    private fun pooledLaneBleed7948(lane: String, cell: Cell): String? {
        return try {
            val prefix = key(lane, "").substringBeforeLast('|') + "|"
            val tactic = cell.tactic.get()
            var n = 0; var w = 0; var l = 0; var pnlBps = 0L; var cohorts = 0
            for ((k, c) in cells) {
                if (!k.startsWith(prefix) || c.tactic.get() != tactic) continue
                val t = c.tradesSinceRotation.get()
                if (t <= 0) continue
                n += t; w += c.winsSinceRotation.get(); l += c.lossesSinceRotation.get(); pnlBps += c.pnlSumSinceRotation.get(); cohorts++
            }
            if (cohorts < 2) return null   // a single cohort is judged by its own gates
            val mean = pnlBps.toDouble() / 100.0 / n
            if (!pooledRotationDue7948(w, l, n, mean)) return null
            try { PipelineHealthCollector.labelInc("TACTIC_POOLED_LANE_ROTATION_7948") } catch (_: Throwable) {}
            "pooled-lane ${Tactic.values()[tactic].name} cohorts=$cohorts W/L=$w/$l mean=${"%+.1f".format(mean)}% n=$n"
        } catch (_: Throwable) { null }
    }

    internal fun posteriorLossProbAboveForTest(losses: Int, wins: Int, threshold: Double = BAYES_LOSS_RATE_TARGET): Double =
        posteriorLossProbAbove(losses, wins, threshold)

    /**
     * Called from journal-write site (sell path) so the switcher observes
     * outcome per (lane, scoreBand) and decides whether to rotate.
     *
     * pnlPct: realized PnL% on the trade.
     */
    fun onCanonicalTradeClosed6486(
        lane: String, scoreBand: String, entryTactic: String, pnlPct: Double, tradeId8418: String = "",
    ) {
        if (!com.lifecyclebot.engine.LearningEnvironment7835.isCanonical()) return
        // V5.0.8418 — one tactic row serves the runtime: a paper close never rotates the tactic live trades; once per close.
        if (!com.lifecyclebot.engine.truth.LearnerAttribution8418.admitRuntimeBook8418("TacticSwitcher", tradeId8418,
                com.lifecyclebot.engine.LearningEnvironment7835.mode())) return
        val pnlVerdict6495 = com.lifecyclebot.engine.LearningPnlSanitizer.inspectPct(
            pnlPct, "TacticSwitcher.onCanonicalTradeClosed6486/$lane/$scoreBand", emit = true,
        )
        if (!pnlVerdict6495.ok) return
        val current = currentTactic(lane, scoreBand).name
        val entered = entryTactic.trim().uppercase()
        val elected = Tactic.values().firstOrNull { it.name == entered }
        if (elected == null) {
            // V5.0.7456 — an invalid/legacy entry tactic cannot be credited
            // to whichever tactic is active at close time. That rewrites the
            // causal entry identity and can rotate a tactic that never opened
            // the position. Preserve forensic visibility only.
            try {
                PipelineHealthCollector.labelInc("TACTIC_ENTRY_ATTRIBUTION_INVALID_6568")
                PipelineHealthCollector.labelInc("TACTIC_INVALID_ENTRY_FORENSIC_ONLY_7456")
            } catch (_: Throwable) {}
            return
        }
        val histKey = "${key(lane, scoreBand)}|${elected.name}"
        val row = historicalRow6567(histKey)
        row.trades.incrementAndGet()
        // V5.0.6576 §P0-3 — canonical classifier (was pnlPct > 0.0).
        if (com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(pnlPct)
            == com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.WIN
        ) row.wins.incrementAndGet()
        row.pnlBps.addAndGet((pnlPct * 100).toLong())
        persistHistorical6567(histKey, row)
        try { PipelineHealthCollector.labelInc("TACTIC_HISTORICAL_OUTCOME_ATTRIBUTED_6568") } catch (_: Throwable) {}
        if (elected.name == current) onTradeClosed(lane, scoreBand, pnlPct)
    }

    fun historicalOutcomeCount6486(): Int = historicalTacticOutcomes6486.values.sumOf { it.trades.get() }

    fun onTradeClosed(lane: String, scoreBand: String, pnlPct: Double) {
        val pnlVerdict6495 = com.lifecyclebot.engine.LearningPnlSanitizer.inspectPct(
            pnlPct, "TacticSwitcher.onTradeClosed/$lane/$scoreBand", emit = true,
        )
        if (!pnlVerdict6495.ok) return
        if (memorySweepCloseCadence7439.incrementAndGet() % 16L == 0L) {
            try {
                sweepAllBuckets()
                PipelineHealthCollector.labelInc("TACTIC_MEMORY_SWEEP_7439")
            } catch (_: Throwable) {}
        }
        // V5.0.6747 §BLEEDER_LANE_PROBATION — feed the per-lane WR
        // window from the same authoritative sink the tactic tuner
        // uses so both authorities see the same terminal outcomes.
        try { com.lifecyclebot.engine.truth.BleederLaneProbation6747.onTradeClosed(lane, pnlPct) } catch (_: Throwable) {}
        val cell = getOrCreate(lane, scoreBand)
        cell.tradesSinceRotation.incrementAndGet()
        cell.pnlSumSinceRotation.addAndGet((pnlPct * 100).toLong())
        // V5.0.6576 §P0-3 — canonical classifier (was pnlPct > 0.0 else LOSS).
        val outcomeClass6576 = com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(pnlPct)
        when (outcomeClass6576) {
            com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.WIN -> cell.winsSinceRotation.incrementAndGet()
            com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.LOSS -> cell.lossesSinceRotation.incrementAndGet()
            com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.BREAKEVEN -> {
                // Breakeven neither wins nor loses — recorded only as a trade.
                try { PipelineHealthCollector.labelInc("TACTIC_BREAKEVEN_6576") } catch (_: Throwable) {}
            }
        }

        val tradesIn = cell.tradesSinceRotation.get()
        val losses = cell.lossesSinceRotation.get()
        val lossRate = if (tradesIn > 0) losses.toDouble() / tradesIn else 0.0
        val meanPnl = if (tradesIn > 0) (cell.pnlSumSinceRotation.get().toDouble() / 100.0) / tradesIn else 0.0

        // V5.0.3821 — post-pivot fail-fast. Do this BEFORE Bayesian/normal fast
        // gates because once a non-initial tactic instantly goes 0/4, waiting for
        // 8 or 25 closes is needless bleed. This is a tactic rotation only.
        val alreadyPivoted = cell.tactic.get() != Tactic.MOMENTUM.ordinal || cell.lastRotationReason.get() != "initial"

        // V5.0.6373 — TRADE-ONE CATASTROPHIC. Fires BEFORE every other gate,
        // regardless of alreadyPivoted. A single n=1 close with pnlPct <= -90%
        // is a rug/critical-loss signal — the operator's snapshot showed n=1
        // μ=-97% lanes sitting on their pivoted tactic for 5+ hours before the
        // magnitude gate could arm at n=2. Any tactic rotates NOW.
        if (tradesIn == 1 && pnlPct <= TRADE_ONE_CATASTROPHIC_PNL) {
            rotate(lane, scoreBand, cell, "trade1-catastrophic pnl=${"%+.1f".format(pnlPct)}% n=1")
            return
        }

        // V5.0.6374 — AGGREGATE-BAD-BAND. Fires regardless of alreadyPivoted so
        // long-tail bleeders (e.g. MOONSHOT|S41-60 REACCUMULATION 15W/52L on
        // 67 trades) cannot cling. Evaluated at the since-rotation window;
        // sweepAllBuckets / maybeRotateFromMemory covers lifetime memory.
        if (com.lifecyclebot.engine.cortex.LaneEvidence8077.lowWinRateNeedsPivot(tradesIn, lossRate, meanPnl)) {
            val wrPct = (1.0 - lossRate) * 100.0
            rotate(lane, scoreBand, cell, "agg-bad-band wr=${"%.0f".format(wrPct)}% lossRate=${"%.0f".format(lossRate * 100)}% n=$tradesIn")
            return
        }

        if (alreadyPivoted && tradesIn >= POST_PIVOT_FAST_MIN_SAMPLES && tradesIn < TRIAL_WINDOW &&
            lossRate >= POST_PIVOT_FAST_LOSS_RATE && meanPnl <= POST_PIVOT_FAST_MEAN_PNL) {
            rotate(lane, scoreBand, cell, "post-pivot-fast lossRate=${"%.0f".format(lossRate * 100)}% mean=${"%+.1f".format(meanPnl)}% n=$tradesIn")
            return
        }

        // V5.0.6367 — MAGNITUDE-TRIGGERED ROTATION. Rotate before waiting for
        // sample-count gates when observed loss magnitude is catastrophic. See
        // the constant block above for rationale — operator asked for self-
        // learning "from trade 1", so magnitude of evidence trumps count of
        // evidence. n>=2 gate prevents a single unlucky rug from tripping it.
        // Only fires when NOT alreadyPivoted so a bucket that just rotated
        // to PULLBACK isn't immediately rotated again by the same loss window
        // (post-pivot-fast handles subsequent rotations).
        if (!alreadyPivoted && tradesIn >= MAGNITUDE_MIN_SAMPLES && tradesIn < TRIAL_WINDOW &&
            lossRate >= MAGNITUDE_LOSS_RATE && meanPnl <= MAGNITUDE_MEAN_PNL) {
            rotate(lane, scoreBand, cell, "magnitude lossRate=${"%.0f".format(lossRate * 100)}% mean=${"%+.1f".format(meanPnl)}% n=$tradesIn")
            return
        }

        // V5.9.1563 — Bayesian early-stop. This is deliberately earlier than
        // FAST_ROTATION and probability-based instead of raw-threshold-only.
        if (tradesIn >= BAYES_MIN_SAMPLES && tradesIn < TRIAL_WINDOW && meanPnl <= BAYES_MEAN_PNL) {
            val probLosing = posteriorLossProbAbove(losses, cell.winsSinceRotation.get())
            if (probLosing >= BAYES_TRIGGER_PROB) {
                val targetPct = "%.0f".format(BAYES_LOSS_RATE_TARGET * 100)
                val probPct = "%.0f".format(probLosing * 100)
                val meanFmt = "%+.1f".format(meanPnl)
                rotate(lane, scoreBand, cell, "bayes P(loss>$targetPct%)=$probPct% mean=$meanFmt% n=$tradesIn")
                return
            }
        }

        // V5.9.1448 — FAST-ROTATION early path. Before the full TRIAL_WINDOW, a
        // bucket that is ALREADY catastrophically bad (>=FAST_MIN_SAMPLES closes,
        // >=FAST_LOSS_RATE loss, net-negative) rotates NOW instead of bleeding to 25.
        // This is what makes lanes self-pivot sooner; the normal thresholds below
        // remain for slower/borderline bleeds.
        if (tradesIn in FAST_MIN_SAMPLES until TRIAL_WINDOW) {
            if (lossRate >= FAST_LOSS_RATE && meanPnl <= FAST_MEAN_PNL) {
                rotate(lane, scoreBand, cell, "fast lossRate=${"%.0f".format(lossRate * 100)}% mean=${"%+.1f".format(meanPnl)}% n=$tradesIn")
                return
            }
        }

        // V5.0.7948 — POOLED LANE EVIDENCE. Every gate above reads this one (lane, band)
        // cohort, and the cohorts are mostly n=1, so no cohort ever reached 8 decisive
        // closes: 5.0.7947 had every cohort on MOMENTUM while LIVE regime=CHOP ran
        // WR=21.2% meanPnl=-4.37%. The lane's cohorts that are on the SAME tactic share
        // one question — is this tactic losing on this lane right now — so their
        // since-rotation closes are pooled, and this cohort rotates on the pooled verdict.
        pooledLaneBleed7948(lane, cell)?.let { why ->
            rotate(lane, scoreBand, cell, why)
            return
        }

        // Below the trial window (and not a fast-rotation case): keep accumulating.
        if (tradesIn < TRIAL_WINDOW) {
            persist(key(lane, scoreBand), cell)
            return
        }

        // V5.9.1370 — BLEEDER FIX. Two rotation conditions now (OR), and the
        // non-trigger branch no longer fully wipes the window.
        //  (1) original: hard bleed — lossRate>=75% AND mean<=-5% in this window.
        //  (2) NEW: persistent bleed — a bucket sitting JUST UNDER the hard trigger
        //      (e.g. 70% loss / -4% mean) used to reset to zero every 25 trades and
        //      bleed forever. Now if the bucket is clearly net-negative
        //      (mean<=-3% AND lossRate>=PERSIST_LOSS_RATE) over a LONGER accumulated
        //      window (>=PERSIST_WINDOW), rotate. The window only resets on a
        //      genuinely healthy read; a still-bleeding-but-sub-trigger bucket keeps
        //      its counters so the persistent-bleed math can mature. NEVER disables —
        //      only rotates the tactic (doctrine entry #18 / rule: rotate, don't kill).
        val hardBleed = lossRate >= LOSS_RATE_TRIGGER && meanPnl <= MEAN_PNL_TRIGGER
        val persistBleed = tradesIn >= PERSIST_WINDOW &&
            lossRate >= PERSIST_LOSS_RATE && meanPnl <= PERSIST_MEAN_PNL
        if (hardBleed || persistBleed) {
            val tag = if (hardBleed) "hard" else "persist"
            rotate(lane, scoreBand, cell, "$tag lossRate=${"%.0f".format(lossRate * 100)}% mean=${"%+.1f".format(meanPnl)}% n=$tradesIn")
        } else if (meanPnl > 0.0 && lossRate < 0.60) {
            // Genuinely healthy window — reset and watch forward cleanly.
            cell.tradesSinceRotation.set(0)
            cell.pnlSumSinceRotation.set(0L)
            cell.winsSinceRotation.set(0)
            cell.lossesSinceRotation.set(0)
            cell.trialStartedAt.set(System.currentTimeMillis())
            persist(key(lane, scoreBand), cell)
        } else {
            // Mediocre / still bleeding but under the hard trigger: KEEP counters so
            // the persistent-bleed window (2) can accumulate toward a rotation
            // instead of being wiped every TRIAL_WINDOW. Just persist and continue.
            persist(key(lane, scoreBand), cell)
        }
    }

    /**
     * External-driven rotation check — TacticSwitcher.maybeRotateFromMemory()
     * can be called periodically (e.g., from the bot loop) to pull stats from
     * LosingPatternMemory + ScoreExpectancyTracker so even quiet buckets get
     * re-evaluated when accumulated history shows poison.
     */
    fun maybeRotateFromMemory(lane: String, scoreBand: String) {
        val cell = getOrCreate(lane, scoreBand)
        // V5.9.1370 — was gated on cell.tradesSinceRotation>=MIN_SAMPLES, which
        // blocked exactly the QUIET buckets this memory-driven path exists to
        // catch (a bucket can be net-poison in accumulated history while its
        // since-rotation counter is tiny). The correct sample guard is the
        // MEMORY's own totalSamples below — that's what we're judging on.
        val st = try { LosingPatternMemory.combinedStats(lane, scoreBandToMidScore(scoreBand)) } catch (_: Throwable) { return }
        val totalSamples = st.wins + st.losses
        if (totalSamples < BAYES_MIN_SAMPLES) return
        val lossRate = if (totalSamples > 0) st.losses.toDouble() / totalSamples else 0.0
        val memBayesProb = if (totalSamples >= BAYES_MIN_SAMPLES && st.meanPnl <= BAYES_MEAN_PNL) {
            posteriorLossProbAbove(st.losses, st.wins)
        } else 0.0
        val memBayesBleed = memBayesProb >= BAYES_TRIGGER_PROB
        // Same OR semantics as the inline path, plus V5.9.1564 memory-sweep
        // Bayesian early-stop so existing bad buckets rotate without waiting
        // for a fresh close after app update.
        val hardBleed = lossRate >= LOSS_RATE_TRIGGER && st.meanPnl <= MEAN_PNL_TRIGGER
        val persistBleed = totalSamples >= PERSIST_WINDOW &&
            lossRate >= PERSIST_LOSS_RATE && st.meanPnl <= PERSIST_MEAN_PNL
        // V5.0.6374 — aggregate-bad-band on lifetime memory. Same threshold as
        // the inline gate but evaluated against LosingPatternMemory so quiet
        // buckets carrying a poison history rotate even without a fresh close.
        val aggBadBand = com.lifecyclebot.engine.cortex.LaneEvidence8077.lowWinRateNeedsPivot(totalSamples, lossRate, st.meanPnl)
        if (hardBleed || persistBleed || memBayesBleed || aggBadBand) {
            val tag = when {
                aggBadBand -> "mem-agg-bad-band"
                hardBleed -> "mem-hard"
                persistBleed -> "mem-persist"
                else -> {
                    val targetPct = "%.0f".format(BAYES_LOSS_RATE_TARGET * 100)
                    val probPct = "%.0f".format(memBayesProb * 100)
                    "mem-bayes P(loss>$targetPct%)=$probPct%"
                }
            }
            rotate(lane, scoreBand, cell, "$tag:lossRate=${"%.0f".format(lossRate * 100)}% μ=${"%+.1f".format(st.meanPnl)}% n=$totalSamples")
        }
    }

    /**
     * V5.9.1370 — periodic safety sweep. Re-evaluates EVERY known (lane, band)
     * bucket against accumulated LosingPatternMemory, so quiet/low-frequency
     * bleeders get rotated even when they aren't generating fresh closes fast
     * enough to trip the inline onTradeClosed window. Call from the bot loop on
     * a slow cadence (e.g. every ~30 ticks). Cheap: iterates the in-memory cell
     * keys; the heavy stats read is bounded inside LosingPatternMemory.
     */
    fun sweepAllBuckets() {
        val keys = cells.keys().toList()
        for (k in keys) {
            val parts = k.split("|")
            if (parts.size != 3 || parts[0] != com.lifecyclebot.engine.LearningEnvironment7835.mode()) continue
            try { maybeRotateFromMemory(parts[1], parts[2]) } catch (_: Throwable) {}
        }
    }

    private fun rotate(lane: String, scoreBand: String, cell: Cell, reason: String) {
        val k = key(lane, scoreBand)
        synchronized(mutex) {
            val current = cell.tactic.get()
            // V5.0.8323 — the lane's cheat sheet: rotate toward a FAVOURED setup's shape, past shapes only AVOIDED setups trade as.
            val next = try { com.lifecyclebot.engine.cortex.LaneCheatSheet8323.rotationTarget8323(lane, current, Tactic.values().size) { s -> seedTactic8049(lane, s).ordinal } } catch (_: Throwable) { (current + 1) % Tactic.values().size }
            cell.tactic.set(next)
            cell.tradesSinceRotation.set(0)
            cell.pnlSumSinceRotation.set(0L)
            cell.winsSinceRotation.set(0)
            cell.lossesSinceRotation.set(0)
            cell.trialStartedAt.set(System.currentTimeMillis())
            cell.lastRotationReason.set(reason)
            persist(k, cell)
            val prevName = Tactic.values()[current].name
            val nextName = Tactic.values()[next].name
            ErrorLogger.info(TAG, "🔄 TACTIC_ROTATE $k  $prevName → $nextName  ($reason)")
            try {
                PipelineHealthCollector.labelInc("TACTIC_ROTATE|$k|$nextName")
            } catch (_: Throwable) {}
            // V5.0.3822 — AUTONOMOUS_LAB_PIVOT_SEED. Rotating is the immediate
            // tactical pivot; seeding the lab gives autonomy a paper-only candidate
            // to invent/test the NEXT tactic shape. No LLM call here, no live authority,
            // no lane disable.
            if (reason.contains("post-pivot-fast", ignoreCase = true) || nextName == Tactic.LAB_PROPOSED.name) {
                try { com.lifecyclebot.engine.lab.LlmLabEngine.seedFromTacticFailure(lane, scoreBand, prevName, nextName, reason) } catch (_: Throwable) {}
            }
        }
    }

    /** Snapshot used by the dump renderer. */
    data class Snapshot(
        val key: String,
        val tactic: Tactic,
        val tradesSinceRotation: Int,
        val winsSinceRotation: Int,
        val lossesSinceRotation: Int,
        val meanPnlPct: Double,
        val ageMs: Long,
        val lastReason: String,
        val historicalTradesForCohort: Int,
        val historicalWinsForCohort: Int,
        val historicalMeanPnlPct: Double,
    )

    fun snapshotAll(): List<Snapshot> {
        val now = System.currentTimeMillis()
        return cells.entries.map { (k, c) ->
            val trades = c.tradesSinceRotation.get()
            val pnlMean = if (trades > 0) (c.pnlSumSinceRotation.get().toDouble() / 100.0) / trades else 0.0
            val historical = Tactic.values().map { entered -> historicalRow6567("$k|${entered.name}") }
            val histTrades = historical.sumOf { it.trades.get() }
            val histWins = historical.sumOf { it.wins.get() }
            val histMean = if (histTrades > 0)
                historical.sumOf { it.pnlBps.get() }.toDouble() / 100.0 / histTrades else 0.0
            Snapshot(
                key = k,
                tactic = Tactic.values()[c.tactic.get()],
                tradesSinceRotation = trades,
                winsSinceRotation = c.winsSinceRotation.get(),
                lossesSinceRotation = c.lossesSinceRotation.get(),
                meanPnlPct = pnlMean,
                ageMs = now - c.trialStartedAt.get(),
                lastReason = c.lastRotationReason.get() ?: "",
                historicalTradesForCohort = histTrades,
                historicalWinsForCohort = histWins,
                historicalMeanPnlPct = histMean,
            )
        }.sortedByDescending { it.tradesSinceRotation }
    }

    private fun persist(key: String, cell: Cell) {
        try {
            val json = """{"t":${cell.tactic.get()},"start":${cell.trialStartedAt.get()},"n":${cell.tradesSinceRotation.get()},"pnl":${cell.pnlSumSinceRotation.get()},"w":${cell.winsSinceRotation.get()},"l":${cell.lossesSinceRotation.get()},"r":"${cell.lastRotationReason.get()?.replace("\"", "")?.take(80) ?: ""}"}"""
            LearningPersistence.save("tactic_$key", json)
        } catch (_: Throwable) {}
    }

    private fun loadFromPersistenceIfAny(key: String, cell: Cell) {
        try {
            val raw = LearningPersistence.load("tactic_$key") ?: return
            com.lifecyclebot.engine.Rx9764.of(""""t":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                if (it in Tactic.values().indices) cell.tactic.set(it)
            }
            com.lifecyclebot.engine.Rx9764.of(""""start":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { cell.trialStartedAt.set(it) }
            com.lifecyclebot.engine.Rx9764.of(""""n":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { cell.tradesSinceRotation.set(it) }
            com.lifecyclebot.engine.Rx9764.of(""""pnl":(-?\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { cell.pnlSumSinceRotation.set(it) }
            com.lifecyclebot.engine.Rx9764.of(""""w":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { cell.winsSinceRotation.set(it) }
            com.lifecyclebot.engine.Rx9764.of(""""l":(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { cell.lossesSinceRotation.set(it) }
            com.lifecyclebot.engine.Rx9764.of(""""r":"([^"]*)"""").find(raw)?.groupValues?.getOrNull(1)?.let { cell.lastRotationReason.set(it) }
            val n6495 = cell.tradesSinceRotation.get()
            val sum6495 = cell.pnlSumSinceRotation.get()
            val mean6495 = if (n6495 > 0) (sum6495.toDouble() / 100.0) / n6495 else 0.0
            val persistedSane6495 = n6495 >= 0 && cell.winsSinceRotation.get() >= 0 && cell.lossesSinceRotation.get() >= 0 &&
                cell.winsSinceRotation.get() + cell.lossesSinceRotation.get() <= n6495 &&
                com.lifecyclebot.engine.LearningPnlSanitizer.inspectPct(mean6495, "TacticSwitcher.persisted/$key", emit = false).ok
            if (!persistedSane6495) {
                cell.tradesSinceRotation.set(0); cell.pnlSumSinceRotation.set(0L)
                cell.winsSinceRotation.set(0); cell.lossesSinceRotation.set(0)
                cell.lastRotationReason.set("persisted_economics_quarantined_6495")
                persist(key, cell)
                try { PipelineHealthCollector.labelInc("TACTIC_PERSISTED_ECONOMICS_QUARANTINED_6495") } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.6382 — COLD-BOOT RAW-JOURNAL RE-DERIVE (operator directive: purge phantom
     * mu drift). Prior versions retained `pnlSumSinceRotation` / `wins` / `losses`
     * from pre-V5.0.6373d builds whose expectancy math was off by 100× (basis-points
     * inflation), producing snapshots like MOONSHOT|S41-60 REACCUMULATION μ=+159%
     * at 15% WR — mathematically impossible. Bayesian and post-pivot gates were
     * reading these phantom values and refusing to rotate broken tactics.
     *
     * This function is called ONCE from BotService.onCreate (after TradeHistoryStore.init
     * and LearningPersistence.init). It reads the raw SQLite journal, groups closed
     * trades by (canon-lane | scoreBand) matching the persisted cell keys, and
     * OVERWRITES each cell's window counters so the switcher's internal μ matches
     * lifetime journal reality. `tactic` and `trialStartedAt` are preserved so an
     * in-flight rotation trial isn't wiped mid-window. If the persisted μ was
     * already correct, the overwrite is a no-op numerically.
     *
     * Fail-safe: any exception is swallowed. This is a repair, not a hard init.
     */
    fun rederiveFromRawJournal6382() {
        // Raw journal legs cannot reconstruct the entry tactic's trial or its mode.
        // Persisted canonical outcome cells are the sole training authority.
    }

    private fun scoreBandToMidScore(band: String): Int = when (band.uppercase()) {
        "S0-10" -> 5
        "S11-25" -> 18
        "S26-40" -> 33
        "S41-60" -> 50
        "S61+" -> 70
        else -> 30
    }

    // ────────────────────────────────────────────────────────────────────────
    // V5.9.1334 — LAB-PROPOSED TACTICS
    //
    // When a bucket rotates to Tactic.LAB_PROPOSED, the switcher asks the
    // LLM Lab for its best paper-proven strategy matching the current lane
    // + score band. If the lab has nothing proven yet, LAB_PROPOSED falls
    // back to MOMENTUM-shape (graceful degrade — never disable).
    //
    // Promotion bar (a lab strategy is "tactic-ready"):
    //   • status = PROMOTED  (already user-promoted in the lab)  OR
    //   • status = ACTIVE AND paperTrades >= 30 AND winRate% >= 45%
    //
    // The switcher reads this purely via LlmLabStore — no writes — so the
    // lab remains the sole author of strategy state.
    // ────────────────────────────────────────────────────────────────────────

    data class LabTacticShape(
        val strategyId: String,
        val strategyName: String,
        val entryScoreMin: Int,
        val takeProfitPct: Double,
        val stopLossPct: Double,
        val maxHoldMins: Int,
        val rationale: String,
    )

    /** Best lab-proven shape for the given (lane, scoreBand), or null. */
    fun labShapeFor(lane: String, scoreBand: String): LabTacticShape? {
        return try {
            val midScore = scoreBandToMidScore(scoreBand)
            val asset = laneToLabAsset(lane)
            val all = com.lifecyclebot.engine.lab.LlmLabStore.allStrategies()
            val ready = all.filter { s ->
                val statusOk = s.status == com.lifecyclebot.engine.lab.LabStrategyStatus.PROMOTED ||
                    (s.status == com.lifecyclebot.engine.lab.LabStrategyStatus.ACTIVE &&
                        s.paperTrades >= 30 && s.winRatePct() >= 45.0)
                val assetOk = s.asset == com.lifecyclebot.engine.lab.LabAssetClass.ANY || s.asset == asset
                val scoreOk = midScore >= (s.entryScoreMin - 8)   // small overlap tolerance
                statusOk && assetOk && scoreOk
            }
            if (ready.isEmpty()) return null
            val best = ready.maxByOrNull { it.paperPnlSol / it.paperTrades.coerceAtLeast(1).toDouble() } ?: return null
            LabTacticShape(
                strategyId = best.id,
                strategyName = best.name,
                entryScoreMin = best.entryScoreMin,
                takeProfitPct = best.takeProfitPct,
                stopLossPct = best.stopLossPct,
                maxHoldMins = best.maxHoldMins,
                rationale = best.rationale.take(120),
            )
        } catch (_: Throwable) { null }
    }

    private fun laneToLabAsset(lane: String): com.lifecyclebot.engine.lab.LabAssetClass {
        val L = lane.uppercase()
        return when {
            L.contains("SHIT") || L.contains("MEME") || L.contains("MOONSHOT") ->
                com.lifecyclebot.engine.lab.LabAssetClass.MEME
            L.contains("BLUECHIP") || L.contains("CRYPTO") || L.contains("ALT") ->
                com.lifecyclebot.engine.lab.LabAssetClass.ALT
            L.contains("STOCK") || L.contains("EQUITY") ->
                com.lifecyclebot.engine.lab.LabAssetClass.STOCK
            L.contains("FOREX") -> com.lifecyclebot.engine.lab.LabAssetClass.FOREX
            L.contains("METAL") -> com.lifecyclebot.engine.lab.LabAssetClass.METAL
            L.contains("COMMOD") -> com.lifecyclebot.engine.lab.LabAssetClass.COMMODITY
            L.contains("MARKET") -> com.lifecyclebot.engine.lab.LabAssetClass.MARKETS
            else -> com.lifecyclebot.engine.lab.LabAssetClass.ANY
        }
    }
}
