package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9078 §EVERY_HAND_SET_FILTER_ON_ITS_LANES_OWN_GRADE — owner, 29 Nov 17:36: "same as the filters hunters etc."
 *
 * The 12:18 filter table (research rows, coin level): the lanes' refusals fall into three groups — refusing coins that
 * do not move, refusing at the base rate, and refusing the volatile coins that hold the runners — and nothing measured a
 * filter against the very lane it guards, on that lane's own exit. The Cortex veto audit (8006) grades refusals on its
 * fixed label and stands aside wherever the native lane owns selection (8506). This ledger takes every research row that
 * carries a lane grade (LaneGrade9077, the lane's own target / stop / trail / hold on the witnessed chain path) and
 * keeps, per lane, its passed coins and, per native rule, the coins that rule refused — one decision per coin. A rule
 * REFUSES_WINNERS when, on [MIN_COINS_9078] or more refused coins, its refused coins grade positive (mean - SE > 0) and at
 * or above the lane's passed coins in BOTH halves of the record (split at the median decision time). Such a rule stands
 * down exactly as a veto the audit retires (SpecialistBrainBridge7542's native review and BotService's buy door), only
 * where 8048 allows a rule to adapt (NativeLaneConstraints8521.mayAdapt8521: never safety, rug, dev, sellability,
 * liquidity, cap, age, data or the LP rule) and never for a word in [NEVER_9078]. The FDG, the admission, the economics
 * and the buy door still decide. A flagged rule 8048 may not retire is reported for a re-tune, not changed.
 */
object FilterLedger9078 {
    internal const val MIN_COINS_9078 = 100
    private const val KEEP_9078 = 3_000
    private const val RECHECK_MS_9078 = 5L * 60_000L
    /** Belt and braces beside mayAdapt8521: nothing about safety, sellability or the pool is ever stood down here. */
    internal val NEVER_9078 = listOf("SAFETY", "RUG", "FREEZE", "MINT_AUTH", "TOKEN_2022", "TOKEN2022", "T22", "HOSTILE", "HONEYPOT",
        "SELLAB", "UNSELLABLE", "MAYHEM", "BLACKLIST", "LP_", "LPSTATE", "LIQ", "HOLDER", "RUGCHECK", "EXIT_SAFE", "DEV", "BUNDLE")

    private class Side { val t = ArrayList<Long>(); val net = ArrayList<Double>() }
    private val passed = ConcurrentHashMap<String, Side>()
    private val refused = ConcurrentHashMap<String, Side>()   // "RULE@LANE"
    private val seen = HashedKeys9218()   // V5.0.9218 — was a set of `mint|lane|rule` Strings (5.3-5.7 MB held, 400,000-key ceiling)
    private val verdicts = ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private val retired = ConcurrentHashMap<String, AtomicLong>()
    private val learned = AtomicLong(0L)

    private fun add(map: ConcurrentHashMap<String, Side>, key: String, t: Long, net: Double) {
        val s = map.computeIfAbsent(key) { Side() }
        synchronized(s) {
            s.t.add(t); s.net.add(net)
            if (s.t.size > KEEP_9078) { s.t.removeAt(0); s.net.removeAt(0) }
        }
    }

    // The record outlives a restart: on the first row of a run the research file's lane-graded rows are read once, on a
    // low-priority daemon thread (a cheap text test before any parse), so a filter keeps its 100+ coins across restarts.
    private val loading9078 = java.util.concurrent.atomic.AtomicBoolean(false)
    // V5.0.9385 — read by the one shared scan (ResearchScan9385), the device's file only, each wanted row parsed once.
    @Volatile private var loaded9385 = false
    /** V5.0.9449 — ResearchScan9385's first run asks every pocket to join its one read (this ledger's own load trigger). */
    internal fun join9449() = ensureLoaded9078()

    private fun ensureLoaded9078() {
        if (!loading9078.compareAndSet(false, true)) return
        // V5.0.9957 — the ledger's own record comes back from its compact file (filter_ledger_9957.bin: each book's times and
        //    nets and the counted-coin hashes, a few MB at most) instead of parsing the whole research file at every start: on
        //    5.0.9955 that parse was the one reader left in ResearchScan9385 and cost 1,202 MB of its own allocation (3,039 MB
        //    process) in the first two minutes. With no file yet (first start of this build) it reads the research file once,
        //    then keeps the file; the one-time coin grade import the scan carried runs here too.
        if (loadSnapshot9957()) {
            loaded9385 = true
            try { ResearchRows8877.file8877()?.takeIf { it.isFile }?.let { CoinGrades9286.importRetained(it) } } catch (_: Throwable) {}
            return
        }
        ResearchScan9385.register9385(scan9385)
        ResearchScan9385.request9385()
    }

    internal const val SNAP_FILE_9957 = "filter_ledger_9957.bin"
    private const val SNAP_MAGIC_9957 = 0x464C9957
    private const val SAVE_EVERY_MS_9957 = 60_000L
    private val savedAt9957 = AtomicLong(0L)
    private val saving9957 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun snapFile9957(): java.io.File? = try { ResearchRows8877.file8877()?.parentFile?.let { java.io.File(it, SNAP_FILE_9957) } } catch (_: Throwable) { null }

    /** The ledger's whole record as written to its file: both books and the counted-coin hashes. */
    internal fun write9957(out: java.io.DataOutputStream) {
        out.writeInt(SNAP_MAGIC_9957)
        for (m in listOf(passed, refused)) {
            val entries = m.entries.toList()
            out.writeInt(entries.size)
            for ((k, side) in entries) {
                out.writeUTF(k)
                synchronized(side) {
                    out.writeInt(side.t.size)
                    for (i in side.t.indices) { out.writeLong(side.t[i]); out.writeDouble(side.net[i]) }
                }
            }
        }
        val hashes = seen.toArray9957()
        out.writeInt(hashes.size)
        for (h in hashes) out.writeLong(h)
        out.writeLong(learned.get())
    }

    /** Restores what [write9957] wrote into an empty ledger. False (and nothing kept) on any other content. */
    internal fun read9957(input: java.io.DataInputStream): Boolean {
        if (input.readInt() != SNAP_MAGIC_9957) return false
        val books = ArrayList<Map<String, Side>>(2)
        repeat(2) {
            val m = HashMap<String, Side>()
            repeat(input.readInt()) {
                val k = input.readUTF(); val side = Side(); val n = input.readInt()
                repeat(n) { side.t.add(input.readLong()); side.net.add(input.readDouble()) }
                m[k] = side
            }
            books.add(m)
        }
        val hashes = LongArray(input.readInt()) { input.readLong() }
        val n = input.readLong()
        passed.putAll(books[0]); refused.putAll(books[1])
        for (h in hashes) seen.add(h)
        learned.set(n)
        return true
    }

    private fun loadSnapshot9957(): Boolean {
        val f = snapFile9957()?.takeIf { it.isFile } ?: return false
        return try {
            java.io.DataInputStream(java.io.BufferedInputStream(f.inputStream(), 1 shl 16)).use { read9957(it) }
        } catch (_: Throwable) { resetForTest9078(); false }
    }

    /** Writes the record at most once a minute (and once a full read ends), on its own low-priority thread, via a temp file. */
    private fun save9957(force: Boolean) {
        if (!loaded9385) return
        val now = System.currentTimeMillis(); val last = savedAt9957.get()
        if (!force && now - last < SAVE_EVERY_MS_9957) return
        if (!savedAt9957.compareAndSet(last, now) || !saving9957.compareAndSet(false, true)) return
        Thread({
            try {
                val f = snapFile9957() ?: return@Thread
                val tmp = java.io.File(f.parentFile, "$SNAP_FILE_9957.tmp")
                java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 1 shl 16)).use { write9957(it) }
                if (!tmp.renameTo(f)) tmp.delete()
            } catch (_: Throwable) {} finally { saving9957.set(false) }
        }, "filter-ledger-save").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private val scan9385 = ResearchScan9385.Consumer("filterLedger", seed = false,
        wants = { !loaded9385 },
        line = { l, o, _ -> if (wanted9385(l)) o()?.let { learnRow9385(it) } },
        done = { ok -> if (ok) { loaded9385 = true; save9957(true) } else loading9078.set(false) })

    /** Pure: the cheap text test a row must pass before it is parsed. */
    internal fun wanted9385(line: String): Boolean = line.contains("\"laneExit9077\":") && line.contains("NATIVE_")

    /**
     * V5.0.9107 / 9110 — the book a coin's row is kept in: its lane, or "<lane>~PAIRED" for a pump.fun coin quoted in another
     * asset (MarketKey9107). A rule that refuses a lane's winners on SOL-curve coins says nothing yet about paired ones; each
     * stands down on its own record only.
     */
    internal fun book9110(lane: String, market: String): String =
        if (com.lifecyclebot.network.MarketKey9107.paired9107(market)) lane + PAIRED_BOOK_9744 else lane
    internal const val PAIRED_BOOK_9744 = "~PAIRED"

    /** ResearchRows8877.note8877: one row with its lane grade. A native lane's pass or one rule's refusal, once per coin. */
    fun learn9078(line: String, load: Boolean = true) {
        if (load) ensureLoaded9078()
        if (!wanted9385(line)) return
        val o = try { ResearchRow9729.of(line) } catch (_: Throwable) { return }
        learnRow9385(o)
    }

    /** One parsed row (from [learn9078] or the shared scan). */
    private fun learnRow9385(o: JSONObject) {
        val net = CoinGrades9286.modeledNet9290(o) ?: return
        if (!net.isFinite()) return
        val lane = book9110(o.optString("lane").trim().uppercase(), o.optString("mkt9107")); val mint = ResearchAsset9085.identity(o); val t = o.optLong("t", 0L)
        if (lane.isBlank() || mint.isBlank() || t <= 0L) return
        val reason = ResearchEvidence9043.originalReason9043(o)
        val rule = if (o.optBoolean("admitted", false)) "PASS" else "NATIVE_" + com.lifecyclebot.engine.DecisionReasons8031.rule8031(reason.removePrefix("NATIVE_"))
        if (!reason.startsWith("NATIVE_")) return
        if (seen.size >= 400_000 || !seen.add(HashedKeys9218.hash9218(mint, lane, rule))) return
        if (rule == "PASS") add(passed, lane, t, net) else add(refused, "$rule@$lane", t, net)
        learned.incrementAndGet()
        save9957(false)
    }

    data class Read9078(val n: Int, val mean: Double, val se: Double, val half1: Double, val half2: Double,
                        val pass1: Double, val pass2: Double, val passN: Int)

    private fun mean(v: List<Double>) = if (v.isEmpty()) Double.NaN else v.average()

    /** Pure: the read of refused ([rt], [rn]) against passed ([pt], [pn]) coins, halves split at the refused coins' median time. */
    internal fun read9078(rt: List<Long>, rn: List<Double>, pt: List<Long>, pn: List<Double>): Read9078 {
        val m = mean(rn)
        val se = if (rn.size > 1) kotlin.math.sqrt(rn.sumOf { (it - m) * (it - m) } / (rn.size - 1) / rn.size) else Double.NaN
        val cut = rt.sorted().let { if (it.isEmpty()) 0L else it[it.size / 2] }
        val r1 = rn.filterIndexed { i, _ -> rt[i] < cut }; val r2 = rn.filterIndexed { i, _ -> rt[i] >= cut }
        val p1 = pn.filterIndexed { i, _ -> pt[i] < cut }; val p2 = pn.filterIndexed { i, _ -> pt[i] >= cut }
        return Read9078(rn.size, m, se, mean(r1), mean(r2), mean(p1), mean(p2), pn.size)
    }

    /** Pure: does the read show a rule refusing its lane's winners? (A half with no passed coins compares against zero.) */
    internal fun refusesWinners9078(r: Read9078): Boolean {
        if (r.n < MIN_COINS_9078 || !r.se.isFinite() || !(r.mean - r.se > 0.0)) return false
        fun beats(refusedHalf: Double, passHalf: Double) = refusedHalf.isFinite() && refusedHalf > 0.0 && refusedHalf >= (if (passHalf.isFinite()) passHalf else 0.0)
        return beats(r.half1, r.pass1) && beats(r.half2, r.pass2)
    }

    /** Pure: may this rule be stood down here at all? */
    internal fun standable9078(rule: String): Boolean =
        NEVER_9078.none { rule.uppercase().contains(it) } && (try { com.lifecyclebot.engine.NativeLaneConstraints8521.mayAdapt8521(rule.removePrefix("NATIVE_")) } catch (_: Throwable) { false })

    private fun readOf(rule: String, lane: String): Read9078? {
        val r = refused["$rule@$lane"] ?: return null
        val p = passed[lane]
        val (rt, rn) = synchronized(r) { ArrayList(r.t) to ArrayList(r.net) }
        val passPair: Pair<List<Long>, List<Double>> = if (p == null) emptyList<Long>() to emptyList<Double>() else synchronized(p) { p.t.toList() to p.net.toList() }
        val (pt, pn) = passPair
        return read9078(rt, rn, pt, pn)
    }

    /**
     * SpecialistBrainBridge7542 (the native review) and BotService (the buy door): the lane's own graded record proves
     * [reason]'s rule refuses its winners, and the rule may stand down. Cached [RECHECK_MS_9078].
     */
    fun refusesWinners9078(reason: String, lane: String, nowMs: Long = System.currentTimeMillis(),
                           /** V5.0.9110 — the coin asked about: a paired coin is read on its lane's paired book. */
                           mint9110: String = ""): Boolean {
        val l = book9110(lane.trim().uppercase(), if (mint9110.isBlank()) "" else com.lifecyclebot.network.MarketKey9107.of9107(mint9110))
        val rule = if (reason.startsWith("NATIVE_")) reason else "NATIVE_" + com.lifecyclebot.engine.DecisionReasons8031.rule8031(reason)
        val key = "$rule@$l"
        verdicts[key]?.let { (at, v) -> if (nowMs - at < RECHECK_MS_9078) { if (v) retired.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet(); return v } }
        // V5.0.9744 — a paired coin whose lane has not yet graded [MIN_COINS_9078] paired coins on this rule is read on the
        // lane's pump.fun record (LanePocket8934.pairedParent9744: unknown is not "the rule holds"); then only on its own.
        val own = readOf(rule, l)
        val read = if (l.endsWith(PAIRED_BOOK_9744) && (own == null || own.n < MIN_COINS_9078)) readOf(rule, l.removeSuffix(PAIRED_BOOK_9744)) else own
        val v = standable9078(rule) && (read?.let { refusesWinners9078(it) } ?: false)
        verdicts[key] = nowMs to v
        if (v) retired.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        return v
    }

    private fun f(x: Double) = if (x.isFinite()) "%+.1f".format(java.util.Locale.US, x) else "-"

    /** Report: per lane, its passed coins and its largest refusing rules, each with its halves and what the ledger made of it. */
    fun statusLine9078(): String {
        val lanes = (passed.keys + refused.keys.map { it.substringAfter('@') }).distinct().sorted()
        val body = lanes.joinToString(" ") { lane ->
            val p = passed[lane]?.let { s -> synchronized(s) { ArrayList(s.net) } } ?: emptyList()
            val rules = refused.keys.filter { it.endsWith("@$lane") }.mapNotNull { k ->
                val rule = k.substringBefore('@'); readOf(rule, lane)?.let { rule to it } }.sortedByDescending { it.second.n }.take(4)
            "$lane{pass n${p.size} ${f(mean(p))} | " + rules.joinToString(" | ") { (rule, r) ->
                val flag = if (!refusesWinners9078(r)) "" else if (standable9078(rule)) " STANDS_DOWN" else " RE-TUNE(not adaptable)"
                "${rule.removePrefix("NATIVE_").take(28)} n${r.n} ${f(r.mean)}±${"%.1f".format(java.util.Locale.US, r.se.takeIf { it.isFinite() } ?: 0.0)} halves ${f(r.half1)}/${f(r.half2)} vs pass ${f(r.pass1)}/${f(r.pass2)}$flag"
            } + "}"
        }.ifBlank { "-" }
        return "filterLedger9078[coins=${learned.get()} $body stoodDown{${retired.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} " +
            "rule=a native rule refusing $MIN_COINS_9078+ coins that grade positive (mean-SE>0) and at or above the lane's passes in both halves, on the lane's own exit, stands down where 8048 lets a rule adapt]"
    }

    /** TradePath9074: a flagged rule joins the brief's fixes (a stood-down rule is a note; one that may not adapt is a re-tune). */
    fun fixes9078(fixes: MutableList<com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438>) {
        for (k in refused.keys) {
            val rule = k.substringBefore('@'); val lane = k.substringAfter('@')
            val r = readOf(rule, lane) ?: continue
            if (!refusesWinners9078(r)) continue
            fixes += com.lifecyclebot.engine.DiagnosisBrief8438.Fix8438(if (standable9078(rule)) 3_000.0 else 6_000.0, "FILTER",
                "$rule@$lane refuses its lane's winners on the lane's own exit: refused n${r.n} ${f(r.mean)} (halves ${f(r.half1)}/${f(r.half2)}) " +
                    "vs passed ${f(r.pass1)}/${f(r.pass2)} -> " + if (standable9078(rule)) "stood down (FilterLedger9078)" else "re-tune the rule (8048 may not adapt it)")
        }
    }

    internal fun resetForTest9078() { passed.clear(); refused.clear(); seen.clear(); verdicts.clear(); retired.clear(); learned.set(0L) }
}

