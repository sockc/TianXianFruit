# V1.5.0 unified sharing — RC1 contract (not enabled)

Baseline Android 1.4.18 / 227. Production server version must be independently verified.
No legacy sharing behavior, release version, finance logic or runtime flags changed by RC1 scaffolding.

## Authorization
- Relationships/invitations shared; grants keyed by original source book, recipient book and module.
- Authenticate actor and verify ownership or explicitly delegated owner authority on server; never trust client IDs/flags.
- A->B and B->C do not imply A->C. Each owner approves C independently, separately by module and direction. Invitations and approval requests disclose no original records before grant.
- Accepted grant must be exact, current, unexpired and not revoked. Revision checked atomically with every shared mutation. Inventory cost is separate, server redacts all cost-derived fields.
- Existing direct grants remain valid when inviter leaves. Revocation invalidates subsequent reads/writes and purges cached shared-only content on next authoritative sync; legally retained posted snapshots remain separate.
- Client policy is advisory, not a security boundary. Offline queued shared mutations are re-authorized at dispatch; no stale grant can authorize a write.

## Incoming settings
Recipient controls import and mapping, not source access. Mapping by stable IDs and units, validated within exact recipient ledger.
Business requires location and collector; purchase requires product/unit/payer as applicable; inventory requires product/unit and warehouse only when supported. Defaults off for new modules. Mapping-only view allowed.
First import idempotency key = recipient ledger + original source ledger + module + original record UUID.
Server transaction must lock and validate source revision, grant revision, mapping revision, receipt and every linked accounting lock. No duplicate imports via existing local purchase records. Pending mappings do not enter real totals. Already posted records remain historically protected; stop import prospectively. No automatic historical backfill.
Inventory import must additionally prove independent ownership or shared physical stock identity and valuation basis; never double count a purchase-derived stock or physical stock across owners. Do not infer stock depletion from revenue totals. Inventory transfers deferred until existing stock identity and transfer semantics are verified.

## Integration gates
1. Audit full server V95 source and deployed version. Add new closed-by-default migrations and authorization service, with separate module capability advertisement.
2. Preserve exact legacy purchase scopes, expiration, auto-import and mappings; compare migration shadow readback. No automatic broadening of grants.
3. Wire shared center and module shortcuts to one authoritative store. Existing purchase path unchanged until parity tests pass. No new polling loops; use existing scoped incremental sync.
4. Implement exact source business/inventory views and atomic mutations, financial posting through existing accounting logic only. Never modify settlement calculation, UI, rules or transfer semantics.
5. Acceptance: A/B/C/D, pending/denied grants, no cross-module/direction leakage, owner approval, inviter exit, revoked writes, cost redaction, repeat delivery, conflicting revisions, offline replay, mapped/unmapped data, shared-purchase-derived inventory dedup, settled locks, legacy client and DB compatibility.
6. Build Android and isolated PostgreSQL acceptance before formal enablement; no release until evidence is reviewed.

RC1 adds client policy, unit tests and reusable Compose views. They are not connected to production navigation/network or database. No capability may be advertised from these files alone.
