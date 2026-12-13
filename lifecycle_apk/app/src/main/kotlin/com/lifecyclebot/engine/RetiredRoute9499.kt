package com.lifecyclebot.engine

/** Back off only a retired public read route, never all traffic to its
 * host. An ordinary missing mint, a quota or a private RPC is unrelated. */
internal class RetiredRoute9499 {
    private val until = java.util.concurrent.atomic.AtomicLongArray(4)

    fun key(host: String, path: String): Int {
        if (host != "swap-api.pump.fun" && host != "frontend-api-v3.pump.fun") return -1
        val swap = host == "swap-api.pump.fun"
        val prefix = if (swap) "/v2/coins/" else "/coins/"
        if (!path.startsWith(prefix)) return -1
        val end = path.indexOf('/', prefix.length).let { if (it < 0) path.length else it }
        if (end - prefix.length !in 32..44 || !(prefix.length until end).all { path[it].isLetterOrDigit() }) return -1
        val base = if (swap) 2 else 0
        return when (path.substring(end)) {
            "" -> base
            "/candles" -> base + 1
            else -> -1
        }
    }

    fun observe(id: Int, code: Int, detail: String, now: Long) {
        if (id !in 0..3) return
        if (code in 200..299) until.set(id, 0L)
        else if ((code == 410 && detail.contains("deprecat", true)) ||
                 (code == 404 && detail.contains("Cannot GET", true)))
            until.set(id, now + 15 * 60_000L)
    }

    fun remaining(id: Int, now: Long): Long =
        if (id in 0..3) (until.get(id) - now).coerceAtLeast(0L) else 0L

    companion object { val shared = RetiredRoute9499() }
}
