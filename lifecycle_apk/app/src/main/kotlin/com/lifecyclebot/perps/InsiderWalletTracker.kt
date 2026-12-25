package com.lifecyclebot.perps

import com.lifecyclebot.network.SharedHttpClient

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.engine.ErrorLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * ===============================================================================
 * INSIDER WALLET TRACKER - V5.7.8
 * ===============================================================================
 *
 * Tracks notable Solana wallets (politicians, whales, insiders) and monitors
 * their token holdings + recent transactions for copy-trade signals.
 *
 * DATA SOURCES:
 *   - Solana RPC: getTokenAccountsByOwner (holdings), getSignaturesForAddress (txns)
 *   - Birdeye: Token price enrichment
 *   - DexScreener: Fallback token pricing
 *
 * TRACKED CATEGORIES:
 *   - Political Insiders (Trump-affiliated, known congressional crypto wallets)
 *   - Smart Money Whales (high-winrate on-chain traders)
 *   - Custom (user-added wallets)
 *
 * ===============================================================================
 */
object InsiderWalletTracker {

    private const val TAG = "InsiderTracker"
    private const val PREFS_NAME = "insider_wallet_tracker"
    private const val CACHE_TTL_MS = 60_000L // 1 minute cache

    private var prefs: SharedPreferences? = null

    // Tracked wallets
    private val insiderWallets = ConcurrentHashMap<String, InsiderWallet>()

    // Cached holdings per wallet
    private val holdingsCache = ConcurrentHashMap<String, CachedHoldings>()

    // Recent transactions per wallet
    private val recentTxCache = ConcurrentHashMap<String, CachedTransactions>()

    // Signal callbacks
    private var onInsiderSignalCallback: ((InsiderSignal) -> Unit)? = null

    // HTTP Client
    private val client = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private const val SOLANA_RPC = "https://api.mainnet-beta.solana.com"
    private const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    private const val TOKEN_2022_PROGRAM = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"

    // ===============================================================================
    // DATA MODELS
    // ===============================================================================

    enum class InsiderCategory {
        POLITICAL,     // Politicians, government officials
        SMART_MONEY,   // High-winrate whale traders
        CUSTOM         // User-added wallets
    }

    data class InsiderWallet(
        val address: String,
        val label: String,
        val category: InsiderCategory,
        val description: String,
        var isActive: Boolean = true,
        val addedAt: Long = System.currentTimeMillis()
    )

    data class TokenHolding(
        val mint: String,
        val symbol: String,
        val amount: Double,
        val decimals: Int,
        val usdValue: Double,
        val pricePerToken: Double
    )

    data class CachedHoldings(
        val holdings: List<TokenHolding>,
        val totalUsdValue: Double,
        val fetchedAt: Long
    )

    data class WalletTransaction(
        val signature: String,
        val blockTime: Long,
        val success: Boolean,
        val slot: Long
    )

    data class CachedTransactions(
        val transactions: List<WalletTransaction>,
        val fetchedAt: Long
    )

    data class InsiderSignal(
        val walletLabel: String,
        val walletAddress: String,
        val category: InsiderCategory,
        val tokenSymbol: String,
        val tokenMint: String,
        val action: String, // "BUY", "SELL", "NEW_POSITION"
        val usdValue: Double,
        val timestamp: Long,
        val confidence: Int // 0-100 signal strength
    )

