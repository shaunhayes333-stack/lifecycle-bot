# 9461 — every build of this session checked for bad data, bad logic, bad thinking (0 exceptions)

Owner, 13 Dec 00:33: "everything is meant to be built from a first trade mindset and then self improve from there. we seem to be
locking in behaviour instead of it staying fluid. again I asked you to check properly for everything that you have built off bad
data, bad logic, bad thinking. 0 exceptions". 00:35: "remember trade targets are hundreds of 25%-200% winners a week and handfuls
of big winners over 200% to infinity."

## The two tests every build was put through

1. **Lens (data).** Was the decision taken on the lens the owner rejected (12 Dec 22:48 / 23:02)? That lens is:
   - each coin graded from the bot's own first look at it;
   - an average over everything the bot saw;
   - the bot's own managed exit or a fixed-horizon endpoint;
   - rows that end at their own high dropped, which removes the runners.

   The right lens is R104: start from the runners, coin by coin, on the tape's own clock, with the target exit, then test the same
   signal on the non-runners trade by trade. The target is counts of realised 25–200 % and 200 %+ winners, not an average.
2. **Fluid (thinking).** Does the build lock a tuned number or a learned verdict, so it can never move?

   The right shape: a designed first-trade default, then its own graded record moves it. Locks are for standards, owner rules and
   facts (money safety, Mayhem, LP custody, authority, sellability, real cost).

## Verdict codes

- **OK** — reads or measures correctly, a fact fix, or an owner rule. Nothing to undo.
- **LENS** — built on the rejected lens.
- **LOCK** — locks behaviour that should learn.
- **FIXED 9461** — corrected in this build.
- **FIXED later** — corrected by a later build named in the row.
- **OPEN** — still to do; listed again at the end.

## Every build

