package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9405 §EVERY_INTAKE_PARK_SAYS_WHICH_AND_FOR_WHOM — owner, 11 Dec 04:02: "fix all identified issues dude". 03:43 report
 * (5.0.9402, 8.6 min): heard -> decision p50 78 s (coins first heard on a launch-tape print: p50 333 s, 2 % inside 5 s);
 * promoteFate9346 — of the heard-nudge promotions 305 ended INTAKE_REFUSED_PRICED and 62 reached the fast lane; the forensic
 * counts INTAKE_PROBATION_ONLY 632 and INTAKE_LIQ_UNREAD_PROBATION_8418 227. CPU was not the bottleneck (cpuSample8815: the
 * heavy jobs a few percent of CPU stacks, 17,021 I/O stacks to 3,581 CPU). The heard coins were PARKED in probation at intake:
 * every park there (the cold pump.fun park under $1,500, the source-brain park under $7,500, the supervisor-pressure park)
 * needs `volumeH1 <= 0`, and a promoted coin's volume is what TradeTape8100 executed in the hour (CurveTruth9352). Which park
 * fired, for which promotion, and whether the coin's own launch record HAD seen executed SOL while its hour volume read 0, was
 * not counted. Each park is now counted by kind and origin, with the launch record's own executed SOL beside it.
 */
object IntakePark9405 {
    private val parks = ConcurrentHashMap<String, AtomicLong>()
    private val launchSolWhileZero = AtomicLong(0L)
    private val parkedTotal = AtomicLong(0L)

    /** Pure: the park that fired. */
    internal fun kind9405(coldPump: Boolean, sourceBrain: Boolean, pressure: Boolean): String = when {
        coldPump -> "COLD_PUMP"
        sourceBrain -> "COLD_OR_SOURCE_BRAIN"
        pressure -> "PRESSURE"
        else -> "OTHER"
    }

    fun note9405(kind: String, source: String, volumeH1: Double, mint: String) {
        parkedTotal.incrementAndGet()
        val origin = source.substringBefore("_89").substringBefore("_93").take(22)
        val k = "$kind@$origin"
        if (parks.size < 64 || parks.containsKey(k)) parks.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
        if (!(volumeH1 > 0.0) && mint.isNotBlank() && (try { com.lifecyclebot.engine.market.LaunchTape7921.executedSol9405(mint) } catch (_: Throwable) { 0.0 }) > 0.0)
            launchSolWhileZero.incrementAndGet()
    }

    /**
     * V5.0.9731 (R019) §A_DUST_POOL_IS_NOT_A_COIN_WE_COULD_NOT_READ — phone, 25 Dec (5.0.9729): "parked=1893" was read as 1,893 first
     * looks lost. 1,592 of them were refused on a liquidity that WAS read and is a few dollars; 299 had none. Both went under
     * one name, and a coin was counted again at every scan. Looks and distinct coins are now counted apart.
     */
    private val unreadLooks9731 = AtomicLong(0L)
    private val dustLooks9731 = AtomicLong(0L)
    private val unreadCoins9731 = ConcurrentHashMap.newKeySet<Int>()
    private val dustCoins9731 = ConcurrentHashMap.newKeySet<Int>()
    private const val COINS_KEPT_9731 = 20_000
    fun noteLiquidity9731(mint: String, unread: Boolean) {
        (if (unread) unreadLooks9731 else dustLooks9731).incrementAndGet()
        val coins = if (unread) unreadCoins9731 else dustCoins9731
        if (mint.isNotBlank() && coins.size < COINS_KEPT_9731) coins.add(mint.hashCode())
    }
    internal fun resetForTest9731() { unreadLooks9731.set(0L); dustLooks9731.set(0L); unreadCoins9731.clear(); dustCoins9731.clear() }

    fun line9405(): String = "intakePark9405{parked=${parkedTotal.get()} launchRecordTradedWhileHourVolumeZero=${launchSolWhileZero.get()} " +
        "liquidity9731{unreadCoins=${unreadCoins9731.size} unreadLooks=${unreadLooks9731.get()} dustCoins=${dustCoins9731.size} dustLooks=${dustLooks9731.get()}} " +
        parks.entries.sortedByDescending { it.value.get() }.take(16).joinToString(" ") { "${it.key}=${it.value.get()}" } + "}"
}
