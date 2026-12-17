# RC13 – purchase-coupled inventory (development stage 2)
The live RC12 deployment remains untouched. This candidate derives inventory
read permission from direct accepted and book-bound native purchase invitations.
It has no independent inventory-grant writes. It
enforces both purchase masters, viewer's default-on stock-view setting,
server-owned book/account identities, current operating date (05:00 Shanghai),
expiry, and the latest accepted-date fence. No transitive grants.

The Python unit tests are policy tests only. The SQL adapter must be proven
against the exact running image; it was written from the V91/V92 native source.
Do not mount it or enable the import gate before native integration. Settings
must be durably server-owned, CAS-protected and checked by all native purchase,
automatic import, and shared-business routes (including old clients). A missing
settings snapshot is rejected; default settings are only appropriate for an
owner whose absence from a valid settings table is confirmed. Existing
invitation expiry and purchase/accounting history must not be altered.
Existing independent inventory grants have no effect on coupled authorization.

RC2 adds an additive, owner-bound durable settings table, CAS settings store,
resume-day fences, a stock scope adapter reading native purchase invitations,
and an authenticated but deliberately unmounted settings router. It only
advertises a contract when the caller proves complete native enforcement.
No migration or production data change has occurred.

Source provenance: the Library V93 production candidate includes the native
purchase_collab_v82.py (sha256 0a814c2488e83159c560afde846ce978f7107fe543b27ee871d23e8d55e176bb).
The V92 import transaction candidate matches the RC7 source preflight hash
135f9c4f74ff758599cb0bcdf8dca7e891f5393939001e4afc147399c899a69b.
V107/V112 and V115 historical/release packages contain native business overlays.
The V93 completed-route candidate/production-transform hash differs from the
RC7 live source anchor, so do not falsely assume a complete live baseline.
Next: reconcile archived updates, guard all native routes and historical gaps
(including older clients and automatic import), mount only after isolated PG
tests, then finish unified entry and shared-reference import.

## RC3
- New unmounted replacement stock API and authenticated inventory-import decision
  use the exact RC7 quantity readers in one repeatable-read read-only transaction.
- Native unresolved accepted memberships block import, including unbound legacy
  relationships. Paused peers are excluded; if no effective sharing remains,
  personal mode is permitted. No independent grants are read or written.
- New contract only advertises with explicit full-native-enforcement proof;
  import requires stock and import gates. Old grant and import routes retire
  only when this replacement is mounted. No production change.
- Local policy and HTTP test-double checks passed; not actual PostgreSQL,
  full native gate integration or Android device testing.

## RC4 – one invitation, explicit bilateral business grant
New additive offer/term schema and unmounted bilateral API derive grants from
existing native book-owner locks, revision CAS, and V107 history trigger.
Sender edit consent is pending until accept. Receiver defaults to reciprocal
sharing in the new client, but may explicitly accept only. Existing ACTIVE
reverse grants keep their exact state, revision, history and edit permission.
New ACTIVE directions are written together with their term and optional
native edit consent in one transaction; no business or finance record writes.
New terms are 365 days from acceptance; existing grants have no new expiry.

Activation remains prohibited until exact current native application source,
schema and trigger are proven. Wire the legacy ACCEPT guard under the native
pair lock; add expiry/term and master-setting enforcement to all native
read/edit/history/reference/replay paths, including old clients; reconcile
expired grant presentation and renewal; then run real isolated PostgreSQL
and full-route/lifespan acceptance. The injected fully_enforced callback must
remain false until this is done. No production DDL or gate change in RC4.
Local policy/HTTP fixture tests include failure after the second-direction
write and rollback, but do not substitute for real PostgreSQL.
