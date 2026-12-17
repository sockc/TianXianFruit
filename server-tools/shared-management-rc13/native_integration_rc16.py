"""Exact captured-image source review overlay. No live/deploy/activation operation."""
import ast
import hashlib
import json
from pathlib import Path
from native_business_patch import once, routes, patch_edit as rc15_edit

HERE=Path(__file__).resolve().parent
IMAGE="sha256:a3a491de45ade1ed369b95735c8a605e084915d1b09de971381438ed204c558c"
MANIFEST=json.loads((HERE/"native_source_manifest_rc16.json").read_text())
BI="from ..shared_management_rc13 import native_business_admission as admission\n"
PI="from ..shared_management_rc13 import native_purchase_admission as managed_purchase\n"
def add(s,line): return once(s,"from ..database import get_db\n","from ..database import get_db\n"+line)

def business_first(s):
    s=add(s,BI)
    s=once(s,"    previous = old['state'] if old else None\n",
        "    rc15 = admission.mode(db)\n    if rc15: admission.guard_legacy_change(db,p,action,rev)\n    previous = old['state'] if old else None\n")
    s=once(s,"    db.commit()\n    return dict(source_book_id=",
        "    if rc15 and action=='ACCEPT': admission.term_for_legacy_accept(db,p,rev+1)\n    db.commit()\n    return dict(source_book_id=")
    s=once(s,"    rows=db.execute(text('''SELECT g.source_book_id,g.recipient_book_id,g.source_owner_id,g.recipient_owner_id,g.state,g.revision,",
        "    rc15 = admission.mode(db)\n    rows=db.execute(text('''SELECT g.source_book_id,g.recipient_book_id,g.source_owner_id,g.recipient_owner_id,g.state,g.revision,")
    s=once(s,"    return result\n\n\n# One SQL statement:",
        "    return admission.decorate_grants(db,result) if rc15 else result\n\n\n# One SQL statement:")
    s=once(s,"    rows=db.execute(text(own_projection_sql(db,sql)),dict(**p,day=day,lim=MAX_ROWS+1)).mappings().all()",
        "    if admission.mode(db):\n"
        "        sql=admission.restrict_history_snapshot(sql,history.PERIOD) if history.enabled() else admission.restrict_snapshot(sql)\n"
        "    rows=db.execute(text(own_projection_sql(db,sql)),dict(**p,day=day,lim=MAX_ROWS+1)).mappings().all()")
    return s

def business_history(s):
    s=add(s,BI)
    s=once(s,"    return db.execute(text(q),dict(**p,day=day,grant_revision=revision)).first() is not None",
        "    if admission.mode(db): q=admission.restrict_authorized_day(q,PERIOD)\n    return db.execute(text(q),dict(**p,day=day,grant_revision=revision)).first() is not None")
    return once(s,"    rows=db.execute(text(own_projection_sql(db,HISTORY_SQL)),dict(**p,day=day,grant_revision=grant_revision,lim=first.MAX_ROWS+1)).mappings().all()",
        "    sql=admission.restrict_history_snapshot(HISTORY_SQL,PERIOD) if admission.mode(db) else HISTORY_SQL\n"
        "    rows=db.execute(text(own_projection_sql(db,sql)),dict(**p,day=day,grant_revision=grant_revision,lim=first.MAX_ROWS+1)).mappings().all()")

def business_reference(s):
    s=once(s,"    sql = own_projection_sql(db,history.HISTORY_SQL)",
        "    from ..shared_management_rc13 import native_business_admission as admission\n"
        "    sql=history.HISTORY_SQL\n"
        "    if admission.mode(db): sql=admission.restrict_history_snapshot(sql,history.PERIOD)\n"
        "    sql = own_projection_sql(db,sql)")
    return s

