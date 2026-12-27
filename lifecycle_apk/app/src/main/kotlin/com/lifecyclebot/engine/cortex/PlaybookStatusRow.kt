package com.lifecyclebot.engine.cortex

/** One diagnostic observation. Missing measurements are distinct from measured zeroes. */
internal class PlaybookStatusRow(
    private val id: String,
    private val priorOrExpected: Double,
    private val n: Int?,
    private val mean: Double?,
    private val raw: Double?,
    private val executable: Double?,
    private val authority: Double,
    private val labelAuthority: Double,
    private val hive: String
) {
    fun render(): String = buildString {
        append(id).append('[')
        if (n == null) {
            append("prior ").append("%+.1f".format(priorOrExpected))
        } else {
            append('n').append(n).append(' ').append("%+.1f".format(requireNotNull(mean))).append('%')
            if (raw != null) append("~raw").append("%+.1f".format(raw)).append('%')
            if (executable != null) append(" exec").append("%+.1f".format(executable)).append('%')
            append(" exp ").append("%+.1f".format(priorOrExpected))
        }
        if (authority > 0.0 || labelAuthority > 0.0) {
            append(" auth=").append("%.2f".format(authority))
            if (authority < labelAuthority) {
                append("(labels ").append("%.2f".format(labelAuthority)).append(", realisedCap8291)")
            }
        }
        append(hive).append(']')
    }
}
