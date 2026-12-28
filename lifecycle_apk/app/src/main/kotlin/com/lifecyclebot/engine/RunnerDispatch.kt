package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/** Only the runner callback is coalesced. Independent emergency and receipt owners remain authoritative. */
internal class RunnerDispatch(private val retryMs: Long) {
    private data class Claim(val at: Long)
    private val claims = ConcurrentHashMap<String, Claim>()

    fun claim(key: String, now: Long): Boolean {
        if (claims.size > 2000) trim(now)
        val next = Claim(now)
        return claims.compute(key) { _, prior ->
            when {
                prior == null || now - prior.at >= retryMs -> next
                else -> prior
            }
        } === next
    }

    fun trim(now: Long) {
        claims.forEach { (key, old) -> if (now - old.at >= retryMs) claims.remove(key, old) }
    }
    fun clear() = claims.clear()
}
