package com.lifecyclebot.engine

/** Only for POOL and QUALIFIED observations. Never parse a ticket or a lot as a compact key. */
internal data class DeskObservation9645(
    val asset: String, val version: Long, val mode: String, val crypto: Boolean, val generation: Long,
) {
    val scope: String get() = "$generation|$mode|${if (crypto) "CRYPTO" else "MEME"}"
    fun invalid(): String? = when {
        asset.isBlank() || asset.any { it.isWhitespace() } -> "ASSET"
        version <= 0 -> "VERSION"
        mode !in books -> "MODE"
        generation < 0 -> "GENERATION"
        !crypto && external(asset) -> "ORIGIN"
        else -> null
    }

    companion object {
        private val books = setOf("LIVE", "PAPER", "SHADOW")
        private val namespaces = setOf("cg", "static", "perps", "unresolved")
        fun namespaced(asset: String): Boolean = ':' in asset && asset.substringBefore(':') in namespaces
        fun external(asset: String): Boolean = asset.indexOf('|') > 0 || namespaced(asset)

        /** Legacy fallback. Only reserved namespaces can contain a colon. A reason suffix is not a version. */
        fun externalKey(key: String): Pair<String, Long>? {
            val split = key.lastIndexOf(':')
            if (split < 1) return null
            val asset = key.substring(0, split)
            if (!external(asset) || asset.endsWith(':') || asset.endsWith('|') || asset.any { it.isWhitespace() }) return null
            val raw = key.substring(split + 1)
            if (raw.any { it !in '0'..'9' }) return null
            return asset to (raw.toLongOrNull()?.takeIf { it > 0 } ?: return null)
        }
    }
}
