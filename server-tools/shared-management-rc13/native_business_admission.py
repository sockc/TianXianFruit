"""RC15 adapters for native shared-business admission; not a deployment.

All material data queries must include the predicate in the SAME statement.
All writes and replays must additionally hold native ordered book locks.
"""
import os
from datetime import timezone
from fastapi import HTTPException
from sqlalchemy import text
from bilateral_business_invitation import active_term_sql, guard_legacy_accept
from management_settings_store import read_record

FLAG = "TIANXIAN_SHARED_BUSINESS_NATIVE_RC15"
LATCH = "public.business_share_native_activation_rc15"
_DENIED = "共享营业暂时停用或授权待核对"

def mode(db):
    """No old route fallback after activation, including flag-off or bad schema."""
    enabled = os.environ.get(FLAG) == "1"
    # Pre-migration no table is legitimate only when the flag is closed.
    present = db.execute(text("SELECT to_regclass('" + LATCH + "')")).scalar()
    if not present:
        if enabled or db.execute(text("SELECT to_regclass('public.business_share_bilateral_term_rc14')")).scalar():
            raise HTTPException(503, _DENIED)
        return False
    activated = db.execute(text("SELECT activated FROM " + LATCH + " WHERE singleton")).scalar()
    if activated is False and not enabled:
        # An accidentally reset latch must not reopen already-managed grants.
        for table in ("business_share_bilateral_term_rc14", "business_share_bilateral_offer_rc14",
                      "shared_management_setting_rc13"):
            if db.execute(text("SELECT EXISTS(SELECT 1 FROM " + table + ")")).scalar() is not False:
                raise HTTPException(503, _DENIED)
        return False
    if activated is True and enabled:
        timestamp_ok=db.execute(text("SELECT activated_at IS NOT NULL AND activated_at<=statement_timestamp() FROM "+LATCH+" WHERE singleton")).scalar()
        if timestamp_ok is not True: raise HTTPException(503,_DENIED)
        history = db.execute(text("SELECT activated FROM business_share_activation_v107 WHERE singleton")).scalar()
        if history is True and os.environ.get("TIANXIAN_SHARED_BUSINESS_HISTORY_V107") == "1":
            return True
        raise HTTPException(503, _DENIED)
    raise HTTPException(503 if enabled else 404, _DENIED)

TERM = "(" + active_term_sql().replace("now()", "statement_timestamp()") + ")"
DAY = "CAST(CAST(:day AS text) AS date)"

def settings_condition(*, dated):
    conditions = []
    for book, owner in (("source_book_id","source_owner_id"), ("recipient_book_id","recipient_owner_id")):
        conditions.append(f"""EXISTS (SELECT 1 FROM books nb JOIN users nu ON nu.id=nb.owner_user_id
          WHERE nb.id=g.{book} AND nb.owner_user_id=g.{owner}
            AND NOT nb.deleted AND NOT nb.purged AND nu.is_active)""")
        # A row owned by a previous owner is a mismatch, NEVER a default-on.
        fence = f" OR (ms.business_resumed_on IS NOT NULL AND ms.business_resumed_on>{DAY})" if dated else ""
        conditions.append(f"""NOT EXISTS (SELECT 1 FROM shared_management_setting_rc13 ms
          WHERE ms.book_id=g.{book}
          AND (ms.owner_user_id<>g.{owner} OR NOT ms.business_enabled{fence}))""")
    return " AND ".join(conditions)

def active_condition(*, dated):
    return f"(g.state='ACTIVE' AND {TERM} AND {settings_condition(dated=dated)})"

def restrict_snapshot(sql):
    """Reviewed native SQL: exactly one terminal anchor, unchanged bind contract."""
    tail = "ORDER BY x.sync_id LIMIT :lim"
    if sql.count(tail) != 1 or sql.count("FROM business_share_reset_rc1 g") != 1:
        raise ValueError("UNREVIEWED_SNAPSHOT_QUERY")
    return sql.replace(tail, "AND " + active_condition(dated=True) + " " + tail)

