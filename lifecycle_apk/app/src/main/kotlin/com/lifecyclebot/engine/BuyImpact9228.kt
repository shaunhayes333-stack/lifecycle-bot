package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9228 §THE_BUY_GUARD_READS_THE_QUOTE_S_OWN_PRICE — owner, 3 Dec: "it just ignores buy decisions"; 22:33 "keep going".
 * 21:33 report (5.0.9224): 11 MOONSHOT tickets, 1 bought; 8 ended BUY_TERMINAL_ROUTE_FAIL:QUOTE_REJECTED "Price impact too
 * high" at SecurityGuard's 3 % cap: BOPZOP $58k (pool $21.4k) 3.48 / 3.48 / 3.51 / 5.90 %, DevedDeus $54k 5.61 %, MEOWNERO
 * $107k (pool $21.2k) 7.22 / 7.97 %, STONKINU $319k 7.14 %. The tickets were 0.044-0.05 SOL at SOL $65 (about $3): a $3 buy
 * moves a $21k constant-product pool about 0.03 %. Jupiter's price impact is its quoted price against its own reference
 * price (docs.jup.ag "Price Impact Calculation": a 10 USDC reference quote per listed token), so on a coin that is moving
 * it carries the move since that reference, not the order's size. BOPZOP's same-size buy passed minutes later.
 * The pre-broadcast recheck already answers that field with the quote's own amounts (SizingQuoteRecheck8153
 * .impactContradicted8986, 5.0.8986); the 3 % guard in front of it did not. Now, for a LIVE buy only: when the field is over
 * the cap and the quote's own execution price (lamports in / tokens out, at the fresh SOL price) is no more than the same
 * 3 % above the price the ticket was sealed on, the field is contradicted and the guard reads the rest of the quote as
 * usual (zero output and every other arm). A quote priced more than 3 % over the sealed price, or with no sealed price or
 * no readable amounts, is refused exactly as before; the decision band (DecisionWindow9145), the pre-broadcast economics
 * and the continuity check all still bind after it. Sells are unchanged.
 */
object BuyImpact9228 {
    private val answered = ConcurrentHashMap<String, AtomicLong>()
    private val stood = AtomicLong(0L)

    /** Pure: does the quote's own price ([execPxUsd]) contradict an impact field [impactPct] over [capPct], against [sealPxUsd]? */
    fun answered9228(impactPct: Double, capPct: Double, sealPxUsd: Double, execPxUsd: Double): Boolean =
        impactPct.isFinite() && impactPct > capPct &&
            SizingQuoteRecheck8153.impactContradicted8986(sealPxUsd, execPxUsd, capPct)

    /** Executor's buy quote guards: the quote SecurityGuard should judge (its impact field answered, or the quote itself). */
    fun forGuard9228(ts: com.lifecyclebot.data.TokenState, quote: com.lifecyclebot.network.SwapQuote,
                     intent: ExecutableOpenGate.ExecutionIntent?): com.lifecyclebot.network.SwapQuote {
        val cap = SecurityGuard.MAX_PRICE_IMPACT_PCT
        if (!(quote.priceImpactPct.isFinite() && quote.priceImpactPct > cap) || intent == null) return quote
        val seal = try { com.lifecyclebot.engine.truth.EntryEconomics8329.approvedPrice9067(intent) } catch (_: Throwable) { null } ?: Double.NaN
        val px = try {
            SizingQuoteRecheck8153.executionQuotePrice8513(quote.inAmount, quote.outAmount, ts.tokenMap.decimals,
                WalletManager.freshSolPrice8163(), Double.NaN)
        } catch (_: Throwable) { Double.NaN }
        if (!answered9228(quote.priceImpactPct, cap, seal, px)) { stood.incrementAndGet(); return quote }
        val band = when { quote.priceImpactPct <= 5.0 -> "3-5"; quote.priceImpactPct <= 10.0 -> "5-10"; else -> "10+" }
        answered.computeIfAbsent(band) { AtomicLong(0L) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("BUY_IMPACT_FIELD_ANSWERED_BY_QUOTE_PRICE_9228") } catch (_: Throwable) {}
        return quote.copy(priceImpactPct = 0.0)
    }

    /** SizingQuoteRecheck8153.statusLine8153. */
    fun line9228(): String =
        "buyImpact9228[answeredByQuotePrice{${answered.entries.sortedBy { it.key }.joinToString(",") { "${it.key}%=${it.value.get()}" }.ifBlank { "-" }}} " +
            "stood=${stood.get()} rule=a LIVE buy quote over the ${SecurityGuard.MAX_PRICE_IMPACT_PCT}% impact field passes the guard when its own " +
            "execution price is within ${SecurityGuard.MAX_PRICE_IMPACT_PCT}% of the sealed decision price]"
}
