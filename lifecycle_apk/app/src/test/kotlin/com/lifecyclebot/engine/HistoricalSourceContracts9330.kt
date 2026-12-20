package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * Composition checks retained by the original historical methods. These inspect bounded production owners;
 * they do not execute Android or stand in for the separate actual-owner learned-door and loading tests.
 * Ignore formatting and comments, but require the current identity, guard and ordering together.
 */
internal object HistoricalSourceContracts9330 {
    private fun code(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("//", i) -> {
                    i = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                }
                text.startsWith("/*", i) -> {
                    var depth = 1; i += 2
                    while (i < text.length && depth > 0) {
                        when {
                            text.startsWith("/*", i) -> { depth++; i += 2 }
                            text.startsWith("*/", i) -> { depth--; i += 2 }
                            else -> i++
                        }
                    }
                }
                text.startsWith("\"\"\"", i) -> {
                    val end = text.indexOf("\"\"\"", i + 3).let { if (it < 0) text.length else it + 3 }
                    out.append(text, i, end); i = end
                }
                text[i] == '"' || text[i] == '\'' -> {
                    val quote = text[i]; out.append(text[i++])
                    while (i < text.length) {
                        val ch = text[i++]; out.append(ch)
                        if (ch == '\\' && i < text.length) out.append(text[i++])
                        else if (ch == quote) break
                    }
                }
                else -> out.append(text[i++])
            }
        }
        return out.toString().replace(Regex("\\s+"), "")
    }

    private fun section(text: String, start: String, end: String): String {
        val body = code(text)
        val a = body.indexOf(code(start)); val b = body.indexOf(code(end), (a + 1).coerceAtLeast(0))
        assertTrue("missing or reversed owner boundary: $start / $end", a >= 0 && b > a)
        return body.substring(a, b)
    }

    private fun has(body: String, expression: String) =
        assertTrue("missing composition: $expression", body.contains(code(expression)))

    private fun before(body: String, first: String, second: String) {
        val a = body.indexOf(code(first)); val b = body.indexOf(code(second))
        assertTrue("required order: $first before $second", a >= 0 && b > a)
    }

    fun milestoneIntake(bot: String) {
        val p = section(bot, "private fun promoteHotLaunchNow7921(", "private fun catastrophicConfirmed7927(")
        before(p, "admitProtectedMemeIntake(", "fastLaneEvaluate7277(mint, cfg, source8945,")
        has(p, "source = source8945, marketCapUsd = capUsd8165,")
        has(p, "expectedRuntimeGeneration = streamGeneration,")
        has(p, "fastLaneEvaluate7277(mint, cfg, source8945, onceKey = onceKey8945, heardNudge9321 = heardNudge9321, curveAnswer9327 = curveAnswer9327)")
        before(p, "fastLaneEvaluate7277(mint, cfg, source8945,", "handedToFastLane9321 = true")
        before(p, "handedToFastLane9321 = true", "finally {")
        has(p, "finally { if (!handedToFastLane9321) { heardNudge9321?.finish9321(false); curveAnswer9327?.finish(false) } }")
        val dispatch = p.indexOf(code("fastLaneEvaluate7277(mint, cfg, source8945,"))
        val admission = p.indexOf(code("admitProtectedMemeIntake("))
        val between = p.substring(admission, dispatch)
        has(between, "if (!status.tokens.containsKey(mint)) {")
        has(between, "return")
        has(between, "if (!currentRunner9311()) return")
    }

    fun provenCellTactic(gate: String) {
        val p = section(gate, "if (proven8059 == null && !admittedJudged8201 && !cellOrKindProven8094(ts, l8059, nowMs))", "if (candidateSpecificAdmission8136) try { PipelineHealthCollector.labelInc(\"LIVE_CANDIDATE_ADMISSION_CLEARED_PROVEN_ONLY_8161_")
        has(p, "TacticSwitcher.losingTacticFor8094(ts, l8059, setup8083)")
        has(p, "val binding = bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, t) ?: return@let")
        before(p, "bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, t)", "recordAssessment8083(ts, l8059, setup8083, Verdict8083.REFUSE, binding, 1.0, nowMs)")
        has(p, "observeTail7996(ts, lane, binding, nowMs); return binding")
    }

    fun admissionContinuity(gate: String) {
        val p = section(gate, "private fun liveRefusalCore7970(", "private fun provenNegativeRefusal8136(")
        before(p, "val binding9325 = bindingReason9325(ts, l, prior, nowMs, boundSetup, paper, cohort9325) ?: continue", "if (stagePriorAlreadyResolved(admission, l, prior))")
        has(p, "if (!paper && PerCoinTruth9256.certified9325(binding9325, ts.mint, l, nowMs, boundSetup, \"LIVE\")) return binding9325")
        before(p, "return binding9325", "if (candidateSpecificAdmission8136 && !provenNegativeRefusal8136(prior) && !prior.contains(\"COST\", true))")
        has(p, "val v = verdictFor(ts, l, nowMs, boundSetup, if (paper) \"PAPER\" else \"LIVE\")")
        has(p, "val verdictCertified9325 = !paper && PerCoinTruth9256.certified9325(v.why, ts.mint, l, nowMs, boundSetup, \"LIVE\")")
        has(p, "if (candidateSpecificAdmission8136 && !v.allow && !verdictCertified9325 && !provenNegativeRefusal8136(v.why))")
        has(p, "if (!verdictCertified9325 && com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, v.why)) return null")
    }

    fun executableProof(gate: String) {
        val watch = section(gate, "private fun watchFirst7994(", "private val planSkips7995")
        has(watch, "val watchMean8290 = if (st == null) Double.NaN else st.meanNet60Pct - LiveAdmissionProof8290.laneExtra8290(lane, nowMs)")
        has(watch, "val watchEarns9326 = st != null && !st.outlierSuspect8185 && cellEarnsLive7994(st.n60, watchMean8290)")
        has(watch, "if (watchEarns9326 && st != null) {")
        before(watch, "val watchEarns9326 =", "if (watchEarns9326 && st != null)")
        val shape = section(gate, "val shape = try { TradeShapeLearner7883.bindingRefusal9325(ts, l, nowMs, boundSetup,", "val v = verdictFor(ts, l, nowMs, boundSetup,")
        has(shape, "val shapeCertified9325 = !paper && PerCoinTruth9256.certified9325(shape, ts.mint, l, nowMs, boundSetup, \"LIVE\")")
        has(shape, "if (shape != null && !shapeCertified9325 && com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, shape)) return null")
        has(shape, "val shapeYields8298 = !shapeCertified9325 && candidateSpecificAdmission8136 && RegressionRestore8298.specificStandDownEarned8298(l, nowMs)")
        has(shape, "if (shape != null && shapeYields8298)")
        has(shape, "else if (shape != null)")
        before(shape, "LIVE_EDGE_SHAPE_BINDS_OVER_ADMISSION_8290", "return \"EDGE_7877_$" + "shape\"")
    }

    fun paperWhatIf(admission: String) {
        val p = section(admission, "if (mode != \"LIVE\" && it.admitted && !FdgGate8365.shadowOnly8393()) try {", "if (mode == \"LIVE\" && candidate.marketCell8723 != null && !FdgGate8365.shadowOnly8393()) LpStateRecord8725.note8725")
        has(p, "candidateFor8136(ts, laneRaw, nowMs, sizeForQuote8223, liveOverride9018 = true)")
        has(p, ".copy(candidateVersion = version, live = true), cryptoNative8871, nowMs)")
        has(p, "val whatIf9018 = decide8136(live9018, recordDoor9256(live9018, nowMs))")
        before(p, "val whatIf9018 =", "PaperCorrespondence9018.noteAdmission9018(")
        has(p, "PaperCorrespondence9018.noteAdmission9018(ts.mint, candidate.lane, whatIf9018.admitted, whatIf9018.reason,")
        has(p, "AgeProof9001.ageOf9004(ts, nowMs), it.chosenSetup ?: candidate.selectedSetup, nowMs, version)")
        assertFalse("the hypothetical verdict must not overwrite the executable decision", p.contains("returnwhatIf9018") || p.contains("noteDecision8144("))
    }

    fun mindSnapshot(edge: String) {
        val snap = section(edge, "fun snapshot(ts: TokenState,", "fun plausible8617(")
        before(snap, "val ready9329 = ensureLoaded()", "val raw = rawOf(ts, laneRaw, costPct, nowMs, freeze = true)")
        has(snap, "predict8737(raw, x, ts.mint, ts, freezeAtMs = nowMs, ridgeReady9329 = ready9329)")
        has(snap, "Snap(raw, x, p, key, nowMs, ts.mint, admitted, PocketLedger8610.targetHorizon(raw.lane),")
        val predict = section(edge, "private fun predict8737(", "@Synchronized private fun predictLocked(")
        has(predict, "val ridge = if (ridgeReady9329) predictLocked(x, raw.lane) else Double.NaN to \"COLD\"")
        before(predict, "val ridge =", "Mind8746.freeze8746(mint, raw.lane, freezeAtMs, f)")
        before(predict, "Mind8746.freeze8746(mint, raw.lane, freezeAtMs, f)", "val mind = try { Mind8746.predict8746(f)")
        has(predict, "if (freezeAtMs != null) try { Mind8746.freeze8746(mint, raw.lane, freezeAtMs, f) }")
        has(predict, "mind != null -> mind to Mind8746.KEY_8746")
        has(code(edge), "Mind8746.learn8746(s.mint, s.raw.lane, s.atMs, y)")
    }

    private fun watch(gate: String) = section(gate, "private fun watchFirst7994(", "private val planSkips7995")

    fun strongWatch(gate: String) {
        val w = watch(gate)
        has(w, "if (paper9320 != true && !watchEarns9326 && why != \"WATCH_FIRST_7994_THIN_CELL\" && cohort9325 != null)")
        has(w, "PerCoinTruth9256.certified9325(qualified9326, ts.mint, l, nowMs, candidateAdmission?.chosenSetup, \"LIVE\")")
        before(w, "return qualified9326", "RunnerTicket8073.isTicket8073(")
        before(w, "return qualified9326", "Cortex7885.overrulesEdgeRefusal(ts, l, why)")
        val soft = w.substring(w.indexOf(code("if (try { com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, why)")))
        has(soft, "cortexCleared8016.incrementAndGet(); cleared7994.incrementAndGet(); notePositive7975(ts.mint, nowMs) return null")
        before(soft, "return null", "val binding = bindingReason9325(")
        before(soft, "val binding = bindingReason9325(", "watched7994.incrementAndGet()")
        before(soft, "watched7994.incrementAndGet()", "return binding")
    }

    fun perCoinWiring(admission: String, authority: String) {
        val p = section(admission, "internal fun recordDoor9256(", "internal fun nativeRecordFacts9302(")
        has(p, "val setup = c.selectedSetup ?: c.nativeSetup8213 ?: \"UNKNOWN\"")
        has(p, "val mode = if (c.live) \"LIVE\" else \"PAPER\"")
        has(p, "val certified = PerCoinTruth9256.certified9325(d, c.mint, c.lane, atMs, setup, mode)")
        has(p, "nativeRecordWitness9302(c, atMs)")
        has(p, "val protected = verifiedRecordDoor8650(d) && PerCoinTruth9256.binds9256(d, c.mint, c.lane, atMs, setup, mode)")
        has(p, "protected && (certified || !ownNative)")
        has(code(admission), "decide8136(candidate, recordDoor9256(candidate, nowMs)),")
        val falling = section(admission, "if (FallingHourCohort8418.provenLosing8418(proof8418)", "if (grossFromModel8868) {")
        has(falling, "doorBinds8393(FALLING_HOUR_PROVEN_LOSING_8418)")
        before(falling, "doorBinds8393(FALLING_HOUR_PROVEN_LOSING_8418)", "return done(Terminal8136.REFUSE, FALLING_HOUR_PROVEN_LOSING_8418, true, chosen)")
        val role = section(authority, "fun rolePerCoin9225(", "const val ROLE_NOT_STRONG_9225")
        has(role, "val certified = PerCoinTruth9256.certified9325(restored, c.mint, c.lane, nowMs9325, d.chosenSetup ?: c.nativeSetup8213 ?: \"UNKNOWN\", \"LIVE\")")
        before(role, "if (certified && was != null) return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE,", "if (!averageCarriedWithoutRank9225(d.trace)) return d")
        has(role, "if (!certified && PerCoinTruth9256.asideAt9256(ROLE_NOT_STRONG_9225, c.mint, c.lane, nowMs9325, setup = d.chosenSetup ?: c.nativeSetup8213, mode = \"LIVE\"))")
        val high = section(authority, "if (highRefusal8582 != null) {", "return if (qualified) resolved.copy(laneQualified8577 = true) else resolved")
        has(high, "val certifiedHigh = PerCoinTruth9256.certified9325(highRefusal8582, c.mint, c.lane, nowMs9325, resolved.chosenSetup ?: c.nativeSetup8213 ?: \"UNKNOWN\", \"LIVE\")")
        has(high, "if (!certifiedHigh && entryStateAdvisory9043(highRefusal8582, d))")
        has(high, "if (!certifiedHigh && entryRecordAdvisory9302(c, resolved, highRefusal8582, true)")
        before(high, "PerCoinTruth9256.asideAt9256(highRefusal8582, c.mint, c.lane, nowMs9325, setup = resolved.chosenSetup ?: c.nativeSetup8213 ?: \"UNKNOWN\", mode = \"LIVE\")", "return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = highRefusal8582,")
    }

    fun thinWatch(gate: String) {
        val w = watch(gate)
        before(w, "bandNegative -> \"WATCH_FIRST_8019_BAND_NEGATIVE\"", "specificRelease8153(ts, l, why, nowMs, candidateVersion, candidateAdmission)")
        before(w, "return qualified9326", "specificRelease8153(ts, l, why, nowMs, candidateVersion, candidateAdmission)")
        val tail = w.substring(w.indexOf(code("specificRelease8153(ts, l, why, nowMs, candidateVersion, candidateAdmission)")))
        before(tail, "return null", "val binding = bindingReason9325(")
        before(tail, "val binding = bindingReason9325(", "watched7994.incrementAndGet()")
        has(w, "if (why == \"WATCH_FIRST_7994_THIN_CELL\") {")
        has(w, "if (paper9320 == true) notePositive7975(ts.mint, nowMs) return null")
        has(code(gate), "LanePlaybook7907.selectedLosing8153(ts, lane, nowMs)")
    }

    fun roleRankOrder(admission: String) {
        val a = code(admission)
        before(a, ".let { PerTokenRank9144.gate9144(ts, candidate, it, nowMs) }", ".let { LaneAuthority8577.rolePerCoin9225(candidate, it, nowMs) }")
        before(a, ".let { LaneAuthority8577.rolePerCoin9225(candidate, it, nowMs) }", ".let { MicroCapHolders9138.gate9138(ts, candidate, it, nowMs) }")
        has(a, "nowMs9325 = nowMs)")
    }
}
