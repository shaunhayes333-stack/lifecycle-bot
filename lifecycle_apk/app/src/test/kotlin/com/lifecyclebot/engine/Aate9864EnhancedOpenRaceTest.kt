package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusEnhancedWS
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Replays the precise open/configure interleaving without real network calls. */
class Aate9864EnhancedOpenRaceTest {
    private class Wire : WebSocket {
        val sent = CopyOnWriteArrayList<JSONObject>()
        val initialTape = CountDownLatch(1)
        val releaseTape = CountDownLatch(1)
        override fun request() = Request.Builder().url("https://example.invalid").build()
        override fun queueSize() = 0L
        override fun send(text: String): Boolean {
            val frame = JSONObject(text)
            sent.add(frame)
            if (frame.optString("method") == "transactionSubscribe" &&
                frame.getJSONArray("params").getJSONObject(0).getJSONArray("accountInclude").optString(0) == "FIXTURE_MINT") {
                initialTape.countDown()
                check(releaseTape.await(5, TimeUnit.SECONDS))
            }
            return true
        }
        override fun send(bytes: ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
    }

    @Test fun openAndConcurrentProgramRequestHaveExactlyOneSubscribeAndAck() {
        val wire = Wire()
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
        val oldOrphans = orphanAttempts.toMap()
        val running = get("running") as AtomicBoolean
        val oldRunning = running.get()
        var open: Thread? = null
        var configure: Thread? = null
        try {
            set("ws", wire); set("socketOpen8795", false); running.set(true)
            set("watchedAccounts", emptyList<String>()); set("tapeAccounts8307", listOf("FIXTURE_MINT"))
            set("curveWanted8354", false); set("curveSubId8354", -1L); set("curveReqId8354", -1L)
            set("curveRefused8354", "-"); set("tapeRetryAtMs8794", 0L); set("capability8307", "OK")
            // Startup mutates these exact fields; record them before the callbacks.
            for (n in listOf("subscriptionId", "whaleReqId8307", "whaleReqAtMs8795", "tapeSubId8307",
                "tapeReqId8307", "tapeReqAtMs8795", "tapeIncluded8307", "tapeSubscribedAtMs8307", "curveReqAtMs8794",
                "openedAtMs9246")) set(n, get(n))
            set("lastWidthCheckMs7881", System.currentTimeMillis())
            val listener = get("listener") as WebSocketListener
            val response = Response.Builder().request(wire.request()).protocol(Protocol.HTTP_1_1).code(101).message("switch").build()
            open = thread { listener.onOpen(wire, response) }
            assertTrue(wire.initialTape.await(5, TimeUnit.SECONDS))
            val configureStarted = CountDownLatch(1)
            configure = thread {
                configureStarted.countDown()
                HeliusEnhancedWS.setCurveProgram8354(true)
            }
            assertTrue(configureStarted.await(5, TimeUnit.SECONDS))
            // Old code finishes this call immediately before startup overwrites the request.
            configure.join(500)
            wire.releaseTape.countDown()
            open.join(5_000); configure.join(5_000)
            assertFalse(open.isAlive); assertFalse(configure.isAlive)
            val curve = wire.sent.filter {
                it.optString("method") == "transactionSubscribe" &&
                    it.getJSONArray("params").getJSONObject(0).getJSONArray("accountInclude").optString(0) != "FIXTURE_MINT"
            }
            assertEquals(1, curve.size)
            val id = curve.single().getLong("id")
            assertEquals(id, get("curveReqId8354"))
            listener.onMessage(wire, """{"jsonrpc":"2.0","id":$id,"result":99}""")
            assertEquals(99L, get("curveSubId8354"))
            assertEquals(-1L, get("curveReqId8354"))
            assertFalse(wire.sent.any { it.optString("method") == "transactionUnsubscribe" })
        } finally {
            wire.releaseTape.countDown()
            open?.join(5_000); configure?.join(5_000)
            running.set(oldRunning)
            previous.entries.reversed().forEach { (field, value) -> field.set(null, value) }
            requests.clear(); requests.addAll(oldRequests)
            orphanAttempts.clear(); orphanAttempts.putAll(oldOrphans)
        }
    }
}
