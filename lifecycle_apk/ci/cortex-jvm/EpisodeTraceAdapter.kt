package com.lifecyclebot.engine.truth

/** Host-only shape of the episode receipt used to compile the real EpisodeReturns9496 model. */
object EpisodeTrace8395 {
    enum class Stage { FILL, DISPOSITION }
    enum class Basis { REALISED }

    data class Event(
        val stage: Stage,
        val verdict: String,
        val reason: String,
        val basis: Basis,
        val atMs: Long,
        val value: Double = Double.NaN,
        val lane: String = "",
        val materialAtMs: Long = 0L
    )

    class Episode(
        val key: String,
        val mode: String,
        val mint: String,
        val version: Long,
        val lane: String,
        val generation: Long,
        val electedAtMs: Long
    ) {
        val events = ArrayList<Event>()
        var positionId: String = ""
    }
}
