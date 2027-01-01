package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.execution.MintIntegrityGate

/**
 * V5.0.3692 — final live pre-broadcast rug defense.
 *
 * This is the layer that was missing from the earlier audit: LiveBuyAdmissionGate
 * only proved safety was present/fresh/not HARD_BLOCK. It did NOT hard-stop
 * live buys when RugCheck was still pending/unknown, holder data was absent,
 * mint/freeze authority was unknown/active, exact mint was quarantined, or a
 * holder-concentration rug shape was visible.
 *
 * This gate is intentionally LIVE-only and immediately-before-broadcast. Paper
 * training can keep sampling; real SOL cannot.
 */
object PreTradeHardGate {
    data class Verdict(val allowed: Boolean, val reason: String, val detail: String = "", val pendingProofs: List<String> = emptyList())

    private const val MIN_LIVE_LIQ_USD = 1_500.0
    // V5.0.4090 — ABSOLUTE LIQUIDITY HARD-FLOOR for ALL live entries (operator
    // P0: CATASTROPHIC_STOP_LOSS_OVERRUN_-47pct cost the wallet -0.146 SOL on a
    // single STANDARD trade with $192 entry liquidity. STRICT_SL fired at -10%
    // but realized exit was -47% because the pool was too thin to absorb the
    // sell at anywhere near the SL price). Below ~$500 the pool cannot safely
    // execute any meaningful exit — slippage will catastrophically overrun any
    // stop loss. This is independent of lane: even MOONSHOT (which expects to
    // trade thin variance) cannot exit safely from a sub-$500 pool. Soft
    // MIN_LIVE_LIQ_USD penalty above this remains for size-shaping.
    private const val MIN_LIVE_LIQ_HARD_FLOOR_USD = 500.0

    /**
     * V5.0.9128 §AN_OFF_PUMP_COIN_IS_NOT_BOUGHT_THIN — owner, 30 Nov 23:37: "the money was lost to shit trades you insisted
     * we unlocked". Journal 30 Nov (Brisbane): four live buys never closed, 0.1735 SOL — ZEECASH (JAGHWwwT, 16:50, liquidity
     * $542, research row min -99.997 % inside the hour), DUCK (AGcQAmcJ, 16:51, $504), 9fHHaQEX (20:29, $1,070, local Meteora
     * DBC buy) and PEPER (BtjdLvXi, 23:23, local Meteora DBC buy): every one an off-pump.fun coin minutes old with liquidity
     * just over the $500 exit floor. The 26-30 Nov research rows (1 h horizon, one row per coin): off-pump coins under 10 min
     * old under $8.7k liquidity n=216, mean net -8 % to -18 % per band, +25 % reached by 11-26 %; at $8.7k and over n=375,
     * mean net +26.6 %, +25 % reached by 54 % (the same line as the winning pocket, PocketFunnel9125). An off-pump coin whose
     * liquidity reads under [OFF_PUMP_MIN_LIQ_USD_9127] is refused live (paper and shadow still watch it); pump.fun coins
     * keep their rules.
     */
    internal const val OFF_PUMP_MIN_LIQ_USD_9127 = 8_700.0
    internal const val OFF_PUMP_THIN_LIQ_9127 = "OFF_PUMP_THIN_LIQUIDITY_9127"

    /** Pure: the refusal detail for an off-pump coin at [liqUsd] (unread or zero = not judged here), or null. */
    internal fun offPumpThinLiq9127(isPump: Boolean, liqUsd: Double): String? =
        if (!isPump && liqUsd.isFinite() && liqUsd > 0.0 && liqUsd < OFF_PUMP_MIN_LIQ_USD_9127)
            "liq=\$${liqUsd.toInt()} min=\$${OFF_PUMP_MIN_LIQ_USD_9127.toInt()} (off pump.fun)" else null

    /**
     * V5.0.9131 §A_YOUNG_LIQUID_PUMP_COIN_IS_BOUGHT_ON_ITS_LAUNCH_READ — owner, 1 Dec 02:59: "it still needs to buy in those
     * zones but volume and metrics have to support it". 1 Dec 02:25:43 Crack (Btp94b4R, pump.fun, ~7 min old, liquidity $13.7k)
     * was -96.5 % 33 s after its fill (-97.6 %, -0.0427 SOL, 52 % of the session's loss). Its launch read at decision: bundle
     * 0.287 % of supply.
     * Zone: a pump.fun coin 1-30 min old with liquidity >= $8.7k. Research rows 28 Nov-1 Dec, first decision per coin, 1 h:
     * 145 coins, median -33.2 %, 43 % fell 80 %+, yet 12 % doubled (mean -3.4 +- 29.5: the zone itself is not proven to lose).
     * Joined to the edge dataset's launch facts at decision (LaunchFacts8840: % of the 1e9 supply, from witnessed prints):
     *  - dump signature (sniper share > [YP_SNIPER_MAX_PCT_9131], or bundle > [YP_BUNDLE_MAX_PCT_9131], or top-5 holders >
     *    [YP_TOP5_MAX_PCT_9131]): 39 coins, median -91.9 %, mean -61.1 +- 7.5 % (at the terciles' half these lines: 59 coins
     *    -45.5 +- 7.8 %, older / newer half -46.7 / -43.9 %) -> not bought live;
     *  - launch read missing: 58 coins, mean -24.1 +- 7.5 % (older / newer -12.3 / -33.1 %) -> the buy waits for the read;
     *  - clean: bought as before, through every other door (62 coins, median -18.2 %, mean +51.8 +- 68.0: not yet proven to
     *    pay; which volume read makes it pay is for the entry-cell record to prove, not this door).
     * Coins under a minute old, from 30 minutes on, under $8.7k or off pump.fun are not judged here; an unknown age is not judged.
     */
    internal const val YOUNG_PUMP_MIN_AGE_MS_9131 = 60_000L
    internal const val YOUNG_PUMP_MAX_AGE_MS_9131 = 30L * 60_000L
    internal const val YP_SNIPER_MAX_PCT_9131 = 1.474
    internal const val YP_BUNDLE_MAX_PCT_9131 = 0.282
    internal const val YP_TOP5_MAX_PCT_9131 = 5.76
    internal const val YOUNG_PUMP_DUMP_SIGNATURE_9131 = "YOUNG_PUMP_DUMP_SIGNATURE_9131"
    internal const val YOUNG_PUMP_LAUNCH_READ_PENDING_9131 = "YOUNG_PUMP_LAUNCH_READ_PENDING_9131"

    /** Pure: is a coin of [ageMs] at [liqUsd] in the young liquid pump.fun zone (unread age or depth = not judged)? */
    private val seen9170 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    /** V5.0.9170 — the young-pump launch read, counted (CLEAN / SIGNATURE / UNREAD); it no longer refuses or waits. */
    internal fun note9170(k: String) { if (!probing8705()) seen9170.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet() }
    fun statusLine9170(): String = "youngPumpRead9170{" + seen9170.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" } +
        " rule=recorded only: the 9131 dump signature flagged 54 % of 11x launches vs 58 % of all, so it does not refuse}"

    internal fun youngPumpZone9131(isPump: Boolean, ageMs: Long?, liqUsd: Double): Boolean =
        isPump && ageMs != null && ageMs >= YOUNG_PUMP_MIN_AGE_MS_9131 && ageMs < YOUNG_PUMP_MAX_AGE_MS_9131 &&
            liqUsd.isFinite() && liqUsd >= OFF_PUMP_MIN_LIQ_USD_9127

    /** Pure: the dump-signature detail from a launch read (sniper / bundle / top-5 % of supply), "" when clean, null when unread. */
    internal fun dumpSignature9131(sniperPct: Double, bundlePct: Double, top5Pct: Double): String? {
        if (!sniperPct.isFinite() || !bundlePct.isFinite() || !top5Pct.isFinite()) return null
        val why = listOfNotNull(
            if (sniperPct > YP_SNIPER_MAX_PCT_9131) "snipers=${"%.2f".format(java.util.Locale.US, sniperPct)}%>$YP_SNIPER_MAX_PCT_9131" else null,
            if (bundlePct > YP_BUNDLE_MAX_PCT_9131) "bundle=${"%.3f".format(java.util.Locale.US, bundlePct)}%>$YP_BUNDLE_MAX_PCT_9131" else null,
            if (top5Pct > YP_TOP5_MAX_PCT_9131) "top5=${"%.2f".format(java.util.Locale.US, top5Pct)}%>$YP_TOP5_MAX_PCT_9131" else null)
        return why.joinToString(" ")
    }

    private const val TOP_HOLDER_FATAL_PCT = 35.0
    private const val SAFETY_FRESH_MS = 120_000L

    // V5.0.9607 — the gate's own figures for a refusal, kept by coin for the failed-buy row. XMAS PEPE (DrubtcE3Yo), 18 Dec
    // 00:20, 00:23 and 00:30: three live buys refused PRETRADE_LP_LOCK_BELOW_REQUIRED_8522 and the row printed
    // "lpLock=-1.0", the safety report's unread figure, not the pool and the locked share this gate refused on.
    private val lastBlock9607 = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, String, String>>()
    /** The detail of [mint]'s last hard block when [reason] names it and it is under 60 s old at [atMs]; null otherwise. */
    fun lastBlockDetail9607(mint: String, reason: String, atMs: Long): String? =
        lastBlock9607[mint]?.takeIf { atMs - it.first in 0L..60_000L && reason.contains(it.second) }?.third