def business_reconcile(s):
    # Existing posted amounts remain untouched on suspension/expiration.
    # Only native explicit revoke/visibility transitions retain withdrawal logic.
    s=once(s,"    version=row['row_version'] if row['source_day']==day else None",
        "    from ..shared_management_rc13 import native_business_admission as admission\n"
        "    if row['state']=='ACTIVE' and admission.mode(db):\n"
        "        from . import business_share_history_v107 as history\n"
        "        if not history.authorized_day(db,p,day,row['revision']):\n"
        "            return SourceState((p['r'],p['s'],record),owners,day,'PAUSED',row['revision'],None,None,None,None)\n"
        "    version=row['row_version'] if row['source_day']==day else None")
    return s

def purchase_71(s):
    s=add(s,PI)
    anchor="    gate()\n    try:\n        r=get_invitation(db,invitation_id,locked=True)"
    # accept and decline both match; exact function header scopes accept.
    hdr="def accept(invitation_id:UUID,body:DecisionRequest,db:Session=Depends(get_db),user:User=Depends(get_current_user)):\n"
    s=once(s,hdr+anchor,hdr+"    gate()\n    try:\n        if managed_purchase.mode(db): managed_purchase.fail('请升级客户端并绑定本人账本')\n        r=get_invitation(db,invitation_id,locked=True)")
    s=once(s,"    return [{'invitation_id':str(r['id']), 'status':r['status'],",
        "    result=[{'invitation_id':str(r['id']), 'status':r['status'],")
    return once(s,"             'expires_at':r['expires_at'].isoformat()} for r in rows]\n",
        "             'expires_at':r['expires_at'].isoformat()} for r in rows]\n"
        "    if managed_purchase.mode(db):\n"
        "        for item in result:\n"
        "            if item['status']=='ACCEPTED': item.update(managed_purchase.relation_metadata(db,item['invitation_id'],item['revision']))\n"
        "    return result\n")

def purchase_79(s):
    s=add(s,PI)
    s=once(s,"        book=owner_book(db,body.host_book_id,user)\n        buyer=",
        "        book=owner_book(db,body.host_book_id,user)\n"
        "        managed=managed_purchase.mode(db)\n"
        "        if managed: managed_purchase.enabled_book(db,book.id,user.id)\n"
        "        duration=365 if managed else body.duration_days\n        buyer=")
    s=once(s,"            end, expiry = invitation_window(body.purchase_date, body.duration_days, datetime.now(timezone.utc))",
        "            now=datetime.now(timezone.utc)\n"
        "            end, expiry = managed_purchase.annual_window(body.purchase_date,now) if managed else invitation_window(body.purchase_date,duration,now)")
    s=once(s,"exp=expiry,buyer=body.buyer_id,duration=body.duration_days)","exp=expiry,buyer=body.buyer_id,duration=duration)")
    s=once(s,"'duration_days':body.duration_days,'starts_on'","'duration_days':duration,'starts_on'")
    s=once(s,"    return {'invitations':[{'invitation_id':str(r['id']),",
        "    result={'invitations':[{'invitation_id':str(r['id']),")
    s=once(s,"'starts_on':str(r['purchase_date'])} for r in rows]}\n",
        "'starts_on':str(r['purchase_date'])} for r in rows]}\n"
        "    if managed_purchase.mode(db):\n"
        "        for item in result['invitations']:\n"
        "            if item['status']=='ACCEPTED': item.update(managed_purchase.relation_metadata(db,item['invitation_id'],item['revision']))\n"
        "    return result\n")
    # Retire/redirect the old unbound session protocol only when managed.
    s=once(s,"    if not info: helpers.reject(404,'采购清单不存在')\n    book=db.scalar(",
        "    if not info: helpers.reject(404,'采购清单不存在')\n"
        "    if managed_purchase.mode(db):\n"
        "        from .purchase_collab_v82 import permitted_day\n"
        "        iid=db.execute(text('SELECT id FROM purchase_collab_invitation_v71 WHERE session_id=:sid AND recipient_user_id=:uid'),dict(sid=sid,uid=user.id)).scalar_one_or_none()\n"
        "        if iid is None: managed_purchase.fail()\n"
        "        scoped,grant=permitted_day(db,iid,user)\n"
        "        if scoped['id']!=sid or scoped['host_book_id']!=info['host_book_id']: managed_purchase.fail()\n"
        "        managed_purchase.require_pair(db,grant,scoped['purchase_date'])\n"
        "        return scoped,grant\n"
        "    book=db.scalar(")
    return s

