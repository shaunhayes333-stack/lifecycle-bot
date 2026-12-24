package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9727 (repair order P1-10) — the owner's own buy or sale is not a result of the bot's.
 *
 * The finished-trade bus marked every settled close trainable, so a coin the owner bought or sold by hand raised or lowered the
 * lane, setup, score band and exit records of a bot that had not made that choice; only learners with a manual check of their own
 * were spared. The manual BUY button did not even leave a mark: its entry was stored under the coin's scanner source.
 *
 * The button now marks the coin, the entry record keeps the mark in its source ([SOURCE_9727], persisted with it), and the bus
 * publishes a manual buy or a manual sale as not trainable. Cash accounting is untouched, and an owner's sale of a coin the bot
 * bought is still followed in its own books (ExitRegret7752, 9648).
 */
object ManualTrade9727 {
    private const val SOURCE_9727 = "MANUAL_BUY_9727"
    const val WHY_9727 = "MANUAL_TRADE_9727"
    private const val CLICK_TO_FILL_MS_9727 = 180_000L
    private val clicks = ConcurrentHashMap<String, Long>()

    fun clicked9727(mint: String, nowMs: Long = System.currentTimeMillis()) {
        clicks.entries.removeIf { nowMs - it.value > CLICK_TO_FILL_MS_9727 }
        clicks[mint] = nowMs
    }

    /** The entry source to store: the mark when the owner's click opened this coin, the source as given otherwise. */
    fun sourceFor9727(mint: String, source: String, nowMs: Long = System.currentTimeMillis()): String {
        val at = clicks[mint] ?: return source
        if (nowMs - at !in 0L..CLICK_TO_FILL_MS_9727) return source
        return if (source.isBlank()) SOURCE_9727 else "$SOURCE_9727:$source"
    }

    /** Pure: the owner opened or closed this position. */
    fun ownersTrade9727(exitReason: String, entrySource: String): Boolean =
        ExitEvidence9483.manual(exitReason) || entrySource.startsWith(SOURCE_9727)
}
