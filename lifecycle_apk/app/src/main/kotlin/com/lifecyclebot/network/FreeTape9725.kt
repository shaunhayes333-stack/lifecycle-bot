package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

/**
 * V5.0.9725 — every pump.fun trade from the free node, compressed, on its own socket. Owner, 24 Dec: "keep working on the late
 * picks", "build our own free data streams", "don't delete the old streams use the new ones and keep all functional".
 *
 * Why picks were late: the hunter scores a coin when a trade closes its bar, and trades reached the phone late. On the reports of
 * 23 and 24 Dec the median trade was 15 to 30 s behind the chain on the three runs with 10 to 15 connections dropped for a missed
 * pong, and under 5 s on the one run with none. Helius sends the program's log stream uncompressed (wireDeflate=off), and its byte
 * governor or a refused key switches the tape off for 30 minutes and more. The free node serves the same stream compressed.
 *
 * How it behaves: measured on 24 Dec from a Linux client, a connection starts about 1 s behind the chain, now and then slips to 5
 * to 11 s, and the node ends it after 25 s to some minutes. A second connection opened while the first was slipping delivered the
 * same trades 5 to 7 s earlier in three of five cases. So a slipping connection gets a successor, and is closed once it has
 * delivered every trade up to the successor's first one ([Relay]); the signature check drops what both brought.
 *
 * While it delivers it carries the program tape ([HeliusCurveTape8354.Transport8354.FREE_NODE]) and Helius is not asked for it, so
 * no credits are spent. When it does not, Helius, PumpPortal and the per-coin streams carry the tape exactly as before.
 */
object FreeTape9725 {
    private const val TAG = "FreeTape9725"
    /** This stream's own row in [WireSockets9391], so its compressed bytes are counted as they cross the wire. */
    internal const val WIRE_ROW = "free-tape-9725"
    private const val REQUEST_ID = 9725

    /** What [Relay] asks of the network. Neither call blocks. */
    interface Wire {
        fun open(id: Long)
        fun close(id: Long)
        /** Call [Relay.openIfNone] after [waitMs]. */
        fun wakeIn(waitMs: Long)
        /** Trades were missed: nothing read before may stand as the last one. */
        fun gap()
    }

    /**
     * Is a connection slipping behind the chain? [note] takes each trade's delay (chain second to arrival). The phone's clock may
     * be off, so the delay is read against the smallest one the connection showed in its first [BASELINE_MS].
     */
    class Slip {
        private var firstMs = 0L
        private var baseline = Long.MAX_VALUE
        private var lateSinceMs = 0L

        /** True when every trade for [LATE_FOR_MS] arrived more than [BEHIND_MS] later than the connection began. */
        fun note(delayMs: Long, nowMs: Long): Boolean {
            if (firstMs == 0L) firstMs = nowMs
            if (nowMs - firstMs <= BASELINE_MS && delayMs < baseline) baseline = delayMs
            if (delayMs - baseline <= BEHIND_MS) { lateSinceMs = 0L; return false }
            if (lateSinceMs == 0L) lateSinceMs = nowMs
            return nowMs - lateSinceMs >= LATE_FOR_MS
        }

        companion object {
            const val BASELINE_MS = 5_000L
            const val BEHIND_MS = 4_000L
            const val LATE_FOR_MS = 3_000L
        }
    }

    /** Which connections exist and when one takes over from another. No I/O of its own; every call is safe from any thread. */
    class Relay(private val wire: Wire) {
        private class Link(val id: Long, val openedMs: Long) {
            var firstSec = 0L
            var lastTradeMs = 0L
            /** Set once a successor delivers: this one ends after the trades of this second, or at [endByMs]. */
            var endAfterSec = 0L
            var endByMs = 0L
            val slip = Slip()
        }

        private val links = ArrayList<Link>(2)
        private var wanted = false
        private var ids = 0L
        private var failures = 0
        private var notBeforeMs = 0L
        private var lastOpenMs = 0L
        @Volatile private var lastTradeMs = 0L
        val opened = AtomicLong(); val lost = AtomicLong(); val handovers = AtomicLong(); val gaps = AtomicLong(); val quiet = AtomicLong()
        @Volatile var lastEnd = "-"; private set

        @Synchronized fun start() { wanted = true }

        @Synchronized fun stop() {
            wanted = false
            links.toList().forEach { end(it) }
            lastTradeMs = 0L
        }

        /** A trade decoded inside [QUIET_MS], from whichever connection. */
        fun delivering(nowMs: Long): Boolean = lastTradeMs > 0L && nowMs - lastTradeMs in 0L..QUIET_MS

        @Synchronized fun openIfNone(nowMs: Long) { if (wanted && links.isEmpty() && nowMs >= notBeforeMs) open(nowMs) }

