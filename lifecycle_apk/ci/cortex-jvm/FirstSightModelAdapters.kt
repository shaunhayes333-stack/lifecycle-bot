package com.lifecyclebot.data

/** DTO-only harness shape. No mark validation, trade permission or trading algorithm is replaced. */
class TokenState(val mint: String, val symbol: String) {
    var lastPrice: Double = 0.0
    var lastPriceUpdate: Long = 0L
    var lastPriceSource: String = ""
    var lastMcap: Double = 0.0
    var position: FirstSightPosition? = null
}

class FirstSightPosition(val isOpen: Boolean, val isPaperPosition: Boolean, val costSol: Double)

/** Only the fields consumed by the actual accounting-correction authority.
 * No accounting or grading behavior belongs in this DTO adapter. */
data class Trade(
    val side: String, val mode: String, val sol: Double, val price: Double,
    val reason: String = "", val pnlSol: Double = 0.0,
    val feeSol: Double = 0.0, val netPnlSol: Double = 0.0,
    val mint: String = "", val proofState: String = "", val positionId: String = "",
    val entryCostSol: Double = 0.0,
    val canonicalConsumedRaw: java.math.BigInteger = java.math.BigInteger.ZERO,
    val remainingRawQty: java.math.BigInteger = java.math.BigInteger.ZERO,
    val soldCostBasisSol: Double = 0.0, val grossProceedsSol: Double = 0.0,
    val economicEventId: String = "", val originalExitReason: String = ""
)
