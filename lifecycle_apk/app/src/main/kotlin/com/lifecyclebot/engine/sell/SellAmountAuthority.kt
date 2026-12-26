package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.network.SolanaWallet
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.9.495z43 — operator spec item A.
 *
 * Single source of truth for "how many tokens does the wallet currently hold
 * for this mint?". Replaces the scattered logic that conflated
 * "RPC empty map" with "wallet has zero tokens" and "cached tracker balance"
 * with "verified live balance".
 *
 * Resolution order (per operator spec):
 *   1. Direct getAccountInfo on the parsed token account for exact mint+owner.
 *   2. getTokenAccountsByOwner filtered by mint, jsonParsed.
 *   3. Recent TX_PARSE balance ONLY if tied to the same buy signature and
 *      still within a safe freshness window (< 90s).
 *
 * Outcomes are explicit: CONFIRMED(raw) / ZERO / UNKNOWN. UNKNOWN MUST be
 * treated as "do nothing, schedule retry" — never as ZERO.
 *
 * The cache stored here is read-only from the perspective of sell sizing —
 * cached balance is NEVER used to sell more than the caller's intendedUiQty.
 * Cached tracker balance is also never the FIRST source; it is at best a
 * recent confirmation, never a substitute for an on-chain read.
 */
object SellAmountAuthority {

    private const val TAG = "SellAmountAuthority"
    private const val FRESH_TX_PARSE_MS = 90_000L
    // V5.0.3711 — emergency exits may use buy-tied TX_PARSE longer than
    // discretionary exits. Helius/Jupiter token-account indexing can return an
    // empty map for minutes while a live meme is dumping; a STRICT_SL /
    // CATASTROPHE full exit must attempt the Jupiter exact-in raw amount instead
    // of silently requeueing until the stop is worthless.
    private const val EMERGENCY_TX_PARSE_MS = 10 * 60_000L
    // V5.0.3735 — profit-protect sells are also time-critical. Reports showed
    // PARTIAL_TAKE_PROFIT / capital_recovery sell stacks starting while RPC token
    // accounts were still empty/lagged, then queueing forever with EXEC_LIVE_SELL_OK=0.
    // Use the buy-verified TX_PARSE amount during the same 10m post-buy indexing gap,
    // but only for explicit profit-protection/capital-recovery reasons and never when
    // RPC positively returns a non-empty map missing the mint (that remains ZERO).
    private const val PROFIT_PROTECT_TX_PARSE_MS = 10 * 60_000L
    private const val PROOF_READY_CACHE_MS = 45_000L

    sealed class Resolution {
        data class Confirmed(
            val rawAmount: BigInteger,
            val decimals: Int,
            val source: Source,
        ) : Resolution()

        data class Zero(val source: Source) : Resolution()
        object Unknown : Resolution()
    }

    enum class Source { ACCOUNT_INFO, TOKEN_ACCOUNTS_BY_OWNER, TX_META_OWNER_DELTA, BALANCE_PROOF_POLLER, WALLET_SNAPSHOT_EMERGENCY_7730, MULTI_PROVIDER_8144 }

    /**
     * V5.0.8144 — a fresh (15 s) owner+mint read from distinct RPC providers that found the tokens
     * (SellRouteProbe8144). Not single-use like the poller's proof-ready entry: every processor plan of the same
     * sell (PumpPortal, Jupiter, Raydium, rescue) may size from it while it is fresh.
     */
    private fun multiProviderHeld8144(mint: String, wallet: SolanaWallet?): Resolution.Confirmed? {
        val v = try { SellRouteProbe8144.cachedBalance8144(wallet?.publicKeyB58.orEmpty(), mint) } catch (_: Throwable) { null } ?: return null
        if (!SellRouteProbe8144.held8144(v)) return null
        return Resolution.Confirmed(v.raw, v.decimals, Source.MULTI_PROVIDER_8144)
    }

    // V5.0.7730 §A_STOP_THAT_WAITS_FOR_PROOF_IS_NOT_A_STOP.
    //
    // 5.0.7729: an adopted WALLET_RECOVERED row (26VurL, cost 0.162 SOL) fired
    // RAPID_CATASTROPHE_STOP 34 times and TICK_CATASTROPHIC_CONFIRMED 15 times
    // and sold once, at -75% (0.039 SOL back, -0.124 SOL: nine tenths of the
    // session's loss). Every trigger landed while the live token read was
    // indeterminate (solana_rpc public rungs 25% / 0%, WALLET_TOKEN_READ_
    // INDETERMINATE=59), so resolveForExit returned Unknown, the close lease
    // was released, and the poller waited for a read the RPC would not give.
    //
    // The wallet had ALREADY been read, completely, by the reconciler: the
    // adoption itself came from WalletAccountCache (a two-program snapshot
    // that WalletSnapshotCompleteness7140 marked complete). For an EMERGENCY
    // exit that snapshot, while younger than the same ten minutes the
    // emergency TX_PARSE window allows, is current wallet truth. A quantity
    // the wallet no longer holds fails simulation and costs a retry, not
    // capital; a quantity the wallet does hold stops the bleed. Discretionary
    // and profit-protect sells are unchanged: they still wait for a live read.
    private const val EMERGENCY_WALLET_SNAPSHOT_MS_7730 = 10 * 60_000L

