package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPaperTerminalBridge6469
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.PaperAccountLedger6430
import com.lifecyclebot.engine.truth.PaperQuote9189
import com.lifecyclebot.engine.truth.PositionStateLedger6454
import com.lifecyclebot.network.SwapQuote
import java.math.BigInteger
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9545 — exact regression for the 9544 tetsuo quote and full-stop/peak-partial race. */
class Aate9545PaperExecutionBoundaryTest {
    private val solMint = "So11111111111111111111111111111111111111112"

    @Before fun reset() {
        CanonicalPositionAuthority6441.resetForTest()
        PositionStateLedger6454.resetForTest()
        CanonicalPositionAuthority6441.setPaperCash(10.0, "9545-test")
    }

    @After fun cleanup() {
        CanonicalPositionAuthority6441.resetForTest()
        PositionStateLedger6454.resetForTest()
    }

    @Test fun tetsuoImpactAndNinePointNineXPriceCannotSealAPaperBuy() {
        val mint = "Bf8jtQqWvNHkxVPfXcasxKkFkbrvuMNVbaq6EDxnpump"
        val now = 1_797_307_633_380L
        val receipt = PaperQuote9189.receipt9545(
            side = PaperQuote9189.Side9545.BUY,
            mint = mint,
            requestedRaw = 107_333_334L,
            decimals = 6,
            solUsd = 55.10,
            quote = SwapQuote(
                JSONObject(), outAmount = 6_077_609_246L, priceImpactPct = 88.32,
                inputMint = solMint, outputMint = mint, inAmount = 107_333_334L,
                router = "metis", receivedAtMs8521 = now,
            ),
            nowMs = now,
        )
        assertNotNull(receipt)
        assertEquals(107_333_334L, receipt!!.requestedRaw)
        assertEquals(6_077_609_246L, receipt.outAmountRaw)
        assertTrue(receipt.priceUsd > 0.0009)
        assertEquals(
            PaperQuote9189.BUY_IMPACT_9545,
            PaperQuote9189.buyRefusal9545(receipt, now - 1_405L, 0.00009844, now),
        )
    }

