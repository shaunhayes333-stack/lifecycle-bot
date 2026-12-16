package com.lifecyclebot.engine

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.network.SharedHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7277 §THE ONLY EDGE THAT PRINTS IS KNOWING WHO BUYS FIRST.
 *
 * Operator: "go into full blown crypto degeneracy trader mindset. what's
 * missing to turn it into a money printer?" — and then: "I want 1 done now."
 *
 * Item 1 was the absence of a proprietary edge source: every entry came from
 * public scanners with the same information every other bot has, late. The
 * copy machinery existed — CopyTradeEngine (wallet list, swap-to-signal),
 * InsiderCopyEngine (signal-to-watchlist), HeliusEnhancedWS (push on tracked
 * wallets) — and its wallet list was seeded from a public leaderboard when
 * pump.fun's frontend answered, which on 5.0.7274 was 36% of the time. The
 * COPY lane had zero trades.
 *
 * This object grows the list from the one thing the bot has that a
 * leaderboard does not: the runners it has personally watched go 3x, 5x,
 * 10x. For each such mint it walks the earliest buyers on chain (Helius
 * signatures back to genesis, parsed swaps for the first block of buys) and
 * counts wallets. A wallet that was early on two or more independent
 * runners is not luck at these sample sizes; it is promoted into the copy
 * list and the Helius push subscription, and its buys arrive here 200–500 ms
 * after they land. Everything it triggers still goes through V3, FDG, the
 * mark gates and the sizing stack — this is a source, not a bypass.
 *
 * Doctrine: additive, fail-soft, never on the hot path. One cycle every
 * fifteen minutes, at most three runners mined per cycle, all on IO.
 *
 * V5.0.9573 §THE_MINER_READS_THE_FIRST_BUYERS_NOT_THE_6000TH — owner, 14 Dec: "Start all four" (the early buyer tracker)
 * and "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed
 * over". What this object did until 9573, read in its own code:
 *  - "Helius signatures back to genesis" paged with HeliusCadence8361.signatures8361, which drops failed transactions from
 *    each page, and stopped at the first page shorter than 1,000. A pump.fun page nearly always holds a failed
 *    transaction, so the paging stopped on the first page: the "earliest buyers" were the oldest 40 successful
 *    transactions among the coin's NEWEST 1,000. Where no page held a failure it stopped after six pages and took the
 *    transactions about 6,000 back from now;
 *  - a failed signature read or a failed parse marked the runner mined with no buyers, for good;
 *  - it paid about 106 credits a runner for a read the phone holds: LaunchHour8628 keeps every witnessed print with its
 *    trader wallet for 48 hours;
 *  - the creator and the first-seconds snipers counted as early buyers;
 *  - `mined_runners` was saved as an arbitrary 500 of an unordered set, so past 500 a restart forgot which runners were
 *    mined and paid for them again (four reports on 14 Dec: minedRunners=500, 501, 501, 500);
 *  - `walletHits` kept a wallet's runner mints and nothing else: no time, no coin it bought that did not run.
 * Replaced here, in full:
 *  - a runner this phone witnessed from birth is read from the phone's own record (EarlyBuyers9573.observedFromTape9573):
 *    its true first buyers, less the first three seconds, the creator and this bot, at no cost;
 *  - the chain read is kept for a runner the phone did not witness. It pages on the raw rows (failed ones keep their
 *    place, HeliusCadence8361.signaturesTimed8541), so it knows when it reached the coin's first transactions and when it
 *    did not ([Earliest9573.tooDeep]: no wallets, no parse paid for). It parses the creating transaction and the first
 *    buys after the snipe seconds. A read that failed is tried again another cycle instead of being marked mined;
 *  - the mined list is ordered and kept whole up to [MINED_KEEP_9573];
 *  - the hit map is EarlyBuyerBook9573 (hits with their time and source, and every coin a hit wallet bought afterwards).
 *    The roughly 7,500 wallets the old read stored are no longer read: which of them came from the wrong transactions cannot be
 *    told. Wallets it already promoted stay on the copy list under their own copy record.
 * The promotion rule is unchanged: a wallet early on two runners the bot itself observed joins the copy list.
 */
