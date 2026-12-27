package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.RuntimeModeAuthority
import com.lifecyclebot.network.PumpCurveKeys7269
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9764 §A_FLAT_COIN_GIVES_UP_ITS_SEAT (R239) — owner, 27 Dec: "the watchlist needs to be bigger obviously same as probation.
 * shit coins flat etc get dropped faster". Phone, 5.0.9756: the full list turned 956 coins away and dropped 57, because a seat was
 * protected for being new, recently looked at or waiting on data, however dead the coin; and probation put a coin back on the
 * list when 90 s ran out. A LIVE pump.fun curve coin is judged here on its own trades alone: QUIET with none for [QUIET_MS],
 * FLAT when they stayed inside [RANGE] for [WINDOW_MS], DEAD after [DEAD_MS] of silence. QUIET and FLAT go to probation, where
 * the coin's next move wakes it (R238); DEAD leaves probation too. Unread is never flat: a coin with no trade of its own on the
 * tape, a graduated coin, or a feed that is itself silent gets no answer.
 */
object FlatSeat9764 {
    internal const val QUIET_MS = 90_000L
    internal const val WINDOW_MS = 180_000L
    internal const val RANGE = 0.03
    internal const val DEAD_MS = 30 * 60_000L
    internal const val SEAT_MS = 60_000L
    /** Trades of any coin must have been heard this recently, or silence says nothing about this one. */
    internal const val FEED_MS = 15_000L

    @Volatile private var heardAt = 0L
    /** The current unbroken stretch of hearing trades; a coin's silence counts only inside it. */
    @Volatile private var heardFrom = 0L
    private val given = AtomicLong(0L)
    private val held = AtomicLong(0L)
    private val dead = AtomicLong(0L)

    /** Every executed print of every coin passes here (ChartTurn9727.onTrade). */
    fun heard(nowMs: Long) {
        if (nowMs - heardAt !in 0L..FEED_MS) heardFrom = nowMs
        heardAt = nowMs
    }

    /** Why [mint], on the list or parked since [sinceMs], is not worth a seat now; null when it moves or cannot be read. */
    fun of(mint: String, sinceMs: Long, nowMs: Long, live: Boolean = RuntimeModeAuthority.isLive()): String? {
        if (!live || nowMs - sinceMs < SEAT_MS || nowMs - heardAt !in 0L..FEED_MS) return null
        if (!PumpCurveKeys7269.isPumpMint8658(mint) || PumpCurveKeys7269.graduatedAtMs8546(mint) != null) return null
        return TradeTape8100.onTape9737(mint) { judge(it, nowMs, maxOf(heardFrom, sinceMs)) }
    }

    /** Pure on the tape: executed prints only, newest first. [listeningFrom]: silence before it was not heard. */
    internal fun judge(q: TradeTape8100.TapeBuf9652, nowMs: Long, listeningFrom: Long): String? {
        var last = 0L; var n = 0; var first = 0L; var hi = 0.0; var lo = Double.MAX_VALUE; var older = false
        for (i in q.size - 1 downTo 0) {
            if (q.isPriceOnlyAt(i)) continue
            val at = q.atMsAt(i)
            if (at > nowMs) continue
            if (last == 0L) last = at
            if (nowMs - at > WINDOW_MS) { older = true; break }
            val px = q.priceSolAt(i)
            if (!px.isFinite() || px <= 0.0) continue
            n++; first = at; if (px > hi) hi = px; if (px < lo) lo = px
        }
        if (last == 0L) return null
        val silent = nowMs - maxOf(last, listeningFrom)
        if (silent >= DEAD_MS) return "DEAD_9764"
        if (silent >= QUIET_MS) return "QUIET_9764"
        return if (older && n >= 3 && last - first >= WINDOW_MS / 2 && hi / lo - 1.0 < RANGE) "FLAT_9764" else null
    }

    fun gaveSeat() { given.incrementAndGet() }
    fun stayedParked() { held.incrementAndGet() }
    fun droppedDead() { dead.incrementAndGet() }

    fun line(): String = "flatSeat9764{gaveUpSeat=${given.get()} timerPromotionsRefused=${held.get()} deadDropped=${dead.get()} rule=a LIVE pump.fun curve coin " +
        "with no trade for ${QUIET_MS / 1000} s, or inside ${(RANGE * 100).toInt()} % for ${WINDOW_MS / 60_000} min, waits in probation for its next move; no trade for ${DEAD_MS / 60_000} min drops it}"

    internal fun resetForTest() { heardAt = 0L; heardFrom = 0L; given.set(0L); held.set(0L); dead.set(0L) }
}
