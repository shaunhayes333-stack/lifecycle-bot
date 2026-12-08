# Flow and tape allocation repairs — N101 and N103

These memory repairs were prepared against accepted9332 `d3a55cd1964827ec7288e6f6309be8eaf0b17bc5` and integrated over concurrent9333 main `ca46663b474eccc9505c7a740ca431880f685e10`. Both production owners are byte-identical at those two baselines. Delivery is **5.0.9335**. Frozen private proofs retain draft IDs N97/N99 and source/test suffix9333; the [canonical ID map](9335-memory-review-id-map.json) preserves that provenance.

## Source corrections

`FlowRead8546.of8546` previously built several lists from the same executed-print snapshot: eligible rows, recent/prior windows, buy/sell partitions, boxed buy means and eligible price lows. One source-ordered pass now computes the same independent two-minute/five-minute/prior-window totals and counts. Explicit low-presence flags preserve the original positive-infinity price behavior. No new amount filtering, time rounding, window grouping or threshold is introduced. Independent five-minute sums remain in source order rather than adding already-rounded window totals.

`TradeTape8100.compute8100` previously built a recent flow list, side/amount pairs and another buy-only partition on a cache miss. It now computes the same total amount, buy amount and side counts directly over its existing detached, venue-scoped snapshot. This owner intentionally has different invalid-amount behavior from FlowRead, and that behavior is preserved. Snapshot ownership, venue choice, 1,000ms cache lifetime, tape revision, provider call order, all shape readers and counters remain.

## Complete-owner proof

The complete original and changed files are compiled independently; a copied replacement formula is not the differential oracle. External tape, wallet and market dependencies are explicit controlled providers. The private receipts retain all source and tool hashes, commands, binaries, raw traces, allocation samples and logs:

- `integration9333/hot_allocation/flow_owner_receipt.json`
- `integration9333/hot_allocation/tape_owner_receipt.json`

FlowRead matches every stored and derived output bit across2,400 adversarial fixtures. Another2,400 actual `read8546` boundary checks per owner preserve mint, clock, window and provider calls; all four tape/wallet exception combinations preserve fallbacks. Both owners pass the seven new repository methods.

TradeTape matches2,400 fixtures with four actual `read8100` calls each. Full output fields, nullable raw Double values, input immutability, telemetry, provider order and cache identity are compared. Cases include inclusive expiry, backward clocks, changed revisions, future/expired prints, price-only rows, source-order rounding, nonfinite values, signed zero and missing sides. Both owners pass seven new methods.

Independent complete recompilation and reruns reproduce both parity results. Receipts are `integration9333/memory_evidence/independent_flow_review/independent_review.json` and `independent_tape_review/independent_review.json`.

## Host allocated bytes

Thread allocation surrounds prebuilt inputs and the actual operation. Values below are medians of five2,000-call samples after warm-up; raw samples remain available.

| Actual operation | Prints | Frozen bytes/call | Changed bytes/call |
| --- | ---: | ---: | ---: |
| FlowRead | 80 | 7,968 | 80 |
| FlowRead | 400 | 36,286.4 | 80 |
| FlowRead | 800 | 68,398.028 | 80 |
| TradeTape cache miss | 80 | 13,168 | 6,160 |
| TradeTape cache miss | 400 | 58,904 | 25,104 |
| TradeTape cache miss | 800 | 100,328 | 38,512 |
| TradeTape cache hit | All measured sizes | 0 | 0 |

The independent reruns have slightly different JVM allocation medians on the unchanged work but reproduce the reductions and exact behavior. TradeTape's measured miss includes its unchanged snapshot, venue, grouping, shape and cache publication. FlowRead's measurement does not include producing a real tape provider's list.

These measurements establish less temporary allocation in these actual owners. They do not establish ART object sizes, whole-process retained/native/PSS reduction, causal GC improvement, phone decisions within five seconds or profitable trades. Exact successor Android/runtime/signing/upgrade acceptance and original phone/operating audit clauses remain required.

## Final main integration

The final source baseline is concurrent main 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, tree `ad7d1fcab6b6b9944d393dd39996fa7742868be2`. Its shared Jupiter build budget and earlier 9333 changes are preserved. This memory owner remains byte-identical across accepted9332 and both concurrent main updates. Delivery is5.0.9335/code9835; frozen private IDs and suffix9333 remain unchanged.
