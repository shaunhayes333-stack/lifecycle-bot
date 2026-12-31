package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9991 §EVERY_TRADE_FROM_THE_CHAIN (R411) — owner, 31 Dec 2026: "bro every winner the bot ever made needs to go in the l8st";
 * "we have the sol rpc connection we can check the historical trades surely".
 *
 * The phone's own journal keeps a week, and the saved reports start on 14 Dec, so winners such as 84CcPq, 37un1jTQ, BENDSWAP and
 * the 20 Dec EXPRESS trade are in neither. The chain has them all: every buy and sale the bot's wallet ever made is in the wallet's
 * own transaction history. Once per install, off the trading path, on one MIN_PRIORITY thread and the free public nodes only (no
 * Helius credit; ChainGap9932.keyless9932, one call every [PACE_MS_9991] ms), this reads:
 *  1. the wallet's signatures back to its first ([walletSigs9991]);
 *  2. each successful transaction once: the wallet's SOL change (wrapped SOL included, the fee included) and its change in each
 *     coin ([legs9991]); a transaction that moved two coins is left out;
 *  3. the coin's positions from those legs ([positions9991]): opened by a buy from zero, closed once the holding falls to 1 % of
 *     its most; its return is what came back over what went in;
 *  4. for each closed pump.fun position, the curve's own trades in the five minutes before the bot's first buy (the signatures just
 *     before that buy, so nothing is walked from today back), its fingerprint from them ([facts9991]): the 60 s and 5 min move,
 *     the 60 s wave (or the 10 min wave past the first hour), distinct buyers and net SOL in the last 60 s, and its age when its
 *     birth was reached. Nothing is estimated: what was not read stays unread (its share of its own high, its market cap).
 * Each position goes into the winner memory (WinnerMemory9987.addChain9991) marked CHAIN, or gives a row that had no fingerprint
 * its chart read. Progress is kept in [STATE_9991], so a restart carries on where it stopped.
 */
object ChainBackfill9991 {
    private const val STATE_9991 = "winner_memory_9991_chain.json"
    private const val LEGS_9991 = "winner_memory_9991_legs.jsonl"
    internal const val PACE_MS_9991 = 450L
    private const val START_DELAY_MS_9991 = 120_000L
    private const val PAGE_9991 = 1000
    private const val MAX_WALLET_PAGES_9991 = 40
    private const val MAX_CURVE_TX_9991 = 120
    internal const val WINDOW_S_9991 = 300L
    internal const val CLOSED_SHARE_9991 = 0.01
    private const val WSOL_9991 = "So11111111111111111111111111111111111111112"

    /** One transaction's change for the wallet in one coin: tokens in (+) or out (-), SOL in (+) or out (-), fee included. */
    data class Leg9991(val mint: String, val sig: String, val atSec: Long, val tokens: Double, val sol: Double)

    /** One position the wallet opened and closed. */
    data class Position9991(val mint: String, val firstBuySig: String, val buyAtSec: Long, val closeAtSec: Long, val spentSol: Double,
                            val gotSol: Double, val sales: Int) {
        val netPct: Double get() = if (spentSol > 0.0) (gotSol - spentSol) / spentSol * 100.0 else Double.NaN
    }

    // ── pure ──

