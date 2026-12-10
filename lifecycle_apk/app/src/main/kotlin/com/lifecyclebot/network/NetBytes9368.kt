package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

/**
 * V5.0.9368 §WHERE_THE_GIGABYTES_GO — owner, 10 Dec 18:05: "its using an absolute excessive amount of data. over 120 gig in
 * 2 days. thats unsustainable". The 16:15 report (5.0.9364) metered only the Helius websocket payloads (HeliusCreditEconomy7881
 * ws bytes, UTC day to 06:15 UTC): MINT_LOGS 2,492 MB, SMART_MONEY_STREAM 2,236 MB, HELIUS_TAPE_8307 2,188 MB, CURVE_TICKS 55 MB,
 * HELIUS_CURVE_8354 24 MB, CHAIN_LAUNCH 15 MB, GRAD_TICKS 3 MB — about 7.0 GB in 6.25 h (~27 GB a day of payload). No HTTP host,
 * no other socket (PumpPortal, DexScreener, Pyth) and no total the phone itself counts was in the report, so the rest of the 120 GB
 * had no owner. This meters it:
 *  - the app's own network total as Android counts it for the app (TrafficStats by uid: what the phone's data-usage screen bills),
 *  - every HTTP call through the shared client, by host, as bytes read off the wire (a network interceptor: before decompression),
 *  - every websocket / event stream by name, as payload characters received.
 * Measurement only.
 */
object NetBytes9368 {
    private class Row { val bytes = AtomicLong(0L); val calls = AtomicLong(0L) }
    private val rows = ConcurrentHashMap<String, Row>()
    @Volatile private var startedAtMs = System.currentTimeMillis()
    @Volatile private var uidRx0 = uidRx()
    @Volatile private var uidTx0 = uidTx()

    /** V5.0.9392 — the owner's Stop then Start begins the meters again (DataBudget9369.ownerRestart9392). */
    internal fun reset9392() { rows.clear(); startedAtMs = System.currentTimeMillis(); uidRx0 = uidRx(); uidTx0 = uidTx() }

    private fun uid(): Int = try { android.os.Process.myUid() } catch (_: Throwable) { -1 }
    private fun uidRx(): Long = try { android.net.TrafficStats.getUidRxBytes(uid()) } catch (_: Throwable) { -1L }
    private fun uidTx(): Long = try { android.net.TrafficStats.getUidTxBytes(uid()) } catch (_: Throwable) { -1L }

    /** [bytes] received on [key] in one call / frame. */
    fun note(key: String, bytes: Long) {
        if (bytes < 0L) return
        val r = rows[key] ?: rows.computeIfAbsent(key) { Row() }
        r.bytes.addAndGet(bytes); r.calls.incrementAndGet()
    }

    /** [key]'s (bytes, calls) so far. */
    internal fun row9368(key: String): Pair<Long, Long> = rows[key]?.let { it.bytes.get() to it.calls.get() } ?: (0L to 0L)

    /** A websocket / event-stream frame of [chars] payload characters on stream [name]. */
    fun ws(name: String, chars: Int) = note("ws:$name", chars.toLong())

    /** Pure: the meter key of an HTTP call to [host]. */
    internal fun httpKey9368(host: String): String = "http:" + host.lowercase().removePrefix("www.")

    /** Pure: MB per hour of [bytes] over [ms]. */
    internal fun mbPerHour9368(bytes: Long, ms: Long): Double = if (ms <= 0L || bytes < 0L) Double.NaN else bytes / 1_048_576.0 / (ms / 3_600_000.0)

    /** Network interceptor: the response body's wire bytes as the caller reads them, charged to its host. */
    object Wire : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val response = chain.proceed(chain.request())
            val key = httpKey9368(chain.request().url.host)
            val sent = try { chain.request().body?.contentLength() ?: 0L } catch (_: Throwable) { 0L }
            if (sent > 0L) rows.computeIfAbsent("$key:sent") { Row() }.bytes.addAndGet(sent)
            if (response.code == 101) { note("$key:upgrade", 0L); return response }   // a websocket handshake: its frames are metered by name
            val body = response.body ?: run { note(key, 0L); return response }
            return response.newBuilder().body(Counted(body, key)).build()
        }
    }

    private class Counted(private val inner: ResponseBody, private val key: String) : ResponseBody() {
        private var counted = 0L
        private var noted = false
        private val src: BufferedSource by lazy {
            object : ForwardingSource(inner.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val n = super.read(sink, byteCount)
                    if (n > 0L) counted += n
                    if (n < 0L) flush()
                    return n
                }
                override fun close() { flush(); super.close() }
            }.buffer()
        }
        private fun flush() { if (!noted) { noted = true; note(key, counted) } }
        override fun contentType() = inner.contentType()
        override fun contentLength() = inner.contentLength()
        override fun source(): BufferedSource = src
    }

    /** V5.0.9394 — the wire meter on its own report line (appended to this one it was cut at the brief's 900 characters). */
    fun wireLine9394(nowMs: Long = System.currentTimeMillis()): String {
        val rx = uidRx().let { if (it >= 0L && uidRx0 >= 0L) it - uidRx0 else -1L }
        val tx = uidTx().let { if (it >= 0L && uidTx0 >= 0L) it - uidTx0 else -1L }
        return try { WireSockets9391.statusLine9391(rx, tx, nowMs - startedAtMs) } catch (_: Throwable) { "wire9391[?]" }
    }

    fun statusLine9368(nowMs: Long = System.currentTimeMillis()): String {
        val ms = nowMs - startedAtMs
        val rx = uidRx().let { if (it >= 0L && uidRx0 >= 0L) it - uidRx0 else -1L }
        val tx = uidTx().let { if (it >= 0L && uidTx0 >= 0L) it - uidTx0 else -1L }
        val metered = rows.entries.filter { !it.key.endsWith(":sent") }.sumOf { it.value.bytes.get() }
        val top = rows.entries.sortedByDescending { it.value.bytes.get() }.take(16).joinToString(" ") { (k, r) ->
            "$k=${r.bytes.get() / 1_048_576}MB/${r.calls.get()}"
        }.ifBlank { "-" }
        fun mb(b: Long) = if (b < 0L) "-" else "${b / 1_048_576}MB"
        fun ph(b: Long) = mbPerHour9368(b, ms).let { if (it.isFinite()) "%.0fMB/h".format(java.util.Locale.US, it) else "-" }
        return "netBytes9368[upS=${ms / 1000} appRx=${mb(rx)} (${ph(rx)}) appTx=${mb(tx)} (${ph(tx)}) metered=${mb(metered)} (${ph(metered)}) " +
            "top{$top} rule=appRx/appTx = the phone's own count for this app since start (TrafficStats); http = wire bytes per host " +
            "(before decompression); ws = payload chars per stream; measurement only]"
    }
}
