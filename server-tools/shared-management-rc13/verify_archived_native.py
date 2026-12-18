"""Prove patch anchors and same-statement predicates against the exact V107 archive.
Requires SQLAlchemy/FastAPI dependencies (or the stated local unit test doubles).
Does not execute any SQL, import native route modules, or access the production DB.
"""
import ast
import hashlib
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
from native_business_patch import build, HASHES, routes
from native_business_admission import restrict_history_snapshot, restrict_snapshot, restrict_authorized_day, restrict_edit_grant

def node(src,name):
    return next(n for n in ast.parse(src).body if isinstance(n,ast.FunctionDef) and n.name==name)

def constant(src,name):
    for n in ast.parse(src).body:
        if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id==name for t in n.targets):
            return ast.literal_eval(n.value)
    raise ValueError(name)

def check(src):
    src=Path(src)
    with TemporaryDirectory() as td:
        out=Path(td)/"review"
        report=build(src,out)
        assert report["fully_enforced"] is False and report["activation_permitted"] is False
        files={n:(src/n).read_text() for n in HASHES}
        patched={n:(out/"app/routers"/n).read_text() for n in HASHES}
        first,history,edit=(files[n] for n in HASHES)
        pfirst,phistory,pedit=(patched[n] for n in HASHES)
        snap=constant(first,"SNAPSHOT");period=constant(history,"PERIOD");grant=constant(edit,"GRANT_SQL")
        env=dict(visibility=SimpleNamespace(VISIBLE_JOIN="TRUE"),PERIOD=period)
        exec(compile(ast.Module(body=[node(history,"filtered_snapshot")],type_ignores=[]),"native-pure-sql-builder","exec"),env)
        for exact in (True,False):
            result=restrict_history_snapshot(env["filtered_snapshot"](snap,exact_revision=exact),period)
            assert "ht.grant_revision=hp.accept_revision" in result and "ms.business_resumed_on>" in result
            assert ("g.revision=:grant_revision" in result)==exact
        assert "ms.business_resumed_on>" in restrict_snapshot(snap)
        q=next(n.value for n in node(history,"authorized_day").body if isinstance(n,ast.Assign))
        auth=eval(compile(ast.Expression(q),"native-pure-day-query","eval"),{"PERIOD":period})
        assert "ht.grant_revision=hp.accept_revision" in restrict_authorized_day(auth,period)
        assert ":day" not in restrict_edit_grant(grant)
        # Native core accounting, projection and mutation body remain untouched.
        for before,after,names in ((first,pfirst,("lock_pair","pair","targets")),
                (history,phistory,("history_delta","snapshot_delta")),
                (edit,pedit,("commit_core","finance_guard","inspect_sale","admit","invalidate_allocations"))):
            for name in names:
                assert ast.dump(node(before,name))==ast.dump(node(after,name)),name
            assert routes(before)==routes(after)
        change=ast.get_source_segment(pfirst,node(pfirst,"change"))
        assert change.index("lock_pair(db,p)")<change.index("admission.guard_legacy_change")<change.index("INSERT INTO business_share_reset_rc1")
        assert change.index("admission.term_for_legacy_accept")<change.index("db.commit()")
        result=ast.get_source_segment(pedit,node(pedit,"result"))
        assert result.index("first.lock_pair(db,p)")<result.index("admission.mode(db)")<result.index("old=db.scalar")
        assert "history.authorized_day(db,p,body.day,body.grant_revision)" in result
        print("PASS exact archived hashes, native 14 route signatures, real SQL anchors, guard-before-write/replay, unchanged native finance AST")
        print("ARCHIVED SOURCE REVIEW ONLY; no live image proof or PostgreSQL acceptance")

if __name__=="__main__": check(sys.argv[1])
