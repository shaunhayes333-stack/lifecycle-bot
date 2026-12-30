package com.lifecyclebot.engine.truth

import java.util.concurrent.LinkedBlockingDeque

/** A proof requested by a live candidate must not be evicted by a background scan.
 * Existing worker count and capacity stay fixed; rejection releases the submitter's
 * reservation, and no rejected read is counted as a completed provider answer. */
internal class HolderReadQueue9882(
    capacity: Int,
    private val priority: (Runnable) -> Boolean,
    private val dropped: (Runnable) -> Unit
) : LinkedBlockingDeque<Runnable>(capacity) {
    @Synchronized override fun offer(e: Runnable): Boolean {
        if (putByPriority(e)) return true
        // Remove only background work. If all seats belong to pending live
        // proof, reject this submission rather than silently dropping one.
        val old = firstOrNull { !priority(it) } ?: return false
        if (remove(old)) dropped(old)
        return putByPriority(e)
    }

    private fun putByPriority(e: Runnable): Boolean =
        if (priority(e)) offerFirst(e) else offerLast(e)

    /** A scan request may already occupy a seat when the live door needs it. */
    @Synchronized fun promote(matches: (Runnable) -> Boolean) {
        val old = firstOrNull(matches) ?: return
        if (remove(old)) {
            // Only offer()/promote() submit, so removing a seat makes room.
            check(offerFirst(old))
        }
    }
}
