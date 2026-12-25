package com.lifecyclebot.network

import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9726 §A_HELD_COIN_IS_NEVER_QUIET — owner, 24 Dec: "holds are meant to ne fluid and metrics and signal aware".
 *
 * [FreeTape9725] carries pump.fun's curve only. A coin that has moved to its PumpSwap pool was heard through the paid Helius
 * stream alone, which the credit budget cuts: replaying the owner's live lots, nearly every exit found no trade of the coin in
 * its last minute. The free node serves one coin's trades by its mint. Measured 24 Dec on three pools against the whole
 * PumpSwap stream: 228 of 235, 221 of 226 and 187 of 193 trades arrived.
 *
 * One socket, one subscription per held coin with a proven PumpSwap pool. Every older stream still runs; the tape drops a trade
 * two of them bring. A pool of another program is not decoded from its logs and stays with the parsed Helius stream.
 */
object HeldTape9726 {
    internal const val WIRE_ROW = "held-tape-9726"
    /** Tested on the free node with 40 and 120 subscriptions on one socket. */
    internal const val MAX = 40

    /** Pure: the held coins this feed can carry. */
    internal fun wanted(held: Collection<String>, proven: (String) -> Boolean): Set<String> =
        held.asSequence().map { it.trim() }.filter { HeliusSolanaScope7819.isSolanaMint7819(it) && proven(it) }.distinct().take(MAX).toSet()

    /** What is subscribed on the present socket. No I/O; every call returns the messages to send. */
    internal class Subscriptions {
        private var ids = 0
        private var want: Set<String> = emptySet()
        private val asked = HashMap<Int, String>()
        private val live = HashMap<String, Long>()

        @Synchronized fun sync(mints: Set<String>): List<String> {
            want = mints
            val out = ArrayList<String>()
            for (m in live.keys.filter { it !in mints }) out.add(message("logsUnsubscribe", JSONArray().put(live.remove(m))))
            for (m in mints) if (m !in live && m !in asked.values) {
                val text = message("logsSubscribe", JSONArray().put(JSONObject().put("mentions", JSONArray().put(m)))
                    .put(JSONObject().put("commitment", "confirmed")))
                asked[ids] = m
                out.add(text)
            }
            return out
        }

        /** The node's answer to request [id]: a coin sold meanwhile is let go at once, a refused one is asked again at the next sync. */
        @Synchronized fun onReply(id: Int, subscription: Long?): String? {
            val m = asked.remove(id) ?: return null
            if (subscription == null) return null
            if (m !in want) return message("logsUnsubscribe", JSONArray().put(subscription))
            live[m] = subscription
            return null
        }

        @Synchronized fun closed() { asked.clear(); live.clear() }
        @Synchronized fun count(): Int = live.size
        private fun message(method: String, params: JSONArray): String =
            JSONObject().put("jsonrpc", "2.0").put("id", ++ids).put("method", method).put("params", params).toString()
    }

    private val subs = Subscriptions()
    private val client: OkHttpClient by lazy {
        SharedHttpClient.builder().socketFactory(WireSockets9391.named9725(WIRE_ROW))
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS).build()
    }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var open = false
    private var want: Set<String> = emptySet()
    private var failures = 0
    private var notBeforeMs = 0L
    private val opened = AtomicLong(); private val lost = AtomicLong(); private val trades = AtomicLong(); private val refused = AtomicLong()
    @Volatile private var lastEnd = "-"

    @Volatile private var held9729: List<String> = emptyList()

    /** V5.0.9729 — [mint]'s pool was just proven: a held coin is asked for now, not at the next ten-second round. */
    fun poolProven9729(mint: String) {
        val held = held9729
        if (mint.trim() in held) sync(held, System.currentTimeMillis())
    }

    /** [HeliusCurveTape8354.sync8354], every 10 s while the bot runs, with the coins held now. */
    @Synchronized fun sync(held: Collection<String>, nowMs: Long) {
        held9729 = held.map { it.trim() }
        want = wanted(held) { PumpSwapTape8307.hasProvenPool8801(it) || PumpSwapTape8307.canonicalPair9105(it) != null }
        val s = socket
        if (s == null) { if (want.isNotEmpty() && nowMs >= notBeforeMs) connect() }
        else if (want.isEmpty()) stop()
        else if (open) subs.sync(want).forEach { s.send(it) }
    }

    /** The bot stopped, or nothing is held that this feed can carry. */
    @Synchronized fun stop() {
        val s = socket ?: return
        socket = null; open = false; subs.closed()
        try { s.cancel() } catch (_: Throwable) {}
    }

    private fun connect() {
        opened.incrementAndGet()
        socket = try { client.newWebSocket(Request.Builder().url(OwnFeed9723.SOCKET_URL).build(), Listener) } catch (_: Throwable) { null }
    }

    @Synchronized private fun up(ws: WebSocket) {
        if (ws !== socket) { ws.cancel(); return }
        open = true
        subs.sync(want).forEach { ws.send(it) }
    }

    /** The node ends a connection after 25 s to some minutes. One that worked is replaced at once, one that did not waits longer each time. */
    @Synchronized private fun down(ws: WebSocket, why: String) {
        if (ws !== socket) return
        val worked = subs.count() > 0
        socket = null; open = false; subs.closed()
        lost.incrementAndGet(); lastEnd = why.take(48)
        PipelineHealthCollector.labelInc("HELD_TAPE_LOST_9726")
        if (worked) failures = 0 else failures++
        if (worked && want.isNotEmpty()) connect() else notBeforeMs = System.currentTimeMillis() + OwnFeed9723.freeRetryMs(failures)
    }

    /** Pure reader of one frame: (signature, logs) of a trade that landed, else null. */
    internal fun landed(o: JSONObject): Pair<String, List<String>>? {
        val v = o.optJSONObject("params")?.optJSONObject("result")?.optJSONObject("value") ?: return null
        if (!v.isNull("err")) return null
        val logs = v.optJSONArray("logs") ?: return null
        val sig = v.optString("signature")
        return if (sig.isBlank()) null else sig to List(logs.length()) { logs.optString(it) }
    }

    private object Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = up(webSocket)
        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val o = JSONObject(text)
                if (o.has("id") && !o.has("method")) {
                    val sub = (o.opt("result") as? Number)?.toLong()
                    if (sub == null && o.has("error")) refused.incrementAndGet()
                    subs.onReply(o.optInt("id", -1), sub)?.let { webSocket.send(it) }
                    return
                }
                val (sig, logs) = landed(o) ?: return
                trades.addAndGet(PumpSwapTape8307.onProgramLogs8307(sig, logs).toLong())
            } catch (_: Exception) { /* one unreadable frame never ends the feed */ }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            try { webSocket.close(1000, null) } catch (_: Throwable) {}
            down(webSocket, "CLOSE_$code")
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = down(webSocket, "FAIL_" + t.javaClass.simpleName)
    }

    fun statusLine(): String = "heldTape9726{open=$open coins=${subs.count()} newTrades=${trades.get()} opened=${opened.get()} lost=${lost.get()} " +
        "refused=${refused.get()} lastEnd=$lastEnd wireKB=${WireSockets9391.inBytes9725(WIRE_ROW) / 1024L} rule=every held coin with a PumpSwap pool, free}"
}
