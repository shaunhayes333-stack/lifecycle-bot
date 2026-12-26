package com.lifecyclebot.engine.truth

/** Build/runtime acceptance contract for the mandatory 120-second paper tape. */
object ExecutionSpineAcceptance6647 {
    const val MIN_WINDOW_MS = 120_000L

    data class Observation(
        val durationMs: Long,
        val safety: Long,
        val v3: Long,
        val bgSplitRuntimeIntakeZombie: Long,
        val configuredWorkers: Int,
        val currentWorkerHeartbeats: Int,
        val phantomSizedOnly: Long,
        val sizePending: Long,
        val fdgAllowWithoutIntent: Long,
        val dispatches: Long,
        val immutableIntentsForDispatches: Long,
        val terminalResultsForDispatches: Long,
        // V5.0.7803 — additive causal Crypto fields. Defaults preserve the
        // long-standing Observation source contract for older named test/witness
        // constructors; production capture always supplies real values.
        val cryptoDispatches: Long = 0L,
        val cryptoDispatchedPending: Long = 0L,
        val cryptoTerminalResults: Long = 0L,
        val cryptoOpenConfirmed: Long,
        val maxExitStartDelayCycles: Long,
        val exitStart: Long,
        val exitDone: Long,
        val canonicalOpen: Long,
        val exitEvaluations: Long,
        val supervisorForcedLeaseReleases: Long,
        val cashDeltaSol: Double,
        val basisDeltaSol: Double,
        val realizedDeltaSol: Double,
        val quantityDeltaRaw: java.math.BigInteger,
        val heroJournalParityFail: Long,
        val invalidGrowthOrLearningUpdates: Long,
        // V5.0.8367 — set only when the reconciler's verdict is false and the receipt ring holds nothing but OPEN
        // receipts; carries the raw deltas so the naming rule can prove every one of them is zero.
        val inFlightOnly8367: InFlightOnly8367? = null,
    )

    // ── V5.0.8367 §OPEN_IN_FLIGHT_RECEIPTS — name the real reason, still FAIL ──
    // 5.0.8360 smoke: every delta 0.000000, journal == ledger, but two STOCK paper BUY receipts were still OPEN waiting
    // for their durable journal row, and the window printed CASH_DELTA|BASIS_DELTA|REALIZED_DELTA|QUANTITY_DELTA. The
    // unreconciled sentinel (NaN / ONE) stays and the window still fails; only its name now says what is unfinished.
    const val OPEN_IN_FLIGHT_RECEIPTS_8367 = "OPEN_IN_FLIGHT_RECEIPTS_8367"

    data class InFlightOnly8367(
        val n: Int,
        val kinds: String,
        val oldestMs: Long,
        val cashSideReconciled: Boolean,
        val rawCashDeltaSol: Double,
        val rawBasisDeltaSol: Double,
        val rawRealizedDeltaSol: Double,
        val rawQuantityDeltaRaw: java.math.BigInteger,
    )

    fun isOpenInFlightFailure8367(name: String): Boolean = name.startsWith(OPEN_IN_FLIGHT_RECEIPTS_8367)

    private fun openInFlightName8367(n: Int, kinds: String, oldestMs: Long): String =
        "$OPEN_IN_FLIGHT_RECEIPTS_8367 n=$n kinds=${kinds.ifBlank { "-" }.replace(' ', '_')} oldestMs=$oldestMs"

    /**
     * Pure (V5.0.8367): the conservation failures. Each delta is named exactly as before; when ALL the names come only
     * from the unreconciled sentinel — the cash side reconciled, every raw delta within tolerance, quantity 0, and the
     * only unfinished receipts OPEN — the four names are replaced by one OPEN_IN_FLIGHT_RECEIPTS_8367 failure. A real
     * delta keeps its own delta names. Never empty when [named] is not: this renames a failure, it never passes one.
     */
    fun conservationFailures8367(
        cashDeltaSol: Double,
        basisDeltaSol: Double,
        realizedDeltaSol: Double,
        quantityDeltaRaw: java.math.BigInteger,
        inFlight: InFlightOnly8367?,
    ): List<String> {
        val tol = ForensicReconciliation6635.DELTA_TOLERANCE_SOL
        val named = ArrayList<String>(4)
        if (!cashDeltaSol.isFinite() || kotlin.math.abs(cashDeltaSol) > tol) named.add("CASH_DELTA")
        if (!basisDeltaSol.isFinite() || kotlin.math.abs(basisDeltaSol) > tol) named.add("BASIS_DELTA")
        if (!realizedDeltaSol.isFinite() || kotlin.math.abs(realizedDeltaSol) > tol) named.add("REALIZED_DELTA")
        if (quantityDeltaRaw != java.math.BigInteger.ZERO) named.add("QUANTITY_DELTA")
        if (named.isEmpty() || inFlight == null || inFlight.n <= 0 || !inFlight.cashSideReconciled) return named
        val rawZero = inFlight.rawCashDeltaSol.isFinite() && kotlin.math.abs(inFlight.rawCashDeltaSol) <= tol &&
            inFlight.rawBasisDeltaSol.isFinite() && kotlin.math.abs(inFlight.rawBasisDeltaSol) <= tol &&
            inFlight.rawRealizedDeltaSol.isFinite() && kotlin.math.abs(inFlight.rawRealizedDeltaSol) <= tol &&
            inFlight.rawQuantityDeltaRaw.signum() == 0
        if (!rawZero) return named
        return listOf(openInFlightName8367(inFlight.n, inFlight.kinds, inFlight.oldestMs))
    }

