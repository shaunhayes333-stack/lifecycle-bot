package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.LaunchWindow9292
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9755OpeningTest {
    private val born = System.currentTimeMillis() / 1000L - 45L
    private val program = HeliusCurveTape8354.PUMP_PROGRAM_8354
    private val sig = "create-" + java.util.UUID.randomUUID()
    private val eventBytes = ByteBuffer.allocate(156).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(byteArrayOf(27, 114, -87, 77, -34, -21, 99, 118))
        putInt(0).putInt(0).putInt(0)
        for (i in 5..8) put(ByteArray(32) { i.toByte() })
        putLong(born)
    }.array()
    private val event = ChainLaunchFeed8179.decodeCreateEvent8840(eventBytes)!!
    private val mint = event.mint
    private val calls = ArrayList<String>()
    private fun line(b: ByteArray) = "Program data: " + Base64.getEncoder().encodeToString(b)
    private fun trade(pct: Int, wallet: Byte = 9) = line(ByteBuffer.allocate(113).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(byteArrayOf(-67, -37, 127, -45, 78, -26, 97, -18)).put(ByteArray(32) { 5 })
        position(48)
        putLong(pct * 10_000_000_000_000L).put(1.toByte()).put(ByteArray(32) { wallet }).putLong(born)
    }.array())
    private fun tx(signature: String, time: Long, vararg events: String): JSONObject {
        val logs = JSONArray().put("Program $program invoke [1]")
        events.forEach { logs.put(it) }
        logs.put("Program $program success")
        val ix = JSONObject().put("program", "spl-token").put("parsed", JSONObject().put("type", "initializeMint2")
            .put("info", JSONObject().put("mint", mint)))
        val amount = JSONObject().put("amount", "1000000000000000").put("decimals", 6)
        return JSONObject().put("blockTime", time).put("slot", 500L)
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("logMessages", logs)
                .put("postTokenBalances", JSONArray().put(JSONObject().put("mint", mint).put("uiTokenAmount", amount))))
            .put("transaction", JSONObject().put("signatures", JSONArray().put(signature))
                .put("message", JSONObject().put("instructions", JSONArray().put(ix))))
    }
    private fun window(create: JSONObject? = null, other: JSONObject? = null, slot: Long = 500,
                       creator: String = event.creator, signature: String = sig, second: Long = born,
                       coin: String = mint, bracket: Boolean = true): Double? {
        calls.clear()
        fun row(s: String, t: Long) = JSONObject().put("signature", s).put("slot", slot)
            .put("blockTime", t).put("err", JSONObject.NULL)
        return LaunchWindow9292.window9728(coin, creator, signature, second * 1000, System.nanoTime() + 5_000_000_000L) { method, args ->
            calls.add(method + ":" + args.optString(0))
            val answer: Any? = when (method) {
                "getTransaction" -> if (args.getString(0) == signature) create else other
                "getBlock" -> JSONObject().put("blockTime", second + 4).put("signatures", JSONArray().put("anchor"))
                "getSignaturesForAddress" -> JSONArray().put(row("two", second + 2)).apply { if (bracket) put(row(signature, second)) }
                else -> error(method)
            }
            answer?.let { JSONObject().put("result", it) }
        }
    }

    @Before fun reset() {
        LaunchFacts8840.resetForTest8840()
        LaunchFacts8840.DevHistory8840.resetForTest8840()
    }
    @After fun clear() = reset()

    @Test fun authenticatedCreateSurvivesASecondReadOutageAndKeepsTheOriginalBuyers() {
        val create = tx(sig, born, line(eventBytes), trade(3), trade(30, 8))
        val two = tx("two", born + 2, trade(4, 10))
        assertEquals(7.0, window(create, two)!!, 0.0)
        assertEquals("getTransaction:$sig", calls.first())
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(create, mint, sig))
        create.getJSONObject("meta").remove("postTokenBalances")
        assertEquals(7.0, window(other = two)!!, 0.0)
        assertEquals("getBlock:516", calls.first())
        assertEquals(listOf("getTransaction:two"), calls.filter { it.startsWith("getTransaction:") })
        assertNull(window())
        assertNull(window(other = two, slot = 501))
        assertNull(window(other = two, bracket = false))
        assertNull(window(other = tx("wrong", born + 2, trade(4))))
    }

    @Test fun refusingShareInTheCreateStillRefuses() {
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(tx(sig, born, line(eventBytes), trade(11)), mint, sig))
        assertEquals(11.0, window()!!, 0.0)
        assertFalse(calls.any { it.startsWith("getTransaction:") })
    }

    @Test fun differingIdentityAndIncompleteProofUseTheOrdinaryRead() {
        val create = tx(sig, born, line(eventBytes))
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(create, mint, sig))
        assertNull(window(signature = "other"))
        assertEquals("getTransaction:other", calls.single())
        assertNull(window(creator = "wrong"))
        assertEquals("getTransaction:$sig", calls.single())
        assertNull(window(second = born + 1))
        assertEquals("getTransaction:$sig", calls.single())
        assertNull(window(coin = event.user))
        assertEquals("getTransaction:$sig", calls.single())
        val noSupply = tx("noSupply", born, line(eventBytes))
        noSupply.getJSONObject("meta").remove("postTokenBalances")
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(noSupply, mint, "noSupply"))
        assertNull(window(signature = "noSupply"))
        assertEquals("getTransaction:noSupply", calls.single())
    }
}
