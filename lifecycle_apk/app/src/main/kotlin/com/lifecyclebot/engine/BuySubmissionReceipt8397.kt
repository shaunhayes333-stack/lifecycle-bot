package com.lifecyclebot.engine

import com.lifecyclebot.network.SolanaWallet

/**
 * Submission accounting for one sealed entry attempt, independent of position liability.
 * A proven on-chain failure or expiry still used the attempt. It must not be adopted as a
 * pending fill. A duplicate-order exception names an older attempt and contributes nothing.
 * Several safe route fallbacks remain one entry attempt and are charged once.
 */
internal class BuySubmissionReceipt8397(val attemptId: String) {
    private var reservation9527: com.lifecyclebot.engine.truth.LiveEntryReservation9527? = null

    internal fun bindReservation9527(reservation: com.lifecyclebot.engine.truth.LiveEntryReservation9527) {
        check(reservation.owner.attemptId == attemptId && reservation9527 == null)
        reservation9527 = reservation
    }
    @Volatile var signature: String? = null
        private set

    @Synchronized private fun record(signature: String?) {
        if (!signature.isNullOrBlank()) {
            reservation9527?.noteSubmitted9527()
            if (this.signature == null) this.signature = signature
        }
    }

    /** V5.0.9700 — the attempt is still charged for the signature; its reservation learns that it is confirmed dead. */
    @Synchronized private fun recordFailedOnChain9700(signature: String) {
        reservation9527?.noteFailedOnChain9700(signature)
        if (this.signature == null && signature.isNotBlank()) this.signature = signature
    }

    companion object {
        internal fun submittedSignature8397(error: Throwable): String? = when (error) {
            is SolanaWallet.SentButUnconfirmed7733 -> error.signature
            is SolanaWallet.OnChainFailed8085 -> error.signature
            is SolanaWallet.TxExpiredProven8085 -> error.signature
            else -> null // includes DuplicateOrderPrevented8085 and a definite provider rejection
        }

        /** The actual send boundary. Preserve the original return/throw for route and liability policy. */
        fun <T : String?> observe8397(receipt: BuySubmissionReceipt8397?, send: () -> T): T {
            receipt?.reservation9527?.beforeSigning9527(receipt.attemptId)
            return observeRoute9527(receipt, send)
        }

        /** A multi-transaction route observes outcomes here; its per-transaction observer owns signing. */
        fun <T : String?> observeRoute9527(receipt: BuySubmissionReceipt8397?, send: () -> T): T = try {
            send().also { receipt?.record(it) }
        } catch (error: Throwable) {
            if (error is SolanaWallet.OnChainFailed8085) receipt?.recordFailedOnChain9700(error.signature)
            else receipt?.record(submittedSignature8397(error))
            throw error
        }
    }
}
