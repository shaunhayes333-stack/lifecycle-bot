package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Actual dispatch scope, separate from the possibly older configuration that wired the listener. */
internal data class HeardNudgeDispatch9321(
    val claim: HeardClock9075.Nudge9321,
    val generation: Long,
    val paper: Boolean,
) {
    fun current9321(): Boolean = claim.current9321()
    fun finish9321(completedPass: Boolean) = claim.finish9321(completedPass)
}

/** Existing fast-lane deduplication, with release even when a launched body never starts. */
internal class FastLaneClaims9321 {
    companion object {
        /** Heard claims end at an actual decision or their original deadline, never a generic cooldown. */
        internal fun cooldownAfterPass9508(replay: Boolean, heardNudge: Boolean): Boolean = !replay && !heardNudge
    }

    class Claim internal constructor(internal val key: String) {
        @Volatile private var started = false
        fun started9645() { started = true }
        internal fun didStart9645() = started
        private val completed = AtomicBoolean(false)
        fun completedPass9321() { completed.set(true) }
        internal fun didComplete9321(): Boolean = completed.get()
    }

    private val active = ConcurrentHashMap<String, Claim>()

    fun launch(scope: CoroutineScope, context: CoroutineContext, key: String,
               cooldownAfterPass: Boolean, onFinished: (Boolean) -> Unit = {},
               onNotStarted9645: (() -> Unit)? = null,
               block: suspend Claim.() -> Unit): Boolean {
        val claim = Claim(key)
        if (active.putIfAbsent(key, claim) != null) return false
        val job = try { scope.launch(context) { claim.block() } } catch (t: Throwable) {
            active.remove(key, claim)
            onNotStarted9645?.invoke()
            throw t
        }
        // A coroutine finally cannot run if cancellation wins before entry. Completion always does.
        job.invokeOnCompletion {
            val completed = claim.didComplete9321()
            if (completed && cooldownAfterPass) {
                try {
                    val cleanup = scope.launch(context) { delay(60_000L) }
                    cleanup.invokeOnCompletion { active.remove(key, claim) }
                } catch (_: Throwable) { active.remove(key, claim) }
            } else active.remove(key, claim)
            if (!completed && !claim.didStart9645()) onNotStarted9645?.invoke()
            onFinished(completed)
        }
        return true
    }

    internal fun size9321(): Int = active.size
}
