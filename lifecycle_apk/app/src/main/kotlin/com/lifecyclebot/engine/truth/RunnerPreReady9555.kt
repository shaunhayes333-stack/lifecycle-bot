package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.market.SpecialistCandidateBooks7803

/** Bounded short mark-only cohort, independent of the six-hour READY outcome book. */
internal object RunnerPreReady9555 {
    internal const val PER_LANE = 4
    internal const val ENTRY_WINDOW_MS = 90_000L
    internal const val WATCH_WINDOW_MS = 30L * 60_000L
    private const val MAX_MARK_AGE_MS = 45_000L
    private const val RECENT_PER_LANE = 8

    private class Held(val mint: String, val stage: String, val nominatedAt: Long, val source: String, val reason: String) {
        var nativeAt = if (stage == "QUALIFIED") nominatedAt else 0L
        var first: LabelMark8386? = null
        var peak: LabelMark8386? = null
        var lastAt = 0L
        var marks = 0
    }
    private data class Result(val row: Held, val finishAt: Long, val reason: String)
    private class Lane {
        val live = LinkedHashMap<String, Held>()
        val recent = LinkedHashMap<String, Result>()
        var selected = 0L
        var fullAttempts = 0L
        var ready = 0L
        var noBasis = 0L
        var oneMark = 0L
        var paired = 0L
        var observed4x = 0L
    }
    private val lanes = SpecialistCandidateBooks7803.LANES.associateWith { Lane() }

    @Synchronized fun onPublished(lane: String, mint: String, stage: String, source: String,
                                 reason: String, nowMs: Long, stillCurrent: () -> Boolean = { true }) {
        val book = lanes[lane] ?: return
        if (mint.isBlank() || nowMs <= 0L || !stillCurrent()) return
        val held = book.live[mint]
        if (stage == "READY") {
            if (held != null && nowMs >= held.nominatedAt) finish(book, held, nowMs, "READY_REACHED")
            return
        }
        if (stage != "QUALIFIED" && stage != "WATCHING") return
        if (held != null) {
            if (stage == "QUALIFIED" && held.nativeAt == 0L && nowMs >= held.nominatedAt) held.nativeAt = nowMs
            return
        }
        if (book.recent[mint]?.let { nowMs < it.finishAt || nowMs - it.finishAt <= WATCH_WINDOW_MS } == true) return
        if (book.live.size >= PER_LANE) { book.fullAttempts++; return }
        book.live[mint] = Held(mint, stage, nowMs, source.take(64), reason.take(80))
        book.selected++
    }

    // Copy bounded identity keys; the caller reads existing marks outside our monitor.
    @Synchronized fun activeMints(): Set<String> =
        lanes.values.flatMapTo(LinkedHashSet()) { it.live.keys }

    @Synchronized fun observe(mint: String, mark: LabelMark8386, nowMs: Long) {
        if (mark.mint != mint || !mark.known() || !mark.independentBasis ||
            !LabelEvidence8386.independentSource8418(mark.source) || !LabelEvidence8386.venueIdentity8787(mark.venue) ||
            mark.readAtMs > nowMs || nowMs - mark.observedAtMs !in 0L..MAX_MARK_AGE_MS) return
        for (book in lanes.values) {
            val row = book.live[mint] ?: continue
            if (nowMs - row.nominatedAt !in 0L..WATCH_WINDOW_MS ||
                mark.observedAtMs < row.nominatedAt || mark.observedAtMs <= row.lastAt) continue
            val first = row.first
            if (first == null) {
                if (nowMs - row.nominatedAt > ENTRY_WINDOW_MS) continue
                row.first = mark
                row.peak = mark
            } else {
                // No migration hook: it can schedule a provider read. No cross-venue splice.
                if (!first.venue.equals(mark.venue, true) ||
                    LabelEvidence8386.status(first, mark, migrated = false) != "VALID_8386") continue
                if (mark.usd > (row.peak?.usd ?: first.usd)) row.peak = mark
            }
            row.lastAt = mark.observedAtMs
            row.marks++
        }
    }

