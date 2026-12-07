# Preserve remembered highs across storage failures

Audit N87 concerns `TopMemory9031`, the persistent second-highest-minute price/cap book used by the existing dead-runner guard. The original restore swallowed read exceptions and unconditionally set `loaded=true`. It also accepted a failed store read returned as null and silently skipped malformed rows. A later save could therefore replace remembered highs with an empty or incomplete book. Separately, the save worker cleared `dirty` before an unverified storage call, so a refused or failed write could be treated as complete.

The existing owner now checks the store's read-failure flag and validates the entire restored book before publication. Read errors, malformed rows, duplicate identities, invalid/nonfinite values and books beyond the existing 6,000-row maximum leave restore unready and writes held. Missing/empty valid stores remain supported. Read work happens outside the live-book monitor; publication and the merge of accepted pre-ready observations happen under that monitor. Confirmed first/second highs from both books survive. Combining summaries does not invent proof of two distinct minutes that neither summary independently contains.

Saves use the existing synchronous verified learning transaction. One queued/running claim owns the write, including a submitter that throws after the worker begins. A failed submit cancels only its unstarted task. Dirty state clears only after success and only when the captured revision is still current. A new observation during an older write remains dirty for a later save. Failed attempts retry on subsequent observations after five seconds; successful saves retain the existing five-minute cadence. No extra unbounded retry worker is introduced.

The pure minute update, both-price-and-cap dead rule, ratio, book maximum and trading gates remain unchanged. This repair preserves evidence across failures; it cannot supply an unread prior high before recovery.

## Verification

The complete actual owner passes 16 methods: 11 new committed persistence/concurrency tests, the unchanged historical two-minute/both-side/round-trip test, and four identical counterfactual cases also run against the frozen original owner. The frozen owner fails all four counterfactual cases: thrown read, null read flagged failed, malformed suffix after a valid prefix, and unsuccessful storage write clearing dirty.

New tests additionally cover genuine empty stores, exact maximum-size restore, over-budget refusal, pre-ready same-mint merging, failed write retry, enqueue-then-throw cancellation, writer exceptions, newer revision during save, blocked reads without live-book stalls, and a submit failure after worker start. The learning-store/worker transport is a controlled boundary; these are actual-owner behavior tests, not a claim of full Android SQLite integration.

The supplied 682,556-character, 6,000-row book is valid. The changed owner's strict load restores it with an exact text round trip and zero writes. Its digest is recorded in the [receipt](9327-top-memory-persistence.json); no private rows are committed. The available logs do not prove a storage failure caused the latest phone's late or losing entries. Exact integrated Android restart and runtime gates remain required.
