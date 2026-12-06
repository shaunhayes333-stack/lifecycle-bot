# 9307: preserve the contracts after the 9306 refactors

The 9306 build at `f141fb48e91a007eaad1c4fe04ed587ebb0ee1d8` compiled its release
APK, but its test gates rejected two obsolete source assertions. It produced an
`AATE_v5.0.9306_UNVERIFIED_TESTS_FAILED` artifact and **no accepted APK**. These
failures remain recorded; no gate, test filter or acceptance condition is relaxed.

## Exact CI evidence

Build run: `47669724086`, build job: `146145779807`.

| Test population | Suites | Tests | Failures | Errors / skipped |
| --- | ---: | ---: | ---: | ---: |
| Required lane/history regression | 918 | 4,315 | 1 | 0 / 0 |
| Complete historical suite | 2,105 | 11,177 | 2 | 0 / 0 |

The required XML is artifact `15997357411`, ZIP SHA-256
`da186393361eff76368419744375895f909049972ec015703f7f1ab29be568db`.
The full XML is artifact `15997166913`, ZIP SHA-256
`30492d2c112d72b105e0f05db41994eeb04c2f27272c97186299e185fc52d994`.
Both downloaded hashes match the published artifact digests.

All 36 new 9306 tests passed in both populations: seven cost-diagnostic tests,
15 latest-BUY snapshot tests and 14 strategy-clean-read tests. This does not
override the two older failing contracts or make that APK accepted.

## Cost diagnostic ownership

`Aate8253RepairTest.theUnexecutedTicketNamesTheExecutorStop` failed at line 155
of the 9306 source. Its cost assertion required the old expression
`tlComponents8252.get() ?: lastComponents8169` inside the formatter.

The 9306 implementation instead captures a copy of this thread's component
array while computing the cost, passes that snapshot into the deferred
formatter, and publishes the locally created diagnostic frame to the same
thread. It deliberately removes a fallback to another candidate's global array.
Requiring the old expression would restore the behavior the contract was meant
to prevent.

The repaired test keeps all three existing named Executor-stop assertions. Its
cost section now checks the captured component copy, its passage to the
formatter, the local frame's thread-local publication, absence of a global
publication reread, and absence of thread-local/global component reads inside
the deferred formatter. It still requires the original component producer to
publish its array to the thread-local slot.

The existing seven actual `Aate9306CostDiagnosticTest` cases passed in Android
CI. The controlled actual-method replay was also rerun against the unchanged,
hash-verified 9306 production source. It preserves the LEFT quote during an
intervening RIGHT publication, leaves failed components unknown, and retains
measurement state captured before provider state changes. These are diagnostic
ownership assertions; they do not change any cost calculation or trading rule.

## Background latest-BUY refresh

`Aate8368JournalIoTest.stats_refresh_stays_on_background_trade_history_io`
failed at line 131 of the 9306 source, with assertion message
`scheduleLatestBuyRefresh`. It required an inline `Runnable` inside
`JournalIo8368.statsJob8368` and the prior nullable-handler posting expression.

The 9306 helper now creates and coalesces that runnable. The actual wrapper
still counts it with `statsJob8368`, posts it to the existing `TradeHistoryIO`
handler, and uses the existing named worker fallback when the handler is absent,
rejects `post` with `false`, or throws. It does not move refreshes onto the
durable journal writer.

The repaired test retains all four other refreshers' exact existing assertions,
the background-priority `TradeHistoryIO` check and the prohibition on journal
writer calls. Only the latest-BUY branch checks the helper-supplied runnable,
counted stats wrapper, actual handler and false-post-aware named fallback.
The journal FIFO, priority, delayed projection and latency tests remain intact.

## Focused validation and limits

The exact updated 8253 test method and the complete 8368 test class pass locally:
**12 tests**, using the actual pure production `JournalIo8368` and
`CoalescedJournalWork8077` classes and the real source files. No production
implementation was changed to satisfy these tests.

The six existing composed latest-BUY cases were rerun after verifying the store
and helper hashes still match their production extraction. They cover captured
validation ceilings, competing builders, cached UI reads without inline work,
expiry/reset, actual `Handler.post(false)` and throwing-post fallback, and the
full 10,000-row ordering/long-held-runner population. They use controlled
Android/storage/configuration boundaries and do not replace the next complete
Android build and test gates.

Local receipts are `evidence/ci_contracts9307/result-tests.txt`,
`result-latest-buy-actual.txt`, `result-cost-actual.txt`, and `validation.json` in
the repair workspace. These test-only contract repairs do not establish any
device GC, latency, volume or profitability improvement.
