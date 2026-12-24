package com.lifecyclebot.engine.truth

/**
 * V5.0.9217 §A_FIRE_IS_JUDGED_FROM_ITS_OWN_PRINT — 3 Dec 10:11 (5.0.9215, 27.8 min, 0 trades), 19 armed launch fires:
 * 8 never asked for a fast-lane slot (the coin had no watch row), 6 ended CYCLE_EXIT:RETURNED_BEFORE_LANES, 1 V3_FATAL,
 * 1 not dispatched, 1 ran with no candidate; of the rest 5 were refused on TOP_HOLDER_CONCENTRATION and 4 on structure.
 * None landed. The same report counts the cycle's pre-lane returns: NO_PAIR=270, HARD_RUG=50.
 *
 * NO_PAIR is the cycle's exit for a coin with no hydrated pair and no price to build a stand-in pair from
 * (BotService.synthesizeFallbackPair needs ts.lastPrice > 0). A launch a fire has just seated has neither: its pair is
 * minutes away and nothing has written its price yet. The fire itself fired on a print whose price the tape holds.
 *
 *  - [usd9217]: the tape's newest observed price for a pump.fun coin, in USD, when it is at most [MAX_AGE_MS_9217] old.
 *    BotService.seedPriceFromTape9217 writes it (rank CHAIN, the print's own time) before a fast-lane pass when the coin
 *    has no price, so the pass builds its stand-in pair and reaches its lanes.
 *  - A pump.fun create now asks for the mint's supply at once (AdmissionBirth8144.noteCreateFrame8144), so a trigger
 *    seconds later has a verified cap and is seated instead of waiting in probation for that read.
 *  - The stamped pre-lane returns name themselves (NO_PAIR_9217, HARD_RUG_9217, DISTRIBUTION_FADE_9217, BLACKLIST_9217)
 *    in place of RETURNED_BEFORE_LANES, so the next fire trace says which one ended a fire.
 */
object FirePrice9217 {
    const val MAX_AGE_MS_9217 = 15_000L

    /** Pure: USD per token from a tape print in SOL, or null when the print is stale, in the future, or unpriced. */
    fun usd9217(priceSol: Double, solUsd: Double, printAtMs: Long, nowMs: Long): Double? {
        if (!priceSol.isFinite() || priceSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) return null
        if (nowMs - printAtMs !in -5_000L..MAX_AGE_MS_9217) return null
        return priceSol * solUsd
    }

    // ── V5.0.9223 §A_STALE_PRICE_IS_READ_FROM_THE_TAPE — 3 Dec 14:36 (5.0.9220): deferCause8700 MOONSHOT|PRICE_STALE=135,
    //    EXPRESS|PRICE_STALE=72, SHITCOIN|PRICE_STALE=58; the base pocket's waits PRICE_STALE=30. A LIVE candidate's price may
    //    be 30 s old (15 s for a hot launch); a pump.fun coin's own tape usually holds a newer print than the coin's written
    //    price, which only the price feeds refresh. The candidate is now built after the tape's newest print is written, when
    //    that print is newer than the written price and at most [MAX_AGE_MS_9217] old (DATA_MAP section 329). ──
    private val tapeRefreshed9223 = java.util.concurrent.atomic.AtomicLong(0L)
    fun tapeRefreshedCount9223(): Long = tapeRefreshed9223.get()

    /** Pure: should a print at [printAtMs] replace a price written at [writtenAtMs] (0 = none)? */
    internal fun newerPrint9223(printAtMs: Long, writtenAtMs: Long): Boolean = printAtMs > 0L && printAtMs > writtenAtMs

    /** CandidateAdmission8136.candidateFor8136: a pump.fun coin's price from its tape when the tape is newer. True when written. */
    fun refreshFromTape9223(ts: com.lifecyclebot.data.TokenState, nowMs: Long): Boolean = try {
        // V5.0.9726 — a paired coin's prints are taped in SOL at its quote asset's own chain rate: the same newest print prices it
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint)) false
        else {
            val last = TradeTape8100.lastPrint8360(ts.mint)
            val usd = last?.takeIf { newerPrint9223(it.second, ts.lastPriceUpdate) }
                ?.let { usd9217(it.first, com.lifecyclebot.engine.WalletManager.lastKnownSolPrice, it.second, nowMs) }
            if (last == null || usd == null) false
            else synchronized(ts) { TokenFacts.writePrice(ts, usd, "TAPE_PRINT_REFRESH_9223", TokenFacts.Rank.CHAIN, last.second) }
                .also { if (it) tapeRefreshed9223.incrementAndGet() }
        }
    } catch (_: Throwable) { false }
}
