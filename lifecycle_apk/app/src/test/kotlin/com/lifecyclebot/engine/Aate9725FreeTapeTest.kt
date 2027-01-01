package com.lifecyclebot.engine

import com.lifecyclebot.network.FreeTape9725
import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.WireSockets9391
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9725 — the free, compressed stream of every pump.fun trade, and how one connection hands over to the next. */
class Aate9725FreeTapeTest {
    private val sec0 = 1_766_570_000L
    private val t0 = sec0 * 1_000L

    /** Records what the relay asks for; time and trades are the test's own. */
    private class Net : FreeTape9725.Wire {
        val open = LinkedHashSet<Long>(); val everOpened = ArrayList<Long>(); val wakes = ArrayList<Long>(); var gaps = 0
        override fun open(id: Long) { open.add(id); everOpened.add(id) }
        override fun close(id: Long) { open.remove(id) }
        override fun wakeIn(waitMs: Long) { wakes.add(waitMs) }
        override fun gap() { gaps++ }
    }

    /** One trade a second of chain time on [id], arriving [delay] ms late, for chain seconds [from] until [until] (from t0). */
    private fun FreeTape9725.Relay.trades(id: Long, from: Int, until: Int, delay: (Int) -> Long) {
        for (s in from until until) (t0 + s * 1_000L + delay(s)).let { onTrade(id, sec0 + s, it, it) }
    }

    private fun started(net: Net) = FreeTape9725.Relay(net).apply { start(); tick(t0) }

