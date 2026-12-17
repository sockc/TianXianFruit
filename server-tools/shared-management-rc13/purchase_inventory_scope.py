"""RC13 candidate: derive stock grants from native, bound purchase invitations.
Not mounted. A caller must supply settings from the same read-only DB snapshot
and prove the production native schema before binding this adapter.
"""
from dataclasses import dataclass, replace
from datetime import date, datetime, timedelta
from uuid import UUID
from zoneinfo import ZoneInfo
from reference_projection import Grant

TZ = ZoneInfo("Asia/Shanghai")


def uid(value):
    return str(UUID(str(value)))


@dataclass(frozen=True)
class SharingSettings:
    purchase_enabled: bool = True
    inventory_view: bool = True
    business_enabled: bool = True
    revision: int = 0


def update_settings(old, expected_revision, **changes):
    """Pure CAS policy. Preserve grants; persistence/owner check is caller-owned."""
    if type(expected_revision) is not int or expected_revision != old.revision:
        raise ValueError("STALE_SETTINGS")
    if not changes or set(changes) - {"purchase_enabled", "inventory_view", "business_enabled"}:
        raise ValueError("SETTINGS_FIELDS")
    if any(type(v) is not bool for v in changes.values()):
        raise ValueError("SETTINGS_VALUE")
    return replace(old, **changes, revision=old.revision + 1)


@dataclass(frozen=True)
class PurchaseEdge:
    invitation: str
    host: str
    guest: str
    inviter: str
    recipient: str
    starts_on: date
    accepted_at: datetime | None
    expires_at: datetime
    duration_days: int
    revision: int
    state: str
    session_state: str
    buyer_bound: bool


def admitted_grants(edges, *, viewer, actor, owners, settings, today, now):
    """Only direct, accepted, current, both-owner-bound edges; no prior-day leak."""
    viewer, actor = uid(viewer), uid(actor)
    if owners.get(viewer) != actor or now.tzinfo is None:
        raise ValueError("BOOK_SCOPE")
    if today != (now.astimezone(TZ) - timedelta(hours=5)).date():
        raise ValueError("DAY_SCOPE")
    if set(owners) - set(settings):
        raise ValueError("MISSING_SETTINGS")
    own = settings[viewer]
    if not own.purchase_enabled or not own.inventory_view:
        return []
    candidates = {}
    for edge in edges:
        host, guest = uid(edge.host), uid(edge.guest)
        if host == guest or viewer not in (host, guest):
            continue
        if edge.state != "ACCEPTED" or edge.session_state != "OPEN" or not edge.buyer_bound:
            continue
        if owners.get(host) != uid(edge.inviter) or owners.get(guest) != uid(edge.recipient):
            continue
        if owners[host] == owners[guest]:
            continue
        if type(edge.duration_days) is not int or edge.duration_days not in (1, 7, 30, 365):
            continue
        if type(edge.revision) is not int or edge.revision < 1:
            continue
        if edge.accepted_at is None or edge.accepted_at.tzinfo is None or edge.expires_at.tzinfo is None:
            continue
        if not edge.accepted_at <= now < edge.expires_at:
            continue
        if not edge.starts_on <= today <= edge.starts_on + timedelta(days=edge.duration_days - 1):
            continue
        peer = guest if viewer == host else host
        if not settings[peer].purchase_enabled:
            continue
        accepted_day = (edge.accepted_at.astimezone(TZ) - timedelta(hours=5)).date()
        start = max(edge.starts_on, accepted_day)
        if start > today:
            continue
        # If duplicate independent invitations overlap, use the newest admission
        # (conservative historical fence) rather than combining their dates.
        order = (start, edge.accepted_at, uid(edge.invitation))
        if peer not in candidates or order > candidates[peer][0]:
            candidates[peer] = (order, Grant(peer, viewer, edge.revision,
                start.isoformat(), True, True, False))
    return [candidates[peer][1] for peer in sorted(candidates)]


# Based on the native V91/V92 purchase day router. No stock grant table access.
# The live image's schema/router must be compared before deployment.
SQL = """
SELECT i.id AS invitation, s.host_book_id AS host, i.recipient_book_id_v82 AS guest,
       i.inviter_user_id AS inviter, i.recipient_user_id AS recipient,
       s.purchase_date AS starts_on, i.accepted_at, i.expires_at,
       i.duration_days_v84 AS duration_days, i.revision, i.status AS state,
       s.state AS session_state, (i.buyer_id_v79 IS NOT NULL AND
         i.inviter_buyer_id_v82 IS NOT NULL) AS buyer_bound
FROM purchase_collab_invitation_v71 i
JOIN purchase_collab_session_v71 s ON s.id=i.session_id
JOIN books h ON h.id=s.host_book_id
JOIN books g ON g.id=i.recipient_book_id_v82
JOIN users hu ON hu.id=h.owner_user_id
JOIN users gu ON gu.id=g.owner_user_id
WHERE (h.id=CAST(:viewer AS uuid) OR g.id=CAST(:viewer AS uuid))
  AND i.inviter_user_id=h.owner_user_id AND i.recipient_user_id=g.owner_user_id
  AND NOT h.deleted AND NOT h.purged AND NOT g.deleted AND NOT g.purged
  AND hu.is_active AND gu.is_active
  AND s.state='OPEN' AND i.status='ACCEPTED' AND i.expires_at>:now
  AND s.purchase_date<=:day AND :day<=s.purchase_date+(i.duration_days_v84-1)
ORDER BY i.id
"""


def read_purchase_edges(db, *, viewer, today, now):
    """Read only. Must be called in the same transaction as settings + snapshot."""
    from sqlalchemy import text
    return [PurchaseEdge(**row) for row in db.execute(text(SQL),
        dict(viewer=uid(viewer), day=today, now=now)).mappings()]

# Detect accepted native participation even when a legacy invitation has not
# acquired a guest book or buyer binding. Such a relationship must never
# accidentally select the personal import path.
MEMBERSHIP_SQL = """
SELECT i.id
FROM purchase_collab_invitation_v71 i
JOIN purchase_collab_session_v71 s ON s.id=i.session_id
JOIN books h ON h.id=s.host_book_id
JOIN users hu ON hu.id=h.owner_user_id
JOIN users gu ON gu.id=i.recipient_user_id
WHERE (h.id=CAST(:viewer AS uuid) OR i.recipient_book_id_v82=CAST(:viewer AS uuid)
  OR (i.recipient_book_id_v82 IS NULL AND i.recipient_user_id=CAST(:actor AS uuid)))
  AND i.inviter_user_id=h.owner_user_id AND NOT h.deleted AND NOT h.purged
  AND hu.is_active AND gu.is_active
  AND s.state='OPEN' AND i.status='ACCEPTED' AND i.expires_at>:now
  AND s.purchase_date<=:day AND :day<=s.purchase_date+(i.duration_days_v84-1)
"""

def read_native_memberships(db, *, viewer, actor, today, now):
    from sqlalchemy import text
    return {uid(row[0]) for row in db.execute(text(MEMBERSHIP_SQL),
        dict(viewer=uid(viewer),actor=uid(actor),day=today,now=now))}
