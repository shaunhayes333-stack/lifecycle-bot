package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6635 §5 UNIFIED_ACCOUNT_SNAPSHOT.
 *
 * OPERATOR DIRECTIVE (verbatim):
 *   > "Delete the current 'HERO USES JOURNAL' workaround.
 *   >  Remove this architecture: action=hero_uses_journal_ledger_stays_for_execution.
 *   >  That masks the accounting fault.
 *   >  UI must receive one reconciled AccountSnapshot generated only
 *   >  after: ledger == journal == canonical positions.
 *   >  The UI is a renderer only.
 *   >  MainActivity, MemeTrader screen, Crypto Universe screen,
 *   >  Markets screen must all render the same AccountSnapshot for
 *   >  the same trading account/mode.
 *   >  No screen may recalculate balance locally."
 *
 * DESIGN
 * ──────
 * `UnifiedAccountSnapshot6635.read(mode, surface)` is the ONLY
 * function the UI is allowed to call.  It:
 *   1. Runs `ForensicReconciliation6635.reconcile6635()`
 *   2. Reads canonical event registry + ledger + journal + positions
 *   3. Returns an immutable `Snapshot` with two possible statuses:
 *      RECONCILED — the four stores agree; safe to render
 *      FAILED     — a delta exists; UI renders values BUT is REQUIRED
 *                    to display the FORENSIC_ACCOUNTING banner
 *   4. Emits `HERO_UNIFIED_SNAPSHOT_READ_6635` per surface
 *
 * The status is authoritative — no screen may promote a FAILED
 * snapshot to RECONCILED via local computation.
 *
 * NOTE: This is the ONE place `PaperEconomicSnapshot6629` was already
 * wired to.  6635 adds the reconciliation gate + the operator-mandated
 * FORENSIC banner semantics on top; existing 6629 callers can be
 * migrated one-by-one to 6635 without changing rendering behaviour.
 *
 * V5.0.6678 — READ PATH PURITY.
 * Account/UI reads are observational only. They must never schedule or execute
 * journal projection, canonical position mutation, refunds, or migration work.
 * Repair/migration belongs at controlled bootstrap boundaries where one writer
 * owns the economic transaction and stop/start cannot be starved by read churn.
 */
object UnifiedAccountSnapshot6635 {

    enum class Status { RECONCILED, FAILED, WARMUP }

    data class Snapshot(
        val mode: String,           // "paper" or "live"
        val cashSol: Double,
        val equitySol: Double,
        val realizedPnlSol: Double,
        val unrealizedPnlSol: Double,
        val openPositionsCount: Int,
        val status: Status,
        val forensicLine: String,
        val readAtMs: Long,
        val openMarketValueSol: Double = 0.0,
        val accountAvailable: Boolean = true,
        val authoritativePrices: Boolean = true,
    )

    private val reads = AtomicLong(0L)
    private val lastRead = AtomicReference(
        Snapshot(
            mode = "paper", cashSol = 0.0, equitySol = 0.0,
            realizedPnlSol = 0.0, unrealizedPnlSol = 0.0,
            openPositionsCount = 0, status = Status.WARMUP,
            forensicLine = "", readAtMs = 0L,
        )
    )
    private val lastReconciled = java.util.concurrent.ConcurrentHashMap<String, Snapshot>()

    /**
     * V5.0.7302 §A_BALANCE_READ_RAN_A_FULL_RECONCILIATION_ON_THE_UI_THREAD.
     * 5.0.7301's ANR sampler caught UnifiedAccountSnapshot6635.read as the top
     * main-thread blocker (42 of the samples): nine UI surfaces read it while
     * rendering, and every read ran ForensicReconciliation6635.reconcile6635()
     * inline. The reconciliation is observe-and-report only (read-path purity,
     * below), so it now runs at most every [RECONCILE_EVERY_MS_7302], and a
     * call from the main thread hands it to a background thread instead of
     * running it there. The snapshot values themselves are unchanged.
     */
    // V5.0.7387 — 30s (was 5s): a whole-ledger reconcile per UI read contended with
    // startup; the 30s independent scheduler and mutation hooks keep it current.
    private const val RECONCILE_EVERY_MS_7302 = 30_000L
    private val lastReconcileMs7302 = java.util.concurrent.atomic.AtomicLong(0L)
    private val reconcileInFlight7302 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun reconcileThrottled7302() {
        val now = System.currentTimeMillis()
        if (now - lastReconcileMs7302.get() < RECONCILE_EVERY_MS_7302) return
        // V5.0.8559 — never inline: a bot-loop read used to run the full reconcile inside this @Synchronized read, and the main
        // thread's balance reads (MainActivity updateUi) waited behind it once paper trades moved the state key every cycle.
        if (!reconcileInFlight7302.compareAndSet(false, true)) return
        lastReconcileMs7302.set(now)
        try {
            Thread({
                try { ForensicReconciliation6635.reconcile6635() } catch (_: Throwable) {}
                finally { reconcileInFlight7302.set(false) }
            }, "reconcile-6635").apply { isDaemon = true }.start()
        } catch (_: Throwable) { reconcileInFlight7302.set(false) }
    }

