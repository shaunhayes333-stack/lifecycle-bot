package com.lifecyclebot.network

import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * V5.0.9124 §A_PAIRED_COIN_IS_BOUGHT_WITH_SOL_IN_ONE_TRANSACTION — owner, 30 Nov 19:02: "pumpfun automatically swaps the coin
 * to the pair on their app". A coin on a pump curve paired with a token that is NOT a pump coin (USDC, an xStock such as
 * GROKTIMUS's TSLAx, a wrapped major) has no pump hop from SOL (PumpRoute9118 refuses it), and PumpPortal's documented
 * trade API takes SOL amounts and a pool selector only. pump.fun's custom-pairs doc says such a trade "may be routed
 * through more than one pool". This does it as ONE atomic transaction:
 *
 *   1. Jupiter's own SOL -> quote-token swap, as instructions (JupiterApi.quoteAndInstructions9124: setup creates the
 *      wallet's quote-token account and wraps SOL; the swap; cleanup unwraps), with its address lookup tables;
 *   2. pump `buy_exact_quote_in_v3` (TRADE_V3.md, 17 accounts) on the coin's curve, spending EXACTLY the swap's guaranteed
 *      minimum (Jupiter `otherAmountThreshold`), with the minimum tokens from the curve's constant product (fee bound,
 *      slippage) — PumpLocalTx9117.minTokensOut9117 on the curve's own quote-unit reserves.
 *
 * Both land or neither does: the wallet never holds the quote token except the swap's out above its guaranteed minimum
 * (up to the slippage, left in the wallet). The buyback recipient for a token-paired coin is that wallet's quote-token
 * account (TRADE_V3.md); it is created idempotently first (once per quote mint, its rent paid by us). The message is v0
 * with Jupiter's lookup tables ([compileV0WithLookups9124]); our blockhash, the Sender tip and the proof gate apply as for
 * every local pump build.
 */
object PairedBuy9124 {
    private const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    private const val SYSTEM = "11111111111111111111111111111111"
    private const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"
    internal val DISC_BUY_EXACT_QUOTE_IN_V3 = PumpLocalTx9117.DISC_BUY_EXACT_QUOTE_IN_V3_9117
    const val CU_LIMIT_9124 = 400_000

    internal class Meta(val key: String, val signer: Boolean, val writable: Boolean)
    internal class Ix(val program: String, val metas: List<Meta>, val data: ByteArray)

    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun pda(seeds: List<ByteArray>, program: String) = PumpCurveKeys7269.findProgramAddress7392(seeds, program) ?: error("no PDA")

    /** Pure: one Jupiter instruction JSON ({programId, accounts[{pubkey,isSigner,isWritable}], data base64}). */
    internal fun jupiterIx9124(o: JSONObject): Ix {
        val accs = o.optJSONArray("accounts") ?: JSONArray()
        return Ix(o.getString("programId"), List(accs.length()) { i -> accs.getJSONObject(i).let { Meta(it.getString("pubkey"), it.optBoolean("isSigner"), it.optBoolean("isWritable")) } },
            Base64.getDecoder().decode(o.optString("data", "")))
    }

    /** Pure: Jupiter's setup + swap + cleanup instructions (its compute-budget instructions are replaced by ours). */
    internal fun jupiterIxs9124(r: JSONObject): List<Ix> {
        val out = ArrayList<Ix>()
        r.optJSONArray("setupInstructions")?.let { a -> for (i in 0 until a.length()) out += jupiterIx9124(a.getJSONObject(i)) }
        out += jupiterIx9124(r.getJSONObject("swapInstruction"))
        r.optJSONObject("cleanupInstruction")?.let { out += jupiterIx9124(it) }
        return out
    }

    /** Pure: the addresses an address-lookup-table account holds (56-byte header, then 32-byte keys). */
    internal fun lookupAddresses9124(data: ByteArray): List<String> =
        if (data.size < 56) emptyList() else List((data.size - 56) / 32) { i -> Base58.base58Encode(data.copyOfRange(56 + i * 32, 88 + i * 32)) }

