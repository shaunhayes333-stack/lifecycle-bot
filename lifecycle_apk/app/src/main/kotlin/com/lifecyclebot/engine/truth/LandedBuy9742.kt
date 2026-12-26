package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.TradeVerifier
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.util.IdleThreads9728
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9742 §A_CONFIRMED_BUY_IS_BOOKED_AT_ONCE (R230) — owner, 26 Dec 2026 18:33: "fix it": "Buys are booked up to 46 seconds late,
 * and the bot can't sell until they are." A confirmed buy's booking waited in the shared side-effect queue (8 low-priority threads
 * that also carry LLM calls), slept 1.5 s, read the transaction, slept 6 s when a node had not indexed it, and then read the same
 * transaction again through the full RPC ladder. The receipt is now read from the moment of confirmation, several nodes beside
 * each other, every quarter second; the booking has its own threads and uses that receipt. Without one it does what it did.
 */
object LandedBuy9742 {
    const val READ_FOR_MS_9742 = 12_000L
    private const val HANDOFF_MS = READ_FOR_MS_9742 + 3_000L
    private fun elapsedMs(start: Long) = (System.nanoTime() - start) / 1_000_000L
    private const val THREADS = 6

    private val readers = IdleThreads9728.fixed(THREADS) { r -> Thread(r, "landed-buy-read-9742").apply { isDaemon = true } }
    /** The booking of a confirmed buy: nothing else runs here. */
    val booking: CoroutineDispatcher =
        IdleThreads9728.fixed(THREADS) { r -> Thread(r, "landed-buy-book-9742").apply { isDaemon = true } }.asCoroutineDispatcher()

    /** A read under way for one confirmed signature. */
    class Read internal constructor(val confirmedAtMs: Long, private val answer: CompletableFuture<TradeVerifier.BuyResult?>,
                                    private val start: Long = System.nanoTime()) {
        internal val noted = java.util.concurrent.atomic.AtomicBoolean()
        internal fun ageMs() = elapsedMs(start)
        /** The receipt, waiting for it at most [ms]; null when there is none by then. */
        fun await(ms: Long): TradeVerifier.BuyResult? = try { answer.get(ms.coerceAtLeast(0L), TimeUnit.MILLISECONDS) } catch (_: Exception) { null }
        internal fun awaitToEnd(): TradeVerifier.BuyResult? = await(HANDOFF_MS - ageMs())
    }

    fun begin(wallet: SolanaWallet, sig: String, mint: String): Read =
        begin(System.currentTimeMillis()) { TradeVerifier.lookOnce9742(wallet, sig, mint) }

    internal fun begin(nowMs: Long, look: () -> TradeVerifier.BuyResult?): Read {
        val answer = CompletableFuture<TradeVerifier.BuyResult?>()
        val read = Read(nowMs, answer)
        try {
            readers.execute {
                val r = try { until(READ_FOR_MS_9742, read::ageMs, Thread::sleep, look) } catch (_: Exception) { null }
                if (r != null) note(receipts, read.ageMs()) else noReceipt.incrementAndGet()
                answer.complete(r)
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { noReceipt.incrementAndGet(); answer.complete(null) }
        return read
    }

    /** Pure of any clock: looks until one look answers or [endMs] is reached. */
    internal fun <T : Any> until(endMs: Long, clock: () -> Long, sleep: (Long) -> Unit, look: () -> T?): T? {
        var n = 0
        while (true) {
            look()?.let { return it }
            val gap = gapMs(n++)
            if (clock() + gap >= endMs) return null
            sleep(gap)
        }
    }

    /** Pure: the pause after look [n]: 250 ms for the first eight, then 1 s. */
    internal fun gapMs(n: Int): Long = if (n < 8) 250L else 1_000L

    // ── the record: confirmation -> receipt, confirmation -> booked ──
    private val receipts = ArrayDeque<Long>()
    private val booked = ArrayDeque<Long>()
    private val noReceipt = AtomicLong()
    private fun note(to: ArrayDeque<Long>, ms: Long) = synchronized(to) { to.addLast(ms); while (to.size > 200) to.removeFirst() }
    private val rejectedApplies = AtomicLong()
    private val unknownClock = AtomicLong()
    internal fun recordApply9742(read: Read?, applied: Boolean) {
        if (!applied) { rejectedApplies.incrementAndGet(); return }
        if (read == null) { unknownClock.incrementAndGet(); return }
        if (read.noted.compareAndSet(false, true)) note(booked, read.ageMs())
    }

    fun statusLine9742(): String {
        fun of(x: ArrayDeque<Long>): String = synchronized(x) {
            if (x.isEmpty()) "n=0" else x.sorted().let { "n=${it.size} p50=${it[it.size / 2]}ms max=${it.last()}ms" } + " last=[${x.takeLast(8).joinToString(",")}]"
        }
        return "landedBuy9742{confirmed->receipt ${of(receipts)} confirmed->booked ${of(booked)} noFastReceipt=${noReceipt.get()} rejectedApplies=${rejectedApplies.get()} unknownBookedClock=${unknownClock.get()} " +
            "rule=a confirmed buy's receipt is read at once from several nodes and booked on its own threads}"
    }
}
