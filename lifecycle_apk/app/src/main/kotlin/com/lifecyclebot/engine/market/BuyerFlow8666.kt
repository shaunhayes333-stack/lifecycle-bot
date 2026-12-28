package com.lifecyclebot.engine.market

import com.lifecyclebot.engine.DecisionSnapshot9302
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * A short-lived view of actual swaps delivered to the unified trade path.
 *
 * LaunchTape7921 requires a witnessed pump.fun birth; 5-minute provider bars arrive too
 * late for first buyers, and a price-only curve update cannot identify a buyer at all.
 * This feed instead counts the wallets, sides and SOL sizes already present on the
 * live PumpPortal / Helius / validator trade callbacks, for any mint and any lane.
 * A SIGNED, executed swap without a decoded wallet still proves size, side and
 * volume, but never a unique or new buyer. Inferred curve marks are not swaps.
 *
 * This is observation only: it neither admits nor refuses an order, and never
 * changes quote, safety, wallet or exit authority.
 */
object BuyerFlow8666 {
    private const val WINDOW_MS = 60_000L
    internal const val FRESH_MS = 20_000L
    private const val MAX_FUTURE_SKEW_MS_9650 = 5_000L
    private const val MAX_MINTS = 512
    private const val MAX_PRINTS_PER_MINT = 256
    private const val MAX_KNOWN_WALLETS = 400
    private const val BUYER_MEMORY_MS = 5L * 60_000L

    internal data class Print(val atMs: Long, val wallet: String, val sol: Double, val buy: Boolean,
                              val firstSeenBuyer: Boolean = true,
                              /** Retained only on walletless prints so a richer duplicate can fill its identity. */
                              val missingWalletSignature: String = "", val signed9056: Boolean = false,
                              val sourceTimeKnown9058: Boolean = true, val liveIdentity: Boolean = false)
    private class SigKey9653(val sig: String, val buy: Boolean) {
        private val h: Int = sig.hashCode() * 31 + if (buy) 1231 else 1237
        override fun hashCode(): Int = h
        override fun equals(other: Any?): Boolean =
            other === this || (other is SigKey9653 && other.h == h && other.buy == buy && other.sig == sig)
    }

    private class MintWindow {
        val prints = ArrayDeque<Print>()
        val seenBuyerAtMs = LinkedHashMap<String, Long>()
        val signatures = LinkedHashMap<SigKey9653, Long>()
        var oldestBuyerMs = Long.MAX_VALUE
        var latestMutationReceipt9056 = 0L
        @Volatile var revision9302 = 0L
    }

    data class View(
        val atMs: Long,
        val distinctBuyers60s: Int,
        val newBuyers15s: Int,
        val buyersPerMin: Double,
        val buySharePct: Double,
        val netSol60s: Double,
        val buyTx15s: Int,
        val buyTxPrev15s: Int,
        val repeatBuyers60s: Int,
        val txPerMin: Double,
        /** Same 0..100 momentum score scale as MomentumPredictorAI, but actual adjacent 15s trade windows. */
        val volumeAccelScore: Double,
        val sustainedDemand: Boolean = false,
        val evidence9056: BuyerFlowEvidence9056.Snapshot? = null,
    )

    private val prints = ConcurrentHashMap<String, MintWindow>()
    private val revisionSequence9302 = AtomicLong()
    private data class Read9302(val view: View?)
    private val reads9302 = DecisionSnapshot9302<Read9302>(MAX_MINTS)
    private val accepted8790 = AtomicLong(0L)
    private val signedWalletless8790 = AtomicLong(0L)
    private val walletRepaired8790 = AtomicLong(0L)
    private val duplicate8790 = AtomicLong(0L)
    private val stale8790 = AtomicLong(0L)
    private val unsignedWalletless8790 = AtomicLong(0L)
    private val freshReads8790 = AtomicLong(0L)
    private val emptyReads8790 = AtomicLong(0L)
    private val earlyCap9058 = AtomicLong(0L)