    @Test fun exactFreshIdentityAndAmountAreMandatoryAndAnInBandReceiptPasses() {
        val mint = "mint9545"
        val now = 50_000L
        fun quote(inRaw: Long = 1_000_000L, input: String = solMint, at: Long = now) = SwapQuote(
            JSONObject(), outAmount = 1_000_000_000L, priceImpactPct = 1.5,
            inputMint = input, outputMint = mint, inAmount = inRaw, receivedAtMs8521 = at,
        )
        val ok = PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0, quote(), now,
        )!!
        assertNull(PaperQuote9189.buyRefusal9545(ok, now - 1_000L, 0.00005, now))
        assertNull(PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0, quote(inRaw = 999_999L), now,
        ))
        assertNull(PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0, quote(input = "wrong"), now,
        ))
        assertNull(PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0,
            quote(at = now - PaperQuote9189.MAX_QUOTE_AGE_MS_9545 - 1L), now,
        ))
        assertNull(PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0,
            quote(at = now + 1L), now,
        ))
    }

    @Test fun malformedReceiptAndDecisionWindowKeepDistinctRefusalReasons() {
        val mint = "mint-refusal-9545"
        val now = 80_000L
        val valid = PaperQuote9189.receipt9545(
            PaperQuote9189.Side9545.BUY, mint, 1_000_000L, 6, 50.0,
            SwapQuote(
                JSONObject(), outAmount = 1_000_000_000L, priceImpactPct = 0.0,
                inputMint = solMint, outputMint = mint, inAmount = 1_000_000L,
                receivedAtMs8521 = now,
            ),
            now,
        )!!
        val malformed = valid.copy(inAmountRaw = valid.inAmountRaw - 1L)
        assertEquals(PaperQuote9189.QUOTE_INVALID_9545, PaperQuote9189.buyRefusal9545(
            malformed, now - 1_000L, valid.priceUsd, now,
        ))
        val outside = PaperQuote9189.buyRefusal9545(
            valid.copy(priceUsd = valid.priceUsd * 1.10), now - 1_000L, valid.priceUsd, now,
        )
        assertTrue(outside?.startsWith("${PaperQuote9189.BUY_DECISION_9545}:") == true)
    }

    @Test fun sellReceiptPricesTheExactCanonicalRawAndIdentity() {
        val mint = "mint-sell-9545"
        val now = 60_000L
        val receipt = PaperQuote9189.receipt9545(
            side = PaperQuote9189.Side9545.SELL,
            mint = mint,
            requestedRaw = 750_000_000L,
            decimals = 6,
            solUsd = 50.0,
            quote = SwapQuote(
                JSONObject(), outAmount = 1_500_000L, priceImpactPct = 1.25,
                inputMint = mint, outputMint = solMint, inAmount = 750_000_000L,
                router = "metis", receivedAtMs8521 = now,
            ),
            nowMs = now,
        )!!
        assertEquals(750_000_000L, receipt.requestedRaw)
        assertEquals(0.0001, receipt.priceUsd, 1e-12)
        assertEquals(mint, receipt.inputMint)
        assertEquals(solMint, receipt.outputMint)
    }

    private fun open(pid: String, mint: String): CanonicalPositionAuthority6441.Position {
        assertEquals(
            CanonicalPositionAuthority6441.MutateResult.APPLIED,
            CanonicalPositionAuthority6441.openPosition(
                "open:$pid", pid, mint, "T", "QUALITY", "9545", 0.100,
                BigInteger.valueOf(1_000L), 6, 0.0, true,
                entryPriceUsd = 0.0001, quantityScale = 6,
            ),
        )
        return CanonicalPositionAuthority6441.getPosition(pid)!!
    }

    @Test fun partialFirstMakesTerminalReservationCaptureTheFreshRemainder() {
        val p = open("pid-partial-first-9545", "mint-partial-first-9545")
        assertEquals(
            CanonicalPositionAuthority6441.MutateResult.APPLIED,
            CanonicalPositionAuthority6441.partialSell(
                "partial-first-9545", p.positionId, BigInteger.valueOf(250L), 0.030, 0.025, 0.0, true,
            ),
        )
        val reservation = CanonicalPaperTerminalBridge6469.reserveTerminalSnapshot9545(p.positionId, "STOP_9545")
        assertEquals(PositionStateLedger6454.ReserveResult.RESERVED, reservation.result)
        val reservedPosition = requireNotNull(reservation.position)
        assertEquals(BigInteger.valueOf(750L), reservedPosition.remainingQtyRaw)
        assertEquals(0.075, reservedPosition.entryCostSol - reservedPosition.soldCostBasisSol, 1e-12)
    }

    @Test fun terminalFirstRefusesAConcurrentDirectPartialBeforeCanonicalMutation() {
        val p = open("pid-terminal-first-9545", "mint-terminal-first-9545")
        val reservation = CanonicalPaperTerminalBridge6469.reserveTerminalSnapshot9545(p.positionId, "STOP_9545")
        assertEquals(PositionStateLedger6454.ReserveResult.RESERVED, reservation.result)
        val before = CanonicalPositionAuthority6441.getPosition(p.positionId)
        val partial = CanonicalPaperTerminalBridge6469.finalizeSell(
            positionId = p.positionId, mint = p.mint, symbol = p.symbol, generation = p.openedAtMs,
            sellSig = "partial-after-terminal-9545", soldQtyRaw = BigInteger.valueOf(250L),
            preRemainingRaw = BigInteger.valueOf(1_000L), preRemainingCostBasisSol = 0.100,
            grossProceedsSol = 0.030, soldCostBasisSol = 0.025, feesSol = 0.0,
            lane = p.lane, exitReason = "PROTECTIVE_PEAK_PARTIAL_9545", terminal = false,
            directPositionMutation6486 = true, exitPriceUsd7032 = 0.00012, solUsdAtExit7032 = 50.0,
        )
        assertFalse(partial.applied)
        assertTrue(partial.reason.startsWith("PARTIAL_TERMINAL_OWNER_"))
        assertEquals(before, CanonicalPositionAuthority6441.getPosition(p.positionId))
    }

    @Test fun ledgerRefusalKeepsTheExactAttemptCauseUntilTheBridgeConsumesIt() {
        val attempt = "receipt-cause-9545"
        assertFalse(PaperAccountLedger6430.onSellAtomic6632(
            grossProceedsSol = Double.NaN, costBasisSoldSol = 0.01, feeSol = 0.0,
            mint = "mint-ledger-cause-9545", attemptKey = attempt,
        ))
        assertEquals("NONFINITE_GROSS_OR_BASIS", PaperAccountLedger6430.consumeSellAtomicRefusal9545(attempt))
        assertEquals("UNRECORDED", PaperAccountLedger6430.consumeSellAtomicRefusal9545(attempt))
    }
}
