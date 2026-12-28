package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.chart.StructureTracker7962
import com.lifecyclebot.engine.cortex.CortexLedger7885
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7967 — GRAB THE RUNNER, HOLD THE RUNNER.
 *
 * Owner, 5.0.7964 live: "why couldn't it buy at 6k like I did, hold to 100k and sell" —
 * Spiralism (7veu…pump) ran $6k -> $104k in under 40 minutes. The bot's own labels already
 * name the cell: pump.fun coins at $10k-$100k mcap under 15 minutes old read +160% net at the
 * 5-minute mark (n49 MOONSHOT, n36 SHITCOIN), while the bot refused 3,098 of 3,228 decisions
 * and, when it did buy, sold 60% at +40% and stopped out on -20% shakeouts (Frank: stopped,
 * then ran ~7x).
 *
 * GRAB: a candidate whose decision cell is PROVEN to run (its own forward labels: n >= 20,
 * mean - SE >= +20% net) and whose chart is FIRMING right now (StructureTracker7962: a run of
 * 2+ higher swings, a higher low, not broken, buyers >= 55% of recent volume when the tape
 * knows) is a buy. It rides the chart reader's admit path past every learned / plan / budget
 * refusal; hard safety (safety-tier HARD_BLOCK, Mayhem, dev sold) still refuses. Size is
 * raised to 2x (inside the existing 2.5x cap).
 *
 * HOLD: a grabbed position runs the owner's play instead of the scalp ladder: 25% of the
 * current holding at +100%, 18% of what remains at +400%, 67% of what remains at +900%; every soft exit
 * (profit locks, trails, early-rug backstops, tick floors, catastrophe stops above -35%) is
 * deferred while the 1-minute structure holds; it exits on the structure break (the first
 * lower low after the run), at -35%, or on rug / dev / liquidity evidence.
 *
 * LEARNS: every grab is graded 30 minutes later on the same tape; once 20 grabs show a
 * negative mean (mean + SE < 0) the admit stands down (signals keep being graded, and it
 * re-arms when the record recovers). Every coin the bot SAW and refused that went on to
 * +400% is recorded with the refusal reason that cost it (missed-runner audit).
 */
object RunnerGrab7967 {
    private val RUNNER_LANES = listOf("MOONSHOT", "SHITCOIN", "EXPRESS")
    private const val PROVEN_MIN_N = 20
    private const val PROVEN_MARGIN_PCT = 20.0
    private const val MIN_BUY_SHARE = 0.55
    private const val HOLD_WINDOW_MS = 6L * 3_600_000L
    private const val HARD_STOP_PCT = -35.0
    private const val GRADE_AFTER_MS = 30L * 60_000L
    private const val SELL_RETRY_MS = 20_000L
    private const val MISSED_PEAK_PCT = 400.0
    /** The owner's ladder for a grabbed runner: (gross %, fraction of the CURRENT holding sold). */
    // V5.0.8644 — The prior 30/35/35-of-remainder ladder captured only ~+387 % on a gradual 10x
    // followed by the 45 % doctrine trail (+450 %), after SpikeCapture7943's 5 % tier-fill penalty.
    // 25/18/67 returns the original stake by the 5x rung even after that penalty (1.11625x initial
    // stake in confirmed-tier proceeds), preserves 61.5 % of the original bag for a 10x opportunity,
    // then retains 20.295 % as a moonbag, above RunnerExitContract8136's 20 % reserve. Unlike 70 %, the
    // 67 % final rung is not silently cut by the LIVE share-budget guard. The modeled gradual 10x/trail
    // whole-position capture is +514.695 % after tier slippage, or ~+509 % with 5 % trailing-fill slippage.
    // These are *potential* exit economics, NOT predicted live winners or executable fill guarantees.
    // V5.0.8873 §THE_LADDER_RIDES_PAST_10X — owner, 20 Nov: "there are 60,000% profit opportunities out there. literally
    // everyday" / "fuck 4x. I want it to look far far beyond that". The +900 % rung sold 67 % of what remained, so 80 % of the
    // original bag was gone by 10x and only the 20 % moonbag saw 30x, 100x or 600x (the 8726 test recorded it: a 25x move
    // banked about 8x). Measured on the owner's launch-hour exports (13 files, 12-20 Nov, 5,886 one-hour paths after the 8748
    // spike rule and a unit-jump filter; two-close peaks; 5 % fill slip a rung): a unit held from the 10x rung on the doctrine
    // trail was worth 1.87x what the rung sold it for (68 % of the 149 paths that reached 10x beat the rung; 1.77x and 66 %
    // from 20x), and within the hour most of those paths were still running. The 2x and 5x rungs are unchanged — the stake
    // is back by 5x (1.116x after slip), so everything above 5x is house money. From 10x the ladder sells a quarter of what
    // remains at 10x, 30x and 100x and 22 % at 300x, leaving 20.24 % of the original, above RunnerExitContract8136's 20 %
    // residual reserve (no rung is ever clamped), riding the unchanged 45 % doctrine trail. On the same paths: +13.3 % ->
    // +17.1 % a position over all 5,886; better on 95 of the 129 paths that peaked at 10x or more (+1.72x a position); the
    // worst 10x+ path 2.84x (was 5.15x). Straight run-ups that collapse (the 8726 replay): 10x 6.4 -> 5.2x, 30x 8.5 -> 11.7x,
    // 100x 16.0 -> 28.5x, 300x 37.3 -> 63.9x, 600x 69.3 -> 95.7x. Widening the trail from 45 % to 60 % above 5x was measured
    // on the same paths and moved nothing (1.94x vs 1.95x of the rung from 5x), so the trail is not touched.
    val TIERS_7967: List<Pair<Double, Double>> = listOf(
        100.0 to 0.25, 400.0 to 0.18, 900.0 to 0.25, 2_900.0 to 0.25, 9_900.0 to 0.25, 29_900.0 to 0.22,
    )

    private val grabbed = ConcurrentHashMap<String, Long>()                  // mint -> first grab
    private val signals = ConcurrentHashMap<String, Pair<Double, Long>>()     // mint -> (px, at) awaiting grade
    private val record = CortexLedger7885.realisedStat8187()  // V5.0.8187 — realised: read raw
    private val lastSell = RunnerDispatch(SELL_RETRY_MS)
    private val missedByReason = ConcurrentHashMap<String, AtomicLong>()
    private val missedRecent = java.util.ArrayDeque<String>()
    private val missedSeen = ConcurrentHashMap<String, Long>()
    private val grabs = AtomicLong(0)
    private val deferred = AtomicLong(0)
    private val exitsTaken = AtomicLong(0)
    private val caught = AtomicLong(0)

