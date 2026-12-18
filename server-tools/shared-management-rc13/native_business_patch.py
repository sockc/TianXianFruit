"""Build *review-only* native overlay from the exact archived V107 source.

This is NOT a deploy script and never reports complete authorization coverage.
Unknown source versions/anchors are rejected. No database/container access.
"""
import argparse
import ast
import hashlib
import json
from pathlib import Path

HASHES = {
    "business_share_reset_rc1.py": "5425a161dfba4c88cc0e56dee2e2536b78863e8c665cdaafddd3883a306a1f29",
    "business_share_history_v107.py": "2720ce040d8b5b281ec675f291f07b2b2884566a06cacc2ede4e1d45fddc1150",
    "business_share_reset_edit_v2.py": "5b1f87952a95adbc14eb423a5699f7e45f3847d6d4fdf0fce934e1f441e3bfb6",
}
IMPORT = "from ..shared_management_rc13 import native_business_admission as admission\n"

def sha(data):
    return hashlib.sha256(data).hexdigest()

def once(s, old, new):
    if s.count(old)!=1: raise ValueError("UNREVIEWED_ANCHOR:"+old[:100])
    return s.replace(old,new)

def add_import(s):
    return once(s,"from ..database import get_db\n", "from ..database import get_db\n"+IMPORT)

def patch_first(s):
    s=add_import(s)
    s=once(s,"    previous = old['state'] if old else None\n",
        "    rc15 = admission.mode(db)\n"
        "    if rc15: admission.guard_legacy_change(db,p,action,rev)\n"
        "    previous = old['state'] if old else None\n")
    s=once(s,"    db.commit()\n    return dict(source_book_id=",
        "    if rc15 and action=='ACCEPT': admission.term_for_legacy_accept(db,p,rev+1)\n"
        "    db.commit()\n    return dict(source_book_id=")
    s=once(s,"    rows=db.execute(text('''SELECT g.source_book_id,g.recipient_book_id,g.source_owner_id,g.recipient_owner_id,g.state,g.revision,",
        "    rc15 = admission.mode(db)\n"
        "    rows=db.execute(text('''SELECT g.source_book_id,g.recipient_book_id,g.source_owner_id,g.recipient_owner_id,g.state,g.revision,")
    s=once(s,"    return history.decorate(db,result)\n",
        "    result = history.decorate(db,result)\n"
        "    return admission.decorate_grants(db,result) if rc15 else result\n")
    s=once(s,"    rows=db.execute(text(sql),dict(**p,day=day,lim=MAX_ROWS+1)).mappings().all()",
        "    if admission.mode(db):\n"
        "        sql=admission.restrict_history_snapshot(sql,history.PERIOD) if history.enabled() else admission.restrict_snapshot(sql)\n"
        "    rows=db.execute(text(sql),dict(**p,day=day,lim=MAX_ROWS+1)).mappings().all()")
    return s

def patch_history(s):
    s=add_import(s)
    s=once(s,"    return db.execute(text(q),dict(**p,day=day,grant_revision=revision)).first() is not None",
        "    if admission.mode(db): q=admission.restrict_authorized_day(q,PERIOD)\n"
        "    return db.execute(text(q),dict(**p,day=day,grant_revision=revision)).first() is not None")
    s=once(s,"    rows=db.execute(text(HISTORY_SQL),dict(**p,day=day,grant_revision=grant_revision,lim=first.MAX_ROWS+1)).mappings().all()",
        "    sql=admission.restrict_history_snapshot(HISTORY_SQL,PERIOD) if admission.mode(db) else HISTORY_SQL\n"
        "    rows=db.execute(text(sql),dict(**p,day=day,grant_revision=grant_revision,lim=first.MAX_ROWS+1)).mappings().all()")
    return s

