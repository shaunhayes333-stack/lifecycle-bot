package com.lifecyclebot.engine.truth

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8756 §SMART_MONEY_GRADED — owner: "do all 3 ... go to the internet search what a bot needs to capture these big wins".
 *
 * What the research says a runner-catching bot needs, and what this bot did instead:
 *  - the pump.fun graduation study (arxiv 2602.14860): successful early traders give an uplift; bots and snipers do not;
 *  - mobula's sniper / bundler almanac: snipers buy in the first 0-3 blocks, bundlers in the same block from one funder,
 *    and a launch whose early supply sits with them dumps on whoever follows;
 *  - the smart-money guides: follow wallets with a RECORD, and two of them converging within seconds is the signal.
 * The bot's FOLLOW_SIZE family followed any large buy in a coin's first five minutes — snipers and bundlers by
 * construction — and its paper stops closed at -60.8 % after 1.9 minutes. Its "smart wallets" (SmartMoneyFeed6394) were
 * whichever whales CopyTradeEngine saw, never graded.
 *
 * This grades every wallet the market-wide pump.fun stream decodes, on the launch paths LaunchHour8628 keeps (48 h, wallet
 * per print from this build), with the launch replay's own honesty: live prints only, spikes dropped, the follower enters
 * where the curve stood after the bot's measured latency, exits on the DOCTRINE ladder (stop 30 % under entry, out at 10
 * minutes if it never made +20 %), cost at the live size. A wallet's record is what FOLLOWING it returned, not what it made.
 *
 * Three time-ordered sets keep the grade honest: wallets are fitted on the oldest 60 % of launches, the signal's variant
 * ([VARIANTS]: how much record a wallet needs, single wallet or two converging within [CONVERGE_MS], with or without the
 * sniper-share cap) is chosen on the next 20 %, and the chosen variant is graded on the newest 20 % with wallets fitted on
 * the 80 % before it. It is ARMED only when that untouched test record clears the sniper's bar (n >= [PROVEN_MIN_N],
 * ex-top-3 mean less its SE > 0). Armed, a proven buy puts the coin on the watchlist and its record is admission evidence
 * (CandidateAdmission8136 market cell); unarmed, it fires in shadow and is counted. Live safety, sellability, balance and
 * economics doors are untouched. [provenBuyers8756] replaces the ungraded whale count for the paper families
 * (FOLLOW_SIZE, WALLET_CLUSTER).
 */
object SmartMoney8756 {
    enum class Mode { SINGLE, CONVERGE }
    data class Variant(val minWalletN: Int, val z: Double, val mode: Mode, val maxSniperShare: Double) {
        val id: String get() = "SMART n>=$minWalletN z$z $mode" + (if (maxSniperShare < 1.0) " sniper<=${(maxSniperShare * 100).toInt()}%" else "")
    }
    data class Graded(val variant: Variant, val n: Int, val mean: Double, val median: Double, val exTop3: Double, val exTop3Se: Double,
                      val win: Double, val twoX: Double, val tenX: Double)

    internal class Acc {
        var n = 0; var mean = 0.0; var m2 = 0.0; var snipes = 0
        fun add(x: Double) { n++; val d = x - mean; mean += d / n; m2 += d * (x - mean) }
        val se: Double get() = if (n >= 2) kotlin.math.sqrt(m2 / (n - 1)) / kotlin.math.sqrt(n.toDouble()) else Double.NaN
        /** V5.0.8860 — this record with the wallet's kept record [r] (launches older than the window, WalletLedger8860) added. */
        fun with8860(r: WalletLedger8860.Rec?): Acc {
            if (r == null || r.n <= 0) return this
            val (nn, mm, ss) = WalletLedger8860.merged8860(n, mean, m2, r.n, r.mean, r.m2)
            return Acc().also { it.n = nn; it.mean = mm; it.m2 = ss; it.snipes = snipes + r.snipes }
        }
    }

