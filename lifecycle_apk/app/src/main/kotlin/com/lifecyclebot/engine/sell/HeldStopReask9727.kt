package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.StopMarkConfirm8418
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * V5.0.9727 §A_HELD_STOP_ASKS_AGAIN_ITSELF — P0-03 / P0-04 of the 24 Dec repair order. A loss stop with no read of its own
 * pool waits 6 s for one (StopMarkConfirm8418), but nothing asked it again when the 6 s ended: it waited for whichever sweep
 * came next, and with a quiet price feed only the 30 s risk clock does. PAWSEVE (5mvYp9, SHITCOIN, 23 Dec, 5.0.9724): its
 * stop was first asked at 22:55:31.4 on its own pool's mark and still held "awaiting the read" at 22:56:05.8, 34 s later;
 * it was sold at -24.3 %. A held stop now asks again every second until the read answers it, its own wait ends, its lot
 * changes or 32 s pass. The hold's rules, lines and proofs are untouched: this only makes the wait as long as it says.
 */
object HeldStopReask9727 {
    internal const val GAP_MS = 1_000L
    internal const val MAX_MS = 32_000L   // past StopMarkConfirm8418.MAX_UNREAD_HOLD_MS_8759

    private val heldAt = ConcurrentHashMap<String, Long>()
    private val running = ConcurrentHashMap<String, Boolean>()
    private val armed = AtomicLong(0); private val asks = AtomicLong(0); private val answered = AtomicLong(0); private val ranOut = AtomicLong(0)
    private val scope by lazy { CoroutineScope(SupervisorJob()) }

    /** Pure: only a stop still waiting for its first read is asked again; a stop its read refuted is over. */
    internal fun waits(hold: String): Boolean = hold == StopMarkConfirm8418.HOLD_AWAITING_9580 || hold == StopMarkConfirm8418.HOLD_OFF_VENUE_9580

    /** [key] = the position. [sameLot] ends the loop; [ask] makes the same request again through every check it has. */
    fun arm(key: String, hold: String, reason: String, sameLot: () -> Boolean, ask: () -> Unit) {
        if (key.isBlank() || !waits(hold)) return
        heldAt[key] = System.nanoTime()
        if (running.putIfAbsent(key, true) != null) return
        armed.incrementAndGet()
        val job = try { scope.launch(EmergencyExitDispatcher7807.forReason(reason)) { loop(key, sameLot, ask) } }
            catch (_: Throwable) { running.remove(key); heldAt.remove(key); return }
        job.invokeOnCompletion { running.remove(key); heldAt.remove(key) }
    }

    internal suspend fun loop(key: String, sameLot: () -> Boolean, ask: () -> Unit, gapMs: Long = GAP_MS, maxMs: Long = MAX_MS) {
        val until = System.nanoTime() + maxMs * 1_000_000L
        while (System.nanoTime() < until) {
            delay(gapMs)
            if (!sameLot()) return
            val before = System.nanoTime()
            asks.incrementAndGet()
            try { ask() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) {}
            if ((heldAt[key] ?: 0L) - before < 0L) { answered.incrementAndGet(); return }   // this ask was not held again
        }
        ranOut.incrementAndGet()
    }

    /** Test seam: what [arm] records on a hold. */
    internal fun held(key: String) { heldAt[key] = System.nanoTime() }

    fun line9727(): String = "heldStopReask9727{armed=${armed.get()} asks=${asks.get()} endedByAnswer=${answered.get()} ranOut=${ranOut.get()} " +
        "rule=a loss stop held for a pool read asks again every ${GAP_MS / 1000} s, not at the next sweep}"
}