    /*
     * V5.0.9126 §THE_BALANCE_READ_NEVER_SCANS_UNDER_ITS_LOCK — CI runtime smoke on 5.0.9125 (30 Nov): ANR in MainActivity.updateUi,
     * the main thread "waiting to lock" this object while the bot loop held it inside read() computing
     * ForensicReconciliation6635.healthLine6635 -> deltas6647 -> CanonicalEconomicEvent6635.incompleteReceipts8253 (a scan of
     * every receipt). 8559 moved the reconcile itself off this lock; the health line stayed inline. It is now served from a
     * cache refreshed on its own thread at most every [HEALTH_REFRESH_MS_9126]; read() only reads the cached line (empty
     * until the first refresh finishes, which reads as WARMUP, as before the first reconcile).
     */
    internal const val HEALTH_REFRESH_MS_9126 = 3_000L
    @Volatile private var healthLine9126: String = ""
    private val healthAtMs9126 = java.util.concurrent.atomic.AtomicLong(0L)
    private val healthInFlight9126 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun healthLine9126(nowMs: Long = System.currentTimeMillis()): String {
        if (nowMs - healthAtMs9126.get() >= HEALTH_REFRESH_MS_9126 && healthInFlight9126.compareAndSet(false, true)) {
            try {
                Thread({
                    try { healthLine9126 = ForensicReconciliation6635.healthLine6635(); healthAtMs9126.set(System.currentTimeMillis()) } catch (_: Throwable) {}
                    finally { healthInFlight9126.set(false) }
                }, "health-6635-9126").apply { isDaemon = true }.start()
            } catch (_: Throwable) { healthInFlight9126.set(false) }
        }
        return healthLine9126
    }

    /** The event sub-line has its own status; only the producer's final token is the account verdict. */
    internal fun statusFromHealthLine9332(forensicLine: String): Status =
        when (forensicLine.trimEnd().substringAfterLast(' ')) {
            "status=RECONCILED" -> Status.RECONCILED
            "status=FAILED" -> Status.FAILED
            else -> Status.WARMUP
        }

    @Synchronized
    fun read(surface: String, mode: String = "paper"): Snapshot {
        reads.incrementAndGet()
        try { PipelineHealthCollector.labelInc("HERO_UNIFIED_SNAPSHOT_READ_6635") } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("HERO_UNIFIED_SNAPSHOT_READ_${surface.uppercase()}_6635") } catch (_: Throwable) {}

        // Read-path purity: reconciliation may observe and report deltas, but
        // this UI-facing method must never repair, project, refund, or mutate
        // canonical economic state as a side effect of rendering a balance.
        reconcileThrottled7302()

        val capital = try { PaperCapitalAuthority6577.snapshot() } catch (_: Throwable) { null }
        val markAuthority = try { CanonicalCapitalAuthority6450.snapshot() } catch (_: Throwable) { null }
        val cashLedger = capital?.availableCashSol ?: 0.0
        val realized = capital?.realizedPnlSol ?: 0.0
        val openCost = capital?.openMarketValueSol ?: 0.0
        val openPositions = try { CanonicalPositionAuthority6441.openPositions().count { it.mode == mode } } catch (_: Throwable) { 0 }
        // Ledger currently carries cost-basis equity. Market marks remain
        // diagnostic until they are captured in the same immutable account
        // transaction; never splice a second-time snapshot into this read.
        val unrealized = 0.0
        // V5.0.7294 — the paper treasury is owned capital held outside cash.
        val equity = cashLedger + openCost + unrealized + (capital?.let {
            it.totalEquitySol - it.availableCashSol - it.openMarketValueSol
        }?.coerceAtLeast(0.0) ?: 0.0)

