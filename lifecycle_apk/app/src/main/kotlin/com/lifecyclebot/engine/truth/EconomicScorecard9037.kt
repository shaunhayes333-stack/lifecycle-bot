package com.lifecyclebot.engine.truth

/**
 * V5.0.9037 §THE_MONEY_FIRST — the owner's specification of 27 Nov, section 13: the report's first lines are the money the
 * wallet kept, not how many coins were evaluated. Every figure here is read from what the bot already records; nothing is
 * simulated and nothing decides a trade.
 *
 *   equity   the day's opening and current marked live equity (LiveRiskPolicy7807's UTC-day record, the one the sizing and
 *            the capital creed already read), the external flows since the day began (CapitalDrawdown7948), and the growth
 *            the trading made: (now - open - flows) / open.
 *   closes   live positions closed (CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live"): one row per position,
 *            retaining unknown realised SOL and return), today / 7 days / all kept: count, chain-finalised count, net SOL, profit factor,
 *            expectancy per trade, the realised return distribution in the owner's bands, and for closes whose run reached
 *            +20 % the median share of that run the close banked.
 *   missed   the runners of the window and the first stage that lost each (RunnerFunnel8297, as RunnerCapture8017 prints it).
 */
object EconomicScorecard9037 {
    /** Realised percent bands, lower inclusive / upper exclusive; unavailable returns are not losses. */
    val BANDS_9037 = listOf("loss", "0-25", "25-50", "50-100", "100-200", "200-500", "500-1000", "1000+", "unknown")
    internal const val FINAL_PROOF_9037 = "LIVE_FINALIZED"
    private const val DAY_MS_9037 = 24L * 60L * 60_000L

    class Card9037(
        val n: Int, val finalized: Int, val netSol: Double, val winSol: Double, val lossSol: Double,
        val meanPct: Double, val bands: IntArray, val runs20: Int, val medianShareOfRun: Double,
        val finalizedNetSol9040: Double = Double.NaN,   // V5.0.9040 — the chain-finalised closes' own net
        val observedReturnN9325: Int = n,
        val unknownSolN9325: Int = 0,
        val payoff9483: Payoff9483 = Payoff9483(),
        val eligible9490: Payoff9483 = Payoff9483(),
        val manual9490: Int = 0,
        val excluded9490: Int = 0,
    ) {
        /** Gross won over gross lost; +infinity with wins and no loss, NaN with neither. */
        val profitFactor: Double get() = if (lossSol > 0.0) winSol / lossSol else if (winSol > 0.0) Double.POSITIVE_INFINITY else Double.NaN
        val expectancySol: Double get() = if (n > 0) netSol / n else Double.NaN
    }

    /** Pure: the band of a realised return in percent. */
    fun band9037(pct: Double): Int = when {
        !pct.isFinite() -> 8
        pct < 0.0 -> 0
        pct < 25.0 -> 1
        pct < 50.0 -> 2
        pct < 100.0 -> 3
        pct < 200.0 -> 4
        pct < 500.0 -> 5
        pct < 1000.0 -> 6
        else -> 7
    }

    /** Pure: one card over closes given as (realised SOL, realised %, best excursion % or NaN, proof state). */
    fun card9037(rows: List<Row9037>): Card9037 {
        val bands = IntArray(BANDS_9037.size)
        var net = 0.0; var win = 0.0; var loss = 0.0; var pctSum = 0.0; var fin = 0; var finNet = 0.0
        var observedPct = 0; var unknownSol = 0; var unknownFinalSol = false
        val payoff = Payoff9483()
        val eligible = Payoff9483()
        var manual = 0
        var excluded = 0
        val shares = ArrayList<Double>()
        for (r in rows) {
            if (r.sol.isFinite()) {
                net += r.sol
                if (r.sol > 0.0) win += r.sol else loss -= r.sol
            } else unknownSol++
            if (r.pct.isFinite()) { pctSum += r.pct; observedPct++ }
            bands[band9037(r.pct)]++
            if (r.proof == FINAL_PROOF_9037) {
                fin++
                payoff.add(r)
                when {
                    ExitEvidence9483.manual(r.reason) -> manual++
                    r.trainable && ExitEvidence9483.eligibleOutcome(r.reason, r.sol, r.pct) -> eligible.add(r)
                    else -> excluded++
                }
                if (r.sol.isFinite()) finNet += r.sol else unknownFinalSol = true
            }
            if (r.pct.isFinite() && r.mfePct.isFinite() && r.mfePct >= 20.0) shares.add((r.pct / r.mfePct).coerceIn(-5.0, 1.0))
        }
        shares.sort()
        val median = if (shares.isEmpty()) Double.NaN else if (shares.size % 2 == 1) shares[shares.size / 2] else (shares[shares.size / 2 - 1] + shares[shares.size / 2]) / 2.0
        return Card9037(rows.size, fin, if (unknownSol == 0) net else Double.NaN,
            if (unknownSol == 0) win else Double.NaN, if (unknownSol == 0) loss else Double.NaN,
            if (observedPct == 0) Double.NaN else pctSum / observedPct, bands, shares.size, median,
            if (unknownFinalSol) Double.NaN else finNet, observedPct, unknownSol, payoff, eligible, manual, excluded)
    }

