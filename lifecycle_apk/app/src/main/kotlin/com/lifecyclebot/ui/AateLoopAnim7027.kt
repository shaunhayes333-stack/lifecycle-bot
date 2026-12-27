package com.lifecyclebot.ui

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewTreeObserver

/**
 * V5.0.7027 — §THE_DECORATION_STARVED_THE_TRADER.
 *
 * THIS IS A FIX FOR A REGRESSION I SHIPPED IN 5.0.7025.
 *
 * 7020 and 7025 added looping motion to the render-matching screens — the
 * ring gauge's orbit, the Markets ticker tape, the signal card's rotation
 * and its shine sweep. Every one of them was written as:
 *
 *     ValueAnimator.ofFloat(...).apply {
 *         repeatCount = ValueAnimator.INFINITE
 *         addUpdateListener { field = it.animatedValue as Float; invalidate() }
 *     }
 *
 * which is the textbook shape and is wrong here for two reasons.
 *
 * FIRST, IT NEVER STOPS. The animators are cancelled on detach, but a view
 * that is merely scrolled out of sight, or sitting on a screen the user has
 * navigated away from, or on a window that is no longer visible at all, is
 * still attached. `RingGaugeView7010.orbiting` also defaulted to TRUE, so
 * every ring in the app — and they are on almost every screen now — was
 * repainting whether or not its value had changed, forever.
 *
 * SECOND, IT REPAINTS AT 60Hz. A 6-second orbit and a 22-second tape do not
 * need 60 frames a second; at the sizes these views actually occupy, a third
 * of that is indistinguishable. Every one of those frames is a full
 * onDraw on the MAIN THREAD.
 *
 * The cost, measured on the operator's own device between the two builds:
 *
 *                      5.0.7024        5.0.7025
 *   max frame gap        725 ms      32,636 ms
 *   stall % of uptime      0.1%          16.5%
 *   EXEC invocations         17               0
 *   journal writes           10               0
 *
 * This is a trading bot. The main thread it shares with the UI is the one
 * the exit sweeps, the journal writer and the executor's callbacks land on,
 * so decoration that never yields is not a cosmetic defect — it is a
 * throughput defect, and it took the app from seventeen executions to zero.
 *
 * WHAT THIS CLASS ENFORCES. A looping animator owned by this helper:
 *
 *   • runs only while its host view is attached AND `isShown` — i.e. the
 *     view is visible, every ancestor is visible, and the window is
 *     visible. Backgrounded, navigated-away-from and scrolled-off views
 *     cost nothing;
 *   • moves on ONE clock shared by every loop in the app, ten ticks a second
 *     (V5.0.9765), so ten decorated views cost one redraw a tick, not ten;
 *   • is cancelled and released on detach rather than left holding the view.
 *
 * The throttle skips the `invalidate()`, not the animation clock, so the
 * value stays on schedule and the motion stays smooth; only the number of
 * draws changes.
 *
 * HOSTS MUST FORWARD FOUR CALLBACKS, or the visibility gate cannot see the
 * transitions it exists to catch:
 *
 *     override fun onAttachedToWindow()               { super...; loop.sync() }
 *     override fun onDetachedFromWindow()             { loop.release(); super... }
 *     override fun onWindowVisibilityChanged(v: Int)  { super...; loop.sync() }
 *     override fun onVisibilityAggregated(vis: Boolean) { super...; loop.sync() }
 */
