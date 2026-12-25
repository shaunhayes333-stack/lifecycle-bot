package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9105 §A_PUMP_FUN_COIN_IS_KNOWN_BY_ITS_PROGRAM_NOT_ITS_ADDRESS — owner, 30 Nov 05:09: "I'm holding this as a manual
 * trade currently 4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ — the bot cant see it at all so we are missing a whole market
 * on pumpfun and the one that actually makes money".
 *
 * Every pump.fun test in the bot was the mint's vanity suffix (`PumpCurveKeys7269.isPumpMint8658` = endsWith "pump", and
 * 57 direct `endsWith("pump")` checks beside it). pump.fun's own front end grinds that suffix, but coins created through
 * `create_v2` by other clients (bonding curve v2, the quote-asset launch path: pump-public-docs README, "buy_v2 / sell_v2
 * ... every coin uses the same accounts") carry ordinary addresses. Those coins' trades and creates arrived on the program
 * tape and were dropped at HeliusCurveTape8354.onTradeEvent8354 ("a decoded pump.fun-shaped event is not authority"), their
 * PumpPortal frames read NON_PUMP_CURVE, and everywhere else they were "not a launch": no curve reads, no launch intake,
 * and the 70 % LP-lock rule that is meant for non-pump.fun pools.
 *
 * A coin is now a pump.fun coin when its address has the suffix OR the pump.fun program itself vouched for it: a TradeEvent
 * or CreateEvent emitted while the pump.fun bonding-curve program was the executing program in that transaction's log
 * stack (HeliusCurveTape8354.pumpEmitted9105). PumpPortal's pool label alone is not taken (8657: its stream carries other
 * launchpads too); its frames for the coin pass once the program has vouched. The registry is bounded (newest kept),
 * saved every 10 minutes and read back on start, so a held coin stays known across a restart.
 */
object PumpMints9105 {
    private const val CAP_9105 = 100_000
    private const val FILE_9105 = "pump_mints_9105.txt"
    private const val SAVE_EVERY_MS_9105 = 10L * 60_000L
    private val known = com.lifecyclebot.engine.truth.AddressMap9729()   // V5.0.9729 — 51,703 mints as 32 bytes each, not text nodes
    init { com.lifecyclebot.engine.truth.NativeMemory9729.holder("pumpMints") { known.bytes() } }
    private val confirmed = AtomicLong(0L)
    private val bySource = ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var savedAtMs = 0L
    @Volatile private var loaded = false

    /** Is [mint] vouched for by the pump.fun program (suffix-less coins included)? */
    fun known9105(mint: String): Boolean {
        if (!loaded) loadSoon9105()
        return known.contains(mint.trim())
    }

    /** The pump.fun program (or PumpPortal's "pump" pool) vouched for [mint] at [nowMs] through [source]. */
    fun confirm9105(mint: String, source: String, nowMs: Long = System.currentTimeMillis()) {
        val m = mint.trim()
        if (m.length !in 32..44) return
        if (known.put(m, nowMs) == com.lifecyclebot.engine.truth.AddressMap9729.ABSENT) {
            confirmed.incrementAndGet()
            bySource.computeIfAbsent(source) { AtomicLong(0L) }.incrementAndGet()
            if (known.size() > CAP_9105) prune9105()
        }
        if (loaded && nowMs - savedAtMs >= SAVE_EVERY_MS_9105) save9105(nowMs)
    }

    private fun prune9105() {
        val cut = known.values().also { it.sort() }.let { it[(it.size - CAP_9105 * 4 / 5).coerceAtLeast(0)] }
        known.retain { it >= cut }
    }

    private fun file9105(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9105) } } catch (_: Throwable) { null }

    private fun save9105(nowMs: Long) {
        savedAtMs = nowMs
        val f = file9105() ?: return
        try {
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            val rows = ArrayList<Pair<String, Long>>(known.size())
            known.forEach { m, at -> if (!m.endsWith("pump", ignoreCase = true)) rows.add(m to at) }
            rows.sortByDescending { it.second }
            tmp.bufferedWriter().use { w -> for (i in 0 until minOf(rows.size, CAP_9105 / 2)) { if (i > 0) w.write("\n"); w.write("${rows[i].first} ${rows[i].second}") } }
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (_: Throwable) {}
    }

    /** V5.0.9701 — the registry as it stands, for a lab job (the saved file is up to ten minutes old and holds half of it). */
    internal fun exportFor9701(f: java.io.File) {
        f.bufferedWriter().use { w -> known.forEach { m, at -> w.write(m); w.write(" "); w.write(at.toString()); w.write("\n") } }
    }

    /** V5.0.9701 — in the lab process only: exactly the trading process's registry; this copy is never saved over the real file. */
    internal fun adoptInLab9701(f: java.io.File) {
        val next = HashMap<String, Long>()
        f.forEachLine { l -> val p = l.trim().split(' '); if (p.size == 2) p[1].toLongOrNull()?.let { next[p[0]] = it } }
        loading.set(true); savedAtMs = Long.MAX_VALUE / 2
        known.clear(); for ((m, at) in next) known.put(m, at)
        loaded = true
    }

    private val loading = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The saved registry is read once, off the caller's thread (the suffix test runs on every thread, the main one included). */
    private fun loadSoon9105() {
        if (!loading.compareAndSet(false, true)) return
        try {
            Thread({
                try {
                    val f = file9105()
                    if (f != null && f.isFile) f.forEachLine { l ->
                        val p = l.trim().split(' ')
                        if (p.size == 2) p[1].toLongOrNull()?.let { known.putIfAbsent(p[0], it) }
                    }
                } catch (_: Throwable) {} finally { loaded = true }
            }, "AATE-pump-mints-9105").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) { loaded = true }
    }

    /** Report: how many suffix-less pump.fun coins the program has vouched for, and through which source. */
    fun statusLine9105(): String {
        var noSuffix = 0
        known.forEach { m, _ -> if (!m.endsWith("pump", ignoreCase = true)) noSuffix++ }
        return "pumpMints9105[known=${known.size()} withoutPumpSuffix=$noSuffix confirmed=${confirmed.get()} " +
            "bySource{${bySource.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}}]"
    }

    internal fun resetForTest9105() { known.clear(); bySource.clear(); confirmed.set(0L); loaded = true; loading.set(true); savedAtMs = Long.MAX_VALUE / 2 }
}
