"""Common read-only product resolution for inventory display and purchase import."""
from sqlalchemy import text
from purchase_mapping_adapter import attach_purchase_mapping

def resolve_product_keys(db, *, viewer, viewer_owner, day, owners, scope,
                         keys, masters, master_rows, choose_product):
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
    return mapped
