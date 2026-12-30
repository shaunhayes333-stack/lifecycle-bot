package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient
import com.lifecyclebot.engine.truth.LiveRugCluster8269

import com.lifecyclebot.data.BotConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// ─────────────────────────────────────────────────────────────────────────────
// Safety result
// ─────────────────────────────────────────────────────────────────────────────

enum class SafetyTier {
    SAFE,
    CAUTION,
    HARD_BLOCK,
}

data class SafetyReport(
    val tier: SafetyTier = SafetyTier.SAFE,
    val hardBlockReasons: List<String> = emptyList(),
    val softPenalties: List<Pair<String, Int>> = emptyList(),
    val entryScorePenalty: Int = 0,
    val rugcheckScore: Int = -1,
    val mintAuthorityDisabled: Boolean? = null,
    val freezeAuthorityDisabled: Boolean? = null,
    val lpLockPct: Double = -1.0,
    val topHolderPct: Double = -1.0,
    val tokenAgeMinutes: Double = -1.0,
    val nameFlag: String = "",
    val summary: String = "",
    val checkedAt: Long = 0L,

    // Bundle detection
    val bundleRisk: String = "UNKNOWN",
    val bundleType: String = "NONE",
    val firstBlockSupplyPct: Double = -1.0,
    val firstBlockBuyers: Int = -1,
    val bundleRecommendation: String = "UNKNOWN",
    val bundleReason: String = "",

    // Data quality flags
    val rugcheckStatus: String = "UNKNOWN",
    val liqConfirmed: Boolean = false,
    val liqEstimated: Boolean = false,
    val dataConflictFlag: Boolean = false,
    val dataConflictReason: String = "",
    val rugcheckTimeoutPenalty: Int = 0,
    /** Confirmed RugCheck danger cluster (paper wall and final live buy guard). */
    val confirmedWalletRiskCluster8269: Boolean = false,
    /** Raw LP ownership observations survive policy/mode changes and quote-pool selection. */
    val lpOwnership8522: LiquidityOwnership8522.Evidence = LiquidityOwnership8522.Evidence(),
    /** The policy that produced this report; a PAPER result cannot satisfy a LIVE cache lookup. */
    val evaluatedForPaper8522: Boolean? = null,
    val evaluatedPool8522: String = "",
    /** Pool liquidity keeps the provider's own observation time, separate from the risk report. */
    val liquidityObservedUsd8522: Double = -1.0,
    val liquidityObservedAtMs8522: Long = 0L,
    val liquidityObservedPool8522: String = "",
    val topHolderObservedAtMs8522: Long = 0L,
    val topHolderSource8522: String = "",
) {
    val isBlocked get() = tier == SafetyTier.HARD_BLOCK
    val ageMinutes get() = (System.currentTimeMillis() - checkedAt) / 60_000.0
    val isStale get() = ageMinutes > 10.0

    val hasDangerousBundles get() = bundleRisk == "HIGH"
    val hasModerateBundle get() = bundleRisk == "MEDIUM"
    val hasPumpBundle get() = bundleType == "PUMP_BUNDLE"

    val hasRugcheckTimeout get() = rugcheckStatus == "TIMEOUT"
    val hasDataConflict get() = dataConflictFlag
    val isLiquidityReliable get() = liqConfirmed && !liqEstimated
    val needsReview get() = rugcheckStatus == "PENDING_REVIEW" || dataConflictFlag
}

// ─────────────────────────────────────────────────────────────────────────────
// Verified major Solana token mints
// ─────────────────────────────────────────────────────────────────────────────

private val WHITELISTED_MINTS = setOf(
    "So11111111111111111111111111111111111111112", // SOL
    "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", // USDC
    "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB", // USDT
    "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", // BONK
    "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm", // WIF
    "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", // JUP
    "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R", // RAY
    "orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE", // ORCA
    "mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So",   // mSOL
    "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3", // PYTH
    "J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn", // JITO
    "rndrizKT3MK1iimdxRdWabcF7Zg7AR5T4nud4EkHBof", // RENDER
)

private val CLONE_INDICATOR_NAMES = setOf(
    "official", "real", "og", "original", "v2", "v3", "relaunch", "relaunched",
    "new", "2.0", "2024", "2025", "redux", "classic", "legacy", "airdrop",
)

private val CLONE_PATTERNS = listOf(
    com.lifecyclebot.engine.Rx9764.of("""official\s+""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""real\s+""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""og\s+""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""\bv[2-9]\b""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""2\.0|3\.0"""),
    com.lifecyclebot.engine.Rx9764.of("""relaunch""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""airdrop""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""fork of""", RegexOption.IGNORE_CASE),
    com.lifecyclebot.engine.Rx9764.of("""by\s+(elon|vitalik|sam|sbf)""", RegexOption.IGNORE_CASE),
)

// ─────────────────────────────────────────────────────────────────────────────
// Checker
// ─────────────────────────────────────────────────────────────────────────────

class TokenSafetyChecker(private val cfg: () -> BotConfig) {

    private val http = SharedHttpClient.builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        // V5.0.7819 — one whole-call deadline per attempt; connect+read alone
        // allowed 18s+ per attempt (see fetchRugcheck, Field Manual L240).
        .callTimeout(RUGCHECK_ATTEMPT_CAP_MS_7819, TimeUnit.MILLISECONDS)
        .build()

    /** V5.0.7819 — a retry starts only while a full attempt still fits the budget. */
    private fun rugcheckBudgetSpent7819(startedAtMs: Long): Boolean =
        System.currentTimeMillis() - startedAtMs > RUGCHECK_TOTAL_BUDGET_MS_7819 - RUGCHECK_ATTEMPT_CAP_MS_7819

    private val cache = ConcurrentHashMap<String, SafetyReport>()

    /** V5.0.7387 — the cached report if it is still fresh; never touches the network. */
    fun peekFresh7387(mint: String): SafetyReport? = cache[mint]?.takeIf {
        cacheUsable8522(it, currentPaperMode8522(), Long.MAX_VALUE, System.currentTimeMillis())
    }

    private fun currentPaperMode8522(): Boolean = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { cfg().paperMode }

    // V5.9.736 — IN-FLIGHT DEDUP + RC_PENDING DEFER QUEUE.
    //
    // Operator live-mode dump showed the same mint (MMIC) hard-blocked
    // 3× in a single second by three concurrent intake paths all racing
    // through check() before the first one wrote its result to `cache`.
    // ConcurrentHashMap protects writes, but does NOT deduplicate work-
    // in-flight — each caller burned a Rugcheck HTTP retry chain and an
    // RPC mint/freeze call for the same token. Real waste of API quota
    // on a free-tier wallet that's already trying to be careful with
    // every request.
    //
    // The key isolates mint, mode and pool. A late follower must observe completion even
    // if it was descheduled between finding an owner and entering its wait.
    //
    // deferred: mint → expiry-epoch-ms. When live-mode RC_PENDING fires
    //   for a token that doesn't meet the high-score override, instead
    //   of hard-blocking and walking away forever, we stamp the mint
    //   with a short defer window. The scanner's next safety re-check
    //   on this mint (which happens every cycle) will see the defer
    //   stamp expired, invalidate the safety cache, and re-run the
    //   check — by then RugCheck will usually have caught up and given
    //   a real score. After RC_DEFER_TTL_MS without resolution we let
    //   the hard-block stand permanently so genuinely-broken tokens
    //   don't sit in the deferred set forever.
    internal class PendingSafety9755 {
        private val done = java.util.concurrent.CountDownLatch(1)
        @Volatile private var answer: SafetyReport? = null

        fun publish(report: SafetyReport) {
            answer = report
            done.countDown()
        }

        fun finish() { done.countDown() }

        fun await(timeoutMs: Long): SafetyReport? = try {
            if (done.await(timeoutMs, TimeUnit.MILLISECONDS)) answer else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }
    private val inFlight = ConcurrentHashMap<String, PendingSafety9755>()
    private val deferred = ConcurrentHashMap<String, Long>()

