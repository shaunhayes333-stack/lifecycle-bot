# 9507: executable minimum, native scorer allocation and truthful funnel units

Code reference: 9506, `44cb0ce76c9c2ad1134946a784c611fdd490b545`. Owner evidence: 9505, captured 14 December 2026 at 12:38 Brisbane, 1,118 seconds uptime. Private capture SHA-256: `72a767c66febcbc667b8f7ef1d4441ba14b35c618e7db4a507ffe9c7851475e4`. Keep the raw receipt identities outside the public repository.

The capture reports zero current-session live fills and zero open positions. One sealed ticket reached the executor and failed before broadcast on the existing sealed economics check. A separate evidence-episode cohort reports three FDG allowances; those are not three sealed tickets. Historical totals do not establish current trading. The retained startup crash belongs to 9504; 9505 was running at this capture. The detailed heap-map subsection is an older 9499 capture and cannot be attributed to 9505.

## N266: optional headroom creates a false CAP refusal

Thirty retained risk-floor records across four exact mints and CASHGEN, SHITCOIN, EXPRESS and MOONSHOT show CAP alone. The owner trace is joined by full mint, lane and recorded clock, not by aggregate lane totals. A numerical CASHGEN fixture has equity 0.166820613 SOL, route minimum 0.05 SOL and an unchanged position cap of 0.0500461839 SOL. Optional three-percent headroom creates a 0.0515 SOL minimum, which the later risk decision correctly refuses. The ordinary route floor fits the same cap.

`FinalDecisionGate.sealMinimum9507` now checks that existing risk cap before selecting optional headroom, alongside its existing cash and wallet checks. If optional headroom does not fit, the original configured/route minimum remains. `LiveRiskPolicy7807.executableMinimumCap9507` shares the unchanged `max(laneCap, equity * smallAccountMinShare)` expression with the final risk decision. The later complete risk decision remains authoritative if equity or other inputs change.

Eight behavioral tests run the actual selector and complete risk decision. The cap-bound fixture chooses 0.05 and passes; a smaller account below the floor still refuses. Cash, liquidity, fixed fees, lane exposure and hard-loss constraints remain binding. Two other retained MOONSHOT records have CAP and LOSS: a 15% stop plus approximately 13.79% cost still refuses at 0.05. The old selector is a negative control and fails two cases. Higher configured floors, paper mode and genuinely affordable headroom retain their prior behavior. Passing this gate does not prove a later quote, ticket, fill or profit.

## N267: repeated learned-signature allocation

Current 9505 timing reports 51% blocking GC and approximately 3,692 MB allocated per minute. Native scoring/review is a measured allocation contributor; the capture does not isolate the approval matcher or reveal its actual book size. Source inspection identifies repeated `split` calls for every stored signature and repeated splitting of the current best match during each fallback selection.

`ApprovalPatternMatch9507` scans literal segments without building a substring/list for each stored pattern. It retains exact-match precedence, five-sample minimum, longest-subset selection, expectancy comparison and first-encounter ties. Empty, duplicate, trailing, Unicode and case-sensitive segments preserve the original semantics. Counts, expectancy and map membership are read afresh; no vote or selected result is cached. Nudge conversion, bootstrap behavior and persisted records are unchanged.

Six JVM tests include 5,000 randomized books compared with the exact previous selection expression, current-record mutations and a warmed allocation workload. With 513 stored patterns and 100 fallback reads, the measured allocation was 23,060,808 bytes before and 100,048 after, a 99.566% reduction for this workload. This is not a prediction of total Android memory or speed. Owner-phone GC, decision coverage, missed tokens and timely execution remain open.

## N268: report candidate episodes without implying executions

The internal legacy `COINS` key counts candidate episodes carrying market-cell evidence once per recorded step. It is not a distinct-mint count. Its `FDG_ALLOW` step does not prove a sealed decision or transaction. `TradePath9074` and `DecisionEpisode8535` now state those units, and distinguish cohort receipts from canonical fills. Existing internal keys and counter values are unchanged. Missing bounded records do not establish a lost eligible trade; reconcile full mint, lane, version and timestamps.

## Preserved boundaries and verification

The entire FDG `evaluate` section remains byte-identical to 9506, SHA-256 `4374c6af05bd6de650ff50ff1708e03971b1f25ad2716d08d978e37a25bad560`. Its declaration guard remains 391/391 and its pinned return stays intact. Startup extraction, PIN, wallet and learned data remain in place. Executor pricing, hard safety, position caps, stops, sliding locks, runner reserve and accounting are not changed.

The exact one observed executor refusal is consistent with its current budget: rounded modeled impact 0.03% produces approximately 1.53% sealed tolerance, below the reported +1.79% quote-versus-seal delta. The earlier separate security tolerance does not override this rule. Exact raw quote provenance is not available in the capture, so the report cannot establish that the economic guard is faulty.

Early CI runs the production matcher and actual complete-risk fixture. Required Android tests explicitly include both new test classes. Full history, signing/security, actual release ART, upgrade/bootstrap/first loop and same-commit runtime remain mandatory. Keep all pre-existing audit obligations open. No phone result for 9507 or improvement in after-cost account equity has yet been observed.

The preceding 9506 build passed both required and complete historical suites and its separate runtime run. Its previous-APK download step failed and the release upgrade was skipped; subsequent artifact uploads also failed. Run 49197181193 therefore failed and produced no accepted release. The prior accepted 9497 artifact remains available and unexpired. Preserve this distinction while obtaining full failure logs and validating the exact successor; no release acceptance gate is waived.
