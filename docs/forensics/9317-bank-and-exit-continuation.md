# 9317: bank completion, diagnostic fairness and exit persistence

## Delivering-source boundary

This continuation starts at accepted `0c639e355d159fa144c1f769ded30ce9835ca6ab` (5.0.9316, code 9816), tree `43440e082297d75f1bef979dbbc7e6cf7560906d`. The successor is 5.0.9317/code 9817. This document records source preparation; the successor needs its own complete Android, historical identity, signing, signed upgrade, runtime and accepted-artifact gates. Do not reuse the predecessor's results as successor acceptance.

The predecessor's exact Build 47746986396, release gate 146403028072 and Runtime 47746986151 passed. Actual required/full XML contains 4,682/11,544 unique methods, zero failures/errors/skips, all 366 requested methods including 22 new methods and all four retained 8488 methods. Accepted artifact 16029143837 contains 125,229,398 APK bytes with SHA-256 `bc4c9c3a7290b75e38ce56253e8b87cc66339115deae6463954c0078cffdd6ab`; the downloaded, verified and published hashes agree.

The signed API35 upgrade from the ordinary published 9315 artifact retained all 115 prior normalized preference/database filenames, the PIN and the original install time. The prior signed bootstrap had zero canonical events, so that upgrade does not establish migration of a nonzero historical canonical book. The separate API30 debug/PAPER restart restored 8,192 events. Its 143,159 ms functional witness, 41 identified committed PAPER tickets and seven device checks passed, but its pre-restart report still records 70% cumulative and 91% recent blocking GC. It replayed only 207 dataset rows, not the owner's 54,679-row corpus. Phone and economic targets remain open.

## New bank and what is recoverable

The new attachment is `aate_bank_9174_1796618195088_part1.zip`, 92,497,944 bytes, SHA-256 `147e1f005a1f30b49c2cbe21196859bc56189abaa45d75834b6f99ad8bd4d9ce`. It starts with valid ZIP local records but ends before its central directory. The exporter creates standalone parts; a later part cannot supply this part's missing tail.

A sequential recovery verified the CRC, compressed size and uncompressed size of 258 complete members, totaling 784,321,647 decoded bytes. The final `databases/error_logs.db` member starts at local-header offset 92,483,555; its deflate stream does not reach an end within the remaining bytes. Its incomplete decoded bytes were discarded. The uploaded bytes are unchanged. The final manifest and main journal/canonical databases are unavailable in the verified recovered population.

Forty-six complete automatic diagnostic files were recovered. Twenty-one captures explicitly identify version 5.0.9315 in one process, spanning 12:51:55.392 to 14:33:46.484 Brisbane on 7 December; runtime generation changes from 1 to 2. These captures are not 9316 phone evidence. Recovered execution rows have signatures but their SELL records lack a position ID and build identity. Match them by full mint and clocks, retaining the distinction between a chronological association and a canonical signature-to-position join.

The recovered data supplies new cases after the earlier 13:33:50.745 report:

| Case | Retained trigger/decision to executor | Executor to first send | First send to confirmation | Interpretation |
| --- | ---: | ---: | ---: | --- |
| ASTEROID later sale | 0 ms | 22,476 ms | 25,596 ms | Two submissions; the 48,072 ms execution/finality interval is separate from its earlier entry delay. |
| LAURA later CASHGEN protective sale | 59,658 ms | 4,925 ms | 3,246 ms | Broad retained-trigger handoff; the recovered records do not isolate queue, mark, balance or lease deferral. |
| Jesus chart-stop sale | 8,291 ms | 1,346 ms | 2,313 ms | A separate lot and exit owner; do not pool its delay with LAURA's. |
| SAT structure-break sale | 5,441 ms | 3,053 ms | 2,027 ms | Keep its own SHITCOIN setup, holding and stop identity. |

LAURA's later CASHGEN episode is distinct from the earlier TREASURY position. Its confirmation-to-terminal publication interval is 48,520 ms; terminal-to-Cortex acknowledgement is another 949,016 ms. Those clocks must remain separate from the 59,658 ms before the executor call. The token lifecycle record pairs the confirmed buy and sell signatures, while the episode supplies the position identity. The tracker net and the episode's after-cost value use different bases; complete proceeds reconciliation remains unavailable.

ASTEROID's exact position has recorded ExitProfile, CellAllocator, BotBrain and TradingMemory attribution despite absence from the recovered episode-trace population. Do not infer universal learning failure from a missing bounded record.

