package com.lifecyclebot.engine.truth

/**
 * V5.0.9573 §WHO_BOUGHT_THE_RUNNERS_EARLY_AND_WHAT_ELSE_DID_THEY_BUY — owner, 14 Dec: "Start all four" (the early buyer
 * tracker: list the wallets that bought past runners early, flag a new coin when they buy it) and, on how it is built:
 * "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over".
 *
 * This is the wallet book of the runner miner (SmartMoneyDiscovery7277). It replaces that miner's `walletHits` map, which
 * held a wallet's runner mints and nothing else: no time, no source, no coin the wallet bought that did NOT run, so a
 * wallet that buys every launch looked exactly like a wallet that picks runners.
 *
 * One record per wallet that has at least one runner hit:
 *  - its hits: the runner, when the run was known (so a later coin only counts a hit that had already happened when the
 *    wallet bought it), and whether the bot itself observed the runner or the tape pass found it;
 *  - every coin it bought early AFTER a known hit, runner or not, each with the follower's peak and net: the wallet's own
 *    coin-by-coin record.
 * A coin is FLAGGED when a wallet with a known hit buys it early. Each flagged coin is one printed row with what a
 * follower of that buy then saw. Nothing here reaches a decision: it is a record and its rows.
 *
 * Pure: no Android, no clock, no file. EarlyBuyers9573 feeds and stores it.
 */
internal class EarlyBuyerBook9573(private val maxWallets: Int = MAX_WALLETS_9573) {
    /** One wallet's first early buy of a launch as a follower would have lived it. [crossMs] > 0: the follower's entry reached the runner bar then. */
    class Buy(val wallet: String, val sec: Int, val buyMs: Long, val sol: Double, val peakPct: Double, val netPct: Double, val crossMs: Long)
    class Hit(val mint: String, val knownMs: Long, val peakPct: Double, var observed: Boolean)
    class Outcome(val mint: String, val peakPct: Double, val netPct: Double, val ran: Boolean)
    class Rec(val wallet: String) {
        val hits = ArrayList<Hit>()
        val after = ArrayList<Outcome>()
        var afterN = 0; var afterRan = 0; var lastMs = 0L
        fun observedHits(): Int = hits.count { it.observed }
    }
    class Flag(val mint: String, val bornMs: Long, val sec: Int, val wallet: String, val priorHits: Int, val priorRan: Int, val priorN: Int,
               val wallets: Int, val peakPct: Double, val netPct: Double, val liveLagMs: Long)
    class Runner(val mint: String, val bornMs: Long, val peakPct: Double, val buyers: Int, val first: String)

    private val recs = HashMap<String, Rec>()
    private val flags = ArrayDeque<Flag>()
    private val runners = ArrayDeque<Runner>()
    var launches = 0L; private set
    var runnerCoins = 0L; private set
    var flaggedCoins = 0L; private set
    var flaggedRan = 0L; private set

    @Synchronized fun clear() { recs.clear(); flags.clear(); runners.clear(); launches = 0; runnerCoins = 0; flaggedCoins = 0; flaggedRan = 0 }
    @Synchronized fun wallets(): Int = recs.size
    @Synchronized fun repeatWallets(): Int = recs.values.count { it.hits.size >= 2 }
    /** The wallets whose next early buy is a flag: every wallet with at least one hit. */
    @Synchronized fun flagWallets(): Set<String> = HashSet(recs.keys)
    /** Wallets early on at least [minHits] runners the bot itself observed (the miner's existing promotion rule), most hits first. */
    @Synchronized fun observedRepeat(minHits: Int): List<Pair<String, Int>> =
        recs.values.map { it.wallet to it.observedHits() }.filter { it.second >= minHits }.sortedByDescending { it.second }

