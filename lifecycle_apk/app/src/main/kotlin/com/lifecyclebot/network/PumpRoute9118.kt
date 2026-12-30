package com.lifecyclebot.network

import io.github.novacrypto.base58.Base58
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.util.Base64

/**
 * V5.0.9118 §EVERY_PUMP_TRADE_IS_BUILT_HERE — owner, 30 Nov 18:06: build locally what 9117 left to PumpPortal / Jupiter:
 * coins paired with another token, Cashback coins, a buy that completes the curve, coins on PumpSwap pools, and every sell.
 *
 * Source: pump-fun/pump-public-docs (idl/pump.json, idl/pump_amm.json, docs/instructions/MULTI_HOP_SWAP.md,
 * SYNTHETIC_MIGRATION.md, PUMP_SWAP_TRADE_V2.md, TRADE_V3.md, BLOCK0_TAX.md; refreshed 28 Nov 2026). One PumpSwap
 * instruction, `multi_hop_swap` (disc 2b644913e9f66f94; amount_in, min_amount_out), trades through one to three bonding
 * curves and pump pools in a row, buys or sells: a one-hop route pays exactly a v3 curve / v2 pool trade; a Cashback coin is
 * allowed as the hop next to our SOL; a curve hop that buys past what the curve has left completes it and buys the rest at the
 * price its pool would open at (synthetic migration); a coin paired with another PUMP coin is bought SOL -> A -> B in one
 * instruction with fees charged once per route. Not supported by the program: Mayhem curves and Mayhem pools as a hop (a
 * Mayhem curve keeps PumpLocalTx9117's v3 buy and this file's `sell_v3`), and a quote that is not a pump coin (USDC, xStocks,
 * wrapped majors): no pump hop turns SOL into those, so such a coin keeps the existing route.
 *
 * The minimum out is each hop's constant product after a fee bound (curve: 125 bps + creator bps + Global.block0_tax_bps;
 * pool: 150 bps + creator bps — over-stating fees only lowers the floor) less the caller's slippage. Pool hops price against
 * the effective quote reserves (vault + Pool.virtual_quote_reserves, an i128 that may be negative).
 */
object PumpRoute9118 {
    const val AMM_PROGRAM_9118 = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
    const val GLOBAL_CONFIG_9118 = "ADyA8hdefvWN2dbGGWFotbzWxrAvLW83WG6QCVXvJKqw"
    const val AMM_FEE_CONFIG_9118 = "5PHirr8joyTMp9JMm6nW7hNDVyEYdkzDqazxPD7RaTjx"
    const val PUMP_GLOBAL_9118 = "4wTV1YmiEkRvAtNtsSGPtUrqRYQMe5SKy2uB4Jjaxnjf"
    const val PUMP_EVENT_AUTHORITY_9118 = "Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1"
    private const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    private const val SYSTEM = "11111111111111111111111111111111"
    private const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"
    internal val DISC_MULTI_HOP_9118 = hex("2b644913e9f66f94")
    internal val DISC_SELL_V3_9118 = hex("1c92de7726c469d5")
    internal val DISC_POOL_9118 = hex("f19a6d0411b16dbc")
    internal const val CURVE_FEE_BPS_9118 = 125L
    internal const val POOL_FEE_BPS_9118 = 150L
    internal const val MAX_HOPS_9118 = 3

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun key(b58: String): ByteArray = Base58.base58Decode(b58).also { require(it.size == 32) { "bad key $b58" } }
    private fun b58(b: ByteArray): String = Base58.base58Encode(b)
    private fun u64(d: ByteArray, o: Int): Long { var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (d[o + i].toLong() and 0xff); return v }
    private fun pda(seeds: List<ByteArray>, program: String): String = PumpCurveKeys7269.findProgramAddress7392(seeds, program) ?: error("no PDA")

    // ── accounts ──

    /** idl/pump_amm.json Pool (offsets after the 8-byte discriminator). */
    internal class Pool9118(val baseMint: String, val quoteMint: String, val baseVault: String, val quoteVault: String,
                            val mayhem: Boolean, val cashback: Boolean, val virtualQuote: BigInteger, val creatorFeeBps: Long)

    internal fun decodePool9118(d: ByteArray): Pool9118? {
        if (d.size < 245 || !d.copyOfRange(0, 8).contentEquals(DISC_POOL_9118)) return null
        val vq = if (d.size >= 261) BigInteger(d.copyOfRange(245, 261).reversedArray()) else BigInteger.ZERO   // i128 LE, signed
        return Pool9118(b58(d.copyOfRange(43, 75)), b58(d.copyOfRange(75, 107)), b58(d.copyOfRange(139, 171)), b58(d.copyOfRange(171, 203)),
            d[243].toInt() != 0, d[244].toInt() != 0, vq, if (d.size >= 269) u64(d, 261) else 0L)
    }

