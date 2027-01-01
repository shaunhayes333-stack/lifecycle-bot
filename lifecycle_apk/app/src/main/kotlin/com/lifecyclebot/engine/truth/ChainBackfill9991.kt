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
    data class Leg9991(val mint: String, val sig: String, val atSec: Long, val tokens: Double, val sol: Double, val wallet: String = "")

    /** One position the wallet opened and closed. */
    data class Position9991(val mint: String, val firstBuySig: String, val buyAtSec: Long, val closeAtSec: Long, val spentSol: Double,
                            val gotSol: Double, val sales: Int, val wallet: String = "") {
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
        return Leg9991(mint, sig, tx.optLong("blockTime", 0L), tokens, sol, wallet)
    }

    /** Pure: the closed positions in [legs] (any order): a buy from nothing opens one, a holding at [CLOSED_SHARE_9991] of its most closes it. */
    internal fun positions9991(legs: List<Leg9991>): List<Position9991> {
        val out = ArrayList<Position9991>()
        for ((key, ls) in legs.groupBy { it.wallet to it.mint }) {   // V5.0.9992 — a position is one wallet's
            val mint = key.second
            var held = 0.0; var most = 0.0; var spent = 0.0; var got = 0.0; var sales = 0; var first: Leg9991? = null
            for (l in ls.sortedWith(compareBy<Leg9991> { it.atSec }.thenBy { if (it.tokens > 0.0) 0 else 1 })) {
                if (l.tokens > 0.0) {
                    if (first == null) { first = l; held = 0.0; most = 0.0; spent = 0.0; got = 0.0; sales = 0 }
                    held += l.tokens; most = maxOf(most, held); spent += -l.sol
                } else {
                    val f = first ?: continue
                    held += l.tokens; got += l.sol; sales++
                    if (held <= most * CLOSED_SHARE_9991) { out += Position9991(mint, f.sig, f.atSec, l.atSec, spent, got, sales, key.first); first = null }
                }
            }
        }
        return out.sortedBy { it.buyAtSec }
    }

    /** One curve trade as the fingerprint reads it. */
    data class Trade9991(val atSec: Long, val buy: Boolean, val sol: Double, val user: String, val price: Double)

    /** What [facts9991] read: the chart text (WinnerMemory9987's form) and the other facts; NaN = not read. */
    data class Facts9991(val chart: String, val ageMin: Double, val buyers60s: Double, val netSol60s: Double, val mcapUsd: Double = Double.NaN)

    /** Pure: the wave's window for a coin [ageMin] old at the buy (ChartDirection9607: 60 s, 10 min past its first hour). */
    internal fun flowSec9991(ageMin: Double): Long = if (ageMin.isFinite() && ageMin > 60.0) 600L else 60L

    /**
     * Pure: the fingerprint of a buy at [buyAtSec] from the curve's trades before it ([trades], any order). [birthSec] is the
     * curve's first trade when the read reached it (0 otherwise). A window the coin is younger than starts at its first trade.
     * [waveRead] says every trade of the wave's window was read; otherwise the wave stays unread.
     */
    internal fun facts9991(trades: List<Trade9991>, buyAtSec: Long, birthSec: Long, waveRead: Boolean = true,
                           highPrice: Double = Double.NaN, supplyWhole: Double = Double.NaN, solUsd: Double = Double.NaN): Facts9991 {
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
            // V5.0.9992 — its share of its own high: the buy's price over the highest price its read trades reached before it
            val high = maxOf(highPrice.takeIf { it.isFinite() } ?: 0.0, ts.maxOf { it.price })
            if (highPrice.isFinite()) append(" high=%.2f".format(java.util.Locale.US, (now / high).coerceAtMost(1.0)))
            if (waveRead) append(" wave9735=%db/%.2f/%.2fSOL".format(java.util.Locale.US, buys, bought, sold))
        }
        val minuteRead = waveRead || flow == 60L
        // V5.0.9992 — its market cap: the buy's price (SOL a token) x the mint's own supply x SOL's dollar price at that time
        val cap = if (supplyWhole.isFinite() && supplyWhole > 0.0 && solUsd.isFinite() && solUsd > 0.0) now * supplyWhole * solUsd else Double.NaN
        return Facts9991(chart, ageMin, if (minuteRead) last60.filter { it.buy }.map { it.user }.distinct().size.toDouble() else Double.NaN,
            if (minuteRead) last60.filter { it.buy }.sumOf { it.sol } - last60.filter { !it.buy }.sumOf { it.sol } else Double.NaN, cap)
    }

    // ── the read ──

    private val calls = AtomicLong(); private val txRead = AtomicLong(); private val legsFound = AtomicLong()
    private val positionsFound = AtomicLong(); private val printed = AtomicLong(); private val added = AtomicLong()
    private val journalAdded = AtomicLong(); private val oldWallets = AtomicLong()
    private const val HIGH_PAGES_9992 = 8
    private const val HIGH_TX_9992 = 40
    private const val HIGH_SPREAD_9992 = 30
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

    // ── V5.0.9992 (R412) — the phone's whole journal, the old bots' wallets, and each old buy's high and market cap ──
    //    Owner, 31 Dec 2026: "some of those trades are from old bots but we should be able to f8nd the trades from the value tokens etc".

    /** The coins the owner named in his list of past winners (1 Jan 2027), by the start of their address. */
    internal val OWNER_LIST_9992 = listOf("37un1jTQ", "nFjwR5Pz", "84CcPq", "sCbp5H", "BbGtqv", "2ivZ5tAG")

    /** One journal row (TradeHistoryStore) as the backfill reads it. */
    data class Journal9992(val side: String, val mode: String, val sol: Double, val priceUsd: Double, val ts: Long, val mint: String,
                           val positionId: String, val entryTsMs: Long, val entryCostSol: Double, val entryMcapUsd: Double,
                           val entryQty: Double, val pnlSol: Double, val pnlPct: Double, val sig: String, val reason: String)

    /** One closed position of the journal. */
    data class JournalPosition9992(val mint: String, val live: Boolean, val positionId: String, val buyAtMs: Long, val closedAtMs: Long,
                                   val netPct: Double, val exit: String, val buySig: String, val mcapUsd: Double, val ownerList: Boolean)

    /** Pure: SOL's dollar price a BUY row states (its token price x its tokens over its SOL); NaN otherwise. */
    internal fun solUsdOf9992(j: Journal9992): Double =
        if (j.side.uppercase().startsWith("BUY") && j.sol > 0.0 && j.priceUsd > 0.0 && j.entryQty > 0.0) j.priceUsd * j.entryQty / j.sol else Double.NaN

    /** Pure: SOL's dollar price from the journal BUY nearest [atMs], within a day; NaN without one. */
    internal fun solUsdNear9992(rows: List<Journal9992>, atMs: Long): Double =
        rows.filter { solUsdOf9992(it).isFinite() && kotlin.math.abs(it.ts - atMs) <= 86_400_000L }.minByOrNull { kotlin.math.abs(it.ts - atMs) }
            ?.let { solUsdOf9992(it) } ?: Double.NaN

    /** Pure: is [mint], or a BUY of [buySol] SOL on 20 Dec 2026 (Brisbane), one of the owner's named winners? */
    internal fun ownerList9992(mint: String, buySol: Double, buyAtMs: Long): Boolean =
        OWNER_LIST_9992.any { mint.startsWith(it) } ||
            (kotlin.math.abs(buySol - 0.027147) <= 0.000005 && buyAtMs in 1_798_207_200_000L until 1_798_293_600_000L)   // the 20 Dec EXPRESS trade

    /** Pure: the journal's closed positions: rows of one position id (or coin and entry time), at least one sale. */
    internal fun journalPositions9992(rows: List<Journal9992>): List<JournalPosition9992> {
        val out = ArrayList<JournalPosition9992>()
        for ((_, rs) in rows.filter { it.mint.isNotBlank() }.groupBy { it.positionId.ifBlank { "${it.mint}|${it.entryTsMs}" } }) {
            val sells = rs.filter { it.side.uppercase().contains("SELL") }.sortedBy { it.ts }
            if (sells.isEmpty()) continue
            val buy = rs.filter { it.side.uppercase().startsWith("BUY") }.minByOrNull { it.ts }
            val cost = (buy?.sol?.takeIf { it > 0.0 } ?: rs.map { it.entryCostSol }.firstOrNull { it > 0.0 }) ?: 0.0
            val pnl = sells.sumOf { if (it.pnlSol.isFinite()) it.pnlSol else 0.0 }
            val net = if (cost > 0.0) pnl / cost * 100.0 else sells.last().pnlPct
            val m = rs.first().mint
            val at = buy?.ts ?: rs.first().entryTsMs
            out += JournalPosition9992(m, rs.any { it.mode.equals("live", true) }, rs.first().positionId, at, sells.last().ts, net,
                sells.last().reason, buy?.sig.orEmpty(), rs.map { it.entryMcapUsd }.firstOrNull { it > 0.0 } ?: Double.NaN,
                ownerList9992(m, buy?.sol ?: 0.0, at))
        }
        return out.sortedBy { it.closedAtMs }
    }

    private fun journal9992(): List<Journal9992> = try {
        com.lifecyclebot.engine.TradeHistoryStore.getAllTradesFromDb().map {
            Journal9992(it.side, it.mode, it.sol, it.price, it.ts, it.mint, it.positionId, it.entryTsMs, it.entryCostSol, it.entryMcapUsd,
                it.entryQtyToken, it.pnlSol, it.pnlPct, it.sig, it.reason)
        }
    } catch (_: Throwable) { emptyList() }

    /** One wallet's transactions, each once, into the legs file; the last one read is kept per wallet. */
    private fun readWallet9992(d: File, state: JSONObject, wallet: String, sigs: List<Pair<String, Long>>, seen: MutableSet<String>) {
        val legsFile = File(d, LEGS_9991)
        val key = "readUpTo:$wallet"
        val readUpTo = state.optString(key, state.optString("readUpTo", "").takeIf { state.optString("wallet0") == wallet }.orEmpty())
        var skipping = readUpTo.isNotBlank() && sigs.any { it.first == readUpTo }
        for ((sig, _) in sigs.asReversed()) {   // oldest first, so a restart carries on after the last one read
            if (skipping) { if (sig == readUpTo) skipping = false; continue }
            if (!seen.add(sig)) continue
            val t = tx(sig) ?: continue
            txRead.incrementAndGet()
            val leg = legs9991(t, wallet, sig)
            val line = JSONObject().put("sig", sig).put("w", wallet)
            if (leg != null) { legsFound.incrementAndGet(); line.put("mint", leg.mint).put("at", leg.atSec).put("tokens", leg.tokens).put("sol", leg.sol) }
            try { legsFile.appendText(line.toString() + "\n") } catch (_: Throwable) {}
            state.put(key, sig); if (txRead.get() % 25L == 0L) save(d, state)
        }
        save(d, state)
    }

    /** The fee payer of [sig]: the wallet that signed it. */
    private fun payer9992(sig: String): String? = tx(sig)?.let { keysOf(it).firstOrNull() }

    private fun supply9992(mint: String): Double {
        val r = get("getTokenSupply", JSONArray().put(mint).put(JSONObject().put("commitment", "confirmed"))) as? JSONObject ?: return Double.NaN
        val v = r.optJSONObject("value") ?: return Double.NaN
        return v.optString("uiAmountString", "").toDoubleOrNull() ?: Double.NaN
    }

    private fun run9991(d: File, state: JSONObject) {
        val wallet = try { com.lifecyclebot.engine.WalletManager.getWallet()?.publicKeyB58 } catch (_: Throwable) { null }
        if (wallet.isNullOrBlank()) { stage = "NO_WALLET"; started.set(false); return }
        if (state.optInt("v", 0) < 9992) { state.remove("done"); state.remove("printed"); state.put("v", 9992); state.put("wallet0", wallet) }
        val journal = journal9992()
        // 0. every closed position of the phone's own journal, whatever build or wallet made it
        if (!state.optBoolean("journal9992", false)) {
            stage = "JOURNAL"
            for (j in journalPositions9992(journal)) {
                val c = WinnerMemory9987.Coin9987(j.mint, "", "", j.buyAtMs, WinnerMemory9987.print9987("", mcapUsd = j.mcapUsd), "",
                    if (!j.live) "PAPER" else if (j.ownerList) "JOURNAL+OWNER_LIST" else "JOURNAL_ALL", j.positionId, j.closedAtMs, j.netPct, exit = j.exit)
                if (WinnerMemory9987.addChain9991(c)) journalAdded.incrementAndGet()
            }
            state.put("journal9992", true); save(d, state)
        }
        // 1. every signature of the wallet, newest first; 2. each transaction once
        stage = "WALLET_SIGNATURES"
        val sigs = walletSigs9991(wallet, null, MAX_WALLET_PAGES_9991) ?: run { stage = "NO_NODE"; started.set(false); return }
        val legsFile = File(d, LEGS_9991)
        val seen = HashSet<String>()
        try { legsFile.takeIf { it.exists() }?.forEachLine { l -> try { seen += JSONObject(l).getString("sig") } catch (_: Throwable) {} } } catch (_: Throwable) {}
        stage = "WALLET_TRANSACTIONS"
        readWallet9992(d, state, wallet, sigs, seen)
        // 2b. the old bots' wallets: the signer of each journal LIVE buy the wallet's own history does not hold (one a day)
        stage = "OLD_WALLETS"
        val wallets = state.optJSONArray("wallets") ?: JSONArray().also { state.put("wallets", it) }
        val known = HashSet<String>().apply { add(wallet); for (i in 0 until wallets.length()) add(wallets.optString(i)) }
        if (!state.optBoolean("walletsFound9992", false)) {
            val mine = sigs.mapTo(HashSet()) { it.first }
            val askedDays = HashSet<Long>()
            for (j in journal.filter { it.mode.equals("live", true) && it.side.uppercase().startsWith("BUY") && it.sig.length > 60 && it.sig !in mine }.sortedBy { it.ts }) {
                if (!askedDays.add(j.ts / 86_400_000L)) continue
                val w = payer9992(j.sig) ?: continue
                if (known.add(w)) { wallets.put(w); oldWallets.incrementAndGet() }
            }
            state.put("walletsFound9992", true); save(d, state)
        }
        for (i in 0 until wallets.length()) {
            val w = wallets.optString(i).takeIf { it.isNotBlank() && it != wallet } ?: continue
            val ws = walletSigs9991(w, null, MAX_WALLET_PAGES_9991) ?: continue
            readWallet9992(d, state, w, ws, seen)
        }
        // 3. the positions, 4. each one's fingerprint from its curve's trades before the first buy
        stage = "POSITIONS"
        val legs = ArrayList<Leg9991>()
        try { legsFile.forEachLine { l -> try { val o = JSONObject(l); if (o.has("mint")) legs += Leg9991(o.getString("mint"), o.getString("sig"), o.getLong("at"), o.getDouble("tokens"), o.getDouble("sol"), o.optString("w", wallet)) } catch (_: Throwable) {} } } catch (_: Throwable) {}
        val positions = positions9991(legs)
        positionsFound.set(positions.size.toLong())
        stage = "FINGERPRINTS"
        val bySig = journal.filter { it.sig.isNotBlank() }.associateBy { it.sig }
        val done = state.optJSONObject("printed") ?: JSONObject().also { state.put("printed", it) }
        for (p in positions) {
            if (done.has(p.firstBuySig)) continue
            val j = bySig[p.firstBuySig]
            val solUsd = j?.let { solUsdOf9992(it) }?.takeIf { it.isFinite() } ?: solUsdNear9992(journal, p.buyAtSec * 1000L)
            val f = if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(p.mint)) try { print9991(p, solUsd) } catch (_: Throwable) { null } else null
            if (f != null && f.chart.length > "CHAIN".length) printed.incrementAndGet()
            val cap = j?.entryMcapUsd?.takeIf { it > 0.0 } ?: f?.mcapUsd ?: Double.NaN
            val src = (if (p.wallet.isBlank() || p.wallet == wallet) "CHAIN" else "CHAIN_OLD_WALLET_${p.wallet.take(6)}") +
                (if (ownerList9992(p.mint, p.spentSol, p.buyAtSec * 1000L)) "+OWNER_LIST" else "")
            val c = WinnerMemory9987.Coin9987(p.mint, "", "", p.buyAtSec * 1000L,
                WinnerMemory9987.print9987(f?.chart.orEmpty(), f?.ageMin ?: Double.NaN, f?.buyers60s ?: Double.NaN, f?.netSol60s ?: Double.NaN, mcapUsd = cap),
                f?.chart.orEmpty(), src, "CHAIN:${p.firstBuySig}", p.closeAtSec * 1000L, p.netPct, exit = "CHAIN_SALES_${p.sales}")
            if (WinnerMemory9987.addChain9991(c)) added.incrementAndGet()
            done.put(p.firstBuySig, true); save(d, state)
        }
        state.put("done", true); save(d, state); stage = "DONE"
    }

    /** The curve's trades just before the bot's first buy of [p], read from the signatures before that buy. */
    private fun print9991(p: Position9991, solUsd: Double = Double.NaN): Facts9991 {
        val curve = com.lifecyclebot.network.PumpRoute9118.curveOf9118(p.mint)
        val sigs = walletSigs9991(curve, p.firstBuySig, 1) ?: return Facts9991("", Double.NaN, Double.NaN, Double.NaN)
        // V5.0.9992 — back to the curve's birth (8 pages at most), for its age and its own high before the buy
        val older = if (sigs.size < PAGE_9991) emptyList() else walletSigs9991(curve, sigs.last().first, HIGH_PAGES_9992).orEmpty()
        val all = sigs + older
        val reached = sigs.size < PAGE_9991 || (older.isNotEmpty() && older.size % PAGE_9991 != 0)
        val birth = if (reached) all.minOfOrNull { it.second }?.takeIf { it > 0L } ?: 0L else 0L
        val flow = flowSec9991(if (birth > 0L) (p.buyAtSec - birth) / 60.0 else Double.NaN)
        val window = sigs.filter { p.buyAtSec - it.second in 0L..maxOf(WINDOW_S_9991, flow) }
        // every transaction of the wave's window, then the ones nearest the 60 s and 5 min marks, to [MAX_CURVE_TX_9991]
        val inFlow = window.filter { p.buyAtSec - it.second < flow }
        val waveRead = inFlow.size <= MAX_CURVE_TX_9991 - 4 && (reached || sigs.any { p.buyAtSec - it.second >= flow })
        val last = (if (waveRead) inFlow else window.filter { p.buyAtSec - it.second < 60L }).take(MAX_CURVE_TX_9991 - 4)
        val marks = listOf(60L, WINDOW_S_9991).mapNotNull { m -> window.filter { p.buyAtSec - it.second >= m }.minByOrNull { p.buyAtSec - it.second } }
        val oldest = if (reached) all.minByOrNull { it.second }?.let { listOf(it) }.orEmpty() else emptyList()
        val trades = ArrayList<Trade9991>()
        fun read(sig: String): Double {
            val t = tx(sig) ?: return Double.NaN
            var hi = Double.NaN
            for (ev in ChainGap9932.trades9932(p.mint, t, sig)) {
                val price = if (ev.virtualTokens > 0.0) ev.virtualSol / ev.virtualTokens else Double.NaN
                trades += Trade9991(ev.timestampSec, ev.isBuy, ev.sol, ev.user, price)
                if (price.isFinite() && !(price <= hi)) hi = price
            }
            return hi
        }
        for ((sig, _) in (last + marks + oldest).distinctBy { it.first }) read(sig)
        // its high before the window: every older transaction when there are few, else a spread and the stretch around their highest
        val before = all.filter { p.buyAtSec - it.second > maxOf(WINDOW_S_9991, flow) }.sortedBy { it.second }
        var highPrice = Double.NaN
        if (before.isNotEmpty()) {
            val pick = if (before.size <= HIGH_TX_9992) before.indices.toList()
                else (0 until HIGH_SPREAD_9992).map { it * (before.size - 1) / (HIGH_SPREAD_9992 - 1) }.distinct()
            val got = pick.map { it to read(before[it].first) }
            highPrice = got.mapNotNull { it.second.takeIf(Double::isFinite) }.maxOrNull() ?: Double.NaN
            if (before.size > HIGH_TX_9992) got.filter { it.second.isFinite() }.maxByOrNull { it.second }?.first?.let { top ->
                for (k in maxOf(0, top - 4)..minOf(before.size - 1, top + 4)) if (k !in pick) read(before[k].first).takeIf { it.isFinite() }?.let { highPrice = maxOf(highPrice, it) }
            }
        }
        if (!highPrice.isFinite() && reached) highPrice = 0.0   // nothing older than the window: the window holds its whole life
        val supply = supply9992(p.mint)
        // a walk that did not reach its birth has not seen the coin's whole life, so its high stays unread
        return facts9991(trades, p.buyAtSec, birth, waveRead, highPrice.takeIf { reached } ?: Double.NaN, supply, solUsd)
    }

    fun line9991(): String = "chainBackfill9991{stage=$stage calls=${calls.get()} tx=${txRead.get()} legs=${legsFound.get()} " +
        "positions=${positionsFound.get()} printed=${printed.get()} added=${added.get()} journal=${journalAdded.get()} oldWallets=${oldWallets.get()}}"
}