    data class Row9037(val atMs: Long, val sol: Double, val pct: Double, val mfePct: Double, val proof: String,
                       val reason: String = "", val trainable: Boolean = false,
                       val mint: String = "", val lane: String = "", val positionId: String = "", val tradeId: String = "",
                       val mode: String = "unknown", val setup: String = "", val entrySource: String = "")

    /** Pure: the growth the trading made over the day, in percent of the opening equity; NaN without an opening. */
    fun tradingGrowthPct9037(openSol: Double, nowSol: Double, externalFlowsSol: Double): Double =
        if (!openSol.isFinite() || openSol <= 0.0 || !nowSol.isFinite() || !externalFlowsSol.isFinite()) Double.NaN
        else (nowSol - openSol - externalFlowsSol) / openSol * 100.0

    /** Pure: the UTC day's start for [nowMs]. */
    fun utcDayStartMs9037(nowMs: Long): Long = nowMs - Math.floorMod(nowMs, DAY_MS_9037)

    private fun f4(v: Double) = if (v.isFinite()) "%.4f".format(v) else "-"
    private fun signed4(v: Double) = if (v.isFinite()) "%+.4f".format(v) else "UNAVAILABLE"
    private fun pf(v: Double) = when { v.isNaN() -> "-"; v.isInfinite() -> "inf"; else -> "%.2f".format(v) }

    /** Pure: one card as a report line. */
    fun cardLine9037(label: String, c: Card9037): String {
        if (c.n == 0) return "$label closes=0"
        val dist = BANDS_9037.indices.joinToString(" ") { "${BANDS_9037[it]}:${c.bands[it]}" }
        return "$label closes=${c.n} (chain-finalised ${c.finalized}, net ${signed4(c.finalizedNetSol9040)}) net=${signed4(c.netSol)} SOL pf=${pf(c.profitFactor)} " +
            "expectancy=${signed4(c.expectancySol)} SOL / ${if (c.meanPct.isFinite()) "%+.1f".format(c.meanPct) else "UNAVAILABLE"}% " +
            "per observed return (n=${c.observedReturnN9325}, unknownSol=${c.unknownSolN9325}) | realised % {$dist} | ${c.payoff9483.line()}" +
            " | finalizedByExit9490{manual=${c.manual9490} excludedOrUnknown=${c.excluded9490} " +
            "eligibleNonManual=${c.eligible9490.line()}}" +
            (if (c.runs20 > 0) " | runs that reached +20%: ${c.runs20}, median share banked ${"%.0f".format(c.medianShareOfRun * 100.0)}%" else "")
    }

