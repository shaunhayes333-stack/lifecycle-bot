package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicReference

/** Observes already-captured pass facts. It never reads an accounting owner or authorizes publication. */
internal class ReconciliationDiagnostics9324 {
    data class Pass(
        val startedNanos: Long,
        val finishedNanos: Long,
        val requestedKey: String?,
        val replayRevision: Long?,
        val finishKey: String?,
        val coherent: Boolean,
        val published: Boolean,
    )

    private val latest = AtomicReference<Pass?>(null)

    fun record(pass: Pass) {
        while (true) {
            val previous = latest.get()
            // A released owner may be descheduled before recording its diagnostics.
            // Its eventual write must not replace a later owner's completed record.
            if (previous != null && previous.startedNanos - pass.startedNanos > 0L) return
            if (latest.compareAndSet(previous, pass)) return
        }
    }

    fun latest(): Pass? = latest.get()
    fun clear() { latest.set(null) }

    data class Rendered(val summary: String, val keys: String)

    companion object {
        /** Formatting and key decomposition run only at the existing health/report capture cadence. */
        fun render(
            pass: Pass?,
            completedKey: String?,
            publishedKey: String?,
            beforeKey: String?,
            afterKey: String?,
            current: Boolean,
            nowNanos: Long,
        ): Rendered {
            val stale = linkedSetOf<String>()
            if (completedKey == null) stale += "no_completed"
            else {
                if (completedKey != publishedKey) stale += "publication"
                fun differences(other: String?) {
                    if (other == null) { stale += "unknown_key"; return }
                    if (other == completedKey) return
                    val expected = completedKey.split('|')
                    val observed = other.split('|')
                    if (expected.size != 4 || observed.size != 4) { stale += "key"; return }
                    val names = arrayOf("journal", "position", "receipt", "cash")
                    for (i in names.indices) if (expected[i] != observed[i]) stale += names[i]
                }
                differences(beforeKey)
                differences(afterKey)
            }
            if (beforeKey != afterKey) stale += "capture_moved"
            if (!current && stale.isEmpty()) stale += "status"
            val outcome = when {
                pass == null -> "none"
                pass.published -> "published"
                pass.requestedKey == null || pass.finishKey == null -> "unknown_key"
                pass.requestedKey != pass.finishKey -> "superseded"
                !pass.coherent -> "incomplete"
                else -> "unpublished"
            }
            val durationMs = pass?.let { (it.finishedNanos - it.startedNanos).coerceAtLeast(0L) / 1_000_000L }
            val ageMs = pass?.let { (nowNanos - it.finishedNanos).coerceAtLeast(0L) / 1_000_000L }
            return Rendered(
                summary = "recon9324[stale=${stale.joinToString("+").ifEmpty { "none" }} pass=$outcome ms=${durationMs ?: "?"} ageMs=${ageMs ?: "?"}] ",
                keys = "reconKeys9324[req=${pass?.requestedKey ?: "?"} row=${pass?.replayRevision ?: "?"} " +
                    "end=${pass?.finishKey ?: "?"} done=${completedKey ?: "?"} pub=${publishedKey ?: "?"} " +
                    "now=${beforeKey ?: "?"}${if (beforeKey == afterKey) "" else "->${afterKey ?: "?"}"}] ",
            )
        }
    }
}
