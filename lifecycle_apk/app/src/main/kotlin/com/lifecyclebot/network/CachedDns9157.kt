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
 *
 * V5.0.9216 §A_SLOW_SYSTEM_RESOLVER_DOES_NOT_STOP_THE_BOT — 3 Dec 10:11 on 5.0.9215 (27.8 min, 0 trades): the app method most
 * often running was the refresh above (CachedDns9157.refreshBehind9182 31.5 % of the sampled running stacks, about one thread
 * inside the system resolver the whole session) with android_getaddrinfo on top of 43.3 % of them; it was 0.8 % on 3 Dec
 * 03:08 and absent at 04:51. In the same session: network8894 failingProviders=4 (jupiter 71 %, defillama 75 %,
 * jupiter_price_keyed 68 %, api.mainnet-beta 47 %, alchemy 32 % of calls unanswered), birth walks launched=1973 resolved=156
 * noRpcAnswer=781, MINT_AUTHORITY_PROOF_MISS InterruptedIOException=941, and the live buy refused 774 times on
 * WALLET_BLIND_8074. Two refresh threads each wait as long as getaddrinfo takes, so with 72 hosts expiring every 120 s a
 * resolver that answers in seconds leaves answers ageing; one older than [STALE_MS_9157] then made every request to its host
 * wait on the resolver itself.
 *  - A held answer, however old, is served at once and refreshed behind the call. Only a host never resolved waits.
 *  - A system lookup that fails or takes [SYS_SLOW_MS_9216] marks the system resolver slow for [SYS_SLOW_HOLD_MS_9216];
 *    while it is slow a refresh asks DNS over HTTPS first (CloudflareDns.doh9216: 1.1.1.1, 8.8.8.8, 9.9.9.9 by address, 3 s
 *    each) and the system resolver second. Otherwise the system resolver first and DNS over HTTPS when it fails.
 *  - A host whose refresh found nothing is not asked again for [RETRY_MS_9216].
 *  - Four refresh threads (was two). The status line carries the refresh outcomes and the oldest answer served.
 */