    /** The next capture distinguishes an absent trade feed from an undecoded buyer address. */
    fun statusLine8790(): String = "buyerFlow8790[accepted=${accepted8790.get()} walletlessSigned=${signedWalletless8790.get()} " +
        "walletRecovered=${walletRepaired8790.get()} duplicates=${duplicate8790.get()} stale=${stale8790.get()} " +
        "unsignedWalletless=${unsignedWalletless8790.get()} freshReads=${freshReads8790.get()} " +
        "emptyReads=${emptyReads8790.get()} earlyCap9058=${earlyCap9058.get()} earlyRetiredExpired9602=${earlyRetired9602.get()} trackedMints=${prints.size} " +
        "exactRead9302{${reads9302.stats()}}]"

    /** Pre-care launch publication must not churn the entire buyer book on every new program mint.
     * The normal tape path still admits/replaces quiet mints under its existing bounded policy.
     */
    internal fun noteBeforeWake9058(mint:String,wallet:String,sol:Double,buy:Boolean,event:Long,sig:String,received:Long,available:Long,liveIdentity:Boolean = true) {
        if(!prints.containsKey(mint) && prints.size>=MAX_MINTS){
            // V5.0.9602 — earlyCap9058 was 583 in 620 s on 5.0.9601 with all 512 places held: each of those launches lost the prints it
            // was born with, so the first nudge read volume 0 and parked it (COLD_OR_SOURCE_BRAIN@HEARD_NUDGE_9079 386). A mint whose
            // newest print is older than the 60 s window holds no evidence any read can use, so ONE such mint is retired for the new one.
            // A mint with a print inside the window is never retired here: the pre-care publication still cannot churn the live book.
            if(!retireExpired9602(received)){earlyCap9058.incrementAndGet();return}
        }
        note(mint,wallet,sol,buy,event,sig,received,availableAtMs9058=available,liveIdentity=liveIdentity)
    }

    private val earlyRetired9602 = AtomicLong(0L)

    /** Pure on its inputs: the mint with the oldest newest-print that is older than the window, or null when every mint is live. */
    private fun expiredVictim9602(nowMs: Long): String? {
        var victim: String? = null
        var oldest = Long.MAX_VALUE
        for ((key, q) in prints) {
            val last = synchronized(q) { q.prints.peekLast()?.atMs ?: 0L }
            if (nowMs - last > WINDOW_MS && last < oldest) { oldest = last; victim = key }
        }
        return victim
    }

    private fun retireExpired9602(nowMs: Long): Boolean {
        val victim = expiredVictim9602(nowMs) ?: return false
        if (prints.remove(victim) == null) return false
        earlyRetired9602.incrementAndGet()
        return true
    }

