package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9342 §EVERY_LANE_AND_SETUP_HAS_ITS_OWN_BUY_BAND — owner, 9 Dec: "per set up bands everywhere". A setup fired
 * anywhere inside its lane's whole cap band (of ~90 setup definitions, 6 carry a cap condition), and the lane pocket's cap
 * word lumps everything under $10k together. The shipped research rows (13,022 hour rows, each coin once per lane and
 * setup, net of cost, clamped -100..+300 %) say where each setup pays, and it is not the same place for any two:
 *   LAUNCH_CONTINUATION   SHITCOIN  <5k n33 -18 %   5-10k n13 +23 %   10-20k n39 +48 %   20-50k n10 +14 %
 *                         MOONSHOT  <5k n26 -21 %   5-10k n11 +34 %   10-20k n29 +55 %
 *                         EXPRESS   <5k n26 -18 %   5-10k n11 +17 %   10-20k n32 +52 %
 *   LAUNCH_LADDER_PROVEN  CORE      <5k n19 -23 %   5-10k n27 +22 %   10-20k n59 +50 %   20-50k n36 +7 %
 *                         EXPRESS   <5k n18 -27 %   5-10k n20 +29 %   10-20k n32 +40 %   20-50k n24 -7 %
 *   IGNITION_5M           SHITCOIN  <5k n33 -36 %   5-10k n32 -17 %   10-20k n30 +10 %   20-50k n16 +6 %
 *                         EXPRESS   <5k n28 -30 %   5-10k n30 -34 %   20-50k n11 +19 %
 *                         QUALITY   20-50k n18 +16 %   50-100k n9 +21 %   100-350k n14 -32 %
 * This book is every (lane, setup, cap zone) record, built from the same research rows the lane pockets read (the shipped
 * seed, then the phone's own rows as they are written), for every lane the rows name: the twelve desks and CRYPTO_*.
 * A zone whose own record LOSES (12+ coins, mean + SE under -5 %) makes that setup AVOID for a coin in that zone (LaneCheatSheet8323's existing path: the
 * lane pivots to another fired setup of its own, and refuses only where it has none, through the learnt SHEET_AVOID door).
 * A zone that PAYS on a stricter proof marks the setup FAVOUR where the sheet says nothing. Unproven zones change nothing.
 * No band is shared between lanes or setups; every record is refused or admitted coins alike, so a band re-opens itself.
 */
object SetupBand9342 {
    private val CUTS = doubleArrayOf(5e3, 1e4, 2e4, 5e4, 1e5, 3.5e5, 1e6, 5e6, 5e7, 1e9)
    private val NAMES = arrayOf("<5k", "5-10k", "10-20k", "20-50k", "50-100k", "100-350k", "350k-1M", "1-5M", "5-50M", "50M-1B", "1B+")
    private const val LOSES_MIN_N = 12
    /** A zone loses when its mean + SE is under this: past the cost-sized drift of a flat hour (-2..-4 % rows), a real loss. */
    private const val LOSES_BELOW_PCT = -5.0
    private const val PAYS_MIN_N = 20
    private const val MAX_KEYS = 30_000
    // V5.0.9345 — the same record per liquidity zone and per age zone (owner: bands across market cap, age and liquidity)
    private val LIQ_CUTS = doubleArrayOf(2e3, 5e3, 1e4, 2.5e4, 5e4, 1e5, 2.5e5, 1e6)
    private val LIQ_NAMES = arrayOf("liq<2k", "liq2-5k", "liq5-10k", "liq10-25k", "liq25-50k", "liq50-100k", "liq100-250k", "liq250k-1M", "liq1M+")
    private val AGE_CUTS = doubleArrayOf(2.0, 5.0, 15.0, 60.0, 360.0, 1440.0, 10080.0)
    private val AGE_NAMES = arrayOf("age<2m", "age2-5m", "age5-15m", "age15-60m", "age1-6h", "age6-24h", "age1-7d", "age7d+")
    private fun cut(v: Double, cuts: DoubleArray, zeroOk: Boolean): Int {
        if (!v.isFinite() || v < 0.0 || (!zeroOk && v == 0.0)) return -1
        for (i in cuts.indices) if (v < cuts[i]) return i
        return cuts.size
    }
    /** Pure: the liquidity zone of [liqUsd] / the age zone of [ageMin]; -1 = unknown. */
    fun liqZone(liqUsd: Double): Int = cut(liqUsd, LIQ_CUTS, false)
    fun ageZone(ageMin: Double): Int = cut(ageMin, AGE_CUTS, true)
    /**
     * V5.0.9347 — the trading mode the executor would file [ts] under now (UnifiedModeOrchestrator's 19 modes), read with the
     * executor's own inputs (Executor.paperBuy). Owner: "per set up bands everywhere" — market cap, age, liquidity and the
     * trading modes. No research row named its mode, so no mode could have a band; the decision now freezes it on the row.
     */
    fun modeOf9347(ts: com.lifecyclebot.data.TokenState, nowMs: Long = System.currentTimeMillis()): String = try {
        com.lifecyclebot.engine.UnifiedModeOrchestrator.recommendModeForToken(
            liquidity = ts.lastLiquidityUsd, mcap = ts.lastMcap, ageMs = nowMs - ts.addedToWatchlistAt,
            volScore = ts.meta.volScore, momScore = ts.meta.momScore, source = ts.source,
            emafanAlignment = ts.meta.emafanAlignment, holderConcentration = ts.safety.topHolderPct,
            isRevival = ts.source.contains("REVIVAL", ignoreCase = true), hasWhaleActivity = ts.meta.whaleSummary.isNotBlank()).name
    } catch (_: Throwable) { "" }
    /** Pure: a mode name as a band key ("" = unknown: letters, digits and underscores only, 24 at most). */
    internal fun modeKey9347(mode: String?): String = mode?.trim()?.uppercase().orEmpty().takeIf { it.length in 1..24 && it.all { c -> c.isLetterOrDigit() || c == '_' } }.orEmpty()

    /**
     * V5.0.9348 — measurement only. 9 Dec, the shipped bank: 931 of 12,826 hour rows end exactly at their own peak with no
     * low seen. With them the $5-20k cap x $10-50k liquidity coins read +47.7 %, without them -5.4 %, so the paying bands
     * rest on these rows. Whether they are real straight-line wins or prices that stopped answering is NOT known (a
     * DexScreener look two weeks later did not separate them from seen runners: 26 % vs 16 % still had a pool). They are
     * counted here and still filed; nothing a band decides changes.
     */
    internal fun frozenHigh9348(grossPct: Double, peakPct: Double, minPct: Double): Boolean =
        grossPct.isFinite() && peakPct.isFinite() && peakPct > 10.0 && Math.abs(grossPct - peakPct) < 1.0 && !(minPct.isFinite() && minPct < -0.5)
    private val frozenSkipped9348 = AtomicLong(0L)
    fun noteFrozen9348() { frozenSkipped9348.incrementAndGet() }

    private fun dimName(dz: String): String {
        if (dz.startsWith("T")) return "mode:" + dz.drop(1)
        val z = dz.drop(1).toIntOrNull() ?: -1
        return when (dz.firstOrNull()) { 'L' -> LIQ_NAMES.getOrElse(z) { "?" }; 'A' -> AGE_NAMES.getOrElse(z) { "?" }; else -> zoneName(z) }
    }
    private val NO_SETUP = setOf("", "NA", "NONE", "NO_TRIGGER", "NO_SETUP", "UNKNOWN")

    enum class Verdict { LOSES, PAYS, UNPROVEN }

    /** Pure: the cap zone of [mcapUsd] (index into the zone names); -1 = unknown. */
    fun zone(mcapUsd: Double): Int {
        if (!mcapUsd.isFinite() || mcapUsd <= 0.0) return -1
        for (i in CUTS.indices) if (mcapUsd < CUTS[i]) return i
        return CUTS.size
    }
    fun zoneName(z: Int): String = NAMES.getOrElse(z) { "?" }

    /** Pure: the verdict of a zone record ([nA]/[sumA], [nB]/[sumB]: its two alternating halves). */
    fun verdict(n: Int, sum: Double, sumSq: Double, nA: Int, sumA: Double, nB: Int, sumB: Double): Verdict {
        if (n < LOSES_MIN_N) return Verdict.UNPROVEN
        val mean = sum / n
        val se = Math.sqrt(((sumSq / n) - mean * mean).coerceAtLeast(0.0) * n / (n - 1).coerceAtLeast(1)) / Math.sqrt(n.toDouble())
        if (mean + se < LOSES_BELOW_PCT) return Verdict.LOSES
        if (n >= PAYS_MIN_N && mean - 2.0 * se > 0.0 && nA > 0 && nB > 0 && sumA / nA > 0.0 && sumB / nB > 0.0) return Verdict.PAYS
        return Verdict.UNPROVEN
    }

    private class Stat { var n = 0; var sum = 0.0; var sumSq = 0.0; var nA = 0; var sumA = 0.0; var nB = 0; var sumB = 0.0 }
    private val stats = ConcurrentHashMap<String, Stat>()
    private fun key(lane: String, setup: String, z: Int, dim: Char = 'M') = "$lane|$setup|$dim$z"

    // each coin once per lane and setup: a fixed primitive table (512 KB), cleared when it fills (rows arrive in time order)
    private val seen = LongArray(1 shl 16)
    private var seenN = 0
    private fun firstSight(h0: Long): Boolean {
        val h = if (h0 == 0L) 1L else h0
        if (seenN > seen.size * 6 / 10) { java.util.Arrays.fill(seen, 0L); seenN = 0 }
        var i = ((h xor (h ushr 29)).toInt() and Int.MAX_VALUE) and (seen.size - 1)
        while (true) {
            val k = seen[i]
            if (k == h) return false
            if (k == 0L) { seen[i] = h; seenN++; return true }
            i = (i + 1) and (seen.size - 1)
        }
    }
    private fun hash(s: String): Long { var h = 1125899906842597L; for (ch in s) h = 31L * h + ch.code; return h }

    private val learned = AtomicLong(); private val avoided = AtomicLong(); private val favoured = AtomicLong()

    /** LanePocket8934.file: one hour row of [lane] ([net] % net of cost; NaN = unread, not filed). */
    @Synchronized fun learn(lane: String, setup: String, mint: String, mcapUsd: Double, net: Double,
                            liqUsd: Double = Double.NaN, ageMin: Double = Double.NaN, mode: String = "") {
        val canonicalLane = lane.trim().uppercase()
        val s = setup.trim().uppercase()
        val z = zone(mcapUsd); val lz = liqZone(liqUsd); val az = ageZone(ageMin); val tm = modeKey9347(mode)
        if (canonicalLane.isBlank() || mint.isBlank() || (z < 0 && lz < 0 && az < 0 && tm.isEmpty()) || !net.isFinite() || s in NO_SETUP) return
        if (!firstSight(hash("$canonicalLane|$s|$mint"))) return
        val v = net.coerceIn(-100.0, 300.0)
        fun add(k: String) {
            val st = stats[k] ?: run { if (stats.size >= MAX_KEYS) return; Stat().also { stats[k] = it } }
            st.n++; st.sum += v; st.sumSq += v * v
            if (st.n % 2 == 1) { st.nA++; st.sumA += v } else { st.nB++; st.sumB += v }
        }
        if (z >= 0) add(key(canonicalLane, s, z))
        if (lz >= 0) add(key(canonicalLane, s, lz, 'L'))
        if (az >= 0) add(key(canonicalLane, s, az, 'A'))
        if (tm.isNotEmpty()) add("$canonicalLane|$s|T$tm")   // V5.0.9347 — the setup's own record in this trading mode
        learned.incrementAndGet()
    }

    /** The verdict of [setup] in [lane] at [mcapUsd]; UNPROVEN for an unknown cap, a setup-less read or a thin record. */
    fun verdictOf(lane: String, setup: String?, mcapUsd: Double, liqUsd: Double = Double.NaN, ageMin: Double = Double.NaN, mode: String = ""): Verdict {
        val s = setup?.trim()?.uppercase().orEmpty()
        if (s in NO_SETUP) return Verdict.UNPROVEN
        val l = lane.trim().uppercase()
        // the coin's cap, liquidity and age zones each have their own record: one that loses avoids; else one that pays favours
        var pays = false
        val tm = modeKey9347(mode)
        // No per-setup Pair, filter/map, or concatenated lists on the lane hot path.
        val cap = zone(mcapUsd); val liq = liqZone(liqUsd); val age = ageZone(ageMin)
        for (dimension in 0..3) {
            val k = when (dimension) {
                0 -> if (cap >= 0) key(l, s, cap) else continue
                1 -> if (liq >= 0) key(l, s, liq, 'L') else continue
                2 -> if (age >= 0) key(l, s, age, 'A') else continue
                else -> if (tm.isNotEmpty()) "$l|$s|T$tm" else continue
            }
            val st = stats[k] ?: continue
            when (synchronized(this) { verdict(st.n, st.sum, st.sumSq, st.nA, st.sumA, st.nB, st.sumB) }) {
                Verdict.LOSES -> return Verdict.LOSES
                Verdict.PAYS -> pays = true
                Verdict.UNPROVEN -> {}
            }
        }
        return if (pays) Verdict.PAYS else Verdict.UNPROVEN
    }

    /**
     * CandidateAdmission8136 (candidate build): [sheet] (the lane's cheat-sheet verdict per fired setup) with each setup's own
     * band at this coin's cap laid over it. LOSES -> AVOID always; PAYS -> FAVOUR only where the sheet is silent.
     */
    fun overlay(lane: String, sheet: Map<String, String>, setups: Collection<String>, mcapUsd: Double,
                liqUsd: Double = Double.NaN, ageMin: Double = Double.NaN, mode: String = "",
                verdictFor: (String) -> Verdict = { verdictOf(lane, it, mcapUsd, liqUsd, ageMin, mode) }): Map<String, String> {
        var out: HashMap<String, String>? = null
        for (id in setups) {
            val put = when (verdictFor(id)) {
                Verdict.LOSES -> if (sheet[id] != CandidateAdmission8136.SHEET_AVOID_8323) CandidateAdmission8136.SHEET_AVOID_8323.also { avoided.incrementAndGet() } else null
                Verdict.PAYS -> if (sheet[id] == null) CandidateAdmission8136.SHEET_FAVOUR_8323.also { favoured.incrementAndGet() } else null
                Verdict.UNPROVEN -> null
            } ?: continue
            (out ?: HashMap(sheet).also { out = it })[id] = put
        }
        return out ?: sheet
    }

    /** The report: each lane's proven zones, paying first. */
    fun statusLine(): String {
        val rows = ArrayList<Triple<String, Verdict, String>>()
        synchronized(this) {
            for ((k, st) in stats) {
                val v = verdict(st.n, st.sum, st.sumSq, st.nA, st.sumA, st.nB, st.sumB)
                if (v == Verdict.UNPROVEN) continue
                val p = k.split('|')
                rows += Triple(p[0], v, "${p[1]}@${dimName(p[2])} n${st.n} ${"%+.0f".format(st.sum / st.n)}%")
            }
        }
        val by = rows.groupBy { it.first }.toSortedMap().entries.joinToString(" ") { (lane, r) ->
            "$lane{pays[${r.filter { it.second == Verdict.PAYS }.take(6).joinToString(", ") { it.third }.ifEmpty { "-" }}] " +
                "loses[${r.filter { it.second == Verdict.LOSES }.take(8).joinToString(", ") { it.third }.ifEmpty { "-" }}]}"
        }
        return "setupBand9342[rows=${learned.get()} endsAtOwnHigh9348=${frozenSkipped9348.get()} cells=${stats.size} avoidApplied=${avoided.get()} favourApplied=${favoured.get()} ${by.ifEmpty { "no proven zone yet" }} " +
            "rule=each lane x setup has its own record per cap zone, liquidity zone, age zone and trading mode from the research rows; a setup is AVOID where its own zone loses " +
            "(${LOSES_MIN_N}+ coins, mean+SE<${LOSES_BELOW_PCT.toInt()}%: the lane pivots to another fired setup) and FAVOUR where it pays (${PAYS_MIN_N}+ coins, mean-2SE>0, both halves)]"
    }

    @Synchronized internal fun resetForTest() { stats.clear(); java.util.Arrays.fill(seen, 0L); seenN = 0; learned.set(0); avoided.set(0); favoured.set(0); frozenSkipped9348.set(0) }
}