    data class Result(val failures: List<String>) { val passed: Boolean get() = failures.isEmpty() }

    fun evaluate(o: Observation): Result {
        val f = mutableListOf<String>()
        if (o.durationMs < MIN_WINDOW_MS) f += "WINDOW_LT_120_SECONDS"
        if (o.safety <= 0L) f += "SAFETY_ZERO"
        if (o.v3 <= 0L) f += "V3_ZERO"
        if (o.bgSplitRuntimeIntakeZombie != 0L) f += "BG_SPLIT_RUNTIME_INTAKE_ZOMBIE"
        if (o.configuredWorkers <= 0 || o.currentWorkerHeartbeats != o.configuredWorkers) f += "SPECIALIST_HEARTBEAT_GAP"
        if (o.phantomSizedOnly != 0L) f += "PHANTOM_SIZED_ONLY"
        if (o.sizePending != 0L) f += "EXEC_OPEN_PRECHECK_SIZE_PENDING"
        if (o.fdgAllowWithoutIntent != 0L) f += "FDG_ALLOW_WITHOUT_EXEC_INTENT"
        if (o.dispatches != o.immutableIntentsForDispatches) f += "DISPATCH_INTENT_CARDINALITY"
        if (o.dispatches != o.terminalResultsForDispatches) f += "DISPATCH_TERMINAL_CARDINALITY"
        // V5.0.7815 — causal Crypto acceptance has THREE legitimate
        // post-dispatch outcomes: OPEN, still-PENDING wallet/fill proof, or an
        // explicit terminal FAILED/DEFERRED/CANCELLED/EXPIRED result. The old
        // invariant recognised only the first two and therefore re-raised
        // J_CRYPTO_DISPATCH_WITHOUT_OPEN_OR_PENDING whenever a dispatch failed
        // cleanly and correctly left the pending set.
        if (o.cryptoDispatches > 0L &&
            o.cryptoOpenConfirmed <= 0L &&
            o.cryptoDispatchedPending <= 0L &&
            o.cryptoTerminalResults <= 0L
        ) f += "CRYPTO_DISPATCH_WITHOUT_OPEN_PENDING_OR_TERMINAL"
        if (o.maxExitStartDelayCycles > 2L) f += "EXIT_START_LATE"
        if (o.exitStart <= 0L) f += "EXIT_START_ZERO"
        // Sampling may land while exactly one coordinator sweep is in flight.
        // A completed window fails only for impossible ordering or backlog.
        if (o.exitDone > o.exitStart || o.exitStart - o.exitDone > 1L) f += "EXIT_START_DONE_GAP"
        if (o.canonicalOpen > 0L && o.exitEvaluations <= 0L) f += "OPEN_WITHOUT_EXIT_EVALUATION"
        if (o.supervisorForcedLeaseReleases != 0L) f += "SUPERVISOR_FORCED_LEASE_RELEASE"
        // superseded by V5.0.8367 — the four delta checks moved verbatim into conservationFailures8367 (same tolerance,
        // same names); zero deltas with only OPEN receipts are named OPEN_IN_FLIGHT_RECEIPTS_8367 and still FAIL.
        f += conservationFailures8367(o.cashDeltaSol, o.basisDeltaSol, o.realizedDeltaSol, o.quantityDeltaRaw, o.inFlightOnly8367)
        if (o.heroJournalParityFail != 0L) f += "HERO_JOURNAL_PARITY_FAIL"
        if (o.invalidGrowthOrLearningUpdates != 0L) f += "INVALID_GROWTH_OR_LEARNING_UPDATE"
        return Result(f)
    }

    fun requirePassing(o: Observation) {
        val result = evaluate(o)
        check(result.passed) { "EXECUTION_SPINE_ACCEPTANCE_6647_FAILED:${result.failures.joinToString("|")}" }
    }
}

/** Rolling runtime evidence collector. Counters are sampled as deltas from
 * one uninterrupted 120-second paper window; current-state invariants are
 * read at the closing boundary. */
object ExecutionSpineAcceptanceWindow6647 {
    private data class Baseline(
        val atMs: Long,
        val phaseSafety: Long,
        val phaseV3: Long,
        val labels: Map<String, Long>,
        val cryptoOpen: Long,
        val cryptoDispatch: Long,
        val exitStart: Long,
        val exitDone: Long,
        val exitEvaluations: Long,
        val phantomSizedOnly: Long,
    )

