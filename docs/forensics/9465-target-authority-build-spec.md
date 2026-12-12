# Realized runner objective: source audit and additive build specification

**Scope:** final target and authority review of the pending 9465 checkout, alongside the frozen actual-owner interpretation repairs. This is the remaining engineering work needed to evaluate the owner's goal of hundreds of realized +25–200% winners per week and a meaningful +200% through 100x-plus tail. It does not claim that 9465 meets that goal, and it introduces no new production veto, unvalidated model or second sell engine.

All source paths below are relative to `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/`. The machine-readable anchor list is `docs/forensics/9465-evidence/target-source-anchors.json`. The installed evidence is `upload/aate_pipeline_20261213_043237_003.txt`, 5.0.9464@f08f4a024, captured 13 December 04:32:34.920 Brisbane.

## 1. What the current source actually optimizes

| Source | Actual contract | Gap against the realized-runner goal |
|---|---|---|
| `truth/HunterSelf9462.kt:37`, `TARGET_RECIPE_9465` | Names `HUNTER9230_NEXT_RETAINED_CLOSE_STOP15_ARM25_GIVE15_COST3_V1`. | Identifies one research target. Naming it does not establish equivalence to every live exit path. |
| `truth/HunterSelf9462.kt:163`, `fitCausal9465` | Causal whole-mint/day split; available-label embargo; same feature recipe; first timely qualifying pick per mint. Training nets are clipped to [−30,+150] at 183, equal row weights, 80 trees. Cut is the training-score 80th percentile at 185. | Clipping is for training only, not reported returns, but +151%, +1,000% and +10,000% labels become the same training target. Repeated crossings still supply multiple training rows; the validation selection now counts the actual first qualifying mint. |
| `truth/HunterSelf9462.kt:111`, `stat9462` / `serves9462` | Counts +25–200% and +200% in diagnostics; SELF serves when selected n≥40, mean−SE>0, mean above baseline, and no worse than shipped when shipped n≥20 with finite mean. | The target-band counts, weekly throughput, invested SOL, fee drag and time in capital do not enter this serving criterion. It is a mean-return criterion with sample/uncertainty safeguards, not an optimizer of the owner's winner-count objective. |
| `truth/RunnerHunter9230.kt:212`, `simExit9230`; `grade9230` | Entry at the next retained bar close; stop at a 15% price decline, arm at a +25% peak, trail by 15%; fill at the next retained close after trigger, or last close; subtract fixed 3 percentage points. | No partial ladder, current live routing proof, reserve/rent accounting, per-ticket size, exact signature delay or capital concurrency. OHLC intrabar order is not fully observed; retained bars can be separated by quiet/data gaps. |
| `truth/RunnerHunter9230.kt:337`, `targetLine9461` | Retained simulated outcome counters. Pending 9465 adds explicit target-observed denominator coverage. | Old lifetime n is not the number of observations collected since winner bands were introduced. Do not divide old band totals by lifetime n or present these as a seven-day live achievement. |

The installed report makes the target gap visible without proving a weekly rate. Line 67 reports retained hunter picks n847 with one recorded +25–200% and zero recorded +200% band outcome, versus every-first-cross n10171 with 43 and five respectively; legacy denominator coverage is unknown. These are simulated target outcomes, not 847 live trades. Line 2326 reports four current dispatched picks, zero admitted in that labeler-stage counter, and no pick-to-fill samples; the named first verdict is explicitly not FDG or fill. A +3.5% pooled simulated mean cannot stand in for achieved realized winner counts.

## 2. The training recipe and the live owners are not identical

The live Hunter linkage is real: `BotService.kt:1842`, `doctrineTrail8630`, reads the position's management entry, checks its stored `hunterPickAtMs`, and offers `RunnerHunter9230.TRAIL_REASON_9230`. The Hunter live trail at `truth/RunnerHunter9230.kt:1041`, `trailDue9230`, requires **two distinct marks within 30 seconds** under the line. The simulation instead tests high/low inside a bar and fills one retained bar later. Those clocks cannot be silently equated.