def purchase_82(s):
    s=add(s,PI)
    s=once(s,"        if body.inviter_buyer_id is not None:\n",
        "        if managed_purchase.mode(db): managed_purchase.pair_for_accept(db,r,body.recipient_book_id)\n"
        "        if body.inviter_buyer_id is not None:\n")
    s=once(s,"    rows=db.execute(text('''SELECT i.id, i.buyer_id_v79,",
        "    managed=managed_purchase.mode(db)\n"
        "    if managed:\n"
        "        if current_book_id is None: managed_purchase.fail('请绑定本人账本')\n"
        "        from ..shared_management_rc13.management_settings_store import verified_owner,read_record\n"
        "        try: owner_book_id,actor=verified_owner(db,current_book_id,user.id)\n"
        "        except ValueError: managed_purchase.fail()\n"
        "        if not read_record(db,owner_book_id,actor).settings.purchase_enabled:\n"
        "            return {'purchase_date':str(purchase_date),'sources':[],'management_contract':1}\n"
        "    sql='''SELECT i.id, i.buyer_id_v79,")
    s=once(s,"ORDER BY i.id FOR SHARE OF i'''),dict(day=purchase_date,uid=user.id,current=current_book_id,period=period)).mappings().all()",
        "ORDER BY i.id FOR SHARE OF i'''\n"
        "    params=dict(day=purchase_date,uid=user.id,current=current_book_id,period=period)\n"
        "    rows=managed_purchase.read_day(db,sql,params) if managed else db.execute(text(sql),params).mappings().all()")
    s=once(s,"    return {'purchase_date':str(purchase_date),'sources':list(sources.values())}",
        "    result={'purchase_date':str(purchase_date),'sources':list(sources.values())}\n"
        "    if managed: result['management_contract']=1\n"
        "    return result")
    s=once(s,"    if user.id==r['recipient_user_id']: source=host",
        "    if managed_purchase.mode(db): managed_purchase.require_pair(db,r)\n"
        "    if user.id==r['recipient_user_id']: source=host")
    s=once(s,"        sid=info['id']\n        digest=helpers.request_digest('daily-complete-v82:",
        "        managed_purchase.require_day_if_enabled(db,grant,info['purchase_date'])\n"
        "        sid=info['id']\n        digest=helpers.request_digest('daily-complete-v82:")
    s=once(s,"        sid=info['id']\n        digest=helpers.request_digest('period-complete-v84:",
        "        managed_purchase.require_day_if_enabled(db,grant,body.purchase_date)\n"
        "        sid=info['id']\n        digest=helpers.request_digest('period-complete-v84:")
    for sep in ("; info=",";info="):
        s=once(s,"        sid=info['id']"+sep+"{**info,'purchase_date':body.purchase_date}",
            "        managed_purchase.require_day_if_enabled(db,grant,body.purchase_date)\n"
            "        sid=info['id']"+sep+"{**info,'purchase_date':body.purchase_date}")
    return s

def payer(s):
    s=add(s,PI)
    return once(s,"    dest=db.get(Book,dest_id);source=db.get(Book,source_id)",
        "    managed_purchase.require_day_if_enabled(db,grant,day)\n    dest=db.get(Book,dest_id);source=db.get(Book,source_id)")

def completed(s):
    s=add(s,PI)
    return once(s,"    viewer=db.get(Book,viewer_id); source=db.get(Book,body.source_book_id)",
        "    managed_purchase.require_day_if_enabled(db,grant,body.purchase_date)\n    viewer=db.get(Book,viewer_id); source=db.get(Book,body.source_book_id)")