object CachedDns9157 : Dns {
    // V5.0.9975 — 10 minutes (was 2). 5.0.9973 (868 s): the refresh threads' getaddrinfo was 5.8 % of the app's running stacks,
    //   the most of any app method: every host the app talks to (about 72) asked the system resolver again every 2 minutes,
    //   though an answer past this age is still served at once and refreshed behind the call (V5.0.9182), and a host whose
    //   address changed answers its next connection from the refreshed answer. Each host is now asked a fifth as often.
    const val TTL_MS_9157 = 600_000L
    const val STALE_MS_9157 = 15L * 60_000L
    private class Entry(val addresses: List<InetAddress>, val atMs: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val servedWhileRefreshing9182 = AtomicLong(0L)
    private val refreshing9182: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val refresher9182 by lazy {
        com.lifecyclebot.util.IdleThreads9728.fixed(REFRESH_THREADS_9216) { r -> Thread(r, "dns-refresh-9182").apply { isDaemon = true } }
    }

    // ── V5.0.9216 ──
    const val REFRESH_THREADS_9216 = 4
    const val SYS_SLOW_MS_9216 = 1_500L
    const val SYS_SLOW_HOLD_MS_9216 = 60_000L
    const val RETRY_MS_9216 = 30_000L
    private val sysSlowUntilMs9216 = AtomicLong(0L)
    private val sysMaxMs9216 = AtomicLong(0L)
    private val retryAtMs9216 = ConcurrentHashMap<String, Long>()
    private val servedPastStale9216 = AtomicLong(0L)
    private val oldestServedMs9216 = AtomicLong(0L)
    private val refreshOk9216 = AtomicLong(0L)
    private val refreshFailed9216 = AtomicLong(0L)
    private val viaDoh9216 = AtomicLong(0L)
    private val sysSlowMarks9216 = AtomicLong(0L)

    /** Pure: does a system lookup that took [tookMs] (or [failed]) mark the system resolver slow? */
    fun slowLookup9216(tookMs: Long, failed: Boolean): Boolean = failed || tookMs >= SYS_SLOW_MS_9216

    /** Pure: which resolver a refresh asks first. */
    fun dohFirst9216(sysSlowUntilMs: Long, nowMs: Long): Boolean = nowMs < sysSlowUntilMs

    private fun system9216(hostname: String): List<InetAddress>? {
        val t0 = System.currentTimeMillis()
        val a = try { Dns.SYSTEM.lookup(hostname) } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        val took = now - t0
        if (took > sysMaxMs9216.get()) sysMaxMs9216.set(took)
        if (slowLookup9216(took, a.isNullOrEmpty())) { sysSlowUntilMs9216.set(now + SYS_SLOW_HOLD_MS_9216); sysSlowMarks9216.incrementAndGet() }
        return a?.takeIf { it.isNotEmpty() }
    }

    private fun doh9216(hostname: String): List<InetAddress>? =
        try { CloudflareDns.INSTANCE.doh9216(hostname).takeIf { it.isNotEmpty() }?.also { viaDoh9216.incrementAndGet() } } catch (_: Throwable) { null }

    /** One refresh: the faster resolver first, the other when it finds nothing; a miss is not asked again for [RETRY_MS_9216]. */
    private fun refreshOnce9216(hostname: String) {
        val found = if (dohFirst9216(sysSlowUntilMs9216.get(), System.currentTimeMillis())) doh9216(hostname) ?: system9216(hostname)
                    else system9216(hostname) ?: doh9216(hostname)
        val now = System.currentTimeMillis()
        if (found != null) { cache[hostname] = Entry(found, now); retryAtMs9216.remove(hostname); refreshOk9216.incrementAndGet(); saveSoon9798() }
        else { retryAtMs9216[hostname] = now + RETRY_MS_9216; refreshFailed9216.incrementAndGet() }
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
        if (e != null) {   // V5.0.9216 — a held answer, however old, is served while it is refreshed; only a host never resolved waits
            servedPastStale9216.incrementAndGet()
            val age = now - e.atMs
            if (age > oldestServedMs9216.get()) oldestServedMs9216.set(age)
            refreshBehind9182(hostname)
            return e.addresses
        }
        // V5.0.9197 — one resolver call per host at a time: a cold host asked by many threads at once (5.0.9194 start, 17:57:
        //   75 hosts took 94 lookups while the network was DEGRADED) waits on the first call's answer instead of each calling it.
        synchronized(missLock9197(hostname)) {
            val again = cache[hostname]
            if (again != null && fresh9157(again.atMs, System.currentTimeMillis())) { joinedMiss9197.incrementAndGet(); return again.addresses }
            misses.incrementAndGet()
            // V5.0.9216 — the caller's thread asks the system resolver only (7528: DNS over HTTPS is not interruptible by a call
            //   timeout); a host it cannot name is resolved behind the call, so the next request finds the answer
            val t0 = System.currentTimeMillis()
            return try {
                Dns.SYSTEM.lookup(hostname).also { if (it.isNotEmpty()) {
                    if (cache.size > 512) cache.entries.removeIf { now - it.value.atMs > STALE_MS_9157 }
                    cache[hostname] = Entry(it, System.currentTimeMillis())
                    saveSoon9798()
                } }.also { noteColdLookup9216(System.currentTimeMillis() - t0, it.isEmpty()); coldLookups9798.incrementAndGet() }
            } catch (t: java.net.UnknownHostException) {
                noteColdLookup9216(System.currentTimeMillis() - t0, true)
                refreshBehind9182(hostname)
                throw t
            }
        }
    }

    private val missLocks9197 = ConcurrentHashMap<String, Any>()
    private val joinedMiss9197 = AtomicLong(0L)
    private fun missLock9197(hostname: String): Any = missLocks9197.computeIfAbsent(hostname) { Any() }

    private fun noteColdLookup9216(tookMs: Long, failed: Boolean) {
        if (tookMs > sysMaxMs9216.get()) sysMaxMs9216.set(tookMs)
        if (slowLookup9216(tookMs, failed)) { sysSlowUntilMs9216.set(System.currentTimeMillis() + SYS_SLOW_HOLD_MS_9216); sysSlowMarks9216.incrementAndGet() }
    }

    /** V5.0.9182 — one background refresh per host at a time; a failed refresh keeps the last good answer. */
    private fun refreshBehind9182(hostname: String) {
        if ((retryAtMs9216[hostname] ?: 0L) > System.currentTimeMillis()) return   // V5.0.9216 — a miss is not asked again at once
        if (!refreshing9182.add(hostname)) return
        try {
            refresher9182.execute {
                try {
                    refreshOnce9216(hostname)
                } catch (_: Throwable) {
                } finally { refreshing9182.remove(hostname) }
            }
        } catch (_: Throwable) { refreshing9182.remove(hostname) }
    }

    /**
     * V5.0.9798 §THE_HOSTS_ARE_KNOWN_BEFORE_THE_FIRST_CALL (R260) — owner, 28 Dec 2026: "ok go" (plan step 3, the DNS fix). His
     * 16:20 report: 76 cold lookups over 63 hosts, the slowest 8,988 ms, each one a call (often in the decision pass) waiting on the
     * system resolver because the host had not been resolved since the app started. The hosts and their last answers are now
     * kept in the app's files ([FILE_9798], at most [MAX_HOSTS_9798], written at most every [SAVE_GAP_MS_9798] after a change);
     * at start they are loaded as held answers (served at once, as any held answer is) and every one is refreshed behind the
     * call straight away, so only a host this app has never named waits on the resolver.
     */
    private const val FILE_9798 = "dns_hosts_9798.txt"
    internal const val MAX_HOSTS_9798 = 256
    internal const val SAVE_GAP_MS_9798 = 5L * 60_000L
    @Volatile private var dir9798: java.io.File? = null
    private val lastSaveMs9798 = AtomicLong(0L)
    private val saveQueued9798 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val warmed9798 = AtomicLong(0L)
    private val coldLookups9798 = AtomicLong(0L)

    /** Pure (V5.0.9798): one host per line, its addresses as literals. */
    internal fun encode9798(hosts: Map<String, Pair<List<String>, Long>>): String = hosts.entries
        .sortedByDescending { it.value.second }.take(MAX_HOSTS_9798)
        .joinToString("\n") { (h, v) -> "$h\t${v.second}\t${v.first.joinToString(",")}" }

    // The writer uses hostAddress, never a name. Do not ask a resolver to parse a
    // damaged row. A string made of hex characters and dots can also be a hostname.
    internal fun literalBytes9798(ip: String): ByteArray? {
        if (ip.length !in 2..45) return null
        if (':' !in ip) {
            val octets = ip.split('.')
            if (octets.size != 4) return null
            return ByteArray(4) { i ->
                val n = octets[i].toIntOrNull() ?: return null
                if (n !in 0..255 || n.toString() != octets[i]) return null
                n.toByte()
            }
        }
        val text = if ('.' in ip) {
            val tail = literalBytes9798(ip.substringAfterLast(':')) ?: return null
            fun word(i: Int) = ((tail[i].toInt() and 255) * 256 + (tail[i + 1].toInt() and 255)).toString(16)
            ip.substringBeforeLast(':') + ":" + word(0) + ":" + word(2)
        } else ip
        val halves = text.split("::")
        if (halves.size > 2) return null
        val bytes = ByteArray(16)
        var used = 0
        for ((side, half) in halves.withIndex()) {
            if (half.isEmpty()) continue
            val words = half.split(':')
            used += words.size
            if (used > 8) return null
            var i = if (side == 0) 0 else 16 - words.size * 2
            for (word in words) {
                if (word.length !in 1..4 || !word.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                val value = word.toInt(16)
                bytes[i++] = (value ushr 8).toByte()
                bytes[i++] = value.toByte()
            }
        }
        return bytes.takeIf { if (halves.size == 1) used == 8 else used < 8 }
    }

    /** The writer stores hosts newest first. Apply its bound on restore too. */
    private fun <T : Any> decodeRows9798(
        lines: Sequence<String>, literal: (String) -> T?
    ): Map<String, Pair<List<T>, Long>> = lines.mapNotNull { line ->
        val f = line.split('\t')
        if (f.size != 3 || f[0].isBlank() || f[0].any { it.isWhitespace() }) return@mapNotNull null
        val at = f[1].toLongOrNull() ?: return@mapNotNull null
        val ips = f[2].split(',').mapNotNull(literal)
        if (ips.isEmpty()) null else f[0] to (ips to at)
    }.take(MAX_HOSTS_9798).toMap()

    internal fun decode9798(text: String): Map<String, Pair<List<String>, Long>> =
        decodeRows9798(text.lineSequence()) { ip -> ip.takeIf { literalBytes9798(it) != null } }

    /** At app start: load the kept hosts as held answers and refresh each behind the call. */
    fun warm9798(filesDir: java.io.File?) {
        dir9798 = filesDir ?: return
        try {
            refresher9182.execute {
                try {
                    val f = java.io.File(filesDir, FILE_9798)
                    if (!f.isFile) return@execute
                    val saved = f.useLines { decodeRows9798(it, ::literalBytes9798) }
                    for ((host, v) in saved) {
                        if (cache.containsKey(host)) continue
                        val addrs = v.first.map { InetAddress.getByAddress(host, it) }
                        if (cache.putIfAbsent(host, Entry(addrs, v.second)) != null) continue
                        warmed9798.incrementAndGet()
                        refreshBehind9182(host)
                    }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    private fun saveSoon9798() {
        val dir = dir9798 ?: return
        if (System.currentTimeMillis() - lastSaveMs9798.get() < SAVE_GAP_MS_9798 || !saveQueued9798.compareAndSet(false, true)) return
        try {
            refresher9182.execute {
                try {
                    lastSaveMs9798.set(System.currentTimeMillis())
                    val text = encode9798(cache.entries.associate { (h, e) -> h to (e.addresses.mapNotNull { it.hostAddress } to e.atMs) })
                    val tmp = java.io.File(dir, "$FILE_9798.tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(java.io.File(dir, FILE_9798))) tmp.delete()
                } catch (_: Throwable) {
                } finally { saveQueued9798.set(false) }
            }
        } catch (_: Throwable) { saveQueued9798.set(false) }
    }

    fun line9157(): String = "dnsCache9157[hosts=${cache.size} hits=${hits.get()} lookups=${misses.get()} " +
        "warmedAtStart9798=${warmed9798.get()} coldLookups9798=${coldLookups9798.get()} " +
        "servedWhileRefreshing9182=${servedWhileRefreshing9182.get()} joinedMiss9197=${joinedMiss9197.get()} ttlS=${TTL_MS_9157 / 1000} " +
        "refresh9216{ok=${refreshOk9216.get()} failed=${refreshFailed9216.get()} viaDoh=${viaDoh9216.get()} " +
        "systemSlowNow=${dohFirst9216(sysSlowUntilMs9216.get(), System.currentTimeMillis())} slowMarks=${sysSlowMarks9216.get()} systemMaxMs=${sysMaxMs9216.get()} " +
        "servedPastStale=${servedPastStale9216.get()} oldestServedS=${oldestServedMs9216.get() / 1000}}]"
}
