package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9636 §AN_EXIT_THAT_PROVES_ITSELF_ON_LATER_COINS_RUNS_LIVE (R191). Owner, 19 December 2026, choosing "Promote
 * automatically, after proof": "over time win rate should improve, wins should get bigger ... the data shows it does none of
 * that". The 9631 report: hunterShadow9375 graded 24,412 coins and scored HOLD +11.6 % against the R10 reference +7.1 %, yet
 * every live position kept CoinExit9452 because nothing let a book that beats it act.
 *
 * Each graded coin's first-watch row (HunterShadow9375 entry W+1: every exit arm on the same coin, at live costs) is kept in
 * order (newest [MAX_ROWS_9636], persisted). Every [EVAL_EVERY_9636] coins:
 *   train = the oldest 60 %, test = the newest 40 % (walk-forward: the choice never sees the coins that test it);
 *   the candidate is the simple arm (no ladder, stop <= 20 %) with the best train mean;
 *   it is PROMOTED when, on the test coins, its paired lead over the live exit (PC9452, the same coins) has a lower bound
 *   (mean - 2 SE) above zero over >= [MIN_TEST_9636] coins AND its own test mean is positive after costs;
 *   a promoted arm is DEMOTED once its paired lead over the newest [RECENT_9636] coins is no longer positive.
 * A promoted arm replaces CoinExit9452's green and loss side on the live positions that exit owns (its stop, its trail, its
 * hour); the lifecycle hold past +100 %, catastrophe stops and money-safety exits are untouched.
 */
object ExitPromotion9636 {
    internal const val MAX_ROWS_9636 = 3_000
    internal const val MIN_ROWS_9636 = 400
    internal const val MIN_TEST_9636 = 150
    internal const val RECENT_9636 = 200
    internal const val EVAL_EVERY_9636 = 10
    internal const val MAX_STOP_9636 = 0.20
    internal const val HOUR_MS_9636 = 3_600_000L
    private const val FILE_9636 = "exit_promotion_9636.bin"

    class Arm9636(val name: String, val stop: Double, val armPct: Double, val give: Double, val maxBars: Int)
    internal class Verdict9636(val candidate: Int, val trainMean: Double, val testN: Int, val testLead: Double, val testLcb: Double,
                      val testMean: Double, val promote: Boolean)

    private val rows = ArrayDeque<FloatArray>()
    @Volatile private var loaded = false
    @Volatile private var promotedName: String? = null
    private var sinceEval = 0
    private val promotions = AtomicLong(0); private val demotions = AtomicLong(0); private val liveExits = AtomicLong(0)
    @Volatile private var lastVerdict = "-"

    private fun exits() = HunterShadow9375.EXITS
    private fun liveIdx() = exits().indexOfFirst { it.perCoin }
    private fun candidates(): List<Int> = exits().indices.filter { val x = exits()[it]; !x.perCoin && x.part == 0.0 && x.moon == 0.0 && x.stop <= MAX_STOP_9636 }

    /** Pure: walk-forward verdict on [rs] (oldest first; each row = every exit arm's net % on one coin). */
    internal fun verdict9636(rs: List<FloatArray>, live: Int, cands: List<Int>): Verdict9636? {
        val usable = rs.filter { live in it.indices && it[live].isFinite() }
        if (usable.size < MIN_ROWS_9636 || cands.isEmpty()) return null
        val split = (usable.size * 0.6).toInt()
        val train = usable.subList(0, split); val test = usable.subList(split, usable.size)
        fun mean(xs: List<Double>) = if (xs.isEmpty()) Double.NEGATIVE_INFINITY else xs.average()
        val best = cands.maxByOrNull { c -> mean(train.mapNotNull { r -> r.getOrNull(c)?.toDouble()?.takeIf { it.isFinite() } }) } ?: return null
        val trainMean = mean(train.mapNotNull { r -> r.getOrNull(best)?.toDouble()?.takeIf { it.isFinite() } })
        val paired = test.filter { it.getOrNull(best)?.isFinite() == true }
        val d = paired.map { (it[best] - it[live]).toDouble() }
        if (d.size < 2) return Verdict9636(best, trainMean, d.size, Double.NaN, Double.NaN, Double.NaN, false)
        val m = d.average()
        val se = kotlin.math.sqrt(d.sumOf { (it - m) * (it - m) } / (d.size - 1) / d.size)
        val testMean = paired.map { it[best].toDouble() }.average()
        val promote = d.size >= MIN_TEST_9636 && m - 2.0 * se > 0.0 && testMean > 0.0
        return Verdict9636(best, trainMean, d.size, m, m - 2.0 * se, testMean, promote)
    }

    /** Pure: does promoted arm [p] still lead the live exit over the newest [RECENT_9636] coins of [rs]? */
    internal fun stillLeads9636(rs: List<FloatArray>, p: Int, live: Int): Boolean {
        val d = rs.asReversed().asSequence().filter { live in it.indices && p in it.indices && it[live].isFinite() && it[p].isFinite() }
            .take(RECENT_9636).map { (it[p] - it[live]).toDouble() }.toList()
        return d.size < RECENT_9636 / 2 || d.average() > 0.0
    }

