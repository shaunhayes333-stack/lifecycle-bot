package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075

/**
 * V5.0.9074 §THE_TRADE_PATH_FIRST — owner, 29 Nov 15:10: "the reports obviously need cleaning up so they actually become
 * diagnostically additive and help the tools actually fix things".
 *
 * The 15:03 report (5.0.9073) is 3,367 lines in 240 sections. What stopped every live buy that run was in three of them, far
 * apart: the evidence funnel (512 evidence coins, 138 admitted, 1 bought), the door's unread proofs (RugCheck 4,478, LP
 * ownership 4,455) and RugCheck's own line (0 reports, against 2,565 the run before). This section prints those together,
 * before anything else, in five short lines: the live buy path from evidence coin to bought, the commonest stops on it, the
 * proof the buy door is waiting on, what RugCheck answered, and each learned model's state. Its faults join the brief's
 * ranked fixes. It reads existing counters only; it decides nothing.
 */
object TradePath9074 {
    internal val ORDER_9074 = listOf("COINS", "ADMIT", "FDG_ALLOW", "TICKET", "EXEC", "CLOSE")
    // 9507: these counters belong to candidate episodes. A mint can have several
    // lanes/versions, and an FDG result precedes immutable execution sealing.
    private val LABEL_9074 = mapOf("COINS" to "evidence episodes", "ADMIT" to "admitted", "FDG_ALLOW" to "FDG result allowed",
        "TICKET" to "ticket receipt", "EXEC" to "execution receipt", "CLOSE" to "close receipt")

    /** Pure: the path line from the summed funnel [steps]. */
    internal fun pathLine9074(steps: Map<String, Long>): String =
        ORDER_9074.joinToString(" -> ") { "${LABEL_9074[it]} ${steps[it] ?: 0L}" }

    /** Pure: the commonest [n] stops (refusals, data deferrals, final-gate blocks) of [why]. */
    internal fun stopsLine9074(why: List<Pair<String, Long>>, n: Int = 5): String =
        why.filter { (k, _) -> k.startsWith("REFUSE:") || k.startsWith("DEFER_DATA:") || k.startsWith("FDG_BLOCK:") }
            .take(n).joinToString(" · ") { (k, v) -> "$k=$v" }.ifBlank { "-" }

    /** Pure: admitted coins are not becoming buys (20+ admitted, none bought). */
    internal fun admittedNotBought9074(steps: Map<String, Long>): Boolean = (steps["ADMIT"] ?: 0L) >= 20L && (steps["EXEC"] ?: 0L) == 0L

    /** Pure (V5.0.9075): uptime and per-minute rates, e.g. "up 88.1 min · heard 556 (6.3/min)". */
    internal fun rate9075(label: String, n: Long, upMs: Long): String =
        "$label $n (" + (if (upMs >= 60_000L) "%.1f".format(java.util.Locale.US, n * 60_000.0 / upMs) else "-") + "/min)"

    /** Pure (V5.0.9075): the owner's acceptance is missed — 20+ coins timed and the p90 past five seconds (or never). */
    internal fun acceptanceMissed9075(coins: Int, p90Ms: Long): Boolean =
        coins >= 20 && p90Ms > HeardClock9075.TARGET_MS_9075

    internal fun heardAcceptanceFault9075(sample: HeardClock9075.AcceptanceReport9075): String? {
        val p90 = sample.p90Ms
        if (!acceptanceMissed9075(sample.count, p90)) return null
        val duration = if (p90 == HeardClock9075.NEVER_9075) "never (undecided ${HeardClock9075.EXPIRE_MS_9075 / 60_000} min after it was heard)"
            else "%.1f s".format(java.util.Locale.US, p90 / 1000.0)
        return "Owner acceptance missed: heard-to-decision p90 is $duration over ${sample.count} coins, the target is 5 s -> the 0 ACCEPTANCE line names the slow source " +
            "(CREATE = PumpPortal creates, PRINT = the launch tape, WATCHLIST = scanner entries)"
    }