    companion object {
        /**
         * V5.0.9796 §THE_SAFETY_CHECK_DOES_NOT_WAIT_ON_THE_HOLDER_LIST (R258) — owner, 28 Dec 2026: "those CPU heavy processes need to be
         * flipped to rust asap" / "ok go" (network calls out of the decision pass). His 16:20 CPU sample: the holder list was read on the
         * decision thread inside [check], 23 reads holding the pass 97.4 s. The read now comes from the cache when it is there and is
         * otherwise asked for on the holder read's own worker (OnChainHolderConcentration7379.requestFresh); this check goes on with
         * the holders unknown. A live buy still needs the chain read: PreTradeHardGate.holderProof8960 reads the same cache and defers
         * HOLDER_DATA_PENDING / HOLDER_DATA_UNKNOWN, and the landed read re-runs the deferred coin (ProofLanded9409). A cached report
         * made before the read landed is not reused once it has ([holderLanded9796]).
         */
        internal fun holderNow9796(mint: String, paper: Boolean,
                                   nowMs: Long = System.currentTimeMillis()): com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.Observation8522? = try {
            com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(mint, if (paper) Long.MAX_VALUE else HOLDER_FRESH_MS_9796, nowMs)
                ?: null.also { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.requestFresh(mint, HOLDER_FRESH_MS_9796); asked9796.incrementAndGet() }
        } catch (_: Throwable) { null }

        internal const val HOLDER_FRESH_MS_9796 = 120_000L
        private val asked9796 = java.util.concurrent.atomic.AtomicLong(0)
        private val relanded9796 = java.util.concurrent.atomic.AtomicLong(0)

        /** Pure (V5.0.9796). A report made with the holders unknown is redone once the chain read is in. */
        internal fun holderLanded9796(cachedTopHolderPct: Double, landed: Boolean): Boolean = cachedTopHolderPct < 0.0 && landed

        /** V5.0.9826 — a report made before the launch's first block was readable is not reused once it is. */
        internal fun bundleLanded9826(cachedBundleRisk: String, landed: Boolean): Boolean = cachedBundleRisk == "UNKNOWN" && landed

        internal fun line9796(): String = "safetyHolderAsync9796{askedBehind=${asked9796.get()} redoneOnLanding=${relanded9796.get()}}"


        /** Resolve overlapped completions in one atomic cache operation.
         * Do not import an answer across a mode, mint or pool, or turn a block into an allow. */
        internal fun publishSafety(cache: ConcurrentHashMap<String, SafetyReport>, mint: String,
                                   incoming: SafetyReport, nowMs: Long): SafetyReport =
            cache.compute(mint) { _, current ->
                val paper = incoming.evaluatedForPaper8522
                val pool = incoming.evaluatedPool8522
                if (current != null && paper != null && pool.isNotBlank() &&
                    current.isBlocked && !incoming.isBlocked && current.checkedAt >= incoming.checkedAt &&
                    cacheUsable8522(current, paper, 120_000L, nowMs, pool)) current else incoming
            }!!

        // Only a more recent observation of the same pool and mode may supersede
        // this read. In particular, an older benign answer must not erase a hard stop.
        internal fun newerSafety9755(current: SafetyReport?, incoming: SafetyReport?, paper: Boolean,
                                     pool: String, nowMs: Long): SafetyReport? {
            val matching = current?.takeIf { it.evaluatedForPaper8522 == paper && it.evaluatedPool8522 == pool }
            val owner = incoming?.takeIf { it.evaluatedForPaper8522 == paper && it.evaluatedPool8522 == pool }
            if (matching == null) return owner
            if (owner == null) return matching
            if (owner.isBlocked != matching.isBlocked) return if (owner.isBlocked) owner else matching
            return if (owner.checkedAt > matching.checkedAt && owner.checkedAt <= nowMs) owner else matching
        }

        internal fun superseded9755(current: SafetyReport, incoming: SafetyReport, nowMs: Long): Boolean {
            val paper = incoming.evaluatedForPaper8522 ?: return false
            if (incoming.evaluatedPool8522.isBlank() || incoming.isBlocked || current.checkedAt <= incoming.checkedAt) return false
            return cacheUsable8522(current, paper, 120_000L, nowMs, incoming.evaluatedPool8522)
        }

        internal fun cacheUsable8522(report: SafetyReport, isPaper: Boolean, maxAgeMs: Long, nowMs: Long,
                                    selectedPoolAddress: String? = null): Boolean =
            maxAgeMs > 0L && report.evaluatedForPaper8522 == isPaper && report.checkedAt > 0L &&
                (selectedPoolAddress == null || report.evaluatedPool8522 == selectedPoolAddress) &&
                nowMs - report.checkedAt in 0L..minOf(10 * 60_000L, maxAgeMs.coerceAtLeast(0L)) &&
                (isPaper || report.topHolderPct < 0.0 || (report.topHolderObservedAtMs8522 > 0L &&
                    nowMs - report.topHolderObservedAtMs8522 in 0L..120_000L))

        /** A forced follower may share new evidence its current owner produced after the request, never the old cache. */
        internal fun completedRefreshUsable8522(report: SafetyReport, previous: SafetyReport?, requestedAtMs: Long,
                                                isPaper: Boolean, pool: String, nowMs: Long): Boolean =
            report !== previous && requestedAtMs > 0L && report.checkedAt >= requestedAtMs &&
                cacheUsable8522(report, isPaper, 120_000L, nowMs, pool)

        /** A verified major still needs real holder proof; a missing read must not preserve an earlier safe number. */
        internal fun withHolderObservation8522(report: SafetyReport,
                observation: com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.Observation8522?,
                nowMs: Long, maxAgeMs: Long): SafetyReport {
            val usable = observation?.takeIf {
                com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.usable8522(it, nowMs, maxAgeMs)
            }
            return report.copy(topHolderPct = usable?.pct ?: -1.0,
                topHolderObservedAtMs8522 = usable?.observedAtMs ?: 0L,
                topHolderSource8522 = if (usable != null) "RPC_TOP10" else "")
        }

        /** Refreshing liquidity never refreshes the risk/ownership report. A new zero is meaningful evidence. */
        internal fun withLiquidityObservation8522(report: SafetyReport, usd: Double, observedAtMs: Long,
                                                  pool: String, nowMs: Long): SafetyReport {
            if (!usd.isFinite() || usd < 0.0 || pool.isBlank() || observedAtMs <= 0L ||
                nowMs - observedAtMs !in 0L..120_000L) return report
            if (report.liquidityObservedPool8522 == pool && report.liquidityObservedAtMs8522 > observedAtMs) return report
            return report.copy(liquidityObservedUsd8522 = usd, liquidityObservedAtMs8522 = observedAtMs,
                liquidityObservedPool8522 = pool, liqConfirmed = usd > 0.0)
        }

        /** A numerical score alone does not prove the provider delivered the mint's risk inventory. */
        internal fun rugcheckReportComplete8374(requestMint: String, echoedMint: String?, risksPresent: Boolean): Boolean =
            requestMint.isNotBlank() && risksPresent &&
                (echoedMint.isNullOrBlank() || echoedMint == requestMint)

        // V5.9.736 — defer-queue tuning. RC_DEFER_TTL is the total wall-
        // time a token can stay in the deferred pool before we accept
        // the hard block. RC_DEFER_RECHECK is the per-attempt delay
        // before the scanner is allowed to re-evaluate (avoids
        // hammering RugCheck every 200ms while the API crawls).
        private const val RC_DEFER_TTL_MS: Long = 90_000L      // 90s total window
        private const val RC_DEFER_RECHECK_MS: Long = 30_000L  // re-check every 30s
        private const val RUGCHECK_PENDING_PENALTY = 12
        // V5.0.4177 — operator directive (4-way unchoke option 5). Live
        // timeout penalty 18 → 10. V5.0.4178 reverted to 14 — keep penalty
        // tighter so weak-fallback path actually blocks, not just downsizes.
        private const val RUGCHECK_TIMEOUT_PENALTY = 14
        private const val RUGCHECK_UNKNOWN_MAX_SIZE_MULT = 0.35
        private const val RUGCHECK_PENDING_TTL_MS: Long = 90_000L
        // INFLIGHT_WAIT_MS bounds how long a concurrent caller waits
        // for the first caller's check() to finish before giving up
        // and running its own check. Rugcheck retries top out around
        // 4-5s in the worst case so 6s is a safe ceiling.
        // V5.0.7822 — a follower must not wait longer than the entire bounded
        // RugCheck owner call; otherwise duplicate intake can still consume most
        // of a supervisor lease while doing no useful work.
        private const val INFLIGHT_WAIT_MS: Long = 4_000L
        // V5.0.7822 — RugCheck is safety evidence, not the owner of the entire
        // supervisor lease. 7820 accumulated 124 supervisor worker timeouts even
        // after 7819 because a 10s RugCheck budget left only ~5s for mint proof,
        // token-map hydration, scoring and all specialist work. Keep one bounded
        // attempt under 3.5s and the complete retry envelope under 4.5s. Fast
        // failures can still retry; slow/unknown responses use the existing
        // TIMEOUT/PENDING_REVIEW soft/deferred path instead of killing the worker.
        private const val RUGCHECK_ATTEMPT_CAP_MS_7819: Long = 3_500L
        private const val RUGCHECK_TOTAL_BUDGET_MS_7819: Long = 4_500L

        private const val TAG = "SafetyChecker"

        private const val LIQUIDITY_HISTORY_MAX_SIZE = 10
        private const val LIQUIDITY_CONFLICT_THRESHOLD = 0.15
        private const val MIN_LIQUIDITY_FOR_CONFLICT_CHECK = 3_000.0

        // V5.9.939 — static cache mirror so FDG/other-callers can peek
        // the last known LP-lock pct for a mint without holding an instance
        // reference. Populated whenever check() resolves a SafetyReport.
        // Bounded growth: ConcurrentHashMap relies on the same upstream
        // dedup as the instance cache. Returns -1.0 if unknown.
        private data class CachedLp8522(val pct: Double, val checkedAt: Long)
        private val staticLpLockCache = java.util.concurrent.ConcurrentHashMap<String, CachedLp8522>()

        fun peekLpLockPct(mint: String): Double = staticLpLockCache[mint]?.takeIf {
            System.currentTimeMillis() - it.checkedAt in 0L..120_000L
        }?.pct ?: -1.0

        internal fun recordLpLockPct(mint: String, pct: Double, checkedAt: Long = System.currentTimeMillis()) {
            if (mint.isBlank()) return
            if (pct.isFinite() && pct in 0.0..100.0 && checkedAt > 0L) staticLpLockCache[mint] = CachedLp8522(pct, checkedAt)
            else staticLpLockCache.remove(mint)
        }

        fun isWhitelisted(mint: String): Boolean = mint in WHITELISTED_MINTS
        fun getWhitelistedMints(): Set<String> = WHITELISTED_MINTS
    }

    private val liquidityHistory =
        ConcurrentHashMap<String, MutableList<Pair<Long, Double>>>()

    fun checkLiquidityConflict(mint: String, currentLiquidity: Double): Pair<Boolean, String> {
        // V5.9.473 — operator-reported false-blacklist bug.
        //
        // Symptom: scanner logs showed dozens of healthy tokens (TROLL liq=$241K,
        // IMOUT liq=$194K, VGT liq=$125K, SPIRIT2.0 liq=$25K) marked
        // 'INELIGIBLE: <symbol> - blacklisted' even though their current
        // liquidity was healthy. Operator: 'its banning tokens for null
        // information due to failing apis not returning token data'.
        //
        // Root cause: DexScreener / GeckoTerminal occasionally return
        // partial responses where pair.liquidity is 0 (transient API
        // hiccup, race with indexer, 429 rate-limit fallback). That 0
        // reading was being recorded into liquidityHistory and compared
        // against maxRecent (~$25k), producing a 100% 'drop'. The check
        // returned hasConflict=true with reason 'DATA_CONFLICT: Liquidity
        // dropped 100%'. In live mode that conflict was added to `hard`
        // (HARD_BLOCK) and TokenBlacklist.block() permanently blacklisted
        // a perfectly healthy token.
        //
        // Fix: do NOT record currentLiquidity==0 into history at all.
        // A zero reading is almost always an API hiccup, not a real rug.
        // If liquidity actually crashes to zero on-chain, multiple
        // consecutive non-zero readings will eventually show genuinely
        // low values and the conflict check will fire correctly.
        // If it's an API hiccup, the next reading restores the healthy
        // value and we never miss a beat.
        if (currentLiquidity <= 1.0) {
            // Don't pollute history with API hiccups.
            // Don't fire conflict either — we have no real signal here.
            return false to ""
        }

        val history = liquidityHistory.getOrPut(mint) { mutableListOf() }
        val now = System.currentTimeMillis()

        history.add(now to currentLiquidity)

        while (history.size > LIQUIDITY_HISTORY_MAX_SIZE) {
            history.removeAt(0)
        }

        if (history.size < 2) return false to ""

        val fiveMinutesAgo = now - (5 * 60 * 1000L)
        val recentReadings = history.filter { it.first >= fiveMinutesAgo }
        if (recentReadings.size < 2) return false to ""

        val maxRecentLiq = recentReadings.maxOf { it.second }

        if (maxRecentLiq >= MIN_LIQUIDITY_FOR_CONFLICT_CHECK && currentLiquidity < 500.0) {
            val dropPct = ((maxRecentLiq - currentLiquidity) / maxRecentLiq * 100).toInt()
            val reason = "DATA_CONFLICT: Liquidity dropped ${dropPct}% ($${maxRecentLiq.toInt()} → $${currentLiquidity.toInt()})"
            ErrorLogger.warn(TAG, "🚨 $reason")
            return true to reason
        }

        if (maxRecentLiq >= MIN_LIQUIDITY_FOR_CONFLICT_CHECK) {
            val ratio = currentLiquidity / maxRecentLiq
            if (ratio <= LIQUIDITY_CONFLICT_THRESHOLD) {
                val dropPct = ((1 - ratio) * 100).toInt()
                val reason = "DATA_CONFLICT: Liquidity dropped ${dropPct}% ($${maxRecentLiq.toInt()} → $${currentLiquidity.toInt()})"
                ErrorLogger.warn(TAG, "🚨 $reason")
                return true to reason
            }
        }

        return false to ""
    }

    fun clearLiquidityHistory(mint: String) {
        liquidityHistory.remove(mint)
    }

    /**
     * V5.0.9032 — owner, 26 Nov 21:56: "fix the lp rule on pumpfun coins. only mayhem coins have weird liq." A pump.fun coin
     * that is not Mayhem has no LP a dev can pull, on its curve or after it (truth.PumpFunCoin9032: a coin the program
     * itself made, never the suffix alone), so a provider's unlocked-LP finding for one of its pools is not a rug flag and
     * the lock-percentage band is not its LP question. True (and counted under [label]) when that answers for [mint].
     */
    /**
     * V5.0.9363 — a market at the coin's canonical PumpSwap pool proves pump.fun made and migrated it
     * (PumpFunCoin9032.canonicalMarket9363); read before the LP flag and the LP band, which then take the 9032 answer.
     */
    private fun canonicalPools9363(mint: String, own: LiquidityOwnership8522.Evidence) {
        try { com.lifecyclebot.engine.truth.PumpFunCoin9032.canonicalMarket9363(mint, own.pools.map { it.address }) } catch (_: Throwable) {}
    }

