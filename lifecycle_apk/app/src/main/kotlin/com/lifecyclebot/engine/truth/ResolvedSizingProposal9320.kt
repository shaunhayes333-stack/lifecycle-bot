package com.lifecyclebot.engine.truth

/** Evidence that this exact proposal already passed the common resolver. This is not an entry permission. */
object ResolvedSizingProposal9320 {
    private const val MAX_AGE_MS = 30_000L // The preceding 7925 receipt window, unchanged.

    class Receipt private constructor(
        val mint: String,
        val lane: String,
        val paperMode: Boolean,
        val candidateVersion: Long,
        val amountSol: Double,
        val observedAtMs: Long,
        val mintFactorsApplied: Boolean,
    ) {
        fun matches(mint: String, lane: String, paperMode: Boolean, candidateVersion: Long,
                    amountSol: Double, nowMs: Long = System.currentTimeMillis()): Boolean =
            this.mint == mint && this.lane == CanonicalLaneIdentity6506.canonical(lane) &&
                this.paperMode == paperMode && this.candidateVersion == candidateVersion &&
                amountSol.isFinite() && amountSol > 0.0 && this.amountSol.toBits() == amountSol.toBits() &&
                nowMs >= observedAtMs && nowMs - observedAtMs <= MAX_AGE_MS

        /** A named downstream proposal transform keeps the original evidence clock and generation. */
        fun resized(previousSol: Double, nextSol: Double): Receipt? =
            if (amountSol.toBits() != previousSol.toBits() || !nextSol.isFinite() || nextSol <= 0.0) null
            else Receipt(mint, lane, paperMode, candidateVersion, nextSol, observedAtMs, mintFactorsApplied)

        // Equal amounts without a receipt, or a replacement receipt, cannot reuse the other's FDG cache result.
        val cacheKey: String get() = "$mint|$lane|$paperMode|$candidateVersion|${amountSol.toBits()}|$observedAtMs|$mintFactorsApplied"

        companion object {
            internal fun fromResolution(mint: String, lane: String, paperMode: Boolean, candidateVersion: Long,
                                        observedAtMs: Long, resolution: OrderSizeResolver6441.Resolution, resolvedMint: String = ""): Receipt? {
                val canonical = CanonicalLaneIdentity6506.canonical(lane)
                if (mint.isBlank() || canonical.isBlank() || candidateVersion <= 0L || observedAtMs <= 0L ||
                    !resolution.executable || !resolution.finalSizeSol.isFinite() || resolution.finalSizeSol <= 0.0 ||
                    (resolvedMint.isNotBlank() && resolvedMint != mint)) return null
                return Receipt(mint, canonical, paperMode, candidateVersion, resolution.finalSizeSol, observedAtMs, resolvedMint == mint)
            }
        }
    }

    data class Proposal(val amountSol: Double, val receipt: Receipt?)

    /** Keep the producer's existing resolver arguments, including its intentional blank contributor mint. */
    fun resolve(mint: String, lane: String, paperMode: Boolean, resolvedMint: String = "",
                resolver: () -> OrderSizeResolver6441.Resolution): Proposal {
        val version = try { com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(mint) }
            catch (_: Throwable) { 0L }
        val at = System.currentTimeMillis()
        val resolved = resolver()
        return Proposal(resolved.finalSizeSol, Receipt.fromResolution(mint, lane, paperMode, version, at, resolved, resolvedMint))
    }

    fun applied(receipt: Receipt?, mint: String, lane: String, paperMode: Boolean, candidateVersion: Long,
                proposedSol: Double, nowMs: Long = System.currentTimeMillis()): Boolean =
        receipt?.matches(mint, lane, paperMode, candidateVersion, proposedSol, nowMs) == true
}
