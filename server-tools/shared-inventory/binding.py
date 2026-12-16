"""RC6 candidate binding, no mounting in the production application."""
import json
import os
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo
from uuid import UUID

PAIR_ENV = "TIANXIAN_SHARED_INVENTORY_OWNER_PAIRS_RC6"

def owner_pairs(raw):
    """Strict explicit book -> owner UUID pairs; bad input fails closed."""
    def unique(pairs):
        result = {}
        for k, v in pairs:
            if k in result:
                raise ValueError("DUPLICATE_BOOK")
            result[k] = v
        return result
    try:
        obj = json.loads(raw, object_pairs_hook=unique)
        if type(obj) is not dict or len(obj) > 64:
            return {}
        result = {}
        for book, user in obj.items():
            if type(book) is not str or type(user) is not str:
                return {}
            b, u = str(UUID(book)), str(UUID(user))
            if b != book or u != user or b in result:
                return {}
            result[b] = u
        return result
    except (TypeError, ValueError, RecursionError):
        return {}

def configured_owners():
    return owner_pairs(os.environ.get(PAIR_ENV, "{}"))

def operating_day(now=None):
    tz = ZoneInfo("Asia/Shanghai")
    value = datetime.now(tz) if now is None else now
    if value.tzinfo is None or value.utcoffset() is None:
        raise ValueError("NAIVE_CLOCK")
    return (value.astimezone(tz) - timedelta(hours=5)).date().isoformat()

def make_candidate_router(*, day_provider=operating_day):
    from app.database import SessionLocal
    from app.security import get_current_user
    from app.models import SyncRecord, Book
    from app.routers.purchase_import_transaction_v84 import related, row_digest
    from app.routers.purchase_source_proof_v84 import source_complete
    from app.routers.purchase_import_policy_v84 import amount_sum_matches
    from app.routers.purchase_product_policy_v85 import choose_product
    from snapshot_reader import make_reader
    from prior_import_reader import make_prior_import_reader
    from router_candidate import build_router
    common = dict(SyncRecord=SyncRecord, Book=Book, choose_product=choose_product)
    return build_router(session_factory=SessionLocal,
        current_user=get_current_user, configured_owners=configured_owners,
        operating_day=day_provider, read_snapshot=make_reader(**common,
            related=related, row_digest=row_digest, source_complete=source_complete,
            amount_sum_matches=amount_sum_matches),
        read_import=make_prior_import_reader(**common))
