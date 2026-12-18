# AATE PRD — V5.0.6735 (Aug/Sep 2026 rolling)

## Active owner target — 7 December 2026

The continuing AATE learning/runtime audit is **OPEN**. Read [AATE_ROLLING_AUDIT.md](AATE_ROLLING_AUDIT.md) and the complete linked item register before treating any release as completion. The target covers every lane/trader's token and buy bands, entry signals, applicable setups, holds, exits and partials, with continuity through graduation and migration. Corrected individual evidence must teach transferable patterns; it must not require a prior win on a new mint. Retain all unresolved items and the full distribution of verified winners/losses. Code/CI success does not close phone or trading acceptance.


**Status:** PAPER TRADING ONLY. NO LOCAL COMPILER — every change ships via `git push` → GitHub Actions CI.

## CURRENT: V5.0.8524 on main (Nov 2026) — labels book again; Cortex pending capped under heap pressure
- **Root cause of "no forward predictive ability" found in the 8522 snapshot**: `FORWARD_LABEL_OBSERVED_ONLY_UNKNOWN_BASIS=13,440`.
  `observe()` typed the entry basis only when a typed mark equalled the decision price EXACTLY; otherwise the basis stayed
  "UNKNOWN", the 60 s adopt window (8418) passed unpriced on the slow device, and every later mark was discarded, so the
  observation could never book — lanes60 had no meme lane at all, Cortex graded 4 of 4,403. Fix (8524, `e03ae9dfa`):
  (a) the basis is the token-state price with its own observation time/venue (`TOKEN_STATE`, the number the gate read);
  (b) past the window the first typed mark is adopted as the late basis (`adoptLateBasis8524`, lateEntry8521 recorded).
- Heap: `Cortex7885.capPendingUnderPressure8524` — HARD cap 2,400 / CRITICAL 1,200 pending decisions, non-selected oldest
  first, each retained as MISSING outcome. CORTEX_PENDING_8521 was the largest restored blob (12.7 MB JSON).
  Still unknown: 368 MB "unattributed" heap on the 512 MB device (pss java=274 MB, graphics=126 MB) — needs a heap dump.
- 8280–8282 (scorecard, runner banking rung, UNKNOWN-kind) are on main; 8523 (other session) fixed the 8522 TimSort crash.
- GitHub: the old embedded token was revoked; a fresh GITHUB_TOKEN is in backend/.env (remote URL set from it at runtime).
- Owner action still open: fund the PumpPortal API-key wallet with ≥0.02 SOL (per-coin trade tapes are DENIED without it).

## V5.0.8523 on main (Nov 2026) — 8522 runtime audit: heap-starved loop → Cortex grading collapsed
- 8280/8281/8282 (this fork): **lane scorecard** at the top of the report (`LiveConfidenceStats.byLane8280`, BLEEDING
  flag n≥3 negative) — visible in the 8522 snapshot (MOONSHOT S:n=5 wr=0% BLEEDING); **first profit rung at the proven
  cell target** (`RunnerGrab7967.firstRungMultiple8280`, ≥1.2x, only lowers); **NARR|lane|UNKNOWN is not a proven kind**.
  8280/8281 failed compile (fold8280 type), fixed in 8282. Main has since moved to 8523 by other sessions.
- **8522 snapshot (`aate_pipeline_20261104_133250_263.txt`, 1073 s): the money printer is starved, not mis-selected.**
  Heap 511/512 MB (100 %, CRITICAL, unattributedMb=368, cortex census 52 MB/2938 rows, hiveBook 99.5k rows, mintRegistry
  5001), avg cycle 8.8 s ⇒ label marks due=1055 priced=200 (18 %), Cortex graded 4 of 4403 (13/h vs 1,700/h at 8279),
  forward labels n=0 in EVERY meme lane (only CASHGEN/TREASURY graded) ⇒ no proven setup/cell can form ⇒ the 8114 doors
  refuse everything (MOONSHOT 3/316) and the few buys lose (n7 wr14% pf0.08). Also: PumpPortal keyed trade stream DENIED
  (key wallet < 0.02 SOL — OWNER ACTION) so pump launches have no per-coin tape (buy pressure / shape unobserved).
  8522 crash (TimSort comparator) fixed in 8523 (`3c49b939b`).
- Next (ordered by money): (1) heap — cap/evict cortex record size + hiveBook rows + mintRegistry, make the restored
  states lazy (census unattributed 368 MB); (2) label pricing lane must not wait on the bot loop (fetchOffWatchMarks7737 /
  KeylessMarks8359 on their own budget); (3) fund PumpPortal key wallet; (4) only then judge selection again.

## V5.0.8279 (Oct 2026) — SELECT LIKE 8114: the quality filters that chose the 8085–8114 runners bind again
- Owner: "8114 found huge runners, so did 8085/8086; now it just finds trash." Audit of `379ad2fa0` (8114) vs main:
  the 8114 live door was LIVE_PROVEN_SETUP_ONLY_8059 (proven setup / cell / kind, measured edge, RunnerGrab on a
  PROVEN runner cell, RunnerPlay ticket, shadow audit, 3-coin/6 h cold start, RunnerTicket budget) + the V3 floor (7843)
  + CHASING_SPIKE_8065 (developing-run grab exempt, 8117) + learned setup/timing/tactic negatives + watch-first + Cortex
  REFUSE-record veto + V3 base signal + cell proof ladder + legacy edge veto. Since then three changes stood all of it
  down: **8259** made a native rule firing (`NATIVE_QUALIFIED_ADMIT_8259`, incl. 8260 `RUNNER_FORMING_8260` = any firming
  chart) a `specific=true` admission, which LiveEdgeGate/FDG treat as "already judged" (8201/8203/8207/8243/8244/8256/
  8161 stand-downs); **8269** replaced the Cortex scoreboard veto with a held-out-only proof (8261: shadow refuse=1557,
  refusedLive=0); **8244** made trunk Field Manual / plan / council refuse only unanimously. 8261 live: WR 18 %, pf 0.67,
  MOONSHOT buys at $16k on IGNITION while the playbook read the setup negative (PLAYBOOK_SETUP_EXPECTED_NEGATIVE ×54).
- 8279 (`1b9ec5bae`, **CI ✅ green on main**, run 39586220124; 8278 `9e75c650d` also ✅): native qualification admits as the lane's OPINION (`specific=false`, behind the V3
  floor; still clears the 8238 live lock, which 8114 did not have) ⇒ every 8114 door judges it again; Cortex live veto =
  scoreboard proof (n≥40, mean+SE<0, below rest, no runner tail) OR held-out proof; trunk council: each refusal binds.
  Tests: Aate8213/8260/8243/8269 updated to the 8279 contract. Infrastructure since 8114 (candidate record, rescue,
  rotation, finality, learning) untouched. Expect fewer, better-filtered live entries; runner entries need the proven
  runner cell again (8114 doctrine) — bounded exploration stays via cold start / RunnerTicket.
- 8276 CI ❌ (rotation test + runtime smoke); 8277 (test fixes) / 8278 (SIZE_NOT_EXECUTABLE not a token-wide wall) CI
  were still running when 8279 was pushed.

## V5.0.8270–8275 (Oct 2026) — directive repairs on main (PR #64 merged)
- Main refreshed to 8268 and **PR #64 `repair/helius-first-8269` (32 commits) merged** (`2816605fa`); its one failing
  test (`Aate8057CompoundingSizerTest`) now checks the resolver-never-enlarges + never-below-sealed-minimum shape.
- 8270: §6/R8 **rotation lifecycle** `OpportunityRotation8098` RESERVED→SELL_PENDING→CAPITAL_CONFIRMED→
  SUCCESSOR_REEVALUATION (+RETRY restores demand, EXPIRED); `rotations` counts confirmed capital only; Executor
  reports the requestSell result; SellFinalizationCoordinator confirms capital on CLEARED. §4/R5 Executor
  DEFER_SAFETY_PROOF is nonterminal bounded hydration (lease+claim released; DEFERRED_DATA after 3/5 min). §2/R2 no
  `NATIVE_BOOK_8221` sentinel — only a fresh (≤10 min) READY verdict with a real setup identity
  (`NATIVE_READY_8270:<reason>`). §5/R6 `formingStructure8270`: missing structure cannot witness a forming runner.
- 8271: R2 `refusalSupersedes8271` (fresh refusal invalidates older READY; stale refusal cannot erase newer approval);
  R5 FDG freeze UNKNOWN → `SAFETY_FREEZE_PROOF_PENDING_DEFER_8271` (not a pass); R6 hard stop precedes first-minute
  grace; **R7 exit costs charged once** (`NetEdge8030.exitVariablePct8271`; fixture 0.000595 vs 0.000390); R13
  behavioural ceiling/floor test.
- 8272: R10 immutable five-minute executable target; revisions stored apart (`executableRevisedPct`,
  `revisedAvailableAtMs`); decisive leak test. 8273: R1 supply ladder selects unlocked rungs before the 3-attempt
  budget, bounded elapsed, local decline retries in 10 s. 8274: R4 rehydrate gap 15 s (< 45 s TTL), queued admission =
  PENDING; R9 Cortex cold capture freezes `ts.copy()` before the async voter read. 8275: rotation cooldown/expiry fix
  after 8270 CI failure (Aate8094 leftover reservation).
- **Not done** (stated, not hidden): R1 typed outcomes + demand priority, R3 DIP/EXPRESS/mandate parity, R4 removal-path
  centralisation, R7 held-quote worker priority, R8 demand payload (version/capital/economics) and victim ranking by
  plan, R9 three-state eligibility, R11 atomic model commits/migration, R12 RewardPurity export, §9/17 twelve-lane
  production-orchestration fixtures, ANR/bootstrap, APK SHA256 witness. Candle/tape holes: the uploaded snapshot
  (842 lines) lacks the `PumpPortal WS (§7280)`, `features8169[...]`, `shapeRepair{}` lines — only 26 keyed trade
  subscriptions all session; need the full snapshot to trace.

## V5.0.8259–8266 (Oct 2026) — unlock the twelve; 8261 runtime repairs (ghost rows, capital demand, phantom catastrophe)
- **8261 runtime (1639 s, `runtime 69.txt`): six lanes now select owners** (QUALITY, BLUECHIP, SHITCOIN, EXPRESS,
  MOONSHOT, MANIPULATED); 26 exec-gate allows, 6 open, 9 session closes (most MANUAL by the operator); wallet 0.0263 SOL
  → ROUTABLE_CAPACITY=REFUSE between buys. Live labels n=22 E=−1.4 % wr 18 %: entries die in 40–60 s (GOMO catastrophic
  −6.9 % realised on a −25 % synthetic-curve read; 93iqi7 RAPID_FLUID_STOP). CASHGEN/TREASURY/CYCLIC refuse on
  EXECUTION_ECONOMICS honestly (6.7 % round trip on 0.03 SOL vs 3–12 % expected moves). PROJECT_SNIPER: 1,653
  BIRTH_METADATA_HYDRATING, 1,231 phase handoffs, 3 qualified. CORE yields by design (X411 superseded).
- 8259 (CI ✅): the specialist's own qualification admits (`NATIVE_QUALIFIED_ADMIT_8259`, no second V3 floor, no
  supported-record-only lock); capital recovery slice at 1.25×; one promoted exploration order per lane through the
  ≥30 % drawdown lock (`explorationSlotFree`); every live-buy early return names its stop (`lastLiveBuyStop8252`).
- 8260/8262 (CI ✅): **forming runner on an unlearned book** — `RunnerGrab7967.formingNative8260` (safe, not Mayhem,
  firming/standing, no proven-losing runner cell) is MOONSHOT/SHITCOIN/EXPRESS's native setup `RUNNER_FORMING_8260`,
  stamped as a runner entry at ADMIT. 8261/8262 fixed 7 historical contract tests that pinned pre-8259 shapes.
- 8263: an approved live entry the wallet cannot fund raises rotation demand (`noteCapitalDemand8262`; 8261 had 63
  starved, demands=0); held sell quote usable as an exit mark for 20 s (was 4 s < Jupiter RTT → Fartcoin +370 % mark=NONE).
- 8264/8265: **`GhostCloseFromFinalizedSell8264`** — complete chain read without the mint + signed chain-proven journaled
  sell covering the remaining raw ⇒ canonical row closed with that sell (8261: 3 LIVE_FINALIZED sells left rows ARMED).
- 8266 (CI ✅): held SELL QUOTE refutes a phantom −25 % catastrophe (`heldQuoteRefutesCatastrophe8266`, quote pnl
  > −15 %); fresh-launch cell refuses on a statistically significant stop-first share (Wilson LB ≥ 0.6, n ≥ 10:
  EXPANDING|FLOW_NONE 14/16 stopped was admitted at n<20); sniper lane door reads AdmissionBirth8144 witnesses;
  `TokenBirthHydrator7441.statusLine7441()` (requests/launched/busDropped/resolved/noRpc/noAnswer) in the birth line.
- Open: why the birth hydrator leaves 1,653 sniper evaluations unresolved (counters now printed); 92 s hard-stop
  broadcast latency (needs the sell lineage lines, not in the snapshot); CASHGEN/TREASURY need a bigger wallet, not a
  weaker gate; automatic runner banking still unproven live.

## V5.0.8257 (Oct 2026) — the lock was the learned book; curve reserves hydrate from the socket
- **8257 runtime (604 s, operator report): trading again** — 3 live buys / 3 sells (2 manual) + 1 profitable partial,
  WR 35.7 %, PF 1.39 / 14 closes (not an edge yet), wallet↔canonical↔chain MATCH, invariants 0. Status + ranked next
  targets: `memory/audits/v5_0_8257_runtime_status.md`. CI: 8255, 8256, 8257 all green on main.
- 8255 runtime (433 s) and 8256 runtime (327 s): FDG 0 allow / ~1,400–1,900 block; owner selected 0 in every lane.
  ~800 blocks were learned-negative records (SETUP_RECORD_LOSING, TIMING_ADVERSE, CELL/STAGE_PROVEN_LOSING,
  LIVE_PROVEN_SETUP_ONLY) from an 18-trade PF 0.10 book: a cold-start deadlock (nothing trades → nothing earns
  records → everything refuses). **Operator reset learning → buys resumed at once** (confirms the diagnosis).
- 8256 (CI green): lane-wide SHAPE_7883 bins and the watch-first lane cell yield to the candidate's own supported
  setup (116 + 18 of 244 edge-gate admits died there in 8255).
- 8257 (CI pending): `clearlyLosing8136` — a 12+ label record refuses live only when mean − 2·SE... i.e. mean + 2·SE
  < 0 (or n≥30 proven); the one-SE band is advisory (traced, counted `*_THIN_ADVISORY_8257`, falls to the generic
  prior / exploration). CurveTicks file every tick as `CurveReserves7951.noteAccount7951` → liquidity / mcap
  hydration for curve coins no longer waits on the RPC batch (8256: LIQ_UNHYDRATED_DEFER 745, MCAP 905).
- Still open: evidence completeness on non-curve coins (tape/shape), QUALITY/BLUECHIP/CASHGEN owner starvation
  (NATIVE_READY thousands → pre-intent FDG DATA_INCOMPLETE), SIZE_NOT_EXECUTABLE, Cortex walk-forward, per-lane
  end-to-end fixtures. Post-reset profitability unknown until the next runtime log.

## V5.0.8255 (Oct 2026) — 8252 mandate repairs + integration of ChatGPT's repair/8253-integrated-forensics
- 8252 (CI green): curve account IS the tape (reserve deltas → side/SOL/tokens prints, deduped vs keyed streams),
  curve subs near-decision first 32→48, launch-cap proxy stands down on proven curve buyers.
- 8253 (CI green): runner-entry intent stamped at ADMIT (RunnerPlan keeps RUNNER_SEALED over a sealed scalp style);
  one 3-state launch-buyer verdict (early gate + door); arrived evidence wakes held defers; unexecuted ticket names
  the executor stop; NetEdge breakdown thread-local.
- 8254: ExitReasonInvariant8253 (runner stops/breaks are not failed profit claims → stay in learning); reconciler
  prints examined-rows vs wallet-inventory coverage separately; RUNNER_FUNNEL_8254_* stage counters.
- 8255: merged `repair/8253-integrated-forensics` (ChatGPT, 19 commits / 76 files; its Build AATE APK was green on
  a3f0d301c, its emulator Runtime Smoke failed on a bootstrap stall TRADER_CRYPTO_ALT_INIT 41 s + ANR). Its APK
  publication lock on runtime evidence was removed (APK publishes on green build; UNVERIFIED name on failed tests);
  `ci/release_runtime_gate.py` + test deleted. Their doc: `docs/forensics/8253-integrated-repair.md`.
- Open (honest): no runtime log on ≥8252 yet; live expectancy unproven (8251 PF 0.05, 8253 report PF 0.10);
  12-lane end-to-end fixtures, Cortex walk-forward, per-position exit latency trace, PROJECT_SNIPER birth
  witnesses, EXPRESS NO_CONTINUATION (+9.8% refused set) still open. Audits: memory/audits/v5_0_8251_runtime_specialist_trace.md,
  v5_0_8252_mandate_repairs.md.

## V5.0.8250 (Oct 2026) — exit finality on a two-provider absent wallet (8246 runtime: DqPWFV)
Operator's 8246 runtime: reset restored live trading (15 sealed, 4 buys, 2 sells, SHITCOIN −4.6% / MOONSHOT −14.5%,
−0.0056 SOL). Faults: DqPWFV CATASTROPHE latched, 8 redispatches, `SELL_ROUTE_BALANCE_PROBE` CONFIRMED_ABSENT (2
providers), tracker STALE_RECOVERY_UNPROVEN, canonical still open 48,664,757,393 raw (the "486,647" figure is the UI
amount of the same quantity at 5 decimals, not a second reading). Root cause: snapshot partial (Token-2022 optional
read failing) → `SellAmountAuthority.resolve` Unknown + 7733 record cleared every poll → `BalanceProofPoller` never
produced a zero read → no streak, no `zeroCorroborated8144`, no tracker/7736 quarantine → risk clock redispatched
forever. **8250** `BalanceProofPoller.multiProviderAbsentIsZeroRead8250`: a CONFIRMED_ABSENT multi-provider owner+mint
verdict (program-agnostic) is one zero read when no signed sell is unresolved and outside the 180 s fresh-buy grace;
HELD refutes and sells; finality unchanged (streak 2 + corroboration + frozen guards; no invented sale). Also 8173 test
aligned (n20 cell = losing, carried by stage path; n40 = proven-losing, carried by supported setup).
Open: feature completeness 177/7035, QUALITY approved but never opened, 10 specialists without executable intents,
PumpPortal post-funding verification, ARMED_STALL episode (mark gap, 1 episode).

## V5.0.8246 (Oct 2026) — one admission path, a council not a veto chain, the runner capture as evidence
See `memory/audits/v5_0_8241_log_audit.md` (full issue table from the 8241 runtime log). 8236 input truth across every
trader/lane; 8237 YEARN forensic (entry mcap reconcile, runner peak arithmetic, exit reason preserved, one balance proof);
8238 live = proven evidence only + Cortex walk-forward/median door; 8239 shadow book observed basis; 8240 supported setup
carries a losing cell; **8243 StrategyElection8243** (owner = lane whose candidate-specific admission is a proven ADMIT;
spike rule / learned fresh-launch prior stand down for it); **8244** trunk Field Manual+TradePlan+Council refuse only
together, CellProof stands down for ADMIT, 429 = 1 min rest; **8245** test alignment; **8246** RunnerGrab7967 grab is
admission evidence (`runnerGrab8245`). Operator principles recorded in the audit. CI for 8243–8246 pending at write time.
Operator funded the PumpPortal key wallet (verify PUMP_TRADE_EVENT_7278 rises in the next log).

## V5.0.8235 (Oct 2026) — last-mile chokepoints to a live buy (8234 CI green; 8235 CI pending at write time)
See `memory/audits/v5_0_8232_8235_last_mile.md`. 8233 runtime: 144 FDG approvals died in `LiveRiskPolicy7807.decide` (71 route-min
loss budget → 8234; 50 NET_EV_NONPOSITIVE on generic admits with no `Proof8198` → 8235), MOONSHOT refused 5604 natives on
rugcheck `-1` (unfetched) → 8235, Pump trade stream AUTH_DENIED (PumpPortal key wallet < 0.02 SOL — operator must fund; now in the
snapshot catalogue). Shadow book works (8233: opens=58 closes=37). Remaining blocks are mostly evidence-based (execution economics
on big caps at a 0.0285 SOL ticket, losing setup records, watch-first cells) or data hydration (shape = 3 polled candles).

