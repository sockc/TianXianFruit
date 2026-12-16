"""PostgreSQL RC3B grant persistence candidate. No inventory or finance writes."""
from sqlalchemy import text
from grant_lifecycle import Share, change, uid

def decode(row):
    return Share(str(row["source_book_id"]), str(row["source_owner_id"]),
                 str(row["recipient_book_id"]), str(row["recipient_owner_id"]),
                 row["state"], row["revision"],
                 row["accepted_day"].isoformat() if row["accepted_day"] else None)

def owners_for(db, book_ids, configured_owners, *, lock=False):
    """Only exact configured, live owner/book pairs. Lock in canonical order."""
    result = {}
    for b in sorted({uid(x) for x in book_ids}):
        owner = configured_owners.get(b)
        if owner is None:
            continue
        row = db.execute(text("""
            SELECT b.owner_user_id FROM books b JOIN users u ON u.id=b.owner_user_id
            WHERE b.id=CAST(:book AS uuid) AND b.owner_user_id=CAST(:owner AS uuid)
              AND NOT b.deleted AND NOT b.purged AND u.is_active
            """ + (" FOR UPDATE OF b, u" if lock else "")),
            {"book": b, "owner": uid(owner)}).first()
        if row:
            result[b] = str(row[0])
    return result

def read_incoming(db, viewer_book, viewer_owner):
    rows = db.execute(text("""
        SELECT source_book_id,source_owner_id,recipient_book_id,recipient_owner_id,
               state,revision,accepted_day
        FROM shared_inventory_grant_rc3
        WHERE recipient_book_id=CAST(:book AS uuid) AND recipient_owner_id=CAST(:owner AS uuid)
        ORDER BY source_book_id
    """), {"book": uid(viewer_book), "owner": uid(viewer_owner)}).mappings()
    return [decode(r) for r in rows]

def persist_change(db, *, configured_owners, actor, source_book, recipient_book,
                   action, expected_revision, server_day):
    """Must run inside one caller-owned transaction. Never commits independently."""
    source, target = uid(source_book), uid(recipient_book)
    owners = owners_for(db, (source, target), configured_owners, lock=True)
    if source not in owners or target not in owners:
        raise ValueError("BOOK_SCOPE")
    params = {"source": source, "target": target}
    old = db.execute(text("""
        SELECT source_book_id,source_owner_id,recipient_book_id,recipient_owner_id,
               state,revision,accepted_day
        FROM shared_inventory_grant_rc3
        WHERE source_book_id=CAST(:source AS uuid) AND recipient_book_id=CAST(:target AS uuid)
        FOR UPDATE
    """), params).mappings().first()
    new = change(decode(old) if old else None, action=action, actor=actor,
                 source_book=source, recipient_book=target, owners=owners,
                 expected_revision=expected_revision, server_day=server_day)
    params.update(so=new.source_owner, ro=new.recipient_owner, state=new.state,
                  revision=new.revision, accepted_day=new.accepted_day, expected=expected_revision)
    if old is None:
        result = db.execute(text("""
            INSERT INTO shared_inventory_grant_rc3
                (source_book_id,recipient_book_id,source_owner_id,recipient_owner_id,state,revision,accepted_day)
            VALUES (CAST(:source AS uuid),CAST(:target AS uuid),CAST(:so AS uuid),CAST(:ro AS uuid),
                :state,:revision,CAST(:accepted_day AS date))
            ON CONFLICT (source_book_id,recipient_book_id) DO NOTHING
            RETURNING revision
        """), params).first()
    else:
        result = db.execute(text("""
            UPDATE shared_inventory_grant_rc3 SET state=:state,revision=:revision,
                accepted_day=CAST(:accepted_day AS date),updated_at=now()
            WHERE source_book_id=CAST(:source AS uuid) AND recipient_book_id=CAST(:target AS uuid)
              AND source_owner_id=CAST(:so AS uuid) AND recipient_owner_id=CAST(:ro AS uuid)
              AND revision=:expected
            RETURNING revision
        """), params).first()
    if not result or result[0] != new.revision:
        raise ValueError("STALE_REVISION")
    return new



def read_book_labels(db, owners):
    """Return names only for already verified live owner/book pairs."""
    labels = {}
    for book, owner in sorted(owners.items()):
        row = db.execute(text("""
            SELECT b.name, u.display_name FROM books b JOIN users u ON u.id=b.owner_user_id
            WHERE b.id=CAST(:book AS uuid) AND b.owner_user_id=CAST(:owner AS uuid)
              AND NOT b.deleted AND NOT b.purged AND u.is_active
        """), {"book":uid(book),"owner":uid(owner)}).first()
        if row is None:
            raise ValueError("OWNER_SCOPE")
        # Prefer the owner's actual display name, fall back to the book title.
        labels[book] = next((v.strip()[:160] for v in (row[1],row[0])
                             if isinstance(v,str) and v.strip()), "账本")
    return labels


def read_management(db, viewer_book, viewer_owner, configured_owners):
    """List only the caller's own incoming/outgoing grants and configured peers."""
    viewer, actor = uid(viewer_book), uid(viewer_owner)
    owners = owners_for(db, configured_owners.keys(), configured_owners)
    if owners.get(viewer) != actor:
        raise ValueError("BOOK_SCOPE")
    rows = db.execute(text("""
        SELECT source_book_id,source_owner_id,recipient_book_id,recipient_owner_id,
               state,revision,accepted_day
        FROM shared_inventory_grant_rc3
        WHERE (source_book_id=CAST(:book AS uuid) AND source_owner_id=CAST(:owner AS uuid))
           OR (recipient_book_id=CAST(:book AS uuid) AND recipient_owner_id=CAST(:owner AS uuid))
        ORDER BY source_book_id, recipient_book_id
    """), {"book":viewer,"owner":actor}).mappings()
    from grant_management import management_view
    result = management_view(viewer,actor,owners,[decode(r) for r in rows])
    result["book_labels"] = read_book_labels(db,{b:owners[b] for b in result["peers"]})
    return result