    private val exitSweepStart = java.util.concurrent.atomic.AtomicLong(0L)
    private val exitSweepDone = java.util.concurrent.atomic.AtomicLong(0L)
    private val exitEvaluations = java.util.concurrent.atomic.AtomicLong(0L)
    private val requestedCycle = java.util.concurrent.atomic.AtomicLong(-1L)
    private val maxStartDelayCycles = java.util.concurrent.atomic.AtomicLong(0L)
    private val closing6735 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var baseline: Baseline? = null
    @Volatile private var completedResult6735: ExecutionSpineAcceptance6647.Result? = null

    // V5.0.8339 — the 8322 in-flight wait is BOUNDED and RE-TICKED. BotService.scheduleExecutionSpineAcceptance6666 fires
    // the closer exactly once (MIN_WINDOW_MS + 2 s); a `return null` from the 8322 wait on that one tick left the window
    // with no later tick, so a receipt still OPEN at the sampling edge produced neither OK nor FAIL for the whole smoke
    // (5.0.8336: ACCEPTANCE_WINDOW_NO_COMPLETED_RESULT_8081 after 300 s). The wait is now remembered from its first tick,
    // re-tried every IN_FLIGHT_RETRY_MS_8339 on the window's own thread, and after IN_FLIGHT_WAIT_GRACE_MS_8339 the window
    // is evaluated honestly (an unreconciled receipt still FAILS; nothing is healed).
    const val IN_FLIGHT_WAIT_GRACE_MS_8339 = 30_000L
    const val IN_FLIGHT_RETRY_MS_8339 = 5_000L
    private val inFlightWaitSinceMs8339 = java.util.concurrent.atomic.AtomicLong(0L)
    // V5.0.8846 — the 8845 emulator caught a fresh 288 ms journal receipt at the
    // exact end of an earlier 30 s stale-accounting wait. One *additional*,
    // bounded 10 s retry permits this NEW transaction to finish and the
    // reconciler to publish a current pass. It never accepts partial receipts.
    // A permanently stale or unfinished account still fails at the deadline.
    private const val NEW_RECEIPT_EDGE_WAIT_MS_8846 = 10_000L
    private val newReceiptEdgeWaitSince8846 = java.util.concurrent.atomic.AtomicLong(0L)
    private val retryPending8339 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val retryExecutor8339: java.util.concurrent.ScheduledExecutorService by lazy {
        com.lifecyclebot.util.SharedClock9730.lane("AATE-Acceptance-Retry-8339")
    }

    /**
     * Pure (V5.0.8339): [waitSinceMs] is when the in-flight wait first began (0 = not waiting yet). Returns the wait's
     * start (begun now when it had not) and whether the closer should still wait: true while less than [graceMs] has
     * elapsed since the wait began, false once the grace is spent (evaluate now, honestly).
     */
    fun inFlightWaitDecision8339(waitSinceMs: Long, nowMs: Long, graceMs: Long = IN_FLIGHT_WAIT_GRACE_MS_8339): Pair<Long, Boolean> {
        val since = if (waitSinceMs <= 0L || waitSinceMs > nowMs) nowMs else waitSinceMs
        return since to (nowMs - since < graceMs)
    }

    /** Pure: an extra retry only for an actually observed, NEW canonical OPEN
     * arriving at the spent 30 s boundary, then at most 10 s for its current
     * accounting pass. Never treat its partial state as reconciled. */
    internal fun edgeReceiptRetry8846(
        accountingStale: Boolean, youngOnly: Boolean, oldestOpenMs: Long?,
        since: java.util.concurrent.atomic.AtomicLong, nowMs: Long,
    ): Boolean {
        if (!accountingStale) return false
        var began = since.get()
        if (began == 0L) {
            if (!youngOnly || oldestOpenMs == null || oldestOpenMs !in 0L..2_000L) return false
            since.compareAndSet(0L, nowMs)
            began = since.get()
        }
        return nowMs - began in 0L until NEW_RECEIPT_EDGE_WAIT_MS_8846
    }

