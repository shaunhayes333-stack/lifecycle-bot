package com.lifecyclebot.engine

import com.lifecyclebot.network.PumpCurveKeys7269
import com.lifecyclebot.network.PumpLocalTx9117
import com.lifecyclebot.network.PumpRoute9118
import io.github.novacrypto.base58.Base58
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9120 §CLAIM_OUR_CASHBACK — a documented, legal edge (pump-public-docs PUMP_CASHBACK_README.md, CLAIM_CASHBACK.md):
 * on a Cashback coin the creator fee of every trade is paid to the TRADER, accruing in the trader's volume accumulator.
 * Cashback creation is deprecated, but existing Cashback coins keep accruing it and it stays claimable. Since 9118 the bot
 * trades Cashback coins locally, so its own fees come back here: every [PERIOD_MS_9120] the live wallet's two accumulators
 * are read — the pump curve's (`["user_volume_accumulator", user]` under 6EF8…, lamports above its rent-exempt minimum) and
 * PumpSwap's (same seeds under pAMMBay6…, its wrapped-SOL account's balance) — and when together they hold at least
 * [MIN_CLAIM_LAMPORTS_9120] one transaction claims them: pump `claim_cashback_v2` (7af3cc415e741d37) with wrapped SOL as the
 * quote (legacy SOL cashback, lamports straight to the wallet), PumpSwap `claim_cashback` (253a237ebe35e4c5) into our
 * wrapped-SOL account, which is created first and closed last (unwrapped). Live wallet only; sent through the same signed
 * send as trades. Counts on the report (`statusLine9120`).
 */
object CashbackClaim9120 {
    internal const val PERIOD_MS_9120 = 30L * 60_000L
    internal const val MIN_CLAIM_LAMPORTS_9120 = 1_000_000L   // 0.001 SOL: well above the claim's own fee
    internal val DISC_CLAIM_CURVE_9120 = hex("7af3cc415e741d37")
    internal val DISC_CLAIM_POOL_9120 = hex("253a237ebe35e4c5")
    private const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    private const val SYSTEM = "11111111111111111111111111111111"
    private const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"