    /**
     * One completed launch, in birth order: [buys] are its early buyers in time order (one per wallet). Flags are decided
     * on what was known before each buy; only then are this launch's outcomes and hits written.
     */
    @Synchronized fun onLaunch(mint: String, bornMs: Long, buys: List<Buy>, liveLagMs: (String) -> Long = { -1L }) {
        launches++
        var first: Flag? = null
        var firstBuy: Buy? = null
        val flagged = ArrayList<Pair<Rec, Buy>>()
        for (b in buys) {
            val r = recs[b.wallet] ?: continue
            val prior = r.hits.count { it.mint != mint && it.knownMs < b.buyMs }
            if (prior < 1) continue
            flagged.add(r to b)
            if (first == null) { first = Flag(mint, bornMs, b.sec, b.wallet, prior, r.afterRan, r.afterN, 0, b.peakPct, b.netPct, liveLagMs(b.wallet)); firstBuy = b }
        }
        if (first != null && firstBuy != null) {
            val f = Flag(first.mint, first.bornMs, first.sec, first.wallet, first.priorHits, first.priorRan, first.priorN, flagged.size,
                first.peakPct, first.netPct, first.liveLagMs)
            flags.addLast(f); while (flags.size > KEEP_FLAGS_9573) flags.removeFirst()
            flaggedCoins++; if (firstBuy.crossMs > 0L) flaggedRan++
        }
        for ((r, b) in flagged) {
            r.afterN++; if (b.crossMs > 0L) r.afterRan++
            r.after.add(Outcome(mint, b.peakPct, b.netPct, b.crossMs > 0L)); while (r.after.size > KEEP_AFTER_9573) r.after.removeAt(0)
            r.lastMs = maxOf(r.lastMs, b.buyMs)
        }
        val hitBuys = buys.filter { it.crossMs > 0L }
        if (hitBuys.isNotEmpty()) {
            runnerCoins++
            val shown = buys.take(SHOW_BUYERS_9573).joinToString("; ") { b ->
                val r = recs[b.wallet]
                "${short(b.wallet)}@${b.sec}s ${"%.2f".format(b.sol)}sol ${pct(b.peakPct)}" + (if (r != null) " had${r.hits.count { it.knownMs < b.buyMs }}" else "")
            }
            runners.addLast(Runner(mint, bornMs, buys.maxOf { it.peakPct }, buys.size, shown)); while (runners.size > KEEP_RUNNERS_9573) runners.removeFirst()
            for (b in hitBuys) addHit(b.wallet, mint, b.crossMs, b.peakPct, observed = false, atMs = b.buyMs)
        }
        trim()
    }

    /** The miner's own runner (the bot observed it run): [wallets] are its early buyers, known as hits from [knownMs]. */
    @Synchronized fun onObservedRunner(mint: String, wallets: List<String>, knownMs: Long) {
        for (w in wallets) addHit(w, mint, knownMs, Double.NaN, observed = true, atMs = knownMs)
        trim()
    }

    private fun addHit(wallet: String, mint: String, knownMs: Long, peakPct: Double, observed: Boolean, atMs: Long) {
        val r = recs.getOrPut(wallet) { Rec(wallet) }
        val old = r.hits.firstOrNull { it.mint == mint }
        if (old != null) { if (observed) old.observed = true; return }
        r.hits.add(Hit(mint, knownMs, peakPct, observed)); while (r.hits.size > KEEP_HITS_9573) r.hits.removeAt(0)
        r.lastMs = maxOf(r.lastMs, atMs)
    }

    /** Over the cap, the wallets with the fewest hits go first, the longest unseen first among those. */
    private fun trim() {
        if (recs.size <= maxWallets) return
        val drop = recs.values.sortedWith(compareBy<Rec> { it.hits.size }.thenBy { it.lastMs }).take(recs.size - maxWallets * 9 / 10)
        for (r in drop) recs.remove(r.wallet)
    }

    // ── rows (wallets print as their first 8 characters; a coin as its full mint where the row is about the coin) ──

    @Synchronized fun runnerRows(): List<String> = runners.reversed().map { r ->
        "EARLY_BUYERS_RUNNER_9573 mint=${r.mint} born=${r.bornMs} followerPeak=${pct(r.peakPct)} earlyBuyers=${r.buyers} first[${r.first}]"
    }

    @Synchronized fun flagRows(): List<String> = flags.reversed().map { f ->
        "EARLY_BUYER_FLAG_9573 mint=${f.mint} born=${f.bornMs} at=+${f.sec}s wallet=${short(f.wallet)} runnersBefore=${f.priorHits} " +
            "sinceThen=${f.priorRan}ran/${f.priorN}bought flagWallets=${f.wallets} followerPeak=${pct(f.peakPct)} followerNet=${pct(f.netPct)} " +
            (if (f.liveLagMs >= 0L) "heardLive=1 lagMs=${f.liveLagMs}" else "heardLive=0")
    }

