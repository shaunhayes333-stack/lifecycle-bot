package com.lifecyclebot.engine.truth

/**
 * V5.0.9443 §A_SMALL_CAP_COIN_IS_MARKED_DENSELY_IN_ITS_FIRST_HOUR — owner, 12 Dec 00:34 / 00:57 ("expand how we interpret
 * data internally so we are hitting the right information the bkt needs"; "build all 4 now"). On the 12 Dec research file the
 * per-coin stop / take pockets that passed sat in the $5-20k cap zones, and every one of them passed only when the stop was
 * assumed to fill at its level and failed when it filled at the hold's low: the coin's path has a median 252 s between marks,
 * so where between those two the stop really filled is unseen. A coin off the watch list was asked for a path mark at the
 * labeler's lowest rank once a minute (PATH_REFRESH_MS_8455, rank 9, after every horizon read). A coin decided at a
 * [MIN_CAP_USD]-[MAX_CAP_USD] cap is now asked every [REFRESH_MS] through its first [WINDOW_MS], at rank [RANK_9443] (after
 * the horizon windows and the first mark, before the half-horizon and path ranks). Same fetch lanes, same rate limits and
 * per-mint retry gap (OffWatchSchedule8535); about 41 such coins an hour on the 12 Dec file, at 30 mints a DexScreener call.
 */
object DenseMarks9443 {
    internal const val MIN_CAP_USD = 5_000.0
    internal const val MAX_CAP_USD = 20_000.0
    internal const val WINDOW_MS = 3_600_000L
    internal const val REFRESH_MS = 20_000L
    const val RANK_9443 = 2
    private val asked = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: is a coin decided at [capUsd], [ageMs] after its decision, last marked at [lastPxAtMs], due a dense mark? */
    internal fun wants9443(capUsd: Double, ageMs: Long, lastPxAtMs: Long, atMs: Long, nowMs: Long): Boolean =
        capUsd.isFinite() && capUsd >= MIN_CAP_USD && capUsd < MAX_CAP_USD && ageMs in 0L until WINDOW_MS &&
            nowMs - maxOf(lastPxAtMs, atMs) >= REFRESH_MS

    fun noteAsked() { asked.incrementAndGet() }

    fun statusLine(): String = "denseMarks9443[asked=${asked.get()} rule=a coin decided at a $${(MIN_CAP_USD / 1000).toInt()}-" +
        "${(MAX_CAP_USD / 1000).toInt()}k cap is asked for a mark every ${REFRESH_MS / 1000}s in its first hour at rank $RANK_9443]"
}
