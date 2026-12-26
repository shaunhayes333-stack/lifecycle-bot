package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector

/** ID-based CLOSED -> FINALIZED reconciliation.
 * V5.0.7459 also repairs the narrow case where exact durable finality/economics
 * exist but the 6464 fanout projection is missing. */
object FinalizedLearningReconciler7423 {
    enum class Reason {
        ECONOMICS_QUARANTINED,
        LEGACY_REPLAY,
        DUPLICATE,
        CORRUPT_ENTRY,
        /** Durable full terminal proof exists and the current repair path can publish it. */
        BUS_PUBLISH_FAILED,
        /** Full terminal proof exists, but exact economics/lane are insufficient for safe publication. */
        DURABLE_TERMINAL_UNREPAIRABLE,
        /** Historical CLOSED row with no durable full terminal proof to safely replay. */
        HISTORICAL_NO_DURABLE_FINALITY,
        UNKNOWN,
    }
    data class Missing(val positionId: String, val reason: Reason, val detail: String)
    data class Snapshot(val canonicalClosed: Int, val finalizedPublished: Int, val missing: List<Missing>) {
        val unexplained: Int get() = missing.count { it.reason == Reason.UNKNOWN }
        val explicitExcluded: Int get() = missing.count {
            // V5.0.9333: classify each retained row without building the same five-entry set for it.
            when (it.reason) {
                Reason.ECONOMICS_QUARANTINED, Reason.LEGACY_REPLAY, Reason.DUPLICATE,
                Reason.CORRUPT_ENTRY, Reason.DURABLE_TERMINAL_UNREPAIRABLE -> true
                else -> false
            }
        }
    }

    private data class SnapshotCache7493(val key: String, val value: Snapshot)
    private val snapshotCache7493 =
        java.util.concurrent.atomic.AtomicReference<SnapshotCache7493?>(null)
    // V5.0.7684 — durable repair must not rescan CLOSED history from index 0
    // every 30s. Cursor is session-local; proof/economics remain canonical.
    private val repairCursor7684 = java.util.concurrent.atomic.AtomicInteger(0)
    private val repairScanned7684 = java.util.concurrent.atomic.AtomicLong(0L)
    private val repairWraps7684 = java.util.concurrent.atomic.AtomicLong(0L)

    private fun revisionKey7493(): String =
        CanonicalPositionAuthority6441.mutationCount7387().toString() + "|" +
            EconomicEventSchema6464.version().toString() + "|" +
            CanonicalFinalizedTradeBus6464.canonicalRevision7493().toString()

