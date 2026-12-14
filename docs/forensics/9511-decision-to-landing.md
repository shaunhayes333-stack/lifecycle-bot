# 5.0.9511 decision to landing

Reference: 20:49 Brisbane capture of 5.0.9510 (tag 5.0.9510@129c96301). Owner, 14 December: "it needs to speed up the point from where a decision is made to landing. if a coin needs to be watched while we wait for the right buy signal that is the l9gical behaviour."

## Buy legs on 9510 (decision to confirmed)

| Coin | Seconds | Note |
|---|---|---|
| trust | 2.2 | |
| JOB | 3.0 | |
| CHROME | 2.4 | ticket 1797245076870, confirmed 1797245079222 |
| BCAT | 4.5 | Jupiter route |
| HCAT | 1.7 | |
| TWO | 2.2 | |
| 8JRGRK | 5.1 | |
| 12s4RA | 12.4 | 11.5 s send to confirmed on chain |
| WEIGHTS | 3.4 | |

This morning's 9507 legs took 10.9-11.5 s with 5-9 s call to send, so 9510 already shortened buys.

## Sells on 9510

exec5s SELL p50 5.3 s, p90 80.8 s. sellTiming9497: exact 23, within5s 4, callFallback 14, legacy 60; p90 toCall 12.3 s, callToSignedSend 18.2 s, chain 22.7 s.

## CHROME (EoyU9N) exit

| Mark (ms) | Event |
|---|---|
| 1797245097767 | Peak +14.75 %, profit floor armed |
| 1797245107211 | Floor breached at -7.04 % net (the decision) |
| 1797245109952 | HARD_STOP_R15 refused, venue said -6.5 % |
| 1797245110294 | Executor reserves the floor sale (3.08 s after the decision) |
| 1797245112313 | Sale confirmed (5.10 s after the decision), banked -22.87 % |

The report showed decided->call 0.0 s because the sale carried no decision time. The 3.08 s sits between the rule and the executor, where the sale waited on the shared Dispatchers.IO pool.

## Change

Live coin-exit, profit-floor, rung, mode partial and plan HALF sales start on LiveSellLane9511 (8 threads) with their decision stamped; paper keeps the IO launch. No sale rule, size or check changed. The exec line reports the lane's queue wait.

## Open

About 12 s between paired marks on held trust and BCAT; chain landing outliers (12s4RA 11.5 s). Both need the next capture.
