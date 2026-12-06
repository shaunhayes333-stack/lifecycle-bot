# 9310: correct learning authority and unblock current-token evidence

## Requirement and baseline

The owner clarified on 7 December 2026 (Brisbane): “some one has miss interpreted grading per mint. I meant that we had to stop judging everything on corrupted aggregate scoring”.

The requirement is to learn useful patterns across tokens from trustworthy, identifiable examples and assess the current candidate from its own available facts. It is not a requirement that an unseen mint already have a profitable trade. The distinction matters: an exact-mint history prerequisite cannot teach an entry strategy for a new launch. This repair preserves exact identities and causal clocks while correcting the authority given to historical summaries.

The supplied runtime baseline is report revision 64, build `5.0.9307@770a7dd77`, captured at 03:44:47 with uptime 526 seconds. The source baseline for this changeset is main `3fc195822d2617a679f3d1b14c0073e2cd694588` (9309). The separate 9309 release build failed one endpoint-counter regression assertion after compilation; its runtime workflow passed. Neither result establishes performance on the owner's phone.

## Source-established defects and repairs

### Learned refusals and native floor evidence

`PerCoinTruth9256` had a same-mint, comparable, earlier-profit clearance requirement in the binding path. The displayed aggregate grading and the actual binding decision could therefore disagree. The new learned-door authority uses full-mint path trials grouped by explicit mode, owning lane, named setup and refusal identity. A new token can be assessed using a compatible cross-token pattern; it does not need its own previous win.

The book uses the corrected ordered-path grader and each lane's designed hold and exit policy. An endpoint or sampled high cannot pose as a completed managed trade. Missing matured outcomes remain visible and prevent a purportedly complete proof. Legacy anonymous sums are retained as observations rather than imported into the corrected authority. Cold, uncalibrated or corrupt soft learned-door evidence is advisory. Hard safety, ownership/holder proof, executable costs, wallet state and discipline based on actual money retain their independent authority.

The existing background grading worker owns restore, bounded grading and durable writes. Live decisions use bounded lookups. Snapshot encoding is separated from live monitors; a publication is not treated as durable before its write receipt. Capacity must not remove unfinished long-hold obligations to manufacture a favorable record. Tests cover these conditions as well as causal time, lane/setup/mode isolation and new-mint behavior.

The working book is capped at 512 windows, 128 distinct mints per window and 8,192 trials overall, with a 2,048-offer startup queue and 128 due grades per existing background pass. A full window with an unfinished or missing member declines additional enrollment rather than evicting that obligation. Each mode/lane/setup has a persisted 24-hour enrollment epoch, which new admitted trials cannot extend. After every retained trial's lane horizon and 24-hour retry period have elapsed, the background pass can retire the whole context, including every refusal and its ADMITTED comparator, while filing completed and unknown identities in permanent history. This bounds stale enrollment without choosing survivors by their returns. The report exposes capacity declines. A clock older than the fixed epoch is rejected instead of rewinding that epoch and creating an unreadable checkpoint.

The persisted-revision comparison is part of the same synchronized authority read as the numerical proof; it cannot race a newly graded or evicted, unpersisted cohort. Snapshot JSON encoding and restore parsing occur outside that monitor; restore publication checks that no intervening writer changed the book. PAPER's hypothetical strict-LIVE verdict is labeled SHADOW, and an absent same-pass fired setup remains UNKNOWN rather than inheriting a previous snapshot. Full 32-byte mint encodings and the fixed-cost long-only return basis are validated. Large finite positive returns are retained rather than clipped; the synthetic 5,688% regression case tests numerical retention and is not evidence of an authenticated historical receipt.

Focused local validation compiled the complete production `PerCoinTruth9256`, its corrected path/grading helpers and the new book against controlled Android/provider boundaries. Its four integration cases, 17 new book cases and the 19 existing tests in the 9256/9265/9267/9270/9274 groups passed: **40 tests, zero failures**. The updated R11/R18 source contract checks passed with all 21 locked rules intact. This receipt does not replace the full Android regression suite or establish observed device performance. The full-run trade reconstruction, entry/exit/partial attribution and historical pattern-transfer target remain open in the audit register.

### Missing inputs must reach the correct reader

`ChainConfirm8950.confirm8950` previously refused STAGE/LANE input requests because an origin/age/capitalization population was losing. That prevented the current coin from obtaining the history required to establish its own setup. The categorical population veto is removed. The existing finite priority queue, duplicate suppression, freshness clocks, held/urgent reserves and provider budgets still govern the work.

Wrapped causes such as `BUY_DOOR_PROOF_LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP` previously reached a generic safety branch without requesting price/depth. The router now decodes the concrete missing input before the generic fallback. `LAUNCH_FACTS_UNSEEN` and `LAUNCH_FACTS_WAIT_9275` have an explicit launch-facts route. A known birth timestamp cannot substitute for a missing authenticated creator/create event. Targeted recovery shares the existing bounded birth worker and per-mint ownership, and the existing launch-window reader still owns sniper-window proof.

The downstream stage reader previously used an unbounded executor queue before the provider's admission checks. `StageReadQueue9310` bounds it to 128 waiting jobs plus one worker, expires queued work after eight seconds and releases only the exact refused/stale request claim. Generation checks keep stopped work from taking current decision priority. Provider concurrency and credit budgets remain unchanged.

### Runtime and historical-evidence consistency

Playbook checkpoint JSON construction and encoding previously held the live playbook monitor. The new detached snapshot preserves restore schema and ordered save receipts, while encoding outside that monitor. The associated controlled JVM experiment and its limits are in `9310-playbook-checkpoint-runtime.md`.

Previously prepared fixes are integrated with verified source manifests: per-mint heard-clock lifecycle transitions, quarantine/eligibility revision fences for strategy-history caches, immutable ordered setup menus, and allocation-free sector-name dispatch. These repairs preserve historical trade values and current-feature predicate evaluation. They do not establish a return improvement.

The 9309 failed regression expected CORE's one-hour endpoint to count as rejected managed evidence even though CORE's design holds for two hours. The corrected assertion verifies that the endpoint remains exactly -8% in its separate endpoint book and never becomes a +100% held result. It also verifies that QUALITY's one-hour managed book rejects the same uncompleted endpoint. No test is skipped and no managed-path requirement is removed.

## Validation and remaining operational evidence

The release must pass actual Android compilation, the required regression groups including all `Aate9310*`, the complete historical suite, signing/upgrade continuity and runtime acceptance for the exact main commit. Local focused harnesses and source checks are additional evidence, not substitutes for these gates.

The capture still requires operational follow-up for blocking GC, scanner fairness, source/proof coverage, first-decision latency, execution delays and the unreconciled equity change. No installation on the owner's phone, recovered profitable trading or five-second acceptance is claimed by this source report. The complete identified-item audit register retains each open item and the evidence needed to close it.
