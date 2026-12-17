"""Unmounted replacement for RC7 stock routes, plus owner-scoped import decision.
Requires proven native enforcement. No independent grant writes or reads.
"""
from datetime import datetime, timedelta, timezone
from uuid import UUID
from fastapi import APIRouter, Depends, HTTPException, Response
from sqlalchemy import text
from grant_lifecycle import valid_day
from management_settings_store import verified_owner, read_record, coupled_stock_admission
from purchase_inventory_scope import TZ, read_native_memberships

def import_mode(*, purchase_enabled, inventory_view, memberships, grants,
                requested_day, today, import_enabled, unresolved=False):
    if not purchase_enabled:
        return "PERSONAL", None
    if unresolved:
        return "BLOCKED", "SHARED_SCOPE_UNAVAILABLE"
    if not memberships:
        return "PERSONAL", None
    if not inventory_view:
        return "BLOCKED", "INVENTORY_VIEW_DISABLED"
    if not grants:
        return "BLOCKED", "SHARED_SCOPE_UNAVAILABLE"
    if requested_day != today:
        return "BLOCKED", "CURRENT_DAY_ONLY"
    if not import_enabled:
        return "BLOCKED", "IMPORT_GATE_CLOSED"
    return "SHARED", None

def inventory_context(db,book_id,actor,day,configured_owners,clock):
    """Caller has already started a repeatable-read, read-only transaction."""
    viewer,actor=verified_owner(db,book_id,actor)
    now=clock()
    if now.tzinfo is None: raise ValueError("CLOCK")
    today=(now.astimezone(TZ)-timedelta(hours=5)).date()
    requested=valid_day(day)
    configured=configured_owners()
    own=read_record(db,viewer,actor).settings
    memberships=read_native_memberships(db,viewer=viewer,actor=actor,today=today,now=now)
    grants,owners,recognized,enabled=coupled_stock_admission(db,owner_pairs=configured,viewer=viewer,
        actor=actor,now=now,today=today)
    scope={viewer,*(g.source_book_id for g in grants)}
    args=dict(viewer=viewer,viewer_owner=actor,day=today.isoformat(),grants=grants,
        owners={b:owners[b] for b in scope},authorized_books=scope)
    return today,requested,own,enabled,memberships!=recognized,args

def coupled_snapshot(db,book_id,actor,day,configured_owners,read_snapshot,clock):
    today,requested,own,_,unresolved,args=inventory_context(db,book_id,actor,day,configured_owners,clock)
    if requested!=today.isoformat() or not own.inventory_view or not own.purchase_enabled or unresolved:
        raise HTTPException(409,"共享库存不可用")
    return read_snapshot(db,**args)

def build_coupled_inventory_router(*, session_factory, current_user,
    configured_owners, fully_enforced, stock_enabled, import_enabled,
    read_snapshot, read_import, clock=lambda: datetime.now(timezone.utc),
    include_stock_routes=True,enforce_db=None):
    router=APIRouter(prefix="/api/v1")
    def require_contract():
        if fully_enforced() is not True:
            raise HTTPException(404,"共享管理升级尚未启用")
    def context(db, book_id, user, day):
        db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
        if enforce_db is not None: enforce_db(db)
        return inventory_context(db,book_id,user.id,day,configured_owners,clock)
    def retired():
        require_contract()
        raise HTTPException(410,"共享库存随共享采购授权，无需单独管理")
    def grants(user=Depends(current_user)):
        retired()
    def grant(user=Depends(current_user)):
        retired()
    def old_import(user=Depends(current_user)):
        retired()
    def snapshot(book_id:UUID,day:str,response:Response,user=Depends(current_user)):
        require_contract()
        if stock_enabled() is not True: raise HTTPException(404,"共享库存未开启")
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                today,requested,own,memberships,unresolved,args=context(db,book_id,user,day)
                if requested!=today.isoformat() or not own.inventory_view or not own.purchase_enabled or unresolved:
                    raise HTTPException(409,"共享库存不可用")
                return read_snapshot(db,**args)
        except ValueError as e:
            raise HTTPException(404,"共享库存不可用") from e
    if include_stock_routes:
        router.add_api_route("/shared-inventory/grants",grants,methods=["GET"])
        router.add_api_route("/shared-inventory/grant",grant,methods=["POST"])
        router.add_api_route("/shared-inventory/import-reference",old_import,methods=["GET"])
        router.add_api_route("/shared-inventory/snapshot",snapshot,methods=["GET"])
    @router.get("/shared-management/inventory-import")
    def inventory_import(book_id:UUID,day:str,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                today,requested,own,memberships,unresolved,args=context(db,book_id,user,day)
                mode,reason=import_mode(purchase_enabled=own.purchase_enabled,
                    inventory_view=own.inventory_view,memberships=memberships,grants=args["grants"],
                    requested_day=requested,today=today.isoformat(),unresolved=unresolved,
                    import_enabled=stock_enabled() is True and import_enabled() is True and read_import is not None)
                result=dict(contract=1,book_id=args["viewer"],day=requested,mode=mode)
                if mode=="SHARED": result["reference"]=read_import(db,**args)
                elif reason: result["reason"]=reason
                return result
        except ValueError as e:
            raise HTTPException(404,"共享库存导入不可用") from e
    return router
