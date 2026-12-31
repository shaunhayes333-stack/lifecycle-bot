package com.lifecyclebot.engine.truth

import org.json.JSONObject

/** A report-only join of canonical terminal lots to their own retained economic events. */
internal object GrowthAccounting9528 {
    internal data class Read9528(val row: EconomicScorecard9037.Row9037, val cash: GrowthCash9528.Cash?,
        val group: String, val status: String)
    internal data class Snapshot9528(val rows: List<Read9528>) {
        private fun close(read: Read9528): GrowthObjective9512.Close9512 {
            val cash = read.cash
            return GrowthObjective9512.Close9512(read.row.atMs, cash?.netAfterCostSol ?: Double.NaN,
                cash?.netPctOnCapitalSpent ?: Double.NaN, cash?.capitalSpentSol ?: Double.NaN)
        }
        fun allCloses(): List<GrowthObjective9512.Close9512> = rows.map(::close)
        /** Manual/mixed exits have their own population. Missing or untrusted non-manual rows remain unknown. */
        fun nonManualCloses(): List<GrowthObjective9512.Close9512> = rows.filter { it.group != "MANUAL" && it.group != "MIXED" }.map {
            if (it.group == "ELIGIBLE_NON_MANUAL") close(it) else GrowthObjective9512.Close9512(it.row.atMs, Double.NaN, Double.NaN)
        }
        fun fractionAt25(solUsd: Double): Double = GrowthObjective9512.fractionAt25_9512(
            GrowthObjective9512.medianStake9512(nonManualCloses()), solUsd)

        fun report(equityNowSol: Double, solUsd: Double, maxRows: Int = 16): String {
            val groups = rows.groupingBy { it.group }.eachCount()
            val known = rows.count { it.cash != null }
            val nonManual = nonManualCloses()
            val f = fractionAt25(solUsd)
            val shown = rows.take(maxRows.coerceIn(0, 32))
            val head = "growthAccounting9528 retainedClosedLots=${rows.size} journalCashMatched=$known " +
                "unresolvedCash=${rows.size - known} groups=$groups basis=ACQUISITION_CASH_INCLUDING_RECORDED_BUY_FEES " +
                "fees=RECORDED_JOURNAL_ONLY walletReconciled=false automaticEntryProven=false " +
                "actualUSDGoalProgress=UNKNOWN (account flows/open valuation/SOL-USD path required) | " +
                GrowthObjective9512.block9512(allCloses(), equityNowSol, solUsd) + "\n               " +
                GrowthObjective9512.line9512("eligibleNonManualFixedFractionAt\$25 (manual/mixed excluded; other unknowns retained; f=${if (f.isFinite()) f.toString() else "UNKNOWN"})",
                    GrowthObjective9512.atFraction9512(nonManual, f)) +
                " | cost/size sensitivity not replayed; omittedLotRows=${rows.size - shown.size}"
            return head + shown.joinToString(separator = "", prefix = "") { read ->
                "\n                 growthLot9528 ${lotText9980(read)}"
            }
        }

        /** V5.0.9980 — a lot's line is rendered once for its exact contents and reused by every report until they change. */
        private fun lotText9980(read: Read9528): String {
            val key = read.row.mode + "|" + read.row.positionId
            lotLines9980[key]?.let { (held, text) -> if (held == read) return text }
            val text = lotJson(read).toString()
            if (lotLines9980.size > 4096) lotLines9980.clear()
            lotLines9980[key] = read to text
            return text
        }

