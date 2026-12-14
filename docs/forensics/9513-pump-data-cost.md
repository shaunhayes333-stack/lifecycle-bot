# 5.0.9513 pump.fun data per launch

Reference: 22:01 Brisbane capture of 5.0.9511 (044a48d, 460 s up), with the 13:51 (9507) and 20:49 (9510) captures for comparison. Owner, 14 December: "the pumped is insanely heavy on data. surely we can back door something and get tbe same data free and heaps less data heavy" and "its about fixing what we have and building on it at the same time. we have to lift everything".

## What one launch costs today

| Measure | 9507 (748 s) | 9510 (814 s) | 9511 (460 s) |
|---|---|---|---|
| Program tape MB / frames | 269 / 208,660 | 159 / 112,129 | 162 / 105,557 |
| Tape MB a minute | 26.2 | 13.2 | 16.9 |
| Logs frames with no event | 160,838 | n/a | 75,286 of 96,918 (78 %) |
| Launch creates heard (launchFacts8840) | n/a | n/a | 256 (about 33 a minute) |
| PumpPortal frames today (of 100,000) | 32,691 | 95,543 | 96,373 |
| Launch subscriptions skipped for budget | n/a | 1,441 | 1,388 |
| Helius credits this session | 40.9k | 125.6k | 30.3k (birth hydrator 17.8k) |

The day: 450,882 Helius credits by 22:01, getTransactionsForAddress 217.0k (2,170 calls at 100 credits) and the Enhanced transactions API 135.9k (1,359 calls). At 9511's pace one launch costs about 0.5 MB of program tape. The tape's own Helius credit charge is small (2 credits per 100 KB: about 2,900 credits for 145 MB); its cost is phone data. The credit cost is the 100-credit reads.

## Where the waste was

1. A launch skipped for PumpPortal's budget was also dropped by the free tape. `registerFreshLifecycle7420` returned at 80 % of the paid budget before writing the launch into `lifecycleMints7420`, and `caresAbout8354` (the tape's keep filter) reads that set. The launch's prints went to the pre-care buffer only.
2. 78 % of program-tape frames carry no event. `logsSubscribe` with the program mention delivers every successful transaction that lists the program, whether or not a pump.fun instruction emitted anything; 9420 already stops parsing them, but they are still downloaded.
3. The birth hydrator spends 100 credits on an oldest-first read for coins whose whole history fits on one short signature page.

## Changes

- Free care: `PumpDataCost9513.careLaunch9513` runs before the budget check; `caresAbout8354` includes it. Bounded at 512 launches, 6 minutes each.
- Event-authority mention, proven before use: every pump.fun instruction that emits an event lists the event authority `Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1` (pump IDL `event_authority`). A second `logsSubscribe` mentions it. For 3 minutes both run; the program mention feeds the tape and the event-authority frames are only counted. The event-authority mention takes over only with 300+ compared event signatures, at most 0.5 % missed and at most 80 % of the bytes. Otherwise nothing changes. The trial repeats every 6 hours, and on app start.
- Eventless sample: one in 64 fed frames without an event is named by its first pump.fun instruction (or NOT_INVOKED / TRUNCATED).
- Short birth page: one 200-row `getSignaturesForAddress` page (keyless rungs first) before the 100-credit `getTransactionsForAddress`; only a complete page with a timed oldest row ends the read, proven by the same InitializeMint check.
- Report: `pumpData9513[...]` with launches heard today per source and per-launch tape KB, Helius credits and PumpPortal frames.

## Not changed

PumpPortal's 0.10 SOL day cap, its per-launch cap and its 24-launch window; sizing (owned by the 9512 build); every gate. No key, endpoint or provider was added.

## Open until the next capture

The trial verdict (if the event authority misses events, the program mention stays), bytes a minute after adoption, launches heard per day, credits per launch, and what the eventless frames are.