Live Hunter positions also remain inside existing execution ownership. `BotService.kt:19848`, `evaluateRapidMonitorExit`, runs the trail only above catastrophe and hard-floor stops. `CoinExit9452.kt:120` recognizes doctrine and Hunter trails; `defer9452` at 191 and `partialHeld9452` at 200 allow the doctrine's profit side for doctrine lanes while retaining other ordinary-exit arbitration. `SpikeCapture7943.kt:121`, `rapidMarkOffers8144`, continues to offer doctrine ladder rungs beside the per-coin loss-side manager. `RunnerGrab7967.kt:71` defines +100%, +400%, +900%, +2,900%, +9,900% and +29,900% rungs, selling 25%, 18%, 25%, 25%, 25% and 22% **of remaining quantity**. The simulated Hunter target has none of these partial cash flows.

`RunnerDoctrine8584.kt:52` binds the immutable entry lane. Generic doctrine trails use two-mark peak confirmation (`trailDue8759`, 108), a stop-aware line (`lineWithStop8719`, 143) and a lane-proven keep where available (`liveKeep9135`, 86). A Hunter management entry selects its own branch; this is not proof the entire live lifecycle executes the simple Hunter simulation unchanged.

A separate exact source question remains open on the loss side. `CoinExit9452.risk9452` at 91 clamps three times the median own-coin swing to 8–15%. At the production call at 237, `liveRisk9462` (138) then applies `max(base,15)` for doctrine positions before the lane regret multiplier and 11.25–25% clamp. Since that supplied base cannot exceed 15, **own-coin swing cannot itself widen this doctrine risk above 15% at this call site**. Only the lane multiplier changes it. The comment describing own swings widening to 25% is stronger than this composition. This audit does not widen or tighten the stop: a future per-token risk repair needs its own before/after cases and preserved catastrophe/safety precedence.

## 3. Required objective evidence, coin by coin

### Build item A — one immutable evaluation receipt per actual buyable moment

Extend the existing scored receipt/decision episode, rather than inventing another candidate owner. It must carry full mint, market family/quote asset, immutable lane/setup identity, chain bar close, local observation time, feature recipe and vector, all provider observation clocks, producing model generation, selected score/cut, original fire ID and expiry. A denied candidate retains the exact refusal owner, evidence version and decision time. A later refreshed candidate is a new observation, not a rewrite of the old one.

Join only exact dispatched pick → candidate/intent → signed BUY → canonical position → signed slices → terminal economic event. Keep unknown joins visible. The current pipeline's symbol collisions demonstrate why this is mandatory: the traded Grokia `4htgg1WaAis8nui7d5PrHiou6YyNykzzA35yA53Vpump` differs from the +474% Grokia `5YdaGokuUeXsa7nkjZXbvfoxxpQHUiUW3q9gsrFfpump`; the catastrophic GPT6.3 `B5JToCEKt9GrzqYSrxt3hLf7JXCuugXXU2CdfRt9pump` differs from the +347% GPT6.3 `5Zqtjnmp8hswWR7q7Mss72iLtUfYXQ7saFvq6NGqpump` (pipeline 656, 710, 1181, 1190, 2091).

The row should distinguish witnessed peak opportunity, recipe-simulated result, quoted executable result, signed realized slice result and authoritative whole-position result. None should be labelled as another. Each return carries denomination, original/sold/remaining basis, quantity/scale and basis version/unit witness. A recovered position without original economics stays unknown even when its last two sales are signed.

### Build item B — an exact weekly target ledger

Use `truth/CanonicalFinalizedTradeBus6464.kt:509`, `terminalEnvelopes7863`, as the existing terminal-receipt view; original-position economic coverage still determines whether a result may be counted.