    /** Pure: the promoted arm's exit at gross [g] (%), peak gross [peak] (%), [ageMs] since entry: (reason, fraction) or null. */
    fun decide9636(a: Arm9636, g: Double, peak: Double, ageMs: Long, stopReason: String, trailReason: String): Pair<String, Double>? {
        if (!g.isFinite()) return null
        val pk = if (peak.isFinite()) maxOf(peak, g) else g
        if (g <= -a.stop * 100.0) return "${stopReason}_PROMOTED9636_${a.name}_${g.toInt()}PCT" to 1.0
        if (pk >= a.armPct && (1.0 + g / 100.0) <= (1.0 + pk / 100.0) * (1.0 - a.give)) return "${trailReason}_PROMOTED9636_${a.name}_${pk.toInt()}PK_${g.toInt()}PCT" to 1.0
        val limitMs = if (a.maxBars > 0) a.maxBars * 10_000L else HOUR_MS_9636
        if (ageMs >= limitMs) return "${trailReason}_PROMOTED9636_${a.name}_TIME_${g.toInt()}PCT" to 1.0
        return null
    }

    /** The promoted arm, or null while the live exit stands. */
    @Volatile private var armCache: Arm9636? = null
    fun promoted9636(): Arm9636? {
        load()
        val n = promotedName ?: return null
        armCache?.takeIf { it.name == n }?.let { return it }
        val x = exits().firstOrNull { it.name == n } ?: return null
        return Arm9636(x.name, x.stop, x.armPct, x.give, x.maxBars).also { armCache = it }
    }

    fun noteLiveExit9636() { liveExits.incrementAndGet() }

    /** HunterShadow9375.grade9375: one graded coin's first-watch row (every exit arm's net %). */
    fun record9636(row: DoubleArray) {
        try {
            load()
            val f = FloatArray(row.size) { row[it].toFloat() }
            val snapshot = synchronized(rows) {
                rows.addLast(f); while (rows.size > MAX_ROWS_9636) rows.removeFirst()
                if (++sinceEval < EVAL_EVERY_9636) return
                sinceEval = 0
                rows.toList()
            }
            evaluate(snapshot)
            save(snapshot)
        } catch (_: Throwable) {}
    }

    private fun evaluate(rs: List<FloatArray>) {
        val live = liveIdx(); if (live < 0) return
        val cur = promotedName?.let { n -> exits().indexOfFirst { it.name == n } }?.takeIf { it >= 0 }
        if (cur != null && !stillLeads9636(rs, cur, live)) {
            promotedName = null; demotions.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_DEMOTED_9636") } catch (_: Throwable) {}
        }
        val v = verdict9636(rs, live, candidates()) ?: return
        lastVerdict = "cand=${exits()[v.candidate].name} train${f(v.trainMean)} testN=${v.testN} lead${f(v.testLead)} lcb${f(v.testLcb)} " +
            "testMean${f(v.testMean)} pass=${v.promote}"
        if (v.promote && promotedName != exits()[v.candidate].name) {
            promotedName = exits()[v.candidate].name; promotions.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_PROMOTED_9636") } catch (_: Throwable) {}
        }
    }

    private fun f(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"

    private fun file() = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9636) } } catch (_: Throwable) { null }

    private fun load() {
        if (loaded) return
        synchronized(rows) {
            if (loaded) return
            loaded = true
            try {
                val fl = file()?.takeIf { it.exists() } ?: return
                java.io.DataInputStream(java.io.BufferedInputStream(fl.inputStream())).use { inp ->
                    val name = inp.readUTF(); promotedName = name.ifBlank { null }
                    val n = inp.readInt(); val w = inp.readInt()
                    if (w != exits().size || n !in 0..MAX_ROWS_9636) return
                    repeat(n) { rows.addLast(FloatArray(w) { inp.readFloat() }) }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun save(rs: List<FloatArray>) {
        try {
            val fl = file() ?: return
            val tmp = java.io.File(fl.parentFile, "$FILE_9636.tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream())).use { out ->
                out.writeUTF(promotedName ?: ""); out.writeInt(rs.size); out.writeInt(exits().size)
                for (r in rs) for (i in 0 until exits().size) out.writeFloat(r.getOrElse(i) { Float.NaN })
            }
            tmp.renameTo(fl)
        } catch (_: Throwable) {}
    }

    fun line9636(): String {
        load()
        return "exitPromotion9636{rows=${synchronized(rows) { rows.size }} live=${promotedName ?: "PC9452(incumbent)"} promotions=${promotions.get()} " +
            "demotions=${demotions.get()} promotedExits=${liveExits.get()} minRows=$MIN_ROWS_9636 minTest=$MIN_TEST_9636 last{$lastVerdict}}"
    }
}
