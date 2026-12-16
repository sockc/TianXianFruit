"""RC3C read adapter for the existing V84/V85/V92/V93 backend.

Bind to the deployed backend's verified model and pure read helpers only.
No auto-import, product creation, reactivation, seal or other writer calls.
"""
from uuid import UUID
from grant_store import read_book_labels
from inventory_coverage import observed_coverage
from sqlalchemy import select, text
from fastapi import HTTPException
from reference_projection import Record, book_id, numeric_id, project_saved
from purchase_mapping_adapter import attach_purchase_mapping
from purchase_projection import Order, Line, Receipt, project_purchases, MIRROR_PREFIX

def make_reader(*, SyncRecord, Book, related, row_digest, source_complete,
                amount_sum_matches, choose_product):
    def read(db, *, viewer, viewer_owner, day, grants, owners, authorized_books):
        scope = {book_id(b) for b in authorized_books}
        if scope != set(owners) or scope != {viewer, *(g.source_book_id for g in grants)}:
            raise ValueError("SNAPSHOT_SCOPE")
        records, orders, receipts, masters, master_rows = [], [], [], {}, {}
        for b in sorted(scope):
            bid = UUID(b)
            book = db.get(Book,bid)
            if book is None or str(book.owner_user_id) != owners[b] or book.deleted or book.purged:
                raise ValueError("OWNER_SCOPE")
            def rows(table, exact_day=False):
                q = select(SyncRecord).where(SyncRecord.book_id==bid, SyncRecord.table_name==table)
                if exact_day:
                    q = q.where(SyncRecord.payload["date"].astext==day)
                return db.scalars(q).all()
            fruits = rows("fruit")
            master_rows[b] = fruits
            by_id, ambiguous = {}, set()
            for row in fruits:
                try:
                    fid = numeric_id(row.payload.get("id"))
                    if fid in by_id:
                        ambiguous.add(fid)
                    by_id[fid] = row
                except (ValueError,TypeError):
                    continue
            masters[b] = {fid:r for fid,r in by_id.items() if fid not in ambiguous and not r.deleted}
            for row in fruits + rows("inventory_snapshot",True):
                records.append(Record(b,row.table_name,row.sync_id,row.payload,row.deleted,row.updated_at))
            for order in rows("purchase_order",True):
                verified, lines = False, ()
                if not order.deleted and not order.sync_id.startswith(MIRROR_PREFIX):
                    try:
                        items, acts = related(db,book,order)
                        p = order.payload
                        verified = (p.get("status")==0 and p.get("store_id")==0 and 0 < len(items) <= 100 and len(acts)==1
                            and not any(r.deleted for r in [*items,*acts])
                            and acts[0].payload.get("purchase_type") in ("PLANNED","TEMPORARY")
                            and amount_sum_matches(p.get("total_cost"),[i.payload.get("total_cost") for i in items])
                            and source_complete(db,book,order,items,acts,row_digest(order,items,acts)))
                        if verified:
                            collected = []
                            for item in items:
                                p = item.payload
                                if p.get("fruit_name") == "总价":
                                    continue
                                fruit = masters[b][numeric_id(p.get("fruit_id"))]
                                collected.append(Line(item.sync_id,fruit.sync_id,p.get("fruit_name"),
                                    p.get("unit"),p.get("quantity")))
                            # Preserve an order containing only the non-stock total placeholder.
                            lines = tuple(collected) or (Line(items[0].sync_id,"total","总价","件","0"),)
                    except (KeyError,ValueError,TypeError,AttributeError):
                        verified = False
                    except HTTPException as exc:
                        if exc.status_code != 409:
                            raise
                        verified = False
                orders.append(Order(b,order.sync_id,day,order.deleted,bool(verified),lines))
            for r in db.execute(text("""
                SELECT book_id,target_order_sync_id,owner_user_id,source_book_id,
                       source_order_sync_id,source_owner_user_id
                FROM purchase_collab_import_receipt_v84
                WHERE book_id=CAST(:book AS uuid) AND purchase_date=CAST(:day AS date)
            """),{"book":b,"day":day}).mappings():
                receipts.append(Receipt(str(r["book_id"]),r["target_order_sync_id"],
                    str(r["owner_user_id"]),str(r["source_book_id"]),r["source_order_sync_id"],
                    str(r["source_owner_user_id"]),day))
        stock = project_saved(viewer,day,grants,records,own=True)
        labels = read_book_labels(db, owners)
        for source in stock:
            source["book_name"] = labels[source["book_id"]]
        purchases = project_purchases(day,owners,orders,receipts)
        # Resolve purchase-only products through the same mapping path as stock.
        # Union source product/unit identities, not quantities.
        keys = {b:{} for b in scope}
        for source in stock:
            for i in source["items"]:
                keys[source["book_id"]][i["source_product_id"],i["unit"]] = i
        for line in purchases["lines"]:
            keys[line["source_book_id"]].setdefault((line["source_product_id"],line["unit"]),line)
        probes = [dict(book_id=b,day=day,status="SAVED_ROWS" if keys[b] else "NO_SAVED_ROWS",
                       items=list(keys[b].values())) for b in sorted(scope)]
        target_ids = {r.sync_id for r in masters[viewer].values()
                      if r.payload.get("enabled",1) in (1,True)}
        resolved = attach_purchase_mapping(viewer,viewer_owner,day,probes,owners,scope,target_ids,
            lambda sql,params: db.execute(text(sql),params).mappings())
        mapped = {}
        for source in resolved:
            b = source["book_id"]
            source_masters = {r.sync_id:r for r in masters[b].values()}
            for item in source["items"]:
                key = (b,item["source_product_id"],item["unit"])
                target = item["mapped_product_id"]
                # Only the existing V85 exact-name resolver; no CREATE/ENABLE write.
                # Use current source master name, not an unverified historical alias.
                if (target is None and not item.get("mapping_conflict")
                        and not item.get("explicit_mapping") and b != viewer
                        and item["source_product_id"] in source_masters):
                    src = source_masters[item["source_product_id"]]
                    mode,row = choose_product(src.payload.get("name"),master_rows[viewer])
                    if mode == "USE" and row is not None and row.sync_id in target_ids:
                        target = row.sync_id
                mapped[key] = target
        # Multiple source identities in one ledger mapped to the same target
        # may describe the same physical stock: keep those aliases separate.
        counts = {}
        for (b,p,u),target in mapped.items():
            if target is not None:
                counts[b,target,u] = counts.get((b,target,u),0)+1
        for key,target in list(mapped.items()):
            if target is not None and counts[key[0],target,key[2]] > 1:
                mapped[key] = None
        for source in stock:
            for item in source["items"]:
                item["mapped_product_id"] = mapped[source["book_id"],item["source_product_id"],item["unit"]]
        for line in purchases["lines"]:
            line["mapped_product_id"] = mapped[line["source_book_id"],line["source_product_id"],line["unit"]]
        purchases["mapping_complete"] = all(i["mapped_product_id"] is not None for i in purchases["lines"])
        # The legacy inventory has no authoritative full-count marker. Never
        # expose a previous-day snapshot under current-day-only sharing.
        # Missing current purchase lines are actionable; prior coverage remains unknown.
        coverage = observed_coverage(stock,purchases,[],{b:False for b in scope})
        return dict(book_id=viewer,day=day,sources=stock,purchases=purchases,
                    inventory_coverage=coverage,
                    inventory_coverage_complete=False, schema_version=1)
    return read