Derive the owner's headline from the underlying per-position receipts, with named Brisbane calendar-week and trailing-seven-day views. Include build/model/recipe boundaries, start/end coverage, unknown economics, retained historical imports and current open tails. Current-session report counters do not supply this ledger.

Use disjoint realized whole-position bands: **25% ≤ net return ≤ 200%**, and **net return >200%**, with further uncapped bands such as +400%, +900%, +2,900% and +9,900%. A 100x final multiple is +9,900% net return, not +100%. Signed partials contribute actual realized SOL and remaining inventory, but one position counts once; a partial hitting a threshold is not automatically a whole-position threshold win. Price reaching 100x is not the same as realizing 100x on original capital after earlier partials and fees.

Show every counted full position and signed event behind the totals. Keep a distinct observed-target denominator for historical recipes that predate band counters. The pending 9465 coverage repair is the prerequisite for honest future rates; it cannot recreate missing old denominators.

### Build item C — compare candidate objectives on the same feasible opportunities

Retain the current clipped mean model as a named control. Add research-only candidates, not immediate production gates:

1. A target-band predictor for probability of net ≥25% and net >200%, with additional tail thresholds kept uncapped in evaluation.
2. A ranking objective that values reachable winner counts and net SOL under the observed capital/turnover constraint, evaluated separately from simple return percentage.
3. A robust tail-aware return objective (for example a signed/log-scaled target or bounded influence plus explicit tail heads), so a +150% training clip does not erase all distinctions among larger runners.
4. Entry/hold/exit candidates evaluated jointly through the current live ownership recipe, with the present live recipe and the simple R10 simulation retained as separate controls.

These are comparators to implement and falsify. No candidate is presumed superior. Freeze features and thresholds at each decision; split full mints and days, embargo labels unavailable at the training boundary, and compare first qualifying selections on the same unseen time windows. Evaluate the same entry signal on non-runners and collapses as on winners. Unknown path order, missing entry quotes, unrecoverable fills and missing labels remain unknown rather than zero, a loss, or a retrospectively convenient later entry. Do not sweep thousands of settings and then present the best on the selection fold as independent validation.

A proposed promotion receipt must include per-mint changes in +25–200% count, +200% count, net SOL, losses, downside tail, capital occupancy and missed opportunities. Means and uncertainty intervals can summarize those paired rows; they cannot substitute for them. A candidate that improves a mean while deleting the requested winners should fail the stated target review unless there is an explicit, documented tradeoff. No untested numerical weights or new sample threshold are installed by this specification.

### Build item D — reproduce the actual costs, latency and remaining-position recipe

Replace no existing accounting truth. For each comparison, retain the simple fixed-3% research number and independently evaluate the candidate at its proposed funded size using the coin's venue and exact quote/route evidence. `truth/NetEdge8030.kt:254`, `preTradeCostPct8329`, already distinguishes active SOL curve cost from other venues; `truth/NetEdge8030.kt:501`, `entryCost8209`, owns proposed-size economics. Do not re-charge fees already included in signed receipt net. Identify priority/base/venue fees, rent locked/reclaimed, actual wallet deltas and residual uncertainty separately.

The report's current tradeable cash is 0.1022 SOL (3486); proposed minimum tickets are 0.05150 SOL (2241). At those observed sizes, cash alone funds one more complete ticket, not two, before additional reservation needs. Four current positions hold 0.2083 SOL principal. A claim of hundreds of weekly winners therefore needs an actual clock-ordered capital replay: available cash, reservations, finality delay, concurrency, partial proceeds, fees and open tails, without spending future proceeds early. The target is not established by extrapolating five closes over 22.8 minutes.

