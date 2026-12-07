# 9325 curve-frame handoff atomicity

## Defect and scope

The frozen 5.0.9324 owner `LatestFrameQueue9320` performed a failed
`LinkedBlockingDeque.offerLast`, `pollFirst`, and replacement `offerLast` as
separate queue operations. At capacity, a consumer could remove a frame after
the failed offer. The producer still removed another frame using the stale
full result. This unnecessarily discarded a valid frame even though the
consumer had already made room.

A controlled run of the actual frozen owner used capacity 2 and frames 1, 2,
and 3. It paused the producer immediately after its full offer failed, consumed
frame 1, then resumed the producer. The frozen owner counted one eviction and
retained only `[3]`; the required retained frames were `[2,3]`. This is a
source reproduction, not an assertion that a particular missing phone frame
was lost by this race.

The latest supplied diagnostic is build 5.0.9323, process
`a9b293ac-eab4-4467-b21a-8bf0c56bcd0a`, session start `1796651019974`,
capture `1796651980877`. It shows severe runtime pressure. It does not
instrument the interleaving above. R06 and D06 therefore retain their original
phone coverage, latency, transport and allocation closure requirements.

## Repair

The queue now owns an `ArrayDeque` behind one `ReentrantLock` and an
availability condition. Capacity observation, necessary oldest-frame eviction,
eviction accounting and insertion form one atomic write. A consumer that
already freed capacity preserves every remaining frame. A consumer arriving
during replacement sees the complete replacement. `take` remains interruptible
both while acquiring the lock and while waiting for data.

The production capacity remains 4,096. The existing newest-frame overload
policy, FIFO order of retained frames, exact eviction counter, original frame
payload and arrival timestamp, single downstream worker and all parser/feed
acceptance rules remain unchanged. Positive-capacity validation and rejection
of null before mutation are preserved. No feed subscription, history,
admission limit, trading threshold or stale-evidence window changes.

## Behavioral verification

The three retained `Aate9320FrameQueueTest` methods and six new
`Aate9325FrameHandoffAtomicityTest` methods were compiled with the actual owner
and run using JUnit 4.13.2. The frozen owner fails the atomic replacement test;
the repaired owner passes all 9 methods.

The new tests cover controlled replacement/consumer interleaving, 1,000
already-freed-capacity iterations with zero evictions, interruptible empty
reads, wake-up with unchanged payload/time, invalid capacity and null-frame
failure atomicity. The retained methods exercise overload FIFO, eight
concurrent producers with exact drop accounting and immediate consumption.

The independent frozen-owner probe additionally establishes the unnecessary
eviction itself. The committed atomicity test observes the actual eviction
callback rather than depending on the private queue implementation. Its
timeout establishes that the consumer cannot enter the half-completed write.

These host concurrency results are source evidence. The exact integrated
Android build, complete historical suite and fresh phone queue/transport
capture remain separate acceptance gates. No reduction in phone frame loss,
GC, decision latency or improvement in profitability is claimed here.