    private const val SNIPER_MS = 3_000L
    /** V5.0.8860 — WalletLedger8860 counts a sniped first buy by the same rule. */
    internal const val SNIPER_MS_8860 = SNIPER_MS
    private const val CONVERGE_MS = 60_000L
    private const val FOLLOW_WINDOW_MS = 30L * 60_000L
    private const val STOP_FRACTION = 0.30
    private const val TIME_STOP_MS = 10L * 60_000L
    private const val MIN_BUY_SOL = 0.05
    private const val MIN_LAUNCHES = 300
    private const val MIN_N_VALID = 30
    private const val PROVEN_MIN_N = 100
    private const val MAX_LIVE_WALLETS = 5_000
    private const val EVIDENCE_TTL_MS = 3L * 60_000L
    private const val MAX_TRACKED = 2_000
    private const val FILE = "smart_money_8756.json"

    val VARIANTS: List<Variant> = buildList {
        for (n in listOf(3, 5, 8)) for (z in listOf(0.0, 1.0)) for (m in Mode.values()) for (s in listOf(1.0, 0.3)) add(Variant(n, z, m, s))
    }

    // ── pure grading ──

    /** Pure: what a follower of the buy at print [i] of [x] returned: entered [delayMs] later, DOCTRINE exits. */
    internal fun followNet8756(x: Path8748, i: Int, delayMs: Long, costPct: Double): Double? {
        if (i !in x.t.indices) return null
        val e = LaunchReplay8744.entryIndex8754(x, i, delayMs)
        val entry = x.p[e]
        if (!(entry > 0.0)) return null
        return LaunchReplay8744.exitNet8754(x, e, Ladder.DOCTRINE, 2.0, entry * (1.0 - STOP_FRACTION), TIME_STOP_MS, costPct)
    }

    /** Pure: each wallet's first qualifying buy in [x] (live, sized >= [MIN_BUY_SOL], inside the follow window) as print index. */
    internal fun firstBuys8756(x: Path8748): Map<Int, Int> {
        val w = x.wallet ?: return emptyMap()
        val v = x.sol
        val out = LinkedHashMap<Int, Int>()
        for (i in x.t.indices) {
            if (x.t[i] > FOLLOW_WINDOW_MS) break
            val wallet = w[i]
            if (!x.buy[i] || !x.live[i] || wallet < 0 || (v != null && v[i] < MIN_BUY_SOL)) continue
            out.putIfAbsent(wallet, i)
        }
        return out
    }

    /** Pure: the share of buy SOL bought inside the first [SNIPER_MS] of [x], among all buy SOL up to print [upto]. */
    internal fun sniperShare8756(x: Path8748, upto: Int): Double {
        val v = x.sol ?: return Double.NaN
        var early = 0.0; var all = 0.0
        for (i in 0..minOf(upto, x.t.size - 1)) if (x.buy[i]) { all += v[i]; if (x.t[i] < SNIPER_MS) early += v[i] }
        return if (all > 0.0) early / all else Double.NaN
    }

    /**
     * Pure (V5.0.9855): the wallets in [x] that churn a coin rather than hold it — bump bots (WWW '26, arXiv 2601.08641: a
     * wallet's traded SOL over its net position change, over [BUMP_RATIO_9855], with at least [BUMP_MIN_TRADES_9855] trades).
     * A follower of a bump bot's first buy copies a volume trick, not a trader, so its follows are left out of its record.
     */
    internal fun bumpWallets9855(x: Path8748): Set<Int> {
        val w = x.wallet ?: return emptySet()
        val v = x.sol ?: return emptySet()
        return NativeWalletGrade9863.read(w, v, x.buy, x.t.size) { bumpWalletsKotlin9863(x) }
    }

