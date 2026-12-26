/*
 * V5.9.495y — TradeVerifier
 *
 * Single source of truth for buy + sell verification using on-chain
 * data only. Replaces the scattered RPC empty-map / token-account-poll
 * heuristics that were producing false BUY_PHANTOM and SELL_STUCK
 * forensic states.
 *
 * Verification authority order:
 *   1. getSignatureStatuses(searchTransactionHistory=true) — confirmed/finalized + err
 *   2. getTransaction(jsonParsed) — meta.err + pre/postTokenBalances + pre/postBalances
 *   3. (only as a tertiary signal) getTokenAccountsByOwner — used solely for
 *      "full-exit token account closed" detection, never as a contradiction
 *      to a confirmed tx.
 *
 * Key rules:
 *   - meta.err == null + tokenConsumed > 0 (or full-exit + token account
 *     missing/zero) → LANDED.
 *   - meta.err != null → FAILED_CONFIRMED.
 *   - sig accepted but getTransaction not yet returnable → INCONCLUSIVE_PENDING.
 *   - RPC empty-map alone is NEVER a failure signal.
 *
 * Spec items addressed: 1, 6, 8, partial 7 (single-shot reconcile helper),
 * partial 9 (active-sell guard), 11 (BigInteger raw amounts).
 */
package com.lifecyclebot.engine

import com.lifecyclebot.network.SolanaWallet
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

object TradeVerifier {
    private const val TAG = "TradeVerifier"

    // ─────────────────────────────────────────────────────────────────────
    // Result types
    // ─────────────────────────────────────────────────────────────────────

    enum class Outcome {
        LANDED,                  // tx confirmed err==null AND token delta proven (or full-exit + ATA closed)
        FAILED_CONFIRMED,        // tx confirmed with meta.err != null
        INCONCLUSIVE_PENDING,    // sig accepted, no getTransaction parse yet (or expiry not reached)
        VERIFICATION_ERROR,      // RPC threw repeatedly; treat like INCONCLUSIVE for safety
    }

    data class BuyResult(
        val outcome: Outcome,
        val sig: String,
        val mint: String,
        val rawTokenDelta: BigInteger,    // raw smallest-unit delta on owner ATA for the mint
        val uiTokenDelta: Double,         // UI delta (post-decimals)
        val decimals: Int,                // token decimals from postTokenBalances
        val solSpentLamports: Long,       // wallet system-account negative delta (cost incl. fees)
        val preOwnerLamports: Long = 0L,
        val postOwnerLamports: Long = 0L,
        val feeLamports: Long = 0L,
        val txErr: String?,               // meta.err as string if FAILED_CONFIRMED
        /** V5.0.7928 — rent paid into a token account this buy created (excluded from solSpent). */
        val ataRentLamports7928: Long = 0L,
    )

    data class SellResult(
        val outcome: Outcome,
        val sig: String,
        val mint: String,
        val rawTokenConsumed: BigInteger, // pre - post for owner ATA
        val uiTokenConsumed: Double,
        val decimals: Int,
        val solReceivedLamports: Long,    // wallet system-account positive delta net of fees
        val tokenAccountClosedFullExit: Boolean, // true when post entry missing AND pre existed (full exit)
        val txErr: String?,
        val preTokenRaw7835: BigInteger? = null,
        val postTokenRaw7835: BigInteger? = null,
        val blockTimeMs9645: Long = 0L,
    )

    // ─────────────────────────────────────────────────────────────────────
    // Active-sell guard (spec item 9 — duplicate-exit prevention)
    // ─────────────────────────────────────────────────────────────────────

    /** mint → most recent in-flight sell signature/state. */
    private data class ActiveSell(val sig: String, val startedAt: Long, val reason: String)
    private val activeSells = ConcurrentHashMap<String, ActiveSell>()

    /** Returns true if this is the only in-flight sell for the mint (and registers it). */
    fun beginSell(mint: String, sig: String, reason: String): Boolean {
        val now = System.currentTimeMillis()
        if (mint.isBlank() || sig.isBlank()) return false
        val mine = ActiveSell(sig, now, reason)
        val owner = activeSells.compute(mint) { _, prior ->
            if (prior != null && now - prior.startedAt < 120_000L) prior else mine
        }
        if (owner !== mine) return false
        if (sigTrigger8769.size > 2_000) sigTrigger8769.entries.removeIf { now - it.value.second > 6 * 3_600_000L }
        sigTrigger8769[sig] = reason to now
        SellBalanceProof8237.invalidate8237(mint)  // V5.0.8237 — a broadcast spends; the pre-sell balance is no longer proof
        return true
    }

