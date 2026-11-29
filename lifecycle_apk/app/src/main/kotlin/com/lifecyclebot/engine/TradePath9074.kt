package com.lifecyclebot.engine

/**
 * V5.0.9074 §THE_TRADE_PATH_FIRST — owner, 29 Nov 15:10: "the reports obviously need cleaning up so they actually become
 * diagnostically additive and help the tools actually fix things".
 *
 * The 15:03 report (5.0.9073) is 3,367 lines in 240 sections. What stopped every live buy that run was in three of them, far
 * apart: the evidence funnel (512 evidence coins, 138 admitted, 1 bought), the door's unread proofs (RugCheck 4,478, LP
 * ownership 4,455) and RugCheck's own line (0 reports, against 2,565 the run before). This section prints those together,
 * before anything else, in five short lines: the live buy path from evidence coin to bought, the commonest stops on it, the
 * proof the buy door is waiting on, what RugCheck answered, and each learned model's state. Its faults join the brief's
 * ranked fixes. It reads existing counters only; it decides nothing.
 */
object TradePath9074 {
    internal val ORDER_9074 = listOf("COINS", "ADMIT", "FDG_ALLOW", "TICKET", "EXEC", "CLOSE")
    private val LABEL_9074 = mapOf("COINS" to "evidence coins", "ADMIT" to "admitted", "FDG_ALLOW" to "final gate allowed",
        "TICKET" to "ticket", "EXEC" to "bought", "CLOSE" to "closed")

    /** Pure: the path line from the summed funnel [steps]. */
    internal fun pathLine9074(steps: Map<String, Long>): String =
        ORDER_9074.joinToString(" -> ") { "${LABEL_9074[it]} ${steps[it] ?: 0L}" }

    /** Pure: the commonest [n] stops (refusals, data deferrals, final-gate blocks) of [why]. */
    internal fun stopsLine9074(why: List<Pair<String, Long>>, n: Int = 5): String =
        why.filter { (k, _) -> k.startsWith("REFUSE:") || k.startsWith("DEFER_DATA:") || k.startsWith("FDG_BLOCK:") }
            .take(n).joinToString(" · ") { (k, v) -> "$k=$v" }.ifBlank { "-" }

    /** Pure: admitted coins are not becoming buys (20+ admitted, none bought). */
    internal fun admittedNotBought9074(steps: Map<String, Long>): Boolean = (steps["ADMIT"] ?: 0L) >= 20L && (steps["EXEC"] ?: 0L) == 0L

    fun block9074(fixes: MutableList<DiagnosisBrief8438.Fix8438>, nowMs: Long = System.currentTimeMillis()): String {
        val sb = StringBuilder(1024)
        val (steps, why) = try { DecisionEpisode8535.totals9074() } catch (_: Throwable) { emptyMap<String, Long>() to emptyList() }
        sb.append("  0 TRADE PATH ").append(pathLine9074(steps)).append("  (LIVE coins carrying market-cell evidence, each counted once per step)\n")
        sb.append("               stops: ").append(stopsLine9074(why)).append('\n')
        val proofs = try { PreTradeHardGate.pendingProofLine9010() } catch (_: Throwable) { "-" }
        sb.append("               buy door waits on: ").append(proofs).append('\n')
        val rc = try { RugcheckScore8399.outcomes9074() } catch (_: Throwable) { emptyMap() }
        sb.append("               rugcheck: ").append(try { RugcheckScore8399.callsLine9074(nowMs) } catch (_: Throwable) { "-" }).append('\n')
        val models = listOf(
            { com.lifecyclebot.engine.truth.LaunchAge9073.brief9074() },
            { com.lifecyclebot.engine.truth.CatchHead9069.brief9074() },
            { com.lifecyclebot.engine.truth.RunnerModel8861.brief9074() },
        ).joinToString(" · ") { f -> try { f() } catch (_: Throwable) { "-" } }
        sb.append("               models: ").append(models).append('\n')
        if (RugcheckScore8399.silent9074(rc)) fixes += DiagnosisBrief8438.Fix8438(9_500.0, "FAULT",
            "RugCheck is not answering (${rc.entries.sortedByDescending { it.value }.joinToString(",") { "${it.key}=${it.value}" }}): " +
                "it is a critical live proof, so every live buy waits on RUGCHECK_PENDING_OR_UNKNOWN until it expires -> the RugCheck API " +
                "(429 = rate limited: the back-off 9074 waits it out; AUTH = it now needs a key; TRANSPORT = the phone cannot reach it)")
        if (admittedNotBought9074(steps)) fixes += DiagnosisBrief8438.Fix8438(8_000.0, "FAULT",
            "${steps["ADMIT"]} evidence coins admitted, none bought: the commonest stops after admission are ${stopsLine9074(why.filter { it.first.startsWith("FDG_BLOCK:") }, 3)}")
        return sb.toString()
    }
}
