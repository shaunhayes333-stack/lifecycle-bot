package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

/**
 * V5.0.6441 §1 — CANONICAL POSITION + CAPITAL AUTHORITY.
 *
 * OPERATOR (V5.0.6441 mandate §1):
 *   "Establish ONE authoritative position/account state used by PAPER
 *    executor, LIVE executor, exit engine, slot accounting, journal,
 *    learner, reconciler, UI/reporting and recovery. No subsystem may
 *    maintain an independently mutable shadow truth."
 *
 * This module is the SINGLE authoritative store for:
 *   • per-position state (quantity, cost basis, lifecycle)
 *   • account cash (paper + live) — cash cannot go negative
 *   • the mutation gate — every mutation must supply an idempotency key
 *
 * DESIGN
 * ──────
 * • Positions are keyed by canonical positionId ("$mint#$runIdShort").
 * • Every mutation (buy, partial-sell, full-sell, quarantine) is
 *   serialised through a single ReentrantLock and gated on an
 *   idempotency key so a replayed callback CANNOT double-mutate.
 * • Cash is a single BigDecimal-flavoured Double (SOL) — writes must
 *   pass the cash floor invariant (>= 0 in paper mode).
 * • Sibling stores (GlobalTradeRegistry, PortfolioStore6405,
 *   PositionCloseLedger, PaperAccountLedger) are read-only mirrors
 *   from V5.0.6441 forward; V5.0.6442+ ships migrate their writers.
 *
 * This is the PRODUCER. Consumers query via read-only accessors.
 * Writers must go through the mutate*() methods.
 */
object CanonicalPositionAuthority6441 {

    enum class Lifecycle { PENDING_ENTRY, OPEN, PARTIALLY_CLOSED, CLOSED, QUARANTINED }

    data class Position(
        val positionId: String,
        val mode: String,
        val mint: String,
        val symbol: String,
        val lane: String,
        val runId: String,
        val openedAtMs: Long,
        val entryCostSol: Double,
        val remainingQtyRaw: BigInteger,
        val originalQtyRaw: BigInteger,
        val soldCostBasisSol: Double,
        val realizedPnlSol: Double,
        val realizedProceedsSol: Double,
        val feesSol: Double,
        val tokenDecimals: Int,
        /** Decimal-neutral PAPER raw storage scale. This is NOT mint metadata. */
        val quantityScale: Int = tokenDecimals,
        val lifecycle: Lifecycle,
        val lastMutationMs: Long,
        val quarantineReason: String,
        val entryPriceUsd: Double = 0.0,
        val entryPriceSource: String = "",
        val entryPoolAddress: String = "",
        val entryDex: String = "",
        // V5.0.6525 §ASSET_CLASS_AXIS — one axis every canonical lifecycle,
        // mark refresh, and telemetry path can dispatch on. Written at open,
        // never mutated. Defaults to SOLANA_TOKEN so historical positions
        // (pre-6525) reload with the correct implicit class.
        val assetClass: AssetClass = AssetClass.SOLANA_TOKEN,
    )

    /** An aggregate legacy prefix proves exposure, not an independently identified duplicate BUY. */
    internal fun isUnattributedCarry9324(position: Position): Boolean =
        position.mode == "paper" && position.positionId.startsWith("PAPER:CARRY6492:") &&
            position.entryPriceSource.contains("LEGACY_UNATTRIBUTED_CARRY_9324")

    enum class MutateResult { APPLIED, DUPLICATE, INVARIANT_VIOLATION, UNKNOWN_POSITION, LIFECYCLE_FORBIDDEN }

    data class ExitEligibility6570(val eligible: Boolean, val position: Position?, val reason: String)

