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
 *
 * V5.0.9757 — "delivers" was one trade of any age in 15 s. Phone, 27 Dec: 753 trades in 235 s, most of them 12 to 20 s late, read
 * as carrying, so the coins under decision were refused their own streams as second copies and every buy waited for buyers the phone
 * could not see. It now means on time and without holes ([Coverage]). A link too slow for the whole stream (about 24 MB a minute)
 * is not given a second one, and the per-coin streams carry the coins being decided.
 *
 * V5.0.9760 — and it is never switched off for being late. 9757 closed it for 1 to 4 minutes at a time. Phone, 27 Dec, trades of
 * launches on file by chain minute: 142 to 1,297 in nearly every minute of 19:24 to 21:08; then, with four such rests in 18 minutes, 10
 * at 21:47, none at 21:49 and 21:50, 3 and 4 at 21:51 and 21:52, and every buy waited for buyers nobody could hear. A late trade is still a trade: it is taped whichever
 * stream carries. A connection that stays late is swapped for one fresh one, which drops its backlog ([Relay.tick]).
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
        /** [sessionBestMs]: the smallest delay any connection showed. One that BEGINS late slips too (V5.0.9757). */
        fun note(delayMs: Long, nowMs: Long, sessionBestMs: Long): Boolean =
            note(if (delayMs - sessionBestMs > Coverage.ON_TIME_MS) Long.MAX_VALUE / 4 else delayMs, nowMs)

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

    /**
     * V5.0.9757 — is the stream bringing the chain's trades on time and without holes? pump.fun trades every second, so each chain
     * second of the last [WINDOW_S] must have brought one within [ON_TIME_MS] of the best delay seen; the count needs no guess of
     * how busy the market is. A phone clock that is wrong by a constant changes nothing.
     */
    class Coverage {
        private val seconds = AtomicLongArray(SLOTS)
        @Volatile var bestMs = Long.MAX_VALUE; private set
        @Volatile private var firstSec = 0L
        @Volatile private var readLagMs = 0L
        @Volatile private var good = false

        fun reset() { for (i in 0 until SLOTS) seconds.set(i, 0L); bestMs = Long.MAX_VALUE; firstSec = 0L; readLagMs = 0L; good = false }

        fun note(chainSec: Long, arrivedMs: Long, nowMs: Long) {
            val delay = arrivedMs - chainSec * 1_000L
            if (delay < bestMs) bestMs = delay
            if (firstSec == 0L) firstSec = chainSec
            readLagMs = (nowMs - arrivedMs).coerceAtLeast(0L)
            if (delay - bestMs <= ON_TIME_MS) seconds.set((chainSec % SLOTS).toInt(), chainSec)
        }

        /** Seconds covered and seconds due at [nowMs]. The newest [ON_TIME_MS] are not due yet. */
        fun read(nowMs: Long, window: Long = WINDOW_S): Pair<Int, Int> {
            if (firstSec == 0L) return 0 to 0
            val last = (nowMs - readLagMs - bestMs - ON_TIME_MS) / 1_000L
            val from = maxOf(firstSec, last - window + 1)
            var got = 0
            for (s in from..last) if (seconds.get((s % SLOTS).toInt()) == s) got++
            return got to (last - from + 1).coerceAtLeast(0L).toInt()
        }

        /** Good at three quarters covered, and until under half. A stream just begun has nothing due yet and is given its start. */
        fun onTime(nowMs: Long): Boolean {
            val (got, due) = read(nowMs)
            val now = if (due < START_S) firstSec > 0L else if (good) got * 2 >= due else got * 4 >= due * 3
            good = now
            return now
        }

        /** The last ten due seconds came on time: a link that recovers is not rested while the half minute fills. */
        fun recovering(nowMs: Long): Boolean = read(nowMs, 10L).let { (got, due) -> due >= 10 && got * 4 >= due * 3 }

        companion object {
            const val WINDOW_S = 30L
            const val ON_TIME_MS = 8_000L
            private const val START_S = 5
            private const val SLOTS = 64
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
        val coverage = Coverage()
        private var shortSinceMs = 0L
        private var goodSinceMs = 0L
        private var renewalsInARow = 0
        val renewals = AtomicLong()

        @Synchronized fun start() { wanted = true }

        /** The phone's clock was set: delays read before it mean nothing after it. */
        @Synchronized fun clockMoved() { coverage.reset(); shortSinceMs = 0L }

        @Synchronized fun stop() {
            wanted = false
            links.toList().forEach { end(it) }
            lastTradeMs = 0L
            coverage.reset(); shortSinceMs = 0L; goodSinceMs = 0L; renewalsInARow = 0
        }

        /** A trade inside [QUIET_MS] from whichever connection, and the last half minute on time without holes (V5.0.9757). */
        fun delivering(nowMs: Long): Boolean = lastTradeMs > 0L && nowMs - lastTradeMs in 0L..QUIET_MS && coverage.onTime(nowMs)

        /** V5.0.9757 — trades still come, late or with holes: this link cannot carry the whole program's trades on time. */
        fun overloaded(nowMs: Long): Boolean = !delivering(nowMs) && lastTradeMs > 0L && nowMs - lastTradeMs in 0L..TRICKLE_MS

        @Synchronized fun openIfNone(nowMs: Long) { if (wanted && links.isEmpty() && nowMs >= notBeforeMs) open(nowMs) }

        /**
         * V5.0.9760 — overloaded for [RENEW_AFTER_MS] (doubling to four times that while it stays so): the connection ends, its backlog
         * with it, and [openIfNone] opens one fresh one in the same tick. The stream is never off for being late.
         */
        private fun renewIfOverloaded(nowMs: Long) {
            if (delivering(nowMs)) {
                shortSinceMs = 0L
                if (goodSinceMs == 0L) goodSinceMs = nowMs
                if (nowMs - goodSinceMs >= GOOD_FOR_MS) renewalsInARow = 0
                return
            }
            goodSinceMs = 0L
            if (!overloaded(nowMs) || coverage.recovering(nowMs)) { shortSinceMs = 0L; return }
            if (shortSinceMs == 0L) shortSinceMs = nowMs
            if (nowMs - shortSinceMs < (RENEW_AFTER_MS shl renewalsInARow.coerceAtMost(2))) return
            shortSinceMs = 0L
            renewalsInARow++
            renewals.incrementAndGet()
            lastEnd = "RENEWED"
            links.toList().forEach { end(it) }
            missed()
        }

        @Synchronized fun tick(nowMs: Long) {
            for (l in links.toList()) {
                if (l.endByMs in 1L..nowMs) { end(l); missed() }   // it never caught up with its successor's start
                else if (nowMs - maxOf(l.openedMs, l.lastTradeMs) > 2 * QUIET_MS) { quiet.incrementAndGet(); wire.close(l.id); onLost(l.id, "QUIET", nowMs) }
            }
            renewIfOverloaded(nowMs)
            openIfNone(nowMs)
        }

        /**
         * Connection [id] brought a trade of [chainSec] at [arrivedMs], read at [nowMs]. The delay is judged on the arrival; whether
         * the stream is alive is judged on [nowMs]. V5.0.9728 — the socket's own reader calls this, so [nowMs] is the arrival too.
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
            coverage.note(chainSec, arrivedMs, nowMs)
            if (l.endAfterSec > 0L) { if (chainSec > l.endAfterSec) end(l); return }
            if (shortSinceMs > 0L) return   // V5.0.9760 — a short link is renewed by [tick], never given a second full stream
            if (l.slip.note(arrivedMs - chainSec * 1_000L, arrivedMs, coverage.bestMs) && links.size == 1 && nowMs - lastOpenMs >= BETWEEN_MS) open(nowMs)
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
            /** Trades seen this recently mean the node answers and the link is short, not that the stream is down. */
            const val TRICKLE_MS = 60_000L
            const val RENEW_AFTER_MS = 30_000L
            const val GOOD_FOR_MS = 60_000L
        }
    }

    private val sockets = ConcurrentHashMap<Long, WebSocket>()
    private val alternateOpens9875 = AtomicLong()
    // V5.0.9896 (R950) — the program tape's own host policy: the free node first; PublicNode only for the trial window after
    // a free-node link of this relay was lost, back to the free node when a PublicNode link is lost. Each link keeps its host.
    private val hosts9896 = CoinSocketRecovery9875()
    private val linkHost9896 = ConcurrentHashMap<Long, String>()
    private val publicTrades9896 = AtomicLong()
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

    // ── V5.0.9813 (R274) — owner, 28 Dec 2026: "A switch in Settings". Wi-Fi always has the whole trade stream; on mobile data the
    //    switch decides. Off on mobile, the curve tape runs on the held and near-decision coins' own streams (HeliusCurveTape8354),
    //    and launches are still heard on the create-signer socket (OwnFeed9723, about 0.15 MB where this stream takes 23 MB). ──
    const val MOBILE_SETTING_KEY_9813 = "whole_stream_on_mobile_9813"
    @Volatile var mobileOn9813 = true
    @Volatile private var heldForMobile9813 = false
    @Volatile private var meteredAtMs9813 = 0L
    @Volatile private var metered9813 = false

    /** Pure: may the whole trade stream run on this link? */
    internal fun wholeStreamAllowed9813(metered: Boolean, mobileOn: Boolean): Boolean = !metered || mobileOn

    private fun meteredNow9813(nowMs: Long): Boolean {
        if (nowMs - meteredAtMs9813 in 0L until 10_000L) return metered9813
        meteredAtMs9813 = nowMs
        metered9813 = try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
            (ctx?.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.isActiveNetworkMetered ?: false
        } catch (_: Throwable) { false }
        return metered9813
    }

    /** HeliusCurveTape8354.sync8354 (every 10 s): stop or restart this stream for the link; true while it may run. */
    /** V5.0.9861 (R402): may a boost transaction be read whole on this link (Wi-Fi, or mobile with the switch on)? */
    internal fun fullBoostReads9857(nowMs: Long): Boolean = wholeStreamAllowed9813(meteredNow9813(nowMs), mobileOn9813)

    fun applyMobile9813(nowMs: Long): Boolean {
        val allowed = wholeStreamAllowed9813(meteredNow9813(nowMs), mobileOn9813)
        if (!allowed && !heldForMobile9813) { heldForMobile9813 = true; relay.stop() }
        else if (allowed && heldForMobile9813) { heldForMobile9813 = false; relay.start() }
        return allowed
    }

    fun stop() = relay.stop()

    /** [HeliusCurveTape8354.sync8354], every 10 s while the bot runs. */
    fun tick(nowMs: Long) {
        countWireBytes(nowMs)
        relay.tick(nowMs)
        val now = carries(nowMs)
        // V5.0.9757 — a stream that lost trades no longer proves that a coin's last one still stands.
        if (carried && !now) try { com.lifecyclebot.engine.truth.QuietCurve8750.streamRestarted9725() } catch (_: Throwable) {}
        carried = now
    }
    private var carried = false

    /** Is the free node carrying the program tape now, on time and whole? */
    fun carries(nowMs: Long): Boolean = relay.delivering(nowMs)

    /** V5.0.9757 — the node answers but this link cannot carry the whole stream: the per-coin streams carry the tape. */
    fun overloaded(nowMs: Long): Boolean = relay.overloaded(nowMs)

    /** V5.0.9757 — the same question of Helius's program stream: selected and acknowledged is not delivering. */
    private val heliusCoverage = Coverage()
    fun heliusOnTime(nowMs: Long): Boolean = heliusCoverage.onTime(nowMs)

    @Volatile private var clockGap = Long.MIN_VALUE
    /** A phone clock set by more than two seconds between two trades voids the delays read before it. */
    private fun watchClock() {
        val gap = System.currentTimeMillis() - System.nanoTime() / 1_000_000L
        val was = clockGap
        clockGap = gap
        if (was != Long.MIN_VALUE && kotlin.math.abs(gap - was) > 2_000L) { relay.clockMoved(); heliusCoverage.reset() }
    }

    /** A socket's reader took a trade of [chainSec] from a frame that arrived at [arrivedMs]; [link] 0 = from Helius. */
    fun noteArrival(chainSec: Long, arrivedMs: Long, link: Long) {
        if (chainSec <= 0L) return
        (if (link > 0L) arrivalFree else arrivalHelius).incrementAndGet(bucket(arrivedMs - chainSec * 1_000L))
        watchClock()
        if (link <= 0L) { heliusCoverage.note(chainSec, arrivedMs, arrivedMs); return }
        trades.incrementAndGet()
        if (linkHost9896[link] == CoinSocketRecovery9875.PUBLICNODE) publicTrades9896.incrementAndGet()
        relay.onTrade(link, chainSec, arrivedMs, System.currentTimeMillis())
    }

    private fun connect(id: Long) {
        try {
            val endpoint9875 = hosts9896.freeEndpoint(System.currentTimeMillis(), OwnFeed9723.SOCKET_URL)
            if (endpoint9875 == CoinSocketRecovery9875.PUBLICNODE) alternateOpens9875.incrementAndGet()
            linkHost9896[id] = endpoint9875
            sockets[id] = client.newWebSocket(Request.Builder().url(endpoint9875).build(), Listener(id))
        } catch (t: Throwable) { lost(id, "OPEN_" + t.javaClass.simpleName) }
    }

    private fun lost(id: Long, why: String) {
        // A link the relay ended itself was removed from [sockets] before it was cancelled: only a loss moves the host.
        val ownLoss = sockets.remove(id) != null || why.startsWith("OPEN_")
        val host = linkHost9896.remove(id)
        if (ownLoss && host != null) hosts9896.freeLost(System.currentTimeMillis(), host, OwnFeed9723.SOCKET_URL)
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
        "freeTape9725[carries=${carries(nowMs)} overloaded9757=${overloaded(nowMs)} onTime30s=${relay.coverage.read(nowMs).let { "${it.first}/${it.second}" }} renewed9760=${relay.renewals.get()} frames=${frames.get()} trades=${trades.get()} wireMB=${WireSockets9391.inBytes9725(WIRE_ROW) / 1_048_576L} " +
            "opened=${relay.opened.get()} handovers=${relay.handovers.get()} lost=${relay.lost.get()} quiet=${relay.quiet.get()} gaps=${relay.gaps.get()} " +
            "lastEnd=${relay.lastEnd} alternateOpens9875=${alternateOpens9875.get()} publicTrades9896=${publicTrades9896.get()} arrival{free: ${line(arrivalFree)} | helius: ${line(arrivalHelius)}} " +
            "rule=every pump.fun trade from the free node, compressed; a slipping connection gets a successor and ends when it has " +
            "caught up with it; gaps = times trades were missed; it carries only while the last half minute came on time without holes; while late its trades are still filed, " +
            "per-coin streams run beside it and a fresh connection drops the backlog (9760); Helius carries it while the node does not answer; " +
            "arrival = chain second to the phone's socket, before any wait inside the app]"
}
