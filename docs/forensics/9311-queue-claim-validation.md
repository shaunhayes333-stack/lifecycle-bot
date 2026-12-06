# 9311 bounded-queue claim recovery — independent review

Baseline: `ac936754eec89060e7960e0cbff263e8549ccaf2` (5.0.9310).
This review covers the metadata disk loader, LP-pull watcher, background venue prewarm and signed-transaction echo.
It establishes specific source/submission behavior, not observed saturation frequency or phone/trading acceptance.

## Confirmed defect and preserved behavior

Each reader claims its mint, pool or signature before submitting a background task. `DiscardPolicy` silently returned
when its bounded queue was full. The task neither ran its `finally` cleanup nor threw into the submission cleanup,
leaving that identity permanently marked in flight. The same identity could then be suppressed on subsequent attempts.

The production queues now reject explicitly with `AbortPolicy`, so their existing owner cleanup can release that
unqueued claim. The optional echo handles rejection locally and counts it; its primary signed transaction remains
owned by the existing send/confirmation machinery. No executor uses caller-runs as a fallback for these submissions.
The LP watcher keeps its existing ten-second read cadence. Unknown venue/liquidity state remains unknown; a rejected
read is not a safety proof or a confirmed transaction.

All four normal saturation paths were reviewed for claim ownership: the rejection handler cannot run the task, and
the claimed identity prevents a newer submission for the same identity until cleanup releases it. Accepted tasks
retain their existing single-flight ownership and `finally` release. The echo retains the identical signature, signed
bytes and `inFlight8009` entry throughout rejection and retry.

## Additional review findings corrected

1. **Test isolation:** an older emergency-priority regression deliberately leaves sleepers on the shared prewarm
   executor. A new test requiring that shared queue to start empty could fail or interfere with unrelated tests.
   `StopLatencyCore8153.newBackgroundLane9311()` constructs the production settings; the saturation test uses a fresh
   instance and closes it. The live singleton uses the same factory. Thread count, queue capacity and priority are
   unchanged.
2. **Unexpected echo submit failure:** handling only `RejectedExecutionException` left the signature claimed when a
   thread factory failed. A controlled `IllegalStateException` reproduced this precisely. Cleanup now releases the
   claim and rethrows the same original failure; it does not swallow fatal/unexpected errors or count them as normal
   queue rejections.
3. **Failure after enqueue:** `ThreadPoolExecutor` can enqueue a task before attempting to create a replacement worker.
   A failed worker start then leaves the task queued. Clearing the claim alone permits a later retry alongside the
   orphaned task. The echo now retains its exact `Runnable` and removes only that unstarted task before releasing the
   claim and rethrowing. The test verifies unrelated queued work survives.
4. **Failure-path test cleanup:** a failed assertion must not restore/start the executor's workers while the deliberately
   unstarted signed-byte fixture remains queued. The failure cleanup shuts down/drains the private executor first.
5. **Metadata worker timeout:** the metadata executor also allows its core worker to time out. Its worker-start failure
   could leave an orphaned queued read, so it now retains/removes the exact submitted task as well.
6. **Concurrent dequeue:** removing an unstarted task can lose a race to another worker. Metadata and echo now use an
   atomic pending-to-running/cancelled handoff. Failed submission cancels and releases only a pending task; a running
   task retains its claim until its own `finally`. A cancelled task already dequeued by a worker does no provider work
   and cannot release a later request's claim.

## Local behavioral validation

The local harness compiles complete production `LpPull8926`, `StopLatencyCore8153` and `SellRouteVenueProbe8144` files,
plus the exact metadata-loader and wallet-echo field/method sections extracted from their owners. Constructor/platform,
SQLite and transport dependencies are explicit local boundary adapters. Each provider boundary increments a counter
and throws if reached. This does **not** replace full Android compilation or testing of actual Android/crypto
constructors; the release CI runs the repository test against the application.

The repository `Aate9311QueueClaimRecoveryTest` exercises the real bounded executor/submission/claim behavior:

| Variant | Result | Boundary calls |
| --- | --- | ---: |
| Baseline discard policies and echo method | 6 tests, 6 expected failures | 0 |
| Explicit rejection, before unexpected-submit cleanup | 5 tests, 1 worker-start claim failure | 0 |
| Claim cleanup without exact queued-task removal | 6 tests, 1 orphaned-task failure | 0 |
| Metadata post-enqueue failure before its correction | 7 tests, 1 orphaned-task failure | 0 |
| Final repository queue/submission lifecycle | 7 tests, 0 failures | 0 |

The four saturation tests hold every worker, fill its queue, make repeated same-identity requests, check released
claims, free one queue slot, verify successful requeue and verify accepted work still deduplicates. All unstarted
requests are removed before releasing the held workers. The two worker-start tests cover failure before enqueue and
failure after enqueue; both preserve exact signed identity, original exception propagation and a subsequent retry.
The post-enqueue tests also protect an unrelated queued fixture from removal.

Four additional concurrent-dequeue cases run the exact extracted metadata and echo submission owners. For each owner,
one case lets the task reach a controlled provider boundary before worker creation throws: its claim stays owned while
running, duplicate submission is suppressed, and its own completion releases the claim. The other lets cancellation
win after dequeue, starts a new claim, and then invokes the old task: it does no provider work and leaves the newer
claim intact. All four pass. The running cases deliberately reach a blocked local boundary adapter; none issues an
external SQLite, RPC or transaction request. These cases do not use the Android/crypto constructors, which are checked
by the repository suite in release CI.

The local receipts and prepared source hashes are retained under `validation/queue9311` in the active repair workspace.
The release receipt must record the final Android test result for these exact sources. No live queue pressure, new
fill, profit, or restored phone response time is inferred from this harness.
