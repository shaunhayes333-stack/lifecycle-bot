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
 * forgotten. Three trades are not a record (owner, 1 Dec 02:56: "does that even make sense"), so nothing is refused here:
 * the refusal's lowest price is kept for [WINDOW_MS_9131], and a live buy door reached on that coin at or above it is
 * RECORDED (coin, time, how far above) once per refusal window, so each case can be graded trade by trade from the journal.
 * It becomes a refusal only when that record proves these buys lose.
 */
object RefusalAnchor9131 {
    const val WINDOW_MS_9131 = 10L * 60_000L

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

    /**
     * V5.0.9731 (R011) — 78jVSG (25 Dec): approved at 3.899e-6, refused at the send because the route asked 4.631e-6 (+18.8 %),
     * approved again 40 s later at 4.539e-6 and bought; -24.9 %. This record missed it: a price-band ending was not kept at
     * all. A buy that ended because the price had run UP now keeps the price it was approved at, so the next door reached
     * above it is recorded. Recording only, as the rest of this object: one coin is not a rule.
     */
    fun noteRanAway9731(mint: String, approvedUsd: Double, routeUsd: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !(approvedUsd.isFinite() && approvedUsd > 0.0) || !routeUsd.isFinite() || routeUsd <= approvedUsd) return
        anchors.compute(mint) { _, old -> merge9131(old, approvedUsd, nowMs) }
        noted.incrementAndGet()
        if (anchors.size > 2_000) anchors.entries.removeIf { nowMs - it.value.second > WINDOW_MS_9131 }
    }

    private val observed = java.util.ArrayDeque<String>()
    private val observedKeys = ConcurrentHashMap.newKeySet<String>()

    /**
     * The live buy door (callSite liveBuy.main) reached [mint] at [priceUsd]: when it is at or above the price the coin was
     * refused at inside the window, the case is recorded once per refusal window. Never refuses.
     */
    fun observe9131(mint: String, symbol: String, priceUsd: Double, nowMs: Long, callSite: String) {
        if (callSite != "liveBuy.main") return
        val anchor = anchors[mint] ?: return
        val detail = refusalOf9131(anchor, priceUsd, nowMs) ?: return
        if (!observedKeys.add("$mint|${anchor.second}")) return
        refused.incrementAndGet()
        val line = "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(nowMs))} ${mint.take(8)} ${symbol.take(10)} $detail"
        synchronized(observed) { observed.addLast(line); while (observed.size > 20) observed.removeFirst() }
        if (observedKeys.size > 2_000) observedKeys.clear()
    }

    fun statusLine9131(): String = "refusalAnchor9131{noted=${noted.get()} buyDoorAboveRefusedPrice=${refused.get()} open=${anchors.size} " +
        "last=[${synchronized(observed) { observed.joinToString(" | ") }}] rule=recorded only: a live buy door reached within 10 min of a chase / " +
        "pre-broadcast economics refusal at or above the price refused; graded from the journal before it may ever refuse}"

    internal fun resetForTests9131() { anchors.clear(); noted.set(0L); refused.set(0L); observedKeys.clear(); synchronized(observed) { observed.clear() } }
}
