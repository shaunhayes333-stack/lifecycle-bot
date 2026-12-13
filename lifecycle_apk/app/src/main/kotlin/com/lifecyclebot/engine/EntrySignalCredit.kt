package com.lifecyclebot.engine

/** Immutable decision input, carried by the winning ticket. Nothing in this book can authorise a trade. */
class EntrySignalCredit internal constructor(private val capacity: Int = 512) {
    data class Stamp(
        val mint: String, val lane: String, val mode: String, val version: Long,
        val signal: String, val source: String, val build: String, val at: Long
    )
    internal data class Binding(val stamp: Stamp, val attempt: String, val sealed: Long)
    private val lots = LinkedHashMap<String, Binding?>()
    private var bound = 0L
    private var conflicts = 0L
    private var evicted = 0L
    private var matched = 0L
    init { require(capacity > 0) }

    @Synchronized internal fun bind(pid: String, mint: String, lane: String, mode: String, version: Long,
                                   attempt: String, sealed: Long, stamp: Stamp?): Boolean {
        if (pid.isBlank() || attempt.isBlank() || mint.isBlank() || lane.isBlank() || mode != "LIVE" ||
            stamp == null || stamp.mint != mint || stamp.mode != mode || stamp.lane != lane ||
            version <= 0 || stamp.version != version || stamp.at <= 0 || sealed < stamp.at ||
            stamp.signal.isBlank() || stamp.signal == "NO_CORRELATION") return false
        val binding = Binding(stamp, attempt, sealed)
        if (lots.containsKey(pid)) {
            if (lots[pid] == binding) return true
            lots[pid] = null
            conflicts++
            return false
        }
        if (lots.size >= capacity) { lots.remove(lots.keys.first()); evicted++ }
        lots[pid] = binding
        bound++
        return true
    }

    @Synchronized internal fun take(pid: String, mint: String, lane: String, mode: String,
                                    terminal: Boolean, at: Long): Stamp? {
        if (!terminal || !mode.equals("LIVE", true)) return null
        val lot = lots[pid] ?: return null
        val s = lot.stamp
        if (s.mint != mint || s.lane != lane || at < lot.sealed) return null
        lots.remove(pid)
        matched++
        return s
    }

    @Synchronized internal fun report() =
        "crossTalkLots[bound=$bound matched=$matched pending=${lots.size} conflicts=$conflicts evicted=$evicted]"
}

/** Only settled live outcomes of a single owning lane update its profile. */
internal data class SignalProfile(val pump: Double = 15.0, val dump: Double = 25.0, val narrative: Double = 10.0) {
    fun observe(signal: String, netPct: Double): SignalProfile {
        if (!netPct.isFinite()) return this
        return when (signal) {
            "SMART_MONEY_PUMP" -> copy(pump = (pump + when {
                netPct > 10 -> 1.0
                netPct < -10 -> -1.0
                else -> 0.0
            }).coerceIn(5.0, 25.0))
            "COORDINATED_DUMP" -> if (netPct < 0.0) copy(dump = (dump + 2.0).coerceAtMost(40.0)) else this
            "NARRATIVE_MOMENTUM" -> copy(narrative = (narrative + when {
                netPct > 5 -> 0.5
                netPct < 0 -> -0.5
                else -> 0.0
            }).coerceIn(3.0, 20.0))
            else -> this
        }
    }

    fun valid(): Boolean = pump in 5.0..25.0 && dump in 25.0..40.0 && narrative in 3.0..20.0
}
