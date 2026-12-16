package com.lifecyclebot.engine

import java.util.concurrent.Semaphore

/**
 * V5.0.9514 §SECOND_BUY_WHEN_FUNDED. The 22:01 capture's AUGHHH buy sat 9.3 s between call and send: 6.6 s of it was the
 * one-buy-at-a-time wallet mutex (MEME_LIVE_BUY_MUTEX, waits 150 ms) bouncing it while another buy built, sent and
 * confirmed; the ticket re-ran on the 2.5 s guard tick and again on release. The mutex exists so two buys cannot spend the
 * same SOL (V5.9.778: 15 buys against 0.107 SOL, "Insufficient funds"). This keeps that purpose and lets ONE more buy go
 * at once when the wallet's cached balance covers every buy in flight, this one, and a buffer of the larger of 0.01 SOL and
 * this stake for fees and rent. When a second buy is in flight, the first slot is checked the same way. Nothing else in
 * the buy changes; a buy that does not fit is deferred exactly as before.
 */
object WalletSpend9514 {
    private const val MIN_BUFFER_SOL_9514 = 0.01
    private val slot = Semaphore(1)
    private val lock = Any()
    private var reservedLamports = 0L
    private var inFlight = 0
    @Volatile private var holderMint = ""
    @Volatile private var concurrent = 0L
    @Volatile private var noFunds = 0L
    @Volatile private var primaryNoFunds = 0L
    @Volatile private var lastStakeSol = Double.NaN

    /** V5.0.9515 — the stake the wallet last reserved for a live buy (LearntBars9515's curve bar); NaN before any. */
    fun lastStake9515(): Double = lastStakeSol

    /** Pure: does [sizeSol] fit beside [reservedSol] already in flight, from [balanceSol], with the fee buffer? */
    fun fits9514(balanceSol: Double, reservedSol: Double, sizeSol: Double): Boolean =
        balanceSol.isFinite() && balanceSol > 0.0 && sizeSol.isFinite() && sizeSol > 0.0 && reservedSol.isFinite() &&
            balanceSol - reservedSol - sizeSol - maxOf(MIN_BUFFER_SOL_9514, sizeSol) >= 0.0

    private fun lamports(sol: Double) = (sol * 1_000_000_000L).toLong().coerceAtLeast(0L)

    /**
     * After the wallet mutex is taken. With nothing else in flight this only records the buy. With a second buy in
     * flight it must fit beside it; returns 0 when it does not (the caller gives the mutex back and defers).
     */
    fun onPrimary9514(mint: String, sizeSol: Double, balanceSol: Double): Long = synchronized(lock) {
        if (inFlight > 0 && !fits9514(balanceSol, reservedLamports / 1e9, sizeSol)) { primaryNoFunds++; return 0L }
        val l = lamports(sizeSol).coerceAtLeast(1L)
        reservedLamports += l; inFlight++; holderMint = mint; lastStakeSol = sizeSol
        l
    }

    /** When the mutex is busy: the one extra slot, only if the balance covers everything in flight. Returns 0 when not. */
    fun tryConcurrent9514(sizeSol: Double, balanceSol: Double): Long {
        if (!slot.tryAcquire()) return 0L
        synchronized(lock) {
            if (!fits9514(balanceSol, reservedLamports / 1e9, sizeSol)) { noFunds++; slot.release(); return 0L }
            val l = lamports(sizeSol).coerceAtLeast(1L)
            reservedLamports += l; inFlight++; concurrent++; lastStakeSol = sizeSol
            return l
        }
    }

    /** Give back a reservation from [onPrimary9514] or [tryConcurrent9514]. */
    fun release9514(reserved: Long, concurrentSlot: Boolean) {
        if (reserved <= 0L) return
        synchronized(lock) {
            reservedLamports = (reservedLamports - reserved).coerceAtLeast(0L)
            inFlight = (inFlight - 1).coerceAtLeast(0)
        }
        if (concurrentSlot) try { slot.release() } catch (_: Throwable) {}
    }

    /** The mint whose buy last took the wallet mutex, for a deferral's path. */
    fun holder9514(): String = holderMint

    fun line9514(): String = synchronized(lock) {
        "walletSpend9514{inFlight=$inFlight reservedSol=${"%.4f".format(java.util.Locale.US, reservedLamports / 1e9)} secondBuys=$concurrent " +
            "secondNoFunds=$noFunds firstHeldForSecond=$primaryNoFunds}"
    }
}
