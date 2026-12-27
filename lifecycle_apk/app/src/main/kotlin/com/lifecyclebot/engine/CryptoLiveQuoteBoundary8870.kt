package com.lifecyclebot.engine

/** Bounded crypto-only quote/build refresh. The send call is outside every retry catch. */
internal object CryptoLiveQuoteBoundary8870 {
    const val WAIT_REASON = "CRYPTO_LIVE_QUOTE_REFRESH_WAIT_8870"

    class Wait(val detail: String, cause: Throwable? = null) : IllegalStateException("$WAIT_REASON:$detail", cause)

    data class Request(val inputMint: String, val outputMint: String, val amountRaw: Long,
                       val maxPriceImpactPct: Double? = null)

    data class Observation(val inputMint: String, val outputMint: String, val amountRaw: Long,
                           val outputRaw: Long, val observedAtMs: Long, val priceImpactPct: Double = Double.NaN)

    /** Run last, after async quote/build/settings reads and before publishing a signing intent. */
    fun requireCurrent9773(mint: String, current: ((String) -> Boolean)?) {
        if (current?.invoke(mint) != true) throw Wait("CRYPTO_DISPATCH_CHANGED_9773")
    }

    /** A buy fallback must be independently sellable, including during Jupiter outages. No wallet or sell build. */
    fun requireRaydiumExit9773(invalid: String?, mint: String, sol: String, spent: Long, bought: Long,
                               quote: (Long) -> org.json.JSONObject) {
        if (invalid == null || invalid.isNotEmpty() || mint.isBlank() || mint == sol || bought <= 0L || spent <= 0L)
            throw Wait("RAYDIUM_BUY_ROUTE_UNPROVED_9773")
        val response = try { quote(bought) }
            catch (ce: java.util.concurrent.CancellationException) { throw ce }
            catch (e: Exception) { throw Wait("RAYDIUM_EXIT_UNAVAILABLE_9773", e) }
        val data = response.optJSONObject("data")
        if (!response.optBoolean("success", false) || data == null || data.optString("inputMint") != mint ||
            data.optString("outputMint") != sol || data.optString("inputAmount").toLongOrNull() != bought)
            throw Wait("RAYDIUM_EXIT_MISMATCH_9773")
        val returned = data.optString("outputAmount").toLongOrNull()
        BuyRouteSafety8522.sellableRawRefusal9773(spent, bought, returned)?.let { throw Wait(it.first) }
    }

    private fun validate(request: Request, observation: Observation) {
        require(request.inputMint == observation.inputMint && request.outputMint == observation.outputMint &&
            request.amountRaw > 0L && request.amountRaw == observation.amountRaw) { "CRYPTO_QUOTE_IDENTITY_OR_AMOUNT_MISMATCH_8870" }
        require(observation.outputRaw > 0L) { "CRYPTO_QUOTE_OUTPUT_UNPROVEN_8870" }
        request.maxPriceImpactPct?.let { limit ->
            require(observation.priceImpactPct.isFinite() && observation.priceImpactPct <= limit) { "CRYPTO_QUOTE_IMPACT_REFUSED_8870" }
        }
    }

    /**
     * Both provider quote and actual built order are checked. At most one unsigned refresh/rebuild is allowed;
     * a send exception (including an uncertain signature or HTTP 422) propagates without another quote or send.
     */
    fun <Q : Any, B, R> execute(
        request: Request,
        initialQuote: Q?,
        now: () -> Long = System::currentTimeMillis,
        fetchQuote: () -> Q,
        observe: (Q) -> Observation,
        build: (Q) -> B,
        builtQuote: (B, Q) -> Q,
        send: (B, Q) -> R,
        onRefresh: () -> Unit = {},
    ): R {
        var supplied = initialQuote
        var refreshing = false
        repeat(2) { attempt ->
            val quote = supplied ?: try { fetchQuote() } catch (error: Throwable) {
                if (error is java.util.concurrent.CancellationException) throw error
                if (refreshing) throw Wait("REFRESH_UNAVAILABLE", error)
                throw error
            }
            val observation = observe(quote)
            validate(request, observation)
            if (!BuyRouteSafety8522.quoteFresh8522(observation.observedAtMs, now())) {
                if (attempt > 0) throw Wait("REFRESH_STILL_STALE")
                supplied = null; refreshing = true; onRefresh()
                return@repeat
            }
            val built = try { build(quote) } catch (error: Throwable) {
                if (error is java.util.concurrent.CancellationException) throw error
                if (attempt == 0 && error.message?.contains("422") == true) {
                    supplied = null; refreshing = true; onRefresh()
                    return@repeat
                }
                throw error
            }
            val actualQuote = builtQuote(built, quote)
            val actualObservation = observe(actualQuote)
            validate(request, actualObservation)
            if (!BuyRouteSafety8522.quoteFresh8522(actualObservation.observedAtMs, now())) {
                if (attempt > 0) throw Wait("BUILD_OUTLIVED_REFRESH")
                supplied = null; refreshing = true; onRefresh()
                return@repeat
            }
            // This return/throw cannot re-enter the loop. Once signing may begin, the same intent owns all recovery.
            return send(built, actualQuote)
        }
        throw Wait("UNSIGNED_REFRESH_EXHAUSTED")
    }
}
