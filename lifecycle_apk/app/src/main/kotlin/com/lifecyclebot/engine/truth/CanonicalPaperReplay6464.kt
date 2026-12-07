package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6464 §P0-#6 — CANONICAL PAPER REPLAY (from typed economic events).
 *
 * OPERATOR MANDATE:
 *   "Do not treat aggregate realized as trustworthy while over-sold=6,
 *    doubleConfirm=32, canonical/registry delta=-89. After quantity /
 *    idempotency repair, replay this run from unique confirmed
 *    economic events. Rebuild: cash, open cost, realized PnL, fees,
 *    remaining quantities, equity. Emit PAPER_REPLAY_PARITY with
 *    cashDelta, realizedDelta, openCostDelta, qtyMismatchCount,
 *    duplicateDiscarded, invalidRowsQuarantined. Canonical replay
 *    becomes source of truth."
 *
 * DESIGN
 * ──────
 * Replays `EconomicEventSchema6464.snapshot()` oldest-first with a
 * hard idempotencyKey uniqueness gate. Duplicate rows are counted as
 * `duplicateDiscarded`. Non-finite or nonsensical rows are counted as
 * `invalidRowsQuarantined`.
 *
 * The output snapshot is compared to `PaperAccountLedger6430` and the
 * five deltas are emitted under label `PAPER_REPLAY_PARITY_6464`.
 * Non-mutating — the ledger heals only via explicit operator command.
 */
object CanonicalPaperReplay6464 {

    data class Snapshot(
        val startingCashSol: Double,
        val cashSol: Double,
        val openCostBasisSol: Double,
        val realizedPnlSol: Double,
        val feesSol: Double,
        val equityShadowSol: Double,
        val perMintRemainingQty: Map<String, BigInteger>,
        val perMintRemainingCostSol: Map<String, Double>,
        // V5.0.7474 — exact lot identity for active-open parity. Per-mint
        // aggregates remain for legacy/carry diagnostics; current lots compare
        // by immutable positionId when the event window contains their basis.
        val perPositionRemainingCostSol7474: Map<String, Double> = emptyMap(),
        val buys: Int,
        val partialSells: Int,
        val fullSells: Int,
        val duplicateDiscarded: Int,
        val invalidRowsQuarantined: Int,
        val orphanOpenCostSol: Double = 0.0,
        val orphanLotCount: Int = 0,
        val eventVersion: Long = 0L,
        val provenanceComplete9324: Boolean = true,
        val provenanceReason9324: String = "",
        val unattributedSells9324: Int = 0,
    )

    data class Parity(
        val cashDelta: Double,
        val realizedDelta: Double,
        val openCostDelta: Double,
        val qtyMismatchCount: Int,
        val duplicateDiscarded: Int,
        val invalidRowsQuarantined: Int,
        val orphanOpenCostSol: Double = 0.0,
        val orphanLotCount: Int = 0,
        // V5.0.6742 §DIRECTIVE_4 — economic-parity revision consistency.
        // The event-stream revision the replay observed (from
        // EconomicEventSchema6464.version()) and the journal-economic
        // revision (JournalEconomicAuthority6616.revision()) captured
        // before AND after the ledger read. If the pre/post ledger
        // revisions differ a mutation raced the compare; the parity is
        // stamped `revisionRaceObserved=true` and the divergence guard
        // MUST fail-open on it.
        val eventSchemaRevision: Long = 0L,
        val journalRevisionAtStart: Long = 0L,
        val journalRevisionAtEnd: Long = 0L,
        val revisionRaceObserved: Boolean = false,
        val provenanceComplete9324: Boolean = true,
        val provenanceReason9324: String = "",
        val unattributedSells9324: Int = 0,
    )

    private val replays = AtomicLong(0L)
    private val lastSnapshot = AtomicReference<Snapshot?>(null)
    private val lastParity = AtomicReference<Parity?>(null)
    // V5.0.6732 §PARITY_STALENESS_TIMESTAMP — the divergence guard reads
    // `lastParity` on every admission, but `compareToLedger` runs from
    // MaintenanceWorker6448 periodically (not sync-on-demand). A stale
    // parity snapshot can hard-stop admissions while the ledger has
    // already re-converged. Stamp the last-computed-at timestamp so the
    // guard can fail-open on stale reads.
    private val lastParityAtMs = AtomicLong(0L)
    private val quarantineScopeSignature7251 = AtomicReference("")

    fun replay(startingCashSol: Double): Snapshot {
        replays.incrementAndGet()
        // Prefix ownership, retained suffix and version belong to the same capture.
        val frame9324 = try { EconomicEventSchema6464.replayFrame9324() } catch (_: Throwable) { null }
        return replayFrame9324(startingCashSol, frame9324)
    }

