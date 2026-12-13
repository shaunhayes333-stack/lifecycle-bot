# WXMRyRZh unmanaged-inventory audit and local correction

**Date:** 13 December 2026, Australia/Brisbane. **Scope:** read the requested reports, audit current main, prepare a local additive correction and regression evidence. **Publication:** none. No wallet transactions, signed messages, GitHub writes, CI dispatches, code push or APK installation were performed.

**Audited base:** `c28d35808f29143007da325c9a78e0835b72e8f0`, latest main when retrieved and checked again after the production source freeze, version 5.0.9465. **Installed report:** 5.0.9464 at `f08f4a024`. The `9466` suffix identifies this local repair's helpers and tests; the application version is unchanged and this is not an accepted release.

## Finding

The warning and recovery worker use inconsistent evidence. The coverage guard can convict a tracker display remainder, stale quantity, another wallet's cached snapshot or a snapshot paired with another read's completeness flag. Recovery correctly refuses several of those inputs. A separate fill-lot path can re-add a remainder previously classified as route-refused dust. The no-proof path then releases its minute lease, does not record a per-target result, and can repeat without an adoption or protection.

Those are reproducible source defects. **The available exports do not establish which mechanism explains the current WXMRyRZh warning.** They do not contain the candidate's current owner-bound raw balance or the live tracker record. Clearing the warning by assuming dust, inventing an OPEN position, or marking a holding sold would be unsupported.

The local correction reconciles these evidence choices and exposes the reason for each attempted heal. It does not change transaction execution, cost basis, realized economics, exit policies or current inventory on the phone.

## 1. What the reports establish

The six complete reports were retrieved and searched. Their counters are session observations; they must not be added or assigned to a particular mint without a per-mint join.

| Report | Installed build | Kicks | Adopted | Protected | Warning population | Source lines |
| --- | --- | ---: | ---: | ---: | --- | --- |
| aate_pipeline_20261128_030732_916.txt | 9060 at f66a21ccd | 25 | 1 | 1 | Four prefixes including WXMRyRZh | 1481, 1482 |
| aate_pipeline_20261128_200906_374.txt | 9063 at c0d9d56f7 | 37 | 0 | 0 | Three prefixes including WXMRyRZh | 1437, 1438 |
| aate_pipeline_20261206_175351_571.txt | 9296 at 0065b1ec8 | 58 | 0 | 0 | 3NZ9JMVB and WXMRyRZh | 1507, 1508 |
| aate_pipeline_20261206_191727_256.txt | 9298 at 89bfb698b | 48 | 0 | 0 | 3NZ9JMVB and WXMRyRZh | 1496, 1497 |
| aate_pipeline_20261206_222625_208.txt | 9301 at 8e02171af | 40 | 0 | 0 | 3NZ9JMVB and WXMRyRZh | 1460, 1461 |
| aate_pipeline_20261213_043237_003.txt | 9464 at f08f4a024 | **44** | **0** | **0** | WXMRyRZh alone | 1780, 1781 |

The latest report is 806,493 bytes and 3,828 lines, SHA-256 `abfda3e7c0b8c04f2b629b7d3191599b94ed0ab6effe249dbdf39fa470290057`. Lines 31–33 identify capture time 04:32:34.920 and uptime 1,370 seconds. Line 1780 has no `lastHeal` completion field. Line 1781 reports four protective inventory entries and no funded quarantines; these are not four protections of WXMRyRZh. The two literal prefix occurrences are lines 1229 and 1781.

The report's examined-row reconciliation is 11/11 with no mismatch (line 1226), but it separately flags unresolved wallet inventory (line 1229). Its chain-reconciliation section identifies four matched lots, six chain mints and two unnamed OWNER_UNOWNED entries (line 1008). None of those aggregates identifies the target's quantity or proves that it is dust. The four detailed matched holdings at lines 1010–1013 are QEPE, SB, CHAR and ADAM.

