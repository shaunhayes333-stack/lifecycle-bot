package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.PreTradeHardGate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8725 §WHAT_THE_LP_RULE_TURNS_AWAY_IS_MEASURED_NOT_BOUGHT — owner: "2. but dont buy unlocked drain coins".
 *
 * The one market cell the 8720 dataset proves pays (PayingCell8723: not pump.fun, under five minutes old, pool $10k-50k)
 * is made of pools too young to show 70 % locked LP, so the live buy door (LiquidityOwnership8522 through
 * PreTradeHardGate.requireLiveBuyAllowed) refuses or waits on nearly all of it, and the dataset cannot say whether the
 * coins that pay are the locked ones: it carries no LP column. Nothing about the door changes here and no unlocked pool
 * is bought. Every LIVE candidate sitting in its lane's paying cell is probed against that same door (the probe spends,
 * logs and counts nothing) and filed, once per coin per 15 minutes, as a refused forward label under what the door said:
 * LP proven, LP proof pending, LP blocked (unlocked or under the required lock), or blocked for another reason. The four
 * records answer the question the rule's bind should rest on: do the coins it turns away pay or drain.
 */
object LpStateRecord8725 {
    const val PREFIX_8725 = "LPSTATE8725_"
    val STATES_8725 = listOf("PROVEN", "PENDING", "LP_BLOCKED", "OTHER_BLOCKED")
    private const val REFILE_MS = 15L * 60_000L
    private val lastFiled = ConcurrentHashMap<String, Long>()

    /** Pure: the state a probed door answer is filed under. [block] / [wait] as PreTradeHardGate.doorBlockOf8717 / proofWaitOf8705 give them. */
    fun stateOf8725(allowed: Boolean, block: String?, wait: String?): String = when {
        block != null && (block.contains("LP_LOCK") || block.contains("LP_UNLOCKED") || block.contains("LP_OWNERSHIP")) -> "LP_BLOCKED"
        block != null -> "OTHER_BLOCKED"
        wait != null -> "PENDING"
        allowed -> "PROVEN"
        else -> "OTHER_BLOCKED"
    }

