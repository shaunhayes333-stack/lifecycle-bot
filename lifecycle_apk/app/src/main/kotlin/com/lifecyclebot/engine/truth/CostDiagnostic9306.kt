package com.lifecyclebot.engine.truth

/** One quote's already captured facts. Formatting is paid only when a consumer reads its diagnostic. */
internal class CostDiagnostic9306(render: () -> String) {
    private var renderOnce: (() -> String)? = render
    @Volatile private var rendered: String? = null

    fun text(): String {
        rendered?.let { return it }
        return synchronized(this) {
            rendered ?: checkNotNull(renderOnce).invoke().also {
                // A throwing formatter retains its producer; it cannot publish another quote or a false empty result.
                rendered = it
                renderOnce = null
            }
        }
    }

    override fun toString(): String = text()
}
