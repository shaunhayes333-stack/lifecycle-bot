# Growth replay: how each build is graded on $25 growth (R150)

Owner, 14 December Brisbane: “this work actually has to have an end resulting in actual profitable doubling!!! no exceptions”. R134 locks $25 to $1,000,000 plus; that is about 15.3 doublings. R135 scores everything on one number, the expected log-growth of the balance per trade after fees, mean ln(1 + f·r). This replay measures that number for each build from true prices rather than from the phone's own marks.

## What is replayed

`tools/growth_replay.py corpus` reads the phone's pipeline reports and keeps one record per coin:

- every 4x runner of the last 24 hours (§9395 RUNNERS, COIN BY COIN): its lane, stage, the door that refused it, first-heard and first-decision times, and what a held position banked;
- every live buy in the trade-timing lines, joined to its sale and to the banked percent in Recent LIVE executions;
- every scanner pick in BOT IMPROVEMENT EVIDENCE (coins seen that mostly did not run).

The committed corpus holds no wallet address, balance, SOL size, signature or position id.

## True prices

`fetch` asks GeckoTerminal's public API (free tier; Data provided by GeckoTerminal) for each coin's two deepest pools and their 1-minute candles, from 30 minutes before the first decision to 16 hours after, stitched by minute (the deeper bar wins). It runs on GitHub Actions; prices are cached and kept 3 days as an artifact, not committed.

## The exit and the money

The exit is the one the build ships, its constants read from its own Kotlin source each run, so a change to a stop, rung, trail or keep shows in the grade:

- runner-doctrine lanes (SHITCOIN, MOONSHOT, EXPRESS, PROJECT_SNIPER, MANIPULATED, DIP_HUNTER): the doctrine stop (`DOCTRINE_STOP_PCT_9462`) until the trail arms, the doctrine ladder (`TIERS_7967`) with `CAPTURE_SLIP_7945` per rung, and the trail `lineWithStop8719` armed from `TRAIL_ARM_PEAK_PCT_8630`;
- other lanes: CoinExit9452 R units (stop at -R, break-even once +R was reached, half at +2R, then the trail max(R, 0.3·peak)).

Entry lands 5 seconds after the decision (R133 measurement) at the worse of the landing bar's open and close, or the next bar's open. Inside a bar the order of high and low is unknown: the grade takes the low first (stops before rungs); the best-case reading is written beside it.

Costs: the measured fixed round trip 0.000756 SOL (1.47 % of the 0.0515 SOL ticket), 0.5 % app fee on the buy, venue fee per side (pump curve 1.25 %, PumpSwap 0.30 %, others 0.25 %), and constant-product impact of the stake against half the reported liquidity on each side. f = 0.118 (the 0.0515 SOL minimum ticket at $57.27 a SOL over $25).

## The grade

1. The build as it decided: each coin it bought, run on its own path with this build's exit. Log-growth per trade with its standard error, trades per doubling, and $25 compounded in time order.
2. The same buys as the phone banked them, for comparison.
3. Runners coin by coin: when the bot heard and decided, what the chart showed in the 5 and 15 minutes before, whether it was buyable, peak, dip before the peak, what stopped the bot, and what this build's exit banks.
4. Every refusing door: what its refused runners and refused other coins would have done to $25 if admitted.

CI grades the parent build's exit on the same coins and prices and fails when this build's grade is lower, or when under 60 % of coins are priced.

## Limits, stated plainly

- The reports list every 4x runner but not every refused coin that did not run; the other-coin side comes only from scanner picks and live buys. A door's admit growth is therefore an upper bound until the reports carry the full refusal census with whole mints (RefusedPath9512 prints only 8-character prefixes).
- 1-minute candles carry no buy/sell split and no sub-minute path.
- The phone's sizing, sell routes and partial-fill behaviour are approximated by the costs above.
