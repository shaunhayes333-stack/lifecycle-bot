package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9077 §EACH_LANE_GRADED_ON_ITS_OWN_DESIGN — owner, 29 Nov 17:36: "the research rows need to be recalibrated per lane to
 * suit their designed intent. same as the filters hunters etc."
 *
 * A research row's net is the hour's close (or the base doctrine's stop-and-line, BasePocket8904.doctrineNet8910) whatever
 * the lane: a 4-minute MANIPULATED ride, an 8-minute SHITCOIN flat exit and an 8-hour BLUECHIP swing were all graded on one
 * hour. Graded on their own designs over the 12:18 launch-hour paths, admitted and refused coins did not separate and the
 * median trade was a stop at -11 to -15 %; nothing on a row said so. Every row filed in the trading process now carries
 * `laneExit9077`: the lane's own target, stop, trail and hold (each trader class's trade-1 values, [DESIGNS_9077]; a lane
 * with no trader class says which seed it is graded on) walked over the coin's witnessed chain path (VaultFollow9076) from
 * the decision, net of the row's cost, with the exit's kind and the path's resolution. The stop is checked before the
 * target at each point (the cautious side); a stop or trail fills at the observed price (a gap through it costs what it
 * cost), a target at the target. The lane pocket (LanePocket8934) grades a lane's coin by this when the row has it, and the
 * report prints each lane's admitted against its refused coins, one decision per coin. Measurement and labels only.
 */
object LaneGrade9077 {
    data class Design9077(val tp: Double?, val sl: Double, val holdMin: Double, val trailArm: Double? = null, val trail: Double? = null,
                          val deadMin: Double? = null, val deadPct: Double? = null, val source: String) {
        val holdMs: Long get() = (holdMin * 60_000.0).toLong()
        fun tag(): String = "tp${tp?.toInt() ?: "-"}/sl${sl.toInt()}/${if (holdMin < 60) "${holdMin.toInt()}m" else "${(holdMin / 60).toInt()}h"}" +
            (if (trail != null) "/trail${trail.toInt()}@${trailArm?.toInt() ?: 0}" else "")
    }

    /** Each lane's design, as its trader class sets it for a first trade (the bootstrap values). */
    internal val DESIGNS_9077: Map<String, Design9077> = mapOf(
        "MANIPULATED" to Design9077(20.0, 11.0, 4.0, 7.0, 10.0, source = "ManipulatedTraderAI TP 20 / SL -11 / force exit 4 min / trail 10 from +7"),
        "SHITCOIN" to Design9077(25.0, 10.0, 8.0, source = "ShitCoinTraderAI bootstrap TP 25 / SL -10 / flat exit 8 min"),
        "EXPRESS" to Design9077(30.0, 8.0, 20.0, source = "ShitCoinExpress min TP 30 / SL -8 / ideal hold 20 min"),
        "PROJECT_SNIPER" to Design9077(25.0, 12.0, 5.0, source = "ProjectSniperAI TP1 25 / SL -12 / missions swept at 300 s"),
        "MOONSHOT" to Design9077(null, 20.0, 60.0, 10.0, 12.0, 20.0, -6.0, source = "MoonshotTraderAI floor -20 / trail 12 (lunar) from +10 / dead at -6 by 20 min"),
        "CASHGEN" to Design9077(15.0, 8.0, 45.0, 12.0, 8.0, source = "CashGenerationAI TP 15 / SL -8 / trail 8 from +12 / 45 min"),
        "TREASURY" to Design9077(15.0, 8.0, 45.0, 12.0, 8.0, source = "CashGenerationAI (treasury book) TP 15 / SL -8 / trail 8 from +12 / 45 min"),
        "QUALITY" to Design9077(25.0, 8.0, 60.0, source = "QualityTraderAI bootstrap TP 25 / SL -8 / 60 min"),
        "BLUECHIP" to Design9077(25.0, 8.0, 480.0, source = "BlueChipTraderAI bootstrap TP 25 / SL -8 / 8 h"),
        "DIP_HUNTER" to Design9077(20.0, 12.0, 360.0, source = "DipHunterAI bootstrap recovery 20 / SL -12 / 6 h"),
        "CORE" to Design9077(18.0, 6.0, 120.0, source = "no trader class: AdaptiveLaneReproof6684 seed TP 18 / SL -6 / 120 min"),
        "CYCLIC" to Design9077(14.0, 5.0, 90.0, source = "no trader class: AdaptiveLaneReproof6684 seed TP 14 / SL -5 / 90 min"),
    )