    /** Pump Global: pool_migration_fee (u64 @146) and block0_tax_bps (u64 @1096, BLOCK0_TAX.md); defaults when short. */
    internal class Global9118(val poolMigrationFee: Long, val block0TaxBps: Long)
    internal fun decodeGlobal9118(d: ByteArray): Global9118 =
        Global9118(if (d.size >= 154) u64(d, 146) else 15_000_000L, if (d.size >= 1104) u64(d, 1096) else 0L)

    /** SPL / Token-2022 token account amount (u64 @64). */
    internal fun tokenAmount9118(d: ByteArray?): Long = if (d != null && d.size >= 72) u64(d, 64) else -1L

    /** The canonical (migrated) PumpSwap pool of [base] / [quote]: index 0, creator = pump "pool-authority" PDA of [base]. */
    fun canonicalPool9118(base: String, quote: String): String {
        val authority = pda(listOf("pool-authority".toByteArray(), key(base)), PumpLocalTx9117.PUMP_PROGRAM_9117)
        return pda(listOf("pool".toByteArray(), byteArrayOf(0, 0), key(authority), key(base), key(quote)), AMM_PROGRAM_9118)
    }

    fun curveOf9118(mint: String): String = pda(listOf("bonding-curve".toByteArray(), key(mint)), PumpLocalTx9117.PUMP_PROGRAM_9117)

    // ── hops and quotes ──

    /** One hop: a bonding curve or a pump pool. [base] is the coin traded there, [quote] what it is priced in. */
    internal sealed class Hop9118(val base: String, val quote: String) {
        class Curve(base: String, quote: String, val curve: PumpLocalTx9117.Curve9117, val baseProgram: String,
                    val curveBaseAmount: Long, val global: Global9118) : Hop9118(base, quote)
        class Pool(base: String, quote: String, val pool: String, val state: Pool9118, val baseReserve: Long, val quoteVault: Long,
                   val baseProgram: String = PumpLocalTx9117.TOKEN_2022_9117) : Hop9118(base, quote) {
            val effectiveQuote: BigInteger get() = BigInteger.valueOf(quoteVault) + state.virtualQuote
        }
        /** The five route accounts of MULTI_HOP_SWAP.md "Remaining accounts" (writable flags: 3, 4, 5). */
        fun accounts9118(quoteProgram: String): List<String> = when (this) {
            is Curve -> curveOf9118(base).let { c -> listOf(base, quote, c, PumpLocalTx9117.ata9117(c, base, baseProgram), PumpLocalTx9117.ata9117(c, quote, quoteProgram)) }
            is Pool -> listOf(base, quote, pool, state.baseVault, state.quoteVault)
        }
    }

    private fun bi(v: Long) = BigInteger.valueOf(v)

    /** Pure: [hop]'s out for [amountIn] of its quote (a buy), after the fee bound; a curve hop past its end migrates synthetically. */
    internal fun buyOut9118(hop: Hop9118, amountIn: Long): Long {
        if (amountIn <= 0L) return 0L
        return when (hop) {
            is Hop9118.Curve -> {
                val c = hop.curve
                val fee = CURVE_FEE_BPS_9118 + c.creatorFeeBps.coerceIn(0L, 1_000L) + hop.global.block0TaxBps.coerceIn(0L, 5_000L)
                val net = bi(amountIn) * bi(10_000L) / bi(10_000L + fee)
                val curveOut = bi(c.virtualTokens) * net / (bi(c.virtualQuote) + net)
                if (curveOut < bi(c.realTokens)) return curveOut.toLong()
                // SYNTHETIC_MIGRATION.md "Quoting it off-chain": the curve part takes what is left, the rest prices on the pool-to-be
                val remaining = bi(c.realTokens)
                val left = bi(c.virtualTokens) - remaining
                if (left.signum() <= 0 || hop.curveBaseAmount <= 0L) return c.realTokens
                val curveQuote = (bi(c.virtualQuote) * remaining + left - BigInteger.ONE) / left
                val after = net - curveQuote
                val poolBase = bi(hop.curveBaseAmount) - remaining
                val poolQuote = bi(c.realQuote) + curveQuote - (if (hop.quote == PumpLocalTx9117.WSOL_9117) bi(hop.global.poolMigrationFee) else BigInteger.ZERO)
                if (after <= BigInteger.ONE || poolBase.signum() <= 0 || poolQuote.signum() <= 0) return c.realTokens
                (remaining + (after - BigInteger.ONE) * poolBase / (poolQuote + after - BigInteger.ONE)).toLong()
            }
            is Hop9118.Pool -> {
                val fee = POOL_FEE_BPS_9118 + hop.state.creatorFeeBps.coerceIn(0L, 1_000L)
                val net = bi(amountIn) * bi(10_000L) / bi(10_000L + fee)
                val q = hop.effectiveQuote
                if (q.signum() <= 0) 0L else (bi(hop.baseReserve) * net / (q + net)).toLong()
            }
        }
    }

