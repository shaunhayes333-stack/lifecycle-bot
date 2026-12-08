# Overall account status and retained snapshot — 9332 / N96

## Confirmed producer-to-consumer defect

The immediate source predecessor is accepted 5.0.9331, commit `4e9f209f05c0954138d04b3cf7296bc338651100`, tree `3c0a308708e09f1319499b227e8fd1a8281c9735`. Its real release acceptance remains valid evidence; it is not relabeled as a rejected release because this later source review found an additional defect.

`ForensicReconciliation6635.healthLine6635()` emits the event component's own status within the diagnostic text and then appends the overall account status. Currentness, complete captured keys and cash reconciliation can make the overall status FAILED even when event parity is RECONCILED. The complete published `UnifiedAccountSnapshot6635.read()` searched for any `status=RECONCILED` before checking failure, so the embedded component success could win over that overall failure.

The controlled actual-owner witness executes the whole published Unified snapshot owner, including its read, cache, last-good retention and unavailable fallback paths. It composes the exact forensic capture/health formatter, the whole reconciliation diagnostic formatter, exact replay/event DTOs and the actual event-health formatter. The frozen 9331 source executes eleven cases with eight failures. Seven failing cases use actual producer output; an eighth uses an explicitly synthetic unknown-terminal parser control. The terminal-token-only private candidate passes all eleven cases.

The reproduced consequences are stronger than a cosmetic badge mismatch: a stale or cash-failed produced frame is labeled RECONCILED with current-frame price authority, and it can enter the remembered-good account cache. In the cache preservation fixture, a supplied failed 4 SOL frame replaces the prior genuinely reconciled 10 SOL frame; a later unavailable read then returns that poisoned remembered value. These are supplied fixture values. This proof does not establish that an actual wallet lost 6 SOL, or attribute any particular Runtime cash difference or LIVE trade to this defect.

## Narrow repair contract

The correction reads only the final overall status token emitted by the same producer. A real overall RECONCILED remains reconciled; an overall FAILED remains failed; absent or unrecognized terminal status retains the existing WARMUP behavior. It does not change the forensic currentness calculation, cash/quantity tolerances, publication authority, price freshness, wallet or ledger, strategy thresholds, scheduling, or the original release observers.

A failed current frame must not create or replace a remembered-good snapshot. Existing rendering of a genuinely previous good snapshot is retained, including its own price evidence, while the current failed status stays explicit. The repair does not require discarding that prior snapshot, manufacture a new monetary value, or claim that the current account has converged.

## Executed scope and limits

The original witness supplies immutable paper-capital, canonical-mark and position observations at explicit boundaries. It seeds the actual cached forensic line with the actual producer output and pins existing throttle/cache timestamps to prevent unrelated background work. It does not execute the real ledger/history replay, canonical monetary publication, downstream growth/treasury behavior, Android UI, or a funded transaction. Its eleven private methods are not Android suite counts.

Original frozen-source receipt: `integration9331/account_status_owner/receipt.json`, SHA-256 `d64642d7bbb6498e00ca8f3b3951a979e7bc5296d4c517c1190dfeb1743f393a`. The current complete production owner is SHA-256 `e437af27cd95608bf13553dc73d4265462b09beae918c829259ccb71b24ee467`; the twelve-method repository test source is `bfc37a8e57e555ed72592ab66febd02fe0a85fc83780b36b3897a9eaf362ae58`. Both are byte-bound by `integration9332/account_status_owner/receipt.json`, SHA-256 `c519f5a809bf2367f4b268c848130ce71a9537af020d7a60fea94da4657f21d2`. The actual current owner passes all eleven original private cases and all twelve exact new repository methods in separate test modules/fresh JVMs. Restoring the original ambiguous selector fails eight of the eleven and nine of the twelve. The twelfth method also verifies fixture-state restoration after an exception. All 25 source checks pass, and the source inventory retains all 12,303/5,494 accepted-parent identities plus these twelve, for 12,315 full / 5,506 required expectations. These are successor source expectations, not executed Android counts. All 2,193 prior test files remain byte-identical. Source and receipt hashes are bound in [9332-source-validation.json](9332-source-validation.json). Exact successor Android execution and all original runtime/signing/upgrade/accepted-byte gates remain required.

## Relation to the real Runtime evidence

Accepted 9331's original runtime witness and seven device checks passed. Its retained logs separately contain 269 distinct nonzero cash comparisons, including sixteen during the primary witness and twenty-seven afterward in the same process. Nineteen guarded ledger applications print an identity residual of zero; those are not same-revision ledger-versus-journal convergence observations. No complete journal/ledger/position/current-accounting revision tuple was found across all 108 files. The new status counterexample does not fill that missing join or prove that it caused any of those comparisons.

The complete original audit and all individual operating requirements remain. Every BUY, partial SELL and final SELL decision-to-chain target is still distinct from the first-callback waiting-population target, and neither is closed by this source repair.

The independently reviewed source/owner proof passed. Its receipt is `integration9332/account_status_owner/independent-peer-review.json`, SHA-256 `89670acc89763063a029e18ffbf08044de23e057c5d9f292e5e807ae4e016223`. This independent review retains the exact same controlled boundaries and does not replace actual successor Android or operating evidence.