    /** Original R600 computation remains the parity witness and missing-library fallback. */
    internal fun bumpWalletsKotlin9863(x: Path8748): Set<Int> {
        val w = x.wallet ?: return emptySet()
        val v = x.sol ?: return emptySet()
        val gross = HashMap<Int, Double>(); val net = HashMap<Int, Double>(); val n = HashMap<Int, Int>()
        for (i in x.t.indices) {
            val k = w[i]; if (k < 0) continue
            gross[k] = (gross[k] ?: 0.0) + v[i]
            net[k] = (net[k] ?: 0.0) + (if (x.buy[i]) v[i] else -v[i])
            n[k] = (n[k] ?: 0) + 1
        }
        val out = HashSet<Int>()
        for ((k, g) in gross) {
            if ((n[k] ?: 0) < BUMP_MIN_TRADES_9855) continue
            val nn = kotlin.math.abs(net[k] ?: 0.0)
            if (nn <= 0.0 || g / nn > BUMP_RATIO_9855) out.add(k)
        }
        return out
    }
    internal const val BUMP_RATIO_9855 = 50.0
    internal const val BUMP_MIN_TRADES_9855 = 6

    /** Pure: every wallet's follower record over [launches] (bump bots' follows left out, V5.0.9855). */
    internal fun fit8756(launches: List<Path8748>, delayMs: Long, costPct: Double): HashMap<Int, Acc> {
        val acc = HashMap<Int, Acc>()
        for (x in launches) for ((w, i) in firstBuys8756(x).let { f -> val bump = bumpWallets9855(x); if (bump.isEmpty()) f else f.filterKeys { it !in bump } }) {
            val net = followNet8756(x, i, delayMs, costPct) ?: continue
            val a = acc.getOrPut(w) { Acc() }
            a.add(net)
            if (x.t[i] < SNIPER_MS) a.snipes++
        }
        return acc
    }

    /** Pure: the wallets whose follower record clears [v]: n >= minWalletN, mean - z SE > 0, and not a sniper (most first buys <3 s). */
    internal fun <K> provenSet8756(acc: Map<K, Acc>, v: Variant): Set<K> = acc.entries.filter { (_, a) ->
        a.n >= v.minWalletN && a.snipes * 2 < a.n && a.mean.isFinite() &&
            (if (v.z <= 0.0) a.mean > 0.0 else a.se.isFinite() && a.mean - v.z * a.se > 0.0)
    }.mapTo(HashSet()) { it.key }

    /** Pure: the print where [v] fires on [x] for wallets [proven] (SINGLE: the first proven buy; CONVERGE: a second distinct one within [CONVERGE_MS]); -1 = none. */
    internal fun fireIndex8756(x: Path8748, proven: Set<Int>, v: Variant): Int {
        if (proven.isEmpty()) return -1
        val buys = firstBuys8756(x).entries.filter { it.key in proven }.map { it.value }.sorted()
        for ((k, i) in buys.withIndex()) {
            val fires = when (v.mode) {
                Mode.SINGLE -> true
                Mode.CONVERGE -> k >= 1 && x.t[i] - x.t[buys[k - 1]] <= CONVERGE_MS
            }
            if (!fires) continue
            if (v.maxSniperShare < 1.0) { val s = sniperShare8756(x, i); if (s.isFinite() && s > v.maxSniperShare) continue }
            return i
        }
        return -1
    }

    /** Pure: [v]'s record on [launches] with [proven] wallets. */
    internal fun grade8756(v: Variant, launches: List<Path8748>, proven: Set<Int>, delayMs: Long, costPct: Double): Graded? {
        val vals = launches.mapNotNull { x -> fireIndex8756(x, proven, v).takeIf { it >= 0 }?.let { followNet8756(x, it, delayMs, costPct) } }
        return stats8756(v, vals)
    }

    /** Pure: n, mean, median, the mean and SE without the three best, and the win / 2x / 10x shares of [vals]. */
    internal fun stats8756(v: Variant, vals: List<Double>): Graded? {
        if (vals.size < 2) return null
        val s = vals.sorted()
        val ex = s.dropLast(3)
        val m3 = if (ex.size >= 2) ex.average() else Double.NaN
        val se3 = if (ex.size >= 2) kotlin.math.sqrt(ex.sumOf { (it - m3) * (it - m3) } / (ex.size - 1)) / kotlin.math.sqrt(ex.size.toDouble()) else Double.NaN
        val med = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
        fun share(f: (Double) -> Boolean) = s.count(f).toDouble() / s.size
        return Graded(v, s.size, s.average(), med, m3, se3, share { it > 0.0 }, share { it >= 100.0 }, share { it >= 900.0 })
    }