    /** The v3 paired buy instruction: [mint] (token program [baseProgram]) bought with [spendable] of [quoteMint] ([quoteProgram]). */
    internal fun pairedBuyIx9124(user: String, mint: String, baseProgram: String, quoteMint: String, quoteProgram: String,
                                 spendable: Long, minTokens: Long): Pair<Ix, Ix> {
        val pump = PumpLocalTx9117.PUMP_PROGRAM_9117
        val curve = PumpRoute9118.curveOf9118(mint)
        val buybackWallet = PumpLocalTx9117.BUYBACK_9117[(Base58.base58Decode(mint)[0].toInt() and 0xff) % PumpLocalTx9117.BUYBACK_9117.size]
        val buybackAta = PumpLocalTx9117.ata9117(buybackWallet, quoteMint, quoteProgram)
        val createBuyback = Ix(ATA_PROGRAM, listOf(Meta(user, true, true), Meta(buybackAta, false, true), Meta(buybackWallet, false, false),
            Meta(quoteMint, false, false), Meta(SYSTEM, false, false), Meta(quoteProgram, false, false)), byteArrayOf(1))
        val metas = listOf(
            Meta(PumpRoute9118.PUMP_GLOBAL_9118, false, false), Meta(mint, false, false), Meta(quoteMint, false, false),
            Meta(baseProgram, false, false), Meta(quoteProgram, false, false),
            Meta(curve, false, true), Meta(PumpLocalTx9117.ata9117(curve, mint, baseProgram), false, true),
            Meta(PumpLocalTx9117.ata9117(curve, quoteMint, quoteProgram), false, true),
            Meta(user, true, true), Meta(PumpLocalTx9117.ata9117(user, mint, baseProgram), false, true),
            Meta(PumpLocalTx9117.ata9117(user, quoteMint, quoteProgram), false, true),
            Meta(pda(listOf("user_volume_accumulator".toByteArray(), Base58.base58Decode(user)), pump), false, true),
            Meta(PumpLocalTx9117.FEE_CONFIG_9117, false, false), Meta(buybackAta, false, true), Meta(SYSTEM, false, false),
            Meta(PumpRoute9118.PUMP_EVENT_AUTHORITY_9118, false, false), Meta(pump, false, false),
        )
        return createBuyback to Ix(pump, metas, DISC_BUY_EXACT_QUOTE_IN_V3 + le64(spendable) + le64(minTokens) + byteArrayOf(0))
    }

