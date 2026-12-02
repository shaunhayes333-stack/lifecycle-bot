package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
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
    private val buyRefused9197 = AtomicLong(0L)
    private const val SOL_MINT_9189 = "So11111111111111111111111111111111111111112"
    internal const val BUY_SLIP_BPS_9189 = 200
    internal const val SELL_SLIP_BPS_9189 = 500
    private val quoted = AtomicLong(0L)
    private val fallback = AtomicLong(0L)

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

    /** Executor.paperBuy: the price per token a buy of [sol] SOL of [mint] is quoted at now, or null (the model prices it). */
    fun buy9189(mint: String, sol: Double, decimals: Int?, solUsd: Double): Double? {
        val px = try {
            val lamports = (sol * 1e9).toLong()
            if (lamports <= 0L) null else jupiter()?.getQuote(SOL_MINT_9189, mint, lamports, BUY_SLIP_BPS_9189)?.let {
                EntryEconomics8329.quotePxUsd8329(sol, it.outAmount, decimals, solUsd)
            }
        } catch (_: Throwable) { null }
        val ok = note(px)
        if (ok == null) buyRefused9197.incrementAndGet()
        return ok
    }

    /** Executor.paperSell: the price per token a sale of [qtyToken] of [mint] is quoted at now, or null (the model prices it). */
    fun sell9189(mint: String, qtyToken: Double, decimals: Int?, solUsd: Double): Double? {
        val px = try {
            if (decimals == null || decimals !in 0..18 || !(qtyToken > 0.0)) null else {
                val raw = (qtyToken * Math.pow(10.0, decimals.toDouble())).toLong()
                if (raw <= 0L) null else jupiter()?.getQuote(mint, SOL_MINT_9189, raw, SELL_SLIP_BPS_9189)?.let {
                    sellPx9189(raw, decimals, it.outAmount, solUsd)
                }
            }
        } catch (_: Throwable) { null }
        return note(px)
    }

    private fun note(px: Double?): Double? {
        val ok = px != null && px.isFinite() && px > 0.0
        if (ok) quoted.incrementAndGet() else fallback.incrementAndGet()
        try { PipelineHealthCollector.labelInc(if (ok) "PAPER_FILL_AT_QUOTE_9189" else "PAPER_FILL_MODEL_FALLBACK_9189") } catch (_: Throwable) {}
        return if (ok) px else null
    }

    fun line9189(): String = "paperQuote9189[quoted=${quoted.get()} noQuote=${fallback.get()} (buysNotBought9197=${buyRefused9197.get()}) " +
        "rule=a paper buy / sell fills at a real Jupiter quote for its exact size when it executes; a buy without one is not bought, a sell without one is priced by the model]"
}
