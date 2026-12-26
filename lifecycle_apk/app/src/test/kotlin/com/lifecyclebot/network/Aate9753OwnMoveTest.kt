package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.PrintWitness8750
import com.lifecyclebot.engine.truth.PrintWitness8750.Moved9753
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9753 (R234) — a trade that proves its own move is taped at once, up or down; a wrong price still is not. */
class Aate9753OwnMoveTest {
    private val pw = PrintWitness8750
    private val k = 30.0 * 1.073e9
    private val t0 = 1_797_496_860_000L
    private fun price(v: Double) = v * v / k

    /** A curve trade that moves the virtual SOL from [v0] to [v1]: (price after, SOL, tokens). */
    private fun curve(v0: Double, v1: Double) = Triple(price(v1), Math.abs(v1 - v0), Math.abs(k / v0 - k / v1))

    private fun based(v: Double, at: Long = t0) = PrintWitness8750.Consensus8800().also { c ->
        for (i in 0 until 6) assertTrue(pw.consensus8800(c, price(v + i * 0.02), at + i * 1_000L, sig = "b$i", wallet = "w$i"))
    }

    @Test fun oneBuyThatTakesTheCurveIsReadAtOnce() {
        // 5oyBbw, 130 s after birth: 64.2 SOL in one buy, 46.9 -> 111.1 virtual SOL
        val c = based(46.9); val at = t0 + 6_000L
        val (p, sol, tokens) = curve(46.9, 111.1)
        val m = pw.curveMove9753(p, sol, tokens)!!
        assertEquals("it states the price it started from", price(46.9), m.before, price(46.9) * 1e-9)
        assertTrue(pw.ownMove9753(c, p, m, at))
        pw.restart9753(c, m.after, at)
        assertTrue("the next small trade fits", pw.consensus8800(c, price(110.9), at + 1_000L, sig = "n", wallet = "n"))
        assertFalse("and the old price is now the stray one", pw.consensus8800(c, price(46.9), at + 2_000L, sig = "o", wallet = "o"))
    }

    @Test fun oneSaleThatEmptiesTheCurveIsReadAtOnce() {
        val c = based(97.0); val (p, sol, tokens) = curve(97.0, 34.0)
        assertTrue(p / price(97.0) < 1.0 / 3.0)
        assertTrue(pw.ownMove9753(c, p, pw.curveMove9753(p, sol, tokens)!!, t0 + 6_000L))
    }

    @Test fun aWrongPriceProvesNothing() {
        val c = based(46.9); val at = t0 + 6_000L; val now = price(47.0)
        fun own(p: Double, sol: Double, tokens: Double, atMs: Long = at) = pw.curveMove9753(p, sol, tokens)?.let { pw.ownMove9753(c, p, it, atMs) } == true
        assertFalse("a decimal error is off at the start too", own(now * 1_000, 0.05, 0.05 / (now * 1_000)))
        assertFalse("a stuck quote beside a real trade", own(now / 7, 0.05, 0.05 / now))
        assertFalse("a high quote beside a real trade", own(now * 7, 0.05, 0.05 / now))
        assertFalse("an ordinary trade restarts nothing", own(now, 0.05, 0.05 / now))
        assertNull(pw.curveMove9753(now, 0.0, 10.0))
        val (p, sol, tokens) = curve(46.9, 111.1)
        assertFalse("a late replay is not news", own(p, sol, tokens, t0 + 2_000L))
        assertFalse("no consensus, nothing to prove", pw.ownMove9753(PrintWitness8750.Consensus8800(), p, pw.curveMove9753(p, sol, tokens)!!, at))
    }

    @Test fun theLiveCheckTapesItAndTheTradesAfterIt() {
        val mint = "Own9753LiveCheckMint1111111111111111111pump"; val B = PrintWitness8750.Basis.RESERVES
        fun check(v0: Double, v1: Double, i: Int): PrintWitness8750.Verdict {
            val (p, sol, tokens) = curve(v0, v1); return pw.check8750(mint, p, sol, tokens, t0 + i * 1_000L, t0 + i * 1_000L, B, "T", "s$i", "w$i")
        }
        for (i in 0 until 6) assertEquals(PrintWitness8750.Verdict.RESERVES, check(46.9 + i * 0.02, 46.9 + (i + 1) * 0.02, i))
        assertEquals(PrintWitness8750.Verdict.RESERVES, check(47.02, 111.1, 6))
        assertEquals(PrintWitness8750.Verdict.RESERVES, check(111.1, 110.95, 7))
        assertEquals("and the dump after it", PrintWitness8750.Verdict.RESERVES, check(110.95, 46.0, 8))
        assertEquals(PrintWitness8750.Verdict.RESERVES, check(46.0, 46.1, 9))
        val wrong = price(46.1) * 1_000
        assertEquals(PrintWitness8750.Verdict.OUT_OF_BAND, pw.check8750(mint, wrong, 0.05, 0.05 / wrong, t0 + 10_000L, t0 + 10_000L, B, "T", "s10", "w10"))
    }