    fun snapshot(): Snapshot {
        val key7493 = try { revisionKey7493() } catch (_: Throwable) { "" }
        snapshotCache7493.get()?.let { cached ->
            if (key7493.isNotBlank() && cached.key == key7493) {
                try { PipelineHealthCollector.labelInc("FINALIZED_RECONCILE_SNAPSHOT_REUSED_7493") } catch (_: Throwable) {}
                return cached.value
            }
        }
        val rebuilt7493 = try {
            val closed = CanonicalPositionAuthority6441.closedPositions()
            val publishedIds = CanonicalFinalizedTradeBus6464.canonicalPositionIds7018()
            val earliestBusAt7433 = CanonicalFinalizedTradeBus6464.earliestCanonicalAtMs7433()
            // V5.0.7432 — a historical CLOSED row is not automatically a
            // current bus-publication failure. Only call it BUS_PUBLISH_FAILED
            // when durable typed economics contains a full terminal SELL for
            // the same canonical positionId. Otherwise it is a historical
            // finality gap that cannot be safely replayed without inventing PnL.
            val fullTerminalSells7544 = try {
                EconomicEventSchema6464.fullTerminalSellsByPosition7500()
            } catch (_: Throwable) { emptyMap<String, List<EconomicEventSchema6464.Sell>>() }
            val fullTerminalByPosition7432 = fullTerminalSells7544.keys

            val missing = closed.asSequence()
                .filter { it.positionId !in publishedIds }
                .map { p ->
                    val src = p.entryPriceSource.uppercase()
                    val q = p.quarantineReason.uppercase()
                    val terminal7544 = fullTerminalSells7544[p.positionId]?.maxByOrNull { it.atMs }
                    val rich7544 = if (terminal7544 != null) try {
                        CanonicalFinalityPersistence6486.durableEventForPosition7459(p.positionId)
                    } catch (_: Throwable) { null } else null
                    val lane7544 = (rich7544?.entryLane ?: p.lane).trim()
                    val hasUsableBasis7544 = rich7544 != null ||
                        (terminal7544?.allocatedCostBasisSol?.isFinite() == true &&
                            (terminal7544.allocatedCostBasisSol > 0.0))
                    val netPnl7544 = when {
                        rich7544 != null -> rich7544.netRealizedPnlSol
                        terminal7544 != null -> terminal7544.realizedPnlSol - terminal7544.exitFeesSol
                        else -> Double.NaN
                    }
                    val netPct7544 = when {
                        rich7544 != null -> rich7544.netReturnPct
                        terminal7544 != null && hasUsableBasis7544 ->
                            netPnl7544 / terminal7544.allocatedCostBasisSol * 100.0
                        else -> Double.NaN
                    }
                    val repairable7544 = terminal7544 != null && hasUsableBasis7544 &&
                        netPnl7544.isFinite() && netPct7544.isFinite() && lane7544.isNotBlank()
                    val reason = when {
                        q.isNotBlank() || q.contains("ECONOMIC") || src.contains("QUARANTIN") -> Reason.ECONOMICS_QUARANTINED
                        src.contains("LEGACY_REPLAY") || src.contains("REPLAY_CARRY") -> Reason.LEGACY_REPLAY
                        src.contains("DUPLICATE") || q.contains("DUPLICATE") -> Reason.DUPLICATE
                        !p.entryCostSol.isFinite() || p.entryCostSol <= 0.0 || p.entryPriceUsd < 0.0 || src.contains("INVARIANT_BROKEN") -> Reason.CORRUPT_ENTRY
                        repairable7544 -> Reason.BUS_PUBLISH_FAILED
                        terminal7544 != null -> Reason.DURABLE_TERMINAL_UNREPAIRABLE
                        p.positionId.isNotBlank() -> Reason.HISTORICAL_NO_DURABLE_FINALITY
                        else -> Reason.UNKNOWN
                    }
                    Missing(
                        p.positionId,
                        reason,
                        "mint=" + p.mint.take(12) + " lane=" + p.lane +
                            " src=" + p.entryPriceSource.take(48) +
                            " quarantine=" + p.quarantineReason.take(48) +
                            // V5.0.8308 — a protective BASIS_UNCERTAIN row closed by applyProtectiveSellFill7807 (no economics booked);
                            // ProtectiveBasisProof8308 now promotes such rows on the buy's chain proof before they close.
                            " protectiveCloseNoEconomics8308=" + q.startsWith("BASIS_UNCERTAIN_7807") +
                            " durableFullSell=" + (p.positionId in fullTerminalByPosition7432) +
                            " repairable=" + repairable7544 +
                            " usableBasis=" + hasUsableBasis7544 +
                            " lane=" + lane7544.take(24),
                    )
                }.toList()
            Snapshot(closed.size, publishedIds.size, missing)
        } catch (t: Throwable) {
            Snapshot(0, 0, listOf(Missing("", Reason.UNKNOWN, "reconcile_throw=${t.javaClass.simpleName}")))
        }
        if (key7493.isNotBlank()) {
            val after7493 = try { revisionKey7493() } catch (_: Throwable) { "" }
            if (after7493 == key7493) snapshotCache7493.set(SnapshotCache7493(key7493, rebuilt7493))
        }
        return rebuilt7493
    }

    /**
     * V5.0.7459 — repair only provable 6464 publication gaps.
     *
     * Required agreement:
     *  - canonical position is CLOSED,
     *  - exact full durable SELL exists,
     *  - immutable entry snapshot exists,
     *  - row is not quarantine/replay/restored/corrupt,
     *  - 6464 has not already seen the position.
     *
     * Prefer the persisted rich 6450 event. When that row is absent but the
     * typed full SELL exists, reconstruct only fields directly supported by
     * the typed economics + immutable entry snapshot.
     */
    private fun skip8214(stage: String) {
        try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_SKIP_8214_$stage") } catch (_: Throwable) {}
    }

