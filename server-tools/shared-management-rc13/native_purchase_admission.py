"""RC16 native purchase master/date admission; caller retains native transactions.

All cross-book writes must already hold ordered book locks. Existing grant
states, payer mapping, personal records, original financial writers untouched.
"""
from datetime import date, datetime, time, timedelta, timezone
from uuid import UUID
from fastapi import HTTPException
from sqlalchemy import text
if __package__:
    from .native_business_admission import mode
    from .management_settings_store import read_record, verified_owner
    from .purchase_inventory_scope import TZ, uid
else:
    from native_business_admission import mode
    from management_settings_store import read_record, verified_owner
    from purchase_inventory_scope import TZ, uid

def fail(detail="共享采购已暂停或账本授权待核对"):
    raise HTTPException(403,detail)

def enabled_book(db,bid,actor):
    try:
        b,o=verified_owner(db,bid,actor)
        r=read_record(db,b,o)
    except ValueError: fail()
    if not r.settings.purchase_enabled: fail()
    return r

def require_pair(db,row,day=None):
    """A bound native invitation, not membership via another ledger or user."""
    if row.get("recipient_book_id_v82") is None: fail("请在共享管理中绑定本人账本")
    if uid(row["host_book_id"])==uid(row["recipient_book_id_v82"]): fail()
    host=enabled_book(db,row["host_book_id"],row["inviter_user_id"])
    guest=enabled_book(db,row["recipient_book_id_v82"],row["recipient_user_id"])
    if day is not None:
        if type(day) is not date: fail()
        if any(x.purchase_resumed_on is not None and day<x.purchase_resumed_on for x in (host,guest)):
            fail("采购日期不在恢复共享后的授权范围内")
    return host,guest

def pair_for_accept(db,row,recipient_book):
    if recipient_book is None: fail("请在共享管理中绑定本人账本")
    return require_pair(db,dict(row,recipient_book_id_v82=recipient_book))

def annual_window(start,now):
    """Only newly created v79 invites use a fixed operating-day annual window."""
    if type(start) is not date or now.tzinfo is None: raise ValueError("共享日期无效")
    today=(now.astimezone(TZ)-timedelta(hours=5)).date()
    if not 0<=(start-today).days<=365: raise ValueError("共享开始日期超出允许范围")
    end=start+timedelta(days=364)
    return end,datetime.combine(end+timedelta(days=1),time(5),tzinfo=TZ).astimezone(timezone.utc)

def require_day_if_enabled(db,grant,day):
    if mode(db): require_pair(db,grant,day)

def pair_sql(*,dated=False):
    """Exact aliases in native v82/day and v84/import discovery; no client SQL."""
    fence=" OR (ms.purchase_resumed_on IS NOT NULL AND ms.purchase_resumed_on>:day)" if dated else ""
    return f"""i.recipient_book_id_v82 IS NOT NULL AND h.id<>g.id
        AND g.owner_user_id=i.recipient_user_id AND NOT g.deleted AND NOT g.purged
        AND NOT EXISTS (SELECT 1 FROM shared_management_setting_rc13 ms
          WHERE ms.book_id=h.id AND (ms.owner_user_id<>h.owner_user_id OR NOT ms.purchase_enabled{fence}))
        AND NOT EXISTS (SELECT 1 FROM shared_management_setting_rc13 ms
          WHERE ms.book_id=g.id AND (ms.owner_user_id<>g.owner_user_id OR NOT ms.purchase_enabled{fence}))"""