def import_discovery(s):
    s=add(s,PI)
    s=once(s,"    found=db.execute(text('''WITH grants AS (","    sql='''WITH grants AS (")
    s=once(s,"ORDER BY purchase_date,CAST(invitation_id AS text) LIMIT 21'''),\n        dict(",
        "ORDER BY purchase_date,CAST(invitation_id AS text) LIMIT 21'''\n"
        "    if managed_purchase.mode(db): sql=managed_purchase.restrict_discovery(sql,work=True)\n"
        "    found=db.execute(text(sql),\n        dict(")
    s=once(s,'    records=db.execute(text("""WITH grants AS (','    sql="""WITH grants AS (')
    s=once(s,'        ) e ORDER BY g.source_id"""),dict(bid=dest.id,uid=user.id)).mappings().all()',
        '        ) e ORDER BY g.source_id"""\n'
        '    if managed_purchase.mode(db): sql=managed_purchase.restrict_discovery(sql,work=False)\n'
        '    records=db.execute(text(sql),dict(bid=dest.id,uid=user.id)).mappings().all()')
    return s

def stock_router(s):
    s=once(s,"from .grant_store import owners_for, persist_change, read_incoming, read_management\n",
        "from .grant_store import owners_for, persist_change, read_incoming, read_management\n"
        "from ..shared_management_rc13 import native_business_admission as admission\n"
        "from ..shared_management_rc13.coupled_inventory_router import coupled_snapshot\n"
        "from datetime import datetime,timezone\n")
    s=once(s,"                value = persist_change(db, configured_owners=configured_owners(),",
        "                if admission.mode(db): raise HTTPException(410,'共享库存随共享采购授权，无需单独管理')\n"
        "                value = persist_change(db, configured_owners=configured_owners(),")
    s=once(s,"                return read_management(db, uid(book_id), uid(user.id), configured_owners())",
        "                if admission.mode(db): raise HTTPException(410,'共享库存随共享采购授权，无需单独管理')\n"
        "                return read_management(db, uid(book_id), uid(user.id), configured_owners())")
    import_anchor="    def import_reference(book_id: UUID, day: str, response: Response, user=Depends(current_user)):"
    snapshot_anchor="    def snapshot(book_id: UUID, day: str, response: Response, user=Depends(current_user)):"
    before,tail=s.split(import_anchor,1);imp,snap=tail.split(snapshot_anchor,1)
    anchor='                db.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY"))\n'
    imp=once(imp,anchor,anchor+"                if admission.mode(db): raise HTTPException(410,'请使用共享管理库存导入接口')\n")
    snap=once(snap,anchor,anchor+"                if admission.mode(db):\n"
        "                    return coupled_snapshot(db,book_id,user.id,day,configured_owners,read_snapshot,lambda:datetime.now(timezone.utc))\n")
    return before+import_anchor+imp+snapshot_anchor+snap

def retire_mapping(s):
    # Legacy copy/mapping gate is also the prerequisite of dispatch,
    # manual/status/cancel, referenced own edits and adjacent propagation.
    s=once(s,"from sqlalchemy import text", "from ..shared_management_rc13 import native_business_admission as admission\nfrom sqlalchemy import text")
    s=once(s,"    if os.environ.get(FLAG)!='1':return False\n",
        "    if os.environ.get(FLAG)!='1':return False\n    if admission.mode(db):return False\n")
    s=once(s,"    history.guard_gate(db)\n    if not capability(db):",
        "    history.guard_gate(db)\n    if admission.mode(db):first.fail(404,'旧营业映射已停用')\n    if not capability(db):")
    return s

def retire_dispatch(s):
    s=add(s,BI)
    return once(s,"    if first.scope().get(str(recipient))!=str(user.id):return False\n",
        "    if admission.mode(db):return False\n    if first.scope().get(str(recipient))!=str(user.id):return False\n")

PATCHES={
    "business_share_mapping_v108.py":retire_mapping,
    "business_share_dispatch_v108.py":retire_dispatch,
    "business_share_reset_rc1.py":business_first,
    "business_share_history_v107.py":business_history,
    "business_share_reset_edit_v2.py":rc15_edit,
    "business_share_reference_v108.py":business_reference,
    "business_share_reconcile_v108.py":business_reconcile,
    "purchase_collab_v71.py":purchase_71,
    "purchase_collab_v79.py":purchase_79,
    "purchase_collab_v82.py":purchase_82,
    "purchase_payer_mapping_v84.py":payer,
    "purchase_completed_v93.py":completed,
    "purchase_import_transaction_v84.py":import_discovery,
}

