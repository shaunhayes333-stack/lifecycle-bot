package com.lifecyclebot.engine.truth

/**
 * V5.0.8419 — the forward labeler's terminal outbox drains at the rate its cleanup allows.
 *
 * ForwardReturnLabeler7731.cleanupTerminals8401 ran at most every 30 s and removed at most 64 acknowledged terminals per
 * run, rewriting the whole pending checkpoint string (prefsTop forward_return_labeler_7731 = 9,278 KB in 8418c) each time
 * whether or not it held one of them. With 5,000+ terminals queued (TerminalReceipt8419) that is 128 removals a minute
 * against an outbox at its 6,000 cap: forty minutes to drain even once every receipt is durable, during which every
 * observation reaching its deadline is refused capacity on every tick. Now one cleanup removes up to
 * [CLEANUP_BATCH_8419] acknowledged terminals, and the checkpoint string is rewritten only when one of them is actually
 * in it. The order is unchanged: the checkpoint shrinks in its own commit,
 * the rows leave the store in one transaction, and a failed commit keeps everything queued and acknowledged for the retry.
 * V5.0.9313 — pending rows use ForwardCheckpoint8401's bounded stream. A previous failed checkpoint commit
 * must become durable before an external tombstone can be removed, even if the cached book no longer contains its row.
 */
object TerminalOutbox8419 {
    const val CLEANUP_BATCH_8419 = 512

    /** Pure: the acknowledged terminal keys one cleanup removes (deterministic order, bounded). */
    fun cleanupBatch8419(acknowledged: Collection<String>): Set<String> =
        acknowledged.asSequence().sorted().take(CLEANUP_BATCH_8419).toSet()

}