    fun note(mint: String, wallet: String, sol: Double, buy: Boolean, nowMs: Long = System.currentTimeMillis(),
             signature: String = "", receivedAtMs: Long = nowMs,
             availableAtMs9058: Long = receivedAtMs, sourceTimeKnown9058: Boolean = true,
             liveIdentity: Boolean = true) {
        // A walletless signed swap is still measured trade volume; do not throw that
        // evidence away because the provider omitted the trader identity. Unsigned
        // AND walletless records are ambiguous and cannot prove an actual print.
        if (mint.isBlank() || !sol.isFinite() || sol <= 0.0 || nowMs <= 0L) return
        if (wallet.isBlank() && signature.isBlank()) { unsignedWalletless8790.incrementAndGet(); return }
        // V5.0.9650 — tolerate small forward clock skew between chain eventTime and device wall clock without altering nowMs.
        val ageMs9650 = receivedAtMs - nowMs
        if (ageMs9650 < -MAX_FUTURE_SKEW_MS_9650 || ageMs9650 > WINDOW_MS || availableAtMs9058 < receivedAtMs) {
            stale8790.incrementAndGet(); return
        }
        val q = prints.computeIfAbsent(mint) { MintWindow() }
        synchronized(q) {
            // The same signed swap may arrive from several providers. A later
            // provider may supply the wallet omitted by the first; count it once.
            // V5.0.9650 — insertion-ordered head eviction replaces O(N) full-map removeAll on every swap print.
            val sigIt = q.signatures.entries.iterator()
            while (sigIt.hasNext()) {
                val entry = sigIt.next()
                if (receivedAtMs - entry.value > WINDOW_MS) sigIt.remove() else break
            }
            if (signature.isNotBlank() && q.signatures.putIfAbsent(SigKey9653(signature, buy), receivedAtMs) != null) {
                duplicate8790.incrementAndGet()
                // The same signed swap may be decoded by a walletless backfill first,
                // then by a program stream with a buyer address. Repair identity on
                // the original row; do not double its volume or its transaction.
                if (wallet.isNotBlank()) {
                    val older = q.prints.firstOrNull { it.missingWalletSignature == signature && it.buy == buy && it.wallet.isBlank() }
                    if (older != null) {
                        val priorFirst = q.seenBuyerAtMs[wallet]
                        val firstSeen = buy && (priorFirst == null || older.atMs < priorFirst)
                        if (firstSeen) {
                            q.seenBuyerAtMs[wallet] = older.atMs
                            if (older.atMs < q.oldestBuyerMs) q.oldestBuyerMs = older.atMs
                        }
                        val amended = q.prints.map {
                            when {
                                it === older -> it.copy(wallet = wallet, firstSeenBuyer = firstSeen, missingWalletSignature = "",
                                    liveIdentity = older.liveIdentity && liveIdentity && sourceTimeKnown9058 && older.atMs == nowMs)
                                firstSeen && it.wallet == wallet && it.buy -> it.copy(firstSeenBuyer = false)
                                else -> it
                            }
                        }
                        q.prints.clear(); q.prints.addAll(amended)
                        q.latestMutationReceipt9056 = maxOf(q.latestMutationReceipt9056, availableAtMs9058)
                        q.revision9302 = revisionSequence9302.incrementAndGet()
                        walletRepaired8790.incrementAndGet()
                    }
                }
                return
            }
            while (q.signatures.size > MAX_PRINTS_PER_MINT * 2) q.signatures.remove(q.signatures.keys.first())
            if (q.oldestBuyerMs != Long.MAX_VALUE && receivedAtMs - q.oldestBuyerMs > BUYER_MEMORY_MS) {
                var newOldest = Long.MAX_VALUE
                val bit = q.seenBuyerAtMs.entries.iterator()
                while (bit.hasNext()) {
                    val v = bit.next().value
                    if (receivedAtMs - v > BUYER_MEMORY_MS) bit.remove()
                    else if (v < newOldest) newOldest = v
                }
                q.oldestBuyerMs = newOldest
            }
            val previousFirst = if (wallet.isNotBlank()) q.seenBuyerAtMs[wallet] else null
            val firstSeen = buy && wallet.isNotBlank() && (previousFirst == null || nowMs < previousFirst)
            if (firstSeen) {
                q.seenBuyerAtMs[wallet] = nowMs
                if (nowMs < q.oldestBuyerMs) q.oldestBuyerMs = nowMs
                // An older event can arrive after a newer buy from the same wallet.
                // Move the first-buy flag to its event time, never count both as new.
                if (previousFirst != null) {
                    val corrected = q.prints.map { if (it.wallet == wallet && it.buy) it.copy(firstSeenBuyer = false) else it }
                    q.prints.clear(); q.prints.addAll(corrected)
                }
            }
            while (q.seenBuyerAtMs.size > MAX_KNOWN_WALLETS) q.seenBuyerAtMs.remove(q.seenBuyerAtMs.keys.first())
            val row = Print(nowMs, wallet, sol, buy, firstSeen,
                missingWalletSignature = if (wallet.isBlank()) signature else "", signed9056 = signature.isNotBlank(),
                sourceTimeKnown9058 = sourceTimeKnown9058, liveIdentity = liveIdentity)
            q.latestMutationReceipt9056 = maxOf(q.latestMutationReceipt9056, availableAtMs9058)
            accepted8790.incrementAndGet()
            if (wallet.isBlank()) signedWalletless8790.incrementAndGet()
            if (q.prints.isEmpty() || q.prints.peekLast().atMs <= nowMs) q.prints.addLast(row)
            else {
                // Single-pass ordered insert without building two lists + TimSort.
                val ordered = ArrayList<Print>(q.prints.size + 1)
                var inserted = false
                for (p in q.prints) {
                    if (!inserted && row.atMs < p.atMs) {
                        ordered.add(row)
                        inserted = true
                    }
                    ordered.add(p)
                }
                if (!inserted) ordered.add(row)
                q.prints.clear(); q.prints.addAll(ordered)
            }
            while (q.prints.isNotEmpty() && (q.prints.size > MAX_PRINTS_PER_MINT ||
                        receivedAtMs - q.prints.peekFirst().atMs > WINDOW_MS)) q.prints.removeFirst()
            q.revision9302 = revisionSequence9302.incrementAndGet()
        }
        if (prints.size > MAX_MINTS) {
            // Single-pass oldest-victim eviction (avoids mapping/sorting all 512 mints).
            var toEvict = (prints.size - MAX_MINTS).coerceAtLeast(1)
            while (toEvict > 0) {
                var victimKey: String? = null
                var oldest = Long.MAX_VALUE
                for ((key, w) in prints) {
                    if (key == mint) continue
                    val ts = synchronized(w) { w.prints.peekLast()?.atMs ?: 0L }
                    if (ts < oldest) { oldest = ts; victimKey = key }
                }
                if (victimKey == null) break
                prints.remove(victimKey)
                toEvict--
            }
        }
    }

