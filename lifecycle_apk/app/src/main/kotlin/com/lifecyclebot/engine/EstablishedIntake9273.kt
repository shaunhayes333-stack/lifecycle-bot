package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * V5.0.9273 §THE_SPECIALISTS_ARE_FED_THEIR_OWN_COINS — owner, 5 Dec 13:16: "they need to be fed the coins they were designed
 * to trade! thats the whole point of having 26 lanes traders and specialists".
 *
 * 5 Dec 10:20 research export, 82.9 h: BLUECHIP (built for $1M+ cap, $50k+ liquidity) was shown 4,809 coins, 205 inside its
 * own band, 5 passed; QUALITY ($75k-1M) 589 in band, 66 passed; TREASURY / CASHGEN ($1M+) mostly below the band. The median
 * coin BLUECHIP and QUALITY were shown was a $29k pump.fun coin. The sources that carry established coins share the meme
 * scanner's batch (8 s budget, 5 s per source, a permit gate) and missed it on 12:03's report (34 min): the blue-chip
 * watchlist timed out 31 of 73 runs (mean 3.9 s, max 8.0 s, 11 trips of 60 s), top-volume tokens 26 of 60, Gecko / CoinGecko
 * established rotate in once every fourth cycle. Established coins move over hours, not seconds: these sources now run on
 * their own clock, off the meme batch — each at most once at a time, [CUT_MS_9273] each, never holding a meme source's permit
 * or the batch's budget. What they find enters exactly as before (the same emitters, the same lanes and gates).
 */
object EstablishedIntake9273 {
    internal const val CUT_MS_9273 = 20_000L
    internal val SOURCES_9273: Set<String> = setOf(
        "scanSolanaBlueChipWatchlist", "scanTopVolumeTokens", "scanCoinGeckoEstablished", "scanGeckoTopPoolsByVolume",
        "scanVenuePages9768",   // V5.0.9768 — never on the launch batch's budget
    )
    private val ownerLock9320 = Any()
    private var ownerScope9320: CoroutineScope? = null
    private val inFlight = ConcurrentHashMap<String, Job>()
    private val ran = ConcurrentHashMap<String, AtomicLong>()
    private val done = ConcurrentHashMap<String, AtomicLong>()
    private val cut = ConcurrentHashMap<String, AtomicLong>()
    private val overlapped = ConcurrentHashMap<String, AtomicLong>()
    private val cancelled9320 = ConcurrentHashMap<String, AtomicLong>()

    private fun inc(m: ConcurrentHashMap<String, AtomicLong>, k: String) { m.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** Pure: is [name] an established-coin source that runs on its own clock? */
    internal fun isEstablished9273(name: String): Boolean = name in SOURCES_9273

    /** Independent source clocks still belong to the scanner lifecycle, never to GlobalScope. */
    internal fun start9320(scope: CoroutineScope) { synchronized(ownerLock9320) { ownerScope9320 = scope } }

    internal fun stop9320() {
        val jobs = synchronized(ownerLock9320) { ownerScope9320 = null; inFlight.values.toList() }
        jobs.forEach { it.cancel() }
        // Keep each claim until its actual job completes; a restart must not overlap a still-unwinding source.
    }

    /**
     * SolanaMarketScanner's batch: true when [name] is an established-coin source — it is started on its own clock (or is
     * still running from the last one) and the batch does not wait for it; false for every other source.
     */
    fun detached9273(name: String, block: suspend () -> Unit): Boolean {
        if (!isEstablished9273(name)) return false
        val job = synchronized(ownerLock9320) {
            val owner = ownerScope9320 ?: return true
            if (inFlight.containsKey(name)) { inc(overlapped, name); return true }
            val next = owner.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                val t0 = System.currentTimeMillis()
                try {
                    val ok = withTimeoutOrNull(CUT_MS_9273) { block(); true } == true
                    if (ok) { inc(done, name); try { ScannerSourceCircuitBreaker6363.noteDone8924(name, System.currentTimeMillis() - t0) } catch (_: Throwable) {} }
                    else inc(cut, name)
                } catch (cancelled: CancellationException) { inc(cancelled9320, name); throw cancelled }
                catch (_: Throwable) { inc(cut, name) }
            }
            inFlight[name] = next
            // A job cancelled before its body starts still releases its exact claim.
            next.invokeOnCompletion { synchronized(ownerLock9320) { inFlight.remove(name, next) } }
            inc(ran, name)
            next
        }
        job.start()
        return true
    }

    fun statusLine9273(): String = "establishedIntake9273[" + SOURCES_9273.sorted().joinToString(" ") { n ->
        "$n{ran=${ran[n]?.get() ?: 0} done=${done[n]?.get() ?: 0} cut=${cut[n]?.get() ?: 0} active=${if (inFlight.containsKey(n)) 1 else 0} overlapSkipped=${overlapped[n]?.get() ?: 0} cancelled=${cancelled9320[n]?.get() ?: 0}}"
    } + " rule=established-coin sources run on their own clock off the meme batch (${CUT_MS_9273 / 1000} s each, one at a time); " +
        "their coins enter through the same emitters and gates]"
}
