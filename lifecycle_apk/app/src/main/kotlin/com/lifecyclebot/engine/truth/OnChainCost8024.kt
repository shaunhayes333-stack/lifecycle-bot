package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8024 — a held coin's cost comes from the chain, not from a guess.
 *
 * Owner, 5.0.8018: "stop guessing. use on chain validation". The wallet held 31,567 Altai while the journal
 * knew of one 7,486-token buy; adopting at today's mark would have invented the cost of the rest.
 *
 * For a coin the wallet holds, every transaction that touched the wallet's token account(s) for that mint is
 * read from the chain (getTokenAccountsByOwner -> getSignaturesForAddress -> getTransaction jsonParsed) and
 * replayed oldest first, from the wallet owner's own pre/post balances:
 *   - token delta  = owner's post - pre token balance of the mint;
 *   - SOL delta    = owner's lamport change plus any wrapped-SOL token change (fees, tips and rent included —
 *                    what the wallet really paid or received).
 * A buy adds its tokens at the SOL it cost; a transfer in adds tokens at zero cost; a sell or transfer out
 * removes tokens at the running average cost. The replay is ACCEPTED only when the quantity it ends with
 * equals the wallet's current on-chain balance (to 0.1%, for transfer-fee tokens); otherwise the history is
 * incomplete and nothing is claimed. Results are computed off-thread and cached per (mint, balance).
 */
object OnChainCost8024 {
    private const val WSOL = "So11111111111111111111111111111111111111112"
    private const val MAX_TXS = 80
    private const val SIG_PAGE = 100
    private const val CACHE_MS = 10L * 60_000L
    private const val FAIL_RETRY_MS = 5L * 60_000L

    /** One on-chain movement of the mint for the wallet owner. */
    data class Move(val blockTime: Long, val slot: Long, val tokenRaw: BigInteger, val solLamports: Long,
                    /** V5.0.9720 — the part of a buy's SOL that bought no token: the network fee and the rent of an account it opened. */
                    val overheadLamports9720: Long = 0L)

    /** A replay's end state: tokens still held and the SOL (lamports) they cost, plus the moves used. */
    data class Replay(val heldRaw: BigInteger, val costLamports: Double, val buys: Int, val sells: Int, val transfersIn: Int,
                      /** V5.0.9720 — the same average cost without each buy's overhead: what the held tokens were bought for. */
                      val swapLamports9720: Double = costLamports)

    enum class State { PENDING, READY, UNRECONCILED }
    data class Result(val state: State, val costSol: Double, val heldRaw: BigInteger, val buys: Int, val sells: Int, val atMs: Long, val why: String,
                      /** V5.0.9720 — [costSol] without network fee and account rent; the coin's price comes from this, its P&L from [costSol]. */
                      val swapSol9720: Double = Double.NaN)

    // ── pure ──

    /** Replay [moves] (any order; sorted by slot) with average cost. */
    fun replay8024(moves: List<Move>): Replay {
        var held = BigInteger.ZERO
        var cost = 0.0
        var swap = 0.0
        var buys = 0; var sells = 0; var tIn = 0
        for (m in moves.sortedWith(compareBy<Move> { it.slot }.thenBy { it.blockTime })) {
            when {
                m.tokenRaw.signum() > 0 -> {
                    if (m.solLamports < 0L) {
                        val paid = -m.solLamports.toDouble()
                        cost += paid; swap += (paid - m.overheadLamports9720.coerceAtLeast(0L)).coerceAtLeast(0.0); buys++
                    } else tIn++
                    held += m.tokenRaw
                }
                m.tokenRaw.signum() < 0 -> {
                    val out = m.tokenRaw.negate().min(held)
                    if (held.signum() > 0) { val share = out.toDouble() / held.toDouble(); cost -= cost * share; swap -= swap * share }
                    held -= out
                    sells++
                    if (held.signum() == 0) { cost = 0.0; swap = 0.0 }
                }
            }
        }
        return Replay(held, cost.coerceAtLeast(0.0), buys, sells, tIn, swap.coerceAtLeast(0.0))
    }

    /** The most SOL one buy's fixed costs (fee, tip, account rent) can explain; a larger gap is not a fixed cost. */
    private const val FIXED_COST_MAX_SOL_9720 = 0.0035

