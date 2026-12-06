# 9313 integration regression repairs

Parent source: 9312 at `0bbea37fa690a6f4c7560f655c9c49fb4ff1e6c0`. Build `47696595049` compiled and signed the APK but failed required and full historical tests. Required XML contains 4,618 tests with three failures; complete historical XML contains 11,480 tests with seven failures, zero errors and zero skips. These populations overlap. Upgrade and accepted publication did not run, so the signed 9312 APK was not accepted for delivery.

All seven failing assertions were reproduced locally. Their repairs preserve the underlying requirement and correct a stale source assertion or an incomplete fixture; they do not relax production trading behavior or remove tests.

| Original failing method | Cause and corrected evidence |
| --- | --- |
| `Aate8869ForecastAnswersTest.aCandidateLostBeforeADecisionIsNamed` | The exact old `try { processTokenCycle(...) } finally` text changed when Copy signal attribution was added. The assertion follows that wrapper while retaining trace cleanup, previous trace restoration, cycle exit and lease completion. A separate harness executes the verbatim traced owner method for normal completion, exception, coalesced cycle and held exit ownership. |
| `Aate9020NamedTradersTest.theListJoinsTheCopyListOnceAndARemovedWalletStaysRemoved` | The old board-filter text omitted the current unavailable-outcome guard. The test executes `boardSync`: named, manual, listed, positive and unavailable-history wallets remain; absent known-negative and zero-history board entries leave; a new board entry joins. Original seed/removal requirements remain. |
| `Aate9311CopyOutcomeTest.existingWalletHistoryIsPreservedAndOnlyNewModeReceiptsAreAdded` | `.single()` assumed one loaded wallet, while the real producer seeds 50 named wallets. The local harness had incorrectly replaced that producer with an empty list. The test selects the exact original wallet and asserts the full expected 51-wallet set with the actual named module. Historical 12/7/5 and 0.125 SOL values remain; the new LIVE outcome becomes 13/8/5 and 0.1428869 SOL, while PAPER remains equal to the original object. Canonical results do not rewrite the legacy list after legitimate seeding. |
| `Aate8189ExitBankingTest.heldMarkChainUsesTheHeldQuoteWhenFeedsAndTheBatchQuoteFail` | The source pin described a three-field repair after the owner added original source observation time. Actual held-quote repair checks value, source, cache time and original clock; a quote without a holding cannot repair it. |
| `Aate8332LearningDataTest.markRepairReadsTheCurveAndIdentityIsCheckedAtMatchingTimestamps` | The analogous curve-repair pin omitted source time. Actual reserve repair preserves its clock and refuses absent curve or missing SOL conversion, while the original identity, epsilon and write-skew checks remain. |
| `Aate8764NoSeedLabelMarkTest.the_token_state_candidate_refuses_a_seed` | The old closing parenthesis no longer matched the guard after the completed-curve condition was added. All four seed labels refuse; a valid observed price retains its original clock; bare mismatched or stale marks refuse, and the completed-curve guard remains checked. |
| `GoldenTapeRegressionTest.V5_0_7719_the_bot_learns_before_it_tightens_and_the_quote_host_stops_sleeping` | The old source text omitted current mode-specific outcome eligibility. The actual insider BUY owner promotes and invokes its callback; ten LIVE losses pause a later LIVE candidate while preserving PAPER independence. |

The new checkpoint transport also changes historical assertion syntax. The 7735 GoldenTape case retains modeled checkpoint selection, validation before cell/pending publication, the same restore clock, paired restore and blocked retry. Old 8409/8410/8521/8527 checks retain commit ordering, field arity, row counts and grading-epoch ownership while following the current streaming reader. No test is excluded or replaced with an unconditional pass.

## Local receipts and boundaries

The independent harnesses compile production and test modules separately where internal visibility is relevant. Their populations overlap and are not an additional Android test count.

| Receipt | Original result | Corrected result | Boundary |
| --- | --- | --- | --- |
| `validation/integration9313` | 34 cases, three failures matching the required suite | 38 cases, zero failures | Actual Copy, named-wallet and queue owners; exact test methods and traced BotService body; controlled Android/network/callback dependencies. |
| `validation/stale-contracts9313` | Four original integration methods failed; the old 7735 restart pin separately failed | Six focused cases passed | Actual repair, held-quote, reserve and Copy owners plus exact mark/insider bodies; external boundaries explicitly modeled. |
| `validation/labeler9313/historical` | Earlier pins no longer described the current transport | 12 cases passed | Complete 8527 suite, complete 8410 suite and the changed 8409 assertion method; actual selected owner declarations and strict preference adapter. Android/SQLite attachment is outside this harness. |

The first harness's baseline results SHA-256 is `e910989bf5d8da246b02d0402bec9bedbe9505d46c1a9c9b73b3a637c07ee30d`; corrected results SHA-256 is `079137db787e48af107fc7489282316fb4c331efaa2cbb14131a92b6791a3437`. Its exact source manifest is `5d4575fe5719e8919228c102e9afbb3935d9ce668eeb268177d0f37a4f073614`. The second harness's source manifest is `ad60c29be5508e5f2f790b568acfaa9061f871d4ed7eaf292a37d593c9d31099`. Later receipt updates must retain their actual tested source, rather than assuming a previous hash covers a subsequent change.

All eleven `Aate9311*` classes remain required; both new `Aate9313*` classes join that selection. The complete historical suite, baseline comparison, signing, API 35 upgrade, release gates and exact-source API 30 runtime still apply to the new commit. A local pass establishes only the stated boundary. It does not establish release acceptance, owner-phone installation, improved trading latency or realized profit.
