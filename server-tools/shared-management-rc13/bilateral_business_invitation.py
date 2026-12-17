"""RC14 native-direction bilateral invitation. Candidate, deliberately unmounted.

All mutating calls run under one caller-owned DB transaction, using the
existing ordered native book locks, native grant revisions and V107 history
trigger. No client-side two-POST acceptance, finance writes, or legacy history
reconstruction. Term/old-client guards must be wired to ALL native paths.
"""
from dataclasses import dataclass
from datetime import datetime
from uuid import UUID
from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field, StrictBool
from sqlalchemy import text
from management_settings_store import read_record

DURATION_DAYS=365

def uid(x): return str(UUID(str(x)))

class Conflict(ValueError): pass

@dataclass(frozen=True)
class Direction:
    state: str | None=None
    revision: int=0
    edit_allowed: bool=False
    edit_revision: int=0
    expired: bool=False

@dataclass(frozen=True)
class Offer:
    sender_allow_edit: bool
    expired: bool=False

@dataclass(frozen=True)
class Acceptance:
    forward: Direction
    reverse: Direction
    sender_edit: bool
    create_reverse: bool
    receiver_edit: bool
    reverse_outcome: str

def plan_accept(forward, reverse, offer, *, expected_revision, expected_reverse_revision,
                share_back, allow_edit, edit_enabled):
    if forward.revision!=expected_revision or reverse.revision!=expected_reverse_revision:
        raise Conflict("STALE_REVISION")
    if forward.state!="INVITED" or offer is None or offer.expired:
        raise Conflict("INVITATION_UNAVAILABLE")
    if type(share_back) is not bool or type(allow_edit) is not bool:
        raise ValueError("INVALID_CONSENT")
    if allow_edit and (not share_back or reverse.state=="ACTIVE"):
        raise Conflict("REVERSE_PERMISSION_REQUIRES_SEPARATE_CONSENT")
    if (offer.sender_allow_edit or allow_edit) and not edit_enabled:
        raise Conflict("EDIT_GATE_CLOSED")
    if share_back and reverse.state=="ACTIVE" and reverse.expired:
        raise Conflict("EXPIRED_REVERSE_REVOKE_FIRST")
    create=share_back and reverse.state!="ACTIVE"
    if create and reverse.state not in (None,"INVITED","DECLINED","REVOKED"):
        raise Conflict("INVALID_REVERSE_STATE")
    return Acceptance(
        Direction("ACTIVE",forward.revision+1,offer.sender_allow_edit,int(offer.sender_allow_edit)),
        Direction("ACTIVE",reverse.revision+1,allow_edit,int(allow_edit)) if create else reverse,
        offer.sender_allow_edit,create,allow_edit if create else False,
        "CREATED" if create else ("EXISTING" if reverse.state=="ACTIVE" and not reverse.expired else "UNCHANGED"))

def reverse_pair(p):
    return dict(s=p["r"],r=p["s"],so=p["ro"],ro=p["so"])

