package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9455 §DECIDE_ONCE — owner, 12 Dec 22:24: "we have to co ordinate the wall of fucking gates, scoring, vetos and
 * denials ... if there are multiple places a metric is checked scored qualified the first time it says yes or no counts
 * everywhere unless metrics change." 22:18 report (5.0.9454, 7.4 min up): TRADE PATH 15 evidence coins -> admitted 6 ->
 * final gate allowed 2 -> ticket 1 -> bought 0. The admission said yes and a later check of the same metric said no:
 * FDG_BLOCK CHASING_SPIKE_8065 3, AUTH_ENTRY_NO_RECLAIM_8506 MOONSHOT 4 / CASHGEN 7, the generic CANONICAL_V3_SCORE_FLOOR_7243
 * over lane-qualified admits. Each cycle the same coin was admitted again and refused again at the same later check.
 *
 * Which answer is the one that counts was backtested per coin before anything binds (owner, 12 Dec 01:32: "they must have a
 * net positive effect"). Edge dataset 6-11 Dec, each coin and lane's FIRST admitted decision, 15-minute executable net, the
 * tradable venues (pump.fun curve, PumpSwap, Raydium; Meteora and non-pump PumpSwap marks are the unpriceable false passes):
 *  - score: admitted with generic V3 < 30 (the floor refuses) n6,675 -18.1 +-1.1 % median -20.0 against V3 >= 30 n913
 *    -8.7 +-2.1 % median -4.7, the refused side worse on 5 of 6 days;
 *  - entry timing: admitted coins the chase rule refuses n1,320 -20.4 +-3.9 % median -44.3 against n3,671 -13.9 +-4.5 %
 *    median -24.1 (true-path net -32.6 vs -22.9);
 *  - the post-gate danger-stage wait (research rows, 1 h): n2,307 -26.1 +-3.6 % against n8,385 -24.4 +-0.9 %.
 * Every later "no" refuses coins as bad as or worse than the ones it passes, so letting the admission's earlier "yes" override
 * it would add losing trades. The rule is therefore kept in the direction the record supports: ONE verdict per coin, lane and
 * metric, and the measured "no" is that verdict. When a later check refuses a coin the admission passed, its no is held here
 * with the values it judged (price, depth, size, score); while those values stay inside the family's band the admission
 * answers that no itself on every following cycle (HELD_NO_9455_<gate>), so the coin is not admitted, sized, sealed and
 * refused again at the same check. When a value moves past its band (the metric changed) or [TTL_NO_MS_9455] passes, the
 * coin is judged afresh. "Not yet" is never held: unread waits (FLOW_UNOBSERVED, STAGE_UNRESOLVED, data defers) stay
 * pending. Money safety (LP, holders, authorities, mayhem, RUG_PRONE) is never held either: R07, its doors read the chain.
 */
object VerdictLedger9455 {
    enum class Family9455 { SCORE, TIMING, ECONOMICS }

    /** The values a verdict was judged on. A value <= 0 or non-finite is unread (a score of 0 is read). */
    data class Metrics9455(val price: Double, val liquidityUsd: Double = Double.NaN, val sizeSol: Double = Double.NaN,
                           val score: Double = Double.NaN)

    data class Held9455(val pass: Boolean, val gate: String, val metrics: Metrics9455, val atMs: Long)

    /** A held yes stands this long (NATIVE_READY_FRESH_MS_8270); a held no, half that. */
    internal const val TTL_MS_9455 = 10L * 60_000L
    internal const val TTL_NO_MS_9455 = 5L * 60_000L
    /** Entry timing: the price it was timed at +-5 % (the send-time continuity band is 15 %). */
    internal const val PRICE_BAND_TIMING_9455 = 0.05
    /** Score: the score it was given +-3 points and the depth +-15 %. */
    internal const val SCORE_POINTS_9455 = 3.0
    internal const val LIQ_BAND_9455 = 0.15
    /** Economics: the depth and the size the round trip was priced at, +-15 %. */
    internal const val SIZE_BAND_9455 = 0.15
    internal const val CAP_9455 = 8_192
    /** Waits that mean "not read yet", never a verdict. */
    internal val UNREAD_WAITS_9455 = setOf("FLOW_UNOBSERVED", "STAGE_UNRESOLVED")

    private val held = ConcurrentHashMap<String, Held9455>()
    private val notedAdmission = AtomicLong(0L)
    private val laterNo = ConcurrentHashMap<String, AtomicLong>()
    private val overruled = ConcurrentHashMap<String, AtomicLong>()
    private val applied = ConcurrentHashMap<String, AtomicLong>()
    private val rejudged = AtomicLong(0L)

    /** Pure: one lane key however a caller spells it (PROJECT_SNIPER / ProjectSniper / project-sniper). */
    internal fun laneKey9455(lane: String): String = lane.uppercase().filter { it.isLetterOrDigit() }

    private fun key(mint: String, lane: String, f: Family9455) = "${mint.trim()}|${laneKey9455(lane)}|${f.name}"

    private fun read(x: Double) = x.isFinite() && x > 0.0

    /** Pure: one value is unchanged — both unread, or both read and within [band] (a fraction) of each other. */
    internal fun same9455(held: Double, now: Double, band: Double): Boolean = when {
        !read(held) && !read(now) -> true
        read(held) && read(now) -> kotlin.math.abs(now / held - 1.0) <= band + 1e-12
        else -> false
    }

    /** Pure: the family's metrics are unchanged since the held verdict. */
    internal fun unchanged9455(f: Family9455, was: Metrics9455, now: Metrics9455): Boolean = when (f) {
        Family9455.TIMING -> read(was.price) && read(now.price) && same9455(was.price, now.price, PRICE_BAND_TIMING_9455)
        Family9455.SCORE -> was.score.isFinite() && now.score.isFinite() && kotlin.math.abs(now.score - was.score) <= SCORE_POINTS_9455 &&
            same9455(was.liquidityUsd, now.liquidityUsd, LIQ_BAND_9455)
        Family9455.ECONOMICS -> same9455(was.liquidityUsd, now.liquidityUsd, LIQ_BAND_9455) &&
            (!read(was.sizeSol) || !read(now.sizeSol) || same9455(was.sizeSol, now.sizeSol, SIZE_BAND_9455))
    }

    /** Pure: the family an admission refusal answered, or null (money safety, data, anything else is never held). */
    internal fun familyOf9455(reason: String): Family9455? {
        val r = reason.uppercase()
        return when {
            "RUG" in r || "SAFETY" in r || "HOLDER" in r || "LP_" in r || "MAYHEM" in r || "DATA" in r || "DEFER" in r ||
                "UNREAD" in r || "UNOBSERVED" in r || "UNRESOLVED" in r -> null
            "SCORE_FLOOR" in r || "QUALITY_FLOOR" in r || "QUALITY_TOO_LOW" in r || "LOW_CONVICTION" in r -> Family9455.SCORE
            "CHAS" in r || "BUYS_THE_HIGH" in r || "INTO_HIGH" in r || "TIMING" in r || r.startsWith("ENTRY_") ||
                "NEAR_HIGH" in r || "RSI_OVERBOUGHT" in r -> Family9455.TIMING
            "ECONOMIC" in r || "NET_EDGE" in r || "COST" in r || "NEGATIVE_EV" in r || "SIZE_BELOW_FEE" in r -> Family9455.ECONOMICS
            else -> null
        }
    }

    /** Pure: an entry wait that is a verdict (a read said no), not "not read yet". */
    internal fun waitIsVerdict9455(wait: String?): Boolean = !wait.isNullOrBlank() && wait !in UNREAD_WAITS_9455 && wait != "RUG_PRONE"

    /** The held verdict for this coin / lane / family, while it is current. */
    fun held9455(mint: String, lane: String, f: Family9455, nowMs: Long = System.currentTimeMillis()): Held9455? =
        held[key(mint, lane, f)]?.takeIf { nowMs - it.atMs in 0L..(if (it.pass) TTL_MS_9455 else TTL_NO_MS_9455) }

    private fun put(k: String, h: Held9455, nowMs: Long) {
        if (held.size >= CAP_9455) {
            held.entries.removeIf { nowMs - it.value.atMs !in 0L..TTL_MS_9455 }
            if (held.size >= CAP_9455) held.entries.sortedBy { it.value.atMs }.take(held.size / 4).forEach { held.remove(it.key, it.value) }
        }
        held[k] = h
    }

    private fun count(map: ConcurrentHashMap<String, AtomicLong>, k: String) {
        if (map.size < 64 || map.containsKey(k)) map.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    /**
     * The admission's terminal. ADMIT answered the score, the entry timing and the economics for this coin on this lane; a
     * REFUSE answered the one family its reason names; DEFER_DATA answered none. A current held verdict on unchanged metrics
     * is kept (the first answer counts); a changed metric is judged afresh.
     */
    fun noteAdmission9455(mint: String, lane: String, terminal: String, reason: String, m: Metrics9455,
                          nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        val families = when (terminal) {
            "ADMIT" -> Family9455.values().toList()
            "REFUSE" -> listOfNotNull(familyOf9455(reason))
            else -> emptyList()
        }
        for (f in families) {
            val k = key(mint, lane, f)
            val was = held9455(mint, lane, f, nowMs)
            if (was != null && unchanged9455(f, was.metrics, m)) continue
            if (was != null) rejudged.incrementAndGet()
            put(k, Held9455(terminal == "ADMIT", "ADMISSION_8136:${reason.take(48)}", m, nowMs), nowMs)
            notedAdmission.incrementAndGet()
        }
    }

    /**
     * A later check of [f] refused this coin with [refusal] and the refusal binds. Its no is held as the coin's verdict for the
     * metric (it replaces the admission's yes: the measured check stands, see the backtest above) and the admission answers
     * it on the next cycles while the metrics are unchanged. Paper and shadow evaluations hold nothing.
     */
    fun laterNo9455(mint: String, lane: String, f: Family9455, refusal: String, m: Metrics9455,
                    nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || refusal.isBlank()) return
        if (FdgGate8365.paperContext8393() == true || FdgGate8365.shadowOnly8393()) return
        val gate = refusal.substringBefore(':').take(48)
        val was = held9455(mint, lane, f, nowMs)
        if (was != null && !was.pass && unchanged9455(f, was.metrics, m)) { count(laterNo, "${f.name}:$gate:ALREADY_HELD"); return }
        if (was != null && was.pass && unchanged9455(f, was.metrics, m)) count(overruled, "${f.name}:$gate")
        count(laterNo, "${f.name}:$gate:${if (was == null) "FIRST" else if (was.pass) "OVER_ADMISSION_YES" else "CHANGED"}")
        put(key(mint, lane, f), Held9455(false, gate, m, nowMs), nowMs)
    }

    /**
     * The admission's own answer, after its doors: a LIVE ADMIT whose coin and lane hold a later check's no on unchanged metrics
     * is refused here with that no (HELD_NO_9455_<gate>), once, instead of being sized, sealed and refused again downstream.
     */
    fun bindHeldNo9455(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                       nowMs: Long = System.currentTimeMillis()): CandidateAdmission8136.Decision8136 {
        if (d.terminal != CandidateAdmission8136.Terminal8136.ADMIT || !c.live) return d
        if (FdgGate8365.paperContext8393() == true || FdgGate8365.shadowOnly8393()) return d
        val now = metricsOf9455(ts, d.costSizeSol)
        for (f in Family9455.values()) {
            val h = held9455(ts.mint, c.lane, f, nowMs) ?: continue
            if (h.pass || h.gate.startsWith("ADMISSION_8136")) continue
            if (!unchanged9455(f, h.metrics, now)) { rejudged.incrementAndGet(); continue }
            count(applied, "${f.name}:${h.gate}")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HELD_NO_ADVISORY_9461_${f.name}") } catch (_: Throwable) {}
            // V5.0.9461 §A_HELD_NO_IS_MEASURED_NOT_BOUND — owner, 13 Dec 00:33: "we seem to be locking in behaviour instead of it
            // staying fluid". 9455 turned the admission's YES into the later check's NO on a first-decision, 15-minute backtest
            // (the lens the owner rejected at 22:48 and 23:02). The held no is now counted and traced on the admit; each later
            // check still judges the coin itself, and each is graded on its own record (PerCoinTruth9256) before it may bind.
            return d.copy(trace = d.trace + "heldNoAdvisory9461 family=${f.name} gate=${h.gate} ageS=${(nowMs - h.atMs) / 1000}")
        }
        return d
    }

    /** The values this ledger compares for [ts] now. */
    fun metricsOf9455(ts: TokenState, sizeSol: Double = Double.NaN): Metrics9455 =
        Metrics9455(ts.lastPrice, ts.lastLiquidityUsd, sizeSol, ts.lastV3Score?.toDouble() ?: Double.NaN)

    fun line9455(): String = "decideOnce9455{held=${held.size} admissionVerdicts=${notedAdmission.get()} rejudgedOnChange=${rejudged.get()} " +
        "admissionYesOverruled{" + top(overruled) + "} laterNo{" + top(laterNo) + "} heldNoAnsweredAtAdmission{" + top(applied) +
        "} rule=one verdict per coin, lane and metric (score / entry timing / economics) is recorded; a later check's held no is traced " +
        "on the admit (advisory since 9461, never a refusal); each check judges the coin itself and binds only on its own graded record}"

    private fun top(m: ConcurrentHashMap<String, AtomicLong>) =
        m.entries.sortedByDescending { it.value.get() }.take(10).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }

    internal fun resetForTest9455() { held.clear(); notedAdmission.set(0); laterNo.clear(); overruled.clear(); applied.clear(); rejudged.set(0) }
}
