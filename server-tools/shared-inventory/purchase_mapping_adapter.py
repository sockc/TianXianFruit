"""RC3A: reuse V84's owner-scoped product mappings in a read-only snapshot.

Inputs must come from the authenticated server read transaction, not HTTP JSON.
The existing purchase mapping remains the only cross-book product identity.
This module does not create mappings, grants, orders or inventory records.
"""
from reference_projection import book_id, identifier, day

MAPPING_SQL = """
SELECT source_fruit_sync_id, source_unit, target_fruit_sync_id, revision
FROM purchase_collab_product_mapping_v84
WHERE book_id = :viewer_book
  AND owner_user_id = :viewer_owner
  AND source_book_id = :source_book
  AND source_owner_user_id = :source_owner
"""

def attach_purchase_mapping(viewer_book, viewer_owner, requested_day, sources,
                            owner_by_book, authorized_books, target_master_ids,
                            read_mappings):
    """read_mappings(sql, params) returns mappings from the SAME read snapshot.

    authorized_books is the independently verified inventory scope (including
    own book if requested). owner_by_book is from live, non-deleted books.
    target_master_ids is the viewer's verified live fruit sync-ID set.
    Unknown, null or retired targets remain unresolved, never guessed by name.
    """
    viewer_book, viewer_owner = book_id(viewer_book), book_id(viewer_owner)
    requested_day = day(requested_day)
    scope = {book_id(b) for b in authorized_books}
    owners = {book_id(b): book_id(u) for b, u in owner_by_book.items()}
    targets = {identifier(t) for t in target_master_ids}
    if owners.get(viewer_book) != viewer_owner or not scope.issubset(owners):
        raise ValueError("OWNER_SCOPE")
    result, seen = [], set()
    for source in sources:
        b = book_id(source["book_id"])
        if b not in scope or b in seen or source["day"] != requested_day:
            raise ValueError("INVENTORY_SCOPE")
        seen.add(b)
        mappings = {}
        if b != viewer_book and source["status"] == "SAVED_ROWS":
            params = dict(viewer_book=viewer_book, viewer_owner=viewer_owner,
                          source_book=b, source_owner=owners[b])
            for row in read_mappings(MAPPING_SQL, params):
                key = (identifier(row["source_fruit_sync_id"]),
                       identifier(row["source_unit"]))
                if key in mappings or type(row["revision"]) is not int or row["revision"] < 1:
                    raise ValueError("AMBIGUOUS_MAPPING")
                target = row["target_fruit_sync_id"]
                mappings[key] = identifier(target) if target is not None else None
        items = []
        for item in source["items"]:
            pid, unit = identifier(item["source_product_id"]), identifier(item["unit"])
            target = pid if b == viewer_book else mappings.get((pid, unit))
            items.append(dict(item, mapped_product_id=target if target in targets else None,
                              explicit_mapping=b != viewer_book and (pid, unit) in mappings))
        # Same-book aliases cannot be counted twice as one physical stock.
        counts = {}
        for item in items:
            target = item["mapped_product_id"]
            if target is not None:
                key = (target, item["unit"])
                counts[key] = counts.get(key, 0) + 1
        for item in items:
            if counts.get((item["mapped_product_id"], item["unit"]), 0) > 1:
                item["mapped_product_id"] = None
                item["mapping_conflict"] = True
        result.append(dict(source, items=items))
    if seen != scope:
        raise ValueError("MISSING_SOURCE_STATUS")
    return result
