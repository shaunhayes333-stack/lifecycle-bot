# AATE deep dive — full stack and learning, 1 Dec 2026 (5.0.9136 → 5.0.9143)

This review used three kinds of evidence:
- **Code**: five parallel reviews of learning, labels, entry, exits and runtime/money. The codebase is 2,009 Kotlin files and 682k lines.
- **Data**: the owner's uploads from 1 Dec:
  - the edge dataset: 46,360 labelled decisions, 29 Nov 02:45 to 1 Dec 07:30 UTC;
  - the authority-8887 ledger: 1,214 graded cells;
  - the 17:34 pipeline report (build 9137);
  - two live trade CSVs.
- **Live trade histories**: individual coins, matched by mint, lane, decision time and position ID.

Where a claim comes from code reading only, it is marked *(code)*. Where it was checked against data, the data is named. Paper and label numbers are evidence about **labels**. They do not prove that any live trade improved.

---

## 1. Verdict in one paragraph

The bot can find runners: 312 of 18,512 fillable meme decisions reached +100% and 58 reached +500%. It loses money for three main reasons:

1. **It buys coins its own model expects to lose.** One branch let them through whenever the lane had no open position. Fixed in 9140.
2. **Its stop-outs can't survive a rug gap.** Worse, the models were never taught that rugs gap: every meme stop-out was labelled at exactly −(stop + cost). Fixed in 9139/9143.
3. **The proof system cannot prove a runner strategy.** It removes each cell's top three winners before testing, so 178 of the 200 profitable cells "fail".

On top of that, entries are slow (buy decision→confirmed p50 14.8 s, p90 123 s) and nothing re-checks the decision on a stale ticket. The meme lanes also have about eight independent loss stops, several tighter than the lane's own 15% stop.

---

## 2. Does the learning work? (measured on the edge dataset)

Rank IC is the rank correlation between a score at decision time and the labelled outcome; 0 means no signal.

| Score | Rank IC vs net (fillable rows) |
|---|---|
| Deciding model (MIND8842) `pred`, all lanes | **+0.12** (n 34,832) |
| `pred`, meme lanes | +0.14 to +0.155 per lane |
| Hand-built V3 score | +0.22 (n 26,753). On rows where both exist: pred 0.167, V3 0.157, **blend 0.197** |
| `pred` by quarter of the window | 0.118 / **−0.023** / 0.092 / 0.236: unstable |

**The model is a top-decile detector.**
- Meme deciles of `pred`: runners (≥ +50%) are about 2–3% in deciles 1–9, then **10.3% in the top decile** (mean +14.9%).
- Everything below the top decile is noise.

**Single raw facts beat the model on rank IC**: age +0.31, time since last print +0.26, mcap +0.24, liquidity +0.22. That is mostly an artefact: old, quiet coins rarely get stopped and rarely move. On **runner rate**, which is the owner's actual goal, the decision-time facts that matter are:
- **Coin age 1–3 minutes**: 6.4–7.0% runners. Coins over 2 hours old: 0–0.2%.
- **Market cap $10–21k**: 11.4% runners. Above $55k: 0.2–0.9%.
- **Crowd size**: when buyers per minute is in the top deciles, **66–79% of entries get stopped out**. Buying into the crowd loses.
- **Top-10 holders under 19% with ≥ $1k liquidity, under $20k cap**: 16.1% runners vs 2.8% (279 coins). This is now a live rule in 9138, with the caveat in §3.

**The evidence standard is incompatible with runner hunting** (authority-8887 ledger):
- 1,214 graded cells: **0 proven to pay**, 384 proven to lose. The 24 h horizon has no rows.
- 200 cells with n ≥ 50 have a positive mean. **178 of them turn negative once their top 3 coins are removed** (`exTop3`). That is how runner returns look, and the test discards it.
- **BASE_START** is positive in every meme lane, in both halves of the window: mean +37% to +57%, n 380–569, t 3.6–4.0, median ≈ 0. It is never "proven".
- Coins the LP-lock rule blocked (`LPSTATE8725_LP_BLOCKED`, n 274) averaged +57% with a **median of +15.5%**. Caveat: labels cannot see LP drains; 9070 is following their rug rate.

**About 110–140 distinct learners exist; about 25 reach live money** *(code)*.
- Several are report-only: CortexCombiner9122, SharedRunnerLab9051, RunnerBarrierLearning9051, NativeZoneLab9058.
- One is dead: `V3JournalRecorder.recordClose` has no callers, so LaneExitTuner and LanePolicy never get its input.
- About ten authorities set the same stop.
- Learners built from paper loosen live risk *(code)*:
  - TokenWinMemory's GOLD verdict allows 4× price impact and bypasses the pause;
  - LosingPatternMemory sizes from paper and live combined;
  - the LLM Lab treats paper proof as live authority.

## 3. Data and label truth

