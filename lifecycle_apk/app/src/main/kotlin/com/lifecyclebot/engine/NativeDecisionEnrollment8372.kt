package com.lifecyclebot.engine

/** The learning door is independent of the live ownership/intent door. Pure so YES/NO parity is executable in tests. */
internal object NativeDecisionEnrollment8372 {
    data class Observation(val lane: String, val admitted: Boolean, val score: Int, val reason: String)
    const val CRYPTO_DESK_PRICE_SOURCE = "CRYPTO_ALT_DESK_7391"
    private val cryptoLanes = setOf("CORE", "EXPRESS", "DIP_HUNTER", "TREASURY", "CASHGEN", "QUALITY", "BLUECHIP",
        "SHITCOIN", "MOONSHOT", "PROJECT_SNIPER", "CYCLIC", "MANIPULATED")

    fun isCryptoDesk(priceSource: String): Boolean = priceSource == CRYPTO_DESK_PRICE_SOURCE

    fun cryptoLearningLane(lane: String): String? = lane.trim().uppercase().removePrefix("CRYPTO_")
        .takeIf { it in cryptoLanes }?.let { "CRYPTO_$it" }

    /** Preserve chain identity: identical EVM addresses on different chains are different assets. */
    fun learningIdentity(assetId: String, symbol: String, routedMint: String?): String {
        val raw = if (assetId.startsWith("solana|", true)) assetId.substringAfter('|') else assetId
        return routedMint?.takeIf { it.isNotBlank() } ?: raw.ifBlank { symbol.uppercase() }
    }

    /** A metadata update or carried number is not a new price observation. */
    fun observedPriceAt(price: Double, observedPrice: Double, observedAtMs: Long, nowMs: Long,
                        maxAgeMs: Long = 120_000L): Long =
        observedAtMs.takeIf { price.isFinite() && price > 0.0 && observedPrice == price &&
            it > 0L && nowMs - it in 0L..maxAgeMs } ?: 0L

    /** 8870: freshness belongs to the price observation, never a metadata/cache write. */
    fun priceAge8870(observedAtMs: Long, nowMs: Long): Long =
        if (observedAtMs > 0L && observedAtMs <= nowMs) nowMs - observedAtMs else Long.MAX_VALUE

    // V5.0.9488 — same key as replace, split and takeWhile, with no regex or tail list.
    // A run of punctuation is one separator. Each literal underscore is its own
    // separator. A digit anywhere in a word excludes the entire word and the tail.
    fun rule(reason: String): String {
        val text = reason.uppercase()
        var i = 0
        var words = 0
        var result: StringBuilder? = null
        while (i < text.length && words < 4) {
            val start = i
            while (i < text.length && text[i] in 'A'..'Z') i++
            if (i == start || (i < text.length && text[i] in '0'..'9')) break
            if (result == null) result = StringBuilder(minOf(text.length, 64)) else result.append('_')
            result.append(text, start, i)
            words++
            if (i == text.length) break
            if (text[i++] != '_') {
                while (i < text.length && text[i] != '_' && text[i] !in 'A'..'Z' && text[i] !in '0'..'9') i++
            }
        }
        return result?.toString() ?: "UNKNOWN"
    }

    fun observation(lane: String, eligible: Boolean, gradeable: Boolean, score: Int, reason: String): Observation? {
        if (!gradeable || lane.isBlank()) return null
        return Observation(lane.trim().uppercase(), eligible, score,
            "NATIVE_${if (eligible) "READY" else rule(reason)}")
    }

    /** Native READY describes a prediction; only downstream admission may stamp a fill/chase reference price. */
    fun predictionObservation8404(reason: String?): Boolean =
        reason?.startsWith("NATIVE_", ignoreCase = true) == true ||
            reason?.startsWith("CORTEX_SHADOW_", ignoreCase = true) == true

    fun executionAdmission(admitted: Boolean, reason: String?): Boolean =
        admitted && !predictionObservation8404(reason)

    fun bindExecutionWithoutReplacingObservation(admitted: Boolean, reason: String?, priorReason: String?): Boolean =
        executionAdmission(admitted, reason) && predictionObservation8404(priorReason)
}
