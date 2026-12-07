# 9325 — bounded major-tape refresh and observed candle input

The full T01/T02/C12/C13 review found two residual defects in the existing MajorTape owner.

A queued or running refresh was protected only by its request timestamp. Once its five-minute candle or fifteen-minute derivatives interval expired, repeated readers could enqueue more copies behind the same slow single worker. Concurrent readers also had a separate read/write claim. Rejected submissions retained a request timestamp even though no work had started. The owner now atomically claims one outstanding refresh per symbol and source family, releases it after the request, and clears a failed submission's timestamp. Its worker, provider URLs, cooldowns, source freshness, universe and trading predicates are unchanged. The pending work is bounded by the existing 36-symbol universe and two source families.

The candle parser also accepted positive infinity, OHLC values outside the supplied range, negative total volume and impossible buyer volume. It now requires finite valid OHLC and finite nonnegative volume. Optional buyer volume that is missing, nonfinite, negative or above total volume remains unknown (`NaN`); the valid price candle remains available to price-only strategies. Observed zero buying is preserved as zero. No missing feed is manufactured as a neutral measured value.

## Verification and limits

The actual owner and MajorSetups compile in a separate production module. All 23 focused methods pass: ten retained source-clock/OI contracts, six observed-candle cases and seven submission-lifecycle cases. The exact frozen parser fails four of the six new parser cases. A separate controlled-executor probe retains the actual old/new refresh method bodies and substitutes only the external executor initializer; the old owner queues three duplicate candle/derivative jobs and suppresses a legitimate retry after rejection, failing all three cases. The repaired owner passes all three. Sources, boundary descriptions and log hashes are in the JSON receipt.

Fourteen retained market strategy/model tests also pass against the current unchanged owners: Forex session/DST and setup clock, observed feed values, explicit unavailable macro inputs, specialist stop/target contracts and Perps/Crypto strategy requirements. The bank does not supply a current per-symbol live trade chain for every enabled desk. These source and host results do not prove provider availability, complete phone signal coverage, lower phone GC, or profitable trading. Original operational acceptance remains required.
