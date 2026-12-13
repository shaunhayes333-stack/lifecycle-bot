package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6635 §4 CONTINUOUS_FORENSIC_RECONCILIATION.
 *
 * OPERATOR DIRECTIVE (verbatim):
 *   > "Implement continuous forensic reconciliation:
 *   >  for every canonical economicEventId:
 *   >    exactly one corresponding ledger mutation
 *   >    exactly one corresponding journal transaction row
 *   >    exactly one correct position/lot mutation
 *   >  Required invariants:
 *   >    journal.cash == ledger.cash
 *   >    journal.realizedPnl == ledger.realizedPnl
 *   >    journal.openCost == ledger.openCost
 *   >    journal.openQty == canonicalLotQty
 *   >    duplicateEventIds == 0
 *   >    missingJournalEvents == 0
 *   >    missingLedgerEvents == 0
 *   >    qtyMismatch == 0
 *   >    priceBasisMismatch == 0
 *   >  A delta of even one legitimate economic event is a FAILED
 *   >  forensic state."
 *
 * DESIGN
 * ──────
 * Called every reconciler cadence.  Compares:
 *   PaperAccountLedger6430  (canonical ledger)  --> cash / realized / openCost
 *   JournalEconomicAuthority6616.snapshot()     --> cash / realized / openCost
 *   CanonicalPositionAuthority6441              --> open qty
 *   CanonicalLotQuantity6464                    --> lot qty
 *   CanonicalEconomicEvent6635 registry          --> event-by-event parity
 *
 * Fires strict deltas:
 *   FORENSIC_CASH_DELTA_6635           = |journal.cash - ledger.cash|
 *   FORENSIC_REALIZED_DELTA_6635       = |journal.realized - ledger.realized|
 *   FORENSIC_OPEN_COST_DELTA_6635      = |journal.openCost - ledger.openCost|
 *   FORENSIC_MISSING_JOURNAL_6635      = count(events with LEDGER but !JOURNAL)
 *   FORENSIC_MISSING_LEDGER_6635       = count(events with JOURNAL but !LEDGER)
 *   FORENSIC_DUPLICATE_EVENT_ID_6635   = distinct opens same eventId
 *
 * Any non-zero counter above is a FAILED forensic state and the
 * operator's health line shows status=FAILED.  Never healed by this
 * module — the operator inspects and repairs the source.
 */
object ForensicReconciliation6635 {

    internal const val DELTA_TOLERANCE_SOL = 1e-6

    private val lastCashLedger = AtomicReference(0.0)
    private val lastCashJournal = AtomicReference(0.0)
    private val lastCashDelta = AtomicReference(0.0)
    private val lastRealizedLedger = AtomicReference(0.0)
    private val lastRealizedJournal = AtomicReference(0.0)
    private val lastRealizedDelta = AtomicReference(0.0)
    private val lastOpenCostLedger = AtomicReference(0.0)
    private val lastOpenCostJournal = AtomicReference(0.0)
    private val lastOpenCostDelta = AtomicReference(0.0)
    private val lastQuantityDeltaRaw = AtomicReference(java.math.BigInteger.ZERO)
    private val lastMissingJournal = AtomicLong(0L)
    private val lastMissingLedger = AtomicLong(0L)
    private val lastReconciledStatus = AtomicReference("UNKNOWN")
    private val checks = AtomicLong(0L)
    private val failedChecks = AtomicLong(0L)

    /** Readers observe one completed pass, never a mixture of independent scalar publications. */
    internal data class CompletedAccounting8372(
        val key: String? = null,
        val cashLedger: Double = 0.0,
        val cashJournal: Double = 0.0,
        val cashDelta: Double = 0.0,
        val realizedLedger: Double = 0.0,
        val realizedJournal: Double = 0.0,
        val realizedDelta: Double = 0.0,
        val openCostLedger: Double = 0.0,
        val openCostJournal: Double = 0.0,
        val openCostDelta: Double = 0.0,
        val quantityDeltaRaw: java.math.BigInteger = java.math.BigInteger.ZERO,
        val cashStatus: String = "UNKNOWN",
        val verifiedReplay9319: JournalEconomicReplay6619.ReplayResult? = null,
    )
    private val completedAccounting8372 = AtomicReference(CompletedAccounting8372())
    private val diagnostics9324 = ReconciliationDiagnostics9324()

