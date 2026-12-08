# 9325 bounded reclaim read in repeated lane gates

## Actual producer and unchanged decision contract

`TokenMetricStageRouter.laneFit` still copied the complete candle history,
boxed every price, filtered all valid values and finally selected only the last
five. It did this for every stage and every lane check. The earlier
`StageHistory9311.read` repair bounded the snapshot's separate 24-price input;
it did not repair this later reclaim read. Native CORE, Toolkit and tail lane
consumers all reach stage/lane checks, so this is a concrete producer inside
the areas identified by the allocation meter. The supplied bank does not give
its exclusive allocation share or the exact retained history size per call.

The repair reads backward under the existing history monitor until it has five
finite, positive prices, then returns them in the original insertion order.
Synthetic candles, out-of-order timestamps and the original valid-price
predicate retain their existing treatment. The history remains intact; each
call sees new data and returns detached values. Stages other than
PEAK_EXHAUSTION and DUMPING do not consume reclaim evidence and now avoid this
read. The two consuming stages retain the exact 6% reclaim, last-three 1.5%
slope tolerance, positive current flow/change, buy/sell pressure, drawdown and
lane rules. No cache lifetime, fresh-evidence window, source acceptance,
strategy or history limit changes.

## Full owner parity and behavioral tests

The frozen 9324 and repaired actual `laneFit` bodies were compiled with their
actual Snapshot, established predicate and lane sheet. The actual Candle and
EntryFlow data/clock members were retained; TokenState was a field-only host
boundary. All **17,280 complete verdicts** matched, including allowed flag,
lane, stage and complete reason. The matrix covers 160 mixed histories and
clock/flow/pressure/source combinations, all nine stages and twelve lanes.
Digest: `21c966e4bcba30f489290fe1f3476c8b9e9e4c9b87bbff63c650ba23833e3752`.

Seven new committed behavioral tests and ten retained runtime-allocation
methods pass (**17/17**). They cover randomized equality to the original
five-price selection, exactly five accesses to a dense 10,000-row history,
monitor ownership, detached results and retained source history, actual
reclaim lane/drawdown boundaries, broken slopes, inadequate evidence,
positive/zero flow, stale/future clocks, pressure boundaries, and the original
non-reclaim lane sheet. The retained 24-price/whole-count and top-buyer
contracts pass unchanged.

## Allocation witness

The host ThreadMXBean witness measures 1,000 complete actual laneFit calls per
row, including unchanged reason formatting; every old/new checksum matches.
The fixtures are synthetic and do not purport to reconstruct a phone history.

| Retained candles | Stage | Frozen bytes | Repaired bytes | Reduction |
| ---: | --- | ---: | ---: | ---: |
| 0 | CONTROLLED_MARKUP | 1,816,000 | 1,736,000 | 4.41% |
| 0 | DUMPING | 1,757,088 | 1,784,000 | -1.53% |
| 64 | CONTROLLED_MARKUP | 5,360,000 | 1,736,000 | 67.61% |
| 64 | DUMPING | 5,344,000 | 2,200,000 | 58.83% |
| 300 | CONTROLLED_MARKUP | 17,184,000 | 1,736,000 | 89.90% |
| 300 | DUMPING | 17,168,000 | 1,928,000 | 88.77% |
| 2,000 | CONTROLLED_MARKUP | 107,401,904 | 1,592,000 | 98.52% |
| 2,000 | DUMPING | 107,385,840 | 1,784,000 | 98.34% |
| 10,000 | CONTROLLED_MARKUP | 530,717,136 | 1,592,000 | 99.70% |
| 10,000 | DUMPING | 530,656,000 | 1,784,000 | 99.66% |

The empty DUMPING fixture has a small allocation increase because the bounded
helper allocates its five-value container, while the old empty collections
could reuse singleton values. Populated histories show the avoided
history-sized copies. These measurements do not establish an app-wide or ART
percentage. Fresh phone allocation/GC/decision data and exact integrated
Android regression acceptance remain required for R01/R04/R05 closure.