    internal fun replayFrame9324(startingCashSol: Double, frame9324: EconomicEventSchema6464.ReplayFrame9324?): Snapshot {
        val eventVersion = frame9324?.version ?: 0L
        val events = frame9324?.events.orEmpty()
        val carry6489 = frame9324?.carry ?: EconomicEventSchema6464.ReplayCarry6489()
        var cash = startingCashSol.coerceAtLeast(0.0) + carry6489.cashDeltaSol
        var openCost = carry6489.openCostSol
        var realized = carry6489.realizedPnlSol
        var fees = carry6489.feesSol
        var buys = 0; var partials = 0; var fulls = 0
        var dup = 0; var invalid = 0
        var provenanceComplete9324 = frame9324?.provenanceComplete == true
        var provenanceReason9324 = frame9324?.provenanceReason ?: "FRAME_UNAVAILABLE"
        var unattributedSells9324 = 0
        val seen = HashSet<String>()
        val perMintQty = HashMap<String, BigInteger>(carry6489.perMintQty)
        val perMintCost = HashMap<String, Double>(carry6489.perMintCostSol)
        val perPositionCost7474 = HashMap<String, Double>()

        val positionQty6734 = HashMap<String, BigInteger>()
        val positionMint6734 = HashMap<String, String>()
        val trackedMintQty6734 = HashMap<String, BigInteger>()
        val quarantinedPositionIds7251 = try {
            CanonicalPositionAuthority6441.quarantinedPositionIds6635("paper")
        } catch (_: Throwable) { emptySet() }
        val quarantineSignature7251 = if (quarantinedPositionIds7251.isEmpty()) "" else
            "${quarantinedPositionIds7251.size}:${quarantinedPositionIds7251.sorted().hashCode()}"

        // Carry totals already contain these economics. Seed identity and remaining
        // inventory only, before a retained partial or terminal receipt consumes it.
        for (lot9324 in frame9324?.exactLots.orEmpty().values) {
            if (lot9324.mode != "paper" || lot9324.positionId in quarantinedPositionIds7251) continue
            positionQty6734[lot9324.positionId] = lot9324.remainingQtyRaw
            positionMint6734[lot9324.positionId] = lot9324.mint
            perPositionCost7474[lot9324.positionId] = lot9324.remainingCostBasisSol
            trackedMintQty6734.merge(lot9324.mint, lot9324.remainingQtyRaw) { a, b -> a + b }
        }

        // Oldest-first — events deque adds to head, so reverse.
        for (e in events.asReversed()) {
            if (e.mode != "paper") continue
            if (e.positionId.isNotBlank() && e.positionId in quarantinedPositionIds7251) {
                if (quarantineScopeSignature7251.getAndSet(quarantineSignature7251) != quarantineSignature7251) try {
                    PipelineHealthCollector.labelInc("PAPER_REPLAY_EXCLUDED_CANONICAL_QUARANTINE_7251")
                    ForensicLogger.lifecycle(
                        "PAPER_REPLAY_EXCLUDED_CANONICAL_QUARANTINE_7251",
                        "positions=${quarantinedPositionIds7251.size} action=retained_history_excluded_from_active_parity",
                    )
                } catch (_: Throwable) {}
                continue
            }
            // V5.0.6737 §RECONCILER_EXCLUDES_QUARANTINE — Pillar 3.
            // If the provenance authority has tagged this event as
            // REPLAY_SHADOW or QUARANTINE_AMBIGUOUS, exclude it from
            // parity computation entirely. Legitimate REPLAY_RESTORE
            // is NOT excluded — it produced a real mutation and must
            // be reflected in the replay.
            if (ProvenanceAuthority6737.isExcludedFromParity(e.idempotencyKey)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PAPER_REPLAY_EXCLUDED_QUARANTINE_6737") } catch (_: Throwable) {}
                continue
            }
            val replayIdentity6522 = if (e is EconomicEventSchema6464.Sell && !e.partial)
                "paper|${e.positionId}|FULL_CLOSE" else e.idempotencyKey
            if (!seen.add(replayIdentity6522)) { dup++; continue }
            when (e) {
                is EconomicEventSchema6464.Buy -> {
                    if (!e.executedCostSol.isFinite() || e.executedCostSol < 0.0 ||
                        e.filledQty <= BigInteger.ZERO) { invalid++; continue }
                    val totalDebit = e.executedCostSol + e.entryFeesSol.coerceAtLeast(0.0)
                    if (cash - totalDebit < -1e-6) { invalid++; continue }
                    if (e.positionId.isBlank() ||
                        (positionMint6734[e.positionId] != null && positionMint6734[e.positionId] != e.mint)) {
                        invalid++; continue
                    }
                    positionMint6734[e.positionId] = e.mint
                    positionQty6734.merge(e.positionId, e.filledQty) { a, b -> a + b }
                    trackedMintQty6734.merge(e.mint, e.filledQty) { a, b -> a + b }
                    cash -= totalDebit
                    openCost += e.executedCostSol
                    fees += e.entryFeesSol.coerceAtLeast(0.0)
                    perMintQty.merge(e.mint, e.filledQty) { a, b -> a + b }
                    perMintCost.merge(e.mint, e.executedCostSol) { a, b -> a + b }
                    perPositionCost7474.merge(e.positionId, e.executedCostSol) { a, b -> a + b }
                    buys++
                }
                is EconomicEventSchema6464.Sell -> {
                    if (!e.netProceedsSol.isFinite() || !e.allocatedCostBasisSol.isFinite() ||
                        e.soldQty <= BigInteger.ZERO) { invalid++; continue }
                    // V5.0.6487 — derive canonical GROSS realized from typed fields.
                    // 6486 rows stored net realized, so trusting the aggregate would
                    // import exit fees twice and reproduce the wallet/ledger delta.
                    if (positionMint6734[e.positionId] != null && positionMint6734[e.positionId] != e.mint) {
                        invalid++; continue
                    }
                    // A valid money receipt without a matched lot keeps its economics,
                    // but cannot clear or borrow unresolved legacy inventory or establish parity.
                    val matchedLot9324 = positionQty6734.containsKey(e.positionId)
                    val currentRaw6522 = positionQty6734[e.positionId] ?: BigInteger.ZERO
                    // V5.0.7925 — a terminal close that leaves only dust (<= 2% of the lot,
                    // fees/rounding) closes the lot and writes the dust off. Requiring an
                    // exact match quarantined such closes whole, so their proceeds and
                    // realised P&L never reached paper cash (565 quarantines on 5.0.7914).
                    val dust7925 = currentRaw6522 - e.soldQty
                    val dustOk7925 = !e.partial && e.soldQty > BigInteger.ZERO && dust7925 > BigInteger.ZERO &&
                        dust7925 * BigInteger.valueOf(50L) <= currentRaw6522
                    if (matchedLot9324 && (e.soldQty > currentRaw6522 || (!e.partial && e.soldQty != currentRaw6522 && !dustOk7925))) {
                        invalid++
                        try {
                            PipelineHealthCollector.labelInc("PAPER_REPLAY_QTY_DECIMAL_SKEW_QUARANTINED_6522")
                            ForensicLogger.lifecycle("PAPER_REPLAY_QTY_DECIMAL_SKEW_QUARANTINED_6522", "positionId=${e.positionId} mint=${e.mint.take(10)} sold=${e.soldQty} remaining=$currentRaw6522 terminal=${!e.partial}")
                        } catch (_: Throwable) {}
                        continue
                    }
                    val canonicalGrossRealized6487 = e.grossProceedsSol - e.allocatedCostBasisSol
                    if (kotlin.math.abs(canonicalGrossRealized6487) > 30.0) { invalid++; continue }
                    if (!matchedLot9324) {
                        provenanceComplete9324 = false
                        if (unattributedSells9324 == 0) provenanceReason9324 =
                            "$provenanceReason9324|UNATTRIBUTED_SELL:${e.positionId}"
                        unattributedSells9324++
                    }
                    val closedQty7925 = if (dustOk7925) currentRaw6522 else e.soldQty
                    if (dustOk7925) try { PipelineHealthCollector.labelInc("PAPER_REPLAY_TERMINAL_DUST_WRITTEN_OFF_7925") } catch (_: Throwable) {}
                    if (positionQty6734.containsKey(e.positionId)) {
                        positionQty6734[e.positionId] = currentRaw6522 - closedQty7925
                        trackedMintQty6734.merge(e.mint, closedQty7925.negate()) { a, b -> a + b }
                    }
                    cash += e.netProceedsSol
                    openCost = (openCost - e.allocatedCostBasisSol).coerceAtLeast(0.0)
                    realized += canonicalGrossRealized6487
                    fees += e.exitFeesSol
                    if (matchedLot9324) {
                        perMintQty.merge(e.mint, closedQty7925.negate()) { a, b -> (a + b).coerceAtLeast(BigInteger.ZERO) }
                        perMintCost.merge(e.mint, -e.allocatedCostBasisSol) { a, b -> (a + b).coerceAtLeast(0.0) }
                    }
                    if (e.positionId.isNotBlank() && perPositionCost7474.containsKey(e.positionId)) {
                        perPositionCost7474[e.positionId] =
                            ((perPositionCost7474[e.positionId] ?: 0.0) - e.allocatedCostBasisSol).coerceAtLeast(0.0)
                    }
                    if (e.partial) partials++ else fulls++
                }
            }
        }
        var orphanCost = 0.0
        var orphanLots = 0
        perMintCost.forEach { (mint, cost) ->
            val qty = perMintQty[mint] ?: BigInteger.ZERO
            if (cost > 1e-9 && qty <= BigInteger.ZERO) {
                orphanCost += cost
                orphanLots++
                try {
                    ForensicLogger.lifecycle("OPEN_COST_WITHOUT_CANONICAL_LOT_6475", "mint=${mint.take(12)} cost=${"%.9f".format(cost)} qty=$qty")
                    PipelineHealthCollector.labelInc("OPEN_COST_WITHOUT_CANONICAL_LOT_6475")
                } catch (_: Throwable) {}
                // V5.0.6496 §2 — orphan lots feed the historical economic
                // quarantine so their contaminated cost basis never
                // reaches learners.
                try {
                    HistoricalEconomicQuarantine6496.reportOrphanLot(mint, cost)
                } catch (_: Throwable) {}
            }
        }
        val snap = Snapshot(
            startingCashSol = startingCashSol,
            cashSol = cash, openCostBasisSol = openCost,
            realizedPnlSol = realized, feesSol = fees,
            equityShadowSol = cash + openCost,
            perMintRemainingQty = perMintQty, perMintRemainingCostSol = perMintCost,
            perPositionRemainingCostSol7474 = perPositionCost7474,
            buys = buys, partialSells = partials, fullSells = fulls,
            duplicateDiscarded = dup, invalidRowsQuarantined = invalid,
            orphanOpenCostSol = orphanCost, orphanLotCount = orphanLots,
            eventVersion = eventVersion,
            provenanceComplete9324 = provenanceComplete9324,
            provenanceReason9324 = provenanceReason9324,
            unattributedSells9324 = unattributedSells9324,
        )
        lastSnapshot.set(snap)
        return snap
    }

