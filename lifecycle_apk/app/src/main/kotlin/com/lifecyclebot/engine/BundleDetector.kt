package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * BundleDetector — Heuristic early-launch clustering detector
 *
 * Notes:
 * - This is NOT true on-chain bundle proof.
 * - It is a practical early-flow risk detector using Helius transfer history.
 * - Safer than estimating fake "% of supply" without actual supply metadata.
 */
object BundleDetector {

    private const val TAG = "BundleDetector"

    private val client = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private val analysisCache = ConcurrentHashMap<String, BundleAnalysis>()

    // V5.0.7763 — the background producer TokenSafetyChecker (7431) waits for: the
    // safety check reads a fresh cached analysis and, when there is none, asks for
    // one off the hot path (Helius, at most four in flight, once per cache window).
    private val inFlight7763 = ConcurrentHashMap.newKeySet<String>()

    fun cachedFresh7763(mint: String): BundleAnalysis? {
        restoreOnce8169()
        val paid = analysisCache[mint]?.takeIf { !it.isStale }
        // V5.0.9826 — a measured scan stands first; an unanswered one (UNKNOWN) does not hide the launch's own first block
        return paid?.takeIf { it.bundleRisk != BundleRisk.UNKNOWN } ?: tape9826(mint) ?: paid
    }

    // ── V5.0.9826 §THE_FIRST_BLOCK_FROM_THE_BOTS_OWN_TAPE — owner, 28 Dec: "ensure the already built trading tools are actually put
    //    to use". 29 Dec 01:16 report (14,443 decisions): bundle 0 %, firstBlockSupply 0 %, firstBlockBuyers 0 %; the Cortex voters
    //    BUNDLE_LARGEST_PCT / BUNDLE_SOLD_FRACTION / UNIQUE_WALLETS_FIRST10 / FIRST_BLOCK_BUYERS, the playbook's bundle setup, the
    //    MANIPULATED lane's bounded-bundle proof, the early moonshot hunter's first-block signals and the shitcoin bundle score all
    //    read this analysis, and it came only from a 100-credit Helius scan the credit economy rarely bought. The bot already decodes
    //    every pump.fun trade from birth (LaunchFacts8840): a launch whose create transaction it folded has its whole first block on
    //    the tape. That launch is classified by the same rule ([classify9826]) from its own trades, at no cost, and the scan is asked
    //    only for launches the tape did not see from birth. A paid read already held stands first. ──
    private const val TAPE_TTL_MS_9826 = 5_000L
    private const val TAPE_MAX_9826 = 4_000
    private val tapeReads9826 = ConcurrentHashMap<String, BundleAnalysis>()

    private fun tape9826(mint: String, nowMs: Long = System.currentTimeMillis()): BundleAnalysis? {
        tapeReads9826[mint]?.takeIf { nowMs - it.analyzedAt in 0L until TAPE_TTL_MS_9826 }?.let { return it }
        val fb = try { com.lifecyclebot.engine.truth.LaunchFacts8840.firstBlock9826(mint, nowMs) } catch (_: Throwable) { null }
        // A launch past its hour leaves the live fold; its first block never changes, so its last read stands for the window a
        // measured scan would ([KNOWN_CACHE_DURATION_MS_7881]), its sold count as last seen.
        if (fb == null) return tapeReads9826[mint]?.takeIf { nowMs - it.analyzedAt in 0L..KNOWN_CACHE_DURATION_MS_7881 }
        if (tapeReads9826.size >= TAPE_MAX_9826) tapeReads9826.entries.removeIf { nowMs - it.value.analyzedAt !in 0L..KNOWN_CACHE_DURATION_MS_7881 }
        if (tapeReads9826.size >= TAPE_MAX_9826) tapeReads9826.entries.minByOrNull { it.value.analyzedAt }?.let { tapeReads9826.remove(it.key) }
        return classify9826(mint, "", fb, fromTape = true, analyzedAt = nowMs,
            supplyTokens = com.lifecyclebot.engine.truth.LaunchFacts8840.SUPPLY_TOKENS).also { tapeReads9826[mint] = it }
    }


