package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical

/** Callback-local entry metadata. It owns no fill, wallet, price, quantity or exit decision. */
object VerifiedEntryHandoff9508 {
    /** Filled only by the successful mirror invocation's local committed ID. */
    class Receipt(val mint: String, val paper: Boolean, val attemptId: String, val candidateVersion: Long,
                  val expectedRequestedPositionId: String? = null) {
        @Volatile var positionId: String = ""
            private set

        fun recordCommitted(positionId: String, mint: String, paper: Boolean, candidateVersion: Long) {
            if (this.positionId.isNotBlank() || positionId.isBlank() || this.mint != mint || this.paper != paper ||
                this.candidateVersion != candidateVersion || candidateVersion <= 0L || attemptId.isBlank()) return
            this.positionId = positionId
        }
    }

    class Captured internal constructor(
        val mint: String, val reservedPositionId: String, val paper: Boolean,
        val attemptId: String, val candidateVersion: Long, private val frozen: Position,
        private val provisionalOwner: Position,
    ) {
        internal fun snapshot(): Position = frozen.copy()
        internal fun isOriginal(position: Position): Boolean = position === provisionalOwner
        internal fun ownsReserved(current: Position): Boolean = current.pendingVerify &&
            current.positionId == reservedPositionId &&
            (reservedPositionId.isNotBlank() || current === provisionalOwner)
    }

    fun capture(token: TokenState, reservedPositionId: String, attemptId: String,
                candidateVersion: Long): Captured? = synchronized(token) {
        capturePosition(token.mint, token.position, reservedPositionId, attemptId, candidateVersion)
    }

    private fun capturePosition(mint: String, position: Position, reserved: String,
                                attempt: String, version: Long, alreadyCanonical: Boolean = false): Captured? =
        if (mint.isBlank() || attempt.isBlank() || version <= 0L || position.positionId != reserved ||
            position.isPaperPosition || (!position.pendingVerify && !alreadyCanonical)) null
        else Captured(mint, reserved, false, attempt, version, position.copy(), position)

    /** Construct the draft outside this monitor; publish and freeze that exact value together. */
    fun installProvisional(token: TokenState, expected: Position, provisional: Position,
                           reserved: String, attempt: String, version: Long): Captured? = synchronized(token) {
        val current = token.position
        val canonical = reserved.takeIf { it.isNotBlank() }?.let { Canonical.getPosition(it) }
        val alreadyCanonical = current.positionId == reserved && !current.isPaperPosition &&
            canonical != null && canonical.mint == token.mint && canonical.mode.equals("live", true) &&
            // V5.0.9703 — a protective row on this same reservation is this buy, already guarded: the proof still completes it.
            (canonical.lifecycle == Canonical.Lifecycle.OPEN || canonical.lifecycle == Canonical.Lifecycle.PARTIALLY_CLOSED ||
                Canonical.isFundedProtectiveQuarantine7807(canonical)) &&
            canonical.remainingQtyRaw.signum() > 0
        val captured = capturePosition(token.mint, provisional, reserved, attempt, version, alreadyCanonical)
        val foreignFunded = current.qtyToken.isFinite() && current.qtyToken > 0.0 &&
            (current.positionId != reserved || current.isPaperPosition)
        // Already protected state may have advanced mutable peaks while a caller
        // constructed its draft. Capture the policy; never reinstall that older copy.
        if (current === expected && !alreadyCanonical && !foreignFunded) token.position = provisional
        captured
    }

    /** Restart evidence reads the callback's own frozen draft, never the ambient host position. */
    internal fun forPendingEvidence(captured: Captured?, mint: String, reservedId: String, attemptId: String,
                                   candidateVersion: Long): Position? {
        if (captured == null || reservedId.isBlank() || attemptId.isBlank() || candidateVersion <= 0L ||
            captured.paper || captured.mint != mint || captured.reservedPositionId != reservedId ||
            captured.attemptId != attemptId || captured.candidateVersion != candidateVersion) return null
        return captured.snapshot()
    }

    private fun matches(captured: Captured, receipt: Receipt): Boolean =
        receipt.positionId.isNotBlank() && captured.mint == receipt.mint && captured.paper == receipt.paper &&
            captured.attemptId == receipt.attemptId && captured.candidateVersion == receipt.candidateVersion

    /** An uncommitted old proof cannot be attached to another current reservation/holding. */
    fun mayProtectUncommitted(token: TokenState, captured: Captured?, receipt: Receipt): Boolean {
        if (captured == null || receipt.positionId.isNotBlank() || token.mint != captured.mint ||
            captured.attemptId != receipt.attemptId || captured.candidateVersion != receipt.candidateVersion ||
            receipt.expectedRequestedPositionId != captured.reservedPositionId || token.position.isPaperPosition) return false
        val current = token.position
        if (!captured.isOriginal(current) &&
            (captured.reservedPositionId.isBlank() || current.positionId != captured.reservedPositionId)) return false
        if (Canonical.getPosition(captured.reservedPositionId)?.lifecycle == Canonical.Lifecycle.CLOSED) return false
        return Canonical.pendingEntryPositions6461().none {
            it.mint == captured.mint && it.mode.equals("live", true) && it.positionId != captured.reservedPositionId
        } && Canonical.protectiveExitScope7809("live").none {
            it.mint == captured.mint && it.positionId != captured.reservedPositionId
        }
    }

