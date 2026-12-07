# 9324 — required regression cleanup must not wait for a nonexistent event

9323 Build `47824334708`, source
`7b8a2a430eab9afa25577add088fc6ac3dd3a87f`, failed the required test watchdog.
Official artifact `16065108178` has SHA-256
`0359469dc26e8fdf28646352d361caeb77eeac85007fb359b12200703a27f627`;
its archive length and all ZIP CRCs were verified. It contains no completed XML
suites. The retained log has 4,735 distinct successful method completions and
one unfinished saturation fixture.

The twelve-minute worker dump identifies
`Aate9320LosslessEventQueueTest.saturation_retains_every_distinct_event_and_records_actual_wait`
line 34, inside its `finally` block, waiting in `LosslessEventQueue9320.take()`.
The fixture had consumed all three events and observed the producer's completion
latch. That latch is released before the producer thread actually terminates.
If `producer.isAlive` is still true, the old cleanup calls blocking `take()` on
an empty queue. No producer or event remains to release it. The interruption
fixture has the same cleanup pattern.

Both fixtures now use nonblocking `drainTo` to release any still-blocked
producer, then the existing bounded join, with an explicit assertion that the
producer terminates. Every original method identity and every original
behavioral assertion remains. The production queue, queue capacity, interruption
semantics, release selectors and CI timeout are unchanged.

The deterministic host control compiles the actual historical fixture and
actual queue, adding only a temporary exit latch immediately after the producer
releases its existing finished latch. This forces the precise observed race.
The frozen fixture remains blocked in `take()` after the producer exits; the
repaired fixture completes all assertions and cleanup under the same schedule.
The committed fixture, without instrumentation, passes all four original JUnit
methods. Receipt:
`/workspace/scratch/c04b7a8d4539/queue-cleanup9324/receipt.json`.

9323's separate full historical artifact `16065358255` passes all 12,014 unique
methods, with zero failure, error, skip, duplicate or missing identity. Its
SHA-256 is `79b3dcdac426b47e8e8985fc429cca12c702255df0e382f5cddee155beac2432`.
That successful run does not erase the required-suite failure. Exact successor
required/full Android acceptance remains necessary. The later runtime accounting
defects retain their separate evidence and closure requirements.
