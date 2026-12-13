package com.lifecyclebot.engine.truth

/** Internal numeric fields written with Double.toString. Missing and malformed
 * values stay unknown. Avoid a pattern matcher for each feature on cold start. */
internal object CheckpointNumber9485 {
    fun read(value: String): Double = when (value) {
        "NaN", "", "null" -> Double.NaN
        "0.0" -> 0.0
        "1.0" -> 1.0
        "-0.0" -> -0.0
        else -> try { java.lang.Double.parseDouble(value) } catch (_: NumberFormatException) { Double.NaN }
    }
}
