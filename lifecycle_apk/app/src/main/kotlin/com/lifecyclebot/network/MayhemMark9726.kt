package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9726 §MAYHEM_COINS_ARE_BANNED — owner, 24 Dec: "mayhem coins are banned because they are shit".
 *
 * pump.fun rewrites a Mayhem coin's virtual reserves itself (set_mayhem_virtual_params), so its price moves with nobody
 * buying. Until now a coin was convicted only once its supply read (2 billion) had landed, live only, and two learned rules
 * could let one through. The program states it in the launch event and in every trade event (`is_mayhem_mode`,
 * `mayhem_mode`): 24 Dec, on chain, 100 of 100 marked coins had 2.00 billion minted and 77 of 77 unmarked had at most 1.00
 * billion, and all 2,177 trades compared carried their launch's mark. 101 of the 157 pump.fun "runners" in the phone's
 * 24-hour list were Mayhem; none of the 135 coins bought live was.
 *
 * A marked coin is dropped at its first message: no fast-lane pass, no tape, no chart, no training row, no buy, paper or
 * live. A position already held keeps its prices until it is sold.
 */
object MayhemMark9726 {
    private const val CAP = 24_000
    private val marks = ConcurrentHashMap<String, Boolean>()   // mint -> the program's own mark
    private val bannedCoins = AtomicLong(0L)
    private val printsDropped = AtomicLong(0L)
    private val intakesRefused = AtomicLong(0L)
    private val passesStopped = AtomicLong(0L)

    /** BotService: takes a newly marked coin off the watchlist (never a held one). */
    @Volatile var onBanned: ((String) -> Unit)? = null

    /** The program stated [mayhem] for [mint]. */
    fun note(mint: String, mayhem: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val m = mint.trim()
        if (m.isEmpty()) return
        if (marks[m] == mayhem) return
        if (marks.size >= CAP) marks.keys.take(CAP / 10).forEach { marks.remove(it) }
        val prior = marks.put(m, mayhem)
        if (!mayhem || prior == true) return
        bannedCoins.incrementAndGet()
        try { com.lifecyclebot.engine.truth.HeardClock9075.banned9726(m, nowMs) } catch (_: Throwable) {}
        try { onBanned?.invoke(m) } catch (_: Throwable) {}
    }

    /** The program's own mark for [mint]; null when no launch or trade of it has been read. */
    fun stated(mint: String): Boolean? = marks[mint.trim()]

    fun banned(mint: String): Boolean = marks[mint.trim()] == true

    fun printDropped() { printsDropped.incrementAndGet() }
    fun intakeRefused() { intakesRefused.incrementAndGet() }
    fun passStopped() { passesStopped.incrementAndGet() }

    /**
     * Pure: `mayhem_mode` of a TradeEvent, or null for an event older than the field. Fixed fields end at 258, then ix_name
     * (borsh string), then the mark; any value but 0 or 1 is not a mark.
     */
    fun tradeMark(b: ByteArray): Boolean? {
        if (b.size < 262) return null
        var n = 0L
        for (k in 3 downTo 0) n = (n shl 8) or (b[258 + k].toLong() and 0xFF)
        if (n > 64 || b.size <= 262 + n.toInt()) return null
        return mark(b[262 + n.toInt()])
    }

    internal fun mark(v: Byte): Boolean? = when (v.toInt()) { 0 -> false; 1 -> true; else -> null }

    fun line(): String = "mayhemBan9726{bannedCoins=${bannedCoins.get()} known=${marks.size} printsDropped=${printsDropped.get()} " +
        "intakesRefused=${intakesRefused.get()} passesStopped=${passesStopped.get()} rule=the program's own mark on the launch and on every trade; no exceptions}"

    internal fun resetForTest() { marks.clear(); bannedCoins.set(0L); printsDropped.set(0L); intakesRefused.set(0L); passesStopped.set(0L); onBanned = null }
}

/**
 * V5.0.9726 §A_LAUNCH_NOBODY_HAS_TRADED_WAITS_FOR_ITS_FIRST_TRADE — 24 Dec: 493 paired launches in nine minutes, 476 of them
 * never traded (460 from one quote coin). Each took a turn on the fast lane, which starts two coins a second. A launch whose
 * own transaction holds no trade keeps its original heard time and takes its turn once somebody trades it. While the trade
 * stream itself is silent nothing is held back.
 */
object LaunchTraded9726 {
    private const val CAP = 20_000
    private const val STREAM_LIVE_MS = 10_000L
    private val waiting = ConcurrentHashMap<String, Long>()
    private val firstTrades = AtomicLong(0L)
    private val neverTraded = AtomicLong(0L)
    @Volatile private var lastTradeMs = 0L

    // two streams deliver the same launch: only its first copy starts the wait, so a late copy cannot undo a first trade
    private val seen = object : LinkedHashMap<String, Boolean>(1_024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > CAP
    }

    fun launched(mint: String, tradedAtBirth: Boolean, nowMs: Long) {
        if (!tradedAtBirth) com.lifecyclebot.engine.truth.HeardClock9075.let { c ->
            if (c.untradedLaunch9726 == null) { c.untradedLaunch9726 = ::untraded; c.launchExpired9726 = ::expired }
        }
        // Serialize wait publication with the first trade, but keep bulk eviction off the trade monitor.
        while (true) {
            synchronized(seen) {
                if (tradedAtBirth || waiting.size < CAP) {
                    if (seen.put(mint, true) == null && !tradedAtBirth) waiting.putIfAbsent(mint, nowMs)
                    return
                }
                if (seen.containsKey(mint)) return
            }
            synchronized(waiting) {
                if (waiting.size >= CAP) {
                    val keys = waiting.keys.iterator()
                    repeat(CAP / 10) { if (keys.hasNext()) waiting.remove(keys.next()) }
                }
            }
            // Recheck seen after eviction in case a trade arrived during the trim.
        }
    }

    fun traded(mint: String, nowMs: Long) {
        lastTradeMs = nowMs
        synchronized(seen) { seen.putIfAbsent(mint, true) }
        if (waiting.isNotEmpty() && waiting.remove(mint) != null) firstTrades.incrementAndGet()
    }

    /** Is [mint] a launch nobody has traded, on a trade stream that is delivering? */
    fun untraded(mint: String, nowMs: Long): Boolean = waiting.containsKey(mint) && nowMs - lastTradeMs in 0L..STREAM_LIVE_MS

    /** HeardClock9075: the clock ran out on [mint]. */
    fun expired(mint: String) { if (waiting.remove(mint) != null) neverTraded.incrementAndGet() }

    fun line(): String = "untradedLaunches9726{waiting=${waiting.size} tradedLater=${firstTrades.get()} neverTraded=${neverTraded.get()}}"

    internal fun resetForTest() { waiting.clear(); synchronized(seen) { seen.clear() }; firstTrades.set(0L); neverTraded.set(0L); lastTradeMs = 0L }
}