        val forensicLine = healthLine9126()   // V5.0.9126 — never computed under this lock (see [healthLine9126])
        val status = statusFromHealthLine9332(forensicLine)
        val snap = Snapshot(
            mode = mode, cashSol = cashLedger, equitySol = equity,
            realizedPnlSol = realized, unrealizedPnlSol = unrealized,
            openPositionsCount = openPositions, status = status,
            forensicLine = forensicLine, readAtMs = System.currentTimeMillis(),
            openMarketValueSol = openCost,
            accountAvailable = status == Status.RECONCILED,
            authoritativePrices = status == Status.RECONCILED &&
                (markAuthority?.fallbackMarkMints ?: Int.MAX_VALUE) == 0 &&
                (markAuthority?.staleMarkMints ?: Int.MAX_VALUE) == 0,
        )
        if (status == Status.RECONCILED) {
            lastReconciled[mode] = snap
            lastRead.set(snap)
            return snap
        }
        // V5.0.7392 §THE_LEDGER_IS_THE_BALANCE_RECONCILIATION_IS_A_BADGE.
        //
        // Operator, again: Markets "ACCOUNTING ERROR", Crypto "ACCOUNT
        // UNAVAILABLE" while Main showed $11.1K from the same account. Every
        // start (reconciler WARMUP) and every failed audit pass with no earlier
        // reconciled copy fell through to cash=0 + accountAvailable=false,
        // although this read already holds the ledger's own cash above. Each
        // earlier fix patched one screen; this is the one source they all read.
        // 6650's rule, applied here: the LEDGER figures render; the reconcile
        // status travels with them (status/forensicLine) as a badge. Consumers
        // that must act only on a reconciled account (growth milestones, desk
        // performance) already check status == RECONCILED and are unchanged.
        // Same initialisation bar as the Main hero (HeroAccountSnapshot7045): an
        // uninitialised ledger is "not yet known", never a $0 account.
        val ledgerInitialized7392 = markAuthority?.startingCashSol?.let { it.isFinite() && it > 0.0 } == true
        if (capital != null && ledgerInitialized7392 && cashLedger.isFinite() && equity.isFinite()) {
            try { PipelineHealthCollector.labelInc("HERO_LEDGER_RENDERED_RECONCILE_${status.name}_7392") } catch (_: Throwable) {}
            val ledgerSnap = Snapshot(
                mode = mode, cashSol = cashLedger, equitySol = equity,
                realizedPnlSol = realized, unrealizedPnlSol = unrealized,
                openPositionsCount = openPositions, status = status,
                forensicLine = "$forensicLine accountAction=LEDGER_RENDER_RECONCILE_PENDING_7392",
                readAtMs = System.currentTimeMillis(),
                openMarketValueSol = openCost,
                accountAvailable = true,
                authoritativePrices = false,
            )
            lastRead.set(ledgerSnap)
            return ledgerSnap
        }
        val retained = lastReconciled[mode]?.copy(
            status = Status.FAILED,
            forensicLine = "$forensicLine accountAction=RETAIN_LAST_RECONCILED",
            readAtMs = System.currentTimeMillis(),
            accountAvailable = true,
        ) ?: Snapshot(
            mode = mode, cashSol = 0.0, equitySol = 0.0,
            realizedPnlSol = 0.0, unrealizedPnlSol = 0.0,
            openPositionsCount = openPositions, status = Status.FAILED,
            forensicLine = "$forensicLine ACCOUNT_UNAVAILABLE",
            readAtMs = System.currentTimeMillis(), openMarketValueSol = 0.0,
            accountAvailable = false, authoritativePrices = false,
        )
        lastRead.set(retained)
        return retained
    }

    fun lastSnapshot(): Snapshot = lastRead.get()

    fun statusLine6635(): String = "reads=${reads.get()} lastStatus=${lastRead.get().status}"

    internal fun resetForTest() {
        reads.set(0L)
        lastReconciled.clear()
        lastRead.set(Snapshot("paper", 0.0, 0.0, 0.0, 0.0, 0, Status.WARMUP, "", 0L))
    }
}
