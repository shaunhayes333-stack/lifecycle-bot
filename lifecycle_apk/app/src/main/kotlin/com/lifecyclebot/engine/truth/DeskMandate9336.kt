package com.lifecyclebot.engine.truth

/**
 * V5.0.9336 — each named desk's own trade-1 target and stop (percent, both positive), as its trader declares them
 * (DESK_TARGET_PCT_9336 / DESK_STOP_PCT_9336 on each trader). Held here as plain numbers so FieldManual7715.mandateFor stays
 * pure (the Cortex JVM harness compiles it without the Android traders); Aate9336LaneDesignTest pins every pair to its trader,
 * so a trader that changes its contract fails the build until this row follows.
 */
object DeskMandate9336 {
    const val SHITCOIN_TARGET = 25.0; const val SHITCOIN_STOP = 10.0
    const val SNIPER_TARGET = 50.0; const val SNIPER_STOP = 12.0
    const val MANIPULATED_TARGET = 20.0; const val MANIPULATED_STOP = 11.0
    const val EXPRESS_TARGET = 30.0; const val EXPRESS_STOP = 8.0
    const val DIP_TARGET = 20.0; const val DIP_STOP = 12.0
    const val QUALITY_TARGET = 25.0; const val QUALITY_STOP = 8.0
    const val BLUECHIP_TARGET = 25.0; const val BLUECHIP_STOP = 8.0
    const val CASH_TARGET = 15.0; const val CASH_STOP = 8.0

    /**
     * V5.0.9338 §THE_PAPER_BOOK_BANKS_ON_EACH_DESKS_OWN_LADDER — owner, 8 Dec: "hundreds of winning trades between 25% and
     * 200% a week". The paper meme book (the record every gate and pocket reads) walked one shared ladder for every meme
     * lane: first slice at +100 %. Each trader's own ladder starts far lower (ShitCoinTraderAI PARTIAL_TAKE_LADDER_8527 +20 /
     * +50 at 25 %; ManipulatedTraderAI +20 / +50 at 20 %; ShitCoinExpress +30 / +50 at 20 %), and 9336 let those act at the live sell doors. In paper a coin that ran +60 %
     * and came back banked nothing, so the book graded each desk on exits it does not trade. The desk's own rungs under
     * +100 % (gross %, fraction of the holding); from +100 % the shared runner ladder is unchanged.
     * MOONSHOT is not a contract lane (RunnerExitProfile7277.contractLane8468): live holds its early takes, so it has none here. Pinned to the traders by test.
     */
    private val EARLY_RUNGS_9338: Map<String, List<Pair<Double, Double>>> = mapOf(
        "SHITCOIN" to listOf(20.0 to 0.25, 50.0 to 0.25),
        "MANIPULATED" to listOf(20.0 to 0.20, 50.0 to 0.20),
        "EXPRESS" to listOf(30.0 to 0.20, 50.0 to 0.20),
    )
    private val ladders9338 = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Double, Double>>>()
    /** Pure: [lane]'s own early rungs followed by [shared] (the runner ladder); [shared] itself for a lane with none. */
    fun ladder9338(lane: String?, shared: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val l = CanonicalLaneIdentity6506.desk8392(lane)
        val early = EARLY_RUNGS_9338[l] ?: return shared
        return ladders9338.getOrPut(l) { early + shared.filter { it.first > early.last().first } }
    }
}
