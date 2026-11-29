package com.lifecyclebot.engine.truth

import org.json.JSONObject

/** Some historical exports kept only the first 44 characters of a chain-qualified asset.
 * Recover an exact identity only from that decision's own frozen feature record. */
internal object ResearchAsset9085 {
    fun identity(row: JSONObject): String {
        val stored = row.optString("mint")
        if (stored.length != 44 || '|' !in stored) return stored
        val address = stored.substringAfter('|')
        val fallback = if (address.startsWith("0x", true) && address.length < 42) "" else stored
        val p = row.optJSONObject("precursor9049") ?: return fallback
        val full = p.optString("assetId")
        val t = row.optLong("t")
        return if (full.length > 44 && full.startsWith(stored) && p.optInt("v") == 1 &&
            t > 0L && p.optLong("atMs") == t && p.optString("lane") == row.optString("lane")) full else fallback
    }

    private val chainPattern = Regex("[a-z0-9][a-z0-9-]{0,31}")
    fun validChain(chain: String): Boolean = chainPattern.matches(chain) && chain != "solana"

    /** Each mark and its liquidity must come from the same pool, chain, and base token. */
    fun poolMarks(body: String, chain: String, addresses: Set<String>, minLiquidity: Double): Map<String, Double> {
        val rows = try { org.json.JSONArray(body) } catch (_: org.json.JSONException) { return emptyMap() }
        val best = HashMap<String, Pair<Double, Double>>()
        for (i in 0 until rows.length()) {
            val pool = rows.optJSONObject(i) ?: continue
            if (pool.optString("chainId") != chain || pool.optString("pairAddress").isBlank()) continue
            val address = pool.optJSONObject("baseToken")?.optString("address")?.lowercase() ?: continue
            if (address !in addresses) continue
            val usd = pool.optDouble("priceUsd", Double.NaN)
            val depth = pool.optJSONObject("liquidity")?.optDouble("usd", Double.NaN) ?: continue
            if (usd.isFinite() && usd > 0.0 && depth.isFinite() && depth >= minLiquidity &&
                depth > (best[address]?.first ?: -1.0)) best[address] = depth to usd
        }
        return best.mapValues { it.value.second }
    }
}
