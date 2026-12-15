# 5.0.9551: restore the Android verifier budget

9550 main af8e8051208e9c8874eda7ed5b545278efb42cca failed before its signed
APK build. The FinalDecisionGate scanner found 392 declarations against 391.
The unchanged second oversized-method scanner also rejects its 23-token
growth over the pinned evaluate budget.

Remove the redundant side local, and move Helius degradation telemetry into
a small helper. It retains the same check, soft route shape, tags and
forensic message; the verifier limits are unchanged. The 9550 candidate
generation, pre-assessment feature revision, receipt-aware cache identity
and token sizing changes remain. This patch does not add the parallel
scratch-history, exact probe, freshness or requote candidates. No trading
settings, limits or orders change.

Both source verifier guards must pass. Signed Android build, upgrade and
exact runtime smoke are separate acceptance requirements; 9550 never
produced an accepted APK from the failed run.
