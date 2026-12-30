package com.lifecyclebot.engine.sell

import com.lifecyclebot.network.JupiterApi
import java.util.concurrent.CancellationException

/** Only the unsigned Jupiter builder can yield to the existing serial rescue. Never classify a send by its message. */
internal object ProtectiveBuildRetry9886 {
    fun canRotate(reason: String, attempt: Int, directAlreadyTried: Boolean, error: Exception): Boolean {
        if (attempt != 1 || directAlreadyTried || !ProtectiveExitClass7807.isEmergency(reason)) return false
        if (Thread.currentThread().isInterrupted || error is CancellationException || error is InterruptedException ||
            error.cause is CancellationException || error.cause is InterruptedException) return false
        val message = error.message ?: return false
        if (!JupiterApi.isTransientPostFailure8089(message)) return false
        // OkHttp cancellation can arrive as an IOException translated into a Jupiter POST network error.
        if (message.contains("cancel", true) || message.contains("interrupt", true) ||
            message.contains("slippage", true) || message.contains("quote", true)) return false
        return message.startsWith("Jupiter POST timeout") || message.startsWith("Jupiter POST network error:") ||
            message == "Cannot resolve Jupiter host" || message == "Empty Jupiter POST response" ||
            message.substringBefore(':') in transportCodes
    }

    /** A null result is permission to try the next builder under the existing lease. */
    fun signatureBeforeRescue(ledger: String?, verifier: String?, current: () -> Boolean): String? {
        val signed = ledger ?: verifier
        if (signed != null) {
            check(signed.isNotBlank()) { "SELL_SIGNATURE_PROOF_PENDING_9886" }
            return signed
        }
        check(!Thread.currentThread().isInterrupted && current()) { "SELL_ATTEMPT_CHANGED_9886" }
        return null
    }

    private val transportCodes = setOf("Jupiter POST 429", "Jupiter POST 500", "Jupiter POST 502",
        "Jupiter POST 503", "Jupiter POST 504")
}