    /** CandidateAdmission8136.assess8136 (LIVE, the coin is in its lane's paying cell): probe the buy door and file the label. */
    fun note8725(ts: TokenState, nowMs: Long = System.currentTimeMillis()) {
        try {
            cellCoin9163[ts.mint] = nowMs   // V5.0.9163 — the coin is in the population this record measures
            if (cellCoin9163.size > 6_000) cellCoin9163.entries.removeIf { nowMs - it.value > CELL_MS_9163 }
            val last = lastFiled[ts.mint]
            if (last != null && nowMs >= last && nowMs - last < REFILE_MS) return
            if (lastFiled.size > 6_000) lastFiled.entries.removeIf { nowMs - it.value > REFILE_MS }
            lastFiled[ts.mint] = nowMs
            val v = PreTradeHardGate.probeDoorRaw9178(ts) ?: return   // V5.0.9178 — this record files the raw LP answer
            val state = stateOf8725(v.allowed, PreTradeHardGate.doorBlockOf8717(v), PreTradeHardGate.proofWaitOf8705(v))
            // V5.0.8732 — a pending door names WHICH proof it waits on, so the record says what keeps the paying cell unbought.
            if (state == "PENDING") proofFamilies8732(v.detail).forEach { count8732(waits8732, it) }
            if (state == "LP_BLOCKED") follow9070(ts.mint, nowMs)   // V5.0.9074 — the paying-cell LP_BLOCKED coins are followed for the rug count too
            if (state == "PENDING") lastWait8732 = v.detail.take(220)
            PipelineHealthCollector.labelInc("$PREFIX_8725$state")
            ForwardReturnLabeler7731.observe(ts, "$PREFIX_8725$state", false, "$PREFIX_8725$state:${v.reason.take(48)}", nowMs)
            tick9070(nowMs)
            // a pending proof is asked for now, so the next read of this coin can be a proven or a blocked one
            if (state == "PENDING") try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8732 — 8731 phone run: paying cells proven in four lanes (+24.6..+32.4 %), 29 of 32 LIVE paying-cell coins were
     * PENDING at the buy door (+36.3 % forward, 34 % runners) and the record could not say which proof they waited on, nor
     * what the admission itself decided of them (ADMIT=0 across the run). Pure: the proof families a probed door's pending
     * detail ("REASON|item|item") waits on, LP ownership split by its own sub-reason.
     */
    fun proofFamilies8732(detail: String): List<String> {
        val parts = detail.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return listOf("UNNAMED")
        val items = parts.drop(1).ifEmpty { parts }
        return items.map { item ->
            val u = item.uppercase()
            when {
                u.startsWith("SAFETY_PROOF_STALE_OR_MISSING") -> "SAFETY_REPORT_STALE"
                u.startsWith("SAFETY_POLICY_NOT_LIVE") -> "SAFETY_POLICY_PAPER"
                u.startsWith("RUGCHECK_PENDING_OR_UNKNOWN") -> "RUGCHECK"
                u == "MINT_AUTHORITY_UNKNOWN" -> "MINT_AUTHORITY"
                u.startsWith("HOLDER_") -> "HOLDERS"
                u.startsWith("LP_OWNERSHIP_PROOF_PENDING_8522") -> "LP_" + when {
                    u.contains("ANOTHER OR UNKNOWN MINT") -> "OTHER_MINT"
                    u.contains("STALE OR MISSING") -> "REPORT_STALE"
                    u.contains("NO COMPLETE OWNERSHIP") -> "NO_POOL_PROOF"
                    u.contains("CURVE LABEL") -> "CURVE_UNPROVEN"
                    u.contains("OWNERSHIP UNKNOWN") -> "LOCK_UNKNOWN"
                    else -> "OTHER"
                }
                u.startsWith("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP") || u.startsWith("TOKEN_MAP") -> "TOKEN_MAP"
                u.startsWith("LIQUIDITY_PROOF_PENDING") -> "POOL_DEPTH"
                else -> u.substringBefore(':').take(32).ifBlank { "UNNAMED" }
            }
        }.distinct()
    }

    /** CandidateAdmission8136.assess8136 (LIVE, paying-cell coin): what the admission itself decided — counted, never acted on. */
    fun noteAdmission8732(terminal: String, reason: String, trace: List<String>) {
        count8732(decisions8732, "$terminal:${reason.take(48)}")
        lastTrace8732 = trace.joinToString(" | ").take(600)
    }

    private val waits8732 = ConcurrentHashMap<String, AtomicLong>()
    private val decisions8732 = ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var lastWait8732 = ""
    @Volatile private var lastTrace8732 = ""
    private fun count8732(m: ConcurrentHashMap<String, AtomicLong>, k: String) {
        if (m.size < 64 || m.containsKey(k)) m.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }
    private fun top8732(m: ConcurrentHashMap<String, AtomicLong>): String =
        m.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }

    /**
     * V5.0.8937 §WHAT_THE_LP_RULE_KEEPS_OUT_IS_FOLLOWED — owner, 22 Nov 14:24: "research the lp lock and come up with a smarter
     * strategy"; his standing decision: the LP rule stays, "measure what LP-blocked coins go on to do first". The 8725 record
     * probes only coins already in a lane's paying cell, which an LP-blocked coin never reaches (it is refused at intake,
     * HardRugPreFilter: 319 in 2.2 h on the 13:59 capture), so its LP_BLOCKED state was never filed: n0. Now every LIVE coin
     * whose ONLY hard safety finding is the LP rule is filed under LP_BLOCKED at intake, once per coin per 15 minutes, by its
     * band: provider lock under 30 %, 30-70 %, or the named unlocked-LP overlay. The forward labeler reads each at 5 m .. 1 h
     * (and 4 h / 24 h), with its peak and its deepest dip, so the record says whether the coins the rule keeps out drain or
     * pay. Nothing is bought; the rule is unchanged.
     */
    fun noteLpBlocked8937(ts: TokenState, hardReasons: List<String>, nowMs: Long = System.currentTimeMillis()) {
        val band = lpOnlyBand8937(hardReasons) ?: return
        val key = "lp8937|${ts.mint}"
        val last = lastFiled[key]
        if (last != null && nowMs >= last && nowMs - last < REFILE_MS) return
        // V5.0.8998 — who holds the coin's pool is part of the label. 8997 filed a coin only if it came back to intake after
        // the read (a hard-refused coin rarely does: 3 filed of 59 LP refusals on 25 Nov 12:01). Now the coin waits in
        // [pending8998] and is filed by the read's own answer (spreadReady8998), or UNREAD after [SPREAD_WAIT_MS_8997].
        // The pool read is the one the LP rule blamed: the deepest non-curve pool the safety report holds under 70 % locked.
        if (lastFiled.size > 6_000) lastFiled.entries.removeIf { nowMs - it.value > REFILE_MS }
        lastFiled[key] = nowMs
        val pool8998 = blamedPool8998(ts)
        val spread8998 = pool8998?.let { try { PoolLock8895.spreadFor8997(ts.mint, it, nowMs) } catch (_: Throwable) { null } }
        if (pool8998 != null && spread8998 == null) {
            if (pending8998.size < 2_000) pending8998[ts.mint] = Pending8998(ts, band, pool8998, nowMs) else file8998(ts, band, "UNREAD")
        } else file8998(ts, band, spread8998?.cls ?: "NO_POOL")
        sweep8998(nowMs)
    }

    private class Pending8998(val ts: TokenState, val band: String, val pool: String, val atMs: Long)
    private val pending8998 = ConcurrentHashMap<String, Pending8998>()

    /** Pure-ish: the pool the LP rule blamed — the deepest non-curve pool of the coin's safety report under 70 % locked. */
    internal fun blamedPool8998(ts: TokenState): String? {
        val fromReport = try {
            ts.safety.lpOwnership8522.pools.filter { !it.isCurve && it.lockedPct < 70.0 && it.address.length in 32..44 && it.address != ts.mint }
                .maxByOrNull { it.depthUsd }?.address
        } catch (_: Throwable) { null }
        return fromReport ?: listOf(ts.lastPricePoolAddr, ts.pairAddress).map { it.trim() }.firstOrNull { it.length in 32..44 && it != ts.mint }
    }

    /** PoolLock8895: the holders of [mint]'s blamed pool were read; the waiting coin is filed with what they are. */
    fun spreadReady8998(mint: String, nowMs: Long) {
        val p = pending8998[mint] ?: return
        val sp = try { PoolLock8895.spreadFor8997(mint, p.pool, nowMs) } catch (_: Throwable) { null } ?: return
        if (pending8998.remove(mint, p)) file8998(p.ts, p.band, sp.cls)
    }

    private fun sweep8998(nowMs: Long) {
        for ((m, p) in pending8998) if (nowMs - p.atMs >= SPREAD_WAIT_MS_8997 && pending8998.remove(m, p)) file8998(p.ts, p.band, "UNREAD")
        tick9070(nowMs)
    }

    /*
     * V5.0.9070 §DO_THE_LP_BLOCKED_COINS_RUG — owner, 29 Nov, asked what to do with the unlocked-LP coins the 70 % rule refuses
     * (lpState8725 LP_BLOCKED n464 +31.8 % forward, 83 % of the high-forecast non-pump coins): "Measure rugs first". The
     * forward labeler gives their price; whether their pool was pulled it cannot say (a drained pool prices nothing). Every
     * coin filed LP_BLOCKED is now followed for [FOLLOW_MS_9070] on its pool's own on-chain depth (OnChainDepth8038: the
     * vault read, asked once a minute through the batched mint read) and counted by what its deepest read was against its
     * first: KEPT, PULLED_50 (half the depth gone), PULLED_80 (a rug). A coin whose depth read stopped answering after a good
     * first read is LOST_READ (a drained vault reads nothing, so most of these are rugs, but it is not counted as one), and
     * a coin never read is UNREAD. The rule is unchanged and nothing is bought: this is the measurement the decision waits on.
     */
    internal class Follow9070(val firstMs: Long) {
        var first = Double.NaN; var min = Double.NaN; var lastReadAtMs = 0L; var lastAskMs = 0L; var reads = 0
        fun read(usd: Double, atMs: Long) {
            if (!(usd > 0.0) || atMs <= lastReadAtMs || atMs < firstMs) return
            if (!first.isFinite()) first = usd
            if (!min.isFinite() || usd < min) min = usd
            lastReadAtMs = atMs; reads++
        }
    }
    internal const val FOLLOW_MS_9070 = 15L * 60_000L
    private const val ASK_EVERY_MS_9070 = 60_000L
    private const val LOST_AFTER_MS_9070 = 5L * 60_000L
    private val follows9070 = ConcurrentHashMap<String, Follow9070>()
    private val rug9070 = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: the rug verdict of a finished follow. */
    internal fun verdict9070(f: Follow9070, endMs: Long): String = when {
        !f.first.isFinite() -> "UNREAD"
        f.min <= 0.2 * f.first -> "PULLED_80"
        endMs - f.lastReadAtMs > LOST_AFTER_MS_9070 -> "LOST_READ"
        f.min <= 0.5 * f.first -> "PULLED_50"
        else -> "KEPT"
    }

    /**
     * V5.0.9355 — owner, 9 Dec: "deep research these, most pumpfun coins dont display this and we ignore them". The 17:55
     * report: criticalProofPending9010 LP_OWNERSHIP_PROOF_PENDING_8522=326 with no word on which coins or pools, and
     * rug9070 followed=4. A pump.fun coin's LP is already PROVEN by construction (9032), so these waits are other coins:
     * counted here once per coin per 15 min by what the coin is and why the proof is unread, and each coin's pool depth is
     * followed on chain for 15 min (the same follow as rug9070, its own verdicts). A count only: the door is unchanged.
     */
    private val lpWait9355 = ConcurrentHashMap<String, AtomicLong>()
    private val lpWaitRug9355 = ConcurrentHashMap<String, AtomicLong>()
    private val lpWaitKind9355 = ConcurrentHashMap<String, String>()
    private val lpWaitAt9355 = ConcurrentHashMap<String, Long>()

    /** Pure: what kind of coin waits (pump.fun Mayhem / pump suffix the program has not attested / not a pump.fun coin). */
    internal fun waitKind9355(pumpMint: Boolean, programKnows: Boolean, migrated: Boolean): String =
        (if (!pumpMint) "NOT_PUMP" else if (programKnows) "PUMP_MAYHEM" else "PUMP_UNATTESTED") + (if (migrated) "_POOL" else "_CURVE")

    /** Pure: the class of an unread LP proof's [detail] (addresses and figures dropped). */
    internal fun waitWhy9355(detail: String): String =
        detail.substringBefore(';').substringBefore("pool=").trim().uppercase().replace(com.lifecyclebot.engine.Rx9764.of("[^A-Z]+"), "_").take(40).trim('_').ifBlank { "UNNAMED" }

    fun noteLpWait9355(mint: String, migrated: Boolean, detail: String, nowMs: Long = System.currentTimeMillis()) {
        val last = lpWaitAt9355[mint]
        if (last != null && nowMs - last in 0L until REFILE_MS) { tick9070(nowMs); return }
        if (lpWaitAt9355.size > 6_000) lpWaitAt9355.entries.removeIf { nowMs - it.value > REFILE_MS }
        lpWaitAt9355[mint] = nowMs
        val kind = waitKind9355(com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint),
            try { PumpFunCoin9032.programKnows9032(mint) } catch (_: Throwable) { false }, migrated)
        count8732(lpWait9355, "$kind|${waitWhy9355(detail)}")
        if (!follows9070.containsKey(mint) && follows9070.size < 500) {
            if (lpWaitKind9355.size > 2_000) lpWaitKind9355.clear()
            lpWaitKind9355[mint] = kind
            follows9070[mint] = Follow9070(nowMs)
        }
        tick9070(nowMs)
    }

