package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote

/**
 * SlippageGuard
 *
 * Fetches two quotes ~1 second apart before executing any live trade.
 * If the quotes diverge by more than the threshold, the market is moving too fast
 * and the trade is aborted — protecting against getting filled at a bad price.
 *
 * NOTE: Threshold increased to 5% for meme coins which are highly volatile.
 * SELL operations skip this check entirely (we need to exit regardless of volatility).
 *
 * Also tracks cumulative fee costs so the journal can show net P&L.
 *
 * Fee breakdown per swap:
 *   Network fee:      ~0.000005 SOL (Solana tx fee, fixed)
 *   Jupiter fee:       0.3% of input amount (protocol fee)
 *   Price impact:     variable (taken from quote)
 *   Total per trade:  ~0.3% + price impact
 */
class SlippageGuard(private val jupiter: JupiterApi) {

    companion object {
        const val MAX_QUOTE_DIVERGENCE_PCT = 5.0   // INCREASED from 2% - meme coins move 3-5% in seconds
        // V5.0.8009 — 250 ms (was 800): the second quote still checks the price is not being
        // pushed between reads, without spending most of a second of a launch's first minute.
        const val QUOTE_DELAY_MS           = 250L
        const val SOLANA_TX_FEE_SOL        = 0.000005
        const val JUPITER_FEE_PCT          = 0.003  // 0.3%
    }

    data class ValidatedQuote(
        val quote: SwapQuote,
        val isValid: Boolean,
        val divergencePct: Double,   // how much did price move between quotes
        val estimatedFeeSol: Double, // total fee estimate for this trade
        val rejectReason: String,
    )

    /**
     * Get two quotes and validate they're within tolerance.
     * Returns a ValidatedQuote — check .isValid before proceeding.
     *
     * V5.0.7241 — SOURCE FIX. [buyTaker] must be the buyer's wallet pubkey
     * for a LIVE BUY. Without it this fell through to [JupiterApi.getQuote],
     * a non-binding "phase 1" Ultra /order (no taker) that always succeeds
     * even when the RFQ market maker will refuse the actual trade — the
     * exact V5.9.468 bug class that was already fixed on the SELL side via
     * [JupiterApi.getQuoteWithTaker] but never ported to BUY. Runtime 7240
     * showed the resulting split: quoteOk=3 (phase-1 "always succeeds"
     * quote) but swapBuilt=0 (buildUltraTx's phase-2 binding /order, made
     * fresh inside the builder, gets RFQ-declined every time). Requesting
     * the binding order AT QUOTE TIME surfaces the real accept/reject here,
     * and — on acceptance — caches requestId+swapTransaction on the quote
     * so buildUltraTx short-circuits instead of re-rolling the dice.
     */
    fun validateQuote(
        inputMint: String,
        outputMint: String,
        amountLamports: Long,
        slippageBps: Int,
        inputSol: Double,
        buyTaker: String? = null,
    ): ValidatedQuote {
        ErrorLogger.info("SlippageGuard", "🔍 Validating quote: ${outputMint.take(8)}... amt=${inputSol}SOL")
        
        // First quote - with retry for network errors
        val q1 = getQuoteWithRetry(inputMint, outputMint, amountLamports, slippageBps, "Quote 1", buyTaker)
            ?: return ValidatedQuote(
                com.lifecyclebot.network.SwapQuote(raw = org.json.JSONObject(), outAmount = 0L, priceImpactPct = 0.0),
                false, 0.0, 0.0,
                // V5.0.7321 — carry the real cause (lockout / 401 / no route)
                // instead of a fixed "may be down" that hid all three.
                "Quote 1 failed: ${lastQuoteError7321.get()?.take(160) ?: "unknown"}"
            ).also { ErrorLogger.error("SlippageGuard", "❌ Quote 1 FAILED after retries") }

        ErrorLogger.debug("SlippageGuard", "Quote 1 OK: out=${q1.outAmount}")

        // V5.0.7241 — a taker-bound binding quote is already execution-ready
        // (requestId + swapTransaction cached). Re-quoting 800ms later for
        // divergence purely adds a second chance for the RFQ maker to
        // decline, and the cached binding tx would be discarded anyway
        // (buildResult picks the worse of q1/q2 by outAmount, not by
        // bindability). Skip the second roundtrip for bound Ultra buys;
        // sells keep the existing two-quote divergence check unchanged.
        if (!buyTaker.isNullOrBlank() && q1.requestId.isNotBlank() && q1.swapTransaction.isNotBlank()) {
            return buildResult(q1, q1, inputSol)
        }
        // V5.0.9235 §A_BUY_TAKES_ONE_QUOTE — every LIVE buy (buyTaker set) takes its first quote. The second quote 250 ms later
        //    refused a buy whose price moved over 5 % between the two reads, i.e. a coin that was running; the runner picks'
        //    walk-forward record pays across every fill move from -10 % to +40 % (+17 .. +28 %), and each 10 s of delay costs
        //    6-8 points. The quote's minimum-out and the entry economics' price checks bind the fill. Sells keep both quotes.
        if (!buyTaker.isNullOrBlank()) return buildResult(q1, q1, inputSol)

        // Wait — let market settle (reduced from 2s to 1s)
        Thread.sleep(QUOTE_DELAY_MS)

        // Second quote - with retry for network errors
        val q2 = getQuoteWithRetry(inputMint, outputMint, amountLamports, slippageBps, "Quote 2", buyTaker)
            ?: return buildResult(q1, q1, inputSol).also {
                ErrorLogger.warn("SlippageGuard", "⚠️ Quote 2 failed, using Quote 1 only")
            }
        
        ErrorLogger.debug("SlippageGuard", "Quote 2 OK: out=${q2.outAmount}")

        return buildResult(q1, q2, inputSol)
    }
    
