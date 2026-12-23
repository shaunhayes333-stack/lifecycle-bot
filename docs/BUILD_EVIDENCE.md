# AATE build evidence

The target is growth from $25 to $1 million in after-cost account equity; it is the only accepted final trading performance, not a research target. Report progress in the same currency, with external transfers removed. Preserve the existing capital, stop, sliding floor, runner reserve and chain safety constraints. A target cannot authorise an order or raise a limit.

The owner reaffirmed on 14 December that signal-to-execution must be strictly under ten seconds, with no exceptions hidden from the applicable population. Preserve the original first-heard timestamp across retries and keep the existing five-second measurements. Report the first verdict, qualification, ticket, send and confirmation clocks separately. Late, expired, never-decided and unfilled cases remain visible; a returned worker or pending result is not a completed decision or fill. Each build must be additive and compare the affected behavior against the accepted reference. Wait for the current candidate's complete release acceptance before stacking another release. Unknown or failed operational and financial outcomes remain open.

## Required at build time

1. Freeze the current main commit as the reference. Name the failure, input source and timestamp, what each affected component can decide, mechanism, downside and rollback condition. Update both version files and [the release specification](build-evidence.json). Use the real parent after concurrent work.
2. Identify the production files and runnable tests. For each of seven outcomes specify mechanism, measure, acceptance and missing evidence. Where no direct effect is expected, state how regressions will be detected. Preserve all open audit items until outcome evidence exists.
3. Run the following checks from the repository root. The release JVM job also runs the last two before building. A stale plan, missing dimension or absent test file fails the check.

```sh
python3 tools/build_evidence.py
python3 -m unittest discover -s tools -p 'test_build_evidence.py'
python3 tools/build_evidence.py --release-check
```

The last command runs after commit. The check establishes plan completeness. Publish build status separately from any performance claim. Report regression, unknown and matched improvement for each metric. A build with unknown outcomes stays unproven.

## Measurement protocol

Use the same time-ordered, held-out input for baseline and candidate. Freeze configuration, device load, inventory, opportunity window, route delay, fee, slippage and liquidity assumptions. Include missed runners, losers, refusals and no-fills. Use only information available at the decision. Later highs label outcomes and cannot be features. Keep near misses and qualification losses. Re-entry starts a new episode. Count unique launches separately from evaluations and attempts. Never subtract unrelated rolling counters to infer a loss.

For each exact mint, birth, source, lane, setup and episode, record first discovery, qualification, FDG verdict, allow, ticket, submission and confirmed lot or the last known state and reason. A retry never restarts the clock. For each delay show sample size, p50, p90, within-five-second fraction, unknown, waiting, expired and never. Report sending and chain confirmation separately. Pair replay times only where both endpoints exist. Inspect GC stalls, memory, OOM, queue age, CPU time and service restarts alongside throughput. Reject duplicate entries, weakened safety, increased exposure or lost lifecycle receipts.

Book every confirmed lot with all partial proceeds and all buy and sell costs exactly once. Mark operator, mixed, paper, shadow, inferred and automatic results separately. Compare executable net peak and realised capture only at supported timestamps and sizes. Show net gains of 25–200%, above 200%, extreme runners and the missed population. Compare accounting equity at common valuation times with open marks, external flows, fees, drawdown and exposure. Net equity change is ending less starting equity less net external deposits. Whole-lot results and equity must reconcile. Unpriced inventory or unknown deposits leave that result open.

### Private comparison

Run from a clean checkout of the candidate. Keep captures and outputs outside the repository.

```sh
python3 tools/build_evidence.py --reference /private/before.txt "$REFERENCE_SHA" --candidate /private/after.txt --out /private/capture.json
python3 tools/build_evidence.py --replays /private/before.jsonl /private/after.jsonl --out /private/replay.json
```

A single phone report can establish a reference only. A different reference SHA is marked separately. Independent phone windows are descriptive. They cannot establish causality. Use a manifest with raw hashes, build SHA, times, device and omitted records. Reject truncated IDs and duplicate episodes. Keep exact receipts private.

Each replay line requires commit, kind (replay), arm (bot, manual, mixed or paper), mint, birth_ms, lane, setup, episode, source, tape, scenario, cost_model, from_ms, until_ms and the seven stage fields heard, qualified, fdg, allowed, ticket, sent, confirmed in integer milliseconds. Use null for a known absent receipt through horizon. If instrumentation broke, flag the gap separately. Supply position_id on confirmation. net_after_cost_sol is null until a whole lot is closed and reconciled, with closed and reconciled both true. Each timing triple is reference, candidate, difference in milliseconds. A null delta remains unknown. See tools/test_build_evidence.py for small fixtures. Use the full operation log to reconcile equity separately.

## First controlled comparisons

| Question | Reference | Change | Remaining risk |
|---|---|---|---|
| Could a selected offer disappear without a worker? | Three of seven controlled sequences lost the pending review when another worker started, a slot vanished or memory pressure intervened. | Zero of those three were lost. Preserve the original deadline. A coalesced cycle owns its own review. | Expiry and real throughput under phone load. |
| Can unrelated wins decide a token? | For CORE scores 50 and 60, trust 1.03 and missing independent data, changing the book alone produced either conflicted at 0.51 or aligned at 1.14 with softening. | Loss, cold and win all remain conflicted at 0.51. Compounding needs independent alignment and current positive priced setup evidence. | Check lower participation, calibration and sizing across all lanes. |
| Who owns learning? | Probe stamps, promotion and mint-based fallback could misassign observations. | Winning signal, version and settled automatic lot determine live credit. Oracle proof uses its own versioned forecast and position. | Strict matching can reduce coverage. Inspect missing forecasts, restarts and partial legs. |
| Can a queued brain see a later result? | The fallback used mint and worker time. | Stamped lane votes use runtime, mode and input cutoff. A future vote becomes unknown. | The broader assessment cache and V3 dynamic voters still require separate verification. |

