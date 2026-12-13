package com.lifecyclebot.engine.truth

/** Private timing evidence. Durations for a single confirmed signature telescope to the full wait.
 * A repeated submission on the same call stays inside callToSignedSend, never in chain time.
 */
internal object SellTiming9497 {
    data class Span(val toCall: Long, val retry: Long, val callToSignedSend: Long, val chain: Long) {
        val total get() = toCall + retry + callToSignedSend + chain
        fun line() = "toCallMs=$toCall retryMs=$retry callToSignedSendMs=$callToSignedSend chainMs=$chain totalMs=$total"
    }

    fun from(observed: Boolean?, trigger: Long, first: Long, successful: Long, sent: Long, confirmed: Long): Span? {
        if (observed != true || trigger <= 0L || trigger > first || first > successful ||
            successful > sent || sent > confirmed) return null
        return Span(first - trigger, successful - first, sent - successful, confirmed - sent)
    }

    fun summary(rows: List<Span>, fallback: Int, legacy: Int, incomplete: Int): String {
        val covered = rows.count { it.total <= 5_000L }
        fun p90(field: (Span) -> Long): String = if (rows.isEmpty()) "-" else
            rows.map(field).sorted()[kotlin.math.ceil((rows.size - 1) * 0.9).toInt()].toString()
        return "sellTiming9497{exact=${rows.size} within5s=$covered callFallback=$fallback legacyTriggerUnknown=$legacy " +
            "incompleteOrInvalid=$incomplete p90Ms[toCall=${p90 { it.toCall }} retry=${p90 { it.retry }} " +
            "callToSignedSend=${p90 { it.callToSignedSend }} chain=${p90 { it.chain }} total=${p90 { it.total }}]}"
    }
}
