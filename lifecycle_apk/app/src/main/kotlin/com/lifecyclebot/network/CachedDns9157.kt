package com.lifecyclebot.network

import okhttp3.Dns
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9157 §ONE_DNS_LOOKUP_PER_HOST_PER_MINUTES — deep dive (runtime), 17:34 report: the system resolver (getaddrinfo) was
 * 23.1 % of the sampled native time and the shared client (SharedHttpClient.base, ~120 callers) resolved every new
 * connection through it; only Jupiter used the cached resolver (CloudflareDns). A successful lookup is kept for
 * [TTL_MS_9157]; a failed lookup serves the last good answer for up to [STALE_MS_9157] (a resolver blip is not a dead host),
 * else fails as before.
 */
object CachedDns9157 : Dns {
    const val TTL_MS_9157 = 120_000L
    const val STALE_MS_9157 = 15L * 60_000L
    private class Entry(val addresses: List<InetAddress>, val atMs: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val staleServed = AtomicLong(0L)

    /** Pure: is an answer cached at [atMs] fresh at [nowMs]? */
    fun fresh9157(atMs: Long, nowMs: Long): Boolean = nowMs - atMs in 0L until TTL_MS_9157

    /** Pure: may an answer cached at [atMs] stand in for a failed lookup at [nowMs]? */
    fun staleUsable9157(atMs: Long, nowMs: Long): Boolean = nowMs - atMs in 0L until STALE_MS_9157

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val e = cache[hostname]
        if (e != null && fresh9157(e.atMs, now)) { hits.incrementAndGet(); return e.addresses }
        misses.incrementAndGet()
        return try {
            Dns.SYSTEM.lookup(hostname).also { if (it.isNotEmpty()) {
                if (cache.size > 512) cache.entries.removeIf { now - it.value.atMs > STALE_MS_9157 }
                cache[hostname] = Entry(it, now)
            } }
        } catch (t: java.net.UnknownHostException) {
            if (e != null && staleUsable9157(e.atMs, now)) { staleServed.incrementAndGet(); e.addresses } else throw t
        }
    }

    fun line9157(): String = "dnsCache9157[hosts=${cache.size} hits=${hits.get()} lookups=${misses.get()} staleServed=${staleServed.get()} ttlS=${TTL_MS_9157 / 1000}]"
}