    // ── pure ──

    /** Pure: a decision cell proven to run (n >= 20, mean - SE >= +20% net at the 5-minute read). */
    fun provenCell7967(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= PROVEN_MIN_N && meanPct.isFinite() && sePct.isFinite() && meanPct - sePct >= PROVEN_MARGIN_PCT

    /** Pure: the chart is firming — 2+ higher swings, a higher low, unbroken, buyers dominate when known. */
    fun firming7967(r: StructureTracker7962.Read7962?): Boolean =
        r != null && r.hhHl >= 2 && r.higherLow && !r.brokeStructure &&
            r.lastLow.isFinite() && r.lastClose >= r.lastLow &&
            (!r.buyShare.isFinite() || r.buyShare >= MIN_BUY_SHARE)

    /**
     * Pure. V5.0.7970 — a cell clears the owner's round-trip bar: 20+ labels and the
     * 5-minute net return minus one standard error at or above +15%.
     */
    fun cellClearsBar7970(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= PROVEN_MIN_N && meanPct.isFinite() && sePct.isFinite() && meanPct - sePct >= 15.0

    /**
     * Pure. V5.0.7970 — the chart is not breaking down: no 1m structure break and sellers
     * not dominating the tape (buyers >= 45% when known). Unknown structure (a coin too young
     * for swings) does not refuse — the proven cell's labels were earned at decision time.
     */
    fun notBreaking7970(r: StructureTracker7962.Read7962?): Boolean =
        r == null || (!r.brokeStructure && (!r.buyShare.isFinite() || r.buyShare >= 0.45))

    /** Pure: has the grab record proven it loses (n >= 20, mean + SE < 0)? */
    fun recordStandsDown7967(st: CortexLedger7885.Stat): Boolean {
        if (st.n < 20.0) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        return st.mean() + se < 0.0
    }

    /**
     * Pure. V5.0.7991 — does a held runner keep deferring soft exits? Green: yes. Red: only within
     * its first [SHAKEOUT_MS_7991] and above [SHAKEOUT_FLOOR_PCT_7991]. 5.0.7985..7990: 779 soft
     * exits deferred in 10 minutes, and losers rode to the -35..-40% floors (TICK_HARD_FLOOR_-38PCT,
     * CATASTROPHIC_-40PCT) while every proven-cell or specialist admit counted as a runner.
     */
    fun holdsThrough7991(grossPct: Double, ageMs: Long): Boolean =
        grossPct.isFinite() && (grossPct >= 0.0 || (grossPct > SHAKEOUT_FLOOR_PCT_7991 && ageMs in 0L until SHAKEOUT_MS_7991))
    private const val SHAKEOUT_MS_7991 = 3L * 60_000L
    private const val SHAKEOUT_FLOOR_PCT_7991 = -15.0

    /**
     * Pure: is [reason] an exit a held runner defers while its structure stands and it is above
     * [HARD_STOP_PCT]? Integrity exits (rug, dev, liquidity, honeypot, freeze, dead, manual) and
     * this module's own exits always pass.
     */
    fun deferrable7967(reason: String, grossPct: Double): Boolean {
        if (!grossPct.isFinite() || grossPct <= HARD_STOP_PCT) return false
        val r = reason.uppercase()
        // V5.0.7969 — the early-rug BACKSTOP is a soft -10% tick exit, not rug evidence.
        if (r.contains("EARLY_RUG_BACKSTOP")) return true
        // V5.0.8136 — tier 1 (RunnerExitContract8136) is never held: the word list below missed REFLEX_LIQ_DRAIN, LP_PULL,
        // CANNOT_SELL and MINT_AUTH exits, so a green runner deferred a drained pool's exit while its structure "stood".
        if (RunnerExitContract8136.emergency8136(r)) return false
        // V5.0.8008 — capital-preservation exits (catastrophe family, wallet drain, kill switch) are never held.
        if (com.lifecyclebot.engine.sell.ProtectiveExitClass7807.of(r) == com.lifecyclebot.engine.sell.ProtectiveExitClass7807.Priority.CAPITAL_PRESERVATION) return false
        val integrity = listOf("RUG", "DEV_", "DEV SOLD", "LIQUIDITY", "HONEYPOT", "FREEZE", "FROZEN", "DEAD", "MANUAL",
            "RUNNER_", "LIFECYCLE_PROFIT_", "STRUCTURE_BREAK", "SPIKE_CAPTURE", "ZERO_BALANCE", "ORPHAN", "INVARIANT", "STARTUP_SWEEP")
        return integrity.none { r.contains(it) }
    }

    // ── grab ──

    private fun stat(lane: String, ts: TokenState, nowMs: Long): ForwardReturnLabeler7731.CellStat? =
        try { ForwardReturnLabeler7731.cellStatFor(ts, lane, nowMs) } catch (_: Throwable) { null }

    /** The proven runner cell this token sits in now, or null. */
    private fun provenCellFor(ts: TokenState, nowMs: Long): String? = RUNNER_LANES.firstNotNullOfOrNull { l ->
        // V5.0.8290 — an OUTLIER_SUSPECT cell (RobustLabelRead8185) is not a proven runner cell.
        stat(l, ts, nowMs)?.takeIf { !it.outlierSuspect8185 && provenCell7967(it.n60, it.meanNet60Pct, it.stderr60Pct) }?.key
    }

    /**
     * V5.0.8280 §RUNNER_BANKING — the proven cell's conservative 60 m target (mean − SE, net %) for a token the bot
     * HOLDS, or null when no runner cell of this coin is proven. Executor's first profit rung (capital recovery) fires
     * there instead of the 2x default: the record says what this cell pays; the remainder rides free.
     */
    fun provenCellTargetPct8280(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double? =
        RUNNER_LANES.firstNotNullOfOrNull { l ->
            stat(l, ts, nowMs)?.takeIf { provenCell7967(it.n60, it.meanNet60Pct, it.stderr60Pct) }
                ?.let { it.meanNet60Pct - it.stderr60Pct }
        }

    /** Pure (V5.0.8280): the first rung multiple — the proven cell target when it is below the lane default, never under 1.2x. */
    fun firstRungMultiple8280(defaultMultiple: Double, provenTargetPct: Double?): Double =
        if (provenTargetPct == null || !provenTargetPct.isFinite()) defaultMultiple
        else minOf(defaultMultiple, (1.0 + provenTargetPct / 100.0).coerceAtLeast(FIRST_RUNG_MIN_MULTIPLE_8280))

    const val FIRST_RUNG_MIN_MULTIPLE_8280 = 1.2

    /** V5.0.8260 — a runner cell this coin sits in whose 60 m record is a proven loss (mean + 2·SE < 0 at n≥10). */
    private fun losingCellFor8260(ts: TokenState, nowMs: Long): String? = RUNNER_LANES.firstNotNullOfOrNull { l ->
        stat(l, ts, nowMs)?.takeIf { it.n60 >= 10 && it.stderr60Pct.isFinite() && it.meanNet60Pct + 2.0 * it.stderr60Pct < 0.0 }?.key
    }

    /**
     * V5.0.8260 — the forming runner on an unlearned book. [grab7967] needs a proven cell, so a reset or thin book
     * could never grab the +600% coins it identified. A coin that is safe, not in Mayhem, firming or standing, and in
     * no proven-losing runner cell is the runner lanes' own qualification: it is admitted natively (critical facts,
     * fresh price, economics, hard safety still bind in [CandidateAdmission8136]). Never a bypass of a proven loss.
     */
    /** Pure (V5.0.8270): an unlearned forming runner needs an OBSERVED read that is firming, or an observed 60 m run standing. */
    fun formingStructure8270(r15: StructureTracker7962.Read7962?, r60: StructureTracker7962.Read7962?): Boolean =
        (r15 != null && r15.buyShare >= MIN_BUY_SHARE && firming7967(r15)) ||
            (r60 != null && r60.buyShare >= MIN_BUY_SHARE && !r60.brokeStructure &&
                r60.hhHl > 0 && r60.lastLow.isFinite() && r60.lastClose > r60.lastLow)

    /**
     * V5.0.9846 (R308): this coin's own run now. An observed forming structure (formingStructure8270, or a fresh RunTape8293
     * run on its trades) and its own buyers arriving in its current wave, not at the top of it (ChartDirection9607.runNow9840).
     */
    internal fun ownRun9846(ts: TokenState, nowMs: Long): Boolean {
        val (r15, r60) = if (StructureTracker7962.hasCurrentEntryMark8506(ts.mint, nowMs))
            StructureTracker7962.reads7967(ts.mint, nowMs) else null to null
        val forming = formingStructure8270(r15, r60) || (try { RunTape8293.fresh8293(ts.mint, nowMs) } catch (_: Throwable) { false })
        return ownRunPure9846(forming, forming && (try { com.lifecyclebot.engine.truth.ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }))
    }

    /** Pure (V5.0.9846, R308): a grab is the coin's observed forming structure and its own buyers now, both. */
    fun ownRunPure9846(formingObserved: Boolean, ownBuyersNow: Boolean): Boolean = formingObserved && ownBuyersNow

    fun formingNative8260(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        val mint = ts.mint
        if (mint.isBlank() || ts.position.isOpen) return null
        if (ts.safety.tier == SafetyTier.HARD_BLOCK) return null
        if (try { MayhemMode7943.liveRefusal(ts, nowMs) } catch (_: Throwable) { null } != null) return null
        if (provenCellFor(ts, nowMs) != null) return null
        // V5.0.9846 (R308): a lane cell's pooled losing record no longer refuses this coin's forming run; it is counted only.
        if (losingCellFor8260(ts, nowMs) != null) try { PipelineHealthCollector.labelInc("RUNNER_FORMING_IN_LOSING_CELL_9846") } catch (_: Throwable) {}
        // V5.0.8270 — missing structure proves nothing: standing7970 treats an ABSENT 60 m read as "not breaking",
        // which is right for a grab in a PROVEN cell but cannot witness an unlearned forming runner. A read must exist.
        val (r15, r60) = if (StructureTracker7962.hasCurrentEntryMark8506(mint, nowMs))
            StructureTracker7962.reads7967(mint, nowMs) else null to null
        // V5.0.8293 — a fresh RunTape8293 detection (10+ executed prints, buyers >= 60% of SOL, +15..150% off the low,
        // near the high, still rising) is an OBSERVED forming read on the trades themselves; its own record stands it down.
        val tape8293 = !formingStructure8270(r15, r60) && RunTape8293.fresh8293(mint, nowMs)
        if (!formingStructure8270(r15, r60) && !tape8293) return null
        if (tape8293) try { PipelineHealthCollector.labelInc("RUNNER_FORMING_TAPE_8293") } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("RUNNER_FORMING_NATIVE_8260") } catch (_: Throwable) {}
        return "RUNNER_FORMING_8260"
    }

    /**
     * V5.0.8245 — the grab as admission evidence: the proven runner cell's record (key, n, mean, SE at 60 m) when this
     * coin is a grab right now ([grab7967]: safety, Mayhem, proven cell, firming / not breaking, record standing).
     * CandidateAdmission8136 reads it as candidate-specific positive evidence beside the setup / cell records, so a
     * forming runner is judged on it instead of deferring on an optional input (8241: ZFROG +129,601% DATA_INCOMPLETE).
     */
    fun grabEvidence8245(ts: TokenState, nowMs: Long = System.currentTimeMillis()): GrabEvidence8245? {
        if (!grab7967(ts.mint, nowMs)) return null
        val st = RUNNER_LANES.firstNotNullOfOrNull { l -> stat(l, ts, nowMs)?.takeIf { !it.outlierSuspect8185 && provenCell7967(it.n60, it.meanNet60Pct, it.stderr60Pct) } } ?: return null  // V5.0.8290
        return GrabEvidence8245(st.key, st.n60, st.meanNet60Pct, st.stderr60Pct)
    }

    data class GrabEvidence8245(val key: String, val n: Int, val meanNetPct: Double, val sePct: Double)

    /**
     * LiveEdgeGate7877: a lane-wide "no setup fired, proven losing" record yields to the
     * narrower cell this token sits in when that cell clears +15% net after one SE.
     * The aggregate contains the cell; the cell is the more specific measurement.
     */
    fun cellBeatsLane7970(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = stat(lane, ts, nowMs) ?: return false
        if (st.outlierSuspect8185) return false   // V5.0.8290 — a suspect cell beats nothing
        val ok = cellClearsBar7970(st.n60, st.meanNet60Pct, st.stderr60Pct)
        if (ok) try { PipelineHealthCollector.labelInc("CELL_BEATS_LANE_7970_${lane.uppercase()}") } catch (_: Throwable) {}
        return ok
    }

    /**
     * LiveEdgeGate7877: a live admit (any path) of a token in a proven runner cell is held
     * like a grab — any buy can become the runner, so it gets the runner ladder and the
     * soft-exit deferral while its 1m structure stands.
     */
    fun noteAdmit7970(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (ts.position.isOpen) return false
        provenCellFor(ts, nowMs) ?: return false
        if (grabbed.containsKey(ts.mint)) return true
        grabbed[ts.mint] = nowMs
        val px = ts.lastPrice
        if (px.isFinite() && px > 0.0 && signals.size < 2_000) signals.putIfAbsent(ts.mint, px to nowMs)
        // V5.0.8293 — held-admit signals were never graded (gradeDue ran only past a successful grab): record30m=none.
        ensureRecord7989(); gradeDue(nowMs)
        heldAdmits.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("RUNNER_HOLD_ON_ADMIT_7970")
            PipelineHealthCollector.labelInc("RUNNER_FUNNEL_8254_DETECTED")
        } catch (_: Throwable) {}
        return true
    }
    private val heldAdmits = AtomicLong(0)

    /** V5.0.7977 — MemoryGuard7977: forget grabs older than the hold window and stale add state. */
    fun trim7977() {
        val now = System.currentTimeMillis()
        grabbed.entries.removeIf { now - it.value > HOLD_WINDOW_MS }
        addState.clear()
        lastSell.trim(now)
    }

    /** V5.0.7972 — LiveEdgeGate7877: a specialist whose labels run is held like a grab. */
    fun holdAsRunner7972(ts: TokenState, nowMs: Long = System.currentTimeMillis()) {
        if (ts.position.isOpen || grabbed.putIfAbsent(ts.mint, nowMs) != null) return
        heldAdmits.incrementAndGet()
        try { PipelineHealthCollector.labelInc("RUNNER_HOLD_SPECIALIST_7972") } catch (_: Throwable) {}
    }

    private fun firmingNow(mint: String, nowMs: Long): Boolean {
        val (r15, r60) = StructureTracker7962.reads7967(mint, nowMs)
        return firming7967(r15) || firming7967(r60)
    }

    /**
     * ChartReader7950.saysBuy / admitsLive: a forming runner in a proven cell. Hard safety refuses.
     * Called on the admission path; reads are cached and O(1)-ish.
     */
    fun grab7967(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank()) return false
        gradeSoon8293(nowMs)
        val ts = try { BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: return false
        if (ts.position.isOpen) return false
        if (ts.safety.tier == SafetyTier.HARD_BLOCK) return false
        if (try { MayhemMode7943.liveRefusal(ts, nowMs) } catch (_: Throwable) { null } != null) return false
        // V5.0.7968 — a dev sale does not stop a grab (devs sell to side wallets).
        // V5.0.9846 §THE_GRAB_IS_THE_COINS_OWN_RUN (R308) — owner, 28 Dec 2026: "0 averages should have influence. aggregate
        //    data and scoring is banned"; "hundreds of features... sit dormant". The grab needed a PROVEN CELL (n >= 20 coins of
        //    its lane, mean - SE >= +20 % at 60 min), a pooled record, and grabbed 0 times in the 27 Dec 21:57, 28 Dec 23:04
        //    and 29 Dec 01:16 reports, so the 20 Nov 10x ladder rarely got its coin. A grab is now this coin's own run: an
        //    OBSERVED forming structure (firming 15 s / standing 60 m with buyers >= 55 %, or a fresh RunTape8293 run on the
        //    trades) and its own buyers arriving in its current wave, not at the top of it (ChartDirection9607.runNow9840,
        //    R276). Hard safety and Mayhem refuse above; R276 at signing, the stage read and safety still bind after.
        //    was: provenCellFor(ts, nowMs) ?: return false; if (!firmingNow(mint, nowMs) && !standing7970(mint, nowMs)) return false
        if (!ownRun9846(ts, nowMs)) return false
        // Graded whether or not the admit is live.
        val px = ts.lastPrice
        if (px.isFinite() && px > 0.0 && signals.size < 2_000) signals.putIfAbsent(mint, px to nowMs)
        ensureRecord7989()
        gradeDue(nowMs)
        // V5.0.9846 (R308): the grab's pooled 30-minute record is kept and reported; it no longer stands a coin's grab down.
        if (synchronized(record) { recordStandsDown7967(record) }) try { PipelineHealthCollector.labelInc("RUNNER_GRAB_RECORD_NEGATIVE_9846") } catch (_: Throwable) {}
        if (grabbed.putIfAbsent(mint, nowMs) == null) {
            grabs.incrementAndGet()
            if (grabbed.size > 2_000) grabbed.entries.removeIf { nowMs - it.value > HOLD_WINDOW_MS }
            try {
                PipelineHealthCollector.labelInc("RUNNER_GRAB_7967")
                ForensicLogger.lifecycle("RUNNER_GRAB_7967", "mint=${mint.take(10)} sym=${ts.symbol} mcap=${ts.lastMcap.toInt()} px=$px action=admit_and_hold")
            } catch (_: Throwable) {}
        }
        return true
    }

    /** Grade every grab signal whose 30-minute horizon has passed, on the structure tape. */
    private fun gradeDue(nowMs: Long) {
        for ((mint, sig) in signals.entries.toList()) {
            val (px, at) = sig
            if (nowMs - at < GRADE_AFTER_MS) continue
            signals.remove(mint)
            // V5.0.8293 — the same fallback RunnerPlay8018 uses (a fresh mark inside the horizon); a lost grade is counted.
            val later = try { StructureTracker7962.markAt7962(mint, at + GRADE_AFTER_MS) } catch (_: Throwable) { null }
                ?: try { BotService.status.tokens[mint]?.takeIf { nowMs - it.lastPriceUpdate in 0L..120_000L && nowMs - at <= GRADE_AFTER_MS + 120_000L }?.lastPrice } catch (_: Throwable) { null }
                ?: run { gradesLost8293.incrementAndGet(); null } ?: continue
            if (!(later > 0.0) || !(px > 0.0)) continue
            val r = later / px
            if (r < 0.01 || r > 200.0) continue
            val g = ((r - 1.0) * 100.0).coerceIn(-100.0, 1_000.0)
            synchronized(record) { record.add(g, g >= 100.0) }
            saveRecord7989()
        }
    }

    private val gradesLost8293 = AtomicLong(0)
    private val lastGradeAt8293 = AtomicLong(0)

    /** V5.0.8293 — grade due signals at most every 30 s from the hot path, whatever this call decides. */
    private fun gradeSoon8293(nowMs: Long) {
        val last = lastGradeAt8293.get()
        if (nowMs - last < 30_000L || !lastGradeAt8293.compareAndSet(last, nowMs)) return
        try { ensureRecord7989(); gradeDue(nowMs) } catch (_: Throwable) {}
    }

    // ── V5.0.7989 — the grab's own record survives restarts ──
    // It lived only in memory, and every build install restarted it at zero, so the stand-down
    // (20 grades, mean + SE < 0) could never engage: 5.0.7985 read record30m=- with 140 pending.

    @Volatile private var recordLoaded7989 = false

    private fun recordFile7989(): java.io.File? =
        com.lifecyclebot.AATEApp.appContextOrNull()?.let { java.io.File(it.filesDir, "runner_grab_7989.txt") }

    private fun ensureRecord7989() {
        if (recordLoaded7989) return
        recordLoaded7989 = true
        try { recordFile7989()?.takeIf { it.exists() }?.readText()?.trim()?.let { t -> synchronized(record) { record.decode(t) } } } catch (_: Throwable) {}
    }

    private fun saveRecord7989() {
        try { recordFile7989()?.writeText(synchronized(record) { record.encode() }) } catch (_: Throwable) {}
    }

    // ── size ──

    /**
     * TraderSizingBridge6444: a grabbed runner opens at 1.5x (never above the 2.5x cap).
     * V5.0.7973 — was 2x up front; the rest of the size now goes in on confirmation
     * ([structureAdd7973]): losers die at the starter size, winners end up bigger.
     */
    fun sizeMult7967(mint: String, mult: Double): Double {
        val m = if (mult.isFinite() && mult > 0.0) mult else 1.0
        val at = grabbed[mint] ?: return m
        if (System.currentTimeMillis() - at > 10L * 60_000L) return m
        return maxOf(m, STARTER_MULT_7973).coerceAtMost(2.5)
    }
    private const val STARTER_MULT_7973 = 1.5

    /**
     * Pure. V5.0.7973 — scale in on confirmation: add once per NEW confirmed swing (the 1m
     * higher-high/higher-low count above the count at the last add), only in profit, with a
     * higher low in place and the structure unbroken, at most [MAX_ADDS_7973] adds.
     */
    fun addConfirmed7973(r: StructureTracker7962.Read7962?, swingsAtLastAdd: Int, adds: Int, grossPct: Double): Boolean =
        r != null && adds < MAX_ADDS_7973 && grossPct.isFinite() && grossPct > 0.0 &&
            r.higherLow && !r.brokeStructure && r.hhHl > swingsAtLastAdd && r.hhHl >= 2 &&
            (!r.buyShare.isFinite() || r.buyShare >= MIN_BUY_SHARE)
    private const val MAX_ADDS_7973 = 2
    private val addState = ConcurrentHashMap<String, IntArray>()
    private val addsSignalled = AtomicLong(0)

    /** Executor.autonomousTopUpSignal6091: a held runner (or proven-cell admit) just confirmed a new swing — add. */
    fun structureAdd7973(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (ts.position.isPaperPosition || !holding7967(ts, nowMs)) return false
        val (_, r60) = StructureTracker7962.reads7967(ts.mint, nowMs)
        val k = "${ts.mint}|${ts.position.entryTime}"
        val tc = ts.position.topUpCount
        // [swings at the last executed add, top-ups seen, swings when the pending add was signalled, top-ups at open]
        val st = addState.getOrPut(k) { intArrayOf(r60?.hhHl ?: 0, tc, -1, tc) }
        // An add is counted only once the executor actually topped up (its own gain/cooldown/exposure checks may decline).
        if (tc > st[1]) { st[1] = tc; if (st[2] >= 0) st[0] = st[2]; st[2] = -1 }
        if (!addConfirmed7973(r60, st[0], tc - st[3], gross(ts, null))) return false
        st[2] = r60!!.hhHl
        if (addState.size > 2_000) addState.clear()
        addsSignalled.incrementAndGet()
        try { PipelineHealthCollector.labelInc("RUNNER_STRUCTURE_ADD_7973") } catch (_: Throwable) {}
        return true
    }

    // ── hold ──

    private fun gross(ts: TokenState, px: Double?): Double {
        val e = ts.position.entryPrice
        val p = px ?: ts.lastPrice
        return if (e > 0.0 && p > 0.0) (p / e - 1.0) * 100.0 else Double.NaN
    }

    /** A held position this module grabbed (within the hold window). */
    private fun holding7967(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        // V5.0.8104 — a live meme buy is held on the runner ladder from its own entry, whatever its entry style.
        if (TradeExitContract8077.runnerFromEntry8104(ts)) return nowMs - ts.position.entryTime <= HOLD_WINDOW_MS
        // V5.0.8153 — one plan (RunnerLive8153). The grab map alone no longer makes a live runner: a grab is an entry-time
        // admit the plan already reads (only when the sealed style is unknown), and a promotion is latched on the position.
        // 8018 wrote promotions into this map and the longHold check below it then dropped every promoted QUICK_FLIP.
        // Paper rides the plan live would (runnerFromEntry8104 is live only).
        val pos = ts.position
        return pos.isOpen && pos.isPaperPosition && pos.entryTime > 0L && nowMs - pos.entryTime <= HOLD_WINDOW_MS &&
            RunnerLive8153.basis8153(ts) != RunnerExitContract8136.RunnerBasis8136.NONE
    }

    /** V5.0.8153 — RunnerLive8153: was THIS position bought as a runner admit (grab / proven cell / ticket)? */
    fun grabbedAtEntry8153(ts: TokenState): Boolean {
        val at = grabbed[ts.mint] ?: return false
        return ts.position.isOpen && ts.position.entryTime > 0L && ts.position.entryTime >= at - 5L * 60_000L
    }

    // ── V5.0.8018 — RunnerPlay8018 hooks ──

    /** Is the 1-minute or 15-second structure firming for [mint] right now (2+ higher swings, higher low, buyers)? */
    fun firmingNow8018(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = firmingNow(mint, nowMs)

    /** Pure (V5.0.8019): a run still standing — a read exists, structure unbroken, buyers in control (>= 55% when known). */
    fun runStanding8019(r: StructureTracker7962.Read7962?): Boolean =
        r != null && !r.brokeStructure && (!r.buyShare.isFinite() || r.buyShare >= MIN_BUY_SHARE)

    /**
     * V5.0.8019 — the re-entry bar: firming (two higher swings) OR simply standing on either timeframe. 8018's
     * "firming" alone refused all 9 confirmed runs: a coin mid-run rarely prints two clean higher swings on the
     * 1-minute tape while it is going.
     */
    fun runStandingNow8019(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val (r15, r60) = StructureTracker7962.reads7967(mint, nowMs)
        return firming7967(r15) || firming7967(r60) || runStanding8019(r60) || runStanding8019(r15)
    }

    /** Is [ts] held on the runner ladder (grab, proven-cell admit, ticket or promotion)? */
    fun holdingRunner8018(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean = holding7967(ts, nowMs)

    /**
     * A held position that is forming a run joins the runner hold from its own entry time: the runner
     * ladder, the soft-exit deferral while structure stands, the structure exits and the structure adds.
     */
    fun promote8018(ts: TokenState): Boolean {
        val pos = ts.position
        if (!pos.isOpen || pos.entryTime <= 0L) return false
        // V5.0.8153 — latched on the position (persisted), not written into the grab map as if it were an entry admit.
        RunnerLive8153.latchPromotion8153(ts)
        return true
    }

    /**
     * V5.0.8337 — pure: does the runner hard stop wait for confirmation? Inside the first minute a hard-stop read above
     * -80% waits until an executable quote confirms it; past -80%, or past the minute, it sells as before.
     */
    fun hardStopWaits8337(grossPct: Double, ageMs: Long, confirmed: Boolean): Boolean =
        grossPct.isFinite() && grossPct <= HARD_STOP_PCT && grossPct > -80.0 && ageMs < 60_000L && !confirmed

    /** V5.0.8337 — the fresh executable held-exit quote (HeldExitQuote8189, never blocks) reads at or under the hard stop. */
    private fun hardStopConfirmed8337(ts: TokenState, nowMs: Long): Boolean = try {
        val q = com.lifecyclebot.engine.truth.HeldExitQuote8189.fresh8189(ts.mint, nowMs)
        q != null && gross(ts, q.priceUsd) <= HARD_STOP_PCT
    } catch (_: Throwable) { false }

    /**
     * V5.0.8337 — pure: a runner-from-entry position sells on the scalp ladder (SpikeCapture7943.TIERS, +40% sells 60%)
     * until its plan is sealed AND its continuation is confirmed; only then does the runner ladder (first rung +100%) apply.
     */
    fun scalpTiersUntilConfirmed8337(runnerFromEntry: Boolean, planSealed: Boolean, continuationConfirmed: Boolean): Boolean =
        runnerFromEntry && !(planSealed && continuationConfirmed)

    /**
     * V5.0.8538 — owner: 5.0.8069–8114 was the profitable range. There a live runner in a born-runner lane (MOONSHOT /
     * SHITCOIN / EXPRESS / PROJECT_SNIPER, TradeExitContract8077 8104) rode the runner ladder from entry, first rung +100 %,
     * and paper still does (a paper position never takes the scalp-first path below). 8337 FIX 10a sold those live runners on
     * the scalp ladder (+40 % sells 60 %, +120 % sells 70 %) until a continuation was confirmed, so live banked the first pop
     * the paper book rode. Pure: does a live runner in [lane] ride the runner ladder from entry? The peak-keep floor and
     * give-back lock (8337 FIX 3) still protect the gain; scalp lanes and promoted runners elsewhere keep scalp-first.
     */
    fun bornRunnerLadder8538(lane: String?): Boolean = TradeExitContract8077.runnerFromEntryLane8104(lane, false)

    private fun scalpTierHolds8337(ts: TokenState): Boolean = try {
        !bornRunnerLadder8538(ts.position.tradingMode) && scalpTiersUntilConfirmed8337(TradeExitContract8077.runnerFromEntry8104(ts),
            RunnerLive8153.plan8153(ts) != RunnerPlan8153.Plan8153.SCALP, RunnerLive8153.continuationConfirmed8153(ts))
    } catch (_: Throwable) { false }

    /** SpikeCapture7943.onMark: the runner ladder for a grabbed position, else null. */
    // V5.0.8584 — every meme position rides the doctrine ladder; the plan is still read first (the runner funnel counts it).
    fun tiersFor7967(ts: TokenState): List<Pair<Double, Double>>? =
        planTiers8584(ts).let { if (RunnerDoctrine8584.rides8584(RunnerDoctrine8584.entryLane8630(ts))) TIERS_7967 else it }  // V5.0.8630 — entry lane

    private fun planTiers8584(ts: TokenState): List<Pair<Double, Double>>? =
        if (holding7967(ts)) (if (scalpTierHolds8337(ts)) SpikeCapture7943.TIERS else TIERS_7967)  // V5.0.8337
        // V5.0.8331 — the ladder follows the one plan for the position's life: a sealed / promoted runner past the 6 h hold
        // window kept its plan (RunnerPlan8153) but fell back to the scalp ladder here, and bookSlice8153 then confirmed
        // the fill on the RUNNER ladder the request never used (ladder identity lost mid-position).
        else RunnerFunnel8331.ladderForPlan8331(try { RunnerLive8153.plan8153(ts) } catch (_: Throwable) { RunnerPlan8153.Plan8153.SCALP })

    /** Executor.requestSellCore7948: the deferral label when a held runner should not take this exit. */
    fun deferSell7967(ts: TokenState, reason: String, nowMs: Long = System.currentTimeMillis()): String? {
        if (!TradeExitContract8077.runnerFromEntry8104(ts) && TradeExitContract8077.longHold(ts) == false && !pairedPaperRunner8198(ts)) return null
        // V5.0.8198 — PAPER RIDES THE PLAN LIVE WOULD. This door returned null for every paper position, so a paper runner
        // took each profit lock, trail and early-rug backstop that a live runner defers: paper taught the Cortex that runners
        // fail and paper runner PnL sat below the live plan. holding7967 already decides paper from the one shared plan
        // (RunnerLive8153), and deferrable7967 / holdsThrough7991 / the tape tests below still release integrity,
        // capital-preservation and emergency exits and losers that never ran, exactly as for live. Nothing is sold or bought
        // here; it only withholds a soft exit.
        if (!holding7967(ts, nowMs)) return null
        val g = gross(ts, null)
        if (!deferrable7967(reason, g)) return null
        // V5.0.9465 — an unproved LIVE profit window cannot indefinitely hold an otherwise valid exit.
        if (!ts.position.isPaperPosition && com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts, nowMs) == null) return null
        // V5.0.8363 — the green lock carries a floor: at or under max(net break-even, half the peak) nothing is deferred.
        if (GreenFloor8363.breachedFor8363(ts, g)) { GreenFloor8363.noteFired8363("RUNNER_DEFER_RELEASED"); return null }
        // V5.0.7991 — the hold is for runners, not for losers: a red position gets shakeout room
        // only for its first 3 minutes and only above -15%; after that its own stops run.
        if (!holdsThrough7991(g, nowMs - ts.position.entryTime)) {
            try { PipelineHealthCollector.labelInc("RUNNER_HOLD_RELEASED_LOSER_7991") } catch (_: Throwable) {}
            return null
        }
        val (r15, r60) = StructureTracker7962.reads7967(ts.mint, nowMs)
        if (r60 != null && r60.brokeStructure) return null
        // V5.0.8020 — a stop on a RED position is held only while a tape says the run stands (unbroken, buyers in
        // control); no read, no hold. 8018 held 47 admits through NORMAL_STOPs for up to 3 minutes on no evidence.
        if (g < 0.0 && !runStanding8019(r60) && !runStanding8019(r15)) {
            try { PipelineHealthCollector.labelInc("RUNNER_HOLD_RELEASED_NO_TAPE_8020") } catch (_: Throwable) {}
            return null
        }
        // V5.0.8080 — the same rule for a GREEN give-back exit (profit lock, trail, peak lock): holding a
        // giving-back winner needs a tape that says the run stands; no read, no hold. Bear 5.0.8080 rode
        // +2872% to +9.65% while profit locks were deferred.
        if (g >= 0.0 && giveBackExit8080(reason) && !runStanding8019(r60) && !runStanding8019(r15)) {
            try { PipelineHealthCollector.labelInc("RUNNER_HOLD_RELEASED_GIVEBACK_NO_TAPE_8080") } catch (_: Throwable) {}
            return null
        }
        deferred.incrementAndGet()
        try { PipelineHealthCollector.labelInc("RUNNER_HOLD_DEFERRED_7967") } catch (_: Throwable) {}
        return "RUNNER_HOLD_7967"
    }

    /** V5.0.8198 — a paper position that the shared runner plan rides (live-only lane questions do not apply to paper). */
    internal fun pairedPaperRunner8198(ts: TokenState): Boolean {
        val pos = ts.position
        return pos.isOpen && pos.isPaperPosition && pos.entryTime > 0L && RunnerLive8153.basis8153(ts) != RunnerExitContract8136.RunnerBasis8136.NONE
    }

    /** V5.0.8080 — pure: is [reason] a give-back exit (it protects a gain already printed)? */
    fun giveBackExit8080(reason: String): Boolean {
        val u = reason.uppercase()
        return listOf("PROFIT_LOCK", "TRAIL", "PEAK", "GIVEBACK", "GIVE_BACK", "LOCK").any { u.contains(it) }
    }

    private val peaks7980 = ConcurrentHashMap<String, Double>()

    /** V5.0.7980 — Executor: is [mint] a runner admit (grab / proven cell / runner specialist)? Its buy lands urgently. */
    fun isGrabbed7980(mint: String): Boolean = grabbed.containsKey(mint)

    /**
     * Pure. V5.0.7980 — peak capture: after a gross peak of at least +200%, price 35% below the
     * peak price (gross % values: (1 + g) <= 0.65 x (1 + peak)).
     */
    /**
     * Historical V5.0.8104 half-peak rule, retained only for the explicitly LEGACY replay.
     * Current live and chronological policy use RunnerTrail8419 / GreenFloor8363 instead:
     * at +100% peak the shared floor is +40%, so +45% must not be pre-empted by this old +50% rule.
     */
    fun fromEntryGiveback8104(peakPct: Double, grossPct: Double): Boolean =
        peakPct.isFinite() && grossPct.isFinite() && peakPct >= 40.0 && peakPct < 200.0 && grossPct <= peakPct * 0.5

    fun peakGiveback7980(peakPct: Double, grossPct: Double): Boolean =
        peakPct.isFinite() && grossPct.isFinite() && peakPct >= 200.0 &&
            (1.0 + grossPct / 100.0) <= 0.65 * (1.0 + peakPct / 100.0)

    /** Same accepted, fresh post-entry mark contract as CoinExit9452 (R9489). Historical chart prices remain
     *  evidence, not permission to sell a present holding. R9311 retired curves cannot drive a held exit. */
    internal fun currentAcceptedMark9863(ts: TokenState, px: Double?, observedAtMs: Long, nowMs: Long): Boolean =
        px != null && observedAtMs == ts.lastPriceUpdate &&
            CoinExit9452.observed9489(px, ts.lastPrice, observedAtMs, ts.position.entryTime, nowMs) &&
            !com.lifecyclebot.engine.truth.LaunchpadMigration8911.completedCurve9311(ts.mint, ts.lastPriceSource, ts.lastPricePoolAddr)

    /** SpikeCapture7943.rapidMark: a held runner's own exits — structure break or the -35% stop. */
    fun heldExit7967(ts: TokenState, px: Double?, nowMs: Long, sell: (TokenState, Double, String) -> Unit) {
        if (!holding7967(ts, nowMs)) return
        val pos = ts.position
        val g = gross(ts, px)
        val profit9465 = if (pos.isPaperPosition) null else com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts, nowMs)
        val profitNow9465 = if (pos.isPaperPosition) g else profit9465?.pnlPct ?: Double.NaN
        if (!g.isFinite() && !profitNow9465.isFinite()) return
        // V5.0.7980 — the peak, tick by tick from entry (curve ticks / trade marks reach here per print).
        // V5.0.8144 — the CONFIRMED peak: a print never ratchets it above the chain-verified, corroborated position peak
        // (PositionDisplayTruth8078), so one phantom print cannot arm a peak capture that sells the runner on the next
        // ordinary print. The raw best print is tracked apart as MFE (ExitTruthArbiter8144.CaptureBook8144).
        val pk = RunnerIdentity9043.positionKey(ts.mint, pos.entryTime, pos.isPaperPosition, pos.positionId)
        // superseded by V5.0.9465 — min(raw return, economic HWM) does not confirm a common denominator.
        val confirmed8144 = if (pos.peakGainPct.isFinite()) minOf(g, pos.peakGainPct) else g // PAPER's price basis
        val peak = if (pos.isPaperPosition) peaks7980.merge(pk, confirmed8144) { a, b -> maxOf(a, b) } ?: confirmed8144
            else profit9465?.peakPct ?: Double.NaN
        if (peaks7980.size > 2_000) peaks7980.clear()
        // V5.0.8271 — hard-risk evaluation precedes the discretionary first-minute grace (R6): a fresh hard loss in the
        // first 60 s is sold like any other; only the soft structure/giveback reads wait for the minute.
        if (nowMs - pos.entryTime < 60_000L && !peakGiveback7980(peak, profitNow9465) && g > HARD_STOP_PCT) return
        // V5.0.8337 — the RUNNER hard stop keeps its 60 s grace (8114 had it): inside the first minute a -35% read sells
        // only when a fresh executable quote confirms it or it is past -80%. Rug / catastrophic / sellability exits are
        // not this door and stay binding.
        if (hardStopWaits8337(g, nowMs - pos.entryTime, hardStopConfirmed8337(ts, nowMs))) {
            try { PipelineHealthCollector.labelInc("RUNNER_HARD_STOP_UNCONFIRMED_8337") } catch (_: Throwable) {}
            return
        }
        val (r15, r60) = StructureTracker7962.reads7967(ts.mint, nowMs)
        val why = when {
            g <= HARD_STOP_PCT -> "RUNNER_HARD_STOP_7967_${g.toInt()}PCT"
            // V5.0.7980 — a huge quick breakout gives back fast: once it has run +200%, the rest
            // goes when price is 35% below its peak, without waiting for a bar to close.
            peakGiveback7980(peak, profitNow9465) -> "RUNNER_PEAK_CAPTURE_7980_${peak.toInt()}PK_${profitNow9465.toInt()}PCT"
            // V5.0.8527 — one runner floor; the obsolete half-peak door must not sell inside it.
            // max(owner 8337 3a rule, 8114 trail at 65 % of the peak price).
            GreenFloor8363.breachedFor8363(ts, g) -> "RUNNER_GREEN_FLOOR_8363_${peak.toInt()}PK_${profitNow9465.toInt()}PCT"
            r60 != null && r60.brokeStructure -> "RUNNER_STRUCTURE_BREAK_7967_1M_${g.toInt()}PCT"
            g >= 50.0 && r15 != null && r15.brokeStructure -> "RUNNER_STRUCTURE_BREAK_7967_15S_${g.toInt()}PCT"
            else -> return
        }
        if (!sameOpenRunner(pos, ts.position)) return
        // A protective retry is owned by its intent ticket: a refused unsent intent can retry after the
        // 5s claim grace, an actual sale retains its ticket, and a stronger hard-risk reason never waits for
        // a weaker runner-peak capture's old 20s throttle.
        if (!ExitTruthArbiter8144.protective8144(why) && !lastSell.claim(pk, nowMs)) return
        if (!try { ExitTruthArbiterLive8144.claimProtective8144(ts, why, nowMs) } catch (_: Throwable) { false }) return
        exitsTaken.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("RUNNER_EXIT_7967")
            ForensicLogger.lifecycle("RUNNER_EXIT_7967", "mint=${ts.mint.take(10)} sym=${ts.symbol} gross=${"%.1f".format(g)}% why=$why")
        } catch (_: Throwable) {}
        // V5.0.8144 — a runner breakdown / hard stop is protective (rank 2-3): it takes the arbitration ticket first, so
        // a ladder rung on the same print waits instead of racing it to the sell door.
        if (sameOpenRunner(pos, ts.position)) sell(ts, 1.0, why)
    }

