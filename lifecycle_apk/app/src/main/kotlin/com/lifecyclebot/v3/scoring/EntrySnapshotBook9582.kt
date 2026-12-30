package com.lifecyclebot.v3.scoring

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9582 — the entry-time snapshots the education layers grade at close, with a bound that works.
 *
 * The scorer writes one snapshot for every candidate it scores. The only bound was "above 500 entries, drop what is
 * older than 24 hours", and no run on record lives 24 hours, so a snapshot left only when its own trade closed:
 * every coin that was scored and never bought kept its row for the life of the run (the phone's heap maps name this
 * store at 1.6 MB 29 minutes into a run, 6.0 MB at 85 minutes and 7.2 MB at 174 minutes, in no memory count).
 *
 * Who still needs a snapshot:
 *  - a held position: its snapshot is frozen at the buy and graded at the close, however long the hold;
 *  - a buy being sealed: the seal reads a snapshot no older than 10 minutes;
 *  - a close being learnt: the learners read the snapshot shortly after the position leaves the books.
 * So [sweep] keeps every key the caller says is held (and restarts its clock), and drops a key only when nothing has
 * needed it for [keepMs]. A drop also needs the sweeps to have run without a gap longer than [maxGapMs] for a whole
 * [keepMs]: after a pause, a position that was bought and sold while no sweep looked is not dropped on the first look
 * back. A snapshot written more than [keepMs] before its own buy, for a position bought and sold between two sweeps,
 * is the one case that can leave before its close is learnt; the seal had already refused that snapshot as too old.
 *
 * Pure (no Android): the clock and the held test are parameters.
 */
internal class EntrySnapshotBook9582<V : Any>(
    private val keepMs: Long = 30L * 60_000L,
    private val sweepEveryMs: Long = 60_000L,
    private val maxGapMs: Long = 5L * 60_000L,
) {
    private class Row<T>(val value: T, @Volatile var neededAtMs: Long)

    private val rows = ConcurrentHashMap<String, Row<V>>()
    @Volatile private var lastSweepMs = 0L
    @Volatile private var coveredFromMs = 0L

    operator fun get(key: String): V? = rows[key]?.value

    fun containsKey(key: String): Boolean = rows.containsKey(key)

    fun put(key: String, value: V, nowMs: Long) { rows[key] = Row(value, nowMs) }

    fun remove(key: String): V? = rows.remove(key)?.value

    fun size(): Int = rows.size

    /** True when the write path should run [sweep] now. */
    fun sweepDue(nowMs: Long): Boolean = nowMs - lastSweepMs >= sweepEveryMs || nowMs < lastSweepMs

    /**
     * Keep every key [isHeld] names (a held test that throws counts as held), drop every other key nothing has needed
     * for [keepMs]. Returns the keys dropped.
     */
    fun sweep(nowMs: Long, isHeld: (String) -> Boolean): Int {
        val gap = nowMs - lastSweepMs
        if (lastSweepMs == 0L || gap > maxGapMs || gap < 0L) coveredFromMs = nowMs
        lastSweepMs = nowMs
        val mayDrop = nowMs - coveredFromMs >= keepMs
        var dropped = 0
        for ((key, row) in rows) {
            val held = try { isHeld(key) } catch (_: Throwable) { true }
            if (held) { row.neededAtMs = nowMs; continue }
            if (mayDrop && nowMs - row.neededAtMs > keepMs && rows.remove(key, row)) dropped++
        }
        return dropped
    }
}
