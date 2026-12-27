package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.JupiterImpact8730
import com.lifecyclebot.network.SwapQuote
import org.json.JSONObject
import java.util.concurrent.CancellationException

/** One exact-in provider order. No synthetic quote, intermediate wallet purchase or second signature. */
internal object AtomicSpotRoute9774 {
    private const val USDC = UniversalBridgeEngine.USDC_MINT

    fun funded(balanceSol: Double, lamports: Long, reserveSol: Double): Boolean {
        if (!balanceSol.isFinite() || !reserveSol.isFinite() || reserveSol <= 0 || lamports <= 0L) return false
        return java.math.BigDecimal.valueOf(balanceSol).subtract(java.math.BigDecimal.valueOf(reserveSol))
            .movePointRight(9).toBigInteger() >= java.math.BigInteger.valueOf(lamports)
    }

    /** Read confirmed native lamports exactly, never the planner's cached SOL or a wSOL account.
     * The live reserve already includes the buy fee, tip and account rent. A stable-funded
     * Markets order consumes no native principal but still needs this entire reserve. */
    fun coversSpend(response: JSONObject?, principal: Long, reserveSol: Double): Boolean {
        if (response == null || response.has("error") || principal < 0L ||
            !reserveSol.isFinite() || reserveSol <= 0.0) return false
        val balance = response.optJSONObject("result")?.optString("value")?.toLongOrNull() ?: return false
        if (balance < principal) return false
        val reserve = java.math.BigDecimal.valueOf(reserveSol).movePointRight(9)
        return java.math.BigDecimal.valueOf(balance - principal) >= reserve
    }

    private fun matches(q: SwapQuote, input: String, target: String, raw: Long, maxSlip: Int): Boolean =
        q.inputMint == input && q.outputMint == target && q.inAmount == raw &&
            CryptoBridgeReceipt9764.exactQuote(q.raw, input, target, raw, q.outAmount) &&
            (!q.raw.has("swapMode") || q.raw.optString("swapMode") == "ExactIn") &&
            (!q.raw.has("slippageBps") || q.raw.optString("slippageBps").toIntOrNull()?.let { it in 0..maxSlip } == true)

    fun exact(q: SwapQuote, input: String, target: String, raw: Long, maxSlip: Int): Boolean =
        matches(q, input, target, raw, maxSlip) && connected(q, bridgeOnly = false)

    /** A fallback must route the full ticket via USDC. A normal binding order may also use a direct pool. */
    fun viaUsdc(q: SwapQuote, input: String, target: String, raw: Long, maxSlip: Int, maxImpact: Double): Boolean =
        input != USDC && target != USDC && (input == JupiterApi.SOL_MINT || target == JupiterApi.SOL_MINT) &&
            matches(q, input, target, raw, maxSlip) && q.raw.optString("swapMode") == "ExactIn" &&
            q.raw.has("slippageBps") && q.priceImpactPct in 0.0..maxImpact &&
            JupiterImpact8730.pctPoints8730(q.raw, Double.NaN) in 0.0..maxImpact && connected(q, bridgeOnly = true)

    /** Every USDC intermediary is produced and consumed by this one order. Permit split routes.
     * The initial ticket is the only available inventory and the only final balance is the target. */
    private fun connected(q: SwapQuote, bridgeOnly: Boolean): Boolean {
        val plan = q.raw.optJSONArray("routePlan") ?: return !bridgeOnly
        if (!bridgeOnly && (q.inputMint == USDC || q.outputMint == USDC || (0 until plan.length()).none {
                val hop = plan.optJSONObject(it)?.optJSONObject("swapInfo")
                hop?.optString("inputMint") == USDC || hop?.optString("outputMint") == USDC
            })) return true
        val balance = hashMapOf(q.inputMint to q.inAmount)
        for (i in 0 until plan.length()) {
            val hop = plan.optJSONObject(i)?.optJSONObject("swapInfo") ?: return false
            if (hop.isNull("ammKey") || hop.optString("ammKey").isBlank()) return false
            val from = hop.optString("inputMint")
            val to = hop.optString("outputMint")
            if (from == q.outputMint || to == q.inputMint || from == to || to.isBlank()) return false
            if (bridgeOnly && !(from == q.inputMint && to == USDC || from == USDC && to == q.outputMint)) return false
            val debit = hop.optString("inAmount").toLongOrNull()?.takeIf { it > 0L } ?: return false
            val credit = hop.optString("outAmount").toLongOrNull()?.takeIf { it > 0L } ?: return false
            val available = balance[from] ?: return false
            val held = balance[to] ?: 0L
            if (debit > available || credit > Long.MAX_VALUE - held) return false
            balance[from] = available - debit
            balance[to] = held + credit
        }
        return balance.remove(q.outputMint) == q.outAmount && balance.values.all { it == 0L }
    }

    /** Only unsigned quote retrieval is retried. Preserve a refusal (including identity failure)
     * for normal dispatch handling. Never restart the primary's deadline for a bridge search. */
    fun select(input: String, target: String, raw: Long, maxSlip: Int, maxImpact: Double,
               budgetMs: Long, primary: () -> SwapQuote, retry: (Long) -> SwapQuote,
               clock: () -> Long = System::nanoTime): SwapQuote {
        val start = clock()
        var failure: Exception? = null
        val first = try { primary() }
            catch (e: CancellationException) { throw e }
            catch (e: InterruptedException) { throw e }
            catch (e: Exception) { failure = e; null }
        if (first != null && (!exact(first, input, target, raw, maxSlip) ||
                !first.priceImpactPct.isFinite() || first.priceImpactPct <= maxImpact)) return first
        if (raw > 0 && input != target && input != USDC && target != USDC &&
            (input == JupiterApi.SOL_MINT || target == JupiterApi.SOL_MINT)) {
            val remaining = budgetMs - (clock() - start) / 1_000_000L
            if (remaining > 0) try {
                val bridge = retry(remaining)
                if ((clock() - start) / 1_000_000L < budgetMs &&
                    viaUsdc(bridge, input, target, raw, maxSlip, maxImpact)) return bridge
            } catch (e: CancellationException) { throw e }
              catch (e: InterruptedException) { throw e }
              catch (_: Exception) { /* Preserve the original venue failure below. */ }
        }
        return first ?: throw checkNotNull(failure)
    }

    /** Raydium returns one ordered list of pools. The whole order, not a prefix ending in USDC, must be buildable. */
    fun raydium(quote: JSONObject?, input: String, target: String, raw: Long, output: Long, maxSlip: Int): Boolean {
        if (quote == null || !quote.optBoolean("success", false) || raw <= 0L || output <= 0L || input == target) return false
        val data = quote.optJSONObject("data") ?: return false
        if (data.optString("inputMint") != input || data.optString("outputMint") != target ||
            data.optString("inputAmount").toLongOrNull() != raw || data.optString("outputAmount").toLongOrNull() != output ||
            (data.has("slippageBps") && data.optInt("slippageBps", -1) !in 0..maxSlip)) return false
        val plan = data.optJSONArray("routePlan") ?: return false
        val seen = hashSetOf(input)
        var mint = input
        for (i in 0 until plan.length()) {
            val hop = plan.optJSONObject(i) ?: return false
            if (hop.isNull("poolId") || hop.optString("poolId").isBlank() || hop.optString("inputMint") != mint) return false
            mint = hop.optString("outputMint")
            if (mint.isBlank() || !seen.add(mint)) return false
        }
        return mint == target
    }
}
