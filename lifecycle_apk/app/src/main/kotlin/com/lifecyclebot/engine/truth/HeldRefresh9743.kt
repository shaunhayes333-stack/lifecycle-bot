package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** Pace venue reads separately from the router. A pending router quote may be for a larger,
 * pre-partial balance. This book tracks requests only, never prices, peaks or sell intents. */
internal class HeldRefresh9743 {
    private data class Ask(val id: String, val opened: Long, val remaining: BigInteger, val at: Long)
    private val recent = object : LinkedHashMap<String, Ask>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ask>?) = size > 256
    }

    @Synchronized
    fun claim(mint: String, id: String, opened: Long, remaining: BigInteger,
              observed: Long, now: Long, interval: Long): Boolean {
        if (mint.isBlank() || id.isBlank() || opened !in 1L..now || remaining.signum() <= 0 || interval <= 0L) return false
        if (observed in opened..now && now - observed < interval) return false
        val prior = recent[mint]
        if (prior != null) {
            if (now < prior.at || opened < prior.opened) return false
            if (prior.id == id && prior.opened == opened && remaining == prior.remaining && now - prior.at < interval) return false
        }
        recent[mint] = Ask(id, opened, remaining, now)
        return true
    }
}