    /** The whole unsigned transaction: our compute budget, Jupiter's SOL -> quote swap, the coin account, the buyback account, the buy. */
    internal fun pairedTx9124(user: String, mint: String, baseProgram: String, quoteMint: String, quoteProgram: String,
                              jupiter: JSONObject, spendable: Long, minTokens: Long, microLamports: Long,
                              tables: Map<String, List<String>>): String {
        val (createBuyback, buy) = pairedBuyIx9124(user, mint, baseProgram, quoteMint, quoteProgram, spendable, minTokens)
        val coinAta = Ix(ATA_PROGRAM, listOf(Meta(user, true, true), Meta(PumpLocalTx9117.ata9117(user, mint, baseProgram), false, true),
            Meta(user, false, false), Meta(mint, false, false), Meta(SYSTEM, false, false), Meta(baseProgram, false, false)), byteArrayOf(1))
        val ixs = ArrayList<Ix>()
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(CU_LIMIT_9124))
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L)))
        ixs += jupiterIxs9124(jupiter)
        ixs += coinAta; ixs += createBuyback; ixs += buy
        return compileV0WithLookups9124(user, ixs, tables)
    }

    // ── V5.0.9400 §A_PAIRED_COIN_IS_SOLD_BACK_TO_SOL_IN_ONE_TRANSACTION ─────────────────────────────────────────────────
    // The mirror of the 9124 buy: pump `sell_v3` on the coin's curve (the same 17 accounts as the v3 buy, TRADE_V3.md;
    // PumpRoute9118.sellV3Tx9118 is the SOL form) selling [amount] base units for at least [minQuote] of the quote token,
    // then Jupiter's quote -> SOL swap of EXACTLY that guaranteed minimum (its setup / swap / cleanup; cleanup unwraps).
    // Both land or neither does. The quote above the minimum (the slippage) stays in the wallet's quote-token account, as
    // the buy leaves it. Before this a coin bought on a curve paired with a non-pump token had no local sell
    // (PumpRoute9118.resolve9118: "a non-pump quote has no pump hop").

    /** Pure: the guaranteed quote out of selling [amount] on [c] — the constant product, the curve and creator fees, less [slipPct] %. */
    internal fun sellMinQuote9400(c: PumpLocalTx9117.Curve9117, amount: Long, slipPct: Int): Long {
        if (amount <= 0L || c.virtualTokens <= 0L || c.virtualQuote <= 0L || c.complete) return 0L
        val bi = java.math.BigInteger::valueOf
        val gross = bi(c.virtualQuote) * bi(amount) / (bi(c.virtualTokens) + bi(amount))
        val fee = PumpRoute9118.CURVE_FEE_BPS_9118 + c.creatorFeeBps.coerceIn(0L, 1_000L)
        val net = gross * bi(10_000L - fee) / bi(10_000L)
        return (net * bi((100 - slipPct.coerceIn(1, 99)).toLong()) / bi(100L)).toLong()
    }

    /** Pure: the share of the spot value [amount] loses to the curve's own depth on a sell (%). */
    internal fun sellImpactPct9400(c: PumpLocalTx9117.Curve9117, amount: Long): Double {
        if (amount <= 0L || c.virtualTokens <= 0L) return 0.0
        return amount.toDouble() / (c.virtualTokens.toDouble() + amount.toDouble()) * 100.0
    }

    /** The sell's own instructions: the wallet's quote-token account and the buyback account (idempotent), then `sell_v3`. */
    internal fun pairedSellIxs9400(user: String, mint: String, baseProgram: String, quoteMint: String, quoteProgram: String,
                                   amount: Long, minQuote: Long): List<Ix> {
        val (createBuyback, buy) = pairedBuyIx9124(user, mint, baseProgram, quoteMint, quoteProgram, 0L, 0L)
        val quoteAta = Ix(ATA_PROGRAM, listOf(Meta(user, true, true), Meta(PumpLocalTx9117.ata9117(user, quoteMint, quoteProgram), false, true),
            Meta(user, false, false), Meta(quoteMint, false, false), Meta(SYSTEM, false, false), Meta(quoteProgram, false, false)), byteArrayOf(1))
        return listOf(quoteAta, createBuyback, Ix(buy.program, buy.metas, PumpRoute9118.DISC_SELL_V3_9118 + le64(amount) + le64(minQuote)))
    }

    /** The whole unsigned paired sell: our compute budget, the curve sell, Jupiter's quote -> SOL swap of the sell's minimum. */
    internal fun pairedSellTx9400(user: String, mint: String, baseProgram: String, quoteMint: String, quoteProgram: String,
                                  amount: Long, minQuote: Long, jupiter: JSONObject, microLamports: Long, tables: Map<String, List<String>>): String {
        val ixs = ArrayList<Ix>()
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(CU_LIMIT_9124))
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L)))
        ixs += pairedSellIxs9400(user, mint, baseProgram, quoteMint, quoteProgram, amount, minQuote)
        ixs += jupiterIxs9124(jupiter)
        return compileV0WithLookups9124(user, ixs, tables)
    }

    // Until one paired sell has landed, a second token-paired coin is not bought while one bought this way may still be held:
    // the first position proves the sell (its sell is simulated before it is sent, PumpLocalProof9117.mustSimulateSell9206).
    private val held9400 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val sellsLanded9400 = java.util.concurrent.atomic.AtomicLong(0L)
    private val buysHeld9400 = java.util.concurrent.atomic.AtomicLong(0L)
    private const val HELD_FORGET_MS_9400 = 2L * 60L * 60_000L
    private const val FILE_9400 = "paired_sells_9400.txt"
    @Volatile private var loaded9400 = false

    private fun file9400(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9400) } } catch (_: Throwable) { null }
    private fun load9400() {
        if (loaded9400) return
        loaded9400 = true
        try { file9400()?.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull()?.let { sellsLanded9400.set(it) } } catch (_: Throwable) {}
    }

    /** Pure: may a token-paired coin be bought now? */
    internal fun buyOpen9400(sellsLanded: Long, heldUnproven: Int): Boolean = sellsLanded > 0L || heldUnproven == 0

    /**
     * V5.0.9842 §ONLY_A_HELD_PAIRED_COIN_HOLDS_THE_NEXT (R302) — the hold was noted when the paired buy was BUILT, before the
     * final refusal, the send and the landing: a build that was then refused, never sent or never landed held every other
     * USDC / xStock paired buy shut for 2 hours. Pure: does the note made at [notedAtMs] still hold? While its buy may still
     * be in flight ([IN_FLIGHT_MS_9842] from the build) yes; after that only while the live book [held] the coin.
     */
    internal fun stillHeld9842(notedAtMs: Long, nowMs: Long, held: Boolean): Boolean =
        nowMs - notedAtMs in 0L..IN_FLIGHT_MS_9842 || (held && nowMs - notedAtMs in 0L..HELD_FORGET_MS_9400)
    private const val IN_FLIGHT_MS_9842 = 120_000L

    private fun heldLive9842(mint: String): Boolean = try {
        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().any { it.mint == mint && it.mode == "live" }
    } catch (_: Throwable) { true }   // an unreadable book keeps the hold (the first paired sell is still unproven)

    fun buyOpen9400(nowMs: Long = System.currentTimeMillis()): Boolean {
        load9400()
        held9400.entries.removeIf { (mint, at) -> !stillHeld9842(at, nowMs, heldLive9842(mint)) }
        val open = buyOpen9400(sellsLanded9400.get(), held9400.size)
        if (!open) buysHeld9400.incrementAndGet()
        return open
    }

    fun noteBought9400(mint: String, nowMs: Long = System.currentTimeMillis()) { held9400[mint.trim()] = nowMs }

    fun noteSellLanded9400(mint: String) {
        load9400()
        held9400.remove(mint.trim())
        val n = sellsLanded9400.incrementAndGet()
        try { file9400()?.writeText(n.toString()) } catch (_: Throwable) {}
    }

    fun statusLine9400(): String = "pairedSell9400{landed=${sellsLanded9400.get()} heldUnproven=${held9400.size} buysHeld=${buysHeld9400.get()}}"

    /**
     * Pure: a v0 message for [payer] and [ixs] using the lookup [tables] (address -> its keys): signers and invoked programs
     * stay static; every other key found in a table is loaded from it (writable indexes, then readonly, per table in order).
     */
    internal fun compileV0WithLookups9124(payer: String, ixs: List<Ix>, tables: Map<String, List<String>>,
                                          /** V5.0.9239 — a blockhash to write (Jupiter /build's own); null = zero, freshen8288 writes ours. */
                                          blockhash: ByteArray? = null): String {
        val flags = LinkedHashMap<String, BooleanArray>()   // key -> [signer, writable]
        fun add(k: String, s: Boolean, w: Boolean) { val e = flags.getOrPut(k) { BooleanArray(2) }; e[0] = e[0] || s; e[1] = e[1] || w }
        add(payer, true, true)
        val programs = HashSet<String>()
        for (ix in ixs) { ix.metas.forEach { add(it.key, it.signer, it.writable) }; add(ix.program, false, false); programs += ix.program }
        val tableOf = HashMap<String, Pair<String, Int>>()   // key -> (table, index)
        for ((t, keys) in tables) keys.forEachIndexed { i, k -> if (k !in tableOf) tableOf[k] = t to i }
        val loadable = flags.filter { (k, f) -> !f[0] && k !in programs && k in tableOf }.keys
        val static = flags.entries.filter { it.key !in loadable }
            .sortedWith(compareBy({ it.key != payer }, { !it.value[0] }, { !it.value[1] })).map { it.key to it.value }
        val usedTables = tables.keys.filter { t -> loadable.any { tableOf[it]?.first == t } }
        val loadedW = ArrayList<String>(); val loadedR = ArrayList<String>()
        val perTable = usedTables.map { t ->
            val w = loadable.filter { tableOf[it]!!.first == t && flags[it]!![1] }
            val r = loadable.filter { tableOf[it]!!.first == t && !flags[it]!![1] }
            loadedW += w; loadedR += r
            Triple(t, w.map { tableOf[it]!!.second }, r.map { tableOf[it]!!.second })
        }
        val order = static.map { it.first } + loadedW + loadedR
        val index = order.withIndex().associate { it.value to it.index }
        val out = ByteArrayOutputStream()
        out.write(0x80); out.write(static.count { it.second[0] }); out.write(static.count { it.second[0] && !it.second[1] })
        out.write(static.count { !it.second[0] && !it.second[1] })
        sv(out, static.size); static.forEach { out.write(Base58.base58Decode(it.first)) }
        out.write(blockhash?.takeIf { it.size == 32 } ?: ByteArray(32))   // blockhash: /build's, else PumpLanding8288.freshen8288 writes ours
        sv(out, ixs.size)
        for (ix in ixs) {
            out.write(index.getValue(ix.program)); sv(out, ix.metas.size); ix.metas.forEach { out.write(index.getValue(it.key)) }
            sv(out, ix.data.size); out.write(ix.data)
        }
        sv(out, perTable.size)
        for ((t, w, r) in perTable) {
            out.write(Base58.base58Decode(t)); sv(out, w.size); w.forEach { out.write(it) }; sv(out, r.size); r.forEach { out.write(it) }
        }
        return Base64.getEncoder().encodeToString(byteArrayOf(1) + ByteArray(64) + out.toByteArray())
    }

    private fun sv(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) { val b = v and 0x7f; v = v ushr 7; if (v == 0) { out.write(b); return }; out.write(b or 0x80) }
    }
}