def restrict_day_sql(sql,*,lock=False):
    anchor="ORDER BY i.id FOR SHARE OF i"
    if sql.count(anchor)!=1: raise ValueError("UNREVIEWED_PURCHASE_DAY")
    # Initial discovery takes no invitation lock; acquire books in native
    # sorted order before re-reading/locking the exact invitation identities.
    tail="ORDER BY i.id"
    if lock: tail="AND CAST(i.id AS text)=ANY(string_to_array(:locked_ids,',')) ORDER BY i.id FOR SHARE OF i"
    actor_anchor="AND (i.recipient_user_id=:uid OR (h.owner_user_id=:uid AND h.id=:current))"
    if sql.count(actor_anchor)!=1:raise ValueError("UNREVIEWED_PURCHASE_VIEWER")
    sql=sql.replace(actor_anchor,"AND ((i.recipient_user_id=:uid AND g.id=:current) OR (h.owner_user_id=:uid AND h.id=:current))")
    return sql.replace(anchor,"AND "+pair_sql(dated=True)+" "+tail)

def read_day(db,sql,params):
    """No settings/owner toggle or revoke may bypass the locked final snapshot.
    Newly accepted edges appearing after initial discovery wait until next GET.
    """
    first=db.execute(text(restrict_day_sql(sql)),params).mappings().all()
    if not first:return []
    ids=sorted({uid(r[k]) for r in first for k in ("host_book_id","recipient_book_id_v82")})
    # Same ordered books -> invitation lock order as accept/complete.
    rows=db.execute(text("""SELECT id FROM books
        WHERE CAST(id AS text)=ANY(string_to_array(:ids,',')) ORDER BY id FOR UPDATE"""),
        dict(ids=",".join(ids))).all()
    if {uid(x[0]) for x in rows}!=set(ids): fail()
    allowed={uid(r["id"]):(uid(r["host_book_id"]),uid(r["recipient_book_id_v82"])) for r in first}
    selected=db.execute(text(restrict_day_sql(sql,lock=True)),dict(**params,locked_ids=",".join(sorted(allowed)))).mappings().all()
    for row in selected:
        if allowed.get(uid(row["id"]))!=(uid(row["host_book_id"]),uid(row["recipient_book_id_v82"])): fail()
    # current book must be the authenticated viewer. Native query includes
    # guest account OR host book; current_book_id is checked before this call.
    return selected

def restrict_discovery(sql,*,work):
    anchor="AND hu.is_active AND gu.is_active AND ((h.id=:bid AND h.owner_user_id=:uid) OR (g.id=:bid AND g.owner_user_id=:uid))"
    if sql.count(anchor)!=1:raise ValueError("UNREVIEWED_DISCOVERY")
    sql=sql.replace(anchor,anchor+" AND "+pair_sql())
    # Include both parties' resume fences in the *same* discovery query so
    # dates during/preceding the latest pause cannot be queued for import.
    start="s.purchase_date AS starts_on,"
    latest="""GREATEST(s.purchase_date,
          (SELECT ms.purchase_resumed_on FROM shared_management_setting_rc13 ms WHERE ms.book_id=h.id),
          (SELECT ms.purchase_resumed_on FROM shared_management_setting_rc13 ms WHERE ms.book_id=g.id)) AS starts_on,"""
    if sql.count(start)!=1:raise ValueError("UNREVIEWED_DISCOVERY_START")
    sql=sql.replace(start,latest)
    # Both hints use current active grant state. Work already bounds dates;
    # state token includes adjusted start to invalidate its old cached hint.
    return sql

def relation_metadata(db,invitation_id,revision):
    """Management metadata, not data admission. Preserve status for revoke/bind."""
    from app.routers.purchase_collab_v71 import get_invitation
    row=get_invitation(db,UUID(uid(invitation_id)))
    if row is None or row["revision"]!=revision or row["status"]!="ACCEPTED" or row["state"]!="OPEN" or row["expires_at"]<=datetime.now(timezone.utc):
        return {"effective":False,"effective_from":None}
    try:
        host,guest=require_pair(db,row)
    except HTTPException as exc:
        if exc.status_code!=403:raise
        return {"effective":False,"effective_from":None}
    start=max(x for x in (row["purchase_date"],host.purchase_resumed_on,guest.purchase_resumed_on) if x is not None)
    return {"effective":True,"effective_from":start.isoformat()}
