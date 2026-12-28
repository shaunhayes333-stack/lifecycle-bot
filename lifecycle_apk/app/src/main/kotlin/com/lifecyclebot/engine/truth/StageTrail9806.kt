package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9806 §STAGE_AT_THE_BUY_THE_HOLD_AND_THE_SELL (R267) — owner, 28 Dec 2026 23:14: "we have to have setup and stage at time of
 * buy, during hold and at time of sell". The buy row kept the stage the admission read; nothing read the coin's stage again while
 * it was held or when it was sold. The coin's lifecycle stage (TokenMetricStageRouter.laneFit, the reading the admission takes)
 * is now read at the buy, again while the position is held (each mark the per-coin exit reads, at most every [HOLD_EVERY_MS]),
 * and at the sell, and the SELL row carries all three with the buy's setup.
 */
object StageTrail9806 {
    internal data class Trail(val lane: String, val buyStage: String, val setup: String, val buyAtMs: Long,
                              @Volatile var holdStage: String, @Volatile var changes: Int, @Volatile var readAtMs: Long)

    private const val HOLD_EVERY_MS = 30_000L
    private const val CAP = 200
    private val trails = ConcurrentHashMap<String, Trail>()

    /** The coin's stage for [lane] now, from its TokenState; "UNREAD" when it cannot be read. */
    private fun stageNow(mint: String, lane: String): String = try {
        com.lifecyclebot.engine.BotService.status.tokens[mint]?.let {
            com.lifecyclebot.engine.TokenMetricStageRouter.laneFit(it, lane).stage.name
        }
    } catch (_: Throwable) { null } ?: "UNREAD"

    /** A LIVE buy of [mint] in [lane] on [setup] was called. */
    fun noteBuy(mint: String, lane: String, setup: String?, nowMs: Long) {
        if (trails.size >= CAP) trails.keys.minByOrNull { trails[it]?.buyAtMs ?: 0L }?.let { trails.remove(it) }
        val s = stageNow(mint, lane)
        trails[mint] = Trail(lane.uppercase(), s, setup?.ifBlank { null } ?: "-", nowMs, s, 0, nowMs)
    }

    /** The per-coin exit read a mark of a held [mint]: read its stage again, at most every [HOLD_EVERY_MS]. */
    fun hold(mint: String, nowMs: Long) {
        val t = trails[mint] ?: return
        if (nowMs - t.readAtMs in 0L until HOLD_EVERY_MS) return
        t.readAtMs = nowMs
        val s = stageNow(mint, t.lane)
        if (s != t.holdStage) { t.holdStage = s; t.changes++ }
    }

    /** Pure: the SELL row's piece. */
    internal fun line9806(buy: String, setup: String, hold: String, changes: Int, sell: String): String =
        " stage9806{buy=$buy hold=$hold(${changes}x) sell=$sell setup=$setup}"

    /** The sell of [mint] was called: its stage now, beside the buy's and the hold's. "" when the buy was not seen. */
    fun atSell(mint: String): String {
        val t = trails[mint] ?: return ""
        return line9806(t.buyStage, t.setup, t.holdStage, t.changes, stageNow(mint, t.lane))
    }
}