    fun lpWaitLine9355(): String = "lpWait9355{coins{${top8732(lpWait9355)}} poolAfter15m{${top8732(lpWaitRug9355)}}}"

    private fun follow9070(mint: String, nowMs: Long) {
        if (mint.isBlank() || follows9070.containsKey(mint) || follows9070.size >= 500) return
        follows9070[mint] = Follow9070(nowMs)
        count8732(rug9070, "followed")
    }

    // V5.0.9075 — 9074 put the tick on every LIVE paying-cell filing (thousands a minute) and each tick walks up to 500
    //    follows; one walk every 5 s reads the same depths (they are asked for once a minute).
    private val lastTick9075 = java.util.concurrent.atomic.AtomicLong(0L)
    internal const val TICK_EVERY_MS_9075 = 5_000L

    private fun tick9070(nowMs: Long, force: Boolean = false) {
        val last = lastTick9075.get()
        if (!force && nowMs - last < TICK_EVERY_MS_9075) return
        if (!lastTick9075.compareAndSet(last, nowMs)) return
        for ((m, f) in follows9070) {
            try {
                OnChainDepth8038.chainDepthRead8551(m, nowMs)?.let { (usd, at) -> f.read(usd, at) }
                if (nowMs - f.firstMs >= FOLLOW_MS_9070) {
                    if (follows9070.remove(m, f)) {
                        val k9355 = lpWaitKind9355.remove(m)   // V5.0.9355 — an LP-wait coin's follow is counted on its own
                        if (k9355 != null) count8732(lpWaitRug9355, "$k9355:${verdict9070(f, nowMs)}") else count8732(rug9070, verdict9070(f, nowMs))
                    }
                } else if (nowMs - f.lastAskMs >= ASK_EVERY_MS_9070) {
                    f.lastAskMs = nowMs
                    OnChainDepth8038.requestMint8540(m, 30_000L)
                }
            } catch (_: Throwable) {}
        }
    }

