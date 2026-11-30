package com.lifecyclebot.network

import io.github.novacrypto.base58.Base58
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * V5.0.9119 §METEORA_DBC_IS_BUILT_HERE — owner, 30 Nov 18:06 / 18:19: Meteora coins too, locally. The curve coins the
 * winning pocket is made of (edge dataset 26-30 Nov: venue 4 = Meteora, 259 of 452 pocket coins; Believe / Bags launches)
 * trade on Meteora's Dynamic Bonding Curve (program dbcij3LW…). Source read: MeteoraAg/dynamic-bonding-curve (local copy,
 * 19 Nov 2026) — `swap` (Anchor `global:swap`; SwapParameters { amount_in u64, minimum_amount_out u64 }), SwapCtx accounts
 * in order + #[event_cpi] (event authority, program), and at most one remaining account, the instructions sysvar (taken
 * when the config's rate limiter is on; always passed here).
 *
 * The DBC price is a multi-segment concentrated-liquidity curve with a time / slot fee scheduler (very high at launch as an
 * anti-sniper fee), a rate limiter and a volatility fee. Instead of re-implementing that math, the amount out is QUOTED BY
 * SIMULATION: the swap is built with minimum 1, simulated on our RPC (replaceRecentBlockhash, the buyer's account returned
 * post-state), and the real transaction takes that exact amount less the caller's slippage. Whatever fee the pool charges
 * right now is inside the number.
 *
 * Pool account (8-byte discriminator, then PoolState; offsets verified against CurveCustody8881's live reads): config @72,
 * base_mint @136, base_vault @168, quote_vault @200, quote_reserve @240, pool_type @304 (1 = Token-2022 base), is_migrated
 * @305, migration_progress @308. Config: quote_mint @8.
 */
object MeteoraDbc9119 {
    const val DBC_PROGRAM_9119 = "dbcij3LWUppWqq96dh6gJWwBifmcGfLSB5D4DuSMaqN"
    const val DBC_POOL_AUTHORITY_9119 = "FhVo3mqL8PW5pH5U2CN4XE33DokiyZnUwuGpH2hmHLuM"
    private const val SYSVAR_INSTRUCTIONS = "Sysvar1nstructions1111111111111111111111111"
    private const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    private const val SYSTEM = "11111111111111111111111111111111"
    private const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"
    internal val POOL_DISC_9119 = byteArrayOf(213.toByte(), 224.toByte(), 5, 209.toByte(), 98, 69, 119, 92)
    internal val DISC_SWAP_9119: ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest("global:swap".toByteArray()).copyOf(8)
    const val CU_LIMIT_9119 = 250_000

    private fun key(b58: String): ByteArray = Base58.base58Decode(b58).also { require(it.size == 32) { "bad key $b58" } }
    private fun b58(b: ByteArray): String = Base58.base58Encode(b)

    internal class Pool9119(val config: String, val baseMint: String, val baseVault: String, val quoteVault: String,
                            val token2022Base: Boolean, val migrated: Boolean)

    /** Pure: a DBC pool account, or null (wrong discriminator / size). */
    internal fun decodePool9119(d: ByteArray): Pool9119? {
        if (d.size < 8 + 416 || !d.copyOfRange(0, 8).contentEquals(POOL_DISC_9119)) return null
        return Pool9119(b58(d.copyOfRange(72, 104)), b58(d.copyOfRange(136, 168)), b58(d.copyOfRange(168, 200)), b58(d.copyOfRange(200, 232)),
            d[304].toInt() == 1, d[305].toInt() != 0 || d[308].toInt() != 0)
    }

    /** Pure: a DBC config account's quote mint (@8), or null. */
    internal fun configQuote9119(d: ByteArray?): String? = if (d != null && d.size >= 40) b58(d.copyOfRange(8, 40)) else null

    private class Meta(val key: String, val signer: Boolean, val writable: Boolean)
    private class Ix(val program: String, val metas: List<Meta>, val data: ByteArray)
    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }

    /**
     * The unsigned v0 swap of [amountIn] on [poolKey] ([pool]; quote [quoteMint]) by [user]: a buy pays wrapped SOL
     * (created, funded, synced) for the base coin (its account created); a sell pays the coin for wrapped SOL. The
     * wrapped-SOL account is closed at the end unless [keepWsol] (a simulation reads its post-state).
     */
    internal fun swapTx9119(user: String, poolKey: String, pool: Pool9119, quoteMint: String, sell: Boolean, amountIn: Long,
                            minOut: Long, microLamports: Long, keepWsol: Boolean = false): String {
        val tp = PumpLocalTx9117.TOKEN_PROGRAM_9117
        val baseProgram = if (pool.token2022Base) PumpLocalTx9117.TOKEN_2022_9117 else tp
        val userBase = PumpLocalTx9117.ata9117(user, pool.baseMint, baseProgram)
        val userQuote = PumpLocalTx9117.ata9117(user, quoteMint, tp)
        val eventAuthority = PumpCurveKeys7269.findProgramAddress7392(listOf("__event_authority".toByteArray()), DBC_PROGRAM_9119) ?: error("no PDA")
        val swap = listOf(
            Meta(DBC_POOL_AUTHORITY_9119, false, false), Meta(pool.config, false, false), Meta(poolKey, false, true),
            Meta(if (sell) userBase else userQuote, false, true), Meta(if (sell) userQuote else userBase, false, true),
            Meta(pool.baseVault, false, true), Meta(pool.quoteVault, false, true),
            Meta(pool.baseMint, false, false), Meta(quoteMint, false, false), Meta(user, true, true),
            Meta(baseProgram, false, false), Meta(tp, false, false),
            Meta(DBC_PROGRAM_9119, false, false),   // referral_token_account: None
            Meta(eventAuthority, false, false), Meta(DBC_PROGRAM_9119, false, false),
            Meta(SYSVAR_INSTRUCTIONS, false, false),
        )
        fun createAta(owner: String, mint: String, program: String) = Ix(ATA_PROGRAM, listOf(Meta(user, true, true),
            Meta(PumpLocalTx9117.ata9117(owner, mint, program), false, true), Meta(owner, false, false), Meta(mint, false, false),
            Meta(SYSTEM, false, false), Meta(program, false, false)), byteArrayOf(1))
        val wsol = quoteMint == PumpLocalTx9117.WSOL_9117
        val ixs = ArrayList<Ix>()
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(CU_LIMIT_9119))
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L)))
        ixs += createAta(user, quoteMint, tp)
        if (!sell) ixs += createAta(user, pool.baseMint, baseProgram)
        if (!sell && wsol) {
            ixs += Ix(SYSTEM, listOf(Meta(user, true, true), Meta(userQuote, false, true)), le32(2) + le64(amountIn))
            ixs += Ix(tp, listOf(Meta(userQuote, false, true)), byteArrayOf(17))   // SyncNative
        }
        ixs += Ix(DBC_PROGRAM_9119, swap, DISC_SWAP_9119 + le64(amountIn) + le64(minOut.coerceAtLeast(1L)))
        if (wsol && !keepWsol) ixs += Ix(tp, listOf(Meta(userQuote, false, true), Meta(user, false, true), Meta(user, true, false)), byteArrayOf(9))
        return compile(user, ixs)
    }

    /** Pure: the token amount of a simulated account's post-state (base64 data, u64 @64), or -1. */
    internal fun simulatedAmount9119(sim: org.json.JSONObject): Long {
        val acc = sim.optJSONObject("result")?.optJSONObject("value")?.optJSONArray("accounts")?.optJSONObject(0) ?: return -1L
        val b = acc.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }?.let { Base64.getDecoder().decode(it) } ?: return -1L
        return PumpRoute9118.tokenAmount9118(b)
    }

    /** Pure: the simulation's error, or null when it ran clean. */
    internal fun simulatedError9119(sim: org.json.JSONObject): String? {
        sim.optJSONObject("error")?.let { return "RPC error: ${it.optString("message").take(100)}" }
        val err = sim.optJSONObject("result")?.optJSONObject("value")?.opt("err") ?: return "no simulation result"
        return if (err == org.json.JSONObject.NULL) null else "Simulate failed: ${err.toString().take(120)}"
    }

    /**
     * The exact out of [txBase64] for [outAccount] by simulation on [wallet]'s RPC (blockhash replaced, signatures not
     * verified), net of the account's [before] balance; with the simulation error when it failed.
     */
    internal fun quoteBySimulation9119(wallet: SolanaWallet, txBase64: String, outAccount: String, before: Long): Pair<Long, String?> {
        val sim = wallet.rpcCall("simulateTransaction", org.json.JSONArray().put(txBase64).put(org.json.JSONObject()
            .put("encoding", "base64").put("sigVerify", false).put("replaceRecentBlockhash", true).put("commitment", "processed")
            .put("accounts", org.json.JSONObject().put("encoding", "base64").put("addresses", org.json.JSONArray().put(outAccount)))))
        simulatedError9119(sim)?.let { return -1L to it }
        val after = simulatedAmount9119(sim)
        return (if (after >= 0L) after - before.coerceAtLeast(0L) else -1L) to null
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
        out.write(ByteArray(32))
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
}

