# 5.0.9311 — Copy intake, exact entry identity, and whole-position outcomes

## Status and boundary

This is a continuation of the 9310 audit at baseline `ac936754eec89060e7960e0cbff263e8549ccaf2`. The supplied OMNI, OPSEC, PQSB, FOLD, and HZaq observations remain **9309 evidence**. They do not establish behavior of either 9310 or 9311. The OPSEC protective-exit handoff and armed-launch dispatch repairs have separate reports.

The Copy changes have production-source JVM coverage and a reproduced baseline failure. They still require the complete Android build and a fresh installed-build observation before an operational audit item can be closed. No claim of guaranteed profit or elimination of every defect follows from these tests.

The work preserves entry selection, source enablement, safety proof, quote and pool-mapping requirements, position size, send behavior, and the existing wallet auto-pause threshold. It repairs observation delivery and outcome identity. Existing Copy wallet history remains intact; its historical mode provenance cannot be reconstructed from the old aggregate alone.

## Defects and owner changes

| Boundary | Baseline failure | 9311 behavior |
| --- | --- | --- |
| Wallet event → token row | A callback could run before its token row existed, with no durable obligation to service the observation after publication. | A bounded handoff retains the original observation through protected intake, token publication, and the normal pipeline lease. A scheduled wake alone does not acknowledge it. |
| Concurrent feed observations | Duplicate checks and list mutation were unsynchronized. A first repair also exposed out-of-order wall-clock reads before the reservation lock. | A short reservation lock uses monotonic time for the existing 30-second duplicate window. The callback retains its original wall-clock observation time. |
| Callback → wallet state | The callback restored `tracked.copy(lastSeenMs = now)` after returning. Outcomes written while that callback waited were overwritten by its stale wallet object. | `computeIfPresent` updates only the latest wallet's last-seen field. Canonical outcome totals have their own durable owner. |
| Intake reporting | A returned callback was always counted as a created candidate, including suppressed callbacks. Copy displays also used fill-like counters for signals. | The callback supplies its actual disposition, including stopped or disabled states. Observed signals and exit requests are named as such. |
| Copy entry ownership | Only the paper entry path stamped the transient `Position.copyWallet`, using the mutable current AutoMode wallet. Live fills lacked equivalent durable attribution. | The original signal is frozen into the exact execution intent and immutable entry snapshot. All four entry writers carry it. |
| Sell → wallet outcome | A per-sale hook read the mutable current position and could credit partial sells as independent completed trades. | `CopyTrade9311` consumes an eligible canonical terminal envelope and the immutable snapshot for that same position. One whole-position outcome is credited once. |
| Pending live fill | A volatile mint-keyed binding was consumed on first read. Restart lost it; a later attempt on the same mint could replace it. | The reserved canonical position ID owns a durable pending binding. Exact position, mint, mode, candidate version, and attempt identity are validated. Reads are replayable within the original expiry. |
| Evidence read failure | Treating an unreadable record as an empty slot would allow a replacement attempt or zero-history aggregate. | Strict reads distinguish absence from malformed or unavailable evidence. Original bytes survive; the affected wallet or binding is deferred. |

The old per-sale hook, mutable AutoMode attribution reader, unused `Position.copyWallet` property, and its paper-constructor assignment were removed. `PositionPersistence` explicitly maps its DTO and JSON schema and never stored that field; no Position serializer, reflective consumer, or export contract uses it. The unrelated `Trade.copyWallet` field remains unchanged. Supersession comments identify immutable entry evidence as the replacement owner. The unused singleton pending-lookup wrapper was also removed after completion consolidation; the pending book's exact-position lookup remains active.

## Observation lifetime and entry identity

`CopySignalHandoff9311` keys observations by full mint, runtime generation, and PAPER/LIVE mode. It holds at most 128 entries. Unserved observations keep their first deadline; later observations do not extend it. An acknowledged entry may retain attribution until expiry, but a served entry can be evicted to make room for a new unserved obligation. Generation and mode reads never prune another context's valid observation.

The 60-second window is measured from the original observation, with only the remaining interval converted to a monotonic deadline. Stale, future-dated, blank, or expired observations are rejected. A saturated handoff retains existing obligations and leaves the established merge-queue fallback in place.

