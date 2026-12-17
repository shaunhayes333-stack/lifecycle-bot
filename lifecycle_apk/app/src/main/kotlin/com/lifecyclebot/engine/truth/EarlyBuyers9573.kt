package com.lifecyclebot.engine.truth

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.truth.EarlyBuyerBook9573.Buy
import com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9573 §THE_RUNNER_MINER_READS_THE_PHONES_OWN_RECORD — owner, 14 Dec: "Start all four" (the early buyer tracker) and
 * "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over".
 *
 * What the runner miner (SmartMoneyDiscovery7277) did, measured in its own code and the 14 Dec reports:
 *  - it paged a runner's signatures back at most six pages of 1,000 and then took the last 40 of the LAST page it read.
 *    On a coin with more than 6,000 transactions those are the transactions about 6,000 back from now, not its first
 *    buyers, and a runner is exactly the coin that has that many;
 *  - it paid Helius about 100 credits a runner for a read the phone already holds: every witnessed pump.fun print is in
 *    LaunchHour8628 for 48 hours with its trader wallet;
 *  - it kept the creator and the first-seconds snipers as "early buyers";
 *  - it never looked at a coin that did not run, so a wallet that buys every launch counted as a runner picker;
 *  - four reports in a row printed counts only (minedRunners=500 walletsSeen=7485 promoted=0): no coin, no wallet.
 *
 * This is the miner's reader now. It walks the phone's own launch record in birth order, once a launch's first hour is
 * complete, and for every launch takes the early buyers by the smart-money grader's own rule (SmartMoney8756: first buy
 * of at least 0.05 SOL in the first 30 minutes), less the first three seconds, the creator and the bot's own wallet. Each
 * buy is lived as a follower would have lived it: entered after the bot's measured latency, peak from there, DOCTRINE
 * exit net of cost. A launch whose follower entry reached the bot's runner bar (RunnerCapture8017, 4x) is a runner and
 * its early buyers take a hit. From then on every coin such a wallet buys early is FLAGGED and graded the same way,
 * runner or not (EarlyBuyerBook9573). The live tape tells the book the moment a flag wallet buys ([onPrint9573]).
 *
 * Shadow: nothing here admits, sizes, refuses or promotes. The miner's existing promotion (a wallet early on two runners
 * the bot itself observed joins the copy list) keeps its rule and now counts true first buyers; wallets found by this
 * pass alone print as rows and reach the copy list only after the owner says yes (R148).
 *
 * It arms only by running, like the live learners of 9171, so it runs on its own schedule in short slices at the lowest
 * priority and stands down while memory pressure is HARD or CRITICAL.
 */
object EarlyBuyers9573 {
    private const val FILE = "early_buyers_9573.txt"
    private const val HOUR_MS = 3_600_000L
    private const val RETENTION_MS = 48L * HOUR_MS
    private const val FOLLOW_WINDOW_MS = 30L * 60_000L
    private const val MIN_BUY_SOL = 0.05
    internal const val MAX_EARLY_9573 = 200
    private const val PASS_EVERY_MS = 3L * 60_000L
    private const val FIRST_PASS_AFTER_MS = 45_000L
    private const val PASS_BUDGET_MS = 12_000L
    private const val PASS_MAX_LAUNCHES = 6_000
    private const val CATCH_UP_EVERY_MS = 60_000L
    private const val MAX_LIVE_NOTES = 600

