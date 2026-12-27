package com.lifecyclebot.engine

import com.lifecyclebot.network.SwapQuote
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class Aate9774AtomicSpotRouteTest {
    private val sol = UniversalBridgeEngine.SOL_MINT
    private val usd = UniversalBridgeEngine.USDC_MINT
    private val mint = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN"
    private val raw = 10_000_000L
    private val out = 9_000_000_019L
    private fun hop(input: String, target: String, debit: Long, credit: Long) =
        JSONObject().put("swapInfo", JSONObject().put("ammKey", "pool")
            .put("inputMint", input).put("outputMint", target)
            .put("inAmount", debit.toString()).put("outAmount", credit.toString()))
    private fun quote(input: String = sol, target: String = mint, amount: Long = raw, result: Long = out,
                      impact: Double = 1.0, plan: JSONArray = JSONArray()
                          .put(hop(input, usd, amount, 700)).put(hop(usd, target, 700, result))): SwapQuote {
        val response = JSONObject().put("inputMint", input).put("outputMint", target)
            .put("inAmount", amount.toString()).put("outAmount", result.toString())
            .put("swapMode", "ExactIn").put("slippageBps", 200).put("priceImpactPct", (impact / 100).toString())
            .put("routePlan", plan)
        return SwapQuote(response, result, impact, inputMint = input, outputMint = target, inAmount = amount)
    }

    private fun bridge(q: SwapQuote) = AtomicSpotRoute9774.viaUsdc(q, sol, mint, raw, 200, 3.0)

    @Test fun reverseIsSizedInRawTargetUnitsAndReturnsNativeSol() {
        assertTrue(bridge(quote()))
        assertTrue(AtomicSpotRoute9774.viaUsdc(quote(mint, sol, out, raw), mint, sol, out, 200, 3.0))
        assertFalse(AtomicSpotRoute9774.viaUsdc(quote(mint, sol, out, raw), mint, sol, raw, 200, 3.0))
        assertFalse(bridge(quote(input = usd)))
        assertFalse(bridge(quote(target = usd)))
        assertFalse(bridge(quote(result = 0)))
    }

    @Test fun splitPoolsMustConserveTheEntireTicketAndIntermediateBalance() {
        fun split(debit: Long = 700, input: String = usd, spent: Long = raw - 1, received: Long = out) =
            quote(plan = JSONArray().put(hop(sol, usd, 1L, 2)).put(hop(sol, usd, spent, 698))
                .put(hop(input, mint, debit, received)))
        assertTrue(bridge(split()))
        assertFalse(bridge(split(debit = 699)))
        assertFalse(bridge(split(debit = 701)))
        assertFalse(bridge(split(input = "other")))
        assertFalse(bridge(split(spent = raw)))
        assertFalse(bridge(split(received = out - 1)))
        assertFalse(bridge(quote(plan = JSONArray().put(hop(usd, mint, 700, out)).put(hop(sol, usd, raw, 700)))))
        assertFalse(bridge(quote(plan = JSONArray().put(hop(sol, usd, 1, Long.MAX_VALUE))
            .put(hop(sol, usd, raw - 1, 1)).put(hop(usd, mint, 700, out)))))
    }

    @Test fun anInitialRouteCanSplitAcrossDirectAndUsdcPoolsButCannotBorrowWalletUsdc() {
        fun mixed(debit: Long) = quote(plan = JSONArray().put(hop(sol, mint, 1, 1))
            .put(hop(sol, usd, raw - 1, 700)).put(hop(usd, mint, debit, out - 1)))
        fun valid(amount: Long) = AtomicSpotRoute9774.exact(mixed(amount), sol, mint, raw, 200)
        assertTrue(valid(700))
        assertFalse(valid(699))
        assertFalse(valid(701))
        assertFalse(bridge(mixed(700)))
        assertFalse(bridge(quote(plan = JSONArray().put(hop(sol, mint, raw, out)))))
    }

    @Test fun providerMismatchUnprovenImpactOrElevatedSlipCannotAuthorizeABridge() {
        for ((key, value) in mapOf("swapMode" to "ExactOut", "inAmount" to "1", "outAmount" to "1",
            "outputMint" to usd, "inputMint" to usd, "priceImpactPct" to "0.031", "slippageBps" to "201")) {
            assertFalse(key, bridge(quote().apply { raw.put(key, value) }))
            assertFalse(key, bridge(quote().apply { raw.remove(key) }))
        }
        assertFalse(bridge(quote().apply { raw.getJSONArray("routePlan").getJSONObject(1).getJSONObject("swapInfo").remove("ammKey") }))
        assertFalse(bridge(quote(impact = 3.01)))
    }

    @Test fun goodDirectQuoteAndWrongIdentityNeverOpenASecondRequest() {
        val direct = quote(plan = JSONArray().put(hop(sol, mint, raw, out)))
        for (first in listOf(direct, quote(input = usd, impact = 4.0), quote(amount = raw - 1, impact = 4.0))) {
            var calls = 0
            assertSame(first, AtomicSpotRoute9774.select(sol, mint, raw, 200, 3.0, 3000, { first }, { calls++; quote() }))
            assertEquals(0, calls)
        }
    }

    @Test fun onlyOneUnsignedRetryFitsWithinTheOriginalDeadline() {
        var now = 0L
        var calls = 0
        val good = quote()
        val expensive = quote(impact = 4.2)
        fun attempt(primary: () -> SwapQuote, retryMs: Long = 1L, next: SwapQuote = good): SwapQuote {
            now = 0
            return AtomicSpotRoute9774.select(sol, mint, raw, 200, 3.0, 3000, primary, {
                calls++
                assertEquals(150L, it)
                now += retryMs * 1_000_000L
                next
            }, { now })
        }
        val slow = { now = 2_850_000_000L; expensive }
        assertSame(good, attempt(slow))
        assertSame(good, attempt({ now = 2_850_000_000L; error("missing") }))
        assertSame(expensive, attempt(slow, 151))
        assertSame(expensive, attempt(slow, next = quote(target = usd)))
        assertSame(expensive, attempt({ now = 3_000_000_000L; expensive }))
        try { attempt({ throw CancellationException() }); fail() } catch (_: CancellationException) {}
        assertEquals(4, calls)
    }

    @Test fun heldStablesAreNeverUsedToTopUpASolOrder() {
        assertTrue(AtomicSpotRoute9774.funded(0.016, raw, 0.006))
        assertFalse(AtomicSpotRoute9774.funded(0.015999999, raw, 0.006))
        assertFalse(AtomicSpotRoute9774.funded(Double.NaN, raw, 0.006))
        assertFalse(AtomicSpotRoute9774.funded(0.016, raw, Double.NaN))
        assertFalse(AtomicSpotRoute9774.funded(0.016, 0L, 0.006))
    }

    @Test fun confirmedNativeBalanceMustLeaveTheEntireCurrentReserve() {
        fun covers(value: Any, ticket: Long = raw, reserve: Double = 0.006) =
            AtomicSpotRoute9774.coversSpend(JSONObject().put("result", JSONObject().put("value", value)), ticket, reserve)
        assertTrue(covers(16_000_000L))
        assertFalse(covers(15_999_999L))
        assertFalse(covers(16_000_000L, reserve = 0.0063))
        assertTrue(covers(12_000_000L, ticket = 0L, reserve = 0.012))
        assertFalse(covers(11_999_999L, ticket = 0L, reserve = 0.012))
        assertFalse(covers("16000000.5"))
        assertFalse(covers(Long.MAX_VALUE, ticket = Long.MAX_VALUE))
        assertFalse(covers(16_000_000L, reserve = Double.NaN))
        assertFalse(AtomicSpotRoute9774.coversSpend(null, raw, 0.006))
        assertFalse(AtomicSpotRoute9774.coversSpend(JSONObject().put("error", "timeout"), raw, 0.006))
    }

    @Test fun allSpotSigningBoundariesReadReserveBeforeTheirFinalAuthorityCheck() {
        fun src(name: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$name.kt").readText()
        val bridge = src("engine/UniversalBridgeEngine")
        val reserve = bridge.substringAfter("internal fun requireSpotReserve9774(").substringBefore("internal suspend fun")
        assertTrue(reserve.contains("boundedTradeRead9292(") && reserve.contains("getBalance"))
        assertTrue(reserve.contains("LiveSpendReserveAuthority7255.RESERVE_SOL"))
        val crypto = bridge.substringAfter("private fun executeCryptoBuySwap8870(")
        val markets = bridge.substringAfter("if (spotBuy9764) {")
        val ray = src("perps/crypto/CryptoUniverseExecutor").substringAfter("sendObserver8397 = { send ->")
        for ((entry, authority) in listOf(crypto to "requireCurrent9773", ray to "requireCurrent9773", markets to "allowSpot9764?.invoke()")) {
            val read = entry.indexOf("requireSpotReserve9774(")
            val last = entry.indexOf(authority)
            assertTrue(read in 0 until last)
            assertTrue(last < entry.indexOf(if (entry == ray) "send().also" else "wallet.signSendAndConfirm("))
        }
    }

    @Test fun raydiumBothDirectionsNeedAConnectedExactInputPlan() {
        fun row(a: String, b: String) = JSONObject().put("poolId", "pool").put("inputMint", a).put("outputMint", b)
        fun check(a: String, b: String, first: Long, last: Long, second: String = usd, debit: Long = first): Boolean {
            val data = JSONObject().put("inputMint", a).put("outputMint", b)
                .put("inputAmount", debit.toString()).put("outputAmount", last.toString())
                .put("routePlan", JSONArray().put(row(a, usd)).put(row(second, b)))
            return AtomicSpotRoute9774.raydium(JSONObject().put("success", true).put("data", data),
                a, b, first, last, 200)
        }
        assertTrue(check(sol, mint, raw, out))
        assertTrue(check(mint, sol, out, raw))
        assertFalse(check(sol, mint, raw, out, "other"))
        assertFalse(check(mint, sol, out, raw, debit = out - 1))
        assertFalse(check(mint, sol, out, 0))
    }
}