    /** Pure: may [g] be traded? The sniper's bar on the untouched test set. */
    internal fun armed8756(g: Graded?): Boolean =
        g != null && g.n >= PROVEN_MIN_N && g.exTop3.isFinite() && g.exTop3Se.isFinite() && g.exTop3 - g.exTop3Se > 0.0

    /** Pure: the variant to test — best on the validation launches by ex-top-3 mean less its SE, n >= [MIN_N_VALID]. */
    internal fun choose8756(valid: List<Graded>): Graded? = valid.filter { it.n >= MIN_N_VALID && it.exTop3.isFinite() && it.exTop3Se.isFinite() }
        .maxByOrNull { it.exTop3 - it.exTop3Se }

    // ── the background run (LaunchReplay8744's worker, same paths) ──

    // One immutable publication: a new test cannot retroactively validate a fire made by an earlier model.
    private class Grade9863(val variant: Variant?, val test: Graded?, val wallets: Set<String>) {
        val armed = variant != null && test?.variant == variant && armed8756(test)
    }
    @Volatile private var grade9863 = Grade9863(null, null, emptySet())
    /** V5.0.9133 — the wallet list is armed (its fires reach a live decision). */
    internal fun armed9133(): Boolean = grade9863.armed
    @Volatile private var status = "not-run"
    @Volatile private var restored = false

    internal fun evaluate8756(set: List<Path8748>, walletNames: List<String>, costPct: Double, needDelayMs: Long, nowMs: Long = System.currentTimeMillis()) {
        restore8756()
        val all = set.filter { it.bornMs > 0L && it.wallet?.any { w -> w >= 0 } == true }.sortedBy { it.bornMs }
        val delay = maxOf(5_000L, needDelayMs)
        // V5.0.8860 — a launch about to leave the tape is graded once into the kept ledger and left out of the window's own
        // fit; a wallet's kept record (launches older than every launch in the window) is added to what the window says.
        val cut = try { WalletLedger8860.archive8860(all, walletNames, nowMs, set.size >= LaunchReplay8744.MAX_LAUNCHES, delay, costPct) } catch (_: Throwable) { 0L }
        val prior = try { WalletLedger8860.snapshot8860() } catch (_: Throwable) { emptyMap() }
        val paths = all.filter { it.bornMs >= cut }
        fun kept(acc: HashMap<Int, Acc>): Map<Int, Acc> = keptForReplay9863(acc, walletNames, prior)
        if (paths.size < MIN_LAUNCHES) { status = "waiting launchesWithWallets=${paths.size}/$MIN_LAUNCHES (wallets are stored from 8756)"; return }
        val a = paths.size * 6 / 10; val b = paths.size * 8 / 10
        val train = paths.subList(0, a); val valid = paths.subList(a, b); val testSet = paths.subList(b, paths.size)
        val accTrain = kept(fit8756(train, delay, costPct))
        val validGrades = VARIANTS.mapNotNull { v -> grade8756(v, valid, provenSet8756(accTrain, v), delay, costPct) }
        val pick = choose8756(validGrades)
        if (pick == null) {
            status = "ran launches=${paths.size} wallets=${accTrain.size} no variant with n>=$MIN_N_VALID on validation"
            val disabled = Grade9863(null, null, emptySet())
            grade9863 = disabled
            save8756(disabled)
            return
        }
        val accTrainValid = kept(fit8756(paths.subList(0, b), delay, costPct))
        val t = grade8756(pick.variant, testSet, provenSet8756(accTrainValid, pick.variant), delay, costPct)
        // V5.0.8860 — every wallet the ledger or the window knows, by name: a wallet proven on its kept record fires when it buys again
        val byName = HashMap<String, Acc>((prior.size + walletNames.size) * 2)
        for ((name, r) in prior) byName[name] = Acc().with8860(r)
        for ((w, rec) in fit8756(paths, delay, costPct)) { val name = walletNames.getOrNull(w) ?: continue; byName[name] = rec.with8860(prior[name]) }
        val provenNames = provenSet8756(byName, pick.variant)
        val liveSet = provenNames.sortedByDescending { w -> byName[w]?.let { it.mean - (if (it.se.isFinite()) it.se else 0.0) } ?: -1e18 }
            .take(MAX_LIVE_WALLETS).toHashSet()
        val nextGrade = Grade9863(pick.variant, t, liveSet)
        grade9863 = nextGrade
        val inWindow = HashSet(walletNames)
        status = "ran launches=${paths.size} wallets=${byName.size} proven=${liveSet.size} provenOnKeptRecordOnly8860=${provenNames.count { it !in inWindow }} " +
            "delay=${delay / 1000}s valid{${line(pick)}}"
        save8756(nextGrade)
    }

