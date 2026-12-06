package com.lifecyclebot.engine.truth

/** A model that has no authority cannot become a prerequisite for the native strategy. */
object NativeRecordPolicy9302 {
    const val TRACE = "nativeRecord9302"

    /** The caller proves the exact mint's native signal, price, costs and critical inputs first. */
    fun allows(nativeFactsPass: Boolean, stackSupports: Boolean, modelRefuses: Boolean, entryWait: String?): Boolean =
        nativeFactsPass && stackSupports && !modelRefuses &&
            (entryWait.isNullOrBlank() || entryWait == "FLOW_UNOBSERVED" ||
                entryWait == "STAGE_UNRESOLVED" || entryWait == "NO_PHASE_TRIGGER")
}