    /** Report: the rug count of the LP-blocked coins (V5.0.9070). */
    fun rugLine9070(): String {
        tick9070(System.currentTimeMillis(), force = true)
        return "rug9070{${listOf("followed", "KEPT", "PULLED_50", "PULLED_80", "LOST_READ", "UNREAD").joinToString(" ") { "$it=${rug9070[it]?.get() ?: 0}" }} " +
            "open=${follows9070.size} rule=pool depth on chain for ${FOLLOW_MS_9070 / 60_000} min after the LP rule refused the coin; PULLED_80 = deepest read under a fifth of the first}"
    }

    private fun file8998(ts: TokenState, band: String, cls8997: String) {
        val nowMs = System.currentTimeMillis()
        count8732(blocked8937, band)
        count8732(blockedSpread8997, cls8997)
        PipelineHealthCollector.labelInc("${PREFIX_8725}LP_BLOCKED_INTAKE_8937_$band")
        follow9070(ts.mint, nowMs)   // V5.0.9070 — and its pool's on-chain depth is followed for the rug count
        ForwardReturnLabeler7731.observe(ts, "${PREFIX_8725}LP_BLOCKED", false, "${PREFIX_8725}LP_BLOCKED:$band/$cls8997", nowMs)
    }

    /**
     * Pure (V5.0.8937): the LP band when every one of [hardReasons] is the LP rule (TokenSafetyChecker's "LP only N% locked"
     * bands and the live unlocked-LP overlay), else null — a coin also refused for anything else is not the LP rule's to measure.
     */
    fun lpOnlyBand8937(hardReasons: List<String>): String? {
        if (hardReasons.isEmpty()) return null
        var band: String? = null
        for (r in hardReasons) {
            val b = when {
                r.startsWith("LP unlocked with low liquidity") -> "UNLOCKED_FLAG"
                r.startsWith("LP only ") -> com.lifecyclebot.engine.Rx9764.of("^LP only (\\d+)% locked").find(r)?.groupValues?.get(1)?.toIntOrNull()
                    ?.let { if (it < 30) "LT30" else if (it < 70) "30_70" else null }
                else -> null
            } ?: return null
            if (band == null || b == "LT30" || (b == "UNLOCKED_FLAG" && band == "30_70")) band = b
        }
        return band
    }

