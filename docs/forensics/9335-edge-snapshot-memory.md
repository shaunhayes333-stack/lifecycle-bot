# Compact pending model vectors — N104

This repair continues the exact accepted9332 Edge owner, which is byte-identical in concurrent9333 main. It is delivered in **5.0.9335**, canonical N104. The frozen private review used draft N100 and implementation/test suffix9333; those exact bytes remain traceable through the [ID map](9335-memory-review-id-map.json).

## Confirmed retained representation

The current9332 heap map explicitly names `EdgeModel8537.Snap.x` beneath pending observations:5.1MiB in228 samples assigned to a running Java frame and0.2MiB in8 samples assigned to the pending map. These are selected holder-path estimates, not a complete exclusive retained census. The same snapshot may be reachable from more than one live owner.

Each normal decision vector has246 doubles and is mostly positive zero. The prediction uses it immediately, then the pending snapshot retains it until learning. Checkpoints already store the frozen raw features and original prediction metadata; they do not serialize the dense vector itself.

## Exact representation change

Only the existing `snapshot` and `decodeSnap8571` factories compact a privately built vector before publication. `FrozenFeatureVector9333` stores ordered indices and exact values for every bit pattern other than positive zero. Negative zero, infinities and NaN payload bits survive. Short or sufficiently dense arrays remain dense.

Public `Snap` construction still retains the supplied mutable array by reference. Public `x` access to a compact snapshot materializes once under the snapshot monitor and publishes the same mutable array to all later readers. It does not recompute from raw inputs or silently discard caller mutations.

Normal learning copies compact values into a single model-owned246-double scratch buffer under the existing model monitor. The actual Ridge learner consumes the array without retaining it. No new dense array is allocated for each label and the pending owner stays compact. Epoch and wrong-width fallbacks, addition order, OOS scoring, frozen target/recipe, model updates, voter learning, dataset output and checkpoint format remain.

## Complete-owner comparison

`integration9333/edge_snapshot/receipt.json` retains complete frozen/current EdgeModel, Mind, TreeRanker, frozen-target, forward-recipe, LabelSight and tail-reader sources. Application, market and other providers are explicit host boundaries. Both versions pass all eleven original9329 loading methods; the changed version passes all six new memory/alias/concurrency methods.

Two1,200-label runs exercise actual factory and decoded snapshots with mixed positive/negative outcomes. Model binaries, raw Ridge/OOS/Mind statistics, predictions and checkpoint fields match. All4,800 original dataset rows from the four runs remain. The only original dataset byte differences are the real wall-clock `labelObservedAtMs` values: an independent comparison replaces only those numeric values and finds every other character, key order and field identical. The generated JSON-normalized comparison files also reorder keys; that serialization is not the basis of the stronger original-byte claim.

Actual snapshot vector bits remain unchanged after learning. All1,200 snapshots remain compact through encoding and real learning. Explicit public `x` access expands the graph to the original dense representation and retains stable identity.

## Reachable bytes and allocation tradeoff

Java Instrumentation plus identity traversal measures the actual snapshot populations. Shared enum/Class/static roots are excluded, and no forced GC is used. These are separate controlled fixtures; they must not be summed as independent device savings.

| Population | Frozen reachable bytes | Changed reachable bytes |
| --- | ---: | ---: |
| 1,200 actual factory snapshots | 2,967,104 | 1,048,672 |
| 1,200 actual decoded snapshots | 3,346,976 | 1,428,544 |

The shared learning buffer adds1,984 reachable host bytes to the model owner. Compact storage has more small objects than one dense array but fewer total reachable bytes. Snapshot construction allocates approximately397 additional host bytes per call in the measured median; decoding adds360. Actual learning allocation is essentially unchanged at about58,230 bytes per call. All raw samples are retained. This is a deliberate retained-memory reduction, not a claim that every operation allocates less or that ART GC necessarily improves by the same percentage.

Current production source SHA256:`4e5032ca22394cecc358fe4257c5ac1932687ffb915c074cb535b9d3fd4d3c49`; helper:`365d35fea1030f426c1ab05f0459b61ca7a0fa7264e39dc870fd0c5e03a2ba6e`; original six-method test in the full-population proof:`537c3fd377e3706aa80b66918eb2b20ea805b7dce495b316a21f6ed00e9f8241`. The separate output review checks88 recorded hashes and preserved raw rows. Exact successor Android/runtime/upgrade/signing evidence and original phone/trading targets remain open at this preparation stage.

## Final main integration

The final source baseline is concurrent main 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, tree `ad7d1fcab6b6b9944d393dd39996fa7742868be2`. Its shared Jupiter build budget and earlier 9333 changes are preserved. This memory owner remains byte-identical across accepted9332 and both concurrent main updates. Delivery is5.0.9335/code9835; frozen private IDs and suffix9333 remain unchanged.

## Final repository fixture isolation

The production owner/helper and original full-population differential proof remain unchanged. The delivery test SHA256 is `326c30e5beae1c42437b9e4894d5c2dc4d3dc83803bd1960b4013793452787f3`. All six original method IDs and assertions remain. Its fixtures now save and restore exact pre-existing Mind weights, count, restored flag, normal equations, agreement/LLM state, frozen voters and last-reading maps, after draining Edge IO. The two storage-focused actual global Edge updates use blank lane/mint, zero horizon and not-admitted metadata so unrelated ledgers' existing eligibility checks abstain. New assertions verify actual global count and sufficient statistics from the original supplied2.75 bias and wrong-width raw fallback1.0 bias.

Both shared-JVM class orders execute all six new and all eleven unchanged9329 loading methods:17/17 pass each. A populated/warm Mind is identical after each new method and each whole class order. The separate fixture receipt is `integration9333/edge_snapshot/fixture_isolation/receipt.json`, SHA256 `92ec97e62daa5d25942ceb46a6c798ac345616feec42e57a93024b453d296564`. Realistic full-population learning/economic dataset parity remains established by the preserved original whole-owner proof, not by treating these storage-only fixtures as live trade examples.