`BotService` retains the existing four-slot asynchronous protected-intake limit. Token publication wakes the exact pending observation. The normal supervisor can pick it up when an event worker cannot obtain a slot. Handoff acknowledgement occurs only after the actual per-mint pipeline lease or canonical held-position routing.

The synchronous token pass runs inside `CopySignalAttribution9311.withSignal`. A nested pass restores the previous scope on exit. `capture` checks the mint, mode, candidate version, and original expiry, then creates immutable evidence containing:

- originating wallet and full mint;
- original observation timestamp and signal sequence;
- runtime generation and PAPER/LIVE mode;
- candidate version of the sealed intent.

The normal and fallback `ExecutionIntent` constructors carry that evidence. The paper, verified live, pending-promotion, and protective-landed entry writers preserve it in `EntryStrategySnapshot6450`. A delayed callback reads its own sealed intent, not whichever wallet or mode happens to be current later. A legacy entry without this evidence remains unattributed; the repair does not invent historical Copy ownership.

## Durable outcome transaction

`CopyOutcomeLedger9311` uses the offloaded `copy_outcomes_9311` namespace. Its position receipt key is `position:<MODE>:<positionId>`, and its aggregate key is `wallet:<MODE>:<wallet>`. One synchronous transaction writes both the exact receipt and the updated wallet aggregate. The receipt includes the immutable Copy evidence and canonical whole-position realized P&L.

The canonical consumer acknowledges only `APPLIED` or an exact durable `DUPLICATE`. A conflicting receipt is explicitly excluded instead of changing prior history. Missing attribution, wrong identity, nonterminal events, and ineligible economics cannot become results. Storage failures return `RETRY`.

`commit(false)` needs special handling: Android preferences may have changed their in-memory values before returning failure. The ledger retains the exact pending receipt-and-total transaction and retries it before reading that memory or accepting another result. It updates the displayed aggregate only after the commit succeeds. A failed write therefore cannot become an acknowledgement merely because its receipt appears in memory.

New PAPER and LIVE aggregates are separate. Existing legacy totals remain unchanged and are projected together with only the current mode's new outcomes. A corrupt or unavailable aggregate is explicitly marked unavailable; that wallet's Copy evaluation is deferred. Its watchlist membership and legacy history remain present, healthy wallets continue, and board cleanup does not treat unavailable performance as a nonpositive result. Summary statistics report the unavailable-wallet count separately.

`OffloadedPrefs8501.ofStrict9311` and `readStringStrict9311` are opt-in for this chain. Existing fail-soft callers retain their previous contract. A failed database open cannot create a second empty Android-preference outcome history. The new namespace is included in the explicit offload set, so receipt history does not become one growing resident Android preference map.

## Pending identity and restart completion

`LivePendingAttempt7868` now delegates to `PendingAttemptBook9311`. The durable key is `pending_live_attempt_9311:<positionId>` in the existing immutable execution-evidence namespace. This record describes a reserved attempt; it is **not** a filled entry snapshot and does not create or promote a position.

The resident index is capped at 500 rows. A repeated notification keeps the first frozen entry and clock. Another attempt, mint, lane, or candidate version cannot replace that position's binding. A stored row with invalid JSON, a wrong position identity, a non-object entry, or malformed Copy evidence blocks replacement and retains its original bytes. Read errors also block replacement. Missing evidence stays missing.

The existing 30-minute lifetime remains tied to the original pending notification. A read neither consumes nor extends it. If persistence fails, a resident binding can retry the same write; durable rows can be restored after process restart. No latest-mint fallback is used.

Wallet promotion supplies the exact reserved position ID. The former promotion-completion block is now one idempotent helper. Recovery also checks an already-open canonical LIVE position for a missing entry snapshot before skipping held mints. This closes the restart interval where canonical promotion committed but the entry snapshot had not yet been written. The helper uses only the saved binding for that exact position and the canonical entry price. It does not infer a strategy from current token state or promote an additional position.

This coverage is bounded: it does not establish successful recovery after the original 30-minute binding lifetime or under every Android process-lifecycle interleaving. Those remain matters for device observation, not claims inferred from a JVM replay.

## HZaq arithmetic preservation control

