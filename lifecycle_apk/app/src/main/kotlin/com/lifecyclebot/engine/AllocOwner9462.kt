package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.ThreadContextElement

/**
 * V5.0.9462 §EVERY_BYTE_HAS_AN_OWNER — owner, 13 Dec 01:14: "its at full fucking heap still dude wtf ... 511/512".
 * The 00:46 report (5.0.9460, 24 min up): 78,983 MB allocated (3,257 MB/min), threads blocked on garbage collection 64 % of the
 * wall clock (90 % since the last read), 340 blocking collections for 932 s, the live floor 231 MB of 512. Inside the meter's
 * two windows (AllocMeter9261, 4 min, 3,730 MB/min = ~14.9 GB) every metered job together owns ~5.1 GB (the native pass
 * ~1.2 MB a pass x 277 a minute, the advisory sheet refresh, the labeler 35.8 MB a run): about two thirds of the app's
 * allocation has no named owner, because a job is metered only where a meter was written around it by hand.
 *
 * Two ledgers that need no hand-written meter, filled only while the runtime's counters are on (the same windows, and any job
 * holding them):
 *  - by coroutine scope: every CoroutineScope the app builds carries [of]; each resume of a coroutine on a thread is charged
 *    the bytes that thread allocated until it suspends, to the scope's name (a CoroutineName wins) and the thread's family.
 *    Nested resumes on one thread are charged once (the inner's bytes are taken off the outer).
 *  - by thread family: any thread that passes [noteThread9462] (PipelineHealthCollector.labelInc, called from nearly every
 *    worker) is charged what it allocated since it last passed, to its thread-name family.
 * Measurement only; nothing here decides or throttles.
 */
object AllocOwner9462 {
    private val scopeBytes = ConcurrentHashMap<String, AtomicLong>()
    private val scopeResumes = ConcurrentHashMap<String, AtomicLong>()
    private val threadBytes = ConcurrentHashMap<String, AtomicLong>()
    /** Per thread: [0] bytes already charged to scopes here, [1] last counter read by [noteThread9462], [2] its epoch. */
    private val local = object : ThreadLocal<LongArray>() { override fun initialValue() = longArrayOf(0L, 0L, -1L) }

    /** Pure: "DefaultDispatcher-worker-12" -> "DefaultDispatcher-worker-#"; an OkHttp thread keeps only its host. */
    internal fun family9462(threadName: String): String {
        val n = if (threadName.startsWith("OkHttp http")) threadName.substringBefore("/...").substringBefore("/..").take(48) else threadName
        val sb = StringBuilder(n.length)
        var inDigits = false
        for (ch in n) { if (ch.isDigit()) { if (!inDigits) sb.append('#'); inDigits = true } else { sb.append(ch); inDigits = false } }
        return sb.toString().take(48)
    }

    /** V5.0.9765 — a thread's family is worked out when its name changes, not on every counted label: that text was the meter's own cost. */
    private class Named9765 { var name: String? = null; var family = "" }
    private val named9765 = object : ThreadLocal<Named9765>() { override fun initialValue() = Named9765() }
    internal fun familyNow9765(): String {
        val n = named9765.get()!!; val now = Thread.currentThread().name
        if (n.name != now) { n.family = family9462(now); n.name = now }
        return n.family
    }

    class Owner9462(val name: String) : ThreadContextElement<Long>, AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Owner9462>

        override fun updateThreadContext(context: CoroutineContext): Long {
            val epoch = AllocMeter9261.epoch9366()
            if (epoch < 0L) return -1L
            val l = local.get()!!
            // state: this thread's counter now, less what was already charged here, tagged with the epoch's low bits
            return ((epoch and 0x3ffL) shl 52) or ((AllocMeter9261.threadBytes9261() - l[0]) and 0xfffffffffffffL)
        }

        override fun restoreThreadContext(context: CoroutineContext, oldState: Long) {
            if (oldState < 0L) return
            val epoch = AllocMeter9261.epoch9366()
            if (epoch < 0L || (epoch and 0x3ffL) != (oldState ushr 52)) return
            val l = local.get()!!
            val start = oldState and 0xfffffffffffffL
            val own = ((AllocMeter9261.threadBytes9261() - l[0]) - start) and 0xffffffffL
            if (own <= 0L || own > MAX_SLICE_9462) return
            l[0] += own
            val key = (context[CoroutineName]?.name ?: name) + "@" + family9462(Thread.currentThread().name)
            if (scopeBytes.size < MAX_KEYS_9462 || scopeBytes.containsKey(key)) {
                scopeBytes.computeIfAbsent(key) { AtomicLong(0L) }.addAndGet(own)
                scopeResumes.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
            }
        }
    }

    /** A slice over this is a counter wrap or an epoch seam, not one resume's bytes. */
    internal const val MAX_SLICE_9462 = 3_500_000_000L
    private const val MAX_KEYS_9462 = 400

    init { com.lifecyclebot.util.SharedClock9730.laneChange9765 = Runnable { noteThread9462() } }   // V5.0.9765 — a borrowed thread's bytes stay with the lane that used them

    /** The owner element for a scope built in [where] (a class name). */
    fun of(where: String): CoroutineContext = Owner9462(where)

    /** Any thread passing here is charged what it allocated since it last passed, to its thread family (counters on only). */
    fun noteThread9462() {
        val epoch = AllocMeter9261.epoch9366()
        if (epoch < 0L) return
        val l = local.get()!!
        val now = AllocMeter9261.threadBytes9261()
        if (l[2] == epoch) {
            val d = AllocMeter9261.wrapDelta9366(l[1], now)
            if (d in 1L..MAX_SLICE_9462) {
                val fam = familyNow9765()
                if (threadBytes.size < MAX_KEYS_9462 || threadBytes.containsKey(fam)) threadBytes.computeIfAbsent(fam) { AtomicLong(0L) }.addAndGet(d)
            }
        }
        l[1] = now; l[2] = epoch
    }

    internal fun chargeForTest9462(key: String, bytes: Long) { scopeBytes.computeIfAbsent(key) { AtomicLong(0L) }.addAndGet(bytes); scopeResumes.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet() }
    internal fun resetForTest9462() { scopeBytes.clear(); scopeResumes.clear(); threadBytes.clear() }

    fun line9462(): String {
        fun mb(v: Long) = v / 1_048_576
        val scopes = scopeBytes.entries.sortedByDescending { it.value.get() }.take(40).joinToString(" ") { (k, v) ->
            "$k{${mb(v.get())}MB n${scopeResumes[k]?.get() ?: 0L}}" }.ifBlank { "-" }
        val threads = threadBytes.entries.sortedByDescending { it.value.get() }.take(30).joinToString(" ") { (k, v) -> "$k=${mb(v.get())}MB" }.ifBlank { "-" }
        return "allocOwner9462[scopes{$scopes} threads{$threads} scopeTotal=${mb(scopeBytes.values.sumOf { it.get() })}MB " +
            "threadTotal=${mb(threadBytes.values.sumOf { it.get() })}MB rule=in the allocation meter's windows: bytes by the coroutine scope " +
            "(and thread family) each resume ran in, and by thread family for every thread that passes the label counter; the two " +
            "ledgers overlap (a coroutine's bytes are in both); compare each with the meter's global figure]"
    }
}
