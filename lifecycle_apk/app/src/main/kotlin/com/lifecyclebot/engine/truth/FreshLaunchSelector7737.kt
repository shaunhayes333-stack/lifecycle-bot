package com.lifecyclebot.engine.truth

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7737 §THE_RIGHT_LAUNCH_IN_THE_RIGHT_PHASE.
 *
 * Operator: "I still want it to hit fresh launches but it needs to be grabbing
 * the right tokens with the right metrics. tokens that are in the right phase
 * to grab a quick 50-100% profit."
 *
 * 5.0.7736 at 2972 s: live N=32, PF 0.50. The largest loss, 5F8gGB (pump.fun,
 * $32k, MOONSHOT), was bought and sold 72 seconds later at -49% through a
 * catastrophic stop. Over the same session the forward labeler measured
 * PROJECT_SNIPER candidates at +110.6% net an hour later with 40% runners and
 * SHITCOIN at +41% with 23%: fresh launches do run; the bot was buying the
 * wrong ones and not banking the ones that ran.
 *
 * WHAT A FRESH LAUNCH IS HERE. A token whose canonical birth (create event,
 * metadata creation or first pool, CanonicalTokenBirthTime7440) is under
 * [FRESH_MAX_AGE_MS_7737] old. Watchlist age is never birth age.
 *
 * THE SETUP. Each fresh launch is read into a signature from the launch-phase
 * authority's own tape (LaunchPhaseAuthority7401, no network):
 *
 *     phase | flow | concentration | multiple-from-create
 *
 * THE OUTCOME IT IS MEASURED ON. Not the 60-minute mark: a launch that prints
 * +60% at minute eight and is -50% at minute sixty was a winner for a quick
 * take and a loser for a hold. Every fresh launch FinalDecisionGate rules on,
 * admitted or refused, is followed for an hour and booked by FIRST TOUCH:
 * TP_FIRST (+[TP_PCT_7737]% gross before -[STOP_PCT_7737]%), STOP_FIRST (the
 * reverse) or NEITHER (the 60-minute net). One booking per mint per hour.
 *
 * THE DECISION (live only; paper buys everything so the table keeps filling).
 *   - Structural refusals, the shapes the 72-second stop came from: the dev
 *     selling, a 5-minute cascade, a sell-dominant tape, a one-wallet pump, a
 *     buy at three times the create price or more. Each is lifted by its own
 *     cell when that cell proves it is wrong (n >= [OVERTURN_MIN_N_7737],
 *     TP_FIRST >= 30% and above STOP_FIRST): pivot, never permanent.
 *   - A learned refusal: a setup cell with n >= [LEARNED_MIN_N_7737] that hits
 *     its stop first at least 45% of the time and half again as often as it
 *     hits +50% is refused. Below that the setup is admitted and learned
 *     (learn before tighten).
 *
 * THE EXIT. A live position whose entry was a fresh launch banks 60% at +50%
 * and half the rest at +100% (Executor.checkProfitLock); the remainder rides
 * the ordinary trail.
 */
object FreshLaunchSelector7737 {
    private const val FRESH_MAX_AGE_MS_7737 = 30L * 60_000L
    internal const val TP_PCT_7737 = 50.0
    internal const val STOP_PCT_7737 = 30.0
    private const val QUICK_TAKE_FIRST_FRACTION_7737 = 0.60
    private const val QUICK_TAKE_SECOND_FRACTION_7737 = 0.50
    private const val QUICK_TAKE_SECOND_PCT_7737 = 100.0
    const val QUICK_TAKE_FULL_WIN_PCT_8044 = 100.0
    private val TailBag8034Fraction8044: Double get() = com.lifecyclebot.engine.TailBag8034.TAIL_FRACTION
    private const val LEARNED_MIN_N_7737 = 20
    private const val OVERTURN_MIN_N_7737 = 30
    private const val EARLY_OVERTURN_N_7925 = 15
    internal const val HORIZON_MS_7737 = 60L * 60_000L
    internal const val LOST_GRACE_MS_7737 = 10L * 60_000L
    internal const val MARK_MAX_GAP_MS_7737 = 120_000L
    private const val MAX_PENDING_7737 = 3_000
    // Superseded by 9308: the old 300-cell eviction could selectively erase
    // incomplete cohorts. Every combination of the finite setup vocabulary fits.
    private val flowKeys9308 = setOf("FLOW_NONE", "FLOW_SELL", "FLOW_STRONG", "FLOW_OK", "FLOW_WEAK")
    private val concentrationKeys9308 = setOf("CONC_NA", "CONC_EARLY", "CONC_ONE", "CONC_HIGH", "CONC_BROAD")
    private val multipleKeys9308 = setOf("MX_NA", "MX_LT1_5", "MX_1_5_3", "MX_GE3")
    private val phaseKeys9308 = LaunchPhaseAuthority7401.Phase.values().map { it.name }.toSet()
    internal val cellCapacity9308 = phaseKeys9308.size * flowKeys9308.size * concentrationKeys9308.size * multipleKeys9308.size
    internal fun validCellKey9308(key: String): Boolean {
        val parts = key.split('|')
        return parts.size == 4 && parts[0] in phaseKeys9308 && parts[1] in flowKeys9308 &&
            parts[2] in concentrationKeys9308 && parts[3] in multipleKeys9308
    }
    private const val PREFS_7737 = "fresh_launch_selector_7737"
    /** V5.0.7867 — cells re-keyed: concentration and phase now exclude the creator's own buys. */
    internal const val CELLS_KEY_7867 = "cells_7867"
    // Superseded by 9308 for authority. Preserve the original bytes: its untimed
    // first touches and omitted NEITHER returns cannot be reconstructed as this book.
    internal const val CELLS_KEY_9308 = "cells_9308"
    @Volatile private var legacyCells9308 = 0
    @Volatile private var restoreBlocked9308 = false

