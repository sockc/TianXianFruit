"""Archived V115 direct-route boundary, reconstructed through verified releases.
This tool verifies exact direct files at the given source root. A local review
against the archived reconstruction is NOT a live-source or PG verification.
It creates one review-only route-wrapper overlay, not a deployment.
"""
import argparse
import ast
import hashlib
import json
import os
from pathlib import Path
from native_business_patch import once

HERE=Path(__file__).resolve().parent
MANIFEST=json.loads((HERE/"direct_source_manifest_rc17.json").read_text())
ROUTE="app/direct_v115/direct_routes.py"
IMPORT="from app.shared_management_rc13.native_business_admission import mode as managed_sharing_mode\n"
BOUNDARY="    if not mode_read and os.environ.get(FLAG)!='1':raise HTTPException(404,'DIRECT_BUSINESS_UNAVAILABLE')\n"
GUARD="        if not mode_read and managed_sharing_mode(db):raise HTTPException(404,'DIRECT_BUSINESS_UNAVAILABLE')\n"
GATES={"TIANXIAN_DIRECT_BUSINESS_V115","TIANXIAN_DIRECT_CASH_DELETE_RC1B",
       "TIANXIAN_DIRECT_CUTOFF_ADMISSION_V115","TIANXIAN_DIRECT_CUTOFF_NATIVE_V115",
       "TIANXIAN_DIRECT_CUTOFF_REVISION_V115","TIANXIAN_DIRECT_CUTOFF_UNDO_V115",
       "TIANXIAN_DIRECT_PROFIT_BATCH_V115","TIANXIAN_DIRECT_FUND_WORKER_V115",
       "TIANXIAN_DIRECT_FUND_ARCHIVE_V115"}

def sha(data):return hashlib.sha256(data).hexdigest()

def verify_source(root):
    root=Path(root)
    package=root/"app/direct_v115"
    if package.is_symlink():raise ValueError("DIRECT_SOURCE_SYMLINK")
    files={str(p.relative_to(root)):p for p in package.rglob("*.py")}
    if set(files)!=set(MANIFEST):raise ValueError("DIRECT_SOURCE_FILE_SET_MISMATCH")
    for name,path in files.items():
        if path.is_symlink() or not path.is_file():raise ValueError("DIRECT_SOURCE_SYMLINK")
        if sha(path.read_bytes())!=MANIFEST[name]:raise ValueError("DIRECT_SOURCE_SHA_MISMATCH:"+name)
    return root

def require_closed_gates(environ):
    # No env values in error messages. Unknown direct flags also fail closed.
    keys=GATES|{k for k in environ if k.startswith("TIANXIAN_DIRECT_")}
    for k in sorted(keys):
        if environ.get(k) not in (None,"","0"):
            raise ValueError("DIRECT_GATE_NOT_CLOSED:"+k)

def review_routes(source):
    tree=ast.parse(source)
    endpoints=[]
    for n in tree.body:
        if not isinstance(n,ast.FunctionDef):continue
        decorators=[d for d in n.decorator_list if isinstance(d,ast.Call)
            and isinstance(d.func,ast.Attribute) and isinstance(d.func.value,ast.Name)
            and d.func.value.id=="router"]
        if not decorators:continue
        if len(decorators)!=1:raise ValueError("DIRECT_ROUTE_DECORATOR_DRIFT")
        route=decorators[0].args[0].value
        # Every direct endpoint must have exactly one run() call which is the
        # final return, with only /mode allowed the non-financial read bypass.
        calls=[c for c in ast.walk(n) if isinstance(c,ast.Call)
               and isinstance(c.func,ast.Name) and c.func.id=="run"]
        if len(calls)!=1 or not isinstance(n.body[-1],ast.Return) or n.body[-1].value is not calls[0]:
            raise ValueError("DIRECT_ROUTE_RUN_DRIFT:"+route)
        keywords={k.arg:k.value for k in calls[0].keywords}
        if route=="/mode":
            if n.name!="finance_mode" or ast.unparse(keywords.get("mode_read",ast.Constant(False)))!="True" or "write" in keywords:
                raise ValueError("DIRECT_MODE_DRIFT")
        elif "mode_read" in keywords:
            raise ValueError("DIRECT_MODE_BYPASS:"+route)
        endpoints.append((decorators[0].func.attr,route,n.name))
    if len(endpoints)!=26 or len(set(endpoints))!=26:
        raise ValueError("DIRECT_ROUTE_COUNT_DRIFT")
    return endpoints

def overlay(source):
    expected=review_routes(source)
    result=once(source,"from app.database import get_db\n","from app.database import get_db\n"+IMPORT)
    # Keep the original closed direct gate first. /mode remains read-only and
    # unaffected. After managed activation, old direct finance mutations and
    # reads fail closed even if an obsolete DIRECT flag is later reopened.
    result=once(result,BOUNDARY+"    try:\n",BOUNDARY+"    try:\n"+GUARD)
    compile(result,ROUTE,"exec")
    if review_routes(result)!=expected:raise ValueError("DIRECT_ROUTE_TABLE_CHANGED")
    def funcs(s):return {n.name:ast.dump(n) for n in ast.parse(s).body if isinstance(n,ast.FunctionDef)}
    a,b=funcs(source),funcs(result)
    if a.keys()!=b.keys() or {n for n in a if a[n]!=b[n]}!={"run"}:
        raise ValueError("DIRECT_FINANCE_LOGIC_CHANGED")
    return result

def build(source,output):
    source=verify_source(source)
    output=Path(output)
    if output.exists():raise ValueError("OUTPUT_EXISTS")
    result=overlay((source/ROUTE).read_text())
    path=output/ROUTE;path.parent.mkdir(parents=True);path.write_text(result)
    report={"verified_source_files":len(MANIFEST),"direct_routes":26,"changed":ROUTE,
            "before":MANIFEST[ROUTE],"after":sha(result.encode()),
            "fully_enforced":False,"activation_permitted":False,"archived_baseline":True,
            "live_image_proof_required":True}
    (output/"DIRECT_REVIEW_ONLY.json").write_text(json.dumps(report,indent=2)+"\n")
    return report

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("source");p.add_argument("output",nargs="?")
    p.add_argument("--check-closed-gates",action="store_true",help="inspect caller's environment, emitting no flag values")
    a=p.parse_args();verify_source(a.source)
    if a.check_closed_gates:require_closed_gates(os.environ)
    if a.output: print(json.dumps(build(a.source,a.output),indent=2))
    else:print("PASS exact 40-file direct source manifest (supplied tree only)")
