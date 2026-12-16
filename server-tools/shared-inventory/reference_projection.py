"""Shared inventory reference candidate. Pure read projection; no database writes.

An authenticated server adapter must pass the viewer's authorized source grants
and rows from a consistent read transaction. Never accept these arguments from
HTTP clients. No finance, cost, retail price, or purchase mutations.
"""
from dataclasses import dataclass
from datetime import date, datetime, timezone
from decimal import Decimal, InvalidOperation
from typing import Mapping
from uuid import UUID


def book_id(value):
    return str(UUID(str(value)))


def day(value):
    if not isinstance(value, str) or date.fromisoformat(value).isoformat() != value:
        raise ValueError("INVALID_DAY")
    return value


def identifier(value):
    if not isinstance(value, str) or not value.strip() or len(value) > 80:
        raise ValueError("INVALID_ID")
    return value


def numeric_id(value):
    # The existing inventory identity guard accepts exact positive Int64 IDs.
    if type(value) is int:
        result = value
    elif type(value) is str and len(value) <= 24 and value.isascii() and value.isdigit():
        result = int(value)
    elif type(value) is float and value.is_integer() and abs(value) < 2**53:
        result = int(value)
    else:
        raise ValueError("INVALID_MASTER_ID")
    if not 0 < result <= 2**63 - 1:
        raise ValueError("INVALID_MASTER_ID")
    return result


def quantity(value):
    if type(value) not in (str, int, float, Decimal):
        raise ValueError("INVALID_QUANTITY")
    try:
        q = Decimal(str(value))
    except InvalidOperation as exc:
        raise ValueError("INVALID_QUANTITY") from exc
    if not q.is_finite() or q < 0 or q > Decimal("1000000000000"):
        raise ValueError("INVALID_QUANTITY")
    return format(q.normalize(), "f") if q else "0"


def label(value, limit):
    if not isinstance(value, str) or not value.strip() or len(value) > limit:
        raise ValueError("INVALID_LABEL")
    return value.strip()


@dataclass(frozen=True)
class Grant:
    source_book_id: str
    recipient_book_id: str
    revision: int
    starts_on: str
    active: bool
    can_view: bool
    can_edit: bool = False


@dataclass(frozen=True)
class Record:
    book: str
    table: str
    sync_id: str
    payload: Mapping
    deleted: bool
    updated_at: datetime


def permitted_sources(viewer, requested_day, grants):
    """Return only explicit, date-scoped inventory grants; no transitive rights."""
    viewer = book_id(viewer)
    requested_day = day(requested_day)
    result = {}
    for grant in grants:
        source, target = book_id(grant.source_book_id), book_id(grant.recipient_book_id)
        if target != viewer or source == viewer or not grant.active or not grant.can_view:
            continue
        if type(grant.revision) is not int or grant.revision < 1:
            raise ValueError("INVALID_GRANT")
        if day(grant.starts_on) > requested_day:
            continue
        if source in result:
            raise ValueError("DUPLICATE_GRANT")
        result[source] = grant
    return result


def project_saved(viewer, requested_day, grants, records, *, own=False):
    """Quantity-only saved snapshot rows for an exact operating date.

    Empty rows mean no saved counts, not zero stock or a completed full count.
    The caller must obtain purchase/carry-forward item coverage separately.
    No name matching or guessed target mapping. A missing or ambiguous master
    makes this source unavailable; do not fabricate a product identity.
    """
    viewer = book_id(viewer)
    requested_day = day(requested_day)
    allowed = permitted_sources(viewer, requested_day, grants)
    books = set(allowed) | ({viewer} if own else set())
    masters = {b: {} for b in books}
    saved = {b: [] for b in books}
    invalid = set()
    seen_records = set()
    for row in records:
        b = book_id(row.book)
        if b not in books or row.table not in ("fruit", "inventory_snapshot"):
            # A trusted reader must query only authorized books and these tables.
            raise ValueError("RECORD_SCOPE")
        if row.deleted:
            continue
        try:
            sid = identifier(row.sync_id)
            identity = (b, row.table, sid)
            if identity in seen_records:
                raise ValueError("DUPLICATE_RECORD")
            seen_records.add(identity)
            p = row.payload
            if row.table == "fruit":
                fid = numeric_id(p.get("id"))
                if fid in masters[b]:
                    raise ValueError("DUPLICATE_MASTER")
                masters[b][fid] = sid
            elif p.get("date") == requested_day:
                saved[b].append(row)
        except (ValueError, TypeError, AttributeError):
            invalid.add(b)
    result = []
    for b in sorted(books):
        rows = []
        logical = set()
        try:
            if b in invalid:
                raise ValueError("INVALID_SOURCE")
            for row in saved[b]:
                p = row.payload
                fid = numeric_id(p.get("fruit_id"))
                name = label(p.get("fruit_name"), 160)
                if name == "总价":
                    continue
                unit = label(p.get("unit"), 40)
                if p.get("unit") != unit:
                    raise ValueError("INVALID_UNIT")
                key = (fid, unit)
                if key in logical or fid not in masters[b]:
                    raise ValueError("AMBIGUOUS_STOCK")
                logical.add(key)
                if not isinstance(row.updated_at, datetime) or row.updated_at.tzinfo is None:
                    raise ValueError("INVALID_TIMESTAMP")
                rows.append({
                    "source_product_id": masters[b][fid],
                    "source_record_id": row.sync_id,
                    "name": name, "unit": unit,
                    "remaining": quantity(p.get("remaining_quantity")),
                    "counted": True,
                    "updated_at": row.updated_at.astimezone(timezone.utc).isoformat(),
                })
            status = "SAVED_ROWS" if rows else "NO_SAVED_ROWS"
        except (ValueError, TypeError, AttributeError):
            status, rows = "UNAVAILABLE", []
        grant = allowed.get(b)
        result.append({
            "book_id": b, "day": requested_day, "status": status,
            "grant_revision": grant.revision if grant else None,
            "can_edit": bool(grant.can_edit) if grant else True,
            "items": sorted(rows, key=lambda r: (r["name"], r["unit"], r["source_record_id"])),
        })
    return result
