package com.lifecyclebot.engine

/**
 * V5.0.8535 §P2-03 — every published metric names its unit, cohort, source epoch, horizon, entry basis, cost model and
 * dedup key, so two lines with the same n and different means explain themselves (8529: MOONSHOT "forward n212 -65.9 %"
 * beside "lanes60 n212 -9.0 %": one a capped 5-minute spike-credited read, the other the 60-minute executable label).
 * Pure formatter; the surfaces that print the tagged lines are ForwardReturnLabeler7731 (lanes60), ToolkitSignalSheet
 * (native counters), Costs8369 (model vs mark) and OwnershipChain8364 (chain counts).
 */
object MetricTag8535 {

    data class Tag(val unit: String, val cohort: String, val epoch: String, val horizon: String, val basis: String, val cost: String, val dedup: String) {
        fun line(): String = "{unit=$unit cohort=$cohort epoch=$epoch horizon=$horizon basis=$basis cost=$cost dedup=$dedup}"
    }

    val LANES60_8535 = Tag("pct_net_return", "forward_labels_all_decisions", "label_epoch_8169", "60m", "executable_mark_at_decision", "labelCostPct8534", "mint|lane")
    val NATIVE_COUNTERS_8535 = Tag("count", "native_opinions_post_review", "runtime_generation", "per_call", "specialist_brain_final", "none", "call")
    val MODEL_VS_MARK_8535 = Tag("pct_of_ticket", "lane_live_round_trips", "session", "fill_to_exit", "model_default_ticket_vs_measured_median", "model=all_in;measured=realised", "trip")
    val CHAIN_8535 = Tag("count", "candidate_records_not_unique_tokens", "process", "record_lifetime", "overlapping_stage_membership", "none", "lane|mint|record_version")

    fun tagged(label: String, tag: Tag): String = "$label${tag.line()}"

    /** The three existing reset populations are independent; formatting never changes their counters. */
    internal fun pipelineScopes9320(reportResetMs: Long, fdgResetMs: Long, executionResetMs: Long,
                                    finalFdg: Boolean, observedPaperJournalRows: Boolean): String {
        fun epoch(name: String, at: Long) = if (at > 0L) "${name}_at_ms:$at" else "${name}_unavailable"
        val report = epoch("report_reset", reportResetMs)
        val fdg = epoch("mode_reset", fdgResetMs)
        val execution = epoch("execution_reset", executionResetMs)
        return buildString {
            appendLine("  COUNTER_SCOPES_9320 phases/unit=forensic_emissions epoch=$report dedup=none")
            appendLine("    FDG/unit=${if (finalFdg) "final_decision_emissions" else "legacy_gate_emissions"} epoch=${if (finalFdg) fdg else report} dedup=none; FDG_PER_MODE epoch=$fdg")
            appendLine("    EXEC_ATTEMPT_FAIL_PENDING/unit=callback_events epoch=$execution; LIVE_BUY_OK/unit=unique_position_id; LIVE_SELL_OK/unit=canonical_terminal_position epoch=$execution")
            appendLine("    PAPER_BUY_SELL_PARTIAL/unit=journal_callbacks epoch=$execution; PAPER_JOURNAL_ROWS/unit=${if (observedPaperJournalRows) "journal_callbacks" else "retained_recent_rows"} epoch=${if (observedPaperJournalRows) execution else "retained_window_not_session"}")
            appendLine("    native/unit=reviewed_opinion_calls epoch=runtime_generation; forward_labels=declared_label_epoch_and_horizon; no coin-to-decision-to-fill ratio is implied")
        }
    }
}
