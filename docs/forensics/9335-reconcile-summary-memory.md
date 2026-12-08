# Historical reconciliation summary allocation — N105

`FinalizedLearningReconciler7423.Snapshot.explicitExcluded` used `missing.count` with a new five-element `setOf` inside the predicate. Every historical row therefore constructed the same temporary membership set on each summary read. The current heap also contains complete `Missing.detail` rows; this repair preserves those rows and their detailed evidence.

The getter now uses the same five enum cases directly. All eight classifications retain their exact counts. The snapshot still keeps the caller's original list, and repeated reads still reflect permitted changes to that list. No summary cache, row cap, TTL, history deletion, economics repair or publication change is introduced.

The complete frozen and changed reconciler owners are compiled independently against explicit external canonical-position, economic-event, finalized-bus, logger and report boundaries. Actual `snapshot`, cache reuse and `statusLine` run at0,8,800 and8,000 closed-row populations. Every classification, full detail string, status output and telemetry result matches byte-for-byte. All three new repository methods pass both versions, including16,000 retained rows and dynamic caller-list changes. Repair/publication execution is outside these fixtures and is not claimed by them.

The exact receipt is `integration9333/reconcile_summary/receipt.json`; common trace SHA256 is `8fa57ceedfa0a4b92f57037bb800097b9f4e18145099ae1b3b9c7717cdcd5754`. Independent review verifies the source/test patch, all recorded file hashes, trace equality and the stated boundary; it does not relabel the producer's benchmark as an independent rerun.

| Retained rows | Frozen median allocated bytes/count | Changed median allocated bytes/count |
| --- | ---: | ---: |
| 8 | 2,816 | 32 |
| 80 | 28,160 | 32 |
| 400 | 140,800 | 0 |
| 4,000 | 1,408,000 | 0 |
| 16,000 | 5,632,000 | 0 |

Values use the same prebuilt populations, five samples and the host thread allocation counter. The small changed-case allocation is the iterator retained by that host/JIT path; zero in the larger warmed cases is a measured result, not a universal ART promise. All original row and detail data remains available.

This is canonical N105 in5.0.9335. The unchanged private proof calls it draft N101 and source/test suffix9333; [the ID map](9335-memory-review-id-map.json) preserves that distinction. The owner is byte-identical at accepted9332 and integrated concurrent9333 main. Exact successor Android/release/runtime acceptance and original phone/GC/trading requirements remain separate.

## Final main integration

The final source baseline is concurrent main 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, tree `ad7d1fcab6b6b9944d393dd39996fa7742868be2`. Its shared Jupiter build budget and earlier 9333 changes are preserved. This memory owner remains byte-identical across accepted9332 and both concurrent main updates. Delivery is5.0.9335/code9835; frozen private IDs and suffix9333 remain unchanged.
