package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.URI

/** Small, explicit evidence schema. This is a sampled diagnostic export, never a trading or learning input. */
internal object DiagnosticsPayload9302 {
    const val MAX_PLAIN_BYTES = 384 * 1024
    const val TAIL_BYTES = 64 * 1024
    const val MAX_EPISODES = 256
    const val MAX_RUNNER_PICKS_9326 = 64
    const val MAX_TRADES = 128
    private const val MAX_RESEARCH_ROWS = 24
    private const val FOOTER_RESERVE = 2048
    private val sensitiveName = Regex("(?i).*(secret|credential|password|private.?key|api.?key|auth|mnemonic|seed|cookie|wallet|url|uri).*")
    private val url = Regex("(?i)\\b(?:https?|libsql|wss?)://[^\\s\"<>]+")
    private val bearer = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")
    private val assignment = Regex("(?i)\\b(api[_-]?key|access[_-]?token|auth[_-]?token|password|secret|private[_-]?key|mnemonic)\\s*[:=]\\s*[^\\s,;]+")
    private val jwt = Regex("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b")

    /** Consent is pinned to a complete HTTPS origin; changing DB host/port revokes it. No userinfo, query or path. */
    fun endpoint(raw: String): String? = try {
        val u = URI(raw.trim().replaceFirst(com.lifecyclebot.engine.Rx9764.of("^libsql://"), "https://"))
        if (u.scheme != "https" || u.host.isNullOrBlank() || u.rawUserInfo != null || u.rawQuery != null ||
            u.rawFragment != null || u.rawPath.orEmpty() !in setOf("", "/") || u.port !in setOf(-1, 443)) null
        else "https://${u.host.lowercase()}"
    } catch (_: Exception) { null }

    fun redact(text: String, secrets: List<String>): String {
        var result = text
        for (secret in secrets) if (secret.length >= 16) result = result.replace(secret, "[REDACTED]")
        result = bearer.replace(result, "Bearer [REDACTED]")
        result = assignment.replace(result) { "${it.groupValues[1]}=[REDACTED]" }
        result = jwt.replace(result, "[REDACTED_JWT]")
        return url.replace(result, "[REDACTED_URL]")
    }

    /** One cooperative deadline, including source sampling. An already-blocked source cannot be interrupted here. */
    class CaptureBudget9317(private val durationNs: Long, private val nanoTime: () -> Long = System::nanoTime) {
        private val startedNs = nanoTime()
        val deadlineNs = startedNs + durationNs
        private var expired = false
        init { require(durationNs > 0L) }
        fun elapsedNs(): Long = (nanoTime() - startedNs).coerceAtLeast(0L)
        fun hasTime(): Boolean {
            if (!expired && elapsedNs() >= durationNs) expired = true
            return !expired
        }
        fun overrunMs(): Long = ((elapsedNs() - durationNs).coerceAtLeast(0L) / 1_000_000L)
    }

    /** A bounded detached source; rows are serialized only when visited, never as a second full JSON batch. */
    class Sample9317(val rowCount: Int, val rowAt: (Int) -> JSONObject = { error("No sampled rows") },
                     val metadata: JSONObject? = null)

    class SampleSource9317(val name: String, val rowLimit: Int, internal val load: () -> Sample9317) {
        var sample: Sample9317? = null; internal set
        var state = "NOT_SAMPLED_TIME_BUDGET"; internal set
        var written = 0; internal set
        var omittedForBytes = 0; internal set
        var metadataWritten = false; internal set
        internal var next = 0
        internal val deferred = java.util.ArrayDeque<Int>()
        fun available(): Any = sample?.rowCount ?: JSONObject.NULL
        fun receipt(): JSONObject = JSONObject().put("state", state).put("available", available())
            .put("written", written).put("omittedForByteLimit", omittedForBytes)
            .put("rowsConsidered", next).put("deferredBeforeDeadline", deferred.size)
            .put("notVisitedBeforeDeadline", sample?.let { it.rowCount - next } ?: JSONObject.NULL)
            .put("notWrittenBeforeDeadline", sample?.let { it.rowCount - written - omittedForBytes } ?: JSONObject.NULL)
            .put("metadataWritten", metadataWritten)
    }