        @Synchronized fun tick(nowMs: Long) {
            for (l in links.toList()) {
                if (l.endByMs in 1L..nowMs) { end(l); missed() }   // it never caught up with its successor's start
                else if (nowMs - maxOf(l.openedMs, l.lastTradeMs) > 2 * QUIET_MS) { quiet.incrementAndGet(); wire.close(l.id); onLost(l.id, "QUIET", nowMs) }
            }
            openIfNone(nowMs)
        }

        /**
         * Connection [id] brought a trade of [chainSec] at [arrivedMs]; the tape's worker reads it at [nowMs]. The delay is judged on
         * the arrival; whether the stream is alive is judged on [nowMs], so a wait inside the app never looks like a dead connection.
         */
        @Synchronized fun onTrade(id: Long, chainSec: Long, arrivedMs: Long, nowMs: Long) {
            val l = links.firstOrNull { it.id == id } ?: return
            if (l.firstSec == 0L) {
                l.firstSec = chainSec
                val before = links.filter { it !== l && it.firstSec > 0L && it.endAfterSec == 0L }
                if (before.isEmpty()) { if (lastTradeMs > 0L) missed() }
                else for (b in before) { b.endAfterSec = chainSec; b.endByMs = nowMs + FINISH_MS; handovers.incrementAndGet() }
            }
            l.lastTradeMs = nowMs
            lastTradeMs = nowMs
            if (l.endAfterSec > 0L) { if (chainSec > l.endAfterSec) end(l); return }
            if (l.slip.note(arrivedMs - chainSec * 1_000L, arrivedMs) && links.size == 1 && nowMs - lastOpenMs >= BETWEEN_MS) open(nowMs)
        }

        /** Connection [id] ended by itself. One that had brought trades is followed at once; one that never did waits longer each time. */
        @Synchronized fun onLost(id: Long, why: String, nowMs: Long) {
            val l = links.firstOrNull { it.id == id } ?: return
            links.remove(l)
            lost.incrementAndGet()
            lastEnd = why
            if (l.endAfterSec > 0L) { missed(); return }   // it had trades left that its successor did not bring
            if (l.firstSec > 0L) failures = 0 else failures++
            val wait = if (l.firstSec > 0L) AGAIN_MS else OwnFeed9723.freeRetryMs(failures)
            notBeforeMs = nowMs + wait
            if (links.isEmpty() && wanted) wire.wakeIn(wait)
        }

        private fun open(nowMs: Long) {
            val l = Link(++ids, nowMs)
            links.add(l)
            lastOpenMs = nowMs
            opened.incrementAndGet()
            wire.open(l.id)
        }

        private fun end(l: Link) { links.remove(l); wire.close(l.id) }

        private fun missed() { gaps.incrementAndGet(); wire.gap() }

        companion object {
            /** The program trades about 60 times a second: this long without one means the stream is not delivering. */
            const val QUIET_MS = 15_000L
            /** At most one successor in this time, however late the node itself is. */
            const val BETWEEN_MS = 20_000L
            /** How long a slipping connection may take to reach its successor's first trade. */
            const val FINISH_MS = 15_000L
            const val AGAIN_MS = 200L
        }
    }

