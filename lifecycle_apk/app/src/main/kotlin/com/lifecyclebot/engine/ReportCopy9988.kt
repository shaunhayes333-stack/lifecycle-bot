package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.NativeMemory9729
import java.io.File

/**
 * V5.0.9988 §THE_COPY_IN_RUST (R632) — owner, 31 Dec 2026: "the report generation kills the bot completely  move it to rust".
 *
 * The readable Copy (ReportBudget8176.forCopy8176: compact8176 then budget8176) split the 1.9 MB report into ~6,000 lines and ran
 * regexes, joins and copies over them: 71 to 80 MB of short-lived objects and 100 to 300 ms on a desktop for each Copy of the 9969
 * and 9973 reports, made while the bot trades on a heap already 81 % full. native/aate_core/src/report_copy.rs makes the same text
 * from the report's characters in memory the collector never walks; the only Java object made is the result (~0.35 MB).
 *
 * Same text, byte for byte: checked on all 25 saved reports and 1,050 mixed ones against the Kotlin. On the phone the first Copy
 * of each native build makes both and compares them; one difference puts the Kotlin back for that build, written down in
 * [FILE_9988]. Text where a phone text rule could part from the Rust (report_copy.rs names them) gets the Kotlin too.
 */
object ReportCopy9988 {
    private const val FILE_9988 = "report_copy_9988.state"
    private const val FIRST_SCRATCH_9988 = 1 shl 16
    @Volatile private var scratchBytes9988 = FIRST_SCRATCH_9988
    @Volatile private var verdict9988: String? = null
    @Volatile var lastLine9988 = "reportCopy9988[none yet]"; private set

    /** The Copy text made in Rust, or null when the Kotlin must make it. */
    fun copy(raw: String): String? {
        if (!NativeCore9765.loaded()) return null
        val v = verdict9988 ?: read9988()
        if (v.startsWith("off")) { lastLine9988 = "reportCopy9988[kotlin $v]"; return null }
        val t0 = System.nanoTime()
        val info = IntArray(2)
        val out = try { native9988(raw, info) } catch (t: Throwable) { info[0] = -9; null }
        val ms = (System.nanoTime() - t0) / 1_000_000
        if (out == null) {
            lastLine9988 = "reportCopy9988[kotlin code=${info[0]} chars=${raw.length}]"
            count9988("REPORT_COPY_9988_KOTLIN_${-info[0]}")
            return null
        }
        if (v != "ok") {
            val k = ReportBudget8176.forCopyKotlin8176(raw)
            if (k != out) {
                var i = 0
                while (i < minOf(k.length, out.length) && k[i] == out[i]) i++
                write9988("off differs at $i of ${k.length}/${out.length}")
                lastLine9988 = "reportCopy9988[kotlin: rust differed at $i, Kotlin kept for this build]"
                count9988("REPORT_COPY_9988_DIFFERED")
                return k
            }
            write9988("ok")
        }
        lastLine9988 = "reportCopy9988[rust ms=$ms chars=${raw.length}->${out.length} scratchKB=${scratchBytes9988 / 1024}]"
        count9988("REPORT_COPY_9988_RUST")
        return out
    }

    internal fun native9988(raw: String, info: IntArray): String? {
        var out = NativeCore9765.reportCopy(raw, NativeMemory9729.block(scratchBytes9988), info)
        if (out == null && info[0] == -4 && info[1] > 0) {
            scratchBytes9988 = info[1]
            out = NativeCore9765.reportCopy(raw, NativeMemory9729.block(info[1]), info)
        }
        return out
    }

    private fun stateFile9988(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9988) } } catch (_: Throwable) { null }

    private fun read9988(): String {
        val line = try { stateFile9988()?.takeIf { it.isFile }?.readText()?.trim() } catch (_: Throwable) { null }
        val mine = line?.takeIf { it.startsWith("${NativeCore9765.ABI} ") }?.substringAfter(' ') ?: "unchecked"
        verdict9988 = mine
        return mine
    }

    private fun write9988(v: String) {
        verdict9988 = v
        try { stateFile9988()?.writeText("${NativeCore9765.ABI} $v\n") } catch (_: Throwable) {}
    }

    private fun count9988(key: String) { try { PipelineHealthCollector.labelInc(key) } catch (_: Throwable) {} }

    internal fun resetForTest9988() { verdict9988 = null; scratchBytes9988 = FIRST_SCRATCH_9988 }
}