def sha(data):return hashlib.sha256(data).hexdigest()

def verify_source(root):
    root=Path(root)
    if (root/"IMAGE.txt").read_text().strip()!=IMAGE:raise ValueError("IMAGE_MISMATCH")
    files={str(p.relative_to(root)) for p in (root/"app").rglob("*.py")}
    if files!=set(MANIFEST):raise ValueError("SOURCE_FILE_SET_MISMATCH")
    for path,expected in MANIFEST.items():
        if sha((root/path).read_bytes())!=expected:raise ValueError("SOURCE_SHA_MISMATCH:"+path)
    return root

def build(root,output):
    root=verify_source(root);out=Path(output)
    if out.exists():raise ValueError("OUTPUT_EXISTS")
    staged={}; changes={}
    for file,patch in PATCHES.items():
        rel="app/routers/"+file
        original=(root/rel).read_text()
        candidate=patch(original)
        compile(candidate,file,"exec")
        if routes(original)!=routes(candidate):raise ValueError("ROUTE_TABLE_CHANGED:"+file)
        staged[rel]=candidate
        changes[rel]=dict(before=MANIFEST[rel],after=sha(candidate.encode()),routes=len(routes(original)))
    rel="app/shared_inventory_rc6/router_candidate.py"
    original=(root/rel).read_text();candidate=stock_router(original)
    compile(candidate,rel,"exec")
    # Inner endpoints are nested functions: compare all route decorators.
    def route_decorators(source):
        return sorted(ast.unparse(d) for n in ast.walk(ast.parse(source))
          if isinstance(n,ast.FunctionDef) for d in n.decorator_list if ast.unparse(d).startswith("router."))
    if route_decorators(original)!=route_decorators(candidate):raise ValueError("STOCK_ROUTE_TABLE_CHANGED")
    staged[rel]=candidate
    changes[rel]=dict(before=MANIFEST[rel],after=sha(candidate.encode()),routes=len(route_decorators(original)))
    # Namespace code just like the previously verified RC7 runtime.
    helpers=("native_business_admission","bilateral_business_invitation","management_settings_store",
            "purchase_inventory_scope","management_settings_router","coupled_inventory_router","native_purchase_admission","native_management_binding")
    for name in helpers:
        s=(HERE/(name+".py")).read_text()
        for dep in helpers:
            # Native purchase helper has a package-mode branch and standalone
            # test imports. Its fallback is never executed in package mode.
            s=s.replace(f"from {dep} import ",f"from .{dep} import ")
        for dep in ("reference_projection","grant_lifecycle"):
            s=s.replace(f"from {dep} import ",f"from ..shared_inventory_rc6.{dep} import ")
        compile(s,name+".py","exec")
        staged["app/shared_management_rc13/"+name+".py"]=s
    staged["app/shared_management_rc13/__init__.py"]=""
    report=dict(image=IMAGE,verified_source_files=len(MANIFEST),fully_enforced=False,
        activation_permitted=False,changed=changes,unchanged_main=True,
        outstanding=["app/direct_v115 missing from capture; must prove disabled or inspect exact source",
          "closed binding for settings/bilateral/inventory decision is prepared; mount only after coverage",
          "stock routes patched in place; verify real read-only transaction and gate behavior",
          "reconcile own-only/reference/status replay and exact legacy route inventory",
          "real PostgreSQL isolated full-lifespan and concurrency acceptance"])
    staged["REVIEW_ONLY.json"]=json.dumps(report,indent=2)+"\n"
    for name,data in staged.items():
        p=out/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(data)
    return report

if __name__=="__main__":
    import argparse
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("source");p.add_argument("output")
    a=p.parse_args();print(json.dumps(build(a.source,a.output),indent=2))
