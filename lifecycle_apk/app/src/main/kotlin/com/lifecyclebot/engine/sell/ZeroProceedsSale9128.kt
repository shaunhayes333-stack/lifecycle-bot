package com.lifecyclebot.engine.sell

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9128 §A_SALE_FOR_NOTHING_IS_STILL_A_SALE — owner, 30 Nov 23:52: "the bot dealt with them. the sells never recorded
 * but im pretty sure they rugged to 0". Journal 30 Nov: ZEECASH, DUCK (AGcQAmcJ), 9fHHaQEX and PEPER were bought (0.1735
 * SOL), left the wallet, and no SELL row was ever written. Every settlement step required SOL to come back: TradeVerifier
 * declared a sell LANDED only when the wallet's SOL rose by more than 5,000 lamports, Settlement8418.sellProceedsSol8418
 * returned "pending" for zero proceeds, TxMetaSellFinalizer held MISSING_PROCEEDS_OR_ROUTE_SETTLEMENT. A sale into a pool
 * that had been drained returns nothing (or less than its fee), so the worst losses were never booked, never journaled
 * and never reached the learners.
 *
 * A confirmed sell transaction (no error) whose receipt shows the wallet's tokens consumed and no SOL beyond fee dust is a
 * real sale for (about) nothing. TradeVerifier records its signature here; the settlement steps accept it as proceeds of
 * the SOL it actually returned (0 when none), so the close is booked as the loss it was.
 */
object ZeroProceedsSale9128 {
    private val sigs: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val noted = AtomicLong(0L)

    /** TradeVerifier: [sig] confirmed without error, consumed the wallet's tokens and returned no SOL beyond fee dust. */
    fun note9128(sig: String) {
        if (sig.isBlank()) return
        if (sigs.size > 2_000) sigs.clear()
        if (sigs.add(sig)) {
            noted.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SELL_ZERO_PROCEEDS_PROVEN_9128") } catch (_: Throwable) {}
        }
    }

    fun proven9128(sig: String?): Boolean = !sig.isNullOrBlank() && sig in sigs

    fun statusLine9128(): String = "zeroProceedsSales9128{proven=${noted.get()} rule=a confirmed sell that consumed the tokens and returned no SOL is booked as the loss it was}"

    internal fun resetForTest9128() { sigs.clear(); noted.set(0L) }
}
