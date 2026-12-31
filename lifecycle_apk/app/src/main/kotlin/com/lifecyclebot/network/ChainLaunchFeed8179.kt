package com.lifecyclebot.network

import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8179 §LAUNCHES_ACROSS_ALL_OF_SOLANA.
 *
 * Discovery was pump.fun's create stream (PumpPortal) plus polling (MarketSweep7297: GeckoTerminal / DexScreener /
 * Jupiter). A pool created on Raydium or Meteora reached the bot only when an aggregator listed it, minutes later, and
 * PumpPortal refuses its trade stream without a funded key. This feed listens to the chain itself on the user's Helius
 * key: one bounded standard WebSocket, one `logsSubscribe {mentions:[address]}` per pool-creation program at
 * "confirmed" commitment. A notification is processed only when the target program itself logged its pool-creation
 * instruction (the program-invoke stack attributes every `Program log:` line), so a swap never costs a fetch. Each match
 * is read once (single-flight, paced, bounded queue) with getTransaction(jsonParsed) and becomes a [Launch8179]: the new
 * mint (SOL/USDC/USDT never are), its quote, pool, venue, slot, block time and the quote reserve the pool was seeded with.
 *
 * Every discovery enters the SAME protected intake as every other source (BotService.chainLaunchIntake8179 ->
 * admitProtectedMemeIntake), so authority proofs, Token-2022 checks, rug / sell-route / liquidity checks, FDG and lane
 * gates all run as for any other candidate. Nothing here admits, sizes or trades.
 *
 * Birth: when the pool-creation transaction also initialised the new mint (LaunchLab, DBC: the token is created with its
 * pool) the block time IS the token's birth (AdmissionBirth8144.noteChainMintInit8179, a direct witness). Any other pool
 * only proves the token existed then (a floor: AdmissionBirth8144.notePairCreated8169 classifies it), and the birth
 * hydrator is asked for the mint's oldest signature — a pool on an old token never makes it young.
 *
 * Phone bounds: a stream that delivers more than [GOVERNOR_MAX_PER_WINDOW] notifications in [GOVERNOR_WINDOW_MS] is a
 * swap firehose for this device, so it is unsubscribed and parked (30 min, doubling to 4 h); the whole feed stands down
 * while the day's Helius budget is spent (HeliusCreditEconomy7881.overBudget8066). Raydium AMM v4 and CPMM are heard
 * through their pool-creation fee accounts (mentioned only by pool creation), not their swap-heavy program ids.
 * Discoveries per minute, the fetch queue, and every dedup map are bounded; nothing runs on the main thread.
 *
 * Indexer cover for parked streams: every tick also asks Codex (ChartSources7955's key, slot and backoff) for the newest
 * Solana tokens (filterTokens ranked by createdAt). Those enter the same intake as CODEX_NEW_<VENUE> under the same
 * dedup and their own per-minute cap; Codex's createdAt is an indexer's claim, so it only asks the birth hydrator for the
 * mint's oldest signature and is never recorded as a birth.
 *
 * Trade tape without PumpPortal: HeliusWebSocket's per-mint stream already decodes pump.fun's TradeEvent for the mints
 * it watches; it hands the raw event here ([onHeliusTradeEvent8179]) so the swap also carries LaunchEvidence8136 swap
 * provenance and the curve reserves the event states (CurveReserves7951). The trade tape itself is already fed by
 * DataOrchestrator (ProofDataSwapTape8144) and is not fed twice.
 */
object ChainLaunchFeed8179 {

    enum class Venue8179(val source: String, val dexId: String) {
        RAYDIUM("CHAIN_LAUNCH_RAYDIUM", "raydium"),
        METEORA("CHAIN_LAUNCH_METEORA", "meteora"),
        PUMPSWAP("CHAIN_LAUNCH_PUMPSWAP", "pumpswap"),
        OTHER("CHAIN_LAUNCH_OTHER", "other"),   // V5.0.8179 — indexer launches on any other Solana venue
    }

    /**
     * One pool-creation program. [mention] is the address the subscription filters on (the program id, or an account
     * only pool creation touches). [instructions] are Anchor names logged as "Program log: Instruction: <name>";
     * [rawPrefixes] are non-Anchor log prefixes after "Program log: " (Raydium AMM v4's "initialize2: ...").
     * [curve] = a bonding-curve venue whose real quote reserve is zero at birth by construction.
     */
    data class Target8179(
        val key: String,
        val programId: String,
        val mention: String,
        val venue: Venue8179,
        val curve: Boolean,
        val instructions: Set<String>,
        val rawPrefixes: List<String> = emptyList(),
    )

    /** Account positions of the pool and its two mints in a creation instruction (IDL order). */
    data class Layout8179(val pool: Int, val mintA: Int, val mintB: Int)

    /** One pool created on chain. [quoteReserve] is in the quote's UI units (NaN = not readable). */
    data class Launch8179(
        val mint: String,
        val quoteMint: String,
        val pool: String,
        val venue: Venue8179,
        val target: String,
        val instruction: String,
        val signature: String,
        val slot: Long,
        val blockTimeMs: Long,
        val quoteReserve: Double,
        val mintInitInTx: Boolean,
        val curve: Boolean,
        /** An indexer's liquidity figure (USD) for a polled token; NaN for a chain-read launch. */
        val reserveUsd: Double = Double.NaN,
        /** Intake source when it is not the venue's chain label (CODEX_NEW_<VENUE>). */
        val sourceOverride: String = "",
        /** False for an indexer's report: [blockTimeMs] is then a hint for the birth hydrator, never a recorded witness. */
        val chainProven: Boolean = true,
    ) {
        val source: String get() = sourceOverride.ifBlank { venue.source }
    }

    /** pump.fun TradeEvent (Anchor event in a "Program data:" line). Reserves in SOL / whole tokens; real* NaN on old events. */
    data class TradeEvent8179(
        val mint: String,
        val sol: Double,
        val tokens: Double,
        val isBuy: Boolean,
        val user: String,
        val timestampSec: Long,
        val virtualSol: Double,
        val virtualTokens: Double,
        val realSol: Double,
        val realTokens: Double,
        /** V5.0.8952 — the curve's quote: "SOL", "USDC" or "PUMP" (a pump.fun coin); SOL-side fields are SOL either way. */
        val quote8952: String = QuoteTruth8952.SOL,
        /** V5.0.8952 — the quote mint the event named ("" for an event older than the quote-mint upgrade). */
        val quoteMint8952: String = "",
        /** V5.0.9106 — the fees this trade's own event states (CurveFees9106); null when its bytes carry none. */
        val fees9106: CurveFees9106.Stated9106? = null,
        /** V5.0.9726 — the program's own `mayhem_mode` on this trade; null when the event predates it. */
        val mayhem9726: Boolean? = null,
    )

    // Read-only parsed messages and log metadata support legacy, v0 and v1.
    // V5.0.9728 — and so do this wallet's own reads (balances by owner and mint, whatever the message's version). Six reads still
    // said 0: a node answers those with error -32015 for a v1 transaction (24 Dec: 4 of 7 launches read were v1), so the first
    // buyers of a launch, a buy's receipt and a sale's proceeds read as "no answer". One constant for every read.
    internal const val MARKET_TX_VERSION_9101 = 1
    const val WSOL_8179 = SolanaSwapEvidence8506.WSOL
    const val USDC_8179 = SolanaSwapEvidence8506.USDC
    const val USDT_8179 = SolanaSwapEvidence8506.USDT
    private val QUOTE_MINTS_8179: Set<String> = setOf(WSOL_8179, USDC_8179, USDT_8179)

    const val RAYDIUM_AMM_V4_8179 = "675kPX9MHTjS2zt1qfr1NYHuzeLXfQM9H24wFSUt1Mp8"
    private const val RAYDIUM_CPMM_8179 = "CPMMoo8L3F4NbTegBCKVNunggL7H1ZpdTHKxQB5qKP1C"
    // V5.0.8738 — the real LaunchLab id (docs.raydium.io/reference/program-addresses). It read "...eAd3gNb7J", an address
    // no transaction mentions: notes{RAY_LAUNCHLAB=0} in every capture — no bonk.fun / LaunchLab coin was ever heard at birth.
    internal const val RAYDIUM_LAUNCHLAB_8179 = "LanMV9sAd7wArD4vJFi2qDdfnVhFxYSUg6eADduJ3uj"
    private const val METEORA_DLMM_8179 = "LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo"
    private const val METEORA_DAMM_V1_8179 = "Eo7WjKq67rjJQSZxS6z3YkapzY3eMj6Xy8X5EQVn5UaB"
    private const val METEORA_DAMM_V2_8179 = "cpamdpZCGKUy5JxQXB4dcpGPiikHawvSWAd6mEn1sGG"
    private const val METEORA_DBC_8179 = "dbcij3LWUppWqq96dh6gJWwBifmcGfLSB5D4DuSMaqN"
    const val PUMPSWAP_AMM_8179 = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
    /**
     * V5.0.8885 (plan W11) — two more bonding-curve launchpads heard at birth. Moonshot (DEX Screener's, now Moonit):
     * MoonCVVNZFSYkqNXP6bxHLPL6QQJiMagDL3qcqUQTrG (carbon-moonshot-decoder lib.rs PROGRAM_ID), new tokens by its
     * "tokenMint" instruction (Bitquery Moonshot API's new-token filter: Method is "tokenMint"). Boop:
     * boop8hVGQGqehUK2iVEMEnMrL5RbjywRzHKBmBE7ry4 (carbon-boop-decoder lib.rs PROGRAM_ID), new tokens by "create_token"
     * (Bitquery Boop Fun API). Anchor logs an instruction as "Instruction: <PascalCase name>". Both curves hold their quote as
     * native SOL, so there is no WSOL vault pair to read: the launch is the one mint the creation itself initialised
     * ([NATIVE_SOL_CURVES_8885]).
     */
    internal const val MOONSHOT_8885 = "MoonCVVNZFSYkqNXP6bxHLPL6QQJiMagDL3qcqUQTrG"
    internal const val BOOP_8885 = "boop8hVGQGqehUK2iVEMEnMrL5RbjywRzHKBmBE7ry4"
    internal val NATIVE_SOL_CURVES_8885: Set<String> = setOf("MOONSHOT", "BOOP")
    /** Raydium SDK FEE_DESTINATION_ID (AMM v4 create-pool fee) and CREATE_CPMM_POOL_FEE_ACC: touched only by pool creation. */
    private const val RAYDIUM_V4_CREATE_FEE_8179 = "7YttLkHDoNj9wyDur5pM1ejNaAvT9X4eqaYcHQqtj2G5"
    private const val RAYDIUM_CPMM_CREATE_FEE_8179 = "DNXgeM9EiiaAbaWvwjHj9fQQLAX5ZsfHyvmYUNRAdNC8"

    val TARGETS_8179: List<Target8179> = listOf(
        Target8179("RAY_V4", RAYDIUM_AMM_V4_8179, RAYDIUM_V4_CREATE_FEE_8179, Venue8179.RAYDIUM, false, emptySet(), listOf("initialize2")),
        Target8179("RAY_CPMM", RAYDIUM_CPMM_8179, RAYDIUM_CPMM_CREATE_FEE_8179, Venue8179.RAYDIUM, false, setOf("Initialize", "InitializeWithPermission")),
        Target8179("RAY_LAUNCHLAB", RAYDIUM_LAUNCHLAB_8179, RAYDIUM_LAUNCHLAB_8179, Venue8179.RAYDIUM, true, setOf("Initialize", "InitializeV2", "InitializeWithToken2022")),
        Target8179("MET_DLMM", METEORA_DLMM_8179, METEORA_DLMM_8179, Venue8179.METEORA, false, setOf(
            "InitializeLbPair", "InitializeLbPair2", "InitializeCustomizablePermissionlessLbPair",
            "InitializeCustomizablePermissionlessLbPair2", "InitializePermissionLbPair",
        )),
        Target8179("MET_DAMM_V1", METEORA_DAMM_V1_8179, METEORA_DAMM_V1_8179, Venue8179.METEORA, false, setOf(
            "InitializePermissionlessPool", "InitializePermissionlessPoolWithFeeTier",
            "InitializePermissionlessConstantProductPoolWithConfig", "InitializePermissionlessConstantProductPoolWithConfig2",
            "InitializeCustomizablePermissionlessConstantProductPool",
        )),
        Target8179("MET_DAMM_V2", METEORA_DAMM_V2_8179, METEORA_DAMM_V2_8179, Venue8179.METEORA, false, setOf(
            "InitializePool", "InitializeCustomizablePool", "InitializePoolWithDynamicConfig",
        )),
        Target8179("MET_DBC", METEORA_DBC_8179, METEORA_DBC_8179, Venue8179.METEORA, true, setOf(
            "InitializeVirtualPoolWithSplToken", "InitializeVirtualPoolWithToken2022",
        )),
        Target8179("PUMPSWAP", PUMPSWAP_AMM_8179, PUMPSWAP_AMM_8179, Venue8179.PUMPSWAP, false, setOf("CreatePool")),
        Target8179("MOONSHOT", MOONSHOT_8885, MOONSHOT_8885, Venue8179.OTHER, true, setOf("TokenMint")),   // V5.0.8885
        Target8179("BOOP", BOOP_8885, BOOP_8885, Venue8179.OTHER, true, setOf("CreateToken")),             // V5.0.8885
    )

    // V5.0.9723 — pump.fun's launches and graduations, read from the chain for free (OwnFeed9723). Kept apart from TARGETS_8179,
    // which the validator feed also subscribes: these two are read whole from their logs and never fetched.
    private val PUMP_LAUNCHES_9723 = Target8179("PUMP_LAUNCHES", HeliusCurveTape8354.PUMP_PROGRAM_8354, OwnFeed9723.PUMP_MINT_AUTHORITY, Venue8179.OTHER, true, emptySet())
    private val PUMP_GRADUATIONS_9723 = Target8179("PUMP_GRADUATIONS", HeliusCurveTape8354.PUMP_PROGRAM_8354, OwnFeed9723.PUMP_MIGRATOR, Venue8179.OTHER, true, emptySet())
    private val STREAMS_9723: List<Target8179> = listOf(PUMP_LAUNCHES_9723, PUMP_GRADUATIONS_9723) + TARGETS_8179

    /**
     * Account positions per "TARGET|instruction" from each program's IDL. An instruction not listed here, or a layout
     * whose two accounts are not both mints seen in the transaction, falls back to the vault-pair read
     * ([vaultPairMint8179]) — a wrong index can never promote an LP or position mint.
     */
    private val LAYOUTS_8179: Map<String, Layout8179> = mapOf(
        "RAY_V4|initialize2" to Layout8179(4, 8, 9),
        "RAY_CPMM|Initialize" to Layout8179(3, 4, 5),
        "RAY_LAUNCHLAB|Initialize" to Layout8179(5, 6, 7),
        "RAY_LAUNCHLAB|InitializeV2" to Layout8179(5, 6, 7),
        "RAY_LAUNCHLAB|InitializeWithToken2022" to Layout8179(5, 6, 7),
        "MET_DLMM|InitializeLbPair" to Layout8179(0, 2, 3),
        "MET_DLMM|InitializeLbPair2" to Layout8179(0, 2, 3),
        "MET_DLMM|InitializeCustomizablePermissionlessLbPair" to Layout8179(0, 2, 3),
        "MET_DLMM|InitializeCustomizablePermissionlessLbPair2" to Layout8179(0, 2, 3),
        "MET_DAMM_V1|InitializePermissionlessPool" to Layout8179(0, 2, 3),
        "MET_DAMM_V1|InitializePermissionlessPoolWithFeeTier" to Layout8179(0, 2, 3),
        "MET_DAMM_V2|InitializePool" to Layout8179(6, 8, 9),
        "MET_DAMM_V2|InitializeCustomizablePool" to Layout8179(5, 7, 8),
        "MET_DBC|InitializeVirtualPoolWithSplToken" to Layout8179(5, 3, 4),
        "MET_DBC|InitializeVirtualPoolWithToken2022" to Layout8179(5, 3, 4),
        "PUMPSWAP|CreatePool" to Layout8179(0, 3, 4),
    )

    internal fun layout8179(target: String, instruction: String): Layout8179? = LAYOUTS_8179["$target|$instruction"]

    // ── pure: log filter ──

    /**
     * Pure: the pool-creation instruction [t]'s own program logged in [logs], or null. Each "Program log:" line is
     * attributed to the program on top of the invoke stack ("Program X invoke [n]" / "Program X success|failed"), so an
     * "Instruction: Initialize" logged by another program in the same transaction, or a swap, never matches.
     */
    fun creationInstruction8179(t: Target8179, logs: List<String>): String? {
        val stack = ArrayList<String>(8)
        for (line in logs) {
            if (line.startsWith("Program log: ")) {
                if (stack.isEmpty() || stack[stack.size - 1] != t.programId) continue
                val body = line.substring(13)
                if (body.startsWith("Instruction: ")) {
                    val name = body.substring(13).trim()
                    if (name in t.instructions) return name
                    continue
                }
                for (p in t.rawPrefixes) if (body.startsWith(p)) return p
                continue
            }
            if (!line.startsWith("Program ") || line.startsWith("Program data:") || line.startsWith("Program return:")) continue
            val parts = line.split(' ')
            if (parts.size < 3) continue
            when {
                parts[2] == "invoke" -> stack.add(parts[1])
                parts[2] == "success" || parts[2].startsWith("failed") -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            }
        }
        return null
    }

    // ── pure: transaction read ──

    private fun isNull8179(o: Any?): Boolean = o == null || o == JSONObject.NULL

    private fun instructionsOf8179(tx: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val top = tx.optJSONObject("transaction")?.optJSONObject("message")?.optJSONArray("instructions")
        if (top != null) for (i in 0 until top.length()) top.optJSONObject(i)?.let { out.add(it) }
        val inner = tx.optJSONObject("meta")?.optJSONArray("innerInstructions")
        if (inner != null) for (i in 0 until inner.length()) {
            val arr = inner.optJSONObject(i)?.optJSONArray("instructions") ?: continue
            for (j in 0 until arr.length()) arr.optJSONObject(j)?.let { out.add(it) }
        }
        return out
    }

    private fun feePayer8179(tx: JSONObject): String {
        val keys = tx.optJSONObject("transaction")?.optJSONObject("message")?.optJSONArray("accountKeys") ?: return ""
        val k0 = keys.opt(0)
        return when (k0) {
            is JSONObject -> k0.optString("pubkey", "")
            is String -> k0
            else -> ""
        }
    }

    /** Pure: mints this transaction initialised (spl-token / token-2022 initializeMint*), from parsed instructions. */
    internal fun initializedMints8179(tx: JSONObject): Set<String> {
        val out = LinkedHashSet<String>()
        for (ix in instructionsOf8179(tx)) {
            val p = ix.optJSONObject("parsed") ?: continue
            if (!p.optString("type", "").startsWith("initializeMint")) continue
            val m = p.optJSONObject("info")?.optString("mint", "").orEmpty()
            if (m.isNotBlank()) out.add(m)
        }
        return out
    }

    private data class Bal8179(val mint: String, val owner: String, val ui: Double)

    private fun postBalances8179(tx: JSONObject, key: String = "postTokenBalances"): List<Bal8179> {
        val arr = tx.optJSONObject("meta")?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<Bal8179>(arr.length())
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            val mint = b.optString("mint", "")
            if (mint.isBlank()) continue
            val ui = b.optJSONObject("uiTokenAmount")?.let { u ->
                u.optString("uiAmountString", "").toDoubleOrNull() ?: u.optDouble("uiAmount", Double.NaN)
            } ?: Double.NaN
            out.add(Bal8179(mint, b.optString("owner", ""), ui))
        }
        return out
    }

    /**
     * Pure fallback: the pool's vault pair — one owner (the pool or its authority) holding exactly two mints after the
     * transaction, one of them a quote mint. The fee payer's own accounts are never the pool. Returns the non-quote mint
     * when exactly one such mint exists, else null.
     */
    internal fun vaultPairMint8179(balances: List<Pair<String, String>>, feePayer: String): Pair<String, String>? {
        val byOwner = LinkedHashMap<String, LinkedHashSet<String>>()
        for ((mint, owner) in balances) {
            if (owner.isBlank() || owner == feePayer) continue
            byOwner.getOrPut(owner) { LinkedHashSet() }.add(mint)
        }
        val found = LinkedHashSet<Pair<String, String>>()
        for (mints in byOwner.values) {
            if (mints.size != 2) continue
            val quote = mints.filter { it in QUOTE_MINTS_8179 }
            val other = mints.filterNot { it in QUOTE_MINTS_8179 }
            if (quote.size == 1 && other.size == 1) found.add(other[0] to quote[0])
        }
        return if (found.map { it.first }.distinct().size == 1) found.first() else null
    }

    /** Pure (V5.0.8885): for a native-SOL curve target, (the one mint initialised in the creation, WSOL); null otherwise. */
    internal fun nativeCurveMint8885(targetKey: String, initialised: Collection<String>): Pair<String, String>? =
        if (targetKey in NATIVE_SOL_CURVES_8885 && initialised.size == 1 && initialised.first() !in QUOTE_MINTS_8179)
            initialised.first() to WSOL_8179 else null

    /** Pure: (new mint, quote mint) from a pair, or null when neither or both are quote mints. */
    internal fun splitQuote8179(a: String, b: String): Pair<String, String>? {
        val aq = a in QUOTE_MINTS_8179
        val bq = b in QUOTE_MINTS_8179
        return when {
            a.isBlank() || b.isBlank() || a == b -> null
            aq && !bq -> b to a
            bq && !aq -> a to b
            else -> null
        }
    }

    /**
     * Pure: the launch a confirmed pool-creation transaction ([tx] = getTransaction's "result", jsonParsed) proves, or
     * null (failed transaction, no readable mint pair, or a pair without a SOL/USDC/USDT side).
     */
    fun extract8179(t: Target8179, instruction: String, signature: String, tx: JSONObject): Launch8179? {
        val meta = tx.optJSONObject("meta") ?: return null
        if (!isNull8179(meta.opt("err"))) return null
        val post = postBalances8179(tx)
        val pre = postBalances8179(tx, "preTokenBalances")
        val inits = initializedMints8179(tx)
        val seenMints = HashSet<String>().apply { post.forEach { add(it.mint) }; pre.forEach { add(it.mint) }; addAll(inits) }
        val feePayer = feePayer8179(tx)
        var pair: Pair<String, String>? = null
        var pool = ""
        val lay = layout8179(t.key, instruction)
        for (ix in instructionsOf8179(tx)) {
            if (ix.optString("programId", "") != t.programId) continue
            val acc = ix.optJSONArray("accounts") ?: continue
            if (lay == null) continue
            if (acc.length() <= maxOf(lay.pool, lay.mintA, lay.mintB)) continue
            val a = acc.optString(lay.mintA, "")
            val b = acc.optString(lay.mintB, "")
            if (a !in seenMints || b !in seenMints) continue
            val split = if (t.venue == Venue8179.PUMPSWAP && instruction == "CreatePool" &&
                PumpCurveKeys7269.isPumpMint8658(a) && a != b &&
                HeliusSolanaScope7819.isSolanaMint7819(b) &&
                post.any { it.mint == a && it.owner == acc.optString(lay.pool) } &&
                post.any { it.mint == b && it.owner == acc.optString(lay.pool) }) a to b
                else splitQuote8179(a, b) ?: continue
            pair = split
            pool = acc.optString(lay.pool, "")
            break
        }
        if (pair == null) pair = vaultPairMint8179(post.map { it.mint to it.owner }, feePayer)
        // V5.0.8885 — a native-SOL curve launchpad has no WSOL vault: its launch is the one mint the creation initialised
        if (pair == null) pair = nativeCurveMint8885(t.key, inits)
        val (mint, quote) = pair ?: return null
        if (!HeliusSolanaScope7819.isSolanaMint7819(mint)) return null
        // The seeded quote reserve: the quote balance held by the same owner as the new mint's vault.
        val vaultOwners = post.filter { it.mint == mint && it.owner.isNotBlank() && it.owner != feePayer }.map { it.owner }.toSet()
        val reserve = post.firstOrNull { it.mint == quote && it.owner in vaultOwners &&
            (t.venue != Venue8179.PUMPSWAP || pool.isBlank() || it.owner == pool) }?.ui?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
        val blockSec = tx.optLong("blockTime", 0L)
        return Launch8179(
            mint = mint, quoteMint = quote, pool = pool, venue = t.venue, target = t.key, instruction = instruction,
            signature = signature, slot = tx.optLong("slot", 0L), blockTimeMs = if (blockSec > 0L) blockSec * 1000L else 0L,
            quoteReserve = reserve, mintInitInTx = mint in inits, curve = t.curve,
        )
    }

    /**
     * Pure: the pool's quote-side depth in USD for intake — the seeded quote reserve only (one side of the pool, never
     * doubled, never inferred). Unknown (NaN) when unreadable, when SOL's price is unknown, or for a bonding curve whose
     * real reserve is zero at birth by construction (the ordinary liquidity hydrators read it once trading starts).
     */
    fun quoteDepthUsd8179(l: Launch8179, solUsd: Double): Double {
        if (l.reserveUsd.isFinite() && l.reserveUsd > 0.0) return l.reserveUsd   // the indexer's observed liquidity
        val r = l.quoteReserve
        if (!r.isFinite() || r <= 0.0) return Double.NaN
        return when (l.quoteMint) {
            WSOL_8179 -> if (solUsd.isFinite() && solUsd > 0.0) r * solUsd else Double.NaN
            USDC_8179, USDT_8179 -> r
            else -> if (l.chainProven && l.venue == Venue8179.PUMPSWAP && l.pool.isNotBlank() && solUsd.isFinite() && solUsd > 0.0)
                (r * PumpSwapTape8307.quoteRate9100(l.quoteMint, l.pool, System.currentTimeMillis()) * solUsd).takeIf { it.isFinite() && it > 0 } ?: Double.NaN
                else Double.NaN
        }
    }

    // ── pure: pump.fun TradeEvent ──

    /** sha256("event:TradeEvent")[0..8]. */
    private val TRADE_EVENT_DISC_8179 = byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte())

    private fun u64At8179(b: ByteArray, off: Int): Double {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return if (v < 0) v.toDouble() + 18446744073709551616.0 else v.toDouble()
    }

    private fun i64At8179(b: ByteArray, off: Int): Long {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return v
    }

    /**
     * Pure: pump.fun's TradeEvent — discriminator(8) mint(32) sol_amount u64 token_amount u64 is_buy u8 user(32)
     * timestamp i64 virtual_sol_reserves u64 virtual_token_reserves u64 [real_sol_reserves u64 real_token_reserves u64].
     * Null for any other event or a short buffer.
     * V5.0.8952 — the quote-mint tail is read too ([QuoteTruth8952.tail8952]); a curve quoted in USDC or in another pump.fun
     * coin has its quote-side amounts and reserves converted to SOL ([quoteSol8952]: SOL per whole quote unit, NaN when the
     * quote has no price now). An unpriced non-SOL curve returns null: its amounts are not SOL and are never read as SOL.
     */
    fun decodeTradeEvent8179(b: ByteArray): TradeEvent8179? {
        val now = System.currentTimeMillis()
        return decodeTradeEvent8952(b) { q ->
            val time = PumpSwapTape8307.eventMs8307(i64At8179(b, 89), now)
            if (time <= 0L || now - time !in 0L..15_000L) Double.NaN
            else PumpSwapTape8307.quoteRate9100(q, "", now)
        }
    }

    /**
     * V5.0.9515 — pure: the quote mint of a well-formed TradeEvent on a non-SOL curve (an event [decodeTradeEvent8952] drops
     * while its quote has no rate), else null. HeliusCurveTape8354 keeps such events until the quote is priced.
     */
    fun pairedQuote9515(b: ByteArray): String? {
        if (b.size < 113) return null
        for (i in 0 until 8) if (b[i] != TRADE_EVENT_DISC_8179[i]) return null
        val tail = QuoteTruth8952.tail8952(b) ?: return null
        if (QuoteTruth8952.kind8952(tail.quoteMint) == QuoteTruth8952.SOL || tail.quoteAmount <= 0.0 || tail.virtualQuote <= 0.0) return null
        val mint = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 8) } catch (_: Throwable) { return null }
        return if (tail.quoteMint == mint) null else tail.quoteMint
    }

    /** Pure core of [decodeTradeEvent8179] with the quote pricer given. [replay9515]: a kept event replayed, not counted again. */
    fun decodeTradeEvent8952(b: ByteArray, replay9515: Boolean = false, quoteSol8952: (String) -> Double): TradeEvent8179? {
        if (b.size < 113) return null
        for (i in 0 until 8) if (b[i] != TRADE_EVENT_DISC_8179[i]) return null
        val mint = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 8) } catch (_: Throwable) { return null }
        val user = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 57) } catch (_: Throwable) { "" }
        val hasReal = b.size >= 129
        val base = TradeEvent8179(
            mint = mint,
            sol = u64At8179(b, 40) / 1e9,
            tokens = u64At8179(b, 48) / 1e6,
            isBuy = (b[56].toInt() and 0xFF) == 1,
            user = user,
            timestampSec = i64At8179(b, 89),
            virtualSol = u64At8179(b, 97) / 1e9,
            virtualTokens = u64At8179(b, 105) / 1e6,
            realSol = if (hasReal) u64At8179(b, 113) / 1e9 else Double.NaN,
            realTokens = if (hasReal) u64At8179(b, 121) / 1e6 else Double.NaN,
            fees9106 = CurveFees9106.stated9106(b),
            mayhem9726 = MayhemMark9726.tradeMark(b),
        )
        val tail = QuoteTruth8952.tail8952(b) ?: return base.also { if (!replay9515) QuoteTruth8952.noteLayout8952(legacy = true) }
        if (!replay9515) QuoteTruth8952.noteLayout8952(legacy = false)
        val kind = QuoteTruth8952.kind8952(tail.quoteMint)
        if (kind == QuoteTruth8952.SOL) {
            // a SOL curve traded through the v2 instructions: the quote fields carry the lamports when the SOL fields do not
            if (base.sol > 0.0 || !(tail.quoteAmount > 0.0)) return base.copy(quoteMint8952 = tail.quoteMint)
            return base.copy(sol = tail.quoteAmount / 1e9, virtualSol = tail.virtualQuote / 1e9,
                realSol = tail.realQuote / 1e9, quoteMint8952 = tail.quoteMint)
        }
        if (tail.quoteMint == mint || tail.quoteAmount <= 0.0 || tail.virtualQuote <= 0.0) return null
        val spl = kind == QuoteTruth8952.OTHER || kind == QuoteTruth8952.SPL_QUOTE
        val dec = when {
            tail.quoteMint == USDT_8179 -> 6
            spl -> QuoteTruth8952.mintDecimals9101(tail.quoteMint) ?: -1
            else -> QuoteTruth8952.decimals8952(kind)
        }
        // Warm price and mint units concurrently. A later signed event can use both.
        val rate = try { quoteSol8952(tail.quoteMint) } catch (_: Throwable) { Double.NaN }
        val pxSol = if (dec in 0..18) rate else Double.NaN
        val actualKind = if (spl && dec >= 0) QuoteTruth8952.SPL_QUOTE else kind
        val priced = pxSol.isFinite() && pxSol > 0.0
        if (!replay9515) {
            QuoteTruth8952.noteQuote8952(actualKind, priced)
            QuoteTruth8952.noteQuoteMint9105(tail.quoteMint, mint, rate, dec in 0..18)   // V5.0.9105 — by the quote asset's own mint
        }
        val unit = Math.pow(10.0, dec.coerceAtLeast(0).toDouble())
        val out = if (!priced) null else base.copy(
            sol = tail.quoteAmount / unit * pxSol,
            virtualSol = tail.virtualQuote / unit * pxSol,
            realSol = tail.realQuote / unit * pxSol,
            quote8952 = actualKind, quoteMint8952 = tail.quoteMint,
        )
        if (!replay9515) QuoteTruth8952.noteNonSol8952(mint, actualKind, out?.let { it.virtualSol / it.virtualTokens } ?: Double.NaN)
        return out
    }

    /** V5.0.8840 — sha256("event:CreateEvent")[0..8] (pump.fun IDL). */
    private val CREATE_EVENT_DISC_8840 = byteArrayOf(27, 114, 169.toByte(), 77, 222.toByte(), 235.toByte(), 99, 118)

    /** V5.0.8840 — the leading fields of pump.fun's CreateEvent this bot reads. */
    data class CreateEvent8840(val name: String, val symbol: String, val uri: String, val mint: String, val bondingCurve: String, val user: String,
                              /** V5.0.8952 — the coin's quote mint at birth ("" when the event predates it). */
                              val quoteMint8952: String = "", val creator: String = "", val timestampSec: Long = 0L,
                              /** V5.0.9723 — the curve's reserves at birth (SOL-side in the quote's units / 1e9) and the coin's supply; NaN when the event predates them. */
                              val virtualSol9723: Double = Double.NaN, val virtualTokens9723: Double = Double.NaN, val supply9723: Double = Double.NaN,
                              /** V5.0.9726 — the program's own `is_mayhem_mode`; null when the event predates it. */
                              val mayhem9726: Boolean? = null,
                              /** V5.0.9890 (R700) — the curve's real token reserves at birth (its progress); NaN when the event predates them. */
                              val realTokens9890: Double = Double.NaN,
                              /** V5.0.9890 (R700) — a paired curve's virtual quote reserves at birth, in its quote's raw units / 1e9; NaN when unstated. */
                              val virtualQuote9890: Double = Double.NaN)

    /**
     * Pure (V5.0.8840): pump.fun's CreateEvent — discriminator(8) name string, symbol string, uri string (borsh: u32
     * little-endian length, UTF-8 bytes), mint pubkey(32), bonding_curve pubkey(32), user pubkey(32) [later fields not
     * read]. Current events carry a separate creator pubkey immediately after user. Null for any other event, a short buffer or an implausible string length.
     */
    fun decodeCreateEvent8840(b: ByteArray): CreateEvent8840? {
        if (b.size < 8 + 12 + 96) return null
        for (i in 0 until 8) if (b[i] != CREATE_EVENT_DISC_8840[i]) return null
        var off = 8
        fun str(): String? {
            if (off + 4 > b.size) return null
            val len = (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
            if (len < 0 || len > 1_000 || off + 4 + len > b.size) return null
            val v = String(b, off + 4, len, Charsets.UTF_8); off += 4 + len; return v
        }
        val name = str() ?: return null; val symbol = str() ?: return null; val uri = str() ?: return null
        if (off + 96 > b.size) return null
        fun key(): String? = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, off).also { off += 32 } } catch (_: Throwable) { null }
        val mint = key() ?: return null; val curve = key() ?: return null; val user = key() ?: return null
        // V5.0.8952 — creator(32) timestamp, virtual_token, virtual_sol, real_token, total_supply (u64 x5) token_program(32)
        // is_mayhem_mode u8 is_cashback_enabled u8, then quote_mint(32)
        val q = off + 32 + 40 + 32 + 2
        val quote = if (b.size >= q + 32) try { com.lifecyclebot.engine.truth.AddressText9729.at(b, q) } catch (_: Throwable) { "" } else ""
        val timestamp = if (b.size >= off + 40) i64At8179(b, off + 32) else 0L
        val stated9723 = b.size >= off + 72   // timestamp(8) virtual_token(8) virtual_sol(8) real_token(8) total_supply(8) after creator(32)
        val vTokens9723 = if (stated9723) u64At8179(b, off + 40) / 1e6 else Double.NaN
        val vSol9723 = if (stated9723) u64At8179(b, off + 48) / 1e9 else Double.NaN
        val supply9723 = if (stated9723) u64At8179(b, off + 64) / 1e6 else Double.NaN
        // V5.0.9890 (R700) — real_token_reserves follows virtual_sol_reserves; virtual_quote_reserves follows quote_mint (pump.json CreateEvent)
        val realTokens9890 = if (stated9723) u64At8179(b, off + 56) / 1e6 else Double.NaN
        val virtualQuote9890 = if (b.size >= q + 40) u64At8179(b, q + 32) / 1e9 else Double.NaN
        val mayhem9726 = if (b.size > off + 104) MayhemMark9726.mark(b[off + 104]) else null   // after creator(32) five u64 and token_program(32)
        val creator = if (b.size >= off + 32 && (off until off + 32).any { b[it].toInt() != 0 }) key().orEmpty() else ""
        return CreateEvent8840(name, symbol, uri, mint, curve, user, quote, creator, timestamp, vSol9723, vTokens9723, supply9723, mayhem9726,
            realTokens9890, virtualQuote9890)
    }

    /** Pure (V5.0.8840): a "Program data: <base64>" log line decoded as a CreateEvent, or null. */
    fun decodeCreateEventLine8840(line: String): CreateEvent8840? {
        if (!line.startsWith("Program data: ")) return null
        val bytes = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { return null }
        return decodeCreateEvent8840(bytes)
    }

    /** Pure: a "Program data: <base64>" log line decoded as a TradeEvent, or null. */
    /** V5.0.9105 — pure: the coin a pump.fun TradeEvent log line names (discriminator + mint only; null for any other line). */
    fun tradeEventMint9105(line: String): String? {
        if (!line.startsWith("Program data: vdt/007m")) return null   // the TradeEvent discriminator's first six bytes in base64
        val b = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { return null }
        return tradeEventMint9728(b)
    }

    /** V5.0.9728 — the coin a TradeEvent's bytes name, or null when they are not one. */
    internal fun tradeEventMint9728(b: ByteArray): String? {
        if (b.size < 40) return null
        for (i in 0 until 8) if (b[i] != TRADE_EVENT_DISC_8179[i]) return null
        return try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 8) } catch (_: Throwable) { null }
    }

    /** Opening ownership needs only base units. Never turn historical quote units into a trade price. */
    internal data class OpeningTrade(val mint: String, val user: String, val isBuy: Boolean, val tokens: Double)
    internal fun openingTrade(line: String): OpeningTrade? {
        if (!line.startsWith("Program data: vdt/007m")) return null
        val bytes = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: IllegalArgumentException) { return null }
        if (bytes.size < 113 || bytes[56].toInt() !in 0..1) return null
        val mint = tradeEventMint9728(bytes) ?: return null
        val tail = QuoteTruth8952.tail8952(bytes)
        if (bytes.size >= 299 && tail == null) return null
        if (tail != null && QuoteTruth8952.kind8952(tail.quoteMint) != QuoteTruth8952.SOL &&
            (pairedQuote9515(bytes) == null || MayhemMark9726.tradeMark(bytes) != false)) return null
        if (MayhemMark9726.tradeMark(bytes) == true) return null
        val user = com.lifecyclebot.engine.truth.AddressText9729.at(bytes, 57)
        val tokens = u64At8179(bytes, 48) / 1e6
        if (tokens <= 0.0 || user.isBlank() || user == "11111111111111111111111111111111") return null
        return OpeningTrade(mint, user, bytes[56].toInt() == 1, tokens)
    }

    fun decodeTradeEventLine8179(line: String): TradeEvent8179? {
        if (!line.startsWith("Program data: ")) return null
        val bytes = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { return null }
        return decodeTradeEvent8179(bytes)
    }

    // ── pure: bounds ──

    /** Bounded LRU "seen" set: [firstSeen8179] is true once per key while it stays among the newest [cap]. */
    class BoundedSeen8179(private val cap: Int) {
        private val map = object : java.util.LinkedHashMap<String, Boolean>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > cap
        }
        @Synchronized fun firstSeen8179(key: String): Boolean = map.put(key, true) == null
        @Synchronized fun contains8179(key: String): Boolean = map.containsKey(key)
        @Synchronized fun size8179(): Int = map.size
    }

    /** Sliding-window rate bound: at most [max] acquisitions per [windowMs]. */
    class RateWindow8179(private val max: Int, private val windowMs: Long) {
        private val times = java.util.ArrayDeque<Long>()
        @Synchronized fun tryAcquire8179(nowMs: Long): Boolean {
            while (times.isNotEmpty() && nowMs - times.peekFirst() >= windowMs) times.pollFirst()
            if (times.size >= max) return false
            times.addLast(nowMs)
            return true
        }
    }

    /** Pure: how long a stream is parked after its [nth] (1-based) firehose verdict: 30 min doubling, capped at 4 h. */
    fun parkMs8179(nth: Int): Long = (PARK_BASE_MS shl (nth - 1).coerceIn(0, 3)).coerceAtMost(PARK_MAX_MS)

    /** Per-stream notification counter: [note8179] is true when the stream exceeded its window budget (park it). */
    class StreamGovernor8179(private val maxPerWindow: Int, private val windowMs: Long) {
        private var windowStart = 0L
        private var count = 0
        @Synchronized fun note8179(nowMs: Long): Boolean {
            if (nowMs - windowStart >= windowMs) { windowStart = nowMs; count = 0 }
            count++
            return count > maxPerWindow
        }
        @Synchronized fun reset8179() { windowStart = 0L; count = 0 }
    }

    // ── runtime ──

    const val GOVERNOR_WINDOW_MS = 10_000L
    const val GOVERNOR_MAX_PER_WINDOW = 40

    /**
     * V5.0.8738 — 8735 capture: in 30 minutes the feed heard 4 launches; MET_DBC and MET_DAMM_V1 were parked for
     * exceeding 40 notifications / 10 s, the ceiling sized for the 400k-credit day. Every DBC / DAMM / DLMM / LaunchLab
     * swap mentions its program, so the streams that carry the non-pump.fun births were parked most of the time. The
     * ceiling scales with the owner's plan (85M/month = 2.83M a day -> 283 / 10 s), never under 40, never over 400. Pure.
     */
    fun governorMax8738(dailyCredits: Double): Int =
        (GOVERNOR_MAX_PER_WINDOW * (if (dailyCredits.isFinite()) dailyCredits else 0.0) / 400_000.0).toInt()
            .coerceIn(GOVERNOR_MAX_PER_WINDOW, 400)

    private fun dailyCredits8738(): Double =
        try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.DAILY_BUDGET_CREDITS } catch (_: Throwable) { 0.0 }
    private const val PARK_BASE_MS = 30L * 60_000L
    private const val PARK_MAX_MS = 4L * 60L * 60_000L
    const val MAX_DISCOVERIES_PER_MIN = 20
    const val MAX_FETCH_QUEUE = 48
    private const val FETCH_MIN_GAP_MS = 300L
    private const val SEEN_SIG_CAP = 4_096
    private const val SEEN_MINT_CAP = 4_096
    private const val TICK_MS = 60_000L
    private const val RECONNECT_MIN_MS = 2_000L
    private const val RECONNECT_MAX_MS = 60_000L
    private const val STABLE_OPEN_MS = 60_000L

    @Volatile private var keyProvider: () -> String = { "" }
    @Volatile private var onLaunch: (Launch8179) -> Unit = { }
    private val running = AtomicBoolean(false)
    private val tickScheduled = AtomicBoolean(false)   // one periodic tick for the process; a restart reuses it
    @Volatile private var ws: WebSocket? = null
    @Volatile private var open = false
    @Volatile private var openedAtMs = 0L
    @Volatile private var reconnectMs = RECONNECT_MIN_MS
    private val reconnectPending = AtomicBoolean(false)
    @Volatile private var state = "STOPPED"
    @Volatile private var lastError = "-"
    @Volatile private var lastLaunchMs = 0L
    @Volatile private var lastFetchMs = 0L

    // V5.0.8191 — request ids live above FEED_ID_BASE_8191 so a reply on HeliusWebSocket's shared socket is told apart
    // from that client's own (small) ids without parsing the frame.
    const val FEED_ID_BASE_8191 = 1_000_000_000
    private val nextId = AtomicInteger(FEED_ID_BASE_8191)
    private val pendingReq = ConcurrentHashMap<Int, String>()        // request id -> target key
    private val pendingSentAt8191 = ConcurrentHashMap<Int, Long>()   // request id -> sent time (ack timeout)
    private val subByTarget = ConcurrentHashMap<String, Int>()       // target key -> server sub id
    private val targetBySub = ConcurrentHashMap<Int, String>()
    private val parkedUntil = ConcurrentHashMap<String, Long>()
    private val parkCount = ConcurrentHashMap<String, Int>()
    private val subErrors = ConcurrentHashMap<String, Int>()
    private val governors = ConcurrentHashMap<String, StreamGovernor8179>()
    private val notesByTarget = ConcurrentHashMap<String, AtomicLong>()
    private val launchesByVenue = ConcurrentHashMap<String, AtomicLong>()
    private val seenSigs = BoundedSeen8179(SEEN_SIG_CAP)
    private val seenMints = BoundedSeen8179(SEEN_MINT_CAP)
    private val discoveryRate = RateWindow8179(MAX_DISCOVERIES_PER_MIN, 60_000L)

    private val notifications = AtomicLong(0)
    private val swapsFiltered = AtomicLong(0)
    private val swapsTaped8307 = AtomicLong(0)
    private val matches = AtomicLong(0)
    private val fetches = AtomicLong(0)
    private val fetchFailed = AtomicLong(0)
    private val dataWait9496 = AtomicLong(0)
    private val circuitWait9496 = AtomicLong(0)
    private val feedEpoch9496 = AtomicLong(0)
    private val queueDropped = AtomicLong(0)
    private val backoffSkipped = AtomicLong(0)
    private val budgetSkipped = AtomicLong(0)
    private val unreadable = AtomicLong(0)
    private val rateLimited = AtomicLong(0)
    private val dupMints = AtomicLong(0)
    private val births = AtomicLong(0)
    private val floors = AtomicLong(0)
    private val parks = AtomicLong(0)
    private val connects = AtomicLong(0)
    private val tradeEvents = AtomicLong(0)
    private val tradeSwapsNew = AtomicLong(0)
    private val tradeReserves = AtomicLong(0)

    private val scheduler: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ChainLaunchFeed8179").apply { isDaemon = true } }
    }

    private val fetchPool: ThreadPoolExecutor by lazy {
        ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(MAX_FETCH_QUEUE),
            java.util.concurrent.ThreadFactory { r -> Thread(r, "ChainLaunchFetch8179").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }

    private val wsClient: OkHttpClient by lazy {
        SharedHttpClient.builder().pingInterval(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    }

    private val http: OkHttpClient by lazy {
        SharedHttpClient.builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    }

    private val JSON_8179 = "application/json".toMediaType()

    private fun label(l: String) { try { PipelineHealthCollector.labelInc(l) } catch (_: Throwable) {} }

    private fun key8179(): String = try { keyProvider().trim() } catch (_: Throwable) { "" }

    /** BotService.wireExternalStreams: the Helius key and where discoveries go. Idempotent; no key = no socket. */
    fun start8179(key: () -> String, cb: (Launch8179) -> Unit) {
        keyProvider = key
        onLaunch = cb
        installShare8191()
        if (!running.compareAndSet(false, true)) return
        state = "STARTING"
        FreeTape9725.start()   // V5.0.9725
        if (!tickScheduled.compareAndSet(false, true)) { try { scheduler.execute { try { tick8179() } catch (_: Throwable) {} } } catch (_: Throwable) {}; return }
        try {
            scheduler.scheduleWithFixedDelay({ try { tick8179() } catch (_: Throwable) {} }, 0L, TICK_MS, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { running.set(false); tickScheduled.set(false); state = "SCHEDULER_FAILED" }
    }

    fun stop8179() {
        running.set(false)
        HeldTape9726.stop()   // V5.0.9726
        FreeTape9725.stop()   // V5.0.9725 — the bot stopped: the trade stream ends with the launch feed
        feedEpoch9496.incrementAndGet()
        state = "STOPPED"
        if (shared8191) unsubscribeAllShared8191()
        shared8191 = false
        val s = ws
        ws = null
        open = false
        try { s?.close(1000, "stop") } catch (_: Throwable) {}
        clearSubs8191()
        try { fetchPool.queue.clear() } catch (_: Throwable) {}
    }

    private fun overBudget8179(): Boolean =
        try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overBudget8066() } catch (_: Throwable) { false }

    /**
     * Once a minute: key present, budget left, a transport up (HeliusWebSocket's shared socket first, the dedicated
     * socket only without one), parked streams released when their time is served, unacknowledged requests expired.
     */
    private fun tick8179() {
        if (!running.get()) return
        try { pollCodex8179() } catch (_: Throwable) {}   // Helius-key independent: covers the parked firehose venues
        transportTick8191()
    }

    /** V5.0.8191 — the Helius side of the tick (also run when HeliusWebSocket's shared socket opens or dies). */
    private fun transportTick8191() {
        if (!running.get()) return
        // V5.0.9723 — the free node carries this feed whenever it answers: no key, no credits. Helius is the second carrier.
        val now9723 = System.currentTimeMillis()
        expireUnacked8191(now9723)
        if (free9723 && ws != null) { if (open) subscribeMissing8179(); return }
        if (OwnFeed9723.freeReady(now9723)) {
            if (shared8191) { unsubscribeAllShared8191(); shared8191 = false }
            closeSocket8179(); clearSubs8191()
            connect8179(free = true)
            return
        }
        if (OwnFeed9723.useFree(key8179(), now9723) && !HeliusSocketShare8191.attached8191()) { state = "FREE_NODE_BACKOFF"; return }
        if (key8179().isBlank() && !HeliusSocketShare8191.attached8191()) { state = "NO_HELIUS_KEY"; standDown8191(); return }
        if (!OwnFeed9723.coinSocketFree && overBudget8179()) { state = "HELIUS_OVER_BUDGET"; standDown8191(); return }
        if (HeliusSocketShare8191.attached8191()) {
            if (!shared8191) { closeSocket8179(); clearSubs8191(); shared8191 = true }
            state = "SHARED_OPEN"
            subscribeMissing8179()
            return
        }
        if (shared8191) { shared8191 = false; clearSubs8191() }
        if (now8191() < reconnectNotBeforeMs8191) { state = "BACKOFF"; return }
        if (ws == null) { connect8179(); return }
        if (open) subscribeMissing8179()
    }

    private fun closeSocket8179() {
        val s = ws ?: return
        ws = null
        open = false
        clearSubs8191()
        try { s.close(1000, "standby") } catch (_: Throwable) {}
    }

    private fun connect8179(free: Boolean = false) {
        if (!running.get() || ws != null) return
        val key = key8179()
        if (!free && key.isBlank()) { state = "NO_HELIUS_KEY"; return }
        free9723 = free
        connects.incrementAndGet()
        state = "CONNECTING"
        clearSubs8191()
        val req = Request.Builder().url(if (free) OwnFeed9723.SOCKET_URL else "wss://mainnet.helius-rpc.com/?api-key=$key").build()
        ws = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (ws !== webSocket) return
                open = true
                openedAtMs = System.currentTimeMillis()
                state = "OPEN"
                handshakeRefusals8191 = 0; lastHandshakeCode8191 = response.code; lastHandshake8191 = "code=${response.code}_OPEN"
                subscribeMissing8179()
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m9453 = com.lifecyclebot.engine.AllocMeter9261.begin9263(); try {   // V5.0.9453 — this handler's own allocation, metered
                try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.meterWs("CHAIN_LAUNCH", text.length, free9723 = free) } catch (_: Throwable) {}
                if (ws !== webSocket) return
                try { handle8179(text) } catch (_: Throwable) {}
                } finally { com.lifecyclebot.engine.AllocMeter9261.end9263("WS_CHAIN_LAUNCH_9453", m9453) }   // V5.0.9453
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                try { webSocket.close(1000, null) } catch (_: Throwable) {}
                lost8179(webSocket, "CLOSE_$code")
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { lost8179(webSocket, "CLOSED_$code") }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                // V5.0.8191 — the handshake's actual answer (code, message, synthetic or provider, Retry-After) is kept.
                if (!free) noteHandshake8191(response, t)
                lost8179(webSocket, "FAIL_" + (response?.code?.toString()?.plus("_") ?: "") + t.javaClass.simpleName)
            }
        })
    }

    private fun lost8179(s: WebSocket, why: String) {
        if (ws !== s) return
        ws = null
        open = false
        clearSubs8191()
        lastError = why.take(48)
        if (!running.get()) return
        val now = System.currentTimeMillis()
        if (free9723) {
            // the tick after the wait goes back to the free node; until then Helius carries the feed when the wait is a long one
            val wait = OwnFeed9723.freeLost(if (openedAtMs > 0L) now - openedAtMs else 0L, now)
            free9723 = false; openedAtMs = 0L; state = "FREE_NODE_LOST"
            label("OWN_FEED_FREE_SOCKET_LOST_9723")
            fun tickIn(ms: Long) = try { scheduler.schedule({ try { transportTick8191() } catch (_: Throwable) {} }, ms, TimeUnit.MILLISECONDS); Unit } catch (_: Throwable) {}
            if (wait > 10_000L) tickIn(0L)
            tickIn(wait)
            return
        }
        reconnectMs = if (openedAtMs > 0L && now - openedAtMs >= STABLE_OPEN_MS) RECONNECT_MIN_MS
            else (reconnectMs * 2).coerceAtMost(RECONNECT_MAX_MS)
        // V5.0.8191 — a refused upgrade (429 / 401 / 403) waits out Retry-After and a longer ladder; never the 2 s retry.
        val refusedWait8191 = handshakeBackoffMs8191(lastHandshakeCode8191, lastRetryAfterSec8191, handshakeRefusals8191)
        if (refusedWait8191 > reconnectMs) reconnectMs = refusedWait8191
        reconnectNotBeforeMs8191 = now + reconnectMs
        openedAtMs = 0L
        state = "RECONNECTING"
        if (!reconnectPending.compareAndSet(false, true)) return
        try {
            scheduler.schedule({
                reconnectPending.set(false)
                if (running.get() && ws == null && !shared8191 && !HeliusSocketShare8191.attached8191() && key8179().isNotBlank() && !overBudget8179()) connect8179()
            }, reconnectMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { reconnectPending.set(false) }
    }

    private fun subscribeMissing8179() {
        if (!transportUp8191()) return
        val now = System.currentTimeMillis()
        for (t in STREAMS_9723) {
            if (subByTarget.containsKey(t.key) || pendingReq.containsValue(t.key)) continue
            val until = parkedUntil[t.key] ?: 0L
            if (until > now) continue
            if (until > 0L) { parkedUntil.remove(t.key); governors[t.key]?.reset8179() }
            val id = nextId.getAndIncrement()
            pendingReq[id] = t.key
            pendingSentAt8191[id] = now
            val sent = send8191(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "logsSubscribe")
                .put("params", JSONArray().put(JSONObject().put("mentions", JSONArray().put(t.mention)))
                    .put(JSONObject().put("commitment", "confirmed"))).toString())
            if (!sent) { pendingReq.remove(id); pendingSentAt8191.remove(id) } else subRequests8191.incrementAndGet()
        }
    }

    private fun unsubscribe8179(target: String) {
        val sub = subByTarget.remove(target) ?: return
        targetBySub.remove(sub)
        send8191(JSONObject().put("jsonrpc", "2.0").put("id", nextId.getAndIncrement()).put("method", "logsUnsubscribe")
            .put("params", JSONArray().put(sub)).toString())
    }

    private fun park8179(target: String, nowMs: Long) {
        val n = (parkCount[target] ?: 0) + 1
        parkCount[target] = n
        parkedUntil[target] = nowMs + parkMs8179(n)
        parks.incrementAndGet()
        label("CHAIN_LAUNCH_STREAM_PARKED_8179_$target")
        unsubscribe8179(target)
    }

    private fun handle8179(text: String) {
        // V5.0.9964 (R623) — a standard logsNotification is read in place (no JSON tree): 5.0.9955 WS_CHAIN_LAUNCH_9453 42 MB in
        // 21 min, 20 KB made per frame of about 2.8 KB. A frame with escaped text or an error goes through the tree below.
        if (text.indexOf("\"logsNotification\"") in 0..80) HeliusCurveTape8354.parseLogsFrame9654(text)?.let { f ->
            val sub = HeliusCurveTape8354.longAfter9962(text, "\"subscription\":") ?: return@let
            fastFrames9964.incrementAndGet()
            notification8179(sub.toInt(), f.sig, f.logs)
            return
        }
        val o = NetParseGuard8305.parseObject8305("CHAIN_LAUNCH", text, NetParseGuard8305.FRAME_CAP_TX_8305) ?: return  // V5.0.8305
        if (o.has("id") && !o.has("method")) {
            val id = o.optInt("id", -1)
            pendingSentAt8191.remove(id)
            val target = pendingReq.remove(id) ?: return
            val r = o.opt("result")
            if (r is Number) {
                subByTarget[target] = r.toInt()
                targetBySub[r.toInt()] = target
                subErrors.remove(target)
                subAcks8191.incrementAndGet()   // V5.0.8191 — the server's subscription id: the stream is registered
            } else {
                val e = o.optJSONObject("error")
                lastError = "${e?.optInt("code", 0) ?: 0}:${e?.optString("message").orEmpty().take(40)}"
                val n = (subErrors[target] ?: 0) + 1
                subErrors[target] = n
                label("CHAIN_LAUNCH_SUB_ERROR_8179")
                if (n >= 3) { subErrors.remove(target); park8179(target, System.currentTimeMillis()) }
            }
            return
        }
        if (o.optString("method") != "logsNotification") return
        val p = o.optJSONObject("params") ?: return
        val value = p.optJSONObject("result")?.optJSONObject("value")
        val arr = value?.optJSONArray("logs")
        val ok = value != null && isNull8179(value.opt("err")) && arr != null
        notification8179(p.optInt("subscription", -1), value?.optString("signature", "").orEmpty(),
            if (ok && arr != null) ArrayList<String>(arr.length()).also { l -> for (i in 0 until arr.length()) l.add(arr.optString(i, "")) } else null)
    }

    private val fastFrames9964 = AtomicLong()

    /** One logsNotification of subscription [subId]: [logs] null for a frame that failed or carried no lines (counted, not read). */
    private fun notification8179(subId: Int, sig: String, logs: List<String>?) {
        val targetKey = targetBySub[subId] ?: return
        val t = STREAMS_9723.firstOrNull { it.key == targetKey } ?: return
        notifications.incrementAndGet()
        notesByTarget.computeIfAbsent(targetKey) { AtomicLong(0) }.incrementAndGet()
        val now = System.currentTimeMillis()
        if (governors.computeIfAbsent(targetKey) { StreamGovernor8179(governorMax8738(dailyCredits8738()), GOVERNOR_WINDOW_MS) }.note8179(now)) {
            // Stop future delivery. This notification already arrived and can be the actual pool creation.
            park8179(targetKey, now)
        }
        if (logs == null) return
        if (t === PUMP_LAUNCHES_9723 || t === PUMP_GRADUATIONS_9723) { OwnFeed9723.onPumpLogs(logs, sig, now); return }   // V5.0.9723
        val ix = creationInstruction8179(t, logs)
        if (ix == null) {
            swapsFiltered.incrementAndGet()
            // V5.0.8307 — a PumpSwap swap on a pool whose mint is known reaches the trade tape instead of being thrown away.
            if (t.venue == Venue8179.PUMPSWAP && sig.isNotBlank()) swapsTaped8307.addAndGet(PumpSwapTape8307.onProgramLogs8307(sig, logs).toLong())
            return
        }
        if (sig.isBlank() || !seenSigs.firstSeen8179(sig)) return
        matches.incrementAndGet()
        enqueueFetch8179(t, ix, sig, 0)
    }

    private fun enqueueFetch8179(t: Target8179, ix: String, sig: String, attempt: Int, epoch: Long = feedEpoch9496.get()) {
        try {
            fetchPool.execute { try { fetch8179(t, ix, sig, attempt, epoch) } catch (_: Throwable) { fetchFailed.incrementAndGet() } }
        } catch (_: RejectedExecutionException) {
            queueDropped.incrementAndGet()
            label("CHAIN_LAUNCH_FETCH_QUEUE_FULL_8179")
        }
    }

    /** Fetch worker (one thread): paced, backoff- and budget-aware getTransaction, then the launch hand-off. */
    private fun fetch8179(t: Target8179, ix: String, sig: String, attempt: Int, epoch: Long) {
        if (!running.get() || epoch != feedEpoch9496.get()) return
        val gap = FETCH_MIN_GAP_MS - (System.currentTimeMillis() - lastFetchMs)
        if (gap > 0L) Thread.sleep(gap)
        if (!running.get() || epoch != feedEpoch9496.get()) return
        if (DataBudget9369.launchHeld9496(System.currentTimeMillis())) {
            dataWait9496.incrementAndGet()
            return
        }
        lastFetchMs = System.currentTimeMillis()
        val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "getTransaction")
            .put("params", JSONArray().put(sig).put(JSONObject().put("encoding", "jsonParsed")
                .put("maxSupportedTransactionVersion", MARKET_TX_VERSION_9101).put("commitment", "confirmed"))).toString()
        // V5.0.9723 — the public node first (no credits); Helius reads it only when that node does not answer.
        val free9723 = freeTransaction9723(body)
        val text: String? = free9723 ?: run {
        val key = key8179()
        if (key.isBlank()) return
        if (try { com.lifecyclebot.engine.ApiBackoff.isLockedOut("helius") } catch (_: Throwable) { false }) { backoffSkipped.incrementAndGet(); return }
        if (!(try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.admit(com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Consumer.MARKET_SWEEP, 1.0) } catch (_: Throwable) { true })) {
            budgetSkipped.incrementAndGet(); return
        }
        fetches.incrementAndGet()
        try {
            http.newCall(Request.Builder().url("https://mainnet.helius-rpc.com/?api-key=$key").post(body.toRequestBody(JSON_8179)).build())
                .execute().use { resp ->
                    if (HostCircuitInterceptor.isSyntheticBlock(resp)) {
                        if (resp.message == "DATA_BUDGET_9369") dataWait9496.incrementAndGet()
                        else circuitWait9496.incrementAndGet()
                        return
                    } else if (!resp.isSuccessful) {
                        try { com.lifecyclebot.engine.ApiBackoff.markFailure("helius", resp.code) } catch (_: Throwable) {}
                        null
                    } else {
                        try { com.lifecyclebot.engine.ApiBackoff.markSuccess("helius") } catch (_: Throwable) {}
                        resp.body?.string()
                    }
                }
        } catch (_: Exception) { null }
        }
        if (!running.get() || epoch != feedEpoch9496.get()) return
        if (text == null) { fetchFailed.incrementAndGet(); return }
        val result = try { JSONObject(text).optJSONObject("result") } catch (_: Throwable) { null }
        if (result == null) {
            // A confirmed transaction can lag the log stream on the RPC node by a moment: one paced retry, then give up.
            if (attempt == 0) enqueueFetch8179(t, ix, sig, 1, epoch) else unreadable.incrementAndGet()
            return
        }
        val launch = extract8179(t, ix, sig, result)
        if (launch == null) { unreadable.incrementAndGet(); return }
        if (running.get() && epoch == feedEpoch9496.get()) deliver8179(launch)
    }

    internal fun validatorLaunch8506(launch: Launch8179) {
        if (!running.get()) return
        deliver8179(launch)
    }

    internal fun validatorBirth8506(launch: Launch8179) {
        if (running.get() && launch.blockTimeMs > 0L && recordedBirth8506.firstSeen8179(launch.signature + "|" + launch.mint))
            recordBirth8179(launch)
    }

    private val recordedBirth8506 = BoundedSeen8179(2048)
    private fun deliver8179(l: Launch8179, rate: RateWindow8179 = discoveryRate) {
        notePumpSwapPool8317(l)
        ValidatorMarket8506.notePool(l)
        if (l.chainProven) validatorBirth8506(l)
        synchronized(seenMints) {
            if (seenMints.contains8179(l.mint)) { dupMints.incrementAndGet(); return }
            if (!rate.tryAcquire8179(System.currentTimeMillis())) { rateLimited.incrementAndGet(); label("CHAIN_LAUNCH_RATE_LIMITED_8179"); return }
            seenMints.firstSeen8179(l.mint)
        }
        if (!l.chainProven) recordBirth8179(l)
        launchesByVenue.computeIfAbsent(l.target) { AtomicLong(0) }.incrementAndGet()
        lastLaunchMs = System.currentTimeMillis()
        label("CHAIN_LAUNCH_DISCOVERED_8179_${l.target}")
        try { onLaunch(l) } catch (_: Throwable) { label("CHAIN_LAUNCH_INTAKE_FAILED_8179") }
    }

    /**
     * V5.0.8317 — a PumpSwap pool created on chain names its base mint: the program stream's swaps on that pool reach
     * the trade tape (PumpSwapTape8307.onProgramLogs8307) instead of being counted unknownPool (8314: programTaped=0,
     * the map was filled only from DexScreener rows / per-mint decodes). Before the dup / rate gates: the fact is cheap
     * and stands whether or not the launch itself is delivered.
     */
    private fun notePumpSwapPool8317(l: Launch8179) {
        if (l.venue != Venue8179.PUMPSWAP || l.pool.isBlank() || l.mint.isBlank()) return
        // V5.0.8801 — the creation instruction is chain proof of the pool's base and quote: a wSOL-quoted pool of a pump.fun
        // coin maps at once. Other ordered pairs are resolved from the program-owned pool account.
        val proven8801 = l.quoteMint == WSOL_8179 && PumpCurveKeys7269.isPumpMint8658(l.mint)
        try { PumpSwapTape8307.notePoolMint8307(l.pool, l.mint, verifiedSolQuote8751 = proven8801) } catch (_: Throwable) {}
    }

    /** The chain's own witness of the launch: a direct birth only when this transaction created the mint, else a floor. */
    private fun recordBirth8179(l: Launch8179) {
        if (!l.chainProven) {
            // An indexer's createdAt proves nothing on chain: the hydrator reads the mint's oldest signature itself.
            try { com.lifecyclebot.engine.truth.TokenBirthHydrator7441.request(l.mint) } catch (_: Throwable) {}
            birthHints.incrementAndGet()
            return
        }
        if (l.blockTimeMs <= 0L) return
        if (l.mintInitInTx) {
            try { com.lifecyclebot.engine.truth.AdmissionBirth8144.noteChainMintInit8179(l.mint, l.blockTimeMs) } catch (_: Throwable) {}
            births.incrementAndGet()
        } else {
            try { com.lifecyclebot.engine.truth.AdmissionBirth8144.notePairCreated8169(l.mint, l.venue.dexId, l.blockTimeMs) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.TokenBirthHydrator7441.request(l.mint) } catch (_: Throwable) {}
            floors.incrementAndGet()
        }
    }

    /**
     * HeliusWebSocket (per-mint stream, socket thread): a "Program data:" TradeEvent it decoded for [mint]. Adds what the
     * swap callback does not carry — LaunchEvidence8136 swap provenance (de-duplicated by signature, the same key a
     * PumpPortal frame for the same swap produces) and the curve reserves the event states. Cheap; never throws.
     */
    fun onHeliusTradeEvent8179(mint: String, signature: String, bytes: ByteArray) {
        try {
            if (!PumpCurveKeys7269.isPumpMint8658(mint)) return
            val ev = decodeTradeEvent8179(bytes) ?: return
            if (ev.mint != mint || !(ev.sol > 0.0)) return
            tradeEvents.incrementAndGet()
            if (HeliusCurveTape8354.dropMayhem9726(mint, ev.mayhem9726)) return   // V5.0.9726
            val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(
                mint, signature, ev.user, ev.isBuy, ev.sol, ev.virtualSol, ev.virtualTokens,
            )
            if (com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, key)) tradeSwapsNew.incrementAndGet()
            val now9729 = System.currentTimeMillis()
            // V5.0.9918 (R607) — the event's own reserves at its own chain second go into the coin's record first
            if (ev.virtualSol > 0.0 && ev.virtualTokens > 0.0) try {
                com.lifecyclebot.engine.truth.CurveReserves7951.noteChainReserves9918(mint, ev.virtualSol, ev.virtualTokens, ev.realSol,
                    PumpSwapTape8307.eventMs8307(ev.timestampSec, now9729), converted9106 = ev.quote8952 != QuoteTruth8952.SOL)
            } catch (_: Throwable) {}
            val tradeAt9729 = com.lifecyclebot.engine.truth.CurveReserves7951.tradeAt9729(mint, PumpSwapTape8307.eventMs8307(ev.timestampSec, now9729), now9729)
            if (ev.virtualSol > 0.0 && ev.virtualTokens > 0.0 && tradeAt9729 > 0L) {
                com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(mint, ev.virtualSol, ev.virtualTokens, ev.realSol, tradeAt9729,
                    converted9106 = ev.quote8952 != QuoteTruth8952.SOL, byTrade9729 = true)   // V5.0.9106 — a paired event's amounts are already SOL
                tradeReserves.incrementAndGet()
            }
        } catch (_: Throwable) {}
    }

    // ── V5.0.8179 Codex new-token poller (an indexer across pump.fun, LaunchLab, DBC, Bonk, PumpSwap, Raydium, Meteora) ──

    const val CODEX_SOLANA_8179 = 1399811149
    const val CODEX_MAX_PER_MIN = 10
    private const val CODEX_RETRY_MS_8179 = 10L * 60_000L
    private val codexRate = RateWindow8179(CODEX_MAX_PER_MIN, 60_000L)
    @Volatile private var codexMinimal = false
    @Volatile private var codexRestUntilMs = 0L
    @Volatile private var codexLastError = "-"
    private val codexPolls = AtomicLong(0)
    private val codexFailed = AtomicLong(0)
    private val codexSeen = AtomicLong(0)
    private val codexNew = AtomicLong(0)
    private val codexSkipped = AtomicLong(0)
    private val birthHints = AtomicLong(0)
    @Volatile private var codexKeyed8287 = true
    private val codexNoKeySkips8287 = AtomicLong(0)
    private val codexQuotaSkips8307 = AtomicLong(0)

    /** Pure (V5.0.8307): the poller's report state — QUOTA_EXHAUSTED (resting until its reset) before the 8287 states. */
    fun codexState8307(quotaExhausted: Boolean, keyed: Boolean, resting: Boolean, polls: Long, failed: Long): String =
        if (keyed && quotaExhausted) "QUOTA_EXHAUSTED" else codexState8287(keyed, resting, polls, failed)

    /** Pure (V5.0.8287): the Codex poller's state for the report — NO_KEY, RESTING, FAILING (every poll failed), OK or IDLE. */
    fun codexState8287(keyed: Boolean, resting: Boolean, polls: Long, failed: Long): String = when {
        !keyed -> "NO_KEY"
        resting -> "RESTING"
        polls == 0L -> "IDLE"
        failed >= polls -> "FAILING"
        else -> "OK"
    }

    /**
     * The filterTokens query, newest first. [minimal] asks only for fields every Codex token result carries; the full
     * query adds launchpad and exchange fields, and is dropped for the process the first time Codex rejects it.
     */
    fun codexQuery8179(minimal: Boolean, limit: Int = 50): String {
        val fields = if (minimal) "createdAt liquidity token { address name symbol }"
            else "createdAt liquidity volume24 token { address name symbol launchpad { launchpadName completed migrated graduationPercent } } exchanges { name }"
        return JSONObject().put("query",
            "query N(\$n: Int!, \$l: Int!) { filterTokens(filters: { network: [\$n] }, rankings: [{ attribute: createdAt, direction: DESC }], limit: \$l) { results { $fields } } }")
            .put("variables", JSONObject().put("n", CODEX_SOLANA_8179).put("l", limit))
            .toString()
    }

    /** Pure: true when Codex rejected the query itself (GraphQL errors, no filterTokens data) — a schema mismatch. */
    fun codexRejected8179(body: String): Boolean = try {
        val o = JSONObject(body)
        val errs = o.optJSONArray("errors")
        errs != null && errs.length() > 0 && o.optJSONObject("data")?.optJSONObject("filterTokens") == null
    } catch (_: Throwable) { false }

    private fun codexLabelPart8179(name: String): String =
        name.uppercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").trim('_').take(24)

    /** Pure: venue for an indexer launchpad / exchange name. */
    internal fun codexVenue8179(name: String): Venue8179 {
        val n = name.lowercase()
        return when {
            n.contains("pumpswap") || n.contains("pump swap") -> Venue8179.PUMPSWAP
            n.contains("raydium") || n.contains("launchlab") || n.contains("bonk") -> Venue8179.RAYDIUM
            n.contains("meteora") || n.contains("dbc") -> Venue8179.METEORA
            else -> Venue8179.OTHER
        }
    }

    /**
     * Pure: new tokens in one Codex filterTokens answer ([skipped] counts the rest). Skipped: a non-Solana or quote
     * address, a pump.fun mint (PumpPortal's free create stream owns those), a result without a creation time. createdAt
     * is an INDEXER's creation time: [Launch8179.chainProven] is false, so it is only a hint for the birth hydrator.
     * A launchpad token still on its curve carries no sellable depth figure (unknown).
     */
    fun parseCodexNewTokens8179(body: String, skipped: AtomicLong? = null): List<Launch8179> {
        val results = try { JSONObject(body).optJSONObject("data")?.optJSONObject("filterTokens")?.optJSONArray("results") } catch (_: Throwable) { null }
            ?: return emptyList()
        val out = ArrayList<Launch8179>(results.length())
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            val tok = r.optJSONObject("token")
            val mint = tok?.optString("address", "").orEmpty()
            val createdSec = r.optLong("createdAt", 0L)
            if (!HeliusSolanaScope7819.isSolanaMint7819(mint) || mint in QUOTE_MINTS_8179 || com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) || createdSec <= 0L) {
                skipped?.incrementAndGet(); continue
            }
            val lp = tok?.optJSONObject("launchpad")
            val lpName = lp?.optString("launchpadName", "").orEmpty()
            if (lpName.lowercase().replace(".", "").replace(" ", "") == "pumpfun") { skipped?.incrementAndGet(); continue }
            val onCurve = lp != null && !lp.optBoolean("completed", false) && !lp.optBoolean("migrated", false)
            val exchange = r.optJSONArray("exchanges")?.optJSONObject(0)?.optString("name", "").orEmpty()
            val venueName = (if (lpName.isNotBlank() && onCurve) lpName else exchange.ifBlank { lpName })
            val liq = r.optString("liquidity", "").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
            out.add(Launch8179(
                mint = mint, quoteMint = "", pool = "", venue = codexVenue8179(venueName), target = "CODEX",
                instruction = "filterTokens", signature = "", slot = 0L, blockTimeMs = createdSec * 1000L,
                quoteReserve = Double.NaN, mintInitInTx = false, curve = onCurve,
                reserveUsd = if (onCurve) Double.NaN else liq,
                sourceOverride = "CODEX_NEW_" + codexLabelPart8179(venueName).ifBlank { "TOKEN" },
                chainProven = false,
            ))
        }
        return out
    }

    /** Scheduler tick (60 s): one filterTokens call on Codex's own slot and backoff (ChartSources7955). */
    private fun pollCodex8179() {
        val now = System.currentTimeMillis()
        if (now < codexRestUntilMs) return
        // V5.0.8287 — no key is an owner action, not a failing provider (8286: polls=8 failed=8): report NO_KEY, never poll.
        codexKeyed8287 = try { com.lifecyclebot.engine.chart.ChartSources7955.codexKeyed8287() } catch (_: Throwable) { false }
        if (!codexKeyed8287) { codexNoKeySkips8287.incrementAndGet(); return }
        // V5.0.8307 — a spent Codex quota is not polled again (not even to fail) until it resets.
        if (try { com.lifecyclebot.engine.chart.ChartSources7955.codexQuotaExhausted8307(now) } catch (_: Throwable) { false }) {
            codexQuotaSkips8307.incrementAndGet(); return
        }
        codexPolls.incrementAndGet()
        val minimal = codexMinimal
        val body = try { com.lifecyclebot.engine.chart.ChartSources7955.codexGraphql8179(codexQuery8179(minimal)) } catch (_: Throwable) { null }
        if (body == null) { codexFailed.incrementAndGet(); return }
        if (codexRejected8179(body)) {
            codexFailed.incrementAndGet()
            codexLastError = try { JSONObject(body).optJSONArray("errors")?.optJSONObject(0)?.optString("message", "").orEmpty().take(60) } catch (_: Throwable) { "rejected" }
            if (!minimal) codexMinimal = true else codexRestUntilMs = now + CODEX_RETRY_MS_8179
            label("CODEX_QUERY_REJECTED_8179")
            return
        }
        for (l in parseCodexNewTokens8179(body, codexSkipped)) {
            codexSeen.incrementAndGet()
            if (seenMints.contains8179(l.mint)) { codexSkipped.incrementAndGet(); continue }
            deliver8179(l, codexRate)
            if (seenMints.contains8179(l.mint)) codexNew.incrementAndGet()
        }
    }

    // ── V5.0.8191 §THE_FEED_RIDES_THE_EXISTING_HELIUS_SOCKET ──
    //
    // 5.0.8186: connects=8, every one FAIL_599_ProtocolException, subs=0/8. 599 is this app's own HostCircuitInterceptor
    // answer (the Helius host was cooling after background 429s), which OkHttp reports as "Expected HTTP 101 response but
    // was '599 ...'". Three changes: the upgrade is no longer refused by the local circuit (HostCircuitInterceptor
    // .wsUpgrade8191); the program streams ride HeliusWebSocket's open socket ([HeliusSocketShare8191]) instead of a
    // second socket on the same key; and the dedicated fallback records the handshake's real answer and waits out a
    // refusal (Retry-After / ladder) instead of retrying in 2 s. A request whose ack never arrives is expired after
    // [ACK_TIMEOUT_MS_8191] so it can be sent again; acks (server subscription ids) and notifications are counted.
    private const val ACK_TIMEOUT_MS_8191 = 60_000L
    private const val HANDSHAKE_RATE_BASE_MS_8191 = 30_000L
    private const val HANDSHAKE_MAX_MS_8191 = 10L * 60_000L
    @Volatile private var shared8191 = false
    @Volatile private var reconnectNotBeforeMs8191 = 0L
    @Volatile private var lastHandshake8191 = "-"
    @Volatile private var lastHandshakeCode8191 = 0
    @Volatile private var lastRetryAfterSec8191: Long? = null
    @Volatile private var handshakeRefusals8191 = 0
    private val shareInstalled8191 = AtomicBoolean(false)
    private val subRequests8191 = AtomicLong(0)
    private val subAcks8191 = AtomicLong(0)
    private val ackExpired8191 = AtomicLong(0)

    private fun now8191(): Long = System.currentTimeMillis()

    /**
     * Pure: how long a refused upgrade waits before the next attempt. 429 honours Retry-After (5 s .. 10 min), else
     * climbs 30 s, 60 s, 120 s ... to 10 min with consecutive refusals; 401 / 403 (key or plan) wait 10 min; a local
     * synthetic 599 waits 30 s; anything else 0 (the ordinary reconnect ladder applies).
     */
    fun handshakeBackoffMs8191(code: Int, retryAfterSec: Long?, refusals: Int): Long = when (code) {
        429 -> if (retryAfterSec != null && retryAfterSec > 0L) (retryAfterSec * 1000L).coerceIn(5_000L, HANDSHAKE_MAX_MS_8191)
            else (HANDSHAKE_RATE_BASE_MS_8191 shl (refusals - 1).coerceIn(0, 5)).coerceAtMost(HANDSHAKE_MAX_MS_8191)
        401, 403 -> HANDSHAKE_MAX_MS_8191
        599 -> HANDSHAKE_RATE_BASE_MS_8191
        else -> 0L
    }

    /** Pure: the status-line form of a failed handshake (no spaces). */
    fun handshakeText8191(code: Int, message: String, synthetic: Boolean, error: Throwable?): String {
        val m = message.take(48).replace(com.lifecyclebot.engine.Rx9764.of("\\s+"), "_")
        val e = (error?.javaClass?.simpleName ?: "-") + ":" + (error?.message ?: "").take(60).replace(com.lifecyclebot.engine.Rx9764.of("\\s+"), "_")
        return "code=$code${if (synthetic) "_LOCAL" else ""}_msg=${m.ifBlank { "-" }}_ex=$e"
    }

    private fun noteHandshake8191(response: Response?, t: Throwable) {
        val code = response?.code ?: 0
        val synthetic = try { response != null && HostCircuitInterceptor.isSyntheticBlock(response) } catch (_: Throwable) { false }
        lastHandshakeCode8191 = code
        lastRetryAfterSec8191 = response?.header("Retry-After")?.trim()?.toLongOrNull()
        lastHandshake8191 = handshakeText8191(code, response?.message.orEmpty(), synthetic, t)
        if (code == 429 || code == 401 || code == 403) handshakeRefusals8191++
        label("CHAIN_LAUNCH_HANDSHAKE_${if (code > 0) code.toString() else "IO"}_8191")
    }

    /** V5.0.9723 — is the socket this feed opened itself on the free node (never the shared one)? */
    @Volatile private var free9723 = false
    private val freeFetches9723 = AtomicLong(0)
    private val freeFetchMissed9723 = AtomicLong(0)

    /** V5.0.9723 — who carries this feed now. */
    internal fun carrier9723(): String = when {
        free9723 && open -> "FREE_NODE"
        shared8191 -> if (OwnFeed9723.coinSocketFree) "FREE_NODE_SHARED" else "HELIUS_SHARED"
        open -> "HELIUS"
        else -> state
    }

    /** V5.0.9723 — one getTransaction on the public node; null when it does not answer (the caller then asks Helius). */
    private fun freeTransaction9723(body: String): String? {
        if (try { com.lifecyclebot.engine.ApiBackoff.isLockedOut("solana_public_9723") } catch (_: Throwable) { false }) return null
        return try {
            http.newCall(Request.Builder().url(OwnFeed9723.HTTP_URL).post(body.toRequestBody(JSON_8179)).build()).execute().use { resp ->
                if (HostCircuitInterceptor.isSyntheticBlock(resp)) null
                else if (!resp.isSuccessful) { com.lifecyclebot.engine.ApiBackoff.markFailure("solana_public_9723", resp.code); null }
                else { com.lifecyclebot.engine.ApiBackoff.markSuccess("solana_public_9723"); resp.body?.string()?.takeIf { it.contains("\"result\"") } }
            }
        } catch (_: Exception) { null }.also { if (it != null) freeFetches9723.incrementAndGet() else freeFetchMissed9723.incrementAndGet() }
    }

    private fun clearSubs8191() {
        pendingReq.clear(); pendingSentAt8191.clear(); subByTarget.clear(); targetBySub.clear()
    }

    private fun transportUp8191(): Boolean = if (shared8191) HeliusSocketShare8191.attached8191() else ws != null

    private fun send8191(text: String): Boolean =
        if (shared8191) HeliusSocketShare8191.send8191(text) else (try { ws?.send(text) == true } catch (_: Throwable) { false })

    private fun unsubscribeAllShared8191() {
        for (t in subByTarget.keys.toList()) unsubscribe8179(t)
    }

    /** Budget spent / no key: drop the shared streams (the socket stays HeliusWebSocket's) or close the dedicated one. */
    private fun standDown8191() {
        if (shared8191) { unsubscribeAllShared8191(); clearSubs8191(); shared8191 = false }
        closeSocket8179()
    }

    private fun expireUnacked8191(nowMs: Long) {
        for ((id, at) in pendingSentAt8191.entries.toList()) {
            if (nowMs - at < ACK_TIMEOUT_MS_8191) continue
            pendingSentAt8191.remove(id)
            if (pendingReq.remove(id) != null) { ackExpired8191.incrementAndGet(); label("CHAIN_LAUNCH_SUB_ACK_EXPIRED_8191") }
        }
    }

    /** HeliusWebSocket's reader: claim the replies to this feed's requests and its own streams' notifications. */
    private fun route8191(text: String): Boolean {
        val rid = HeliusSocketShare8191.replyId8191(text)
        if (rid != null) {
            if (rid < FEED_ID_BASE_8191) return false
            if (shared8191) try { handle8179(text) } catch (_: Throwable) {}
            return true
        }
        if (!shared8191) return false
        val sid = HeliusSocketShare8191.subscriptionId8191(text) ?: return false
        if (sid > Int.MAX_VALUE || !targetBySub.containsKey(sid.toInt())) return false
        try { handle8179(text) } catch (_: Throwable) {}
        return true
    }

    private fun installShare8191() {
        if (!shareInstalled8191.compareAndSet(false, true)) return
        HeliusSocketShare8191.router = { text -> route8191(text) }
        HeliusSocketShare8191.onChange = { attached ->
            if (shared8191) clearSubs8191()   // a new socket, or the old one died: its subscriptions are gone either way
            if (!attached) shared8191 = false
            if (running.get()) try { scheduler.execute { try { transportTick8191() } catch (_: Throwable) {} } } catch (_: Throwable) {}
        }
    }

    fun statusLine8179(): String {
        val now = System.currentTimeMillis()
        val parked = parkedUntil.entries.filter { it.value > now }.joinToString(",") { "${it.key}:${(it.value - now) / 60_000}m" }.ifBlank { "-" }
        val notes = STREAMS_9723.joinToString(",") { "${it.key}=${notesByTarget[it.key]?.get() ?: 0}" }
        val found = launchesByVenue.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val age = if (lastLaunchMs > 0L) "${(now - lastLaunchMs) / 1000}s" else "-"
        return "chainLaunch8179[state=$state subs=${subByTarget.size}/${STREAMS_9723.size} parked{$parked} notes{$notes} " +
            "swapsFiltered=${swapsFiltered.get()} swapsTaped8307=${swapsTaped8307.get()} matches=${matches.get()} fetches=${fetches.get()} freeFetches9723=${freeFetches9723.get()}/missed=${freeFetchMissed9723.get()} fetchFailed=${fetchFailed.get()} " +
            "dataWait9496=${dataWait9496.get()} circuitWait9496=${circuitWait9496.get()} " +
            "unreadable=${unreadable.get()} queueDropped=${queueDropped.get()} backoffSkipped=${backoffSkipped.get()} budgetSkipped=${budgetSkipped.get()} " +
            "dupMints=${dupMints.get()} rateLimited=${rateLimited.get()} launches{$found} lastLaunch=$age births=${births.get()} floors=${floors.get()} " +
            "parks=${parks.get()} connects=${connects.get()} lastError=$lastError " +
            "validator8506{${ValidatorFeed8506.statusLine()}} xStream8506=${XMintStream8506.state} transport8191=${if (shared8191) "shared" else if (ws != null) "dedicated" else "none"} subRequests=${subRequests8191.get()} " +
            "subAcks=${subAcks8191.get()} ackExpired=${ackExpired8191.get()} handshake{$lastHandshake8191 refusals=$handshakeRefusals8191} " +
            "backoffLeftMs=${(reconnectNotBeforeMs8191 - now).coerceAtLeast(0L)}] " +
            "codex8179[state=${codexState8307(try { com.lifecyclebot.engine.chart.ChartSources7955.codexQuotaExhausted8307(now) } catch (_: Throwable) { false },
                try { com.lifecyclebot.engine.chart.ChartSources7955.codexKeyed8287() } catch (_: Throwable) { codexKeyed8287 }, now < codexRestUntilMs, codexPolls.get(), codexFailed.get())} " +
            "quotaSkips8307=${codexQuotaSkips8307.get()} resetsInMin8307=${((try { com.lifecyclebot.engine.chart.ChartSources7955.codexQuotaResetsAtMs8307() } catch (_: Throwable) { 0L }) - now).coerceAtLeast(0L) / 60_000L} " +
            "noKeySkips=${codexNoKeySkips8287.get()} polls=${codexPolls.get()} failed=${codexFailed.get()} seen=${codexSeen.get()} new=${codexNew.get()} skipped=${codexSkipped.get()} " +
            "birthHints=${birthHints.get()} query=${if (codexMinimal) "minimal" else "full"} lastError=$codexLastError] " +
            "hostCircuit8179[halfOpenProbes=${try { HostCircuitInterceptor.halfOpenProbes8179() } catch (_: Throwable) { 0L }}] " +
            "heliusTradeEvent8179[events=${tradeEvents.get()} newSwaps=${tradeSwapsNew.get()} reserves=${tradeReserves.get()}]"
    }
}