The offer comparison used the 9499 scheduler before and after the change. The CORE comparison used the production decision function, with metadata and telemetry adapters. They establish specific software behaviour only. The 9498 phone capture predates the code reference. Its 1,163 heard, 648 decided, 61 waiting past five seconds and 454 never decided include a median of 58.8 seconds. The 90th percentile did not reach a decision. Six linked live fills had a decision-to-fill p90 of 266.9 seconds. No post-release phone window was available at authoring.

## Continuing authority review

Trace each producer, transformation, reader, time and actual authority to an individual decision before changing it. Include every specialist in all twelve native lanes. Compare raw versus effective opinions, missing evidence, overrides, vetoes, independent signals, pricing and rejections. Track CORE and CYCLIC separately. Review the two runner hunters, native books, admission, cross-talk, oracle, Cortex, meta-cognition, V3 and V4, execution, stop, lock and exit learning. Record which path actually ran. A source reference alone cannot establish live influence. Log the transfer from one stage to the next before attributing a miss. Keep the [full audit register](forensics/9310-full-audit-ledger.md) active.

## 9502. Frozen-input runner comparison

Run the offline research command with the private, deduplicated input table and the first archive cutoff. It needs pandas, numpy, scikit-learn and threadpoolctl. Keep the outputs outside Git. No model in this trial has live authority.

```sh
python3 -m unittest discover -s tools -p 'test_runner_replay.py'
python3 tools/runner_replay.py /private/decision_inputs.csv.gz 1796802947750 /private/results
```

Use the first one-hour observation for each full mint and lane. Exclude contradictory inputs, missing path identity, unpriced rows, unsupported costs and marks outside 1–20,000 milliseconds after the decision. Keep time to the simulated entry distinct from time to a live fill. Verify raw precursor identity, owning lane, availability and decision time before exporting the input. Features come only from the matching precursor9049 snapshot and lane. A later market cap, repriced cost, setup, peak, admission and final return cannot train the inputs. Each training mint has unit total weight across lanes. The one-mint evaluation takes the earliest eligible read with a deterministic tie break. Results on separate lanes can overlap. The observed later mark and a one-hour simulated exit answer different questions.

The initial archive supplied 1,352 training mints. There were 1,918 later mints with an eligible mark. Eight lacked a recorded forecast. Of the 1,910 common mints the top 191 compared as follows. The cutoff for held upside was the reported sustained gross move less quoted cost of at least 25%. This is a diagnostic proxy for opportunity. A row does not prove a safe or executable buy.

| Ranking | Held upside ≥25% | Held upside >200% | Simulated exit ≥25% | Simulated losses | Median simulated exit |
|---|---:|---:|---:|---:|---:|
| Archived forecast | 40 | 5 | 35 | 133 | −3.259% |
| Runner classifier | 60 | 7 | 38 | 146 | −30.710% |
| Downside-aware trial | 48 | 7 | 41 | 128 | −2.994% |

The second objective was explored after seeing initial results. Both alternatives require a fresh unseen window and an executable, after-cost exit replay. None has established positive net equity. The sample contains no held 10,000% moves in the common population. Inspect the individual losses, censored launches, missing forecasts and cross-lane disagreements before judging any lane.

## 9529 preflight and regression contract

Read the current parent and the full audit. Build a dated engineering comparison for each release with seven outcomes. Give each modified production path an actual test path. Include the mandatory comparison sources in tests. Never publish user histories to Git.

Stage the production files and checks first. Compute the scope from the staged tree with this command.

```sh
PYTHONPATH=tools python3 -c 'import subprocess as s, no_regression as n; print(n.source_stamp(*(s.check_output(["git",*a],text=True).strip() for a in (["rev-parse","HEAD"],["write-tree"]))))'
```

Enter the returned digest in non_regression.tested_change. Stage the plan, run python3 tools/build_evidence.py, commit locally and run tools/preflight_9529.sh with CORTEX_JVM_DEPENDENCIES pointing at the pinned Kotlin dependencies. Fetch the current main ref first. A changed parent requires a fresh comparison and stamp. In GitHub the mandatory Cortex host step runs the release check, mutation tests and Kotlin comparisons before packaging. Preserve all downstream release gates. A failed candidate must be repaired before release. A functional pass cannot be reported as a financial pass.

Guard scope covers the actual app production changes, the comparison sources, the exact parent and the 144 fixed economics controls. A hash proves input identity only. Kotlin must reproduce the 9512 positive and adverse cases, the historical 9526 failure and any allowed parent differences. Changed-file declarations require human review of test adequacy. Core checks are deterministic. For independent matched replays use tools/build_evidence.py --release-check --replays REFERENCE_JSONL CANDIDATE_JSONL in a private workspace, with whole cash, bot-only evidence and original clocks. The additional comparison rejects missing or mismatched episodes, lost stages, late or slower results, unfilled tickets, and lower net automatic cash. Without these inputs the result stays unproven. Do not submit live results in the source plan as matched. Report unknowns, unfilled observations, pending clocks and costs beside the result.
