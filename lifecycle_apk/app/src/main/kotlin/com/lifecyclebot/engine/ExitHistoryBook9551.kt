package com.lifecyclebot.engine

/** Old lane-only keys are legacy diagnostics, never evidence for an exact trading book. */
internal object ExitHistoryBook9551 {
    fun label(isPaper: Boolean): String = if (isPaper) "PAPER" else "LIVE"

    fun qualify(layer: String, mode: String?): String {
        val key = layer.uppercase()
        return when (mode?.uppercase()) {
            "PAPER" -> "$key@PAPER"
            "LIVE" -> "$key@LIVE"
            else -> key
        }
    }

    fun belongsToLayer(key: String, layer: String): Boolean {
        val owner = key.substringBefore(':')
        return owner == qualify(layer, null) || owner == qualify(layer, "LIVE") || owner == qualify(layer, "PAPER")
    }
}
