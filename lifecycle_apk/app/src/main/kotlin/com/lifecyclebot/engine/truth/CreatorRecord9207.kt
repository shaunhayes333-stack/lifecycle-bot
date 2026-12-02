package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9207 §THE_DEPLOYER_AND_THE_CURVE_ARE_ON_THE_ROW — owner, 3 Dec: "there are hundreds of winners a day on pumpfun";
 * "the research needs to go further ... a full sweep of our own code base ... all functions and features".
 *
 * Measured 30 Nov - 2 Dec on pump.fun decisions whose label saw the coin (>= 11 marks), first decision per coin per day
 * (RUN = +25 % before -15 %): 387 coins RUN 49 / STOP 78; 1,328 coins 228 / 340; 395 coins 60 / 78. No recorded field and
 * no pair of fields (2,775 tested) separated RUN from STOP on all three days beyond chance. Of the unified score's 35
 * inputs on 13,951 of those decisions, 14 held one value on every row, among them OperatorFingerprintAI (the deployer),
 * insider_tracker, smartmoney, copytrade and TokenDNAClusteringAI. OperatorFingerprintAI learns only from this bot's OWN
 * closed trades and scores a deployer after five of them: the bot never trades five coins by one deployer.
 *
 * The published measurements (Marino et al. 2025; MELT; MadeOnSol Aug 2026 — docs/DATA_MAP.md section 313) name two
 * things the row did not carry: the deployer's own record and how fast the curve filled. Both are observable without a
 * trade. This object keeps, per deployer, the coins this process has seen from it and how many of those it later saw
 * complete their curve, fed from the two places every feed already passes through (OperatorRegistry.set,
 * PumpCurveKeys7269.markGraduated7392). ResearchRows8877.precursor9049 writes the deployer's record AS IT STOOD WHEN THE
 * COIN WAS FIRST SEEN (crCoins, crGrad, crGapS) and the curve's progress at the decision (cvProg) on every research row.
 *
 * RECORDED ONLY. Nothing here admits, refuses, sizes or scores a trade. The fields are graded against each row's own
 * outcome first, by the same per-day counts that found the fields above empty.
 *
 * Limits, stated: a deployer's record is what THIS phone has seen since the record began (kept across restarts, bounded);
 * a graduation of a coin first seen before a restart is not credited (the coin -> deployer link is in memory).
 */
object CreatorRecord9207 {
    internal const val MAX_CREATORS_9207 = 8_000
    internal const val MAX_COINS_9207 = 4_000
    private const val SAVE_EVERY_MS_9207 = 300_000L
    private const val FILE_9207 = "creator_record_9207.tsv"

    internal class Rec9207(var coins: Int = 0, var graduated: Int = 0, var lastCoinMs: Long = 0L)

    /** A deployer's record as it stood when [CreatorRecord9207] first saw one of its coins. */
    data class At9207(val priorCoins: Int, val priorGraduated: Int, val gapS: Double)

    private class Coin9207(val creator: String, val at: At9207)