| Build | What it did | Verdict |
|---|---|---|
| 9352 | Curve coin read as a curve at discovery | OK (a reading fix; its first-decision lane-exit note changed nothing) |
| 9353 | Batch job stops allocating under GC | OK (performance) |
| 9354 | Cost test reads the move the trade is held for | OK (cost maths) |
| 9356 | Shadow trader yields to live | OK (owner's trading-first rule) |
| 9357 | Launch replay gap from the run's end | OK (replay mechanics) |
| 9358 | A pump.fun curve coin is a launch at any age | OK (opens coins; opportunity-side) |
| 9359 | Dump gap counted once | OK (cost maths) |
| 9360 | Replay grades the sub-2x line against the ladder | OK (graded on launch paths) |
| 9361 / 9362 | Per-coin pass and replay allocate less | OK (performance) |
| 9363 | Graduated coin's canonical pool proves pump.fun | OK in effect: an opening. LENS in its evidence (first decision per coin, managed-exit label). The pocket it found is re-read with runner rows now graded (9461). |
| 9364 / 9365 | Unquoted graduated coin takes its pool; one graduation store | OK |
| 9366–9368 | Byte attribution per job | OK (measurement) |
| 9369 / 9370 | 2 GB, then 4 GB a day, no firehose | OK: owner's caps (raised to 10 GB in 9454). The pump stream stays on (owner rule). |
| 9371 | Startup scans take turns | OK |
| 9373 | Pockets keep their runners, read holders and venue, slide | LENS in grading (first-decision rows, managed label). Its runner rule is right. FIXED 9461 for the part that dropped runner rows (see 9415). |
| 9374 | Hunter's watch picks the cheap stream | OK |
| 9375 | Hunter's paper trade | OK (graded on the coin's own bars) |
| 9377 | Shadow fires live where proven (n ≥ 60, mean − 2SE > 0) | LOCK-shaped (proof before the first trade), but it only adds fires and never blocks. Kept. Its cells grade on the coin's own bars. |
| 9379 / 9381 / 9383 | Shadow book: ladder, moonbag, wider stops, a 15-minute book | OK (measurement on own bars). 9383's 15-minute book feeds 9377's proof, so it is additive like 9377. |
| 9380 | No LP stamp keeps a pump.fun coin out | OK (owner rule) |
| 9382 / 9384 | Pump.fun proofs and hunter coins survive restarts | OK |
| 9385 / 9386 | One research read; sheet build never blocks | OK (performance) |
| 9387 | Capped holder list proves a ceiling | OK (fact) |
| 9389 / 9390 / 9404 | Tapes paced to the data budget | OK: owner's cap. The pump stream is exempt (9429). |
| 9391 / 9392 | Bytes by host; Stop resets the meter | OK (owner rule) |
| 9394 | Tapes see again | OK |
| 9395 / 9397 | Every runner and sell row on its own line | OK (measurement) |
| 9396 | Final gate reads a curve as the buy door does | OK (consistency) |
| 9398 | Profit lock reads the price its peak was read on | OK (fact fix) |
| 9399 / 9400 | Suffix-less coin asked its origin; paired coins sold back to SOL | OK |
| 9401 / 9403 / 9408 / 9410 | Holder reads answered and explained | OK (reading fixes) |
| 9402 | Crypto trader scans the majors | OK |
| 9405 | Every intake park named | OK (measurement) |
| 9406 / 9409 / 9411 / 9422 / 9423 | Heard trades carried into intake; landed inputs re-run (bounded) | OK |
| 9407 | Fewer rewrites when short of memory | OK |
| 9412 | Backtest of approved gate changes; three changes not built: curve floors (P0-4), holder arm (R18/R39), curve dump charge (R40) | LENS (first decision per coin, endpoint net, −40 % stop). All three were redone on the right evidence later: curve floors are fluid on their own per-coin record (9270 seeds: the liquidity floor refused coins that paid, EXPRESS +16.6 % vs passed −4.5 %); holder arm opened (9457, R97); curve dump charge replaced by the curve's own itemised round trip (9459, R106). |
| 9413 / 9414 | Signals rows on change; empty-pass count | OK |
| 9415 | A row ending at its own high is not evidence | LENS: it dropped every runner still at its high, so every average lost its runners and leaned negative. FIXED 9461: a frozen row whose high reached the target exit's +25 % arm is graded at the 15 % trail line from that high (less its own round trip). Under the arm it stays unknown. |
| 9416–9421 | Hunter clock, LP waits, buy-build timing, receipts, empty frames, sell-simulation clock | OK (measurement and plumbing) |
| 9424 | Two tests read frozen rows as 9415 does | Follows 9415. Those tests use "finite or frozen", so they still hold. |
| 9425 | Budget wait is the app's own; buy-door holder read is a trading read | OK |
| 9426 / 9427 / 9430 | No DB write under the tick lock; failed cull sell retried in seconds; every queued sell wakes its own retry | OK (sell speed) |
| 9428 / 9441 / 9439 / 9442 | Each sell carries its path, trigger and fill; stop crossing recorded; each holder refusal named | OK (measurement) |
| 9429 | Pump stream on, counted apart | OK (owner rule) |
| 9431–9435 / 9438 / 9444 / 9450 | Memory layouts | OK (performance) |
| 9433 / 9448 / 9449 | Metering; seen-seed reads; one research read | OK |
| 9440 | Pockets graded per coin on the owner's exit shape | Right direction (per coin, owner's exit). Its rows were filtered by 9415, which dropped runners; FIXED 9461 through the row reader. |
| 9443 | $5–20k coin marked every 20 s in its first hour | OK (finer paths) |
| 9445 | Any wallet but the creator may hold over the line, watched | OK (owner rule 12 Dec 01:21) |
| 9446 | Holder opening "failed its backtest" and was turned off | LENS (first decision, 15-minute managed label). FIXED in 9457 (reopened). Its evidence text is re-based in 9461 (R97 now cites the runner capture and the launch facts). |
| 9447 | Graduated coins heard outside the budget near a decision | OK |
| 9451 | Each shadow exit arm reports its win, loss and payoff | OK (measurement) |
| 9452 | One per-coin exit owns every live meme position; R10 replaced live | Partly LENS (31 paths, not separated). The doctrine lanes were FIXED in 9456 (R100/R103: the 9060 doctrine sells the green side, CoinExit only the loss side). The non-doctrine lanes (CORE, QUALITY, BLUECHIP, CASHGEN, TREASURY, CYCLIC) still bank half at +2R: OPEN (see the end). |
| 9453 | Trading first when memory is short | OK (owner choice) |
| 9454 | 10 GB a day | OK (owner's cap) |
| 9455 | Decide once; a later check's no held and bound at admission | LENS + LOCK (first-decision 15-minute backtest; turned a learned no into a locked one). FIXED 9461: the held no is traced on the admit as advisory, never a refusal (R102 amended). The witnessed-young-launch-goes-hot part is OK. |
| 9456 | Target exit on doctrine lanes; Mayhem refused by fact; LIVE_STAGE_UNREAD advisory | OK for the exit (graded on literal winners and the launch replay on the tape clock) and for Mayhem (owner rule). LENS in what it left alone: the chase rule, buys-the-high and the danger-stage wait were kept binding on first-decision replays. FIXED 9461: chase, buys-the-high and the day-old runner refusal are graded record doors. The danger stage (LIVE_STAGE_LOSES) was already one. |
| 9457 | Opportunity-first standard; holder arms judge only the creator | OK. Evidence re-based (R97, R104) in 9461, and the owner's target added to the standard. |
| 9458 | Pump.fun program coin's authorities revoked by construction | OK (fact, verified) |
| 9459 | Curve coin charged its own curve's round trip | OK (real cost) |
| 9460 | Hunter pick must be scored within 15 s of its bar | LOCK (a fixed number). FIXED 9461: 15 s is the first-trade default, learned per lag bucket. |

## What 9461 changes, and why each is the fluid shape

1. **Held no (9455): advisory.** `VerdictLedger9455.bindHeldNo9455` traces `heldNoAdvisory9461` on the admit and returns the YES.
   Each later check still judges the coin itself.
2. **Runner rows (9415): graded at the trail line, not dropped.** `ResearchRows8877.frozenHighNet9461`, used by every pocket,
   band and ledger reader through `rowNet8983`.
3. **Entry-timing doors are graded per coin before they bind.** This covers:
   - buys-the-high (`MEME_BUYS_THE_HIGH_8582`);
   - the chase rule (`CHASING_SPIKE_8065`, which also carries the runner arm 8468);
   - the runner lane's day-old refusal (`LIVE_RUNNER_STALE_COIN_8627`).

   Each is a record door in `PerCoinTruth9256.FLUID_TIMING_9461`. The coins it refuses are filed and graded on their own paths under
   the target exit, and the door binds once that record proves those coins lose. Ignition and base breakouts are bought at a high by
   construction. The tape's unselected first close over a 45–80 SOL cap paid +10–11 % a trade on 12 of 12 days.
4. **Hunter lag (9460): learned.**
   - Each pick is graded at the price its own lag paid, filed in lag buckets: <10, <15, <20, <30, <45, <70 s.
   - The 15 s default holds until a bucket's own record moves it. A bucket past the default opens at n ≥ 30 with mean − SE > 0. One
     inside the default closes at n ≥ 30 with mean + SE < 0.
   - The record is saved across restarts.
5. **Graded against the target.** The hunter's records count realised winners in the 25–200 % and 200 %+ bands
   (`hunterTarget9461`). The report carries the target and the fluid standard (`OpportunityFirst9457.TARGET_9461` / `FLUID_9461`,
   rule R108).

## Still open, in order

1. **The door book's label.**
   - `GateOutcome8418` grades doors on a 60-minute endpoint label. It should grade on the target exit.
   - The per-coin record (`PerCoinTruth9256` / EdgeTruth9248, stop 15 / trail 15 from +25 / 30 min) already grades the record doors
     that way.
   - `doorProtects8715` is only consulted for doors outside both lists, so this is the last place that lens survives.
2. **CoinExit on the non-doctrine lanes.**
   - Half is banked at +2R (+30 % on a 15 % stop). That sits inside the 25–200 % target band, so it is not obviously wrong, but its
     evidence is 31 unseparated paths.
   - Next: record, per closed trade, what the sold half would have made on the rest of the path, and let that record move the rung.
3. **Runner hunter retrain on current launches.** Needs the launch-hour export (`launch_hour_8628.db`), which is not in the bank
   export (part 1, export_complete=false).
4. **Tape lag and GC.** 5.2 GB/min allocated, of which 964 MB/min is metered. The unmetered allocation is the next trace.
