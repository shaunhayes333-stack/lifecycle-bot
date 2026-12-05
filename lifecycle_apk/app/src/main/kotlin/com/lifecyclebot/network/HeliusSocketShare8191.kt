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
    /** Called when a new shared socket opens or the shared socket dies (the feed's subscriptions died with it). */
    @Volatile var onChange: ((attached: Boolean) -> Unit)? = null
    // V5.0.8354 — the program-wide curve tape (HeliusCurveTape8354) rides the same socket: its own router (asked first:
    // it claims only its own request ids and subscription id) and its own open / died notice.
    @Volatile var router8354: ((String) -> Boolean)? = null
    @Volatile var onChange8354: ((attached: Boolean) -> Unit)? = null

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
