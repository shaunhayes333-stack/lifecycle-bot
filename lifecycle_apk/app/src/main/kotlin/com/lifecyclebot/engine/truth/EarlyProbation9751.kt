package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9751 §AN_EARLY_LAUNCH_IS_WATCHED_UNTIL_REAL_MONEY_COMES (R233) — owner, 27 Dec: "they can go to probation and be watched.
 * we dont use the relook or probation lane features enough.", "just probate early launches until they show a quality trigger".
 * A LIVE pump.fun launch under an hour old whose own tape does not yet hold the trigger (ChartDirection9607.earlyWait9751) leaves
 * the watchlist for the existing probation lane. No timer, second scanner or price tick brings it back: the trade that completes
 * the trigger does, through ChartTurn9727, as one ordinary full re-look with every gate standing. At an hour old the coin is
 * released to probation's ordinary rules. Paper never holds here.
 */
object EarlyProbation9751 {
    private const val HOUR_MS = 3_600_000L
    private const val CAP = 2_048
    private val bornAt = ConcurrentHashMap<String, Long>()
    private val held = AtomicLong()
    private val came = AtomicLong()
    private val spared = AtomicLong()

    /** The pass moved [mint], born [bornAtMs], to probation to wait for its trigger. */
    fun hold(mint: String, bornAtMs: Long, nowMs: Long) {
        if (mint.isBlank() || bornAtMs <= 0L) return
        if (bornAt.size >= CAP) bornAt.entries.removeIf { nowMs - it.value !in 0L..HOUR_MS }
        if (bornAt.size >= CAP) bornAt.entries.minByOrNull { it.value }?.let { bornAt.remove(it.key, it.value) }
        if (bornAt.put(mint, bornAtMs) == null) held.incrementAndGet()
    }

    /** Is [mint] still held? One map lookup for any other coin. The answer lapses at an hour old or when its money came. */
    fun holds(mint: String, nowMs: Long, came9751: (String, Long) -> Boolean = ChartDirection9607::moneyCame9751): Boolean {
        if (com.lifecyclebot.engine.RuntimeModeAuthority.isLive() && ShortObservation9884.holds(mint, nowMs)) return true
        val born = bornAt[mint] ?: return false
        if (nowMs - born in 0L..HOUR_MS && !came9751(mint, nowMs)) return true
        if (bornAt.remove(mint, born) && nowMs - born in 0L..HOUR_MS) came.incrementAndGet()
        return false
    }

    /** Was [mint] parked here? True also for a row a full probation lane pushed out: its trigger still brings it back. */
    fun parked(mint: String): Boolean = bornAt.containsKey(mint) || ShortObservation9884.parked(mint, System.currentTimeMillis())

    /** A pass, promotion or armed call that a held coin did not need. */
    fun spare() { spared.incrementAndGet() }

    fun line(): String = "early (9751): a LIVE pump.fun launch waits in probation until ${ChartDirection9607.OUTSIDE_SOL_9751} SOL more is bought than sold after its opener's first " +
        "${ChartDirection9607.OPENER_MS_9751 / 1000} s: waitingNow=${bornAt.size} held=${held.get()} moneyCame=${came.get()} callsSpared=${spared.get()}"

    internal fun resetForTest() { bornAt.clear(); held.set(0L); came.set(0L); spared.set(0L) }
}
