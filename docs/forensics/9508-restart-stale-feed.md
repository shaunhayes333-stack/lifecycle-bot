# 5.0.9508. Price a restored position before a dead-feed sell

Parent 9507 (7de877394). Owner capture aate_pipeline_20261214_135154, 14 Dec 2026 13:51 Brisbane, 703 s uptime.

## What the capture shows

The bot last managed positions around 05:30 Brisbane. At 11:18:34 the 9504 build started and, within 24 s, sold the three positions it restored:

| Coin | Lane | Held | Feed age at sell | priceAge |
|---|---|---|---|---|
| LOOKSMAX | QUALITY | 352 min | 349 min | 20,946 s |
| EU5eoL | SHITCOIN | 349 min | 348 min | 20,930 s |
| UOX | CASHGEN | 370 min | 349 min | 20,943 s |

Reason `data_quality_stale_feed_evict_feedAge…`. These are today's three closes, all losses, net -0.0613 SOL.

The universal dead-feed eviction in Executor measured silence from the last tick. Time the app was not running counted as a dead feed, so the sell was decided before any current price was read and before the confirmed two-read startup hard-floor sweep could run.

## Change

`StaleFeedAnchor9508.feedAgeMs` measures silence from the latest of the last tick, the entry and `BotService.botStartTimeMs`. A restored position is repriced and handled by its ordinary stops, locks and the startup sweep. If its feed stays silent for ten minutes of the session it still evicts. Unknown ticks and an unset session start keep the previous rule. Nothing else in the eviction changes.

## Evidence and limits

`Aate9508StaleFeedAnchorTest` replays the three rows: the previous clock gives 349, 348 and 349 minutes; with the session start 24 s before the sell it gives 24 s. The capture holds no price for those coins after 11:18, so whether holding them would have done better cannot be measured. The six-hour outage and the 9504 LOW_MEMORY kills are separate open items.