    /**
     * V5.0.9894 (R900) — owner, 28 Dec: "on fresh launches it makes total sense to enforce that rule"; big established coins
     * often trade on unlocked pools. A coin proven six hours old or more from its own witnesses (and not Mayhem) is not asked
     * the LP lock question (truth.LpFreshLaunch9894); every other finding of this report stands.
     */
    private fun lpEstablished9894(mint: String, pairCreatedAtMs: Long, label: String): Boolean {
        val est = try { !com.lifecyclebot.engine.truth.LpFreshLaunch9894.applies9894(mint, System.currentTimeMillis(), pairCreatedAtMs) } catch (_: Throwable) { false }
        if (est) try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
        return est
    }

    private fun pumpLpAnswers9032(mint: String, label: String): Boolean {
        val yes = try { com.lifecyclebot.engine.truth.PumpFunCoin9032.lpByConstruction9032(mint) } catch (_: Throwable) { false }
        if (yes) try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
        return yes
    }

    /**
     * V5.0.9352 — a pump.fun-shaped coin whose origin the program has not answered yet is unanswered, not unlocked
     * (PumpFunCoin9032.proofOpen9352): the LP-unlocked overlay and the LP lock band do not hard-block it (a hard block is
     * stamped for good by BotService) — it carries a soft penalty until the proof lands. The buy door's own LP proof
     * (LiquidityOwnership8522) still refuses it until then.
     */
    private fun pumpProofUnanswered9352(mint: String): Boolean = try {
        com.lifecyclebot.engine.truth.PumpFunCoin9032.proofPending9290(mint) || com.lifecyclebot.engine.truth.PumpFunCoin9032.proofOpen9352(mint)
    } catch (_: Throwable) { false }

    /** [pumpProofUnanswered9352] for the LP-unlocked overlay: true = no hard block, the soft finding is filed in [soft]. */
    private fun pumpProofAwaits9352(mint: String, soft: MutableList<Pair<String, Int>>): Boolean {
        val open = try { com.lifecyclebot.engine.truth.PumpFunCoin9032.proofOpen9352(mint) } catch (_: Throwable) { false }
        if (open) {
            soft.add("LP unlocked flag on a pump.fun-shaped coin awaiting its program proof" to 12)
            try { PipelineHealthCollector.labelInc("LP_UNLOCKED_FLAG_AWAITS_PUMP_PROOF_9352") } catch (_: Throwable) {}
        }
        return open
    }

    /**
     * V5.0.9358 — owner, 10 Dec 10:27: "let change the top holder rule". The top-10 share came from rugcheck whenever rugcheck
     * gave one, and the on-chain read (wallet owners only: the bonding curve and pool vaults are not holders,
     * OnChainHolderConcentration7379) only when it did not. 5.0.9352 report: HARD_BLOCK_TOP_HOLDER_78%=2, the figure a curve
     * account shows at ~22 % sold. A fresh on-chain read now answers first; rugcheck fills in only without one.
     */
    private fun chainHoldersRead9358(mint: String, paper: Boolean): Boolean = holderNow9796(mint, paper) != null