    data class Setup(val key: String, val structuralRefusal: String?, val ageMs: Long, val detail: String)

    /**
     * One setup cell. Units: counts, summed terminal net for the large ladder,
     * and summed modeled gross for every small-ladder outcome. Missing coverage
     * stays separate from the outcome totals and cannot manufacture either sign.
     * V5.0.7742 — a second ladder, +50% before -[STOP15_PCT_7742]%, is measured on
     * the same observations (n15/tp15/stop15): the lane floors stop live
     * positions at -10..-15%, so a -30% ladder does not describe the trade the
     * bot actually takes. Rows written before 7742 decode with an empty ladder.
     */
    class Cell {
        var n = 0; var tpFirst = 0; var stopFirst = 0; var neither = 0; var sumNeitherNet = 0.0; var lost = 0
        var n15 = 0; var tp15 = 0; var stop15 = 0
        var neither15 = 0; var sumGross15 = 0.0; var started9308 = 0; var lost15 = 0
        var current9308 = true
            private set

        fun encode(): String = if (current9308)
            "9308,$n,$tpFirst,$stopFirst,$neither,$sumNeitherNet,$lost,$n15,$tp15,$stop15,$neither15,$sumGross15,$started9308,$lost15"
            else "$n,$tpFirst,$stopFirst,$neither,$sumNeitherNet,$lost,$n15,$tp15,$stop15"

        /** Parse atomically. An invalid row is never a partly loaded or all-zero success. */
        fun decode(s: String): Boolean {
            val raw = s.split(',')
            val current = raw.size == 14 && raw[0] == "9308"
            val f = if (current) raw.drop(1) else raw
            if (!current && f.size != 6 && f.size != 9) return false
            fun count(i: Int): Int? = f.getOrNull(i)?.toIntOrNull()?.takeIf { it >= 0 }
            val n0 = count(0) ?: return false; val tp0 = count(1) ?: return false; val stop0 = count(2) ?: return false
            val neither0 = count(3) ?: return false; val net0 = f[4].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false
            val lost0 = count(5) ?: return false
            val n150 = if (f.size >= 9) count(6) ?: return false else 0
            val tp150 = if (f.size >= 9) count(7) ?: return false else 0
            val stop150 = if (f.size >= 9) count(8) ?: return false else 0
            val neither150 = if (current) count(9) ?: return false else n150 - tp150 - stop150
            val gross0 = if (current) f[10].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false else 0.0
            val started0 = if (current) count(11) ?: return false else maxOf(n0.toLong() + lost0, n150.toLong()).takeIf { it <= Int.MAX_VALUE }?.toInt() ?: return false
            val lost150 = if (current) count(12) ?: return false else 0
            return restoreValues9315(current, n0, tp0, stop0, neither0, net0, lost0,
                n150, tp150, stop150, neither150, gross0, started0, lost150)
        }

        private fun restoreValues9315(current: Boolean, n0: Int, tp0: Int, stop0: Int,
            neither0: Int, net0: Double, lost0: Int, n150: Int, tp150: Int, stop150: Int,
            neither150: Int, gross0: Double, started0: Int, lost150: Int): Boolean {
            if (n0 < 0 || tp0 < 0 || stop0 < 0 || neither0 < 0 || lost0 < 0 ||
                n150 < 0 || tp150 < 0 || stop150 < 0 || neither150 < 0 || started0 < 0 || lost150 < 0 ||
                !net0.isFinite() || !gross0.isFinite()) return false
            if (tp0.toLong() + stop0 + neither0 != n0.toLong()) return false
            if (tp150.toLong() + stop150 > n150.toLong()) return false
            if (tp150.toLong() + stop150 + neither150 != n150.toLong() ||
                started0.toLong() < n0.toLong() + lost0 || started0.toLong() < n150.toLong() + lost150) return false
            val fixedGross = tp150 * TP_PCT_7737 - stop150 * STOP15_PCT_7742
            if (n150 == 0 && gross0 != 0.0 || neither0 == 0 && net0 != 0.0 ||
                current && (n150 < n0 || gross0 < -STOP15_PCT_7742 * n150 || gross0 > TP_PCT_7737 * n150 ||
                    gross0 < fixedGross - 100.0 * neither150 || neither150 == 0 && gross0 != fixedGross)) return false
            n = n0; tpFirst = tp0; stopFirst = stop0; neither = neither0; sumNeitherNet = net0; lost = lost0
            n15 = n150; tp15 = tp150; stop15 = stop150; neither15 = neither150; sumGross15 = gross0
            started9308 = started0; lost15 = lost150; current9308 = current
            return true
        }