    data class Grade9077(val net: Double, val kind: String, val heldS: Long, val resS: Long,
        val entryMs9308: Long, val deadlineMs9308: Long, val quoteMs9308: Long, val witnessMs9308: Long)

    /**
     * Pure: [d] walked over [pts] (time, USD; oldest first) from a decision at [fromMs] to [untilMs] (the row's horizon), net
     * of [cost]. Null when the path has no point within a minute of the decision or a gap over [maxGapMs].
     */
    internal data class ReplayGrade9308(val grade: Grade9077?, val reason: String)

    internal fun grade9077(d: Design9077, pts: List<Pair<Long, Double>>, fromMs: Long, untilMs: Long, cost: Double, maxGapMs: Long): Grade9077? =
        gradeWithReason9308(d, pts, fromMs, untilMs, cost, maxGapMs).grade

    internal fun gradeWithReason9308(d: Design9077, pts: List<Pair<Long, Double>>, fromMs: Long, untilMs: Long,
                                     cost: Double, maxGapMs: Long): ReplayGrade9308 {
        fun unknown(reason: String) = ReplayGrade9308(null, reason)
        if (!cost.isFinite() || cost < 0.0 || fromMs < 0L || untilMs <= fromMs || maxGapMs < 0L ||
            d.holdMs <= 0L || !PathCompletion9308.ordered(pts)) return unknown("INVALID_INPUT")
        val i0 = pts.indexOfFirst { it.first in fromMs..minOf(untilMs, fromMs + 60_000L) && it.second.isFinite() && it.second > 0.0 }
        if (i0 < 0) return unknown("NO_ENTRY")
        val entry = pts[i0]
        if (entry.first > Long.MAX_VALUE - d.holdMs) return unknown("INVALID_INPUT")
        val deadline = entry.first + d.holdMs
        val end = minOf(untilMs, deadline)
        var i = i0
        while (i > 0 && pts[i - 1].first == entry.first) i--
        while (i < pts.size && pts[i].first == entry.first) {
            if (!pts[i].second.isFinite() || pts[i].second <= 0.0) return unknown("INVALID_PRICE")
            if (pts[i].second != entry.second) return unknown("AMBIGUOUS_TIME")
            i++
        }
        var lastPrice: Double? = entry.second
        var lastMin = entry.second; var lastMax = entry.second
        var hwm = 0.0; var prev = entry.first; var res = 0L; var deadChecked = false
        fun grade(net: Double, kind: String, exitMs: Long, quoteMs: Long, witnessMs: Long): ReplayGrade9308 =
            if (net.isFinite()) ReplayGrade9308(Grade9077(net, kind, (exitMs - entry.first) / 1000L, res / 1000L,
                entry.first, deadline, quoteMs, witnessMs), kind) else unknown("INVALID_RETURN")
        fun stopLine(highPct: Double): Double {
            if (d.trail == null || d.trailArm == null || highPct < d.trailArm) return -d.sl
            return maxOf(-d.sl, ((1.0 + highPct / 100.0) * (1.0 - d.trail / 100.0) - 1.0) * 100.0)
        }
        while (i < pts.size) {
            val t = pts[i].first
            if (t > untilMs) break
            if (t < prev) return unknown("INVALID_ORDER")
            var j = i
            var lo = Double.POSITIVE_INFINITY; var hi = 0.0
            while (j < pts.size && pts[j].first == t) {
                val px = pts[j].second
                if (!px.isFinite() || px <= 0.0) return unknown("INVALID_PRICE")
                lo = minOf(lo, px); hi = maxOf(hi, px); j++
            }
            val gap = t - prev
            if (gap > maxGapMs) return unknown("GAP")
            res = maxOf(res, gap)
            if (t > end) {
                if (!PathCompletion9308.witnessedHorizon(prev, t, end)) return unknown("STALE_HORIZON")
                val quote = lastPrice ?: return unknown("AMBIGUOUS_TIME")
                return grade((quote / entry.second - 1.0) * 100.0 - cost,
                    if (end < deadline) "OPEN_AT_HORIZON" else "TIME", end, prev, t)
            }
            // Every possible adjacent pair must preserve the existing 100x unit/basis guard.
            if (hi > minOf(lastMin, lo) * 100.0 || lastMax > lo * 100.0) return unknown("BASIS_ANOMALY")
            val lowPct = (lo / entry.second - 1.0) * 100.0
            val highPct = (hi / entry.second - 1.0) * 100.0
            if (!lowPct.isFinite() || !highPct.isFinite()) return unknown("INVALID_RETURN")
            val held = (t - entry.first) / 1000L
            val oldStop = stopLine(hwm)
            val nextHwm = maxOf(hwm, highPct)
            val possibleStop = stopLine(nextHwm)
            val checkDead = !deadChecked && d.deadMin != null && d.deadPct != null && held >= (d.deadMin * 60).toLong()
            if (lo == hi) {
                val pct = lowPct
                if (pct <= -d.sl) return grade(pct - cost, "SL", t, t, t)
                hwm = nextHwm
                if (d.trail != null && d.trailArm != null && hwm >= d.trailArm && pct <= stopLine(hwm))
                    return grade(pct - cost, "TRAIL", t, t, t)
                if (d.tp != null && pct >= d.tp) return grade(d.tp - cost, "TP", t, t, t)
                if (checkDead) {
                    deadChecked = true
                    if (pct < d.deadPct!!) return grade(pct - cost, "DEAD", t, t, t)
                }
                lastPrice = lo; lastMin = lo; lastMax = hi; prev = t
                if (t == end) return grade(pct - cost, if (end < deadline) "OPEN_AT_HORIZON" else "TIME", end, t, t)
            } else {
                // If every possible first quote hits the same target and none hits an existing stop, TP is invariant.
                if (d.tp != null && lowPct >= d.tp && lowPct > oldStop) return grade(d.tp - cost, "TP", t, t, t)
                if (t == end) return unknown("AMBIGUOUS_TIME")
                val possibleTarget = d.tp != null && highPct >= d.tp
                val possibleDead = checkDead && lowPct < d.deadPct!!
                if (lowPct > possibleStop && !possibleTarget && !possibleDead) {
                    // All orders survive with the same high/dead-check state; a later unique quote can price the exit.
                    hwm = nextHwm; if (checkDead) deadChecked = true
                    lastPrice = null; lastMin = lo; lastMax = hi; prev = t
                } else if (lowPct <= oldStop && !possibleTarget && !possibleDead) {
                    var exitPrice: Double? = null
                    for (k in i until j) {
                        val px = pts[k].second
                        if ((px / entry.second - 1.0) * 100.0 <= possibleStop) {
                            if (exitPrice != null && exitPrice != px) return unknown("AMBIGUOUS_TIME")
                            exitPrice = px
                        }
                    }
                    val px = exitPrice ?: return unknown("AMBIGUOUS_TIME")
                    val pct = (px / entry.second - 1.0) * 100.0
                    return grade(pct - cost, if (pct <= -d.sl) "SL" else "TRAIL", t, t, t)
                } else return unknown("AMBIGUOUS_TIME")
            }
            i = j
        }
        return unknown("OPEN")
    }