    private val blocked8937 = ConcurrentHashMap<String, AtomicLong>()
    // V5.0.8997 — the LP-blocked coins by who holds their pool, and the coins waiting for that read
    private val blockedSpread8997 = ConcurrentHashMap<String, AtomicLong>()
    internal const val SPREAD_WAIT_MS_8997 = 60_000L

    /** Brief (V5.0.8997): LP-blocked coins filed, by the class of their pool's holders. */
    fun spreadLine8997(): String = "lpBlockedSpread8997{${top8732(blockedSpread8997)}} pending8998=${pending8998.size}"

    /** V5.0.8732 — the second status line: which proofs the PENDING coins wait on and what the admission decided of them. */
    fun waitLine8732(): String = "payCell8732[waits{${top8732(waits8732)}} admission{${top8732(decisions8732)}}" +
        " lastWait=${lastWait8732.ifBlank { "-" }} lastTrace=${lastTrace8732.ifBlank { "-" }}]"

    fun statusLine8725(): String = "lpState8725[" + STATES_8725.joinToString(" ") { st ->
        val s = try { ForwardReturnLabeler7731.laneStatFor7737("$PREFIX_8725$st") } catch (_: Throwable) { null }
        st + "=" + (if (s == null || s.n60 <= 0) "n0" else "n${s.n60}/${"%+.1f".format(s.meanNet60Pct)}%±${"%.1f".format(s.stderr60Pct)}/run${"%.0f".format(100.0 * s.runnerRate60)}%")
    } + " intakeLpBlocked8937{${top8732(blocked8937)}} " + rugLine9070() +
        " rule=paying-cell coins by what the live buy door said, forward net; from 8937 LP_BLOCKED also follows every LIVE coin only the LP rule refused at intake; the door is unchanged]"

