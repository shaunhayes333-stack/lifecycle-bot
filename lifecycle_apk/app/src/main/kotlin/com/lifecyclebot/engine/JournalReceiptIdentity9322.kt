package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/** Recover only the identity that CanonicalPaperPartialOperation6510 encoded in its exact receipt. */
internal object JournalReceiptIdentity9322 {
    fun restore(row: Trade): Trade {
        if (row.partialSequence != 0L || !row.mode.equals("paper", true) ||
            row.proofState != "PAPER_SIMULATED" || row.positionId.isBlank() ||
            !(row.side.equals("PARTIAL_SELL", true) || row.side.equals("SELL", true))) return row
        val prefix = row.positionId + ":"
        if (!row.economicEventId.startsWith(prefix) ||
            (row.operationId.isNotBlank() && row.operationId != row.economicEventId)) return row
        val suffix = row.economicEventId.substring(prefix.length)
        val sequence = suffix.toLongOrNull()?.takeIf { it > 0L && it.toString() == suffix } ?: return row
        // No timestamp/order/economics inference: the original writer used exactly "$positionId:$sequence".
        return row.copy(operationId = row.economicEventId, partialSequence = sequence)
    }
}