    private fun rows9037(sinceMs: Long): List<Row9037>? = try {
        CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live", sinceMs).map { Row9037(it.atMs, it.realizedPnlSol, it.realizedReturnPct,
            it.mfePct, it.proofState, it.exitReason, it.learningEligible, it.mint, it.lane, it.positionId, it.tradeId,
            it.mode, it.entrySetup, it.entrySource) }
    } catch (_: Throwable) { null }

    // ── V5.0.9040 §THE_GROWTH_IS_RECONCILED — the first 9039 report printed tradingGrowth=+92.31 % (open 0.1951, now 0.3752,
    //    no external flows) on a day whose live closes realised -0.0260 SOL. The line divided the change in marked equity by
    //    the opening and called it trading; nothing checked that the change was made of trades. The opening is now recorded
    //    with its parts (the open positions' unrealised value at that moment, and the time), and the change since is split:
    //    realised by closes since the opening, the change in open positions' unrealised value, external flows, and the rest,
    //    printed as UNRECONCILED (an opening read while a buy or a sale was in flight, a recovered holding, an unconfirmed
    //    event). Growth is called trading growth only when the rest is within [RECONCILE_TOL_SOL_9040] or 2 % of the opening.
    //    Nothing sizes from this line. ──
    internal const val RECONCILE_TOL_SOL_9040 = 0.005
    private const val OPEN_KEY_9040 = "money_day_open_9040"
    data class Open9040(val day: String, val equitySol: Double, val unrealisedSol: Double, val atMs: Long)
    @Volatile private var open9040: Open9040? = null

    /** Pure: "day,equity,unrealised,atMs" -> the record; null when malformed. */
    fun decodeOpen9040(raw: String?): Open9040? {
        val f = raw?.split(',') ?: return null
        if (f.size != 4) return null
        val e = f[1].toDoubleOrNull() ?: return null; val u = f[2].toDoubleOrNull() ?: return null; val t = f[3].toLongOrNull() ?: return null
        return if (f[0].isNotBlank() && e.isFinite() && !u.isInfinite() && t > 0L) Open9040(f[0], e, u, t) else null
    }

    /** LiveRiskPolicy7807.noteEquity8057, when a UTC day's opening equity is set. */
    fun noteDayOpen9040(day: String, equitySol: Double, nowMs: Long) {
        val upnl = try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol ?: Double.NaN } catch (_: Throwable) { Double.NaN }
        val rec = Open9040(day, equitySol, if (upnl.isFinite()) upnl else Double.NaN, nowMs)
        open9040 = rec
        try { com.lifecyclebot.engine.LearningPersistence.save(OPEN_KEY_9040, "${rec.day},${rec.equitySol},${rec.unrealisedSol},${rec.atMs}") } catch (_: Throwable) {}
    }

    private fun openFor9040(day: String): Open9040? {
        open9040?.takeIf { it.day == day }?.let { return it }
        val loaded = try { decodeOpen9040(com.lifecyclebot.engine.LearningPersistence.load(OPEN_KEY_9040)) } catch (_: Throwable) { null }
        return loaded?.takeIf { it.day == day }?.also { open9040 = it }
    }

    /** The parts of an equity change: realised, unrealised change, flows, and what none of them explain. */
    data class Split9040(val changeSol: Double, val realisedSol: Double, val unrealisedChangeSol: Double, val flowsSol: Double) {
        val unreconciledSol: Double get() = changeSol - realisedSol - unrealisedChangeSol - flowsSol
        val tradingSol: Double get() = realisedSol + unrealisedChangeSol
    }

    /** Missing source reads stay unknown; zero is an observed amount, never a failure fallback. */
    internal fun observedSplit9320(open: Open9040, nowSol: Double, realisedSol: Double?,
                                  unrealisedSol: Double?, flowsSol: Double?): Split9040 =
        Split9040(nowSol - open.equitySol, realisedSol ?: Double.NaN,
            (unrealisedSol ?: Double.NaN) - open.unrealisedSol, flowsSol ?: Double.NaN)

    /** Pure: is the change explained by trades and flows, within the tolerance? */
    fun reconciled9040(split: Split9040, openSol: Double): Boolean =
        openSol.isFinite() && openSol > 0.0 && split.unreconciledSol.isFinite() &&
            kotlin.math.abs(split.unreconciledSol) <= maxOf(RECONCILE_TOL_SOL_9040, 0.02 * openSol)

    /** Pure: the reconciliation line. */
    fun splitLine9040(split: Split9040, openSol: Double): String {
        val ok = reconciled9040(split, openSol)
        val trading = if (openSol > 0.0) split.tradingSol / openSol * 100.0 else Double.NaN
        fun amount(v: Double) = if (v.isFinite()) "%+.4f".format(v) else "UNAVAILABLE"
        val missing = listOf(split.changeSol, split.realisedSol, split.unrealisedChangeSol, split.flowsSol).any { !it.isFinite() }
        return "change=${amount(split.changeSol)} = realised ${amount(split.realisedSol)} + open positions ${amount(split.unrealisedChangeSol)} " +
            "+ flows ${amount(split.flowsSol)} + UNRECONCILED ${amount(split.unreconciledSol)} SOL | " +
            (if (ok) "tradingGrowth=${if (trading.isFinite()) "%+.2f%%".format(trading) else "-"} (reconciled)"
             else if (missing) "tradingGrowth=-; the equity change is NOT reconciled: required source amounts are unavailable"
             else "tradingGrowth=${if (trading.isFinite()) "%+.2f%%".format(trading) else "-"} from trades only; the equity change is NOT reconciled: the opening or a balance moved without a recorded trade or flow")
    }

    private fun census9513(sinceMs: Long): List<CanonicalFinalizedTradeBus6464.Envelope>? = try {
        CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live", sinceMs)
    } catch (_: Throwable) { null }

    private fun solUsd9512(): Double = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { Double.NaN }

    /** Report-only $25 scenario: actual acquisition cash of matched non-manual lots, including recorded buy fees. */
    fun fractionAt25_9512(nowMs: Long = System.currentTimeMillis()): Double {
        val week = rows9037(nowMs - 7L * DAY_MS_9037)?.filter { it.atMs <= nowMs } ?: return Double.NaN
        return try { GrowthAccounting9528.read(week, EconomicEventSchema6464.snapshot()).fractionAt25(solUsd9512()) }
        catch (_: Exception) { Double.NaN }
    }

    /** Separate file snapshot taken at export time. Never substitute it for the report clock. */
    internal fun writeCashAudit(out: Appendable, nowMs: Long = System.currentTimeMillis()) {
        val rows = rows9037(nowMs - 7L * DAY_MS_9037)?.filter { it.atMs <= nowMs }
        if (rows == null || !EconomicEventSchema6464.isReady8521()) {
            out.append("\nCASH_AUDIT_UNAVAILABLE asOfMs=$nowMs\n")
            return
        }
        val events = EconomicEventSchema6464.snapshot()
        GrowthAccounting9528.read(rows, events).writeAudit(out, events, nowMs)
    }

    /** The report's money block (DiagnosisBrief8438, section A). */
    fun block9037(nowMs: Long = System.currentTimeMillis()): String {
        val sb = StringBuilder(1024)
        val upnlNow = try { HeroSnapshotAuthority6503.current()?.liveTotalUnrealizedSol } catch (_: Throwable) { null }
        val (day, open, now) = try { LiveRiskPolicy7807.dayEquity9037(nowMs, upnlNow) }
            catch (_: Throwable) { Triple("", Double.NaN, Double.NaN) }
        val dayStart = utcDayStartMs9037(nowMs)
        val flows = try { CapitalDrawdown7948.flowsSince8136(dayStart, nowMs) } catch (_: Throwable) { Double.NaN }
        sb.append("               money9037 equity: UTC day ").append(day.ifBlank { "-" }).append(" open=").append(f4(open))
            .append(" now=").append(f4(now)).append(" SOL (marked live equity)\n")
        val all = rows9037(0L)?.filter { it.atMs <= nowMs }
        // V5.0.9040 — the change, split; growth is not printed as trading growth unless the parts add up
        val rec = openFor9040(day)
        sb.append("               money9040 ")
        if (!now.isFinite() || !open.isFinite() || open <= 0.0) {
            sb.append("UNAVAILABLE (missing current wallet, live mark or UTC opening); tradingGrowth=-\n")
        } else if (rec != null && (rec.atMs !in dayStart..nowMs || rec.equitySol != open)) {
            sb.append("UNAVAILABLE (day opening records disagree); tradingGrowth=-\n")
        } else if (rec == null) {
            val growth = tradingGrowthPct9037(open, now, flows)
            sb.append("equity change ").append(if (growth.isFinite()) "%+.2f%%".format(growth) else "-")
                .append(" NOT reconciled: this day's opening was recorded before 9040 without its parts (the next UTC day's is)\n")
        } else {
            val realised = all?.filter { it.atMs >= rec.atMs }?.sumOf { it.sol }
            val flowsSince = try { CapitalDrawdown7948.flowsSince8136(rec.atMs, nowMs) } catch (_: Throwable) { null }
            val split = observedSplit9320(rec, now, realised, upnlNow, flowsSince)
            sb.append(splitLine9040(split, rec.equitySol))
                .append(" | fromMs=").append(rec.atMs).append(" throughMs=").append(nowMs)
            // V5.0.9730 — SOL seen arriving that no trade explains; shown, never counted as trading
            val arrived9730 = try { CapitalDrawdown7948.inflowsSeenSince9730(rec.atMs, nowMs) } catch (_: Throwable) { 0.0 }
            if (arrived9730 > 0.0) sb.append(" | arrived in the wallet and matched to no trade: +").append(f4(arrived9730)).append(" SOL")
            sb.append('\n')
        }
        if (all == null) {
            sb.append("               money9037 today / 7 days / all kept closes=UNAVAILABLE (canonical source read failed)\n")
        } else {
            sb.append("               money9037 ").append(cardLine9037("today", card9037(all.filter { it.atMs >= dayStart }))).append('\n')
            sb.append("               money9037 ").append(cardLine9037("7 days", card9037(all.filter { it.atMs >= nowMs - 7L * DAY_MS_9037 }))).append('\n')
            sb.append("               money9037 ").append(cardLine9037("all kept", card9037(all))).append('\n')
            // V9528: one exact closed lot includes every buy/partial/final and recorded fee. Unknowns remain in the census.
            val week = all.filter { it.atMs in (nowMs - 7L * DAY_MS_9037)..nowMs }
            val growth = try { GrowthAccounting9528.read(week, EconomicEventSchema6464.snapshot()).report(now, solUsd9512()) }
                catch (_: Exception) { "growthAccounting9528 UNAVAILABLE (canonical/event join failed)" }
            sb.append("               money9512 7 days ").append(growth).append('\n')
            // V5.0.9513 — the fluid-size replay and every run that reached +20 %, from the same 7 days of live closes.
            val census = census9513(nowMs - 7L * DAY_MS_9037)?.filter { it.atMs <= nowMs }
            if (census != null) {
                val fixed = try { com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() } catch (_: Throwable) { Double.NaN }
                val closes = census.map { FluidSize9513.Close9513(it.atMs, LiveRiskPolicy7807.canonicalLane(it.lane),
                    FluidSize9513.stake9513(it.realizedPnlSol, it.realizedReturnPct), it.realizedPnlSol, ManualTrade9727.ownersTrade9727(it.exitReason, it.entrySource)) }
                sb.append("               money9513 7 days ").append(FluidSize9513.block9513(closes, now, fixed, solUsd9512())).append('\n')
                val runs = census.map { RunCapture9513.Run9513(it.atMs, LiveRiskPolicy7807.canonicalLane(it.lane), it.mint, it.mfePct,
                    it.realizedReturnPct, it.realizedPnlSol, it.exitReason, it.holdingTimeMs, ManualTrade9727.ownersTrade9727(it.exitReason, it.entrySource)) }
                sb.append("               money9513 7 days ").append(RunCapture9513.block9513(runs)).append('\n')
            }
            // V5.0.9578 — R162: the ladder's own closed coins, then the walk from $25 over the same 7 days, one coin per row.
            try {
                GrowthLadderLive9578.rows9578(week.map { GrowthLadder9578.Close9578(it.atMs, it.mint, LiveRiskPolicy7807.canonicalLane(it.lane),
                    GrowthLadder9578.stakeOf9578(it.sol, it.pct), it.sol) }).forEach { sb.append("               money9578 ").append(it).append('\n') }
            } catch (_: Exception) { sb.append("               money9578 ladder rows UNAVAILABLE (read failed)\n") }
        }
        val missed = try { com.lifecyclebot.engine.Rx9764.of("funnel8297\\{[^}]*\\}").find(RunnerCapture8017.statusLine())?.value } catch (_: Throwable) { null }
        sb.append("               money9037 missed runners by the stage that lost them: ").append(missed ?: "-").append('\n')
        return sb.toString()
    }
}