The pasted trade CSV contains no target-mint row. Its unrelated losses, partial sales and recovered BTC position do not establish ownership, current balance or the heal failure for WXMRyRZh.

### Historical identity and accounting evidence

Historical discovery data and a 9 December bank identify the candidate `WXMRyRZhsa19ety5erZhHg4N3xj3EVN92u94422teJp`, XMR / Monero. This is a historical full-mint candidate; the report's eight-character prefix remains insufficient execution identity.

The bank `aate_bank_9174_1796750365127_part1.zip` has SHA-256 `73c8667c735c95c0ca0b9edb6e80edda2fbd690be335c55bf58cd0d905402ed6`. Its token metadata records decimals 12. Its 20 exact-mint trade-history rows are all PAPER_SIMULATED: nine buys, two partial sales and nine sales. Their nine-decimal paper scaling must not be used as live wallet quantity evidence.

The learning database also retains two historical LIVE_PROTECT terminal records, with position suffixes `1pAcVq6Rr3` and `m8huH3rxsq`. They are labeled LIVE_RECONCILED / CRYPTO_SPOT and explicitly `NO_CANONICAL_SELL_SLICES`, with blank economic-event IDs. They prevent a claim that the mint was never associated with live protective ownership. They are not current balances or authoritative signed sell receipts.

The bank manifest excludes `host_wallet_token_tracker.json` (line 10), `wallet_token_memory.json` (line 15), and `wallet_ledger_8860.bin` (line 274) as NAME_SENSITIVE; current `economic_events_6486.ndjson` is excluded at line 3. The bank is explicitly `export_complete=false` at line 573. These omissions explain why neither a current dust finding nor a current funded-inventory finding can be made. They are not bypassed by this investigation.

Exact source hashes, original file IDs, the paper/live separation and the scoped database extracts accompany this audit in the evidence manifest.

## 2. Exact source faults on the audited base

Paths below are relative to the repository. Line numbers in this table refer to the immutable audited base, not the edited tree.

| Defect | Base source reference | Consequence |
| --- | --- | --- |
| Unbound wallet/completeness read | `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/sell/LiveBuyAdmissionGate.kt:382`, `:401` | The guard reads an unscoped map, then a separate global completeness flag. Another owner or read can affect the verdict. |
| Display quantity overrides raw tolerance | Same file `:385`, `:421`, `:503` | Positive UI can convict raw=1 although recovery and protective ownership reject quantities at or below one raw atom. |
| Old tracker amount outranks current complete evidence | Same file `:497` | A funded quarantine covering the actual current balance can falsely appear under-covered. |
| Dust re-added by another provenance source | Same file `:434`, `:454`, `:466` | The tracker/quarantine exemptions do not consistently apply to an old active fill lot. A new exemption must not hide later inventory. |
| Scheduled batch counter mistaken for completed heal | `.../engine/LiveCanonicalRecovery6686.kt:290` | Kicks count a due batch before asynchronous execution, not a completed per-mint balance check or an adoption. |
| No-proof early return releases throttle and omits result | Same file `:316` | Ordinary missing/terminal evidence can repeatedly trigger work; `lastHeal` remains absent. |
| Silent worker failures | Same file `:346` | An exception can leave the same zero-result symptom without its cause. |
| Raw/proof disagreement is deliberately rejected downstream | Same file `:245`, `:384`, `:434`, `:882`; `.../truth/CanonicalPositionAuthority6441.kt:1421` | Recovery's proof and minimum-raw rules must be preserved, not weakened to match an incorrect warning. |

The complete patch retains the original helpers and callers. It uses the existing WalletAccountCache.Evidence, canonical protective inventory, tracker, manual-ownership registry and fill-lot ledger rather than introducing an alternative inventory authority.

## 3. Correction behavior

### Coverage evidence

`currentWalletEvidence9466` reads the existing immutable Evidence object and requires the requested owner, a positive read-start clock and the unchanged five-second coverage freshness window. Completeness comes from that same object. A different owner's observation, future clock or expired snapshot cannot prove absence.

