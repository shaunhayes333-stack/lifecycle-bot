package com.lifecyclebot.engine.truth

/**
 * V5.0.8546 §WHO_IS_BUYING — order flow from the coin's own executed swaps (TradeTape8100: PumpPortal / Helius / pool
 * prints, one venue, never price-only marks) plus the tracked proven wallets (SmartMoneyFeed6394, written by the copy
 * engine for every tracked-wallet buy). The old lane rules read price / cap / age snapshots; these read the buyers.
 *
 * Nothing is inferred: a coin with too few executed prints has no flow read ([Flow8546.known] false) and no family that
 * needs flow can fire on it.
 */
object FlowRead8546 {
    private const val MIN_PRINTS_8546 = 6

    data class Flow8546(
        val known: Boolean,
        val buys2m: Int, val sells2m: Int, val buySol2m: Double, val sellSol2m: Double,
        val buys5m: Int, val sells5m: Int, val buySol5m: Double, val sellSol5m: Double,
        /** Mean buy size (SOL) in the last 2 minutes over the 3 before them; NaN without both. */
        val buySizeTrend: Double,
        /** Sells were >= 35 % of the 2-minute SOL and the 2-minute low held above the prior 3-minute low (absorbed). */
        val absorbing: Boolean,
        /** Distinct tracked proven wallets that bought in the last 5 minutes. */
        val smartWallets5m: Int,
    ) {
        val netSol2m: Double get() = buySol2m - sellSol2m
        val buyShareSol2m: Double get() = if (buySol2m + sellSol2m > 0.0) buySol2m / (buySol2m + sellSol2m) else Double.NaN
        val netSol5m: Double get() = buySol5m - sellSol5m
    }

    private val UNKNOWN_8546 = Flow8546(false, 0, 0, 0.0, 0.0, 0, 0, 0.0, 0.0, Double.NaN, false, 0)

    /** Pure: the flow read of [prints] (oldest first) at [nowMs], with [smartWallets] already counted. */
    fun of8546(prints: List<TradeTape8100.Print8128>, nowMs: Long, smartWallets: Int = 0): Flow8546 {
        var buys2 = 0; var sells2 = 0; var buys5 = 0; var sells5 = 0; var buysPrior = 0
        var bought2 = 0.0; var sold2 = 0.0; var bought5 = 0.0; var sold5 = 0.0; var boughtPrior = 0.0
        var low2 = Double.POSITIVE_INFINITY; var lowPrior = Double.POSITIVE_INFINITY
        var hasLow2 = false; var hasLowPrior = false
        // V5.0.9333: aggregate the same snapshot without retaining filtered copies or boxed buy amounts.
        // Keep each window's sums in source order: adding the two window totals would change rounding.
        for (print in prints) {
            if (print.priceOnly || !print.sol.isFinite() || print.sol <= 0.0) continue
            val ageMs = nowMs - print.atMs
            if (ageMs !in 0L..300_000L) continue
            if (print.isBuy) {
                buys5++; bought5 += print.sol
            } else {
                sells5++; sold5 += print.sol
            }
            if (ageMs <= 120_000L) {
                if (print.isBuy) {
                    buys2++; bought2 += print.sol
                } else {
                    sells2++; sold2 += print.sol
                }
                if (print.priceSol > 0.0) {
                    hasLow2 = true
                    if (print.priceSol < low2) low2 = print.priceSol
                }
            } else {
                if (print.isBuy) {
                    buysPrior++; boughtPrior += print.sol
                }
                if (print.priceSol > 0.0) {
                    hasLowPrior = true
                    if (print.priceSol < lowPrior) lowPrior = print.priceSol
                }
            }
        }
        if (buys5 + sells5 < MIN_PRINTS_8546) return UNKNOWN_8546.copy(smartWallets5m = smartWallets)
        val trend = if (buys2 > 0 && buysPrior > 0) (bought2 / buys2) / (boughtPrior / buysPrior) else Double.NaN
        val absorbing = bought2 + sold2 > 0.0 && sold2 / (bought2 + sold2) >= 0.35 && hasLow2 && hasLowPrior && low2 > lowPrior
        return Flow8546(true, buys2, sells2, bought2, sold2, buys5, sells5, bought5, sold5,
            trend, absorbing, smartWallets)
    }

    /** [mint]'s flow now (tape + tracked wallets). */
    fun read8546(mint: String, nowMs: Long = System.currentTimeMillis()): Flow8546 {
        val prints = try { TradeTape8100.prints8128(mint, nowMs, 300_000L) } catch (_: Throwable) { emptyList() }
        // V5.0.8756 — the wallets with a graded follower record (SmartMoney8756), not every whale CopyTradeEngine saw
        val smart = try { SmartMoney8756.provenBuyers8756(mint, 300_000L, nowMs) } catch (_: Throwable) { 0 }
        return of8546(prints, nowMs, smart)
    }
}
