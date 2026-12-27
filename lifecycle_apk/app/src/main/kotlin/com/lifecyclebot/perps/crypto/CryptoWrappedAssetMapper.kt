package com.lifecyclebot.perps.crypto

import com.lifecyclebot.perps.DynamicAltTokenRegistry

/** Only a pinned asset can turn a static market price into a Solana spot order.
 * Dynamic discoveries carry their own explicit chain and address. A matching
 * ticker, even a unique one on an exchange list, does not prove equivalence.
 */
object CryptoWrappedAssetMapper {
    fun resolveWrappedMint(symbol: String): String? {
        val sym = symbol.trim().uppercase()
        val profile = CryptoAssetRegistry.get(sym)
        if (profile != null) {
            if (profile.isNativeOnly || profile.isPerpOnly) return null
            return profile.possibleSolanaMints.firstOrNull()
        }
        return DynamicAltTokenRegistry.pinnedStaticMint9771(sym)
    }

    /** Returns true iff the symbol is known to have NO Solana
     *  representation at all (BTC native, XMR native, etc.). */
    fun isNativeOnly(symbol: String): Boolean =
        CryptoAssetRegistry.isKnownNativeOnly(symbol)
}
