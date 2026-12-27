package com.lifecyclebot.network

import io.github.novacrypto.base58.Base58
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * V5.0.9117 §THE_CURVE_BUY_IS_BUILT_HERE — owner, 30 Nov 17:51: "wouldn't we quote off what we use as a priority? Jupiter
 * is slow always helius is not". Helius gives no swap quotes or swap transactions (it is our RPC and the Sender
 * transport), but a pump.fun bonding-curve buy needs neither Jupiter nor PumpPortal: the price is the curve's own
 * constant product, read from the bonding-curve account through our RPC, and the instruction is public. A curve buy was
 * built by PumpPortal's trade-local HTTP call (a 0.5 % fee per side and a round trip) or quoted, built and simulated
 * through Jupiter (17:08: QUOTE_TRY->QUOTE_OK avg 1427 ms, 8 of 12 quotes failed). This builds the same buy locally.
 *
 * The instruction is `buy_exact_quote_in_v3` from pump.fun's published IDL (pump-fun/pump-public-docs idl/pump.json,
 * refreshed 28 Nov 2026; docs/instructions/TRADE_V3.md): 17 fixed accounts, the fee kept on the curve, valid for SOL-,
 * USDC- and pump-coin-paired coins and Mayhem coins; Cashback coins are refused by the program (6094) and are left to
 * the existing route. This builder takes SOL-paired, non-cashback, incomplete curves only. The transaction is a v0
 * message without lookup tables: SetComputeUnitLimit, SetComputeUnitPrice, the buyer's token account created
 * idempotently (the v3 buy requires it to exist), then the buy. Its blockhash is left zero for PumpLanding8288.freshen8288
 * to write ours; the Helius Sender tip is appended by HeliusSenderEnvelope7250 exactly as for a PumpPortal build.
 */
object PumpLocalTx9117 {
    const val PUMP_PROGRAM_9117 = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
    /** Pump Fees PDA [b"fee_config", pump program] under pfeeUxB6…; the published address (TRADE_V3.md) — a test derives it. */
    const val FEE_CONFIG_9117 = "8Wf5TiAheLUqBrKXeYg2JtAFFMWtKdG2BSFgqUcPVwTt"
    internal const val FEE_PROGRAM_9117 = "pfeeUxB6jkeY1Hxd7CsFCAjcbHA9rWtchMGdZ6VojVZ"
    const val WSOL_9117 = "So11111111111111111111111111111111111111112"
    const val TOKEN_PROGRAM_9117 = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    const val TOKEN_2022_9117 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
    private const val ATA_PROGRAM_9117 = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    private const val SYSTEM_9117 = "11111111111111111111111111111111"
    private const val COMPUTE_BUDGET_9117 = "ComputeBudget111111111111111111111111111111"

    /** docs/FEE_RECIPIENTS.md "Buyback Fee Recipients" (any one, for any coin). */
    internal val BUYBACK_9117 = listOf(
        "5YxQFdt3Tr9zJLvkFccqXVUwhdTWJQc1fFg2YPbxvxeD", "9M4giFFMxmFGXtc3feFzRai56WbBqehoSeRE5GK7gf7",
        "GXPFM2caqTtQYC2cJ5yJRi9VDkpsYZXzYdwYpGnLmtDL", "3BpXnfJaUTiwXnJNe7Ej1rcbzqTTQUvLShZaWazebsVR",
        "5cjcW9wExnJJiqgLjq7DEG75Pm6JBgE1hNv4B2vHXUW6", "EHAAiTxcdDwQ3U4bU6YcMsQGaekdzLS3B5SmYo46kJtL",
        "5eHhjP8JaYkz83CWwvGU2uMUXefd3AazWGx4gpcuEEYD", "A7hAgCzFw14fejgCp387JUJRMNyz4j89JKnhtKU8piqW",
    )

    /** idl/pump.json discriminators. */
    internal val DISC_BUY_EXACT_QUOTE_IN_V3_9117 = hex("e1f7501ed5b38488")
    internal val DISC_BONDING_CURVE_9117 = hex("17b7f83760d8ac60")

