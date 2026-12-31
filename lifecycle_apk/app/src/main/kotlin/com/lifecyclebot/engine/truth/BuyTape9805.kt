package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9805 §EVERY_LIVE_BUY_KEEPS_ITS_TAPE (R266) — owner, 28 Dec 22:50: "we cant keep building blindly over what is working
 * without preserving it"; 22:54 "all now" to the protected replay. A winning buy can only be replayed exactly if the coin's own
 * trades around it are kept. Before this build the report kept a one-line summary of each buy (price against its high, the
 * minute and five-minute moves, buyers in the last wave), so 8LfGm2V7 (+42.4 %) and CBXQ4kVP (+20.8 %) cannot be replayed.
 *
 * Each LIVE buy the winner memory writes down (WinnerMemory9987) is closed here with the coin's own prints from [BEFORE_MS_9805] before
 * the buy to the close, read from the tape the lanes decide on (TradeTape8100), and the chart read the admission took at the
 * buy (ChartDirection9607). The file is kept in the app's files, rotated at [MAX_FILE_BYTES_9805], and saved beside the
 * report (aate_buy_tapes_9805_*.jsonl.gz) so a winner the owner confirms can be added to ci/protected_winners_9805.json with
 * its whole tape. A record only: nothing here admits, refuses, sizes or sells.
 */
object BuyTape9805 {
    private const val FILE_9805 = "buy_tapes_9805.jsonl"
    internal const val BEFORE_MS_9805 = 10L * 60_000L
    internal const val MAX_PRINTS_9805 = 4_000
    internal const val MAX_FILE_BYTES_9805 = 24L * 1024L * 1024L
    private const val MAX_BUYS_9805 = 500

    internal data class Print9805(val atMs: Long, val priceSol: Double, val sol: Double, val buy: Boolean)

    private val atBuy = ConcurrentHashMap<String, Pair<Long, String>>()
    private val saved = AtomicLong(0L)
    private val printsSaved = AtomicLong(0L)
    private val noTape = AtomicLong(0L)
    private val failed = AtomicLong(0L)

    /** The case book wrote down a LIVE buy of [mint] at [atMs]: keep the chart read the admission took for it. */
    fun noteBuy(mint: String, atMs: Long) {
        if (atBuy.size >= MAX_BUYS_9805) atBuy.clear()
        val chart = try { ChartDirection9607.lastCompact9607(mint, atMs) } catch (_: Throwable) { "" }
        atBuy[mint] = atMs to chart.ifBlank { "-" }
    }

    /** Pure: the prints of one buy, from [BEFORE_MS_9805] before [buyAtMs] to [closeAtMs], at most [MAX_PRINTS_9805] (the newest). */
    internal fun window9805(prints: List<Print9805>, buyAtMs: Long, closeAtMs: Long): List<Print9805> =
        prints.filter { it.atMs in (buyAtMs - BEFORE_MS_9805)..closeAtMs && it.priceSol.isFinite() && it.priceSol > 0.0 }
            .sortedBy { it.atMs }.takeLast(MAX_PRINTS_9805)

    /** Pure: one buy's line. Prints are [atMs, priceSol, sol, 1 = buy / 0 = sell]. */
    internal fun encode9805(mint: String, lane: String, setup: String, positionId: String, buyAtMs: Long, closeAtMs: Long,
                            netPct: Double, peakPct: Double, chart: String, prints: List<Print9805>): String {
        val arr = org.json.JSONArray()
        for (p in prints) arr.put(org.json.JSONArray().put(p.atMs).put(p.priceSol).put(if (p.sol.isFinite()) p.sol else 0.0).put(if (p.buy) 1 else 0))
        fun num(v: Double): Any = if (v.isFinite()) v else org.json.JSONObject.NULL
        return org.json.JSONObject().put("mint", mint).put("lane", lane).put("setup", setup).put("positionId", positionId)
            .put("buyAtMs", buyAtMs).put("closeAtMs", closeAtMs).put("netPct", num(netPct)).put("peakPct", num(peakPct))
            .put("chartAtBuy", chart).put("prints", arr).toString()
    }

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9805) } } catch (_: Throwable) { null }

    /** The coin's own prints on the lanes' tape now. */
    private fun printsOf(mint: String): List<Print9805> = try {
        TradeTape8100.onTape9737(mint) { q ->
            val out = ArrayList<Print9805>(q.size)
            for (i in 0 until q.size) if (!q.isPriceOnlyAt(i)) out.add(Print9805(q.atMsAt(i), q.priceSolAt(i), q.solAt(i), q.isBuyAt(i)))
            out
        } ?: emptyList()
    } catch (_: Throwable) { emptyList() }

    /** WinnerMemory9987 joined a LIVE buy of [mint] to its close: write the buy's tape. */
    fun saveClose(mint: String, lane: String, setup: String, positionId: String, buyAtMs: Long, closeAtMs: Long,
                  netPct: Double, peakPct: Double) {
        try {
            val window = window9805(printsOf(mint), buyAtMs, closeAtMs)
            if (window.isEmpty()) noTape.incrementAndGet()
            val chart = atBuy.remove(mint)?.takeIf { buyAtMs - it.first in -60_000L..60_000L }?.second ?: "-"
            val f = file() ?: run { failed.incrementAndGet(); return }
            if (f.exists() && f.length() > MAX_FILE_BYTES_9805) {
                val old = File(f.parentFile, "$FILE_9805.old")
                old.delete(); f.renameTo(old)
            }
            f.appendText(encode9805(mint, lane, setup, positionId, buyAtMs, closeAtMs, netPct, peakPct, chart, window) + "\n")
            saved.incrementAndGet(); printsSaved.addAndGet(window.size.toLong())
        } catch (_: Throwable) { failed.incrementAndGet() }
    }

    /** One file of every kept buy tape (the rotated one first), for the report's save. Null when none is kept. */
    fun export9805(dir: File): File? = try {
        val f = file()
        val old = f?.parentFile?.let { File(it, "$FILE_9805.old") }
        val parts = listOfNotNull(old?.takeIf { it.exists() }, f?.takeIf { it.exists() })
        if (parts.isEmpty()) null else File(dir, "buy_tapes_9805_export.jsonl").also { out ->
            out.outputStream().use { o -> parts.forEach { p -> p.inputStream().use { it.copyTo(o) } } }
        }
    } catch (_: Throwable) { null }

    fun line9805(): String = "buyTape9805[saved=${saved.get()} prints=${printsSaved.get()} noTape=${noTape.get()} failed=${failed.get()} " +
        "rule=each LIVE buy keeps its own prints from ${BEFORE_MS_9805 / 60_000} min before it to its close, saved beside the report; a record only (R266)]"
}