The sanitized control uses the historical HZaq buy, two partial sells, and final sell. Full identity, source-file hashes, original position ID, and row joins remain in the private validation manifest. The public test uses a synthetic wallet and mint; it does not assert that the historical trade was Copy-owned.

| Leg | Raw token quantity | Recorded proceeds (SOL) |
| --- | ---: | ---: |
| Buy | 89,183,588,923 | Entry basis 0.051700 |
| First partial | 22,295,897,230 | 0.018493021 |
| Second partial | 16,721,922,923 | 0.013854049 |
| Final sale | 50,165,768,770 | 0.037523330 |
| All sales | 89,183,588,923 | 0.069870400 |

The three sale quantities exactly exhaust the original position. Their proceeds produce approximately **+35.14584%** on the recorded 0.051700 SOL basis before separately accounted charges. This is consistent with the user's rounded 0.069870 SOL and +35.15% description.

The canonical terminal record reports **0.0178869 SOL**, approximately **+34.597485%**, as its whole-position result. The test preserves that result as the canonical learning input. It does not substitute the final sale's isolated 0.008442079999528992 SOL result or either earlier partial. The raw journal-leg sum and the rounded CSV differ by 0.0000004 SOL; consequently the difference to the canonical net is 0.0002835 SOL using the raw legs and 0.0002831 SOL using the rounded CSV. The repair does not manufacture a fee formula to erase that reporting distinction.

## Verification

At the Copy source freeze, the local JVM suite passed **32/32 tests**: nine handoff tests, fourteen outcome/attribution/recovery tests, three actual-engine concurrency tests, five existing launch-evidence tests, and one existing smart-money accounting test. The source owner files compiled in full are `CopyTradeEngine`, `CopySignalHandoff9311`, `CopySignalAttribution9311`, `CopyOutcomeLedger9311`, `LivePendingAttempt7868`, and `SmartMoneyBridgeHealth7422`. Entry/envelope models, entry JSON codecs, and `promotedEntrySnapshot7871` use verbatim production bodies. Android preferences, networking, and unrelated application services have explicit boundary adapters.

Coverage includes concurrent duplicates, a delayed callback while twenty results arrive, exact generation/mode separation, original expiry, full handoff capacity, partial exclusion, duplicate final receipts, separate re-entry positions, restart, conflicting receipts, failed commits that alter memory, both directions of PAPER/LIVE isolation, preserved legacy history, nested evidence scopes, wrong identities, malformed durable bindings, unreadable aggregates, and recovery after promotion before snapshot completion.

The promotion interruption test invokes the production pending-book completion path with the original durable binding, interrupts its snapshot-write boundary after the canonical promotion is already complete, recreates the pending book from disk, and resumes the exact entry. It then passes that decoded entry to the actual Copy terminal consumer and ledger. The resulting whole-position outcome is applied once and remains a duplicate after another ledger restart. A source-order assertion verifies that wallet recovery invokes this completion before its already-held-mint skip. The test does not claim to execute the complete Android wallet-recovery service.

The independent baseline replay compiles the actual 9310 `CopyTradeEngine`, with only its class name changed so it can coexist in the harness. Its delayed callback test fails as expected: **20 recorded outcomes before callback release become 0 afterward**. The repaired production engine passes the corresponding preservation test. That counterexample is an observed baseline defect, not a hypothetical race.

The production `OffloadedPrefs8501` owner also passed **42/42 SQLite-boundary tests**: 37 existing persistence/read tests and five new strict-evidence tests. These cover absent versus empty strings, opaque bytes, read failure and retry without mutation, wrong type, SQL null, unknown type, pending apply/removal, and large Unicode/NUL content. The strict-read tests leave existing fail-soft readers unchanged.

The two existing pending-binding suites, `Aate7869SpecialistExecTest` and `Aate7871EntryShapingTest`, now use the actual pending book with an explicit persistence boundary rather than relying on an initialized Android singleton. Their source pins follow the exact reserved-position completion path. The complete Android suite, full BotService/recovery execution, build artifact, installation, and new live trade timelines remain separate release gates.

Private validation artifacts: `validation/copy9311/results.txt`, `validation/copy9311/baseline/results.txt`, `validation/copy9311/source_manifest.json`, and `validation/copy9311/hzaq_join_manifest.json`. No private diagnostic archive or transaction signatures are added to the repository.
