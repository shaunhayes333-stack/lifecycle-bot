package com.lifecyclebot.engine.truth

/**
 * V5.0.9336 — each named desk's own trade-1 target and stop (percent, both positive), as its trader declares them
 * (DESK_TARGET_PCT_9336 / DESK_STOP_PCT_9336 on each trader). Held here as plain numbers so FieldManual7715.mandateFor stays
 * pure (the Cortex JVM harness compiles it without the Android traders); Aate9336LaneDesignTest pins every pair to its trader,
 * so a trader that changes its contract fails the build until this row follows.
 */
object DeskMandate9336 {
    const val SHITCOIN_TARGET = 25.0; const val SHITCOIN_STOP = 10.0
    const val SNIPER_TARGET = 50.0; const val SNIPER_STOP = 12.0
    const val MANIPULATED_TARGET = 20.0; const val MANIPULATED_STOP = 11.0
    const val EXPRESS_TARGET = 30.0; const val EXPRESS_STOP = 8.0
    const val DIP_TARGET = 20.0; const val DIP_STOP = 12.0
    const val QUALITY_TARGET = 25.0; const val QUALITY_STOP = 8.0
    const val BLUECHIP_TARGET = 25.0; const val BLUECHIP_STOP = 8.0
    const val CASH_TARGET = 15.0; const val CASH_STOP = 8.0
}