`quantity9466` gives a complete current read authority over historical tracker raw and display UI. Partial reads remain lower bounds: an absent mint, explicit zero or smaller quantity cannot erase unresolved tracker risk. Missing/zero tracker raw with positive UI remains unresolved even if a partial read provides a small positive lower bound. No raw quantity is manufactured from a Double.

An exact one-raw-unit remainder is labeled ATOMIC_REMAINDER and follows the existing recovery/protective-owner tolerance. This is not a new dollar threshold or a claim that one UI token is dust. The same label with TRACKER_UNVERIFIED is not a current chain verification. Quantities greater than that existing raw tolerance remain subject to ownership and coverage checks.

### Route-refused dust

The existing tracker-only exclusion remains. The new fill-lot exemption is deliberately narrower than a mint-level dust label. It requires a fresh complete owner-bound balance within a retained canonical DUST_UNROUTABLE raw bound, matching both tokenDecimals and quantityScale, within the existing six-hour retry interval, and no later or unknown fill-lot timestamp or later tracker buy. A non-dust tracker, larger balance, stale stamp, missing durable bound, unknown quantity or scale mismatch retains the unresolved risk.

This matters because wallet refresh mutates tracker raw while leaving its CLOSED_DUST_UNROUTABLE label. The refreshed amount cannot be presented as the amount originally refused by the route. Old dust also cannot hide a smaller later purchase of the same mint. The existing never-sold journal-backed bot-buy exception remains eligible for recovery.

The recovery engine's historical mint-only route-dust lease is not erased merely because tracker metadata changed. If that lease still prevents recovery, the result says ROUTE_DUST_RETRY. This patch does not claim to reconstruct missing original stamp provenance.

### Recovery scheduling and outcomes

The existing lease map now checks and reserves a due target atomically, deduplicates full mints, prunes expired reservations and retains current reservations at capacity. Ordinary unknown-proof failures keep their minute lease. Only the established fresh bot-buy indexing race can release its own reservation for an immediate retry. Capacity waiting is explicit and never treated as successful healing.

The asynchronous worker captures the owner, checks it at processing boundaries and validates explicit targeted proofs against the exact owner, full mint, raw amount and original clock. Supplied wrong-owner proofs are also refused at the recovery check used by the canonical under-lock owner. The existing null-proof never-sold protective fallback is retained; it is not promoted into a fabricated fresh wallet proof or a priced OPEN position.

The old kick/adoption/protection counters remain. Finished and failed batch counters are added. A bounded 16-target diagnostic record reports actual branch outcomes, full mint, raw/decimals, original proof source/owner/clock and tracker metadata. It is read only by diagnostics. No balance or execution authority consults that book.

The pipeline also exports at most 32 coverage-evidence rows, prioritizing unresolved mints, with explicit overflow count. Examples of distinct states are UNMANAGED_QUANTITY, BALANCE_UNVERIFIED, WALLET_ZERO_STALE_METADATA, WALLET_ZERO_OWNER_RETAINED, ATOMIC_REMAINDER, ROUTE_REFUSED_DUST, OWNER_MANUAL, COVERED_OPEN and COVERED_PROTECTIVE. A display prefix is never used as an identity key.

## 4. Preserved invariants

- Manual ownership excludes the tracker, quarantine and retained-lot attribution paths. No manual token is intentionally adopted by this repair.
- Missing/partial/wrong-owner/expired observations do not become verified zero. A null per-mint RPC result is unknown.
- Unresolved signed sells continue to own finality. Old pre-sale observations cannot recreate a closed position; fresh post-sale owner/mint proof remains required.
- Existing OPEN/PARTIALLY_CLOSED ownership and funded protective quarantines remain in the exit surface. Same-mint and concentration-slot reservations remain for unresolved inventory.
- A single complete zero can resolve a read-only coverage warning, but does not close a canonical position. Protective retirement still requires the existing two distinct later complete observations, correct owner/map, age and frozen-account checks.
- Canonical raw accounting, receipt identities, partial-sale allocation, cost basis, cash, realized P&L, learning qualification and all sell execution policies are unchanged.
- No new transaction builder, signer, broadcast path or RPC in admission was added. Tests use controlled state/read adapters and submit nothing.