def patch_edit(s):
    s=add_import(s)
    s=once(s,"    g=db.execute(text(GRANT_SQL),p).mappings().first()",
        "    sql=admission.restrict_edit_grant(GRANT_SQL) if admission.mode(db) else GRANT_SQL\n"
        "    g=db.execute(text(sql),p).mappings().first()")
    return once(s,"        first.lock_pair(db,p)\n        old=db.scalar(select(BusinessOperation)",
        "        first.lock_pair(db,p)\n"
        "        if admission.mode(db):\n"
        "            g=grant(db,p)\n"
        "            if g['revision']!=body.grant_revision or g['edit_revision']!=body.edit_revision or not g['allow_edit']: fail(409,'共享修改权限已变化')\n"
        "            from . import business_share_history_v107 as history\n"
        "            if not history.authorized_day(db,p,body.day,body.grant_revision): fail(404,'此日期不在有效共享授权范围内')\n"
        "        old=db.scalar(select(BusinessOperation)")

PATCHES=dict(zip(HASHES,(patch_first,patch_history,patch_edit),strict=True))

def routes(s):
    return [(x.name,ast.unparse(d)) for x in ast.parse(s).body
        if isinstance(x,(ast.FunctionDef,ast.AsyncFunctionDef))
        for d in x.decorator_list if ast.unparse(d).startswith("router.")]

def build(source,output):
    src=Path(source); out=Path(output); here=Path(__file__).resolve().parent
    if out.exists(): raise ValueError("OUTPUT_MUST_NOT_EXIST")
    staged={}
    evidence={}
    for name,expected in HASHES.items():
        data=(src/name).read_bytes()
        if sha(data)!=expected: raise ValueError("SOURCE_SHA_MISMATCH:"+name)
        s=data.decode()
        adjusted=PATCHES[name](s)
        if routes(s)!=routes(adjusted): raise ValueError("ROUTE_TABLE_CHANGED:"+name)
        compile(adjusted,name,"exec")
        staged["app/routers/"+name]=adjusted
        evidence[name]=dict(original_sha256=expected,candidate_sha256=sha(adjusted.encode()),
                            routes=routes(s))
    # Candidate package imports are rewritten to relative (no sys.path changes).
    # The inventory module is only a reused dependency for settings types.
    helpers=("native_business_admission","bilateral_business_invitation","management_settings_store","purchase_inventory_scope")
    for name in helpers:
        s=(here/(name+".py")).read_text()
        for dep in (*helpers,"reference_projection"):
            replacement = "from ..shared_inventory_rc6.reference_projection import " if dep=="reference_projection" else f"from .{dep} import "
            # Native inventory package layout still needs to be proven against the running image.
            s=s.replace(f"from {dep} import ",replacement)
        compile(s,name+".py","exec")
        staged["app/shared_management_rc13/"+name+".py"]=s
    staged["app/shared_management_rc13/__init__.py"]=""
    # This overlay is review-only. Even a successful exact archive patch cannot
    # establish the current runtime image, complete route scope, or PG behavior.
    report=dict(artifact="RC15_ARCHIVED_CORE_ADMISSION_REVIEW",activation_permitted=False,
        fully_enforced=False,native_source="archived V107 only; not proven current image",
        routes=evidence,remaining=["actual image and full route table", "native V108/V109/V110/V112/V115 and unified routes",
            "native purchase membership and purchase mutation/replay/import", "exact schema and trigger",
            "real PostgreSQL + full-lifespan acceptance", "settings and bilateral router mount"])
    staged["REVIEW_ONLY.json"]=json.dumps(report,indent=2,ensure_ascii=False)+"\n"
    for path,content in staged.items():
        target=out/path;target.parent.mkdir(parents=True,exist_ok=True);target.write_text(content)
    return report

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("source",help="exact archived app/routers directory")
    p.add_argument("output",help="new review-only overlay directory")
    args=p.parse_args()
    print(json.dumps(build(args.source,args.output),indent=2,ensure_ascii=False))