    /** The buy's compute limit: buy + idempotent token-account create (LandingMeter8169 never sets a pump buy below 200k). */
    const val CU_LIMIT_9117 = 200_000
    /** Fee bound used for the minimum-out (protocol + default creator 1.25 % on the curve) — over-stating it only lowers the floor. */
    internal const val BASE_FEE_BPS_9117 = 125L

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun key(b58: String): ByteArray = Base58.base58Decode(b58).also { require(it.size == 32) { "bad key $b58" } }
    private fun b58(b: ByteArray): String = Base58.base58Encode(b)

    /** The bonding-curve fields this builder reads (idl/pump.json BondingCurve; an older, shorter account reads defaults). */
    internal class Curve9117(val virtualTokens: Long, val virtualQuote: Long, val realTokens: Long, val complete: Boolean,
                    val mayhem: Boolean, val cashback: Boolean, val quoteMint: String, val creatorFeeBps: Long, val realQuote: Long = 0L)

    /** Pure: the bonding-curve account [data], or null when it is not one. */
    internal fun decodeCurve9117(data: ByteArray): Curve9117? {
        if (data.size < 49 || !data.copyOfRange(0, 8).contentEquals(DISC_BONDING_CURVE_9117)) return null
        fun u64(o: Int): Long { var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (data[o + i].toLong() and 0xff); return v }
        fun bool(o: Int) = o < data.size && data[o].toInt() != 0
        val quote = if (data.size >= 115) data.copyOfRange(83, 115) else ByteArray(32)
        return Curve9117(u64(8), u64(16), u64(24), bool(48), bool(81), bool(82),
            if (quote.all { it.toInt() == 0 }) WSOL_9117 else b58(quote), if (data.size >= 123) u64(115) else 0L, u64(32))
    }

    /** Pure: why this builder will not build a buy on [c] spending [lamports], or null when it will. */
    internal fun refusal9117(c: Curve9117?, lamports: Long): String? = when {
        c == null -> "LOCAL_PUMP_NO_CURVE_9117"
        c.complete -> "LOCAL_PUMP_CURVE_COMPLETE_9117"
        c.cashback -> "LOCAL_PUMP_CASHBACK_COIN_9117"           // v3 refuses cashback coins (6094)
        c.quoteMint != WSOL_9117 -> "LOCAL_PUMP_PAIRED_COIN_9117"
        c.virtualTokens <= 0L || c.virtualQuote <= 0L || c.realTokens <= 0L || lamports <= 0L -> "LOCAL_PUMP_CURVE_EMPTY_9117"
        // a buy near the curve's end becomes a synthetic migration (SYNTHETIC_MIGRATION.md); its quote is not the curve's
        lamports * 2 > maxCurveQuote9117(c) -> "LOCAL_PUMP_NEAR_COMPLETION_9117"
        else -> null
    }

    /** Pure: the quote the curve can still take before its real tokens are gone (constant product). */
    internal fun maxCurveQuote9117(c: Curve9117): Long {
        val left = c.virtualTokens - c.realTokens
        if (left <= 0L) return 0L
        return (java.math.BigInteger.valueOf(c.virtualQuote) * java.math.BigInteger.valueOf(c.realTokens) / java.math.BigInteger.valueOf(left)).toLong()
    }

    /** Pure: the fewest tokens [lamports] buys on [c] after a fee bound and [slipPct] % slippage (constant product, floored). */
    /** V5.0.9210 — every mint the pump.fun program creates has six decimals (EntryEconomics8329.localFinalRefusal9210, when the token map has not read them). */
    internal const val TOKEN_DECIMALS_9210 = 6

    internal fun minTokensOut9117(c: Curve9117, lamports: Long, slipPct: Int): Long {
        val feeBps = BASE_FEE_BPS_9117 + c.creatorFeeBps.coerceIn(0L, 1_000L)
        val net = java.math.BigInteger.valueOf(lamports) * java.math.BigInteger.valueOf(10_000L) / java.math.BigInteger.valueOf(10_000L + feeBps)
        val out = java.math.BigInteger.valueOf(c.virtualTokens) * net / (java.math.BigInteger.valueOf(c.virtualQuote) + net)
        return (out * java.math.BigInteger.valueOf((100L - slipPct.coerceIn(1, 99)).toLong()) / java.math.BigInteger.valueOf(100L)).toLong()
    }

    private fun pda(seeds: List<ByteArray>, program: String): ByteArray =
        key(PumpCurveKeys7269.findProgramAddress7392(seeds, program) ?: error("no PDA"))

