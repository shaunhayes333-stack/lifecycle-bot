# Live confidence receipts survive cache eviction

The existing `CanonicalFinalityPersistence6486` startup republishes every durable terminal event. `LiveRiskPolicy7807` forwards eligible LIVE events to `LiveConfidence8296`. The previous owner persisted only the last 400 position IDs alongside its accumulated pool. Replaying more than 400 different events evicted each upcoming old ID before it arrived and applied the historical money again.

A controlled full-owner witness feeds 650 verified 0.001 SOL wins, then replays them twice. The frozen 9324 owner increases the pool from 0.2925 to 0.8775 SOL. The repaired owner keeps 0.2925 SOL. This is a synthetic source reproduction, not a measured user profit.

## Repair

The 400 IDs remain a bounded hot cache. A per-position `LIVE_CONFIDENCE_RECEIPT_9325:` record now supplies durable idempotence. The existing `LearningPersistence.saveTogetherVerified8386` transaction writes the pool/rings, pending legacy records and all newly applied receipt IDs together. A failed write changes neither durable half; the owner retains its dirty state and pending receipt IDs, including those evicted from the cache. Receipt read failure preserves the exact queued close and its observed delivery order. An ordinary owner read retries at the existing 60-second cadence.

Legacy checkpoints prove only their retained IDs. Migration preserves the old pool and lane rows, commits receipts for those known IDs, and records its time as an uncertainty boundary. An unknown older event is stored in `legacyUnknown9325` with its exact position ID, lane, return, net SOL and settlement time. It is not declared applied or duplicate, and does not alter the pool. Such rows remain visible as `legacyReceiptUnknown` for explicit reconciliation. A genuinely delayed old close is therefore retained rather than silently discarded. This migration does not reconstruct already evicted historical ownership or certify that an older pool was free of replay contamination.

The transactional owner assumes the existing single Android application process and its synchronized singleton. It does not provide multi-process compare-and-swap ownership. No money authority, wallet operation, entry gate or compound sizing constant changes.

## Verification

- 18 retained restore regressions, nine new durable-receipt regressions and four retained compound-policy regressions: **31 passed**.
- Tests exercise 650 closes, two complete replays, owner reload with preserved store, failed commit across cache eviction, crash before failed commit, failed migration, delayed old close, unavailable receipt reads, changed economics under an old ID, and malformed pending legacy records.
- Seven fresh-JVM controlled witnesses use the complete frozen/repaired owner: six restore cases and the >400 replay case. The frozen owner fails all seven and the repaired owner passes all seven.
- The host harness uses the actual owner and explicit injected storage/bus boundaries. Android SQLite transaction/device integration remains a separate acceptance gate; the production adapter directly uses the existing verified atomic write function.
