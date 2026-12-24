package com.lifecyclebot.engine

import com.lifecyclebot.network.CoinLanes9728
import com.lifecyclebot.network.FreeTape9725
import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.PumpMints9105
import com.lifecyclebot.network.PumpSwapTape8307
import com.lifecyclebot.network.PumpTx9728
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** V5.0.9728 — only a transaction's events leave the socket's reader, and each coin's are handled in order on its own lane. */
class Aate9728TapeHandoffTest {
    private val PUMP = HeliusCurveTape8354.PUMP_PROGRAM_8354
    private val A = "B6DfUsHYvvDjunsCWFiYcJSNMghfW7W3Hr82wSGqpump"
    private val B = "9BB6NFEcjBCtnNLFko2FqVQBq8HHM13kCyYcdQbgpump"
    private val UNKNOWN = "4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ"
    private val USER = "4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"

    @Before fun fresh() = PumpMints9105.resetForTest9105()
    @After fun back() = PumpMints9105.resetForTest9105()

    private fun u64(v: Long) = ByteArray(8) { i -> ((v ushr (8 * i)) and 0xFF).toByte() }
    private fun trade(mint: String, sol: Long = 1_000_000_000L, sec: Long = 1_760_000_123L): String {
        val o = java.io.ByteArrayOutputStream()
        o.write(byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()))
        o.write(Base58.base58Decode(mint)); o.write(u64(sol)); o.write(u64(30_000_000_000_000L))
        o.write(byteArrayOf(1)); o.write(Base58.base58Decode(USER)); o.write(u64(sec))
        o.write(u64(31_000_000_000L)); o.write(u64(1_040_000_000_000_000L)); o.write(u64(1_000_000_000L)); o.write(u64(760_000_000_000_000L))
        return "Program data: " + java.util.Base64.getEncoder().encodeToString(o.toByteArray())
    }
    private fun frame(logs: List<String>, err: Any = JSONObject.NULL, sig: String = "sig9728") = JSONObject()
        .put("jsonrpc", "2.0").put("method", "logsNotification").put("params", JSONObject().put("subscription", 7).put("result", JSONObject()
            .put("context", JSONObject().put("slot", 1)).put("value", JSONObject().put("signature", sig).put("err", err).put("logs", JSONArray(logs))))).toString()

    private fun same(logs: List<String>) {
        val want = PumpTx9728.of(logs, "sig9728"); val got = PumpTx9728.read(frame(logs))!!
        assertEquals(want.sig, got.sig)
        assertEquals(want.creates.map { it.mint }, got.creates.map { it.mint })
        assertEquals(want.trades.map { it.mint to it.emitted }, got.trades.map { it.mint to it.emitted })
        want.trades.zip(got.trades).forEach { (x, y) -> assertArrayEquals(x.bytes, y.bytes) }
    }

    @Test fun a_message_gives_the_same_events_as_its_log_lines() {
        same(listOf("Program $PUMP invoke [1]", "Program log: Instruction: Buy", trade(A), "Program $PUMP success"))
        same(listOf("Program log: a \"quoted\" \\ line, ] and \" too", trade(A), "Program log: ünïcode", trade(B)))
        same(listOf("Program $PUMP invoke [1]", trade(UNKNOWN), "Program $PUMP success"))
        same(listOf("Program data: AAAA", "Program log: nothing here"))
        same(emptyList())
    }

    @Test fun an_unknown_coin_is_believed_only_from_the_program_itself() {
        val own = PumpTx9728.read(frame(listOf("Program $PUMP invoke [1]", trade(UNKNOWN), "Program $PUMP success")))!!
        assertEquals(true, own.trades.single().emitted)
        val other = PumpTx9728.read(frame(listOf("Program $USER invoke [1]", trade(UNKNOWN), "Program $USER success")))!!
        assertEquals(false, other.trades.single().emitted)
        assertNull("a known coin is not asked", PumpTx9728.read(frame(listOf(trade(A))))!!.trades.single().emitted)
    }

    @Test fun a_failed_or_unsigned_transaction_holds_nothing() {
        assertNull(PumpTx9728.read(frame(listOf(trade(A)), err = JSONObject().put("InstructionError", JSONArray().put(0).put("Custom")))))
        assertNull(PumpTx9728.read(frame(listOf(trade(A)), sig = "")))
        assertNull(PumpTx9728.read("{\"jsonrpc\":\"2.0\",\"result\":5,\"id\":1}"))
        assertNull(PumpTx9728.read(frame(listOf(trade(A))).dropLast(40)))
    }

    @Test fun the_chain_second_is_the_trades_own() =
        assertEquals(1_760_000_123L, PumpTx9728.read(frame(listOf(trade(A))))!!.trades.single().chainSec)

    @Test fun a_transaction_of_two_coins_is_split_and_keeps_each_ones_order() {
        val tx = PumpTx9728.of(listOf(trade(A, 1), trade(B, 2), trade(A, 3)), "s")
        val by = tx.byCoin().toMap()
        assertEquals(setOf(A, B), by.keys)
        assertEquals(listOf(tx.trades[0], tx.trades[2]), by.getValue(A).trades)
        val single = PumpTx9728.of(listOf(trade(A, 1), trade(A, 3)), "s")
        assertTrue(single.byCoin().single().second === single)
    }

    @Test fun one_coin_keeps_its_order_and_a_stuck_coin_holds_up_only_its_lane() {
        val seen = Collections.synchronizedList(ArrayList<Pair<String, Int>>())
        val hold = CountDownLatch(1); val free = CountDownLatch(200); val all = CountDownLatch(401)
        val lanes = CoinLanes9728<Pair<String, Int>>("t9728", 3, 4_096, {}) { v ->
            if (v.second < 0) hold.await()
            seen.add(v); if (v.first == "free") free.countDown(); all.countDown()
        }
        val stuck = (0..50).map { "stuck$it" }.first { lanes.laneOf(it) != lanes.laneOf("free") }
        lanes.offer(stuck, stuck to -1)
        for (i in 0 until 200) { lanes.offer(stuck, stuck to i); lanes.offer("free", "free" to i) }
        assertTrue("the other lane never waited for the stuck one", free.await(5, TimeUnit.SECONDS))
        assertTrue(seen.none { it.first == stuck })
        hold.countDown()
        assertTrue(all.await(5, TimeUnit.SECONDS))
        for (c in listOf("free", stuck)) assertEquals((0 until 200).toList(), seen.filter { it.first == c && it.second >= 0 }.map { it.second })
    }

    @Test fun a_step_that_fails_does_not_stop_its_lane() {
        val done = CountDownLatch(1)
        val lanes = CoinLanes9728<Int>("f9728", 1, 16, {}) { if (it == 0) throw IllegalStateException("bad event") else done.countDown() }
        lanes.offer("c", 0); lanes.offer("c", 1)
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test fun a_stream_that_brings_a_coin_nothing_is_rested_and_asked_again() {
        val t0 = 1_800_000_000_000L; val m = "Rested9728AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        assertTrue(PumpSwapTape8307.worthStreaming9728(m, t0))
        repeat(199) { PumpSwapTape8307.noteYield9728(m, false, t0) }
        assertTrue("not before it has been given a fair number", PumpSwapTape8307.worthStreaming9728(m, t0))
        PumpSwapTape8307.noteYield9728(m, false, t0)
        assertFalse(PumpSwapTape8307.worthStreaming9728(m, t0 + 1))
        assertTrue(PumpSwapTape8307.worthStreaming9728(m, t0 + PumpSwapTape8307.REST_MS_9728))
        val paying = "Paying9728AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        repeat(1_000) { PumpSwapTape8307.noteYield9728(paying, it % 10 == 0, t0) }
        assertTrue("one trade in ten messages is worth keeping", PumpSwapTape8307.worthStreaming9728(paying, t0 + 1))
    }

    @Test fun a_coin_keeps_its_own_stream_while_the_free_node_is_not_carrying_it() {
        assertFalse(FreeTape9725.carries(System.currentTimeMillis()))
        assertFalse(HeliusCurveTape8354.carriedFree9728(A, System.currentTimeMillis()))
    }
}
