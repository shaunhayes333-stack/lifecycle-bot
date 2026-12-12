# Installed 9464 report: execution and receipt comparison

Source: `upload/aate_pipeline_20261213_043237_003.txt`, 3,828 lines, 806,493 bytes, SHA-256 `abfda3e7c0b8c04f2b629b7d3191599b94ed0ab6effe249dbdf39fa470290057`.

Assigned ranges read completely, including all long-line fragments: **976–1249, 1401–1879 and 2451–3599**. Additional exact-case reads: header/execution lines 27–38, 101–114, 183, 255, 656, 674, 710, 1992, 2091–2097, 2326, 2383 and 3776. This is a partitioned audit; it does not claim I independently read the other agents' assigned ranges.

## Identity and cohort

Lines 31–33 identify installed **5.0.9464@f08f4a024**, captured **13 December 2026, 04:32:34.920 Australia/Brisbane**, after 1,370 seconds. Lines 3506–3510 define report reset at 04:09:44.768 and execution/mode reset at 04:09:51.754. They distinguish callback counts, unique live BUY position IDs, canonical terminal SELL positions, retained journal rows and native opinions. Runtime generation 1 appears on the four current Hunter pick receipts at line 2326; it is not inferred from position ID suffixes.

There are **five session terminal closes**, **2,870 retained canonical closes**, and **four current open positions** (27–30). Current execution counters show six landed BUY positions, five terminal closes, zero reported SELL failures and zero pending finality; PAPER BUY/SELL counts are zero (3531–3536). The report explicitly says 12 journal writes include replay/repair, not 12 executions (3596–3598). The strategy window contains 12 completed positions and −0.0862 SOL (3479–3483); this is a different retained cohort, not this session's five closes. Numerous PAPER replay, lifetime learning and callback counters cannot be treated as new fills.

## Current holdings

Line 1008 reports canonical/wallet match for all four positions, no pending transaction or funded quarantine in this view, and two owner-unowned wallet mints. Lines 1010–1013 show matching raw quantities, usable held quotes 7–11 seconds old, protection ARMED, route READY(PUMPSWAP). The separate held-supervisor count `fresh=0, indicativeFresh=4` at 1015 has a different freshness meaning; it does not negate those quotes.

| Holding | Exact identity supported here | Quantity / basis and limitation |
|---|---|---|
| QEPE | `A5uLjxNRJEJeR7gUGYGJJePXkFC6Wijq7neJnh3s5AaL`; `LIVE:A5uLjxNRJEJeR7gUGYGJJePXkFC6Wijq7neJnh3s5AaL:87260:6` from 183 | 14,322,698,927 raw; basis 0.0517 SOL; held-runner ticket; CORE BUY at 04:22:19.904 (1183) |
| SB | Prefix `BbYjj2md` at 1011; exact `BbYjj2mdcWfs7iy5xYhVwhifYAVKk5tg6rD8spTofWdH` from the owner's selected journal fields | 68,400,072,295 raw; report-rounded basis 0.0525 SOL. Its journal BUY was 03:11:14, before this process/session; current protection does not mean a new 9464 BUY. Full position ID is not supplied in this report row. |
| CHAR | Only `9k2nqjUr` / journal prefix `9k2nqj` are present; full mint remains unresolved in this file | 103,868,117,358 raw; basis 0.0517 SOL; MOONSHOT BUY 04:29:11.184, position suffix `ump:87260:10` (1180). Do not invent the rest. |
| ADAM | `97FCbGhuZRr8tkAH1YK5A5rLKJXzniRA6oQWizRrETCH`; `LIVE:97FCbGhuZRr8tkAH1YK5A5rLKJXzniRA6oQWizRrETCH:87260:3` from 183 | 13,577,910,196 raw; basis 0.0525 SOL. Wallet lineage is explicitly `UNRECONCILED:HISTORY_TOO_LONG` (1013, 2383); matching quantity alone does not prove complete original lifetime economics. |

Line 1781 still names an unmanaged bot mint prefix `WXMRyRZh`; it is not one of the four canonical rows. The snapshot does not justify inventing a missing full identity or selling it.

## Specific closes and refused exit attempts