Use per-attempt timing. Current Grokia took about 493.4 seconds from first lane decision to ticket, then 3.5 seconds from its own sealed decision to fill (105); CHAR's first-lane-to-ticket was 385.8 seconds and its final leg 5.3 seconds (103). The training next-bar entry cannot be borrowed for a buy that became fundable much later. Evaluate fast, ordinary and adverse observed delay cases using the same token's ordered path. A quote expiry, provider refusal or ambiguous signature outcome remains a refusal/pending receipt, not an assumed fill.

For exits, bind a versioned recipe to the position's existing management entry. Replay the actual stop owner, two-mark trail, ladder shares of remainder, partial minimum economics (`sell/PartialNetEconomics8094.kt:29`) and each confirmed slice. Per-token held unit-basis corrections must invalidate incompatible comparisons. A time horizon ending with an open tail records its terminal mark separately from realized money; a one-hour research book does not establish a multi-hour or weekly final exit.

### Build item E — preserve the single live execution route

Any validated adaptive entry policy supplies a versioned advisory/validated selection to existing admission, safety, capacity and sealed-ticket owners. A validated hold/exit recipe supplies levels and intent to existing CoinExit/RunnerDoctrine/SpikeCapture arbitration and Executor. It does not submit a second sell, invent balance proof, bypass finality or weaken stops. Keep full mint/position/entry/generation checks and exact signature attribution through retries.

Only after the paired replay and publication receipt establish a supported change should that candidate become live authority. Unknown or stale policy evidence leaves the current first-trade fallback intact. A phone deployment then needs its own per-token result ledger before the target can be reported as achieved.

## 4. Required regression and evaluation cases

**Mandatory S10 acceptance (`docs/LOCKED_RULES.md:33`):** use the crossed-line baseline—a bar falling through an exit/entry line fills that crossed line, never a worse line merely checked first. Run the mandatory **+10-second reaction-delay sensitivity**, **both first-bar and level-pick starts**, and **day-by-day splits**. Report each fill assumption; unavailable intrabar order, quotes or delayed executable fills remain unknown. A result dependent on only one fill assumption does not ship. This is replay acceptance, not a new live delay.

- **Demand continuation:** causal buy pressure and executable quote improve while price runs; no later high, completed label or future fact enters the decision. Preserve a paying current-model case.
- **Healthy retracement versus trend break:** matched price paths with the same early features, one reclaiming and one breaking; compare stop/trail behavior at observed executable marks. Show per-token winners retained and losers exited, not only a higher average.
- **Liquidity collapse:** adverse quote/depth and rug/dev evidence must retain current emergency precedence, even with an armed runner or open tail.
- **Stale quote, feed gap and migration:** unavailable route/changed pool or denomination cannot become a zero loss, free fill, phantom peak or widened fire window. Same-bar order ambiguity stays explicit.
- **Partials and recovery:** sale shares apply to confirmed remaining quantity; full original economic proof is required for whole-position returns; duplicate signatures are idempotent; unknown historical BUY/partial chains stay unknown.
- **Timing:** exact final-signature clock and total decision delay survive first failure, retry, restart, replacement and re-entry. An unsigned ordinary retry must not duplicate an unresolved signed transaction.
- **Objective parity:** test +24.99/+25/+199.99/+200/+200.01 and +9,900% boundaries; uncapped raw outcomes survive serialization; old counts do not acquire invented coverage; clipped mean control and tail candidates are evaluated on identical unseen cases.
- **Capital:** simultaneous opportunities cannot spend the same SOL; a cheap percentage win that loses after fees fails its own realized-net test; adverse fill/settlement delays and remaining-tail occupancy are charged to the same position.

## 5. What 9465 changes, and what remains open

Pending 9465 restores proved current fired setups and native handoff; corrects current feature/birth/depth interpretation, causal Hunter attribution/continuity and learner maturation; corrects active profit/hold/pivot/promotion comparisons and raw-native restore; preserves receipt units and per-signature clocks; and wakes only narrowly classified definitive unsigned provider failures. These are real executable repairs. They neither replace the strategy objective nor prove the target achieved. The focused profit/telemetry receipt has 182 passing checks plus 47 preserved before-change controls (`analysis_9465_live_returns/implementation_receipt.md`). Full Android/release gates remain parent-owned.

