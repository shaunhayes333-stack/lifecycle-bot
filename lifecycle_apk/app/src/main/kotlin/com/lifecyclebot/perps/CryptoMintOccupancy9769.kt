package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.AssetClass
import java.util.concurrent.ConcurrentHashMap

/** A static symbol and a registry row can offer the same spot mint simultaneously.
 * Keep the canonical spelling of the order, its prices and receipts untouched.
 */
internal class CryptoMintOccupancy9769 {
    private val paperClaims = ConcurrentHashMap.newKeySet<String>()
    private val liveClaims = ConcurrentHashMap.newKeySet<String>()

    fun claimed(mint: String, paper: Boolean): Boolean =
        (if (paper) paperClaims else liveClaims).contains(mint)

    suspend fun attempt(
        mint: String,
        paper: Boolean,
        occupied: () -> Boolean,
        submit: suspend () -> Unit,
    ): Boolean {
        val claims = if (paper) paperClaims else liveClaims
        if (!claims.add(mint)) return false
        try {
            // Re-read after acquiring. The previous owner may just have recorded a
            // position or transferred a signed transaction to pending recovery.
            if (occupied()) return false
            submit()
            return true
        } finally {
            claims.remove(mint)
        }
    }

    companion object {
        // The same cooldown applies across scanner aliases, never across books.
        fun cooldownKey9773(asset: String, paper: Boolean): String {
            val key = asset.trim()
            if (key.isBlank()) return ""
            val exact = DynamicAltTokenRegistry.solanaMintOf8866(key) ?: key
            return (if (paper) "PAPER:" else "LIVE:") + exact
        }

        // A shared paper wallet already refuses the same raw mint twice.
        // Apply that rule to the registry spelling in either direction.
        fun samePaperAsset(held: String, heldClass: AssetClass, incoming: String, incomingClass: AssetClass): Boolean {
            if (held == incoming) return true
            if (heldClass != AssetClass.CRYPTO_ALT && incomingClass != AssetClass.CRYPTO_ALT) return false
            if (heldClass != AssetClass.CRYPTO_ALT && heldClass != AssetClass.SOLANA_TOKEN) return false
            if (incomingClass != AssetClass.CRYPTO_ALT && incomingClass != AssetClass.SOLANA_TOKEN) return false
            return DynamicAltTokenRegistry.sameAsset8866(held, incoming)
        }
    }
}