    private fun block(ts: TokenState, reason: String, detail: String): Verdict {
        if (probing8705()) return Verdict(false, reason, detail)
        try {
            if (lastBlock9607.size >= 512) lastBlock9607.clear()
            lastBlock9607[ts.mint] = Triple(System.currentTimeMillis(), reason, detail.take(220))
        } catch (_: Throwable) {}
        try {
            ForensicLogger.lifecycle(
                "PRETRADE_HARD_BLOCK",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason detail=${detail.take(180)}"
            )
            ForensicLogger.lifecycle(
                "BUY_GATE_DECISION",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=HARD_BLOCK reason=$reason source=PreTradeHardGate liveEligible=false",
            )
            PipelineHealthCollector.labelInc("PRETRADE_HARD_BLOCK_$reason")
        } catch (_: Throwable) {}
        return Verdict(false, reason, detail)
    }

    internal fun requestDeferredHolders9883(mint: String, pending: List<String>) {
        if (pending.any { it.startsWith("HOLDER_") }) {
            com.lifecyclebot.engine.truth.ProofLanded9409.awaitingHolders(mint)
            com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.requestFresh(mint, SAFETY_FRESH_MS)
        }
    }

    private fun deferSafetyProof(ts: TokenState, reason: String, pending: List<String>, callSite: String): Verdict {
        val detail = pending.joinToString("|").take(220)
        val verdict = Verdict(false, "DEFER_SAFETY_PROOF", "$reason|$detail", pending.map { it.substringBefore(':') }.distinct())
        // A probe must return its typed verdict before queueing or marking a
        // candidate. Admission owns the corresponding priority request.
        if (probing8705()) return verdict
        SafetyProofPriority8310.noteDeferred8310(ts.mint, reason)
        requestDeferredHolders9883(ts.mint, pending)
        try {
            ForensicLogger.lifecycle(
                "PRETRADE_SAFETY_PROOF_DEFER",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason pending=$detail site=$callSite",
            )
            ForensicLogger.lifecycle(
                "BUY_GATE_DECISION",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=DEFER reason=$reason source=PreTradeHardGate liveEligible=pending_proof",
            )
            PipelineHealthCollector.labelInc("PRETRADE_DEFER_$reason")
        } catch (_: Throwable) {}
        return verdict
    }

