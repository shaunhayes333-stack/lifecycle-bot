package com.lifecyclebot.engine.truth

/**
 * A lookup attempt is not a birth certificate. Keep the original global pace
 * and only retry on a later, still-unresolved print. TokenBirthHydrator7441
 * retains its own in-flight, cooldown and page budgets.
 */
internal class HunterBirthRequests9499(private val capacity: Int = 512) {
    enum class Result { FIRST, RETRY, WAIT, PACED }
    private val asked = LinkedHashMap<String, Long>()
    private var last = 0L
    private var retries = 0L
    private var paced = 0L
    private var recovered = 0L
    private var evictions = 0L

    @Synchronized fun claim(mint: String, now: Long): Result {
        if (mint.isBlank() || now <= 0L) return Result.WAIT
        val previous = asked[mint]
        if (previous != null && now - previous < 60_000L) return Result.WAIT
        if (last > 0L && now - last < 2_000L) { paced++; return Result.PACED }
        last = now
        if (previous != null) { asked.remove(mint); retries++ }
        if (asked.size >= capacity) { asked.remove(asked.keys.first()); evictions++ }
        asked[mint] = now
        return if (previous == null) Result.FIRST else Result.RETRY
    }

    @Synchronized fun resolved(mint: String) { if (asked.remove(mint) != null) recovered++ }
    @Synchronized fun line() = "paced=$paced birthRecovery9499{waitingTracked=${asked.size} retries=$retries recovered=$recovered evicted=$evictions}"
}

/** Use event time for the price endpoints, never delivery order for unequal clocks. */
internal class RunnerTapeClock9499 {
    private var first = 0L
    private var last = 0L

    fun begin(at: Long) { first = at; last = at }

    fun trade(bar: DoubleArray, at: Long, price: Double, isBuy: Boolean, sol: Double) {
        // Restored v3 bars do not store endpoint clocks. Preserve the recorded
        // open and seed the close clock at restore from the previous receive time.
        if (first > 0L && at < first) { first = at; bar[1] = price }
        if (at >= last) { last = at; bar[4] = price }
        bar[2] = maxOf(bar[2], price)
        bar[3] = minOf(bar[3], price)
        val countAt = if (isBuy) 5 else 6
        bar[countAt] += 1.0
        if (sol.isFinite()) bar[countAt + 2] += sol
    }

    fun restore(receivedAt: Long) { first = 0L; last = receivedAt.coerceAtLeast(0L) }
}
