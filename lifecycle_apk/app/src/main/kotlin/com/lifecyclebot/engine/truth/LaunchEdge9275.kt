package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9275 §THE_LAUNCH_EDGE — owner, 5 Dec 13:34: "if its losing money we need to assess why and develope the correct
 * behaviour so it does make money".
 *
 * Why it lost, trade by trade (every live journal 12 Nov - 5 Dec, 389 positions, -0.80 SOL): loss stops 188 trades -0.84 SOL,
 * catastrophe / overrun 59 trades -0.59 SOL, trails and locks +0.36, the rest +0.26. Of the 71 losers whose coin was followed
 * after the exit, 30 rose 20 %+ from the exit price within the hour, 18 rose 50 %+, 9 doubled. Winners were sold at +4..+20 %
 * (RAPID_TRAILING_STOP, PEAK_CAPTURE_TRAIL_6394 peak 8 now 0, RAPID_PEAK_LOCK_BREACH peak 24 now 20 on a coin that went on
 * +620 %).
 *
 * Measured on the coins' own 10 s paths (20 Nov - 5 Dec, 9,535 pump.fun launches at their first lane decision, entry 10 s
 * after it, a stop filled at the next bar's open and never better than its line, 3.2 % cost; `ci/launch_edge_9275.py`):
 *  - exits like today's (stop 15, take +30, trail 15 from +20, 30 min) on the lanes' passed coins: -10.0 % a trade, 0 of 14
 *    days positive. Every lane passes the same coins: 13-14 % double inside the hour, 4 % go 4x, 25-28 % die, lane by lane.
 *  - the exit that keeps the tail (no take-profit below +50 %, then sell when the price falls to 60 % of its peak
 *    multiple; the hour unless armed): +1.1 to +2.2 % on all coins — the stop's depth hardly matters (6-35 % all +12.3..+13.1
 *    on the coins below); a full take at +30 % costs 8 points, a 5-minute hold 4.
 *  - who launched it and who sniped it, read by the phone's own fold (LaunchFacts8840: the creator's launches this phone saw
 *    retire before, the share of supply bought in the first two seconds):
 *      creator launched before (n1,380):                 -9.35 +- 1.50 (halves -9.42 / -9.26), 1 of 12 days positive
 *      first launch, snipers >= 10 % of supply (n659):   -9.51 +- 3.85 (-4.42 / -16.06)
 *      facts never folded (n3,230):                       -2.37 +- 3.45 (-8.93 / +0.93)
 *      first launch, snipers < 10 %, 30 s+ old (n3,786): +12.75 +- 4.08 (+13.08 / +12.23), 13 of 13 days positive, +11.0
 *        at a 5 % cost, +11.6 with the fill 10 s later, +10.0 30 s later; the same coins on today's exits: -10.0.
 *  The profit is a tail: 18 % of trades win, 2.4 % return 4x+, without the best 1 % the mean is -4 %. Holding winners is the edge.
 *
 * So, for a pump.fun mint in its first hour:
 *  - ENTRY ([gate9275], CandidateAdmission8136, LIVE): refused when its creator's own record on this phone shows rugs
 *    ([REASON_REPEAT_9275], V5.0.9897 [ruggerOwnRecord9897]; a repeat creator with a clean record is judged like a first one); with snipers on 10 %+ of supply it waits for their exit (V5.0.9823, [snipersLeft9820]); waits while it is under 30 s old or the
 *    phone has not folded its launch ([REASON_WAIT_9275]). Off pump.fun, past the hour: untouched.
 *  - EXIT ([holds9275], the doctrine's door at Executor.runnerDoctrineHolds8584: FULL, PARTIAL and paper): a position bought
 *    on a coin that passed holds every exit that is not a stop, safety, rug, liquidity or tier-1 exit while it is above -10 %
 *    and has not peaked +50 % (for the hour), and once it has peaked +50 % while the price stays above 60 % of the peak
 *    multiple. Stops, catastrophe, rug, liquidity, kill switch, manual and every tier-1 exit always pass.
 */
object LaunchEdge9275 {
    internal const val LAUNCH_HOUR_MS_9275 = 60L * 60_000L
    internal const val MIN_AGE_MS_9275 = 30_000L
    internal const val MAX_SNIPER_PCT_9275 = 10.0
    internal const val STOP_PCT_9275 = 10.0
    internal const val ARM_MULT_9275 = 1.5
    internal const val KEEP_9275 = 0.6
    private const val REASON_REPEAT_9275 = "LAUNCH_CREATOR_REPEAT_9275"
    private const val REASON_WAIT_9275 = "LAUNCH_FACTS_WAIT_9275"
    private const val REASON_SNIPERS_WAIT_9820 = "LAUNCH_SNIPERS_WAIT_EXIT_9820"
    internal const val SNIPER_BUCKET_MS_9820 = 15_000L
    private const val SNIPER_BUCKETS_9820 = (LAUNCH_HOUR_MS_9275 / SNIPER_BUCKET_MS_9820).toInt()

    /**
     * Pure (V5.0.9823, R281): has this sniper-heavy launch's own tape [q], born at [bornMs], shown its snipers leaving by
     * [nowMs]? The tape is cut in 15 s buckets from birth. The exit is the first bucket after the first one where sellers won
     * (3+ sells, more SOL sold than bought). It counts once a later bucket's buyers won (more SOL bought than sold) and no
     * print since the exit has gone below the exit bucket's low: the price held.
     */
    internal fun snipersLeft9820(q: TradeTape8100.TapeBuf9652, bornMs: Long, nowMs: Long): Boolean {
        if (bornMs <= 0L || nowMs <= bornMs) return false
        val n = SNIPER_BUCKETS_9820
        val bought = DoubleArray(n); val sold = DoubleArray(n); val sells = IntArray(n)
        val low = DoubleArray(n) { Double.MAX_VALUE }
        for (i in 0 until q.size) {
            val at = q.atMsAt(i)
            if (at < bornMs || at > nowMs || q.recvMsAt(i) > nowMs) continue
            val b = ((at - bornMs) / SNIPER_BUCKET_MS_9820).toInt()
            if (b !in 0 until n) continue
            val px = q.priceSolAt(i)
            if (px.isFinite() && px > 0.0 && px < low[b]) low[b] = px
            if (q.isPriceOnlyAt(i)) continue
            val sol = q.solAt(i)
            if (!(sol.isFinite() && sol > 0.0)) continue
            if (q.isBuyAt(i)) bought[b] += sol else { sold[b] += sol; sells[b]++ }
        }
        val last = ((nowMs - bornMs) / SNIPER_BUCKET_MS_9820).toInt().coerceAtMost(n - 1)
        var exit = -1
        for (b in 1..last) if (sells[b] >= 3 && sold[b] > bought[b]) { exit = b; break }
        if (exit < 0) return false
        val floor = low[exit]
        if (floor == Double.MAX_VALUE) return false
        var buyersWon = false
        for (b in exit + 1..last) {
            if (low[b] != Double.MAX_VALUE && low[b] < floor) return false
            if (bought[b] > sold[b]) buyersWon = true
        }
        return buyersWon
    }

    private fun snipersLeftNow9820(mint: String, nowMs: Long): Boolean {
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, nowMs) } catch (_: Throwable) { null } ?: return false
        return try { TradeTape8100.onTape9737(mint) { snipersLeft9820(it, born, nowMs) } } catch (_: Throwable) { null } ?: false
    }

    enum class Verdict9275 { NOT_LAUNCH, PASS, REPEAT_CREATOR, SNIPERS, TOO_YOUNG, UNSEEN }

    /**
     * Pure: a pump.fun mint ([pump]) [ageMs] old ([ageMs] null = unknown birth) whose creator launched [priorLaunches] times
     * before on this phone, dumping [priorDumps] of them in their first 10 minutes, and whose snipers bought [sniperPct] % of
     * supply ([seen] false = the phone has not folded it).
     *
     * V5.0.9897 §A_REPEAT_CREATOR_IS_JUDGED_ON_ITS_OWN_RECORD (R20, owner 30 Dec "fix it all") — 9275 refused every creator that
     * had launched before, on one pooled line over 1,380 other creators' coins ("creator launched before: -9.35"). R281 ended the
     * same kind of pooled refusal for snipers. In 9842: BIND 9nkNW4 +509 % (x6.5) and NORA 2eTM2Z +303 % (x4.1) were refused
     * LAUNCH_CREATOR_REPEAT_9275 with one prior launch each; QRL 979E6G ran x7.8 from a creator with four. Now only this creator's
     * own record refuses: a known rugger (two or more dumps, R286) or a creator that dumped every launch it made before.
     */
    internal fun ruggerOwnRecord9897(priorLaunches: Int, priorDumps: Int): Boolean =
        priorLaunches >= 1 && (priorDumps >= 2 || priorDumps >= priorLaunches)

    internal fun verdict9275(pump: Boolean, ageMs: Long?, seen: Boolean, priorLaunches: Int, sniperPct: Double,
                             priorDumps: Int = 0): Verdict9275 = when {
        !pump || ageMs == null || ageMs < 0L || ageMs >= LAUNCH_HOUR_MS_9275 -> Verdict9275.NOT_LAUNCH
        ageMs < MIN_AGE_MS_9275 -> Verdict9275.TOO_YOUNG
        !seen -> Verdict9275.UNSEEN
        ruggerOwnRecord9897(priorLaunches, priorDumps) -> Verdict9275.REPEAT_CREATOR
        !(sniperPct.isFinite() && sniperPct >= 0.0) -> Verdict9275.UNSEEN
        sniperPct >= MAX_SNIPER_PCT_9275 -> Verdict9275.SNIPERS
        else -> Verdict9275.PASS
    }

    /** Pure (V5.0.9346): unread launch facts do not hold a coin inside a live runner-hunter pick's window. */
    internal fun unseenStandsAside9346(v: Verdict9275, livePick: Boolean): Boolean = v == Verdict9275.UNSEEN && livePick

    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** The coin's verdict now (live fold and the phone's creator history). */
    private fun verdictOf9275(mint: String, nowMs: Long): Verdict9275 {
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }
        if (!pump) return Verdict9275.NOT_LAUNCH
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, nowMs) } catch (_: Throwable) { null }
        val age = born?.let { nowMs - it } ?: return Verdict9275.NOT_LAUNCH
        if (age !in MIN_AGE_MS_9275 until LAUNCH_HOUR_MS_9275)
            return verdict9275(true, age, false, 0, Double.NaN)
        val facts = LaunchFacts8840.entryFacts9278(mint) ?: return Verdict9275.UNSEEN
        val dumps = if (facts.first > 0) (LaunchFacts8840.creatorRecord9829(mint)?.third ?: return Verdict9275.UNSEEN) else 0
        return verdict9275(true, age, true, facts.first, facts.second, dumps)
    }

    /** CandidateAdmission8136.assess8136, after MicroCapHolders9138: a LIVE admitted launch answers for its creator and snipers. */
    fun gate9275(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                 nowMs: Long): CandidateAdmission8136.Decision8136 {
        val evaluated = evaluate9278(ts, c, d, nowMs)
        if (d.admitted || !evaluated.admitted) return NamedSetup9742.require(c, evaluated)
        val proved = CandidateAdmission8136.awaitBuyDoorProof8703(ts, c.live, evaluated, nowMs, c.lane)
        if (!proved.admitted) noteDownstream9436(ts.mint, "DOOR", proved.reason, nowMs)
        return MicroCapHolders9138.gate9138(ts, c, proved, nowMs).also { if (proved.admitted && !it.admitted) noteDownstream9436(ts.mint, "HOLDERS", it.reason, nowMs) }
    }

    private fun evaluate9278(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                             nowMs: Long): CandidateAdmission8136.Decision8136 {
        if (try { FdgGate8365.shadowOnly8393() } catch (_: Throwable) { true }) return d
        if (!d.admitted) {
            // superseded by V5.0.9277 — a passing launch is bought past the learned doors; was: noteUpstream9276 then return d
            edgePast9277(ts.mint, c, d, nowMs)?.let { return it }
            noteUpstream9276(ts.mint, c, d, nowMs); return d
        }
        val v = try { verdictOf9275(ts.mint, nowMs) } catch (_: Throwable) { Verdict9275.NOT_LAUNCH }
        if (v == Verdict9275.NOT_LAUNCH) return d
        val line = "launchEdge9275 verdict=$v"
        if (v == Verdict9275.PASS) {
            inc("PASS_${c.lane}")
            notePass9436(ts.mint, nowMs)
            return d.copy(trace = if (c.live) d.trace + line + "$TRACE_9277 admitted" else d.trace + line)   // V5.0.9277 — the gates read the pass
        }
        if (!c.live) { inc("PAPER_WOULD_${v}"); return d.copy(trace = d.trace + "$line paperUnchanged") }
        // V5.0.9346 — owner: "stop runner picks being refused". 9 Dec (5.0.9345): pickStops9341 LAUNCH_FACTS_UNSEEN=58 of 99
        //    pick looks. A live runner-hunter pick is graded on every pick, whatever is known of its creator (forward n446
        //    +12.1 %): facts that are merely unread do not hold it. Facts that ARE read still refuse (repeat creator, snipers),
        //    a launch under 30 s still waits, and safety, holders and sizing are asked as before.
        if (unseenStandsAside9346(v, try { RunnerHunter9230.earnedFire9727(ts.mint, nowMs) } catch (_: Throwable) { false })) {
            inc("UNSEEN_PICK_PAST_9346_${c.lane}")
            return d.copy(trace = d.trace + "$line pick9346=unreadFactsDoNotHold")
        }
        inc("${v}_${c.lane}")
        return when (v) {
            Verdict9275.TOO_YOUNG, Verdict9275.UNSEEN -> {
                try { PipelineHealthCollector.labelInc("${REASON_WAIT_9275}_$v") } catch (_: Throwable) {}
                d.copy(terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = REASON_WAIT_9275, specific = false, trace = d.trace + line + "missing=launch:FACTS_$v")
            }
            Verdict9275.SNIPERS -> {
                // V5.0.9823 §SNIPERS_WAIT_THEIR_EXIT (R281) — research §7 (coordinator, 29 Dec 01:56): NORA (45 % snipers at 15 s,
                //    ran x25), RIGZ (41 %) and Pumpdit (55 %) each had one bucket where sellers won, the snipers leaving; the price
                //    held, the next bucket's buyers won, and the run followed. This gate refused NORA outright on a pooled grade
                //    (n659). A sniper-heavy launch now waits for its own snipers' exit and is bought once buyers win again with
                //    the price held (R276 still asks for its buyers at the call). Downside: a sniper-heavy coin that never
                //    shows a clean exit bucket keeps waiting through its launch hour.
                if (snipersLeftNow9820(ts.mint, nowMs)) {
                    inc("SNIPERS_LEFT_9820_${c.lane}")
                    d.copy(trace = d.trace + line + " snipersLeft9820$TRACE_9277 admitted")
                } else {
                    try { PipelineHealthCollector.labelInc("${REASON_SNIPERS_WAIT_9820}_${c.lane}") } catch (_: Throwable) {}
                    d.copy(terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = REASON_SNIPERS_WAIT_9820, specific = false,
                        trace = d.trace + line + " missing=launch:SNIPER_EXIT_9820")
                }
            }
            else -> {
                val reason = REASON_REPEAT_9275
                try { PipelineHealthCollector.labelInc("${reason}_${c.lane}") } catch (_: Throwable) {}
                d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = reason, specific = true, trace = d.trace + line)
            }
        }
    }

    /**
     * V5.0.9276 — owner, 5 Dec 19:55: "unsure if it did what we wanted". 9275's first 3 h: one buy; the lanes cleared 59 launch
     * decisions that this rule passes, and nothing said which door stopped them. A LIVE launch that passes this rule but was
     * refused before it reached this gate is counted by the refusing reason (first 40 characters), once per coin and reason.
     */
    private val upstream = ConcurrentHashMap<String, AtomicLong>()
    private val upstreamSeen = ConcurrentHashMap<String, Long>()
    private fun noteUpstream9276(mint: String, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136, nowMs: Long) {
        if (!c.live) return
        val why = d.reason.take(40).ifBlank { d.terminal.name }
        val k = "$mint|$why"
        if (upstreamSeen.putIfAbsent(k, nowMs) != null) return
        if (upstreamSeen.size > 20_000) upstreamSeen.entries.removeIf { nowMs - it.value > LAUNCH_HOUR_MS_9275 }
        if (try { verdictOf9275(mint, nowMs) } catch (_: Throwable) { Verdict9275.NOT_LAUNCH } != Verdict9275.PASS) return
        upstream.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet()
    }

    // ── V5.0.9277 §THE_LAUNCH_EDGE_IS_BOUGHT — owner, 5 Dec 20:08: "it should change trading tho its over blocking. we have 3
    //    hours of data to prove that". 9275's 3 h (16:46-19:49): the lanes cleared 59 launch decisions on coins this rule
    //    passes and one coin was bought in all. On their own paths the coins it passed reached +50 % 14 of 64 times and doubled
    //    6; the repeat creators it refused, 1 of 21 and 0. The edge was measured on every coin at its first lane decision,
    //    whatever any other door said (n3,786 +12.75 +- 4.08, 13 / 13 days), and it holds where the learned doors refuse: at
    //    the coin's own high (within 3 %) n1,422 +18.2 +- 5.2 (halves +14.3 / +23.8) where MEME_BUYS_THE_HIGH refuses.
    //    So for a LIVE launch that passes, a learned refusal (records, ranks, stage, the high, timing, plan, score floor, the
    //    edge model, the lane's live discipline) is advisory at the admission, the edge gate and the final gate; economics
    //    stands aside only when the edge's own gross (+15.95 %) clears the quoted round trip. Safety, structure, rug / LP /
    //    holder proofs, critical data, the wallet and ledger, liquidity floors, this coin's own loss locks, danger stages,
    //    sizing and the kill switch bind as before. ──
    private const val TRACE_9277 = "launchEdge9277"
    private const val REASON_ADMIT_9277 = "LAUNCH_EDGE_ADMIT_9277"
    internal const val EDGE_GROSS_PCT_9277 = 15.95
    private val NEVER_9277 = listOf(
        "SAFETY", "STRUCTURAL", "RUG", "FREEZE", "MINT_AUTH", "TOKEN_2022", "TOKEN2022", "T22_", "HOSTILE", "HONEYPOT", "SELLAB",
        "MAYHEM", "BLACKLIST", "HARD_BLOCK", "LIQ_TOO_LOW", "LIQUIDITY_FLOOR", "LIQUIDITY_COLLAPSE", "LANE_LIQ", "EXIT_SAFE",
        "IDENTITY", "PRICE_BASIS", "BASIS_PROOF", "UNTRUSTED_MARK", "WALLET", "BLIND", "BALANCE", "LEDGER_", "DUPLICATE",
        "SINGLE_FLIGHT", "KILL_SWITCH", "HALT", "AT_LAUNCH_CAP", "DEAD_LAUNCH", "EMPTY_CURVE", "ROUTE_MIN", "SIZE_NOT_EXECUTABLE",
        "NON_ECONOMIC_APPROVAL", "QUARANT", "REBUY", "BIG_LOSER", "REPEAT_LOSER", "DATA_INCOMPLETE", "DATA_NEVER", "STALE",
        "RUGCHECK", "LP_", "HOLDER", "DUMPING", "RUG_PRONE", "PEAK_EXHAUSTION", "DEV_DUMP", "DEV_SOLD", "DEV_SELL", "SHADOW",
        "LAUNCH_CREATOR_REPEAT", "LAUNCH_SNIPERS", "LAUNCH_FACTS_WAIT",
        "LIFE_SPENT_9603", "LIFE_LOOKUP_9603", "PAST_PEAK",   // V5.0.9603 — the launch edge never passes the coin's life read
    )

    /** Pure: does a launch that passes stand past the refusal [reason] at the quoted round trip [costPct] ([margin] x)? */
    internal fun edgeAdvisoryPure9277(reason: String?, costPct: Double, margin: Double): Boolean {
        if (reason.isNullOrBlank()) return false
        val r = reason.uppercase()
        if (NEVER_9277.any { r.contains(it) }) return false
        if (r.contains("EXECUTION_ECONOMICS") || r.contains("EXECUTION_NET_NONPOSITIVE") || r.contains("COST_LEDGER"))
            return costPct.isFinite() && costPct >= 0.0 && try { NetEdge8030.entryClears8030(EDGE_GROSS_PCT_9277, costPct, margin) } catch (_: Throwable) { false }
        val label = r.removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':')
        return PerTokenRank9144.aggregate9144(label) || LaneAuthority8577.fireAdvisory9025(label) ||
            LAUNCH_ADVISORIES_9278.any { label == it || label.startsWith(it + "_") }
    }

    private val LAUNCH_ADVISORIES_9278 = listOf(
        "CELL_PROOF_NEGATIVE_7731", "PER_TOKEN_RANK_LOW_9144", "LIVE_STAGE_UNREAD_8711", "MEME_BUYS_THE_HIGH_8582",
        "REPEAT_READY_LOSING_9176", "ROLE_PICK_NOT_STRONG_PER_COIN_9225", "PER_TOKEN_CAP_BAND_LOSES_9226",
        "ENTRY_TIMING_WAIT_8347", "ENTRY_TIMING_WAIT_RELATIVE_8869", "NET_EDGE_COIN_TOO_SLOW_8035",
        "PICKED_SETUP_RECORD_NEGATIVE_8094", "CHASING_SPIKE_8065", "LIVE_DISCIPLINE_8985",
        "NO_SUPPORTED_EDGE_8136", "GENERIC_SCORE_FLOOR_8136", "EXPERT_AVOID_STAIRCASE_DOWN_8692",
        // V5.0.9607 — the chart wait (ChartDirection9607) does not hold a launch pass: R20 is the owner's 5 Dec rule and it
        // changes only on his word. 9vSCAK (-32.0 %) and Frdrpr (-49.8 %) came through this door; listed for his say.
        // V5.0.9727 — his word, 24 Dec: "reassess rules as you go". A FALLING chart binds here too; the trade that turns it runs
        // the launch again (ChartTurn9727). Holding at its high still passes.
        ChartDirection9607.HIGH_REASON_9607
    )

    private val past = ConcurrentHashMap<String, AtomicLong>()
    private fun notePast9277(outcome: String, reason: String?) {
        val k = outcome + ":" + (reason ?: "").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(40)
        if (past.size < 200 || past.containsKey(k)) past.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    // ── V5.0.9436 — measurement only. 11 Dec 04:08 (5.0.9402): PASS=82 and ADMITTED_PAST=129, held{-}: no passing launch
    //    was bought, and the line that names the stop was cut at the report's 900 characters. Every coin this rule passed
    //    is followed for its hour: what the buy door, the holder check, the gate and the final decision then said, once
    //    per coin and reason, on a line of its own.
    private val passAt9436 = ConcurrentHashMap<String, Long>()
    private val after9436 = ConcurrentHashMap<String, AtomicLong>()
    private val afterSeen9436 = ConcurrentHashMap.newKeySet<String>()
    internal fun notePass9436(mint: String, nowMs: Long) {
        if (passAt9436.size > 4_000) passAt9436.entries.removeIf { nowMs - it.value > LAUNCH_HOUR_MS_9275 }
        if (passAt9436.size <= 4_000) passAt9436.putIfAbsent(mint, nowMs)
    }
    /** AdmissionRunnerTrace8144 (FDG verdict, live edge gate) and [gate9275]: what happened next to a coin this rule passed. */
    fun noteDownstream9436(mint: String, kind: String, reason: String?, nowMs: Long) {
        val at = passAt9436[mint] ?: return
        if (nowMs - at !in 0L..LAUNCH_HOUR_MS_9275) return
        val k = "$kind:${reason.orEmpty().take(44).ifBlank { "-" }}"
        if (afterSeen9436.size > 20_000) afterSeen9436.clear()
        if (!afterSeen9436.add("$mint|$k")) return
        if (after9436.size < 300 || after9436.containsKey(k)) after9436.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }
    // ── V5.0.9437 §THE_PASS_IS_NOT_CHARGED_ITS_DUMPS_TWICE — 11 Dec 23:35 (5.0.9436, LIVE): 29 launches passed this rule and
    //    none was bought; launchPass9436 after{GATE:NET_EDGE_BELOW_2X_COST_8030=6, FDG:CANONICAL_V3_SCORE_FLOOR_7243=5,
    //    EXECUTION_ECONOMICS=4}. The round trip quoted to a launch is ~5 % of fees and slip plus the band gap of a curve read
    //    as "under $2k liquidity" (gap8823: ~13 points), 19-25 % against the rule's +15.95 % gross. The rule's record
    //    (ci/launch_edge_9275.py: +12.75 % a trade on 3,786 launches) is its net outcome with every stop filled at the next
    //    bar's open, dumps through the stop included, so the band's average gap is the same loss charged again. A replay
    //    fire (8824) and a runner-hunter pick (9359) are exempt for exactly this reason; a coin this rule passes joins them
    //    for its launch hour. Fees, slip, impact, the measured lane round trip, the 2x margin, depth, size, stops and every
    //    safety / holder / LP / data door are unchanged; a coin the rule does not pass is charged as before.
    private val costStopped9437 = AtomicLong()
    private val gapLifted9437 = AtomicLong()
    /** NetEdge8030.gapExemptQuiet9359: [mint] passed this rule inside the last launch hour. */
    fun gapExempt9437(mint: String, nowMs: Long): Boolean {
        val at = passAt9436[mint] ?: return false
        if (nowMs - at !in 0L..LAUNCH_HOUR_MS_9275) return false
        gapLifted9437.incrementAndGet(); return true
    }

    fun passFunnel9436(): String = "launchPass9436{coins=${passAt9436.size} gapLiftReads9437=${gapLifted9437.get()} costStopped9437=${costStopped9437.get()} bought{" + held.entries.sortedByDescending { it.value.get() }.take(4)
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} after{" + after9436.entries.sortedByDescending { it.value.get() }.take(14)
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} stoppedBefore{" + upstream.entries.sortedByDescending { it.value.get() }.take(6)
        .joinToString(",") { "${it.key.take(28)}=${it.value.get()}" }.ifBlank { "-" } + "}}"

    // A launch pass can answer a learned refusal only on this setup's economics.
    // A sparse launch may carry a lane target. The old limit can only reduce
    // the amount carried forward, never supply a missing move or lift the net.
    internal fun pricedPass9277(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136):
        CandidateAdmission8136.Decision8136? {
        if (!c.live || d.terminal != CandidateAdmission8136.Terminal8136.REFUSE ||
            !c.costSizeSol.isFinite() || c.costSizeSol <= 0.0) return null
        val setup = d.chosenSetup ?: c.selectedSetup ?: return null
        if (setup.isBlank()) return null
        val currentNet = LaneAuthority8577.candidateNet9549(c, d) ?: return null
        val net = minOf(currentNet, EDGE_GROSS_PCT_9277 - c.costPct)
        if (net <= 0.0) return null
        val limit = if (net < currentNet) " capped=LEGACY_LAUNCH_LIMIT_9277" else ""
        return d.copy(terminal = CandidateAdmission8136.Terminal8136.ADMIT, reason = REASON_ADMIT_9277, specific = true,
            chosenSetup = setup, expectedNetPct = net, basis = "LAUNCH_EDGE_9277", costPct = c.costPct,
            costSizeSol = c.costSizeSol, costMargin8391 = c.costMargin8391,
            trace = d.trace + "$TRACE_9277 advisory=${d.reason} setup=$setup projectedNet=$currentNet allowedNet=$net$limit")
    }

    /** A LIVE refusal of a launch that passes this rule, when the refusal is a learned one: the admission the edge makes. */
    private fun edgePast9277(mint: String, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                             nowMs: Long): CandidateAdmission8136.Decision8136? {
        if (c.mint != mint || !c.live || d.terminal != CandidateAdmission8136.Terminal8136.REFUSE) return null
        // V5.0.9437 — the refusal's class first (cost 0), the rule's verdict next, its cost last: a pass is known before its
        //    economics are tested, so the pass can lift the band gap it would otherwise be charged twice ([gapExempt9437]).
        if (!edgeAdvisoryPure9277(d.reason, 0.0, c.costMargin8391)) return null
        if (!c.safetyRefusal.isNullOrBlank() || !c.structuralRisk.isNullOrBlank() ||
            c.missingInputs.any(CandidateAdmission8136::criticalMissing8170) ||
            CandidateAdmission8136.priceStale8136(c.priceAgeMs, c.hotLaunch, true, CandidateAdmission8136.feedPeriodMs8855(c.lane)) ||
            !c.costSizeSol.isFinite() || c.costSizeSol <= 0.0 ||
            c.stage.uppercase() in setOf("DUMPING", "RUG_PRONE", "PEAK_EXHAUSTION", "PAST_PEAK", "NO_SETUP") ||   // V5.0.9742 — WAR (BufbGK) -30.3 %
            NamedSetup9742.missing(c, null)) return null
        if (try { verdictOf9275(mint, nowMs) } catch (_: Throwable) { Verdict9275.NOT_LAUNCH } != Verdict9275.PASS) return null
        notePass9436(mint, nowMs)
        if (!edgeAdvisoryPure9277(d.reason, c.costPct, c.costMargin8391) ||
            !NetEdge8030.entryClears8030(EDGE_GROSS_PCT_9277, c.costPct, c.costMargin8391)) { costStopped9437.incrementAndGet(); return null }
        val priced = pricedPass9277(c, d) ?: run { notePast9277("TOKEN_ECONOMICS_REQUIRED", d.reason); return null }
        notePast9277("ADMITTED_PAST", d.reason)
        try { PipelineHealthCollector.labelInc("LAUNCH_EDGE_ADMITTED_PAST_9277_${c.lane}") } catch (_: Throwable) {}
        return priced
    }

    /** LiveEdgeGate7877 / FinalDecisionGate (through LaneAuthority8577): the gate's learned refusal does not stop an admitted pass. */
    fun passesAtGate9277(reason: String?, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (admission == null || !admission.admitted || reason.isNullOrBlank() || admission.trace.none { it.startsWith(TRACE_9277) }) return false
        val pass = admission.costSizeSol.isFinite() && admission.costSizeSol > 0.0 &&
            admission.expectedNetPct.isFinite() && admission.expectedNetPct > 0.0 &&
            NetEdge8030.entryClears8030(admission.expectedNetPct + admission.costPct, admission.costPct, admission.costMargin8391) &&
            NetEdge8030.entryClears8030(EDGE_GROSS_PCT_9277, admission.costPct, admission.costMargin8391) &&
            edgeAdvisoryPure9277(reason, admission.costPct, admission.costMargin8391)
        notePast9277(if (pass) "GATE_PASSED" else "GATE_STOPPED", reason)
        return pass
    }

    /** Exits never held: stops, safety, structure, liquidity, operator, accounting (RunnerDoctrine8584's list and more). */
    private val NEVER_HELD_9275 = listOf(
        "HARD_FLOOR", "CATASTROPH", "RUG", "STOP_LOSS", "STRICT_SL", "HARD_STOP", "MANUAL", "EMERGENCY", "DRAIN", "LIQUIDAT",
        "KILL", "HONEYPOT", "CANNOT_SELL", "UNSELLABLE", "RECONCIL", "INVARIANT", "ORPHAN", "COLLAPS", "FROZEN", "FREEZE",
        "LIQUIDITY", "LIQ_PULL", "DEAD_TOKEN", "SAFETY", "MAYHEM", "HALT", "SHUTDOWN", "QUARANT", "DUST", "WALLET",
        "STOP_FLOOR", "INVALIDAT", "DEV_DUMP", "DEV_SELL", "DEV_SOLD", "BASIS", "PHANTOM",
    )

    /**
     * Pure: does the launch-edge exit hold the exit [reason] of a rider at [pnlPct] after a peak of [peakPct], held [heldMs]?
     * Never a stop / safety / tier-1 exit; before a +50 % peak, held while above -[STOP_PCT_9275] % for the hour; from a +50 %
     * peak, held while the price multiple is above [KEEP_9275] of the peak multiple.
     */
    internal fun holdsPure9275(reason: String, pnlPct: Double, peakPct: Double, heldMs: Long, tier1: Boolean): Boolean {
        if (tier1 || !pnlPct.isFinite()) return false
        val r = reason.uppercase()
        if (r.startsWith("SPIKE_CAPTURE_7943_T")) return false
        if (NEVER_HELD_9275.any { r.contains(it) }) return false
        val now = 1.0 + pnlPct / 100.0
        val peak = maxOf(1.0 + (if (peakPct.isFinite()) peakPct else pnlPct) / 100.0, now)
        if (peak >= ARM_MULT_9275) return now > KEEP_9275 * peak
        if (heldMs >= LAUNCH_HOUR_MS_9275) return false
        return pnlPct > -STOP_PCT_9275
    }

    internal const val TRAIL_REASON_9278 = "RUNNER_DOCTRINE_LAUNCH_TRAIL_9278"

    internal fun belowTrail9278(pnlPct: Double, peakPct: Double): Boolean =
        pnlPct.isFinite() && peakPct.isFinite() && 1.0 + peakPct / 100.0 >= ARM_MULT_9275 &&
            1.0 + pnlPct / 100.0 <= KEEP_9275 * (1.0 + peakPct / 100.0)

    fun managementEntry(ts: TokenState): EntryStrategySnapshot6450.Snapshot? {
        val pos = ts.position
        if (!pos.isOpen || pos.positionId.isBlank()) return null
        val entry = EntryStrategySnapshot6450.cachedManagement8384(pos.positionId) ?: EntryStrategySnapshot6450.snapshot(pos.positionId)
        return entry?.takeIf { it.mint == ts.mint && it.mode8090.equals(if (pos.isPaperPosition) "PAPER" else "LIVE", true) }
    }

    private val held = ConcurrentHashMap<String, AtomicLong>()
    private val passedExit = AtomicLong(0L)

    /** Executor.runnerDoctrineHolds8584 (FULL / PARTIAL door, [door] null = paper's would-act read): held for a rider? */
    fun holds9275(ts: TokenState, reason: String, door: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val pos = ts.position
        if (!pos.isOpen || pos.entryTime <= 0L || !(pos.entryPrice > 0.0)) return false
        if (reason == TRAIL_REASON_9278 || reason == RunnerHunter9230.TRAIL_REASON_9230) return false
        if (reason.startsWith("SPIKE_CAPTURE_7943_T") || NEVER_HELD_9275.any { reason.contains(it, ignoreCase = true) }) return false
        if (managementEntry(ts)?.launchEdge9278 != true) return false
        // V5.0.9465 — supersedes raw token-price return against the economic peak. A missing compatible LIVE mark
        // cannot indefinitely hold another valid ordinary exit; stop/safety bypasses above remain unchanged.
        val profit9465 = if (pos.isPaperPosition) null else (PositionDisplayTruth8078.profitReturn9465(ts, nowMs) ?: return false)
        val px = ts.lastPrice.takeIf { it > 0.0 }
        val pnl = profit9465?.pnlPct ?: px?.let { (it / pos.entryPrice - 1.0) * 100.0 } ?: return false
        val peak9465 = profit9465?.peakPct ?: pos.peakGainPct
        val t1 = try { com.lifecyclebot.engine.Tier1Deference8141.tier1(reason) } catch (_: Throwable) { true }
        val h = holdsPure9275(reason, pnl, peak9465, nowMs - pos.entryTime, t1)
        if (door != null) {
            if (h) held.computeIfAbsent("$door:${reason.substringBefore('_').take(24)}") { AtomicLong(0L) }.incrementAndGet()
            else passedExit.incrementAndGet()
            if (h && door == "FULL") ExitTelemetryStamper6732.withdrawDeferred7809(ts.mint, pos.positionId)
            if (h) try { PipelineHealthCollector.labelInc("LAUNCH_EDGE_HELD_9275_$door") } catch (_: Throwable) {}
        }
        return h
    }

    fun statusLine9275(): String =
        "launchEdge9275[" + counts.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            " held{" + held.entries.sortedByDescending { it.value.get() }.take(8)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} exitsPassed=${passedExit.get()}" +
            " past9277{" + past.entries.sortedByDescending { it.value.get() }.take(14)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}" +
            " passStoppedBefore9276{" + upstream.entries.sortedByDescending { it.value.get() }.take(12)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}" +
            // V5.0.9895 — the line states R20 as it runs since 9823 (R281): sniper-heavy launches wait for their snipers' exit.
            " rule=a pump.fun launch in its first hour is bought only when its creator has not launched before on this phone; " +
            "with snipers on ${MAX_SNIPER_PCT_9275.toInt()}%+ of supply it waits for their exit and buys when buyers win with the price held " +
            "(30 s+ old, folded); its exit holds everything but stops and safety " +
            "above -${STOP_PCT_9275.toInt()}% until a +50% peak (the hour), then while above ${(KEEP_9275 * 100).toInt()}% of the peak multiple]"

    internal fun resetForTest9275() { counts.clear(); held.clear(); passedExit.set(0L); upstream.clear(); upstreamSeen.clear(); past.clear(); passAt9436.clear(); after9436.clear(); afterSeen9436.clear() }
}