def restrict_history_period(period):
    """Clip *each* historical acceptance to its own term, not today's revision.

    Expiration day may be partly authorized; use the operating-day boundary
    conservatively for historical data and omit that day after expiration.
    """
    anchor = "AND hp.start_day<="
    if period.count(anchor) != 1:
        raise ValueError("UNREVIEWED_HISTORY_PERIOD")
    # Historical acceptance range must not extend over expired days during a
    # subsequently revoked/reinvited gap. Legacy periods without term are kept.
    extra = f"""AND NOT EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 ht
          WHERE ht.source_book_id=hp.source_book_id AND ht.recipient_book_id=hp.recipient_book_id
            AND ht.grant_revision=hp.accept_revision
            AND ht.expires_at<=statement_timestamp()
            AND {DAY}>=((ht.expires_at AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date)
        AND (hp.accepted_at < (SELECT activated_at FROM business_share_native_activation_rc15 WHERE singleton AND activated)
          OR EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 ht
              WHERE ht.source_book_id=hp.source_book_id AND ht.recipient_book_id=hp.recipient_book_id
                AND ht.grant_revision=hp.accept_revision))
        AND NOT EXISTS (SELECT 1 FROM business_share_bilateral_offer_rc14 ho
          WHERE ho.source_book_id=hp.source_book_id AND ho.recipient_book_id=hp.recipient_book_id
            AND ho.invite_revision=hp.accept_revision-1
            AND NOT EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 ht
              WHERE ht.source_book_id=hp.source_book_id AND ht.recipient_book_id=hp.recipient_book_id
                AND ht.grant_revision=hp.accept_revision))
        """
    return period.replace(anchor, extra + anchor)

def restrict_history_snapshot(sql, period):
    if sql.count(period) != 1: raise ValueError("UNREVIEWED_HISTORY_QUERY")
    return restrict_snapshot(sql.replace(period, restrict_history_period(period)))

def restrict_authorized_day(sql, period):
    """Native historical edit/reference/day authorization. No separate TOCTOU check."""
    if sql.count(period) != 1 or sql.count("FROM business_share_reset_rc1 g") != 1:
        raise ValueError("UNREVIEWED_DAY_QUERY")
    return sql.replace(period, restrict_history_period(period)) + " AND " + active_condition(dated=True)

def restrict_edit_grant(sql):
    if sql.count("FROM business_share_reset_rc1 g") != 1 or not sql.rstrip().endswith("CAST(:r AS uuid)"):
        raise ValueError("UNREVIEWED_EDIT_QUERY")
    return sql + " AND " + active_condition(dated=False)

def guard_legacy_change(db, p, action, revision):
    """Run after native lock + identity + CAS checks; DECLINE/REVOKE/LEAVE stay available."""
    if action == "INVITE":
        raise HTTPException(409, "请升级客户端后设置营业共享权限")
    if action != "ACCEPT": return
    guard_legacy_accept(db,p,revision)
    # Pre-RC14 invitations can still be explicitly accepted as single direction.
    # The new accepted direction gets a term; no implied edit or reverse consent.
    if not all(read_record(db,p[k],p[o]).settings.business_enabled
               for k,o in (("s","so"),("r","ro"))):
        raise HTTPException(409,"双方均需开启共享营业")

def term_for_legacy_accept(db,p,revision):
    """Same transaction as native ACCEPT + V107 trigger. Roll back on any failure."""
    params=dict(**p,rev=revision)
    period=db.execute(text("""SELECT 1 FROM business_share_history_period_v107
        WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
          AND source_owner_id=CAST(:so AS uuid) AND recipient_owner_id=CAST(:ro AS uuid)
          AND accept_revision=:rev AND accepted_at=now() AND end_day IS NULL
          AND start_day=((now() AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date
          AND start_day=((statement_timestamp() AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date"""),params).first()
    if period is None: raise HTTPException(409,"营业历史授权待核对，未提交")
    db.execute(text("""INSERT INTO business_share_bilateral_term_rc14
        (source_book_id,recipient_book_id,grant_revision,accepted_at,expires_at)
        VALUES(CAST(:s AS uuid),CAST(:r AS uuid),:rev,now(),now()+interval '365 days')"""),params)