    fun check(
        mint: String,
        symbol: String,
        name: String,
        pairCreatedAtMs: Long = 0L,
        currentLiquidityUsd: Double = -1.0,
        score: Int = 0,
        // V5.0.8310 — a caller that needs a CURRENT proof (a deferred live buy's explicit refresh, a live prospect whose
        // report is older than the pre-trade freshness window) gets a fresh run instead of a cached report this old.
        maxCacheAgeMs: Long = Long.MAX_VALUE,
        selectedPoolAddress8522: String = "",
        liquidityObservedAtMs8522: Long = 0L,
    ): SafetyReport {
        val requestedAtMs8522 = System.currentTimeMillis()
        val previousAtRequest8522 = cache[mint]
        val isPaperMode = currentPaperMode8522()
        val policyKey8522 = "$mint:${if (isPaperMode) "paper" else "live"}:$selectedPoolAddress8522"

        val cached = cache[mint]?.takeIf { cacheUsable8522(it, isPaperMode, maxCacheAgeMs, System.currentTimeMillis(), selectedPoolAddress8522) }
            ?.takeUnless { c ->   // V5.0.9796 (R258) — the holder read landed after this report: redo it with the holders known
                holderLanded9796(c.topHolderPct, (try { com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.peek8522(mint,
                    if (isPaperMode) Long.MAX_VALUE else HOLDER_FRESH_MS_9796) } catch (_: Throwable) { null }) != null).also { if (it) relanded9796.incrementAndGet() } ||
                    // V5.0.9826 — and when the launch's first block landed after it (the tape read, BundleDetector.cachedFresh7763)
                    bundleLanded9826(c.bundleRisk, (try { BundleDetector.cachedFresh7763(mint)?.bundleRisk } catch (_: Throwable) { null }).let { it != null && it != BundleDetector.BundleRisk.UNKNOWN })
            }
        if (cached != null && !cached.isStale) {
            // V5.9.605 — don't let a transient false-zero liquidity block
            // suppress a fresh launch for the full 10-minute cache window.
            // If the caller now has healthy liquidity, re-run safety instead
            // of returning the stale HARD_BLOCK.
            val cachedLiquidityBlock = cached.hardBlockReasons.any { it.startsWith("Liquidity ", ignoreCase = true) }
            // V5.9.736 — DEFER-AWARE INVALIDATION. If this mint is in the
            // deferred queue and the recheck window has elapsed, drop the
            // cached HARD_BLOCK so we re-evaluate. RC may now have a real
            // score. After RC_DEFER_TTL_MS we stop bothering and let the
            // hard block stand (token is genuinely unscoreable).
            val deferUntil = deferred[policyKey8522]
            val now = System.currentTimeMillis()
            val cachedIsRcPendingBlock = cached.hardBlockReasons.any { it.startsWith("Rugcheck pending", ignoreCase = true) }
            val deferRecheckDue = deferUntil != null && now >= deferUntil && cachedIsRcPendingBlock
            if (deferRecheckDue) {
                val deferAgeMs = now - (deferUntil!! - RC_DEFER_RECHECK_MS)
                if (deferAgeMs >= RUGCHECK_PENDING_TTL_MS) {
                    // Past pending TTL — do NOT accept a hard block for pending RC.
                    // Drop stale pending cache and re-evaluate as timeout/penalty.
                    deferred.remove(policyKey8522)
                    cache.remove(mint, cached)
                }
                ErrorLogger.info(TAG, "⏳ RC_DEFER_RECHECK: $symbol — re-evaluating after ${deferAgeMs / 1000}s")
                cache.remove(mint, cached)
                // Re-stamp defer expiry so we don't busy-loop the recheck.
                deferred[policyKey8522] = now + RC_DEFER_RECHECK_MS
            } else if (!(cachedLiquidityBlock && currentLiquidityUsd >= 2_000.0)) {
                val withLiquidity = withLiquidityObservation8522(cached, currentLiquidityUsd, liquidityObservedAtMs8522,
                    selectedPoolAddress8522, System.currentTimeMillis())
                cache.replace(mint, cached, withLiquidity)
                return withLiquidity
            } else {
                ErrorLogger.info(TAG, "🩹 Rechecking $symbol: cached liquidity block but fresh liq=\$${currentLiquidityUsd.toInt()}")
                cache.remove(mint, cached)
            }
        }

        // V5.9.736 — IN-FLIGHT DEDUP. If another caller is already running
        // check() for this mint (intake races on fresh launches commonly fire
        // 2-3 concurrent paths), wait on its lock object instead of running
        // our own duplicate Rugcheck + RPC calls. Bounded by INFLIGHT_WAIT_MS
        // so a hung HTTP request can't deadlock the whole pipeline.
        val ourLock = PendingSafety9755()
        val installed = inFlight.putIfAbsent(policyKey8522, ourLock)
        if (installed != null) {
            val direct = installed.await(INFLIGHT_WAIT_MS)
            // Background intake can publish a different pool while we wait. Its report
            // cannot replace this owner's answer or be overwritten by a liquidity update.
            val populated = newerSafety9755(cache[mint], direct, isPaperMode, selectedPoolAddress8522, System.currentTimeMillis())?.takeIf {
                if (maxCacheAgeMs <= 0L) completedRefreshUsable8522(it, previousAtRequest8522, requestedAtMs8522,
                    isPaperMode, selectedPoolAddress8522, System.currentTimeMillis())
                else cacheUsable8522(it, isPaperMode, maxCacheAgeMs, System.currentTimeMillis(), selectedPoolAddress8522)
            }
            if (populated != null) {
                val withLiquidity = withLiquidityObservation8522(populated, currentLiquidityUsd, liquidityObservedAtMs8522,
                    selectedPoolAddress8522, System.currentTimeMillis())
                cache.replace(mint, populated, withLiquidity)
                return withLiquidity
            }
            // Otherwise fall through — first caller timed out or errored.
            // Install our own lock and proceed; whoever wins putIfAbsent
            // again runs the check, others wait on the new lock.
            inFlight.putIfAbsent(policyKey8522, ourLock)
        }

        try {

        if (mint in WHITELISTED_MINTS) {
            val holderMaxAge8522 = if (isPaperMode) Long.MAX_VALUE else 120_000L
            val holder8522 = holderNow9796(mint, isPaperMode)   // V5.0.9796 (R258) — never read on this thread
            val safeReport = withHolderObservation8522(SafetyReport(
                tier = SafetyTier.SAFE,
                summary = "✅ VERIFIED: $symbol is a whitelisted major token",
                checkedAt = requestedAtMs8522,
                rugcheckStatus = "WHITELISTED",
                liqConfirmed = currentLiquidityUsd.isFinite() && currentLiquidityUsd > 0 && selectedPoolAddress8522.isNotBlank() &&
                    liquidityObservedAtMs8522 > 0L && System.currentTimeMillis() - liquidityObservedAtMs8522 in 0L..120_000L,
                evaluatedForPaper8522 = isPaperMode,
                evaluatedPool8522 = selectedPoolAddress8522,
                liquidityObservedUsd8522 = currentLiquidityUsd.takeIf { it.isFinite() && it >= 0.0 } ?: -1.0,
                liquidityObservedAtMs8522 = liquidityObservedAtMs8522,
                liquidityObservedPool8522 = selectedPoolAddress8522,
            ), holder8522, System.currentTimeMillis(), holderMaxAge8522)
            val selected = publishSafety(cache, mint, safeReport, System.currentTimeMillis())
            ourLock.publish(selected)
            try { TicketRetry8327.onProofLanded8330(mint) } catch (_: Throwable) {}
            return selected
        }

        val hard = mutableListOf<String>()
        val soft = mutableListOf<Pair<String, Int>>()
        var penalty = 0

        var rugcheckStatus = "UNKNOWN"
        var liqConfirmed = false
        var liqEstimated = false
        var dataConflictFlag = false
        var dataConflictReason = ""
        var rugcheckTimeoutPenalty = 0
        var confirmedRugCluster8269: String? = null

        if (currentLiquidityUsd >= 0) {
            val (hasConflict, conflictReason) = checkLiquidityConflict(mint, currentLiquidityUsd)
            if (hasConflict) {
                dataConflictFlag = true
                dataConflictReason = conflictReason
                soft.add(conflictReason to 50)
                penalty += 50

                // V5.9.1561 — data conflict/partial metadata is not a confirmed
                // fatal condition. Keep as penalty; route/preflight decides.
            }

            liqConfirmed = currentLiquidityUsd.isFinite() && currentLiquidityUsd > 0 && selectedPoolAddress8522.isNotBlank() &&
                liquidityObservedAtMs8522 > 0L && System.currentTimeMillis() - liquidityObservedAtMs8522 in 0L..120_000L
        }

        // ── 1. Rugcheck
        // V5.0.9112 — RugCheck gave nothing: the mint account's own checks and GoPlus form the report (SafetyOpinion9112)
        val rugcheck = (fetchRugcheck(mint) ?: try {
            SafetyOpinion9112.opinion9112(mint, liveWaiting = !isPaperMode && SafetyProofPriority8310.heliusFirst8310(mint))
        } catch (_: Throwable) { null })?.takeIf {
            val echoed = it.optString("mint", "")
            echoed.isBlank() || echoed == mint
        }
        val rugcheckObservedAtMs8522 = System.currentTimeMillis()
        val lpOwnership8522 = LiquidityOwnership8522.parse(rugcheck, mint).also { canonicalPools9363(mint, it) }.also { com.lifecyclebot.engine.truth.PumpLpStamps9380.ownPool9380(mint, selectedPoolAddress8522) }   // V5.0.9363 / 9380
        val chainLocked8937 = chainLocks8937(mint, lpOwnership8522, isPaperMode)   // V5.0.8937 — the pools' own proven locks
        val chainAll8937 = LiquidityOwnership8522.allDepthPoolsProven8937(lpOwnership8522.pools) { it.address in chainLocked8937 }
        // V5.0.8399 — the provider's RISK score becomes this ladder's SAFETY score in one place (RugcheckScore8399); a
        // `rugged: true` report is a confirmed rug whatever the score says.
        // V5.0.8418 — and only a complete report about THIS mint can confirm a rug from its score (reportSafety8418).
        val rcScore = RugcheckScore8399.reportSafety8418(rugcheck, mint)

        var mintDisabled: Boolean? = null
        var freezeDisabled: Boolean? = null
        var lpLockPct = -1.0
        var topHolderPct = -1.0
        var topHolderObservedAtMs8522 = 0L
        var topHolderSource8522 = ""

        if (rugcheck == null || rcScore == -1) {
            rugcheckStatus = "TIMEOUT"
            if (isPaperMode) {
                rugcheckTimeoutPenalty = RUGCHECK_PENDING_PENALTY
                soft.add("Rugcheck API timeout (paper: pending penalty)" to RUGCHECK_PENDING_PENALTY)
                penalty += RUGCHECK_PENDING_PENALTY
                ErrorLogger.debug(TAG, "Rugcheck TIMEOUT for $symbol: applying -$RUGCHECK_PENDING_PENALTY penalty (paper mode)")
            } else {
                rugcheckTimeoutPenalty = RUGCHECK_TIMEOUT_PENALTY
                rugcheckStatus = "PENDING_REVIEW"
                soft.add("Rugcheck API timeout (live: risk penalty, no hard block)" to RUGCHECK_TIMEOUT_PENALTY)
                penalty += RUGCHECK_TIMEOUT_PENALTY
                ErrorLogger.warn(TAG, "Rugcheck TIMEOUT for $symbol: applying -$RUGCHECK_TIMEOUT_PENALTY penalty + PENDING_REVIEW (live mode, no hard block)")
            }
        } else {
            // V5.0.8374: a score-only response (or a report echo for another
            // mint) cannot certify ABSENCE of holder/LP red flags. Earlier we
            // marked any numeric score CONFIRMED even if `risks` was missing;
            // an otherwise verified RPC mint could then pass the buy gate.
            // Missing inventory stays retryable, while an observed empty []
            // is legitimately complete. PreTradeHardGate defers live spend.
            val risksPresent8374 = rugcheck?.optJSONArray("risks") != null
            val reportMint8374 = rugcheck?.optString("mint", "")
            val confirmed8374 = rugcheckReportComplete8374(mint, reportMint8374, risksPresent8374)
            rugcheckStatus = if (confirmed8374) "CONFIRMED" else "PENDING_REVIEW"
            if (!confirmed8374) try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("RUGCHECK_INCOMPLETE_RISK_INVENTORY_8374")
                ForensicLogger.lifecycle("RUGCHECK_INCOMPLETE_RISK_INVENTORY_8374",
                    "mint=${mint.take(10)} risksPresent=$risksPresent8374 echoMatches=${reportMint8374.isNullOrBlank() || reportMint8374 == mint} action=DEFER_LIVE_PROOF")
            } catch (_: Throwable) {}
        }

        if (rugcheck != null) {
            val risks = rugcheck.optJSONArray("risks")
            // V5.9.495z39 — RED FLAG COUNT GATE.
            // WCOR incident: 7 red flags (unlocked LP, 80%+ holder concentration, low liq,
            // few LP providers) but numeric rugcheck score was not 0 so no hard block fired.
            // Risk flags and numeric score are SEPARATE in the rugcheck API — both must gate.
            // If >= 5 DANGER-level risks are present, hard block regardless of numeric score.
            var redFlagCount = 0
            var lpUnlockedRisk = false
            var lowLiquidityRisk = false
            var lowHolderRisk = false
            var lowLpProviderRisk = false
            var singleHolderOwnershipRisk = false
            var unverifiedTokenRisk = false
            var highHolderConcentrationRisk = false
            val providerFlags8269 = ArrayList<LiveRugCluster8269.Flag>()
            if (risks != null) {
                for (i in 0 until risks.length()) {
                    val risk = risks.optJSONObject(i) ?: continue
                    val rName = risk.optString("name", "").lowercase()
                    val rLevel = risk.optString("level", "").lowercase()
                    providerFlags8269 += LiveRugCluster8269.Flag(
                        risk.optString("name", ""), risk.optString("level", ""),
                        risk.optString("description", risk.optString("message", "")))

                    when {
                        rName.contains("mint") && rName.contains("enabled") -> mintDisabled = false
                        rName.contains("freeze") && rName.contains("enabled") -> freezeDisabled = false
                        rName.contains("mint") && rName.contains("disabled") -> mintDisabled = true
                        rName.contains("freeze") && rName.contains("disabled") -> freezeDisabled = true
                    }
                    if (rName.contains("lp") && rName.contains("unlock")) lpUnlockedRisk = true
                    if (rName.contains("low") && rName.contains("liquid")) lowLiquidityRisk = true
                    if (rName.contains("low") && rName.contains("holder")) lowHolderRisk = true
                    if (rName.contains("low") && rName.contains("lp") && rName.contains("provider")) lowLpProviderRisk = true
                    if ((rName.contains("single") && rName.contains("holder")) || (rName.contains("holder") && rName.contains("ownership"))) singleHolderOwnershipRisk = true
                    if (rName.contains("unverified")) unverifiedTokenRisk = true
                    if (rName.contains("holder") && rName.contains("concentration")) highHolderConcentrationRisk = true
                    // Count DANGER-level flags (red icons in the UI)
                    if (rLevel == "danger" || rLevel == "high") redFlagCount++
                }
                // 8269: on-token, confirmed named danger findings outrank a
                // positive liquidity quote or an otherwise permissive lane.
                // Paper reports the same blocked universe through 8223.
                confirmedRugCluster8269 = LiveRugCluster8269.refusal(providerFlags8269)
                if (confirmedRugCluster8269 != null) {
                    try {
                        PipelineHealthCollector.labelInc("RUGCHECK_DANGER_CLUSTER_SEEN_8269")
                        ForensicLogger.lifecycle("RUGCHECK_DANGER_CLUSTER_8269",
                            "mint=${mint.take(10)} symbol=$symbol result=$confirmedRugCluster8269 redFlags=$redFlagCount live=${!isPaperMode}")
                    } catch (_: Throwable) {}
                    if (!isPaperMode) hard.add(confirmedRugCluster8269!!)
                }
                // V5.0.4199 — wallet/Dex risk-overlay hardening. The runtime was
                // still buying tokens matching the exact red-sheet class shown by
                // the operator: "Large Amount of LP Unlocked" + low liquidity +
                // low holders / few LP providers. RugCheck sometimes exposes those
                // as named risk flags while omitting numeric markets[0].lpLockedPct,
                // so the later LP-lock hard block never fires and the generic
                // redFlagCount gate was softened whenever a route existed. In LIVE,
                // this combo is not merely unknown metadata — it is executable rug
                // authority. Hard-block it at the source; paper still learns.
                // V5.0.7384 — liquidity on a pump.fun bonding curve is held by the
                // program, not an LP a dev can pull; "LP unlocked" does not apply there.
                // V5.0.8881 — and so is a Meteora DBC / Raydium LaunchLab curve proven from its own account and vault
                // (CurveCustody8881). In LIVE a flagged coin with no pump.fun curve has its pool's custody read now, so this
                // report and the proof agree; the pool at the curve's own address is the curve, whatever its label.
                val onCurve7384 = try {
                    if (lpUnlockedRisk && !isPaperMode && !LiquidityOwnership8522.pumpCurveLive9007(mint)) {
                        val pool8881 = selectedPoolAddress8522.ifBlank { lpOwnership8522.pools.filter { it.depthUsd > 0.0 }.maxByOrNull { it.depthUsd }?.address.orEmpty() }
                        if (pool8881.isNotBlank()) com.lifecyclebot.engine.truth.CurveCustody8881.prove8881(mint, pool8881)
                    }
                    val (curveOn8881, curveAt8881) = LiquidityOwnership8522.activeCurve8881(mint, false)
                    curveOn8881 && lpOwnership8522.pools.none { !it.isCurve && it.address != curveAt8881 && it.depthUsd > 0.0 }
                } catch (_: Throwable) { false }
                if (onCurve7384) lpUnlockedRisk = false
                // V5.0.8937 — every pool with depth proven locked from its own accounts: the named unlocked finding is answered
                if (chainAll8937 && lpUnlockedRisk) {
                    lpUnlockedRisk = false
                    try { PipelineHealthCollector.labelInc("LP_UNLOCKED_FLAG_ANSWERED_BY_CHAIN_8937") } catch (_: Throwable) {}
                }
                if (lpUnlockedRisk && pumpLpAnswers9032(mint, "LP_UNLOCKED_FLAG_ANSWERED_PUMP_FUN_9032")) lpUnlockedRisk = false   // V5.0.9032
                if (lpUnlockedRisk && lpEstablished9894(mint, pairCreatedAtMs, "LP_UNLOCKED_FLAG_NOT_APPLIED_ESTABLISHED_9894")) lpUnlockedRisk = false   // V5.0.9894 (R900)
                if (lpUnlockedRisk && lpLockPct < 0.0) lpLockPct = 0.0
                val lpUnlockedRugCombo = lpUnlockedRisk &&
                    (lowLiquidityRisk || currentLiquidityUsd in 0.0..2_500.0) &&
                    (lowHolderRisk || lowLpProviderRisk || redFlagCount >= 4)
                if (lpUnlockedRugCombo && !isPaperMode && !pumpProofAwaits9352(mint, soft).also { if (it) penalty += 12 }) {   // V5.0.9352 — unanswered, not unlocked
                    hard.add("LP unlocked with low liquidity/holder/provider risk — live rug overlay block")
                    ErrorLogger.error(TAG, "🚫 LIVE_RUG_OVERLAY_BLOCK_4199: $symbol LP-unlocked + low-liq/holders/providers risk flags")
                    try { ForensicLogger.lifecycle("LIVE_RUG_OVERLAY_BLOCK_4199", "mint=${mint.take(10)} symbol=$symbol redFlags=$redFlagCount lpUnlocked=$lpUnlockedRisk lowLiq=$lowLiquidityRisk lowHolders=$lowHolderRisk lowLpProviders=$lowLpProviderRisk liq=${currentLiquidityUsd.toInt()} action=hard_block_live") } catch (_: Throwable) {}
                }
                // V5.0.6011 — TIGHTEN MANIPULATED_ONLY OVERLAY (Issue 3 RCA):
                // Prior condition fired on ANY single flag — including "unverified"
                // alone, which is true for nearly every fresh pump.fun launch. With
                // the MANIPULATED lane quarantined (V5.0.4588), this dead-ended
                // 27+ legitimate meme candidates per cycle because non-MANIP lanes
                // were forbidden while MANIP itself refused to trade. Correct:
                // require ≥2 manipulation signals OR (any 1 + redFlagCount≥3) so
                // truly manipulated tokens still get the overlay but ordinary
                // unverified memes route through STANDARD/MOONSHOT etc.
                val manipulationSignalCount = (if (singleHolderOwnershipRisk) 1 else 0) +
                    (if (unverifiedTokenRisk) 1 else 0) +
                    (if (highHolderConcentrationRisk) 1 else 0)
                val manipulatedOnlyOverlay4553 = manipulationSignalCount >= 2 ||
                    (redFlagCount >= 3 && manipulationSignalCount >= 1)
                // V5.0.6280 — FRESH PUMP.FUN LAUNCH EXEMPTION. At t=0 the
                // deployer is the only holder by definition and RugCheck
                // often stamps `singleHolder + concentration` on a launch
                // that has literally not had time to distribute. That
                // false-positive was flagging brand-new pump.fun tokens
                // out of every non-MANIP lane. Exempt tokens younger than
                // 15 minutes when redFlagCount is at most 2 AND
                // liquidity is real (>= $1500 — enough to filter
                // dust-scam launches). Older tokens or high-redFlag
                // tokens continue to trip the overlay unchanged.
                val ageMs4553 = if (pairCreatedAtMs > 0L) System.currentTimeMillis() - pairCreatedAtMs else Long.MAX_VALUE
                val freshLaunchExemption6280 = manipulatedOnlyOverlay4553 &&
                    ageMs4553 in 0L..(15L * 60_000L) &&
                    redFlagCount <= 2 &&
                    currentLiquidityUsd >= 1_500.0
                if (freshLaunchExemption6280) {
                    try {
                        ForensicLogger.lifecycle("MANIPULATED_ONLY_OVERLAY_FRESH_LAUNCH_EXEMPT_6280", "mint=${mint.take(10)} symbol=$symbol ageMs=$ageMs4553 redFlags=$redFlagCount singleHolder=$singleHolderOwnershipRisk liq=${currentLiquidityUsd.toInt()} action=allow_non_manip_lanes_fresh_launch")
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MANIPULATED_ONLY_OVERLAY_FRESH_LAUNCH_EXEMPT_6280")
                    } catch (_: Throwable) {}
                }
                if (manipulatedOnlyOverlay4553 && !isPaperMode && !freshLaunchExemption6280) {
                    soft.add("MANIPULATED_ONLY_OVERLAY_4553 singleHolder=$singleHolderOwnershipRisk unverified=$unverifiedTokenRisk holderConcentration=$highHolderConcentrationRisk redFlags=$redFlagCount" to 55)
                    penalty += 55
                    ErrorLogger.error(TAG, "🚫 MANIPULATED_ONLY_OVERLAY_4553: $symbol singleHolder=$singleHolderOwnershipRisk unverified=$unverifiedTokenRisk holderConcentration=$highHolderConcentrationRisk redFlags=$redFlagCount — non-MANIPULATED lanes forbidden")
                    try { ForensicLogger.lifecycle("MANIPULATED_ONLY_OVERLAY_4553", "mint=${mint.take(10)} symbol=$symbol singleHolder=$singleHolderOwnershipRisk unverified=$unverifiedTokenRisk holderConcentration=$highHolderConcentrationRisk redFlags=$redFlagCount action=manipulated_lane_only") } catch (_: Throwable) {}
                    // V5.0.6483 — do not persist learned lane pressure as an intake hard reject.
                }
                if (redFlagCount >= 5) {
                    // V5.9.648 — operator override: in PAPER mode, never hard-block on
                    // red-flag count. Demote to a strong soft penalty so the token still
                    // routes upstream for qualification and feeds learning data on
                    // outcome (rug vs survive). Real rugs in paper don't lose real SOL —
                    // they generate the exact training signal the bot needs to LEARN
                    // when red-flag-gated tokens actually fail. Hard block remains in
                    // live mode where the rug really costs money.
                    if (isPaperMode) {
                        soft.add("$redFlagCount critical risk flags (paper soft, learning data)" to 35)
                        penalty += 35
                        ErrorLogger.info(TAG, "⚠️ RED_FLAG_SOFT (paper): $symbol — $redFlagCount danger flags → +35 penalty, routing upstream for qualification")
                    } else {
                        // 8269: five or more independently confirmed danger
                        // findings are NOT made safe by a positive route quote.
                        // Live always refuses; paper is mirrored by 8223.
                        if (confirmedRugCluster8269 == null) hard.add(LiveRugCluster8269.FIVE_DANGER_REFUSAL)
                        ErrorLogger.error(TAG, "🚫 RED_FLAG_LIVE_HARD_BLOCK_8269: $symbol — $redFlagCount high/danger findings")
                    }
                }
            }

            val markets = rugcheck.optJSONArray("markets")
            if (markets != null && markets.length() > 0) {
                val market = if (selectedPoolAddress8522.isBlank()) primaryMarket7867(markets) else
                    (0 until markets.length()).mapNotNull { markets.optJSONObject(it) }.firstOrNull {
                        it.optString("pubkey", "").ifBlank { it.optString("address", "") } == selectedPoolAddress8522
                    }
                val lp = market?.optJSONObject("lp")
                // V5.0.7384 — a pump.fun bonding curve has no LP token to lock, and
                // rugcheck reports it as 0% locked. Read literally, that hard-blocked
                // every live curve launch ("LP only 0% locked"). A curve market leaves
                // the lock UNKNOWN (soft penalty); the migrated AMM pool (pump_fun_amm,
                // LP burned) is still read as reported.
                val curveMarket7384 = market?.optString("marketType", "").orEmpty().equals("pump_fun", ignoreCase = true)
                val providerLocked8937 = if (curveMarket7384) -1.0 else lp?.optDouble("lpLockedPct", -1.0) ?: -1.0
                // V5.0.8937 — the market's pool proven from its own accounts counts at the proven figure when that is higher
                val chain8937 = chainLocked8937[market?.let { m -> m.optString("pubkey", "").ifBlank { m.optString("address", "") } }.orEmpty()]
                val locked = LiquidityOwnership8522.lockedAt8937(providerLocked8937, chain8937?.lockedPct)
                if (chain8937 != null && locked > providerLocked8937 && providerLocked8937 < 70.0)
                    try { com.lifecyclebot.engine.truth.PoolLock8895.noteCorrected8937(chain8937, providerLocked8937) } catch (_: Throwable) {}
                if (curveMarket7384) {
                    try { PipelineHealthCollector.labelInc("LP_LOCK_CURVE_MARKET_UNKNOWN_7384") } catch (_: Throwable) {}
                }
                if (locked >= 0) {
                    // A numerical lock percentage from another/aggregated pool
                    // cannot erase the provider's named unlocked-LP finding.
                    // V5.0.8937 — unless every pool with depth is proven locked from its own accounts
                    lpLockPct = if (lpOwnership8522.explicitUnlocked && !chainAll8937) minOf(lpLockPct.takeIf { it >= 0.0 } ?: 0.0, locked) else locked
                }
            }

            val topHolders = rugcheck.optJSONObject("topHolders")
            if (topHolders != null) {
                val pct = topHolders.optDouble("top10Pct", -1.0)
                if (pct.isFinite() && pct >= 0 && !chainHoldersRead9358(mint, isPaperMode)) {   // V5.0.9358 — the chain read first
                    topHolderPct = pct
                    topHolderObservedAtMs8522 = rugcheckObservedAtMs8522
                    topHolderSource8522 = "RUGCHECK"
                }
            }

            // ═══════════════════════════════════════════════════════════════════════
            // V5.6.9c FIX: RC SCORING - SOFT PENALTIES ONLY (no hard blocks except 0)
            // 
            // PROBLEM: Scanner lets score >= 1 through to watchlist. TokenSafetyChecker
            // should NOT hard-block — it should apply penalties and let FDG decide.
            // 
            // NEW POLICY (all scores >= 1 get SOFT penalties, FDG decides):
            //   score=0: Confirmed dangerous → HARD BLOCK (both modes)
            //   score=1: Unknown/pending → +15 soft penalty
            //   score 2-4: Very risky → +40 soft penalty  
            //   score 5-9: Risky → +35 soft penalty
            //   score 10-24: Cautious → +30 soft penalty
            //   score 25+: Normal scaling
            // 
            // This ensures:
            // 1. Tokens make it to watchlist for full evaluation
            // 2. FDG can weigh all factors (liquidity, buy pressure, etc.)
            // 3. Only score=0 (confirmed rug) is auto-rejected
            // ═══════════════════════════════════════════════════════════════════════
            when {
                rcScore == 0 -> {
                    // Score 0 = CONFIRMED DANGEROUS - hard block in BOTH modes
                    hard.add("Rugcheck score 0/100 (CONFIRMED RUG RISK)")
                    ErrorLogger.error(TAG, "🚫 RC HARD BLOCK: $symbol score=0 (confirmed dangerous)")
                }
                rcScore == 1 -> {
                    // V5.9.495z33 — deterministic RC PENDING handling.
                    // Operator-reported conflict: same token logged as
                    // "RC PENDING — allowing for evaluation" AND
                    // "RC PENDING — +15 penalty". RugCheckPolicy
                    // resolves to exactly ONE state per call.
                    val rcState = com.lifecyclebot.engine.RugCheckPolicy.evaluate(
                        rcConfirmedSafe = false,
                        rcConfirmedRisky = false,
                        rcPending = true,
                        isPaperMode = isPaperMode,
                        // V5.9.605 — use high-trust upstream score. This was
                        // accidentally hardcoded to 0, so LIVE could never take
                        // the documented RC_PENDING high-score override path.
                        score = score,
                    )
                    val pen = com.lifecyclebot.engine.RugCheckPolicy.penaltyOrBlock(rcState)
                    when (rcState) {
                        com.lifecyclebot.engine.RugCheckPolicy.State.RC_PENDING_BLOCKED -> {
                            // V5.9.1561 — UNKNOWN/PENDING is not fatal. Never hard-block
                            // live only because Rugcheck is pending. Cache pending and apply
                            // a score penalty + size-shape hint; route/preflight still gate.
                            val p = RUGCHECK_PENDING_PENALTY
                            soft.add("Rugcheck pending (live risk penalty, no hard block)" to p)
                            soft.add("RUGCHECK_UNKNOWN_MAX_SIZE_MULT=${"%.2f".format(RUGCHECK_UNKNOWN_MAX_SIZE_MULT)}" to 0)
                            penalty += p
                            val existingDefer = deferred[policyKey8522]
                            if (existingDefer == null) {
                                deferred[policyKey8522] = System.currentTimeMillis() + RUGCHECK_PENDING_TTL_MS
                                ErrorLogger.warn(TAG, "⏳ RC_PENDING_LIVE_PENALTY: $symbol → -$p penalty, ttl=${RUGCHECK_PENDING_TTL_MS / 1000}s")
                            } else {
                                ErrorLogger.warn(TAG, "⏳ RC_PENDING_LIVE_PENALTY: $symbol → -$p penalty")
                            }
                        }
                        com.lifecyclebot.engine.RugCheckPolicy.State.RC_PENDING_ALLOWED_PAPER -> {
                            val p = pen ?: 5
                            soft.add("Rugcheck pending (paper learning)" to p)
                            penalty += p
                            ErrorLogger.info(TAG, "⏳ RC_PENDING_ALLOWED_PAPER: $symbol → +$p penalty")
                        }
                        com.lifecyclebot.engine.RugCheckPolicy.State.RC_PENDING_ALLOWED_LIVE_OVERRIDE -> {
                            val p = pen ?: 15
                            soft.add("Rugcheck pending (live high-conf override)" to p)
                            penalty += p
                            ErrorLogger.info(TAG, "⏳ RC_PENDING_ALLOWED_LIVE_OVERRIDE: $symbol → +$p penalty")
                        }
                        else -> {
                            // Should not happen for rcScore==1; fall through to
                            // the legacy +15 penalty so we never silently allow.
                            soft.add("Rugcheck score pending ($rcScore/100 = unknown)" to 15)
                            penalty += 15
                            ErrorLogger.info(TAG, "⏳ RC PENDING (fallback): $symbol → +15 penalty")
                        }
                    }
                }
                rcScore in 2..4 -> {
                    // Very risky - heavy soft penalty in both modes
                    soft.add("Rugcheck score $rcScore/100 (very risky)" to 40)
                    penalty += 40
                    ErrorLogger.warn(TAG, "⚠️ RC RISKY: $symbol score=$rcScore → +40 penalty")
                }
                rcScore in 5..9 -> {
                    // Risky - soft penalty in both modes
                    soft.add("Rugcheck score $rcScore/100 (risky)" to 35)
                    penalty += 35
                    ErrorLogger.warn(TAG, "⚠️ RC RISKY: $symbol score=$rcScore → +35 penalty")
                }
                rcScore in 10..24 -> {
                    soft.add("Rugcheck score risky ($rcScore/100)" to 30)
                    penalty += 30
                }
                rcScore in 25..39 -> {
                    soft.add("Rugcheck score low ($rcScore/100)" to 20)
                    penalty += 20
                }
                rcScore in 40..54 -> {
                    soft.add("Rugcheck score cautious ($rcScore/100)" to 15)
                    penalty += 15
                }
                rcScore in 55..69 -> {
                    soft.add("Rugcheck score borderline ($rcScore/100)" to 8)
                    penalty += 8
                }
                rcScore in 70..79 -> {
                    soft.add("Rugcheck score $rcScore/100 (moderate)" to 3)
                    penalty += 3
                }
            }
        }

        if (mintDisabled == null || freezeDisabled == null) {
            val rpcResult = checkMintFreezeViaRpc(mint)
            if (mintDisabled == null) mintDisabled = rpcResult.first
            if (freezeDisabled == null) freezeDisabled = rpcResult.second
        }

        // ── 2. Mint authority
        // V5.9.310: UNKNOWN ≠ SAFE in LIVE. Bernard's bot bought a token whose mint
        // status was unknown; turned out to have a freeze that locked his tokens.
        // V5.9.495o — operator: bot is silent live, every fresh launch
        // shows "Mint authority status UNKNOWN — refusing live buy until
        // verified". UNKNOWN is overwhelmingly an RPC race (the safety
        // checker fired before getMintAccount returned), not a real risk
        // signal. Per the gate-loosening directive (RC=1, $2K liq), demote
        // UNKNOWN to a soft penalty in live. Confirmed-ACTIVE authority
        // stays as a hard block — that IS a real signal.
        when (mintDisabled) {
            false -> {
                if (isPaperMode) {
                    soft.add("Mint authority ACTIVE (risky)" to 30)
                    penalty += 30
                } else {
                    hard.add("Mint authority is ACTIVE — devs can print new tokens")
                }
            }
            null -> {
                if (isPaperMode) {
                    soft.add("Mint authority status unknown" to 5)
                    penalty += 5
                } else {
                    soft.add("Mint authority UNKNOWN (RPC race)" to 10)
                    penalty += 10
                    ErrorLogger.info(TAG, "⚠️ MINT-AUTH UNKNOWN soft (live): $symbol — +10 penalty, not blocking")
                }
            }
            true -> Unit
        }

        // ── 3. Freeze authority — V5.9.495o: same UNKNOWN→soft demotion as mint authority above.
        when (freezeDisabled) {
            false -> {
                if (isPaperMode) {
                    soft.add("Freeze authority ACTIVE (risky)" to 30)
                    penalty += 30
                } else {
                    hard.add("Freeze authority is ACTIVE — devs can freeze your tokens")
                }
            }
            null -> {
                if (isPaperMode) {
                    soft.add("Freeze authority status unknown" to 5)
                    penalty += 5
                } else {
                    soft.add("Freeze authority UNKNOWN (RPC race)" to 10)
                    penalty += 10
                    ErrorLogger.info(TAG, "⚠️ FREEZE-AUTH UNKNOWN soft (live): $symbol — +10 penalty, not blocking")
                }
            }
            true -> Unit
        }

        // ── 4. LP lock — V5.9.310: HARDEN to 70% threshold in LIVE + UNKNOWN→BLOCK
        // V5.6.8 CRITICAL FIX: Unlocked liquidity should be HARD BLOCK in live mode!
        when {
            pumpLpAnswers9032(mint, "LP_LOCK_BAND_NOT_APPLIED_PUMP_FUN_9032") -> Unit   // V5.0.9032 — a pool's lock % is not this coin's LP question
            lpEstablished9894(mint, pairCreatedAtMs, "LP_LOCK_BAND_NOT_APPLIED_ESTABLISHED_9894") -> Unit   // V5.0.9894 (R900) — a fresh launch's question only
            lpLockPct < 0 || (lpLockPct == 0.0 &&
                pumpProofUnanswered9352(mint)) -> {   // V5.0.9352 — in flight (9290) or not yet answered
                // V5.9.495o — operator: was hard-blocking live on UNKNOWN
                // (RPC race). Demote to soft penalty in live; the LP-locked
                // % bands below still hard-block on actually-low locks.
                if (isPaperMode) {
                    soft.add("LP lock status unknown" to 8)
                    penalty += 8
                } else {
                    soft.add("LP lock UNKNOWN (RPC race)" to 12)
                    penalty += 12
                    ErrorLogger.info(TAG, "⚠️ LP-UNKNOWN soft (live): $symbol — +12 penalty, not blocking")
                }
            }
            lpLockPct < 30.0 -> {
                // V5.9.648 — operator override of V5.9.495z39's "block both modes"
                // policy. Operator: "rc score 1 and above $500 market cap and above
                // goes to upstream for qualification". The previous WCOR fix was
                // hard-blocking 100% of new pump.fun launches in paper because they
                // typically launch with 0% LP locked before migration. Real rugs in
                // paper don't burn real SOL — they generate the exact training data
                // the bot needs. Hard block remains in LIVE mode where 0% locked
                // genuinely means devs can pull liquidity instantly.
                if (isPaperMode) {
                    soft.add("LP only ${lpLockPct.toInt()}% locked (paper soft, learning data)" to 40)
                    penalty += 40
                    ErrorLogger.info(TAG, "⚠️ LP_LOCK_SOFT (paper): $symbol ${lpLockPct.toInt()}% locked → +40 penalty, routing upstream for qualification")
                } else if (lpBand9163(mint, lpLockPct.toInt(), 40, soft)) { penalty += 40 } else {   // V5.0.9163 — LP record pays
                    hard.add("LP only ${lpLockPct.toInt()}% locked — EXTREME RUG RISK, devs can pull liquidity instantly")
                    ErrorLogger.error(TAG, "🚫 LP HARD BLOCK (live): $symbol only ${lpLockPct.toInt()}% locked — blocking to prevent rug")
                }
            }
            lpLockPct < 70.0 -> {
                // V5.9.310: was <50% live block, now <70% live block (Bernard's loss was at ~60% locked)
                if (isPaperMode) {
                    soft.add("LP only ${lpLockPct.toInt()}% locked (HIGH rug risk)" to 25)
                    penalty += 25
                } else if (lpBand9163(mint, lpLockPct.toInt(), 25, soft)) { penalty += 25 } else {   // V5.0.9163 — LP record pays
                    hard.add("LP only ${lpLockPct.toInt()}% locked — needs ≥70% locked for live buy")
                    ErrorLogger.error(TAG, "🚫 LP HARD BLOCK (live): $symbol ${lpLockPct.toInt()}% < 70% threshold")
                }
            }
            lpLockPct < 90.0 -> {
                soft.add("LP ${lpLockPct.toInt()}% locked" to 5)
                penalty += 5
            }
        }

        // ── 4b. V5.9.310: NEW — Liquidity hard floor for LIVE mode.
        // Bernard report: 'Its buying low volume rugs. They just vanish'. Adding hard
        // floor so live mode CANNOT buy a microcap that can rug or get sandwiched.
        // V5.9.495n — operator: "live gate needs to come down to rc 1 and
        // $2000 its not trading good tokens because of this". Live floor
        // dropped from $5K → $2K so fresh launches with $2-5K liquidity
        // (the typical pump.fun graduation zone) are no longer hard-blocked
        // here. Sub-trader floors + TradeAuthorizer GATE 3 still enforce
        // the $2K minimum.
        if (!isPaperMode) {
            // V5.9.1567 — DOCTRINE OF PARITY: Live = Paper Twin. The previous
            // V5.9.1523 "controlled live band" penalty (28/20/12 size-reduce
            // soft penalty between $150–$1200, and +6 penalty between
            // $1200–$2000) violated the doctrine: paper takes the trade
            // unpenalized, live takes the same trade with a 28-point penalty
            // that immediately cuts executor sizing and pushes the candidate
            // below the FDG approval threshold. Tape proved this single
            // live-only band was the dominant blocker of the fresh pump.fun
            // graduation universe ($1.2–2.0K liquidity). REMOVED.
            //
            // Kept (legitimate physical exit-safety constraints, NOT
            // artificial choke):
            //   • MIN_EXECUTABLE_LIQ_USD = $150 hard block — below this a
            //     0.01 SOL exit cannot route at all.
            //   • Liquidity UNKNOWN hard block — refusing to buy when we
            //     literally cannot price exit risk.
            // Liquidity / score is still penalized via the standard
            // mode-agnostic safety branches above (LP lock, rugcheck, holder
            // concentration, etc.); none of those are changed.
            val MIN_EXECUTABLE_LIQ_USD = 150.0
            when {
                currentLiquidityUsd == 0.0 -> {
                    soft.add("Liquidity unknown pending canonical TokenMap hydration — no hard zero until provider quorum" to 10)
                    penalty += 10
                    ErrorLogger.warn(TAG, "⏳ TOKEN_MAP_PENDING (live): $symbol raw liq=0.0 — hydrate route before classifying zero liquidity")
                    try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${mint.take(10)} symbol=$symbol decision=PENDING reason=LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP source=TokenSafetyChecker liveEligible=false action=hydrate_not_zero_liquidity") } catch (_: Throwable) {}
                }
                currentLiquidityUsd > 0.0 && currentLiquidityUsd < MIN_EXECUTABLE_LIQ_USD -> {
                    soft.add("Low but nonzero liquidity \$${currentLiquidityUsd.toInt()} — quote/size validation required" to 12)
                    penalty += 12
                    ErrorLogger.warn(TAG, "📉 LIQ PENALTY_ONLY (live): $symbol \$${currentLiquidityUsd.toInt()} < \$${MIN_EXECUTABLE_LIQ_USD.toInt()} — let executor quote/size validate")
                    try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${mint.take(10)} symbol=$symbol decision=PENALTY_ONLY reason=LOW_LIQUIDITY_SIZE_REDUCED source=TokenSafetyChecker liveEligible=true") } catch (_: Throwable) {}
                }
                currentLiquidityUsd < 0.0 -> {
                    soft.add("Liquidity unknown — quote/size validation required" to 10)
                    penalty += 10
                    try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${mint.take(10)} symbol=$symbol decision=PENALTY_ONLY reason=LIQUIDITY_UNKNOWN source=TokenSafetyChecker liveEligible=true") } catch (_: Throwable) {}
                }
            }
        }

        // V5.0.7379 — rugcheck has no top-holder figure for many fresh launches (and
        // Birdeye is dead); read it from chain, counting only wallet owners so the
        // bonding curve and pool vaults are not mistaken for whales.
        if (topHolderPct < 0) {
            holderNow9796(mint, isPaperMode)?.let {   // V5.0.9796 (R258) — from the cache, else asked for behind this check
                topHolderPct = it.pct
                topHolderObservedAtMs8522 = it.observedAtMs
                topHolderSource8522 = "RPC_TOP10"
            }
        }

        // ── 5. Holder concentration
        // V5.9.495z39 — WCOR FIX: >80% top holder concentration = HARD BLOCK in both modes.
        // Previously this was only a soft +20 penalty. WCOR had 80%+ concentration and
        // sailed through — one whale can rug at any moment with that ownership. No token
        // with >80% concentration has a legitimate use case for entry.
        when {
            topHolderPct < 0 -> Unit
            topHolderPct > 80.0 -> {
                hard.add("Top holders own ${topHolderPct.toInt()}% of supply — single wallet can rug instantly")
                ErrorLogger.error(TAG, "🚫 TOP_HOLDER HARD BLOCK: $symbol ${topHolderPct.toInt()}% > 80% threshold")
            }
            topHolderPct > 60.0 -> {
                soft.add("Top holders concentrated (${topHolderPct.toInt()}%)" to 20)
                penalty += 20
            }
            topHolderPct > 40.0 -> {
                soft.add("Top holders moderate (${topHolderPct.toInt()}%)" to 10)
                penalty += 10
            }
        }

        // ── 6. Age
        val ageMinutes = if (pairCreatedAtMs > 0) {
            (System.currentTimeMillis() - pairCreatedAtMs) / 60_000.0
        } else {
            -1.0
        }

        // ── 7. Name duplicate detection
        val nameFlag = checkNameDuplicate(symbol, name, mint)
        when {
            nameFlag.startsWith("HARD:") -> {
                val msg = nameFlag.removePrefix("HARD: ")
                // V5.0.3844 — duplicate/reused symbol/name history is not an
                // exact mint malicious proof. Penalize instead of hard-blocking.
                soft.add(msg to 25)
                penalty += 25
                try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${mint.take(10)} symbol=$symbol decision=PENALTY_ONLY reason=DUPLICATE_SYMBOL_NAME source=TokenSafetyChecker liveEligible=true") } catch (_: Throwable) {}
            }
            nameFlag.startsWith("SOFT:") -> {
                val msg = nameFlag.removePrefix("SOFT: ")
                soft.add(msg to 25)
                penalty += 25
            }
        }

        // ── 8. ScalingMode tier gates
        if (mint !in WHITELISTED_MINTS) {
            val solPxSc = WalletManager.lastKnownSolPrice
            val trsUsdSc = TreasuryManager.treasurySol * solPxSc
            val sTier = ScalingMode.activeTier(trsUsdSc)

            if (rcScore in 0..99 && rcScore < sTier.minRugcheckScore) {
                if (!(isPaperMode && rcScore in 0..9)) {
                    soft.add("Rugcheck $rcScore below tier min ${sTier.minRugcheckScore}" to 15)
                    penalty += 15
                }
            }

            if (sTier.requireLpLock90 && lpLockPct in 0.0..89.9) {
                soft.add("LP ${lpLockPct.toInt()}% — ${sTier.label} prefers 90%+" to 10)
                penalty += 10
            }

            if (sTier.requireTopHolder30 && topHolderPct > 30.0) {
                soft.add("Top10 ${topHolderPct.toInt()}% — ${sTier.label} prefers <30%" to 10)
                penalty += 10
            }
        }

        // ── 9. Bundle evidence
        // V5.0.7431 — holder concentration is NOT first-block bundle evidence.
        //
        // The old code passed topHolderPct into BundleDetector.quickRiskCheck as
        // firstBlockSupplyPct, hardcoded firstBlockBuyers=5, then wrote the same
        // topHolderPct back to SafetyReport.firstBlockSupplyPct. That made one
        // holder metric masquerade as DEV_BUNDLE/MIXED evidence and be consumed
        // again by V3, style routing and canonical learning.
        //
        // Until a real first-block BundleDetector analysis is supplied by a
        // background producer, bundle fields stay UNKNOWN. Holder concentration
        // remains represented once through topHolderPct and its existing safety
        // penalties.
        // V5.0.7763 — that producer now exists: BundleDetector's own first-block
        // analysis (Helius), requested in the background and read here once cached.
        val bundle7763 = try { BundleDetector.cachedFresh7763(mint) } catch (_: Throwable) { null }
        // V5.0.7881 — the analysis reads the token's latest 80 transactions, which
        // contain its launch block only while it is young; past ~30 minutes every
        // 100-credit call returned a first block that was not the first block.
        // V5.0.7885 — and only while the Cortex measures first-block evidence as paying.
        // V5.0.8187 — never for a coin already hard-blocked: its decisions are unexecutable, so the Cortex neither grades nor
        // uses the first-block vote there (BUNDLE_SCAN was 43.3k of 65.9k credits on 5.0.8175).
        if (bundle7763 == null && ageMinutes <= BundleDetector.LAUNCH_VISIBLE_MINUTES_7881 && hard.isEmpty() &&
            com.lifecyclebot.engine.cortex.Cortex7885.enrichmentWorth(com.lifecyclebot.engine.cortex.CortexVoters7885.FIRST_BLOCK_SUPPLY)) {
            // V5.0.8418 — scanned only once the coin reaches scoring (BundleScanScope8418): deferred until then.
            try { BundleScanScope8418.requestOrDefer8418(mint, symbol, cfg().heliusApiKey) } catch (_: Throwable) {}
        }
        val bundleRisk = bundle7763?.bundleRisk?.name ?: "UNKNOWN"
        val bundleType = bundle7763?.bundleType?.name ?: "NONE"
        val bundleRecommendation = bundle7763?.recommendation ?: "UNKNOWN"
        val bundleReason = bundle7763?.reason ?: "No canonical first-block bundle observation available"
        val firstBlockSupplyPct = bundle7763?.firstBlockSupplyPct ?: -1.0
        val firstBlockBuyers = bundle7763?.firstBlockBuyers ?: -1
        try {
            PipelineHealthCollector.labelInc(if (bundle7763 != null) "BUNDLE_EVIDENCE_OBSERVED_7763" else "BUNDLE_EVIDENCE_UNOBSERVED_7431")
        } catch (_: Throwable) {}

        val tier = when {
            hard.isNotEmpty() -> SafetyTier.HARD_BLOCK
            penalty > 30 -> SafetyTier.CAUTION
            else -> SafetyTier.SAFE
        }

        val summary = buildSummary(tier, hard, soft, rcScore, ageMinutes)

        if (tier == SafetyTier.HARD_BLOCK) {
            try {
                ForensicLogger.lifecycle(
                    "BUY_GATE_DECISION",
                    "mint=${mint.take(10)} symbol=$symbol decision=HARD_BLOCK reason=${(hard.firstOrNull() ?: "unknown").take(140)} source=TokenSafetyChecker liveEligible=false",
                )
            } catch (_: Throwable) {}
        }

        val observed = SafetyReport(
            tier = tier,
            hardBlockReasons = hard,
            softPenalties = soft,
            entryScorePenalty = penalty,
            rugcheckScore = rcScore,
            mintAuthorityDisabled = mintDisabled,
            freezeAuthorityDisabled = freezeDisabled,
            lpLockPct = lpLockPct,
            topHolderPct = topHolderPct,
            tokenAgeMinutes = ageMinutes,
            nameFlag = nameFlag,
            summary = summary,
            checkedAt = rugcheckObservedAtMs8522,
            bundleRisk = bundleRisk,
            bundleType = bundleType,
            firstBlockSupplyPct = firstBlockSupplyPct,
            firstBlockBuyers = firstBlockBuyers,
            bundleRecommendation = bundleRecommendation,
            bundleReason = bundleReason,
            rugcheckStatus = rugcheckStatus,
            liqConfirmed = liqConfirmed,
            liqEstimated = liqEstimated,
            dataConflictFlag = dataConflictFlag,
            dataConflictReason = dataConflictReason,
            rugcheckTimeoutPenalty = rugcheckTimeoutPenalty,
            confirmedWalletRiskCluster8269 = confirmedRugCluster8269 != null,
            lpOwnership8522 = lpOwnership8522,
            evaluatedForPaper8522 = isPaperMode,
            evaluatedPool8522 = selectedPoolAddress8522,
            liquidityObservedUsd8522 = currentLiquidityUsd.takeIf { it.isFinite() && it >= 0.0 } ?: -1.0,
            liquidityObservedAtMs8522 = liquidityObservedAtMs8522,
            liquidityObservedPool8522 = selectedPoolAddress8522,
            topHolderObservedAtMs8522 = topHolderObservedAtMs8522,
            topHolderSource8522 = topHolderSource8522,
        )

        val report = publishSafety(cache, mint, observed, System.currentTimeMillis())
        try { TicketRetry8327.onProofLanded8330(mint) } catch (_: Throwable) {}  // V5.0.8330 — a proof-held ticket resumes now
        ourLock.publish(report)
        if (report === observed) recordLpLockPct(mint, lpLockPct, observed.checkedAt)
        // V5.9.651 — forensic gate result for SafetyChecker. Operator can grep
        // "🧬[SAFETY]" to see every safety verdict in one place: which symbol,
        // allow/deny, hard reasons, soft reasons, total penalty.
        try {
            val allow = report.hardBlockReasons.isEmpty()
            val reason = if (allow) {
                "soft=${report.softPenalties.size} pen=${report.entryScorePenalty} rcScore=${report.rugcheckScore} liq=\$${currentLiquidityUsd.toInt()}"
            } else {
                "HARD=${report.hardBlockReasons.joinToString("|").take(120)} pen=${report.entryScorePenalty}"
            }
            ForensicLogger.gate(ForensicLogger.PHASE.SAFETY, symbol, allow, reason)
        } catch (_: Throwable) {}
        return report

        } finally {
            // A timeout fallback cannot remove another owner's registration.
            inFlight.remove(policyKey8522, ourLock)
            ourLock.finish()
        }
    }