## 5. Validation and limits

| Verification | Result | What was exercised |
| --- | --- | --- |
| Same 37 behavior fixtures against the original main guard | **26 pass, 11 fail; compilation succeeds** | Exact original guard, cache and raw-amount implementation. The failures reproduce both false warnings and hidden risk. |
| Corrected guard suite | **68/68 pass** | The same 37 guard behavior cases, 16 production-helper tests, seven diagnostic cases and eight original 7709 helper/source methods. |
| Recovery helper suite | **15/15 pass** | Exact new helper block plus actual cache, raw-amount and unchanged wallet-holding freshness implementation. |
| Asynchronous recovery witness | **12/12 pass** | Exact request, targeted-read filter, tracker fallback and recovery freshness/owner check with explicit non-network adapters. |
| Final historical source-pin rerun | **12/12 pass** | Nine historical methods plus three source-reading 7709 methods against the frozen final tree. These overlap prior source assertions; they are not 12 additional runtime tests. |
| Existing locked-rule check | **129 rules, zero broken** | Rule manifest and its required source contracts unchanged. |
| Existing static-call check | **Pass; three changed production Kotlin files** | No new invalid static call on a non-object class. This is not a compiler check. |
| Protected-owner equality | **10/10 unchanged** | Byte equality of seven protected files and three exact recovery methods against the audited base; see `verification/invariant-preservation.json`. |

The baseline's eleven failures are: stale tracker quantity over current protective coverage; a different wallet's complete snapshot; partial evidence borrowing a complete flag; complete evidence borrowing a partial flag; old fill-lot dust re-addition; one raw atom revived by UI; manual ownership revived through a lot; current raw hidden by terminal-zero metadata; larger current balance hidden by old dust; never-sold journal holdings hidden by dust; and a partial positive lower bound incorrectly resolving unknown tracker quantity. Baseline and corrected behavioral fixtures and adapters are byte-identical.

Conservative controls retain genuine unmanaged balances and undercovered quarantines, the existing OPEN full-wallet coverage rule, manual ownership, candidate/slot reservations, unknown and partial balance risk, and existing protective owners after a zero observation. New dust controls reject tracker-only labels, missing/old stamps, unknown/newer lots, newer buys, mismatched scales and increasing raw amounts. The recovery witness tests owner changes during a read, wrong-owner proofs even before any sale, unresolved signed sells, old pre-sale observations, newer residuals, worker/launch failures, per-target outcome separation and retry pacing.

The final source hashes are:

- `LiveBuyAdmissionGate.kt`: `88abcd02ff4276ea7790bd2af9218f330b53e71104c321e41afb78505286044c`.
- `LiveCanonicalRecovery6686.kt`: `e3a3011ebe80b9c7d253a4c49d4ffd10e50ff8e0a4a495dafdf2ad76d798e807`.
- `PipelineHealthCollector.kt`: `8014051729d8b9791ccbbf4ef1a78214cf8178311e7569186e3f67d9c4beea7f`.

The corrected guard receipt captured an earlier Recovery text hash while that unrelated diagnostic file was being finalized. Guard runtime source is unchanged from that successful run. The final 12-method source-pin rerun and the final helper/orchestration receipts use the frozen Recovery hash above. Original receipts are retained without rewriting their recorded inputs.

The host regression evidence is scoped to actual extracted owners and pure production helpers with explicit boundary adapters. It is not a full Android build or phone run. This environment has Java/Kotlin test dependencies but no configured Android SDK or Gradle installation/cache. No remote build was dispatched under the no-push/no-transaction scope.

The source guard and all 129 existing locked rules were checked without relaxing their policies. Historical source assertions that pinned a superseded call/filter were updated while preserving their test identities and substantive contracts; behavioral regressions supply the counterexamples.

