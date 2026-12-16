"""RC5A candidate: latest saved inventory before current purchase day.

The ordinary shared snapshot remains today-only. This dedicated import read
is separately gated and never exposes pre-grant or mixed-day stock.
It returns mapped product keys, not purchase/finance records or mutations.
"""
from uuid import UUID

from sqlalchemy import select
from reference_projection import Record, book_id, day as valid_day, numeric_id, project_saved
from product_resolution import resolve_product_keys
from prior_import_policy import select_reference_day, summarize_reference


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
