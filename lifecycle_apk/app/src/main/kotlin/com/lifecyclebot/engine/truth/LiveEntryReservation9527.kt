package com.lifecyclebot.engine.truth

/**
 * The exact unsigned invocation that created a canonical pending lot. This is
 * process-local proof: a restored/legacy row has no such proof and cannot be
 * retired through this contract. It does not own a ticket, cash or a fill.
 */
class LiveEntryReservation9527 internal constructor(
    val owner: Owner,
    internal val reservedPosition: CanonicalPositionAuthority6441.Position,
) {
    /** Captured atomically by the mirror; a later owner completion cannot change this decision. */
    sealed class Admission {
        data class Reserved(val reservation: LiveEntryReservation9527) : Admission()
        object InFlight : Admission()
        object Unavailable : Admission()
    }

    data class Owner(val attemptId: String, val mint: String, val mode: String,
                     val lane: String, val candidateVersion: Long) {
        internal fun valid(): Boolean = attemptId.isNotBlank() && mint.isNotBlank() &&
            mode == "live" && lane.isNotBlank() && candidateVersion > 0L

        internal fun matches(position: CanonicalPositionAuthority6441.Position): Boolean = valid() &&
            position.mint == mint && position.mode == mode && position.lane == lane
    }

    val positionId: String get() = reservedPosition.positionId
    private var signingBoundaryEntered = false
    private var invocationFinished = false

    /** Called before the wallet/signing callback, not after a signature returns. */
    @Synchronized internal fun beforeSigning9527(attemptId: String) {
        check(owner.attemptId == attemptId && !invocationFinished) { "LIVE_ENTRY_RESERVATION_ENDED_9527" }
        if (!CanonicalPositionAuthority6441.signingOwnerCurrent9527(this))
            throw LaunchSniper8748.DispatchRefused9043("LIVE_ENTRY_RESERVATION_CHANGED_9527")
        signingBoundaryEntered = true
    }

    @Synchronized internal fun noteSubmitted9527() { signingBoundaryEntered = true }

    /** Serializes the no-send proof against a concurrent signing callback. */
    @Synchronized internal fun finishUnsent9527(retire: () -> Boolean): Boolean {
        if (invocationFinished) return false
        invocationFinished = true
        if (signingBoundaryEntered) return false
        return retire()
    }
}
