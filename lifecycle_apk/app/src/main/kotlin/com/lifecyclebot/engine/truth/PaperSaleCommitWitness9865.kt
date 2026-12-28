package com.lifecyclebot.engine.truth

import java.math.BigInteger
import kotlin.math.abs

/** Sale stages describe observed commits only. An exception is not a sale receipt. */
internal object PaperSaleCommitWitness9865 {
    const val RECOVERY_PENDING = "SALE_RECOVERY_PENDING_9865"
    enum class Stage { BEFORE_POSITION, POSITION, QUANTITY, LEDGER, FILL_LOT, TERMINAL_EXEC }
    enum class Failure { UNMOVED, RECOVERY }

    fun failed(stage: Stage, exactUnchanged: Boolean, ledgerWitness: Boolean, capturedMutation: Boolean): Failure =
        if (stage == Stage.BEFORE_POSITION && exactUnchanged && !ledgerWitness && !capturedMutation)
            Failure.UNMOVED
        else Failure.RECOVERY

    fun exactSlice(
        before: CanonicalPositionAuthority6441.Position?,
        receipt: CanonicalPartialReceipt8527?,
        after: CanonicalPositionAuthority6441.Position?,
        raw: BigInteger, gross: Double, basis: Double, fees: Double, terminal: Boolean,
    ): Boolean {
        if (before == null || receipt == null || after == null || !receipt.belongsToHistory8527(after)) return false
        return before.positionId == receipt.positionId && before.mint == receipt.mint &&
            before.mode == receipt.mode && before.openedAtMs == receipt.openedAtMs &&
            before.remainingQtyRaw == receipt.preRaw && receipt.consumedRaw == raw &&
            receipt.remainingRaw == after.remainingQtyRaw && receipt.terminal == terminal &&
            same(receipt.grossProceedsSol, gross) && same(receipt.soldCostSol, basis) &&
            same(receipt.feesSol, fees) && same(receipt.realizedPnlSol, gross - basis - fees)
    }

    fun same(a: Double, b: Double): Boolean =
        a.isFinite() && b.isFinite() && abs(a - b) <= maxOf(1e-10, maxOf(abs(a), abs(b)) * 1e-10)
}