    class Lines(private val out: OutputStream, private val maxBytes: Int = MAX_PLAIN_BYTES) {
        var bytes = 0; private set
        var rows = 0; private set
        var omitted = 0; private set
        private val remaining: Int get() = (maxBytes - FOOTER_RESERVE - bytes).coerceAtLeast(0)
        private fun write(data: ByteArray) {
            out.write(data); bytes += data.size; rows++
        }
        fun append(row: JSONObject): Boolean {
            val data = (row.toString() + "\n").toByteArray(Charsets.UTF_8)
            if (data.size > remaining) { omitted++; return false }
            write(data); return true
        }

        /**
         * Journal receipts get first use of half the remaining payload. Other sampled row groups
         * share the other half fairly, then reuse any unspent shares in journal-first round-robin
         * order. A share-deferred row and its tail resume in original source order. A row that
         * exceeds the total remaining payload is omitted without hiding later small rows.
         * Empty groups reserve nothing. All visits share the
         * same deadline and each source's fixed row limit; optional snapshots start after receipts.
         */
        fun samples9317(journal: SampleSource9317, other: List<SampleSource9317>, budget: CaptureBudget9317) {
            val sources = listOf(journal) + other
            fun load(source: SampleSource9317) {
                if (!budget.hasTime()) return
                if (remaining < 3) { source.state = "NOT_SAMPLED_BYTE_BUDGET"; return }
                val sampled = source.load()
                require(sampled.rowCount in 0..source.rowLimit)
                source.sample = sampled
                source.state = "SAMPLED"
                if (sampled.metadata != null && budget.hasTime()) source.metadataWritten = append(sampled.metadata)
            }
            fun omit(source: SampleSource9317) { source.omittedForBytes++; omitted++ }
            fun emit(groups: List<SampleSource9317>, shares: IntArray?, reclaim: Boolean) {
                val paused = BooleanArray(groups.size)
                while (true) {
                    var visited = false
                    for ((index, source) in groups.withIndex()) {
                        val sampled = source.sample ?: continue
                        if (paused[index]) continue
                        val pending = source.deferred.isNotEmpty() || source.next < sampled.rowCount
                        if (!pending) continue
                        if (!budget.hasTime()) return
                        visited = true
                        val rowIndex = if (reclaim && source.deferred.isNotEmpty()) source.deferred.removeFirst() else source.next++
                        // Even an empty JSON object plus newline needs three bytes. Once none can
                        // fit, account for the bounded outstanding rows without allocating them.
                        if (remaining < 3) { omit(source); continue }
                        val data = (sampled.rowAt(rowIndex).toString() + "\n").toByteArray(Charsets.UTF_8)
                        if (data.size > remaining) { omit(source); continue }
                        if (shares != null && data.size > shares[index]) {
                            source.deferred.addLast(rowIndex)
                            paused[index] = true
                            continue
                        }
                        write(data); source.written++
                        if (shares != null) shares[index] -= data.size
                    }
                    if (!visited) return
                }
            }

            load(journal)
            emit(listOf(journal), intArrayOf(remaining / 2), false)
            for (source in other) load(source)
            val sampledOther = other.filter { (it.sample?.rowCount ?: 0) > 0 }
            if (sampledOther.isNotEmpty()) emit(sampledOther, IntArray(sampledOther.size) { remaining / sampledOther.size }, false)
            emit(sources, null, true)
        }
        fun finish(detail: JSONObject) {
            val footer = detail.put("kind", "capture_end").put("rows", rows).put("omittedForByteLimit", omitted)
                .put("plainBytesBeforeFooter", bytes)
            val data = (footer.toString() + "\n").toByteArray(Charsets.UTF_8)
            require(data.size <= FOOTER_RESERVE && bytes + data.size <= maxBytes)
            out.write(data); bytes += data.size
        }
    }

    data class Tail(val lines: List<String>, val sourceBytes: Long, val startOffset: Long, val endOffset: Long)

    /** Reads at most 64 KiB from an append-only source and excludes both incomplete edge lines. */
    fun tail(file: File, maxRows: Int = MAX_RESEARCH_ROWS): Tail {
        RandomAccessFile(file, "r").use { input ->
            val end = input.length()
            val start = (end - TAIL_BYTES).coerceAtLeast(0L)
            input.seek(start)
            val bytes = ByteArray((end - start).toInt())
            input.readFully(bytes)
            val text = bytes.toString(Charsets.UTF_8)
            val first = if (start > 0) text.indexOf('\n') + 1 else 0
            val last = text.lastIndexOf('\n')
            val lines = if (last < first || (start > 0 && first == 0)) emptyList()
                else text.substring(first, last).lineSequence().filter { it.isNotBlank() }
                    .toList().takeLast(maxRows.coerceIn(0, MAX_RESEARCH_ROWS))
            return Tail(lines, end, start, end)
        }
    }

