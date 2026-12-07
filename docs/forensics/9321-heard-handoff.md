# 9321: acknowledge the actual heard-nudge owner

This source repair addresses a proved handoff defect linked to D01 and historical
P0-08. It does not close the owner's five-second target or establish the cause of
every previously waiting mint. The exact 9320 runtime candidate failed Android
verification before an execution window; it supplies no new heard-clock runtime
acceptance.

## Frozen-source counterexamples

The complete `HeardClock9075` and the verbatim `BotService.fastLaneEvaluate7277`
method from `c8e3464495fd9c19dc68a650d060bf5979da9175` were compiled with controlled
scheduling and external platform boundaries. Three independently exercised
interleavings failed:

1. The clock marked a mint nudged before invoking its `Unit` callback. A refused
   callback performed no work but consumed the only chance; another eligible
   sweep could not retry.
2. Fast-lane deduplication added its key before `scope.launch`. Cancellation
   before coroutine entry skipped the body's `finally`, leaving that key owned.
3. After an actual pass, a separate delayed coroutine removed the key. Canceling
   that cleanup before its 60-second delay completed also stranded the key.

The original method's two passes and semaphore path ran in the third witness.
These are source counterexamples, not a count of affected live trades.

## Repaired handoff

Each open heard episode now owns at most one typed pending claim. Dispatch and
claim installation use the existing per-mint transition; the callback still runs
outside that map lock. Refusal, exception, queued cancellation, failed promotion,
expired scope, or a coalesced cycle releases that exact claim for a later eligible
sweep. A stale completion cannot release a replacement claim or a later heard
episode with the same mint.

`BotService` captures the actual runtime generation and in-memory mode for each
dispatch. It carries that immutable scope through promotion and the fast-lane
worker. A configuration captured when streams were wired cannot reject a fresh
current-mode claim. A mode or generation change while the job waits rejects the
old claim. The pipeline's existing `cycleCfg8779` reload remains in place; the
feed callback adds no configuration-store read.

The replacement fast-lane key owner registers `Job.invokeOnCompletion` outside
the launched body. It therefore retires a key even when the body never starts.
A returned, noncoalesced pipeline callback acknowledges completed work; a mere
queue request does not. Existing early safety/data returns and canonical held
position routing retain their original behavior. No callback here publishes a
first decision, admits a trade, creates a ticket, or substitutes for a lane's
actual decision clock.

A completed ordinary job retains the existing 60-second cooldown. Its cleanup
also removes by exact claim identity on job completion, including cancellation.
Replay jobs retain their existing absence of a completed-job cooldown.

## Preserved limits and evidence semantics

The clock still dispatches at most two claims per sweep, with the original
timely/oldest selection applied first to never-attempted eligible mints. Released
retries fill only otherwise unused slots using the same selection, so repeated
refusals cannot take coverage from previously unreached mints. The original
1,000–30,000 ms heard-age interval remains unchanged. Each
retry uses that original heard timestamp. The six shared permits, chain-answer
limit, armed reserves, queue capacities, ordinary five-second lifetime,
three-second initial wait, armed event windows and every trading gate remain
unchanged.

The diagnostic nudge marker remains an attempted-delivery marker. It does not
assert acknowledgement or a first decision. `nudged9079` counts dispatch
attempts, including explicitly released retries. First-decision timing still
comes only from the existing actual lane callback, and ten-minute expiry still
records NEVER. Waiting/expired observations are not converted into completed
latencies.

The historic test identities remain present. The old
`callbackFailureDoesNotRetryTheExistingOneNudgePolicy` identity now asserts the
repaired refused-delivery behavior under its retained name. The discovery and
runner-priority fixtures acknowledge their explicit successful test callbacks.
All original first-clock concurrency, expiry, read-only diagnostic and capacity
controls remain.

## Remaining acceptance

Local tests execute the complete clock, actual claim owner, and exact extracted
BotService dispatcher, promotion and worker methods, with scheduling/provider
boundaries stated in the receipt. Full Android compilation and original runtime
observers still apply to the delivering successor. A successful local ACK test
does not demonstrate five-second phone latency, profitable trades, or complete
service of the historical waiting population. Released retries can still wait
behind eligible first attempts; no capacity or timing target is relaxed.
