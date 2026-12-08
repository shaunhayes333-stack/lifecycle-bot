# Live confidence restore and checkpoint ownership

## Confirmed defects

The actual LIVE compound-size authority, `LiveConfidence8296`, set its loaded flag before reading or validating its durable book. A tracked SQL read failure was already protected against overwrite by LearningPersistence, but the confidence owner never retried. Successfully read malformed JSON could be overwritten by the next close; partial decode could publish a good prefix of an invalid book. A write failure left no dirty retry obligation.

Closes delivered before persistence was ready were applied to an empty pool and then their aggregate was added to the restored pool. Because a loss floors the pool at zero, this loses an early loss: saved 0.10 SOL, then an early −0.02 close restored as 0.10 instead of 0.08. A queued duplicate of a saved close could also contribute twice.

## Repair

The existing owner retains verified terminal closes by exact position ID and delivery order until the previous book is fully readable. It validates every retained row and ID before publishing the restored state, then replays the deferred closes on that state, excluding IDs anywhere in the restored ID set. Equal event clocks preserve delivery order. A failed read/decode remains read-only and retries at a one-minute cadence during ordinary reads. Failed verified checkpoint writes keep a dirty obligation for retry. The live multiplier stays at 1.0 while its pool is unavailable; recent-lane reads keep their existing canonical-bus fallback. No compounding policy, learning eligibility, position amount, or risk threshold changes.

## Verification and boundaries

Eighteen new fault/ownership tests and four unchanged compound-policy tests pass on the complete actual owner in separate production/test JVM modules. Six fresh-JVM scenarios compare exact frozen and repaired owners: early loss, pre-ready duplicate, failed read retry, malformed bytes, invalid late row, and failed checkpoint retry. All six fail on the frozen owner and pass on the repaired owner. Persistence and canonical-bus I/O are explicit test boundaries; JSON parsing, pool arithmetic, restore, dedup and owner locking use production code. The source and log hashes are in the JSON receipt.

The earlier 400-ID retained dedup policy and full historical startup replay are a separate unresolved ownership question. This restore patch does not establish exactly-once accounting for evicted older IDs. Exact Android integration and fresh phone observations remain necessary. The observed zero live pool in the supplied data is not proof of a restore failure, and these code results do not establish positive live returns.