The last same-process automatic interval has 307,806 ms elapsed and a 283,307 ms increase in the approximate blocking-GC counter, about 92.04%. This is sustained pressure evidence, not attribution of LAURA's wait to a particular allocation leaf. Do not compare this interval as if it were the predecessor emulator's workload.

## N29 — publish only completed bank parts

The original `BankExport9174` inserts a visible MediaStore Downloads row before it writes the ZIP. Its legacy branch opens the final `.zip` filename directly. A reader can therefore obtain an unfinished archive. The original path also leaves an inserted row after output-open failure and can swallow a destination-close exception after ZIP finishing. These are reproduced source defects. An early copy, process termination and transfer interruption remain possible causes of the supplied incomplete attachment; the bytes alone do not select one.

Retrieved path history and actual source identify `07739b898c3ff47e8a58345b04438e6872dfde9a` (1 December 2026, 19:01:24 UTC) as the introducing bank-export commit containing all four faults. Later path change `db9eaefb58ff058b299467261e3991e51241b0c0` retains them, as does accepted 9316. This provenance follows the source, rather than inferring an introducer from a filename suffix.

The existing `Part` owner now owns completion and cleanup. Android 29+ inserts with `IS_PENDING=1`, closes the ZIP and destination successfully, then publishes with `IS_PENDING=0`. A failed open, write, finish, flush, close or publication removes the unfinished row. The legacy branch uses a hidden temporary file in the same app-owned Downloads directory and publishes through an atomic move only after successful close. No non-atomic fallback exposes a partial final name. Already completed earlier parts remain valid if a later part fails.

The original name/refusal/secret-scanning/SQLite snapshot contracts and part naming remain. The last part still carries the full manifest. The size wording now accurately says that parts target 150 MiB and that a whole large member can exceed the target. This is complete-part publication, not a claim that all app stores form one globally simultaneous snapshot.

Thirteen new behavioral methods exercise the real part owner and real ZIP streams, including Android pending/publication calls, failed opens and finalization, legacy visibility, successful CRC-readable output, rollover and the final manifest. All three existing 9174 methods remain unchanged. The separate-module host witness passes all 16 methods and compares the frozen original owner against the repaired owner: four original failures become four passes, and both retain their normal valid-ZIP control. Host platform adapters and the explicit Byte Buddy test agent do not replace Android CI acceptance.

## N30 — keep bounded captures useful under pressure

The original automatic capture writes waiting rows, then verbose decision episodes, then journal rows into one 384 KiB budget. New-bank captures repeatedly report 128 available journal rows and zero written. One capture writes 118 waiting rows and 229 episodes and reaches the byte ceiling without exhausting its time budget. Later captures consume the two-second deadline during upfront collection/health work and contain only the header, health, waiting summary and footer.

The repair stays in the existing automatic-capture and payload owners. Journal receipts get first use of half the remaining payload; waiting and episode groups share the rest and unused capacity is reclaimed in bounded rounds. Source snapshots are lazy and checked against the same cooperative deadline. The same total byte, time and disk bounds, original record serializers and source clocks, redaction and separately authorized remote delivery remain. An unavailable sample is explicitly not sampled, not an invented empty population. A row larger than the entire remaining capacity is omitted without hiding later small rows. A row deferred only by its initial share pauses that source and resumes in its original order. The footer separately counts considered, deferred, unvisited and unwritten rows.

The actual original and repaired capture owners were compiled separately against the same deterministic source ports. The capacity workload combines 128 recovered journal rows from a 9309 capture with 118 waiting rows and verbose episodes from a 9315 capture; it is deliberately a cross-capture pressure fixture, not a fabricated current-session journal. The original writes 0/128 journal rows, 118 waiting rows and 229 episodes in 391,482 bytes. The repaired owner writes all 128 journal rows with byte-for-byte serializer/order parity, all 118 waiting rows and 138 episodes in 392,496 bytes, below the unchanged 393,216-byte cap. The reduced episode sample is explicit.

A controlled 2.2-second health snapshot causes the original to write no journal rows. The repaired owner retains all 128 before that optional snapshot and reports the waiting/episode populations as unknown and not sampled because the time budget was reached. The final witness records a 282 ms overrun; this is a host workload observation, not an Android scheduling bound. Thirteen new behavioral methods and thirteen retained serializer/consent/local-file methods pass. The existing Python diagnostic reader accepts all four original/repaired captures unchanged. Independent review found and corrected deferred-row order and deadline-accounting edge cases; their targeted controls pass. The exact current footer's conservative bound is 1,774 bytes within its unchanged 2,048-byte reserve.

