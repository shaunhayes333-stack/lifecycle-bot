package com.lifecyclebot.engine.truth

/**
 * A signed exit may precede journal and terminal persistence. The archive is
 * deliberately left intact for forensics. A later extreme cannot label the
 * trade and the compressed change points cannot supply its exact replacement.
 */
internal object ConfirmedHold {
    data class Labels(val high: Double = Double.NaN, val low: Double = Double.NaN)
    val unknown = Labels()

    fun live(positionId: String, mint: String, opened: Long, signature: String, settled: Long): Labels {
        if (positionId.isBlank() || mint.isBlank() || signature.isBlank()) return unknown
        return try {
            val leg = ExecTrace9087.uniqueFullExit(mint, signature) ?: return unknown
            labels(PositionExcursion8082.forClose(positionId), opened, leg.callMs,
                leg.confirmedSubmitMs9465, leg.confirmMs, settled)
        } catch (_: Exception) {
            // A missing measurement must never interrupt receipt application.
            unknown
        }
    }

    internal fun labels(hold: PositionExcursion8082.Excursion?, opened: Long, called: Long,
                        signedSend: Long, confirmed: Long, settled: Long): Labels {
        if (hold == null || opened <= 0L || opened > called || called > signedSend ||
            signedSend > confirmed || confirmed > settled || hold.samples <= 0 ||
            hold.returnBasis9465 != ExitReturnBasis9465.NET_SOL_ON_COST ||
            !hold.denominator9465.isFinite() || hold.denominator9465 <= 0.0) return unknown
        fun bounded(at: Long, value: Double) =
            if (at >= opened && at < confirmed && value.isFinite()) value else Double.NaN
        return Labels(bounded(hold.mfeAtMs, hold.mfePct), bounded(hold.maeAtMs, hold.maePct))
    }
}
