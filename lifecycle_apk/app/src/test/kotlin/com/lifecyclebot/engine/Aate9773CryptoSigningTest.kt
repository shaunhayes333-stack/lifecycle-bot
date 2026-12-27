package com.lifecyclebot.engine

import com.lifecyclebot.perps.CryptoWorker9764
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9773CryptoSigningTest {
    private val token = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN"
    private val sol = "So11111111111111111111111111111111111111112"
    private val amount = 9_000_000_001L

    private fun quote(raw: Long = amount, input: String = token, output: String = sol, returned: Long = 20_000_000L) =
        JSONObject().put("success", true).put("data", JSONObject().put("inputMint", input).put("outputMint", output)
            .put("inputAmount", raw.toString()).put("outputAmount", returned.toString()))

    private fun expectWait(block: () -> Unit) {
        try { block(); fail("An unsigned order must wait") } catch (_: CryptoLiveQuoteBoundary8870.Wait) {}
    }

    @Test fun oldWorkerOrRoundTripToPaperCannotSignAfterReverseQuote() = runBlocking {
        var generation = 1L
        val worker = CryptoWorker9764(this) { generation }
        worker.start(generation) {
            val attempt = this
            var epoch = 9L
            var pending = true
            var sent = 0
            val permission = { mint: String ->
                mint == token && pending && attempt.current() && CryptoWorker9764.sameBook(false, 9L, false, epoch, false)
            }
            fun sign(afterBuild: () -> Unit) {
                CryptoLiveQuoteBoundary8870.requireRaydiumExit9773("", token, sol, 40_000_000L, amount) { raw ->
                    assertEquals(amount, raw)
                    afterBuild()
                    quote()
                }
                CryptoLiveQuoteBoundary8870.requireCurrent9773(token, permission)
                sent++
            }
            sign {}
            expectWait { sign { pending = false } }
            pending = true
            expectWait { sign { epoch += 2 } }
            epoch = 9L
            expectWait { sign { generation++ } }
            generation = 1L
            expectWait { sign { worker.retire() } }
            assertEquals(1, sent)
        }
    }

    @Test fun missingOrWrongApprovalCannotSign() {
        expectWait { CryptoLiveQuoteBoundary8870.requireCurrent9773(token, null) }
        expectWait { CryptoLiveQuoteBoundary8870.requireCurrent9773(token) { it == sol } }
    }

    @Test fun exactReverseAmountBothMintsAndHalfTheSpentSolAreRequired() {
        fun check(q: JSONObject) = CryptoLiveQuoteBoundary8870.requireRaydiumExit9773("", token, sol, 40_000_000L, amount) { q }
        check(quote())
        for (bad in listOf(quote(raw = amount - 1), quote(input = "other"), quote(output = "other"),
                quote(returned = 19_999_999L), quote(returned = 0), quote().put("success", false), JSONObject())) {
            expectWait { check(bad) }
        }
    }

    @Test fun invalidPoolDoesNotIssueAQuoteAndAnOutageCannotAuthorizeASend() {
        var calls = 0
        for (invalid in listOf(null, "BUY_ROUTE_POOL_PROOF_PENDING_8522", "")) {
            expectWait {
                CryptoLiveQuoteBoundary8870.requireRaydiumExit9773(invalid, token, sol, 1L, amount) {
                    calls++
                    error("transport unavailable")
                }
            }
        }
        assertEquals(1, calls)
    }

    @Test fun bothSendersRecheckTheExactDispatchAndTheLedgerUsesTheConfirmedPrincipal() {
        fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path.kt").readText()
        val alt = src("perps/CryptoAltTrader")
        val dispatch = alt.substringAfter("executeLiveTradeAtSize(position.id").substringBefore("} catch (t: Throwable)")
        assertTrue(dispatch.contains("currentSignal9764()"))
        assertTrue(dispatch.contains("authority.isDispatchedNonTerminal7809(ticket.attemptId)"))
        assertTrue(dispatch.contains("authority.findPending(ticket.mint, ticket.mode, ticket.candidateVersion) == ticket"))
        assertTrue(dispatch.contains("timeRefusal9562(ticket.createdAt"))
        assertTrue(dispatch.contains("solanaMintOf8866(ticket.mint) == mint"))
        val bridge = src("engine/UniversalBridgeEngine").substringAfter("private fun executeCryptoBuySwap8870(")
        val jup = bridge.indexOf("requireCurrent9773(outputMint, currentCrypto9773)")
        assertTrue(jup > bridge.indexOf("sellableRefusal8736(") && jup < bridge.indexOf("SignedTxLedger8085.intend("))
        val ray = src("perps/crypto/CryptoUniverseExecutor").substringAfter("sendObserver8397 = { send ->")
        val last = ray.indexOf("requireCurrent9773(mint, currentCrypto9773)")
        assertTrue(ray.indexOf("requireRaydiumExit9773(") in 0 until last && last < ray.indexOf("send().also"))
        assertTrue(alt.contains("WalletPositionLock.recordOpen(\"CryptoAlt\", position.sizeSol)"))
        assertTrue(alt.contains("WalletPositionLock.recordClose(\"CryptoAlt\", pos.sizeSol)"))
    }
}