    private val counts = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val claimedLamports = AtomicLong(0L)
    @Volatile private var exec: java.util.concurrent.ScheduledExecutorService? = null
    @Volatile private var lastError = ""

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }
    private fun pda(seeds: List<ByteArray>, program: String) = PumpCurveKeys7269.findProgramAddress7392(seeds, program) ?: error("no PDA")

    /** Pure: an account's rent-exempt minimum for [dataLen] bytes (lamports per byte-year 3,480 x 2 years, 128-byte header). */
    internal fun rentExempt9120(dataLen: Int): Long = (128L + dataLen) * 3_480L * 2L

    /** Pure: what the curve accumulator holds above rent ([lamports] on a [dataLen]-byte account), never negative. */
    internal fun curveClaimable9120(lamports: Long, dataLen: Int): Long = (lamports - rentExempt9120(dataLen)).coerceAtLeast(0L)

    @Synchronized fun start9120() {
        if (exec != null) return
        exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "AATE-Cashback-9120").apply { isDaemon = true } }.also {
            it.scheduleWithFixedDelay({ try { tick9120() } catch (e: Throwable) { lastError = e.javaClass.simpleName; inc("failed") } },
                5L * 60_000L, PERIOD_MS_9120, TimeUnit.MILLISECONDS)
        }
    }

    private fun tick9120() {
        if (try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }) return
        val wallet = WalletManager.getWallet() ?: return
        inc("checked")
        val user = wallet.publicKeyB58
        val tp = PumpLocalTx9117.TOKEN_PROGRAM_9117; val wsol = PumpLocalTx9117.WSOL_9117
        val curveAcc = pda(listOf("user_volume_accumulator".toByteArray(), Base58.base58Decode(user)), PumpLocalTx9117.PUMP_PROGRAM_9117)
        val poolAcc = pda(listOf("user_volume_accumulator".toByteArray(), Base58.base58Decode(user)), PumpRoute9118.AMM_PROGRAM_9118)
        val poolAccWsol = PumpLocalTx9117.ata9117(poolAcc, wsol, tp)
        val v = wallet.rpcCall("getMultipleAccounts", org.json.JSONArray().put(org.json.JSONArray().put(curveAcc).put(poolAccWsol))
            .put(org.json.JSONObject().put("encoding", "base64").put("commitment", "confirmed"))).optJSONObject("result")?.optJSONArray("value") ?: return
        val c = v.optJSONObject(0)
        val curveClaim = if (c == null) 0L else curveClaimable9120(c.optLong("lamports", 0L),
            c.optJSONArray("data")?.optString(0)?.let { Base64.getDecoder().decode(it).size } ?: 0)
        val poolClaim = v.optJSONObject(1)?.optJSONArray("data")?.optString(0)?.let { PumpRoute9118.tokenAmount9118(Base64.getDecoder().decode(it)) }?.coerceAtLeast(0L) ?: 0L
        if (curveClaim + poolClaim < MIN_CLAIM_LAMPORTS_9120) return
        val tx = claimTx9120(user, curveAcc, curveClaim > 0L, poolAcc, poolAccWsol, poolClaim > 0L,
            try { com.lifecyclebot.network.PriorityFee8009.jupiterMicroLamports(10_000L) } catch (_: Throwable) { 10_000L })
        val fresh = PumpLanding8288.freshen8288(wallet, tx, "CLAIM")
        if (fresh == tx) { inc("noBlockhash"); return }
        val sig = wallet.signSendAndConfirm(fresh, false, 0L, senderCompatible = false)
        if (sig.isNotBlank()) {
            inc("claimed"); claimedLamports.addAndGet(curveClaim + poolClaim)
            try { PipelineHealthCollector.labelInc("CASHBACK_CLAIMED_9120") } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle("CASHBACK_CLAIMED_9120", "curve=$curveClaim pool=$poolClaim sig=${sig.take(16)}") } catch (_: Throwable) {}
        }
    }

    private class Meta(val key: String, val signer: Boolean, val writable: Boolean)
    private class Ix(val program: String, val metas: List<Meta>, val data: ByteArray)

    /** The unsigned v0 claim transaction for [user]: the curve claim and / or the pool claim (with its wrapped-SOL handling). */
    internal fun claimTx9120(user: String, curveAcc: String, curve: Boolean, poolAcc: String, poolAccWsol: String, pool: Boolean, microLamports: Long): String {
        val tp = PumpLocalTx9117.TOKEN_PROGRAM_9117; val wsol = PumpLocalTx9117.WSOL_9117
        val userWsol = PumpLocalTx9117.ata9117(user, wsol, tp)
        val ixs = ArrayList<Ix>()
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + le32(120_000))
        ixs += Ix(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + le64(microLamports.coerceAtLeast(1L)))
        if (curve) ixs += Ix(PumpLocalTx9117.PUMP_PROGRAM_9117, listOf(
            Meta(user, true, true), Meta(curveAcc, false, true), Meta(wsol, false, false), Meta(tp, false, false), Meta(ATA_PROGRAM, false, false),
            Meta(PumpLocalTx9117.ata9117(curveAcc, wsol, tp), false, true), Meta(userWsol, false, true), Meta(SYSTEM, false, false),
            Meta(PumpRoute9118.PUMP_EVENT_AUTHORITY_9118, false, false), Meta(PumpLocalTx9117.PUMP_PROGRAM_9117, false, false)), DISC_CLAIM_CURVE_9120)
        if (pool) {
            ixs += Ix(ATA_PROGRAM, listOf(Meta(user, true, true), Meta(userWsol, false, true), Meta(user, false, false), Meta(wsol, false, false),
                Meta(SYSTEM, false, false), Meta(tp, false, false)), byteArrayOf(1))
            ixs += Ix(PumpRoute9118.AMM_PROGRAM_9118, listOf(
                Meta(user, true, true), Meta(poolAcc, false, true), Meta(wsol, false, false), Meta(tp, false, false),
                Meta(poolAccWsol, false, true), Meta(userWsol, false, true), Meta(SYSTEM, false, false),
                Meta(pda(listOf("__event_authority".toByteArray()), PumpRoute9118.AMM_PROGRAM_9118), false, false),
                Meta(PumpRoute9118.AMM_PROGRAM_9118, false, false)), DISC_CLAIM_POOL_9120)
            ixs += Ix(tp, listOf(Meta(userWsol, false, true), Meta(user, false, true), Meta(user, true, false)), byteArrayOf(9))   // unwrap
        }
        return compile(user, ixs)
    }

    fun statusLine9120(): String = "cashback9120{" + listOf("checked", "claimed", "noBlockhash", "failed").joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } +
        " claimedSol=${"%.4f".format(java.util.Locale.US, claimedLamports.get() / 1e9)}" + (if (lastError.isNotBlank()) " lastError=$lastError" else "") +
        " rule=our own cashback (Cashback coins pay the trader the creator fee) claimed every 30 min when >= 0.001 SOL}"

    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }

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
        sv(out, ordered.size); ordered.forEach { out.write(Base58.base58Decode(it.first)) }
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
