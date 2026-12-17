"""Archived V115 boundary checks. Unit/AST only; no native PG claim."""
import ast
import os
from pathlib import Path
from unittest import TestCase, mock
from fastapi import HTTPException
import native_direct_guard_rc17 as g

class DB:
    def __init__(self):self.commits=0;self.rollbacks=0
    def commit(self):self.commits+=1
    def rollback(self):self.rollbacks+=1
class Response:
    def __init__(self):self.headers={}
class IntegrityError(Exception):pass

class GateChecks(TestCase):
    def test_gate_state_and_unknown_flags(self):
        g.require_closed_gates({})
        g.require_closed_gates({k:"0" for k in g.GATES})
        for k in tuple(g.GATES)+("TIANXIAN_DIRECT_NEW_UNKNOWN",):
            for value in ("1","true","unexpected"):
                with self.assertRaisesRegex(ValueError,"DIRECT_GATE_NOT_CLOSED:"+k):g.require_closed_gates({k:value})
    def test_source_unknown_stops(self):
        from tempfile import TemporaryDirectory
        with TemporaryDirectory() as d:
            with self.assertRaisesRegex(ValueError,"DIRECT_SOURCE_FILE_SET_MISMATCH"):g.verify_source(d)

class ReconstructedSource(TestCase):
    @classmethod
    def setUpClass(cls):
        import unittest
        source=os.environ.get("RC17_RECONSTRUCTED_SOURCE")
        if not source:raise unittest.SkipTest("provide RC17_RECONSTRUCTED_SOURCE for exact archived source")
        cls.root=g.verify_source(source)
        cls.original=(cls.root/g.ROUTE).read_text()
        cls.candidate=g.overlay(cls.original)
    def exercise(self, flag, managed, *, mode_read=False, write=False, throws=False):
        tree=ast.parse(self.candidate)
        run=next(n for n in tree.body if isinstance(n,ast.FunctionDef) and n.name=="run")
        ns=dict(os=os,FLAG="TIANXIAN_DIRECT_BUSINESS_V115",HTTPException=HTTPException,IntegrityError=IntegrityError)
        m=mock.Mock(return_value=managed,side_effect=HTTPException(503,"blocked") if throws else None)
        ns["managed_sharing_mode"]=m
        exec(compile(ast.Module(body=[run],type_ignores=[]),"<direct-boundary>","exec"),ns)
        db=DB(); response=Response();fn=mock.Mock(return_value={"status":"prepared"})
        with mock.patch.dict(os.environ,{ns["FLAG"]:flag}):
            try: result=ns["run"](db,response,fn,write=write,mode_read=mode_read)
            except HTTPException as err:result=err.status_code
        self.assertEqual(response.headers["Cache-Control"],"no-store")
        return result,db,m,fn
    def test_closed_direct_gate_old_behavior_no_management_query(self):
        r,db,m,fn=self.exercise("0",True,write=True)
        self.assertEqual((r,db.commits,db.rollbacks),(404,0,0));m.assert_not_called();fn.assert_not_called()
    def test_mode_read_only_unchanged(self):
        r,db,m,fn=self.exercise("0",True,mode_read=True)
        self.assertEqual((r,db.commits,db.rollbacks),({"status":"prepared"},0,1));m.assert_not_called();fn.assert_called_once()
    def test_legacy_direct_when_management_not_activated(self):
        r,db,m,fn=self.exercise("1",False,write=True)
        self.assertEqual((r,db.commits,db.rollbacks),({"status":"committed"},1,0));m.assert_called_once();fn.assert_called_once()
    def test_active_management_and_latch_failure_prevent_execution(self):
        for throws,code in ((False,404),(True,503)):
            for write in (True,False):
                r,db,m,fn=self.exercise("1",True,write=write,throws=throws)
                self.assertEqual((r,db.commits,db.rollbacks),(code,0,1));m.assert_called_once();fn.assert_not_called()
    def test_route_table_and_no_extra_mode_bypass(self):
        self.assertEqual(g.review_routes(self.original),g.review_routes(self.candidate))
        self.assertEqual(len(g.review_routes(self.original)),26)
        bad=self.original.replace("return run(db,response,read)","return run(db,response,read,mode_read=True)",1)
        with self.assertRaisesRegex(ValueError,"DIRECT_MODE_BYPASS"):g.review_routes(bad)

if __name__=="__main__":
    import unittest
    unittest.main()