    private val sockets = ConcurrentHashMap<Long, WebSocket>()
    private val client: OkHttpClient by lazy {
        SharedHttpClient.builder().socketFactory(WireSockets9391.named9725(WIRE_ROW))
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS).build()
    }
    private val timer = java.util.concurrent.ScheduledThreadPoolExecutor(1) { r -> Thread(r, "free-tape-9725").apply { isDaemon = true } }

    private val relay: Relay = Relay(object : Wire {
        // Off the caller's thread: a handshake is prepared here, and Relay calls this under its lock.
        override fun open(id: Long) { timer.execute { connect(id) } }
        override fun close(id: Long) { timer.execute { sockets.remove(id)?.cancel() } }
        override fun wakeIn(waitMs: Long) {
            timer.schedule({ try { openIfNone() } catch (_: Throwable) {} }, waitMs, TimeUnit.MILLISECONDS)
        }
        override fun gap() { try { com.lifecyclebot.engine.truth.QuietCurve8750.streamRestarted9725() } catch (_: Throwable) {} }
    })
    private fun openIfNone() = relay.openIfNone(System.currentTimeMillis())

    private val frames = AtomicLong()
    private val trades = AtomicLong()
    private var wireSeen = 0L

    // ── how late trades are when they reach the phone, before any wait inside the app ──
    private val EDGES_S = longArrayOf(1, 2, 3, 5, 8, 12, 20, 30, 60)
    private val arrivalFree = AtomicLongArray(EDGES_S.size + 1)
    private val arrivalHelius = AtomicLongArray(EDGES_S.size + 1)

    internal fun bucket(delayMs: Long): Int = EDGES_S.indexOfFirst { delayMs < it * 1_000L }.let { if (it < 0) EDGES_S.size else it }

    /** ChainLaunchFeed8179.start8179: the bot started. The next [tick] opens the stream. */
    fun start() = relay.start()

    fun stop() = relay.stop()

    /** [HeliusCurveTape8354.sync8354], every 10 s while the bot runs. */
    fun tick(nowMs: Long) { countWireBytes(nowMs); relay.tick(nowMs) }

    /** Is the free node carrying the program tape now? */
    fun carries(nowMs: Long): Boolean = relay.delivering(nowMs)

    /** The tape's worker decoded a trade of [chainSec] from a frame that arrived at [arrivedMs]; [link] 0 = from Helius. */
    fun noteArrival(chainSec: Long, arrivedMs: Long, link: Long) {
        if (chainSec <= 0L) return
        (if (link > 0L) arrivalFree else arrivalHelius).incrementAndGet(bucket(arrivedMs - chainSec * 1_000L))
        if (link <= 0L) return
        trades.incrementAndGet()
        relay.onTrade(link, chainSec, arrivedMs, System.currentTimeMillis())
    }

    private fun connect(id: Long) {
        try {
            sockets[id] = client.newWebSocket(Request.Builder().url(OwnFeed9723.SOCKET_URL).build(), Listener(id))
        } catch (t: Throwable) { lost(id, "OPEN_" + t.javaClass.simpleName) }
    }

    private fun lost(id: Long, why: String) {
        sockets.remove(id)
        PipelineHealthCollector.labelInc("FREE_TAPE_LOST_9725")
        relay.onLost(id, why.take(48), System.currentTimeMillis())
    }

    private class Listener(private val id: Long) : WebSocketListener() {
        private var subscribed = false   // read and written on this socket's reader thread only

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(JSONObject().put("jsonrpc", "2.0").put("id", REQUEST_ID).put("method", "logsSubscribe")
                .put("params", JSONArray().put(JSONObject().put("mentions", JSONArray().put(HeliusCurveTape8354.PUMP_PROGRAM_8354)))
                    .put(JSONObject().put("commitment", "confirmed"))).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!subscribed && HeliusSocketShare8191.replyId8191(text) != null) {
                subscribed = try { JSONObject(text).opt("result") is Number } catch (_: Throwable) { false }
                if (!subscribed) { ErrorLogger.warn(TAG, "the free node refused the trade stream"); webSocket.cancel(); lost(id, "SUBSCRIBE_REFUSED") }
                return
            }
            frames.incrementAndGet()
            HeliusCurveTape8354.onFreeFrame9725(text, System.currentTimeMillis(), id)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            try { webSocket.close(1000, null) } catch (_: Throwable) {}
            lost(id, "CLOSE_$code")
        }
        // The node reports its own lost upstream as close code 1006, which OkHttp refuses to read: ProtocolException here.
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            lost(id, "FAIL_" + (response?.code?.let { "${it}_" } ?: "") + t.javaClass.simpleName)
    }

    /** The tape's bytes are counted apart from the day's data budget (9429); here they are the compressed bytes on the wire. */
    @Synchronized private fun countWireBytes(nowMs: Long) {
        val total = WireSockets9391.inBytes9725(WIRE_ROW)
        val since = if (total >= wireSeen) total - wireSeen else total   // the owner's restart cleared the row
        wireSeen = total
        if (since > 0L) DataBudget9369.noteProgramTape9429(since, nowMs)
    }

    private fun line(h: AtomicLongArray): String =
        EDGES_S.indices.joinToString(" ") { "<${EDGES_S[it]}s=${h.get(it)}" } + " >=${EDGES_S.last()}s=${h.get(EDGES_S.size)}"

    fun statusLine(nowMs: Long = System.currentTimeMillis()): String =
        "freeTape9725[carries=${carries(nowMs)} frames=${frames.get()} trades=${trades.get()} wireMB=${WireSockets9391.inBytes9725(WIRE_ROW) / 1_048_576L} " +
            "opened=${relay.opened.get()} handovers=${relay.handovers.get()} lost=${relay.lost.get()} quiet=${relay.quiet.get()} gaps=${relay.gaps.get()} " +
            "lastEnd=${relay.lastEnd} arrival{free: ${line(arrivalFree)} | helius: ${line(arrivalHelius)}} " +
            "rule=every pump.fun trade from the free node, compressed; a slipping connection gets a successor and ends when it has " +
            "caught up with it; gaps = times trades were missed; Helius carries the tape only while this does not deliver; " +
            "arrival = chain second to the phone's socket, before any wait inside the app]"
}