    /** V5.0.6486 — startup restore from already-deduplicated durable typed events. */
    fun migrateLegacyLedgerOnce6487(startingCashSol: Double): Boolean {
        val snap = replay(startingCashSol)
        if (!snap.provenanceComplete9324 || snap.invalidRowsQuarantined != 0 || snap.orphanLotCount != 0) {
            try { PipelineHealthCollector.labelInc("PAPER_DURABLE_RESTORE_HELD_DIRTY_6486") } catch (_: Throwable) {}
            return false
        }
        val applied = PaperAccountLedger6430.migrateLegacyReplayOnce6487(
            startingCashSol = snap.startingCashSol, cashSol = snap.cashSol,
            openCostBasisSol = snap.openCostBasisSol, realizedPnlSol = snap.realizedPnlSol,
            feesSol = snap.feesSol, source = "DURABLE_STARTUP_MIGRATION_6487",
        )
        if (applied) CanonicalPositionAuthority6441.setPaperCash(snap.cashSol, "DURABLE_STARTUP_MIGRATION_6487")
        return applied
    }

    fun compareToLedger(startingCashSol: Double, toleranceSol: Double = 0.01): Parity {
        // V5.0.6742 §DIRECTIVE_4 — capture the journal-economic revision
        // BEFORE the ledger read starts. The ledger and event-schema both
        // expose monotonic revisions; the compare is only economically
        // consistent when the revision the replay observed matches the
        // revision at which the ledger totals were sampled.
        val journalRevisionAtStart = try { JournalEconomicAuthority6616.revision() } catch (_: Throwable) { 0L }
        var snap = replay(startingCashSol)
        val ledgerCash = try { PaperCapitalAuthority6577.cashSol() } catch (_: Throwable) { Double.NaN }
        val ledgerRealized = try { PaperCapitalAuthority6577.realizedPnlSol() } catch (_: Throwable) { Double.NaN }
        val ledgerOpen = try { PaperCapitalAuthority6577.openCostBasisSol() } catch (_: Throwable) { Double.NaN }
        val ledgerFees = try { PaperCapitalAuthority6577.feesSol() } catch (_: Throwable) { Double.NaN }
        // V5.0.6489 — one explicit migration from pre-event-authority state.
        // This does not mutate money or lots: it checkpoints the historical
        // prefix missing from the typed event window. Once established it is
        // immutable except for deterministic folding of CAP-evicted events.
        val carry = try { EconomicEventSchema6464.replayCarry6489() }
            catch (_: Throwable) { EconomicEventSchema6464.ReplayCarry6489() }
        if (!carry.established && ledgerCash.isFinite() && ledgerRealized.isFinite() && ledgerOpen.isFinite()) {
            val canonical = try { CanonicalPositionAuthority6441.activeMintProjections6490("paper") } catch (_: Throwable) { emptyList() }
            val canonicalQty = canonical.associate { it.mint to it.remainingQtyRaw }
            val canonicalCost = canonical.associate { it.mint to it.remainingCostBasisSol }
            val qtyOffset = (canonicalQty.keys + snap.perMintRemainingQty.keys).associateWith { mint ->
                (canonicalQty[mint] ?: BigInteger.ZERO) - (snap.perMintRemainingQty[mint] ?: BigInteger.ZERO)
            }
            val costOffset = (canonicalCost.keys + snap.perMintRemainingCostSol.keys).associateWith { mint ->
                (canonicalCost[mint] ?: 0.0) - (snap.perMintRemainingCostSol[mint] ?: 0.0)
            }
            val established = EconomicEventSchema6464.establishReplayCarry6489(
                cashDeltaSol = ledgerCash - snap.cashSol,
                openCostSol = ledgerOpen - snap.openCostBasisSol,
                realizedPnlSol = ledgerRealized - snap.realizedPnlSol,
                feesSol = if (ledgerFees.isFinite()) ledgerFees - snap.feesSol else 0.0,
                perMintQty = qtyOffset,
                perMintCostSol = costOffset,
            )
            if (established) snap = replay(startingCashSol)
        }
        var cashDelta = if (ledgerCash.isFinite()) snap.cashSol - ledgerCash else 0.0
        var realizedDelta = if (ledgerRealized.isFinite()) snap.realizedPnlSol - ledgerRealized else 0.0
        var openDelta = if (ledgerOpen.isFinite()) snap.openCostBasisSol - ledgerOpen else 0.0
        // V5.0.6498 — stale carry repair is allowed only after CURRENT money
        // conservation and position parity are clean. Ledger/canonical are the
        // authorities; the historical prefix is the derived projection.
        val currentConservationClean6498 = try { kotlin.math.abs(PaperEquityCalculator6467.lastSnapshot()?.conservationDelta ?: Double.POSITIVE_INFINITY) <= toleranceSol } catch (_: Throwable) { false }
        val positionParityClean6498 = try {
            val ps = PositionRegistryParityAudit6464.lastSnapshotOrNull()
            ps != null && ps.delta == 0 && ps.missingFromCanonical.isEmpty() && ps.missingFromRegistry.isEmpty() &&
                ps.stateMismatch.isEmpty() && ps.qtyMismatch.isEmpty() && ps.costBasisMismatch.isEmpty()
        } catch (_: Throwable) { false }
        val staleCarryDiverged6498 = kotlin.math.abs(cashDelta) > toleranceSol || kotlin.math.abs(realizedDelta) > toleranceSol || kotlin.math.abs(openDelta) > toleranceSol || snap.orphanLotCount > 0
        if (snap.provenanceComplete9324 && carry.established && currentConservationClean6498 && positionParityClean6498 && staleCarryDiverged6498) {
            val canonical6498 = try { CanonicalPositionAuthority6441.activeMintProjections6490("paper") } catch (_: Throwable) { emptyList() }
            val canonicalQty6498 = canonical6498.associate { it.mint to it.remainingQtyRaw }
            val canonicalCost6498 = canonical6498.associate { it.mint to it.remainingCostBasisSol }
            val qtyCorrection6498 = (canonicalQty6498.keys + snap.perMintRemainingQty.keys).associateWith { mint ->
                (canonicalQty6498[mint] ?: BigInteger.ZERO) - (snap.perMintRemainingQty[mint] ?: BigInteger.ZERO)
            }.filterValues { it != BigInteger.ZERO }
            val costCorrection6498 = (canonicalCost6498.keys + snap.perMintRemainingCostSol.keys).associateWith { mint ->
                (canonicalCost6498[mint] ?: 0.0) - (snap.perMintRemainingCostSol[mint] ?: 0.0)
            }.filterValues { kotlin.math.abs(it) > 1e-12 }
            val feesDelta6498 = if (ledgerFees.isFinite()) snap.feesSol - ledgerFees else 0.0
            if (EconomicEventSchema6464.reconcileReplayCarry6498(snap.eventVersion, cashDelta, openDelta, realizedDelta, feesDelta6498, qtyCorrection6498, costCorrection6498)) {
                snap = replay(startingCashSol)
                cashDelta = if (ledgerCash.isFinite()) snap.cashSol - ledgerCash else 0.0
                realizedDelta = if (ledgerRealized.isFinite()) snap.realizedPnlSol - ledgerRealized else 0.0
                openDelta = if (ledgerOpen.isFinite()) snap.openCostBasisSol - ledgerOpen else 0.0
            }
        }
        val qtyMismatches = snap.perMintRemainingQty.values.count { it < BigInteger.ZERO }
        // V5.0.6743 §OPEN_COST_SAME_LOT_SET (operator directive Feb
        //   2026): "make journal replay operate on the same run/epoch/
        //   mode/current-open lot set as the canonical ledger". The
        //   6742 dump surfaced openCostΔ = 14.68 SOL from a replay that
        //   was accumulating open-cost lines for mints CLOSED via
        //   out-of-band paths (recovery replay, terminal reducer, owner-
        //   lane restore) — the ledger no longer carries those lots but
        //   the replay total does. Repair: recompute openCostDelta
        //   SCOPED to the canonical live-open lot set. Mints that
        //   canonical no longer holds contribute 0 to the parity
        //   comparison. The raw historical open-cost is kept for
        //   diagnostics via divergenceTag6724 but never used to
        //   hard-stop the divergence guard.
        val canonicalLiveMints6743 = try {
            CanonicalPositionAuthority6441.activeMintProjections6490("paper")
                .filter { it.remainingQtyRaw > BigInteger.ZERO }
                .associateBy { it.mint }
        } catch (_: Throwable) { emptyMap() }
        val replayOpenCostScoped6743 = snap.perMintRemainingCostSol.entries
            .filter { canonicalLiveMints6743.containsKey(it.key) }
            .sumOf { it.value.coerceAtLeast(0.0) }
        val ledgerOpenCostScoped6743 = canonicalLiveMints6743.values
            .sumOf { it.remainingCostBasisSol.coerceAtLeast(0.0) }

        // V5.0.7544 — HYBRID current-position parity.
        //
        // 7474 required EVERY current position to have typed-event basis before
        // positionId scoping could be used. One old carry position therefore
        // forced the entire account back to per-mint history, where closed +
        // re-entered mints can retain historical basis and manufacture a huge
        // openCost delta even while current canonical/registry/cash all agree.
        //
        // Audit each CURRENT position independently:
        //   * covered position -> replay exact typed basis;
        //   * pre-window position -> canonical current basis is neutral carry.
        // No economics are invented: uncovered history contributes zero delta,
        // while every covered current position remains fully audited.
        val canonicalOpenPositions7474 = try {
            CanonicalPositionAuthority6441.openPositions()
                .filter { it.mode.equals("paper", true) && it.remainingQtyRaw > BigInteger.ZERO }
        } catch (_: Throwable) { emptyList() }
        var hybridPositionScopeApplied7544 = false
        if (canonicalOpenPositions7474.isNotEmpty()) {
            val canonicalCurrentOpen7544 = canonicalOpenPositions7474.sumOf {
                (it.entryCostSol - it.soldCostBasisSol).coerceAtLeast(0.0)
            }
            val ledgerAgreesCurrent7544 = ledgerOpen.isFinite() &&
                kotlin.math.abs(canonicalCurrentOpen7544 - ledgerOpen) <= toleranceSol
            if (ledgerAgreesCurrent7544) {
                val covered7544 = canonicalOpenPositions7474.count {
                    snap.perPositionRemainingCostSol7474.containsKey(it.positionId)
                }
                val uncovered7544 = canonicalOpenPositions7474.size - covered7544
                val replayHybridOpen7544 = canonicalOpenPositions7474.sumOf { p ->
                    snap.perPositionRemainingCostSol7474[p.positionId]
                        ?.coerceAtLeast(0.0)
                        ?: (p.entryCostSol - p.soldCostBasisSol).coerceAtLeast(0.0)
                }
                val hybridDelta7544 = replayHybridOpen7544 - canonicalCurrentOpen7544
                if (covered7544 > 0 && kotlin.math.abs(hybridDelta7544) <= kotlin.math.abs(openDelta)) {
                    try {
                        PipelineHealthCollector.labelInc("PAPER_REPLAY_OPEN_COST_HYBRID_POSITION_SCOPE_7544")
                        if (uncovered7544 > 0) {
                            PipelineHealthCollector.labelInc("PAPER_REPLAY_OPEN_COST_PREWINDOW_CARRY_NEUTRAL_7544")
                        }
                        ForensicLogger.lifecycle(
                            "PAPER_REPLAY_OPEN_COST_HYBRID_POSITION_SCOPE_7544",
                            "rawOpenΔ=${"%.4f".format(openDelta)} hybridOpenΔ=${"%.4f".format(hybridDelta7544)} " +
                                "covered=$covered7544 uncovered=$uncovered7544 positions=${canonicalOpenPositions7474.size} " +
                                "action=audit_typed_positions_neutralize_only_pre_window_carry",
                        )
                    } catch (_: Throwable) {}
                    openDelta = hybridDelta7544
                    hybridPositionScopeApplied7544 = true
                }
            }
        }
        // If the ledger reports the same open-cost we scope-computed
        // (the canonical projection agrees with the ledger authority),
        // the scoped delta IS the authoritative open-cost delta and the
        // raw openDelta becomes a diagnostic. If they disagree it's a
        // deeper canonical-vs-ledger drift and the raw openDelta stays
        // authoritative for admission gating so we never soft-hide a
        // real ledger drift.
        val scopedLedgerAgreesLedger6743 =
            ledgerOpen.isFinite() && kotlin.math.abs(ledgerOpenCostScoped6743 - ledgerOpen) <= toleranceSol
        if (!hybridPositionScopeApplied7544 && scopedLedgerAgreesLedger6743) {
            val scopedOpenDelta6743 = replayOpenCostScoped6743 - ledgerOpenCostScoped6743
            if (kotlin.math.abs(scopedOpenDelta6743) < kotlin.math.abs(openDelta)) {
                try {
                    PipelineHealthCollector.labelInc("PAPER_REPLAY_OPEN_COST_SCOPED_TO_LIVE_SET_6743")
                    ForensicLogger.lifecycle(
                        "PAPER_REPLAY_OPEN_COST_SCOPED_TO_LIVE_SET_6743",
                        "rawOpenΔ=${"%.4f".format(openDelta)} scopedOpenΔ=${"%.4f".format(scopedOpenDelta6743)} " +
                            "replayScoped=${"%.4f".format(replayOpenCostScoped6743)} " +
                            "ledgerScoped=${"%.4f".format(ledgerOpenCostScoped6743)} " +
                            "liveMints=${canonicalLiveMints6743.size} action=replace_raw_with_live_scoped_delta",
                    )
                } catch (_: Throwable) {}
                openDelta = scopedOpenDelta6743
            }
        }
        // V5.0.6742 §DIRECTIVE_4 — sample journal revision AGAIN after
        // the ledger read + any carry reconcile. If it drifted, a real
        // economic mutation raced the compare and the parity we just
        // computed is a mixed-revision read. The guard treats a race as
        // fail-open (equivalent to stale parity).
        val journalRevisionAtEnd = try { JournalEconomicAuthority6616.revision() } catch (_: Throwable) { 0L }
        val revisionRaceObserved = journalRevisionAtEnd != journalRevisionAtStart
        val parity = Parity(
            cashDelta = cashDelta, realizedDelta = realizedDelta, openCostDelta = openDelta,
            qtyMismatchCount = qtyMismatches,
            duplicateDiscarded = snap.duplicateDiscarded,
            invalidRowsQuarantined = snap.invalidRowsQuarantined,
            orphanOpenCostSol = snap.orphanOpenCostSol,
            orphanLotCount = snap.orphanLotCount,
            eventSchemaRevision = snap.eventVersion,
            journalRevisionAtStart = journalRevisionAtStart,
            journalRevisionAtEnd = journalRevisionAtEnd,
            revisionRaceObserved = revisionRaceObserved,
            provenanceComplete9324 = snap.provenanceComplete9324,
            provenanceReason9324 = snap.provenanceReason9324,
            unattributedSells9324 = snap.unattributedSells9324,
        )
        lastParity.set(parity)
        lastParityAtMs.set(System.currentTimeMillis())
        if (revisionRaceObserved) {
            try {
                PipelineHealthCollector.labelInc("PAPER_REPLAY_PARITY_REVISION_RACE_6742")
                ForensicLogger.lifecycle(
                    "PAPER_REPLAY_PARITY_REVISION_RACE_6742",
                    "eventRev=${snap.eventVersion} journalRevStart=$journalRevisionAtStart journalRevEnd=$journalRevisionAtEnd action=stamp_race_guard_fail_open",
                )
            } catch (_: Throwable) {}
        }
        val diverged = !snap.provenanceComplete9324 || kotlin.math.abs(cashDelta) > toleranceSol ||
                       kotlin.math.abs(realizedDelta) > toleranceSol ||
                       kotlin.math.abs(openDelta) > toleranceSol ||
                       snap.orphanLotCount > 0
        // V5.0.6724 §PAPER_HISTORY_DIVERGENCE_CATEGORY — diagnostic-only
        // classification of which class of drift is dominant so the
        // operator sees at-a-glance whether the divergence is a cash
        // conservation issue, a realized-pnl double-count, an open-cost
        // orphan-lot leak, a qty decimal skew, or the multi-cause case
        // (which historically indicates that a heal attempt would break
        // more than it fixes and is quarantined per Fire-A revert).
        // No state is mutated; only telemetry emitted.
        val divergenceTag6724: String = when {
            !snap.provenanceComplete9324 -> "PROVENANCE_UNAVAILABLE"
            !diverged && snap.orphanLotCount == 0 -> "CONVERGED"
            snap.orphanLotCount > 0 && !(kotlin.math.abs(cashDelta) > toleranceSol ||
                kotlin.math.abs(realizedDelta) > toleranceSol || kotlin.math.abs(openDelta) > toleranceSol) ->
                "ORPHAN_LOTS_ONLY"
            qtyMismatches > 0 -> "QTY_DECIMAL_SKEW"
            (kotlin.math.abs(cashDelta) > toleranceSol) &&
                !(kotlin.math.abs(realizedDelta) > toleranceSol) &&
                !(kotlin.math.abs(openDelta) > toleranceSol) -> "CASH_ONLY"
            !(kotlin.math.abs(cashDelta) > toleranceSol) &&
                (kotlin.math.abs(realizedDelta) > toleranceSol) &&
                !(kotlin.math.abs(openDelta) > toleranceSol) -> "REALIZED_ONLY"
            !(kotlin.math.abs(cashDelta) > toleranceSol) &&
                !(kotlin.math.abs(realizedDelta) > toleranceSol) &&
                (kotlin.math.abs(openDelta) > toleranceSol) -> "OPEN_COST_ONLY"
            (kotlin.math.abs(cashDelta) > toleranceSol) &&
                (kotlin.math.abs(realizedDelta) > toleranceSol) &&
                kotlin.math.abs(cashDelta + realizedDelta) < toleranceSol -> "CASH_REALIZED_INVERSE"
            else -> "MULTI_CAUSE"
        }
        try {
            PipelineHealthCollector.labelInc("PAPER_HISTORY_DIVERGENCE_CATEGORY_6724_$divergenceTag6724")
        } catch (_: Throwable) {}
        try {
            ForensicLogger.lifecycle(
                "PAPER_REPLAY_PARITY_6464",
                "cashΔ=${"%.4f".format(cashDelta)} realizedΔ=${"%.4f".format(realizedDelta)} " +
                    "openCostΔ=${"%.4f".format(openDelta)} qtyMismatch=$qtyMismatches " +
                    "dupDiscarded=${parity.duplicateDiscarded} invalidQuarantined=${parity.invalidRowsQuarantined} " +
                    "diverged=$diverged provenanceComplete9324=${snap.provenanceComplete9324} " +
                    "unattributedSells9324=${snap.unattributedSells9324} provenanceReason9324=${snap.provenanceReason9324}",
            )
            PipelineHealthCollector.labelInc(if (diverged) "PAPER_REPLAY_PARITY_DIVERGED_6464" else "PAPER_REPLAY_PARITY_CONVERGED_6464")
        } catch (_: Throwable) {}
        return parity
    }