    /** V5.0.7730 — the last complete wallet snapshot as sell authority, EMERGENCY reasons only. */
    fun emergencyWalletSnapshotBalance7730(mint: String, reason: String): Resolution.Confirmed? {
        if (mint.isBlank() || !isEmergencyExitReason(reason)) return null
        val partial = try { com.lifecyclebot.engine.truth.WalletSnapshotCompleteness7140.isLastPartial() } catch (_: Throwable) { true }
        if (partial) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EMERGENCY_SELL_SNAPSHOT_REFUSED_PARTIAL_7730") } catch (_: Throwable) {}
            return null
        }
        val snap = try { com.lifecyclebot.engine.WalletAccountCache.snapshot(ttlMs = EMERGENCY_WALLET_SNAPSHOT_MS_7730) } catch (_: Throwable) { null }
        val amount = snap?.get(mint) ?: run {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (snap == null) "EMERGENCY_SELL_SNAPSHOT_NONE_7730" else "EMERGENCY_SELL_SNAPSHOT_MINT_ABSENT_7730") } catch (_: Throwable) {}
            return null
        }
        if (amount.raw <= SELL_DUST_RAW) return null
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EMERGENCY_SELL_FROM_WALLET_SNAPSHOT_7730")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "EMERGENCY_SELL_FROM_WALLET_SNAPSHOT_7730",
                "mint=${mint.take(10)} reason=$reason raw=${amount.raw} decimals=${amount.decimals} " +
                    "action=last_complete_wallet_snapshot_is_sell_authority_for_an_emergency_exit",
            )
        } catch (_: Throwable) {}
        return Resolution.Confirmed(amount.raw, amount.decimals, Source.WALLET_SNAPSHOT_EMERGENCY_7730)
    }

    // V5.0.3791 — sell-side dust floor (raw base units). A confirmed wallet balance
    // at or below this is economically unsellable (fees exceed proceeds) and is
    // finalized as a confirmed Zero close rather than retried forever. Kept small so
    // only true dust (sub-1e-6 of a 6-decimal token) is swept; real positions are
    // never short-changed.
    val SELL_DUST_RAW: java.math.BigInteger = java.math.BigInteger.valueOf(1L)

    private data class ProofReadyEntry(
        val rawAmount: BigInteger,
        val decimals: Int,
        val capturedAtMs: Long,
        val source: Source,
    )
    private val proofReadyCache = ConcurrentHashMap<String, ProofReadyEntry>()

    fun recordProofReady(mint: String, rawAmount: BigInteger, decimals: Int, source: Source) {
        if (mint.isBlank() || rawAmount.signum() <= 0) return
        proofReadyCache[mint] = ProofReadyEntry(rawAmount, decimals, System.currentTimeMillis(), source)
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BALANCE_PROOF_READY_CACHED", "mint=${mint.take(10)} raw=$rawAmount decimals=$decimals source=$source ttlMs=$PROOF_READY_CACHE_MS") } catch (_: Throwable) {}
    }

    private fun consumeProofReady(mint: String): Resolution.Confirmed? {
        val e = proofReadyCache[mint] ?: return null
        val ageMs = System.currentTimeMillis() - e.capturedAtMs
        if (ageMs !in 0L..PROOF_READY_CACHE_MS || e.rawAmount.signum() <= 0) {
            proofReadyCache.remove(mint)
            return null
        }
        proofReadyCache.remove(mint)
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BALANCE_PROOF_READY_CONSUMED", "mint=${mint.take(10)} raw=${e.rawAmount} decimals=${e.decimals} ageMs=$ageMs source=${e.source}") } catch (_: Throwable) {}
        return Resolution.Confirmed(e.rawAmount, e.decimals, Source.BALANCE_PROOF_POLLER)
    }

    // V5.0.7733 §A_MINT_ABSENT_FROM_THE_WHOLE_WALLET_IS_A_ZERO_READ.
    //
    // 5.0.7732: EkDGB5fb (canonical LIVE row, lane CRYPTO_SPOT, host tracker
    // lastPositiveRaw=0) fired WALLET_GROWTH_HARVEST_TRIGGERED_6028 132 times in
    // six minutes. Every attempt read BALANCE_MINT_ABSENT accounts=2 from a
    // complete two-program snapshot, resolve() returned Unknown (3749: "one
    // provider missing the mint is UNKNOWN"), the row entered balance-proof
    // wait, and BalanceProofPoller polled a read that can only ever say
    // Unknown: BALANCE_PROOF_STILL_UNKNOWN=24, mergeCount=85, no close.
    //
    // The poller's own contract (3746, and BotService's zero callback, which
    // names SELL_AMOUNT_AUTHORITY_NONEMPTY_MINT_ABSENT as its second source)
    // was written for exactly this read: mint absent from a NON-empty map is
    // one zero observation, two in a row close the row. 3749 removed the
    // observation without replacing it, and 7140 later supplied the guard
    // 3749 was missing (a partial map proves nothing about absence).
    //
    // resolve() still returns Unknown for an absent mint, so no broadcast path
    // changes. It now also records the absence when the snapshot was COMPLETE
    // and non-empty, and the poller reads that record.
    data class AbsentFromComplete7733(val count: Int, val firstAtMs: Long, val lastAtMs: Long)
    private val absentFromComplete7733 = ConcurrentHashMap<String, AbsentFromComplete7733>()

    private fun noteAbsentFromComplete7733(mint: String, nowMs: Long) {
        absentFromComplete7733.compute(mint) { _, prev ->
            if (prev == null) AbsentFromComplete7733(1, nowMs, nowMs)
            else AbsentFromComplete7733(prev.count + 1, prev.firstAtMs, nowMs)
        }
    }

    /** Consecutive complete, non-empty wallet snapshots that did not list [mint]; null when the last read listed it or was partial. */
    fun absentFromCompleteSnapshot7733(mint: String): AbsentFromComplete7733? = absentFromComplete7733[mint]

    /** A buy-tied owner-delta younger than FRESH_TX_PARSE_MS: indexer lag, not absence. */
    fun hasFreshTxParse7733(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val c = txParseCache[mint] ?: return false
        return nowMs - c.capturedAtMs in 0L..FRESH_TX_PARSE_MS
    }

    // ── Recent TX_PARSE cache (operator spec — only fresh, only buy-tied) ──
    private data class TxParseEntry(
        val rawAmount: BigInteger,
        val decimals: Int,
        val txSignature: String,
        val capturedAtMs: Long,
    )
    private val txParseCache = ConcurrentHashMap<String, TxParseEntry>()

    /**
     * Caller (executor's buy-confirmed path) records the raw token balance
     * observed in the parsed transaction meta along with the buy signature.
     * The mint+balance is then trusted for up to FRESH_TX_PARSE_MS as a
     * tertiary fallback when on-chain reads return UNKNOWN.
     */
    fun recordTxParseBalance(
        mint: String,
        rawAmount: BigInteger,
        decimals: Int,
        txSignature: String,
    ) {
        if (mint.isBlank() || rawAmount.signum() < 0) return
        txParseCache[mint] = TxParseEntry(
            rawAmount = rawAmount,
            decimals = decimals,
            txSignature = txSignature,
            capturedAtMs = System.currentTimeMillis(),
        )
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=BUY stage=OWNER_DELTA_CACHE_RECORD mint=${mint.take(10)} raw=$rawAmount decimals=$decimals sig=${txSignature.take(12)}") } catch (_: Throwable) {}
    }

    fun resolve(mint: String, wallet: SolanaWallet?): Resolution {
        if (mint.isBlank()) return Resolution.Unknown
        val w = wallet ?: return Resolution.Unknown

        // Source 1+2 fused: getTokenAccountsByOwner is what SolanaWallet
        // already exposes. EMPTY MAP MUST mean UNKNOWN (operator spec).
        val balances: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount> = try {
            w.getTokenAccountsWithDecimalsBounded()
        } catch (e: Throwable) {
            // V5.0.3762 source fix: bounded wallet read failures/timeouts are
            // indeterminate, not empty wallet snapshots. Do not convert them to
            // emptyMap(), because that creates fake RPC_EMPTY_MAP sell waits.
            // V5.0.3789 operator fault #4: a failed wallet read is UNTRUSTED proof.
            // Mark the mint so the close authority / shutdown sweep hard-skip it and
            // never treat it as held, absent, closed, or sellable.
            try { com.lifecyclebot.engine.sell.LivePositionCloseAuthority.markUntrustedRpc(mint, "WALLET_TOKEN_READ_INDETERMINATE:${e.message?.take(40)}") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=WALLET_TOKEN_READ_INDETERMINATE mint=${mint.take(10)} rpc=UNTRUSTED err=${e.message?.take(120)}") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "RPC_UNTRUSTED reason=WALLET_TOKEN_READ_INDETERMINATE mint=${mint.take(8)}… err=${e.message}")
            return Resolution.Unknown
        }
        if (balances.isEmpty()) {
            // Both token-program reads succeeded and found no positive balances.
            // Still UNKNOWN for one-shot sell authority; independent zero finality
            // is owned by reconciler/two-provider proof.
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BALANCE_RPC_CONFIRMED_EMPTY mint=${mint.take(10)} walletLoaded=true") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "BALANCE_UNKNOWN reason=RPC_CONFIRMED_EMPTY mint=${mint.take(8)}…")
            return Resolution.Unknown
        }
        val entry = balances[mint]
        if (entry == null) {
            // V5.0.3749 — one provider missing the mint is UNKNOWN, not zero.
            // Zero finality requires the tracker/reconciler independent-proof path.
            // V5.0.7733 — a COMPLETE non-empty snapshot without the mint is that
            // path's observation; record it for BalanceProofPoller (see
            // absentFromCompleteSnapshot7733). A partial map clears the record.
            val complete7733 = try { !com.lifecyclebot.engine.truth.WalletSnapshotCompleteness7140.isLastPartial() } catch (_: Throwable) { false }
            if (complete7733) noteAbsentFromComplete7733(mint, System.currentTimeMillis()) else absentFromComplete7733.remove(mint)
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BALANCE_MINT_ABSENT mint=${mint.take(10)} accounts=${balances.size} complete7733=$complete7733 absentReads7733=${absentFromComplete7733[mint]?.count ?: 0}") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "BALANCE_UNKNOWN reason=MINT_ABSENT_FROM_ONE_PROVIDER mint=${mint.take(8)}…")
            return Resolution.Unknown
        }
        absentFromComplete7733.remove(mint)
        val uiAmount = entry.uiDoubleForDisplay()
        val decimals = entry.decimals
        if (entry.raw.signum() <= 0) {
            // V5.0.3791 — a trusted two-program wallet read that returns the mint at
            // exactly zero IS a confirmed-zero proof (not indeterminate). The read
            // succeeded robustly (getTokenAccountsWithDecimalsBounded did not throw),
            // both SPL + Token-2022 programs were queried, and the mint resolved to 0.
            // Resolve Zero so the close authority finalizes the position instead of
            // re-queuing a sell forever (the phantom dust loop that latched
            // SELL_ONLY_SAFE_MODE and blocked all live buys).
            try { com.lifecyclebot.engine.sell.LivePositionCloseAuthority.clearUntrustedRpc(mint) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BALANCE_RPC_CONFIRMED_ZERO mint=${mint.take(10)} ui=$uiAmount decimals=$decimals reason=TRUSTED_WALLET_ZERO source=TOKEN_ACCOUNTS_BY_OWNER") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "BALANCE_CONFIRMED_ZERO reason=TRUSTED_WALLET_ZERO mint=${mint.take(8)}…")
            return Resolution.Zero(Source.TOKEN_ACCOUNTS_BY_OWNER)
        }
        val raw = entry.raw
        try { com.lifecyclebot.engine.sell.LivePositionCloseAuthority.clearUntrustedRpc(mint) } catch (_: Throwable) {}
        // V5.0.3791 — DUST-ZERO FINALITY. A confirmed wallet read whose raw units round
        // to dust (<= SELL_DUST_RAW) is economically empty and unsellable — every sell
        // build against it fails / re-enters the lease (SELL_LEASE_RETRY_REENTERED),
        // keeping pendingSellQueue > 0 which latches SELL_ONLY_SAFE_MODE and hard-blocks
        // new live buys. Treat trusted dust as confirmed Zero so the position finalizes
        // closed and slots free. This is a TRUSTED read only (the bounded fetch
        // succeeded); indeterminate/untrusted reads are handled above and never reach here.
        if (raw <= SELL_DUST_RAW) {
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BALANCE_RPC_CONFIRMED_DUST_ZERO mint=${mint.take(10)} raw=$raw decimals=$decimals ui=$uiAmount dustFloor=$SELL_DUST_RAW source=TOKEN_ACCOUNTS_BY_OWNER") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "BALANCE_CONFIRMED_ZERO reason=TRUSTED_DUST_UNSELLABLE raw=$raw mint=${mint.take(8)}…")
            return Resolution.Zero(Source.TOKEN_ACCOUNTS_BY_OWNER)
        }
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BALANCE_RPC_CONFIRMED mint=${mint.take(10)} raw=$raw decimals=$decimals ui=$uiAmount source=TOKEN_ACCOUNTS_BY_OWNER") } catch (_: Throwable) {}
        return Resolution.Confirmed(raw, decimals, Source.TOKEN_ACCOUNTS_BY_OWNER)
    }

    private fun tryFreshTxParseFallback(mint: String, maxAgeMs: Long = FRESH_TX_PARSE_MS): Resolution.Confirmed? {
        val e = txParseCache[mint] ?: return null
        if (System.currentTimeMillis() - e.capturedAtMs !in 0L..maxAgeMs) return null
        if (e.rawAmount.signum() <= 0) return null
        ErrorLogger.warn(TAG,
            "🟡 RPC empty for ${mint.take(8)}… — using TX_PARSE fallback raw=${e.rawAmount} " +
            "(captured ${(System.currentTimeMillis() - e.capturedAtMs) / 1000}s ago, " +
            "sig=${e.txSignature.take(8)}…)")
        ErrorLogger.warn(TAG, "BALANCE_PROOF_REJECTED reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED mint=${mint.take(8)}… sig=${e.txSignature.take(8)}…")
        return null
    }

    /**
     * V5.9.1533 — BALANCE RESOLUTION broadcast authority (operator spec item 5).
     *
     * A LIVE sell may broadcast ONLY when the balance is confirmed by an on-chain
     * read (ACCOUNT_INFO / TOKEN_ACCOUNTS_BY_OWNER == RPC_CONFIRMED / WALLET_SCAN_CONFIRMED).
     * Generic TX_PARSE / tracker-only balances are never authoritative wallet truth.
     * UNKNOWN never broadcasts.
     */
    enum class BalanceSource { RPC_CONFIRMED, WALLET_SCAN_CONFIRMED, UNKNOWN }

    fun balanceSource(resolution: Resolution?): BalanceSource = when (resolution) {
        is Resolution.Confirmed -> when (resolution.source) {
            Source.ACCOUNT_INFO -> BalanceSource.RPC_CONFIRMED
            Source.TOKEN_ACCOUNTS_BY_OWNER -> BalanceSource.WALLET_SCAN_CONFIRMED
            // V5.0.3778 — TX meta proves a historical owner delta, not CURRENT wallet balance.
            // It must never be equivalent to TOKEN_ACCOUNTS_BY_OWNER / DAS wallet truth,
            // or recovered ghost rows can keep trying to sell tokens the wallet no longer holds.
            Source.TX_META_OWNER_DELTA -> BalanceSource.UNKNOWN
            Source.BALANCE_PROOF_POLLER -> BalanceSource.WALLET_SCAN_CONFIRMED
            // V5.0.7730 — a complete two-program wallet snapshot IS a wallet scan.
            Source.WALLET_SNAPSHOT_EMERGENCY_7730 -> BalanceSource.WALLET_SCAN_CONFIRMED
            // V5.0.8144 — owner+mint token accounts read live from distinct providers.
            Source.MULTI_PROVIDER_8144 -> BalanceSource.WALLET_SCAN_CONFIRMED
        }
        is Resolution.Zero -> BalanceSource.UNKNOWN   // one provider missing-mint is not two-provider zero proof
        else -> BalanceSource.UNKNOWN
    }

    /** True only for RPC_CONFIRMED / WALLET_SCAN_CONFIRMED — the only sources allowed to broadcast a live sell. */
    fun canBroadcastLive(resolution: Resolution?): Boolean = when (balanceSource(resolution)) {
        BalanceSource.RPC_CONFIRMED, BalanceSource.WALLET_SCAN_CONFIRMED -> true
        else -> false
    }

    /**
     * V5.0.3682 — EMERGENCY LIQUIDATION BYPASS (operator P0 directive).
     *
     * Normal partial / discretionary exits MUST require RPC_CONFIRMED or
     * WALLET_SCAN_CONFIRMED. But catastrophic exits (strict SL, hard floor,
     * rug, drain, shutdown, manual emergency, liquidate, full bot stop)
     * must NOT be deferred forever just because the wallet RPC briefly
     * returned an empty token map. In that case we fall through to the
     * authoritative TX_PARSE cache that was recorded at LIVE_BUY_LANDED
     * (raw amount + buy signature + capture-time), provided:
     *   • the TX_PARSE entry is still fresh (<= FRESH_TX_PARSE_MS / 90s)
     *   • a buy signature was captured (so we know the wallet really got tokens)
     *   • the requested raw amount is ≤ the recorded raw amount (never over-sell)
     *   • the operator reason is one of the catastrophic-exit set
     *
     * Anything else still returns false — discretionary exits queue retries.
     */
    // V5.0.6951 §THE_TOKEN_LIST_DID_NOT_MATCH_THE_EXIT_VOCABULARY.
    //
    // These two lists decide how long a stale balance proof may be trusted for a
    // given exit, and whether canBroadcastLiveOrEmergency may broadcast at all
    // on a TX_PARSE proof. A reason matching NEITHER list gets the SHORTEST
    // freshness window and is excluded from the emergency broadcast path — it is
    // treated as an ordinary discretionary sell.
    //
    // Enumerating what riskCheck actually returns against the old lists, ten of
    // fourteen real exit reasons matched NEITHER:
    //
    //     stop_loss                    EMERGENCY      ok
    //     liquidity_drain              EMERGENCY      ok (via DRAIN)
    //     reflex_liq_drain             EMERGENCY      ok (via DRAIN)
    //     trailing_stop                NEITHER
    //     liquidity_collapse           NEITHER
    //     dev_dump                     NEITHER
    //     whale_dump                   NEITHER
    //     velocity_dump                NEITHER
    //     crosstalk_coordinated_dump   NEITHER
    //     accelerating_loss            NEITHER
    //     reflex_abort                 NEITHER
    //     gemini_immediate_exit        NEITHER
    //     catastrophic_gap_guard_*     NEITHER
    //     PROTECTIVE_EXIT_*_6450       NEITHER
    //
    // So EVERY dump signature the bot has, plus liquidity collapse and the
    // reflex abort, was handled with less urgency than a routine stop-loss. A
    // rug exit — the one exit where a few seconds of indexing lag is the whole
    // loss — could sit in SELL_WAITING_BALANCE_PROOF while a stop_loss on a
    // quiet position broadcast immediately.
    //
    // "CATASTROPHE" is the sharpest example: the reason string is
    // catastrophic_gap_guard_*, and "CATASTROPHIC" does not contain
    // "CATASTROPHE". The token could never match the only reason it was written
    // for. Shortened to "CATASTROPH" so it matches both spellings.
    //
    // Same defect class as the ProfitabilityLayer blocklist repaired in 6948: a
    // keyword list written against an imagined vocabulary rather than the one
    // the code emits. Here it gated EMERGENCY broadcasts, so it cost more.
    private val EMERGENCY_REASON_TOKENS = listOf(
        "STRICT_SL", "HARD_FLOOR", "STOP_LOSS", "CATASTROPH", "RUG", "DRAIN",
        "SHUTDOWN", "LIQUIDATE", "EMERGENCY", "MANUAL_EMERGENCY",
        // V5.0.6951 — the vocabulary riskCheck actually emits.
        "DUMP",              // dev_dump, whale_dump, velocity_dump, crosstalk_coordinated_dump
        "COLLAPSE",          // liquidity_collapse
        "ACCELERATING_LOSS", // accelerating_loss
        "REFLEX",            // reflex_abort (reflex_liq_drain already matched via DRAIN)
        "GAP_GUARD",         // catastrophic_gap_guard_* — belt and braces with CATASTROPH
        "IMMEDIATE_EXIT",    // gemini_immediate_exit
        "PROTECTIVE_EXIT",   // PROTECTIVE_EXIT_*_6450
        "BACKSTOP",          // STALE_QUOTE_EMERGENCY_*_BACKSTOP (also matches EMERGENCY)
    )
    private val PROFIT_PROTECT_REASON_TOKENS = listOf(
        "PARTIAL_TAKE_PROFIT", "TAKE_PROFIT", "PROFIT_LOCK", "CAPITAL_RECOVERY", "RAPID_DRAWDOWN_FROM_PEAK_STOP",
        // V5.0.6951 — a trailing stop and a breakeven ratchet are PROTECTING a
        // gain, not fleeing a rug. They belong in the profit-protect window,
        // which is the middle tier, rather than in neither list.
        "TRAILING_STOP", "TRAILING_FLUID", "BREAKEVEN_RATCHET",
    )

    fun isEmergencyExitReason(reason: String): Boolean =
        ProtectiveExitClass7807.isEmergency(reason)

    fun isProfitProtectExitReason(reason: String): Boolean =
        ProtectiveExitClass7807.of(reason) == ProtectiveExitClass7807.Priority.PROFIT_PROTECTION

    /**
     * Resolve balance for a concrete exit reason. UNKNOWN stays UNKNOWN unless
     * HostWalletTokenTracker has a persisted lastPositiveRaw from a confirmed buy
     * or wallet proof. One-provider missing/zero is never sell finality.
     */
    fun resolveForExit(mint: String, wallet: SolanaWallet?, reason: String): Resolution {
        return resolveForExitBody9676(mint, wallet, reason, skipWholeWalletRetry9676 = false)
    }

    /** V5.0.9676 — used by ProcessorAmountPlanner after its bounded whole-wallet reads already failed (no 3rd duplicate RPC). */
    internal fun resolveForExitNoRetry9676(mint: String, wallet: SolanaWallet?, reason: String): Resolution =
        resolveForExitBody9676(mint, wallet, reason, skipWholeWalletRetry9676 = true)

    private fun resolveForExitBody9676(mint: String, wallet: SolanaWallet?, reason: String, skipWholeWalletRetry9676: Boolean): Resolution {
        val emergency7815 = isEmergencyExitReason(reason)
        val profitProtect7815 = isProfitProtectExitReason(reason)

        // V5.0.7815 — one urgency vocabulary and one proof order. A hard /
        // structural stop already fired; do not start by blocking on the same
        // lagging RPC path that caused the repeated trigger→broadcast delays.
        if (emergency7815) {
            consumeProofReady(mint)?.let { return it }
            emergencyWalletSnapshotBalance7730(mint, reason)?.let { return it }
            multiProviderHeld8144(mint, wallet)?.let { return it }
        }

        // V5.0.8488 — the warm proven holding (no read issued) for every exit class before the whole-wallet read: a proof
        // wait polled that read on backoff while the same mint's holding was proven seconds earlier.
        warmHolding8488(mint, wallet?.publicKeyB58.orEmpty())?.let { return it }
        val normal = if (skipWholeWalletRetry9676) Resolution.Unknown else resolve(mint, wallet)
        if (normal is Resolution.Confirmed || normal is Resolution.Zero) return normal
        multiProviderHeld8144(mint, wallet)?.let { return it }   // V5.0.8144
        if (!emergency7815) consumeProofReady(mint)?.let { return it }

        val tracked = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(mint) } catch (_: Throwable) { null }
        val trackedRaw = tracked?.rawAmount?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { BigInteger(raw) }.getOrNull()
        }
        if (trackedRaw != null && trackedRaw.signum() > 0) {
            ErrorLogger.warn(TAG,
                "BALANCE_PROOF_REJECTED reason=STALE_TRACKER_RAW_NOT_CURRENT_WALLET_AUTHORITY mint=${mint.take(8)}… raw=$trackedRaw status=${tracked.status} source=${tracked.source}")
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BALANCE_PROOF_REJECTED", "reason=STALE_TRACKER_RAW_NOT_CURRENT_WALLET_AUTHORITY mint=${mint.take(10)} status=${tracked.status.name} source=${tracked.source.name} raw=$trackedRaw action=wait_current_wallet_proof") } catch (_: Throwable) {}
        }

        val maxAgeMs = when {
            emergency7815 -> EMERGENCY_TX_PARSE_MS
            profitProtect7815 -> PROFIT_PROTECT_TX_PARSE_MS
            else -> FRESH_TX_PARSE_MS
        }
        val cached = txParseCache[mint]
        val ageMs = cached?.let { System.currentTimeMillis() - it.capturedAtMs } ?: Long.MAX_VALUE
        val completeAbsence7815 = absentFromCompleteSnapshot7733(mint)
        if (cached != null && (emergency7815 || profitProtect7815) &&
            ageMs in 0L..maxAgeMs && cached.rawAmount.signum() > 0 &&
            cached.txSignature.isNotBlank() && completeAbsence7815 == null
        ) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EMERGENCY_OWNER_DELTA_AMOUNT_RESTORED_7815")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "EMERGENCY_OWNER_DELTA_AMOUNT_RESTORED_7815",
                    "mint=${mint.take(10)} exitReason=${reason.take(80)} raw=${cached.rawAmount} decimals=${cached.decimals} ageMs=$ageMs sig=${cached.txSignature.take(8)} action=allow_processor_to_reach_existing_emergency_broadcast_authority",
                )
            } catch (_: Throwable) {}
            return Resolution.Confirmed(cached.rawAmount, cached.decimals, Source.TX_META_OWNER_DELTA)
        }
        if (cached != null && (emergency7815 || profitProtect7815) && completeAbsence7815 != null) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TIME_CRITICAL_SELL_OWNER_DELTA_REFUSED_COMPLETE_ABSENCE_7815") } catch (_: Throwable) {}
        }
        return normal
    }

    /**
     * requestSell's check after acquiring its close lease. A current nonfrozen holding already rules out zero;
     * otherwise keep the original wallet read and its Zero/Unknown distinction. This check must not consume a
     * one-shot ready proof or resolve fallback quantities that the execution owner still needs.
     */
    fun isConfirmedZeroForExit(mint: String, wallet: SolanaWallet?): Boolean =
        warmHolding8488(mint, wallet?.publicKeyB58.orEmpty()) == null && resolve(mint, wallet) is Resolution.Zero

    private fun warmHolding8488(mint: String, owner: String): Resolution.Confirmed? {
        return try {
            if (com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.isFrozen(mint)) return null
            val p = StopLatencyWiring8153.provenHolding8153(mint, owner = owner) ?: return null
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BALANCE_PROOF_WARM_HOLDING_8488") } catch (_: Throwable) {}
            Resolution.Confirmed(p.raw, p.decimals, Source.BALANCE_PROOF_POLLER)
        } catch (_: Throwable) { null }
    }

    /**
     * Allow a broadcast when:
     *   • the resolution is RPC_CONFIRMED / WALLET_SCAN_CONFIRMED (normal path), OR
     *   • the exit reason is catastrophic AND the FRESH_TX_PARSE cache has a
     *     valid entry whose recorded raw amount ≥ requestedRawAmount.
     *
     * Caller passes the requestedRawAmount it intends to sell. Pass null if
     * the caller has not derived a raw amount yet (a non-null TX_PARSE entry
     * is still required, but the size-cap check is skipped).
     */
    fun canBroadcastLiveOrEmergency(
        resolution: Resolution?,
        reason: String,
        mint: String,
        requestedRawAmount: java.math.BigInteger? = null,
    ): Boolean {
        if (canBroadcastLive(resolution)) {
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BROADCAST_AUTH_ALLOW mint=${mint.take(10)} reason=$reason source=${balanceSource(resolution)} requestedRaw=${requestedRawAmount ?: "-"}") } catch (_: Throwable) {}
            return true
        }
        val cached = txParseCache[mint]
        val emergencyOrProtect = isEmergencyExitReason(reason) || isProfitProtectExitReason(reason)
        val maxAgeMs = when {
            isEmergencyExitReason(reason) -> EMERGENCY_TX_PARSE_MS
            isProfitProtectExitReason(reason) -> PROFIT_PROTECT_TX_PARSE_MS
            else -> FRESH_TX_PARSE_MS
        }
        val ageMs = cached?.let { System.currentTimeMillis() - it.capturedAtMs } ?: Long.MAX_VALUE
        val sizeOk = requestedRawAmount == null || (cached != null && requestedRawAmount <= cached.rawAmount)
        if (cached != null && emergencyOrProtect && ageMs in 0L..maxAgeMs && cached.rawAmount.signum() > 0 && sizeOk) {
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "EXEC_TRACE_AUTHORITY",
                    "side=SELL stage=BROADCAST_AUTH_ALLOW_TX_META_EMERGENCY mint=${mint.take(10)} reason=$reason " +
                        "source=BUY_TIED_OWNER_DELTA ageMs=$ageMs cachedRaw=${cached.rawAmount} requestedRaw=${requestedRawAmount ?: "-"} sig=${cached.txSignature.take(12)}",
                )
            } catch (_: Throwable) {}
            ErrorLogger.warn(TAG,
                "BALANCE_PROOF_EMERGENCY_BROADCAST_ALLOW reason=$reason mint=${mint.take(8)}… raw=${cached.rawAmount} ageSec=${ageMs / 1000} sig=${cached.txSignature.take(8)}…")
            return true
        }
        if (cached != null) {
            ErrorLogger.warn(TAG,
                "BALANCE_PROOF_REJECTED reason=TX_PARSE_CACHE_NOT_ELIGIBLE_FOR_BROADCAST mint=${mint.take(8)}… exitReason=$reason ageMs=$ageMs maxAgeMs=$maxAgeMs sizeOk=$sizeOk sig=${cached.txSignature.take(8)}…")
        }
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EXEC_TRACE_AUTHORITY", "side=SELL stage=BROADCAST_AUTH_BLOCK mint=${mint.take(10)} reason=$reason source=${balanceSource(resolution)} requestedRaw=${requestedRawAmount ?: "-"}") } catch (_: Throwable) {}
        return false
    }


    fun resolveSellAmount(mint: String, owner: String, wallet: SolanaWallet?, intentAmountRaw: BigInteger? = null): BalanceProof {
        val observed = System.currentTimeMillis()
        val r = resolve(mint, wallet)
        val proof = when (r) {
            is Resolution.Confirmed -> BalanceProof(
                mint = mint,
                owner = owner,
                ata = null,
                amountRaw = intentAmountRaw?.let { if (it > r.rawAmount) r.rawAmount else it } ?: r.rawAmount,
                decimals = r.decimals,
                source = BalanceProofSource.RPC_CONFIRMED_OWNER_TOKEN_ACCOUNT,
                authoritative = true,
                observedAtMs = observed,
                signature = null,
            )
            is Resolution.Zero -> BalanceProof(
                mint = mint,
                owner = owner,
                ata = null,
                amountRaw = BigInteger.ZERO,
                decimals = 0,
                source = BalanceProofSource.BALANCE_UNKNOWN,
                authoritative = false,
                observedAtMs = observed,
                signature = null,
            )
            else -> BalanceProof(
                mint = mint,
                owner = owner,
                ata = null,
                amountRaw = BigInteger.ZERO,
                decimals = 0,
                source = BalanceProofSource.BALANCE_UNKNOWN,
                authoritative = false,
                observedAtMs = observed,
                signature = null,
            )
        }
        if (proof.authoritative) {
            ErrorLogger.info(TAG, "BALANCE_PROOF_ACCEPTED source=${proof.source} owner=${owner.take(8)}… mint=${mint.take(8)}… ata=${proof.ata ?: "?"} raw=${proof.amountRaw} decimals=${proof.decimals} sig=${proof.signature ?: ""}")
        } else {
            ErrorLogger.warn(TAG, "BALANCE_UNKNOWN reason=RPC_EMPTY_AND_NO_OWNER_DELTA mint=${mint.take(8)}…")
        }
        return proof
    }

    fun txMetaOwnerDeltaProof(mint: String, owner: String, wallet: SolanaWallet?, sig: String?): BalanceProof? {
        if (mint.isBlank() || sig.isNullOrBlank() || wallet == null) return null
        val delta = try { wallet.getOwnerTokenDeltaRawFromSig(sig, mint) } catch (_: Throwable) { null } ?: return null
        val proof = BalanceProof(
            mint = mint,
            owner = owner,
            ata = null,
            amountRaw = delta.first,
            decimals = delta.second,
            source = BalanceProofSource.TX_META_OWNER_DELTA,
            authoritative = delta.first.signum() > 0,
            observedAtMs = System.currentTimeMillis(),
            signature = sig,
        )
        if (proof.authoritative) {
            ErrorLogger.info(TAG, "BALANCE_PROOF_ACCEPTED source=${proof.source} owner=${owner.take(8)}… mint=${mint.take(8)}… ata=? raw=${proof.amountRaw} decimals=${proof.decimals} sig=${sig.take(8)}…")
        }
        return proof.takeIf { it.authoritative }
    }

    /** Read-only snapshot of the cached TX_PARSE entry for a mint (for callers
     *  that want the exact raw amount to size an emergency sell). */
    data class TxParseSnapshot(val rawAmount: java.math.BigInteger, val decimals: Int, val txSignature: String, val capturedAtMs: Long)
    fun txParseSnapshot(mint: String): TxParseSnapshot? {
        val e = txParseCache[mint] ?: return null
        return TxParseSnapshot(e.rawAmount, e.decimals, e.txSignature, e.capturedAtMs)
    }

    /** Operator-facing: read-only snapshot for the UI Forensics tile. */
    fun txParseCacheSize(): Int = txParseCache.size
}
