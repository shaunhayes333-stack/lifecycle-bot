package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9131 §A_REFUSED_ENTRY_IS_NOT_BOUGHT_HIGHER — owner, 1 Dec 02:39: "focus on actual trade performance because its
 * losing money". Journal 1 Dec 01:24-02:31 (5.0.9128): three of the twelve closed buys had been refused minutes earlier, on
 * the same coin, because the entry had already run past its edge, and were then bought higher by a later ticket:
 *  - fuck (4tE4fQb2): EXPRESS refused ENTRY_CHASE_CONSUMED_8329 at 01:34:15, 01:34:51 and 01:35:10 (move 6.6 %, 9.3 %,
 *    12.5 % past its decision); bought 01:36:08 at +11.65 % over the first decision; closed -2.27 %.
 *  - MUTTS (3giek4YM): MOONSHOT refused PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153 at 01:33:34; bought 01:36:08 at
 *    +7.17 % over its decision; closed -12.14 %.
 *  - INFINITE (daKZvBEv): MOONSHOT refused PRE_BROADCAST_NET_EV_NONPOSITIVE_8153 at 01:36:55; SHITCOIN bought it at 01:36:59;
 *    closed -11.35 %.
 * The lease backoff that follows a failed buy binds only the lane that failed (ExecutionAttemptLease: lastProcessor), and
 * once it ends a new ticket is decided "from scratch on a fresh read" (8545), so the price the refusal judged too late was
 * forgotten. The refusal's price is now kept: for [WINDOW_MS_9131] after a chase or pre-broadcast economics refusal, a live
 * buy of that coin by any lane must be below the lowest price it was refused at. A coin that comes back under it is bought
 * as before; one still above it is the move the refusal already priced out.
 */
object RefusalAnchor9131 {
    const val WINDOW_MS_9131 = 10L * 60_000L
    const val REASON_9131 = "PRICE_NOT_BELOW_REFUSED_ENTRY_9131"

    /** (lowest refused price USD, time of the latest refusal) per mint. */
    private val anchors = ConcurrentHashMap<String, Pair<Double, Long>>()
    private val noted = AtomicLong(0L)
    private val refused = AtomicLong(0L)

    /** Pure: does a buy that ended on [reason] say the entry price was already too late? */
    internal fun anchors9131(reason: String): Boolean =
        reason.contains(EntryEconomics8329.CHASE_CONSUMED_8329) || reason.contains("PRE_BROADCAST_ECONOMICS")

    /** Pure: the kept anchor after a refusal at [priceUsd] ([nowMs]) given the [old] one: the lower price, the later time. */
    internal fun merge9131(old: Pair<Double, Long>?, priceUsd: Double, nowMs: Long): Pair<Double, Long> =
        if (old == null || nowMs - old.second !in 0L..WINDOW_MS_9131) priceUsd to nowMs
        else minOf(old.first, priceUsd) to maxOf(old.second, nowMs)

    /** Pure: the refusal detail for a buy at [priceUsd] against [anchor], or null. */
    internal fun refusalOf9131(anchor: Pair<Double, Long>?, priceUsd: Double, nowMs: Long): String? {
        if (anchor == null || nowMs - anchor.second !in 0L..WINDOW_MS_9131) return null
        if (!(priceUsd.isFinite() && priceUsd > 0.0) || priceUsd < anchor.first) return null
        val pct = (priceUsd / anchor.first - 1.0) * 100.0
        return "price=${"%.3g".format(java.util.Locale.US, priceUsd)} is ${"%+.1f".format(java.util.Locale.US, pct)}% vs the price refused " +
            "${(nowMs - anchor.second) / 1000L}s ago (${"%.3g".format(java.util.Locale.US, anchor.first)})"
    }

    /** A live buy of [mint] ended on [reason] while the coin was priced [priceUsd]. */
    fun note9131(mint: String, reason: String, priceUsd: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !anchors9131(reason) || !(priceUsd.isFinite() && priceUsd > 0.0)) return
        anchors.compute(mint) { _, old -> merge9131(old, priceUsd, nowMs) }
        noted.incrementAndGet()
        if (anchors.size > 2_000) anchors.entries.removeIf { nowMs - it.value.second > WINDOW_MS_9131 }
    }

    /** The buy door: the refusal detail when [mint] at [priceUsd] is not below the price it was refused at, else null. */
    fun refusal9131(mint: String, priceUsd: Double, nowMs: Long = System.currentTimeMillis()): String? {
        val r = refusalOf9131(anchors[mint], priceUsd, nowMs) ?: return null
        refused.incrementAndGet()
        return r
    }

    fun statusLine9131(): String = "refusalAnchor9131{noted=${noted.get()} refused=${refused.get()} open=${anchors.size} " +
        "rule=for 10 min after a chase or pre-broadcast economics refusal, a coin is bought live only below the lowest price it was refused at}"

    internal fun resetForTests9131() { anchors.clear(); noted.set(0L); refused.set(0L) }
}