        /** Same validated detached state as the historical text round trip, without temporary text.
         * The owner calls this under its existing cell monitor. Invalid state keeps the historical
         * fresh-zero result; legacy fields still use the decoder's original normalization. */
        internal fun detachedSnapshot9315(): Cell {
            val copy = Cell()
            val legacyStarted = maxOf(n.toLong() + lost, n15.toLong())
            if (!current9308 && legacyStarted > Int.MAX_VALUE) return copy
            copy.restoreValues9315(current9308, n, tpFirst, stopFirst, neither, sumNeitherNet, lost,
                n15, tp15, stop15, if (current9308) neither15 else n15 - tp15 - stop15,
                if (current9308) sumGross15 else 0.0,
                if (current9308) started9308 else legacyStarted.toInt(), if (current9308) lost15 else 0)
            return copy
        }

        val tpRate: Double get() = if (n > 0) tpFirst.toDouble() / n else 0.0
        val stopRate: Double get() = if (n > 0) stopFirst.toDouble() / n else 0.0
        val unknown30: Int get() = (maxOf(started9308.toLong(), n.toLong() + lost) - n).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val unknown15: Int get() = (maxOf(started9308.toLong(), n15.toLong() + lost15) - n15).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        /** Completed modeled gross outcomes. NEITHER contributes its observed terminal return. Costs are subtracted once by the consumer. */
        val ev15Pct: Double get() = if (current9308 && n15 > 0) sumGross15 / n15 else Double.NaN
        /** A bound, not an imputed loss: every unresolved nonleveraged holding could lose its whole entry value. */
        val ev15LowerPct9308: Double get() {
            val total = n15.toLong() + unknown15
            return if (current9308 && total > 0) (sumGross15 - 100.0 * unknown15) / total else Double.NaN
        }
        // A missing path has no observed upper return; it cannot prove that the setup loses.
        val ev15UpperPct9308: Double get() = if (unknown15 > 0) Double.POSITIVE_INFINITY else ev15Pct
        fun sizingEv15Pct9308(costPct: Double): Double = if (unknown15 == 0) ev15Pct else
            ev15LowerPct9308.takeIf { costPct.isFinite() && costPct >= 0.0 && it > costPct } ?: Double.NaN

        /** Pending identities are not persisted by this owner. Preserve their missing coverage after restart. */
        fun recoverUnfinished9308() {
            lost = unknown30
            lost15 = unknown15
        }
    }

    private class Obs(val mint: String, val key: String, val admitted: Boolean, val entryPrice: Double, val costPct: Double,
                      val atMs: Long, val cell: Cell) {
        val path = FreshLaunchPath9308(mint, entryPrice, atMs)
    }

    internal const val STOP15_PCT_7742 = 15.0
    private const val LAUNCH_PLAN_MIN_N_7742 = 20

    private val cells = ConcurrentHashMap<String, Cell>()
    private val pending = ConcurrentHashMap<String, Obs>()          // key = mint
    private val lastObservedAt = ConcurrentHashMap<String, Long>()
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var lastPersistMs = 0L
    private val observed = AtomicLong(0)
    private val bookedTp = AtomicLong(0)
    private val bookedStop = AtomicLong(0)
    private val bookedNeither = AtomicLong(0)
    private val lostCount = AtomicLong(0)
    private val refusedStructural = AtomicLong(0)
    private val refusedLearned = AtomicLong(0)
    private val overturned = AtomicLong(0)
    private val admittedFresh = AtomicLong(0)

    @Synchronized
    fun attach(context: Context) {
        if (prefs != null) return
        val p = try { context.applicationContext.getSharedPreferences(PREFS_7737, Context.MODE_PRIVATE) } catch (_: Throwable) { return }
        prefs = p
        try {
            // Retained for inspection only, never silently promoted to corrected proof.
            legacyCells9308 = p.getString(CELLS_KEY_7867, null)?.split(';')?.count { it.isNotBlank() } ?: 0
            val raw = p.getString(CELLS_KEY_9308, null) ?: return
            val restored = LinkedHashMap<String, Cell>()
            for (row in raw.split(';').filter { it.isNotBlank() }) {
                val sep = row.lastIndexOf('=')
                val c = Cell()
                if (sep <= 0 || !validCellKey9308(row.substring(0, sep)) || !c.decode(row.substring(sep + 1)) || !c.current9308 ||
                    restored.size >= cellCapacity9308 || restored.put(row.substring(0, sep), c) != null) {
                    restoreBlocked9308 = true
                    return // Keep the unreadable source intact; do not overwrite it with a partial restore.
                }
                c.recoverUnfinished9308()
            }
            cells.putAll(restored)
        } catch (_: Throwable) { restoreBlocked9308 = true }
    }