    private fun keysOf(tx: JSONObject): List<String> {
        val msg = tx.optJSONObject("transaction")?.optJSONObject("message") ?: return emptyList()
        val keys = msg.optJSONArray("accountKeys") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until keys.length()) out += (keys.optJSONObject(i)?.optString("pubkey") ?: keys.optString(i))
        tx.optJSONObject("meta")?.optJSONObject("loadedAddresses")?.let { la ->
            for (k in listOf("writable", "readonly")) la.optJSONArray(k)?.let { a -> for (i in 0 until a.length()) out += a.optString(i) }
        }
        return out
    }

    private fun tokenSums(arr: JSONArray?, wallet: String): Map<String, Double> {
        val out = HashMap<String, Double>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            if (b.optString("owner") != wallet) continue
            val ui = b.optJSONObject("uiTokenAmount") ?: continue
            val amt = ui.optString("uiAmountString", "").toDoubleOrNull() ?: ui.optDouble("uiAmount", Double.NaN)
            if (amt.isFinite()) out.merge(b.optString("mint"), amt, Double::plus)
        }
        return out
    }

    /** Pure: the wallet's leg in one confirmed transaction (json encoding), or null when it moved no coin or more than one. */
    internal fun legs9991(tx: JSONObject, wallet: String, sig: String): Leg9991? {
        val meta = tx.optJSONObject("meta") ?: return null
        if (meta.has("err") && !meta.isNull("err")) return null
        val i = keysOf(tx).indexOf(wallet)
        if (i < 0) return null
        val pre = meta.optJSONArray("preBalances"); val post = meta.optJSONArray("postBalances")
        if (pre == null || post == null || i >= pre.length() || i >= post.length()) return null
        var sol = (post.optLong(i) - pre.optLong(i)) / 1e9
        val a = tokenSums(meta.optJSONArray("preTokenBalances"), wallet); val b = tokenSums(meta.optJSONArray("postTokenBalances"), wallet)
        val moved = (a.keys + b.keys).associateWith { (b[it] ?: 0.0) - (a[it] ?: 0.0) }.filterValues { kotlin.math.abs(it) > 0.0 }
        moved[WSOL_9991]?.let { sol += it }
        val coins = moved.filterKeys { it != WSOL_9991 }
        if (coins.size != 1) return null
        val (mint, tokens) = coins.entries.first()
        if ((tokens > 0.0) == (sol > 0.0)) return null   // a buy spends SOL, a sale brings it in; anything else is not a trade
        return Leg9991(mint, sig, tx.optLong("blockTime", 0L), tokens, sol)
    }

    /** Pure: the closed positions in [legs] (any order): a buy from nothing opens one, a holding at [CLOSED_SHARE_9991] of its most closes it. */
    internal fun positions9991(legs: List<Leg9991>): List<Position9991> {
        val out = ArrayList<Position9991>()
        for ((mint, ls) in legs.groupBy { it.mint }) {
            var held = 0.0; var most = 0.0; var spent = 0.0; var got = 0.0; var sales = 0; var first: Leg9991? = null
            for (l in ls.sortedWith(compareBy<Leg9991> { it.atSec }.thenBy { if (it.tokens > 0.0) 0 else 1 })) {
                if (l.tokens > 0.0) {
                    if (first == null) { first = l; held = 0.0; most = 0.0; spent = 0.0; got = 0.0; sales = 0 }
                    held += l.tokens; most = maxOf(most, held); spent += -l.sol
                } else {
                    val f = first ?: continue
                    held += l.tokens; got += l.sol; sales++
                    if (held <= most * CLOSED_SHARE_9991) { out += Position9991(mint, f.sig, f.atSec, l.atSec, spent, got, sales); first = null }
                }
            }
        }
        return out.sortedBy { it.buyAtSec }
    }

    /** One curve trade as the fingerprint reads it. */
    data class Trade9991(val atSec: Long, val buy: Boolean, val sol: Double, val user: String, val price: Double)

    /** What [facts9991] read: the chart text (WinnerMemory9987's form) and the other facts; NaN = not read. */
    data class Facts9991(val chart: String, val ageMin: Double, val buyers60s: Double, val netSol60s: Double)

    /** Pure: the wave's window for a coin [ageMin] old at the buy (ChartDirection9607: 60 s, 10 min past its first hour). */
    internal fun flowSec9991(ageMin: Double): Long = if (ageMin.isFinite() && ageMin > 60.0) 600L else 60L

    /**
     * Pure: the fingerprint of a buy at [buyAtSec] from the curve's trades before it ([trades], any order). [birthSec] is the
     * curve's first trade when the read reached it (0 otherwise). A window the coin is younger than starts at its first trade.
     * [waveRead] says every trade of the wave's window was read; otherwise the wave stays unread.
     */
    internal fun facts9991(trades: List<Trade9991>, buyAtSec: Long, birthSec: Long, waveRead: Boolean = true): Facts9991 {
        val ts = trades.filter { it.atSec <= buyAtSec && it.price.isFinite() && it.price > 0.0 }.sortedBy { it.atSec }
        if (ts.isEmpty()) return Facts9991("", Double.NaN, Double.NaN, Double.NaN)
        val now = ts.last().price
        fun at(sec: Long): Double = ts.lastOrNull { it.atSec <= buyAtSec - sec }?.price
            ?: (if (birthSec > 0L && buyAtSec - birthSec < sec) ts.first().price else Double.NaN)
        val p60 = at(60L); val p5m = at(WINDOW_S_9991)
        val ageMin = if (birthSec > 0L) (buyAtSec - birthSec) / 60.0 else Double.NaN
        val flow = flowSec9991(ageMin)
        val wave = ts.filter { buyAtSec - it.atSec < flow }
        val last60 = ts.filter { buyAtSec - it.atSec < 60L }
        val buys = wave.count { it.buy }; val bought = wave.filter { it.buy }.sumOf { it.sol }; val sold = wave.filter { !it.buy }.sumOf { it.sol }
        val chart = buildString {
            append("CHAIN")
            if (p60.isFinite()) append(" 60s=%+.1f%%".format(java.util.Locale.US, (now / p60 - 1.0) * 100.0))
            if (p5m.isFinite()) append(" 5m=%+.1f%%".format(java.util.Locale.US, (now / p5m - 1.0) * 100.0))
            if (waveRead) append(" wave9735=%db/%.2f/%.2fSOL".format(java.util.Locale.US, buys, bought, sold))
        }
        val minuteRead = waveRead || flow == 60L
        return Facts9991(chart, ageMin, if (minuteRead) last60.filter { it.buy }.map { it.user }.distinct().size.toDouble() else Double.NaN,
            if (minuteRead) last60.filter { it.buy }.sumOf { it.sol } - last60.filter { !it.buy }.sumOf { it.sol } else Double.NaN)
    }

    // ── the read ──

    private val calls = AtomicLong(); private val txRead = AtomicLong(); private val legsFound = AtomicLong()
    private val positionsFound = AtomicLong(); private val printed = AtomicLong(); private val added = AtomicLong()
    @Volatile private var stage = "IDLE"
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun dir(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir } catch (_: Throwable) { null }

    /** Called once the winner memory has loaded: the read starts [START_DELAY_MS_9991] later, once per app run, until it is done. */
    fun start9991() {
        if (!started.compareAndSet(false, true)) return
        val d = dir() ?: return
        val state = try { JSONObject(File(d, STATE_9991).takeIf { it.exists() }?.readText() ?: "{}") } catch (_: Throwable) { JSONObject() }
        if (state.optBoolean("done", false)) { stage = "DONE"; return }
        Thread({
            try { Thread.sleep(START_DELAY_MS_9991); run9991(d, state) } catch (_: Throwable) { stage = "FAILED" }
        }, "chainbackfill9991").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private var last = 0L
    private fun get(method: String, params: JSONArray): Any? {
        val wait = PACE_MS_9991 - (System.currentTimeMillis() - last)
        if (wait > 0L) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
        last = System.currentTimeMillis(); calls.incrementAndGet()
        return ChainGap9932.keyless9932(method, params)
    }

    private fun tx(sig: String): JSONObject? = get("getTransaction", JSONArray().put(sig).put(JSONObject().put("encoding", "json")
        .put("commitment", "confirmed").put("maxSupportedTransactionVersion", com.lifecyclebot.network.ChainLaunchFeed8179.MARKET_TX_VERSION_9101))) as? JSONObject

    /** The address's successful signatures before [before] (newest first), [pages] pages at most; null when the first page failed. */
    internal fun walletSigs9991(address: String, before: String?, pages: Int, limit: Int = PAGE_9991): List<Pair<String, Long>>? {
        val out = ArrayList<Pair<String, Long>>()
        var cursor = before
        for (p in 0 until pages) {
            val opts = JSONObject().put("limit", limit).put("commitment", "confirmed")
            if (cursor != null) opts.put("before", cursor)
            val page = get("getSignaturesForAddress", JSONArray().put(address).put(opts)) as? JSONArray ?: return if (p == 0) null else out
            for (i in 0 until page.length()) {
                val r = page.optJSONObject(i) ?: continue
                if (r.has("err") && !r.isNull("err")) continue
                r.optString("signature").takeIf { it.isNotBlank() }?.let { out += it to r.optLong("blockTime", 0L) }
            }
            if (page.length() < limit) break
            cursor = page.optJSONObject(page.length() - 1)?.optString("signature") ?: break
        }
        return out
    }

    private fun save(d: File, state: JSONObject) { try { File(d, STATE_9991).writeText(state.toString()) } catch (_: Throwable) {} }

    private fun run9991(d: File, state: JSONObject) {
        val wallet = try { com.lifecyclebot.engine.WalletManager.getWallet()?.publicKeyB58 } catch (_: Throwable) { null }
        if (wallet.isNullOrBlank()) { stage = "NO_WALLET"; started.set(false); return }
        // 1. every signature of the wallet, newest first, kept with the position read reached
        stage = "WALLET_SIGNATURES"
        val sigs = walletSigs9991(wallet, null, MAX_WALLET_PAGES_9991) ?: run { stage = "NO_NODE"; started.set(false); return }
        // 2. each transaction once
        stage = "WALLET_TRANSACTIONS"
        val legsFile = File(d, LEGS_9991)
        val seen = HashSet<String>()
        try { legsFile.takeIf { it.exists() }?.forEachLine { l -> try { seen += JSONObject(l).getString("sig") } catch (_: Throwable) {} } } catch (_: Throwable) {}
        val readUpTo = state.optString("readUpTo", "")
        var skipping = readUpTo.isNotBlank() && sigs.any { it.first == readUpTo }
        for ((sig, _) in sigs.asReversed()) {   // oldest first, so a restart carries on after the last one read
            if (skipping) { if (sig == readUpTo) skipping = false; continue }
            if (sig in seen) continue
            val t = tx(sig) ?: continue
            txRead.incrementAndGet()
            val leg = legs9991(t, wallet, sig)
            val line = JSONObject().put("sig", sig)
            if (leg != null) { legsFound.incrementAndGet(); line.put("mint", leg.mint).put("at", leg.atSec).put("tokens", leg.tokens).put("sol", leg.sol) }
            try { legsFile.appendText(line.toString() + "\n") } catch (_: Throwable) {}
            state.put("readUpTo", sig); if (txRead.get() % 25L == 0L) save(d, state)
        }
        save(d, state)
        // 3. the positions, 4. each one's fingerprint from its curve's trades before the first buy
        stage = "POSITIONS"
        val legs = ArrayList<Leg9991>()
        try { legsFile.forEachLine { l -> try { val o = JSONObject(l); if (o.has("mint")) legs += Leg9991(o.getString("mint"), o.getString("sig"), o.getLong("at"), o.getDouble("tokens"), o.getDouble("sol")) } catch (_: Throwable) {} } } catch (_: Throwable) {}
        val positions = positions9991(legs)
        positionsFound.set(positions.size.toLong())
        stage = "FINGERPRINTS"
        val done = state.optJSONObject("printed") ?: JSONObject().also { state.put("printed", it) }
        for (p in positions) {
            if (done.has(p.firstBuySig)) continue
            val f = if (p.mint.endsWith("pump")) try { print9991(p) } catch (_: Throwable) { null } else null
            if (f != null && f.chart.length > "CHAIN".length) printed.incrementAndGet()
            val c = WinnerMemory9987.Coin9987(p.mint, "", "", p.buyAtSec * 1000L,
                WinnerMemory9987.print9987(f?.chart.orEmpty(), f?.ageMin ?: Double.NaN, f?.buyers60s ?: Double.NaN, f?.netSol60s ?: Double.NaN),
                f?.chart.orEmpty(), "CHAIN", "CHAIN:${p.firstBuySig}", p.closeAtSec * 1000L, p.netPct, exit = "CHAIN_SALES_${p.sales}")
            if (WinnerMemory9987.addChain9991(c)) added.incrementAndGet()
            done.put(p.firstBuySig, true); save(d, state)
        }
        state.put("done", true); save(d, state); stage = "DONE"
    }

    /** The curve's trades just before the bot's first buy of [p], read from the signatures before that buy. */
    private fun print9991(p: Position9991): Facts9991 {
        val curve = com.lifecyclebot.network.PumpRoute9118.curveOf9118(p.mint)
        val sigs = walletSigs9991(curve, p.firstBuySig, 1) ?: return Facts9991("", Double.NaN, Double.NaN, Double.NaN)
        val reached = sigs.size < PAGE_9991
        val birth = if (reached) sigs.minOfOrNull { it.second }?.takeIf { it > 0L } ?: 0L else 0L
        val flow = flowSec9991(if (birth > 0L) (p.buyAtSec - birth) / 60.0 else Double.NaN)
        val window = sigs.filter { p.buyAtSec - it.second in 0L..maxOf(WINDOW_S_9991, flow) }
        // every transaction of the wave's window, then the ones nearest the 60 s and 5 min marks, to [MAX_CURVE_TX_9991]
        val inFlow = window.filter { p.buyAtSec - it.second < flow }
        val waveRead = inFlow.size <= MAX_CURVE_TX_9991 - 4 && (reached || sigs.any { p.buyAtSec - it.second >= flow })
        val last = (if (waveRead) inFlow else window.filter { p.buyAtSec - it.second < 60L }).take(MAX_CURVE_TX_9991 - 4)
        val marks = listOf(60L, WINDOW_S_9991).mapNotNull { m -> window.filter { p.buyAtSec - it.second >= m }.minByOrNull { p.buyAtSec - it.second } }
        val oldest = if (reached) sigs.minByOrNull { it.second }?.let { listOf(it) }.orEmpty() else emptyList()
        val trades = ArrayList<Trade9991>()
        for ((sig, _) in (last + marks + oldest).distinctBy { it.first }) {
            val t = tx(sig) ?: continue
            for (ev in ChainGap9932.trades9932(p.mint, t, sig)) {
                val price = if (ev.virtualTokens > 0.0) ev.virtualSol / ev.virtualTokens else Double.NaN
                trades += Trade9991(ev.timestampSec, ev.isBuy, ev.sol, ev.user, price)
            }
        }
        return facts9991(trades, p.buyAtSec, birth, waveRead)
    }

    fun line9991(): String = "chainBackfill9991{stage=$stage calls=${calls.get()} tx=${txRead.get()} legs=${legsFound.get()} " +
        "positions=${positionsFound.get()} printed=${printed.get()} added=${added.get()}}"
}
