package com.lifecyclebot.network

import okhttp3.WebSocket

/**
 * V5.0.8191 §ONE_HELIUS_SOCKET_PER_KEY.
 *
 * ChainLaunchFeed8179 opened a second standard WebSocket to the same Helius endpoint on the same key as
 * HeliusWebSocket's per-mint stream. Helius plans bound concurrent sockets per key, and a second upgrade also met the
 * host cool-down (FAIL_599_ProtocolException, 0 subscriptions in 5.0.8186). The program-level logsSubscribe streams now
 * ride HeliusWebSocket's open socket: HeliusWebSocket attaches the socket here when it opens and detaches it when it
 * dies; every frame it reads is first offered to the feed's [router] (a cheap id / subscription-id test), which claims
 * only the replies to its own requests and the notifications of its own subscriptions. The feed keeps its dedicated
 * socket only as the fallback for a session with no open HeliusWebSocket.
 */
object HeliusSocketShare8191 {
    @Volatile private var socket: WebSocket? = null
    /** Returns true when the frame was the feed's (consumed: HeliusWebSocket must not parse it). */
    @Volatile var router: ((String) -> Boolean)? = null
        set(value) { field = metered9515(value, CHAIN_LAUNCH_9515) }
    /** Called when a new shared socket opens or the shared socket dies (the feed's subscriptions died with it). */
    @Volatile var onChange: ((attached: Boolean) -> Unit)? = null
    // V5.0.8354 — the program-wide curve tape (HeliusCurveTape8354) rides the same socket: its own router (asked first:
    // it claims only its own request ids and subscription id) and its own open / died notice.
    @Volatile var router8354: ((String) -> Boolean)? = null
        set(value) { field = metered9515(value, CURVE_TAPE_9515) }
    @Volatile var onChange8354: ((attached: Boolean) -> Unit)? = null

    // V5.0.9515 — a frame a shared consumer claims is metered under that consumer's own stream name (it was metered as
    // MINT_LOGS) and counted here; HeliusWebSocket's adaptive per-coin cap no longer reads it (14 Dec 22:01: socket
    // 21.3 MB/min with the curve tape at 16.9 MB/min held the per-coin cap at 8).
    const val CURVE_TAPE_9515 = "HELIUS_CURVE_8354"
    const val CHAIN_LAUNCH_9515 = "CHAIN_LAUNCH"
    val sharedFrames9515 = java.util.concurrent.atomic.AtomicLong(0L)
    val sharedBytes9515 = java.util.concurrent.atomic.AtomicLong(0L)

    private fun metered9515(r: ((String) -> Boolean)?, stream: String): ((String) -> Boolean)? {
        val route = r ?: return null
        return { text: String -> route(text).also { claimed -> if (claimed) claimed9515(stream, text.length) } }
    }

    private fun claimed9515(stream: String, bytes: Int) {
        sharedFrames9515.incrementAndGet()
        sharedBytes9515.addAndGet(bytes.toLong())
        try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs(stream, bytes) } catch (_: Throwable) {}
    }

    fun attach8191(ws: WebSocket) {
        socket = ws
        try { onChange?.invoke(true) } catch (_: Throwable) {}
        try { onChange8354?.invoke(true) } catch (_: Throwable) {}
    }

    fun detach8191(ws: WebSocket?) {
        if (ws == null || socket !== ws) return
        socket = null
        try { onChange?.invoke(false) } catch (_: Throwable) {}
        try { onChange8354?.invoke(false) } catch (_: Throwable) {}
    }

    fun attached8191(): Boolean = socket != null

    fun send8191(text: String): Boolean = try { socket?.send(text) == true } catch (_: Throwable) { false }

    /** HeliusWebSocket.onMessage: true when the feed claimed [text]. Never throws. */
    fun offer8191(text: String): Boolean = try {
        (router8354?.invoke(text) == true) || (router?.invoke(text) == true)   // V5.0.8354 — the curve tape's frames first
    } catch (_: Throwable) { false }

    // Determine the number in the original frame. Substrings and regex groups formerly allocated on every notification.
    private fun field(text: String, key: String, start: Int, end: Int): Long? {
        var i = maxOf(0, start)
        while (i + key.length < end) {
            if (!text.regionMatches(i, key, 0, key.length)) { i++; continue }
            i += key.length
            while (i < end && text[i].isWhitespace()) i++
            if (i >= end || text[i++] != ':') continue
            while (i < end && text[i].isWhitespace()) i++
            val digits = i
            var number = 0L
            while (i < end && text[i] in '0'..'9') {
                if (i - digits >= 18) return null
                number = number * 10L + (text[i++] - '0')
            }
            if (i > digits && (i < text.length && (text[i].isWhitespace() || text[i] == '}' || text[i] == ','))) return number
        }
        return null
    }

    private fun header(text: String, key: String, limit: Int): Boolean {
        for (i in 0..minOf(text.length,limit)-key.length)
            if (text.regionMatches(i,key,0,key.length)) return true
        return false
    }

    fun replyId8191(text: String): Long? = if (header(text, "\"method\"", 200)) null
        else field(text, "\"id\"", 0, minOf(text.length,200))

    fun subscriptionId8191(text: String): Long? {
        if (!header(text, "Notification\"", 120)) return null
        return field(text, "\"subscription\"", maxOf(text.length-120,0), text.length)
            ?: field(text, "\"subscription\"", 0, minOf(120,text.length))
    }
}