    /** Cheap evidence priority check; observed trades, not a buy signal or approval.
     * No allocating a full flow View on each discovery skip. The existing read
     * and every safety/entry gate still apply.
     */
    internal fun freshEvidence9049(mint: String, nowMs: Long): Boolean {
        val q = prints[mint] ?: return false
        return synchronized(q) {
            val latest = q.prints.peekLast()?.atMs ?: return@synchronized false
            q.prints.size >= 3 && nowMs - latest in 0L..FRESH_MS &&
                q.prints.count { nowMs - it.atMs in 0L..WINDOW_MS } >= 3
        }
    }

    // The signed swap is already available before the launch wake, even if
    // the watch tape and launch record have not been populated yet.
    internal fun witnessedSol9499(mint: String, nowMs: Long): Double {
        val q = prints[mint] ?: return 0.0
        return synchronized(q) {
            if (q.latestMutationReceipt9056 !in 1L..nowMs) return@synchronized 0.0
            var total = 0.0
            for (p in q.prints) if (p.signed9056 && p.sourceTimeKnown9058 &&
                nowMs - p.atMs in 0L..WINDOW_MS && p.sol.isFinite() && p.sol > 0.0) total += p.sol
            if (total.isFinite()) total else 0.0
        }
    }

    // At the live execution door only. Keep volume-only and historical observations
    // available to their existing readers. Wallet count is a lower bound, capped at three.
    internal fun launchBreadth(mint: String, at: Long): Int? {
        val q = prints[mint] ?: return null
        return synchronized(q) {
            if (q.latestMutationReceipt9056 !in 1L..at) return@synchronized null
            var first: String? = null
            var second: String? = null
            var count = 0
            var earliest = Long.MAX_VALUE
            var latest = 0L
            for (p in q.prints) {
                val age = at - p.atMs
                if (!p.buy || !p.liveIdentity || !p.signed9056 || !p.sourceTimeKnown9058 ||
                    age !in 0L..WINDOW_MS || !p.sol.isFinite() || p.sol <= 0.0) continue
                val wallet = p.wallet.trim()
                if (wallet.length !in 32..44 || wallet.any { it !in "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz" }) continue
                earliest = minOf(earliest, p.atMs)
                latest = maxOf(latest, p.atMs)
                if (count < 3 && wallet != first && wallet != second) {
                    if (count == 0) first = wallet else if (count == 1) second = wallet
                    count++
                }
                // A single creation burst does not prove follow-through.
                if (count == 3 && at - latest <= FRESH_MS && latest - earliest >= 1_000L)
                    return@synchronized 3
            }
            if (count in 1..2 && at - latest <= FRESH_MS) count else null
        }
    }