    /** An older verifier may return after a newer signature acquired this mint. */
    fun endSell(mint: String, sig: String): Boolean {
        val owner = activeSells[mint]
        val cleared = owner != null && owner.sig == sig && activeSells.remove(mint, owner)
        SellBalanceProof8237.invalidate8237(mint)
        return cleared
    }

    fun activeSellSig(mint: String): String? = activeSells[mint]?.sig

    /**
     * V5.0.8769 — code audit (exits F12): the exit trigger a broadcast signature was sent for, kept after [endSell] (6 h,
     * in memory) so a finality resume (Executor.resumeLiveSellFinalization7362) can book the rung that slice was.
     */
    private val sigTrigger8769 = ConcurrentHashMap<String, Pair<String, Long>>()
    fun triggerForSig8769(sig: String): String? = sigTrigger8769[sig]?.first

    // ─────────────────────────────────────────────────────────────────────
    // Public verifier API
    // ─────────────────────────────────────────────────────────────────────

    /** V5.0.9742 — one look at a confirmed buy: its receipt when the chain shows the tokens arrived, else null. Never waits. */
    internal fun lookOnce9742(wallet: SolanaWallet, sig: String, mint: String): BuyResult? = try {
        wallet.confirmedTransaction9742(sig)?.let { parseTransactionForOwner(it, wallet.publicKeyB58, mint, sig) }
            ?.takeIf { it.metaErr == null }?.let { landedBuy9742(it, sig, mint) }
    } catch (_: Exception) { null }

    /** The receipt of a buy whose tokens arrived, with its one-time records; null when this transaction brought none. */
    private fun landedBuy9742(parsed: TxParse, sig: String, mint: String): BuyResult? {
        val rawDelta = parsed.rawAfter - parsed.rawBefore
        if (rawDelta <= BigInteger.ZERO) return null
        val ui = if (parsed.decimals > 0) {
            rawDelta.toBigDecimal().movePointLeft(parsed.decimals).toDouble()
        } else rawDelta.toDouble()
        // V5.0.7928 — the rent of a token account this buy opened is a deposit
        // (RentReclaimer7927 takes it back), not a price paid for the tokens: it
        // inflated every live entry basis by ~4.6% on a 0.044 SOL position.
        val solSpent = buySolSpent7928(parsed.solBefore, parsed.solAfter, parsed.ataRentLamports)
        try { CostMeter8151.noteLeg8151(parsed.feeLamports, parsed.ataRentLamports, 0L); CostMeter8151.noteTicket8151(solSpent / 1e9) } catch (_: Throwable) {}  // V5.0.8151
        try { RealisedSlip8418.noteBuyFill8418(mint, rawDelta, solSpent, parsed.feeLamports) } catch (_: Throwable) {}  // V5.0.8418 — fill vs quote
        try { com.lifecyclebot.engine.truth.HeardClock9075.filled9080(mint, System.currentTimeMillis()) } catch (_: Throwable) {}  // V5.0.9080 — decision -> fill
        try { com.lifecyclebot.engine.truth.RunnerCapture8017.noteFill9417(mint, solSpent / 1e9, ui, System.currentTimeMillis()) } catch (_: Throwable) {}  // V5.0.9417 — the runner table's entry
        WalletAccountCache.bustNow()
        return BuyResult(Outcome.LANDED, sig, mint, rawDelta, ui, parsed.decimals, solSpent, parsed.solBefore, parsed.solAfter, parsed.feeLamports, null, parsed.ataRentLamports)
    }

