package com.lifecyclebot.engine.market

import com.lifecyclebot.engine.DecisionSnapshot9302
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

    /** A print as a caller states it (tests and the pure [calculate]); the store itself keeps no row objects. */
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

    // V5.0.9822 §ONE_PRIMITIVE_STORE_READ_IN_RUST (R275, changed: no packing) — a coin's prints are time-ordered primitive
    // rows (event ms, SOL, wallet id, flags) plus the two string references the store already holds (the wallet, and the
    // signature of a walletless signed row for its later repair). No Print object is made per swap, no copy is taken per read,
    // and the read (live view and research evidence in one pass) runs in native/aate_core flow.rs over these very arrays.
    // Row flags: 1 buy, 2 first-seen buyer, 4 signed swap, 8 source time known, 16 live identity. Wallet ids: 0 = "" (no
    // decoded wallet), a negative id = a blank but non-empty wallet (its own key, never an identified buyer), positive = a wallet.
    private const val F_BUY = 1
    private const val F_FIRST = 2
    private const val F_SIGNED = 4
    private const val F_TIMED = 8
    private const val F_LIVE = 16
    private const val CAP = MAX_PRINTS_PER_MINT + 1   // one over: an insert lands before the oldest is trimmed, as it always did

    private class MintWindow {
        var available = LongArray(16)
        var at = LongArray(16); var sol = DoubleArray(16); var wid = IntArray(16); var flags = ByteArray(16)
        var wallet = arrayOfNulls<String>(16); var missingSig = arrayOfNulls<String>(16)
        var size = 0
        val walletIds = HashMap<String, Int>()
        var nextId = 1; var nextBlankId = -1
        val seenBuyerAtMs = LinkedHashMap<String, Long>()
        val signatures = LinkedHashMap<SigKey9653, Long>()
        var oldestBuyerMs = Long.MAX_VALUE
        var latestMutationReceipt9056 = 0L
        @Volatile var revision9302 = 0L

        fun lastAt(): Long? = if (size == 0) null else at[size - 1]

        fun idOf(w: String): Int {
            if (w.isEmpty()) return 0
            walletIds[w]?.let { return it }
            if (walletIds.size >= 4 * CAP) pruneIds()
            val id = if (w.isBlank()) nextBlankId-- else nextId++
            walletIds[w] = id
            return id
        }

        /** Keeps the ids rows still hold; a wallet seen again later takes a new id, never one a row still carries. */
        private fun pruneIds() {
            val held = HashSet<String>(size * 2)
            for (i in 0 until size) wallet[i]?.let { held.add(it) }
            walletIds.keys.retainAll(held)
        }

        private fun fit(n: Int) {
            if (at.size >= n) return
            val c = minOf(CAP, maxOf(n, at.size * 2))
            available = available.copyOf(c)
            at = at.copyOf(c); sol = sol.copyOf(c); wid = wid.copyOf(c); flags = flags.copyOf(c)
            wallet = wallet.copyOf(c); missingSig = missingSig.copyOf(c)
        }

        /** After every equal or earlier row: the same place the ordered insert always gave it. */
        fun insert(a: Long, w: String, s: Double, f: Int, miss: String?, received: Long) {
            fit(size + 1)
            var idx = size
            if (size > 0 && at[size - 1] > a) { idx = 0; while (idx < size && at[idx] <= a) idx++ }
            val move = size - idx
            if (move > 0) {
                System.arraycopy(available, idx, available, idx + 1, move)
                System.arraycopy(at, idx, at, idx + 1, move); System.arraycopy(sol, idx, sol, idx + 1, move)
                System.arraycopy(wid, idx, wid, idx + 1, move); System.arraycopy(flags, idx, flags, idx + 1, move)
                System.arraycopy(wallet, idx, wallet, idx + 1, move); System.arraycopy(missingSig, idx, missingSig, idx + 1, move)
            }
            available[idx] = received
            at[idx] = a; sol[idx] = s; wid[idx] = idOf(w); flags[idx] = f.toByte(); wallet[idx] = w; missingSig[idx] = miss
            size++
        }

        fun dropFirst(k: Int) {
            if (k <= 0) return
            val rest = size - k
            System.arraycopy(available, k, available, 0, rest)
            System.arraycopy(at, k, at, 0, rest); System.arraycopy(sol, k, sol, 0, rest)
            System.arraycopy(wid, k, wid, 0, rest); System.arraycopy(flags, k, flags, 0, rest)
            System.arraycopy(wallet, k, wallet, 0, rest); System.arraycopy(missingSig, k, missingSig, 0, rest)
            java.util.Arrays.fill(wallet, rest, size, null); java.util.Arrays.fill(missingSig, rest, size, null)
            size = rest
        }

        /** Clears the first-seen flag on every buy row of wallet id [id]. */
        fun clearFirst(id: Int) {
            for (i in 0 until size) if (wid[i] == id && (flags[i].toInt() and F_BUY) != 0)
                flags[i] = (flags[i].toInt() and F_FIRST.inv()).toByte()
        }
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
    private val nativeAbsent9822 = AtomicLong(0L)

    /** The next capture distinguishes an absent trade feed from an undecoded buyer address. */
    fun statusLine8790(): String = "buyerFlow8790[accepted=${accepted8790.get()} walletlessSigned=${signedWalletless8790.get()} " +
        "walletRecovered=${walletRepaired8790.get()} missedAdded9896=${missedAdded9896.get()} duplicates=${duplicate8790.get()} stale=${stale8790.get()} " +
        "unsignedWalletless=${unsignedWalletless8790.get()} freshReads=${freshReads8790.get()} " +
        "emptyReads=${emptyReads8790.get()} earlyCap9058=${earlyCap9058.get()} earlyRetiredExpired9602=${earlyRetired9602.get()} trackedMints=${prints.size} " +
        "nativeAbsent9822=${nativeAbsent9822.get()} exactRead9302{${reads9302.stats()}}]"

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
            val last = synchronized(q) { q.lastAt() ?: 0L }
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
                if (wallet.isNotBlank()) repair9822(q, wallet, signature, buy, nowMs, sourceTimeKnown9058, liveIdentity, availableAtMs9058)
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
                if (previousFirst != null) q.walletIds[wallet]?.let { q.clearFirst(it) }
            }
            while (q.seenBuyerAtMs.size > MAX_KNOWN_WALLETS) q.seenBuyerAtMs.remove(q.seenBuyerAtMs.keys.first())
            val f = (if (buy) F_BUY else 0) or (if (firstSeen) F_FIRST else 0) or (if (signature.isNotBlank()) F_SIGNED else 0) or
                (if (sourceTimeKnown9058) F_TIMED else 0) or (if (liveIdentity) F_LIVE else 0)
            q.latestMutationReceipt9056 = maxOf(q.latestMutationReceipt9056, availableAtMs9058)
            accepted8790.incrementAndGet()
            if (wallet.isBlank()) signedWalletless8790.incrementAndGet()
            q.insert(nowMs, wallet, sol, f, if (wallet.isBlank()) signature else null, availableAtMs9058)
            var drop = 0
            while (drop < q.size && (q.size - drop > MAX_PRINTS_PER_MINT || receivedAtMs - q.at[drop] > WINDOW_MS)) drop++
            q.dropFirst(drop)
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
                    val ts = synchronized(w) { w.lastAt() ?: 0L }
                    if (ts < oldest) { oldest = ts; victimKey = key }
                }
                if (victimKey == null) break
                prints.remove(victimKey)
                toEvict--
            }
        }
    }

    /**
     * V5.0.9896 (R950) — a signed, chain-timed trade the tape heard first without a token amount (or before an early cap or
     * an eviction kept it out of this book) arrives again with its wallet: it is added here once, as before 5.0.9877. Only a
     * duplicate with a chain time inside the window qualifies, so a re-delivered old swap is never dated now; the signature
     * check in [note] still counts it once and never adds SOL twice. Returns true when it was added.
     */
    internal fun noteMissedSigned9896(mint: String, wallet: String, signature: String, sol: Double, buy: Boolean,
                                      event: Long, received: Long, available: Long, live: Boolean): Boolean {
        if (mint.isBlank() || signature.isBlank() || wallet.isBlank() || !sol.isFinite() || sol <= 0.0 ||
            event <= 0L || received - event !in 0L..WINDOW_MS || available < received) return false
        val q = prints[mint]
        if (q != null && synchronized(q) { q.signatures.containsKey(SigKey9653(signature, buy)) }) return false
        note(mint, wallet, sol, buy, event, signature, received, available, sourceTimeKnown9058 = true, liveIdentity = live)
        missedAdded9896.incrementAndGet()
        return true
    }
    private val missedAdded9896 = AtomicLong(0L)

    // Only enrich an existing row. A trade missing from the book goes through [noteMissedSigned9896].
    internal fun identifySignedBuyer(mint: String, wallet: String, signature: String, buy: Boolean,
                                     event: Long, received: Long, available: Long, live: Boolean): Boolean {
        if (signature.isBlank() || wallet.isBlank() || available < received ||
            event <= 0L || received - event !in 0L..WINDOW_MS) return false
        val q = prints[mint] ?: return false
        return synchronized(q) {
            if (!q.signatures.containsKey(SigKey9653(signature, buy))) return@synchronized false
            duplicate8790.incrementAndGet()
            repair9822(q, wallet, signature, buy, event, true, live, available)
        }
    }

    /** A richer duplicate of a walletless signed row gives the ORIGINAL row its wallet: never another trade or more SOL. */
    private fun repair9822(q: MintWindow, wallet: String, signature: String, buy: Boolean, nowMs: Long, timed: Boolean,
                           live: Boolean, available: Long): Boolean {
        var older = -1
        for (i in 0 until q.size) {
            if (q.missingSig[i] == signature && ((q.flags[i].toInt() and F_BUY) != 0) == buy && (q.wallet[i]?.isBlank() != false)) { older = i; break }
        }
        if (older < 0) return false
        val olderAt = q.at[older]
        val priorFirst = q.seenBuyerAtMs[wallet]
        val firstSeen = buy && (priorFirst == null || olderAt < priorFirst)
        if (firstSeen) {
            q.seenBuyerAtMs[wallet] = olderAt
            if (olderAt < q.oldestBuyerMs) q.oldestBuyerMs = olderAt
            q.walletIds[wallet]?.let { q.clearFirst(it) }
        }
        val of = q.flags[older].toInt()
        val keepLive = (of and F_LIVE) != 0 && live && timed && olderAt == nowMs
        q.flags[older] = ((of and (F_FIRST or F_LIVE).inv()) or (if (firstSeen) F_FIRST else 0) or (if (keepLive) F_LIVE else 0)).toByte()
        q.available[older] = maxOf(q.available[older], available)
        q.wallet[older] = wallet; q.wid[older] = q.idOf(wallet); q.missingSig[older] = null
        q.latestMutationReceipt9056 = maxOf(q.latestMutationReceipt9056, available)
        q.revision9302 = revisionSequence9302.incrementAndGet()
        walletRepaired8790.incrementAndGet()
        return keepLive && buy && (of and F_TIMED) != 0 && available - olderAt in 0L..5_000L
    }

    /** Cheap evidence priority check; observed trades, not a buy signal or approval.
     * No allocating a full flow View on each discovery skip. The existing read
     * and every safety/entry gate still apply.
     */
    internal fun freshEvidence9049(mint: String, nowMs: Long): Boolean {
        val q = prints[mint] ?: return false
        return synchronized(q) {
            val latest = q.lastAt() ?: return@synchronized false
            if (q.size < 3 || nowMs - latest !in 0L..FRESH_MS) return@synchronized false
            var n = 0
            for (i in 0 until q.size) if (nowMs - q.at[i] in 0L..WINDOW_MS) n++
            n >= 3
        }
    }

    // The signed swap is already available before the launch wake, even if
    // the watch tape and launch record have not been populated yet.
    internal fun witnessedSol9499(mint: String, nowMs: Long): Double {
        val q = prints[mint] ?: return 0.0
        return synchronized(q) {
            if (q.latestMutationReceipt9056 !in 1L..nowMs) return@synchronized 0.0
            var total = 0.0
            for (i in 0 until q.size) {
                val f = q.flags[i].toInt(); val s = q.sol[i]
                if ((f and F_SIGNED) != 0 && (f and F_TIMED) != 0 && nowMs - q.at[i] in 0L..WINDOW_MS && s.isFinite() && s > 0.0) total += s
            }
            if (total.isFinite()) total else 0.0
        }
    }

    // At the live execution door only. Keep volume-only and historical observations
    // available to their existing readers. Wallet count is a lower bound, capped at three.
    internal fun launchBreadth(mint: String, at: Long): Int? = breadth9879(mint, at, false)

    // A receipt that raced the decision cannot certify a buyer or erase three
    // already proven wallets. Keep the conservative whole-window diagnostic.
    internal fun signedBreadth9879(mint: String, at: Long, after: Long = Long.MIN_VALUE): Int? =
        breadth9879(mint, at, true, after)

    internal fun followThroughAfter(mint: String, after: Long, at: Long): Boolean =
        after > 0L && at > after && breadth9879(mint, at, true, after) == 3

    private fun breadth9879(mint: String, at: Long, asOf: Boolean, after: Long = Long.MIN_VALUE): Int? {
        val q = prints[mint] ?: return null
        return synchronized(q) {
            if (!asOf && q.latestMutationReceipt9056 !in 1L..at) return@synchronized null
            var first: String? = null
            var second: String? = null
            var count = 0
            var earliest = Long.MAX_VALUE
            var latest = 0L
            for (i in 0 until q.size) {
                val f = q.flags[i].toInt(); val atMs = q.at[i]; val s = q.sol[i]
                if (asOf && q.available[i] !in 1L..at) continue
                val age = at - atMs
                if ((f and F_BUY) == 0 || (f and F_LIVE) == 0 || (f and F_SIGNED) == 0 || (f and F_TIMED) == 0 ||
                    age !in 0L..WINDOW_MS || !s.isFinite() || s <= 0.0) continue
                val wallet = (q.wallet[i] ?: "").trim()
                if (wallet.length !in 32..44 || wallet.any { it !in "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz" }) continue
                earliest = minOf(earliest, atMs)
                latest = maxOf(latest, atMs)
                if (count < 3 && wallet != first && wallet != second) {
                    if (count == 0) first = wallet else if (count == 1) second = wallet
                    count++
                }
                // A single creation burst does not prove follow-through.
                if (count == 3 && latest > after && at - latest <= FRESH_MS && latest - earliest >= 1_000L)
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
        // The read is pure over the coin's rows and this exact clock. Reuse only that result;
        // all other setup/risk/provider reads stay live in LanePlaybook.
        val view = reads9302.read(mint, nowMs, { revision9302(mint) }) {
            val q = prints[mint]
            Read9302(if (q == null) null else synchronized(q) { readOf9822(q, nowMs, timed = false)?.let { viewOf9822(it, q.at) } })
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
        val (view, frozen) = synchronized(q) {
            if (q.latestMutationReceipt9056 !in 1L..nowMs) {
                emptyReads8790.incrementAndGet(); return null
            }
            // Untimed provider trades are not event-time evidence. They stay in the live view, are counted separately here,
            // and never make unique or new buyers.
            val o = readOf9822(q, nowMs, timed = true) ?: run { emptyReads8790.incrementAndGet(); return null }
            val e = 13
            val newest = if (o[e + 7] >= 0.0) q.at[o[e + 7].toInt()] else 0L
            val evidence = if (o[e] == 0.0) null else BuyerFlowEvidence9056.Snapshot(nowMs, newest, q.latestMutationReceipt9056,
                o[e].toInt(), o[e + 1].toInt(), o[e + 2].toInt(), o[e + 3].toInt(), o[e + 4].toInt(), o[e + 5].toInt(),
                nowMs - q.at[o[e + 6].toInt()], o[e + 8].toInt(), o[e + 9], o[e + 10], o[e + 11]).takeIf { it.validFor(nowMs, newest) }
                ?.copy(undated60 = o[e + 12].toInt(), undatedBuy60 = o[e + 13].toInt(), publicationClock9058 = true)
            viewOf9822(o, q.at) to evidence
        }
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
            val newest = synchronized(q) { q.lastAt() } ?: return@mapNotNull null
            if (nowMs - newest in 0L..FRESH_MS) mint to newest else null
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /**
     * V5.0.9930 (R936) — the coin's own buying by wallet over its last [windowMs]: each wallet's net SOL (buys less sells),
     * the creator's buys left out and its sells kept. [bought] is the net of the wallets that bought more than they sold,
     * [top] the largest one wallet's net, [wallets] how many such wallets. One wallet in ten buys is one wallet.
     */
    data class Spread9930(val bought: Double, val sold: Double, val top: Double, val wallets: Int, val atMs: Long)

    /** Pure, over time-ordered rows (the store's own arrays or a test's). */
    internal fun spreadOf9930(at: LongArray, sol: DoubleArray, flags: ByteArray, wallet: Array<String?>, n: Int,
                              nowMs: Long, windowMs: Long, creator: String?): Spread9930? {
        val net = HashMap<String, Double>(); var creatorSold = 0.0; var newest = 0L
        for (i in 0 until n) {
            val t = at[i]
            if (t > nowMs || nowMs - t > windowMs) continue
            val w = (wallet[i] ?: "").trim()
            val s = sol[i]
            if (w.isEmpty() || !s.isFinite() || s <= 0.0) continue
            val buy = (flags[i].toInt() and F_BUY) != 0
            if (t > newest) newest = t
            if (creator != null && w == creator) { if (!buy) creatorSold += s; continue }
            net[w] = (net[w] ?: 0.0) + if (buy) s else -s
        }
        if (newest == 0L) return null
        var bought = 0.0; var sold = creatorSold; var top = 0.0; var wallets = 0
        for (v in net.values) {
            if (v > 0.0) { bought += v; wallets++; if (v > top) top = v } else sold -= v
        }
        return Spread9930(bought, sold, top, wallets, newest)
    }

    fun spread9930(mint: String, nowMs: Long, windowMs: Long, creator: String?): Spread9930? {
        val q = prints[mint] ?: return null
        return synchronized(q) { spreadOf9930(q.at, q.sol, q.flags, q.wallet, q.size, nowMs, windowMs, creator) }
    }

    // ── V5.0.9822 — the read itself, in native/aate_core flow.rs (flowRead, ABI 9822) over the store's own arrays. ──
    private class Work9822 {
        var table = IntArray(64); var scratch = DoubleArray(96); val out = DoubleArray(27)
        fun fit(n: Int) {
            val t = 2 * (Integer.highestOneBit(maxOf(2 * n, 16)) shl 1)
            if (table.size < t) table = IntArray(t)
            if (scratch.size < 3 * n + 3) scratch = DoubleArray(3 * n + 3)
        }
    }
    private val work9822 = ThreadLocal.withInitial { Work9822() }

    /** The native read over [n] rows: the out row (view, then evidence), or null when the coin has no fresh view. */
    private fun readRows9822(at: LongArray, sol: DoubleArray, wid: IntArray, flags: ByteArray, n: Int, nowMs: Long,
                             minAge: Long, timed: Boolean): DoubleArray? {
        if (!com.lifecyclebot.engine.truth.NativeCore9765.loaded()) { nativeAbsent9822.incrementAndGet(); return null }
        val w = work9822.get(); w.fit(n)
        val code = try {
            com.lifecyclebot.engine.truth.NativeCore9765.flowRead(at, sol, wid, flags, n, nowMs, minAge, if (timed) 1 else 0,
                w.table, w.scratch, w.out)
        } catch (_: Throwable) { -9 }
        if (code < 0) nativeAbsent9822.incrementAndGet()
        return if (code == 1) w.out else null
    }

    private fun readOf9822(q: MintWindow, nowMs: Long, timed: Boolean): DoubleArray? =
        readRows9822(q.at, q.sol, q.wid, q.flags, q.size, nowMs, if (timed) 0L else -MAX_FUTURE_SKEW_MS_9650, timed)

    /** The view from the native answer [o]; its newest event is the time of the row [o] names in [at]. */
    private fun viewOf9822(o: DoubleArray, at: LongArray) = View(atMs = at[o[0].toInt()], distinctBuyers60s = o[1].toInt(), newBuyers15s = o[2].toInt(),
        buyersPerMin = o[3], buySharePct = o[4], netSol60s = o[5], buyTx15s = o[6].toInt(), buyTxPrev15s = o[7].toInt(),
        repeatBuyers60s = o[8].toInt(), txPerMin = o[9], volumeAccelScore = o[10], sustainedDemand = o[11] != 0.0)

    /** Pure window arithmetic over caller-stated [rows] (time-ordered), by the same native read the store uses. */
    internal fun calculate(rows: List<Print>, nowMs: Long, allowFutureSkew: Boolean = false): View? {
        val n = rows.size
        val at = LongArray(n); val sol = DoubleArray(n); val wid = IntArray(n); val flags = ByteArray(n)
        val ids = HashMap<String, Int>(); var next = 1; var blank = -1
        for ((i, r) in rows.withIndex()) {
            at[i] = r.atMs; sol[i] = r.sol
            wid[i] = if (r.wallet.isEmpty()) 0 else ids.getOrPut(r.wallet) { if (r.wallet.isBlank()) blank-- else next++ }
            flags[i] = ((if (r.buy) F_BUY else 0) or (if (r.firstSeenBuyer) F_FIRST else 0)).toByte()
        }
        return readRows9822(at, sol, wid, flags, n, nowMs, if (allowFutureSkew) -MAX_FUTURE_SKEW_MS_9650 else 0L, false)?.let { viewOf9822(it, at) }
    }

    internal fun clearForTest() {
        prints.clear()
        listOf(accepted8790, signedWalletless8790, walletRepaired8790, duplicate8790, stale8790,
            unsignedWalletless8790, freshReads8790, emptyReads8790, earlyCap9058, earlyRetired9602, nativeAbsent9822).forEach { it.set(0L) }
    }
}
