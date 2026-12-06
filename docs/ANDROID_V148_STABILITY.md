# Android V1.4.7.148 development candidate

First implementation checkpoint, not a release. Scope is Android only; do not modify settlement algorithms, transfer rules, server or iOS. Base: ade7d1f43f4d15d4faada1cfc57bcb689b7375ed.

Implemented: bounded transport retry with account check; honest manual-conflict status; collaboration polling through shared scheduler (30s), no duplicate post-edit refresh; customer overview calculation and receipt sorting off main thread with keyed results; home inventory-profit lookup off main thread. Existing 200-row display paging remains (database paging is not yet implemented).

Remaining before release: record/dependency-level conflict isolation (keep V64/financial protection and batch deletion guard), module-specific invalidation, database receipt pagination and location comparison improvements, overnight and inventory cross-device audit, entry UI review and complete regression. Do not treat this checkpoint as acceptance. No server or iOS edits.
