package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9844 §ONE_LAUNCHER_ONE_LEADER (R306, R307) — owner, 29 Dec 2026 03:19: "honestly just build all that in rust bro"; "the
 * lab can keep finding and building the list". The lab's second and third finds (lab/LAB_NOTES.md #2 and #3), read from each
 * launch's own facts. The verdict itself is computed in Rust (native/aate_core/src/copies.rs); this file keeps the launches the
 * phone heard in the last hour as rows for it, and answers the buy path.
 *
 * R306 COPY FARM: the same ticker launched 3+ times within an hour with the same opening cap (within 1 SOL, over 29 SOL: a dev
 *   buy) is one launcher repeating a template with its own buyers. Every copy from the third is refused. 27-28 Dec reports, rows
 *   dated from each report's capture time: 25 copies refused (hedwig at 66 and 79 SOL, 2027 at 83, tapp at 79, falcon9 at 83);
 *   none ran 4x. One reached 3.9x on its hunter row, 2027 FdUW1r7p at 70 s, and its W+1 shadow printed +263% unproven.
 * R307 COPY WAR: 2+ launches of a ticker inside 20 minutes (not a farm, not one same-second burst) is a narrative arriving. Of
 *   the copies born in the wave's first 10 minutes, the one with the most distinct buyers at its 15 s cut leads; every other
 *   copy is refused. Same rows, decided on what was known at each launch: leaders NORA HBmEsQ (x17.8), RADIUM Bwt9tT (x6.2),
 *   CASTRO 6FHoeW (x8.6) stay buyable; 105 followers that did not run are refused, among them HUSS EqpYoQ3n, which paper
 *   bought and closed at -42.4 %. One follower ran: Hedwig 4tEE3K (x5.6 at 57 min; the hunter picked it, W+1 +356 %). It is
 *   refused under this rule, the one runner it costs on these reports.
 * A copy that is in a wave's first 10 minutes waits for its own 15 s buyers before it can be bought; one whose ticker already has
 * same-cap copies waits for its opening cap (the first 10 s bar). NORA GKaiFvu2, paper-bought at 3 s (x1.01, +47.0 %), was at
 * x1.03 at 15 s. A launch the phone did not hear from birth (8LfGm2V7, a protected winner, first heard an hour after its
 * birth) has no row and is never refused here. Nothing applies after the coin's first hour.
 *
 * Unproven: the hunter rows list runners, signal coins and picks, not every launch, so a wave on the phone can hold copies these
 * reports never printed; the counts above are the printed coins only.
 */
object CopyLaunch9844 {
    // V5.0.9897: a farm copy or follower without its own run waits (was: refused outright as COPY_FARM_REFUSE_9844 /
    // COPY_WAR_FOLLOWER_REFUSE_9844).
    private const val REASON_FARM_9844 = "COPY_FARM_WAITS_OWN_RUN_9897"
    private const val REASON_FOLLOWER_9844 = "COPY_FOLLOWER_WAITS_OWN_RUN_9897"
    private const val REASON_WAIT_9844 = "COPY_WAIT_OWN_FACTS_9844"
    internal const val NONE = 0
    internal const val FARM = 1
    internal const val LEADER = 2
    internal const val FOLLOWER = 3
    internal const val WAIT_CAP = 4
    internal const val WAIT_BUYERS = 5
    internal const val ROWS_9844 = 8_192
    internal const val HOUR_MS_9844 = 3_600_000L
    /** Past these ages (from birth) a fact still not read stays unknown and holds nothing (the hunter's 15 s cut can be late). */
    internal const val CAP_WAIT_MS_9844 = 30_000L
    internal const val BUYERS_WAIT_MS_9844 = 90_000L

    private val rows = LongArray(ROWS_9844 * 4)
    private val mintAt = arrayOfNulls<String>(ROWS_9844)
    private val slotOf = HashMap<String, Int>()
    private var next = 0
    private var used = 0
    private val decided = object : LinkedHashMap<String, Int>(1024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > ROWS_9844
    }
    private val counts = LongArray(6)
    private val refusedFarm = AtomicLong(); private val refusedFollower = AtomicLong(); private val waited = AtomicLong()
    private val unknownPast = AtomicLong(); private val nativeAbsent = AtomicLong(); private val ownRun9897 = AtomicLong()

