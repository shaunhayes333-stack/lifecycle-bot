package com.lifecyclebot.engine

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9464 §LEARNING_BOOKS_TAKE_A_THIRD_WHILE_LIVE_IS_SHORT_OF_MEMORY — owner, 13 Dec 02:33: "bro you have to actually fix it",
 * then, asked whether the learning books that decide no live trade may be cut to a third while LIVE is short of memory,
 * dropping their oldest entries: "Yes, cut them". His heap map (00:46:11, 5.0.9460, 442/512 MB): about 400 MB held; the
 * labeler's queue 30.8 MB, the playbook's episodes 11.8 MB, the Cortex grade book 8.2 MB, the funnel records 5.8 MB, the
 * shadow learner's trades 4.4 MB - none of them decides a live trade.
 *
 * One rule for those books: in LIVE, while the memory guard reads SOFT or worse, a book's cap is a third of its designed cap
 * and its oldest entries past that are dropped; at NORMAL pressure, and in paper, the designed cap stands.
 */
object LiveHeadroom9464 {
    internal const val DIVISOR_9464 = 3
    private val cutReads = AtomicLong(0L)

    /** Pure: the cap a learning book holds at [base] when [live] under memory [pressure]. */
    internal fun capPure9464(base: Int, live: Boolean, pressure: String): Int =
        if (live && pressure != "NORMAL") maxOf(base / DIVISOR_9464, minOf(base, 64)) else base

    private fun short9464(): Boolean = try {
        !RuntimeModeAuthority.isPaper() && MemoryGuard7977.pressure8144().name != "NORMAL"
    } catch (_: Throwable) { false }

    /** The cap a learning book holds now. */
    fun cap9464(base: Int): Int {
        val short = short9464()
        if (short) cutReads.incrementAndGet()
        return capPure9464(base, short, if (short) "SOFT" else "NORMAL")
    }

    fun line9464(): String = "liveHeadroom9464[short=${short9464()} cutReads=${cutReads.get()} rule=in LIVE while memory is SOFT or worse the " +
        "learning books that decide no live trade (labeler queue, playbook episodes, Cortex grade book, funnel records, shadow trades) hold a " +
        "third of their designed cap, oldest dropped; owner 13 Dec 02:33]"
}