object SmartMoneyDiscovery7277 {
    private const val TAG = "SmartMoney7277"
    private const val PREFS = "smart_money_7277"
    private const val CYCLE_MS = 15L * 60_000L
    private const val FIRST_DELAY_MS = 90_000L
    private const val RUNNER_MIN_PEAK_PCT = 200.0
    private const val RUNNER_MIN_CLOSED_PNL_PCT = 150.0
    private const val MAX_RUNNERS_PER_CYCLE = 3
    private const val EARLY_BUYERS_PER_RUNNER = 40
    private const val SIGNATURE_PAGES_MAX = 6
    private const val PROMOTE_AT_RUNNER_HITS = 2
    private const val MAX_TRACKED_WALLETS = 40
    private const val MINED_KEEP_9573 = 3_000
    private const val MAX_PHONE_READS_9573 = 20
    /** V5.0.9573 — the chain read's first buys inside this many seconds of the coin's first transaction are snipes, not early buyers. */
    private const val SNIPE_S_9573 = 3L

    private val started = AtomicBoolean(false)
    private var job: Job? = null
    private var prefs: SharedPreferences? = null
    private val minedRunners = ConcurrentHashMap.newKeySet<String>()
    // V5.0.9573 — the order runners were mined in, so the saved list is the newest [MINED_KEEP_9573] and not an arbitrary 500
    private val minedOrder9573 = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val minedTape9573 = AtomicLong(0L); private val minedChain9573 = AtomicLong(0L); private val tooDeep9573 = AtomicLong(0L)
    @Volatile private var lastMined9573 = "-"
    private val notOnPhone9573 = ConcurrentHashMap.newKeySet<String>()   // runners this phone did not witness from birth (this process)
    private val failedRead9573 = ConcurrentHashMap.newKeySet<String>()   // runners whose chain read failed (this process): tried again, after the others
    private val readFailed9573 = AtomicLong(0L)
    private val cycles = AtomicLong(0L)
    // V5.0.8361 — runner mining (Helius Enhanced parse) runs once a day with the alpha rebuild, not every 15 minutes.
    @Volatile private var lastMineMs8361 = 0L
    private val promoted = AtomicLong(0L)
    private val scanSkipped8462 = AtomicLong(0L)

