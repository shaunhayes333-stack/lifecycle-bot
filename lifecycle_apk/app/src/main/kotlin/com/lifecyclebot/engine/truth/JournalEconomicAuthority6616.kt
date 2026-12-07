package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR.
 *
 * OPERATOR DIRECTIVE (verbatim, Feb 2026):
 *
 *   "AATE 5.0.6616 — JOURNAL → BALANCE → HERO SINGLE-AUTHORITY REPAIR.
 *    The durable trade journal is the economic source of truth for
 *    paper mode. There must be exactly one derivation chain:
 *
 *      Durable Trade Journal / economic journal
 *        ↓
 *      Journal economic replay
 *        ↓
 *      Canonical Paper Economic Snapshot
 *        ↓
 *      HeroSnapshotAuthority
 *        ↓
 *      Main/Meme, Markets, Crypto Universe screens
 *
 *    All three heroes must satisfy:
 *      MEME.cash == MARKETS.cash == CRYPTO.cash
 *      MEME.rev  == MARKETS.rev  == CRYPTO.rev
 *    within the same canonical snapshot revision."
 *
 * FORENSIC EVIDENCE (5.0.6616 dump):
 *   PAPER_UI_CASH_DIVERGENCE_6577      = 3
 *   PAPER_CLOSE_UNJOURNALED_LEAK_6581  = 30
 *   Canonical:  cash = 36.3987 SOL, openMV = 29.0573, equity = 65.4560 SOL
 *
 * DESIGN
 * ──────
 * JournalEconomicAuthority6616 is the SINGLE facade every hero binder
 * (MainActivity, MultiAssetActivity, CryptoAltActivity) consumes.
 *
 *   1. Ledger mutation callbacks advance the economic revision immediately
 *      and request the existing coalesced projection worker. The worker
 *      publishes the exact journal replay verified by a current completed
 *      forensic pass. Revision advancement and snapshot replacement share
 *      one CAS, so an older projection cannot commit across a newer mutation.
 *
 *   2. `currentSnapshot()` returns the last published snapshot. Cache
 *      hit is O(1). Incomplete, stale or failed proof retains the prior value;
 *      no aggregation or repair runs on the reader's thread.
 *
 *   3. `probeHeroBinding(surface, displayedCash, displayedEquity)` is
 *      the invariant check that every hero binder MUST call after
 *      publishing its TextView values. Delta > 0.001 SOL emits
 *      HERO_JOURNAL_PARITY_FAIL_6616; match emits HERO_JOURNAL_PARITY_OK_6616.
 *
 *   4. `recordHeroRender(screen, revision, cashSol, equitySol)` logs
 *      HERO_BALANCE_RENDER_6616 so the operator can grep for all three
 *      heroes rendering the same revision.
 *
 * UiSnapshotAuthority6496 is UNCHANGED — it caches the open position
 * LIST for the row list; it never publishes cash/equity. The two
 * authorities are role-separated (positions vs economics) and must
 * NEVER independently compute a paper balance.
 *
 * PAPER-ONLY. Live mode continues to be wallet/finality authoritative
 * via WalletManager — this authority is inactive in live mode.
 */
object JournalEconomicAuthority6616 {

    data class CanonicalEconomicSnapshot(
        val revision: Long,
        val mode: String,
        val cashSol: Double,
        val reservedSol: Double,
        val openMarketValueSol: Double,
        val unrealizedPnlSol: Double,
        val realizedPnlSol: Double,
        val feesSol: Double,
        val equitySol: Double,
        val startingCashSol: Double,
        val emittedAtMs: Long,
        val source: String = "TRADE_JOURNAL",
        val journalRevision9319: Long = -1L,
        internal val publicationOrder9319: Long = 0L,
    )