    /** A seal can record its exact committed entry even if that lot subsequently closed. */
    fun forSeal(captured: Captured?, receipt: Receipt): Position {
        val row = Canonical.getPosition(receipt.positionId)?.takeIf {
            it.mint == receipt.mint && it.mode.equals(if (receipt.paper) "paper" else "live", true)
        }
        // The private capture predates wallet verification. Only its entry policy
        // is restored; the guide price can never become a confirmed fill price.
        val basis = if (row == null) Position(positionId = receipt.positionId, isPaperPosition = receipt.paper)
        else Position(positionId = row.positionId, isPaperPosition = receipt.paper, tradingMode = row.lane,
            entryPrice = row.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
            entryTime = row.openedAtMs, costSol = row.entryCostSol,
            entryPriceSource = row.entryPriceSource, entryPoolAddress = row.entryPoolAddress, entryDex = row.entryDex,
            qtyToken = if (row.quantityScale in 0..18) row.remainingQtyRaw.toBigDecimal()
                .movePointLeft(row.quantityScale).toDouble().takeIf { it.isFinite() && it >= 0.0 } ?: 0.0 else 0.0)
        return if (captured != null && matches(captured, receipt)) entryFields(basis, captured.snapshot()) else basis
    }

    private fun entryFields(base: Position, entry: Position): Position = base.copy(
        entryPhase = entry.entryPhase, entryScore = entry.entryScore, entryLiquidityUsd = entry.entryLiquidityUsd,
        entryMcap = com.lifecyclebot.engine.truth.EntryMcapReconcile8237.reconciled8237(
            entry.entryMcap, entry.entryPrice, base.entryPrice),
        entrySupplyAssumed = 0.0, // the finalized cost/quantity fill replaced the provisional synthetic supply
        tradingModeEmoji = entry.tradingModeEmoji, entryPolicySnapshot = entry.entryPolicySnapshot,
        treasuryTakeProfit = entry.treasuryTakeProfit, treasuryStopLoss = entry.treasuryStopLoss,
        treasuryEntryPrice = entry.treasuryEntryPrice, isTreasuryPosition = entry.isTreasuryPosition,
        blueChipTakeProfit = entry.blueChipTakeProfit, blueChipStopLoss = entry.blueChipStopLoss,
        isBlueChipPosition = entry.isBlueChipPosition, shitCoinTakeProfit = entry.shitCoinTakeProfit,
        shitCoinStopLoss = entry.shitCoinStopLoss, isShitCoinPosition = entry.isShitCoinPosition,
        entryTakeProfitPct = entry.entryTakeProfitPct, entryRequiredEdgePct = entry.entryRequiredEdgePct,
        entryExpectedEdgePct = entry.entryExpectedEdgePct,
    )

    /** The snapshot projector uses this same short monitor. No seal, disk or provider work runs under it. */
    fun publish(token: TokenState, captured: Captured?, receipt: Receipt): Position? = synchronized(token) {
        if (token.mint != receipt.mint || receipt.positionId.isBlank()) return@synchronized null
        if (captured != null && !matches(captured, receipt)) return@synchronized null
        val current = token.position
        if (current.isPaperPosition != receipt.paper) return@synchronized null
        val exactCapture = captured?.takeIf { matches(it, receipt) }
        val currentIsCommitted = current.positionId == receipt.positionId
        val currentIsReserved = exactCapture?.ownsReserved(current) == true
        if (!currentIsCommitted && !currentIsReserved) return@synchronized null
        val row = Canonical.getPosition(receipt.positionId) ?: return@synchronized null
        if (row.mint != receipt.mint || !row.mode.equals(if (receipt.paper) "paper" else "live", true) ||
            (row.lifecycle != Canonical.Lifecycle.OPEN && row.lifecycle != Canonical.Lifecycle.PARTIALLY_CLOSED) ||
            row.remainingQtyRaw.signum() <= 0) return@synchronized null
        val projected = CanonicalExitProjection9508.project(token.mint, current, row) ?: return@synchronized null
        val rebound = if (exactCapture != null) entryFields(projected, exactCapture.snapshot()) else projected
        // Exact authority may close/replace while a caller is preparing metadata.
        if (token.position !== current || Canonical.getPosition(receipt.positionId) !== row) return@synchronized null
        token.position = rebound
        rebound
    }
}
