package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.BuyImpact9228
import com.lifecyclebot.engine.DecisionWindow9145
import com.lifecyclebot.engine.SecurityGuard
import com.lifecyclebot.network.SwapQuote
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9189 §A_PAPER_TRADE_FILLS_AT_ITS_QUOTE — owner, 2 Dec 15:07: "all buys and sells need to land at the prices they are
 * quoted at ... live and paper". Live sends on a fresh Jupiter quote with its minimum-out from that quote (buys capped at
 * 200 bps, the 2 % decision band; normal sells 350-500 bps; automatic emergency exits up to the 7807 cap). Paper filled at
 * the decision mark moved by a pool-impact model (buys) or a measured latency drift plus that model (sells), so a coin whose
 * route paid far less than its mark booked the mark. A paper buy and a paper sell now fill at a real Jupiter quote for their
 * exact size, asked when they execute: the price a send at that moment would get. Without an answer (no route, the quote
 * timed out) they fall back to the model as before, counted, so the report shows how often paper was quote-priced.
 *
 * V5.0.9197 — 2 Dec 17:57 (5.0.9194, PAPER, network DEGRADED: jupiter 73 % transport): 31 quoted, 59 model fallbacks. A live
 * buy with no quote is never sent, so a paper buy with no quote is not bought (PAPER_NO_QUOTE_9197). A sell keeps the model
 * fallback: a live exit retries until it lands, and a paper position must not be held forever by a quote outage.
 */
object PaperQuote9189 {
    const val NO_QUOTE_9197 = "PAPER_NO_QUOTE_9197"
    internal const val QUOTE_INVALID_9545 = "PAPER_QUOTE_INVALID_9545"
    const val BUY_IMPACT_9545 = "PAPER_BUY_IMPACT_OVER_CAP_9545"
    internal const val BUY_DECISION_9545 = "PAPER_BUY_QUOTE_OUTSIDE_DECISION_9545"
    private val buyRefused9197 = AtomicLong(0L)
    private const val SOL_MINT_9189 = "So11111111111111111111111111111111111111112"
    internal const val BUY_SLIP_BPS_9189 = 200
    internal const val SELL_SLIP_BPS_9189 = 500
    internal const val MAX_QUOTE_AGE_MS_9545 = 10_000L
    private val quoted = AtomicLong(0L)
    private val fallback = AtomicLong(0L)
    private val admissionRefused9545 = AtomicLong(0L)

    enum class Side9545 { BUY, SELL }

    /**
     * V5.0.9545 — immutable paper execution receipt.  The old API returned a
     * Double and discarded the exact raw request, Jupiter's raw answer,
     * identity, impact, route and clock.  That let an 88.32% impact quote seal
     * a paper entry at roughly 9.9x the decision price while reporting only a
     * plausible-looking USD price to the caller.
     */
    data class Receipt9545(
        val side: Side9545,
        val priceUsd: Double,
        val requestedRaw: Long,
        val inAmountRaw: Long,
        val outAmountRaw: Long,
        val decimals: Int,
        val impactPct: Double,
        val receivedAtMs: Long,
        val inputMint: String,
        val outputMint: String,
        val router: String,
        val isRfqRoute: Boolean,
    )

    private fun jupiter(): com.lifecyclebot.network.JupiterApi? = try {
        val ctx = com.lifecyclebot.engine.BotService.instance?.applicationContext
        val key = try { if (ctx != null) com.lifecyclebot.data.ConfigStore.load(ctx).jupiterApiKey else "" } catch (_: Throwable) { "" }
        com.lifecyclebot.network.JupiterApi(key)
    } catch (_: Throwable) { null }

    /** Pure: the USD price per token of selling [qtyRaw] (with [decimals]) for [outLamports]. */
    internal fun sellPx9189(qtyRaw: Long, decimals: Int?, outLamports: Long, solUsd: Double): Double {
        if (decimals == null || decimals !in 0..18 || qtyRaw <= 0L || outLamports <= 0L || !(solUsd > 0.0)) return Double.NaN
        val ui = qtyRaw.toDouble() / Math.pow(10.0, decimals.toDouble())
        return if (ui > 0.0) outLamports / 1e9 * solUsd / ui else Double.NaN
    }

    /** Pure receipt conversion used by the runtime and exact quote fixtures. */
    internal fun receipt9545(
        side: Side9545,
        mint: String,
        requestedRaw: Long,
        decimals: Int?,
        solUsd: Double,
        quote: SwapQuote,
        nowMs: Long,
    ): Receipt9545? {
        if (mint.isBlank() || requestedRaw <= 0L || decimals == null || decimals !in 0..18 || !(solUsd > 0.0)) return null
        if (quote.inAmount != requestedRaw || quote.outAmount <= 0L) return null
        if (nowMs - quote.receivedAtMs8521 !in 0L..MAX_QUOTE_AGE_MS_9545) return null
        val expectedInput = if (side == Side9545.BUY) SOL_MINT_9189 else mint
        val expectedOutput = if (side == Side9545.BUY) mint else SOL_MINT_9189
        if (quote.inputMint != expectedInput || quote.outputMint != expectedOutput) return null
        val px = if (side == Side9545.BUY) {
            EntryEconomics8329.quotePxUsd8329(requestedRaw / 1e9, quote.outAmount, decimals, solUsd)
        } else {
            sellPx9189(requestedRaw, decimals, quote.outAmount, solUsd)
        }
        if (!px.isFinite() || px <= 0.0) return null
        return Receipt9545(
            side = side, priceUsd = px, requestedRaw = requestedRaw,
            inAmountRaw = quote.inAmount, outAmountRaw = quote.outAmount,
            decimals = decimals, impactPct = quote.priceImpactPct,
            receivedAtMs = quote.receivedAtMs8521,
            inputMint = quote.inputMint, outputMint = quote.outputMint,
            router = quote.router, isRfqRoute = quote.isRfqRoute,
        )
    }

