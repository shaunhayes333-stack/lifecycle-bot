# A13 — Wallet-owned warm exit evidence (partial)

Baseline `58f6201`; original A13 in [the audit index](aate-audit-closure-index.md).
The 8153 positive cache previously keyed by mint alone. A same-mint prewarm
from a different wallet could be reused or could overwrite a newer current
wallet's proof; the mint-only refresh timer could also suppress the new
wallet's read. SellLanding read that cache without a TTL and read the snapshot
map without matching its owner.

Both 8153 maps now use the exact owner and mint. Single-mint/prefetch input
validates the actual read against its originating wallet and requested mint,
and preserves its observation clock. Cached positives require an explicit
owner, no future read, and at most the unchanged 45s hot TTL. The normal
sell amount, precheck, planner, emergency readers and landing clamp use the
attempt wallet, and the balance snapshot is selected only with that owner.
Status-only consumers explicitly use the current wallet. Signed/unresolved
protections and the distinction between a missing balance and a proven zero
remain intact.

Local exact baseline Kotlin cache reproduces owner confusion (the switched
wallet's mint-only lookup returned the old wallet's raw 2000). Three focused
new tests passed against the full patched StopLatencyCore and source wiring,
including delayed completion of an old wallet's read after a new wallet
with raw 12 had been observed, missing owner, stale/future proof, and
post-signature invalidation. No Android artifact, provider requests, or orders.

**Open separately:** The 8288 canonical fallback/cached fallback is not a
wallet observation and still lacks established owner provenance. Its
canonical eligibility, last moving sell, frozen account and unresolved sell
logic are unchanged. 8368 still has a canonical branch when current wallet
observations are unavailable; this patch only constrains which positive
wallet evidence may contribute. Other historical caches and on-device
latency/route behavior are not asserted repaired.
