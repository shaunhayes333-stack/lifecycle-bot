package com.lifecyclebot.network

/**
 * Only unsigned background quotes can rest a credential after a real HTTP 401.
 * This is never a price cache or a trade gate. Endpoint+actual wire credential
 * isolate a rejected key from any other key, alternate host, order/build or sell.
 */
internal class JupiterObservationAuth9867 {
    private data class Scope(val host: String, val path: String, val credential: String) {
        override fun toString(): String = "Scope($host,$path)"
    }

    private val denied = LinkedHashMap<Scope, Long>(8, .75f, true)

    enum class Action { COMPATIBLE, BACKGROUND_HOST_MISS, BACKGROUND_QUOTA_PAUSE }

    companion object {
        private const val AUTH_REST_NS = 30_000_000_000L
        private const val CAP = 16
        const val LOCAL_HOST_FAILURE = "Jupiter GET LOCAL_HOST_CIRCUIT"
        const val LOCAL_AUTH_REST = "Jupiter GET LOCAL_AUTH_REST"

        fun backgroundUnsigned(observation: Boolean, exit: Boolean, host: String, path: String, hasTaker: Boolean): Boolean =
            observation && !exit && !hasTaker &&
                ((host == "api.jup.ag" && (path == "/swap/v2/order" || path == "/swap/v1/quote")) ||
                    (host == "lite-api.jup.ag" && path == "/swap/v1/quote"))

        fun action(background: Boolean, code: Int, synthetic: Boolean): Action = when {
            !background -> Action.COMPATIBLE
            synthetic -> Action.BACKGROUND_HOST_MISS
            code == 429 -> Action.BACKGROUND_QUOTA_PAUSE
            else -> Action.COMPATIBLE
        }
    }

    @Synchronized fun resting(host: String, path: String, wireCredential: String, nowNs: Long): Boolean {
        if (denied.isEmpty()) return false
        val key = Scope(host, path, wireCredential)
        val until = denied[key] ?: return false
        if (until - nowNs > 0L) return true
        denied.remove(key)
        return false
    }

    /** Do not infer an endpoint-wide refusal from any route/mint error or local synthetic response. */
    @Synchronized fun observe(host: String, path: String, wireCredential: String, code: Int, synthetic: Boolean, nowNs: Long) {
        if (synthetic) return
        if (code in 200..299) {
            if (denied.isNotEmpty()) denied.remove(Scope(host, path, wireCredential))
        } else if (code == 401) {
            denied[Scope(host, path, wireCredential)] = nowNs + AUTH_REST_NS
            while (denied.size > CAP) denied.remove(denied.keys.first())
        }
    }
}