    // ── V5.0.8169 — credits: a launch block read once is not re-bought after a restart ──
    // Each analysis is one 100-credit Enhanced call (BUNDLE_SCAN: 72.3k of the day's 99.2k credits on 5.0.8168), and a
    // measured one is kept 6 h because a launch block never changes — but only in memory, so every install / restart
    // re-bought the analysis of every coin still young enough to be scanned. Measured (non-UNKNOWN) analyses inside
    // their 6 h window are saved (at most once a minute, newest [PERSIST_MAX_8169]) and restored once the store is
    // open; a restored analysis is served exactly as the same process would have served it (same analyzedAt, same
    // staleness). Stale analyses can never be served, so they are pruned on insert (memory).
    private const val PERSIST_KEY_8169 = "BUNDLE_ANALYSES_8169"
    private const val PERSIST_MAX_8169 = 1_500
    private const val PERSIST_EVERY_MS_8169 = 60_000L
    private const val PRUNE_AT_8169 = 512
    private val restored8169 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastPersist8169 = 0L
    @Volatile private var lastPrune8169 = 0L
    private val restoredN8169 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: is this analysis worth keeping across a restart (measured, and still inside its window)? */
    fun persistable8169(risk: BundleRisk, analyzedAtMs: Long, nowMs: Long): Boolean =
        risk != BundleRisk.UNKNOWN && nowMs >= analyzedAtMs && nowMs - analyzedAtMs <= KNOWN_CACHE_DURATION_MS_7881

    fun cacheCount8169(): Int = analysisCache.size
    fun restoredCount8169(): Long = restoredN8169.get()

    /** Drop analyses no reader can be served any more (isStale). Returns how many went. */
    fun pruneStale8169(): Int {
        val before = analysisCache.size
        analysisCache.entries.removeIf { it.value.isStale }
        return (before - analysisCache.size).coerceAtLeast(0)
    }

    private fun afterInsert8169(nowMs: Long) {
        if (analysisCache.size >= PRUNE_AT_8169 && nowMs - lastPrune8169 >= 60_000L) {
            lastPrune8169 = nowMs
            try { pruneStale8169() } catch (_: Throwable) {}
        }
        if (nowMs - lastPersist8169 < PERSIST_EVERY_MS_8169 || !restored8169.get()) return
        lastPersist8169 = nowMs
        try {
            val rows = analysisCache.values.filter { persistable8169(it.bundleRisk, it.analyzedAt, nowMs) }
                .sortedByDescending { it.analyzedAt }.take(PERSIST_MAX_8169)
            val arr = JSONArray()
            for (a in rows) arr.put(toJson8169(a))
            LearningPersistence.save(PERSIST_KEY_8169, arr.toString())
        } catch (_: Throwable) {}
    }

