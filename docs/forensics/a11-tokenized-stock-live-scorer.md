# A11 TokenizedStocks LIVE unified scorer
Base 97e6046. The actual stock unified scorer callback runs after a boolean close response,
but the caller discarded the receipt and still graded unrealized mark return. A failed close
already returned without grading. The symbol-only entry lookup could also borrow another
position or book's snapshot. Preserve the original scorer asset key and use a position/book
key only for the snapshot. Stay on existing PAPER mark grading after accepted PAPER close.

The TokenizedStocks LIVE result can grade only after a newly applied canonical terminal
settlement with a signature, same ID/LIVE STOCK desk and original entry lineage, an actual
negative receipt delta exactly equal to the residual quantity on the original mint, and
booked proceeds matching that transaction. Use after-cost whole-position return including
prior partials. No fallback grade for already-closed, partial or unavailable evidence. An
unconfirmed close retains its snapshot; an accepted close with insufficient evidence discards
it without grading. The AAPLx fixture uses the code's registry mint, not a real fill.

Commodities was inspected but not changed: its scorer labels before LIVE submission and
the actual commodity enum symbols do not match the registered gold routes, so no normal
positive route was established from source. The stock hold optimizer, secondary learning
and separate CanonicalPublishHelper mark-based emission are not repaired by this patch.
Execution/order/risk acceptance and all trading controls remain unchanged. Host tests
exercise the real witness and exact position economics and inspect the call-site handoff,
not Android integration or provider behavior.
