package com.lifecyclebot.engine

/** One evaluation only. Desk votes clip this return value while the overall winner
 * uses the raw rank. Preserve the original addition order for displayed confidence. */
internal class SetupScorePass<T : Any> {
    var winner: T? = null
        private set
    private var rank = 0.0
    private var base = 0.0
    var internet = 0.0
        private set
    var regime = 0.0
        private set
    var risk = 0.0
        private set
    val confidence: Double get() = (base + (internet + regime + risk)).coerceIn(0.0, 100.0)

    fun offer(item: T, score: Double, online: Double, market: Double, defensive: Double): Double {
        val value = score + online + market + defensive
        if (winner == null || value.compareTo(rank) > 0) {
            winner = item
            rank = value
            base = score
            internet = online
            regime = market
            risk = defensive
        }
        return value
    }
}