    @Synchronized fun expire(nowMs: Long) {
        for (book in lanes.values) {
            book.live.values.filter {
                nowMs - it.nominatedAt > if (it.first == null) ENTRY_WINDOW_MS else WATCH_WINDOW_MS
            }.forEach {
                finish(book, it, nowMs, if (it.first == null) "NO_INDEPENDENT_BASIS" else "WATCH_LIMIT")
            }
        }
    }

    private fun finish(book: Lane, row: Held, nowMs: Long, reason: String) {
        book.live.remove(row.mint)
        if (reason == "READY_REACHED") book.ready++
        when (row.marks) {
            0 -> book.noBasis++
            1 -> book.oneMark++
            else -> {
                book.paired++
                if ((row.peak!!.usd / row.first!!.usd) >= 4.0) book.observed4x++
            }
        }
        book.recent.remove(row.mint)
        book.recent[row.mint] = Result(row, nowMs, reason)
        while (book.recent.size > RECENT_PER_LANE) book.recent.entries.iterator().let { it.next(); it.remove() }
    }

    @Synchronized fun line(): String = lanes.entries.joinToString(
        separator = " | ", prefix = "preReadyRunner9555{markOnly=true providerCalls=0 perLaneCap=$PER_LANE ", postfix = "}"
    ) { (key, b) ->
        "$key selected=${b.selected} active=${b.live.size} ready=${b.ready} noBasis=${b.noBasis} oneMark=${b.oneMark} " +
            "paired=${b.paired} observed4x=${b.observed4x} fullAttempts=${b.fullAttempts}"
    }

    /**
     * V5.0.9982 (R631) — the rows are copied under this object's lock and written after it is released. The text was built
     * while holding the lock that onPublished / observe / activeMints (the lanes' calls) wait on; since 5.0.9979 the report
     * builds at background priority, so a lane could wait behind a descheduled report. Same text.
     */
    private class Shown9982(val lane: String, val mint: String, val stage: String, val source: String, val nominatedAt: Long,
                            val nativeAt: Long, val terminal: String, val finishAt: Long, val marks: Int,
                            val first: LabelMark8386?, val peak: LabelMark8386?, val lastAt: Long, val reason: String)

    fun section(): String {
        val head: String
        val rows = ArrayList<Shown9982>()
        synchronized(this) {
            head = line()
            for ((lane, book) in lanes) {
                fun take(row: Held, terminal: String, finishAt: Long) = rows.add(Shown9982(lane, row.mint, row.stage, row.source,
                    row.nominatedAt, row.nativeAt, terminal, finishAt, row.marks, row.first, row.peak, row.lastAt, row.reason))
                book.live.values.forEach { take(it, "OBSERVING", 0L) }
                book.recent.values.forEach { take(it.row, it.reason, it.finishAt) }
            }
        }
        return buildString {
            appendLine(head)
            for (row in rows) {
                val first = row.first
                val peak = row.peak?.takeIf { row.marks >= 2 }
                appendLine("PRE_READY_MARK_9555 lane=${row.lane} mint=${row.mint} stage=${row.stage} source=${row.source} " +
                    "nominated=${row.nominatedAt} qualified=${row.nativeAt} state=${row.terminal} finished=${row.finishAt} " +
                    "marks=${row.marks} firstMs=${first?.observedAtMs ?: 0L} firstUsd=${first?.usd ?: "-"} " +
                    "firstSource=${first?.source ?: "-"} venue=${first?.venue ?: "-"} peakMs=${peak?.observedAtMs ?: 0L} " +
                    "peakUsd=${peak?.usd ?: "-"} peakSource=${peak?.source ?: "-"} lastMs=${row.lastAt} reason=${row.reason}")
            }
        }
    }

    @Synchronized internal fun resetForTest() { lanes.values.forEach {
        it.live.clear(); it.recent.clear()
        it.selected = 0; it.fullAttempts = 0; it.ready = 0; it.noBasis = 0
        it.oneMark = 0; it.paired = 0; it.observed4x = 0
    } }
}
