# 9310: recover the missing create proof after birth is already known

## Observed gap and source cause

The supplied 5.0.9307 report recorded 14 `LAUNCH_FACTS_WAIT_9275` deferrals and 14 `LAUNCH_FACTS_UNSEEN` waits in the lane-pocket evidence path. Those aggregate counts identify a missing-input path; they do not establish that any particular refused mint should have been bought.

At the reviewed 9309 source, `ChainConfirm8950.inputsOf8950` did not route the launch-facts cause. A generic call to `TokenBirthHydrator7441.request` could not close the gap: `hydrate` stopped as soon as a direct birth was known, and the pump coin record also ended the walk. The existing `recoveredCreate9289` decoder was reached only after the full mint-initialization transaction proof. A known birth with no authenticated creator/create receipt could therefore remain unseen without a targeted recovery route.

## Repair

`requestLaunchFacts9310(mint)` uses the existing birth executor, with its three workers, 256-entry newest-first queue, one in-flight ticket per mint, provider ladder, page budget and retry cooldown. It bypasses the birth-only shortcuts only when the explicit request still owes its create anchor. Ordinary known-age reads remain free of provider work.

`BirthHydrationRequests9310` promotes queued work in place. A request arriving after a birth-only pass started gets one continuation through the same executor. Identity-checked completion and eviction cannot remove a replacement request. A newer runtime generation is not consumed by an already-started older generation. Targeted workers check their live generation before beginning hydration and before the completion wake.

The recovery accepts only the requested signature's successful transaction that initialized the exact mint. Its untruncated, program-emitted CreateEvent must identify that mint and a creator; the transaction's chain time must be inside the launch hour. The fee payer, metadata, discovery time and a later trade do not supply a creator or a creation timestamp.

Once the create anchor exists, `LaunchFacts8840.needsCreateRecovery9310` delegates remaining opening-window evidence to the existing bounded `LaunchWindow9292` reader. An unavailable sniper percentage remains `NaN`. Entry thresholds, position size and exit behavior are unchanged. Missing/truncated logs retain the completed mint-init candidate so a permitted retry reads that exact transaction without repeating history pages; an ordinary age read does not erase that retained candidate.

The companion `ChainConfirm8950` change routes `LAUNCH_FACTS_UNSEEN` and `LAUNCH_FACTS_WAIT` to this API and preserves its existing queue and wake rules.

## Validation

The local JVM harness compiled the complete production `TokenBirthHydrator7441`, `LaunchFacts8840` and `BirthHydrationRequests9310`. It used the exact extracted production CreateEvent decoder and program-emitter selector. Android/app, transport and the asynchronous window reader were explicit test boundaries; no real provider or wallet was used.

**32 tests passed.** They comprise eight new repository tests, the seven retained birth-proof retry tests, two retained queue-order tests, four executable request/worker integration cases, and eleven retained source-contract checks for hydration closure, dormant pruning and concurrent key membership.

The integration cases demonstrated:

- A normal request with a known birth performed zero provider calls; the targeted facts request performed one oldest-first lookup and one exact transaction read, recovered the create anchor, and woke its mint.
- A pending sniper-window answer did not become a zero share and did not restart the creation walk.
- A response lacking the CreateEvent log respected cooldown. After cooldown, including an intervening ordinary age read, recovery retried only its retained transaction.
- A facts request arriving while the actual birth-only worker was paused survived the known-birth shortcut and recovered through the same queue.
- A queued targeted worker from the previous runtime generation performed zero provider calls. The separate coordinator test proved that an already-started older generation cannot swallow a new generation's request.

Wrong signatures, another mint, failed or status-less transactions, another program's event, truncated logs and old creation transactions supplied no launch facts. The prior source pins in `Aate8287DataDeliveryTest`, `Aate8346MarketEvidenceTest` and `Aate8144AdmissionTest` were updated to the new ticket ownership and targeted-proof contracts; existing queue and provider limits remain asserted.

`git diff --check` passed. Full Android compilation, device behavior, observed provider latency and the owner's per-mint trade outcomes require the release/runtime receipts; this local result does not establish that the phone now meets its five-second decision target or that a recovered candidate is profitable.