    private fun fetchRugcheck(mint: String): JSONObject? {
        // V5.0.9729 — the mint account is read beside RugCheck, not after it: the opinion and the authority check that follow join this
        // read (one ask a coin, OnChainMintAuthorityProof7248), so a slow RugCheck no longer adds its wait to the chain's.
        com.lifecyclebot.engine.truth.HedgedAsk9729.beside { checkMintFreezeViaRpc(mint) }
        val url = "https://api.rugcheck.xyz/v1/tokens/$mint/report"
        val maxRetries = 3
        val retryDelayMs = 500L
        // V5.0.7819 §RUGCHECK_HAD_NO_WALL_CLOCK (Field Manual L240). The first
        // safety check runs synchronously inside the supervisor worker
        // (processTokenCycle, 15s SUPERVISOR_WORKER_TIMEOUT_MS). Each attempt here
        // could take connect 8s + read 10s, three attempts plus sleeps: ~55s for
        // one hung host, which is a worker timeout by construction (117 in the
        // 5.0.7813 snapshot). Fast failures (5xx/429/empty) still get their
        // retries; a further attempt only starts while budget remains. Running
        // out is the existing rugcheck TIMEOUT outcome (penalty / PENDING_REVIEW
        // in live) and the report re-checks on its normal staleness.
        val startedAt7819 = System.currentTimeMillis()
        // V5.0.8471 — a fresh mint RugCheck has not indexed answers 400 {"error":"not found"} (or 404): that was retried three
        // times as a failure on every safety pass and filed as a timeout. It is now one ask, then re-asked after a minute;
        // the live door judges such a coin on our own on-chain proofs (PreTradeHardGate.chainProvenRugcheckSubstitute8471).
        if (RugcheckScore8399.notIndexedRecently8471(mint, startedAt7819)) return null
        // V5.0.9074 — no call while a rate limit's back-off stands (RugcheckScore8399.backingOff9074)
        if (RugcheckScore8399.backingOff9074(startedAt7819)) return null
        // V5.0.9111 — the full report is failing on the server: its summary carries the score and findings the door reads
        if (RugcheckScore8399.reportDown9111(startedAt7819)) return fetchRugcheckSummary9111(mint)

        repeat(maxRetries) { attempt ->
            if (attempt > 0 && rugcheckBudgetSpent7819(startedAt7819)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("RUGCHECK_TOTAL_BUDGET_EXHAUSTED_7819") } catch (_: Throwable) {}
                return null
            }
            try {
                if (attempt > 0 && RugcheckScore8399.backingOff9074(System.currentTimeMillis())) return null
                val requestStartedMs = System.currentTimeMillis()
                val (code8471, raw8471) = getWithCode8471(url)
                val parsed9074 = code8471 in 200..299 && raw8471 != null &&
                    (raw8471.contains("\"score\"") || raw8471.contains("\"score_normalised\""))
                // V5.0.9074 — every answer counted by outcome; a 429 is not retried inside this check
                // V5.0.9111 — nor a run of server failures: the summary is asked once instead
                if (RugcheckScore8399.noteCall9074(code8471, parsed9074, System.currentTimeMillis(), requestStartedMs))
                    return if (RugcheckScore8399.serverFailure9111(code8471)) fetchRugcheckSummary9111(mint) else null
                if (RugcheckScore8399.notIndexed8471(code8471, raw8471)) {
                    RugcheckScore8399.noteNotIndexed8471(mint, System.currentTimeMillis())
                    return null
                }
                // Only a confirmed not-indexed response can enter the chain-substitute path.
                // Retrying an identical non-transient client error here occupies a decision worker.
                if (code8471 in 400..499 && code8471 != 408) return null
                val body = raw8471.takeIf { code8471 in 200..299 }
                if (body != null) {
                    val json = JSONObject(body)
                    if (json.has("score") || json.has("score_normalised")) {
                        if (attempt > 0) {
                            ErrorLogger.info(TAG, "Rugcheck success on retry ${attempt + 1} for ${mint.take(12)}")
                        }
                        return json
                    }
                }

                if (attempt < maxRetries - 1) {
                    ErrorLogger.debug(TAG, "Rugcheck attempt ${attempt + 1}/$maxRetries failed for ${mint.take(12)}, retrying...")
                    Thread.sleep(retryDelayMs)
                }
            } catch (e: Exception) {
                if (attempt < maxRetries - 1) {
                    ErrorLogger.debug(TAG, "Rugcheck attempt ${attempt + 1}/$maxRetries error: ${e.message?.take(40)}, retrying...")
                    Thread.sleep(retryDelayMs)
                } else {
                    ErrorLogger.warn(TAG, "Rugcheck failed after $maxRetries attempts for ${mint.take(12)}: ${e.message?.take(40)}")
                }
            }
        }

