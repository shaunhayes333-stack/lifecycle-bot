package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.TradeHistoryStore
import com.lifecyclebot.data.Trade
import java.math.BigInteger
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.withLock

/** V5.0.6486 — one typed paper transaction reducer for every trader family. */
object CanonicalPaperTransaction6486 {
    // Fairness prevents the wall-clock acceptance/reconciler task from being
    // starved indefinitely by a continuous stream of entry/exit mutations.
    private val lock = ReentrantLock(true)
    private val syntheticUnit = BigInteger.valueOf(1_000_000_000L)
    private val lastCanonicalHistoryRepair6692Ms = AtomicLong(0L)
    private const val CANONICAL_HISTORY_REPAIR_CADENCE_6692_MS = 60_000L
    private const val STUCK_REPAIR_BACKOFF_MS_7925 = 30L * 60_000L
    internal const val HISTORY_REPAIR_JOURNAL_BATCH_9528 = 32
    internal const val HISTORY_REPAIR_PACE_MS_9528 = 25L
    // V5.0.9531 — 9530 used the insufficient literal
    // awaitDurableJournalBoundary6669(timeoutMs = 5_000L). Device evidence
    // measured the startup journal backlog
    // clearing after ~51 s. A 5 s repair boundary abandoned a complete account
    // after only one 32-row prefix and left 5,124 historical sells without their
    // buy lots. This remains finite and fail closed, but covers the measured
    // cold-start writer window instead of treating normal startup work as loss.
    internal const val HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531 = 60_000L
    @Volatile private var lastRepairDivergence7925 = Double.NaN

    /** Background startup reconciliation. Scalars move only after durable
     * journal and canonical raw lots agree exactly. */
    fun reconcileJournalAuthority6663(): Boolean = lock.withLock {
        if (PaperAccountLedger6430.hasPendingBuy9065()) return@withLock false
        if (!awaitJournalBoundary6669("pre_replay")) return@withLock false
        // V5.0.6692 — repair missing journal legs from immutable canonical/typed
        // receipts before replay. Throttled so reconciliation never becomes an
        // intake hot path; first pass always runs, later passes run only while
        // ledger/journal divergence remains non-zero.
        val nowRepair6692 = System.currentTimeMillis()
        val divergence6692 = kotlin.math.abs(JournalEconomicReplay6619.latestLedgerDivergenceSol())
        val lastRepair6692 = lastCanonicalHistoryRepair6692Ms.get()
        // V5.0.7925 — a divergence the last repair did not move is not repaired again
        // every minute: 5.0.7914 re-ran it on a stuck 0.0077 SOL drift and re-stamped
        // the same events (PAPER_ATOMIC_COMMIT_LEDGER_DUPLICATE_6632=3773 in LIVE).
        // An unchanged divergence retries every 30 minutes instead.
        val stuck7925 = lastRepair6692 != 0L && kotlin.math.abs(divergence6692 - lastRepairDivergence7925) < 1e-6 &&
            nowRepair6692 - lastRepair6692 < STUCK_REPAIR_BACKOFF_MS_7925
        if ((lastRepair6692 == 0L || divergence6692 > 0.001 || !historyRepaired9725) && !stuck7925 &&
            nowRepair6692 - lastRepair6692 >= CANONICAL_HISTORY_REPAIR_CADENCE_6692_MS &&
            lastCanonicalHistoryRepair6692Ms.compareAndSet(lastRepair6692, nowRepair6692)
        ) {
            lastRepairDivergence7925 = divergence6692
            if (!repairCryptoHistory6659()) {
                // V5.0.9533 — a bounded repair pass may stop at a durable
                // journal boundary. 9532 treated that partial prefix as a
                // completed account and immediately rebuilt terminal SELLs
                // against it, producing SELL_WITHOUT_MATCHING_BUY_LOT and a
                // false cash/realised split. Retry the exact durable suffix;
                // never expose the prefix to orphan repair or publication.
                lastCanonicalHistoryRepair6692Ms.compareAndSet(nowRepair6692, 0L)
                try { PipelineHealthCollector.labelInc("HISTORY_REPAIR_INCOMPLETE_RETRY_9533") } catch (_: Throwable) {}
                return@withLock false
            }
            if (!awaitJournalBoundary6669("post_canonical_history_reprojection_6692")) return@withLock false
        }
        JournalEconomicReplay6619.repairOrphanedOpenLots6662()
        if (!awaitJournalBoundary6669("post_orphan_repair")) return@withLock false
        var replay = JournalEconomicReplay6619.replay()
        if (!replay.reconciled) return@withLock false
        val canonicalRaw = CanonicalPositionAuthority6441.openPositions()
            .filter { it.mode.equals("paper", true) }
            .associate { it.positionId to it.remainingQtyRaw }
        repairJournalQuantityDrift6666(replay.openRawQtyByPosition, canonicalRaw)
        if (!awaitJournalBoundary6669("post_quantity_repair")) return@withLock false
        // Capture before the final replay, then read canonical lots again:
        // the earlier quantity-repair snapshot can predate a concurrent SELL.
        val expected8674 = PaperAccountLedger6430.captureJournalReconcileToken8674()
        replay = JournalEconomicReplay6619.replay()
        if (!replay.reconciled) return@withLock false
        val finalCanonicalRaw8674 = CanonicalPositionAuthority6441.openPositions()
            .filter { it.mode.equals("paper", true) }
            .associate { it.positionId to it.remainingQtyRaw }
        if (finalCanonicalRaw8674 != replay.openRawQtyByPosition) {
            try { PipelineHealthCollector.labelInc("JOURNAL_CANONICAL_RAW_MISMATCH_BLOCKED_6663") } catch (_: Throwable) {}
            return@withLock false
        }
        val reconciled = PaperAccountLedger6430.reconcileFromJournal6663(
            replay.cashSol, replay.openCostBasisSol, replay.realizedPnlSol, replay.feesSol,
            expected = expected8674,
        )
        if (reconciled) {
            // Publish only after the ledger has adopted the exact durable
            // replay. Otherwise hero surfaces can retain a pre-window cached
            // snapshot even though closing reconciliation succeeded.
            JournalEconomicAuthority6616.forcePublish("JOURNAL_AUTHORITY_RECONCILED_6667")
        }
        reconciled
    }

    private fun awaitJournalBoundary6669(stage: String): Boolean {
        // V5.0.7387 — 5s, not the 30s default: four boundaries per reconcile could hold
        // the paper-transaction lock for two minutes while startup waited on it. A
        // boundary not reached aborts this pass; the 30s scheduler runs it again.
        val reached = TradeHistoryStore.awaitDurableJournalBoundary6669(timeoutMs = 5_000L)
        try {
            PipelineHealthCollector.labelInc(
                if (reached) "PAPER_JOURNAL_BOUNDARY_REACHED_6669"
                else "PAPER_JOURNAL_BOUNDARY_TIMEOUT_6669",
            )
            ForensicLogger.lifecycle(
                if (reached) "PAPER_JOURNAL_BOUNDARY_REACHED_6669"
                else "PAPER_JOURNAL_BOUNDARY_TIMEOUT_6669",
                "stage=$stage",
            )
        } catch (_: Throwable) {}
        return reached
    }

    /** Reconcile and take the forensic boundary while typed paper mutations
     * remain excluded by the same transaction lock. */
    fun reconcileForensicBoundary6666(): Boolean = lock.withLock {
        val reconciled = reconcileJournalAuthority6663()
        ForensicReconciliation6635.reconcile6635()
        reconciled
    }

    /** Modern receipts already own their raw deltas. A lagging journal is not
     * permission to subtract a partial twice when its real receipt arrives. */
    internal fun permitsLegacyQuantityRepair6736(seed: Trade): Boolean =
        seed.economicEventId.isBlank() && seed.operationId.isBlank()