    /** Prior-only wallets in the launch ID table must be eligible in validation and test, just as in the live set.
     * The caller's ledger is strictly older than this window; no validation outcomes enter the fit. */
    internal fun keptForReplay9863(acc: Map<Int, Acc>, walletNames: List<String>, prior: Map<String, WalletLedger8860.Rec>): Map<Int, Acc> {
        if (prior.isEmpty()) return acc
        val combined = HashMap<Int, Acc>(acc.size)
        for ((w, row) in acc) combined[w] = row.with8860(walletNames.getOrNull(w)?.let { prior[it] })
        for ((w, name) in walletNames.withIndex()) {
            val old = prior[name] ?: continue
            if (old.n > 0 && w !in combined) combined[w] = Acc().with8860(old)
        }
        return combined
    }

    // ── live ──

    private class MintSt { val buys = ArrayDeque<Pair<Long, String>>(); var fired = false; var lastSeen = 0L; var grade: Grade9863? = null }
    private data class Fire(val mint: String, val atMs: Long, val wallets: Int, val grade: Grade9863)

    private val st = ConcurrentHashMap<String, MintSt>()
    private val fires = ConcurrentHashMap<String, Fire>()
    private val provenBuys = AtomicLong(); private val shadowFires = AtomicLong(); private val armedFires = AtomicLong()
    private val watchAdds = AtomicLong(); private val served = AtomicLong()

