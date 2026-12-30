package com.lifecyclebot.network

/** One narrow per-coin socket at a time. A successful HTTP handshake is not
 * proof that Helius keeps delivering; two transport failures in a window
 * trial an independently hosted public JSON-RPC endpoint without any API key.
 * Auth/quota cooldown remains owned by OwnFeed9723. No provider is assumed healthy. */
internal class CoinSocketRecovery9875 {
    companion object {
        const val PUBLICNODE = "wss://solana-rpc.publicnode.com"
        const val WINDOW_MS = 180_000L
        const val TRIAL_MS = 120_000L
        // superseded by V5.0.9896 (R950): programEndpoint sent every even program-tape link (each successor and reconnect) to
        // PublicNode while the free node was healthy. The program relay now keeps its own instance of this policy and moves
        // to PublicNode only after its free-node link was lost ([freeEndpoint] / [freeLost]), as the coin sockets do.
    }
    private var lastHeliusFailure = -1L
    private var failures = 0
    private var trialUntil = 0L
    private var alternate = true
    private var publicAlternateUntil = 0L

    @Synchronized fun heliusLost(now: Long): Boolean {
        failures = if (lastHeliusFailure >= 0 && now - lastHeliusFailure in 0..WINDOW_MS) failures + 1 else 1
        lastHeliusFailure = now
        if (failures < 2) return false
        failures = 0
        trialUntil = now + TRIAL_MS
        alternate = true
        return true
    }

    @Synchronized fun trial(now: Long): Boolean = now < trialUntil

    @Synchronized fun freeEndpoint(now: Long, primary: String): String =
        if ((trial(now) && alternate) || (!trial(now) && now < publicAlternateUntil)) PUBLICNODE else primary

    /** Only rotate on the real selected free socket's loss, never on a late old callback. */
    @Synchronized fun freeLost(now: Long, url: String, primary: String): Boolean {
        if (url != freeEndpoint(now, primary)) return false
        if (trial(now)) alternate = !alternate
        else publicAlternateUntil = if (url == primary) now + TRIAL_MS else 0L
        return true
    }
}