    /** Exact accepted-flow/identity mutation, independent of the shared two-second wake throttle. */
    internal fun revision9302(mint: String): Long = prints[mint]?.revision9302 ?: 0L

    /** Pure (V5.0.9727): a print that by itself gives a live read a view: executed, and no older than [FRESH_MS]. */
    internal fun freshPrint9727(p: Print, nowMs: Long): Boolean =
        nowMs - p.atMs in -MAX_FUTURE_SKEW_MS_9650..FRESH_MS && p.sol.isFinite() && p.sol > 0.0

    /** A non-fetching, freshness-stamped read; null is genuinely unobserved. */
    fun read(mint: String, nowMs: Long = System.currentTimeMillis()): View? {
        // calculate() is pure over immutable prints and this exact clock. Reuse only
        // that result; all other setup/risk/provider reads stay live in LanePlaybook.
        val view = reads9302.read(mint, nowMs, { revision9302(mint) }) {
            val q = prints[mint]
            // V5.0.9727 — a book without one fresh print has no view ([calculate] answers null): it is not copied to learn that
            val rows = if (q == null) null else synchronized(q) { if (q.prints.any { freshPrint9727(it, nowMs) }) q.prints.toList() else null }
            Read9302(if (rows == null) null else calculateNow9814(rows, nowMs))   // V5.0.9814 — in Rust once proven
        }.view
        if (view == null) emptyReads8790.incrementAndGet() else freshReads8790.incrementAndGet()
        return view
    }

    /** A frozen research view; late delivery or identity repair cannot leak into an older decision.
     * Live readers remain on the existing read() contract. No provider request or order authority.
     */
    internal fun readForLearning9056(mint: String, nowMs: Long): View? {
        val q = prints[mint]
        if (q == null) { emptyReads8790.incrementAndGet(); return null }
        val (observed, receipt) = synchronized(q) {
            if (q.latestMutationReceipt9056 !in 1L..nowMs) {
                emptyReads8790.incrementAndGet(); return null
            }
            q.prints.toList() to q.latestMutationReceipt9056
        }
        // Untimed provider trades are not event-time evidence. Preserve them in the legacy live view,
        // but expose their count separately and do not manufacture unique/new buyers from them.
        val undated = observed.filter { !it.sourceTimeKnown9058 && nowMs-it.atMs in 0L..WINDOW_MS }
        val timed = observed.filter { it.sourceTimeKnown9058 }
        val view = calculate(timed, nowMs)
        if (view == null) { emptyReads8790.incrementAndGet(); return null }
        val evidence = BuyerFlowEvidence9056.Builder(nowMs)
        for (row in timed) evidence.add(row.atMs, row.buy, row.wallet.isNotBlank(), row.signed9056, row.sol)
        val frozen = evidence.freeze(receipt)?.copy(undated60 = undated.size, undatedBuy60 = undated.count { it.buy },
            publicationClock9058 = true)
        if (frozen == null || !frozen.validFor(nowMs, view.atMs)) { emptyReads8790.incrementAndGet(); return null }
        freshReads8790.incrementAndGet()
        return view.copy(evidence9056 = frozen)
    }

