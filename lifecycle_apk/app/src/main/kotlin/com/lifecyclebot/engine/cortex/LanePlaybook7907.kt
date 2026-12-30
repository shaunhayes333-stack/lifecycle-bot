package com.lifecyclebot.engine.cortex

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7907 — per-lane playbooks: no lane trades on one idea.
 *
 * Operator: "no lane ever should be on just one idea ... the per lane traders
 * cheat sheet scoring etc and how the bot should learn and then tune from that
 * starting point." The 08 Oct audit: every lane's trader scores one snapshot
 * with one weight set, TacticSwitcher left every lane on MOMENTUM, and every
 * planned live entry was LAUNCH_EARLY (784/784).
 *
 * Each lane now carries a menu of 3-4 setups taken from FIELD_MANUAL §4 and the
 * cheat sheet (A trend pullback, B base breakout/retest, C range reversion, D
 * sweep/reclaim, E momentum continuation, F launch, G relative strength). A
 * setup fires on measurable conditions (stage snapshot, 5m/1h change, flow,
 * holders, TradePlan7739's bar read, FreshLaunchSelector7737's launch phase).
 * Numbers are derived from the manual's rules (its own text gives none).
 *
 * Educated start, then learning:
 *   - prior: a structure-confirmed setup starts at +1.0% net, a flow/feature
 *     setup at +0.5%, a launch probe at 0, and "no trigger" at -1.0% (§9: "no
 *     clear trigger" is a PASS). Every (lane, setup) is graded on its forward
 *     label from trade one (admitted and refused alike) and shrunk to its prior
 *     by n/(n+20).
 *   - when several setups match, the candidate is tagged with the one whose
 *     record is best, and that id is a Cortex voter so its edge is seated.
 *   - LIVE, binding: no matching setup refuses (PLAYBOOK_NO_TRIGGER) unless the
 *     lane's own NO_TRIGGER record is proven positive (n>=40, mean-SE>+1%); a
 *     setup proven losing in that lane (n>=30, mean+SE<-2%, runner lanes without
 *     a 10% runner tail) refuses. Paper never refuses: it keeps every label coming.
 */
object LanePlaybook7907 {
    const val NO_TRIGGER = "NO_TRIGGER"
    // V5.0.8087 — cohorts for coins that could not be classified (never pooled into NO_TRIGGER).
    const val DATA_INCOMPLETE_8087 = "DATA_INCOMPLETE"
    const val UNRANKABLE_8087 = "MATCHES_UNRANKABLE"
    const val CLASSIFIER_ERROR_8087 = "CLASSIFIER_ERROR"
    val UNCLASSIFIED_8087 = setOf(DATA_INCOMPLETE_8087, UNRANKABLE_8087, CLASSIFIER_ERROR_8087)
    /**
     * V5.0.8383 — the cohort of coins outside the lane's evidence-backed tradable envelope ([envelope8383]). Its own book
     * (never NO_TRIGGER's): graded on every forward label, so the envelope itself stays measured and can be overturned.
     */
    const val OUTSIDE_ENVELOPE_8383 = "OUTSIDE_ENVELOPE_8383"
    private const val SHRINK_K = 20.0
    private const val NONE_PROOF_N = 40
    private const val NONE_PROOF_PCT = 1.0
    private const val LOSING_N = 30
    const val NEGATIVE_N_8094 = 12.0
    private const val LOSING_PCT = -2.0
    private const val TAIL_RATE = 0.10

    /** Inputs a setup reads; NaN = unknown. */
    class F(
        val age: Double, val runup: Double, val pxPeak: Double, val dd: Double, val bp: Double,
        val liq: Double, val mcap: Double, val top: Double, val chg5m: Double, val chg1h: Double,
        val holderGrowth: Double, val volAccel: Double, val planSetup: String, val launchPhase: String,
        val crowdForming: Boolean = false,
        // V5.0.7924 — the wider feature set the expanded setup library reads (NaN/blank = unknown).
        val tapeCrowd: Double = Double.NaN, val tapeNetSol: Double = Double.NaN, val tapeBuyersPerMin: Double = Double.NaN,
        val tapeBuyShare: Double = Double.NaN, val tapeLargest: Double = Double.NaN, val tapeTop3: Double = Double.NaN,
        val tapeDevSold: Double = Double.NaN, val tapeFromPeak: Double = Double.NaN, val tapeFromFirst: Double = Double.NaN,
        val buyTx15s: Double = Double.NaN, val buyTxPrev15s: Double = Double.NaN, val repeatBuyers60s: Double = Double.NaN,
        val oppSetup: String = "", val oppPercentile: Double = Double.NaN, val oppRs: Double = Double.NaN,
        val oppVolAccel: Double = Double.NaN, val oppTxAccel: Double = Double.NaN, val oppLiqDelta: Double = Double.NaN,
        val boost: Double = Double.NaN, val socials: Double = Double.NaN, val cto: Boolean = false,
        val devTokens: Double = Double.NaN, val devRugRate: Double = Double.NaN, val devKnownRugger: Boolean = false,
        val holders: Double = Double.NaN, val insider: Double = Double.NaN, val narrativeHeat: Double = Double.NaN,
        val narrativeExhaustion: Double = Double.NaN, val bundleLargest: Double = Double.NaN, val lpLock: Double = Double.NaN,
        val txVelocity: Double = Double.NaN, val volatility: Double = Double.NaN, val regime: String = "",
        // V5.0.7926 — FreshLaunchSelector7737's -15% ladder has PROVEN this launch's setup cell.
        val launchLadderProven: Boolean = false,
        // V5.0.7962 — an expert wallet (OWNER / top trader / smart money) bought this mint minutes ago.
        val expertEntry7962: Boolean = false,
        // V5.0.7962 — StructureTracker7962: higher low after a higher high, reclaimed, buyers >= 50%.
        val structureHlReclaim: Boolean = false,
        // V5.0.7974 — the bot sold this mint within 2 h and it is back near that price with a fresh higher low.
        val secondWave7974: Boolean = false,
        // V5.0.7978 — the facts the runners carried that no setup read (NaN / false = unknown).
        val holderVel7978: Double = Double.NaN,      // holders gained per minute over ~5 min
        val turnover7978: Double = Double.NaN,       // 1h volume / market cap
        val curve7978: Double = Double.NaN,          // pump.fun bonding-curve progress 0..1
        val live7978: Boolean = false,               // pump.fun livestream or King of the Hill
        val beta7978: Boolean = false,               // copycat of a coin that ran +400% in the last 6 h
        val colourBuy7978: Boolean = false,          // a proven candle-colour sequence
        /** Lane-specific: a promoted specialist of the lane matches (set by classifyNow). */
        var specialistEdge7978: Boolean = false,
        /** V5.0.8308 — the token's route truth says the bonding curve completed (migrated / graduated to an AMM pool). */
        val migrated8308: Boolean = false,
        /** 8666: independent wallets whose first observed buy landed in the most recent 15 seconds. */
        val newBuyers15s8666: Double = Double.NaN,
        val sustainedDemand: Boolean = false,
        val marketReclaim: Boolean = false,
    ) : Cloneable {
        // All other fields are scalars, strings and read-only observations. Only
        // the lane's specialist flag may change after the inputs are built.
        internal fun forLane9499(): F = super.clone() as F
        /** V5.0.8084 — provenance of the core inputs (bp / chg / shape / age / liq ...): OBSERVED, STALE, UNKNOWN, INVALID, DEFAULT_UNOBSERVED. */
        var obs8084: Map<String, Obs8084> = emptyMap()

        /** V5.0.8084 — SetupFeatureSnapshot version: every setup-dependent input (NaN-stable), so a change re-matches at once. */
        fun fingerprint8084(): Int {
            var h = 17
            fun d(v: Double) { h = 31 * h + (if (v.isNaN()) 0x7ff8 else java.lang.Double.hashCode(v)) }
            fun b(v: Boolean) { h = 31 * h + (if (v) 1 else 0) }
            fun t(v: String) { h = 31 * h + v.hashCode() }
            d(age); d(runup); d(pxPeak); d(dd); d(bp); d(liq); d(mcap); d(top); d(chg5m); d(chg1h); d(holderGrowth); d(volAccel)
            t(planSetup); t(launchPhase); b(crowdForming)
            d(tapeCrowd); d(tapeNetSol); d(tapeBuyersPerMin); d(tapeBuyShare); d(tapeLargest); d(tapeTop3); d(tapeDevSold); d(tapeFromPeak); d(tapeFromFirst)
            d(buyTx15s); d(buyTxPrev15s); d(repeatBuyers60s); t(oppSetup); d(oppPercentile); d(oppRs); d(oppVolAccel); d(oppTxAccel); d(oppLiqDelta)
            d(boost); d(socials); b(cto); d(devTokens); d(devRugRate); b(devKnownRugger); d(holders); d(insider); d(narrativeHeat); d(narrativeExhaustion)
            d(bundleLargest); d(lpLock); d(txVelocity); d(volatility); t(regime); b(launchLadderProven); b(expertEntry7962); b(structureHlReclaim)
            b(secondWave7974); d(holderVel7978); d(turnover7978); d(curve7978); b(live7978); b(beta7978); b(colourBuy7978); b(specialistEdge7978)
            b(migrated8308)
            d(newBuyers15s8666); b(sustainedDemand); b(marketReclaim)
            return h
        }
    }

    // ── V5.0.8084 §SETUP_CLASSIFICATION — observation provenance and structured outcomes ──
    enum class Obs8084 { OBSERVED, STALE, UNKNOWN, INVALID, DEFAULT_UNOBSERVED }

    /**
     * MATCHED: setups fired and one was ranked. NO_MATCH: core inputs observed, nothing fired. DATA_INCOMPLETE: nothing
     * fired and a core input is unobserved/stale/invalid. MATCHES_UNRANKABLE: setups fired, none rankable. NO_PLAYBOOK:
     * the lane has no menu. CLASSIFIER_ERROR: nothing fired and a setup predicate threw. Only NO_MATCH is the historic
     * "no recognised setup" NO_TRIGGER cohort; the rest explain why a coin could not be classified.
     */
    enum class Outcome8084 { MATCHED, NO_MATCH, DATA_INCOMPLETE, MATCHES_UNRANKABLE, NO_PLAYBOOK, CLASSIFIER_ERROR }

    /** One immutable classification of one candidate version (features, matches, choice, reason) — cached atomically. */
    class Classification8084(
        val lane: String, val outcome: Outcome8084, val chosen: String?, val matched: List<String>,
        val missing: List<String>, val errors: List<String>, val featureVersion: Int, val atMs: Long, val reason: String,
        /** V5.0.8383 — why the coin sat outside the tradable envelope (null = inside / not evaluated). */
        val envelope8383: String? = null,
    ) {
        /**
         * V5.0.8087 — the learning cohort of this classification. Until 8086 every non-matched outcome was tagged
         * NO_TRIGGER, so coins with unobserved candles / tape, unrankable matches and classifier throws were graded
         * into the NO_TRIGGER record. Each outcome is now its own cohort; only a genuine NO_MATCH is NO_TRIGGER.
         */
        val tag: String? get() = when (outcome) {
            Outcome8084.NO_PLAYBOOK -> null
            Outcome8084.MATCHED -> chosen
            Outcome8084.NO_MATCH -> if (envelope8383 != null) OUTSIDE_ENVELOPE_8383 else NO_TRIGGER  // V5.0.8383
            Outcome8084.DATA_INCOMPLETE -> DATA_INCOMPLETE_8087
            Outcome8084.MATCHES_UNRANKABLE -> UNRANKABLE_8087
            Outcome8084.CLASSIFIER_ERROR -> CLASSIFIER_ERROR_8087
        }
        /**
         * V5.0.8087 — the setup other components may act on: the chosen setup, NO_TRIGGER for a genuine no-match, and
         * null (nothing to act on, no economic prior) when the coin could not be classified.
         */
        val consumerTag8087: String? get() = when (outcome) {
            Outcome8084.MATCHED -> chosen
            Outcome8084.NO_MATCH -> NO_TRIGGER
            else -> null
        }
        val alternatives: List<String> get() = matched.filter { it != chosen }
        /** Only a genuine no-match is the NO_TRIGGER cohort a refusal or a NO_TRIGGER grade may read. */
        val noMatchCohort: Boolean get() = outcome == Outcome8084.NO_MATCH && envelope8383 == null
    }

    internal const val OBS_FRESH_MS_8084 = 15L * 60_000L
    internal const val SHAPE_FRESH_MS_8084 = 20L * 60_000L

    /** Pure: buy pressure provenance. A stamped 50/50 is a real balanced tape; an unstamped 50/50 pair is the default. */
    fun bpObs8084(bp: Double, sp: Double, observedAtMs: Long, nowMs: Long): Obs8084 = when {
        !bp.isFinite() || bp < 0.0 || bp > 100.0 -> Obs8084.INVALID
        observedAtMs > nowMs -> Obs8084.INVALID
        observedAtMs > 0L -> if (nowMs - observedAtMs <= OBS_FRESH_MS_8084) Obs8084.OBSERVED else Obs8084.STALE
        bp == 50.0 && sp == 50.0 -> Obs8084.DEFAULT_UNOBSERVED
        else -> Obs8084.OBSERVED   // an unstamped legacy writer's non-default reading
    }

    /** Pure: price-change provenance. A stamped 0.0 is a real flat read; an unstamped 0/0 is the default. */
    fun chgObs8084(chg5m: Double, chg1h: Double, observedAtMs: Long, nowMs: Long): Obs8084 = when {
        !chg5m.isFinite() || !chg1h.isFinite() -> Obs8084.INVALID
        observedAtMs > nowMs -> Obs8084.INVALID
        observedAtMs > 0L -> if (nowMs - observedAtMs <= OBS_FRESH_MS_8084) Obs8084.OBSERVED else Obs8084.STALE
        chg5m == 0.0 && chg1h == 0.0 -> Obs8084.DEFAULT_UNOBSERVED
        else -> Obs8084.OBSERVED
    }

    /**
     * Pure: price-history (shape) provenance from the last three points: positive finite prices, strictly increasing
     * timestamps spanning 10 s+, no dimensional jump (>1000x between points), newest within 20 min and not in the future.
     */
    fun shapeObs8084(pts: List<com.lifecyclebot.data.Candle>, nowMs: Long): Obs8084 {
        if (pts.size < 3) return Obs8084.UNKNOWN
        // 8211: local history can contain repeated snapshots with the SAME timestamp and price.
        // Three genuine time-separated observations are required; exact repeats are not new data.
        // Conflicting prices at one timestamp remain INVALID rather than being silently reconciled.
        val seen = HashMap<Long, Double>(8)
        val distinct = ArrayList<com.lifecyclebot.data.Candle>(3)
        for (point in pts.takeLast(16).asReversed()) {
            if (!point.priceUsd.isFinite() || point.priceUsd <= 0.0 || point.ts <= 0L) return Obs8084.INVALID
            val prev = seen.putIfAbsent(point.ts, point.priceUsd)
            if (prev != null) {
                if (prev != point.priceUsd) return Obs8084.INVALID
                continue
            }
            distinct.add(point)
            if (distinct.size == 16) break
        }
        // V5.0.8517 §SHAPE_FROM_TIME_NOT_INSERTION — 8517 live: features8144 complete=3,336 of 28,559 evaluations and every
        // lane's sample row read shape:INVALID, so QUALITY alone deferred 476 coins as DATA_INCOMPLETE. Two causes in this
        // reader, not in the market: (1) observations merged from several feeds arrive out of insertion order, and the
        // order of insertion was treated as corruption; (2) a fast feed lands three ticks inside 10 s and the reader stopped
        // there instead of looking one observation further back. A shape is read from TIME order. Real corruption is
        // still INVALID: a non-positive / non-finite price, two different prices at one timestamp, a >1000x jump.
        if (distinct.size < 3) {
            for (point in pts.takeLast(64).asReversed()) {
                if (distinct.size >= 16) break
                if (!point.priceUsd.isFinite() || point.priceUsd <= 0.0 || point.ts <= 0L) return Obs8084.INVALID
                val prev = seen.putIfAbsent(point.ts, point.priceUsd)
                if (prev != null) { if (prev != point.priceUsd) return Obs8084.INVALID; continue }
                distinct.add(point)
            }
        }
        if (distinct.size < 3) return Obs8084.UNKNOWN
        val ordered = distinct.sortedBy { it.ts }
        val newest = ordered.last()
        val older = ordered.filter { it.ts <= newest.ts - 10_000L }
        if (older.isEmpty()) return Obs8084.INVALID
        val anchor = older.last()
        val mid = ordered.lastOrNull { it.ts > anchor.ts && it.ts < newest.ts } ?: older.getOrNull(older.size - 2)
            ?: return Obs8084.INVALID
        val last3 = listOf(anchor, mid, newest).sortedBy { it.ts }
        for (i in 1 until last3.size) {
            val r = last3[i].priceUsd / last3[i - 1].priceUsd
            if (!r.isFinite() || r > 1_000.0 || r < 0.001) return Obs8084.INVALID
        }
        val age = nowMs - last3.last().ts
        if (age < -60_000L) return Obs8084.INVALID
        return if (age > SHAPE_FRESH_MS_8084) Obs8084.STALE else Obs8084.OBSERVED
    }

    /** The inputs a lane's setups most need; one unobserved means a no-fire is DATA_INCOMPLETE, not NO_MATCH. */
    internal val CORE_8084 = listOf("bp", "chg", "shape", "liq")

    class Setup(val id: String, val prior: Double, val fires: (F) -> Boolean)

    /**
     * Pure. V5.0.7974 — the price side of a second wave: the bot sold this mint 2-120 minutes
     * ago (no position open) and price is back within -40%..+10% of that exit.
     */
    fun secondWave7974(lastExitMs: Long, lastExitPx: Double, px: Double, nowMs: Long, open: Boolean): Boolean {
        if (open || lastExitMs <= 0L || !(lastExitPx > 0.0) || !(px > 0.0)) return false
        val dt = nowMs - lastExitMs
        if (dt < 2L * 60_000L || dt > 120L * 60_000L) return false
        val r = px / lastExitPx
        return r in 0.60..1.10
    }

    private fun ok(v: Double, lo: Double, hi: Double) = v.isFinite() && v >= lo && v <= hi
    private fun ge(v: Double, x: Double) = v.isFinite() && v >= x
    private fun le(v: Double, x: Double) = v.isFinite() && v <= x
    private fun leOrUnknown(v: Double, x: Double) = !v.isFinite() || v <= x
    private fun geOrUnknown(v: Double, x: Double) = !v.isFinite() || v >= x

    private const val STRUCT = 1.0
    private const val FLOW = 0.5
    private const val PROBE = 0.0

    // ── setup library (FIELD_MANUAL §4 families) ──
    private val HIGHER_LOW_PULLBACK = Setup("HIGHER_LOW_PULLBACK", FLOW) { f ->
        ok(f.dd, 8.0, 25.0) && ok(f.pxPeak, 0.75, 0.92) && ge(f.bp, 45.0) && ge(f.chg5m, 0.0)
    }
    private val TREND_PULLBACK = Setup("TREND_PULLBACK", FLOW) { f ->
        ok(f.dd, 5.0, 15.0) && ge(f.bp, 45.0) && ge(f.chg1h, 0.0) && ge(f.chg5m, 0.0)
    }
    private val PLAN_PULLBACK_RECLAIM = Setup("PLAN_PULLBACK_RECLAIM", STRUCT) { f -> f.planSetup == "PULLBACK_RECLAIM" }
    private val PLAN_BASE_BREAKOUT = Setup("PLAN_BASE_BREAKOUT", STRUCT) { f -> f.planSetup == "BASE_BREAKOUT" }
    private val PLAN_SWEEP_RECLAIM = Setup("PLAN_SWEEP_RECLAIM", STRUCT) { f -> f.planSetup == "SWEEP_RECLAIM" }
    private val BREAKOUT_HOLD = Setup("BREAKOUT_HOLD", FLOW) { f ->
        ge(f.pxPeak, 0.95) && leOrUnknown(f.runup, 60.0) && ge(f.bp, 55.0) && ge(f.chg5m, 0.0)
    }
    private val RECLAIM_AFTER_WEAKNESS = Setup("RECLAIM_AFTER_WEAKNESS", FLOW) { f ->
        ge(f.chg5m, 1.0) && le(f.chg1h, 0.0) && ge(f.bp, 50.0)
    }
    private val RELATIVE_STRENGTH = Setup("RELATIVE_STRENGTH", FLOW) { f ->
        ge(f.chg1h, 5.0) && ge(f.bp, 55.0) && leOrUnknown(f.runup, 60.0) && le(f.dd, 15.0)
    }
    private val FLAG_CONTINUATION = Setup("FLAG_CONTINUATION", FLOW) { f ->
        ge(f.chg1h, 10.0) && ok(f.chg5m, -2.0, 2.0) && ge(f.bp, 50.0)
    }
    private val LAUNCH_CONTINUATION = Setup("LAUNCH_CONTINUATION", PROBE) { f ->
        le(f.age, 120.0) && leOrUnknown(f.top, 20.0) && ge(f.bp, 50.0) && leOrUnknown(f.runup, 150.0) &&
            (f.launchPhase == "PRE_IGNITION" || f.launchPhase == "EXPANDING")
    }
    private val PRE_IGNITION_BASE = Setup("PRE_IGNITION_BASE", FLOW) { f ->
        le(f.age, 120.0) && le(f.runup, 30.0) && ge(f.bp, 55.0)
    }
    private val FIRST_PULLBACK = Setup("FIRST_PULLBACK", FLOW) { f ->
        le(f.age, 240.0) && ok(f.dd, 20.0, 40.0) && ge(f.bp, 50.0) && ge(f.chg5m, 0.0)
    }
    private val VOLUME_CONTINUATION = Setup("VOLUME_CONTINUATION", FLOW) { f ->
        ge(f.chg5m, 0.0) && ge(f.bp, 50.0) && leOrUnknown(f.runup, 60.0) && ge(f.pxPeak, 0.85) &&
            geOrUnknown(f.volAccel, 55.0) && !(ge(f.pxPeak, 0.97) && ge(f.chg5m, 15.0))
    }
    private val HIGHER_LOW_CONTINUATION = Setup("HIGHER_LOW_CONTINUATION", FLOW) { f ->
        ok(f.dd, 5.0, 15.0) && ge(f.chg5m, 0.0) && ge(f.bp, 50.0)
    }
    private val MICRO_FLAG = Setup("MICRO_FLAG", FLOW) { f -> ok(f.chg5m, -3.0, 3.0) && ge(f.chg1h, 15.0) && ge(f.bp, 50.0) }
    private val BREAKOUT_RUNNER = Setup("BREAKOUT_RUNNER", FLOW) { f ->
        ge(f.pxPeak, 0.90) && ok(f.runup, 30.0, 300.0) && ge(f.bp, 55.0)
    }
    private val RS_LEADER = Setup("RS_LEADER", FLOW) { f -> ge(f.chg1h, 30.0) && ge(f.bp, 55.0) && le(f.dd, 20.0) }
    private val POST_EVENT_RECLAIM = Setup("POST_EVENT_RECLAIM", FLOW) { f -> ok(f.dd, 25.0, 50.0) && ge(f.chg5m, 3.0) && ge(f.bp, 55.0) }
    private val VERIFIED_LAUNCH = Setup("VERIFIED_LAUNCH", PROBE) { f -> le(f.age, 60.0) && le(f.top, 20.0) && ge(f.bp, 50.0) }
    private val LOW_RUNUP_BASE = Setup("LOW_RUNUP_BASE", FLOW) { f -> le(f.runup, 40.0) && ge(f.pxPeak, 0.90) && ge(f.bp, 55.0) }
    private val SWEEP_RECLAIM_FLOW = Setup("SWEEP_RECLAIM_FLOW", FLOW) { f -> ok(f.dd, 15.0, 40.0) && ge(f.chg5m, 3.0) && ge(f.bp, 50.0) }
    private val CAPITULATION_HIGHER_LOW = Setup("CAPITULATION_HIGHER_LOW", FLOW) { f ->
        ok(f.dd, 40.0, 75.0) && ge(f.chg5m, 0.5) && ge(f.bp, 55.0)
    }
    private val SUPPORT_FLIP = Setup("SUPPORT_FLIP", FLOW) { f -> ok(f.dd, 10.0, 25.0) && ge(f.chg1h, 0.0) && ge(f.bp, 50.0) && ge(f.chg5m, 0.0) }
    private val DISTRIBUTION_RECLAIM = Setup("DISTRIBUTION_RECLAIM", FLOW) { f ->
        ok(f.dd, 20.0, 50.0) && ge(f.chg5m, 2.0) && ge(f.bp, 55.0) && leOrUnknown(f.top, 35.0)
    }
    private val RANGE_LOW_BOUNCE = Setup("RANGE_LOW_BOUNCE", FLOW) { f ->
        le(f.pxPeak, 0.85) && ok(f.dd, 5.0, 20.0) && ge(f.chg5m, 0.0) && ok(f.chg1h, -15.0, 15.0)
    }
    // V5.0.7921/7923 — the launch tape since birth shows a crowd forming (LaunchTape7921).
    private val CROWD_FORMING = Setup("CROWD_FORMING", FLOW) { f -> f.crowdForming }
    // V5.0.7926 — a fresh launch whose setup cell (phase|flow|concentration|multiple)
    // the launch selector has PROVEN on its own graded record (n15 >= 20, ev15 net of
    // cost > 0). 5.0.7925: PRE_IGNITION|FLOW_OK|CONC_ONE n15=26 ev15=+22.5% was refused
    // live as NO_TRIGGER because no hand-written setup matched it.
    private val LAUNCH_LADDER_PROVEN = Setup("LAUNCH_LADDER_PROVEN", STRUCT) { f -> f.launchLadderProven }
    // V5.0.7962 — the owner's read: buyers dominate, lows refill into new highs (15 s / 1 m swings).
    private val HL_RECLAIM = Setup("HL_RECLAIM", STRUCT) { f -> f.structureHlReclaim }
    // V5.0.8535 §P1-02 — the launch stages LAUNCH_CONTINUATION (PRE_IGNITION / EXPANDING) left in a semantic hole: the IGNITION
    // break itself and the retest after it. Each is its own strategy with its own labels and timing; MOONSHOT's own phase
    // scorer already pays IGNITION +12. Graded per lane like every setup; no stage falls through unnamed.
    private val IGNITION_BREAK = Setup("IGNITION_BREAK", FLOW) { f ->
        f.launchPhase == "IGNITION" && le(f.age, 120.0) && ge(f.bp, 55.0) && ge(f.chg5m, 3.0) && leOrUnknown(f.runup, 150.0) && leOrUnknown(f.top, 25.0)
    }
    private val POST_IGNITION_RETEST = Setup("POST_IGNITION_RETEST", FLOW) { f ->
        (f.launchPhase == "IGNITION" || f.launchPhase == "EXPANDING") && le(f.age, 240.0) && ok(f.dd, 10.0, 35.0) && ge(f.chg5m, 0.0) && ge(f.bp, 50.0)
    }
    private val LAUNCH_8535 = listOf(IGNITION_BREAK, POST_IGNITION_RETEST)

    // ── V5.0.7924 — the expanded library. Each fires on measurable conditions;
    //    each starts at an educated prior and is graded per lane from trade one.
    //    Launch tape (first minutes since birth) ──
    // V5.0.8170: early native flow can be judged from observed launch prints
    // before 5-minute OHLCV exists. The inputs are native LaunchTape observations,
    // not inferred from unstamped default buy-pressure or fabricated candles.
    // As with every new playbook setup, this has NO special trading authority:
    // its edge must first prove positive after costs on forward labels.
    private val EARLY_BUYER_EXPANSION_8170 = Setup("EARLY_BUYER_EXPANSION_8170", FLOW) { f ->
        le(f.age, 3.0) && ge(f.liq, 3_000.0) && ge(f.tapeCrowd, 5.0) &&
            ge(f.tapeBuyersPerMin, 4.0) && ge(f.tapeBuyShare, 65.0) &&
            ge(f.tapeNetSol, 0.5) && le(f.tapeLargest, 35.0) && le(f.tapeDevSold, 0.0)
    }
    private val FAST_CROWD = Setup("FAST_CROWD", FLOW) { f ->
        le(f.age, 10.0) && ge(f.tapeBuyersPerMin, 8.0) && ge(f.tapeBuyShare, 60.0) && le(f.tapeLargest, 25.0) && le(f.tapeDevSold, 0.0)
    }
    private val BROAD_DISTRIBUTION = Setup("BROAD_DISTRIBUTION", FLOW) { f ->
        ge(f.tapeCrowd, 40.0) && le(f.tapeTop3, 35.0) && ge(f.tapeBuyShare, 55.0) && le(f.tapeDevSold, 0.0)
    }
    private val NET_INFLOW_SURGE = Setup("NET_INFLOW_SURGE", FLOW) { f ->
        le(f.age, 15.0) && ge(f.tapeNetSol, 10.0) && ge(f.tapeFromPeak, -25.0) && le(f.tapeLargest, 35.0)
    }
    private val FIRST_DIP_BOUGHT = Setup("FIRST_DIP_BOUGHT", FLOW) { f ->
        ok(f.age, 3.0, 20.0) && ok(f.tapeFromPeak, -35.0, -15.0) && ge(f.buyTx15s, 3.0) && f.buyTx15s > f.buyTxPrev15s &&
            ge(f.tapeBuyShare, 55.0) && le(f.tapeDevSold, 0.0)
    }
    private val DEV_HOLDS_CROWD_BUYS = Setup("DEV_HOLDS_CROWD_BUYS", FLOW) { f ->
        le(f.age, 20.0) && le(f.tapeDevSold, 0.0) && ge(f.tapeCrowd, 20.0) && ge(f.tapeBuyShare, 55.0) && leOrUnknown(f.devTokens, 3.0)
    }
    private val CLEAN_DEV_LAUNCH = Setup("CLEAN_DEV_LAUNCH", FLOW) { f ->
        le(f.age, 60.0) && le(f.devTokens, 2.0) && leOrUnknown(f.devRugRate, 0.2) && !f.devKnownRugger &&
            ge(f.tapeCrowd, 10.0) && ge(f.tapeBuyShare, 55.0)
    }
    private val ACCELERATING_TAPE = Setup("ACCELERATING_TAPE", FLOW) { f ->
        ge(f.buyTx15s, 5.0) && f.buyTx15s > f.buyTxPrev15s && leOrUnknown(f.tapeLargest, 35.0) && geOrUnknown(f.bp, 55.0)
    }
    private val GRADUATION_RUN = Setup("GRADUATION_RUN", FLOW) { f ->
        ge(f.tapeNetSol, 40.0) && ge(f.tapeFromPeak, -15.0) && ge(f.tapeBuyShare, 60.0) && le(f.tapeDevSold, 0.0)
    }
    private val NO_BUNDLE_CLEAN = Setup("NO_BUNDLE_CLEAN", FLOW) { f ->
        le(f.age, 120.0) && le(f.bundleLargest, 20.0) && ge(f.bp, 55.0) && leOrUnknown(f.runup, 150.0)
    }
    // ── social, narrative, insiders ──
    private val SOCIAL_LAUNCH = Setup("SOCIAL_LAUNCH", FLOW) { f ->
        le(f.age, 60.0) && ge(f.socials, 2.0) && ge(f.bp, 55.0) && geOrUnknown(f.tapeCrowd, 10.0)
    }
    private val BOOSTED_LAUNCH = Setup("BOOSTED_LAUNCH", PROBE) { f -> le(f.age, 120.0) && ge(f.boost, 100.0) && ge(f.bp, 55.0) }
    private val CTO_REVIVAL = Setup("CTO_REVIVAL", PROBE) { f -> f.cto && ge(f.chg1h, 0.0) && ge(f.bp, 55.0) }
    private val NARRATIVE_WAVE = Setup("NARRATIVE_WAVE", FLOW) { f ->
        ge(f.narrativeHeat, 0.6) && leOrUnknown(f.narrativeExhaustion, 0.5) && ge(f.bp, 55.0)
    }
    private val INSIDER_ACCUMULATION = Setup("INSIDER_ACCUMULATION", FLOW) { f ->
        ge(f.insider, 30.0) && ge(f.bp, 55.0) && leOrUnknown(f.runup, 100.0)
    }
    private val POST_MIGRATION_HOLD = Setup("POST_MIGRATION_HOLD", FLOW) { f ->
        le(f.age, 60.0) && ge(f.liq, 15_000.0) && ge(f.chg5m, 0.0) && ge(f.bp, 55.0) && (f.mcap / f.liq).let { it.isFinite() && it <= 6.0 } &&
            postMigrationProven8308(f)
    }

    /**
     * V5.0.8308 — POST_MIGRATION_HOLD needs proof that the migration happened and that the pool can take our sell.
     * 5.0.8306 live: 2bNrYy (MOONSHOT) was bought on this setup at a $23k cap right after migrating and went -85.7 % in
     * 95 s. The setup read only age / liquidity / 5-minute change / buy pressure / cap-to-liquidity: it never asked whether
     * the curve had completed, whether the coin was already far under its peak (a migration completes near the top of the
     * curve, so a $23k cap minutes later is a collapse in progress), who holds the supply, or whether the dev was selling.
     * Every check reads an OBSERVED value; unknown fails closed (no proof, no setup). Nothing here loosens another rule.
     *  - migrated: route truth says the bonding curve completed (TokenMap.migratedOrGraduated);
     *  - not collapsing: price within 30 % of its observed peak (pxPeak >= 0.70) and drawdown known <= 30 %;
     *  - holder concentration: largest holder known and <= 30 % (the AMM pool's own ~21 % share passes);
     *  - sell-side safety: the launch tape shows the dev has NOT sold, no single buyer above 35 % of the crowd, and the
     *    creator is not a known rugger (rug rate, when known, under 30 %).
     */
    fun postMigrationProven8308(f: F): Boolean =
        f.migrated8308 &&
            ge(f.pxPeak, 0.70) && le(f.dd, 30.0) &&
            le(f.top, 30.0) &&
            le(f.tapeDevSold, 0.0) && le(f.tapeLargest, 35.0) &&
            !f.devKnownRugger && leOrUnknown(f.devRugRate, 0.30)
    // ── market-wide opportunity ranking (MarketSweep7297) ──
    private val OPP_EARLY_IGNITION = Setup("OPP_EARLY_IGNITION", FLOW) { f -> f.oppSetup == "EARLY_MOMENTUM_IGNITION" && ge(f.oppPercentile, 0.5) }
    private val OPP_BREAKOUT_EXPANSION = Setup("OPP_BREAKOUT_EXPANSION", FLOW) { f -> f.oppSetup == "BREAKOUT_EXPANSION" && ge(f.oppPercentile, 0.6) }
    private val OPP_RS_LEADER = Setup("OPP_RS_LEADER", FLOW) { f -> f.oppSetup == "RELATIVE_STRENGTH_LEADER" && ge(f.oppPercentile, 0.6) }
    private val OPP_DIP_RECOVERY = Setup("OPP_DIP_RECOVERY", FLOW) { f -> f.oppSetup == "DIP_RECOVERY" && ge(f.oppPercentile, 0.4) }
    private val OPP_LIQUIDITY_EXPANSION = Setup("OPP_LIQUIDITY_EXPANSION", FLOW) { f -> f.oppSetup == "LIQUIDITY_EXPANSION" && ge(f.oppPercentile, 0.4) }
    private val OPP_CONTINUATION = Setup("OPP_CONTINUATION", FLOW) { f -> f.oppSetup == "CONTINUATION" && ge(f.oppPercentile, 0.6) }
    // ── momentum / structure ──
    private val VOLUME_IGNITION = Setup("VOLUME_IGNITION", FLOW) { f ->
        ge(f.oppVolAccel, 2.0) && geOrUnknown(f.oppTxAccel, 1.5) && ge(f.chg5m, 2.0) && leOrUnknown(f.runup, 80.0)
    }
    private val HOLDER_EXPANSION = Setup("HOLDER_EXPANSION", FLOW) { f -> ge(f.holderGrowth, 10.0) && ge(f.bp, 55.0) && leOrUnknown(f.dd, 25.0) }
    private val TX_VELOCITY_BREAK = Setup("TX_VELOCITY_BREAK", FLOW) { f -> ge(f.txVelocity, 3.0) && ge(f.pxPeak, 0.90) && ge(f.bp, 55.0) }
    private val SECOND_LEG = Setup("SECOND_LEG", FLOW) { f ->
        ok(f.age, 30.0, 240.0) && ok(f.dd, 25.0, 50.0) && ge(f.chg5m, 3.0) && ge(f.bp, 60.0) && geOrUnknown(f.holderGrowth, 0.0)
    }
    private val LOW_VOL_COIL = Setup("LOW_VOL_COIL", FLOW) { f ->
        le(f.volatility, 15.0) && ge(f.pxPeak, 0.90) && ge(f.bp, 50.0) && ok(f.chg1h, -5.0, 10.0)
    }
    private val DEEP_LIQ_TREND = Setup("DEEP_LIQ_TREND", FLOW) { f -> ge(f.liq, 100_000.0) && ge(f.chg1h, 3.0) && le(f.dd, 10.0) && ge(f.bp, 50.0) }
    private val MEAN_REVERSION_OVERSOLD = Setup("MEAN_REVERSION_OVERSOLD", FLOW) { f ->
        ge(f.dd, 30.0) && ge(f.chg5m, 1.0) && le(f.chg1h, -15.0) && ge(f.liq, 50_000.0)
    }
    private val LP_LOCKED_BASE = Setup("LP_LOCKED_BASE", FLOW) { f ->
        ge(f.lpLock, 90.0) && ge(f.pxPeak, 0.85) && ge(f.bp, 55.0) && le(f.mcap, 2_000_000.0)
    }
    private val MOMENTUM_PULLBACK_5M = Setup("MOMENTUM_PULLBACK_5M", FLOW) { f -> ge(f.chg1h, 10.0) && ok(f.chg5m, -6.0, -1.0) && ge(f.bp, 50.0) }
    private val RS_IN_WEAK_MARKET = Setup("RS_IN_WEAK_MARKET", FLOW) { f ->
        (f.regime == "DUMP" || f.regime == "CHOP" || f.regime == "DEAD") && ge(f.chg1h, 0.0) && ge(f.chg5m, 0.0) && ge(f.bp, 55.0)
    }
    // V5.0.7974 — established memes ($1M-$50M, deep pool) swing inside their range: buy the
    // lower part of the range once the 5-minute turns up with buyers in control (owner: BERT,
    // Jean Phil, baton, apeonfone ranges). Graded per lane like every setup.
    private val RANGE_SUPPORT_SWING = Setup("RANGE_SUPPORT_SWING", FLOW) { f ->
        ok(f.mcap, 1_000_000.0, 50_000_000.0) && ge(f.liq, 100_000.0) && ok(f.dd, 25.0, 65.0) &&
            ge(f.chg5m, 0.5) && ge(f.bp, 52.0) && geOrUnknown(f.chg1h, -12.0)
    }
    // V5.0.7974 — second wave: re-buy a coin the bot already sold once it builds a higher low
    // again near the exit (owner: Spiralism / Jean Phil second legs).
    private val SECOND_WAVE = Setup("SECOND_WAVE", STRUCT) { f -> f.secondWave7974 }
    // ── V5.0.7978 — the runner setups. Owner: "the no setup bulletin needs to be fixed.
    // obviously it needs more setups." 5.0.7976: SHITCOIN tagged NO_TRIGGER 156 of 171, and
    // the runners it refused (Memecoins +1,032%, POORELON +1,438%, $CCOW +2,162%) sat there.
    // Each is learned per lane like every setup (prior, then its own labels; a proven loser refuses).
    private val SPECIALIST_EDGE = Setup("SPECIALIST_EDGE", STRUCT) { f -> f.specialistEdge7978 }
    private val FRESH_LAUNCH_MOMENTUM = Setup("FRESH_LAUNCH_MOMENTUM", FLOW) { f ->
        le(f.age, 15.0) && le(f.mcap, 100_000.0) && ge(f.tapeBuyersPerMin, 6.0) &&
            geOrUnknown(f.tapeBuyShare, 60.0) && leOrUnknown(f.tapeLargest, 30.0)
    }
    private val MICRO_CAP_IGNITION = Setup("MICRO_CAP_IGNITION", FLOW) { f ->
        le(f.mcap, 10_000.0) && le(f.age, 15.0) && ge(f.chg5m, 10.0) && geOrUnknown(f.bp, 60.0)
    }
    private val HOLDER_SURGE = Setup("HOLDER_SURGE", FLOW) { f -> ge(f.holderVel7978, 5.0) && geOrUnknown(f.bp, 55.0) }
    private val TURNOVER_SPIKE = Setup("TURNOVER_SPIKE", FLOW) { f ->
        ge(f.turnover7978, 3.0) && ge(f.chg5m, 0.0) && geOrUnknown(f.bp, 55.0)
    }
    private val GRADUATION_APPROACH = Setup("GRADUATION_APPROACH", FLOW) { f ->
        ok(f.curve7978, 0.80, 0.97) && geOrUnknown(f.bp, 55.0) && geOrUnknown(f.chg5m, 0.0)
    }
    private val LIVESTREAM_LAUNCH = Setup("LIVESTREAM_LAUNCH", FLOW) { f -> f.live7978 && geOrUnknown(f.bp, 55.0) }
    private val COPYCAT_BETA = Setup("COPYCAT_BETA", FLOW) { f -> f.beta7978 && le(f.age, 60.0) && geOrUnknown(f.bp, 55.0) }
    private val COLOUR_SEQUENCE = Setup("COLOUR_SEQUENCE", FLOW) { f -> f.colourBuy7978 }
    private val MEME_EXTRAS_7978 = listOf(SPECIALIST_EDGE, FRESH_LAUNCH_MOMENTUM, MICRO_CAP_IGNITION, HOLDER_SURGE, TURNOVER_SPIKE,
        GRADUATION_APPROACH, LIVESTREAM_LAUNCH, COPYCAT_BETA, COLOUR_SEQUENCE)
    private val OTHER_EXTRAS_7978 = listOf(SPECIALIST_EDGE, HOLDER_SURGE, TURNOVER_SPIKE, COLOUR_SEQUENCE)
    private val MEME_LANES_7978 = setOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED")
    private val MICRO_PULLBACK_TREND = Setup("MICRO_PULLBACK_TREND", FLOW) { f -> ge(f.chg1h, 3.0) && ok(f.dd, 2.0, 8.0) && ge(f.bp, 50.0) }

    // ── V5.0.8061 — more setups. Owner: "we need more setups if so many tokens miss them". 5.0.8059: SHITCOIN tagged
    // NO_TRIGGER on most coins and the runners it refused (POKEMON +1,077%, Gemini +708%) fired no named setup. Two
    // fixes: (1) the owner's own chart reads as setups that need only price-history facts (always known): buyers in
    // control at the highs, a base breaking out, a 5-minute ignition, the first pullback after a run, a dip inside an
    // hourly uptrend, quiet accumulation, a fresh high on a push; (2) each meme lane now reads the library setups its
    // menu skipped (MOONSHOT never read ACCELERATING_TAPE, SHITCOIN's best record). Every one starts at a flow prior and
    // is graded per lane; live money still waits for a proven record (8059/8060).
    private val BUYERS_DOMINATING = Setup("BUYERS_DOMINATING", FLOW) { f -> ge(f.bp, 65.0) && ge(f.chg5m, 0.0) && ge(f.pxPeak, 0.90) && leOrUnknown(f.runup, 200.0) }
    private val BASE_BREAKOUT_FLOW = Setup("BASE_BREAKOUT_FLOW", FLOW) { f -> le(f.runup, 40.0) && ge(f.pxPeak, 0.98) && ge(f.chg5m, 3.0) && ge(f.bp, 55.0) }
    private val IGNITION_5M = Setup("IGNITION_5M", FLOW) { f -> ge(f.chg5m, 8.0) && ge(f.bp, 60.0) && leOrUnknown(f.runup, 60.0) && le(f.age, 240.0) }
    private val FIRST_PULLBACK_AFTER_RUN = Setup("FIRST_PULLBACK_AFTER_RUN", FLOW) { f -> ge(f.runup, 50.0) && ok(f.dd, 10.0, 25.0) && ge(f.bp, 50.0) && ge(f.chg5m, 0.0) }
    private val DIP_IN_UPTREND = Setup("DIP_IN_UPTREND", FLOW) { f -> ge(f.chg1h, 20.0) && ok(f.dd, 10.0, 30.0) && ge(f.chg5m, 0.0) && ge(f.bp, 50.0) }
    private val QUIET_ACCUMULATION = Setup("QUIET_ACCUMULATION", FLOW) { f -> le(f.runup, 20.0) && le(f.dd, 10.0) && ge(f.bp, 58.0) && ok(f.chg5m, -2.0, 3.0) }
    private val NEW_HIGH_PUSH = Setup("NEW_HIGH_PUSH", FLOW) { f -> ge(f.pxPeak, 0.99) && ok(f.runup, 40.0, 400.0) && ge(f.chg5m, 2.0) && ge(f.bp, 58.0) }
    private val SHAPE_8061 = listOf(BUYERS_DOMINATING, BASE_BREAKOUT_FLOW, IGNITION_5M, FIRST_PULLBACK_AFTER_RUN, DIP_IN_UPTREND, QUIET_ACCUMULATION, NEW_HIGH_PUSH)
    // ── V5.0.8383 — evidence-built setup list ──
    // Built from the network's own forward labels (Turso hive_edge_8076, 2026-10-25): CX|B feature bins per lane (n in the
    // thousands per bin) and PB|lane|setup records (n>=150). In EVERY lane the winners sat in one band: market cap 10k-5M,
    // liquidity 3k-250k, market cap <= 25x liquidity, buy pressure >= 45% (outside it: 0-9% of labels positive, inside 20-35%).
    // Within it they were bought on a pullback in a rising 1h trend (drawdown 10-50%, 0.5-0.88 of peak), not at the top.
    internal const val ENV_MCAP_MIN_8383 = 10_000.0
    internal const val ENV_MCAP_MAX_8383 = 5_000_000.0
    internal const val ENV_LIQ_MIN_8383 = 3_000.0
    internal const val ENV_LIQ_MAX_8383 = 250_000.0
    internal const val ENV_MCAP_TO_LIQ_MAX_8383 = 25.0
    internal const val ENV_BP_MIN_8383 = 45.0

    /**
     * V5.0.8383 — each specialist keeps its own identity: a band is cut for a lane ONLY where that lane's own network bins
     * proved it dead (n >= 300, positive-label rate <= 60% of the lane's average, runner rate no better than average).
     * BLUECHIP keeps its large caps, CASHGEN / QUALITY their sub-10k coins, CYCLIC its whole cap range, etc.
     */
    internal val ENVELOPE_CUTS_8383: Map<String, Set<String>> = mapOf(
        "SHITCOIN" to setOf("MCAP_LT_10K", "MCAP_GT_5M", "LIQ_LT_3K", "LIQ_GT_250K", "MCAP_LIQ_GT_25X", "BP_LT_45"),
        "MOONSHOT" to setOf("MCAP_LT_10K", "MCAP_GT_5M", "LIQ_LT_3K", "LIQ_GT_250K", "MCAP_LIQ_GT_25X"),
        "EXPRESS" to setOf("MCAP_LT_10K", "LIQ_LT_3K", "MCAP_LIQ_GT_25X", "BP_LT_45"),
        "MANIPULATED" to setOf("MCAP_LT_10K", "LIQ_LT_3K", "MCAP_LIQ_GT_25X"),
        "PROJECT_SNIPER" to setOf("MCAP_LT_10K", "LIQ_LT_3K", "MCAP_LIQ_GT_25X"),
        "CORE" to setOf("MCAP_LT_10K", "MCAP_GT_5M", "LIQ_LT_3K", "LIQ_GT_250K", "MCAP_LIQ_GT_25X"),
        "QUALITY" to setOf("LIQ_LT_3K", "MCAP_LIQ_GT_25X"),
        "BLUECHIP" to setOf("LIQ_LT_3K"),
        "TREASURY" to setOf("MCAP_LT_10K", "MCAP_GT_5M", "MCAP_LIQ_GT_25X"),
        "CASHGEN" to setOf("MCAP_GT_5M", "MCAP_LIQ_GT_25X", "BP_LT_45"),
        "CYCLIC" to setOf("MCAP_LIQ_GT_25X"),
        "DIP_HUNTER" to setOf("MCAP_GT_5M", "LIQ_GT_250K", "MCAP_LIQ_GT_25X"),
    )

    /** Pure (V5.0.8383): every envelope band [f] breaks (unknown = no verdict), lane-independent. */
    fun envelopeBreaks8383(f: F): List<String> = buildList {
        if (f.mcap.isFinite() && f.mcap > 0.0 && f.mcap < ENV_MCAP_MIN_8383) add("MCAP_LT_10K")
        if (f.mcap.isFinite() && f.mcap > ENV_MCAP_MAX_8383) add("MCAP_GT_5M")
        if (f.liq.isFinite() && f.liq > 0.0 && f.liq < ENV_LIQ_MIN_8383) add("LIQ_LT_3K")
        if (f.liq.isFinite() && f.liq > ENV_LIQ_MAX_8383) add("LIQ_GT_250K")
        if (f.mcap.isFinite() && f.liq.isFinite() && f.liq > 0.0 && f.mcap / f.liq > ENV_MCAP_TO_LIQ_MAX_8383) add("MCAP_LIQ_GT_25X")
        if (f.bp.isFinite() && f.bp < ENV_BP_MIN_8383) add("BP_LT_45")
    }

    /** Pure (V5.0.8383): null when [f] sits inside [lane]'s tradable envelope, else the first band of the lane's own cuts it breaks. */
    fun envelope8383(lane: String, f: F): String? {
        val cuts = ENVELOPE_CUTS_8383[lane] ?: return null
        return envelopeBreaks8383(f).firstOrNull { it in cuts && insideMandate8389(lane, it) }
    }

    /**
     * V5.0.8389 — an envelope floor never cuts below the specialist's OWN mandate. 8387 runtime:
     * SETUP_OUTSIDE_ENVELOPE_8383_MCAP_LT_10K=4488 — the 10k cap / 3k liquidity floors erased the early-launch band of
     * SHITCOIN (\$500 floor), EXPRESS, MOONSHOT, MANIPULATED, PROJECT_SNIPER (0.3-3 min launches) and CORE, leaving only
     * already-pumped trending coins (chase). The floor applies only to a lane whose own mandate already starts at/above it.
     */
    internal fun insideMandate8389(lane: String, band: String): Boolean = when (band) {
        "MCAP_LT_10K" -> LaneCheatSheet8323.mcapMin8323(lane) >= ENV_MCAP_MIN_8383
        "LIQ_LT_3K" -> LaneCheatSheet8323.liqMin8389(lane) >= ENV_LIQ_MIN_8383
        else -> true
    }

    private fun mcapToLiq8383(f: F): Double = if (f.mcap.isFinite() && f.liq.isFinite() && f.liq > 0.0) f.mcap / f.liq else Double.NaN
    /** Rising 1h trend, pulled back 10-50% from the peak, buyers back in, 5m no longer falling. */
    private val TREND_PULLBACK_8383 = Setup("TREND_PULLBACK_8383", FLOW) { f ->
        ge(f.chg1h, 30.0) && ok(f.dd, 10.0, 50.0) && ge(f.bp, 55.0) && ge(f.chg5m, -2.0) }
    /** The highest-runner band: 10k-50k cap with 3-8x cap/liquidity, buyers in control and 5m flat-to-up. */
    private val SWEET_SPOT_8383 = Setup("SWEET_SPOT_8383", FLOW) { f ->
        ok(f.mcap, 10_000.0, 50_000.0) && ok(mcapToLiq8383(f), 3.0, 8.0) && ge(f.bp, 55.0) && ge(f.chg5m, 0.0) }
    /** Momentum inside the band: +10..30% 5m on a +30% 1h, buyers 55-80% (not a blow-off). */
    private val BAND_MOMENTUM_8383 = Setup("BAND_MOMENTUM_8383", FLOW) { f ->
        ok(f.chg5m, 10.0, 30.0) && ge(f.chg1h, 30.0) && ok(f.bp, 55.0, 80.0) }
    /** A proven run (70%+ from the low) holding a 10-50% pullback with buyers present. */
    private val RUNUP_HOLD_8383 = Setup("RUNUP_HOLD_8383", FLOW) { f ->
        ge(f.runup, 70.0) && ok(f.dd, 10.0, 50.0) && ge(f.bp, 50.0) && ge(f.chg5m, -2.0) }
    /** Off the top (0.5-0.88 of peak) in an up hour, buyers reclaiming. */
    private val PEAK_RECLAIM_8383 = Setup("PEAK_RECLAIM_8383", FLOW) { f ->
        ok(f.pxPeak, 0.5, 0.88) && ge(f.chg1h, 5.0) && ge(f.bp, 55.0) && ge(f.chg5m, 0.0) }
    /** CASHGEN / TREASURY: the young (<= 60 min) liquid coin (labels: 45-50% positive vs 11-14% past a day). */
    private val YOUNG_LIQUID_8383 = Setup("YOUNG_LIQUID_8383", FLOW) { f ->
        le(f.age, 60.0) && ge(f.bp, 45.0) && ge(f.chg5m, 0.0) }
    /** TREASURY / CASHGEN / BLUECHIP: the strong hour (+100%) or a 400%+ run holding a 25-50% pullback. */
    private val STRONG_TREND_8383 = Setup("STRONG_TREND_8383", FLOW) { f ->
        (ge(f.chg1h, 100.0) && ge(f.bp, 45.0)) || (ge(f.runup, 400.0) && ok(f.dd, 25.0, 50.0) && ge(f.bp, 45.0)) }
    /** CYCLIC: deep liquidity for its cap (<3x) in the 10k-250k band (35-38% positive, runner bins 12-14%). */
    private val DEEP_RATIO_8383 = Setup("DEEP_RATIO_8383", FLOW) { f ->
        le(mcapToLiq8383(f), 3.0) && ok(f.mcap, 10_000.0, 250_000.0) && ge(f.bp, 45.0) }
    /** DIP_HUNTER: the dip inside a +30..100% hour with 55-80% buyers (48% positive, 16% runners). */
    private val TREND_DIP_8383 = Setup("TREND_DIP_8383", FLOW) { f ->
        ok(f.chg1h, 30.0, 100.0) && ok(f.bp, 55.0, 80.0) && ok(f.dd, 5.0, 50.0) }
    private val MEME_8383 = listOf(TREND_PULLBACK_8383, SWEET_SPOT_8383, BAND_MOMENTUM_8383, RUNUP_HOLD_8383, PEAK_RECLAIM_8383)
    /** V5.0.8383 — the evidence-built setups each lane adds (appended after every earlier menu bin). */
    private val ADDED_8383: Map<String, List<Setup>> = mapOf(
        "SHITCOIN" to MEME_8383, "MOONSHOT" to MEME_8383, "EXPRESS" to MEME_8383, "MANIPULATED" to MEME_8383,
        "PROJECT_SNIPER" to MEME_8383, "CORE" to MEME_8383, "QUALITY" to MEME_8383,
        "BLUECHIP" to listOf(TREND_PULLBACK_8383, RUNUP_HOLD_8383, STRONG_TREND_8383, PEAK_RECLAIM_8383),
        "TREASURY" to listOf(STRONG_TREND_8383, RUNUP_HOLD_8383, YOUNG_LIQUID_8383, TREND_PULLBACK_8383),
        "CASHGEN" to listOf(YOUNG_LIQUID_8383, STRONG_TREND_8383, TREND_PULLBACK_8383),
        "CYCLIC" to listOf(DEEP_RATIO_8383, BAND_MOMENTUM_8383, TREND_PULLBACK_8383),
        "DIP_HUNTER" to listOf(TREND_DIP_8383, TREND_PULLBACK_8383),
    )
    /**
     * V5.0.8383 — (lane, setup) pairs the network proved losing (PB|lane|setup n>=150, mean < 0, win rate and runner rate
     * at or below the lane's own average). They stay in the library and menu ids; they no longer fire as a lane's strategy.
     */
    internal val RETIRED_8383: Map<String, Set<String>> = mapOf(
        "BLUECHIP" to setOf("QUIET_ACCUMULATION", "BUYERS_DOMINATING", "RS_IN_WEAK_MARKET", "FLAG_CONTINUATION"),
        "CASHGEN" to setOf("BUYERS_DOMINATING", "QUIET_ACCUMULATION", "RECLAIM_AFTER_WEAKNESS"),
        "CORE" to setOf("BUYERS_DOMINATING", "QUIET_ACCUMULATION"),
        "CYCLIC" to setOf("QUIET_ACCUMULATION", "BUYERS_DOMINATING"),
        "EXPRESS" to setOf("PRE_IGNITION_BASE", "QUIET_ACCUMULATION", "LAUNCH_CONTINUATION", "LIVESTREAM_LAUNCH", "HIGHER_LOW_CONTINUATION"),
        "MANIPULATED" to setOf("GRADUATION_APPROACH", "MICRO_CAP_IGNITION", "LIVESTREAM_LAUNCH"),
        "MOONSHOT" to setOf("PRE_IGNITION_BASE", "BUYERS_DOMINATING", "LAUNCH_CONTINUATION", "LIVESTREAM_LAUNCH", "FLAG_CONTINUATION", "QUIET_ACCUMULATION"),
        "PROJECT_SNIPER" to setOf("VERIFIED_LAUNCH", "PRE_IGNITION_BASE", "LOW_RUNUP_BASE", "LIVESTREAM_LAUNCH", "BUYERS_DOMINATING",
            "GRADUATION_APPROACH", "MICRO_CAP_IGNITION"),
        "QUALITY" to setOf("QUIET_ACCUMULATION", "BUYERS_DOMINATING"),
        "SHITCOIN" to setOf("LAUNCH_CONTINUATION", "QUIET_ACCUMULATION", "PRE_IGNITION_BASE", "BUYERS_DOMINATING", "FLAG_CONTINUATION",
            "HIGHER_LOW_PULLBACK", "MICRO_FLAG", "LIVESTREAM_LAUNCH", "ACCELERATING_TAPE", "HIGHER_LOW_CONTINUATION", "COLOUR_SEQUENCE"),
        "TREASURY" to setOf("BUYERS_DOMINATING", "QUIET_ACCUMULATION"),
    )
    fun retired8383(lane: String, setup: String): Boolean =
        RETIRED_8383[lane]?.contains(setup) == true && !(setup in EARLY_FAMILY_8389 && LaneCheatSheet8323.mcapMin8323(lane) < ENV_MCAP_MIN_8383) &&
            !LaneGradeHorizon8406.retirementSuspended8406(lane, setup)   // V5.0.8406 — 5-minute evidence does not retire patience on an hour-graded lane

    // ── V5.0.8555 §LANE_SWEEP (per-lane setup & strategy audit of the 8550 log + the 559-decision edge export) ─────────
    // Every meme lane's BREAKOUT / PEAK stage lost 12-22 % at 5 minutes while BASE was the only positive stage; buys within
    // 8 % of the peak were the worst bucket (pxPeak 0.92-0.98 PF 0.05, 0.98+ PF 0.23; established coins at the high PF 0.01).
    // Retirement keeps every setup's menu id and learned bins (no learning is reset); a retired setup just no longer fires.
    //
    // V5.0.8603 §THE_CHASE_GUARD_WAS_INVERTED — removed CHASE_8555 / chaseRefused8555 (CHASE_AT_HIGH_8555). It refused every
    // momentum setup above 0.92 of the peak AND every coin whose peak was unread, so a fresh launch (at its high by definition,
    // no history below it) could never fire one. It was the single largest refusal in the bot (19:05 dump laneSweep: SHITCOIN
    // 1,183, CORE 727, MOONSHOT 672, EXPRESS 668 ...). Tested on 18,735 labelled decisions (edge 1794038024285, managed
    // stop -20 / ride +400): the coins it REFUSED netted -1.0 %/decision on the launch lanes, the coins it PASSED -5.6 % — it
    // kept the worse half. The data-backed high guards stay: PEAK_BAND_CHASE_8586 below, and LaneAuthority8577's at-high /
    // crowded-buyers legs.

    /**
     * (lane, setup) pairs the sweep retired: contradictions with the lane's own gates (never-firing) and chase setups on
     * lanes whose thesis is range / established / base.
     */
    internal val RETIRED_8555: Map<String, Set<String>> = mapOf(
        // a pre-ignition sniper refuses graduated coins; POST_MIGRATION_HOLD needs a migrated one
        "PROJECT_SNIPER" to setOf("POST_MIGRATION_HOLD"),
        // FIRST_DIP_BOUGHT wants age 3-20 min; the lane requires >= 2 h
        "DIP_HUNTER" to setOf("FIRST_DIP_BOUGHT"),
        // spike-chasing setups borrowed from other lanes (MANIPULATED BREAKOUT -12.4 %, PEAK -13.0 %; BASE +28.4 %)
        "MANIPULATED" to setOf("VOLUME_IGNITION", "BREAKOUT_RUNNER", "RS_LEADER", "BAND_MOMENTUM_8383"),
        // MOONSHOT LAUNCH -28.4 %, BREAKOUT -22.3 %; 5 of 6 live closes LOSS_BOUGHT_TOP
        "MOONSHOT" to setOf("BAND_MOMENTUM_8383", "IGNITION_5M", "BASE_BREAKOUT_FLOW", "NEW_HIGH_PUSH"),
        // established-coin lanes: 1 h >= +100 % / age <= 60 min chases (TREASURY age<60m -7.75 %, chg1h>=30 -10.7 %)
        "TREASURY" to setOf("STRONG_TREND_8383", "YOUNG_LIQUID_8383"),
        "CASHGEN" to setOf("STRONG_TREND_8383", "YOUNG_LIQUID_8383"),
        "BLUECHIP" to setOf("STRONG_TREND_8383", "TREND_PULLBACK_8383"),
        // meme setups on a quality lane (SWEET_SPOT 10-50 k cannot fire under a 75 k floor; BAND_MOMENTUM is a chase)
        "QUALITY" to setOf("SWEET_SPOT_8383", "BAND_MOMENTUM_8383"),
        "CORE" to setOf("BAND_MOMENTUM_8383"),
        // a range lane does not buy breakouts / 5-minute momentum
        "CYCLIC" to setOf("BAND_MOMENTUM_8383", "PLAN_BASE_BREAKOUT"),
    )
    fun retired8555(lane: String, setup: String): Boolean = RETIRED_8555[canon(lane)]?.contains(setup) == true
    private val sweepSkips8555 = ConcurrentHashMap<String, AtomicLong>()
    fun sweepLine8555(): String = "laneSweep8555{" + sweepSkips8555.entries.sortedByDescending { it.value.get() }.take(10)
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}"

    /**
     * V5.0.8389 — the launch / early-accumulation setups are an early-band lane's identity, not network-retirable: the
     * lane's own proven-losing refusal (7907, its own realised book) still refuses them where they lose for that lane.
     */
    internal val EARLY_FAMILY_8389 = setOf("PRE_IGNITION_BASE", "LAUNCH_CONTINUATION", "LIVESTREAM_LAUNCH", "VERIFIED_LAUNCH",
        "GRADUATION_APPROACH", "MICRO_CAP_IGNITION", "LOW_RUNUP_BASE", "QUIET_ACCUMULATION")
    private val envelopeCounts8383 = ConcurrentHashMap<String, AtomicLong>()
    private val retiredSkips8383 = ConcurrentHashMap<String, AtomicLong>()

    /** V5.0.8061 — library setups each meme lane's menu skipped (appended; never duplicates its own menu). */
    private val CROSS_8061: Map<String, List<Setup>> = mapOf(
        "SHITCOIN" to listOf(BREAKOUT_RUNNER, RS_LEADER, VOLUME_IGNITION, MOMENTUM_PULLBACK_5M, HIGHER_LOW_CONTINUATION, HIGHER_LOW_PULLBACK,
            MICRO_FLAG, FLAG_CONTINUATION, POST_EVENT_RECLAIM, SECOND_LEG, TX_VELOCITY_BREAK, VOLUME_CONTINUATION, HOLDER_EXPANSION,
            OPP_BREAKOUT_EXPANSION, OPP_RS_LEADER),
        "MOONSHOT" to listOf(ACCELERATING_TAPE, PRE_IGNITION_BASE, FIRST_PULLBACK, MOMENTUM_PULLBACK_5M, HIGHER_LOW_PULLBACK, FLAG_CONTINUATION,
            MICRO_FLAG, TX_VELOCITY_BREAK, FIRST_DIP_BOUGHT, BROAD_DISTRIBUTION, DEV_HOLDS_CROWD_BUYS),
        "EXPRESS" to listOf(PRE_IGNITION_BASE, BREAKOUT_RUNNER, RS_LEADER, FIRST_PULLBACK, LAUNCH_CONTINUATION, NET_INFLOW_SURGE, FIRST_DIP_BOUGHT),
        "MANIPULATED" to listOf(VOLUME_IGNITION, BREAKOUT_RUNNER, MOMENTUM_PULLBACK_5M, RS_LEADER, FAST_CROWD, NET_INFLOW_SURGE),
        "PROJECT_SNIPER" to listOf(PRE_IGNITION_BASE, ACCELERATING_TAPE, FAST_CROWD, FIRST_DIP_BOUGHT),
    )

    /** V5.0.8061 — the setups 8061 appends to [lane]'s menu (cross-lane + shapes), never one its menu already has. */
    private fun extras8061(lane: String, existing: List<Setup>): List<Setup> {
        val have = existing.map { it.id }.toHashSet()
        return ((CROSS_8061[lane] ?: emptyList()) + SHAPE_8061 +
            if (lane in MEME_LANES_7978) listOf(EARLY_BUYER_EXPANSION_8170) else emptyList())
            .filter { have.add(it.id) }
    }

    /** Lane -> its playbook (FIELD_MANUAL §4 families per lane; doc-derived). */
    private val MENU: Map<String, List<Setup>> = mapOf(
        "QUALITY" to listOf(PLAN_PULLBACK_RECLAIM, PLAN_BASE_BREAKOUT, PLAN_SWEEP_RECLAIM, HIGHER_LOW_PULLBACK, BREAKOUT_HOLD, RECLAIM_AFTER_WEAKNESS,
            HOLDER_EXPANSION, OPP_LIQUIDITY_EXPANSION, OPP_BREAKOUT_EXPANSION, LP_LOCKED_BASE, LOW_VOL_COIL, SECOND_LEG, MOMENTUM_PULLBACK_5M, RS_IN_WEAK_MARKET, HL_RECLAIM, RANGE_SUPPORT_SWING, SECOND_WAVE),
        "BLUECHIP" to listOf(PLAN_PULLBACK_RECLAIM, PLAN_BASE_BREAKOUT, TREND_PULLBACK, RELATIVE_STRENGTH, FLAG_CONTINUATION,
            DEEP_LIQ_TREND, LOW_VOL_COIL, MEAN_REVERSION_OVERSOLD, OPP_RS_LEADER, OPP_LIQUIDITY_EXPANSION, OPP_CONTINUATION, RS_IN_WEAK_MARKET, RANGE_SUPPORT_SWING),
        "SHITCOIN" to listOf(PLAN_PULLBACK_RECLAIM, PLAN_BASE_BREAKOUT, LAUNCH_CONTINUATION, FIRST_PULLBACK, PRE_IGNITION_BASE, CROWD_FORMING, LAUNCH_LADDER_PROVEN,
            FAST_CROWD, BROAD_DISTRIBUTION, NET_INFLOW_SURGE, FIRST_DIP_BOUGHT, DEV_HOLDS_CROWD_BUYS, CLEAN_DEV_LAUNCH, ACCELERATING_TAPE,
            GRADUATION_RUN, NO_BUNDLE_CLEAN, SOCIAL_LAUNCH, NARRATIVE_WAVE, INSIDER_ACCUMULATION, OPP_EARLY_IGNITION, HL_RECLAIM, SECOND_WAVE),
        "EXPRESS" to listOf(PLAN_BASE_BREAKOUT, VOLUME_CONTINUATION, HIGHER_LOW_CONTINUATION, MICRO_FLAG, CROWD_FORMING, LAUNCH_LADDER_PROVEN,
            ACCELERATING_TAPE, FAST_CROWD, VOLUME_IGNITION, TX_VELOCITY_BREAK, MOMENTUM_PULLBACK_5M, OPP_EARLY_IGNITION, OPP_RS_LEADER, HL_RECLAIM),
        "MOONSHOT" to listOf(PLAN_BASE_BREAKOUT, LAUNCH_CONTINUATION, BREAKOUT_RUNNER, RS_LEADER, POST_EVENT_RECLAIM, CROWD_FORMING, LAUNCH_LADDER_PROVEN,
            FAST_CROWD, NET_INFLOW_SURGE, GRADUATION_RUN, POST_MIGRATION_HOLD, BOOSTED_LAUNCH, SOCIAL_LAUNCH, NARRATIVE_WAVE,
            VOLUME_IGNITION, OPP_BREAKOUT_EXPANSION, OPP_EARLY_IGNITION, SECOND_LEG, CTO_REVIVAL, HL_RECLAIM, SECOND_WAVE),
        "PROJECT_SNIPER" to listOf(PLAN_BASE_BREAKOUT, VERIFIED_LAUNCH, LOW_RUNUP_BASE, FIRST_PULLBACK, CROWD_FORMING, LAUNCH_LADDER_PROVEN,
            CLEAN_DEV_LAUNCH, SOCIAL_LAUNCH, BROAD_DISTRIBUTION, NO_BUNDLE_CLEAN, LP_LOCKED_BASE, DEV_HOLDS_CROWD_BUYS, POST_MIGRATION_HOLD, HL_RECLAIM),
        "DIP_HUNTER" to listOf(PLAN_SWEEP_RECLAIM, SWEEP_RECLAIM_FLOW, CAPITULATION_HIGHER_LOW, SUPPORT_FLIP,
            MEAN_REVERSION_OVERSOLD, SECOND_LEG, FIRST_DIP_BOUGHT, HOLDER_EXPANSION, OPP_DIP_RECOVERY, HL_RECLAIM),
        "MANIPULATED" to listOf(PLAN_SWEEP_RECLAIM, DISTRIBUTION_RECLAIM, SWEEP_RECLAIM_FLOW, CTO_REVIVAL, ACCELERATING_TAPE, FIRST_DIP_BOUGHT, HL_RECLAIM),
        "TREASURY" to listOf(PLAN_SWEEP_RECLAIM, RANGE_LOW_BOUNCE, RECLAIM_AFTER_WEAKNESS, MICRO_PULLBACK_TREND,
            DEEP_LIQ_TREND, LOW_VOL_COIL, MEAN_REVERSION_OVERSOLD, MOMENTUM_PULLBACK_5M, OPP_DIP_RECOVERY, RANGE_SUPPORT_SWING),
        "CASHGEN" to listOf(PLAN_SWEEP_RECLAIM, RANGE_LOW_BOUNCE, RECLAIM_AFTER_WEAKNESS, MICRO_PULLBACK_TREND,
            DEEP_LIQ_TREND, LOW_VOL_COIL, MEAN_REVERSION_OVERSOLD, MOMENTUM_PULLBACK_5M, OPP_CONTINUATION, RANGE_SUPPORT_SWING),
        "CYCLIC" to listOf(PLAN_SWEEP_RECLAIM, PLAN_BASE_BREAKOUT, RANGE_LOW_BOUNCE, SUPPORT_FLIP,
            MEAN_REVERSION_OVERSOLD, LOW_VOL_COIL, OPP_LIQUIDITY_EXPANSION, SECOND_LEG, OPP_DIP_RECOVERY, RANGE_SUPPORT_SWING),
        "CORE" to listOf(PLAN_PULLBACK_RECLAIM, PLAN_BASE_BREAKOUT, PLAN_SWEEP_RECLAIM, HIGHER_LOW_PULLBACK, RANGE_LOW_BOUNCE,
            OPP_BREAKOUT_EXPANSION, OPP_RS_LEADER, HOLDER_EXPANSION, VOLUME_IGNITION, DEEP_LIQ_TREND, CROWD_FORMING, HL_RECLAIM, RANGE_SUPPORT_SWING),
    )

    // V5.0.7962 — EXPERT_ENTRY: an expert wallet's live buy on this mint (ExpertWallets7962), graded
    // per lane on forward labels like every setup (flow prior; a proven loser refuses as usual).
    private val EXPERT_ENTRY_7962 = Setup("EXPERT_ENTRY", FLOW) { f -> f.expertEntry7962 }
    private val degenSetups = listOf(
        Setup("EARLY_SUSTAINED_DEMAND", FLOW) { f ->
            f.sustainedDemand && ok(f.age, 0.0, 3.0) &&
                (f.launchPhase == "IGNITION" || f.launchPhase == "PRE_IGNITION") &&
                ok(f.tapeFromFirst, 0.0, 40.0) && le(f.tapeDevSold, 0.0)
        },
        Setup("MARKET_SECOND_WAVE_RECLAIM", STRUCT) { f -> f.marketReclaim },
        // V5.0.8720 §THE_SETUPS_THE_DATA_HAD_AND_THE_MENU_DID_NOT — the 8712 edge dataset, one row per coin (11,358), outcome
        // as a stop and a ladder would bank it; base -2.7 %, 1.7 % of coins run 100 %+. Every setup on the menu reads heat
        // (run-up, 5-minute change, new buyers, breakouts) and every such read loses; what paid was structure nobody read:
        //   a pool of $10k-50k on a coin under five minutes old      n77  +35 % (10 % run 100 %+)
        //   top holder under 15 % with a $10k-50k pool               n300 +11 % (t 3.1)
        //   a curve under 2 % filled, price at its own high          n478 +10 % first half, +9 % second half
        // Cells chosen on the first half of the data paid +8.5 % in the second half against a -3.0 % base. They are setups
        // like any other from here: graded per lane on their own forward labels, refused live when their record loses
        // (LaneAuthority8577.LIVE_SETUP_LOSES_8714), admitted on it only once it is proven. Band edges are the pocket
        // ledger's own (PocketLedger8610.bands8610).
        Setup("FRESH_DEEP_POOL_8720", STRUCT) { f -> ok(f.age, 0.0, 5.0) && ge(f.liq, 10_000.0) && f.liq < 50_000.0 },
        Setup("DISTRIBUTED_HOLDERS_8720", STRUCT) { f -> f.top.isFinite() && f.top < 15.0 && ge(f.liq, 10_000.0) && f.liq < 50_000.0 },
        Setup("EARLY_CURVE_AT_HIGH_8720", STRUCT) { f -> f.curve7978.isFinite() && f.curve7978 < 0.02 && ge(f.pxPeak, 0.98) },
    )
    private val EXPERT_LANES_7962 = setOf("SHITCOIN", "EXPRESS", "MOONSHOT", "PROJECT_SNIPER")
    // V5.0.9309 — fixed setup definitions were rebuilt on every match/prior read. Retain
    // only the final ordered menus; each predicate still reads the caller's current F.
    // Lazy initialization runs after all definitions exist and publishes one finite map.
    private val menus9309: Map<String, List<Setup>> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val built = LinkedHashMap<String, List<Setup>>(MENU.size)
        for (lane in MENU.keys) {
            built[lane] = java.util.Collections.unmodifiableList(ArrayList(checkNotNull(buildMenu9309(lane))))
        }
        java.util.Collections.unmodifiableMap(built)
    }

    private fun menuOf7962(lane: String): List<Setup>? {
        if (!MENU.containsKey(lane)) return null
        return menus9309[lane]
    }

    private fun buildMenu9309(lane: String): List<Setup>? = MENU[lane]?.let { base ->
        val upTo7978 = (if (lane in EXPERT_LANES_7962) base + EXPERT_ENTRY_7962 else base) +
            (if (lane in MEME_LANES_7978) MEME_EXTRAS_7978 else OTHER_EXTRAS_7978)   // V5.0.7978
        val upTo8061 = upTo7978 + extras8061(lane, upTo7978)   // V5.0.8061
        val native8383 = upTo8061 + added8383(lane, upTo8061)   // V5.0.8383
        val native = native8383 + launch8535(lane, native8383)   // V5.0.8535 §P1-02
        if (!isEnsemble8384(lane)) {
            if (lane in MEME_LANES_7978 || lane == "DIP_HUNTER") native + degenSetups.filter { lane != "DIP_HUNTER" || it.id == "MARKET_SECOND_WAVE_RECLAIM" } else native
        } else {
            // V5.0.8384: reuse predicates, never a donor lane's record or mandate. Every fired setup is
            // still classified/ranked/graded as (receiving lane, setup), downstream of that desk's role checks.
            val have = native.map { it.id }.toHashSet()
            native + sharedLibrary8384.filter { have.add(it.id) } + degenSetups
        }
    }

    /** Multi-tool desks borrow strategies, not ownership, age/cap eligibility, capital or learned proof. */
    fun isEnsemble8384(lane: String): Boolean = canon(lane) in setOf("CORE", "TREASURY", "CASHGEN", "CYCLIC")

    // Evaluated once, after object initialization. Stable library order is append-only, independent of election order.
    private val sharedLibrary8384: List<Setup> by lazy {
        (MENU.values.flatten() + EXPERT_ENTRY_7962 + MEME_EXTRAS_7978 + OTHER_EXTRAS_7978 +
            CROSS_8061.values.flatten() + SHAPE_8061 + EARLY_BUYER_EXPANSION_8170 + ADDED_8383.values.flatten() + LAUNCH_8535)
            .distinctBy { it.id }
    }

    /** Exact prior-release menu: used only to preserve learned Cortex bin identities across an expansion. */
    private fun nativeMenu8384(lane: String): List<Setup> = MENU[lane]?.let { base ->
        val old = (if (lane in EXPERT_LANES_7962) base + EXPERT_ENTRY_7962 else base) +
            (if (lane in MEME_LANES_7978) MEME_EXTRAS_7978 else OTHER_EXTRAS_7978)
        val previous = old + extras8061(lane, old)
        previous + added8383(lane, previous)
    }.orEmpty()

    /** V5.0.8535 §P1-02 — the meme launch lanes read the ignition / retest strategies (appended after every earlier bin). */
    private fun launch8535(lane: String, existing: List<Setup>): List<Setup> {
        if (lane !in MEME_LANES_7978) return emptyList()
        val have = existing.map { it.id }.toHashSet()
        return LAUNCH_8535.filter { have.add(it.id) }
    }

    /** V5.0.8383 — this lane's evidence-built setups, never one its menu already has. */
    private fun added8383(lane: String, existing: List<Setup>): List<Setup> {
        val have = existing.map { it.id }.toHashSet()
        return ADDED_8383[lane].orEmpty().filter { have.add(it.id) }
    }

    /** Pure: the setups of [lane]'s menu that [f] fires (empty = no trigger; unknown lane = null). */
    fun matches(lane: String, f: F): List<Setup>? = menuOf7962(lane)?.filter { s ->
        try { s.fires(f) } catch (_: Throwable) {
            try { PipelineHealthCollector.labelInc("SETUP_CLASSIFIER_ERROR_8084_${s.id}") } catch (_: Throwable) {}
            false
        }
    }

    /** V5.0.8084 — every setup of [lane]'s menu evaluated: (fired ids, ids whose predicate threw); null = no playbook. */
    internal fun matchDetailed8084(lane: String, f: F): Pair<List<String>, List<String>>? {
        val menu = menuOf7962(lane) ?: return null
        val fired = ArrayList<String>(4); val errs = ArrayList<String>(0)
        for (s in menu) try { if (s.fires(f)) fired.add(s.id) } catch (_: Throwable) { errs.add(s.id) }
        return fired to errs
    }

    internal fun inMenu9881(lane: String, setup: String) = menuOf7962(lane)?.any { it.id == setup } == true
    fun menuIds(lane: String): List<String> = menuOf7962(lane)?.map { it.id }.orEmpty()

    private val namedSetups9325: Map<String, Setup> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        menus9309.values.asSequence().flatten().associateBy { it.id }
    }

    /**
     * Revalidate a known setup on the admission's exact current feature frame. A recently cached
     * native opinion can name a predicate that has stopped firing since that opinion was made.
     * Null means an external native identity, whose own event authority remains with its owner.
     */
    fun namedSetupFires9325(lane: String, setup: String, f: F?): Boolean? {
        val named = menuOf7962(canon(lane))?.firstOrNull { it.id == setup } ?: namedSetups9325[setup]
            ?: return if (SetupAuthority8535.externalEvent8535(lane, setup, f)) null else false
        if (f == null) return false
        return try { named.fires(f) } catch (_: Throwable) { false }
    }

    /** V5.0.8383 — the lanes that have a playbook (each must carry an envelope evidence row). */
    fun menuLanes8383(): Set<String> = MENU.keys

    // ── features ──

    private fun canon(lane: String): String {
        val c = try { com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane).uppercase() } catch (_: Throwable) { "" }
        return if (c.isBlank()) lane.trim().uppercase() else c
    }

    // V5.0.8399 — the last resolved feature set per mint: the economics gate (NetEdge8030.executableMove8153) reads the
    // SAME dated hour move the classifier judged, not the raw row scalar.
    // The economics reader consumes only the hour change. Do not retain thousands
    // of full feature objects and their provenance maps for this one number.
    private class Hour9499(val atMs: Long, val change: Double)
    private val lastF8399 = ConcurrentHashMap<String, Hour9499>()
    private val passMemo9688: MutableMap<String, com.lifecyclebot.engine.PassFrame9499<F>> =
        java.util.Collections.synchronizedMap(object : LinkedHashMap<String, com.lifecyclebot.engine.PassFrame9499<F>>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.lifecyclebot.engine.PassFrame9499<F>>?): Boolean =
                size > PASS_MEMO_CAP_9688
        })
    private const val PASS_MEMO_CAP_9688 = 256
    internal const val RESOLVED_F_TTL_MS_8399 = 30_000L
    private fun remember8399(mint: String, nowMs: Long, f: F) {
        if (mint.isBlank()) return
        if (lastF8399.size > 4_000) lastF8399.entries.removeIf { nowMs - it.value.atMs > RESOLVED_F_TTL_MS_8399 }
        lastF8399.compute(mint) { _, old -> if (old != null && old.atMs > nowMs) old else Hour9499(nowMs, f.chg1h) }
    }

    /**
     * The hour move the setup classifier resolved for [ts] within [RESOLVED_F_TTL_MS_8399]; before any classification the
     * row's own reading only while its observation is fresh (chgObs8084 OBSERVED), else NaN (unknown, never a default 0 or
     * a stale sign). Pure apart from the memo.
     */
    /** Pure (V5.0.9590): the hour change was stamped by its own writer inside the observation window. */
    fun hourOwnClockFresh9590(hourObservedAtMs: Long, nowMs: Long): Boolean =
        hourObservedAtMs > 0L && nowMs - hourObservedAtMs in 0L..OBS_FRESH_MS_8084

    fun resolvedChg1h8399(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double {
        lastF8399[ts.mint]?.let { if (nowMs - it.atMs in 0L..RESOLVED_F_TTL_MS_8399) return it.change }
        // V5.0.9590 — the hour move is dated by the hour move's own clock (TokenFacts CHANGE_1H_PCT), not the 5-minute
        // change's: a stale or undated negative hour was read as observed and deferred the coin as a falling hour.
        return if (chgObs8084(ts.lastPriceChange5m, ts.lastPriceChange1h, ts.priceChangeObservedAtMs8084, nowMs) == Obs8084.OBSERVED &&
            hourOwnClockFresh9590(ts.hourChangeObservedAtMs8506, nowMs)) ts.lastPriceChange1h else Double.NaN
    }

    /** Pure (V5.0.8531): the verified birth age when known, else the minutes since the coin's pool opened; NaN without either. */
    fun tradingAgeMin8531(birthAgeMin: Double, poolOpenedAtMs: Long?, nowMs: Long): Double {
        if (birthAgeMin.isFinite() && birthAgeMin >= 0.0) return birthAgeMin
        if (poolOpenedAtMs == null || poolOpenedAtMs <= 0L || poolOpenedAtMs > nowMs) return Double.NaN
        return (nowMs - poolOpenedAtMs) / 60_000.0
    }

    /** V5.0.9729 — the stamp of everything a coin's frame is read from (0 = not stampable), for the other answers of its decision. */
    internal fun inputStamp9729(ts: TokenState): Long = passKey9689(ts)

    private fun passKey9689(ts: TokenState): Long {
        val base = try { inputKey8084(ts) } catch (_: Throwable) { 0L }
        if (base == 0L) return 0L
        val gen = try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }
        val paper = try { if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) 1L else 0L } catch (_: Throwable) { 0L }
        return base xor ((gen shl 1) or paper)
    }

    /**
     * V5.0.9727 — one decision built this frame 12 times: the 9688 memo answers only the very same millisecond and the
     * questions of one pass each carry their own. Its first frame now answers them all while the coin's inputs stand.
     */
    fun features(ts: TokenState, nowMs: Long = System.currentTimeMillis()): F {
        val key = passKey9689(ts)
        if (key == 0L) return frame9727(ts, nowMs, key).forLane9499()
        return com.lifecyclebot.engine.DecisionAnswers9727.of(com.lifecyclebot.engine.DecisionAnswers9727.Metric.FEATURES,
            ts.mint, ts, key, nowMs) { frame9727(ts, nowMs, key) }!!.forLane9499()
    }

    private fun frame9727(ts: TokenState, nowMs: Long, key: Long): F {
        if (key != 0L && ts.mint.isNotBlank()) {
            passMemo9688[ts.mint]?.read(ts, ts.mint, nowMs, key)?.let { return it }
        }
        return featuresUnmemoized8399(ts, nowMs).also { built ->
            remember8399(ts.mint, nowMs, built)
            if (key != 0L && ts.mint.isNotBlank() && passKey9689(ts) == key) {
                passMemo9688[ts.mint] = com.lifecyclebot.engine.PassFrame9499(ts, ts.mint, nowMs, key, built)
            } else if (ts.mint.isNotBlank()) {
                passMemo9688.remove(ts.mint)
            }
        }
    }

    private fun featuresUnmemoized8399(ts: TokenState, nowMs: Long): F {
        // superseded by V5.0.9465 — snapshot(ts) read a later wall clock inside this supplied-time feature frame.
        val s = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts, nowMs) } catch (_: Throwable) { null }
        fun pos(v: Double?) = if (v != null && v.isFinite() && v > 0.0) v else Double.NaN
        fun nn(v: Double?) = if (v != null && v.isFinite() && v >= 0.0) v else Double.NaN
        val plan = try { com.lifecyclebot.engine.truth.TradePlan7739.readForEntry7837(ts, nowMs).setup?.name } catch (_: Throwable) { null }
        val phase = try { com.lifecyclebot.engine.truth.FreshLaunchSelector7737.shapingRead7871(ts, nowMs)?.first?.substringBefore('|') } catch (_: Throwable) { null }
        // V5.0.8553 — an uncomputed momentum (under 5 samples / no earlier volume) reads NaN, not the 0.0 default (362 of 559 dataset rows)
        val volAcc = try { com.lifecyclebot.engine.MomentumPredictorAI.getMomentum(ts.mint)?.takeIf { it.volumeAccelObserved8553 }?.volumeAccelerationScore } catch (_: Throwable) { null }
        // 8666: signed/live trade callbacks already carry buyer wallets and SOL sizes.
        // A walletless curve snapshot must never manufacture a buyer or volume print.
        val buyerFlow8666 = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(ts.mint, nowMs) } catch (_: Throwable) { null }
        val tape = try { com.lifecyclebot.engine.market.LaunchTape7921.features(ts.mint, nowMs) } catch (_: Throwable) { null }
        val flow = try { com.lifecyclebot.engine.WhaleDetector.launchFlow7401(ts.mint, nowMs = nowMs) } catch (_: Throwable) { null }
        // The legacy reader returns an all-zero object even for an absent queue.
        // Only an actual, in-window print makes its counts observations. A real
        // sells-only window still has zero buys; no new entry gate is introduced.
        val observedCountFlow9047 = flow?.takeIf { it.countsObserved9047(nowMs) }
        val opp = try { com.lifecyclebot.engine.market.MarketSweep7297.opportunityFor7777(ts.mint) } catch (_: Throwable) { null }
        val social = try { com.lifecyclebot.network.DexScreenerSocialSource.peek7895(ts.mint, nowMs) } catch (_: Throwable) { null }
        val creator = try {
            com.lifecyclebot.engine.OperatorRegistry.getDevWallet(ts.mint)?.let { com.lifecyclebot.network.HeliusCreatorHistory.peek7895(it) }
        } catch (_: Throwable) { null }
        val seenCreator9829 = try {
            com.lifecyclebot.engine.truth.LaunchFacts8840.creatorRecord9829(ts.mint)?.let { com.lifecyclebot.engine.truth.LaunchFacts8840.creatorFacts9829(it) }
        } catch (_: Throwable) { null }
        val narrative = try { com.lifecyclebot.v4.meta.NarrativeFlowAI.getNarrativeForSymbol(ts.symbol) } catch (_: Throwable) { null }
        // V5.0.7925 — a default is not a reading. Buy pressure sits at its 50/50
        // default until a tape or DexScreener writes it; price changes sit at 0 and
        // peak/drawdown/run-up read 1.0/0/0 on a one-point history. Those defaults
        // satisfied setups (e.g. VOLUME_CONTINUATION on a token with no data), so a
        // candidate with no evidence escaped the NO_TRIGGER refusal. Unobserved = NaN.
        // V5.0.8084 — validity from observation metadata, not value guesses: a stamped 50/50 tape and a stamped 0% move
        // are real readings; an unstamped default is not; three points must be time-ordered, spaced, sane and fresh.
        // Read the value from the same observation as its timestamp, not a
        // potentially older router snapshot whose pressure has no matching stamp.
        val bpRaw = ts.lastBuyPressurePct
        // V5.0.8407 — a thin history is first filled from the exchange's own reported 5m/1h changes (DiscoveryCapture8400).
        if (ts.history.size < 3) try { com.lifecyclebot.engine.truth.DiscoveryCapture8400.seedShape8407(ts, nowMs) } catch (_: Throwable) {}
        val shapeObs = try { shapeObs8084(com.lifecyclebot.engine.SignalHistory9302.tail(ts.history, 64), nowMs) } catch (_: Throwable) { Obs8084.UNKNOWN }
        // The shared store may contain a prior tape fallback. Read that window again below
        // so a seller turn, expiry or real 1h change cannot be hidden by the previous snapshot.
        val bpObs = if (ts.facts8551[com.lifecyclebot.engine.truth.TokenFacts.Field.BUY_PRESSURE_PCT]?.source == "TAPE_8100")
            Obs8084.UNKNOWN else bpObs8084(bpRaw, ts.lastSellPressurePct, ts.buyPressureObservedAtMs8084, nowMs)
        val chgObs = if (ts.facts8551[com.lifecyclebot.engine.truth.TokenFacts.Field.CHANGE_5M_PCT]?.source == "TAPE_8100")
            Obs8084.UNKNOWN else chgObs8084(ts.lastPriceChange5m, ts.lastPriceChange1h, ts.priceChangeObservedAtMs8084, nowMs)
        // V5.0.8094 entry repair — the 8094 tick-shape fallback is withdrawn: a handful of mixed-source ticks
        // "classified" fresh tokens the minute history could not, and LIVE_PROVEN_SETUP_ONLY then admitted them
        // (live WR 15-35%). Unobserved shape / change stays unobserved (DATA_INCOMPLETE), as through 8093.
        val shapeKnown = shapeObs == Obs8084.OBSERVED
        val chgKnown = chgObs == Obs8084.OBSERVED
        // A new complete execution window can also supersede older external
        // pressure, as on the native lane. This is evidence selection, not a veto.
        val tape8100 = try { com.lifecyclebot.engine.truth.TradeTape8100.read8100(ts.mint, nowMs) } catch (_: Throwable) { null }
        val bpKnown = bpObs == Obs8084.OBSERVED &&
            !com.lifecyclebot.engine.LaneInputTruth8236.newerExecutedPressure9883(tape8100, ts.buyPressureObservedAtMs8084, nowMs)
        val tapeShape8100 = if (!shapeKnown) tape8100?.shape else null
        val tapeBp8100 = if (!bpKnown) tape8100?.executedBp else null
        val tapeChg8100 = if (!chgKnown) tape8100?.chg else null
        try {
            if (tapeShape8100 != null) com.lifecyclebot.engine.truth.TradeTape8100.noteFilled8100("shape")
            if (tapeBp8100 != null) com.lifecyclebot.engine.truth.TradeTape8100.noteFilled8100("bp")
            if (tapeChg8100 != null) com.lifecyclebot.engine.truth.TradeTape8100.noteFilled8100("chg")
        } catch (_: Throwable) {}
        val liqObs = if (pos(s?.liquidityUsd).isFinite()) Obs8084.OBSERVED else Obs8084.UNKNOWN
        // V5.0.8169 — an input the token's own reading and the trade tape both left unobserved is read from any other
        // healthy source that states it (a fresh DexScreener pair, the market sweep row); SetupFeatureResolver8169 names
        // the source, or every source's reason when none can. Never overrides a reading, never a default.
        val swaps8169 = (flow != null && flow.buyTx60s + flow.sellTx60s > 0) || tape8100 != null
        val fill8169 = try {
            com.lifecyclebot.engine.truth.SetupFeatureResolver8169.fillFor8169(ts.mint, nowMs, bpObs.name, if (bpKnown) nn(bpRaw).takeIf { it.isFinite() } else null, tapeBp8100,
                chgObs.name, if (chgKnown) (ts.lastPriceChange5m to ts.lastPriceChange1h) else null, tapeChg8100, shapeObs.name, shapeKnown, tapeShape8100 != null,
                pos(s?.liquidityUsd).takeIf { it.isFinite() }, tape8100 != null, tape != null, nn(s?.ageMin), swaps8169)
        } catch (_: Throwable) { null }
        val altBp8169 = if (!bpKnown && tapeBp8100 == null) fill8169?.bp?.value else null
        val altChg8169 = if (!chgKnown && tapeChg8100 == null) fill8169?.chg?.value else null
        val altLiq8169 = if (liqObs != Obs8084.OBSERVED) fill8169?.liq?.value else null
        // V5.0.8144 — name each missing input separately (per-feature counters), not one DATA_INCOMPLETE.
        // V5.0.8531 — the coin's trading age: its verified birth, else when its pool opened (every pool producer: DexScreener
        // pairCreatedAt, Jupiter firstPool, PoolCreationTime7385). 8527: CORE setup reads DATA_INCOMPLETE 4,666 of 15,871 with
        // age missing 7,174 times while the pool time was held as an unused "lower bound". First-seen time is never used.
        val age8531 = tradingAgeMin8531(nn(s?.ageMin),
            try { com.lifecyclebot.engine.truth.AdmissionBirth8144.poolFloorMs8417(ts.mint) } catch (_: Throwable) { null }, nowMs)
        // V5.0.8798 — a launch's own executed prices since birth (LaunchTape7921, now fed by every program-stream print) are its
        // shape when neither the candles nor the trade tape read one: run from its low, distance from its peak.
        val launchShape8798 = if (!shapeKnown && tapeShape8100 == null) tape?.takeIf {
            it.trades8287 >= 3 && it.runupFromLowPct8798.isFinite() && it.fromPeakPct.isFinite()
        } else null
        // V5.0.8798 — the holder count is a fact with its own time (TokenFacts.writeHolders8798); a launch under an hour old is
        // asked every two minutes (paced, never blocking) so two counts give its velocity.
        val holderFact8798 = try { com.lifecyclebot.engine.truth.TokenFacts.holders8798(ts.mint, nowMs) } catch (_: Throwable) { null }
        if (age8531.isFinite() && age8531 < 60.0 && (holderFact8798 == null || nowMs - holderFact8798.observedAtMs >= com.lifecyclebot.network.JupiterHolders8128.YOUNG_REFRESH_MS_8798)) {
            try { com.lifecyclebot.network.JupiterHolders8128.holders8128(ts.mint, nowMs, com.lifecyclebot.network.JupiterHolders8128.YOUNG_REFRESH_MS_8798) } catch (_: Throwable) {}
        }
        val holderVel8798 = try { com.lifecyclebot.engine.truth.TokenFacts.holderVelocity8798(ts.mint, nowMs) } catch (_: Throwable) { Double.NaN }
        try { com.lifecyclebot.engine.ProofDataFeatureCoverage8144.observe8144(ts.mint, nowMs, bp = bpKnown || tapeBp8100 != null || altBp8169 != null, chg = chgKnown || tapeChg8100 != null || altChg8169 != null, launchTape = tape != null, structure = shapeKnown || tapeShape8100 != null, context = !plan.isNullOrBlank() || !phase.isNullOrBlank() || opp != null, liquidity = liqObs == Obs8084.OBSERVED || altLiq8169 != null, birth = age8531.isFinite(), swaps = swaps8169) } catch (_: Throwable) {}
        return F(
            age = age8531,
            runup = if (shapeKnown) nn(s?.runupFromLocalLowPct) else tapeShape8100?.runupPct ?: launchShape8798?.runupFromLowPct8798 ?: Double.NaN,
            pxPeak = if (shapeKnown) pos(s?.currentVsPeak) else tapeShape8100?.vsPeak ?: launchShape8798?.let { 1.0 + it.fromPeakPct / 100.0 } ?: Double.NaN,
            dd = if (shapeKnown) nn(s?.drawdownFromPeakPct) else tapeShape8100?.ddPct ?: launchShape8798?.let { -it.fromPeakPct } ?: Double.NaN,
            bp = if (bpKnown) nn(bpRaw) else tapeBp8100 ?: altBp8169 ?: Double.NaN, liq = altLiq8169 ?: pos(s?.liquidityUsd), mcap = pos(s?.marketCapUsd),
            top = nn(s?.topHolderPct),
            chg5m = if (chgKnown) ts.lastPriceChange5m.takeIf { it.isFinite() } ?: Double.NaN else tapeChg8100?.first ?: altChg8169?.first ?: Double.NaN,
            chg1h = if (chgKnown) ts.lastPriceChange1h.takeIf { it.isFinite() } ?: Double.NaN else tapeChg8100?.second ?: altChg8169?.second ?: Double.NaN,
            holderGrowth = ts.holderGrowthRate.takeIf { ts.holderDataResolved && it.isFinite() } ?: Double.NaN,
            // V5.0.7925 — 0 is a real reading (flat or falling volume), not "unknown".
            volAccel = buyerFlow8666?.volumeAccelScore?.takeIf { it.isFinite() }
                ?: volAcc?.takeIf { it.isFinite() } ?: Double.NaN,
            planSetup = plan.orEmpty(), launchPhase = phase.orEmpty(),
            crowdForming = try {
                com.lifecyclebot.engine.market.LaunchTape7921.promoted(ts.mint) ||
                    tape?.let { com.lifecyclebot.engine.market.LaunchTape7921.priorPass(it) } == true
            } catch (_: Throwable) { false },
            // V5.0.7924 — every input below is a read-only cache peek; none fetches.
            tapeCrowd = tape?.crowdBuyers?.toDouble() ?: buyerFlow8666?.distinctBuyers60s?.toDouble() ?: Double.NaN,
            tapeNetSol = tape?.crowdNetSol ?: buyerFlow8666?.netSol60s ?: Double.NaN,
            // A lifetime launch average can mask a fresh 15/60-second buyer surge.
            // Prefer the newer executed window; keep the launch witness as fallback.
            tapeBuyersPerMin = buyerFlow8666?.buyersPerMin ?: tape?.buyersPerMin ?: Double.NaN,
            tapeBuyShare = buyerFlow8666?.buySharePct?.takeIf { it.isFinite() }
                ?: tape?.takeIf { it.crowdBuyers > 0 }?.buySharePct ?: Double.NaN,
            tapeLargest = tape?.takeIf { it.crowdBuyers > 0 }?.largestBuyerPct ?: Double.NaN,
            tapeTop3 = tape?.takeIf { it.crowdBuyers > 0 }?.top3Pct ?: Double.NaN,
            tapeDevSold = tape?.let { if (it.devSold) 1.0 else 0.0 } ?: Double.NaN,
            tapeFromPeak = tape?.fromPeakPct ?: Double.NaN,
            tapeFromFirst = tape?.fromFirstPct ?: Double.NaN,
            buyTx15s = buyerFlow8666?.buyTx15s?.toDouble() ?: observedCountFlow9047?.buyTx15s?.toDouble() ?: Double.NaN,
            buyTxPrev15s = buyerFlow8666?.buyTxPrev15s?.toDouble() ?: observedCountFlow9047?.buyTxPrev15s?.toDouble() ?: Double.NaN,
            repeatBuyers60s = buyerFlow8666?.repeatBuyers60s?.toDouble()
                ?: observedCountFlow9047?.repeatBuyerWallets60s?.toDouble() ?: Double.NaN,
            oppSetup = opp?.setup.orEmpty(),
            oppPercentile = opp?.percentile ?: Double.NaN,
            oppRs = opp?.relativeStrengthPct ?: Double.NaN,
            oppVolAccel = opp?.volumeAcceleration ?: Double.NaN,
            oppTxAccel = opp?.txAcceleration ?: Double.NaN,
            oppLiqDelta = opp?.liquidityDeltaPct ?: Double.NaN,
            boost = social?.boostTotal ?: Double.NaN,
            socials = social?.links() ?: Double.NaN,
            cto = social?.communityTakeover == true,
            // V5.0.9829 — the creator's record from the bot's own decoded launches when Helius has none (DAS read 0 of 14,443)
            devTokens = creator?.takeIf { it.tokensCreated > 0 }?.tokensCreated?.toDouble() ?: seenCreator9829?.first ?: Double.NaN,
            devRugRate = creator?.takeIf { it.tokensCreated > 0 }?.rugRate ?: seenCreator9829?.second ?: Double.NaN,
            devKnownRugger = creator?.isKnownRugger == true || seenCreator9829?.third == true,
            holders = holderFact8798?.value ?: ts.history.lastOrNull()?.holderCount?.takeIf { it > 0 }?.toDouble() ?: Double.NaN,
            insider = try { com.lifecyclebot.v3.scoring.InsiderTrackerAI.accumulationScore7925(ts.mint).takeIf { it > 0 }?.toDouble() } catch (_: Throwable) { null } ?: Double.NaN,
            narrativeHeat = narrative?.narrativeHeat ?: Double.NaN,
            narrativeExhaustion = narrative?.themeExhaustion ?: Double.NaN,
            bundleLargest = try {
                com.lifecyclebot.engine.BundleDetector.cachedFresh7763(ts.mint)
                    ?.takeIf { it.bundleRisk != com.lifecyclebot.engine.BundleDetector.BundleRisk.UNKNOWN }?.largestBundlePct
            } catch (_: Throwable) { null } ?: Double.NaN,
            lpLock = ts.safety.lpLockPct.takeIf { it >= 0.0 && it.isFinite() } ?: Double.NaN,
            txVelocity = try { com.lifecyclebot.engine.truth.TokenFacts.txPerMin(ts, nowMs) } catch (_: Throwable) { Double.NaN },
            volatility = ts.volatility ?: Double.NaN,
            regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "" },
            launchLadderProven = try {
                // V5.0.8534 — a timing feature read at $10: an unread depth is not the 20 % guard (an unread launch could never read PROVEN).
                val cost = com.lifecyclebot.engine.truth.FieldManual7715.labelCostPct8534(10.0, ts.lastLiquidityUsd.takeIf { it.isFinite() } ?: 0.0, ts.mint).first
                com.lifecyclebot.engine.truth.FreshLaunchSelector7737.launchRead7742(ts, cost, nowMs).verdict ==
                    com.lifecyclebot.engine.truth.FreshLaunchSelector7737.LaunchVerdict.PROVEN
            } catch (_: Throwable) { false },
            expertEntry7962 = try { com.lifecyclebot.engine.ExpertWallets7962.expertEntryLive7962(ts.mint, nowMs) } catch (_: Throwable) { false },
            structureHlReclaim = try { com.lifecyclebot.engine.chart.StructureTracker7962.hlReclaim7962(ts.mint, nowMs) } catch (_: Throwable) { false },
            secondWave7974 = try {
                secondWave7974(ts.lastExitTs, ts.lastExitPrice, ts.lastPrice, nowMs, ts.position.isOpen) &&
                    com.lifecyclebot.engine.chart.StructureTracker7962.hlReclaim7962(ts.mint, nowMs)
            } catch (_: Throwable) { false },
            holderVel7978 = if (holderVel8798.isFinite()) holderVel8798 else try {
                val h = ts.history
                val last = h.lastOrNull()
                val then = h.lastOrNull { it.ts <= (last?.ts ?: 0L) - 5 * 60_000L && it.holderCount > 0 }
                if (last == null || then == null) Double.NaN
                else com.lifecyclebot.engine.truth.SpecialistMiner7972.holderVelocity7972(last.holderCount, then.holderCount, (last.ts - then.ts) / 60_000.0)
            } catch (_: Throwable) { Double.NaN },
            turnover7978 = try {
                val v = ts.history.lastOrNull()?.volumeH1 ?: Double.NaN
                if (ts.lastMcap > 0.0 && v.isFinite() && v > 0.0) v / ts.lastMcap else Double.NaN
            } catch (_: Throwable) { Double.NaN },
            // V5.0.8803 — the curve's own state (graduation, proven pool, live account), never inverted from the market cap
            curve7978 = try { com.lifecyclebot.engine.market.MemeMeta7973.curveProgress8803(ts.mint, nowMs) } catch (_: Throwable) { Double.NaN },
            live7978 = try {
                com.lifecyclebot.engine.market.MemeMeta7973.live7973(ts.mint, nowMs) || com.lifecyclebot.engine.market.MemeMeta7973.koth7973(ts.mint, nowMs)
            } catch (_: Throwable) { false },
            beta7978 = try { com.lifecyclebot.engine.market.MemeMeta7973.beta7973(ts.mint, ts.symbol, ts.name, nowMs) } catch (_: Throwable) { false },
            colourBuy7978 = try { com.lifecyclebot.engine.chart.ChartReader7950.cachedRead7955(ts.mint)?.colorBuy7968 == true } catch (_: Throwable) { false },
            migrated8308 = try { ts.tokenMap.migratedOrGraduated } catch (_: Throwable) { false },
            newBuyers15s8666 = buyerFlow8666?.newBuyers15s?.toDouble() ?: Double.NaN,
            sustainedDemand = buyerFlow8666?.sustainedDemand == true,
            marketReclaim = com.lifecyclebot.engine.truth.MemeStrategies8546.currentMarketReclaim(ts.mint, nowMs),
        ).also { f ->
            f.obs8084 = mapOf("bp" to (if (tapeBp8100 != null || altBp8169 != null) Obs8084.OBSERVED else bpObs),
                "chg" to (if (tapeChg8100 != null || altChg8169 != null) Obs8084.OBSERVED else chgObs),
                "shape" to (if (tapeShape8100 != null || launchShape8798 != null) Obs8084.OBSERVED else shapeObs),
                "liq" to (if (altLiq8169 != null) Obs8084.OBSERVED else liqObs),
                "age" to (if (f.age.isFinite()) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "mcap" to (if (f.mcap.isFinite()) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "tape" to (if (tape != null) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "flow" to (if (flow != null || buyerFlow8666 != null) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "holders" to (if (f.holders.isFinite() || f.holderGrowth.isFinite()) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "opp" to (if (opp != null) Obs8084.OBSERVED else Obs8084.UNKNOWN),
                "volAccel" to (if (f.volAccel.isFinite()) Obs8084.OBSERVED else Obs8084.UNKNOWN))
        }
    }

    // ── learning ──

    private class Book { val stats = HashMap<String, CortexLedger7885.Stat>() }
    /** V5.0.8094 — per lane: "setup|timingBand" -> the same forward grade, split by WHEN in the move the coin was taken. */
    private val timingBooks8094 = HashMap<String, HashMap<String, CortexLedger7885.Stat>>()
    /** V5.0.8094 — mint|labelLane -> the timing band at the decision (session-only; a restart grades without a band). */
    private val pendingTiming8094 = ConcurrentHashMap<String, String>()

    private val books = HashMap<String, Book>()          // lane
    // V5.0.9656 — per-lane revision + cached JSON so unchanged lanes are never cloned or re-encoded on checkpoint.
    private val bookLaneRev9656 = HashMap<String, Long>()
    private val timingLaneRev9656 = HashMap<String, Long>()
    private val cachedBookLaneRev9656 = HashMap<String, Long>()
    private val cachedTimingLaneRev9656 = HashMap<String, Long>()
    private val cachedBookLaneJson9656 = HashMap<String, String>()
    private val cachedTimingLaneJson9656 = HashMap<String, String>()
    private val pending = ConcurrentHashMap<String, Pair<String, String>>()   // mint|labelLane -> (lane, setup)
    // Additive 8372 sidecar. Legacy maps, aggregates and their codecs are retained unchanged;
    // only callers supplying an exact decision timestamp use the new revision path.
    private val episodes8372 = LaneSetupEpisodes8372()
    private val checkpoints8372 = LanePlaybookCheckpoint8372()
    private val checkpointRequested8372 = AtomicBoolean(false)
    private val checkpointRunning8372 = AtomicBoolean(false)
    private val checkpointWorker8372 = com.lifecyclebot.util.IdleThreads9728.single { task ->
        Thread(task, "AatePlaybookCheckpoint8372").apply { isDaemon = true }
    }
    private const val FORWARD_RECEIPT_8871 = "LANE_PLAYBOOK_FORWARD_RECEIPT_8871|"
    private const val FORWARD_BATCH_8871 = 32 // Same bounded pass as the producer's outcome outbox.
    private val independentWaiting8871 = ConcurrentHashMap<String, ForwardOutcomeDelivery8404>()
    // Accessed only inside checkpoints8372's ordered save boundary.
    private val independentReady8871 = LinkedHashMap<String, String>()
    /** V5.0.8309 — census: pending labels / timing stamps (~220 B), lane books (~200 B a Stat), timing books. */
    fun estBytes8309(): Long = (pending.size + pendingTiming8094.size).toLong() * 220L +
        (try { books.values.toList().sumOf { it.stats.size } + timingBooks8094.values.toList().sumOf { it.size } } catch (_: Throwable) { 0 }).toLong() * 200L
    fun memCount8309(): Int = pending.size + pendingTiming8094.size + (try { books.size + timingBooks8094.size } catch (_: Throwable) { 0 })
    private val refusals = ConcurrentHashMap<String, AtomicLong>()
    private val tagged = ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var loaded = false
    private val sincePersist = AtomicLong(0)

    /**
     * V5.0.8187 §EXECUTABLE_LABELS — every authority read of a setup record (proof, expected value, graduated authority,
     * Kelly share, ranking) reads it executable: the lane's label-to-bank gap off its mean, and blended toward the setup's own
     * realised closes where they contradict it (Cortex7885.executableCopy8187). [statRaw8187] is the stored record (display).
     */
    private fun stat(lane: String, setup: String): CortexLedger7885.Stat? {
        // V5.0.8337 (FIX 7b) — the 8114 read is the 8114 record: local + the hive at full weight, uncapped (superseded by
        // V5.0.8337 — 8326 returned the 8187-capped, 8291 hive-limited record, so inLegacy8326 never read 8114's evidence).
        // V5.0.8365: keep the 8114 raw hive, but subject authority reads to the same
        // executable SOL shortfall and live-close feedback as every current setup.
        val raw = statRaw8187(lane, setup) ?: return null
        val rr = try { Cortex7885.setupRealised8187(lane, setup) } catch (_: Throwable) { null }
        // V5.0.8295 — losing realised closes are applied by LaneRealisedGovernor8295 (from the first close, with the lane's own
        // bank); the 8187 blend keeps only its other direction here so a losing close is never counted twice.
        val rrN = rr?.getOrNull(0) ?: 0.0; val rrM = rr?.getOrNull(1) ?: Double.NaN
        val exec = try {
            Cortex7885.executableCopy8187(raw, Cortex7885.executableOffset8187(lane), realisedLift8559(rrN, rrM), rrM)
        } catch (_: Throwable) { raw }
        return try { LaneRealisedGovernor8295.governedCopy8295(exec, rr, laneRealised8295(lane)) } catch (_: Throwable) { exec }
    }

    /**
     * V5.0.8325 §FAVOUR_IS_LOCAL — caller holds the lock. This install's OWN record of ([lane], [setup]) ([local]: no hive
     * labels) read executable like [stat]: the lane's label-to-bank offset off its mean, and governed by the live closes.
     */
    private fun localExecutable8325(lane: String, setup: String, local: CortexLedger7885.Stat): CortexLedger7885.Stat {
        val rr = try { Cortex7885.setupRealised8187(lane, setup) } catch (_: Throwable) { null }
        val rrN = rr?.getOrNull(0) ?: 0.0; val rrM = rr?.getOrNull(1) ?: Double.NaN
        val exec = try {
            Cortex7885.executableCopy8187(local, Cortex7885.executableOffset8187(lane), realisedLift8559(rrN, rrM), rrM)
        } catch (_: Throwable) { local }
        return try { LaneRealisedGovernor8295.governedCopy8295(exec, rr, laneRealised8295(lane)) } catch (_: Throwable) { exec }
    }

    /**
     * Pure (V5.0.8559): how many realised closes may LIFT a setup's label record (the 8187 blend weighs each close as 30 labels).
     * Below [LOSING_N] closes, none: 8557's CASHGEN OUTSIDE_ENVELOPE_8383 read +223.5 % ±3.0 n30 PROVEN from ~60 labels at
     * about -2.5 % plus 2 paper closes averaging ~+450 % (the edge dataset: the same coins -2..-3 % each), and that read lifted
     * the LIVE envelope refusal. The losing direction stays with LaneRealisedGovernor8295, unchanged.
     */
    fun realisedLift8559(rrN: Double, rrM: Double): Double = if (rrM.isFinite() && rrM > 0.0 && rrN >= LOSING_N) rrN else 0.0

    /**
     * V5.0.8295 — the lane's live realised record [closes, mean %] (account mode) as it bears on ONE setup's record.
     * V5.0.9621 (R185) — owner, 18 Dec: "we still reject the best trades the bot finds"; "no aggregate data thats a hard chat
     * rule". Other setups' live closes in the lane no longer shrink this setup's evidence under its proof or refute its runner
     * tail: 13:46 report, SHITCOIN FRESH_DEEP_POOL_8720 n36 +33.8 % and DISTRIBUTED_HOLDERS_8720 n46 +23.7 % read auth=0.00
     * (labels 1.00) while the lane's other setups lost. The setup's OWN live closes still govern it from the first losing close
     * (LaneRealisedGovernor8295.govern8295's setup branch, unchanged). The lane's record stays on the report line.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun laneRealised8295(lane: String): DoubleArray? = null

    /** V5.0.8295 — a runner lane's tail exemption holds only while the lane's realised closes are not losing. */
    private fun runnerTail8295(lane: String): Boolean =
        (try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }) &&
            !LaneRealisedGovernor8295.tailRefuted8295(try { laneRealised8295(lane) } catch (_: Throwable) { null })

    /**
     * V5.0.8337 (FIX 7b) — the 8114 Stat of ([lane], [setup]) (379ad2fa0 LanePlaybook7907.stat): the local record plus the
     * hive's labels at FULL weight (up to the 1,000 HiveEdge8000.net8000 lends; no 8291 10–60 limit), on an uncapped Stat
     * (cap8187 = +inf: Stat.mean() is sum / n — no 8187 +1000% plausibility cap, no executable offset, no 8295 governor).
     */

    /** Pure (V5.0.8337): [local] plus every hive label in [hive] ([n, sum, sumSq, wins, runners]) on an uncapped Stat. */

    private fun statRaw8187(lane: String, setup: String): CortexLedger7885.Stat? {
        val local = books[lane]?.stats?.get(setup)?.takeIf { it.n == 0.0 ||
            LaneEvidence8077.coherent(it.n, it.sum, it.sumSq, it.wins, it.runners) }
        // V5.0.8000 — the rest of the hive's grades of this setup ride on the local book.
        val hive = try { com.lifecyclebot.engine.truth.HiveEdge8000.net8000(hiveKey8521(lane, setup)) } catch (_: Throwable) { null } ?: return local
        if (!CortexLedger7885.validHiveBin8076(hive)) return local
        val c = CortexLedger7885.labelStat8187()  // V5.0.8187 — the merged record reads through the same cap
        if (local != null) { c.n = local.n; c.sum = local.sum; c.sumSq = local.sumSq; c.runners = local.runners; c.wins = local.wins }
        // V5.0.8291 — the hive's grades ride on the local record at most as [hiveWeight8291] labels (mean, spread, win and runner
        // rates kept). They arrived as up to 1,000 labels (HiveEdge8000.capWeight8014) graded by other installs on other builds'
        // label definitions, so a setup with a handful of local grades read n824 auth=1.00 on foreign data.
        val k = hiveScale8291(local?.n ?: 0.0, hive[0])
        c.n += hive[0] * k; c.sum += hive[1] * k; c.sumSq += hive[2] * k; c.wins += hive[3] * k; c.runners += hive[4] * k
        return c
    }

    // ── V5.0.8291 §HIVE_NEVER_OUTWEIGHS_LOCAL ──
    /** Below this many local grades the hive may lend at most this many labels: under GRAD_MIN_N_7955, so never authority alone. */
    private const val HIVE_FLOOR_8291 = 10.0
    /** The hive never lends more than this many labels to one setup record. */
    private const val HIVE_MAX_8291 = 60.0

    /** Pure (V5.0.8291): how many labels the hive may lend a record holding [localN] local grades: clamp(localN, 10, 60). */
    fun hiveWeight8291(localN: Double): Double = (if (localN.isFinite()) localN else 0.0).coerceIn(HIVE_FLOOR_8291, HIVE_MAX_8291)

    /** Pure (V5.0.8291): the factor that scales [hiveN] network labels down to [hiveWeight8291] (1 when already under it). */
    fun hiveScale8291(localN: Double, hiveN: Double): Double =
        if (!(hiveN > 0.0) || !hiveN.isFinite()) 0.0 else minOf(1.0, hiveWeight8291(localN) / hiveN)

    /** Caller holds the lock. " local=n hive=n" on the screen when the hive lends labels to this record. */
    private fun hiveNote8291(lane: String, setup: String): String {
        val hive = try { com.lifecyclebot.engine.truth.HiveEdge8000.net8000(hiveKey8521(lane, setup)) } catch (_: Throwable) { null } ?: return ""
        if (!CortexLedger7885.validHiveBin8076(hive)) return ""
        val localN = books[lane]?.stats?.get(setup)?.n ?: 0.0
        return " local=${localN.toInt()} hive=${(hive[0] * hiveScale8291(localN, hive[0])).toInt()}/${hive[0].toInt()}"
    }

    /** V5.0.8000 — HiveEdge8000: this instance's setup books ([n, sum, sumSq, wins, runners, 0]). */
    fun hiveSnapshot8000(): Map<String, DoubleArray> = synchronized(this) {
        val out = HashMap<String, DoubleArray>()
        for ((lane, b) in books) for ((setup, s) in b.stats) if (s.n >= 3.0) out[hiveKey8521(lane, setup).removePrefix("PB|")] = doubleArrayOf(s.n, s.sum, s.sumSq, s.wins, s.runners, 0.0)
        out
    }

    /** Old forward labels used premature horizons and synthetic expiry losses. */
    internal fun hiveKey8521(lane: String, setup: String): String = "PB|OBSERVED_8521|$lane|$setup"

    private fun priorOf(lane: String, setup: String): Double =
        if (setup == NO_TRIGGER || setup == OUTSIDE_ENVELOPE_8383) -1.0 else if (setup in UNCLASSIFIED_8087) 0.0 else menuOf7962(lane)?.firstOrNull { it.id == setup }?.prior ?: 0.0

    /** Shrunk expected net % of (lane, setup). Caller holds the lock. */
    private fun expected(lane: String, setup: String): Double {
        val st = stat(lane, setup)
        val n = st?.n ?: 0.0
        return ((st?.readSum8187() ?: 0.0) + SHRINK_K * priorOf(lane, setup)) / (n + SHRINK_K)  // V5.0.8187 — robust sum
    }

    /** Caller holds the lock. Unmeasured setups retain their original cheat-sheet prior. */
    private fun setupEvidence8077(lane: String, id: String): LaneEvidence8077.Setup {
        val st = stat(lane, id)
        return LaneEvidence8077.Setup(id, expected(lane, id), st?.n ?: 0.0, st?.mean() ?: 0.0, st?.variance() ?: 0.0)
    }
    private val bookRevision8077 = AtomicLong(0)
    fun selectionRevision8198(): Long = bookRevision8077.get()

    /**
     * V5.0.8084 §ONE_CACHE. The 8077 cache validated price/mcap/liquidity only, for 15 s, while a separate matchCache
     * held the fired list and could disagree with the chosen tag. Now one entry holds the immutable classification;
     * it is reused while the token-local input key is unchanged (price, bp, chg, history, holders, momentum, exits)
     * and, for the external peeks (tape, flow, opportunity, specialist), for at most [EXTERNAL_TTL_MS_8084]; after that
     * the features are rebuilt and an unchanged fingerprint keeps the classification. A book revision re-ranks the
     * same matches without a feature rebuild. Calls in one decision (same nowMs) see one classification.
     */
    private class Cached8084(val inputKey: Long, val revision: Long, val featuresAt: Long, val pinnedAt: Long, val c: Classification8084) {
        /** V5.0.8283 — the shared feature revision this entry was built / pinned at (report: invalidations after evidence). */
        var featureRev8283: Long = 0L
    }
    private val classifyCache = ConcurrentHashMap<String, Cached8084>()

    /** Read the same pinned native evaluation; never rebuild a strategy frame at label time. */
    internal fun cachedZoneEvidence9059(mint:String,laneRaw:String,signalAt:Long):Pair<String,List<String>>? {
        if(signalAt<=0L)return null
        val lane=canon(laneRaw)
        val hit=classifyCache["$mint|$lane"] ?: return null
        val c=hit.c
        if(hit.pinnedAt!=signalAt || hit.featuresAt<=0L || signalAt-hit.featuresAt !in 0L..EXTERNAL_TTL_MS_8084 ||
            c.atMs>signalAt || c.lane!=lane)return null
        return c.outcome.name to c.matched.toList()
    }
    /** V5.0.8309 — census: classification cache (~600 B an entry) and per-mint input request stamps (~140 B). */
    fun cacheBytes8309(): Long = classifyCache.size * 600L + inputRequestedAt8085.size * 140L
    internal const val EXTERNAL_TTL_MS_8084 = 5_000L

    /** Pure-ish: the token-local setup inputs, hashed (no provider call, no feature build). */
    internal fun inputKey8084(ts: TokenState): Long {
        // V5.0.9727 — one decision looked its frame up 265 times and hashed the 25 inputs each time; a new price is a new key.
        val stamp = (31L * ts.lastPriceUpdate + java.lang.Double.doubleToLongBits(ts.lastPrice)) * 31L +
            java.lang.Double.doubleToLongBits(ts.lastMcap) + (if (ts.position.isOpen) 1L else 0L)
        return com.lifecyclebot.engine.DecisionAnswers9727.of(com.lifecyclebot.engine.DecisionAnswers9727.Metric.INPUT_KEY,
            ts.mint, ts, stamp) { hashInputs9727(ts) } ?: 0L
    }

    private fun hashInputs9727(ts: TokenState): Long {
        var h = 1125899906842597L
        fun l(v: Long) { h = 31 * h + v }
        fun d(v: Double) { h = 31 * h + (if (v.isNaN()) 0x7ff8L else java.lang.Double.doubleToLongBits(v)) }
        l(ts.lastPriceUpdate); d(ts.lastPrice); d(ts.lastMcap); d(ts.lastLiquidityUsd)
        d(ts.lastBuyPressurePct); d(ts.lastSellPressurePct); l(ts.buyPressureObservedAtMs8084)
        d(ts.lastPriceChange5m); d(ts.lastPriceChange1h); l(ts.priceChangeObservedAtMs8084)
        val last = try { ts.history.lastOrNull() } catch (_: Throwable) { null }
        l(ts.history.size.toLong()); l(last?.ts ?: 0L); l((last?.holderCount ?: 0).toLong())
        // A newly closed macro bar changes the current technical evidence even
        // when the latest tick price and the selected setup name stay the same.
        for (frame9727 in 0..3) {   // V5.0.9727 — read on every memo lookup: it builds nothing
            val history = when (frame9727) { 0 -> ts.history5m; 1 -> ts.history15m; 2 -> ts.history1h; else -> ts.history4h }
            val end = synchronized(history) { l(history.size.toLong()); history.lastOrNull() }
            l(end?.ts ?: 0L); d(end?.priceUsd ?: Double.NaN); d(end?.highUsd ?: Double.NaN)
            d(end?.lowUsd ?: Double.NaN); d(end?.periodVolumeUsd8521 ?: Double.NaN)
        }
        d(ts.holderGrowthRate); l(if (ts.holderDataResolved) 1L else 0L); l(ts.lastExitTs); l(if (ts.position.isOpen) 1L else 0L)
        d(try { com.lifecyclebot.engine.MomentumPredictorAI.getMomentum(ts.mint)?.volumeAccelerationScore } catch (_: Throwable) { null } ?: Double.NaN)
        // V5.0.8283 — the shared provider-evidence revision (pair flow, sweep, tape, candles, liquidity): new evidence is a new key.
        l(featureRevision8283(ts.mint))
        // A decision timestamp can span a slow multi-lane pass. Shared wakeups are throttled;
        // a new swap, repaired buyer identity or holder answer must still invalidate its frame now.
        l(com.lifecyclebot.engine.market.BuyerFlow8666.revision9302(ts.mint))
        l(com.lifecyclebot.engine.truth.TradeTape8100.revision9302(ts.mint))
        // V5.0.9698 — the frame also reads WhaleDetector.launchFlow7401 (buy counts, repeat buyers); its prints were missing here,
        // so the 9688 pass memo could answer a decision with the flow from before the newest print.
        l(com.lifecyclebot.engine.WhaleDetector.launchRevision9698(ts.mint))
        val holders9302 = com.lifecyclebot.engine.truth.TokenFacts.holderSnapshot9302(ts.mint)
        l(holders9302?.observedAtMs ?: 0L); d(holders9302?.value ?: Double.NaN)
        return h
    }

    /** V5.0.8283 — [mint]'s shared feature revision (FeatureRevision8283); 0 when none or unreadable. */
    private fun featureRevision8283(mint: String): Long =
        try { com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(mint) } catch (_: Throwable) { 0L }

    /** The setup consumers act on (consumerTag8087): null when the coin could not be classified this tick. */
    fun classify(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? =
        classify8084(ts, laneRaw, nowMs)?.consumerTag8087

    /** V5.0.8085 — set by DataOrchestrator.start(): asynchronous re-fetch of missing setup inputs for one mint. */
    @Volatile var inputRefresher8085: ((mint: String, symbol: String, missing: List<String>) -> Unit)? = null
    private val inputRequestedAt8085 = ConcurrentHashMap<String, Long>()
    private const val INPUT_REFRESH_GAP_MS_8085 = 30_000L

    /** Pure throttle: the same feature waits 30 s, but other missing features must not disappear behind it. */
    fun inputRefreshDue8085(lastMs: Long?, nowMs: Long): Boolean = lastMs == null || nowMs - lastMs >= INPUT_REFRESH_GAP_MS_8085

    /** 8196: one mint can need different bp / tape / shape / price inputs for independent qualified specialists. */
    internal fun dueMissingInputs8196(
        missing: List<String>, lastAt: (String) -> Long?, nowMs: Long,
    ): List<String> = missing.distinctBy { it.substringBefore(':').trim().lowercase() }
        .filter { raw ->
            val feature = raw.substringBefore(':').trim().lowercase()
            feature.isNotBlank() && inputRefreshDue8085(lastAt(feature), nowMs)
        }

    private fun requestInputs8085(mint: String, symbol: String, missing: List<String>, nowMs: Long) {
        val r = inputRefresher8085 ?: run {
            PipelineHealthCollector.labelInc("SETUP_INPUT_REFRESH_NO_RECEIVER_8168")
            return
        }
        if (mint.isBlank() || missing.isEmpty()) return
        // A mint-wide throttle used to ignore the second specialist's different missing
        // inputs for 30 s. Per mint + feature keys preserve the same provider budget
        // without letting a shape request silently swallow a tape / pair / liquidity read.
        val due8196 = synchronized(inputRequestedAt8085) {
            val selected = dueMissingInputs8196(missing, { feature -> inputRequestedAt8085["$mint|$feature"] }, nowMs)
            selected.forEach { raw -> inputRequestedAt8085["$mint|${raw.substringBefore(':').trim().lowercase()}"] = nowMs }
            if (inputRequestedAt8085.size > 4_000)
                inputRequestedAt8085.entries.removeIf { nowMs - it.value > 600_000L }
            selected
        }
        if (due8196.isEmpty()) return
        try { PipelineHealthCollector.labelInc("SETUP_INPUT_REFRESH_REQUESTED_8085") } catch (_: Throwable) {}
        try { r(mint, symbol, due8196) } catch (_: Throwable) {
            PipelineHealthCollector.labelInc("SETUP_INPUT_REFRESH_FAILED_8168")
            // An upstream throw did not start the missing-feature fetch. Retry next
            // cycle instead of caching a failed request as if it had been delivered.
            synchronized(inputRequestedAt8085) {
                due8196.forEach { raw -> inputRequestedAt8085.remove("$mint|${raw.substringBefore(':').trim().lowercase()}", nowMs) }
            }
        }
    }

    /** V5.0.8084 — the structured classification of this candidate version (null only on an internal failure). */
    fun classify8084(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Classification8084? {
        val lane = canon(laneRaw)
        if (!MENU.containsKey(lane)) return Classification8084(lane, Outcome8084.NO_PLAYBOOK, null, emptyList(), emptyList(), emptyList(), 0, nowMs, "no playbook for $lane")
        val ck = "${ts.mint}|$lane"
        val revision = bookRevision8077.get()
        val key = try { inputKey8084(ts) } catch (_: Throwable) { 0L }
        val frev8283 = featureRevision8283(ts.mint)
        val cached = classifyCache[ck]
        noteEvidenceInvalidation8283(cached, key, frev8283, nowMs)
        if (cached != null && key != 0L) {
            if (cached.pinnedAt == nowMs && cached.inputKey == key && cached.revision == revision) return cached.c
            val fresh = cached.inputKey == key && nowMs - cached.featuresAt in 0L..EXTERNAL_TTL_MS_8084
            if (fresh) {
                val c = if (cached.revision == revision) cached.c else rerank8084(cached.c, nowMs)
                classifyCache[ck] = Cached8084(key, revision, cached.featuresAt, nowMs, c).also { it.featureRev8283 = frev8283 }
                if (c.outcome == Outcome8084.DATA_INCOMPLETE) requestInputs8085(ts.mint, ts.symbol, c.missing, nowMs)
                com.lifecyclebot.engine.BotImprovementReport8168.noteSetup(ts.mint, lane, c.outcome.name, c.missing, c.reason, nowMs)
                return c
            }
        }
        val f = try {
            // Bounded LRU passMemo9688 keyed by passKey9689; features() already returns forLane9499().
            features(ts, nowMs)
        } catch (_: Throwable) {
            val c = Classification8084(lane, Outcome8084.CLASSIFIER_ERROR, null, emptyList(), emptyList(), listOf("features"), 0, nowMs, "feature build threw")
            count8084(c); return c
        }
        f.specialistEdge7978 = try { com.lifecyclebot.engine.truth.SpecialistMiner7972.peek7978(ts, lane, nowMs) } catch (_: Throwable) { false }
        val fp = f.fingerprint8084()
        val c = if (cached != null && cached.c.featureVersion == fp)
            (if (cached.revision == revision) cached.c else rerank8084(cached.c, nowMs))
        else {
            if (cached != null) try { PipelineHealthCollector.labelInc("SETUP_CACHE_STALE_INVALIDATED_8084") } catch (_: Throwable) {}
            evaluate8084(lane, f, fp, nowMs).also { count8084(it) }
        }
        // V5.0.8085 — a DATA_INCOMPLETE classification asks the data layer to re-fetch the missing inputs now (async,
        // per-mint throttled), instead of waiting for the next ordinary poll; the next cycle re-classifies on new stamps.
        if (c.outcome == Outcome8084.DATA_INCOMPLETE) requestInputs8085(ts.mint, ts.symbol, c.missing, nowMs)
        noteFunnel8283(lane, ts.mint, c)
        if (classifyCache.size > 4_000) classifyCache.entries.removeIf { nowMs - it.value.featuresAt > 60_000L }
        classifyCache[ck] = Cached8084(key, revision, nowMs, nowMs, c).also { it.featureRev8283 = frev8283 }
        com.lifecyclebot.engine.BotImprovementReport8168.noteSetup(ts.mint, lane, c.outcome.name, c.missing, c.reason, nowMs)
        return c
    }

    /** V5.0.8283 — the unique-candidate feature funnel of this lane (FeatureFunnel8283): evaluated, required / present / repaired. */
    private fun noteFunnel8283(lane: String, mint: String, c: Classification8084) {
        try {
            com.lifecyclebot.engine.truth.FeatureFunnel8283.noteClassified8283(lane, mint, c.missing.any { it.substringBefore(':') in CORE_8084 })
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8283 — a cached classification still inside its 5 s reuse window that new provider evidence (a revision
     * advance) has just invalidated: counted for the report (cacheInvalidatedAfterEvidence). Diagnostic only.
     */
    private fun noteEvidenceInvalidation8283(cached: Cached8084?, key: Long, frev: Long, nowMs: Long) {
        if (cached == null || cached.inputKey == key || cached.featureRev8283 == frev) return
        if (nowMs - cached.featuresAt !in 0L..EXTERNAL_TTL_MS_8084) return
        try { com.lifecyclebot.engine.truth.FeatureRevision8283.noteInvalidation8283() } catch (_: Throwable) {}
    }

    /** The matches of [c] ranked again on the current books (same evidence, new grades). */
    private fun rerank8084(c: Classification8084, nowMs: Long): Classification8084 {
        if (c.matched.isEmpty()) return c
        ensureLoaded()
        val best = synchronized(this) { LaneCheatSheet8323.choose8323(c.lane, c.matched.map { setupEvidence8077(c.lane, it) })?.id }  // V5.0.8323 — favour first, avoid dropped
        val out = if (best == null) Outcome8084.MATCHES_UNRANKABLE else Outcome8084.MATCHED
        return if (best == c.chosen && out == c.outcome) c
        else Classification8084(c.lane, out, best, c.matched, c.missing, c.errors, c.featureVersion, c.atMs, c.reason + " (re-ranked)")
    }

    /** Pure over [f]: match every setup, rank the fired ones, name the outcome and its reason. */
    internal fun evaluate8084(lane: String, f: F, fp: Int, nowMs: Long): Classification8084 {
        val det = matchDetailed8084(lane, f)
            ?: return Classification8084(lane, Outcome8084.NO_PLAYBOOK, null, emptyList(), emptyList(), emptyList(), fp, nowMs, "no playbook")
        val (fired0, errs) = det
        val missing = f.obs8084.filterValues { it != Obs8084.OBSERVED }.map { (k, v) -> "$k:${v.name}" }
        // V5.0.8383 — a coin outside the evidence-backed envelope is its own measured cohort, whatever else is missing
        // (its band is known), so it neither trades as a setup nor spends the data layer's re-fetch budget.
        envelope8383(lane, f)?.let { why ->
            envelopeCounts8383.computeIfAbsent("$lane|$why") { AtomicLong(0) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("SETUP_OUTSIDE_ENVELOPE_8383_$why"); PipelineHealthCollector.labelInc("SETUP_OUTSIDE_ENVELOPE_8383_$lane") } catch (_: Throwable) {}
            return Classification8084(lane, Outcome8084.NO_MATCH, null, emptyList(), missing, errs, fp, nowMs,
                "outside tradable envelope: $why", envelope8383 = why)
        }
        // V5.0.8383 — network-proven losers no longer fire as this lane's strategy.
        // V5.0.8555 — superseded: skipped whenever the native brain owned selection (every lane without a Cortex entry grant —
        // today all of them), so the retired losers kept firing and being chosen. Retirement, the sweep's retirements and the
        // chase guard now apply to every lane in both modes (they only refuse).
        val fired = fired0.filter { id ->
            val why = when {
                retired8383(lane, id) -> "RETIRED_8383"
                retired8555(lane, id) -> "RETIRED_8555"
                // superseded by V5.0.9465 — PEAK remains a timing observation, not evidence that no predicate fired.
                // 8586 erased every setup at >=80% runup and >=0.88 of the high. The retained 11 Dec 4tzyR5mUjL87xe2oUWSfjBWEY9upzdv3gR2w9rthpump
                // decision and the 8fpi6HJDVP8bZ4tb6pCdouz9czqVD7LYuVMRWVa3pump losing control both fire the existing launch/continuation
                // predicates. Preserve those identities for current-token SetupAuthority, CandidateAdmission and FDG; none is an order.
                // The PEAK timing book, per-coin entry-state checks, envelope, lane-scope retirements, safety and economics still decide.
                // Was: timingBand8094(f.runup, f.pxPeak) == "PEAK" -> "PEAK_BAND_CHASE_8586"
                else -> null
            }
            if (why != null && why != "RETIRED_8383") sweepSkips8555.computeIfAbsent("$lane:$why") { AtomicLong(0) }.incrementAndGet()
            why == null
        }
        if (fired.size != fired0.size) {
            retiredSkips8383.computeIfAbsent(lane) { AtomicLong(0) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("SETUP_RETIRED_SKIPPED_8383_$lane") } catch (_: Throwable) {}
        }
        val best = if (fired.isEmpty()) null else { ensureLoaded(); synchronized(this) { LaneCheatSheet8323.choose8323(lane, fired.map { setupEvidence8077(lane, it) })?.id } }  // V5.0.8323
        val coreMissing = CORE_8084.filter { (f.obs8084[it] ?: Obs8084.UNKNOWN) != Obs8084.OBSERVED }
            .map { "$it:${f.obs8084[it]?.name ?: Obs8084.UNKNOWN.name}" }
        return decide8084(lane, fired, errs, best, missing, coreMissing, fp, nowMs)
    }

    /** Pure (V5.0.8084): the outcome of one evaluation. A selected setup must be one that fired. */
    fun decide8084(lane: String, fired: List<String>, errs: List<String>, best: String?, missing: List<String>,
                   coreMissing: List<String>, fp: Int, nowMs: Long): Classification8084 = when {
        fired.isNotEmpty() && best != null && best in fired ->
            Classification8084(lane, Outcome8084.MATCHED, best, fired, missing, errs, fp, nowMs, "fired=${fired.size} chose=$best")
        fired.isNotEmpty() ->
            Classification8084(lane, Outcome8084.MATCHES_UNRANKABLE, null, fired, missing, errs, fp, nowMs,
                "fired=${fired.joinToString(",")} but no valid ranking evidence")
        errs.isNotEmpty() -> Classification8084(lane, Outcome8084.CLASSIFIER_ERROR, null, emptyList(), missing, errs, fp, nowMs,
            "no setup fired; predicates threw: ${errs.take(4).joinToString(",")}")
        coreMissing.isNotEmpty() -> Classification8084(lane, Outcome8084.DATA_INCOMPLETE, null, emptyList(), missing, errs, fp, nowMs,
            "no setup fired; unobserved core inputs: ${coreMissing.joinToString(",")}")
        else -> Classification8084(lane, Outcome8084.NO_MATCH, null, emptyList(), missing, errs, fp, nowMs, "core inputs observed; no registered setup fired")
    }

    /**
     * Pure (V5.0.8318): the counter name of a missing input. The "tape" observation in [F.obs8084] is the 45-minute launch
     * tape (LaunchTape7921, [features] line "val tape"), not the coin's local trade tape (TradeTape8100, counted as tape8100);
     * 5.0.8314 reported SETUP_FEATURE_MISSING_8084_tape 18,569 (mostly PAST_LAUNCH_WINDOW, not a core input) and it hid the
     * real gaps (bp, chg, shape). The missing-input string itself keeps its "tape" key: the admission re-fetch schedulers key
     * on it.
     */
    fun counterFeature8318(feat: String): String = if (feat == "tape") "launchTape" else feat

    // Bounded diagnostics: fixed outcome x lane, fixed feature x lane.
    private val outcomeCounts8084 = ConcurrentHashMap<String, AtomicLong>()
    private val missingCounts8084 = ConcurrentHashMap<String, AtomicLong>()
    private fun count8084(c: Classification8084) {
        try {
            val name = when (c.outcome) {
                Outcome8084.MATCHED -> "SETUP_MATCHED_8084"; Outcome8084.NO_MATCH -> "SETUP_NO_MATCH_8084"
                Outcome8084.DATA_INCOMPLETE -> "SETUP_DATA_INCOMPLETE_8084"; Outcome8084.MATCHES_UNRANKABLE -> "SETUP_MATCHES_UNRANKABLE_8084"
                Outcome8084.CLASSIFIER_ERROR -> "SETUP_CLASSIFIER_ERROR_8084"; Outcome8084.NO_PLAYBOOK -> "SETUP_NO_PLAYBOOK_8084"
            }
            PipelineHealthCollector.labelInc(name); PipelineHealthCollector.labelInc("${name}_${c.lane}")
            outcomeCounts8084.computeIfAbsent("${c.lane}|${c.outcome.name}") { AtomicLong(0) }.incrementAndGet()
            if (c.outcome != Outcome8084.MATCHED) for (m in c.missing) {
                val feat = counterFeature8318(m.substringBefore(':'))
                PipelineHealthCollector.labelInc("SETUP_FEATURE_MISSING_8084_$feat")
                missingCounts8084.computeIfAbsent("${c.lane}|$feat") { AtomicLong(0) }.incrementAndGet()
            }
        } catch (_: Throwable) {}
    }

    /** Pure: is a (lane, setup) record a proven loser? */
    fun provenLosing(st: CortexLedger7885.Stat, runnerLane: Boolean): Boolean {
        if (st.n < LOSING_N) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        if (st.mean() + se >= LOSING_PCT) return false
        if (runnerLane && st.runnerRate() >= TAIL_RATE) return false
        return true
    }

    /**
     * V5.0.7937 — the lane's playbook read for this candidate: the best fired setup's expected net return (learned
     * record shrunk to its prior), or null when only NO_TRIGGER applies or the lane has no playbook. Scoring reflects
     * what the lane trades, not the generic V3 read.
     *
     * V5.0.8535 §C05 — the playbook's edge on its NATIVE scale (the 7937 `playbookScore7937` display accessor is retired:
     * both of its readers compare this record). `scoreOf7937` mapped +5 %, +15 % and +100 % expected
     * net to the same 100 (and anything ≤ −5 % to 0), so the two gates that read it (FinalDecisionGate's floor bypass,
     * LiveEdgeGate's runner-setup test) could not tell economically distinct setups apart. Arbitration reads this
     * record: expected net %, its standard error, the 500 % runner-tail rate and the confluence count; the bounded
     * score is a display of it, never the thing compared.
     */
    data class PlaybookEdge8535(
        val setup: String,
        /** Expected NET % (learned record shrunk to its prior; label cost already charged). */
        val expectedNetPct: Double,
        val n: Double,
        /** Standard error of the record's mean, NaN below two labels. */
        val stderrPct: Double,
        /** Share of the record's labels that reached the runner tail. */
        val runnerRate: Double,
        val extraSetups: Int,
    ) {
        /** Conservative executable net: one standard error under the mean when measured, the shrunk prior when not. */
        val conservativeNetPct: Double get() = if (stderrPct.isFinite()) expectedNetPct - stderrPct else expectedNetPct
        /** The bounded 0..100 display of this edge (`scoreOf7937`); 50 = break-even. */
        val displayScore: Double get() = scoreOf7937(expectedNetPct, extraSetups)
    }

    fun playbookEdge8535(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): PlaybookEdge8535? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8153 — scored as the strategy it trades as
        if (setup == null || setup == NO_TRIGGER) null else {
            val also = classify8084(ts, lane, nowMs)?.matched.orEmpty().count { it != setup }
            synchronized(this) {
                val st = stat(lane, setup)
                val n = st?.n ?: 0.0
                val se = if (st != null && n >= 2.0) kotlin.math.sqrt(st.variance() / n) else Double.NaN
                PlaybookEdge8535(setup, expected(lane, setup), n, se, st?.runnerRate() ?: 0.0, also)
            }
        }
    } catch (_: Throwable) { null }

    /** Expected net % at which the display score has used half its range above break-even. */
    const val DISPLAY_SCALE_PCT_8535 = 8.0

    /**
     * Pure: expected net % and confluence → bounded display score (0..100, 50 = break-even). V5.0.8535 §C05 — a
     * range-preserving shape (50 ± 50·tanh(x / 8)) instead of 10 points per % clipped at ±5 %: +2 / +5 / +15 / +50 %
     * stay distinct and ordered; the native edge ([PlaybookEdge8535]) is what arbitration reads.
     */
    fun scoreOf7937(expectedPct: Double, extraSetups: Int): Double =
        (50.0 + 50.0 * kotlin.math.tanh(expectedPct / DISPLAY_SCALE_PCT_8535) + 3.0 * extraSetups.coerceIn(0, 5)).coerceIn(0.0, 100.0)

    /** Pure: V5.0.7936 — does the lane have a mature NO_TRIGGER record to judge by? */
    fun noTriggerMeasured7936(st: CortexLedger7885.Stat?): Boolean = st != null && st.n >= NONE_PROOF_N

    /** Pure: has a lane's NO_TRIGGER record proven that trading without a setup pays? */
    fun noTriggerProvenPositive(st: CortexLedger7885.Stat?): Boolean {
        if (st == null || st.n < NONE_PROOF_N) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        return st.mean() - se > NONE_PROOF_PCT
    }

    /** LiveEdgeGate7877.liveRefusal (LIVE only): the playbook's binding refusal, or null. */
    fun liveRefusal(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? {
        return try {
            val lane = canon(laneRaw)
            val c8084 = classify8084(ts, lane, nowMs) ?: return null
            // V5.0.8153 — the strategy the coin trades as (a proven-losing default no longer refuses a supported fired one).
            val setup = strategyFor8153(ts, lane, c8084, nowMs) ?: return null  // V5.0.8392 — one strategy read on the canonical path
            // V5.0.8084 — DATA_INCOMPLETE / CLASSIFIER_ERROR are not the NO_TRIGGER cohort: no economic refusal is drawn
            // from them (the proven-only live step still needs the candidate's own positive evidence to carry money).
            if (c8084.outcome != Outcome8084.MATCHED && c8084.outcome != Outcome8084.NO_MATCH) return null
            liveRefusalForSetup(ts, lane, setup)
        } catch (_: Throwable) { null }
    }

    /** The admitted setup is already resolved; a classifier refresh cannot replace its identity here. */
    fun liveRefusalForSetup(ts: TokenState, laneRaw: String, setup: String?): String? {
        if (setup == null) return null
        return try {
            val lane = canon(laneRaw)
            val runner = runnerTail8295(lane)  // V5.0.8295 — a losing lane bank refutes the label runner tail
            var why: String? = synchronized(this) {
                val st = stat(lane, setup)
                when {
                    // V5.0.8383 — outside the envelope the network's bins measured 0-9% positive: live refuses until this
                    // lane's own OUTSIDE_ENVELOPE record (n >= 30) is no longer losing. Paper keeps grading it.
                    setup == OUTSIDE_ENVELOPE_8383 && (st == null || st.n < LOSING_N || st.mean() < 0.0) ->
                        "PLAYBOOK_OUTSIDE_ENVELOPE_8383_$lane"
                    // V5.0.7930 — a NO_TRIGGER record proven to lose is evidence, not a prior.
                    setup == NO_TRIGGER && st != null && provenLosing(st, runner) -> "PLAYBOOK_NO_TRIGGER_PROVEN_LOSING_7907_$lane"
                    // V5.0.7936 — an unmeasured NO_TRIGGER explores (it has to trade to
                    // learn); once its own record is mature it must have proven it pays.
                    // V5.0.7939 — a runner lane (MOONSHOT hunts 500%+) buys runner setups only:
                    // 5.0.7937 MOONSHOT bought NO_TRIGGER 442 of 514 times, 4h labels n29 -24%.
                    // V5.0.7975 — trade-one: a runner lane's unmeasured NO_TRIGGER explores like every
                    // lane (labels arrive within minutes); refused once 40 labels measure it short of proof.
                    // V5.0.8083 — NO_TRIGGER means "no recognised setup", not negative expectancy: a measured NO_TRIGGER record
                    // that is merely short of proof no longer refuses here (only PROVEN losing above does). The candidate still
                    // needs its own validated positive evidence at LiveEdgeGate7877's proven-only step to carry live money.
                    setup != NO_TRIGGER && st != null && provenLosing(st, runner) -> "PLAYBOOK_SETUP_PROVEN_LOSING_7907_${lane}_$setup"
                    // V5.0.7948 — the best setup that fired has a measured record whose shrunk
                    // expectancy is below zero (5.0.7947 SHITCOIN LAUNCH_CONTINUATION n6 -11.0%).
                    setup != NO_TRIGGER && st != null && expectedNegative7948(st, expected(lane, setup), runner) ->
                        "PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948_${lane}_$setup"
                    else -> null
                }
            }
            // V5.0.8408 — a record filled on the 5-minute clock cannot refuse an hour-graded lane until its hour book exists
            // (the envelope refusal is a cheat-sheet band, not a label record; it keeps binding).
            // superseded by V5.0.8418 — the refusal keeps binding until the hour book exists (LaneGradeHorizon8406.refusalKept8418).
            if (why != null && why != "PLAYBOOK_OUTSIDE_ENVELOPE_8383_$lane" && !LaneGradeHorizon8406.refusalKept8418(lane, "PLAYBOOK_7907")) why = null
            if (why != null) {
                refusals.computeIfAbsent(why.removeSuffix("_$lane").take(60)) { AtomicLong(0) }.incrementAndGet()
                try {
                    PipelineHealthCollector.labelInc("PLAYBOOK_7907_REFUSED_$lane")
                    if (com.lifecyclebot.engine.ForensicEmitRateLimiter6356.shouldEmit("PLAYBOOK_7907", "$lane|$setup")) {
                        ForensicLogger.lifecycle("PLAYBOOK_7907_REFUSED", "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$lane setup=$setup why=$why menu=${menuIds(lane)}")
                    }
                } catch (_: Throwable) {}
            }
            why
        } catch (_: Throwable) { null }
    }

    // ── V5.0.7948 — prefer what the labels proved, refuse what they measured losing ──
    //
    // 5.0.7947 records: MOONSHOT LAUNCH_LADDER_PROVEN n3 +61.2%, SHITCOIN
    // LAUNCH_LADDER_PROVEN n4 +41.4%, PRE_IGNITION_BASE n6 +24.1%, while
    // LAUNCH_CONTINUATION n6 -11.0% still traded live: "proven losing" needs 30
    // labels, so a setup measured negative kept its live slot until then. The
    // classifier already tags the best-expected setup that fired; a candidate is
    // now refused live when even that one is expected (record shrunk to its prior
    // by n/(n+20)) to lose on [MEASURED_MIN_N_7948]+ labels. Runner-lane setups
    // with a 10% runner tail keep their shots. LiveEdgeGate7877 lets measured
    // evidence (a proven cell or cohort on more labels) outweigh it.
    private const val MEASURED_MIN_N_7948 = 5.0

    /** Pure: is a (lane, setup) record measured, with a shrunk expectancy below zero? */
    fun expectedNegative7948(st: CortexLedger7885.Stat, expectedPct: Double, runnerLane: Boolean): Boolean {
        if (st.n < MEASURED_MIN_N_7948 || !expectedPct.isFinite()) return false
        if (runnerLane && st.runnerRate() >= TAIL_RATE) return false
        return expectedPct < 0.0
    }

    private const val TIMING_KEY_8094 = "_timing8094"
    const val TIMING_UNKNOWN_8094 = "UNK"

    /**
     * Pure (V5.0.8094): WHEN in its move a coin is being taken — PEAK (80%+ off its low and within 12% of the high: the
     * 8065 chase), EXTENDED (30%+ off its low, within 8% of the high), PULLBACK (25%+ below the high), else MID.
     */
    fun timingBand8094(runupPct: Double, currentVsPeak: Double): String = when {
        !runupPct.isFinite() || !currentVsPeak.isFinite() || currentVsPeak <= 0.0 -> TIMING_UNKNOWN_8094
        runupPct >= 80.0 && currentVsPeak >= 0.88 -> "PEAK"
        runupPct >= 30.0 && currentVsPeak >= 0.92 -> "EXTENDED"
        currentVsPeak < 0.75 -> "PULLBACK"
        else -> "MID"
    }

    fun timingBandOf8094(ts: TokenState): String = try {
        val snap = com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts)
        timingBand8094(snap.runupFromLocalLowPct, snap.currentVsPeak)
    } catch (_: Throwable) { TIMING_UNKNOWN_8094 }

    /**
     * V5.0.8094 — "setup@band" when this coin's picked setup, taken at its CURRENT timing band, has a losing record in that
     * band (12+ labels, mean + SE < 0). The coin is not refused as a coin: it waits for a band its setup pays in.
     */
    fun timingNegative8094(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)
        val band = timingBandOf8094(ts)
        if (setup == null || band == TIMING_UNKNOWN_8094) null else synchronized(this) {
            val st = timingBooks8094[lane]?.get("$setup|$band")
            if (st != null && setupRecordNegative8094(st.n, st.mean(), st.variance())) "$setup@$band" else null  // V5.0.8325 — no tail credit on a live loss door
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8094 — the strategy this coin trades as in [laneRaw]: the best proven fired setup, else the classified one.
     * V5.0.8153 — first the strategy CandidateAdmission8136 decided for this coin (StrategyIdentity8153, while fresh and
     * still fired), else the best SUPPORTED / VALID fired setup on its own record and timing band (StrategyRank8153).
     */
    fun selectedSetup8094(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? =
        (try { admittedSetup8153(ts, laneRaw, nowMs) } catch (_: Throwable) { null })  // V5.0.8153 — the admission's one identity
            ?: (try { rankedSetup8153(ts, laneRaw, nowMs) } catch (_: Throwable) { null })  // V5.0.8153 — best evidenced fired setup
            ?: classify8084(ts, laneRaw, nowMs)?.takeIf { it.noMatchCohort }?.consumerTag8087

    /**
     * V5.0.8144 §COMPETING_STRATEGIES — when the classifier's default setup for this coin is losing on its own record and
     * another setup the coin fired clears the cold-start bar on ITS own record, that one (CortexStrategySelect8144).
     */
    fun validAlternative8144(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? {
        val lane = canon(laneRaw)
        val default = classify(ts, lane, nowMs) ?: return null
        val fired = matchedSetups8083(ts, lane, nowMs)
        if (fired.none { it != default }) return null
        val records = synchronized(this) {
            (fired + default).distinct().mapNotNull { id -> stat(lane, id)?.let { CortexStrategySelect8144.Record8144(id, it.n, it.mean(), it.variance()) } }
        }
        val alt = CortexStrategySelect8144.alternative8144(default, records) ?: return null
        try { PipelineHealthCollector.labelInc("SETUP_NEGATIVE_DEFAULT_YIELDS_8144_$lane") } catch (_: Throwable) {}
        return alt
    }

    // ── V5.0.8153 §BEST_EXECUTABLE_STRATEGY_PER_TOKEN (StrategyRank8153) ──

    /**
     * V5.0.8153 — every setup [ts] fired in [laneRaw] with its OWN record in this lane and its record at the coin's CURRENT
     * timing band (labels net of cost). Fired setups with no record are left out (missing evidence is never edge).
     */
    fun strategyOptions8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): List<com.lifecyclebot.engine.truth.StrategyRank8153.Option8153> = try {
        val lane = canon(laneRaw)
        val fired = matchedSetups8083(ts, lane, nowMs)
        // One build per candidate version and book revision for a second (selectedSetup8094 is read by many gates).
        val ck = "${ts.mint}|$lane"
        val key = try { inputKey8084(ts) } catch (_: Throwable) { 0L }
        val rev = bookRevision8077.get()
        val hit = options8153[ck]?.takeIf { it.key == key && it.rev == rev && it.fired == fired && nowMs - it.atMs in 0L..OPTIONS_TTL_MS_8153 }
        if (hit != null) hit.opts else if (fired.isEmpty()) emptyList() else {
            // The band is read only when a fired setup has a timing record to look it up in.
            val band = timingBandOf8094(ts)
            // V5.0.9026 — the coin's stage is one read for every fired setup (it was rebuilt, with its chart scan, per setup)
            val stage9026 by lazy(LazyThreadSafetyMode.NONE) {
                try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts).stage.name } catch (_: Throwable) { "" }
            }
            val opts = synchronized(this) {
                fired.mapNotNull { id ->
                    val st = stat(lane, id)?.takeIf { it.n >= 1.0 }
                    val tm = if (st == null || band == TIMING_UNKNOWN_8094) null else timingBooks8094[lane]?.get("$id|$band")?.takeIf { it.n >= 1.0 }
                    // 8851: same fired setup at the SAME decision stage, from independently graded 1/5/15m marks.
                    // Combined with 8528 sub-minute timing, bounded to ranking only (no profit proof or veto).
                    val early = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.timingAdjustment8528(lane, id, band, stage9026)
                    if (st == null && early == 0.0) null else com.lifecyclebot.engine.truth.StrategyRank8153.Option8153(
                        id = id, n = st?.n?.toInt() ?: 0, meanPct = st?.mean() ?: Double.NaN,
                        sePct = if (st != null && st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY,
                        runnerRate = st?.runnerRate() ?: Double.NaN, netOfCost = true,
                        entryTimingAdjustment8528 = early,
                        timingN = tm?.n?.toInt() ?: 0, timingMeanPct = tm?.mean() ?: Double.NaN,
                        timingSePct = if (tm != null && tm.n > 1.0) kotlin.math.sqrt(tm.variance() / tm.n) else Double.NaN,
                    )
                }
            }
            if (options8153.size > 4_000) options8153.entries.removeIf { nowMs - it.value.atMs > OPTIONS_TTL_MS_8153 }
            options8153[ck] = Options8153(nowMs, key, rev, fired, opts)
            opts
        }
    } catch (_: Throwable) { emptyList() }

    private class Options8153(val atMs: Long, val key: Long, val rev: Long, val fired: List<String>, val opts: List<com.lifecyclebot.engine.truth.StrategyRank8153.Option8153>)
    private val options8153 = ConcurrentHashMap<String, Options8153>()
    private const val OPTIONS_TTL_MS_8153 = 1_000L

    /** Resolve on this exact frame, independent of the cached classification and its historical ranking. */
    internal fun liveMemePick9881(ts: TokenState, lane: String, nowMs: Long, frame: F?) =
        com.lifecyclebot.engine.MemeEntrySetups.select(lane, frame) {
            com.lifecyclebot.engine.MemeEntrySetups.signedRun(ts, nowMs)
        }

    /** A shared record may rank simulated alternatives. It cannot choose a live meme strategy. */
    fun strategyPick8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(),
                         frame: F? = runCatching { features(ts, nowMs) }.getOrNull()): com.lifecyclebot.engine.truth.StrategyRank8153.Pick8153? = try {
        val lane = canon(laneRaw)
        if (liveMeme9881(ts, lane)) liveMemePick9881(ts, lane, nowMs, frame)
        else simulatedPick9881(ts, lane, nowMs, frame)
    } catch (_: Throwable) { null }

    private fun liveMeme9881(ts: TokenState, lane: String): Boolean =
        !(com.lifecyclebot.engine.truth.FdgGate8365.paperContext8393() ?: com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) &&
            com.lifecyclebot.engine.MemeEntrySetups.applies(ts.mint, lane)

    private fun simulatedPick9881(ts: TokenState, lane: String, nowMs: Long, frame: F?): com.lifecyclebot.engine.truth.StrategyRank8153.Pick8153? = try {
        val fired = matchedSetups8083(ts, lane, nowMs)
        val triggered = fired.filter { SetupAuthority8535.executable8535(it, frame) }
        val default8323 = synchronized(this) {
            LaneCheatSheet8323.choose8323(lane, triggered.map { setupEvidence8077(lane, it) })?.id
        }
        val opts8323 = strategyOptions8153(ts, lane, nowMs).filter { SetupAuthority8535.executable8535(it.id, frame) }
        // V5.0.8323 — the lane's cheat sheet: a favoured fired setup first, an avoided one only on its re-probe slot.
        LaneCheatSheet8323.refresh8323(nowMs)
        val memo8323 = HashMap<String, LaneCheatSheet8323.Verdict8323>()
        LaneCheatSheet8323.pickWith8323(com.lifecyclebot.engine.truth.StrategyRank8153.select8153(default8323, opts8323, Double.NaN),
            default8323, opts8323) { id -> memo8323.getOrPut(id) { LaneCheatSheet8323.rankingVerdict8323(lane, id, ts.mint, nowMs) } }
    } catch (_: Throwable) { null }

    /*
     * V5.0.9026 §THE_SAME_QUESTION_IS_ANSWERED_ONCE — owner, 26 Nov: "runners being missed left and right". 9025 measured
     * what the misses cost: a launch bought 10 s old +16 %, 60 s old +3.6 %, 180 s old -7.3 %; the one armed fire that
     * bought landed 88 s after its trigger. The 03:49 capture (5.0.9023, 16.5 min) says where the bot's seconds go:
     * GC count=1593 timeMs=757,627 blockingMs=372,333 — collection ran for 12.6 of the 16.5 minutes and threads stood
     * blocked on it for 6.2 — while the lowest heap in the session was 96 MB: the heap is not full of what the bot keeps,
     * it is full of what it throws away (145,846 MB allocated, 8.8 GB a minute). The owner's 30 s CPU sample: the entry
     * thread 26.1 s (87 % of one core), the collector 18.5 s, and inside the entry work
     *   LanePlaybook7907.selectedSetup8094     7.5 s  — the ranked pick rebuilt (features, cheat sheet, ranking) for every
     *                                                    gate that asks which setup a coin trades as; 8153 kept the option
     *                                                    list for a second and left the pick over it unkept;
     *   TokenMetricStageRouter.snapshot        2.8 s  — 2.0 s of it the dead-tape scan, once per FIRED SETUP inside the
     *                                                    option build;
     *   SemanticPatternGraph.entryDnaBias      2.8 s  — a regex compiled and every stored setup re-split per node per call;
     *   EntryEconomics8329.laneCloses8329      1.4 s  — every finalized close filtered, sorted and de-duplicated per candidate.
     * Each is the same answer computed again inside one second on unchanged inputs. The pick is now kept exactly as the
     * options are: per (coin, lane), for [PICK_TTL_MS_9026], while the coin's input key (inputKey8084: price, flow, bars,
     * holders, the shared evidence revision) and the book revision are unchanged. Nothing is decided differently: a hit
     * returns the pick the same inputs produced under a second ago.
     */
    private class Picked9026(val atMs: Long, val key: Long, val rev: Long, val pick: com.lifecyclebot.engine.truth.StrategyRank8153.Pick8153?)
    private val picks9026 = ConcurrentHashMap<String, Picked9026>()
    private val pickHits9026 = AtomicLong(0); private val pickBuilds9026 = AtomicLong(0)
    internal const val PICK_TTL_MS_9026 = 1_000L

    /** Pure: a pick built at [atMs] on inputs [key] / book [rev] is still the answer at [nowMs] for inputs [nowKey] / book [nowRev]. */
    internal fun pickFresh9026(atMs: Long, key: Long, rev: Long, nowMs: Long, nowKey: Long, nowRev: Long): Boolean =
        key == nowKey && rev == nowRev && nowMs - atMs in 0L..PICK_TTL_MS_9026

    private fun rankedPick9026(ts: TokenState, laneRaw: String, nowMs: Long): com.lifecyclebot.engine.truth.StrategyRank8153.Pick8153? {
        val lane = canon(laneRaw)
        // A paper pick must not cross a mode switch. A signed witness can expire with no new price.
        if (liveMeme9881(ts, lane)) return strategyPick8153(ts, lane, nowMs)
        val key = try { inputKey8084(ts) } catch (_: Throwable) { return strategyPick8153(ts, lane, nowMs) }
        val rev = bookRevision8077.get()
        val ck = "${ts.mint}|$lane"
        val hit = picks9026[ck]
        if (hit != null && pickFresh9026(hit.atMs, hit.key, hit.rev, nowMs, key, rev)) { pickHits9026.incrementAndGet(); return hit.pick }
        val p = strategyPick8153(ts, lane, nowMs)
        pickBuilds9026.incrementAndGet()
        if (picks9026.size > 4_000) picks9026.entries.removeIf { nowMs - it.value.atMs > PICK_TTL_MS_9026 }
        picks9026[ck] = Picked9026(nowMs, key, rev, p)
        return p
    }

    /** Brief: how often the ranked pick was answered from the second's memo. */
    fun pickMemoLine9026(): String = "pickMemo9026[hits=${pickHits9026.get()} builds=${pickBuilds9026.get()} kept=${picks9026.size}]"

    /** V5.0.8153 — the best SUPPORTED / VALID fired setup on its own record and timing band, else null (the default decides). */
    fun rankedSetup8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? {
        val p = rankedPick9026(ts, laneRaw, nowMs) ?: return null   // V5.0.9026 — kept for a second on unchanged inputs
        if (p.overDefault) try { PipelineHealthCollector.labelInc("SETUP_RANKED_OVER_DEFAULT_8153_${canon(laneRaw)}") } catch (_: Throwable) {}
        return p.id
    }

    /** V5.0.8153 — the strategy CandidateAdmission8136 decided for this coin in this lane, while fresh and still fired. */
    fun admittedSetup8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? {
        val lane = canon(laneRaw)
        val mode = if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE"
        val version = com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(ts.mint)
        return com.lifecyclebot.engine.truth.StrategyIdentity8153.heldFor8153(ts.mint, lane, nowMs,
            matchedSetups8083(ts, lane, nowMs), mode, version, selectionRevision8198())
    }

    /** V5.0.8153 — the tier of the strategy this coin trades as (null: not classified / no record). */
    fun selectedTier8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): com.lifecyclebot.engine.truth.StrategyRank8153.Tier8153? = try {
        val lane = canon(laneRaw)
        val sel = selectedSetup8094(ts, lane, nowMs)
        if (sel == null) null else strategyOptions8153(ts, lane, nowMs).firstOrNull { it.id == sel }
            ?.let { com.lifecyclebot.engine.truth.StrategyRank8153.tier8153(it, Double.NaN) }
    } catch (_: Throwable) { null }

    /** V5.0.8153 — [n, mean %, SE %] of [setup] (default: the strategy this coin trades as) in this lane, or null. */
    fun selectedRecord8153(ts: TokenState, laneRaw: String, setup: String?, nowMs: Long = System.currentTimeMillis()): DoubleArray? = try {
        val lane = canon(laneRaw)
        val sel = setup ?: selectedSetup8094(ts, lane, nowMs)
        if (sel == null || sel == NO_TRIGGER) null else synchronized(this) {
            stat(lane, sel)?.takeIf { it.n >= 1.0 }?.let { st ->
                doubleArrayOf(st.n, st.mean(), if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY)
            }
        }
    } catch (_: Throwable) { null }

    /** V5.0.8153 — the strategy this coin trades as is losing on its own record (12+, mean + SE < 0). */
    fun selectedLosing8153(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val r = selectedRecord8153(ts, laneRaw, null, nowMs) ?: return false
        return r[0] >= NEGATIVE_N_8094 && r[1].isFinite() && r[2].isFinite() && r[1] + r[2] < 0.0
    }

    /**
     * V5.0.8153 — a deferred candidate's missing evidence (sparse candle history, unread liquidity, an unobserved 1h change)
     * re-fetched through the same per-mint throttled path as missing setup inputs (requestInputs8085 -> DataOrchestrator:
     * candle seed, forced poll, tape subscriptions). The deferral itself stays bounded by CandidateAdmission8136's window.
     */
    fun requestEvidence8153(ts: TokenState, missing: List<String>, nowMs: Long = System.currentTimeMillis()) {
        if (missing.isNotEmpty()) requestInputs8085(ts.mint, ts.symbol, missing, nowMs)
    }

    /** V5.0.8153 — the playbook's setup for a classification: the strategy the coin trades as when it fired, else the tag. */
    private fun strategyFor8153(ts: TokenState, lane: String, c: Classification8084, nowMs: Long): String? {
        val tag = c.tag ?: return null
        val sel = try { selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
        return if (sel != null && sel != tag && sel in c.matched) sel else tag
    }

    /**
     * Pure (V5.0.8153): the decision tag with [primary] (the strategy the coin trades as) first, so the label, the entry
     * snapshot and the realised close file under the same setup. The same fired set is graded either way.
     */
    internal fun primaryTag8153(c: Classification8084, primary: String?): String? {
        val base = decisionTag8091(c) ?: return null
        val tag = c.tag ?: return base
        if (primary == null || primary == tag || primary !in c.matched) return base
        val rest = (listOf(tag) + c.matched).filter { it != primary && it != NO_TRIGGER }.distinct()
        return (if (rest.isEmpty()) primary else primary + ";" + rest.joinToString(",")) + "#O=${c.outcome.name}#V=${c.featureVersion}"
    }

    /** V5.0.8094 — [mean, variance, n] of this coin's picked setup at its CURRENT timing band, or null when unrecorded. */
    fun timingStat8094(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): DoubleArray? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)
        val band = timingBandOf8094(ts)
        if (setup == null || band == TIMING_UNKNOWN_8094) null else synchronized(this) {
            timingBooks8094[lane]?.get("$setup|$band")?.let { doubleArrayOf(it.mean(), it.variance(), it.n) }
        }
    } catch (_: Throwable) { null }

    /** Pure (V5.0.8094): a setup record that is losing on its own evidence — 12+ graded labels and mean + SE below zero. */
    fun setupRecordNegative8094(n: Double, mean: Double, variance: Double): Boolean {
        if (n < NEGATIVE_N_8094 || !mean.isFinite()) return false
        val se = if (variance.isFinite() && variance >= 0.0) kotlin.math.sqrt(variance / n) else return false
        return mean + se < 0.0
    }

    /**
     * V5.0.8094 entry repair — the setup this coin is classified as in this lane, when that setup's own record in this lane
     * is losing (setupRecordNegative8094, no runner-tail exemption). 8094 live: SHITCOIN LAUNCH_CONTINUATION n25 -23.6%
     * kept trading because the proven-losing rule needs n30 and exempts runner lanes. Null otherwise.
     */
    fun pickedSetupNegative8094(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? = try {
        val lane = canon(laneRaw)
        val setup = classify(ts, lane, nowMs)
        // V5.0.8144 — a negative default does not refuse the coin when another fired setup is valid on its own record.
        val alt8144 = if (setup == null) null else (try { validAlternative8144(ts, lane, nowMs) } catch (_: Throwable) { null })  // V5.0.8326 — none at 8114
            ?: (try { selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null })?.takeIf { it != setup && it != NO_TRIGGER }  // V5.0.8153
        if (setup == null || alt8144 != null) null else synchronized(this) {
            val st = stat(lane, setup)
            if (st != null && setupRecordNegative8094(st.n, st.mean(), st.variance())) setup else null  // V5.0.8325 — no tail credit on a live loss door
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8324 §TAIL_AWARE_LOSS — on a runner lane, the points a record of [st] may be missing because its sample has not yet
     * met the runners the lane pays on (CortexTailEv8324.missedRunnerPts8324 on the Cortex tail pond); 0 elsewhere. The live
     * refusals PICKED_SETUP_RECORD_NEGATIVE_8094 / TIMING_RECORD_NEGATIVE_8094 read "12 labels, mean + SE < 0", which on a
     * 5%-runner pond is true of a runnerless sample 54% of the time.
     */
    // V5.0.8325 — no longer read by the live PICKED_SETUP / TIMING doors: a record losing on its own labels refuses live again.
    fun tailCredit8324(lane: String, st: CortexLedger7885.Stat): Double {
        if (!(try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false })) return 0.0
        val pond = try { Cortex7885.tailPond8324(lane) } catch (_: Throwable) { null } ?: return 0.0
        return CortexTailEv8324.missedRunnerPts8324(st.n, st.runnerRate(), pond.pBook, pond.premium)
    }

    /**
     * V5.0.8290 — caller holds the lock. The executable record [st] of ([lane], [setup]) proves live money: the stored record
     * is not OUTLIER_SUSPECT and mean - SE clears the lane's realised shortfall [extra] (LiveAdmissionProof8290). Counted.
     */
    private fun setupSurvives8290(lane: String, setup: String, st: CortexLedger7885.Stat, extra: Double): Boolean {
        val suspect = statRaw8187(lane, setup)?.suspect8187() == true
        val se = if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY
        val ok = com.lifecyclebot.engine.truth.LiveAdmissionProof8290.survives8290(st.n, st.mean(), se, suspect, extra, LOSING_N.toDouble())
        if (!ok) try { com.lifecyclebot.engine.truth.LiveAdmissionProof8290.noteRefused8290(suspect, lane) } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.8290 — LiveEdgeGate7877 (setup authority 7955): the selected setup's executable record clears [minN] labels and
     * mean - SE past the lane's realised shortfall, on a record that is not outlier-suspect. False when unrecorded.
     */
    fun selectedSetupSurvives8290(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(), minN: Double = 15.0): Boolean = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)
        val extra = com.lifecyclebot.engine.truth.LiveAdmissionProof8290.laneExtra8290(lane, nowMs)
        if (setup == null || setup == NO_TRIGGER) false else synchronized(this) {
            val st = stat(lane, setup)
            st != null && com.lifecyclebot.engine.truth.LiveAdmissionProof8290.survives8290(st.n, st.mean(),
                if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY,
                statRaw8187(lane, setup)?.suspect8187() == true, extra, minN)
        }
    } catch (_: Throwable) { false }

    /** Pure: a (lane, setup) record proven to pay: 30+ labels and mean minus one standard error above zero. */
    fun setupProvenPositive7948(st: CortexLedger7885.Stat?): Boolean {
        if (st == null || st.n < LOSING_N) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        return st.mean() - se > 0.0
    }

    /**
     * V5.0.8056 — owner: "I want to get back to banking 500% runs". The setup this coin is showing in this lane, when
     * the lane's own record of that setup is proven to pay (30+ graded labels, mean - SE > 0 net of cost: 5.0.8051
     * SHITCOIN ACCELERATING_TAPE n61 +23.1%, MOONSHOT LAUNCH_LADDER_PROVEN n48 +13.8%), with whether it is a runner
     * setup (10%+ of its labels ran, or it averages +10%+). Null otherwise.
     */
    fun provenSetup8056(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Pair<String, Boolean>? = try {
        val lane = canon(laneRaw)
        // V5.0.8083 §MULTI_STRATEGY — every setup this coin fired in this lane is evaluated, and the best PROVEN one is
        // selected for this token (lower bound mean - SE), not only the tag classify() chose. Different tokens in one lane
        // can run different setups at once; losing setups keep their own books.
        // V5.0.8094 — multi-strategy is kept: the best PROVEN fired setup is selected, and the trade then carries that
        // setup's tactic, style and exit (TacticSwitcher.tacticForToken8050 / AgenticStyleRouter), so it is traded as the
        // strategy whose record admitted it.
        val candidates = matchedSetups8083(ts, lane, nowMs)
        // V5.0.8290 — LIVE: proven means proven past the lane's realised shortfall, on a record that is not outlier-suspect.
        val extra8290 = try { com.lifecyclebot.engine.truth.LiveAdmissionProof8290.laneExtra8290(lane, nowMs) } catch (_: Throwable) { 0.0 }
        if (candidates.isEmpty()) null else synchronized(this) {
            candidates.mapNotNull { setup ->
                val st = stat(lane, setup)
                if (st == null || !setupProvenPositive7948(st) || !setupSurvives8290(lane, setup, st, extra8290)) null
                else Triple(setup, st.runnerRate() >= TAIL_RATE || st.mean() >= RUNNER_SETUP_MEAN_8056, st.mean() - kotlin.math.sqrt(st.variance() / st.n))
            }.maxByOrNull { it.third }?.let { best ->
                if (best.first != classify(ts, lane, nowMs)) try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PLAYBOOK_ALT_SETUP_SELECTED_8083_$lane")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SETUP_ALTERNATIVE_SELECTED_8084_$lane")
                } catch (_: Throwable) {}
                best.first to best.second
            }
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8083 — the setups [ts] fired in [laneRaw] (the classified one first), excluding NO_TRIGGER. Empty when the lane
     * has no playbook or nothing fired.
     */
    fun matchedSetups8083(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): List<String> {
        // V5.0.8084 — read from the one immutable classification (chosen first, then every alternative that fired);
        // an unrankable match keeps its fired setups.
        val c = classify8084(ts, laneRaw, nowMs) ?: return emptyList()
        return (listOfNotNull(c.chosen) + c.matched).filter { it != NO_TRIGGER }.distinct()
    }

    private const val RUNNER_SETUP_MEAN_8056 = 10.0

    /**
     * V5.0.8080 §BOUNDED_COLD_START. A fresh install has no setup with 30 graded labels, so [provenSetup8056] refuses
     * every live entry until hours of labels accrue (8078 clean user: LIVE_PROVEN_SETUP_ONLY_8059=4182, zero buys).
     * This is the same exact-strategy test on fewer labels with a stricter margin: the coin's classified setup, graded
     * on its frozen lane target, with [COLD_MIN_N_8080]+ labels and mean - 1.5 SE above zero net of
     * cost. Missing evidence is never edge: no record, or a record that does not clear the margin, returns null.
     * The caller (LiveEdgeGate7877) bounds how many live entries this may admit.
     */
    fun coldStartSetup8080(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? = try {
        val lane = canon(laneRaw)
        // V5.0.8083 — every fired setup is tried on its own record, not only the classified tag.
        // V5.0.8094 — multi-strategy: each fired setup on its OWN record; a setup whose own record is losing is never the
        // admitting one (setupRecordNegative8094), and the trade then carries the admitting setup's tactic and exit.
        val candidates = matchedSetups8083(ts, lane, nowMs)
        val extra8290 = try { com.lifecyclebot.engine.truth.LiveAdmissionProof8290.laneExtra8290(lane, nowMs) } catch (_: Throwable) { 0.0 }
        if (candidates.isEmpty()) null else synchronized(this) {
            candidates.firstOrNull { setup -> stat(lane, setup)?.let {
                // V5.0.8290 — the same margin past the realised shortfall, never on an outlier-suspect record.
                coldStartPositive8080(it.n, it.mean() - extra8290, it.variance()) && !setupRecordNegative8094(it.n, it.mean(), it.variance()) &&
                    statRaw8187(lane, setup)?.suspect8187() != true
            } == true }
        }
    } catch (_: Throwable) { null }

    /** Pure (V5.0.8080): [n] labels, mean and variance (%, %²) clear the cold-start margin. */
    fun coldStartPositive8080(n: Double, mean: Double, variance: Double): Boolean {
        if (!n.isFinite() || n < COLD_MIN_N_8080 || !mean.isFinite() || !variance.isFinite() || variance < 0.0) return false
        return mean - COLD_SE_MULT_8080 * kotlin.math.sqrt(variance / n) > 0.0
    }

    /** Pure (V5.0.8714): the mirror of [coldStartPositive8080] — the same label count and margin, below zero. */
    fun coldLosing8714(n: Double, mean: Double, variance: Double): Boolean {
        if (!n.isFinite() || n < COLD_MIN_N_8080 || !mean.isFinite() || !variance.isFinite() || variance < 0.0) return false
        return mean + COLD_SE_MULT_8080 * kotlin.math.sqrt(variance / n) < 0.0
    }

    /**
     * V5.0.8714 — the strategy this coin trades as in [laneRaw] (a fired setup, or its no-setup cohort: NO_TRIGGER /
     * outside the envelope) when that strategy's own record in the lane is losing by [coldLosing8714]; else null. An
     * unclassified read (inputs missing, classifier error) is not a strategy and never answers.
     */
    fun losingSetup8714(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)
        if (setup == null || setup in UNCLASSIFIED_8087) null else synchronized(this) {
            stat(lane, setup)?.takeIf { coldLosing8714(it.n, it.mean(), it.variance()) }?.let { setup }
        }
    } catch (_: Throwable) { null }

    internal const val COLD_MIN_N_8080 = 12.0
    internal const val COLD_SE_MULT_8080 = 1.5

    /**
     * V5.0.8079 — the coin's classified setup is PROVEN LOSING in this lane (same record and test as [liveRefusal]),
     * returned with liveRefusal's exact reason so the setup-scoped veto audit grades the same key. LiveEdgeGate checks
     * it before the chart-reader BUY and specialist doors, which used to admit ahead of the playbook priors.
     */
    fun provenLosingSetupRefusal8079(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? = try {
        provenLosingNamedSetupRefusal(laneRaw, selectedSetup8094(ts, canon(laneRaw), nowMs))
    } catch (_: Throwable) { null }

    /** Check the strategy carried by admission without selecting a different strategy. */
    fun provenLosingNamedSetupRefusal(laneRaw: String, setup: String?): String? = try {
        val lane = canon(laneRaw)
        if (setup == null || setup == NO_TRIGGER) null else {
            val runner = runnerTail8295(lane)  // V5.0.8295
            val losing = synchronized(this) { stat(lane, setup)?.let { provenLosing(it, runner) } ?: false }
            if (losing) "PLAYBOOK_SETUP_PROVEN_LOSING_7907_${lane}_$setup" else null
        }
    } catch (_: Throwable) { null }

    /** V5.0.8057 — [mean %, variance %², n] of the coin's classified setup when that setup is proven (provenSetup8056). */
    fun provenSetupStat8057(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): DoubleArray? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8094 — one strategy identity
        if (setup == null || setup == NO_TRIGGER) null else synchronized(this) {
            val st = stat(lane, setup)
            if (st == null || !setupProvenPositive7948(st)) null else doubleArrayOf(st.mean(), st.variance(), st.n)
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8136 — CandidateAdmission8136: every setup [ts] fired in [laneRaw] with its OWN record in this lane, as
     * [n, mean %, SE %, runner rate] (SE infinite under two labels). Empty when nothing fired or the lane has no playbook.
     */
    fun firedSetupRecords8136(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): List<Pair<String, DoubleArray>> = try {
        val lane = canon(laneRaw)
        val fired = matchedSetups8083(ts, lane, nowMs)
        if (fired.isEmpty()) emptyList() else synchronized(this) {
            fired.mapNotNull { id ->
                stat(lane, id)?.takeIf { it.n >= 1.0 }?.let { st ->
                    val se = if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY
                    // V5.0.8290 — [4]: 1.0 when the stored record is OUTLIER_SUSPECT (the executable copy no longer says so).
                    id to doubleArrayOf(st.n, st.mean(), se, st.runnerRate(), if (statRaw8187(lane, id)?.suspect8187() == true) 1.0 else 0.0)
                }
            }
        }
    } catch (_: Throwable) { emptyList() }

    /**
     * V5.0.8136 — the unobserved CORE inputs when this candidate's classification is DATA_INCOMPLETE, else null. A data
     * gap is recoverable (classify8084 has already asked the data layer to re-fetch them, requestInputs8085): it is not
     * the NO_TRIGGER cohort and not a verdict on the token.
     */
    fun dataIncomplete8136(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): List<String>? = try {
        // V5.0.8283 — lifecycle-aware: history the token is too young to have is recorded, not waited for (null when
        // nothing else is missing); critical unknowns and every other gap stay binding (LifecycleData8283.split8283).
        lifecycleSplit8283(ts, laneRaw, nowMs)?.binding?.ifEmpty { null }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8283 — the DATA_INCOMPLETE core inputs of this candidate split by what can exist at the token's age (nothing
     * fired, so no setup reads them); null when the classification is not DATA_INCOMPLETE. Counted per split.
     */
    fun lifecycleSplit8283(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): com.lifecyclebot.engine.truth.LifecycleData8283.Split8283? {
        val c = classify8084(ts, canon(laneRaw), nowMs)
        if (c == null || c.outcome != Outcome8084.DATA_INCOMPLETE) return null
        val core = c.missing.filter { it.substringBefore(':') in CORE_8084 }.ifEmpty { listOf("core:UNKNOWN") }
        val ageMin = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null } ?: Double.NaN
        // V5.0.8287 — and a NEW launch's flow its own observed trades cannot state yet is recorded, not waited for.
        val split = com.lifecyclebot.engine.truth.LifecycleData8283.split8287(core, ageMin, null, launchTrades8287(ts.mint, nowMs))
        try { com.lifecyclebot.engine.truth.LifecycleData8283.note8283(split) } catch (_: Throwable) {}
        return split
    }

    /**
     * V5.0.8287 — the trades of [mint] the bot observed since its WITNESSED birth (the launch tape follows a launch from
     * its create; the trade tape's executed prints of the last 5 minutes can only raise that count). Null without a launch
     * record: trades seen on a tape that did not follow the launch from birth prove nothing about how many happened.
     */
    internal fun launchTrades8287(mint: String, nowMs: Long): Int? {
        val launch = try { com.lifecyclebot.engine.market.LaunchTape7921.observedTrades8287(mint, nowMs) } catch (_: Throwable) { null }
            ?: return null
        val tape = try { com.lifecyclebot.engine.truth.TradeTape8100.executedCount8287(mint, nowMs, 5L * 60_000L) } catch (_: Throwable) { null }
        return maxOf(launch, tape ?: 0)
    }

    /** LiveEdgeGate7877: the number of labels behind this candidate's classified setup's record (0 = none). */
    fun classifiedSampleN7948(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Int = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8153 — the admitted strategy
        if (setup == null) 0 else synchronized(this) { stat(lane, setup)?.n?.toInt() ?: 0 }
    } catch (_: Throwable) { 0 }

    // ── V5.0.7955 §GRADUATED_AUTHORITY for setup records ──
    //
    // A setup with a strong positive record waited for 30 labels before it could size
    // a trade, and nothing let it admit one. Its authority is now graduated like the
    // Cortex's (CortexScoreboard7885.graduatedFraction7955): from 15 labels, on the
    // edge over a [SETUP_SMALL_N_MARGIN_7955] margin at 1 SE (n < 25) / 0.75 SE (n >= 25),
    // reaching 1.0 at the old proof (30+, mean - SE > 0). Proven-losing is unchanged.
    private const val SETUP_SMALL_N_MARGIN_7955 = 2.0

    /** Pure: a (lane, setup) record's graduated authority in [0, 1]. */
    fun setupFraction7955(st: CortexLedger7885.Stat?): Double {
        if (st == null || st.n < 1.0) return 0.0
        val se = if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY
        return CortexScoreboard7885.graduatedFraction7955(st.n, st.mean(), se, 0.0, SETUP_SMALL_N_MARGIN_7955, LOSING_N, setupProvenPositive7948(st))
    }

    /** V5.0.8291 — graduated setup authority under the realised cap (Cortex7885.setupRealisedCap8291): only lowers. */
    private fun setupAuthority8291(lane: String, setup: String, st: CortexLedger7885.Stat?): Double {
        val f = setupFraction7955(st)
        if (f <= 0.0) return f
        val cap = try { Cortex7885.setupRealisedCap8291(lane, setup) } catch (_: Throwable) { 1.0 }
        return minOf(f, cap)
    }

    /** LiveEdgeGate7877: [graduated authority, label count] of this candidate's classified setup, or null (none / NO_TRIGGER). */
    fun classifiedAuthority7955(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): DoubleArray? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8153 — the admitted strategy
        if (setup == null || setup == NO_TRIGGER) null else synchronized(this) {
            val st = stat(lane, setup)
            if (st == null) null else doubleArrayOf(setupAuthority8291(lane, setup, st), st.n)
        }
    } catch (_: Throwable) { null }

    /**
     * Cortex7885.convictionMult: [mean, variance, authority] (percent units) of this
     * candidate's classified setup when that record holds authority (V5.0.7955:
     * graduated, > 0; 1.0 = proven positive), else null.
     */
    fun provenSetupRecord7948(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): DoubleArray? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8153 — conviction sizes the admitted strategy
        if (setup == null || setup == NO_TRIGGER) null else synchronized(this) {
            val st = stat(lane, setup)
            val f = setupAuthority8291(lane, setup, st)
            if (st != null && f > 0.0) doubleArrayOf(st.mean(), st.variance(), f) else null
        }
    } catch (_: Throwable) { null }

    /** V5.0.7962 — CostLedger7962: the classified setup's shrunk expected net % (null: none / NO_TRIGGER). */
    fun classifiedExpected7962(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Double? = try {
        val lane = canon(laneRaw)
        val setup = selectedSetup8094(ts, lane, nowMs)  // V5.0.8094 — one strategy identity
        if (setup == null || setup == NO_TRIGGER) null else synchronized(this) { expected(lane, setup) }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8049 — TacticSwitcher seeds each lane's starting tactic from this: the lane's setup with the best shrunk
     * expectancy (its cheat-sheet prior, moved by every graded label and the hive), with its expectancy; null when the
     * lane has no menu.
     */
    private const val SEED_MIN_N_8052 = 10.0

    /** V5.0.8069 — the Cortex panel: one setup's record in one lane. 8084: lower bound, tier and NO_TRIGGER flag. */
    data class SetupRow8069(val lane: String, val setup: String, val n: Int, val meanPct: Double, val sePct: Double, val proven: Boolean,
                            val lowerPct: Double = Double.NaN, val tier: String = "", val noTrigger: Boolean = false)

    /** Pure (V5.0.8084): tier of a record — PROVEN (30+ and mean-SE > 0), DEVELOPING (mean > 0), NEGATIVE. */
    fun tier8084(n: Double, mean: Double, se: Double): String = when {
        n >= LOSING_N && se.isFinite() && mean - se > 0.0 -> "PROVEN"
        mean > 0.0 -> "DEVELOPING"
        else -> "NEGATIVE"
    }

    /**
     * Pure (V5.0.8084): rank the COMPLETE eligible set before the limit. 8069 cut to the 2*limit largest samples first,
     * so twelve n500 NO_TRIGGER cohorts hid SHITCOIN SPECIALIST_EDGE. NO_TRIGGER rows are excluded (shown separately);
     * proven first, then developing, by confidence-aware lower bound (mean - SE); a few negatives stay visible; at most
     * three rows per lane in the first pass so one lane cannot monopolise the panel.
     */
    fun rankRows8084(rows: List<SetupRow8069>, limit: Int): List<SetupRow8069> {
        val setups = rows.filter { !it.noTrigger }
        fun lb(r: SetupRow8069) = if (r.lowerPct.isFinite()) r.lowerPct else r.meanPct
        val order = compareBy<SetupRow8069>({ when (it.tier) { "PROVEN" -> 0; "DEVELOPING" -> 1; else -> 2 } }).thenByDescending { lb(it) }
        val positive = setups.filter { it.tier != "NEGATIVE" }.sortedWith(order)
        val negative = setups.filter { it.tier == "NEGATIVE" }.sortedBy { it.meanPct }
        val negSlots = minOf(negative.size, maxOf(1, limit / 4))
        val posLimit = limit - negSlots
        val perLane = HashMap<String, Int>()
        val first = positive.filter { r -> (perLane.merge(r.lane, 1, Int::plus) ?: 0) <= 3 }.take(posLimit)
        val fill = positive.filter { it !in first }.take(posLimit - first.size)
        return (first + fill).sortedWith(order) + negative.take(limit - minOf(posLimit, first.size + fill.size))
    }

    private fun allRows8084(): List<SetupRow8069> = synchronized(this) {
        books.flatMap { (lane, b) ->
            b.stats.keys.mapNotNull { setup -> stat(lane, setup)?.let { setup to it } }
                .filter { it.second.n >= 5.0 }.map { (setup, st) ->
                    val se = if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.NaN
                    SetupRow8069(lane, setup, st.n.toInt(), st.mean(), se, setupProvenPositive7948(st),
                        if (se.isFinite()) st.mean() - se else Double.NaN, tier8084(st.n, st.mean(), se), setup == NO_TRIGGER)
                }
        }
    }

    /** V5.0.8069/8084 — the Cortex panel's setups (ranked on the full set; NO_TRIGGER excluded). Background thread only. */
    fun setupRows8069(limit: Int = 16): List<SetupRow8069> = try {
        ensureLoaded(); rankRows8084(allRows8084(), limit)
    } catch (_: Throwable) { emptyList() }

    /** V5.0.8084 — the NO_TRIGGER (no-match) cohorts per lane, shown in their own section. */
    fun noTriggerRows8084(limit: Int = 12): List<SetupRow8069> = try {
        ensureLoaded(); allRows8084().filter { it.noTrigger }.sortedByDescending { it.n }.take(limit)
    } catch (_: Throwable) { emptyList() }

    fun bestSetup8049(laneRaw: String): Pair<String, Double>? = try {
        ensureLoaded()
        val lane = canon(laneRaw)
        // V5.0.8052 — a setup is a candidate on its cheat-sheet prior (no labels) or on a real record (10+ labels):
        // 5.0.8051 seeded nearly every lane from TURNOVER_SPIKE on 1-4 labels (+45%, +118%) — noise, not a style.
        synchronized(this) {
            menuOf7962(lane)?.filter { val n = stat(lane, it.id)?.n ?: 0.0; n <= 0.0 || n >= SEED_MIN_N_8052 }
                ?.map { setupEvidence8077(lane, it.id) }?.let { LaneCheatSheet8323.choose8323(lane, it) }  // V5.0.8323 — the lane's sheet: favour first
                ?.let { it.id to it.expected }
        }
    } catch (_: Throwable) { null }

    // ── V5.0.8323 — LaneCheatSheet8323 reads (the same executable, 8295-governed record every authority reads) ──

    /** V5.0.8323 — every menu setup of [laneRaw]: its cheat-sheet prior, executable record, runner rate and shrunk expectancy. */
    fun sheetRecords8323(laneRaw: String): List<LaneCheatSheet8323.Record8323> = try {
        ensureLoaded()
        val lane = canon(laneRaw)
        synchronized(this) {
            menuOf7962(lane).orEmpty().map { s ->
                val st = stat(lane, s.id)
                val n = st?.n ?: 0.0
                // V5.0.8324 — the network record read bounded, and the local record alone, for the hive-prior FAVOUR rule.
                val hive8324 = try { com.lifecyclebot.engine.truth.HiveEdge8000.net8000(hiveKey8521(lane, s.id)) } catch (_: Throwable) { null }
                    ?.takeIf { CortexLedger7885.validHiveBin8076(it) }
                val hiveRead8324 = hive8324?.let {
                    com.lifecyclebot.engine.truth.RobustLabelRead8185.robust8187(it[0], it[1], it[2], it[3], it[4], CortexLedger7885.LABEL_CAP_8187, CortexLedger7885.RUNNER_GROSS_PCT)
                }
                val local8324 = books[lane]?.stats?.get(s.id)
                val localExec8325 = local8324?.takeIf { it.n > 0.0 }?.let { localExecutable8325(lane, s.id, it) }
                LaneCheatSheet8323.Record8323(
                    setup = s.id, prior = s.prior, n = n,
                    meanPct = if (st != null && n > 0.0) st.mean() else 0.0,
                    sePct = if (st != null && n > 1.0) kotlin.math.sqrt(st.variance() / n) else Double.POSITIVE_INFINITY,
                    runnerRate = st?.runnerRate() ?: 0.0,
                    suspect = statRaw8187(lane, s.id)?.suspect8187() == true,
                    expectedPct = expected(lane, s.id),
                    hiveN = hive8324?.get(0) ?: 0.0,
                    hiveMeanPct = hiveRead8324?.mean ?: Double.NaN,
                    hiveSePct = hiveRead8324?.stderr ?: Double.NaN,
                    // V5.0.8325 §FAVOUR_IS_LOCAL — the local record read like every authority read (executable, 8295-governed).
                    localN = localExec8325?.n ?: 0.0,
                    localMeanPct = localExec8325?.takeIf { it.n > 0.0 }?.mean() ?: Double.NaN,
                    localSePct = localExec8325?.takeIf { it.n > 1.0 }?.let { kotlin.math.sqrt(it.variance() / it.n) } ?: Double.POSITIVE_INFINITY,
                )
            }
        }
    } catch (_: Throwable) { emptyList() }

    /** V5.0.8323 — the cached classification of [mint] in [laneRaw] (fired setups, chosen tag), never computed here; null when none. */
    fun peekMatched8323(mint: String, laneRaw: String, decisionMs: Long? = null): Pair<List<String>, String?>? {
        val cached = classifyCache["$mint|${canon(laneRaw)}"] ?: return null
        if (decisionMs != null && cached.pinnedAt != decisionMs) return null
        val c = cached.c
        return c.matched to c.chosen
    }

    /** Cortex7885.capture: tag the decision with its setup for its forward label. */
    /**
     * V5.0.8084 — the classification at decision time, taken synchronously by Cortex7885.capture before its async job,
     * so the grade credits what the coin showed when it was judged, not the later mutated TokenState.
     */
    fun decisionSnapshot8084(ts: TokenState, labelLane: String, nowMs: Long): Classification8084? =
        try { classify8084(ts, labelLane, nowMs) } catch (_: Throwable) { null }

    fun capture(ts: TokenState, laneRaw: String, labelLane: String, nowMs: Long, snap8084: Classification8084? = null,
                selectedAtDecision8174: String? = null, timingAtDecision8174: String? = null,
                independent8871: LanePlaybookDecision8871? = null) {
        ensureLoaded()
        val lane = canon(laneRaw)
        val c = snap8084?.takeIf { it.lane == lane } ?: run {
            if (snap8084 != null) try { PipelineHealthCollector.labelInc("SETUP_DECISION_IDENTITY_MISMATCH_8084") } catch (_: Throwable) {}
            classify8084(ts, lane, nowMs)
        } ?: return
        val setup = c.tag ?: return
        // V5.0.7925 — shed half, not all: clearing dropped every pending label at once.
        if (pending.size > 8_000) pending.keys.take(pending.size / 2).forEach { pending.remove(it) }
        val fired = c.matched.filter { it != setup }
        // V5.0.8084 — the tag carries the outcome and feature version of the decision (restart-safe in the same string).
        // V5.0.8153 — the strategy the coin trades as leads the tag (same graded set), matching the entry snapshot.
        val primary8153 = selectedAtDecision8174 ?: try { selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
        pending["${ts.mint}|${labelLane.trim().uppercase()}"] = lane to requireNotNull(primaryTag8153(c, primary8153) ?: decisionTag8091(c))
        pendingRev9690.incrementAndGet()
        if (pendingTiming8094.size > 8_000) pendingTiming8094.keys.take(pendingTiming8094.size / 2).forEach { pendingTiming8094.remove(it) }
        pendingTiming8094["${ts.mint}|${labelLane.trim().uppercase()}"] = timingAtDecision8174 ?: timingBandOf8094(ts)
        episodes8372.capture(ts.mint, labelLane, nowMs, lane,
            requireNotNull(primaryTag8153(c, primary8153) ?: decisionTag8091(c)), timingAtDecision8174 ?: timingBandOf8094(ts), independent8871)
        episodesRev9690.incrementAndGet()
        tagged.computeIfAbsent("$lane|$setup") { AtomicLong(0) }.incrementAndGet()
        for (id in fired) firedCount.computeIfAbsent("$lane|$id") { AtomicLong(0) }.incrementAndGet()
        if (independent8871 != null) persistPendingMaybe(nowMs)
    }

    /** Attached to the existing durable outcome, so a restart cannot replace the original setup or eligibility. */
    fun freezeIndependent8871(mint: String, labelLane: String, atMs: Long): String? {
        ensureLoaded()
        return episodes8372.freezeIndependent8871(mint, labelLane, atMs)
    }

    /** Nonblocking consumer of an immutable playbook-only decision; true means its books and receipt are durable. */
    fun deliverIndependent8871(d: ForwardOutcomeDelivery8404): Boolean {
        if (d.playbookPrediction8871 == null) return true // Historical and fully sampled deliveries keep their route.
        ensureLoaded()
        if (!loaded || !LearningPersistence.ready()) return false
        val receipt = FORWARD_RECEIPT_8871 + d.deliveryId
        val saved = LearningPersistence.load(receipt)
        if (LearningPersistence.readFailed8086(receipt)) return false
        if (saved != null) return true
        independentWaiting8871.putIfAbsent(receipt, d)
        persist()
        return false
    }

    /** Worker only. Source-qualified setup learning is independent of whether a voter prediction was sampled. */
    @Synchronized
    private fun applyIndependent8871(d: ForwardOutcomeDelivery8404): String? {
        val original = episodes8372.decodeIndependent8871(d.playbookPrediction8871 ?: return "NO_CAPTURE",
            d.mint, d.lane, d.atMs, System.currentTimeMillis()) ?: return "MALFORMED_OR_MISMATCHED_CAPTURE"
        if (original.lane != canon(d.lane)) return "LANE_IDENTITY_MISMATCH"
        if (!episodes8372.matchesIndependent8871(original)) return "ORIGINAL_CAPTURE_CONFLICT"
        if (episodes8372.grade(d.mint, d.lane, d.atMs) != null) return "EARLIER_SETUP_GRADE_PRESERVED"
        episodes8372.disposition(d.mint, d.lane, d.atMs)?.let { return it }
        if (episodes8372.inFlight(d.mint, d.lane, d.atMs)) return null
        val context = original.independent8871 ?: return "NO_CAPTURE_PROOF"
        context.exclusion(d, System.currentTimeMillis())?.let { reason ->
            // A five-minute observation cannot consume a setup whose original target is fifteen minutes.
            // Retain every later-path observation as a disposition without relabelling the frozen target.
            if (reason != "OUTSIDE_FROZEN_TARGET" && !dropIndependent8871(d, original)) return null
            PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_OBSERVED_ONLY_8871_$reason")
            return reason
        }
        if (CortexLabelHygiene8144.repeatInEpisode8144(context.admitted,
                episodes8372.lastGradedAt8871(d.mint, d.lane), d.atMs)) {
            if (!dropIndependent8871(d, original)) return null
            PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_REPEAT_8871")
            return "REPEAT_EPISODE"
        }
        val leased = episodes8372.reserveIndependent8871(original) ?: return null
        val applied = try {
            applyLabel8871(d.mint, d.lane, d.net, d.gross, d.family, original.tag.substringBefore(';').substringBefore('#'),
                d.atMs, false, context.admitted, durableIndependent8871 = true, leasedIndependent8871 = leased)
        } finally {
            episodes8372.releaseIndependent8871(leased)
        }
        // A delayed contribution can be the oldest detail evicted immediately at capacity. The book mutation,
        // not residency of its optional detailed trace, determines the exact durable receipt.
        if (applied) {
            PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_GRADED_8871")
            return "LEARNED_SETUP_ONLY"
        }
        // A source-qualified capture with no selected setup still needs its explicit no-mutation disposition.
        return episodes8372.disposition(d.mint, d.lane, d.atMs)
    }

    /** Preserve the existing hygiene disposition even when the producer's original has left ordinary pending. */
    private fun dropIndependent8871(d: ForwardOutcomeDelivery8404, original: LaneSetupEpisodes8372.Pending): Boolean {
        val leased = episodes8372.reserveIndependent8871(original) ?: return false
        return try {
            episodes8372.dispose(d.mint, d.lane, d.atMs, "HYGIENE_EXCLUDED_8372").also { disposed ->
                if (disposed) { episodesRev9690.incrementAndGet(); PipelineHealthCollector.labelInc("SETUP_EXACT_LABEL_HYGIENE_DROPPED_8372") }
            }
        } finally {
            episodes8372.releaseIndependent8871(leased)
        }
    }

    private fun decisionTag8091(c: Classification8084): String? {
        val setup = c.tag ?: return null
        val fired = c.matched.filter { it != setup }
        return (if (fired.isEmpty()) setup else setup + ";" + fired.joinToString(",")) +
            "#O=${c.outcome.name}#V=${c.featureVersion}"
    }

    /** Exact current classification, independent of an earlier asynchronous forward capture. */
    fun entryTag8091(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): String? =
        decisionSnapshot8084(ts, lane, nowMs)?.let { c ->
            // V5.0.8153 — the sealed entry setup is the strategy admitted and sized (StrategyIdentity8153), not the default.
            primaryTag8153(c, try { selectedSetup8094(ts, c.lane, nowMs) } catch (_: Throwable) { null })
        }

    /** V5.0.8085 — the decision-time tag captured for (mint, label lane), or null; read by the entry snapshot. */
    fun decisionTag8085(mint: String, labelLane: String): String? = pending["$mint|${labelLane.trim().uppercase()}"]?.second

    /** V5.0.8085 — does a realised close grade the same setup + version its entry snapshot recorded? */
    fun sameDecision8085(entryTag: String, gradeTag: String): Boolean =
        entryTag.isNotBlank() && entryTag.substringBefore(';').substringBefore('#') == gradeTag.substringBefore(';').substringBefore('#') &&
            entryTag.substringAfter("#V=", "") == gradeTag.substringAfter("#V=", "")

    private val firedCount = ConcurrentHashMap<String, AtomicLong>()
    /** V5.0.8084 — forward labels by decision outcome per lane: [n, sum net %] (diagnostic; books are unchanged). */
    private val outcomeForward8084 = ConcurrentHashMap<String, DoubleArray>()

    /**
     * Pure (V5.0.8187): one label into an outcome tally [n, sum, wins] — clamped at ingestion to the label cap; a row restored
     * from before 8187 (wins unknown, -1) keeps its winners unknown.
     */
    internal fun addOutcome8187(a: DoubleArray, netPct: Double) {
        if (!netPct.isFinite() || a.size < 2) return
        val y = netPct.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX)  // V5.0.8322 — stored raw (no win cap)
        a[0] += 1.0; a[1] += y
        if (a.size >= 3 && a[2] >= 0.0 && y > 0.0) a[2] += 1.0
    }

    /**
     * Pure (V5.0.8187): an outcome tally's mean for the screen — read through the label cap (no sum of squares or runners is
     * kept, so the bound is winners x cap; unknown winners = every label). The raw mean is shown beside when it differs.
     */
    internal fun outcomeMean8187(a: DoubleArray): String {
        val n = a.getOrElse(0) { 0.0 }; val sum = a.getOrElse(1) { 0.0 }
        if (!(n > 0.0) || !sum.isFinite()) return "-%"
        val wins = a.getOrElse(2) { -1.0 }.let { if (it < 0.0) n else it }
        val raw = sum / n
        val hi = com.lifecyclebot.engine.truth.RobustLabelRead8185.upperMean8185(n, sum, wins, CortexLedger7885.LABEL_CAP_8187)
        return if (raw > hi + 1e-9) "${"%+.1f".format(hi)}%~raw${"%+.1f".format(raw)}%" else "${"%+.1f".format(raw)}%"
    }

    /** Cortex7885.onLabel (graded horizon only): learn (lane, setup) from the forward label. */
    fun onLabel(mint: String, labelLane: String, netPct: Double, grossPct: Double, fam8080: DoubleArray? = null,
                expectedSetup8084: String? = null, decisionAtMs8372: Long = 0L, selectedOnly8372: Boolean = false,
                admitted8871: Boolean? = null) {
        applyLabel8871(mint, labelLane, netPct, grossPct, fam8080, expectedSetup8084, decisionAtMs8372,
            selectedOnly8372, admitted8871, durableIndependent8871 = false)
    }

    @Synchronized
    private fun applyLabel8871(mint: String, labelLane: String, netPct: Double, grossPct: Double, fam8080: DoubleArray?,
                               expectedSetup8084: String?, decisionAtMs8372: Long, selectedOnly8372: Boolean,
                               admitted8871: Boolean?, durableIndependent8871: Boolean,
                               leasedIndependent8871: LaneSetupEpisodes8372.Pending? = null): Boolean {
        ensureLoaded()
        if (!netPct.isFinite()) return false
        if (leasedIndependent8871 != null && (!durableIndependent8871 ||
                leasedIndependent8871.id != LaneSetupEpisodes8372.key(mint, labelLane, decisionAtMs8372))) return false
        if (decisionAtMs8372 > 0L && admitted8871 == false && CortexLabelHygiene8144.repeatInEpisode8144(false,
                episodes8372.lastGradedAt8871(mint, labelLane), decisionAtMs8372)) {
            dropPending8144(mint, labelLane, decisionAtMs8372)
            return false
        }
        val exact8372 = leasedIndependent8871 ?: if (decisionAtMs8372 > 0L)
            episodes8372.take(mint, labelLane, decisionAtMs8372) ?: return false else null
        val (lane, full) = exact8372?.let { it.lane to it.tag }
            ?: (pending.remove("$mint|${labelLane.trim().uppercase()}")?.also { pendingRev9690.incrementAndGet() } ?: return false)
        // V5.0.8418 — one label per decision episode, across restarts (an exact episode carries its decision time).
        if (!durableIndependent8871 && !com.lifecyclebot.engine.truth.LearnerAttribution8418.admit8418("LanePlaybook7907",
                if (decisionAtMs8372 > 0L) "$mint|${labelLane.trim().uppercase()}|$decisionAtMs8372" else "", "LABEL")) return false
        val timing8094 = if (exact8372 != null) exact8372.timing else pendingTiming8094.remove("$mint|${labelLane.trim().uppercase()}")
        // V5.0.8085 — the label must grade the decision the entry snapshot recorded (same setup, same feature version).
        try {
            val entryTag = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.latestFor8085(mint, labelLane)?.cortexSetupTag8085.orEmpty()
            if (entryTag.isNotBlank()) PipelineHealthCollector.labelInc(
                if (sameDecision8085(entryTag, full)) "SETUP_ENTRY_SNAPSHOT_MATCH_8085" else "SETUP_ENTRY_SNAPSHOT_MISMATCH_8085")
        } catch (_: Throwable) {}
        // V5.0.8084 — "setup;alts#O=OUTCOME#V=fp" (a pre-8084 tag has no '#': its outcome is unknown, graded as before).
        val tag = full.substringBefore('#')
        val outcome8084 = full.split('#').firstOrNull { it.startsWith("O=") }?.removePrefix("O=")
        val primary = tag.substringBefore(';')
        if (!expectedSetup8084.isNullOrBlank() && expectedSetup8084 != primary)
            try { PipelineHealthCollector.labelInc("SETUP_DECISION_IDENTITY_MISMATCH_8084") } catch (_: Throwable) {}
        // DATA_INCOMPLETE / CLASSIFIER_ERROR decisions do not grade the NO_TRIGGER (no-match) cohort they are not part of.
        val primaryGraded = !(primary == NO_TRIGGER && (outcome8084 == Outcome8084.DATA_INCOMPLETE.name || outcome8084 == Outcome8084.CLASSIFIER_ERROR.name))
        // V5.0.7924 — the tagged setup and every other setup that fired are each graded.
        val graded = (if (primaryGraded) listOf(primary) else emptyList()) +
            (if (selectedOnly8372) emptyList() else tag.substringAfter(';', "").split(',').filter { it.isNotBlank() })
        try {
            PipelineHealthCollector.labelInc("SETUP_FORWARD_GRADED_8084")
            val ok = outcome8084 ?: "LEGACY"
            // V5.0.8187 — [n, sum, wins]: clamped at ingestion, winners counted so the read can be bounded.
            outcomeForward8084.computeIfAbsent("$lane|$ok") { DoubleArray(3) }.let { a -> synchronized(a) { addOutcome8187(a, netPct) } }
            booksMetaRev9690.incrementAndGet()
        } catch (_: Throwable) {}
        if (graded.isEmpty()) {
            if (exact8372 != null) { episodes8372.dispose(mint, labelLane, decisionAtMs8372, "NO_SELECTED_SETUP_8372"); episodesRev9690.incrementAndGet() }
            return false
        }
        // V5.0.7997 — kept so later checkpoints can revise this label (ForwardReturnLabeler7731).
        synchronized(this) {
            val exactContributions8372 = LinkedHashMap<String, LaneSetupEpisodes8372.Contribution>()
            val stamps = graded.distinct().associateWith { setup ->
                // Cortex delivers only the original decision's proof-bound target.
                // A later exit-family path cannot replace the outcome this setup predicted.
                val (y, g) = netPct to grossPct
                // V5.0.8187 — label books read through the cap; new labels clamped at ingestion.
                val stamp = books.getOrPut(lane) { Book() }.stats.getOrPut(setup) { CortexLedger7885.labelStat8187() }
                    .add(y.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), g.isFinite() && g >= CortexLedger7885.RUNNER_GROSS_PCT)  // V5.0.8322 — raw
                LaneCheatSheet8323.noteLabel8323(lane, setup, y.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), g.isFinite() && g >= CortexLedger7885.RUNNER_GROSS_PCT)  // V5.0.8323 — runner average (raw, 8322)
                val timingStamp8372 = if (timing8094 != null && timing8094 != TIMING_UNKNOWN_8094) {
                    timingLaneRev9656[lane] = (timingLaneRev9656[lane] ?: 0L) + 1L
                    timingBooks8094.getOrPut(lane) { HashMap() }
                        .getOrPut("$setup|$timing8094") { CortexLedger7885.labelStat8187() }
                        .add(y.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), g.isFinite() && g >= CortexLedger7885.RUNNER_GROSS_PCT)  // V5.0.8322 — raw
                } else Double.NaN
                exactContributions8372[setup] = LaneSetupEpisodes8372.Contribution(stamp,
                    y.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), g, timingStamp8372)
                stamp
            }
            bookLaneRev9656[lane] = (bookLaneRev9656[lane] ?: 0L) + 1L
            if (exact8372 != null) { episodes8372.record(exact8372, exactContributions8372, System.currentTimeMillis()); episodesRev9690.incrementAndGet() }
            else {
                if (graded7997.size >= 8_000) graded7997.entries.minByOrNull { it.value.atMs }?.key?.let { graded7997.remove(it) }
                // Legacy callback signatures retain the same supplied target in their stored trace.
                graded7997["$mint|${labelLane.trim().uppercase()}"] = Grade8076(lane, stamps,
                    netPct, grossPct, System.currentTimeMillis())
            }
            bookRevision8077.incrementAndGet()
        }
        if (durableIndependent8871) com.lifecyclebot.engine.truth.LearnerAttribution8418.observe8418("LanePlaybook7907",
            "LABEL", com.lifecyclebot.engine.truth.LearnerAttribution8418.Verdict8418.ADMIT)
        if (sincePersist.incrementAndGet() >= 25) { sincePersist.set(0); persist() }
        return true
    }

    /**
     * Pure (V5.0.8080): does [setup] in [lane] trade on the long-hold exits? Same mapping as the trade itself:
     * TacticSwitcher.seedTactic8049 -> AgenticStyleRouter style -> TradeExitContract8077 long styles
     * (BREAKOUT -> BREAKOUT_RUNNER, REACCUMULATION -> REACCUMULATION hold; PULLBACK / MOMENTUM exit as scalps),
     * and only in a lifecycle lane, as captured7945 credits it.
     */
    fun setupHoldsLong8080(lane: String, setup: String): Boolean {
        val t = try { com.lifecyclebot.engine.learning.TacticSwitcher.seedTactic8049(lane, setup) } catch (_: Throwable) { return false }
        val long = t == com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.BREAKOUT ||
            t == com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.REACCUMULATION
        // V5.0.8106 — or the lane rides every live buy on the runner ladder from entry (TradeExitContract8077, 8104): its
        // setups are graded on that family and revised over 1 h / 4 h / 24 h like any hold, not frozen at the 5-minute read.
        return (long && (try { com.lifecyclebot.engine.LifecycleHold8065.lifecycleLane8065(lane) } catch (_: Throwable) { false })) ||
            (try { com.lifecyclebot.engine.TradeExitContract8077.runnerFromEntryLane8104(lane, false) } catch (_: Throwable) { false }) ||
            LaneGradeHorizon8406.hourGraded8406(lane)   // V5.0.8406 — every setup book of an hour-graded lane takes the hour read
    }

    /** Legacy path comparison only; the 8521 setup books use the frozen target supplied by Cortex.onLabel. */
    internal fun familyLabel8080(lane: String, setup: String, net: Double, gross: Double, fam: DoubleArray?): Pair<Double, Double> =
        if (fam == null) net to gross
        else if (setupHoldsLong8080(lane, setup)) fam[2] to fam[3] else fam[0] to fam[1]

    /**
     * V5.0.8144 — Cortex7885.onLabel: a label the hygiene keeps out of the books (unexecutable decision, or a repeat of
     * the coin's graded episode) releases its pending setup tag without grading any setup.
     */
    fun dropPending8144(mint: String, labelLane: String, decisionAtMs8372: Long = 0L) {
        if (decisionAtMs8372 > 0L) {
            if (episodes8372.take(mint, labelLane, decisionAtMs8372) != null) {
                episodes8372.dispose(mint, labelLane, decisionAtMs8372, "HYGIENE_EXCLUDED_8372")
                episodesRev9690.incrementAndGet()
                try { PipelineHealthCollector.labelInc("SETUP_EXACT_LABEL_HYGIENE_DROPPED_8372") } catch (_: Throwable) {}
            }
            return
        }
        if (pending.remove("$mint|${labelLane.trim().uppercase()}") != null) pendingRev9690.incrementAndGet()
        pendingTiming8094.remove("$mint|${labelLane.trim().uppercase()}")
        try { PipelineHealthCollector.labelInc("SETUP_LABEL_HYGIENE_DROPPED_8144") } catch (_: Throwable) {}
    }

    private fun runnerHorizonLane8144(lane: String): Boolean =
        (try { com.lifecyclebot.engine.TradeExitContract8077.runnerFromEntryLane8104(lane, false) } catch (_: Throwable) { false }) ||
            (try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }) ||
            LaneGradeHorizon8406.hourGraded8406(lane)   // V5.0.8406

    private class Grade8076(val lane: String, val stamps: Map<String, Double>, var net: Double, var gross: Double, val atMs: Long)
    private val graded7997 = ConcurrentHashMap<String, Grade8076>()

    /** Later path checkpoints remain observations; the first proof-bound decision target is immutable. */
    fun reviseLabel7997(mint: String, labelLane: String, oldNet: Double, newNet: Double, oldGross: Double, newGross: Double,
                        decisionAtMs8372: Long = 0L) {
        if (mint.isBlank() || labelLane.isBlank() || !newNet.isFinite() || !newGross.isFinite()) return
        try { PipelineHealthCollector.labelInc("SETUP_LATER_PATH_OBSERVATION_ONLY_8521") } catch (_: Throwable) {}
    }

    /** Register every Cortex experiment, including the explicit case where it captured no setup. No setup is invented. */
    fun onShadowObserved8372(mint: String, lane: String, decisionAtMs: Long): Boolean {
        ensureLoaded()
        return loaded && episodes8372.observe(mint, lane, decisionAtMs).also { if (it) episodesRev9690.incrementAndGet() }
    }

    private fun shadowObservedOnly8372(mint: String, lane: String, decisionAtMs: Long, reason: String): Boolean {
        val previous = episodes8372.disposition(mint, lane, decisionAtMs)
        val accepted = if (reason == "NO_SETUP_CAPTURE_8372") episodes8372.disposeUncaptured(mint, lane, decisionAtMs, reason)
            else episodes8372.dispose(mint, lane, decisionAtMs, reason)
        if (accepted) episodesRev9690.incrementAndGet()
        if (accepted && previous == null) PipelineHealthCollector.labelInc("SETUP_SHADOW_UNTRACKED_8372_$reason")
        return accepted
    }

    /**
     * V5.0.8418 §SHADOW_LEDGER_ISOLATED — a model-filled shadow exit never rewrites a setup record. 8372 replaced the selected
     * setup's grade with the shadow net (reviseEpisode8372), and those records are what [stat] / provenSetup8056 / live
     * admission read, so ExploreShadow results admitted and refused live entries. The shadow outcome now lives only in
     * Cortex7885's shadow ledger; the episode stays open for its own forward label. Acknowledged, nothing mutated.
     * superseded by V5.0.8418 — 8372 "An actual selected shadow exit replaces only its original selected setup".
     */
    fun onShadowTerminal8372(mint: String, lane: String, decisionAtMs: Long, net: Double, gross: Double, nowMs: Long): Boolean {
        if (mint.isBlank() || decisionAtMs <= 0L || !net.isFinite() || !gross.isFinite() || nowMs < decisionAtMs) return true
        try { PipelineHealthCollector.labelInc("SETUP_SHADOW_TERMINAL_ISOLATED_8418") } catch (_: Throwable) {}
        return true
    }

    /** Index of the setup in the lane menu (NO_TRIGGER = menu size), for the Cortex voter. */
    fun setupIndex(ts: TokenState, laneRaw: String, nowMs: Long): Double? {
        val lane = canon(laneRaw)
        val id = classify(ts, lane, nowMs) ?: return null
        return setupIndexFor8076(lane, id)
    }

    // V5.0.9718 — a setup's bin is fixed for the life of the build (every list it is read from is a constant), and working it out
    // builds about a dozen lists. It is worked out once per lane and setup (bounded).
    private object SetupBins9718 { val kept = ConcurrentHashMap<String, Double>() }

    fun setupIndexFor8076(lane: String, id: String): Double {
        val k = "$lane|$id"
        SetupBins9718.kept[k]?.let { return it }
        val bin = setupBinOf9718(lane, id)
        if (SetupBins9718.kept.size < 4_096) SetupBins9718.kept[k] = bin
        return bin
    }

    /** Pure, stable setup identities; appended setups retain their own bin. */
    private fun setupBinOf9718(lane: String, id: String): Double {
        // V5.0.7962 — the 7962 setups are appended AFTER NO_TRIGGER's bin, so every setup the
        // voter learned before (and NO_TRIGGER = base menu size) keeps its bin.
        // V5.0.7974 — RANGE_SUPPORT_SWING / SECOND_WAVE appended after them the same way.
        val added7962 = listOf("HL_RECLAIM", "EXPERT_ENTRY", "RANGE_SUPPORT_SWING", "SECOND_WAVE",
            // V5.0.7978 — appended the same way, so every earlier bin is unchanged.
            "SPECIALIST_EDGE", "FRESH_LAUNCH_MOMENTUM", "MICRO_CAP_IGNITION", "HOLDER_SURGE", "TURNOVER_SPIKE",
            "GRADUATION_APPROACH", "LIVESTREAM_LAUNCH", "COPYCAT_BETA", "COLOUR_SEQUENCE")
        // V5.0.8061 — this lane's 8061 extras are appended after every earlier bin as well.
        val added8061 = MENU[lane]?.let { base ->
            val upTo7978 = (if (lane in EXPERT_LANES_7962) base + EXPERT_ENTRY_7962 else base) +
                (if (lane in MEME_LANES_7978) MEME_EXTRAS_7978 else OTHER_EXTRAS_7978)
            extras8061(lane, upTo7978).map { it.id }
        }.orEmpty()
        // V5.0.8383 — the evidence-built setups appended after every earlier bin too.
        val added8383 = ADDED_8383.values.flatten().map { it.id }.distinct()
        val menu = nativeMenu8384(lane).map { it.id }.filter { it !in added7962 && it !in added8061 && it !in added8383 }
        // V5.0.8535 §P1-02 — the ignition / retest strategies take their own bins after every earlier one (no bin moves).
        val appended = added7962 + added8061.filter { it !in added8383 } + added8383 + LAUNCH_8535.map { it.id }
        val i = menu.indexOf(id)
        val j = appended.indexOf(id)
        // V5.0.8384: NO_TRIGGER and every existing bin remain bit-for-bit stable; borrowed setups follow ALL
        // reserved slots (including absent legacy entries), not the length of the newly enlarged menu.
        val borrowed = if (isEnsemble8384(lane)) sharedLibrary8384.map { it.id }
            .filter { it !in menu && it !in appended } else emptyList()
        val extra = degenSetups.indexOfFirst { it.id == id }
        if (extra >= 0) return (menu.size + 1 + appended.size + borrowed.size + extra).toDouble()
        val k = borrowed.indexOf(id)
        return (if (i >= 0) i else if (j >= 0) menu.size + 1 + j
            else if (k >= 0) menu.size + 1 + appended.size + k else menu.size).toDouble()
    }

    /** The voter covers the complete current menu, including NO_TRIGGER and appended strategies. */
    fun setupBinEdges8076(): DoubleArray {
        val maximum = MENU.keys.maxOf { lane ->
            (menuIds(lane) + NO_TRIGGER).maxOf { setupIndexFor8076(lane, it).toInt() }
        }
        return DoubleArray(maximum) { it + 0.5 }
    }

    private fun ensureLoaded() {
        if (loaded) return
        // V5.0.7930 — never latch "loaded" before the store opens: an early read came back
        // empty and the next save overwrote the real ledgers with it.
        if (!LearningPersistence.ready()) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            // V5.0.7920 — pending setup tags survive a restart (labels mature 60-240 min later).
            try {
                val pRaw = LearningPersistence.load(PENDING_KEY_7920)
                if (!pRaw.isNullOrEmpty()) {
                    val pStart = PendingStreamJson9659.skipWs(pRaw, 0, pRaw.length)
                    val streamed = PendingStreamJson9659.forEachObjectEntry(pRaw, pStart, pRaw.length) { ks, ke, vs, ve ->
                        val k = PendingStreamJson9659.unescapeJsonString(pRaw, ks, ke)
                        if (pending.containsKey(k)) return@forEachObjectEntry
                        val v = PendingStreamJson9659.decodeStringSlice(pRaw, vs, ve)
                        val sep = v.indexOf('|')
                        if (sep >= 0) pending[k] = v.substring(0, sep) to v.substring(sep + 1)
                    }
                    if (!streamed) {
                        val p = org.json.JSONObject(pRaw)
                        for (k in p.keys()) {
                            val v = p.optString(k)
                            if (!pending.containsKey(k) && v.contains('|')) pending[k] = v.substringBefore('|') to v.substringAfter('|')
                        }
                    }
                }
            } catch (_: Throwable) {}
            try {
                // V5.0.9699 — since 9690 each section is its own row, so episodes can be saved before any book is. An absent books
                // row is an empty book and the episodes below are still read; an unreadable one stays held (8086) and retried.
                val booksRaw = LearningPersistence.load(BOOKS_KEY_7947)
                    ?: if (LearningPersistence.readFailed8086(BOOKS_KEY_7947)) return else "{}"
                val bStart = PendingStreamJson9659.skipWs(booksRaw, 0, booksRaw.length)
                var gradesStart = -1; var gradesEnd = -1
                val streamedBooks = PendingStreamJson9659.forEachObjectEntry(booksRaw, bStart, booksRaw.length) { ks, ke, vs, ve ->
                    when {
                        PendingStreamJson9659.keyEquals(booksRaw, ks, ke, "_grades8077") -> {
                            gradesStart = vs; gradesEnd = ve
                        }
                        PendingStreamJson9659.keyEquals(booksRaw, ks, ke, "_outcomeFwd8085") -> {
                            if (vs < ve && booksRaw[vs] == '{') {
                                PendingStreamJson9659.forEachObjectEntry(booksRaw, vs, ve) { fks, fke, fvs, fve ->
                                    val k = PendingStreamJson9659.unescapeJsonString(booksRaw, fks, fke)
                                    val v = PendingStreamJson9659.decodeStringSlice(booksRaw, fvs, fve)
                                    if (!k.contains('|') || v.isEmpty()) return@forEachObjectEntry
                                    val parts = v.split(',')
                                    val n = parts.getOrNull(0)?.toDoubleOrNull() ?: return@forEachObjectEntry
                                    val sum = parts.getOrNull(1)?.toDoubleOrNull() ?: return@forEachObjectEntry
                                    val wins = parts.getOrNull(2)?.toDoubleOrNull() ?: -1.0
                                    if (n > 0.0 && n.isFinite() && sum.isFinite()) outcomeForward8084[k] = doubleArrayOf(n, sum, wins)
                                }
                            }
                        }
                        PendingStreamJson9659.keyEquals(booksRaw, ks, ke, TIMING_KEY_8094) -> {
                            if (vs < ve && booksRaw[vs] == '{') {
                                PendingStreamJson9659.forEachObjectEntry(booksRaw, vs, ve) { lks, lke, lvs, lve ->
                                    if (lvs >= lve || booksRaw[lvs] != '{') return@forEachObjectEntry
                                    val l = PendingStreamJson9659.unescapeJsonString(booksRaw, lks, lke)
                                    val tb = timingBooks8094.getOrPut(l) { HashMap() }
                                    PendingStreamJson9659.forEachObjectEntry(booksRaw, lvs, lve) { sks, ske, svs, sve ->
                                        val k = PendingStreamJson9659.unescapeJsonString(booksRaw, sks, ske)
                                        val enc = PendingStreamJson9659.decodeStringSlice(booksRaw, svs, sve)
                                        tb[k] = CortexLedger7885.labelStat8187().also { it.decode(enc) }
                                    }
                                    timingLaneRev9656[l] = (timingLaneRev9656[l] ?: 0L) + 1L
                                }
                            }
                        }
                        else -> {
                            if (vs < ve && booksRaw[vs] == '{') {
                                val lane = PendingStreamJson9659.unescapeJsonString(booksRaw, ks, ke)
                                val b = books.getOrPut(lane) { Book() }
                                PendingStreamJson9659.forEachObjectEntry(booksRaw, vs, ve) { sks, ske, svs, sve ->
                                    val k = PendingStreamJson9659.unescapeJsonString(booksRaw, sks, ske)
                                    val enc = PendingStreamJson9659.decodeStringSlice(booksRaw, svs, sve)
                                    b.stats[k] = CortexLedger7885.labelStat8187().also { it.decode(enc) }
                                }
                                bookLaneRev9656[lane] = (bookLaneRev9656[lane] ?: 0L) + 1L
                            }
                        }
                    }
                }
                if (streamedBooks) {
                    if (gradesStart >= 0 && gradesStart < gradesEnd && booksRaw[gradesStart] == '[') {
                        val now = System.currentTimeMillis()
                        var count = 0
                        PendingStreamJson9659.forEachArrayElement(booksRaw, gradesStart, gradesEnd) { es, ee ->
                            if (count >= 600) return@forEachArrayElement
                            count++
                            val row = try { org.json.JSONObject(booksRaw.substring(es, ee)) } catch (_: Throwable) { return@forEachArrayElement }
                            val at = row.optLong("at"); val key = row.optString("k"); val lane = row.optString("l")
                            val net = row.optDouble("n", Double.NaN); val gross = row.optDouble("g", Double.NaN)
                            if (key.isBlank() || lane.isBlank() || !net.isFinite() || at <= 0L || at > now || now - at > 8L * 86_400_000L) return@forEachArrayElement
                            val weights = row.optJSONObject("s") ?: return@forEachArrayElement
                            val stamps = HashMap<String, Double>()
                            for (id in weights.keys()) {
                                val stamp = weights.optDouble(id, Double.NaN)
                                val st = books[lane]?.stats?.get(id) ?: continue
                                if (stamp.isFinite() && st.logScale <= stamp + 1e-9) stamps[id] = stamp
                            }
                            if (stamps.isNotEmpty()) graded7997[key] = Grade8076(lane, stamps, net, gross, at)
                        }
                    }
                } else {
                    val o = org.json.JSONObject(booksRaw)
                    for (lane in o.keys()) {
                        if (lane == "_grades8077" || lane == "_outcomeFwd8085") continue
                        if (lane == TIMING_KEY_8094) {
                            val tj = o.optJSONObject(lane) ?: continue
                            for (l in tj.keys()) {
                                val lj = tj.optJSONObject(l) ?: continue
                                val tb = timingBooks8094.getOrPut(l) { HashMap() }
                                for (k in lj.keys()) tb[k] = CortexLedger7885.labelStat8187().also { it.decode(lj.optString(k)) }
                                timingLaneRev9656[l] = (timingLaneRev9656[l] ?: 0L) + 1L
                            }
                            continue
                        }
                        val j = o.optJSONObject(lane) ?: continue
                        val b = books.getOrPut(lane) { Book() }
                        for (k in j.keys()) b.stats[k] = CortexLedger7885.labelStat8187().also { it.decode(j.optString(k)) }
                        bookLaneRev9656[lane] = (bookLaneRev9656[lane] ?: 0L) + 1L
                    }
                    // V5.0.8085 — forward results per classification outcome survive restarts (were session-only).
                    o.optJSONObject("_outcomeFwd8085")?.let { fw ->
                        for (k in fw.keys()) {
                            val parts = fw.optString(k).split(',')
                            val n = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
                            val sum = parts.getOrNull(1)?.toDoubleOrNull() ?: continue
                            // V5.0.8187 — a third field counts winners (rows saved before it read wins as unknown: -1).
                            val wins = parts.getOrNull(2)?.toDoubleOrNull() ?: -1.0
                            if (n > 0.0 && n.isFinite() && sum.isFinite() && k.contains('|')) outcomeForward8084[k] = doubleArrayOf(n, sum, wins)
                        }
                    }
                    o.optJSONArray("_grades8077")?.let { rows ->
                        val now = System.currentTimeMillis()
                        for (i in 0 until minOf(rows.length(), 600)) {
                            val row = rows.optJSONObject(i) ?: continue
                            val at = row.optLong("at"); val key = row.optString("k"); val lane = row.optString("l")
                            val net = row.optDouble("n", Double.NaN); val gross = row.optDouble("g", Double.NaN)
                            if (key.isBlank() || lane.isBlank() || !net.isFinite() || at <= 0L || at > now || now - at > 8L * 86_400_000L) continue
                            val weights = row.optJSONObject("s") ?: continue
                            val stamps = HashMap<String, Double>()
                            for (id in weights.keys()) {
                                val stamp = weights.optDouble(id, Double.NaN)
                                val st = books[lane]?.stats?.get(id) ?: continue
                                if (stamp.isFinite() && st.logScale <= stamp + 1e-9) stamps[id] = stamp
                            }
                            if (stamps.isNotEmpty()) graded7997[key] = Grade8076(lane, stamps, net, gross, at)
                        }
                    }
                }
                // Separate key: old pending/grade rows and learned aggregates are not migrated or discarded.
                LearningPersistence.load(EPISODES_KEY_8372)?.let { saved8372 ->
                    val eStart = PendingStreamJson9659.skipWs(saved8372, 0, saved8372.length)
                    var gS = -1; var gE = -1; var pS = -1; var pE = -1; var oS = -1; var oE = -1; var cS = -1; var cE = -1
                    val okEp = PendingStreamJson9659.forEachObjectEntry(saved8372, eStart, saved8372.length) { ks, ke, vs, ve ->
                        when {
                            PendingStreamJson9659.keyEquals(saved8372, ks, ke, "grades") -> { gS = vs; gE = ve }
                            PendingStreamJson9659.keyEquals(saved8372, ks, ke, "pending") -> { pS = vs; pE = ve }
                            PendingStreamJson9659.keyEquals(saved8372, ks, ke, "observations") -> { oS = vs; oE = ve }
                            PendingStreamJson9659.keyEquals(saved8372, ks, ke, "episodeClocks8871") -> { cS = vs; cE = ve }
                        }
                    }
                    val now8372 = System.currentTimeMillis()
                    if (okEp) {
                        if (gS >= 0 && gS < gE && saved8372[gS] == '[') episodes8372.restoreGrades(org.json.JSONArray(saved8372.substring(gS, gE)), now8372)
                        if (pS >= 0 && pS < pE && saved8372[pS] == '{') episodes8372.restorePending(org.json.JSONObject(saved8372.substring(pS, pE)), now8372)
                        if (oS >= 0 && oS < oE && saved8372[oS] == '[') episodes8372.restoreObservations(org.json.JSONArray(saved8372.substring(oS, oE)), now8372)
                        if (cS >= 0 && cS < cE && saved8372[cS] == '{') episodes8372.restoreEpisodeClocks8871(org.json.JSONObject(saved8372.substring(cS, cE)), now8372)
                    } else {
                        val e = org.json.JSONObject(saved8372)
                        episodes8372.restoreGrades(e.optJSONArray("grades"), now8372)
                        e.optJSONObject("pending")?.let { episodes8372.restorePending(it, now8372) }
                        episodes8372.restoreObservations(e.optJSONArray("observations"), now8372)
                        episodes8372.restoreEpisodeClocks8871(e.optJSONObject("episodeClocks8871"), now8372)
                    }
                }
                bookRevision8077.incrementAndGet()
            } catch (e: Throwable) { LearningPersistence.decodeFailed8086(BOOKS_KEY_7947, e) } finally {
                // V5.0.8086 — the row is on disk but would not read: stay unloaded (persist() is gated) and retry.
                if (LearningPersistence.readFailed8086(BOOKS_KEY_7947)) loaded = false
            }
        }
    }

    // Forward-only generation: archive old aggregates untouched; actual setup
    // closes remain in Cortex's canonical realised books and still govern stat().
    private const val PENDING_KEY_7920 = "LANE_PLAYBOOK_PENDING_8521"
    private const val EPISODES_KEY_8372 = "LANE_PLAYBOOK_EPISODES_8521"
    private const val BOOKS_KEY_7947 = "LANE_PLAYBOOK_OBSERVED_8521"
    @Volatile private var lastPendingPersistMs = 0L

    /** Cortex7885.captureNow: save the pending setup tags at most every 2 minutes. */
    fun persistPendingMaybe(nowMs: Long) {
        // V5.0.7930 — restore before the first save, or the save erases what was pending.
        ensureLoaded()
        if (!loaded) return
        if (nowMs - lastPendingPersistMs < 120_000L) return
        lastPendingPersistMs = nowMs
        // All three keys use the same ordered save. An independent async pending write could otherwise land after
        // the terminal transaction and restore stale pending identities. Their existing payload formats are unchanged.
        persist()
    }

    /** V5.0.7930 — BotService.onDestroy: save now (graded state between periodic saves was lost on restart). */
    fun persistNow7930() {
        if (!loaded) return
        checkpointUrgent8901 = true   // V5.0.8901 — a shutdown flush does not wait out the pace
        persist()
        lastPendingPersistMs = 0L
        persistPendingMaybe(System.currentTimeMillis())
    }

    private fun persist() {
        if (!loaded) return
        checkpointRequested8372.set(true)
        startCheckpointWorker8372()
    }

    private fun startCheckpointWorker8372() {
        if (!checkpointRunning8372.compareAndSet(false, true)) return
        try {
            checkpointWorker8372.execute {
                try {
                    while (checkpointRequested8372.getAndSet(false)) {
                        // V5.0.8901 — paced: requests that arrive inside the pace coalesce into the next save.
                        awaitCheckpointPace8901()
                        // Never Main: the verified atomic save cannot defer this ordered snapshot.
                        val startedAt8901 = System.currentTimeMillis()
                        try { saveCheckpoint8871() }
                        catch (_: Exception) { PipelineHealthCollector.labelInc("SETUP_CHECKPOINT_FAILED_8372") }
                        lastCheckpointAtMs8901 = System.currentTimeMillis()
                        lastCheckpointCostMs8901 = (lastCheckpointAtMs8901 - startedAt8901).coerceAtLeast(0L)
                        checkpointSaves8901.incrementAndGet()
                    }
                } finally {
                    checkpointRunning8372.set(false)
                    // A request between the final check and clearing running must not be lost.
                    if (checkpointRequested8372.get()) startCheckpointWorker8372()
                }
            }
        } catch (_: Exception) {
            checkpointRunning8372.set(false)
            PipelineHealthCollector.labelInc("SETUP_CHECKPOINT_SCHEDULE_FAILED_8372")
        }
    }

    // ── V5.0.8901 §ONE_SAVE_PER_PACE ──
    // deliverIndependent8871 requested a checkpoint for every forward outcome, and the worker saved back to back: each save
    // re-encodes every lane book, the 600 newest grades, the timing books and the episode sidecar (under this object's lock)
    // to apply at most [FORWARD_BATCH_8871] deliveries. 21 Nov 02:09 CPU sample (5.0.8899, fresh start, heap 54 %):
    // AatePlaybookCheckpoint8372 used 4.9 s of CPU in 30 s, LanePlaybookCheckpoint8372.save 4.0 s of it, while the
    // collector (HeapTaskDaemon) used 14.8 s. A save now starts at most once per [CHECKPOINT_PACE_MS_8901]; what arrives in
    // between waits in independentWaiting8871 (the producer already retains every unacknowledged delivery and re-delivers),
    // and a shutdown flush (persistNow7930) skips the wait. What a save writes, and its atomicity, are unchanged.
    // The pace is the last save's own cost times [COST_MULT_8901], capped at [CHECKPOINT_PACE_MS_8901] (Cortex7885's 8652
    // measured-cost pace): a save that takes 400 ms leaves 1.6 s free before the next; a save of a few ms waits a few ms.
    // superseded by V5.0.8966: 10_000L / 4L. 24 Nov 00:39 CPU sample (5.0.8965 era, 30 s, 51 s CPU across threads): the
    // collector (HeapTaskDaemon) used 10.9 s (21 %); the save thread 4.1 s, LanePlaybookCheckpoint8372.save 2.9 s of it, and
    // checkpoint8372's JSON build was 2.3 s of the 6.7 s of string / JSON / collection CPU the app spent anywhere (the largest
    // single allocator), re-encoding every lane book under this object's lock about every 7 s (a 724 ms save waited 2.9 s).
    // A save now uses at most ~5 % of its thread (19x its cost), a real book (a save of HEAVY_SAVE_MS_8966+) waits at least
    // MIN_HEAVY_PACE_MS_8966, at most 60 s; a shutdown flush still skips the wait and the producer still retains and
    // re-delivers every unacknowledged outcome, so nothing is lost by saving less often.
    internal const val CHECKPOINT_PACE_MS_8901 = 60_000L
    internal const val COST_MULT_8901 = 19L
    internal const val HEAVY_SAVE_MS_8966 = 100L
    internal const val MIN_HEAVY_PACE_MS_8966 = 30_000L
    // V5.0.9182 §A_SAVE_LONGER_THAN_ITS_PACE_KEEPS_ITS_5_PERCENT — 2 Dec 11:26 report (5.0.9181, 52 min, heap 100 % CRITICAL,
    //    GC blocking 2,626 thread-seconds in 3,104 s of uptime): playbookCheckpoint8901 saves=32 lastCostMs=56,527 — under the
    //    60 s ceiling a 56.5 s save started again 3.5 s after it ended, so the book was being re-encoded 94 % of the time on a
    //    heap already collecting most of each second. A save whose 19x pace is past [CHECKPOINT_PACE_MS_8901] now waits that
    //    pace, at most [HEAVY_CEILING_MS_9182]; every save of up to 3.2 s (19x <= 60 s) is paced exactly as before, a shutdown
    //    flush still skips the wait, and the producer still retains and re-delivers every unacknowledged outcome.
    internal const val HEAVY_CEILING_MS_9182 = 600_000L
    @Volatile private var lastCheckpointCostMs8901 = 0L
    /** The longest pace's worth of the producer's pass ([FORWARD_BATCH_8871] per second): a paced save drains what a pace brings. */
    internal const val SAVE_BATCH_8901 = FORWARD_BATCH_8871 * 60   // a pace's worth: 60 = CHECKPOINT_PACE_MS_8901 in seconds (8966; was 10)
    private const val PACE_SLICE_MS_8901 = 250L
    @Volatile private var lastCheckpointAtMs8901 = 0L
    @Volatile private var checkpointUrgent8901 = false
    private val checkpointSaves8901 = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * Pure (V5.0.8901): how long the next save waits after the last one ended at [lastAtMs] having cost [lastCostMs]: the cost
     * times [COST_MULT_8901], at most [CHECKPOINT_PACE_MS_8901]; 0 for the first, an urgent one, or after the clock moved back.
     */
    internal fun checkpointWaitMs8901(lastAtMs: Long, lastCostMs: Long, nowMs: Long, urgent: Boolean): Long {
        if (urgent || lastAtMs <= 0L || nowMs < lastAtMs) return 0L
        val cost = lastCostMs.coerceAtLeast(0L)
        val byCost = cost * COST_MULT_8901
        val gap = (if (cost >= HEAVY_SAVE_MS_8966) maxOf(byCost, MIN_HEAVY_PACE_MS_8966) else byCost)
            .coerceAtMost(if (byCost > CHECKPOINT_PACE_MS_8901) HEAVY_CEILING_MS_9182 else CHECKPOINT_PACE_MS_8901)   // V5.0.9182
        return (lastAtMs + gap - nowMs).coerceAtLeast(0L)
    }

    private fun awaitCheckpointPace8901() {
        while (true) {
            val wait = checkpointWaitMs8901(lastCheckpointAtMs8901, lastCheckpointCostMs8901, System.currentTimeMillis(), checkpointUrgent8901)
            if (wait <= 0L) break
            try { Thread.sleep(minOf(wait, PACE_SLICE_MS_8901)) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
        }
        checkpointUrgent8901 = false
    }

    /** V5.0.8901 — the brief: saves since start and the backlog waiting for the next one. */
    fun checkpointLine8901(): String =
        "playbookCheckpoint8901[saves=${checkpointSaves8901.get()} lastCostMs=$lastCheckpointCostMs8901 waiting=${independentWaiting8871.size} " +
            "rule=next save waits ${COST_MULT_8901}x the last save's cost (a save of ${HEAVY_SAVE_MS_8966}ms+ at least ${MIN_HEAVY_PACE_MS_8966 / 1000}s), at most ${CHECKPOINT_PACE_MS_8901 / 1000}s, a save past that pace at most ${HEAVY_CEILING_MS_9182 / 1000}s (9182); a shutdown flush never waits (8966)]"

    @Volatile private var lastSavedBookRevision9651 = -1L

    /** V5.0.9687 / V5.0.9688 — evict retained lane JSON strings and pass memo on hard memory-pressure trims without touching durable learning records. */
    fun trimCachedJson9687(): Int = synchronized(this) {
        val freed = cachedBookLaneJson9656.size + cachedTimingLaneJson9656.size + passMemo9688.size
        cachedBookLaneJson9656.clear(); cachedBookLaneRev9656.clear()
        cachedTimingLaneJson9656.clear(); cachedTimingLaneRev9656.clear()
        passMemo9688.clear()
        freed
    }

    /** One ordered batch: selected setup contributions and their receipts survive or roll back together. */
    private fun saveCheckpoint8871() {
        var committed = false
        var receipts: Map<String, String> = emptyMap()
        var savedRev9651 = -1L
        val urgent9651 = checkpointUrgent8901
        checkpoints8372.saveLazy9684 {
            // Do not reserve an unbounded second job queue; the producer already retains every unacknowledged value.
            val batch = if (independentReady8871.isEmpty())
                independentWaiting8871.entries.sortedBy { it.value.atMs }.take(SAVE_BATCH_8901) else emptyList()
            for ((receipt, d) in batch) {
                if (independentReady8871.containsKey(receipt)) continue
                val saved = LearningPersistence.load(receipt)
                if (LearningPersistence.readFailed8086(receipt)) continue
                if (saved != null) { independentWaiting8871.remove(receipt, d); continue }
                val disposition = applyIndependent8871(d) ?: continue
                val rbuf = StringBuilder(d.id.length + d.deliveryId.length + disposition.length + 48)
                rbuf.append("{\"id\":"); SnapshotEncoding9310.quote(rbuf, d.id)
                rbuf.append(",\"deliveryId\":"); SnapshotEncoding9310.quote(rbuf, d.deliveryId)
                rbuf.append(",\"disposition\":"); SnapshotEncoding9310.quote(rbuf, disposition)
                rbuf.append('}')
                independentReady8871[receipt] = rbuf.toString()
            }
            receipts = independentReady8871.toMap()
            val curRev = bookRevision8077.get()
            // V5.0.9651 — skip full-book JSON rebuild when no book mutation happened since the last committed checkpoint.
            // V5.0.9698 — "nothing changed" covers every section of the checkpoint. A captured setup moves only the pending and episode
            // sections, not the book revision, so it was never written until some later grade: a restart lost the capture.
            val sectionsClean9698 = pendingRev9690.get() == savedPendingRev9690 && episodesRev9690.get() == savedEpisodesRev9690 &&
                booksMetaRev9690.get() == savedBooksMetaRev9690
            val skipBooks = !urgent9651 && sectionsClean9698 && curRev == lastSavedBookRevision9651 && lastSavedBookRevision9651 >= 0L
            if (skipBooks) {
                if (receipts.isEmpty()) return@saveLazy9684
                savedRev9651 = curRev
                if (LearningPersistence.saveTogetherVerified8386(receipts)) {
                    lastSavedBookRevision9651 = savedRev9651
                    for ((receipt, value) in receipts) {
                        independentReady8871.remove(receipt, value)
                        independentWaiting8871.remove(receipt)
                    }
                    committed = true
                    PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_DURABLE_BATCH_8871")
                } else PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_COMMIT_RETRY_8871")
                return@saveLazy9684
            }
            savedRev9651 = curRev
            if (checkpointLazy9684(receipts)) {
                lastSavedBookRevision9651 = savedRev9651
                for ((receipt, value) in receipts) {
                    independentReady8871.remove(receipt, value)
                    independentWaiting8871.remove(receipt)
                }
                committed = receipts.isNotEmpty()
                if (receipts.isNotEmpty()) PipelineHealthCollector.labelInc("SETUP_INDEPENDENT_DURABLE_BATCH_8871")
            } else PipelineHealthCollector.labelInc(if (receipts.isEmpty()) "SETUP_CHECKPOINT_FAILED_8372" else "SETUP_INDEPENDENT_COMMIT_RETRY_8871")
        }
        // A failed store leaves the producer owning the value. Its next delivery retries without a busy worker loop.
        if (committed && independentWaiting8871.isNotEmpty()) checkpointRequested8372.set(true)
    }

    @Volatile private var lastBooksLength9310 = 0
    @Volatile private var lastEpisodesLength9310 = 0

    private val pendingRev9690 = AtomicLong(1L)
    @Volatile private var savedPendingRev9690 = 0L
    private val episodesRev9690 = AtomicLong(1L)
    @Volatile private var savedEpisodesRev9690 = 0L
    private val booksMetaRev9690 = AtomicLong(1L)
    @Volatile private var savedBooksMetaRev9690 = 0L

    /** V5.0.9684 / V5.0.9690 — freeze immutable dirty values under the monitor, then stream one dirty JSON blob at a time via saveTogetherLazy9669. */
    private fun checkpointLazy9684(receipts: Map<String, String>): Boolean {
        return try {
            var capturedBookRevs: HashMap<String, Long>? = null
            var capturedTimingRevs: HashMap<String, Long>? = null
            var saveBooks9690 = false
            var saveEpisodes9690 = false
            var savePending9690 = false
            var snapBooksMetaRev = 0L
            var snapEpisodesRev = 0L
            var snapPendingRev = 0L
            val image = synchronized(this) {
                if (!loaded) null else {
                    snapBooksMetaRev = booksMetaRev9690.get()
                    snapEpisodesRev = episodesRev9690.get()
                    snapPendingRev = pendingRev9690.get()
                    saveEpisodes9690 = snapEpisodesRev != savedEpisodesRev9690
                    savePending9690 = snapPendingRev != savedPendingRev9690
                    val dirtyBooks = HashMap<String, Map<String, CortexLedger7885.Stat>>()
                    val dirtyBookRevs = HashMap<String, Long>()
                    val cleanBooks = HashMap<String, String>(cachedBookLaneJson9656.size)
                    books.forEach { (lane, b) ->
                        val rev = bookLaneRev9656[lane] ?: 0L
                        val cached = cachedBookLaneJson9656[lane]
                        if (cached != null && cachedBookLaneRev9656[lane] == rev) cleanBooks[lane] = cached
                        else {
                            dirtyBooks[lane] = b.stats.mapValues { (_, stat) -> stat.detached8386() }
                            dirtyBookRevs[lane] = rev
                        }
                    }
                    val dirtyTiming = HashMap<String, Map<String, CortexLedger7885.Stat>>()
                    val dirtyTimingRevs = HashMap<String, Long>()
                    val cleanTiming = HashMap<String, String>(cachedTimingLaneJson9656.size)
                    timingBooks8094.forEach { (lane, stats) ->
                        val rev = timingLaneRev9656[lane] ?: 0L
                        val cached = cachedTimingLaneJson9656[lane]
                        if (cached != null && cachedTimingLaneRev9656[lane] == rev) cleanTiming[lane] = cached
                        else {
                            dirtyTiming[lane] = stats.mapValues { (_, stat) -> stat.detached8386() }
                            dirtyTimingRevs[lane] = rev
                        }
                    }
                    saveBooks9690 = dirtyBookRevs.isNotEmpty() || dirtyTimingRevs.isNotEmpty() || snapBooksMetaRev != savedBooksMetaRev9690
                    capturedBookRevs = dirtyBookRevs
                    capturedTimingRevs = dirtyTimingRevs
                    PlaybookCheckpointImage9310(
                        dirtyBooks,
                        if (saveBooks9690) graded7997.map { (key, g) -> PlaybookCheckpointImage9310.Grade(key, g.lane, g.atMs,
                            g.net, g.gross, g.stamps.toMap()) } else emptyList(),
                        dirtyTiming,
                        if (saveBooks9690) outcomeForward8084.map { (key, a) -> synchronized(a) {
                            PlaybookCheckpointImage9310.Outcome(key, a[0], a[1], a.getOrElse(2) { -1.0 })
                        } } else emptyList(),
                        if (saveEpisodes9690) episodes8372.frozenSnapshot9310(System.currentTimeMillis())
                        else LaneSetupEpisodes8372.EMPTY_SNAPSHOT_9690,
                        if (savePending9690) pending.entries.take(3_000).map { it.key to it.value } else emptyList(),
                        cleanBooks,
                        cleanTiming,
                    )
                }
            } ?: return false
            val encodedBooks = if (saveBooks9690) image.encodedDirtyBookLanes9656() else emptyMap()
            val encodedTiming = if (saveBooks9690) image.encodedDirtyTimingLanes9656() else emptyMap()
            val keys = ArrayList<String>(3 + receipts.size).apply {
                if (saveBooks9690) add(BOOKS_KEY_7947)
                if (savePending9690) add(PENDING_KEY_7920)
                if (saveEpisodes9690) add(EPISODES_KEY_8372)
                addAll(receipts.keys)
            }
            if (keys.isEmpty()) return true
            val saved = LearningPersistence.saveTogetherLazy9669(keys) { key ->
                when (key) {
                    BOOKS_KEY_7947 -> image.booksText(TIMING_KEY_8094, CortexLedger7885.sizeHint9028(lastBooksLength9310, 0), encodedBooks, encodedTiming)
                        .also { lastBooksLength9310 = it.length }
                    PENDING_KEY_7920 -> image.pendingText()
                    EPISODES_KEY_8372 -> image.episodesText(CortexLedger7885.sizeHint9028(lastEpisodesLength9310, 0))
                        .also { lastEpisodesLength9310 = it.length }
                    else -> receipts[key]
                }
            }
            if (!saved) return false
            val br = capturedBookRevs; val tr = capturedTimingRevs
            val dropLaneJsonCache = try {
                val p9688 = com.lifecyclebot.engine.MemoryGuard7977.pressure8144().name
                p9688 == "HARD" || p9688 == "CRITICAL"
            } catch (_: Throwable) { false }
            synchronized(this) {
                if (saveBooks9690) savedBooksMetaRev9690 = snapBooksMetaRev
                if (saveEpisodes9690) savedEpisodesRev9690 = snapEpisodesRev
                if (savePending9690) savedPendingRev9690 = snapPendingRev
                if (dropLaneJsonCache) {
                    cachedBookLaneJson9656.clear(); cachedBookLaneRev9656.clear()
                    cachedTimingLaneJson9656.clear(); cachedTimingLaneRev9656.clear()
                } else if ((br != null && br.isNotEmpty()) || (tr != null && tr.isNotEmpty())) {
                    br?.forEach { (lane, rev) ->
                        val json = encodedBooks[lane]
                        if (json != null && (cachedBookLaneRev9656[lane] ?: -1L) < rev) {
                            cachedBookLaneJson9656[lane] = json
                            cachedBookLaneRev9656[lane] = rev
                        }
                    }
                    tr?.forEach { (lane, rev) ->
                        val json = encodedTiming[lane]
                        if (json != null && (cachedTimingLaneRev9656[lane] ?: -1L) < rev) {
                            cachedTimingLaneJson9656[lane] = json
                            cachedTimingLaneRev9656[lane] = rev
                        }
                    }
                }
            }
            true
        } catch (_: Throwable) { false }
    }

    // Process counters only. A cached classification need not increment count8084.
    internal fun activityForAudit(): PlaybookActivity? = PlaybookActivity.read(outcomeCounts8084)

    // A report used to block evaluation across every lane, including sorting, formatting
    // and the governor summary. Capture one coherent record at a time. Never retain a live Stat.
    private fun statusRow(lane: String, id: String): PlaybookStatusRow = synchronized(this) {
        val st = statRaw8187(lane, id)
        val exec = stat(lane, id)
        val measured = st?.takeUnless { it.n < 1.0 }
        val auth = setupAuthority8291(lane, id, exec)
        val labelAuth = setupFraction7955(exec)
        PlaybookStatusRow(
            id, if (measured != null) expected(lane, id) else priorOf(lane, id),
            measured?.n?.toInt(),
            measured?.mean(),
            measured?.takeIf { it.suspect8187() }?.rawMean8187(),
            if (measured != null && exec !== st) exec?.mean() else null,
            auth, labelAuth, hiveNote8291(lane, id)
        )
    }

    fun statusLine(): String {
        ensureLoaded()
        val sheet8323 = try { LaneCheatSheet8323.statusLines8323() } catch (_: Throwable) { "cheatSheet8323[unavailable]" }  // V5.0.8323 — outside the lock
        val lanes = MENU.keys.joinToString("\n") { lane ->
            val tags = tagged.entries.filter { it.key.startsWith("$lane|") }.sortedByDescending { it.value.get() }
                .joinToString(",") { "${it.key.substringAfter('|')}=${it.value.get()}" }.ifBlank { "-" } +
                " alsoFired{" + firedCount.entries.filter { it.key.startsWith("$lane|") }.sortedByDescending { it.value.get() }.take(8)
                    .joinToString(",") { "${it.key.substringAfter('|')}=${it.value.get()}" }.ifBlank { "-" } + "}"
            val rec = (menuIds(lane) + NO_TRIGGER).joinToString(" ") { id ->
                statusRow(lane, id).render()
            }
            val oc = outcomeCounts8084.entries.filter { it.key.startsWith("$lane|") }.sortedByDescending { it.value.get() }
                .joinToString(",") { "${it.key.substringAfter('|')}=${it.value.get()}" }.ifBlank { "-" }
            val miss = missingCounts8084.entries.filter { it.key.startsWith("$lane|") }.sortedByDescending { it.value.get() }.take(5)
                .joinToString(",") { "${it.key.substringAfter('|')}=${it.value.get()}" }.ifBlank { "-" }
            val fwd = outcomeForward8084.entries.filter { it.key.startsWith("$lane|") }
                .joinToString(",") { (k, tally) ->
                    val a = synchronized(tally) { tally.copyOf() }
                    "${k.substringAfter('|')} n${a[0].toInt()} ${outcomeMean8187(a)}"
                }.ifBlank { "-" }
            val env8383 = envelopeCounts8383.entries.filter { it.key.startsWith("$lane|") }.sortedByDescending { it.value.get() }
                .joinToString(",") { "${it.key.substringAfter('|')}=${it.value.get()}" }.ifBlank { "-" }
            "      $lane tagged{$tags} record: $rec\n        8084 outcomes{$oc} missing{$miss} forward-by-outcome{$fwd}" +
                "\n        8383 outsideEnvelope{$env8383} retiredSkipped=${retiredSkips8383[lane]?.get() ?: 0L} retired=${RETIRED_8383[lane].orEmpty().size} menu8384=${menuIds(lane).size} sharedTools=${isEnsemble8384(lane)}"
        }
        return "rule=live needs a lane setup (NO_TRIGGER refused unless proven positive) · proven-losing setups refused · measured setups expected to lose refused (7948) · setup auth>=0.5 admits over a smaller cell (7955) · paper never refused\n" +
            "      refusals: ${refusals.entries.sortedByDescending { it.value.get() }.take(10).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}\n" +
            "      ${try { LaneRealisedGovernor8295.statusLine8295(MENU.keys, System.currentTimeMillis()) { l -> Cortex7885.laneRealised8295(l) } } catch (_: Throwable) { "realised8295[unavailable]" }}\n" +
            sheet8323.lines().joinToString("\n") { "      $it" } + "\n" + lanes
    }

    fun namedSetup8392(setup: String?): Boolean = !setup.isNullOrBlank() && setup.trim().uppercase() !in setOf(
        "NO_TRIGGER", "NONE", "UNK", "UNKNOWN", "NULL", "DATA_INCOMPLETE", "MATCHES_UNRANKABLE", "CLASSIFIER_ERROR")
}
