    fun mirrorBuyFill(
        mint: String,
        actualQtyRaw: BigInteger,
        actualCostSol: Double,
        actualFeesSol: Double,
        tokenDecimals: Int,
        paperMode: Boolean,
        quantityScale: Int = tokenDecimals,
        actualEntryPriceUsd: Double = 0.0,
        actualEntryPriceSource: String = "",
        actualEntryPoolAddress: String = "",
        actualEntryDex: String = "",
        recoveryLane: String = "",
        recoverySymbol: String = "",
        candidateVersion7863: Long = 0L,
    ): Boolean {
        return try {
            val requestedPositionId7807 = positionIdOf(mint, paperMode)
            val promoted7807 = CanonicalPositionAuthority6441.promotePendingToOpen(
                positionId = requestedPositionId7807,
                actualQtyRaw = actualQtyRaw,
                actualEntryCostSol = actualCostSol,
                actualFeesSol = actualFeesSol,
                tokenDecimals = tokenDecimals,
                paperMode = paperMode,
                quantityScale = quantityScale,
                actualEntryPriceUsd = actualEntryPriceUsd,
                actualEntryPriceSource = actualEntryPriceSource,
                actualEntryPoolAddress = actualEntryPoolAddress,
                actualEntryDex = actualEntryDex, candidateVersion7863 = candidateVersion7863,
            )
            // V5.0.7807 — a LIVE fill that the wallet/finality proof says landed
            // must not stay uncommitted because the PENDING_ENTRY reservation was
            // lost (TTL-quarantined, never created, or a stale closed id). Field
            // Manual L39/L252: confirm actual fills and reconcile held positions
            // against authoritative fills. PAPER keeps the strict refusal.
            val recovered7807 = if (!paperMode &&
                (promoted7807 == CanonicalPositionAuthority6441.MutateResult.UNKNOWN_POSITION ||
                    promoted7807 == CanonicalPositionAuthority6441.MutateResult.LIFECYCLE_FORBIDDEN)
            ) recoverLiveBuyCommit7807(
                mint = mint, staleId = requestedPositionId7807, actualQtyRaw = actualQtyRaw,
                actualCostSol = actualCostSol, actualFeesSol = actualFeesSol, tokenDecimals = tokenDecimals,
                quantityScale = quantityScale, actualEntryPriceUsd = actualEntryPriceUsd,
                actualEntryPriceSource = actualEntryPriceSource, actualEntryPoolAddress = actualEntryPoolAddress,
                actualEntryDex = actualEntryDex, recoveryLane = recoveryLane, recoverySymbol = recoverySymbol,
                originalResult = promoted7807, candidateVersion7863 = candidateVersion7863,
            ) else null
            val positionId = recovered7807?.second ?: requestedPositionId7807
            val result = recovered7807?.first ?: promoted7807
            if (result == CanonicalPositionAuthority6441.MutateResult.APPLIED) {
                try { IdempotencyKeyStore6437.markTerminal(buyIdempotencyKey(positionId), "BUY_CONFIRMED") } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("CANONICAL_BUY_CONFIRMED_OPEN_6448") } catch (_: Throwable) {}
                PipelineHealthCollector.onCanonicalBuyCommitted7863(positionId, paperMode)
                if (!paperMode) try { LivePipelineTrace6431.bumpStage(LivePipelineTrace6431.Stage.BUY_CONFIRMED) } catch (_: Throwable) {}  // V5.0.8224
                // V5.0.6742 §PILLAR_7_WIRE — the canonical BUY commit
                // is the real production entry checkpoint for round-trip
                // verification. Not a manual test helper. Lane is looked
                // up from LaneAttributionLedger6427 (stamped at pending
                // registration by registerPendingBuy) — mirrorBuyFill
                // does not accept a lane parameter directly.
                try {
                    val laneAt = try { LaneAttributionLedger6427.getEntryLane(positionId) } catch (_: Throwable) { null } ?: ""
                    CanonicalRoundTripReconciler6738.record(
                        positionId = positionId, stage = CanonicalRoundTripReconciler6738.Stage.BUY_COMMITTED,
                        lane = laneAt, mode = if (paperMode) "PAPER" else "LIVE",
                    )
                } catch (_: Throwable) {}
            }
            result == CanonicalPositionAuthority6441.MutateResult.APPLIED
        } catch (t: Throwable) {
            mirrorFailures.incrementAndGet()
            false
        }
    }