    /** The associated token account of [owner] for [mint] under [tokenProgram]. */
    fun ata9117(owner: String, mint: String, tokenProgram: String): String =
        b58(pda(listOf(key(owner), key(tokenProgram), key(mint)), ATA_PROGRAM_9117))

    private class Meta(val key: ByteArray, val signer: Boolean, val writable: Boolean)
    private class Ix(val program: ByteArray, val metas: List<Meta>, val data: ByteArray)

    /**
     * The unsigned v0 transaction (base64, one empty signature, zero blockhash) of a SOL-paired curve buy spending
     * exactly [lamports] for at least [minTokens] of [mint], by [user], with [microLamports] per compute unit.
     */
    fun buyTx9117(user: String, mint: String, baseTokenProgram: String, lamports: Long, minTokens: Long, microLamports: Long): String {
        require(baseTokenProgram == TOKEN_PROGRAM_9117 || baseTokenProgram == TOKEN_2022_9117) { "base token program" }
        val pump = key(PUMP_PROGRAM_9117)
        val u = key(user); val m = key(mint); val tp = key(baseTokenProgram); val qtp = key(TOKEN_PROGRAM_9117); val wsol = key(WSOL_9117)
        val curve = pda(listOf("bonding-curve".toByteArray(), m), PUMP_PROGRAM_9117)
        val curveB58 = b58(curve)
        val userBase = key(ata9117(user, mint, baseTokenProgram))
        val buyback = key(BUYBACK_9117[(m[0].toInt() and 0xff) % BUYBACK_9117.size])
        val buyMetas = listOf(
            Meta(pda(listOf("global".toByteArray()), PUMP_PROGRAM_9117), false, false),
            Meta(m, false, false), Meta(wsol, false, false), Meta(tp, false, false), Meta(qtp, false, false),
            Meta(curve, false, true),
            Meta(key(ata9117(curveB58, mint, baseTokenProgram)), false, true),
            Meta(key(ata9117(curveB58, WSOL_9117, TOKEN_PROGRAM_9117)), false, true),
            Meta(u, true, true), Meta(userBase, false, true),
            Meta(key(ata9117(user, WSOL_9117, TOKEN_PROGRAM_9117)), false, true),
            Meta(pda(listOf("user_volume_accumulator".toByteArray(), u), PUMP_PROGRAM_9117), false, true),
            Meta(key(FEE_CONFIG_9117), false, false),
            Meta(buyback, false, true),
            Meta(key(SYSTEM_9117), false, false),
            Meta(pda(listOf("__event_authority".toByteArray()), PUMP_PROGRAM_9117), false, false),
            Meta(pump, false, false),
        )
        val buyData = ByteArrayOutputStream().apply {
            write(DISC_BUY_EXACT_QUOTE_IN_V3_9117); write(le64(lamports)); write(le64(minTokens)); write(0)   // partial_fill: OptionBool(false)
        }.toByteArray()
        val cb = key(COMPUTE_BUDGET_9117)
        val ixs = listOf(
            Ix(cb, emptyList(), byteArrayOf(2) + le32(CU_LIMIT_9117)),
            Ix(cb, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L))),
            Ix(key(ATA_PROGRAM_9117), listOf(Meta(u, true, true), Meta(userBase, false, true), Meta(u, false, false),
                Meta(m, false, false), Meta(key(SYSTEM_9117), false, false), Meta(tp, false, false)), byteArrayOf(1)),   // CreateIdempotent
            Ix(pump, buyMetas, buyData),
        )
        return Base64.getEncoder().encodeToString(byteArrayOf(1) + ByteArray(64) + compileV0(u, ixs))
    }

    /** Pure: a v0 message (no lookup tables, zero blockhash) for [payer] and [ixs]. */
    private fun compileV0(payer: ByteArray, ixs: List<Ix>): ByteArray {
        val keys = LinkedHashMap<String, BooleanArray>()   // b58 -> [signer, writable]
        fun add(k: ByteArray, s: Boolean, w: Boolean) { val e = keys.getOrPut(b58(k)) { BooleanArray(2) }; e[0] = e[0] || s; e[1] = e[1] || w }
        add(payer, true, true)
        for (ix in ixs) { ix.metas.forEach { add(it.key, it.signer, it.writable) }; add(ix.program, false, false) }
        val payerB58 = b58(payer)
        val ordered = keys.entries.sortedWith(compareBy({ it.key != payerB58 }, { !it.value[0] }, { !it.value[1] })).map { it.key to it.value }
        val index = ordered.withIndex().associate { it.value.first to it.index }
        val signers = ordered.count { it.second[0] }
        val roSigned = ordered.count { it.second[0] && !it.second[1] }
        val roUnsigned = ordered.count { !it.second[0] && !it.second[1] }
        val out = ByteArrayOutputStream()
        out.write(0x80); out.write(signers); out.write(roSigned); out.write(roUnsigned)
        shortVec(out, ordered.size); ordered.forEach { out.write(key(it.first)) }
        out.write(ByteArray(32))   // recent blockhash: written by PumpLanding8288.freshen8288
        shortVec(out, ixs.size)
        for (ix in ixs) {
            out.write(index.getValue(b58(ix.program)))
            shortVec(out, ix.metas.size); ix.metas.forEach { out.write(index.getValue(b58(it.key))) }
            shortVec(out, ix.data.size); out.write(ix.data)
        }
        shortVec(out, 0)   // no address table lookups
        return out.toByteArray()
    }

    private fun shortVec(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) { val b = v and 0x7f; v = v ushr 7; if (v == 0) { out.write(b); return }; out.write(b or 0x80) }
    }
    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }

    /** Pure: the base58 keys of [txBase64]'s v0 message, in order (for tests and the build log). */
    internal fun keysOf9117(txBase64: String): List<String> {
        val b = Base64.getDecoder().decode(txBase64)
        var p = 1 + 64 + 1 + 3
        val n = b[p].toInt() and 0xff; p++
        return List(n) { b58(b.copyOfRange(p + 32 * it, p + 32 * it + 32)) }
    }
}

