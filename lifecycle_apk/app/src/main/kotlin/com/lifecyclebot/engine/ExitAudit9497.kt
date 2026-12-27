package com.lifecyclebot.engine

/**
 * Private process diagnostics. Never authorises a request or supplies a missing position.
 * Source times belong to the original observations. The rows have no execution or learning readers.
 */
internal object ExitAudit9497 {
    // Only called after ProfitFloorBook9499.fresh has refused this mark.
    fun rejectedMarkClock(at: Long, now: Long): String = when {
        at <= 0L -> "MARK_CLOCK_MISSING"
        at > now -> "MARK_CLOCK_FUTURE"
        else -> "MARK_OVER_5S"
    }

    class Trail {
        var firstArmAt = 0L
            private set
        var dueAt = 0L
            private set
        var peak = Double.NaN
            private set
        var gap = 0L
            private set
        var last = "WAIT_FIRST"
            private set
        var repeats = 0L
        var lane: String? = null
        var seenAt = 0L

        // Called under the same monitor that owns the two marks. A repeated clock cannot prove a breach.
        fun step(laneName: String?, at: Long, previous: Long, paired: Boolean, cappedPeak: Double,
                 arm: Double, due: Boolean, launch: Boolean) {
            lane = laneName
            seenAt = at
            gap = if (previous > 0L) at - previous else 0L
            peak = cappedPeak
            val armed = !launch && paired && cappedPeak.isFinite() && arm.isFinite() && cappedPeak >= arm
            if (armed && firstArmAt == 0L) firstArmAt = at
            if (due) dueAt = at
            last = when {
                due -> "TWO_MARK_BREACH"
                previous <= 0L -> "WAIT_PAIR"
                at < previous -> "CLOCK_REGRESSION"
                !paired -> "PAIR_GAP"
                launch -> "LAUNCH_RULE"
                !armed -> "UNDER_ARM"
                else -> "ARMED_NO_TWO_MARK_BREACH"
            }
        }
    }

    class Events(private val capacity: Int) {
        private val recent = java.util.ArrayDeque<String>()
        private var count = 0L
        init { require(capacity > 0) }
        @Synchronized fun add(row: String) {
            if (recent.size == capacity) recent.removeFirst()
            recent.addLast(row)
            count++
        }
        fun report(): String {
            val (total, rows) = synchronized(this) { count to recent.toList() }
            return "observations=$total retained=${rows.size}" + rows.joinToString("") { "\n    $it" }
        }
    }

    /** An offer records the book decision only. Dispatch and receipt require separate proof. */
    fun floorRow(key: String, mark: Long, evaluated: Long, net: Double, peak: Double, saved: Double,
                 before: Double?, restored: Double?, prior: Double?, trigger: Long?, lane: String,
                 calculated: Boolean, runner: Boolean, sliding: Boolean, vol: Double?, dynamic: Double,
                 fluid: Double, candidate: Double, policy: Double, unitCost: Double,
                 runnerEntryFeePct: Double = 0.0, bankedLevel: Double? = null): String = buildString(512) {
        append("key=").append(key).append(" mark=").append(mark).append(" net=").append(net)
        append(" peak=").append(peak).append(" floor=").append(saved)
        append(" event=").append(if (trigger != null) "OFFER" else if (before == null) "ARM" else "RAISE")
        append(" evaluated=").append(evaluated).append(" trigger=").append(trigger ?: "NONE")
        append(" before=").append(before ?: "NONE").append(" restoreCandidate=").append(restored ?: "NONE")
        append(" prior=").append(prior ?: "NONE").append(" unitCost9565=").append(unitCost)
        append(" branch=").append(if (!calculated) "REUSE" else if (runner) "RUNNER" else "FLUID")
        if (calculated) {
            append(" lane=").append(lane.ifBlank { "UNKNOWN" }).append(" sliding=").append(sliding)
            if (!runner) {
                append(" observedVol=").append(vol ?: "MISSING").append(" usedVol=").append(vol ?: 50.0)
                append(" dynamic=").append(dynamic).append(" fluid=").append(fluid)
            }
            if (runner && runnerEntryFeePct > 0.0) append(" entryFeePct=").append(runnerEntryFeePct)
            if (runner && bankedLevel != null) append(" bankedPeakFloor=").append(bankedLevel)
            append(" candidate=").append(candidate).append(" policy=").append(policy)
        }
    }

    val noInventory9499 = Events(32)
    val requests = Events(16)
    val reservations = Events(16)
    fun source(anchor: String, matches: Int, selected: String): String = when {
        anchor.isNotBlank() -> "RUNTIME_ID"
        matches < 0 -> "CANONICAL_READ_FAILED"
        matches == 0 -> "NO_CANONICAL_MATCH"
        matches > 1 -> "AMBIGUOUS_MATCH"
        selected.isBlank() -> "MATCH_WITHOUT_ID"
        else -> "UNIQUE_CANONICAL_ID"
    }

    fun reservation(mint: String, generation: Long, anchor: String, matches: Int, selected: String,
                    reason: String, result: String) {
        reservations.add("LIVE at=${System.currentTimeMillis()} mint=$mint gen=$generation pid=${selected.ifBlank { "UNKNOWN" }} " +
            "source=${source(anchor,matches,selected)} result=$result rule=${rule(reason)}")
    }

    fun request(mint: String, generation: Long, pid: String, paper: Boolean, intentAt: Long, queued: Long,
                worker: Long, proof: Long, call: Long, returned: Long, reason: String, outcome: String, evidence: String) {
        requests.add("${if (paper) "PAPER" else "LIVE"} mint=$mint gen=$generation pid=${pid.ifBlank { "UNKNOWN" }} " +
            "intentAt=${stamp(intentAt)} queued=$queued worker=$worker proof=${stamp(proof)} request=${stamp(call)} " +
            "returned=$returned rule=${rule(reason)} result=${rule(outcome)} $evidence")
    }

    private fun stamp(at: Long) = if (at > 0L) at.toString() else "UNKNOWN"
    private fun rule(reason: String) = reason.take(80).takeWhile { it.isLetterOrDigit() || it in "_-." }.ifEmpty { "OTHER" }
}