        ErrorLogger.warn(TAG, "Rugcheck exhausted $maxRetries retries for ${mint.take(12)}")
        return null
    }

    /**
     * V5.0.9111 — RugCheck's summary of [mint] (score, normalised score, risk list, LP lock share), asked once when the full
     * report is failing on the server. Null when it is backed off, fails or carries no score. The door reads it exactly as
     * it reads a full report: RugcheckScore8399.reportSafety8418 and LiquidityOwnership8522.parse use the same fields, and
     * a report without holders or markets leaves those proofs to their own chain reads.
     */
    private fun fetchRugcheckSummary9111(mint: String): JSONObject? {
        val now = System.currentTimeMillis()
        if (RugcheckScore8399.summaryDown9111(now)) return null
        val (code, raw) = getWithCode8471("https://api.rugcheck.xyz/v1/tokens/$mint/report/summary")
        val parsed = code in 200..299 && raw != null && (raw.contains("\"score\"") || raw.contains("\"score_normalised\""))
        RugcheckScore8399.noteSummary9111(code, parsed, System.currentTimeMillis())
        if (RugcheckScore8399.notIndexed8471(code, raw)) { RugcheckScore8399.noteNotIndexed8471(mint, System.currentTimeMillis()); return null }
        if (!parsed) return null
        return try { JSONObject(raw!!).takeIf { it.has("score") || it.has("score_normalised") } } catch (_: Throwable) { null }
    }

    private fun checkMintFreezeViaRpc(mint: String): Pair<Boolean?, Boolean?> {
        // V5.0.8310 — a live prospect / proof-deferred buy reads its mint Helius-first (one getAccountInfo jsonParsed: mint +
        // freeze authority, token program, Token-2022 extensions, supply) instead of the public-first scan ladder.
        val proof = (if (SafetyProofPriority8310.heliusFirst8310(mint)) com.lifecyclebot.engine.truth.OnChainMintAuthorityProof7248.resolve(mint, liveGate8094 = true)
            else com.lifecyclebot.engine.truth.OnChainMintAuthorityProof7248.resolve(mint))
            ?: return Pair(null, null)
        return Pair(proof.mintAuthorityDisabled, proof.freezeAuthorityDisabled)
    }

    private fun checkNameDuplicate(symbol: String, name: String, mint: String = ""): String {
        if (mint.isNotBlank() && mint in WHITELISTED_MINTS) {
            return ""
        }

        val nameLower = name.lowercase().trim()

        for (indicator in CLONE_INDICATOR_NAMES) {
            if (nameLower.contains(indicator)) {
                return "SOFT: Name contains suspicious pattern: \"$indicator\""
            }
        }

        for (pattern in CLONE_PATTERNS) {
            if (pattern.containsMatchIn(nameLower)) {
                return "SOFT: Name contains clone pattern: \"${pattern.pattern}\""
            }
        }

        return ""
    }

    @Suppress("unused")
    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxLen = maxOf(a.length, b.length)
        return 1.0 - levenshtein(a, b).toDouble() / maxLen
    }

    @Suppress("unused")
    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j

        for (i in 1..a.length) {
            for (j in 1..b.length) {
                dp[i][j] = if (a[i - 1] == b[j - 1]) {
                    dp[i - 1][j - 1]
                } else {
                    1 + minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
                }
            }
        }
        return dp[a.length][b.length]
    }

    private fun buildSummary(
        tier: SafetyTier,
        hard: List<String>,
        soft: List<Pair<String, Int>>,
        rcScore: Int,
        ageMinutes: Double = -1.0,
    ): String {
        val ageStr = when {
            ageMinutes < 0 -> ""
            ageMinutes < 60 -> " | ${ageMinutes.toInt()}m old"
            ageMinutes < 1440 -> " | ${(ageMinutes / 60).toInt()}h old"
            else -> " | ${(ageMinutes / 1440).toInt()}d old"
        }

        return when (tier) {
            SafetyTier.HARD_BLOCK -> "🚫 BLOCKED: ${hard.firstOrNull() ?: "unknown"}"
            SafetyTier.CAUTION -> {
                val top = soft.sortedByDescending { it.second }
                    .take(2)
                    .joinToString(", ") { it.first }
                val rc = if (rcScore >= 0) " RC:$rcScore" else ""
                "⚠️ CAUTION$rc$ageStr — $top"
            }
            SafetyTier.SAFE -> {
                val rc = if (rcScore >= 0) " RC:$rcScore/100" else ""
                "✅ SAFE$rc$ageStr"
            }
        }
    }

    /**
     * V5.0.8937 §THE_LOCK_IS_THE_POOLS_OWN — LIVE: the provider's pools that their own accounts prove 70 %+ locked or burned
     * (PoolLock8895: PumpSwap / Raydium AMM v4 + CPMM / Meteora DAMM v2 + DLMM), by address. Such a pool counts at that figure
     * over the provider's lower one for the same pool; a pool the provider puts under 70 % (or any pool with depth under its
     * named unlocked finding) that the chain has not proven is read now, and its proof re-makes this report
     * (PoolLock8895.store). Only a higher, proven figure replaces the provider's: the reader counts burned / protocol-locked LP
     * and no third-party locker, so its lower figure never blocks. Paper: none.
     */
    private fun chainLocks8937(mint: String, evidence: LiquidityOwnership8522.Evidence, isPaperMode: Boolean):
        Map<String, com.lifecyclebot.engine.truth.PoolLock8895.Lock8895> {
        if (isPaperMode) return emptyMap()
        return try {
            val ordinary = evidence.pools.filter { !it.isCurve && it.address.isNotBlank() }
            val proven = ordinary.mapNotNull { p -> com.lifecyclebot.engine.truth.PoolLock8895.reportProof8937(mint, p.address)?.let { p.address to it } }.toMap()
            com.lifecyclebot.engine.truth.PoolLock8895.requestForReport9728(mint, ordinary
                .filter { it.address !in proven && (it.lockedPct in 0.0..69.999 || (evidence.explicitUnlocked && it.depthUsd > 0.0)) }
                .map { it.address to it.depthUsd })
            proven
        } catch (_: Throwable) { emptyMap() }
    }

    /** V5.0.8471 — the HTTP status with the body (-1 when the call failed): RugCheck's not-indexed answer is a 400 / 404. */
    private fun getWithCode8471(url: String): Pair<Int, String?> = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AATE/1.0")
            .header("Accept", "application/json")
            .build()
        http.newCall(req).execute().use { resp ->
            // V5.0.9515 — RugCheck's own Retry-After extends its back-off (RugcheckScore8399.noteRetryAfter9515)
            RugcheckScore8399.noteRetryAfter9515(resp.code, resp.header("Retry-After"), System.currentTimeMillis())
            resp.code to resp.body?.string()
        }
    } catch (_: Exception) {
        -1 to null
    }

    private fun post(url: String, body: String): String? = try {
        val mediaType = "application/json".toMediaType()
        val rb = body.toRequestBody(mediaType)

        val req = Request.Builder()
            .url(url)
            .post(rb)
            .header("Content-Type", "application/json")
            .build()

        http.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (_: Exception) {
        null
    }
    /** V5.0.9163 — LIVE: the LP lock band is a penalty for a paying-cell coin while its LP record proves (LpStateRecord8725). */
    private fun lpBand9163(mint: String, lockedPct: Int, penalty: Int, soft: MutableList<Pair<String, Int>>): Boolean = try {
        com.lifecyclebot.engine.truth.LpStateRecord8725.safetyBandLifted9163(mint).also {
            if (it) { soft.add("LP only $lockedPct% locked (LP record pays, 9163)" to penalty); PipelineHealthCollector.labelInc("LP_BAND_LIFTED_BY_RECORD_9163") }
        } || lpBandPocket9178(mint, lockedPct, penalty, soft)
    } catch (_: Throwable) { false }

    /** V5.0.9178 — a coin of the measured READY pocket's shape: the band is a penalty; the buy door's LP rule decides (ReadyPocket9161). */
    private fun lpBandPocket9178(mint: String, lockedPct: Int, penalty: Int, soft: MutableList<Pair<String, Int>>): Boolean =
        com.lifecyclebot.engine.truth.ReadyPocket9161.pocketShape9178(mint).also {
            if (it) { soft.add("LP only $lockedPct% locked (pocket shape: the buy door decides, 9178)" to penalty); PipelineHealthCollector.labelInc("LP_BAND_DEFERRED_TO_DOOR_9178") }
        }
}

/**
 * V5.0.7867 — the market whose LP lock decides rug risk is the token's DEEPEST
 * pool (largest base+quote USD in rugcheck's lp block), not whichever market
 * rugcheck happens to list first. A shallow side pool reported as 0% locked was
 * hard-blocking live entries whose main pool LP is burned, while a dev can only
 * pull what sits in the side pool. Falls back to markets[0] when no market
 * carries a USD depth.
 */
internal fun primaryMarket7867(markets: org.json.JSONArray): JSONObject? {
    fun depth(m: JSONObject): Double = m.optJSONObject("lp")?.let { lp ->
        listOf(lp.optDouble("baseUSD", 0.0), lp.optDouble("quoteUSD", 0.0)).filter { it.isFinite() }.sum()
    } ?: 0.0
    val deepest = (0 until markets.length()).mapNotNull { markets.optJSONObject(it) }.maxByOrNull { depth(it) }
    return if (deepest != null && depth(deepest) > 0.0) deepest else markets.optJSONObject(0)
}
