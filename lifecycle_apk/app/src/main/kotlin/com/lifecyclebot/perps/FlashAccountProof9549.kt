package com.lifecyclebot.perps

import org.json.JSONArray

internal enum class FlashAccountProof9549 { PRESENT, ABSENT, UNKNOWN }

/** An unavailable or malformed owner snapshot never proves an account is absent. */
internal fun flashAccountProof9549(positions: JSONArray?, key: String?): FlashAccountProof9549 {
    if (positions == null || key.isNullOrBlank()) return FlashAccountProof9549.UNKNOWN
    var malformed = false
    for (i in 0 until positions.length()) {
        val observed = positions.optJSONObject(i)?.opt("key") as? String
        if (observed == key) return FlashAccountProof9549.PRESENT
        if (observed.isNullOrBlank()) malformed = true
    }
    return if (malformed) FlashAccountProof9549.UNKNOWN else FlashAccountProof9549.ABSENT
}