class NativeBusinessStore:
    def __init__(self, db, *, pair, lock_pair, history_guard, edit_enabled, assert_edit_owner):
        self.db=db
        self.pair=pair
        self.lock_pair=lock_pair
        self.history_guard=history_guard
        self.edit_enabled=edit_enabled
        self.assert_edit_owner=assert_edit_owner

    def scope(self, source, recipient, actor, action, *, lock):
        p=self.pair(source,recipient)
        actor=uid(actor)
        if actor not in (p["so"],p["ro"]) or (action=="invite" and actor!=p["so"]) or (action=="accept" and actor!=p["ro"]):
            raise ValueError("BOOK_SCOPE")
        if lock:
            self.lock_pair(self.db,p)
        else:
            # Same identity proof on GET without acquiring native book locks.
            owners=self.db.execute(text("""SELECT b.id,b.owner_user_id FROM books b
                JOIN users u ON u.id=b.owner_user_id AND u.is_active
                WHERE b.id IN (CAST(:s AS uuid),CAST(:r AS uuid)) AND NOT b.deleted AND NOT b.purged"""),p).all()
            if {uid(b):uid(o) for b,o in owners}!={p["s"]:p["so"],p["r"]:p["ro"]}:
                raise ValueError("BOOK_SCOPE")
        if self.history_guard(self.db) is not True: raise ValueError("HISTORY_GATE_CLOSED")
        # The integrated master setting mutation locks these same books.
        if not all(read_record(self.db,p[k],p[o]).settings.business_enabled for k,o in (("s","so"),("r","ro"))):
            raise Conflict("BUSINESS_SHARING_PAUSED")
        return p

    def assert_transaction_day(self):
        # Native V107 history trigger uses transaction now(); never create a
        # grant on the previous operating day after waiting for book locks.
        same=self.db.execute(text("""SELECT
            ((now() AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date
            =((statement_timestamp() AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date""")).scalar()
        if same is not True: raise Conflict("OPERATING_DAY_CHANGED")

    def direction(self,p):
        term_ok=active_term_sql().replace("now()", "statement_timestamp()")
        row=self.db.execute(text(f"""SELECT g.state,g.revision,g.source_owner_id,g.recipient_owner_id,
                COALESCE(e.allow_edit,false) AS edit_allowed,COALESCE(e.edit_revision,0) AS edit_revision,
                (g.state='ACTIVE' AND NOT ({term_ok})) AS expired
            FROM business_share_reset_rc1 g
            LEFT JOIN business_share_reset_edit_v2 e ON e.source_book_id=g.source_book_id
                AND e.recipient_book_id=g.recipient_book_id AND e.grant_revision=g.revision
            WHERE g.source_book_id=CAST(:s AS uuid) AND g.recipient_book_id=CAST(:r AS uuid)"""),p).mappings().first()
        if row is None: return Direction()
        if uid(row["source_owner_id"])!=p["so"] or uid(row["recipient_owner_id"])!=p["ro"]:
            raise Conflict("OWNER_CHANGED")
        return Direction(row["state"],row["revision"],row["edit_allowed"],row["edit_revision"],row["expired"])

    def offer(self,p,forward):
        if forward.state!="INVITED": return None
        row=self.db.execute(text("""SELECT source_owner_id,recipient_owner_id,sender_allow_edit,
                valid_until<=statement_timestamp() AS expired FROM business_share_bilateral_offer_rc14
            WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
                AND invite_revision=:revision"""),dict(**p,revision=forward.revision)).mappings().first()
        if row is None: return None
        if uid(row["source_owner_id"])!=p["so"] or uid(row["recipient_owner_id"])!=p["ro"]:
            raise Conflict("OWNER_CHANGED")
        return Offer(row["sender_allow_edit"],row["expired"])

    def put_direction(self,p,old,new):
        with_values=dict(**p,state=new.state,revision=new.revision,expected=old.revision)
        row=self.db.execute(text("""INSERT INTO business_share_reset_rc1
            (source_book_id,recipient_book_id,source_owner_id,recipient_owner_id,state,revision,updated_at)
            VALUES(CAST(:s AS uuid),CAST(:r AS uuid),CAST(:so AS uuid),CAST(:ro AS uuid),:state,:revision,now())
            ON CONFLICT(source_book_id,recipient_book_id) DO UPDATE SET
              state=EXCLUDED.state,revision=EXCLUDED.revision,updated_at=EXCLUDED.updated_at
            WHERE business_share_reset_rc1.revision=:expected
              AND business_share_reset_rc1.source_owner_id=EXCLUDED.source_owner_id
              AND business_share_reset_rc1.recipient_owner_id=EXCLUDED.recipient_owner_id
            RETURNING revision"""),with_values).first()
        if row is None or row[0]!=new.revision: raise Conflict("STALE_REVISION")

    def store_offer(self,p,new,allow_edit):
        self.db.execute(text("""INSERT INTO business_share_bilateral_offer_rc14
            (source_book_id,recipient_book_id,source_owner_id,recipient_owner_id,invite_revision,
            sender_allow_edit,created_at,valid_until)
            VALUES(CAST(:s AS uuid),CAST(:r AS uuid),CAST(:so AS uuid),CAST(:ro AS uuid),:rev,:allow,now(),now()+interval '365 days')"""),
            dict(**p,rev=new.revision,allow=allow_edit))

    def activate(self,p,old,new):
        self.put_direction(p,old,new)
        # Native V107 trigger must have created the exact accepted period in
        # this same transaction. Missing trigger or stale period rolls back both.
        period=self.db.execute(text("""SELECT 1 FROM business_share_history_period_v107
            WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
              AND source_owner_id=CAST(:so AS uuid) AND recipient_owner_id=CAST(:ro AS uuid)
              AND accept_revision=:rev AND accepted_at=now() AND end_day IS NULL
              AND start_day=((now() AT TIME ZONE 'Asia/Shanghai')-interval '5 hours')::date"""),
            dict(**p,rev=new.revision)).first()
        if period is None: raise Conflict("NATIVE_HISTORY_TRIGGER_MISSING")
        self.db.execute(text("""INSERT INTO business_share_bilateral_term_rc14
            (source_book_id,recipient_book_id,grant_revision,accepted_at,expires_at)
            VALUES(CAST(:s AS uuid),CAST(:r AS uuid),:rev,now(),now()+interval '365 days')"""),
            dict(**p,rev=new.revision))
        if new.edit_allowed:
            self.db.execute(text("""INSERT INTO business_share_reset_edit_v2
                (source_book_id,recipient_book_id,grant_revision,edit_revision,allow_edit,actor_id)
                VALUES(CAST(:s AS uuid),CAST(:r AS uuid),:revision,1,true,CAST(:so AS uuid))
                ON CONFLICT(source_book_id,recipient_book_id) DO UPDATE SET
                grant_revision=EXCLUDED.grant_revision,edit_revision=1,allow_edit=true,
                actor_id=EXCLUDED.actor_id,updated_at=now()"""),dict(**p,revision=new.revision))
        # False uses native revision fence: old edit rows cannot match a new revision.

    def options(self,p):
        forward=self.direction(p)
        reverse=self.direction(reverse_pair(p))
        return forward,reverse,self.offer(p,forward)

    def invite(self,p,expected_revision,expected_reverse_revision,allow_edit):
        self.assert_transaction_day()
        forward,reverse,_=self.options(p)
        if forward.revision!=expected_revision or reverse.revision!=expected_reverse_revision:
            raise Conflict("STALE_REVISION")
        if forward.state not in (None,"DECLINED","REVOKED"): raise Conflict("INVALID_INVITATION_STATE")
        if allow_edit:
            if not self.edit_enabled(): raise Conflict("EDIT_GATE_CLOSED")
            self.assert_edit_owner(self.db,p["so"],p["s"])
        new=Direction("INVITED",forward.revision+1)
        self.put_direction(p,forward,new)
        self.store_offer(p,new,allow_edit)
        self.assert_transaction_day()
        return new,reverse,Offer(allow_edit)

    def accept(self,p,expected_revision,expected_reverse_revision,share_back,allow_edit):
        self.assert_transaction_day()
        forward,reverse,offer=self.options(p)
        plan=plan_accept(forward,reverse,offer,expected_revision=expected_revision,
            expected_reverse_revision=expected_reverse_revision,share_back=share_back,
            allow_edit=allow_edit,edit_enabled=self.edit_enabled())
        if plan.sender_edit: self.assert_edit_owner(self.db,p["so"],p["s"])
        if plan.receiver_edit: self.assert_edit_owner(self.db,p["ro"],p["r"])
        self.activate(p,forward,plan.forward)
        if plan.create_reverse: self.activate(reverse_pair(p),reverse,plan.reverse)
        self.assert_transaction_day()
        # Offer may have expired during a long-running transaction. Roll back
        # the native grant, terms and both edit-consent rows together.
        confirmed_offer=self.offer(p,forward)
        if confirmed_offer is None or confirmed_offer!=offer or confirmed_offer.expired: raise Conflict("INVITATION_UNAVAILABLE")
        return plan

