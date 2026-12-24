package com.lifecyclebot.network

import com.lifecyclebot.engine.CoinExit9452
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.0.9726: every held coin with a PumpSwap pool has its own free trade feed. */
class Aate9726HeldTapeTest {
    private val a = "2zMMhcVQEXDtdE6vsFS7S7D5oUodfJHE8vd1gnBouauv"
    private val b = "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN"

    @Test fun onlyHeldCoinsWithAProvenPoolAreAskedFor() {
        assertEquals(setOf(a), HeldTape9726.wanted(listOf(a, a, b, "", "0xabc")) { it == a })
    }

    @Test fun aCoinIsAskedForOnceAndLetGoWhenSold() {
        val s = HeldTape9726.Subscriptions()
        val ask = JSONObject(s.sync(setOf(a)).single())
        assertEquals("logsSubscribe", ask.getString("method"))
        assertEquals(a, ask.getJSONArray("params").getJSONObject(0).getJSONArray("mentions").getString(0))
        assertTrue("not asked twice while the answer is out", s.sync(setOf(a)).isEmpty())
        assertNull(s.onReply(ask.getInt("id"), 77L))
        assertTrue(s.sync(setOf(a)).isEmpty())
        val bye = JSONObject(s.sync(emptySet()).single())
        assertEquals("logsUnsubscribe", bye.getString("method"))
        assertEquals(77L, bye.getJSONArray("params").getLong(0))
    }

    @Test fun aLateAnswerForASoldCoinIsLetGoAndARefusalIsAskedAgain() {
        val s = HeldTape9726.Subscriptions()
        val first = JSONObject(s.sync(setOf(a)).single()).getInt("id")
        s.sync(emptySet())
        assertEquals("logsUnsubscribe", JSONObject(s.onReply(first, 5L)!!).getString("method"))
        val again = JSONObject(s.sync(setOf(b)).single()).getInt("id")
        assertNull(s.onReply(again, null))
        assertEquals("a refused coin is asked for again", 1, s.sync(setOf(b)).size)
        s.closed()
        assertEquals("a new connection subscribes afresh", 1, s.sync(setOf(b)).size)
    }

    @Test fun aFailedTransactionIsNotATrade() {
        fun frame(err: String) = JSONObject("""{"method":"logsNotification","params":{"result":{"value":{"signature":"s","err":$err,"logs":["x"]}}}}""")
        assertEquals("s" to listOf("x"), HeldTape9726.landed(frame("null")))
        assertNull(HeldTape9726.landed(frame("{}")))
        assertNull(HeldTape9726.landed(JSONObject("""{"id":1,"result":3}""")))
    }

    @Test fun anExitWithNoTradesSaysSo() { assertEquals("flow60s=NONE", CoinExit9452.ownFlow9726(null)) }
}