class AateLoopAnim7027(
    private val host: View,
    private val durationMs: Long,
    private val from: Float = 0f,
    private val to: Float = 1f,
    private val reverse: Boolean = false,
    private val onFrame: (Float) -> Unit,
) {

    companion object {
        /** V5.0.9765 — ten shared ticks a second for every loop (was 15-20 for each, on its own phase). */
        const val FRAME_MS_SHARED = 100L

        /** Pure: the pass number and the 0..1 position after [elapsedMs] of a linear loop; every other pass runs back when [reverse]. */
        internal fun position9765(elapsedMs: Long, durationMs: Long, reverse: Boolean): Pair<Long, Float> {
            val d = durationMs.coerceAtLeast(1L); val e = elapsedMs.coerceAtLeast(0L)
            val turn = e / d; val at = (e % d).toFloat() / d
            return turn to (if (reverse && turn % 2L == 1L) 1f - at else at)
        }
    }

    private var startedAt = 0L   // 0 = not running
    private var pass = 0L
    /** What the OWNER wants. Visibility can still veto it. */
    private var wanted = false
    private val visibleBounds = android.graphics.Rect()
    private var observer: ViewTreeObserver? = null
    private val onScroll = ViewTreeObserver.OnScrollChangedListener { syncViewport() }
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { syncViewport() }
    private var repeatFn: (() -> Unit)? = null

    /** Called once per full pass. Used by the signal ticker to advance its index. */
    fun onRepeat(fn: () -> Unit): AateLoopAnim7027 {
        repeatFn = fn
        return this
    }

    /** True when the animator is currently running. */
    fun isRunning(): Boolean = startedAt != 0L

    /** Owner intent. Re-evaluates immediately against current visibility. */
    fun request(on: Boolean) {
        wanted = on
        sync()
    }

    /**
     * Re-evaluate whether the loop should be running. Cheap and idempotent —
     * hosts call it from every visibility callback.
     */
    fun sync() {
        if (!wanted || !host.isAttachedToWindow || host.windowVisibility != View.VISIBLE || !host.isShown) {
            release()
            return
        }
        if (observer !== host.viewTreeObserver) {
            release()
            observer = host.viewTreeObserver.also {
                it.addOnScrollChangedListener(onScroll)
                it.addOnGlobalLayoutListener(onLayout)
            }
        }
        syncViewport()
    }

    private fun syncViewport() {
        if (host.getLocalVisibleRect(visibleBounds) && ValueAnimator.areAnimatorsEnabled()) start() else stop()
    }

    /** Detach releases the clock and listeners. The same view can reattach without fresh data. */
    fun release() {
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnScrollChangedListener(onScroll)
            it.removeOnGlobalLayoutListener(onLayout)
        }
        observer = null
        stop()
    }

    private fun start() {
        if (startedAt != 0L) return
        startedAt = android.os.SystemClock.uptimeMillis()
        pass = 0L
        Clock9765.add(this)
    }

    private fun stop() {
        if (startedAt == 0L) return
        startedAt = 0L
        Clock9765.remove(this)
    }

    /** One frame of the shared clock: the value a linear, repeating animator would hold now, then one redraw. */
    private fun frame(now: Long) {
        if (startedAt == 0L) return
        val (turn, at) = position9765(now - startedAt, durationMs, reverse)
        val turned = turn != pass
        pass = turn
        if (turned) repeatFn?.invoke()
        if (startedAt == 0L) return
        onFrame(from + (to - from) * at)
        host.invalidate()
    }

    /**
     * V5.0.9765 §ONE_CLOCK_FOR_ALL_DECORATION. Each loop owned a ValueAnimator: limited to 15-20 redraws a second, but each on its own
     * phase, so a screen with ten dots, rings and lines was redrawn on nearly every display frame. Phone, 5.0.9756, 469 s: the render
     * thread used 231 s of processor time, more than any other thread family (workers 140 s, garbage collector 69 s). Every loop now moves on the
     * same tick, [FRAME_MS_SHARED] apart: however many are on screen, they cost one redraw a tick, and no display callback between.
     */
    private object Clock9765 : Runnable {
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        private val active = LinkedHashSet<AateLoopAnim7027>()
        fun add(a: AateLoopAnim7027) { if (active.add(a) && active.size == 1) next() }
        fun remove(a: AateLoopAnim7027) { active.remove(a); if (active.isEmpty()) main.removeCallbacks(this) }
        private fun next() {
            main.removeCallbacks(this)
            main.postAtTime(this, (android.os.SystemClock.uptimeMillis() / FRAME_MS_SHARED + 1L) * FRAME_MS_SHARED)
        }
        override fun run() {
            val now = android.os.SystemClock.uptimeMillis()
            for (a in active.toTypedArray()) a.frame(now)
            if (active.isNotEmpty()) next()
        }
    }
}
