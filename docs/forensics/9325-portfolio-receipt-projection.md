# Verified receipts reconcile the auxiliary restart checkpoint

`PortfolioStore6405.appendEvent` retained verified BUY/SELL receipts, but did not update its `paper_position` checkpoint after a sale. The BUY path always wrote `sold_raw=0`. At startup, `AATEApp` restored every terminal-null row into `CheckpointRecoveryAuthority6405`, the generation bridge and the integer quantity guard. A sold historical lot could therefore reappear in that auxiliary state. A late BUY callback could also replace its consumed checkpoint.

## Change

The existing store now folds recorded verified receipts into the same wallet, full mint and generation. A single distinct BUY must match the original integer quantity and lamport basis. Positive SELL raw quantities are summed only after receipt identity checks. Duplicate receipts count once; conflicting identities, missing original basis, malformed quantities, missing signature identity and excessive total sold quantity leave the prior checkpoint unchanged. PAPER rows are unchanged, and their intentionally inapplicable projection markers are cleared without changing their economics.

A full verified quantity consumption marks only this auxiliary checkpoint terminal. A partial sale updates its consumed raw without inventing a terminal outcome. Existing consumed raw and terminal state never decrease. The verified receipt commits first. An additive schema-v2 pending-projection row records the deferred work, and checkpoint reconciliation runs in a separate transaction. A checkpoint failure leaves the original receipt and pending marker intact. Even a marker-storage failure cannot roll back the receipt; the ordinary startup scan independently folds all open rows. No failed checkpoint is published as closed. A late BUY upsert preserves the earlier consumed quantity and terminal marker, and a conflicting original basis is refused.

Startup reads the open checkpoints and their receipt rows in two cursors, reconciles them in one transaction, and returns only the resulting open rows. Events remain append-only and historical position rows are retained. The generation bridge now keeps the latest positive generation so older startup rows cannot replace a newer live entry.

The receipt timestamp is the local insertion clock. It is **not** a chain execution ordering witness: a verified SELL callback may arrive before a delayed BUY callback. The fold therefore uses exact lot identity and integer basis, not insertion order, to establish ownership. Historical signature prefixes are supported as retained receipt identities, with conflicts refused. The four production receipt producers now retain the complete signature for future rows.

## Scope

This store is an auxiliary projection. It does not supply the canonical capital or slot counts. The repaired path does not create canonical closes, realized PnL, wallet balances, fee assessments or learner outcomes, and it does not bypass balance proof. An auxiliary mismatch alone cannot prove a current wallet holding or a currently missed profitable exit.

## Verification

Fourteen tests cover full/partial consumption, duplicate prefixes and full signatures, conflicts, exact wallet/mint/generation, original basis, invalid/oversized receipts, out-of-order callbacks, late BUY preservation, PAPER exclusion and older generation rejection.

Seven independent whole-owner probes exercise full close, partial, late BUY, checkpoint write failure, retry-marker write failure, legacy startup and generation restore. They compile the actual frozen/repaired `PortfolioStore6405` and `PositionGenerationBridge6405` and run their SQL against real host SQLite through an explicit Android API/JDBC adapter. The frozen owner fails all seven; the repaired owner passes all seven. The fault controls prove the exact original receipt survives, the prior checkpoint stays open, and ordinary read/restore later consumes it exactly once. The full private bank was separately replayed through the actual repaired owner against a copy, with no change to its original data or historical row counts.

A separate actual-store PAPER control verifies that recording a receipt retains the event while clearing its inapplicable projection marker and preserving the PAPER quantity/terminal fields.

This is host SQLite and owner behavior evidence. Android device WAL/process lifecycle, current canonical inventory reconciliation and profitable trading remain distinct acceptance evidence.