    private data class EconomicPublication9319(
        val revision: Long = 0L,
        val snapshot: CanonicalEconomicSnapshot? = null,
    )
    private val cached = AtomicReference(EconomicPublication9319())
    private val publicationOrder9319 = AtomicLong(0L)
    private val parityOk = AtomicLong(0L)
    private val parityFail = AtomicLong(0L)
    private val heroRenders = AtomicLong(0L)
    private val mutationsObserved = AtomicLong(0L)
    private val snapshotWorker8077 = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "AATE-JournalSnapshot-8077").apply { isDaemon = true }
    }
    private val snapshotWork8077 = CoalescedJournalWork8077(
        schedule = { snapshotWorker8077.schedule(it, 250L, java.util.concurrent.TimeUnit.MILLISECONDS) },
        publish = { publishMutation8077(it, revision()) },
    )

    /** The revision and cached display share one CAS; no store call runs inside a new lock. */
    internal fun advanceEconomicRevision9319(): Long {
        while (true) {
            val before = cached.get()
            val after = before.copy(revision = before.revision + 1L)
            if (cached.compareAndSet(before, after)) return after.revision
        }
    }

    /** Durability receipts stay synchronous; their expensive display replay is coalesced. */
    fun notifyEconomicMutationAsync8077(kind: String) {
        mutationsObserved.incrementAndGet()
        advanceEconomicRevision9319()
        snapshotWork8077.request(kind)
    }

    /** Complete the read-only projection after the journal receipt lands. The ledger already counted the mutation. */
    fun refreshAfterDurableJournal() {
        snapshotWork8077.request("JOURNAL_DURABLE")
    }

    /** Completion wakes only a projector that actually waited for the existing forensic owner. */
    internal fun refreshAfterReconciliation9320() {
        snapshotWork8077.request("FORENSIC_COMPLETED_9320")
    }

    /**
     * Synchronous projection entry point. Ledger callbacks use the asynchronous
     * variant to keep replay outside their monitor. Both advance the same
     * monotonic economic revision; a published value also names its journal revision.
     */
    fun notifyEconomicMutation(kind: String) {
        mutationsObserved.incrementAndGet()
        val rev = advanceEconomicRevision9319()
        publishMutation8077(kind, rev)
    }

    private fun publishMutation8077(kind: String, rev: Long) {
        // The coalesced pass remains off the ledger lock; never run this sweep inline.
        if (kind != "STRANDED_8924") try { PaperAccountLedger6430.requestSweep8926() } catch (_: Throwable) {}
        publish9319(kind, rev, "TRADE_JOURNAL_REPLAY_6619")
    }

    /** External reads of the existing projection pass, shared by production and deterministic owner tests. */
    internal interface PublicationSource9319 {
        fun replay(): JournalEconomicReplay6619.ReplayResult?
        fun reconcile(replay: JournalEconomicReplay6619.ReplayResult?)
        fun proof(): ForensicReconciliation6635.Deltas6647?
        fun isCurrent(proof: ForensicReconciliation6635.Deltas6647): Boolean
        fun sourceKey(): String?
        fun treasurySol(): Double
        fun requestContinuation(kind: String)
        fun awaitActiveReconciliation(): Boolean = false
    }

    private object ProductionSource9319 : PublicationSource9319 {
        override fun replay() = JournalEconomicReplay6619.replay()
        override fun reconcile(replay: JournalEconomicReplay6619.ReplayResult?) {
            ForensicReconciliation6635.reconcile6635(replay)
        }
        override fun proof() = ForensicReconciliation6635.deltas6647()
        override fun isCurrent(proof: ForensicReconciliation6635.Deltas6647) =
            ForensicReconciliation6635.isCurrentProof9319(proof)
        override fun sourceKey() = ForensicReconciliation6635.sourceKey9319()
        override fun treasurySol() = PaperAccountLedger6430.snapshotAtomic6643().treasurySol
        override fun requestContinuation(kind: String) { snapshotWork8077.request(kind) }
        override fun awaitActiveReconciliation() = ForensicReconciliation6635.awaitCurrentPassForJournal9320()
    }

    /** Publish only the immutable replay actually verified by the completed forensic pass.
     * A refresh may replace the input even at the same journal revision (bankroll/quarantine scope).
     * Failed or unknown proof never supplies a balance, and an older completion cannot replace a newer one. */
    internal fun publish9319(
        kind: String,
        rev: Long,
        source: String,
        inputs: PublicationSource9319 = ProductionSource9319,
    ): Boolean {
        val order = publicationOrder9319.incrementAndGet()
        val before = try { inputs.sourceKey() } catch (_: Throwable) { null }
        val original = try { inputs.replay() } catch (_: Throwable) { null }
        try { inputs.reconcile(original) } catch (_: Throwable) {}
        val proof = try { inputs.proof() } catch (_: Throwable) { null }
        val replay = proof?.verifiedReplay9319

        fun retain(): Boolean {
            // A real revision movement owes a fresh projection. An unchanged failed/incomplete
            // replay does not schedule itself, so this is not an accounting-error polling loop.
            val after = try { inputs.sourceKey() } catch (_: Throwable) { null }
            val journalAfter = after?.substringBefore('|')?.toLongOrNull()
            val moved = revision() != rev ||
                (before != null && after != null && before != after) ||
                (original != null && original.journalRevision8358 >= 0L && journalAfter != null &&
                    journalAfter > original.journalRevision8358)
            if (moved) try { inputs.requestContinuation("SUPERSEDED_9319") } catch (_: Throwable) {}
            else if (original != null && proof?.accountingCurrent8397 != true) {
                // A competing pass can own this exact source key. Waiting for its completion avoids both a lost
                // publication and a timer polling loop. If it finished before registration, verify its new proof once.
                val waiting = try { inputs.awaitActiveReconciliation() } catch (_: Throwable) { false }
                if (!waiting) {
                    val completed = try { inputs.proof() } catch (_: Throwable) { null }
                    if (completed?.reconciled == true && completed.accountingCurrent8397 &&
                        completed.verifiedReplay9319 != null &&
                        try { inputs.isCurrent(completed) } catch (_: Throwable) { false }
                    ) try { inputs.requestContinuation("RECONCILED_9320") } catch (_: Throwable) {}
                }
            }
            try {
                PipelineHealthCollector.labelInc("JOURNAL_ECONOMIC_PUBLISH_BLOCKED_FAILED_REPLAY_6647")
                ForensicLogger.lifecycle("JOURNAL_ECONOMIC_PUBLISH_BLOCKED_FAILED_REPLAY_6647",
                    "kind=$kind replayOk=${replay?.totalsComplete6899 == true} globallyReconciled=${proof?.reconciled == true} " +
                        "failures=${replay?.invariantFailures?.take(3)} action=retain_last_reconciled")
            } catch (_: Throwable) {}
            return false
        }

        // Preserve the failed-read and complete-economics requirements, and require a real
        // current receipt/accounting proof, not a default five-field Deltas observation.
        if (original == null || proof == null || !proof.reconciled || !proof.accountingCurrent8397 ||
            !proof.cashSideReconciled8397 || replay == null || !replay.totalsComplete6899 ||
            replay.journalRevision8358 < 0L || proof.accountingKey9319 == null ||
            replay.journalRevision8358 != proof.accountingKey9319.substringBefore('|').toLongOrNull() ||
            !replay.cashSol.isFinite() || !replay.openCostBasisSol.isFinite() ||
            !replay.realizedPnlSol.isFinite() || !replay.feesSol.isFinite() ||
            !replay.equitySol.isFinite() || !replay.startingCashSol.isFinite()
        ) return retain()
        val treasury = try { inputs.treasurySol() } catch (_: Throwable) { return retain() }
        if (!treasury.isFinite() || treasury < 0.0) return retain()
        val next = CanonicalEconomicSnapshot(
            revision = rev,
            mode = "paper",
            cashSol = (replay.cashSol - treasury).coerceAtLeast(0.0),
            reservedSol = 0.0,
            openMarketValueSol = replay.openCostBasisSol,
            unrealizedPnlSol = 0.0,
            realizedPnlSol = replay.realizedPnlSol,
            feesSol = replay.feesSol,
            equitySol = replay.equitySol,
            startingCashSol = replay.startingCashSol,
            emittedAtMs = System.currentTimeMillis(),
            source = source.ifBlank { "TRADE_JOURNAL_REPLAY_6619" },
            journalRevision9319 = replay.journalRevision8358,
            publicationOrder9319 = order,
        )
        while (true) {
            val beforeCommit = cached.get()
            val previous = beforeCommit.snapshot
            if (previous != null && (previous.revision > rev ||
                    previous.journalRevision9319 > replay.journalRevision8358)) return false
            // Starting earlier does not prove that this work's data is older: its reconciliation
            // may have reached a newer durable revision. Preserve that proven continuation.
            if (previous != null && previous.publicationOrder9319 > order) return retain()
            // These reads acquire no publication lock. Ledger mutation callbacks remain short,
            // and a treasury move cannot be relabelled with the revision captured before it.
            if (beforeCommit.revision != rev ||
                try { !inputs.isCurrent(proof) } catch (_: Throwable) { true }
            ) return retain()
            if (cached.compareAndSet(beforeCommit, beforeCommit.copy(snapshot = next))) break
        }
        try {
            if (kind == "FORCE_PUBLISH_9319") PipelineHealthCollector.labelInc("JOURNAL_ECONOMIC_SNAPSHOT_FORCE_PUBLISH_6616")
            else {
                PipelineHealthCollector.labelInc("JOURNAL_ECONOMIC_SNAPSHOT_PUBLISHED_6616")
                PipelineHealthCollector.labelInc("JOURNAL_ECONOMIC_MUTATION_${kind.uppercase()}_6616")
            }
        } catch (_: Throwable) {}
        return true
    }

    /**
     * The current authoritative economic snapshot for paper mode.
     * Returns null before the first mutation has been observed —
     * the caller must render "Restoring account…" rather than a
     * fabricated balance.
     */
    fun currentSnapshot(): CanonicalEconomicSnapshot? = cached.get().snapshot

    /**
     * Force a snapshot rebuild without incrementing the revision.
     * Used at startup after journal replay to publish the initial
     * economic state without pretending a mutation just happened.
     */
    fun forcePublish(source: String) {
        publish9319("FORCE_PUBLISH_9319", revision(), source)
    }

    /**
     * Hero-binding invariant probe. Every hero surface (MainActivity,
     * MultiAssetActivity, CryptoAltActivity) MUST call this after
     * publishing its TextView so divergences are counted at their
     * causal origin, not merely eventually reconciled by a rebuilder.
     *
     * displayedCash is the RAW SOL number the surface believes is
     * spendable cash (BigDecimal-accurate, not the formatted string).
     * displayedEquity is optional (< 0 = surface does not show equity).
     */
    fun probeHeroBinding(
        surface: String,
        displayedCashSol: Double,
        displayedEquitySol: Double = -1.0,
        toleranceSol: Double = 0.001,
    ): Boolean {
        val journalSnap = cached.get().snapshot ?: return false
        // Hero surfaces render UnifiedAccountSnapshot6635, including its
        // retained last-reconciled value during an in-flight transaction.
        // Probe that same immutable snapshot; comparing it with an older,
        // independently cached journal facade manufactured false parity alarms.
        val unified = UnifiedAccountSnapshot6635.lastSnapshot()
        val snapCash = unified.cashSol.takeIf { unified.readAtMs > 0L } ?: journalSnap.cashSol
        val snapEquity = unified.equitySol.takeIf { unified.readAtMs > 0L } ?: journalSnap.equitySol
        val snapRevision = journalSnap.revision
        return probeCaptured8091(surface, displayedCashSol, displayedEquitySol,
            snapCash, snapEquity, snapRevision, toleranceSol)
    }

    /** Render probes compare one captured account, never two racing cache revisions.
     * Ledger/journal reconciliation remains the independent accounting check. */
    fun probeHeroBinding(surface: String, displayedCashSol: Double, account: HeroAccountSnapshot7045.Account): Boolean =
        probeHeroBinding(surface, displayedCashSol, -1.0, account)

    fun probeHeroBinding(surface: String, displayedCashSol: Double, displayedEquitySol: Double,
        account: HeroAccountSnapshot7045.Account): Boolean =
        probeCaptured8091(surface, displayedCashSol, displayedEquitySol,
            account.cashSol, account.totalEquitySol, account.revision, 0.001)

    fun probeHeroBinding(surface: String, displayedCashSol: Double, displayedEquitySol: Double,
        account: UnifiedAccountSnapshot6635.Snapshot): Boolean =
        probeCaptured8091(surface, displayedCashSol, displayedEquitySol,
            account.cashSol, account.equitySol, account.readAtMs, 0.001)

    private fun probeCaptured8091(surface: String, displayedCashSol: Double, displayedEquitySol: Double,
        snapCash: Double, snapEquity: Double, snapRevision: Long, toleranceSol: Double): Boolean {
        val cashDelta = kotlin.math.abs(displayedCashSol - snapCash)
        val equityDelta = if (displayedEquitySol >= 0.0)
            kotlin.math.abs(displayedEquitySol - snapEquity) else 0.0
        val cashOk = cashDelta <= toleranceSol
        val equityOk = equityDelta <= toleranceSol
        val ok = cashOk && equityOk
        if (ok) {
            parityOk.incrementAndGet()
            try { PipelineHealthCollector.labelInc("HERO_JOURNAL_PARITY_OK_6616") } catch (_: Throwable) {}
        } else {
            parityFail.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("HERO_JOURNAL_PARITY_FAIL_6616")
                PipelineHealthCollector.labelInc("HERO_JOURNAL_PARITY_FAIL_${surface.uppercase()}_6616")
                ForensicLogger.lifecycle(
                    "HERO_JOURNAL_PARITY_FAIL_6616",
                    "screen=$surface rev=$snapRevision " +
                        "heroCash=${"%.6f".format(displayedCashSol)} " +
                        "journalCash=${"%.6f".format(snapCash)} " +
                        "cashDelta=${"%.6f".format(cashDelta)} " +
                        "heroEquity=${"%.6f".format(displayedEquitySol)} " +
                        "journalEquity=${"%.6f".format(snapEquity)} " +
                        "equityDelta=${"%.6f".format(equityDelta)}"
                )
            } catch (_: Throwable) {}
        }
        return ok
    }

    /**
     * HERO_BALANCE_RENDER_6616 — every hero surface emits one line per
     * render tick so the operator can grep three lines with matching
     * revision, cash, equity across MEME / MARKETS / CRYPTO.
     */
    fun recordHeroRender(screen: String, cashSol: Double, equitySol: Double) {
        heroRenders.incrementAndGet()
        val snap = cached.get().snapshot
        try {
            PipelineHealthCollector.labelInc("HERO_BALANCE_RENDER_6616")
            PipelineHealthCollector.labelInc("HERO_BALANCE_RENDER_${screen.uppercase()}_6616")
            ForensicLogger.lifecycle(
                "HERO_BALANCE_RENDER_6616",
                "screen=$screen rev=${snap?.revision ?: -1L} " +
                    "cash=${"%.6f".format(cashSol)} " +
                    "equity=${"%.6f".format(equitySol)} " +
                    "source=${snap?.source ?: "NONE"}"
            )
        } catch (_: Throwable) {}
    }

    fun revision(): Long = cached.get().revision

    fun statusLine(): String {
        val s = cached.get().snapshot
        return "rev=${revision()} mutations=${mutationsObserved.get()} " +
            "renders=${heroRenders.get()} parityOk=${parityOk.get()} parityFail=${parityFail.get()} " +
            (if (s != null)
                "cash=${"%.4f".format(s.cashSol)} equity=${"%.4f".format(s.equitySol)} " +
                    "realized=${"%.4f".format(s.realizedPnlSol)} source=${s.source}"
             else "snapshot=empty")
    }

    internal fun resetForTest() {
        cached.set(EconomicPublication9319())
        parityOk.set(0L); parityFail.set(0L); heroRenders.set(0L); mutationsObserved.set(0L)
    }
}