The target mint remains **operationally unresolved** until an authorized installed capture contains its full identity, current owner-bound raw balance, matching decimals and observation clock, tracker source/status, relevant receipt generation and actual heal result. A green local test cannot close that obligation. No claim of improved profit, captured trades or current wallet recovery is made.

## 6. Review and application

Line numbers below refer to the final local patch. Production paths begin `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`; application test paths begin `lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/`.

| File and exact location | Review point |
| --- | --- |
| `engine/sell/LiveBuyAdmissionGate.kt:359`, `currentWalletEvidence9466` | Same owner, same observation, original clock and completeness. |
| `engine/sell/LiveBuyAdmissionGate.kt:380`, `quantity9466` | Complete raw precedence; partial lower bounds; one-atom/UI distinction. |
| `engine/sell/LiveBuyAdmissionGate.kt:465`, `dustMints9466` | Renewed holdings contradict stale dust metadata; mutable tracker raw cannot expand the retained bound. |
| `engine/sell/LiveBuyAdmissionGate.kt:492`, `lotDustMints9466` | Narrow fill-lot exception with current complete proof, retained quantity, both scales and buy generation. |
| `engine/sell/LiveBuyAdmissionGate.kt:578` | Manual ownership veto across all attribution sources. |
| `engine/sell/LiveBuyAdmissionGate.kt:605` | Bounded full-mint classification and quantity provenance. |
| `engine/LiveCanonicalRecovery6686.kt:240`, `reserveHealTargets9466` | Atomic existing lease reservation and explicit capacity waiting. |
| `engine/LiveCanonicalRecovery6686.kt:259`, `healProofProblem9466` | Targeted proof eligibility retains exact owner, mint and read-start clock. |
| `engine/LiveCanonicalRecovery6686.kt:317`, `healEvidenceLines9466` | Per-target, bounded, diagnostic-only outcome records. |
| `engine/LiveCanonicalRecovery6686.kt:409`, `requestAdoptionAsync7718` | Owner-bound dispatch, complete/partial distinction, retry pacing, real outcomes and finished/failed batch counters. |
| `engine/LiveCanonicalRecovery6686.kt:594`, `recoveryHoldingCurrent8527` | Explicit supplied-owner rejection and preserved signed-sell/post-sale checks. |
| `engine/LiveCanonicalRecovery6686.kt:646`, `protectUnadoptedBotHoldings7807` | Existing protection branches report their actual results. |
| `engine/LiveCanonicalRecovery6686.kt:1102`, `recoverWalletSnapshot` | Existing basis/receipt/adoption branches report their actual results. |
| `engine/PipelineHealthCollector.kt:4916`, `botBuyCoverageSection7819` | Adds evidence and actual heal outcomes to the existing pipeline section. |
| Test `engine/Aate9466InventoryCoverageEvidenceTest.kt:10` | 16 direct production-helper tests. |
| Test `engine/Aate9466BotHealEvidenceTest.kt:13` | 15 evidence, lease and freshness regression methods. |

The kit's additional `CoverageGuardHarnessTest.kt`, `CoverageGuardDiagnosticsHarnessTest.kt` and `BotHealAsync9466Witness.kt` contain the 37 behavior cases, seven diagnostic cases and 12 actual orchestration cases respectively. Their receipts identify every method and the precise adapted boundaries. The new app tests remain part of the patch, alongside narrowly updated historical source assertions.

The review kit contains the complete additive patch against the stated base, new app tests, focused host runners/adapters, baseline and corrected receipts, scoped evidence manifests and this report. Its reproduction instructions require an existing checkout of the exact base and JVM dependencies. Patch applicability is checked against that base using a temporary index; no push is part of the procedure.

The rolling audit gains a scoped local item while retaining every earlier row and closure condition. Related prior obligations include A01/A03, M02/M04/M08, N26, N66, N76, N85, N96 and N214. All installed and whole-system goals remain open where they were already open.