    @Synchronized fun walletRows(max: Int = SHOW_WALLETS_9573): List<String> =
        recs.values.sortedWith(compareByDescending<Rec> { it.hits.size }.thenByDescending { it.afterRan }.thenByDescending { it.lastMs }).take(max).map { r ->
            "EARLY_BUYER_WALLET_9573 wallet=${short(r.wallet)} runners=${r.hits.size}(botObserved=${r.observedHits()}) " +
                "hits[${r.hits.joinToString(" ") { "${it.mint.take(6)}:${pct(it.peakPct)}" }}] " +
                "thenBought=${r.afterN} ran=${r.afterRan} last[${r.after.joinToString(" ") { "${it.mint.take(6)}:peak${pct(it.peakPct)}/net${pct(it.netPct)}" }}]"
        }

    // ── text store: one line per fact, a bad line is skipped ──

    @Synchronized fun write(out: Appendable) {
        out.append("T ").append("$launches $runnerCoins $flaggedCoins $flaggedRan\n")
        for (r in recs.values) {
            out.append("W ${r.wallet} ${r.afterN} ${r.afterRan} ${r.lastMs}\n")
            for (h in r.hits) out.append("H ${h.mint} ${h.knownMs} ${h.peakPct} ${if (h.observed) 1 else 0}\n")
            for (o in r.after) out.append("O ${o.mint} ${o.peakPct} ${o.netPct} ${if (o.ran) 1 else 0}\n")
        }
        for (f in flags) out.append("F ${f.mint} ${f.bornMs} ${f.sec} ${f.wallet} ${f.priorHits} ${f.priorRan} ${f.priorN} ${f.wallets} ${f.peakPct} ${f.netPct} ${f.liveLagMs}\n")
        for (r in runners) out.append("R ${r.mint} ${r.bornMs} ${r.peakPct} ${r.buyers} ${r.first}\n")
    }

    @Synchronized fun read(lines: Sequence<String>) {
        clear()
        var cur: Rec? = null
        for (line in lines) try {
            val p = line.split(' ', limit = if (line.startsWith("R ")) 6 else 0)
            when (p[0]) {
                "T" -> { launches = p[1].toLong(); runnerCoins = p[2].toLong(); flaggedCoins = p[3].toLong(); flaggedRan = p[4].toLong() }
                "W" -> { cur = Rec(p[1]).also { it.afterN = p[2].toInt(); it.afterRan = p[3].toInt(); it.lastMs = p[4].toLong(); recs[it.wallet] = it } }
                "H" -> cur?.hits?.add(Hit(p[1], p[2].toLong(), p[3].toDouble(), p[4] == "1"))
                "O" -> cur?.after?.add(Outcome(p[1], p[2].toDouble(), p[3].toDouble(), p[4] == "1"))
                "F" -> flags.addLast(Flag(p[1], p[2].toLong(), p[3].toInt(), p[4], p[5].toInt(), p[6].toInt(), p[7].toInt(), p[8].toInt(),
                    p[9].toDouble(), p[10].toDouble(), p[11].toLong()))
                "R" -> runners.addLast(Runner(p[1], p[2].toLong(), p[3].toDouble(), p[4].toInt(), p.getOrElse(5) { "" }))
            }
        } catch (_: Exception) { /* one unreadable line loses one fact, not the book */ }
    }

    companion object {
        const val MAX_WALLETS_9573 = 2_000
        const val KEEP_HITS_9573 = 8
        const val KEEP_AFTER_9573 = 6
        const val KEEP_FLAGS_9573 = 24
        const val KEEP_RUNNERS_9573 = 12
        const val SHOW_BUYERS_9573 = 6
        const val SHOW_WALLETS_9573 = 12
        fun short(wallet: String): String = wallet.take(8)
        fun pct(x: Double): String = if (x.isFinite()) "%+.0f%%".format(x) else "-"
    }
}
