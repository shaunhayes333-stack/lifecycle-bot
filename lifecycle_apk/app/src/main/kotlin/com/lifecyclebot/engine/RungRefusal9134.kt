package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9134 §EVERY_REFUSED_RUNG_NAMES_ITS_DOOR — 1 Dec 02:30 report (5.0.9128): bank8153 rungs[req=8 ticket=8 bcast=0
 * rejected=8], runnerFunnel8331 blockedWhy{SELL_NOT_APPLIED=8}: every profit rung the live positions asked for came back
 * "not applied" and none was broadcast, while the session's positions reached a mean +10.6 % and closed at a mean -2.8 %
 * (arbiter8144). The report could not say why: the exit doors that refuse a partial (doctrine hold, net profit, uneconomic
 * slice, share budget, tail bag, lifecycle hold, below breakeven, ...) counted only rungs named SPIKE_CAPTURE_7943, and a
 * refusal that returns without a receipt reads "NOT_APPLIED". Now every refused rung sale is recorded with the door that
 * refused it (the last door on the selling thread, else the receipt's own result), by door and the last 12 cases, so the
 * next export names the cause exactly. Nothing is decided on it.
 */
object RungRefusal9134 {
    private val door = ThreadLocal<String?>()
    private val byDoor = ConcurrentHashMap<String, AtomicLong>()
    private val last = java.util.ArrayDeque<String>()

    /** An exit door refused the partial being decided on this thread. */
    fun door9134(name: String) { door.set(name) }

    /** Clears this thread's door before a rung sale is attempted. */
    fun begin9134() { door.remove() }

    /** Pure: the cause named for a refused rung: the door that refused it, else the receipt's result. */
    internal fun cause9134(door: String?, authorityResult: String): String =
        door?.takeIf { it.isNotBlank() } ?: authorityResult.ifBlank { "NOT_APPLIED" }

    /** The rung sale [reason] on [symbol] came back not applied with [authorityResult]. */
    fun refused9134(symbol: String, reason: String, authorityResult: String, nowMs: Long = System.currentTimeMillis(),
                    refusal9510: FullExitRefusal9510.Receipt? = null) {
        val full9510 = refusal9510?.takeIf { it.reason == reason && it.authorityResult == authorityResult }
        val cause = cause9134(full9510?.door ?: door.get(), authorityResult)
        door.remove()
        byDoor.computeIfAbsent(cause.take(48)) { AtomicLong() }.incrementAndGet()
        val line = "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(nowMs))} ${symbol.take(10)} ${reason.take(40)} $cause" +
            (full9510?.let { " {${it.line()}}" } ?: "")
        synchronized(last) { last.addLast(line); while (last.size > 12) last.removeFirst() }
    }

    fun statusLine9134(): String = "rungRefusals9134{by{" + byDoor.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} last=[" + synchronized(last) { last.joinToString(" | ") } +
        "] rule=each profit rung sale that came back not applied, with the exit door that refused it}"

    internal fun resetForTests9134() { byDoor.clear(); synchronized(last) { last.clear() }; door.remove() }
}