    private val recs = ConcurrentHashMap<String, Rec9207>()
    private val coins = ConcurrentHashMap<String, Coin9207>()
    private val coinOrder = ConcurrentLinkedDeque<String>()
    private val graduatedCoins: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val coinsNoted = AtomicLong(0L)
    private val graduationsCredited = AtomicLong(0L)
    private val rowsStamped = AtomicLong(0L)
    private val rowsUnknown = AtomicLong(0L)
    @Volatile private var loaded = false
    @Volatile private var dirty = false
    @Volatile private var savedAtMs = 0L

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9207) } } catch (_: Throwable) { null }

    /** Pure: one saved line "creator \t coins \t graduated \t lastCoinMs", or null when it is not one. */
    internal fun parse9207(line: String): Pair<String, Rec9207>? {
        val f = line.split('\t')
        if (f.size != 4 || f[0].length !in 32..44) return null
        val c = f[1].toIntOrNull() ?: return null
        val g = f[2].toIntOrNull() ?: return null
        val t = f[3].toLongOrNull() ?: return null
        if (c < 1 || g < 0 || g > c || t < 0L) return null
        return f[0] to Rec9207(c, g, t)
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                file()?.takeIf { it.isFile }?.useLines { lines ->
                    for (l in lines) { val p = parse9207(l) ?: continue; if (recs.size < MAX_CREATORS_9207) recs.putIfAbsent(p.first, p.second) }
                }
            } catch (_: Throwable) {}
            loaded = true
        }
    }

    /** OperatorRegistry.set: [mint] was first linked to its deployer [creator]. One coin counts once. */
    fun noteCoin9207(creator: String, mint: String, atMs: Long = System.currentTimeMillis()) {
        val c = creator.trim(); val m = mint.trim()
        if (c.length !in 32..44 || m.isBlank() || coins.containsKey(m)) return
        ensureLoaded()
        val r = recs.computeIfAbsent(c) { Rec9207() }
        synchronized(r) {
            val at = At9207(r.coins, r.graduated, if (r.lastCoinMs > 0L && atMs >= r.lastCoinMs) (atMs - r.lastCoinMs) / 1000.0 else Double.NaN)
            if (coins.putIfAbsent(m, Coin9207(c, at)) != null) return
            r.coins++; r.lastCoinMs = atMs
        }
        coinOrder.addLast(m)
        coinsNoted.incrementAndGet()
        dirty = true
        while (coins.size > MAX_COINS_9207) { val old = coinOrder.pollFirst() ?: break; coins.remove(old); graduatedCoins.remove(old) }
        if (recs.size > MAX_CREATORS_9207) trim9207(atMs)
        if (atMs - savedAtMs > SAVE_EVERY_MS_9207) save9207(atMs)
    }

    /** PumpCurveKeys7269.markGraduated7392: [mint]'s curve was read complete. Credited once, to the deployer it was linked to. */
    fun noteGraduated9207(mint: String) {
        val m = mint.trim()
        val c = coins[m]?.creator ?: return
        if (!graduatedCoins.add(m)) return
        val r = recs[c] ?: return
        synchronized(r) { if (r.graduated < r.coins) r.graduated++ }
        graduationsCredited.incrementAndGet()
        dirty = true
    }

    /** The deployer's record as it stood when [mint] was first seen, or null when the coin's deployer is not known here. */
    fun at9207(mint: String): At9207? = coins[mint.trim()]?.at

    /** ResearchRows8877.precursor9049: the row's deployer fields (counted either way, so the report shows coverage). */
    fun forRow9207(mint: String): At9207? = at9207(mint).also { if (it != null) rowsStamped.incrementAndGet() else rowsUnknown.incrementAndGet() }

    /** Over the cap: one-coin deployers not seen for two hours go first, then the least recently seen tenth. */
    private fun trim9207(nowMs: Long) {
        recs.entries.removeIf { it.value.coins <= 1 && nowMs - it.value.lastCoinMs > 7_200_000L }
        if (recs.size <= MAX_CREATORS_9207) return
        val cut = recs.values.map { it.lastCoinMs }.sorted().let { it[it.size / 10] }
        recs.entries.removeIf { it.value.lastCoinMs <= cut }
    }

    private val saver by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "AATE-CreatorRecord-9207").apply { isDaemon = true } } }

    private fun save9207(nowMs: Long) {
        if (!dirty) return
        savedAtMs = nowMs
        dirty = false
        try {
            saver.execute {
                try {
                    val f = file() ?: return@execute
                    val tmp = File(f.parentFile, "$FILE_9207.tmp")
                    tmp.bufferedWriter().use { w ->
                        for ((k, r) in recs) { synchronized(r) { w.write("$k\t${r.coins}\t${r.graduated}\t${r.lastCoinMs}\n") } }
                    }
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    fun statusLine9207(): String {
        val repeat = recs.values.count { it.coins >= 2 }
        val withGrad = recs.values.count { it.graduated >= 1 }
        return "creator9207{deployers=${recs.size} withTwoOrMoreCoins=$repeat withAGraduate=$withGrad coinsNoted=${coinsNoted.get()} " +
            "graduationsCredited=${graduationsCredited.get()} rows{deployerKnown=${rowsStamped.get()} unknown=${rowsUnknown.get()}} " +
            "rule=recorded only: each research row carries its coin's deployer record as it stood when the coin was first seen " +
            "(crCoins, crGrad, crGapS) and the curve's progress at the decision (cvProg); graded against outcomes before it may decide anything}"
    }

    internal fun resetForTest9207() {
        recs.clear(); coins.clear(); coinOrder.clear(); graduatedCoins.clear()
        coinsNoted.set(0L); graduationsCredited.set(0L); rowsStamped.set(0L); rowsUnknown.set(0L)
        loaded = true; dirty = false; savedAtMs = Long.MAX_VALUE / 2
    }
}
