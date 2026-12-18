## RC33 生产状态（2026-12-18）
服务端已由用户在 VPS 完成正式激活：RC32 不可变镜像 `sha256:4edc9a69f1a23f4a449f198048cf4414d5a266fd88a150fdfbed6308fd62cd4e`，RC33 两个运行开关和持久激活标记已开启，旧库结构与旧结算保留。所有正常账本所有者均可参与，仍须明确邀请及同意；共享库存由采购关系派生，导入门开启。旧独立库存授权不再使用，旧共享营业复制、直接结算路径保持关闭。激活后不得重置标记或回滚旧镜像；仅允许 RC33 专用向前恢复。以下 RC13–RC24 源码与审查记录属于开发历史，不是线上镜像的可重建发布包，不可直接部署。

# Shared management RC22 Android integration

RC19/RC20/RC21 native PostgreSQL acceptance passed in the user's supplied VPS
logs. Those runs remained isolated; the production management API is not yet
mounted or activated. RC22 does not activate it.

This Android change consumes the existing RC20 management payload:
- Keep the owner's saved purchase-import preference separate from whether
  shared purchase is currently enabled. Refresh that metadata after a master
  switch changes. Only a true server contract advertises the new state.
- Within the existing per-source payer section, show the owner ledger's
  assigned buyer and change it via the RC20 grant-revision CAS endpoint.
  The opposite direction's assignment and actual payer mappings stay separate.
- Strictly decode both identities, revisions and boolean fields. A malformed
  managed response is an error, never an implicit permission or legacy fallback.
- On an uncertain buyer write, refresh reads and the daily scope; do not replay
  the POST. Existing purchase/settlement algorithms and invitation positioning
  remain unchanged. Existing date-under-header invitations and annual bilateral
  business invitation UI were already present on this development branch.

Validation: 39 local existing Python source regression checks passed. Five
new Kotlin JSON-contract tests are included for Android CI. No local Android
SDK/Gradle compiler was available. CI build, lint, JVM tests and phone UI
validation must be checked before release. Full monetary/overnight business
regressions, production migration/route activation and APK release remain
pending. This increment completes purchase metadata controls, not all release
work. Paused business edit-consent metadata UI is still pending; the server
RC21 removal path is tested separately.