    internal val book = EarlyBuyerBook9573()
    @Volatile private var flagSet: Set<String> = emptySet()
    @Volatile private var cursorBorn = 0L
    @Volatile private var cursorMint = ""
    @Volatile private var status = "not-run"
    @Volatile private var restored = false
    @Volatile private var nextPassMs = 0L
    private val running = AtomicBoolean(false)
    private val passes = AtomicLong(); private val stoodDown = AtomicLong(); private val liveFlags = AtomicLong()
    private val liveNotes = ConcurrentHashMap<String, Long>()   // mint|wallet -> ms from chain time to this phone hearing it
    private val exec by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "AATE-early-buyers").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }

    // ── pure ──

    /** Pure: the runner bar as a multiple of the follower's entry: the bot's own (RunnerCapture8017, a 300 % gain is 4x). */
    internal fun runnerX9573(): Double = 1.0 + RunnerCapture8017.RUNNER_PEAK_PCT_8017 / 100.0

    /**
     * Pure: [x]'s early buyers in time order, each as a follower would have lived it. One per wallet (its first buy that the
     * smart-money grader counts), not in the first [SmartMoney8756.SNIPER_MS_8860], not [creator], not [self], at most
     * [MAX_EARLY_9573]. The follower enters [delayMs] after the buy where the curve then stood; peak is the highest print
     * from there to the end of the stored hour; crossMs is when that path first reached [runnerX] times the entry (0 never).
     */
    internal fun earlyBuys9573(x: Path8748, names: List<String>, creator: String, self: String, delayMs: Long, costPct: Double,
                               runnerX: Double = runnerX9573()): List<Buy> {
        val firsts = SmartMoney8756.firstBuys8756(x)
        if (firsts.isEmpty()) return emptyList()
        val n = x.t.size
        val high = DoubleArray(n)
        var m = 0.0
        for (j in n - 1 downTo 0) { if (x.p[j] > m) m = x.p[j]; high[j] = m }
        val out = ArrayList<Buy>()
        for ((w, i) in firsts) {
            if (out.size >= MAX_EARLY_9573) break
            if (x.t[i] < SmartMoney8756.SNIPER_MS_8860) continue
            val name = names.getOrNull(w) ?: continue
            if (name.isBlank() || name == creator || name == self) continue
            val e = LaunchReplay8744.entryIndex8754(x, i, delayMs)
            val entry = x.p[e]
            if (!(entry > 0.0)) continue
            var cross = 0L
            if (high[e] >= entry * runnerX) {
                var j = e
                while (j < n - 1 && x.p[j] < entry * runnerX) j++
                cross = x.bornMs + x.t[j]
            }
            val net = SmartMoney8756.followNet8756(x, i, delayMs, costPct) ?: Double.NaN
            out.add(Buy(name, (x.t[i] / 1000L).toInt(), x.bornMs + x.t[i], x.sol?.get(i) ?: 0.0, (high[e] / entry - 1.0) * 100.0, net, cross))
        }
        return out
    }

    /** Pure: is a pass due? Not before [nextMs], and never while memory pressure is HARD or CRITICAL. */
    internal fun passDue9573(nowMs: Long, nextMs: Long, pressure: String): Boolean =
        nowMs >= nextMs && !pressure.equals("HARD", true) && !pressure.equals("CRITICAL", true)

    // ── the miner's reads (SmartMoneyDiscovery7277) ──

    /**
     * The early buyers of a runner the bot observed, from the phone's own record, first [max]; null when this phone did not
     * witness the coin's birth (the miner then reads the chain). Free: no network.
     */
    internal fun observedFromTape9573(mint: String, max: Int): List<String>? {
        val s = LaunchHour8628.witnessed9573(mint, LaunchReplay8744.LIVE_LAG_MS_8748) ?: return null
        val r = s.launch
        val x = LaunchReplay8744.clean8748(r.t, r.p, r.buy, r.live, r.sol, r.wallet, r.bornMs)
        return earlyBuys9573(x, s.wallets, s.creator, self(), delay(), Double.NaN).take(max).map { it.wallet }
    }

    /** The miner mined [mint] (a runner the bot observed): [wallets] bought it early, known from [nowMs]. */
    internal fun noteObserved9573(mint: String, wallets: List<String>, nowMs: Long) {
        restore9573()
        book.onObservedRunner(mint, wallets, nowMs)
        flagSet = book.flagWallets()
        save9573()
    }

    /** Wallets early on at least [minHits] runners the bot itself observed: the miner's promotion list. */
    internal fun observedRepeat9573(minHits: Int): List<Pair<String, Int>> { restore9573(); return book.observedRepeat(minHits) }

    // ── live: a flag wallet bought now (SmartMoney8756.onPrint8756, the tape's fan-out) ──

    /** A witnessed print. Cheap for every wallet that is not a flag wallet: two comparisons and one set lookup. */
    internal fun onPrint9573(mint: String, wallet: String, eventMs: Long, isBuy: Boolean, sol: Double, recvMs: Long) {
        if (recvMs >= nextPassMs) kick9573(recvMs)
        if (!isBuy || !(sol >= MIN_BUY_SOL)) return
        val set = flagSet
        if (set.isEmpty() || wallet !in set) return
        val lag = recvMs - eventMs
        if (lag !in -5_000L..LaunchReplay8744.LIVE_LAG_MS_8748) return
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs) } catch (_: Throwable) { null } ?: return
        if (eventMs - born !in SmartMoney8756.SNIPER_MS_8860..FOLLOW_WINDOW_MS) return
        if (liveNotes.size >= MAX_LIVE_NOTES) liveNotes.clear()
        if (liveNotes.putIfAbsent("$mint|$wallet", maxOf(0L, lag)) == null) {
            liveFlags.incrementAndGet()
            try { EarlyDesk9600.onSignal(mint, "EARLY_BUYER", recvMs) } catch (_: Throwable) {}   // V5.0.9600 — the early desk
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EARLY_BUYER_FLAG_HEARD_LIVE_9573") } catch (_: Throwable) {}
        }
    }

    // ── the pass over completed launch hours ──

    private fun pressure(): String = try {
        if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) com.lifecyclebot.engine.MemoryGuard7977.pressure8144().name
        else com.lifecyclebot.engine.LiveFirst9269.pressureNow9269()
    } catch (_: Throwable) { "NORMAL" }

    private fun self(): String = try { com.lifecyclebot.engine.WalletManager.getWallet()?.publicKeyB58 } catch (_: Throwable) { null } ?: ""
    private fun delay(): Long = maxOf(5_000L, try { LaunchSniper8748.requiredDelayMs8749() } catch (_: Throwable) { LaunchReplay8744.ARM_MIN_DELAY_MS_8748 })

    private fun kick9573(nowMs: Long) {
        if (nextPassMs == 0L) { nextPassMs = nowMs + FIRST_PASS_AFTER_MS; return }
        if (nowMs < nextPassMs) return
        if (!passDue9573(nowMs, nextPassMs, pressure())) { nextPassMs = nowMs + 30_000L; stoodDown.incrementAndGet(); return }
        nextPassMs = nowMs + PASS_EVERY_MS
        if (!running.compareAndSet(false, true)) return
        exec.execute {
            try { com.lifecyclebot.engine.JobCost8813.measureBackground8817("earlyBuyers9573") { pass9573(System.currentTimeMillis()) } }
            catch (t: Throwable) { status = "failed ${t.javaClass.simpleName}" }
            finally { running.set(false) }
        }
    }

    private fun pass9573(nowMs: Long) {
        restore9573()
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!(solUsd > 0.0)) { status = "no SOL price"; return }
        val cost = LaunchReplay8744.costPct9573(solUsd)
        val delay = delay(); val self = self()
        val from = maxOf(cursorBorn, nowMs - RETENTION_MS)
        val upTo = nowMs - WalletLedger8860.COMPLETE_MS_8860
        val deadline = nowMs + PASS_BUDGET_MS
        var read = 0
        val at = LaunchHour8628.forEachLaunchAfter9573(from, if (from == cursorBorn) cursorMint else "", upTo, PASS_MAX_LAUNCHES, LaunchReplay8744.LIVE_LAG_MS_8748) { s ->
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            val r = s.launch
            val x = LaunchReplay8744.clean8748(r.t, r.p, r.buy, r.live, r.sol, r.wallet, r.bornMs)
            book.onLaunch(r.mint, r.bornMs, earlyBuys9573(x, s.wallets, s.creator, self, delay, cost)) { w -> liveNotes.remove("${r.mint}|$w") ?: -1L }
            read++
            System.currentTimeMillis() < deadline
        }
        cursorBorn = at.first; cursorMint = at.second
        // behind the completed hours by more than a pass's own interval: come back sooner, still one short slice at a time
        if (upTo - cursorBorn > PASS_EVERY_MS) nextPassMs = minOf(nextPassMs, System.currentTimeMillis() + CATCH_UP_EVERY_MS)
        flagSet = book.flagWallets()
        passes.incrementAndGet()
        status = "ran read=$read behindMin=${maxOf(0L, upTo - cursorBorn) / 60_000L} delay=${delay / 1000}s cost=${"%.1f".format(cost)}%"
        save9573()
    }

    // ── store ──

    private fun file(): File? = AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE) }

    @Synchronized private fun save9573() {
        try {
            val f = file() ?: return
            val tmp = File(f.path + ".tmp")
            tmp.bufferedWriter().use { w -> w.append("C $cursorBorn ${cursorMint.ifBlank { "-" }}\n"); book.write(w) }
            tmp.renameTo(f)
        } catch (_: Throwable) {}
    }

    @Synchronized private fun restore9573() {
        if (restored) return
        restored = true
        try {
            val f = file()?.takeIf { it.exists() } ?: return
            f.bufferedReader().useLines { lines ->
                book.read(lines.onEach { l -> if (l.startsWith("C ")) { val p = l.split(' '); cursorBorn = p[1].toLong(); cursorMint = p.getOrElse(2) { "" }.takeIf { it != "-" } ?: "" } })
            }
            flagSet = book.flagWallets()
            status = "restored"
        } catch (_: Throwable) {}
    }

    // ── the report ──

    fun statusLine9573(nowMs: Long = System.currentTimeMillis()): String {
        restore9573(); kick9573(nowMs)
        return "earlyBuyers9573[$status SHADOW passes=${passes.get()} stoodDownForMemory=${stoodDown.get()} launchesRead=${book.launches} " +
            "runnerCoins=${book.runnerCoins} walletsWithAHit=${book.wallets()} onTwoOrMore=${book.repeatWallets()} " +
            "flaggedCoins=${book.flaggedCoins} ofThoseRan=${book.flaggedRan} heardLive=${liveFlags.get()} " +
            "rule=early = a wallet's first buy of >=0.05 SOL in a launch's first 30 min, after its first 3 s, not the creator, not this bot; " +
            "a follower enters after the bot's latency; runner = that entry reached ${"%.0f".format(runnerX9573())}x inside the stored first hour; " +
            "a coin is flagged when a wallet with an earlier known hit buys it early; rows below are coin by coin; nothing here admits, sizes or promotes (R148)]"
    }

    /** The coin-by-coin rows: runners with their early buyers, flagged coins with what followed, then the wallets with the most hits. */
    fun rows9573(): List<String> { restore9573(); return book.runnerRows() + book.flagRows() + book.walletRows() }

    internal fun resetForTest9573() { book.clear(); flagSet = emptySet(); liveNotes.clear(); liveFlags.set(0); restored = true; nextPassMs = Long.MAX_VALUE }
    internal fun setFlagWalletsForTest9573(w: Set<String>) { flagSet = w; restored = true; nextPassMs = Long.MAX_VALUE }
    internal fun heardLiveForTest9573(): Long = liveFlags.get()
}
