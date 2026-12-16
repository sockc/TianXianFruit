"""Unmounted FastAPI RC3B router. Bind only after exact production audit.

The snapshot reader is a trusted server adapter, not supplied by HTTP clients.
It must read only the given authorized books within the supplied read-only
transaction and return the fixed quantity-only snapshot contract.
"""
import os
from dataclasses import asdict
from typing import Literal
from uuid import UUID
from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import text
from grant_lifecycle import visible_grants, valid_day, uid
from grant_store import owners_for, persist_change, read_incoming, read_management

GATE = "TIANXIAN_SHARED_INVENTORY_RC3"
IMPORT_GATE = "TIANXIAN_SHARED_INVENTORY_IMPORT_RC5"

class GrantChange(BaseModel):
    model_config = ConfigDict(extra="forbid")
    source_book: UUID
    recipient_book: UUID
    action: Literal["invite", "accept", "reject", "revoke"]
    expected_revision: int = Field(ge=0, strict=True)

def build_router(*, session_factory, current_user, configured_owners, operating_day,
                 read_snapshot, read_import=None):
    router = APIRouter(prefix="/api/v1/shared-inventory")

    def enabled():
        if os.environ.get(GATE) != "1":
            raise HTTPException(404, "共享库存未开启")

    def fail(exc):
        code = str(exc)
        if code in ("STALE_REVISION", "INVALID_TRANSITION"):
            raise HTTPException(409, "共享状态已变化，请重新读取") from exc
        if code == "INVALID_DAY":
            raise HTTPException(422, "日期无效") from exc
        raise HTTPException(404, "共享库存不可用") from exc

    @router.post("/grant")
    def grant(body: GrantChange, response: Response, user=Depends(current_user)):
        enabled()
        response.headers["Cache-Control"] = "no-store"
        try:
            with session_factory() as db, db.begin():
                value = persist_change(db, configured_owners=configured_owners(),
                    actor=uid(user.id), source_book=body.source_book,
                    recipient_book=body.recipient_book, action=body.action,
                    expected_revision=body.expected_revision, server_day=operating_day())
                return asdict(value)
        except ValueError as exc:
            fail(exc)

    @router.get("/grants")
    def grants(book_id: UUID, response: Response, user=Depends(current_user)):
        enabled()
        response.headers["Cache-Control"] = "no-store"
        try:
            with session_factory() as db, db.begin():
                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
                return read_management(db, uid(book_id), uid(user.id), configured_owners())
        except ValueError as exc:
            fail(exc)

    @router.get("/import-reference")
    def import_reference(book_id: UUID, day: str, response: Response, user=Depends(current_user)):
        enabled()
        if os.environ.get(IMPORT_GATE) != "1" or read_import is None:
            raise HTTPException(404, "共享库存导入未开启")
        response.headers["Cache-Control"] = "no-store"
        try:
            viewer, actor = uid(book_id), uid(user.id)
            today = valid_day(operating_day())
            if valid_day(day) != today:
                raise ValueError("BOOK_OR_DAY_SCOPE")
            with session_factory() as db, db.begin():
                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
                configured = configured_owners()
                owners = owners_for(db, (viewer,), configured)
                if owners.get(viewer) != actor:
                    raise ValueError("BOOK_OR_DAY_SCOPE")
                shares = read_incoming(db, viewer, actor)
                owners.update(owners_for(db, (s.source_book for s in shares), configured))
                grants = visible_grants(shares, viewer_book=viewer, viewer_owner=actor,
                    owners=owners, server_day=today, requested_day=today)
                if not grants:
                    raise HTTPException(409, "没有有效的接收库存授权")
                scope = {viewer, *(g.source_book_id for g in grants)}
                return read_import(db, viewer=viewer, viewer_owner=actor, day=today,
                    grants=grants, owners={b:owners[b] for b in scope}, authorized_books=scope)
        except ValueError as exc:
            fail(exc)

    @router.get("/snapshot")
    def snapshot(book_id: UUID, day: str, response: Response, user=Depends(current_user)):
        enabled()
        response.headers["Cache-Control"] = "no-store"
        try:
            viewer, actor = uid(book_id), uid(user.id)
            today = valid_day(operating_day())
            if valid_day(day) != today:
                raise ValueError("BOOK_OR_DAY_SCOPE")
            with session_factory() as db, db.begin():
                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))
                configured = configured_owners()
                owners = owners_for(db, (viewer,), configured)
                if owners.get(viewer) != actor:
                    raise ValueError("BOOK_OR_DAY_SCOPE")
                shares = read_incoming(db, viewer, actor)
                owners.update(owners_for(db, (s.source_book for s in shares), configured))
                grants = visible_grants(shares, viewer_book=viewer, viewer_owner=actor,
                    owners=owners, server_day=today, requested_day=day)
                scope = {viewer, *(g.source_book_id for g in grants)}
                payload = read_snapshot(db, viewer=viewer, viewer_owner=actor,
                    day=day, grants=grants, owners={b: owners[b] for b in scope},
                    authorized_books=scope)
                # Read-only transaction cannot commit modifications. The exact
                # snapshot schema and purchase/coverage adapter are RC3C work.
                return payload
        except ValueError as exc:
            fail(exc)

    return router