    /**
     * V5.0.9720 §FEES_ARE_NOT_THE_COINS_PRICE — the SOL the held tokens were bought for, which prices the entry.
     *
     * The chain cost is everything the wallet paid: swap, network fee, tip, account rent. That is the right cost for P&L and
     * the wrong price for the coin. 17-24 Dec live, all six buys costed here opened 3.6-10.7 % above their own quote (a fixed
     * 0.0008-0.0013 SOL on 0.011-0.023 SOL stakes; the 37 buys priced from their saved event: median +0.15 %), so every stop
     * measured the coin from a price it never traded at: 4nudep "-8.1 %" was -0.2 % against its quote, 5ax5qw "-10.9 %" was
     * -4.0 %, 64mWsE "-12.6 %" was -6.0 %, 2ZdKQh "-15.2 %" was -6.1 %. All five closed of those closed on a stop.
     *
     * [swapSol] (cost less fee and rent) is the upper bound; a tip is not itemised on chain, so when one buy made the holding
     * the bot's own receipt [receiptSol] (what it sent to the swap) is used when it is lower and the gap to the chain cost is
     * no more than a fixed cost can be. Nothing usable: the chain cost, as before.
     */
    fun priceBasisSol9720(costSol: Double, swapSol: Double, buys: Int, sells: Int, receiptSol: Double?): Double {
        if (!costSol.isFinite() || costSol <= 0.0) return costSol
        fun fixedCostGap(v: Double) = v.isFinite() && v > 0.0 && v <= costSol && costSol - v <= FIXED_COST_MAX_SOL_9720 * buys.coerceAtLeast(1) && v >= costSol * 0.5
        var best = if (fixedCostGap(swapSol)) swapSol else costSol
        if (buys == 1 && sells == 0 && receiptSol != null && fixedCostGap(receiptSol) && receiptSol < best) best = receiptSol
        return best
    }

    /** Pure: does the replayed quantity match the wallet's on-chain balance (0.1% tolerance)? */
    fun reconciles8024(replayedRaw: BigInteger, walletRaw: BigInteger): Boolean {
        if (walletRaw.signum() < 0 || replayedRaw.signum() < 0) return false
        if (walletRaw.signum() == 0) return replayedRaw.signum() == 0
        val diff = (replayedRaw - walletRaw).abs()
        return diff.multiply(BigInteger.valueOf(1000)) <= walletRaw
    }

    // ── state ──

    private val cache = ConcurrentHashMap<String, Result>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val worker = com.lifecyclebot.util.AppDispatchers.liveMarketAux
    private val reconciled = AtomicLong(0)
    private val unreconciled = AtomicLong(0)

