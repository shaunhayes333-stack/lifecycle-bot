# 9309: reuse fixed playbook menus without caching trading evidence

## Observed work and bounded repair

The 9307 runtime samples name the playbook menu construction path. In the 9308 source (`d053ce3ae419ff88a47e47915630fcf15a24c1b7`), every `LanePlaybook7907.menuOf7962` call concatenated the same fixed setup lists and rebuilt the ID sets used by `extras8061`, `added8383`, `launch8535` and the ensemble library. Active callers include `matches`, `matchDetailed8084`, `priorOf`, the seed/setup views and reporting. The samples establish that this work runs; they do not assign a measured fraction of total application allocation or GC time to it.

The original construction body is retained verbatim as `buildMenu9309`. A synchronized Kotlin lazy value builds one finite map for the twelve existing exact lane keys. Each final ordered list and the map are wrapped as unmodifiable collections. The original unknown-lane check precedes lazy access, so unknown traffic cannot initialize or grow the map. The first known lookup now builds all twelve menus once, trading bounded cold work and retained list references for removal of repeated construction.

`Setup.id`, `Setup.prior` and `Setup.fires` remain the original definitions. The cache contains 739 lane/setup list entries across twelve lanes; shared definitions remain shared `Setup` objects. It stores no `F` instance, predicate result, token identity, feature snapshot, learned record, proof, quarantine result or trade outcome. `matches` and `matchDetailed8084` still evaluate every predicate against the caller's current `F`. This includes the mutable `specialistEdge7978` field. Current NaN/unknown values retain their original meaning. Each public match or ID result is still a fresh result collection.

No setup predicate, prior, menu order, lane normalization rule, learned-record lookup, entry criterion or numerical threshold changes. `nativeMenu8384` and `setupIndexFor8076` remain byte-for-byte the same source, preserving the established Cortex bin calculation. Journal, models and historical outcomes are neither rewritten nor cleared. The existing shared setup library is lazy and does not call the menu lookup, so the new lazy construction has no recursive initialization edge.

## Baseline and behavior verification

`app/src/test/resources/aate9309/lane_menu_baseline.json` was generated from the unchanged 9308 source before this edit. It records all twelve lanes, 739 ordered setup IDs with their exact priors and bins, each `NO_TRIGGER` bin, bin edges, and the fired setup order for six feature cases. It contains fixed strategy definitions and synthetic input cases, not private financial records or a claim to reproduce a historic trade.

The nine new `Aate9309PlaybookMenuTest` methods target the actual production class. They check unknown lookup initialization, sixteen concurrent readers and shared complete publication, every baseline ID/prior/bin, all six current feature cases, same-frame specialist evidence changing false/true/false, changing numeric and NaN inputs, collection mutation resistance, bounded exact lane identity and the independent 433-row `setup8383_bins.tsv` legacy fixture. Mutation of fresh public result lists cannot change the cached definitions.

Local validation compiled the exact production prefix through the feature-section boundary, plus the unchanged actual `canon`, `priorOf`, `setupIndexFor8076` and `setupBinEdges8076` methods. The actual `CanonicalLaneIdentity6506` and `CortexLedger7885.binOf` implementation were used. Only unrelated data, logger, persistence and envelope/retirement provider boundaries were adapted; those provider adapters do not supply the tested menu or predicate behavior. The committed tests compile against the full production class in Android CI; the local result is not a full Android build receipt.

The local run passed **13 tests: nine new methods and four retained menu/bin methods**. A separate fresh-process witness ran the committed unknown-lookup and concurrent-publication methods before any known lookup: unknown reads left the lazy value uninitialized, and sixteen first readers received the same complete menus. The original constructor body and the two protected bin/native-menu methods were also mechanically compared for verbatim preservation.

## Allocation comparison and limits

The local JVM comparison ran the unchanged and repaired production prefixes in separate fresh JVMs. Both warmed the same workloads, then measured thread-allocated bytes across 12,000 lookups and separately across 12,000 matches over the same six changing feature frames. Private lookup measurement includes the same reflection overhead on both sides. Both menu and match checksums were exactly equal.

| Measured workload | Original bytes | Repaired bytes |
| --- | ---: | ---: |
| 12,000 menu lookups | 104,483,592 | 320,000 |
| 12,000 matches, including their current-result allocations | 105,138,472 | 1,444,520 |

These are local JVM allocation observations for this defined workload. They do not prove an Android GC reduction, faster discovery, more LIVE fills or greater profitability. Cold initialization is excluded from the warmed measurements. The unchanged bin calculator still constructs its historical identity lists; this repair only removes repeated final menu construction. Exact Android regression, runtime and phone measurements remain separate acceptance evidence.
