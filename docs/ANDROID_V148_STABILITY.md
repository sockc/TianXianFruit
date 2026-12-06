# Android V1.4.7.148 development candidate

First implementation checkpoint, not a release. Scope is Android only; do not modify settlement algorithms, transfer rules, server or iOS. Base: ade7d1f43f4d15d4faada1cfc57bcb689b7375ed.

Implemented: bounded transport retry with account check; honest manual-conflict status; collaboration polling through shared scheduler (30s), no duplicate post-edit refresh; customer overview calculation and receipt sorting off main thread with keyed results; home inventory-profit lookup off main thread. Existing 200-row display paging remains (database paging is not yet implemented).

Remaining before release: record/dependency-level conflict isolation (keep V64/financial protection and batch deletion guard), module-specific invalidation, database receipt pagination and location comparison improvements, overnight and inventory cross-device audit, entry UI review and complete regression. Do not treat this checkpoint as acceptance. No server or iOS edits.

## RC2 checkpoint
- Separate status notifications and book/module refresh generations. Only narrowly known customer/weather/inventory/retail events use selective invalidation; unknown tables, uploaded records, finance corrections, manual conflicts and backfills keep full refresh. Customer bridge may reconcile overnight data without new events, so it remains a conservative customer/business invalidation. More-page content is deliberately grouped, not separately scoped.
- Retail-only manual conflict permits authorized plan UPSERTs only; finance, ordinary business and destructive operations remain blocked, and generic pull/cursor/bulk-delete rules are unchanged. This is a narrow isolation pilot, not general record-level conflict isolation.
- Manual collaboration refresh now notifies dependent pages without re-queuing the sync. Added JVM policy tests. CI and real device verification remain pending.

## RC3 checkpoint
RC2 CI: 93 Python checks, 3 documentation consistency failures; Gradle skipped. Candidate docs aligned without disabling tests. Inventory edit evidence is checked inside the write transaction; focus loss without editing no longer creates a write; date changes reset the asynchronous cost result. Overnight natural deletion preserves unrelated raw JSON fields and serializes local preference mutations. Position comparison moves existing analyzers off composition thread. General conflict isolation and DB receipt paging remain open. No settlement formula changes; CI/device acceptance pending.

## RC4 checkpoint
RC3 Python run: 91/93 passed, two legacy source-contract tests errored because saveNatural's signature changed; restore the original block-body signature with synchronized contents, without weakening tests. Purchase number input preserves IME selection/caret rather than deleting matching digits; keyboard Next is enabled only on selected entry fields. Business incomplete numeric inputs rejected before existing calculations. Homepage trend/ranking and receipt filtering moved off main thread. Display pagination remains in-memory (not database paging). No server/iOS/settlement algorithm changes. Full Gradle and real device acceptance pending.

## RC5 checkpoint
RC4 Python 93/93 passed, Kotlin compile failed in CustomerAnalysisUi due to missing effect block delimiters. Fix both. Replace global pending boolean with account/server/book queue, coalescing repeated requests and avoiding a delayed retry blocking another ready ledger. Session identity checked again at entry to ordinary sync; existing authorization/finance protections retained. Add queue JVM tests. Receipt list now indexed lazy display with filter-keyed page size; not SQL-level pagination. Position comparison no longer falls back to smart report while custom calculation is pending. CI and device acceptance remain required.

## RC5.1 build correction
RC5 Python checks: 92/93 passed; the single failing scroll contract requires the existing keyed LazyColumn `visible.take(pageSize)` structure. Restore that structure rather than changing the regression test. Retain background sorting/filtering, filter-keyed page size and other RC5 changes. Gradle was skipped on RC5; verification still required.

## RC6 safety review
RC5.1 CI 47689191446 succeeded (Python, Gradle unit tests, lint, debug APK). Tighten manual-conflict gate to original fail-closed ledger push: no plan-only exception for retail conflicts without proven dependency closure. Preserve independent book queue and ordinary pull/customer paths. Include settlement/plan in conservative source invalidation and reread session metadata; publish idle status for all touched books. Clear queued work on explicit login/logout. Inventory save only explicitly edited rows, initialize both quantities from visible authoritative item on first edit, preserve transaction evidence and removed drafts. No schema or settlement algorithm changes. Existing conflict and refresh tests strengthened to reflect tighter contract. RC6 CI and physical device acceptance still required; same-account in-flight account transition and broader conflict isolation are not claimed fully verified.
