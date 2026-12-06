# 5.0.9304 — entry-history allocation without changing the signals

The 9301 allocation report identifies the tail lane/gate stage as a major allocator. Source review found three readers
inside the existing DIP_HUNTER and EXPRESS paths that copied entire candle histories and then either reduced them to
scalars or kept a small trailing window. This document does not attribute a particular missed trade or the whole measured
GC load to those readers.

`EntryHistory9304` replaces those intermediate collections:

| Reader | Evidence retained | Implementation |
|---|---|---|
| DIP_HUNTER peak and volume ratio | Every candle in the existing preferred 15m chart, otherwise the complete 1m chart | One forward scalar scan; full-chart peak and volume average remain intact |
| DIP_HUNTER bounce | Last eight finite positive closes, including older valid closes when recent rows are invalid | Bounded array; earliest equal low, four-sample minimum, 2% bounce, 50% pressure and 0.8 volume-ratio thresholds remain |
| EXPRESS volume surge | Last thirteen finite positive `volume24h` observations, independent of candle price/synthetic status | Bounded array; seven-observation minimum, chronological prior summation, 50x cap and measured/unmeasured distinction remain |

The dip summary preserves high-versus-close fallback, H1-versus-24h volume fallback, positive-volume selection,
chronological floating-point summation and existing unknown/overflow behavior. It does not shorten the chart that can
contain a historical winning setup's earlier peak. The helpers do not cache price or risk facts. Each read uses the history
monitor; no provider or disk work runs under it.

## Validation

Five production-helper tests compare the new calculations with the exact previous calculations across empty/short/dense
histories, preferred/fallback charts, old peaks outside the recent tail, sparse valid data, tied lows, threshold boundaries,
NaN/infinity and overflow. Read-count checks require only eight/thirteen accesses for dense tails and the complete chart
for the dip peak/average. The actual `Candle` definition is compiled unchanged in the focused JVM run. The existing
Golden Tape wiring contract now requires the production bounce helper call while retaining the downstream dip assessment
and bounce requirement. Full Android acceptance remains required.

On one controlled JVM, with the same 900-candle input, warmed calls and thread-allocated-byte counters:

| Operation | Previous bytes/call | New bytes/call |
|---|---:|---:|
| Complete dip chart summary | 40,296 | 32 |
| Last valid bounce closes | 43,880 | 80 |
| Last valid EXPRESS volume observations | 18,848 | 144 |

The complete outputs matched before measurement. These figures describe the individual calculations, not total bot
allocation or phone GC. The next device capture must establish their runtime effect alongside the 9302 memory repairs.
