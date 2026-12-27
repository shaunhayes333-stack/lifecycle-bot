package com.lifecyclebot.ui

/** One page of a complete, newest-first ledger. End is exclusive. */
internal class JournalWindow private constructor(val index: Int, val start: Int, val end: Int) {
    companion object {
        private const val ROWS = 30

        fun of(count: Int, requested: Int): JournalWindow {
            require(count >= 0)
            val index = requested.coerceIn(0, (count - 1).coerceAtLeast(0) / ROWS)
            val start = index * ROWS
            return JournalWindow(index, start, start + minOf(ROWS, count - start))
        }

        fun reusable(revision: Long, shownRevision: Long, count: Int, shownCount: Int,
                     mode: String?, shownMode: String?): Boolean =
            revision >= 0 && revision == shownRevision && count >= 0 && count == shownCount && mode == shownMode
    }
}

/** Main-thread only. An in-flight query cannot repaint a newer filter or a stopped activity. */
internal class DisplayRequests {
    private var latest = 0L
    fun next(): Long = ++latest
    fun current(request: Long) = request == latest
    fun invalidate() { latest++ }
}

/** Supplemental rows must never displace another mode, lot or transaction at the same millisecond. */
internal data class JournalRowKey(val mode: String, val mint: String, val lot: String,
                                  val side: String, val time: Long, val signature: String)
