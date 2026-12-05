# Phase 6 — Existing app ordinary purchase integration

Phase 5 complete JVM/macOS native CI: run 47568994470. Changes in this phase are on the independent development branch; main and releases unchanged.

## Protocol decision
The real API returns server-assigned order_sync_id and item_sync_ids, not the draft UUID or a local synthetic order ID. Phase 4 lab storage and Phase 5 mock transport therefore must not become a second active outbox or invent identity mappings. Keep the existing PurchaseWorkspaceStore as the sole actual dispatcher. Port the tested transaction/first-dispatch principles into that store and actual app path. No KMP framework linkage or replacement of formal database schema is claimed in this phase.

## Actual changes
- PurchaseWorkspaceStore.saveUnreserved: full SQLite synchronous durability, BEGIN IMMEDIATE, assert no reserved operation, persist draft and upload intent, commit or rollback. Existing save API remains for other flows.
- PurchaseWorkspaceStore.reserveFresh: only ordinary create_purchase, matching original durable draft, scope and no plan sources; check no earlier attempt and reserve proposal inside one transaction. A previous reservation cannot be mistaken for authority to POST.
- PurchaseWorkspaceView: existing editor saves through saveUnreserved, returns locally after persistence. Existing background scheduling and history display preserved.
- LedgerViewModel.syncLocalPurchase: ordinary create uses reserveFresh, plan completion retains previous reservation flow. Existing full cloud preflight, capability checks, duplicate reconciliation, original-operation lookup, typed receipt and readback verification remain. No new endpoints or generic push; dated-rule and protected historical flows remain unchanged.
- Tests: real workspace file database, two connections, second reservation rejected, reserved draft cannot be overwritten, missing or stale original draft cannot reserve; static path regression.

## Limits
This is the first real iOS app integration of the transaction protection principles. It does not yet use the Phase 5 mock worker as the live network transport or link the KMP framework. Existing automatic sync is still scheduled by LedgerViewModel. No real cloud request, device test or release in this phase. Existing CI will build a candidate IPA and run iOS tests; the unchanged version metadata denotes development baseline, not a new official release. No Android build requested.

## Next
After app CI passes, reduce ordinary preflight latency without removing source/version/finance checks; verify immediate save UI and independent orders in a test book. Finish real ID mapping/canonical field parity before connecting KMP framework, then reuse the actual transaction boundary for ordinary business, history display and protected corrections. Never regenerate historical allocation or transfer records. Server unchanged.