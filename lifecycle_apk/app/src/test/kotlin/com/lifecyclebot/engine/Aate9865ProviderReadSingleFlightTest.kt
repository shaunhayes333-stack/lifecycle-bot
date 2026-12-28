package com.lifecyclebot.engine

import com.lifecyclebot.network.BirdeyeApi
import com.lifecyclebot.network.ProviderReadSingleFlight9865
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class Aate9865ProviderReadSingleFlightTest {
    @Test fun exactReadSharesOnlyInFlightAndNeverReturnsACompletedCachedAnswer() {
        val calls = AtomicInteger()
        val enter = CountDownLatch(1)
        val release = CountDownLatch(1)
        val answers = CopyOnWriteArrayList<String>()
        val key = ProviderReadSingleFlight9865.Key("fixture", "/price?address=exact", "test-key")
        val leader = thread {
            val result = ProviderReadSingleFlight9865.read(key, 5_000L) {
                calls.incrementAndGet()
                enter.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                "fresh"
            }
            answers.add(requireNotNull(result))
        }
        val followers = arrayListOf<Thread>()
        try {
            assertTrue(enter.await(5, TimeUnit.SECONDS))
            repeat(12) {
                followers += thread {
                    val result = ProviderReadSingleFlight9865.read(key, 5_000L) { calls.incrementAndGet(); "wrong-duplicate" }
                    answers.add(requireNotNull(result))
                }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (followers.any { it.state != Thread.State.TIMED_WAITING } && System.nanoTime() < deadline) Thread.sleep(2)
            assertTrue(followers.all { it.state == Thread.State.TIMED_WAITING })
            // No cross-key/account/urgency or endpoint reuse, even while this read is blocked.
            for (different in listOf(key.copy(url = "/price?address=other"), key.copy(credential = "other-key"), key.copy(emergency = true))) {
                assertEquals("distinct", ProviderReadSingleFlight9865.read(different, 1) { calls.incrementAndGet(); "distinct" })
            }
            release.countDown()
            leader.join(5_000); followers.forEach { it.join(5_000) }
            assertEquals(List(13) { "fresh" }, answers.toList())
            assertEquals(4, calls.get())
            assertEquals("new-observation", ProviderReadSingleFlight9865.read(key, 1) { calls.incrementAndGet(); "new-observation" })
            assertEquals(5, calls.get())
        } finally {
            release.countDown()
            leader.join(5_000); followers.forEach { it.join(5_000) }
        }
    }

    @Test fun freshlyParsedReadOnlyJsonUsesOneParseAcrossConcurrentReaders() {
        val reads = com.lifecyclebot.network.ExactProviderReads9865<org.json.JSONObject>()
        val key = ProviderReadSingleFlight9865.Key("keyless-price:jupiter", "/price/v3?ids=fixture")
        val parses = AtomicInteger()
        val enter = CountDownLatch(1)
        val release = CountDownLatch(1)
        val seen = CopyOnWriteArrayList<Double>()
        val leader = thread {
            val answer = reads.read(key, 5_000L) {
                enter.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                parses.incrementAndGet()
                org.json.JSONObject("""{"fixture":{"usdPrice":12.5}}""")
            }
            seen.add(requireNotNull(answer).getJSONObject("fixture").getDouble("usdPrice"))
        }
        val followers = arrayListOf<Thread>()
        try {
            assertTrue(enter.await(5, TimeUnit.SECONDS))
            repeat(8) {
                followers += thread {
                    val answer = reads.read(key, 5_000L) {
                        parses.incrementAndGet()
                        org.json.JSONObject("""{"fixture":{"usdPrice":99}}""")
                    }
                    seen.add(requireNotNull(answer).getJSONObject("fixture").getDouble("usdPrice"))
                }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (followers.any { it.state != Thread.State.TIMED_WAITING } && System.nanoTime() < deadline) Thread.sleep(2)
            assertTrue(followers.all { it.state == Thread.State.TIMED_WAITING })
            release.countDown()
            leader.join(5_000); followers.forEach { it.join(5_000) }
            assertEquals(List(9) { 12.5 }, seen.toList())
            assertEquals(1, parses.get())
            val next = reads.read(key, 1) {
                parses.incrementAndGet()
                org.json.JSONObject("""{"fixture":{"usdPrice":13}}""")
            }
            assertEquals(13.0, requireNotNull(next).getJSONObject("fixture").getDouble("usdPrice"), 0.0)
            assertEquals(2, parses.get())
        } finally {
            release.countDown()
            leader.join(5_000); followers.forEach { it.join(5_000) }
        }
    }

    @Test fun missingBirdeyeKeyDoesNotReservePaidNormalOrEmergencyReads() {
        fun attempts(): Long = BirdeyeBudgetGate.statusLine8287().substringAfter("attempted=").substringBefore(' ').toLong()
        val before = attempts()
        val api = BirdeyeApi("")
        repeat(100) {
            assertNull(api.getTokenPrice("So11111111111111111111111111111111111111112"))
            assertNull(api.getTokenPriceEmergency("So11111111111111111111111111111111111111112"))
        }
        assertEquals(before, attempts())
    }
}