    private fun sameOpenRunner(expected: com.lifecyclebot.data.Position, current: com.lifecyclebot.data.Position) =
        current.isOpen && expected.entryTime == current.entryTime && expected.positionId == current.positionId &&
            expected.isPaperPosition == current.isPaperPosition

    // ── missed-runner audit ──

    /** ForwardReturnLabeler7731: an observation's peak crossed +400% (once per mint). */
    fun onRunnerLabel7967(mint: String, symbol: String, lane: String, admitted: Boolean, reason: String?, peakPct: Double, nowMs: Long = System.currentTimeMillis()) {
        if (peakPct < MISSED_PEAK_PCT || missedSeen.putIfAbsent(mint, nowMs) != null) return
        if (missedSeen.size > 4_000) missedSeen.entries.removeIf { nowMs - it.value > 24L * 3_600_000L }
        if (admitted) { caught.incrementAndGet(); return }
        val why = reasonKey7967(reason)
        missedByReason.computeIfAbsent(why) { AtomicLong(0) }.incrementAndGet()
        synchronized(missedRecent) {
            missedRecent.addLast("${symbol.take(10)}:${lane.take(8)}:+${peakPct.toInt()}%:$why")
            while (missedRecent.size > 8) missedRecent.removeFirst()
        }
        try {
            PipelineHealthCollector.labelInc("MISSED_RUNNER_7967")
            ForensicLogger.lifecycle("MISSED_RUNNER_7967", "mint=${mint.take(12)} sym=$symbol lane=$lane peak=${peakPct.toInt()}% refusedBy=${reason.orEmpty().take(80)}")
        } catch (_: Throwable) {}
    }

