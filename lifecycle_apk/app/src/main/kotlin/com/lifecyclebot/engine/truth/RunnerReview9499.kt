package com.lifecyclebot.engine.truth

/** A fresh tape breakout may schedule a normal decision. It is never an armed
 * pick, a substitute price, a grade, proof of liquidity or a trade permit. */
internal class RunnerReview9499 {
    data class Event(val mint: String, val birth: Long, val close: Long, val high: Double) {
        val key = "$mint|$birth|$close"
        fun fresh(now: Long) = birth > 0L && close - birth in 20_000L..120_000L &&
            (close - birth) % 10_000L == 0L && now - close in 0L..5_000L
    }
    private val requested = LinkedHashMap<String, Long>()
    private val recent = java.util.ArrayDeque<String>()
    private var last = 0L
    private var count = 0L
    private var paced = 0L
    private var started = 0L

    private fun buying(b: DoubleArray): Boolean {
        if (b.size < 9) return false
        for (i in 0..8) if (!b[i].isFinite()) return false
        return b[0] >= 0.0 && b[0] % 10.0 == 0.0 && b[3] > 0.0 &&
            b[1] >= b[3] && b[4] > b[1] && b[4] <= b[2] &&
            b[5] >= 3.0 && b[5] > b[6] && b[6] >= 0.0 && b[7] > b[8] && b[8] >= 0.0
    }

    fun signal(mint: String, birth: Long, a: DoubleArray, b: DoubleArray, now: Long): Event? {
        if (mint.isBlank() || !buying(a) || !buying(b) || b[0] - a[0] != 10.0 ||
            b[0] > 110.0 || b[4] <= a[2]) return null
        return Event(mint, birth, birth + b[0].toLong() * 1_000L + 10_000L, a[2]).takeIf { it.fresh(now) }
    }

    @Synchronized fun claim(e: Event, now: Long): Boolean {
        if (!e.fresh(now) || requested[e.mint] == e.birth) return false
        if (last != 0L && now - last < 1_000L) { paced++; return false }
        last = now
        // At one request/s the retention exceeds the two-minute setup window.
        if (requested.size >= 256) requested.remove(requested.keys.first())
        requested[e.mint] = e.birth
        count++
        note(e, "REQUEST", now)
        return true
    }

    @Synchronized fun begin(e: Event, now: Long) {
        started++
        note(e, "CYCLE", now)
    }

    private fun note(e: Event, stage: String, now: Long) {
        if (recent.size >= 32) recent.removeFirst()
        recent.addLast("$stage ${e.key} at=$now")
    }

    @Synchronized fun report() = "runnerReviewTape9499[requested=$count cycleStarts=$started paced=$paced]" +
        recent.joinToString("") { "\n    $it" }

    companion object {
        const val ORIGIN = "RUNNER_TAPE_REVIEW_9499"
        val live = RunnerReview9499()
    }
}