1. **Meme stop-outs were labelled at exactly the stop** (`ForwardLabelRecipe9043.kt:36`, `BasePocket8904.kt:91`).
   - The live rugs CZK6hER6 (−70.7%) and Gj226gvq (−87.7%) were learned as −17.8% and −12.7%.
   - The generic label already used the honest first-print fill; the edge target overwrote it.
   - **Fixed in 9139/9143.** New labels carry the gap. Old rows keep −stop, because nothing is fabricated and learning is not reset.
2. **Survivorship.** A coin last seen at −60% or worse with no later mark is dropped as "lost" instead of being labelled. Only entries with a mark 5–60 s after the decision train *(code, `ForwardReturnLabeler7731.kt:3622`, `:2187`)*. **Open.**
3. **Label cost is lighter than live.**
   - Labels use a $5 itemised round trip; live is about $3 tickets with ±15% fills.
   - The chase penalty is dropped after re-basing.
   - A quiet pump.fun curve's last print counts as a chain print *(code)*. **Open.**
4. **`liq` means different things.** On a pump.fun curve it is the real SOL that buyers have put in; on an AMM it is 2 × the quote side; otherwise it is an aggregator figure. The 9138 `liq ≥ $1k` threshold therefore means different things on the two venue types. **Open** (the audit's liquidity-units item).
5. **The same coin is counted several times.** One coin yields a row per lane, and only TreeRanker weights 1/n per mint. **Open.**
6. **Caveat on 9138.** Its *runner* evidence stands. Its *rug-rate* evidence used these clipped labels and is weaker than first stated. Re-measure once the 9139 labels accumulate.

## 4. Entry path

Gate order (*code*): lane AI → FDG pre-checks → `assess8136`. Inside `assess8136`:
- `decide8136`: safety → loss records → economics → data → **edge-model refusal** → proofs → generic floor → native admit;
- then LaneAuthority → PaperMirror → buy-door proof → LiveDiscipline → MicroCapHolders9138.

After admission come the FDG V3 floor, LiveEdgeGate, trade plan, sizing and the ticket, then Executor.liveBuy. The funnel: 746 coins → 69 admitted → 9 FDG-allowed → 1 bought. FDG after admission is the real choke.

| # | Defect | Status |
|---|---|---|
| E1 | A forecast loss was bought as the lane's one position. The code's own note: −7.6% ± 2.4 over 305 coins. Dataset: forecast < 0 had 3.3% runners vs 10.1% for ≥ 0. Gj226gvq was bought on a −3.5 forecast | **Fixed 9140** |
| E2 | A held ticket resumes with no re-decision. `staleContext9127` never fires because no caller passes a context. The price bound is one-sided (only above +5/15%). Matches LMSM's 520 s buy and fills from −15% to +11.6% | Open, high |
| E3 | A non-specific refusal, or a null or exception in admission, falls through to an FDG allow (`LiveEdgeGate7877.kt:801`, `FinalDecisionGate.kt:1272-1336`) | Open, high |
| E4 | A model "pick" (+5% forecast) bypasses EXECUTION_ECONOMICS, BIG_LOSER and STRUCTURAL_RISK, and replaces the expected net with the forecast. Armed at 1 SE across about 40 tier×lane tests | **Owner decision (9022/9023)** |
| E5 | PaperMirror turns a live forecast-loss refusal into a MOONSHOT admit | **Owner decision (8757)** |
| E6 | Latency: final sign needs a safety report ≤ 120 s old, a route ≤ 30 s old and an LP-lock proof read in 30 s rounds, deferring up to 3 rounds per 5 min. BUY_FAILED after TX_BUILT ends the ticket with a 5/15/45/300 s backoff. BUY_BROADCAST is logged before the final checks | Open |
| E7 | Automatic top-ups (`liveTopUp`) skip FDG, admission and the model | Open |
| E8 | One V3 score/floor is checked 4×; economics is recomputed about 6×; three "one per lane" rules use different keys | Open (cleanup) |
| E9 | Every buy is about 0.044 SOL: the routable minimum × 1.03, and compounding only for the PROVEN tier | By design |

## 5. Exit path

There is no single arbiter: whichever request reaches `CloseLease` first wins *(code)*. About 20 exit-door families exist across the 500 ms monitor, the 1 Hz tick, lane cycles, the universal sweep and the Executor.

| # | Defect | Status |
|---|---|---|
| X1 | MOONSHOT's mode stop (−10/−12) fired inside the 12-minute runner hold. Three live cuts 1.4–3.3 min in; two then ran +101% and +40% | **Fixed 9137** |
| X2 | The tape release of the missing-mark veto excluded every TRAIL exit, though ShitCoin's TRAILING_STOP starts at a loss. Btp94b4R: the trail went unanswered for 187 s, then sold at −97.6% (cause inferred from code) | **Fixed 9141** |
| X3 | ExecTrace counted held time as decided→call and gave a later exit the first trigger's name | **Fixed 9142** |
| X4 | SHITCOIN has about 8 loss doors tighter than its own 15% stop: never-green −3.5% at 60 s, time exits −5/−6%, a trail from about −6.5%, a 9% fresh-meme floor, the fluid stop −10..−15. Coins stopped at −11..−16% then peaked +51..+214%, but some also fell −50..−65% after the exit. Each stopped coin's after-exit path needs grading before widening (AGENTS.md) | Open; needs grading |
| X5 | A loss-side `TRAILING_STOP` is class 4 (profit) by name, so it escapes the launch-window loss hold and the venue check | Open |
| X6 | `SWEEP_TAKE_PROFIT_n` sells 100% via `doSell` directly, on non-MOONSHOT lanes. AQw3rE6C sold at +26% and then ran to +91% | Open |
| X7 | The ShitCoin +20/+50/+100 ladder fights the doctrine's +100/+400/+900. `checkExit` returns PARTIAL_TAKE every cycle above +20%, which skips the lane's other exits | Open |
| X8 | A stale buy-pressure read (> 120 s) counts as "collapsed" and releases the launch-window hold | Open |

## 6. Runtime and money

- **GC and network churn dominate**: 120 GB allocated in 33 min; HeapTaskDaemon uses 34.9 s of CPU per minute with 336 blocking GCs; uncached DNS (`getaddrinfo` is 23% of samples); 13,797 Helius calls in 33 min. An 11 s heap dump runs inside the trading process. There are 372 threads.
- The 4.6 s "avg cycle" mostly includes the 3–5 s poll sleep. The real signal is the 23.9 s maximum and 172 supervisor timeouts.
- **`FinalDecisionGate.evaluate` has 5 tokens of headroom** under its pin. One more call risks a VerifyError, as in 5.0.7807. 19 methods are over 600 lines; `processTokenCycle` is 4,807 lines.
- **Money truth**:
  - The CSV fee column is always 0. Sell fees are already inside the proceeds, but buy rows drop the 0.5% app fee.
  - Token-account rent (about 0.002 SOL per buy, about 4.6% of a ticket) is outside P&L and lands in UNRECONCILED.
  - The flow log lives in memory only and is lost on restart.
- **Kill switch**: a buy read as a −0.044 withdrawal lowered the peak, and the matching inflow was correctly not rebased. Drawdown is understated by about 15% of equity. The settlement check would have explained it if the buy's journal row had been inside its window, so the timing cause is still unproven. Open.
- **Providers**:
  - Birdeye: 0% success.
  - PumpPortal keyed subscriptions are refused, so heard→decision p50 is 338 s.
  - LP-lock "unknown" is only a soft penalty in live.
  - An LLM's suggestions are auto-applied from a truncated report.

## 7. Changes made in this session

| Version | Change | CI |
|---|---|---|
| 9137 | MOONSHOT's first 12 minutes hold the runner stop, not its −10/−12 mode stop | green |
| 9138 | A live meme buy under $20k needs top-10 wallets under 19% and liquidity ≥ $1k; refuses on concentration or thin liquidity, waits while holders are unread | pending |
| 9139 | Meme stop-outs are learned at the honest fill. 9139–9142 failed the cortex-jvm compile subset | fixed by 9143 |
| 9140 | Live refuses a forecast-loss coin even when its lane is empty | (with 9143) |
| 9141 | A trail exit under water, confirmed by a trade-tape print, is released from the stale-mark hold | (with 9143) |
| 9142 | Withdrawn sell triggers leave the trade clock | (with 9143) |
| 9143 | Compile-subset fix, plus a local check that would have caught it | pending |

## 8. Recommended next steps (ranked by money)

1. **Re-decide stale tickets (E2).** Re-run `assess8136` whenever a ticket resumes or more than 15 s has passed since its seal. Add a lower price bound. Fix `staleContext9127` to use the seal time.
2. **Fail closed when admission returns null or a non-specific refusal (E3).**
3. **Grade every SHITCOIN loss door against its after-exit paths** (X4, via `ExitRegret7752`), then collapse them to one loss authority. Fix the class-4 trail (X5) and the 100% sweep take-profit (X6).
4. **Owner decision: change the proof standard for runner cells.** Replace `exTop3` with a runner-rate test (binomial vs base) plus both-halves-positive. BASE_START would then qualify in every meme lane.
5. **Owner decision: the pick bypass (E4) and PaperMirror (E5).** The data supports picks (top decile 10.3% runners), but not past BIG_LOSER and rug-prone stage.
6. **Labels (§3, items 2–5)**: keep vanished rugs as losses, charge live slippage, weight 1/n per coin, and give `liq` one definition. Then re-measure 9138.
7. **Runtime**: cache DNS for all hosts; stop building full reports for the advisors; split `FinalDecisionGate.evaluate` before it breaks; move the heap dump out of the trading process.
8. **Money**: book rent and the app fee per trade; persist the flow log; make in-flight buys explain wallet drops.
