package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.RunnerModel8861
import com.lifecyclebot.engine.truth.TreeRanker8737
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The actual live-print owner; seed only its private birth buffer to avoid external birth I/O. */
class Aate9320LaunchAgeBufferTest {
    private val head = LaunchAge9073
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val born = 1_796_581_698_000L
    private var priorSol = 0.0

    private fun policy(score: Double) = LaunchAge9073.Policy9073(
        TreeRanker8737.Model(score, List(LaunchAge9073.FEATURES_9073.size) { DoubleArray(0) },
            emptyList(), 2_000, born - 1L),
        0.5, 1, 0.9, LaunchAge9073.Rec9073(), LaunchAge9073.Rec9073(), born - 1L, born - 3_600_001L,
    )

    @Suppress("UNCHECKED_CAST")
    private fun buffers(): MutableMap<String, Any> {
        val field = head.javaClass.getDeclaredField("bufs").apply { isAccessible = true }
        return field.get(head) as MutableMap<String, Any>
    }

    private fun seed(asset: String = mint): Any {
        val type = head.javaClass.declaredClasses.single { it.simpleName == "Buf" }
        val constructor = type.getDeclaredConstructor(java.lang.Long.TYPE).apply { isAccessible = true }
        return constructor.newInstance(born).also { buffers()[asset] = it }
    }

    private fun count(buffer: Any) = buffer.javaClass.getDeclaredField("n").let {
        it.isAccessible = true; it.getInt(buffer)
    }

    private fun times(buffer: Any) = buffer.javaClass.getDeclaredField("t").let {
        it.isAccessible = true; it.get(buffer) as LongArray
    }

    private fun prices(buffer: Any) = buffer.javaClass.getDeclaredField("p").let {
        it.isAccessible = true; it.get(buffer) as DoubleArray
    }

    private fun print(age: Long, asset: String = mint, price: Double = 1.0e-7) =
        head.onPrint9073(asset, born + age, born + age, price, 0.5, true, "wallet-$age")

    @Before fun start() {
        priorSol = WalletManager.lastKnownSolPrice
        WalletManager.lastKnownSolPrice = 80.0
        head.publishForTest9073(policy(0.0), true)
    }

    @After fun stop() {
        head.publishForTest9073(null, false)
        WalletManager.lastKnownSolPrice = priorSol
    }

    @Test fun unscorable_burst_stops_retaining_prints_without_rewriting_its_prefix() {
        val buffer = seed()
        repeat(10_000) { print(it.toLong(), price = (it + 1) * 1.0e-9) }
        assertEquals(RunnerModel8861.MAX_PRINTS_8861, count(buffer))
        assertTrue("five growing arrays remain bounded", times(buffer).size <= 512)
        for (i in 0 until count(buffer)) {
            assertEquals(i.toLong(), times(buffer)[i])
            assertEquals((i + 1) * 1.0e-9, prices(buffer)[i], 0.0)
        }
        assertNull(head.activeFireId9073(mint, born + 10_000L))
    }

    @Test fun all_400_prints_remain_eligible_at_the_next_due_age_before_the_excess_print() {
        head.publishForTest9073(policy(1.0), true)
        val buffer = seed()
        repeat(400) { print(it.toLong()) }
        print(20_001L)
        assertEquals(400, count(buffer))
        assertEquals("$mint|9073|20", head.activeFireId9073(mint, born + 20_001L))
    }

    @Test fun overflow_before_a_due_age_cannot_score_a_frozen_400_print_prefix_later() {
        head.publishForTest9073(policy(1.0), true)
        seed()
        repeat(401) { print(it.toLong()) }
        print(20_001L)
        print(30_001L)
        print(120_001L)
        assertNull(head.activeFireId9073(mint, born + 120_001L))
    }

    @Test fun invalid_prints_do_not_spend_the_last_eligible_slot() {
        head.publishForTest9073(policy(1.0), true)
        val buffer = seed()
        repeat(399) { print(it.toLong()) }
        print(400L, price = Double.NaN)
        print(401L, price = 0.0)
        print(-1L)
        assertEquals(399, count(buffer))
        print(402L)
        print(20_001L)
        assertEquals(400, count(buffer))
        assertNotNull(head.activeFireId9073(mint, born + 20_001L))
    }

    @Test fun a_thin_first_age_can_still_fire_at_its_later_eligible_age() {
        head.publishForTest9073(policy(1.0), true)
        val buffer = seed()
        print(1L); print(2L); print(20_001L)
        assertEquals(3, count(buffer))
        assertNull(head.activeFireId9073(mint, born + 20_001L))
        print(30_001L)
        assertEquals("$mint|9073|30", head.activeFireId9073(mint, born + 30_001L))
    }

    @Test fun unknown_sol_at_overflow_cannot_become_a_later_new_fire() {
        head.publishForTest9073(policy(1.0), true)
        seed()
        repeat(400) { print(it.toLong()) }
        WalletManager.lastKnownSolPrice = 0.0
        print(20_001L)
        WalletManager.lastKnownSolPrice = 80.0
        print(30_001L)
        assertNull(head.activeFireId9073(mint, born + 30_001L))
    }

    @Test fun one_overflow_does_not_retire_another_mints_valid_signal() {
        head.publishForTest9073(policy(1.0), true)
        seed()
        repeat(401) { print(it.toLong()) }
        val other = "HMJBpHAaDYYm3D9mWYQ31wu4oEm7k3xThd3SfBFzpump"
        seed(other)
        repeat(3) { print(it.toLong(), other) }
        print(20_001L, other)
        assertNull(head.activeFireId9073(mint, born + 20_001L))
        assertEquals("$other|9073|20", head.activeFireId9073(other, born + 20_001L))
    }

    @Test fun concurrent_prints_share_one_bounded_owner() {
        val buffer = seed()
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        val failure = AtomicReference<Throwable?>(null)
        repeat(4) { worker ->
            Thread {
                try {
                    assertTrue(start.await(5L, TimeUnit.SECONDS))
                    repeat(2_000) { print((worker * 2_000 + it).toLong()) }
                } catch (error: Throwable) {
                    failure.compareAndSet(null, error)
                } finally { done.countDown() }
            }.start()
        }
        start.countDown()
        assertTrue("workers finish", done.await(10L, TimeUnit.SECONDS))
        failure.get()?.let { throw AssertionError("print worker failed", it) }
        assertEquals(400, count(buffer))
        assertTrue(times(buffer).size <= 512)
        assertNull(head.activeFireId9073(mint, born + 8_000L))
    }
}
