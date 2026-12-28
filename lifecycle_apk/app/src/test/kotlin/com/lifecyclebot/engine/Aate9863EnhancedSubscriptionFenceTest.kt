package com.lifecyclebot.engine

import com.lifecyclebot.network.EnhancedSubscriptionFence9863
import com.lifecyclebot.network.HeliusEnhancedWS
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9863EnhancedSubscriptionFenceTest {
    @Test fun exactAcknowledgedOwnersAndStablePendingFilters() {
        val f = EnhancedSubscriptionFence9863
        assertEquals(EnhancedSubscriptionFence9863.Owner.CURVE, f.owner(10, 10, 20, 30))
        assertEquals(EnhancedSubscriptionFence9863.Owner.TAPE, f.owner(20, 10, 20, 30))
        assertEquals(EnhancedSubscriptionFence9863.Owner.WHALE, f.owner(30, 10, 20, 30))
        assertEquals(EnhancedSubscriptionFence9863.Owner.UNKNOWN, f.owner(40, 10, 20, 30))
        assertEquals(EnhancedSubscriptionFence9863.Owner.UNKNOWN, f.owner(-1, -1, -1, -1))
        assertTrue(f.liveOrPending(-1, 421))
        assertTrue(f.liveOrPending(30, -1))
        assertFalse(f.liveOrPending(-1, -1))
        assertFalse(f.retireUnknown(30, 10, 20, 30, pending = false, exactLateAck = true))
        assertFalse(f.retireUnknown(99, 10, 20, 30, pending = true, exactLateAck = false))
        assertTrue(f.retireUnknown(99, 10, 20, 30, pending = true, exactLateAck = true))
        assertTrue(f.retireUnknown(99, 10, 20, 30, pending = false, exactLateAck = false))
    }

    private class Socket : WebSocket {
        val sent = ArrayList<JSONObject>()
        override fun request() = Request.Builder().url("https://example.invalid").build()
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { sent.add(JSONObject(text)); return true }
        override fun send(bytes: ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
        fun unsubscribed() = sent.filter { it.getString("method") == "transactionUnsubscribe" }
            .map { it.getJSONArray("params").getLong(0) }
    }

    @Test fun lateAckAndUnownedNotificationsRetireOnlyOrphanAndKeepWhaleReceipt() {
        val ws = Socket()
        val cls = HeliusEnhancedWS::class.java
        val previous = LinkedHashMap<java.lang.reflect.Field, Any?>()
        fun set(name: String, value: Any?) {
            val field = cls.getDeclaredField(name).apply { isAccessible = true }
            if (!previous.containsKey(field)) previous[field] = field.get(null)
            field.set(null, value)
        }
        fun get(name: String): Any? = cls.getDeclaredField(name).apply { isAccessible = true }.get(null)
        @Suppress("UNCHECKED_CAST") val requests = get("subscribeRequests9863") as MutableSet<Long>
        @Suppress("UNCHECKED_CAST") val orphanAttempts = get("orphanAttempt9863") as MutableMap<Long, Long>
        val oldRequests = requests.toSet()
        val oldAttempts = orphanAttempts.toMap()
        val delivered = ArrayList<String>()
        try {
            requests.clear(); orphanAttempts.clear()
            set("ws", ws); set("socketOpen8795", true)
            set("curveSubId8354", 10L); set("tapeSubId8307", 20L); set("subscriptionId", 30L)
            set("curveReqId8354", 900L); set("tapeReqId8307", -1L); set("whaleReqId8307", -1L)
            set("lastWidthCheckMs7881", System.currentTimeMillis())
            set("onTxCb", { signature: String, _: List<String>, _: JSONObject -> delivered.add(signature); Unit })
            val listener = get("listener") as WebSocketListener
            fun ack(id: Long, sub: Long) = listener.onMessage(ws, """{"jsonrpc":"2.0","id":$id,"result":$sub}""")
            fun notify(id: Long, sig: String) = listener.onMessage(ws,
                """{"jsonrpc":"2.0","method":"transactionNotification","params":{"subscription":$id,"result":{"signature":"$sig","transaction":{"message":{"accountKeys":[]}}}}}""")
            requests.add(899L)
            ack(899L, 99L)
            assertEquals(listOf(99L), ws.unsubscribed())
            assertEquals(10L, get("curveSubId8354"))
            // A duplicate late ACK that names the current stream cannot retire it.
            requests.add(898L)
            ack(898L, 30L)
            assertEquals(listOf(99L), ws.unsubscribed())
            // Remote numerical response to an unrelated RPC is not a subscribe ACK.
            ack(123L, 71L)
            assertEquals(listOf(99L), ws.unsubscribed())
            notify(123L, "unknown-before-ack")
            assertTrue(delivered.isEmpty())
            assertEquals(listOf(99L), ws.unsubscribed())
            set("curveReqId8354", -1L)
            notify(123L, "orphan")
            notify(123L, "orphan-duplicate")
            notify(30L, "verified-whale")
            assertEquals(listOf(99L, 123L), ws.unsubscribed())
            assertEquals(listOf("verified-whale"), delivered)
        } finally {
            previous.entries.reversed().forEach { (field, value) -> field.set(null, value) }
            requests.clear(); requests.addAll(oldRequests)
            orphanAttempts.clear(); orphanAttempts.putAll(oldAttempts)
        }
    }
}
