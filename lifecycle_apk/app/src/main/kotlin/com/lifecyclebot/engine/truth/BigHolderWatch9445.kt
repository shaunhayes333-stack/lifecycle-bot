package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9445 §A_BIG_WALLET_IS_WATCHED_NOT_REFUSED — owner, 12 Dec 01:21: "look at the holder rule. if its a decent kol then who
 * cares. we just have to watch them selling off. open it up"; asked which wallets, 01:2x: "Any wallet but the creator".
 * Evidence shown before the choice: 23:35 report runnerSafety9081, nine of the ten largest safety-refused runners
 * TOP_HOLDER_CONCENTRATION; the 50 named wallets exempt since 9020 were seen 0 times this run; against: 9236 walk-forward
 * picks with one wallet >= 10 % n15 -23.7 % (no sell watch then). No backtest of this rule (the tape keeps no wallet history).
 *
 *  OPEN   PreTradeHardGate's single-wallet arms (the launch 10 % arm, the generic 5 % arm) judge the CREATOR's own holding when
 *         the launch tape knows the creator (LaunchFacts8840: creatorKnown, devHeldPct). Any other wallet over the line is
 *         allowed. Creator unknown, or no tape: the largest unnamed wallet, as before. The top-10 arm is unchanged.
 *  WATCH  Every held position whose coin has a tape fold arms at its first tick after entry: each wallet then holding
 *         [WATCH_MIN_PCT] % of supply or more (the bot's own wallet excepted), with its holding. When any of them has sold
 *         [SOLD_FRAC] of that holding, the position sells at once as a rug-class exit ([REASON_9445]: structural emergency,
 *         never held). Half the bag, as the named-wallet exit (BotService.smartMoneySellExit7745): a dump trips it on its own
 *         print, while a holder trimming a runner does not sell the bot's whole position. A fold that retires (the coin's
 *         hour, or a dead launch) ends the watch (counted).
 *  GRADE  A coin the old rule would have refused and the opened rule passed is noted; each live sale of such a coin is
 *         recorded, per coin (the sale's own return), and reported apart from every other trade.
 */
object BigHolderWatch9445 {
    private const val WATCH_MIN_PCT = 5.0
    private const val SOLD_FRAC = 0.50
    const val REASON_9445 = "RUG_RISK_BIG_HOLDER_SELLING_9445"
    /** The switch the owner's choice turned on; false restores the largest-wallet reading everywhere. */
    private const val OPEN_9445 = true

    /** Pure: the single wallet share the holder arms judge: the creator's holding when the tape knows the creator, else null. */
    internal fun creatorShare9445(creatorKnown: Boolean, devHeldPct: Double, open: Boolean = OPEN_9445): Double? =
        if (open && creatorKnown && devHeldPct.isFinite() && devHeldPct >= 0.0) devHeldPct else null

    /** Pure: has a wallet that held [entryTokens] sold [SOLD_FRAC] of it, now holding [nowTokens]? The fraction sold, or null. */
    internal fun soldFrac9445(entryTokens: Double, nowTokens: Double): Double? {
        if (!(entryTokens > 0.0) || !nowTokens.isFinite()) return null
        val f = (1.0 - nowTokens / entryTokens).coerceIn(0.0, 1.0)
        return if (f >= SOLD_FRAC) f else null
    }

    private class W(val entryMs: Long, val keys: LongArray, val held: DoubleArray)
    private val watches = ConcurrentHashMap<String, W>()
    private val armed = AtomicLong(); private val wallets = AtomicLong(); private val fired = AtomicLong(); private val lost = AtomicLong()

    /** BotService's held-position tick: the rug-class reason when a watched big wallet of [mint] is selling, else null. */
    fun check(mint: String, entryMs: Long, nowMs: Long): String? {
        if (mint.isBlank() || entryMs <= 0L) return null
        val w = watches[mint]
        if (w == null || w.entryMs != entryMs) { arm(mint, entryMs); return null }
        for (i in w.keys.indices) {
            val now: Double = LaunchFacts8840.heldTokens9445(mint, w.keys[i])
                ?: run { if (watches.remove(mint, w)) lost.incrementAndGet(); return null }
            val f = soldFrac9445(w.held[i], now) ?: continue
            fired.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BIG_HOLDER_SELLING_9445") } catch (_: Throwable) {}
            return "${REASON_9445}_SOLD${(f * 100.0).toInt()}PCT"
        }
        return null
    }

    private fun arm(mint: String, entryMs: Long) {
        val own = try { com.lifecyclebot.engine.WalletManager.currentPubkey().takeIf { it.isNotBlank() }?.let { LaunchFacts8840.walletKey8853(it) } } catch (_: Throwable) { null }
        val big: List<Pair<Long, Double>> = (LaunchFacts8840.bigHolders9445(mint, WATCH_MIN_PCT) ?: emptyList()).filter { p: Pair<Long, Double> -> p.first != own }
        watches[mint] = W(entryMs, LongArray(big.size) { big[it].first }, DoubleArray(big.size) { big[it].second })
        if (watches.size > 2_000) watches.keys.take(500).forEach { watches.remove(it) }
        armed.incrementAndGet(); wallets.addAndGet(big.size.toLong())
    }

    fun release(mint: String) { watches.remove(mint) }

    // ── GRADE ──
    private class Opened(val atMs: Long, val largestPct: Double, val creatorPct: Double)
    private val opened = object : LinkedHashMap<String, Opened>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Opened>?): Boolean = size > 2_000
    }
    private val sales = ArrayDeque<Triple<String, Double, Boolean>>()
    private var openedN = 0L

    /** PreTradeHardGate: [mint] passed only because its largest wallet ([largestPct]) is not its creator ([creatorPct]). */
    @Synchronized fun noteOpened(mint: String, largestPct: Double, creatorPct: Double, nowMs: Long) {
        if (opened.containsKey(mint)) return
        opened[mint] = Opened(nowMs, largestPct, creatorPct); openedN++
    }

    /** Executor's trade write: a live sale of [mint] at [pnlPct] % ([final] = the position's last sale). */
    @Synchronized fun noteSale(mint: String, entryMs: Long, pnlPct: Double, final: Boolean) {
        val o = opened[mint] ?: return
        if (entryMs > 0L && entryMs + 60_000L < o.atMs) return   // bought before the opening read
        if (!pnlPct.isFinite()) return
        sales.addLast(Triple(mint, pnlPct, final)); while (sales.size > 300) sales.removeFirst()
    }

    @Synchronized fun statusLine(): String {
        val fin = sales.filter { it.third }.map { it.second }
        val mu = if (fin.isEmpty()) Double.NaN else fin.average()
        val se = if (fin.size < 2) Double.NaN else kotlin.math.sqrt(fin.sumOf { (it - mu) * (it - mu) } / (fin.size - 1) / fin.size)
        fun f(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"
        val last = sales.toList().takeLast(8).joinToString(",") { "${it.first.take(6)}${f(it.second)}%${if (it.third) "" else "(part)"}" }
        return "bigHolder9445[open=$OPEN_9445 coinsOpened=$openedN watchesArmed=${armed.get()} walletsWatched=${wallets.get()} " +
            "sellingExits=${fired.get()} watchLost=${lost.get()} openedCoinsSold{n=${fin.size} mean=${f(mu)}±${f(se)} last=[${last.ifBlank { "-" }}]} " +
            "rule=any wallet but the creator may hold over the line; each wallet at ${WATCH_MIN_PCT.toInt()}%+ at entry is watched, " +
            "${(SOLD_FRAC * 100).toInt()}% of its bag sold = out at once]"
    }

    @Synchronized internal fun resetForTest() { watches.clear(); opened.clear(); sales.clear(); openedN = 0; armed.set(0); wallets.set(0); fired.set(0); lost.set(0) }
}