    /** V5.0.8214 — net SOL + net % from the first finite authority, matching the snapshot's repairable predicate. */
    internal fun repairEconomics8214(
        p: CanonicalPositionAuthority6441.Position,
        rich: CanonicalTradeFinalizedBus6450.Event?,
        sell: EconomicEventSchema6464.Sell?,
    ): Pair<Double, Double>? {
        try {
            val w = WholePositionEconomics7835.from(p)
            if (w.netSol.isFinite() && w.returnPct.isFinite()) return w.netSol to w.returnPct
        } catch (_: Throwable) {}
        if (rich != null && rich.netRealizedPnlSol.isFinite() && rich.netReturnPct.isFinite()) {
            try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_ECON_RICH_8214") } catch (_: Throwable) {}
            return rich.netRealizedPnlSol to rich.netReturnPct
        }
        if (sell != null && sell.allocatedCostBasisSol.isFinite() && sell.allocatedCostBasisSol > 0.0) {
            val net = sell.realizedPnlSol - sell.exitFeesSol
            if (net.isFinite()) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_ECON_TYPED_SELL_8214") } catch (_: Throwable) {}
                return net to net / sell.allocatedCostBasisSol * 100.0
            }
        }
        return null
    }

    fun repairDurableBusPublishFailures7459(
        limit: Int = 8,
        maxWorkMs7514: Long = 2_500L,
    ): Int {
        if (limit <= 0) return 0
        val started7514 = System.currentTimeMillis()
        // V5.0.8858 — the durable replay (rich finality rows, then the closes repaired in earlier runs) publishes first.
        if (!FinalizedRepairStore8858.settled8858(started7514)) {
            try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_AWAITS_REPLAY_8858") } catch (_: Throwable) {}
            return 0
        }
        val published = CanonicalFinalizedTradeBus6464.canonicalPositionIds7018()
        val repairableIds7544 = try {
            snapshot().missing.asSequence()
                .filter { it.reason == Reason.BUS_PUBLISH_FAILED }
                .mapTo(HashSet()) { it.positionId }
        } catch (_: Throwable) { emptySet<String>() }
        val sells = try {
            EconomicEventSchema6464.fullTerminalSellsByPosition7500()
        } catch (_: Throwable) { emptyMap<String, List<EconomicEventSchema6464.Sell>>() }

        var repaired = 0
        val closed7684 = CanonicalPositionAuthority6441.closedPositions()
        if (closed7684.isEmpty()) return 0
        var idx7684 = Math.floorMod(repairCursor7684.get(), closed7684.size)
        var scannedThisPass7684 = 0
        while (scannedThisPass7684 < closed7684.size) {
            if (repaired >= limit) break
            if (System.currentTimeMillis() - started7514 >= maxWorkMs7514) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_BUDGET_YIELD_7514") } catch (_: Throwable) {}
                break
            }
            val p = closed7684[idx7684]
            scannedThisPass7684++
            repairScanned7684.incrementAndGet()
            idx7684++
            if (idx7684 >= closed7684.size) {
                idx7684 = 0
                repairWraps7684.incrementAndGet()
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_CURSOR_WRAP_7684") } catch (_: Throwable) {}
            }
            repairCursor7684.set(idx7684)
            if (p.positionId in published) continue
            if (p.positionId !in repairableIds7544) continue

            val src = p.entryPriceSource.uppercase()
            val q = p.quarantineReason.uppercase()
            if (q.isNotBlank() || src.contains("QUARANTIN") ||
                src.contains("LEGACY_REPLAY") || src.contains("REPLAY_CARRY") ||
                src.contains("DUPLICATE") || src.contains("INVARIANT_BROKEN") ||
                !p.entryCostSol.isFinite() || p.entryCostSol <= 0.0
            ) { skip8214("ENTRY_EXCLUDED"); continue }

            val sell = sells[p.positionId]?.maxByOrNull { it.atMs } ?: run { skip8214("NO_TERMINAL_SELL"); null } ?: continue
            // V5.0.7512 — inspect rich durable finality BEFORE requiring the
            // separate entry-strategy snapshot. The normal 6450->6464 publisher
            // already permits a missing EntryStrategySnapshot.
            val rich = CanonicalFinalityPersistence6486.durableEventForPosition7459(p.positionId)
            val entry = EntryStrategySnapshot6450.snapshot(p.positionId)
            val terminalOnly7521 = entry == null && rich == null
            if (terminalOnly7521) {
                // V5.0.7521 — CLOSED + exact full durable SELL is terminal truth even
                // when the optional entry-strategy snapshot was lost historically.
                // Publish it so CLOSED==bus can converge, but mark it non-trainable:
                // no tactic/style/score is invented and no learner may treat the
                // reconstructed envelope as strategy evidence.
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_TERMINAL_ONLY_NO_ENTRY_7521") } catch (_: Throwable) {}
            }
            val restoredEntry7526 = entry?.entrySource?.uppercase()?.let { entryProv ->
                entryProv.contains("RESTOR") || entryProv.contains("REPLAY") ||
                    entryProv.contains("ORPHAN") || entryProv.contains("CARRY")
            } == true
            // V5.0.7526 — a rich durable finality event already owns settled
            // net P&L + return. Do not require the older typed SELL allocation
            // basis as a second authority in that case; that kept provable
            // terminals stranded as BUS_PUBLISH_FAILED forever.
            if (rich == null &&
                (sell.allocatedCostBasisSol <= 0.0 || !sell.allocatedCostBasisSol.isFinite())
            ) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_REPAIR_NO_USABLE_BASIS_7526") } catch (_: Throwable) {}
                continue
            }

            // V5.0.8214 — the SAME economics the repairable predicate (snapshot) accepted. WholePositionEconomics7835
            // requires remainingQty==0 and finite proceeds on the canonical row; a CLOSED row with durable terminal
            // finality but an unsettled qty/proceeds field passed the predicate and was then skipped here silently,
            // every pass, forever (8212: 192 BUS_PUBLISH_FAILED). Whole-position truth first; then the durable rich
            // finality event; then the typed full terminal SELL on its allocated basis. Nothing is invented.
            val econ8214 = repairEconomics8214(p, rich, sell) ?: run { skip8214("NO_FINITE_ECONOMICS"); null } ?: continue
            val netPnl = econ8214.first
            val netPct = econ8214.second

            val eligibility = when {
                terminalOnly7521 ->
                    PaperLearningEligibility6519.Decision(false, "DURABLE_TERMINAL_NO_ENTRY_SNAPSHOT_7521")
                restoredEntry7526 ->
                    PaperLearningEligibility6519.Decision(false, "DURABLE_TERMINAL_RESTORED_ENTRY_7526")
                else -> try {
                    PaperLearningEligibility6519.decision(p.positionId, p.mint)
                } catch (_: Throwable) {
                    PaperLearningEligibility6519.Decision(false, "ELIGIBILITY_LOOKUP_FAILED_7459")
                }
            }
            if (restoredEntry7526) {
                try { PipelineHealthCollector.labelInc("FINALIZED_BUS_RESTORED_ENTRY_PUBLISHED_NONTRAINABLE_7526") } catch (_: Throwable) {}
            }
            val entryScore = if (restoredEntry7526) 0 else entry?.entryScore?.coerceIn(0, 100) ?: 0
            val lane = (rich?.entryLane ?: entry?.entryLane ?: p.lane).ifBlank { p.lane }
            if (lane.isBlank()) { skip8214("BLANK_LANE"); continue }

            // Do not reintroduce an unbounded live extreme on recovery.
            val bounded = if (rich == null && sell.mode.equals("live", true)) {
                if (sells[p.positionId]?.size == 1 && sell.mint == p.mint && sell.positionId == p.positionId &&
                    sell.idempotencyKey == "live|${p.positionId}|${p.openedAtMs}|FULL_CLOSE")
                    ConfirmedHold.live(p.positionId, p.mint, p.openedAtMs, sell.confirmedSignature8422, sell.atMs)
                else ConfirmedHold.unknown
            } else null
            val env = CanonicalFinalizedTradeBus6464.Envelope(
                tradeId = p.positionId,
                atMs = rich?.settledAtMs ?: sell.atMs,
                realizedPnlSol = netPnl,
                realizedReturnPct = netPct,
                mint = p.mint,
                lane = lane,
                positionId = p.positionId,
                mode = rich?.mode ?: sell.mode,
                // V5.0.8082 — the same typed finality the live publisher stamps. A durable typed sell exists only
                // after SellFinalizationCoordinator confirmed the signed sell (LIVE) or the canonical paper fill (PAPER).
                proofState = rich?.economicFinality
                    ?: if ((sell.mode).equals("live", true)) "LIVE_RECONCILED" else "PAPER_SIMULATED",
                dataQuality = rich?.dataQuality ?: "DURABLE_TYPED_SELL_RECONSTRUCTED_7459",
                priceIntegrity = rich?.priceIntegrity.orEmpty(),
                mfePct = rich?.mfePct ?: bounded?.high ?: PositionExcursion8082.mfeFor(p.positionId),
                maePct = rich?.maePct ?: bounded?.low ?: PositionExcursion8082.maeFor(p.positionId),
                holdingTimeMs = rich?.holdingTimeMs
                    ?: entry?.let { (sell.atMs - it.entryTimestampMs).coerceAtLeast(0L) }
                    ?: 0L,
                entryScore = entryScore,
                entryTactic = if (restoredEntry7526) "" else rich?.entryTactic ?: entry?.entryTactic.orEmpty(),
                entryTradeType = if (restoredEntry7526) "" else entry?.entryTradeType.orEmpty(),
                entrySetup = if (restoredEntry7526) "" else entry?.entrySetup.orEmpty(),
                entryStyle = if (restoredEntry7526) "" else entry?.entryStyle.orEmpty(),
                entryEntryStyle = if (restoredEntry7526) "" else entry?.entryEntryStyle.orEmpty(),
                entryExitStyle = if (restoredEntry7526) "" else entry?.entryExitStyle.orEmpty(),
                entryStrategyVariantId = if (restoredEntry7526) "" else entry?.entryStrategyVariantId.orEmpty(),
                entrySource = if (restoredEntry7526) "RESTORED_NONTRAINABLE_7526" else entry?.entrySource.orEmpty(),
                marketRegime = if (restoredEntry7526) "" else entry?.entryMarketRegime.orEmpty(),
                scoreBand = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(entryScore),
                terminal = true,
                learningEligible = eligibility.eligible,
                learningEligibilityReason = eligibility.reason,
                assetClassTag = (rich?.assetClassTag ?: entry?.assetClassTag.orEmpty())
                    .ifBlank { AssetClass.fromLane(lane).tag },
                economicEventId = rich?.economicEventId?.ifBlank { sell.idempotencyKey }
                    ?: sell.idempotencyKey,
                exitReason = CanonicalFinalityPersistence6486.terminalReason9295(rich?.exitReason, p.positionId,
                    p.mint, p.mode, rich?.economicEventId?.ifBlank { sell.idempotencyKey } ?: sell.idempotencyKey,
                    sells[p.positionId]).ifBlank { "DURABLE_BUS_REPAIR_7459" },
            )

            if (CanonicalFinalizedTradeBus6464.publish(env)) {
                CanonicalFinalizedTradeBus6464.deliverToConsumers(
                    env,
                    FinalizedBusConsumerBridge6465::deliver,
                )
                CanonicalFinalizedTradeBus6464.requestRetry6486()
                repaired++
                // V5.0.8858 — no rich finality row holds this close: the published envelope is kept, so the next start
                // publishes this exact envelope once instead of deriving the repair again.
                if (rich == null) try { FinalizedRepairStore8858.record8858(env) } catch (_: Throwable) {}
                try {
                    PipelineHealthCollector.labelInc("FINALIZED_BUS_DURABLE_REPAIR_7459")
                    ForensicLogger.lifecycle(
                        "FINALIZED_BUS_DURABLE_REPAIR_7459",
                        "positionId=${p.positionId.take(24)} mint=${p.mint.take(12)} lane=$lane " +
                            "eventId=${env.economicEventId.take(36)} rich=${rich != null} entrySnap=${entry != null} netPct=$netPct",
                    )
                } catch (_: Throwable) {}
            }
        }
        try {
            if (repaired > 0) PipelineHealthCollector.labelInc("FINALIZED_BUS_CURSOR_REPAIR_PROGRESS_7684")
        } catch (_: Throwable) {}
        return repaired
    }

    private fun repairCursorStatus7684(): String =
        "cursor=${repairCursor7684.get()} scanned=${repairScanned7684.get()} wraps=${repairWraps7684.get()}"

    fun statusLine(): String {
        val s = snapshot()
        val by = s.missing.groupingBy { it.reason }.eachCount().entries.sortedBy { it.key.name }.joinToString(",") { "${it.key.name}=${it.value}" }
        val ids = s.missing.take(5).joinToString("|") { "${it.positionId.take(36)}:${it.reason.name}" }
        return "closed=${s.canonicalClosed} published=${s.finalizedPublished} missing=${s.missing.size} explicit=${s.explicitExcluded} unknown=${s.unexplained} by=[$by] ids=[$ids] ${repairCursorStatus7684()} " +
            (try { ProtectiveBasisProof8308.statusLine8308() } catch (_: Throwable) { "protectiveProof8308[-]" }) + " " +
            (try { FinalizedRepairStore8858.statusLine8858() } catch (_: Throwable) { "repairStore8858[-]" })
    }
}