# NATIVE INTEGRATION CONTRACT: use exact native grant aliases/revision, for every
# current/history/read/modify/reference/replay authorization, not just new routes.
# Legacy grants without terms remain unchanged.
def active_term_sql(alias="g"):
    if alias != "g": raise ValueError("UNREVIEWED_ALIAS")
    return """NOT EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 bt
        WHERE bt.source_book_id=g.source_book_id AND bt.recipient_book_id=g.recipient_book_id
          AND bt.grant_revision=g.revision AND bt.expires_at<=now())
        AND (NOT EXISTS (SELECT 1 FROM business_share_bilateral_offer_rc14 bo
          WHERE bo.source_book_id=g.source_book_id AND bo.recipient_book_id=g.recipient_book_id
            AND bo.invite_revision=g.revision-1)
          OR EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 bt
          WHERE bt.source_book_id=g.source_book_id AND bt.recipient_book_id=g.recipient_book_id
            AND bt.grant_revision=g.revision AND bt.expires_at>now()))
        AND (g.updated_at < (SELECT activated_at FROM business_share_native_activation_rc15 WHERE singleton AND activated)
          OR EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 bt
          WHERE bt.source_book_id=g.source_book_id AND bt.recipient_book_id=g.recipient_book_id
            AND bt.grant_revision=g.revision AND bt.expires_at>now()))"""

