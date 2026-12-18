"""RC16 focused local tests; fixtures are not a PostgreSQL acceptance."""
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from unittest import TestCase
from unittest.mock import patch
from uuid import UUID
from fastapi import HTTPException
import native_purchase_admission as p
from management_settings_store import SettingsRecord
from purchase_inventory_scope import SharingSettings, SQL, TZ

H,G,U,V,I,J=[UUID(int=i) for i in range(1,7)]
DAY=date(2026,12,17)
ROW=dict(id=I,host_book_id=H,recipient_book_id_v82=G,inviter_user_id=U,recipient_user_id=V)
NATIVE_DAY="SELECT i.id FROM native WHERE 1=1 AND (i.recipient_user_id=:uid OR (h.owner_user_id=:uid AND h.id=:current)) ORDER BY i.id FOR SHARE OF i"
DISCOVERY="SELECT s.purchase_date AS starts_on, i.id FROM native WHERE 1=1 AND hu.is_active AND gu.is_active AND ((h.id=:bid AND h.owner_user_id=:uid) OR (g.id=:bid AND g.owner_user_id=:uid))"

class Rows:
    def __init__(self,r):self.r=r
    def mappings(self):return self
    def all(self):return self.r

class DB:
    def __init__(self,*responses):self.responses=list(responses);self.calls=[]
    def execute(self,sql,params):
        self.calls.append((str(sql),params));return Rows(self.responses.pop(0))

class PurchaseAdmission(TestCase):
    def test_fixed_annual_operating_day(self):
        before=datetime(2026,12,17,4,59,tzinfo=TZ)
        after=before+timedelta(minutes=1)
        end,expires=p.annual_window(DAY,before)
        self.assertEqual(end,DAY+timedelta(days=364))
        self.assertEqual(expires.astimezone(TZ),datetime.combine(end+timedelta(days=1),datetime.min.time(),TZ)+timedelta(hours=5))
        self.assertEqual(p.annual_window(DAY,after),(end,expires))
        with self.assertRaises(ValueError): p.annual_window(DAY-timedelta(days=1),after)
        with self.assertRaises(ValueError): p.annual_window(DAY,after.replace(tzinfo=None))
    def test_bound_pair_and_resume_day(self):
        resumed=SettingsRecord(SharingSettings(),purchase_resumed_on=DAY)
        with patch.object(p,'enabled_book',side_effect=[SettingsRecord(SharingSettings()),resumed]):
            self.assertEqual(p.require_pair(None,ROW,DAY)[1],resumed)
        with patch.object(p,'enabled_book',side_effect=[SettingsRecord(SharingSettings()),resumed]):
            with self.assertRaises(HTTPException):p.require_pair(None,ROW,DAY-timedelta(days=1))
        for bad in (None,H):
            with self.assertRaises(HTTPException):p.require_pair(None,dict(ROW,recipient_book_id_v82=bad))
    def test_owner_and_master_check(self):
        with patch.object(p,'verified_owner',return_value=(H,U)),patch.object(p,'read_record',return_value=SettingsRecord(SharingSettings(purchase_enabled=False))):
            with self.assertRaises(HTTPException):p.enabled_book(None,H,U)
        with patch.object(p,'verified_owner',side_effect=ValueError('scope')):
            with self.assertRaises(HTTPException):p.enabled_book(None,H,V)
    def test_exact_book_both_masters_date_and_lock_order(self):
        db=DB([ROW],[(H,),(G,)],[ROW])
        self.assertEqual(p.read_day(db,NATIVE_DAY,{'current':G,'uid':V,'day':DAY}),[ROW])
        first,locks,final=db.calls
        self.assertIn('g.id=:current',first[0])
        self.assertIn('h.id=:current',first[0])
        self.assertEqual(first[0].count('NOT ms.purchase_enabled'),2)
        self.assertEqual(first[0].count('purchase_resumed_on>:day'),2)
        self.assertNotIn('FOR SHARE',first[0])
        self.assertIn('ORDER BY id FOR UPDATE',locks[0])
        self.assertEqual(locks[1]['ids'],','.join(map(str,(H,G))))
        self.assertIn('ORDER BY i.id FOR SHARE OF i',final[0])
        self.assertEqual(final[1]['locked_ids'],str(I))
        # A concurrent rebind or unexpected new edge cannot expand the scope.
        for change in (dict(ROW,id=J),dict(ROW,recipient_book_id_v82=J)):
            with self.assertRaises(HTTPException):p.read_day(DB([ROW],[(H,),(G,)],[change]),NATIVE_DAY,{})
        with self.assertRaises(HTTPException):p.read_day(DB([ROW],[(H,)]),NATIVE_DAY,{})
        self.assertEqual(p.read_day(DB([]),NATIVE_DAY,{}),[])
    def test_import_discovery_fences_and_unrecognized_query(self):
        for work in (True,False):
            sql=p.restrict_discovery(DISCOVERY,work=work)
            self.assertEqual(sql.count('NOT ms.purchase_enabled'),2)
            self.assertIn('GREATEST(s.purchase_date',sql)
            self.assertEqual(sql.count('SELECT ms.purchase_resumed_on'),2)
        for fn,args in ((p.restrict_discovery,{'work':True}),(p.restrict_day_sql,{})):
            with self.assertRaises(ValueError):fn('SELECT 1',**args)
    def test_stock_does_not_require_reverse_buyer_mapping(self):
        self.assertIn('(i.buyer_id_v79 IS NOT NULL) AS buyer_bound',SQL)
        self.assertNotIn('inviter_buyer_id_v82',SQL)
