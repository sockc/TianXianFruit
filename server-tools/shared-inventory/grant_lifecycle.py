"""RC3B candidate: independent inventory grant transitions, no business writes.

Persist only in a dedicated grant store. The caller must authenticate the actor,
lock both live owner/book bindings and the grant row, then perform a CAS write
in the same transaction. Never derive authority from shared purchase settings.
"""
from dataclasses import dataclass, replace
from uuid import UUID
from datetime import date

def uid(value):
    return str(UUID(str(value)))

def valid_day(value):
    if type(value) is not str or date.fromisoformat(value).isoformat() != value:
        raise ValueError("INVALID_DAY")
    return value

@dataclass(frozen=True)
class Share:
    source_book: str
    source_owner: str
    recipient_book: str
    recipient_owner: str
    state: str
    revision: int
    accepted_day: str | None = None

def change(old, *, action, actor, source_book, recipient_book, owners,
           expected_revision, server_day):
    """Pure CAS transition; owners must be current server-owned bindings."""
    source, target, actor = map(uid, (source_book, recipient_book, actor))
    today = valid_day(server_day)
    if source == target or source not in owners or target not in owners:
        raise ValueError("BOOK_SCOPE")
    so, ro = uid(owners[source]), uid(owners[target])
    if so == ro:
        raise ValueError("SAME_OWNER")
    if action not in ("invite", "accept", "reject", "revoke"):
        raise ValueError("INVALID_ACTION")
    if actor not in ((so,) if action == "invite" else
                     (ro,) if action in ("accept", "reject") else (so, ro)):
        raise ValueError("ACTOR_SCOPE")
    revision = old.revision if old else 0
    if type(expected_revision) is not int or expected_revision != revision:
        raise ValueError("STALE_REVISION")
    if old and (old.source_book, old.source_owner, old.recipient_book,
                old.recipient_owner) != (source, so, target, ro):
        raise ValueError("OWNER_CHANGED")
    state = old.state if old else None
    if action == "invite" and state in (None, "REVOKED", "REJECTED"):
        return Share(source, so, target, ro, "PENDING", revision + 1)
    if action == "accept" and state == "PENDING":
        return replace(old, state="ACTIVE", revision=revision + 1, accepted_day=today)
    if action == "reject" and state == "PENDING":
        return replace(old, state="REJECTED", revision=revision + 1, accepted_day=None)
    if action == "revoke" and state in ("PENDING", "ACTIVE"):
        return replace(old, state="REVOKED", revision=revision + 1, accepted_day=None)
    raise ValueError("INVALID_TRANSITION")

def visible_grants(shares, *, viewer_book, viewer_owner, owners, server_day, requested_day):
    """Initial release is current operating day only; no historical backfill."""
    from reference_projection import Grant
    viewer, actor = uid(viewer_book), uid(viewer_owner)
    today, requested = valid_day(server_day), valid_day(requested_day)
    if owners.get(viewer) != actor or requested != today:
        raise ValueError("BOOK_OR_DAY_SCOPE")
    result, seen = [], set()
    for s in shares:
        if s.recipient_book != viewer or s.recipient_owner != actor:
            raise ValueError("GRANT_SCOPE")
        if s.source_book in seen or s.source_book == viewer:
            raise ValueError("DUPLICATE_GRANT")
        seen.add(s.source_book)
        if s.state != "ACTIVE" or owners.get(s.source_book) != s.source_owner:
            continue
        if s.accepted_day is None or valid_day(s.accepted_day) > requested:
            raise ValueError("INVALID_ACTIVE_GRANT")
        result.append(Grant(s.source_book, viewer, s.revision, s.accepted_day, True, True, False))
    return result
