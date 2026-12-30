package com.lifecyclebot.engine.truth

/**
 * V5.0.9760 §A_WAITING_BUY_IS_READ_FROM_ITS_OWN_POOL — phone, 5.0.9759, 27 Dec, 18 min: 244 coins waited, 6,884 of 11,234 chart reads
 * answered "no buyers", and most of those coins had no trade on file (6oC6iD 469 times while it rose 99.7 %). The one reader that could
 * answer them, GeckoTerminal's six a minute (R235), had read 10. The coin's own pool history on Helius, already paid for and at 17 %
 * of its day, writes the same tape: this is who may ask for it, when, and how often. It reads trades; it allows no buy.
 */
internal class BuyTradeReads9760(private val perMin: Int = PER_MIN, private val workers: Int = WORKERS,
                                 private val buyingPerMin: Int = BUYING_PER_MIN_9769) {
    /** START: read it now. WAITING: this coin's read runs or its last answer still stands. FULL: not from here; ask elsewhere. */
    enum class Turn { START, WAITING, FULL }

    private class Row(var atMs: Long, val reserved: Boolean, val qualified: Boolean, var fallback: ((String) -> Unit)?) { var gapMs = GAP_MS; var running = true; var failed = false; var positive = false }
    private val rows = HashMap<String, Row>()
    private val starts = ArrayList<Long>()
    private val buyingStarts9769 = ArrayList<Long>()
    private var buyingAsked9769 = 0L
    private var asked = 0L; private var heard = 0L; private var quiet = 0L; private var failed = 0L; private var full = 0L

    /**
     * [buying] (V5.0.9769): this coin is at its live buy, or its own lane qualified it and only its trades are missing. Phone, 5.0.9766,
     * 28 Dec, 9 min: every coin whose chart was looked at drew from the same ten turns, 2,258 asks found none, and eight coins were
     * bought with no trade on file. Those few have [buyingPerMin] turns and one reader of their own; the others keep all of theirs.
     */
    @Synchronized fun ask(mint: String, nowMs: Long, buying: Boolean = false, fallback: ((String) -> Unit)? = null): Turn {
        val row = rows[mint]
        // A qualified request can join the ordinary read started by the same chart pass.
        if (row != null && row.running && buying && fallback != null) row.fallback = fallback
        // A recently completed ordinary page may still lack the proof a qualified
        // candidate needs. Permit one bounded priority escalation, never a repeat
        // of a qualified page, a confirmed quiet answer, or an unanswered page.
        val escalate = buying && row != null && !row.running && !row.qualified && row.positive
        if (row != null && (row.running || (!escalate && nowMs - row.atMs in 0L until row.gapMs))) return if (row.failed) Turn.FULL else Turn.WAITING
        starts.removeAll { nowMs - it !in 0L until 60_000L }
        buyingStarts9769.removeAll { nowMs - it !in 0L until 60_000L }
        val running = rows.values.count { it.running }
        val own9769 = starts.size >= perMin || running >= workers
        if (own9769 && (!buying || buyingStarts9769.size >= buyingPerMin || running > workers)) { full++; return Turn.FULL }
        if (rows.size >= CAP) rows.entries.removeAll { !it.value.running && nowMs - it.value.atMs !in 0L until it.value.gapMs }
        if (rows.size >= CAP) { full++; return Turn.FULL }
        rows[mint] = Row(nowMs, own9769, buying, if (buying) fallback else null)
        if (own9769) { buyingStarts9769.add(nowMs); buyingAsked9769++ } else starts.add(nowMs)
        asked++
        return Turn.START
    }

    /** Nothing went on the wire: the coin and the minute get their turn back. */
    @Synchronized fun release(mint: String) {
        val row = rows.remove(mint) ?: return
        if (row.reserved) buyingStarts9769.remove(row.atMs) else starts.remove(row.atMs)
        asked--
    }

    /** The read ended with [trades] of the coin's own swaps; -1 = nobody answered, which says nothing about the coin. */
    @Synchronized fun finish(mint: String, nowMs: Long, trades: Int): ((String) -> Unit)? {
        val row = rows[mint] ?: return null
        if (!row.running) return null
        val fallback = row.fallback
        row.fallback = null
        row.running = false
        row.atMs = nowMs
        row.failed = trades < 0
        row.positive = trades > 0
        row.gapMs = if (trades < 0) FAILED_GAP_MS else if (trades == 0) QUIET_GAP_MS else GAP_MS
        if (trades < 0) failed++ else if (trades == 0) quiet++ else heard++
        // Invoke outside the monitor. Quiet is a real answer, never a reason to poll again.
        return if (trades < 0) fallback else null
    }

    @Synchronized fun line(): String = "buyReads9760{asked=$asked heard=$heard quiet=$quiet unanswered=$failed noTurn=$full buyingTurns9769=$buyingAsked9769 " +
        "rule=a coin whose live buy waits on trades nobody heard is read from its own pool on chain, $perMin a minute, and $buyingPerMin more for a coin at its buy}"

    companion object {
        // The ordinary chart reader also sets buyWaits for priority. Only the qualified
        // live request can ask past a recent print when it still lacks readable flow.
        fun shouldRequestPool9878(why: String, buyWaits: Boolean, qualified: Boolean): Boolean =
            why != "TOO_FEW" || (buyWaits && qualified)

        const val PER_MIN = 10
        const val WORKERS = 3
        const val BUYING_PER_MIN_9769 = 6
        const val GAP_MS = 90_000L
        /** A pool that had no swap in half an hour is asked again only this much later. */
        const val QUIET_GAP_MS = 5L * 60_000L
        const val FAILED_GAP_MS = 30_000L
        private const val CAP = 1_000
    }
}
