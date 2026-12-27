package com.lifecyclebot.engine.truth

/**
 * V5.0.9760 §A_WAITING_BUY_IS_READ_FROM_ITS_OWN_POOL — phone, 5.0.9759, 27 Dec, 18 min: 244 coins waited, 6,884 of 11,234 chart reads
 * answered "no buyers", and most of those coins had no trade on file (6oC6iD 469 times while it rose 99.7 %). The one reader that could
 * answer them, GeckoTerminal's six a minute (R235), had read 10. The coin's own pool history on Helius, already paid for and at 17 %
 * of its day, writes the same tape: this is who may ask for it, when, and how often. It reads trades; it allows no buy.
 */
internal class BuyTradeReads9760(private val perMin: Int = PER_MIN, private val workers: Int = WORKERS) {
    /** START: read it now. WAITING: this coin's read runs or its last answer still stands. FULL: not from here; ask elsewhere. */
    enum class Turn { START, WAITING, FULL }

    private class Row(var atMs: Long) { var gapMs = GAP_MS; var running = true; var failed = false }
    private val rows = HashMap<String, Row>()
    private val starts = ArrayList<Long>()
    private var asked = 0L; private var heard = 0L; private var quiet = 0L; private var failed = 0L; private var full = 0L

    @Synchronized fun ask(mint: String, nowMs: Long): Turn {
        val row = rows[mint]
        if (row != null && (row.running || nowMs - row.atMs in 0L until row.gapMs)) return if (row.failed) Turn.FULL else Turn.WAITING
        starts.removeAll { nowMs - it !in 0L until 60_000L }
        if (starts.size >= perMin || rows.values.count { it.running } >= workers) { full++; return Turn.FULL }
        if (rows.size >= CAP) rows.entries.removeAll { !it.value.running && nowMs - it.value.atMs !in 0L until it.value.gapMs }
        if (rows.size >= CAP) { full++; return Turn.FULL }
        rows[mint] = Row(nowMs)
        starts.add(nowMs)
        asked++
        return Turn.START
    }

    /** Nothing went on the wire: the coin and the minute get their turn back. */
    @Synchronized fun release(mint: String) {
        val row = rows.remove(mint) ?: return
        starts.remove(row.atMs)
        asked--
    }

    /** The read ended with [trades] of the coin's own swaps; -1 = nobody answered, which says nothing about the coin. */
    @Synchronized fun finish(mint: String, nowMs: Long, trades: Int) {
        val row = rows[mint] ?: return
        row.running = false
        row.atMs = nowMs
        row.failed = trades < 0
        row.gapMs = if (trades < 0) FAILED_GAP_MS else if (trades == 0) QUIET_GAP_MS else GAP_MS
        if (trades < 0) failed++ else if (trades == 0) quiet++ else heard++
    }

    @Synchronized fun line(): String = "buyReads9760{asked=$asked heard=$heard quiet=$quiet unanswered=$failed noTurn=$full " +
        "rule=a coin whose live buy waits on trades nobody heard is read from its own pool on chain, $perMin a minute}"

    companion object {
        const val PER_MIN = 10
        const val WORKERS = 3
        const val GAP_MS = 90_000L
        /** A pool that had no swap in half an hour is asked again only this much later. */
        const val QUIET_GAP_MS = 5L * 60_000L
        const val FAILED_GAP_MS = 30_000L
        private const val CAP = 1_000
    }
}