## 6. Explicit remaining recipe and authority work

| Item | Current exact owner | Required additive work and acceptance |
|---|---|---|
| N225 ordered labels | `truth/ForwardLabelRecipe9043.kt:35`; `truth/ForwardReturnLabeler7731.kt:2982`→EdgeModel8537.learn | Preserve legacy values as legacy. Add ordered stop/trail/fill recipe, label availability, target ID and complete producer/loader/training/serving migration. Actual current owner returns −23 for both early trail/later low and early stop/later runner under unknown stop-fill default. Root witness: `analysis_9465_active_label_order/manifest.json` and `witness.log`. Do not equate horizon minima with first exit or “correct” all losses to wins. |
| N226 learned exit vector | `UnifiedExitPolicyHead.kt:173`, `UnifiedExitPolicyHead.kt:212`, `UnifiedExitPolicyHead.kt:345` / `UnifiedExitPolicyHead.kt:352` | Historical LIVE/PAPER vector semantics have no basis recipe tag. Current delivery/authority evidence prevents assuming the head is unserved. Version feature+label+weights together; compare actual candidate vectors and unchanged fallback on unseen tokens. 9465 direct give-back is typed separately; historical vector stays unchanged. |
| Legacy plan and CortexExit | `BotService.kt:1405`→`truth/TradePlan7739.kt:855`, `cortex/CortexExit7897.kt:204` | Raw chart targets, first-target latch, historical peak arming and learned position features form a distinct composite recipe. Establish current exact-token arming/cull/hold counterexamples and stored training compatibility before changing; keep structure stop independent and preserve “never ran” history. The NO_PROGRESS branch remains explicitly shadow-only. |
| Original-principal funding | `TailBag8034.kt:156`; `ExitTruthArbiterLive8144.kt:50`; `RunnerExitContract8136.kt:202` | Existing raw-return plus sell-cost funding recipe is retained. Resolve original cost, all confirmed proceeds/fees, remaining raw quantity and complete partial chain. Remaining-position net return alone cannot prove original principal recovered. Compare feasible residual funding at actual size; missing recovered lifetime stays unknown. |
| N228 remote Mode schema | `SolanaMarketScanner.kt`, ModeLearning export/import | Repeated unqualified cumulative export is stopped in 9465. A versioned idempotent epoch/receipt/delta migration, causal entry features and compatible remote consumers remain OPEN; no remote history silently reinterpreted or deleted. |
| N229 endpoint liquidity authority | `LaneAgeLiquidityTruth8140.kt:161`, `laneLiquidityRefusal8140`; `truth/ForwardReturnLabeler7731.kt:885` | QUALITY/BLUECHIP/DIP can be refused by endpoint CLOSE; five runner lanes stand aside. Report counters 1805/200/215 are calls, not unique missed profitable trades. At every binding caller, pair exact full mint/current frame with original compatible target recipe and losing controls; physical depth/sellability remains independent. |

Current profit interpretation is anchored by `truth/PositionDisplayTruth8078.kt:130`, `ProfitExitTruth8163.kt:160`, `RunnerLive8153.kt:130` and `HeldPositionPivotArbiter.kt:144`. The finite 242-reference inventory explicitly preserves gross native rungs, raw safety, historical no-progress/cull exemptions and old model inputs. No broad field substitution or new threshold was made.

**Still OPEN:** validated target-aware objectives; whole-Solana coverage; actual ordered live-recipe evaluation; original-position weekly ledgers; cash/fee/latency constrained forward comparisons; compatible learned feature/label migrations; per-token proof that paying runners survive actual arbitration/fills. Target convention is 25% ≤ net ≤ 200%, tail >200%, 100x ≥+9,900%. Test-green does not mean target-achieved.