    /** Pure: [hop]'s quote out for [amountIn] of its base (a sell), after the fee bound. */
    internal fun sellOut9118(hop: Hop9118, amountIn: Long): Long {
        if (amountIn <= 0L) return 0L
        val gross = when (hop) {
            is Hop9118.Curve -> bi(hop.curve.virtualQuote) * bi(amountIn) / (bi(hop.curve.virtualTokens) + bi(amountIn))
            is Hop9118.Pool -> hop.effectiveQuote.let { q -> if (q.signum() <= 0) BigInteger.ZERO else q * bi(amountIn) / (bi(hop.baseReserve) + bi(amountIn)) }
        }
        val fee = when (hop) {
            is Hop9118.Curve -> CURVE_FEE_BPS_9118 + hop.curve.creatorFeeBps.coerceIn(0L, 1_000L) + hop.global.block0TaxBps.coerceIn(0L, 5_000L)
            is Hop9118.Pool -> POOL_FEE_BPS_9118 + hop.state.creatorFeeBps.coerceIn(0L, 1_000L)
        }
        return (gross * bi(10_000L - fee) / bi(10_000L)).toLong()
    }

    /** Pure: the route's floor — each hop's out feeding the next, less [slipPct] %. Buy hops run SOL-side first; sell hops coin-side first. */
    internal fun minOut9118(hops: List<Hop9118>, amountIn: Long, sell: Boolean, slipPct: Int): Long {
        var x = amountIn
        for (h in hops) x = if (sell) sellOut9118(h, x) else buyOut9118(h, x)
        return (bi(x) * bi((100 - slipPct.coerceIn(1, 99)).toLong()) / bi(100L)).toLong()
    }

    /** Pure: why [hops] cannot be one multi_hop_swap route, or null. */
    internal fun refusal9118(hops: List<Hop9118>): String? = when {
        hops.isEmpty() -> "LOCAL_ROUTE_UNRESOLVED_9118"
        hops.size > MAX_HOPS_9118 -> "LOCAL_ROUTE_TOO_LONG_9118"
        hops.any { it is Hop9118.Curve && it.curve.mayhem } -> "LOCAL_ROUTE_MAYHEM_CURVE_9118"   // MultiHopMayhemCurveNotSupported 6108
        hops.any { it is Hop9118.Pool && it.state.mayhem } -> "LOCAL_ROUTE_MAYHEM_POOL_9118"     // MayhemPoolNotSupported 6080
        // MULTI_HOP_SWAP.md: a Cashback coin may only be the hop next to our own SOL (the first hop in buy order)
        hops.drop(1).any { (it as? Hop9118.Curve)?.curve?.cashback == true || (it as? Hop9118.Pool)?.state?.cashback == true } ->
            "LOCAL_ROUTE_CASHBACK_MIDDLE_9118"
        hops.first().quote != PumpLocalTx9117.WSOL_9117 -> "LOCAL_ROUTE_NOT_FROM_SOL_9118"
        else -> null
    }

    // ── transaction ──

    private class Meta(val key: String, val signer: Boolean, val writable: Boolean)
    private class Ix(val program: String, val metas: List<Meta>, val data: ByteArray)

    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun createAta(user: String, owner: String, mint: String, program: String) = Ix(ATA_PROGRAM,
        listOf(Meta(user, true, true), Meta(PumpLocalTx9117.ata9117(owner, mint, program), false, true), Meta(owner, false, false),
            Meta(mint, false, false), Meta(SYSTEM, false, false), Meta(program, false, false)), byteArrayOf(1))

