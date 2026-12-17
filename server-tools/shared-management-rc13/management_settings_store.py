"""Owner-only settings store for RC13; no independent grants or finance writes.
All functions rely on a caller-owned transaction. Mutation serializes on the
same book/user row as native owner actions. No automatic write on GET.
"""
from dataclasses import dataclass
from datetime import date
from purchase_inventory_scope import SharingSettings, update_settings, uid

TABLE = "shared_management_setting_rc13"


@dataclass(frozen=True)
class SettingsRecord:
    settings: SharingSettings
    purchase_resumed_on: date | None = None
    inventory_resumed_on: date | None = None
    business_resumed_on: date | None = None


def verified_owner(db, book, actor, *, lock=False):
    from sqlalchemy import text
    book, actor = uid(book), uid(actor)
    actual = db.execute(text("""
        SELECT b.owner_user_id FROM books b JOIN users u ON u.id=b.owner_user_id
        WHERE b.id=CAST(:book AS uuid) AND b.owner_user_id=CAST(:actor AS uuid)
          AND NOT b.deleted AND NOT b.purged AND u.is_active
        """ + (" FOR UPDATE OF b,u" if lock else "")),
        dict(book=book, actor=actor)).first()
    if actual is None or uid(actual[0]) != actor:
        raise ValueError("BOOK_SCOPE")
    return book, actor


def read_record(db, book, owner):
    """Caller verifies live identity. An old owner's row may never be inherited."""
    from sqlalchemy import text
    row = db.execute(text("""
        SELECT owner_user_id,purchase_enabled,inventory_view,business_enabled,revision,
               purchase_resumed_on,inventory_resumed_on,business_resumed_on
        FROM shared_management_setting_rc13 WHERE book_id=CAST(:book AS uuid)
        """),dict(book=uid(book))).mappings().first()
    if row is None:
        return SettingsRecord(SharingSettings())
    if uid(row["owner_user_id"]) != uid(owner):
        raise ValueError("OWNER_CHANGED")
    return SettingsRecord(SharingSettings(row["purchase_enabled"],row["inventory_view"],
        row["business_enabled"],row["revision"]),row["purchase_resumed_on"],
        row["inventory_resumed_on"],row["business_resumed_on"])


def transition(old, expected_revision, day, changes):
    if type(day) is not date:
        raise ValueError("DAY_SCOPE")
    settings = update_settings(old.settings, expected_revision, **changes)
    if all(getattr(old.settings, key) == value for key, value in changes.items()):
        return old
    return SettingsRecord(settings,
        day if not old.settings.purchase_enabled and settings.purchase_enabled else old.purchase_resumed_on,
        day if not old.settings.inventory_view and settings.inventory_view else old.inventory_resumed_on,
        day if not old.settings.business_enabled and settings.business_enabled else old.business_resumed_on)


def change_record(db, book, actor, expected_revision, day_provider, changes):
    from sqlalchemy import text
    book, actor = verified_owner(db, book, actor, lock=True)
    day = day_provider()  # sample only after acquiring the native owner lock
    old = read_record(db, book, actor)
    new = transition(old, expected_revision, day, changes)
    if new == old:
        return old
    values = dict(book=book,actor=actor,revision=new.settings.revision,
        purchase=new.settings.purchase_enabled,inventory=new.settings.inventory_view,
        business=new.settings.business_enabled,purchase_day=new.purchase_resumed_on,
        inventory_day=new.inventory_resumed_on,business_day=new.business_resumed_on,
        expected=expected_revision)
    row=db.execute(text("""
        INSERT INTO shared_management_setting_rc13
        (book_id,owner_user_id,purchase_enabled,inventory_view,business_enabled,revision,
         purchase_resumed_on,inventory_resumed_on,business_resumed_on)
        VALUES (CAST(:book AS uuid),CAST(:actor AS uuid),:purchase,:inventory,:business,:revision,
            :purchase_day,:inventory_day,:business_day)
        ON CONFLICT(book_id) DO UPDATE SET purchase_enabled=EXCLUDED.purchase_enabled,
          inventory_view=EXCLUDED.inventory_view,business_enabled=EXCLUDED.business_enabled,
          revision=EXCLUDED.revision,purchase_resumed_on=EXCLUDED.purchase_resumed_on,
          inventory_resumed_on=EXCLUDED.inventory_resumed_on,business_resumed_on=EXCLUDED.business_resumed_on,
          updated_at=now()
        WHERE shared_management_setting_rc13.owner_user_id=EXCLUDED.owner_user_id
          AND shared_management_setting_rc13.revision=:expected
        RETURNING revision
    """),values).first()
    if row is None or row[0] != new.settings.revision:
        raise ValueError("STALE_SETTINGS")
    if day_provider()!=day: raise ValueError("DAY_SCOPE_CHANGED")
    return new


def coupled_stock_admission(db, *, owner_pairs, viewer, actor, now, today):
    """Use only direct native purchase relations, within an existing consistent
    read-only transaction. Resume dates additionally fence prior-day imports."""
    from purchase_inventory_scope import admitted_grants, read_purchase_edges
    from dataclasses import replace
    viewer,actor=verified_owner(db,viewer,actor)
    if owner_pairs.get(viewer)!=actor:
        raise ValueError("BOOK_SCOPE")
    edges=read_purchase_edges(db,viewer=viewer,today=today,now=now)
    relevant={viewer}
    for e in edges: relevant.update((uid(e.host),uid(e.guest)))
    owners={}
    for b in sorted(relevant):
        if b not in owner_pairs: continue
        try: verified_owner(db,b,owner_pairs[b])
        except ValueError: continue
        owners[b]=owner_pairs[b]
    records={b:read_record(db,b,o) for b,o in owners.items()}
    grants=admitted_grants(edges,viewer=viewer,actor=actor,owners=owners,
        settings={b:r.settings for b,r in records.items()},today=today,now=now)
    # Determine which accepted native memberships have valid identities/bindings,
    # independently of master switches. Unresolved legacy memberships block a
    # shared import rather than silently returning a misleading partial total.
    structural={b:replace(r.settings,purchase_enabled=True,inventory_view=True)
                for b,r in records.items()}
    recognized=set()
    enabled=set()
    for edge in edges:
        if admitted_grants([edge],viewer=viewer,actor=actor,owners=owners,
                settings=structural,today=today,now=now):
            identified=uid(edge.invitation)
            recognized.add(identified)
            peer=uid(edge.guest) if uid(edge.host)==viewer else uid(edge.host)
            if records[peer].settings.purchase_enabled: enabled.add(identified)
    result=[]
    own=records[viewer]
    for grant in grants:
        peer=records[grant.source_book_id]
        start=max(d for d in (date.fromisoformat(grant.starts_on),own.purchase_resumed_on,
            own.inventory_resumed_on,peer.purchase_resumed_on) if d is not None)
        if start<=today: result.append(replace(grant,starts_on=start.isoformat()))
    return result,owners,recognized,enabled


def coupled_stock_grants(db, **kwargs):
    grants,owners,_,_=coupled_stock_admission(db,**kwargs)
    return grants,owners
