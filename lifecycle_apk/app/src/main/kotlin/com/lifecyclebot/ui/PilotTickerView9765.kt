package com.lifecyclebot.ui

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet

/**
 * V5.0.9765 — the pilot log's one-line scrolling bar, on the app's shared decoration clock. Android's own marquee redraws at the
 * screen's full rate for as long as it is visible, and this bar sits at the top of the main screen: the 5.0.9756 phone spent 231 s of
 * processor time drawing in eight minutes. Same text, colour and place; it moves ten times a second and only while it is on screen.
 */
@android.annotation.SuppressLint("AppCompatCustomView")
class PilotTickerView9765 @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    android.widget.TextView(context, attrs) {

    private var shown = ""
    private var textWide = 0f
    private var offset = 0f
    private val stepPx = STEP_DP * resources.displayMetrics.density
    private val loop: AateLoopAnim7027? = AateLoopAnim7027(host = this, durationMs = 1_000L) { offset = next9765(offset, stepPx, textWide, room()) }

    init { remeasure() }

    private fun room(): Float = (width - paddingLeft - paddingRight).toFloat()

    // Called by the parent constructor too, before the fields above exist.
    override fun onTextChanged(text: CharSequence?, start: Int, before: Int, after: Int) {
        super.onTextChanged(text, start, before, after)
        if (loop != null) remeasure()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); remeasure() }

    private fun remeasure() {
        shown = text?.toString().orEmpty()
        textWide = paint.measureText(shown)
        val scrolls = width > 0 && textWide > room()
        if (!scrolls) offset = 0f
        loop?.request(scrolls)
    }

    override fun onDraw(canvas: Canvas) {
        if (shown.isEmpty()) return
        paint.color = currentTextColor
        val save = canvas.save()
        canvas.clipRect(paddingLeft, 0, width - paddingRight, height)
        canvas.drawText(shown, paddingLeft - offset, baseline.toFloat(), paint)
        canvas.restoreToCount(save)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); loop?.sync() }
    override fun onDetachedFromWindow() { loop?.release(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); loop?.sync() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); loop?.sync() }

    companion object {
        /** Android's marquee speed, 30 dp a second, in the clock's ten steps. */
        internal const val STEP_DP = 3f

        /** Pure: the next offset; once the last letter has left on the left, the text comes in again from the right edge. */
        internal fun next9765(offset: Float, step: Float, textWide: Float, room: Float): Float =
            if (offset + step > textWide) -room else offset + step
    }
}
