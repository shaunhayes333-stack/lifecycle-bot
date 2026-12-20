package com.lifecyclebot.engine

/** Private forward labels only. A held request, a later price and a paid sale are three different observations. */
internal class DecisionClock9498(private val capacity: Int = 3000) {
    data class Lot(val live: Boolean, val mint: String, val position: String, val entry: Long, val reasonKey: String)
    data class Event(val lot: Lot, val at: Long, val px: Double, val observed: Long, val due: Long)
    data class Mark(val px: Double, val at: Long)
    private data class Trail(val lot: Lot, val first: Long, var latest: Long, var source: Long,
                             var status: String, var checks: Long = 1L)
    private val recent = LinkedHashMap<Lot, Trail>(32, 0.75f, true)
    private val queue = HashMap<Pair<Lot,Long>,Event>()
    private val last = LinkedHashMap<Lot,Long>()
    private var refused = 0L
    private var overflow = 0L
    private var expired = 0L
    private var claimed = 0L

    companion object {
        const val FRESH = 120_000L
        const val GRACE = 15L * 60_000L
        private const val DEDUP = 3L * 60_000L
        fun mode(value: String): Boolean? = when {
            value.equals("live",true) -> true
            value.equals("paper",true) -> false
            else -> null
        }
        fun valid(m: Mark, now: Long) = m.at > 0 && m.at <= now && now - m.at < FRESH &&
            m.px.isFinite() && m.px > 0
    }

    @Synchronized fun offer(lot: Lot, at: Long, now: Long, mark: Mark, hold: Boolean, runner: Boolean,
                            exclusion: String? = null): String {
        val status = when {
            lot.position.isBlank() || lot.mint.isBlank() -> "MISSING_ID"
            exclusion != null -> exclusion
            at <= 0 || at > now || (hold && lot.entry <= 0) || lot.entry > at -> "BAD_CLOCK"
            !valid(mark, now) || mark.at > at || mark.at < lot.entry -> "NO_CAUSAL_MARK"
            last[lot]?.let { at <= it || (hold && at - it < DEDUP) } == true -> "DUPLICATE"
            queue.size >= capacity -> "FULL"
            else -> "TRACKED"
        }
        val old = recent[lot]
        if (old == null) {
            if (recent.size >= 24) recent.remove(recent.keys.first())
            recent[lot] = Trail(lot,at,at,mark.at,status)
        } else {
            old.checks++
            if (at >= old.latest) {
                old.latest = at
                old.source = mark.at
                old.status = status
            }
        }
        when (status) {
            "TRACKED" -> {
                val due = at + if (runner) 60L * 60_000L else GRACE
                queue[lot to at] = Event(lot,at,mark.px,mark.at,due)
                if (last.size >= 4000) last.remove(last.keys.first())
                last[lot] = at
            }
            "FULL" -> overflow++
            "DUPLICATE" -> Unit
            else -> refused++
        }
        return status
    }

    @Synchronized fun due(now: Long): List<Event> {
        val ready = ArrayList<Event>()
        val entries = queue.values.iterator()
        while (entries.hasNext()) {
            val e = entries.next()
            if (now < e.due) continue
            if (now - e.due > GRACE) {
                entries.remove()
                expired++
            } else ready.add(e)
        }
        return ready
    }

    // Two concurrent ticks may see a due item. Only one can remove that exact observation.
    @Synchronized fun claim(e: Event, mark: Mark, now: Long): Boolean {
        if (now < e.due || now - e.due > GRACE || !valid(mark, now) || mark.at < e.due) return false
        val id = e.lot to e.at
        if (queue[id] !== e) return false
        queue.remove(id)
        claimed++
        return true
    }

    @Synchronized fun counts() = "pending=${queue.size} refused=$refused overflow=$overflow expired=$expired paired=$claimed"

    fun report(): String {
        val rows = synchronized(this) { recent.values.map { it.copy() } }
        return rows.asReversed().joinToString("\n") {
            "    ${it.lot.reasonKey} mint=${it.lot.mint} pid=${it.lot.position.ifBlank { "UNKNOWN" }} " +
                "entryMs=${it.lot.entry} firstMs=${it.first} lastMs=${it.latest} markMs=${it.source} " +
                "checks=${it.checks} latestLabel=${it.status}"
        }
    }
}
