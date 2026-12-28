package com.lifecyclebot.perps.crypto

import java.math.BigInteger

/** Chain identity for a bridge lot comes from the durable filled order, not an address search or a symbol. */
internal object BridgeLotIdentity9865 {
    data class Witness(val positionId: String, val chainKey: String, val token: String,
                       val sourceSignature: String, val orderId: String, val raw: BigInteger,
                       val decimals: Int, val state: String)

    private fun evmAddress(value: String): Boolean =
        value.length == 42 && value.startsWith("0x", true) &&
            value.substring(2).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    fun canonical(w: Witness, supportedChain: Boolean, positionId: String,
                  token: String, signature: String, raw: BigInteger, decimals: Int): String? {
        if (!supportedChain || w.chainKey.isBlank() || positionId.isBlank() || w.positionId != positionId ||
            signature.isBlank() || w.sourceSignature != signature || w.orderId.isBlank() ||
            !evmAddress(token) || !evmAddress(w.token) || !w.token.equals(token, true) ||
            raw.signum() <= 0 || raw != w.raw || decimals !in 0..18 || decimals != w.decimals ||
            w.state !in setOf("OPEN", "REVERSE_PREPARED", "REVERSE_SUBMITTED", "CLOSED")) return null
        return "${w.chainKey.lowercase()}|${w.token.lowercase()}"
    }
}
