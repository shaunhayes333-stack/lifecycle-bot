package com.lifecyclebot.engine
import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.DowntimeRecovery8430 as rec
import com.lifecyclebot.network.OhlcvRequestQueue8401 as queue
import org.junit.*
import org.junit.Assert.*

class DowntimeTerminalReceiptTest {
    private val boot = 1_800_000_000_000L
    private val target = boot - 600_000L
    private val deadline = target + 120_000L
    private val now = boot + 2_000L
    private val expiry = boot + rec.RECOVERY_WINDOW_MS_8430 + 1
    private fun read(m: String, t: Long = now) = rec.candleMark8430(m, target, target, deadline, boot, t)
    @Before fun setup() = rec.resetForTest8430()
    @After fun cleanup() = rec.resetForTest8430()
    @Test fun refusalsCannotHideRecoveryAndExpiryOfEarlierAcceptedRequests() {
        repeat(150) { assertTrue(read("accepted$it").waiting) }
        repeat(2930) { assertFalse(read("over$it").waiting) }
        val name = rec.takeQueued8527(now)!!
        rec.completeFetch8527(name, queue.Answer(queue.State.ANSWERED_BARS,
            listOf(Candle(target - 60_000L,0.123,0.0,0.0,0.0))), now)
        assertEquals(target, read(name).mark!!.observedAtMs)
        rec.expireQueued8527(expiry)
        assertArrayEquals(longArrayOf(0,1,1,3079,0,0), rec.counts8438())
        assertEquals("RECOVERED", rec.receipt8535(name))
        repeat(2930) { assertEquals("BOOT_CAPACITY",rec.receipt8535("over$it")) }
        for (i in 1 until 150) {
            assertFalse(read("accepted$i", expiry).waiting)
            assertEquals("RETRY_WINDOW_EXPIRED", rec.receipt8535("accepted$i"))
        }
    }
    @Test fun localRequeuesHaveNoProviderVerdict() {
        repeat(150) { assertTrue(read("ok$it").waiting) }
        repeat(199) { assertFalse(read("over$it").waiting) }
        repeat(26) {
            val name=rec.takeQueued8527(now)!!
            rec.completeFetch8527(name,queue.Answer(queue.State.WAIT_BUDGET),now)
            assertNull(rec.receipt8535(name))
        }
        assertEquals("ok26",rec.takeQueued8527(now))
        assertArrayEquals(longArrayOf(149,0,0,199,0,0),rec.counts8438())
        assertTrue(rec.statusLine8430().contains("localWait8527=26 providerFail8527=0"))
    }
}
