package com.lifecyclebot.engine.truth

/**
 * V5.0.9088 §WHAT_THE_COIN_DID_AFTER_WE_SOLD — 29 Nov journal, trade by trade: the 58 live trades closed inside five
 * minutes lost -0.142 SOL (15 under one minute, none of them a win), the 20 held 15-60 minutes made +0.121 SOL. Whether
 * those early floors (RAPID_CATASTROPHE, THIN_LIQ_EARLY_RUG_BACKSTOP_-10, TICK_HARD_FLOOR_-13, SWEEP_FLUID_FLOOR_-15) sold
 * coins that went on to run, or saved the wallet from coins that kept falling, no row could say. Every decided coin is
 * read on chain for 24 h (VaultFollow9076); each live SELL row of the trade journal now carries the coin's path for the
 * hour after the sell, from that sell's own fill price: the highest and lowest it went, where it stood an hour later, and
 * how many chain points the path had. Measurement only.
 */
object AfterExit9088 {
    internal const val WINDOW_MS_9088 = 60L * 60_000L
    val COLUMNS_9088 = listOf("After Exit Peak 60m (%)", "After Exit Low 60m (%)", "After Exit At 60m (%)", "After Exit Points")

    /** Pure: the columns of the coin's [pts] (time, USD) after a sell at [sellMs] filled at [fillPx]. */
    internal fun columns9088(pts: List<Pair<Long, Double>>?, sellMs: Long, fillPx: Double, nowMs: Long): List<String> {
        if (pts == null || !(fillPx > 0.0) || sellMs <= 0L) return List(COLUMNS_9088.size) { "" }
        val after = pts.filter { it.first in (sellMs + 1L)..(sellMs + WINDOW_MS_9088) && it.second > 0.0 }
        if (after.isEmpty()) return List(COLUMNS_9088.size) { "" }
        fun pct(p: Double) = "%.1f".format(java.util.Locale.US, (p / fillPx - 1.0) * 100.0)
        val end = sellMs + WINDOW_MS_9088
        // the hour's end read only when the path reaches it (a point in its last 5 minutes) and the hour is over
        val atEnd = if (nowMs >= end) after.lastOrNull { it.first >= end - 5L * 60_000L } else null
        return listOf(pct(after.maxOf { it.second }), pct(after.minOf { it.second }), atEnd?.let { pct(it.second) } ?: "", after.size.toString())
    }

    /** TradeJournal: [mint]'s after-exit columns for a SELL row at [rowTs] filled at [fillPx]. */
    fun forRow9088(mint: String, rowTs: Long, fillPx: Double, nowMs: Long = System.currentTimeMillis()): List<String> =
        columns9088(try { VaultFollow9076.points9077(mint) } catch (_: Throwable) { null }, rowTs, fillPx, nowMs)
}