    fun lastSnapshot(): Snapshot? = lastSnapshot.get()?.takeIf {
        it.eventVersion == try { EconomicEventSchema6464.version() } catch (_: Throwable) { -1L }
    }
    fun lastParity(): Parity? = lastParity.get()

    /** V5.0.6732 — millis since the last compareToLedger call ran, or
     *  Long.MAX_VALUE if no parity has ever been computed. Consulted by
     *  the divergence guard so a stale parity snapshot doesn't hard-stop
     *  admission after the ledger has re-converged. */
    fun lastParityAgeMs(nowMs: Long = System.currentTimeMillis()): Long {
        val at = lastParityAtMs.get()
        return if (at <= 0L) Long.MAX_VALUE else (nowMs - at).coerceAtLeast(0L)
    }

    fun statusLine(): String {
        val p = lastParity.get()
        return if (p == null) "no_parity_yet replays=${replays.get()}"
        else "cashΔ=${"%.4f".format(p.cashDelta)} realizedΔ=${"%.4f".format(p.realizedDelta)} " +
             "openCostΔ=${"%.4f".format(p.openCostDelta)} qtyMismatch=${p.qtyMismatchCount} " +
             "dupDiscarded=${p.duplicateDiscarded} invalidQuarantined=${p.invalidRowsQuarantined} " +
             "orphanOpenCost=${"%.6f".format(p.orphanOpenCostSol)} orphanLots=${p.orphanLotCount} replays=${replays.get()}" +
             // V5.0.7948 — quarantined rows are durable PAPER history kept out of the
             // replayed ledger; nothing here is LIVE inventory or live cash.
             " scope=paper_durable_history invalidRows=excluded_from_replay liveInventory=none" +
             " provenanceComplete9324=${p.provenanceComplete9324} unattributedSells9324=${p.unattributedSells9324}" +
             " provenanceReason9324=${p.provenanceReason9324}"
    }

    internal fun resetForTest() {
        replays.set(0L); lastSnapshot.set(null); lastParity.set(null); lastParityAtMs.set(0L)
        quarantineScopeSignature7251.set("")
    }
}