    @Test fun a_steady_connection_is_left_alone() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 600) { 1_100L + it % 4 * 900L }
        assertEquals(listOf(1L), net.everOpened); assertEquals(0, net.gaps)
    }

    @Test fun a_slipping_connection_ends_only_after_it_reached_its_successors_start() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 40) { 1_100L }
        r.trades(1, 40, 46) { 7_000L }                       // 6 s behind its own start, for over 3 s
        assertEquals("the successor opens while the first still runs", listOf(1L, 2L), net.open.toList())
        r.trades(2, 53, 54) { 1_100L }                       // the successor begins at second 53
        assertTrue(1L in net.open)
        r.trades(1, 46, 54) { 7_000L }                       // the first still owes 46 to 53
        assertTrue("second 53 may hold more trades", 1L in net.open)
        r.trades(1, 54, 55) { 7_000L }
        assertEquals(listOf(2L), net.open.toList())
        assertEquals("nothing was missed", 0, net.gaps)
        assertEquals(1L, r.handovers.get())
    }

    @Test fun one_that_never_catches_up_is_closed_and_counted_as_a_gap() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 30) { 1_100L }
        r.trades(1, 30, 50) { it * 600L }                    // the link brings less than the chain sends
        r.trades(2, 80, 81) { 1_100L }
        r.tick(t0 + 81_100L + FreeTape9725.Relay.FINISH_MS)
        assertEquals(listOf(2L), net.open.toList()); assertEquals(1, net.gaps)
    }

    @Test fun a_late_node_does_not_open_connection_after_connection() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 30) { 1_100L }
        r.trades(1, 30, 90) { 9_000L }                       // the second one is open but brings nothing
        assertEquals(listOf(1L, 2L), net.everOpened)
    }

    @Test fun a_wrong_phone_clock_is_not_a_slip() {
        for (off in longArrayOf(20_000L, -20_000L)) {
            val net = Net(); val r = started(net)
            r.trades(1, 0, 120) { 1_100L + off }
            assertEquals(listOf(1L), net.everOpened)
            r.trades(1, 120, 130) { 8_000L + off }
            assertEquals("and a real slip still shows", listOf(1L, 2L), net.everOpened)
        }
    }

    @Test fun a_connection_that_delivered_is_followed_at_once_and_the_miss_is_counted() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 26) { 1_100L }
        r.onLost(1, "FAIL_ProtocolException", t0 + 27_200L)
        assertEquals(listOf(FreeTape9725.Relay.AGAIN_MS), net.wakes)
        assertTrue("still carrying across the change", r.delivering(t0 + 28_000L))
        r.openIfNone(t0 + 27_200L + FreeTape9725.Relay.AGAIN_MS)
        r.trades(2, 28, 29) { 1_100L }
        assertEquals(1, net.gaps)
    }

    @Test fun a_node_that_refuses_is_asked_less_and_less() {
        val net = Net(); val r = started(net)
        var now = t0
        repeat(4) { i -> r.onLost(i + 1L, "FAIL_429", now); now += net.wakes.last(); r.openIfNone(now) }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L), net.wakes)
        assertFalse(r.delivering(now))
    }

    @Test fun a_silent_connection_is_replaced_and_no_longer_carries() {
        val net = Net(); val r = started(net)
        r.trades(1, 0, 10) { 1_100L }
        assertFalse(r.delivering(t0 + 30_000L))
        r.tick(t0 + 45_000L)
        assertFalse(1L in net.open); assertEquals(1L, r.quiet.get())
    }

    @Test fun a_wait_inside_the_app_is_not_a_dead_connection() {
        val net = Net(); val r = started(net)
        for (s in 0 until 60) r.onTrade(1, sec0 + s, t0 + s * 1_000L + 1_100L, t0 + s * 1_000L + 26_100L)   // read 25 s after arrival
        assertTrue(r.delivering(t0 + 86_000L)); r.tick(t0 + 86_000L)
        assertEquals(listOf(1L), net.open.toList())
    }

    @Test fun nothing_opens_before_the_bot_starts_or_after_it_stops() {
        val net = Net(); val r = FreeTape9725.Relay(net)
        r.tick(t0); assertTrue(net.everOpened.isEmpty())
        r.start(); r.tick(t0); r.trades(1, 0, 5) { 1_100L }; r.stop()
        assertTrue(net.open.isEmpty()); assertFalse(r.delivering(t0 + 6_000L))
        r.onLost(1, "CLOSED_1000", t0 + 6_000L); r.tick(t0 + 600_000L)
        assertEquals(listOf(1L), net.everOpened)
    }

    @Test fun its_bytes_have_their_own_row() {
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        try {
            val feeder = Thread { server.accept().use { it.getOutputStream().write(ByteArray(5_000)) } }.apply { isDaemon = true; start() }
            WireSockets9391.named9725("t-9725").createSocket().use { s ->
                s.connect(java.net.InetSocketAddress(server.inetAddress, server.localPort), 2_000)
                s.getInputStream().readBytes()
            }
            feeder.join(2_000)
            assertEquals(5_000L, WireSockets9391.inBytes9725("t-9725"))
        } finally { server.close() }
    }

    @Test fun helius_still_carries_the_tape_when_the_free_node_does_not() {
        val d = HeliusCurveTape8354
        assertEquals(HeliusCurveTape8354.Source8354.HELIUS_PROGRAM to HeliusCurveTape8354.Transport8354.LOGS,
            d.decide8354(false, 0, false, true, enhancedOk = true, sharedUp = true))
        assertEquals(HeliusCurveTape8354.Source8354.HELIUS_PROGRAM to HeliusCurveTape8354.Transport8354.ENHANCED,
            d.decide8354(false, 0, false, true, enhancedOk = true, sharedUp = false))
        assertTrue(d.needsPerMint8751(HeliusCurveTape8354.Transport8354.FREE_NODE, 60_000L, false, 60_000L))
        assertFalse(d.needsPerMint8751(HeliusCurveTape8354.Transport8354.FREE_NODE, 60_000L, true, 100L))
    }

    /** V5.0.10017 (R198 amended, owner 1 Jan 2027: "helius is the core") — Helius first; the free node is its backup. */
    @Test fun helius_is_the_core_and_the_free_node_its_backup() {
        val f = listOf("src/main/kotlin/com/lifecyclebot", "app/src/main/kotlin/com/lifecyclebot", "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot")
            .map { File(it, "network/HeliusCurveTape8354.kt") }.first { it.isFile }.readText()
        val sync = f.substringAfter("fun sync8354(").substringBefore("private fun apply(")
        assertTrue(sync.indexOf("decide8354(") in 1 until sync.indexOf("feedOf10017(helius, FreeTape9725.carries(nowMs))"))
        assertFalse(sync.contains("FreeTape9725.overloaded(nowMs)"))
        assertFalse(f.substringAfter("internal fun onFreeFrame9725(").substringBefore("\n").contains("noteBytes8354"))
    }
}