    // ── a graduated coin's pool: the event names the reserves before the swap ──

    private fun event(buy: Boolean, base: Long, quote: Long, poolBase: Long, poolQuote: Long) = ByteArray(184).also { b ->
        fun le(v: Long, at: Int) { for (i in 0 until 8) b[at + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        (if (buy) byteArrayOf(103, -12, 82, 31, 44, -11, 119, 119) else byteArrayOf(62, 47, 55, 10, -91, 3, -36, 42)).copyInto(b)
        le(t0 / 1_000L, 8); le(base, 16); le(poolBase, 48); le(poolQuote, 56); le(quote, 64)
    }

    @Test fun aSaleThatTakesMostOfAPoolIsReadable() {
        // 85 SOL against 200M tokens; 400M sold in one go pays 56.7 SOL and leaves the price at a ninth
        val q = 85e9; val b = 200e12; val s = 400e12; val out = q * s / (b + s)
        val ev = PumpSwapEvents8191.decode8191(event(false, s.toLong(), out.toLong(), b.toLong(), q.toLong()))
        assertNotNull("refused before 9753: its price is a third of the reserves before it", ev)
        assertEquals(out / 1e9, ev!!.sol, 1e-6)
        val before = 85.0 / 200e6
        assertEquals(before, ev.moved9753!!.before, before * 1e-6); assertEquals(before / 9.0, ev.moved9753!!.after, before * 1e-6)
        val c = PrintWitness8750.Consensus8800()
        for (i in 0 until 5) pw.consensus8800(c, before, t0 + i * 1_000L, sig = "p$i", wallet = "p$i")
        assertTrue(pw.ownMove9753(c, ev.sol / ev.tokens, ev.moved9753!!, t0 + 6_000L))
        val usdc = ev.inSol9100(6, 6, 0.01)!!
        assertEquals("the pool's price keeps the swap's units", ev.moved9753!!.before / (ev.sol / ev.tokens),
            usdc.moved9753!!.before / (usdc.sol / usdc.tokens), 1e-9)
    }

    @Test fun aPoolEventThatFitsNeitherPriceIsStillRefused() {
        assertNull(PumpSwapEvents8191.decode8191(event(false, 1_000_000_000L, 300_000_000L, 1_000_000_000_000L, 200_000_000_000L * 1)))
        assertNull(PumpSwapEvents8191.decode8191(event(true, 1_000_000_000L, 100_000_000L, 1_000_000_000_000L, 900_000_000_000L)))
        assertNotNull(PumpSwapEvents8191.decode8191(event(true, 1_000_000_000L, 100_000_000L, 1_000_000_000_000L, 100_000_000_000L)))
    }

    // ── one wallet's buy-out is not buyers arriving ──

    @Test fun aBuyoutOpensNoLaunchAndItsDumpClosesOne() {
        val cd = ChartDirection9607; val born = 1_798_340_000_000L
        fun run(vararg t: List<Double>) = TradeTape8100.TapeBuf9652(16, 800).let { q ->
            for ((s, px, sol, buy) in t) { val at = born + (s * 1_000).toLong(); q.insertOrdered(at, px, sol, buy > 0, false, 0, 0, at, 0.0, false, false) }
            cd.runOf9744(q, born + 200_000L)
        }
        val open = arrayOf(listOf(0.0, 6e-8, 12.0, 1.0), listOf(5.0, 6e-8, 0.1, 1.0), listOf(9.0, 6.1e-8, 0.2, 1.0))
        val out = run(*open, listOf(50.0, 3.2e-7, 58.0, 1.0), listOf(52.0, 3.2e-7, 0.1, 1.0))
        assertEquals("84CcPq-like: 58 SOL from one wallet", 0.4, out.outsideSol9751, 1e-9)
        assertEquals(cd.EARLY_REASON_9751, cd.earlyWait9751(out))
        val came = run(*open, listOf(20.0, 6.4e-8, 1.5, 1.0), listOf(25.0, 6.8e-8, 1.4, 1.0))
        assertNull("money from the market still opens it", cd.earlyWait9751(came))
        val dumped = run(*open, listOf(20.0, 6.4e-8, 1.5, 1.0), listOf(25.0, 6.8e-8, 1.4, 1.0), listOf(60.0, 2.0e-8, 9.0, 0.0))
        assertEquals("a dump counts in full", cd.EARLY_REASON_9751, cd.earlyWait9751(dumped))
    }
}