    /** Reuse the existing window budget when accounting is stale or only young OPEN receipts remain.
     * V5.0.8398 — a current pass can observe a legitimate ledger/journal gap while an OPEN receipt is still writing.
     * Preserve its original 8322/8339 grace; a current failure without a young receipt is evaluated immediately.
     * Neither a young receipt nor zero cached deltas can make unreconciled accounting pass at the deadline. */
    internal fun shouldDeferAccounting8397(
        forensic: ForensicReconciliation6635.Deltas6647?,
        onlyYoungOpen8397: Boolean,
        inFlightWaitSinceMs8339: java.util.concurrent.atomic.AtomicLong,
        nowMs: Long,
    ): Boolean {
        if (forensic?.reconciled == true) return false
        val stale8397 = forensic?.accountingCurrent8397 != true
        if (!stale8397 && !onlyYoungOpen8397) return false
        val wait8339 = inFlightWaitDecision8339(inFlightWaitSinceMs8339.get(), nowMs)
        inFlightWaitSinceMs8339.set(wait8339.first)
        if (wait8339.second) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (stale8397) "EXECUTION_SPINE_CLOSE_WAITS_CURRENT_ACCOUNTING_8397"
                    else "EXECUTION_SPINE_CLOSE_WAITS_IN_FLIGHT_RECEIPT_8322",
                )
            } catch (_: Throwable) {}
            return true
        }
        // V5.0.8846: the NEW 288 ms journal write observed in the 8845
        // runtime test was unrelated to the receipt which started this wait.
        // Check its true event age. Extend once, for at most two existing
        // 5 s reticks; only a genuinely current, fully reconciled pass can OK.
        val youngestBoundary8846 = if (onlyYoungOpen8397) try {
            CanonicalEconomicEvent6635.openInFlightOnly8367(nowMs)?.oldestMs
        } catch (_: Throwable) { null } else null
        if (edgeReceiptRetry8846(stale8397, onlyYoungOpen8397, youngestBoundary8846,
                newReceiptEdgeWaitSince8846, nowMs)) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXECUTION_SPINE_NEW_RECEIPT_EDGE_RETRY_8846") } catch (_: Throwable) {}
            return true
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXECUTION_SPINE_IN_FLIGHT_WAIT_BOUNDED_8339") } catch (_: Throwable) {}
        return false
    }

    private val publicationRetick9743 = PublicationRetick9743()
    internal fun accountingPublished9743() = publicationRetick9743.published()

    /** The window's own later tick: the single-shot 6668 closer has none. Same window (baseline identity) and same runtime generation only. */
    private fun scheduleRetry8339(start: Baseline) {
        if (!retryPending8339.compareAndSet(false, true)) return
        val generation = try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() } catch (_: Throwable) { -1L }
        val retick = Runnable {
            val sameGeneration = generation < 0L ||
                (try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() } catch (_: Throwable) { generation }) == generation
            if (baseline === start && sameGeneration) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXECUTION_SPINE_CLOSE_RETICKED_8339") } catch (_: Throwable) {}
                try { closeCompletedWindow() } catch (_: Throwable) {}
            }
        }
        // A busy book can move again before every 5 s poll. Observe the first new pass,
        // successful or failed, without cancelling the poll or extending the deadline.
        val wake = Runnable {
            try { retryExecutor8339.execute(retick) } catch (_: Exception) { /* timer still owns retry */ }
        }
        publicationRetick9743.arm(wake)
        try {
            retryExecutor8339.schedule({
                publicationRetick9743.disarm(wake)
                retryPending8339.set(false)
                retick.run()
            }, IN_FLIGHT_RETRY_MS_8339, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            publicationRetick9743.disarm(wake)
            retryPending8339.set(false)
        }
    }

    /** Read-only: a dashboard/audit must not close or restart the witness window. */
    fun lastCompletedResult6735(): ExecutionSpineAcceptance6647.Result? = completedResult6735

    private val watchedLabels = listOf(
        "BG_SPLIT_RUNTIME_INTAKE_ZOMBIE_6579",
        "EXEC_OPEN_PRECHECK_SIZE_PENDING_6491",
        "FDG_ALLOW_WITHOUT_EXEC_INTENT",
        "SUPERVISOR_LEASE_FORCE_RELEASED",
        "HERO_JOURNAL_PARITY_FAIL_6616",
        "GROWTH_RING_INVALID_ACCOUNT_UPDATE_6647",
        "LEARNING_INVALID_ACCOUNT_UPDATE_6647",
    )

    fun onExitRequested(cycle: Long) { requestedCycle.set(cycle) }
    fun onCoordinatorStarted(cycle: Long) {
        val requested = requestedCycle.get()
        if (requested >= 0L) {
            val delay = (cycle - requested).coerceAtLeast(0L)
            while (true) {
                val prior = maxStartDelayCycles.get()
                if (delay <= prior || maxStartDelayCycles.compareAndSet(prior, delay)) break
            }
            // Record only the first real coroutine heartbeat acknowledging
            // this request. Later heartbeats must not manufacture a growing
            // delay for coordinator work that already began.
            requestedCycle.compareAndSet(requested, -1L)
        }
    }
    fun onExitSweepStarted() { exitSweepStart.incrementAndGet() }
    fun onExitSweepDone() { exitSweepDone.incrementAndGet() }
    fun onExitEvaluation() { exitEvaluations.incrementAndGet() }

    /** Trader-owned off-chain positions bypass the meme risk clock. Count their
     * actual priced exit evaluations against the same active canonical scope. */
    fun onTraderExitEvaluation8077(positionId: String, isPaper: Boolean): Boolean {
        val activePaper = try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() }
            catch (_: Throwable) { return false }
        if (isPaper != activePaper) return false
        val p = CanonicalPositionAuthority6441.getPosition(positionId) ?: return false
        if (!p.mode.equals(if (isPaper) "paper" else "live", true) ||
            p.remainingQtyRaw <= java.math.BigInteger.ZERO ||
            p.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN,
                CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)) return false
        onExitEvaluation()
        return true
    }

    /**
     * V5.0.6689 — startup capture must be total. This witness is invoked at the
     * accepted service-start boundary, when one of the specialist registries can
     * legitimately still be initializing. The old all-or-nothing capture threw
     * before beginWindow6662 emitted its START marker; BotService deliberately
     * swallowed acceptance exceptions, leaving CI with no START and no RESULT.
     * Missing sources now sample as zero and therefore produce an explicit FAIL
     * at the closing boundary instead of silently deleting the witness.
     */
    private fun capture(nowMs: Long): Baseline {
        val health = try { com.lifecyclebot.engine.PipelineHealthCollector.executionSpineCounters6735(watchedLabels) } catch (_: Throwable) { null }
        val desks = try { com.lifecyclebot.engine.ToolkitSignalSheet.configuredMemeDesks6647() } catch (_: Throwable) { emptyList() }
        val phantom = try {
            desks.sumOf { SpecialistCausalFunnel6625.laneSnapshot6647(it).phantomSizedOnly }.toLong()
        } catch (_: Throwable) { 0L }
        return Baseline(
            atMs = nowMs,
            phaseSafety = health?.safety ?: 0L,
            phaseV3 = health?.v3 ?: 0L,
            labels = watchedLabels.associateWith { key -> health?.labels?.get(key) ?: 0L },
            cryptoOpen = try {
                CanonicalEntryAuthority6540.snapshot(CanonicalEntryAuthority6540.Venue.CRYPTO).opensConfirmed
            } catch (_: Throwable) { 0L },
            cryptoDispatch = try {
                CanonicalEntryAuthority6540.snapshot(CanonicalEntryAuthority6540.Venue.CRYPTO).dispatches
            } catch (_: Throwable) { 0L },
            exitStart = exitSweepStart.get(),
            exitDone = exitSweepDone.get(),
            exitEvaluations = exitEvaluations.get(),
            phantomSizedOnly = phantom,
        )
    }

    /** One low-frequency witness bypasses the lossy forensic queue. Never infer
     * success from an absent log: emit the exact evaluated result independently
     * of telemetry attachment, forensic logging settings, and queue pressure. */
    private fun emitResult6735(label: String, fields: String) {
        try { android.util.Log.i("AATE.ACCEPTANCE", "$label $fields") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle(label, fields) } catch (_: Throwable) {}
    }

    private fun emitFailure6689(
        durationMs: Long, failures: List<String>, error: Throwable? = null, windowStartMs: Long = 0L,
        detail6883: String = "",
    ) {
        emitResult6735(
            "EXECUTION_SPINE_ACCEPTANCE_6647_FAIL",
            // V5.0.8367 — one token for ci/runtime_evidence.py (OPEN_IN_FLIGHT_RECEIPTS_8367 carries n= kinds= oldestMs=).
            "windowStartMs=$windowStartMs durationMs=$durationMs failures=${failures.joinToString("|").replace(' ', ',')}" +
                (error?.let { " err=${it.javaClass.simpleName}:${it.message?.take(120)}" } ?: "") +
                // V5.0.6883 — observed values for the failing window. Kept after
                // `failures=` so ci/runtime_evidence.py's FIELD regex still reads
                // `failures` as a single token; the detail is additive.
                (if (detail6883.isNotBlank()) " detail=${detail6883.replace(' ', ',').take(3000)}" else ""),
        )
    }

    /**
     * Start the mandatory window at the accepted runtime start boundary.
     * AcceptanceInvariantAudit runs on a slower cadence than the CI capture;
     * lazily creating the baseline on its first audit meant a healthy
     * three-minute smoke could finish before any 120-second window closed.
     */
    fun beginWindow6662(nowMs: Long = System.currentTimeMillis()) {
        // Emit the start witness BEFORE touching optional runtime registries.
        // Even if a future capture regression reappears, CI gets a precise
        // start marker rather than an unexplained missing acceptance window.
        emitResult6735(
            "EXECUTION_SPINE_WINDOW_STARTED_6662",
            "atMs=$nowMs source=accepted_runtime_start",
        )
        completedResult6735 = null
        baseline = capture(nowMs)
        requestedCycle.set(-1L)
        maxStartDelayCycles.set(0L)
        inFlightWaitSinceMs8339.set(0L)  // V5.0.8339 — a new window starts with no in-flight wait
        newReceiptEdgeWaitSince8846.set(0L)
    }

    /** V5.0.8367 — the naming input: only when the verdict is false and every unfinished receipt is OPEN. */
    private fun captureInFlightOnly8367(forensic: ForensicReconciliation6635.Deltas6647?, nowMs: Long): ExecutionSpineAcceptance6647.InFlightOnly8367? {
        if (forensic == null || forensic.reconciled) return null
        val open = (try { CanonicalEconomicEvent6635.openInFlightOnly8367(nowMs) } catch (_: Throwable) { null }) ?: return null
        val cashSide = forensic.cashSideReconciled8397
        return ExecutionSpineAcceptance6647.InFlightOnly8367(
            n = open.n, kinds = open.kinds, oldestMs = open.oldestMs, cashSideReconciled = cashSide,
            rawCashDeltaSol = forensic.cashSol, rawBasisDeltaSol = forensic.basisSol,
            rawRealizedDeltaSol = forensic.realizedSol, rawQuantityDeltaRaw = forensic.quantityRaw,
        )
    }

    private fun activeModeOpenCount7809(open: List<CanonicalPositionAuthority6441.Position>, nowMs: Long = System.currentTimeMillis()): Long {
        val activeMode = try {
            if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "paper" else "live"
        } catch (_: Throwable) { return open.size.toLong() }
        // A position opened inside the last exit cycle has not had a tick to be evaluated in yet (8479 smoke: AAVE opened
        // 0.39 s before the window closed and failed it as OPEN_WITHOUT_EXIT_EVALUATION). It is owed an evaluation next window.
        // V5.0.8527 — only positions owned by the Solana protective exit spine can require a Solana exit-evaluation
        // witness. The earlier acceptance counted STOCK, METALS, COMMODITIES and CRYPTO_ALT paper positions opened by
        // their dedicated traders while BotService.canonicalExitTokenSnapshot6512 correctly excluded those positions;
        // its universal sweep consequently saw zero Solana positions, yet the window falsely failed
        // OPEN_WITHOUT_EXIT_EVALUATION (observed 8527 emulator: 3 trader-owned rows, exitStart/done=4/4, exitEval=0).
        // Match the exact ownership exclusions in BotService.solanaExitScope7819. These trader-owned positions remain
        // subject to their own exit monitors, but do not masquerade as Solana-managed inventory in this invariant.
        return open.count {
            it.mode.equals(activeMode, ignoreCase = true) &&
                nowMs - it.openedAtMs >= EXIT_CYCLE_GRACE_MS &&
                !CanonicalPositionAuthority6441.isTraderOwnedOffChainMarket7819(it) &&
                !CanonicalPositionAuthority6441.isCryptoAltTraderOwned8082(it)
        }.toLong()
    }

    private const val EXIT_CYCLE_GRACE_MS = 15_000L

    /** Returns null while the mandatory window is still warming. */
    fun closeCompletedWindow(nowMs: Long = System.currentTimeMillis()): ExecutionSpineAcceptance6647.Result? {
        val start = baseline
        if (start == null) {
            baseline = capture(nowMs)
            maxStartDelayCycles.set(0L)
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXECUTION_SPINE_WINDOW_REBASED_6689")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "EXECUTION_SPINE_WINDOW_REBASED_6689",
                    "atMs=$nowMs reason=missing_start_baseline",
                )
            } catch (_: Throwable) {}
            return null
        }
        val duration = nowMs - start.atMs
        if (duration < ExecutionSpineAcceptance6647.MIN_WINDOW_MS) return null

        if (!closing6735.compareAndSet(false, true)) return null
        return try {
            // V5.0.6735: acceptance is an observer, not a journal writer. The
            // independent reconciler owns settlement/replay. Calling it here
            // held this monitor across the paper transaction lock and replayed
            // journal rows merely because CI or a dashboard requested a verdict.
            // Unknown/unreconciled evidence below still FAILS; never heal it to pass.
            val end = capture(nowMs)
            val delta: (String) -> Long = { key -> ((end.labels[key] ?: 0L) - (start.labels[key] ?: 0L)).coerceAtLeast(0L) }
            val desks = try { com.lifecyclebot.engine.ToolkitSignalSheet.configuredMemeDesks6647() } catch (_: Throwable) { emptyList() }
            val heartbeatCount = desks.count { desk ->
                try { SpecialistRuntimeRegistry6647.snapshot(desk, nowMs).runtimeAlive } catch (_: Throwable) { false }
            }
            // V5.0.7809 — exact window population (SIZE stamped in [start, end-10s],
            // still missing a predecessor at close) instead of a gauge delta; the
            // same 10s in-flight grace the dispatch cardinality uses. Field Manual L328.
            val phantomUpToMs7809 = (end.atMs - 10_000L).coerceAtLeast(start.atMs)
            val phantom = try {
                desks.sumOf { SpecialistCausalFunnel6625.phantomSizedInWindow7809(it, start.atMs, phantomUpToMs7809) }.toLong()
            } catch (_: Throwable) { (end.phantomSizedOnly - start.phantomSizedOnly).coerceAtLeast(0L) }
            val forensic = try { ForensicReconciliation6635.deltas6647() } catch (_: Throwable) { null }
            // V5.0.8397 — META's durable receipt completed while the prior divergent accounting pass was still cached.
            // The receipt's completion must not remove our chance to observe the next current pass. Wait only within
            // the existing 8339 budget; at expiry the same unreconciled sentinels below still fail every invariant.
            val youngOpen8397 = forensic?.reconciled != true &&
                ((try { CanonicalEconomicEvent6635.onlyYoungOpen8322(nowMs, IN_FLIGHT_WAIT_GRACE_MS_8339) } catch (_: Throwable) { false }) ||
                    (try { PaperEconomicAtomicCommit6632.onlyYoungUnpaired6632(nowMs, IN_FLIGHT_WAIT_GRACE_MS_8339) } catch (_: Throwable) { false }) ||
                    // V5.0.9199 — a paper buy debited and not yet stamped is in flight too (bounded by the same 8339 budget)
                    (try { PaperAccountLedger6430.hasPendingBuy9065() } catch (_: Throwable) { false }))
                // V5.0.8644: a paper ADD's real ledger-only stamp is also an unlanded BUY receipt; the 6635 five-store
                // registry does not track ADD. The existing bounded 30s retry waits for its journal side, never treats
                // an unpaired or old stamp as reconciled, and still fails any persistent accounting divergence.
            if (shouldDeferAccounting8397(forensic, youngOpen8397, inFlightWaitSinceMs8339, nowMs)) {
                scheduleRetry8339(start)
                return null
            }
            // A dispatch begun at the sampling edge may still be legitimately in
            // flight; terminal-cardinality applies after a bounded grace period.
            val cardinality = try {
                CanonicalEntryAuthority6551.cardinalityForWindow6647(
                    start.atMs, (end.atMs - 10_000L).coerceAtLeast(start.atMs),
                )
            } catch (_: Throwable) { null }
            val cryptoAccounting7815 = try {
                CanonicalEntryAuthority6551.dispatchAccountingForWindow7815(
                    AssetClass.CRYPTO_ALT,
                    start.atMs,
                    (end.atMs - 10_000L).coerceAtLeast(start.atMs),
                )
            } catch (_: Throwable) { null }
            val reconciledDelta: (Double?) -> Double = { value ->
                if (forensic?.reconciled == true && value != null) value else Double.NaN
            }
            val canonicalOpenPositions = try { CanonicalPositionAuthority6441.openPositions() } catch (_: Throwable) { emptyList() }
            val observation = ExecutionSpineAcceptance6647.Observation(
                durationMs = duration,
                safety = (end.phaseSafety - start.phaseSafety).coerceAtLeast(0L),
                v3 = (end.phaseV3 - start.phaseV3).coerceAtLeast(0L),
                bgSplitRuntimeIntakeZombie = delta("BG_SPLIT_RUNTIME_INTAKE_ZOMBIE_6579"),
                configuredWorkers = desks.size,
                currentWorkerHeartbeats = heartbeatCount,
                phantomSizedOnly = phantom,
                sizePending = delta("EXEC_OPEN_PRECHECK_SIZE_PENDING_6491"),
                fdgAllowWithoutIntent = delta("FDG_ALLOW_WITHOUT_EXEC_INTENT"),
                dispatches = cardinality?.dispatches ?: -1L,
                immutableIntentsForDispatches = cardinality?.immutableIntentsForDispatches ?: -2L,
                terminalResultsForDispatches = cardinality?.terminalResultsForDispatches ?: -3L,
                cryptoDispatches = cryptoAccounting7815?.dispatches
                    ?: (end.cryptoDispatch - start.cryptoDispatch).coerceAtLeast(0L),
                cryptoDispatchedPending = cryptoAccounting7815?.pendingNonTerminal
                    ?: try {
                        CanonicalEntryAuthority6551.dispatchedPendingCount7803(AssetClass.CRYPTO_ALT)
                    } catch (_: Throwable) { 0L },
                cryptoTerminalResults = cryptoAccounting7815?.terminalResults ?: 0L,
                // A fresh OPEN is ideal, but a bounded window can begin after Crypto
                // has already filled its slots. Existing canonical CRYPTO_ALT
                // positions are durable proof that the venue reached OPEN; do not
                // call a capacity-bound healthy book "choked" merely because it
                // correctly declined another position during this exact window.
                cryptoOpenConfirmed = (end.cryptoOpen - start.cryptoOpen).coerceAtLeast(0L) +
                    canonicalOpenPositions.count { it.assetClass == AssetClass.CRYPTO_ALT }.toLong(),
                maxExitStartDelayCycles = maxStartDelayCycles.get(),
                exitStart = (end.exitStart - start.exitStart).coerceAtLeast(0L),
                exitDone = (end.exitDone - start.exitDone).coerceAtLeast(0L),
                // V5.0.7809 — named exclusion INACTIVE_ACCOUNT_MODE_POSITIONS_7809.
                // Exit management is account-scoped by design (7254:
                // canonicalExitTokenSnapshot6512 manages only the active mode), so a
                // retained PAPER row in a LIVE runtime (or vice versa) is never
                // exit-evaluated and must not demand an exit evaluation here.
                canonicalOpen = activeModeOpenCount7809(canonicalOpenPositions, nowMs),
                exitEvaluations = (end.exitEvaluations - start.exitEvaluations).coerceAtLeast(0L),
                supervisorForcedLeaseReleases = delta("SUPERVISOR_LEASE_FORCE_RELEASED"),
                cashDeltaSol = reconciledDelta(forensic?.cashSol),
                basisDeltaSol = reconciledDelta(forensic?.basisSol),
                realizedDeltaSol = reconciledDelta(forensic?.realizedSol),
                quantityDeltaRaw = if (forensic?.reconciled == true) forensic.quantityRaw else java.math.BigInteger.ONE,
                heroJournalParityFail = delta("HERO_JOURNAL_PARITY_FAIL_6616"),
                invalidGrowthOrLearningUpdates = delta("GROWTH_RING_INVALID_ACCOUNT_UPDATE_6647") +
                    delta("LEARNING_INVALID_ACCOUNT_UPDATE_6647"),
                inFlightOnly8367 = captureInFlightOnly8367(forensic, nowMs),   // V5.0.8367
            )
            val result = ExecutionSpineAcceptance6647.evaluate(observation)
            if (baseline !== start) return null // A later start owns the current window.
            completedResult6735 = result
            baseline = end
            maxStartDelayCycles.set(0L)
            inFlightWaitSinceMs8339.set(0L)  // V5.0.8339
            newReceiptEdgeWaitSince8846.set(0L)
            if (result.passed) {
                emitResult6735(
                    "EXECUTION_SPINE_ACCEPTANCE_6647_OK",
                    "windowStartMs=${start.atMs} durationMs=$duration safety=${observation.safety} v3=${observation.v3} workers=${observation.currentWorkerHeartbeats}/${observation.configuredWorkers} dispatches=${observation.dispatches} cryptoDispatch=${observation.cryptoDispatches} cryptoPending=${observation.cryptoDispatchedPending} cryptoTerminal=${observation.cryptoTerminalResults} cryptoOpen=${observation.cryptoOpenConfirmed} exit=${observation.exitStart}/${observation.exitDone} canonicalOpen=${observation.canonicalOpen} exitEval=${observation.exitEvaluations}",
                )
            } else {
                // V5.0.6883 — the FAIL witness used to carry the failure NAMES
                // and nothing else, so ci/runtime_evidence.py reported e.g.
                // "PHANTOM_SIZED_ONLY" with no observed values and every
                // diagnosis needed a separate on-device snapshot. Emit the same
                // numbers the OK line carries, plus — when the phantom
                // invariant is the one failing — which predecessor stamp was
                // missing and a sample orphaned intentId per desk.
                val detail6883 = buildString {
                    append("safety=${observation.safety} v3=${observation.v3} ")
                    append("workers=${observation.currentWorkerHeartbeats}/${observation.configuredWorkers} ")
                    append("dispatches=${observation.dispatches}/${observation.immutableIntentsForDispatches}/${observation.terminalResultsForDispatches} ")
                    append("cryptoDispatch=${observation.cryptoDispatches} cryptoPending=${observation.cryptoDispatchedPending} cryptoOpen=${observation.cryptoOpenConfirmed} ")
                    append("exit=${observation.exitStart}/${observation.exitDone} ")
                    append("canonicalOpen=${observation.canonicalOpen} exitEval=${observation.exitEvaluations} ")
                    append("phantom=${observation.phantomSizedOnly}")
                    // V5.0.6889 — the four conservation invariants are NOT four
                    // independent facts. reconciledDelta() returns NaN and
                    // quantityDeltaRaw is forced to ONE whenever
                    // ForensicReconciliation6635 reports anything other than
                    // RECONCILED, so one unreconciled account fails CASH_DELTA,
                    // BASIS_DELTA, REALIZED_DELTA and QUANTITY_DELTA together and
                    // the witness makes that look like four separate breakages.
                    // V5.0.6735 made unreconciled evidence fail by design ("never
                    // heal it to pass") and that is right — but it left no way to
                    // tell "the reconciler disagrees" from "the reconciler has not
                    // spoken". Print its own verdict next to the deltas.
                    append(" forensicReconciled=${forensic?.reconciled}")
                    append(" forensicCurrent=${forensic?.accountingCurrent8397}")
                    append(" forensicLine=${forensic?.healthLine8397?.take(520) ?: "UNAVAILABLE"}")
                    append(" incompleteReceipts=${forensic?.incompleteReceipts8397 ?: "unavailable"}")
                    append(" replaySkipped8563=${try { JournalEconomicReplay6619.lastSkipped8563 } catch (_: Throwable) { "?" }}")
                    if ("PHANTOM_SIZED_ONLY" in result.failures) {
                        for (desk in desks) {
                            val snap = try { SpecialistCausalFunnel6625.laneSnapshot6647(desk) } catch (_: Throwable) { null }
                            if (snap == null || snap.phantomSizedOnly <= 0) continue
                            append(" [$desk n=${snap.phantomSizedOnly}")
                            append(" missing=${snap.phantomMissing6883.entries.joinToString(",") { "${it.key}=${it.value}" }}")
                            append(" sample=${snap.phantomSampleIntentId6883}]")
                        }
                    }
                }
                emitFailure6689(duration, result.failures, windowStartMs = start.atMs, detail6883 = detail6883)
            }
            result
        } catch (t: Throwable) {
            val result = ExecutionSpineAcceptance6647.Result(listOf("ACCEPTANCE_CAPTURE_EXCEPTION_6689"))
            if (baseline !== start) return null // A later start owns the current window.
            completedResult6735 = result
            emitFailure6689(duration, result.failures, t, windowStartMs = start.atMs)
            baseline = try { capture(nowMs) } catch (_: Throwable) { null }
            maxStartDelayCycles.set(0L)
            inFlightWaitSinceMs8339.set(0L)  // V5.0.8339
            newReceiptEdgeWaitSince8846.set(0L)
            result
        } finally {
            closing6735.set(false)
        }
    }
}