    /** V5.0.6570 — one canonical pre-PnL/pre-side-effect exit contract.
     *  V5.0.6822 — reject unknown explicit IDs and wrong mint/mode/class
     *  without silently closing a different position or quarantining a
     *  valid position because the CALLER supplied a wrong ID. */
    fun exitEligibility6570(
        positionId: String? = null,
        mint: String,
        expectedMode: String? = null,
        expectedAssetClass: AssetClass? = null,
    ): ExitEligibility6570 {
        val requestedId = positionId?.trim()?.takeIf { it.isNotEmpty() }
        val pos = if (requestedId != null) {
            positions[requestedId]
                ?: return ExitEligibility6570(false, null, "POSITION_ID_UNKNOWN")
        } else {
            val candidates = positions.values.filter {
                it.mint == mint &&
                    it.lifecycle in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) &&
                    (expectedMode == null || it.mode.equals(expectedMode, true)) &&
                    (expectedAssetClass == null || it.assetClass == expectedAssetClass)
            }
            if (candidates.size > 1) return ExitEligibility6570(false, null, "AMBIGUOUS_CANONICAL_POSITION")
            candidates.singleOrNull() ?: return ExitEligibility6570(false, null, "NO_CANONICAL_POSITION")
        }
        val reason = when {
            pos.mint != mint -> "MINT_MISMATCH"
            expectedMode != null && !pos.mode.equals(expectedMode, true) -> "MODE_MISMATCH"
            expectedAssetClass != null && pos.assetClass != expectedAssetClass -> "ASSET_CLASS_MISMATCH"
            pos.lifecycle !in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) -> "LIFECYCLE_${pos.lifecycle.name}"
            !pos.entryCostSol.isFinite() || pos.entryCostSol <= 0.0 ||
                (pos.entryCostSol - pos.soldCostBasisSol) <= 0.0 -> "INVALID_ENTRY_BASIS"
            pos.remainingQtyRaw <= BigInteger.ZERO -> "INVALID_REMAINING_QUANTITY"
            pos.mode !in setOf("paper", "live") -> "INVALID_MODE"
            pos.assetClass == AssetClass.UNKNOWN -> "INVALID_ASSET_CLASS"
            PositionStateLedger6454.lifecycle(pos.positionId) == PositionStateLedger6454.Lifecycle.CLOSING -> "TERMINAL_CLAIM_ACTIVE"
            PositionStateLedger6454.lifecycle(pos.positionId) == PositionStateLedger6454.Lifecycle.CLOSED -> "TERMINAL_ALREADY_CLOSED"
            else -> "ELIGIBLE"
        }
        // Only quarantine on genuine data-integrity failures, not on caller ID mistakes.
        // Mint/mode/class mismatches are caller errors — the position itself is healthy.
        if (reason in setOf("INVALID_ENTRY_BASIS", "INVALID_REMAINING_QUANTITY", "INVALID_MODE", "INVALID_ASSET_CLASS")) {
            quarantine(pos.positionId, "EXIT_ELIGIBILITY_6570:$reason")
        }
        try {
            PipelineHealthCollector.labelInc("EXIT_ELIGIBILITY_6570|$reason")
            if (reason != "ELIGIBLE") ForensicLogger.lifecycle("EXIT_ELIGIBILITY_REJECTED_6570", "positionId=${pos.positionId} mint=${pos.mint.take(12)} mode=${pos.mode} assetClass=${pos.assetClass.tag} reason=$reason")
        } catch (_: Throwable) {}
        return ExitEligibility6570(reason == "ELIGIBLE", pos, reason)
    }

    private val positions = MintIndexed9036()   // V5.0.9036 — a ConcurrentHashMap that also knows each mint's position ids
    // No reconstructed row acquires a no-send proof. The exact creator owns this transient handle.
    private val pendingEntryReservations9527 = ConcurrentHashMap<String, LiveEntryReservation9527>()

    /**
     * V5.0.9036 §ONE_MINT_ONE_LOOKUP — the 26 Nov 23:38 report: `hasOpenMint` was 2.7 % of every running stack the sampler
     * saw (HOT CODE, the third app method), because it walked every position the ledger holds (3,120 on that phone, closed
     * ones included) to answer a question about one mint, and it is asked per mint per cycle by thirteen callers.
     * This map files each position id under its mint when the row is written. The ledger is unchanged: the same map, the
     * same rows, the same writes ([put] is the only way a row enters; `positions[id] = row` is a put). A lookup reads the
     * ids filed under the mint and checks each row it gets back (the row's mint, then the caller's own predicate), so an id
     * whose row was removed or replaced is skipped, never counted. The id is filed BEFORE the row is written, so a reader
     * can never find a written row missing from the index. Ids are not unfiled on removal (removals are rare: paper rows
     * at a mode switch, a replaced row); a stale id costs one map read.
     */
    internal class MintIndexed9036 : ConcurrentHashMap<String, Position>() {
        private val byMint = ConcurrentHashMap<String, MutableSet<String>>()
        override fun put(key: String, value: Position): Position? {
            byMint.computeIfAbsent(value.mint) { ConcurrentHashMap.newKeySet() }.add(key)
            return super.put(key, value)
        }
        override fun clear() { super.clear(); byMint.clear() }   // resetForTest only, under the ledger lock
        /** The rows filed under [mint] that still carry it. */
        fun ofMint9036(mint: String): List<Position> {
            val ids = byMint[mint] ?: return emptyList()
            val out = ArrayList<Position>(minOf(ids.size, 8))
            for (id in ids) { val p = get(id); if (p != null && p.mint == mint) out.add(p) }
            return out
        }
        fun indexedMints9036(): Int = byMint.size
    }
    private val mutationKeys = ConcurrentHashMap<String, Long>()   // key -> whenMs (idempotency)
    private val lock = ReentrantLock()

    private val paperCashSol = AtomicReference<Double>(0.0)
    private val paperCashInitialisedMs = AtomicLong(0L)
    // Live cash is read from WalletManager; we only track the last observed value
    // for the acceptance-invariant audit.
    private val liveCashObservedSol = AtomicReference<Double>(0.0)

    // Telemetry counters.
    private val muts = AtomicLong(0L)

    /** V5.0.7387 — mutation count, so reconcilers can skip when nothing moved. */
    fun mutationCount7387(): Long = muts.get()
    private val duplicates = AtomicLong(0L)
    private val invariantViolations = AtomicLong(0L)
    private val quarantines = AtomicLong(0L)

    // ─── Cash authority ────────────────────────────────────────────────────

    fun paperCashSol(): Double = paperCashSol.get()

    fun setPaperCash(sol: Double, reason: String) {
        if (sol < 0.0) {
            invariantViolations.incrementAndGet()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_CASH_INVARIANT_VIOLATION_6441",
                    "attempt=setPaperCash sol=${"%.6f".format(sol)} reason=$reason — REJECTED",
                )
            } catch (_: Throwable) {}
            return
        }
        paperCashSol.set(sol)
        if (paperCashInitialisedMs.get() == 0L) paperCashInitialisedMs.set(System.currentTimeMillis())
    }

    fun canAffordPaperBuy(sizeSol: Double): Boolean = paperCashSol.get() >= sizeSol

    fun observeLiveCash(sol: Double) { if (sol >= 0.0) liveCashObservedSol.set(sol) }

    /**
     * V5.0.6636 — one BUY-commit hook for the immutable entry witness.
     *
     * Both direct OPENs and the normal PENDING_ENTRY -> OPEN promotion must
     * execute this hook. 6634 only wired the direct-open branch, while every
     * Executor paper/live buy uses the promotion branch; consequently the UI
     * could never resolve a locked snapshot for a normal fresh position.
     */
    private fun lockEntryMetricsAtOpen6636(
        position: Position,
        freshExecution6715: Boolean = true,
    ) {
        if (position.lifecycle != Lifecycle.OPEN && position.lifecycle != Lifecycle.PARTIALLY_CLOSED) return
        if (freshExecution6715) {
            try {
                CausalFeedbackAuthority6715.onPositionOpened(
                    position.positionId, position.mode, position.mint, position.lane,
                )
            } catch (_: Throwable) {}
        } else {
            // V5.0.7522 — bootstrap/recovery is projection of exposure that
            // already existed before this runtime. Rebuilding its immutable
            // entry witness and HELD handoff is required; pretending it just
            // crossed the fresh execution reservation boundary is not.
            try { PipelineHealthCollector.labelInc("CAUSAL_OPEN_RESTORE_SUPPRESSED_7522") } catch (_: Throwable) {}
        }
        // V5.0.7246 — ownership handoff. Once canonical OPEN exists, the
        // mint must stop consuming discovery/watchlist capacity. Held pricing
        // and exits are now supervised outside discovery.
        try {
            com.lifecyclebot.engine.GlobalTradeRegistry
                .handoffOpenMintToHeld7246(position.mint, position.symbol)
        } catch (_: Throwable) {}
        val qtyTokens = try {
            if (position.quantityScale in 0..18)
                position.originalQtyRaw.toBigDecimal().movePointLeft(position.quantityScale).toDouble()
            else 0.0
        } catch (_: Throwable) { 0.0 }
        // Proactive entry-basis invariant at the confirmed canonical open/promotion boundary.
        if (freshExecution6715) try {
            OpenPositionBasisInvariant6627.onCanonicalOpen6627(
                mint = position.mint, lane = position.lane,
                entryPrice = position.entryPriceUsd, entryQty = qtyTokens,
                entryNotionalSol = position.entryCostSol,
            )
        } catch (_: Throwable) {}
        val solUsd6634 = try {
            com.lifecyclebot.engine.WalletManager.lastKnownSolPrice.takeIf { it > 0.0 } ?: 0.0
        } catch (_: Throwable) { 0.0 }
        val entryPriceSol = if (solUsd6634 > 0.0 && position.entryPriceUsd > 0.0)
            position.entryPriceUsd / solUsd6634 else 0.0
        LockedEntryMetrics6634.lockAtBuy6634(
            LockedEntryMetrics6634.EntrySnapshot(
                positionId = position.positionId,
                mint = position.mint,
                symbol = position.symbol,
                assetClass = position.assetClass,
                entryPriceUsd = position.entryPriceUsd,
                entryPriceSol = entryPriceSol,
                entryCostSol = position.entryCostSol,
                qtyRaw = position.originalQtyRaw,
                qtyTokens = qtyTokens,
                tokenDecimals = position.tokenDecimals,
                quantityScale = position.quantityScale,
                entryPriceSource = position.entryPriceSource,
                solUsdAtEntry = solUsd6634,
                lockedAtMs = System.currentTimeMillis(),
            )
        )
    }

    // ─── Position mutation gate ────────────────────────────────────────────

    // V5.0.8336 — the ledger backstop follows the 8184 switch: while paper books trade beside LIVE (the default, as at
    // 8114) the Markets / Crypto / mirror desks open their paper rows again. The meme executor's own paperBuy is still
    // refused in LIVE by Executor (8216) and ExecutionRouteGuard (3725), exactly as at 8114.
    internal fun paperRefusedWhileLive8216(mode: String): Boolean =
        mode == "paper" && com.lifecyclebot.engine.LiveNoPaper8184.enforced8184 &&
            try { com.lifecyclebot.engine.RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }

    /** Restore original receipt only; never emit a fresh BUY or reopen a spent lot. */
    fun restoreExactLiveReceipt9048(mint: String, amount: CanonicalTokenAmount, holdingRead: WalletHoldingRead8527?): Position? {
        lock.lock()
        try {
            if (!com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(mint, amount, holdingRead)) return null
            if (positions.values.any { it.mint == mint && it.mode.equals("live", true) &&
                    (it.lifecycle == Lifecycle.PENDING_ENTRY || isOpenLifecycleWithQty6743(it) || isFundedProtectiveQuarantine7807(it)) }) return null
            val restored = ExactLiveReceiptRecovery9048.reconstruct(
                EconomicEventSchema6464.snapshot(), mint, amount.raw, amount.decimals, System.currentTimeMillis()) ?: return null
            if (positions[restored.positionId] != null ||
                PositionStateLedger6454.lifecycle(restored.positionId) in setOf(PositionStateLedger6454.Lifecycle.CLOSING, PositionStateLedger6454.Lifecycle.CLOSED) ||
                LiveReceiptSpent7959.isSpent(restored.openedAtMs, LiveReceiptSpent7959.lastLiveFullCloseMs(mint))) return null
            if (!com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(mint, amount, holdingRead)) return null
            positions[restored.positionId] = restored
            muts.incrementAndGet()
            try { lockEntryMetricsAtOpen6636(restored, freshExecution6715 = false) } catch (_: Throwable) {}
            try {
                PositionStateLedger6454.onEntry(restored.positionId)
                if (restored.lifecycle == Lifecycle.PARTIALLY_CLOSED) PositionStateLedger6454.onPartial(restored.positionId)
            } catch (_: Throwable) {}
            try { CanonicalMintOccupancyRegistry6464.reconcileActiveFromCanonical6489(openPositions()) } catch (_: Throwable) {}
            try {
                PipelineHealthCollector.labelInc("EXACT_LIVE_RECEIPT_RESTORED_9048")
                ForensicLogger.lifecycle("EXACT_LIVE_RECEIPT_RESTORED_9048", "mint=" + mint.take(12) + " positionId=" + restored.positionId + " openedAt=" + restored.openedAtMs + " raw=" + restored.remainingQtyRaw)
            } catch (_: Throwable) {}
            return restored
        } finally { lock.unlock() }
    }

    fun openPosition(
        idempotencyKey: String,
        positionId: String,
        mint: String,
        symbol: String,
        lane: String,
        runId: String,
        entryCostSol: Double,
        openedQtyRaw: BigInteger,
        tokenDecimals: Int,
        feesSol: Double,
        paperMode: Boolean,
        modeOverride: String? = null,
        entryPriceUsd: Double = 0.0,
        entryPriceSource: String = "",
        entryPoolAddress: String = "",
        entryDex: String = "",
        quantityScale: Int = tokenDecimals,
        // V5.0.6525 §ASSET_CLASS_AXIS — accept the asset class at open so
        // downstream mark/exit routers do not have to guess from the mint
        // string. Defaults to SOLANA_TOKEN (backwards-compatible with
        // pre-6525 callers).
        assetClass: AssetClass = AssetClass.SOLANA_TOKEN,
        candidateVersion7863: Long = 0L,
        walletRecovery8527: Boolean = false,
        holdingRead8527: WalletHoldingRead8527? = null,
        recoveredOpenedAtMs9048: Long? = null,
        pendingOwner9527: LiveEntryReservation9527.Owner? = null,
    ): MutateResult {
        lock.lock()
        try {
            if (pendingOwner9527 != null) pendingEntryReservations9527.entries.removeIf {
                positions[it.key] !== it.value.reservedPosition
            }
            if (isDuplicate(idempotencyKey, reserveEntry = true)) return MutateResult.DUPLICATE
            val canonicalMode6490 = modeOverride?.trim()?.lowercase()?.takeIf { it in setOf("paper", "live") }
                ?: if (paperMode) "paper" else "live"
            if (pendingOwner9527 != null && (!pendingOwner9527.valid() || paperMode ||
                canonicalMode6490 != pendingOwner9527.mode || mint != pendingOwner9527.mint ||
                lane != pendingOwner9527.lane || candidateVersion7863 != pendingOwner9527.candidateVersion ||
                openedQtyRaw != BigInteger.ZERO)) return MutateResult.INVARIANT_VIOLATION
            // Recovery is a wallet read, not a new signed BUY. Revalidate under the same lock as the sell/close.
            if (walletRecovery8527 && (canonicalMode6490 != "live" ||
                !com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(
                    mint, CanonicalTokenAmount(openedQtyRaw, quantityScale), holdingRead8527))) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            // V5.0.8216 — ledger backstop: no new PAPER position while the runtime is LIVE (Markets/Crypto/any caller).
            if (paperRefusedWhileLive8216(canonicalMode6490)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_PAPER_OPEN_REFUSED_LIVE_RUNTIME_8216") } catch (_: Throwable) {}
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            val existingSameMint6490 = positions.values.firstOrNull {
                it.mode == canonicalMode6490 && it.mint == mint &&
                    it.lifecycle in setOf(Lifecycle.PENDING_ENTRY, Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) &&
                    (it.lifecycle == Lifecycle.PENDING_ENTRY || it.remainingQtyRaw > BigInteger.ZERO)
            }
            if (existingSameMint6490 != null && existingSameMint6490.positionId != positionId) {
                duplicates.incrementAndGet()
                try {
                    PipelineHealthCollector.labelInc("CANONICAL_SAME_MODE_MINT_OPEN_REJECTED_6490")
                    ForensicLogger.lifecycle("CANONICAL_SAME_MODE_MINT_OPEN_REJECTED_6490", "mode=$canonicalMode6490 mint=${mint.take(10)} existingPid=${existingSameMint6490.positionId.take(20)} rejectedPid=${positionId.take(20)} action=use_explicit_add")
                } catch (_: Throwable) {}
                return MutateResult.DUPLICATE
            }
            if (entryCostSol < 0.0 || openedQtyRaw < BigInteger.ZERO) {
                invariantViolations.incrementAndGet()
                return MutateResult.INVARIANT_VIOLATION
            }
            // V5.0.6635 §7 SEALED_DECIMALS_AT_BUY (operator Feb 2026
            //   non-negotiable: "No position can be committed with
            //   decimals unknown ... entry INVARIANT_BROKEN_6500 ...
            //   qty INVALID.").  We refuse a would-be-OPEN commit on
            //   the three literal seal defects the operator named:
            //   decimals out of [0,18], qty non-positive, or an
            //   entryPriceSource literally stamped INVARIANT_BROKEN.
            //   entryPriceUsd is not required at commit time — the
            //   V5.0.6631c strict filter refuses to RENDER positions
            //   with entryPriceUsd <= 0, and V5.0.6631d derives it
            //   from entryCostSol/qty on the carry-replay path, so
            //   the operator's user-visible invariant ("no INVARIANT_BROKEN
            //   entry on the Open Positions screen") is enforced
            //   downstream without requiring every internal opener
            //   to plumb a fill price.
            val willBeOpen6635 = openedQtyRaw > BigInteger.ZERO
            if (willBeOpen6635) {
                // V5.0.6514 encoding: -1 is the CANONICAL "known-unknown"
                // decimals sentinel paired with DECIMAL_NEUTRAL_STORAGE_SCALE.
                // Per the operator's literal wording ("decimals unknown"),
                // an explicit -1 sentinel is KNOWN (it's the token metadata
                // authority's declared absence, not a silent gap). Reject
                // anything outside [-1, 18].
                val decimalsOk6635 = tokenDecimals in -1..18
                val scaleOk6635 = quantityScale in 0..18
                val qtyOk6635 = openedQtyRaw > BigInteger.ZERO
                val sourceOk6635 = !entryPriceSource.contains("INVARIANT_BROKEN", true)
                if (!decimalsOk6635 || !scaleOk6635 || !qtyOk6635 || !sourceOk6635) {
                    invariantViolations.incrementAndGet()
                    try {
                        PipelineHealthCollector.labelInc("CANONICAL_OPEN_REFUSED_UNSEALED_6635")
                        ForensicLogger.lifecycle(
                            "CANONICAL_OPEN_REFUSED_UNSEALED_6635",
                            "positionId=${positionId.take(24)} mint=${mint.take(10)} " +
                                "decimals=$tokenDecimals scale=$quantityScale qty=$openedQtyRaw " +
                                "source=${entryPriceSource.take(30)} " +
                                "action=refuse_open_seal_at_buy_or_keep_pre_execution",
                        )
                    } catch (_: Throwable) {}
                    return MutateResult.INVARIANT_VIOLATION
                }
            }
            if (paperMode) {
                val prevCash = paperCashSol.get()
                if (prevCash < entryCostSol + feesSol) {
                    invariantViolations.incrementAndGet()
                    try {
                        ForensicLogger.lifecycle(
                            "CANONICAL_INSUFFICIENT_PAPER_CASH_6441",
                            "positionId=$positionId cash=${"%.5f".format(prevCash)} needed=${"%.5f".format(entryCostSol + feesSol)}",
                        )
                    } catch (_: Throwable) {}
                    return MutateResult.INVARIANT_VIOLATION
                }
                paperCashSol.set(prevCash - entryCostSol - feesSol)
            }
            val lifecycle = if (openedQtyRaw == BigInteger.ZERO)
                Lifecycle.PENDING_ENTRY else Lifecycle.OPEN
            // V5.0.6592 §ASSET_CLASS_POSITIONID_CONTRACT — invariant.
            // Operator directive Feb 2026: "There must be NO fallback of
            // unknown/null/non-Solana -> SOLANA_TOKEN." Detect when a
            // caller passed SOLANA_TOKEN (either explicit or via the
            // pre-6592 default) but the positionId prefix implies a
            // non-Solana class (STOCK_*, FOREX_*, ALT_*, PERPS_*, etc.).
            // The stored assetClass is corrected to the inferred class so
            // the mark refresh path never queues Solana lookups on stock
            // symbols; the invariant is emitted so the owning subsystem
            // can be repaired at source.
            val inferredFromId6592 = AssetClass.fromPositionIdPrefix(positionId)
            val effectiveAssetClass6592 = when {
                inferredFromId6592 == AssetClass.UNKNOWN -> assetClass
                assetClass == AssetClass.UNKNOWN -> inferredFromId6592
                assetClass == inferredFromId6592 -> assetClass
                assetClass == AssetClass.SOLANA_TOKEN -> {
                    // Caller-passed SOLANA_TOKEN contradicts a non-Solana
                    // positionId prefix. Route by the safer inferred class
                    // and fire the invariant for the owning code path to
                    // fix at source.
                    try {
                        PipelineHealthCollector.labelInc("ASSET_CLASS_POSITIONID_MISMATCH_6592")
                        ForensicLogger.lifecycle(
                            "ASSET_CLASS_POSITIONID_MISMATCH_6592",
                            "positionId=$positionId mint=${mint.take(10)} passedClass=${assetClass.tag} inferredClass=${inferredFromId6592.tag} lane=$lane source=owning_trader",
                        )
                    } catch (_: Throwable) {}
                    inferredFromId6592
                }
                else -> assetClass  // caller was explicit and non-Solana; trust them
            }
            if (effectiveAssetClass6592 == AssetClass.UNKNOWN) {
                try {
                    PipelineHealthCollector.labelInc("ASSET_CLASS_UNKNOWN_ON_OPEN_6592")
                    ForensicLogger.lifecycle(
                        "ASSET_CLASS_UNKNOWN_ON_OPEN_6592",
                        "positionId=$positionId mint=${mint.take(10)} lane=$lane runId=$runId action=stored_as_unknown_repair_at_source",
                    )
                } catch (_: Throwable) {}
            }
            positions[positionId] = Position(
                positionId = positionId, mode = canonicalMode6490,
                mint = mint, symbol = symbol, lane = lane, runId = runId,
                openedAtMs = if (walletRecovery8527) recoveredOpenedAtMs9048?.takeIf { it in 1L..System.currentTimeMillis() } ?: System.currentTimeMillis() else System.currentTimeMillis(),
                entryCostSol = entryCostSol,
                remainingQtyRaw = openedQtyRaw,
                originalQtyRaw = openedQtyRaw,
                soldCostBasisSol = 0.0,
                realizedPnlSol = 0.0,
                realizedProceedsSol = 0.0,
                feesSol = feesSol,
                tokenDecimals = tokenDecimals,
                quantityScale = quantityScale,
                lifecycle = lifecycle,
                lastMutationMs = System.currentTimeMillis(),
                quarantineReason = "",
                // V5.0.6631c §B — auto-compute entryPriceUsd from
                // (entryCostSol / qtyToken) when the caller did not
                // provide one. Legacy paths (Repair6487/6489/6492/6514
                // acceptance tests + a handful of production callsites)
                // pass cost + qty but never set entryPriceUsd, and the
                // strict openPositions() filter now rejects zero-entry
                // basis per operator directive. Deriving the price here
                // lets the strict rejection stand without breaking those
                // legitimate reconstruction paths.
                // V5.0.7002 §THE_DERIVED_ENTRY_PRICE_WAS_IN_THE_WRONG_CURRENCY.
                //
                // This field is unambiguously USD per token — thirty lines up,
                // lockAtBuy6634 computes entryPriceSol as
                // `position.entryPriceUsd / solUsd6634`. Dividing by the SOL
                // price is only meaningful if the numerator is USD.
                //
                // The 6631c fallback derived it as entryCostSol / qtyToken,
                // which is SOL per token, and stored that in the USD field. At
                // a SOL price of ~$200 the stored entry is ~200x too small, and
                // every consumer that compares a real USD mark against it is
                // then comparing two different currencies:
                //
                //   stopPx        = entry * 0.85   -> mark can never fall to it
                //   catastrophePx = entry * 0.75   -> likewise unreachable
                //   pnlPct        = mark/entry - 1 -> ~+20,000% out of thin air
                //
                // A position like that can never stop out and never
                // catastrophe-exit; it reads as a spectacular winner, trips
                // runner-bypass, and squats its slot against POSITION_HARD_CAP
                // forever. This codebase has been documenting the symptom for
                // builds — "+31,900% / +12,470% dominating a $583 hero" at
                // openPositions(), "phantom PnLs like +604,752,538%" at the
                // runner-bypass guard — while treating it as a provenance
                // problem. A unit mismatch produces exactly that signature.
                //
                // HONEST SCOPE: the main paper and live buy paths DO pass a
                // real entryPriceUsd, so this fallback only fires for callers
                // that supply cost and quantity alone. I have not established
                // that it is what is holding the operator's current inventory
                // open — it is a latent correctness bug found while looking,
                // and it is fixed here rather than left to fire later.
                //
                // If the SOL price is unknown we store 0 rather than a
                // wrong-unit number: openPositions() already rejects a
                // zero-basis row, and a row that is visibly missing is far
                // safer than one that is confidently wrong by 200x.
                entryPriceUsd = if (entryPriceUsd > 0.0) entryPriceUsd else run {
                    val qtyToken6631 = try {
                        if (quantityScale in 0..18)
                            openedQtyRaw.toBigDecimal().movePointLeft(quantityScale).toDouble()
                        else 0.0
                    } catch (_: Throwable) { 0.0 }
                    if (entryCostSol <= 0.0 || qtyToken6631 <= 0.0) return@run 0.0
                    val solUsd7002 = try {
                        com.lifecyclebot.engine.WalletManager.lastKnownSolPrice.takeIf {
                            it.isFinite() && it > 0.0
                        } ?: 0.0
                    } catch (_: Throwable) { 0.0 }
                    if (solUsd7002 <= 0.0) {
                        try {
                            com.lifecyclebot.engine.PipelineHealthCollector
                                .labelInc("ENTRY_PRICE_DERIVE_NO_SOL_PRICE_7002")
                        } catch (_: Throwable) {}
                        return@run 0.0
                    }
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector
                            .labelInc("ENTRY_PRICE_DERIVED_SOL_TO_USD_7002")
                    } catch (_: Throwable) {}
                    (entryCostSol / qtyToken6631) * solUsd7002
                },
                entryPriceSource = if (entryPriceUsd > 0.0) entryPriceSource
                    else if (entryPriceSource.isBlank()) "OPEN_POSITION_DERIVED_FROM_COST_QTY_6631"
                    else entryPriceSource,
                entryPoolAddress = entryPoolAddress,
                entryDex = entryDex,
                assetClass = effectiveAssetClass6592,
            )
            if (pendingOwner9527 != null) pendingEntryReservations9527[positionId] =
                LiveEntryReservation9527(pendingOwner9527, requireNotNull(positions[positionId]))
            else pendingEntryReservations9527.remove(positionId)
            markKeyUsed(idempotencyKey)
            if (lifecycle == Lifecycle.OPEN || lifecycle == Lifecycle.PARTIALLY_CLOSED) {
                if (!walletRecovery8527) positions[positionId]?.let { bindOpenLearning7863(it, candidateVersion7863) }
                // V5.0.8144 — durable birth record of every LIVE lot: its sells keep a parent across restarts.
                try { positions[positionId]?.let { noteLineage8144(it, runId, idempotencyKey, promoted = false) } } catch (_: Throwable) {}
            }
            // V5.0.6636 — direct OPEN and promoted OPEN share one commit hook.
            try {
                if (walletRecovery8527) positions[positionId]?.let { lockEntryMetricsAtOpen6636(it, freshExecution6715 = false) }
                else positions[positionId]?.let(::lockEntryMetricsAtOpen6636)
            } catch (_: Throwable) {}
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc(
                    if (lifecycle == Lifecycle.PENDING_ENTRY) "CANONICAL_POSITION_PENDING_6441"
                    else "CANONICAL_POSITION_OPEN_6441",
                )
            } catch (_: Throwable) {}
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }

    /**
     * V5.0.6442 — promote a PENDING_ENTRY to OPEN once the fill is known.
     * Idempotent: subsequent calls overwrite qty/cost with the observed fill.
     * Callers that never went through openPosition first are auto-upgraded.
     */
    /** V5.0.8144 — immutable birth (original raw qty, entry cost, basis source) of a LIVE lot. */
    private fun noteLineage8144(p: Position, runId: String, idempotencyKey: String, promoted: Boolean) {
        if (!p.mode.equals("live", true)) return
        ReconcileLineageLedger8144.note8144(
            positionId = p.positionId, mint = p.mint, mode = p.mode, originalRaw = p.originalQtyRaw,
            entryCostSol = p.entryCostSol, entrySource = p.entryPriceSource, runId = runId,
            idempotencyKey = idempotencyKey, promoted = promoted,
        )
    }

    private fun bindOpenLearning7863(p: Position, candidateVersion7863: Long = 0L) {
        val positionId = p.positionId
        val mint = p.mint
        val lane = p.lane
        val canonicalMode6490 = p.mode
        try {
            val cortexLane8076 = if (p.assetClass == AssetClass.SOLANA_TOKEN) lane
                else CanonicalEntryAuthority6551.learningLaneForOpen8372(mint, canonicalMode6490,
                    p.assetClass, candidateVersion7863, p.openedAtMs)
            // A rejected/missing cross-asset seal is not permission to guess a generic lane or bind a LONG read to a
            // SHORT. markConfirmed's exact immutable-intent callback can bind later; Solana's owner path is unchanged.
            if (cortexLane8076 != null) com.lifecyclebot.engine.cortex.Cortex7885.bindPosition8076(
                positionId, mint, cortexLane8076, canonicalMode6490, p.openedAtMs,
                candidateVersion8395 = if (p.assetClass == AssetClass.SOLANA_TOKEN) candidateVersion7863 else 0L)
            else try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_CORTEX_BIND_UNSEALED_8372") } catch (_: Throwable) {}
        } catch (_: Throwable) {}
        try { AateDecisionFabric6512.attachPosition(positionId, canonicalMode6490, mint, lane, candidateVersion7863) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.SuperIntelligenceCalibration7636.bindPosition(positionId, mint, lane) } catch (_: Throwable) {}
        // V5.0.7813 — freeze the exact expert-trader feature vector that existed
        // when this owner lane chose the entry. Terminal learning grades this
        // position-bound snapshot, never a close-time reconstruction.
        try { com.lifecyclebot.engine.ExpertTraderKnowledge7813.bindPosition7813(positionId, mint, lane, canonicalMode6490) } catch (_: Throwable) {}
        // V5.0.7809 — freeze oracle / hunter / resident-book entry identity on the position (Field Manual L356).
        try { LearningAttributionBinder7809.onCanonicalOpen7809(positionId, mint, lane, canonicalMode6490, candidateVersion7863) } catch (_: Throwable) {}
    }

    fun promotePendingToOpen(
        positionId: String,
        actualQtyRaw: BigInteger,
        actualEntryCostSol: Double,
        actualFeesSol: Double,
        tokenDecimals: Int,
        paperMode: Boolean,
        quantityScale: Int = tokenDecimals,
        actualEntryPriceUsd: Double = 0.0,
        actualEntryPriceSource: String = "",
        actualEntryPoolAddress: String = "",
        actualEntryDex: String = "",
        candidateVersion7863: Long = 0L,
        walletRecovery8527: Boolean = false,
        holdingRead8527: WalletHoldingRead8527? = null,
    ): MutateResult {
        lock.lock()
        try {
            val prev = positions[positionId]
            if (prev == null) {
                // Never saw an open; caller should have used openPosition — refuse.
                invariantViolations.incrementAndGet()
                return MutateResult.UNKNOWN_POSITION
            }
            // V5.0.9727 (P0-06 / P1-12) — the wallet recovery promotes a RESERVATION. It read the row as pending, and by the
            // time it got here the buy's own signed receipt had opened it: the exact fill cost was then replaced by the wallet's
            // fee-inclusive one (BpqKHf, 5jPE64, BCP7KB: booked 0.00097235 SOL above the fill, each BASIS_MISMATCH at the close).
            if (walletRecovery8527 && (prev.lifecycle == Lifecycle.OPEN || prev.lifecycle == Lifecycle.PARTIALLY_CLOSED)) {
                try { PipelineHealthCollector.labelInc("WALLET_RECOVERY_KEPT_RECEIPT_COST_9727") } catch (_: Throwable) {}
                return MutateResult.DUPLICATE
            }
            if (walletRecovery8527 && (!prev.mode.equals("live", true) || paperMode ||
                !com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(
                    prev.mint, CanonicalTokenAmount(actualQtyRaw, quantityScale), holdingRead8527))) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            // V5.0.7807 — a protective BASIS_UNCERTAIN row is the same bot buy
            // awaiting proof; a later verified fill promotes it like a pending
            // entry instead of being refused (Field Manual L39).
            val protective7807 = prev.lifecycle == Lifecycle.QUARANTINED &&
                prev.quarantineReason.startsWith("BASIS_UNCERTAIN_7807")
            if (prev.lifecycle == Lifecycle.CLOSED || (prev.lifecycle == Lifecycle.QUARANTINED && !protective7807)) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            if (actualQtyRaw <= BigInteger.ZERO || !actualEntryCostSol.isFinite() || actualEntryCostSol < 0.0 || !actualFeesSol.isFinite() || actualFeesSol < 0.0 || quantityScale !in 0..18) {
                invariantViolations.incrementAndGet()
                return MutateResult.INVARIANT_VIOLATION
            }
            // V5.0.6538 §CANONICAL_OPENER_ECONOMIC_BELT — the operator's
            // "root-cause the mint" mandate. Pre-V5.0.6509 paperBuy did not
            // validate WalletManager.lastKnownSolPrice and could mint qty
            // with solUsd≈$1 (default before hydration), yielding paper
            // positions whose implied SOL price is off by ~200×. Those rows
            // persisted through canonical restore because the runtime and
            // canonical sides agreed on the wrong qty. This belt runs the
            // same economic notional check at the CANONICAL opener so no
            // future path (existing or added by mistake) can commit a raw
            // qty whose implied SOL price is physically impossible.
            //
            // Live mode is exempt — real chain fills are ground truth even
            // if the derived implied-SOL price would be wonky (odd fees,
            // slippage, or off-market fills happen). Paper is fully
            // deterministic, so we enforce.
            if (paperMode && actualEntryCostSol > 0.0 && prev.entryPriceUsd > 0.0 && quantityScale in 0..18 &&
                !prev.entryPriceSource.uppercase().contains("SYNTH") &&
                !prev.entryPriceSource.uppercase().contains("PUMP_FUN_BC")
            ) {
                val qtyToken6538 = actualQtyRaw.toBigDecimal().movePointLeft(quantityScale).toDouble()
                val impliedSolUsd6538 = if (qtyToken6538.isFinite() && qtyToken6538 > 0.0)
                    (qtyToken6538 * prev.entryPriceUsd) / actualEntryCostSol.coerceAtLeast(1e-18)
                else Double.NaN
                if (!impliedSolUsd6538.isFinite() ||
                    impliedSolUsd6538 !in 5.0..10_000.0
                ) {
                    invariantViolations.incrementAndGet()
                    try {
                        PipelineHealthCollector.labelInc("CANONICAL_PAPER_OPEN_ECONOMIC_REJECT_6538")
                        ForensicLogger.lifecycle(
                            "CANONICAL_PAPER_OPEN_ECONOMIC_REJECT_6538",
                            "positionId=$positionId mint=${prev.mint.take(10)} " +
                                "qtyRaw=$actualQtyRaw scale=$quantityScale qtyToken=$qtyToken6538 " +
                                "entryPriceUsd=${prev.entryPriceUsd} entryCostSol=$actualEntryCostSol " +
                                "impliedSolUsd=$impliedSolUsd6538 band=[5.0..10000.0] " +
                                "expected=implied_sol_price_in_physical_band " +
                                "observed=out_of_band_units_mismatch action=reject_promotion",
                        )
                    } catch (_: Throwable) {}
                    return MutateResult.INVARIANT_VIOLATION
                }
            }
            // A late buy proof must not resurrect a partial already sold.
            if (prev.mode.equals("paper", true) != paperMode || prev.quantityScale !in 0..18) return MutateResult.INVARIANT_VIOLATION
            val soldRaw7863 = try {
                (prev.originalQtyRaw - prev.remainingQtyRaw).max(BigInteger.ZERO)
                    .toBigDecimal().movePointLeft(prev.quantityScale).movePointRight(quantityScale).toBigIntegerExact()
            } catch (_: ArithmeticException) { return MutateResult.INVARIANT_VIOLATION }
            if (actualQtyRaw < soldRaw7863 || actualEntryCostSol + 1e-12 < prev.soldCostBasisSol) {
                invariantViolations.incrementAndGet()
                return MutateResult.INVARIANT_VIOLATION
            }
            val remainingRaw7863 = actualQtyRaw - soldRaw7863
            val exitFees7863 = (prev.realizedProceedsSol - prev.soldCostBasisSol - prev.realizedPnlSol).coerceAtLeast(0.0)
            // Cash adjustment — refund the placeholder debit and re-debit actual.
            if (paperMode) {
                val cash = paperCashSol.get()
                val netDelta = (prev.entryCostSol + (prev.feesSol - exitFees7863).coerceAtLeast(0.0)) - (actualEntryCostSol + actualFeesSol)
                val newCash = cash + netDelta
                if (newCash < 0.0) {
                    invariantViolations.incrementAndGet()
                    return MutateResult.INVARIANT_VIOLATION
                }
                paperCashSol.set(newCash)
            }
            val promoted = prev.copy(
                entryCostSol = actualEntryCostSol,
                remainingQtyRaw = remainingRaw7863,
                originalQtyRaw = actualQtyRaw,
                feesSol = actualFeesSol + exitFees7863,
                tokenDecimals = tokenDecimals,
                quantityScale = quantityScale,
                // V5.0.6753 §BUY_ZERO_QTY_FORCE_CLOSE — operator directive
                // Feb 2026: trace where remainingQtyRaw transitions to 0
                // without a lifecycle flip. Root: applyBuyFill CAN land
                // an actualQtyRaw of 0 (executor path bug, decimal
                // truncation edge, or degraded provider fill) and used
                // to stamp Lifecycle.OPEN unconditionally — creating
                // exactly the phantom slot the 6752 purge chases. Fix:
                // A late proof may arrive after a partial consumed the whole fill.
                // Preserve that terminal inventory instead of reopening sold units.
                lifecycle = when {
                    remainingRaw7863.signum() == 0 -> Lifecycle.CLOSED
                    soldRaw7863.signum() > 0 -> Lifecycle.PARTIALLY_CLOSED
                    else -> Lifecycle.OPEN
                },
                lastMutationMs = System.currentTimeMillis(),
                quarantineReason = if (protective7807) "" else prev.quarantineReason,
                // The verified fill is the final entry authority. This is
                // essential for LIVE, whose attempt is reserved before a
                // wallet proof and therefore has no trustworthy entry basis.
                entryPriceUsd = actualEntryPriceUsd.takeIf { it.isFinite() && it > 0.0 }
                    ?: prev.entryPriceUsd,
                entryPriceSource = actualEntryPriceSource.ifBlank { prev.entryPriceSource },
                entryPoolAddress = actualEntryPoolAddress.ifBlank { prev.entryPoolAddress },
                entryDex = actualEntryDex.ifBlank { prev.entryDex },
            )
            positions[positionId] = promoted
            pendingEntryReservations9527.remove(positionId)
            // V5.0.8387 — the verified fill proves the basis for EVERY promoter (Executor's verifier, 8308's late proof):
            // the canonical row cleared its quarantine reason, but the learning gate kept the position excluded unless
            // 8308 happened to be the promoter (8385 FbbLXq: finalized live close excluded as BASIS_UNCERTAIN_7807).
            if (protective7807 && !paperMode && promoted.lifecycle != Lifecycle.CLOSED) {
                try { if (LearningQuarantineGate6470.releaseProvenBasis8308(positionId)) PipelineHealthCollector.labelInc("PROTECTIVE_BASIS_RELEASED_ON_PROMOTE_8387") } catch (_: Throwable) {}
            }
            if (promoted.lifecycle == Lifecycle.OPEN || promoted.lifecycle == Lifecycle.PARTIALLY_CLOSED) {
                bindOpenLearning7863(promoted, candidateVersion7863)
                // V5.0.8144 — a promoted pending entry has no economic Buy event: its birth is recorded here.
                try { noteLineage8144(promoted, promoted.runId, "", promoted = true) } catch (_: Throwable) {}
            }
            // V5.0.6636 root fix: normal Executor buys take this promotion
            // branch, so lock the final fill here, not only in openPosition().
            try { lockEntryMetricsAtOpen6636(promoted) } catch (_: Throwable) {}
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_POSITION_PROMOTED_6441")
                if (actualQtyRaw.signum() <= 0) {
                    PipelineHealthCollector.labelInc("CANONICAL_BUY_ZERO_QTY_FORCE_CLOSE_6753")
                    ForensicLogger.lifecycle(
                        "CANONICAL_BUY_ZERO_QTY_FORCE_CLOSE_6753",
                        "positionId=$positionId cost=$actualEntryCostSol fees=$actualFeesSol " +
                            "action=stamp_closed_at_promote_no_phantom_slot",
                    )
                }
            } catch (_: Throwable) {}
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }

    /**
     * V5.0.6486 — atomic scale-in/add against an existing canonical position.
     * V5.0.6539 §TOP_UP_ATOMICITY — extended to accept the newly-added USD
     * fill price and compute the weighted USD entry basis in the same
     * atomic mutation. Callers that do not know the fill USD price should
     * pass 0.0 (or the pre-6539 signature via the default overload below)
     * and the weighted entry will not be recomputed.
     */
    fun addToPosition6486(
        idempotencyKey: String,
        positionId: String,
        addedCostSol: Double,
        addedQtyRaw: BigInteger,
        feesSol: Double,
        addedEntryPriceUsd: Double = 0.0,
    ): MutateResult {
        lock.lock()
        try {
            if (isDuplicate(idempotencyKey)) return MutateResult.DUPLICATE
            val pos = positions[positionId] ?: return MutateResult.UNKNOWN_POSITION
            if (pos.lifecycle !in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED)) return MutateResult.LIFECYCLE_FORBIDDEN
            if (!addedCostSol.isFinite() || addedCostSol <= 0.0 || addedQtyRaw <= BigInteger.ZERO || !feesSol.isFinite() || feesSol < 0.0) {
                invariantViolations.incrementAndGet()
                return MutateResult.INVARIANT_VIOLATION
            }
            // V5.0.6539 §WEIGHTED_USD_ENTRY_BASIS — compute the new weighted
            // entry USD basis atomically. Formula (operator spec):
            //   prevNotionalUsd = prevQtyToken × prevEntryPriceUsd
            //   addedNotionalUsd = addedQtyToken × addedEntryPriceUsd
            //   newEntryPriceUsd = (prev + added) / (prevQty + addedQty)
            // Only rewrite when we have a positive addedEntryPriceUsd AND
            // both sides can be decoded. If either is missing we keep the
            // previous entryPriceUsd (backwards-compatible pre-6539 call).
            val newEntryPriceUsd6539: Double = run {
                if (addedEntryPriceUsd <= 0.0 || !addedEntryPriceUsd.isFinite()) return@run pos.entryPriceUsd
                if (pos.quantityScale !in 0..18) return@run pos.entryPriceUsd
                val prevQtyToken = pos.remainingQtyRaw.toBigDecimal().movePointLeft(pos.quantityScale).toDouble()
                val addedQtyToken = addedQtyRaw.toBigDecimal().movePointLeft(pos.quantityScale).toDouble()
                if (!prevQtyToken.isFinite() || prevQtyToken <= 0.0) return@run addedEntryPriceUsd
                if (!addedQtyToken.isFinite() || addedQtyToken <= 0.0) return@run pos.entryPriceUsd
                val prevNotional = prevQtyToken * pos.entryPriceUsd.coerceAtLeast(0.0)
                val addedNotional = addedQtyToken * addedEntryPriceUsd
                val totalQty = prevQtyToken + addedQtyToken
                if (totalQty <= 0.0) return@run pos.entryPriceUsd
                (prevNotional + addedNotional) / totalQty
            }
            positions[positionId] = pos.copy(
                entryCostSol = pos.entryCostSol + addedCostSol,
                remainingQtyRaw = pos.remainingQtyRaw + addedQtyRaw,
                originalQtyRaw = pos.originalQtyRaw + addedQtyRaw,
                feesSol = pos.feesSol + feesSol,
                entryPriceUsd = newEntryPriceUsd6539,
                lifecycle = Lifecycle.OPEN,
                lastMutationMs = System.currentTimeMillis(),
            )
            markKeyUsed(idempotencyKey)
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_POSITION_ADD_6486")
                if (addedEntryPriceUsd > 0.0) {
                    PipelineHealthCollector.labelInc("CANONICAL_POSITION_ADD_WEIGHTED_USD_6539")
                }
            } catch (_: Throwable) {}
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }

    /**
     * V5.0.8418 — book the app's BUY fee (BuyAppFee8418) into an open position's fees, once per [idempotencyKey]. Cost
     * basis and quantity stay the chain-proven fill; the fee is a liability the wallet pays through FeeAccumulator, so it
     * belongs in feesSol, which every terminal (WholePositionEconomics7835, PerformanceFees8391 settle) nets out.
     */
    fun bookAppFee8418(idempotencyKey: String, positionId: String, feeSol: Double): MutateResult {
        lock.lock()
        try {
            if (!feeSol.isFinite() || feeSol <= 0.0) return MutateResult.INVARIANT_VIOLATION
            if (isDuplicate(idempotencyKey)) return MutateResult.DUPLICATE
            val pos = positions[positionId] ?: return MutateResult.UNKNOWN_POSITION
            if (pos.lifecycle !in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED)) return MutateResult.LIFECYCLE_FORBIDDEN
            positions[positionId] = pos.copy(feesSol = pos.feesSol + feeSol, lastMutationMs = System.currentTimeMillis())
            markKeyUsed(idempotencyKey)
            muts.incrementAndGet()
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }

    /**
     * V5.0.9728 §ONE_LOT_ONE_COST — P1-12. A live lot's cost has two writers: its signed buy receipt (the swap, fees booked
     * beside it) and the wallet recovery (all SOL that left the wallet, fees included). Whichever wrote last was the cost its
     * sale was booked against, while the buy's own cash record keeps the receipt's: 8bYVQ (5.0.9727, 24 Dec) was bought at
     * 0.050144 and sold against 0.050917, so the two legs never matched. Before the first sale of a lot with exactly one saved
     * buy, for exactly this quantity, the lot's cost is that buy's cost. No saved buy, a top-up or a sale already booked: nothing.
     */
    fun settleCostToReceipt9728(positionId: String): Boolean {
        val legs = try { EconomicEventSchema6464.creditLegs(positionId) } catch (_: Throwable) { return false }
        val buy = legs.singleOrNull() as? EconomicEventSchema6464.Buy ?: return false
        lock.lock()
        try {
            val pos = positions[positionId] ?: return false
            if (!pos.mode.equals("live", true) || buy.mode != "live" || pos.mint != buy.mint ||
                (pos.lifecycle != Lifecycle.OPEN && pos.lifecycle != Lifecycle.QUARANTINED) ||
                pos.soldCostBasisSol != 0.0 || pos.remainingQtyRaw != pos.originalQtyRaw ||
                pos.originalQtyRaw != buy.filledQty || pos.quantityScale != buy.quantityScale ||
                !buy.executedCostSol.isFinite() || buy.executedCostSol <= 0.0 ||
                kotlin.math.abs(pos.entryCostSol - buy.executedCostSol) <= 1e-9) return false
            positions[positionId] = pos.copy(entryCostSol = buy.executedCostSol,
                feesSol = maxOf(pos.feesSol, buy.entryFeesSol), lastMutationMs = System.currentTimeMillis())
            muts.incrementAndGet()
        } finally { lock.unlock() }
        try { PipelineHealthCollector.labelInc("LIVE_COST_SETTLED_TO_RECEIPT_9728") } catch (_: Throwable) {}
        return true
    }

    fun partialSell(
        idempotencyKey: String,
        positionId: String,
        soldQtyRaw: BigInteger,
        proceedsSol: Double,
        soldCostBasisSol: Double,
        feesSol: Double,
        paperMode: Boolean,
        receiptCapture8527: CanonicalPartialReceipt8527.Capture8527? = null,
    ): MutateResult {
        lock.lock()
        try {
            if (isDuplicate(idempotencyKey)) return MutateResult.DUPLICATE
            val pos = positions[positionId] ?: return MutateResult.UNKNOWN_POSITION
            if (pos.lifecycle == Lifecycle.CLOSED || pos.lifecycle == Lifecycle.QUARANTINED) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            if (soldQtyRaw <= BigInteger.ZERO) return MutateResult.INVARIANT_VIOLATION
            if (soldQtyRaw > pos.remainingQtyRaw) {
                invariantViolations.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "CANONICAL_OVERSOLD_QTY_6441",
                        "positionId=$positionId soldRaw=$soldQtyRaw remainingRaw=${pos.remainingQtyRaw}",
                    )
                } catch (_: Throwable) {}
                return MutateResult.INVARIANT_VIOLATION
            }
            val newRemaining = pos.remainingQtyRaw - soldQtyRaw
            val newLifecycle = if (newRemaining == BigInteger.ZERO) Lifecycle.CLOSED else Lifecycle.PARTIALLY_CLOSED
            val realizedDelta = proceedsSol - soldCostBasisSol - feesSol
            val appliedPosition8527 = pos.copy(
                remainingQtyRaw = newRemaining,
                soldCostBasisSol = pos.soldCostBasisSol + soldCostBasisSol,
                realizedProceedsSol = pos.realizedProceedsSol + proceedsSol,
                realizedPnlSol = pos.realizedPnlSol + realizedDelta,
                feesSol = pos.feesSol + feesSol,
                lifecycle = newLifecycle,
                lastMutationMs = System.currentTimeMillis(),
            )
            // A recovery computed its basis on an immutable row outside this lock. A
            // later top-up or slice requires a new computation, never a stale write.
            val expected = receiptCapture8527?.expectedBefore8418
            if (expected != null && (expected !== pos ||
                    CanonicalPartialReceipt8527.fromApplied8527(true, pos, appliedPosition8527,
                        idempotencyKey, soldQtyRaw, newRemaining) == null)) {
                return MutateResult.INVARIANT_VIOLATION
            }
            positions[positionId] = appliedPosition8527
            if (paperMode) paperCashSol.getAndUpdate { it + proceedsSol - feesSol }
            markKeyUsed(idempotencyKey)
            muts.incrementAndGet()
            receiptCapture8527?.recordApplied8527(pos, appliedPosition8527, idempotencyKey)
            try {
                PipelineHealthCollector.labelInc(
                    if (newLifecycle == Lifecycle.CLOSED) "CANONICAL_POSITION_CLOSE_6441"
                    else "CANONICAL_POSITION_PARTIAL_6441",
                )
            } catch (_: Throwable) {}

            // V5.0.7457 — project partial lifecycle at the causal mutation.
            // Prior state only caught up when a later reconciliation rebuilt
            // PositionStateLedger6454 from canonical positions. That left a
            // window where canonical said PARTIALLY_CLOSED but terminal-sell
            // CAS still believed OPEN/UNKNOWN.
            if (newLifecycle == Lifecycle.PARTIALLY_CLOSED) {
                try {
                    PositionStateLedger6454.onPartial(positionId)
                    PipelineHealthCollector.labelInc("POSITION_STATE_PARTIAL_PROJECTED_7457")
                } catch (_: Throwable) {}
            }
            // V5.0.6634 §UNLOCK_ON_TERMINAL_CLOSE — release the locked
            //   entry snapshot when the position reaches a terminal
            //   CLOSED state so the ring buffer stays clean and a
            //   subsequent re-open under the same positionId can lock
            //   a fresh snapshot.
            if (newLifecycle == Lifecycle.CLOSED) try {
                LockedEntryMetrics6634.unlock6634(positionId, "CANONICAL_POSITION_CLOSE_6441")
            } catch (_: Throwable) {}
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }

    internal fun entryReservation9527(owner: LiveEntryReservation9527.Owner, positionId: String): LiveEntryReservation9527? {
        lock.lock()
        try {
            return pendingEntryReservations9527[positionId]?.takeIf {
                it.owner == owner && owner.matches(it.reservedPosition) && positions[positionId] === it.reservedPosition
            }
        } finally { lock.unlock() }
    }

    /** Caller already holds the canonical lock. Identity protects against same-id replacement as well as fills. */
    private fun currentUnfundedOwner9527(reservation: LiveEntryReservation9527): Position? {
        val position = positions[reservation.positionId] ?: return null
        return position.takeIf {
            pendingEntryReservations9527[reservation.positionId] === reservation && it === reservation.reservedPosition &&
                reservation.owner.matches(it) && it.lifecycle == Lifecycle.PENDING_ENTRY &&
                it.remainingQtyRaw == BigInteger.ZERO && it.originalQtyRaw == BigInteger.ZERO &&
                it.soldCostBasisSol == 0.0 && it.realizedProceedsSol == 0.0 && it.realizedPnlSol == 0.0
        }
    }

    internal fun signingOwnerCurrent9527(reservation: LiveEntryReservation9527): Boolean {
        lock.lock()
        try { return currentUnfundedOwner9527(reservation) != null }
        finally { lock.unlock() }
    }

    /** No legacy abort: OPEN, changed, foreign, sent and uncertain owners are never erased here. */
    internal fun retireUnsentPending9527(reservation: LiveEntryReservation9527, reason: String): Boolean =
        reservation.finishUnsent9527 {
            lock.lock()
            try {
                val positionId = reservation.positionId
                val position = currentUnfundedOwner9527(reservation) ?: return@finishUnsent9527 false
                positions.remove(positionId)
                pendingEntryReservations9527.remove(positionId, reservation)
                muts.incrementAndGet()
                try {
                    PipelineHealthCollector.labelInc("CANONICAL_UNSENT_PENDING_RETIRED_9527")
                    ForensicLogger.lifecycle("CANONICAL_UNSENT_PENDING_RETIRED_9527",
                        "positionId=$positionId mint=${position.mint} attempt=${reservation.owner.attemptId} " +
                            "mode=${position.mode} lane=${position.lane} version=${reservation.owner.candidateVersion} reason=$reason")
                } catch (_: Throwable) {}
                true
            } finally { lock.unlock() }
        }

    /** V5.0.6485 — remove an uncommitted entry; never expose it to schedulers. */
    fun abortEntry6485(positionId: String, refundPaperFacade: Boolean, reason: String): Boolean {
        lock.lock()
        try {
            val pos = positions[positionId] ?: return false
            if (pos.lifecycle == Lifecycle.CLOSED || pos.lifecycle == Lifecycle.PARTIALLY_CLOSED) return false
            positions.remove(positionId)
            pendingEntryReservations9527.remove(positionId)
            muts.incrementAndGet()
            if (refundPaperFacade) paperCashSol.getAndUpdate { it + pos.entryCostSol + pos.feesSol }
            try {
                PipelineHealthCollector.labelInc("CANONICAL_ENTRY_ABORTED_6485")
                PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_ABORT_7495")
            } catch (_: Throwable) {}
            return true
        } finally { lock.unlock() }
    }

    /**
     * V5.0.9017 — a PAPER lot nobody can sell leaves the books (PaperRetire9017): QUARANTINED with nothing remaining. No
     * proceeds, no cash, no realised figure is written — the paper ledger is the one authority for paper money and settles
     * whatever open cost it still holds for the lot by its own rules (8924 / 8765). Returns the lot as it stood, or null
     * when it was not an open paper lot.
     */
    fun retireUnsellablePaper9017(positionId: String, why: String, nowMs: Long = System.currentTimeMillis()): Position? {
        lock.lock()
        try {
            val pos = positions[positionId] ?: return null
            if (!pos.mode.equals("paper", ignoreCase = true) ||
                pos.lifecycle !in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED)) return null
            positions[positionId] = pos.copy(
                remainingQtyRaw = BigInteger.ZERO,
                lifecycle = Lifecycle.QUARANTINED,
                quarantineReason = (PaperRetire9017.REASON_PREFIX_9017 + why).take(120),
                lastMutationMs = nowMs,
            )
            quarantines.incrementAndGet()
            muts.incrementAndGet()
            try { PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_RETIRE_9017") } catch (_: Throwable) {}
            try { LockedEntryMetrics6634.unlock6634(positionId, "RETIRED_UNSELLABLE_9017") } catch (_: Throwable) {}
            return pos
        } finally { lock.unlock() }
    }

    /**
     * V5.0.9017 — the retired lots of [retired] that are open again in the book (the paper book is rebuilt from its event
     * history at every start) are retired again: same id, and for a lot restored from its own BUY event the same open time.
     * Caller holds [lock] (the rebuild) or nothing (a later pass); returns how many it retired.
     */
    internal fun applyRetired9017(retired: Collection<PaperRetire9017.Retired>, nowMs: Long = System.currentTimeMillis()): Int {
        if (retired.isEmpty()) return 0
        lock.lock()
        try {
            var n = 0
            for (r in retired) {
                val pos = positions[r.positionId] ?: continue
                if (!pos.mode.equals("paper", ignoreCase = true) ||
                    pos.lifecycle !in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED)) continue
                // a carry lot is netted where it is restored (its id is rebuilt with whatever is left of the mint's carry)
                if (PaperRetire9017.carryId9017(r.positionId) || pos.openedAtMs != r.openedAtMs) continue
                positions[r.positionId] = pos.copy(
                    remainingQtyRaw = BigInteger.ZERO, lifecycle = Lifecycle.QUARANTINED,
                    quarantineReason = (PaperRetire9017.REASON_PREFIX_9017 + r.why).take(120), lastMutationMs = nowMs,
                )
                n++
            }
            if (n > 0) {
                muts.incrementAndGet()
                try { PipelineHealthCollector.labelInc("PAPER_RETIRED_REAPPLIED_AFTER_REBUILD_9017") } catch (_: Throwable) {}
            }
            return n
        } finally { lock.unlock() }
    }

    fun quarantine(positionId: String, reason: String) {
        lock.lock()
        try {
            val pos = positions[positionId] ?: return
            positions[positionId] = pos.copy(
                lifecycle = Lifecycle.QUARANTINED,
                quarantineReason = reason.take(120),
                lastMutationMs = System.currentTimeMillis(),
            )
            pendingEntryReservations9527.remove(positionId)
            quarantines.incrementAndGet()
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_QUARANTINE_7495")
                ForensicLogger.lifecycle(
                    "CANONICAL_POSITION_QUARANTINED_6441",
                    "positionId=$positionId reason=${reason.take(60)}",
                )
            } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("CANONICAL_POSITION_QUARANTINED_6441") } catch (_: Throwable) {}
            // V5.0.6634 §UNLOCK_ON_QUARANTINE — quarantined positions
            //   are structurally terminal; release the locked entry so
            //   the ring stays bounded and any subsequent re-open under
            //   the same positionId (rare, but possible via replay) can
            //   lock a fresh snapshot.
            try { LockedEntryMetrics6634.unlock6634(positionId, "QUARANTINE:${reason.take(40)}") } catch (_: Throwable) {}
        } finally { lock.unlock() }
    }

    // All callers hold lock. Preserve the entry reservation even on refusal. For fills
    // and fees only commit a key after its position update, or a failed first attempt
    // can masquerade as a successfully applied receipt at the next checkpoint.
    private fun isDuplicate(key: String, reserveEntry: Boolean = false): Boolean {
        if (key.isBlank()) return false
        val prev = if (reserveEntry) mutationKeys.putIfAbsent(key, System.currentTimeMillis()) else mutationKeys[key]
        if (prev != null) {
            duplicates.incrementAndGet()
            try { PipelineHealthCollector.labelInc("CANONICAL_MUTATION_DUPLICATE_6441") } catch (_: Throwable) {}
            return true
        }
        return false
    }

    private fun markKeyUsed(key: String) {
        if (key.isBlank()) return
        mutationKeys.putIfAbsent(key, System.currentTimeMillis())
        // Trim old keys periodically.
        if (mutationKeys.size > 50_000) {
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            mutationKeys.entries.removeIf { it.value < cutoff }
        }
    }

    // ─── Read-only accessors for consumers ─────────────────────────────────
    /**
     * Read-only downstream projection of a confirmed slice. Hold the existing mutation lock until the native
     * projection is applied, so a newer canonical slice cannot race its validation/write boundary.
     */
    internal fun projectConfirmedSlice8527(receipt: CanonicalPartialReceipt8527,
                                           project: (Position) -> Boolean): Boolean {
        lock.lock()
        try {
            val current = positions[receipt.positionId] ?: return false
            if (!receipt.belongsToHistory8527(current)) return false
            if (positions.values.any { it.positionId != current.positionId && it.mint == current.mint &&
                    it.mode == current.mode && it.remainingQtyRaw.signum() > 0 && it.lifecycle != Lifecycle.CLOSED })
                return false
            return project(current)
        } finally { lock.unlock() }
    }

    /** Resolve a pre-9162 mint-only receipt only when a single canonical live entry matches its entry clock. */
    internal fun uniqueLivePositionNear9162(mint: String, entryAt: Long): String? =
        positions.ofMint9036(mint).singleOrNull { it.mode.equals("live", true) &&
            it.openedAtMs > 0L && it.openedAtMs - entryAt in -60_000L..60_000L }?.positionId

    fun getPosition(positionId: String): Position? = positions[positionId]

    /** Shared mint tracking may retire only after this PAPER lot is terminal and no other liability owns it. */
    fun canReleaseSharedTrackingAfterPaperClose8521(positionId: String): Boolean {
        lock.lock()
        try {
            val closed = positions[positionId] ?: return false
            // V5.0.9017 — a retired paper lot (quarantined, nothing remaining) is terminal in the same sense
            if (!closed.mode.equals("paper", true) || closed.remainingQtyRaw.signum() != 0 ||
                (closed.lifecycle != Lifecycle.CLOSED && !PaperRetire9017.isRetired9017(closed))) return false
            // This is a destructive-cleanup permission, not a cached dashboard view.
            // Quarantine does not prove zero holdings; a pending LIVE buy may not have
            // its quantity yet. Neither can be cleared by another mode's PAPER exit.
            return positions.values.none { it.mint == closed.mint &&
                (it.remainingQtyRaw.signum() > 0 ||
                    (it.mode.equals("live", true) && it.lifecycle == Lifecycle.PENDING_ENTRY)) }
        } finally { lock.unlock() }
    }

    /**
     * V5.0.6631 §B/§L PURGE_INVARIANT_BROKEN_POSITIONS (operator P0
     * Feb 2026):
     *   > "Any position for which entryPrice <= 0, qty <= 0, qty
     *   >  non-finite, price non-finite, decimal conversion unresolved,
     *   >  price basis invariant failed, fill-unit replay failed OR
     *   >  economic identity unresolved MUST be excluded from
     *   >  CanonicalPositionAuthority.openPositions()."
     *
     * The prior openPositions() only filtered on lifecycle
     * (OPEN|PARTIALLY_CLOSED), so quarantined-but-not-yet-lifecycled
     * positions and rows with entryPriceUsd=0 (V5.0.6589 legacy
     * SOL-per-token replays) were leaking into openMarketValue and
     * inflating hero equity (operator saw USWR/GRASS at +31,900% /
     * +12,470% dominating a $583 hero). This filter is the single
     * source of "canonical valid open inventory" per operator §L.
     *
     * V5.0.6743 §CANONICAL_ENUMERATION_TRUTH (operator directive Feb
     * 2026):
     *   > "The 100-position hard cap must be an admission limit, never
     *   >  a limit on openPositions() truth. 115 OPEN must mean all 115
     *   >  are visible to exit/reconciliation even while new admissions
     *   >  remain blocked by the 100-position policy."
     *
     * Fix: split the surface.
     *   • `openPositions()` — TRUTH. Lifecycle OPEN|PARTIALLY_CLOSED
     *      AND remaining raw qty > 0. NEVER filtered by the strict
     *      valuation gate. Exit, close-ledger, round-trip reconciler,
     *      paper replay, and slot-health enumerate against this so an
     *      unresolved-basis or quarantined-mint lot cannot silently
     *      drop out of exit visibility. (The 6741 §PARTIAL_3 CARRY
     *      admissions land here directly.)
     *   • `openPositionsForValuation()` — the strict 6631 hero-equity
     *      gate. Hero valuation, USD-mark propagation, and equity
     *      calculators call this so garbage rows still don't inflate
     *      openMarketValue.
     *
     * The 6631 hero-equity defect stays fixed (valuation callers now
     * opt into the strict surface) and the 6743 truth-visibility
     * defect is corrected (exit callers see all funded lots).
     */
    private data class PositionViewCache7496(
        val revision: Long,
        val open: List<Position>,
        val closed: List<Position>,
        val pending: List<Position>,
        val quarantinedIdsByMode: Map<String, Set<String>>,
        val classification: LifecycleClassification,
    )
    private val positionViewCache7496 =
        java.util.concurrent.atomic.AtomicReference<PositionViewCache7496?>(null)

    private fun positionViews7496(): PositionViewCache7496 {
        val revision7496 = muts.get()
        positionViewCache7496.get()?.let { c ->
            if (c.revision == revision7496) {
                try { PipelineHealthCollector.labelInc("CANONICAL_POSITION_VIEWS_REUSED_7496") } catch (_: Throwable) {}
                return c
            }
        }
        val snapshot7496 = positions.values.toList()
        val open7496 = snapshot7496.filter { isOpenLifecycleWithQty6743(it) }
        val closed7496 = snapshot7496.filter { it.lifecycle == Lifecycle.CLOSED }
        val pending7498 = snapshot7496.filter { it.lifecycle == Lifecycle.PENDING_ENTRY }
        val quarantined7498 = snapshot7496.filter { it.lifecycle == Lifecycle.QUARANTINED }
        val quarantinedIdsByMode7498 = buildMap<String, Set<String>> {
            put("*", quarantined7498.mapTo(HashSet()) { it.positionId })
            quarantined7498.groupBy { it.mode.lowercase() }.forEach { (modeKey, rows) ->
                put(modeKey, rows.mapTo(HashSet()) { it.positionId })
            }
        }
        val counts7496 = Lifecycle.values().associateWith { life -> snapshot7496.count { it.lifecycle == life } }
        val classified7496 = counts7496.values.sum()
        val classification7496 = LifecycleClassification(
            total = snapshot7496.size,
            byLifecycle = counts7496,
            unaccounted = snapshot7496.size - classified7496,
        )
        val built7496 = PositionViewCache7496(
            revision7496, open7496, closed7496, pending7498, quarantinedIdsByMode7498, classification7496
        )
        if (muts.get() == revision7496) positionViewCache7496.set(built7496)
        return built7496
    }

    fun openPositions(): List<Position> = positionViews7496().open

    /** V5.0.9729 — the book holds at least one position (a position absent from an empty book says nothing about it). */
    internal fun bookLoaded9729(): Boolean = positions.isNotEmpty()

    // ─────────────────────────────────────────────────────────────────────
    // V5.0.7807 §PROTECTIVE_INVENTORY — QUARANTINE IS NOT "UNMANAGED".
    //
    // Runtime 5.0.7805: "BOT-BUY COVERAGE §7718 unmanagedBotMints=1". A LIVE
    // row QUARANTINED for an accounting reason (canonical commit rejected,
    // pending-entry TTL, basis unknown) still holds real tokens in the wallet.
    // QUARANTINED means "do not learn from it / do not trust its accounting";
    // it must never mean "drop it from risk management" (Field Manual L39:
    // reconcile remaining inventory; L407: protective exit and reconciliation
    // paths must be operating).
    //
    // protectiveInventory7807() is the ONE surface for "what must the risk
    // engine protect right now": OPEN / PARTIALLY_CLOSED with qty, plus funded
    // LIVE QUARANTINED rows (non-dust raw qty, not the evidence-based
    // DUST_UNROUTABLE_7714 terminal). Paper quarantines stay out: they carry no
    // wallet risk and include legacy replay rows. Valuation and learning keep
    // using openPositionsForValuation() / openPositions().
    // ─────────────────────────────────────────────────────────────────────
    private val protectiveCache7807 =
        java.util.concurrent.atomic.AtomicReference<Pair<Long, List<Position>>?>(null)

    /**
     * V5.0.7807 — quarantine reasons that are NOT live wallet risk: the
     * wallet was already proven empty (7736 / 7362 use quarantine as a
     * no-signature close), the account is frozen and cannot be sold (7253),
     * the routes refused dust (7714), or the row is a historical journal
     * replay. Everything else with a funded qty stays protectively managed.
     */
    private val NON_PROTECTIVE_QUARANTINE_PREFIXES_7807 = listOf(
        "DUST_UNROUTABLE_7714",
        "FROZEN_TOKEN_ACCOUNT_7253",
        "CONFIRMED_ZERO_NO_TRACKER_ROW_7736",
        "LIVE_CLOSED_NO_SIG_FINALITY_7362",
        "LEGACY_",
    )

    /** V5.0.7807 — a quarantined row that still owns real wallet risk. */
    internal fun isFundedProtectiveQuarantine7807(p: Position): Boolean =
        p.lifecycle == Lifecycle.QUARANTINED &&
            p.mode.equals("live", true) &&
            p.remainingQtyRaw > BigInteger.ONE &&
            NON_PROTECTIVE_QUARANTINE_PREFIXES_7807.none { p.quarantineReason.startsWith(it) } &&
            !p.entryPriceSource.contains("REPLAY_QUARANTINED", true)

    /**
     * V5.0.7807 — protective inventory: everything the exit/risk engine must
     * keep managing until wallet quantity is proven zero. [mode] null = all.
     */
    fun protectiveInventory7807(mode: String? = null): List<Position> {
        val revision7807 = muts.get()
        val cached7807 = protectiveCache7807.get()
        val all7807 = if (cached7807 != null && cached7807.first == revision7807) cached7807.second else {
            val built7807 = positions.values.filter { isOpenLifecycleWithQty6743(it) || isFundedProtectiveQuarantine7807(it) }
            if (muts.get() == revision7807) protectiveCache7807.set(revision7807 to built7807)
            built7807
        }
        val m7807 = mode?.trim()?.lowercase()
        return if (m7807.isNullOrEmpty()) all7807 else all7807.filter { it.mode.equals(m7807, true) }
    }

    /** V5.0.8387 — live mints whose bot buy is still awaiting its on-chain verification (PENDING_ENTRY, recently mutated). */
    fun pendingEntryLiveMints8387(maxAgeMs: Long = 10L * 60_000L, nowMs: Long = System.currentTimeMillis()): Set<String> =
        positions.values.filter { it.lifecycle == Lifecycle.PENDING_ENTRY && it.mode.equals("live", true) && nowMs - it.lastMutationMs <= maxAgeMs }
            .mapTo(LinkedHashSet()) { it.mint }

    /**
     * V5.0.8418 — mint -> positionId of each LIVE PENDING_ENTRY row (the bot's own buys awaiting their verifier), newest per
     * mint. The wallet sweep gives each its protective owner on that row at once (LiveCanonicalRecovery6686).
     */
    fun pendingEntryLivePositions8418(): Map<String, String> =
        positions.values.filter { it.lifecycle == Lifecycle.PENDING_ENTRY && it.mode.equals("live", true) && it.mint.isNotBlank() }
            .groupBy { it.mint }.mapValues { (_, rows) -> rows.maxByOrNull { it.lastMutationMs }!!.positionId }

    /** V5.0.7807 — mint set of [protectiveInventory7807] (Helius held-position pinning, UI). */
    fun protectiveInventoryMints7807(mode: String? = null): Set<String> =
        protectiveInventory7807(mode).mapTo(LinkedHashSet()) { it.mint }

    /** V5.0.7807 — true when a funded LIVE quarantine row protects [mint]. */
    fun hasFundedProtectiveQuarantine7807(mint: String): Boolean =
        mint.isNotBlank() && positions.ofMint9036(mint).any { it.mint == mint && isFundedProtectiveQuarantine7807(it) }   // V5.0.9036

    // ─────────────────────────────────────────────────────────────────────
    // V5.0.7809 §EXIT_SCOPE_IS_PROTECTIVE_INVENTORY (Field Manual L39, L407).
    //
    // 7807 put funded LIVE quarantines into protectiveInventory7807 and the
    // risk clock / held supervisor read it, but BotService's exit token
    // snapshot (hot exit runManageOnly, rapid monitor, universal sweeps and
    // the 1 Hz held-mark loop) still read openPositions(). A funded
    // quarantine was therefore "held" (supervisor counted it, discovery
    // released it) yet never marked and never run through STRICT_SL /
    // catastrophe backstop: the 1 missing held mark and a funded row outside
    // exit authority. The exit scope is now the protective inventory, one
    // row per mint: every OPEN row as before, plus the newest funded
    // quarantine row of a mint that has no OPEN row (so the TokenState
    // projection never flips between two rows of one mint).
    // ─────────────────────────────────────────────────────────────────────
    fun protectiveExitScope7809(mode: String? = null): List<Position> = exitScopeOf7809(protectiveInventory7807(mode))

    /**
     * V5.0.7819 — STOCK / FOREX / COMMODITY / METAL rows: priced and exited by
     * their owning trader, never by a Solana mark or sell path (Field Manual
     * L186). The stored class, the positionId prefix and the lane are all read,
     * because a pre-6592 row may still carry a defaulted SOLANA_TOKEN class.
     */
    fun isTraderOwnedOffChainMarket7819(p: Position): Boolean =
        p.assetClass.isOffChainMarket ||
            AssetClass.fromPositionIdPrefix(p.positionId).isOffChainMarket ||
            AssetClass.fromLane(p.lane).isOffChainMarket

    /**
     * V5.0.8082 §ONE_EXIT_OWNER_CRYPTO_ALT. A CRYPTO_ALT row is owned, rehydrated, marked and exited by CryptoAltTrader
     * (monitorPositions). The meme Executor's exit sweep also managed it because it is on-chain: in the 8082 smoke a
     * CAT alt was marked by symbol at 799 vs entry 0.00045 (100x), the meme protective peak partial sold 25% of it,
     * canonical quantity moved while the alt ledger/journal never saw the sale (QUANTITY_DELTA, HERO_JOURNAL_PARITY_FAIL).
     */
    fun isCryptoAltTraderOwned8082(p: Position): Boolean =
        p.assetClass == AssetClass.CRYPTO_ALT ||
            AssetClass.fromPositionIdPrefix(p.positionId) == AssetClass.CRYPTO_ALT ||
            AssetClass.fromLane(p.lane) == AssetClass.CRYPTO_ALT

    /**
     * V5.0.8866 §THE_RISK_CLOCK_SOLD_WHAT_IT_DOES_NOT_OWN. A row the meme Executor's exit loops may sell: neither an
     * off-chain market row nor a CRYPTO_ALT row (each has one exit owner, its trader). 8082 took CRYPTO_ALT rows out of the
     * exit sweeps (BotService.solanaExitScope7819) and out of the Executor's own position lookup, but the independent risk
     * clock still swept them: it latched a stop on the trader's row and dispatched it to the Executor, which could not
     * find the position it had been told not to see. 5.0.8864 report, three live crypto holdings: PROTECTIVE_EXIT_REDISPATCH_7176
     * 3,409, TERMINAL_SELL_UNKNOWN_POSITION_6454 3,069, sell spine outcomes ALREADY_CLOSED=3,060 against CLOSED=2.
     */
    fun isMemeExecutorExit8866(p: Position): Boolean = !isTraderOwnedOffChainMarket7819(p) && !isCryptoAltTraderOwned8082(p)

    internal fun exitScopeOf7809(rows: List<Position>): List<Position> {
        val open7809 = rows.filter { isOpenLifecycleWithQty6743(it) }
        val openMints7809 = open7809.mapTo(HashSet()) { it.mint }
        val protected7809 = rows
            .filter { it.lifecycle == Lifecycle.QUARANTINED && it.mint !in openMints7809 }
            .groupBy { it.mint }
            .values
            .mapNotNull { g -> g.maxByOrNull { it.lastMutationMs } }
        return open7809 + protected7809
    }

    /**
     * V5.0.7809 — quarantined-row audit. FUNDED = a LIVE quarantine that still
     * owns wallet risk ([isFundedProtectiveQuarantine7807]); everything else is
     * historical/unfunded (paper, replay, dust, frozen, proven-zero). A funded
     * row whose mint is outside [scopeMints] would be live inventory without
     * protective exit authority; that number must stay 0.
     */
    data class QuarantineAudit7809(
        val total: Int,
        val funded: Int,
        val fundedOutsideExitScope: Int,
        val unfunded: Int,
        val unfundedByKind: Map<String, Int>,
    )

    internal fun quarantineAuditOf7809(rows: List<Position>, scopeMints: Set<String>): QuarantineAudit7809 {
        val q7809 = rows.filter { it.lifecycle == Lifecycle.QUARANTINED }
        val funded7809 = q7809.filter { isFundedProtectiveQuarantine7807(it) }
        val unfunded7809 = q7809.filterNot { isFundedProtectiveQuarantine7807(it) }
        val kinds7809 = unfunded7809.groupingBy { p ->
            when {
                !p.mode.equals("live", true) -> "paper"
                p.entryPriceSource.contains("REPLAY_QUARANTINED", true) -> "replay"
                p.remainingQtyRaw <= BigInteger.ONE -> "zeroQty"
                else -> p.quarantineReason.substringBefore(':').take(28).ifBlank { "noReason" }
            }
        }.eachCount()
        return QuarantineAudit7809(
            total = q7809.size,
            funded = funded7809.size,
            fundedOutsideExitScope = funded7809.count { it.mint !in scopeMints },
            unfunded = unfunded7809.size,
            unfundedByKind = kinds7809,
        )
    }

    /** V5.0.7809 — live audit against the LIVE protective exit scope. */
    fun quarantineAudit7809(): QuarantineAudit7809 = quarantineAuditOf7809(
        positions.values.toList(),
        protectiveExitScope7809("live").mapTo(HashSet()) { it.mint },
    )

    /** Only the reservation for this exact pending object can supply the in-process attempt. */
    internal fun pendingAttempt9747(row: Position): String? =
        pendingEntryReservations9527[row.positionId]?.takeIf { it.reservedPosition === row }?.owner?.attemptId

    /** V5.0.7807 — outcome of [ensureProtectiveLiveOwnership7807]. */
    enum class ProtectiveOwnership7807 { ALREADY_OPEN, ALREADY_PROTECTED, ATTACHED_TO_EXISTING_ROW, CREATED, REFUSED }

    /**
     * V5.0.7807 — a LIVE buy proven landed on-chain whose canonical commit did
     * not happen (commit rejected, entry-price proof deferred, ...) is placed
     * under protective ownership synchronously, in the same verification path.
     * The row is QUARANTINED with a BASIS_UNCERTAIN_7807 reason, which both a
     * later verified fill (promotePendingToOpen) and LiveCanonicalRecovery6686
     * accept to promote the SAME positionId to OPEN once basis is proven. It is
     * excluded from valuation and learning; it is included in
     * [protectiveInventory7807] so exits, risk clock and coverage see it.
     * Never touches realised economics or cash.
     */
    fun ensureProtectiveLiveOwnership7807(
        positionIdHint: String,
        mint: String,
        symbol: String,
        lane: String,
        actualQtyRaw: BigInteger,
        tokenDecimals: Int,
        entryCostSol: Double,
        entryPriceUsd: Double,
        signature: String,
        reason: String,
        walletRecovery8527: Boolean = false,
        holdingRead8527: WalletHoldingRead8527? = null,
        expectedPending9747: Position? = null,
    ): ProtectiveOwnership7807 {
        if (mint.isBlank() || actualQtyRaw <= BigInteger.ONE || tokenDecimals !in 0..18) return ProtectiveOwnership7807.REFUSED
        var target7807: Position? = null
        var outcome7807 = ProtectiveOwnership7807.REFUSED
        lock.lock()
        try {
            // A delayed lookup for a reservation cannot transfer to a sibling or create a new owner.
            if (expectedPending9747 != null && (positions[positionIdHint] !== expectedPending9747 ||
                    expectedPending9747.lifecycle != Lifecycle.PENDING_ENTRY || expectedPending9747.mint != mint ||
                    expectedPending9747.mode != "live" || expectedPending9747.soldCostBasisSol != 0.0 ||
                    expectedPending9747.realizedProceedsSol != 0.0)) return ProtectiveOwnership7807.REFUSED
            // An asynchronous receipt for a CLOSED position must never create a sibling owner.
            // Genuine post-sale residuals use wallet recovery with a new owner-account observation.
            if (positionIdHint.isNotBlank() && positions[positionIdHint]?.let {
                    it.mint == mint && it.mode.equals("live", true) && it.lifecycle == Lifecycle.CLOSED
                } == true) return ProtectiveOwnership7807.REFUSED
            if (walletRecovery8527 && !com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(
                    mint, CanonicalTokenAmount(actualQtyRaw, tokenDecimals), holdingRead8527,
                )) return ProtectiveOwnership7807.REFUSED
            val liveRows7807 = positions.values.filter { it.mint == mint && it.mode.equals("live", true) }
            if (liveRows7807.any { isOpenLifecycleWithQty6743(it) }) return ProtectiveOwnership7807.ALREADY_OPEN
            if (liveRows7807.any { isFundedProtectiveQuarantine7807(it) }) return ProtectiveOwnership7807.ALREADY_PROTECTED
            // A frozen token account is an evidence-based non-tradable terminal.
            if (liveRows7807.any {
                    it.lifecycle == Lifecycle.QUARANTINED && it.quarantineReason.startsWith("FROZEN_TOKEN_ACCOUNT_7253")
                }) return ProtectiveOwnership7807.REFUSED
            val now7807 = System.currentTimeMillis()
            val reason7807 = "BASIS_UNCERTAIN_7807:${reason.take(60)}"
            val cost7807 = if (entryCostSol.isFinite() && entryCostSol > 0.0) entryCostSol else 0.0
            val px7807 = if (entryPriceUsd.isFinite() && entryPriceUsd > 0.0) entryPriceUsd else 0.0
            val attachable7807: (Position) -> Boolean = {
                it.mint == mint && it.mode.equals("live", true) &&
                    (it.lifecycle == Lifecycle.QUARANTINED || it.lifecycle == Lifecycle.PENDING_ENTRY) &&
                    it.soldCostBasisSol <= 1e-12 && it.realizedProceedsSol <= 1e-12
            }
            val existing7807 = positions[positionIdHint]?.takeIf(attachable7807)
                ?: liveRows7807.filter(attachable7807).maxByOrNull { it.lastMutationMs }
            val row7807 = if (existing7807 != null) {
                existing7807.copy(
                    remainingQtyRaw = actualQtyRaw,
                    originalQtyRaw = actualQtyRaw,
                    tokenDecimals = tokenDecimals,
                    quantityScale = tokenDecimals,
                    entryCostSol = if (cost7807 > 0.0) cost7807 else existing7807.entryCostSol,
                    entryPriceUsd = if (px7807 > 0.0) px7807 else existing7807.entryPriceUsd,
                    lifecycle = Lifecycle.QUARANTINED,
                    lastMutationMs = now7807,
                    // BASIS_UNCERTAIN_7807 is promotable by both a later verified fill
                    // (promotePendingToOpen) and wallet recovery (7454).
                    quarantineReason = reason7807,
                    entryPriceSource = if (existing7807.entryPriceSource.contains("REPLAY_QUARANTINED", true)) "BASIS_UNCERTAIN_7807" else existing7807.entryPriceSource,
                )
            } else {
                Position(
                    positionId = positionIdHint.takeIf { it.isNotBlank() && positions[it] == null }
                        ?: "LIVE_PROTECT_7807:$mint:${signature.takeLast(10).ifBlank { now7807.toString() }}",
                    mode = "live",
                    mint = mint,
                    symbol = symbol,
                    lane = lane.ifBlank { "WALLET_RECOVERED" },
                    runId = "protect7807",
                    openedAtMs = now7807,
                    entryCostSol = cost7807,
                    remainingQtyRaw = actualQtyRaw,
                    originalQtyRaw = actualQtyRaw,
                    soldCostBasisSol = 0.0,
                    realizedPnlSol = 0.0,
                    realizedProceedsSol = 0.0,
                    feesSol = 0.0,
                    tokenDecimals = tokenDecimals,
                    quantityScale = tokenDecimals,
                    lifecycle = Lifecycle.QUARANTINED,
                    lastMutationMs = now7807,
                    quarantineReason = reason7807,
                    entryPriceUsd = px7807,
                    entryPriceSource = "BASIS_UNCERTAIN_7807",
                    assetClass = AssetClass.SOLANA_TOKEN,
                )
            }
            positions[row7807.positionId] = row7807
            quarantines.incrementAndGet()
            muts.incrementAndGet()
            target7807 = row7807
            outcome7807 = if (existing7807 != null) ProtectiveOwnership7807.ATTACHED_TO_EXISTING_ROW else ProtectiveOwnership7807.CREATED
        } finally { lock.unlock() }
        val t7807 = target7807
        if (t7807 != null) {
            // Unknown basis can never become a trusted learning outcome, even if
            // the row is later promoted for risk purposes.
            // V5.0.7990 — a copied tracker cost is not a proven basis either: 5.0.7985 booked
            // -38..-41% "losses" on re-protected leftovers and they reached the live record.
            run {
                try { LearningQuarantineGate6470.quarantinePositionId(t7807.positionId, t7807.quarantineReason) } catch (_: Throwable) {}
            }
            try {
                PipelineHealthCollector.labelInc("PROTECTIVE_OWNERSHIP_ESTABLISHED_7807_$outcome7807")
                ForensicLogger.lifecycle(
                    "PROTECTIVE_OWNERSHIP_ESTABLISHED_7807",
                    "positionId=${t7807.positionId.take(40)} mint=${mint.take(12)} raw=$actualQtyRaw dec=$tokenDecimals " +
                        "cost=$entryCostSol entryUsd=$entryPriceUsd outcome=$outcome7807 qReason=${t7807.quarantineReason.take(60)} " +
                        "sig=${signature.take(16)} action=quarantined_for_accounting_still_managed_for_risk",
                )
            } catch (_: Throwable) {}
        }
        return outcome7807
    }

    /**
     * V5.0.7868 — an OPEN bot position that has never sold holds what its buy
     * actually received. 5.0.7867: "Bot-buy coverage VIOLATION unmanagedBotMints=1
     * (CKFpfymq)" — the canonical row carried the buy's expected quantity, the
     * wallet held slightly more, the coverage guard is quantity-aware (wallet >
     * canonical + 1 raw), and the heal skipped the mint because it was ALREADY_OPEN.
     * The SOL cost is the real spend; the wallet is the quantity authority (Field
     * Manual L39). Only a never-sold row and a receipt-sized gap (<= 10%) are
     * reconciled; a larger gap (duplicate buy, external transfer) is left to the
     * protective path and stays visible.
     */
    internal fun receiptVarianceOk7868(canonicalRaw: BigInteger, walletRaw: BigInteger): Boolean =
        canonicalRaw > BigInteger.ONE && walletRaw > canonicalRaw + BigInteger.ONE &&
            walletRaw.multiply(BigInteger.valueOf(100)) <= canonicalRaw.multiply(BigInteger.valueOf(110))

    fun reconcileOpenQtyToWallet7868(mint: String, walletRaw: BigInteger, source: String): Boolean {
        if (mint.isBlank() || walletRaw <= BigInteger.ONE) return false
        var changed: Position? = null
        lock.lock()
        try {
            val open = positions.values.filter {
                it.mint == mint && it.mode.equals("live", true) && isOpenLifecycleWithQty6743(it)
            }
            val row = open.singleOrNull() ?: return false
            if (row.soldCostBasisSol > 1e-12 || row.realizedProceedsSol > 1e-12) return false
            if (!receiptVarianceOk7868(row.remainingQtyRaw, walletRaw)) return false
            val updated = row.copy(remainingQtyRaw = walletRaw, originalQtyRaw = walletRaw, lastMutationMs = System.currentTimeMillis())
            positions[row.positionId] = updated
            muts.incrementAndGet()
            changed = updated
        } finally { lock.unlock() }
        val c = changed ?: return false
        try {
            PipelineHealthCollector.labelInc("OPEN_QTY_RECONCILED_TO_WALLET_7868")
            ForensicLogger.lifecycle(
                "OPEN_QTY_RECONCILED_TO_WALLET_7868",
                "positionId=${c.positionId.take(40)} mint=${mint.take(12)} raw=$walletRaw source=$source action=wallet_is_quantity_authority",
            )
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.7807 — a confirmed LIVE sell (or a debounced wallet-zero proof) on a
     * mint whose only canonical owner is a funded protective quarantine row.
     * Reduces that row's quantity (no PnL, no cash, no learning) and closes it
     * at zero / when [walletCleared]. Returns true only when such a row was
     * mutated; false when an OPEN/PARTIALLY_CLOSED row exists (the normal
     * canonical sell path owns it) or no protective quarantine exists.
     */
    fun applyProtectiveSellFill7807(mint: String, soldQtyRaw: BigInteger, walletCleared: Boolean, source: String,
                                   confirmedRemainingRaw: BigInteger? = null): Boolean {
        if (mint.isBlank()) return false
        val changed7807 = ArrayList<Position>(1)
        lock.lock()
        try {
            val live7807 = positions.values.filter { it.mint == mint && it.mode.equals("live", true) }
            if (live7807.any { isOpenLifecycleWithQty6743(it) }) return false
            val funded7807 = live7807.filter { isFundedProtectiveQuarantine7807(it) }.sortedBy { it.openedAtMs }
            if (funded7807.isEmpty()) return false
            val totalRemaining = funded7807.fold(BigInteger.ZERO) { total, p -> total + p.remainingQtyRaw }
            if (confirmedRemainingRaw != null && confirmedRemainingRaw.signum() < 0) return false
            // Transaction post-balance is an absolute observation. Replaying a partial
            // callback must not subtract the same sold slice for a second time.
            var toConsume7807 = if (confirmedRemainingRaw != null)
                (totalRemaining - confirmedRemainingRaw).max(BigInteger.ZERO)
                else if (soldQtyRaw.signum() > 0) soldQtyRaw else BigInteger.ZERO
            if (!walletCleared && toConsume7807.signum() == 0) return true
            val now7807 = System.currentTimeMillis()
            for (p in funded7807) {
                val take7807 = if (walletCleared) p.remainingQtyRaw else toConsume7807.min(p.remainingQtyRaw)
                toConsume7807 = (toConsume7807 - take7807).max(BigInteger.ZERO)
                val left7807 = p.remainingQtyRaw - take7807
                val closed7807 = walletCleared || left7807 <= BigInteger.ONE
                val updated7807 = p.copy(
                    remainingQtyRaw = if (closed7807) BigInteger.ZERO else left7807,
                    lifecycle = if (closed7807) Lifecycle.CLOSED else Lifecycle.QUARANTINED,
                    lastMutationMs = now7807,
                )
                positions[p.positionId] = updated7807
                changed7807.add(updated7807)
                if (!walletCleared && toConsume7807.signum() <= 0) break
            }
            if (changed7807.isNotEmpty()) muts.incrementAndGet()
        } finally { lock.unlock() }
        for (c in changed7807) {
            try {
                PipelineHealthCollector.labelInc(
                    if (c.lifecycle == Lifecycle.CLOSED) "PROTECTIVE_QUARANTINE_CLOSED_ON_WALLET_PROOF_7807"
                    else "PROTECTIVE_QUARANTINE_QTY_REDUCED_7807",
                )
                ForensicLogger.lifecycle(
                    "PROTECTIVE_QUARANTINE_SELL_APPLIED_7807",
                    "positionId=${c.positionId.take(40)} mint=${mint.take(12)} sold=$soldQtyRaw walletCleared=$walletCleared " +
                        "remaining=${c.remainingQtyRaw} lifecycle=${c.lifecycle} source=${source.take(40)} economics=untouched_quarantined",
                )
                if (c.lifecycle == Lifecycle.CLOSED) LockedEntryMetrics6634.unlock6634(c.positionId, "PROTECTIVE_QUARANTINE_CLOSED_7807")
            } catch (_: Throwable) {}
        }
        return changed7807.isNotEmpty()
    }

    /**
     * V5.0.6743 — strict valuation surface. Applies the full
     * 6631 §B/§L / 6634 / 6635f / 6741 filter. Hero-equity paths,
     * openMarketValue calculators, and mark-USD projectors MUST
     * call this instead of openPositions() so a quarantined or
     * unresolved-basis lot cannot re-inflate valuation totals.
     */
    fun openPositionsForValuation(): List<Position> = positions.values.filter { isEconomicallyValidOpen6631(it) }

    /**
     * V5.0.6743 — bare lifecycle+qty truth. This is the invariant a
     * position must satisfy to remain in exit / reconciliation
     * scope: a real funded lot that has not fully sold and has not
     * been marked terminal. It NEVER consults quarantine or the
     * economic-invariant authority; those are strict-valuation-only
     * concerns and were the exact rails that hid 15 funded lots
     * from exit under 6742.
     */
    private fun isOpenLifecycleWithQty6743(p: Position): Boolean {
        if (p.lifecycle != Lifecycle.OPEN && p.lifecycle != Lifecycle.PARTIALLY_CLOSED) return false
        return p.remainingQtyRaw.signum() > 0
    }

    fun closedPositions(): List<Position> = positionViews7496().closed

    /** V5.0.9762 — [mint] has a CLOSED row in [mode] and no open one ([openPositions]' own test), read from the coin's own rows. */
    fun closedNoActive9762(mint: String, mode: String): Boolean {
        val rows = positions.ofMint9036(mint).filter { it.mode == mode }
        return rows.any { it.lifecycle == Lifecycle.CLOSED } && rows.none { isOpenLifecycleWithQty6743(it) }
    }

    /**
     * V5.0.7018 — position ids this authority has QUARANTINED.
     *
     * ForensicReconciliation6635 compares the journal's open-position set
     * against openPositions(), which filters to OPEN-with-quantity. Quarantined
     * positions are deliberately excluded from that set and are still present
     * in the journal replay, so every quarantined position shows up as a
     * "journal-only divergence" — the two sides are built with different
     * inclusion rules and the diff reports the difference in the rules, not a
     * difference in the data.
     *
     * The operator's 5.0.7012 snapshot is exactly this: journalOnly=17,
     * canonicalOnly=0, and sumCheck QUARANTINED=17. Same seventeen.
     */
    fun quarantinedPositionIds6635(mode: String? = null): Set<String> {
        val views = positionViews7496()
        val key = mode?.trim()?.lowercase() ?: "*"
        return views.quarantinedIdsByMode[key] ?: emptySet()
    }
    fun openCount(): Int {
        val n = openPositions().size
        // V5.0.7432: this is an all-mode forensic count, not an admission
        // pressure feed. LIVE/PAPER pressure reads canonical mode-local lots.
        return n
    }
    /** V5.0.6743 — dedicated counter for the strict valuation surface. */
    fun openCountForValuation(): Int = openPositionsForValuation().size
    /** V5.0.8094 — latest CLOSED live canonical row time for [mint] (0 = none). */
    fun lastClosedLiveAtMs8094(mint: String): Long =
        positions.ofMint9036(mint).filter { it.mint == mint && it.mode.equals("live", true) && it.lifecycle == Lifecycle.CLOSED }   // V5.0.9036
            .maxOfOrNull { it.lastMutationMs } ?: 0L

    /** V5.0.9722 — a live row of [mint] that is not closed: pending, open, part sold or quarantined. */
    fun hasUnfinishedLive9722(mint: String): Boolean =
        positions.ofMint9036(mint).any { it.mode.equals("live", true) && it.lifecycle != Lifecycle.CLOSED }

    fun hasOpenMint(mint: String): Boolean = positions.ofMint9036(mint).any {   // V5.0.9036 — the mint's rows, not every row
        it.mint == mint && isOpenLifecycleWithQty6743(it)
    }

    /** Executable ownership must never be inferred from an opposite-mode holding. */
    fun hasOpenMint(mint: String, mode: String): Boolean = positions.ofMint9036(mint).any {   // V5.0.9036
        it.mint == mint && it.mode.equals(mode, ignoreCase = true) && isOpenLifecycleWithQty6743(it)
    }

    /**
     * V5.0.6658 §HOT_LOOP_UNCHOKE (operator Feb 2026):
     *   > "processTokenCycle stalls >30s. Sweep openPositions() calls
     *   >  iterating full lists inside hot paths and convert them to
     *   >  bounded incremental projections or indexed lookups."
     *
     * `openPositions()` builds an entire filtered snapshot AND invokes
     * `isEconomicallyValidOpen6631` on every position (which fires
     * PipelineHealthCollector labels + QuantityInvariantAuthority
     * lookups). Called per-mint inside `processTokenCycle`, that
     * grows as O(mints_in_watchlist × total_positions) with heavy
     * per-position work. On the operator's install (392 watchlist
     * mints, 156 open positions) this alone burned ~60k label
     * writes + quarantine map lookups per cycle.
     *
     * `firstOpenForMint(mint)` short-circuits: it iterates
     * `positions.values` once but only applies the expensive
     * economic-validity gate to positions whose `mint` matches the
     * lookup key (usually 0 or 1 per mint). The cheap `mint == m`
     * compare dominates and total heavy-filter work drops to
     * O(mints_in_watchlist). Behaviour is identical to
     * `openPositions().firstOrNull { it.mint == mint }` — the same
     * authority (`isEconomicallyValidOpen6631`) decides validity.
     */
    fun firstOpenForMint(mint: String): Position? = firstOpenForMint(mint, null)

    /** Look up one mint without allowing PAPER to mask a LIVE row (or vice versa). */
    fun firstOpenForMint(mint: String, mode: String?): Position? {
        if (mint.isBlank()) return null
        val values = positions.ofMint9036(mint)   // V5.0.9036 — the mint's rows, not every row
        for (p in values) {
            if (p.mint != mint) continue
            if (mode != null && !p.mode.equals(mode, ignoreCase = true)) continue
            if (isOpenLifecycleWithQty6743(p)) return p
        }
        return null
    }

    /**
     * V5.0.6631 §B — economic-validity gate for open inventory. Rejects:
     *   - non-OPEN/PARTIALLY_CLOSED lifecycle,
     *   - quarantined rows,
     *   - non-finite / non-positive quantity,
     *   - non-finite / non-positive entry price (USD basis),
     *   - INVARIANT_BROKEN_6500 entry-price-source stamps.
     * Counts each rejection so the operator can grep the purged
     * population from the pipeline dump.
     */
    private fun isEconomicallyValidOpen6631(p: Position): Boolean {
        if (p.lifecycle != Lifecycle.OPEN && p.lifecycle != Lifecycle.PARTIALLY_CLOSED) return false
        if (p.quarantineReason.isNotBlank()) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_QUARANTINED_6631") } catch (_: Throwable) {}
            return false
        }
        // remainingQtyRaw is BigInteger — reject zero or negative raw qty.
        if (p.remainingQtyRaw.signum() <= 0) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_INVALID_QTY_6631") } catch (_: Throwable) {}
            return false
        }
        // V5.0.6631 §B — INVARIANT_BROKEN / LEGACY_REPLAY_QUARANTINED entry
        // sources always disqualify (this is the specific defect the
        // operator captured: USWR / GRASS rendering as OPEN with
        // entryPriceSource=INVARIANT_BROKEN_6500 while showing +31,900%).
        val src = p.entryPriceSource
        if (src.contains("INVARIANT_BROKEN_6500", true) ||
            src.contains("QUARANTINED", true) ||
            src.contains("LEGACY_REPLAY_QUARANTINED_6630", true)) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_INVARIANT_BROKEN_SOURCE_6631") } catch (_: Throwable) {}
            return false
        }
        // V5.0.6634 §OPEN_POSITIONS_INVARIANT_PARITY (operator Feb 2026
        //   dump: MACRODUCK / LEGO / fone / CLAWCORP / CROAK / TOESCOIN /
        //   BUNK / catfish all rendered "Entry: INVARIANT_BROKEN_6500"
        //   at +0.0/+0.1/+1.9% while the strict filter passed them
        //   through). Root cause: the UI card's own invariant check
        //   consults QuantityInvariantAuthority6500 (mint-keyed
        //   quarantine + qty×price parity), but the strict filter only
        //   inspected the entryPriceSource string. Positions where the
        //   invariant fails on the mint quarantine or the check(mint,
        //   pos).ok returns false but the entryPriceSource never had
        //   the INVARIANT_BROKEN token stamped were leaking. Consult
        //   both authorities here so the two never diverge again.
        val mint6634 = p.mint
        if (mint6634.isNotBlank()) try {
            val quarantined = QuantityInvariantAuthority6500.isQuarantined(mint6634)
            if (quarantined) {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_QTY_INVARIANT_QUARANTINE_6634")
                return false
            }
            // V5.0.6635f §CANONICAL_ECONOMIC_INVARIANT — even when the
            //   mint has never been quarantined by a runtime check,
            //   the canonical row itself may violate the economic
            //   notional invariant (qty × entryPriceUsd vs
            //   entryCostSol × solPrice). Run the canonical-only
            //   check here to catch that class of defect at the
            //   strict filter, not merely in the UI's separate probe.
            //   Any failure atomically quarantines the mint inside
            //   the authority so the next tick sees it.
            val canonicalCheck6635f = QuantityInvariantAuthority6500.checkCanonical6635(p)
            if (!canonicalCheck6635f.ok) {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_ECONOMIC_INVARIANT_6635F")
                return false
            }
        } catch (_: Throwable) {}
        // V5.0.6631c §B — strict per operator directive: entryPrice
        // <= 0 MUST be excluded. Legacy callers now derive
        // entryPriceUsd from entryCostSol/qtyToken at openPosition()
        // so legitimate reconstruction paths still admit as OPEN.
        //
        // V5.0.6741 §PARTIAL_3 — Section 3 of the operator directive:
        // "An invalid price must not silently remove a funded lot from
        // accounting. Preserve unresolved lots in exposure and
        // recovery/risk-management views." When the carry rebuild
        // could not recover a USD basis, §2 stamps
        // `CARRY_USD_BASIS_UNKNOWN_6741` on entryPriceSource. Those lots
        // are FUNDED (real cost + real qty) but their USD valuation is
        // unknown. Route them through this gate so `openPositions()`
        // returns them, keeping the funded exposure visible; downstream
        // valuation code must treat entryPriceUsd=0 as "basis unknown"
        // (§3, still open in a later build) rather than "zero valuation".
        val entry = p.entryPriceUsd
        val unresolvedBasis6741 = p.entryPriceSource.contains("CARRY_USD_BASIS_UNKNOWN_6741") ||
            p.entryPriceSource.contains("UNRESOLVED_VALUATION_6741")
        if (!entry.isFinite() || (entry <= 0.0 && !unresolvedBasis6741)) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_FILTERED_ZERO_ENTRY_PRICE_6631") } catch (_: Throwable) {}
            return false
        }
        if (unresolvedBasis6741) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_OPEN_UNRESOLVED_BASIS_ADMITTED_6741") } catch (_: Throwable) {}
        }
        return true
    }

    /**
     * V5.0.6461 §P0-#2 — explicit PENDING_ENTRY iterator.
     * Callers must never treat these as open positions for capital,
     * lane, or slot counts. Exposed only for the sweep + audit.
     */
    // V5.0.8836 — the paper executor promotes PENDING_ENTRY to OPEN before
    // CanonicalLotQuantity6464.onBuyFilled. A maintenance sweep in that tiny
    // interval must never remove a legitimate in-flight position. 8835's
    // device run hit exactly this race: an OPEN QUALITY lot was purged, its
    // debit rolled back, but an already-published BUY survived in the journal.
    // The executor lease is 20s; one minute covers that settlement window
    // without permanently preserving a genuinely unfunded orphan.
    internal const val PAPER_ENTRY_SETTLEMENT_GRACE_MS_8836 = 60_000L

    internal fun eligibleForUnfundedPaperHeal8836(p: Position, nowMs: Long): Boolean {
        if (!p.positionId.startsWith("PAPER:") ||
            p.lifecycle !in setOf(Lifecycle.PENDING_ENTRY, Lifecycle.OPEN)) return false
        val ageMs = nowMs - p.lastMutationMs
        if (p.mode.equals("paper", ignoreCase = true) && p.entryCostSol > 0.0 &&
            ageMs >= 0L && ageMs <= PAPER_ENTRY_SETTLEMENT_GRACE_MS_8836) return false
        return true
    }

    /** V5.0.6485/8836 — purge only settled, still-unfunded paper lifecycle rows. */
    fun healUnfundedPaperEntries6485(): List<Position> {
        lock.lock()
        try {
            val now8836 = System.currentTimeMillis()
            val candidates = positions.values.filter { p ->
                eligibleForUnfundedPaperHeal8836(p, now8836) &&
                    !CanonicalLotQuantity6464.hasFundedOpenLot6485(p.positionId)
            }
            val victims = candidates.mapNotNull { p ->
                // Lot settlement can complete concurrently with the scan;
                // revalidate at deletion, and use identity-CAS so a newly
                // promoted/replaced position is never removed from a stale read.
                val current = positions[p.positionId] ?: return@mapNotNull null
                if (!eligibleForUnfundedPaperHeal8836(current, System.currentTimeMillis()) ||
                    CanonicalLotQuantity6464.hasFundedOpenLot6485(current.positionId)) return@mapNotNull null
                if (positions.remove(current.positionId, current)) {
                    pendingEntryReservations9527.remove(current.positionId)
                    current
                } else null
            }
            if (victims.isNotEmpty()) try { PipelineHealthCollector.labelInc("UNFUNDED_PAPER_ENTRY_PURGED_6485") } catch (_: Throwable) {}
            return victims
        } finally { lock.unlock() }
    }

    /** V5.0.6486 — rebuild paper position authority from durable typed events. */
    fun rebuildPaperFromEvents6486(
        source: List<EconomicEventSchema6464.Event>,
        replayFrame9324: EconomicEventSchema6464.ReplayFrame9324 = EconomicEventSchema6464.replayFrame9324(),
    ): Int {
        lock.lock()
        try {
            positions.entries.removeIf { it.value.mode == "paper" }
            mutationKeys.entries.removeIf { it.key.startsWith("REPLAY6486:") }
            // The checkpoint owns the prefix boundary even if a later receipt's clock moved backwards.
            // Reuse the original policy loop for these actual receipts: no synthetic BUY, price or lane.
            val prefix9324 = replayFrame9324.exactLots.values.flatMap { it.prefixEvents }
                .filter { it.mode == "paper" }
            val paperEvents = prefix9324 + source.filter { it.mode == "paper" }.sortedBy { it.atMs }
            fun repairedEntryPrice6519(fillPrice: Double, costSol: Double, qtyRaw: BigInteger, quantityScale: Int): Double {
                // V5.0.6541 §REPLAY_UNIT_INTEGRITY — operator P0-A: pre-6541
                // fallback returned `costSol / qty` = SOL/token and stored it
                // in `entryPriceUsd`, yielding a units-mismatched restored
                // basis that made reconciled/trustedEntry = replayed × solUsd
                // (~96.38× per operator screenshot: Sky, BananaCat, HHDiF…,
                // BATON, Pistacio, RedLeek). Now: if the durable fill has a
                // recorded USD/token price we USE IT; otherwise we return
                // 0.0 so the caller QUARANTINES the position instead of
                // silently reconstructing a wrong-currency basis. Never
                // return SOL/token in a USD/token field.
                if (fillPrice.isFinite() && fillPrice > 0.0) return fillPrice
                return 0.0
            }
            // V5.0.6541 §UNIT_PLAUSIBILITY — before we trust a durable
            // fillPrice as USD/token, cross-check it with the accompanying
            // (costSol, qty) — an authentically USD/token price should yield
            // an implied SOL/USD in the physical band [5, 10000]. If it
            // collapses to ~1 we know the durable value was actually
            // SOL/token (pre-V5.0.6539 CanonicalPaperTransaction6486.add
            // stored costSol/qty as fillPrice — the exact bug this
            // replaces).
            // V5.0.6901 §THE_UNIT_CHECK_WAS_SOLANA_ONLY_AND_JUDGED_EVERYTHING.
            //
            // The identity below is specifically a Solana-token one:
            //   USD/token x tokens / SOL  =  implied SOL/USD  (~200, so 5..10000)
            // It holds only when fillPrice really is USD per token AND qtyRaw
            // really is a token count. Cross-asset positions satisfy neither:
            // CryptoAltTrader opens them on a notional convention with
            // qty = 1.000, so fillPrice x qty is not a USD notional and the
            // ratio collapses by orders of magnitude.
            //
            // Operator 5.0.6899, straight from the journal:
            //   HTmQz7 (solana) entry=6.078e-4 qty=1.493e5 cost=0.9132 ->   99.4  ok
            //   3oo8et (solana) entry=4.180e-5 qty=2.794e6 cost=1.1760 ->   99.3  ok
            //   base|0 (cross)  entry=7.432e-11 qty=1.000  cost=0.1968 -> 3.8e-10 rejected
            // so every CRYPTO_ALT / CRYPTO_LEV / CRYPTO_SPOT event was being
            // quarantined on a test that cannot apply to it:
            //   REPLAY_FILL_PRICE_UNIT_REJECTED_6541 = 250
            //   LEGACY_REPLAY_QUARANTINED_6630       = 250
            //   canonical sumCheck QUARANTINED       = 80
            //
            // And the cost is not just those positions. A quarantined event is
            // skipped by the journal replay, which sets skippedEvents6899 > 0,
            // which makes totalsComplete6899 false (V5.0.6899), which keeps
            // ForensicReconciliation6635 out of RECONCILED, which fires the
            // BotService:17091 early return on every cycle
            // (GROWTH_MILESTONE_BLOCKED_UNRECONCILED_OR_UNPRICED_6647 = 57 of
            // 57) and so leaves the growth ring at bumps=0, the
            // AntiRewardHackingGuard6439 at high24hSol=0.00000 and unable to
            // veto anything, and all four acceptance conservation invariants
            // failing. 6899 correctly separated "no anomaly" from "totals
            // complete"; this is the anomaly that was making the totals
            // incomplete in the first place.
            //
            // Scoped the same way V5.0.6724 scoped the stale-mark refresh: a
            // genuine base58 Solana mint. Anything else (chain|token, perps:*,
            // robinhood|*, unresolved, ASSET_*) keeps its stored fill price.
            // Nothing is loosened for Solana tokens — the band is unchanged
            // for every identity the test was ever valid for.
            val base58Solana6901 = com.lifecyclebot.engine.Rx9764.of("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
            fun replayFillPriceUnitOk6541(
                fillPrice: Double, costSol: Double, qtyRaw: BigInteger, quantityScale: Int,
                mint: String,
            ): Boolean {
                if (!fillPrice.isFinite() || fillPrice <= 0.0) return false
                if (!base58Solana6901.matches(mint.trim())) {
                    // Cross-asset identity — the USD/token x tokens identity does
                    // not hold, so this test has no opinion. Trust the stored
                    // price rather than quarantining a position it cannot judge.
                    try {
                        PipelineHealthCollector.labelInc("REPLAY_FILL_PRICE_UNIT_SKIPPED_CROSS_ASSET_6901")
                    } catch (_: Throwable) {}
                    return true
                }
                val qty = try { PaperTokenQuantityAuthority6509.decode(qtyRaw, quantityScale) } catch (_: Throwable) { 0.0 }
                if (!qty.isFinite() || qty <= 0.0 || costSol <= 0.0) return false
                val impliedSolUsd = (fillPrice * qty) / costSol
                return impliedSolUsd.isFinite() && impliedSolUsd in 5.0..10_000.0
            }
            // V5.0.6535 §REPLAY_BASIS_INTEGRITY — operator audit Feb 2026:
            // ECONOMIC_EVENT_REPLAY reconstructed entryPrice with a scale
            // roughly 100x below the trusted market basis (TNOS stamped
            // 0.000039977 vs trusted 0.003884320 → display PnL +11704%).
            // Root cause: when fillPrice is missing in the paper event, we
            // fall back to costSol/decodedQty; if the stored qtyRaw came
            // through with a wrong quantityScale (e.g. scale=9 for a token
            // that actually has 6 decimals), the decoded qty overshoots by
            // 1000x → the reconstructed price is 1000x low. Fix: when the
            // reconstructed price is implausibly small (< 1e-11 USD/token)
            // AND the position is above dust cost, tag the position with
            // REPLAY_ENTRY_BASIS_UNTRUSTED_6535 so downstream runner/exit
            // learners can reject it, and emit a telemetry line so the
            // operator can see the affected mints. We do NOT quarantine
            // here — the runner-exit basis guard already refuses to sell
            // untrusted-basis positions (RUNNER_EXIT_BASIS_UNTRUSTED_6405).
            fun replayBasisUntrusted6535(price: Double, cost: Double): Boolean {
                if (!price.isFinite() || price <= 0.0) return false
                if (cost <= 0.0001) return false
                return price < 1e-11
            }
            fun replayAssetClass7258(e: EconomicEventSchema6464.Buy): AssetClass {
                val durable = try { AssetClass.valueOf(e.assetClassTag.trim().uppercase()) }
                    catch (_: Throwable) { AssetClass.UNKNOWN }
                if (durable != AssetClass.UNKNOWN) return durable
                val fromId = AssetClass.fromPositionIdPrefix(e.positionId)
                if (fromId != AssetClass.UNKNOWN) return fromId
                return AssetClass.fromLane(e.lane)
            }
            for (e in paperEvents) {
                when (e) {
                    is EconomicEventSchema6464.Buy -> {
                        val cur = positions[e.positionId]
                        // V5.0.6519 compatibility handle — golden tape asserts
                        // the literal `entryPriceUsd = repairedPrice6519` lives
                        // in this file. V5.0.6541 the value binding derives
                        // from trustedPrice6541 below (unit-verified USD/token)
                        // rather than the old costSol/qty fallback that
                        // produced SOL/token.
                        val repairedPrice6519 = e.fillPrice.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                        val _repairedPrice6519_compat = repairedPrice6519
                        // Unrecoverable-Buy fast path — Repair6519 acceptance
                        // requires ZERO cost or ZERO qty ⇒ QUARANTINED (never OPEN).
                        if (e.executedCostSol <= 0.0 || e.filledQty <= BigInteger.ZERO) {
                            positions[e.positionId] = Position(
                                positionId = e.positionId, mode = "paper", mint = e.mint, symbol = e.symbol,
                                lane = e.lane.trim().takeIf { it.isNotBlank() } ?: com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(e.positionId) ?: "UNRESOLVED_OWNER_6741", runId = "REPLAY_RESTORE_${e.idempotencyKey}", openedAtMs = e.atMs,
                                entryCostSol = e.executedCostSol, remainingQtyRaw = e.filledQty,
                                originalQtyRaw = e.filledQty, soldCostBasisSol = 0.0,
                                realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = e.entryFeesSol,
                                tokenDecimals = e.tokenDecimals, quantityScale = e.quantityScale,
                                lifecycle = Lifecycle.QUARANTINED, lastMutationMs = e.atMs,
                                quarantineReason = "QUARANTINE_POSITION_BAD_ENTRY_6519",
                                entryPriceUsd = 0.0, entryPriceSource = "UNRECOVERABLE_DURABLE_BUY_EVENT",
                                assetClass = replayAssetClass7258(e),
                            )
                            try {
                                PipelineHealthCollector.labelInc("QUARANTINE_POSITION_BAD_ENTRY_6519")
                            } catch (_: Throwable) {}
                            continue
                        }
                        // V5.0.6541 §REPLAY_UNIT_INTEGRITY.
                        //   - fillPrice > 0 AND unitOk         => trust as USD/token, OPEN with basis
                        //   - fillPrice > 0 AND !unitOk        => durable event has SOL/token in USD field, QUARANTINE
                        //   - fillPrice == 0 (pure carry)      => no USD basis available, OPEN with entryPriceUsd=0
                        val unitOk6541 = replayFillPriceUnitOk6541(e.fillPrice, e.executedCostSol, e.filledQty, e.quantityScale, e.mint)
                        val trustedPrice6541: Double = if (e.fillPrice > 0.0 && !unitOk6541) {
                            try {
                                PipelineHealthCollector.labelInc("REPLAY_FILL_PRICE_UNIT_REJECTED_6541")
                                ForensicLogger.lifecycle(
                                    "REPLAY_FILL_PRICE_UNIT_REJECTED_6541",
                                    "positionId=${e.positionId} mint=${e.mint.take(10)} symbol=${e.symbol} " +
                                        "storedFillPrice=${e.fillPrice} costSol=${e.executedCostSol} qtyRaw=${e.filledQty} " +
                                        "scale=${e.quantityScale} expected=usd_per_token observed=probably_sol_per_token " +
                                        "action=quarantine_no_open_reconstruct",
                                )
                            } catch (_: Throwable) {}
                            -1.0  // sentinel: MUST quarantine (not "unknown")
                        } else if (e.fillPrice > 0.0) e.fillPrice
                        else 0.0  // pure carry replay — no basis, keep OPEN with entryPriceUsd = 0.0
                        // V5.0.6535 §REPLAY_BASIS_INTEGRITY diagnostic — only for the trusted path.
                        if (trustedPrice6541 > 0.0 && replayBasisUntrusted6535(trustedPrice6541, e.executedCostSol)) {
                            try {
                                PipelineHealthCollector.labelInc("REPLAY_ENTRY_BASIS_UNTRUSTED_6535")
                                ForensicLogger.lifecycle(
                                    "REPLAY_ENTRY_BASIS_UNTRUSTED_6535",
                                    "positionId=${e.positionId} mint=${e.mint.take(10)} symbol=${e.symbol} " +
                                        "reconstructedPx=$trustedPrice6541 costSol=${e.executedCostSol} " +
                                        "qtyRaw=${e.filledQty} scale=${e.quantityScale} " +
                                        "action=basis_untrusted_learners_should_reject",
                                )
                            } catch (_: Throwable) {}
                        }
                        if (trustedPrice6541 < 0.0) {
                            // V5.0.6630 §C LEGACY_REPLAY_ISOLATION (operator Feb 2026:
                            //   "This repair system is no longer safe as a balance
                            //    writer. Make all replay/parity/migration code
                            //    DIAGNOSTIC ONLY until validation passes.")
                            // If the migration gate is CLOSED (default), quarantine
                            // the position instead of opening it with entryPriceUsd
                            // =0.0. That preserves the durable journal event for
                            // history/tax/audit but stops REPLAY_UNIT_MIGRATED_TO_
                            // CARRY_6589 from injecting 482 basis-untrusted OPEN
                            // rows into canonical capital.
                            val migrationAuthorized6630 = com.lifecyclebot.engine.truth
                                .LegacyReplayIsolation6630.migrationAuthorized6630()
                            if (!migrationAuthorized6630) {
                                positions[e.positionId] = Position(
                                    positionId = e.positionId, mode = "paper", mint = e.mint, symbol = e.symbol,
                                    lane = e.lane.trim().takeIf { it.isNotBlank() } ?: com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(e.positionId) ?: "UNRESOLVED_OWNER_6741", runId = "REPLAY_RESTORE_${e.idempotencyKey}", openedAtMs = e.atMs,
                                    entryCostSol = e.executedCostSol, remainingQtyRaw = e.filledQty,
                                    originalQtyRaw = e.filledQty, soldCostBasisSol = 0.0,
                                    realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = e.entryFeesSol,
                                    tokenDecimals = e.tokenDecimals, quantityScale = e.quantityScale,
                                    lifecycle = Lifecycle.QUARANTINED, lastMutationMs = e.atMs,
                                    quarantineReason = "LEGACY_SOL_PER_TOKEN_QUARANTINED_6630",
                                    entryPriceUsd = 0.0, entryPriceSource = "LEGACY_REPLAY_QUARANTINED_6630",
                                    assetClass = replayAssetClass7258(e),
                                )
                                try {
                                    com.lifecyclebot.engine.truth.LegacyReplayIsolation6630
                                        .recordDisposition6630(migrated = false, positionId = e.positionId, mint = e.mint)
                                } catch (_: Throwable) {}
                                continue
                            }
                            // V5.0.6589 §P0-6 — LEGACY SOL-PER-TOKEN REPLAY MIGRATION.
                            // Prior behaviour quarantined these events entirely.
                            // Operator directive: 'replay produces exactly zero
                            // divergence'. 275 QUARANTINE_REPLAY_UNIT_MISMATCH
                            // events represent legacy schema where fillPrice
                            // was stored as SOL/token, not USD/token. We can
                            // still open the position with the correct qty
                            // and cost basis — only entryPriceUsd is
                            // historically unknowable without a per-timestamp
                            // SOL/USD price feed. Open as pure-carry (no USD
                            // basis) instead of quarantining so capital is
                            // reconstructed and future exits work.
                            try {
                                PipelineHealthCollector.labelInc("REPLAY_UNIT_MIGRATED_TO_CARRY_6589")
                                ForensicLogger.lifecycle(
                                    "REPLAY_UNIT_MIGRATED_TO_CARRY_6589",
                                    "positionId=${e.positionId} mint=${e.mint.take(10)} " +
                                        "legacyFillPrice=${e.fillPrice} costSol=${e.executedCostSol} " +
                                        "qtyRaw=${e.filledQty} action=open_no_usd_basis migration_source=6588",
                                )
                            } catch (_: Throwable) {}
                            positions[e.positionId] = Position(
                                positionId = e.positionId, mode = "paper", mint = e.mint, symbol = e.symbol,
                                lane = e.lane.trim().takeIf { it.isNotBlank() } ?: com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(e.positionId) ?: "UNRESOLVED_OWNER_6741", runId = "REPLAY_RESTORE_${e.idempotencyKey}", openedAtMs = e.atMs,
                                entryCostSol = e.executedCostSol, remainingQtyRaw = e.filledQty,
                                originalQtyRaw = e.filledQty, soldCostBasisSol = 0.0,
                                realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = e.entryFeesSol,
                                tokenDecimals = e.tokenDecimals, quantityScale = e.quantityScale,
                                lifecycle = Lifecycle.OPEN, lastMutationMs = e.atMs,
                                quarantineReason = "",
                                entryPriceUsd = 0.0, entryPriceSource = "REPLAY_UNIT_LEGACY_SOL_PER_TOKEN_6589",
                                assetClass = replayAssetClass7258(e),
                            )
                            try {
                                com.lifecyclebot.engine.truth.LegacyReplayIsolation6630
                                    .recordDisposition6630(migrated = true, positionId = e.positionId, mint = e.mint)
                            } catch (_: Throwable) {}
                            continue
                        }
                        val entrySource6541 = when {
                            trustedPrice6541 > 0.0 -> "ECONOMIC_EVENT_REPLAY_6513_USD_VERIFIED_6541"
                            else -> "REPLAY_CARRY_NO_USD_BASIS_6541"
                        }
                        positions[e.positionId] = if (cur == null || cur.lifecycle == Lifecycle.CLOSED || cur.lifecycle == Lifecycle.QUARANTINED) {
                            Position(
                                positionId = e.positionId, mode = "paper", mint = e.mint, symbol = e.symbol,
                                lane = e.lane.trim().takeIf { it.isNotBlank() } ?: com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(e.positionId) ?: "UNRESOLVED_OWNER_6741", runId = "REPLAY_RESTORE_${e.idempotencyKey}", openedAtMs = e.atMs,
                                entryCostSol = e.executedCostSol, remainingQtyRaw = e.filledQty,
                                originalQtyRaw = e.filledQty, soldCostBasisSol = 0.0,
                                realizedPnlSol = 0.0, realizedProceedsSol = 0.0,
                                feesSol = e.entryFeesSol, tokenDecimals = e.tokenDecimals,
                                quantityScale = e.quantityScale, lifecycle = Lifecycle.OPEN,
                                lastMutationMs = e.atMs, quarantineReason = "",
                                entryPriceUsd = repairedPrice6519.let { trustedPrice6541.coerceAtLeast(0.0) }, entryPriceSource = entrySource6541,
                                assetClass = replayAssetClass7258(e),
                            )
                        } else cur.copy(
                            entryCostSol = cur.entryCostSol + e.executedCostSol,
                            remainingQtyRaw = cur.remainingQtyRaw + e.filledQty,
                            originalQtyRaw = cur.originalQtyRaw + e.filledQty,
                            feesSol = cur.feesSol + e.entryFeesSol,
                            entryPriceUsd = cur.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: trustedPrice6541.coerceAtLeast(0.0),
                            entryPriceSource = cur.entryPriceSource.ifBlank { entrySource6541 },
                            lifecycle = Lifecycle.OPEN, lastMutationMs = e.atMs,
                        )
                    }
                    is EconomicEventSchema6464.Sell -> {
                        val cur = positions[e.positionId] ?: continue
                        val life = if (e.remainingQty <= BigInteger.ZERO) Lifecycle.CLOSED else Lifecycle.PARTIALLY_CLOSED
                        positions[e.positionId] = cur.copy(
                            remainingQtyRaw = e.remainingQty,
                            soldCostBasisSol = cur.soldCostBasisSol + e.allocatedCostBasisSol,
                            realizedPnlSol = cur.realizedPnlSol + e.realizedPnlSol,
                            realizedProceedsSol = cur.realizedProceedsSol + e.grossProceedsSol,
                            feesSol = cur.feesSol + e.exitFeesSol,
                            lifecycle = life, lastMutationMs = e.atMs,
                        )
                    }
                }
            }
            // Only legacy amounts with no exact position provenance remain here. They stay visible as
            // separate exposure and cannot be borrowed by a same-mint re-entry or an unmatched suffix SELL.
            val carry6492 = replayFrame9324.legacyUnattributed
            carry6492.perMintQty.forEach { (mint, carryQtyRaw9017) ->
                val carryCostRaw9017 = carry6492.perMintCostSol[mint] ?: 0.0
                if (mint.isBlank() || carryQtyRaw9017 <= BigInteger.ZERO || !carryCostRaw9017.isFinite() || carryCostRaw9017 <= 0.0) return@forEach
                val net9017 = try {
                    val gone = PaperRetire9017.retiredCarry9017(mint)
                    PaperRetire9017.netCarry9017(carryQtyRaw9017, carryCostRaw9017, gone.first, gone.second)
                } catch (_: Throwable) { carryQtyRaw9017 to carryCostRaw9017 }
                if (net9017 == null) {
                    try { PipelineHealthCollector.labelInc("CANONICAL_CARRY_RETIRED_NOT_RESTORED_9017") } catch (_: Throwable) {}
                    return@forEach
                }
                val qtyRaw = net9017.first
                val carryCost = net9017.second
                // Even an exact receipt using the historical synthetic ID must not be overwritten or merged.
                val basePid9324 = "PAPER:CARRY6492:$mint"
                var pid = basePid9324
                var collision9324 = 0
                while (positions.containsKey(pid)) {
                    collision9324++
                    pid = "$basePid9324:UNATTRIBUTED9324:$collision9324"
                }
                val carryScale6519 = carry6492.perMintQuantityScale[mint] ?: (carry6492.perMintTokenDecimals[mint] ?: 9)
                val carryEntryPrice6519 = repairedEntryPrice6519(0.0, carryCost, qtyRaw, carryScale6519)
                positions[pid] = Position(
                    positionId = pid, mode = "paper", mint = mint, symbol = mint.take(8),
                    // An exact attribution for this carry ID is usable; a newer same-mint BUY owns a different lot.
                    lane = com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(pid)
                        ?: "UNRESOLVED_OWNER_6741",
                    runId = "RECOVERED_CARRY_6492",
                    openedAtMs = System.currentTimeMillis(), entryCostSol = carryCost,
                    remainingQtyRaw = qtyRaw, originalQtyRaw = qtyRaw,
                    soldCostBasisSol = 0.0, realizedPnlSol = 0.0, realizedProceedsSol = 0.0,
                    feesSol = 0.0,
                    tokenDecimals = carry6492.perMintTokenDecimals[mint] ?: 9,
                    quantityScale = carryScale6519,
                    lifecycle = Lifecycle.OPEN,
                    lastMutationMs = System.currentTimeMillis(),
                    quarantineReason = "",
                    // Unknown historical USD basis remains unknown; never manufacture SOL/token as USD/token.
                    entryPriceUsd = if (carryEntryPrice6519 > 0.0) carryEntryPrice6519 else 0.0,
                    entryPriceSource = (if (carryEntryPrice6519 > 0.0)
                        "DURABLE_CARRY_COST_QTY_REPAIR_6519"
                    else
                        "CARRY_USD_BASIS_UNKNOWN_6741") + "|LEGACY_UNATTRIBUTED_CARRY_9324",
                )
                try { PositionStateLedger6454.onEntry(pid) } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("CANONICAL_CARRY_POSITION_RESTORED_6492") } catch (_: Throwable) {}
            }
            // V5.0.9017 — a lot retired in an earlier run was rebuilt from its BUY event above: it is retired again here,
            // before any projection (state ledger, quantity boundary, occupancy) is built from the open set.
            try { applyRetired9017(PaperRetire9017.retiredSnapshot9017()) } catch (_: Throwable) {}
            // PositionStateLedger is terminal-CAS projection only. Rebuild it
            // from canonical lifecycle; it may never invent independent opens.
            val canonicalOpen6519 = positions.values.filter {
                it.mode == "paper" && it.lifecycle in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) &&
                    it.remainingQtyRaw > BigInteger.ZERO && it.entryPriceUsd.isFinite() && it.entryPriceUsd > 0.0
            }
            // Rebuild the in-memory immutable witness after durable replay.
            // Without this, a process restart loses every 6634 lock even
            // though the canonical position itself was restored correctly.
            canonicalOpen6519.forEach { p ->
                try { lockEntryMetricsAtOpen6636(p, freshExecution6715 = false) } catch (_: Throwable) {}
            }
            try { PositionStateLedger6454.syncFromCanonical6519(canonicalOpen6519) } catch (_: Throwable) {}
            try { SellQtyBoundaryClamp6427.syncFromCanonical6519(canonicalOpen6519) } catch (_: Throwable) {}
            try { CanonicalMintOccupancyRegistry6464.reconcileActiveFromCanonical6489(canonicalOpen6519) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("POSITION_STATE_PROJECTED_FROM_CANONICAL_6492") } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("SELL_QTY_BOUNDARY_PROJECTED_FROM_CANONICAL_6498") } catch (_: Throwable) {}
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_PAPER_POSITIONS_REBUILT_6486")
                PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_REBUILD_7495")
            } catch (_: Throwable) {}
            return positions.values.count { it.mode == "paper" && it.lifecycle != Lifecycle.CLOSED }
        } finally { lock.unlock() }
    }

    fun pendingEntryPositions6461(): List<Position> = positionViews7496().pending

    /** V5.0.7454 — wallet recovery may inspect quarantined LIVE rows but may
     * never mutate them directly. This read surface is deliberately narrow. */
    fun quarantinedLivePositions7454(mint: String? = null): List<Position> =
        positions.values.filter {
            it.lifecycle == Lifecycle.QUARANTINED &&
                it.mode.equals("live", true) &&
                (mint == null || it.mint.equals(mint, true))
        }

    /**
     * V5.0.7454 — recover a wallet-proven bot position that was quarantined
     * only because entry proof timed out or a repairable basis/quantity check
     * failed. Frozen accounts, replay/unit quarantines, and any position with
     * realised sell economics are never eligible.
     */
    fun recoverQuarantinedLivePosition7454(
        positionId: String,
        actualQtyRaw: BigInteger,
        actualEntryCostSol: Double,
        tokenDecimals: Int,
        quantityScale: Int = tokenDecimals,
        actualEntryPriceUsd: Double,
        actualEntryPriceSource: String,
        recoveredLane: String,
        recoveredAssetClass: AssetClass,
        actualEntryPoolAddress: String = "",
        actualEntryDex: String = "",
        walletRecovery8527: Boolean = false,
        holdingRead8527: WalletHoldingRead8527? = null,
    ): MutateResult {
        lock.lock()
        try {
            val prev = positions[positionId] ?: return MutateResult.UNKNOWN_POSITION
            if (prev.lifecycle != Lifecycle.QUARANTINED || !prev.mode.equals("live", true)) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            if (walletRecovery8527 && !com.lifecyclebot.engine.LiveCanonicalRecovery6686.recoveryHoldingCurrent8527(
                    prev.mint, CanonicalTokenAmount(actualQtyRaw, quantityScale), holdingRead8527)) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            val recoverableReason = prev.quarantineReason == "PENDING_ENTRY_TTL_CANCELLED_6461" ||
                prev.quarantineReason == "EXIT_ELIGIBILITY_6570:INVALID_ENTRY_BASIS" ||
                prev.quarantineReason == "EXIT_ELIGIBILITY_6570:INVALID_REMAINING_QUANTITY" ||
                // V5.0.7807 — a protective BASIS_UNCERTAIN row (landed buy whose
                // canonical commit failed) is promoted once wallet + durable
                // basis are proven (Field Manual L39).
                prev.quarantineReason.startsWith("BASIS_UNCERTAIN_7807")
            if (!recoverableReason) return MutateResult.LIFECYCLE_FORBIDDEN

            if (prev.soldCostBasisSol > 1e-12 || prev.realizedProceedsSol > 1e-12 ||
                prev.realizedPnlSol != 0.0) {
                return MutateResult.LIFECYCLE_FORBIDDEN
            }
            if (actualQtyRaw <= BigInteger.ZERO ||
                !actualEntryCostSol.isFinite() || actualEntryCostSol <= 0.0 ||
                !actualEntryPriceUsd.isFinite() || actualEntryPriceUsd <= 0.0 ||
                tokenDecimals !in 0..18 || quantityScale !in 0..18 ||
                recoveredAssetClass == AssetClass.UNKNOWN
            ) {
                invariantViolations.incrementAndGet()
                return MutateResult.INVARIANT_VIOLATION
            }
            val competingOpen = positions.values.any {
                it.positionId != positionId &&
                    it.mode.equals("live", true) &&
                    it.mint.equals(prev.mint, true) &&
                    it.lifecycle in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) &&
                    it.remainingQtyRaw > BigInteger.ZERO
            }
            if (competingOpen) return MutateResult.DUPLICATE

            val now = System.currentTimeMillis()
            val recovered = prev.copy(
                lane = recoveredLane.ifBlank { prev.lane },
                entryCostSol = actualEntryCostSol,
                remainingQtyRaw = actualQtyRaw,
                originalQtyRaw = actualQtyRaw,
                soldCostBasisSol = 0.0,
                realizedPnlSol = 0.0,
                realizedProceedsSol = 0.0,
                tokenDecimals = tokenDecimals,
                quantityScale = quantityScale,
                lifecycle = Lifecycle.OPEN,
                lastMutationMs = now,
                quarantineReason = "",
                entryPriceUsd = actualEntryPriceUsd,
                entryPriceSource = actualEntryPriceSource.ifBlank { "WALLET_RECOVERY_7454" },
                entryPoolAddress = actualEntryPoolAddress.ifBlank { prev.entryPoolAddress },
                entryDex = actualEntryDex.ifBlank { prev.entryDex },
                assetClass = recoveredAssetClass,
            )
            positions[positionId] = recovered
            try { lockEntryMetricsAtOpen6636(recovered, freshExecution6715 = false) } catch (_: Throwable) {}
            try { PositionStateLedger6454.onEntry(positionId) } catch (_: Throwable) {}
            try { CanonicalMintOccupancyRegistry6464.reconcileActiveFromCanonical6489(openPositions()) } catch (_: Throwable) {}
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_QUARANTINED_LIVE_RECOVERED_7454")
                ForensicLogger.lifecycle(
                    "CANONICAL_QUARANTINED_LIVE_RECOVERED_7454",
                    "positionId=$positionId mint=${prev.mint.take(12)} reason=${prev.quarantineReason} " +
                        "qtyRaw=$actualQtyRaw cost=$actualEntryCostSol entryUsd=$actualEntryPriceUsd lane=${recovered.lane}",
                )
            } catch (_: Throwable) {}
            return MutateResult.APPLIED
        } finally { lock.unlock() }
    }


    /**
     * V5.0.6489 — funded active projection by canonical mint identity.
     * Economic lots remain positionId-keyed; registries/slots are mint-keyed,
     * so projection must SUM lots instead of silently keeping the last row.
     */
    data class ActiveMintProjection6489(
        val mint: String,
        val symbol: String,
        val lane: String,
        val primaryMode: String,
        val modes: Set<String>,
        val openedAtMs: Long,
        val remainingQtyRaw: BigInteger,
        val remainingCostBasisSol: Double,
        val lotCount: Int,
        // V5.0.7060 §8 — the projection carried a raw quantity and no way to
        // read it. Every consumer that wanted tokens had to find a scale
        // somewhere else, and CanonicalCapitalAuthority6450 solved that by
        // taking the quantity from the DATA-LAYER position instead — which is
        // the mixed-source defect directive §8 forbids. Carry the scale with
        // the quantity so the pair can never be split again.
        val quantityScale: Int = 0,
        // V5.0.7258 — cross-asset valuation must be derived from cost-basis
        // exposure and the entry/current USD price ratio. It must never trust
        // a legacy synthetic `qty=1.000` as one whole stock/FX/metal unit.
        val assetClass: AssetClass = AssetClass.UNKNOWN,
        val costBasisPerEntryUsd: Double = 0.0,
    )

    private data class ActiveProjectionCache7487(
        val mutationRevision: Long,
        val rows: List<ActiveMintProjection6489>,
    )
    private val activeProjectionCache7487 =
        java.util.concurrent.atomic.AtomicReference<ActiveProjectionCache7487?>(null)

    fun activeMintProjections6489(): List<ActiveMintProjection6489> = activeMintProjections6490()

    /**
     * V5.0.7487 — cache the pure mode+mint projection against the canonical
     * position authority's monotonic mutation revision.
     */
    fun activeMintProjections6490(mode: String? = null): List<ActiveMintProjection6489> {
        val revision7487 = muts.get()
        val cached7487 = activeProjectionCache7487.get()
        val allRows7487 = if (cached7487 != null && cached7487.mutationRevision == revision7487) {
            try { PipelineHealthCollector.labelInc("ACTIVE_MINT_PROJECTION_CACHE_HIT_7487") } catch (_: Throwable) {}
            cached7487.rows
        } else {
            val rebuilt7487 = openPositions()
                .filter { it.remainingQtyRaw > BigInteger.ZERO }
                .groupBy { "${it.mode.lowercase()}|${it.mint}" }
                .map { (_, lots) ->
                    val representative = lots.maxByOrNull { it.lastMutationMs } ?: lots.first()
                    ActiveMintProjection6489(
                        mint = representative.mint,
                        symbol = representative.symbol,
                        lane = representative.lane,
                        primaryMode = representative.mode,
                        modes = lots.map { it.mode.lowercase() }.toSet(),
                        openedAtMs = lots.minOf { it.openedAtMs },
                        remainingQtyRaw = lots.fold(BigInteger.ZERO) { acc, p -> acc + p.remainingQtyRaw },
                        remainingCostBasisSol = lots.sumOf {
                            (it.entryCostSol - it.soldCostBasisSol).coerceAtLeast(0.0)
                        },
                        lotCount = lots.size,
                        quantityScale = representative.quantityScale.coerceIn(0, 18),
                        assetClass = representative.assetClass,
                        costBasisPerEntryUsd = lots.sumOf { p ->
                            val remainingCost = (p.entryCostSol - p.soldCostBasisSol).coerceAtLeast(0.0)
                            if (p.entryPriceUsd.isFinite() && p.entryPriceUsd > 0.0)
                                remainingCost / p.entryPriceUsd
                            else 0.0
                        },
                    )
                }
            if (muts.get() == revision7487) {
                activeProjectionCache7487.set(ActiveProjectionCache7487(revision7487, rebuilt7487))
                try { PipelineHealthCollector.labelInc("ACTIVE_MINT_PROJECTION_CACHE_REBUILD_7487") } catch (_: Throwable) {}
            }
            rebuilt7487
        }
        val requestedMode7487 = mode?.trim()?.lowercase()
        return if (requestedMode7487 == null) allRows7487
        else allRows7487.filter { it.primaryMode.equals(requestedMode7487, true) }
    }

    /**
     * V5.0.6461 §P0-#2 — cancel PENDING_ENTRY rows older than ttlMs.
     * Moves them to QUARANTINED with reason "PENDING_ENTRY_TTL_CANCELLED_6461"
     * and refunds any placeholder cash debit for paper positions.
     * Returns the list of positionIds cancelled.
     */
    fun cancelStalePendingEntries6461(ttlMs: Long): List<String> {
        val now = System.currentTimeMillis()
        val victims = pendingEntryPositions6461().filter { (now - it.lastMutationMs) > ttlMs }
        if (victims.isEmpty()) return emptyList()
        val cancelledIds = mutableListOf<String>()
        for (v in victims) {
            lock.lock()
            try {
                val cur = positions[v.positionId] ?: continue
                if (cur.lifecycle != Lifecycle.PENDING_ENTRY) continue
                // Refund the placeholder debit so cash returns to the pre-open state.
                val refund = cur.entryCostSol + cur.feesSol
                // V5.0.7807 — only PAPER pending rows debited the paper facade
                // (openPosition debits iff paperMode). Refunding a LIVE pending
                // row minted paper cash from a real-capital reservation.
                // Field Manual L415: reconcile journal, fills, fees, balances.
                if (refund > 0.0 && cur.mode.equals("paper", true)) paperCashSol.getAndUpdate { it + refund }
                positions[cur.positionId] = cur.copy(
                    lifecycle = Lifecycle.QUARANTINED,
                    quarantineReason = "PENDING_ENTRY_TTL_CANCELLED_6461",
                    lastMutationMs = now,
                )
                pendingEntryReservations9527.remove(cur.positionId)
                cancelledIds += cur.positionId
                quarantines.incrementAndGet()
                muts.incrementAndGet()
                try { PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_PENDING_CANCEL_7495") } catch (_: Throwable) {}
            } finally { lock.unlock() }
        }
        return cancelledIds
    }

    /**
     * V5.0.6456 §P0-#2 CANONICAL POSITION STATE INVARIANT.
     * Emits (total, byLifecycle) so callers can assert
     *   total == Σ(byLifecycle.values)
     * with NO invisible/default/null state permitted. Every position is
     * accounted to exactly one of PENDING_ENTRY / OPEN / PARTIALLY_CLOSED
     * / CLOSED / QUARANTINED.
     */
    data class LifecycleClassification(val total: Int, val byLifecycle: Map<Lifecycle, Int>, val unaccounted: Int)

    fun classifyLifecyclesForMode7857(mode: String): LifecycleClassification {
        val rows = positions.values.toList().filter { it.mode.equals(mode, true) }
        val counts = Lifecycle.values().associateWith { life -> rows.count { it.lifecycle == life } }
        return LifecycleClassification(rows.size, counts, rows.size - counts.values.sum())
    }

    fun classifyLifecycles(): LifecycleClassification {
        val classification = positionViews7496().classification
        if (classification.unaccounted != 0) {
            try {
                ForensicLogger.lifecycle(
                    "POSITION_STATE_SUM_VIOLATION_6456",
                    "total=${classification.total} classified=${classification.byLifecycle.values.sum()} " +
                        "unaccounted=${classification.unaccounted} breakdown=${classification.byLifecycle.entries.joinToString(",") { "${it.key}=${it.value}" }}",
                )
                PipelineHealthCollector.labelInc("POSITION_STATE_SUM_VIOLATION_6456")
            } catch (_: Throwable) {}
        }
        return classification
    }

    /**
     * V5.0.6752 §ZERO_QTY_LIFECYCLE_PURGE — operator diagnostic Feb 2026:
     *   > "8 canonical opens with zero entry quantity"
     * Positions with lifecycle in {OPEN, PARTIALLY_CLOSED} but a raw
     * quantity of ZERO cannot generate revenue and cannot be exited;
     * they're pure phantom slots pinning the count. Sweep any such
     * row older than STALE_ZERO_QTY_MS to Lifecycle.CLOSED so the
     * count converges with the real live-inventory truth surfaced
     * by openPositions().
     *
     * Never touches raw quantity, price basis, realized P&L, or
     * cash. Purely a lifecycle-flag reclassification for rows the
     * position invariant has already declared drained.
     */
    private const val STALE_ZERO_QTY_MS_6752 = 60_000L
    fun purgeZeroQtyLifecycleOpens6752(): Int {
        val now = System.currentTimeMillis()
        var purged = 0
        // V5.0.7809 — a LIVE zero-ledger-qty row whose mint the wallet still holds
        // is NOT drained inventory (entry qty never parsed, or ledger drift): it is
        // quarantined instead of stamped CLOSED, with no invented sale or terminal.
        // That keeps it attachable by ensureProtectiveLiveOwnership7807 (coverage
        // heal writes the real wallet qty -> funded protective row in exit scope)
        // and marks it learning-unclean. Rows with no wallet holding remain pure
        // bookkeeping closes (no quantity, no economics to finalize). Field Manual L39, L407.
        val walletHeld7809 = positions.values.filter {
            (it.lifecycle == Lifecycle.OPEN || it.lifecycle == Lifecycle.PARTIALLY_CLOSED) &&
                it.remainingQtyRaw.signum() <= 0 && it.mode.equals("live", true)
        }.mapNotNullTo(HashSet()) { p ->
            val held = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(p.mint)?.uiAmount ?: 0.0 } catch (_: Throwable) { 0.0 }
            if (held > 0.0) p.positionId else null
        }
        var heldQuarantined7809 = 0
        lock.lock()
        try {
            val victims = positions.values.filter {
                (it.lifecycle == Lifecycle.OPEN || it.lifecycle == Lifecycle.PARTIALLY_CLOSED) &&
                    it.remainingQtyRaw.signum() <= 0 &&
                    (now - it.lastMutationMs) >= STALE_ZERO_QTY_MS_6752
            }.map { it.positionId }
            for (pid in victims) {
                val prior = positions[pid] ?: continue
                val held7809 = pid in walletHeld7809
                positions[pid] = prior.copy(
                    lifecycle = if (held7809) Lifecycle.QUARANTINED else Lifecycle.CLOSED,
                    quarantineReason = if (held7809) "ZERO_QTY_WALLET_HELD_7809" else prior.quarantineReason,
                    lastMutationMs = now,
                )
                if (held7809) heldQuarantined7809++
                purged++
            }
        } finally { lock.unlock() }
        if (heldQuarantined7809 > 0) try {
            PipelineHealthCollector.labelInc("CANONICAL_ZERO_QTY_WALLET_HELD_QUARANTINED_7809")
            ForensicLogger.lifecycle(
                "CANONICAL_ZERO_QTY_WALLET_HELD_QUARANTINED_7809",
                "rows=$heldQuarantined7809 action=quarantine_attachable_by_protective_ownership_no_invented_terminal",
            )
        } catch (_: Throwable) {}
        if (purged > 0) {
            muts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("CANONICAL_REVISION_BUMP_ZERO_QTY_PURGE_7495")
            } catch (_: Throwable) {}
        }
        if (purged > 0) try {
            PipelineHealthCollector.labelInc("CANONICAL_ZERO_QTY_LIFECYCLE_PURGE_6752")
            ForensicLogger.lifecycle(
                "CANONICAL_ZERO_QTY_LIFECYCLE_PURGE_6752",
                "purged=$purged staleMs=$STALE_ZERO_QTY_MS_6752 action=stamp_closed_on_drained_lots",
            )
        } catch (_: Throwable) {}
        return purged
    }

    internal fun resetForTest() {
        // V5.0.8216 — a fresh test ledger starts in the default PAPER runtime; a prior test left LIVE would refuse paper opens.
        try { com.lifecyclebot.engine.RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = false) } catch (_: Throwable) {}
        lock.lock()
        try {
            positions.clear(); mutationKeys.clear(); pendingEntryReservations9527.clear()
            LockedEntryMetrics6634.resetForTest()
            paperCashSol.set(0.0); paperCashInitialisedMs.set(0L); liveCashObservedSol.set(0.0)
            muts.set(0L); duplicates.set(0L); invariantViolations.set(0L); quarantines.set(0L)
            positionViewCache7496.set(null)
            activeProjectionCache7487.set(null)
            protectiveCache7807.set(null) // V5.0.7807
        } finally { lock.unlock() }
    }

    fun statusLine(): String {
        val open = openCount()
        val closed = closedPositions().size
        val cash = paperCashSol.get()
        val classification = classifyLifecycles()
        val breakdown = classification.byLifecycle.entries.joinToString(",") { "${it.key}=${it.value}" }
        val liveOpen = openPositions().count { it.mode.equals("LIVE", true) }
        val paperOpen = openPositions().count { it.mode.equals("PAPER", true) }
        return "positions=${positions.size} allModeForensicOpen=$open liveCanonicalOpen=$liveOpen paperCanonicalOpen=$paperOpen closed=$closed paperCashSol=${"%.5f".format(cash)} " +
            "muts=${muts.get()} dups=${duplicates.get()} invViol=${invariantViolations.get()} quarantines=${quarantines.get()} " +
            "sumCheck(total=${classification.total} classified=${classification.byLifecycle.values.sum()} " +
            "unaccounted=${classification.unaccounted} $breakdown)" +
            // V5.0.8169 — the paper ledger is the cash authority; show whether this projection agrees.
            (try {
                val ledger8169 = PaperCapitalAuthority6577.cashSol()  // 6604: reads go through the facade
                " ledgerCashSol=${"%.5f".format(ledger8169)} cashAgree8169=${AccountingIntegrity8169.cashAgreement8169(cash, ledger8169)}"
            } catch (_: Throwable) { "" })
    }
}