        private fun lotJson(read: Read9528): JSONObject {
            val row = read.row
            val cash = read.cash
            return JSONObject().put("mint", row.mint).put("lane", row.lane).put("setup", row.setup.ifBlank { "UNKNOWN" })
                    .put("positionId", row.positionId).put("tradeId", row.tradeId).put("mode", row.mode)
                    .put("entrySource", row.entrySource.ifBlank { "UNKNOWN" }).put("closedAtMs", row.atMs)
                    .put("group", read.group).put("status", read.status).put("proof", row.proof)
                    .put("canonicalReturnPct", if (row.pct.isFinite()) row.pct else JSONObject.NULL)
                    .put("netAfterRecordedCostSol", cash?.netAfterCostSol ?: JSONObject.NULL)
                    .put("capitalSpentSol", cash?.capitalSpentSol ?: JSONObject.NULL)
                    .put("netPctOnCapitalSpent", cash?.netPctOnCapitalSpent ?: JSONObject.NULL)
                    .put("entryFeesSol", cash?.entryFeesSol ?: JSONObject.NULL).put("exitFeesSol", cash?.exitFeesSol ?: JSONObject.NULL)
                    .put("firstBuyAtMs", cash?.firstBuyAtMs ?: JSONObject.NULL).put("finalSellAtMs", cash?.finalSellAtMs ?: JSONObject.NULL)
                    .put("buyLegs", cash?.buyLegs ?: JSONObject.NULL).put("sellLegs", cash?.sellLegs ?: JSONObject.NULL)
                    .put("finalReceiptId", cash?.finalReceiptId ?: JSONObject.NULL)
                    .put("canonicalNetSol", row.sol.takeIf { it.isFinite() } ?: JSONObject.NULL)
                    .put("exitReason", row.reason)
                    .put("principalSol", cash?.principalSol ?: JSONObject.NULL)
                    .put("grossProceedsSol", cash?.grossProceedsSol ?: JSONObject.NULL)
                    .put("netProceedsSol", cash?.netProceedsSol ?: JSONObject.NULL)
                    .put("performanceFeesIncludedInExitSol", cash?.performanceFeesSol ?: JSONObject.NULL)
        }

        /** Full private file only. The clipboard and on-screen report stay bounded. */
        fun writeAudit(out: Appendable, events: List<EconomicEventSchema6464.Event>, asOfMs: Long) {
            val ids = rows.mapTo(HashSet()) { it.row.positionId }
            out.append("\nCASH_AUDIT_BEGIN asOfMs=$asOfMs scope=LIVE_7D_RETAINED independentSnapshot=true " +
                "lots=${rows.size} walletReconciled=false automaticEntryProven=false fees=RECORDED_ONLY\n")
            rows.forEach { out.append("cashLot ").append(lotText9980(it)).append('\n') }
            var legs = 0
            fun number(v: Double): Any = if (v.isFinite()) v else JSONObject.NULL
            for (event in events) {
                if (event.mode != "live" || event.positionId !in ids) continue
                val j = JSONObject().put("positionId", event.positionId).put("mode", event.mode)
                    .put("mint", event.mint).put("receipt", event.idempotencyKey).put("atMs", event.atMs)
                when (event) {
                    is EconomicEventSchema6464.Buy -> j.put("side", "BUY").put("lane", event.lane)
                        .put("raw", event.filledQty.toString()).put("scale", event.quantityScale)
                        .put("decimals", event.tokenDecimals).put("principalSol", number(event.executedCostSol))
                        .put("feeSol", number(event.entryFeesSol))
                    is EconomicEventSchema6464.Sell -> j.put("side", if (event.partial) "PARTIAL" else "FINAL")
                        .put("raw", event.soldQty.toString()).put("basisSol", number(event.allocatedCostBasisSol))
                        .put("remainingRaw", event.remainingQty.toString()).put("remainingBasisSol", number(event.remainingCostBasisSol))
                        .put("grossSol", number(event.grossProceedsSol)).put("netSol", number(event.netProceedsSol))
                        .put("feeSol", number(event.exitFeesSol)).put("performanceFeeIncludedSol", number(event.performanceFeeSol8391))
                        .put("exitReason", event.exitReason8422).put("basisDerived", event.basisDerived8418)
                        .put("signatureRecorded", event.confirmedSignature8422.isNotBlank())
                        .put("confirmedSignature", event.confirmedSignature8422.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                }
                out.append("cashLeg ").append(j.toString()).append('\n')
                legs++
            }
            out.append("CASH_AUDIT_END lots=${rows.size} legs=$legs\n")
        }
    }

