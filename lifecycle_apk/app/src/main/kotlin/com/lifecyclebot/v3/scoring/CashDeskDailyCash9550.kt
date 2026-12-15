package com.lifecyclebot.v3.scoring

import kotlin.math.roundToLong

/** Exact desk P&L; legacy state is a coarse opening balance, not recovered historical precision. */
internal object CashDeskDailyCash9550 {
    private const val LAMPORTS_PER_SOL = 1_000_000_000.0
    private const val LAMPORTS_PER_LEGACY_UNIT = 10_000_000L

    fun exactOrLegacy(exact: Long?, legacy: Long): Long = exact ?: run {
        legacy.coerceIn(Long.MIN_VALUE / LAMPORTS_PER_LEGACY_UNIT,
            Long.MAX_VALUE / LAMPORTS_PER_LEGACY_UNIT) * LAMPORTS_PER_LEGACY_UNIT
    }

    fun lamports(sol: Double): Long = if (sol.isFinite()) (sol * LAMPORTS_PER_SOL).roundToLong() else 0L
    fun sol(lamports: Long): Double = lamports / LAMPORTS_PER_SOL

    fun compoundable(legacy: Double, observed: Double): Double = minOf(legacy, observed).coerceAtLeast(0.0)

    /** Keep prior profitable regimes; exact loss evidence can only increase protection. */
    fun guardedMode(legacy: Double, observed: Double, maxLossSol: Double): CashGenerationAI.TreasuryMode = when {
        minOf(legacy, observed) <= -maxLossSol -> CashGenerationAI.TreasuryMode.PAUSED
        minOf(legacy, observed) < 0.0 -> CashGenerationAI.TreasuryMode.DEFENSIVE
        legacy > 0.5 -> CashGenerationAI.TreasuryMode.CRUISE
        else -> CashGenerationAI.TreasuryMode.HUNT
    }
}
