package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9380 §A_PUMP_FUN_COIN_IS_NOT_KEPT_OUT_BY_AN_LP_STAMP — owner, 10 Dec 21:52, after "the lp lock rule is wrong ... I
 * more so meant all the pumpfun coins we ignore" and "the goal is a meme trader capable of taking trades to make 25% wins all
 * the way to 1000x": "ok with all that context let's rebuild it".
 *
 * 9032 answers a pump.fun coin's LP question (the program holds the curve's SOL; at graduation the LP is burned), and 9352
 * stopped an unanswered proof being read as an unlocked pool. Two holes were left, both on the coins the bot ignores:
 *
 *  1. A refusal written BEFORE the proof landed (older builds, or the gap 9352 describes) stays written. The intake and
 *     safety paths stamp ScannerHardRejectStore for good, and "LP unlocked with low liquidity/holder/provider risk" is a true
 *     blacklist reason ("LP UNLOCKED"), so BannedTokens and TokenBlacklist keep the coin too. Nothing ever re-asks. Now a
 *     stamp, ban or block whose every hard finding is the LP lock question ([lpOnly9380]) is lifted the next time it is read,
 *     once the coin is proven pump.fun-made and not Mayhem (PumpFunCoin9032.lpByConstruction9032). Mayhem coins, coins the
 *     program did not make, and any stamp naming another finding (holders, authorities, honeypot, sell route) stand.
 *  2. A graduated coin without the "pump" suffix is proven only when RugCheck's market list carries its canonical PumpSwap
 *     pool (9363). The coin's own selected execution pool is now checked against the canonical address too ([ownPool9380]),
 *     so a graduated pump.fun coin is known as one from its own pool, not only when RugCheck answers. Being known also takes
 *     it out of the off-pump.fun thin-pool line (PreTradeHardGate offPumpThinLiq9127), which is for coins pump.fun did not make.
 *
 * Only the LP question changes. Depth, holders, authorities, RugCheck findings and every exit rule decide as before.
 */
object PumpLpStamps9380 {
    private val LP_BAND_9380 = Regex("^LP only \\d+% locked")
    internal const val LP_OVERLAY_9380 = "LP unlocked with low liquidity/holder/provider risk"
    private val PREFIXES_9380 = listOf("INTAKE_SAFETY_HARD_REJECT_4199:", "Safety:")

    private val stampsLifted = AtomicLong(0L)
    private val bansLifted = AtomicLong(0L)
    private val blocksLifted = AtomicLong(0L)
    private val keptMayhemOrUnproven = AtomicLong(0L)
    private val ownPoolProofs = AtomicLong(0L)

    /** Pure: is every hard finding in a stored refusal [reason] the LP lock question (the lock band or the unlocked overlay)? */
    fun lpOnly9380(reason: String): Boolean {
        var body = reason.trim()
        for (p in PREFIXES_9380) if (body.startsWith(p)) body = body.removePrefix(p).trim()
        val parts = body.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { LP_BAND_9380.containsMatchIn(it) || it.startsWith(LP_OVERLAY_9380) }
    }

    /** Pure: may a stored refusal be lifted — it names only the LP question and the coin is [proven] pump.fun-made, not Mayhem? */
    fun liftable9380(reason: String, proven: Boolean): Boolean = proven && lpOnly9380(reason)

    // V5.0.9894 (R900) — the LP lock question is a fresh launch's (LpFreshLaunch9894): a stored LP-only refusal written while
    //    the coin was young, or before its age was proven, is lifted once the coin is proven six hours old and not Mayhem.
    private fun proven9380(mint: String, nowMs: Long): Boolean =
        (try { PumpFunCoin9032.lpByConstruction9032(mint, nowMs) } catch (_: Throwable) { false }) ||
            (try { !LpFreshLaunch9894.applies9894(mint, nowMs) } catch (_: Throwable) { false })

    /** ScannerHardRejectStore / BannedTokens / TokenBlacklist: lift the refusal of [mint] with [reason] now? [where] counts it. */
    fun lift9380(mint: String, reason: String, where: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank() || !lpOnly9380(reason)) return false
        if (!proven9380(mint, nowMs)) { keptMayhemOrUnproven.incrementAndGet(); return false }
        when (where) {
            "STAMP" -> stampsLifted.incrementAndGet()
            "BAN" -> bansLifted.incrementAndGet()
            else -> blocksLifted.incrementAndGet()
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_LP_REFUSAL_LIFTED_9380_$where") } catch (_: Throwable) {}
        try {
            com.lifecyclebot.engine.ForensicLogger.lifecycle("PUMP_LP_REFUSAL_LIFTED_9380",
                "mint=${mint.take(10)} where=$where was=${reason.take(120)} rule=pump.fun-made or proven 6 h+ old, not Mayhem: the LP question is answered")
        } catch (_: Throwable) {}
        return true
    }

    /** LiquidityOwnership8522 / TokenSafetyChecker: is [pool], the coin's own selected pool, its canonical PumpSwap pool? */
    fun ownPool9380(mint: String, pool: String): Boolean {
        if (mint.isBlank() || pool.isBlank()) return false
        val yes = try { PumpFunCoin9032.canonicalMarket9363(mint, listOf(pool)) } catch (_: Throwable) { false }
        if (yes) ownPoolProofs.incrementAndGet()
        return yes
    }

    fun statusLine9380(): String = "pumpLpStamps9380[stampsLifted=${stampsLifted.get()} bansLifted=${bansLifted.get()} " +
        "blocksLifted=${blocksLifted.get()} keptMayhemOrUnproven=${keptMayhemOrUnproven.get()} ownPoolChecks=${ownPoolProofs.get()} " +
        "rule=a refusal that names only the LP lock question is lifted for a pump.fun-made coin that is not Mayhem; a graduated " +
        "coin's own pool at its canonical PumpSwap address proves its origin]"
}
