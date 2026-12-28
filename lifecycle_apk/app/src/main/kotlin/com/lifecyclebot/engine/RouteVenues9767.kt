package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9767 §A_BAD_SIDE_POOL_ENDS_THE_ROUTE_NOT_THE_BUY — phone, 5.0.9763, 28 Dec 01:13: FORK (5aXKxK), approved, its $22,080
 * Raydium pool read 100 % locked 12 s before, was refused at signing because Jupiter's quote went through a $414 pool of a
 * venue whose lock we cannot read, and the ticket was ended. The refusal of that pool stands. The buy now asks once for a
 * route without that venue (Jupiter excludeDexes, the label the quote itself gives the hop); the new route passes every check
 * from the start, and a second refusal for the same venue ends the buy as before.
 */
internal object RouteVenues9767 {
    const val REASON = "BUY_ROUTE_ASKED_WITHOUT_VENUE_9767"
    private const val KEEP_MS = 10L * 60_000L
    private const val PROVEN_LOCK_PCT = 70.0
    private const val EXIT_FLOOR_USD = 500.0
    private val VENUE_ONLY = setOf("LP_UNREADABLE_FOR_POOL", "BUY_ROUTE_LIQUIDITY_BELOW_EXIT_FLOOR_8522")

    private class Avoid(val labels: Set<String>, val untilMs: Long)
    private val avoided = ConcurrentHashMap<String, Avoid>()

    /** pool -> the venue label Jupiter gives it, for the hops that touch [quote]'s token. */
    fun labels(quote: SwapQuote): Map<String, String> {
        val plan = quote.raw.optJSONArray("routePlan") ?: return emptyMap()
        val out = HashMap<String, String>()
        for (i in 0 until plan.length()) {
            val hop = plan.optJSONObject(i)?.optJSONObject("swapInfo") ?: continue
            val pool = hop.optString("ammKey", "")
            if (pool.isBlank()) continue
            // V5.0.9839 (R296): a Dynamic Swap step's venues are its candidateSwaps, never the placeholder key.
            for ((real, label) in BuyRouteSafety8522.hopPools9836(hop, pool).orEmpty()) if (label.isNotBlank()) out[real] = label
        }
        return out
    }

    /** The retryable refusal when [refused] is about one venue of [route] and the coin has another, proven pool; else null. */
    fun retry(mint: String, report: SafetyReport, route: BuyRouteSafety8522.Route, refused: BuyRouteSafety8522.Refused, nowMs: Long): BuyRouteSafety8522.Refused? {
        if (refused.reason !in VENUE_ONLY || route.rfq) return null
        val pool = route.pools.firstOrNull { refused.detail.contains("pool=$it") } ?: return null
        val label = route.venues[pool] ?: return null
        val otherProven = report.lpOwnership8522.takeIf { it.mint == mint }?.pools.orEmpty()
            .any { it.address.isNotBlank() && it.address != pool && !it.isCurve && it.depthUsd >= EXIT_FLOOR_USD && it.lockedPct >= PROVEN_LOCK_PCT }
        if (!otherProven) return null
        val known = avoided[mint]?.takeIf { nowMs < it.untilMs }?.labels.orEmpty()
        if (label in known) return null
        if (avoided.size > 500) avoided.entries.removeIf { nowMs >= it.value.untilMs }
        avoided[mint] = Avoid(known + label, nowMs + KEEP_MS)
        try { PipelineHealthCollector.labelInc(REASON) } catch (_: Throwable) {}
        return BuyRouteSafety8522.Refused(REASON, "without=$label was=${refused.reason} ${refused.detail}", LiquidityOwnership8522.Status.PENDING)
    }

    /** The query part that keeps the avoided venues out of a buy's quote; empty for a sell and for every other coin. */
    fun query(inputMint: String, outputMint: String, nowMs: Long = System.currentTimeMillis()): String {
        if (avoided.isEmpty() || inputMint != JupiterApi.SOL_MINT) return ""
        val a = avoided[outputMint]?.takeIf { nowMs < it.untilMs } ?: return ""
        return "&excludeDexes=" + a.labels.joinToString(",") { java.net.URLEncoder.encode(it, "UTF-8") }
    }

    internal fun resetForTest() = avoided.clear()
}