    private val http by lazy {
        SharedHttpClient.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    fun start(
        ctx: Context,
        scope: CoroutineScope,
        heliusKey: () -> String,
        copyEngine: () -> CopyTradeEngine?,
        onWatchlistChanged: (List<String>) -> Unit,
    ) {
        if (!started.compareAndSet(false, true)) return
        prefs = OffloadedPrefs8501.of(ctx.applicationContext, PREFS)   // V5.0.9462 — off the heap
        load()
        // V5.0.7962 — expert wallets (OWNER, top traders, the wallets promoted here): their real
        // trade histories, built on device on the same Helius key and credit share, teach charts,
        // entry cells and exits. Its own IO loop, never on the hot path.
        try { ExpertWallets7962.start7962(scope, heliusKey, copyEngine, onWatchlistChanged) } catch (_: Throwable) {}
        // V5.0.7968 — pump.fun Callouts: proven callers' fresh calls -> intake + EXPERT_ENTRY; their wallets -> experts.
        try { PumpCallouts7968.start7968(scope) } catch (_: Throwable) {}
        // V5.0.7973 — pump.fun livestreams + King of the Hill (keyless), graduation / copycat facts.
        try { com.lifecyclebot.engine.market.MemeMeta7973.start7973(scope) } catch (_: Throwable) {}
        job = scope.launch(Dispatchers.IO) {
            delay(FIRST_DELAY_MS)
            while (isActive) {
                try { runCycle(heliusKey(), copyEngine(), onWatchlistChanged) } catch (t: Throwable) {
                    ErrorLogger.debug(TAG, "cycle error: ${t.message?.take(120)}")
                }
                delay(CYCLE_MS)
            }
        }
    }

    fun statusLine(): String =
        "SmartMoney7277: cycles=${cycles.get()} minedRunners=${minedRunners.size} mined9573{fromPhoneRecord=${minedTape9573.get()} fromChain=${minedChain9573.get()} " +
            "startNotReached=${tooDeep9573.get()} readFailedRetryLater=${readFailed9573.get()} last=$lastMined9573} promoted=${promoted.get()} " +
            "scan8462=${if (com.lifecyclebot.data.ConfigStore.smartMoneyScan8462) "ON" else "OFF"} scanSkipped8462=${scanSkipped8462.get()} " +
            com.lifecyclebot.engine.truth.ObservedRunners8707.statusLine8707()

    private fun runCycle(key: String, engine: CopyTradeEngine?, onWatchlistChanged: (List<String>) -> Unit) {
        cycles.incrementAndGet()
        // 1. Public leaderboard seed, when it answers. Cheap, and it was the
        //    only source before this object existed.
        try {
            val added = engine?.autoDiscoverTopWallets() ?: 0
            if (added > 0) {
                PipelineHealthCollector.labelInc("SMART_MONEY_LEADERBOARD_SEEDED_7277")
                // V5.0.8713 — the board's wallets go onto the push subscription now, not at the next runner promotion.
                pushWatchlist8713(engine, onWatchlistChanged)
            }
        } catch (_: Throwable) {}

        // V5.0.8601 §THE_SELF_DISCOVERY_IS_THE_EDGE_NOT_THE_EXPENSIVE_SCAN — the 8462 toggle ("kill the smart money scan")
        // was meant to stop the ~4872 cr/h Helius history alpha scan (ExpertWallets7962.fetchHistories), but it also gated
        // THIS runner-mining self-discovery off — the one proprietary edge: the early buyers of the bot's OWN observed
        // 3x/5x/10x runners, promoted to expert wallets that feed EXPERT_ENTRY. With it off, the only net-positive signal
        // (copy / smart money) went dark — dump 175343: alpha list=0/25 rebuiltAgo=never buysSeen=0 copyFed=0, and
        // EXPERT_ENTRY fired on 1 of 18,735 edge rows. This mining is cheap and already credit-paced
        // (HeliusCreditEconomy7881.admit, SIGNATURE_PAGES_MAX+100 cr/runner, <=3 runners/cycle, once a day via
        // alphaRebuildDue8361 = <=~300 cr/day), so it runs regardless of the toggle. Only the expensive external history
        // scan (ExpertWallets7962 / HeliusCadence8361 alpha) stays behind smartMoneyScan8462. scanSkipped8462 keeps its
        // meaning — cycles the expensive external scan was off — but no longer short-circuits the self-discovery.
        if (!com.lifecyclebot.data.ConfigStore.smartMoneyScan8462) scanSkipped8462.incrementAndGet()
        // 2. Runners the bot itself observed. superseded by V5.0.8707 — 8361 mined once a day, three runners at most, from the
        // bot's own closed trades: with no live winner there was never a runner, and three a day cannot find a wallet that is
        // early twice. Every cycle now mines up to MAX_RUNNERS_PER_CYCLE of the runners the forward labeler watched
        // (ObservedRunners8707), each one admitted by the Helius credit economy below (~106 credits a runner).
        val now8361 = System.currentTimeMillis()
        lastMineMs8361 = now8361
        try { prefs?.edit()?.putLong("last_mine_8361", now8361)?.apply() } catch (_: Throwable) {}
        // superseded by V5.0.9573 — the cycle took the first three unmined runners and returned when the Helius key was unusable,
        // so nothing was mined without a key and three unreadable runners held the queue. Every unmined runner is offered to
        // the phone's own record first (free, up to MAX_PHONE_READS_9573 a cycle); the paid chain read keeps its three a cycle.
        val runners = observedRunners().filter { it !in minedRunners }.sortedBy { it in failedRead9573 }
        val keyUsable = key.isNotBlank() && KeyValidator.isUsableEnhancedHeliusKey(key)
        var phoneReads = 0; var chainReads = 0; var mined = 0
        for (mint in runners) {
            if (phoneReads >= MAX_PHONE_READS_9573 && chainReads >= MAX_RUNNERS_PER_CYCLE) break
            // a runner this phone witnessed from birth is read from the phone's own record: its true first buyers, free
            val tape = if (phoneReads >= MAX_PHONE_READS_9573 || mint in notOnPhone9573) null else {
                phoneReads++
                try { com.lifecyclebot.engine.truth.EarlyBuyers9573.observedFromTape9573(mint, EARLY_BUYERS_PER_RUNNER) } catch (_: Throwable) { null }
                    .also { if (it == null && notOnPhone9573.size < 5_000) notOnPhone9573.add(mint) }
            }
            val buyers: List<String>
            if (tape != null) {
                buyers = tape; minedTape9573.incrementAndGet()
            } else {
                if (chainReads >= MAX_RUNNERS_PER_CYCLE) continue
                if (!keyUsable) { PipelineHealthCollector.labelInc("SMART_MONEY_RUNNERS_UNMINED_NO_HELIUS_7277"); chainReads = MAX_RUNNERS_PER_CYCLE; continue }
                // V5.0.7881 — up to 6 signature pages + one 100-credit parse per runner.
                if (!com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.admit(
                        com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Consumer.SMART_MONEY_DISCOVERY,
                        SIGNATURE_PAGES_MAX + 100.0)) { chainReads = MAX_RUNNERS_PER_CYCLE; continue }
                chainReads++
                val found = try { earliestBuyers(key, mint) } catch (t: Throwable) { Earliest9573(emptyList(), tooDeep = false, parsed = false, failed = true) }
                if (found.parsed) HeliusCadence8361.noteAlphaCredits8361(100L)   // the Enhanced parse; signature pages read keyless-first (V5.0.8361)
                if (found.failed) {
                    // a read that did not answer is not a mined runner: it is tried again, after the runners not yet tried
                    if (failedRead9573.size < 5_000) failedRead9573.add(mint)
                    readFailed9573.incrementAndGet(); PipelineHealthCollector.labelInc("SMART_MONEY_RUNNER_READ_FAILED_9573")
                    continue
                }
                failedRead9573.remove(mint)
                if (found.tooDeep) { tooDeep9573.incrementAndGet(); PipelineHealthCollector.labelInc("SMART_MONEY_RUNNER_START_NOT_REACHED_9573") }
                else minedChain9573.incrementAndGet()
                buyers = found.buyers
            }
            if (minedRunners.add(mint)) minedOrder9573.add(mint)
            mined++
            PipelineHealthCollector.labelInc("SMART_MONEY_RUNNER_MINED_7277")
            try { com.lifecyclebot.engine.truth.EarlyBuyers9573.noteObserved9573(mint, buyers, now8361) } catch (_: Throwable) {}
            lastMined9573 = "${mint.take(6)}:${if (tape != null) "phone" else "chain"}:${buyers.size}buyers"
            ForensicLogger.lifecycle(
                "SMART_MONEY_RUNNER_MINED_7277",
                "mint=${mint.take(10)} earlyBuyers=${buyers.size} source=${if (tape != null) "PHONE_RECORD_9573" else "CHAIN"}",
            )
        }
        if (mined > 0) save()

        // 3. Promote wallets early on >= 2 independent runners.
        val current = engine?.getWallets()?.associateBy { it.address } ?: emptyMap()
        var changed = false
        // V5.0.9573 — the hits are the book's: runners the bot itself observed, read from their true first buyers
        val candidates = (try { com.lifecyclebot.engine.truth.EarlyBuyers9573.observedRepeat9573(PROMOTE_AT_RUNNER_HITS) } catch (_: Throwable) { emptyList() })
            .filter { it.first !in current }
        for ((wallet, hits) in candidates) {
            // V5.0.8713 — the cap is on the wallets this miner promotes; the board's fifty are not counted against it.
            // V5.0.9020 — nor are the owner's named traders.
            if ((engine?.getWallets()?.count { !CopyTradeEngine.isBoardWallet8713(it) && !CopyTradeEngine.isNamedWallet9020(it) } ?: 0) >= MAX_TRACKED_WALLETS) break
            try {
                engine?.addWallet(wallet, "SMART_MONEY_x$hits")
                promoted.incrementAndGet()
                changed = true
                PipelineHealthCollector.labelInc("SMART_MONEY_WALLET_PROMOTED_7277")
                ForensicLogger.lifecycle(
                    "SMART_MONEY_WALLET_PROMOTED_7277",
                    "wallet=${wallet.take(8)} runners=$hits action=copy_list_and_push_subscription",
                )
            } catch (_: Throwable) {}
        }
        if (changed) pushWatchlist8713(engine, onWatchlistChanged)
    }

    private fun pushWatchlist8713(engine: CopyTradeEngine?, onWatchlistChanged: (List<String>) -> Unit) {
        val all = (engine?.getWallets()?.filter { it.isActive && !it.isPaused }?.map { it.address } ?: emptyList()).distinct()
        try { onWatchlistChanged(all) } catch (_: Throwable) {}
    }

    /** Mints this bot watched run: forward-labelled +100 % or more (V5.0.8707), closed at >= +150%, or open with a peak >= +200%. */
    private fun observedRunners(): List<String> {
        val out = LinkedHashSet<String>()
        try { out.addAll(com.lifecyclebot.engine.truth.ObservedRunners8707.mints8707()) } catch (_: Throwable) {}
        try {
            TradeHistoryStore.getRecentValidClosedTrades(limit = 600, includePartials = false)
                .asSequence()
                .filter { it.mint.length >= 32 && !it.mint.contains('|') && it.pnlPct >= RUNNER_MIN_CLOSED_PNL_PCT }
                .forEach { out.add(it.mint) }
        } catch (_: Throwable) {}
        try {
            BotService.status.tokens.values
                .asSequence()
                .filter { it.position.isOpen && it.position.peakGainPct >= RUNNER_MIN_PEAK_PCT && it.mint.length >= 32 }
                .forEach { out.add(it.mint) }
        } catch (_: Throwable) {}
        return out.toList()
    }

    /**
     * V5.0.9573 — a chain read of a runner's first buyers: [tooDeep] when the paging never reached the coin's first
     * transactions, [failed] when a read did not answer (the runner is not mined and is tried again).
     */
    internal class Earliest9573(val buyers: List<String>, val tooDeep: Boolean, val parsed: Boolean, val failed: Boolean = false)

    /**
     * Pure (V5.0.9573): did paging reach the coin's first transactions? Only when the last page read held fewer RAW rows
     * than a full page. [rawRows] counts failed transactions too: the old read counted successful ones only, so any page
     * with one failure looked like the last page.
     */
    internal fun reachedStart9573(rawRows: Int, pageLimit: Int): Boolean = rawRows in 1 until pageLimit

    /**
     * Pure (V5.0.9573): which signatures to parse, oldest first, from the successful rows of the pages that end at the
     * coin's start ([okNewestFirst]: signature to block time ms, newest first). The coin's first transaction (its creation,
     * whose fee payer [earlyOf9573] drops) and then the first [take] - 1 after the snipe seconds.
     */
    internal fun earlySigs9573(okNewestFirst: List<Pair<String, Long>>, take: Int): List<String> {
        val oldestFirst = okNewestFirst.asReversed()
        val first = oldestFirst.firstOrNull() ?: return emptyList()
        return listOf(first.first) + oldestFirst.drop(1).filter { it.second - first.second >= SNIPE_S_9573 * 1000L }.take(take - 1).map { it.first }
    }

    /**
     * Earliest buyers of [mint]: page signatures back to the token's first
     * transactions, parse the oldest block of them, keep the fee payers that
     * received the token.
     *
     * superseded by V5.0.9573 — the loop read pages with their failed transactions dropped and stopped at the first page
     * under 1,000, which on a pump.fun coin is the first page: it parsed the oldest 40 successful of the newest 1,000
     * transactions. It pages on raw rows now, keeps the last two pages (the start can straddle them), and parses nothing
     * unless the start was reached.
     */
    private fun earliestBuyers(key: String, mint: String): Earliest9573 {
        var before: String? = null
        var last: List<Pair<String, Long>> = emptyList()
        var prev: List<Pair<String, Long>> = emptyList()
        var pages = 0
        var reached = false
        while (pages < SIGNATURE_PAGES_MAX) {
            pages++
            val page = signaturesPage(key, mint, before)
            // no rows: the read did not answer, or the coin has an exact multiple of a page. Which one cannot be told: try again later.
            if (page.isEmpty()) return Earliest9573(emptyList(), tooDeep = false, parsed = false, failed = true)
            prev = last; last = page
            if (reachedStart9573(page.size, 1000)) { reached = true; break }
            before = page.last().first
        }
        if (!reached) return Earliest9573(emptyList(), tooDeep = true, parsed = false)
        val earliest = earlySigs9573((prev + last).filter { it.second > 0L }, EARLY_BUYERS_PER_RUNNER)
        if (earliest.isEmpty()) return Earliest9573(emptyList(), tooDeep = false, parsed = false)
        val buyers = parsedBuyers(key, mint, earliest) ?: return Earliest9573(emptyList(), tooDeep = false, parsed = true, failed = true)
        return Earliest9573(buyers, tooDeep = false, parsed = true)
    }

    @Suppress("UNUSED_PARAMETER")
    private fun signaturesPage(key: String, mint: String, before: String?): List<Pair<String, Long>> =
        // V5.0.8361 — keyless-first (KeylessRpc8359 public nodes; Helius only when every keyless rung declined).
        // V5.0.9573 — the timed read: a failed transaction keeps its row (time -1), so a page's size is its true size.
        HeliusCadence8361.signaturesTimed8541(http, mint, 1000, before, keylessOnly = false, caller = HeliusCadence8361.CALLER_ALPHA_8361)

    /**
     * Pure (V5.0.9573): the early buyers among parsed transactions, oldest first as (fee payer, unix seconds, received the
     * token). The first transaction's fee payer created the coin and is not a buyer; a buy inside [SNIPE_S_9573] seconds of
     * the first transaction is a snipe. Both were kept as "early buyers" before.
     */
    internal fun earlyOf9573(txs: List<Triple<String, Long, Boolean>>): List<String> {
        val first = txs.firstOrNull() ?: return emptyList()
        val creator = first.first; val t0 = first.second
        val out = LinkedHashSet<String>()
        for ((payer, at, bought) in txs) {
            if (!bought || payer.isBlank() || payer == creator) continue
            if (t0 > 0L && at > 0L && at - t0 < SNIPE_S_9573) continue
            out.add(payer)
        }
        return out.toList()
    }

    /** null when the parse did not answer (V5.0.9573: that is a failed read, not a runner with no buyers). */
    private fun parsedBuyers(key: String, mint: String, signatures: List<String>): List<String>? {
        if (signatures.isEmpty()) return emptyList()
        val payload = JSONObject().put("transactions", JSONArray(signatures))
        val req = Request.Builder().url("https://api.helius.xyz/v0/transactions?api-key=$key")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        HealthAwareHttp.execute(http, req, host = "helius").use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONArray(resp.body?.string() ?: return null)
            val txs = ArrayList<Triple<String, Long, Boolean>>(arr.length())
            for (i in 0 until arr.length()) {
                val tx = arr.optJSONObject(i) ?: continue
                val feePayer = tx.optString("feePayer", "")
                if (feePayer.isBlank()) continue
                var bought = false
                val transfers = tx.optJSONArray("tokenTransfers")
                if (transfers != null) for (j in 0 until transfers.length()) {
                    val t = transfers.optJSONObject(j) ?: continue
                    if (t.optString("mint", "") != mint) continue
                    if (t.optString("toUserAccount", "") == feePayer && t.optDouble("tokenAmount", 0.0) > 0.0) { bought = true; break }
                }
                txs.add(Triple(feePayer, tx.optLong("timestamp", 0L), bought))
            }
            // the parse answers in the order asked (oldest first); order by its own clock where it gives one
            return earlyOf9573(if (txs.all { it.second > 0L }) txs.sortedBy { it.second } else txs)
        }
    }

    private fun load() {
        val p = prefs ?: return
        try {
            p.getStringSet("mined_runners", emptySet())?.let { minedRunners.addAll(it) }
            lastMineMs8361 = p.getLong("last_mine_8361", 0L)
            // V5.0.9573 — the ordered mined list; `wallet_hits` (the old read's wallets) is no longer read, the book is the record
            val arr = JSONArray(p.getString("mined_order_9573", "[]") ?: "[]")
            for (i in 0 until arr.length()) { val m = arr.optString(i); if (m.isNotBlank()) { minedRunners.add(m); minedOrder9573.add(m) } }
        } catch (_: Throwable) {}
    }

    private fun save() {
        val p = prefs ?: return
        try {
            while (minedOrder9573.size > MINED_KEEP_9573) minedOrder9573.poll()?.let { minedRunners.remove(it) }
            p.edit().putString("mined_order_9573", JSONArray(minedOrder9573.toList()).toString()).apply()
        } catch (_: Throwable) {}
    }
}