    // ───────────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // V5.0.9163 §THE_LP_RULE_BINDS_ON_ITS_OWN_RECORD — owner, 2 Dec 02:57: "buys are meant to be landing within 5 secinds";
    // 03:01: "you must fix all the issues you have found". This record was built (8725) to answer the one question the LP
    // rule's bind should rest on — do the paying-cell coins it turns away pay or drain — and "the door is unchanged" until it
    // did. It has answered. 2 Dec 02:50 (5.0.9162), on the device: LP_BLOCKED n558 +29.0 % +- 3.5, runners 30 %; PROVEN n916
    // -9.8 %; PENDING n920 +1.9 % +- 2.5. Research rows to 2 Dec 02:35, first per coin: LP_BLOCKED n222 +23.8 % +- 4.8, median
    // +15.7, +25 % hit 51 %, rug80 12 % (inside that mean), both halves positive (+18.7 / +28.8), every day positive; PROVEN
    // n635 -15.4 %. The buy door also waited LP_OWNERSHIP_PROOF_PENDING_8522 521 times in 28 min (02:50).
    //
    // Rule: for a LIVE coin in its lane's paying cell (it reached this record through CandidateAdmission8136 within
    // [CELL_MS_9163]), an LP answer of BLOCKED for the lock itself (provider-reported unlocked, or under the required lock) is
    // answered by this record while the record proves those coins pay (n >= 30 and mean above zero by two standard errors on
    // the hour net). Authorities, hard safety, holders, sellability, the exit-depth floor and every other proof still decide;
    // the door's own probe (which files this record) still sees the raw LP answer, so the record keeps measuring, and the
    // bind returns by itself the moment the record stops proving. PENDING is not lifted: its record (+1.9 % +- 2.5) is unproven.
    // ───────────────────────────────────────────────────────────────────────────────────────────────────────────────────
    internal const val CELL_MS_9163 = 10L * 60_000L
    internal const val LIFTED_REASON_9163 = "LP_RECORD_PAYS_9163"
    private val cellCoin9163 = ConcurrentHashMap<String, Long>()
    private val lifted9163 = AtomicLong(0L)
    private val keptBlocked9163 = AtomicLong(0L)
    private val LOCK_REASONS_9163 = setOf("LP_UNLOCKED_CONFIRMED_8522", "LP_LOCK_BELOW_REQUIRED_8522")