    /**
     * V5.0.9980 (R630) — owner, 1 Jan 2027: "the report generation kills the bot completely". One report joined the same week of
     * lots to the whole economic event list three times (the money block, the $25 fraction, the cash audit in the file), and
     * rendered every lot's JSON line again each time. The join is now kept for its exact inputs (the event snapshot is the
     * same object until an event lands: EconomicEventSchema6464.snapshot) and each lot's line is kept for its exact contents.
     * The same inputs give the same rows; nothing printed changes.
     */
    private class Memo9980(val rows: List<EconomicScorecard9037.Row9037>, val events: List<EconomicEventSchema6464.Event>, val snap: Snapshot9528)
    @Volatile private var memo9980: Memo9980? = null
    private val lotLines9980 = java.util.concurrent.ConcurrentHashMap<String, Pair<Read9528, String>>()

    fun read(rows: List<EconomicScorecard9037.Row9037>, events: List<EconomicEventSchema6464.Event>): Snapshot9528 {
        memo9980?.let { m -> if (m.events === events && m.rows == rows) return m.snap }
        return read0(rows, events).also { memo9980 = Memo9980(rows, events, it) }
    }

    /** Index once by mode/position. Filtering by mint first would conceal foreign-mint contamination inside a lot. */
    private fun read0(rows: List<EconomicScorecard9037.Row9037>, events: List<EconomicEventSchema6464.Event>): Snapshot9528 {
        val keys = rows.map { it.mode to it.positionId }.toSet()
        val duplicates = rows.groupingBy { it.mode to it.positionId }.eachCount().filterValues { it > 1 }.keys
        val byLot = events.asSequence().filter { (it.mode to it.positionId) in keys }.groupBy { it.mode to it.positionId }
        // One signed live settlement cannot fund two lots. Keep both identities
        // unresolved even when one is a prior re-entry outside this report window.
        val owners = HashMap<String, EconomicEventSchema6464.Event>()
        val conflicts = HashSet<String>()
        for (event in events) {
            if (event.mode != "live") continue
            val signature = when (event) {
                is EconomicEventSchema6464.Buy -> if (event.idempotencyKey.startsWith("buy_live_tx_"))
                    event.idempotencyKey.removePrefix("buy_live_tx_") else continue
                is EconomicEventSchema6464.Sell -> event.confirmedSignature8422
            }
            if (signature.isBlank()) continue
            val previous = owners.putIfAbsent(signature, event)
            if (previous != null && (previous.positionId != event.positionId || previous.javaClass != event.javaClass)) {
                conflicts.add(previous.positionId)
                conflicts.add(event.positionId)
            }
        }
        return Snapshot9528(rows.map { row ->
            val key = row.mode to row.positionId
            val manual = ExitEvidence9483.manual(row.reason) || ExitEvidence9483.manual(row.entrySource)
            val groupOnUnknown = if (manual) "MANUAL" else "UNRESOLVED"
            when {
                key in duplicates -> Read9528(row, null, groupOnUnknown, "DUPLICATE_TERMINAL_POSITION")
                row.mode != "live" || row.proof != EconomicScorecard9037.FINAL_PROOF_9037 ->
                    Read9528(row, null, groupOnUnknown, "UNPROVEN_LIVE_FINALITY")
                row.positionId in conflicts -> Read9528(row, null, groupOnUnknown, "SHARED_LIVE_SIGNATURE")
                else -> {
                    val lot = GrowthCash9528.Lot(row.mode, row.mint, row.lane, row.positionId, row.atMs, row.sol, row.pct)
                    when (val result = GrowthCash9528.reconcile(lot, byLot[key].orEmpty())) {
                        is GrowthCash9528.Result.Unknown -> Read9528(row, null, groupOnUnknown, result.reason.name)
                        is GrowthCash9528.Result.Known -> {
                            val control = result.cash.saleControl
                            val group = when {
                                control == GrowthCash9528.SaleControl.MIXED -> "MIXED"
                                manual || control == GrowthCash9528.SaleControl.MANUAL -> "MANUAL"
                                control == GrowthCash9528.SaleControl.UNKNOWN -> "UNRESOLVED"
                                row.trainable && ExitEvidence9483.eligibleOutcome(row.reason, row.sol, row.pct) -> "ELIGIBLE_NON_MANUAL"
                                else -> "UNRESOLVED"
                            }
                            Read9528(row, result.cash, group, if (group == "UNRESOLVED")
                                "RECORDED_CASH_MATCHED_CONTROL_OR_ELIGIBILITY_UNKNOWN" else "RECORDED_CASH_MATCHED")
                        }
                    }
                }
            }
        })
    }
}