/**
 * V5.0.9117 — the local curve buy's proof and its counters. Until [PROVEN_AFTER_9117] local builds in a row have simulated
 * clean on chain (simulateTransaction, our RPC), every local build is simulated before it is signed and a failure falls
 * back to the existing route; [OFF_AFTER_9117] failed simulations in a row turn the local build off for the session.
 */
object PumpLocalProof9117 {
    const val PROVEN_AFTER_9117 = 3
    const val OFF_AFTER_9117 = 3
    private val cleanInRow = java.util.concurrent.atomic.AtomicInteger(0)
    private val failedInRow = java.util.concurrent.atomic.AtomicInteger(0)
    private val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    @Volatile private var lastError = ""
    fun inc9117(k: String) { counts.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet() }
    fun enabled9117(): Boolean { load9248(); return failedInRow.get() < OFF_AFTER_9117 }
    fun mustSimulate9117(): Boolean { load9248(); return cleanInRow.get() < PROVEN_AFTER_9117 }
    fun noteSim9117(error: String?) {
        load9248()
        if (error == null) { cleanInRow.incrementAndGet(); failedInRow.set(0); inc9117("simClean") }
        else { cleanInRow.set(0); failedInRow.incrementAndGet(); lastError = error.take(120); inc9117("simFailed") }
        save9248()
    }

    // ── V5.0.9248 §THE_PROOF_OUTLIVES_THE_PROCESS ────────────────────────────────────────────────────────────────────────
    // The owner's live trades, 3-4 Dec: 15 PUMP_LOCAL sells, every one LIVE_FINALIZED; the slow ones spent 4-18 s between
    // SELL_TX_BUILT and SELL_BROADCAST (AUjM4bZp +16.1 -> +34.4 s, 4nt9EEzE +9.5 -> +19.4 s at a -10 % backstop that filled
    // -22 %, 3v1zS9g7 +6.5 -> +10.7 s): the pre-send simulation. The proof that lifts it (three clean in a row) lived in
    // memory and every restart (four in the 4 Dec afternoon alone: updates, LOW_MEMORY, force stops) set it back to zero,
    // so the sells simulated again; and a sell that LANDED never counted toward it — only a simulation did. Now a confirmed
    // send counts as a clean proof (a landed transaction is the stronger one), and the runs are kept on disk across
    // restarts. A failure still drops the proof and counts toward the off switch, as before.
    @Volatile private var loaded9248 = false
    private const val PROOF_FILE_9248 = "pump_local_proof_9248.txt"

