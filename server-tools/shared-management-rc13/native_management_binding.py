"""Closed-contract binding for exact native-source candidate. No production enable."""
import os
from fastapi import APIRouter, HTTPException
from . import native_business_admission as admission
from .management_settings_router import build_settings_router
from .bilateral_business_invitation import build_bilateral_router
from .coupled_inventory_router import build_coupled_inventory_router
# Must remain false until direct_v115/legacy coverage and real PG evidence pass.
FULL_NATIVE_COVERAGE = False

def make_router():
    from app.database import SessionLocal
    from app.security import get_current_user
    from app.models import Book, SyncRecord, User
    from app.permissions import require_book_permission
    from app.routers import business_share_reset_rc1 as first, business_share_reset_edit_v2 as edit
    from app.routers import business_share_history_v107 as history
    from app.routers.purchase_product_policy_v85 import choose_product
    from app.routers.purchase_import_transaction_v84 import related,row_digest
    from app.routers.purchase_source_proof_v84 import source_complete
    from app.routers.purchase_import_policy_v84 import amount_sum_matches
    from app.shared_inventory_rc6.binding import configured_owners,operating_day
    from app.shared_inventory_rc6.snapshot_reader import make_reader
    from app.shared_inventory_rc6.prior_import_reader import make_prior_import_reader
    from uuid import UUID
    def full():
        # Explicit closed in this RC. Not an environment-only escape hatch.
        return FULL_NATIVE_COVERAGE is True and os.environ.get(admission.FLAG)=="1"
    def require_db(db):
        if not full() or not admission.mode(db):raise HTTPException(404,"共享管理升级尚未启用")
    def history_check(db):
        require_db(db)
        return history.guard_gate(db)
    def edit_owner(db,actor,book):
        user=db.get(User,UUID(actor))
        if user is None or not user.is_active:raise HTTPException(404,"共享营业不可用")
        require_book_permission(db,user,UUID(book),"business.edit")
    common=dict(session_factory=SessionLocal,current_user=get_current_user,fully_enforced=full)
    stock=dict(SyncRecord=SyncRecord,Book=Book,choose_product=choose_product)
    router=APIRouter()
    router.include_router(build_settings_router(**common,operating_day=operating_day,enforce_db=require_db))
    router.include_router(build_bilateral_router(**common,pair=first.pair,lock_pair=first.lock_pair,
        history_guard=history_check,edit_enabled=edit.enabled,assert_edit_owner=edit_owner))
    router.include_router(build_coupled_inventory_router(**common,configured_owners=configured_owners,
        stock_enabled=lambda:os.environ.get("TIANXIAN_SHARED_INVENTORY_RC3")=="1",
        import_enabled=lambda:os.environ.get("TIANXIAN_SHARED_INVENTORY_IMPORT_RC5")=="1",
        read_snapshot=make_reader(**stock,related=related,row_digest=row_digest,source_complete=source_complete,
             amount_sum_matches=amount_sum_matches),
        read_import=make_prior_import_reader(**stock),include_stock_routes=False,enforce_db=require_db))
    return router
