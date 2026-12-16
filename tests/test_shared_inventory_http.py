"""HTTP contract tests with simulated persistence; not PostgreSQL acceptance."""
import os
import sys
import unittest
from contextlib import nullcontext
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
from uuid import UUID
from fastapi import FastAPI, HTTPException, Header
from fastapi.testclient import TestClient
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'server-tools/shared-inventory'))
import router_candidate as rc
from grant_lifecycle import change

A,B,C,OA,OB,OC = [str(UUID(int=i)) for i in range(1,7)]
OWNERS = {A:OA,B:OB,C:OC}
DAY = '2026-12-16'
PREFIX = '/api/v1/shared-inventory'

class DB:
    def __init__(self, calls): self.calls = calls
    def begin(self): return nullcontext()
    def execute(self, sql): self.calls.append(str(sql))

class HttpContractTest(unittest.TestCase):
    def setUp(self):
        self.calls, self.shares, self.reads, self.imports = [], {}, [], []
        def user(authorization: str | None = Header(default=None)):
            if authorization not in OWNERS.values(): raise HTTPException(401)
            return SimpleNamespace(id=UUID(authorization))
        def owners_for(db, ids, configured, **kw):
            return {i:OWNERS[i] for i in ids if i in configured and i in OWNERS}
        def incoming(db, viewer, actor):
            return [s for s in self.shares.values() if s.recipient_book == viewer and s.recipient_owner == actor]
        def persist(db, **kw):
            kw.pop('configured_owners')
            key = (str(kw['source_book']),str(kw['recipient_book']))
            s = change(self.shares.get(key),owners=OWNERS,**kw)
            self.shares[key] = s
            return s
        def snapshot(db, **kw):
            self.reads.append(kw['authorized_books'])
            return dict(book_id=kw['viewer'],day=kw['day'],books=sorted(kw['authorized_books']))
        def import_reference(db, **kw):
            self.imports.append(kw["authorized_books"])
            return dict(book_id=kw["viewer"],day=kw["day"],books=sorted(kw["authorized_books"]))
        def management(db, viewer, actor, configured):
            if OWNERS.get(viewer)!=actor: raise ValueError('BOOK_SCOPE')
            return dict(book_id=viewer)
        self.patches = patch.multiple(rc,owners_for=owners_for,read_incoming=incoming,
                                     persist_change=persist,read_management=management)
        self.patches.start(); self.addCleanup(self.patches.stop)
        self.env = patch.dict(os.environ,{rc.GATE:'1',rc.IMPORT_GATE:'0'});self.env.start();self.addCleanup(self.env.stop)
        app = FastAPI()
        app.include_router(rc.build_router(session_factory=lambda:nullcontext(DB(self.calls)),
            current_user=user,configured_owners=lambda:OWNERS,operating_day=lambda:DAY,read_snapshot=snapshot,read_import=import_reference))
        self.client = TestClient(app)
        self.addCleanup(self.client.close)
    def get(self,book=B,actor=OB,day=DAY,endpoint='snapshot'):
        return self.client.get(f'{PREFIX}/{endpoint}',params={'book_id':book,'day':day},headers={'Authorization':actor})
    def act(self,action,actor,revision,**extra):
        return self.client.post(f'{PREFIX}/grant',headers={'Authorization':actor},json=dict(
            source_book=A,recipient_book=B,action=action,expected_revision=revision,**extra))
    def test_closed_gate_does_not_read_or_write(self):
        os.environ[rc.GATE]='0'
        self.assertEqual(self.get().status_code,404)
        self.assertEqual(self.get(endpoint='grants').status_code,404)
        self.assertEqual(self.act('invite',OA,0).status_code,404)
        self.assertEqual((self.calls,self.reads,self.shares),([],[],{}))
    def test_missing_auth_and_cross_book_fail(self):
        self.assertEqual(self.client.get(f'{PREFIX}/snapshot',params={'book_id':B,'day':DAY}).status_code,401)
        self.assertEqual(self.get(actor=OC).status_code,404)
        self.assertEqual(self.get(actor=OC,endpoint='grants').status_code,404)
        self.assertEqual(self.reads,[])
    def test_active_only_and_revoke(self):
        self.assertEqual(self.get().json()['books'],[B])
        self.assertEqual(self.act('invite',OA,0).status_code,200)
        self.assertEqual(self.get().json()['books'],[B])
        self.assertEqual(self.act('accept',OB,1).status_code,200)
        r=self.get(); self.assertEqual(r.json()['books'],[A,B]);self.assertEqual(r.headers['cache-control'],'no-store')
        self.assertEqual(self.get(book=C,actor=OC).json()['books'],[C])
        self.assertEqual(self.act('revoke',OA,2).status_code,200)
        self.assertEqual(self.get().json()['books'],[B])
        self.assertEqual(self.act('invite',OA,3).status_code,200)
        self.assertEqual(self.act('accept',OB,1).status_code,409)
        self.assertEqual(self.get().json()['books'],[B])
    def test_invalid_day_and_payload(self):
        self.assertEqual(self.get(day='2026-12-15').status_code,404)
        self.assertEqual(self.get(day='not-a-day').status_code,404)
        self.assertEqual(self.act('invite',OA,True).status_code,422)
        self.assertEqual(self.act('invite',OA,0,owner=OB).status_code,422)
        self.assertEqual(self.reads,[])
    def test_read_only_transaction_and_management(self):
        self.assertEqual(self.get().status_code,200)
        r=self.get(endpoint='grants');self.assertEqual(r.status_code,200)
        self.assertEqual(r.headers['cache-control'],'no-store')
        self.assertEqual(self.calls,['SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY']*2)

    def test_import_independent_gate_grant_and_scope(self):
        self.assertEqual(self.get(endpoint='import-reference').status_code,404)
        os.environ[rc.IMPORT_GATE]='1'
        os.environ[rc.GATE]='0'
        self.assertEqual(self.get(endpoint='import-reference').status_code,404)
        os.environ[rc.GATE]='1'
        self.assertEqual(self.get(endpoint='import-reference').status_code,409)
        self.assertEqual(self.act('invite',OA,0).status_code,200)
        self.assertEqual(self.get(endpoint='import-reference').status_code,409)
        self.assertEqual(self.act('accept',OB,1).status_code,200)
        self.assertEqual(self.get(endpoint='import-reference',actor=OC).status_code,404)
        self.assertEqual(self.get(endpoint='import-reference',day='2026-12-15').status_code,404)
        r=self.get(endpoint='import-reference')
        self.assertEqual(r.status_code,200)
        self.assertEqual(r.json()['books'],[A,B])
        self.assertEqual(r.headers['cache-control'],'no-store')
        self.assertEqual(self.imports,[{A,B}])
        self.assertEqual(self.act('revoke',OA,2).status_code,200)
        self.assertEqual(self.get(endpoint='import-reference').status_code,409)
        self.assertEqual(self.imports,[{A,B}])

if __name__=='__main__':
    unittest.main()