    /** TradeTape8100.launchEvidence8750: a witnessed live print of [mint] by [wallet]. Cheap for an unproven wallet. */
    fun onPrint8756(mint: String, wallet: String, eventMs: Long, isBuy: Boolean, sol: Double, recvMs: Long) {
        // V5.0.9573 — the same print tells the runner miner's book when a wallet with a runner hit buys (shadow: a counted row)
        try { EarlyBuyers9573.onPrint9573(mint, wallet, eventMs, isBuy, sol, recvMs) } catch (_: Throwable) {}
        if (!isBuy || !(sol >= MIN_BUY_SOL)) return
        restore8756()
        val grade = grade9863
        if (wallet !in grade.wallets) return
        if (recvMs - eventMs !in -5_000L..LaunchReplay8744.LIVE_LAG_MS_8748) return
        provenBuys.incrementAndGet()
        val v = grade.variant ?: return
        if (st.size >= MAX_TRACKED) st.entries.removeIf { recvMs - it.value.lastSeen > 10L * 60_000L }
        val s = st.computeIfAbsent(mint) { MintSt() }
        val fire = synchronized(s) {
            if (grade9863 !== grade) return
            if (s.grade !== grade) carry9896(s, grade)
            s.lastSeen = recvMs
            while (s.buys.isNotEmpty() && s.buys.first().first < eventMs - 5L * 60_000L) s.buys.removeFirst()
            if (s.buys.none { it.second == wallet }) s.buys.addLast(eventMs to wallet)
            if (s.fired) return
            val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs) } catch (_: Throwable) { null } ?: return
            if (eventMs - born !in 0L..FOLLOW_WINDOW_MS) return
            val n = s.buys.count { eventMs - it.first in 0L..CONVERGE_MS }
            if (v.mode == Mode.CONVERGE && n < 2) return
            if (v.maxSniperShare < 1.0) {
                val sh = liveSniperShare8756(mint, born, recvMs)
                if (sh.isFinite() && sh > v.maxSniperShare) return
            }
            s.fired = true
            Fire(mint, recvMs, n, grade)
        }
        onFire(fire)
    }

    /** The live sniper share from the tape (only read when a proven wallet's buy could fire). */
    private fun liveSniperShare8756(mint: String, born: Long, nowMs: Long): Double {
        val prints = try { TradeTape8100.prints8128(mint, nowMs, (nowMs - born + 5_000L).coerceAtLeast(5_000L)) } catch (_: Throwable) { return Double.NaN }
        var early = 0.0; var all = 0.0
        for (p in prints) if (p.isBuy && !p.priceOnly) { all += p.sol; if (p.atMs - born < SNIPER_MS) early += p.sol }
        return if (all > 0.0) early / all else Double.NaN
    }

    private fun onFire(f: Fire) {
        if (grade9863 !== f.grade) return
        if (!f.grade.armed) { shadowFires.incrementAndGet(); try { PipelineHealthCollector.labelInc("SMART_MONEY_SHADOW_FIRE_8756") } catch (_: Throwable) {}; return }
        armedFires.incrementAndGet()
        if (fires.size > 2_000) fires.entries.removeIf { f.atMs - it.value.atMs > EVIDENCE_TTL_MS }
        fires[f.mint] = f
        try { PipelineHealthCollector.labelInc("SMART_MONEY_ARMED_FIRE_8756") } catch (_: Throwable) {}
        try { com.lifecyclebot.network.HeliusCurveTape8354.ask8354(f.mint, f.atMs) } catch (_: Throwable) {}
        try {
            val added = com.lifecyclebot.engine.GlobalTradeRegistry.addToWatchlist(f.mint, f.mint.take(6), "SMART_MONEY_8756")
            if (added.added) watchAdds.incrementAndGet()
        } catch (_: Throwable) {}
    }

    /** CandidateAdmission8136: the armed fire on [mint] as market-cell evidence (the test-set record), or null. */
    fun evidence8756(mint: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        val grade = grade9863
        val f = fires[mint]?.takeIf { it.grade === grade && grade.armed && nowMs - it.atMs in 0L..EVIDENCE_TTL_MS } ?: return null
        val g = f.grade.test ?: return null
        served.incrementAndGet()
        return CandidateAdmission8136.Evidence8136("SMART_MONEY_8756", g.variant.id, g.n, g.exTop3, g.exTop3Se, runnerRate = g.tenX, netOfCost = true)
    }

    /** MemeStrategies8546 / FlowRead8546: distinct PROVEN wallets that bought [mint] in the last [windowMs]. */
    fun provenBuyers8756(mint: String, windowMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val grade = grade9863
        val s = st[mint] ?: return 0
        return synchronized(s) {
            if (s.grade !== grade) carry9896(s, grade)
            s.buys.count { nowMs - it.first in 0L..windowMs }
        }
    }

    /**
     * V5.0.9896 (R950) — a regrade (the replay's, every 30 min) carries the coin's own proven buys whose wallet is still
     * proven, instead of clearing them (5.0.9863): a launch the proven set was converging on lost its buys, and its evidence,
     * at every regrade. A fire belongs to the grade that made it, so the coin may fire again under the new grade.
     */
    private fun carry9896(s: MintSt, grade: Grade9863) {
        s.buys.removeAll { it.second !in grade.wallets }
        s.fired = false; s.grade = grade
    }

    /**
     * V5.0.8798 — LearnerColumns8798: the proven buyers of [mint] in the last [windowMs] as a learner reading. 0 is a reading
     * only while there is a proven set and a chosen variant to watch it (every proven wallet's buy is then recorded); before
     * that the count is unobserved (NaN), not "nobody bought".
     */
    fun provenBuyersKnown8798(mint: String, windowMs: Long, nowMs: Long = System.currentTimeMillis()): Double {
        restore8756()
        val grade = grade9863
        if (grade.wallets.isEmpty() || grade.variant == null) return Double.NaN
        return provenBuyers8756(mint, windowMs, nowMs).toDouble()
    }

    // ── persistence (the live wallets survive a restart; the record is re-graded every run) ──

    private fun file(): File? = AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE) }

    private fun save8756(grade: Grade9863) {
        try {
            val f = file() ?: return
            val v = grade.variant
            val o = if (v == null) JSONObject().put("disabled", true) else JSONObject()
                .put("minN", v.minWalletN).put("z", v.z).put("mode", v.mode.name).put("sniper", v.maxSniperShare)
                .put("armed", grade.armed).put("wallets", JSONArray(grade.wallets.toList()))
            grade.test?.let { o.put("test", JSONArray().put(it.n).put(it.mean).put(it.median).put(it.exTop3).put(it.exTop3Se).put(it.win).put(it.twoX).put(it.tenX)) }
            val tmp = File(f.path + ".tmp"); tmp.writeText(o.toString()); tmp.renameTo(f)
        } catch (_: Throwable) {}
    }

    @Synchronized private fun restore8756() {
        if (restored) return
        restored = true
        try {
            val f = file()?.takeIf { it.exists() } ?: return
            val o = JSONObject(f.readText())
            if (o.optBoolean("disabled", false)) { status = "restored disabled"; return }
            val v = Variant(o.getInt("minN"), o.getDouble("z"), Mode.valueOf(o.getString("mode")), o.getDouble("sniper"))
            val w = o.getJSONArray("wallets"); val set = HashSet<String>(w.length() * 2)
            for (i in 0 until w.length()) set.add(w.getString(i))
            val t = o.optJSONArray("test")?.let { a ->
                Graded(v, a.getInt(0), a.getDouble(1), a.getDouble(2), a.getDouble(3), a.getDouble(4), a.getDouble(5), a.getDouble(6), a.getDouble(7))
            }
            grade9863 = Grade9863(v, t, set)
            status = "restored proven=${set.size}"
        } catch (_: Throwable) {}
    }

    private fun line(g: Graded): String =
        "${g.variant.id} n${g.n} med${"%+.0f".format(g.median)}% exTop3${"%+.1f".format(g.exTop3)}±${"%.1f".format(g.exTop3Se)}% " +
            "win${(g.win * 100).toInt()}% 2x+${(g.twoX * 100).toInt()}% 10x+${"%.1f".format(g.tenX * 100)}%"

    fun statusLine8756(): String {
        val grade = grade9863
        return "smartMoney8756[$status ${if (grade.armed) "ARMED" else "SHADOW"} test{${grade.test?.let { line(it) } ?: "-"}} " +
            "liveWallets=${grade.wallets.size} provenBuys=${provenBuys.get()} fires{armed=${armedFires.get()} shadow=${shadowFires.get()}} " +
            "watchAdds=${watchAdds.get()} evidenceServed=${served.get()} ${WalletLedger8860.statusLine8860()} ${NativeWalletGrade9863.line()} rule=wallets fitted on the oldest 60% of launches, variant chosen on the " +
            "next 20%, graded on the newest 20% (follower enters after the bot's latency, DOCTRINE exits, cost); armed = test n>=$PROVEN_MIN_N, ex-top-3 mean - SE > 0]"
    }

    internal fun resetForTest8756() { st.clear(); fires.clear(); grade9863 = Grade9863(null, null, emptySet()); restored = true }
    internal fun setLiveForTest8756(v: Variant, wallets: Set<String>, g: Graded?) { grade9863 = Grade9863(v, g, wallets.toSet()); restored = true }
}