    private fun JSONObject.number(name: String, value: Double): JSONObject =
        put(name, if (value.isFinite()) value else JSONObject.NULL)

    private fun inSession(at: Long, started: Long): Any =
        if (started > 0L) at >= started else JSONObject.NULL

    fun waitingSnapshot9309(s: com.lifecyclebot.engine.truth.HeardClock9075.WaitingSnapshot9309): JSONObject =
        JSONObject().put("kind", "waiting_snapshot").put("scope", "CURRENT_PROCESS_WEAK_NON_ATOMIC_SAMPLE")
            .put("sampleStartedAtMs", s.sampleStartedAtMs).put("sampleEndedAtMs", s.sampleEndedAtMs)
            .put("rowLimit", s.rowLimit).put("scanLimit", s.scanLimit)
            .put("openSizeBeforeApprox", s.openSizeBeforeApprox).put("openSizeAfterApprox", s.openSizeAfterApprox)
            .put("inspected", s.inspected).put("waitingPastTargetInInspected", s.waitingPastTargetInInspected)
            .put("changedBeforeIdentityCheck", s.changedBeforeIdentityCheck).put("rowsSelected", s.rows.size)
            .put("stopReason", s.stopReason).put("completeOpenCensus", false)
            .put("uninspectedEntriesPossible", true).put("iteratorStoppedEarly", s.stopReason != "ITERATION_END")
            .put("selectionOrder", "CONCURRENT_MAP_ITERATION_PREFIX_NOT_OLDEST")
            .put("targetMs", com.lifecyclebot.engine.truth.HeardClock9075.TARGET_MS_9075)
            .put("expiryMs", com.lifecyclebot.engine.truth.HeardClock9075.EXPIRE_MS_9075)
            .put("heardClock", "FIRST_ACCEPTED_HEARD_CALLBACK_SOURCE_TIME_NOT_BIRTH_OR_DECISION")
            .put("nudgeMarkerMeaning", "MARKED_ATTEMPT_NOT_CALLBACK_OR_DECISION_COMPLETION")
            .put("tradingEligibility", "NOT_ASSESSED")

    fun waitingRow9309(r: com.lifecyclebot.engine.truth.HeardClock9075.WaitingRow9309,
                       sampleStartedAtMs: Long, sessionStart: Long, secrets: List<String>): JSONObject =
        JSONObject().put("kind", "waiting_undecided").put("mint", r.mint)
            .put("heardAtMs", r.heardAtMs).put("firstHeardSource", redact(r.source, secrets))
            .put("sampleStartedAtMs", sampleStartedAtMs).put("ageAtSampleStartMs", r.ageAtSampleStartMs)
            .put("inCaptureSession", inSession(r.heardAtMs, sessionStart))
            .put("state", "OPEN_AT_IDENTITY_READ").put("nudgeMarkerPresent", r.nudgeMarkerPresent)
            .put("pastExpiryThresholdAtSampleStart", r.ageAtSampleStartMs >= com.lifecyclebot.engine.truth.HeardClock9075.EXPIRE_MS_9075)
            .put("mode", JSONObject.NULL).put("lane", JSONObject.NULL).put("setup", JSONObject.NULL)
            .put("candidateVersion", JSONObject.NULL).put("tradingEligibility", "NOT_ASSESSED")

