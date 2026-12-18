"""RC17 review bundle; verifies reconstructed direct archive and RC16 capture.
No deployment or activation command; the runtime preflight checks file bytes,
not image identity, which the enclosing isolated runner must independently pin.
"""
import argparse
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import native_integration_rc16 as native
import native_direct_guard_rc17 as direct

RETIRED_REFERENCE_GATES={
    "TIANXIAN_SHARED_BUSINESS_MAPPING_V108","TIANXIAN_SHARED_BUSINESS_COPY_V108",
    "TIANXIAN_SHARED_BUSINESS_DISPATCH_V108","TIANXIAN_SHARED_BUSINESS_MANUAL_V109",
    "TIANXIAN_SHARED_BUSINESS_CANCEL_V112","TIANXIAN_SHARED_BUSINESS_ADJACENT_OUTGOING_V110",
    "TIANXIAN_UNIFIED_BUSINESS_READ_V96_ENABLED","TIANXIAN_UNIFIED_BUSINESS_PLAN_V96_ENABLED",
    "TIANXIAN_UNIFIED_BUSINESS_LIVE_SYNC_V101",
} | {"TIANXIAN_UNIFIED_BUSINESS_ISOLATED_"+x+"_V96" for x in (
    "AUTO","BATCH","COMMIT","MERGE","PROMOTE","PURE","REFRESH","SYNC","RETRACT")}

def require_retired_reference_gates(environ):
    # Keep legacy rollback configuration; do not silently disable flags.
    for name in sorted(RETIRED_REFERENCE_GATES):
        if environ.get(name) not in (None,"","0"):
            raise ValueError("RETIRED_REFERENCE_GATE_NOT_CLOSED:"+name)

def verify_runtime(root, *, environ=None):
    """Read only expected files and exact direct package set from actual image.
    Other non-captured runtime modules are intentionally outside this proof.
    """
    root=Path(root)
    for name,expected in native.MANIFEST.items():
        path=root/name
        if not path.is_file() or path.is_symlink() or native.sha(path.read_bytes())!=expected:
            raise ValueError("NATIVE_SOURCE_SHA_MISMATCH:"+name)
    direct.verify_source(root)
    if environ is not None:
        direct.require_closed_gates(environ)
        require_retired_reference_gates(environ)
    return dict(verified_native_files=len(native.MANIFEST),verified_direct_files=len(direct.MANIFEST),
                direct_gates_closed=environ is not None,retired_reference_gates_closed=environ is not None,full_native_coverage=False)

def build(capture,direct_source,output):
    """Each independent source input is verified before any output is created."""
    capture=native.verify_source(capture)
    direct_source=direct.verify_source(direct_source)
    out=Path(output)
    if out.exists():raise ValueError("OUTPUT_EXISTS")
    # Produce and validate independently before exposing a combined directory.
    with TemporaryDirectory(dir=out.resolve().parent) as t:
        stage=Path(t)/"review"
        d=Path(t)/"direct"
        base=native.build(capture,stage)
        guard=direct.build(direct_source,d)
        target=stage/direct.ROUTE;target.parent.mkdir(parents=True)
        target.write_bytes((d/direct.ROUTE).read_bytes())
        (stage/"DIRECT_REVIEW_ONLY.json").write_bytes((d/"DIRECT_REVIEW_ONLY.json").read_bytes())
        base.update(direct_guard=guard,verified_archived_direct_files=len(direct.MANIFEST),
                    live_direct_source_proof_required=True)
        base["outstanding"]=[x for x in base["outstanding"] if not x.startswith("app/direct_v115 missing")]
        base["outstanding"].insert(0,"exact 40-file reconstructed direct manifest and closed direct flags must match live image")
        (stage/"REVIEW_ONLY.json").write_text(json.dumps(base,indent=2)+"\n")
        stage.rename(out)
    return base

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("capture");p.add_argument("direct_source",nargs="?");p.add_argument("output",nargs="?")
    p.add_argument("--check-runtime",action="store_true")
    a=p.parse_args()
    if a.check_runtime:
        if a.direct_source or a.output:p.error("--check-runtime takes exactly one app root")
        print(json.dumps(verify_runtime(a.capture,environ=os.environ),indent=2))
    else:
        if not a.direct_source or not a.output:p.error("review requires capture, direct_source and output")
        print(json.dumps(build(a.capture,a.direct_source,a.output),indent=2))