    // ===============================================================================
    // INITIALIZATION + PRE-SEEDED WALLETS
    // ===============================================================================

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        seedDefaultWallets()
        loadCustomWallets()
        ErrorLogger.info(TAG, "Insider Wallet Tracker initialized with ${insiderWallets.size} wallets")
    }

    private fun seedDefaultWallets() {
        val defaults = listOf(
            // ===================================================================
            // POLITICAL INSIDERS
            // ===================================================================
            InsiderWallet(
                address = "HdHqKPz3n52e6FCJREKY3MS56TagyvRxsxVYG7E4rF99",
                label = "Trump Admin",
                category = InsiderCategory.POLITICAL,
                description = "Wallet labeled 'President Trump' on Solana Explorer"
            ),
            InsiderWallet(
                address = "5gNnjJB5KTW19s3PyqMWBQzmKi1YcaUqe3mFTmqfexuU",
                label = "Trump CIC Digital Treasury",
                category = InsiderCategory.POLITICAL,
                description = "CIC Digital LLC TRUMP token treasury wallet"
            ),
            InsiderWallet(
                address = "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN",
                label = "TRUMP Token Treasury",
                category = InsiderCategory.POLITICAL,
                description = "Official TRUMP meme coin treasury"
            ),
            InsiderWallet(
                address = "Gi5UgFBFgjdLpiLvigPYMJkGxbUJNz6QDtmm5mzH9tD5",
                label = "TRUMP Deployer",
                category = InsiderCategory.POLITICAL,
                description = "TRUMP token deployment wallet"
            ),
            InsiderWallet(
                address = "FUAfBo2jgks6gB4Z4LfZkqSZgzNucisEHqnNebaRxM1P",
                label = "MELANIA Token Mint",
                category = InsiderCategory.POLITICAL,
                description = "Official MELANIA meme coin mint address"
            ),
            InsiderWallet(
                address = "GJRs4FwHtemZ5ZE9Q3MNFfmEopoeSqHUh2UQ6MxT8Dci",
                label = "US Gov SOL Reserve",
                category = InsiderCategory.POLITICAL,
                description = "US Strategic Bitcoin/SOL Reserve custodial wallet"
            ),

            // ===================================================================
            // SMART MONEY WHALES
            // ===================================================================
            InsiderWallet(
                address = "GThUX1Atko4tqhN2NaiTazWSeFWMuiUvfFnyJyUghFMJ",
                label = "Jump Trading",
                category = InsiderCategory.SMART_MONEY,
                description = "Major market maker - moves precede price action"
            ),
            InsiderWallet(
                address = "ASTyfSima4LLAdDgoFGkgqoKowG1LZFDr9fAQrg7iaJZ",
                label = "Wintermute Trading",
                category = InsiderCategory.SMART_MONEY,
                description = "Top Solana liquidity provider"
            ),
            InsiderWallet(
                address = "CuieVDEDtLo7FypA9SbLM9saXFdb1dsshEkyErMqkRQq",
                label = "Ansem",
                category = InsiderCategory.SMART_MONEY,
                description = "Top Solana alpha caller (@blknoiz06)"
            ),
            InsiderWallet(
                address = "Hjx3FPc6VYmqzVPp1RB5upk8nWbELw9EEYFGSHwCEraZ",
                label = "Hsaka",
                category = InsiderCategory.SMART_MONEY,
                description = "Known Solana trader (@HsakaTrades)"
            ),
            InsiderWallet(
                address = "3bpQitXdThkCgfELQ2KwhLvacze3fXWYEue993LqEhUD",
                label = "Memecoin Insider Alpha",
                category = InsiderCategory.SMART_MONEY,
                description = "303 trades, $2M+ profit on ROCKY/MYRO/GINNAN/NEIRO"
            ),
            InsiderWallet(
                address = "5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1",
                label = "Raydium Authority",
                category = InsiderCategory.SMART_MONEY,
                description = "Raydium AMM authority - large liquidity moves signal trends"
            ),
            InsiderWallet(
                address = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4",
                label = "Jupiter Aggregator",
                category = InsiderCategory.SMART_MONEY,
                description = "Jupiter V6 aggregator - routes largest Solana DEX volume"
            ),
            InsiderWallet(
                address = "MJKqp326RZCHnAAbew9MDdui3iCKWco7fsK9sVuZTX2",
                label = "Solana Mega Whale #1",
                category = InsiderCategory.SMART_MONEY,
                description = "5.18M SOL holder - largest non-exchange wallet"
            ),
            InsiderWallet(
                address = "8BseXT9EtoEhBTKFFYkwTnjKSUZwhtmdKY2Jrj8j45Rt",
                label = "Solana Mega Whale #2",
                category = InsiderCategory.SMART_MONEY,
                description = "3.93M SOL holder - second largest wallet"
            ),

            // ===================================================================
            // INSTITUTIONAL
            // ===================================================================
            InsiderWallet(
                address = "9n4nbM75f5Ui33ZbPYXn59EwSgE8CGsHtAeTH5YFeJ9E",
                label = "Alameda Remnant",
                category = InsiderCategory.SMART_MONEY,
                description = "FTX/Alameda liquidation wallet"
            ),
            InsiderWallet(
                address = "FWznbcNXWQuHTawe9RxvQ2LdCENssh12dsznf4RiouN5",
                label = "Solana Foundation",
                category = InsiderCategory.SMART_MONEY,
                description = "Foundation treasury"
            ),
            InsiderWallet(
                address = "2AQdpHJ2JpcEgPiATUXjQxA8QmafFegfQwSLWSprPicm",
                label = "Coinbase Hot Wallet",
                category = InsiderCategory.SMART_MONEY,
                description = "Large exchange flows indicate market direction"
            ),
            InsiderWallet(
                address = "9WzDXwBbmPdCBoccQ9W4TpFWZVxMPKE7j7jWGaK6eMmj",
                label = "Binance Hot Wallet",
                category = InsiderCategory.SMART_MONEY,
                description = "Binance SOL flows"
            ),
        )

        // V5.0.7881 — these seeds are programs (Jupiter v6, Raydium authority),
        // exchanges, market makers, token mints and treasuries: every swap through
        // them streamed as a "smart money buy". Kept for the UI, inactive; the
        // operator's trader watchlist is what is watched.
        val kept8362 = cleanSeeds8362(defaults)   // V5.0.8362 — mints / treasuries removed (persisted), never replaced
        kept8362.forEach { wallet ->
            insiderWallets.putIfAbsent(wallet.address, wallet.copy(isActive = false))
        }
        checkSeedAccounts8362(kept8362.map { it.address })
        com.lifecyclebot.engine.truth.OperatorWatchlist7881.TRADERS.forEachIndexed { i, a ->
            insiderWallets[a] = InsiderWallet(
                address = a,
                label = "Operator trader #${i + 1}",
                category = InsiderCategory.SMART_MONEY,
                description = "Operator watchlist (V5.0.7881)",
            )
        }
    }

    // ── V5.0.8362 — the seeded list keeps trading wallets only (WhaleListClean8362) ──
    private const val REMOVED_KEY_8362 = "removed_8362"
    private const val CHECKED_KEY_8362 = "checked_8362"
    private val removed8362 = ConcurrentHashMap<String, String>()
    private val accountCheckStarted8362 = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Entries removed from the seeded list (persisted), for whales8361[removed=n]. */
    fun removedCount8362(): Int = removed8362.size

    private fun persistRemoved8362() {
        try { prefs?.edit()?.putString(REMOVED_KEY_8362, WhaleListClean8362.encodeRemoved8362(HashMap(removed8362)))?.apply() } catch (_: Throwable) {}
    }

    /** Records one removal (logged once: only when the address was not already removed) and drops it from the live map. */
    private fun markRemoved8362(address: String, label: String, reason: String) {
        val fresh = removed8362.putIfAbsent(address, reason) == null
        insiderWallets.remove(address)
        holdingsCache.remove(address)
        recentTxCache.remove(address)
        if (!fresh) return
        persistRemoved8362()
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("WHALE_LIST_REMOVED_8362_$reason")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("WHALE_LIST_REMOVED_8362_$reason", "label=$label addr=${address.take(10)}")
        } catch (_: Throwable) {}
    }

    /** The seeds left after the persisted removals and the label rule (treasury / vesting / multisig / mint labels). */
    private fun cleanSeeds8362(defaults: List<InsiderWallet>): List<InsiderWallet> {
        removed8362.putAll(WhaleListClean8362.decodeRemoved8362(prefs?.getString(REMOVED_KEY_8362, null)))
        val out = ArrayList<InsiderWallet>()
        for (w in defaults) {
            if (removed8362.containsKey(w.address)) { insiderWallets.remove(w.address); continue }
            val reason = WhaleListClean8362.classifyByLabel8362(w.label, w.description)
            if (reason != null) { markRemoved8362(w.address, w.label, reason); continue }
            out.add(w)
        }
        return out
    }

    /**
     * Once per address (cached in prefs): getAccountInfo keyless-first; an account owned by the SPL Token / Token-2022
     * program with a mint layout is removed as MINT. An address whose read was not served stays unchecked (next init).
     */
    private fun checkSeedAccounts8362(addresses: List<String>) {
        val sp = prefs ?: return
        if (!accountCheckStarted8362.compareAndSet(false, true)) return
        val checked = HashSet(WhaleListClean8362.decodeRemoved8362(sp.getString(CHECKED_KEY_8362, null)).keys)
        val todo = addresses.filter { it !in checked && !removed8362.containsKey(it) }
        if (todo.isEmpty()) return
        val t = Thread({
            for (a in todo) {
                try {
                    val params = JSONArray().put(a).put(JSONObject().put("encoding", "jsonParsed"))
                    val result = com.lifecyclebot.network.KeylessRpc8359.post8359(client, "getAccountInfo", params, "w8362", 2) ?: continue
                    checked.add(a)
                    val reason = WhaleListClean8362.classifyAccountResult8362(result)
                    if (reason != null) markRemoved8362(a, insiderWallets[a]?.label ?: "seed", reason)
                } catch (_: Throwable) {}
            }
            try { sp.edit().putString(CHECKED_KEY_8362, WhaleListClean8362.encodeRemoved8362(checked.associateWith { "1" })).apply() } catch (_: Throwable) {}
        }, "whaleClean8362")
        t.isDaemon = true
        t.start()
    }

    /**
     * V5.0.7881 — what the smart-money stream subscribes to, in priority order:
     * the operator's traders first, then other ACTIVE wallets. Inactive seeds
     * (programs, exchanges, mints) are never streamed.
     */
    fun streamPriorityAddresses7881(): List<String> =
        com.lifecyclebot.engine.truth.OperatorWatchlist7881.prioritise(
            insiderWallets.values.filter { it.isActive }.map { it.address }
        )

    private fun loadCustomWallets() {
        prefs?.let { sp ->
            val json = sp.getString("custom_wallets", null) ?: return
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val wallet = InsiderWallet(
                        address = obj.getString("address"),
                        label = obj.getString("label"),
                        category = InsiderCategory.valueOf(obj.optString("category", "CUSTOM")),
                        description = obj.optString("description", ""),
                        isActive = obj.optBoolean("active", true),
                        addedAt = obj.optLong("added_at", System.currentTimeMillis())
                    )
                    insiderWallets[wallet.address] = wallet
                }
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "Failed to load custom wallets: ${e.message}")
            }
        }
    }

    private fun saveCustomWallets() {
        prefs?.edit()?.apply {
            val arr = JSONArray()
            insiderWallets.values
                .filter { it.category == InsiderCategory.CUSTOM }
                .forEach { w ->
                    arr.put(JSONObject().apply {
                        put("address", w.address)
                        put("label", w.label)
                        put("category", w.category.name)
                        put("description", w.description)
                        put("active", w.isActive)
                        put("added_at", w.addedAt)
                    })
                }
            putString("custom_wallets", arr.toString())
            apply()
        }
    }

    // ===============================================================================
    // PUBLIC API
    // ===============================================================================

    fun tracksWallet8506(address: String): Boolean = insiderWallets[address]?.isActive == true

    fun getTrackedWallets(): List<InsiderWallet> = insiderWallets.values.toList()

    fun getActiveWallets(): List<InsiderWallet> =
        insiderWallets.values.filter { it.isActive }

    fun getWalletsByCategory(category: InsiderCategory): List<InsiderWallet> =
        insiderWallets.values.filter { it.category == category }

    fun addCustomWallet(address: String, label: String, description: String = "") {
        val wallet = InsiderWallet(
            address = address,
            label = label,
            category = InsiderCategory.CUSTOM,
            description = description
        )
        insiderWallets[address] = wallet
        saveCustomWallets()
        ErrorLogger.info(TAG, "Added custom insider wallet: $label ($address)")
    }

    fun removeWallet(address: String) {
        insiderWallets.remove(address)
        holdingsCache.remove(address)
        recentTxCache.remove(address)
        saveCustomWallets()
    }

    fun toggleWallet(address: String) {
        insiderWallets[address]?.let {
            insiderWallets[address] = it.copy(isActive = !it.isActive)
            saveCustomWallets()
        }
    }

    fun setSignalCallback(callback: (InsiderSignal) -> Unit) {
        onInsiderSignalCallback = callback
    }

    // ===============================================================================
    // FETCH HOLDINGS (Solana RPC + Birdeye price enrichment)
    // ===============================================================================

    suspend fun fetchHoldings(walletAddress: String): CachedHoldings? = withContext(Dispatchers.IO) {
        // Check cache
        val cached = holdingsCache[walletAddress]
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < CACHE_TTL_MS) {
            return@withContext cached
        }

        try {
            val holdings = mutableListOf<TokenHolding>()

            // Fetch SPL token accounts (both Token and Token-2022 programs)
            for (program in listOf(TOKEN_PROGRAM, TOKEN_2022_PROGRAM)) {
                val tokenAccounts = rpcGetTokenAccounts(walletAddress, program) ?: run {   // V5.0.9732 — nobody answered: not an empty wallet
                    unansweredReads9732.incrementAndGet()
                    return@withContext null
                }
                tokenAccounts.forEach { account ->
                    val mint = account.mint       // V5.0.9216 — read from the response stream (TokenAccountsStream9216)
                    val uiAmount = account.uiAmount
                    val decimals = account.decimals

                    if (uiAmount > 0 && mint.isNotEmpty()) {
                        // Try to get price via Birdeye/DexScreener
                        val price = fetchTokenPrice(mint)
                        val symbol = resolveTokenSymbol(mint)

                        holdings.add(TokenHolding(
                            mint = mint,
                            symbol = symbol,
                            amount = uiAmount,
                            decimals = decimals,
                            usdValue = uiAmount * price,
                            pricePerToken = price
                        ))
                    }
                }
            }

            // Sort by USD value descending
            val sorted = holdings.sortedByDescending { it.usdValue }
            val totalUsd = sorted.sumOf { it.usdValue }
            val result = CachedHoldings(sorted, totalUsd, System.currentTimeMillis())
            holdingsCache[walletAddress] = result
            noteWorthHolding9732(walletAddress, sorted.asSequence().filter { it.usdValue > 100 }.map { it.mint }.toList(), result.fetchedAt)

            ErrorLogger.info(TAG, "Fetched ${sorted.size} holdings for ${insiderWallets[walletAddress]?.label ?: walletAddress}: \$${"%,.2f".format(totalUsd)}")
            return@withContext result
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Failed to fetch holdings for $walletAddress: ${e.message}")
            return@withContext null
        }
    }

    // ===============================================================================
    // FETCH RECENT TRANSACTIONS
    // ===============================================================================

    suspend fun fetchRecentTransactions(walletAddress: String, limit: Int = 20): CachedTransactions? = withContext(Dispatchers.IO) {
        // Check cache
        val cached = recentTxCache[walletAddress]
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < CACHE_TTL_MS) {
            return@withContext cached
        }

        try {
            val body = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "getSignaturesForAddress")
                put("params", JSONArray().apply {
                    put(walletAddress)
                    put(JSONObject().apply {
                        put("limit", limit)
                        put("commitment", "confirmed")
                    })
                })
            }

            val request = Request.Builder()
                .url(SOLANA_RPC)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                val respBody = response.body?.string()
                val json = JSONObject(respBody ?: "{}")
                val result = json.optJSONArray("result")

                val transactions = mutableListOf<WalletTransaction>()
                if (result != null) {
                    for (i in 0 until result.length()) {
                        val tx = result.getJSONObject(i)
                        transactions.add(WalletTransaction(
                            signature = tx.optString("signature", ""),
                            blockTime = tx.optLong("blockTime", 0),
                            success = tx.isNull("err"),
                            slot = tx.optLong("slot", 0)
                        ))
                    }
                }
                response.close()

                val cachedResult = CachedTransactions(transactions, System.currentTimeMillis())
                recentTxCache[walletAddress] = cachedResult

                ErrorLogger.info(TAG, "Fetched ${transactions.size} transactions for ${insiderWallets[walletAddress]?.label ?: walletAddress}")
                return@withContext cachedResult
            }
            response.close()
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Failed to fetch transactions: ${e.message}")
        }
        return@withContext null
    }

    // ===============================================================================
    // SIGNAL GENERATION - Feed into AI scoring
    // ===============================================================================

    /**
     * Scan all active insider wallets for new activity and generate signals.
     * Call this periodically from the bot's main loop.
     */
    // V5.9: previous holdings snapshot for delta-based signal detection
    private val prevHoldingsSnapshot = ConcurrentHashMap<String, Map<String, Double>>()

    // ── V5.0.9432 §THE_INSIDER_SNAPSHOT_IN_TWO_ARRAYS — owner, 11 Dec 15:04: "fix both of these" (GC blocked 61 %, heap at its
    //    512 MB cap). The heap map (10:26) names InsiderWalletTracker.prevHoldingsSnapshot 11.0 MB: per watched wallet, every
    //    holding of its last scan as a LinkedHashMap entry with a boxed Double and the mint String parsed from that scan. The
    //    snapshot is only read back by mint (prevMap[mint]) and walked for its mints (full exits), so it is now kept as one
    //    sorted mint array (each mint the shared IdPool9029 String) and one double array: the same reads, the same signals. ──
    internal class Holdings9432(private val mints: Array<String>, private val amounts: DoubleArray) : AbstractMap<String, Double>() {
        override val size: Int get() = mints.size
        override fun containsKey(key: String): Boolean = java.util.Arrays.binarySearch(mints, key) >= 0
        override fun get(key: String): Double? = java.util.Arrays.binarySearch(mints, key).let { if (it >= 0) amounts[it] else null }
        override val keys: Set<String> get() = object : AbstractSet<String>() {
            override val size: Int get() = mints.size
            override fun iterator(): Iterator<String> = mints.iterator()
            override fun contains(element: String): Boolean = containsKey(element)
        }
        override val entries: Set<Map.Entry<String, Double>>
            get() = mints.indices.mapTo(LinkedHashSet()) { java.util.AbstractMap.SimpleImmutableEntry(mints[it], amounts[it]) }
    }

    /** Pure (V5.0.9432): [holdings] as a sorted-array map with pooled mint Strings. */
    internal fun compact9432(holdings: Map<String, Double>): Map<String, Double> {
        val mints = holdings.keys.map { com.lifecyclebot.engine.truth.IdPool9029.canon9029(it) }.sorted().toTypedArray()
        return Holdings9432(mints, DoubleArray(mints.size) { holdings.getValue(mints[it]) })
    }

    // ── V5.0.8305 §SINGLE_FLIGHT_SCAN ──
    // Every Helius smart-money push (HeliusEnhancedWS, processed commitment: one frame per tracked-wallet transaction)
    // launched a full scan of every insider wallet: getTokenAccountsByOwner (jsonParsed, both token programs — MBs for a
    // whale) plus a price lookup per holding. Holdings are cached only after a scan completes, so a burst of pushes ran
    // dozens of identical scans at once, each holding its account dumps and JSON trees (the 5.0.8302 OOM came on the push
    // socket's reader thread). One scan runs at a time and not again within the holdings TTL (a scan inside the TTL reads
    // the cached holdings and can find no delta, so nothing is lost); the rest are counted as coalesced.
    private val scanInFlight8305 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastScanStartMs8305 = 0L
    private val scansRun8305 = java.util.concurrent.atomic.AtomicLong(0L)
    private val scansCoalesced8305 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: may a scan start now? Not while one runs, and not within [CACHE_TTL_MS] of the last start. */
    fun scanAdmit8305(inFlight: Boolean, lastStartMs: Long, nowMs: Long): Boolean =
        !inFlight && (lastStartMs <= 0L || nowMs - lastStartMs >= CACHE_TTL_MS)

    suspend fun scanForSignals(): List<InsiderSignal> {
        val now = System.currentTimeMillis()
        if (!scanAdmit8305(scanInFlight8305.get(), lastScanStartMs8305, now) || !scanInFlight8305.compareAndSet(false, true)) {
            scansCoalesced8305.incrementAndGet()
            return emptyList()
        }
        lastScanStartMs8305 = now
        scansRun8305.incrementAndGet()
        return try { scanForSignalsInner8305() } finally { scanInFlight8305.set(false) }
    }

    /** V5.0.8305 — resident entries for the memory census: cached holdings rows + cached prices / symbols. */
    fun memCount8305(): Int = holdingsCache.values.sumOf { it.holdings.size } + tokenPriceCache.size + tokenSymbolCache.size +
        prevHoldingsSnapshot.values.sumOf { it.size }

    /**
     * V5.0.8309 — MemoryGuard7977 (registry trim). Holdings and transaction caches past their 60 s TTL are dead weight
     * between scans (a scan refetches them; a whale's holdings list is thousands of rows), so they go at any pressure.
     * Under HARD / CRITICAL the per-mint price and symbol caches go too (re-read on demand). The previous-holdings
     * snapshot is never touched: it is the baseline the next scan's delta is measured against.
     */
    fun trim8309(hard: Boolean, nowMs: Long = System.currentTimeMillis()): Int {
        val before = memCount8305() + recentTxCache.values.sumOf { it.transactions.size }
        holdingsCache.entries.removeIf { nowMs - it.value.fetchedAt > CACHE_TTL_MS }
        recentTxCache.entries.removeIf { nowMs - it.value.fetchedAt > CACHE_TTL_MS }
        if (hard) { tokenPriceCache.clear(); tokenSymbolCache.clear() }
        else if (tokenSymbolCache.size > TOKEN_PRICE_CACHE_MAX_8305) tokenSymbolCache.clear()
        return (before - memCount8305() - recentTxCache.values.sumOf { it.transactions.size }).coerceAtLeast(0)
    }

    /** V5.0.8309 — census estimate: holdings rows ~120 B, snapshot rows ~90 B, price / symbol rows ~110 B, tx rows ~110 B. */
    fun estBytes8309(): Long =
        holdingsCache.values.sumOf { it.holdings.size.toLong() } * 120L + prevHoldingsSnapshot.values.sumOf { it.size.toLong() } * 90L +
            (tokenPriceCache.size + tokenSymbolCache.size).toLong() * 110L + recentTxCache.values.sumOf { it.transactions.size.toLong() } * 110L

    private val unansweredReads9732 = java.util.concurrent.atomic.AtomicLong(0L)
    private val baselines9732 = java.util.concurrent.atomic.AtomicLong(0L)
    fun scanLine8305(): String = "insiderScan8305[run=${scansRun8305.get()} coalesced=${scansCoalesced8305.get()} inFlight=${scanInFlight8305.get()} " +
        "unanswered9732=${unansweredReads9732.get()} baselines9732=${baselines9732.get()} scored9732=${worthHolding9732.size}]"

    private suspend fun scanForSignalsInner8305(): List<InsiderSignal> = withContext(Dispatchers.IO) {
        val signals = mutableListOf<InsiderSignal>()

        getActiveWallets().forEach { wallet ->
            try {
                val current = fetchHoldings(wallet.address) ?: return@forEach
                val currentMap = current.holdings.associate { it.mint to it.amount }
                // V5.0.9732 (R029) — the first look at a wallet after a start is its baseline: what it already held was not bought now
                val prevMap    = prevHoldingsSnapshot[wallet.address] ?: run {
                    prevHoldingsSnapshot[wallet.address] = compact9432(currentMap)
                    baselines9732.incrementAndGet()
                    return@forEach
                }

                val confidence = when (wallet.category) {
                    InsiderCategory.POLITICAL  -> 85
                    InsiderCategory.SMART_MONEY -> 75
                    InsiderCategory.CUSTOM     -> 60
                }

                // NEW or changed positions
                currentMap.forEach { (mint, amount) ->
                    val prev    = prevMap[mint] ?: 0.0
                    val holding = current.holdings.find { it.mint == mint } ?: return@forEach
                    if (holding.usdValue < 500) return@forEach

                    when {
                        prev == 0.0 -> signals.add(InsiderSignal(
                            walletLabel = wallet.label, walletAddress = wallet.address,
                            category = wallet.category, tokenSymbol = holding.symbol,
                            tokenMint = mint, action = "NEW_POSITION",
                            usdValue = holding.usdValue, timestamp = System.currentTimeMillis(),
                            confidence = (confidence + 10).coerceAtMost(95)
                        )).also { ErrorLogger.info(TAG, "🔍 NEW: ${wallet.label} opened ${holding.symbol} (\$${holding.usdValue.toInt()})") }

                        amount > prev * 1.25 -> signals.add(InsiderSignal(
                            walletLabel = wallet.label, walletAddress = wallet.address,
                            category = wallet.category, tokenSymbol = holding.symbol,
                            tokenMint = mint, action = "ACCUMULATION",
                            usdValue = holding.usdValue, timestamp = System.currentTimeMillis(),
                            confidence = confidence
                        ))

                        amount < prev * 0.75 -> signals.add(InsiderSignal(
                            walletLabel = wallet.label, walletAddress = wallet.address,
                            category = wallet.category, tokenSymbol = holding.symbol,
                            tokenMint = mint, action = "DISTRIBUTION",
                            usdValue = holding.usdValue, timestamp = System.currentTimeMillis(),
                            confidence = confidence
                        ))
                    }
                }

                // Full exits
                prevMap.keys.filter { it !in currentMap }.forEach { mint ->
                    val sym = tokenSymbolCache[mint] ?: (mint.take(4) + "..")
                    signals.add(InsiderSignal(
                        walletLabel = wallet.label, walletAddress = wallet.address,
                        category = wallet.category, tokenSymbol = sym,
                        tokenMint = mint, action = "SELL",
                        usdValue = 0.0, timestamp = System.currentTimeMillis(),
                        confidence = confidence
                    ))
                    ErrorLogger.info(TAG, "🚨 EXIT: ${wallet.label} closed $sym")
                }

                prevHoldingsSnapshot[wallet.address] = compact9432(currentMap)   // V5.0.9432 — two arrays, pooled mints
                kotlinx.coroutines.delay(150)
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "Signal scan error for ${wallet.label}: ${e.message}")
            }
        }

        // Fire callbacks for high-value signals
        signals.filter { it.usdValue > 5_000 || it.action == "NEW_POSITION" }.forEach { signal ->
            onInsiderSignalCallback?.invoke(signal)
        }

        return@withContext signals
    }

    /**
     * V5.0.8361 — owner: "the trump wallet etc only need a big buy or big sell signal". HeliusCadence8361 calls this only
     * for a move that cleared its size threshold (the wallet's own SOL leg / fresh-priced notional, read from the push);
     * smaller moves never reach here. The signal goes to the existing consumer (notification + InsiderCopyEngine).
     * [usd] 0 = notional unknown (no fresh SOL price) — never estimated.
     */
    fun emitBigMove8361(walletAddress: String, mint: String, isBuy: Boolean, sol: Double, usd: Double) {
        val w = insiderWallets[walletAddress] ?: return
        if (mint.length < 30) return
        val confidence = when (w.category) {
            InsiderCategory.POLITICAL -> 85
            InsiderCategory.SMART_MONEY -> 75
            InsiderCategory.CUSTOM -> 60
        }
        val action = if (isBuy) "WHALE_BIG_BUY_8361" else "WHALE_BIG_SELL_8361"
        val signal = InsiderSignal(
            walletLabel = w.label, walletAddress = w.address, category = w.category,
            tokenSymbol = resolveTokenSymbol(mint), tokenMint = mint, action = action,
            usdValue = if (usd.isFinite() && usd > 0.0) usd else 0.0, timestamp = System.currentTimeMillis(),
            confidence = confidence,
        )
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc(action)
            com.lifecyclebot.engine.ForensicLogger.lifecycle(action, "wallet=${w.label} mint=${mint.take(10)} sol=${"%.2f".format(sol)} usd=${usd.toLong()}")
        } catch (_: Throwable) {}
        try { onInsiderSignalCallback?.invoke(signal) } catch (_: Throwable) {}
    }

    /** V5.0.9732 — the mints one wallet held over $100 at [atMs], sorted. */
    internal class Worth9732(private val mints: Array<String>, private val atMs: Long) {
        fun holds(mint: String, nowMs: Long): Boolean =
            nowMs - atMs in 0L..WORTH_MAX_AGE_MS_9732 && java.util.Arrays.binarySearch(mints, mint) >= 0
    }
    internal const val WORTH_MAX_AGE_MS_9732 = 15L * 60_000L
    private val worthHolding9732 = ConcurrentHashMap<String, Worth9732>()
    internal fun worthOf9732(mints: Collection<String>, atMs: Long): Worth9732 =
        Worth9732(mints.map { com.lifecyclebot.engine.truth.IdPool9029.canon9029(it) }.distinct().sorted().toTypedArray(), atMs)
    private fun noteWorthHolding9732(address: String, mints: Collection<String>, atMs: Long) { worthHolding9732[address] = worthOf9732(mints, atMs) }

    /**
     * Get the insider signal score for a given token mint.
     * Returns 0-100 based on how many tracked insiders hold it.
     */
    fun getInsiderScore(tokenMint: String): Int {
        var score = 0
        // V5.0.9732 (R039) §WHAT_A_TRADER_HOLDS_IS_REMEMBERED_BETWEEN_SCANS — phone, 25 Dec (5.0.9729): INSIDER_WALLET_SCORE took 34.9 ms
        // and was skipped 231 times: it walked 44,142 holdings for each coin. Those rows are also dropped 60 s after a scan and
        // the scan runs every five minutes, so between scans every coin read as held by no tracked trader. The mints a wallet
        // holds over $100 are now kept sorted, one lookup a wallet, until its next good read or [WORTH_MAX_AGE_MS_9732].
        val now9732 = System.currentTimeMillis()
        worthHolding9732.forEach { (address, held) ->
            val wallet = insiderWallets[address] ?: return@forEach
            if (!wallet.isActive) return@forEach

            if (held.holds(tokenMint, now9732)) {
                score += when (wallet.category) {
                    InsiderCategory.POLITICAL -> 30
                    InsiderCategory.SMART_MONEY -> 20
                    InsiderCategory.CUSTOM -> 10
                }
            }
        }
        return score.coerceAtMost(100)
    }

    // ===============================================================================
    // SOLANA RPC HELPERS
    // ===============================================================================

    // V5.0.9216 — the response is decoded from the stream (was: the whole body as a String, then an org.json tree; 7.5 MB for one
    //   wallet on 3 Dec). Only accounts holding a balance come back.
    /**
     * V5.0.9732 (R028, R018) §A_REFUSED_READ_IS_NOT_AN_EMPTY_WALLET — phone, 25 Dec (5.0.9729): this tracker wrote 78,938 log rows in
     * 20 minutes and six scans. A read the node refused came back as an empty list, so every token the trader held was reported
     * closed, and the next good read reported every holding over $500 as newly opened: a copy buy at up to 95 confidence for a
     * coin nobody had bought. Null now means nobody answered; the wallet keeps its last snapshot. The read also asks the node's
     * shared limiter (KeylessRpc8359) first, as our own wallet's reads do: it went around it, and a node that limits us is what
     * turns the bot wallet-blind.
     */
    private suspend fun rpcGetTokenAccounts(owner: String, programId: String): List<com.lifecyclebot.network.TokenAccountsStream9216.Holding>? = withContext(Dispatchers.IO) {
        if (!com.lifecyclebot.network.KeylessRpc8359.beforeCall8359(SOLANA_RPC)) return@withContext null
        var results: List<com.lifecyclebot.network.TokenAccountsStream9216.Holding>? = null
        try {
            val body = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "getTokenAccountsByOwner")
                put("params", JSONArray().apply {
                    put(owner)
                    put(JSONObject().put("programId", programId))
                    put(JSONObject().put("encoding", "jsonParsed"))
                })
            }

            val request = Request.Builder()
                .url(SOLANA_RPC)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val stream = if (response.isSuccessful) response.body?.byteStream() else null
                if (stream != null) results = com.lifecyclebot.network.TokenAccountsStream9216.readAnswered9732(stream)
                // an RPC error inside a 200 carries no result; the limiter hears of it as a refusal
                com.lifecyclebot.network.KeylessRpc8359.afterCall8359(SOLANA_RPC, response.code, if (stream != null && results == null) 429 else 0)
            }
        } catch (e: Exception) {
            results = null
            com.lifecyclebot.network.KeylessRpc8359.afterCall8359(SOLANA_RPC, 0)
            ErrorLogger.debug(TAG, "RPC getTokenAccountsByOwner error: ${e.message}")
        }
        return@withContext results
    }

    // ===============================================================================
    // PRICE + SYMBOL RESOLUTION (Birdeye/DexScreener)
    // ===============================================================================

    private val tokenPriceCache = ConcurrentHashMap<String, Double>()
    private val tokenSymbolCache = ConcurrentHashMap<String, String>()

    // Well-known token symbols
    private val KNOWN_TOKENS = mapOf(
        "So11111111111111111111111111111111111111112" to "SOL",
        "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v" to "USDC",
        "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB" to "USDT",
        "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN" to "TRUMP",
        "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN" to "JUP",
        "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263" to "BONK",
        "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm" to "WIF",
        "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3" to "PYTH",
        "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB" to "TSLAx",
        "XsbEhLAtcf6HdfpFZ5xEMdqW8nfAvcsP5bdudRLJzJp" to "AAPLx",
        "Xsc9qvGR1efVDFGLrVsmkzv3qi45LTBjeUKSPmx9qEh" to "NVDAx",
        "Xsa62P5mvPszXL1krVUnU5ar38bBSVcWAB6fmPCo5Zu" to "METAx",
        "XsCPL9dNWBMvFtTmwcCA5v3xWPSMEBCszbQdiLLq6aN" to "GOOGLx",
        "Xs3eBt7uRfJX8QUs4suhyU8p2M6DoUDrJyWBa8LLZsg" to "AMZNx",
        "XspzcW1PRtgf6Wj92HCiZdjzKCyFekVD8P5Ueh3dRMX" to "MSFTx",
        "Xs7ZdzSHLU9ftNJsii5fCeJhoRWSC32SQGzGQtePxNu" to "COINx",
    )

    // V5.0.8305 — prices are cached per mint for the process (never refreshed); a whale's dust and spam tokens grew it
    // without bound. Past the cap it starts over (a cleared price is simply fetched again).
    private const val TOKEN_PRICE_CACHE_MAX_8305 = 3_000

    private fun putPrice8305(mint: String, price: Double) {
        if (tokenPriceCache.size >= TOKEN_PRICE_CACHE_MAX_8305) tokenPriceCache.clear()
        tokenPriceCache[mint] = price
    }

    private suspend fun fetchTokenPrice(mint: String): Double {
        tokenPriceCache[mint]?.let { return it }

        // Try Birdeye
        val birdeyePrice = BirdeyeOracle.getPriceByAddress(mint)
        if (birdeyePrice != null && birdeyePrice > 0) {
            putPrice8305(mint, birdeyePrice)
            return birdeyePrice
        }

        // Try DexScreener
        val dexPrice = DexScreenerOracle.getPriceByAddress(mint)
        if (dexPrice != null && dexPrice > 0) {
            putPrice8305(mint, dexPrice)
            return dexPrice
        }

        return 0.0
    }

    private fun resolveTokenSymbol(mint: String): String {
        KNOWN_TOKENS[mint]?.let { return it }
        tokenSymbolCache[mint]?.let { return it }
        // Truncated address as fallback
        return mint.take(4) + ".." + mint.takeLast(4)
    }

    // ===============================================================================
    // STATS
    // ===============================================================================

    fun getStats(): Map<String, Any> {
        return mapOf(
            "total_wallets" to insiderWallets.size,
            "active_wallets" to getActiveWallets().size,
            "political" to getWalletsByCategory(InsiderCategory.POLITICAL).size,
            "smart_money" to getWalletsByCategory(InsiderCategory.SMART_MONEY).size,
            "custom" to getWalletsByCategory(InsiderCategory.CUSTOM).size,
            "cached_holdings" to holdingsCache.size,
            "cached_transactions" to recentTxCache.size
        )
    }

    /**
     * V5.0.7028 — cached portfolio total per wallet, address -> USD.
     *
     * Read-only and NETWORK-FREE: the Insiders exposure graph draws from this,
     * and a chart that triggers a fetch every time it lays out would put the
     * screen's decoration on the same rate budget as its data. A wallet whose
     * holdings have never been fetched is simply absent, so the graph can draw
     * nothing rather than a placeholder line — an exposure chart with an
     * invented bar claims a position the operator does not hold.
     */
    fun cachedTotalsSnapshot7028(): Map<String, Double> =
        holdingsCache.entries.associate { it.key to it.value.totalUsdValue }

    fun clearCache() {
        holdingsCache.clear()
        recentTxCache.clear()
        tokenPriceCache.clear()
    }
}