    /** Pure: the refusal reason's rule name (leading upper-case words, max 4). */
    fun reasonKey7967(reason: String?): String =
        reason.orEmpty().trim().split('_', ':', ' ', '/').filter { w -> w.isNotEmpty() }
            .takeWhile { w -> w.all { it.isUpperCase() || it.isDigit() } }.take(4).joinToString("_").ifBlank { "UNKNOWN" }

    fun statusLine7967(): String {
        val st = synchronized(record) { if (record.n >= 1.0) "n${record.n.toInt()}/${"%+.1f".format(record.mean())}%" else "-" }
        val down = synchronized(record) { recordStandsDown7967(record) }
        val top = missedByReason.entries.sortedByDescending { it.value.get() }.take(5).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val recent = synchronized(missedRecent) { missedRecent.joinToString(" · ") }.ifBlank { "-" }
        return "grabs=${grabs.get()} heldAdmits7970=${heldAdmits.get()} adds7973=${addsSignalled.get()} holding=${grabbed.size} deferredSoftExits=${deferred.get()} runnerExits=${exitsTaken.get()} " +
            "record30m=$st${if (down) " STOOD_DOWN" else ""} pendingGrades=${signals.size} | runners>=+400%: caught=${caught.get()} " +
            "missed=${missedByReason.values.sumOf { it.get() }} byReason=[$top] recent=[$recent] gradesLost8293=${gradesLost8293.get()}"
    }

    internal fun resetForTest7967() {
        lastSell.clear(); peaks7980.clear()
        grabbed.clear(); signals.clear(); missedByReason.clear(); missedSeen.clear()
        synchronized(missedRecent) { missedRecent.clear() }
    }
}
