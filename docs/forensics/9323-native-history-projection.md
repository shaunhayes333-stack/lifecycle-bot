# 9323 native-history projection allocation repair

Current parent: `34f9a630dce637aafaecc138e29413ca017b714b` (9321). Source work continues R01/R04/R05; operational closure remains open.

The existing native history read still built filtered/sorted point copies, a boxed timestamp set and repeated filter/map intermediates after the 9321 volume repair. The private points are now filtered and stably sorted in place. One selected point per timestamp determines exact output sizes; a forward pass populates independently owned price, recent-price and bounce lists. No historical price, source/pool, quality tie, time window, validity rule, volume arithmetic or policy changed.

## Verification

The frozen 9321 and repaired complete owners each pass 19 focused methods (12 retained without edits, 7 new). Their complete Read and bounce outputs match bit-for-bit across 2,500 randomized/structured cases, including 1,011 observed-volume cases. New controls pin quality ties, inferred-pool ties, exact freshness/history windows, executed-versus-mark shape, detached list ownership and finite extreme prices. Host adapters control tape/SOL/token/provider boundaries; exact Android remains separate.

| Same-input workload | Frozen bytes/read | Repaired bytes/read | Reduction |
|---|---:|---:|---:|
| young4 | 3392.00 | 2448.00 | 27.8% |
| window800 | 196002.05 | 105285.95 | 46.3% |
| dense800 | 251520.00 | 146456.37 | 41.8% |
| bars300_tape800 | 274580.26 | 181779.68 | 33.8% |

Each workload runs 2,000 reads after warmup. These are host-JVM allocations on identical inputs, not measurements of ART savings or total phone GC. All workload checksums match. Raw timing is retained in the JSON receipt; no phone latency claim follows.

The initial new fixture used a non-minute-aligned closed bar and allowed a future print to become valid while moving the test clock. Both fixture mistakes were corrected without production changes; the failed test logs remain in the first repaired evidence directory.

Evidence and exact source hashes: [9323-native-history-projection.json](9323-native-history-projection.json). Fresh same-process phone allocation/GC, discovery-to-decision and execution latency remain required.