    fun episode(e: DecisionEpisode8535.DiagnosticEpisode9302, sessionStart: Long, secrets: List<String>): JSONObject =
        JSONObject().put("kind", "decision_episode").put("mint", e.mint).put("lane", e.lane)
            .put("candidateVersion", e.version).put("decisionAtMs", e.openedMs).put("lastObservedAtMs", e.touchedMs)
            .put("episodeOpenedSourceAtMs", e.openedMs)
            .put("decisionClock", "FIRST_RECORDED_EPISODE_SOURCE_TIME_NOT_FIRST_COMPLETED_DECISION")
            .put("lastObservedClock", "LATEST_CALLBACK_SOURCE_TIME_NOT_RECEIPT_TIME")
            .put("inCaptureSession", inSession(e.openedMs, sessionStart)).put("setup", redact(e.setup, secrets))
            .put("nativeScore", e.nativeScore).put("admission", redact(e.admission, secrets))
            .put("admissionTraceHash", e.admissionHash).put("fdg", redact(e.fdg, secrets))
            .put("stages", e.stages).put("laterLabelReceipt", redact(e.label, secrets))
            .put("laterLabelMatch", if (e.label.isBlank()) "NONE" else "LATEST_MINT_LANE_NOT_EXACT_EPISODE")
            .put("laterLabelObservedAtMs", e.laterLabelObservedAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("laterLabelClock", "RECEIPT_OBSERVED_TIME_NOT_ORIGINAL_DECISION_TIME")
            .put("laterLabelSourceDecisionAtMs", JSONObject.NULL).put("laterLabelIsExactEpisode", false)
            .put("mode", e.mode).put("admissionAtMs", e.admissionAtMs)
            .put("episodeProcessId", DecisionEpisode8535.processIdentity9326)
            .put("evidenceKind", e.evidenceKind)
            .put("admissionSetup", e.admissionSetup.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            .put("sourceContextAtAssessmentStart", redact(e.sourceContext, secrets))
            .put("scannerContextAtAssessmentStart", redact(e.scannerContext, secrets))
            .put("sourceContextProvesDispatchOrigin", false)
            .put("runnerPickKey", e.runnerPickKey.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            .put("runnerPickMatch", when { e.runnerPickConflict -> "CONFLICTING_REASSESSMENT_DO_NOT_ATTRIBUTE";
                e.runnerPickKey.isNotBlank() -> "CAPTURED_CANDIDATE_PICK_EXACT_IDENTITY"; else -> "NONE" })
            .put("fdgExactCandidateVersion", e.fdgExactCandidate).put("fdgReasonRetained", redact(e.fdgReason, secrets))
            .put("ticketExactCandidateVersion", e.ticketExactCandidate).put("execExactCandidateVersion", e.execExactCandidate)
            .put("closeExactCandidateVersion", e.closeExactCandidate)
            .put("ticketEventId", e.ticketEventId.takeIf { it.isNotBlank() }?.let { redact(it, secrets) } ?: JSONObject.NULL)
            .put("execEventId", e.execEventId.takeIf { it.isNotBlank() }?.let { redact(it, secrets) } ?: JSONObject.NULL)
            .put("nativeAtMs", e.nativeAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("nativeAssessmentSourceAtMs", e.nativeAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("nativeAtClock", "ASSESSMENT_SOURCE_START_NOT_RESULT_AVAILABILITY")
            .put("nativeObservedAtMs", e.nativeObservedAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("nativeObservedClock", "EPISODE_NATIVE_CALLBACK_BODY_AFTER_LOCK_NOT_ASSESSMENT_COMPLETION")
            .put("nativeCompletedAtMs", JSONObject.NULL)
            .put("fdgAtMs", e.fdgAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("ticketAtMs", e.ticketAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("execAtMs", e.execAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("closeAtMs", e.closeAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("stageClock", "CALLBACK_SOURCE_TIMES_FOR_CANDIDATE_VERSION_NOT_STAGE_COMPLETION")
            .put("execStageProvesFill", false)
            .put("modeAppliesTo", "ADMISSION").put("fdgStageMode", "NOT_RECORDED_SEPARATELY")
            .put("economicsStage", "ADMISSION_NOT_EXECUTOR_QUOTE")
            .number("expectedNetPct", e.expectedNetPct).number("costPct", e.costPct)
            .number("costSizeSol", e.costSizeSol).number("costMargin", e.costMargin)
            .put("traceInputs", "NOT_RECORDED_BY_EPISODE")

    fun runnerPick9326(p: DecisionEpisode8535.RunnerPickDiagnostic9326, sessionStart: Long, secrets: List<String>): JSONObject =
        JSONObject().put("kind", "runner_pick_trace").put("episodeProcessId", p.processId)
            .put("mint", p.mint).put("pickKey", p.key).put("pickAtMs", p.pickAtMs).number("pickPriceUsd", p.priceUsd)
            .put("modeAtPick", p.mode).put("runtimeGenerationAtPick", p.generation)
            .put("dispatch", p.dispatch).put("dispatchObservedAtMs", p.dispatchAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("dispatchIsCompletedEvaluation", false)
            .put("labelerFirstLane", p.labelerLane.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            .put("labelerFirstVerdict", redact(p.labelerVerdict, secrets))
            .put("labelerFirstAtMs", p.labelerAtMs.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("labelerFirstStage", "FORWARD_LABELER_OBSERVATION_NOT_CANDIDATE_FDG_OR_FILL")
            .put("labelerFirstCandidateVersion", JSONObject.NULL)
            .put("retainedCandidateCount", p.candidates.size)
            .put("candidates", JSONArray().also { a -> p.candidates.forEach { a.put(episode(it, sessionStart, secrets)) } })
            .put("scope", "BOUNDED_CURRENT_PROCESS_PICK_256_EPISODE_512_JOURNAL")
            .put("missingCandidateMeans", "NO_EXACT_CANDIDATE_LINK_RETAINED_NOT_PROOF_OF_NO_EVALUATION")

    fun trade(t: Trade, sessionStart: Long, secrets: List<String>): JSONObject = JSONObject()
        .put("kind", "journal_row").put("sourceValidation", "RAW_UNFILTERED_RECEIPT")
        .put("mint", t.mint).put("mode", t.mode).put("lane", t.tradingMode).put("side", t.side)
        .put("atMs", t.ts).put("inCaptureSession", inSession(t.ts, sessionStart))
        .put("positionId", t.positionId).put("economicEventId", t.economicEventId)
        .put("operationId", t.operationId).put("partialSequence", t.partialSequence)
        .put("proofState", t.proofState).put("transactionSignature", t.sig)
        .put("reason", redact(t.reason, secrets)).put("originalExitReason", redact(t.originalExitReason, secrets))
        .put("entryAtMs", t.entryTsMs).number("entryCostSol", t.entryCostSol)
        .number("entryPrice", t.entryPriceSnapshot).number("entryMcapUsd", t.entryMcapUsd)
        .number("price", t.price).number("sol", t.sol).number("soldCostBasisSol", t.soldCostBasisSol)
        .number("grossProceedsSol", t.grossProceedsSol).number("feeSol", t.feeSol)
        .number("pnlSol", t.pnlSol).number("netPnlSol", t.netPnlSol).number("pnlPct", t.pnlPct)
        .put("entryRawQty", t.entryRawQty.toString()).put("consumedRawQty", t.canonicalConsumedRaw.toString())
        .put("remainingRawQty", t.remainingRawQty.toString()).put("tokenDecimals", t.tokenDecimals)
        .put("setup", "NOT_RECORDED_BY_JOURNAL_ROW")

    private val scalarFields = setOf("t", "mint", "lane", "setup", "src", "source", "horizonMs", "admitted", "stage", "fill",
        "pred", "v3", "mcap", "liq", "age", "cost", "net", "gross", "peakPct", "heldPeakPct", "minPct", "reason",
        "originalReason9043", "quality9043", "verdict9075", "pathKind9050", "labelRecipeOrigin9043", "modelEpoch")
    private val nestedFields = setOf("diag8891", "path9013", "flow8924", "precursor9049", "laneExit9077", "priceProof9043")

    /** Only selected market evidence. Credentials, URLs, arbitrary fields and oversized/deep strings are excluded. */
    fun research(raw: String, source: String, secrets: List<String>): JSONObject? {
        val input = try { JSONObject(raw) } catch (_: Exception) { return null }
        val mint = input.optString("mint")
        if (mint.isBlank() || mint.length > 256 || input.optLong("t") <= 0) return null
        val row = JSONObject().put("kind", "later_labeled_observation").put("source", source)
            .put("labelIsExecutedProfit", false)
        for (key in scalarFields) if (input.has(key)) scalar(input.opt(key), secrets)?.let { row.put(key, it) }
        for (key in nestedFields) input.optJSONObject(key)?.let { row.put(key, safeObject(it, secrets, 0)) }
        return row
    }

    private fun scalar(value: Any?, secrets: List<String>): Any? = when (value) {
        null, JSONObject.NULL -> JSONObject.NULL
        is Boolean -> value
        is Number -> value.takeIf { it.toDouble().isFinite() } ?: JSONObject.NULL
        is String -> if (value.length <= 2048) redact(value, secrets) else null
        else -> null
    }

    private fun safeObject(input: JSONObject, secrets: List<String>, depth: Int): JSONObject {
        val out = JSONObject()
        val keys = input.keys().asSequence().take(64)
        for (key in keys) {
            if (key.length > 64 || sensitiveName.matches(key)) continue
            val value = input.opt(key)
            when {
                value is JSONObject && depth < 2 -> out.put(key, safeObject(value, secrets, depth + 1))
                value is JSONArray -> { /* Long paths/vectors stay in the full manual export. */ }
                else -> scalar(value, secrets)?.let { out.put(key, it) }
            }
        }
        return out
    }
}
