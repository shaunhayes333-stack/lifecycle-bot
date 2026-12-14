    @Synchronized
    private fun recoverLiveBuyCommit7807(
        mint: String,
        staleId: String,
        actualQtyRaw: BigInteger,
        actualCostSol: Double,
        actualFeesSol: Double,
        tokenDecimals: Int,
        quantityScale: Int,
        actualEntryPriceUsd: Double,
        actualEntryPriceSource: String,
        actualEntryPoolAddress: String,
        actualEntryDex: String,
        recoveryLane: String,
        recoverySymbol: String,
        originalResult: CanonicalPositionAuthority6441.MutateResult,
        candidateVersion7863: Long,
    ): Pair<CanonicalPositionAuthority6441.MutateResult, String> {
        val cm = canonicalMint(mint)
        val key = modeKey(cm, false)
        if (actualQtyRaw.signum() <= 0 || !actualCostSol.isFinite() || actualCostSol < 0.0) {
            return originalResult to staleId
        }
        val lane7807 = recoveryLane.trim().ifBlank {
            (try { LaneAttributionLedger6427.getEntryLane(staleId) } catch (_: Throwable) { null }).orEmpty()
        }.ifBlank { "LIVE_STANDARD" }
        fun note(path: String, id: String, r: CanonicalPositionAuthority6441.MutateResult) {
            try {
                PipelineHealthCollector.labelInc("LIVE_BUY_COMMIT_RECOVERY_${path}_${r.name}_7807".take(80))
                ForensicLogger.lifecycle(
                    "LIVE_BUY_COMMIT_RECOVERY_7807",
                    "mint=${cm.take(10)} path=$path staleId=${staleId.take(28)} committedId=${id.take(28)} " +
                        "original=${originalResult.name} result=${r.name} qtyRaw=$actualQtyRaw cost=$actualCostSol lane=$lane7807",
                )
            } catch (_: Throwable) {}
        }
        // (1) live pending reservation under a different id.
        val pending7807 = try {
            CanonicalPositionAuthority6441.pendingEntryPositions6461().firstOrNull {
                it.mode.equals("live", true) && it.mint == cm && it.positionId != staleId
            }
        } catch (_: Throwable) { null }
        if (pending7807 != null) {
            val r = CanonicalPositionAuthority6441.promotePendingToOpen(
                positionId = pending7807.positionId, actualQtyRaw = actualQtyRaw,
                actualEntryCostSol = actualCostSol, actualFeesSol = actualFeesSol,
                tokenDecimals = tokenDecimals, paperMode = false, quantityScale = quantityScale,
                actualEntryPriceUsd = actualEntryPriceUsd, actualEntryPriceSource = actualEntryPriceSource,
                actualEntryPoolAddress = actualEntryPoolAddress, actualEntryDex = actualEntryDex,
                candidateVersion7863 = candidateVersion7863,
            )
            note("PENDING", pending7807.positionId, r)
            if (r == CanonicalPositionAuthority6441.MutateResult.APPLIED) {
                activePositionIdByModeMint[key] = pending7807.positionId
                return r to pending7807.positionId
            }
        }
        // (2) recoverable quarantined live row (prefer the requested id).
        val quarantined7807 = try {
            CanonicalPositionAuthority6441.quarantinedLivePositions7454(cm)
                .filter {
                    it.quarantineReason == "PENDING_ENTRY_TTL_CANCELLED_6461" &&
                        it.soldCostBasisSol <= 1e-12 && it.realizedProceedsSol <= 1e-12
                }
                .sortedWith(compareByDescending<CanonicalPositionAuthority6441.Position> { it.positionId == staleId }
                    .thenByDescending { it.lastMutationMs })
                .firstOrNull()
        } catch (_: Throwable) { null }
        if (quarantined7807 != null && actualEntryPriceUsd.isFinite() && actualEntryPriceUsd > 0.0 && actualCostSol > 0.0) {
            val r = CanonicalPositionAuthority6441.recoverQuarantinedLivePosition7454(
                positionId = quarantined7807.positionId, actualQtyRaw = actualQtyRaw,
                actualEntryCostSol = actualCostSol, tokenDecimals = tokenDecimals,
                quantityScale = quantityScale, actualEntryPriceUsd = actualEntryPriceUsd,
                actualEntryPriceSource = actualEntryPriceSource.ifBlank { "LIVE_BUY_PROOF_RECOVERY_7807" },
                recoveredLane = recoveryLane.trim().ifBlank { quarantined7807.lane.ifBlank { lane7807 } },
                recoveredAssetClass = quarantined7807.assetClass.takeIf { it != AssetClass.UNKNOWN } ?: AssetClass.SOLANA_TOKEN,
                actualEntryPoolAddress = actualEntryPoolAddress, actualEntryDex = actualEntryDex,
            )
            note("QUARANTINE", quarantined7807.positionId, r)
            if (r == CanonicalPositionAuthority6441.MutateResult.APPLIED) {
                activePositionIdByModeMint[key] = quarantined7807.positionId
                return r to quarantined7807.positionId
            }
        }
        // (3) seal a fresh canonical OPEN from the finalized buy proof.
        val freshId = allocatePositionId(cm, false)
        val r = CanonicalPositionAuthority6441.openPosition(
            idempotencyKey = buyIdempotencyKey(freshId),
            positionId = freshId,
            mint = cm,
            symbol = recoverySymbol.ifBlank { cm.take(6) },
            lane = lane7807,
            runId = runIdHash,
            entryCostSol = actualCostSol,
            openedQtyRaw = actualQtyRaw,
            tokenDecimals = tokenDecimals,
            feesSol = actualFeesSol,
            paperMode = false,
            entryPriceUsd = actualEntryPriceUsd,
            entryPriceSource = actualEntryPriceSource.ifBlank { "LIVE_BUY_PROOF_RECOVERY_7807" },
            entryPoolAddress = actualEntryPoolAddress,
            entryDex = actualEntryDex,
            quantityScale = quantityScale, candidateVersion7863 = candidateVersion7863,
        )
        note("FRESH_OPEN", freshId, r)
        if (r == CanonicalPositionAuthority6441.MutateResult.APPLIED) {
            try { LaneAttributionLedger6427.recordEntry(freshId, lane7807, strategy = lane7807, profile = lane7807) } catch (_: Throwable) {}
            try { PositionStateLedger6427.registerOpen(cm) } catch (_: Throwable) {}
            return r to freshId
        }
        if (CanonicalPositionAuthority6441.getPosition(freshId) == null) activePositionIdByModeMint.remove(key, freshId)
        return r to staleId
    }

