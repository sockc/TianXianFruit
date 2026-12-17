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

## RC5 – archived native admission wiring (RC15)
- `native_business_patch.py` accepts only the exact SHA-256 of the three Library V107
  native router files. The generated overlay preserves the native route table and
  existing finance functions; it is *review only*, contains no main/router mount or
  activation command, and explicitly reports `fully_enforced=false`.
- Current and historical snapshots, historical day checks, native edit admission
  and edit-result lookup enforce both owner identities, both business masters, the
  current direction's term, and the per-date fence. Expired prior terms also clip
  their own historical acceptance intervals after re-invitation. Reads use the same
  SQL statement as the data; edit/replay checks execute under native ordered locks.
- Legacy ACCEPT for RC14 offers is rejected; a pre-RC14 pending invitation may be
  accepted single-direction under the master checks, binding a 365-day term after
  the exact V107 trigger in the same transaction. Legacy INVITE requires a new
  client after activation. DECLINE/REVOKE/LEAVE retain their native paths.
- The new activation latch prevents flag-off fallback or a reset latch with
  management rows. It is initially false, and no activation operation is supplied.
  Only after complete native coverage may the new API use an active latch.
- PAUSED/EXPIRED projections retain relationship revision but remove edit/history
  permissions; active new-term grants include an exact UTC expiry for offline
  display enforcement by the new Android client. Existing no-term grants are unchanged.
- Resume-date fence is intentionally conservative: after resuming, dates before
  the latest relevant resume day are hidden (including potentially previously
  authorized dates). Precisely preserving dates before every pause requires a
  separately verified pause-period model. Old offline clients cannot retroactively
  enforce a new clock field until they reconnect.
- The archived patch is not proof of the live image. `capture-native-source.sh`
  reads the exact RC12 running image's Python route/source files, includes a
  SHA-256 list and the image identity, and makes no DB query, environment dump,
  configuration write, or container change. Exact image mismatch stops the script.
  Use that source-only archive to finish all route coverage. No DDL or gate change.

## RC6 – exact native running-image integration review (RC16)
The uploaded RC12 native capture matches the immutable RC7 image
`sha256:a3a491de45ade1ed369b95735c8a605e084915d1b09de971381438ed204c558c`.
`native_source_manifest_rc16.json` anchors all 168 captured Python source files.
Unlike RC5 archived overlays, the generator patches 12 exact running-image
files, preserving existing route decorators and all unrelated native functions.
Run `python native_integration_rc16.py CAPTURE_DIR NEW_REVIEW_DIR` and
`python verify_native_integration_rc16.py CAPTURE_DIR`. The output is review-only.

- Both purchase masters and exact owner-bound direct invitation now gate the
  native daily view, pending completion/edit/deletion, completed purchase
  actions, payer/product/auto-import scope and work hints; original transactions
  and financial writers remain in situ. Old v79 reads/writes use the same pair
  check; after activation old unbound v71 acceptance requires a current client.
  Previously accepted unbound invitations require book binding. Existing expiry
  values and original receipts are not rewritten. Newly invited periods are
  365 operating days, ending at Shanghai 05:00.
- Stock snapshot uses purchase-derived grants inside its existing read-only
  repeatable-read transaction. Reverse buyer mapping is not a stock prerequisite.
  Old independent grant management and import routes retire only in managed
  mode; new import decision must still respect the import gate. No fallback from
  unresolved shared scope to personal stock. Original stock reader is reused.
- Both business masters/term/history admission use exact running-image source;
  native source proof and reconcile read are additionally guarded; finance
  functions are unchanged. Latest resume date conservatively fences older days.
- New bilateral/settings/import router binding is prepared, not mounted, with
  FULL_NATIVE_COVERAGE fixed false. Existing main.py is not changed. The capture
  lacks app/direct_v115 and several non-router runtime modules. Direct route
  gates and legacy reference/replay admission, exact schema, actual PostgreSQL
  auth/transaction/locking and full-lifespan tests remain REQUIRED before mount.
  No activation, deployment, grants, production DDL or data changes.
- Local: 36 policy/HTTP-double tests and exact source overlay checks passed;
  no PostgreSQL or full native startup claimed.
