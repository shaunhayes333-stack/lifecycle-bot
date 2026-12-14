package com.lifecyclebot.engine
import java.util.concurrent.ConcurrentHashMap
object CanonicalBuyFillRegistry {
    private const val TAG = "CanonicalBuyFillRegistry"
    /* ACTUAL_FILL_TYPE */
    val fills = ConcurrentHashMap<String, CanonicalBuyFill>()
    fun persistToDisk() { ContinuationProbe.note("latest-fill-persist") }
    /* ACTUAL_RECORD_METHOD */
}