    /**
     * Get a quote with retry logic for transient network errors.
     * Retries up to 3 times with exponential backoff.
     *
     * V5.0.7241 — [buyTaker] non-blank routes through [JupiterApi.getQuoteWithTaker]
     * so a LIVE BUY quote is binding at quote time, matching the sell-side fix.
     */
    private val lastQuoteError7321 = ThreadLocal<String?>()

    private fun getQuoteWithRetry(
        inputMint: String,
        outputMint: String,
        amountLamports: Long,
        slippageBps: Int,
        label: String,
        buyTaker: String? = null,
    ): SwapQuote? {
        var lastError: Exception? = null
        // V5.0.9235 — a buy retries a network miss once, at once (the quote hedge already raced v6 and Ultra for 3 s); a sell
        //    keeps three tries with 1 s / 2 s back-off. Was 3 tries for both: up to ~12 s per buy quote.
        val buy9235 = !buyTaker.isNullOrBlank()
        val maxRetries = if (buy9235) 2 else 3
        val baseDelayMs = if (buy9235) 0L else 1000L
        
        for (attempt in 1..maxRetries) {
            try {
                return if (!buyTaker.isNullOrBlank()) {
                    jupiter.getQuoteWithTaker(inputMint, outputMint, amountLamports, slippageBps, buyTaker)
                } else {
                    jupiter.getQuote(inputMint, outputMint, amountLamports, slippageBps)
                }
            } catch (e: Exception) {
                lastError = e
                lastQuoteError7321.set(e.message ?: e.javaClass.simpleName)
                if (buy9235 && e is com.lifecyclebot.network.QuoteHedge9116.DeadlineReached) break
                val isNetworkError = e.message?.contains("resolve host") == true ||
                                     e.message?.contains("Unable to resolve") == true ||
                                     e.message?.contains("timeout") == true ||
                                     e.message?.contains("connect") == true
                
                if (isNetworkError && attempt < maxRetries) {
                    val delay = baseDelayMs * attempt  // 1s, 2s, 3s (a buy: 0)
                    ErrorLogger.info("SlippageGuard", 
                        "⚠️ $label attempt $attempt failed (${e.message?.take(40)}), retrying in ${delay}ms...")
                    if (delay > 0L) Thread.sleep(delay)
                } else {
                    // Non-network error or final retry - give up
                    ErrorLogger.error("SlippageGuard", "$label failed: ${e.message?.take(60)}")
                    break
                }
            }
        }
        return null
    }

    private fun buildResult(q1: SwapQuote, q2: SwapQuote, inputSol: Double): ValidatedQuote {
        val out1 = q1.outAmount.toDouble()
        val out2 = q2.outAmount.toDouble()

        val divergence = if (out1 > 0)
            Math.abs((out2 - out1) / out1 * 100.0) else 0.0

        val feeSol = (inputSol * JUPITER_FEE_PCT) + SOLANA_TX_FEE_SOL

        val isValid = divergence <= MAX_QUOTE_DIVERGENCE_PCT
        val rejectReason = if (!isValid)
            "Price moved ${divergence.fmt(2)}% between quotes (max $MAX_QUOTE_DIVERGENCE_PCT%) — market too volatile"
        else ""

        // Use the worse (lower output) quote for safety
        val useQuote = if (out2 < out1) q2 else q1

        // Log the result
        if (isValid) {
            ErrorLogger.info("SlippageGuard", "✅ Quote validated: divergence=${divergence.fmt(2)}% (max ${MAX_QUOTE_DIVERGENCE_PCT}%)")
        } else {
            ErrorLogger.warn("SlippageGuard", "❌ Quote REJECTED: $rejectReason")
        }

        return ValidatedQuote(
            quote          = useQuote,
            isValid        = isValid,
            divergencePct  = divergence,
            estimatedFeeSol = feeSol,
            rejectReason   = rejectReason,
        )
    }

    /**
     * Calculate total fees for a completed trade.
     * Call after a sell to get accurate net P&L.
     */
    fun calcNetPnl(grossPnlSol: Double, inputSol: Double): Pair<Double, Double> {
        val totalFees = (inputSol * JUPITER_FEE_PCT * 2) + (SOLANA_TX_FEE_SOL * 2) // buy + sell
        val netPnl    = grossPnlSol - totalFees
        return netPnl to totalFees
    }
}

private fun Double.fmt(d: Int) = "%.${d}f".format(this)