    /**
     * Verify a buy by tx-parse. Polls getSignatureStatuses then getTransaction
     * with exponential backoff up to [timeoutMs]. Spec item 1.
     */
    fun verifyBuy(
        wallet: SolanaWallet,
        sig: String,
        mint: String,
        timeoutMs: Long = 120_000L,
    ): BuyResult {
        val deadline = System.currentTimeMillis() + timeoutMs
        var sleepMs = 2_000L
        var lastTxErr: String? = null
        while (System.currentTimeMillis() < deadline) {
            // 1) Signature status — gives us err quickly
            val (statusKnown, statusErr) = pollStatus(wallet, sig)
            if (statusKnown && statusErr != null) {
                return BuyResult(Outcome.FAILED_CONFIRMED, sig, mint, BigInteger.ZERO, 0.0, 0, 0L, txErr = statusErr)
            }
            // 2) getTransaction tx-parse — authoritative on token delta
            val parsed = parseTxForOwner(wallet, sig, mint)
            if (parsed != null) {
                if (parsed.metaErr != null) {
                    try { CostMeter8151.noteFailedLeg8151(parsed.feeLamports) } catch (_: Throwable) {}  // V5.0.8151 — a failed tx still paid
                    return BuyResult(Outcome.FAILED_CONFIRMED, sig, mint, BigInteger.ZERO, 0.0, parsed.decimals, 0L, parsed.solBefore, parsed.solAfter, parsed.feeLamports, parsed.metaErr)
                }
                landedBuy9742(parsed, sig, mint)?.let { return it }
                // tx confirmed err==null but ZERO token delta for our owner — could be a non-direct route.
                // Treat as INCONCLUSIVE_PENDING and let reconciler retry; never declare phantom on this alone.
                lastTxErr = null
            }
            // RPC time counts against the caller's verification budget. Never add a full
            // 8-second backoff after that budget has already elapsed.
            val delay = remainingBackoff9645(sleepMs, deadline, System.currentTimeMillis())
            if (delay <= 0L) break
            try { Thread.sleep(delay) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            sleepMs = (sleepMs * 3 / 2).coerceAtMost(8_000L)
        }
        return BuyResult(Outcome.INCONCLUSIVE_PENDING, sig, mint, BigInteger.ZERO, 0.0, 0, 0L, txErr = lastTxErr)
    }

    /**
     * Verify a sell by tx-parse. Spec item 6.
     */
    fun verifySell(
        wallet: SolanaWallet,
        sig: String,
        mint: String,
        timeoutMs: Long = 120_000L,
    ): SellResult {
        // PHANTOM_ sentinels are local-close only (dust) — never broadcasted.
        if (sig.startsWith("PHANTOM_")) {
            return SellResult(Outcome.LANDED, sig, mint, BigInteger.ZERO, 0.0, 0, 0L, true, null)
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        var sleepMs = 2_000L
        var zeroSeen9128: BigInteger? = null   // V5.0.9128 — the consumed amount of a zero-proceeds read, confirmed by the next read
        while (System.currentTimeMillis() < deadline) {
            val (statusKnown, statusErr) = pollStatus(wallet, sig)
            if (statusKnown && statusErr != null) {
                return SellResult(Outcome.FAILED_CONFIRMED, sig, mint, BigInteger.ZERO, 0.0, 0, 0L, false, statusErr)
            }
            val parsed = parseTxForOwner(wallet, sig, mint)
            if (parsed != null) {
                if (parsed.metaErr != null) {
                    try { CostMeter8151.noteFailedLeg8151(parsed.feeLamports) } catch (_: Throwable) {}  // V5.0.8151 — a failed tx still paid
                    return SellResult(Outcome.FAILED_CONFIRMED, sig, mint, BigInteger.ZERO, 0.0, parsed.decimals, 0L, false, parsed.metaErr)
                }
                val rawConsumed = (parsed.rawBefore - parsed.rawAfter).coerceAtLeast(BigInteger.ZERO)
                val tokenAccountClosed = parsed.preExisted && !parsed.postExisted
                val tokensCleared = rawConsumed > BigInteger.ZERO
                // V5.0.7928 — a token account closed in the sell refunds its rent: a deposit
                // coming back, not sale proceeds (same rule as the buy side).
                val solReceived = sellSolReceived7928(parsed.solBefore, parsed.solAfter, parsed.closedRentLamports)
                // V5.9.495z — operator: "I still want the sell verified and
                // that the tokens clear the wallet and return the sol".
                // Require BOTH conditions before declaring LANDED:
                //   (a) positive token consumption (closing an already-empty ATA is insufficient)
                //   (b) SOL received > tx-fee dust (5_000 lamports)
                // If only one side proven → keep waiting (chain still
                // settling within this same tx is impossible, but we may
                // be reading the partial pre/post snapshot mid-confirm).
                val solRealised = solReceived > 5_000L
                // V5.0.9128 — a confirmed sale that consumed the tokens and returned no SOL (a drained pool) is still a sale:
                //    seen the same on two reads it is LANDED with what it returned (ZeroProceedsSale9128); before, it stayed
                //    pending until the poll ran out and the loss was never booked.
                val zeroProceeds9128 = rawConsumed > BigInteger.ZERO && (!solRealised || solReceived <= 0L) && !parsed.otherTokenGain9128
                if (zeroProceeds9128 && zeroSeen9128 == rawConsumed) {
                    com.lifecyclebot.engine.sell.ZeroProceedsSale9128.note9128(sig)
                    WalletAccountCache.bustNow()
                    val ui0 = if (parsed.decimals > 0) rawConsumed.toBigDecimal().movePointLeft(parsed.decimals).toDouble() else rawConsumed.toDouble()
                    return SellResult(Outcome.LANDED, sig, mint, rawConsumed, ui0, parsed.decimals, solReceived.coerceAtLeast(0L), tokenAccountClosed, null,
                        preTokenRaw7835 = parsed.rawBefore, postTokenRaw7835 = parsed.rawAfter, blockTimeMs9645 = parsed.blockTimeMs9645)
                }
                zeroSeen9128 = if (zeroProceeds9128) rawConsumed else null
                if (tokensCleared && solRealised && !zeroProceeds9128) {
                    WalletAccountCache.bustNow()
                    try { CostMeter8151.noteLeg8151(parsed.feeLamports, 0L, parsed.closedRentLamports) } catch (_: Throwable) {}  // V5.0.8151
                    try { RealisedSlip8418.noteSellFill8418(mint, rawConsumed, solReceived, parsed.feeLamports, CostMeter8151.lastSellTipLamports8418()) } catch (_: Throwable) {}  // V5.0.8418
                    val ui = if (parsed.decimals > 0) {
                        rawConsumed.toBigDecimal().movePointLeft(parsed.decimals).toDouble()
                    } else rawConsumed.toDouble()
                    return SellResult(
                        Outcome.LANDED, sig, mint, rawConsumed, ui, parsed.decimals,
                        solReceived, tokenAccountClosed, null,
                        preTokenRaw7835 = parsed.rawBefore, postTokenRaw7835 = parsed.rawAfter, blockTimeMs9645 = parsed.blockTimeMs9645,
                    )
                }
                // Half-proven (only one side). Keep polling; do NOT declare
                // LANDED until both prove out. If we time out, caller
                // treats INCONCLUSIVE_PENDING → leaves position open for
                // next-tick retry.
            }
            // RPC time counts against the caller's verification budget. Never add a full
            // 8-second backoff after that budget has already elapsed.
            val delay = remainingBackoff9645(sleepMs, deadline, System.currentTimeMillis())
            if (delay <= 0L) break
            try { Thread.sleep(delay) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            sleepMs = (sleepMs * 3 / 2).coerceAtMost(8_000L)
        }
        return SellResult(Outcome.INCONCLUSIVE_PENDING, sig, mint, BigInteger.ZERO, 0.0, 0, 0L, false, null)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Internal helpers
    // ─────────────────────────────────────────────────────────────────────

    internal fun remainingBackoff9645(requested: Long, deadline: Long, now: Long): Long =
        if (now < 0L || deadline <= now || requested <= 0L) 0L else requested.coerceAtMost(deadline - now)

    /** Returns (statusKnown, errStringOrNullOnSuccess). statusKnown=false means RPC saw no entry yet. */
    private fun pollStatus(wallet: SolanaWallet, sig: String): Pair<Boolean, String?> {
        return try {
            val sigArr = JSONArray().put(sig)
            val params = JSONArray()
                .put(sigArr)
                .put(JSONObject().put("searchTransactionHistory", true))
            val resp = wallet.rpcCall("getSignatureStatuses", params)
            val arr = resp.optJSONObject("result")?.optJSONArray("value")
            val v = arr?.optJSONObject(0) ?: return false to null
            val conf = v.optString("confirmationStatus", "")
            if (conf.isBlank() && v.optBoolean("confirmations", false).not() && v.opt("confirmations") == null) {
                return false to null
            }
            val err = v.opt("err")
            if (err != null && err != JSONObject.NULL) {
                true to err.toString().take(180)
            } else {
                true to null  // confirmed/finalized success
            }
        } catch (_: Throwable) {
            false to null
        }
    }

    internal data class TxParse(
        val metaErr: String?,
        val rawBefore: BigInteger,
        val rawAfter: BigInteger,
        val preExisted: Boolean,
        val postExisted: Boolean,
        val decimals: Int,
        val solBefore: Long,
        val solAfter: Long,
        val feeLamports: Long,
        val ataRentLamports: Long = 0L,
        val closedRentLamports: Long = 0L,
        /** V5.0.9128 — the owner's balance of some OTHER token rose in this tx (proceeds paid in USDC, wSOL or a pair token). */
        val otherTokenGain9128: Boolean = false,
        val blockTimeMs9645: Long = 0L,
    )

    /** V5.0.7928 — SOL a sell realised for its tokens: the owner delta less a closed account's rent refund. */
    fun sellSolReceived7928(solBefore: Long, solAfter: Long, closedRentLamports: Long): Long {
        val delta = (solAfter - solBefore).coerceAtLeast(0L)
        val rent = closedRentLamports.coerceAtLeast(0L)
        // The refund is read from the closed account's own pre-balance, so it is exact.
        return if (rent > 0L) (delta - rent).coerceAtLeast(0L) else delta
    }

    /** V5.0.7928 — SOL the buy paid for its tokens and fees: the owner delta less a new account's rent. */
    fun buySolSpent7928(solBefore: Long, solAfter: Long, ataRentLamports: Long): Long {
        val delta = (solBefore - solAfter).coerceAtLeast(0L)
        val rent = ataRentLamports.coerceAtLeast(0L)
        // A rent read larger than the whole delta is not this tx's rent: keep the delta.
        return if (rent in 1 until delta) delta - rent else delta
    }

    private fun parseTxForOwner(wallet: SolanaWallet, sig: String, mint: String): TxParse? {
        return try {
            val params = JSONArray()
                .put(sig)
                .put(JSONObject()
                    .put("encoding", "jsonParsed")
                    .put("commitment", "confirmed")
                    .put("maxSupportedTransactionVersion", com.lifecyclebot.network.ChainLaunchFeed8179.MARKET_TX_VERSION_9101))
            // V5.0.9742 — the RPCs are asked beside each other first (2.5 s at most); the ladder, up to 25 s a node, only after.
            val result = wallet.confirmedTransaction9742(sig)
                ?: wallet.rpcCall("getTransaction", params).optJSONObject("result") ?: return null
            parseTransactionForOwner(result, wallet.publicKeyB58, mint, sig)
        } catch (e: Throwable) {
            ErrorLogger.debug(TAG, "parseTxForOwner($sig, $mint) failed: ${e.message?.take(60)}")
            null
        }
    }
    private class OwnerTokens {
        val accounts = HashSet<Int>()
        val other = HashMap<String, BigInteger>()
        var raw = BigInteger.ZERO
        var scale: Int? = null
    }

    private fun readOwnerTokens(arr: JSONArray, owner: String, mint: String,
                                before: JSONArray, after: JSONArray): OwnerTokens? {
        val totals = OwnerTokens()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: return null
            val asset = row.optString("mint")
            if (asset.isBlank() || (asset == mint && (row.isNull("owner") || row.optString("owner").isBlank()))) return null
            if (row.optString("owner") != owner) continue
            val token = row.optJSONObject("uiTokenAmount") ?: return null
            val amount = token.optString("amount")
            if (amount.isEmpty() || amount.length > 20 || amount.any { it !in '0'..'9' }) return null
            val raw = BigInteger(amount)
            if (raw.bitLength() > 64) return null
            if (asset != mint) {
                totals.other[asset] = (totals.other[asset] ?: BigInteger.ZERO) + raw
                continue
            }
            val index = row.optString("accountIndex").toIntOrNull() ?: return null
            if (index !in 0 until before.length() || index !in 0 until after.length() || !totals.accounts.add(index)) return null
            val scale = token.optString("decimals").toIntOrNull() ?: return null
            if (scale !in 0..18 || (totals.scale != null && totals.scale != scale)) return null
            totals.scale = scale
            totals.raw += raw
        }
        return totals
    }

    /** Same decoder used by live verification and captured finalized-transaction replay. */
    internal fun parseTransactionForOwner(result: JSONObject, owner: String, mint: String,
                                          expectedSignature: String? = null): TxParse? {
        return try {
            if (owner.isBlank() || mint.isBlank()) return null
            val meta = result.optJSONObject("meta") ?: return null
            if (!meta.has("err")) return null
            if (expectedSignature != null && (expectedSignature.isBlank() ||
                result.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0) != expectedSignature)) return null

            // err
            val errObj = meta.opt("err")
            val metaErr: String? = if (errObj == null || errObj == JSONObject.NULL) null else errObj.toString().take(180)

            // SOL balance pre/post — wallet is account index 0 typically (fee payer), but we should resolve
            // properly by matching the owner pubkey via the message accountKeys.
            val tx = result.optJSONObject("transaction") ?: return null
            val msg = tx.optJSONObject("message") ?: return null
            val keys = msg.optJSONArray("accountKeys") ?: JSONArray()
            var ownerIdx = -1
            for (i in 0 until keys.length()) {
                val k = keys.opt(i)
                val pk = when (k) {
                    is JSONObject -> k.optString("pubkey")
                    is String -> k
                    else -> ""
                }
                if (pk == owner) { ownerIdx = i; break }
            }
            val preBalArr  = meta.optJSONArray("preBalances")  ?: JSONArray()
            val postBalArr = meta.optJSONArray("postBalances") ?: JSONArray()
            // V5.0.8418 — an owner absent from the account keys (or the balance arrays) is NOT a 0 -> 0 lamport
            // receipt: that read booked a landed buy at zero cost. No owner balances = no receipt (pending).
            if (ownerIdx !in 0 until preBalArr.length() || ownerIdx !in 0 until postBalArr.length() ||
                !meta.has("fee")) return null
            val solBefore = preBalArr.get(ownerIdx).toString().toLongOrNull()?.takeIf { it >= 0L } ?: return null
            val solAfter = postBalArr.get(ownerIdx).toString().toLongOrNull()?.takeIf { it >= 0L } ?: return null
            val networkFee = meta.get("fee").toString().toLongOrNull()?.takeIf { it >= 0L } ?: return null

            // Absence of the array is an incomplete RPC read. Only a present array can
            // witness an absent account. Sum all of this owner's accounts for the mint.
            val preTok = meta.optJSONArray("preTokenBalances") ?: return null
            val postTok = meta.optJSONArray("postTokenBalances") ?: return null
            val pre = readOwnerTokens(preTok, owner, mint, preBalArr, postBalArr) ?: return null
            val post = readOwnerTokens(postTok, owner, mint, preBalArr, postBalArr) ?: return null
            if (pre.scale != null && post.scale != null && pre.scale != post.scale) return null
            val decimals = post.scale ?: pre.scale ?: 0
            val otherGain9128 = post.other.any { (k, v) -> v > (pre.other[k] ?: BigInteger.ZERO) }

            // Missing pre/post token ownership alone cannot prove creation or closure.
            // The account's corresponding zero lamport balance is also required.
            fun rent(index: Int, from: JSONArray, to: JSONArray): Long {
                val prev = from.get(index).toString().toLong()
                val next = to.get(index).toString().toLong()
                require(prev >= 0L && next >= 0L)
                return if (prev == 0L) next.coerceAtMost(10_000_000L) else 0L
            }
            val createdRent = post.accounts.sumOf { if (it in pre.accounts) 0L else rent(it, preBalArr, postBalArr) }
            val closedRent = pre.accounts.sumOf { if (it in post.accounts) 0L else rent(it, postBalArr, preBalArr) }
            // A truncated array can omit just one of several owner accounts. Check every
            // missing row independently, including when another account remains visible.
            if (pre.accounts.any { it !in post.accounts && postBalArr.get(it).toString().toLong() != 0L } ||
                post.accounts.any { it !in pre.accounts && preBalArr.get(it).toString().toLong() != 0L }) return null

            TxParse(
                metaErr  = metaErr,
                rawBefore = pre.raw,
                rawAfter  = post.raw,
                preExisted  = pre.accounts.isNotEmpty(),
                postExisted = post.accounts.isNotEmpty(),
                decimals = decimals,
                solBefore = solBefore,
                solAfter  = solAfter,
                feeLamports = networkFee,
                ataRentLamports = createdRent,
                closedRentLamports = closedRent,
                otherTokenGain9128 = otherGain9128,
                blockTimeMs9645 = result.optString("blockTime").toLongOrNull()
                    ?.takeIf { it in 1L..(Long.MAX_VALUE / 1000L) }?.times(1000L) ?: 0L,
            )
        } catch (_: Throwable) { null }
    }

}