def decorate_grants(db, result):
    """Native list is advisory; retain inactive cards but omit edit/history data.
    Re-read under exact revision and identity. A changed pair must fail closed.
    """
    for item in result["grants"]:
        if item["state"] != "ACTIVE": continue
        p=dict(s=item["source_book_id"],r=item["recipient_book_id"],rev=item["revision"])
        row=db.execute(text(f"""SELECT {TERM} AS term_ok,
              ({settings_condition(dated=False)}) AS settings_ok,
              ss.business_resumed_on AS source_resume, rs.business_resumed_on AS recipient_resume,
              t.expires_at AS expires_at
            FROM business_share_reset_rc1 g
            LEFT JOIN shared_management_setting_rc13 ss ON ss.book_id=g.source_book_id
            LEFT JOIN shared_management_setting_rc13 rs ON rs.book_id=g.recipient_book_id
            LEFT JOIN business_share_bilateral_term_rc14 t ON t.source_book_id=g.source_book_id
              AND t.recipient_book_id=g.recipient_book_id AND t.grant_revision=g.revision
            WHERE g.source_book_id=CAST(:s AS uuid) AND g.recipient_book_id=CAST(:r AS uuid)
              AND g.revision=:rev AND g.state='ACTIVE'"""),p).mappings().first()
        if row is not None and row["expires_at"] is not None:
            item["expires_at"]=row["expires_at"].astimezone(timezone.utc).isoformat().replace("+00:00","Z")
        if row is None or row["term_ok"] is not True or row["settings_ok"] is not True:
            item.update(state="EXPIRED" if row is not None and row["term_ok"] is not True else "PAUSED",
                        edit_allowed=False,edit_revision=0,history_periods=[])
            continue
        # Use the actual per-acceptance term, not an unbounded prior native period.
        # Resume fence deliberately hides earlier dates rather than guessing gaps.
        periods=db.execute(text("""SELECT hp.start_day,
             LEAST(hp.end_day, CASE WHEN ht.expires_at<=statement_timestamp()
               THEN ((ht.expires_at AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date END) AS end_day
            FROM business_share_history_period_v107 hp
            JOIN business_share_reset_rc1 g ON hp.source_book_id=g.source_book_id
              AND hp.recipient_book_id=g.recipient_book_id
              AND hp.source_owner_id=g.source_owner_id AND hp.recipient_owner_id=g.recipient_owner_id
            LEFT JOIN business_share_bilateral_term_rc14 ht ON ht.source_book_id=hp.source_book_id
              AND ht.recipient_book_id=hp.recipient_book_id AND ht.grant_revision=hp.accept_revision
            WHERE g.source_book_id=CAST(:s AS uuid) AND g.recipient_book_id=CAST(:r AS uuid)
              AND g.revision=:rev AND g.state='ACTIVE'
              AND (hp.accepted_at < (SELECT activated_at FROM business_share_native_activation_rc15 WHERE singleton AND activated) OR ht.grant_revision IS NOT NULL)
              AND NOT (ht.grant_revision IS NULL AND EXISTS(
                 SELECT 1 FROM business_share_bilateral_offer_rc14 ho
                 WHERE ho.source_book_id=hp.source_book_id AND ho.recipient_book_id=hp.recipient_book_id
                   AND ho.invite_revision=hp.accept_revision-1))
            ORDER BY hp.start_day,hp.accept_revision"""),p).mappings().all()
        result_periods=[]
        for period in periods:
            start=max(d for d in (period["start_day"],row["source_resume"],row["recipient_resume"]) if d is not None)
            end=period["end_day"]
            if end is None or start<end:
                result_periods.append(dict(start_day=start.isoformat(),end_day=end.isoformat() if end else None))
        item["history_periods"]=result_periods
    return result
