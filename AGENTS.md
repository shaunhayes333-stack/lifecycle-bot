# Evaluating trading changes

Ground claims about discovery, entry timing, runner capture and exits in individual token histories. Match the full asset ID, owning lane, setup, decision time and live position ID where available. Trace each re-entry separately and reconcile partial sells against the original position. State which observations were available at the decision, which were only observed later, and where evidence is missing. A lane total, score or simulated return cannot establish that a particular live trade improved.

## Owner's continuing audit target

For AATE work, read `memory/AATE_ROLLING_AUDIT.md` and its linked full audit register. The owner requires this to remain an active rolling target until all items have evidence of completion. Carry unresolved items forward; do not close them on a source fix or green build alone. Per-mint provenance supports valid learning across compatible tokens and does not impose a previous-win prerequisite on a new mint.

## Owner's build evidence rule

For every main build, read docs/BUILD_EVIDENCE.md. Update docs/build-evidence.json for the actual parent SHA, version, engineering hypothesis, changed authorities, test paths, regression risks and all seven outcomes. Run python3 tools/build_evidence.py and the tests. After committing run python3 tools/build_evidence.py --release-check. Refresh after rebasing. Report before and after by token and lot. Distinguish source changes, controlled tests, replay and live results. Preserve missing evidence explicitly. Keep private evidence outside Git. Continue the rolling audit of data origin and timing across every brain, hunter, oracle, cross-talk, V3/V4, FDG and execution path.

## Owner's 14 December latency and preservation requirement

The signal-to-execution acceptance target is strictly under 10 seconds, with no late, expired, waiting or unfilled attempt removed from the applicable population. Preserve the original first-heard clock across retries. Retain the existing five-second measurements as well. Show first lane verdict, qualification, sealed ticket, send and confirmation separately; a returned worker, timeout or unknown result is not a completed lane decision or fill.

Build additively from the current accepted source and preserve the working per-token entry, stop, sliding profit lock, runner and learning paths. A successor must improve the system toward the $25-to-$1,000,000 after-cost account-equity target, which is the only accepted final trading performance (not a research target); parameter changes or a green build alone do not establish progress. Compare each changed mechanism against the frozen parent, retain regression cases and all open outcome requirements, and wait for the current candidate's release acceptance before stacking another release. The target grants no additional exposure or order authority. Report any unproven or failed latency and financial outcome explicitly.

## Owner's no-regression build rule, 15 December 2026

Before updating main, run the complete local release preflight in docs/BUILD_EVIDENCE.md against the actual parent, then require all GitHub gates for the same tree. Recompare after any parent change. Preserve both winners and adverse controls in the same point-in-time population. A missing test, stale comparison, unexplained lost case, regression in a paired observation, safety loss or reported candidate failure blocks release. Keep unknowns explicit. A control pass alone establishes neither live latency nor financial improvement. Never change a golden result simply to make a release pass. Record any change of authority, its downside and owner instruction under the locked rules. Keep work toward the after-cost target separate from order authority.

## Owner's entry rule: fees and slippage are not trade vetoes

Fees and estimated slippage are execution costs, not evidence that a token will lose. Do not block an otherwise qualified mint on either estimate alone or on a generic fee/slippage cutoff. Evaluate the mint's own current setup, lifecycle and executable upside and downside at the proposed size; report the modeled net after actual route costs and book realized results after all costs. Missing or stale estimates are not a loss label. Keep valid-quote, maximum execution slippage, minimum proceeds, route, sellability, depth, wallet and position-risk controls. A fresh quote may rule out the route or size, not the mint's future return. Audit every existing cost-only veto and replay blocked winners, avoided losers, and no-fills before changing live authority. See [the entry-cost standard](docs/LOCKED_RULES.md#s11-entry-costs-are-not-standalone-vetoes).

## Owner's hard rule, 24 December 2026: found is fixed, and no averages

Owner, 24 December 2026: "when you do these audits your finding issues and ignoring them / moving forward you find thrm you fux thrm - hard rule." Owner, 24 December 2026: "no average fucking testing".

An issue found in an audit or a test is fixed in the same build. If it cannot be fixed there, tell the owner plainly which one and why. Accept a trading change only on named coins: what was known at each decision and that coin's own result, over every coin the change touches, losers included. Never accept or reject one on an average.

## Owner's continuity and grading rules, 26 December 2026

An interruption adds work unless the owner explicitly cancels or replaces something. Preserve the active changes, baseline, failing controls, rejected experiments and next steps privately before switching tasks. Reconcile every item against the current main tree and its running jobs. Fix related reproducible faults in the same repair set. State the exact blocker and retain the failing case if a change cannot be verified safely.

Never grade or score a token or trade with aggregate data. Keep pooled statistics in research and diagnostics. Trace every contributing read to this mint, its source and observation time, and every realized result to this position's cash receipts and costs. Missing data stays unknown. Preserve independent safety controls. Distinguish demonstrated profitable trades from evidence of sustained after-cost account growth. Neither a failed build nor a losing sample proves the bot incapable of profit.

## Build 5.0.10018 preflight note

This change set was pushed without a local Gradle run (no Android SDK in the authoring sandbox). CI (`./gradlew testDebugUnitTest assembleDebug`) is the only compile and test evidence: do not merge until it is green and `docs/build-evidence.json` is regenerated with `python3 tools/build_evidence.py` per docs/BUILD_EVIDENCE.md. Changed authority: runner fast-path lifts COPY_WAIT_OWN_FACTS_9844, LIVE_STAGE_UNREAD_8711 and a FORWARD_COMPONENT_NEGATIVE (n<30) consensus veto only for an armed coin with hard safety passed; the green floor arms from +8 % net; the scalp hard stop is capped at -18 %; pump.curve never asks Jupiter for a study quote. Downside: fewer protected small gains and more early scalp stops.
