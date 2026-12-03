package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9228 — 21:33 (5.0.9224): 8 of 11 MOONSHOT tickets ended QUOTE_REJECTED "Price impact too high" at the 3 % guard
 * (BOPZOP 3.48-5.90 %, DevedDeus 5.61 %, MEOWNERO 7.22-7.97 %) on ~$3 tickets into $21k pools. Jupiter's impact is its quoted
 * price against its own reference price. A LIVE buy quote whose own execution price is within 3 % of the sealed decision
 * price passes the guard; the rest of the quote, the decision band and the pre-broadcast checks still bind.
 */
class Aate9228BuyGuardReadsTheQuoteTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theQuotesOwnPriceAnswersTheField() {
        assertTrue("3.48 % field, quote 1.5 % over the sealed price", BuyImpact9228.answered9228(3.48, 3.0, 1.0e-4, 1.015e-4))
        assertTrue("on the cap exactly", BuyImpact9228.answered9228(7.97, 3.0, 1.0e-4, 1.03e-4))
        assertFalse("the quote itself is 4 % over", BuyImpact9228.answered9228(5.9, 3.0, 1.0e-4, 1.04e-4))
        assertFalse("field under the cap: nothing to answer", BuyImpact9228.answered9228(2.0, 3.0, 1.0e-4, 1.0e-4))
        assertFalse("no sealed price", BuyImpact9228.answered9228(5.0, 3.0, Double.NaN, 1.0e-4))
        assertFalse("no quote price", BuyImpact9228.answered9228(5.0, 3.0, 1.0e-4, Double.NaN))
    }

    @Test fun everyBuyGuardReadsIt() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("security.validateQuote(BuyImpact9228.forGuard9228(ts, jq7325, intent8198), isBuy = true, inputSol = sol)"))
        assertTrue(ex.contains("security.validateQuote(BuyImpact9228.forGuard9228(ts, fresh7688, intent8198), isBuy = true, inputSol = effectiveSol)"))
        assertTrue(ex.contains("security.validateQuote(BuyImpact9228.forGuard9228(ts, executionQuote7688, intent8198), isBuy = true, inputSol = effectiveSol)"))
        assertFalse("sells unchanged", ex.contains("BuyImpact9228.forGuard9228(ts, quote!!"))
        assertTrue(SizingQuoteRecheck8153.statusLine8153().contains("buyImpact9228[answeredByQuotePrice{"))
        assertTrue(src("engine/truth/EntryEconomics8329.kt").contains("priceIncomparable9228="))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 333. The buy guard reads the quote's own price (9228)"))
    }
}
