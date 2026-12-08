# 9335 expert snapshot heap repair — N102

## Confirmed owner and scope

This memory repair was prepared against accepted 9332 at `d3a55cd1964827ec7288e6f6309be8eaf0b17bc5`, tree `a6bca50e60dc0a74744e58d55f924d4d4812469f`.

Concurrent main published 5.0.9333 at `ca46663b474eccc9505c7a740ca431880f685e10` while this review ran. Its changes are retained, and the expert owner is byte-identical at both baselines. This repair is delivered in 5.0.9335 as canonical **N102**; the frozen private proof calls it draft N98. Source/helper/test suffixes9333 and original receipt bytes remain unchanged. See [the explicit ID map](9335-memory-review-id-map.json).

The exact 9332 runtime heap map captured at 07:08:24 UTC, uptime 126 seconds, includes `ForwardReturnLabeler7731.Obs.expertAtDecision` and `ExpertTraderKnowledge7813.Snapshot.values` beneath an `ArrayList` iterator on a running Java frame. Its map-entry chain represents approximately 1.2 MB of the size-weighted sample. This is evidence of the representation in a current workload, not an exclusive retained-byte census: the heap reporter chooses one holder path per sampled object. The same observation can also remain reachable from the pending map. The older 47.7 MB sampled labeler-owner result belongs to a different phone capture and must not be attributed to this 9332 process.

The confirmed source excess is independent of that attribution: each normal decision retains sixteen `LinkedHashMap` nodes and boxed `Double` values, although the snapshot's feature set is fixed after construction. The live and market producers also copy their first feature map into a second mutable map before appending `REGIME_FIT`.

## Existing-owner change

`ExpertSnapshotValues9333` keeps the same `Map<Feature, Double>` API with one ordered key array and one primitive double array. Its private builder transfers array ownership once, rejects later writes, and preserves the first insertion position when replacing an existing key. Full and partial maps, absent keys, ordinary map equality/hash/views, signed zero and raw NaN payloads retain their original value semantics.

The three existing factories—live decision, market decision and JSON restore—publish the compact representation. Public `Snapshot` construction still accepts an ordinary map. The existing prior, grade and checkpoint readers visit compact primitive values directly, avoiding temporary map entries and boxes; externally supplied ordinary maps keep the prior detached active-filter behavior. Feature order, activation thresholds, addition order, confidence arithmetic, learned weights, original return ceiling, lane/mode identity, timestamps and serialized fields remain unchanged.

No pending count, observation horizon, candidate population, history, learned outcome, safety rule or trading threshold is reduced. The current capacities remain 4,096 expert pending entries, 1,024 bound positions and the labeler's independent 6,000-observation limit.

## Actual-owner validation

Private evidence: `integration9333/heap_retention/receipt.json`, SHA-256 `9b2aba2f3257c387eec289d5b87aa3c927dea60ed15b069f9d58e93fa38e23bd`.

The complete frozen and repaired `ExpertTraderKnowledge7813` owners and the actual unchanged `CanonicalLaneIdentity6506` execute on OpenJDK 17.0.21.1+2. Token, market, mode, regime, canonical-bus and telemetry dependencies are explicit supplied boundaries; the original learnable-return ceiling is pinned to its source. Production and the new repository tests compile against Android 34 JSON APIs and run with the real desktop JSON implementation in separate modules.

All eleven `Aate9333ExpertSnapshotMemoryTest` methods pass. Frozen 9332 fails exactly the three assertions requiring compact storage at the actual live, JSON-restore and pending/position import owners; its eight behavior controls pass. The tests restore learned books, counters and subscriber state afterward.

A separate 704-case complete-owner comparison covers eleven lanes, all seven supplied setup categories, modes/regimes, activation boundaries, finite/nonfinite inputs, snapshot order and bit values, prior/contribution output before and after learning, market snapshots/ranking, JSON restore and the final learned books. The complete frozen and repaired traces have identical SHA-256 `60634808900c8f32c6b1e34d8229f4d737dc8d584f78ef912daf540abf9437b5`.

## Measured reachable heap

`Instrumentation.getObjectSize` plus identity-based traversal measures the reachable instance graph, excluding shared enum, Class, ClassLoader and static roots. It calls no forced GC. These are controlled populated host fixtures, not ART dominators or recovered phone populations; the rows below are separate fixtures and must not be added together.

| Actual owner / fixture | Frozen bytes | Repaired bytes | Reduction |
| --- | ---: | ---: | ---: |
| One sixteen-feature values map | 1,224 | 256 | 79.08% |
| 6,000 actual `freezeForLabel` snapshots | 7,704,320 | 1,896,320 | 75.39% |
| 6,000 actual restored snapshots | 7,704,320 | 1,896,320 | 75.39% |
| Actual expert pending owner, 4,000 decisions retained | 6,113,072 | 2,177,072 | 64.39% |

The 6,000-snapshot graph contains 210,012 objects before and 24,012 afterward. The actual 4,000-entry pending graph contains 164,012 before and 36,012 afterward, with all 4,000 decisions still present.

## Measured allocation

The thread allocation counter surrounds the same complete owner calls in both processes. The receipt retains raw counts and host timings; elapsed host times are not phone latency evidence.

| Actual operation | Calls | Frozen allocated bytes | Repaired allocated bytes | Reduction |
| --- | ---: | ---: | ---: | ---: |
| `freezeForLabel` | 6,000 | 17,998,176 | 6,814,176 | 62.14% |
| `snapshotFromJson` | 6,000 | 8,494,176 | 3,070,176 | 63.86% |
| Warm `priorFor` | 10,000 | 174,691,880 | 172,159,040 | 1.45% |
| Warm `recordFrozenForward` | 10,000 | 18,618,760 | 14,859,088 | 20.19% |
| Warm `snapshotJson` | 10,000 | 17,118,176 | 16,798,176 | 1.87% |
| Complete `captureDecision7813` into pending | 4,000 | 41,413,888 | 37,617,984 | 9.17% |

## Other retention owners reviewed

`ForwardReturnLabeler7731.selectedPending8401` holds references to the selected observations while encoding the paired Cortex, pending and price-identity checkpoint. This is not a deep copy of the sampled payloads; no exclusive orphan lifetime was proved, so that checkpoint consistency was preserved.

`LaunchAge9073.rows` retains a populated training book after fitting, but the current 9332 reports have zero rows. Its older sampled phone ownership therefore cannot establish current-process savings. Parking that history would first need verified complete restore and durable-success ownership; its present load/save methods do not expose the required success contract. No training history was cleared. `LaunchReplay8744.paths8755` serves later StrategyLab evaluation and likewise remains available.

Exact successor Android full/required, release/runtime/restart and accepted-byte gates remain required. Owner-phone heap, allocation/GC, every-action five-second timing and profitable outcomes retain their original open evidence requirements. This repair demonstrates a smaller preserved representation and lower measured owner allocation; it does not establish whole-phone or trading-performance closure.

## Final main integration

The final source baseline is concurrent main 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, tree `ad7d1fcab6b6b9944d393dd39996fa7742868be2`. Its shared Jupiter build budget and earlier 9333 changes are preserved. This memory owner remains byte-identical across accepted9332 and both concurrent main updates. Delivery is5.0.9335/code9835; frozen private IDs and suffix9333 remain unchanged.