    /**
     * LiveCanonicalRecovery6686: the chain-validated cost of the [walletRaw] tokens of [mint] the wallet holds.
     * READY = reconciled and usable; PENDING = being read (asked now); UNRECONCILED = the chain history does not
     * add up to the balance (nothing claimed).
     */
    fun resultFor8024(mint: String, walletRaw: BigInteger, nowMs: Long = System.currentTimeMillis()): Result {
        val owner = com.lifecyclebot.engine.WalletManager.getWallet()?.publicKeyB58
            ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, nowMs, "NO_WALLET")
        val cacheKey = "$owner|$mint"
        val c = cache[cacheKey]
        if (c != null && c.heldRaw == walletRaw) {
            val fresh = when (c.state) {
                State.READY -> nowMs - c.atMs < CACHE_MS
                State.UNRECONCILED -> nowMs - c.atMs < FAIL_RETRY_MS
                State.PENDING -> true
            }
            if (fresh) return c
        }
        if (inFlight.add(cacheKey)) {
            try {
                worker.execute {
                    try { cache[cacheKey] = compute(mint, walletRaw) } catch (_: Throwable) {
                        cache[cacheKey] = Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, System.currentTimeMillis(), "ERROR")
                    } finally { inFlight.remove(cacheKey) }
                }
            } catch (_: Throwable) { inFlight.remove(cacheKey) }
        }
        return Result(State.PENDING, Double.NaN, walletRaw, 0, 0, nowMs, "READING_CHAIN")
    }

    private fun compute(mint: String, walletRaw: BigInteger): Result {
        val now = System.currentTimeMillis()
        val wallet = com.lifecyclebot.engine.WalletManager.getWallet()
            ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "NO_WALLET")
        val owner = wallet.publicKeyB58
        // Current account absence does not erase historical buys. Persisted signatures and
        // previously observed owner accounts are discovery pointers, never settlement proof.
        val accounts = linkedSetOf<String>()
        val historyKey = "chain_accounts_8090_${owner}_$mint"
        com.lifecyclebot.engine.LearningPersistence.load(historyKey)?.lineSequence()
            ?.filter { it.isNotBlank() }?.forEach(accounts::add)
        val ta = wallet.rpcCall("getTokenAccountsByOwner", JSONArray().put(owner).put(JSONObject().put("mint", mint))
            .put(JSONObject().put("encoding", "jsonParsed").put("commitment", "finalized")))
        val current = ta.optJSONObject("result")?.optJSONArray("value")
            ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "ACCOUNT_READ_UNKNOWN")
        for (i in 0 until current.length()) current.optJSONObject(i)?.optString("pubkey")
            ?.takeIf { it.isNotBlank() }?.let(accounts::add)
        val sigs = LinkedHashMap<String, Pair<Long, Long>>()
        val parsed = HashMap<String, com.lifecyclebot.engine.execution.TxParseHelper.ParseResult>()
        for (entry in com.lifecyclebot.network.SignedTxLedger8085.historyFor8090(mint)) {
            if (entry.state != com.lifecyclebot.network.SignedTxLedger8085.State.CONFIRMED) continue
            val proof = com.lifecyclebot.engine.execution.TxParseHelper.parseAll(wallet, entry.signature)
                ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "PERSISTED_SIGNATURE_PROOF_PENDING")
            if (proof.metaErr != null || mint !in proof.tokenDeltas) continue
            parsed[entry.signature] = proof
            sigs[entry.signature] = proof.slot to proof.blockTime
            accounts.addAll(proof.tokenAccounts)
        }
        if (accounts.isNotEmpty()) com.lifecyclebot.engine.LearningPersistence.save(historyKey, accounts.joinToString("\n"))
        // Owner history can discover a closed ATA when no account pointer survived. The
        // bounded page is explicitly incomplete if quantity/history cannot be reconstructed.
        val historyAddresses = accounts.ifEmpty { linkedSetOf(owner) }
        for (acct in historyAddresses) {
            var before: String? = null
            while (sigs.size < MAX_TXS) {
                val opts = JSONObject().put("limit", SIG_PAGE).put("commitment", "finalized")
                if (before != null) opts.put("before", before)
                val page = wallet.rpcCall("getSignaturesForAddress", JSONArray().put(acct).put(opts)).optJSONArray("result")
                    ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "SIGNATURE_HISTORY_UNKNOWN")
                if (page.length() == 0) break
                for (i in 0 until page.length()) {
                    val o = page.optJSONObject(i) ?: continue
                    if (o.opt("err") != null && o.opt("err") != JSONObject.NULL) continue
                    o.optString("signature").takeIf { it.isNotBlank() }?.let { sigs[it] = o.optLong("slot", 0L) to o.optLong("blockTime", 0L) }
                }
                if (page.length() < SIG_PAGE) break
                before = page.optJSONObject(page.length() - 1)?.optString("signature")
            }
        }
        if (sigs.size >= MAX_TXS) return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "HISTORY_TOO_LONG")
        // 3) the owner's own deltas in each transaction
        val moves = ArrayList<Move>()
        for ((sig, at) in sigs) {
            val p = parsed[sig] ?: com.lifecyclebot.engine.execution.TxParseHelper.parseAll(wallet, sig)
                ?: return Result(State.UNRECONCILED, Double.NaN, walletRaw, 0, 0, now, "TX_UNREADABLE")
            if (p.metaErr != null) continue
            val d = p.tokenDeltas[mint]?.rawDelta ?: continue
            if (d.signum() == 0) continue
            val wsol = p.tokenDeltas[WSOL]?.rawDelta?.longValueExact() ?: 0L
            moves.add(Move(blockTime = at.second, slot = at.first, tokenRaw = d, solLamports = Math.addExact(p.solDeltaLamports, wsol),
                overheadLamports9720 = p.feeLamports.coerceAtLeast(0L) + p.rentLamports9720.coerceAtLeast(0L)))
        }
        val r = replay8024(moves)
        return if (reconciles8024(r.heldRaw, walletRaw) && r.buys > 0) {
            reconciled.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ONCHAIN_COST_RECONCILED_8024") } catch (_: Throwable) {}
            Result(State.READY, r.costLamports / 1e9, walletRaw, r.buys, r.sells, now, "OK", r.swapLamports9720 / 1e9)
        } else {
            unreconciled.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ONCHAIN_COST_UNRECONCILED_8024") } catch (_: Throwable) {}
            Result(State.UNRECONCILED, Double.NaN, walletRaw, r.buys, r.sells, now, if (r.buys == 0) "NO_BUY_ON_CHAIN" else "QTY_MISMATCH_${r.heldRaw}_VS_$walletRaw")
        }
    }

    /** V5.0.8189 — read-only (never asks the chain): the cached cost verdict of [mint] as "STATE:why", or null. */
    fun cachedVerdict8189(mint: String): String? =
        cache.entries.firstOrNull { it.key.substringAfter('|') == mint }?.value?.let { "${it.state.name}:${it.why}" }

    fun statusLine(): String = "reconciled=${reconciled.get()} unreconciled=${unreconciled.get()} cached=${cache.size} reading=${inFlight.size} unreconciledNow=[${unreconciledNames8027()}]"

    /** V5.0.8027 — name every held coin whose chain history does not add up: symbol, mint, why. */
    private fun unreconciledNames8027(): String =
        cache.entries.filter { it.value.state == State.UNRECONCILED }.take(8).joinToString(" · ") { (mint, r) ->
            val tokenMint = mint.substringAfter('|')
            val sym = try { com.lifecyclebot.engine.BotService.status.tokens[tokenMint]?.symbol } catch (_: Throwable) { null }
            "${sym ?: "?"} $mint ${r.why.take(40)}"
        }.ifEmpty { "-" }
}