    private val ungraded = ConcurrentHashMap<String, AtomicLong>()
    private val stamped = AtomicLong(0L)
    private class Book { val adm = ArrayDeque<Double>(); val ref = ArrayDeque<Double>(); val young = ArrayDeque<Double>(); val old = ArrayDeque<Double>(); val caps = LinkedHashMap<String, ArrayDeque<Double>>()
        /** V5.0.9107 — the lane's admitted coins by market (MarketKey9107), on the lane's own exit. */
        val mkts = LinkedHashMap<String, ArrayDeque<Double>>() }
    private val books = ConcurrentHashMap<String, Book>()
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private const val KEEP_9077 = 2_000

    private fun skip9077(why: String) { ungraded.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet() }

    /** Pure: the standard horizon a lane's record is kept on — the shortest of 1 h / 4 h / 24 h that covers its hold. */
    internal fun recordHorizonMs9077(holdMs: Long): Long = when {
        holdMs <= 3_600_000L -> 3_600_000L
        holdMs <= 4L * 3_600_000L -> 4L * 3_600_000L
        else -> 24L * 3_600_000L
    }

    /** ResearchRows8877.note8877: [line] with its lane grade added (once), or as it was when the lane or the path cannot say. */
    internal fun stamp9077(line: String, pointsOf: (String) -> List<Pair<Long, Double>>? = { VaultFollow9076.points9077(it) }): String {
        if (line.contains("\"laneExit9077\":")) return line
        val o = ResearchRow9729.of(line)
        val lane = o.optString("lane")
        val d = DESIGNS_9077[lane] ?: return line
        val mint = o.optString("mint"); val t = o.optLong("t", 0L); val horizon = o.optLong("horizonMs", 0L)
        if (mint.isBlank() || t <= 0L || horizon <= 0L) return line
        fun unknown9308(reason: String): String {
            skip9077(reason)
            return line.trimEnd().dropLast(1) + ",\"laneExit9077\":{\"basis9286\":1,\"pathBasis9308\":\"${PathCompletion9308.BASIS}\"," +
                "\"kind\":\"UNKNOWN_PATH\",\"net\":null,\"reason9308\":\"$reason\",\"design\":\"${d.tag()}\"}}"
        }
        val pts = pointsOf(mint) ?: return unknown9308("NOT_FOLLOWED")
        val cost = if (o.isNull("cost")) Double.NaN else o.optDouble("cost", Double.NaN)
        val replay = gradeWithReason9308(d, pts, t, t + horizon, cost, 3L * VaultFollow9076.cadenceMs9076(horizon))
        val g = replay.grade ?: return unknown9308(replay.reason)
        stamped.incrementAndGet()
        if (horizon == recordHorizonMs9077(d.holdMs) && g.kind != "OPEN_AT_HORIZON") {
            val admitted = o.optBoolean("admitted", false)
            if (seen.size < 200_000 && seen.add("$mint|$lane|$admitted")) {
                val b = books.computeIfAbsent(lane) { Book() }
                synchronized(b) {
                    val q = if (admitted) b.adm else b.ref
                    q.addLast(g.net); while (q.size > KEEP_9077) q.removeFirst()
                    // V5.0.9080 — an admitted pump.fun launch by its age at the decision (the 12:18 paths: 70 % of admitted
                    // launch entries came after 60 s, and they did not pay on the lanes' own exits)
                    val age = if (o.isNull("age")) Double.NaN else o.optDouble("age", Double.NaN)
                    if (admitted && age.isFinite() && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) {
                        val band = if (age < 1.0) b.young else b.old
                        band.addLast(g.net); while (band.size > KEEP_9077) band.removeFirst()
                    }
                    // V5.0.9107 — every admitted coin by the market it trades in (the row's own stamp)
                    val mkt = o.optString("mkt9107")
                    if (admitted && mkt.isNotBlank()) {
                        val q = b.mkts.getOrPut(mkt) { ArrayDeque() }
                        q.addLast(g.net); while (q.size > KEEP_9077) q.removeFirst()
                    }
                    // V5.0.9088 — an admitted pump.fun coin by its market cap at the decision
                    val mcap = if (o.isNull("mcap")) Double.NaN else o.optDouble("mcap", Double.NaN)
                    if (admitted && mcap.isFinite() && mcap > 0.0 && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) {
                        val q = b.caps.getOrPut(capBand9088(mcap)) { ArrayDeque() }
                        q.addLast(g.net); while (q.size > KEEP_9077) q.removeFirst()
                    }
                }
            }
        }
        fun n(v: Double) = "%.4g".format(java.util.Locale.US, v)
        return line.trimEnd().dropLast(1) + ",\"laneExit9077\":{\"basis9286\":1,\"net\":${n(g.net)},\"kind\":\"${g.kind}\",\"heldS\":${g.heldS}," +
            "\"resS\":${g.resS},\"pathBasis9308\":\"${PathCompletion9308.BASIS}\",\"entryMs9308\":${g.entryMs9308}," +
            "\"deadlineMs9308\":${g.deadlineMs9308},\"quoteMs9308\":${g.quoteMs9308},\"witnessMs9308\":${g.witnessMs9308},\"design\":\"${d.tag()}\"}}"
    }

