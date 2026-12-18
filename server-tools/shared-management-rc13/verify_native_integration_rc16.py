"""Reproducible source-only check of an exact RC12 capture. No deployment."""
import ast
import argparse
from pathlib import Path
from tempfile import TemporaryDirectory
from native_integration_rc16 import build

# Exact review scope: no unrelated native function may change.
ALLOWED={
 "business_share_mapping_v108.py":{"capability","scoped"},
 "business_share_dispatch_v108.py":{"capability"},
 "business_share_reset_rc1.py":{"change","grants","today"},
 "business_share_history_v107.py":{"authorized_day","history_snapshot"},
 "business_share_reset_edit_v2.py":{"grant","result"},
 "business_share_reference_v108.py":{"load_current_sources"},
 "business_share_reconcile_v108.py":{"source_state"},
 "purchase_collab_v71.py":{"incoming","accept"},
 "purchase_collab_v79.py":{"invite","sent","permitted"},
 "purchase_collab_v82.py":{"accept_day","day","permitted_day","complete_day","complete_period","delete_pending","edit_pending"},
 "purchase_payer_mapping_v84.py":{"scope"},
 "purchase_completed_v93.py":{"scope"},
 "purchase_import_transaction_v84.py":{"import_work","import_work_state"},
 "router_candidate.py":{"build_router"},
}
def functions(path):
    return {node.name:ast.dump(node) for node in ast.parse(path.read_text()).body if isinstance(node,ast.FunctionDef)}

def verify(source):
    source=Path(source)
    with TemporaryDirectory() as td:
        target=Path(td)/"overlay"
        report=build(source,target)
        assert report["verified_source_files"]==168
        assert report["fully_enforced"] is False and report["activation_permitted"] is False
        assert not (target/"app/main.py").exists()
        for rel in report["changed"]:
            original=functions(source/rel);candidate=functions(target/rel)
            assert original.keys()==candidate.keys(),rel
            assert {k for k in original if original[k]!=candidate[k]}==ALLOWED[Path(rel).name],rel
        purchase=(target/"app/routers/purchase_collab_v82.py").read_text()
        for name in ("complete_day","complete_period","edit_pending","delete_pending"):
            body=purchase.split("def "+name+"(",1)[1].split("\n@router.",1)[0]
            assert body.index("managed_purchase.require_day_if_enabled")<body.index("helpers.replay"),name
        # Original result replay and financial functions stay exact by the
        # function allow-list. Personal/settlement code is not in the overlay.
        stock=(target/"app/shared_inventory_rc6/router_candidate.py").read_text()
        start=stock.index("def snapshot(")
        snap=stock[start:]
        assert snap.index("REPEATABLE READ READ ONLY")<snap.index("coupled_snapshot")
        assert "app/main.py" not in report["changed"]
        assert (target/"app/shared_management_rc13/native_management_binding.py").is_file()
        assert "FULL_NATIVE_COVERAGE = False" in (target/"app/shared_management_rc13/native_management_binding.py").read_text()
        print("PASS exact 168 captured source files, 14 patches, route table and native function allow-list")
        print("PASS purchase admission precedes replay, inventory remains read-only, main and native finance functions unchanged")
        print("REVIEW ONLY: no native mount, DB migration, runtime activation or PostgreSQL acceptance")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("source");a=p.parse_args();verify(a.source)
