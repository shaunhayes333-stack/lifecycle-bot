package com.lifecyclebot.engine.truth

/**
 * V5.0.9508 — a dead-feed clock that starts no earlier than this bot session.
 *
 * 14 Dec (9504 start, 11:18 Brisbane): three live positions restored after the app had been
 * down for about six hours (LOOKSMAX, EU5eoL, UOX) were sold within 24 s of start as
 * data_quality_stale_feed_evict_feedAge348-349m. Their last price tick was from before the
 * outage (priceAge 20,930-20,946 s), so the sell was decided on the age of a price the bot
 * could not have refreshed while it was not running, before the startup sweep or any normal
 * exit had read a current price.
 *
 * The feed is "dead" only once it has been silent while the bot was running. The anchor is
 * the latest of the last tick, the entry and the session start. A position whose feed stays
 * silent for the full window after a restart still evicts exactly as before; a position that
 * gets a fresh tick is handled by its ordinary stops, locks and the startup hard-floor sweep.
 * With no known session start (0) the result is the previous calculation unchanged.
 */
object StaleFeedAnchor9508 {
    /**
     * Pure: milliseconds the price feed has been silent during this session, or null when the
     * position has no price timestamp yet (unknown is not stale, V5.0.3843).
     */
    fun feedAgeMs(lastPriceUpdateMs: Long, entryTimeMs: Long, sessionStartMs: Long, nowMs: Long): Long? {
        if (lastPriceUpdateMs <= 0L) return null
        var anchor = maxOf(lastPriceUpdateMs, entryTimeMs)
        if (sessionStartMs in 1L..nowMs) anchor = maxOf(anchor, sessionStartMs)
        return (nowMs - anchor).coerceAtLeast(0L)
    }

    /** Pure: true when the session anchor, not the feed itself, shortened the silent time. */
    fun heldForSession(lastPriceUpdateMs: Long, entryTimeMs: Long, sessionStartMs: Long, nowMs: Long): Boolean {
        if (lastPriceUpdateMs <= 0L || sessionStartMs !in 1L..nowMs) return false
        return sessionStartMs > maxOf(lastPriceUpdateMs, entryTimeMs)
    }
}