    /** Append an immutable raw-quantity correction for old split close paths.
     * It carries no cash, basis, fee or PnL and therefore cannot conceal an
     * economic mismatch; it only makes the journal lot equal the canonical
     * integer quantity which actually remained after the close. */
    private fun repairJournalQuantityDrift6666(
        journalRaw: Map<String, BigInteger>,
        canonicalRaw: Map<String, BigInteger>,
    ) {
        val rows = TradeHistoryStore.getAllValidTradesSnapshot(limit = 20_000)
        canonicalRaw.forEach { (positionId, targetRaw) ->
            val currentRaw = journalRaw[positionId] ?: return@forEach
            if (currentRaw == targetRaw) return@forEach
            val seed = rows.firstOrNull {
                it.mode.equals("paper", true) && it.side.equals("BUY", true) && it.positionId == positionId
            } ?: return@forEach
            if (!permitsLegacyQuantityRepair6736(seed)) {
                // Leave the mismatch visible to reconciliation until the exact
                // receipt arrives; do not manufacture a second quantity event.
                try { PipelineHealthCollector.labelInc("JOURNAL_TYPED_RECEIPT_PENDING_NO_QTY_REWRITE_6736") } catch (_: Throwable) {}
                return@forEach
            }
            val subtract = (currentRaw - targetRaw).coerceAtLeast(BigInteger.ZERO)
            val add = (targetRaw - currentRaw).coerceAtLeast(BigInteger.ZERO)
            val eventId = "PAPER6486:QTY_RECONCILE:$positionId:$currentRaw:$targetRaw"
            // V5.0.7050 §THE_GUARD_ANSWERED_AND_NOBODY_LISTENED.
            //
            // PaperEconomicAtomicCommit6632 returns DUPLICATE_IGNORED when an
            // economic event has already been stamped, and its own docs say the
            // verdict decides whether the commit proceeds. Four of its six call
            // sites — this one, openProjection6659, historyProjection6660 and
            // JournalEconomicReplay6619.orphanRefund6662 — threw the verdict
            // away and carried on. Only PaperAccountLedger6430 captured it.
            //
            // 5.0.7047: LEDGER_DUPLICATE=1244 and JOURNAL_DUPLICATE=1169
            // against OK=169. That ratio reads like an integrity emergency and
            // is not one: TradeHistoryStore.recordTrade dedupes an already-
            // loaded exact event (TradeHistoryStore:746-760), so 169 commits
            // produced exactly 169 rows and conservation stayed clean. What it
            // actually is: a repair path re-running its whole projection on
            // every replay and being thrown away downstream.
            //
            // Honour the answer. Behaviour is unchanged because the dedupe was
            // already absorbing it; the redundant work stops, and the counter
            // starts meaning "a real half-commit" instead of "a repair pass
            // ran again".
            if (PaperEconomicAtomicCommit6632.stampLedger(
                    eventId, seed.mint,
                    if (subtract > BigInteger.ZERO) PaperEconomicAtomicCommit6632.Side.SELL
                    else PaperEconomicAtomicCommit6632.Side.BUY,
                    "CanonicalPaperTransaction6486.quantityReconcile6666",
                ) == PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED
            ) {
                try { PipelineHealthCollector.labelInc("ATOMIC_COMMIT_REPAIR_SKIPPED_ALREADY_STAMPED_7050") } catch (_: Throwable) {}
                return@forEach
            }
            TradeHistoryStore.recordTrade(Trade(
                side = "QTY_RECONCILE", mode = "paper", sol = 0.0,
                price = seed.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 } ?: seed.price,
                ts = System.currentTimeMillis(), reason = "CANONICAL_RAW_QTY_REPAIR_6666",
                mint = seed.mint, proofState = "PAPER_SIMULATED",
                tradingMode = seed.tradingMode, tradingModeEmoji = seed.tradingModeEmoji,
                positionId = positionId, entryTsMs = seed.entryTsMs.takeIf { it > 0L } ?: seed.ts,
                entryPriceSnapshot = seed.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 } ?: seed.price,
                entryQtyToken = 0.0, entryCostSol = 0.0,
                entryDecimals = seed.entryDecimals, tokenDecimals = seed.tokenDecimals,
                entryRawQty = add, canonicalConsumedRaw = subtract,
                remainingRawQty = targetRaw, economicEventId = eventId,
            ))
            try {
                ForensicLogger.lifecycle(
                    "JOURNAL_QTY_RECONCILED_TO_CANONICAL_6666",
                    "positionId=$positionId fromRaw=$currentRaw toRaw=$targetRaw subtract=$subtract add=$add",
                )
            } catch (_: Throwable) {}
        }
    }
    /** V5.0.7388 — false from botLoop start until the first journal reconcile has been attempted. */
    @Volatile @JvmStatic var firstReconcileAttempted7388: Boolean = true

    data class Result(
        val applied: Boolean,
        val positionId: String,
        val reason: String,
        val economicEventId: String = "",
        val grossProceedsSol: Double = 0.0,
        val soldCostBasisSol: Double = 0.0,
        val feesSol: Double = 0.0,
        val canonicalConsumedRaw: BigInteger = BigInteger.ZERO,
        val preRemainingRaw: BigInteger = BigInteger.ZERO,
        val postRemainingRaw: BigInteger = BigInteger.ZERO,
        val tokenDecimals: Int = -1,
    )

    /**
     * V5.0.6659 — project a cross-asset paper open through the same immutable
     * economic identity used by the canonical position, fill-lot ledger and
     * durable journal.  The old generic open path mutated cash + position but
     * emitted no BUY journal row and no fill-lot row.  Crypto Universe could
     * therefore show funded open positions while UnifiedAccountSnapshot6635
     * correctly failed reconciliation with ACCOUNT_UNAVAILABLE.
     *
     * The identity is stable across process restarts.  TradeHistoryStore and
     * FillLotLedger are independently idempotent, so calling this during both
     * open and rehydrate repairs already-funded legacy positions without a
     * second debit or a duplicate journal row.
     */
    fun ensureOpenProjection6659(
        position: CanonicalPositionAuthority6441.Position,
        historicalBatch9536: MutableList<Trade>? = null,
    ): String = lock.withLock {
        if (!position.mode.equals("paper", true) || position.positionId.isBlank() ||
            position.mint.isBlank() || position.entryCostSol <= 0.0 ||
            position.originalQtyRaw <= BigInteger.ZERO
        ) return ""

        val eventId = "PAPER6486:OPEN:${position.positionId}"
        // A completed receipt may have aged out of the bounded volatile ring.
        // Reopening every durable old BUY thrashes that ring during history replay.
        if (TradeHistoryStore.isDurableEconomicEvent7371(eventId) &&
            (CanonicalEconomicEvent6635.isCommitted(eventId) ||
                CanonicalEconomicEvent6635.eventById(eventId) == null)) return eventId
        val event = CanonicalEconomicEvent6635.Event(
            economicEventId = eventId,
            positionId = position.positionId,
            mint = position.mint,
            canonicalMint = ExecutorCanonicalMirror6442.canonicalMint(position.mint),
            symbol = position.symbol,
            mode = "paper",
            lane = position.lane,
            side = CanonicalEconomicEvent6635.Side.BUY,
            timestampMs = position.openedAtMs,
            qtyRaw = position.originalQtyRaw,
            decimals = position.quantityScale,
            executionPriceUsd = position.entryPriceUsd,
            executionPriceSol = position.entryCostSol / position.originalQtyRaw.toBigDecimal().movePointLeft(position.quantityScale).toDouble(),
            notionalSol = position.entryCostSol,
            feeSol = position.feesSol,
            cashDeltaSol = -(position.entryCostSol + position.feesSol),
            positionQtyDeltaRaw = position.originalQtyRaw,
            realizedPnlDeltaSol = 0.0,
            terminalFillIndex = 0,
        )
        CanonicalEconomicEvent6635.openEvent(event) // false means the stable event already exists

        // This projection is also used while rehydrating an already-funded
        // canonical position.  Stamp the witness side without moving cash so
        // the subsequent durable journal insert cannot age into a false
        // JOURNAL_ONLY half-commit.
        PaperEconomicAtomicCommit6632.stampLedger(
            eventId, position.mint, PaperEconomicAtomicCommit6632.Side.BUY,
            "CanonicalPaperTransaction6486.openProjection6659",
        )

        val fillId = FillLotLedger6504.recordBuyFill(
            mint = position.mint,
            lotId = eventId,
            qtyTokenRaw = position.originalQtyRaw,
            lamports = BigInteger.valueOf(
                (position.entryCostSol.coerceAtLeast(0.0) * 1_000_000_000.0).toLong().coerceAtLeast(0L)
            ),
            isPaper = true,
            source = position.lane,
            note = "paperOpen.crossAsset6659",
        )
        listOf(
            CanonicalEconomicEvent6635.Store.POSITION,
            CanonicalEconomicEvent6635.Store.LEDGER,
            CanonicalEconomicEvent6635.Store.TERMINAL_EXEC,
        ).forEach { CanonicalEconomicEvent6635.markCommitted(eventId, it, "CanonicalPaperTransaction6486.open6659") }
        if (fillId > 0L) {
            CanonicalEconomicEvent6635.markCommitted(
                eventId, CanonicalEconomicEvent6635.Store.FILL_LOT,
                "CanonicalPaperTransaction6486.open6659",
            )
        } else {
            try { PipelineHealthCollector.labelInc("CROSS_ASSET_OPEN_FILL_LOT_PENDING_6659") } catch (_: Throwable) {}
        }

        val qtyToken = try {
            position.originalQtyRaw.toBigDecimal().movePointLeft(position.quantityScale.coerceIn(0, 18)).toDouble()
        } catch (_: Throwable) { 0.0 }
        val journalRow9536 = Trade(
                side = "BUY", mode = "paper", sol = position.entryCostSol,
                price = position.entryPriceUsd, ts = position.openedAtMs,
                reason = "CROSS_ASSET_CANONICAL_OPEN_6659",
                score = 0.0, feeSol = position.feesSol,
                tradingMode = position.lane, tradingModeEmoji = "🪙",
                mint = position.mint, proofState = "PAPER_SIMULATED",
                positionId = position.positionId, entryTsMs = position.openedAtMs,
                entryPriceSnapshot = position.entryPriceUsd,
                entryQtyToken = qtyToken, remainingQtyToken = qtyToken,
                entryCostSol = position.entryCostSol,
                entryDecimals = position.quantityScale,
                entryRawQty = position.originalQtyRaw,
                remainingRawQty = position.originalQtyRaw,
                tokenDecimals = position.quantityScale,
                entryPriceSource = position.entryPriceSource,
                entryPoolAddress = position.entryPoolAddress,
                economicEventId = eventId,
            )
        if (historicalBatch9536 != null) historicalBatch9536.add(journalRow9536)
        else TradeHistoryStore.recordTrade(journalRow9536)
        try { PipelineHealthCollector.labelInc("CROSS_ASSET_OPEN_JOURNAL_PROJECTED_6659") } catch (_: Throwable) {}
        return eventId
    }

    /** Restore the durable journal side of historical cross-asset paper events.
     * Legacy Stock/Forex/Commodity/Metal closes wrote no canonical row, while
     * CryptoAlt wrote a display-only row or none on stop. The typed economic
     * sidecar still has the exact basis/proceeds/quantity receipt, so project
     * it rather than inventing values or resetting the operator's account. */
    internal fun historicalExitPriceUsd7687(
        recordedPriceUsd: Double, grossProceedsSol: Double,
        soldQtyToken: Double, historicalSolUsd: Double,
    ): Double {
        if (recordedPriceUsd.isFinite() && recordedPriceUsd > 0.0) return recordedPriceUsd
        if (!grossProceedsSol.isFinite() || grossProceedsSol <= 0.0 ||
            !soldQtyToken.isFinite() || soldQtyToken <= 0.0 ||
            !historicalSolUsd.isFinite() || historicalSolUsd <= 0.0) return 0.0
        return (grossProceedsSol * historicalSolUsd / soldQtyToken)
            .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    /**
     * V5.0.8812 §STARTUP_DOES_NOT_WAIT_ON_THE_RECONCILER — CI runtime acceptance (5.0.8805, 8809, 8810 follow-up, 8811):
     * SERVICE_BOOTSTRAP_STALL_8144 phase=TRADER_CRYPTO_ALT_INIT_STARTING stalled 42 s, the crypto trader's start WAITING at
     * ensureOpenProjection6659's lock while the startup reconcile pass (reconcileJournalAuthority6663: two journal replays,
     * this same history repair and up to four 5 s journal boundaries) held it; the app then failed its screen checks.
     * The crypto trader's startup repair — the cross-asset history and the projection of each open paper crypto position —
     * takes the lock only if it is free within [waitMs]. Otherwise the same work runs on a background thread that waits for
     * the reconcile pass to finish, so the trader starts and the books are still repaired. Returns true when it ran here.
     */
    fun repairCryptoAtStartup8812(open: List<CanonicalPositionAuthority6441.Position>, waitMs: Long): Boolean {
        fun work() {
            if (!repairCryptoHistory6659()) return
            open.filter { it.mode.equals("paper", true) }.forEach { ensureOpenProjection6659(it) }
        }
        if (lock.tryLock(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            try { work() } finally { lock.unlock() }
            return true
        }
        try { PipelineHealthCollector.labelInc("CRYPTO_STARTUP_REPAIR_DEFERRED_8812") } catch (_: Throwable) {}
        try {
            Thread({ try { lock.withLock { work() } } catch (_: Throwable) {} }, "crypto-startup-repair-8812")
                .apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) {}
        return false
    }

    /**
     * V5.0.9725 — true once a history repair wrote every missing row; false from the start of a pass until its end. While it is
     * false the journal can hold a buy whose sale is still to be written back.
     */
    @Volatile private var historyRepaired9725 = false

    /**
     * V5.0.9725 §A_SALE_STILL_BEING_WRITTEN_BACK_IS_NOT_LOST. Runs [repair] only while no history repair is running and the last
     * one finished; otherwise returns null at once. 9533 kept the reconcile pass from handing a half-repaired journal to the orphan
     * repair, but startBot calls the orphan repair directly: on the 5.0.9724 smoke run it took sales not yet written back
     * (seed_sell_3101 onward) for lost ones and wrote a second row for each. The copies filled the 10,000-row window, real rows
     * fell out of it, and the paper account no longer matched its journal. The reconcile pass runs the same repair afterwards.
     */
    internal fun <T : Any> onRepairedHistory9725(repair: () -> T): T? {
        if (!lock.tryLock()) return null
        return try { if (historyRepaired9725) repair() else null } finally { lock.unlock() }
    }

    fun repairCryptoHistory6659(): Boolean = lock.withLock {
        historyRepaired9725 = false
        projectMissingHistory9725().also { historyRepaired9725 = it }
    }

    private fun projectMissingHistory9725(): Boolean {
        // V5.0.6697 — this is CROSS-ASSET history repair only. 6696 selected
        // every PAPER position, including SOLANA_TOKEN meme positions, and
        // projected a second CROSS_ASSET_CANONICAL_OPEN_6659 BUY over their
        // native journal entries. That polluted replay basis/cash and starved
        // learning via false invariant quarantines. Never repair Solana-token
        // inventory through the cross-asset projector.
        val positions = (CanonicalPositionAuthority6441.openPositions() +
            CanonicalPositionAuthority6441.closedPositions())
            .filter { it.mode.equals("paper", true) && it.assetClass != AssetClass.SOLANA_TOKEN }
            .associateBy { it.positionId }
        if (positions.isEmpty()) return true

        // V5.0.7521 — do not create an OPEN journal basis for an historical
        // CLOSED cross-asset row until durable terminal economics prove that basis
        // can also be closed. 7518 carried a ~40.64 SOL replay open-cost delta while
        // the current canonical account conserved exactly; unconditional historical
        // OPEN projection was capable of creating permanent replay-only inventory.
        val typedEvents = EconomicEventSchema6464.snapshot()
            .filter { it.mode.equals("paper", true) && positions.containsKey(it.positionId) }
            .sortedBy { it.atMs }
        val buys8077 = typedEvents.filterIsInstance<EconomicEventSchema6464.Buy>().groupBy { it.positionId }
        val sells8077 = typedEvents.filterIsInstance<EconomicEventSchema6464.Sell>().groupBy { it.positionId }
        val positionsWithDurableSell7521 = typedEvents
            .filterIsInstance<EconomicEventSchema6464.Sell>()
            .mapTo(HashSet()) { it.positionId }
        var projectedRows9528 = 0
        val durableBatch9536 = ArrayList<Trade>(HISTORY_REPAIR_JOURNAL_BATCH_9528)
        val historicalAtomicKeys9528 = HashSet<String>()
        positions.values.forEach { p ->
            if (p.lifecycle != CanonicalPositionAuthority6441.Lifecycle.CLOSED ||
                p.positionId in positionsWithDurableSell7521
            ) {
                // Position.feesSol includes exits after a close/partial. Reusing
                // it on BUY charges those exit fees twice in journal replay.
                val entryFees8077 = historicalEntryFees8077(p.entryCostSol, p.originalQtyRaw,
                    p.feesSol, p.soldCostBasisSol, p.originalQtyRaw - p.remainingQtyRaw,
                    buys8077[p.positionId].orEmpty(), sells8077[p.positionId].orEmpty())
                if (entryFees8077 != null) {
                    val eventId9528 = "PAPER6486:OPEN:${p.positionId}"
                    val wasDurable9528 = TradeHistoryStore.isDurableEconomicEvent7371(eventId9528)
                    if (!wasDurable9528) {
                        historicalAtomicKeys9528.add(eventId9528)
                        PaperEconomicAtomicCommit6632.markHistoricalRepairKey9528(eventId9528)
                    }
                    ensureOpenProjection6659(p.copy(feesSol = entryFees8077), durableBatch9536)
                    if (!wasDurable9528) {
                        projectedRows9528++
                        if (!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)) return false
                    }
                }
                else PipelineHealthCollector.labelInc("HISTORY_ENTRY_FEE_UNPROVEN_8077")
            } else try {
                PipelineHealthCollector.labelInc("HISTORY_OPEN_PROJECTION_WITHHELD_NO_TERMINAL_7521")
            } catch (_: Throwable) {}
        }
        val buyByPosition = typedEvents.filterIsInstance<EconomicEventSchema6464.Buy>()
            .associateBy { it.positionId }
        val sellSequence = mutableMapOf<String, Long>()
        typedEvents.filterIsInstance<EconomicEventSchema6464.Sell>().forEach { sell ->
            val position = positions[sell.positionId] ?: return@forEach
            // Sequence belongs to the durable stream, not to the subset still
            // missing from the journal on this repair pass.
            val sequence = (sellSequence[sell.positionId] ?: 0L) + 1L
            sellSequence[sell.positionId] = sequence
            val eventId = sell.idempotencyKey.ifBlank {
                "PAPER6486:SELL:${sell.positionId}:${sell.atMs}"
            }
            // V5.0.7516 — durable journal proof means this historical
            // projection already completed on a prior reconciliation pass.
            // Check before reopening/stamping the volatile canonical event.
            if (TradeHistoryStore.isDurableEconomicEvent7371(eventId)) {
                try {
                    PipelineHealthCollector.labelInc("HISTORY_REPAIR_DURABLE_EVENT_REUSED_7516")
                } catch (_: Throwable) {}
                return@forEach
            }
            historicalAtomicKeys9528.add(eventId)
            PaperEconomicAtomicCommit6632.markHistoricalRepairKey9528(eventId)
            val scale = position.quantityScale.coerceIn(0, 18)
            val soldQty = try { sell.soldQty.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
            val remainingQty = try { sell.remainingQty.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
            val originalQty = try { position.originalQtyRaw.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
            // Trade.price is USD/token. SOL proceeds divided by token quantity
            // are SOL/token and cannot be substituted for a USD exit mark.
            // Preserve unknown historical pricing rather than using entry price
            // or today's SOL rate to manufacture a terminal observation.
            val exitPrice = historicalExitPriceUsd7687(
                sell.exitPriceUsd, sell.grossProceedsSol, soldQty, sell.solUsdAtExit,
            )
            try {
                PipelineHealthCollector.labelInc(
                    if (exitPrice > 0.0) "HISTORY_EXIT_USD_BASIS_RESTORED_7687"
                    else "HISTORY_EXIT_USD_BASIS_UNKNOWN_7687"
                )
            } catch (_: Throwable) {}

            CanonicalEconomicEvent6635.openEvent(CanonicalEconomicEvent6635.Event(
                economicEventId = eventId, positionId = sell.positionId,
                mint = sell.mint, canonicalMint = ExecutorCanonicalMirror6442.canonicalMint(sell.mint),
                symbol = sell.symbol, mode = "paper", lane = position.lane,
                side = if (sell.partial) CanonicalEconomicEvent6635.Side.PARTIAL_SELL else CanonicalEconomicEvent6635.Side.SELL,
                timestampMs = sell.atMs, qtyRaw = sell.soldQty, decimals = scale,
                executionPriceUsd = exitPrice,
                executionPriceSol = (sell.grossProceedsSol / soldQty)
                    .takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                notionalSol = sell.grossProceedsSol, feeSol = sell.exitFeesSol,
                cashDeltaSol = sell.grossProceedsSol - sell.exitFeesSol,
                positionQtyDeltaRaw = sell.soldQty.negate(),
                realizedPnlDeltaSol = sell.realizedPnlSol - sell.exitFeesSol,
                terminalFillIndex = sequence.toInt(),
            ))
            val fillId = FillLotLedger6504.recordSellFill(
                mint = sell.mint, lotId = eventId, qtyTokenRaw = sell.soldQty,
                lamports = BigInteger.valueOf((sell.grossProceedsSol.coerceAtLeast(0.0) * 1_000_000_000.0).toLong()),
                finalized = true, isPaper = true, source = position.lane,
                note = "cryptoHistory.repair6659",
            )
            listOf(CanonicalEconomicEvent6635.Store.POSITION, CanonicalEconomicEvent6635.Store.LEDGER,
                CanonicalEconomicEvent6635.Store.TERMINAL_EXEC).forEach {
                CanonicalEconomicEvent6635.markCommitted(eventId, it, "repairCryptoHistory6659")
            }
            if (fillId > 0L) CanonicalEconomicEvent6635.markCommitted(
                eventId, CanonicalEconomicEvent6635.Store.FILL_LOT, "repairCryptoHistory6659")
            // V5.0.7050 — honour the verdict (see quantityReconcile6666 above).
            if (PaperEconomicAtomicCommit6632.stampLedger(
                    eventId, sell.mint,
                    if (sell.partial) PaperEconomicAtomicCommit6632.Side.PARTIAL_SELL
                    else PaperEconomicAtomicCommit6632.Side.SELL,
                    "CanonicalPaperTransaction6486.historyProjection6660",
                ) == PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED
            ) {
                // V5.0.9536 — a ledger stamp precedes the asynchronous journal
                // write. If that write was rejected, timed out or the process
                // died before SQLite committed it, the old branch skipped this
                // SELL forever on every retry. Only a durable journal leg may
                // retire the exact repair row; otherwise reuse the stamp and
                // submit the same immutable receipt again.
                if (TradeHistoryStore.isDurableEconomicEvent7371(eventId)) {
                    try { PipelineHealthCollector.labelInc("ATOMIC_COMMIT_REPAIR_SKIPPED_ALREADY_STAMPED_7050") } catch (_: Throwable) {}
                    return@forEach
                }
                try { PipelineHealthCollector.labelInc("HISTORY_REPAIR_LEDGER_STAMP_RETRY_9536") } catch (_: Throwable) {}
            }
            val buy = buyByPosition[sell.positionId]
            val grossPnl = sell.grossProceedsSol - sell.allocatedCostBasisSol
            durableBatch9536.add(Trade(
                side = if (sell.partial) "PARTIAL_SELL" else "SELL", mode = "paper",
                sol = sell.grossProceedsSol, price = exitPrice, ts = sell.atMs,
                reason = "CROSS_ASSET_HISTORY_REPAIR_6660", pnlSol = grossPnl,
                pnlPct = sell.realizedReturnPct, feeSol = sell.exitFeesSol,
                netPnlSol = grossPnl - sell.exitFeesSol, tradingMode = position.lane,
                tradingModeEmoji = "🪙", mint = sell.mint, proofState = "PAPER_SIMULATED",
                positionId = sell.positionId, entryTsMs = buy?.atMs ?: position.openedAtMs,
                entryPriceSnapshot = buy?.fillPrice ?: position.entryPriceUsd,
                entryQtyToken = originalQty, entryCostSol = buy?.executedCostSol ?: position.entryCostSol,
                entryDecimals = scale, soldQtyToken = soldQty, remainingQtyToken = remainingQty,
                entryRawQty = position.originalQtyRaw, canonicalConsumedRaw = sell.soldQty,
                remainingRawQty = sell.remainingQty, tokenDecimals = scale,
                partialSequence = sequence, soldCostBasisSol = sell.allocatedCostBasisSol,
                grossProceedsSol = sell.grossProceedsSol, economicEventId = eventId,
            ))
            projectedRows9528++
            if (!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)) return false
        }
        // Flush a short final batch as well. This leaves no large writer tail for
        // the screen/restart phase even when the row count is not a multiple of 32.
        if (projectedRows9528 % HISTORY_REPAIR_JOURNAL_BATCH_9528 != 0 &&
            !paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536, force = true)
        ) return false
        if (projectedRows9528 > 0) {
            // The account is intentionally incomplete between repair batches.
            // Publishing there produced thousands of false split-ledger
            // divergences and repeatedly rebuilt the same growing history in
            // 9527. Publish once, only after every projected leg is durable.
            try { JournalEconomicAuthority6616.refreshAfterDurableJournal() } catch (_: Throwable) {}
            try { SettlementWake9472.paper.settled() } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("HISTORY_REPAIR_AUTHORITY_PUBLISHED_ONCE_9528") } catch (_: Throwable) {}
        }
        PaperEconomicAtomicCommit6632.finishHistoricalRepairKeys9528(historicalAtomicKeys9528)
        try {
            PipelineHealthCollector.labelInc("CRYPTO_HISTORY_REPROJECTED_6659")
            PipelineHealthCollector.labelInc("CROSS_ASSET_HISTORY_REPROJECTED_6660")
            PipelineHealthCollector.labelInc("PAPER_CANONICAL_HISTORY_REPROJECTED_6692")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.9528 — cap the max-history repair's durable writer tail. 5.0.9527
     * enqueued 8,192 journal rows in one burst; the emulator reached 256/256 MB,
     * 366 threads and 132 s of blocking GC before MainActivity could inflate.
     * Every batch remains exact and FIFO. A failed boundary stops this pass so
     * the existing reconciler retry resumes from durable event ids instead of
     * manufacturing success or allowing an unbounded queue. The timeout covers
     * the measured cold-start writer backlog; it is not an acceptance grace.
     */
    private fun paceHistoryRepairJournal9528(
        projected: Int,
        durableBatch9536: MutableList<Trade>,
        force: Boolean = false,
    ): Boolean {
        if (projected <= 0 || (!force && projected % HISTORY_REPAIR_JOURNAL_BATCH_9528 != 0)) return true
        // V5.0.9536 — the 9535 device witness persisted 4,096 BUYs and only
        // ~2,160 SELLs in 120 seconds because every restored row was its own
        // SQLite transaction. The acceptance report therefore observed a
        // moving half-account (seed_sell_2135 OPEN), not a reconciled cohort.
        // Commit the existing bounded 32-row unit as one SQLite transaction.
        // The method returns only after all rows are durable and journal-stamped;
        // it neither drops rows nor lengthens the witness timeout.
        val reached = TradeHistoryStore.recordHistoricalRepairBatch9536(
            durableBatch9536.toList(),
            timeoutMs = HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531,
        )
        try {
            PipelineHealthCollector.labelInc(
                if (reached) "HISTORY_REPAIR_JOURNAL_BATCH_DURABLE_9528"
                else "HISTORY_REPAIR_JOURNAL_BATCH_TIMEOUT_9528"
            )
        } catch (_: Throwable) {}
        if (reached) {
            durableBatch9536.clear()
            // Per-row and per-batch authority refresh are deliberately
            // suppressed. repairCryptoHistory6659 publishes once after every
            // projected leg has crossed an exact durable boundary.
            try { Thread.sleep(HISTORY_REPAIR_PACE_MS_9528) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return reached
    }

    internal fun historicalEntryFees8077(
        entryCost: Double, originalRaw: BigInteger, totalFees: Double,
        soldBasis: Double, soldRaw: BigInteger,
        buys: List<EconomicEventSchema6464.Buy>, sells: List<EconomicEventSchema6464.Sell>,
    ): Double? {
        if (!entryCost.isFinite() || entryCost < 0.0 || !totalFees.isFinite() || totalFees < 0.0 ||
            !soldBasis.isFinite() || soldBasis < 0.0 || originalRaw.signum() < 0 || soldRaw.signum() < 0 ||
            soldRaw > originalRaw ||
            buys.any { !it.executedCostSol.isFinite() || it.executedCostSol < 0.0 || it.filledQty.signum() < 0 ||
                !it.entryFeesSol.isFinite() || it.entryFeesSol < 0.0 } ||
            sells.any { !it.allocatedCostBasisSol.isFinite() || it.allocatedCostBasisSol < 0.0 ||
                it.soldQty.signum() < 0 || !it.exitFeesSol.isFinite() || it.exitFeesSol < 0.0 }) return null
        if (buys.isNotEmpty() && kotlin.math.abs(buys.sumOf { it.executedCostSol } - entryCost) <= 1e-9 &&
            buys.fold(BigInteger.ZERO) { n, b -> n + b.filledQty } == originalRaw &&
            buys.all { it.entryFeesSol.isFinite() && it.entryFeesSol >= 0.0 }) return buys.sumOf { it.entryFeesSol }.takeIf { it.isFinite() }
        // A truncated BUY prefix can still be recovered from complete exit fees.
        if (kotlin.math.abs(sells.sumOf { it.allocatedCostBasisSol } - soldBasis) > 1e-9 ||
            sells.fold(BigInteger.ZERO) { n, s -> n + s.soldQty } != soldRaw ||
            sells.any { !it.exitFeesSol.isFinite() || it.exitFeesSol < 0.0 }) return null
        return (totalFees - sells.sumOf { it.exitFeesSol }).takeIf { it.isFinite() && it >= -1e-12 }?.coerceAtLeast(0.0)
    }

    fun open(positionId: String, mint: String, symbol: String, lane: String, source: String,
             costSol: Double, feeSol: Double = 0.0, qtyRaw: BigInteger = syntheticUnit,
             decimals: Int = 9, entryScore: Int = 0, tactic: String = lane,
             quantityScale: Int = decimals,
             // V5.0.6525 §ASSET_CLASS_AXIS + §ENTRY_PRICE_PROPAGATION —
             // Operator audit Feb 2026: the paper bridge threw away
             // signal.price and forced 1e9 qty @ 9 decimals on every
             // asset class. ForexTrader.open() then produced canonical
             // rows with entryPriceUsd=0.0, mark=0.0, and the exit
             // scheduler queued Birdeye lookups on "GBPJPY". Accept the
             // asset class, the real entry price, and the price-source
             // metadata so the canonical row is economically valid on
             // non-Solana assets. Defaults preserve the pre-6525 SOL
             // token behaviour.
             assetClass: AssetClass = AssetClass.SOLANA_TOKEN,
             entryPriceUsd: Double = 0.0,
             entryPriceSource: String = "",
             entryPoolAddress: String = "",
             entryDex: String = "",
             executionIntent: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent? = null): Result = settleDispatchedOpen7809(assetClass, executionIntent, mint) { lock.withLock {
        // V5.0.7388 — the pre-loop journal reconcile now runs in the background; no
        // paper OPEN before its first attempt (exits are not gated). This is the same
        // guarantee the inline call gave, without holding up the first cycle.
        // V5.0.8184 — no paper position is opened while the runtime is LIVE.
        if (!com.lifecyclebot.engine.LiveNoPaper8184.paperEntryAllowed8184("CANONICAL_PAPER_OPEN:$source")) return@withLock Result(false, positionId, "LIVE_NO_PAPER_8184")
        if (!firstReconcileAttempted7388) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PAPER_OPEN_DEFERRED_PRELOOP_RECONCILE_7388") } catch (_: Throwable) {}
            return@withLock Result(false, positionId, "PAPER_PRELOOP_RECONCILE_PENDING_7388")
        }
        // V5.0.8093 — resolve one authoritative intent ONCE. A recovered
        // pending intent must also receive the terminal result after a fill.
        // Previously validation used the recovered intent but confirmation
        // only used executionIntent?, leaving PAPER dispatches nonterminal.
        val authorizedIntent8093 = if (assetClass != AssetClass.SOLANA_TOKEN)
            (executionIntent ?: CanonicalEntryAuthority6551.findPending(mint, "PAPER"))
        else null
        // V5.0.6551 — every non-Solana paper open must be authorized before
        // debit. Missing/mismatched intent is rejected without mutation.
        if (assetClass != AssetClass.SOLANA_TOKEN) {
            val intent = authorizedIntent8093
                ?: return@withLock Result(false, positionId, "MISSING_CANONICAL_EXECUTION_INTENT")
            if (intent.assetClassTag != assetClass.tag || intent.mint != mint || intent.candidateVersion <= 0L || !intent.fdgAllowed ||
                intent.authoritativeSignal.uppercase() != "BUY" ||
                intent.fdgVerdict.uppercase() !in setOf("BUY", "PROBE_ONLY") ||
                intent.resolvedSize <= 0.0 || kotlin.math.abs(intent.resolvedSize - costSol) > 1e-9 ||
                intent.mode.uppercase() != "PAPER")
                return@withLock Result(false, positionId, "CANONICAL_EXECUTION_INTENT_MISMATCH")
            CanonicalEntryAuthority6551.markDispatch(intent)
        }
        if (positionId.isBlank() || mint.isBlank() || !costSol.isFinite() || costSol <= 0.0 ||
            !feeSol.isFinite() || feeSol < 0.0 || qtyRaw <= BigInteger.ZERO)
            return@withLock Result(false, positionId, "INVALID_OPEN")
        // V5.0.7258 — non-Solana assets are priced in USD per unit. The old
        // default (1e9 raw @ scale 9) meant "one whole unit" regardless of
        // notional: spending ~$1 on a $900 stock was recorded as owning one
        // $900 share, which inflated canonical openMV and the Main hero by
        // hundreds of times. Derive the fractional quantity from the actual
        // economic identity before any cash or position mutation:
        //
        //   qty = costSol * SOL/USD / assetPriceUsd
        //
        // Explicit quantities (CryptoAlt and typed tests) remain authoritative.
        val usesLegacySyntheticQty7258 = assetClass != AssetClass.SOLANA_TOKEN &&
            qtyRaw == syntheticUnit && decimals == 9 && quantityScale == 9
        val effectiveQtyRaw7258 = if (usesLegacySyntheticQty7258) {
            val solUsd7258 = try {
                // V5.0.8418 — the fresh (<= 5 min) observed rate only; a stale last-known is unknown.
                com.lifecyclebot.engine.SolUsd8418.liveOrNull()?.takeIf {
                    it.isFinite() && it in 20.0..5_000.0
                } ?: 0.0
            } catch (_: Throwable) { 0.0 }
            if (!entryPriceUsd.isFinite() || entryPriceUsd <= 0.0 || solUsd7258 <= 0.0) {
                try {
                    PipelineHealthCollector.labelInc("CROSS_ASSET_QUANTITY_WITNESS_MISSING_7258")
                    ForensicLogger.lifecycle(
                        "CROSS_ASSET_QUANTITY_WITNESS_MISSING_7258",
                        "assetClass=${assetClass.tag} symbol=$symbol costSol=$costSol " +
                            "entryPriceUsd=$entryPriceUsd solUsd=$solUsd7258 action=refuse_before_debit",
                    )
                } catch (_: Throwable) {}
                return@withLock Result(false, positionId, "CROSS_ASSET_QUANTITY_WITNESS_MISSING_7258")
            }
            try {
                CanonicalRawQuantityAuthority6520.paperRawFromEconomics(
                    costSol.toString(), solUsd7258.toString(), entryPriceUsd.toString(), quantityScale,
                )
            } catch (_: Throwable) { BigInteger.ZERO }
        } else qtyRaw
        if (effectiveQtyRaw7258 <= BigInteger.ZERO) {
            return@withLock Result(false, positionId, "CROSS_ASSET_QUANTITY_INVALID_7258")
        }
        if (CanonicalPositionAuthority6441.getPosition(positionId) != null)
            return@withLock Result(false, positionId, "POSITION_EXISTS")
        val incomingMode6605 = "paper"
        val duplicateOpenSameMode6605 = try {
            CanonicalPositionAuthority6441.openPositions().any { p ->
                p.mode.equals(incomingMode6605, ignoreCase = true) &&
                    com.lifecyclebot.perps.CryptoMintOccupancy9769.samePaperAsset(p.mint, p.assetClass, mint, assetClass)
            }
        } catch (_: Throwable) { false }
        if (duplicateOpenSameMode6605) {
            try {
                PipelineHealthCollector.labelInc("CANONICAL_SAME_MINT_OCCUPANCY_BLOCK_6605")
                PipelineHealthCollector.labelInc("CANONICAL_SAME_MINT_OCCUPANCY_BLOCK_6605_${lane.uppercase()}")
                ForensicLogger.lifecycle(
                    "CANONICAL_SAME_MINT_OCCUPANCY_BLOCK_6605",
                    "mint=${mint.take(10)} lane=$lane positionId=${positionId.take(24)} mode=$incomingMode6605 action=refuse_duplicate_open",
                )
            } catch (_: Throwable) {}
            return@withLock Result(false, positionId, "CANONICAL_SAME_MINT_ALREADY_OPEN_POSITION_6605")
        }
        val idem = "PAPER6486:OPEN:$positionId"
        if (!PaperAccountLedger6430.onBuyAtomic6632(costSol, feeSol, mint, idem))
            return@withLock Result(false, positionId, "INSUFFICIENT_CANONICAL_CASH")
        val opened = CanonicalPositionAuthority6441.openPosition(
            idempotencyKey = idem, positionId = positionId, mint = mint, symbol = symbol,
            lane = lane, runId = positionId.substringAfterLast(':', positionId),
            entryCostSol = costSol, openedQtyRaw = effectiveQtyRaw7258, tokenDecimals = decimals,
            feesSol = feeSol, paperMode = false, modeOverride = "paper", quantityScale = quantityScale,
            entryPriceUsd = entryPriceUsd, entryPriceSource = entryPriceSource,
            entryPoolAddress = entryPoolAddress, entryDex = entryDex,
            assetClass = assetClass)
        if (opened != CanonicalPositionAuthority6441.MutateResult.APPLIED) {
            PaperAccountLedger6430.rollbackBuy(costSol, feeSol, "PAPER6486_OPEN_$opened")
            return@withLock Result(false, positionId, "POSITION_$opened")
        }
        CanonicalLotQuantity6464.onBuyFilled(positionId, mint, effectiveQtyRaw7258)
        PositionStateLedger6454.onEntry(positionId)
        SellQtyBoundaryClamp6427.syncAuthoritativeRaw(positionId, effectiveQtyRaw7258, effectiveQtyRaw7258)
        // V5.0.6850 §OPEN_WROTE_SOL_PER_RAW_UNIT_INTO_A_USD_PRICE_FIELD — recordBuy's
        // fillPrice argument is a USD-per-token price, and add() below already resolves
        // it correctly (`if (addedEntryPriceUsd > 0.0 && isFinite) addedEntryPriceUsd else
        // addedCostSol / addedQtyRaw`). open() ignored its own entryPriceUsd parameter and
        // always wrote costSol / qtyRaw — SOL per RAW base unit — into that field, despite
        // the V5.0.6525 header on that parameter stating its purpose is exactly this
        // propagation "so the canonical row is economically valid on non-Solana assets".
        //
        // Consequence: replayFillPriceUnitOk6541 sanity-checks the implied SOL/USD ratio
        // (fillPrice * decodedQty / costSol must land in [5, 10000]). A SOL-per-raw-unit
        // value collapses that ratio by 10^scale, so the check failed for effectively every
        // open. Operator 5.0.6846 shows the two counters moving together 1:1 —
        // REPLAY_FILL_PRICE_UNIT_REJECTED_6541 = 205 and LEGACY_REPLAY_QUARANTINED_6630 =
        // 205 — which is journalPositions=52 vs canonicalPositions=43 and the
        // FORENSIC_QUANTITY_DELTA_6647 spread.
        //
        // Forward-only: this stops new opens entering the quarantined population. It does
        // not reconcile the 205 already written, which needs an operator-authorised basis
        // audit (LegacyReplayIsolation6630.setMigrationAuthorized6630 is closed by explicit
        // directive) and is deliberately not automated here.
        val fillPriceUsd6850 = if (entryPriceUsd > 0.0 && entryPriceUsd.isFinite())
            entryPriceUsd else costSol / effectiveQtyRaw7258.toDouble()
        EconomicEventSchema6464.recordBuy("paper", positionId, mint, symbol, idem, costSol,
            effectiveQtyRaw7258, fillPriceUsd6850, feeSol, decimals, quantityScale,
            lane = lane, assetClassTag = assetClass.tag)
        EntryStrategySnapshot6450.setEntry(EntryStrategySnapshot6450.Snapshot(
            positionId, mint, lane, "", tactic, "", "", source, entryScore, 0.0, 0.0,
            System.currentTimeMillis(), "",
            entryMarketRegime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" },
            assetClassTag = assetClass.tag))
        CanonicalMintOccupancyRegistry6464.markOpen("paper", mint, symbol, source)
        CanonicalPositionAuthority6441.getPosition(positionId)?.let { ensureOpenProjection6659(it) }
        try { PipelineHealthCollector.labelInc("PAPER_TRANSACTION_OPEN_COMMITTED_6486") } catch (_: Throwable) {}
        if (assetClass != AssetClass.SOLANA_TOKEN) {
            authorizedIntent8093?.let { CanonicalEntryAuthority6551.markConfirmed(it, positionId) }
        }
        try {
            if (usesLegacySyntheticQty7258) {
                PipelineHealthCollector.labelInc("CROSS_ASSET_QUANTITY_DERIVED_FROM_NOTIONAL_7258")
            }
            PipelineHealthCollector.labelInc("CANONICAL_BUY_JOURNAL_PROJECTED_6543")
            ForensicLogger.lifecycle(
                "CANONICAL_BUY_JOURNAL_PROJECTED_6543",
                "assetClass=${assetClass.tag} symbol=$symbol positionId=$positionId costSol=$costSol entryPriceUsd=$entryPriceUsd source=$source",
            )
        } catch (_: Throwable) {}
        Result(true, positionId, "OPEN_COMMITTED")
    } }

    /**
     * V5.0.7809 §DISPATCHED_PAPER_OPEN_NEVER_TERMINATED (Field Manual L39 —
     * every order you send must end in a known fill or a known failure).
     *
     * open() marks a non-Solana intent DISPATCHED before its validation,
     * quantity-witness, duplicate-occupancy and cash checks. Each of those
     * returns Result(false) without a terminal mark, and the Forex, Metals,
     * Commodities and PerpsTraderAI callers simply `return` on !applied. The
     * attempt stayed dispatched-but-non-terminal for the 10-minute dispatched
     * TTL, which is exactly J_DISPATCH_TERMINAL_CARDINALITY. Settle it here:
     * a rejected paper open whose intent this call dispatched is FAILED with
     * the real rejection reason. Pre-dispatch rejections (missing/mismatched
     * intent, preloop reconcile) are untouched — they were never dispatched.
     */
    private inline fun settleDispatchedOpen7809(
        assetClass: AssetClass,
        explicitIntent: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent?,
        mint: String,
        block: () -> Result,
    ): Result {
        val result = block()
        if (!result.applied && assetClass != AssetClass.SOLANA_TOKEN) try {
            val intent = explicitIntent ?: CanonicalEntryAuthority6551.findPending(mint, "PAPER")
            if (intent != null && CanonicalEntryAuthority6551.isDispatchedNonTerminal7809(intent.attemptId)) {
                CanonicalEntryAuthority6551.markFailed(intent, result.reason)
                PipelineHealthCollector.labelInc("PAPER_DISPATCHED_OPEN_REJECT_SETTLED_7809")
            }
        } catch (_: Throwable) {}
        return result
    }

    fun add(positionId: String, mint: String, symbol: String, addedCostSol: Double,
            addedFeeSol: Double = 0.0, addedQtyRaw: BigInteger = syntheticUnit,
            addedEntryPriceUsd: Double = 0.0,
            quantityScale: Int = 9): Result = lock.withLock {
        // V5.0.8184 — no paper add (debit) while the runtime is LIVE.
        if (!com.lifecyclebot.engine.LiveNoPaper8184.paperEntryAllowed8184("CANONICAL_PAPER_ADD")) return@withLock Result(false, positionId, "LIVE_NO_PAPER_8184")
        val pos = CanonicalPositionAuthority6441.getPosition(positionId)
            ?: return@withLock Result(false, positionId, "UNKNOWN_POSITION")
        if (!addedCostSol.isFinite() || addedCostSol <= 0.0 || addedQtyRaw <= BigInteger.ZERO)
            return@withLock Result(false, positionId, "INVALID_ADD")
        val idem = "PAPER6486:ADD:$positionId:${pos.originalQtyRaw}"
        if (!PaperAccountLedger6430.onBuyAtomic6632(addedCostSol, addedFeeSol, mint, idem))
            return@withLock Result(false, positionId, "INSUFFICIENT_CANONICAL_CASH")
        val applied = CanonicalPositionAuthority6441.addToPosition6486(
            idem, positionId, addedCostSol, addedQtyRaw, addedFeeSol, addedEntryPriceUsd)
        if (applied != CanonicalPositionAuthority6441.MutateResult.APPLIED) {
            PaperAccountLedger6430.rollbackBuy(addedCostSol, addedFeeSol, "PAPER6486_ADD_$applied")
            return@withLock Result(false, positionId, "POSITION_$applied")
        }
        CanonicalLotQuantity6464.onBuyFilled(positionId, mint, addedQtyRaw)
        CanonicalPositionAuthority6441.getPosition(positionId)?.let { updated6498 ->
            PositionStateLedger6454.onEntry(positionId)
            SellQtyBoundaryClamp6427.syncAuthoritativeRaw(positionId, updated6498.originalQtyRaw, updated6498.remainingQtyRaw)
        }
        val fillPrice6539 = if (addedEntryPriceUsd > 0.0 && addedEntryPriceUsd.isFinite())
            addedEntryPriceUsd else addedCostSol / addedQtyRaw.toDouble()
        EconomicEventSchema6464.recordBuy("paper", positionId, mint, symbol, idem, addedCostSol,
            addedQtyRaw, fillPrice6539, addedFeeSol, tokenDecimals = quantityScale, quantityScale = quantityScale)
        val updated = CanonicalPositionAuthority6441.getPosition(positionId)
        fun displayAdded(raw: BigInteger): Double = try {
            raw.toBigDecimal().movePointLeft(quantityScale.coerceIn(0, 18)).toDouble()
        } catch (_: Throwable) { 0.0 }
        TradeHistoryStore.recordTrade(Trade(
            side = "BUY", mode = "paper", sol = addedCostSol,
            price = fillPrice6539.coerceAtLeast(0.000000000001),
            ts = System.currentTimeMillis(), reason = "CANONICAL_POSITION_ADD_6660",
            feeSol = addedFeeSol, tradingMode = pos.lane, tradingModeEmoji = "🪙",
            mint = mint, proofState = "PAPER_SIMULATED",
            positionId = positionId, entryTsMs = pos.openedAtMs,
            entryPriceSnapshot = fillPrice6539.coerceAtLeast(0.000000000001),
            entryQtyToken = displayAdded(addedQtyRaw),
            remainingQtyToken = displayAdded(updated?.remainingQtyRaw ?: BigInteger.ZERO),
            entryCostSol = addedCostSol, entryDecimals = quantityScale,
            entryRawQty = addedQtyRaw,
            remainingRawQty = updated?.remainingQtyRaw ?: BigInteger.ZERO,
            tokenDecimals = quantityScale,
            entryPriceSource = pos.entryPriceSource,
            entryPoolAddress = pos.entryPoolAddress,
            economicEventId = idem,
        ))
        try { PipelineHealthCollector.labelInc("PAPER_TRANSACTION_ADD_COMMITTED_6486") } catch (_: Throwable) {}
        Result(true, positionId, "ADD_COMMITTED")
    }

    data class PartialResult(
        val applied: Boolean, val positionId: String, val reason: String,
        val operationId: String = "", val partialSequence: Long = 0L,
        val remainingCostSol: Double = 0.0, val realizedPnlSol: Double = 0.0,
    )

    fun partial(positionId: String, mint: String, symbol: String, fraction: Double,
                currentPnlPct: Double, feeRate: Double, exitReason: String,
                // V5.0.8418 — the trader's observed exit mark (its own quote units per unit). It never prices the
                // proceeds (those stay basis-derived); it is recorded so the durable row and the journal carry the
                // real exit mark instead of 0 (6660 repair rows) or SOL-per-contract in a USD field (6677 journal).
                exitMarkUsd8418: Double = 0.0): PartialResult = lock.withLock {
        val eligibility6570 = CanonicalPositionAuthority6441.exitEligibility6570(positionId, mint, expectedMode = "paper")
        val pos = eligibility6570.position
            ?: return@withLock PartialResult(false, positionId, eligibility6570.reason)
        if (!eligibility6570.eligible) return@withLock PartialResult(false, positionId, eligibility6570.reason)
        if (fraction <= 0.0 || fraction >= 1.0 ||
            !currentPnlPct.isFinite() || !feeRate.isFinite() || feeRate < 0.0)
            return@withLock PartialResult(false, positionId, "INVALID_PARTIAL")
        val remainingBasis = (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0)
        val soldBasis = remainingBasis * fraction
        val grossProceeds = (soldBasis * (1.0 + currentPnlPct / 100.0)).coerceAtLeast(0.0)
        val fees = grossProceeds * feeRate
        val receipt = CanonicalPaperPartialOperation6510.commit(
            positionId, mint, symbol, fraction, grossProceeds, fees, exitReason,
            // V5.0.7066 — grossProceeds above is `soldBasis x (1 + pnlPct/100)`:
            // SOL times a dimensionless ratio. Declaring that lets 6510 check it
            // with the invariant that fits instead of refusing it for failing a
            // token-quantity reconstruction that cannot exist here. This is the
            // cross-asset path — contract counts, not token balances.
            basisDerivedProceeds7066 = true,
            markPriceUsd7029 = if (exitMarkUsd8418.isFinite() && exitMarkUsd8418 > 0.0) exitMarkUsd8418 else 0.0,
        )
        if (!receipt.applied) return@withLock PartialResult(false, positionId, receipt.reason,
            receipt.operationId, receipt.partialSequence, receipt.postCost, receipt.realizedPnl)
        try { PipelineHealthCollector.labelInc("PAPER_TRANSACTION_PARTIAL_COMMITTED_6566") } catch (_: Throwable) {}
        PartialResult(true, positionId, receipt.reason, receipt.operationId,
            receipt.partialSequence, receipt.postCost, receipt.realizedPnl)
    }

    fun close(positionId: String, mint: String, symbol: String, grossProceedsSol: Double,
              soldQtyRaw: BigInteger? = null, soldCostBasisSol: Double? = null,
              sellFeeSol: Double = 0.0, exitReason: String, terminalSequence: Long,
              expectedRealizedPnlSol6569: Double? = null, leveragedReturnPct6569: Double? = null,
              exitMarkUsd: Double = 0.0,
              expectedOwnerA12: PaperTerminalOwnerA12? = null): Result = lock.withLock {
        if (expectedOwnerA12 != null &&
            !expectedOwnerA12.matches(CanonicalPositionAuthority6441.getPosition(positionId)))
            return@withLock Result(false, positionId, "PAPER_TERMINAL_OWNER_MISMATCH_A12")
        val eligibility6570 = CanonicalPositionAuthority6441.exitEligibility6570(positionId, mint, expectedMode = "paper")
        val pos = eligibility6570.position
            ?: return@withLock Result(false, positionId, eligibility6570.reason)
        if (expectedOwnerA12 != null && !expectedOwnerA12.matches(pos))
            return@withLock Result(false, positionId, "PAPER_TERMINAL_OWNER_MISMATCH_A12")
        if (!eligibility6570.eligible) return@withLock Result(false, positionId, eligibility6570.reason)
        val qty = soldQtyRaw ?: pos.remainingQtyRaw
        val basis = soldCostBasisSol ?: (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0)
        if (qty <= BigInteger.ZERO || qty > pos.remainingQtyRaw || !grossProceedsSol.isFinite() ||
            grossProceedsSol < 0.0 || !basis.isFinite() || basis < 0.0)
            return@withLock Result(false, positionId, "INVALID_CLOSE")
        val observedMark = exitMarkUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val terminal = qty >= pos.remainingQtyRaw
        val staleEmergencyExit6692 = exitReason.startsWith("STALE_QUOTE_EMERGENCY_25PCT_BACKSTOP", ignoreCase = true)
        val effectiveGrossProceeds6692 = if (staleEmergencyExit6692) {
            val boundedGross6692 = (basis * 0.75).coerceAtLeast(0.0)
            val effective6692 = minOf(grossProceedsSol, boundedGross6692)
            EconomicPurityGate6504.markUntrusted(mint, "STALE_QUOTE_UNVERIFIED_EXIT_6692")
            if (kotlin.math.abs(effective6692 - grossProceedsSol) > 1e-9) try {
                PipelineHealthCollector.labelInc("STALE_QUOTE_PAPER_PROCEEDS_CLAMPED_6692")
                ForensicLogger.lifecycle(
                    "STALE_QUOTE_PAPER_PROCEEDS_CLAMPED_6692",
                    "positionId=$positionId mint=${mint.take(10)} basis=$basis proposedGross=$grossProceedsSol boundedGross=$boundedGross6692 effectiveGross=$effective6692 action=synthetic_backstop_cannot_create_profit",
                )
            } catch (_: Throwable) {}
            effective6692
        } else grossProceedsSol
        val canonicalRealizedPnl6569 = effectiveGrossProceeds6692 - basis - sellFeeSol
        val expected6569 = expectedRealizedPnlSol6569
        val return6569 = leveragedReturnPct6569
        val economicallyCappedExpected6569 = expected6569?.coerceAtLeast(-basis)?.minus(sellFeeSol)
        val tolerance6569 = maxOf(0.000001, kotlin.math.abs(economicallyCappedExpected6569 ?: 0.0) * 0.02)
        val arithmeticDivergence6569 = economicallyCappedExpected6569 != null &&
            kotlin.math.abs(canonicalRealizedPnl6569 - economicallyCappedExpected6569) > tolerance6569
        val impossibleZero6569 = return6569 != null && kotlin.math.abs(return6569) > 5.0 && kotlin.math.abs(canonicalRealizedPnl6569) < 0.0005
        if (expected6569 != null && expected6569 < -basis) {
            try {
                PipelineHealthCollector.labelInc("LEVERAGED_TERMINAL_LIMITED_LIABILITY_CAP_6689")
                ForensicLogger.lifecycle(
                    "LEVERAGED_TERMINAL_LIMITED_LIABILITY_CAP_6689",
                    "positionId=$positionId symbol=$symbol basis=$basis rawExpected=$expected6569 settleableExpected=$economicallyCappedExpected6569 returnPct=$return6569",
                )
            } catch (_: Throwable) {}
        }
        if (arithmeticDivergence6569 || impossibleZero6569) {
            CanonicalPerformanceFilter6395.quarantine(positionId, CanonicalPerformanceFilter6395.QuarantineReason.REPLAY_UNIT_MISMATCH)
            PaperLearningEligibility6519.record(mint, positionId, false, "LEVERAGED_TERMINAL_ARITHMETIC_DIVERGENCE_6569")
            try {
                PipelineHealthCollector.labelInc("LEVERAGED_TERMINAL_ARITHMETIC_DIVERGENCE_6569")
                ForensicLogger.lifecycle("LEVERAGED_TERMINAL_ARITHMETIC_DIVERGENCE_6569", "positionId=$positionId symbol=$symbol basis=$basis gross=$grossProceedsSol fee=$sellFeeSol rawExpected=$expected6569 settleableExpected=$economicallyCappedExpected6569 realized=$canonicalRealizedPnl6569 returnPct=$return6569 action=settle_but_quarantine_learning")
            } catch (_: Throwable) {}
        }
        val r = CanonicalPaperTerminalBridge6469.finalizeSell(
            positionId = positionId, mint = mint, symbol = symbol,
            generation = pos.openedAtMs, sellSig = "PAPER6486:$positionId:$terminalSequence",
            soldQtyRaw = qty, preRemainingRaw = pos.remainingQtyRaw,
            preRemainingCostBasisSol = (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0),
            grossProceedsSol = effectiveGrossProceeds6692, soldCostBasisSol = basis,
            feesSol = sellFeeSol, lane = pos.lane, exitReason = exitReason,
            terminal = terminal, directPositionMutation6486 = true,
            exitPriceUsd7032 = observedMark, basisDerivedProceeds8083 = true,
        )
        if (!r.applied) {
            // V5.0.9017 — a terminal sale the books refuse every time is counted by reason, and the lot retired once it persists
            if (terminal) try { PaperRetire9017.onTerminalRefused9017(positionId, r.reason) } catch (_: Throwable) {}
            return@withLock Result(false, positionId, r.reason)
        }
        if (terminal) try { PaperRetire9017.onTerminalApplied9017(positionId) } catch (_: Throwable) {}
        recordCloseProjection6659(pos, r, exitReason, terminal, observedMark)
        if (terminal) CanonicalMintOccupancyRegistry6464.markClosed("paper", mint)
        try { PipelineHealthCollector.labelInc(if (terminal) "PAPER_TRANSACTION_CLOSE_COMMITTED_6486" else "PAPER_TRANSACTION_PARTIAL_COMMITTED_6486") } catch (_: Throwable) {}
        Result(
            applied = true,
            positionId = positionId,
            reason = if (terminal) "CLOSE_COMMITTED" else "PARTIAL_COMMITTED",
            economicEventId = r.economicEventId,
            grossProceedsSol = r.grossProceedsSol,
            soldCostBasisSol = r.soldCostBasisSol,
            feesSol = r.feesSol,
            canonicalConsumedRaw = r.canonicalConsumedRaw,
            preRemainingRaw = r.preRemainingRaw,
            postRemainingRaw = r.postRemainingRaw,
            tokenDecimals = r.tokenDecimals,
        )
    }

    private fun recordCloseProjection6659(
        position: CanonicalPositionAuthority6441.Position,
        receipt: CanonicalPaperTerminalBridge6469.Result,
        exitReason: String,
        terminal: Boolean,
        observedMark: Double = 0.0,
    ) {
        if (receipt.economicEventId.isBlank()) return
        val scale = receipt.tokenDecimals.takeIf { it in 0..18 }
            ?: position.quantityScale.coerceIn(0, 18)
        fun tokenQty(raw: BigInteger): Double = try {
            raw.toBigDecimal().movePointLeft(scale).toDouble()
        } catch (_: Throwable) { 0.0 }
        val basis = receipt.soldCostBasisSol
        val gross = receipt.grossProceedsSol
        val fee = receipt.feesSol
        val realized = gross - basis - fee
        val pnlPct = if (basis > 0.0) realized * 100.0 / basis else 0.0
        val soldQty = tokenQty(receipt.canonicalConsumedRaw)
        // The settlement includes collateral and can be leveraged. Only the market mark prices the asset.
        TradeHistoryStore.recordTrade(
            Trade(
                side = if (terminal) "SELL" else "PARTIAL_SELL",
                mode = "paper",
                sol = gross,
                price = observedMark,
                ts = System.currentTimeMillis(),
                reason = exitReason,
                pnlSol = realized,
                pnlPct = pnlPct,
                feeSol = fee,
                netPnlSol = realized,
                tradingMode = position.lane,
                tradingModeEmoji = "🪙",
                mint = position.mint,
                proofState = "PAPER_SIMULATED",
                positionId = position.positionId,
                entryTsMs = position.openedAtMs,
                entryPriceSnapshot = position.entryPriceUsd,
                entryQtyToken = tokenQty(position.originalQtyRaw),
                entryCostSol = position.entryCostSol,
                entryDecimals = scale,
                soldQtyToken = soldQty,
                remainingQtyToken = tokenQty(receipt.postRemainingRaw),
                entryRawQty = position.originalQtyRaw,
                canonicalConsumedRaw = receipt.canonicalConsumedRaw,
                remainingRawQty = receipt.postRemainingRaw,
                tokenDecimals = scale,
                soldCostBasisSol = basis,
                grossProceedsSol = gross,
                economicEventId = receipt.economicEventId,
            )
        )
        try {
            PipelineHealthCollector.labelInc("CROSS_ASSET_ROUND_TRIP_JOURNAL_COMMITTED_6660")
        } catch (_: Throwable) {}
    }

    fun refund(positionId: String, reason: String): Result {
        val pos = CanonicalPositionAuthority6441.getPosition(positionId)
            ?: return Result(false, positionId, "NO_CANONICAL_DEBIT")
        if (pos.mode != "paper") return Result(false, positionId, "NOT_PAPER")
        return refund(positionId, pos.mint, pos.symbol, reason)
    }

    fun refund(positionId: String, mint: String, symbol: String, reason: String): Result {
        val pos = CanonicalPositionAuthority6441.getPosition(positionId)
            ?: return Result(false, positionId, "NO_CANONICAL_DEBIT")
        val basis = (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0)
        return close(positionId, mint, symbol, basis, pos.remainingQtyRaw, basis, 0.0,
            "REFUND:$reason", System.currentTimeMillis())
    }
    data class DuplicateMintRepair6490(val duplicateMints: Int, val refundedLots: Int, val refundedBasisSol: Double, val failures: Int,
                                       val detail8820: String = "-")

    /**
     * V5.0.8820 — which lots a duplicate is made of (CI runtime acceptance on 5.0.8819 failed on duplicateMints=1 after a
     * restore and nothing said which positions, lanes or opening paths they were): per group, each lot's lane, asset class,
     * position id prefix, open time and remaining quantity. Pure; at most [maxGroups] groups.
     */
    internal fun duplicateDetail8820(groups: Collection<List<CanonicalPositionAuthority6441.Position>>, maxGroups: Int = 3): String =
        if (groups.isEmpty()) "-" else groups.take(maxGroups).joinToString(" | ") { lots ->
            lots.first().mint.take(10) + ":" + lots.sortedBy { it.openedAtMs }.joinToString(",") { p ->
                "${p.lane}/${p.assetClass.tag}/${p.positionId.take(18)}/t${p.openedAtMs}/q${p.remainingQtyRaw}/${p.lifecycle}"
            }
        }

    fun refundDuplicateActiveMintLots6490(): DuplicateMintRepair6490 {
        val openPaper9324 = CanonicalPositionAuthority6441.openPositions()
            .filter { it.mode == "paper" && it.remainingQtyRaw > BigInteger.ZERO }
        val unattributed9324 = openPaper9324.filter { CanonicalPositionAuthority6441.isUnattributedCarry9324(it) }
        if (unattributed9324.isNotEmpty()) try {
            PipelineHealthCollector.labelInc("DUPLICATE_REFUND_UNATTRIBUTED_CARRY_WITHHELD_9324")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "DUPLICATE_REFUND_UNATTRIBUTED_CARRY_WITHHELD_9324",
                "lots=${unattributed9324.size} action=retain_unattributed_exposure_no_synthetic_refund",
            )
        } catch (_: Throwable) {}
        val groups = openPaper9324
            .filterNot { CanonicalPositionAuthority6441.isUnattributedCarry9324(it) }
            .groupBy { it.mint }
            .filterValues { it.size > 1 }
        var refunded = 0; var failures = 0; var basisTotal = 0.0
        groups.values.forEach { lots ->
            val keep = lots.minWithOrNull(compareBy<CanonicalPositionAuthority6441.Position> { it.openedAtMs }.thenBy { it.positionId })
            lots.filter { it.positionId != keep?.positionId }.forEach { pos ->
                val basis = (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0)
                val result = CanonicalPaperTerminalBridge6469.finalizeSell(
                    positionId = pos.positionId, mint = pos.mint, symbol = pos.symbol,
                    generation = pos.openedAtMs,
                    sellSig = "INVENTORY_CORRECTION_6490:${pos.positionId}",
                    soldQtyRaw = pos.remainingQtyRaw, preRemainingRaw = pos.remainingQtyRaw,
                    preRemainingCostBasisSol = basis, grossProceedsSol = basis,
                    soldCostBasisSol = basis, feesSol = 0.0, lane = pos.lane,
                    exitReason = "DUPLICATE_SAME_MINT_REFUND_6490", terminal = true,
                    directPositionMutation6486 = true, suppressLearningFanout6490 = true,
                )
                if (result.applied) {
                    recordCloseProjection6659(pos, result, "DUPLICATE_SAME_MINT_REFUND_6490", terminal = true)
                    CanonicalMintOccupancyRegistry6464.markClosed("paper", pos.mint)
                    try { PipelineHealthCollector.labelInc("DUPLICATE_REFUND_JOURNAL_COMMITTED_6689") } catch (_: Throwable) {}
                    refunded++
                    basisTotal += basis
                } else failures++
            }
        }
        if (groups.isNotEmpty()) try {
            PipelineHealthCollector.labelInc("DUPLICATE_SAME_MINT_INVENTORY_REPAIRED_6490")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("DUPLICATE_SAME_MINT_INVENTORY_REPAIRED_6490", "duplicateMints=${groups.size} refundedLots=$refunded refundedBasis=${"%.6f".format(basisTotal)} failures=$failures lots8820=${duplicateDetail8820(groups.values)}")
        } catch (_: Throwable) {}
        return DuplicateMintRepair6490(groups.size, refunded, basisTotal, failures, duplicateDetail8820(groups.values))
    }
}
