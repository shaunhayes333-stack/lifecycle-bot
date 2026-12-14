# 5.0.9512 growth replay and finish line

Owner, 14 December Brisbane: "start all 3. this work actually has to have an end resulting in actual profitable doubling!!! no exceptions".

## The objective (R135)

A $25 balance compounds only when the expected log-growth per trade, mean ln(1 + f·r) after fees, is positive at the stake fraction f the bot trades. A positive mean return is not enough: one +300 % and four -60 % closes average +12 % and still shrink the balance at f = 0.5.

## Stake fraction at $25

The route-minimum ticket is about 0.0515 SOL (owner's 8370 "small stakes trade" choice). At $57.27 per SOL that is 0.4365 SOL for $25, so f = 0.118 of the balance per trade.

## Replay of the measured record

| Record | n | Win rate | Expectancy per trade | Break-even needs |
|---|---|---|---|---|
| 7 days to 14 Dec 20:49 | 302 | 19.5 % | -6.16 % | average loss -3.49 % or better, or average win +45.9 % or more |
| 14 Dec | 14 | 21.4 % | -16.10 % | average loss -1.35 %, or average win +80.1 % |
| 14 Dec, every loss at its stop (-12.5 % less 1.47 % cost) | 14 | 21.4 % | -9.92 % | |

Faster exits alone do not reach positive growth: even with every loss cut at its stop, today's record loses. The lever is which coins are bought and how much of a run is banked.

## Trades to the goal at f = 0.118

| Expectancy per trade | Trades per doubling | Trades from $25 to $1,000,000 (15.3 doublings) |
|---|---|---|
| +2 % | 294 | 4,496 |
| +5 % | 118 | 1,802 |
| +10 % | 59 | 903 |

## Finish line

1. The report's `money9512 7 days ... at $25` line shows positive logGrowth/trade with its standard error above zero over at least 100 live closes.
2. `money9040` shows the equity change reconciled to trades.
3. `refusedPath9512` and `doorGrowth9512` grade every gate on the coins it refused; any gate whose refused coins would have grown the balance is changed only with that backtest and the owner's approval.
4. The balance doubles on the phone from its start with reconciled trading growth.

Until 1 and 2 hold, profitable doubling is not proven.
