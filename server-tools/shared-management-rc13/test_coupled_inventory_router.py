import unittest
from coupled_inventory_router import import_mode
class ImportDecision(unittest.TestCase):
    def decide(self, **changes):
        args=dict(purchase_enabled=True,inventory_view=True,memberships={"native"},
                  grants=[object()],requested_day="2026-12-17",today="2026-12-17",import_enabled=True)
        args.update(changes)
        return import_mode(**args)[0]
    def test_decisions(self):
        self.assertEqual(self.decide(),"SHARED")
        self.assertEqual(self.decide(purchase_enabled=False),"PERSONAL")
        self.assertEqual(self.decide(memberships=set(),grants=[]),"PERSONAL")
        for changes in (dict(inventory_view=False),dict(grants=[]),dict(import_enabled=False),
                        dict(requested_day="2026-12-16"),dict(unresolved=True,memberships=set())):
            self.assertEqual(self.decide(**changes),"BLOCKED")

from contextlib import nullcontext
from datetime import datetime, timezone
from types import SimpleNamespace
from unittest.mock import patch
from uuid import UUID
from fastapi import FastAPI, HTTPException
from fastapi.testclient import TestClient
from coupled_inventory_router import build_coupled_inventory_router
from purchase_inventory_scope import SharingSettings
from reference_projection import Grant

class RouterTest(unittest.TestCase):
    book="00000000-0000-0000-0000-000000000001"
    actor="00000000-0000-0000-0000-000000000011"
    peer="00000000-0000-0000-0000-000000000002"
    def setUp(self):
        self.active=True
        self.import_open=True
        self.auth=True
        self.mode=SharingSettings()
        self.member={"member"}
        self.enabled={"member"}
        self.recognized={"member"}
        self.grants=[Grant(self.peer,self.book,1,"2026-12-16",True,True,False)]
        self.queries=[]
        self.reads=[]
        def user():
            if not self.auth: raise HTTPException(401)
            return SimpleNamespace(id=UUID(self.actor))
        db=SimpleNamespace(execute=lambda sql:self.queries.append(str(sql)),begin=lambda:nullcontext())
        def snapshot(db,**scope):
            self.reads.append(scope)
            return {"sample": "snapshot"}
        def import_(db,**scope):
            self.reads.append(scope)
            return {"sample":"reference"}
        def owner(db,book,actor):
            if str(book)!=self.book or str(actor)!=self.actor: raise ValueError("BOOK_SCOPE")
            return self.book,self.actor
        for key,fn in {
            "verified_owner":owner,
            "read_record":lambda *a:SimpleNamespace(settings=self.mode),
            "read_native_memberships":lambda *a,**kw:self.member,
            "coupled_stock_admission":lambda *a,**kw:(self.grants,{self.book:self.actor,self.peer:self.actor},self.recognized,self.enabled),
        }.items():
            mock=patch("coupled_inventory_router."+key,fn)
            mock.start(); self.addCleanup(mock.stop)
        app=FastAPI()
        app.include_router(build_coupled_inventory_router(session_factory=lambda:nullcontext(db),
            current_user=user,configured_owners=lambda:{},fully_enforced=lambda:self.active,
            stock_enabled=lambda:True,import_enabled=lambda:self.import_open,
            read_snapshot=snapshot,read_import=import_,clock=lambda:datetime(2026,12,17,6,tzinfo=timezone.utc)))
        self.client=TestClient(app)
    def request(self,**kwargs):
        return self.client.get("/api/v1/shared-management/inventory-import",params=dict(
            book_id=kwargs.get("book",self.book),day=kwargs.get("day","2026-12-17")))
    def test_closed_gate_auth_cross_book_and_old_grant_paths(self):
        self.active=False
        self.assertEqual(self.request().status_code,404); self.assertFalse(self.queries)
        self.active=True;self.auth=False
        self.assertEqual(self.request().status_code,401); self.assertFalse(self.queries)
        self.auth=True
        self.assertEqual(self.request(book=self.peer).status_code,404)
        self.assertEqual(self.client.get("/api/v1/shared-inventory/grants").status_code,410)
        self.assertEqual(self.client.post("/api/v1/shared-inventory/grant",json={}).status_code,410)
        self.assertFalse(self.reads)
    def test_shared_reference_exact_read_scope_and_disabled_gate(self):
        r=self.request()
        self.assertEqual(r.status_code,200)
        self.assertEqual(r.json(),dict(contract=1,book_id=self.book,day="2026-12-17",mode="SHARED",reference={"sample":"reference"}))
        self.assertEqual(r.headers["cache-control"],"no-store")
        self.assertEqual(self.reads[0]["authorized_books"],{self.book,self.peer})
        self.assertIn("REPEATABLE READ READ ONLY",self.queries[0])
        self.import_open=False
        self.assertEqual(self.request().json()["mode"],"BLOCKED")
        self.assertEqual(len(self.reads),1)
        self.import_open=True
        self.assertEqual(self.request(day="2026-12-16").json()["mode"],"BLOCKED")
        self.mode=SharingSettings(purchase_enabled=False)
        self.assertEqual(self.request().json()["mode"],"PERSONAL")
        self.assertEqual(len(self.reads),1)
    def test_unresolved_and_paused_peer(self):
        self.member={"member","unbound"}
        self.assertEqual(self.request().json()["mode"],"BLOCKED")
        self.member={"member"}
        self.enabled=set()
        self.grants=[]
        self.assertEqual(self.request().json()["mode"],"PERSONAL")
        self.assertFalse(self.reads)

if __name__=="__main__": unittest.main()