    /**
     * V5.0.9010 — the 25 Nov 18:23 capture named LIVE_CRITICAL_PROOF_PENDING_8373 as the largest deferral of all (1,207 in
     * 13 minutes: MOONSHOT 442, SHITCOIN 352, EXPRESS 281, CORE 132) and nothing in any export says WHICH of the door's eight
     * proofs was unread, because the admission probe answers without a log. Counted here by proof name (the detail after
     * the first ':' dropped), probe and door alike, so the next capture states it. A count only: nothing is decided on it.
     */
    private val pendingByProof9010 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    internal fun proofName9010(pending: String): String = pending.substringBefore(':').trim().uppercase().take(40)
    private fun notePending9010(pending: List<String>) {
        for (p in pending) {
            val k = proofName9010(p)
            if (k.isNotBlank() && (pendingByProof9010.size < 24 || pendingByProof9010.containsKey(k)))
                pendingByProof9010.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        }
    }
    fun pendingProofLine9010(): String = "criticalProofPending9010{" + pendingByProof9010.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}" +
        " " + (try { com.lifecyclebot.engine.truth.LpStateRecord8725.lpWaitLine9355() } catch (_: Throwable) { "" })   // V5.0.9352

    /** Essential proof is a live spending prerequisite, not a tunable quality score. */
    internal fun criticalProofPending8373(pending: Collection<String>): List<String> = pending.filter { reason ->
        reason.startsWith("RUGCHECK_PENDING_OR_UNKNOWN:") ||
            reason == "MINT_AUTHORITY_UNKNOWN" ||
            reason == "HOLDER_DATA_UNKNOWN" ||
            reason == "HOLDER_DISTRIBUTION_PENDING" ||
            reason == "HOLDER_DATA_PENDING" ||
            reason.startsWith("LP_OWNERSHIP_PROOF_PENDING_8522") ||
            reason.startsWith("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP:") ||
            reason == "LIQUIDITY_PROOF_PENDING"
    }.distinct()

    /** An invalid numeric feed cannot erase another provider's concentration finding. */
    internal fun topHolderPct8522(statePct: Double?, reportPct: Double): Double =
        listOfNotNull(statePct, reportPct).filter { it.isFinite() && it >= 0.0 }
            .maxOrNull()?.coerceAtMost(100.0) ?: -1.0

    internal data class HolderProof8522(val adversePct: Double, val freshPct: Double?,
                                       val stateDated9751: Boolean = false)

    /** Undated state can preserve a warning; only dated current report evidence can authorize spending. */
    internal fun holderProof8522(statePct: Double?, report: SafetyReport, nowMs: Long): HolderProof8522 {
        val fresh = report.topHolderPct.takeIf {
            it.isFinite() && it >= 0.0 && report.topHolderObservedAtMs8522 > 0L &&
                nowMs - report.topHolderObservedAtMs8522 in 0L..SAFETY_FRESH_MS
        }?.coerceAtMost(100.0)
        return HolderProof8522(topHolderPct8522(statePct, report.topHolderPct), fresh)
    }

    /**
     * V5.0.8960 §THE_READING_IS_AS_OLD_AS_ITS_TIMESTAMP — the owner, 23 Nov: "we are looking at the tokens at the wrong
     * time". [topHolderPct8522] takes the max of the state reading and the report with no age on either, and the state
     * reading carries no date at all (TokenFacts stamps TOP_HOLDER_PCT legacy(.., 0L)). So a launch-moment reading — a
     * dev's opening bag, which is largest in the first seconds of a coin's life — hard-blocked the coin for the rest of
     * its life: no fresher, better readout could ever clear it. The 8949 launch rule (n3104, +7.1 %, 10x+ 0.3 %) lost 25
     * of 50 armed-fire episodes to exactly this block on the 23:03 capture.
     *
     * The adverse reading is now the freshest DATED evidence: a fresh report governs, a fresh dated state read is used
     * when the report is not fresh, and only when neither is fresh does the old max stand. Undated state never overrides a
     * fresher dated reading. [HolderProof8522.freshPct] is unchanged, so every deferral and every authorisation path
     * behaves exactly as before: this decides only which reading the 35 % fatal is applied to.
     */
    internal fun holderProofDated8960(statePct: Double?, stateAtMs: Long, report: SafetyReport, nowMs: Long): HolderProof8522 {
        val fresh = report.topHolderPct.takeIf {
            it.isFinite() && it >= 0.0 && report.topHolderObservedAtMs8522 > 0L &&
                nowMs - report.topHolderObservedAtMs8522 in 0L..SAFETY_FRESH_MS
        }?.coerceAtMost(100.0)
        val freshState = statePct?.takeIf {
            it.isFinite() && it >= 0.0 && stateAtMs > 0L && nowMs - stateAtMs in 0L..SAFETY_FRESH_MS
        }?.coerceAtMost(100.0)
        val adverse = when {
            freshState != null && fresh != null -> maxOf(freshState, fresh)
            freshState != null -> freshState
            fresh != null -> fresh
            else -> topHolderPct8522(statePct, report.topHolderPct)
        }
        return HolderProof8522(adverse, fresh, freshState != null)
    }

    // Native scoring cannot award a healthy distribution from an undated launch
    // snapshot. Preserve an adverse warning in the absence of a dated replacement.
    // freshPct remains the separate spending proof used by the hard gate.
    internal fun moonshotHolder9751(proof: HolderProof8522): Double =
        if (proof.freshPct != null || proof.stateDated9751 || proof.adversePct > com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.HEALTHY_HOLDER_MAX9751) proof.adversePct else -1.0

    internal fun moonshotHolder9751(ts: TokenState, nowMs: Long): Double =
        moonshotHolder9751(holderProof8960(ts, ts.safety, nowMs))

    /** The coin's own dated holder evidence (TokenFacts), so the fatal is applied to a reading, not a memory. */
    internal fun holderProof8960(ts: TokenState, report: SafetyReport, nowMs: Long): HolderProof8522 {
        val fact = try {
            com.lifecyclebot.engine.truth.TokenFacts.snapshotFact(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.TOP_HOLDER_PCT)
        } catch (_: Throwable) { null }
        val reported = holderProofDated8960(fact?.value ?: ts.topHolderPct, fact?.observedAtMs ?: 0L, report, nowMs)
        val chain = com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(ts.mint, SAFETY_FRESH_MS, nowMs)
            ?: return reported
        val stateFresh = fact?.takeIf { nowMs - it.observedAtMs in 0L..SAFETY_FRESH_MS }?.value ?: 0.0
        return HolderProof8522(maxOf(chain.pct, stateFresh, reported.freshPct ?: 0.0), reported.freshPct ?: chain.pct)
    }

    /**
     * V5.0.10014 — the coin's ONE holder record, as every live-buy check reads it: the freshest dated reading
     * ([holderProof8960]: fact, safety report, chain top-10), else the worst undated reading any of those stores holds.
     * Null only when no store on the phone holds a reading; the live buy then asks the chain for a fresh read.
     * Replaces the entry advisors' private outside-provider walk (ProviderProofWalker, 403 / throttled), which scored a
     * coin "holder cascade blind" while its own RPC top-10 read sat in its safety report: 1 Jan 18:17 (5.0.10013),
     * EYeqDo +511 % and FAXTtQ +303 % held by LIVE_RUG_RISK_HARD_BLOCK_6405.
     */
    internal fun holderRecord10014(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double? {
        val proof = try { holderProof8960(ts, ts.safety, nowMs) } catch (_: Throwable) { null }
        proof?.freshPct?.let { return maxOf(it, proof.adversePct) }
        return listOfNotNull(
            try { com.lifecyclebot.engine.truth.TokenFacts.topHolderPct(ts) } catch (_: Throwable) { null },
            ts.safety.topHolderPct.takeIf { it >= 0.0 },
            try { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.top10Pct(ts.mint) } catch (_: Throwable) { null },
        ).filter { it in 0.0..100.0 }.maxOrNull()
    }

    /** V5.0.10014 — the coin's ONE liquidity record (the fact slot, then the pool / curve read); null when unread. */
    internal fun liquidityRecord10014(ts: TokenState): Double? =
        (try { com.lifecyclebot.engine.truth.TokenFacts.snapshotFact(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.LIQUIDITY_USD)?.value } catch (_: Throwable) { null }
            ?: ts.tokenMap.liquidityUsd ?: ts.lastLiquidityUsd).takeIf { it > 0.0 }

    /**
     * V5.0.8684 — the buy door's confirmed top-holder hard block, readable BEFORE a ticket is spent (CandidateAdmission8136).
     * 8680: PRETRADE_HARD_BLOCK_TOP_HOLDER_CONCENTRATION=24 — candidates admitted, FDG-allowed and ticketed, then refused here,
     * each one a dropped ticket and a lease backoff (BUY_LEASE_BACKOFF_ENDS_TICKET_8545). Same proof, same threshold.
     */
    fun holderBlock8684(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        // V5.0.9219 — an armed launch fire's holders are read as a launch's, from its own trades (launchSingleRead9219)
        val launch9219 = launchSingleRead9219(ts.mint, nowMs)
        if (launch9219 != null) return launchHolderBlock9219(launch9219).also { noteLaunchRead9219(it) }
        return holderBlockFor9020(holderProof8960(ts, ts.safety, nowMs).adversePct, ts.mint)
    }

    // ── V5.0.9219 §A_LAUNCH_FIRE_IS_READ_AS_A_LAUNCH — owner's phone, 3 Dec 12:50 (5.0.9216): 25 launch-age fires, 9 judged,
    //    8 of the 9 refused `SAFETY_REFUSED_8136>TOP_HOLDER_CONCENTRATION` (10:11: 5 of 10); the head ARMED on test picks
    //    n182 +74.2 % +/- 22.4, admitted 0. The rule's top-10 arm (35 %, or 50 % with a single-wallet reading) refuses a
    //    launch by arithmetic: at the fire's cap ($5.0-5.7k in that report, ~51 SOL of virtual reserve) a pump.fun curve
    //    has sold about 44 % of supply, and its first buyers are its ten largest wallets.
    //    Measured on the owner's exports of 3 Dec 10:16 (pump.fun coins, first decision per coin per Brisbane day,
    //    30 Nov-3 Dec; RUN = +25 % before -15 %, STOP = the reverse), coins first decided at 2 minutes old or less:
    //      top-10 share   under 35 %: 92 RUN / 205 STOP   35-50 %: 25 / 79   50 %+: 64 / 101
    //      largest wallet under 5 %: 104 / 212   5-10 %: 25 / 45   10-20 %: 7 / 25   20 %+: 7 / 14
    //    and of 305 pump coin-days refused on this reason with their dataset row, 177 were the top-10 arm and 119 the
    //    single-wallet arm. Past 2 minutes the 5-10 % wallet band read 0 RUN / 9 STOP, so nothing changes there.
    //    For a coin inside an ARMED launch-age fire's served window whose launch the tape followed (LaunchFacts8840 holds
    //    its largest unnamed wallet), the holder question is answered from those trades: one wallet at
    //    [LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219] (the upper end of the owner's "5% - 10%") or more refuses; the top-10 arm,
    //    the holder-data waits and the unverified-distribution defer are not asked of it. Every other coin, and a fire
    //    whose launch was not followed, is judged exactly as before. Freeze / mint authority, sellability, the risk
    //    text, LP custody and depth are unchanged for every coin. ──
    internal const val LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219 = 10.0
    private val launchPassed9219 = java.util.concurrent.atomic.AtomicLong(0L)
    private val launchRefused9219 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: a launch's holder answer: its largest unnamed wallet at the limit or over refuses. */
    internal fun launchHolderBlock9219(singlePct: Double): String? =
        if (singlePct.isFinite() && singlePct >= LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219) "TOP_HOLDER_CONCENTRATION" else null

    /** The largest unnamed wallet's share of an ARMED launch fire (launch-age head or proven launch rule) whose launch the tape followed; null for every other coin. */
    internal fun launchSingleRead9219(mint: String, nowMs: Long): Double? {
        // V5.0.9220 — and a coin carrying the proven launch rule's live armed fire (LaunchSniper8748): 12:50 on 5.0.9216,
        // `LAUNCH_RULE_8748{COINS=21 REFUSE=18 DEFER_DATA=3 ... safety8943{TOP_HOLDER_CONCENTRATION=17}}` (DATA_MAP §326)
        val armed9352 = try {
            com.lifecyclebot.engine.truth.LaunchAge9073.firing9219(mint, nowMs) || com.lifecyclebot.engine.truth.LaunchSniper8748.firing9220(mint, nowMs) ||
                // V5.0.9236 — a runner-hunter pick is read the same way: its model was trained on these tape facts. Walk-forward picks
                //    (20 s fill): largest wallet >= 10 % n15 -23.7 %, < 10 % n357 +16.5 %; 01:35 report: 6 of 7 pick refusals were
                //    MICRO_CAP_HOLDERS_9138 on the top-10 read, which the picks were never graded on
                com.lifecyclebot.engine.truth.RunnerHunter9230.earnedFire9727(mint, nowMs)   // V5.0.9727 — was every pick
        } catch (_: Throwable) { false }
        // V5.0.9352 — and a pump.fun coin still on its curve in its first two minutes: the measurement the launch rule rests on
        //    (9219, above) was taken on EVERY pump.fun coin first decided at two minutes old or less, not only on armed fires
        val young9352 = !armed9352 && armedOnly9352.get() != true && (youngCurve9352(mint, nowMs) || onCurve9358(mint))   // V5.0.9358 — any age on the curve
        val firing = armed9352 || young9352
        if (!firing) return null
        // V5.0.9349 — 9 Dec 17:55 (5.0.9347): pickStops9341 SAFETY_REFUSED>TOP_HOLDER_CONCENTRATION=40 of 61 pick looks while
        //    pickHolderArm9347 stayed empty: every one was refused at admission by the generic rule (one wallet 5 %, top-10
        //    35/50 %), because the tape had not followed the pick's launch. The pick's graded rule is its largest wallet
        //    (walk-forward: >= 10 % n15 -23.7 %, < 10 % n357 +16.5 %). When the tape has no reading, a complete on-chain
        //    holder read of the same fact answers it at the same 10 %. No reading at all: the generic rule, as before.
        val witnessed = com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first
            ?.takeIf { tapeSawHolder9731(it.top1Pct) }   // V5.0.9731 — else the chain's own holder read answers
            ?: return pickChainSingle9349(mint, nowMs) ?: (if (young9352) youngCurveChainSingle9352(mint, nowMs) else null)
        if (!singleJudged9020(witnessed.top1Pct, witnessed.top1UnnamedPct).isFinite()) return null
        if (young9352 && !probing8705()) try { PipelineHealthCollector.labelInc("YOUNG_CURVE_TAPE_WALLET_READ_9352") } catch (_: Throwable) {}
        if (young9352 && !probing8705() && !youngCurve9352(mint, nowMs)) try { PipelineHealthCollector.labelInc("CURVE_ANY_AGE_WALLET_READ_9358") } catch (_: Throwable) {}
        return singleHolderPct9019(mint).takeIf { it.isFinite() && it >= 0.0 }
    }

    // ── V5.0.9352 §A_YOUNG_CURVE_COIN_IS_READ_AS_A_LAUNCH — owner, 10 Dec 02:17: "pumpfun born coins are handled totally wrong".
    //    On the curve the first buyers ARE the ten largest wallets: 793.1M of 1,000M tokens are sold along it, 38.9 % of supply
    //    by a $5k cap and 59 % by $10k at SOL $72.6 (pump-public-docs constants; docs/DATA_MAP.md section 5.0.9352), so the
    //    generic top-10 arm (35 %, 50 % with a wallet reading) refuses by arithmetic. The 9219 measurement above (pump.fun
    //    coins first decided at two minutes old or less, 30 Nov-3 Dec): top-10 50 %+ ran 64 of 165 (39 %), under 35 % 92 of
    //    297 (31 %); largest wallet 5-10 % 25 of 70 (36 %), under 5 % 104 of 316 (33 %), 10-20 % 7 of 32 (22 %). The top-10
    //    arm and the 5 % wallet arm did not separate; a wallet at 10 %+ did. 9219 applied that only to armed fires. It now
    //    reads every coin the pump.fun program made that is still on its curve and at most [YOUNG_CURVE_MAX_AGE_MS_9352] old,
    //    when its largest unnamed wallet has a reading (the launch tape, else a complete on-chain holder read). No reading,
    //    an unknown birth, an older or graduated coin: the generic rule, as before ("past 2 minutes the 5-10 % wallet band
    //    read 0 RUN / 9 STOP"). Authorities, sellability, the risk text, LP custody and depth are unchanged. ──
    internal const val YOUNG_CURVE_MAX_AGE_MS_9352 = 120_000L

    /** Pure: a coin the pump.fun program made, still on its curve, with a known birth at most two minutes ago. */
    internal fun youngCurveOf9352(programMade: Boolean, graduated: Boolean, ageMs: Long?): Boolean =
        programMade && !graduated && ageMs != null && ageMs in 0L..YOUNG_CURVE_MAX_AGE_MS_9352

    internal fun youngCurve9352(mint: String, nowMs: Long): Boolean = try {
        val made = com.lifecyclebot.engine.truth.PumpFunCoin9032.programKnows9032(mint)
        made && youngCurveOf9352(true, com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint),
            FreshLaunchIntake8303.createBirthMs8303(mint)?.let { nowMs - it })
    } catch (_: Throwable) { false }

    // ── V5.0.9358 §A_CURVE_COIN_IS_READ_AS_A_LAUNCH_AT_ANY_AGE — owner, 10 Dec 10:27: "let change the top holder rule".
    //    5.0.9352 full report (03:42): runnerSafety9081 — of 143 coins that ran 4x+ in 24 h the phone held 3; 39 were first
    //    refused on safety, and 8 of the 10 largest (+9,240 %, +2,838 %, +1,453 %, +1,088 %, +885 %, +797 %, +622 %, +595 %
    //    peaks) on TOP_HOLDER_CONCENTRATION. On the curve the buyers of 793.1M curve tokens ARE the top ten wallets at every
    //    age, not only in the first two minutes, so the combined top-10 arm reads curve progress. A pump.fun coin still on
    //    its curve, at any age, is read as a launch: one unnamed wallet at [LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219] or more
    //    refuses; no top-10 arm; no holder-data wait when the wallet is read. No wallet read, a graduated or non-pump.fun
    //    coin: the generic rule as before. Evidence against, kept in view: 9352's note "past 2 minutes the 5-10 % wallet
    //    band read 0 RUN / 9 STOP" (n9). Peaks above are not banked returns. ──
    internal fun onCurve9358(mint: String): Boolean = try {
        com.lifecyclebot.engine.truth.PumpFunCoin9032.programKnows9032(mint) &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)
    } catch (_: Throwable) { false }

    /** V5.0.9358 — MicroCapHolders9138's read: a coin on its curve is read as a launch; any other coin, the armed fire alone. */
    fun microCapSingleRead9358(mint: String, nowMs: Long): Double? =
        if (onCurve9358(mint)) launchSingleRead9219(mint, nowMs) else armedLaunchSingleRead9352(mint, nowMs)

    /** V5.0.9358 — the final gate's combined top-10 block does not read a curve coin whose largest wallet is read. */
    fun curveTop10Moot9358(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        onCurve9358(mint) && launchSingleRead9219(mint, nowMs) != null

    /**
     * MicroCapHolders9138's read: the ARMED fire alone. Its own measurement (3,794 coins under $20k: top-10 under 19 % ran
     * 16.1 % against 2.8 %) is a breadth-of-buyers reading the two-minute launch measurement does not contradict, so the
     * young-curve read does not answer it.
     */
    private val armedOnly9352 = ThreadLocal<Boolean>()
    fun armedLaunchSingleRead9352(mint: String, nowMs: Long): Double? {
        armedOnly9352.set(true)
        return try { launchSingleRead9219(mint, nowMs) } finally { armedOnly9352.remove() }
    }

    /** A young curve coin's largest unnamed wallet from a fresh complete on-chain holder read; null = no such read. */
    internal fun youngCurveChainSingle9352(mint: String, nowMs: Long): Double? {
        val chain = try { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(mint, SAFETY_FRESH_MS, nowMs)?.top1UnnamedPct } catch (_: Throwable) { null }
        val read = chain?.takeIf { it.isFinite() && it >= 0.0 }
        if (!probing8705()) try { PipelineHealthCollector.labelInc(if (read == null) "YOUNG_CURVE_NO_WALLET_READ_GENERIC_RULE_9352" else "YOUNG_CURVE_CHAIN_WALLET_READ_9352") } catch (_: Throwable) {}
        return read
    }

    /** V5.0.9349 — a live runner pick's largest unnamed wallet from a fresh complete on-chain holder read; null = no such read (or not a pick). */
    internal fun pickChainSingle9349(mint: String, nowMs: Long): Double? {
        if (!(try { com.lifecyclebot.engine.truth.RunnerHunter9230.earnedFire9727(mint, nowMs) } catch (_: Throwable) { false })) return null
        val chain = try { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(mint, SAFETY_FRESH_MS, nowMs)?.top1UnnamedPct } catch (_: Throwable) { null }
        val read = chain?.takeIf { it.isFinite() && it >= 0.0 }
        if (!probing8705()) pickHolder9347.computeIfAbsent(if (read == null) "NO_WALLET_READ_GENERIC_RULE_9349" else if (read >= LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219) "CHAIN_READ_ONE_WALLET_10PCT_9349" else "CHAIN_READ_PASSED_9349") { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        return read
    }

    // V5.0.9347 — measurement: which holder arm refused a live runner-hunter pick (9 Dec: pickStops9341 TOP_HOLDER_CONCENTRATION=31
    //    named the reason, not the arm; the 10 % launch read is the pick's own graded rule, the other two are the generic rule
    //    a pick meets only when the tape did not follow its launch).
    private val pickHolder9347 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun notePickHolder9347(mint: String, nowMs: Long, arm: String) {
        if (probing8705()) return
        if (try { com.lifecyclebot.engine.truth.RunnerHunter9230.liveFire9230(mint, nowMs) } catch (_: Throwable) { false })
            pickHolder9347.computeIfAbsent(arm) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
    }

    private fun noteLaunchRead9219(block: String?) {
        (if (block == null) launchPassed9219 else launchRefused9219).incrementAndGet()
        try { PipelineHealthCollector.labelInc(if (block == null) "LAUNCH_FIRE_HOLDERS_PASSED_9219" else "LAUNCH_FIRE_ONE_WALLET_REFUSED_9219") } catch (_: Throwable) {}
    }

    /** DiagnosisBrief8438: what the launch read answered this run (admission looks; a coin is looked at more than once). */
    fun launchHoldersLine9219(): String = "launchHolders9219[passed=${launchPassed9219.get()} oneWalletRefused=${launchRefused9219.get()} " +
        "rule=an armed launch fire (launch-age head or proven launch rule) whose launch the tape followed answers the holder rules from its own trades: one unnamed wallet at " +
        "${LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219.toInt()}%+ refuses; no top-10 arm, no holder-data wait; every other coin as before]" +
        " pickHolderArm9347{" + pickHolder9347.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}"

    /**
     * V5.0.9019 §NO_ONE_WALLET_OVER_THE_LIMIT — owner, 25 Nov 22:05: "general rule on pump is no one should own more than
     * 5% - 10%". The holder block read only the top-10 wallets COMBINED (35 %): it never asked whether one wallet held too
     * much. Measured on coins up to an hour old that carry both readings (decision dataset, 2,903 coins, 5-minute net):
     *   one wallet >= 5 %, top-10 under 35 % (bought today)   n183  -6.5 % +/- 2.7, negative on both halves
     *   one wallet >= 5 %, any top-10                         n327  -6.0 % +/- 2.9
     *   no wallet at 5 %, top-10 35-50 % (refused today)      n203  +7.2 %, falls 50 %+ in 4.9 % of cases
     *   no wallet at 5 %, top-10 under 35 % (bought today)    n1162 +2.9 %, falls 50 %+ in 4.8 % of cases
     *   no wallet at 5 %, top-10 50 %+ (refused today)        n1211 -1.5 %, 7 % win, falls 50 %+ in 6.7 % of cases
     * So: a single wallet at [SINGLE_HOLDER_FATAL_PCT_9019] or more is refused whatever the top-10 reads, and when the
     * launch's own trades show no wallet at that limit, ten such wallets can hold up to [TOP10_SPREAD_FATAL_PCT_9019]
     * between them — the combined fatal is that, not 35. With no single-wallet reading the 35 % rule stands unchanged.
     * The single-wallet share is the largest current holding among the wallets that traded the launch (LaunchFacts8840).
     */
    internal const val SINGLE_HOLDER_FATAL_PCT_9019 = 5.0
    internal const val TOP10_SPREAD_FATAL_PCT_9019 = 50.0

    /** The largest single wallet's share of [mint] from the launch's own decoded trades; NaN when the launch was not followed. */
    /** V5.0.9442 — a holder refusal keeps its numbers per coin (HolderRefusal9442); a probe is not a refusal. */
    private fun holderRefused9442(ts: TokenState, arm: String, pct: Double, nowMs: Long) {
        if (probing8705()) return
        try {
            com.lifecyclebot.engine.truth.HolderRefusal9442.noteRefused(ts.mint, arm, pct, ts.lastMcap,
                try { FreshLaunchIntake8303.createBirthMs8303(ts.mint) } catch (_: Throwable) { null }, nowMs)
        } catch (_: Throwable) {}
    }

    internal fun singleHolderPct9019(mint: String): Double = try {
        val f = com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first
        // V5.0.9445 — owner 12 Dec 01:21 "any wallet but the creator": the tape knows the creator, so its own holding is judged
        com.lifecyclebot.engine.truth.BigHolderWatch9445.creatorShare9445(f?.creatorKnown == true, f?.devHeldPct ?: Double.NaN)
            ?: largestUnnamedPct9445(mint, f)
    } catch (_: Throwable) { Double.NaN }

    /**
     * V5.0.9731 (R033) §NOBODY_SEEN_HOLDING_IS_NOT_ZERO_PERCENT — phone, 25 Dec (5.0.9729): GFG1Zo, FQQCdV, 8njoDz and one more runner
     * printed "oneWallet=0.0%" beside ten wallets holding 54 to 67 %. The launch tape nets each wallet's seen buys and sells;
     * joined after the buys, it sees only sales and nets every wallet to zero. That zero passed the 10 % wallet rule of a
     * launch, dropped its holder-data waits, and moved the top-ten line from 35 to 50 %. Some wallet always holds a coin that
     * trades, so a largest holding of zero is no reading. A named trader as the only holder still reads 0 % UNNAMED.
     */
    internal fun tapeSawHolder9731(top1Pct: Double): Boolean = top1Pct.isFinite() && top1Pct > 0.0

    /** The largest unnamed wallet's share of [mint] (tape, else the fresh chain read; the larger of both) — the rule before 9445. */
    internal fun largestUnnamedPct9445(mint: String, f: com.lifecyclebot.engine.truth.LaunchFacts8840.Facts?): Double = try {
        val tape = if (f == null || !tapeSawHolder9731(f.top1Pct)) Double.NaN else singleJudged9020(f.top1Pct, f.top1UnnamedPct)
        val chain = com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(mint, SAFETY_FRESH_MS)?.top1UnnamedPct
        if (chain == null || !chain.isFinite()) tape else if (tape.isFinite()) maxOf(tape, chain) else chain
    } catch (_: Throwable) { Double.NaN }

    /** V5.0.9445 — a coin that passed the holder arms only because its largest wallet is not its creator is noted for its grade. */
    private fun noteOpened9445(mint: String, launchArm: Boolean, nowMs: Long) {
        if (probing8705()) return
        try {
            val f = com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first ?: return
            // V5.0.9446 — the opening is off (it failed its backtest); the coins it would have let through stay counted
            val creator = com.lifecyclebot.engine.truth.BigHolderWatch9445.creatorShare9445(f.creatorKnown, f.devHeldPct, open = true) ?: return
            val largest = largestUnnamedPct9445(mint, f)
            val line = if (launchArm) LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219 else SINGLE_HOLDER_FATAL_PCT_9019
            if (largest.isFinite() && largest >= line && creator < line) {
                com.lifecyclebot.engine.truth.BigHolderWatch9445.noteOpened(mint, largest, creator, nowMs)
                PipelineHealthCollector.labelInc("HOLDER_OPENED_9445_${if (launchArm) "LAUNCH" else "GENERIC"}")
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.9020 §A_NAMED_TRADER_IS_NOT_AN_UNKNOWN_WHALE — owner, 25 Nov 22:05: "if the top holders are all kols or good
     * traders thats ok!", with the list (NamedTraders9020). The limits judge the wallets that are NOT on the list: the
     * single-wallet limit reads the largest unnamed wallet, the top-10 limit is read net of what named wallets hold inside
     * the ten largest. Both thresholds are unchanged, and a tracked wallet selling half or more of a coin the bot holds is
     * an exit signal (BotService.smartMoneySellExit7745). Not measured yet: `top1UnnamedPct` / `namedTop10Pct` in the dataset.
     */
    internal fun singleJudged9020(top1Pct: Double, top1UnnamedPct: Double): Double =
        if (top1UnnamedPct.isFinite() && top1UnnamedPct >= 0.0) top1UnnamedPct else top1Pct

    /** Pure: the top-10 share net of the named wallets' holdings inside it ([namedTop10Pct] NaN = not read). */
    internal fun top10Judged9020(top10Pct: Double, namedTop10Pct: Double): Double =
        if (namedTop10Pct.isFinite() && namedTop10Pct > 0.0 && top10Pct.isFinite()) (top10Pct - namedTop10Pct).coerceAtLeast(0.0) else top10Pct

    internal fun top10JudgedFor9020(top10Pct: Double, mint: String): Double = try {
        top10Judged9020(top10Pct, com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first?.namedTop10Pct ?: Double.NaN)
    } catch (_: Throwable) { top10Pct }

    /** Admission and the final buy door read the same available single-wallet proof, including the chain fallback. */
    internal fun holderBlockFor9020(top10Pct: Double, mint: String): String? {
        val f = (try { com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first } catch (_: Throwable) { null })
        val single = singleHolderPct9019(mint)
        val top10 = top10Judged9020(top10Pct, f?.namedTop10Pct ?: Double.NaN)
        // 9286 added top1 to the chain result, but this earlier gate discarded it whenever
        // LaunchFacts was absent. Such a coin faced the unknown-single 35% total here and
        // the known-single 50% total at the final door, despite the same complete chain read.
        val judged = holderBlock9019(top10, single)?.takeIf { holderBinds9270(top10, single, mint) }
        if (judged == null && f != null && holderBlock9019(top10Pct, f.top1Pct) != null)
            try { com.lifecyclebot.engine.truth.NamedTraders9020.noteExemption9020() } catch (_: Throwable) {}
        return judged
    }

    /** V5.0.9177 — the single-wallet arm of [holderBlock9019] alone for [mint] (a carried READY-pocket coin answers the top-10 arm). */
    internal fun singleWalletBlock9177(mint: String): String? = holderBlock9019(0.0, singleHolderPct9019(mint))

    /**
     * V5.0.9177 — the wallet-risk text that restates the top-10 share. When a fresh numeric top-10 reading was judged and the coin
     * carries the measured READY pocket (ReadyPocket9161.answersTop10_9177), the text is the same fact and does not refuse twice.
     */
    private val TOP10_TEXT_9177 = setOf("HIGH OWNERSHIP", "HIGH_OWNERSHIP", "TOP 10", "TOP10", "TOP_10", "TOP 10 HOLDERS", "TOP10 HOLDERS",
        "TOP10HOLDER", "TOP 10 USERS HOLD")

    /** Pure: the first fatal needle in [text], skipping the top-10 restatements when [top10Answered]. */
    internal fun fatalNeedle9177(text: String, needles: List<String>, top10Answered: Boolean): String? =
        needles.firstOrNull { text.contains(it) && !(top10Answered && it in TOP10_TEXT_9177) }

    /**
     * V5.0.9270 — a refusing holder reading binds unless the band it falls in (one unnamed wallet 5-10 / 10-20 / 20 %+, top-10
     * 35-50 / 50 %+) has stood aside on its own per-coin record (PerCoinTruth9256.holderBinds9270, n100 a side).
     */
    internal fun holderBinds9270(top10Pct: Double, singlePct: Double, mint: String): Boolean = try {
        val single = singlePct.isFinite() && singlePct >= 0.0
        com.lifecyclebot.engine.truth.PerCoinTruth9256.holderBinds9270(top10Pct, singlePct, SINGLE_HOLDER_FATAL_PCT_9019,
            if (single) TOP10_SPREAD_FATAL_PCT_9019 else TOP_HOLDER_FATAL_PCT, mint)
    } catch (_: Throwable) { true }

    /** Pure: the holder block for a top-10 share [top10Pct] and the largest single wallet's share [singlePct] (NaN = not read). */
    internal fun holderBlock9019(top10Pct: Double, singlePct: Double): String? {
        val single = singlePct.takeIf { it.isFinite() && it >= 0.0 }
        return when {
            single != null && single >= SINGLE_HOLDER_FATAL_PCT_9019 -> "TOP_HOLDER_CONCENTRATION"
            top10Pct >= (if (single != null) TOP10_SPREAD_FATAL_PCT_9019 else TOP_HOLDER_FATAL_PCT) -> "TOP_HOLDER_CONCENTRATION"
            else -> null
        }
    }

    /**
     * V5.0.8705 — the buy door, asked BEFORE a ticket is spent (CandidateAdmission8136). 8703 read three of the door's proof
     * waits from the token's state; the 8704 capture: 35 MOONSHOT tickets, 2 buys, DEFERRED_DATA_SAFETY_PROOF_8270 x10 first
     * failures and 50 later tickets ended by the backoff they set — the door defers on eleven proofs (RugCheck pending, mint
     * authority unread, liquidity / ownership / depth proof, holder data, route liquidity ...), and a copy of three of them
     * is not the door. Admission now runs [requireLiveBuyAllowed] itself as a probe: the same code, the same state, no log,
     * no counter and no priority note. The proof's name when the door would defer on proof; null when it would allow or
     * hard-block (a block is the door's refusal, not a wait).
     */
    fun proofWait8703(ts: TokenState): String? {
        probe8705.set(true)
        val v = try { requireLiveBuyAllowed(ts, "ADMISSION_PROBE_8705") } catch (_: Throwable) { null } finally { probe8705.remove() }
        return proofWaitOf8705(v)
    }

    /** V5.0.8717 — the probed door's whole answer (null when the probe itself failed): admission reads its block as well as its wait. */
    fun probeDoor8717(ts: TokenState): Verdict? {
        probe8705.set(true)
        return try { requireLiveBuyAllowed(ts, "ADMISSION_PROBE_8705") } catch (_: Throwable) { null } finally { probe8705.remove() }
    }

    /** Pure (V5.0.8717): the hard block a probed door [v] would answer (its reason), or null when it allows or only waits on proof. */
    internal fun doorBlockOf8717(v: Verdict?): String? =
        if (v != null && !v.allowed && v.reason != "DEFER_SAFETY_PROOF") v.reason.trim().ifBlank { null } else null

    /** Pure: the proof a probed door [v] waits on, or null. */
    internal fun proofWaitOf8705(v: Verdict?): String? =
        if (v != null && !v.allowed && v.reason == "DEFER_SAFETY_PROOF") v.detail.substringBefore('|').trim().ifBlank { "PROOF_PENDING" } else null

    private val probe8705 = ThreadLocal<Boolean>()
    private fun probing8705(): Boolean = probe8705.get() == true

    /**
     * V5.0.9178 — set only by the LP-state record's own probe (LpStateRecord8725.note8725), which files the RAW LP answer. 9163
     * passed every probe the raw answer, so the admission's probe of the door (awaitBuyDoorProof8703) refused or held a coin
     * whose LP the record answers before the real door could ever answer it.
     */
    private val rawLp9178 = ThreadLocal<Boolean>()
    internal fun rawLpRead9178(): Boolean = rawLp9178.get() == true

    /** The door probed for the LP-state record: as [probeDoor8717], with the LP answer unanswered. */
    fun probeDoorRaw9178(ts: TokenState): Verdict? {
        rawLp9178.set(true)
        return try { probeDoor8717(ts) } finally { rawLp9178.remove() }
    }

    /** Pure (V5.0.8703): a report past half its freshness is refreshed while the candidate is still being judged. */
    internal fun proofAgeing8703(checkedAtMs: Long, nowMs: Long): Boolean = checkedAtMs > 0L && nowMs - checkedAtMs > SAFETY_FRESH_MS / 2

    private fun allowWithPendingProof(ts: TokenState, pending: List<String>, callSite: String): Verdict {
        val essentialPending = criticalProofPending8373(pending)
        if (essentialPending.isNotEmpty()) {
            notePending9010(essentialPending)   // V5.0.9010 — which proof the door is waiting on, by name
            try { SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
            return deferSafetyProof(ts, "LIVE_CRITICAL_PROOF_PENDING_8373", essentialPending, callSite)
        }
        // V5.0.8373 — exact-mint rug, mint authority, holder distribution and
        // executable liquidity proofs must be observed before LIVE spending.
        // A missing result is retryable DEFER, not a token blacklist and not
        // an approval from an advisor or a positive quote. Only non-essential
        // quality penalties may pass through to bounded sizing below.
        val routeOrLiquidityPending = pending.firstOrNull {
            it.contains("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", true) ||
            it.contains("TOKEN_MAP_PENDING", true)
        }
        if (routeOrLiquidityPending != null) {
            return deferSafetyProof(ts, "LIVE_ROUTE_LIQUIDITY_PROOF_PENDING", listOf(routeOrLiquidityPending), callSite)
        }
        if (pending.isNotEmpty() && !probing8705()) {
            try {
                val detail = pending.joinToString("|").take(180)
                ForensicLogger.lifecycle(
                    "PRETRADE_PENDING_PROOF_PENALTY_ALLOW",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} pending=$detail taxonomy=pending_penalty liveEligible=true"
                )
                ForensicLogger.lifecycle(
                    "BUY_GATE_DECISION",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=PENALTY_ONLY reason=PENDING_PROOF source=PreTradeHardGate liveEligible=true detail=$detail",
                )
                PipelineHealthCollector.labelInc("PRETRADE_PENDING_PROOF_PENALTY_ALLOW")
            } catch (_: Throwable) {}
        }
        return Verdict(true, "ALLOW", "site=$callSite" + if (pending.isNotEmpty()) " pending_penalty=${pending.joinToString("|")}" else "")
    }

    fun requireLiveBuyAllowed(ts: TokenState, callSite: String, selectedPoolAddressOverride8522: String? = null): Verdict {
        val mint = ts.mint
        val safety = ts.safety
        val now = System.currentTimeMillis()
        val pendingProofs = mutableListOf<String>()

        TokenMapAuthority.ensureDiscoveryTokenMap(ts, ts.source)
        if (mint.isBlank() || mint.length < 30) return block(ts, "INVALID_EXACT_MINT", "mint=${mint.take(12)} site=$callSite")
        if (MintIntegrityGate.isSystemOrStablecoinMint(mint) || TokenMapAuthority.isSourceLabel(mint)) return block(ts, "SOURCE_IDENTITY_BAD", "canonical target invalid mint=$mint route=${ts.tokenMap.routeStatus}")
        if (TokenBlacklist.isBlocked(mint)) return block(ts, "EXACT_MINT_BLACKLISTED", TokenBlacklist.getBlockReason(mint))
        if (QuarantineStore.isQuarantined(mint)) return block(ts, "EXACT_MINT_QUARANTINED", mint.take(12))
        // V5.0.8134 — rebuy / repeat-loser / falling-knife / big-loser lockout at the buy door, so no upstream admit
        // (chart BUY, specialist hand-off, runner ticket, top-up) re-buys a coin that just lost or is dumping.
        // V5.0.8771 — code audit (static 2): a lockout check that throws refuses; it allowed the buy.
        (try { RebuyLockout8019.refusal8019(mint, now) } catch (_: Throwable) { "REBUY_LOCKOUT_CHECK_FAILED_8771" })?.let { return block(ts, it, "site=$callSite") }
        // V5.0.9131 — a coin bought above the price its own entry was refused at is recorded (not refused) until its record decides
        try { com.lifecyclebot.engine.truth.RefusalAnchor9131.observe9131(mint, ts.symbol, ts.lastPrice, now, callSite) } catch (_: Throwable) {}

        // 8269: lastSafetyCheck is a scheduler timestamp, not proof that
        // the exact report used at broadcast is current. Never let an
        // unrelated scanner refresh reset a stale safety report's age.
        val safetyAt = safety.checkedAt
        val safetyAge = now - safetyAt
        if (safety.tier == SafetyTier.HARD_BLOCK || safety.isBlocked) {
            val detail = safety.hardBlockReasons.joinToString("|").ifBlank { safety.summary.ifBlank { "safety_hard_block" } }
            return block(ts, "SAFETY_HARD_BLOCK", detail)
        }
        if (safety.confirmedWalletRiskCluster8269) {
            return block(ts, "CONFIRMED_WALLET_RUG_CLUSTER_8269", "RugCheck high-risk ownership/liquidity findings; site=$callSite")
        }
        if (safetyAt <= 0L || safetyAge !in 0L..SAFETY_FRESH_MS) {
            try { SafetyRefreshQueue.request(mint) } catch (_: Throwable) {}
            return deferSafetyProof(ts, "LIVE_SAFETY_REPORT_NOT_FRESH_8269",
                listOf("SAFETY_PROOF_STALE_OR_MISSING:checkedAt=$safetyAt ageMs=$safetyAge"), callSite)
        }
        if (safety.evaluatedForPaper8522 != false) {
            try { SafetyRefreshQueue.request(mint) } catch (_: Throwable) {}
            return deferSafetyProof(ts, "LIVE_SAFETY_POLICY_REFRESH_8522",
                listOf("SAFETY_POLICY_NOT_LIVE:paper=${safety.evaluatedForPaper8522}"), callSite)
        }

        val rcStatus = safety.rugcheckStatus.uppercase()
        if (rcStatus.isBlank() || rcStatus in setOf("UNKNOWN", "TIMEOUT", "PENDING", "PENDING_REVIEW", "ERROR")) {
            pendingProofs.add("RUGCHECK_PENDING_OR_UNKNOWN:$rcStatus")
        }
        // RugModel/RugCheck convention in this codebase: 0 = confirmed rug/fatal,
        // 1 = pending/needs-data. Pending is telemetry/penalty unless another
        // confirmed fatal signal exists; score=0 remains a hard rug proof.
        if (safety.rugcheckScore == 0) return block(ts, "RUGCHECK_CONFIRMED_RUG", "score=0")

        // V5.0.7238 §FREEZE_AUTHORITY_HARD_BLOCK — operator screenshot
        // showed 3 frozen tokens were bought live (PUMPAPI.IO DECODE,
        // SWITCH TO PUMPAPI, SWITCH TO PUMPDEV) because the V5.0.4019
        // patch downgraded UNKNOWN freeze from hard-block to
        // pending-proof-penalty. Freeze status is not risk-weighted:
        // a frozen SPL token is an unsellable dead position by design.
        // FreezeAuthorityHardBlock7238 hard-blocks LIVE buys when the
        // authority is FALSE (proven set) OR NULL (unverified). Paper
        // sampling is unaffected (this gate is LIVE-only).
        run {
            val fdec7238 = com.lifecyclebot.engine.truth
                .FreezeAuthorityHardBlock7238.evaluateLive(ts)
            when (fdec7238.verdict) {
                com.lifecyclebot.engine.truth
                    .FreezeAuthorityHardBlock7238.Verdict.BLOCK_FREEZE_ACTIVE ->
                    return block(ts, "FREEZE_AUTHORITY_ACTIVE_7238",
                        "freeze authority proven active — quarantined")
                com.lifecyclebot.engine.truth
                    .FreezeAuthorityHardBlock7238.Verdict.BLOCK_FREEZE_UNVERIFIED ->
                    return block(ts, "FREEZE_AUTHORITY_UNVERIFIED_7238",
                        "freeze status unverified — refuse to spend live SOL until RPC proof")
                com.lifecyclebot.engine.truth
                    .FreezeAuthorityHardBlock7238.Verdict.ALLOW -> Unit
            }
        }
        // The freeze check reads both authorities. Use that same fresh account
        // result, not the scan-time snapshot captured before the RPC resolved.
        val authorityMint8522 = ts.safety.mintAuthorityDisabled
        when (authorityMint8522) {
            false -> return block(ts, "MINT_AUTHORITY_ACTIVE", "mint authority still active")
            null -> pendingProofs.add("MINT_AUTHORITY_UNKNOWN")
            true -> Unit
        }

        val tokenMapLiquidity = TokenMapAuthority.liquidityVerdict(ts)
        val hasExecutionPool8522 = selectedPoolAddressOverride8522 != null
        when {
            tokenMapLiquidity.sourceIdentityBad -> return block(ts, "SOURCE_IDENTITY_BAD", tokenMapLiquidity.reason)
            !hasExecutionPool8522 && tokenMapLiquidity.hardZero -> return block(ts, "TRUE_ZERO_LIQUIDITY", tokenMapLiquidity.reason)
            !hasExecutionPool8522 && tokenMapLiquidity.pending -> pendingProofs.add("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP:${tokenMapLiquidity.reason}")
            tokenMapLiquidity.executable -> Unit
        }
        if (!hasExecutionPool8522 && !safety.liqConfirmed && !tokenMapLiquidity.executable) pendingProofs.add("LIQUIDITY_PROOF_PENDING")
        // Actual curve-account reserves observed within 30 seconds can prove active
        // program custody; an inferred stream reserve or old venue label cannot.
        // superseded by V5.0.8881 — the curve is a pump.fun curve by its fresh account read (unchanged), else a Meteora DBC /
        // Raydium LaunchLab curve proven from its own account and vault (CurveCustody8881); the address is that curve's own.
        val (curveExitSafe8319, curveAddress8522) = LiquidityOwnership8522.activeCurve8881(mint, ts.tokenMap.migratedOrGraduated, now)
        val selectedPool8522 = selectedPoolAddressOverride8522 ?:
            ts.tokenMap.poolAddress.ifBlank { ts.lastPricePoolAddr.ifBlank { ts.pairAddress } }
        // V5.0.9021 — the LP question is whose custody the liquidity is in: a pump.fun curve stays in the program's between
        // trades (the exit depth below still needs the fresh reading, asked from the chain now rather than waited for).
        val custody9021 = if (curveExitSafe8319) true to curveAddress8522
            else LiquidityOwnership8522.pumpCurveCustody9021(mint, ts.tokenMap.migratedOrGraduated, now)
        if (!curveExitSafe8319 && custody9021.first)
            try { com.lifecyclebot.engine.truth.ChainConfirm8950.confirm8950(ts, listOf("DEPTH"), "DECISION", now) } catch (_: Throwable) {}
        // V5.0.9163 — a paying-cell coin's LP lock block is answered by the LP record while it proves (LpStateRecord8725)
        // V5.0.9178 — only the LP-state record's own probe sees it raw (rawLpRead9178); a coin carrying the measured READY pocket
        // has its LP lock / ownership answered by the pocket's record (ReadyPocket9161.answerLp9178)
        val ownership8522 = com.lifecyclebot.engine.truth.ReadyPocket9161.answerLp9178(com.lifecyclebot.engine.truth.LpStateRecord8725.answer9163(LiquidityOwnership8522.assess(
            safety, selectedPool8522, custody9021.first, TokenSafetyChecker.isWhitelisted(mint), custody9021.second, now,
            expectedMint = mint,
            // V5.0.8895 — the selected pool's lock as read from its own accounts (only an unread LP proof can change)
            chainLock8895 = try { com.lifecyclebot.engine.truth.PoolLock8895.proof8895(mint, selectedPool8522, now) } catch (_: Throwable) { null },
        ), mint, now, probing = rawLpRead9178()), mint, now, rawLpRead9178(), probing8705())
        // V5.0.8881 — a pool the LP rule could not prove may be a Meteora DBC / Raydium LaunchLab curve: read its custody (async)
        if (ownership8522.status != LiquidityOwnership8522.Status.PROVEN && selectedPool8522.isNotBlank())
            try { com.lifecyclebot.engine.truth.CurveCustody8881.request8881(mint, selectedPool8522, now) } catch (_: Throwable) {}
        // V5.0.8895 — and an unread LP proof on a Meteora DAMM v2 / DLMM pool: read its lock (async, the next look decides; the
        // admission probe asks too, as it asks the curve custody above, so the proof is in before a ticket is spent)
        // V5.0.8896 — a lock the chain read proved is re-read while it holds (at most every 30 s), so the 60 s proof does not
        // lapse between looks and defer the coin for one look while it is read again
        if ((ownership8522.status == LiquidityOwnership8522.Status.PENDING ||
                ownership8522.reason == com.lifecyclebot.engine.truth.PoolLock8895.PROVEN_REASON_8895) && selectedPool8522.isNotBlank())
            try { com.lifecyclebot.engine.truth.PoolLock8895.request8895(mint, selectedPool8522, now) } catch (_: Throwable) {}
        when (ownership8522.status) {
            LiquidityOwnership8522.Status.BLOCKED -> return block(ts, ownership8522.reason, ownership8522.detail)
            LiquidityOwnership8522.Status.PENDING -> { pendingProofs.add("${ownership8522.reason}:${ownership8522.detail}")
                // V5.0.9417 — counted in the admission probe too (Base44 P1-13: LP_OWNERSHIP_PROOF_PENDING_8522=283 on 9405 while
                // lpWait9355{coins{-}}): the waits were raised in the probe, which skipped the count; the 15-min per-coin refile stops doubles
                try { com.lifecyclebot.engine.truth.LpStateRecord8725.noteLpWait9355(mint, ts.tokenMap.migratedOrGraduated, ownership8522.detail, now) } catch (_: Throwable) {} }   // V5.0.9355 — counted and followed, not decided
            LiquidityOwnership8522.Status.PROVEN -> Unit
        }
        val exactDepth8522 = if (hasExecutionPool8522)
            LiquidityOwnership8522.observedPoolDepth8522(safety, selectedPool8522, now, expectedMint = mint) else null
        val curveCustody8522 = ownership8522.reason == "ACTIVE_CURVE_LP_NOT_APPLICABLE_8522" ||
            (ownership8522.reason == com.lifecyclebot.engine.truth.PumpFunCoin9032.REASON_9032 &&
                (!hasExecutionPool8522 || selectedPool8522 == curveAddress8522) && !ts.tokenMap.migratedOrGraduated &&
                !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) &&
                LaneAgeLiquidityTruth8140.activeCurveExitSafe8319(mint, now))
        if (hasExecutionPool8522 && exactDepth8522 == null && !curveCustody8522) pendingProofs.add("LIQUIDITY_PROOF_PENDING")
        // A final quote may use a different pool from the last price. Its depth
        // is resolved by exact address, never the old map's low/high reading.
        val liquidityUsd8522 = if (hasExecutionPool8522) exactDepth8522 ?: -1.0 else ts.lastLiquidityUsd
        val depthObserved8522 = if (hasExecutionPool8522) liquidityUsd8522 >= 0.0 else liquidityUsd8522 > 0.0
        if (depthObserved8522 && liquidityUsd8522 < MIN_LIVE_LIQ_HARD_FLOOR_USD && !curveCustody8522) {
            // V5.0.4090 — UN-TRADEABLE THIN-POOL HARD BLOCK. Any sell into a sub-$500
            // pool will catastrophically slip past its stop loss (operator data point:
            // STANDARD entry at $192 liq → STRICT_SL_-10 fired → realized -47% =
            // -0.146 SOL single-trade loss). No lane survives this safely.
            return block(ts, "LIQUIDITY_BELOW_EXIT_SAFE_FLOOR", "liq=\$${liquidityUsd8522.toInt()} pool=$selectedPool8522 min=\$${MIN_LIVE_LIQ_HARD_FLOOR_USD.toInt()}")
        }
        // V5.0.9399 — a suffix-less coin is not called off pump.fun before its origin read answers (PumpFunCoin9032.originOpen9399)
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            (try { com.lifecyclebot.engine.truth.PumpFunCoin9032.originOpen9399(mint, now) } catch (_: Throwable) { false }))
            return deferSafetyProof(ts, "PUMP_ORIGIN_PROOF_PENDING_9399", pendingProofs.distinct() + "PUMP_ORIGIN_PROOF_PENDING_9399", callSite)
        // V5.0.9128 — an off-pump.fun coin is not bought live under the measured liquidity line (offPumpThinLiq9127)
        offPumpThinLiq9127(com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint),
            if (depthObserved8522) liquidityUsd8522 else ts.lastLiquidityUsd)?.let { return block(ts, OFF_PUMP_THIN_LIQ_9127, it) }
        // V5.0.9131 — a young liquid pump.fun coin is bought on its launch read: dump signature refused, unread waits, clean passes
        if (youngPumpZone9131(com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint),
                try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts, now) } catch (_: Throwable) { null },
                if (depthObserved8522) liquidityUsd8522 else ts.lastLiquidityUsd)) {
            val facts9131 = try { com.lifecyclebot.engine.truth.LaunchFacts8840.snapshot8840(mint)?.first } catch (_: Throwable) { null }
            val sig9131 = facts9131?.let { dumpSignature9131(it.sniperPct, it.bundlePct, it.top5Pct) }
            // superseded by V5.0.9170 — recorded, never refused or waited: on the 48 h launch tape (30 Nov 02:53 - 2 Dec 02:53)
            // this signature flagged 70 of the 130 launches that went 11x (54 %) against 58 % of all 5,811 launches with facts —
            // it does not separate a runner from a dump, so it no longer holds a buy (owner 2 Dec 04:16: reading the data wrong
            // means the code built on it is wrong; fix it).
            note9170(if (sig9131 == null) "UNREAD" else if (sig9131.isEmpty()) "CLEAN" else "SIGNATURE")
        }
        if (liquidityUsd8522 > 0.0 && liquidityUsd8522 < MIN_LIVE_LIQ_USD) {
            pendingProofs.add("LOW_LIQUIDITY_SIZE_REDUCED:liq=$liquidityUsd8522 min=$MIN_LIVE_LIQ_USD")
            if (!probing8705()) try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=PENALTY_ONLY reason=LOW_LIQUIDITY_SIZE_REDUCED source=PreTradeHardGate liveEligible=true") } catch (_: Throwable) {}
        }

        val holder8522 = holderProof8960(ts, safety, System.currentTimeMillis())   // V5.0.8960 — the freshest dated reading decides the fatal
        val topHolder = holder8522.adversePct
        // V5.0.7379 — a known top-10 concentration (rugcheck or on-chain) is resolved
        // holder data, whether or not a holder-count candle has arrived.
        if (!ts.holderDataResolved && holder8522.freshPct == null) pendingProofs.add("HOLDER_DATA_PENDING")
        if (holder8522.freshPct == null) pendingProofs.add("HOLDER_DATA_UNKNOWN")
        // V5.0.3986 — operator screenshot breach: single-holder/high-ownership/
        // top10/unverified token risk must never spend real SOL. Unknown holder
        // distribution is a live hydration defer; confirmed concentration is a
        // hard block. Paper learning can still sample outside this live-only gate.
        if (holder8522.freshPct == null) {
            pendingProofs.add("HOLDER_DISTRIBUTION_PENDING")
        }
        // Freeze is already fail-closed above; do not wait for an impossible
        // FREEZE_AUTHORITY_UNKNOWN marker before deferring other missing proofs.
        val single9019 = singleHolderPct9019(ts.mint)   // V5.0.9019 — one wallet over the limit, or ten wallets over theirs
        // V5.0.9219 — an armed launch fire followed on the tape: its holders are known from its own trades (no data wait)
        val launch9219 = launchSingleRead9219(ts.mint, now)
        if (launch9219 != null) pendingProofs.removeAll { it == "HOLDER_DATA_PENDING" || it == "HOLDER_DATA_UNKNOWN" || it == "HOLDER_DISTRIBUTION_PENDING" }
        val top10J9020 = top10JudgedFor9020(topHolder, ts.mint)   // V5.0.9020 — net of the owner's named traders
        // V5.0.9177 — a coin carrying the measured READY pocket answers the top-10 arm (bank: refused pocket coins n54 +61.3 % vs
        // +35.3 % passed); the single-wallet arm still refuses it (singleWalletBlock9177).
        val top10Answered9177 = holderBlock9019(top10J9020, single9019) != null &&
            com.lifecyclebot.engine.truth.ReadyPocket9161.answersTop10_9177(ts.mint, holderBlock9019(0.0, single9019), probing8705())
        if (launch9219 != null) {
            launchHolderBlock9219(launch9219)?.let { return block(ts, it, "launchFire9219 singleUnnamedPct=$launch9219 max=$LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219")
                .also { notePickHolder9347(ts.mint, now, "ONE_WALLET_10PCT_LAUNCH_READ"); holderRefused9442(ts, "LAUNCH_ONE_WALLET_10", launch9219, now) } }
        } else
        if (holderBlock9019(top10J9020, single9019) != null && !top10Answered9177 &&
            holderBinds9270(top10J9020, single9019, ts.mint)) {   // V5.0.9270 — the band that refused follows its own per-coin record
            notePickHolder9347(ts.mint, now, if (holderBlock9019(0.0, single9019) != null) "ONE_WALLET_5PCT_NO_LAUNCH_READ" else "TOP10_NO_LAUNCH_READ")
            holderRefused9442(ts, if (holderBlock9019(0.0, single9019) != null) "ONE_WALLET_5" else "TOP10", single9019, now)
            return block(ts, "TOP_HOLDER_CONCENTRATION", "topHolderPct=$topHolder unnamedTop10=$top10J9020 singleUnnamedPct=$single9019 " +
                "max=$TOP_HOLDER_FATAL_PCT single=$SINGLE_HOLDER_FATAL_PCT_9019 spread=$TOP10_SPREAD_FATAL_PCT_9019")
        }
        if (!probing8705()) try { com.lifecyclebot.engine.truth.HolderRefusal9442.notePassed(ts.mint, launch9219 ?: single9019, now) } catch (_: Throwable) {}   // V5.0.9442
        noteOpened9445(ts.mint, launch9219 != null, now)   // V5.0.9445
        // If BOTH critical holder ownership and the provider report are blind,
        // or the pool is already thin, no new money is spent on unverified
        // distribution. Keep the candidate in refresh rather than blacklist it.
        if (holder8522.freshPct == null && launch9219 == null &&   // V5.0.9219 — a followed launch fire's distribution is its own trades
            (rcStatus in setOf("UNKNOWN", "TIMEOUT", "PENDING", "PENDING_REVIEW", "ERROR", "") ||
                (liquidityUsd8522 in 0.000001..MIN_LIVE_LIQ_USD && !curveCustody8522))) {   // V5.0.8319: a blind rugcheck still defers
            try { SafetyRefreshQueue.request(mint) } catch (_: Throwable) {}
            return deferSafetyProof(ts, "HOLDER_DISTRIBUTION_RISK_UNVERIFIED_8269", pendingProofs.distinct(), callSite)
        }

        val text = buildString {
            append(safety.hardBlockReasons.joinToString("|")); append('|')
            append(safety.softPenalties.joinToString("|") { it.first }); append('|')
            append(safety.summary); append('|'); append(ts.lastError)
        }.uppercase()
        // V5.0.3706 — wallet-style risk text backstop. Phantom/Jupiter can show
        // warnings such as "Single holder ownership", "Unverified token", and
        // "top 10 users hold more than 50%" even when our numeric holder fields
        // are still hydrating. LIVE must treat those as pre-broadcast fatal.
        val fatalNeedles = listOf(
            "HONEYPOT", "CANNOT_SELL", "CONFIRMED_RUG", "KNOWN_RUGGER", "BLACKLIST", "BANNED",
            "SINGLE HOLDER", "SINGLE_HOLDER", "HIGH OWNERSHIP", "HIGH_OWNERSHIP",
            "TOP 10", "TOP10", "TOP_10", "UNVERIFIED TOKEN", "UNVERIFIED_TOKEN",
            "TOP 10 HOLDERS", "TOP10 HOLDERS", "TOP10HOLDER", "TOP 10 USERS HOLD"
        )
        val fatal = fatalNeedle9177(text, fatalNeedles, holder8522.freshPct != null && holderBlock9019(0.0, single9019) == null &&
            com.lifecyclebot.engine.truth.ReadyPocket9161.SAFETY_ANSWERED_9185 &&   // V5.0.9203 — the "top 10" risk text binds again
            com.lifecyclebot.engine.truth.ReadyPocket9161.carries9177(ts.mint))   // V5.0.9177
        if (fatal != null) return block(ts, "FATAL_WALLET_RISK_TEXT", fatal)

        // V5.0.8471 — owner: "trade whatever we can trade safely using the safety tools we have built".
        val executableExit8522 = if (hasExecutionPool8522) curveCustody8522 ||
            (exactDepth8522 != null && exactDepth8522 >= MIN_LIVE_LIQ_HARD_FLOOR_USD)
            else tokenMapLiquidity.executable || curveExitSafe8319
        // V5.0.8733 — owner "3 yes": an UNREAD LP ownership (never unlocked / under-lock, those are BLOCKED above) in a
        // proven paying cell may be bought at explore size; the substitute's other proofs are unchanged.
        val explore8733 = ownership8522.status == LiquidityOwnership8522.Status.PENDING &&
            (try { com.lifecyclebot.engine.truth.ExploreLive8733.eligible8733(ts, now) } catch (_: Throwable) { false })
        val pending8471 = chainProvenRugcheckSubstitute8471(pendingProofs.distinct(), authorityMint8522 == true,
            launch9219 ?: (holder8522.freshPct ?: -1.0), executableExit8522,   // V5.0.9219 — a followed launch fire's holder reading is its largest wallet's share
            // V5.0.8928 — the explore path never stands in for RugCheck: only a PROVEN LP lets the chain substitute it
            ownership8522.status == LiquidityOwnership8522.Status.PROVEN)
        val pending8733 = if (explore8733) com.lifecyclebot.engine.truth.ExploreLive8733.relabel8733(pending8471) else pending8471
        return allowWithPendingProof(ts, pending8733, callSite)
    }

    /**
     * Pure (V5.0.8471). RugCheck answers a fresh mint it has not indexed with 400 "not found" (and a slow report times out):
     * no findings, which this gate filed as a critical pending proof, so no fresh launch could be bought live (8470: 50 buy
     * attempts, 0 buys, all DEFERRED_DATA_SAFETY_PROOF_8270). When RugCheck has no findings, our own on-chain proofs are the
     * rug proof, all of them required: mint authority revoked [mintRevoked], freeze revoked with no hostile Token-2022
     * extension (re-read on chain above, FreezeAuthorityHardBlock7238, or this gate already refused), holder concentration
     * read and under the fatal limit [topHolderPct], and an exit we can sell into [executableExit] (a routable token map or
     * an exit-safe active curve), plus protected LP ownership or verified active curve custody [liquidityOwnershipProven].
     * The RugCheck item then stays a size penalty, not a refusal; any other
     * missing proof still defers, and a RugCheck report with findings is judged by them upstream.
     */
    internal fun chainProvenRugcheckSubstitute8471(pending: List<String>, mintRevoked: Boolean, topHolderPct: Double,
                                                   executableExit: Boolean, liquidityOwnershipProven: Boolean = false): List<String> {
        if (pending.none { it.startsWith(RUGCHECK_PENDING_8471) }) return pending
        val proven = mintRevoked && topHolderPct.isFinite() && topHolderPct >= 0.0 && topHolderPct < TOP_HOLDER_FATAL_PCT &&
            executableExit && liquidityOwnershipProven
        if (!proven) return pending
        if (!probing8705()) try { PipelineHealthCollector.labelInc("RUGCHECK_NO_FINDINGS_CHAIN_PROVEN_8471") } catch (_: Throwable) {}
        return pending.map { if (it.startsWith(RUGCHECK_PENDING_8471)) "RUGCHECK_NO_FINDINGS_CHAIN_PROVEN_8471:" + it.substringAfter(':') else it }
    }

    private const val RUGCHECK_PENDING_8471 = "RUGCHECK_PENDING_OR_UNKNOWN:"
}
