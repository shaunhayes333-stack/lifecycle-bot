package com.lifecyclebot.engine.truth

/**
 * V5.0.9893 §EACH_LANE_READS_THE_COIN_S_OWN_TRADES (R910-R913) — owner, 30 Dec 2026: "start all 5 now"; standing rules
 * "never grade AATE ... from aggregate data; work per token" and "we don't kill things, we make them work properly".
 *
 * Lanes review of 30 Dec (report aate_pipeline_20261229_044641.txt, build 5.0.9842), coin by coin, at each coin's first
 * lane read:
 *  - 9ZhVhB (+1544 %): read 22 s before its first recorded print with 2 buys on its tape; MOONSHOT scored 21 (volume
 *    unread = 0 points, buy share unread = 0 points), SHITCOIN failed confidence (-8 per unread input), EXPRESS 0.0 %.
 *    Its run started at ~9 min (x1.99 at 10 m, x13.4 at 20 m, peak x19.4 at 29 m 40 s). No lane read it again.
 *  - Starknet (+858 %): 3 buys at its read; flat to 10 m, x8.25 at 20 m. SHITCOIN 13 < 15, EXPRESS -4.1 % "no continuation".
 *  - HNzERF (+803 %), 6E2mMA (+1015 %): EXPRESS "NO_CONTINUATION 0.4 % / 0.3 %" on 2 and 1 prints; both ran from 1-5 min.
 *  - 6n4ev4 (+2459 %): read at x3.33 with 63 buys / 48 sells, 36.9 SOL bought / 25.7 SOL sold, the last minute 28.0 SOL
 *    bought against 13.9 sold. MOONSHOT refused near_high_8555 (at its high after +221 %), SHITCOIN scored 6 (the
 *    momentum and overheat bands, set from other coins' closes, docked it 40 points). It went x187.
 *
 * This is the one read of a coin's OWN executed prints that those lanes now share: the last [WINDOW_MS_9893] of its
 * venue's executed prints (TradeTape8100.prints8128), with the SOL each side traded in the window and in its last
 * minute. Fewer than [TradeTape8100.MIN_TRADES_BP] prints is UNREAD — the tape's own minimum to state a buy share — and
 * an unread input is a wait that the coin's next print answers (R910, InputLanded9411.TAPE_9411), never a no. A read
 * tape says who is taking the move now: BUYERS when the buy side traded at least the sell side's SOL over the window
 * and in its last minute, else SELLERS. Nothing is averaged over other coins and no value is filled in.
 */
object OwnTape9893 {
    internal const val WINDOW_MS_9893 = TradeTape8100.BP_WINDOW_MS
    internal const val LAST_MINUTE_MS_9893 = 60_000L

    enum class Control9893 { UNREAD, BUYERS, SELLERS }

    data class Read9893(
        val prints: Int, val buys: Int, val sells: Int,
        val buySol: Double, val sellSol: Double,
        val lastMinuteBuySol: Double, val lastMinuteSellSol: Double,
        val firstPriceSol: Double, val lastPriceSol: Double,
    ) {
        val read: Boolean get() = prints >= TradeTape8100.MIN_TRADES_BP
        val control: Control9893 get() = control9893(this)
        /** The coin's own move across the window (first print to last), or null when unread. */
        val windowChangePct: Double? get() =
            if (read && firstPriceSol.isFinite() && firstPriceSol > 0.0 && lastPriceSol.isFinite() && lastPriceSol > 0.0)
                (lastPriceSol / firstPriceSol - 1.0) * 100.0 else null
        /** SOL traded on both sides in the window. */
        val tradedSol: Double get() = buySol + sellSol
    }

    private val EMPTY_9893 = Read9893(0, 0, 0, 0.0, 0.0, 0.0, 0.0, Double.NaN, Double.NaN)

    /** Pure: who is taking the coin's move now, from its own read. */
    fun control9893(r: Read9893): Control9893 = when {
        !r.read -> Control9893.UNREAD
        r.buySol >= r.sellSol && r.lastMinuteBuySol >= r.lastMinuteSellSol -> Control9893.BUYERS
        else -> Control9893.SELLERS
    }

    /** Pure: the read of [prints] (oldest first, one venue's executed prints) at [nowMs]. Price-only marks are not trades. */
    fun of9893(prints: List<TradeTape8100.Print8128>, nowMs: Long): Read9893 {
        var n = 0; var buys = 0; var sells = 0
        var buySol = 0.0; var sellSol = 0.0; var lastBuy = 0.0; var lastSell = 0.0
        var first = Double.NaN; var last = Double.NaN
        for (p in prints) {
            if (p.priceOnly) continue
            val age = nowMs - p.atMs
            if (age !in 0L..WINDOW_MS_9893) continue
            val sol = if (p.sol.isFinite() && p.sol > 0.0) p.sol else continue
            n++
            if (p.isBuy) { buys++; buySol += sol } else { sells++; sellSol += sol }
            if (age <= LAST_MINUTE_MS_9893) { if (p.isBuy) lastBuy += sol else lastSell += sol }
            if (p.priceSol.isFinite() && p.priceSol > 0.0) { if (!first.isFinite()) first = p.priceSol; last = p.priceSol }
        }
        return Read9893(n, buys, sells, buySol, sellSol, lastBuy, lastSell, first, last)
    }

    /** The coin's own read now (EMPTY when the tape holds nothing for it). */
    fun read9893(mint: String, nowMs: Long = System.currentTimeMillis()): Read9893 = try {
        of9893(TradeTape8100.prints8128(mint, nowMs, WINDOW_MS_9893), nowMs)
    } catch (_: Throwable) { EMPTY_9893 }

    /**
     * Pure: the 5-minute volume score on the one scale the native lanes read it on (DataOrchestrator wrote it from the
     * DexScreener 5 m USD volume; V5.0.9893 the same band reads a coin's own tape volume when no provider stated one).
     */
    fun volumeBand9893(volume5mUsd: Double): Double = when {
        volume5mUsd > 50_000 -> 90.0
        volume5mUsd > 20_000 -> 75.0
        volume5mUsd > 10_000 -> 60.0
        volume5mUsd > 5_000 -> 45.0
        else -> 30.0
    }

    /** Pure: the coin's own 5-minute volume score, or null when its tape is unread or SOL/USD is unknown. */
    fun ownVolumeScore9893(r: Read9893, solUsd: Double): Double? =
        if (r.read && solUsd.isFinite() && solUsd > 0.0) volumeBand9893(r.tradedSol * solUsd) else null

    /** The one wait reason a lane gives when the coin's own tape could still change its answer (R910; DATA class). */
    fun waitReason9893(lane: String, detail: String): String = "OWN_TAPE_UNOBSERVED_DEFER_R910:$lane:${detail.take(60)}"

    /** Pure: is [reason] a wait on the coin's own tape (answered by its next print)? */
    fun tapeWait9893(reason: String?): Boolean {
        val r = reason?.uppercase().orEmpty()
        return r.contains("OWN_TAPE_UNOBSERVED_DEFER") || r.contains("MOMENTUM_UNOBSERVED_DEFER")
    }

    /**
     * Pure (R910): a lane that came out below its bar with inputs still unread answers WAIT when those inputs at their
     * best could carry it over the bar; a score that cannot reach it even then is a refusal on what was read.
     */
    fun waitsOnUnread9893(score: Int, bar: Int, unreadPotential: Int): Boolean =
        unreadPotential > 0 && score < bar && score + unreadPotential >= bar
}
