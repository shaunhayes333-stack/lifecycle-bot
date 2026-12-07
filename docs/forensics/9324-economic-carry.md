# Atomic economic carry and exact position prefix — 9324

**Status: source repaired and locally verified; exact integrated Android and runtime acceptance remain required.** Base: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f`. This is N66, separate from the N67 treasury-inclusive diagnostic and N68 test cleanup work.

## Observed failure and reproduced causes

The later 9323 device log contains a post-restart failed witness at PID 11442 with current accounting/proof, zero displayed cash/realized/open-cost deltas, and `quantityDeltaRaw=2000000000`. The divergent canonical-only position is `PAPER:CARRY6492:PersistedMint00000000000000000000000000000058`, quantity 2 billion raw and cost 0.002 SOL. The actual published persistence fixture gives this position a complete BUY and terminal SELL, each 1 billion raw; its correct remainder is zero. There is no fixture-name exception in this repair.

Two production defects explain it. First, eviction immediately committed carry to preferences, while the NDJSON file retained the evicted rows until 512 evictions triggered compaction. Restart loaded both and folded the prefix again. Second, canonical restoration applied the retained suffix before carry: a retained SELL whose BUY had been evicted found no position, then aggregate carry was added afterward, sometimes to a different same-mint position.

The complete frozen event-store owner, with 4,096 closed pairs plus 117 subsequent actual BUY calls, reproduces the exact split at position 58:

| Independent process | Frozen carry | Repaired carry | Retained suffix |
| --- | --- | --- | --- |
| Original process | 1 billion raw / 0.001 SOL | 1 billion raw / 0.001 SOL | Original terminal SELL |
| First restart | 2 billion raw / 0.002 SOL | 1 billion raw / 0.001 SOL | Same terminal SELL |
| Second restart | 3 billion raw / 0.003 SOL | 1 billion raw / 0.001 SOL | Same terminal SELL |

Frozen prefix realized P&L also increases by 0.0058 SOL on each restart in that controlled fixture; repaired values remain identical. The complete frozen canonical rebuild method separately reproduces a single-fold terminal ghost, an unconsumed partial, and old carry added to a new same-mint lot. Complete unsplit histories and unmatched legacy preservation are retained controls. The source owners are unchanged between accepted 9319 and 9323, and the earlier accepted runtime also contains this carry-only pattern; this is an inherited defect newly traced, not evidence that 9323 introduced it.

## Durable boundary

`EconomicEventSchema6464` now stores a versioned checkpoint header and ordinal-bearing retained rows in one file. The header contains the exact folded-through storage ordinal, high ordinal, total prefix economics, exact active carried lots and separately preserved unattributed legacy state. Ordinals follow storage ownership, independently of source timestamps; the original event clocks and identities remain unchanged.

Evictions fold in memory. At the existing 512-eviction compaction boundary, the existing single IO writer writes one captured header and tail to a temporary file, syncs it and atomically renames it. New rows append after that frame in the same queue. A restart therefore starts from one persisted prefix and applies only the subsequent rows once. Failed replacement retains the preceding complete file. Current-run establish/reconcile operations also enqueue a coherent header and unchanged tail instead of writing an unrelated preferences carry.

One schema monitor captures mutation, ordinal and queued-frame order. A separate IO monitor serializes disk writes and generation transitions; each task binds its original file and generation. The only reset/reinit path is the test reset. Queued old-generation writes cannot land in a reinitialized store. Malformed headers, noncontiguous ordinals and truncated checkpoint tails are unavailable; a failed load remains latched until a fresh process/reset, and cannot fall back to a successful empty restore or overwrite the original bytes.

## Position ownership and compatibility

`EconomicEventSchema6464.ReplayFrame9324` returns the suffix, revision, total carry, exact lots, legacy aggregate and provenance status together. `CarryLot9324` retains the original typed prefix receipts for each active position, plus its quantities, basis, realized proceeds/fees and original metadata. Closed prefix lots leave the active map while their money remains in prefix totals. Additional BUY fills and interleaved partials retain their actual receipt sequence and all original BUY price fields.

The canonical and lot consumers replay those actual prefix receipts before the retained suffix, through their original price/unit/quarantine rules. The economic replay seeds its exact position maps from the same frame and applies total prefix money once. No synthesized BUY, same-mint reassignment or observer exclusion establishes ownership. The consumer receipts are documented separately in `9324-carry-consumers` and `9324-canonical-prefix-replay`.

A fresh or zero-carry legacy store can be reconstructed exactly. A nonzero legacy aggregate without a frontier cannot reveal how many earlier restarts folded it. Migration preserves the original NDJSON and raw preference values in `*.legacy-before-9324` and `*.legacy-carry-before-9324.json`, retains its numeric economics in a separate aggregate, and marks provenance unavailable. It does not guess a multiplier, zero the carry, manufacture an entry or allocate it to a later position. A valid new checkpoint is authoritative over obsolete preference carry. Legitimate scalar offsets established during the current run keep exact provenance when no unidentified position quantity/basis is introduced.

## Validation and preserved tests

The complete production schema/helper passed **17 focused methods: 10 new and seven retained**, with zero failures or skips. Real file IO covers repeated restart, compaction plus a subsequent append, timestamp ties and late clocks, additional fills/partials, re-entry, legacy bytes and amounts, malformed/truncated input and retry refusal, failed replacement, current-run scalar adjustments, and queued old-generation writes.

The integrated source then made the codec-only `decodeCarry` function private to satisfy the dead-code visibility gate. An exact byte comparison confirms that adding `private` is the only helper change and the schema is unchanged. The same **17 methods were compiled and rerun against the final shared source: 17 passed, zero failures or skips**. The companion JSON retains the earlier independent-process receipts at their recorded hashes and adds the final integrated source/test hashes and complete rerun receipt.

The retained GoldenTape 7558 method keeps its identity and checks the same private IO writer, absence of preferences edits on append, 512-event amortization, and successful durable migration before legacy-key deletion. Its updated pins also require the captured frame, synced temporary file and checked rename. The retained boundedness method adds a final reset so its own state cannot leak into later consumer fixtures. All original assertions remain.

The JSON companion records final source/test hashes, the exact restart results and focused JUnit receipt. The host boundaries adapt Android Context/preferences and telemetry/projection dependencies; the production event store, codec, append, eviction and file IO execute unchanged within that boundary. Independent restart probes use separate JVM processes. These are not full Android, accepted-APK, phone-GC or LIVE-money claims. Unknown legacy provenance and the wider accounting audit remain open until their own receipts resolve them.