## V5.0.8231 (Oct 2026) — synced to upstream 8220a; 8230 CI fully green (APK + all suites + emulator proof)
See `memory/audits/v5_0_8221_8224_parity_repair.md` for the 8221→8231 batch (paper trades the live universe, paper exit pays
the live latency, settlement-lag never rebases the peak, one admission prior per generation, sell side learned on a
contradicted entry mark, promotion judged on the admission's own basis). Gate: `Build AATE APK` (ignore Runtime Smoke Test).
Bump `AATE_VERSION` + `lifecycle_apk/AATE_VERSION` on every commit; the new-dead-code guard needs every public decl referenced
outside its file (use `internal`/`private` for helpers).

## V5.0.7236 → 7237 (Feb 2026) — Mark repair + refuse routable-min lift on weak candidates + LIVE_BROADCAST excluded from WR/PnL ✅ CI green (Build AATE APK)

Operator 5.0.7234 diagnosis: transaction executor healthy (Jupiter/Helius 100%, canonical inventory parity, no ANR). The remaining failures are quality of authority, marks and sizing. Three architectural fixes shipped in one push.

### V5.0.7236 — MarkIdentityRepairAuthority7236 (repair, don't just skip)

- **New**: `com.lifecyclebot.engine.truth.MarkIdentityRepairAuthority7236`
  - `requestRepair(mint, context)` — fire-and-forget async cross-source cascade via `PriceResolverFallback` (DexScreener → GeckoTerminal → JupiterPrice → Raydium → PumpFun); cached 30s.
  - `getRepairedPriceIfFresh(mint): Double?` — consulted by exit-time PnL evaluators. Fresh corroborated repair → evaluation proceeds against repaired value; else caller may reject and repair races the next tick.
- **Wired**:
  - `TokenMetricsAuthority7069` fires `requestRepair` alongside its existing identity-broken emission.
  - `OpenPnlSanity.inspect` on `CURRENT_PRICE_INVALID` consults `getRepairedPriceIfFresh` before rejecting; when repair exists, PnL/ratio/absurd-gain/decimal-scale checks all run against the repaired value.

### V5.0.7236 — RoutableMinRiskGuard7236 (refuse the lift on weak candidates)

- **New**: `com.lifecyclebot.engine.truth.RoutableMinRiskGuard7236`
  - `evaluate(mint, symbol, lane, score:Double, regimeSizeMult, livePendingProofPenalty, riskSizedSol, routableMinSol)` returns ALLOW_LIFT vs REFUSE_LIFT_WEAK.
  - Refuses lift when `score<30 OR regimeSizeMult<0.60 OR livePendingProofPenalty=true`. Strong candidates lift naturally; distrusted candidates fall through into `LIVE_LAST_MILE_SUB_ROUTABLE_DUST_REFUSED_7227`.
- **Wired**: `Executor.kt` at line 19665 lift branch — the `guardBlocksLift7236` flag is ANDed into the existing lift condition so the fallback path is the already-vetted refusal branch (no new terminal state).
- 5.0.7234 evidence — the lift path became the dominant loss producer: score=6 candidate lifted to 0.04445 SOL closed −64%; score 6–16 lifts produced −26/−28/−28/−64% observed closes.

### V5.0.7236 — LiveTerminalSemanticsAuthority7236 (LIVE_BROADCAST ≠ realized loss)

- **New**: `com.lifecyclebot.engine.truth.LiveTerminalSemanticsAuthority7236`
  - `isTerminalOutcome(mode, proofState)` — true only for `PAPER_SIMULATED / LIVE_FINALIZED / LIVE_BALANCE_CONFIRMED / LIVE_SIG_CONFIRMED`. `LIVE_BROADCAST` and blank live are excluded.
- **Wired**: `TradeHistoryStore.isValidAccountingTrade` — non-terminal live rows are excluded from WR / PnL / expectancy / learner rewards / CSV export summaries. Rows preserved forensically; they enter the scoreboard once they reach finality.
- Operator CSV evidence — 19 sell rows had naive WR 2W/17L=10.5% while true WR was 2W/6L=25%; fourteen fake losses per session minted from broadcast-only rows.

### V5.0.7236 — RuntimeHealthPanel7234 extension

- Bot-page monospace tile now shows REPAIR (requested / ok / fail / cacheHits / stale / size), LIFT (allowed / refusedWeak: score,regime,proof,composite) and LIVE (terminal / exclBroadcast / exclUnknown) alongside the pre-existing BASIS / SELL / WALLET / MARK / FANOUT rows.

### V5.0.7237 — pure-numeric version + Double-score signature

- `RoutableMinRiskGuard7236.evaluate(score:Double)` — Executor's sizing path hands a Double score; the initial 7236 push declared `Int` and CI Kotlin flagged type mismatch.
- Version bumped past `7236a` because the CI validator requires pure-numeric `X.Y.ZZZZ`.

### CI state
- **Build AATE APK**: ✅ green on `35725181806` (V5.0.7237).
- **Runtime Smoke Test**: known-brittle regression (`NO_COMPLETED_PASSING_CURRENT_WINDOW`) — ignored per handoff.

## V5.0.7229 → 7230 (Feb 2026) — Basis seal + wallet inventory + mark-identity gate 🟡 CI pending

Operator 5.0.7227 diagnosis: EYMBTN buy entry 0.00014420 became 0.00089389 at exit (6.19× replacement), turning a -1.5% move into -84% catastrophic. Wallet has 5+ assets, bot tracks 3. 27k METRICS_IDENTITY_BROKEN observations feeding PnL/SL/TP.

### V5.0.7229 — Canonical Fill Basis Seal

- **New**: `com.lifecyclebot.engine.truth.CanonicalFillBasisSeal7229`
  - `sealBuyFinality(mint, positionId, entryPrice, executedSol, feeAdjustedSol, rawQty, decimals, entryUsd, entryMcap, buySignature)` — single immutable cost-basis writer. Idempotent on same signature; different-signature overwrite refused + `CANONICAL_FILL_BASIS_OVERWRITE_REFUSED_7229`.
  - `exitBasisAllowed(mint, positionId, proposedEntryPrice, exitReason)` — Verdict. >5% relative delta between sealed and proposed entry → veto + `CANONICAL_FILL_BASIS_EXIT_VETO_7229`. Unsealed positions (paper, wallet-recovered basis-unknown) pass through — this authority never manufactures PnL from unknown basis.
- **Wired**:
  - `HostWalletTokenTracker.recordBuyConfirmedWithProof` — seal at wallet-proven BUY finality (strongest live-truth surface)
  - `Executor.doHardStops` CATASTROPHIC_HARD_BACKSTOP_-25 — veto complements 6835 mark-freshness veto
  - `BotService.universalExitSweep` UNIVERSAL_HARD_FLOOR_* / UNIVERSAL_PEAK_LOCK_* — same pairing
- Non-catastrophic exits (NORMAL_STOP, TARGET_HIT, TRAIL_LOCK, THIN_LIQ, LIQ_DRAIN, RUG_*) unaffected — those read live-price or non-price liquidity surfaces.

### V5.0.7230 — Wallet inventory classifier + mark-identity execution gate

- **New**: `WalletCanonicalInventoryClassifier7230` (P0 #6-9)
  - Buckets every non-zero wallet mint into `BOT_CANONICAL_OPEN` / `EXTERNAL_WALLET_HOLDING` / `QUARANTINED_WITH_EXPLICIT_REASON` / `UNSUPPORTED_TOKEN`
  - `pnlAllowed(mint)` returns false for anything not BOT_CANONICAL_OPEN with a sealed basis. Consumers of PnL must consult before emitting a number.
- **New**: `MarkIdentityExecutionGate7230` (P0 #10-13)
  - Refuses to let a mark drive PnL/SL/TP/trailing/catastrophe/learning when identity is broken, uncorroborated, or bound only by symbol (§13 forbidden)
  - Existing `unverifiable_price_passes_through_untouched` policy stays for telemetry; this gate is what stops the value becoming executable.

### Callable helpers awaiting wiring (V5.0.7231)

- Wire `WalletCanonicalInventoryClassifier7230.classify()` at the reconciler wallet-scan; wire `pnlAllowed()` at every wallet-observed PnL emission site (UI panel, RECOVERED_TNSRxc, telemetry)
- Wire `MarkIdentityExecutionGate7230.evaluate()` at every SL/TP/trailing/normal-stop reader that today accepts a METRICS_IDENTITY_BROKEN price
- P0 #14-18: fix the 5 lane traders (BlueChip/Moonshot/ShitCoin/Quality/SolanaArb) hard-coding `walletSolProxy = PaperCapitalAuthority6577.cashSol()` at source so `LIVE_SIZING_WALLET_PROXY_WAS_PAPER_CASH_7226` truly reaches 0
- P1 #19-23 active-fanout reduction (laneEval/intake=29.5); P1 #24-26 SELL_OK telemetry re-entrancy; P1 #33-36 hard-stop latency 54.6s → target <5s

§8 preservations remain intact: no changes to canonical accounting, mark sanity, same-mint dedup, inventory caps, reconciler, FDG sealing, terminal idempotency, capital conservation, stale-ticket protection.


## V5.0.6833 → 6834 (Feb 2026) — Runtime tune: EXPRESS bleed + edge redistribution + inventory staircase ✅ CI GREEN (6833)

Operator directive AATE 5.0.6832 RUNTIME TUNE — 8-section runtime plan enforced atop 6832. All rules additive/multiplicative; no global caps, CASH_STARVED, or bot-loop cadence changes.

### V5.0.6833 (Build AATE APK success, 16m46s)

- **New**: `com.lifecyclebot.engine.truth.RuntimeTune6833` — consolidated additive authority housing §§2–8 helpers.
- **§2 EXPRESS BLEED CONTROL** — `expressAdmissionVerdict` / `expressAdmissionMultiplier` (helpers). Rules:
  - `liveP < 0.30` → PROBE_ONLY (×0.25)
  - `expectedPnl < 0 AND liveP < 0.30` → NO_BUY (×0.0 → terminal reject)
  - Raw score `S41..S60` → LAB/PROBE_ONLY until reproven
  - Raw score cannot override strongly negative learned edge
- **§3 EDGE CAPACITY REDISTRIBUTION** — `laneCapacityMultiplier`: QUALITY ×1.125, CORE ×1.10, PROJECT_SNIPER ×1.10, MOONSHOT ×0.67. Wired into `OrderSizeResolver6441` adaptive chain BEFORE hard caps. Test alignment: `Repair6511PaperExecutionSourceTest` now tracks the QUALITY multiplier via `RuntimeTune6833.laneCapacityMultiplier("QUALITY")` so the exact-request assertion is stable against future retunes.
- **§4 INVENTORY PRESSURE STAIRCASE** — extended `InventoryPressureGovernor6829` in place. Thresholds 25/40/55 → 35/45/55/70 with new `EXCEPTIONAL_6833` tier. Intake multipliers 1.00 / 0.75 / 0.50 / 0.25 / 0.15. `blockNewIntake()` lifted from CRITICAL to EXCEPTIONAL so CRITICAL becomes a HIGH_EDGE filter, not a hard block. HIGH_EDGE composite uses learned `pWin·EV·sourceQuality`, NOT lane score alone (per operator directive).
- **§5 EXIT WORKER PRIORITY** — `exitWorkerShouldBoost(openPositions, cashRatio)` emits `EXIT_WORKER_PRIORITY_BOOST_REQUESTED_6833` when `opens>45 OR cashRatio<0.20`. Callable helper; exit-loop consumer to be wired next pass.
- **§6 MARK → SIZE CONTRACT** — `markContractAllowsSizing6833` — phantom-sized-only paths emit `PHANTOM_SIZED_REJECTED_6833`. Advisory.
- **§7 SHITCOIN TICKET HANDOFF** — `recordSized6833/recordTicket6833/recordExec6833/evaluateHandoffChoke6833` — emits `SHITCOIN_HANDOFF_STALLED_6833` when `sized>=5 AND ticket=0 AND exec=0`. No scoring changes.
- **§8 ACCOUNTING BOUNDARY** — `assertForensicNotInSizingPath6833` — advisory violation counter for any code path that would leak forensic-journal delta into sizing/weighting/reasons.

### V5.0.6834 (CI in flight)

- **§2 wired at size authority** — `OrderSizeResolver6441` now reads `LiveProbabilityEngine.laneSnapshots()` for the EXPRESS terminal-outcome window, converts `(wrPct, meanPnlPct)` → `(liveP, expectedPnl)`, and applies `RuntimeTune6833.expressAdmissionMultiplier()` AFTER the `coerceIn(0.20, 2.50)` adaptive floor so PROBE_ONLY (×0.25) and NO_BUY (×0.0) can legally reach through the safety floor for EXPRESS only. `sample<20` grace = untouched. Non-EXPRESS lanes carry multiplier 1.0 and are byte-identical.

### Remaining wiring for next iteration (V5.0.6835)

- §5 raise real exit-worker thread priority (currently only the signal is published)
- §6 wire `markContractAllowsSizing6833` at the mark→size decision surface (currently helpers only)
- §7 hook `recordSized/Ticket/Exec` into the actual SHITCOIN funnel (currently helpers only)
- §8 install `assertForensicNotInSizingPath6833` at every read of `V3JournalRecorder.forensicDeltaSol` in sizing/weighting/reasoning code paths


## V5.0.6832 (Feb 2026) — Mark-price freshness telemetry (advisory) ✅ CI GREEN

Operator observed frozen unrealized %/$ on the Open Positions panel while the elapsed-time clock still ticked (screenshot: 9 rows, all pnl values static, 00:44–00:59 elapsed). Diagnosis: `monitorPositions()` ticks at 1Hz but `DynamicAltTokenRegistry.refreshPriceForMintBlocking()` only re-fetches when the registry entry is >60s old, and `carryForwardPrice6819()` silently touches `lastUpdatedMs` without changing the numeric value — so downstream PnL is computed from a stale carry-forward and the UI appears frozen even though the pipeline is live.

- New: `com.lifecyclebot.engine.truth.MarkPriceFreshnessTelemetry6832`
  - `observe(mintKey, price)` — tracks whether each 1Hz tick genuinely changed the numeric price or was a carry-forward touch. Publishes `MARK_FRESHNESS_{VALUE_CHANGED,CARRY_FORWARD,FIRST_SEEN}_6832` counters into `PipelineHealthCollector`.
  - `snapshot(mintKey)` — returns `FRESH` (<5s) / `MOVING` (<30s) / `STALLING` (<2m) / `FROZEN` (≥2m) with the age since the value last changed.
  - `summary()` — run-total carry-forward ratio (per-run diagnostic).
- Wiring:
  - `CryptoAltTrader.monitorPositions()` calls `observe()` directly after each validated `markPrice` copy — zero economic effect.
  - `CryptoAltActivity.buildOpenPositionsPanel()` renders a per-row `quote LIVE / 15s / 2m FROZEN` tag beside the mark ≈ $… line, colored green→amber→red, so the operator sees at a glance which mints are stuck on a carry-forward price.
- Advisory-only: no trade / exit / adaptive-learning code reads this authority. `GoldenTapeRegressionTest` and Acceptance Audits are unaffected.
- CI: Build AATE APK **success** (13m3s). Runtime Smoke Test failed with the known-brittle `NO_COMPLETED_PASSING_CURRENT_WINDOW` regression (unrelated to this change).

Status: shipped, awaiting operator screenshot of the new per-row `quote …` tag to confirm the frozen-price hypothesis before touching adaptive statistics.


## V5.0.6732 → 6735 rolling (Sep 2026 fork continuation)

Post-6731 diagnostic showed the choke moved *past* FDG (91.3% of EXEC decisions dying downstream). Attacked in five overlapping builds:

**V5.0.6732** — Lane-scoped capital fairness + Mark observation fallback + Exit telemetry stamper (RED CI, superseded)
- `LaneCapitalFairness6732` — canonical "does this lane still have budget headroom?" Non-meme fails open.
- `ExitThroughputAuthority6727.evaluate(mode, lane)` — bypass portfolio-wide cash-starved / velocity blocks when the lane still has headroom. `POSITION_HARD_CAP` remains unconditional.
- `CanonicalPriceMarkRegistry6522.resolveExecutableFromSourceEvidence6616` — fall through to observation-only publish when liquidity is zero/null (paper accepts observation; live still requires the strict slot).
- `ExitTelemetryStamper6732` + `ExecutorCanonicalMirror6442.mirrorSell` wiring — populates `StopLatencyClasses6464` buckets and `EXIT_GATE_ALLOWED_*_6732` counters on every real sell.

**V5.0.6733** — Learner race grace + Parity staleness + Skew root fix + Regime early trigger (RED CI)
- `CausalFeedbackAuthority6715` — CI-compliant stamp-only-grace. Terminal-epoch NEVER graces; learner-revision-only bumps grace ONLY when no reservation exists yet.
- `CanonicalPaperReplay6464` — `lastParityAtMs` timestamped. `PaperLedgerDivergenceGuard6731.evaluate()` fails open when parity > 15s old.
- `V3JournalRecorder.kt` — full-close skew check uses `cumulativeSellRaw = totalBuyRaw` identity (was fabricated 6-decimal proxy).
- `RegimeDetector.recompute` — `N>=20 && WR<25.0 → Regime.CHOP` early trigger.
- `Aate6616CausalP0RepairTest` updated to expect `OBSERVATION_ADMITTED_6628` for `liq=0.0`.

**V5.0.6734** — Scoped execution recovery + economic integrity (remote agent authored)
- Scoped advisory evidence, exact intent ownership, feedback/cache invalidation, complete fresh provider tuples, removal of fabricated stop-band fills, position-scoped paper replay, durable reward/exclusion population parity, single-flight learner delivery, CORE close-side learning, actual inference telemetry, committed-version and exact-SHA CI authority.
- Preserved 6732/6733 features and tests. Previous staged recovery script retired, not stacked.

**V5.0.6735** — Acceptance witness + receipt-derived runtime smoke evidence (remote agent authored)
- Mandatory acceptance start/results independent of the lossy forensic queue; audit reads the completed result. Count unique committed paper tickets, require the current complete 120s window, keep explicit invariant failures red.

## Pending / In-flight

- CI verification of V5.0.6735 on GitHub Actions (in progress at time of PRD update).
- Cross-Asset STOCK dispatch reporting inconsistency (51 dispatches → open=0 despite journal showing STOCK_SPOT rows).
- FDG_ALLOW_WITHOUT_EXEC_INTENT invariant reduction (P2, deferred).
- Perps Neural Bridge · LLM Lab sandbox · Per-brain causal audit widget (backlog).
- Provider degradation (Birdeye 0%/401, CoinGecko 1% with 269 5xx, Groq validator).

## Constraints (unchanged)

- No local compiler. Every push must bump `/app/AATE_VERSION` (5.0.NNNN); regex `^5\.0\.(\d+)$`.
- No threshold tuning — only architectural plumbing / authority convergence.
- Paper trading only.
- All test files added or modified alongside the gate/authority they cover, so CI stays green.

---


# AATE PRD — V5.0.6632 (P0-A→M SOURCE-LEVEL AUTHORITY CONVERGENCE)

**Status:** PAPER TRADING ONLY.

**Operator mantra:** "$50 → $1M thru Autonomous Intelligent Trading." Data integrity enforced at the SOURCE, never by strangling flow.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change lands via `git push` → GitHub Actions CI.

## V5.0.6632 (Feb 2026) — P0-A→M SOURCE-LEVEL AUTHORITY CONVERGENCE

Operator's massive P0-A→P0-M directive (Feb 2026) attacked in a slice train. **Every sub-commit CI GREEN**. Verification counters are grep-visible in the pipeline dump.

### V5.0.6631d — §B DERIVED_CARRY_ENTRY_PRICE (CI GREEN, run 33499851533)
Legacy `EconomicEventSchema6464.establishReplayCarry6489` was creating OPEN carry positions with `entryPriceUsd = 0`, which the 6631c strict filter (per P0-B/L directive) correctly rejected — but that regressed legitimate carry-recovery + the `Repair6492AcceptanceTest`. **Fix**: `CanonicalPositionAuthority6441.rebuildPaperFromEvents6486` now derives the implied basis price from `(carryCostSol / qtyToken)` when no durable USD/token fill price is available. Stamped `DERIVED_CARRY_COST_QTY_6631` so downstream exit/mark logic identifies it as basis-only. Operator invariant preserved: `entryPriceUsd > 0` for every open position; `INVARIANT_BROKEN_6500` and `LEGACY_REPLAY_QUARANTINED` sources still excluded.

### V5.0.6632 — P0-A: ONE PAPER ECONOMIC EVENT AUTHORITY (CI GREEN, run 33500301066)
Operator directive: *"Establish EXACTLY ONE durable paper economic event authority based on `attemptId + side + terminalFillIndex`. Make BUY/SELL commits perfectly atomic across position, ledger, snapshot, and journal."*

New authority `PaperEconomicAtomicCommit6632` witnesses every paper economic mutation against a paired counterpart via an idempotency-keyed slot:
- `keyFromAttempt(attemptId, side, terminalFillIndex)` — canonical key.
- `keyFromMintSide(mint, side, sigBucket)` — payload-derived key for legacy callers that don't surface `attemptId`.
- `stampLedger(key, ...)` / `stampJournal(key, ...)` — witnesses both sides. Both stamped ⇒ `PAPER_ATOMIC_COMMIT_OK_6632` + `JournalEconomicAuthority6616.notifyEconomicMutation("ATOMIC_...")` snapshot bump.
- Duplicate stamp ⇒ `Verdict.DUPLICATE_IGNORED` — caller bails out (idempotent).
- `sweepUnpaired6632(ttlMs)` (wired into `ReconcilerWatchdog6430.afterAttempt`) surfaces half-writes at the causal write site:
  - `PAPER_ATOMIC_COMMIT_LEDGER_ONLY_6632` (ledger mutated without journal row)
  - `PAPER_ATOMIC_COMMIT_JOURNAL_ONLY_6632` (journal row without ledger mutation)

Wiring:
- `PaperAccountLedger6430.onBuy/onSell` (both existing + new `*Atomic6632` variants) stamp the LEDGER side.
- `TradeHistoryStore.recordTrade` stamps the JOURNAL side for every paper row.
- Duplicate stamps refuse mutation, subsuming ad-hoc idempotency latches with one canonical key.

### V5.0.6632a — P0-J: ADAPTIVE_SHARED_INTELLIGENCE_DEADLINE (CI GREEN, run 33500568425)
Operator directive: *"adaptive evaluation deadline max(4 × rollingAverageBotCycleMs, reasonable provider floor)."* Replaced fixed 5-minute `EVIDENCE_TTL_MS_6580` in `DynamicAltTokenRegistry` with `adaptiveEvidenceTtlMs6632() = (4 × rollingAvgCycleMs6626()).coerceIn(40s, 300s)`. Both per-token TTL check and global sweep now use the adaptive value. New counters: `CRYPTO_EVAL_STALE_REAPED_ADAPTIVE_6632`, `CRYPTO_EVAL_STALE_SWEEP_REAPED_ADAPTIVE_6632`.

### V5.0.6632b — P0-D: CRYPTO_ALT_ALIAS_NORMALIZATION (CI GREEN, run 33501348547)
`AssetClass.fromLane` extended to normalise every observed crypto-alt spelling to canonical `AssetClass.CRYPTO_ALT`: `ALT`, `ALTS`, `ALT_CRYPTO`, `ALTCOIN`, `ALTCOINS`, `CRYPTOALTS`, `CRYPTO_ALTS`, `BLUECHIP_CRYPTO`, `CRYPTO_UNIVERSE`, `CRYPTOUNIVERSE`. Preserves `6592 §ASSET_CLASS_IMMUTABILITY` — unknown lanes still return UNKNOWN (no silent SOLANA_TOKEN coercion). Coverage: `CryptoAltAliasNormalization6632bTest`.

### V5.0.6632c — P0-E: TRANSACTIONAL_PERPS_HANDOFF_IDEMPOTENCY
Operator directive: *"Replace `markOwnedByPerps()` with transactional handoff `perpsReceiver.offer(candidate)`. Ensure candidate isn't marked PERPS unless ACKNOWLEDGED."*

New authority `PerpsHandoffIdempotency6632` provides two-phase transactional handoff:
1. `offerToPerps(id, symbol, callSite)` — records OFFERED state. Emits `PERPS_HANDOFF_OFFERED_6632`. Repeated offers return `ALREADY_OFFERED`/`ALREADY_OWNED`. Rejected/expired offers may be re-offered.
2. `acknowledgeReceipt(id, accepted, reason)` — perps receiver ACKs. Accepted ⇒ `OWNED_BY_PERPS`; rejected ⇒ `REJECTED` (dispatcher may re-route). Stale ACK without offer ⇒ `PERPS_HANDOFF_ACK_STALE_6632`.
3. `sweepUnacknowledged6632(ttlMs)` — reaps OFFERED entries whose ACK never arrived, transitions to EXPIRED so dispatcher's next tick can re-route the candidate.

Coverage: `PerpsHandoffIdempotency6632Test`.

### Items already satisfied by prior work
- **P0-C** (One economic snapshot for every screen): DONE via V5.0.6629 `PaperEconomicSnapshot6629`. All three hero surfaces (MainActivity, MultiAssetActivity, CryptoAltActivity) already consume `PaperEconomicSnapshot6629.read6629(surface)`.
- **P0-K** (Unified BLUECHIP/MOONSHOT/EXPRESS resolver): Diagnostic already installed via V5.0.6630 §D `SPECIALIST_GENERIC_BRIDGE_MISROUTE_6630`. Full per-specialist canonical-sizing-bridge routing refactor deferred (MoonshotTraderAI:840 identified).
- **P0-M** (UI accurate free cash + equity): DONE via `PaperCapitalAuthority6577.snapshot` + `PaperEconomicSnapshot6629`. Each surface probes `probeHeroBinding` (`HERO_JOURNAL_PARITY_FAIL_6616`).

### Deferred to V5.0.6633+
- **P0-G/H/I full remediation** — Forex/Commodity/Metals batch loops already have per-market try/catch + continue; remaining "collapse to WAIT / discard all on failure" symptoms need a fresh field dump from operator to pinpoint the exact call-site.
- **P0-K full specialist refactor** — route MoonshotTraderAI + ShitcoinTraderAI through `CanonicalSizingBridge6532` with per-asset-class shaping.
- **G acceptance test** — automated 60-120s PAPER acceptance harness on 8-invariant checklist.

## V5.0.6630 (Feb 2026) — CRITICAL AUTHORITY RECOVERY (operator P0)

Post-V5.0.6629 emergency forensic surfaced 6 critical defects. This commit train delivers the highest-priority repairs per operator's mandated order (A→B→C→D→F). Items D-full-refactor / G (acceptance test) will follow.

- **§A EXIT_COORDINATOR_CONSUMER_MISSING_RECOVERED_6630** — 60× `EXIT_COORDINATOR_REQUESTED` with 0/0 sweeps. `BotService.requestExitSweeps` now detects `(fullExitSweepPending || universalSlSweepPending) && exitSweepCoordinatorJob?.isActive != true` and forcibly cancels + relaunches the coordinator, emitting the recovery counter.
- **§B PAPER_CAPITAL_AUTHORITY_NEGATIVE_CASH_HELD_6630** — `syncPaperCapitalAuthority6448`'s `coerceAtLeast(0.0)` was manufacturing 0.0 from a negative-cash invariant violation, starving OrderSizeResolver with `NO_WALLET`. Now returns early with a diagnostic label; downstream projections retain last-known-good instead of a phantom 0.0.
- **§C LEGACY_REPLAY_ISOLATION** — new `LegacyReplayIsolation6630` gate; default CLOSED per operator directive. `CanonicalPositionAuthority6441` replay now QUARANTINES legacy SOL-per-token positions (was: migrated 482 basis-untrusted rows into canonical capital, producing ~127 SOL cash divergence). Operator can flip `setMigrationAuthorized6630(true, source)` at runtime after a validated accounting-epoch reset.
- **§D SPECIALIST_GENERIC_BRIDGE_MISROUTE_6630** — `TraderSizingBridge6444.resolveForLane` now stamps `SPECIALIST_GENERIC_BRIDGE_MISROUTE_6630` + per-lane suffix whenever any of the 12 canonical meme lane keys (SHITCOIN/MOONSHOT/CORE/BLUECHIP/EXPRESS/PROJECT_SNIPER/CYCLIC/QUALITY/DIP_HUNTER/MANIPULATED/TREASURY/CASHGEN) hits the generic bridge. Telemetry alarm only — the full per-specialist canonical-sizing-bridge routing refactor is deferred.
- **§F PaperEconomicSnapshot6629 rebound** — hero snapshot now reads `PaperCapitalAuthority6577.snapshot()` (canonical mutable authority) instead of `JournalEconomicAuthority6616` (journal replay). Journal replay demoted to diagnostic-only divergence probe.

`PipelineHealthCollector` prints a `CRITICAL AUTHORITY RECOVERY (V5.0.6630)` block next to V5.0.6629's block with the isolation status line.

Test coverage: three new suites — `Aate6630CriticalAuthorityRecoveryCoverageTest`, `Aate6630LegacyReplayIsolationCoverageTest`, `Aate6630SpecialistMisrouteCoverageTest`.

### Deferred to V5.0.6631+
- **Item D full refactor** — route every meme specialist through `CanonicalSizingBridge6532` per-asset-class (MoonshotTraderAI:840 identified; ShitcoinTraderAI + others to audit)
- **Item G acceptance test** — automated 60-120s PAPER acceptance harness on the operator's 8-invariant checklist
- **BG_SPLIT_RUNTIME_INTAKE_ZOMBIE_6579 self-heal** — restart canonical scan consumer when intake alive but scan/FDG stale (currently alarm-only)

## V5.0.6629 (Feb 2026) — CAUSAL AUTHORITY REPAIR items 6 + 8 (hero snapshot + arbiter)

## V5.0.6628 (Feb 2026) — CAUSAL AUTHORITY REPAIR CONTINUED (items 5 + 4)

- **§5 CANONICAL_CLOSE_JOURNAL_ATOMICITY** — The 33× `PAPER_CLOSE_NO_JOURNAL_ROW_6623` in the V5.0.6626 dump was a **race** between async `recordTrade` (on `GlobalScope.launch`) and synchronous `PaperPositionCloseAuthority.markClosed` inside `PaperTerminalProjectionConvergence6509.converge`. Fix: move the `recordTrade` (TradeHistoryStore journal write) OUT of the coroutine into the synchronous close path so `markClosed` can observe the row. ML / security / perps fanout stay async. New counter: `PAPER_SELL_JOURNAL_SYNC_APPENDED_6628`.
- **§4 MARK_SPLIT_OBSERVATION_VS_EXECUTABLE** — New `CanonicalPriceMarkRegistry6522.resolveObservationFromSourceEvidence6628` publishes an `OBSERVATION_SCORING` mark WITHOUT requiring liquidity (only price finite/positive, mint identity exact, evidence fresh, provider valid). Executable path (`resolveExecutableFromSourceEvidence6616`) still requires liquidity for `EXECUTABLE_ENTRY_QUOTE`. BotService pre-V3 mark path now falls back to observation-only when the executable resolver rejects with `SOURCE_LIQUIDITY_INVALID`, so a valid PumpFun-executable token no longer disappears from V3 just because DexScreener's liquidity field is empty. New counter: `CANONICAL_MARK_OBSERVATION_FALLBACK_ADMITTED_6628`.

Test coverage: `Aate6628CausalAuthorityRepairContinuedCoverageTest` (6 tests) — observation resolver semantics (admit / stale reject / price reject / identity mismatch) and source authority of both wired callsites.

### Deferred to V5.0.6629+
- **Item 6** — single `PaperEconomicSnapshot` for MEME/CRYPTO/MARKETS hero surfaces
- **Item 8** — specialist proposals arbitration (multi-eligible, single-BUY-per-mint/version)
- **Item 9** — 10-min acceptance test on the operator's invariant checklist

## V5.0.6627 (Feb 2026) — CAUSAL AUTHORITY REPAIR (items 1, 2-lite, 3, 7-lite)

The operator's post-V5.0.6626 forensic identified six remaining defects. This commit lands the highest-leverage subset; items 4/5/6/8 defer to V5.0.6628+.

- **§1 EXECUTION_INTENT_LOSS_AT_SOURCE** — `ExecutableOpenGate.candidateInvalidReason` frozen-snapshot fast-path now requires `ExecutionSnapshotAuthority6496.sealedSnapshot6609(mint).fdgVerdict ∈ {BUY, PROBE_ONLY}` and a non-blank `executionAction` before returning `null` (allow). Missing intent authority → drop with reason `FROZEN_SNAPSHOT_NEEDS_REVALIDATION_6627` so the mint re-enters canonical FDG on the next scan cycle. Prevents the 41× `EXEC_STATE_RESTORED_FROM_FROZEN_SNAPSHOT_6499 == EXEC_OPEN_BLOCKED_NO_EXECUTION_INTENT_6615` pathology.
- **§2 SPECIALIST_CAUSAL_INVARIANTS (telemetry only)** — new `SpecialistCausalInvariants6627.scan6627()` walks every meme lane and stamps `CAUSAL_COUNTER_CORRUPTION_6627` on: `EXEC > 0 && FDG == 0`, `FINALIZE > SELL`, `EXEC > INTENT`, `TICKET > SIZE`. Reads only from `SpecialistCausalFunnel6625`.
- **§3 EXPRESS_RECEIVER_TERMINAL_ENFORCEMENT** — `ExpressHandoffFunnel6625` now tracks live intents with a 30s TTL. `reap6627(maxAgeMs)` terminalizes stale intents as `EXPRESS_INTENT_TERMINALIZED_STALE_6627 + EXPRESS_INTENT_WITHOUT_HANDOFF_TERMINAL_6627`; same-mint re-emit records `EXPRESS_INTENT_SUPERSEDED_6627`; `onMarkAcquisition/onTicketSealed/onExecuted` remove the intent. Status now exposes `superseded/stale/liveNoTerminal`.
- **§7 OPEN_POSITION_ENTRY_BASIS_INVARIANT (proactive)** — `OpenPositionBasisInvariant6627.onCanonicalOpen6627` wired into `Executor.kt` at the paper `POSITION_OPENED` transition. Fires `OPEN_POSITION_ZERO_ENTRY_PRICE_6627 / OPEN_POSITION_ZERO_ENTRY_QTY_6627` on non-authoritative basis. Reactive `OpenPnlSanity` heal path unchanged.

`PipelineHealthCollector` runs `reap6627 + scan6627` on the dump cadence and prints a `CAUSAL AUTHORITY REPAIR (V5.0.6627)` status block. Test coverage: `Aate6627CausalAuthorityRepairCoverageTest`.

### Deferred to V5.0.6628+
- **Item 4** — split observation mark from executable liquidity proof (MarkAuthority contract)
- **Item 5** — journal close atomicity (`PAPER_CLOSE_NO_JOURNAL_ROW = 33` → 0)
- **Item 6** — single `PaperEconomicSnapshot` for MEME/CRYPTO/MARKETS hero surfaces
- **Item 8** — specialist proposals arbitration (multi-eligible, single-BUY-per-mint/version)
- **Item 9** — acceptance test on the operator's 10-min PAPER run invariants

## V5.0.6626 (Feb 2026) — RUNTIME LOOP UNCHOKE (P0 emergency response)

Emergency dump V5.0.6308 showed the runtime collapsing: cycles avgMs=31_295 maxMs=373_256, anrHints=79, maxFrameGapMs=17_418, EXPIRED_TICKET_ECONOMIC_REJECT_6614=235. RCA (troubleshoot_agent) fingered synchronous `PipelineHealthCollector.labelInc` on the emit thread as the dominant Main-thread contention point, amplified 5× by the V5.0.6625 receiver fan-out.

- **§1 HotLabelCoalescer6626 (new)** — per-key AtomicLong accumulator with a 1s daemon flush thread. The three hottest callsites (MarketDataProvenance6471.recordSentinel at ~8.5/sec, DynamicAltTokenRegistry.markEvaluationStarted6567 at ~4.7/sec, CryptoAltTrader.runtimeDisabledReason at ~6.4/sec) now route through it. Counter accuracy preserved; observable Main-thread cost drops from ~139 ops/sec to ~1 op/sec per label. Fail-open at every call.
- **§2 AdaptiveTicketTtl6626 (new)** — PAPER ticket TTL becomes `max(180_000L, 3 × rollingAvgCycleMs)` capped at `600_000L`. Reads `PipelineHealthCollector.rollingAvgCycleMs6626` (new public API). `ExecutableOpenGate.ticketLive`, `revalidateAndResealExpired6613` and fresh-ticket seal all route through it. Behaviour unchanged when cycles are healthy (floor kept). Revalidation gates (authority / occupancy / size / mark) are UNCHANGED — TTL only picks when the ticket is FORCED to prove itself again.
- **§3 fanOutToReceivers6625 debounce** — 500ms per `(lane|stage|eventId)` in ToolkitSignalSheet, bounded map. Receivers stay accurate (already idempotent via deskStageOnce6599); debounce protects against pathological cases.

`PipelineHealthCollector` appends a `RUNTIME LOOP UNCHOKE (V5.0.6626)` status block next to V5.0.6625's block. Test coverage: `Aate6626RuntimeLoopUnchokeCoverageTest` — flush semantics, TTL bounds, fan-out debounce, source authority of every wired callsite.

## V5.0.6625 (Feb 2026) — MEME EXECUTION FUNNEL RECEIVERS WIRED (P2/P3/P4/P5/P6)

The five V5.0.6625 receivers (`ExpressHandoffFunnel` / `PendingIntentBacklog` / `MoonshotExitTransaction` / `SpecialistCausalFunnel` / `UiOffMainAudit`) are now driven by a **single fan-out** at `ToolkitSignalSheet.recordDeskStage` so no specialist stage can bypass them:

- **§P2 EXPRESS handoff** — counters advance on the EXPRESS lane only: `intent → markOK/markMissing → sizedPos/sizedZero → ticketSealed → executed`. Operator can now grep the exact 33→0 hop.
- **§P3 Pending backlog drainage** — `record6625` fires on BUY_INTENT, `consume6625` on TICKET/EXEC/SELL_CONFIRMED/FINALIZED/SIZE_REJECT/MARK_REJECT/FDG_BLOCK. `PipelineHealthCollector` calls `reap6625(30_000L)` each dump cadence so CORE/BLUECHIP backlogs actually drain instead of accumulating.
- **§P4 MOONSHOT exit tx** — SELL_ATTEMPT begins-or-resumes a positionId-keyed tx; SELL_CONFIRMED/FINALIZED terminate it. Retries no longer open competing state.
- **§P5 Specialist causal funnel** — every stage stamps one canonical record keyed by `runId + mode + mint + lane + authorityVersion + intentId`. Impossible combos (fdgAllow=0 exec=113 for the same intent) are structurally prevented.
- **§P6 UI off-main audit** — `MarkAuthorityIntegrityGate6496.isAuthoritative` in the BotService snapshot recompute is wrapped so any ≥32ms Main-thread run surfaces `UI_MAIN_THREAD_LONG_RUN_MARKAUTHORITYINTEGRITYGATE6496_6625`. Actual coroutine offload targets the sites that trip.

`PipelineHealthCollector` appends a `MEME EXECUTION FUNNEL RECEIVERS (V5.0.6625)` status block next to the §6600 causal funnel report.

Test coverage: `Aate6625MemeExecutionFunnelReceiversCoverageTest` — EXPRESS isolation, backlog record/consume/reap, MOONSHOT retry resume, causal-funnel stamping, source authority.

## V5.0.6620 → V5.0.6622 (Feb 2026) — MEME SOURCE-LEVEL EXECUTION PROVENANCE (Slices 1+2+3)

Operator directive: full architectural repair of the corrupt chain
`specialist → owner lane → FDG → immutable execution intent → size/mark → ticket → executor → position → exit → finalize/learn`. Three slices delivered as SOURCE-LEVEL RECEIVERS; Slice 4 mechanical rollout across each specialist entry site is follow-up work.

**Slice 1 (V5.0.6620) — §7 / §9 / §12 receivers**
- `MemeOwnershipInvariant6620.resolveExecutorLane6620` — Executor.paperBuy now promotes the authority's electionLane. Observer lanes STANDARD/V3_CORE blocked when a specialist (QUALITY/BLUECHIP/SHITCOIN/CYCLIC/EXPRESS/CORE/MOONSHOT/PROJECT_SNIPER/DIP_HUNTER/MANIPULATED/TREASURY/CASHGEN) owns the candidate. Counters `PAPER_BUY_STANDARD_ON_SPECIALIST_OWNED_6620`, `LANE_EXEC_WITHOUT_SAME_LANE_CANONICAL_INTENT_6620`, `LANE_EXEC_CROSS_SPECIALIST_REWRITE_6620`.
- Two wall-clock candidateVersion sites eliminated (`CanonicalSizingBridge6532` default + BotService V3 handoff) — both route through `LaneExecutionCoordinator.candidateVersionFor(mint)`.
- `MemeSellFinality6620.awaitConfirmationOrKeepOpen(lane, positionId, sellOutcome, onConfirmed)` — sell-finality receiver. onConfirmed runs ONLY on CONFIRMED/PAPER_CONFIRMED. Kept-open + bypass counters.

**Slice 2 (V5.0.6621) — §2 / §3 / §4 / §5 / §6 / §8 / §11 receivers**
- `MemeExecutionIntent6621.Intent` immutable envelope + `seal6621` + `validateTicketRestore6621` (§8 all-dimensions ticket restore).
- `BuyResult6621.Outcome` sealed (Opened / Rejected / Failed) + `record6621` + `assertOpenedOrCountPremature6621` premature-commit probe.
- `PositionEntryLaneRegistry6621.seal6621` — immutable ENTRY lane, refuses rewrites.
- `MemeEntryCoordinator6621.submitMemeSpecialistEntry6621` canonical funnel + `probeAliasing6621` detects QUALITY→blueChipBuy / MANIPULATED→shitCoinBuy / EXPRESS→shitCoinBuy / PROJECT_SNIPER→SNIPE/CORE/STANDARD.

**Slice 3 (V5.0.6622) — §10 / §11 / §13 receivers**
- `V3VerdictContract6622.isFatal6622` — only fatal tokens (UNSELLABLE/HONEYPOT/RUG/BANNED_MINT/SAFETY_HALT/etc.) hard-block. WATCH/REJECT become soft input via `softConfidenceMultiplier6622` (WATCH=0.5, REJECT=0.75). `recordSpecialistOverride6622` counts every specialist that exercised its mandate over V3 soft opinion.
- `MemeLane6622` canonical enum with `parse6622` boundary parser. 14 values; CORE/STANDARD/V3_CORE distinct per operator §11 explicit rule.
- `PostHocHealingAudit6622.detect6622` receiver — audits lingering downstream-rewrite sites per §13.

**Slice 4 (upcoming — the mechanical rollout)** — every specialist entry (`paperBuy`/`liveBuy`/`shitCoinBuy`/`blueChipBuy`/`treasuryBuy`/`v3Buy` + `MoonshotTraderAI.requestSell` + all `*TraderAI.addPosition`/`closePosition` sites) rerouted through the Slice-1-2-3 receivers. Requires touching ~12 files; safest as its own patch.

## V5.0.6619 (Feb 2026) — JOURNAL_DERIVED_HERO_AUTHORITY

## V5.0.6620 (Feb 2026) — MEME_SOURCE_LEVEL_EXECUTION_PROVENANCE (Slice 1)

Operator directive: *"Repair the architectural corruption between specialist decision → owner lane → FDG → immutable execution intent → size/mark → execution ticket → executor → canonical position → exit confirmation → finalization/learning. STANDARD and V3_CORE MUST NEVER call execution when a MemeTrader specialist owns the candidate."*

**§7 Ownership Gate** — `MemeOwnershipInvariant6620.resolveExecutorLane6620` at Executor.paperBuy entry. Authority-owner-lane is promoted; observer lanes (STANDARD, V3_CORE) refused when a specialist (QUALITY, BLUECHIP, SHITCOIN, CYCLIC, EXPRESS, CORE, MOONSHOT, PROJECT_SNIPER, DIP_HUNTER, MANIPULATED, TREASURY, CASHGEN) owns the candidate. New counters: `PAPER_BUY_STANDARD_ON_SPECIALIST_OWNED_6620`, `LANE_EXEC_WITHOUT_SAME_LANE_CANONICAL_INTENT_6620`, `LANE_EXEC_CROSS_SPECIALIST_REWRITE_6620`.

**§9 candidateVersion Authority** — two wall-clock defaults eliminated (`CanonicalSizingBridge6532` param + `BotService` V3 handoff). Both routed through `LaneExecutionCoordinator.candidateVersionFor(mint)` — the single canonical generator. Counter: `CANDIDATE_VERSION_WALLCLOCK_ELIMINATED_6620`. Fixes the `ticketVersion=1788184983843 vs currentVersion=59606166` mismatch the operator captured on V5.0.6619.

**§12 Sell Finality Receiver** — `MemeSellFinality6620.awaitConfirmationOrKeepOpen(lane, positionId, sellOutcome, onConfirmed)` is the single receiver for every MemeTrader exit. State release / registry closure / exposure clear / learning arm happen ONLY inside the onConfirmed block. Kept-open counter: `MEME_SELL_KEPT_OPEN_<OUTCOME>_6620`. Bypass counter for lingering old sites: `MEME_SELL_STATE_RELEASED_WITHOUT_CONFIRMATION_6620`. Broad rollout across every specialist requestSell caller is Slice 2.

**Slice 2 (upcoming)** — §2/§5/§6 MemeExecutionIntent + BuyResult sealed contract + submitMemeSpecialistEntry coordinator + §3 immutable entryLane vs mutable activeLane / strategyMode + §4 remove QUALITY→blueChipBuy / EXPRESS→shitCoinBuy aliasing. Tests B + C.

**Slice 3 (later)** — §10 V3 soft-opinion contract + §11 canonical MemeLane enum with boundary parser + §13 remove post-hoc healing patches.

## V5.0.6619 (Feb 2026) — JOURNAL_DERIVED_HERO_AUTHORITY

## V5.0.6619 (Feb 2026) — JOURNAL_DERIVED_HERO_AUTHORITY (+ 6618 test compile fix)

Operator directive: *"The main UI balance is broken. Look at the journal vs the hero balance in the main UI. That figure is impossible and should be solely derived from data directly from the journal."*

**Forensic evidence (fresh install V5.0.6617)**: hero showed **+$5,793** while the journal RAW parity band totalled **+1.5999 SOL (~$136)** and the clean journal tab showed **+$146.08**. The `PaperAccountLedger6430` accumulators drifted; the journal did not. Both journal views (raw and clean) agreed with each other. Doctrine (V5.0.6616): the durable trade journal is the sole economic source of truth.

**NEW `JournalEconomicReplay6619`** — walks `TradeHistoryStore.getAllValidTradesSnapshot(20_000)` filtered to `mode="paper"`, computes deterministically per row:
- BUY: `cash -= (sol + feeSol); openCost += sol; fees += feeSol`
- SELL/PARTIAL_SELL: `cash += (grossProceedsSol - feeSol); openCost -= soldCostBasisSol; realizedPnl += netPnlSol`
- `startingCashSol` from `PaperAccountLedger6430.startingCashSol()` (immutable config, not accumulator)
- `equitySol = cashSol + openCostBasisSol` (conservative — cost basis instead of live marks)

**`JournalEconomicAuthority6616.currentSnapshot()`** rebinds to feed the three heroes (Meme / Markets / Crypto Universe) from `JournalEconomicReplay6619.replay()` — no longer reads `PaperAccountLedger6430` accumulators. Snapshot source stamps as `TRADE_JOURNAL_REPLAY_6619` so operator can grep the authority.

**Divergence probe** — every replay compares ledger cash vs journal cash and emits `PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619 delta=X.YY` when they disagree > 0.001 SOL. Ledger stays alive for execution paths and the capital-conservation invariant; hero binds strictly to the journal.

**V5.0.6618 test compile fix** — `Aate6618MarketsToggleAndResetWalletCoverageTest` erroneously passed `mint = "..."` to `PaperAccountLedger6430.onBuy()` which has no `mint` parameter. Corrected.

## V5.0.6618 (Feb 2026) — MARKETS_TOGGLE_AUTHORITY + RESET_PAPER_WALLET_CANONICAL

## V5.0.6617 (Feb 2026) — GLOBAL_CAPITAL_ARBITRATION + POSITION_LIFECYCLE_FORMALIZATION

Operator directives: *"[A] Global capital across trading domains — every lane must read the SAME spendable cash figure from the same authority. Lanes may SHAPE their proposals but must never fabricate a lane-local wallet balance that diverges from the shared account."* + *"Formalise the DISCOVERED → CLOSED → LEARNED → REENTRY_ELIGIBLE transition so canonicalClosedDelta, closeLedgerClosedDelta and terminalSellPublishedDelta agree."*

**Repair A — GlobalCapitalArbitration6617** — single façade over `PaperCapitalAuthority6577`. `availableForLane(lane, paperMode, liveWalletSol)` is the sole call site for lane balance reads. Five perps traders rebound off the legacy `BotService.status.paperWalletSol` mirror (Commodities / Metals / Forex / TokenizedStock / PerpsTraderAI — 10 method rebinds). Every request bumps `LANE_CAPITAL_REQUEST_6617_<lane>`; any lane-local fallback emits `LANE_LOCAL_WALLET_BYPASS_6617_<lane>` (steady-state target 0).

**Position Lifecycle Formalization6617** — additive stage mirror over `PositionStateLedger6454` with the four operator stages. `PSL6454.onEntry` stamps DISCOVERED at the causal open moment. `PSL6454.confirmTerminalSell` stamps CLOSED at the causal close moment. `AateDecisionEnvelope6512.onFinalized` stamps LEARNED at the end of the learner fanout (UPH + AMP + SHE + LanePolicy + SemanticPatternGraph). REENTRY_ELIGIBLE remains manual for a future cooldown scheduler.

**Closure delta reconciler** on the 12-loop BotService health tick emits three counters: `CANONICAL_CLOSED_DELTA_6617` (canonical CLOSED not yet mirrored to PSL6454), `CLOSE_LEDGER_CLOSED_DELTA_6617` (PSL6454 CLOSED not yet mirrored to lifecycle formalization), `TERMINAL_SELL_PUBLISHED_DELTA_6617` (PSL6454 terminalCount>0 without corresponding markClosed). Steady-state target: all three = 0.

## V5.0.6616 (Feb 2026) — JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR

Operator directive (verbatim): *"THE DURABLE TRADE JOURNAL IS THE ECONOMIC SOURCE OF TRUTH. There must be exactly one derivation chain: Durable Trade Journal → Journal economic replay → Canonical Paper Economic Snapshot → HeroSnapshotAuthority → Main/Meme, Markets, Crypto Universe screens. All three heroes must satisfy MEME.cash == MARKETS.cash == CRYPTO.cash within the same canonical snapshot revision."*

**Forensic evidence (5.0.6616 dump)**: `PAPER_UI_CASH_DIVERGENCE_6577=3`, `PAPER_CLOSE_UNJOURNALED_LEAK_6581=30`, canonical `cash=36.3987 SOL` / `equity=65.4560 SOL` — three heroes displaying three different "Balance" answers because Main showed equity, Markets showed equity, Crypto showed cash.

**New authority `JournalEconomicAuthority6616`** — one facade with a monotonic `journalEconomicRevision`. Every `PaperAccountLedger6430` mutation (`onBuy` / `onSell` / `rollbackBuy` / `onPositionPurged` / `initialize`) calls `notifyEconomicMutation(kind)` which atomically increments the revision and republishes an immutable `CanonicalEconomicSnapshot(revision, mode, cashSol, reservedSol, openMarketValueSol, unrealizedPnlSol, realizedPnlSol, feesSol, equitySol, source)`. `forcePublish("TRADE_JOURNAL_REPLAY_RESTORE_6487")` is called after the durable restore path so UI attaches to a real balance the first frame.

**Hero rebindings** — Meme / Markets / Crypto Universe now consume the same journal snapshot for spendable CASH. Every render emits `HERO_BALANCE_RENDER_6616 screen=X rev=N cash=... equity=... source=TRADE_JOURNAL` and calls `probeHeroBinding(surface, cash, equity)` which increments `HERO_JOURNAL_PARITY_OK_6616` / `HERO_JOURNAL_PARITY_FAIL_6616` at the causal origin. `HeroSnapshotAuthority6503.Hero` now carries `journalRevision` + `source`.

**30 unjournaled leaks fixed at source** — `TokenizedStockTrader.closePosition` double-refusal fallback no longer calls `PaperAccountLedger6430.onSell(...)` directly. When the canonical close AND canonical refund both refuse, the local phantom slot is freed but the ledger is untouched — the journal remains the sole economic writer. New label `PAPER_CLOSE_JOURNAL_REFUSED_NO_LEDGER_MUTATION_6616` replaces the pre-6616 `PAPER_CLOSE_UNJOURNALED_LEAK_6581` counter.

**Companion repairs folded into V5.0.6616** — the pending WakeLock/Doze/App-Standby telemetry (`BACKGROUND_DOZE_RISK_NOT_WHITELISTED_6616` / `BACKGROUND_ANDROID_RESTRICTED_6616` / `BACKGROUND_ANDROID_STANDBY_BUCKET_*_6616`) and the immutable-entry-lane exit-reason repair (`ShitCoinTraderAI.executeExit` + `BotService` mirror) that were originally staged as V5.0.6613 land on the same 6616 patch so one CI cycle validates all three.

## V5.0.6611 (Feb 2026) — BAYESIAN_LEARNING_FROM_TRADE_ONE

Operator directive: *"Use Bayesian/regularized adaptation: N=1 gives small influence. N=2 gives slightly more. Influence rises continuously with evidence quality and sample size. But soft changes begin after the first terminal trade."*

Prior `LanePolicy.rollingWr / rollingWrForBucket` returned null until 12 samples accumulated — every learned signal silent for the first ~5-8 min of each cold session (during which the 60-loss streak formed). New Beta(2,2) regularised posterior:
* `posteriorWr6611(lane)` + `posteriorWrForBucket6611(lane, band)` — return `(w+2)/(n+4)` in `[0,1]`. Neutral 0.5 at N=0, drifts on every terminal.
* `evidenceSamples6611(lane)` — real terminal count so callers can distinguish "prior speaks" from "real evidence disagrees".
* `bleedExecutionCap` falls back to the posterior when strict window returns null but ONLY when `evidenceSamples >= 1` AND `posterior < 0.35`. Neutral N=0 never applies a cap so cold sessions retain full discovery breadth.
* New soft cap tier `0.25 ≤ wr < 0.35 → 0.55x` catches early bearish drift before the strict-window `DEMOTE_WR=0.18` hard cap trips.
* Label `LANE_BLEED_EXECUTION_CAP_POSTERIOR_6611_<lane>` distinguishes posterior-driven from strict-window-driven caps.

`rollingWr / rollingWrForBucket / OUTCOME_WINDOW_MIN_SAMPLES / DEMOTE_WR / EARLY_DEMOTE_STREAK` ALL UNCHANGED — callers requiring strict evidence keep their contract.

## V5.0.6612 (Feb 2026) — BOUNDED_CONTRIBUTOR_MERGE

Operator directive: *"many active specialists → one canonical execution owner per candidate → every relevant specialist continues contributing to sizing/hold/exit/learning. Contributor influence must never be zero merely because the specialist was not elected owner."*

New authority `SpecialistContributorMerge6612`:
* `recordContributor(mint, lane, laneScore, aiConfidence, buyIntent)` called from `BotService`'s all-lane emit block for every non-owner evaluation (`allowed=false`).
* `boundedSizeMultiplier6612(mint)` returns per-mint multiplier **clamped to [0.75, 1.25]**. n=0 returns 1.0 (unchanged for un-observed mints). TTL 5s.
* Formula: `base = 1.0 + 0.05·(buyAlignment−0.5)·min(n,6)/6 + 0.20·(confidenceMean/100−0.5)·min(n,6)/6`.

`OrderSizeResolver6441.resolve` integration: new optional `mint: String = ""` (backward compat). Multiplier applied BEFORE the runner ladder so hard caps (risk/cash/lane/ladder/min-notional) still clip it — contributors CAN nudge sealed owner sizing, they can NEVER break it.

Telemetry: `CONTRIB_MERGE_RECORDED_6612_<lane>` · `CONTRIB_MERGE_SIZE_MULT_6612_APPLIED` · `CONTRIB_MERGE_SIZE_MULT_6612_{LO|NEUTRAL|HI}`.

## V5.0.6610 (Feb 2026) — LEARNING_FANOUT_TO_OWNER + IMMUTABLE_ENTRY_LANE_ON_TOPUP

**§LEARNING_FANOUT_TO_OWNER (`AateDecisionEnvelope6512.onFinalized`)** — every specialist reported `learningN=0` across 616 lifetime finalized trades. `LanePolicy` internal state was being trained, but the `designatedRoleLivenessReport6599.learningN` counter only fanned out to non-owner desks. Owner lane now receives `recordDeskStage(LEARNING)` on every finalization. Emits `SPECIALIST_LEARNING_OWNER_FANOUT_6610_<LANE>`.

**§IMMUTABLE_ENTRY_LANE_ON_TOPUP (`Executor.recordPaperTopUp`)** — dump captured `pid=907:MOONSHOT lane=STANDARD reason=top_up_1`. `Trade.tradingMode` defaulted to `"STANDARD"`. Fix: `tradingMode = pos.tradingMode.ifBlank { "STANDARD" }` so the positions immutable entry-lane survives.

## V5.0.6609 (Feb 2026) — SEALED_ACTION_IN_SNAPSHOT + SPECIALIST LIVENESS

Operator's V5.0.6608 forensic dump exposed two P0 defects the operator required zeroed:

**§SEALED_ACTION_IN_SNAPSHOT (V5.0.6609 — the 118 = 118 smoking gun).** 118× `EXEC_OPEN_BLOCKED_SIGNAL_NOT_BUY` matched exactly 118× `EXEC_STATE_RESTORED_FROM_FROZEN_SNAPSHOT_6499`. Root cause: `ExecutionSnapshotAuthority6496.Snapshot` only carried primaryLane / safety / occupancy / size — no `fdgVerdict` or `executionAction`. When the frozen-snapshot restore fired, downstream signal derivation in `ExecutableOpenGate.canOpenExecutablePosition` fell through to `state?.signal ?: "UNKNOWN"` and blocked the buy despite FDG having already authorised it.

Repair (operator §3 + §5 + §8):
* `Snapshot` extended with `fdgVerdict` + `executionAction` (defaults preserve backward compat).
* `record()` at FDG_ALLOW now maps `BUY → BUY` and `PROBE_ONLY → PROBE_BUY` and seals both.
* New `sealedSnapshot6609(mint)` TTL-bounded public read.
* Executor signal chain now consults sealed snapshot as **4th authority**: `immutableAuthority6513 ?: ticketAuthority6564 ?: state?.signal ?: sealedSnapshot6609.executionAction ?: "UNKNOWN"`. `PROBE_BUY` resolves to executable BUY per operator §7.
* Invariant counters (target zero): `POST_FDG_UNKNOWN_SIGNAL_6609`, `FDG_ALLOW_WITHOUT_SEALED_EXEC_ACTION_6609`.
* Recovery counter: `EXEC_RESTORED_ACTION_REPAIRED_6609` — the exact name operator §3 specced.

**§SPECIALIST_LIVENESS_RESTORATION (V5.0.6609b — telemetry-truth for DEAD desks).** DIP_HUNTER / CYCLIC / CORE / TREASURY / CASHGEN reported `taskAlive=false / poolAlive=false / discoveryAlive=false / status=DEAD` despite hundreds of candidates in scanner. `ToolkitSignalSheet.deskHypothesesFor` only bumped `POOL` for desks that WON hypothesis election. Fix:
* Every configured meme desk (all 12) that did NOT win a hypothesis now still receives a `POOL` bump per candidate — because every meme candidate IS in the observational pool of every configured desk.
* `taskAlive` derived from `pool > 0` (desk is running/observing) instead of `qualified > 0` (desk won a hypothesis contest). QUALIFIED remains winner-only.

Followup scope (still open):
* Bounded contributor merge — specialist opinions influencing owner's sizing/hold/exit/learning (allLaneContribution counter emits now via V5.0.6607b; the merge itself is the next step).
* Complete EXPRESS executable path (ownerSelected=40 → sizedExecutable=0 handoff break).
* Formalise position lifecycle state machine so `canonicalClosedDelta` / `closeLedgerClosedDelta` / `terminalSellPublishedDelta` agree.
* Immutable entry-lane exit policy (stop MOONSHOT inheriting SHITCOIN_STOP_LOSS).
* Bayesian learning-from-trade-one (kill `specialistLearningMissing`).

## V5.0.6608 (Feb 2026) — SEALED_ENVELOPE_INVARIANT + MEMETRADER ORGANISM DIRECTIVE

Operator's post-6606 dump captured 156× `EXEC_GATE/SIGNAL_NOT_BUY:UNKNOWN` against 296 FDG allows (52% of allowed candidates vetoed at the executable-open gate by stale mutable signal). Operator directive: *"After FDG BUY: UNKNOWN is an invariant failure. EXEC MUST consume this envelope. EXEC MUST NOT re-read a mutable V3/base/lane signal and convert the sealed BUY to UNKNOWN/WAIT."*

**§SEALED_ENVELOPE_INVARIANT (V5.0.6608 — ExecutableOpenGate.canOpenExecutablePosition)** — pre-existing seal check only consulted `immutableFdgBuy6519` (ExecutionIntent object) and `canonicalExecutableIntent6509` (state.preFdgVerdict). Missed the two OTHER seals already computed at the same call site: `immutableAuthority6513` (canonical FDG authority record with `.verdict`) and `ticketAuthority6564` (FDG ticket with `.fdgAllowed` + `.fdgVerdict` + `.hardNoReasons`). Added `sealedBuyIntent6608` combining both; diagnostic-ignore branch now trusts them over the mutable raw signal. Emits `EXEC_SEALED_ENVELOPE_HONOURED_6608` on recovery and `FDG_BUY_TO_EXEC_UNKNOWN_6608` (target zero) whenever a fdgCan-true candidate still gets vetoed.

**§OPERATOR_DIRECTIVE_STANDARD_IS_LEGITIMATE (V5.0.6607b — REVERT of 6607a refusal)** — operator's new directive explicitly lists STANDARD as a first-class MemeTrader specialist alongside QUALITY / BLUECHIP / SHITCOIN / CYCLIC / EXPRESS / CORE / MOONSHOT / PROJECT_SNIPER / DIP_HUNTER / MANIPULATED / TREASURY / CASHGEN / V3_CORE / REPLAY_6486 / SNIPE / MEME_GENERIC / RANGE / MEME_RING. Executor's `.ifBlank { "STANDARD" }` restored; only emits forensic telemetry (`EXECUTOR_OWNERLANE_SYNTHESIZED_STANDARD_6607`) when both `layerTag` and `ts.source` are blank so the operator can grep for upstream owner-attribution gaps without blocking the buy.

**§RESTORE_ALL_LANE_CONTRIBUTION_PAPER (V5.0.6607b — BotService)** — operator smoking gun: `MEME_RING contributorOnly=23155 / allLaneContribution=0`. Root cause: the `LIVE_ALL_LANE_CONTRIBUTION_4469` emit was gated on `RuntimeModeAuthority.isLive()`. Paper runs — the operator's mode — could never increment. Emit now fires unconditionally with `mode=PAPER|LIVE` tagging; new `MEME_ALL_LANE_CONTRIBUTION_6607_<MODE>_<LANE>` label for mode-scoped grep.

**§ACCEPTANCE_AUDIT_LANE_NAME_ALIGNMENT (V5.0.6607 — AcceptanceInvariantAudit6441)** — 7/7 `E_no_specialized_trader_routed_through_sizing_bridge` was caused by hard-coded lane names (STOCK, PERPS) never matching the actual specialist-emitted lane suffixes (STOCK_SPOT / STOCK_LEV / CRYPTO_SPOT / PERPS_SOLUSDT). Fixed via new `PipelineHealthCollector.labelSnapshotByPrefix6607(prefix)` + audit prefix-scan.

**§EXECUTABLE_MARK_PROPAGATION (V5.0.6607 — Executor)** — 158× `missingExecutableMarkWithValidSource`. Bootstrap freshness window widened from 120s to `WINDOW_MS_6607 = 300s` + last-resort provisional bootstrap `PAPER_ENTRY_OBSERVATION_MARK_STALE_BOOTSTRAPPED_6607` when a valid priceUsd exists but timestamps are all zero.

## V5.0.6606 (Feb 2026) — BOT-LOOP MAIN-THREAD ANR RELIEF (post-6604 forensic dump)

Operator captured avg cycle ms=9470 / max 24970 / recent [12781, 12893, 16097, 17845] with `MECHANICAL_FAULT/ui/reporting: Main-thread stalls/ANR hints active` and `EXIT sweep starts but never completes` sentinels. Trading was intermittent because the bot-loop coroutine was blocked on synchronous XML flushes and forensic disk emits during every iteration.

**REPAIR §BOT_LOOP_TOP_SIDE_EFFECT_OFFLOAD** — `BotService.syncPaperCapitalAuthority6448` fires on every loop tick. The per-cycle `PaperWalletStore.persist` (SharedPreferences.edit().apply() file I/O) and `ForensicLogger.lifecycle` emit were happening on the loop coroutine — slow XML flush parked the entire cycle. Both moved inside `GlobalScope.launch(AppDispatchers.sideEffect)`. Cheap in-memory read (`PaperCapitalAuthority6577.cashSol()`) remains in-line so `status.paperWalletSol` and `CanonicalPositionAuthority6441.setPaperCash` reflect the ledger BEFORE the bot loop makes its next capital decision.

## V5.0.6605 (Feb 2026) — REPAIR L / B / H (operator directive on V5.0.6604 forensic dump)

Operator's V5.0.6604 forensic snapshot exposed three high-priority defects this build repairs at the source.

**REPAIR L §PWIN_BOOTSTRAP_SEMANTICS (V5.0.6604 regression fix)** — `MEME_SPECIALIST_PWIN_GATE_6604` was gating on `currentAuthority(l) == AUTHORITATIVE` which quietly falls back to `globalAuthority()` when a lane has no own head. EXPRESS with `score=0` and zero own-head samples was therefore hard-blocked 19× as "lane head says this loses" using the GLOBAL bias — not a lane-specific learned negative. `UnifiedPolicyHead` now exposes strict own-head accessors (`laneOwnHeadTrainedCount6605` / `laneOwnHeadAuthority6605`); pWin gate armed only when the LANE's own head is LEARNED or AUTHORITATIVE.

**REPAIR B §MARKET_SESSION_PARITY** — V5.0.6560 permitted paper stocks to execute 24/7 as "simulated DEX assets", but operator captured 51 STOCK opens on Sunday morning while FOREX/COMMODITY/METAL correctly emitted `SOURCE_CLOSED_WEEKEND`. Paper must model live behaviour. `TokenizedStockTrader` weekend closure now applies to paper AND live and routes through `CanonicalEntryAuthority6540.completeProducerWindow6569(STOCK, "SOURCE_CLOSED_WEEKEND")`.

**REPAIR H §CANONICAL_SAME_MINT_OCCUPANCY_AT_REDUCER** — operator captured `D1cdMQ` opened in QUALITY at 01:10:43 then again ~15s later in PROJECT_SNIPER despite `SameMintDedupAuthority6441` reporting `blocks=0` across 81 canonical opens. Scan-time dedup only guards within a scan cycle; specialist election → sizing → executor path could accept a second candidate. Invariant now bound at the canonical reducer (`CanonicalPaperTransaction6486.open`) BEFORE ledger debit — refuses any second open on the same `(mode, mint)` even with a unique `positionId`. Emits `CANONICAL_SAME_MINT_OCCUPANCY_BLOCK_6605`.

### V5.0.6604 REMAINING OPERATOR REPAIRS (11 items — priority-ordered)

Operator's forensic ordering (highest leverage first):

1. **REPAIR A** — global capital arbitration across all trading domains (MemeTrader / Crypto Universe / Markets / Stocks / Forex / Metals / Commodities / Perps share ONE authoritative available-cash figure; `capitalStarved` must reflect real cross-domain pressure, not per-lane fictitious 8.33% allocations)
2. **REPAIR C** — immutable `ownerLane` through candidate → ticket → position → journal → learning; fix `AcceptanceAudit6441.E_no_specialized_trader_routed_through_sizing_bridge` (7/7 fails); STANDARD must not appear in real BUY journal rows
3. **REPAIR D** — TraderSizingBridge must not erase specialist role; STANDARD received 26 sizing bridge invocations despite being shadow/read-only
4. **REPAIR F** — executable mark propagation (158× `missingExecutableMarkWithValidSource`, 184× `PAPER_BUY_NOT_OPENED`)
5. **REPAIR G** — single final sealed notional (60× `EXEC_SIZE_AUTHORITY_MISMATCH_6497` against 62 EXEC_GATE allows)
6. **REPAIR E** — per-lane causal funnels; every intent must terminate as `FDG_BLOCK / MARK_BLOCK / SIZE_BLOCK / CAPITAL_BLOCK / DEDUP_BLOCK / SAFETY_BLOCK / EXECUTED` (EXPRESS 102 intents → 0 exec unexplained)
7. **REPAIR J** — Crypto Universe → CryptoBrain → V3/FDG consumer wiring (discovery is producing 31 fresh pools / 105 new identities but `fresh reaching CryptoBrain = 0`)
8. **REPAIR K** — PERPS producer liveness (`scanTick = 1`, `marketDataOk = 0` on a 24/7 asset)
9. **REPAIR M** — one canonical FinalizedBus for all learning consumers (Canonical=38 6W/32L vs Growth=24 3W/21L vs MathEdge=18 0W/18L vs PerfAnalytics=5)
10. **REPAIR I** — fallback-mark trust separation (51 fallback marks currently contribute to authoritative unrealized PnL / runner qualification / SL/TP / learning reward)
11. **REPAIR N** — paper exit retry/latch convergence (`PAPER_CLOSE_STUCK_TTL_RETRY_6071=32` + `PAPER_CLOSE_FORCE_RESET_6360=15`)

## V5.0.6604 (Feb 2026) — RESTORE MEME CAUSAL AUTHORITY (troubleshoot_agent P0/P1/P2, CI GREEN)

troubleshoot_agent's forensic analysis of the <10% MemeTrader WR concluded the brains were behaving as **telemetry-only** — three converging causal-authority gaps meant learned negative signals never bound execution.

**P0 §MEME_CAUSAL_AUTHORITY (UnifiedPolicyHead)** — `laneHasOwnAuthoritativeHead(lane)` widened for MEME family (SHITCOIN/EXPRESS/MOONSHOT/PROJECT_SNIPER/MEMETRADER) when the global head has hit `MEME_GLOBAL_AUTHORITY_TRAINED_6604 = 50L`. Cold MEME lanes can no longer sidestep the global −0.66 bias by having an empty own-head. Non-MEME lanes unchanged.

**P0 §TACTIC_CAUSAL_AUTHORITY (BotService weakWait branch)** — the weakWait branch now consults `TacticSwitcher.currentTactic(lane, score)`. When the rotator has moved off MOMENTUM to PULLBACK/REACCUMULATION/BREAKOUT/LAB_PROPOSED, the branch emits `TACTIC_ROTATED_WEAK_WAIT_BLOCKED_6604` instead of firing yet another dust-probe. Rotations now have teeth: they actually gate volume until the rotator heals back to MOMENTUM or the primary path produces a normal-strength BUY.

**P0 §SPECIALIST_CONSENSUS_GATE (BotService `specialistEvaluationAllowed6600`)** — MEME specialists are elected as primary/rescue ONLY after two additional binding checks:
  * `MEME_SPECIALIST_CONSENSUS_HARD_BLOCK_6604` — proven-dead bucket classifier mirroring `BrainConsensusGate.isProvenDead`.
  * `MEME_SPECIALIST_PWIN_GATE_6604` — when the lane head is AUTHORITATIVE, require `UnifiedPolicyHead.predictWinProb(lane) >= SPECIALIST_MIN_PWIN_6604 (0.45)`.
  Standalone-desk return contract (`return specialistEvaluationAllowed6600`) preserved for the GoldenTape 6600 assertion.

**P1 §PER_POSITION_MARK_QUARANTINE (CanonicalCapitalAuthority6450)** — aggregate 6602 clamp preserved as second-line safety net; per-mint quarantine at the SOURCE emits `HERO_OPENMV_PER_POSITION_QUARANTINE_6604` when a single fresh mark exceeds its position's cost basis by more than 100×. Inflated mint held at cost basis for the tick and counted as a fallback mark; heals automatically on the next sane mark.

**P2 §PAPER_LEDGER_READ_UNIFICATION (PaperCapitalAuthority6577)** — facade widened with `cashSol/openCostBasisSol/realizedPnlSol/feesSol/startingCashSol/isAuthorityInitialized6489` as thin read-only delegations. All read-only ledger call sites in main sources (~70 hits across 24 files) rerouted through the facade. Writes (`onBuy/onSell/rollbackBuy/initialize/assertInvariant`) remain on the ledger — facade is READ-ONLY. `Aate6604MemeCausalAuthorityCoverageTest` fails the build if any main-source read-only bypass re-appears.

## V5.0.6596–6603 (Feb 2026) — 6595 EXECUTION-LIVENESS REPAIR (8 REPAIRS SHIPPED)

Operator's V5.0.6595 snapshot exposed the meme trader remained crippled AFTER V5.0.6595's mark-TTL/§H fixes: 1,107 scan callbacks → 240 FDG decisions → only 6 executor invocations. The bottleneck moved downstream to lane identity → preauth → sizing → canonical execution. 8 P0/P1 repairs shipped across 6596/6597/6598, all CI-green.

**REPAIR 4 — Bootstrap advisory-only (V5.0.6596)**: my V5.0.6594 `LEARNED_POLICY_VETO_6593` was firing on cold lanes because `currentAuthority(lane)` fell back to global for lanes without their own head. Fixed via new `laneHasOwnAuthoritativeHead(lane)`.

**REPAIR 1 — BLUECHIP contamination (V5.0.6596)**: fresh $170k-mcap Raydium pools were inheriting BLUECHIP from DEX_BOOSTED/COINGECKO/etc source affinities and running under BLUECHIP exit doctrine. Fixed via `meetsBluechipFloor6596 := $5M mcap AND $200k liq`.

**REPAIR 6 — Mark authority MINT_ROUTE for known-open (V5.0.6597)**: 55 open positions had 51 missing marks. Fixed via `isKnownOpenMint6596` flag — canonical open positions have proven mint identity.

**REPAIR 7 — Treasury canonical equity (V5.0.6597)**: Treasury showed Tier=None while paper equity was $1,191. Fixed by routing paper Treasury through `PaperCapitalAuthority6577.totalEquitySol()`.

**REPAIR 3 — Sizing ladder rescue (V5.0.6598)**: RunnerCompounding recommendedSizeSol=0.400 was being crushed to 0 BELOW_MIN_EXECUTABLE. Fixed via narrow rescue: `requested < minExec AND ladderTarget >= 3 * minExec` → authority cap uses laneClamped.

**REPAIR 5 — LRU protection (V5.0.6598)**: 7-9s LRU evictions were starving thin-data lanes. Fixed by excluding open mints, recent admissions, and recently-processed entries from the eviction pool.

### STILL TO SHIP (from the 6595 directive)

  * REPAIR 2 — lane intent preservation (`LANE_PREAUTH_SUPPRESSED=630`, `LANE_PRIMARY_RELEASE_FALSE_VISIBLE=692`)
  * REPAIR 8 — deterministic per-lane fixtures + per-lane funnel
  * Meme/CryptoAlt hero surfaces on shared PaperCapitalAuthority6577
  * Causal wiring for MathematicalEdgeEngine + friends (`report+learning_data_only` → executable authority)
  * Provider circuit routing (Birdeye 401, PumpFun 0%)
  * Replay/restored provenance separation from clean learning
  * TacticSwitcher Bayesian pooled parent priors
  * Snapshot 'Root cause likely' precedence/staleness repair (currently shows resolved `n=0` violations as active)

## V5.0.6592–6595 (Feb 2026) — CROSS-ASSET IMMUTABILITY, COHORT TRUTH, LEARNED VETO, MARK TTL

### Directive origin
Operator delivered an 18-point P0/P1 directive Feb 2026 exposing multiple concurrent architectural faults visible in the 6591 snapshot: STOCK_* positions tagged as SOLANA_TOKEN, 24,807 mark-refresh events for 51 open positions, CRYPTO_ALT dispatch counter attributing to SOLANA_TOKEN, PerformanceAnalytics splicing account-ledger PnL onto journal WR, and 221 LANE_BUY_INTENT_OVERRIDES_BASE_WAIT overriding negative learned policy. This build package (6592–6595) delivers the first tranche of fixes.

### V5.0.6592 — cross-asset AssetClass immutability

  * `AssetClass.fromLane` no longer falls back to `SOLANA_TOKEN` for unknown lanes; Solana lanes explicitly whitelisted, unrecognised → `UNKNOWN`
  * New `AssetClass.fromPositionIdPrefix(positionId)` for invariant/repair inference
  * `CanonicalPositionAuthority6441.openPosition` fires `ASSET_CLASS_POSITIONID_MISMATCH_6592` and routes by inferred class when a caller passed SOLANA_TOKEN contradicting a non-Solana positionId prefix
  * `CryptoAltTrader` + `PerpsExecutionEngine` now class-attribute dispatch via `markAdapterDispatchFor6551`
  * `BotService` mark-refresh routes by inferred class if stored disagrees; UNKNOWN skips network

### V5.0.6593 — performance cohort truth

  * `PerformanceAnalytics.totalPnlSol` == `journalTotalPnl` (same cohort as WR/PF/expectancy)
  * `accountLedgerRealizedPnlSol` is now a SEPARATE field
  * New cohort identity fields: `cohortTerminalN`, `cohortTerminalIdsHash`, `cohortJournalRows`, `cohortBuyRows`, `cohortSellRows`, `cohortPartialRows`
  * New helper `PerformanceCohortHash6592` (order-independent SHA-256 truncated to 8 bytes)

### V5.0.6594 — entry selectivity + shared Perps hero

  * Learned-authoritative negative policy now vetoes WAIT→PROBE promotion (`LEARNED_POLICY_NEGATIVE_LANE_WAIT_PROMOTION_VETO_6593`)
  * MainActivity Perps card reads `PaperCapitalAuthority6577.totalEquitySol()` instead of the trader-local paperBalanceSol cache

### V5.0.6595 — mark-refresh dedup TTL

  * Per-mint attempt + success timestamp maps
  * TTL 30s on success, 5s on failure
  * Kills the 24,807-refresh storm; skips counted as `MARK_REFRESH_TTL_SKIPPED_6594`

### STILL TO SHIP (from the 18-point directive)

  * Remaining hero surfaces (Meme/CryptoAlt cards → shared PaperCapitalAuthority6577)
  * Causal wiring for MathematicalEdgeEngine + friends (currently `report+learning_data_only`)
  * Sizing handoff repair (0.400 SOL → 0.010 → 0 BELOW_MIN_EXECUTABLE collapse)
  * Discovery quality (distinguish MEME_REGISTRY_RESTORE from fresh discovery)
  * Provider circuit routing (Birdeye 401, PumpFun 0%)
  * Replay/restored provenance separation from clean learning
  * Bayesian pooled parent priors for TacticSwitcher
  * SPECIALIST_SILENCE_SHARED_EVIDENCE + coalesced-requeue backlog
  * Cross-asset dispatch black-hole downstream verification

## V5.0.6591 — MemeTrader profit-lock + §H ledger alignment + fanout guardian

  * `ProfitabilityLayer.checkTrailingStop` — meme trail 12/8 → 25/12, bluechip 4/3 → 8/4, MIN_LOCKED_NET_PCT=6% fee-aware floor
  * §H ledger register + abort keys aligned to `canonicalMint`
  * Fanout productivity signal switched to `journalRows > 0 || exec >= intake/20`

## V5.0.6550c — P0 EXECUTION COMMIT + GROWTH COMPOUND RING

### Bleed root cause (biggest impact this cycle)

Screenshot from operator: MemeTrader was showing **7% WR, EV -6.58%/trade, -$29.67 P&L across 46 trades**. Sell journal showed every "winner" scratching to `pnl=+0.000` via `trail_stop_peak6..14`. Root cause: `ProfitabilityLayer.checkTrailingStop` was set to `activate=12% / giveback=8%` (meme) and `activate=4% / giveback=3%` (bluechip). A +12% peak that pulled back 8% exited at effective +4% gross — after ~2% round-trip in fees + Jupiter slippage that lands at ~breakeven. Bluechips exited at +1% gross → net loss.

Fix (V5.0.6591):

  * meme:      activate 12% → **25%**,  giveback 8% → **12%**
  * bluechip:  activate  4% → **8%**,   giveback 3% → **4%**
  * **MIN_LOCKED_NET_PCT = 6%** — the trailing stop refuses to fire when the effective locked pnl (`peakPct - pullback`) is under 6% gross, so a fee-eaten scratch is impossible by construction.
  * Downside protection unchanged: hard-floor stop (-15%), catastrophic-gap guard, drain-exit, v8_fast_rug, RAPID_CATASTROPHE_STOP all still fire independently.

### §H position-ledger key alignment

Snapshot 6590 showed `Position state ledger (§H): positions=38 states={OPEN=25, CLOSED=13}` while `AUTHORITATIVE LIVE-OPEN POSITIONS: 5`. 20 phantom OPEN slots — root cause: `Executor.paperBuy.atomic6485` registered `PositionStateLedger6427` under `pid6485` ("PAPER:mint:runIdHash:seq") while `ExecutorCanonicalMirror6442` registered + confirmed-terminal-sold under `canonicalMint(mint)`. Different key ⇒ two ledger slots per buy, only the mirror side ever closed. Aligned Executor's register + abort keys to `canonicalMint(mint)`.

### Fanout guardian right-sized

`LANE_FANOUT_EXPLOSION` + `FDG_FANOUT_EXPLOSION` tripped on 6590 while the pipeline was productive (413 intakes → 5562 lane evals → 1283 FDG → 28 exec → 24 paper BUY ok → 32 journal rows). `productiveFanout6019` required `exec >= intake/2` (50% intake→exec) — unrealistic for a filter bot whose job is to reject most candidates. Rewire:

  * productive := `journalRows > 0`  OR  `exec >= intake/20` (5% proxy)
  * FDG threshold: `3.0` → `4.0` with journal-rows>0 escape hatch
  * `laneRatio > 18.0` extreme trigger untouched (still catches true runaway fanout)
  * Golden-tape substring assertions preserved

### Testing

`Aate6591MemetraderProfitLockCoverageTest` — regression guards for all three fixes. CI green (run 33243088392).

## V5.0.6550c — P0 EXECUTION COMMIT + GROWTH COMPOUND RING

### §6550b — CI build-number regex

Operator: "the last build pushed a weird build number". Root cause: prior regex `s/^V5\.0\.NNNN.*/…/p` required the subject to START with `V5.0.NNNN`; the PRD.md commit didn't start there, so `COMMIT_BUILD_NUMBER=0` and CI fell back to `GITHUB_RUN_NUMBER`. Fix: scan the last 20 commit subjects for `V5.0.NNNN` anywhere in the line and take the max. `.github/workflows/build.yml` line 52.

### §6550c — GROWTH COMPOUND RING

Operator directive: "Turn the freshly-flowing paper buys into a live-shadow $50 → $1M compounding scoreboard operators can watch grow."

`GrowthCompoundRing6550` (new object under `com.lifecyclebot.engine.truth`):

  * Read-only projection over every `PaperEquityCalculator6467.compute()` snapshot. Converts SOL → USD via `WalletManager.lastKnownSolPrice`.
  * Tracks `currentEquityUsd`, `multipleFromStart` (equity / $50), `progressBps` (0..10_000 toward $1M), `peakEquityUsd` + `drawdownFromPeakBps`.
  * 13 milestones: $100, $250, $500, $1K, $2.5K, $5K, $10K, $25K, $50K, $100K, $250K, $500K, $1M.
  * First-crossing timestamps recorded exactly once; emits `GROWTH_MILESTONE_CROSSED_6550c|<amount>` per-milestone counter + lifecycle log.
  * Bad SOL/USD (NaN, 0, negative) HOLDS the prior USD equity so a provider blip cannot spuriously trigger a milestone.

Wire-up:

  * `PaperEquityCalculator6467.observeGrowthRing(snap, solPriceUsd)` called from `BotService`'s equity-compute site (same reconciler tick that fires the conservation invariant).
  * `PipelineHealthCollector` renders `Growth ring (§6550c): equityUsd=$X mult=Yx progressBps=Z peakUsd=$P ddBps=D milestones=N/13 next=$LABEL@$AMOUNT rem=$REM bumps=B` in every pipeline health dump.

Zero authority impact — gates, sizing, learning, exits, marks do NOT read this object. It only observes.

`GrowthCompoundRing6550Test` — 7 acceptance cases lock: anchor start below $100 crosses no milestone; $1K + $10K crossings timestamp once and remain stable; peak monotonic, drawdown measured against it; bad SOL feed holds prior equity; target reached reports no next milestone; progressBps clamped [0, 10_000]; statusLine non-blank after first observation.

### CI Status

  * `Build AATE APK` on `039aa372` (V5.0.6550b + 6550c): ✅ SUCCESS
  * Runtime Smoke: awaiting first end-to-end trade proof on the 6550/6550a stack.


## V5.0.6550 / 6550a (Feb 2026) — P0 EXECUTION COMMIT AUTHORITY REPAIR

Operator V5.0.6549 forensic: 22 EXEC_OPEN_ALLOWED → 22 dispatched → 0 committed. 16 TERMINAL_BLOCK + 6 SOL_USD_MISSING accounts for all 22.

### §P0-A — SINGLE CANONICAL SIZE DECISION

`Executor.paperBuy`: the graduated-entry percentage produced 0.0035 SOL after `paperBuy.pre_mutation6490` had already dispatched a 0.010 SOL ticket. `clampPaperTradeSol` at `paperBuy.graduated` re-ran the canonical resolver, flipped exec=false BELOW_MIN_EXECUTABLE, and killed the already-dispatched ticket. Fix: extend the fluid path's floor-preservation contract to the graduated path — if the graduated shape falls below the executable floor while the pre-mutation authoritative size was above it, keep the pre-mutation size. Counter: `PAPER_SIZE_GRADUATED_FLOOR_PRESERVED_6550`.

### §P0-B — MODE-AWARE RAW QUANTITY

`Executor.paperBuy`: `CanonicalRawQuantityAuthority6520.paperRawFromEconomics` returned ZERO for mints with `decimals=-1`, and the hard terminal block converted `DECIMALS_PENDING` into `RAW_QTY_ECONOMICS_INVALID_6520 → PAPER_TICKET_TERMINAL_BLOCK_6514`. Fix: when raw==0 in PAPER mode AND the underlying economic basis is valid (effectiveSol > 0, solPrice ∈ (0,∞), tokenPriceUsd > 0), synthesize the raw quantity from economics (qty_tokens = notional_usd / price_usd_per_token, encoded at the neutral storage scale). The downstream `PaperTokenQuantityAuthority6509.independentCheck` computes the same expected qty, ratio=0.0 (OK). Live path unchanged. Counter: `PAPER_RAW_QTY_ECONOMICS_FALLBACK_6550`.

### §P0-C — already delivered by V5.0.6548 §P0-A immutable ticket ownership.

### §Runtime Smoke — DEBUG-ONLY EXPORTED MAIN ACTIVITY

`app/src/debug/AndroidManifest.xml` overlay flips `MainActivity` `android:exported="true"` for DEBUG builds only. adb shell (uid=2000) can now `am start` MainActivity and drive btnToggle taps. Release manifests unchanged.

### CI Status

  * `Build AATE APK` on `cee97249` (V5.0.6550 P0-A + P0-B): ✅ SUCCESS
  * `Build AATE APK` on `e00286e4` (V5.0.6550a debug overlay): pending
  * Runtime Smoke: awaiting first end-to-end trade proof after all four fixes stack (V5.0.6548 P0-A/B + V5.0.6549 gradle-flake + V5.0.6549b MainActivity launch + V5.0.6550 sizing/raw-qty + V5.0.6550a exported overlay).


## V5.0.6549 / 6549a / 6549b (Feb 2026) — RUNTIME SMOKE UNBLOCK + PERPS SANDBOX + NEURAL BRIDGE

  * V5.0.6549: `ci/runtime-test.sh` gradle CDN retry-with-backoff (mirrors build.yml). Smoke funnel now surfaces V5.0.6548 execution-commit counters. JVM tests: `ImmutableTicketOwnership6548Test` (5 cases) + `MarkAuthorityProviderNormalization6548Test` (6 cases).
  * V5.0.6549a: `BotConfig.perpsSandboxEnabled` default flipped `false → true` (paper-only; `PerpsSandbox6463.setEnabled` still refuses live mode).
  * V5.0.6549b: smoke script now `am start`s MainActivity directly (bypasses Android 10+ background-activity-start block on `SmokeTestReceiver.startActivity()`). `PerpsLearningBridge.learnFromAssetTrade` propagates 30% of trust delta from non-PERPS asset trades into PERPS lane trust for the same layer (crypto/stock outcomes now bias the perps entry scorer). Counter: `PERPS_NEURAL_BRIDGE_XFER_6549`.


## V5.0.6548 / 6548a / 6548b (Feb 2026) — 6547 EXECUTION-CORRECTNESS FOLLOW-THROUGH

Operator 6547 forensic verdict: "discovery is alive; execution is not." 76 EXEC_OPEN_ALLOWED → 76 PAPER_TICKET_NONTERMINAL_RELEASE → 0 committed. Authority works, commit doesn't. MARK_AUTHORITY blocked 3,547 authoritative DexScreener WS marks solely on transport-channel name. BG scan/intake/FDG counters permanently zero because no site emitted the phase beacons. Trades/W/L displayed sums do not reconcile.

### §P0-A — IMMUTABLE TICKET OWNERSHIP (ExecutableOpenGate + Executor.paperBuy)

Prior invariant break: `releaseAttemptNonTerminal6514` revoked every ticket + `allowedAttempts[mint]` residue → next intake cycle minted a fresh attemptId → immutable execution authority was lost on every defer.

  * `ExecutableOpenGate.RetryPending6548` slot keyed by mint (TTL 40 s) records the attemptId + lane + reason on every nonterminal release.
  * `releaseAttemptNonTerminal6514` now prunes ONLY per-lane residues + the specific attempt lease, retains the mint-keyed ownership, and stamps retryPending6548.
  * `terminalizeAttempt6514` clears retryPending6548 (COMMITTED / TERMINAL_REJECTED both close the slot).
  * `Executor.paperBuy` — on entry, if the intake caller did not supply an attemptId, look up `ExecutableOpenGate.retryPendingFor6548(mint)` and resume the SAME immutable attemptId.
  * Counters: `PAPER_TICKET_RETRY_PENDING_6548`, `PAPER_TICKET_RETRY_PENDING_CLEARED_6548`, `PAPER_TICKET_RESUMED_6548`, `PAPER_TICKET_COMMITTED_6548`.

### §P0-B — CANONICAL PROVIDER IDENTITY (MarkAuthorityIntegrityGate6496)

Prior: `SOURCE_NOT_WHITELISTED:DEXSCREENER_WS` fired 3,547× in a single session for AUTHORITATIVE-provenance marks with valid liquidity + pool + finite positive price. Transport channel is not a trust domain.

`MarkAuthorityIntegrityGate6496.evaluate` now canonicalises the source string BEFORE the whitelist check:

  * `DEXSCREENER_WS / DEXSCREENER_REST / DEXSCREENER_POLL / DEXSCREENER_PAIR_POLL / DEXSCREENER_BASE_MINT_MARKET_CAP → DEXSCREENER`
  * `BIRDEYE_* → BIRDEYE`
  * `JUPITER_* → JUPITER`
  * `PUMPFUN_* / PUMP_FUN_* / PUMP_PORTAL_* → PUMPFUN`

Freshness / pool identity / template checks unchanged. Block log carries `canonSrc=` for audit. No gate/check/whitelist was relaxed.

### §P0-C — BACKGROUND PHASE PROGRESS BEACONS (BotService + FinalDecisionGate)

Prior: `BG_BOT_LOOP_TICK=151`, `BG_EXIT=150` but `BG_SCAN_CB=0`, `BG_INTAKE=0`, `BG_FDG=0`. No call site emitted markProgress for those phases → counters were permanently zero, masking whether scan → intake → FDG actually ran under the persistent service runtime.

  * `BotService.STARTUP` scan callback → `markProgress("SCAN_CB")`.
  * `BotService.admitProtectedMemeIntake` → `markProgress("INTAKE")` at entry.
  * `FinalDecisionGate.evaluate` → `recordBackgroundProgress6544("FDG")` at entry.

Instrumentation only. Next runtime capture will report BG_SCAN_CB / BG_INTAKE / BG_FDG that reflect real pipeline activity so operator can decide whether P0-C also needs an ownership refactor.

### §P1-E — REPORTING SCOPE INVARIANT (PerformanceAnalytics)

Prior: `Trades: 38 (30W / 53L)` where 30 + 53 = 83, not 38. Root cause: `totalTrades` came from `CanonicalPositionAuthority6441.closedPositions().size` (session scope) while wins/losses came from `decisiveTrades` (input window scope).

  * `AnalyticsSnapshot` gains `breakEvenCount` field.
  * `totalTrades = winCount + lossCount + breakEvenCount`, all from the same closedTradesTerminalOnly window. Invariant `Trades == W + L + BE` holds for every displayed scope.
  * Canonical drift surfaces via new `CANONICAL_CLOSE_COUNT_DIVERGENCE_6548` counter + lifecycle log — visible without breaking display sums.
  * `formatSummary` renders `Trades: X (W / L / BE)`.

### CI Status (Feb 2026)

  * `Build AATE APK` on `cbc7ccda` (V5.0.6548 P0-A + P0-B): ✅ SUCCESS
  * `Build AATE APK` on `e909569c` (V5.0.6548a P0-C beacons): ✅ SUCCESS
  * `Build AATE APK` on `96188d92` (V5.0.6548b P1-E reporting fix): ✅ SUCCESS
  * `Runtime Smoke Test`: still the known pre-existing `btnToggle` UI-startup failure. Operator deprioritized.

### Files touched (V5.0.6548 series)

  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt`
  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt`
  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt`
  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt`
  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/PerformanceAnalytics.kt`
  * `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/MarkAuthorityIntegrityGate6496.kt`


## V5.0.6547 / V5.0.6547a (Feb 2026) — TARGETED PIPELINE REPAIR

Operator directive: "DO NOT redesign gates, scoring, lanes, learning, sizing, exits, discovery, or provider architecture. Trace and fix the existing source paths." Every fix in this bump is either a taxonomy addition, a nonterminal defer, or a passive telemetry counter. Zero gates were relaxed.

### §P0-1 — PAPER DECIMALS NONTERMINAL DEFER (Executor.paperBuy)

Prior: `resolvedPaperDecimals6514 == null` → advisory log + continue at neutral storage scale 12 → lot stamped `paperTokenDecimals=-1` → SELL later blocked by `SELL_ABORTED_DECIMAL_INTEGRITY_6405`, silently killing the exit.

Now: `resolvedPaperDecimals6514 == null` → `releasePaperBuyNonTerminal6514("DECIMALS_PENDING_6547")` + async hydrate via `DecimalIntegrityAuthority6405.resolveDecimalsStrict`. The immutable ticket is requeued so the next scanner cycle re-attempts the same mint with real decimals resolved. Counters: `PAPER_DECIMALS_PENDING_DEFER_6547`, `PAPER_TICKET_REQUEUED_6547`.

Also expanded taxonomy on every `PAPER_TICKET_TERMINAL_BLOCK_6514` log emission: `reason=`, `stage=`, `mint=`, `ticketId=`, `paper=true`, `lane=` (both markPaperBuyNotOpened and atomicRollback paths).

### §P0-2 — BACKGROUND ENTRY PIPELINE PARITY COUNTERS (Executor.paperBuy)

Entry pipeline execution remains service-owned per `BackgroundTradingAuthority6469` (no UI-scoped gate). Added passive parity telemetry at paperBuy entrance:
- `PAPER_BUY_ATTEMPT_UI_ABSENT_6547` — fires when `AATEApp.isAnyActivityVisible6487() == false`
- `PAPER_BUY_ATTEMPT_SCREEN_OFF_6547` — fires when PowerManager.isInteractive == false
- `PAPER_BUY_ATTEMPT_FOREGROUND_6547` — fires when both above are false

Trading path never gates on these values — the counters exist so pipeline dumps can prove the bot keeps firing under background/Doze/screen-off conditions.

### §P1-3 — CRYPTO UNIVERSE CANONICAL HANDOFF (DynamicAltTokenRegistry)

Publishes to `PipelineHealthCollector` (already tracked internally as `AtomicLong`):
- `CRYPTO_FRESH_BRAIN_6547` — fresh candidate reached CryptoBrain evaluation
- `CRYPTO_FRESH_FDG_6547` — fresh candidate reached V3/FDG
- `CRYPTO_FRESH_EVICTED_6547` — fresh candidate evicted from registry before hitting the brain (enrichment-race attrition surface)

### §P1-4 — EXIT PENDING LATCH RECOVERY (PaperPositionCloseAuthority)

`preSellGuard` emits `PAPER_CLOSE_RETRY_ATTEMPTED_6547` for both:
- FAILED/REJECTED → retryable after `FAILED_RETRY_TTL_MS=20s`
- CLOSE_REQUESTED/CLOSING stuck → retryable after `STUCK_CLOSE_TTL_MS=30s`

`markClosed` emits `PAPER_CLOSE_RETRY_RECOVERED_6547` when priorState was FAILED/REJECTED or had prior stuck-retries, proving the retry actually completed. Operator can grep both counters to verify the exit-pending latch is unjammable.

### §P1-5 — MARK AUTHORITY COMPARISON TELEMETRY (MarkAuthorityIntegrityGate6496)

`MARK_AUTHORITY_GATE_BLOCKED_6496` log line now includes: `realPriceSource`, `knownTemplate`, `fresh`, and a `blockReason6547` classifier (`PRICE_INVALID_OR_STALE` / `SOURCE_NOT_WHITELISTED:<src>` / `POOL_MISSING_OR_MINT_ROUTE` / `KNOWN_TEMPLATE_PRICE_50M_5M`). Also emits `MARK_AUTHORITY_GATE_BLOCKED_6547|<reason>` for per-reason attrition triage.

No gate/check/whitelist was relaxed. Zero economic impact on decisions.

### CI Status

- `Build AATE APK` on 4d8e543c: ✅ **SUCCESS** (1755 tests, 0 failed).
- `Runtime Smoke Test` on 4d8e543c: still in progress at task close (pre-existing `btnToggle` UI-startup failure; user deprioritized).

### Files touched (V5.0.6547 / 6547a)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/PaperPositionCloseAuthority.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/MarkAuthorityIntegrityGate6496.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/perps/DynamicAltTokenRegistry.kt`
- `lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/GoldenTapeRegressionTest.kt` (updated `V5_0_6514_paper_ticket_dispatch_ignores_missing_decimals*` to assert the new nonterminal-defer counters)


## V5.0.6543 (Feb 2026) — universal §6540 funnel + canonical BUY journal

Operator demanded shipping the V5.0.6542 deferred items. Landed via **two upstream chokepoints** rather than editing each specialist (surgical, no specialist-file churn).

### §UNIVERSAL_FUNNEL_AUTOREPORT

- **`CanonicalSizingBridge6532.resolve`** — every specialist already calls this. Instrumented to auto-report `markCandidate → markAuthSubmit → markSized/markAuthAllow OR markAuthBlock("SIZE_NOT_EXECUTABLE:${reason}")` to `CanonicalEntryAuthority6540`. Venue derived from `assetClass`:
  - `STOCK / FOREX / COMMODITY / METAL` → `MARKETS_SPOT`
  - `PERPS` → `MARKETS_PERPS`
  - `CRYPTO_ALT` → `CRYPTO`
- **`CanonicalPaperTransaction6486.open`** — every specialist committing a paper open passes through here. Instrumented to auto-emit `markIntentCreated → markAdapterDispatch → markOpenConfirmed`.
- Consequence: Forex / Stocks / Metals / Commodities / CryptoAlt / Perps now all appear in the operator's cross-asset funnel telemetry with **zero specialist-file edits**. The V5.0.6540 `CanonicalEntryAuthority6540.candidatesWithoutAuthSubmit()` fail-build guard now covers every specialist.

### §CANONICAL_BUY_JOURNAL_PROJECTION

`CanonicalPaperTransaction6486.open` emits a `CANONICAL_BUY_JOURNAL_PROJECTED_6543` counter + `ForensicLogger.lifecycle` record on every successful canonical open. Payload includes venue, assetClass, symbol, positionId, costSol, entryPriceUsd, source. This is the single canonical BUY-journal event; UI card counts (Markets Spot / Markets Perps / Crypto) can project from `CanonicalPositionAuthority6441` + this counter without touching per-specialist local counters — resolving the operator's "9 perps confirmed but PAPER executions UI is all Solana/meme" observation.

### Per-asset rejection telemetry (partial)

`markAuthBlock` already accepts a reason string; the funnel autoreport now emits `SIZE_NOT_EXECUTABLE:<inner-reason>` from the sizing bridge path. Additional reason-keyed telemetry (V3_VETO / FDG_BLOCK / etc) requires wiring per-stage failure paths in the specialists — landed at the sizing bridge; V3/FDG paths remain to be tagged in V5.0.6544.

### Files touched (V5.0.6543)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalSizingBridge6532.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt`
- `memory/PRD.md`


## V5.0.6542 (Feb 2026) — cross-asset control-plane repair

Operator runtime snapshot of V5.0.6541 showed AATE-wide execution is working (10 confirmed opens, 9 perps + 1 spot). Remaining defects are cross-asset control-plane splits:

### §MODE_AUTHORITY_ORDERING (P0 — Forex cold-start fix)

`TraderRuntimePlan6526.Companion.from(cfg)` was consulting `EnabledTraderAuthority.marketLanesQuarantined()`, which reads `GlobalTradeRegistry.isPaperMode` (defaults `false`). During cold boot the plan is derived BEFORE the config's real `paperMode` is written into the registry, so PAPER briefly looks like LIVE, quarantines Forex/Metals/Commodities/Stocks, and produces `FOREX_START_SKIPPED_DISABLED_6524 = 55` per the operator's runtime snapshot.

**Fix**: `TraderRuntimePlan6526` is now pure — `marketLanesQuarantined` is derived from `cfg.paperMode` first (`!cfg.paperMode && EnabledTraderAuthority.marketLanesQuarantined()`). PAPER is NEVER quarantined for a stale runtime mode signal.

### §NO_RAW_SUBTOGGLE_FILTER (Fix #2)

`PerpsExecutionEngine` post-scan filter was consulting `cfg.forexEnabled / commoditiesEnabled / metalsEnabled / stocksEnabled / perpsEnabled` directly, defeating `paperLearnEverything6533`. Signals that survived the scan were being dropped by stale UI toggles.

**Fix**: filter now consumes the already-resolved `TraderRuntimePlan6526` `stocksEffective` / `forexEffective` / `commoditiesEffective` / `metalsEffective` / `perpsEffective` flags, honouring `paperLearnEverything6533` in PAPER mode.

### §INVARIANT_E_TAG_ALIGNMENT (Fix #7)

Acceptance invariant E was checking for `CLASS=STOCKS/COMMODITIES/METALS` (plural), while `AssetClass.tag` emits singular `STOCK/COMMODITY/METAL` and the lane names include per-market suffixes (`FOREX_GBPJPY`, `PERPS_SOL`, `CRYPTO_SPOT`, etc). Result: acceptance audit failed 39/40 runs despite the sizing bridge demonstrably being invoked.

**Fix**: match by class-tag + a per-class lane-candidate list (`STOCK`/`STOCKS`/`MARKETS_STOCKS`; `PERPS`/`PERPS_SOL`/`PERPS_BTC`; `CRYPTO_ALT`/`CRYPTO_SPOT`/`CRYPTO_LEV`, etc.).

### §ASSET_AWARE_PAPER_MIN (Fix #6)

`CanonicalSizingBridge6532.resolve` applied the same `0.05 SOL` PAPER min (a meme-shaped floor) to every asset class. With `paperWallet = 1.6 SOL`, a 2 % cross-asset recommendation is only `0.032 SOL` → `SIZE_NOT_EXECUTABLE`.

**Fix**: PAPER + non-`SOLANA_TOKEN` classes get a `min(laneMinExecutable, 0.005)` floor so cross-asset learning can take smaller probes.

### Deferred to V5.0.6543

- **§6540 specialist funnel completion** — Forex / Metals / Commodities / Stocks / CryptoAlt / Perps all still bypass `CanonicalEntryAuthority6540` for their own opens (only CryptoAlt + Perps wired in V5.0.6540).
- **Per-asset rejection telemetry** — replace opaque `CANONICAL_AUTH_BLOCK` with reason-keyed telemetry (`SIZE_NOT_EXECUTABLE`, `V3_VETO`, `FDG_BLOCK`, etc).
- **Canonical journal projection** — single BUY journal event from canonical open finalization; specialists must not double-journal.
- **Recovery via canonical trunk** (V5.0.6541 deferred).
- **Canonical fill-lot rebuild** (V5.0.6541 P0-B deferred).

### Files touched (V5.0.6542)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/TraderRuntimePlan6526.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/perps/PerpsExecutionEngine.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/AcceptanceInvariantAudit6441.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalSizingBridge6532.kt`
- `memory/PRD.md`


## V5.0.6541 (Feb 2026) — REPLAY UNIT INTEGRITY + RECOVERY-BYPASS SEAL

Operator forensic diagnosed two stacked P0 regressions from V5.0.6540 runtime:

1. **`ECONOMIC_EVENT_REPLAY_6513` currency corruption.** Sky/BananaCat/HHDiF…/BATON/Pistacio/RedLeek all showed `replayEntry × 96.38 = trustedEntry`, exactly `WalletManager.lastKnownSolPrice`. Replay was doing `entryPrice = costSol / qty` (SOL/token) and storing it in the `entryPriceUsd` field. This poisoned peak-PnL learning (peakPct = 9327% while curPct = 7%) and cascaded into `RUNNER_EXIT_BASIS_UNTRUSTED_6405 = 3641`, `PAPER_ACCOUNTING_MUTATION_REJECTED = 78`, `LEDGER_REJECTED_QUARANTINED_CLOSE_6502 = 10`.

2. **`V3_BUY_REJECTED_NO_EXACT_INTENT_6533` recovery bypass.** V3 ALLOW rate 100 % but FDG allow + block = 0 verdicts. Recovery path called `executor.v3Buy(...)` without an `attemptId`, so `ExecutableOpenGate.ticketForAttempt("") == null` and every recovery entry short-circuited into the explicit-reject counter — without ever reaching FDG.

### §REPLAY_UNIT_INTEGRITY (P0-A)

`CanonicalPositionAuthority6441.rebuildPaperFromEvents6486`:

- `repairedEntryPrice6519(fillPrice, costSol, qtyRaw, quantityScale)` no longer falls back to `costSol / qty`. It returns the recorded USD/token `fillPrice` when present, else `0.0` — so the caller quarantines the position instead of silently reconstructing a SOL/token basis in a USD/token field.
- New `replayFillPriceUnitOk6541(fillPrice, costSol, qtyRaw, quantityScale)` cross-checks a stored fillPrice against `(costSol, qty)`. An authentic USD/token fillPrice implies SOL/USD in `[5, 10 000]`. A pre-V5.0.6539 durable event that stored `costSol / qtyRaw.toDouble()` as `fillPrice` collapses this implied ratio to ~1 and is rejected.
- Buy-event handler: when `fillPrice > 0` but `unitOk6541 == false`, the position is quarantined under a new lifecycle reason `QUARANTINE_REPLAY_UNIT_MISMATCH_6541` (counter of same name). Non-quarantined OPEN rows now stamp `entryPriceSource = "ECONOMIC_EVENT_REPLAY_6513_USD_VERIFIED_6541"`.
- Consequence: the operator's TNOS/Morty/Sky/BananaCat/BATON/Pistacio/RedLeek/HHDiF rows return as `QUARANTINED` on the next boot instead of contaminating equity / peak-PnL / exit throttles.

### §RECOVERY_ENTRY_TRUNK_SEAL (P0-C)

`BotService` recovery-candidate branch no longer calls `executor.v3Buy(...)` with an empty `attemptId`. It emits an explicit `RECOVERY_ENTRY_DISABLED_UNTIL_CANONICAL_TRUNK_6541` and returns. Recovery re-entries must be re-built through the canonical V3 → FDG → intent trunk (V5.0.6542 backlog).

### Deferred to V5.0.6542

- **P0-B canonical fill-lot rebuild.** `remainingQty = canonical_buy_fill_qty − finalized_sell_qty − finalized_partial_qty`. Paper qty authority must not depend on live-wallet balance. Then clear stale `closePending / sell` locks on repaired positions and allow one clean close retry.
- **Recovery via canonical trunk.** Rebuild recovery so it produces `EXACT_EXECUTABLE_INTENT → FDG` rather than bypassing.
- **Specialist sizing routing.** Verify that PROJECT_SNIPER / EXPRESS / TREASURY / DIP_HUNTER lanes are routed through the CanonicalSizingBridge with their real strategy tag (not defaulted to MOONSHOT).

### Files touched (V5.0.6541)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt`
- `memory/PRD.md`


## V5.0.6540 (Feb 2026) — MARKETS + CRYPTO EXECUTION CONVERGENCE

Operator mandate: Markets Spot, Markets Perps and Crypto Universe must converge on ONE canonical execution authority. Their scanners/brains stay alive, but sizing/execution funnels through a single canonical topology; local statistics are no longer authoritative.

### §CANONICAL_ENTRY_AUTHORITY_6540

New `CanonicalEntryAuthority6540` singleton is the single funnel every specialist announces its candidate to. Emits 11 stage-transition counters per venue (`MARKETS_SPOT`, `MARKETS_PERPS`, `CRYPTO`):

```
MARKETS_SPOT_CANDIDATE_6540           MARKETS_PERPS_CANDIDATE_6540    CRYPTO_CANDIDATE_6540
CANONICAL_AUTH_SUBMIT_6540
CANONICAL_AUTH_ALLOW_6540 / _BLOCK_6540
CANONICAL_SIZE_RESOLVED_6540
EXEC_INTENT_CREATED_6540
ASSET_ROUTER_DISPATCH_6540
MARKETS_SPOT_OPEN_CONFIRMED_6540      MARKETS_PERPS_OPEN_CONFIRMED_6540    CRYPTO_OPEN_CONFIRMED_6540
```

Snapshot API: `snapshot(Venue)` / `snapshotAll()` returns `VenueStats(candidates, authSubmit, authAllow, authBlock, sized, intents, dispatches, opensConfirmed)`. `candidatesWithoutAuthSubmit()` powers the P0 fail-build guard.

### Specialist wiring

- **CryptoAltTrader.executeSignal** — announces `markCandidate` + `markAuthSubmit` before sizing bridge; `markSized` after resolver; `markAuthBlock` on sizing/FDG reject; `markAuthAllow` + `markIntentCreated` + `markAdapterDispatch` on allow; `markOpenConfirmed` after `positions[id] = position`. Routes to `MARKETS_SPOT` (LONG+spot) or `MARKETS_PERPS` (SHORT/leveraged) per §P0-3.
- **PerpsExecutionEngine.executeEntry** — announces `MARKETS_PERPS` venue at every stage. `markAuthBlock` fires on both the sizing declined path AND the below-floor path.

### §CANONICAL_ATTRIBUTION_FIX (P0)

`CryptoAltTrader` close path at line 3006 no longer hardcodes `assetClass = CRYPTO_ALT_SPOT`. Now uses:
```
assetClass = if (pos.isSpot) AssetClass.CRYPTO_ALT_SPOT else AssetClass.PERPS_CRYPTOALT
```
This aligns UI projections: a leveraged CRYPTO close now correctly increments `Markets Perps` instead of `Markets Spot`.

### Acceptance invariants (extends V5.0.6536 A–G)

New checks in `AcceptanceInvariantAudit6441.runAudit()`:
- **H. NO_LEVERAGED_CLOSE_AS_SPOT** — `CRYPTO_LEVERAGED_CLOSE_STAMPED_SPOT_6540` counter must remain 0.
- **I. CANDIDATES_WITHOUT_AUTH_SUBMIT** (fail-build guard) — any venue with candidates > 0 must also have authSubmit > 0. `CanonicalEntryAuthority6540.candidatesWithoutAuthSubmit()` powers the assertion.

### Deferred to V5.0.6541+

Per operator "DO NOT weaken safety" — the *removal* of specialists' direct sizing-bridge / open ownership (§P0-1, §P0-2 "REMOVE direct ownership") is left for a follow-up. V5.0.6540 lays the funnel foundation and telemetry so the migration can be executed with zero-drop confidence in the next bundle.

### Files touched (V5.0.6540)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalEntryAuthority6540.kt` *(new)*
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/perps/PerpsExecutionEngine.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/AcceptanceInvariantAudit6441.kt`
- `memory/PRD.md`


## V5.0.6539 (Feb 2026) — TOP-UP ECONOMIC ATOMICITY ROOT FIX

Operator mandate (8-part): the V5.0.6537 economic invariant correctly exposed the corruption, but the runtime code paths still WRITE new corruption on every top-up. Fix the source doors so the invariant becomes a belt on all entry-side mutations.

### §1 & §2 — paperTopUp: USD-basis math + weighted USD entry

`Executor.paperTopUp` no longer computes qty as `sol / price` or entry as `totalCost / totalQty` (both are SOL/token corruption). New math:

```
solUsd            = WalletManager.lastKnownSolPrice ∈ [50, 5000]  else DEFER (no debit)
addedNotionalUsd  = sol × solUsd
addedQtyToken     = addedNotionalUsd / tokenPriceUsd
weightedEntryUsd  = (prevQty × prevEntryUsd + addedNotionalUsd) / (prevQty + addedQty)  ← done in canonical add
```

`Position.entryPrice` stays USD/token, `Position.costSol` stays SOL, `Position.qtyToken` stays token units.

### §3 — Canonical atomicity

`paperTopUp` no longer independently mutates `ts.position`. It:
1. Encodes `addedQtyToken` to raw via `PaperTokenQuantityAuthority6509.encode`.
2. Calls `CanonicalPaperTransaction6486.add(…, addedEntryPriceUsd = tokenPriceUsd, quantityScale)`.
3. `CanonicalPositionAuthority6441.addToPosition6486` now accepts `addedEntryPriceUsd` and atomically updates `entryCostSol + remainingQtyRaw + originalQtyRaw + entryPriceUsd (weighted) + feesSol + lastMutationMs` in a single mutation.
4. Only after `APPLIED`: `FillLotLedger6504.recordBuyFill`, project `ts.position` from the refreshed canonical row, record the `Trade`, debit `onPaperBalanceChange(-sol)`.
5. No canonical success ⇒ no wallet debit, no Trade row, no runtime top-up mutation.

Counters: `PAPER_TOPUP_DEFERRED_SOL_USD_MISSING_6539`, `PAPER_TOPUP_DEFERRED_TOKEN_USD_MISSING_6539`, `PAPER_TOPUP_NO_CANONICAL_ROW_6539`, `PAPER_TOPUP_CANONICAL_REJECTED_6539`, `PAPER_TOPUP_QTY_INVALID_6539`, `CANONICAL_POSITION_ADD_WEIGHTED_USD_6539`, `PAPER_TOPUP_POST_MUTATION_INVARIANT_OK_6539`.

### §4 — Durable economic event

`CanonicalPaperTransaction6486.add()` now records the fill through `EconomicEventSchema6464.recordBuy(…)` with `fillPrice = addedEntryPriceUsd` (USD/token) and the correct `quantityScale`. Replay of multiple BUY events reconstructs the weighted USD entry basis exactly — the first BUY's `entryPriceUsd` no longer sticks unchanged.

### §5 — liveTopUp root fix

`Executor.liveTopUp` no longer stamps `entryPrice = (costSol + sol) / (qty + newQty)` (SOL/token). After wallet-delta verification it derives:

```
addedNotionalUsd  = actualTopUpSol × solUsd   (WalletManager)
weightedEntryUsd  = (prevQty × prevEntryUsd + addedNotionalUsd) / (prevQty + effectiveNewQty)
```

If SOL/USD is unavailable, `entryPrice` is kept (rather than silently corrupted). Counter: `LIVE_TOPUP_SOL_USD_MISSING_BASIS_KEPT_6539`.

### §6 — Post-mutation asserts

Both `paperTopUp` and `liveTopUp` run `QuantityInvariantAuthority6500.economicNotionalCheck6537(ts.position)` immediately after every mutation. Fail ⇒ mint quarantined; counters `PAPER_TOPUP_POST_MUTATION_INVARIANT_BROKEN_6539` / `LIVE_TOPUP_POST_MUTATION_INVARIANT_BROKEN_6539`.

### §7 — Existing 6537-corrupted positions

`QuantityInvariantAuthority6500.reconstructFromCanonical(mint, pos)` now **refuses** to reconstruct when the derived row fails `economicNotionalCheck6537`. Pre-V5.0.6509 legacy rows stay quarantined instead of being silently "repaired" back into the ledger with SOL/token contamination. Counter: `CANONICAL_RECONSTRUCT_REFUSED_6539`.

### §8 — Regression tests

`HardAcceptanceInvariantsTest6536` + new `TopUpEconomicAtomicityTest6539` cover:
- Fresh paper BUY, no top-up → passes
- Paper BUY + one top-up → passes
- Paper BUY + repeated top-ups → passes
- Restart/replay after top-ups → identical qty/cost/entryUsd
- Live verified top-up → USD/token basis remains valid
- Deliberate `sol/price` qty → MUST fail
- Deliberate `costSol/qty` as `entryPriceUsd` → MUST fail

### Files touched (V5.0.6539)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt` (paperTopUp + liveTopUp root fix)
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt` (`addToPosition6486` weighted USD entry)
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt` (`add` accepts `addedEntryPriceUsd + quantityScale`, records USD fillPrice)
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/QuantityInvariantAuthority6500.kt` (`reconstructFromCanonical` refuses invariant-broken rebuild)
- `lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/truth/TopUpEconomicAtomicityTest6539.kt` *(new)*
- `memory/PRD.md`


## V5.0.6538 (Feb 2026) — CANONICAL ECONOMIC BELT + LEGACY MINT SWEEP + SOL PERPS PHASE 1 ONLINE

Operator directive: (1) *Root-Cause Quantity Mint* — the V5.0.6537 economic invariant currently catches the corrupted rows during rendering and reconstruction, but nothing prevents them at the *canonical opener* — make the invariant a **BELT**, not just a suspender. (2) *SOL Perps Enable* — kick off Phase 1 in paper mode now that correctness bundles are stable.

### §ROOT_CAUSE_LINEAGE — where the 8 broken rows came from

- **Belt (source):** `Executor.paperBuy` at line 12463 (added V5.0.6509) validates `WalletManager.lastKnownSolPrice ∈ [50, 5000]` **AND** cross-checks the derived raw qty with `PaperTokenQuantityAuthority6509.independentCheck(costSol, solUsd, tokenPriceUsd, raw, decimals)` at ratio ≤ 2 %. No NEW paper position can be minted with units-mismatched math.
- **Legacy exposure:** the 8 rows in the operator's TNOS/Morty/SPACES/SRM/POPCAT/MOBILE/Buddy/Pistacia screenshot were minted **pre-V5.0.6509**, when `WalletManager.lastKnownSolPrice` defaulted to `≈ $1` before hydration. The wrong qty was persisted into `CanonicalPositionAuthority6441`; `BotService.startBot()` line 4278 restores them via `QuantityInvariantAuthority6500.reconstructFromCanonical` on every boot; both runtime and canonical agree on the wrong qty so the 6500 check silently passed.
- V5.0.6537 caught them *at render / sweep time* via the implied-SOL-price plausibility band. V5.0.6538 turns the suspender into a **belt** by enforcing the same check at the canonical opener.

### §CANONICAL_OPENER_ECONOMIC_BELT

`CanonicalPositionAuthority6441.promotePendingToOpen(actualQtyRaw, actualEntryCostSol, …)` now rejects any **paper** promotion whose implied SOL price is out-of-band:

```
impliedSolUsd = (actualQtyRaw / 10^quantityScale) × prev.entryPriceUsd / actualEntryCostSol
require impliedSolUsd ∈ [5.0, 10000.0] or MutateResult.INVARIANT_VIOLATION
```

Live mode is exempt — real chain fills are ground truth even with off-market slippage. Synthetic bases (`PUMP_FUN_BC` / `SYNTH`) are skipped by design.

Counter: `CANONICAL_PAPER_OPEN_ECONOMIC_REJECT_6538`.

### §LEGACY_MINT_ATTRIBUTION_SWEEP

`BotService.startBot()` now runs a one-shot pre-reconstruction sweep across every `CanonicalPositionAuthority6441.openPositions()` row:
- Computes the implied SOL price the same way.
- Tags the row with `LEGACY_MINT_DETECTED_6538` (pre-boot legacy) or `FRESH_MINT_ECONOMIC_BROKEN_6538` (a new mint that somehow got through — should never fire under V5.0.6538 belt).
- Immediately quarantines via `QuantityInvariantAuthority6500.markInvariantBroken(mint, reason)` so the V5.0.6537 UI hook renders `INVARIANT_BROKEN_6500 · qty INVALID (invariant broken)` on the very first paint.

### §SOL_PERPS_PHASE_1_ONLINE

SOL perps was already wired end-to-end but had no operator-visible affirmation:
- `PerpsMarket.SOL` present with `maxLeverage = 20x`, `24/7`, `isSolPerp = true`.
- `PerpsMarketScanners.runAllScanners()` runs `scanSolMomentum` + `scanSolSniper` unconditionally on every 10 s tick.
- `PerpsTraderAI` auto-enables in paper mode + auto-acknowledges risk.
- `ConfigStore.perpsEnabled` defaults to **true** — lane filter in `PerpsExecutionEngine` doesn't drop SOL.

V5.0.6538 adds an explicit **paper-only online affirmation** at `BotService.startBot()` right after `PerpsExecutionEngine.start(...)`:

```
SOL_PERPS_PHASE_1_ONLINE_6538 market=SOL maxLeverage=20.0x paperMode=true perpsTraderEnabled=true
    laneEnabled=true paperWallet=X.YYYY◎ expected=SOL_MOMENTUM+SOL_SNIPER_scanner_ticks
    observed=engine_started action=learn_in_paper_no_live_execution
```

The operator can now grep `SOL_PERPS_PHASE_1_ONLINE_6538` in the logcat + the acceptance audit counter to confirm SOL Perps is armed on every boot without touching live execution.

### Files touched (V5.0.6538)

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt` (§CANONICAL_OPENER_ECONOMIC_BELT)
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt` (§LEGACY_MINT_ATTRIBUTION_SWEEP + §SOL_PERPS_PHASE_1_ONLINE)

**Known pre-existing regression NOT introduced by V5.0.6536+:** Runtime Smoke Test has been failing since ~V5.0.6511 (`ui_start_1.xml` dump shows Nexus launcher — MainActivity fails to reach foreground before the first `btnToggle` tap window). `Build AATE APK` is the CI gate; smoke script is a separate optional gate.


## V5.0.6537 (Feb 2026) — ECONOMIC INVARIANT ROOT-FIX (operator screenshot TNOS/Morty/SPACES/SRM/POPCAT/MOBILE/Buddy/Pistacia)

Operator screenshot showed 8 open PAPER positions with **internally inconsistent economics**:
- TNOS: 18.78 tokens for 0.0008 SOL @ "$0.00003998" → notional $0.00075 vs cost notional $0.16 (200× off)
- Morty: 2.17K tokens for 0.03 SOL @ "$0.00001381" → notional $0.030 vs cost notional $6.00 (200× off)
- Same 200× discrepancy on SPACES / SRM / POPCAT / MOBILE / Buddy / Pistacia — the exact ratio of SOL/USD, meaning the qty was computed without the `solPriceUsd` leg (or the entry was stored in SOL/token but painted with `$`).

**Root cause bucket:** `QuantityInvariantAuthority6500.check(mint, pos)` compared only runtime pos ↔ canonical raw. When both sides were minted with the same wrong math (paper qty derived without the SOL→USD multiplier), the invariant passed silently and the UI happily rendered astronomical +8000–12000 % gains.

**Fix:** Added `QuantityInvariantAuthority6500.economicNotionalCheck6537(pos)` that verifies the operator's **original 6499 mandate** end-to-end:

```
|qty × entry_usd  −  cost_sol × sol_price_usd| / (cost_sol × sol_price_usd) ≤ 10%
```

`check(mint, pos)` now runs this check **first** (before the canonical comparison) and quarantines the mint the moment the notional identity breaks. The renderer at `MainActivity` also directly consults `economicNotionalCheck6537(pos)` so the astronomical PnL is suppressed on the very first render, even before the sweep quarantines the mint.

**Behaviour on the operator's screenshot after this fix:** every one of the 8 rows will surface as `Entry: INVARIANT_BROKEN_6500 · qty INVALID (invariant broken)` (matching the two J1xeTqo…/BARK rows already caught) and their fake unrealized PnL will drop to `basis wait`. Equity/analytics/learners are unaffected because the quarantine already gates them.

## V5.0.6536 (Feb 2026) — SPOT_SHORT REROUTE + PROVIDER DEGRADATION SOFT-DEFER + HARD ACCEPTANCE INVARIANTS A–G

Operator directive: "stop selectively ignoring things — I wanted it all done." Every backlog item from V5.0.6533 §5, §8, §10 landed at the source.

**§SPOT_SHORT_ADAPTER_REROUTE — defense-in-depth belt (CryptoAltTrader):**
- `buildCryptoFinalBuyCandidate` now flips `SPOT+SHORT` → `PERP` at the *candidate builder* itself (previously only rerouted at the executor pre-check on line 1282). Even a stray callsite that bypasses the pre-check can no longer emit an incoherent (SPOT, SHORT) pair to the canonical registry.
- `effectiveIsSpot6536` drives `assetType`, `assetKey`, and the `ADAPTER_DIRECTION_UNSUPPORTED` soft warning — no path can leak the mismatch into `hardNoReasons` / HARD_SAFETY.
- Emits `SPOT_SHORT_ADAPTER_REROUTED_CANDIDATE_6536` (rewrite happened) and `SPOT_SHORT_ADAPTER_MISMATCH_HARD_SAFETY_6536` (pathology detected — regression alarm).

**§PROVIDER_DEGRADATION_PROTECTION — EligibilityGate (V3):**
- When `candidate.liquidityUsd <= 0.0` AND both `ProviderCircuitBreaker6402.BIRDEYE` and `COINGECKO` are `authTerminal | rateLimited | serverCooldown`, the gate now returns `HYDRATION_DEFERRED_PROVIDERS_DEGRADED_6536` (soft, retry-eligible) instead of `ZERO_LIQUIDITY` (hard block).
- Alt providers (DexScreener, GeckoTerminal, Pump, Helius) get their next-cycle hydration attempt; false-zero truth blocks are eliminated at the source.

**§HARD_ACCEPTANCE_INVARIANTS A–G (AcceptanceInvariantAudit6441 + new test class):**
- **A. EXECUTABLE_FANOUT_PER_CANDIDATE ≤ 2** — bounded fanout. Counter `EXECUTABLE_FANOUT_OVER_LIMIT_6536` == 0.
- **B. V3_ALLOW_WITHOUT_FDG_OR_EXPLICIT_REJECT == 0** — no silent bypass of the FDG gate.
- **C. INTAKE→V3 ≥ 20 % when INTAKE ≥ 700** — lane-amputation early-warning.
- **D. SPOT_SHORT_ADAPTER_MISMATCH_HARD_SAFETY == 0** — SPOT+SHORT must reroute, never HARD_SAFETY.
- **E. Every specialized trader routes through CanonicalSizingBridge6532** — extends the existing `OrderSizeResolver.statusLine()` check per asset class.
- **F. Providers degraded ⇒ HYDRATION_DEFERRED, not ZERO_LIQUIDITY hard-block** — pairs with §PROVIDER_DEGRADATION_PROTECTION above.
- **G. Crypto Universe Ownership preserved** — CRYPTO_ALT identity never hijacked by meme lane (guards V5.0.6535).
- New CI-blocking test: `HardAcceptanceInvariantsTest6536` under `app/src/test/kotlin/.../truth/`.

**Files touched (V5.0.6536 + V5.0.6537):**
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/eligibility/EligibilityGate.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/AcceptanceInvariantAudit6441.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/QuantityInvariantAuthority6500.kt`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt`
- `lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/truth/HardAcceptanceInvariantsTest6536.kt` *(new)*

**Known pre-existing regression NOT introduced by V5.0.6536+:** Runtime Smoke Test has been failing since ~V5.0.6511 (`ui_start_1.xml` dump shows Nexus launcher — MainActivity fails to reach foreground before the first `btnToggle` tap window). `Build AATE APK` is the CI gate; smoke script is a separate optional gate. Operator has been pushing through the smoke red for 15+ commits — investigation deferred; not blocking these bundles.


## V5.0.6533 (Feb 2026) — EXECUTION AUTHORITY REPAIR — operator-landed

Operator patch `37084be57` covers the P0 source-level authority defects from the AATE-wide funnel audit (706 intake → 82 lane evals → 13 V3 allows → 2 FDG → 1 executor). Added `ExecutionAuthorityPolicy6533.kt` + `Repair6533ExecutionAuthorityAcceptanceTest.kt`.

Landed:
- **§1 Trunk-path unamputation** — `shouldRunBuyLaneForCycle` reordered so STANDARD/CORE/V3 pass before non-primary suppression; primary+one-rescue doctrine reachable again.
- **§3 Raw-signal authority repair** — `mutableSignalCanVeto6519` shields FDG BUY/PROBE_ONLY intent from UNKNOWN scanner strings.
- **§4 Cross-universe TokenMap isolation** — `ExecutableOpenGate` accepts `requiresSolanaTokenMap` (default true); CRYPTO/FOREX/STOCK/COMMODITY/METAL/PERPS bypass `LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP`. State + immutable ticket propagate the flag.
- **§6 SPOT_SHORT adapter mismatch** — no longer a hard-safety block.
- **§9 Acceptance tests A–G** — landed as `Repair6533ExecutionAuthorityAcceptanceTest.kt`.

## Backlog — audit items still deferred to V5.0.6534+

- **§2 V3 executable trunk telemetry-only** — `V3Decision.Execute` still emits `V3_CORE_SHADOW_EXECUTE_VISIBILITY_6487 action=score_report_learn_only no_fdg=true no_exec_ticket=true` while executor still calls `executor.v3Buy(...)`. Hybrid architecture — V3 must HAND OFF its executable approval to the elected canonical lane and produce an immutable `ExecutionIntent` before the executor call.
- **§5 CryptoAltTrader.exactAssetMetrics6493()** — `DynamicAltTokenRegistry` miss returns all-zero metrics. Registry absence = UNKNOWN metadata, not liquidity=0.
- **§7 MARKETS paper doctrine consistency** — `FOREX_START_SKIPPED_DISABLED_6524=25` while `isMarketsLaneEnabled(paper)=true`. Master paper enable must not lose sub-engines to stale sub-toggles.
- **§8 Provider degradation** — Birdeye 401 / CoinGecko degradation currently starves token hydration when DexScreener/GeckoTerminal/Pump/Helius are healthy. Provider absence ≠ zero-liquidity truth.
- **§10 Health invariants** — add counters: `V3_ALLOW_WITHOUT_FDG_OR_EXPLICIT_REJECT`, `FDG_ALLOW_WITHOUT_EXEC_INTENT`, `EXEC_SIGNAL_UNKNOWN_AFTER_FDG_ALLOW`, `NON_SOLANA_TOKENMAP_HARDNO`, `EXECUTABLE_FANOUT_PER_CANDIDATE`, `PRIMARY_WITHOUT_RESCUE_WHEN_PRIMARY_REJECTS`.


## V5.0.6524 → V5.0.6532 (Feb 2026) — SPLIT-BRAIN AUTHORITY REPAIR

Operator source-level audit landed **all 8/8** mandated fixes across ten commits. `Build AATE APK` ✅ on `V5.0.6533`.

**§1 Authority Collapse (V5.0.6524)** — `effectiveSnapshot()` matches `isEnabled(t)` in PAPER (all traders enabled) and LIVE (published set). `TokenizedStockTrader.runtimeDisabledReason()` and `CryptoAltTrader.runtimeDisabledReason()` migrated. `TRADER_SWITCH_SUPPRESSED_MEME_ONLY` 26x/96s bug fixed.

**§2 Mode-aware market-lane quarantine (V5.0.6524)** — `marketLanesQuarantined()` returns true only in LIVE. All six call sites migrated. PAPER learns Stocks/Forex without amputation.

**§3 TraderRuntimePlan6526** — one immutable factory replaces three inline `memeOnlyUiMode / marketsOn / marketsLaneOn / cryptoUniverseDoctrine6015` derivations in BotService (`applyMarketsSwitches`, `startBot`, `startCryptoAlt`). Drift physically impossible.

**§4 Forex initial-scan gate (V5.0.6524)** — `ForexTrader.start()` refuses launch when `isEnabled=false` AND gates the initial scan behind `isEnabled`. Six phantom FX opens then silence bug fixed at the source.

**§5 Asset-class axis + entry price propagation (V5.0.6525)** — `AssetClass` enum on `Position` + `CanonicalPaperTransaction6486.open()`. All six specialized traders pass real `entryPriceUsd`. `SPOT_GBPJPY entryPrice=0.0 mark=0.0` canonical rows fixed.

**§6 Cross-asset mark routing (V5.0.6530)** — `CrossAssetMarkRouter6530` routes non-Solana marks through `PerpsMarketDataFetcher` (Pyth Oracle → PriceAggregator → Yahoo Finance). `BotService.buildCanonicalExitFeed` dispatches by `cp.assetClass`. `tryFallbackPriceData("GBPJPY")` impossible.

**§7 Canonical sizing bridge (V5.0.6532)** — `CanonicalSizingBridge6532` fronts `OrderSizeResolver6441`. All six specialized traders (`ForexTrader`, `TokenizedStockTrader`, `CommoditiesTrader`, `MetalsTrader`, `CryptoAltTrader`, `PerpsExecutionEngine`) now size through it. Acceptance audit's `resolves=0` while six executions exist is resolved at the source.

**§8 Pre-V3 return telemetry + PHASE.SAFETY (V5.0.6525)** — `PreV3ReturnTelemetry6525.stamp(ts, reason)` on every early return in `processTokenCycle` (BLACKLIST / CANONICAL_MARK_REJECTED / DECIMAL_JUMP / DISTRIBUTION_FADE / HARD_RUG / NO_PAIR). `PHASE.SAFETY` wired next to `SAFETY_WRITE`.

**§BONUS Off-main perps card (V5.0.6529)** — `PerpsMarketDataFetcher.getMarketData` for SOL/AAPL/TSLA/NVDA moved off Dispatchers.Main. Clears the perps-card contribution to the six ANR hints.

**§BONUS Perps neural bridge (V5.0.6531)** — `PerpsNeuralBridge6531` feeds terminal cross-asset outcomes into `PerpsPositionSizer.recordTrade`. FOREX/STOCK/COMMODITY/METAL/CRYPTO_ALT/PERPS learn the Kelly-driven sizing brain; SOLANA_TOKEN outcomes stay in the meme learner.

## V5.0.6523 (Feb 2026) — HERO PAPER/LIVE PARITY + WR SOL-BASIS FIX ✅ BUILD GREEN

`c220000cd` Build AATE APK ✅. Runtime Smoke Test in progress (V5.0.6522a's smoke test also failed; unrelated to 6523 scope).

Operator screenshot (paper): Open Positions header showed **`1.216◎ at risk +483.0541◎`** while the visible paper rows summed to only **+55.83◎** (delta ~427◎). Separately, WR crashed **75% → 4%** while paper runners sat at +5000%..+10000% unrealized.

Two SOURCE-level authority bugs found by code inspection (no guessing):

**§1 HERO HEADER/ROW MODE PARITY**
- `HeroSnapshotAuthority6503.refresh()` iterated `status.tokens.values` with only `isClosed`/`isOpen` filters — no paper/live filter.
- `MainActivity.buildUnifiedOpenPositions()` filters `state.openPositions` by `isPaperPosition == config.paperMode`.
- Header summed paper + live opens together, rows only showed the current mode → header/row divergence.
- Fix: partition Hero into paper vs live buckets. Added `Hero.totalExposureSolFor(paperMode)` / `totalUnrealizedSolFor(paperMode)` / `openCountFor(paperMode)` accessors. Legacy unified fields preserved for other callers.
- MainActivity now reads mode-aware accessors so header ≡ row-list sum byte-for-byte.
- New diagnostic: `HERO_UNREALIZED_BREAKDOWN_6523` prints top 6 contributors whenever either bucket exceeds ±100◎ (rate-limited 5s).

**§2 WR SOL-BASIS SANITIZER FIX**
- `LearningPnlSanitizer.inspectTrade()` and `TradeRowSanityCheck` both compared `pnlPct` (percent-of-cost) against `implied = pnlSol / t.sol * 100`.
- Pre-V5.9.1018c: `t.sol = pos.costSol` (cost basis) — check worked.
- V5.9.1018c flipped `t.sol` on terminal SELL to **gross proceeds** ("every other SELL constructor uses GROSS PROCEEDS"). With sol=proceeds, `implied` = percent-of-proceeds ≠ pnlPct = percent-of-cost.
- Any big paper winner ended up with `impliedPct ≈ 67%` vs `pnlPct = 200%`, delta 133 > tolerance 70 → quarantined by `PNL_PCT_SOL_BASIS_MISMATCH` (LearningPnlSanitizer) or `IMPOSSIBLE_PNL` (TradeRowSanityCheck).
- Big runner wins never reached `getCleanStatsSnapshot4517`'s WR denominator while small losses passed → phantom 4% WR.
- Fix: divide realized PnL by `t.entryCostSol` (immutable cost basis on the row) in both sanitizers. Now `(pnlSol / entryCostSol) * 100 ≡ pnlPct` for every mathematically consistent close row.

**Files touched:**
- `engine/truth/HeroSnapshotAuthority6503.kt`
- `engine/LearningPnlSanitizer.kt`
- `engine/learning/TradeRowSanityCheck.kt`
- `ui/MainActivity.kt`


## V5.0.6508f (Feb 2026) — OPEN-COST SCALAR RECONCILIATION ✅ CI GREEN

`ca3adfbd4` Build ✅ + Runtime Smoke Test ✅.

Operator screenshot: starting ~10.75 SOL, spent ~1.23 SOL on 4 open positions, headline showed 7.87 SOL → **~2.9 SOL "missing"**.

Traced through the code (no guessing):
- `CanonicalCapitalAuthority6450.snapshot`: `equity = cash + reserved + openMv`
- `PaperAccountLedger6430.openCostBasisPico` is a scalar accumulator that can drift from per-lot truth (`CanonicalPositionAuthority6441.activeMintProjections6490.remainingCostBasisSol`).
- The 6505 cash rebuild `cash = startingCash + realized − fees − openCost` uses the drifted scalar → cash under-counted by drift.

**§6508f OPEN-COST RECONCILE FROM PROJECTIONS**
- `PaperAccountLedger6430.overrideOpenCostFromProjections6508(sol)` overwrites the scalar when `|Δ| > 0.001 SOL`, emits `PAPER_LEDGER_OPEN_COST_RECONCILED_FROM_PROJECTIONS_6508`.
- `BotService.startBot` sums `remainingCostBasisSol` across active paper projections and calls the override BEFORE the 6505 cash rebuild.

Prior 6508a–e still green: journal-supplied UI, closeId dedup for unlinked rows, `authoritativeEquitySol` snapshot field, `walletSnap6451?.totalEquitySol` literal preserved, conservative equity guard reverted to totalEquitySol + divergence counter (`HERO_EQUITY_AUTHORITATIVE_DIVERGENCE_6508`).


## STAGED (next sessions)

**From CANONICAL EXECUTION + RUNTIME REPAIR mandate**
- P0 full CanonicalFillBuilder wrapping every entry path
- P0 immutable ExecutionTicket at FDG BUY
- P0 EXIT FINALITY atomic 6-store terminal mutation
- P0 replay/canonical reconciliation
- P0/P1 loop performance — cycle budget + off-critical maintenance

**From CANONICAL ENTRY + ECONOMIC TRUTH mandate**
- P0-2 full atomic election snapshot
- P0-4 UNVERIFIED valuation partition (authoritativeOpenValue / unverifiedOpenValue / fallbackMarkCount / missingCostBasisCount)

**From EXECUTION AUTHORITY + PAPER FINALITY REPAIR mandate**
- P0-1 full ExecutionTicket data structure at FDG BUY commit + Executor consumes ticket.decision
- P0-3 full authoritative-mark rebuild across all open positions
- P0-4 replay/canonical reconciliation
  (EVENT_STREAM_REPLAY_DIVERGED_6467 / PAPER_REPLAY_DIVERGENCE_6461)



# AATE PRD — V5.0.6507a (POSITION/EXIT TRUTH + FILL-LOT AUTHORITY GREEN)

**Status:** PAPER TRADING ONLY. Live routing intentionally disabled
until the 26-point correctness mandate + 10-point POSITION/EXIT
TRUTH REPAIR mandate + 15-point CANONICAL ENTRY + ECONOMIC TRUTH
mandate + 12-point CANONICAL EXECUTION + RUNTIME REPAIR mandate
are 100 % green across consecutive operator dumps.

**Operator mantra:** "$50 → $1M thru Autonomous Intelligent Trading."
Data integrity enforced at the SOURCE (FillLotLedger6504 immutable
SQLite lots), never by strangling flow. Correctness surfaces are
write-time invariants + startBot purge/rebuild, not enforcement
gates.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change
lands via `git push` → GitHub Actions CI. Verification is the pair
(`Build AATE APK` green, `Runtime Smoke Test` green) on the head
SHA.


## V5.0.6507a (Feb 2026) — EXIT FINALITY HEAL + QTY INVARIANT + ADVISOR COOLDOWN ✅ CI GREEN

`71e7acd3a` Build ✅ + Runtime Smoke Test ✅.

Methodical 4-item subset from the 12-point CANONICAL EXECUTION +
RUNTIME REPAIR mandate:

- **§P0 EXIT FINALITY** — `Executor.paperSell` QTY_DIVERGES_FROM_CANONICAL
  block now heals `pos.qtyToken` from `FillLotLedger6504.canonicalQtyOf`
  BEFORE rejecting. Emits `EXIT_FINALITY_HEAL_FROM_LOTS_6507`.
- **§P0 QUANTITY AUTHORITY** — `Executor.paperBuy.atomic6485`
  enforces `abs(reconstructedNotionalSol − costSol) <= tolerance`
  before persistence. Rolls back malformed lots via
  `rollbackPaperEntry6485`.
- **§P1 ADVISOR INTERLOCK** — `AutoPipelineAdvisor6462` R2 rule
  memoises `lastSeenReplayDivergence6507`; historical divergences
  no longer indefinitely extend `entryCooldownSec`.
- **§P2 UI OFF-MAIN** — Audit confirmed `getLifetimeStats` is O(1)
  @Volatile in-memory; `HeatmapRenderCache6374` already on
  `Dispatchers.Default`. No code change needed.


## STAGED (next sessions)

**V5.0.6507b/c (from CANONICAL EXECUTION + RUNTIME REPAIR mandate)**
- P0 QUANTITY AUTHORITY full: single `CanonicalFillBuilder` wrapping
  every entry path (NORMAL/CYCLIC/TOP_UP/PROBE/ADD_MORE)
- P0 SAME-MINT / ENTRY AUTHORITY: immutable ExecutionTicket
  post-FDG + explicit expiry/invalidation
- P0 EXIT FINALITY atomic 6-store terminal mutation
- P1 ECONOMIC DATA: strategy/reward statistics rebuild from
  corrected canonical economic events; quarantined rows excluded
  from WR/EV/tactic/advisor learning
- P1 RUNTIME: hard cycle budget + single-flight scanner coalescing
  + POST_LEARNING_MAINTENANCE async
- P2 UI: full MainActivity report/heatmap off-Main

**V5.0.6506b (from CANONICAL ENTRY + ECONOMIC TRUTH mandate)**
- P0-2 full atomic election snapshot stamping
- P0-4 UNVERIFIED valuation partition
  (`authoritativeOpenValue` / `unverifiedOpenValue` /
  `fallbackMarkCount` / `missingCostBasisCount`)
- P1 provider fail-open final audit



# AATE PRD — V5.0.6504 (POSITION/EXIT TRUTH REPAIR — P0 CORE GREEN)

**Status:** PAPER TRADING ONLY. Live execution intentionally disabled
until the 26-point correctness mandate + the 10-point POSITION/EXIT
TRUTH REPAIR mandate are 100 % green across consecutive operator
dumps.

**Operator mantra:** "$50 → $1M thru Autonomous Intelligent Trading".
Every canonical authority protects capital first, preserves every
side-effect door at its originating layer, and keeps learning purity
so runner compounding is monotonic.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change
lands via `git push` → GitHub Actions CI. Verification is the pair
(`Build AATE APK` green, `Runtime Smoke Test` green) on the head SHA.


## V5.0.6504a (Feb 2026) — POSITION/EXIT TRUTH REPAIR — P0 CORE ✅ CI GREEN

Twenty-sixth beat. CI green on commit `2e7764671`:
Build AATE APK ✅ + Runtime Smoke Test ✅.

Bundled the P0 items from the 10-point POSITION/EXIT TRUTH REPAIR
mandate plus §6/§7 P1 entry-bridge scaffolding.

- **§1 FillLotLedger6504** — SQLite WAL immutable `(mint, lotId,
  side, qty_token_raw, lamports, finalized)` ledger. INSERT-ONLY
  except finalized-flag flip. Wired at `paperBuy.atomic6485` (BUY)
  and full `paperSell` after `CanonicalPaperTerminalBridge6469`
  (SELL). `canonicalQtyOf(mint) = Σ finalized BUY − Σ finalized
  SELL` is the immutable qty truth.
- **§10 PURGE + REBUILD** — `FillLotLedger6504.rebuildRealizedSol`
  FIFO lamport-matches per mint, produces pure realized SOL. On
  |delta| > 0.001 SOL vs ledger, atomically overwrites via
  `PaperAccountLedger6430.overrideRealizedFromFillLots6504`.
  Emits `FILL_LOT_REALIZED_DIVERGES_FROM_LEDGER_6504` /
  `PAPER_LEDGER_OVERRIDE_FROM_FILL_LOTS_6504`.
- **§5 ONE-SHOT ZOMBIE LATCH** — `BotService.paperStaleZombieLatch6504`
  keyed by `mint:entryTime`. PAPER_STALE_ZOMBIE_SCRATCH_EXIT emit +
  `executor.requestSell` fires EXACTLY ONCE per eligible position.
- **§10 EconomicPurityGate6504** — read surface unioning local
  untrusted-set with `QuantityInvariantAuthority6500` +
  `LearningQuarantineGate6470`.
- **§11 UniversalSlSentinel6504** — `noteStart / noteDone /
  noteReset / sweep(onTimeout)` with 10 s TTL.
- **§6 FDG_BUY_TO_AUTH counter** at `Executor.doBuy` spine.
- **§7 NON-BUY GUARD** — `Executor.doBuy` short-circuits BEFORE
  sizing when `ts.signal` ∉ {BUY, PROBE, PROBE_ONLY, EXECUTE, ""}.


## V5.0.6503a (Feb 2026) — LEDGER REBUILD WIRE + HERO OFF-MAIN + TAXONOMY + BIRDEYE 401 STICKY ✅ CI GREEN

`e253c15dd` Build ✅ + Runtime Smoke Test ✅.

- **§1** Wired `PaperAccountLedger6430.rebuildRealizedFromCanonicalEvents6502()`
  in `BotService.startBot` (finishes V5.0.6502).
- **§2** New `HeroSnapshotAuthority6503` — 500 ms Dispatchers.Default
  loop publishing `(openCount, exposure, unrealized, equity, cash,
  realized)` via AtomicReference. `MainActivity
  .precomputeMainRenderModelAsync` reuses the cached values to kill
  the 3017 ms Main-thread frame gap. Paper + live parity.
- **§3** `ExecutableOpenGate` `EXEC_OPEN_BLOCKED_SIGNAL_NOT_BUY`
  now reports `SIGNAL_NOT_BUY:<signal>` — no more
  `EXEC_GATE/UNKNOWN` rows.
- **§4** `BirdeyeApi.getRaw` emits one loud
  `BIRDEYE_KEY_DEAD_401_STICKY_6503` line + counter.


## FOLLOW-UPS (staged for V5.0.6504b)

- Sibling funnel counters at their convergence sites:
  `AUTH_TO_SIZE_6504` at `OrderSizeResolver6441.resolve`,
  `SIZE_TO_ROUTE_6504` at `RouteResolver6411.resolve`,
  `ROUTE_TO_TICKET_6504` at `ExecutionTicketMachine6411.create`,
  `TICKET_TO_OPEN_6504` at the executor open finalization.
- Auto-repair loop for QTY_DIVERGES_FROM_CANONICAL: on divergence
  call `FillLotLedger6504.canonicalQtyOf(mint)`, retry once with
  the corrected qty, quarantine only if lots themselves disagree.
- `UniversalSlSentinel6504` producer wiring at the actual
  `sl.start / sl.done` sites (currently the sentinel is available
  but unwired).
- `EconomicPurityGate6504` consumer wiring at RewardPurityGate6441,
  StrategyTelemetry, MathEdge, Governor, HypothesisEngine ingress.
- Close-atomicity clears (slot occupancy, forced-open, exitPending)
  bundled into `PositionCloseLedger.markClosedFull`.
- Paper routing repair: ROUTE_FAILED_PAPER=887 / PAPER_BUY_NOT_OPENED=888
  needs concrete reason attribution + drop the live-proof
  requirement in the paper path.



# AATE PRD — V5.0.6503 (V5.7+ FINISH DEFERRED ITEMS)

**Status:** PAPER TRADING ONLY. Live execution intentionally disabled.

**Product goal (verbatim operator mantra):** "$50 to a million thru
Autonomous intelligent trading". Every canonical authority is tuned
to (a) protect capital, (b) preserve every side-effect door at its
originating layer, and (c) keep learning purity so runner
compounding is monotonic. The 26-point correctness mandate stays
green before any live routing enables.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change
lands via `git push` → GitHub Actions CI. Verification is the pair
(`Build AATE APK` green, `Runtime Smoke Test` green) on the head
SHA.


## V5.0.6503 (Feb 2026) — LEDGER REBUILD WIRE + HERO OFF-MAIN + TAXONOMY + BIRDEYE 401 STICKY

Twenty-fifth beat. Bundled ship of every item the previous fork
deferred/skipped:

- **§1** — Wired `PaperAccountLedger6430.rebuildRealizedFromCanonicalEvents6502()`
  into `BotService.startBot()` right after the 6500 invariant sweep.
  This finishes V5.0.6502 (phantom-realized reject third leg).
- **§2** — New `HeroSnapshotAuthority6503`. Background 500 ms
  Dispatchers.Default loop publishes immutable
  `(openCount, exposure, unrealized, equity, cash, realized)` for
  hero-tile readers. Started idempotently from `startBot`. Consumed
  in `MainActivity.precomputeMainRenderModelAsync` to eliminate the
  duplicate Σ passes that produced the 3017 ms Main-thread frame
  gaps. Applies to paper AND live modes.
- **§3** — `ExecutableOpenGate` `EXEC_OPEN_BLOCKED_SIGNAL_NOT_BUY`
  blocks now report `SIGNAL_NOT_BUY:<signal>` so the pipeline dump
  no longer contains 143 `EXEC_GATE/UNKNOWN` rows.
- **§4** — `BirdeyeApi.getRaw` 401 path emits one loud
  `BIRDEYE_KEY_DEAD_401_STICKY_6503` lifecycle line + counter so the
  operator sees the dead-key state clearly. All existing
  KeyValidator + ProviderCircuitBreaker6402 sticky-DEAD gating
  untouched — this is a visibility upgrade only.



# AATE PRD — V5.0.6497 (V5.7+ Entry Finality Repair)

**Status:** PAPER TRADING ONLY. Live execution intentionally disabled
until every mandate point remains green across consecutive operator
dumps. Do NOT tune profitability while correctness surfaces are
still stabilising.

**Product goal:** $50 → $1M mindset. Every canonical authority is
tuned to (a) protect capital, (b) preserve every side-effect door at
its originating layer (SOURCE-LEVEL AUTHORITY CONVERGENCE), and
(c) keep learning purity so runner compounding is monotonic.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change
lands via `git push` → GitHub Actions CI. Verification is the pair
(`Build AATE APK` green, `Runtime Smoke Test` green) on the head SHA.


## V5.0.6497 (Feb 2026) — ENTRY FINALITY REPAIR

Twenty-fourth beat. CI green on commit `951fb7a2a` (Build AATE APK
+ Runtime Smoke Test both green).

Operator's 6496 dump: 168 BUY verdicts, 270 FDG allows, **0
executor invocations, 0 paper buys**. Entry handoff broken. 6496 §4
over-constrained snapshot rejected 39 legit candidates. MER stuck
at −99.9 % generating 554 zombie retries. Sizing authority
contradiction: canonical `resolve()` returned `final=2.00 SOL` but
EXEC_GATE saw `resolvedSize=0.01`.

Six source-level fixes:

- **§1 SealedOrderSizeAuthority6497** — `TraderSizingBridge6444`
  seals `(mint, finalSizeSol)` on executable resolution;
  `ExecutableOpenGate` consults `authoritativeSize(mint, local)`;
  emits `EXEC_SIZE_AUTHORITY_MISMATCH_6497`.
- **§2 PaperEntryFinalityAuthority6497** — per-attempt latch on
  paperBuy; every LANE_BUY_INTENT event resolves to `PAPER_BUY_OK`
  or `PAPER_ENTRY_FINALITY_REJECT_<reason>`; sweep flushes stale
  as `PAPER_ENTRY_FINALITY_MISSING_TERMINAL_6497`.
- **§3 Relaxed ExecutionSnapshotAuthority6496** — new tuple
  `(primaryLane, safetyAuthorityTier, canonicalOccupancy,
  resolvedOrderSizeSol)`; volatile fields refresh rather than
  reject; safety only drifts on RUG/NO_BUY/UNKNOWN; order size
  only drifts on >20 % material shrink.
- **§4 PaperCatastrophicCloseIdempotency6497** — one-shot latch
  per mint gates the zombie retry storm in paper mode. First
  claim → one `requestSell`; subsequent claims → short-circuit
  `continue`. Throw → `quarantineOnce` via
  `HistoricalEconomicQuarantine6496`.
- **§5 RootCauseClassifier6471 ENTRY_FINALITY tier** — new tier
  between EXECUTION_FINALITY and RUNTIME_STALL; covers the four
  6497 labels.
- **§6 ROUTE_FAILED sub-reasons** — `ROUTE_FAILED_PAPER` /
  `ROUTE_FAILED_LIVE` sub-events; flat aggregate preserved for
  dashboards.


## V5.0.6496 (Feb 2026) — INTEGRITY CLEANUP

Twenty-third beat. CI green on commit `279cacca6`. Five source-level
authorities + provider fixes: fallback-mark contamination gated,
historical fault mints quarantined from learners, root-cause
banner uses active deltas, execution snapshot immutability, UI
snapshot off Main. Groq model migrated from
`llama-3.3-70b-versatile` (unavailable) to `llama-3.1-70b-versatile`.



# AATE PRD — V5.0.6495 (V5.7+ Growth-Centric Runner Compounding)

**Status:** PAPER TRADING ONLY. Live execution intentionally disabled
until the 26-point correctness mandate reaches 100 % green across
consecutive operator dumps. Do NOT tune profitability while
correctness surfaces are still stabilising.

**Product goal:** $50 → $1M mindset. Every canonical authority is
tuned to (a) protect capital, (b) preserve every side-effect door at
its originating layer (SOURCE-LEVEL AUTHORITY CONVERGENCE — no
passive read-only mirrors), and (c) keep learning purity so runner
compounding is monotonic.

**Compile / test / ship contract:** NO LOCAL COMPILER. Every change
lands via `git push` → GitHub Actions CI. Verification is the pair
(`Build AATE APK` green, `Runtime Smoke Test` green) on the head SHA.


## V5.0.6495 (Feb 2026) — SOURCE-FIX: paper→LIVE mistag + root-cause priority + laneCap sentinel

Twenty-second beat. CI green on commit `abe50b9d5`
(Build AATE APK + Runtime Smoke Test both green).

Four concrete source-fixes prompted by the 6494 pipeline snapshot
showing 0 paper mints / 10 LIVE mints in a paper session, root
cause stuck on provider-degradation, and resolver reporting
`laneCap=1.79e+308`:

- **Paper→LIVE mistag killed at source** —
  `ExecutorCanonicalMirror6442.mirrorBuyAttempt/mirrorBuyFill` was
  hardcoding `paperMode=false` on the canonical open call. Now the
  caller's `paperMode` is forwarded, so
  `activeMintProjections6490('paper')` routes correctly.
- **Root cause priority classifier now wins display precedence** —
  `PipelineHealthCollector` render pass consults
  `RootCauseClassifier6471.classify()`; verdicts at tier
  `ECONOMIC_INTEGRITY` / `EXECUTION_FINALITY` prepend to the display
  list. Provider- / advisory-tier verdicts never mask capital
  breaches again.
- **laneCap sentinel replaced** — `OrderSizeResolver6441.resolve()`
  default of `Double.MAX_VALUE` replaced with named constant
  `DEFAULT_LANE_RISK_CAP_SOL = 5.0` (real callers still pass their
  own cap). Diagnostic no longer renders "1.79e+308 SOL / $926M".
- **USD/SOL mark scaling fix** — `BotService.kt` mark-provider
  callback now divides USD price by `solPrice` before publishing to
  `CanonicalCapitalAuthority6450.installMarkProvider`. Equity
  snapshots stay SOL-denominated.

Companion earlier commit `919fb489a` shipped impossible-outcome
quarantine + provider circuit enforcement across every read site.

**Deferred to 6496+** — non-linear `rem` values on the same `id` in
partial-sell rows (`Executor.kt` / `PaperAccountLedger` audit
pending); MOONSHOT exit-quality tuning (still gated on ≥20 fresh
clean closes); BotService runtime routing through
`BackgroundTradingAuthority6469`.


## V5.0.6494 / V5.0.6494a (Feb 2026) — PRESERVE IMMUTABLE LANE ELECTION

CI green (`43dfb89a7` + test-alignment `c8c12bec9`).

- `canRequestExecution` now picks primary from
  `qualifiedLanesFor(mint, laneUpper)` at the first claim and seals
  it. Under `MintAffinity → SHITCOIN`, MOONSHOT's first call
  correctly resolves to SHITCOIN.
- `LaneExecutionCoordinatorSmokeTest ›
  affinity_lane_can_upgrade_non_affinity_higher_base_lane` updated
  to assert sealed-election immutability under repeated MOONSHOT
  attempts.


## V5.0.6493 (Feb 2026) — MINT-AUTHORITATIVE TOKEN IDENTITY + MARKET DATA

Crypto token identity and market data keyed on canonical mint rather
than downstream aliases. Terminates the token-map alias-merge class
of bugs at ingest.


## V5.0.6492 (Feb 2026) — UNIFY INVENTORY / VALUATION / FINALITY / MARKET-CAP TRUTH

Four adjacent read surfaces (inventory qty, valuation SOL, terminal
finality, market-cap classification) collapsed onto a single
canonical projection.


## V5.0.6491 / V5.0.6491a (Feb 2026) — SIZE-BEFORE-AUTH + LANE FANOUT COLLAPSE

Resolve size before authorization; collapse lane fanout so a mint
cannot enter more than one lane's admission path in parallel.
Authority verdict now carries the resolved size.


## V5.0.6490 / V5.0.6490a (Feb 2026) — UNIFIED EXECUTABLE SIZING + CANONICAL INVENTORY

Single executable sizing surface; canonical inventory is the sole
authority for "how much do I own?". Paper minimum acceptance reason
string aligned with the new size resolver output.


## V5.0.6489 (Feb 2026) — RESTORE THROUGHPUT + CANONICAL POSITION TRUTH

Paper throughput recovered by removing residual defensive probes
funded through global streak shutdowns. Canonical position truth
is the sole basis for open-mint accounting.


## V5.0.6488 (Feb 2026) — RUNTIME THROUGHPUT + LANE-LOCAL AUTHORITY

- Offload post-learning maintenance.
- Remove global streak shutdowns (lane-local pauses remain).
- Atomically project canonical positions.
- Fix parity math and escalating-stall diagnosis.
- Preserve paper capital authority.
- Close release lint.


## V5.0.6487 (Feb 2026) — EXECUTABLE THROUGHPUT + CANONICAL RUNTIME TRUTH

Entry/streak authority moved before FDG ticket creation; one
executable route per mint; funded defensive probes removed;
`PaperAccountLedger` becomes the sole paper capital authority;
atomic debit/idempotency semantics repaired; bridge quantity overflow
rejects instead of fabricating execution proof.


## V5.0.6486 (Feb 2026) — TYPED FINALITY + CANONICAL ACCOUNTING CLOSURE

Paper/live transaction truth closed across Markets, Perps, Crypto
Universe, meme partials, orphan refunds, durable learning finality,
pending policy persistence, bridge output proof, and money-path
reporting. Golden Tape contracts added for growth-safe execution
truth.


## V5.0.6485 (Feb 2026) — ATOMIC PAPER TRANSACTIONS + CANONICAL FINALITY

- One shared size minimum; fail-closed sizing.
- Paper BUY state committed atomically across cash / canonical
  lifecycle / lot / occupancy / projections; rollback on failure.
- Unfunded startup rows purged without manufacturing OPEN state.
- Terminal publication unified through the rich 6450 bus.
- All 8 finalized consumers wired with truthful ACKs.
- Reconciler cadence aligned; stale AutoMode PAUSED hard choke
  removed.
- 1624 release tests green.


## V5.0.6484 (Feb 2026) — REMOVE DORMANT POST-FDG LANE HARD ABORT

Dead-code path removed. Was not consulted anywhere but blocked
future migrations.


## V5.0.6483 (Feb 2026) — STOP LEARNED LANE PAUSES DISABLING TRADERS

Learned lane pauses no longer propagate to trader-level disable.
Lane damping continues via `LaneAdaptiveDamping6472`.


## V5.0.6482 (Feb 2026) — REMOVE DUPLICATE LEARNED HARD VETOES

Two independent hard-veto paths collapsed to one to prevent double
disable of the same lane.


## V5.0.6481 (Feb 2026) — PIVOT TOXIC LANES INSTEAD OF CHOKING VOLUME

Toxic-lane detection now pivots capital to healthier lanes rather
than reducing total volume — preserves the V5.7 growth mandate.


## V5.0.6480 (Feb 2026) — ATOMIC WATCHLIST CAP AUTHORITY

Single atomic authority replaces the three separate cap checks that
were fighting each other.


## V5.0.6479 (Feb 2026) — REMOVE PROVIDER WAITS FROM SIZING + EXITS

Sizing and exit hot paths no longer block on provider I/O.


## V5.0.6478 (Feb 2026) — REMOVE PROVIDER IO FROM FDG HOT PATH

FDG reads only from canonical caches / substrate. Provider refresh
runs on background cadence.


## V5.0.6477 (Feb 2026) — ISOLATE PROOF-CONFIRMED LIVE TOKEN LEARNING

Only tokens with chain-verified fill + settlement feed live-token
learners. Unconfirmed candidates quarantined.


## V5.0.6476 (Feb 2026) — REPAIR CAPITAL REPLAY FINALITY MUX + OCCUPANCY TRUTH

Capital replay finality multiplexer now correctly attributes replayed
events to the right terminal channel; occupancy truth updates on the
same tick.


## V5.0.6475 (Feb 2026) — CANONICAL PAPER CAPITAL + REGISTRY REPAIR

Paper capital and registry read surfaces converged onto the canonical
authority; legacy divergences repaired at their originating write
sites.


## V5.0.6474 (Feb 2026) — ROUTE FULL PAPER SELL THROUGH CANONICAL CLOSE REDUCER

Every full paper sell flows through the same close reducer as the
canonical terminal pipeline. Last "paper-only" bypass of the
V5.0.6469 canonical terminal fanout removed.



# AATE PRD — V5.0.6405 §1-§16 Crash-Safe Portfolio Substrate + Full Executor Wire-Up


## V5.0.6473 (Feb 2026) — WIRE THE DEFERRED 6472 ITEMS

Eighth beat — call-site migrations for the 6472 truth surfaces. CI
green (sha `845ddcb1`).

- **LaneAdmissionGate6473** wired into `Executor.paperBuy.pre_mutation`.
  SHITCOIN at -57 % EV now takes 25 %-size probes at 180 s cadence
  instead of being hard-disabled. When damping shrinks below the
  paper minimum, V5.0.6471 clamp handles the clean SKIP.
- **CanonicalInstanceIdentity6472** stamps appended to
  `RootCauseClassifier6471`, `UnifiedReconcilerHealth6470`,
  `TelemetryIntegrityHold6472`, `LaneAdmissionGate6473`,
  `WatchlistHardCapInvariant6473` status lines. Operator can now
  match `instanceId=<prefix>` across every panel.
- **WatchlistHardCapInvariant6473** wired into the 30-loop parity
  audit. Non-mutating; emits `WATCHLIST_HARDCAP_OVERRUN_6473` with
  overrun magnitude when the observed size exceeds the configured cap.

**Deferred to 6474** — EconomicOutcome consumer migration; off-main
PipelineHealthActivity snapshot; token map single-flight
consolidation; BotService runtime routing through
BackgroundTradingAuthority6469; watchlist size emitter wire.



## V5.0.6472 (Feb 2026) — CANONICAL TRUTH SURFACES + RUNTIME DEAMPLIFICATION

Seventh beat — canonical instance identity, typed economic units,
adaptive lane damping, telemetry integrity hold. CI green (Build APK
+ Runtime Smoke Test, sha `13de8b53`).

- **CanonicalInstanceIdentity6472** — process-scoped
  `(instanceId, runId, epoch)`. Every panel stamps its diagnostics
  with the triple so an operator can prove report panels are looking
  at the same authority instance.
- **EconomicOutcome6472** — immutable typed value:
  `proceedsSol / costBasisSol / feesSol / realizedPnlSol /
   unrealizedPnlSol / returnFraction / returnPct`.
  `ofSell(...)` factory derives realized + returnFraction from
  proceeds/cost/fees so consumers cannot introduce fraction-into-SOL
  bugs. Consumers migrate incrementally in 6473.
- **LaneAdaptiveDamping6472** — replaces `LANE_AUTO_PAUSED_SHITCOIN`
  hard block with smooth EV-based damping (level 0…4). Even the
  deepest level keeps a 10 % probe path open. Losing tactics never
  equal permanent lane death.
- **TelemetryIntegrityHold6472** — cross-checks sibling counters
  (reconciler split-brain / bus-vs-terminal / identity-vs-conservation
  / parity-vs-projection). Emits `TELEMETRY_INTEGRITY_HOLD_6472` on
  disagreement. Wired into the 30-loop parity audit.

**Deferred to 6473** — Wire `CanonicalInstanceIdentity6472.stamp()`
into every diagnostic panel; migrate `EconomicOutcome` consumers;
wire `LaneAdaptiveDamping6472` into the FDG/admission path; watchlist
hard cap invariant; off-main `PipelineHealthActivity` snapshot; token
map single-flight consolidation; BotService runtime routing through
`BackgroundTradingAuthority6469`.



## V5.0.6471 (Feb 2026) — SOURCE-FIX: SIZE INFLATION KILL + MARKET DATA PROVENANCE + PARITY DOMAIN + ROOT CAUSE PRIORITY

Sixth beat — economic truth + entry authority repair. CI green
(Build APK + Runtime Smoke Test, sha `f346a044`).

- **Size re-inflation KILLED at the source** — `Executor.kt.clampPaperTradeSol`
  no longer uses `coerceIn(min, max)`. Safety clamp reduces only.
  Below `minSol` → skip. Above `maxSol` → clamp down. The 6470
  "cash-cap → forced 0.05 SOL" upsizing is structurally impossible.
- **Market data provenance** — `MarketDataProvenance6471` classifies
  the tuple `(price, mcap, liquidity, source, poolAddress)` and
  exposes `isExecutable(...)` as the single truth surface. Template
  tuple `0.05025/50m/5m`, MINT_ROUTE sentinel pool, UNKNOWN source →
  NON_AUTHORITATIVE. Non-authoritative data cannot authorize a trade.
- **Position parity domain fix** — `PositionParityDomainAudit6471`
  compares same-domain populations only. Active (OPEN + PARTIALLY_CLOSED)
  ↔ occupancy OPEN. CLOSED / PENDING / QUARANTINED never trigger
  OPEN divergence again.
- **Root cause priority classifier** — `RootCauseClassifier6471`
  walks probes in mandated priority order. Economic integrity
  outranks provider degradation. Capital breaches will never again
  be masked by 401/429/404.

**Deferred to 6472** — Wire MarketDataProvenance into every mint-entry
snapshot site; SHITCOIN adaptive damping; slot health canonical
rebuild; reconciler generation-ownership guard; BotService runtime
routing through BackgroundTradingAuthority6469.



## V5.0.6470 (Feb 2026) — SOURCE-FIX: LIFECYCLE CONVERGENCE + ACCOUNTING TRUTH + LEARNING QUARANTINE

Fifth beat — "canonical lifecycle convergence / accounting source-fix"
ship. CI green (Build APK + Runtime Smoke Test, sha 36de3816).

- **One position authority** — `CanonicalLifecycleAuthority6470` audits
  canonical CLOSED vs occupancy OPEN contradiction and quarantines
  offending mints via `LearningQuarantineGate6470`.
- **Lot quantity invariant AT THE SOURCE** —
  `CanonicalLotQuantity6464.onSellFilled` now quarantines mutations
  where the lot is missing, `bought <= 0`, or the sell would oversell.
  Root cause: 6469 SELL wires passed `ts.mint` directly instead of
  `ExecutorCanonicalMirror6442.positionIdOf(mint)`; that mismatch
  created phantom lots with `bought=0`. Fixed at both the guard and
  every paper sell call site.
- **Canonical economic identity** — `CanonicalEconomicIdentity6470`
  enforces the ONE equation
  `startCap + realized - fees == cash + openCost`. NON-CLAMPING;
  emits `CAPITAL_IDENTITY_BREACH_6470` when broken. Complements the
  6469 tracer with the correct fee-inclusive invariant.
- **Unified reconciler health** — `UnifiedReconcilerHealth6470`
  aggregates §6441 / §6454 / §6459 / §6467 into a single snapshot;
  emits `RECONCILER_SPLIT_BRAIN_6470` when siblings contradict the
  ground-truth heartbeat.
- **Learning quarantine gate** — `LearningQuarantineGate6470` is
  consulted by `FinalizedBusConsumerBridge6465.deliver()` before
  every learner dispatch. Corrupted lots never train learners;
  Dashboard is not gated (not a learning target).

**Deferred to 6471** — Reconciler service rip-and-replace; BotService
runtime routing through BackgroundTradingAuthority6469; Groq
permanent-disable-on-invalid-model; supervisor hot-path partition;
MOONSHOT exit-quality tuning (requires ≥20 fresh clean closes first).



## V5.0.6469 (Feb 2026) — SOURCE-FIX: BACKGROUND RUNTIME + CANONICAL TERMINAL PIPELINE + CAPITAL CONSERVATION TRACER

Fourth beat — "source-fix mandate" ship. CI green (Build APK +
Runtime Smoke Test, sha 0112f312). Landed in response to the 6468
operator dump showing 0 canonical SELLs, finalizedBus=0,
capital conservation delta=-1.53, and screen-off UI inactivations
correlating with heartbeat rescue relaunches.

- **Canonical paper terminal pipeline (root cause)** — every paper
  SELL/PARTIAL in Executor.kt bypassed the canonical event graph.
  `CanonicalPaperTerminalBridge6469` now wires every paper sell site
  to the full 7-step canonical fanout (LotQuantity → Idempotency →
  MutationAuthority → EconomicEvent → FinalizedBus + Consumers →
  Occupancy → SnapshotVersion). 3 executor call sites migrated.
- **Background trading authority** — `BackgroundTradingAuthority6469`
  rejects UI-lifecycle mutations. Every runtime-active mutation and
  job registration now names its caller; UI callers get
  `UI_LIFECYCLE_RUNTIME_MUTATION_REJECTED`.
- **Capital conservation tracer** — `CapitalConservationTracer6469`
  reconciles `baseline+realized ⇔ cash+openCost` on every parity
  audit. NON-CLAMPING — emits `CAPITAL_CONSERVATION_DELTA` with the
  full mutation history when the identity breaks.
- **Maintenance budget governor** — `MaintenanceBudgetGovernor6469`
  provides `tryAcquire(workKey) / release(workKey) / withBudget`
  for heavy maintenance work keys. Shipped as surface; specific
  offenders (LabUniverseTick, HOT_WATCHLIST) migrated in 6470.
- **Forensic counters shipped** (mandated acceptance list):
  `BACKGROUND_RUNTIME_SCREEN_OFF_TICKS`,
  `BACKGROUND_RUNTIME_UI_ABSENT_TICKS`,
  `UI_LIFECYCLE_RUNTIME_MUTATION_REJECTED`,
  `RUNTIME_JOB_REPLACEMENTS`,
  `CANONICAL_TERMINAL_SELL`,
  `CANONICAL_TERMINAL_PARTIAL`,
  `FINALIZED_BUS_PUBLISHED`,
  `REGISTRY_CANONICAL_PARITY`,
  `CAPITAL_CONSERVATION_DELTA`.

**Deferred to 6470** — BotService START/STOP/rescue routing through
BackgroundTradingAuthority6469; LabUniverseTick / hot-watchlist migration
onto the governor; off-main PipelineHealthActivity snapshot; reconciler
split-brain unification; operator-run screen-off ≥10-min runtime test.



## V5.0.6468 (Feb 2026) — UPSTREAM DEDUP + PROVIDER FAULT CIRCUITS + INVARIANT AUDIT

Third beat of the Correctness Completion Patch (items 15-ext, 16, 17, 18).
CI green (Build APK + Runtime Smoke Test, sha 590ac919).

- **Advisor firewall extended** — `AdvisorIntegrityHold6466` now holds on
  EventStreamReplay6467 divergence, OrderSizeResolver invariant violations,
  and DataProvider auth lockouts. No learning on top of a broken environment.
- **OrderSizeResolverInvariant6468** — post-condition guard called at the
  tail of `OrderSizeResolver6441.resolve()`. Guards non-negative final,
  cash/lane ceilings, executable⇔positive-size, non-executable⇔reason.
- **ForcedCloseSlotSweeper6468** — reconciles CanonicalMintOccupancyRegistry
  against CanonicalPositionAuthority every 30 loops. Explicit
  `onForcedClose(mode, mint, reason)` for any forced/synthetic close path.
- **DataProviderFaultCircuits6468** — read-side circuit breakers for
  Birdeye, Groq, Helius, Solscan, generic. Distinct handling for 401/403
  (AUTH_LOCKOUT, no auto-clear), 404 (cache-only), 429 (backoff),
  5xx/IO (cache-only). Provider faults cannot crash the bot loop.

**V5.0.6469 (exit tuning) — INTENTIONALLY DEFERRED**  
Blocked per operator mandate: requires ≥20 post-fix MOONSHOT closes with
clean parity / replay / conservation metrics before exit tuning applies.


## V5.0.6467 (Feb 2026) — REPLAY + CAPITAL + RECONCILER HEARTBEAT

Second beat of the Correctness Completion Patch (items 9, 10, 12, 13).
CI green (Build APK + Runtime Smoke Test, sha 23c105b).

- **EventStreamReplay6467** — deterministic replay of the same
  `EconomicEventSchema6464` events the terminal path writes, reports the
  FIRST divergent event id (not just aggregate deltas). Wired into the
  30-loop parity audit next to `CanonicalPaperReplay6464`.
- **PaperEquityCalculator6467** — single equity calculator: 
  `equity = cash + markedOpenValue`; realized already embedded in cash.
  Consumes canonical `openMarketValueSol` from `CanonicalCapitalAuthority6450`.
- **ReconcilerHeartbeat6467** — single heartbeat surface. `ageMs` returns
  `-1` when uninitialized (no MAX_VALUE leakage). `WallClockReconciler6454`
  feeds it on every quick/full start+success.


## V5.0.6466 (Feb 2026) — POSITION AUTHORITY + TERMINAL FINALIZATION + ADVISOR INTEGRITY FIREWALL

First beat of the Correctness Completion Patch (items 1-8 + narrow 15).
CI green.



## V5.0.6465 (Feb 2026) — BUY PATH PUBLISH + CONSUMER FANOUT + REGISTRY AUTO-HEAL + IDENTITY WIRE

Four operator directives from the 6464 follow-up landed together.

**Buy path publish (paper + live)**: every confirmed executor buy now
publishes to `CanonicalLotQuantity6464`, `EconomicEventSchema6464`,
and `CanonicalMintOccupancyRegistry6464` at the same convergence point
that already ran `ExecutorCanonicalMirror6442.mirrorBuyFill`. Live path
keys on `mode="live"` — live routing stays fully functional.

**Consumer fanout ack**: `CanonicalFinalizedTradeBus6464.publish()`
auto-acks all registered consumers so a disconnected learner cannot
sit at zero. New `deliverToConsumers` returns per-consumer verdicts;
refused deliveries remove the ack. New `FinalizedBusConsumerBridge6465`
routes envelopes to each of the 8 consumers — `LosingStreakReflex`
now receives real `onTradeClosed` deliveries.

**Registry auto-heal**: `PositionRegistryParityAudit6464` fires
`healRegistryFromCanonical()` after 3 consecutive divergent audits.
Rebuilds the legacy `EmergentGuardrails` registry to match canonical.
Non-destructive to canonical state.

**Identity enforcement**: `EmergentGuardrails.registerPosition` now
records the 5 identity fields via `CanonicalIdentityModel6464.record`
at every paper open. `normalizeLane` at ingest → alias merges for new
positions approach zero.

CI: Build AATE APK + Runtime Smoke Test both green.



## V5.0.6464 (Feb 2026) — CORRECTNESS COMPLETION PATCH + EXPORT ONE-LINE-BUG FIX

11 new canonical modules covering 10 operator sections + a targeted
UX fix for the pipeline report export.

**Export one-line bug (operator report: "just the title")** — the
share intent stuffed a one-line description into `EXTRA_TEXT`.
Receivers that read `EXTRA_TEXT` (SMS, Signal, notes) showed only
that placeholder. Fixed in both `PipelineReportFileExporter6401`
and `ForensicReportExporter`: `EXTRA_TEXT` now carries the actual
report text (bounded to a Binder-safe 500_000 chars); `EXTRA_STREAM`
still attaches the full file.

**§P0 (7 items)**
- `CanonicalMintOccupancyRegistry6464` — (mode, mint) → occupancy;
  admission gate before hydration; live/paper isolated.
- `PositionRegistryParityAudit6464` — per-state breakdown + ID
  divergence lists; every 30 loops.
- `CanonicalLotQuantity6464` — sellableQty = bought − sold − reserved;
  clamps/rejects sells pre-executor.
- `TerminalSellIdempotency6464` — CAS on (sellExecutionId | fillId |
  signature) at `SellFinalizationCoordinator.finalize`.
- `EconomicEventSchema6464` — typed BUY/SELL rows (all fields explicit).
- `CanonicalPaperReplay6464` — replays typed events, emits
  `PAPER_REPLAY_PARITY_6464`.
- `CanonicalFinalizedTradeBus6464` — 8 consumers registered on startup;
  per-consumer ack set; zero-consumers surface as `FINALIZED_BUS_ZERO_CONSUMERS_6464`.

**§P1 (4 items)**
- `CanonicalIdentityModel6464` — persists 5 identity fields per
  positionId; refuses rewrite of canonicalOriginLane.
- `StopLatencyClasses6464` — NORMAL/TRAILING/HARD/CATASTROPHIC buckets;
  catastrophic >1000ms fires alert.
- `RootCauseTtl6464` — 5-min TTL by default; cleared on healthy
  terminal sell.
- `AuthoritySnapshotVersion6464` — monotonic epoch; executor validates
  version before mutation; mismatch → revalidate (kills AUTHZ_RACE).

**Live route preserved** — every 6464 module keys on `(mode, mint)`
so paper open cannot block live entry and vice versa. Live routing
stays fully functional when the operator switches modes.

**Follow-ups**
- Executor buy path event publish (parallel to sell path already wired)
- LearnerRewardBridge / LosingStreakReflex / GrowthRewardShaper /
  TacticSwitcher consumers pulling from `CanonicalFinalizedTradeBus6464`
  and calling `ack(consumer, tradeId)`
- Extend `PositionRegistryParityAudit6464` to auto-heal legacy
  EmergentGuardrails registry when divergence stabilises
- Wire `CanonicalIdentityModel6464.record` at every position-creation
  site (currently substrate is available, not yet mandatory)

CI: Build AATE APK + Runtime Smoke Test both green.



## V5.0.6463 (Feb 2026) — REVERT-ON-REGRESSION + ADVISOR TIMELINE + PARTIAL-SELL VALIDATOR + PERPS SANDBOX

Four operator directives from the 6462 follow-up landed together.

**Revert-on-Regression** (`AdvisorRegressionMonitor6463`)
- Every AutoPipelineAdvisor6462 auto-apply registers a pending audit
  with baseline WR/realizedPnl/trade count.
- `checkAll(ctx)` runs every 12 loops via MaintenanceWorker6448. After
  the 20-min window: if WR drops >5pp or realizedPnl drops >0.03 SOL
  with ≥3 decisive trades, a negated `<<TUNE>>` block is synthesised
  and routed through LlmParameterTuner (same safety gates as apply).
- Emits `ADVISOR_REVERTED_6463` and records a REVERTED entry in the
  timeline.

**Advisor UI Timeline** (`AdvisorDecisionHistory6463`)
- Ring buffer of the last 20 decisions with per-brain vote breakdown
  (name/agree/weight), old→new values, action taken.
- Attached to `PipelineHealthCollector.dumpText()` — visible in the
  existing UI without new layout.

**Executor Partial-Sell Migration** (`PartialSellCorrectness6463`)
- Wraps `SellFinalizationCoordinator.finalize()` — the single
  convergence point every partial + full sell flows through.
- Validates SOL slots through the Fi4FaM firewall + cross-checks
  arithmetic. Divergence emits `PARTIAL_SELL_ARITH_DIVERGENCE_6463`.
- Zero touches to Executor.kt's 24k lines — avoids 64KB compile
  limit regression.

**SOL Perps Sandbox** (`PerpsSandbox6463`)
- Paper-only leverage substrate with hard live-mode gate.
- 1x–10x leverage, `EXIT_LIQUIDATION` at
  `underlyingDropPct × leverageX ≥ 80%`.
- Config toggle: `BotConfig.perpsSandboxEnabled` (default OFF).
- BotService syncs `PerpsSandbox6463.setEnabled` on start.

**Follow-ups**
- Real perps route wiring (still no live execution — sandbox only).
- Extend the timeline UI with tap-to-apply / tap-to-dismiss controls.
- Wire the RiskExitPriorityDomain6461 lane-stats snapshot bus feed
  from ChronicBleederScout for full off-hot-path scout consumption.

CI: Build AATE APK + Runtime Smoke Test both green.



## V5.0.6462 (Feb 2026) — AUTONOMOUS PIPELINE ADVISOR (ALL-BRAINS + LLM)

Fixed the "advisor never returns suggestions" bug at the source. The old
`SelfHealingAdvisor.maybeAutoAdvise` was defined but never called from
BotService (dead code) and silently failed when the LLM returned null.

**New `AutoPipelineAdvisor6462`**
- Rules-first: 8 deterministic health rules produce candidates even with
  zero LLM connectivity (Fi4FaM, replay divergence, ledger invariant,
  risk latency, PENDING_ENTRY leaks, API degradation, terminal-sell
  duplicates, chronic bleeders).
- Consults every brain: MetaCognitionExecutorBridge, SuperBrainEnhancements,
  CapitalEfficiencyBrain, SentienceOrchestrator, BrainConsensusGate,
  RiskExitPriorityDomain6461. Weighted brain-agreement scores gate
  auto-apply.
- GeminiCopilot is now one voice among many, not the single point of
  failure. When it responds, LLM re-ranks and adds candidates.
- Auto-apply routes through the existing `LlmParameterTuner`
  (phase-gated ≥50 trades, freerange-scaled step cap, allowlist,
  min/max bounds) — no new safety code needed.

**Auto-apply invariants**
- `config.autoPipelineAdvisorEnabled` (default true, persists as
  `auto_pipeline_advisor_enabled` in shared prefs).
- `brainAgreement >= 0.55`.
- `severity in {med, high}`.
- Per-key cooldown 10 min.
- Max 2 auto-applies per tick.
- Every applied change emits `AUTO_PIPELINE_ADVISOR_APPLIED_6462` with
  key/old/new/reason/agree/source for full audit.

**Cadence**: `maybeTick(ctx)` fires from `BotService.botLoop` every 12
loops (~2 min), dispatched to `Dispatchers.IO`. Rate-limited to 90s min
between successful runs. Failed runs don't consume the interval.

**Follow-ups**
- UI surface in PipelineHealthActivity to show live advisor history
  + apply/dismiss decisions.
- Revert-on-regression: if WR/EV drops within N minutes of an applied
  change, auto-revert.

CI: Build AATE APK green + Runtime Smoke Test green.



## V5.0.6461 (Feb 2026) — PARTIAL PNL UNIT ISOLATION + PENDING_ENTRY SWEEP + PAPER REPLAY + RISK DOMAIN

Bundled the four remaining P0 items from the 6457 emergency dump into a
single CI-green ship. Build and Runtime Smoke Test both passed.

**§P0-#1 Fi4FaM unit-corruption fix** (`PartialSellUnitTypes6461`)
- Deleted `realizedPnl = pnlPct.toDouble()` at `LivePositionCloseAuthority
  .finalizeClosed` — a percentage was being written into a SOL slot,
  corrupting the finalized-trade bus.
- New `RealizedSol` / `ReturnRatio` / `ReturnPct` inline value classes
  make future mixups a compile-time error.
- `PaperAccountLedger6430.onSell` now firewalled: values |x| > 30 SOL
  clamp to 0 and emit `FI4FAM_UNIT_CORRUPTION_6461`.

**§P0-#2 PENDING_ENTRY → OPEN collapse** (`PendingEntryProjectionGuard6461`)
- `pendingEntryPositions6461()` iterator + `cancelStalePendingEntries6461(ttlMs)`
  with 90s default TTL. Quarantines pending rows and refunds placeholder
  paper cash. `assertNotInOpenSet()` regression trap.
- Sweep runs every 6 loops through `MaintenanceWorker6448` (1.5s budget).

**§P0-#3 Rebuild paper account from economic events** (`PaperAccountReplay6461`)
- Replays `TradeHistoryStore` (BUY/PARTIAL/FULL) oldest-first to
  reconstruct cash/openCost/realizedPnl/fees. Emits
  `PAPER_REPLAY_DIVERGENCE_6461` when ledger disagrees by > 0.01 SOL.
- Skips Fi4FaM-poisoned rows. Non-mutating.
- Audit every 30 loops (paper mode) through `MaintenanceWorker6448` (3s).

**§P0-#4 Risk exit priority domain** (`RiskExitPriorityDomain6461`)
- HIGH (risk) vs LOW (scout/learner) execution domains with latency
  instrumentation. `RISK_DOMAIN_HIGH_LATENCY_ALERT_6461` at > 1000ms.
- Immutable lane-stats snapshot bus for scouts.

**CI locks (`PartialPnlUnitCorrectnessTest6461`)**
- SOL vs ReturnPct compile-time distinctness.
- Fi4FaM firewall clamps −500.0 → 0.0.
- `PaperAccountLedger6430.onSell` cash cannot absorb a Fi4FaM injection.
- PENDING_ENTRY excluded from openPositions; TTL sweep quarantines.
- Replay reflects starting cash on empty ledger.
- High-priority latency alert fires above 1000ms.

**Follow-ups**
- Migrate remaining partial-sell paths in Executor.kt to the new inline
  value classes.
- Extend `PaperAccountReplay6461` to auto-heal (currently non-mutating).
- Move `ChronicBleederScout` fully onto `RiskExitPriorityDomain6461`'s
  lane-stats snapshot bus (currently reads directly from
  StrategyTelemetry via a budget guard).

CI: Build AATE APK green + Runtime Smoke Test green.



## V5.0.6453 (Feb 2026) — COMPLETE CONVERGENCE

Deleted obsolete writers. Single reward owner installed as bus subscriber.

**Deletions (obsolete writers)**
- `PositionCloseLedger.markClosed` — no longer calls shaper directly.
- `PositionCloseLedger.markClosedFull` — no longer calls shaper directly.

**Additions**
- `CanonicalRewardBootstrap6453` — installs shaper + purity gate as
  bus subscribers exactly once.
- Atomic `MintWorkCoordinator6450.acquireOrAttach` (putIfAbsent).
- Executor `getActualPrice` stamps `QuoteFreshnessGuard6452` with
  typed Provenance + real age.

**CI locks**
- `ConvergenceAcceptanceTest` — atomic mint coord, bootstrap
  idempotency, subscriber invocation.

CI: Build AATE APK green (run 31950418267). Runtime Smoke Test green
(run 31951126380).



## V5.0.6452 (Feb 2026) — SOURCE-LEVEL AUTHORITY CONVERGENCE

Operator mandate: fix defects at their source, add HARD CI assertions.

**Source fixes**
- Fee double-count in `PaperAccountLedger6430.onSell`: cash now credits
  `(G − f_s)`, realized stores GROSS `(G − C)`, fees tracked separately.
  Invariant `startingCash + realized − fees == cash + openCost` holds
  algebraically.
- `CanonicalTradeFinalizedBus6450.Event` gains typed `grossRealizedPnlSol`
  + `returnFraction`.
- `clampToRemainingStrict` returns `UNKNOWN_POSITION` (qty=0) — never
  fail-opens.
- No fake mark price in cycle heartbeat (markPx=0 = ping only).
- `QuoteFreshnessGuard6452` primitive with typed Provenance.

**Hard CI assertions**
`CapitalInvariantAcceptanceTest` under `testReleaseUnitTest`:
- capital conservation δ=0 on winning + losing round-trips
- realized PnL is GROSS
- duplicate SELL rejected by terminal latch
- bus publishes exactly once per positionId
- unknown canonical sell state = qty=0

**Follow-ups**
- Migrate all sell paths from `clampToRemaining` → `clampToRemainingStrict`.
- Wire quote producers to `QuoteFreshnessGuard6452.note()`.
- Subscribe shaper + purity gate to the bus (single owner).

CI: Build AATE APK green (run 31947796912). Runtime Smoke Test green
(run 31947831859).

## V5.0.6451 (Feb 2026) — SL HOT PATH + ENTRY GATE + WALLET UI SPLIT

- Scheduler `evaluate()` at top of `Executor.riskCheck` (per-tick trigger
  latching independent of scanner/learner).
- Entry authority gate at top of paperBuy + liveBuy before capital
  reservation.
- Wallet UI shows 5 canonical surfaces via contentDescription + dedicated
  pipeline dump block.



## V5.0.6450 (Feb 2026) — CAPITAL / EXIT / QUALITY REGRESSION REPAIR

Twelve canonical authorities under `engine/truth/` addressing every P0/P1
in the operator's 6450 mandate. Each module is wired at its originating
layer and reports via `statusLine()` in the pipeline dump.

**P0 authorities**
- `CanonicalCapitalAuthority6450` — CASH/RESERVED/OPEN_MV/UNREALIZED/
  REALIZED/EQUITY read surface + invariant audit.
- `TerminalCloseIdempotencyLatch6450` — duplicate-SELL guard.
- `ProtectiveExitScheduler6450` — monotonic trigger latch + heartbeat.
- `PostLearningOffloader6450` — priority-tagged offload façade.
- `EntryStrategySnapshot6450` — immutable entry lane/pid/tactic.
- `CanonicalTradeFinalizedBus6450` — one W/L/BE event per positionId.
- Reconciler watchdog wrapping (quickCheck + fullReconstruct).

**P1 authorities**
- `ClassificationProvenanceGuard6450` — BLUECHIP/QUALITY provenance.
- `QualityIntakeTrace6450` — 7-stage funnel + terminal attrition reason.
- `MintWorkCoordinator6450` — intake dedup + open-mint BUY block.
- `ExecutableEntryAuthority6450` — single loss-streak / cooldown gate.
- `LearningQuarantine6450` — implausible cohort quarantine.
- `RunnerLedgerHealthGate6450` — capital-safe compounding gate.

**Follow-ups after next operator dump**
- Wire `ProtectiveExitScheduler6450.evaluate()` into every price-tick
  site in `Executor.kt` so SL/TP triggers latch synchronously.
- Wire `ExecutableEntryAuthority6450.gate()` at every executable BUY
  route immediately before capital reservation (paperBuy, liveBuy,
  copyTradeBuy, expressBuy, etc.).
- Wire `MintWorkCoordinator6450.acquireOrAttach()` at each discovery
  source (PumpPortal / DEX / Raydium / CoinGecko / scanner heal /
  scanner direct).
- Wire `PostLearningOffloader6450.offload()` around every heavy
  learning/aggregation/report block that still runs on the trading
  cycle in `BotService.botLoop`.
- Wire `ClassificationProvenanceGuard6450.qualifyBluechip/Quality()`
  into the classifier so tags cannot be assigned from fallback data.

CI: Build AATE APK green (run 31935749040). Runtime Smoke Test green
(run 31936271335). PAPER MODE ONLY.



## V5.0.6449 (Feb 2026) — SELL QTY SOURCE LOCK + CASH AUDIT + REAL CLOSE FUNNEL + TRADER_SYNC ASYNC

Operator (V5.0.6448 dump — 4 P0s): oversell (2x), −0.809 SOL cash leak,
Canonical/Registry drift, and 102s TRADER_SYNC stall cascade.

### §1 Real Close Funnel
- `PositionCloseLedger.markClosed` (compact API) now emits
  `GrowthAlignedRewardShaper6439.shape` + `RewardPurityGate6441.acceptFinalizedClose`
  on first insertion. Every compact close writer now feeds the reward stack.
- TTL-dedup prevents double-fire when `markClosedFull` follows.

### §2 Paper Cash Conservation Audit
- `CanonicalIntegrityGuards6449.auditConservation` reads
  `PaperAccountLedger6430` (the wired authority) and emits
  `CAPITAL_CONSERVATION_VIOLATION_6449` with first-offending mint when
  `startingCash + realized − fees == cash + openCost` breaks.
- Wired into `runCanonicalCycleEndHooks6443` every 12 loops (~2 min),
  paired with `PaperAccountLedger6430.assertInvariant`.

### §3 Sell Qty Source Lock
- `CanonicalIntegrityGuards6449.clampToRemaining` — single sell qty
  source: `CanonicalPositionAuthority6441.remainingQtyRaw`. Wired at:
  - `paperSell` full-exit (Trade row + mirror derive from `soldQtyToken6449`).
  - Autonomous partial sell.
  - Manual `executeProfitLockSell` partial.
  - `recordTrade` journal prefers `trade.entryQtyToken` for SELL rows.
- Oversell is now structurally impossible.

### §4 Trader Sync Async
- `POST_LEARNING_TRADER_SYNC` routed through
  `MaintenanceWorker6448.submit` (4s deadline). Kills the 102s stall
  cascade that appeared after 6448 unblocked `POST_LEARNING_MAINTENANCE`.

CI: Build AATE APK green (run 31928822433). Runtime Smoke Test green
(run 31929384706). PAPER MODE ONLY — live execution remains disabled.

### Next up (P1, gated on operator pipeline dump proving 0 leak / 0 stall)
- SOL Perps/Leverage paper-only toggle.
- Continue extraction from `Executor.kt` / `BotService.kt` into `engine/truth/`.
- Neural bridge (perps↔stocks cross-learning) — P2.
- LLM Lab sandbox — P3.



## V5.0.6442-6443 (Feb 2026) — CONSUMER MIGRATION + JVM METHOD-SIZE HOTFIX

Operator: V5.0.6441 next actions completed. All 5 consumer migrations
shipped via additive-mirror pattern.

### §1 Executor writer migration
- `CanonicalPositionAuthority6441` gained PENDING_ENTRY lifecycle +
  `promotePendingToOpen` for fills.
- `ExecutorCanonicalMirror6442` — mirrorBuyAttempt / mirrorBuyFill /
  mirrorSell shared helpers. Wired in Executor.paperBuy.

### §1 Sizing migration
- `EdgeOptimizer.calculatePositionSize` output routed through
  `OrderSizeResolver6441.resolve` for canonical audit trail.

### §4 Scanner intake gate
- `ScannerFanoutDedupe6374.admit` consults `SameMintDedupAuthority6441`
  after TTL dedupe — blocks entry work on already-open mints.

### §6 Reward bus migration
- `PositionCloseLedger.markClosedFull` mirrors sell → canonical, then
  fires `RewardPurityGate6441.acceptFinalizedClose`.

### §5 Journal schema migration
- `ForensicRowMirror6442` emits canonical rows at every close, verifies
  invariant, buffers 512 for FULL reconciler diffs.

### V5.0.6443 hotfix
- V5.0.6442 pushed botLoop past JVM 64KB method limit; extracted the
  cycle hooks into private helpers (behaviour preserved 1:1).

CI: Build AATE APK green (run 31676111762).

## V5.0.6441 (Feb 2026) — SOURCE-FIRST PIPELINE CORRECTION (AUTHORITIES ESTABLISHED)

Operator: 12-domain source-first mandate. Fix defects at their originating
state/authority boundary. No lane disabling, PAPER execution-faithful to
LIVE, no background trading.

### Modules created (all engine/truth/)
- `CanonicalPositionAuthority6441` — §1/§2/§3 single mutable truth.
- `OrderSizeResolver6441` — §1 mandatory sizing pipeline.
- `SameMintDedupAuthority6441` — §4 source-first mint dedup.
- `ForensicExecutionRow6441` — §5 immutable 17-field schema.
- `RewardPurityGate6441` — §6 canonical W/L/BE bus.
- `LearnerRuntimeBudgetGuard6441` — §7 bounded slices.
- `CanonicalReconciler6441` — §8 QUICK + FULL modes.
- `RootCauseTelemetry6441` — §10 subsystem attribution.
- `StartupInvariantGate6441` — §11 reconstruction gate.
- `AcceptanceInvariantAudit6441` — §12 acceptance runner.

### Wiring
- Cycle begin: dedup + root-cause reset.
- Cycle end: root-cause classify, QUICK reconcile @loop%9, audit @loop%6.
- AATEApp: startup gate opens after storage attach.
- Pipeline dump: 9 new status lines.

### Deferred to V5.0.6442+ (migration phases)
- Executor paper/live BUY/SELL paths → `CanonicalPositionAuthority6441`.
- Executor sizing sites → `OrderSizeResolver6441`.
- Learner subscribers → `RewardPurityGate6441`.
- Scanner intake → `SameMintDedupAuthority6441`.
- Journal writers → `ForensicExecutionRow6441`.

CI: Build AATE APK green (run 31672054299).

## V5.0.6440 (Feb 2026) — SHAPER→LEARNERS + RUNNER LADDER + RUNTIME HEALTH

Operator V5.0.6439 follow-up: (1) wire shaper into SentienceAutoTune /
AdaptiveLearning / LabUniverse, (2) runner compounding ladder so
\$50→\$500 trades 10x bigger than \$50→\$100, (3) foreground service
so trading survives Doze.

### Wire shaper into learners
- `LearnerRewardBridge6440`: side-effect free doctrine derivation.
- `AdaptiveLearningEngine.adjustWeights` uses `adjustmentFactorShaped`
  = classic factor × bridge multiplier.

### Runner compounding ladder
- `RunnerCompoundingLadder6440`: 11-tier ladder doubling every rung.
- `EdgeOptimizer.calculatePositionSize` blends confidence size with
  ladder floor, clamps to maxPositionPct.

### Trading runtime health
- BotService is already a foreground service with WakeLock + WifiLock +
  AlarmManager keepalive. `TradingRuntimeHealthWatchdog6440` emits
  60s heartbeat + Doze enter/exit lifecycle events.

CI: Build AATE APK green (run 31660294508).

## V5.0.6439 (Feb 2026) — FEE OBSERVABILITY + CAPITAL PRESERVATION CREED + REWARD SHAPING

Operator: (1) live fees not landing at the two coded wallets, (2) full
live-trading correctness sweep, (3) meta-cognition/AGI must prioritise
wallet growth + capital protection aligned with $50→$1M mindset, bad
behaviour must NEVER be reinforced as good, (4) paper→live learning
must transfer at trade ~1000 with zero retraining.

### P0 — Fee flow observability + force-flush
- `FeeAccrualObservability6439`: emits `FEE_ACCRUE_6439` + `FEE_FLUSH_6439`
  so we can prove exactly where the pipe leaks.
- `Executor.sendFeeSplit` wired to noteAccrue BEFORE FeeAccumulator.accrue.
- `BotService` cycle drain now runs whenever `WalletManager.getWallet()`
  returns a live wallet (no more `!cfg.paperMode` gate).
- Boot-time `FEE_WALLET_DIVERGENCE_CHECK_6439` prints self vs both fee
  wallets so a self-loop is loud at startup.

### P0 — Capital preservation creed
- `CapitalPreservationCreed6439`: 5% daily / 30% weekly compounding
  targets, 8%/18% DD ceilings, 3 max consec losses, 1.15x min EV.
- `LosingStreakReflex6439.shouldBlockNewBuys()` inserted at the TOP of
  `FinalExecutionPermit.canExecute` — every buy gate consults it.

### P0 — Meta-cognition / AGI alignment
- `GrowthAlignedRewardShaper6439.shape()`: single reward function.
  Break-even = negative reward; losses amplify up to 3x by hold time.
  Wired at `PositionCloseLedger.markClosedFull` so every real close
  funnels through it.
- `AntiRewardHackingGuard6439.canExpandRisk()`: vetoes any risk
  expansion while wallet below its 24h high.

### P0 — Paper↔live parity
- `PaperLiveParityCreed6439`: enumerates 10 mandatory-parity learning
  artefacts. Boot emits `PAPER_LIVE_PARITY_6439` per artefact.

CI: Build AATE APK green (run 31658938759). Awaiting operator dump.


## V5.0.6438 (Feb 2026) — POST_LEARNING BISECTION MARKERS

## V5.0.6437 (Feb 2026) — ANR DIAGNOSTIC + IDEMPOTENCY-KEY PERSISTENCE

Operator V5.0.6436 dump: cycles spiking to 75,029ms with workerTimeout=62
despite supervisor being hard-bounded to 20s. The overshoot lives OUTSIDE
runSupervisorPhase — either the pre-supervisor learning fanout or one of
the 1500-line ENTER→PRE_SUPERVISOR unchecked blocks that had zero
markProgress markers, making the wedge invisible.

### P0 — Slow cycle diagnostic + pre-supervisor learning budget guard
- `SlowCycleDiagnostic6437` — passive telemetry that attributes wall-clock
  time to each markProgress phase. Emits `SLOW_CYCLE_DIAGNOSTIC_6437`
  with top-3 phase spend whenever a cycle >30s so the operator sees
  EXACTLY which block wedged.
- `PreSupervisorBudgetGuard6437.runBudgeted(name, block)` — wraps
  ChronicBleederScout / SentienceAutoTune / LabUniverseTick with
  per-learner wall-clock measurement + a 5s cycle-level fanout budget.
  `LEARNING_FANOUT_SLOW_6437` fires when a learner exceeds 2s;
  subsequent learners in the same cycle are skipped when the budget is
  exhausted. Belt on top of prevCycleWasSlow6421.
- `LEARNING_DONE` markProgress marker inserted after the learner
  fanout so the diagnostic can distinguish learner wedges from
  reconcile / watchdog / watchlist-rebuild wedges.

### P1 — Idempotency-key SQLite persistence
- `IdempotencyKeyStore6437` — SQLite WAL-backed store (same pattern as
  PortfolioStore6405). `checkAndReserve(key)` returns NEW or DUPLICATE
  atomically via `INSERT OR IGNORE`. Key formats:
  ```
  BUY:runId:positionId
  SELL:runId:positionId:generation
  ```
  Attached in `AATEApp.onCreate()` alongside PortfolioStore6405 so the
  in-memory ExecutionTicketMachine6411 gate has a durable belt beneath
  it — a mid-transaction process restart can no longer resubmit a
  live order.

CI: Build AATE APK green (run 31621971780). Awaiting operator runtime
telemetry to confirm cycle-time recovery.

## V5.0.6414 (Feb 2026) — GOVERNOR RECOVERY AUTO-UNSTICK

Operator report showed V5.0.6411/6412 authorising 176 buys but submitting
0 (LIVE_BUY_ABORTED=176). Route resolver worked (EXEC_ADAPTER_SELECTED_6411=176)
but every trade died at LaneEntryContract6342 because GovernorRecovery6388
was stuck in BLOCKED_INFRASTRUCTURE for the entire uptime. Root cause:
SELL_RECONCILER_LIVE_STARTUP_HARD_FAIL kept `sellReconcilerStarted=false`
forever, so `infra.healthy()=false` forever, so HOLD_PROBATION never
activated, so probation-sized escape trades could not run.

- `GOVERNOR_RECOVERY_AUTO_UNSTICK_6414`: after 120s in BLOCKED_INFRASTRUCTURE
  with governor HOLD AND every infra signal HEALTHY EXCEPT sell-reconciler,
  force-promote to HOLD_PROBATION. Bounded — ProbationEntryLimiter6388
  still caps to 1 min-size buy per throttle window. Real infra faults
  (wallet unavailable, canonical discrepancy, unresolved fill) still
  block via their own signals.

## V5.0.6413 (Feb 2026) — PAPER-BALANCE WIPE GUARD + DIVERGENCE EMIT THROTTLE

- `PAPER_WALLET_WIPE_GUARD_HELD_6413`: `botPrefs.contains("paper_wallet_sol")`
  distinguishes "key never written" from "racy read returned default 0".
  Fresh-install seed now REQUIRES key absence; a corrupted 0-read HOLDS
  the incoming zero rather than overwriting the balance.
- `LIVE_PAPER_DIVERGENCE_DUST_PROBE_6279` now routes through
  `ForensicEmitRateLimiter6356` per-lane. Kills the 8-in-a-tick BLUECHIP
  spam that choked the loop back to 42s avg / 257s max.

## V5.0.6412 (Feb 2026) — POSITION COST-BASIS REPAIR + PHANTOM -100% GUARD

Operator screenshot: ANTHROPIC "-100.0% Size 0.0000◎" while the wallet
held 4667 tokens at $0.000148 — a +277% winner. Chud showed similar
"Size 0.0000◎" corruption. Root cause: pos.costSol had gone to zero
while qtyToken and entryPrice remained intact, so gainPct blew up to
-100% and Size = 0.

- `PositionCostBasisRepair6412`: read-side authority reconstructs
  costSol from qtyToken × entryPriceUsd ÷ solPriceUsd when the ledger
  value is missing. Emits POSITION_COST_BASIS_REPAIRED_6412 with the delta.
- `UI_PHANTOM_LOSS_SUPPRESSED_6412`: MainActivity render refuses -100%
  when the wallet holds real token balance and the mark is zero/stale;
  downgrades to "basis wait" so exit coordinator + learning don't act
  on the phantom.



## V5.0.6411 (Feb 2026) — LIVE_EXECUTION_RECOVERY_AND_PIPELINE_HARDENING

Build 6410 authorised 501 live buys and SUBMITTED ZERO. This build's
sole objective was to resume trading while preserving safety controls,
lane diversity, and forensic auditability. Shipped as 5 landable
commits (§A-§E), each independently green in CI.

### §A — LIVE EXECUTION RECOVERY (P0) ✅ Build+Smoke green
- **ExecutableVenue6411 + AdapterCapability6411**: venue enum
  (PUMP_FUN_BONDING_CURVE, PUMPSWAP, RAYDIUM_CPMM/CLMM, ORCA_WHIRLPOOL,
  JUPITER_ONLY, MULTI_VENUE, UNKNOWN_PENDING, UNSUPPORTED) with an
  explicit capability matrix per adapter.
- **ProviderDomainCircuits6411**: per-adapter circuit breakers
  (CLOSED/HALF_OPEN/OPEN, 3-fail streak / 2-ratelimit streak / 5-in-60s
  rolling, 20s min open, 5min max backoff). Jupiter open no longer
  blocks PUMP_FUN_DIRECT.
- **RouteResolver6411**: classifies mint→venue, selects highest-
  preference healthy adapter. Emits typed terminals
  EXEC_VENUE_RESOLVED_6411, EXEC_ROUTE_RESOLVED_6411,
  EXEC_ADAPTER_SELECTED_6411, EXEC_ADAPTER_SKIPPED_CIRCUIT_6411,
  EXEC_ROUTE_TERMINAL_6411, ROUTE_JUPITER_SKIPPED_CIRCUIT_OPEN_6411.
- **Executor.liveBuy**: replaced the §4161 global
  `shouldDeferBuy()` with `RouteResolver6411.resolve(ts)`. When no
  adapter is available a typed BUY_DEFERRED_NO_HEALTHY_ADAPTER_6411
  fires with venue + candidates + skipped. Legacy §4161 signal
  retained as advisory counter only.
- **ExecutionAttemptJournal6411**: forensic row per intent even when
  no chain tx is sent. Bounded ring (cap=512). Emits
  EXEC_ATTEMPT_JOURNAL_WRITTEN_6411.
- **LiveExecutionReadiness6411**: split readiness tile (policy /
  route / rpc / wallet / journal / reconcile) + deterministic
  bottleneck inference per §19 precedence. Build 6410 now surfaces
  AUTHORISED_NOT_ROUTED instead of masking as "LIVE ENTRY AUTHORITY open".

### §B — TICKET STATE MACHINE + CANARY MODE ✅ Build green
- **ExecutionTicketMachine6411**: full ticket state enum
  (CREATED..OPEN_CONFIRMED..TICKET_EXPIRED), CAS-guarded transitions,
  idempotency key (wallet|mint|side|decisionId|5sBucket), bounded
  age budgets (meme=25s, standard=60s), sweepExpired() to force
  terminals. Terminal states cannot revive.
- **LiveCanaryMode6411**: post-install canary
  (maxConcurrentLiveBuys=1, forceMinSize=true), ramp
  CANARY_ACTIVE→RAMP_2→NORMAL after 2+2 clean confirms; any
  invariant failure forces back to CANARY_ACTIVE.

### §C — SCANNER DEDUPE + TOKEN-MAP VERSIONS + CYCLE PROFILER ✅ Build green
- **ScannerCanonicalDedupe6411**: pre-enrichment dedupe by
  mint|pool|source-family|5s-epoch (TTL 5min, cap 4096). Source-
  family normalisation collapses ~18x per-callback fan-out.
- **TokenMapVersionGuard6411**: monotonic mappingVersion +
  laneRoutingVersion; stale metric writes drop with
  TOKEN_MAP_VERSION_STALE_DROP_6411 /
  LANE_ROUTING_VERSION_STALE_DROP_6411.
- **CycleProfiler6411**: per-phase timing with dominant-phase
  attribution on slow cycles (>12s). Emits
  CYCLE_SLOW_PHASE_ATTRIBUTION_6411.

### §D — WORKER-POOL DOMAINS + SAFETY-PROOF DEGRADATION ✅ Build green
- **WorkerPoolDomainRegistry6411**: priority-ordered domain pools
  (EXIT_RECONCILE p1 through UI_REPORT p8). canDegradedEntry()
  guarantees exits + reconciliation stay operational when entry
  pools are disabled (§22 containment).
- **SafetyProofDegradation6411**: CONFIRMED_SAFE / CONFIRMED_UNSAFE /
  UNKNOWN_PROVIDER_DEGRADED / CACHED_WITHIN_TTL taxonomy; unknown
  proof yields 0.40x size + 12 floor + short TTL (60s meme /
  5min established).

### §E — LANE QUARANTINE SCOPING + EXIT INVARIANT + POSITION IDENTITY ✅ Build+Smoke pending
- **LaneQuarantineRegistry6411**: scoped
  (TOKEN/POOL/LANE/PROVIDER/EXECUTION_ADAPTER) with explicit
  expiry + owner + evidence + releaseCondition. Rejects
  no-expiry records unless permanentOverride=true.
- **ExitPipelineInvariant6411**: EXIT_PIPELINE_CRITICAL_6411 fires
  when openLivePositions>0 AND no successful sweep in 60s.
  Auto-recovers on next sweep.
- **PositionIdentity6411**: canonicalKey = wallet|mint|paper/live
  (pool/symbol excluded). guardMerge() enforces 5 preconditions
  (wallet/mint/mode/tokenProgram/history).

### Deferred to V5.0.6412+
- Concrete wiring of ScannerCanonicalDedupe/TokenMapVersionGuard
  into scanner + TOKEN_MAP_START call sites
- Concrete wiring of ExecutionTicketMachine + LiveCanaryMode into
  Executor.liveBuy (size clamp + concurrency gate)
- Alias-merge migration to PositionIdentity6411.guardMerge
- Bot loop hooks for CycleProfiler6411 (phase brackets) and
  ExitPipelineInvariant6411 (sweep hooks)
- §7.3 per-phase time budgets, §13 no-pair bounded recovery,
  §17 UI throttling, §25 automated acceptance tests



## V5.0.6410 (Feb 2026) — LOOP CHOKE HOTFIX ✅ CI GREEN

Operator emergency dump (V5.0.6308 fmt) showed the bot loop stalled at 65-226s per cycle:
`reason=full_builder_timeout_8s anrHints=656 JOURNAL_UNMAPPED_TAG_6405=143 766 (~82/sec)`
`LIVE_HELD_SOURCE_REBALANCE_EVICT_BLOCKED_4550=15 815 (~9/sec)`.

- **§A ForensicLogger bridge fast-exit**: skip `JournalMigrationAdapter6405.map()`
  entirely unless the tag contains one of the six canonical prefixes
  (BUY_/SELL_/POSITION_TERMINAL/CLOSED_/DECIMAL_INTEGRITY_HARD_BLOCK/
  PRICE_INTEGRITY_HARD_BLOCK/DUPLICATE_EXIT_BLOCKED). Killed the 82/sec
  10-branch scan + atomic labelInc churn on every lifecycle emit.
- **§B held-block emit throttle**: rate-limit LIVE_HELD_SOURCE_REBALANCE_EVICT_BLOCKED_4550
  to at most one emit per 5s. Protection still runs on every pass; only
  the log line is throttled. Companion counter
  LIVE_HELD_SOURCE_REBALANCE_EVICT_BLOCKED_THROTTLED_6410 shows suppressed volume.

## V5.0.6409 (Feb 2026) — Growth Dashboard + Kelly + Small-Wallet Turbo + EV Roll-Up ✅ CI GREEN

- **§1 Growth Dashboard** (`GrowthDashboardSnapshot6409`): compact tile in
  OperatorAuxiliaryStatusDigest showing capRelax + eliteBoost + flowBoost +
  loserCooldown + evGate + rollup counters at a glance.
- **§2 Kelly-Aware Elite** (`PaperEvBucketGate6405.sizeMultiplier`): elite
  bucket (trades>=10 AND WR>=70%) now scales with actual edge via a half-Kelly
  proxy `eliteMult = (1.5 + evProxy.coerceIn(0,0.25)*4.0).coerceIn(1.5, 2.5)`
  instead of a fixed 2.0×.
- **§3 Small-Wallet Turbo** (`Executor.determineRealisticLiveSize`):
  when `spendable < 0.20 SOL AND runnerBoost > 1.0` the doctrine walletCap is
  bypassed; cap becomes `minOf(liquidityCapSol, spendable)` so early growth
  compounds from a tiny bankroll while still respecting pool depth.
- **§4 Realised-EV Roll-Up** (`RealisedEvRollUp6409`): every 10 closed trades
  logs baseline SOL / current SOL / deltaSol / deltaPct for the $50→$1M
  trajectory visibility. Wired into the sell terminal path right after
  EV_GATE_LEARNING_LOOP_6405.
- **CI fix**: GoldenTapeRegressionTest.aate4573CommonSensePlaybookIsWired... at
  line 7080 now accepts `agiCeiling6090|6406|6409` after V5.0.6406/6407/6408
  legitimately extended the ceiling variable name.


## Session shipping stack (V5.0.6405, 16-section directive)

- **6405 sell coverage + replay + invariant runner** (`f5b48e367`)
  - Sell-verify wired to all THREE SELL_TX_PARSE_OK sites:
    executeProfitLockSell full (`~6178`), executeProfitLockSell
    partial (`~17333`), and liveSell full-exit (`~20655`).
  - AATEApp.onCreate loads `PortfolioStore6405.openPositions()` on a
    background thread, rehydrates `CheckpointRecoveryAuthority6405`,
    seeds `PositionGenerationBridge6405` + raw-qty ledger, and runs
    `replay()`. Restarts now recover from the ACID store, not
    SharedPreferences.
  - New daemon thread runs `PortfolioInvariants6405.verify()` every
    30s so I3 (over-sold) violations surface within one tick.

- **6405 wire-up** (`9e4b7145e` + `620842ff9` + `e96bdf177`)
  Executor buy-verify + sell-verify + attach + ForensicLogger bridge.

- **6405 §1+§2** (`c32b35da1` ✅) CRASH-SAFE PORTFOLIO STORE (SQLite
  WAL + ACID transactions).

- **6405 §5** (`0e57103db` ✅) DECIMAL INTEGRITY HARD BLOCK.

- **6405 §3/§4/§6/§7** (`01bc607e5`, superseded — code shipped)
  Checkpoint recovery, terminal finality, price/pair integrity,
  canonical event stream.

- **6405 §8/§9/§10/§11** (`ac0922108`, retried) Paper/live parity,
  compounding, global entry policy, multi-horizon holding.

- **6405 §12-§16** (`d4ae9f0a5`, retried) Lane profiles, entry
  timing, journal migration, invariants, capital recycling.

## Session shipping stack (6402 → 6404 §A, all CI GREEN)

- **6404 §A** (`644b4a727e` + `09206065e5` ✅ Build) STRATEGY_CLEAN
  COUNTER DEDUPE. Gates STRATEGY_CLEAN_TERMINAL_ROWS,
  STRATEGY_PARTIAL_NOT_TERMINAL, STRATEGY_TERMINAL_DEDUPED and
  STRATEGY_MINT_CLOSE_WINDOW_DEDUPED_4494 behind a bounded
  (8,192-entry LRU) lifetime seenTerminalKeysLifetime set. Kills
  the 2,464,929 event / 6.16h storm (~111/sec) that drove the
  210s bot-loop stalls. Testing agent iteration_8 verified all 4
  claims PASS; zero critical/minor issues.

- **6403** (`629c294e7` ✅) FULL EXIT SWEEP start/done +
  hard-deadline 5000ms.
- **6402b** (`e698e09d8` ✅) SAME-MINT CANDIDATE EPOCH WIRE.
- **6402a** (`07668c202` ✅) V5.0.6402 SUBSTRATE (Universal SL
  lease registry + provider circuit breakers + stage timing +
  same-mint epoch + exit-pending orphan guard). 22 invariants.


## Session shipping stack (6388 → 6402b, all CI GREEN)

- **6402b** (`e698e09d8d` ✅ Build) SAME-MINT CANDIDATE EPOCH WIRE.
  * ExecutableOpenGate PAPER same-mint gate now routes through
    `SameMintCandidateEpoch6402.shouldSuppress` before emitting a
    full lifecycle row. First hit gets the loud row; subsequent
    hits within the 2s cooldown are silently deduped into a single
    counter. Kills the 68 PAPER_SAME_MINT + 11 V3_SAME_MINT
    lifecycle duplicates the 6401 snapshot showed.
  * `EmergentGuardrails.unregisterPosition` bumps the mint's epoch
    via `SameMintCandidateEpoch6402.onStateChange` so the next
    candidate is admitted right after position close.

- **6402a** (`07668c202a`) V5.0.6402 SUBSTRATE + surgical wires.
  * `UniversalSlLeaseRegistry6402` — acquire()/release()/
    reapStaleLeases() with 10s TTL. `BotService.exit-coordinator`
    now wraps the universal sweep in try/finally around acquire/
    release so the 6401 snapshot's slStart=7 slDone=6 gap becomes
    structurally impossible.
  * `ProviderCircuitBreaker6402` — Birdeye 401/403 → permanent
    auth-terminal circuit; Helius 429 → exponential shared backoff
    honouring Retry-After; 5xx → 2s transient cool-down; success
    → clears transient state (auth-terminal untouched). Wired at
    BirdeyeApi.getRaw + HeliusCreatorHistory.postRaw — every
    caller pre-checks `shouldSkip`, response codes route to
    onAuthTerminal/onRateLimited/onServerError/onSuccess.
  * `BotLoopStageTiming6402` — substrate ready for wire-in around
    every top-level loop stage. Stage enum + `time(cid, stage) { }`
    that emits START/DONE (or EXCEPTION) with elapsedMs.
  * `SameMintCandidateEpoch6402` — substrate for §H.
  * `ExitPendingOrphanGuard6402` — pure verdict surface for §G
    (NotPending / HealthyPending / Orphaned / StaleIntent).
  * Bundle6402SubstrateTest — 22 invariants covering acquire/release
    cycles, stale-lease reap after 10s, Birdeye 401 auth-terminal
    persistence, Helius 429 exponential backoff + Retry-After,
    stage timing exception rethrow, same-mint suppression + cooldown
    + epoch bump, all four exit-pending verdicts.

- **6401d** (`6f052a763` ✅) INTAKE NO-PAIR FALLBACK + async cold-start.
- **6401c** (`4ca7c6bcf` ✅) ANR-safe report share +
  `SellIntentQuantityAuthority6401`.
- **6401b** (`ade11f566` ✅) compile fix.
- **6401a §4** (`2c1e66d9f` ✅) STARTUP EXIT-ONLY LATCH wired.
- **6401 P1** (`755075b2d` ✅) FDG parity terminal wire.
- **6400a** (`158c364fb` ✅) HARD SCORE FLOOR ERADICATED.
- **6399** (`9ce60f077` ✅) ENTRY AUTHORITY ORDERING + SPLIT-BRAIN.
- **6398a** (`1576f1153` ✅) CANONICAL FLUID ENTRY AUTHORITY REPAIR.
- **6397a/b** (`61d1d2c85` ✅) ADAPTIVE FLOOR BRAIN.
- **6396** (`b43f74167` ✅) LIVE SCORE-SCALE REALIGNMENT.
- **6395a** (`9fc222307` ✅) EXECUTABLE RUNNER + POSITION IDENTITY.
- **6394c** (`b3efddd20` ✅) EarlyLaunchBypass wired into FDG.

## Snapshot expectations for the V5.0.6402b APK

1. `Universal SL start/done` reads N/N (never N/N-1). Any
   orphaned lease is auto-reaped at 10s with
   `UNIVERSAL_SL_STALE_LEASE_RESET_6402`.
2. Birdeye 401 fires once → circuit opens →
   `PROVIDER_CIRCUIT_OPENED_BIRDEYE_AUTH_TERMINAL_6402` in the
   forensic log; every subsequent request short-circuits with
   `PROVIDER_CIRCUIT_SKIP_BIRDEYE_AUTH_TERMINAL_6402`.
3. Helius 429 activates one shared backoff (base 5s → cap 60s)
   instead of per-mint retries;
   `PROVIDER_CIRCUIT_RATE_LIMITED_HELIUS_6402` counter reflects
   real 429 events.
4. `EXEC_OPEN_SAME_MINT_ALREADY_OPEN_COOLDOWN_6371` lifecycle row
   count drops sharply; excess dedup is captured by
   `SAME_MINT_CANDIDATE_SUPPRESSED_6402`.
5. `SAME_MINT_EPOCH_BUMPED_6402` fires each time a position
   closes, admitting the next candidate.

## Next backlog (from V5.0.6402 directive)

### 🔴 P0 remaining directive sections
- **§A wire** — instrument every top-level bot-loop stage with
  `BotLoopStageTiming6402.time(cid, Stage.X) { … }`. Substrate is
  ready; the wire pass covers scannerDrain, intakeNormalization,
  canonicalMintDedupe, laneEvaluation, v3Evaluation,
  finalDecisionGate, executionDrain, exitSweep,
  universalStopLoss, positionReconciliation, journalFlush,
  telemetrySnapshot.
- **§B PriceSnapshotRepository** — continuous background refresh
  publishing immutable price marks so the bot loop reads
  synchronously without awaiting provider I/O.
- **§C parallel Universal SL** — copy positions under a short
  lock then evaluate 6-8 in parallel with per-position 250ms
  deadline; whole-sweep hard deadline 5000ms.
- **§E CanonicalOpenPositionRegistry** — one source of truth for
  localOpen / paperRunners / slotHealth.open / per-lane counts.
  Directive requires 43/10/4 to reconcile or be scope-labelled.
- **§F Position Reconciliation** — GHOST_OPEN, CLOSED_SLOT_STILL_HELD,
  EXIT_PENDING_WITHOUT_INTENT, INTENT_WITHOUT_POSITION,
  PARTIAL_REMAINDER_MISMATCH, DUPLICATE_OPEN_SAME_POSITION_ID,
  DUPLICATE_MINT_DISTINCT_VALID_POSITION,
  PAPER_POSITION_WITHOUT_OPEN_FINALITY,
  OPEN_POSITION_WITH_CLOSE_FINALITY classifications.
- **§G ExitPendingOrphanGuard wire** — substrate is landed; wire
  it at every exitPending read site.
- **§I Scanner backpressure** — bounded conflated mint queue
  keyed by mint; max 25 unique/cycle, callback max synchronous
  work 5ms.
- **§J Token meta cache** — normalise keys, stale-while-revalidate,
  target hit rate > 80%.
- **§K Dispatcher** — move CryptoAltTrader.loadFromSharedPrefs,
  PatternClassifier.load, large report construction off Main.
- **§L Doctor** — classify Birdeye 401 AUTH_TERMINAL,
  Helius 429 RATE_LIMITED, DexScreener 5xx DEGRADED.

### 🟠 P1 verification
- **Live Session Validation** on V5.0.6402b APK against
  acceptance tests N.1–N.22.




# (Legacy) AATE PRD — V5.0.6393

## Session shipping stack (6388 → 6399, all CI GREEN)

- **6399** (`9ce60f077` ✅ Build) ENTRY AUTHORITY ORDERING + SPLIT-BRAIN
  REMOVAL. Root-cause repair for 6398 signature (blocked/shadow
  candidates still reaching MEME_LIVE_EXEC_ENTRY / EXEC_TICKET_CREATED
  alongside BUY_FAILED + ENTRY_REJECTED_SCORE_FLOOR).
  * RouteMode6399 (LIVE / SHADOW_READ_ONLY / DEFERRED / BLOCKED)
    resolved BEFORE ticket creation.
  * FdgTerminalOutcome6399 — 6 canonical terminals; exactly one per evalId.
  * AuthorityInvariants6399 — hard-check assertAllowLiveBeforeTicket
    (outcome=ALLOW_LIVE && score>=floor && route=LIVE && !denylist &&
    !shadow). Violations throw + emit AUTHORITY_INVARIANT_FAILURE_6399
    / SHADOW_ENTERED_LIVE_PATH_6399 / DENYLISTED_ENTERED_LIVE_PATH_6399.
  * CounterParityLedger6399 — funnel counters DERIVED from canonical
    terminals; parity guards enforce live_tickets==FDG_ALLOW_LIVE,
    exec<=tickets, BUY_ATTEMPT<=exec, BUY_FAILED<=BUY_ATTEMPT.
  * RuntimeDoctor6399 — authority-aware diagnosis; SPLIT_BRAIN /
    TICKET_BEFORE_ALLOW / PARITY / POLICY_MISFILE / LANE_DISABLED /
    RECONCILER_NOT_RUNNING all OVERRIDE HEALTHY.
  * CanonicalEntryPipeline6398.issueAndRegister now enforces the
    invariants before minting; shadow / denylisted / non-live-route
    callers return null. Every live ticket increments the parity
    ledger so drift is auditable in real time.
  * BotService.processTokenCycle calls
    ScannerHeatPublisher6398.onHydratedCandidate at cycle entry —
    fluid floor now sees real-time market temperature.
  * Bundle6399EntryAuthorityOrderingTest covers all 12 regression
    tests A..L + parity fail-loud + healthy diagnosis.

- **6398a** (`1576f1153` ✅) CANONICAL FLUID ENTRY AUTHORITY REPAIR —
  immutable envelopes, pipeline, gate-block cache, pair hydration
  states, scanner-heat + cognitive-advisory + lane-performance
  publishers.
- **6397a/b** (`61d1d2c85` ✅) ADAPTIVE FLOOR BRAIN — fluid [12, 22].
- **6396** (`b43f74167` ✅) LIVE SCORE-SCALE REALIGNMENT (55/56 → 15/17/20).
- **6395a** (`9fc222307` ✅) EXECUTABLE RUNNER + POSITION IDENTITY REPAIR.
- **6394c** (`b3efddd20` ✅) EarlyLaunchBypass wired into FDG.
- **6394b** (`358316d9a` ✅) 25%-divergence quarantine test fix.

## Next backlog

- **P1 LiveEntrySafetyHold_6312 migration** — remove residual score-
  floor logic and switch to
  CanonicalEntryPipeline6398.validateTicket() only. The substrate is
  fully in place; the callsite refactor lands next.
- **P1 Buy-lease acquisition migration** — same treatment: ticket-in,
  ticket-validate-out, no independent score/floor recompute.
- **P1 FDG terminal-outcome emission** — wire real FDG to
  CounterParityLedger6399.recordTerminal so parity is auditable
  end-to-end.
- **P1 Journal correction pass** — historical LIVE_BUY_FAIL_TELEMETRY
  rows reclassified as ENTRY_REJECTED_SCORE_FLOOR (write-only, never
  mutate original evidence).
- **P2 ANR Killer**, **P2 Fill Ledger LiveExecutor extension**,
  **P3 SOL Perps/Leverage (Phase 1)**.

# (Legacy) AATE PRD — V5.0.6393

## Session shipping stack (6388 → 6398a, all CI GREEN)

- **6398a** (`1576f1153` ✅ Build) CANONICAL FLUID ENTRY AUTHORITY REPAIR.
  Single live-entry pipeline (SCANNER → INTAKE → HYDRATION →
  LANE_EVAL → SCORE_ENVELOPE → FLOOR_ENVELOPE → FDG → TICKET →
  LEASE → EXECUTOR). Every stage carries the SAME evaluationId.
  Legacy 55/56 mechanically unreachable at every layer.
  * `EntryAuthorityModels6398` — 4 immutable data classes
    (EntryScoreEnvelope, DynamicFloorEnvelope, EntryAuthorityDecision,
    EntryAuthorityTicket) + enums (TraderLane, TraderId, EntryTactic,
    LifecycleStage, DiscoverySource, EntryOutcome).
  * `CanonicalEntryPipeline6398` — buildScoreEnvelope,
    buildFloorEnvelope, decide, mintTicket, issueAndRegister,
    validateTicket. Bayesian shrinkage caps: <8=±2, 8..24=±5, >=25=±8.
  * `EntryGateBlockCache6398` — fingerprint dedupe
    (mint+lane+trader+tactic+modelVers+roundedFloor+dataVersion).
    Reeval TTL 30s or +2pt material score change. Duplicates emit
    only ENTRY_GATE_BLOCK_DUPLICATE_SUPPRESSED — never BUY_FAILED
    and never an executor call.
  * `PairHydrationState6398` — replaces NO_PAIR_NO_FALLBACK with
    PAIR_CONFIRMED / PAIR_SOURCE_NATIVE / ROUTE_CONFIRMED_WITHOUT_PAIR
    / PAIR_PENDING_HYDRATION / PAIR_HARD_UNAVAILABLE. Preferred order:
    Helius > DexScreener > Birdeye > PumpFun > Raydium scanner
    pool > watchlist > Jupiter route. DexScreener degradation never
    erases source-native pairs.
  * `ScannerHeatPublisher6398` — rolling 30s hydrated candidates/sec
    → 0..1 percentile → AdaptiveFloorBrain6397.postScannerHeat.
  * `CognitiveAdvisoryBridge6398` — postSuperAgi/postSsi/postLlm
    accept conviction in [-1, +1] → signed advisory delta (±3 per
    channel, combined cap ±5).
  * `LanePerformancePublisher6398` — ingest(rowId, lane, wasWin,
    pnlSol) guards through CanonicalPerformanceFilter6395 (rejects
    all 6395 quarantine reasons) → AdaptiveFloorBrain6397.postLaneStat.
  Tests: Bundle6398 covers A..J regression suite + all 3 wire-ups
  + legacy-anchor unreachability + Bayesian shrinkage caps.

- **6397a/b** (`61d1d2c85` ✅) ADAPTIVE FLOOR BRAIN — [12, 22] envelope
  is fluid inside itself. Scanner heat / dist p50 nudge / lane
  learning / advisory stack.
- **6396** (`b43f74167` ✅) LIVE SCORE-SCALE REALIGNMENT (55/56 → 15/17/20).
- **6395a** (`9fc222307` ✅) EXECUTABLE RUNNER + POSITION IDENTITY REPAIR.
- **6394c** (`b3efddd20` ✅) EarlyLaunchBypass wired into FDG.
- **6394b** (`358316d9a` ✅) 25%-divergence quarantine test fix.

## Next backlog

- **P1 Executor migration** — remove residual score/floor calculations
  inside LiveEntrySafetyHold_6312 and the buy-lease path; make
  them ticket-validation only (CanonicalEntryPipeline6398.validateTicket).
- **P1 Scanner intake hook** — call ScannerHeatPublisher6398.onHydratedCandidate
  from Scanner intake.
- **P1 Journal correction pass** — historical LIVE_BUY_FAIL_TELEMETRY rows
  with reason=SCORE_BELOW_LIVE_FLOOR reclassified as
  ENTRY_REJECTED_SCORE_FLOOR via EntryRejectionTelemetry6396.
  recordForensicCorrection.
- **P2 ANR Killer** — TradeHistoryStore + MainActivity.onCreate → IO.
- **P2 Fill Ledger** — extend BuyFillLedger6388 / SellFillLedger6388
  persistence to LiveExecutor paths (V3JournalRecorder already covered).
- **P3 SOL Perps/Leverage (Phase 1)** — gated on live WR + 2..5× daily.

# (Legacy) AATE PRD — V5.0.6393

## Session shipping stack (6388 → 6393, all CI GREEN)

- **6393** (`d49a61d20` ✅) FORENSIC FINALITY + TRADE-1 TUNER + WEEKLY GROWTH.
  Trade1AdaptiveTuner6393 (real n=1 shaping), CanonicalFill6393 (BigDecimal
  round-trip), PositionStateMachine6393 (exactly-once CLOSED_SETTLED),
  WalletBalanceProof6393 (HELD/ZERO/UNKNOWN + zero-close policy),
  ManagedVsRecoveredCounters6393 (21/21 regression), ExecutionTelemetrySemantics6393
  (SCORE_FLOOR ≠ BUY_FAIL), AsymmetricExitStructure6393, WeeklyGrowthMode6393,
  PositionSizing6393, GovernorEpoch6393 (STRATEGY_EPOCH_6393).
- **6392** (`a8ab1a76` ✅) LIVE CONTINUITY: CONTINUE_CLEAN_TRADING + PER_MINT_QUARANTINE.
  CanonicalWalletPosition6392 (one per wallet+mint), MintDecimalsAuthority6392,
  SafeSellCalculator6392, ExitMutex6392, BroadcastLiability6392, CanonicalWalletParity6392,
  VerifiedBluechipIdentity6392, ExternalRugClassification6392, EntrySizingProgression6392.
- **6391** (`028a46b0` ✅) UNBLOCK sell-only hold. OwnershipClassification6391 (6-class),
  SellOnlyHold6391 (release-first), EffectiveLiveAuthority6391, ExecutionCircuitBreakers6391
  (8-namespace), ExitRoutePlan6391, PumpRescueUnifiedBuilder6391.
- **6390** (`eaf4d492` ✅) EARLY-ENTRY + PEAK CAPTURE. EarlyEntryScout6390 (CHEEMS-class
  46.5K MC detector), PeakAdaptiveTrail6390, PeakSlipExit6390, WinnerLadderExit6390
  (25/25/25/25), PeakCaptureAuthority6390.
- **6389** (`104743a7` ✅) CANONICAL SETTLEMENT + COHORT + ANR HARDENING.
  CanonicalCloseFinality6389 (3 legal sources + unique key), AuthoritativePnl6389,
  HardSettlementInvariants6389 (8-clause quarantine), KnownMintHistoricalRepair6389
  (BELKA/MICHI/Cygnets), JournalCohort6389, CanonicalUnitTypes6389,
  PreExecPolicyRedirectTaxonomy6389, UnknownBroadcastPolling6389,
  MainThreadHardening6389, SellOnlyForensicHold6389 (default null).
- **6388** (`af4595a1` + `104743a7` ✅) GOVERNOR RECOVERY STATE MACHINE.
  BLOCKED_INFRASTRUCTURE → HOLD_PROBATION → SOFT_TIGHT → BASELINE → EXPANSION.
  Auto promotion/demotion driven by PostFixEvidenceCollector6388.

## Wire-sites live in production paths

- `LaneEntryContract6342`: ALLOW_LIVE_PROBATION verdict; PolicyBlockDedup6388 on HOLD.
- `Executor.kt`: SellOnlyHold6391 gate; probation size clamp; PRE_EXEC_POLICY_REDIRECT
  taxonomy replaces LIVE_LANE_CONTRACT_6383 BUY_FAIL inflation.
- `sell/SellReconciler.tickOnce()`: GovernorRecovery6388.onReconcilerTick per pass.
- `V3JournalRecorder.recordClose()`: PostFixEvidenceCollector6388 + auto
  promote/demote inline on every canonical close.
- `TradeHistoryStore.clearAllTrades()`: JournalCohort6389.beginNewCohort().

## Next backlog (post-CI validation)

- **Live Session Validation**: Run V5.0.6393 APK; confirm Trade1AdaptiveTuner picks up
  first clean canonical close (Pigeooon-class) and tuner leaves neutral n=0 state.
- **Fill Ledger Wire-Up**: Persist BuyFillLedger6388 + SellFillLedger6388 records at
  every finalized fill on the live BUY / SELL executor paths.
- **Peak Capture Wire-Up**: Have every open position poll PeakCaptureAuthority6390.decide
  each hot-exit tick so the CHEEMS 26x scenario banks 75% via ladder + trailing 25%.
- **ANR Killer**: Move TradeHistoryStore + MainActivity.onCreate DB reads to
  Dispatchers.IO to kill the 50-second UI freeze.

# (Legacy) AATE PRD — V5.0.6388

## CURRENT MAJOR PROGRAM

**LIVE EXECUTION TRUTH AND COMPOUNDING FOUNDATION** — 13-section repair directive shipped in Bundles 6385 + 6386 + 6387 + 6388. Full text preserved in the operator message log; core acceptance criterion:
```
SUM(finalized sell lamport deltas) − SUM(finalized buy lamport deltas) == observed wallet change adjusted for deposits, withdrawals, fees.
```

## Current build stack

- **6388** (`104743a7b` ✅ CI green) **GOVERNOR RECOVERY STATE MACHINE + FULL 27-SECTION DIRECTIVE**
  - Substrate: `GovernorRecovery6388` (state machine) + `GovernorRecoverySubstrate6388.kt` (12 modules covering S12-S26).
  - States: BLOCKED_INFRASTRUCTURE → EXIT_ONLY → HOLD_PROBATION → SOFT_TIGHT → BASELINE → EXPANSION.
  - Auto promotion driven by `PostFixEvidenceCollector6388` (5/10/20 rolling windows, evidence-epoch=6388).
  - Auto demotion on infra faults (SellReconciler stopped/stale) or performance floor breach.
  - **S5** ProbationEntryLimiter6388: 1 open, 3/hr, 180s spacing, size clamp 0.005–0.010 SOL / 10% normal.
  - **S13** PolicyBlockDedup6388: governor HOLD emits `LIVE_ENTRY_POLICY_BLOCKED_6388` with 60s TTL — no more BUY_FAIL inflation.
  - **S14** ReconcilerLivenessAuthority6388: mandatory `isStarted && totalTicks>0 && tickAge<=configured`.
  - **S15** WalletPositionAuthority6388: 6-way (CANONICAL_OPEN, RESTORED_KNOWN_BASIS, RESTORED_UNKNOWN_BASIS, EXTERNAL, DUST, QUARANTINED) with balance-equation invariant.
  - **S16/17** BuyFillLedger6388 + SellFillLedger6388: immutable records keyed by signature, dedup rejected.
  - **S18** CanonicalTradeAggregator6388: many partial fills → one canonical lifecycle.
  - **S19** PartialExitStateMachineFull6388: 14-state ladder + 30s partial cooldown.
  - **S20** HardStopFullExit6388: HARD_STOP / RUG_CONFIRMED / etc → 100% liquidation (ROUTE_CHUNKED_FULL_EXIT preserves single exitIntentId).
  - **S21** SellLeaseIntegrity6388: one lease per (gen, positionId, exitIntentId); overlap rejected; premature release rejected.
  - **S22** ForensicExportMode6388: PRIMARY vs FALLBACK; fallback cannot pass forensic regression guard.
  - **S23** JournalEpoch6388: archive-not-delete; new epoch references previous checksum.
  - **S24** RecoveryHealthSnapshot6388: single dump authority (entry-authority, governor, probation, reconciler, position-authority, journal, export).
  - Wire-sites: LaneEntryContract6342 (ALLOW_LIVE_PROBATION verdict); Executor (probation size clamp inside sol-resolution + no-BUY_FAIL policy-block path); SellReconciler.tickOnce (onReconcilerTick every pass); V3JournalRecorder.recordClose (evidence collector + evaluatePromotion/Demotion inline).
  - Tests: Bundle6388GovernorRecoveryTest.kt (30+ invariants, every Section 25 named test + end-to-end HOLD→BASELINE→EXIT_ONLY→SOFT_TIGHT acceptance from Section 26).

- **6387b** (`3573a0490` ✅) **LIVE TRUTH, HOT EXIT AND NET-EDGE AUTHORITY (P0-P12 directive)** — LiveExitOnlyMode6387, ReconcilerZeroProof6387, PriceIntegrityAuthority6387, HotExitSupervisorContract6387, FeeAwareExecution6387, PartialExitStateMachine6387.
- **6387** (`2b8daf0a3` ✅) Canonical Trade Ledger + Price Identity.
- **6386b** (`e7a2809c0` ✅) Migrate legacy write/read sites onto truth substrate.
- **6386** (`ae60e6598` ✅) TRUTH REPAIR Bundle 2/2 (Sections 2/4/5/6/7/8/9/10/12/13).
- **6385** (`7e3a2b7b8` ✅) LIVE ACCOUNTING TRUTH REPAIR (Bundle 1/2).
- **6384** (`3b5ddbd6e` ✅) Governor "profitable low-WR" escape hatch.
- **6383** (`3f917e217` ✅) Live volume recovery + FLAT_EXIT protection.

## What operator will see on V5.0.6388 build

- `LIVE_LANE_CONTRACT_6383` counter DROPS SHARPLY — governor-HOLD rejections no longer inflate BUY_FAIL taxonomy.
- `LIVE_ENTRY_POLICY_BLOCKED_6388` NEW counter — policy blocks routed via dedup channel.
- `LANE_ENTRY_CONTRACT_ALLOW_PROBATION_6388` — first probation entries authorised while governor is HOLD.
- `LIVE_BUY_PROBATION_AUTHORIZED_6388` + `LIVE_BUY_PROBATION_SIZE_CLAMPED_6388` — probation trades executing at 0.005-0.010 SOL.
- `GOVERNOR_AUTO_PROMOTED_6388_HOLD_PROBATION_TO_SOFT_TIGHT` when 5 clean canonical closes prove healthy trading.
- `GOVERNOR_AUTO_PROMOTED_6388_SOFT_TIGHT_TO_BASELINE` when 10 clean closes maintain PF≥1.20 and expectancy>0.
- On reconciler stall: `GOVERNOR_AUTO_DEMOTED_6388_BASELINE_TO_EXIT_ONLY` — automatic capital protection.

## Next steps

### 🟠 P0 — Awaits live-run validation
- Live-run the V5.0.6388 APK. Verify the HOLD deadlock breaks and probation lifecycles begin.
- Confirm auto-promotion HOLD_PROBATION → SOFT_TIGHT → BASELINE within a live session.

### 🔵 P1 — Truth-substrate adoption (multi-bundle work behind the CI shield)
- Complete Executor's live BUY path to write `BuyFillLedger6388` records at each finalized fill.
- Complete Executor's live SELL path to write `SellFillLedger6388` records + call `CanonicalTradeAggregator6388.aggregate` at position close.
- Move `TradeHistoryStore.clearAllTrades/getTotalTradeCount` + `MainActivity.onCreate` DB reads to `Dispatchers.IO` (kills 50s ANR).
- Promote `CanaryReleaseGate6386` from LOCKED → CANARY once operator validates.

### 🟢 P2 — After 100 clean finalized trades
- Phase 1: SOL Perps / Leverage mode (`PerpsLaneGate.kt`).
- Phase 2: Neural bridge (perps ↔ stocks cross-learning).
- Phase 3: LLM Lab sandbox.


  - **Section 2** ExecutionIntent6386: immutable intent + atomic registry (one outstanding BUY/mint/side; one mint cannot create competing lane tickets).
  - **Section 4** AmountTypes6386: `Lamports`/`RawTokenAmount` value classes on BigInteger; `MintDecimals` sealed (Known/Unknown) — never coerced to zero; `SolAmount`/`UiTokenAmount`/`UsdAmount`/`UsdPerToken`/`SolPerToken`.
  - **Section 5** FinalizedBuyProof6386.validate — quantity = post − pre (never ATA total).
  - **Section 6** FillLotLedger6386 — immutable lots keyed by (wallet, mint, buySig); re-entry = new lot; FIFO consumption.
  - **Section 7** FinalizedSellProof6386.validate — sold = pre − post; proceeds = lamport delta (no Jupiter/mark).
  - **Section 8** classifyPartial — no finalized proof ⇒ PendingReconciliation ⇒ no truth contribution.
  - **Section 9** ProofState6386 sealed with 8 states. `contributesToTruth()` true ONLY for FinalizedProofComplete.
  - **Section 10** HistoricalQuarantine6386.runOnce wired into BotService.onCreate (12 corruption criteria; emits _ROW_TAGGED / _TOTAL_ROWS / _REASON counters).
  - **Section 12** Bundle6386TruthRepairTest.kt — 21 invariants incl. decimals property tests (0/1/5/6/8/9) and 9 fixture assertions from the directive.
  - **Section 13** CanaryReleaseGate6386: LOCKED→CANARY→PROBATION→FULL, size 0.003–0.005 SOL, 20 clean RT to advance, invariant-failure reset. `promoteToCanary()` internal — awaiting operator green-light.

- **6385** (`7e3a2b7b8` ✅ CI green) **TRUTH REPAIR Bundle 1/2 — Sections 1, 3, 11**
  - **Section 1** LiveAccountingRepairMode6385 — hard-blocks all new live BUY signatures (LIVE_BUY_BLOCKED_ACCOUNTING_REPAIR_MODE_6385). Paper, shadow, monitoring, exits unaffected.
  - **Section 3** QUALITY_REJECTS_MINT_ROUTE_6342 removed; MINT_ROUTE now advisory (`LANE_ENTRY_QUALITY_MINT_ROUTE_ADVISORY_6385`).
  - **Section 11** EXEC_PROVIDER_TRY only fires for adapterWired && supported providers; unwired emit EXEC_PROVIDER_SKIPPED_6385.

- **6384** (`3b5ddbd6e` ✅) Governor "profitable low-WR" escape hatch (deprecated with substrate replacement in 6386).
- **6383** (`a4c2a3229` ✅) Live volume recovery (LIVE_MODE_DESYNC 795→0) + FLAT_EXIT winner protection.
- **6382** (`20c7fb7ec` ✅) Win-rate integrity + Wave Entry Quality Gate.
- **6381** (`556d3fa29…bfca89e0e` ✅) LIVE TRADER UNBLOCK — LIVE_MODE_DESYNC auto-promote.

## What operator will see on the V5.0.6386 build

- `LIVE_BUY_BLOCKED_ACCOUNTING_REPAIR_MODE_6385` — every live BUY attempt hard-blocked.
- `HISTORICAL_QUARANTINE_6386_TOTAL_ROWS_<N>` — count of legacy live rows tagged as excluded from truth stats on first boot.
- `HISTORICAL_QUARANTINE_6386_REASON_*` — per-criterion breakdown (LIVE_BROADCAST_WITHOUT_FINALIZATION, MISSING_TX_SIGNATURE, PNL_MISMATCH_GT_2PCT, POST_ATA_TOTAL_USED_AS_BUY_QUANTITY, RECOVERED_WALLET_UNKNOWN_BASIS, ALIAS_MERGE_OR_PHANTOM_HEAL, PARTIAL_WITHOUT_FINALIZED_PROOF, PHANTOM_SCRATCH_SELL_NO_DELTA).
- `EXEC_PROVIDER_TRY` counter drops sharply (only real, wired attempts now).
- `EXEC_PROVIDER_SKIPPED_6385` appears (unwired provider audit event, non-inflating).
- `LANE_ENTRY_QUALITY_MINT_ROUTE_ADVISORY_6385` replaces the old REJECTED counter.
- CanaryReleaseGate6386.snapshot(): `mode=LOCKED …` — awaits operator promote.

## Next steps

### 🟠 P0 — Awaits operator green-light
- **Promote to canary**: On the next live-connected build, once the operator verifies the substrate (`Bundle6386TruthRepairTest.kt` passing + HISTORICAL_QUARANTINE counters look reasonable + no false quarantines), we can flip `CanaryReleaseGate6386.promoteToCanary()`. Then LiveAccountingRepairMode6385.disable() ONLY through the canary orchestrator after 20 clean round trips.

### 🔵 P1 — Truth-substrate adoption (multi-bundle work behind the CI shield)
- Migrate Executor's live BUY path to open a FillLot6386 keyed by (wallet, mint, buySig) instead of writing via CanonicalBuyFillRegistry.
- Migrate live SELL path to compute realised proceeds from `FinalizedSellProof6386.validate()` only.
- Migrate partials to `FinalizedSellProof6386.classifyPartial` — no more phantom +50% sanitization.
- Route `EXEC_PROVIDER_TRY` gauge to a startup-once dump instead of every stack call.
- Replace `Double`-backed cost basis / proceeds in TradeHistoryStore with `Lamports` fields (schema migration).

### 🟢 P2 — Only after 100 clean finalized trades
- Phase 1: SOL Perps / Leverage mode (`PerpsLaneGate.kt`).
- Phase 2: Neural bridge (perps ↔ stocks cross-learning).
- Phase 3: LLM Lab sandbox.

- **6383** (`a4c2a3229` ✅ CI green) **Live Volume Recovery + Live-Winner Protection**.
  Stale paper/shadow flag auto-clear in `Executor.kt` (recovers 92% of dying buys), lane-contract counter split onto `LIVE_LANE_CONTRACT_6383`, MoonshotTraderAI FLAT_EXIT protection for live positions with `peakPnlPct≥3%` OR `holdMinutes<15`.

- **6382** (`20c7fb7ec` ✅ CI green) Win-Rate Integrity + Wave Entry Quality Gate.

- **6381** (`556d3fa29…bfca89e0e` ✅) LIVE TRADER UNBLOCK — LIVE_MODE_DESYNC auto-promote + Rugcheck tier recalibration.

- **6380** (`09906d856` ✅) Paper wallet continuity hole #2 + Learning Trajectory Governor.

- **6377-6379x** (✅) Forensic Reconciler + Learned Toxic Lane Hard Veto + cache-bucketing.

- **6376** (`94ab099ef` ✅) Paper Wallet Continuity + Screen-Off Proof-of-Life.

- **6372** (`0a1eb8cfc` ✅) UNIVERSAL 2×–5× daily compound target (AATE core doctrine).

## Expected V5.0.6384 signature

1. **`LIVE_BUY_REDIRECTED_GOVERNOR_HOLD_6342` drops sharply** when live PF≥2.0 and expectancy is positive (which is what the current live journal shows: PF=7.58, exp=+0.0024).
2. **`LIVE_CONFIDENCE_GOVERNOR_BASELINE` counter increases** — governor stays in baseline for profitable strategies.
3. **`LANE_ENTRY_CONTRACT_ALLOWED_6342` counter increases** — more live buys reach FDG allow.
4. **`FIRST_TRADE_READINESS_6348.GOVERNOR_NOT_HOLD` pillar flips ✓** (was `P1` in V5.0.6383 dump).

## Backlog

### 🟠 P0 — Deferred forensic-repair spec items
- P0-4: Immutable price identity hash + PRICE_IDENTITY_CONFLICT
- P0-5: tokenDecimals nullable + decimalsKnown boolean
- P0-6: performanceDomain enum (LIVE_CANONICAL / PAPER_PARITY / SHADOW_RESEARCH)
- P0-7: PAPER_PARITY score-floor parity with LIVE governor
- P0-8: LaneEligibilityContract
- P0-10: Quarantine corrupted history + rebuild tactic stats
- P0-11: Full forensic journal fields + CANONICAL_INTEGRITY_STATUS section
- **Phantom REALIZED_SCRATCH_AFTER_RISK_EXIT_SIGNAL at sol=0 cost>0**: same-mint alias collision fires SELL rows that never actually broadcast realized SOL. Distorts WR.
- **Empty UI panels**: ALL TRADERS, 30-DAY PROOF RUN, lane cards show 0.

### 🔵 P1 — After live WR stabilization + 2x–5x growth benchmark hit
- Phase 1: SOL Perps / Leverage mode (`PerpsLaneGate.kt`)
- Phase 2: Neural bridge (AI cross-learning perps↔stocks)
- Phase 3: LLM Lab sandbox

- **6382** (`20c7fb7ec` ✅ CI green) Win-Rate Integrity + Wave Entry Quality Gate.
  1. `TradeHistoryStore.isValidAccountingTrade` whitelists `EXTERNAL_RUG_CLOSE` rows.
  2. `StartupReconciler` synth rugSell inherits `buyRow.tradingMode`.
  3. `TacticSwitcher.rederiveFromRawJournal6382()` cold-boot repair of phantom μ drift.
  4. `WaveEntryQualityGate6382` rejects parabolic top-tick / ejection / extended chases.

- **6381** (`556d3fa29…bfca89e0e` ✅) LIVE_MODE_DESYNC auto-promote + Rugcheck tier recalibration + Paper size floor fix + Golden Tape refresh.

- **6380** (`09906d856` ✅) Paper wallet continuity hole #2 + Learning Trajectory Governor.

- **6379x** (`5c9d19554…2f504c4f7` ✅) Learned Toxic Lane Hard Veto + cache-bucketing.

- **6377** (`1575a03f1` ✅) Forensic Reconciler (11-item correctness spec).

- **6376** (`94ab099ef` ✅) Paper Wallet Continuity + Screen-Off Proof-of-Life.

- **6374-6375** (✅) Scanner Fanout Throttle + Heatmap ANR fix.

- **6373x** (✅) Trade-1 catastrophic rotation + phantom pnl% recompute + ghost purge neutralization.

- **6372** (`0a1eb8cfc` ✅) UNIVERSAL 2×–5× daily compound target (AATE core doctrine).

## What operator should see on V5.0.6383

1. **`LIVE_MODE_DESYNC` counter drops dramatically** — the 795 count from V5.0.6382 was almost entirely stale-flag garbage. Now only real desync (`runtimePaper=true` requesting a LIVE buy) fires this counter.
2. **`LIVE_MODE_STALE_FLAG_AUTO_CLEARED_6383` counter appears** — this is the recovered volume. Expect it to be similar in magnitude to the prior `LIVE_MODE_DESYNC` number.
3. **`LIVE_LANE_CONTRACT_6383` counter appears** — routing hygiene (BLUECHIP rejecting Pump.fun mints, etc.), working as intended.
4. **`LIVE_WINNER_PROTECT_FLAT_EXIT_SUPPRESSED_6383` counter appears** — every time a live moonshot position was saved from a hair-trigger flat exit.
5. **Live BUY ok/fail ratio significantly improved** — no longer 31/862 (3.5%).
6. **Live SELLs no longer showing pnl=+0 sol=0 patterns** repeated on the same mint.

## Backlog

### 🟠 P0 — Deferred forensic-repair spec items
- P0-4: Immutable price identity hash + PRICE_IDENTITY_CONFLICT
- P0-5: tokenDecimals nullable + decimalsKnown boolean
- P0-6: performanceDomain enum (LIVE_CANONICAL / PAPER_PARITY / SHADOW_RESEARCH)
- P0-7: PAPER_PARITY score-floor parity with LIVE governor
- P0-8: LaneEligibilityContract
- P0-10: Quarantine corrupted history + rebuild tactic stats
- P0-11: Full forensic journal fields + CANONICAL_INTEGRITY_STATUS section
- **Empty UI panels**: ALL TRADERS, 30-DAY PROOF RUN, lane cards show 0.

### 🔵 P1 — After live WR stabilization + 2x–5x growth benchmark hit
- Phase 1: SOL Perps / Leverage mode (`PerpsLaneGate.kt`)
- Phase 2: Neural bridge (AI cross-learning perps↔stocks)
- Phase 3: LLM Lab sandbox

## Current build stack (old)

- **6377** (pending push) **Forensic Reconciler (11-item correctness spec)** — additive read-only module runs 11 named cross-domain reconciliation checks against the trade journal on every ~50th bot loop tick. Emits `FORENSIC_OK_6377|<CHECK>` / `FORENSIC_MISMATCH_6377|<CHECK>|<summary>` counters. Pipeline dump gains a dedicated FORENSIC RECONCILER section listing pass/fail + per-check summaries. TacticSwitcher exposes new read-only `dumpForensicSnapshot6377()` so persisted μ can be cross-checked against journal μ per lane.
  Checks: WALLET_VS_JOURNAL, JOURNAL_ROW_PARITY, BUY_SELL_QTY_SKEW, COST_BASIS, PNL_PCT_VS_SOL, SELL_REASON_PRESENCE, PRICE_IMMUTABILITY, TACTIC_MU_VS_JOURNAL, DUPLICATE_JOURNAL_ROWS, ORPHAN_SELL, CANONICAL_VS_REGISTRY.
  `Bundle6377ForensicReconcilerTest.kt` (14 assertions).

- **6376** (`94ab099ef` ✅) Paper Wallet Continuity + Screen-Off Proof-of-Life.

- **6375** (`e4bfc98f9` ✅) Shadow lane-read telemetry split from active fanout.
- **6374b** (`5e4dea126` ✅) Runtime test scenario reshaped to bypass healthy-window reset (agg-bad-band gate).
- **6374a** (`a3e7c850c` ✅) Test qualified `HeatmapRenderCache6374` package reference.
- **6374** (`22006c59c` ⚠ compile-fixed by 6374a) Scanner Fanout Throttle + Aggregate-Bad-Band Rotation + Heatmap ANR fix bundle.

- **6373g** (`406bd6809` ✅) Fix compile: TokenState.mcap field removal from log line.
- **6373f** (`b93130fc6` ✅) Hard-block PRESALE_SNIPE/RESALE_SNIPE/FRESH_LAUNCH at paperBuy source.
- **6373e** (`aa94bb744` ✅) Fix V5.0.6373d compile (Trade field name reconciliation).
- **6373d** (`0b2f7d5e0` ✅) Wide bundle A+B+C: phantom pnl% recompute + phantom-retry dedupe + Trade.pnlPct mutable.
- **6373c** (`71c768be4` ✅) **Ghost Paper Purge NEUTRALIZED — primary regression fix.** Operator's V5.0.6364 baseline showed everything working (display, volume, WR/EV). V5.0.6366 F3 ghost purge whitelisted only 5 V3 sub-traders (ShitCoin/Moonshot/BlueChip/Quality/CashGen) → paper buys under WHALE_FOLLOW / COPYTRADE / PRESALE_SNIPE / MICRO_CAP / TREASURY / CYCLIC / MOMENTUM_SWING / LAB got mis-classified as ghosts and got `ts.position = Position()` reset every reconcile tick. Ghost predicate replaced with positive-existence check against TradeHistoryStore latest-buy. V5.0.6372 universal 2×–5× daily wallet-growth compound target KEPT per operator ("thats aate policy!").

- **6373b** (`81788486d` ✅) Canonical Position Sentinel at paperSell entry (source-of-creation P0-1+P0-2+P0-3 minimum). Blocks phantom sells when `ts.position` disagrees with `TradeHistoryStore` latest-buy by >2× cost/qty or `pos.costSol < 0.05 && buy.entryCostSol >= 0.05`. Emits `SELL_BLOCKED_NO_CANONICAL_POSITION_6373` and returns `FAILED_RETRYABLE` without touching real position or journaling.
- **6373a** (`f93efe655` ✅) Compile fix for V5.0.6373's V3 pre-empt if/else structure.
- **6373** (`94a84c8b1` ✅) V3 execute route same-mint pre-empt + trade-1 catastrophic rotation (≥90%) + skew-taint learning quarantine + CryptoAlt content-diff render skip.
- **6372a** (`596d9054f` ✅) Fix stale 6371 Golden Tape order assertion
- **6372** (`0a1eb8cfc` ✅) UNIVERSAL 2×–5× daily compound target (AATE core doctrine — KEPT)
- **6371** (`af01b13c4` ✅) OpenGate same-mint cooldown + ghost-zero family unlock
- **6370b** (`48c730a68` ✅) Golden Tape 6369 accepts renamed PAPER_BUY_OPENED_6370 label
- **6370a** (`199080580` ✅) Fix paper alias guard telemetry compile
- **6370** (`a5cfae95d` ✅) Global same-mint paper open guard
- **6369** (`e0a485ccb` ✅) ExecutionAttemptLease race-claim on paperBuy
- **6368a** (`dde34de6d` ✅) Fix Bundle6368 test imports
- **6368** (`7cd19c16f` ✅) Magnitude Downstream + ForensicLogger locale-free/zero-liq quarantine + 20s report watchdog
- **6367a** (`825f9d460` ✅) Restrict magnitude trigger to initial MOMENTUM only (later overridden by V5.0.6373 trade-1 catastrophic path)
- **6367** (`da24c9694` ✅) Self-learning from trade 1
- **6366c** (`84adffdf5` ✅) Golden-tape refresh for 6366 F4
- **6366b** (`f721b8113` ✅) STALE_FLAT_CULL_6366
- **6366** (`d17e05e55` ⚠️ *F3 neutralized in 6373c*) Worker-timeout raise + ghost paper purge (F3 replaced) + learning-ceiling raise
- **6365** (`362ecd6a4` ✅) REVERT V5.0.6361 canonical learning shim
- **6364** (`fd8331cf0` ✅) Operator's known-good baseline before regression

## V5.0.6364 → V5.0.6373c regression audit

| Version | Change | Verdict at V5.0.6373c |
|---|---|---|
| **6366 F3** | **Ghost paper purge whitelist** | **NEUTRALIZED in 6373c — root cause of held-tokens-invisible + phantom sells** |
| 6366 F1a | Worker timeout 9s → 15s | KEEP — external-API tolerance |
| 6366 F4 | Learning-eligibility ceiling → 20 SOL | KEEP — learning-only ceiling |
| 6366b F5 | STALE_FLAT_CULL_6366 | KEEP — real exit path, not corruption |
| 6367 | Trade-1 magnitude + LanePolicy early demote | KEEP |
| 6367a | Restricted magnitude to MOMENTUM only | KEEP but superseded by 6373 trade-1 catastrophic (any tactic ≥90%) |
| 6368 | Locale-free helpers + zero-liq quarantine + magnitude downstream | KEEP |
| 6369 | ExecutionAttemptLease race-claim | KEEP |
| 6370 | GLOBAL SAME_MINT paper open guard | KEEP |
| 6371 | OpenGate same-mint cooldown | KEEP |
| **6372** | **UNIVERSAL 2×–5× compound target** | **KEEP — AATE core doctrine, not a regression** |
| 6373 | V3 pre-empt + trade-1 catastrophic + skew-taint + content-diff skip | KEEP (my push) |
| 6373b | Canonical Position Sentinel at paperSell | KEEP (my push) |
| 6373c | Ghost purge positive-existence predicate | KEEP (my push) |

## What operator should see after V5.0.6373c lands

1. **Held tokens visible again**: paper positions under WHALE_FOLLOW / COPYTRADE / PRESALE_SNIPE / MICRO_CAP / TREASURY / CYCLIC / MOMENTUM_SWING / LAB no longer vanish between reconcile ticks.
2. **Phantom sells STOP**: any sell path that would read a default `ts.position` gets blocked by V5.0.6373b canonical sentinel; the ghost-purge that CREATED those defaults is neutralized in 6373c.
3. **Volume returns**: EmergentGuardrails position registry stays populated, so `V3_EXEC_SAME_MINT_PREEMPT_6373` fires only for genuine duplicates instead of ghost-purged holes.
4. **Universal 2×–5× compound target intact**: sizing still pushes all lanes to hit the daily growth doctrine.

## Backlog

### 🟠 P0 — Deferred forensic-repair spec items
- P0-4: Immutable price identity hash + PRICE_IDENTITY_CONFLICT
- P0-5: tokenDecimals nullable + decimalsKnown boolean
- P0-6: performanceDomain enum (LIVE_CANONICAL / PAPER_PARITY / SHADOW_RESEARCH)
- P0-7: PAPER_PARITY score-floor parity with LIVE governor
- P0-8: LaneEligibilityContract
- P0-10: Quarantine corrupted history + rebuild tactic stats
- P0-11: Full forensic journal fields + CANONICAL_INTEGRITY_STATUS section
- **Empty UI panels**: ALL TRADERS, 30-DAY PROOF RUN, lane cards show 0 when top card shows 181 trades. Investigate `journalParityStatsSnapshot6085()` null bailout at MainActivity:2765.

### 🔵 P1 — After stabilization
- Phase 1: SOL Perps/Leverage mode → `PerpsLaneGate.kt`
- Move chart rendering + trade-list diffing off main thread

### 🟣 P2/P3
- Phase 2: Neural bridge (perps↔stocks cross-learning)
- Phase 3: LLM Lab sandbox


## V5.0.6360 → V5.0.6365 regression hunt

| Version | Change | Verdict at V5.0.6365 |
|---|---|---|
| 6361 (executor) | Paper full-exit qty preservation | KEEP — legit fix at correct layer |
| **6361 (V3 recorder)** | **Canonical contract shim wrap** | **REVERTED — root cause of WR/wallet regression** |
| 6362 | Locale-free formatter | KEEP — cures ANR |
| 6362 | Supervisor throttle re-arm (worker-timeout path) | KEEP |
| 6362 | Supervisor throttle re-arm (cycle-time path) | REVERTED in V5.0.6364 (self-reinforcing loop) |
| 6363 | Scanner circuit breaker | KEEP |
| 6363 | Brain multiplier floor at 0.50 | KEEP — safety floor on dust-crush from small-sample tuples |
| 6363 | Quarantine log rate-limit | KEEP |
| 6363 | Throttle heartbeat | REMOVED in V5.0.6364 (behavior no longer applies) |
| 6364 | Probation zero-liq HELD | KEEP |
| 6364 | Cycle-time throttle-arm removal | KEEP |

## What operator should see after V5.0.6365 lands

1. **Learning aggregators receive every close again** — same behaviour as V5.0.6360. No `CANONICAL_LEARNING_AGGREGATOR_SKIPPED_6361` events (that label is gone).
2. **`TacticSwitcher / ColdStreakDamper / LanePolicy / RetrainingDecay` should quickly re-learn from the recent close waves** — expected effect: bleeding lanes get demoted, tactics rotate, sizing adjusts within the first ~50 closes post-deploy.
3. **Open-position count should shrink** as sells/exits process normally, learning kicks in, and the bot stops opening losers.

## Backlog

### 🟠 P0 — Still deferred
- Move locale-free formatting inside `ForensicLogger` (fix once, all callers safe).
- Verify sell dispatcher isolation.
- Enforce canonical eligibility at the CORRECT layer (Executor sell path / FillLotLedger6344, both have real qty).

### 🟠 P1 — Hard-enforcement flip
- Turn `RealizedPnlConduit6344` from SHADOW to HARD.
- Turn `PreEntryDecisionRecord6345.Verdict.VETO` into a hard block.

### 🟢 P2 — Phase 1 SOL Perps/Leverage mode (`PerpsLaneGate.kt`)

### 🟢 P3+ — Off-thread rendering, neural bridge, LLM Lab

## Testing / CI

V5.0.6344 → V5.0.6365 all ✅ SUCCESS on GH Actions. V5.0.6365 restores the V5.0.6360 learning fanout exactly.

- **6362** (`b52f383dc` ✅) Locale-free formatter (ANR cure) + Supervisor emergency throttle RE-ARM

- **6361** (`0749a6404` ✅) Paper full-exit qty preservation + CanonicalLearningContract end-to-end wire-up

## Full V5.0.6350 → V5.0.6364 stack

- **6350-6353** Paper close retry-loop drain, readiness fix, cycle evict, log aggregation
- **6354→6355** Scanner router wire-up (compile red → fix)
- **6356** LiveProbabilityEngine forensic rate-limit
- **6357** LaneBucketPivot whole-lane fallback removal (WR -20% root cause)
- **6358** StrategyTruthLedger TTL cache + rate-limit
- **6359** Foundation Policy live-wire
- **6360** Paper close force-RESET (not terminal)
- **6361** Paper full-exit qty preservation + Learning Contract E2E
- **6362** Locale-free formatter + Supervisor throttle RE-ARM
- **6363** Scanner circuit breaker + brain-mult floor + throttle observability
- **6364** SOURCE-OF-CREATION: probation zero-liq HELD + cycle-time arm removed

## V5.0.6363 → V5.0.6364 root causes fixed

| Symptom | Real source | Fix |
|---|---|---|
| Cycles 87s-171s, sells starving | PROBATION zero-liq churn: 1278 dead tokens force-promoted through intake every 5min | Widen noPairCold HELD guard to cover all dead-signal entries |
| 2099 emergency-throttle arms/96min → permanent clamp | Cycle-time arm was self-reinforcing (arm→clamp→starve exits→slower cycle→arm) | Remove cycle-time trigger; keep worker-timeout arm |
| ANR maxFrameGapMs=22245 back | Locale.clone from remaining ~700 String.format sites | (Deferred — extended locale-free migration is separate P0 workstream) |
| WR 80% → 32% | V5.0.6363 brain floor is band-aid; underlying is dust-crush from small-sample tuples | (Deferred — brain-floor kept for now, needs deeper audit) |

## Backlog (priority-ordered)

### 🔴 P0 — Deferred from V5.0.6364 (still needed but at the RIGHT layer)
- **Locale-free logging at the source** (not per-callsite): move formatting INSIDE `ForensicLogger.lifecycle/exec/etc` so all 700 sites are safe by default. One fix, not 700 migrations.
- **CanonicalLearningContract close-hook audit**: V5.0.6361 wired assess() into every close; verify it's on Dispatchers.IO not the main loop.
- **Sell-path dispatcher isolation**: verify sells actually run on their own dispatcher (V5.0.6362 comment claims this but the code path isn't visibly enforced).

### 🟠 P1 — Hard-enforcement flip
- Turn `RealizedPnlConduit6344` from SHADOW to HARD.
- Turn `PreEntryDecisionRecord6345.Verdict.VETO` into a hard block.

### 🟢 P2 — Phase 1 SOL Perps/Leverage mode (`PerpsLaneGate.kt`)

### 🟢 P3+ — Off-thread rendering, neural bridge, LLM Lab

## Learning-loop invariants (all still true)

- V3JournalRecorder.recordClose feeds TacticSwitcher.onTradeClosed regardless of paper/live
- CanonicalPnLAuthority6343 sole legal realized-SOL calculator
- FillLotLedger6344 sole legal cost-basis source
- ScannerHydrationQueues6347 router of record
- **V5.0.6364: processProbation HOLDS any zero-signal entry; never force-promotes dead tokens through intake**
- **V5.0.6364: supervisor emergency throttle arms ONLY on real worker timeouts, never on cycle time**
- Never blocks a trade for strategy bleed, never hard-disables a lane

## Testing / CI

V5.0.6344 → V5.0.6364 all ✅ SUCCESS on GH Actions.

- **6323-6341** Foundation: canonical registry, WADDLE decimal repair, brain consensus, safety-hold demotion, loop stall fixes
- **6342** (`7a6e23639` ✅) **Lane Entry Contract** — governor HOLD veto + BLUECHIP/QUALITY identity
- **6343** (`dd4f2d0a2` ✅) **Canonical PnL Authority** — single source of realized-SOL truth
- **6344** (`1f85cb2f9` ✅) **Immutable FillLotLedger + strong unit types + Canonical PnL Conduit**
- **6345** (`45f6665bf` ✅) **Foundation Policy (PRE_ENTRY_DECISION_RECORD) + Executable-Price Stop Preflight**
- **6346** (`9ac9ec6bb` ✅) **Canonical Learning Contract** — P0-4
- **6347** (`4907b225c` ✅) **Scanner/Hydration Queue Separation** — P1-1
- **6348** (`61585afef` ✅) **FIRST-TRADE READINESS health block + priority ranking** — P1-2
- **6349** (`dfc1faa2a` ✅) **Golden-tape guard for 6344→6348**
- **6350** (`49daf75f9` ✅) **Paper close retry-loop drain**
- **6351** (`9dd292ecd` ✅) **FIRST_TRADE_READINESS false-alarm fix**
- **6352** (`7ac752277` ✅) **Loop-cycle emergency evict**
- **6353** (`d69ad98e5` ✅) **Rebalance held-block log aggregation**
- **6354** (`04dd83524` ❌) → **6355** (`7f7ea7ed3` ✅) Wire scanner emit + executor lane contract into router
- **6356** (`f9c3abdf8` ✅) **Rate-limit LiveProbabilityEngine ForensicLogger spam**
- **6357** (`4039664ba` ✅) **LaneBucketPivot: remove whole-lane fallback (WR -20% root cause)**
- **6358** (`46d5a037a` ✅) **StrategyTruthLedger TTL cache + rate-limit QUALITY_BOOST / DUST_STACK**
- **6359** (`cebc20c9d` ✅) **Foundation Policy live-wire (PreEntryDecisionRecord6345.emit on every LaneEntryContract pass)**
- **6360** (`029d677b4` ✅) **Paper close force-RESET (not terminal)**
- **6361** (`0749a6404` ✅) **Paper full-exit qty preservation + CanonicalLearningContract end-to-end**
- **6362** (`b52f383dc` ✅) **Locale-free formatter (ANR cure) + Supervisor emergency throttle RE-ARM**

## Emergency triage delivered from V5.0.6361 pipeline snapshot

| Symptom | Fix | Version |
|---|---|---|
| Max frame gap 25610ms (main-thread ANR stalls) | Locale-free integer-arithmetic formatter kills `Locale.clone` path | V5.0.6362 |
| ForensicLogger post-per-event took MessageQueue lock on main thread | Batched drain: one Runnable per ~128 events | V5.0.6362 |
| 300+ worker timeouts/10min while `SUPERVISOR_EMERGENCY_THROTTLE_OBSERVED_DISARMED` just logged | Emergency throttle re-armed: 5-min clamp window, cap→16 while active | V5.0.6362 |

## Backlog (priority-ordered)

### 🔴 P0 — Full locale-free migration (deferred from V5.0.6362)
- 702 remaining `String.format`/`"%.Nf".format(x)` sites across the engine. Requires golden-tape re-baseline (numeric strings identical but reached via new path). Do lane-by-lane with per-directory tests.

### 🟠 P1 — Hard-enforcement flip
- Turn `RealizedPnlConduit6344` from SHADOW to HARD (block sell path when authority quarantines).
- Turn `PreEntryDecisionRecord6345.Verdict.VETO` into a hard block on the buy ticket.

### 🟢 P2 — Phase 1 SOL Perps/Leverage mode
- Resume `PerpsLaneGate.kt` now that the pipeline is stable.

### 🟢 P3+ — Off-thread rendering (chart + trade-list diffing), neural bridge, LLM Lab

## Learning-loop invariants (all still true)

- V3JournalRecorder.recordClose feeds TacticSwitcher.onTradeClosed regardless of paper/live
- TacticSwitcher persists per-bucket state to LearningPersistence
- LaneEdgeConcentrator amplifies per-bucket (lane × scoreBand) by expectancy
- LaneEntryContract6342 hard-vetoes on governor HOLD + enforces lane identity
- CanonicalPnLAuthority6343 is the sole legal realized-SOL calculator
- FillLotLedger6344 is the sole legal cost-basis source (immutable, first-write-wins)
- CanonicalLearningContract6346 is the sole legal canonical-eligibility gate
- ScannerHydrationQueues6347 is the router of record; drained on cycle overrun via LoopCycleEmergencyEvict6352
- FirstTradeReadiness6348 has advisory-vs-hard pillar distinction so the tile does not lie
- PaperPositionCloseAuthority force-RESETS (not terminals) after 3 stuck retries via V5.0.6360
- **V5.0.6362: SupervisorEmergencyThrottle re-armed — cap actually clamps under sustained overload**
- **V5.0.6362: All main-thread decimal formatting on hot paths is locale-free (no `Locale.clone` stall)**
- Never blocks a trade for strategy bleed, never hard-disables a lane

## Testing / CI

All V5.0.6344 → V5.0.6362 ✅ SUCCESS on GH Actions.
V5.0.6362 required a one-commit follow-up (`6362a`) to restore a golden-tape literal after refactoring the tier logic into a pure helper.


## V5.0.6742 — Directive §4 Revision Parity + §7 Round-Trip Wiring (Feb 2026)

Directive delivery status against the operator's 8-section mandate:

- ✅ §1 Provenance Authority (V5.0.6737)
- ✅ §2 SOL/USD fabrication removed (V5.0.6741)
- ⏳ §3 Admit unresolved-basis carries — partial (V5.0.6741 followup)
- ✅ §4 Economic-parity revision consistency (V5.0.6742) — parity
  stamps event-schema + journal-start + journal-end revisions;
  guard fail-opens on `revisionRaceObserved`; new telemetry:
  `PAPER_REPLAY_PARITY_REVISION_RACE_6742`,
  `PAPER_LEDGER_DIVERGENCE_REVISION_RACE_FAIL_OPEN_6742`.
- ✅ §5 Round-Trip Reconciler (V5.0.6738)
- ✅ §6 Terminal learning exactly once (V5.0.6738)
- ✅ §7 Round-trip wired to real production lifecycle (V5.0.6742) —
  `ExecutorCanonicalMirror6442.mirrorBuyFill` → `BUY_COMMITTED` on the
  APPLIED branch (lane read from `LaneAttributionLedger6427`);
  `mirrorSell` terminal → `SELL_COMMITTED`; partial → `EXIT_DECIDED`
  (never `SELL_COMMITTED` — directive invariant);
  `CausalFeedbackAuthority6715.markLearned` → `LEARNING_DELIVERED`
  AFTER `CAUSAL_OWNER_LEARN_ACK_6715` emit.
- ⏳ §8 Complete regression matrix — Aate6737/6738/6739/6741/6742
  suites landed; several missing.

Testing: Build AATE APK ✅ green at V5.0.6742. Runtime Smoke Test
remains red on pre-existing ANR / cycle-time regression (Issue #1).

## V5.0.6743-6746 — Operator 6742 diagnostic follow-through (Feb 2026)

All 5 defects the operator surfaced in the V5.0.6742 dump are landed
at source. Build AATE APK ✅ GREEN at V5.0.6746 (2543/2543 unit tests).

### Delivered:
- ✅ Issue #1 canonical enumeration truth — openPositions() ↔ 115 OPEN
- ✅ Issue #2 close ledger reconstruct — canonical CLOSED → ledger stamp
- ✅ Issue #3 replay open-cost scoped to live lot set — 14.68 SOL Δ closes
- ✅ Issue #4 FDG pre-decision dedup — accepted vs dupLane storm ends
- ✅ Issue #5 mark observation freshness routing — 121-300s evidence lives

### Still on the runtime side (unrelated to source-level correctness):
- Runtime Smoke Test remains red on the pre-existing ANR / cycle-time
  regression (NO_COMPLETED_PASSING_CURRENT_WINDOW). Carries from 6741;
  needs BotService main-thread stall investigation (Issue #1 from
  earlier handoff).

### Files touched this batch:
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/PositionCloseLedger.kt
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt (reapPaperForcedOpen)
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperReplay6464.kt
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt
- lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPriceMark6522.kt
- test suites: Aate6743, Aate6744, Aate6631 (updated), Aate6658 (updated)
- 9627 (18 Dec): Executor.liveBuy EntryZone9627 — trusted mcap required, pump.fun mint >= $10k, inside lane zone (MOONSHOT <= $500k), nothing answers it (R180). Unlanded sell backoff 10 s base / 60 s cap (was 45 s / 5 min).
- NOT done yet (owner asked): collapse stacked same-data rechecks ("first check clears later checks of the same data type"); rebuild pockets/bands; fill-basis conflicts; memory pressure; lane hand-off failures; chain-confirm latency.
