# RC13 – purchase-coupled inventory (development stage 1)
The live RC12 deployment remains untouched. This candidate derives inventory
read permission from direct accepted and book-bound native purchase invitations.
It has no independent inventory-grant writes and makes no POST requests. It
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

Next: native source inventory and gate audit, durable owner settings and HTTP
integration in one consistent DB transaction, old-client protection, synthetic
PG tests, then the common two-tab management UI and shared-reference import.