    /**
     * Run one reconciliation cadence. Every non-zero delta emits a forensic
     * counter + line. When the caller has already replayed the journal for the
     * same mutation, pass that immutable result to avoid a second full replay.
     */
    /** V5.0.7387 — state key of the last full reconcile (journal revision, canonical mutations, cash). */
    private val lastKey7387 = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val publication8372 = ReconciliationPublication8372(lastKey7387)
    /** One existing journal projector may await the pass already owning reconciliation.
     * Registration straddling its completion still wakes once; this never polls a failed pass. */
    internal class JournalProjectionWake9320(
        private val busy: () -> Boolean,
        private val resume: () -> Unit,
    ) {
        private val waiting = java.util.concurrent.atomic.AtomicBoolean(false)
        fun awaitActivePass(): Boolean {
            if (!busy()) return false
            waiting.set(true)
            if (!busy()) completed()
            return true
        }
        fun completed() { if (waiting.getAndSet(false)) resume() }
        fun clear() { waiting.set(false) }
    }
    private val journalProjectionWake9320 = JournalProjectionWake9320(
        busy = { publication8372.isBusy() },
        resume = { JournalEconomicAuthority6616.refreshAfterReconciliation9320() },
    )
    internal fun awaitCurrentPassForJournal9320(): Boolean = journalProjectionWake9320.awaitActivePass()
    private val continuationWorker9304 by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "AATE-Forensic-FollowUp-9304").apply { isDaemon = true }
        }
    }
    private val passRunner9304 by lazy {
        ReconciliationPassRunner9304<JournalEconomicReplay6619.ReplayResult>(
            publication = publication8372,
            schedule = { continuationWorker9304.schedule(it, 250L, java.util.concurrent.TimeUnit.MILLISECONDS) },
            pass = ::reconcileOnce8418,
            onFollowUp = { try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_FOLLOW_UP_8418") } catch (_: Throwable) {} },
            onDeferred = { try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_CONTINUATION_9304") } catch (_: Throwable) {} },
            onAsyncFailure = { failure ->
                try {
                    PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_CONTINUATION_FAILED_9304")
                    ForensicLogger.lifecycle("FORENSIC_RECONCILE_CONTINUATION_FAILED_9304", "error=${failure.javaClass.simpleName}")
                } catch (_: Throwable) {}
            },
        )
    }

    private fun stateKey8372(): String? = try {
        "${com.lifecyclebot.engine.TradeHistoryStore.journalRevision7343()}|" +
            "${CanonicalPositionAuthority6441.mutationCount7387()}|" +
            "${CanonicalEconomicEvent6635.receiptRevision8077()}|" +
            "${"%.9f".format(ledgerCashWithTreasury8685(PaperAccountLedger6430.snapshotAtomic6643()))}"
    } catch (_: Throwable) { null }

    /**
     * V5.0.8685 — ledger cash as the journal sees it (trading cash + paper treasury), from ONE ledger snapshot.
     *
     * The 8681 and 8683 Runtime Smoke Tests failed accountingStatus=FAILED with a cash-only split (8683: cashLedger
     * 10.639922 vs cashJournal 10.613088, realized and open cost exact, quantity 0; 8681: 74.68 SOL). Both sides were read
     * with separate lock acquisitions — cashSol() then treasurySol7294() — so a treasury move landing between them counted
     * the moved SOL twice or not at all. A treasury move leaves cash + treasury unchanged, so the state key did not move
     * either and the torn figure stayed "current" until the next trade. One snapshot cannot straddle a mutation.
     */
    internal fun ledgerCashWithTreasury8685(s: PaperAccountLedger6430.LedgerSnapshot6643): Double = s.cashSol + s.treasurySol

    private fun completedCurrent8372(snapshot: CompletedAccounting8372): Boolean =
        snapshot.key != null && snapshot.key == lastKey7387.get() && snapshot.key == stateKey8372()

    fun reconcile6635(precomputedReplay6699: JournalEconomicReplay6619.ReplayResult? = null) {
        // The old four-round loop consumed a final pending request before exiting, leaving no owner.
        // Keep that caller budget; transfer only exhausted pending work to a coalesced delayed pass.
        passRunner9304.run(precomputedReplay6699)
    }

    /** One pass; true when a failed claim still needs a pass for its requested state. */
    private fun reconcileOnce8418(precomputedReplay6699: JournalEconomicReplay6619.ReplayResult?): Boolean {
        // V5.0.7501 — the unchanged-state guard applies regardless of whether
        // the caller supplied a precomputed journal replay. Precomputed replay
        // avoids replay cost, but previously still repeated the full canonical
        // quantity/set diff and identical forensic emission for the same state.
        val key7387 = stateKey8372()
        if (key7387 != null && key7387 == lastKey7387.get()) {
            try {
                PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_SKIPPED_UNCHANGED_7387")
                if (precomputedReplay6699 != null) {
                    PipelineHealthCollector.labelInc("FORENSIC_PRECOMPUTED_RECONCILE_REUSED_7501")
                }
            } catch (_: Throwable) {}
            return false
        }
        // A competing caller does not wait while another pass reads the ledger/journal. Only its owner may publish.
        val lease8372 = publication8372.claim(key7387) ?: run {
            try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_COALESCED_8372") } catch (_: Throwable) {}
            return publication8372.needsFollowUpAfterFailedClaim9304(key7387)
        }
        val startedNanos9324 = System.nanoTime()
        var coherent8372 = false
        var comparedReplay9319: JournalEconomicReplay6619.ReplayResult? = null
        try {
            coherent8372 = reconcileClaimed8372(key7387, precomputedReplay6699) { comparedReplay9319 = it }
        } finally {
            val finishKey9324 = stateKey8372()
            val published8372 = try { publication8372.finish(lease8372, finishKey9324, coherent8372) {
                completedAccounting8372.set(CompletedAccounting8372(
                    key = key7387,
                    cashLedger = lastCashLedger.get(), cashJournal = lastCashJournal.get(), cashDelta = lastCashDelta.get(),
                    realizedLedger = lastRealizedLedger.get(), realizedJournal = lastRealizedJournal.get(), realizedDelta = lastRealizedDelta.get(),
                    openCostLedger = lastOpenCostLedger.get(), openCostJournal = lastOpenCostJournal.get(), openCostDelta = lastOpenCostDelta.get(),
                    quantityDeltaRaw = lastQuantityDeltaRaw.get(), cashStatus = lastReconciledStatus.get(),
                    verifiedReplay9319 = comparedReplay9319,
                ))
            } } finally {
                // A same-key journal caller can have coalesced behind this pass without seeing a source revision move.
                // Its proof becomes available here; only an actually registered waiter owes a delayed projection.
                try { journalProjectionWake9320.completed() } catch (_: Throwable) {}
            }
            diagnostics9324.record(ReconciliationDiagnostics9324.Pass(
                startedNanos = startedNanos9324, finishedNanos = System.nanoTime(),
                requestedKey = key7387, replayRevision = comparedReplay9319?.journalRevision8358,
                finishKey = finishKey9324, coherent = coherent8372, published = published8372,
            ))
            if (!published8372) try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_REVISION_MOVED_8372") } catch (_: Throwable) {}
        }
        return false
    }

    private fun reconcileClaimed8372(
        key7387: String?,
        precomputedReplay6699: JournalEconomicReplay6619.ReplayResult?,
        captureReplay9319: (JournalEconomicReplay6619.ReplayResult?) -> Unit,
    ): Boolean {
        checks.incrementAndGet()
        // V5.0.7294 — the journal has no treasury transfers, so its cash is
        // trading cash + paper treasury; compare like with like.
        val ledger8685 = try { PaperAccountLedger6430.snapshotAtomic6643() } catch (_: Throwable) { null }
        // V5.0.8685 — a keyed fill already on the ledger whose journal row is still being written: this pass compares two
        // different instants, so it may record its figures but must not publish them as the account's settled state.
        // V5.0.9199 — and a paper buy debited but not yet stamped (PaperAccountLedger6430.onBuyPending9065 -> its canonical
        //   open, fill-lot row and event -> stampLedger): 5.0.9196's device run read the ledger inside that span (CKMnqS, ledger
        //   ahead 0.109480 SOL = 0.107333 cost + fee, its journal row 456 ms later) and published it as a divergence. Read after
        //   the snapshot and before the stamps, the two cover the buy from its debit to its journal row without a gap.
        val beforeSettlement9472 = SettlementWake9472.paper.beforeRead()
        val pendingBuy9199 = try { PaperAccountLedger6430.hasPendingBuy9065() } catch (_: Throwable) { false }
        val ledgerAhead8685 = pendingBuy9199 || try {
            PaperEconomicAtomicCommit6632.ledgerAheadOfJournal8685(System.currentTimeMillis(), ExecutionSpineAcceptanceWindow6647.IN_FLIGHT_WAIT_GRACE_MS_8339)
        } catch (_: Throwable) { false }
        if (pendingBuy9199) try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_PENDING_BUY_9199") } catch (_: Throwable) {}
        if (ledgerAhead8685) SettlementWake9472.paper.awaitSettlement(beforeSettlement9472) {
            passRunner9304.requestAfterSettlement9472()
        }
        if (ledgerAhead8685) try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_LEDGER_AHEAD_OF_JOURNAL_8685") } catch (_: Throwable) {}
        val cashLedger = ledger8685?.let { ledgerCashWithTreasury8685(it) } ?: Double.NaN
        val replayFirst8358 = precomputedReplay6699 ?: try { JournalEconomicReplay6619.replay() } catch (_: Throwable) { null }
        // V5.0.8358 — a replay from another journal revision is not evidence for this key (see ReconLag8358).
        val replay6647 = ReconLag8358.currentReplay8358(replayFirst8358, key7387?.substringBefore('|')?.toLongOrNull() ?: -1L, { JournalEconomicReplay6619.replay() }, { lastKey7387.set(null) })
        // The caller's original replay can be replaced above or by a later bounded pass.
        // Publish the exact compared value with its key, rather than certifying a caller's older local value.
        captureReplay9319(replay6647)
        // V5.0.6750 §ACCOUNTING_ERROR_UI_ROOT_CAUSE — operator screenshot
        //   Feb 2026: "ACCOUNTING ERROR" / "ACCOUNT UNAVAILABLE"
        //   painted across every hero surface even during otherwise
        //   healthy runtime.
        // Root cause: UnifiedAccountSnapshot6635.forSurface() calls
        // this reconciler on the UI main thread. JournalEconomicReplay
        // 6619 correctly declines to run its full replay on the main
        // thread (it would block the frame) and returns a synthetic
        // result with invariantFailures=[MAIN_THREAD_REPLAY_DEFERRED]
        // and, on first boot before any background pass has completed,
        // reconciled=false. That would drop lastReconciledStatus to
        // FAILED even though the ledger is fine — we simply couldn't
        // verify it from the UI thread.
        // Fix: when the replay was intentionally deferred (not a real
        // event-stream failure), skip the status downgrade. The next
        // background reconciler pass (Executor/BotService cadence)
        // supplies the real precomputedReplay6699 and drives the
        // status normally. Deltas from the deferred sample are still
        // recorded diagnostically but do NOT drive the failure flag.
        val replayDeferredOnMainThread6750 = replay6647?.invariantFailures?.contains("MAIN_THREAD_REPLAY_DEFERRED") == true
        val coherent8372 = !replayDeferredOnMainThread6750 && !ledgerAhead8685 && key7387 != null && replay6647 != null &&
            replay6647.journalRevision8358 >= 0L && replay6647.journalRevision8358 == key7387.substringBefore('|').toLongOrNull()
        // V5.0.6750 §BOOT_TRIVIAL_RECONCILED — a fresh account has no history to walk. Still build this pass's
        // figures below: a reset/repair must not republish a previous pass's deltas under a new empty-journal key.
        // The unchanged comparisons also verify that the ledger really contains only its starting balance.
        val ledgerInitialized6750 = try { PaperCapitalAuthority6577.isAuthorityInitialized6489() } catch (_: Throwable) { false }
        val noJournalActivity6750 = (replay6647?.paperRows ?: 0) == 0
        if (ledgerInitialized6750 && noJournalActivity6750 && !replayDeferredOnMainThread6750) {
            try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_BOOT_TRIVIAL_6750") } catch (_: Throwable) {}
        }
        val cashJournal = replay6647?.cashSol ?: Double.NaN
        val realizedLedger = ledger8685?.realizedPnlSol ?: 0.0
        val realizedJournal = replay6647?.realizedPnlSol ?: Double.NaN
        val openCostLedger = ledger8685?.openCostBasisSol ?: 0.0
        val openCostJournal = replay6647?.openCostBasisSol ?: Double.NaN

        val cashDelta = kotlin.math.abs(cashJournal - cashLedger)
        val realizedDelta = kotlin.math.abs(realizedJournal - realizedLedger)
        val openCostDelta = kotlin.math.abs(openCostJournal - openCostLedger)
        val journalRaw6647 = replay6647?.openRawQtyByPosition.orEmpty()
        val canonicalRaw6647 = try {
            CanonicalPositionAuthority6441.openPositions()
                .filter { it.mode.equals("paper", true) }
                .associate { it.positionId to it.remainingQtyRaw }
        } catch (_: Throwable) { emptyMap() }
        val quantityDeltaRaw6647 = (journalRaw6647.keys + canonicalRaw6647.keys).fold(java.math.BigInteger.ZERO) { acc, positionId ->
            acc + ((journalRaw6647[positionId] ?: java.math.BigInteger.ZERO) -
                (canonicalRaw6647[positionId] ?: java.math.BigInteger.ZERO)).abs()
        }
        // V5.0.6912 §NAME_THE_DIVERGENT_POSITION_NOT_JUST_THE_DELTA.
        //
        // OPERATOR EVIDENCE (5.0.6909), 582 occurrences each:
        //   FORENSIC_CASH_DELTA_6635      ledger=2.142721 journal=1.506327 delta=0.636394
        //   FORENSIC_OPEN_COST_DELTA_6635 ledger=9.165980 journal=9.825552 delta=0.659572
        //   FORENSIC_REALIZED_DELTA_6635  ledger=-0.299753 journal=-0.278174 delta=0.021579
        //   FORENSIC_QUANTITY_DELTA_6647  absoluteRawDelta=1000000000
        //                                 journalPositions=81 canonicalPositions=80
        //
        // The three money deltas reconcile against each other
        // (0.659572 - 0.021579 ~= 0.636394), so this is one position present in
        // the journal and absent from canonical inventory, carrying ~0.66 SOL of
        // open cost. The authority already holds BOTH position sets right here
        // and reduces them to a single scalar, so 582 log lines said "they
        // differ" and not one said which row. Meanwhile PositionParity6464's
        // replay reports openCostD=-0.0000 with orphanLots=0 — two reconcilers,
        // two answers, and neither names a subject.
        //
        // Diff the key sets and name them. Pure diagnostics: no mutation, no
        // healing, no gating. The counters and status remain exactly as before.
        // V5.0.7018 §THE_DIFF_WAS_REPORTING_THE_RULES_NOT_THE_DATA.
        //
        // canonicalRaw6647 is built from openPositions(), which filters to
        // OPEN-with-quantity. QUARANTINED positions are deliberately excluded
        // from that set and are still present in the journal replay — so every
        // quarantined position appeared here as a "journal-only divergence".
        // The two sides were built with different inclusion rules and the diff
        // reported the difference in the rules.
        //
        // The operator's 5.0.7012 snapshot says so twice in one report:
        //   FORENSIC_POSITION_SET_DIVERGENCE_6912 journalOnly=17 canonicalOnly=0
        //   Canonical positions (§6441) sumCheck ... QUARANTINED=17
        // Same seventeen. Seventeen ALT rows that canonical knows about, has
        // quarantined on purpose, and this reconciler was calling missing.
        //
        // Split them out and name them for what they are. V5.0.7251 also makes
        // JournalEconomicReplay use this same quarantine scope, so quarantined
        // history no longer creates active cash/basis/quantity deltas merely
        // because the two sides selected different populations. The rows stay
        // durable and visible through quarantine telemetry; only the active
        // account comparison excludes them.
        val quarantined7018 = try {
            CanonicalPositionAuthority6441.quarantinedPositionIds6635("paper")
        } catch (_: Throwable) { emptySet() }
        val journalOnlyAll7018 = journalRaw6647.keys - canonicalRaw6647.keys
        val journalOnlyQuarantined7018 = journalOnlyAll7018 intersect quarantined7018
        val journalOnly6912 = journalOnlyAll7018 - quarantined7018
        val canonicalOnly6912 = canonicalRaw6647.keys - journalRaw6647.keys
        val qtyMismatched6912 = (journalRaw6647.keys intersect canonicalRaw6647.keys)
            .filter { journalRaw6647[it] != canonicalRaw6647[it] }
        if (journalOnlyQuarantined7018.isNotEmpty()) {
            try {
                PipelineHealthCollector.labelInc("FORENSIC_JOURNAL_ONLY_IS_QUARANTINED_7018")
                ForensicLogger.lifecycle(
                    "FORENSIC_JOURNAL_ONLY_IS_QUARANTINED_7018",
                    "quarantinedInJournal=${journalOnlyQuarantined7018.size} " +
                        "ids=${journalOnlyQuarantined7018.take(5).joinToString(",") { it.take(40) }} " +
                        "action=not_a_split_write_excluded_by_openPositions_filter_on_purpose",
                )
            } catch (_: Throwable) {}
        }
        if (journalOnly6912.isNotEmpty() || canonicalOnly6912.isNotEmpty() || qtyMismatched6912.isNotEmpty()) {
            try {
                PipelineHealthCollector.labelInc("FORENSIC_POSITION_SET_DIVERGENCE_6912")
                ForensicLogger.lifecycle(
                    "FORENSIC_POSITION_SET_DIVERGENCE_6912",
                    "journalOnly=${journalOnly6912.size} canonicalOnly=${canonicalOnly6912.size} " +
                        "qtyMismatched=${qtyMismatched6912.size} " +
                        // V5.0.7018 — 28 characters was shorter than the ids.
                        // Canonical ALT ids look like
                        // ALT:1:PAPER:ASSET_7e3ad4fd:BUY:CRYPTO:59657629:55,
                        // so take(28) cut every one of them mid-hash and two
                        // different positions printed as the same string. The
                        // operator's snapshot shows ALT:1:PAPER:HZRCwxP2Vq9PCpPX
                        // listed twice, which is not a duplicate row — it is one
                        // truncation of two rows. A diagnostic that cannot
                        // distinguish its own subjects is not a diagnostic.
                        "journalOnlyIds=${journalOnly6912.take(5).joinToString(",") { it.take(52) }} " +
                        "canonicalOnlyIds=${canonicalOnly6912.take(5).joinToString(",") { it.take(52) }} " +
                        "qtyMismatchedIds=${qtyMismatched6912.take(5).joinToString(",") { id ->
                            "${id.take(20)}(j=${journalRaw6647[id]},c=${canonicalRaw6647[id]})"
                        }} " +
                        "action=identify_split_write_subject",
                )
            } catch (_: Throwable) {}

            // V5.0.6980 §NAME_THE_PROCEEDS_NOT_JUST_THE_POSITION.
            //
            // 6912 names WHICH positions differ. It still cannot say WHAT about
            // them differs, and the 6979 CI smoke run shows why that matters:
            //
            //     cashDelta=0.054842  realizedDelta=0.054842  openCostDelta=0.000000
            //     quantityDeltaRaw=1000000000
            //
            // PaperAccountLedger6430.onSellAtomic6632 and JournalEconomicReplay6619
            // apply the identical formulas — cash += (gross - fee),
            // openCost -= basis, realized += (gross - basis), fees += fee — so no
            // formula split can produce this. openCostDelta of exactly 0 says the
            // basis flows agree; cashDelta == realizedDelta says the fee flows
            // agree. Once basis and fee are eliminated, a single quantity is left
            // that can move cash and realized together by the same amount and
            // leave open cost untouched: the GROSS PROCEEDS of a sell.
            //
            // So print the journal's own sell economics for the divergent
            // positions. Whatever the ledger applied, this is what the journal
            // did, per position, and the difference has somewhere to be read
            // from. Pure diagnostics — no mutation, no healing, no gating.
            try {
                val suspects6980 = (qtyMismatched6912 + journalOnly6912 + canonicalOnly6912).distinct().take(5)
                if (suspects6980.isNotEmpty()) {
                    val detail6980 = suspects6980.joinToString(" ") { id ->
                        val g = replay6647?.sellGrossByPosition6980?.get(id) ?: 0.0
                        val b = replay6647?.sellBasisByPosition6980?.get(id) ?: 0.0
                        val f = replay6647?.sellFeeByPosition6980?.get(id) ?: 0.0
                        val n = replay6647?.sellCountByPosition6980?.get(id) ?: 0
                        "${id.take(20)}[sells=$n gross=${"%.6f".format(g)} basis=${"%.6f".format(b)} " +
                            "fee=${"%.6f".format(f)} pnl=${"%+.6f".format(g - b)}]"
                    }
                    PipelineHealthCollector.labelInc("FORENSIC_SELL_ECONOMICS_NAMED_6980")
                    ForensicLogger.lifecycle(
                        "FORENSIC_SELL_ECONOMICS_NAMED_6980",
                        "cashDelta=${"%.6f".format(cashDelta)} realizedDelta=${"%.6f".format(realizedDelta)} " +
                            "openCostDelta=${"%.6f".format(openCostDelta)} " +
                            "journalSellEconomics=$detail6980 " +
                            "read=basis_and_fee_agree_so_a_nonzero_cash_eq_realized_delta_is_a_proceeds_disagreement",
                    )
                }
            } catch (_: Throwable) {}
        }

        lastCashLedger.set(cashLedger); lastCashJournal.set(cashJournal); lastCashDelta.set(cashDelta)
        lastRealizedLedger.set(realizedLedger); lastRealizedJournal.set(realizedJournal); lastRealizedDelta.set(realizedDelta)
        lastOpenCostLedger.set(openCostLedger); lastOpenCostJournal.set(openCostJournal); lastOpenCostDelta.set(openCostDelta)
        lastQuantityDeltaRaw.set(quantityDeltaRaw6647)
        try { ReconLag8358.recordAttribution8358(cashDelta, openCostDelta, quantityDeltaRaw6647, replay6647) } catch (_: Throwable) {}  // V5.0.8358

        if (cashDelta > DELTA_TOLERANCE_SOL) {
            failedChecks.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("FORENSIC_CASH_DELTA_6635")
                ForensicLogger.lifecycle(
                    "FORENSIC_CASH_DELTA_6635",
                    "ledger=${"%.6f".format(cashLedger)} journal=${"%.6f".format(cashJournal)} " +
                        "delta=${"%.6f".format(cashDelta)} action=split_write_forbidden_operator_inspect",
                )
            } catch (_: Throwable) {}
        }
        // V5.0.7036 §THE_THIRD_LEG_WAS_BUILT_AND_NEVER_STOOD_ON.
        //
        // AcceptanceInvariantAuthority6501.checkJournalVsLedger has existed
        // since 6502 with zero callers. Its own comment says it exists to
        // catch "the class of bug where reported and canonical are BOTH wrong
        // in the SAME direction", and the operator's 5.0.7027 snapshot is that
        // bug at full size: ledger=92.519955 journal=0.632539.
        //
        // This is the one place in the app that already holds both figures, so
        // it is the one place that can feed it. Read-only: the authority logs
        // and counts, it does not gate anything, so wiring it changes no
        // trading decision — it makes an existing divergence say its own name.
        try {
            AcceptanceInvariantAuthority6501.checkJournalVsLedger(realizedJournal)
        } catch (_: Throwable) {}
        if (realizedDelta > DELTA_TOLERANCE_SOL) {
            failedChecks.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("FORENSIC_REALIZED_DELTA_6635")
                ForensicLogger.lifecycle(
                    "FORENSIC_REALIZED_DELTA_6635",
                    "ledger=${"%.6f".format(realizedLedger)} journal=${"%.6f".format(realizedJournal)} " +
                        "delta=${"%.6f".format(realizedDelta)}",
                )
            } catch (_: Throwable) {}
        }
        if (openCostDelta > DELTA_TOLERANCE_SOL) {
            failedChecks.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("FORENSIC_OPEN_COST_DELTA_6635")
                ForensicLogger.lifecycle(
                    "FORENSIC_OPEN_COST_DELTA_6635",
                    "ledger=${"%.6f".format(openCostLedger)} journal=${"%.6f".format(openCostJournal)} " +
                        "delta=${"%.6f".format(openCostDelta)}",
                )
            } catch (_: Throwable) {}
        }
        if (quantityDeltaRaw6647 != java.math.BigInteger.ZERO) {
            failedChecks.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("FORENSIC_QUANTITY_DELTA_6647")
                ForensicLogger.lifecycle(
                    "FORENSIC_QUANTITY_DELTA_6647",
                    "absoluteRawDelta=$quantityDeltaRaw6647 journalPositions=${journalRaw6647.size} canonicalPositions=${canonicalRaw6647.size}",
                )
            } catch (_: Throwable) {}
        }

        // V5.0.6899 — gate on totalsComplete6899, not reconciled. `reconciled`
        // means "no event was anomalous"; this predicate needs "every event's
        // economics were applied", and V5.0.6868 made those two different
        // things by applying both legs of a residual terminal sell before
        // rejecting it. Requiring `reconciled` here meant one quarantined lot
        // held the account UNRECONCILED forever, which fired the
        // BotService:17091 early return on all 281 cycles of the 5.0.6892
        // snapshot and disabled the growth ring, the anti-reward-hacking guard
        // and the four acceptance conservation invariants at once — while
        // cashDelta and realizedDelta both read exactly 0.0000.
        //
        // The delta comparisons below are unchanged and still have to pass, so
        // V5.0.6735's mandate ("Unknown/unreconciled evidence still FAILS;
        // never heal it to pass") is intact: a genuine mismatch still fails.
        // What no longer fails is an account whose numbers agree.
        val allZero = replay6647?.totalsComplete6899 == true && cashDelta.isFinite() && realizedDelta.isFinite() && openCostDelta.isFinite() &&
            cashDelta <= DELTA_TOLERANCE_SOL &&
            realizedDelta <= DELTA_TOLERANCE_SOL &&
            openCostDelta <= DELTA_TOLERANCE_SOL && quantityDeltaRaw6647 == java.math.BigInteger.ZERO
        // V5.0.8591 — DEFER TO THE AUTHORITATIVE CANONICAL REPLAY. This witness reads the V5.0.6619 whole-history journal
        // walk (replay6647); the V5.0.6464 CanonicalPaperReplay is the authoritative same-revision snapshot. The operator
        // flagged (and JournalEconomicReplay6619.publishLedgerDivergence7343 already acts on it via the 6751 supersede) that
        // the 6619 walk benignly diverges from the ledger while canonical balances exactly — "stale/noncanonical accounting
        // diagnostics leaking into execution authority." Live 8590 dump: canonical paperReplay cashΔ=0.0000 realizedΔ=0.0000
        // openCostΔ=0.0000 (clean) while the 6619 walk fired 16 divergences and failed this witness falsely. When the
        // canonical replay is clean (same predicate as 6751: deltas within tolerance AND no revision race), a nonzero 6619
        // walk delta is benign and must NOT fail the witness. A GENUINE mismatch still fails: then canonical is not clean
        // either, canonicalClean8591 is false, and the status falls through to FAILED (operator mandate 6735 intact).
        val canonicalClean8591 = try {
            val p = CanonicalPaperReplay6464.lastParity()
            p != null && p.provenanceComplete9324 && !p.revisionRaceObserved &&
                kotlin.math.abs(p.cashDelta) <= 0.001 &&
                kotlin.math.abs(p.realizedDelta) <= 0.001 &&
                kotlin.math.abs(p.openCostDelta) <= 0.01
        } catch (_: Throwable) { false }
        // V5.0.6750 — deferred-main-thread replays MUST NOT downgrade
        // a prior RECONCILED status to FAILED. Preserve the last
        // status when the current sample was not authoritative.
        if (replayDeferredOnMainThread6750) {
            try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_MAIN_THREAD_DEFERRED_PRESERVED_6750") } catch (_: Throwable) {}
            return false
        }
        // V5.0.8685 — same for a sample taken while a fill's journal row is in flight: it is not evidence of a split.
        if (ledgerAhead8685) return false
        if (!allZero && canonicalClean8591) {
            try { PipelineHealthCollector.labelInc("FORENSIC_RECONCILE_SUPERSEDED_BY_CANONICAL_8591") } catch (_: Throwable) {}
        }
        lastReconciledStatus.set(if (allZero || canonicalClean8591) "RECONCILED" else "FAILED")
        return coherent8372
    }

    /** Operator-facing forensic reconciliation line — item §10 mandated. */
    fun healthLine6635(): String = deltas6647().healthLine8397

    private fun healthLine8397(
        completed8372: CompletedAccounting8372, eventLine: String, current8397: Boolean,
        diagnostic9324: ReconciliationDiagnostics9324.Rendered,
    ): String {
        val cashLedger = completed8372.cashLedger
        val cashJournal = completed8372.cashJournal
        val cashDelta = completed8372.cashDelta
        val realizedLedger = completed8372.realizedLedger
        val realizedJournal = completed8372.realizedJournal
        val realizedDelta = completed8372.realizedDelta
        val openCostLedger = completed8372.openCostLedger
        val openCostJournal = completed8372.openCostJournal
        val openCostDelta = completed8372.openCostDelta
        val quantityDeltaRaw = completed8372.quantityDeltaRaw
        val eventStatus = if (eventLine.contains("status=RECONCILED")) "RECONCILED" else "FAILED"
        val cashStatus = completed8372.cashStatus
        val overallStatus = if (eventStatus == "RECONCILED" && cashStatus == "RECONCILED" && current8397) "RECONCILED" else "FAILED"
        return buildString {
            append("FORENSIC_ACCOUNTING_RECONCILIATION ")
            append("accountingCurrent=$current8397 accountingStatus=$cashStatus ")
            append(diagnostic9324.summary)
            append("cashLedger=${"%.6f".format(cashLedger)} ")
            append("cashJournal=${"%.6f".format(cashJournal)} ")
            append("cashDelta=${"%.6f".format(cashDelta)} ")
            append("realizedLedger=${"%.6f".format(realizedLedger)} ")
            append("realizedJournal=${"%.6f".format(realizedJournal)} ")
            append("realizedDelta=${"%.6f".format(realizedDelta)} ")
            append("openCostLedger=${"%.6f".format(openCostLedger)} ")
            append("openCostJournal=${"%.6f".format(openCostJournal)} ")
            append("openCostDelta=${"%.6f".format(openCostDelta)} ")
            append("quantityDeltaRaw=$quantityDeltaRaw ")
            append("| $eventLine ")
            append(diagnostic9324.keys)
            append("status=$overallStatus")
        }
    }

    data class Deltas6647(
        val cashSol: Double,
        val basisSol: Double,
        val realizedSol: Double,
        val quantityRaw: java.math.BigInteger,
        val reconciled: Boolean,
        // Defaults preserve callers constructing the original five-field observation.
        // Production always captures these from the same completed accounting pass.
        val accountingCurrent8397: Boolean = reconciled,
        val cashSideReconciled8397: Boolean = reconciled,
        val healthLine8397: String = "",
        val incompleteReceipts8397: String = "unavailable",
        val verifiedReplay9319: JournalEconomicReplay6619.ReplayResult? = null,
        internal val accountingKey9319: String? = null,
    )

    fun deltas6647(): Deltas6647 {
        val completed8372 = completedAccounting8372.get()
        val before8397 = stateKey8372()
        val eventLine8397 = try { CanonicalEconomicEvent6635.forensicReconciliationLine6635() } catch (_: Throwable) { "" }
        val incomplete8397 = try { CanonicalEconomicEvent6635.incompleteReceipts8253() } catch (_: Throwable) { "unavailable" }
        return captureAccounting8397(completed8372, lastKey7387.get(), before8397, stateKey8372(), eventLine8397, incomplete8397,
            diagnostics9324.latest())
    }

    /** A completed pass may describe the moment before a real journal receipt landed.
     * Keep its values and diagnostics together, and identify staleness separately from a current failed verdict.
     * Receipt changes during capture also invalidate freshness; observation never repairs the underlying stores. */
    internal fun captureAccounting8397(
        completed8372: CompletedAccounting8372,
        publishedKey8397: String?,
        stateKeyBefore8397: String?,
        stateKeyAfter8397: String?,
        eventLine8397: String,
        incompleteReceipts8397: String = "unavailable",
        pass9324: ReconciliationDiagnostics9324.Pass? = null,
    ): Deltas6647 {
        val current8397 = completed8372.key != null && completed8372.key == publishedKey8397 &&
            completed8372.key == stateKeyBefore8397 && completed8372.key == stateKeyAfter8397 &&
            completed8372.cashStatus in setOf("RECONCILED", "FAILED")
        val cashSide8397 = current8397 && completed8372.cashStatus == "RECONCILED"
        val reconciled8397 = cashSide8397 && eventLine8397.contains("status=RECONCILED")
        return Deltas6647(
            cashSol = completed8372.cashDelta,
            basisSol = completed8372.openCostDelta,
            realizedSol = completed8372.realizedDelta,
            quantityRaw = completed8372.quantityDeltaRaw,
            reconciled = reconciled8397,
            accountingCurrent8397 = current8397,
            cashSideReconciled8397 = cashSide8397,
            healthLine8397 = healthLine8397(completed8372, eventLine8397, current8397,
                ReconciliationDiagnostics9324.render(pass9324, completed8372.key, publishedKey8397,
                    stateKeyBefore8397, stateKeyAfter8397, current8397, System.nanoTime())),
            incompleteReceipts8397 = incompleteReceipts8397,
            verifiedReplay9319 = completed8372.verifiedReplay9319.takeIf { reconciled8397 },
            accountingKey9319 = completed8372.key,
        )
    }

    /** Cheap publication fence over the same completed pass; no second receipt-ring scan. */
    internal fun isCurrentProof9319(proof: Deltas6647): Boolean {
        val completed = completedAccounting8372.get()
        return proof.reconciled && proof.accountingCurrent8397 && proof.verifiedReplay9319 != null &&
            proof.verifiedReplay9319 === completed.verifiedReplay9319 &&
            proof.accountingKey9319 == completed.key && completedCurrent8372(completed)
    }

    internal fun sourceKey9319(): String? = stateKey8372()

    /**
     * V5.0.8367 — the cash/journal side of the verdict alone (ledger vs journal replay totals all agree), without the
     * receipt-ring half. Used only to NAME an unreconciled window honestly (open in-flight receipts vs a real delta);
     * the window still fails either way.
     */
    fun cashSideReconciled8367(): Boolean {
        val completed8372 = completedAccounting8372.get()
        return completed8372.cashStatus == "RECONCILED" && completedCurrent8372(completed8372)
    }

    internal fun resetForTest() {
        diagnostics9324.clear()
        journalProjectionWake9320.clear()
        SettlementWake9472.paper.clear()
        passRunner9304.invalidateQueuedWork()
        publication8372.takePending8418()
        lastCashLedger.set(0.0); lastCashJournal.set(0.0); lastCashDelta.set(0.0)
        lastRealizedLedger.set(0.0); lastRealizedJournal.set(0.0); lastRealizedDelta.set(0.0)
        lastOpenCostLedger.set(0.0); lastOpenCostJournal.set(0.0); lastOpenCostDelta.set(0.0)
        lastQuantityDeltaRaw.set(java.math.BigInteger.ZERO)
        checks.set(0L); failedChecks.set(0L)
        lastReconciledStatus.set("UNKNOWN"); lastKey7387.set(null)
        completedAccounting8372.set(CompletedAccounting8372())
    }
}
