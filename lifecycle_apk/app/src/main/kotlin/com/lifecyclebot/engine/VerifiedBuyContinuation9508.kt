package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import java.math.BigInteger

/** A confirmed fill survives its exit; mint-keyed open-position projections do not. */
object VerifiedBuyContinuation9508 {
    /** Only called after a definitive failure for this signed attempt. */
    internal fun clearFailedDraft(token: TokenState, captured: VerifiedEntryHandoff9508.Captured?): Boolean =
        synchronized(token) {
            val draft = token.position
            if (captured == null || !captured.isOriginal(draft) || !captured.ownsReserved(draft) ||
                !ownsProofCompletion(token, captured) || captured.reservedPositionId.isBlank()) return@synchronized false
            val row = Canonical.getPosition(captured.reservedPositionId)
            if (row == null || row.mint != captured.mint || !row.mode.equals("live", true) ||
                row.lifecycle != Canonical.Lifecycle.PENDING_ENTRY || row.remainingQtyRaw.signum() != 0 ||
                token.position !== draft || !draft.pendingVerify) return@synchronized false
            token.position = Position()
            true
        }

    /** Wallet projection may clear pendingVerify before this exact signed callback completes. */
    fun ownsProofCompletion(token: TokenState, captured: VerifiedEntryHandoff9508.Captured?): Boolean =
        synchronized(token) {
            if (captured == null || captured.paper || captured.mint != token.mint) return@synchronized false
            val current = token.position
            if (current.isPaperPosition) return@synchronized false
            val owner = BotService.status.tokens[token.mint]
            if (owner != null && owner !== token) return@synchronized false
            captured.isOriginal(current) ||
                (captured.reservedPositionId.isNotBlank() && current.positionId == captured.reservedPositionId)
        }

    /** RAM-only ownership check, repeated immediately before each current-position projection. */
    fun currentPosition(
        token: TokenState,
        receipt: VerifiedEntryHandoff9508.Receipt,
        unspentEntryRaw: BigInteger? = null,
    ): Position? = synchronized(token) {
        if (receipt.positionId.isBlank() || receipt.attemptId.isBlank() || receipt.candidateVersion <= 0L ||
            receipt.paper || token.mint != receipt.mint) return@synchronized null
        val position = token.position
        if (position.positionId != receipt.positionId || position.isPaperPosition || position.pendingVerify ||
            !position.qtyToken.isFinite() || position.qtyToken <= 0.0) return@synchronized null
        val owner = BotService.status.tokens[receipt.mint]
        if (owner != null && owner !== token) return@synchronized null
        val row = Canonical.getPosition(receipt.positionId) ?: return@synchronized null
        if (row.mint != receipt.mint || !row.mode.equals("LIVE", true) || row.remainingQtyRaw.signum() <= 0 ||
            (row.lifecycle != Canonical.Lifecycle.OPEN && row.lifecycle != Canonical.Lifecycle.PARTIALLY_CLOSED))
            return@synchronized null
        // A buy's original token delta is not a current-wallet balance after a partial exit.
        if (unspentEntryRaw != null && (row.lifecycle != Canonical.Lifecycle.OPEN ||
                row.originalQtyRaw != unspentEntryRaw || row.remainingQtyRaw != unspentEntryRaw))
            return@synchronized null
        val latestRow = Canonical.getPosition(receipt.positionId)
        val latestOwner = BotService.status.tokens[receipt.mint]
        if (token.position !== position || latestRow !== row ||
            (latestOwner != null && latestOwner !== token))
            return@synchronized null
        position
    }

    /** Only the journal adapter receives this value; it is never published as held runtime state. */
    fun accountingToken(token: TokenState, entry: Position, qtyUi: Double, actualCostSol: Double): TokenState =
        token.copy(position = entry.copy(qtyToken = qtyUi, costSol = actualCostSol, pendingVerify = false)).also {
            // These observations live outside the data-class constructor, so copy() does not carry them.
            it.decisionCharts9097 = token.decisionCharts9097
            it.mintSupply8418 = token.mintSupply8418
            it.facts8551.putAll(token.facts8551)
            com.lifecyclebot.engine.truth.TokenFacts.carryObservedClocks9509(it, token)
        }
}
