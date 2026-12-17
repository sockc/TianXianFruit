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
