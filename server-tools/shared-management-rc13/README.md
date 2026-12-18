## RC33 生产状态（2026-12-18）
服务端已由用户在 VPS 完成正式激活：RC32 不可变镜像 `sha256:4edc9a69f1a23f4a449f198048cf4414d5a266fd88a150fdfbed6308fd62cd4e`，RC33 两个运行开关和持久激活标记已开启，旧库结构与旧结算保留。所有正常账本所有者均可参与，仍须明确邀请及同意；共享库存由采购关系派生，导入门开启。旧独立库存授权不再使用，旧共享营业复制、直接结算路径保持关闭。激活后不得重置标记或回滚旧镜像；仅允许 RC33 专用向前恢复。以下 RC13–RC24 源码与审查记录属于开发历史，不是线上镜像的可重建发布包，不可直接部署。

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

## RC17 direct-module recovery and closed legacy boundary (server-only)
The user's supplemental upload failed; no new RC16 supplement was available
in the saved files. Reconstructed 40 direct_v115 sources from the saved
V115 CLOSED-RELEASE-PREP embedded exact accepted source, HISTORY-COMPAT-CLOSED-
DEPLOY, RC5E DISPLAY RELEASE FIX1, and RC1B CLOSED RELEASE in order. The original
accepted ZIP SHA, all archive manifests, and all three update preimage chains
matched. V115 LEGACY SETTLEMENT ROLLBACK RC1 is configuration-only for this
module; it does not replace direct source files. Reproduction:
`python reconstruct_archived_direct_rc17.py ARCHIVES_DIR NEW_SOURCE_DIR`.
Do not treat the reconstructed bytes or archived rollback intent as a live
image proof. The 40-file expected manifest is pinned; on an actual image
`python native_integration_rc17.py /app --check-runtime` compares 168 captured
native source hashes, 40 reconstructed direct source hashes, exact direct
Python file set, and sanitised closed direct flags. The enclosing runner must
also independently pin the RC12 immutable image and runtime environment.
No file upload or full supplementary export is needed to run that preflight.

All 26 recovered direct HTTP routes pass through the existing run() wrapper.
Only /mode has the old non-financial read-only exemption. RC17 changes just
that wrapper: original direct gate still checks first; after management's
durable native latch is activated, accidental reopening of obsolete direct
operations yields 404 or latch failure, never a direct financial read/write.
The ordinary legacy settlement table, finance functions and /mode read are
unchanged. The runtime preflight also insists all nine known direct flags and
any unknown direct flag remain off. There is no direct worker call in captured
main or native routers. Keep direct mode disabled as in the approved rollback.

`python native_integration_rc17.py RC16_CAPTURE RECONSTRUCTED_SOURCE NEW_REVIEW_DIR`
builds the 13 exact-source review patches (12 captured, 1 archived). This is
still review-only, no main mount, no new DDL execution, no gate activation.
43 local policy/HTTP-double/AST tests pass including direct wrapper tests:
set `RC17_RECONSTRUCTED_SOURCE` to the recovered root to run them. Actual live
source equality, complete native legacy-reference coverage and real PG/
lifespan/concurrency acceptance remain outstanding.

## RC18 transaction boundaries (server-only review)
- Add a durable activation timestamp to the not-yet-applied RC15 latch DDL.
  After activation EVERY new ACTIVE grant (including implicit reverse
  directions with no offer) must have its matching current term. Pre-activation
  native grants retain old behavior. The historical-period SQL and advisory
  grant projections also reject a post-activation period missing its term.
  The activation timestamp must be set together with activated=true in a
  future separately guarded activation transaction; no activation is supplied.
- Native bilateral invite/accept validate the native trigger's transaction day
  after obtaining locks and before completion; the offer uses statement time,
  and is re-read after both direction/term/edit writes. Expiry or day crossover
  rolls back everything. Legacy single-direction acceptance also requires
  the same operating day at term verification.
- Settings resume dates are sampled after the ordered native owner lock;
  a day rollover inside the mutation raises 409 and the outer transaction
  rolls back. Original CAS and existing personal data paths are unchanged.
- At managed activation, old V108 mapping and dispatch capability fail closed.
  Their consumers (manual/status/cancel, legacy referenced own-edit and
  adjacent propagation) cannot start the retired copy/calculation workflow.
  Ordinary native own-edit classification remains available. This intentionally
  does NOT restore deprecated reference/copy settlement behavior. Explicit
  revoke/leave/decline of business sharing remain available.
- The runtime preflight requires the prior rollback's V96/V108/V109/V112
  reference gates and direct V115 gates closed; it refuses rather than writes
  config. This is a preflight, not complete V96 native route coverage.
- The same 168 captured + 40 reconstructed direct hashes produce 15 reviewed
  native patches (14 captured plus one direct wrapper); all other native
  functions, routes, main, finance algorithms are unchanged. 48 local policy,
  HTTP-double and AST tests passed. Actual PostgreSQL, live direct source
  equivalence, all alternate legacy routes and full lifespan remain unproven.
  No production release, schema changes, grant writes or main mount.
