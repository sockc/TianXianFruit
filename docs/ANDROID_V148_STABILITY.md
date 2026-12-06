# Android V1.4.7.148 development candidate

First implementation checkpoint, not a release. Scope is Android only; do not modify settlement algorithms, transfer rules, server or iOS. Base: ade7d1f43f4d15d4faada1cfc57bcb689b7375ed.

Implemented: bounded transport retry with account check; honest manual-conflict status; collaboration polling through shared scheduler (30s), no duplicate post-edit refresh; customer overview calculation and receipt sorting off main thread with keyed results; home inventory-profit lookup off main thread. Existing 200-row display paging remains (database paging is not yet implemented).

Remaining before release: record/dependency-level conflict isolation (keep V64/financial protection and batch deletion guard), module-specific invalidation, database receipt pagination and location comparison improvements, overnight and inventory cross-device audit, entry UI review and complete regression. Do not treat this checkpoint as acceptance. No server or iOS edits.

## RC2 checkpoint
- Separate status notifications and book/module refresh generations. Only narrowly known customer/weather/inventory/retail events use selective invalidation; unknown tables, uploaded records, finance corrections, manual conflicts and backfills keep full refresh. Customer bridge may reconcile overnight data without new events, so it remains a conservative customer/business invalidation. More-page content is deliberately grouped, not separately scoped.
- Retail-only manual conflict permits authorized plan UPSERTs only; finance, ordinary business and destructive operations remain blocked, and generic pull/cursor/bulk-delete rules are unchanged. This is a narrow isolation pilot, not general record-level conflict isolation.
- Manual collaboration refresh now notifies dependent pages without re-queuing the sync. Added JVM policy tests. CI and real device verification remain pending.
