"""Pure policy plus real FastAPI HTTP with a transactional in-memory store double.
Not PostgreSQL acceptance; the exact SQL/trigger and native routes need PG.
"""
from contextlib import contextmanager, nullcontext
from copy import deepcopy
from types import SimpleNamespace
from unittest import TestCase, main
from unittest.mock import patch
from fastapi import FastAPI, HTTPException
from fastapi.testclient import TestClient
from bilateral_business_invitation import (Direction, Offer, Conflict, plan_accept,
    NativeBusinessStore, reverse_pair, build_bilateral_router, active_term_sql, decorate_expired_grants, guard_legacy_accept)

A="00000000-0000-0000-0000-000000000001"
B="00000000-0000-0000-0000-000000000002"
C="00000000-0000-0000-0000-000000000003"
AO="00000000-0000-0000-0000-000000000011"
BO="00000000-0000-0000-0000-000000000012"
CO="00000000-0000-0000-0000-000000000013"
P=dict(s=A,r=B,so=AO,ro=BO)

class PlanTest(TestCase):
    def test_bilateral_and_one_way(self):
        for share in (True,False):
            p=plan_accept(Direction("INVITED",3),Direction(),Offer(True),
                expected_revision=3,expected_reverse_revision=0,share_back=share,
                allow_edit=False,edit_enabled=True)
            self.assertEqual(p.forward,Direction("ACTIVE",4,True,1))
            self.assertEqual(p.reverse,Direction("ACTIVE",1) if share else Direction())
            self.assertEqual(p.create_reverse,share)
    def test_existing_reverse_preserved(self):
        reverse=Direction("ACTIVE",8,True,5)
        p=plan_accept(Direction("INVITED",1),reverse,Offer(False),
            expected_revision=1,expected_reverse_revision=8,share_back=True,
            allow_edit=False,edit_enabled=True)
        self.assertEqual(p.reverse,reverse)
        self.assertFalse(p.create_reverse)
        self.assertEqual(p.reverse_outcome,"EXISTING")
    def test_no_stale_expired_legacy_or_gate_bypass(self):
        args=dict(expected_revision=1,expected_reverse_revision=0,share_back=True,
            allow_edit=False,edit_enabled=True)
        for f,r,o,overrides in [
            (Direction("INVITED",1),Direction(),None,{}),
            (Direction("INVITED",1),Direction(),Offer(False,True),{}),
            (Direction("INVITED",2),Direction(),Offer(False),{}),
            (Direction("INVITED",1),Direction("ACTIVE",2),Offer(False),{}),
            (Direction("INVITED",1),Direction(),Offer(True),{"edit_enabled":False}),
            (Direction("INVITED",1),Direction(),Offer(False),{"share_back":False,"allow_edit":True}),
        ]:
            with self.assertRaises(Conflict):
                plan_accept(f,r,o,**dict(args,**overrides))
        self.assertIn("bt.grant_revision=g.revision",active_term_sql())
        self.assertIn("bt.expires_at<=now()",active_term_sql())

    def test_expiry_projection_and_legacy_accept_guard(self):
        class Result:
            def __init__(self,row): self.row=row
            def mappings(self): return self
            def first(self): return self.row
        class Fake:
            def __init__(self,rows): self.rows=iter(rows)
            def execute(self,*a): return Result(next(self.rows))
        expired=dict(state="ACTIVE",source_book_id=A,recipient_book_id=B,revision=3,
                     edit_allowed=True,edit_revision=1,history_periods=[{"start_day":"2026-12-17"}])
        current=dict(expired,revision=4)
        result=decorate_expired_grants(Fake([{"expired":True},{"expired":False}]),{"grants":[expired,current]})
        self.assertEqual(result["grants"][0]["state"],"EXPIRED")
        self.assertFalse(result["grants"][0]["edit_allowed"])
        self.assertEqual(result["grants"][0]["revision"],3)
        self.assertEqual(result["grants"][1]["state"],"ACTIVE")
        with self.assertRaises(HTTPException) as exc:
            guard_legacy_accept(Fake([(1,)]),P,2)
        self.assertEqual(exc.exception.status_code,409)
        guard_legacy_accept(Fake([None]),P,2)

class DB:
    def __init__(self):
        self.directions={}; self.offers={}; self.terms=set()
        self.fail_reverse=False; self.edit_enabled=True;self.mutations=0
    @contextmanager
    def begin(self):
        backup=deepcopy((self.directions,self.offers,self.terms))
        try: yield
        except BaseException:
            self.directions,self.offers,self.terms=backup
            raise
    def execute(self,*_): return None

class MemoryStore(NativeBusinessStore):
    def assert_transaction_day(self): pass
    def scope(self,source,recipient,actor,action,*,lock):
        p=self.pair(source,recipient); actor=str(actor)
        if actor not in (p["so"],p["ro"]) or (action=="invite" and actor!=p["so"]) or (action=="accept" and actor!=p["ro"]):
            raise ValueError("BOOK_SCOPE")
        return p
    def direction(self,p):
        return self.db.directions.get((p["s"],p["r"]),Direction())
    def offer(self,p,forward):
        return self.db.offers.get((p["s"],p["r"],forward.revision)) if forward.state=="INVITED" else None
    def put_direction(self,p,old,new):
        assert self.direction(p)==old
        self.db.directions[(p["s"],p["r"])]=new;self.db.mutations+=1
    def store_offer(self,p,new,allow_edit):
        self.db.offers[(p["s"],p["r"],new.revision)]=Offer(allow_edit)
    def activate(self,p,old,new):
        self.put_direction(p,old,new)
        if self.db.fail_reverse and p["s"]==B: raise RuntimeError("injected second direction failure")
        self.db.terms.add((p["s"],p["r"],new.revision))