The two-second budget controls subsequent work; it cannot forcibly cancel a Java monitor acquisition already blocked in a snapshot owner. Keep actual elapsed time and deadline exhaustion visible. A saved bounded sample does not establish complete session history or prove that an omitted trade never occurred.

## N31 — lifecycle persistence must not block sell handoff

`Executor` calls `TokenLifecycleTracker.onSellPending` before acquiring the close lease. The original `onSellPending` and `saveToDisk` synchronize on the same object; the latter holds that monitor during complete JSON serialization, file writing and logging. Protective requests can block behind unrelated persistence. This independently reproducible ownership defect is not an attribution of the entire observed LAURA delay.

The same owner's scheduling path clears its dirty flag before saving and suppresses scheduling while the current job remains active. A mutation arriving while that save is active can remain dirty without a successor save until another mutation arrives. A direct `writeText` can also truncate the previously durable file before a failed write completes. These related persistence obligations must be repaired together, preserving the existing schema and debounce rather than adding a competing writer.

The existing worker now takes a detached state snapshot under the short state monitor and performs serialization, storage and logging outside it. Revision and written-revision counters retain work that arrives during a write; completion rechecks pending work before retiring scheduling ownership. The original five-second debounce and a single ordered writer remain. Mutable sell-signature lists are copied with each record so later partials cannot mutate an in-flight snapshot. A complete sibling temporary file is flushed through `FileDescriptor.sync()` and renamed over the prior file; failed writing/publication leaves the previous valid file and the outstanding revision available for retry. This does not claim directory-fsync protection against sudden power loss.

Seven new actual-owner methods and all eight retained lifecycle methods pass in the separate-module host harness. The identical seven new methods against frozen accepted 9316 produce four intended failures: a protective mutation cannot progress behind the blocked persistence monitor, concurrent mutations time out, a failed scheduled write has no automatic retry, and an injected real half-stream write truncates the prior JSON from 649 to 341 bytes. The repaired owner passes those controls. With the actual save path blocked at its Android directory boundary, protective mutation and metadata reads finish, a second revision persists without another mutation, and only one persistence worker owns publication. Schema restoration, HZaq's two partials/final sale, Unknown versus Zero, re-entry and purge controls retain their behavior. The blocked-boundary witness proves lock ownership; it does not measure how long a particular phone write blocked.

## Preservation and acceptance

Carry all 115 predecessor current audit IDs, all 47 numbered historical rows and all 30 locked-rule objects unchanged. N29–N31 extend the register to 118 current IDs. Do not close original OPSEC/FOLD, armed-window, runner, all-lane, migration, GC or economic targets from this source work.

The HZaq purchase/two-partial/final-sale accounting, exact lot/generation/mode ownership, remaining raw quantities, Unknown versus Zero, original armed-event deadlines and distinct no-quote/missing-pool/deferred-safety causes remain binding. No trading gate or risk threshold is loosened by these repairs. The only workflow extension is the required `Aate9317` test selector; all predecessor selectors, the historical baseline/comparator and release gates remain.

The three local owner selections execute 57 distinct methods: 33 new and 24 retained, all passing. Their complete-owner frozen counterexamples, cross-module compile commands, input provenance and host boundary limitations are retained in the private investigation receipts. The changed-source checks pass for locked rules, newly introduced dead declarations, return telemetry, static receivers, patch rot, Kotlin expression returns, block-comment balance, qualified references and clean diff formatting. These checks do not replace the complete Android gates.

Final SHA-256 identities for the delivering owners are:

| Owner | SHA-256 |
| --- | --- |
| `BankExport9174.kt` | `330ef0996326ef7e04e8f4960135f1070407f38569eff140fe950e43247f87cb` |
| `AutoDiagnostics9302.kt` | `7de0c7eff97b14de8ac5b635059a25d34ea975735c5373271dee682db945ed0a` |
| `DiagnosticsPayload9302.kt` | `dcec3832e0e4e4035d694b8dd2345586604e110e0ba968c4d8a11465aeed796a` |
| `TokenLifecycleTracker.kt` | `77ef11995cd3e1dfd880e3a233f79dc292224c805be74fee5fd2eab339ee5cea` |

The delivering successor still requires its own full Android and artifact acceptance. A completed replacement bank, current installed build and full position/stage evidence are needed to close the device-level cases. The user has been asked once to resend completed part 1 and any other parts; recovered complete members remain useful while that is outstanding.
