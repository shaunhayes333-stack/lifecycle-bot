package com.lifecyclebot.network

/** Match only the documented Sender path, never ordinary project RPC on the same gateway. */
internal object SenderRoute9477 {
    fun matches(host: String, path: String): Boolean =
        host.equals("beta.helius-rpc.com", ignoreCase = true) && path == "/fast"
}