    /** Pure: n, mean +- standard error, median and win share of [v]. */
    internal fun summary9077(v: List<Double>): String {
        if (v.isEmpty()) return "n0"
        val m = v.average()
        val se = if (v.size > 1) kotlin.math.sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1) / v.size) else 0.0
        val s = v.sorted(); val med = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
        fun f(x: Double) = "%+.1f".format(java.util.Locale.US, x)
        return "n${v.size} ${f(m)}±${"%.1f".format(java.util.Locale.US, se)} med${f(med)} win${100 * v.count { it > 0.0 } / v.size}%"
    }

    fun statusLine9077(): String {
        val body = books.entries.sortedBy { it.key }.joinToString(" ") { (lane, b) ->
            val (a, r) = synchronized(b) { b.adm.toList() to b.ref.toList() }
            val (y, o) = synchronized(b) { b.young.toList() to b.old.toList() }
            val caps = synchronized(b) { CAP_BANDS_9088.mapNotNull { k -> b.caps[k]?.toList()?.let { k to it } } }
            val mkts = synchronized(b) { b.mkts.map { it.key to it.value.toList() } }
            "$lane[${DESIGNS_9077[lane]?.tag()}]{admitted ${summary9077(a)} | refused ${summary9077(r)} | launch<60s ${summary9077(y)} | launch60s+ ${summary9077(o)}" +
                caps.joinToString("") { (k, v) -> " | cap$k ${summary9077(v)}" } +
                mkts.joinToString("") { (k, v) -> " | mkt:$k ${summary9077(v)}" } + "}"
        }.ifBlank { "-" }
        return "laneGrade9077[rowsGraded=${stamped.get()} ungraded{${ungraded.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} $body " +
            "rule=each coin's first decision per lane, graded on the lane's own target/stop/trail/hold over its witnessed chain path, net of cost]"
    }

    // ── V5.0.9088 §EACH_CAP_BAND_ON_THE_LANES_OWN_EXIT — 29 Nov journal, trade by trade: launches bought under $10k cap
    //    went 14 trades, 3 wins, -0.076 SOL (four of the nine trades that lost 20 %+: E6vL $4k, Manul $3k, 6PZR $7k, EFaQ
    //    $6k — at that cap one dump moves the curve 40 % in a transaction), $10-30k went 18 trades, +0.075 SOL with both
    //    big runners. Each lane's admitted pump.fun coins are kept by cap band on the lane's own exit; a band that loses
    //    (n >= 20, mean + SE < 0) while another band of the lane pays joins the fixes. A record, not a door. ──
    internal val CAP_BANDS_9088 = listOf("<10k", "10-30k", "30-100k", "100k+")

    /** Pure: the cap band of [mcapUsd]. */
    internal fun capBand9088(mcapUsd: Double): String = when {
        mcapUsd < 10_000.0 -> "<10k"
        mcapUsd < 30_000.0 -> "10-30k"
        mcapUsd < 100_000.0 -> "30-100k"
        else -> "100k+"
    }

    /** Pure: [v] loses on the lane's exit (n >= 20, mean + SE < 0). */
    internal fun bandLoses9088(v: List<Double>): Boolean {
        if (v.size < 20) return false
        val m = v.average()
        return m + kotlin.math.sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1) / v.size) < 0.0
    }

    /** Pure (V5.0.9080): a lane's post-60 s launch entries lose on its own exit (n >= 30, mean + SE < 0). */
    internal fun lateEntriesLose9080(v: List<Double>): Boolean {
        if (v.size < 30) return false
        val m = v.average()
        val se = kotlin.math.sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1) / v.size)
        return m + se < 0.0
    }

    /** TradePath9074 (V5.0.9080): each lane whose post-60 s launch entries lose joins the brief's fixes, beside its young ones. */
    fun fixes9080(fixes: MutableList<com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438>) {
        for ((lane, b) in books) {
            val (y, o) = synchronized(b) { b.young.toList() to b.old.toList() }
            val caps = synchronized(b) { b.caps.mapValues { it.value.toList() } }
            for ((band, v) in caps) if (bandLoses9088(v) && caps.any { (k, w) -> k != band && w.size >= 10 && w.average() > 0.0 })
                fixes += com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438(4_500.0, "ENTRY",
                    "$lane's launches bought at cap $band lose on its own exit (${DESIGNS_9077[lane]?.tag()}): ${summary9077(v)} while " +
                        caps.filter { it.key != band && it.value.size >= 10 && it.value.average() > 0.0 }.entries.joinToString(", ") { "cap${it.key} ${summary9077(it.value)}" } +
                        " -> that band's entries come in where one dump moves the curve past any exit")
            // V5.0.9107 — a market the lane loses in on its own exit while it pays in another: the lane needs its own tuning there
            val mkts = synchronized(b) { b.mkts.mapValues { it.value.toList() } }
            for ((mkt, v) in mkts) if (bandLoses9088(v) && mkts.any { (k, w) -> k != mkt && w.size >= 10 && w.average() > 0.0 })
                fixes += com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438(4_600.0, "MARKET",
                    "$lane loses in market $mkt on its own exit (${DESIGNS_9077[lane]?.tag()}): ${summary9077(v)} while " +
                        mkts.filter { it.key != mkt && it.value.size >= 10 && it.value.average() > 0.0 }.entries.joinToString(", ") { "${it.key} ${summary9077(it.value)}" } +
                        " -> re-tune the lane's entry and exit for that market from its own rows (mkt9107)")
            if (!lateEntriesLose9080(o)) continue
            fixes += com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438(5_000.0, "ENTRY",
                "$lane's launch entries after 60 s lose on its own exit (${DESIGNS_9077[lane]?.tag()}): ${summary9077(o)} vs under 60 s ${summary9077(y)} " +
                    "-> the entry comes too late for the lane's design (heard-to-decision, 0 ACCEPTANCE)")
        }
    }

    internal fun resetForTest9077() { ungraded.clear(); stamped.set(0L); books.clear(); seen.clear() }
}
