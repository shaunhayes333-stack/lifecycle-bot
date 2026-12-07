package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9107 §EVERY_RECORD_SAYS_WHICH_MARKET — owner, 30 Nov 05:50: "the scanners watchlist cortex shadow traders
 * absolutely everything in the meme trader now needs recalibrating".
 *
 * Every learned number in the meme trader (lane grades, filter stand-downs, pockets, cohort proofs, shadow books) was
 * measured on pump.fun coins with the `pump` address suffix on a SOL curve. 9105 / 9106 let the bot read two markets it
 * never judged: pump.fun coins without the suffix, and coins paired with another asset (pump.fun Custom Pairs: a tokenized
 * stock, a wrapped major, a metal, USDC, or another pump.fun coin). No measured record of them exists, so nothing is
 * re-tuned by hand here. Each decision is given its market, and the records that grade decisions keep each market apart:
 *   PUMP_SOL            a pump.fun coin on a SOL curve / wSOL pool, address ending "pump" (everything measured so far)
 *   PUMP_SOL_NS         the same market, an address without the suffix (known by the program, PumpMints9105)
 *   PUMP_PAIRED_USDC / _USDT / _COIN / _ASSET / _UNKNOWN
 *                       a pump.fun coin quoted in USDC, USDT, another pump.fun coin, any other listed asset, or an asset
 *                       whose mint has not been named yet
 *   OTHER               not a pump.fun coin
 * The key is stamped on every research row (`mkt9107`), LaneGrade9077 keeps each lane's admitted coins per market on the
 * lane's own exit, and MarketCohort8701 files a paired coin under its own origin. The new markets trade on the existing
 * logic while their own record builds; a market that loses where another pays joins the fix queue.
 */
object MarketKey9107 {
    const val OTHER = "OTHER"
    const val PUMP_SOL = "PUMP_SOL"
    const val PUMP_SOL_NS = "PUMP_SOL_NS"
    private const val PAIRED_PREFIX = "PUMP_PAIRED_"
    private val stamped = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: the market of a pump.fun coin quoted in [quoteMint] (null / blank: the asset has not been named). */
    fun pairedKey9107(quoteMint: String?): String {
        val q = quoteMint?.trim().orEmpty()
        return PAIRED_PREFIX + when {
            q.isEmpty() -> "UNKNOWN"
            q == ChainLaunchFeed8179.USDC_8179 -> "USDC"
            q == ChainLaunchFeed8179.USDT_8179 -> "USDT"
            PumpCurveKeys7269.isPumpMint8658(q) -> "COIN"
            else -> "ASSET"
        }
    }

    /** The market [mint] trades in now (a coin not yet seen quoted in another asset is on a SOL curve). */
    fun of9107(mint: String): String {
        val m = mint.trim()
        if (!PumpCurveKeys7269.isPumpMint8658(m)) return OTHER
        if (!QuoteTruth8952.quoteIdentityReady9320(m)) return "PUMP_QUOTE_UNKNOWN"
        if (QuoteTruth8952.nonSol8952(m)) return pairedKey9107(QuoteTruth8952.quoteMintOf9105(m))
        return if (PumpCurveKeys7269.hasSuffix9107(m)) PUMP_SOL else PUMP_SOL_NS
    }

    /** Pure: is [key] a paired market? */
    fun paired9107(key: String): Boolean = key.startsWith(PAIRED_PREFIX)

    /** ResearchRows8877.note8877: [line] (one JSON object) with its coin's market added once. */
    fun stamp9107(line: String): String {
        if (line.contains("\"mkt9107\":")) return line
        val mint = org.json.JSONObject(line).optString("mint")
        if (mint.isBlank()) return line
        val key = of9107(mint)
        stamped.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        return line.trimEnd().dropLast(1) + ",\"mkt9107\":\"$key\"}"
    }

    fun statusLine9107(): String = "marketKey9107[rows{" +
        stamped.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} rule=every research row carries its coin's market; each lane's exit record and the forward-label cohorts keep each market apart]"

    internal fun resetForTest9107() { stamped.clear() }
}