    /**
     * The unsigned v0 transaction of one multi_hop_swap route. A buy ([sell] = false) spends [amountIn] lamports along
     * [hops] (SOL side first) into [outMint]; a sell spends [amountIn] base units of [inMint] along [hops] (coin side first)
     * into SOL. The wrapped SOL account is created (and funded + synced when the SOL hop is a pool), the coin account is
     * created for a buy, and the wrapped SOL account is closed at the end (unwrap / rent back).
     */
    internal fun multiHopTx9118(user: String, hops: List<Hop9118>, sell: Boolean, coinMint: String, coinProgram: String,
                                amountIn: Long, minOut: Long, microLamports: Long): String {
        val tokenProgram = PumpLocalTx9117.TOKEN_PROGRAM_9117
        val wsol = PumpLocalTx9117.WSOL_9117
        val userWsol = PumpLocalTx9117.ata9117(user, wsol, tokenProgram)
        val userCoin = PumpLocalTx9117.ata9117(user, coinMint, coinProgram)
        val solHop = if (sell) hops.last() else hops.first()
        val buyback = PumpLocalTx9117.BUYBACK_9117[(key(coinMint)[0].toInt() and 0xff) % PumpLocalTx9117.BUYBACK_9117.size]
        val fixed = listOf(
            Meta(user, true, true),
            Meta(if (sell) userCoin else userWsol, false, true),
            Meta(if (sell) userWsol else userCoin, false, true),
            Meta(GLOBAL_CONFIG_9118, false, false), Meta(AMM_FEE_CONFIG_9118, false, false),
            Meta(pda(listOf("user_volume_accumulator".toByteArray(), key(user)), AMM_PROGRAM_9118), false, true),
            Meta(PumpLocalTx9117.ata9117(buyback, wsol, tokenProgram), false, true),
            Meta(tokenProgram, false, false), Meta(PumpLocalTx9117.TOKEN_2022_9117, false, false), Meta(SYSTEM, false, false),
            Meta(pda(listOf("__event_authority".toByteArray()), AMM_PROGRAM_9118), false, false), Meta(AMM_PROGRAM_9118, false, false),
            Meta(PumpLocalTx9117.PUMP_PROGRAM_9117, false, false), Meta(PUMP_GLOBAL_9118, false, false),
            Meta(PumpLocalTx9117.FEE_CONFIG_9117, false, false), Meta(PUMP_EVENT_AUTHORITY_9118, false, false),
        )
        val route = hops.flatMap { h ->
            // the quote token program: SPL for wrapped SOL; a pump-coin quote is the token program of that coin's own hop
            val qp = if (h.quote == wsol) tokenProgram else hops.firstOrNull { it.base == h.quote }?.let { q ->
                when (q) { is Hop9118.Curve -> q.baseProgram; is Hop9118.Pool -> q.baseProgram } } ?: PumpLocalTx9117.TOKEN_2022_9117
            h.accounts9118(qp).mapIndexed { i, k -> Meta(k, false, i >= 2) }
        }
        val ixs = ArrayList<Ix>()
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(80_000 + 60_000 * hops.size))
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L)))
        ixs += createAta(user, user, wsol, tokenProgram)
        if (!sell) ixs += createAta(user, user, coinMint, coinProgram)
        if (!sell && solHop is Hop9118.Pool) {   // a SOL pool hop moves wrapped SOL: wrap first
            ixs += Ix(SYSTEM, listOf(Meta(user, true, true), Meta(userWsol, false, true)), le32(2) + le64(amountIn))
            ixs += Ix(tokenProgram, listOf(Meta(userWsol, false, true)), byteArrayOf(17))   // SyncNative
        }
        ixs += Ix(AMM_PROGRAM_9118, fixed + route, DISC_MULTI_HOP_9118 + le64(amountIn) + le64(minOut))
        ixs += Ix(tokenProgram, listOf(Meta(userWsol, false, true), Meta(user, false, true), Meta(user, true, false)), byteArrayOf(9))   // CloseAccount: unwrap
        return compile(user, ixs)
    }

    /** The unsigned v0 transaction of a SOL-paired curve `sell_v3` (TRADE_V3.md, the 17 accounts of the v3 buy). */
    internal fun sellV3Tx9118(user: String, mint: String, baseProgram: String, amount: Long, minSol: Long, microLamports: Long): String {
        val tp = PumpLocalTx9117.TOKEN_PROGRAM_9117; val wsol = PumpLocalTx9117.WSOL_9117
        val curve = curveOf9118(mint)
        val buyback = PumpLocalTx9117.BUYBACK_9117[(key(mint)[0].toInt() and 0xff) % PumpLocalTx9117.BUYBACK_9117.size]
        val metas = listOf(
            Meta(PUMP_GLOBAL_9118, false, false), Meta(mint, false, false), Meta(wsol, false, false), Meta(baseProgram, false, false), Meta(tp, false, false),
            Meta(curve, false, true), Meta(PumpLocalTx9117.ata9117(curve, mint, baseProgram), false, true), Meta(PumpLocalTx9117.ata9117(curve, wsol, tp), false, true),
            Meta(user, true, true), Meta(PumpLocalTx9117.ata9117(user, mint, baseProgram), false, true), Meta(PumpLocalTx9117.ata9117(user, wsol, tp), false, true),
            Meta(pda(listOf("user_volume_accumulator".toByteArray(), key(user)), PumpLocalTx9117.PUMP_PROGRAM_9117), false, true),
            Meta(PumpLocalTx9117.FEE_CONFIG_9117, false, false), Meta(buyback, false, true), Meta(SYSTEM, false, false),
            Meta(PUMP_EVENT_AUTHORITY_9118, false, false), Meta(PumpLocalTx9117.PUMP_PROGRAM_9117, false, false),
        )
        return compile(user, listOf(
            Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(140_000)),
            Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L))),
            Ix(PumpLocalTx9117.PUMP_PROGRAM_9117, metas, DISC_SELL_V3_9118 + le64(amount) + le64(minSol)),
        ))
    }

    private fun compile(payer: String, ixs: List<Ix>): String {
        val keys = LinkedHashMap<String, BooleanArray>()
        fun add(k: String, s: Boolean, w: Boolean) { val e = keys.getOrPut(k) { BooleanArray(2) }; e[0] = e[0] || s; e[1] = e[1] || w }
        add(payer, true, true)
        for (ix in ixs) { ix.metas.forEach { add(it.key, it.signer, it.writable) }; add(ix.program, false, false) }
        val ordered = keys.entries.sortedWith(compareBy({ it.key != payer }, { !it.value[0] }, { !it.value[1] })).map { it.key to it.value }
        val index = ordered.withIndex().associate { it.value.first to it.index }
        val out = ByteArrayOutputStream()
        out.write(0x80); out.write(ordered.count { it.second[0] }); out.write(ordered.count { it.second[0] && !it.second[1] })
        out.write(ordered.count { !it.second[0] && !it.second[1] })
        sv(out, ordered.size); ordered.forEach { out.write(key(it.first)) }
        out.write(ByteArray(32))   // blockhash: PumpLanding8288.freshen8288 writes ours
        sv(out, ixs.size)
        for (ix in ixs) {
            out.write(index.getValue(ix.program)); sv(out, ix.metas.size); ix.metas.forEach { out.write(index.getValue(it.key)) }
            sv(out, ix.data.size); out.write(ix.data)
        }
        sv(out, 0)
        return Base64.getEncoder().encodeToString(byteArrayOf(1) + ByteArray(64) + out.toByteArray())
    }

    private fun sv(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) { val b = v and 0x7f; v = v ushr 7; if (v == 0) { out.write(b); return }; out.write(b or 0x80) }
    }

    // ── resolving a route from the chain (our RPC) ──

    @Volatile private var global9118: Pair<Long, Global9118>? = null

    private fun accounts(wallet: SolanaWallet, keys: List<String>): List<org.json.JSONObject?> {
        sellReadUntil9730.get()?.let { until -> return accountsOf9730(keys, wallet.boundedTradeRead9292("getMultipleAccounts", params9730(keys), until - System.currentTimeMillis())) }
        val r = wallet.tradeRead9258("getMultipleAccounts", params9730(keys))   // V5.0.9258 — hedged
        return accountsOf9730(keys, r)
    }
    private fun params9730(keys: List<String>) = org.json.JSONArray().put(org.json.JSONArray().apply { keys.forEach { put(it) } })
        .put(org.json.JSONObject().put("encoding", "base64").put("commitment", "processed"))
    private fun accountsOf9730(keys: List<String>, r: org.json.JSONObject?): List<org.json.JSONObject?> {
        val v = r?.optJSONObject("result")?.optJSONArray("value") ?: return keys.map { null }
        return keys.indices.map { v.optJSONObject(it) }
    }
    private fun data(o: org.json.JSONObject?): ByteArray? = o?.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }?.let { Base64.getDecoder().decode(it) }

    private fun global(wallet: SolanaWallet, nowMs: Long): Global9118 {
        global9118?.takeIf { nowMs - it.first < 60_000L }?.let { return it.second }
        val g = data(accounts(wallet, listOf(PUMP_GLOBAL_9118)).firstOrNull())?.let { decodeGlobal9118(it) } ?: Global9118(15_000_000L, 0L)
        global9118 = nowMs to g
        return g
    }

    /** [mint]'s token program (its owner) and the hop it trades on (live curve, else its canonical pool against [quoteGuess]). */
    private fun hopFor(wallet: SolanaWallet, mint: String, nowMs: Long): Pair<String, Hop9118>? {
        val curveKey = curveOf9118(mint)
        // V5.0.9206 — one read answers a curve coin and names a migrated coin's pool (was two to three reads in a row in front
        //    of every local build): the curve, the mint, the curve's token account under either token program, and the
        //    canonical SOL pool the coin migrates to.
        val wsol = PumpLocalTx9117.WSOL_9117
        val solPool = canonicalPool9118(mint, wsol)
        // V5.0.9574 R159 — the SOL pool's two vaults are its associated token accounts: asked in the same read, so a migrated
        //    coin's route is one chain read (was two: the pool, then its vaults). [poolVaultsInRead9574] keeps them only when
        //    they are exactly the vaults the pool account names.
        val vaultKeys9574 = poolVaultKeys9574(solPool, mint, wsol)
        val first = accounts(wallet, listOf(curveKey, mint, PumpLocalTx9117.ata9117(curveKey, mint, PumpLocalTx9117.TOKEN_PROGRAM_9117),
            PumpLocalTx9117.ata9117(curveKey, mint, PumpLocalTx9117.TOKEN_2022_9117), solPool) + vaultKeys9574)
        val program = first[1]?.optString("owner").orEmpty().takeIf { it == PumpLocalTx9117.TOKEN_PROGRAM_9117 || it == PumpLocalTx9117.TOKEN_2022_9117 } ?: return null
        val curve = first[0]?.takeIf { it.optString("owner") == PumpLocalTx9117.PUMP_PROGRAM_9117 }
            ?.let { data(it) }?.let { PumpLocalTx9117.decodeCurve9117(it) }
        if (curve != null) PumpMints9105.confirm9105(mint, "CURVE_ACCOUNT_READ", nowMs)
        if (curve != null && !curve.complete) {
            val baseAmt = tokenAmount9118(data(first[if (program == PumpLocalTx9117.TOKEN_PROGRAM_9117) 2 else 3]))
            return program to Hop9118.Curve(mint, curve.quoteMint, curve, program, baseAmt, global(wallet, nowMs))
        }
        // migrated: the canonical pool against the curve's quote (wrapped SOL when unknown)
        val quote = curve?.quoteMint ?: wsol
        val poolKey = if (quote == wsol) solPool else canonicalPool9118(mint, quote)
        val account = if (quote == wsol) first[4] else accounts(wallet, listOf(poolKey)).firstOrNull()
        val pool = account?.takeIf { it.optString("owner") == AMM_PROGRAM_9118 }?.let { data(it) }
            ?.let { decodePool9118(it) }?.takeIf { it.baseMint == mint && it.quoteMint == quote }
            ?: run { if (curve == null) noRoute9206.set(true); return null }   // the chain answered: no curve account and no canonical pool (a complete curve awaiting its pool is asked again)
        PumpMints9105.confirm9105(mint, "CANONICAL_POOL_ACCOUNT", nowMs)
        val vaults = (if (quote == wsol) poolVaultsInRead9574(pool, vaultKeys9574, first.drop(5)) else null)
            ?.also { vaultsInRead9574.incrementAndGet() }
            ?: accounts(wallet, listOf(pool.baseVault, pool.quoteVault)).also { vaultsReadAgain9574.incrementAndGet() }
        val base = tokenAmount9118(data(vaults[0])); val q = tokenAmount9118(data(vaults[1]))
        if (base <= 0L || q < 0L) return null
        return program to Hop9118.Pool(mint, pool.quoteMint, poolKey, pool, base, q, program)
    }

    /** V5.0.9574 R159 — the SOL pool's vault candidates: its base-coin account under either token program, then its wrapped-SOL account. */
    internal fun poolVaultKeys9574(pool: String, mint: String, wsol: String): List<String> = listOf(
        PumpLocalTx9117.ata9117(pool, mint, PumpLocalTx9117.TOKEN_PROGRAM_9117),
        PumpLocalTx9117.ata9117(pool, mint, PumpLocalTx9117.TOKEN_2022_9117),
        PumpLocalTx9117.ata9117(pool, wsol, PumpLocalTx9117.TOKEN_PROGRAM_9117))

    /**
     * Pure (V5.0.9574): the [pool]'s base and quote vault accounts out of the same read, in that order, only when the pool
     * account names exactly the keys asked ([keys] from [poolVaultKeys9574], [read] the three answers) and the chain
     * answered both; null sends the route to today's separate vault read.
     */
    internal fun poolVaultsInRead9574(pool: Pool9118, keys: List<String>, read: List<org.json.JSONObject?>): List<org.json.JSONObject?>? {
        if (keys.size != 3 || read.size < 3) return null
        val baseAt = when (pool.baseVault) { keys[0] -> 0; keys[1] -> 1; else -> return null }
        if (pool.quoteVault != keys[2]) return null
        val base = read[baseAt] ?: return null
        val q = read[2] ?: return null
        return listOf(base, q)
    }

    private val vaultsInRead9574 = java.util.concurrent.atomic.AtomicLong()
    private val vaultsReadAgain9574 = java.util.concurrent.atomic.AtomicLong()
    /** V5.0.9574 — how many migrated-coin routes took their vaults from the first read, and how many read them again. */
    fun line9574(): String = "poolVaults9574{inFirstRead=${vaultsInRead9574.get()} readAgain=${vaultsReadAgain9574.get()}}"

    private val noRoute9206 = ThreadLocal<Boolean>()
    /** V5.0.9206 — did this thread's last [resolve9118] end because the chain shows no live curve and no canonical pool for the coin? */
    internal fun lastResolveNoRoute9206(): Boolean = noRoute9206.get() == true

    /**
     * Pure (V5.0.9206): the share of a sell's value the route's own depth takes (constant product, fees apart), percent —
     * what a quote calls price impact. [hops] in sell order (coin side first).
     */
    internal fun sellImpactPct9206(hops: List<Hop9118>, amountIn: Long): Double {
        var x = amountIn
        var keep = 1.0
        for (h in hops) {
            val base = when (h) { is Hop9118.Curve -> h.curve.virtualTokens; is Hop9118.Pool -> h.baseReserve }
            if (x <= 0L || base <= 0L) return 100.0
            keep *= base.toDouble() / (base.toDouble() + x.toDouble())
            x = sellOut9118(h, x)
        }
        return (1.0 - keep) * 100.0
    }

    /** The route from SOL to [mint] (buy order, SOL side first), following pump-coin quotes up to [MAX_HOPS_9118]; with [mint]'s token program. */
    internal fun resolve9118(wallet: SolanaWallet, mint: String, nowMs: Long = System.currentTimeMillis()): Pair<String, List<Hop9118>>? {
        noRoute9206.set(false)
        val (program, last) = hopFor(wallet, mint, nowMs) ?: return null
        val chain = ArrayList<Hop9118>(); chain += last
        while (chain.first().quote != PumpLocalTx9117.WSOL_9117 && chain.size < MAX_HOPS_9118) {
            val (_, prev) = hopFor(wallet, chain.first().quote, nowMs) ?: return null   // a non-pump quote (USDC, xStock) has no pump hop
            chain.add(0, prev)
        }
        keep9730(mint, program, chain, nowMs)
        return program to chain
    }

    // ── V5.0.9730 (R012) §A_STOP_IS_BUILT_FROM_WHAT_THE_PHONE_ALREADY_KNOWS — 25 Dec, CBDKuM: the stop waited 2.5 s for this
    //    route read, 4.5 s for a quote, then 4 s for a remote build, and was sent 14.2 s after its call; the owner's own sale of
    //    the same coin, its read answered, was sent in 0.7 s. Nothing in the read is new to a held coin but the reserves, and
    //    those are streamed: when the node has not answered in [SELL_READ_MS_9730], the sell is built from the route its buy
    //    (or last sale) resolved and the reserves on file, never older than an exit price may be. ──
    internal const val SELL_READ_MS_9730 = 1_200L
    private const val KEPT_MAX_9730 = 256
    private class Kept9730(val program: String, val hop: Hop9118, val atMs: Long)
    private val kept9730 = java.util.concurrent.ConcurrentHashMap<String, Kept9730>()
    private val sellReadUntil9730 = ThreadLocal<Long?>()
    private val keptUsed9730 = java.util.concurrent.atomic.AtomicLong()

    private fun keep9730(mint: String, program: String, hops: List<Hop9118>, nowMs: Long) {
        val hop = hops.singleOrNull()?.takeIf { it.quote == PumpLocalTx9117.WSOL_9117 } ?: return
        if (kept9730.size >= KEPT_MAX_9730 && !kept9730.containsKey(mint)) kept9730.minByOrNull { it.value.atMs }?.let { kept9730.remove(it.key) }
        kept9730[mint] = Kept9730(program, hop, nowMs)
    }

    /** Pure: [hop] with these reserves (SOL and coins in UI units; every pump coin has 6 decimals), or null when they are not a state. */
    internal fun withReserves9730(hop: Hop9118, sol: Double, tokens: Double): Hop9118? {
        if (!sol.isFinite() || !tokens.isFinite() || sol <= 0.0 || tokens <= 0.0) return null
        val lamports = (sol * 1e9).toLong(); val raw = (tokens * 1e6).toLong()
        return when (hop) {
            // V5.0.9920 — the curve's tokens left move with its reserves (virtual less real is fixed for a curve's life); they were
            // kept at the buy's read
            is Hop9118.Curve -> hop.curve.let { c -> Hop9118.Curve(hop.base, hop.quote, PumpLocalTx9117.Curve9117(raw, lamports,
                (raw - (c.virtualTokens - c.realTokens)).coerceAtLeast(0L), false,
                c.mayhem, c.cashback, c.quoteMint, c.creatorFeeBps, c.realQuote), hop.baseProgram, hop.curveBaseAmount, hop.global) }
            is Hop9118.Pool -> Hop9118.Pool(hop.base, hop.quote, hop.pool, hop.state, raw, lamports, hop.baseProgram)
        }
    }

    /** The kept route of a held coin on its present reserves; null when the coin moved venue or no read is fresh enough. */
    private fun fromFile9730(mint: String, nowMs: Long): Pair<String, List<Hop9118>>? {
        val k = kept9730[mint] ?: return null
        val maxAge = com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198
        val hop = when (k.hop) {
            // V5.0.9920 (R506) — a curve its last trade filled has migrated: the kept curve route is not built (fresh read only)
            is Hop9118.Curve -> com.lifecyclebot.engine.truth.CurveReserves7951.activeExitObservation(mint, nowMs, maxAge)
                ?.takeIf { obs -> !curveFilled9920(k.hop.curve, obs.virtualTokens).also { if (it) filledRefused9920.incrementAndGet() } }
                ?.let { withReserves9730(k.hop, it.virtualSol, it.virtualTokens) }
            is Hop9118.Pool -> com.lifecyclebot.engine.truth.OnChainDepth8038.freshRead8198(mint, maxAge, nowMs)
                ?.takeIf { it.pool == k.hop.pool }?.let { withReserves9730(k.hop, it.vaultSol, it.baseTokens) }
        } ?: return null
        return k.program to listOf(hop)
    }

    /**
     * V5.0.9920 §R506_A_FILLED_CURVE_IS_NOT_SOLD_ON_ITS_KEPT_ROUTE — a guard: once a held coin's curve has filled and stopped
     * trading, the stream's last curve row stays "unchanged" and so fresh (CurveReserves7951.knownAt9729), and [fromFile9730]
     * would build the sale on the kept curve hop, which the program refuses on a complete curve; only a fresh read names the
     * pool. A curve's virtual less real tokens is fixed for its life, so a row at or under that floor is a filled curve. Pure.
     * Corrected 5.0.9924: UXK6kw (5.0.9902 live) was not such a coin. Its curve read on chain still held about 655 M tokens at
     * its sale (slot 487907938); the sale was a local multi_hop_swap through its curve, landed once at +1,077 s, about 15 s
     * after the coin fell from about +14 % to +4 % gross between +1,058 s and +1,063 s.
     */
    internal fun curveFilled9920(kept: PumpLocalTx9117.Curve9117, virtualTokensUi: Double): Boolean {
        val floorRaw = kept.virtualTokens - kept.realTokens
        return floorRaw > 0L && virtualTokensUi.isFinite() && (virtualTokensUi * 1e6).toLong() <= floorRaw
    }
    private val filledRefused9920 = java.util.concurrent.atomic.AtomicLong()

    /** [resolve9118] for a sale: a held coin whose route and reserves are on file does not wait longer than [SELL_READ_MS_9730] for the node. */
    internal fun resolveSell9730(wallet: SolanaWallet, mint: String): Pair<String, List<Hop9118>>? {
        if (fromFile9730(mint, System.currentTimeMillis()) == null) return resolve9118(wallet, mint)
        sellReadUntil9730.set(System.currentTimeMillis() + SELL_READ_MS_9730)
        val read = try { resolve9118(wallet, mint) } catch (_: Exception) { null } finally { sellReadUntil9730.remove() }
        if (read != null || lastResolveNoRoute9206()) return read
        return fromFile9730(mint, System.currentTimeMillis())?.also {
            keptUsed9730.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LOCAL_SELL_FROM_KEPT_ROUTE_9730") } catch (_: Throwable) {}
        }
    }
    fun line9730(): String = "sellRouteOnFile9730{kept=${kept9730.size} used=${keptUsed9730.get()} filledCurveRefused9920=${filledRefused9920.get()} rule=a held coin's sale is built from its kept route " +
        "and streamed reserves when the node has not answered in ${SELL_READ_MS_9730} ms}"
}
