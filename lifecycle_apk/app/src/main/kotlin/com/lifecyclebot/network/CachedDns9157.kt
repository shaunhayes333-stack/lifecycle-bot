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
 *
 * V5.0.9182 §AN_EXPIRED_ANSWER_IS_SERVED_WHILE_IT_IS_REFRESHED — owner, 2 Dec 11:32 on 5.0.9181: "choked to absolute shit no
 * buys getting thru". 11:26 report (52 min): the app method most often running was this lookup (17.0 % of the sampled running
 * stacks, 3.8 % at 9162) and the native call on top was the system resolver (android_getaddrinfo 19.8 %): every 120 s each
 * host's answer expired and every request to it waited on its own blocking getaddrinfo — the Jupiter quote the buy waits on
 * included (QUOTE_TRY -> QUOTE_OK avg 3.2 s, max 6.8 s; Warren 8.1 s; jupiter HTTP_599 48). An expired answer still inside
 * [STALE_MS_9157] is now returned at once and refreshed behind the call, one refresh per host at a time
 * ([serveStale9182]); only a host never resolved (or older than [STALE_MS_9157]) waits on the resolver.
 */
object CachedDns9157 : Dns {
    const val TTL_MS_9157 = 120_000L
    const val STALE_MS_9157 = 15L * 60_000L
    private class Entry(val addresses: List<InetAddress>, val atMs: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val staleServed = AtomicLong(0L)
    private val servedWhileRefreshing9182 = AtomicLong(0L)
    private val refreshing9182: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val refresher9182 by lazy {
        java.util.concurrent.Executors.newFixedThreadPool(2) { r -> Thread(r, "dns-refresh-9182").apply { isDaemon = true } }
    }

    /** Pure: is an answer cached at [atMs] fresh at [nowMs]? */
    fun fresh9157(atMs: Long, nowMs: Long): Boolean = nowMs - atMs in 0L until TTL_MS_9157

    /** Pure: may an answer cached at [atMs] stand in for a failed lookup at [nowMs]? */
    fun staleUsable9157(atMs: Long, nowMs: Long): Boolean = nowMs - atMs in 0L until STALE_MS_9157

    /** Pure (V5.0.9182): is an answer cached at [atMs] expired but still served at [nowMs] while it is refreshed? */
    fun serveStale9182(atMs: Long, nowMs: Long): Boolean = !fresh9157(atMs, nowMs) && staleUsable9157(atMs, nowMs)

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val e = cache[hostname]
        if (e != null && fresh9157(e.atMs, now)) { hits.incrementAndGet(); return e.addresses }
        if (e != null && serveStale9182(e.atMs, now)) {   // V5.0.9182 — answer now, refresh behind the call
            servedWhileRefreshing9182.incrementAndGet()
            refreshBehind9182(hostname)
            return e.addresses
        }
        // V5.0.9197 — one resolver call per host at a time: a cold host asked by many threads at once (5.0.9194 start, 17:57:
        //   75 hosts took 94 lookups while the network was DEGRADED) waits on the first call's answer instead of each calling it.
        synchronized(missLock9197(hostname)) {
            val again = cache[hostname]
            if (again != null && fresh9157(again.atMs, System.currentTimeMillis())) { joinedMiss9197.incrementAndGet(); return again.addresses }
            misses.incrementAndGet()
            return try {
                Dns.SYSTEM.lookup(hostname).also { if (it.isNotEmpty()) {
                    if (cache.size > 512) cache.entries.removeIf { now - it.value.atMs > STALE_MS_9157 }
                    cache[hostname] = Entry(it, System.currentTimeMillis())
                } }
            } catch (t: java.net.UnknownHostException) {
                if (e != null && staleUsable9157(e.atMs, now)) { staleServed.incrementAndGet(); e.addresses } else throw t
            }
        }
    }

    private val missLocks9197 = ConcurrentHashMap<String, Any>()
    private val joinedMiss9197 = AtomicLong(0L)
    private fun missLock9197(hostname: String): Any = missLocks9197.computeIfAbsent(hostname) { Any() }

    /** V5.0.9182 — one background refresh per host at a time; a failed refresh keeps the last good answer. */
    private fun refreshBehind9182(hostname: String) {
        if (!refreshing9182.add(hostname)) return
        try {
            refresher9182.execute {
                try {
                    val a = Dns.SYSTEM.lookup(hostname)
                    if (a.isNotEmpty()) cache[hostname] = Entry(a, System.currentTimeMillis())
                } catch (_: Throwable) {
                } finally { refreshing9182.remove(hostname) }
            }
        } catch (_: Throwable) { refreshing9182.remove(hostname) }
    }

    fun line9157(): String = "dnsCache9157[hosts=${cache.size} hits=${hits.get()} lookups=${misses.get()} staleServed=${staleServed.get()} " +
        "servedWhileRefreshing9182=${servedWhileRefreshing9182.get()} joinedMiss9197=${joinedMiss9197.get()} ttlS=${TTL_MS_9157 / 1000}]"
}
