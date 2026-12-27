package com.lifecyclebot.perps

/** Scanner liveness and live order permission are independent. Neither can authorise a fill. */
internal object CryptoEntryFlow9764 {
    fun healthy(running: Boolean, engine: Boolean, monitor: Boolean, dynamic: Boolean) =
        running && engine && monitor && dynamic

    fun refusal(
        enabled: Boolean, live: Boolean, auto: Boolean, active: Boolean, paused: Boolean
    ): String? = when {
        !enabled -> "CRYPTO_TOGGLE_OFF_8043"
        !live -> "CRYPTO_MODE_CHANGED_9764"
        !auto -> "CRYPTO_AUTO_OFF_9764"
        !active -> "CRYPTO_RUNTIME_STOPPED_9764"
        paused -> "PREAUTH_BLOCK_RUNTIME_PAUSED_7884"
        else -> null
    }

    /** Preserve rank within each group. A scheduling hint never grants permission to submit. */
    fun <T> routeFirst(ranked: List<T>, plausible: (T) -> Boolean): List<T> {
        val (candidates, study) = ranked.partition(plausible)
        return candidates + study
    }

    /** A batch can answer only its requested mint, never a ticker alias. */
    fun usable(mint: String, observedMint: String, price: Double, at: Long, now: Long,
               maxAge: Long, sources: Int, corroborated: Boolean): Boolean =
        mint.isNotBlank() && mint == observedMint && price.isFinite() && price > 0.0 &&
            at in 1L..now && now - at <= maxAge && sources > 0 && (sources == 1 || corroborated)
}
