package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9738 §A_COIN_SOLD_GREEN_GOES_BACK_TO_PROBATION (owner, 26 Dec: "a trade sold green, the token must go back to the
 * watch list probation lane"). 5.0.9736 report: 37 live positions closed above their buy; none was bought again, and 7 of
 * them later traded 25 % or more above the sale (EfmekipW sold x1.41 at 70 s, later x3.88). After a close the coin stayed an
 * ordinary watchlist row with a spent evaluation count, skipped for five minutes whatever the close was, then evicted as stale.
 *
 * A whole-position close that realised a profit, for a reason that is not a safety exit, is remembered here once. The
 * coin's next pass moves its row to probation at the price it holds then; probation's own rules (a fresh print 5 % above
 * that price, a second scanner, its timer) bring it back, and every admission, safety and sizing check runs again.
 * A loss, a scratch or a safety exit changes nothing: MintReEntryCooldown and ReEntryLockout keep their rules.
 */
object GreenExitReturn9738 {
    private class Close(val green: Boolean, @Volatile var returned: Boolean)
    private val last = ConcurrentHashMap<String, Close>()
    private val noted = AtomicLong(); private val moved = AtomicLong(); private val refused = AtomicLong()
    private val SAFETY = listOf("RUG", "HONEYPOT", "UNSELLABLE", "LIQUIDITY_COLLAPSE", "CATASTROPH", "HARD_FLOOR", "HARD_BACKSTOP",
        "QUARANTINE", "GHOST", "RECOVER", "FROZEN", "NO_ROUTE", "BANNED", "MAYHEM")

    private fun key(mint: String, mode: String) = mode.trim().lowercase() + "|" + mint.trim()

    /** Pure: is this whole-position close one whose coin goes back to probation? */
    internal fun green9738(realizedPnlSol: Double, realizedReturnPct: Double, exitReason: String): Boolean {
        if (!(realizedPnlSol.isFinite() && realizedPnlSol > 0.0) || !(realizedReturnPct.isFinite() && realizedReturnPct > 0.0)) return false
        val r = exitReason.uppercase()
        return SAFETY.none { r.contains(it) }
    }

    /** CanonicalFinalizedTradeBus6464.publish: every unique whole-position terminal, in its own mode. */
    fun noteClose9738(mint: String, mode: String, realizedPnlSol: Double, realizedReturnPct: Double, exitReason: String, correction9865: Boolean = false) {
        if (mint.isBlank() || mode.isBlank()) return
        if (last.size > 4_000) last.clear()
        val g = !correction9865 && green9738(realizedPnlSol, realizedReturnPct, exitReason)
        last[key(mint, mode)] = Close(g, false)
        if (g) noted.incrementAndGet()
    }

    /** The coin's last close in [mode] was green: the blanket post-close skip does not apply to it. */
    fun lastCloseGreen9738(mint: String, mode: String): Boolean = last[key(mint, mode)]?.green == true

    /** True once per green close: the caller moves the row to probation now. */
    fun claimReturn9738(mint: String, mode: String): Boolean {
        val c = last[key(mint, mode)] ?: return false
        if (!c.green || c.returned) return false
        synchronized(c) { if (c.returned) return false; c.returned = true }
        return true
    }

    fun moved9738(ok: Boolean) { (if (ok) moved else refused).incrementAndGet() }

    fun line9738(): String = "greenExitReturn9738{greenCloses=${noted.get()} toProbation=${moved.get()} notMoved=${refused.get()} " +
        "rule=a coin sold in profit goes back to probation and is judged again; losses and safety exits keep their cooldowns}"

    internal fun resetForTest9738() { last.clear(); noted.set(0); moved.set(0); refused.set(0) }
}