    private fun restoreOnce8169() {
        if (restored8169.get()) return
        if (!(try { LearningPersistence.ready() } catch (_: Throwable) { false })) return
        if (!restored8169.compareAndSet(false, true)) return
        try {
            val arr = JSONArray(LearningPersistence.load(PERSIST_KEY_8169) ?: return)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val a = fromJson8169(arr.optJSONObject(i) ?: continue) ?: continue
                if (!persistable8169(a.bundleRisk, a.analyzedAt, now)) continue
                // A fresher in-process analysis always wins.
                if (analysisCache.putIfAbsent(a.mint, a) == null) restoredN8169.incrementAndGet()
            }
        } catch (_: Throwable) {}
    }

    internal fun toJson8169(a: BundleAnalysis): org.json.JSONObject = org.json.JSONObject()
        .put("m", a.mint).put("s", a.symbol).put("at", a.analyzedAt).put("hb", a.hasBundles)
        .put("bt", a.bundleType.name).put("br", a.bundleRisk.name).put("fb", a.firstBlockBuyers)
        .put("fs", a.firstBlockSupplyPct).put("lb", a.largestBundlePct).put("u10", a.uniqueWalletsFirst10)
        .put("sold", a.bundledWalletsSold).put("hold", a.bundledWalletsHolding).put("aht", a.avgHoldTimeMinutes)
        .put("rug", a.isLikelyRug).put("pump", a.isLikelyPump).put("snp", a.isLikelySnipers)
        .put("rec", a.recommendation).put("why", a.reason)

    internal fun fromJson8169(o: org.json.JSONObject): BundleAnalysis? = try {
        val mint = o.optString("m", "")
        val at = o.optLong("at", 0L)
        val fs = o.optDouble("fs", Double.NaN)
        val lb = o.optDouble("lb", Double.NaN)
        val aht = o.optDouble("aht", Double.NaN)
        if (mint.isBlank() || at <= 0L || !fs.isFinite() || !lb.isFinite() || !aht.isFinite()) null else BundleAnalysis(
            mint = mint, symbol = o.optString("s", ""), analyzedAt = at, hasBundles = o.optBoolean("hb", false),
            bundleType = BundleType.valueOf(o.optString("bt", "")), bundleRisk = BundleRisk.valueOf(o.optString("br", "")),
            firstBlockBuyers = o.optInt("fb", 0), firstBlockSupplyPct = fs, largestBundlePct = lb,
            uniqueWalletsFirst10 = o.optInt("u10", 0), bundledWalletsSold = o.optInt("sold", 0),
            bundledWalletsHolding = o.optInt("hold", 0), avgHoldTimeMinutes = aht,
            isLikelyRug = o.optBoolean("rug", false), isLikelyPump = o.optBoolean("pump", false),
            isLikelySnipers = o.optBoolean("snp", false), recommendation = o.optString("rec", ""), reason = o.optString("why", ""),
        )
    } catch (_: Throwable) { null }

    fun requestAsync7763(mint: String, symbol: String, heliusApiKey: String) {
        if (mint.isBlank() || heliusApiKey.isBlank() || cachedFresh7763(mint) != null) return
        val now = System.currentTimeMillis()
        if (now < (askAgainAt9727[mint] ?: 0L)) return
        // V5.0.9727 — the bot's own tape already counts more trades than the page holds: its launch block is out of reach
        val trades = try { com.lifecyclebot.engine.truth.TradeTape8100.executedCount8287(mint, now, 60L * 60_000L) } catch (_: Throwable) { null }
        if (trades != null && trades >= PAGE_9727) { outOfReach9727.incrementAndGet(); return }
        if (inFlight7763.size >= 4 || !inFlight7763.add(mint)) return
        try {
            Thread({
                try { kotlinx.coroutines.runBlocking { analyze(mint, symbol, heliusApiKey) } } catch (_: Throwable) {
                } finally { inFlight7763.remove(mint) }
            }, "bundle-detector-7763").apply { isDaemon = true }.start()
        } catch (_: Throwable) { inFlight7763.remove(mint) }
    }
    private const val CACHE_DURATION_MS = 30 * 60 * 1000L
    /** The newest transactions one 100-credit page holds. */
    private const val PAGE_9727 = 80
    private const val UNANSWERED_RETRY_MS_9727 = 60_000L
    private val askAgainAt9727 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val outOfReach9727 = java.util.concurrent.atomic.AtomicLong(0L)
    private class Unanswered9727(why: String) : java.io.IOException(why)
    private class Page9727(val rows: List<TokenTx>, val full: Boolean)

    /**
     * Pure (V5.0.9727): does a page of the newest transactions reach the coin's launch? Always when the coin has fewer than
     * a page; a full page only when its oldest transaction ([oldestMs]) is as old as the coin ([birthMs]). A busy coin
     * fills the page in seconds: its oldest slot there was read as the launch block, and the one buyer in it as a wallet
     * holding 100 % of the launch.
     */
    internal fun reachesLaunch9727(full: Boolean, oldestMs: Long, birthMs: Long?): Boolean =
        !full || (birthMs != null && birthMs > 0L && oldestMs > 0L && oldestMs <= birthMs + 2_000L)
    /**
     * V5.0.7881 — a launch block never changes, so a measured analysis is kept
     * for six hours; only an UNKNOWN one is retried on the 30-minute window.
     */
    private const val KNOWN_CACHE_DURATION_MS_7881 = 6 * 60 * 60 * 1000L
    /** V5.0.7881 — the launch block is inside the latest 80 transactions only this long. */
    const val LAUNCH_VISIBLE_MINUTES_7881 = 30.0

    data class BundleAnalysis(
        val mint: String,
        val symbol: String,
        val analyzedAt: Long = System.currentTimeMillis(),

        val hasBundles: Boolean,
        val bundleType: BundleType,
        val bundleRisk: BundleRisk,

        val firstBlockBuyers: Int,
        val firstBlockSupplyPct: Double,   // Heuristic concentration %, not literal supply %
        val largestBundlePct: Double,      // Heuristic largest-wallet share of early flow
        val uniqueWalletsFirst10: Int,

        val bundledWalletsSold: Int,
        val bundledWalletsHolding: Int,
        val avgHoldTimeMinutes: Double,

        val isLikelyRug: Boolean,
        val isLikelyPump: Boolean,
        val isLikelySnipers: Boolean,

        val recommendation: String,
        val reason: String,
        /** V5.0.9826 — read from the bot's own decoded launch (LaunchFacts8840), not the paid Helius scan; never persisted. */
        val fromTape9826: Boolean = false,
    ) {
        val isStale: Boolean
            get() = System.currentTimeMillis() - analyzedAt >
                (if (bundleRisk == BundleRisk.UNKNOWN) CACHE_DURATION_MS else KNOWN_CACHE_DURATION_MS_7881)
    }

    enum class BundleType {
        NONE,
        DEV_BUNDLE,
        SNIPER_BUNDLE,
        VOLUME_BUNDLE,
        PUMP_BUNDLE,
        MIXED,
    }

    enum class BundleRisk {
        LOW,
        MEDIUM,
        HIGH,
        UNKNOWN,
    }

    private const val WSOL_8926 = "So11111111111111111111111111111111111111112"

    internal data class TokenTx(
        val signature: String,
        val slot: Long,
        val timestampSec: Long,
        val wallet: String,
        val tokenAmountRaw: Double,
        val isOutboundFromWallet: Boolean,
    )

    suspend fun analyze(
        mint: String,
        symbol: String,
        heliusApiKey: String,
    ): BundleAnalysis {
        val cached = analysisCache[mint]
        if (cached != null && !cached.isStale) return cached

        return try {
            val analysis = performAnalysis(mint, symbol, heliusApiKey)
            analysisCache[mint] = analysis
            afterInsert8169(System.currentTimeMillis())  // V5.0.8169 — prune stale / persist measured
            analysis
        } catch (e: Exception) {
            if (askAgainAt9727.size > 4_000) askAgainAt9727.clear()
            askAgainAt9727[mint] = System.currentTimeMillis() + UNANSWERED_RETRY_MS_9727
            ErrorLogger.warn(TAG, "Analysis failed for $symbol: ${e.message}")
            createUnknownAnalysis(mint, symbol, "Analysis failed: ${e.message}")
        }
    }

    fun quickRiskCheck(
        firstBlockBuyers: Int,
        firstBlockSupplyPct: Double,
        topHolderPct: Double,
    ): BundleRisk {
        return when {
            firstBlockSupplyPct > 70.0 && firstBlockBuyers <= 3 -> BundleRisk.HIGH
            firstBlockSupplyPct > 50.0 && topHolderPct > 60.0 -> BundleRisk.HIGH
            firstBlockSupplyPct > 40.0 && firstBlockBuyers < 8 -> BundleRisk.MEDIUM
            firstBlockSupplyPct > 30.0 && topHolderPct > 40.0 -> BundleRisk.MEDIUM
            else -> BundleRisk.LOW
        }
    }

    private fun performAnalysis(
        mint: String,
        symbol: String,
        heliusApiKey: String,
    ): BundleAnalysis {
        // V5.9.1340 — skip the Enhanced API entirely on a placeholder/blank key
        // (guaranteed 401). Return UNKNOWN rather than spamming helius 4xx.
        if (!com.lifecyclebot.engine.KeyValidator.isUsableEnhancedHeliusKey(heliusApiKey)) {
            return createUnknownAnalysis(mint, symbol, "Helius Enhanced API key not configured")
        }
        val page9727 = fetchTokenTransactions(mint, heliusApiKey, limit = PAGE_9727)
        val transactions = page9727.rows

        if (transactions.isEmpty()) {
            return createUnknownAnalysis(mint, symbol, "No transactions found")
        }

        val birth9727 = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.resolve(mint)?.birthMs } catch (_: Throwable) { null }
        if (!reachesLaunch9727(page9727.full, transactions.minOf { it.timestampSec } * 1_000L, birth9727)) {
            outOfReach9727.incrementAndGet()
            return createUnknownAnalysis(mint, symbol, "Launch block is older than the newest $PAGE_9727 transactions")
        }

        val fb9826 = scanFirstBlock9826(transactions)
            ?: return createUnknownAnalysis(mint, symbol, "No first-slot transfers found")
        return classify9826(mint, symbol, fb9826, supplyTokens = pumpSupply9838(mint))
    }

    /** Pure (V5.0.9838): the first block's share of [supplyTokens] (all its wallets' tokens); [fallbackPct] when the supply is unknown. */
    internal fun supplySharePct9838(walletTokens: DoubleArray, supplyTokens: Double, fallbackPct: Double): Double =
        if (supplyTokens.isFinite() && supplyTokens > 0.0) (walletTokens.sum() / supplyTokens * 100.0).coerceIn(0.0, 100.0) else fallbackPct

    /** V5.0.9838 — the supply a first block is a share of: a pump.fun coin's fixed 1e9 tokens, else unknown (NaN). */
    internal fun pumpSupply9838(mint: String): Double =
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false })
            com.lifecyclebot.engine.truth.LaunchFacts8840.SUPPLY_TOKENS else Double.NaN

    /** V5.0.9826 — Pure: the first block of a Helius scan ([transactions] in slot order), or null with no first-slot rows. */
    internal fun scanFirstBlock9826(transactions: List<TokenTx>): FirstBlock9826? {
        if (transactions.isEmpty()) return null
        val txsBySlot = transactions.groupBy { it.slot }
        val firstSlot = txsBySlot.keys.minOrNull() ?: 0L
        val firstBlockTxs = txsBySlot[firstSlot].orEmpty()

        if (firstBlockTxs.isEmpty()) return null

        // V5.0.8926 — what each wallet ACQUIRED in the first block: its outbound rows (the curve or pool paying out, a seller,
        // a wallet sending tokens on) were summed in as if bought, so the curve itself read as the first block's biggest buyer
        val firstBlockWalletTotals = firstBlockTxs.filter { !it.isOutboundFromWallet }
            .groupBy { it.wallet }
            .mapValues { (_, txs) -> txs.sumOf { max(0.0, it.tokenAmountRaw) } }

        // V5.0.9826 — what the first block's wallets did next, then the one classification ([classify9826]) the bot's own tape uses too.
        val bundleWallets = firstBlockWalletTotals.keys.toList()
        val sold9826 = BooleanArray(bundleWallets.size) { k ->
            transactions.any { it.wallet == bundleWallets[k] && it.isOutboundFromWallet && it.slot > firstSlot }
        }
        val holdMin9826 = DoubleArray(bundleWallets.size) { k ->
            val wallet = bundleWallets[k]
            val entryTx = firstBlockTxs.firstOrNull { it.wallet == wallet }
            val firstOutbound = transactions.firstOrNull {
                it.wallet == wallet && it.isOutboundFromWallet && it.slot > firstSlot
            }
            if (entryTx != null && firstOutbound != null && firstOutbound.timestampSec > 0 && entryTx.timestampSec > 0) {
                ((firstOutbound.timestampSec - entryTx.timestampSec).toDouble() / 60.0).coerceAtLeast(0.0)
            } else Double.NaN
        }
        return FirstBlock9826(
            DoubleArray(bundleWallets.size) { k -> max(0.0, firstBlockWalletTotals.getValue(bundleWallets[k])) },
            sold9826, holdMin9826, transactions.take(10).map { it.wallet }.distinct().size)
    }

    /**
     * V5.0.9826 §ONE_FIRST_BLOCK_FOR_EVERY_READER — a launch's first block as either producer reads it: what each first-block
     * wallet acquired in it ([walletTokens]), whether that wallet sold after it ([sold]), the minutes from its entry to its first
     * sale ([holdMin], NaN when it has not sold or the times are unknown), and the distinct wallets among the launch's first ten
     * trades ([uniqueFirst10]). Wallets in the same order in all three arrays.
     */
    class FirstBlock9826(val walletTokens: DoubleArray, val sold: BooleanArray, val holdMin: DoubleArray, val uniqueFirst10: Int) {
        init { require(walletTokens.size == sold.size && sold.size == holdMin.size) }
    }

    /** Pure: the bundle analysis of [fb] — the rule 7431/7763 used on the Helius scan, unchanged, for both producers. */
    fun classify9826(mint: String, symbol: String, fb: FirstBlock9826, fromTape: Boolean = false,
                     analyzedAt: Long = System.currentTimeMillis(), supplyTokens: Double = Double.NaN): BundleAnalysis {
        val totals = fb.walletTokens
        val firstBlockTotalFlow = totals.sum().coerceAtLeast(1.0)
        val firstBlockBuyers = totals.size

        val largestBundlePct = ((totals.maxOrNull() ?: 0.0) / firstBlockTotalFlow * 100.0)
            .coerceIn(0.0, 100.0)
        // V5.0.7431 — this field was hardcoded to 100.0 for every token while
        // being consumed downstream as "first-block concentration". Use the
        // share of early flow held by the top three first-slot wallets: still a
        // heuristic (not literal token supply), but now it measures the thing
        // its name/consumers expect instead of manufacturing maximum risk.
        val top3SharePct = totals.sortedDescending()
            .take(3)
            .sum()
            .let { it / firstBlockTotalFlow * 100.0 }
            .coerceIn(0.0, 100.0)
        // V5.0.9838 — every reader (HolderSafetyAI's bundledPct, the early moonshot hunter, the shitcoin and MANIPULATED lanes,
        // CanonicalFeaturesBuilder, the Cortex voter, the learners) reads this as the share of the coin's SUPPLY bought in its first
        // block. Where the supply is known (a pump.fun coin: 1e9 tokens) it is exactly that; otherwise the 7431 top-three share
        // of first-block flow stands. The classification below keeps the top-three share it was built on.
        val firstBlockSupplyPct = supplySharePct9838(totals, supplyTokens, top3SharePct)

        val uniqueWalletsFirst10 = fb.uniqueFirst10

        val bundledWalletsSold = fb.sold.count { it }
        val bundledWalletsHolding = (firstBlockBuyers - bundledWalletsSold).coerceAtLeast(0)

        val sellHoldDurationsMin = fb.holdMin.filter { it.isFinite() }

        val avgHoldTimeMinutes = if (sellHoldDurationsMin.isNotEmpty()) {
            sellHoldDurationsMin.average()
        } else 0.0

        val concentrationTop3Pct = top3SharePct

        val rapidExitRatio = if (firstBlockBuyers > 0) {
            bundledWalletsSold.toDouble() / firstBlockBuyers.toDouble()
        } else 0.0

        val distributedEntry = firstBlockBuyers >= 6 && largestBundlePct < 35.0
        val concentratedEntry = firstBlockBuyers <= 4 || largestBundlePct >= 45.0 || concentrationTop3Pct >= 80.0

        val isLikelyRug =
            concentratedEntry &&
            rapidExitRatio >= 0.5 &&
            (avgHoldTimeMinutes in 0.0..30.0 || avgHoldTimeMinutes == 0.0 && bundledWalletsSold >= 2)

        val isLikelyPump =
            distributedEntry &&
            bundledWalletsHolding >= max(3, bundledWalletsSold * 2) &&
            largestBundlePct < 30.0

        val isLikelySnipers =
            firstBlockBuyers >= 4 &&
            firstBlockBuyers <= 12 &&
            rapidExitRatio >= 0.5 &&
            !isLikelyRug

        val bundleType = when {
            firstBlockBuyers <= 1 && largestBundlePct >= 70.0 -> BundleType.DEV_BUNDLE
            isLikelyRug -> BundleType.DEV_BUNDLE
            isLikelySnipers -> BundleType.SNIPER_BUNDLE
            isLikelyPump -> BundleType.PUMP_BUNDLE
            concentratedEntry && rapidExitRatio < 0.5 -> BundleType.MIXED
            firstBlockBuyers >= 10 && uniqueWalletsFirst10 <= 4 -> BundleType.VOLUME_BUNDLE
            else -> BundleType.NONE
        }

        val bundleRisk = when {
            isLikelyRug -> BundleRisk.HIGH
            concentratedEntry || isLikelySnipers -> BundleRisk.MEDIUM
            else -> BundleRisk.LOW
        }

        val hasBundles = firstBlockBuyers >= 2 || largestBundlePct >= 20.0

        val recommendationReason = when {
            isLikelyRug ->
                "Highly concentrated early flow with fast exits from first-slot wallets"
            isLikelyPump ->
                "Distributed first-slot accumulation with mostly holding behavior"
            isLikelySnipers ->
                "Clustered early entrants with elevated fast-exit behavior"
            concentratedEntry ->
                "Early flow heavily concentrated across few wallets"
            hasBundles ->
                "Some early clustering detected, but no severe dump pattern yet"
            else ->
                "No meaningful early clustering detected"
        }

        val recommendation = when (bundleRisk) {
            BundleRisk.HIGH -> "AVOID"
            BundleRisk.MEDIUM -> "CAUTION"
            BundleRisk.LOW -> "SAFE"
            BundleRisk.UNKNOWN -> "UNKNOWN"
        }

        return BundleAnalysis(
            mint = mint,
            symbol = symbol,
            analyzedAt = analyzedAt,
            hasBundles = hasBundles,
            bundleType = bundleType,
            bundleRisk = bundleRisk,
            firstBlockBuyers = firstBlockBuyers,
            firstBlockSupplyPct = firstBlockSupplyPct,
            largestBundlePct = largestBundlePct,
            uniqueWalletsFirst10 = uniqueWalletsFirst10,
            bundledWalletsSold = bundledWalletsSold,
            bundledWalletsHolding = bundledWalletsHolding,
            avgHoldTimeMinutes = avgHoldTimeMinutes,
            isLikelyRug = isLikelyRug,
            isLikelyPump = isLikelyPump,
            isLikelySnipers = isLikelySnipers,
            recommendation = recommendation,
            reason = recommendationReason,
            fromTape9826 = fromTape,
        )
    }

    private fun fetchTokenTransactions(
        mint: String,
        heliusApiKey: String,
        limit: Int,
    ): Page9727 {
        // V5.0.7881 — 100 credits a call; paced on the economy's BUNDLE_SCAN share.
        if (!com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.admit(
                com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Consumer.BUNDLE_SCAN, 100.0)) throw Unanswered9727("credit pacing")
        val url = "https://api.helius.xyz/v0/addresses/$mint/transactions?api-key=$heliusApiKey&limit=$limit"

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw Unanswered9727("Helius API error: ${response.code}")
                }

                val body = response.body?.string().orEmpty()
                if (body.isBlank()) throw Unanswered9727("blank answer")

                val txArray = JSONArray(body)
                val results = mutableListOf<TokenTx>()

                for (i in 0 until txArray.length()) {
                    val tx = txArray.optJSONObject(i) ?: continue
                    val slot = tx.optLong("slot", 0L)
                    val signature = tx.optString("signature", "")
                    val timestampSec = tx.optLong("timestamp", 0L)
                    val feePayer = tx.optString("feePayer", "")

                    // V5.0.8926 — who bought is read from the balances the transaction moved (rows8926), not its transfers
                    val rows8926 = rows8926(tx, mint)
                    if (rows8926 != null) { results += rows8926; continue }
                    val tokenTransfers = tx.optJSONArray("tokenTransfers") ?: continue
                    for (j in 0 until tokenTransfers.length()) {
                        val transfer = tokenTransfers.optJSONObject(j) ?: continue
                        if (transfer.optString("mint", "") != mint) continue

                        val fromUser = transfer.optString("fromUserAccount", "")
                        val toUser = transfer.optString("toUserAccount", "")
                        val amount = parseTokenAmount(transfer)
                        if (amount <= 0.0) continue

                        // Heuristic:
                        // - inbound transfer to wallet => acquisition
                        // - outbound transfer from wallet => disposal
                        val inboundWallet = toUser.ifBlank { feePayer }
                        val outboundWallet = fromUser.ifBlank { feePayer }

                        if (inboundWallet.isNotBlank()) {
                            results += TokenTx(
                                signature = signature,
                                slot = slot,
                                timestampSec = timestampSec,
                                wallet = inboundWallet,
                                tokenAmountRaw = amount,
                                isOutboundFromWallet = false,
                            )
                        }

                        if (outboundWallet.isNotBlank()) {
                            results += TokenTx(
                                signature = signature,
                                slot = slot,
                                timestampSec = timestampSec,
                                wallet = outboundWallet,
                                tokenAmountRaw = amount,
                                isOutboundFromWallet = true,
                            )
                        }
                    }
                }

                Page9727(results.sortedBy { it.slot }, full = txArray.length() >= limit)
            }
        } catch (e: Exception) {
            if (e is Unanswered9727) throw e
            throw Unanswered9727("Failed to fetch transactions: ${e.message}")
        }
    }

    /**
     * V5.0.8926 §WHO_BOUGHT_IS_WHO_PAID — owner, 22 Nov 01:39: "take the good ideas and create it as our own source code
     * version" (the idea: luizdcastro/bundled-core's signer-net buys, MIT; this is our own code on Helius's parsed rows). Each
     * transfer became an acquisition by whoever received it and a disposal by whoever sent it, so the bonding curve or pool
     * paying a buyer out, a pool receiving a seller's tokens and a creator moving its supply to a second wallet all read as
     * buys. A transaction's own balance changes say who bought: its fee payer (the wallet that signed and paid) and every
     * account the payer's SOL put tokens into, when the payer itself lost none of the token (accountData
     * tokenBalanceChanges, signed raw amounts). A sale is the payer's tokens falling while its SOL rose; tokens leaving the
     * payer without SOL coming back are a transfer, neither. The curve and the pools never pay a fee, so they never buy.
     * Null when the row carries no balance change of [mint] (the transfer reading is kept for such a row).
     */
    private fun rows8926(tx: org.json.JSONObject, mint: String): List<TokenTx>? {
        val p = parsed8926(tx, mint) ?: return null
        val slot = tx.optLong("slot", 0L); val sig = tx.optString("signature", ""); val ts = tx.optLong("timestamp", 0L)
        return p.map { (wallet, amount, out) -> TokenTx(sig, slot, ts, wallet, amount, out) }
    }

    /** Pure (V5.0.8926): (wallet, amount, isSale) rows of one parsed Helius transaction [tx] for [mint]; null with no balance change of it. */
    internal fun parsed8926(tx: org.json.JSONObject, mint: String): List<Triple<String, Double, Boolean>>? {
        val accounts = tx.optJSONArray("accountData") ?: return null
        val payer = tx.optString("feePayer", "")
        val delta = HashMap<String, Double>()
        var payerLamports = 0L
        var seen = false
        for (i in 0 until accounts.length()) {
            val a = accounts.optJSONObject(i) ?: continue
            if (a.optString("account") == payer) payerLamports += a.optLong("nativeBalanceChange", 0L)
            val changes = a.optJSONArray("tokenBalanceChanges") ?: continue
            for (j in 0 until changes.length()) {
                val c = changes.optJSONObject(j) ?: continue
                val cMint = c.optString("mint")
                if (cMint != mint && cMint != WSOL_8926) continue
                val raw = c.optJSONObject("rawTokenAmount") ?: continue
                val amt = try { raw.optString("tokenAmount", "0").toBigDecimal().movePointLeft(raw.optInt("decimals", 0)).toDouble() } catch (_: Throwable) { continue }
                val owner = c.optString("userAccount")
                if (owner.isBlank()) continue
                if (cMint == WSOL_8926) {   // wrapped SOL the payer spent or received counts as its SOL
                    if (owner == payer) payerLamports += (amt * 1_000_000_000.0).toLong()
                    continue
                }
                delta[owner] = (delta[owner] ?: 0.0) + amt
                seen = true
            }
        }
        if (!seen || payer.isBlank()) return null
        val payerDelta = delta[payer] ?: 0.0
        val fee = tx.optLong("fee", 0L)
        return when {
            // the payer's tokens fell while its SOL rose (beyond the fee it paid): a sale by the payer
            payerDelta < 0.0 && payerLamports + fee > 0L -> listOf(Triple(payer, -payerDelta, true))
            // the payer lost none of the token and its SOL fell past the fee: every account it put tokens into bought
            payerDelta >= 0.0 && payerLamports + fee < 0L ->
                delta.filter { it.value > 0.0 }.map { Triple(it.key, it.value, false) }
            else -> emptyList()   // a transfer (or nothing of this token moved for value): neither a buy nor a sale
        }
    }

    private fun parseTokenAmount(transfer: org.json.JSONObject): Double {
        val direct = transfer.optDouble("tokenAmount", Double.NaN)
        if (!direct.isNaN() && direct > 0.0) return direct

        val rawTokenAmount = transfer.optJSONObject("rawTokenAmount")
        if (rawTokenAmount != null) {
            val rawStr = rawTokenAmount.optString("tokenAmount", "0")
            val decimals = rawTokenAmount.optInt("decimals", 0)
            return try {
                rawStr.toBigDecimal()
                    .movePointLeft(decimals)
                    .toDouble()
                    .coerceAtLeast(0.0)
            } catch (_: Exception) {
                0.0
            }
        }

        return 0.0
    }

    private fun createUnknownAnalysis(mint: String, symbol: String, reason: String): BundleAnalysis {
        return BundleAnalysis(
            mint = mint,
            symbol = symbol,
            hasBundles = false,
            bundleType = BundleType.NONE,
            bundleRisk = BundleRisk.UNKNOWN,
            firstBlockBuyers = 0,
            firstBlockSupplyPct = 0.0,
            largestBundlePct = 0.0,
            uniqueWalletsFirst10 = 0,
            bundledWalletsSold = 0,
            bundledWalletsHolding = 0,
            avgHoldTimeMinutes = 0.0,
            isLikelyRug = false,
            isLikelyPump = false,
            isLikelySnipers = false,
            recommendation = "UNKNOWN",
            reason = reason,
        )
    }

    fun BundleAnalysis.toLogString(): String {
        return buildString {
            append("Bundle[$symbol]: ")
            append("$bundleType ")
            append("risk=$bundleRisk ")
            append("| block1_buyers=$firstBlockBuyers ")
            append("| largest=${largestBundlePct.toInt()}% ")
            append("| sold=$bundledWalletsSold hold=$bundledWalletsHolding ")
            append("| $recommendation: $reason")
        }
    }

    fun clearCache() {
        analysisCache.clear()
        tapeReads9826.clear()
    }

    fun getCacheStats(): String {
        return "BundleCache: ${analysisCache.size} tokens cached launchOutOfReach9727=${outOfReach9727.get()}"
    }
}