#!/usr/bin/env python3
"""RC24 read-only release preflight. Fail closed; never deploy or mutate a DB.

Usage: python3 server-tools/shared-management-rc13/release_preflight_rc24.py
The audit deliberately does NOT turn historical isolated rehearsals into a
production activation approval. Output is machine-readable JSON.
"""
import ast
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent
REQUIRED_PATCHES = {
    "business_share_mapping_v108.py",
    "business_share_dispatch_v108.py",
    "business_share_reset_rc1.py",
    "business_share_history_v107.py",
    "business_share_reset_edit_v2.py",
    "business_share_reference_v108.py",
    "business_share_reconcile_v108.py",
    "purchase_collab_v71.py",
    "purchase_collab_v79.py",
    "purchase_collab_v82.py",
    "purchase_payer_mapping_v84.py",
    "purchase_completed_v93.py",
    "purchase_import_transaction_v84.py",
}
REQUIRED_PREVIEW_FILES = (
    "SHARED_MANAGEMENT_RC13.sql",
    "BILATERAL_BUSINESS_INVITATION_RC14.sql",
    "BUSINESS_NATIVE_ADMISSION_RC15.sql",
    "native_source_manifest_rc16.json",
    "direct_source_manifest_rc17.json",
)

def _assigned(tree, name):
    result = []
    for statement in tree.body:
        if isinstance(statement, ast.Assign):
            for target in statement.targets:
                if isinstance(target, ast.Name) and target.id == name:
                    result.append(statement.value)
    if len(result) != 1:
        raise ValueError("UNREVIEWED_ASSIGNMENT:" + name)
    return result[0]

def check(root=ROOT):
    root = Path(root)
    blockers = []
    details = {}
    def add(condition, label):
        if not condition:
            blockers.append(label)

    binding = (root / "native_management_binding.py").read_text(encoding="utf-8")
    tree = ast.parse(binding)
    coverage = _assigned(tree, "FULL_NATIVE_COVERAGE")
    add(isinstance(coverage, ast.Constant) and coverage.value is False,
        "UNREVIEWED_FULL_NATIVE_COVERAGE_CHANGE")
    # The settings route remains disabled even if a flag is set, until a
    # separately reviewed coverage implementation is installed.
    add('FULL_NATIVE_COVERAGE is True and os.environ.get(admission.FLAG)=="1"' in binding,
        "MANAGEMENT_BINDING_MUST_REQUIRE_TWO_GATES")
    add("if not full() or not admission.mode(db):" in binding,
        "MANAGEMENT_DB_LATCH_CHECK_MISSING")
    details["native_binding_closed"] = not any(x.startswith(("UNREVIEWED_FULL_NATIVE","MANAGEMENT_")) for x in blockers)

    rc16 = (root / "native_integration_rc16.py").read_text(encoding="utf-8")
    rc16_tree = ast.parse(rc16)
    patch_expr = _assigned(rc16_tree, "PATCHES")
    add(isinstance(patch_expr, ast.Dict), "PATCH_MAP_NOT_LITERAL")
    names = {node.value for node in patch_expr.keys if isinstance(node, ast.Constant) and isinstance(node.value, str)} if isinstance(patch_expr, ast.Dict) else set()
    details["reviewed_patch_modules"] = sorted(names)
    add(names == REQUIRED_PATCHES, "NATIVE_PATCH_INVENTORY_CHANGED")
    add("unchanged_main=True" in rc16, "MAIN_ROUTE_NOT_MOUNTED_AS_REVIEWED")
    add("activation_permitted=False" in rc16, "REVIEW_REPORT_ACTIVATION_GUARD_CHANGED")

    rc17 = (root / "native_integration_rc17.py").read_text(encoding="utf-8")
    add("full_native_coverage=False" in rc17, "RUNTIME_COVERAGE_REPORT_CHANGED")
    add("direct.require_closed_gates(environ)" in rc17, "DIRECT_GATE_CHECK_MISSING")
    add("require_retired_reference_gates(environ)" in rc17, "RETIRED_GATE_CHECK_MISSING")
    guard = (root / "native_direct_guard_rc17.py").read_text(encoding="utf-8")
    add('"activation_permitted":False' in guard, "ARCHIVED_DIRECT_ACTIVATION_GUARD_CHANGED")

    manifest = root / "native_source_manifest_rc16.json"
    if manifest.is_file():
        entries = json.loads(manifest.read_text(encoding="utf-8"))
        details["exact_native_source_files"] = len(entries)
        add(len(entries) == 168, "NATIVE_SOURCE_MANIFEST_UNEXPECTED")
    else:
        blockers.append("NATIVE_SOURCE_MANIFEST_MISSING")
    for filename in REQUIRED_PREVIEW_FILES:
        add((root / filename).is_file(), "REQUIRED_REVIEW_FILE_MISSING:" + filename)

    # These proofs cannot be established by a static repository inspection.
    # They require validated real runtime evidence, route inventory, and
    # live image/Compose pinning. Do not infer them from unit/PG rehearsal.
    blockers.extend([
        "PRODUCTION_NATIVE_LEGACY_ROUTE_COVERAGE_NOT_PROVEN",
        "DIRECT_V115_AND_REPLAY_COMPATIBILITY_NOT_FULLY_PROVEN",
        "BUSINESS_MONEY_AND_0500_DEVICE_REGRESSION_NOT_PROVEN",
        "PRODUCTION_IMAGE_AND_ROLLBACK_PRECHECK_NOT_PROVEN",
    ])
    return {
        "contract": "RC24_READ_ONLY_NO_DEPLOY",
        "activation_permitted": False,
        "production_writes": False,
        "static_checks_passed": not any(x for x in blockers if x not in {
            "PRODUCTION_NATIVE_LEGACY_ROUTE_COVERAGE_NOT_PROVEN",
            "DIRECT_V115_AND_REPLAY_COMPATIBILITY_NOT_FULLY_PROVEN",
            "BUSINESS_MONEY_AND_0500_DEVICE_REGRESSION_NOT_PROVEN",
            "PRODUCTION_IMAGE_AND_ROLLBACK_PRECHECK_NOT_PROVEN",
        }),
        "details": details,
        "blockers": blockers,
    }

if __name__ == "__main__":
    report = check()
    print(json.dumps(report, ensure_ascii=False, sort_keys=True, indent=2))
    raise SystemExit(2 if report["blockers"] else 0)