    /** Pure: the ticker key the lab grouped launches by (letters and digits, lower case; under 2 characters is no key). */
    internal fun key9844(symbol: String): Long {
        val n = TickerOrigin9570.normalize9570(symbol)
        return if (n.length < 2) 0L else TickerOrigin9570.hash9570(n).toLong()
    }

    /** RunnerLlm9230 create frame (TickerOrigin9570.onCreate9570): a launch heard from its birth. */
    fun onCreate9844(mint: String, symbol: String, nowMs: Long) {
        if (mint.isBlank()) return
        val k = key9844(symbol)
        synchronized(this) {
            if (slotOf.containsKey(mint)) return
            val s = next
            mintAt[s]?.let { slotOf.remove(it) }
            mintAt[s] = mint
            slotOf[mint] = s
            rows[4 * s] = k; rows[4 * s + 1] = nowMs; rows[4 * s + 2] = -1L; rows[4 * s + 3] = -1L
            next = (s + 1) % ROWS_9844
            if (used < ROWS_9844) used++
        }
    }

    /** RunnerHunter9230: the launch's birth as the hunter reads it (CanonicalTokenBirthTime7440), the clock the lab used. */
    fun noteBorn9844(mint: String, bornMs: Long) { if (bornMs > 0L) set(mint, 1, bornMs) }

    /** RunnerHunter9230: the close of the launch's first 10 s bar, in SOL of cap (HunterCoins9570's cap1). */
    fun noteCap9844(mint: String, capSol: Double) { if (capSol.isFinite() && capSol > 0.0) set(mint, 2, Math.round(capSol * 1000.0)) }

    /** RunnerHunter9230: the distinct buyers at the launch's 15 s cut (LaunchFacts8840.uniqueBuyers). */
    fun noteBuyers9844(mint: String, buyers: Int) { if (buyers >= 0) set(mint, 3, buyers.toLong()) }

    private fun set(mint: String, word: Int, v: Long) {
        synchronized(this) {
            val s = slotOf[mint] ?: return
            if (rows[4 * s + word] < 0L || word == 1) rows[4 * s + word] = v
        }
    }

    /** The launch's birth on its row, or 0 when the phone did not hear it born. */
    internal fun bornOf9844(mint: String): Long = synchronized(this) { slotOf[mint]?.let { rows[4 * it + 1] } ?: 0L }

    /** The verdict for [mint] (Rust, copies.rs); [NONE] for a launch without a row. A settled verdict is kept. */
    fun verdict9844(mint: String): Int = synchronized(this) {
        val known = decided[mint]
        val s = slotOf[mint]
        when {
            known != null -> known
            s == null -> NONE
            !NativeCore9765.loaded() -> { nativeAbsent.incrementAndGet(); NONE }
            else -> {
                val v = try { NativeCore9765.copyVerdict(rows, ROWS_9844, s) } catch (_: Throwable) { -1 }
                if (v >= 0 && v != WAIT_CAP && v != WAIT_BUYERS) decided[mint] = v
                if (v < 0) NONE else v
            }
        }
    }

