#!/usr/bin/env python3
"""Read-only production source preflight. No application imports, DB or writes."""
import argparse
import ast
import hashlib
import json
from pathlib import Path

FUNCTIONS = {
    "app/database.py": {"get_db": ()},
    "app/security.py": {"get_current_user": ("credentials", "db")},
    "app/routers/purchase_import_transaction_v84.py": {
        "related": ("db","book","order"), "row_digest": ("order","items","activities")},
    "app/routers/purchase_source_proof_v84.py": {
        "source_complete": ("db","source","order","items","acts","source_hash")},
    "app/routers/purchase_import_policy_v84.py": {
        "amount_sum_matches": ("total","amounts"), "mirror_order": ("sync_id",)},
    "app/routers/purchase_product_policy_v85.py": {"choose_product": ("name","records")},
}
MODELS = {
    "User": {"id","is_active"},
    "Book": {"id","owner_user_id","deleted","purged"},
    "SyncRecord": {"book_id","table_name","sync_id","payload","deleted","row_version","updated_at"},
}
EXTRA = ("app/main.py", "app/models.py", "app/routers/purchase_product_auto_v85.py",
         "app/routers/purchase_product_mapping_v84.py", "app/routers/purchase_completed_v93.py",
         "app/routers/purchase_atomic_v92.py")

def inspect(root):
    files, errors = {}, []
    for name in sorted(set(FUNCTIONS) | set(EXTRA)):
        p = root / name
        if not p.is_file():
            errors.append("MISSING "+name)
            continue
        raw = p.read_bytes()
        files[name] = hashlib.sha256(raw).hexdigest()
        try:
            tree = ast.parse(raw, filename=name)
        except SyntaxError:
            errors.append("SYNTAX "+name)
            continue
        nodes = {n.name:n for n in tree.body if isinstance(n,(ast.FunctionDef,ast.AsyncFunctionDef,ast.ClassDef))}
        for fn, expected in FUNCTIONS.get(name,{}).items():
            n = nodes.get(fn)
            if not isinstance(n,(ast.FunctionDef,ast.AsyncFunctionDef)):
                errors.append("FUNCTION "+name+":"+fn)
                continue
            args = tuple(a.arg for a in n.args.posonlyargs+n.args.args)
            if args != expected:
                errors.append("SIGNATURE "+name+":"+fn)
        if name == "app/models.py":
            for cls, required in MODELS.items():
                node = nodes.get(cls)
                fields = {n.target.id for n in node.body if isinstance(n,ast.AnnAssign)
                          and isinstance(n.target,ast.Name)} if isinstance(node,ast.ClassDef) else set()
                for field in sorted(required-fields):
                    errors.append("MODEL "+cls+"."+field)
        if name == "app/database.py":
            if not any(isinstance(n,ast.Assign) and any(isinstance(t,ast.Name)
                       and t.id=="SessionLocal" for t in n.targets) for n in tree.body):
                errors.append("MISSING SessionLocal")
    return dict(source_contract_ok=not errors, errors=errors, sha256=files,
                database_checked=False, deployment_authorized=False)

def main():
    p=argparse.ArgumentParser()
    p.add_argument("backend_root",type=Path,help="Directory containing app/main.py")
    args=p.parse_args()
    result=inspect(args.backend_root)
    print(json.dumps(result,indent=2,sort_keys=True))
    return 0 if result["source_contract_ok"] else 1

if __name__=="__main__":
    raise SystemExit(main())
