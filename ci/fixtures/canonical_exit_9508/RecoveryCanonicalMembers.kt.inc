    var promotionHook9508: ((String) -> MutateResult)? = null
    fun quarantinedLivePositions7454(mint: String) = rows.filter {
        it.mint == mint && it.mode.equals("live", true) && it.lifecycle == Lifecycle.QUARANTINED
    }
    fun recoverQuarantinedLivePosition7454(positionId: String, actualQtyRaw: BigInteger,
        actualEntryCostSol: Double, tokenDecimals: Int, quantityScale: Int, actualEntryPriceUsd: Double,
        actualEntryPriceSource: String, recoveredLane: String, recoveredAssetClass: AssetClass,
        actualEntryPoolAddress: String, actualEntryDex: String): MutateResult {
        RecoveryProbe.quarantines.add(positionId)
        return RecoveryProbe.quarantineResult
    }
    fun openPosition(idempotencyKey: String, positionId: String, mint: String, symbol: String, lane: String,
        runId: String, entryCostSol: Double, openedQtyRaw: BigInteger, tokenDecimals: Int, feesSol: Double,
        paperMode: Boolean, entryPriceUsd: Double, entryPriceSource: String, entryPoolAddress: String,
        entryDex: String, quantityScale: Int, candidateVersion7863: Long): MutateResult {
        RecoveryProbe.opened.add(positionId)
        return RecoveryProbe.openResult
    }
