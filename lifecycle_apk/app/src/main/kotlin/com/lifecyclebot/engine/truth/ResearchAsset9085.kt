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

    /**
     * V5.0.9492. A research row can carry an entry basis rebased to a later mark.
     * Only the feature snapshot describes the cap the lane model saw. Do not
     * rewrite the entry economics. Legacy single-basis rows keep their original
     * cap unless labelled as a recovery. An invalid snapshot is never legacy.
     */
    fun decisionCap9492(row: JSONObject): Double {
        fun positive(o: JSONObject): Double =
            o.optDouble("mcap", Double.NaN).takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
        if (!row.has("precursor9049")) {
            val reason = row.optString("reason")
            return if ("LOSTMARK8983" in reason || reason.startsWith("LATE_READ_8884:") ||
                row.has("clockBasis9480")) Double.NaN else positive(row)
        }
        val p = row.optJSONObject("precursor9049") ?: return Double.NaN
        val t = row.optLong("t", 0L)
        val lane = row.optString("lane")
        val mint = identity(row)
        if (t <= 0L || mint.isBlank() || lane.isBlank() || p.optInt("v") != 1 ||
            !p.optBoolean("rawPresent") || p.optString("assetId") != mint ||
            p.optLong("atMs") != t || p.optString("lane") != lane) return Double.NaN
        return positive(p)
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
