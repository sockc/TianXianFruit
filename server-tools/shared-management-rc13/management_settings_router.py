"""Unmounted authenticated per-owner settings API.
Do not advertise version 1 until every native purchase/business read, mutation,
replay, automatic import, and history path enforces switches and pause fences.
"""
from datetime import date
from uuid import UUID
from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field, StrictBool
from sqlalchemy import text
from management_settings_store import verified_owner, read_record, change_record

class SettingsChange(BaseModel):
    model_config=ConfigDict(extra="forbid")
    book_id: UUID
    expected_revision: int=Field(ge=0,strict=True)
    purchase_enabled: StrictBool | None=None
    inventory_view: StrictBool | None=None
    business_enabled: StrictBool | None=None

def build_settings_router(*,session_factory,current_user,operating_day,fully_enforced,enforce_db=None):
    router=APIRouter(prefix="/api/v1/shared-management")
    def require_contract():
        if fully_enforced() is not True:
            raise HTTPException(404,"共享管理升级尚未启用")
    def payload(book,record):
        s=record.settings
        return {"contract":1,"book_id":book,"revision":s.revision,
            "purchase_enabled":s.purchase_enabled,"inventory_view":s.inventory_view,
            "business_enabled":s.business_enabled,"inventory_coupled":True}
    def fail(e):
        raise HTTPException(409 if str(e) in ("STALE_SETTINGS","DAY_SCOPE_CHANGED") else 404,"共享管理设置不可用或已变化") from e
    @router.get("/settings")
    def read(book_id:UUID,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        try:
            with session_factory() as db,db.begin():
                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
                if enforce_db is not None: enforce_db(db)
                b,o=verified_owner(db,book_id,user.id)
                return payload(b,read_record(db,b,o))
        except ValueError as e: fail(e)
    @router.post("/settings")
    def change(body:SettingsChange,response:Response,user=Depends(current_user)):
        require_contract()
        response.headers["Cache-Control"]="no-store"
        changes={k:v for k,v in body.model_dump(exclude_unset=True).items()
                 if k in ("purchase_enabled","inventory_view","business_enabled")}
        try:
            with session_factory() as db,db.begin():
                if enforce_db is not None: enforce_db(db)
                record=change_record(db,body.book_id,user.id,body.expected_revision,
                    lambda:date.fromisoformat(operating_day()),changes)
                return payload(str(body.book_id),record)
        except ValueError as e: fail(e)
    return router