    private fun persist(force: Boolean = false) {
        val p = prefs ?: return
        if (restoreBlocked9308) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistMs < 60_000L) return
        lastPersistMs = now
        try {
            p.edit().putString(CELLS_KEY_9308, cells.entries.joinToString(";") { (k, c) -> "$k=${synchronized(c) { c.encode() }}" }).apply()
        } catch (_: Throwable) {}
    }

    // ── setup (pure over the token state and the launch authority) ──

    fun flowBucket(buyTx: Int, sellTx: Int, buyShare: Double, buyers: Int, accel: Boolean): String = when {
        buyTx + sellTx == 0 -> "FLOW_NONE"
        sellTx >= 3 && sellTx > buyTx -> "FLOW_SELL"
        buyShare >= 65.0 && buyers >= 4 && accel -> "FLOW_STRONG"
        buyShare >= 55.0 -> "FLOW_OK"
        else -> "FLOW_WEAK"
    }

    fun concentrationBucket(largestBuyerPct: Double, buyers: Int): String = when {
        buyers <= 0 || !largestBuyerPct.isFinite() || largestBuyerPct <= 0.0 || largestBuyerPct > 100.0 -> "CONC_NA"
        // V5.0.7925 — one crowd buyer is 100% of the crowd by arithmetic: that is a
        // launch seconds old, not a one-wallet pump (5.0.7914: 63 refusals while the
        // selector's own best cell, PRE_IGNITION|FLOW_OK|CONC_ONE, ran ev15 +26%).
        buyers == 1 -> "CONC_EARLY"
        largestBuyerPct >= 60.0 && buyers < 4 -> "CONC_ONE"
        largestBuyerPct >= 40.0 -> "CONC_HIGH"
        else -> "CONC_BROAD"
    }

    private fun multipleBucket(multiple: Double?): String = when {
        multiple == null || !multiple.isFinite() -> "MX_NA"
        multiple < 1.5 -> "MX_LT1_5"
        multiple < 3.0 -> "MX_1_5_3"
        else -> "MX_GE3"
    }

    /** Pure: the structural refusal for one setup's raw facts, or null. */
    fun structuralRefusal(devSellTx: Int, chg5mPct: Double, flow: String, conc: String, multiple: Double?): String? = when {
        // V5.0.7968 — dev selling is not a refusal (devs sell to side wallets); devSellTx stays a recorded fact.
        chg5mPct.isFinite() && chg5mPct <= -18.0 -> "FIVE_MINUTE_CASCADE"
        flow == "FLOW_SELL" -> "SELL_DOMINANT_TAPE"
        conc == "CONC_ONE" -> "ONE_WALLET_PUMP"
        multiple != null && multiple.isFinite() && multiple >= 3.0 -> "CHASING_3X_FROM_CREATE"
        else -> null
    }

    private fun setupFor(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Setup? {
        // V5.0.7738 — a launch whose birth has not hydrated yet is still judged.
        // V5.0.7767 — through the one launch-age rule (CanonicalTokenBirthTime7440).
        val age = try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) } catch (_: Throwable) { null } ?: return null
        if (age > FRESH_MAX_AGE_MS_7737) return null
        val lp = try { LaunchPhaseAuthority7401.snapshot(ts, nowMs) } catch (_: Throwable) { null } ?: return null
        val flow = flowBucket(lp.buyTx60s, lp.sellTx60s, lp.buySharePct, lp.distinctBuyers60s, lp.accelerationRising)
        val conc = concentrationBucket(lp.largestBuyerSharePct60s, lp.distinctBuyers60s)
        val mult = multipleBucket(lp.createMultiple)
        // Unknown stays unknown. NaN does not assert a flat five-minute market.
        val chg5m = ts.lastPriceChange5m
        val key = "${lp.phase.name}|$flow|$conc|$mult"
        val refusal = structureStands9245(structuralRefusal(lp.devSellTx60s, chg5m, flow, conc, lp.createMultiple), armedFire9245(ts.mint, nowMs))
        return Setup(key, refusal, age, lp.reason)
    }

    // ── V5.0.9245 §AN_ARMED_FIRE_IS_NOT_A_CHASE ─────────────────────────────────────────────────────────────────────
    // Owner, 4 Dec 09:06 on 5.0.9244: "still blocks everything". launchFires9025 STOPPED:STRUCTURAL_RISK_8136=35 (the largest
    // stop of the armed fires), RUNNER_HUNTER_9230 picks REFUSE:STRUCTURAL_RISK_8136=6 + FDG 3; the 3 Dec reports name the
    // structure inside each fire's refusal: CHASING_3X_FROM_CREATE, SELL_DOMINANT_TAPE, ONE_WALLET_PUMP. An armed fire (the
    // launch-age head, the proven launch rule, a runner-hunter pick) is graded on every launch at its trigger, those three
    // shapes included. Walk-forward runner picks (5 Brisbane days, 20 s fill, the live trail, net of 3 %): at 3x+ from
    // create n508 +15.3 % +/- 4.8 (50 ran +100 %) against n175 +16.0 % +/- 8.2 under it — the chase test refuses the record
    // the fire was armed on. Sell-dominant last minute n192 +9.3 % +/- 8.2 (not proven either way) and the one-wallet shape
    // (no wallet split on the 10 s bars) are not shown to pay, so they still refuse. Outside a live fire nothing changes.
    internal const val CHASE_9245 = "CHASING_3X_FROM_CREATE"
    private val chaseAnswered9245 = AtomicLong(0)

    /** Is [mint] inside a live armed fire's window (launch-age head, proven launch rule, runner-hunter pick)? */
    internal fun armedFire9245(mint: String, nowMs: Long): Boolean = try {
        LaunchAge9073.firing9219(mint, nowMs) || LaunchSniper8748.firing9220(mint, nowMs) || RunnerHunter9230.earnedFire9727(mint, nowMs)
    } catch (_: Throwable) { false }

    /** Pure: the structural refusal that stands — the chase test stands aside inside an armed fire's window. */
    internal fun structureStands9245(refusal: String?, armedFire: Boolean): String? {
        if (refusal == CHASE_9245 && armedFire) { chaseAnswered9245.incrementAndGet(); return null }
        return refusal
    }

    fun chaseLine9245(): String = "armedFireChase9245[answeredReads=${chaseAnswered9245.get()} refusedStructural=${refusedStructural.get()} " +
        "rule=a live armed fire (launch-age head / launch rule / runner pick) is not refused as CHASING_3X_FROM_CREATE; SELL_DOMINANT_TAPE and ONE_WALLET_PUMP still refuse]"

    /**
     * Pure: the watchlist age of a token with no resolved birth that came from
     * a launch feed (pump.fun, PumpPortal, a new Raydium pool) under $300k, or
     * null. Watchlist age is never older than birth age, so a token this
     * returns null for may still be fresh, and one it times is at least that old.
     */
    fun unresolvedLaunchAgeMs7738(source: String, addedToWatchlistAt: Long, mcapUsd: Double, nowMs: Long): Long? {
        if (addedToWatchlistAt <= 0L) return null
        val src = source.uppercase()
        val launchFeed = src.contains("PUMP") || src.contains("NEW_POOL")
        if (!launchFeed) return null
        if (mcapUsd.isFinite() && mcapUsd >= 300_000.0) return null
        return (nowMs - addedToWatchlistAt).coerceAtLeast(0L)
    }

    private fun cellSnapshot(key: String): Cell? {
        if (restoreBlocked9308) return null
        val c = cells[key] ?: return null
        return synchronized(c) { c.detachedSnapshot9315() }
    }

    /** Pure: does a measured cell overturn a structural refusal? */
    fun cellOverturns(c: Cell?): Boolean {
        if (c == null || !c.current9308) return false
        val total = c.n.toLong() + c.unknown30
        if (total <= 0 || total > Int.MAX_VALUE) return false
        // Missing outcomes cannot masquerade as wins: a structural override must
        // survive every unknown trial being a stop. No missing trial is booked that way.
        val tpLower = c.tpFirst.toDouble() / total
        val stopsUpper = c.stopFirst.toLong() + c.unknown30
        return (c.n >= OVERTURN_MIN_N_7737 && tpLower >= 0.30 && c.tpFirst > stopsUpper) ||
            (c.n >= EARLY_OVERTURN_N_7925 && tpLower >= 0.40 && c.tpFirst >= 2 * stopsUpper)
    }

    /** Pure: a learned refusal must survive every unknown trial being a target. */
    fun cellRefuses(c: Cell?): Boolean {
        if (c == null || !c.current9308) return false
        val total = c.n.toLong() + c.unknown30
        if (total <= 0 || total > Int.MAX_VALUE) return false
        val targetsUpper = c.tpFirst.toLong() + c.unknown30
        return c.stopFirst >= 1.5 * targetsUpper &&
            (c.n >= LEARNED_MIN_N_7737 && c.stopFirst.toDouble() / total >= 0.45 ||
                stopsFirstSignificant8266(total.toInt(), c.stopFirst))
    }

    /**
     * V5.0.8266 — 8261: EXPANDING|FLOW_NONE|CONC_NA|MX_NA n=16, 88 % stopped first, ev15 -10.9 %, still admitted live
     * because the cell was four results short of 20. The same confidence rule the admission book uses (8257): a thin
     * record refuses when its stop-first rate is significant, not when it is merely large. Wilson 95 % lower bound
     * of the stop-first share >= 0.6 at n >= 10 (16/16 -> 0.81, 14/16 -> 0.64, 11/16 -> 0.46: not yet).
     */
    fun stopsFirstSignificant8266(n: Int, stopsFirst: Int): Boolean {
        if (n < 10 || stopsFirst <= 0 || stopsFirst > n) return false
        val z = 1.96; val p = stopsFirst.toDouble() / n; val z2 = z * z
        val centre = (p + z2 / (2 * n)) / (1 + z2 / n)
        val half = z * kotlin.math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / (1 + z2 / n)
        return centre - half >= 0.6
    }

    /** Live-entry verdict for a fresh launch, or null to admit (and for anything that is not a fresh launch). */
    fun liveBlockReason(ts: TokenState, lane: String, paper: Boolean, nowMs: Long = System.currentTimeMillis()): String? {
        if (paper) return null
        val s = setupFor(ts, nowMs) ?: return null
        val c = cellSnapshot(s.key)
        val reason = when {
            s.structuralRefusal != null && !cellOverturns(c) -> {
                refusedStructural.incrementAndGet()
                "FRESH_LAUNCH_${s.structuralRefusal}_7737"
            }
            // V5.0.7948 — a setup cell's stops-first record (20+ results) yields to a proven
            // plan cohort this launch sits in, measured on more labels (LiveEdgeGate7877).
            cellRefuses(c) && !LiveEdgeGate7877.cohortOverrulesSmaller7948(LiveEdgeGate7877.provenCohort7948(ts, nowMs), c?.n ?: 0) &&
                !com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006("FRESH_LAUNCH_SETUP_STOPS_FIRST_7737", lane) -> {
                refusedLearned.incrementAndGet()
                "FRESH_LAUNCH_SETUP_STOPS_FIRST_7737"
            }
            else -> null
        }
        try {
            if (reason == null) {
                admittedFresh.incrementAndGet()
                if (s.structuralRefusal != null) {
                    overturned.incrementAndGet()
                    PipelineHealthCollector.labelInc("FRESH_LAUNCH_REFUSAL_OVERTURNED_BY_CELL_7737")
                }
                PipelineHealthCollector.labelInc("FRESH_LAUNCH_ADMITTED_7737")
            } else {
                PipelineHealthCollector.labelInc(reason)
                if (com.lifecyclebot.engine.ForensicEmitRateLimiter6356.shouldEmit("FRESH_LAUNCH_REFUSED_7737", ts.mint)) {
                    ForensicLogger.lifecycle(
                        "FRESH_LAUNCH_REFUSED_7737",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$lane reason=$reason setup=${s.key} ageS=${s.ageMs / 1000} " +
                            "cell=${c?.let { "n=${it.n} tp=${it.tpFirst} stop=${it.stopFirst}" } ?: "n=0"} ${s.detail}",
                    )
                }
            }
        } catch (_: Throwable) {}
        return reason
    }

    /** True when a position opened at [entryTimeMs] on [mint] was a fresh-launch entry. */
    fun wasFreshAtEntry(mint: String, entryTimeMs: Long): Boolean {
        if (entryTimeMs <= 0L) return false
        val birth = try { CanonicalTokenBirthTime7440.resolve(mint) } catch (_: Throwable) { null } ?: return false
        val ageAtEntry = entryTimeMs - birth.birthMs
        return ageAtEntry in 0L..FRESH_MAX_AGE_MS_7737
    }

    /**
     * Pure: the fraction of the CURRENT holding the quick take sells at
     * [gainPct], given how many quick-take steps this position has already
     * banked, or 0.0. The live profit-lock path does not move partialSoldPct,
     * so the steps are counted here, per position.
     */
    fun quickTakeFraction(gainPct: Double, stepsDone: Int): Double = when {
        // V5.0.8044 — owner: "I'd have taken the full win". WJJkGm hit +156% at its first quick take, sold 60% and
        // rode the rest back below entry. A first take at +100% or more banks everything but the moonbag (25%, TailBag8034).
        stepsDone <= 0 && gainPct >= QUICK_TAKE_FULL_WIN_PCT_8044 -> 1.0 - TailBag8034Fraction8044
        stepsDone <= 0 && gainPct >= TP_PCT_7737 -> QUICK_TAKE_FIRST_FRACTION_7737
        stepsDone == 1 && gainPct >= QUICK_TAKE_SECOND_PCT_7737 -> QUICK_TAKE_SECOND_FRACTION_7737
        else -> 0.0
    }

    private val quickTakeSteps = ConcurrentHashMap<String, Int>()
    private val quickTakeLastTryMs = ConcurrentHashMap<String, Long>()
    private const val QUICK_TAKE_RETRY_MS_7737 = 20_000L

    private fun positionKey(mint: String, entryTimeMs: Long) = "$mint|$entryTimeMs"

    fun quickTakeStepsDone(mint: String, entryTimeMs: Long): Int = quickTakeSteps[positionKey(mint, entryTimeMs)] ?: 0

    /** False while a failed attempt on this position is inside its retry gap. */
    fun quickTakeMayTry(mint: String, entryTimeMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - (quickTakeLastTryMs[positionKey(mint, entryTimeMs)] ?: 0L) >= QUICK_TAKE_RETRY_MS_7737

    /** Records one attempt; [banked] advances the step only when the holding actually shrank. */
    fun onQuickTakeAttempt(mint: String, entryTimeMs: Long, banked: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val k = positionKey(mint, entryTimeMs)
        quickTakeLastTryMs[k] = nowMs
        if (banked) quickTakeSteps.merge(k, 1) { a, b -> a + b }
        if (quickTakeLastTryMs.size > 2_000) {
            val cutoff = nowMs - 24L * 60L * 60_000L
            quickTakeLastTryMs.entries.removeIf { it.value < cutoff }
            quickTakeSteps.keys.retainAll(quickTakeLastTryMs.keys)
        }
    }

    // ── observation and first-touch booking ──

    /** Called by ForwardReturnLabeler7731.observe for every verdict it starts a label on. */
    fun observe(ts: TokenState, admitted: Boolean, entryPrice: Double, costPct: Double, nowMs: Long) {
        if (!entryPrice.isFinite() || entryPrice <= 0.0 || !costPct.isFinite() || costPct < 0.0 || nowMs <= 0L) return
        val seen = lastObservedAt[ts.mint]
        if (seen != null && nowMs - seen < HORIZON_MS_7737) return
        if (pending.size >= MAX_PENDING_7737) return
        val s = setupFor(ts, nowMs) ?: return
        val c = cellFor(s.key) ?: return
        val o = Obs(ts.mint, s.key, admitted, entryPrice, costPct, nowMs, c)
        synchronized(o) {
            if (pending.putIfAbsent(ts.mint, o) != null) return
            synchronized(c) { c.started9308 += 1 }
        }
        lastObservedAt[ts.mint] = nowMs
        if (lastObservedAt.size > 12_000) lastObservedAt.entries.removeIf { nowMs - it.value > HORIZON_MS_7737 }
        observed.incrementAndGet()
    }

    private fun cellFor(key: String): Cell? {
        cells[key]?.let { return it }
        synchronized(cells) {
            cells[key]?.let { return it }
            if (!validCellKey9308(key) || cells.size >= cellCapacity9308) return null
            // The complete finite key space fits; no winner, loser or missing
            // cohort is evicted based on its outcome or its completion speed.
            return Cell().also { cells[key] = it }
        }
    }

    private fun book15(o: Obs, result: FreshLaunchPath9308.Outcome) {
        val c = o.cell
        synchronized(c) {
            if (result.kind == "LOST") { c.lost15 += 1; return }
            c.n15 += 1
            when (result.kind) { "TP" -> c.tp15 += 1; "STOP" -> c.stop15 += 1; else -> c.neither15 += 1 }
            c.sumGross15 += result.grossPct
        }
    }

    private fun bookOutcome(o: Obs, result: FreshLaunchPath9308.Outcome) {
        val c = o.cell
        val outcome = result.kind
        synchronized(c) {
            when (outcome) {
                "TP" -> { c.n += 1; c.tpFirst += 1 }
                "STOP" -> { c.n += 1; c.stopFirst += 1 }
                "NEITHER" -> { c.n += 1; c.neither += 1; c.sumNeitherNet += result.grossPct - o.costPct }
                else -> { c.lost += 1 }
            }
        }
        when (outcome) {
            "TP" -> bookedTp.incrementAndGet()
            "STOP" -> bookedStop.incrementAndGet()
            "NEITHER" -> bookedNeither.incrementAndGet()
            else -> lostCount.incrementAndGet()
        }
        try { PipelineHealthCollector.labelInc("FRESH_LAUNCH_FIRST_TOUCH_${outcome}_7737") } catch (_: Throwable) {}
        persist()
    }

    /**
     * Supersedes the untimed tick lookup. A cached source observation keeps its
     * original clock; a read does not become a new market observation.
     */
    fun tickMarks9308(markFor: (String) -> LabelMark8386?, nowMs: Long): List<String> {
        if (pending.isEmpty()) return emptyList()
        val unpriced = ArrayList<String>()
        for ((mint, o) in pending.entries) {
            val mark = markFor(mint)
            synchronized(o) {
                if (pending[mint] !== o) return@synchronized
                val update = o.path.advance(mark, nowMs)
                update.ladder15?.let { book15(o, it) }
                update.ladder30?.let { result ->
                    if (pending.remove(mint, o)) bookOutcome(o, result)
                }
                if (update.needsRefresh) unpriced.add(mint)
            }
        }
        return unpriced
    }

    enum class LaunchVerdict { NOT_FRESH, REFUSED, LEARNING, PROVEN, NEGATIVE }
    data class LaunchRead(val verdict: LaunchVerdict, val key: String, val why: String)

    /** Pure: the -15% ladder's verdict on a cell (null cell = no record yet). */
    fun ladderVerdict7742(c: Cell?, costPct: Double): LaunchVerdict = when {
        c == null || !c.current9308 || c.n15 < LAUNCH_PLAN_MIN_N_7742 || !costPct.isFinite() || costPct < 0.0 -> LaunchVerdict.LEARNING
        c.ev15LowerPct9308 - costPct > 0.0 -> LaunchVerdict.PROVEN
        c.ev15UpperPct9308.isFinite() && c.ev15UpperPct9308 - costPct <= 0.0 -> LaunchVerdict.NEGATIVE
        else -> LaunchVerdict.LEARNING
    }

    /**
     * V5.0.7742 — the launch plan's read for a token too young for one-minute
     * bars: not fresh, refused on a structural crash shape its cell has not
     * overturned, or the -15% ladder's verdict for its setup.
     */
    /**
     * V5.0.7932 — is this launch in a cell the selector's own ladder (+50 / -15 in
     * 15 min, net of the round trip at this liquidity) has PROVEN? That is the only
     * measured positive edge in the book (5.0.7930: PRE_IGNITION|FLOW_OK|CONC_ONE
     * n15=27 ev15 +21.1%, EXPANDING|FLOW_NONE n15=30 +21.8%), and it was being
     * refused by 60-minute hold cohorts and the generic V3 score floor, which
     * measure a different trade (no ladder exit).
     */
    fun ladderProven7932(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        launchRead7742(ts, FieldManual7715.allInCostPct8350(StrategyMove8153.probeSizeUsd8153(ts.lastLiquidityUsd), ts.lastLiquidityUsd, ts.mint), nowMs).verdict == LaunchVerdict.PROVEN  // V5.0.8153 — unread depth is not low
    } catch (_: Throwable) { false }

    fun launchRead7742(ts: TokenState, costPct: Double, nowMs: Long = System.currentTimeMillis()): LaunchRead {
        val s = setupFor(ts, nowMs) ?: return LaunchRead(LaunchVerdict.NOT_FRESH, "", "NOT_FRESH")
        val c = cellSnapshot(s.key)
        if (s.structuralRefusal != null && !cellOverturns(c)) return LaunchRead(LaunchVerdict.REFUSED, s.key, s.structuralRefusal)
        val v = ladderVerdict7742(c, costPct)
        val why = if (c == null) "n15=0" else "n15=${c.n15} ev15Gross=${"%+.1f".format(c.ev15Pct)}% unknown15=${c.unknown15} lowerGross=${"%+.1f".format(c.ev15LowerPct9308)}%"
        return LaunchRead(v, s.key, why)
    }

    /**
     * V5.0.7871 — the setup key and a copy of its measured cell for a fresh
     * launch (null when the token is not one), for LaunchEntryShaping7871.
     */
    fun shapingRead7871(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Pair<String, Cell?>? {
        val s = setupFor(ts, nowMs) ?: return null
        return s.key to cellSnapshot(s.key)
    }

    fun statusLine(): String {
        val snapshots = cells.keys.mapNotNull { k -> cellSnapshot(k)?.let { k to it } }
        val top = snapshots.filter { it.second.n >= 5 }
            .sortedByDescending { it.second.tpRate - it.second.stopRate }
        val fmt = { p: Pair<String, Cell> -> "${p.first}[n=${p.second.n} unknown30=${p.second.unknown30} tp=${"%.0f".format(p.second.tpRate * 100)}% stop=${"%.0f".format(p.second.stopRate * 100)}% n15=${p.second.n15} ev15Gross=${"%+.1f".format(p.second.ev15Pct)}% unknown15=${p.second.unknown15} lowerGross=${"%+.1f".format(p.second.ev15LowerPct9308)}%]" }
        val significant = snapshots.count { (_, c) ->
            val total = c.n.toLong() + c.unknown30
            total <= Int.MAX_VALUE && stopsFirstSignificant8266(total.toInt(), c.stopFirst)
        }
        return "book9308[legacyCells=$legacyCells9308 capacity=$cellCapacity9308 restore=${if (prefs == null) "NOT_LOADED" else if (restoreBlocked9308) "CORRUPT_RETAINED" else "CURRENT"}] pending=${pending.size} observed=${observed.get()} firstTouch[tp=${bookedTp.get()} stop=${bookedStop.get()} neither=${bookedNeither.get()} lost=${lostCount.get()}] " +
            "live[admitted=${admittedFresh.get()} refusedStructural=${refusedStructural.get()} refusedLearned=${refusedLearned.get()} overturned=${overturned.get()}] cells=${cells.size} significantStops8266=$significant\n" +
            "      bestSetups: ${top.take(3).joinToString(" · ") { fmt(it) }.ifBlank { "none at n>=5" }}\n" +
            "      worstSetups: ${top.reversed().take(3).joinToString(" · ") { fmt(it) }.ifBlank { "none at n>=5" }}"
    }

    fun persistNow7737() { persist(force = true) }
}
