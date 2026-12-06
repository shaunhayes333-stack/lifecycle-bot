# 5.0.9306 — coherent latest-BUY snapshots

## Reproduced defects

The current latest-BUY map is consumed by canonical exit snapshots, open-position
recovery, journal linkage and quantity recovery. It scans the whole retained
journal by default so a long-held runner does not lose its original BUY merely
because newer trades arrived.

An unchanged-method harness at `879630c8050cba317174e44e66232d798c479cf8`
compiled the production reader, projection, accounting validator,
`PaperLearningSanity` and `Trade`. Storage, configuration, clock preemption,
Android and logging boundaries were controlled. It reproduced three defects:

| Controlled case | Before repair |
|---|---|
| 1,024 valid PAPER BUY rows, cold latest-BUY snapshot | 1,025 `ConfigStore.load` calls: one for the memo key and one per BUY |
| Key captures a 2 SOL ceiling, validation observes 4 SOL, then ceiling returns to 2 SOL | A 3 SOL BUY remains cached under the 2 SOL key although the current accounting validator rejects it |
| Old builder pauses after its row snapshot; new builder pauses between map and key publication; old builder finishes first | The new revision key is paired with the old map. Two subsequent reads at the current revision still omit the new BUY |

The concurrent case used the production default cap of 10,000 in both builders.
Its interleaving was controlled at existing configuration and clock calls; the
production method bodies were unchanged. The lost row is a cache publication
counterexample, not a reconstructed user trade or proof that a particular
position was lost on the device.

The supplied 9304 runtime still reports severe GC and decision latency. That
profile does not directly attribute a measured share to this method. These
reproductions establish repeated work and correctness defects; they do not
establish a device-level allocation, GC or trading-volume improvement.

## Source identity and publication

`LatestBuySnapshot9306` publishes one immutable frame containing its source key,
map and UI timestamp through an atomic reference. A reader returns the map from
the same frame whose key it checked. The key retains journal revision, raw-tail
cap and the captured paper ceiling. There is no new timeout-based reuse policy
for background reads.

The production projection captures the revision and tail together under the
journal lock. Configuration reads and row validation run outside that lock. One
successfully captured ceiling governs both the memo identity and every row in
that pass. With stable inputs, the actual 1,024-BUY reproduction therefore falls
from 1,025 configuration loads to one; a warm background lookup still reads the
current ceiling once before deciding whether reuse is valid.

If capturing the ceiling throws, the existing validator receives `null` and
falls back to its standalone per-row ceiling resolution. That fallback can read
configuration repeatedly and is not included in the one-read claim. Its answer
has no reusable memo key; a later known ceiling must derive a keyed answer.
Provider exceptions retain the previous published frame rather than replacing
it with invented empty data.

A separate build lock coalesces equal-input misses. Concurrent first callers
recheck eligibility after acquiring it; they do not each scan the journal. The
lock is separate from the journal lock. A mutation during a scan prevents its
result from being published as a fresh current frame. The in-flight caller may
still receive the coherent earlier snapshot it requested; a subsequent current
read must derive or reuse the current revision.

## Preserved selection and UI behavior

The default cap remains the full 10,000 retained raw rows. Non-BUY, blank-mint and
invalid rows still consume that raw-tail cap. Scanning remains newest-first in
journal order. The first valid BUY for each mint wins; a newer rejected BUY does
not hide an older valid one. No row, winner, partial sale or accounting rule is
deleted or changed, and the validation thresholds remain unchanged.

Main-thread reads still return the last cached map immediately and schedule
bounded asynchronous work. They do not initialize storage, enter the journal
lock or read configuration. The existing five-second UI expiry is unchanged.
An atomic refresh flag coalesces queued work and is released after success,
provider failure or enqueue failure. A handler that refuses a post uses the
existing background-thread fallback.

Clear, full reset and database replacement advance a cache generation while
holding the journal lock. An older refresh cannot republish across that change.
The existing immediate promotion of an already validated recorded BUY captures
both journal revision and cache generation with the append. Promotion publishes
no fully validated memo key. A delayed promotion from a cleared generation is
ignored; an older promotion cannot overwrite a newer observed revision and
instead leaves the UI frame due for refresh. Existing bulk-write and quantity
repair invalidations remain connected.

## Verification

`Aate9306LatestBuySnapshotTest` has 15 focused tests covering full-tail runner
retention, newest-valid order, raw cap accounting, invalid BUY rejection,
ceiling drift, all key inputs, coherent reuse under competing readers,
16-reader single-flight, mutation during a build, source revision identity,
provider/configuration failures, clear and delayed-promotion fences, asynchronous
queue recovery and the production main-thread/reset wiring.

Additional actual-method comparisons exercise the production reader, projector,
async wrapper, accounting validator and paper validator with controlled
boundaries. They check configuration call counts, the ceiling-drift case,
concurrent old/new readers, zero main-thread configuration/init work, the
five-second refresh boundary, queued-refresh reset and exact output/order parity
for a 10,000-row corpus containing a long-held BUY and a newer invalid duplicate.

Android compilation, integrated test suites, runtime acceptance and fresh device
measurements remain separate gates. No profitability or aggregate performance
claim follows from these local tests.
