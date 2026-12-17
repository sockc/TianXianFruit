"""Policy / archived native SQL shape tests. No real PG is claimed."""
import ast
import os
from datetime import date, datetime, timezone
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase, main
from unittest.mock import patch
from fastapi import HTTPException
import native_business_admission as a
import native_business_patch as b

class Row:
    def __init__(self, value): self.value=value
    def scalar(self): return self.value
    def first(self): return self.value
    def mappings(self): return self
    def all(self): return self.value
class DB:
    def __init__(self,*responses): self.responses=list(responses); self.calls=[]
    def execute(self,sql,params=None):
        self.calls.append((str(sql),params))
        return Row(self.responses.pop(0))

class Gate(TestCase):
    def check(self, enabled, rows, expected=None, code=None, history="1"):
        with patch.dict(os.environ,{a.FLAG:"1" if enabled else "0",
                                   "TIANXIAN_SHARED_BUSINESS_HISTORY_V107":history}):
            db=DB(*rows)
            if code:
                with self.assertRaises(HTTPException) as err: a.mode(db)
                self.assertEqual(err.exception.status_code,code)
            else:
                self.assertIs(a.mode(db),expected)
            self.assertFalse(db.responses)
    def test_pre_migration_and_staged_unchanged(self):
        self.check(False,[None,None],False)
        self.check(False,["latch",False,False,False,False],False)
    def test_fail_closed_when_latch_lost_or_reset(self):
        self.check(False,[None,"terms"],code=503)
        self.check(False,["latch",False,True],code=503)
        self.check(False,["latch",None],code=404)
        self.check(False,["latch",True],code=404)
    def test_no_enable_without_latch_and_history(self):
        self.check(True,[None],code=503)
        self.check(True,["latch",False],code=503)
        self.check(True,["latch",True,True,True],True)
        self.check(True,["latch",True,False],code=503)
        self.check(True,["latch",True,True,True],code=503,history="0")
        self.check(True,["latch",True,True,False],code=503)

class SQL(TestCase):
    # Exact anchor shapes of archived V107, not an alternative SQL dialect.
    period="EXISTS (SELECT 1 FROM business_share_history_period_v107 hp WHERE hp.source_book_id=g.source_book_id AND hp.start_day<=CAST(:day AS date))"
    snapshot="SELECT g.revision FROM business_share_reset_rc1 g WHERE g.state='ACTIVE' ORDER BY x.sync_id LIMIT :lim"
    def test_same_statement_current_and_history(self):
        out=a.restrict_history_snapshot(self.snapshot.replace("ORDER BY","AND "+self.period+" ORDER BY"),self.period)
        for expected in ("g.source_owner_id","g.recipient_owner_id","ms.owner_user_id<>",
            "NOT ms.business_enabled","ms.business_resumed_on>", "bt.grant_revision=g.revision",
            "bt.expires_at<=statement_timestamp()", "ht.grant_revision=hp.accept_revision",
            "ho.invite_revision=hp.accept_revision-1","ht.expires_at<=statement_timestamp()",
            "Asia/Shanghai","interval '5 hours'"):
            self.assertIn(expected,out)
        self.assertLess(out.index("ms.business_resumed_on"),out.index("ORDER BY x.sync_id"))
        self.assertIn("ht.grant_revision=hp.accept_revision",a.restrict_authorized_day(
            "SELECT 1 FROM business_share_reset_rc1 g WHERE "+self.period,self.period))
    def test_edit_filter_has_no_day_bind(self):
        sql="SELECT g.revision FROM business_share_reset_rc1 g WHERE g.recipient_book_id=CAST(:r AS uuid)"
        out=a.restrict_edit_grant(sql)
        self.assertIn("NOT ms.business_enabled",out)
        self.assertNotIn(":day",out)
        for fn,args in [(a.restrict_snapshot,("SELECT 1",)),(a.restrict_edit_grant,("SELECT 1",)),
            (a.restrict_history_period,("SELECT 1",)),(a.restrict_history_snapshot,(self.snapshot,"absent"))]:
            with self.assertRaises(ValueError): fn(*args)
    def test_legacy_accept_term_requires_exact_trigger(self):
        p=dict(s="s",r="r",so="so",ro="ro")
        db=DB(None)
        with self.assertRaises(HTTPException): a.term_for_legacy_accept(db,p,3)
        self.assertEqual(len(db.calls),1)
        db=DB((1,),None)
        a.term_for_legacy_accept(db,p,3)
        self.assertIn("accept_revision=:rev AND accepted_at=now()",db.calls[0][0])
        self.assertIn("INSERT INTO business_share_bilateral_term_rc14",db.calls[1][0])
        self.assertEqual(db.calls[1][1]["rev"],3)
    def test_legacy_new_invitation_blocked_and_revoke_available(self):
        p={}
        db=DB()
        with self.assertRaises(HTTPException): a.guard_legacy_change(db,p,"INVITE",1)
        for action in ("REVOKE","LEAVE","DECLINE"): a.guard_legacy_change(db,p,action,1)
        self.assertEqual(db.calls,[])
    def test_advisory_grants_redact_and_resume_clip(self):
        def item(): return dict(state="ACTIVE",source_book_id="s",recipient_book_id="r",revision=3,
            edit_allowed=True,edit_revision=1,history_periods=[{"start_day":"2000-01-01"}])
        day=date(2026,12,15)
        expiry=datetime(2027,12,17,tzinfo=timezone.utc)
        db=DB(dict(term_ok=False,settings_ok=True,expires_at=expiry),dict(term_ok=True,settings_ok=False,expires_at=None),
              dict(term_ok=True,settings_ok=True,source_resume=day,recipient_resume=None,expires_at=expiry),
              [{"start_day":date(2026,12,1),"end_day":date(2026,12,10)},
               {"start_day":date(2026,12,12),"end_day":None}])
        items=a.decorate_grants(db,{"grants":[item(),item(),item()]})["grants"]
        self.assertEqual([i["state"] for i in items],["EXPIRED","PAUSED","ACTIVE"])
        for i in items[:2]:
            self.assertEqual(i["history_periods"],[])
            self.assertFalse(i["edit_allowed"])
            self.assertEqual(i["revision"],3)
        self.assertEqual(items[-1]["history_periods"],[{"start_day":"2026-12-15","end_day":None}])
        self.assertEqual(items[-1]["expires_at"],"2027-12-17T00:00:00Z")
    def test_unknown_source_never_builds(self):
        with TemporaryDirectory() as td:
            src=Path(td)/"source";src.mkdir()
            (src/next(iter(b.HASHES))).write_text("unknown")
            out=Path(td)/"out"
            with self.assertRaisesRegex(ValueError,"SOURCE_SHA_MISMATCH"): b.build(src,out)
            self.assertFalse(out.exists())

if __name__=="__main__":main()
