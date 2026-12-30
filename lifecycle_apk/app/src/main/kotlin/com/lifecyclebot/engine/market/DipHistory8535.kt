package com.lifecyclebot.engine.market

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8535 §P0-10 — DIP_HUNTER's history state.
 *
 * The hunter admitted a coin on the sweep row's 1 h / 24 h drawdown, the bridge then scored it on the bot's OWN price
 * history, falling back to `high = max(price, history.high ?: price)`: with no observed high the dip depth was 0 % by
 * construction and DipHunterAI refused NOT_A_DIP (8529: NATIVE_PRICE_HISTORY_UNOBSERVED 735, 0 allows). Unknown is not a
 * 0 % dip. The lane now has three states:
 *  - OBSERVED_HIGH: the bot's own tape holds a high above the price (V5.0.9893: at any point count; at the price, four
 *    points) — the native read as designed;
 *  - ROW_REFERENCE: no observed high yet, but the hunter's dated row implies a prior price (the price before its known
 *    1 h / 24 h drawdown): a lower-bound prior high with provenance, used with the bot's own bounce witness;
 *  - WAIT: no high above the price and no reference, with fewer than four points — a history-hydration state (the bridge asks for
 *    the history and publishes WAIT_FOR_DIP_HISTORY_8535), not a market judgement.
 */
object DipHistory8535 {

    enum class State { OBSERVED_HIGH, ROW_REFERENCE, WAIT }

    data class RowRef(val priceUsd: Double, val h1Pct: Double, val h24Pct: Double, val atMs: Long, val venue: String)

    const val WAIT_REASON = "WAIT_FOR_DIP_HISTORY_8535"
    /** The native bounce witness (NativeHistory8521.bounce8521) needs this many observed points. */
    const val MIN_BOUNCE_POINTS = 4
    private const val REF_TTL_MS = 30L * 60_000L
    private const val MAX_REFS = 4_096
    private val refs = ConcurrentHashMap<String, RowRef>()

    fun noteRow(mint: String, priceUsd: Double, h1Pct: Double, h24Pct: Double, atMs: Long, venue: String) {
        if (mint.isBlank() || atMs <= 0L || !priceUsd.isFinite() || priceUsd <= 0.0) return
        if (refs.size >= MAX_REFS && !refs.containsKey(mint)) {
            refs.entries.removeIf { atMs - it.value.atMs > REF_TTL_MS }
            if (refs.size >= MAX_REFS) return
        }
        val next = RowRef(priceUsd, h1Pct, h24Pct, atMs, venue)
        refs.compute(mint) { _, prior ->
            if (prior == null || (atMs >= prior.atMs && next != prior)) next else prior
        }
    }

    fun ref(mint: String, nowMs: Long): RowRef? = refs[mint]?.takeIf { nowMs - it.atMs in 0L..REF_TTL_MS }

    /**
     * Pure: the prior price the row implies — the row price before its larger known drawdown (1 h or 24 h). Null when the
     * row shows no drawdown, or the implied prior is not above [price] (nothing to reclaim from).
     */
    fun referenceHigh(ref: RowRef?, price: Double): Double? {
        if (ref == null || !price.isFinite() || price <= 0.0) return null
        val implied = listOf(ref.h24Pct, ref.h1Pct)
            .filter { it.isFinite() && it < 0.0 && it > -100.0 }
            .map { ref.priceUsd / (1.0 + it / 100.0) }
        val high = implied.maxOrNull() ?: return null
        return high.takeIf { it.isFinite() && it > price }
    }

    /**
     * Pure: which read the lane gets.
     *
     * V5.0.9893 §THE_DEPTH_DOES_NOT_WAIT_FOR_THE_BOUNCE (R905). Before: fewer than four bounce points was WAIT whatever was
     * known, so a coin whose own tape already held a high above the price, or whose dated row named its drawdown, waited for
     * history it already had and was never read (29 Dec 04:46 report: DIP_HUNTER 1 coin seen, 0 qualified). The four points
     * are the bounce witness's (NativeHistory8521.bounce8521), and DipHunterAI already refuses NO_BOUNCE_CONFIRMATION without
     * it, naming the depth. So the depth is read as soon as it is known: an observed high above the price, or the row's dated
     * drawdown. Only with neither, and fewer than four points, is it WAIT: a high equal to the price on a few prints says
     * nothing about the drawdown.
     */
    fun stateOf(observedHigh: Double?, bouncePoints: Int, ref: RowRef?, price: Double): State = when {
        observedHigh != null && observedHigh.isFinite() && observedHigh > price && price > 0.0 -> State.OBSERVED_HIGH
        ref != null && ref.atMs > 0L && ref.venue.isNotBlank() && referenceHigh(ref, price) != null -> State.ROW_REFERENCE
        // Four points necessarily produce a local maximum: at that maximum the coin is not in a dip (NOT_A_DIP is a read).
        bouncePoints >= MIN_BOUNCE_POINTS && observedHigh != null && observedHigh.isFinite() && observedHigh > 0.0 -> State.OBSERVED_HIGH
        else -> State.WAIT
    }

    /** The entry door may use only the very row that the elected native dip read.
     * Any larger independent candle peak still enters the falling-knife test. */
    internal fun entryHigh(mint: String, price: Double, candleHigh: Double, evaluatedAt: Long,
                           witness: RowRef?, now: Long): Double {
        val local = maxOf(candleHigh, price)
        if (witness == null || now - evaluatedAt !in 0L..5_000L || witness.atMs > evaluatedAt ||
            witness !== ref(mint, now)) return local
        return maxOf(local, referenceHigh(witness, price) ?: local)
    }

    internal fun clearForTests() = refs.clear()
}