    private fun proofFile9248(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, PROOF_FILE_9248) } } catch (_: Throwable) { null }

    private fun load9248() {
        if (loaded9248) return
        synchronized(this) {
            if (loaded9248) return
            loaded9248 = true
            try { proofFile9248()?.takeIf { it.exists() }?.readText()?.let { restore9248(it) } } catch (_: Throwable) {}
        }
    }

    /** Pure-ish: the stored runs "clean,sellClean,failed" back into the counters (a malformed file leaves them at zero). */
    internal fun restore9248(text: String) {
        val v = text.trim().split(',').mapNotNull { it.trim().toIntOrNull() }
        if (v.size != 3 || v.any { it < 0 }) return
        cleanInRow.set(v[0].coerceAtMost(1_000)); sellClean9206.set(v[1].coerceAtMost(1_000)); failedInRow.set(v[2].coerceAtMost(1_000))
        // V5.0.9327 §THE_OFF_SWITCH_IS_FOR_THE_SESSION — owner, 8 Dec: "5 seconds or below from decision to action ... no
        // exceptions". 8 Dec 02:31 (5.0.9325): localPump9117{built=0 ... on=false}, localRoute9206{sellTried=0 ...}; BUY
        // call->send 3.8 s and SELL 2.4 s p50 on the quoted routes, 38 of 101 buys and 31 of 99 sells inside 5 s. The off
        // switch was written for the session (9117); 9248 put the failure run on disk with the proof, and a build that is off
        // builds nothing, so nothing could ever reset the run: three failures once switched the only route with no quote and
        // no remote build off for good. A stored run at the switch now starts the session one failure short of it with both
        // proofs dropped: every local build simulates before it is signed, a clean one restores the route, the next failure
        // switches it off for this session as before. Nothing is sent that did not simulate clean.
        if (failedInRow.get() >= OFF_AFTER_9117) {
            failedInRow.set(OFF_AFTER_9117 - 1); cleanInRow.set(0); sellClean9206.set(0); rearmed9327 = true
        }
    }
    @Volatile private var rearmed9327 = false

    internal fun stored9248(): String = "${cleanInRow.get()},${sellClean9206.get()},${failedInRow.get()}"

    private fun save9248() { try { proofFile9248()?.writeText(stored9248()) } catch (_: Throwable) {} }
    /**
     * V5.0.9127 — a SENT local build's outcome on chain. Before, only simulations counted: once three ran clean, every later
     * build was sent unsimulated and a failure on chain (the send threw) never reached this switch, so a build that broke
     * after proof kept paying fees and falling back on every buy. A failure on chain now counts toward the off switch
     * exactly as a failed simulation does and drops the proof (the next builds simulate first again); a landed one resets
     * the failure run.
     */
    fun noteChain9127(error: String?) {
        load9248()
        if (error == null) { failedInRow.set(0); cleanInRow.incrementAndGet(); inc9117("chainOk") }   // V5.0.9248 — a landed build is proof
        // V5.0.9206 — the price moving past the floor between the read and the slot is the market, not the build: three
        //    launches running away in a row switched the local build off for the session
        else if (marketMiss9206(error, amm = true)) inc9117("slipMiss")
        else { cleanInRow.set(0); failedInRow.incrementAndGet(); lastError = "chain: " + error.take(110); inc9117("chainFailed") }
        save9248()
    }
    fun statusLine9117(): String = "localPump9117{" + listOf("built", "simClean", "simFailed", "sent", "chainOk", "chainFailed", "refused", "fallback")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " proven=${!mustSimulate9117()} on=${enabled9117()} rearmedAtStart9327=$rearmed9327" +
        (if (lastError.isNotBlank()) " lastSimError=$lastError" else "") + "}"
    internal fun resetForTest9117() { cleanInRow.set(0); failedInRow.set(0); counts.clear(); lastError = ""; sellClean9206.set(0); sellNotBefore9206.clear(); buyStops9210.clear(); loaded9248 = true; rearmed9327 = false }

    // ── V5.0.9206 §THE_LOCAL_ROUTE_IS_ITS_OWN_ROUTE_AND_IT_GOES_FIRST ──
    // Every live report 22 Nov - 3 Dec: the local build sent 3 trades in total. 1 Dec 02:30: 29 pump-route buy requests,
    // localPump9117 built=1, sellRoute8418{jupiterFirst=115,pumpFirst=0}, BUY within5s 2 of 22, SELL 7 of 34, every automatic
    // leg route=JUPITER. The local build lived INSIDE the PumpPortal functions, so every rule written
    // for PumpPortal's own remote build stood in front of it: Jupiter-first for any mint Jupiter admits (8390, a fee the local
    // build never pays), PumpPortal's lifetime landing record (8288 / 8412: 21 of 29 pump-route buys routed away on 1 Dec
    // 02:30), its per-mint endpoint budget (8144) and its emergency avoid list (8308). The local route is now named for what
    // it is, tried first, and judged on its own record.

    /** The ledger / landing / cost name of a locally built pump trade: no PumpPortal call, no PumpPortal fee. */
    const val ROUTE_9206 = "PUMP_LOCAL"
    /** A coin whose local sell did not go out is offered to the local route again after this long (the other routes sell meanwhile). */
    const val SELL_RETRY_MS_9206 = 60_000L
    /** A coin with no curve and no canonical pool has no local route: asked again after this long. */
    const val NO_ROUTE_MS_9206 = 600_000L
    private val sellClean9206 = java.util.concurrent.atomic.AtomicInteger(0)
    private val sellNotBefore9206 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** A sell is a different instruction from a buy: it is proven by its own clean simulations, not by the buy's. */
    fun mustSimulateSell9206(): Boolean { load9248(); return sellClean9206.get() < PROVEN_AFTER_9117 }

    /**
     * Pure: is [error] the price moving past the floor rather than a wrong build? pump 6002 / 6003 / 6042 (0x1772 / 0x1773 /
     * 0x179a) are the curve's slippage errors; 6004 (0x1774) is the pool program's ExceededSlippage but the curve program's
     * MintDoesNotMatchBondingCurve, so it counts only for a pool / multi-hop instruction ([amm]).
     */
    fun marketMiss9206(error: String?, amm: Boolean): Boolean {
        val e = error?.lowercase() ?: return false
        // V5.0.9729 — the chain states the code in decimal ({"Custom":6003}); only the simulator's hex form was read, so a price
        // that fell past the floor on chain counted as a broken build: the coin was held off the direct route for a minute
        val dec = customCode9729(e)
        if (dec != null && (dec == 6002 || dec == 6003 || dec == 6042 || (amm && dec == 6004))) return true
        return e.contains("slippage") || e.contains("0x1772") || e.contains("0x1773") || e.contains("0x179a") || (amm && e.contains("0x1774"))
    }

    private val CUSTOM_DEC_9729 = Regex("\"?custom\"?\\s*:\\s*(\\d+)")
    private fun customCode9729(lower: String): Int? = CUSTOM_DEC_9729.find(lower)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Pure (V5.0.9729): the token or system program's "insufficient funds" (custom 1): the tokens were already gone or the wallet
     * lacked the fee. 25 Dec: one such failure dropped the proof, and the next four sells waited for a simulation first.
     */
    fun balanceMiss9729(error: String?): Boolean {
        val e = error?.lowercase() ?: return false
        return customCode9729(e) == 1 || com.lifecyclebot.engine.Rx9764.of("0x1(?![0-9a-f])").containsMatchIn(e) || e.contains("insufficient funds") || e.contains("insufficient lamports")
    }

    /** What a refused or failed local sell means for the route: a moved price or balance is asked again at once, a wrong build after a minute. */
    fun noteSellError9729(mint: String, error: String?, amm: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (marketMiss9206(error, amm) || balanceMiss9729(error)) noteSellUnanswered9729(mint, nowMs) else noteSellMiss9206(mint, noRoute = false, nowMs = nowMs)
    }

    /** A local sell's simulation: a market miss proves nothing about the build either way; any other failure counts as one. */
    fun noteSellSim9206(error: String?, amm: Boolean) {
        load9248()
        val e = error ?: run { sellClean9206.incrementAndGet(); failedInRow.set(0); inc9117("sellSimClean"); save9248(); return }
        if (marketMiss9206(e, amm)) { inc9117("sellSlipMiss"); return }
        if (balanceMiss9729(e)) { inc9117("sellBalanceMiss"); return }
        sellClean9206.set(0); failedInRow.incrementAndGet(); lastError = "sell sim: " + e.take(105); inc9117("sellSimFailed")
        save9248()
    }

    /** A SENT local sell's outcome on chain (null = confirmed; V5.0.9248: a landed sell counts as a clean proof). */
    fun noteSellChain9206(error: String?, amm: Boolean) {
        load9248()
        val e = error ?: run { failedInRow.set(0); sellClean9206.incrementAndGet(); inc9117("sellChainOk"); save9248(); return }
        if (marketMiss9206(e, amm)) { inc9117("sellSlipMiss"); return }
        if (balanceMiss9729(e)) { inc9117("sellBalanceMiss"); return }
        sellClean9206.set(0); failedInRow.incrementAndGet(); lastError = "sell chain: " + e.take(103); inc9117("sellChainFailed")
        save9248()
    }

    /** Is [mint]'s sell offered to the local route first now: the build is on, it is a pump coin, and it is not being held off. */
    fun sellEligible9206(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        enabled9117() && PumpCurveKeys7269.isPumpMint8658(mint) && nowMs >= (sellNotBefore9206[mint.trim()] ?: 0L)

    fun noteIneligible9290(mint: String) {
        inc9117(when {
            !enabled9117() -> "sellDisabled"
            !PumpCurveKeys7269.isPumpMint8658(mint) -> "sellNotPumpMint"
            else -> "sellHeldOffHit"
        })
    }

    /** [mint]'s local sell did not go out ([noRoute]: it has no curve and no canonical pool). */
    fun noteSellMiss9206(mint: String, noRoute: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (sellNotBefore9206.size > 2_000) sellNotBefore9206.entries.removeIf { it.value <= nowMs }
        sellNotBefore9206.merge(mint.trim(), nowMs + (if (noRoute) NO_ROUTE_MS_9206 else SELL_RETRY_MS_9206)) { a, b -> maxOf(a, b) }
        inc9117(if (noRoute) "sellNoRoute" else "sellMiss")
    }

    /**
     * V5.0.9729 — the local sell was not ANSWERED in time, or its profit check said no: neither says anything about the route,
     * yet both held the coin off it for a minute, so the stop that followed had only the quoted routes (25 Dec GOKU: local miss
     * at 4.7 s, quote failed at 9.8 s, route failed at 15.8 s, sent at 20.2 s; the coins whose local build answered were sent in
     * 0.5-1.8 s). The coin is offered again after [SELL_UNANSWERED_MS_9729], which only keeps one pass from asking twice at once.
     */
    fun noteSellUnanswered9729(mint: String, nowMs: Long = System.currentTimeMillis()) {
        sellNotBefore9206.merge(mint.trim(), nowMs + SELL_UNANSWERED_MS_9729) { a, b -> maxOf(a, b) }
        inc9117("sellUnanswered9729")
    }
    const val SELL_UNANSWERED_MS_9729 = 2_000L

    // V5.0.9210 — why a built, clean local buy was not sent: the final doors between the simulation and the broadcast, by reason
    private val buyStops9210 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    fun noteBuyStop9210(reason: String) {
        val k = reason.take(56)
        if (buyStops9210.size < 24 || buyStops9210.containsKey(k)) buyStops9210.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
    }
    internal fun buyStopsLine9210(): String = buyStops9210.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }

    fun statusLine9206(): String = "localRoute9206{" + listOf("sellTried", "sellBuilt", "sellSimClean", "sellSimFailed", "sellSlipMiss", "sellSent",
        "sellChainOk", "sellChainFailed", "sellUnconfirmed", "sellNoBlockhash9742", "sellSimUnavailable", "sellNoRoute", "sellMiss", "sellImpactHeld", "slipMiss", "buyNoRead", "buyThrew",
        "buySimUnavailable", "buyRemoteBuild")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " sellProven=${!mustSimulateSell9206()} heldOff=${sellNotBefore9206.size}" +
        " buyStoppedBeforeSend9210{${buyStopsLine9210()}}" +
        " rule=a pump coin's buy and sell are built here from the curve / pool accounts and sent first (route $ROUTE_9206, no quote, no remote build, no route fee); the quoted routes follow a local miss}"
}
