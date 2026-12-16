package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9514 §PARKED_COINS_SEE_THEIR_PRINTS. 22:01 capture: coins first heard by a live print waited p50 141.6 s for a first
 * lane decision (heardToDecision9075 PRINT, within 5 s 12 %). A print-first coin has no witnessed create, so intake parks
 * it in probation, and the probation row is created at price 0. Its only price writer is TokenFacts for a coin that has a
 * TokenState, which a parked coin does not, so the existing +5 % PRICE_UP promotion could never fire: the coin left only
 * at the 90 s timeout, a second scanner or its 20th print. Each witnessed print (TradeTape8100, the same signed print every
 * launch reader takes) now prices that coin's probation row in USD; the first one is its baseline. The +5 % rule, its 30 s
 * minimum, the 15 s freshness test and every gate after promotion are unchanged.
 */
object ProbationPrice9514 {
    private val fed = AtomicLong()
    private val accepted = AtomicLong()

    /** Pure: a print's USD price from its SOL price; NaN when either is unread. */
    fun usd9514(priceSol: Double, solUsd: Double): Double =
        if (!priceSol.isFinite() || priceSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) Double.NaN else priceSol * solUsd

    /** TradeTape8100, on a published witnessed print. */
    fun onPrint9514(mint: String, eventMs: Long, priceSol: Double) {
        if (!com.lifecyclebot.engine.GlobalTradeRegistry.isInProbation(mint)) return
        val usd = usd9514(priceSol, try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { Double.NaN })
        if (usd.isNaN()) return
        fed.incrementAndGet()
        if (com.lifecyclebot.engine.GlobalTradeRegistry.updateProbationPrice(mint, usd, eventMs)) accepted.incrementAndGet()
    }

    fun line9514(): String = "probationPrintPrice9514{fed=${fed.get()} accepted=${accepted.get()}}"
}