    /**
     * CandidateAdmission8136, just before LaunchEdge9275.gate9275: the copy verdict answers for the launch in its first hour, paper
     * and live. The launch edge buys a passing launch past a learned door's refusal (edgePast9277); it never lifts these refusals,
     * so a coin another door refused is refused here by its copy verdict too (that door's reason kept on the trace), and a copy
     * still waiting for its own facts waits instead of being lifted past.
     */
    fun gate9844(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                 nowMs: Long): CandidateAdmission8136.Decision8136 {
        if (!d.admitted && d.terminal != CandidateAdmission8136.Terminal8136.REFUSE) return d
        val born = bornOf9844(ts.mint)
        if (born <= 0L || nowMs - born !in 0L..HOUR_MS_9844) return d
        val v = verdict9844(ts.mint)
        // V5.0.10018 — an armed runner pick is not held for a copy's own facts or own run; safety and size still bind downstream.
        if ((v == FARM || v == FOLLOWER || v == WAIT_CAP || v == WAIT_BUYERS) &&
            RunnerHunter9230.fastPath10018(ts.mint, REASON_WAIT_9844,
                ts.safety.tier != com.lifecyclebot.engine.SafetyTier.HARD_BLOCK, nowMs = nowMs))
            return d.copy(trace = d.trace + " copyLaunch9844 runnerFastPath10018")
        synchronized(counts) { if (v in counts.indices) counts[v]++ }
        val line = "copyLaunch9844 verdict=${name9844(v)}" + if (d.admitted) "" else " was=${d.reason.take(48)}"
        return when (v) {
            // V5.0.9897 §A_COPY_IS_READ_ON_ITS_OWN_BUYERS (R306/R307, owner 30 Dec "fix it all") — 9844 refused every farm copy
            //    from the third and every war follower outright, on what other copies of the ticker did. Hedwig 4tEE3K (a war
            //    follower, x5.6 at 57 min, the hunter's pick) and NORA follower 2eTM2Z (+303 %, x4.1) were refused. Now the copy
            //    verdict decides only how the coin is read: a farm copy or a follower is bought on its own run (its own buyers
            //    lead, no fresh selling, not stalled at its own top: ChartDirection9607.runNow9840, R276) and waits while it has
            //    none, in its first hour. A wait is never lifted past by the launch edge (edgePast9277 lifts only a REFUSE).
            FARM, FOLLOWER -> {
                val own = try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }
                val kind = if (v == FARM) "FARM" else "FOLLOWER"
                if (own) {
                    ownRun9897.incrementAndGet(); inc("${kind}_OWN_RUN_9897_${c.lane}")
                    if (d.admitted) d.copy(trace = d.trace + "$line ownRun9897") else d
                } else {
                    (if (v == FARM) refusedFarm else refusedFollower).incrementAndGet(); inc("${kind}_WAIT_9897_${c.lane}")
                    d.copy(terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA,
                        reason = if (v == FARM) REASON_FARM_9844 else REASON_FOLLOWER_9844, specific = false,
                        trace = d.trace + line + " missing=launch:OWN_RUN_9897")
                }
            }
            WAIT_CAP, WAIT_BUYERS -> {
                if (nowMs - born > (if (v == WAIT_CAP) CAP_WAIT_MS_9844 else BUYERS_WAIT_MS_9844)) {
                    unknownPast.incrementAndGet(); d.copy(trace = d.trace + "$line factUnreadHoldsNothing")
                } else {
                    waited.incrementAndGet(); inc("WAIT_${c.lane}")
                    d.copy(terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = REASON_WAIT_9844, specific = false,
                        trace = d.trace + line + " missing=launch:${if (v == WAIT_CAP) "OPENING_CAP" else "BUYERS_15S"}_9844")
                }
            }
            else -> if (d.admitted) d.copy(trace = d.trace + line) else d
        }
    }

    internal fun name9844(v: Int): String = when (v) {
        FARM -> "FARM"; LEADER -> "LEADER"; FOLLOWER -> "FOLLOWER"; WAIT_CAP -> "WAIT_CAP"; WAIT_BUYERS -> "WAIT_BUYERS"; else -> "NONE"
    }

    private fun inc(k: String) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("COPY_LAUNCH_9844_$k") } catch (_: Throwable) {} }

    fun statusLine9844(): String {
        val c = synchronized(counts) { counts.copyOf() }
        return "copyLaunch9844[rows=${synchronized(this) { used }} asked{none=${c[0]} farm=${c[1]} leader=${c[2]} follower=${c[3]} waitCap=${c[4]} waitBuyers=${c[5]}} " +
            "waitedOwnRun9897{farm=${refusedFarm.get()} follower=${refusedFollower.get()}} boughtOnOwnRun9897=${ownRun9897.get()} waited=${waited.get()} unreadPastWait=${unknownPast.get()} nativeAbsent=${nativeAbsent.get()}]"
    }

    internal fun resetForTest9844() {
        synchronized(this) { rows.fill(0L); mintAt.fill(null); slotOf.clear(); decided.clear(); next = 0; used = 0 }
        synchronized(counts) { counts.fill(0L) }
    }
}
