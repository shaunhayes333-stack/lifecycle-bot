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
}
