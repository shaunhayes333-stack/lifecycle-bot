package com.lifecyclebot.engine

import org.json.JSONObject

/** Observation identity only. This never authorizes an entry or replaces an execution receipt. */
data class CopyEntryEvidence9311(
    val wallet: String,
    val mint: String,
    val observedAtMs: Long,
    val signalId: Long,
    val generation: Long,
    val mode: String,
    val candidateVersion: Long,
) {
    fun matches(mint: String, mode: String, candidateVersion: Long): Boolean =
        wallet.isNotBlank() && mint.isNotBlank() && this.mint == mint && this.mode.equals(mode, true) &&
            (mode.equals("LIVE", true) || mode.equals("PAPER", true)) && observedAtMs > 0L && signalId > 0L && generation >= 0L &&
            candidateVersion > 0L && this.candidateVersion == candidateVersion

    internal fun json(): JSONObject = JSONObject().put("wallet", wallet).put("mint", mint)
        .put("observedAtMs", observedAtMs).put("signalId", signalId).put("generation", generation)
        .put("mode", mode).put("candidateVersion", candidateVersion)

    companion object {
        internal fun decode(json: JSONObject?): CopyEntryEvidence9311? {
            if (json == null) return null
            val evidence = try { CopyEntryEvidence9311(json.getString("wallet"), json.getString("mint"),
                json.getLong("observedAtMs"), json.getLong("signalId"), json.getLong("generation"),
                json.getString("mode"), json.getLong("candidateVersion")) } catch (_: Exception) { return null }
            return evidence.takeIf { it.matches(it.mint, it.mode, it.candidateVersion) }
        }
    }
}

/** The token cycle is synchronous. A later signal or a mode switch cannot change this pass's evidence. */
internal object CopySignalAttribution9311 {
    private val pass = ThreadLocal<CopySignalHandoff9311.Signal?>()

    fun <T> withSignal(signal: CopySignalHandoff9311.Signal?, block: () -> T): T {
        val previous = pass.get()
        if (signal == null) pass.remove() else pass.set(signal)
        return try { block() } finally { if (previous == null) pass.remove() else pass.set(previous) }
    }

    fun capture(mint: String, mode: String, candidateVersion: Long,
                nowNs: Long = System.nanoTime()): CopyEntryEvidence9311? {
        val signal = pass.get() ?: return null
        if (signal.expiresAtNs - nowNs <= 0L || signal.mint != mint ||
            !(if (signal.paper) "PAPER" else "LIVE").equals(mode, true) || candidateVersion <= 0L) return null
        return CopyEntryEvidence9311(signal.wallet, signal.mint, signal.observedAtMs, signal.id,
            signal.generation, if (signal.paper) "PAPER" else "LIVE", candidateVersion)
    }
}