/**
 * V5.0.9119 — a venue's own local-build switch (the pump builder keeps PumpLocalProof9117): [OFF_AFTER_9119] failed
 * simulations or sends in a row turn that venue's local build off for the session, without touching another venue's.
 * A DBC build is always simulated (its amount out is quoted by simulation), so its proof is that quote run clean.
 */
class LocalProof9119(private val venue: String) {
    private val failedInRow = java.util.concurrent.atomic.AtomicInteger(0)
    private val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    @Volatile private var lastError = ""
    fun enabled(): Boolean = failedInRow.get() < OFF_AFTER_9119
    fun inc(k: String) { counts.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet() }
    fun note(error: String?) {
        if (error == null) { failedInRow.set(0); inc("simClean") } else { failedInRow.incrementAndGet(); lastError = error.take(120); inc("simFailed") }
    }
    /** V5.0.9127 — a sent build's outcome on chain counts toward the switch as a simulation does (PumpLocalProof9117.noteChain9127). */
    fun noteChain9127(error: String?) {
        if (error == null) { failedInRow.set(0); inc("chainOk") } else { failedInRow.incrementAndGet(); lastError = "chain: " + error.take(110); inc("chainFailed") }
    }
    fun statusLine(): String = "$venue{" + listOf("built", "simClean", "simFailed", "sent", "chainOk", "chainFailed", "refused")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " on=${enabled()}" + (if (lastError.isNotBlank()) " lastError=$lastError" else "") + "}"
    internal fun resetForTest() { failedInRow.set(0); counts.clear(); lastError = "" }
    companion object {
        const val OFF_AFTER_9119 = 3
        val DBC_9119 = LocalProof9119("localDbc9119")
    }
}