class HTTPTest(TestCase):
    def setUp(self):
        self.db=DB(); self.actor=AO;self.gate=True
        self.edits=[]
        owners={A:AO,B:BO,C:CO}
        def pair(s,r):
            s,r=str(s),str(r)
            if s==r or s not in owners or r not in owners: raise ValueError("BOOK_SCOPE")
            return dict(s=s,r=r,so=owners[s],ro=owners[r])
        def assert_edit(db,actor,book):
            self.assertEqual(owners[book],actor); self.edits.append((actor,book))
        patcher=patch("bilateral_business_invitation.NativeBusinessStore",MemoryStore)
        patcher.start();self.addCleanup(patcher.stop)
        app=FastAPI()
        app.include_router(build_bilateral_router(session_factory=lambda:nullcontext(self.db),
            current_user=lambda:SimpleNamespace(id=self.actor),fully_enforced=lambda:self.gate,
            pair=pair,lock_pair=lambda *a:None,history_guard=lambda *a:True,
            edit_enabled=lambda:self.db.edit_enabled,assert_edit_owner=assert_edit))
        self.client=TestClient(app,raise_server_exceptions=False)
        self.base="/api/v1/shared-business-reset"
    def post(self,route,rev=0,reverse=0,**kwargs):
        return self.client.post(self.base+route,json=dict(source=A,recipient=B,
            expected_revision=rev,expected_reverse_revision=reverse,**kwargs))
    def test_sender_choice_then_atomic_accept(self):
        r=self.post("/bilateral-invite",allow_edit=True)
        self.assertEqual(r.status_code,200,r.text)
        self.assertEqual(r.json()["forward"]["state"],"INVITED")
        self.assertEqual(r.json()["duration_days"],365)
        self.assertFalse(self.db.terms)
        self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=True).status_code,404)
        self.actor=BO
        r=self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=True)
        self.assertEqual(r.status_code,200,r.text)
        self.assertEqual(r.json()["reverse_outcome"],"CREATED")
        self.assertEqual(self.db.directions[(A,B)],Direction("ACTIVE",2,True,1))
        self.assertEqual(self.db.directions[(B,A)],Direction("ACTIVE",1,True,1))
        self.assertEqual(self.db.terms,{(A,B,2),(B,A,1)})
        self.assertEqual(self.edits,[(AO,A),(AO,A),(BO,B)])
        self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=True).status_code,409)
    def test_failure_second_direction_rolls_back_both_and_retry(self):
        self.assertEqual(self.post("/bilateral-invite",allow_edit=False).status_code,200)
        self.db.fail_reverse=True;self.actor=BO
        self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=False).status_code,500)
        self.assertEqual(self.db.directions,{(A,B):Direction("INVITED",1)})
        self.assertFalse(self.db.terms)
        self.db.fail_reverse=False
        self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=False).status_code,200)
    def test_new_closed_gate_third_account_and_preserve_prior(self):
        self.gate=False
        self.assertEqual(self.post("/bilateral-invite",allow_edit=False).status_code,404)
        self.assertEqual(self.db.mutations,0)
        self.gate=True;self.actor=CO
        self.assertEqual(self.post("/bilateral-invite",allow_edit=False).status_code,404)
        self.actor=AO
        self.db.directions[(B,A)]=Direction("ACTIVE",5,True,4)
        self.assertEqual(self.post("/bilateral-invite",reverse=5,allow_edit=False).status_code,200)
        self.actor=BO
        self.assertEqual(self.post("/bilateral-accept",rev=1,reverse=5,share_back=True,allow_edit=False).status_code,200)
        self.assertEqual(self.db.directions[(B,A)],Direction("ACTIVE",5,True,4))
        self.assertEqual(self.db.terms,{(A,B,2)})
    def test_operating_day_crossing_rolls_back_both_directions(self):
        self.assertEqual(self.post("/bilateral-invite",allow_edit=False).status_code,200)
        self.actor=BO
        with patch.object(MemoryStore,"assert_transaction_day",side_effect=[None,Conflict("OPERATING_DAY_CHANGED")]):
            self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=False).status_code,409)
        self.assertEqual(self.db.directions,{(A,B):Direction("INVITED",1)})
        self.assertFalse(self.db.terms)
    def test_offer_expiry_after_second_direction_rolls_back(self):
        self.assertEqual(self.post("/bilateral-invite",allow_edit=False).status_code,200)
        self.actor=BO
        with patch.object(MemoryStore,"offer",side_effect=[Offer(False),Offer(False,True)]):
            self.assertEqual(self.post("/bilateral-accept",rev=1,share_back=True,allow_edit=False).status_code,409)
        self.assertEqual(self.db.directions,{(A,B):Direction("INVITED",1)})
        self.assertFalse(self.db.terms)
    def test_legacy_pending_cannot_self_upgrade(self):
        self.db.directions[(A,B)]=Direction("INVITED",7)
        self.actor=BO
        self.assertEqual(self.post("/bilateral-accept",rev=7,share_back=True,allow_edit=False).status_code,409)
        self.assertEqual(self.db.directions[(A,B)],Direction("INVITED",7))
if __name__=="__main__": main()