    fun block9074(fixes: MutableList<DiagnosisBrief8438.Fix8438>, nowMs: Long = System.currentTimeMillis()): String {
        val sb = StringBuilder(1024)
        // V5.0.9075 — owner, 29 Nov 17:44: "trade timing to decision has to come down inside 5 seconds. that is the only
        //    acceptance." It is the brief's first line, and the run's length and rates beside it, so every count below
        //    reads against the minutes that made it.
        val clock = HeardClock9075
        val started = try { PipelineHealthCollector.sessionStartedAtMs7250() } catch (_: Throwable) { 0L }
        val upMs = if (started > 0L) (nowMs - started).coerceAtLeast(0L) else 0L
        val heard = try { clock.acceptanceReport9075(nowMs) } catch (_: Throwable) { null }
        // V5.0.9801 (R263) — owner, 28 Dec 2026: "the probation wait doesn't count"; "its only once a buy or sell decision is made.
        //    thats where i want it super fast". The acceptance is the buy or sell decision to its landing (exec5s9115). The heard-to-
        //    decision clock is the time a coin was watched before its decision: printed as that, never a fault.
        sb.append("  0 ACCEPTANCE ").append(try { com.lifecyclebot.engine.truth.ExecTrace9087.line9115() } catch (_: Throwable) { "exec5s9115{read failed}" }).append('\n')
        sb.append("               watched before deciding (not a speed target, R263): ").append(heard?.line ?: "heardToDecision9075{read failed}").append('\n')
        // V5.0.9773 — the same clock, coin by coin: who was slow, and what each coin's hand-offs ended on
        try { clock.perCoin9773(nowMs).forEach { sb.append("               ").append(it).append('\n') } } catch (_: Throwable) { sb.append("               perCoin9773{read failed}\n") }
        sb.append("               up ").append("%.1f".format(java.util.Locale.US, upMs / 60_000.0)).append(" min · ")
            .append(rate9075("heard", clock.heardTotal9075(), upMs)).append(" · ").append(rate9075("decided", clock.decidedTotal9075(), upMs))
            .append(" · research rows/coins ").append(try { com.lifecyclebot.engine.truth.ResearchRows8877.witnessLine9075() } catch (_: Throwable) { "-" })
            .append(" · ").append(try { clock.fillLine9080() } catch (_: Throwable) { "liveFill9080{-}" }).append('\n')   // V5.0.9080
        // V5.0.9115 — owner, 30 Nov 17:33: a buy or sell decision that cleared the checks is confirmed on chain within 5 s (the acceptance line above, R263)
        sb.append("               ").append(try { WalletSpend9514.line9514() } catch (_: Throwable) { "walletSpend9514{read failed}" })
            .append(" · ").append(try { com.lifecyclebot.engine.truth.ProbationPrice9514.line9514() } catch (_: Throwable) { "probationPrintPrice9514{read failed}" }).append('\n')   // V5.0.9514
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.GreenExitReturn9738.line9738() } catch (_: Throwable) { "greenExitReturn9738{read failed}" }).append("\n")
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.LearntBars9515.line9515() } catch (_: Throwable) { "learntBars9515{read failed}" }).append('\n')   // V5.0.9515
        sb.append("               ").append(try { com.lifecyclebot.network.MayhemMark9726.line() + " · " + com.lifecyclebot.network.LaunchTraded9726.line() + " · " + com.lifecyclebot.network.PumpFunWS.completedLine9726() + " · " + CompilerPriority9726.line9726() } catch (_: Throwable) { "mayhemBan9726{read failed}" }).append('\n')   // V5.0.9726
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.BalanceStake9725.line9725() } catch (_: Throwable) { "balanceStake9725{read failed}" }).append('\n')
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.SmallStake9517.line9517() } catch (_: Throwable) { "smallStake9517{read failed}" }).append('\n')   // V5.0.9517
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.ScoreLedger9121.statusLine9121() } catch (_: Throwable) { "scorers9121{read failed}" }).append('\n')   // V5.0.9121
        sb.append("               ").append(try { com.lifecyclebot.engine.cortex.CortexCombiner9122.statusLine9122() } catch (_: Throwable) { "cortex9122{read failed}" }).append('\n')   // V5.0.9122
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.PocketFunnel9125.statusLine9125() } catch (_: Throwable) { "pocket9125{read failed}" }).append('\n')   // V5.0.9125
        sb.append("               ").append(try { com.lifecyclebot.engine.truth.GrowthLadderLive9578.line9578() } catch (_: Throwable) { "ladder9578{read failed}" }).append('\n')   // V5.0.9578
        for (side9115 in listOf("BUY", "SELL")) if (try { com.lifecyclebot.engine.truth.ExecTrace9087.budgetMissed9115(side9115) } catch (_: Throwable) { false })
            fixes += DiagnosisBrief8438.Fix8438(9_790.0, "FAULT", "Owner acceptance missed: live $side9115 decision -> confirmed on chain p90 is past 5 s -> " +
                "the exec5s9115 line names the slow segment and each 'last live legs' row's path{} names the slow step")
        // V5.0.9801 (R263) — the watch before a decision is no fault: heardAcceptanceFault9075 is no longer filed
        val (steps, why) = try { DecisionEpisode8535.totals9074() } catch (_: Throwable) { emptyMap<String, Long>() to emptyList() }
        sb.append("  0 TRADE PATH ").append(pathLine9074(steps)).append("  (candidate episodes carrying market-cell evidence, once per recorded step; not unique mints, sealed orders or canonical fills)\n")
        sb.append("               stops: ").append(stopsLine9074(why)).append('\n')
        // Latest retained admitted episode per mint without an EXEC/CLOSE receipt.
        val stops9081 = try { DecisionEpisode8535.stops9081(nowMs) } catch (_: Throwable) { emptyMap() }
        sb.append("               latest admitted episode without execution receipt (mints): ").append(stops9081.entries.sortedByDescending { it.value }
            .joinToString(" · ") { "${it.key}=${it.value}" }.ifBlank { "-" }).append('\n')
        val proofs = try { PreTradeHardGate.pendingProofLine9010() } catch (_: Throwable) { "-" }
        sb.append("               buy door waits on: ").append(proofs).append('\n')
        val rc = try { RugcheckScore8399.outcomes9074() } catch (_: Throwable) { emptyMap() }
        sb.append("               rugcheck: ").append(try { RugcheckScore8399.callsLine9074(nowMs) } catch (_: Throwable) { "-" }).append('\n')
        val models = listOf(
            { com.lifecyclebot.engine.truth.LaunchAge9073.brief9074() },
            { com.lifecyclebot.engine.truth.CatchHead9069.brief9074() },
            { com.lifecyclebot.engine.truth.RunnerModel8861.brief9074() },
        ).joinToString(" · ") { f -> try { f() } catch (_: Throwable) { "-" } }
        sb.append("               models: ").append(models).append('\n')
        // V5.0.9245 — the newest lines, where the report is read first: the 4 Dec 09:06 report reached the owner cut at 100 kB,
        //    before the runner hunter / strong trail / pass stages / one-call build lines further down it.
        newest9245().forEach { sb.append("               ").append(it).append('\n') }
        // V5.0.9087 — the last live legs, each with its own clock (decision -> call -> send -> confirmed) and price age
        val legs9087 = try { com.lifecyclebot.engine.truth.ExecTrace9087.recentLines9087() } catch (_: Throwable) { emptyList() }
        if (legs9087.isNotEmpty()) sb.append("               last live legs:\n").append(legs9087.joinToString("") { "                 $it\n" })
        // V5.0.10001 — every live sale of the last 6 h with its own clock (the leg list above keeps the newest 16 only)
        val sales10001 = try { com.lifecyclebot.engine.truth.ExecTrace9087.saleClocks10001(nowMs) } catch (_: Throwable) { emptyList() }
        if (sales10001.isNotEmpty()) sb.append("               every live sale, 6 h:\n").append(sales10001.joinToString("") { "                 $it\n" })
        // V5.0.9598 — the data cap is named first when it is what stopped the reads (17 Dec: the queue blamed RugCheck).
        try { com.lifecyclebot.network.DataBudget9369.capFix9598(nowMs)?.let { fixes += DiagnosisBrief8438.Fix8438(9_900.0, "FAULT", it) } } catch (_: Throwable) {}
        if (RugcheckScore8399.silent9074(rc)) fixes += DiagnosisBrief8438.Fix8438(9_500.0, "FAULT",
            "RugCheck is not answering full report requests successfully (${rc.entries.sortedByDescending { it.value }.joinToString(",") { "${it.key}=${it.value}" }}). " +
                "Check summary9111 and safetyOpinion9112 separately. Verify RUGCHECK_PENDING_OR_UNKNOWN on each mint and decision before attributing a blocked buy.")
        try { com.lifecyclebot.engine.truth.FilterLedger9078.fixes9078(fixes) } catch (_: Throwable) {}   // V5.0.9078
        try { com.lifecyclebot.engine.truth.LaneGrade9077.fixes9080(fixes) } catch (_: Throwable) {}   // V5.0.9080
        if (admittedNotBought9074(steps)) fixes += DiagnosisBrief8438.Fix8438(8_000.0, "FAULT",
            "${steps["ADMIT"]} evidence episodes admitted, no execution receipt in this cohort: the commonest recorded gate stops are ${stopsLine9074(why.filter { it.first.startsWith("FDG_BLOCK:") }, 3)}; reconcile exact mint/lane/version with sealed tickets and canonical fills")
        return sb.toString()
    }

    /** V5.0.9303: fixed-size forming proof first; other 9230+ lines retain [NEWEST_CLIP_9245]. */
    internal fun newest9245(): List<String> = newestLazy9276().map { it() }   // superseded by V5.0.9276 — one list, read lazily by the short report

    /** V5.0.9276 — the same status lines, each computed only when read (the short report stops at its time budget). */
    internal fun newestLazy9276(): List<() -> String> = listOf<() -> String>(
        // Three scalar lane records only. Keep coverage and durability outside the generic 900-character clip.
        { try { com.lifecyclebot.engine.truth.PerCoinTruth9256.formingStatusLine9302() } catch (_: Throwable) { "formingRunProof9302[UNAVAILABLE]" } },
    ) + listOf(
        { com.lifecyclebot.engine.truth.RunnerHunter9230.statusLine9230() },
        { com.lifecyclebot.engine.truth.FreshLaunchSelector7737.chaseLine9245() },
        { com.lifecyclebot.engine.truth.BuyPath9623.line9623() },   // V5.0.9623 (R187) — what the send no longer re-decides, per coin
        { RunnerGrabLane8343.floorsLine9249() },
        { com.lifecyclebot.engine.truth.VenueTruth9250.statusLine9250() },
        { com.lifecyclebot.engine.truth.EntryZone9627.line9628() },   // V5.0.9628 — the coin-level zone door and its \$10k wake
        { com.lifecyclebot.engine.truth.StrongTrail9231.statusLine9231() },
        { CycleClock9238.statusLine9238() },
        { AllocMeter9261.statusLine9261() },   // V5.0.9261 — who allocates the gigabytes
        { com.lifecyclebot.engine.truth.HunterShadow9375.statusLine9375() },   // V5.0.9375 — the hunter's shadow book
        { com.lifecyclebot.engine.truth.CopyLaunch9844.statusLine9844() },   // V5.0.9844 (R306, R307) — copy farms and copy wars at entry
        { com.lifecyclebot.engine.truth.TickerOrigin9570.statusLine9570() },   // V5.0.9570 — new tickers vs copies (the hunter's rows)
        { CoinExit9452.statusLine9452() },   // V5.0.9452 — the one per-coin exit on every live meme position
        { com.lifecyclebot.engine.truth.SetupStake9636.line9636() },   // V5.0.9636 R190 — the setup's own live record sizes its stake
        { com.lifecyclebot.engine.truth.ExitPromotion9636.line9636() },   // V5.0.9636 R191 — the exit that proved itself walk-forward
        { com.lifecyclebot.network.DataBudget9369.statusLine9369() },   // V5.0.9369 — 2 GB a day
        { com.lifecyclebot.network.NetBytes9368.statusLine9368() },   // V5.0.9368 — the app's data use: the phone's total and each owner
        { com.lifecyclebot.network.NetBytes9368.wireLine9394() },   // V5.0.9394 — every socket's bytes by host, on its own line
        { com.lifecyclebot.engine.truth.ExitRead9398.statusLine9398() },   // V5.0.9398 — the lock's two readings
        { com.lifecyclebot.engine.truth.PumpFunCoin9032.originLine9399() },   // V5.0.9399 — suffix-less coins asked where they were made
        { com.lifecyclebot.network.PairedBuy9124.statusLine9400() },   // V5.0.9400 — paired sells landed, coins held on the proof
        { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.statusLine9401() },   // V5.0.9401 — the holder read: newest first, its waits
        { com.lifecyclebot.engine.truth.IntakePark9405.line9405() },   // V5.0.9405 — which intake park held which promotion
        { com.lifecyclebot.engine.truth.VerdictLedger9455.line9455() },
        { com.lifecyclebot.engine.truth.OpportunityFirst9457.line9457() },
        { ModeLearning.status9465() },   // V5.0.9465 — entry-recipe coverage, separate LIVE/PAPER; existing lazy report only.
        { com.lifecyclebot.engine.truth.NetEdge8030.curveOwnCostLine9459() },   // V5.0.9459 — curve coins charged their own trip   // V5.0.9457 — the locked data-interpretation standard   // V5.0.9455 — one verdict per metric: later checks held vs still bound
        { com.lifecyclebot.engine.truth.FlatSeat9764.line() },   // V5.0.9764 — seats flat coins gave up
        { com.lifecyclebot.engine.truth.ChartTurn9727.line() },   // V5.0.9727 — coins judged again when their chart turned
        { com.lifecyclebot.engine.truth.ProofLanded9409.line9409() },   // V5.0.9409 — landed proofs that re-ran a deferred coin
        { com.lifecyclebot.engine.truth.FullHolderRead9410.line9410() },   // V5.0.9410 — the buy door's whole-holder-list reads
        { com.lifecyclebot.engine.truth.InputLanded9411.line9411() },   // V5.0.9411 — landed lane inputs that re-ran a deferred coin
        { com.lifecyclebot.engine.cortex.CortexCoinStack9287.signalsLine9413() },   // V5.0.9413 — SIGNALS rows written vs unchanged
        { PassInputs9414.line9414() },   // V5.0.9414 — passes that read exactly what the coin's previous pass read
        { com.lifecyclebot.engine.truth.EntryHydrationWake9641.line9641() },   // V5.0.9641 — provider prices returned to their exact pre-lane mint
        { com.lifecyclebot.engine.truth.BuildClock9418.line9418() },   // V5.0.9418 — where a pump buy's build spends its seconds
        { com.lifecyclebot.network.PumpRoute9118.line9574() },   // V5.0.9574 — migrated-coin routes read in one chain read
        { com.lifecyclebot.network.PumpRoute9118.line9730() },   // V5.0.9730 — sales built from the route on file
        { com.lifecyclebot.engine.truth.WorkerBudget9574.line9574() },   // V5.0.9574 — sent buys the worker budget waited for
        { CostMeter8151.simTimedOutLine9421() },   // V5.0.9421 — sell simulations that did not answer in time
        { LaneAgeLiquidityTruth8140.curveFloorLine9396() },   // V5.0.9396 — final-gate floors that stood aside for a live curve
        { ToolkitSignalSheet.lockFreeLine9366() },   // V5.0.9366 — fresh sheets read without the mint monitor, and the monitor's waits
        { com.lifecyclebot.network.JupiterApi.statusLine9239() },
        { BuySim9235.statusLine9235() },
        { com.lifecyclebot.network.JitoTipFetcher.statusLine9231() },
        // V5.0.9246 — the bot's eyes on pump.fun and what stalls them: the program tape (source / transport / why), its reader
        //    and lag, the Enhanced socket's falls, the GC share
        { com.lifecyclebot.network.HeliusCurveTape8354.statusLine8354() },
        { com.lifecyclebot.network.HeliusCurveTape8354.readerLine9208() + " " + com.lifecyclebot.engine.truth.LaunchSniper8748.lagHistLine9208() },
        { com.lifecyclebot.network.HeliusCurveTape8354.handoffLine9247() },   // V5.0.9247 — network lag apart from tape lag
        { com.lifecyclebot.network.PumpDataCost9513.line9513() },   // V5.0.9513 — pump.fun data per launch: free care, lighter mention trial, birth short page
        { com.lifecyclebot.network.HeliusEnhancedWS.socketLine9246() },
        { HeapLog8618.gcLine9246() },
        { com.lifecyclebot.engine.truth.EdgeTruth9248.statusLine9248() },   // V5.0.9248 — the edge model graded on real paths
        { com.lifecyclebot.engine.truth.PerCoinTruth9256.statusLine9256() },   // V5.0.9256 — every record door graded on the coins it refused
        { com.lifecyclebot.network.HeliusCurveTape8354.hydrateLine9257() },   // V5.0.9257 — each coin's whole history in the lanes' tape
        { com.lifecyclebot.engine.truth.LandedBuy9742.statusLine9742() },   // V5.0.9742 — confirmed buy -> receipt -> booked
        { com.lifecyclebot.network.TradeRead9258.statusLine9258() },   // V5.0.9258 — the live trade's account read, hedged and timed
        { com.lifecyclebot.engine.truth.OnChainDepth8038.openCurveLine9260() },
        { com.lifecyclebot.engine.StallSentinel9268.statusLine9268() },
        { com.lifecyclebot.engine.LiveFirst9269.statusLine9269() },
        { com.lifecyclebot.engine.truth.LaunchEdge9275.statusLine9275() },   // V5.0.9275 — the launch edge: who launched it, and holding the tail
        { com.lifecyclebot.engine.truth.LaunchEdge9275.passFunnel9436() },   // V5.0.9436 — what each passing launch met next
        { com.lifecyclebot.engine.EstablishedIntake9273.statusLine9273() },   // V5.0.9273 — the specialists' own coins   // V5.0.9269 — non-trading work yields to the heap   // V5.0.9268 — a stalled bot restarts itself
        { com.lifecyclebot.engine.truth.TruePathLabel9264.statusLine9264() },   // V5.0.9264 — each decision's real path beside its label   // V5.0.9260 — open curves trading now answer the amount
        { com.lifecyclebot.network.PumpLocalProof9117.statusLine9206() },   // V5.0.9248 — the local route's proof (sells simulate until proven)
    ).map { f -> { clip9245(try { f() } catch (_: Throwable) { "-" }) } } +
        // V5.0.9449 — the metered jobs in full (the clip above cut the 14:57 report's list mid-way)
        listOf<() -> String>({ try { LiveHeadroom9464.line9464() } catch (_: Throwable) { "liveHeadroom9464[-]" } },   // V5.0.9464
            { try { AllocOwner9462.line9462() } catch (_: Throwable) { "allocOwner9462[-]" } },   // V5.0.9462
            // V5.0.9520 — each coin a pooled forecast said no to, on its own row, and whether that no bound
            { try { com.lifecyclebot.engine.truth.PerCoinBind9520.line9520() } catch (_: Throwable) { "perCoinBind9520[-]" } },
            // V5.0.9526 — each coin the lane-mandate-minus-run cut refused, on its own row, and whether the cut bound
            { try { com.lifecyclebot.engine.truth.SpentMove9526.line9526() } catch (_: Throwable) { "spentMove9526[-]" } },
            // V5.0.9527 — retain the complete allocation footer after additive diagnostic sections (9449 contract).
            { try { AllocMeter9261.jobsLine9449() } catch (_: Throwable) { "allocJobs9449[-]" } })

    internal const val NEWEST_CLIP_9245 = 900
    internal fun clip9245(line: String): String = if (line.length <= NEWEST_CLIP_9245) line else line.take(NEWEST_CLIP_9245 - 1) + "…"
}