    /** Pure: does a record of [n] labels, [meanPct], standard error [sePct] prove the coins pay? */
    internal fun proves9163(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= 30 && meanPct.isFinite() && sePct.isFinite() && meanPct - 2.0 * sePct > 0.0

    /** Is the LP_BLOCKED record proven to pay now? */
    internal fun blockedPays9163(): Boolean = try {
        val s = ForwardReturnLabeler7731.laneStatFor7737("${PREFIX_8725}LP_BLOCKED")
        s != null && proves9163(s.n60, s.meanNet60Pct, s.stderr60Pct)
    } catch (_: Throwable) { false }

    /** Is [mint] a coin in the population this record measures (a LIVE paying-cell candidate within [CELL_MS_9163])? */
    fun carriesCell9163(mint: String, nowMs: Long): Boolean =
        cellCoin9163[mint]?.let { nowMs - it in 0L..CELL_MS_9163 } == true

    /** Pure: the LP answer for a coin [inCell] given the record [pays]; only a lock BLOCKED changes. */
    internal fun lift9163(r: com.lifecyclebot.engine.LiquidityOwnership8522.Result, inCell: Boolean, pays: Boolean): com.lifecyclebot.engine.LiquidityOwnership8522.Result =
        if (r.status != com.lifecyclebot.engine.LiquidityOwnership8522.Status.BLOCKED || r.reason !in LOCK_REASONS_9163 || !inCell || !pays) r
        else com.lifecyclebot.engine.LiquidityOwnership8522.Result(com.lifecyclebot.engine.LiquidityOwnership8522.Status.PROVEN,
            LIFTED_REASON_9163, "LP record pays (lpState8725 LP_BLOCKED); was ${r.reason}: ${r.detail.take(120)}")

    /** PreTradeHardGate / BuyRouteSafety8522: the LP answer for a live buy of [mint]. A door probe ([probing]) sees it raw. */
    fun answer9163(r: com.lifecyclebot.engine.LiquidityOwnership8522.Result, mint: String, nowMs: Long, probing: Boolean = false): com.lifecyclebot.engine.LiquidityOwnership8522.Result {
        // V5.0.9185 — the LP_BLOCKED record is read on the same hour labels that keep the last mark before a price vanishes
        //    (ReadyPocket9161.SAFETY_ANSWERED_9185); 9181 lifted 573 LP lock blocks on it (lpBind9163 lifted=573). Not lifted now.
        if (!ReadyPocket9161.SAFETY_ANSWERED_9185) return r
        if (probing || r.status != com.lifecyclebot.engine.LiquidityOwnership8522.Status.BLOCKED || r.reason !in LOCK_REASONS_9163) return r
        val out = lift9163(r, carriesCell9163(mint, nowMs), blockedPays9163())
        if (out !== r) lifted9163.incrementAndGet() else keptBlocked9163.incrementAndGet()
        return out
    }

    /** TokenSafetyChecker (LIVE): may the LP lock band be a penalty rather than a hard block for [mint] now? */
    fun safetyBandLifted9163(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        ReadyPocket9161.SAFETY_ANSWERED_9185 && carriesCell9163(mint, nowMs) && blockedPays9163()   // V5.0.9185

    fun statusLine9163(): String = "lpBind9163{recordPays=${blockedPays9163()} lifted=${lifted9163.get()} keptBlocked=${keptBlocked9163.get()} " +
        "cellCoins=${cellCoin9163.size} recordLiftEnabled=${ReadyPocket9161.SAFETY_ANSWERED_9185} " +
        if (ReadyPocket9161.SAFETY_ANSWERED_9185)
            "rule=only eligible lock blocks in the measured cell can change when the record passes, pending stays pending}"
        else "rule=research only, LP blocks and pending checks stand, lift counters exclude disabled checks}"

    internal fun resetForTests9163() { cellCoin9163.clear(); lifted9163.set(0L); keptBlocked9163.set(0L) }
    internal fun markCellForTest9163(mint: String, atMs: Long) { cellCoin9163[mint] = atMs }

}
