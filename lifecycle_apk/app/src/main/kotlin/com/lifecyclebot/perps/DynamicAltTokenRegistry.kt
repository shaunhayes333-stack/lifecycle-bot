package com.lifecyclebot.perps

import com.lifecyclebot.network.SharedHttpClient

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.network.BirdeyeApi
import com.lifecyclebot.network.CoinGeckoTrending
import com.lifecyclebot.network.DexscreenerApi
import com.lifecyclebot.network.PairInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 🌐 DYNAMIC ALT TOKEN REGISTRY — V1.0
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * Discovers and tracks thousands of alt tokens dynamically using all available
 * data sources in the app's existing infrastructure.
 *
 * SOURCES (all free / no extra keys):
 *   1. DexScreener /token-boosts/top/v1        — boosted/promoted tokens
 *   2. DexScreener /token-profiles/latest/v1   — newly listed profiles
 *   3. DexScreener /latest/dex/search          — keyword-rotated searches
 *   4. CoinGecko /coins/markets (pages 1–5)    — top 500 by volume
 *   5. CoinGecko /search/trending              — top 10 trending right now
 *   6. Jupiter /strict token list              — all verified Solana tokens
 *   7. PerpsMarket enum (static baseline)      — always included
 *
 * TOKEN QUALITY GATE:
 *   • Min liquidity $5K USD
 *   • Min 24h volume $10K USD
 *   • Min age 10 minutes (prevents rug traps)
 *
 * DISCOVERY: Every 5 minutes.  PRICE REFRESH: Every 60 seconds.
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object DynamicAltTokenRegistry {

    private const val TAG = "DynAltReg"

    // ─── Token data model ────────────────────────────────────────────────────

    data class DynToken(
        val mint: String,           // raw provider token address / established placeholder
        val symbol: String,
        val name: String,
        val chainId: String = "",  // unknown stays unknown; never implicitly Solana
        val tokenAddress: String = mint,
        val dexId: String = "",
        val logoUrl: String = "",
        val pairAddress: String = "",
        val quoteAddress: String = "",
        val pairCreatedAtMs: Long = 0L,
        val firstSeenMs: Long = System.currentTimeMillis(),
        val price: Double = 0.0,
        val priceChange24h: Double = 0.0,
        val mcap: Double = 0.0,
        val fdv: Double = 0.0,
        val mcapSource: String = "",
        val liquidityUsd: Double = 0.0,
        val volume24h: Double = 0.0,
        val buys24h: Int = 0,
        val sells24h: Int = 0,
        // V5.0.8752 — zero is a legitimate provider reading, not necessarily
        // missing data. Preserve independent provenance for price movement and
        // transaction flow; discovery metadata cannot fabricate either one.
        val change24hObservedAtMs8752: Long = 0L,
        val txns24hObservedAtMs8752: Long = 0L,
        val ageHours: Double = 0.0,
        val source: String = "unknown",
        val isTrending: Boolean = false,
        val trendingRank: Int = -1,
        val isBoosted: Boolean = false,
        val isStatic: Boolean = false,
        val sector: String = "",
        val lastUpdatedMs: Long = System.currentTimeMillis(),
        // Price provenance for decisions, exits and learning: metadata/logo refreshes never refresh this clock.
        val priceObservedAtMs8372: Long = 0L,
        // V5.0.8832 — DexScreener already supplies these rolling five-minute
        // observations. Dropping them forced CryptoBrain to infer current
        // buyers/volume/momentum from a 24-hour aggregate. -1 / NaN means
        // UNOBSERVED, while a provider-reported zero remains an actual zero.
        val buys5m8832: Int = -1,
        val sells5m8832: Int = -1,
        val volume5m8832: Double = Double.NaN,
        val change5mPct8832: Double = Double.NaN,
        val shortWindowObservedAtMs8832: Long = 0L,
        // V5.0.8886 — the 1 h / 6 h / 7 d price changes of ONE provider observation (DexScreener pair h1 / h6, GeckoTerminal
        // pool h1 / h6, CoinGecko markets 1h / 7d) under that observation's clock; NaN where the provider did not carry it.
        // A newer observation replaces the whole set, as the five-minute set is replaced (CryptoTrend8886 reads it).
        val change1hPct8886: Double = Double.NaN,
        val change6hPct8886: Double = Double.NaN,
        val change7dPct8886: Double = Double.NaN,
        val trendObservedAtMs8886: Long = 0L,
    ) {
        val canonicalIdentity6544: String get() = canonicalIdentity6544(chainId, tokenAddress)
        val discoveryUrgency6544: String get() = when {
            isFresh6544 -> "FRESH"
            isTrending || isBoosted || kotlin.math.abs(priceChange24h) >= 8.0 -> "ACTIVE_TRENDING"
            else -> "ESTABLISHED"
        }
        val discoveryAgeHours6544: Double get() = when {
            pairCreatedAtMs > 0L -> ((System.currentTimeMillis() - pairCreatedAtMs).coerceAtLeast(0L) / 3_600_000.0)
            ageHours > 0.0 -> ageHours
            // V5.0.7403 — firstSeenMs is scanner recency, NOT asset age.
            // Unknown market age stays unknown/established instead of becoming
            // a fake fresh launch simply because AATE noticed it now.
            else -> Double.POSITIVE_INFINITY
        }
        val isFresh6544: Boolean get() = !isStatic && discoveryAgeHours6544 < 1.0
        val isProbation6544: Boolean get() = !isStatic && discoveryAgeHours6544 * 60.0 < FRESH_PROBATION_MINUTES_6544
        val opportunityScore6544: Int get() = (qualityScore + when {
            isFresh6544 -> 30
            isTrending -> 12   // scheduling interest, not proof of edge
            isBoosted -> 6     // paid/boosted visibility is weak evidence
            kotlin.math.abs(priceChange24h) in 3.0..12.0 -> 5
            kotlin.math.abs(priceChange24h) > 30.0 -> -10 // already extended
            isStatic -> 5
            else -> 0
        }).coerceIn(0, 120)

        val hasTrustedMarketCap6492: Boolean get() = mcap.isFinite() && mcap > 0.0 && mcapSource in setOf(
            "COINGECKO_MARKET_CAP", "DEXSCREENER_BASE_MINT_MARKET_CAP", "GECKOTERMINAL_MARKET_CAP",
            "BIRDEYE_MARKET_CAP", "STATIC_TRUSTED_MARKET_CAP"
        )

        val emoji: String get() = when {
            isTrending && trendingRank == 0 -> "🔥"
            isTrending                       -> "📈"
            isBoosted                        -> "⚡"
            volume24h > 1_000_000            -> "💎"
            mcap > 10_000_000                -> "🔵"
            mcap > 1_000_000                 -> "🟡"
            else                             -> "⚪"
        }

        val qualityScore: Int get() {
            var s = 0
            if (liquidityUsd > 50_000)   s += 20
            if (liquidityUsd > 200_000)  s += 15
            if (volume24h > 100_000)     s += 20
            if (volume24h > 500_000)     s += 15
            if (isTrending)              s += maxOf(0, 12 - trendingRank.coerceAtLeast(0) * 2)
            if (isBoosted)               s += 4
            if (buys24h > sells24h)      s += 12
            if (ageHours > 24)           s += 5
            // V5.0.7403 — extension is not quality. A +30% day is more
            // likely to need structure/reclaim proof, not another +20 score.
            if (priceChange24h in 2.0..10.0) s += 5
            if (priceChange24h > 30.0)       s -= 10
            return s.coerceIn(0, 100)
        }

        fun fmtPrice(): String = when {
            price == 0.0  -> "—"
            price > 1000  -> "$%.0f".format(price)
            price > 1     -> "$%.4f".format(price)
            price > 0.001 -> "$%.6f".format(price)
            else          -> "$%.8f".format(price)
        }

        fun fmtMcap(): String = when {
            mcap == 0.0   -> "—"
            mcap >= 1e9   -> "$%.1fB".format(mcap / 1e9)
            mcap >= 1e6   -> "$%.1fM".format(mcap / 1e6)
            mcap >= 1e3   -> "$%.0fK".format(mcap / 1e3)
            else          -> "$%.0f".format(mcap)
        }
    }

    /**
     * V5.0.7251 — a price value and a fresh observation are different facts.
     * A carried value is useful for display continuity, but it must never arm
     * an exit or be stamped as a new market tick.
     */
    data class HeldMarkRefresh7251(
        val price: Double,
        val canonicalIdentity: String,
        val observedAtMs: Long,
        val freshObservation: Boolean,
    )

    enum class SortMode { QUALITY, TRENDING, VOLUME, MCAP, CHANGE, NEW, BOOSTED }

    /** V5.0.6544 canonical dynamic identity. Symbol is never identity. */
    fun canonicalIdentity6544(chainId: String, tokenAddress: String): String {
        val token = tokenAddress.trim()
        if (token.startsWith("static:") || token.startsWith("cg:")) return token
        val chain = chainId.trim().lowercase().ifBlank { "unknown" }
        val normalizedToken = if (chain == "solana") token else token.lowercase()
        return "$chain|$normalizedToken"
    }

    // ─── V5.0.8866 §ONE_ASSET_TWO_SPELLINGS ───────────────────────────────────
    // The crypto trader keys a position by this registry's identity ("solana|<mint>"). A LIVE buy is written to the
    // canonical ledger under the mint the wallet holds ("<mint>"), a paper buy under the trader's key. Every comparison
    // between the two was a string equality, so a live Solana position never matched its own ledger row: the trader's
    // position was overwritten by a canonical recovery projection keyed by the bare mint (5.0.8864 report:
    // CRYPTO_CANONICAL_POSITION_PROJECTED_7255=11), and from then on the registry's mark for "solana|<mint>" was not
    // "exactly" the position's "<mint>", so no stop was evaluated and no close was allowed. ADCY, CRIME and Tomás were
    // held for hours at -75 %, -44 % and -20 % under a -10 % floor. The two spellings of one Solana mint are one asset.
    private const val BASE58_8866 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    /** Pure: the Solana mint a position key or ledger mint names ("solana|<mint>" or the mint itself), else null. */
    fun solanaMintOf8866(key: String): String? {
        val k = key.trim()
        val bare = when {
            k.startsWith("solana|") -> k.substring(7)
            k.indexOf('|') >= 0 || k.indexOf(':') >= 0 -> return null
            else -> k
        }
        return bare.takeIf { it.length in 32..44 && it.all { c -> BASE58_8866.indexOf(c) >= 0 } }
    }

    /** Pure: do two keys name the same asset? The same string, or one Solana mint with and without its chain prefix. */
    fun sameAsset8866(a: String, b: String): Boolean {
        val x = a.trim()
        val y = b.trim()
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val mint = solanaMintOf8866(x) ?: return false
        return mint == solanaMintOf8866(y)
    }

    /**
     * Pure: the (chain, address) a held position's key names: a Solana mint in either spelling, or "chain|address" as
     * written. Placeholders (static:, cg:, perps:, unresolved:) and unknown chains name none.
     */
    internal fun heldChainAddress8866(positionKey: String, dynMint: String?): Pair<String, String>? {
        val k = positionKey.trim()
        solanaMintOf8866(k)?.let { return "solana" to it }
        val bar = k.indexOf('|')
        if (bar > 0 && bar < k.length - 1 && k.indexOf(':') < 0) {
            val chain = k.substring(0, bar).lowercase()
            val address = k.substring(bar + 1)
            if (chain != "unknown" && chain != "established" && chain != "coingecko" && address.length >= 20) return chain to address
        }
        return dynMint?.let { solanaMintOf8866(it) }?.let { "solana" to it }
    }

    /** Pure: is [tok] one of the held keys (lower-cased canonical ledger mints)? Either spelling of a Solana mint counts. */
    internal fun isHeldRow8866(tok: DynToken, heldLower: Set<String>): Boolean {
        if (heldLower.isEmpty()) return false
        return sequenceOf(tok.canonicalIdentity6544, tok.tokenAddress, tok.mint)
            .map { it.trim().lowercase() }
            .any { it.isNotBlank() && it in heldLower }
    }

    /**
     * Pure: the rows written to disk: statics and the most recently updated up to [cap], then every held row the cap cut.
     * A held coin whose feeds went quiet was the oldest row in a universe of thousands, so it left the file and, after the
     * next restart, the registry: the position's identity then resolved to nothing (IDENTITY_UNRESOLVED on every tick).
     */
    internal fun persistRows8866(rows: List<DynToken>, heldLower: Set<String>, cap: Int): List<DynToken> {
        val sorted = rows.sortedWith(compareByDescending<DynToken> { it.isStatic }.thenByDescending { it.lastUpdatedMs })
        if (sorted.size <= cap || heldLower.isEmpty()) return sorted.take(cap)
        return sorted.take(cap) + sorted.drop(cap).filter { isHeldRow8866(it, heldLower) }
    }

    /** The canonical ledger's open crypto mints, lower-cased (both spellings of a Solana mint), read once per caller. */
    private fun heldLedgerKeys8866(): Set<String> = try {
        val out = HashSet<String>()
        for (p in com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions()) {
            if (p.assetClass != com.lifecyclebot.engine.truth.AssetClass.CRYPTO_ALT) continue
            val m = p.mint.trim()
            if (m.isBlank()) continue
            out.add(m.lowercase())
            solanaMintOf8866(m)?.let { out.add(it.lowercase()); out.add("solana|$it".lowercase()) }
        }
        out
    } catch (_: Throwable) { emptySet() }

    // ─── State ────────────────────────────────────────────────────────────────

    private val registry     = ConcurrentHashMap<String, DynToken>(4096) // canonical mint/asset-id → row
    private val symbolIndex  = ConcurrentHashMap<String, String>()   // DISPLAY preference only; never execution identity
    private val symbolCandidates6493 = ConcurrentHashMap<String, MutableSet<String>>()

    private fun indexSymbol6493(symbol: String, canonicalKey: String) {
        val sym = symbol.trim().uppercase()
        if (sym.isBlank() || canonicalKey.isBlank()) return
        symbolCandidates6493.computeIfAbsent(sym) { ConcurrentHashMap.newKeySet<String>() }.add(canonicalKey)
        symbolIndex.putIfAbsent(sym, canonicalKey)
    }

    // V5.0.7490 — secondary indexes must shrink with the canonical registry.
    // Symbol maps are display/metadata helpers only; they must never retain
    // evicted canonical identities forever.
    private fun deindexSymbol7490(symbol: String, canonicalKey: String) {
        val sym = symbol.trim().uppercase()
        if (sym.isBlank() || canonicalKey.isBlank()) return
        val candidates = symbolCandidates6493[sym]
        if (candidates != null) {
            candidates.remove(canonicalKey)
            if (candidates.isEmpty()) {
                symbolCandidates6493.remove(sym, candidates)
                symbolIndex.remove(sym, canonicalKey)
            } else if (symbolIndex[sym] == canonicalKey) {
                val replacement = candidates.firstOrNull { registry.containsKey(it) }
                if (replacement != null) symbolIndex[sym] = replacement
                else symbolIndex.remove(sym, canonicalKey)
            }
        } else {
            symbolIndex.remove(sym, canonicalKey)
        }
    }

    // V5.0.7491 — evaluation generations are subordinate to a canonical
    // registry identity. Once a non-held identity has aged out of the 7-day
    // universe, its completed/progress/lease bookkeeping must age out too.
    private fun releaseEvaluationIdentity7491(identity: String) {
        if (identity.isBlank()) return
        evaluationInflight6615.remove(identity)
        evaluationInflightStartedAt6692.remove(identity)
        evaluationCompleted6615.remove(identity)
        evaluationTerminalKeys6615.removeIf { it.startsWith(identity + "|") }
        evaluationProgressKeys6615.removeIf { it.startsWith(identity + "|") }
        evaluationProgressStamp6580.keys.removeIf {
            it.startsWith(identity + EVAL_PROGRESS_SEPARATOR_6692)
        }
        try {
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("CRYPTO_EVALUATION_IDENTITY_RETIRED_7491")
        } catch (_: Throwable) {}
    }

    private val lastDiscoveryCycle = AtomicLong(0L)
    private val lastFreshDiscovery6544 = AtomicLong(0L)
    private val lastActiveDiscovery6544 = AtomicLong(0L)
    private val lastEstablishedDiscovery6544 = AtomicLong(0L)
    private val lastPriceRefresh   = AtomicLong(0L)

    private const val FRESH_DISCOVERY_MS_6544 = 15_000L
    private const val ACTIVE_DISCOVERY_MS_6544 = 60_000L
    private const val ESTABLISHED_DISCOVERY_MS_6544 = 5 * 60_000L
    private const val DISCOVERY_TTL_MS = ESTABLISHED_DISCOVERY_MS_6544
    private const val PRICE_TTL_MS     = 60_000L
    /** V5.0.8855 — the registry's price refresh period, read by admission's stale-price bar for the crypto desk. */
    const val PRICE_REFRESH_MS_8855 = PRICE_TTL_MS
    // V5.0.6819: carry last-known-good price for up to 5 min when DEX or CoinGecko refresh
    // fails transiently (network hiccup, rate limit, blank chainId).  Must stay under
    // DYNAMIC_MARK_MAX_AGE_MS_6654 (10 min) so a genuinely dead feed still settles the position.
    private const val MARK_CARRY_TTL_MS = 5 * 60_000L

    private val networksObserved6544 = ConcurrentHashMap.newKeySet<String>()
    private val dexesObserved6544 = ConcurrentHashMap.newKeySet<String>()
    private val newDiscoveries6544 = AtomicLong(0L)
    private val knownRefreshes6544 = AtomicLong(0L)
    private val freshPoolsDiscovered6544 = AtomicLong(0L)
    private val freshReachedBrain6544 = AtomicLong(0L)
    private val freshReachedFdg6544 = AtomicLong(0L)
    // V5.0.7810 — "fresh reaching V3/FDG" follows the same candidate that was
    // fresh when CryptoBrain first saw it. Four-sample warmup can legitimately
    // age beyond the 15s fresh window before canonical handoff; re-testing
    // tok.isFresh at FDG made real continuity print as zero.
    private val freshBrainIdentityAt7810 = ConcurrentHashMap<String, Long>()
    private const val FRESH_BRAIN_CAUSAL_TTL_MS_7810 = 2L * 60_000L
    private val evaluationStarted6567 = AtomicLong(0L)
    private val evaluationDisposition6567 = ConcurrentHashMap<String, AtomicLong>()
    private val evaluationProgress6570 = ConcurrentHashMap<String, AtomicLong>()
    // V5.0.6615 — one owner and one terminal outcome per canonical
    // chain+token + material-market-state generation.
    private val evaluationInflight6615 = ConcurrentHashMap<String, String>()
    // V5.0.6692 — ownership age belongs to the evaluation lease, not to the
    // token metadata row. Using token.lastUpdatedMs made queue age meaningless
    // and could never prove/reap a genuinely wedged owner.
    private val evaluationInflightStartedAt6692 = ConcurrentHashMap<String, Long>()
    private val evaluationCompleted6615 = ConcurrentHashMap<String, String>()
    private val evaluationTerminalKeys6615 = ConcurrentHashMap.newKeySet<String>()
    private val evaluationProgressKeys6615 = ConcurrentHashMap.newKeySet<String>()
    private val evaluationCoalesced6615 = AtomicLong(0L)
    private val evaluationSuperseded6615 = AtomicLong(0L)
    private val evaluationStaleDropped6615 = AtomicLong(0L)
    private val evaluationRetryableReleased7425 = AtomicLong(0L)
    // V5.0.6580 §P0-f — bounded evidence deadline. First-seen timestamp per
    // (identity, state-key) so a second stamp of the same non-terminal state
    // more than EVIDENCE_TTL_MS_6580 later reaps into STALE_EXPIRED_6580_<state>.
    private val evaluationProgressStamp6580 = ConcurrentHashMap<String, Long>()
    // Canonical identities are themselves `chain|token`. Never parse a progress
    // key with the same pipe delimiter; that reduced `bsc|0x...` to `bsc` and
    // made the global stale reaper unable to find/terminalize the real owner.
    private const val EVAL_PROGRESS_SEPARATOR_6692 = "\u001F"
    // V5.0.6632 §P0-J — ADAPTIVE_SHARED_INTELLIGENCE_DEADLINE (operator
    //   directive Feb 2026: "adaptive evaluation deadline = max(4 *
    //   rollingAverageBotCycleMs, reasonable provider floor)"). A fixed
    //   5-minute TTL was too long relative to actual loop cadence on
    //   healthy runs (355s stuck-inflight seen with 8-12s cycles) and
    //   too short during a choke recovery. The provider floor stays at
    //   the historical 5-minute value so the previous safety-net
    //   behaviour is preserved when the loop is temporarily slow; a
    //   healthy loop (~10s cycles) sees a much tighter 40s adaptive
    //   deadline so specialists that go silent on a candidate cannot
    //   suspend it indefinitely.
    private const val ADAPTIVE_TTL_FLOOR_MS_6632: Long = 40_000L
    private const val ADAPTIVE_TTL_CEIL_MS_6632: Long = 5L * 60L * 1000L
    private fun adaptiveEvidenceTtlMs6632(): Long {
        val avg = try {
            com.lifecyclebot.engine.PipelineHealthCollector.rollingAvgCycleMs6626()
        } catch (_: Throwable) { 0L }
        val computed = if (avg > 0L) 4L * avg else ADAPTIVE_TTL_CEIL_MS_6632
        return computed.coerceIn(ADAPTIVE_TTL_FLOOR_MS_6632, ADAPTIVE_TTL_CEIL_MS_6632)
    }
    // V5.0.7432 — a silent evaluation must not require another callback to
    // release its ownership lease. Pre-7432, the adaptive TTL was only checked
    // when the same identity started again or when some progress event happened.
    // A one-shot worker that disappeared after START therefore remained in
    // evaluationInflight forever (runtime: startEvents=1 terminal=0 inflight=1,
    // oldestQueueAgeMs ~80s with a 40s healthy-loop TTL).
    //
    // This is a lease repair only: the token remains in the registry, the
    // generation is NOT marked completed, and the next pass may evaluate it
    // again. No discovery rows, learning outcomes or positions are deleted.
    private fun reapSilentInflightLeases7432(nowMs: Long = System.currentTimeMillis()): Int {
        val ttl = adaptiveEvidenceTtlMs6632()
        var reaped = 0
        for ((identity, generation) in evaluationInflight6615.entries.toList()) {
            val born = evaluationInflightStartedAt6692[identity] ?: continue
            if (nowMs - born <= ttl) continue
            if (!evaluationInflight6615.remove(identity, generation)) continue
            evaluationInflightStartedAt6692.remove(identity, born)
            evaluationProgressStamp6580.keys.removeIf {
                it.startsWith(identity + EVAL_PROGRESS_SEPARATOR_6692)
            }
            evaluationRetryableReleased7425.incrementAndGet()
            reaped++
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_SILENT_LEASE_REAPED_7432")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "CRYPTO_EVAL_SILENT_LEASE_REAPED_7432",
                    "identity=$identity generation=${generation.hashCode()} ageMs=${nowMs - born} ttlMs=$ttl action=release_for_retry_not_complete",
                )
            } catch (_: Throwable) {}
        }
        return reaped
    }

    private val EVIDENCE_TTL_MS_6580: Long = 5L * 60L * 1000L  // legacy fallback (unused post-6632)
    // V5.0.6587 §P0-4 — global sweep bookkeeping. Reaper runs at most once
    // per SWEEP_INTERVAL_MS regardless of how many progress stamps arrive.
    private val lastGlobalSweepMs6587 = java.util.concurrent.atomic.AtomicLong(0L)
    private val SWEEP_INTERVAL_MS_6587: Long = 30L * 1000L  // sweep every 30s
    private val paperOnlyNoRoute6544 = AtomicLong(0L)
    private val liveRoutable6544 = AtomicLong(0L)
    private val staticEvaluated6544 = AtomicLong(0L)
    private val dynamicEvaluated6544 = AtomicLong(0L)
    private val geckoNetworks6544 = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val geckoNetworkCursor6544 = java.util.concurrent.atomic.AtomicInteger(0)
    // V5.9.495z24 — operator: "the registry should hold 500+ mints in persistent
    // memory and constantly accumulate". Old 1-hour stale window evicted everything
    // not seen on the last cycle. Now: tokens with a real on-chain Solana mint stay
    // for 7 days even if not re-confirmed. CoinGecko-only ("cg:") placeholders keep
    // the original 1-hour window because they aren't directly tradeable anyway.
    private const val TOKEN_STALE_MS         = 7L * 24 * 60 * 60_000L  // 7 days for real mints
    private const val PLACEHOLDER_STALE_MS   = 60 * 60_000L            // 1 hour for cg:/static: keys

    private const val MIN_LIQ_USD      = 5_000.0
    private const val MIN_VOL_24H      = 10_000.0
    private const val FRESH_PROBATION_MINUTES_6544 = 10.0

    // V5.9.495z24 — disk persistence so the universe survives restarts.
    @Volatile private var appCtx: android.content.Context? = null
    private const val PERSIST_FILE = "dynamic_alt_token_registry.json"
    private val persistLock = Any()
    private val persistDirty = java.util.concurrent.atomic.AtomicBoolean(false)
    // V5.0.8033 — 5.0.8031 census: this file was 11,475 KB and was re-serialised as ONE string every 5 s of discovery.
    // At most [MAX_PERSIST_ROWS_8033] rows are written (statics + the most recently updated), streamed row by row, at
    // most once a minute; a file too big to parse safely is set aside at start instead of loaded.
    private const val PERSIST_DEBOUNCE_MS = 60_000L
    const val MAX_PERSIST_ROWS_8033 = 3_000
    private const val MAX_RESTORE_BYTES_8033 = 4L * 1024 * 1024
    @Volatile private var persistJob: Job? = null
    private val persistScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("DynamicAltTokenRegistry"))

    private val http = SharedHttpClient.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val dex        = DexscreenerApi()
    private val cgTrending = CoinGeckoTrending()

    private val searchKeywords = listOf(
        "ai","pepe","dog","cat","trump","elon","sol","moon","pump","meme","defi",
        "nft","game","gpt","baby","inu","doge","shib","floki","bear","bull","chad",
        "based","ape","frog","bonk","wif","bome","zeus","layer","swap","yield","stake"
    )
    private var searchKeywordIdx = 0

    // ─── Init ─────────────────────────────────────────────────────────────────

    /**
     * Verified Solana mainnet mints for well-known tokens.
     * These are used at seed time so live swaps work immediately — before the
     * Jupiter strict-list discovery cycle has had a chance to upgrade "static:*" keys.
     */
    private val KNOWN_SOLANA_MINTS = mapOf(
        // Native / wrapped SOL
        "SOL"      to "So11111111111111111111111111111111111111112",
        // Wormhole-wrapped ETH  (Portal Bridge canonical)
        "ETH"      to "7vfCXTUXx5WJV5JADk17DUJ4ksgau7utNKj4b963voxs",
        // Portal (Wormhole) BTC
        "BTC"      to "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh",
        // Wrapped BTC (Sollet legacy — kept as fallback key)
        "WBTC"     to "9n4nbM75f5Ui33ZbPYXn59EwSgE8CGsHtAeTH5YFeJ9E",
        // USDC & USDT
        "USDC"     to "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
        "USDT"     to "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB",
        // Solana-native blue chips
        "JUP"      to "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
        "RAY"      to "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R",
        "ORCA"     to "orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE",
        // V5.0.7326 — PYTH/JTO/TNSR corrected to the canonical SPL mints
        // (TNSR already matches CryptoAssetRegistry); the old values never quoted.
        "PYTH"     to "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3",
        "DRIFT"    to "DriFtupJYLTosbwoN8koMbEYSx54aFAVLddWsbksjwg7",
        "JTO"      to "jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL",
        "TNSR"     to "TNSRxcUxoT9xBG3de7PiJyTDYu7kskLqcpddxnEJAS6",
        "KMNO"     to "KMNo3nJsBXfcpJTVhZcXLW7RmTwTt4GVFE7suUBo9sS",
        "MSOL"     to "mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So",
        // Solana meme coins  (real on-chain mints — tradeable via Jupiter)
        "BONK"     to "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
        "WIF"      to "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm",
        "POPCAT"   to "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr",
        "BOME"     to "ukHH6c7mMyiWCf1b9pnWe25TSpkDDt3H5pQZgZ74J82",
        "TRUMP"    to "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN",
        "PNUT"     to "2qEHjDLDLbuBgRYvsxhc5D6uDWAivNFZGan56P1tpump",
        "GOAT"     to "CzLSujWBLFsSjncfkh59rUFqvafWcY5tzedWJSuypump",
        "FARTCOIN" to "9BB6NFEcjBCtnNLFko2FqVQBq8HHM13kCyYcdQbgpump",
        "MOODENG"  to "ED5nyyWEzpPPiWimP8vYm7sD7TD3LAt3Q3gRTWHzc8yy",
        "MEW"      to "MEW1gQWJ3nEXg2qgERiKu7FAFj79PHvQVREQUzScPP5",
        "WEN"      to "WENWENvqqNya429ubCdR81ZmD69brwQaaBYY6p3LCpk",
        "SLERF"    to "7BgBvyjrZX1YKz4oh9mjb8ZScatkkwb8DzFx7LoiVkM3",
        "PONKE"    to "5z3EqYQo9HiCEs3R84RCDMu2n7anpDMxRhdK31CR6ZDN",
        "MYRO"     to "HhJpBhRRn4g56VsyLuT8DL5Bv31HkXqsrahTTUCZeZg4",
        "CHILLGUY" to "Df6yfrKC8kZE3KNkrHERKzAetSxbrWeniQfyJY4Jpump",
        "RETARDIO" to "6ogzHhzdrQr9Pgv6hZ2MNze7UrzBMAFyBBWUYp1Fhitx",
        "GME"      to "8wXtPeU6557ETkp9WHFY1n1EcU6NxDvbAggHGsMYiHsB",
        // DeFi / infrastructure with Solana-native presence
        "LINK"     to "2wpTofQ8SkACrkZWrZDjXPitYa8uxmX2SkKNKMRNkSMJ",
        "AAVE"     to "3vAs4D1WE6Na4tCgt4BApgFfENbm8WY7q4cSPD6yypump",
        "UNI"      to "8FU95xFJhUUkyyCLU13HSzDLs7oC4QZdXQHL6SCut352",
        "LDO"      to "HZRCwxP2Vq9PCpPXooayhJ2bxTpo5ZfALpBMRPQ3sPFV",
        "INJ"      to "6McPRfPV6bY1e9hLxWyG54W9i9Epq75QBvXCrPLSoVnM",
        "RAY"      to "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R",
        "FIDA"     to "EchesyfXePKdLtoiZSL8ppeznWjesMFZGoQjeB3s4Xmr",
        "MNGO"     to "MangoCzJ36AjZyKwVj3VnYU4GTonjfVEnJmvvWaxLac",
        "ATLAS"    to "ATLASXmbPQxBUYbxPsV97usA3fPQYEqzQBUHgiFCUsXx",
        "PAXG"     to "GGisdTfU4QFtUEbuvUsxH5iMaGhLdXM3GTFqRa3KZPGH",
    )

    /** Call once at startup — seeds the 56 static PerpsMarket tokens immediately */
    fun seedStaticTokens() {
        PerpsMarket.values()
            .filter { it.isCrypto && !it.isSolPerp }
            .forEach { market ->
                // Use real on-chain mint if we know it; otherwise use placeholder key
                val realMint = KNOWN_SOLANA_MINTS[market.symbol.uppercase()]
                val rawIdentity = realMint ?: "static:${market.symbol}"
                val explicitChain = if (realMint != null) "solana" else "established"
                val key = canonicalIdentity6544(explicitChain, rawIdentity)
                val tok = DynToken(
                    mint      = rawIdentity,
                    tokenAddress = rawIdentity,
                    chainId   = explicitChain,
                    symbol    = market.symbol,
                    name      = market.displayName,
                    isStatic  = true,
                    logoUrl   = getCoinGeckoLogoUrl(market.symbol),
                    sector    = inferSector(market.symbol),
                    source    = "static_enum",
                )
                registry[key] = tok
                indexSymbol6493(market.symbol, key)
            }
        ErrorLogger.info(TAG, "Seeded ${registry.size} static PerpsMarket tokens")
    }

    // ─── V5.9.495z24 — Persistent disk storage ────────────────────────────────
    /**
     * Operator: "the dynamic token registry is meant to be constantly finding
     * new token mints and storing them to ensure they are held in the
     * persistent memory. the crypto trader should have 500 plus tokens mints
     * already in its memory."
     *
     * Three new behaviours wired from this point:
     *   1. init(ctx): hydrate the registry from disk (instant 500+ token startup
     *      if the previous session already discovered them).
     *   2. seedStaticTokens() + restoreFromDisk() are idempotent — call both at
     *      every bot start to combine static enum + persisted dynamic universe.
     *   3. After every discovery cycle, schedule a debounced save() to a JSON
     *      file in app filesDir. We coalesce with PERSIST_DEBOUNCE_MS so a burst
     *      of upserts during one cycle writes once.
     *
     * persistJob lives on persistScope (Dispatchers.IO).
     */
    fun init(context: android.content.Context) {
        appCtx = context.applicationContext
        seedStaticTokens()
        // V5.0.6401 ANR-KILLER — restoreFromDisk showed up in the
        // pipeline health snapshot as a main-thread ANR contributor
        // (SourceFile:237 stall). The registry API guards missing
        // entries by returning null / empty defaults, so restoring
        // asynchronously is safe: worst case, a caller hits the
        // registry during the ~50ms restore window and gets an
        // empty result once (recovered on the next tick).
        Thread({
            try {
                restoreFromDisk()
                ErrorLogger.info(TAG, "Init complete | total=${registry.size} | static=${getStaticCount()} | dynamic=${getDynamicCount()}")
            } catch (t: Throwable) {
                ErrorLogger.warn(TAG, "async restoreFromDisk failed: ${t.message}")
            }
        }, "DynamicAltTokenRegistry-Restore-6401").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }.start()
    }

    /** Schedule a debounced save on background thread. Coalesces bursts. */
    fun scheduleSave() {
        if (appCtx == null) return
        persistDirty.set(true)
        synchronized(persistLock) {
            if (persistJob?.isActive == true) return
            persistJob = persistScope.launch {
                try {
                    delay(PERSIST_DEBOUNCE_MS)
                    if (persistDirty.compareAndSet(true, false)) saveToDisk()
                } catch (_: Throwable) {}
            }
        }
    }

    /** Synchronous save — fire-and-forget on caller thread. */
    internal fun persistObservedWindows8957(o: JSONObject, tok: DynToken): JSONObject =
        o.also { writeObservedWindows9728(tok) { k, v -> it.put(k, v) } }

    private fun writeObservedWindows9728(tok: DynToken, put: (String, Any) -> Unit) {
        fun finite(key: String, value: Double) { put(key, if (value.isFinite()) value else JSONObject.NULL) }
        put("buys5m8832", tok.buys5m8832)
        put("sells5m8832", tok.sells5m8832)
        finite("volume5m8832", tok.volume5m8832)
        finite("change5mPct8832", tok.change5mPct8832)
        put("shortWindowObservedAtMs8832", tok.shortWindowObservedAtMs8832)
        finite("change1hPct8886", tok.change1hPct8886)
        finite("change6hPct8886", tok.change6hPct8886)
        finite("change7dPct8886", tok.change7dPct8886)
        put("trendObservedAtMs8886", tok.trendObservedAtMs8886)
    }

    /** Restore the provider's clocks unchanged. Restart never turns an old observation into a fresh one. */
    internal fun restoreObservedWindows8957(o: JSONObject, tok: DynToken): DynToken = tok.copy(
        buys5m8832 = o.optInt("buys5m8832", -1), sells5m8832 = o.optInt("sells5m8832", -1),
        volume5m8832 = o.optDouble("volume5m8832", Double.NaN),
        change5mPct8832 = o.optDouble("change5mPct8832", Double.NaN),
        shortWindowObservedAtMs8832 = o.optLong("shortWindowObservedAtMs8832", 0L),
        change1hPct8886 = o.optDouble("change1hPct8886", Double.NaN),
        change6hPct8886 = o.optDouble("change6hPct8886", Double.NaN),
        change7dPct8886 = o.optDouble("change7dPct8886", Double.NaN),
        trendObservedAtMs8886 = o.optLong("trendObservedAtMs8886", 0L),
    )

    @Synchronized
    private fun saveToDisk() {
        val ctx = appCtx ?: return
        try {
            val file = java.io.File(ctx.filesDir, PERSIST_FILE)
            var n = 0
            // V5.0.8866 — a held row is always written, whatever its age (persistRows8866)
            val rows8033 = persistRows8866(registry.values.filter { !it.mint.startsWith("cg:") }, heldLedgerKeys8866(), MAX_PERSIST_ROWS_8033)
            file.bufferedWriter().use { w ->
              val rows = com.lifecyclebot.engine.truth.JsonRows9728(w)
              for (tok in rows8033) {
                // Skip CoinGecko-only placeholders — they aren't tradeable and
                // bloat the file. Static keys ARE persisted so logos / sector
                // tags survive restarts.
                rows.row {
                    put("mint", tok.mint)
                    put("symbol", tok.symbol)
                    put("name", tok.name)
                    put("chainId", tok.chainId)
                    put("tokenAddress", tok.tokenAddress)
                    if (tok.dexId.isNotBlank()) put("dexId", tok.dexId)
                    if (tok.logoUrl.isNotBlank()) put("logoUrl", tok.logoUrl)
                    if (tok.pairAddress.isNotBlank()) put("pairAddress", tok.pairAddress)
                    if (tok.quoteAddress.isNotBlank()) put("quoteAddress", tok.quoteAddress)
                    put("pairCreatedAtMs", tok.pairCreatedAtMs)
                    put("firstSeenMs", tok.firstSeenMs)
                    put("price", tok.price)
                    put("priceChange24h", tok.priceChange24h)
                    put("mcap", tok.mcap)
                    put("fdv", tok.fdv)
                    put("mcapSource", tok.mcapSource)
                    put("liquidityUsd", tok.liquidityUsd)
                    put("volume24h", tok.volume24h)
                    put("buys24h", tok.buys24h)
                    put("sells24h", tok.sells24h)
                    put("change24hObservedAtMs8752", tok.change24hObservedAtMs8752)
                    put("txns24hObservedAtMs8752", tok.txns24hObservedAtMs8752)
                    put("ageHours", tok.ageHours)
                    put("source", tok.source)
                    put("isTrending", tok.isTrending)
                    put("trendingRank", tok.trendingRank)
                    put("isBoosted", tok.isBoosted)
                    put("isStatic", tok.isStatic)
                    if (tok.sector.isNotBlank()) put("sector", tok.sector)
                    put("lastUpdatedMs", tok.lastUpdatedMs)
                    put("priceObservedAtMs8372", tok.priceObservedAtMs8372)
                    writeObservedWindows9728(tok) { k, v -> put(k, v) }
                }
              }
              rows.end(); n = rows.count
            }
            ErrorLogger.info(TAG, "💾 Persisted $n tokens to ${file.name} (${file.length() / 1024}KB)")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "saveToDisk failed: ${e.message}")
        }
    }

    /** Hydrate the registry from disk on startup. Idempotent — never overwrites richer in-memory data. */
    @Synchronized
    private fun restoreFromDisk() {
        val ctx = appCtx ?: return
        val file = java.io.File(ctx.filesDir, PERSIST_FILE)
        try { java.io.File(ctx.filesDir, "$PERSIST_FILE.oversize_8033").delete(); java.io.File(ctx.filesDir, "$PERSIST_FILE.oversize").delete() } catch (_: Throwable) {}
        if (!file.exists()) {
            ErrorLogger.info(TAG, "📂 No persisted token file yet — fresh start")
            return
        }
        if (file.length() > MAX_RESTORE_BYTES_8033) {
            try { file.delete() } catch (_: Throwable) {} // V5.0.8119 — set-aside copies were never read again (23MB + 11.5MB on disk)
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ALT_REGISTRY_OVERSIZE_SET_ASIDE_8033") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "📂 ${file.length() / 1024}KB registry file is over the restore cap — set aside, fresh start")
            return
        }
        try {
            val arr = JSONArray(file.readText())
            var loaded = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val mint = o.optString("mint", "").trim()
                if (mint.isBlank()) continue
                if (mint.startsWith("cg:")) continue
                val restoredSource6544 = o.optString("source", "")
                val restoredChain6544 = o.optString("chainId", "").ifBlank {
                    // Source-proven Solana rows may migrate; unknown rows stay unknown.
                    if (restoredSource6544.contains("jupiter", true)) "solana" else ""
                }
                val restoredTokenAddress6544 = o.optString("tokenAddress", mint).ifBlank { mint }
                val restoredKey6544 = canonicalIdentity6544(restoredChain6544, restoredTokenAddress6544)
                // Don't clobber a higher-quality in-memory entry we just seeded.
                val existing = registry[restoredKey6544]
                if (existing != null && !existing.isStatic && existing.lastUpdatedMs > o.optLong("lastUpdatedMs", 0L)) continue
                val restoredMcapSource6493 = o.optString("mcapSource", "").takeIf {
                    it in setOf("DEXSCREENER_BASE_MINT_MARKET_CAP", "GECKOTERMINAL_MARKET_CAP",
                        "BIRDEYE_MARKET_CAP", "STATIC_TRUSTED_MARKET_CAP")
                } ?: ""
                val restoredMcap6493 = o.optDouble("mcap", 0.0).takeIf {
                    restoredMcapSource6493.isNotBlank() && it.isFinite() && it > 0.0
                } ?: 0.0
                val tok = restoreObservedWindows8957(o, DynToken(
                    mint           = mint,
                    symbol         = o.optString("symbol", "").uppercase(),
                    name           = o.optString("name", ""),
                    chainId        = restoredChain6544,
                    tokenAddress    = restoredTokenAddress6544,
                    dexId           = o.optString("dexId", ""),
                    logoUrl        = o.optString("logoUrl", ""),
                    pairAddress    = o.optString("pairAddress", ""),
                    quoteAddress   = o.optString("quoteAddress", ""),
                    pairCreatedAtMs= o.optLong("pairCreatedAtMs", 0L),
                    firstSeenMs    = o.optLong("firstSeenMs", o.optLong("lastUpdatedMs", System.currentTimeMillis())),
                    price          = o.optDouble("price", 0.0),
                    priceChange24h = o.optDouble("priceChange24h", 0.0),
                    mcap           = restoredMcap6493,
                    fdv            = o.optDouble("fdv", 0.0),
                    mcapSource     = restoredMcapSource6493,
                    liquidityUsd   = o.optDouble("liquidityUsd", 0.0),
                    volume24h      = o.optDouble("volume24h", 0.0),
                    buys24h        = o.optInt("buys24h", 0),
                    sells24h       = o.optInt("sells24h", 0),
                    change24hObservedAtMs8752 = o.optLong("change24hObservedAtMs8752", 0L),
                    txns24hObservedAtMs8752 = o.optLong("txns24hObservedAtMs8752", 0L),
                    ageHours       = o.optDouble("ageHours", 0.0),
                    source         = o.optString("source", "restored"),
                    isTrending     = o.optBoolean("isTrending", false),
                    trendingRank   = o.optInt("trendingRank", -1),
                    isBoosted      = o.optBoolean("isBoosted", false),
                    isStatic       = o.optBoolean("isStatic", false),
                    sector         = o.optString("sector", ""),
                    lastUpdatedMs  = o.optLong("lastUpdatedMs", System.currentTimeMillis()),
                    priceObservedAtMs8372 = o.optLong("priceObservedAtMs8372", 0L),
                ))
                // V5.0.7490 — restore under the same canonical chain+token
                // identity used by discovery/upsert. Bare mint keys created a
                // second row for the same asset after the next live refresh.
                registry[restoredKey6544] = tok
                if (tok.symbol.isNotBlank()) indexSymbol6493(tok.symbol, restoredKey6544)
                loaded++
            }
            ErrorLogger.info(TAG, "📂 Restored $loaded tokens from disk")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "restoreFromDisk failed: ${e.message}")
        }
    }

    /** Background discovery scheduler with urgency split (V5.0.6544). */
    @Volatile private var discoveryJob: Job? = null
    fun startBackgroundDiscovery() {
        if (discoveryJob?.isActive == true) return
        discoveryJob = persistScope.launch {
            ErrorLogger.info(TAG, "▶ discovery loop started fresh=15s active=60s established=5m")
            delay(5_000L)
            while (isActive) {
                try { runDiscoveryCycle(); scheduleSave() }
                catch (e: Throwable) { ErrorLogger.warn(TAG, "discovery cycle err: ${e.message}") }
                delay(FRESH_DISCOVERY_MS_6544)
            }
        }
    }

    fun stopBackgroundDiscovery() {
        try { discoveryJob?.cancel() } catch (_: Throwable) {}
        discoveryJob = null
    }

    /** Force all three urgency tiers; used by the manual scan button. */
    suspend fun forceDiscoveryCycle() {
        lastFreshDiscovery6544.set(0L)
        lastActiveDiscovery6544.set(0L)
        lastEstablishedDiscovery6544.set(0L)
        runDiscoveryCycle(forceAll6544 = true)
    }

    suspend fun runDiscoveryCycle(forceAll6544: Boolean = false) {
        val now = System.currentTimeMillis()
        // V5.0.7432 — discovery cadence is the independent lease watchdog.
        // It runs even when the stuck evaluation emits no further progress.
        reapSilentInflightLeases7432(now)
        val freshDue = forceAll6544 || now - lastFreshDiscovery6544.get() >= FRESH_DISCOVERY_MS_6544
        val activeDue = forceAll6544 || now - lastActiveDiscovery6544.get() >= ACTIVE_DISCOVERY_MS_6544
        val establishedDue = forceAll6544 || now - lastEstablishedDiscovery6544.get() >= ESTABLISHED_DISCOVERY_MS_6544
        if (!freshDue && !activeDue && !establishedDue) return
        lastDiscoveryCycle.set(now)
        ErrorLogger.info(TAG, "Discovery cycle fresh=$freshDue active=$activeDue established=$establishedDue total=${registry.size}")

        // Fresh/active discovery must not be choked by the slow-background gate.
        if (freshDue) {
            lastFreshDiscovery6544.set(now)
            fetchDexScreenerBoosted()
            fetchDexScreenerLatestProfiles()
            fetchGeckoPools6544(newPools = true)
        }
        if (activeDue) {
            lastActiveDiscovery6544.set(now)
            fetchDexScreenerKeywordSearch()
            fetchGeckoPools6544(newPools = false)
        }
        if (establishedDue) {
            val skipSlow = try { com.lifecyclebot.engine.LiveExecutionGate.shouldSkipSlowBackgroundScans() } catch (_: Throwable) { false }
            if (!skipSlow) {
                lastEstablishedDiscovery6544.set(now)
                refreshGeckoNetworks6544()
                fetchCoinGeckoMarkets()
                fetchCoinGeckoTrending()
                fetchJupiterTokenList()
            } else ErrorLogger.debug(TAG, "🚦 established discovery deferred — live path busy")
        }

        val realStaleTs = now - TOKEN_STALE_MS
        val placeholderStaleTs = now - PLACEHOLDER_STALE_MS
        var evicted = 0
        var freshEvicted6547 = 0
        // V5.0.7245 — snapshot held crypto identities ONCE. Never perform a
        // canonical-position scan per registry row; this universe is 4k+ assets.
        // V5.0.8866 — one held set for eviction and for the file (heldLedgerKeys8866 / isHeldRow8866)
        val heldCryptoKeys7245: Set<String> = heldLedgerKeys8866()
        registry.entries.removeIf { (_, tok) ->
            if (tok.isStatic) return@removeIf false
            val held7245 = isHeldRow8866(tok, heldCryptoKeys7245)
            if (held7245) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_REGISTRY_HELD_STALE_PRESERVED_7245") } catch (_: Throwable) {}
                return@removeIf false
            }
            val placeholder = tok.tokenAddress.startsWith("cg:") || tok.tokenAddress.startsWith("static:")
            val drop = tok.lastUpdatedMs < if (placeholder) placeholderStaleTs else realStaleTs
            if (drop) {
                evicted++
                deindexSymbol7490(tok.symbol, tok.canonicalIdentity6544)
                releaseEvaluationIdentity7491(tok.canonicalIdentity6544)
                // V5.0.6547 §P1-3 — expose fresh-drop attrition. If a
                // fresh discovery is evicted before hitting the brain,
                // it likely didn't finish enrichment in time. Counter
                // is diagnostic; behaviour unchanged.
                if (tok.isFresh6544) freshEvicted6547++
            }
            drop
        }
        if (freshEvicted6547 > 0) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_FRESH_EVICTED_6547")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "CRYPTO_FRESH_EVICTED_6547",
                "count=$freshEvicted6547 stage=discoveryCycle.eviction paper=false action=diagnose_enrichment_race",
            )
        } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "Discovery complete: ${registry.size} tokens (-$evicted evicted, fresh=$freshEvicted6547)")
        scheduleSave()
    }

    // ─── Public getters ───────────────────────────────────────────────────────

    // V5.0.6905 §THE_SORT_RAN_EVEN_WHEN_THE_RENDER_WAS_SKIPPED.
    //
    // CryptoAltActivity.renderTokenList calls this FIRST, before its own
    // content-diff early-out, so a full copy plus sort of the whole registry
    // was paid on every render pass including the skipped ones. That registry
    // reached 3896 identities in operator 5.0.6899 (up from 938 — the
    // V5.0.6894 lite-api token-list migration populates it far more densely
    // than the dead token.jup.ag endpoint did, so this got materially worse
    // because of that fix).
    //
    // A short-TTL memo collapses the repeat cost to a map lookup. 900ms is
    // deliberately just under the caller's 1Hz UiRefreshGate cadence: a genuine
    // refresh still recomputes, while the duplicate calls inside a single
    // render pass — and any second consumer on the same tick — are free.
    // Deliberately NOT keyed on a mutation revision: prices update constantly,
    // so a revision key would invalidate on every tick and memoise nothing.
    // A sort order up to 900ms stale is invisible in a 1Hz list.
    private data class SortMemo6905(val sortBy: SortMode, val atMs: Long, val rows: List<DynToken>)
    @Volatile private var sortMemo6905: SortMemo6905? = null
    private const val SORT_MEMO_TTL_MS_6905 = 900L

    fun getAllTokens(sortBy: SortMode = SortMode.QUALITY): List<DynToken> {
        val nowMemo6905 = System.currentTimeMillis()
        sortMemo6905?.let { m ->
            if (m.sortBy == sortBy && nowMemo6905 - m.atMs < SORT_MEMO_TTL_MS_6905) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector
                        .labelInc("DYN_TOKEN_SORT_MEMO_HIT_6905")
                } catch (_: Throwable) {}
                return m.rows
            }
        }
        val sorted6905 = sortAllTokens6905(sortBy)
        sortMemo6905 = SortMemo6905(sortBy, nowMemo6905, sorted6905)
        return sorted6905
    }

    private fun sortAllTokens6905(sortBy: SortMode): List<DynToken> {
        val all = registry.values.toList()
        return when (sortBy) {
            SortMode.QUALITY  -> all.sortedByDescending { it.opportunityScore6544 }
            SortMode.TRENDING -> all.sortedWith(compareByDescending<DynToken> { it.isTrending }.thenByDescending { it.qualityScore })
            SortMode.VOLUME   -> all.sortedByDescending { it.volume24h }
            SortMode.MCAP     -> all.sortedByDescending { it.mcap }
            SortMode.CHANGE   -> all.sortedByDescending { it.priceChange24h }
            SortMode.NEW      -> all.sortedByDescending { it.lastUpdatedMs }
            SortMode.BOOSTED  -> all.sortedWith(compareByDescending<DynToken> { it.isBoosted }.thenByDescending { it.qualityScore })
        }
    }

    fun getTokenCount()                        = registry.size
    fun getStaticCount()                       = registry.values.count { it.isStatic }
    fun getDynamicCount()                      = registry.values.count { !it.isStatic }
    fun getTrendingTokens()                    = registry.values.filter { it.isTrending }.sortedBy { it.trendingRank }
    fun getBoostedTokens()                     = registry.values.filter { it.isBoosted }.sortedByDescending { it.qualityScore }
    fun getTokenByCanonicalIdentity6544(identity: String) = registry[identity]
    /** Compatibility metadata lookup. Raw addresses resolve only when unique across chains. */
    fun getTokenByMint(mint: String): DynToken? {
        registry[mint]?.let { return it }
        // V5.0.8818 — a miss used to scan and copy every row (494b46bb CPU sampler: getTokenByMint inside
        // ConcurrentHashMap iteration was the largest trading-side frame, 2.4 % of all CPU stacks: meme mints are looked
        // up here and are almost never rows). Rows are immutable and keyed by canonical id; an address -> key index is
        // rebuilt when the row count changes or every [ADDRESS_INDEX_MAX_AGE_MS_8818]. A hit is checked against the live
        // row (a replaced row rebuilds the index); two rows sharing an address stay ambiguous (null), as before.
        val now = System.currentTimeMillis()
        var idx = addressIndex8818(now, force = false)
        var key = idx.map[mint] ?: return null
        if (key == AMBIGUOUS_8818) return null
        registry[key]?.takeIf { it.tokenAddress == mint || it.mint == mint }?.let { return it }
        idx = addressIndex8818(now, force = true)
        key = idx.map[mint] ?: return null
        if (key == AMBIGUOUS_8818) return null
        return registry[key]?.takeIf { it.tokenAddress == mint || it.mint == mint }
    }

    /**
     * V5.0.8866 — the row of a HELD asset, by the position's own key: the key as written, the exact Solana identity of its
     * mint (a bare mint is keyed "solana|<mint>" here), then the address index. Never a symbol.
     */
    fun heldToken8866(positionKey: String, dynMint: String?): DynToken? {
        val k = positionKey.trim()
        if (k.isNotEmpty()) registry[k]?.let { return it }
        val mint = solanaMintOf8866(k) ?: dynMint?.let { solanaMintOf8866(it) }
        if (mint != null) registry[canonicalIdentity6544("solana", mint)]?.let { return it }
        return dynMint?.trim()?.takeIf { it.isNotEmpty() }?.let { getTokenByMint(it) }
    }

    /**
     * V5.0.8866 — a held position's asset is a row. Returns it, creating a price-less row from the position's own chain and
     * address when the registry has none (cut from the file by a restart, [persistRows8866]); nothing is inferred and the
     * price stays 0 until a mark is observed. A key that names no chain and address (a placeholder) creates nothing.
     */
    fun ensureHeld8866(positionKey: String, dynMint: String?, symbol: String): DynToken? {
        heldToken8866(positionKey, dynMint)?.let { return it }
        val (chain, address) = heldChainAddress8866(positionKey, dynMint) ?: return null
        val sym = symbol.uppercase().trim().ifBlank { address.take(8).uppercase() }
        val seeded = DynToken(mint = address, tokenAddress = address, chainId = chain, symbol = sym, name = sym, price = 0.0,
            source = "held_position_8866", sector = inferSector(sym))
        val key = seeded.canonicalIdentity6544
        if (registry.putIfAbsent(key, seeded) == null) {
            indexSymbol6493(sym, key)
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_REGISTRY_HELD_SEEDED_8866") } catch (_: Throwable) {}
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle("CRYPTO_REGISTRY_HELD_SEEDED_8866",
                    "identity=${key.take(40)} symbol=$sym action=row_recreated_from_the_position")
            } catch (_: Throwable) {}
            scheduleSave()
        }
        return registry[key]
    }

    private class AddressIndex8818(val size: Int, val builtAt: Long, val map: HashMap<String, String>)
    @Volatile private var addressIndex8818: AddressIndex8818? = null
    private const val AMBIGUOUS_8818 = "\u0000AMBIGUOUS_8818"
    private const val ADDRESS_INDEX_MAX_AGE_MS_8818 = 5_000L

    private fun addressIndex8818(nowMs: Long, force: Boolean): AddressIndex8818 {
        val cur = addressIndex8818
        val size = registry.size
        if (!force && cur != null && cur.size == size && nowMs - cur.builtAt < ADDRESS_INDEX_MAX_AGE_MS_8818) return cur
        val m = HashMap<String, String>(size * 2 + 16)
        fun put(address: String, key: String) {
            if (address.isEmpty()) return
            val was = m[address]
            m[address] = if (was == null || was == key) key else AMBIGUOUS_8818
        }
        for ((k, t) in registry) { put(t.tokenAddress, k); put(t.mint, k) }
        return AddressIndex8818(size, nowMs, m).also { addressIndex8818 = it }
    }

    /** Display/metadata lookup only. Ambiguous tickers return null. */
    fun getTokenBySymbol(sym: String): DynToken? {
        val symbol = sym.trim().uppercase()
        val candidates = symbolCandidates6493[symbol].orEmpty().mapNotNull { registry[it] }
            .filter { it.symbol.equals(symbol, true) }
        val trustedMetadata = candidates.filter { it.hasTrustedMarketCap6492 }
        if (trustedMetadata.size == 1) return trustedMetadata.single()
        val staticRows = candidates.filter { it.isStatic }
        if (staticRows.size == 1 && candidates.size == 1) return staticRows.single()
        if (candidates.size == 1) return candidates.single()
        if (candidates.size > 1) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_SYMBOL_AMBIGUOUS_REJECTED_6493")
        } catch (_: Throwable) {}
        return null
    }

    /** Authorizing lookup: a ticker may resolve only when exactly one real mint owns it. */
    fun getUniqueExecutableTokenBySymbol6493(sym: String): DynToken? {
        val symbol = sym.trim().uppercase()
        val candidates = symbolCandidates6493[symbol].orEmpty().mapNotNull { registry[it] }
            .filter { it.symbol.equals(symbol, true) }
            .filter { !it.mint.startsWith("cg:") && !it.mint.startsWith("static:") }
            .filter { com.lifecyclebot.engine.execution.MintIntegrityGate.isLikelyMint(it.mint) }
            .distinctBy { it.mint }
        if (candidates.size > 1) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EXEC_MINT_AMBIGUOUS_REJECTED_6493")
        } catch (_: Throwable) {}
        return candidates.singleOrNull()
    }
    fun getNewTokens(maxAgeHours: Double=24.0) = registry.values
        .filter { !it.isStatic && it.discoveryAgeHours6544 <= maxAgeHours }
        .sortedByDescending { it.opportunityScore6544 }
    /** Existing registry's blended queue: fresh, trending/boosted, changed, then established by opportunity strength.
     *
     *  V5.0.6588 §P0-5 — FRESH-DISCOVERY PRIORITY.
     *  Operator forensic (6580): 772 identities, 157 new, only 1 reaches
     *  CryptoBrain. Root cause: prior blended sort was opportunityScore
     *  DESC then volume24h DESC — fresh tokens have low volume24h so they
     *  never bubble to top-25. Fresh-pool hunter contract required them
     *  first. isFresh6544 now becomes the primary sort key (true first),
     *  then opportunityScore, then volume — every top-25 scan is guaranteed
     *  to include every currently-fresh token before falling through to
     *  established ranking. */
    fun getBlendedOpportunityQueue6544(): List<DynToken> = registry.values.filter { (cryptoMayTrade8789(it.mint) || it.isStatic) && cryptoAsset8970(it) }.sortedWith(  // V5.0.8789 (was 8019); 8970: the crypto trader's own assets
        compareByDescending<DynToken> { it.isFresh6544 }
            // V5.0.7244 — preserve fresh-first discovery, but within each
            // cohort spend scan slots on already-priced/routable evidence first.
            // Unpriced discovery remains in the queue and is hydrated later.
            .thenByDescending { it.price.isFinite() && it.price > 0.0 }
            .thenByDescending { it.liquidityUsd.isFinite() && it.liquidityUsd > 0.0 }
            .thenByDescending { it.opportunityScore6544 }
            .thenByDescending { it.volume24h }
            .thenByDescending { it.lastUpdatedMs }
    )
    fun getTokensBySector(sector: String)      = registry.values.filter { it.sector.equals(sector, true) }.sortedByDescending { it.qualityScore }
    fun getStats()                             = "Total: ${registry.size} | Static: ${getStaticCount()} | Dynamic: ${getDynamicCount()} | Trending: ${getTrendingTokens().size} | Boosted: ${getBoostedTokens().size}"

    fun markEvaluation6544(tok: DynToken) {
        if (tok.isStatic) staticEvaluated6544.incrementAndGet() else dynamicEvaluated6544.incrementAndGet()
    }

    /**
     * V5.0.7244 — truthful CryptoBrain reach. The old markEvaluation6544()
     * incremented "fresh reaching CryptoBrain" before CryptoBrain had actually
     * been consulted. Only the dedicated crypto scoring path may call this.
     */
    fun markCryptoBrainReach7244(tok: DynToken?) {
        if (tok == null) return
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_BRAIN_EVAL_7244") } catch (_: Throwable) {}
        if (tok.isFresh6544) {
            freshReachedBrain6544.incrementAndGet()
            freshBrainIdentityAt7810[tok.canonicalIdentity6544] = System.currentTimeMillis()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_FRESH_BRAIN_6547") } catch (_: Throwable) {}
        }
    }
    private fun evaluationGeneration6615(tok: DynToken): String = listOf(
        tok.chainId.trim().lowercase(), tok.tokenAddress.trim().lowercase(), tok.price.toBits(),
        tok.priceChange24h.toBits(), tok.mcap.toBits(), tok.liquidityUsd.toBits(), tok.volume24h.toBits(),
        tok.buys24h, tok.sells24h, tok.source.trim().uppercase(), tok.isTrending, tok.isBoosted,
    ).joinToString("|")

    /** V5.0.6692 — terminalize the exact ownership generation without
     * reconstructing it from a newer mutable token row. This is the missing
     * primitive that lets timeout/supersede cleanup actually release leases. */
    private fun expireInflightGeneration6692(identity: String, generation: String, reason: String): Boolean {
        if (!evaluationInflight6615.remove(identity, generation)) return false
        evaluationInflightStartedAt6692.remove(identity)
        evaluationCompleted6615[identity] = generation
        val terminalKey = "$identity|$generation"
        if (!evaluationTerminalKeys6615.add(terminalKey)) return true
        val key = reason.uppercase().replace(com.lifecyclebot.engine.Rx9764.of("[^A-Z0-9_]+"), "_").take(72)
        evaluationDisposition6567.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_TERMINAL_6567|$key")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_EXACT_OWNER_REAPED_6692")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "CRYPTO_EVAL_EXACT_OWNER_REAPED_6692",
                "identity=$identity generation=${generation.hashCode()} reason=$key action=release_exact_inflight_owner",
            )
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.7418 — retryable evidence misses release ownership without declaring
     * the generation completed. PRICE_UNAVAILABLE and passive OBSERVE/NO_ACTIONABLE
     * are measurements, not terminal trading outcomes.
     */
    fun releaseEvaluationForRetry7418(tok: DynToken?, reason: String): Boolean {
        if (tok == null) return false
        val identity = tok.canonicalIdentity6544
        val generation = evaluationGeneration6615(tok)
        val removed = evaluationInflight6615.remove(identity, generation)
        if (!removed) return false
        evaluationInflightStartedAt6692.remove(identity)
        evaluationProgressStamp6580.keys.removeIf { it.startsWith(identity + EVAL_PROGRESS_SEPARATOR_6692) }
        evaluationRetryableReleased7425.incrementAndGet()
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_RETRYABLE_RELEASE_7418")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "CRYPTO_EVAL_RETRYABLE_RELEASE_7418",
                "identity=$identity generation=${generation.hashCode()} reason=${reason.take(72)} action=lease_released_generation_not_completed",
            )
        } catch (_: Throwable) {}
        return true
    }

    private fun isRetryableProgress7418(state: String): Boolean {
        val s = state.uppercase()
        return s.contains("CRYPTO_BRAIN_OBSERVE_7244") ||
            s.contains("CRYPTO_FRESH_TAPE_WARMUP_7472") ||
            s.contains("CRYPTO_FRESH_NO_ACTIONABLE_RETRY_7828") ||
            s.contains("SHARED_INTELLIGENCE_BACKLOG_COALESCED") ||
            s.contains("PRICE_UNAVAILABLE")
    }

    /** End-of-pass passive states may release immediately. OBSERVE is deliberately
     * excluded because CryptoAlt stamps it before specialist evaluation completes. */
    private fun releaseAtPassBoundary7425(state: String): Boolean {
        val s = state.uppercase()
        return s.contains("SHARED_INTELLIGENCE_BACKLOG_COALESCED") ||
            s.contains("PRICE_UNAVAILABLE")
    }

    fun markEvaluationStarted6567(tok: DynToken): Boolean {
        // Also reap unrelated silent owners whenever any evaluation makes
        // progress; discovery remains the primary watchdog.
        reapSilentInflightLeases7432()
        val identity = tok.canonicalIdentity6544
        val generation = evaluationGeneration6615(tok)
        val now6692 = System.currentTimeMillis()

        // Reap an owner that exceeded the adaptive evidence deadline even when
        // nobody ever re-stamped its progress state. This closes the one-shot
        // silence leak that could survive for tens of minutes.
        val activeBefore6692 = evaluationInflight6615[identity]
        if (activeBefore6692 != null) {
            val born6692 = evaluationInflightStartedAt6692[identity] ?: now6692
            val expired6692 = now6692 - born6692 > adaptiveEvidenceTtlMs6632()
            if (expired6692) {
                expireInflightGeneration6692(identity, activeBefore6692, "STALE_EXPIRED_INFLIGHT_6692")
            } else if (activeBefore6692 != generation) {
                // A new material generation supersedes the old lease. The old
                // START must receive an explicit terminal before the new START.
                if (expireInflightGeneration6692(identity, activeBefore6692, "SUPERSEDED_BY_NEW_GENERATION_6692")) {
                    evaluationSuperseded6615.incrementAndGet()
                }
            }
        }

        if (evaluationCompleted6615[identity] == generation) {
            evaluationCoalesced6615.incrementAndGet()
            try { com.lifecyclebot.engine.truth.HotLabelCoalescer6626.inc6626("CRYPTO_EVAL_GENERATION_COALESCED_6615") } catch (_: Throwable) {}
            return false
        }
        if (evaluationInflight6615.putIfAbsent(identity, generation) != null) {
            evaluationCoalesced6615.incrementAndGet()
            return false
        }
        evaluationInflightStartedAt6692[identity] = now6692
        evaluationStarted6567.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STARTED_6567") } catch (_: Throwable) {}
        return true
    }
    fun markEvaluationProgress6570(tok: DynToken?, state: String) {
        if (tok == null) return
        val key = state.uppercase().replace(com.lifecyclebot.engine.Rx9764.of("[^A-Z0-9_]+"), "_").take(72)
        evaluationProgress6570.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        val progressGenerationKey6615 = "${tok.canonicalIdentity6544}|${evaluationGeneration6615(tok)}|$key"
        val firstProgress6615 = evaluationProgressKeys6615.add(progressGenerationKey6615)
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_PROGRESS_6570|$key")
            if (firstProgress6615) com.lifecyclebot.engine.ForensicLogger.lifecycle("CRYPTO_EVAL_PROGRESS_6570",
                "identity=${tok.canonicalIdentity6544} symbol=${tok.symbol} chain=${tok.chainId.ifBlank { "unknown" }} state=$key terminal=false coalesced=true")
            else com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_PROGRESS_COALESCED_6615")
        } catch (_: Throwable) {}
        // V5.0.7425 — passive observation/backlog states have completed this
        // evaluation pass. Release the exact generation immediately so the next
        // materially changed observation can be reconsidered without waiting for
        // the adaptive stale lease. This is not a terminal trade outcome.
        if (releaseAtPassBoundary7425(key)) {
            if (releaseEvaluationForRetry7418(tok, key)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_RETRYABLE_PROGRESS_RELEASED_7425") } catch (_: Throwable) {}
            }
        }
        // V5.0.6580 §P0-f — BOUNDED EVIDENCE DEADLINE.
        // Operator directive (6578 forensic): 159/200 crypto evaluations never
        // terminalize because SHARED_INTELLIGENCE_BACKLOG_COALESCED_REQUEUE and
        // SPECIALIST_SILENCE_SHARED_EVIDENCE stamp indefinitely without a
        // deadline. This block records the first-seen timestamp per identity
        // per state key; a second stamp for the same identity/state more than
        // EVIDENCE_TTL_MS after the first triggers a terminal STALE_EXPIRED_6580
        // disposition so operator's 'no permanent missing bucket' invariant
        // holds. Discovery breadth is not reduced — the token remains in the
        // registry, just with an explicit terminal disposition.
        // OBSERVE is still an active evaluation state: keep a stale-reaper
        // stamp for it. Only states that already released at the pass boundary
        // skip the per-identity deadline stamp.
        if (!releaseAtPassBoundary7425(key)) {
            try {
                val progressKey6580 = "${tok.canonicalIdentity6544}$EVAL_PROGRESS_SEPARATOR_6692$key"
                val firstSeenAt = evaluationProgressStamp6580.putIfAbsent(progressKey6580, System.currentTimeMillis())
                if (firstSeenAt != null) {
                    val age = System.currentTimeMillis() - firstSeenAt
                    val ttl6632 = adaptiveEvidenceTtlMs6632()
                    if (age > ttl6632) {
                        evaluationProgressStamp6580.remove(progressKey6580)
                        markEvaluationDisposition6567(tok, "STALE_EXPIRED_6580_$key")
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STALE_REAPED_6580")
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STALE_REAPED_ADAPTIVE_6632")
                    }
                }
            } catch (_: Throwable) {}
        }
        // V5.0.6587 §P0-4 — GLOBAL STALE SWEEP.
        // Operator forensic (6580 → 6586): 438 tokens stuck at
        // SPECIALIST_SILENCE_SHARED_EVIDENCE + SHARED_INTELLIGENCE_BACKLOG_
        // COALESCED_REQUEUE. The per-token TTL added in 6580 catches only
        // re-stamps. If a token is stamped ONCE and never re-appears in a
        // scanner window, its entry sits forever. Every markEvaluationProgress
        // call now also sweeps the whole progress map — any entry older than
        // EVIDENCE_TTL_MS_6580 is reaped as STALE_EXPIRED_6587_<state> even
        // if the caller never revisits it. Batched so at most one sweep
        // per SWEEP_INTERVAL_MS.
        try {
            val nowMs6587 = System.currentTimeMillis()
            if (nowMs6587 - lastGlobalSweepMs6587.get() > SWEEP_INTERVAL_MS_6587) {
                lastGlobalSweepMs6587.set(nowMs6587)
                val iter = evaluationProgressStamp6580.entries.iterator()
                val ttl6632 = adaptiveEvidenceTtlMs6632()
                var reaped = 0
                while (iter.hasNext()) {
                    val entry = iter.next()
                    if (nowMs6587 - entry.value > ttl6632) {
                        val split = entry.key.lastIndexOf(EVAL_PROGRESS_SEPARATOR_6692)
                        if (split > 0) {
                            val identity6587 = entry.key.substring(0, split)
                            val state6587 = entry.key.substring(split + EVAL_PROGRESS_SEPARATOR_6692.length)
                            val activeGeneration6692 = evaluationInflight6615[identity6587]
                            if (activeGeneration6692 != null) {
                                if (isRetryableProgress7418(state6587)) {
                                    evaluationInflight6615.remove(identity6587, activeGeneration6692)
                                    evaluationInflightStartedAt6692.remove(identity6587)
                                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_SOFT_LEASE_EXPIRED_7418") } catch (_: Throwable) {}
                                } else {
                                    expireInflightGeneration6692(
                                        identity6587,
                                        activeGeneration6692,
                                        "STALE_EXPIRED_6587_$state6587",
                                    )
                                }
                            }
                        }
                        iter.remove()
                        reaped++
                    }
                }
                if (reaped > 0) {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STALE_SWEEP_REAPED_6587")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STALE_SWEEP_REAPED_ADAPTIVE_6632")
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "CRYPTO_EVAL_STALE_SWEEP_6587",
                            "reaped=$reaped mapSize=${evaluationProgressStamp6580.size}",
                        )
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    fun markEvaluationDisposition6567(tok: DynToken?, reason: String) {
        if (tok == null) return
        val identity = tok.canonicalIdentity6544
        val generation = evaluationGeneration6615(tok)
        val activeGeneration = evaluationInflight6615[identity]
        if (activeGeneration != null && activeGeneration != generation) {
            evaluationStaleDropped6615.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_STALE_COMPLETION_DROPPED_6615") } catch (_: Throwable) {}
            return
        }
        val terminalKey6615 = "$identity|$generation"
        if (!evaluationTerminalKeys6615.add(terminalKey6615)) {
            evaluationCoalesced6615.incrementAndGet()
            return
        }
        evaluationInflight6615.remove(identity, generation)
        evaluationInflightStartedAt6692.remove(identity)
        evaluationCompleted6615[identity] = generation
        val key = reason.uppercase().replace(com.lifecyclebot.engine.Rx9764.of("[^A-Z0-9_]+"), "_").take(72)
        evaluationDisposition6567.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EVAL_TERMINAL_6567|$key")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("CRYPTO_EVAL_TERMINAL_6567",
                "identity=$identity symbol=${tok.symbol} chain=${tok.chainId.ifBlank { "unknown" }} dex=${tok.dexId.ifBlank { "unknown" }} generation=${generation.hashCode()} reason=$key")
        } catch (_: Throwable) {}
    }

    fun markFdgReach6544(tok: DynToken?, liveRoutable: Boolean, paperOnlyNoRoute: Boolean) {
        val now7810 = System.currentTimeMillis()
        val freshAtBrain7810 = tok?.canonicalIdentity6544?.let { id ->
            val at = freshBrainIdentityAt7810[id]
            if (at != null && now7810 - at in 0L..FRESH_BRAIN_CAUSAL_TTL_MS_7810) true
            else {
                if (at != null) freshBrainIdentityAt7810.remove(id, at)
                false
            }
        } == true
        if (freshAtBrain7810 || tok?.isFresh6544 == true) {
            freshReachedFdg6544.incrementAndGet()
            // V5.0.7810 — causal fresh-at-brain continuity, not a second age test.
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_FRESH_FDG_6547") } catch (_: Throwable) {}
        }
        if (liveRoutable) liveRoutable6544.incrementAndGet()
        if (paperOnlyNoRoute) paperOnlyNoRoute6544.incrementAndGet()
    }
    private data class DiscoveryReportMemo7492(val atMs: Long, val text: String)
    @Volatile private var discoveryReportMemo7492: DiscoveryReportMemo7492? = null
    private const val DISCOVERY_REPORT_TTL_MS_7492 = 5_000L

    fun discoveryReport6544(): String {
        val now7492 = System.currentTimeMillis()
        discoveryReportMemo7492?.let { memo ->
            if (now7492 - memo.atMs < DISCOVERY_REPORT_TTL_MS_7492) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_DISCOVERY_REPORT_REUSED_7492") } catch (_: Throwable) {}
                return memo.text
            }
        }
        val rows = registry.values.toList()
        val byChain = rows.groupingBy { it.chainId.ifBlank { "unknown" } }.eachCount().toList().sortedByDescending { it.second }
        val lt5 = rows.count { !it.isStatic && it.discoveryAgeHours6544 < (5.0 / 60.0) }
        val lt15 = rows.count { !it.isStatic && it.discoveryAgeHours6544 < (15.0 / 60.0) }
        val lt1h = rows.count { !it.isStatic && it.discoveryAgeHours6544 < 1.0 }
        val report7492 = buildString {
            append("networks observed=").append(networksObserved6544.sorted().joinToString(",")).append('\n')
            append("DEXes observed=").append(dexesObserved6544.sorted().joinToString(",")).append('\n')
            append("fresh pools discovered=").append(freshPoolsDiscovered6544.get()).append('\n')
            append("unique chain+token identities=").append(rows.map { it.canonicalIdentity6544 }.toSet().size).append('\n')
            append("discoveries by chain=").append(byChain.joinToString { "${it.first}:${it.second}" }).append('\n')
            append("pool cohorts <5m=").append(lt5).append(" <15m=").append(lt15).append(" <1h=").append(lt1h).append('\n')
            append("new vs previously-known=").append(newDiscoveries6544.get()).append('/').append(knownRefreshes6544.get()).append('\n')
            append("fresh reaching CryptoBrain=").append(freshReachedBrain6544.get()).append('\n')
            append("fresh reaching V3/FDG=").append(freshReachedFdg6544.get()).append('\n')
            append("paper-only unavailable live route=").append(paperOnlyNoRoute6544.get()).append('\n')
            append("live-routable candidates=").append(liveRoutable6544.get()).append('\n')
            // V5.0.7156 — WHY the crypto trader refuses, broken out by route.
            //
            // Operator: "crypto trader is making 0 trades." The refusal is
            // CRYPTO_ENTRY_REFUSED_NOT_REAL_TRADEABLE_7005 (92 in their
            // 5.0.7155 session) from CryptoAltTrader:2071, and the answer to
            // "is that correct?" hinges entirely on WHICH route it saw:
            //
            //   NO_ROUTE_RESOLVED  — the resolver returned nothing. An
            //                        ABSENCE. Refusing on it is the same
            //                        defect class as every other one this
            //                        run of builds has removed.
            //   NO_ROUTE_AVAILABLE — the resolver looked and found none. A
            //                        MEASUREMENT. Refusing is correct.
            //   CEX_ONLY / other   — a real venue this app cannot reach.
            //                        Refusing is correct.
            //
            // CryptoAltTrader:2076 has always written that distinction as a
            // per-route counter, but it lands in the unprinted tail of ~1300
            // labels, so the aggregate is all anyone ever sees — and the
            // aggregate cannot answer the only question that matters. Same
            // shape as RUNTIME_OPEN_REJECTED_INVARIANT_6636 before 7152: one
            // number covering causes with opposite fixes.
            try {
                val byRoute7156 = com.lifecyclebot.engine.PipelineHealthCollector
                    .labelsWithPrefix7156("CRYPTO_ENTRY_REFUSED_NOT_REAL_TRADEABLE_7005_")
                    .entries
                    .sortedByDescending { it.value }
                    .joinToString(",") {
                        "${it.key.removePrefix("CRYPTO_ENTRY_REFUSED_NOT_REAL_TRADEABLE_7005_")}=${it.value}"
                    }
                    .ifBlank { "none" }
                append("crypto refusal by route 7156=[").append(byRoute7156).append("]\n")
            } catch (_: Throwable) {}
            // V5.0.7318 — why a dispatched live crypto buy did not open.
            try {
                val notOpened7318 = com.lifecyclebot.engine.PipelineHealthCollector
                    .labelsWithPrefix7156("CRYPTO_LIVE_NOT_OPENED_7318_")
                    .entries
                    .sortedByDescending { it.value }
                    .joinToString(",") { "${it.key.removePrefix("CRYPTO_LIVE_NOT_OPENED_7318_")}=${it.value}" }
                    .ifBlank { "none" }
                append("crypto live not-opened by reason 7318=[").append(notOpened7318).append("]\n")
            } catch (_: Throwable) {}
            append("static-vs-dynamic evaluation share=").append(staticEvaluated6544.get()).append('/').append(dynamicEvaluated6544.get()).append('\n')
            val terminal6567 = evaluationDisposition6567.values.sumOf { it.get() }
            val retryReleased7425 = evaluationRetryableReleased7425.get()
            append("evaluation outcomes=startEvents:").append(evaluationStarted6567.get())
                .append(" terminal:").append(terminal6567)
                .append(" retryReleased:").append(retryReleased7425)
                .append(" inflight:").append(evaluationInflight6615.size)
                .append(" read=retryReleased_is_nonterminal_completed_pass_not_missing").append('\n')
            val oldestInflightAge6615 = evaluationInflightStartedAt6692.values
                .minOrNull()?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) } ?: 0L
            append("evaluation ownership queueSize=0 uniqueCandidateCount=").append(registry.size)
                .append(" inflightCount=").append(evaluationInflight6615.size)
                .append(" coalescedCount=").append(evaluationCoalesced6615.get())
                .append(" supersededCount=").append(evaluationSuperseded6615.get())
                .append(" staleDroppedCount=").append(evaluationStaleDropped6615.get())
                .append(" oldestQueueAgeMs=").append(oldestInflightAge6615).append('\n')
            append("evaluation non-terminal progress=").append(evaluationProgress6570.entries
                .sortedByDescending { it.value.get() }.joinToString { "${it.key}:${it.value.get()}" }).append('\n')
            append("evaluation terminal reasons=").append(evaluationDisposition6567.entries
                .sortedByDescending { it.value.get() }.joinToString { "${it.key}:${it.value.get()}" })
        }
        discoveryReportMemo7492 = DiscoveryReportMemo7492(now7492, report7492)
        return report7492
    }

    /** Update live price for a static token (called from PerpsMarketDataFetcher callback) */
    fun updateStaticPrice(symbol: String, price: Double, change24h: Double, mcap: Double, vol24h: Double,
                          priceObservedAtMs8372: Long = 0L) {
        val key = "static:$symbol"
        val existingEntry = registry.entries.firstOrNull { it.value.isStatic && it.value.symbol.equals(symbol, true) } ?: return
        val existing = existingEntry.value
        registry[existingEntry.key] = existing.copy(
            price = price, priceChange24h = change24h,
            mcap = mcap.takeIf { it.isFinite() && it > 0.0 } ?: existing.mcap,
            mcapSource = if (mcap.isFinite() && mcap > 0.0) "STATIC_TRUSTED_MARKET_CAP" else existing.mcapSource,
            volume24h = vol24h, lastUpdatedMs = System.currentTimeMillis(),
            priceObservedAtMs8372 = priceObservedAtMs8372,
        )
    }

    /**
     * V5.9.147 — lazy price fallback for tokens seeded without price.
     *
     * Jupiter strict (`fetchJupiterTokenList`) dumps ~200+ verified mints into
     * the registry with `price=0.0` — they never get scanned downstream
     * because `runDynamicTokenScan` short-circuits on `price<=0`. The result
     * was a DynScan "ghost town": universe=201 but scanned=0.
     *
     * This helper does a best-effort, cache-first, rate-limited DexScreener
     * lookup and hydrates the registry entry in place so the next scan cycle
     * can analyze the token. Returns the resolved price (0 if still unknown).
     *
     * Safe to call from the hot scan loop: `DexscreenerApi.getBestPair` is
     * 45s-cached and RateLimiter-gated, so it will silently return null under
     * load rather than hammering the API.
     */
    // V5.0.7245: carry is display continuity, not a fresh observation.
    // Ownership persists separately; never forge freshness by touching lastUpdatedMs.
    private fun carryForwardPrice6819(existing: DynToken, ageMs: Long): Double {
        if (!existing.price.isFinite() || existing.price <= 0.0 || ageMs > MARK_CARRY_TTL_MS) return 0.0
        return existing.price
    }

    /**
     * V5.0.7164 §"CANNOT USE A DEX ROUTE" WAS BEING READ AS "HAS NO PRICE".
     *
     * PRICE_UNAVAILABLE is the single largest terminal disposition in the
     * crypto lane on the operator's 5.0.7161 device — 1,403 of them, against
     * intent=113 and dispatch=1. CryptoAltTrader:813 dispositions a token
     * PRICE_UNAVAILABLE the moment refreshPriceForMintBlocking returns 0, and
     * for a `cg:` identity that function returned 0 by construction once the
     * carry window lapsed: the only refresh route it knows is DexScreener by
     * mint, a CoinGecko id has no mint, so the branch just gave up.
     *
     * Nothing else re-priced them either. fetchCoinGeckoMarkets() only runs on
     * the discovery cycle and only covers the top-500-by-volume page set, so a
     * `cg:` token discovered by trending — which arrives with price=0 — could
     * never be priced at all. The absence of a DEX route was recorded as the
     * absence of a price, which is the same substitution §6982 names.
     *
     * CoinGecko's keyless simple/price takes a comma-separated id list, so the
     * whole cohort is repaired by ONE request. Batched, TTL'd to stay inside
     * the free tier, and it never invents a number: ids CoinGecko does not
     * return are left exactly as they were and still fall through to the carry
     * window below.
     */
    private const val CG_BATCH_TTL_MS_7164   = 90_000L
    private const val CG_BATCH_MAX_IDS_7164  = 100
    @Volatile private var cgBatchAtMs7164: Long = 0L
    private val cgBatchLock7164 = Any()

    private fun refreshCoinGeckoPricesBlocking7164(wantedKey: String): Double {
        synchronized(cgBatchLock7164) {
            val now = System.currentTimeMillis()
            val already = registry[wantedKey]?.price ?: 0.0
            if (now - cgBatchAtMs7164 < CG_BATCH_TTL_MS_7164) {
                // A sibling call already spent this window's request; whatever
                // it wrote is the freshest reading available.
                return already.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            }
            cgBatchAtMs7164 = now
            val ids = LinkedHashSet<String>()
            registry[wantedKey]?.tokenAddress?.removePrefix("cg:")?.trim()
                ?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
            for (t in registry.values) {
                if (ids.size >= CG_BATCH_MAX_IDS_7164) break
                if (!t.tokenAddress.startsWith("cg:")) continue
                val id = t.tokenAddress.removePrefix("cg:").trim()
                if (id.isBlank()) continue
                val age = com.lifecyclebot.engine.NativeDecisionEnrollment8372.priceAge8870(t.priceObservedAtMs8372, now)
                if (t.price > 0.0 && age <= PRICE_TTL_MS) continue
                ids.add(id)
            }
            if (ids.isEmpty()) return already.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val url = "https://api.coingecko.com/api/v3/simple/price" +
                "?ids=${ids.joinToString(",")}" +
                "&vs_currencies=usd&include_24hr_change=true&include_24hr_vol=true&include_last_updated_at=true"
            val body = httpGet(url)
            if (body.isNullOrBlank()) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CG_BATCH_PRICE_REFRESH_FAILED_7164")
                } catch (_: Throwable) {}
                return already.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            }
            var repaired = 0
            try {
                val json = JSONObject(body)
                for (id in ids) {
                    val row = json.optJSONObject(id) ?: continue
                    val px = row.optDouble("usd", 0.0)
                    if (!px.isFinite() || px <= 0.0) continue
                    val key = "cg:$id"
                    val tok = registry[key] ?: continue
                    registry[key] = tok.copy(
                        price = px,
                        priceObservedAtMs8372 = row.optLong("last_updated_at", 0L).takeIf { it in 1L..Long.MAX_VALUE / 1000L }?.times(1000L) ?: 0L,
                        priceChange24h = row.optDouble("usd_24h_change", tok.priceChange24h)
                            .takeIf { it.isFinite() } ?: tok.priceChange24h,
                        change24hObservedAtMs8752 = if (row.has("usd_24h_change") && !row.isNull("usd_24h_change"))
                            System.currentTimeMillis() else tok.change24hObservedAtMs8752,
                        volume24h = row.optDouble("usd_24h_vol", 0.0)
                            .takeIf { it.isFinite() && it > 0.0 } ?: tok.volume24h,
                        lastUpdatedMs = System.currentTimeMillis(),
                    )
                    repaired++
                }
            } catch (e: Throwable) {
                ErrorLogger.warn(TAG, "CG batch price 7164: ${e.message}")
            }
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CG_BATCH_PRICE_REFRESH_7164")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "CG_BATCH_PRICE_REFRESH_7164",
                    "asked=${ids.size} repaired=$repaired wanted=${wantedKey.take(24)}",
                )
            } catch (_: Throwable) {}
            return registry[wantedKey]?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        }
    }

    /**
     * V5.0.7167 §THE LANE SPENT ITS WHOLE BUDGET ON TOKENS IT REFUSED TO PRICE.
     *
     * Operator's 5.0.7166:
     *
     *   evaluation terminal reasons = PRICE_UNAVAILABLE:989   (of 1000)
     *   CRYPTO_ALT candidate=8 submit=4 ... open=2
     *
     * Ninety-nine percent of the crypto lane's evaluation budget terminates
     * on "we could not price it", and CryptoAltTrader:813 issues that verdict
     * the instant refreshPriceForMintBlocking returns 0. This function had
     * exactly one price route for a real chain token: DexScreener, by mint.
     * A Jupiter-strict-list mint with no DexScreener pair — and the universe
     * holds 3,485 solana identities — could never be priced, so the lane
     * re-discovered that about the same tokens on every pass.
     *
     * Meanwhile, on the same device, in the same minute:
     *
     *   defillama sr=100%   jupiter sr=100%   raydium sr=100%   helius sr=99%
     *   §7088 quotesBySource=[JUPITER=82,DEFILLAMA=50,RAYDIUM=48,HELIUS_DAS=39]
     *
     * The marks path already prices solana mints from four healthy providers
     * in parallel and had no connection to this one. Ask it. Batched, so one
     * pass prices the cohort; TTL'd so a dead mint is not re-asked every
     * cycle; and it invents nothing — a mint nobody can price still returns
     * 0 and still terminates as PRICE_UNAVAILABLE, which is then a real
     * finding rather than a missing route.
     */
    // V5.0.7171 §ONE GLOBAL TIMER RATIONED A FIX FOR SEVEN THOUSAND TOKENS.
    //
    // 7167's rescue fired THREE times on the operator's 5.0.7169 —
    // SOL_MARK_RESCUE_7167=3 against CRYPTO_EVAL_TERMINAL|PRICE_UNAVAILABLE
    // =1374 — because one `solRescueAtMs7167` timer gated every mint. A 60s
    // window and a 60-mint batch is 60 mints a minute at best; the universe
    // reached 7,020 solana identities and 16 chains that session, and the
    // evaluation loop walks it far faster than that. The rescue was real and
    // rationed to irrelevance.
    //
    // A global clock is the wrong instrument because the thing being limited
    // is per-mint work. Replaced with what actually needs bounding:
    //
    //   • a short floor between batches, so the fan-out is not hammered;
    //   • a PER-MINT cooldown, so a mint nobody could price is not re-asked
    //     every pass while a mint never tried goes straight through;
    //   • a wider batch, since resolve7088 already chunks internally
    //     (30/40/100 per source) and one pass costs the same round trip.
    //
    // A mint still returns 0 when no feed answers, and still terminates as
    // PRICE_UNAVAILABLE. The difference is that it will have been asked.
    private const val SOL_RESCUE_MIN_GAP_MS_7171 = 3_000L
    private const val SOL_RESCUE_MISS_COOLDOWN_MS_7171 = 10L * 60_000L
    private const val SOL_RESCUE_MAX_MINTS_7167 = 240
    @Volatile private var solRescueAtMs7167: Long = 0L
    private val solRescueLock7167 = Any()
    private val solRescueMissAtMs7171 = ConcurrentHashMap<String, Long>()

    private fun rescueSolanaPriceBlocking7167(existing: DynToken): Double {
        val addr = existing.tokenAddress.trim()
        if (addr.isBlank() || addr.startsWith("cg:") || addr.startsWith("static:")) return 0.0
        if (!existing.chainId.trim().equals("solana", true)) return 0.0
        synchronized(solRescueLock7167) {
            val now = System.currentTimeMillis()
            val key = existing.canonicalIdentity6544
            // This mint was asked recently and nobody answered. Asking again
            // this minute cannot produce a different answer, and it would
            // spend the batch on a known miss instead of an untried mint.
            val missedAt7171 = solRescueMissAtMs7171[addr] ?: 0L
            if (now - missedAt7171 < SOL_RESCUE_MISS_COOLDOWN_MS_7171) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SOL_MARK_RESCUE_MINT_COOLING_7171") } catch (_: Throwable) {}
                return registry[key]?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            }
            if (now - solRescueAtMs7167 < SOL_RESCUE_MIN_GAP_MS_7171) {
                return registry[key]?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            }
            solRescueAtMs7167 = now
            val mints = LinkedHashSet<String>()
            mints.add(addr)
            for (t in registry.values) {
                if (mints.size >= SOL_RESCUE_MAX_MINTS_7167) break
                if (!t.chainId.trim().equals("solana", true)) continue
                if (!cryptoAsset8970(t)) continue   // V5.0.8970 — a meme coin's mark is the meme trader's to read, not this batch's
                val a = t.tokenAddress.trim()
                if (a.isBlank() || a.startsWith("cg:") || a.startsWith("static:")) continue
                val age = com.lifecyclebot.engine.NativeDecisionEnrollment8372.priceAge8870(t.priceObservedAtMs8372, now)
                if (t.price > 0.0 && age <= PRICE_TTL_MS) continue
                // V5.0.7171 — spend the batch on mints nobody has tried, not
                // on the ones that just came back empty.
                if (now - (solRescueMissAtMs7171[a] ?: 0L) < SOL_RESCUE_MISS_COOLDOWN_MS_7171) continue
                mints.add(a)
            }
            val marks = try {
                com.lifecyclebot.network.ParallelMarkFanout7088.resolve7088(mints.toList())
            } catch (_: Throwable) { emptyMap() }
            var repaired = 0
            if (marks.isNotEmpty()) {
                // Solana fanout cannot write a same-address row on another chain.
                for ((mint, mark) in marks) {
                    if (mint !in mints) continue
                    val tok = registry[canonicalIdentity6544("solana", mint)] ?: continue
                    val px = mark.priceUsd
                    if (!tok.chainId.equals("solana", true) || !CryptoEntryFlow9764.usable(mint,
                            tok.tokenAddress, px, mark.observedAtMs8521, System.currentTimeMillis(), PRICE_TTL_MS,
                            mark.sourceCount, mark.corroborated)) continue
                    // The fan-out has carried its observation clock since 8521. Dropping it here made a
                    // successful live read become an unobserved price at the canonical admission boundary.
                    if (observeHeldMarkAt8800(tok.canonicalIdentity6544, px, mark.observedAtMs8521)) repaired++
                }
            }
            // V5.0.7171 — remember who answered and who did not. A mint that
            // priced is cleared immediately; a mint no feed returned is
            // rested so the next batch can reach untried ones. Bounded so the
            // map cannot outgrow the universe it describes.
            if (solRescueMissAtMs7171.size > 16384) solRescueMissAtMs7171.clear()
            var cooled7171 = 0
            for (m in mints) {
                val priced7171 = marks[m]?.priceUsd?.takeIf { it.isFinite() && it > 0.0 } != null
                if (priced7171) solRescueMissAtMs7171.remove(m)
                else { solRescueMissAtMs7171[m] = System.currentTimeMillis(); cooled7171++ }
            }
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SOL_MARK_RESCUE_7167")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "SOL_MARK_RESCUE_7167",
                    "asked=${mints.size} repaired=$repaired cooled=$cooled7171 " +
                        "coolingNow=${solRescueMissAtMs7171.size} wanted=${addr.take(12)}",
                )
            } catch (_: Throwable) {}
            return registry[key]?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        }
    }

    fun refreshPriceForMintBlocking(
        identityOrAddress: String, forceRefresh: Boolean = false, requireSignalInputs8752: Boolean = false,
        maxCacheAgeMs8870: Long = if (forceRefresh) 15_000L else PRICE_TTL_MS,
    ): Double {
        var existing = registry[identityOrAddress] ?: getTokenByMint(identityOrAddress) ?: return 0.0
        val nowMs8870 = System.currentTimeMillis()
        val maxAge8870 = maxCacheAgeMs8870.coerceIn(0L, PRICE_TTL_MS)
        // The Solana stream already writes the shared fact store. Use that exact mint's dated observation
        // before asking an HTTP provider; a metadata merge cannot make an older registry price win.
        if (existing.chainId.equals("solana", true)) {
            val shared8870 = try {
                val rows = com.lifecyclebot.engine.BotService.status.tokens
                val row = synchronized(rows) { rows[existing.tokenAddress] }
                row?.let { com.lifecyclebot.engine.truth.TokenFacts.priceFact(it) }
            } catch (_: Throwable) { null }
            if (shared8870 != null && shared8870.rank >= com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER &&
                !com.lifecyclebot.engine.truth.TokenFacts.seedPrice8559(shared8870.source) &&
                !com.lifecyclebot.engine.truth.MarketDataProvenance6471.isKnownStandaloneSentinelPrice6658(shared8870.value) &&
                com.lifecyclebot.engine.NativeDecisionEnrollment8372.observedPriceAt(
                    shared8870.value, shared8870.value, shared8870.observedAtMs, nowMs8870, maxAge8870) > 0L) {
                observeHeldMarkAt8800(existing.canonicalIdentity6544, shared8870.value, shared8870.observedAtMs)
                existing = registry[existing.canonicalIdentity6544] ?: existing
            }
        }
        val ageMs = com.lifecyclebot.engine.NativeDecisionEnrollment8372.priceAge8870(existing.priceObservedAtMs8372, nowMs8870)
        // A priced registry row may still have zero observed transactions AND
        // no price-change reading. A normal mark refresh can reuse its price;
        // a bounded crypto signal-hydration request must instead ask for the
        // provider's missing fields, even while that price is fresh.
        if (existing.price.isFinite() && existing.price > 0.0 && ageMs <= maxAge8870 && !requireSignalInputs8752) return existing.price
        // V5.0.7164 — a CoinGecko identity has no DEX mint route, but it does
        // have a price; ask the source that issued the id. Only when that comes
        // back empty do we fall back to carrying the last known mark.
        if (existing.tokenAddress.startsWith("cg:")) {
            val fetched7164 = try {
                refreshCoinGeckoPricesBlocking7164(existing.canonicalIdentity6544)
            } catch (_: Throwable) { 0.0 }
            if (fetched7164 > 0.0) return fetched7164
            return existing.price.takeIf { it.isFinite() && it > 0.0 && ageMs <= MARK_CARRY_TTL_MS } ?: 0.0
        }
        // Static symbol placeholders still have no route of any kind.
        if (existing.tokenAddress.startsWith("static:")) {
            return existing.price.takeIf { it.isFinite() && it > 0.0 && ageMs <= MARK_CARRY_TTL_MS } ?: 0.0
        }
        val chain = existing.chainId.trim().lowercase()
        // Blank/unknown/established chain has no DEX route. Carry the value for
        // display continuity without touching the observation timestamp.
        if (chain.isBlank() || chain == "unknown" || chain == "established") {
            return carryForwardPrice6819(existing, ageMs)
        }
        val pair = try { dex.getBestPair(chain, existing.tokenAddress, maxCacheAgeMs8870 = maxAge8870) } catch (_: Exception) { null }
        // V5.0.6819: transient DEX failure — carry last-known price rather than returning 0 after 60s.
        //
        // V5.0.7274 §A CARRIED NUMBER IS NOT AN OBSERVATION. On 5.0.7273 six
        // CRYPTO_ALT paper positions on solana-chain mints were opened at
        // 10:52:35 and every one of them was closed by DEAD_TOKEN_NO_PRICE_EXIT
        // at 11:07–11:08 — fifteen minutes with the mark never once moving off
        // the entry price. CRYPTO_DYN_MARK_STALE_OR_MISSING_6654=8222,
        // CRYPTO_HELD_MARK_REFRESH_COALESCED_7251=7563, SOL_MARK_RESCUE_7167=4.
        // The held refresh WAS asked; it took this branch: DexScreener was
        // rate-limited (MARK_BATCH_EMPTY_6970=1049), the carry window handed
        // back the five-minute-old price with its old timestamp, and the
        // solana rescue below — the eight-feed fan-out that priced 9,994
        // corroborated marks in the same session — was only reached once the
        // carry window had lapsed. A stale carry for a solana mint is now the
        // fallback of the rescue, not the other way round.
        val solanaChain7274 = chain == "solana"
        if (pair == null) {
            if (solanaChain7274) {
                val rescued7274 = rescueSolanaPriceBlocking7167(existing)
                if (rescued7274 > 0.0) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DYN_MARK_SOLANA_RESCUE_BEFORE_CARRY_7274") } catch (_: Throwable) {}
                    return rescued7274
                }
            }
            val carried6819 = carryForwardPrice6819(existing, ageMs)
            if (carried6819 > 0.0) return carried6819
            return if (solanaChain7274) 0.0 else rescueSolanaPriceBlocking7167(existing)
        }
        val price = pair.candle.priceUsd
        if (!price.isFinite() || price <= 0.0) return rescueSolanaPriceBlocking7167(existing)
        val key = existing.canonicalIdentity6544
        // The HTTP call can overlap discovery/upsert. Merge the fetched fields
        // into the newest row rather than replacing freshly discovered data
        // with the pre-request snapshot.
        registry.computeIfPresent(key) { _, latest8752 ->
            mergePairObservation8870(latest8752, pair, System.currentTimeMillis())
        }
        return registry[key]?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    // Pair and quote identities are case-sensitive on Solana, case-insensitive on EVM.
    private fun sameRoutePart9865(chain: String, a: String, b: String): Boolean =
        if (chain.equals("solana", true)) a == b else a.equals(b, true)

    private fun pairConflict9865(current: DynToken, pool: String, quote: String): Boolean =
        (current.pairAddress.isNotBlank() && pool.isNotBlank() && !sameRoutePart9865(current.chainId, current.pairAddress, pool)) ||
        (current.quoteAddress.isNotBlank() && quote.isNotBlank() && !sameRoutePart9865(current.chainId, current.quoteAddress, quote))

    private fun newestMarketClock9865(current: DynToken, now: Long): Long =
        listOf(current.priceObservedAtMs8372, current.shortWindowObservedAtMs8832, current.txns24hObservedAtMs8752,
            current.change24hObservedAtMs8752, current.trendObservedAtMs8886).filter { it in 1L..now }.maxOrNull() ?: 0L

    /** Every field keeps the clock of the pair that actually measured it, including cached h24 observations. */
    internal fun mergePairObservation8870(latest8752: DynToken, pair: PairInfo, nowMs: Long): DynToken {
        val pairAt8870 = pair.candle.ts.takeIf { it in 1L..nowMs } ?: 0L
        if (pair.chainId.isNotBlank() && !pair.chainId.equals(latest8752.chainId, true)) return latest8752
        if (pair.tokenAddress.isNotBlank() && !sameAsset8866(
                latest8752.canonicalIdentity6544, canonicalIdentity6544(latest8752.chainId, pair.tokenAddress))) return latest8752
        if (pairConflict9865(latest8752, pair.pairAddress, pair.quoteAddress)) {
            // A fresh, fully identified pool migration replaces the market observation as a unit.
            // Missing fields from the new pool must not inherit observations from the old venue.
            if (pair.chainId.isBlank() || pair.tokenAddress.isBlank() || pair.pairAddress.isBlank() ||
                pair.quoteAddress.isBlank() || !pair.candle.priceUsd.isFinite() || pair.candle.priceUsd <= 0.0 ||
                pairAt8870 <= newestMarketClock9865(latest8752, nowMs)) return latest8752
            val reset = latest8752.copy(price = 0.0, priceObservedAtMs8372 = 0L,
                priceChange24h = 0.0, change24hObservedAtMs8752 = 0L, buys24h = 0, sells24h = 0, txns24hObservedAtMs8752 = 0L,
                buys5m8832 = -1, sells5m8832 = -1, volume5m8832 = Double.NaN, change5mPct8832 = Double.NaN, shortWindowObservedAtMs8832 = 0L,
                change1hPct8886 = Double.NaN, change6hPct8886 = Double.NaN, change7dPct8886 = Double.NaN, trendObservedAtMs8886 = 0L,
                liquidityUsd = 0.0, volume24h = 0.0, pairAddress = pair.pairAddress, quoteAddress = pair.quoteAddress,
                dexId = pair.dexId, pairCreatedAtMs = pair.pairCreatedAt)
            return mergePairObservation8870(reset, pair, nowMs)
        }
        fun newer8870(existingAtMs: Long) = pairAt8870 > 0L &&
            (existingAtMs > nowMs || preferIncomingShortWindow8833(existingAtMs, pairAt8870))
        val price = pair.candle.priceUsd
        val newerPrice8833 = price.isFinite() && price > 0.0 && pairAt8870 > 0L &&
            (latest8752.price <= 0.0 || newer8870(latest8752.priceObservedAtMs8372))
        // A cached pair can be older than a discovery/stream update. Neither
        // a late HTTP reply nor an unrelated field refresh may roll back an
        // already newer source-clocked five-minute snapshot.
        val validPairM58833 = (pair.buysM5 >= 0 && pair.sellsM5 >= 0) ||
            (pair.volumeM5.isFinite() && pair.volumeM5 >= 0.0) || pair.priceChangeM5.isFinite()
        val newerPairM58833 = validPairM58833 && newer8870(latest8752.shortWindowObservedAtMs8832)
        val newerChange248870 = pair.priceChangeH24.isFinite() && newer8870(latest8752.change24hObservedAtMs8752)
        val newerTxns248870 = pair.txnsH24Observed && pair.candle.buys24h >= 0 && pair.candle.sells24h >= 0 &&
            newer8870(latest8752.txns24hObservedAtMs8752)
        // V5.0.8886 — the pair's h1 / h6 set under the pair's clock; a newer pair replaces the whole set (7 d is not a pair field).
        val newerPairTrend8886 = (pair.priceChangeH1.isFinite() || pair.priceChangeH6.isFinite()) &&
            newer8870(latest8752.trendObservedAtMs8886)
        return latest8752.copy(
            change1hPct8886 = if (newerPairTrend8886) pair.priceChangeH1.takeIf { it.isFinite() } ?: Double.NaN
                else latest8752.change1hPct8886,
            change6hPct8886 = if (newerPairTrend8886) pair.priceChangeH6.takeIf { it.isFinite() } ?: Double.NaN
                else latest8752.change6hPct8886,
            change7dPct8886 = if (newerPairTrend8886) Double.NaN else latest8752.change7dPct8886,
            trendObservedAtMs8886 = if (newerPairTrend8886) pairAt8870 else latest8752.trendObservedAtMs8886,
            price = if (newerPrice8833) price else latest8752.price,
            priceObservedAtMs8372 = if (newerPrice8833) pairAt8870 else latest8752.priceObservedAtMs8372,
            priceChange24h = if (newerChange248870) pair.priceChangeH24 else latest8752.priceChange24h,
            change24hObservedAtMs8752 = if (newerChange248870) pairAt8870 else latest8752.change24hObservedAtMs8752,
            txns24hObservedAtMs8752 = if (newerTxns248870) pairAt8870 else latest8752.txns24hObservedAtMs8752,
            mcap = pair.candle.marketCap.takeIf { it.isFinite() && it > 0.0 } ?: latest8752.mcap,
            fdv = pair.fdv.takeIf { it.isFinite() && it > 0.0 } ?: latest8752.fdv,
            mcapSource = if (pair.candle.marketCap.isFinite() && pair.candle.marketCap > 0.0)
                "DEXSCREENER_BASE_MINT_MARKET_CAP" else latest8752.mcapSource,
            liquidityUsd = pair.liquidity.takeIf { it > 0.0 } ?: latest8752.liquidityUsd,
            volume24h = pair.candle.volume24h.takeIf { it > 0.0 } ?: latest8752.volume24h,
            buys24h = if (newerTxns248870) pair.candle.buys24h else latest8752.buys24h,
            sells24h = if (newerTxns248870) pair.candle.sells24h else latest8752.sells24h,
            // All fields on this row belong to the SAME pair observation.
            // Never refresh an old buy count's clock using a newer price-only
            // reply: missing fields lose their authority, not their meaning.
            buys5m8832 = if (!newerPairM58833) latest8752.buys5m8832
                else if (pair.buysM5 >= 0 && pair.sellsM5 >= 0) pair.buysM5 else -1,
            sells5m8832 = if (!newerPairM58833) latest8752.sells5m8832
                else if (pair.buysM5 >= 0 && pair.sellsM5 >= 0) pair.sellsM5 else -1,
            volume5m8832 = if (newerPairM58833) pair.volumeM5.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
                else latest8752.volume5m8832,
            change5mPct8832 = if (newerPairM58833) pair.priceChangeM5.takeIf { it.isFinite() } ?: Double.NaN
                else latest8752.change5mPct8832,
            shortWindowObservedAtMs8832 = if (newerPairM58833) pairAt8870 else latest8752.shortWindowObservedAtMs8832,
            dexId = if (newerPrice8833) latest8752.dexId.ifBlank { pair.dexId } else latest8752.dexId,
            pairAddress = if (newerPrice8833) latest8752.pairAddress.ifBlank { pair.pairAddress } else latest8752.pairAddress,
            quoteAddress = if (newerPrice8833) latest8752.quoteAddress.ifBlank { pair.quoteAddress } else latest8752.quoteAddress,
            pairCreatedAtMs = if (newerPrice8833) latest8752.pairCreatedAtMs.takeIf { it > 0L } ?: pair.pairCreatedAt
                else latest8752.pairCreatedAtMs,
            lastUpdatedMs = nowMs,
        )
    }

    /**
     * A row's price clock. 8870 removes the metadata-write fallback: unknown observation time stays unknown.
     * The second argument remains for existing callers; fan-out and provider writers now preserve their own clock.
     */
    @Suppress("UNUSED_PARAMETER")
    internal fun priceTime8801(priceObservedAtMs: Long, lastUpdatedMs: Long): Long =
        priceObservedAtMs.takeIf { it > 0L } ?: 0L

    /** True only when a real newer market observation may replace an existing m5 snapshot. */
    internal fun preferIncomingShortWindow8833(existingAtMs: Long, incomingAtMs: Long): Boolean =
        incomingAtMs > 0L && incomingAtMs >= existingAtMs

    fun heldMarkSnapshot7251(identityOrAddress: String): HeldMarkRefresh7251 {
        val refreshed = registry[identityOrAddress] ?: getTokenByMint(identityOrAddress)
        val now = System.currentTimeMillis()
        // V5.0.8801 (external review of 8800): freshness is the price's observation time, not the row's write time
        val observedAt = refreshed?.let { priceTime8801(it.priceObservedAtMs8372, it.lastUpdatedMs) } ?: 0L
        val price = refreshed?.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val fresh = price > 0.0 && com.lifecyclebot.engine.NativeDecisionEnrollment8372.priceAge8870(observedAt, now) <= PRICE_TTL_MS
        return HeldMarkRefresh7251(
            price = price,
            canonicalIdentity = refreshed?.canonicalIdentity6544.orEmpty(),
            observedAtMs = observedAt,
            freshObservation = fresh,
        )
    }

    /** Cached learning mark only. Unknown legacy/metadata clocks are not price observations; exits remain unchanged. */
    internal fun learningMark8372(identity: String, nowMs: Long): HeldMarkRefresh7251? {
        val token = (registry[identity] ?: if (identity.startsWith("solana|")) null
            else registry["solana|$identity"]) ?: return null
        val observedAt = com.lifecyclebot.engine.NativeDecisionEnrollment8372.observedPriceAt(
            token.price, token.price, token.priceObservedAtMs8372, nowMs, PRICE_TTL_MS)
        if (observedAt <= 0L) return null
        return HeldMarkRefresh7251(token.price, token.canonicalIdentity6544, observedAt, true)
    }

    fun refreshHeldMark7251(identityOrAddress: String): HeldMarkRefresh7251 {
        refreshPriceForMintBlocking(identityOrAddress, forceRefresh = true)
        return heldMarkSnapshot7251(identityOrAddress)
    }

    /**
     * V5.0.7274 — record a mark another authority observed for a held
     * identity, so this registry's own held snapshot (what CryptoAltTrader's
     * monitor reads) is dated by the observation rather than by the last
     * DexScreener success. Only a finite positive price for a known identity
     * is written; nothing is created and nothing is inferred.
     */
    fun observeHeldMark7274(identityOrAddress: String, priceUsd: Double, observedAtMs: Long = 0L): Boolean =
        observeHeldMarkAt8800(identityOrAddress, priceUsd, observedAtMs)

    /**
     * V5.0.8800 — a held Solana token's mark read from its own pool vaults on chain (CryptoAltTrader.chainHeldMark8800),
     * dated by the chain read's time. The crypto paper book held "plumber" at ~25x while every DEX feed for it was stale
     * (5.0.8797 report: STALE_MARK_PROFIT_WITHHELD 1,656 times), so it could neither mark nor take the profit.
     */
    fun observeHeldMarkAt8800(identityOrAddress: String, priceUsd: Double, observedAtMs: Long): Boolean {
        val nowMs8870 = System.currentTimeMillis()
        if (!priceUsd.isFinite() || priceUsd <= 0.0 || observedAtMs !in 1L..nowMs8870) return false
        val existing = registry[identityOrAddress] ?: getTokenByMint(identityOrAddress) ?: return false
        // V5.0.8801 — a newer PRICE observation stands; a newer registry write (fields merged, an old price re-fetched) does not
        // V5.0.8866 — a row with no price has no observation to stand: its write time refused every mark dated before it
        var applied8870 = false
        registry.computeIfPresent(existing.canonicalIdentity6544) { _, latest ->
            val latestAt8870 = priceTime8801(latest.priceObservedAtMs8372, latest.lastUpdatedMs)
            if (latest.price > 0.0 && latestAt8870 in 1L..nowMs8870 && latestAt8870 > observedAtMs) latest
            else {
                applied8870 = true
                latest.copy(price = priceUsd, priceObservedAtMs8372 = observedAtMs,
                    lastUpdatedMs = maxOf(latest.lastUpdatedMs, observedAtMs))
            }
        }
        return applied8870
    }

    // ─── Discovery implementations ───────────────────────────────────────────

    private fun dynTokenFromPair6544(
        pair: PairInfo,
        source: String,
        logoUrl: String = "",
        boosted: Boolean = false,
        trending: Boolean = false,
    ): DynToken {
        val chain = pair.chainId.trim().lowercase()
        val token = pair.tokenAddress.ifBlank { pair.baseTokenAddress }.trim()
        val symbol = pair.baseSymbol.uppercase().ifBlank { token.take(8).uppercase() }
        val createdAt = pair.pairCreatedAt.takeIf { it > 0L } ?: pair.pairCreatedAtMs
        return DynToken(
            mint = token, tokenAddress = token, chainId = chain, dexId = pair.dexId,
            symbol = symbol, name = pair.baseName.ifBlank { symbol },
            logoUrl = logoUrl.ifBlank { "https://dd.dexscreener.com/ds-data/tokens/$chain/$token.png" },
            pairAddress = pair.pairAddress, quoteAddress = pair.quoteAddress,
            pairCreatedAtMs = createdAt,
            price = pair.candle.priceUsd, mcap = pair.candle.marketCap, fdv = pair.fdv,
            priceChange24h = pair.priceChangeH24.takeIf { it.isFinite() } ?: 0.0,
            priceObservedAtMs8372 = pair.candle.ts,
            change24hObservedAtMs8752 = if (pair.priceChangeH24.isFinite()) pair.candle.ts else 0L,
            txns24hObservedAtMs8752 = if (pair.txnsH24Observed) pair.candle.ts else 0L,
            buys5m8832 = if (pair.buysM5 >= 0 && pair.sellsM5 >= 0) pair.buysM5 else -1,
            sells5m8832 = if (pair.buysM5 >= 0 && pair.sellsM5 >= 0) pair.sellsM5 else -1,
            volume5m8832 = pair.volumeM5.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN,
            change5mPct8832 = pair.priceChangeM5.takeIf { it.isFinite() } ?: Double.NaN,
            shortWindowObservedAtMs8832 = if ((pair.buysM5 >= 0 && pair.sellsM5 >= 0) ||
                (pair.volumeM5.isFinite() && pair.volumeM5 >= 0.0) || pair.priceChangeM5.isFinite())
                pair.candle.ts else 0L,
            change1hPct8886 = pair.priceChangeH1.takeIf { it.isFinite() } ?: Double.NaN,
            change6hPct8886 = pair.priceChangeH6.takeIf { it.isFinite() } ?: Double.NaN,
            trendObservedAtMs8886 = if (pair.priceChangeH1.isFinite() || pair.priceChangeH6.isFinite()) pair.candle.ts else 0L,
            liquidityUsd = pair.liquidity, volume24h = pair.candle.volume24h,
            buys24h = pair.candle.buys24h, sells24h = pair.candle.sells24h,
            ageHours = if (createdAt > 0L) ((System.currentTimeMillis() - createdAt).coerceAtLeast(0L) / 3_600_000.0) else 999.0,
            isBoosted = boosted, isTrending = trending, source = source,
            sector = inferSector(symbol),
        )
    }

    private fun fetchDexScreenerBoosted() {
        val body = httpGet("https://api.dexscreener.com/token-boosts/top/v1") ?: return
        try {
            val arr = JSONArray(body)
            var added = 0
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val chain = obj.optString("chainId", "").trim().lowercase()
                val token = obj.optString("tokenAddress", "").trim()
                if (chain.isBlank() || token.isBlank()) continue
                val pair = dex.getBestPair(chain, token) ?: continue
                if (!meetsQualityGate(pair)) continue
                upsert(dynTokenFromPair6544(pair, "dex_boosted", obj.optString("icon", ""), boosted = true))
                added++
            }
            ErrorLogger.info(TAG, "DexScreener boosted multichain: +$added")
        } catch (e: Exception) { ErrorLogger.warn(TAG, "boosted: ${e.message}") }
    }

    private fun fetchDexScreenerLatestProfiles() {
        val body = httpGet("https://api.dexscreener.com/token-profiles/latest/v1") ?: return
        try {
            val arr = JSONArray(body)
            var added = 0
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val chain = obj.optString("chainId", "").trim().lowercase()
                val token = obj.optString("tokenAddress", "").trim()
                if (chain.isBlank() || token.isBlank()) continue
                val pair = dex.getBestPair(chain, token) ?: continue
                if (!meetsQualityGate(pair)) continue
                upsert(dynTokenFromPair6544(pair, "dex_profiles", obj.optString("icon", "")))
                added++
            }
            ErrorLogger.info(TAG, "DexScreener profiles multichain: +$added")
        } catch (e: Exception) { ErrorLogger.warn(TAG, "profiles: ${e.message}") }
    }

    private fun fetchDexScreenerKeywordSearch() {
        var added = 0
        repeat(4) {
            val keyword = searchKeywords[searchKeywordIdx % searchKeywords.size]
            searchKeywordIdx++
            try {
                dex.search(keyword).forEach { pair ->
                    if (pair.chainId.isBlank() || pair.tokenAddress.isBlank()) return@forEach
                    if (!meetsQualityGate(pair)) return@forEach
                    upsert(dynTokenFromPair6544(pair, "dex_kw:$keyword"))
                    added++
                }
            } catch (_: Exception) {}
        }
        ErrorLogger.info(TAG, "DexScreener keywords multichain: +$added")
    }

    private val geckoPriorityNetworks6544 = listOf("eth", "base", "bsc", "arbitrum", "polygon_pos", "avax", "optimism")

    private fun refreshGeckoNetworks6544() {
        val body = httpGet("https://api.geckoterminal.com/api/v2/networks?page=1") ?: return
        try {
            val data = JSONObject(body).optJSONArray("data") ?: return
            val observed = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id", "")?.takeIf(String::isNotBlank) }
            val prioritized = geckoPriorityNetworks6544.filter { it in observed }
            if (prioritized.isNotEmpty()) {
                geckoNetworks6544.clear()
                geckoNetworks6544.addAll(prioritized)
            }
        } catch (e: Throwable) { ErrorLogger.debug(TAG, "Gecko networks: ${e.message}") }
    }

    private fun fetchGeckoPools6544(newPools: Boolean) {
        if (geckoNetworks6544.isEmpty()) geckoNetworks6544.addAll(geckoPriorityNetworks6544)
        val idx = kotlin.math.abs(geckoNetworkCursor6544.getAndIncrement()) % geckoNetworks6544.size
        val network = geckoNetworks6544[idx]
        val endpoint = if (newPools) "new_pools" else "trending_pools"
        val requestedAt8870 = System.currentTimeMillis()
        val body = httpGet("https://api.geckoterminal.com/api/v2/networks/$network/$endpoint?page=1") ?: return
        try {
            val rows = parseGeckoPools8870(body, network, newPools, requestedAt8870, System.currentTimeMillis())
            rows.forEach(::upsert)
            ErrorLogger.info(TAG, "GeckoTerminal $endpoint network=$network accepted=${rows.size}")
        } catch (e: Throwable) { ErrorLogger.warn(TAG, "GeckoTerminal $endpoint/$network: ${e.message}") }
    }

    /** A Gecko response is a USD observation, with provider-specific network names and independent missing fields. */
    internal fun parseGeckoPools8870(body: String, network: String, newPools: Boolean,
                                     observedAtMs: Long, nowMs: Long): List<DynToken> {
        val data = try { JSONObject(body).optJSONArray("data") } catch (_: Throwable) { null } ?: return emptyList()
        val providerNetwork = network.trim().lowercase()
        if (providerNetwork.isBlank()) return emptyList()
        // The registry's DEX refresh uses DexScreener's network name. Reuse the existing provider map:
        // Gecko eth/polygon_pos/avax become ethereum/polygon/avalanche, matching DEX discovery identities.
        val chain = com.lifecyclebot.perps.crypto.EvmSwapExecutor7962.chainFor7962(providerNetwork)?.dexScreenerId
            ?: providerNetwork
        val observedAt = observedAtMs.takeIf { it in 1L..nowMs } ?: 0L
        fun number(row: JSONObject?, field: String): Double =
            row?.optDouble(field, Double.NaN)?.takeIf { it.isFinite() } ?: Double.NaN
        fun count(row: JSONObject?, field: String): Int {
            val value = number(row, field)
            return if (value in 0.0..Int.MAX_VALUE.toDouble() && value % 1.0 == 0.0) value.toInt() else -1
        }
        val rows = ArrayList<DynToken>()
        for (i in 0 until minOf(data.length(), 40)) {
            val pool = data.optJSONObject(i) ?: continue
            val attrs = pool.optJSONObject("attributes") ?: continue
            val rel = pool.optJSONObject("relationships") ?: continue
            val baseId = rel.optJSONObject("base_token")?.optJSONObject("data")?.optString("id", "") ?: continue
            if (!baseId.startsWith("${providerNetwork}_")) continue
            val token = baseId.removePrefix("${providerNetwork}_").takeIf { it.isNotBlank() } ?: continue
            val quoteId = rel.optJSONObject("quote_token")?.optJSONObject("data")?.optString("id", "").orEmpty()
            val quote = quoteId.takeIf { it.startsWith("${providerNetwork}_") }?.removePrefix("${providerNetwork}_").orEmpty()
            val price = number(attrs, "base_token_price_usd")
            if (!price.isFinite() || price <= 0.0) continue
            val name = attrs.optString("name", "")
            val symbol = name.substringBefore('/').trim().uppercase().ifBlank { token.take(8).uppercase() }
            val createdAt = try { java.time.Instant.parse(attrs.optString("pool_created_at", "")).toEpochMilli()
                .takeIf { it in 1L..nowMs } ?: 0L } catch (_: Throwable) { 0L }
            val ageHours = if (createdAt > 0L) (nowMs - createdAt) / 3_600_000.0 else 999.0
            val transactions = attrs.optJSONObject("transactions")
            val tx24 = transactions?.optJSONObject("h24")
            val tx5 = transactions?.optJSONObject("m5")
            val buys24 = count(tx24, "buys"); val sells24 = count(tx24, "sells")
            val buys5 = count(tx5, "buys"); val sells5 = count(tx5, "sells")
            val changes = attrs.optJSONObject("price_change_percentage")
            val change24 = number(changes, "h24")
            val change5 = number(changes, "m5")
            val change1 = number(changes, "h1")    // V5.0.8886 — the pool's h1 / h6 (GeckoTerminal: m5 m15 m30 h1 h6 h24)
            val change6 = number(changes, "h6")
            val volumes = attrs.optJSONObject("volume_usd")
            val volume5 = number(volumes, "m5").takeIf { it >= 0.0 } ?: Double.NaN
            val m5Observed = (buys5 >= 0 && sells5 >= 0) || volume5.isFinite() || change5.isFinite()
            rows += DynToken(
                mint = token, tokenAddress = token, chainId = chain,
                dexId = rel.optJSONObject("dex")?.optJSONObject("data")?.optString("id", "").orEmpty(),
                symbol = symbol, name = name.ifBlank { symbol },
                pairAddress = pool.optString("id", "").removePrefix("${providerNetwork}_"), quoteAddress = quote,
                pairCreatedAtMs = createdAt, firstSeenMs = nowMs, price = price, priceObservedAtMs8372 = observedAt,
                priceChange24h = change24.takeIf { it.isFinite() } ?: 0.0,
                change24hObservedAtMs8752 = if (change24.isFinite()) observedAt else 0L,
                txns24hObservedAtMs8752 = if (buys24 >= 0 && sells24 >= 0) observedAt else 0L,
                mcap = number(attrs, "market_cap_usd").takeIf { it >= 0.0 } ?: 0.0,
                fdv = number(attrs, "fdv_usd").takeIf { it >= 0.0 } ?: 0.0,
                liquidityUsd = number(attrs, "reserve_in_usd").takeIf { it >= 0.0 } ?: 0.0,
                volume24h = number(volumes, "h24").takeIf { it >= 0.0 } ?: 0.0,
                buys24h = buys24.coerceAtLeast(0), sells24h = sells24.coerceAtLeast(0),
                buys5m8832 = buys5, sells5m8832 = sells5, volume5m8832 = volume5, change5mPct8832 = change5,
                shortWindowObservedAtMs8832 = if (m5Observed) observedAt else 0L,
                change1hPct8886 = change1, change6hPct8886 = change6,
                trendObservedAtMs8886 = if (change1.isFinite() || change6.isFinite()) observedAt else 0L,
                ageHours = ageHours, source = if (newPools) "geckoterminal_new" else "geckoterminal_trending",
                isTrending = !newPools, sector = inferSector(symbol), lastUpdatedMs = nowMs,
            )
        }
        return rows
    }

    /** CoinGecko top 500 by volume — 5 pages × 100 tokens */
    private fun fetchCoinGeckoMarkets() {
        var added = 0
        for (page in 1..5) {
            val url  = "https://api.coingecko.com/api/v3/coins/markets" +
                "?vs_currency=usd&order=volume_desc&per_page=100&page=$page" +
                "&sparkline=false&price_change_percentage=1h,24h,7d"   // V5.0.8886 — adds the *_1h_ / *_7d_in_currency fields
            val body = httpGet(url) ?: break
            try {
                val arr = JSONArray(body)
                for (i in 0 until arr.length()) {
                    val obj    = arr.getJSONObject(i)
                    val symbol = obj.optString("symbol", "").uppercase(); if (symbol.isBlank()) continue
                    val id     = obj.optString("id", ""); if (id.isBlank()) continue
                    val name   = obj.optString("name", "")
                    val logo   = obj.optString("image", "")
                    val price  = obj.optDouble("current_price", 0.0)
                    val mcap   = obj.optDouble("market_cap", 0.0)
                    val vol    = obj.optDouble("total_volume", 0.0)
                    val chg24h = obj.optDouble("price_change_percentage_24h", 0.0)
                    // V5.0.8886 — the same row's 1 h and 7 d changes, under the row's own last_updated clock (unknown = 0, no authority)
                    val chg1h8886 = obj.optDouble("price_change_percentage_1h_in_currency", Double.NaN)
                    val chg7d8886 = obj.optDouble("price_change_percentage_7d_in_currency", Double.NaN)
                    val updatedAt8886 = try { java.time.Instant.parse(obj.optString("last_updated", "")).toEpochMilli() } catch (_: Throwable) { 0L }

                    if (vol < MIN_VOL_24H) continue
                    val mint = "cg:$id"
                    upsert(DynToken(
                        mint          = mint,
                        tokenAddress  = mint,
                        chainId       = "coingecko",
                        symbol        = symbol,
                        name          = name,
                        logoUrl       = logo,
                        price         = price,
                        priceObservedAtMs8372 = try { java.time.Instant.parse(obj.optString("last_updated", "")).toEpochMilli() } catch (_: Throwable) { 0L },
                        priceChange24h= chg24h,
                        change24hObservedAtMs8752 = if (obj.has("price_change_percentage_24h") && !obj.isNull("price_change_percentage_24h"))
                            System.currentTimeMillis() else 0L,
                        change1hPct8886 = chg1h8886.takeIf { it.isFinite() } ?: Double.NaN,
                        change7dPct8886 = chg7d8886.takeIf { it.isFinite() } ?: Double.NaN,
                        trendObservedAtMs8886 = if (chg1h8886.isFinite() || chg7d8886.isFinite()) updatedAt8886 else 0L,
                        mcap          = mcap,
                        volume24h     = vol,
                        source        = "cg_markets:p$page",
                        sector        = inferSector(symbol),
                    ))
                    added++
                }
                Thread.sleep(250) // respect CoinGecko free rate limits
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "CoinGecko page $page: ${e.message}")
                break
            }
        }
        ErrorLogger.info(TAG, "CoinGecko markets: +$added")
    }

    private fun fetchCoinGeckoTrending() {
        val trending = cgTrending.refresh()
        trending.forEachIndexed { rank, tok ->
            val mint     = "cg:${tok.id}"
            val existing = registry[mint]
            val updated  = (existing ?: DynToken(
                mint    = mint,
                tokenAddress = mint,
                chainId = "coingecko",
                symbol  = tok.symbol.uppercase(),
                name    = tok.name,
                source  = "cg_trending",
                logoUrl = tok.sparklineThumbUrl,
                sector  = inferSector(tok.symbol),
            )).copy(
                isTrending    = true,
                trendingRank  = rank,
                priceChange24h= tok.priceChangePercent,
                lastUpdatedMs = System.currentTimeMillis(),
            )
            registry[mint] = updated
            indexSymbol6493(tok.symbol, mint)
        }
        ErrorLogger.info(TAG, "CoinGecko trending: ${trending.size} tokens marked")
    }

    /**
     * Jupiter strict token list — authoritative list of all verified Solana tokens.
     * Adds real mint addresses + logos for thousands of tokens.
     * Only adds NEW tokens (never overwrites richer data from other sources).
     */
    // V5.0.8305 — the verified list is thousands of tokens (a multi-MB body and a JSON tree several times that) and it
    // only adds identities / logos that change rarely; it was re-fetched with every 5-minute established pass. Once per
    // [JUPITER_LIST_EVERY_MS_8305] after a successful read (a failed read retries on the next pass).
    internal const val JUPITER_LIST_EVERY_MS_8305 = 6L * 60L * 60_000L
    @Volatile private var jupiterListReadAtMs8305 = 0L

    /** Pure: is the Jupiter list due, last read at [lastMs]? */
    internal fun jupiterListDue8305(lastMs: Long, nowMs: Long): Boolean = lastMs <= 0L || nowMs - lastMs >= JUPITER_LIST_EVERY_MS_8305

    private fun fetchJupiterTokenList() {
        if (!jupiterListDue8305(jupiterListReadAtMs8305, System.currentTimeMillis())) return
        // V5.0.6894 — token.jup.ag is DNS-dead. The operator 5.0.6892 snapshot
        // carries the exact error against it:
        //   jupiter sr=59% last_err: Unable to resolve host "token.jup.ag":
        //   No address associated with hostname
        // Jupiter retired that host along with price.jup.ag (already migrated
        // at V5.9.862). The live keyless replacement is the lite-api tag
        // endpoint; tokens.jup.ag is kept as a second try because it is a
        // different host and still answers for some regions. Both are keyless.
        //
        // Field names differ between them, so the parser below reads either:
        //   lite-api v2 tag: {"id":"<mint>","symbol":..,"name":..,"icon":..}
        //   legacy strict:   {"address":"<mint>","symbol":..,"name":..,"logoURI":..}
        var added = 0
        try {
            // V5.0.8501 — streamed one row at a time (JsonArrayStream8501): never the 5 MB body as a String + a whole DOM.
            val row8501: (org.json.JSONObject) -> Boolean = row8501@{ obj ->
                // V5.0.6894 — lite-api names the mint "id"; legacy used "address".
                val mint    = obj.optString("address", "").trim()
                    .ifBlank { obj.optString("id", "").trim() }
                val symbol  = obj.optString("symbol",    "").uppercase().trim()
                val name    = obj.optString("name",      "").trim()
                // V5.0.6894 — lite-api names the logo "icon"; legacy used "logoURI".
                val logoUrl = obj.optString("logoURI", "").ifBlank { obj.optString("icon", "") }

                if (mint.isBlank() || symbol.isBlank()) return@row8501 true
                // V5.0.8460 — Jupiter's first pool proves a minimum age (MarketSweep7297 records it from the same API): an
                // established verified coin leaves the launch scope at once instead of waiting on a signature walk
                // (8457: birth unknownMints JUPITER_STRICT/other=933, walk rpcFail=391, sniper BIRTH_METADATA_HYDRATING=1107).
                notePoolFloor8460(mint, obj)

                // V5.0.6493 — NEVER migrate CoinGecko data onto a Jupiter
                // mint by ticker. Mint/contract address is canonical identity.

                val canonicalKey6544 = canonicalIdentity6544("solana", mint)
                if (registry.containsKey(canonicalKey6544)) {
                    // Only update logo if missing
                    val existing = registry[canonicalKey6544]!!
                    if (existing.logoUrl.isBlank() && logoUrl.isNotBlank()) {
                        registry[canonicalKey6544] = existing.copy(logoUrl = logoUrl, lastUpdatedMs = System.currentTimeMillis())
                    }
                    return@row8501 true
                }

                // Brand new token from Jupiter — established Solana enrichment source.
                registry[canonicalKey6544] = DynToken(
                    mint    = mint,
                    tokenAddress = mint,
                    chainId = "solana",
                    symbol  = symbol,
                    name    = name,
                    logoUrl = logoUrl,
                    source  = "jupiter_strict",
                    sector  = inferSector(symbol),
                )
                indexSymbol6493(symbol, canonicalKey6544)
                added++
                            true
            }
            val rows8501 = httpStream8501("https://lite-api.jup.ag/tokens/v2/tag?query=verified", row8501)
                .takeIf { it > 0 } ?: httpStream8501("https://tokens.jup.ag/tokens?tags=verified", row8501)
            if (rows8501 <= 0) return

            jupiterListReadAtMs8305 = System.currentTimeMillis()   // V5.0.8305
            ErrorLogger.info(TAG, "Jupiter strict: +$added new tokens (total ${registry.size})")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "fetchJupiterTokenList: ${e.message}")
        }
    }

    /** V5.0.8460 — [obj]'s firstPool.createdAt (ISO-8601) as a pool-creation floor; nothing when absent or unparsable. */
    internal fun notePoolFloor8460(mint: String, obj: JSONObject) {
        val created = obj.optJSONObject("firstPool")?.optString("createdAt", "").orEmpty()
        val ms = try { if (created.isBlank()) 0L else java.time.Instant.parse(created).toEpochMilli() } catch (_: Throwable) { 0L }
        if (ms > 0L) try { com.lifecyclebot.engine.truth.PoolCreationTime7385.record(mint, ms, "JUP_FIRST_POOL_8460") } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 — Crypto Universe hand-off from the resident market sweep
     * (engine.market.ResidentHunterWorker7807). A Solana row a specialist lane
     * hunted is offered here under this registry's own discovery gate
     * (MIN_LIQ_USD / MIN_VOL_24H, as meetsQualityGate applies to Dex pairs).
     * The sweep's market cap is not a trusted mcapSource, so it is not carried
     * (upsert would zero it anyway); the crypto cycle refreshes the mark.
     * Returns the canonical identity when admitted, null otherwise.
     * Field Manual L332 — an observation is admitted only with valid identity.
     */
    fun ingestMarketHunt7807(
        mint: String,
        symbol: String,
        name: String,
        priceUsd: Double,
        liquidityUsd: Double,
        volume24hUsd: Double,
        ageHours: Double,
    ): String? {
        val m = mint.trim()
        if (m.length < 32) return null
        if (!liquidityUsd.isFinite() || liquidityUsd < MIN_LIQ_USD) return null
        if (!volume24hUsd.isFinite() || volume24hUsd < MIN_VOL_24H) return null
        // V5.0.8970 — a hunted Solana coin joins the crypto universe only once it reads established (a day old, $100k+ pool)
        if (!(ageHours.isFinite() && ageHours >= 24.0 && liquidityUsd >= 100_000.0)) { universeRefused8970.incrementAndGet(); return null }
        val sym = symbol.uppercase().trim().ifBlank { m.take(8).uppercase() }
        upsert(
            DynToken(
                mint = m, tokenAddress = m, chainId = "solana",
                symbol = sym, name = name.trim().ifBlank { sym },
                price = priceUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                liquidityUsd = liquidityUsd, volume24h = volume24hUsd,
                ageHours = ageHours.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                source = "market_hunt_7807",
                sector = inferSector(sym),
            )
        )
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_UNIVERSE_MARKET_HUNT_INGEST_7807") } catch (_: Throwable) {}
        return canonicalIdentity6544("solana", m)
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    /** Pure (V5.0.8019): a pump.fun mint (curve or graduate). */
    fun pumpMint8019(mint: String): Boolean = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim())

    /**
     * V5.0.8789 §THE_CRYPTO_TRADER_TRADES_WHAT_IT_WANTS — owner: "its meant to be trading what ever it wants. including tokens
     * that the meme trader has open or looks at... we have to find edge somewhere". 8019 kept every pump.fun mint out of the
     * crypto universe (8018: a wrong-feed price, $24.83 on a $0.0000032 coin, back when the universe merged identities by
     * symbol; 8752 resolves by chain + mint). [openToMemeCoins8789] = true lets them in. Live still never doubles a coin
     * another book holds (one wallet balance per coin: CryptoAltTrader's held skip).
     */
    @Volatile var openToMemeCoins8789: Boolean = true
    fun cryptoMayTrade8789(mint: String): Boolean = openToMemeCoins8789 || !pumpMint8019(mint)

    /**
     * V5.0.8970 §EACH_TRADER_SCANS_ITS_OWN_ASSETS — owner, 24 Nov 02:16: "you flipped the scanners the wrong way. meme trader is
     * solana network in its entirety plus sol stable coins. the crypto trader is sol stable coins and everything else considered
     * crypto. markets is stocks, leverage trades, real stocks the defi markets gold silver etc"; and (asked): established
     * Solana majors (JUP, RAY, JTO, PYTH, BONK, WIF, FARTCOIN, LSTs) are the crypto trader's; xStocks and gold / silver go to
     * Markets, wrapped BTC / ETH and other-chain crypto to crypto. 8789 had opened the crypto universe to every coin the meme
     * side watched or hunted, so the crypto desks spent their scans on meme coins (edge_research 24 Nov: 684 of CRYPTO_CORE's
     * 1,394 coins were pump.fun mints, median cap $41k-$172k, judged at a crypto cost and hold).
     * The crypto trader's universe is now: its curated majors (static listings, wrapped BTC / ETH among them), coins of another
     * chain, stablecoins, and an ESTABLISHED Solana coin (NetworkTier8873's tier, the one the brief already reads: $1 M+ cap,
     * or a day old and $100 k+) — never a Markets asset (TokenizedAssetRegistry: xStocks, PAXG gold, silver). A coin it
     * already holds is always managed. Every other Solana coin is the meme trader's.
     */
    fun cryptoAsset8970(tok: DynToken, held: Boolean = false): Boolean {
        if (held) return true
        if (tokenizedMarketsMint8970(tok.mint) || tokenizedMarketsMint8970(tok.tokenAddress)) return false
        if (tok.isStatic) return true
        if (tok.chainId.isNotBlank() && !tok.chainId.equals("solana", ignoreCase = true)) return true
        if (inferSector(tok.symbol) == "Stablecoin") return true
        val cap = if (tok.mcap > 0.0) tok.mcap else tok.fdv
        val ageMin = tok.discoveryAgeHours6544 * 60.0
        return establishedSolana8970(ageMin, cap, tok.pairCreatedAtMs > 0L || tok.ageHours > 0.0)
    }

    /** Pure (V5.0.8970): an established Solana coin by NetworkTier8873's tier; an unknown age counts only through the $1 M cap. */
    internal fun establishedSolana8970(ageMin: Double, capUsd: Double, ageKnown: Boolean): Boolean =
        com.lifecyclebot.engine.truth.NetworkTier8873.tierOf8873(if (ageKnown) ageMin else Double.NaN, capUsd) ==
            com.lifecyclebot.engine.truth.NetworkTier8873.Tier8873.ESTABLISHED

    // the Markets mint set, rebuilt at most once a minute (this test runs over the whole universe every scan)
    @Volatile private var marketsMints8970: Set<String> = emptySet()
    @Volatile private var marketsMintsAtMs8970 = 0L
    private fun tokenizedMarketsMint8970(mint: String): Boolean {
        if (mint.isBlank()) return false
        val now = System.currentTimeMillis()
        if (now - marketsMintsAtMs8970 !in 0L..60_000L) {
            marketsMints8970 = try { TokenizedAssetRegistry.allMints() } catch (_: Throwable) { marketsMints8970 }
            marketsMintsAtMs8970 = now
        }
        return mint in marketsMints8970
    }

    private val universeRefused8970 = java.util.concurrent.atomic.AtomicLong(0L)
    fun universeLine8970(): String {
        val all = registry.values
        val crypto = all.count { cryptoAsset8970(it) }
        return "cryptoUniverse8970[crypto=$crypto memeLeftToMemeTrader=${all.size - crypto} ingestRefused=${universeRefused8970.get()} " +
            "rule=crypto = curated majors, other chains, stablecoins, established Solana coins (\$1M+ cap, or a day old and \$100k+); " +
            "xStocks / gold / silver are Markets'; every other Solana coin is the meme trader's]"
    }

    /**
     * V5.0.8789 — a coin the meme side admits to its watchlist is offered to the crypto universe too (the crypto cycle refreshes
     * its mark and its own brain qualifies it). No volume bar here (the meme intake has none at admission); a read pool is.
     */
    fun ingestMemeWatch8789(mint: String, symbol: String, liquidityUsd: Double): String? {
        val m = mint.trim()
        if (m.length < 32 || !openToMemeCoins8789 || !liquidityUsd.isFinite() || liquidityUsd <= 0.0) return null
        // V5.0.8970 — a coin the meme side admits is a meme coin until it reads established: only a $100k+ pool can be one
        if (liquidityUsd < 100_000.0) { universeRefused8970.incrementAndGet(); return null }
        val sym = symbol.uppercase().trim().ifBlank { m.take(8).uppercase() }
        upsert(DynToken(mint = m, tokenAddress = m, chainId = "solana", symbol = sym, name = sym, price = 0.0,
            liquidityUsd = liquidityUsd, volume24h = 0.0, ageHours = 0.0, source = "meme_watch_8789", sector = inferSector(sym)))
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_UNIVERSE_MEME_WATCH_INGEST_8789") } catch (_: Throwable) {}
        return canonicalIdentity6544("solana", m)
    }

    private fun upsert(rawTok6492: DynToken) {
        if (rawTok6492.mint.isBlank() || rawTok6492.symbol.isBlank()) return
        // V5.0.8019 — Solana isolation, enforced at the door: 8018's CRYPTO_ALT / CRYPTO_SPOT lanes bought
        // REELS, HXHZT27p and GjVpdj6W (pump.fun mints) with prices from the wrong feed ($24.83 on a
        // $0.0000032 coin) and double-bought coins the meme lanes had just sold. Static listings stay.
        if (!cryptoMayTrade8789(rawTok6492.mint) && registry[rawTok6492.canonicalIdentity6544]?.isStatic != true) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_UNIVERSE_PUMP_MINT_REFUSED_8019") } catch (_: Throwable) {}
            return
        }
        val inferredMcapSource6492 = when {
            rawTok6492.mcapSource.isNotBlank() -> rawTok6492.mcapSource
            rawTok6492.mcap <= 0.0 -> ""
            rawTok6492.source.startsWith("cg_") -> "COINGECKO_MARKET_CAP"
            rawTok6492.source.startsWith("dex_") -> "DEXSCREENER_BASE_MINT_MARKET_CAP"
            rawTok6492.source.startsWith("geckoterminal_") -> "GECKOTERMINAL_MARKET_CAP"
            rawTok6492.source.contains("birdeye", true) -> "BIRDEYE_MARKET_CAP"
            else -> ""
        }
        // Unknown semantics are never promoted to market-cap truth.
        val nowMs8870 = System.currentTimeMillis()
        fun validClock8870(at: Long) = at.takeIf { it in 1L..nowMs8870 } ?: 0L
        val tok = rawTok6492.copy(
            mcap = rawTok6492.mcap.takeIf { inferredMcapSource6492.isNotBlank() && it.isFinite() && it > 0.0 } ?: 0.0,
            mcapSource = inferredMcapSource6492,
            priceObservedAtMs8372 = validClock8870(rawTok6492.priceObservedAtMs8372),
            change24hObservedAtMs8752 = validClock8870(rawTok6492.change24hObservedAtMs8752),
            txns24hObservedAtMs8752 = validClock8870(rawTok6492.txns24hObservedAtMs8752),
            shortWindowObservedAtMs8832 = validClock8870(rawTok6492.shortWindowObservedAtMs8832),
            trendObservedAtMs8886 = validClock8870(rawTok6492.trendObservedAtMs8886),
        )

        // V5.0.6544 — merge only by canonical chain+token identity.
        // Symbol and bare token address cannot establish multichain identity.
        val canonicalKey6544 = tok.canonicalIdentity6544
        if (tok.chainId.isNotBlank()) networksObserved6544.add(tok.chainId.lowercase())
        if (tok.dexId.isNotBlank()) dexesObserved6544.add(tok.dexId.lowercase())
        // Read and merge while holding the same key as streamed marks and HTTP refreshes. A metadata upsert that
        // waited behind a new market fact must not subsequently put its earlier snapshot back over that fact.
        val stored8870 = registry.compute(canonicalKey6544) { _, existing ->
            val acceptIncomingPrice8833 = tok.price.isFinite() && tok.price > 0.0 &&
                (existing == null || existing.price <= 0.0 || preferIncomingShortWindow8833(
                    existing.priceObservedAtMs8372, tok.priceObservedAtMs8372))
            // DEX discovery carries source-observed m5 activity into the SAME
            // registry row used by the crypto brain. A subsequent metadata-only
            // upsert must not clear it or claim a later market observation.
            val newestM58833 = if (existing == null || preferIncomingShortWindow8833(
                    existing.shortWindowObservedAtMs8832, tok.shortWindowObservedAtMs8832)) tok else existing
            // V5.0.8886 — the 1 h / 6 h / 7 d set follows the same rule under its own clock
            val newestTrend8886 = if (existing == null || preferIncomingShortWindow8833(
                    existing.trendObservedAtMs8886, tok.trendObservedAtMs8886)) tok else existing
            if (existing == null) {
                newDiscoveries6544.incrementAndGet()
                if (tok.isFresh6544) freshPoolsDiscovered6544.incrementAndGet()
            } else knownRefreshes6544.incrementAndGet()
            if (existing != null && pairConflict9865(existing, tok.pairAddress, tok.quoteAddress)) {
                if (!acceptIncomingPrice8833 || tok.priceObservedAtMs8372 <= newestMarketClock9865(existing, nowMs8870) ||
                    tok.pairAddress.isBlank() || tok.quoteAddress.isBlank()) return@compute existing
                return@compute tok.copy(isStatic = existing.isStatic || tok.isStatic,
                    firstSeenMs = minOf(existing.firstSeenMs, tok.firstSeenMs), logoUrl = tok.logoUrl.ifBlank { existing.logoUrl },
                    isTrending = existing.isTrending || tok.isTrending, isBoosted = existing.isBoosted || tok.isBoosted,
                    lastUpdatedMs = nowMs8870)
            }
            if (existing?.isStatic == true) {
                // Direct mint match — enrich static token
                existing.copy(
                    price         = if (acceptIncomingPrice8833) tok.price else existing.price,
                    priceObservedAtMs8372 = if (acceptIncomingPrice8833) tok.priceObservedAtMs8372 else existing.priceObservedAtMs8372,
                    priceChange24h= if (tok.change24hObservedAtMs8752 > 0L &&
                        tok.change24hObservedAtMs8752 >= existing.change24hObservedAtMs8752) tok.priceChange24h
                        else if (existing.change24hObservedAtMs8752 == 0L && tok.change24hObservedAtMs8752 == 0L)
                            tok.priceChange24h.takeIf { it != 0.0 } ?: existing.priceChange24h else existing.priceChange24h,
                    change24hObservedAtMs8752 = maxOf(tok.change24hObservedAtMs8752, existing.change24hObservedAtMs8752),
                    mcap          = tok.mcap.takeIf { tok.hasTrustedMarketCap6492 } ?: existing.mcap,
                    fdv           = tok.fdv.takeIf { it > 0 } ?: existing.fdv,
                    mcapSource    = tok.mcapSource.takeIf { tok.hasTrustedMarketCap6492 } ?: existing.mcapSource,
                    liquidityUsd  = tok.liquidityUsd.takeIf { it > 0 } ?: existing.liquidityUsd,
                    volume24h     = tok.volume24h.takeIf { it > 0 } ?: existing.volume24h,
                    buys24h       = if (tok.txns24hObservedAtMs8752 > 0L &&
                        tok.txns24hObservedAtMs8752 >= existing.txns24hObservedAtMs8752) tok.buys24h
                        else if (tok.txns24hObservedAtMs8752 == 0L && existing.txns24hObservedAtMs8752 == 0L)
                            tok.buys24h.takeIf { it > 0 } ?: existing.buys24h else existing.buys24h,
                    sells24h      = if (tok.txns24hObservedAtMs8752 > 0L &&
                        tok.txns24hObservedAtMs8752 >= existing.txns24hObservedAtMs8752) tok.sells24h
                        else if (tok.txns24hObservedAtMs8752 == 0L && existing.txns24hObservedAtMs8752 == 0L)
                            tok.sells24h.takeIf { it > 0 } ?: existing.sells24h else existing.sells24h,
                    txns24hObservedAtMs8752 = maxOf(tok.txns24hObservedAtMs8752, existing.txns24hObservedAtMs8752),
                    buys5m8832 = newestM58833.buys5m8832,
                    sells5m8832 = newestM58833.sells5m8832,
                    volume5m8832 = newestM58833.volume5m8832,
                    change5mPct8832 = newestM58833.change5mPct8832,
                    shortWindowObservedAtMs8832 = newestM58833.shortWindowObservedAtMs8832,
                    change1hPct8886 = newestTrend8886.change1hPct8886,
                    change6hPct8886 = newestTrend8886.change6hPct8886,
                    change7dPct8886 = newestTrend8886.change7dPct8886,
                    trendObservedAtMs8886 = newestTrend8886.trendObservedAtMs8886,
                    isTrending    = tok.isTrending || existing.isTrending,
                    trendingRank  = if (tok.trendingRank >= 0) tok.trendingRank else existing.trendingRank,
                    isBoosted     = tok.isBoosted || existing.isBoosted,
                    logoUrl       = existing.logoUrl.ifBlank { tok.logoUrl },
                    lastUpdatedMs = System.currentTimeMillis(),
                )
            } else {
                if (existing == null) tok.copy(lastUpdatedMs = System.currentTimeMillis()) else existing.copy(
                    symbol = tok.symbol.ifBlank { existing.symbol }, name = tok.name.ifBlank { existing.name },
                    chainId = tok.chainId.ifBlank { existing.chainId }, tokenAddress = tok.tokenAddress.ifBlank { existing.tokenAddress },
                    dexId = tok.dexId.ifBlank { existing.dexId }, logoUrl = existing.logoUrl.ifBlank { tok.logoUrl },
                    pairAddress = tok.pairAddress.ifBlank { existing.pairAddress },
                    quoteAddress = tok.quoteAddress.ifBlank { existing.quoteAddress },
                    pairCreatedAtMs = tok.pairCreatedAtMs.takeIf { it > 0L } ?: existing.pairCreatedAtMs,
                    firstSeenMs = minOf(existing.firstSeenMs, tok.firstSeenMs),
                    price = if (acceptIncomingPrice8833) tok.price else existing.price,
                    priceObservedAtMs8372 = if (acceptIncomingPrice8833) tok.priceObservedAtMs8372 else existing.priceObservedAtMs8372,
                    priceChange24h = if (tok.change24hObservedAtMs8752 > 0L &&
                        tok.change24hObservedAtMs8752 >= existing.change24hObservedAtMs8752) tok.priceChange24h
                        else if (existing.change24hObservedAtMs8752 == 0L && tok.change24hObservedAtMs8752 == 0L)
                            tok.priceChange24h.takeIf { it != 0.0 } ?: existing.priceChange24h else existing.priceChange24h,
                    change24hObservedAtMs8752 = maxOf(tok.change24hObservedAtMs8752, existing.change24hObservedAtMs8752),
                    mcap = tok.mcap.takeIf { tok.hasTrustedMarketCap6492 } ?: existing.mcap,
                    fdv = tok.fdv.takeIf { it > 0.0 } ?: existing.fdv,
                    mcapSource = tok.mcapSource.takeIf { tok.hasTrustedMarketCap6492 } ?: existing.mcapSource,
                    liquidityUsd = tok.liquidityUsd.takeIf { it > 0.0 } ?: existing.liquidityUsd,
                    volume24h = tok.volume24h.takeIf { it > 0.0 } ?: existing.volume24h,
                    buys24h = if (tok.txns24hObservedAtMs8752 > 0L &&
                        tok.txns24hObservedAtMs8752 >= existing.txns24hObservedAtMs8752) tok.buys24h
                        else if (tok.txns24hObservedAtMs8752 == 0L && existing.txns24hObservedAtMs8752 == 0L)
                            tok.buys24h.takeIf { it > 0 } ?: existing.buys24h else existing.buys24h,
                    sells24h = if (tok.txns24hObservedAtMs8752 > 0L &&
                        tok.txns24hObservedAtMs8752 >= existing.txns24hObservedAtMs8752) tok.sells24h
                        else if (tok.txns24hObservedAtMs8752 == 0L && existing.txns24hObservedAtMs8752 == 0L)
                            tok.sells24h.takeIf { it > 0 } ?: existing.sells24h else existing.sells24h,
                    txns24hObservedAtMs8752 = maxOf(tok.txns24hObservedAtMs8752, existing.txns24hObservedAtMs8752),
                    buys5m8832 = newestM58833.buys5m8832,
                    sells5m8832 = newestM58833.sells5m8832,
                    volume5m8832 = newestM58833.volume5m8832,
                    change5mPct8832 = newestM58833.change5mPct8832,
                    shortWindowObservedAtMs8832 = newestM58833.shortWindowObservedAtMs8832,
                    change1hPct8886 = newestTrend8886.change1hPct8886,
                    change6hPct8886 = newestTrend8886.change6hPct8886,
                    change7dPct8886 = newestTrend8886.change7dPct8886,
                    trendObservedAtMs8886 = newestTrend8886.trendObservedAtMs8886,
                    ageHours = tok.ageHours.takeIf { it > 0.0 } ?: existing.ageHours,
                    source = tok.source, isTrending = tok.isTrending || existing.isTrending,
                    trendingRank = if (tok.trendingRank >= 0) tok.trendingRank else existing.trendingRank,
                    isBoosted = tok.isBoosted || existing.isBoosted, sector = tok.sector.ifBlank { existing.sector },
                    lastUpdatedMs = System.currentTimeMillis(),
                )
            }
        }
        if (stored8870?.isStatic != true && tok.symbol.isNotBlank()) indexSymbol6493(tok.symbol, canonicalKey6544)
    }

    private fun meetsQualityGate(pair: PairInfo?): Boolean {
        if (pair == null) return false
        if (pair.liquidity < MIN_LIQ_USD)  return false
        if (pair.candle.volume24h < MIN_VOL_24H) return false
        // V5.0.6544 — fresh-pool age is intelligence/probation, not discovery veto.
        // Deterministic execution safety remains in FDG/route proof.
        return pair.candle.priceUsd > 0.0
    }

    /** V5.0.8501 — stream a JSON-array body row by row; rows delivered, or -1 when the request failed. */
    private fun httpStream8501(url: String, fn: (org.json.JSONObject) -> Boolean): Int = try {
        val req = Request.Builder().url(url)
            .header("User-Agent", "lifecycle-bot-android/6.0")
            .header("Accept", "application/json").build()
        com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, "jupiter").use { resp ->
            val b = resp.body
            if (!resp.isSuccessful || b == null) -1 else com.lifecyclebot.network.JsonArrayStream8501.forEachObject8501(b.charStream(), fn = fn)
        }
    } catch (_: Exception) { -1 }

    private fun httpGet(url: String): String? = try {
        val host = when {
            url.contains("geckoterminal") -> "geckoterminal"
            url.contains("dexscreener") -> "dexscreener"
            url.contains("coingecko") -> "coingecko"
            url.contains("jup.ag") -> "jupiter"
            else -> "dynamic_alt_discovery"
        }
        val accept = if (host == "geckoterminal") "application/json;version=20230302" else "application/json"
        val req = Request.Builder().url(url)
            .header("User-Agent", "lifecycle-bot-android/6.0")
            .header("Accept", accept).build()
        com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host).use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (_: Exception) { null }

    fun inferSector(symbol: String): String {
        val s = symbol.uppercase()
        // The fixed symbol table must not rebuild up to fourteen sets on every read.
        // Preserve the original first-match overlaps: IMX=L2, MAGIC=Gaming, FRAX=Lending.
        return when (s) {
            "BTC", "ETH", "SOL", "BNB", "ADA", "XRP", "AVAX", "DOT", "ATOM", "NEAR", "APT", "SUI", "SEI", "TON", "TRX", "FTM", "ONE", "ALGO", "HBAR", "EGLD", "ICP", "THETA", "ZIL" -> "L1"
            "ARB", "OP", "STRK", "IMX", "MANTA", "BLAST", "LINEA", "SCROLL", "BASE", "ZKSYNC", "METIS", "BOBA" -> "L2"
            "UNI", "SUSHI", "CAKE", "RAY", "ORCA", "JUP", "1INCH", "CRV", "BAL", "AERO", "DODO", "RUNE", "OSMO", "ASTRO" -> "DEX"
            "AAVE", "COMP", "MKR", "SNX", "PENDLE", "ENA", "LIDO", "RPL", "FRAX", "LIQUITY", "EULER", "RADIANT" -> "Lending"
            "LINK", "PYTH", "BAND", "API3", "DIA", "UMA", "TELLOR" -> "Oracle"
            "RNDR", "FIL", "AR", "STORJ", "HNT", "WIFI", "MOBILE", "GEODNET", "DIMO" -> "DePIN"
            "AXS", "SAND", "MANA", "ILV", "GALA", "RON", "MAGIC", "GME", "BEAM", "PYR", "SLP", "GODS", "NYAN" -> "Gaming"
            "WIF", "BONK", "POPCAT", "PEPE", "SHIB", "DOGE", "FLOKI", "BRETT", "MOG", "LADYS", "TURBO", "BOME", "SLERF", "PONKE", "MYRO", "WEN", "SILLY", "MEW", "CATWIFHAT", "HARAMBE", "PNUT", "GOAT", "MOODENG", "CHILLGUY" -> "Meme"
            "TRUMP", "MELANIA", "JOE", "BODEN", "KAMALA", "MAGA", "BLAZE", "JAVIER", "MILEI" -> "Political"
            "WLD", "TAO", "AGIX", "FET", "OCEAN", "RENDER", "NMR", "AI16Z", "AIXBT", "ZEREBRO", "VIRTUAL", "CLANKER", "LUNA", "FARTCOIN", "GRIFFAIN" -> "AI/Agent"
            "GMT", "STEPN", "GENOPETS", "WALKEN", "DUSTY", "ATLAS" -> "Move2Earn"
            "BLUR", "X2Y2", "LOOKS", "TENSOR", "FRACTAL" -> "NFT"
            "JTO", "JITO", "MSOL", "STSOL", "BSOL", "JSOL", "HPSOL", "LSOL", "RISKSOL" -> "LST"
            "PYUSD", "USDC", "USDT", "DAI", "LUSD", "USDE", "SUSD" -> "Stablecoin"
            else -> "Other"
        }
    }

    fun getCoinGeckoLogoUrl(symbol: String): String {
        // CMC CDN is reliable and requires no auth. CoinGecko thumb as fallback.
        val cmcId = CMC_IDS[symbol.uppercase()]
        if (cmcId != null) return "https://s2.coinmarketcap.com/static/img/coins/64x64/$cmcId.png"
        val cgPath = CG_PATHS[symbol.uppercase()]
        if (cgPath != null) return "https://coin-images.coingecko.com/coins/images/$cgPath"
        return ""
    }

    // CoinMarketCap IDs (verified working)
    private val CMC_IDS = mapOf(
        // ── OG / Major L1 ────────────────────────────────────────────────────
        "BTC" to 1, "ETH" to 1027, "SOL" to 5426, "BNB" to 1839,
        "XRP" to 52, "ADA" to 2010, "DOGE" to 74, "AVAX" to 5805,
        "DOT" to 6636, "MATIC" to 3890, "POL" to 3890, "LTC" to 2,
        "ATOM" to 3794, "NEAR" to 6535, "TON" to 11419, "TRX" to 1958,
        "APT" to 21794, "SUI" to 20947, "ICP" to 8916, "FTM" to 3513,
        "ONE" to 3945, "ALGO" to 4030, "HBAR" to 4642, "XLM" to 512,
        "XMR" to 328, "ZEC" to 1437, "EOS" to 1765, "XTZ" to 2011,
        "BCH" to 1831, "VET" to 3077, "THETA" to 2416, "ZIL" to 2469,
        "EGLD" to 6892, "SEI" to 23149, "TIA" to 22861, "STX" to 4847,
        "CFX" to 7334, "KAVA" to 4846, "IOTA" to 1720, "FLR" to 7950,
        "CELO" to 5567, "ROSE" to 8298, "FLOW" to 4558, "WAVES" to 1274,
        "DASH" to 131, "DCR" to 1168, "ZEN" to 1698, "QTUM" to 1684,
        "ETC" to 1321, "SC" to 1042, "ONT" to 2566, "BTT" to 16086,
        "WIN" to 4206, "JST" to 5488, "KAS" to 20396, "HBAR2" to 4642,
        "EGLD2" to 6892, "XDC" to 2634, "GNO" to 1659, "ANKR" to 3783,
        "SKL" to 6924, "ZRX" to 1896, "QTUM2" to 1684, "ICX" to 2099,
        "WBTC" to 3717, "PAXG" to 4705, "JASMY" to 8425,
        "STG" to 23569, "COTI" to 3992, "CELR" to 3673,
        // ── Layer 2 / Scaling ────────────────────────────────────────────────
        "ARB" to 11841, "OP" to 11840, "STRK" to 22691, "IMX" to 10603,
        "METIS" to 9640, "MANTA" to 25028, "ZK" to 24091, "BLAST" to 28480,
        "SCROLL" to 26998, "LINEA" to 28473, "MANTLE" to 27075,
        // ── DeFi ─────────────────────────────────────────────────────────────
        "LINK" to 1975, "UNI" to 7083, "AAVE" to 7278, "MKR" to 1518,
        "SNX" to 2586, "CRV" to 6538, "LDO" to 8000, "RPL" to 2099,
        "COMP" to 5692, "SUSHI" to 6758, "1INCH" to 8104, "BAL" to 5728,
        "CAKE" to 7186, "JUP" to 29210, "RAY" to 6536, "ORCA" to 11165,
        "PENDLE" to 9481, "ENA" to 30171, "GMX" to 11857, "RUNE" to 4157,
        "OSMO" to 12220, "JTO" to 28301, "DRIFT" to 27565, "MNGO" to 11171,
        "DYDX" to 11156, "CVX" to 9903, "FXS" to 6953, "FRAX" to 6952,
        "LUSD" to 9566, "LQTY" to 19434, "SPELL" to 11289, "ALCX" to 8613,
        "TOKE" to 11419, "PERP" to 9004, "DODO" to 8809, "ALPHA" to 7692,
        "BADGER" to 7859, "CREAM" to 6193, "FIDU" to 11367,
        // ── AI / Data / Compute ──────────────────────────────────────────────
        "WLD" to 13502, "TAO" to 22974, "RNDR" to 5690, "RENDER" to 5690,
        "FET" to 3773, "OCEAN" to 3911, "INJ" to 7226, "GRT" to 6719,
        "PYTH" to 28177, "AIOZ" to 9432, "NKN" to 3724, "STORJ" to 1772,
        "ARPA" to 4039, "CTSI" to 5444, "RNDR2" to 5690, "ALT" to 28036,
        "IO" to 29519, "HYPE" to 32196, "VIRTUAL" to 35095,
        // ── Gaming / Metaverse / NFT ─────────────────────────────────────────
        "AXS" to 6783, "SAND" to 6210, "MANA" to 1966, "GALA" to 7080,
        "RON" to 14101, "MAGIC" to 16563, "ENJ" to 1903, "CHZ" to 4066,
        "AUDIO" to 7455, "FLOW2" to 4558, "PIXEL" to 28461, "PORTAL" to 29268,
        "ATLAS" to 9310, "POLIS" to 9309,
        // ── Infrastructure / Oracle / Interop ────────────────────────────────
        "FIL" to 2280, "MSOL" to 18369, "GMT" to 18069, "ENS" to 13855,
        "BLUR" to 23121, "W" to 29330, "TNSR" to 29046, "KMNO" to 29032,
        "CLOUD" to 29023, "MAPS" to 8083,
        // ── Privacy ──────────────────────────────────────────────────────────
        "XMR2" to 328, "ZEC2" to 1437, "SCRT" to 5604, "KEEP" to 6058,
        // ── Solana DeFi/Infra (not covered by SOL meme trader) ───────────────
        "FIDA" to 7992, "SLIM" to 8407, "MEDIA" to 8415, "COPE" to 8118,
        "STEP" to 8387, "SAMO" to 9286, "MNDE" to 11970, "BLZE" to 11965,
        // ── Ethereum memes / blue chips ──────────────────────────────────────
        "SHIB" to 5994, "FLOKI" to 10804, "PEPE" to 24478,
        "BABYDOGE" to 10407, "WOJAK" to 23916, "TURBO" to 24911,
        "MOG" to 28474, "NEIRO" to 29513, "BRETT" to 29743,
        // ── Solana meme (cross-listed, logos needed for positions tab) ────────
        "WIF" to 28752, "BONK" to 23095, "POPCAT" to 28782,
        "TRUMP" to 33001, "BOME" to 29955, "NOT" to 28082,
        "PNUT" to 28779, "GOAT" to 29217, "FARTCOIN" to 29049,
        "MEW" to 28988, "WEN" to 28887, "MOODENG" to 32090,
        "MOTHER" to 29562, "GIGA" to 28953, "MICHI" to 29087,
        "CHILLGUY" to 34349, "RETARDIO" to 28816, "SIGMA" to 28897,
        "PONKE" to 28985, "SLERF" to 29958, "MYRO" to 28887,
        "NINJA" to 29182, "BODEN" to 29148, "GME" to 29137,
        "DUKO" to 28977, "HOBBES" to 28990, "PUPS" to 28996,
        "GROK" to 28653, "BEERCOIN" to 29134,
        // ── Newer / cycle tokens ─────────────────────────────────────────────
        "MOVE" to 32800, "SUI2" to 20947, "POL2" to 3890,
        "PYUSD" to 24356, "USDC" to 3408, "DAI" to 4943,
        "STETH" to 8085, "CBETH" to 21535,
    )

    // CoinGecko coin-images fallback (for tokens not in CMC map)
    private val CG_PATHS = mapOf(
        "ICP"     to "14495/thumb/Internet_Computer_logo.png",
        "HBAR"    to "3688/thumb/hbar.png",
        "STX"     to "2069/thumb/Stacks_Logo_png.png",
        "POPCAT"  to "33760/thumb/image.jpg",
        "TRUMP"   to "53746/thumb/trump.png",
        "SEI"     to "28205/thumb/sei.jpeg",
        "TIA"     to "31967/thumb/tia.jpg",
        "JUP"     to "34188/thumb/jup.png",
        "ORCA"    to "26234/thumb/orca.png",
        "PYTH"    to "31234/thumb/pyth.png",
        "WLD"     to "31069/thumb/worldcoin.jpeg",
        "ENA"     to "36530/thumb/ethena.png",
        "PNUT"    to "36069/thumb/pnut.jpeg",
        "MEW"     to "36120/thumb/mew.jpeg",
        "GOAT"    to "35942/thumb/goat.jpeg",
        "FARTCOIN" to "35956/thumb/fartcoin.jpeg",
        "BOME"    to "35822/thumb/bome.jpeg",
        "PONKE"   to "35616/thumb/ponke.jpg",
        "MOODENG" to "38234/thumb/moodeng.jpeg",
        "JTO"     to "33410/thumb/jto.png",
        "APT"     to "26455/thumb/aptos_round.png",
        "SUI"     to "26375/thumb/sui_asset.jpeg",
        "ARB"     to "16547/thumb/arbitrum.jpg",
        "IMX"     to "17233/thumb/immutableX-symbol-BLK-RGB.png",
        "SAND"    to "12129/thumb/sandbox_logo.jpg",
        "AXS"     to "6945/thumb/AXS.png",
        "RUNE"    to "4157/thumb/thorchain.png",
        "INJ"     to "12882/thumb/Secondary_Symbol.png",
        "STRK"    to "26433/thumb/starknet.png",
        "TAO"     to "28452/thumb/ARUsPeNQ_400x400.jpeg",
        "RNDR"    to "11636/thumb/rndr.png",
        "RENDER"  to "11636/thumb/rndr.png",
        "PENDLE"  to "15069/thumb/Pendle_Logo_Normal-03.png",
        "GMT"     to "18867/thumb/stepn.png",
        "RAY"     to "8526/thumb/raydium.png",
        "WIF"     to "33566/thumb/dogwifhat.jpg",
        "BONK"    to "28600/thumb/bonk.jpg",
        "FLOKI"   to "16746/thumb/FLOKI.png",
        "SHIB"    to "11939/thumb/shiba.png",
        "PEPE"    to "29850/thumb/pepe-token.jpeg",
    )

}