    /**
     * V5.0.8845 — fresh signed-swap mints are eligible for the EARLY 60-second
     * discovery pass even when TradeTape8100 has not accumulated six comparable
     * 2/5-minute price-bearing prints. This is only a scanner priority list; it
     * does not promote a 60-second observation into a five-minute flow fact.
     * A timestamp from a stale provider is never eligible.
     */
    fun activeMints8845(nowMs: Long = System.currentTimeMillis(), limit: Int = 48): List<String> {
        if (limit <= 0) return emptyList()
        return prints.entries.mapNotNull { (mint, q) ->
            val newest = synchronized(q) { q.prints.peekLast()?.atMs } ?: return@mapNotNull null
            if (nowMs - newest in 0L..FRESH_MS) mint to newest else null
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    private class WalletTotals9508(val identified: Boolean) {
        var buys = 0
        var newBuyer15 = false
        var bought15 = 0.0
    }

    /** Pure window arithmetic, also used by executable regression tests. */
    internal fun calculate(rows: List<Print>, nowMs: Long, allowFutureSkew: Boolean = false): View? {
        val minAge = if (allowFutureSkew) -MAX_FUTURE_SKEW_MS_9650 else 0L
        var count = 0
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        // Establish freshness before allocating wallet state, including on an expired book.
        for (row in rows) {
            if (nowMs - row.atMs !in minAge..WINDOW_MS || !row.sol.isFinite() || row.sol <= 0.0) continue
            count++
            first = minOf(first, row.atMs)
            last = maxOf(last, row.atMs)
        }
        if (count == 0 || nowMs - last > FRESH_MS) return null

        val wallets = HashMap<String, WalletTotals9508>()
        var distinctBuyers = 0
        var repeatBuyers = 0
        var newBuyers = 0
        var priorCount = 0
        var buyTx15 = 0
        var buyTxPrev15 = 0
        var total = 0.0
        var bought = 0.0
        var recentVolume = 0.0
        var priorVolume = 0.0
        var recentNet = 0.0
        var priorNet = 0.0
        var recentBought = 0.0
        var largestRecentBuyer = 0.0
        // Each sum sees exactly the same rows in encounter order as its former filtered list.
        for (row in rows) {
            val rawAge = nowMs - row.atMs
            if (rawAge !in minAge..WINDOW_MS || !row.sol.isFinite() || row.sol <= 0.0) continue
            val age = rawAge.coerceAtLeast(0L)
            total += row.sol
            if (age < 15_000L) {
                recentVolume += row.sol
                recentNet += if (row.buy) row.sol else -row.sol
                if (row.buy) { buyTx15++; recentBought += row.sol }
            } else if (age <= 29_999L) {
                priorCount++
                priorVolume += row.sol
                priorNet += if (row.buy) row.sol else -row.sol
                if (row.buy) buyTxPrev15++
            }
            if (row.buy) {
                bought += row.sol
                val wallet = wallets.getOrPut(row.wallet) { WalletTotals9508(row.wallet.isNotBlank()) }
                wallet.buys++
                if (wallet.identified) {
                    if (wallet.buys == 1) distinctBuyers++
                    else if (wallet.buys == 2) repeatBuyers++
                    if (age < 15_000L && row.firstSeenBuyer && !wallet.newBuyer15) {
                        wallet.newBuyer15 = true
                        newBuyers++
                    }
                }
                if (age < 15_000L) {
                    // Walletless buys still participate in concentration, exactly as before.
                    wallet.bought15 += row.sol
                    largestRecentBuyer = maxOf(largestRecentBuyer, wallet.bought15)
                }
            }
        }
        val span = (nowMs - first).coerceAtLeast(15_000L).coerceAtMost(WINDOW_MS)
        val sold = total - bought
        // One prior dust trade cannot establish an acceleration baseline; NaN remains unknown.
        val accel = if (priorCount >= 2 && priorVolume > 0.0) {
            ((recentVolume / priorVolume - 1.0) * 200.0).coerceIn(0.0, 100.0)
        } else Double.NaN
        return View(
            atMs = last,
            distinctBuyers60s = distinctBuyers,
            newBuyers15s = newBuyers,
            buyersPerMin = distinctBuyers * 60_000.0 / span,
            buySharePct = if (count >= 3 && total > 0.0) bought / total * 100.0 else Double.NaN,
            netSol60s = bought - sold,
            buyTx15s = buyTx15,
            buyTxPrev15s = buyTxPrev15,
            repeatBuyers60s = repeatBuyers,
            txPerMin = count.toDouble(), // actual swaps in the trailing minute
            volumeAccelScore = accel,
            // Preserve both net-bought windows, two new identified buyers and the 50% concentration limit.
            sustainedDemand = newBuyers >= 2 && priorCount >= 2 && priorNet > 0.0 && recentNet > 0.0 &&
                largestRecentBuyer <= recentBought * 0.5,
        )
    }

    // ── V5.0.9814 — the data core's first piece in Rust (native/aate_core flow.rs). Owner, 28 Dec 2026: "rust work first then changes
    //    after"; "work thru the full list". The rows are packed into one reused set of arrays per thread, wallets made dense per call
    //    with an open-addressed table on the same arrays: no list copy and no per-wallet object. [calculate] stays the reference:
    //    every [CHECK_EVERY_9814]th answer is compared, and one difference puts the Kotlin back for good. ──
    private const val CHECK_EVERY_9814 = 16
    private val served9814 = AtomicLong(0L)
    @Volatile private var mismatch9814 = 0L

    private class Pack9814 {
        var at = LongArray(64); var sol = DoubleArray(64); var widx = IntArray(64); var flags = ByteArray(64)
        var ident = ByteArray(64); var scratch = DoubleArray(192); var table = IntArray(128); val out = DoubleArray(13)
        fun fit(n: Int) {
            if (at.size < n) { val c = Integer.highestOneBit(n) shl 1; at = LongArray(c); sol = DoubleArray(c); widx = IntArray(c); flags = ByteArray(c)
                ident = ByteArray(c); scratch = DoubleArray(3 * c) }
            val t = Integer.highestOneBit(maxOf(2 * n, 16)) shl 1
            if (table.size < t) table = IntArray(t)
        }
    }
    private val packs9814 = ThreadLocal.withInitial { Pack9814() }

    /** The view by Rust from [rows], or null when the library is absent or answered a code (the caller then reads Kotlin's). */
    internal fun calculateNative9814(rows: List<Print>, nowMs: Long, allowFutureSkew: Boolean = true): Result<View?>? {
        if (!com.lifecyclebot.engine.truth.NativeCore9765.loaded()) return null
        val n = rows.size
        val p = packs9814.get(); p.fit(n)
        val mask = p.table.size - 1
        java.util.Arrays.fill(p.table, 0, p.table.size, -1)
        var k = 0
        for ((i, r) in rows.withIndex()) {
            p.at[i] = r.atMs; p.sol[i] = r.sol
            p.flags[i] = ((if (r.buy) 1 else 0) or (if (r.firstSeenBuyer) 2 else 0)).toByte()
            var h = r.wallet.hashCode() and mask
            while (true) {
                val e = p.table[h]
                if (e < 0) { p.table[h] = i; p.widx[i] = k; p.ident[k] = if (r.wallet.isNotBlank()) 1 else 0; k++; break }
                if (rows[e].wallet == r.wallet) { p.widx[i] = p.widx[e]; break }
                h = (h + 1) and mask
            }
        }
        val code = try {
            com.lifecyclebot.engine.truth.NativeCore9765.buyerFlow(p.at, p.sol, p.widx, p.flags, n, p.ident, k, p.scratch, nowMs,
                if (allowFutureSkew) -MAX_FUTURE_SKEW_MS_9650 else 0L, p.out)
        } catch (_: Throwable) { -9 }
        if (code < 0) return null
        if (code == 0) return Result.success(null)
        val o = p.out
        return Result.success(View(atMs = o[0].toLong(), distinctBuyers60s = o[1].toInt(), newBuyers15s = o[2].toInt(), buyersPerMin = o[3],
            buySharePct = o[4], netSol60s = o[5], buyTx15s = o[6].toInt(), buyTxPrev15s = o[7].toInt(), repeatBuyers60s = o[8].toInt(),
            txPerMin = o[9], volumeAccelScore = o[10], sustainedDemand = o[11] != 0.0))
    }

    private fun calculateNow9814(rows: List<Print>, nowMs: Long): View? {
        if (mismatch9814 == 0L) calculateNative9814(rows, nowMs)?.let { r ->
            val n = r.getOrNull()
            if (served9814.incrementAndGet() % CHECK_EVERY_9814 != 0L) return n
            val k = calculate(rows, nowMs, allowFutureSkew = true)
            if (k != n) mismatch9814++
            return k
        }
        return calculate(rows, nowMs, allowFutureSkew = true)
    }

    internal fun clearForTest() {
        prints.clear()
        listOf(accepted8790, signedWalletless8790, walletRepaired8790, duplicate8790, stale8790,
            unsignedWalletless8790, freshReads8790, emptyReads8790, earlyCap9058, earlyRetired9602).forEach { it.set(0L) }
    }
}
