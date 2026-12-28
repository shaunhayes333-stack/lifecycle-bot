package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9861 §EACH_COINS_OWN_BOOST_WINDOW (R402, replaces R278's fixed 5 minutes where the chain answers) — research F5 and the
 * layout saved at /mnt/project-files/aate/research/pump_amm_boost_events.json (pump.fun's pump_amm IDL, pump-public-docs commit
 * e244b35, identical in pump-rust-client 0.5.0): after graduation PumpSwap (program pAMMBay6...) buys the coin with its boost
 * vault and burns it, one BoostBuyAndBurnEvent per buy, with the vault's remaining amount; InitBoostEvent marks the vault set up.
 * Borsh, little-endian, after the 8-byte discriminator: BoostBuyAndBurnEvent (200 bytes) timestamp i64 @0, mint @8,
 * bonding_curve @40, pool @72, authority @104 (32-byte keys), quote_amount_in_requested u64 @136, quote_amount_in_used u64 @144,
 * base_amount_burned u64 @152, virtual_quote_reserves i128 @160, real_quote_reserves_after u64 @176, base_reserves_after u64
 * @184, boost_vault_remaining u64 @192. InitBoostEvent (128 bytes): timestamp @0, mint @8, bonding_curve @40, pool @72,
 * virtual_quote_reserves i128 @104, real_quote_reserves_after u64 @120. Either may arrive as a "Program data:" log line
 * (discriminator + body) or as inner-instruction data (the 8-byte Anchor event tag e445a52e51cb9a1d, discriminator, body).
 *
 * Source, per coin we hold or are about to buy: its own Helius per-mint log stream (a boost burns the coin, so its transaction
 * names the mint). A decoded event costs nothing more. When a transaction logs "Instruction: BoostBuyAndBurn" with no decodable
 * event line, the event is in the inner instructions: on Wi-Fi, or on mobile with the whole-stream switch on (R274), that one
 * transaction is read (getTransaction) and decoded (coordinator 29 Dec, option 1); on mobile with the switch off only the buy's
 * time is kept (option 2). A boost transaction is never a buyer's print on the per-mint or the PumpSwap program stream.
 */
object BoostEvents9857 {
    private val DISC_BOOST = byteArrayOf(63, 69, 28, 22, 48, 92, 194.toByte(), 185.toByte())
    private val DISC_INIT = byteArrayOf(174.toByte(), 124, 74, 249.toByte(), 4, 81, 246.toByte(), 17)
    private val TAG_CPI = byteArrayOf(0xe4.toByte(), 0x45, 0xa5.toByte(), 0x2e, 0x51, 0xcb.toByte(), 0x9a.toByte(), 0x1d)
    internal const val BOOST_BODY_9857 = 200
    internal const val INIT_BODY_9857 = 128
    internal const val INSTRUCTION_LINE_9857 = "Program log: Instruction: BoostBuyAndBurn"
    /** A boost that buys again inside this time is still running; past it with vault left unknown, the window is read as over. */
    internal const val QUIET_MS_9857 = 60_000L
    internal const val INIT_HOLD_MS_9857 = 10L * 60_000L

    data class Boost9857(val tsSec: Long, val mint: String, val pool: String, val usedLamports: Long, val burned: Long, val vaultRemaining: Long)
    data class Init9857(val tsSec: Long, val mint: String, val pool: String)

    private fun le64(b: ByteArray, at: Int): Long { var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xffL); return v }
    private fun key(b: ByteArray, at: Int): String = io.github.novacrypto.base58.Base58.base58Encode(b.copyOfRange(at, at + 32))
    private fun startsWith(b: ByteArray, at: Int, p: ByteArray): Boolean = b.size >= at + p.size && p.indices.all { b[at + it] == p[it] }

    /** Pure: one event's bytes (log form: discriminator + body; inner form: tag + discriminator + body) as a boost or init, else null. */
    fun decode9857(raw: ByteArray): Any? {
        val at = if (startsWith(raw, 0, TAG_CPI)) 8 else 0
        val body = at + 8
        return when {
            startsWith(raw, at, DISC_BOOST) && raw.size >= body + BOOST_BODY_9857 ->
                Boost9857(le64(raw, body), key(raw, body + 8), key(raw, body + 72), le64(raw, body + 144), le64(raw, body + 152), le64(raw, body + 192))
            startsWith(raw, at, DISC_INIT) && raw.size >= body + INIT_BODY_9857 ->
                Init9857(le64(raw, body), key(raw, body + 8), key(raw, body + 72))
            else -> null
        }
    }

    /** Pure: the boost and init events in one transaction's log lines, and whether it ran the boost instruction. */
    private fun inLogs9857(logs: List<String>): Triple<List<Boost9857>, List<Init9857>, Boolean> {
        val boosts = ArrayList<Boost9857>(1); val inits = ArrayList<Init9857>(1); var instruction = false
        for (line in logs) {
            if (line == INSTRUCTION_LINE_9857) { instruction = true; continue }
            if (!line.startsWith("Program data: ")) continue
            val b = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { continue }
            when (val e = decode9857(b)) { is Boost9857 -> boosts.add(e); is Init9857 -> inits.add(e) }
        }
        return Triple(boosts, inits, instruction)
    }

    /** Pure: is this transaction a boost (its instruction ran, or it logged a boost event)? Its buy is never a buyer's print. */
    fun boostTx9857(logs: List<String>): Boolean = logs.any { it == INSTRUCTION_LINE_9857 } || inLogs9857(logs).first.isNotEmpty()

    // ── each coin's window ──

    internal class Window9857 {
        @Volatile var initAtMs = 0L
        @Volatile var firstBoostMs = 0L
        @Volatile var lastBoostMs = 0L
        @Volatile var vaultRemaining: Long? = null
        @Volatile var boosts = 0
        val bytes = AtomicLong(0L)
        val reads = AtomicLong(0L)
    }
    private val windows = ConcurrentHashMap<String, Window9857>()
    private val fetched = ConcurrentHashMap<String, Long>()
    private val timeOnly = AtomicLong(0L)
    private val decoded = AtomicLong(0L)

    /** Pure: is the boost running at [nowMs]? null when the chain gave this coin no boost record. */
    internal fun runningPure9857(initAtMs: Long, lastBoostMs: Long, vaultRemaining: Long?, nowMs: Long): Boolean? = when {
        initAtMs <= 0L && lastBoostMs <= 0L -> null
        vaultRemaining == 0L -> false
        lastBoostMs > 0L -> nowMs - lastBoostMs in 0L..QUIET_MS_9857
        else -> nowMs - initAtMs in 0L..INIT_HOLD_MS_9857
    }

    /** ChartDirection9607.boostless9819: the chain's answer for [mint], or null (no record: R278's fixed window answers). */
    fun running9857(mint: String, nowMs: Long): Boolean? = windows[mint]?.let { runningPure9857(it.initAtMs, it.lastBoostMs, it.vaultRemaining, nowMs) }

    private fun note(mint: String, b: Boost9857?, atMs: Long) {
        if (mint.isBlank()) return
        if (windows.size > 500) windows.entries.removeIf { atMs - maxOf(it.value.lastBoostMs, it.value.initAtMs) > 3_600_000L }
        val w = windows.computeIfAbsent(mint) { Window9857() }
        if (w.firstBoostMs == 0L) w.firstBoostMs = atMs
        if (atMs > w.lastBoostMs) w.lastBoostMs = atMs
        w.boosts++
        if (b != null) { w.vaultRemaining = b.vaultRemaining; decoded.incrementAndGet() }
    }

    /**
     * HeliusWebSocket's per-mint stream, each transaction of [mint]: records its boost events and returns true when it is a
     * boost transaction (the caller drops its swap). [logBytes]: the notification's size, counted against the coin.
     */
    fun onLogs9857(mint: String, sig: String, logs: List<String>, logBytes: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val (boosts, inits, instruction) = inLogs9857(logs)
        if (boosts.isEmpty() && inits.isEmpty() && !instruction) return false
        val w = windows.computeIfAbsent(mint) { Window9857() }
        w.bytes.addAndGet(logBytes.toLong())
        for (i in inits) if (i.mint == mint) w.initAtMs = if (i.tsSec > 0L) i.tsSec * 1000L else nowMs
        val mine = boosts.filter { it.mint == mint }
        for (b in mine) note(mint, b, if (b.tsSec > 0L) b.tsSec * 1000L else nowMs)
        if (instruction && mine.isEmpty()) {
            if (fullReads9857(nowMs)) readTx9857(mint, sig, nowMs) else { note(mint, null, nowMs); timeOnly.incrementAndGet() }
        }
        return boosts.isNotEmpty() || instruction
    }

    private fun fullReads9857(nowMs: Long): Boolean = try { FreeTape9725.fullBoostReads9857(nowMs) } catch (_: Throwable) { false }

    private val http by lazy { SharedHttpClient.builder().build() }
    private val reader9857: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(32),
            { r -> Thread(r, "boost-9857").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())
    }

    /** Option 1: the one boost transaction read for its inner-instruction event; its time is kept at once either way. */
    private fun readTx9857(mint: String, sig: String, nowMs: Long) {
        note(mint, null, nowMs)
        if (sig.isBlank() || fetched.putIfAbsent(sig, nowMs) != null) return
        if (fetched.size > 2_000) fetched.entries.removeIf { nowMs - it.value > 3_600_000L }
        try {
            reader9857.execute {
                val tx = try { com.lifecyclebot.engine.HeliusCadence8361.transaction8361(http, sig, false, "BOOST_9857") } catch (_: Throwable) { null }
                val w = windows[mint] ?: return@execute
                w.reads.incrementAndGet()
                if (tx == null) return@execute
                w.bytes.addAndGet(tx.toString().length.toLong())
                for (b in innerBoosts9857(tx)) if (b.mint == mint) {
                    w.vaultRemaining = b.vaultRemaining
                    decoded.incrementAndGet()
                }
            }
        } catch (_: Throwable) {}
    }

    /** Pure: the boost events in a getTransaction result's inner instructions (base58 data). */
    internal fun innerBoosts9857(tx: org.json.JSONObject): List<Boost9857> {
        val out = ArrayList<Boost9857>(1)
        val inner = tx.optJSONObject("meta")?.optJSONArray("innerInstructions") ?: return out
        for (i in 0 until inner.length()) {
            val ixs = inner.optJSONObject(i)?.optJSONArray("instructions") ?: continue
            for (k in 0 until ixs.length()) {
                val data = ixs.optJSONObject(k)?.optString("data", "").orEmpty()
                if (data.length < 20) continue
                val b = try { io.github.novacrypto.base58.Base58.base58Decode(data) } catch (_: Throwable) { continue }
                (decode9857(b) as? Boost9857)?.let { out.add(it) }
            }
        }
        return out
    }

    /** The report line: each coin's window and the data its boost reads cost. */
    fun line9857(nowMs: Long = System.currentTimeMillis()): String =
        "boost9857[decoded=${decoded.get()} timeOnly=${timeOnly.get()} coins=" + windows.entries.sortedByDescending { it.value.lastBoostMs }.take(8)
            .joinToString(",") { (m, w) ->
                "${m.take(8)}:${w.boosts}buys/left=${w.vaultRemaining ?: "?"}/${if (runningPure9857(w.initAtMs, w.lastBoostMs, w.vaultRemaining, nowMs) == true) "RUN" else "END"}" +
                    "/${w.bytes.get() / 1024}KB/${w.reads.get()}reads"
            } + "]"
}
