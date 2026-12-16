"""RC5A candidate: latest saved inventory before current purchase day.

The ordinary shared snapshot remains today-only. This dedicated import read
is separately gated and never exposes pre-grant or mixed-day stock.
It returns mapped product keys, not purchase/finance records or mutations.
"""
from collections import defaultdict
from decimal import Decimal
from uuid import UUID

from sqlalchemy import select
from reference_projection import Record, book_id, day as valid_day, numeric_id, project_saved
from product_resolution import resolve_product_keys


def select_reference_day(current_day, viewer, grants, latest_by_book):
    current_day = valid_day(current_day)
    eligible = {viewer: None, **{g.source_book_id: g.starts_on for g in grants}}
    if not set(latest_by_book).issubset(eligible):
        raise ValueError("IMPORT_SCOPE")
    dates = []
    for book, value in latest_by_book.items():
        if value is None:
            continue
        value = valid_day(value)
        if value >= current_day or (eligible[book] is not None and value < eligible[book]):
            raise ValueError("IMPORT_DATE_SCOPE")
        # Never let a newer personal-only date masquerade as shared inventory.
        if book != viewer:
            dates.append(value)
    return max(dates) if dates else None


def summarize_reference(viewer, day, stock, mapped, scope):
    totals = defaultdict(lambda: Decimal("0"))
    member_keys = defaultdict(set)
    skipped = 0
    available = set()
    for source in stock:
        book = source["book_id"]
        if book not in scope or source["day"] != day:
            raise ValueError("IMPORT_SCOPE")
        if source["status"] == "SAVED_ROWS":
            available.add(book)
        for item in source["items"]:
            key = (book, item["source_product_id"], item["unit"])
            target = mapped[key]
            if target is None:
                skipped += 1
                continue
            product_key = (target, item["unit"])
            if book in member_keys[product_key]:
                raise ValueError("IMPORT_DUPLICATE")
            member_keys[product_key].add(book)
            totals[product_key] += Decimal(item["remaining"])
    # Missing or invalid shared source counts must not silently import own stock.
    if not (available - {viewer}):
        totals.clear()
        member_keys.clear()
    products = [dict(mapped_product_id=p, unit=u, known_remaining=format(q, "f"),
                     counted_books=sorted(member_keys[p,u]),
                     complete=member_keys[p,u] == scope)
                for (p,u),q in sorted(totals.items())]
    return dict(book_id=viewer, reference_day=day, products=products,
                source_books=sorted(scope), counted_sources=sorted(available),
                skipped_unmapped=skipped, complete=available == scope and skipped == 0
                and all(p["complete"] for p in products), schema_version=1)


def make_prior_import_reader(*, SyncRecord, Book, choose_product):
    def read(db, *, viewer, viewer_owner, day, grants, owners, authorized_books):
        day = valid_day(day)
        scope = {book_id(b) for b in authorized_books}
        if scope != set(owners) or scope != {viewer, *(g.source_book_id for g in grants)}:
            raise ValueError("IMPORT_SCOPE")
        if not grants:
            raise ValueError("IMPORT_NO_SHARED_GRANT")
        starts = {g.source_book_id: g.starts_on for g in grants}
        latest, masters, master_rows = {}, {}, {}
        date_expr = SyncRecord.payload["date"].astext
        for b in sorted(scope):
            bid = UUID(b)
            book = db.get(Book, bid)
            if book is None or str(book.owner_user_id) != owners[b] or book.deleted or book.purged:
                raise ValueError("OWNER_SCOPE")
            base = select(SyncRecord).where(SyncRecord.book_id == bid)
            fruits = db.scalars(base.where(SyncRecord.table_name == "fruit")).all()
            master_rows[b] = fruits
            by_id, ambiguous = {}, set()
            for fruit in fruits:
                try:
                    fid = numeric_id(fruit.payload.get("id"))
                    if fid in by_id:
                        ambiguous.add(fid)
                    by_id[fid] = fruit
                except (ValueError,TypeError):
                    continue
            masters[b] = {fid:r for fid,r in by_id.items() if fid not in ambiguous and not r.deleted}
            q = select(date_expr).where(
                SyncRecord.book_id == bid, SyncRecord.table_name == "inventory_snapshot",
                SyncRecord.deleted.is_(False), date_expr < day,
                date_expr.op("~")(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$"),
                SyncRecord.payload["fruit_name"].astext != "总价")
            if b != viewer:
                q = q.where(date_expr >= starts[b])
            latest[b] = db.scalar(q.order_by(date_expr.desc()).limit(1))
        reference_day = select_reference_day(day, viewer, grants, latest)
        if reference_day is None:
            return dict(book_id=viewer, purchase_day=day, reference_day=None,
                        products=[], source_books=sorted(scope), counted_sources=[],
                        skipped_unmapped=0, complete=False, schema_version=1)
        eligible_grants = [g for g in grants if g.starts_on <= reference_day]
        eligible = {viewer, *(g.source_book_id for g in eligible_grants)}
        records = []
        for b in sorted(eligible):
            inventory = db.scalars(select(SyncRecord).where(
                SyncRecord.book_id == UUID(b),
                SyncRecord.table_name == "inventory_snapshot", date_expr == reference_day)).all()
            for row in master_rows[b] + inventory:
                records.append(Record(b,row.table_name,row.sync_id,row.payload,row.deleted,row.updated_at))
        stock = project_saved(viewer,reference_day,eligible_grants,records,own=True)
        keys = {b:{} for b in eligible}
        for source in stock:
            for item in source["items"]:
                keys[source["book_id"]][item["source_product_id"],item["unit"]] = item
        mapped = resolve_product_keys(db,viewer=viewer,viewer_owner=viewer_owner,
            day=reference_day,owners={b:owners[b] for b in eligible},scope=eligible,
            keys=keys,masters=masters,master_rows=master_rows,choose_product=choose_product)
        result = summarize_reference(viewer,reference_day,stock,mapped,scope)
        result["purchase_day"] = day
        return result
    return read