def decorate_expired_grants(db,result):
    """Call after native edit/history decoration, for the live grant-list route.
    Project expiry without modifying the underlying revision or old period.
    Legacy readers already admit only ACTIVE, so EXPIRED cannot open data.
    """
    for item in result["grants"]:
        if item["state"]!="ACTIVE": continue
        row=db.execute(text("""SELECT expires_at<=now() AS expired
            FROM business_share_bilateral_term_rc14
            WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
              AND grant_revision=:rev"""),dict(s=item["source_book_id"],r=item["recipient_book_id"],
                rev=item["revision"])).mappings().first()
        if row is not None and row["expired"]:
            item.update(state="EXPIRED",edit_allowed=False,edit_revision=0,history_periods=[])
        elif row is None:
            # An ACTIVE revision following an RC14 invitation must have a term.
            # Never expose a half-accepted legacy bypass as active.
            prior=db.execute(text("""SELECT 1 FROM business_share_bilateral_offer_rc14
                WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
                  AND invite_revision=:rev"""),dict(s=item["source_book_id"],r=item["recipient_book_id"],
                    rev=item["revision"]-1)).first()
            if prior is not None:
                item.update(state="EXPIRED",edit_allowed=False,edit_revision=0,history_periods=[])
    return result


def guard_legacy_accept(db,p,revision):
    """Must run under native lock_pair, before legacy ACCEPT mutation/commit."""
    row=db.execute(text("""SELECT 1 FROM business_share_bilateral_offer_rc14
        WHERE source_book_id=CAST(:s AS uuid) AND recipient_book_id=CAST(:r AS uuid)
          AND invite_revision=:rev"""),dict(**p,rev=revision)).first()
    if row is not None: raise HTTPException(409,"请升级客户端后确认双方共享权限")

class PairBody(BaseModel):
    model_config=ConfigDict(extra="forbid")
    source:UUID
    recipient:UUID
    expected_revision:int=Field(ge=0,strict=True)
    expected_reverse_revision:int=Field(ge=0,strict=True)

class InviteBody(PairBody):
    allow_edit:StrictBool

class AcceptBody(PairBody):
    share_back:StrictBool
    allow_edit:StrictBool

def build_bilateral_router(*,session_factory,current_user,fully_enforced,pair,lock_pair,
        history_guard,edit_enabled,assert_edit_owner):
    router=APIRouter(prefix="/api/v1/shared-business-reset")
    def store(db): return NativeBusinessStore(db,pair=pair,lock_pair=lock_pair,
        history_guard=history_guard,edit_enabled=edit_enabled,assert_edit_owner=assert_edit_owner)
    def require_contract():
        if fully_enforced() is not True:
            raise HTTPException(404,"营业双向授权尚未开放")
    def wire(d): return dict(state=d.state,revision=d.revision,edit_allowed=d.edit_allowed,
        edit_revision=d.edit_revision,expired=d.expired)
    def payload(p,f,r,offer=None,**extra):
        return dict(contract=1,source=p["s"],recipient=p["r"],duration_days=DURATION_DAYS,
            forward=wire(f),reverse=wire(r),offer=None if offer is None else {
                "sender_allow_edit":offer.sender_allow_edit,"expired":offer.expired},
            edit_enabled=edit_enabled() is True,**extra)
    def fail(e):
        messages={
            "STALE_REVISION":"共享关系已变化，请刷新",
            "INVITATION_UNAVAILABLE":"邀请已变化、到期或需使用旧版单向接受",
            "EDIT_GATE_CLOSED":"营业修改授权尚未开启",
            "BUSINESS_SHARING_PAUSED":"双方均需开启共享营业",
            "OWNER_CHANGED":"账本所有者已变化，请核对",
            "EXPIRED_REVERSE_REVOKE_FIRST":"反向授权已到期，请先解除原授权",
            "INVALID_INVITATION_STATE":"已有邀请或共享关系，请刷新",
            "NATIVE_HISTORY_TRIGGER_MISSING":"营业历史授权待核对，未提交",
            "OPERATING_DAY_CHANGED":"营业日已变化，请刷新后重试",
        }
        raise HTTPException(409 if isinstance(e,Conflict) else 404,
            messages.get(str(e),"营业共享状态待核对") if isinstance(e,Conflict) else "营业共享不可用") from e
    @router.get("/bilateral-options")
    def options(source:UUID,recipient:UUID,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
                st=store(db);p=st.scope(source,recipient,user.id,"read",lock=False)
                return payload(p,*st.options(p))
        except ValueError as e: fail(e)
    @router.post("/bilateral-invite")
    def invite(body:InviteBody,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                st=store(db);p=st.scope(body.source,body.recipient,user.id,"invite",lock=True)
                return payload(p,*st.invite(p,body.expected_revision,body.expected_reverse_revision,body.allow_edit))
        except ValueError as e: fail(e)
    @router.post("/bilateral-accept")
    def accept(body:AcceptBody,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                st=store(db);p=st.scope(body.source,body.recipient,user.id,"accept",lock=True)
                result=st.accept(p,body.expected_revision,body.expected_reverse_revision,body.share_back,body.allow_edit)
                return payload(p,result.forward,result.reverse,reverse_outcome=result.reverse_outcome)
        except ValueError as e: fail(e)
    return router