    /** Pure paper-buy admission using the same impact answer and decision window as LIVE. */
    internal fun buyRefusal9545(receipt: Receipt9545, createdAtMs: Long, decisionPriceUsd: Double, nowMs: Long): String? {
        if (receipt.side != Side9545.BUY || receipt.requestedRaw != receipt.inAmountRaw) return QUOTE_INVALID_9545
        val impactAnswered = BuyImpact9228.answered9228(
            receipt.impactPct, SecurityGuard.MAX_PRICE_IMPACT_PCT, decisionPriceUsd, receipt.priceUsd,
        )
        if (receipt.impactPct.isFinite() && receipt.impactPct > SecurityGuard.MAX_PRICE_IMPACT_PCT && !impactAnswered) {
            return BUY_IMPACT_9545
        }
        val impactForBand = if (impactAnswered) 0.0 else receipt.impactPct
        return DecisionWindow9145.refusal9145(createdAtMs, nowMs, receipt.priceUsd, decisionPriceUsd, impactForBand)
            ?.let { "$BUY_DECISION_9545:$it" }
    }

    /** Executor.paperBuy: the exact fresh Jupiter receipt for [sol] SOL of [mint]. */
    fun buy9189(mint: String, sol: Double, decimals: Int?, solUsd: Double): Receipt9545? {
        val receipt = try {
            val lamports = (sol * 1e9).toLong()
            if (lamports <= 0L) null else jupiter()?.getQuote(SOL_MINT_9189, mint, lamports, BUY_SLIP_BPS_9189)?.let {
                // Validate against the caller's clock after the response was
                // received. SwapQuote stamps receipt time while constructing
                // the response; sampling before the network call made every
                // honest response look future-dated by its request latency.
                receipt9545(Side9545.BUY, mint, lamports, decimals, solUsd, it, System.currentTimeMillis())
            }
        } catch (_: Throwable) { null }
        val ok = note(receipt)
        if (ok == null) buyRefused9197.incrementAndGet()
        return ok
    }

    /**
     * PAPER's ledger scale is independent of the mint account's decimals. Jupiter wants mint raw units,
     * not ledger raw units. Convert exactly, and do not label an unrepresentable fraction or overflow an exact quote.
     */
    internal fun sellQuoteRaw9863(qtyRaw: BigInteger, quantityScale: Int, mintDecimals: Int?): Long? {
        if (qtyRaw.signum() <= 0 || quantityScale !in 0..18 || mintDecimals == null || mintDecimals !in 0..18) return null
        return try {
            val delta = mintDecimals - quantityScale
            val mintRaw = if (delta >= 0) qtyRaw.multiply(BigInteger.TEN.pow(delta)) else {
                val parts = qtyRaw.divideAndRemainder(BigInteger.TEN.pow(-delta))
                if (parts[1].signum() != 0) return null
                parts[0]
            }
            mintRaw.longValueExact().takeIf { it > 0L }
        } catch (_: ArithmeticException) { null }
    }

    /** Executor.paperSell: quote the exact canonical remainder converted to chain mint units. */
    fun sell9189(mint: String, qtyRaw: BigInteger, quantityScale: Int, solUsd: Double, mintDecimals: Int?): Receipt9545? {
        val receipt = try {
            val raw = sellQuoteRaw9863(qtyRaw, quantityScale, mintDecimals)
            if (raw == null) null else jupiter()?.getQuote(mint, SOL_MINT_9189, raw, SELL_SLIP_BPS_9189)?.let {
                receipt9545(Side9545.SELL, mint, raw, mintDecimals, solUsd, it, System.currentTimeMillis())
            }
        } catch (_: Throwable) { null }
        return note(receipt)
    }

    private fun note(receipt: Receipt9545?): Receipt9545? {
        val ok = receipt != null && receipt.priceUsd.isFinite() && receipt.priceUsd > 0.0
        if (ok) quoted.incrementAndGet() else fallback.incrementAndGet()
        try { PipelineHealthCollector.labelInc(if (ok) "PAPER_FILL_AT_QUOTE_9189" else "PAPER_FILL_MODEL_FALLBACK_9189") } catch (_: Throwable) {}
        return if (ok) receipt else null
    }

    fun noteAdmissionRefused9545(reason: String) {
        admissionRefused9545.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc(reason.substringBefore(':').take(100))
        } catch (_: Throwable) {}
    }

    fun line9189(): String = "paperQuote9189[quoted=${quoted.get()} noQuote=${fallback.get()} (buysNotBought9197=${buyRefused9197.get()}) " +
        "admissionRefused9545=${admissionRefused9545.get()} rule=a paper buy / sell carries exact raw, identity, clock and impact from a fresh Jupiter receipt; " +
        "a buy must also pass the sealed decision window, a buy without one is not bought, and a sell without one is priced by the model]"
}
