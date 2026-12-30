package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.BundleDetector
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8840 §WHO_IS_BEHIND_THE_LAUNCH — owner: "add the data the bot isn't collecting. you can't guess here it has to be
 * exact". 5.0.8837 report, learner column coverage over 14,262 decisions: devTokens 0 %, devRugRate 0 %, insider 0 %, the
 * launch-tape wallet columns 14-22 %. Offline on 3,180 launches, a model of price, flow and buy/sell counts lifted the
 * +50 %-before--30 % rate from 19 % to ~30 % on launches it had not seen — short of the 41.6 % the round trip needs — so the
 * runners are not told apart by what the bot reads now. The chain says more, and every pump.fun print the bot decodes
 * already carries it: the creator (pump.fun's CreateEvent `user`), the trader of each swap (TradeEvent `user`), the
 * signature, the chain second, the SOL and token amounts.
 *
 * [Fold8840] folds one launch's prints, in chain order, into facts defined on chain data alone:
 *  - the creator's own buys and sells: initial buy (bought in the creation second), held now, share sold, sold in the
 *    first 10 minutes;
 *  - bundle: non-creator wallets whose first buy is in the creation second, and their tokens; snipers: first buy within
 *    two seconds of creation;
 *  - concentration: the largest one and five net holdings among the traders; distinct buyers.
 * Token amounts are % of pump.fun's fixed 1e9 supply. The creation second is the chain time of the create transaction's
 * own print (the creator's buy in that signature) when seen, else the launch's first print.
 *
 * [DevHistory8840] keeps, per creator, the launches this phone saw retire (an hour after birth): how many, how many reached
 * a $30k cap inside their hour, how many the creator sold >= 90 % of inside ten minutes. A launch reads its creator's
 * history as of its birth.
 *
 * The same Fold runs live (every witnessed print, TradeTape8100.launchEvidence8750) and in the launch-hour export (the
 * stored prints, LaunchHour8628), so the offline study and the live columns are one definition. Nothing here buys.
 */
object LaunchFacts8840 {
    const val SUPPLY_TOKENS = 1.0e9
    private const val HOUR = 3_600_000L
    // V5.0.8853 — a launch is live for its first hour and ~600 are born an hour on pump.fun: 1,500 holds them with room
    private const val MAX_LIVE = 1_500
    private const val MAX_WALLETS = 600
    internal const val WALLET_SLOTS_8853 = 1_024
    private const val RUNNER_CAP_USD = 30_000.0
    private const val DUMP_SOLD_FRAC = 0.90

    /** One launch's facts at the moment of the snapshot (NaN = not observable yet). */
    data class Facts(
        val creatorKnown: Boolean, val devInitPct: Double, val devHeldPct: Double, val devSoldFrac: Double, val devSold10mFrac: Double,
        val bundleBuyers: Int, val bundlePct: Double, val sniperBuyers: Int, val sniperPct: Double,
        val top1Pct: Double, val top5Pct: Double, val uniqueBuyers: Int, val prints: Int,
        /** V5.0.9020 — the largest holding among wallets NOT on the owner's named-trader list, and what named wallets hold inside the ten largest. */
        val top1UnnamedPct: Double = Double.NaN, val namedTop10Pct: Double = Double.NaN,
    )

    /** Pure (V5.0.8853): a wallet's 64-bit key (FNV-1a, OwnBars8816.hash8816); 0 is reserved for an empty slot. */
    internal fun walletKey8853(wallet: String): Long = com.lifecyclebot.engine.chart.OwnBars8816.hash8816(wallet).let { if (it == 0L) 1L else it }

    /**
     * Pure fold of one launch's prints (chain ms, in order). Not thread-safe: the caller synchronizes.
     *
     * V5.0.8853 §A_LAUNCH_IN_PRIMITIVES — 8840 kept each launch's traders in a HashMap of wallet strings to boxed records:
     * up to 3,000 live launches x 600 wallets, roughly 200 bytes a wallet (entry, record and the 44-character address).
     * The wallets are now 64-bit keys in an open-addressed table of primitive arrays that grows from 32 slots to at most
     * [WALLET_SLOTS_8853] (40 bytes a slot), the creator matched by the same key. Same definitions, same results.
     */
    class Fold8840(creator: String, createSig: String) {
        var creator: String = creator; private set
        var createSig: String = createSig; private set
        private var creatorKey = if (creator.isBlank()) 0L else walletKey8853(creator)
        // V5.0.9340 — the first prints' signatures (hashed) and times, so a create heard AFTER its own first print still anchors
        private val earlySig = LongArray(8); private val earlyMs = LongArray(8); private var earlyN = 0
        private var overflowFirstMs = Long.MAX_VALUE

        /**
         * V5.0.9340 §A_CREATE_HEARD_AFTER_ITS_FIRST_PRINT — the fold is opened by the first print; when the create frame arrived
         * after it (two streams, one transaction) the fold kept a blank creator and create signature for its whole hour, so its
         * 2 s sniper share was never read and the launch stayed UNSEEN at the launch-edge door. The late create attaches here.
         */
        fun attach9340(c: String, sig: String): Boolean {
            if (c.isBlank() || (creator.isNotBlank() && creator != c)) return false
            var changed = false
            if (creator.isBlank()) {
                creator = c; creatorKey = walletKey8853(c); changed = true
                val i = slot(creatorKey, insert = false)
                if (i >= 0) { devBought = bought[i]; devSold = sold[i]; devSold10m = sold[i] }
            }
            if (createSig.isBlank() && sig.isNotBlank()) { createSig = sig; changed = true }
            if (createMs == Long.MIN_VALUE && createSig.isNotBlank()) {
                val h = walletKey8853(createSig)
                for (k in 0 until earlyN) if (earlySig[k] == h) { createMs = earlyMs[k]; changed = true; break }
            }
            return changed
        }
        private var keys = LongArray(32); private var bought = DoubleArray(32); private var sold = DoubleArray(32)
        private var firstBuyMs = LongArray(32) { Long.MAX_VALUE }; private var firstTokens = DoubleArray(32)
        // V5.0.9826 — each wallet's first sale after the creation second (as known when it sold), and the first ten traders
        private var firstSellMs = LongArray(32) { Long.MAX_VALUE }
        private val first10 = LongArray(10); private var first10N = 0
        private var used = 0
        private var createMs = Long.MIN_VALUE
        private var firstMs = Long.MIN_VALUE
        var peakPrice = 0.0; private set
        private var devBought = 0.0; private var devSold = 0.0; private var devSold10m = 0.0
        private var overflow = 0
        var prints = 0; private set

        /** The slot of [key] (inserting it when there is room), or -1 when the table is full. */
        private fun slot(key: Long, insert: Boolean): Int {
            if (insert && (used + 1) * 10 > keys.size * 6 && keys.size < WALLET_SLOTS_8853) grow()
            val mask = keys.size - 1
            var i = ((key xor (key ushr 32)).toInt() and Int.MAX_VALUE) and mask
            while (true) {
                val k = keys[i]
                if (k == key) return i
                if (k == 0L) {
                    if (!insert || used >= MAX_WALLETS) return -1
                    keys[i] = key; used++; return i
                }
                i = (i + 1) and mask
            }
        }

        private fun grow() {
            val ok = keys; val ob = bought; val os = sold; val of = firstBuyMs; val ot = firstTokens; val ox = firstSellMs
            val n = ok.size * 2
            keys = LongArray(n); bought = DoubleArray(n); sold = DoubleArray(n); firstBuyMs = LongArray(n) { Long.MAX_VALUE }; firstTokens = DoubleArray(n)
            firstSellMs = LongArray(n) { Long.MAX_VALUE }
            used = 0
            for (j in ok.indices) if (ok[j] != 0L) {
                val i = slot(ok[j], insert = true)
                bought[i] = ob[j]; sold[i] = os[j]; firstBuyMs[i] = of[j]; firstTokens[i] = ot[j]; firstSellMs[i] = ox[j]
            }
        }

        /** One print: chain time [tMs], price (SOL / token), SOL size, side, trader [wallet] ("" unnamed), signature. */
        fun add(tMs: Long, priceSol: Double, sol: Double, buy: Boolean, wallet: String, sig: String) {
            if (!(priceSol > 0.0) || !priceSol.isFinite() || !(sol > 0.0) || !sol.isFinite()) return
            prints++
            if (firstMs == Long.MIN_VALUE) firstMs = tMs
            if (earlyN < earlySig.size && sig.isNotBlank()) { earlySig[earlyN] = walletKey8853(sig); earlyMs[earlyN] = tMs; earlyN++ }
            if (createMs == Long.MIN_VALUE && createSig.isNotBlank() && sig == createSig) createMs = tMs
            if (priceSol > peakPrice) peakPrice = priceSol
            val tokens = sol / priceSol
            if (wallet.isBlank()) return
            val key = walletKey8853(wallet)
            if (first10N < first10.size) first10[first10N++] = key
            val created = if (createMs != Long.MIN_VALUE) createMs else firstMs
            if (creatorKey != 0L && key == creatorKey) {
                if (buy) devBought += tokens else { devSold += tokens; if (tMs - created <= 600_000L) devSold10m += tokens }
            }
            val i = slot(key, insert = true)
            if (i < 0) { overflow++; if (overflowFirstMs == Long.MAX_VALUE) overflowFirstMs = tMs; return }
            if (buy) {
                bought[i] += tokens
                if (firstBuyMs[i] == Long.MAX_VALUE) { firstBuyMs[i] = tMs; firstTokens[i] = tokens }
                else if (tMs / 1000L == firstBuyMs[i] / 1000L) firstTokens[i] += tokens   // the same chain second
            } else {
                sold[i] += tokens
                if (firstSellMs[i] == Long.MAX_VALUE && (createMs == Long.MIN_VALUE || tMs / 1000L > createMs / 1000L)) firstSellMs[i] = tMs
            }
        }

        /**
         * V5.0.9826 — the launch's first block (its creation second) for BundleDetector.classify9826: what each wallet acquired in
         * that second, whether it sold later, its minutes to that first sale, and the distinct wallets of the first ten trades.
         * Null unless the fold holds the create transaction's own print and nothing in that second overflowed the wallet table,
         * and until [settleMs] has passed since creation (the second's last prints still in flight).
         */
        fun firstBlock9826(nowMs: Long, settleMs: Long): BundleDetector.FirstBlock9826? {
            if (createMs == Long.MIN_VALUE || createMs <= 0L || nowMs - createMs < settleMs) return null
            val createdSec = createMs / 1000L
            if (overflow > 0 && overflowFirstMs / 1000L <= createdSec) return null
            var n = 0
            for (i in keys.indices) if (keys[i] != 0L && firstBuyMs[i] != Long.MAX_VALUE && firstBuyMs[i] / 1000L == createdSec) n++
            if (n == 0) return null
            val tok = DoubleArray(n); val sold9826 = BooleanArray(n); val hold = DoubleArray(n)
            var k = 0
            for (i in keys.indices) {
                if (keys[i] == 0L || firstBuyMs[i] == Long.MAX_VALUE || firstBuyMs[i] / 1000L != createdSec) continue
                tok[k] = maxOf(0.0, firstTokens[i])
                val out = firstSellMs[i] != Long.MAX_VALUE && firstSellMs[i] / 1000L > createdSec
                sold9826[k] = out
                hold[k] = if (out) maxOf(0.0, (firstSellMs[i] - firstBuyMs[i]) / 60_000.0) else Double.NaN
                k++
            }
            var distinct = 0
            for (a in 0 until first10N) { var seen = false; for (b in 0 until a) if (first10[b] == first10[a]) { seen = true; break }; if (!seen) distinct++ }
            return BundleDetector.FirstBlock9826(tok, sold9826, hold, distinct)
        }

        /**
         * V5.0.9340 — [anchorMs]: the create's own chain time, given only for a create this phone heard live at birth; it anchors
         * the window when no print rode the create transaction (the creator did not buy in it). A wallet table that filled AFTER
         * the 2 s window still holds every sniper, so only an overflow inside the window leaves the share unknown.
         */
        fun sniperShare9278(creatorWallet: String, anchorMs: Long = Long.MIN_VALUE): Double {
            if (creatorWallet.isBlank() || used == 0) return Double.NaN
            val creatorId = walletKey8853(creatorWallet)
            val created = if (createMs != Long.MIN_VALUE) createMs else anchorMs // a print in the create transaction, else a live-heard create
            if (created == Long.MIN_VALUE || created <= 0L) return Double.NaN
            if (overflow > 0 && overflowFirstMs / 1000L - created / 1000L <= 2L) return Double.NaN
            var tokens = 0.0
            for (i in keys.indices) {
                if (keys[i] == 0L || keys[i] == creatorId || firstBuyMs[i] == Long.MAX_VALUE) continue
                if (firstBuyMs[i] / 1000L - created / 1000L in 0L..2L) tokens += firstTokens[i]
            }
            return 100.0 * tokens / SUPPLY_TOKENS
        }

        /** V5.0.9445 — keys and holdings (tokens) of the wallets now holding at least [minTokens]. */
        fun holders9445(minTokens: Double): List<Pair<Long, Double>> {
            val out = ArrayList<Pair<Long, Double>>()
            for (i in keys.indices) { if (keys[i] == 0L) continue; val h = bought[i] - sold[i]; if (h >= minTokens) out.add(keys[i] to h) }
            return out
        }

        /** V5.0.9445 — what wallet [key] holds now (tokens); NaN when the fold never saw it. */
        fun held9445(key: Long): Double { val i = slot(key, insert = false); return if (i < 0) Double.NaN else maxOf(0.0, bought[i] - sold[i]) }

        fun snapshot(): Facts {
            val created = if (createMs != Long.MIN_VALUE) createMs else firstMs
            val createdSec = if (created == Long.MIN_VALUE) Long.MIN_VALUE else created / 1000L
            var bundleN = 0; var bundleTok = 0.0; var sniperN = 0; var sniperTok = 0.0; var buyers = 0
            val held = DoubleArray(used); var h = 0
            var maxUnnamed9020 = 0.0; var named9020: DoubleArray? = null; var namedN9020 = 0
            for (i in keys.indices) {
                if (keys[i] == 0L) continue
                if (bought[i] > 0.0) buyers++
                val holding9020 = maxOf(0.0, bought[i] - sold[i])
                held[h++] = holding9020
                if (!NamedTraders9020.isNamedKey9020(keys[i])) { if (holding9020 > maxUnnamed9020) maxUnnamed9020 = holding9020 }
                else if (holding9020 > 0.0) {
                    val a = named9020 ?: DoubleArray(NamedTraders9020.WALLETS_9020.size).also { named9020 = it }
                    if (namedN9020 < a.size) a[namedN9020++] = holding9020
                }
                if (keys[i] == creatorKey || firstBuyMs[i] == Long.MAX_VALUE || createdSec == Long.MIN_VALUE) continue
                val sec = firstBuyMs[i] / 1000L
                if (sec == createdSec) { bundleN++; bundleTok += firstTokens[i] }
                if (sec - createdSec in 0L..2L) { sniperN++; sniperTok += firstTokens[i] }
            }
            held.sortDescending()
            fun pct(tok: Double) = 100.0 * tok / SUPPLY_TOKENS
            val dev = if (creatorKey != 0L) slot(creatorKey, insert = false) else -1
            val devInit = when {
                creatorKey == 0L -> Double.NaN
                dev < 0 || firstBuyMs[dev] == Long.MAX_VALUE -> 0.0
                createdSec != Long.MIN_VALUE && firstBuyMs[dev] / 1000L == createdSec -> pct(firstTokens[dev])
                else -> 0.0
            }
            var top5 = 0.0; for (k in 0 until minOf(5, held.size)) top5 += held[k]
            // V5.0.9020 — named holdings that sit among the ten largest (held is sorted: the tenth largest is the bar)
            var namedTop10 = 0.0
            named9020?.let { a -> val bar = if (held.size > 10) held[9] else 0.0; for (k in 0 until namedN9020) if (a[k] >= bar) namedTop10 += a[k] }
            return Facts(
                creatorKnown = creatorKey != 0L,
                devInitPct = devInit,
                devHeldPct = if (creatorKey == 0L) Double.NaN else pct(maxOf(0.0, devBought - devSold)),
                devSoldFrac = if (devBought > 0.0) (devSold / devBought).coerceAtMost(1.0) else Double.NaN,
                devSold10mFrac = if (devBought > 0.0) (devSold10m / devBought).coerceAtMost(1.0) else Double.NaN,
                bundleBuyers = bundleN, bundlePct = pct(bundleTok), sniperBuyers = sniperN, sniperPct = pct(sniperTok),
                top1Pct = if (held.isEmpty()) Double.NaN else pct(held[0]),
                top5Pct = if (held.isEmpty()) Double.NaN else pct(top5),
                uniqueBuyers = buyers, prints = prints,
                top1UnnamedPct = if (held.isEmpty()) Double.NaN else pct(maxUnnamed9020),
                namedTop10Pct = if (held.isEmpty()) Double.NaN else pct(namedTop10),
            )
        }
    }

    /** Pure: the facts as JSON fields (the export's and the dataset's names). */
    fun toJson8840(f: Facts): org.json.JSONObject = org.json.JSONObject().apply {
        fun put2(k: String, v: Double) { if (v.isFinite()) put(k, Math.round(v * 1000.0) / 1000.0) }
        put("creatorKnown", if (f.creatorKnown) 1 else 0)
        put2("devInitPct", f.devInitPct); put2("devHeldPct", f.devHeldPct); put2("devSoldFrac", f.devSoldFrac); put2("devSold10mFrac", f.devSold10mFrac)
        put("bundleBuyers", f.bundleBuyers); put2("bundlePct", f.bundlePct); put("sniperBuyers", f.sniperBuyers); put2("sniperPct", f.sniperPct)
        put2("top1Pct", f.top1Pct); put2("top5Pct", f.top5Pct); put("uniqueBuyers", f.uniqueBuyers); put("prints", f.prints)
        put2("top1UnnamedPct", f.top1UnnamedPct); put2("namedTop10Pct", f.namedTop10Pct)   // V5.0.9020
    }

    // ── the creator's history ──

    /** Per creator: launches seen to retire, those that reached [RUNNER_CAP_USD], those dumped by the creator in 10 min. */
    object DevHistory8840 {
        private const val MAX = 50_000
        private const val SLACK_9729 = 5_000
        // V5.0.9729 — creator -> its three counts (21 bits each), and creator -> when it was last read or written, both outside the
        // heap. The least recently used creators over [MAX] go together once [SLACK_9729] have gathered.
        private var counts9729 = AddressMap9729()
        private var used9729 = AddressMap9729()
        private var tick9729 = 0L
        private val map = Any()
        init { NativeMemory9729.holder("creatorHistory") { synchronized(map) { counts9729.bytes() + used9729.bytes() } } }
        private const val PART_9729 = 0x1fffffL
        internal fun pack9729(launches: Int, runners: Int, dumps: Int): Long {
            fun part(v: Int) = v.toLong().coerceIn(0L, PART_9729)
            return (part(launches) shl 42) or (part(runners) shl 21) or part(dumps)
        }
        internal fun unpack9729(v: Long): Triple<Int, Int, Int> =
            Triple(((v ushr 42) and PART_9729).toInt(), ((v ushr 21) and PART_9729).toInt(), (v and PART_9729).toInt())
        private fun store9729(creator: String, v: Long) {
            counts9729.put(creator, v); used9729.put(creator, ++tick9729)
            if (counts9729.size() > MAX + SLACK_9729) {
                val from = used9729.values().also { it.sort() }.let { it[it.size - MAX] }
                val keptCounts = AddressMap9729(); val keptUse = AddressMap9729()
                used9729.forEach { c, at -> if (at >= from) { keptCounts.put(c, counts9729.get(c)); keptUse.put(c, at) } }
                counts9729 = keptCounts; used9729 = keptUse
            }
        }
        @Volatile private var loaded = false
        @Volatile private var dirty = false
        private var lastSaveMs = 0L

        /** The creator's record (launches, runners, dumps) as of now; zeros for an unseen creator. */
        fun of(creator: String): Triple<Int, Int, Int> {
            if (creator.isBlank()) return Triple(0, 0, 0)
            ensureLoaded()
            return synchronized(map) {
                val v = counts9729.get(creator)
                if (v == AddressMap9729.ABSENT) Triple(0, 0, 0) else { used9729.put(creator, ++tick9729); unpack9729(v) }
            }
        }

        fun note(creator: String, runner: Boolean, dump: Boolean) {
            if (creator.isBlank()) return
            ensureLoaded()
            synchronized(map) {
                val had = counts9729.get(creator).let { if (it == AddressMap9729.ABSENT) Triple(0, 0, 0) else unpack9729(it) }
                store9729(creator, pack9729(had.first + 1, had.second + (if (runner) 1 else 0), had.third + (if (dump) 1 else 0)))
            }
            dirty = true
            maybeSave(System.currentTimeMillis())
        }

        private fun file(): File? = com.lifecyclebot.AATEApp.appContextOrNull()?.let { File(it.filesDir, "dev_history_8840.tsv") }

        private fun ensureLoaded() {
            if (loaded) return
            synchronized(this) {
                if (loaded) return
                loaded = true
                val f = file() ?: return
                if (!f.exists()) return
                try {
                    f.forEachLine { l ->
                        val p = l.split('\t')
                        if (p.size == 4) synchronized(map) { store9729(p[0], pack9729(p[1].toIntOrNull() ?: 0, p[2].toIntOrNull() ?: 0, p[3].toIntOrNull() ?: 0)) }
                    }
                } catch (_: Throwable) {}
            }
        }

        private fun maybeSave(nowMs: Long) {
            if (!dirty || nowMs - lastSaveMs < 10 * 60_000L) return
            lastSaveMs = nowMs; dirty = false
            val f = file() ?: return
            try {
                // least recently used first, as before: the file is read back in that order
                val rows = ArrayList<Triple<Long, String, Long>>()
                synchronized(map) { used9729.forEach { c, at -> rows.add(Triple(at, c, counts9729.get(c))) } }
                rows.sortBy { it.first }
                val tmp = File(f.path + ".tmp")
                tmp.bufferedWriter().use { w ->
                    rows.forEachIndexed { i, (_, c, v) ->
                        val (launches, runners, dumps) = unpack9729(v)
                        if (i > 0) w.write("\n")
                        w.write(c); w.write("\t$launches\t$runners\t$dumps")
                    }
                }
                tmp.renameTo(f)
            } catch (_: Throwable) {}
        }

        fun size(): Int = synchronized(map) { counts9729.size() }
        internal fun resetForTest8840() { synchronized(map) { counts9729.clear(); used9729.clear() }; loaded = true; dirty = false }
    }

    // ── live ──

    private class Live(val bornMs: Long, val fold: Fold8840, @Volatile var prior: Triple<Int, Int, Int>)
    private val live = ConcurrentHashMap<String, Live>()
    private data class Create(val creator: String, val signature: String, val prior: Triple<Int, Int, Int>,
                              val chainMs: Long, val recovered: Boolean, val liveAtBirth9340: Boolean = false, val heardMs: Long = 0L)
    private val creators = ConcurrentHashMap<String, Create>()
    private val creates = AtomicLong(); private val printsSeen = AtomicLong(); private val retired = AtomicLong(); private val full = AtomicLong()

    /** A decoded create (pump.fun CreateEvent `user`, or PumpPortal's create frame): who created [mint], in which transaction. */
    fun onCreate8840(mint: String, creator: String, createSig: String, nowMs: Long = System.currentTimeMillis(),
                     chainSecond: Long = 0L, recovered: Boolean = false) {
        if (mint.isBlank() || creator.isBlank()) return
        ensureCreatesLoaded9436()
        val chainMs = if (chainSecond > 0 && chainSecond in (nowMs - HOUR) / 1000L..nowMs / 1000L)
            chainSecond * 1000L else 0L
        var first = false
        val receipt = creators.compute(mint) { _, old ->
            when {
                old == null -> {
                    first = true
                    Create(creator, createSig, DevHistory8840.of(creator), chainMs, recovered, liveAtBirth9340(chainMs, recovered, nowMs), heardMs = nowMs)
                }
                old.creator == creator && createSig.isNotBlank() && (old.signature.isBlank() || old.signature == createSig) &&
                    (old.signature.isBlank() || old.chainMs == 0L && chainMs > 0) ->
                    old.copy(signature = createSig, chainMs = chainMs, recovered = old.recovered || recovered,
                        liveAtBirth9340 = old.liveAtBirth9340 || liveAtBirth9340(chainMs, old.recovered || recovered, nowMs))
                else -> old
            }
        } ?: return
        createsDirty9436 = true; saveCreates9436(nowMs)   // V5.0.9436
        // V5.0.9340 — a fold a print opened before this create was heard learns its creator, create signature and creator record
        live[mint]?.let { l ->
            if (synchronized(l.fold) { l.fold.attach9340(receipt.creator, receipt.signature) }) { l.prior = receipt.prior; attached9340.incrementAndGet() }
        }
        if (!first) return
        creates.incrementAndGet()
        if (creators.size > MAX_LIVE * 2) creators.keys.take(creators.size - MAX_LIVE).forEach { creators.remove(it) }
        val prior = receipt.prior
        try { LaunchHour8628.creator8840(mint, creator, createSig, prior.first, prior.second, prior.third, nowMs) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.OperatorRegistry.set(mint, creator) } catch (_: Throwable) {}
    }

    /** Every witnessed pump.fun print (TradeTape8100.launchEvidence8750). */
    fun onPrint8840(mint: String, eventMs: Long, priceSol: Double, sol: Double, isBuy: Boolean, wallet: String, sig: String,
                    nowMs: Long = System.currentTimeMillis()) {
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) || eventMs <= 0L) return
        ensureCreatesLoaded9436()
        if (printsSeen.incrementAndGet() % 2_000L == 0L) sweep8840(nowMs)   // launches past their hour retire into their creator's history
        var l = live[mint]
        if (l == null) {
            if (live.size >= MAX_LIVE) sweep8840(nowMs)
            if (live.size >= MAX_LIVE) evictDead9340(nowMs)
            if (live.size >= MAX_LIVE) { full.incrementAndGet(); return }
            val create = creators[mint]
            val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, nowMs) } catch (_: Throwable) { null } ?: eventMs
            if (nowMs - born > HOUR) return
            l = live.computeIfAbsent(mint) { Live(born, Fold8840(create?.creator.orEmpty(), create?.signature.orEmpty()), create?.prior ?: Triple(0, 0, 0)) }
            if (create == null) preAsk9436(mint)   // V5.0.9436 — first heard from a trade: its creator is asked for now
        }
        synchronized(l.fold) { l.fold.add(eventMs, priceSol, sol, isBuy, wallet.trim(), sig.trim()) }
    }

    internal fun recoveredCreate9289(mint: String, creator: String, signature: String, atMs: Long) {
        val now = System.currentTimeMillis()
        if (signature.isBlank() || atMs <= 0 || now - atMs !in 0L..HOUR) return
        onCreate8840(mint, creator, signature, atMs, chainSecond = atMs / 1000L, recovered = true)
    }

    /**
     * Birth hydration owes only a missing creator/create anchor. Once that anchor is known,
     * entryFacts hands the remaining sniper proof to the existing bounded LaunchWindow reader;
     * its pending/failed answer remains NaN and does not restart the mint's birth walk.
     */
    internal fun needsCreateRecovery9310(mint: String): Boolean {
        val facts = entryFacts9278(mint)
        if (facts != null && (facts.first > 0 || facts.second.isFinite())) return false
        val create = creators[mint] ?: return true
        return create.creator.isBlank() || create.signature.isBlank() || create.chainMs <= 0L
    }

    // ── V5.0.9436 §A_LAUNCH_HEARD_FROM_A_TRADE_HAS_A_CREATOR_TOO — owner, 11 Dec: "we have to get it buying them".
    //    11 Dec 04:08 (5.0.9402, LIVE, 33 min): the one rule with a measured edge (first-time creator, snipers under 10 %:
    //    +12.75 % on 3,786 launches) was asked about ~2,270 admitted launch decisions; ~1,940 ended UNSEEN
    //    (sniperUnread9340 NO_CREATE_HEARD_9348=2177, CREATE_RECOVERED=457) against 82 PASS. The phone heard 308 creates
    //    beside 23,016 prints, the create map lived in memory only (every install or restart forgot the launch hour), and
    //    a coin's creator was asked for only after a lane had already admitted it.
    //    (a) the hour's creates (mint, creator, create signature, chain time) are kept across a restart; a restored create
    //        is a recovered one: its sniper window is read from the chain (LaunchWindow9292), never assumed;
    //    (b) a pump.fun coin first heard from a trade with no create asks the birth walk for its create at once, while
    //        that walk's queue is short (admitted coins' requests are never displaced).
    //    No rule, threshold or gate changes: a repeat creator and 10 %+ snipers still refuse; unread facts still wait.
    @Volatile private var createsLoaded9436 = false
    @Volatile private var createsDirty9436 = false
    @Volatile private var lastCreatesSaveMs9436 = 0L
    private val restored9436 = AtomicLong(); private val savedCreates9436 = AtomicLong()
    private val preAsked9436 = AtomicLong(); private val preAskBusy9436 = AtomicLong()
    internal const val PRE_ASK_MAX_QUEUE_9436 = 8
    private fun createsFile9436(): File? = com.lifecyclebot.AATEApp.appContextOrNull()?.let { File(it.filesDir, "launch_creates_9436.tsv") }
    /** Pure: one saved create. */
    internal fun createRow9436(mint: String, creator: String, sig: String, chainMs: Long, heardMs: Long): String = "$mint\t$creator\t$sig\t$chainMs\t$heardMs"
    /** Pure: a saved create still inside its launch hour at [nowMs] (mint, creator, signature, chainMs, heardMs), else null. */
    internal fun parseCreateRow9436(line: String, nowMs: Long): List<String>? {
        val p = line.split('\t')
        if (p.size != 5 || p[0].length !in 32..44 || p[1].isBlank() || p[2].isBlank()) return null
        val chain = p[3].toLongOrNull() ?: return null
        val heard = p[4].toLongOrNull() ?: return null
        return if (chain >= 0L && nowMs - heard in 0L..HOUR) p else null
    }
    private fun ensureCreatesLoaded9436() {
        if (createsLoaded9436) return
        synchronized(creators) { if (createsLoaded9436) return; createsLoaded9436 = true }
        try {
            val f = createsFile9436() ?: return
            if (!f.exists()) return
            val now = System.currentTimeMillis()
            f.forEachLine { l ->
                val r = parseCreateRow9436(l, now) ?: return@forEachLine
                if (creators.size < MAX_LIVE * 2 && creators.putIfAbsent(r[0],
                        Create(r[1], r[2], DevHistory8840.of(r[1]), r[3].toLong(), recovered = true, heardMs = r[4].toLong())) == null) restored9436.incrementAndGet()
            }
        } catch (_: Throwable) {}
    }
    private fun saveCreates9436(nowMs: Long) {
        if (!createsDirty9436 || nowMs - lastCreatesSaveMs9436 < 60_000L) return
        lastCreatesSaveMs9436 = nowMs; createsDirty9436 = false
        val f = createsFile9436() ?: return
        try {
            val tmp = File(f.path + ".tmp")
            tmp.bufferedWriter().use { w ->
                for ((m, c) in creators) {
                    val heard = if (c.heardMs > 0L) c.heardMs else c.chainMs
                    if (c.signature.isBlank() || nowMs - heard !in 0L..HOUR) continue
                    w.write(createRow9436(m, c.creator, c.signature, c.chainMs, heard)); w.write("\n")
                }
            }
            tmp.renameTo(f); savedCreates9436.incrementAndGet()
        } catch (_: Throwable) {}
    }
    private val reAsked9512 = AtomicLong()
    private val reAskCooled9512 = AtomicLong()
    private val lastReAsk9512 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal const val RE_ASK_GAP_MS_9512 = 5_000L
    /**
     * Pure: a re-ask is due when this mint was not re-asked within [RE_ASK_GAP_MS_9512]. 9512 smoke (13:06): asked on every
     * judgement, each one took the walk queue's lock (its size, then the offer) and the main thread's birth read waited on
     * that lock past 5 s (ANR). One ask per mint per gap reaches the same walk.
     */
    internal fun reAskDue9512(lastMs: Long?, nowMs: Long): Boolean = lastMs == null || nowMs - lastMs !in 0L until RE_ASK_GAP_MS_9512
    private fun reAsk9512(mint: String) {
        val now = System.currentTimeMillis()
        if (!reAskDue9512(lastReAsk9512[mint], now)) { reAskCooled9512.incrementAndGet(); return }
        if (lastReAsk9512.size > 4_000) lastReAsk9512.clear()
        lastReAsk9512[mint] = now
        reAsked9512.incrementAndGet(); preAsk9436(mint, judged = true)
    }

    /** V5.0.9728 — a coin a lane is judging now is never dropped for a busy queue: the newest ask is walked first and the oldest goes. */
    private fun preAsk9436(mint: String, judged: Boolean = false) {
        try {
            if (!judged && TokenBirthHydrator7441.queueDepth9436() >= PRE_ASK_MAX_QUEUE_9436) { preAskBusy9436.incrementAndGet(); return }
            preAsked9436.incrementAndGet()
            TokenBirthHydrator7441.requestLaunchFacts9310(mint)
        } catch (_: Throwable) {}
    }

    internal fun entryFacts9278(mint: String): Pair<Int, Double>? {
        ensureCreatesLoaded9436()
        val l = live[mint]
        val create = creators[mint]
        // V5.0.9512 — a pump coin whose create was never heard is asked for again each time it is judged (the first-print ask
        // is dropped when the walk queue is full: 14 Dec 20:49 walkBusy=138, NO_CREATE_HEARD_9348=1,425), so a launch waiting
        // on its facts gets them and is judged on them instead of waiting for good.
        val creator = create?.creator ?: l?.fold?.creator?.takeIf { it.isNotBlank() } ?: run { unseen9340("NO_CREATE_HEARD_9348"); reAsk9512(mint); return null }
        val prior = create?.prior?.first ?: l?.prior?.first ?: run { unseen9340("CREATOR_HISTORY_UNREAD_9348"); return null }
        // superseded by V5.0.9897 (R20): a repeat creator's snipers are read too, since its own record, not the repeat, decides.
        if (l != null && create?.recovered != true && l.fold.creator == creator) {
            val anchor = if (create != null && create.liveAtBirth9340) create.chainMs else Long.MIN_VALUE
            val pct = synchronized(l.fold) { l.fold.sniperShare9278(creator, anchor) }
            if (pct.isFinite()) return prior to pct
            unseen9340("WINDOW_UNANCHORED_OR_OVERFLOWED")
        } else unseen9340(if (l == null) "NO_FOLD" else if (create?.recovered == true) "CREATE_RECOVERED" else "FOLD_WITHOUT_CREATOR")
        // A late create or a create with no trade has no witnessed opening print. Its signed chain
        // time can still recover the entire window even if no live trade fold exists on this phone.
        val pct = if (create != null && create.chainMs > 0L)
            LaunchWindow9292.read(mint, creator, create.signature, create.chainMs) else Double.NaN
        return prior to pct
    }

    /** The live facts of [mint] with its creator's prior record (launches, runners, dumps), or null. */
    /** V5.0.9445 — the wallets of [mint]'s launch now holding [minPct] % of supply or more (keys, tokens); null with no fold. */
    fun bigHolders9445(mint: String, minPct: Double): List<Pair<Long, Double>>? {
        val l = live[mint] ?: return null
        return synchronized(l.fold) { l.fold.holders9445(minPct / 100.0 * SUPPLY_TOKENS) }
    }

    /** V5.0.9445 — what wallet [key] holds of [mint] now (tokens); null with no fold, NaN when the fold never saw the wallet. */
    fun heldTokens9445(mint: String, key: Long): Double? {
        val l = live[mint] ?: return null
        return synchronized(l.fold) { l.fold.held9445(key) }
    }

    /**
     * V5.0.9829 — [mint]'s creator record as of its birth: (launches, runners, dumps) this phone saw that creator retire before
     * this coin ([DevHistory8840]), or null while the coin's creator is unknown. A first-time creator reads (0, 0, 0).
     */
    fun creatorRecord9829(mint: String): Triple<Int, Int, Int>? {
        ensureCreatesLoaded9436()
        creators[mint]?.let { if (it.creator.isNotBlank()) return it.prior }
        live[mint]?.let { l -> if (l.fold.creator.isNotBlank()) return l.prior }
        return null
    }

    /** Pure (V5.0.9829): the creator facts the playbook reads, from a record as of birth: tokens created counting this one, the
     *  share of prior launches the creator dumped (NaN with none), and whether it dumped two or more. */
    internal fun creatorFacts9829(record: Triple<Int, Int, Int>): Triple<Double, Double, Boolean> =
        Triple((record.first + 1).toDouble(), if (record.first > 0) record.third.toDouble() / record.first else Double.NaN, record.third >= 2)

    /** V5.0.9826 — [mint]'s first block from its own decoded trades (Fold8840.firstBlock9826), or null when the tape did not see it whole. */
    internal const val FIRST_BLOCK_SETTLE_MS_9826 = 5_000L
    fun firstBlock9826(mint: String, nowMs: Long = System.currentTimeMillis()): BundleDetector.FirstBlock9826? {
        val l = live[mint] ?: return null
        return synchronized(l.fold) { l.fold.firstBlock9826(nowMs, FIRST_BLOCK_SETTLE_MS_9826) }
    }

    /**
     * V5.0.9946 §A_LAUNCH_STARTS_WHERE_ITS_FIRST_BLOCK_CLOSES (R940) — the curve price (SOL per token) at the close of [mint]'s
     * creation second, from its own decoded first block, or null when the tape did not see that second whole. Nobody outside the
     * create slot could buy below it, so a launch's move is measured from here, not from the create frame (which carries only
     * the creator's own buy). 5.0.9902 DRIPNODE (4sjyRZ..pump, +1660 %): three wallets bought 37.3 SOL in the create slot
     * (chain, slot 487651338), the curve closed that second at 5.3x the create frame's price, and every later read was "3x from
     * create", refused STRUCTURAL_RISK_8136 as a chase at 9 s old.
     */
    private fun firstBlockCloseSol9946(mint: String, nowMs: Long): Double? {
        val fb = firstBlock9826(mint, nowMs) ?: return null
        return firstBlockClose9946(fb.walletTokens.sum())
    }

    /**
     * V5.0.9946 (R940) — the one launch price every "multiple of the launch" reads (the launch chase test, the chase ticket
     * size, MOONSHOT's curve progress, the handoff's move since launch): the first block's close when the tape saw it whole,
     * never below the create frame's price; the frame alone otherwise. Null with neither.
     */
    fun launchBaseSol9946(mint: String, nowMs: Long = System.currentTimeMillis()): Double? {
        val frame = try { com.lifecyclebot.network.PumpCurveKeys7269.createPriceSol7280(mint) } catch (_: Throwable) { null }
        val close = try { firstBlockCloseSol9946(mint, nowMs) } catch (_: Throwable) { null }
        return launchBase9946(frame, close)
    }

    /** Pure (V5.0.9946): the price a launch's move is measured from: its first block's close when read, never below the create frame. */
    internal fun launchBase9946(frameSol: Double?, closeSol: Double?): Double? {
        val f = frameSol?.takeIf { it.isFinite() && it > 0.0 }
        val c = closeSol?.takeIf { it.isFinite() && it > 0.0 }
        return when { f == null -> c; c == null -> f; else -> maxOf(f, c) }
    }

    /** Pure (V5.0.9946): a pump.fun curve's price after [tokensBought] tokens left it from its initial virtual reserves, or null. */
    internal fun firstBlockClose9946(tokensBought: Double): Double? {
        if (!tokensBought.isFinite() || tokensBought <= 0.0 || tokensBought >= CURVE_VIRTUAL_TOKENS_9946) return null
        val left = CURVE_VIRTUAL_TOKENS_9946 - tokensBought
        return CURVE_VIRTUAL_SOL_9946 * CURVE_VIRTUAL_TOKENS_9946 / (left * left)
    }
    internal const val CURVE_VIRTUAL_SOL_9946 = 30.0
    internal const val CURVE_VIRTUAL_TOKENS_9946 = 1_073_000_000.0

    fun snapshot8840(mint: String): Pair<Facts, Triple<Int, Int, Int>>? {
        val l = live[mint] ?: return null
        return synchronized(l.fold) { l.fold.snapshot() } to l.prior
    }

    /** Retires launches past their hour into their creator's history. */
    /** Pure: this phone heard the create at birth (not recovered, a chain time, heard within 10 s of it). */
    internal fun liveAtBirth9340(chainMs: Long, recovered: Boolean, heardMs: Long): Boolean =
        !recovered && chainMs > 0L && heardMs - chainMs in -2_000L..10_000L

    private val attached9340 = AtomicLong(); private val evictedDead9340 = AtomicLong()
    private val unseenWhy9340 = ConcurrentHashMap<String, AtomicLong>()
    private fun unseen9340(why: String) { unseenWhy9340.computeIfAbsent(why) { AtomicLong() }.incrementAndGet() }
    @Volatile private var lastEvictMs9340 = 0L

    /**
     * V5.0.9340 §A_FULL_TABLE_DROPPED_EVERY_NEW_LAUNCH — 9 Dec report (129 min): live=1238/1500 full=33,164: once 1,500 launches
     * of the last hour were held, every print of a NEW launch was dropped until one aged out, so the newest launches (the ones
     * the launch-edge door is asked about) had no fold and read UNSEEN. When the table is full the dead ones leave early:
     * 10+ minutes old with 3 or fewer prints, retired into their creator's history exactly as at the hour. At most every 5 s.
     */
    private fun evictDead9340(nowMs: Long) {
        if (nowMs - lastEvictMs9340 < 5_000L) return
        lastEvictMs9340 = nowMs
        var n = 0
        for ((m, l) in live) {
            if (n >= 128) break
            if (nowMs - l.bornMs < 600_000L || l.fold.prints > 3) continue
            if (!live.remove(m, l)) continue
            retire9340(m, l, nowMs); evictedDead9340.incrementAndGet(); n++
        }
    }

    internal fun sweep8840(nowMs: Long) {
        for ((m, l) in live) {
            if (nowMs - l.bornMs < HOUR) continue
            if (!live.remove(m, l)) continue
            retire9340(m, l, nowMs)
        }
    }

    private fun retire9340(m: String, l: Live, nowMs: Long) {
        run {
            retired.incrementAndGet()
            creators.remove(m)
            val f = synchronized(l.fold) { l.fold.snapshot() }
            val solUsd = try { ShadowMark8360.solUsd8756(nowMs) } catch (_: Throwable) { Double.NaN }
            val peakCap = synchronized(l.fold) { l.fold.peakPrice } * SUPPLY_TOKENS * solUsd
            if (l.fold.creator.isNotBlank() && solUsd.isFinite() && solUsd > 0.0)
                DevHistory8840.note(l.fold.creator, peakCap >= RUNNER_CAP_USD, f.devSold10mFrac.isFinite() && f.devSold10mFrac >= DUMP_SOLD_FRAC)
        }
    }

    internal fun liveSize9340(): Int = live.size

    fun statusLine8840(): String {
        return "launchFacts8840[creates=${creates.get()} prints=${printsSeen.get()} live=${live.size}/$MAX_LIVE full=${full.get()} retired=${retired.get()} " +
            "creatorsKnown=${DevHistory8840.size()} lateCreateAttached9340=${attached9340.get()} evictedDead9340=${evictedDead9340.get()} " +
            "creates9436{restored=${restored9436.get()} saves=${savedCreates9436.get()} askedOnFirstPrint=${preAsked9436.get()} walkBusy=${preAskBusy9436.get()} reAskedWhenJudged9512=${reAsked9512.get()} reAskCooled9512=${reAskCooled9512.get()}} " +
            "sniperUnread9340{${unseenWhy9340.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifEmpty { "-" }}} rule=creator, dev buy/hold/sell, creation-second bundle, 2 s snipers, top holders, distinct buyers — " +
            "from the decoded pump.fun create and trade events; a creator's history as of the launch's birth]"
    }

    internal fun resetForTest8840() { createsLoaded9436 = true; live.clear(); creators.clear(); creates.set(0); printsSeen.set(0); retired.set(0); full.set(0); attached9340.set(0); evictedDead9340.set(0); unseenWhy9340.clear(); lastEvictMs9340 = 0L }

    /** V5.0.9515 — a heard or restored create of [mint]: (chain ms, create signature), or null without both. Read-only. */
    /** V5.0.9930 (R936): the wallet that created [mint], when its create was heard or recovered. */
    fun creatorOf9930(mint: String): String? {
        if (!createsLoaded9436 && com.lifecyclebot.AATEApp.appContextOrNull() == null) return null
        ensureCreatesLoaded9436()
        return creators[mint.trim()]?.creator?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun heardCreate9515(mint: String): Pair<Long, String>? {
        if (!createsLoaded9436 && com.lifecyclebot.AATEApp.appContextOrNull() == null) return null   // never load before the app exists
        ensureCreatesLoaded9436()
        val c = creators[mint.trim()] ?: return null
        return if (c.chainMs > 0L && c.signature.isNotBlank()) c.chainMs to c.signature else null
    }
}
