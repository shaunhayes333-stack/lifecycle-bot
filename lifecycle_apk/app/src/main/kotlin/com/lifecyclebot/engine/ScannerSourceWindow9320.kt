package com.lifecyclebot.engine

import kotlinx.coroutines.withTimeoutOrNull

/** Only this source's own elapsed budget is a source timeout. Parent/batch cancellation propagates. */
internal object ScannerSourceWindow9320 {
    suspend fun completed(timeoutMs: Long, block: suspend () -> Unit): Boolean =
        withTimeoutOrNull(timeoutMs) { block(); true } == true
}
