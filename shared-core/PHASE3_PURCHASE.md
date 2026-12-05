# Phase 3: ordinary purchase local-first candidate

Baseline remains Android 1.4.7.147 / iOS Build 146 / Server 1.0.69. Isolated code only. Phase 1 and Phase 2 JVM and iOS CI completed successfully before this change.

## Source findings
- Android AppDatabase.kt 6641–6784: add order/items and invalidate derived profit/settlement in one SQLite transaction. Total = sum of input line totals; item price = total/quantity, not a new rounded calculation.
- 6785–7003: update preserves order identity, tombstones old items and creates new items; invalidates old and new dates.
- 7004–7127: delete may restore linked plan items and collaboration, tombstone order/items/activity, refresh plan, invalidate derived rows.
- 11925–11994: paid daily settlement (sum settled_amount > 0.005) is not deleted; profit rows separately invalidated. The new shared route is intentionally stricter: any saved finance, cutoff, actual payment, plan/inventory linkage, or missing evidence cannot enter ordinary queue.
- iOS LedgerViewModel.swift 1294 onward: existing ordinary queue calls forceFull refresh, checks master identities, reconciliation, capabilities, reserves exact proposal, submits and verifies readback; original unknown operation is looked up. Keep all current server checks; never translate generic row writes directly to the atomic APIs.
- Current 409 reason for actual affected records remains unverified.

## Implemented
PurchaseIntent validates ordinary create/edit/delete shape, exact numeric identities, totals, source and destination dates, known master dependencies and finance evidence. It does not authorize cloud writes. It does not generate child identities or reproduce full Android validation. Zero cost is allowed; no cost inference for total-only products.
PurchaseDispatch is a conservative state machine. Reservation must be durable before the live worker sends the original request once; after restart RESERVED/UNKNOWN => original lookup only. A 409 is not automatically a verified rejection: server contract must prove no commit and identify the original operation. Rejected input remains available; no automatic rebase or replay.
prototype/purchase_journal.sql + tests exercise SQLite atomic persistence, rollback, account/book isolation, immutable intent, restart, rejection and confirmation boundaries. This is a sandbox schema, not the iOS cache or Android DB; receipt/readback assertions in the state machine are caller obligations, not proof of actual server responses. Same-order unresolved edits are intentionally serialized; different orders can queue independently.

## Next integration gate
Implement platform repository interfaces and transactional adapters, with evidence taken from authoritative snapshot/permissions and current exact versions. Preserve durable base and projected values separately; projection must be clearly pending and excluded from authoritative settlement. Prove scoped snapshot completeness and protected date/plan/cost associations before dispatch, revalidate at server. Test same-day independent orders, delayed response, crash between reserve and POST, 409 with no data loss, no double submission, old/new date finance protection, delete rollback and permission revocation. Do not send a new POST for an unresolved original request. No actual iOS integration, APK/IPA builds, release, gate changes or server migration this phase.