**Grokia:** current full mint `4htgg1WaAis8nui7d5PrHiou6YyNykzzA35yA53Vpump` is supplied at 2091, 2092 and 2097. It was bought 04:24:56.963 and sold 04:28:23.609, position suffix `pump:87260:7`, basis 0.055580 SOL and gross output approximately 0.061894 SOL (1181–1182). Journal lane is MOONSHOT while immutable entry lane is EXPRESS; both remain visible. Five profit-rung calls returned FAILED_RETRYABLE at 04:27:26, 04:27:47, twice 04:28:20 and 04:28:21 (38). The eventual RAPID_TRAILING_STOP used PUMP_LOCAL and took about 1.8 seconds from its recorded decision (104). The later success neither erases the refused rungs nor proves they were unsigned provider failures. This evidence supports retaining exact attempt/reason/signature clocks; it does **not** authorize retrying every FAILED_RETRYABLE result.

**FAUCAT:** `AUNQGCVWy4kXuaYmrpx9qgNibc3Ze2fS5oPnUTQiDBEo` (1992), position suffix `DBEo:87260:5`, BUY 04:11:36.118, SELL 04:22:14.952, basis 0.051700 SOL, gross output approximately 0.045334 SOL, RAPID_HARD_FLOOR_STOP (1184–1185). Its exact spine record shows emergency trigger 1797099731373, broadcast 1797099732980, 1,607 ms, outcome CLOSED (3776). It is a concrete successful protective path, not proof all earlier exit attempts were healthy.

**Koji:** prefix `24DAbY`, exact full mint `24DAbYi94FaFHLHk4JQpD6oGpTRh1Gs6X3WBuRWQpump` from the selected journal fields; BUY 04:10:24.777, SELL 04:30:20.105, EXPRESS, same position suffix `pump:87260:2`, basis 0.051700 SOL, gross output approximately 0.044216 SOL, RAPID_FLUID_STOP (1179, 1188). The trace shows about 4.0 seconds from the recorded decision (102); the 19-minute hold is separate from that execution interval.

**BTC and GPT6.3:** new report lines 1187, 1189 and 1190 contain the same signatures as `journal_20261213_041118/critical_rows.csv`. BTC's full mint is `C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump`, recovered position `LIVE_RECOVERED_6686:C5xph2yL6gMdxmuL:runtime`. GPT's full mint is `B5JToCEKt9GrzqYSrxt3hLf7JXCuugXXU2CdfRt9pump`, position `LIVE:B5JToCEKt9GrzqYSrxt3hLf7JXCuugXXU2CdfRt9pump:74791:21`. This is corroboration of those receipts, not new original BUY or partial-chain proof. GPT's 3.4-second protective final leg (112) cannot establish that the pending unsigned-provider retry would have prevented its earlier catastrophe.

Symbol joins are unsafe: Grokia +474% at 656 is **different mint** `5YdaGokuUeXsa7nkjZXbvfoxxpQHUiUW3q9gsrFfpump`; GPT6.3 +347% at 710 is **different mint** `5Zqtjnmp8hswWR7q7Mss72iLtUfYXQ7saFvq6NGqpump`.

## Implications for pending 9465 work

Supported: same-basis telemetry with an actual unit-denominator witness; exact-signature attempt clocks; preservation of raw prices, original decision timing and canonical reasons; separate retained signed slice coverage; whole-position economics remaining unknown without exact durable terminal authority; narrowly identified unsigned-provider retries bound to the original full mint/position/entry/generation/mode.

Unsupported by this report: treating all FAILED_RETRYABLE or BALANCE_UNKNOWN outcomes as ordinary unsigned provider failures; claiming the retry prevents GPT's catastrophe; inferring a full recovered lifetime from two BTC export rows; changing exit policy from pooled label returns; equating a symbol's top-runner row to a different traded mint; claiming the pending 9465 changes have already improved phone returns.

Measurement coverage remains limited: line 38 reports `stopFill9441[sales=0 measured=0]` despite five canonical closes. The pending repair corrects the existing producer and direct journal calculations; it does not prove every canonical/reconciler close reaches that in-memory status ring. Missing measured sales are not zero trading activity. No source edit was made during the assigned report-reading phase.
