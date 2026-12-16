import unittest
from dataclasses import replace
from datetime import date, datetime, timezone, timedelta
from uuid import UUID
from purchase_inventory_scope import PurchaseEdge, SharingSettings, admitted_grants, update_settings

def ident(i): return str(UUID(int=i))
A,B,C = map(ident, (1,2,3))
OA,OB,OC = map(ident, (11,12,13))
NOW = datetime(2026,12,17,4,tzinfo=timezone.utc)
DAY = date(2026,12,17)
OWNERS = {A:OA,B:OB,C:OC}
SETTINGS = dict.fromkeys(OWNERS, SharingSettings())
AB = PurchaseEdge(ident(21), A,B,OA,OB,DAY-timedelta(days=5),
    NOW-timedelta(days=2),NOW+timedelta(days=300),365,2,"ACCEPTED","OPEN",True)
BC = replace(AB,invitation=ident(22),host=B,guest=C,inviter=OB,recipient=OC)

def grants(edges=(AB,BC), viewer=A, actor=OA, settings=SETTINGS, owners=OWNERS, now=NOW, today=DAY):
    return admitted_grants(edges,viewer=viewer,actor=actor,owners=owners,
        settings=settings,now=now,today=today)

class TestScope(unittest.TestCase):
    def test_direct_both_directions_not_transitive(self):
        self.assertEqual([g.source_book_id for g in grants()], [B])
        self.assertEqual([g.source_book_id for g in grants(viewer=B,actor=OB)], [A,C])
        self.assertEqual([g.source_book_id for g in grants(viewer=C,actor=OC)], [B])

    def test_pause_both_master_but_inventory_view_local(self):
        for b in (A,B):
            self.assertEqual(grants(settings={**SETTINGS,b:SharingSettings(purchase_enabled=False)}), [])
        self.assertEqual(grants(settings={**SETTINGS,A:SharingSettings(inventory_view=False)}), [])
        self.assertEqual(len(grants(settings={**SETTINGS,B:SharingSettings(inventory_view=False)})),1)
        self.assertEqual(len(grants(settings={**SETTINGS,A:SharingSettings(business_enabled=False)})),1)

    def test_no_unbound_revoked_expired_missing_date_wrong_owner(self):
        for changes in (dict(state="PENDING"),dict(state="REVOKED"),dict(session_state="CLOSED"),
                        dict(expires_at=NOW),dict(buyer_bound=False),dict(accepted_at=None),
                        dict(recipient=OC),dict(starts_on=DAY+timedelta(days=1)),dict(duration_days=1)):
            self.assertEqual(grants([replace(AB,**changes)]), [], changes)

    def test_reinvite_date_fence_and_duplicate_scope(self):
        self.assertEqual(grants([AB])[0].starts_on,"2026-12-15")
        renewed=replace(AB,invitation=ident(23),accepted_at=NOW,revision=1)
        self.assertEqual(grants([AB,renewed])[0].starts_on,"2026-12-17")
        self.assertEqual(len(grants([AB,renewed])),1)

    def test_cutover_and_wrong_context(self):
        early=datetime(2026,12,16,20,59,tzinfo=timezone.utc)
        g=grants([replace(AB,accepted_at=early)],now=early,today=date(2026,12,16))
        self.assertEqual(g[0].starts_on,"2026-12-16")
        with self.assertRaisesRegex(ValueError,"BOOK_SCOPE"): grants(actor=OC)
        with self.assertRaisesRegex(ValueError,"DAY_SCOPE"): grants(today=DAY-timedelta(days=1))
        with self.assertRaisesRegex(ValueError,"MISSING_SETTINGS"): grants(settings={A:SharingSettings()})

    def test_settings_cas(self):
        old=SharingSettings()
        paused=update_settings(old,0,purchase_enabled=False)
        self.assertEqual(paused,SharingSettings(purchase_enabled=False,revision=1))
        self.assertEqual(update_settings(paused,1,purchase_enabled=True).revision,2)
        for kwargs in ({"purchase_enabled":1},{"source":B},{}):
            with self.assertRaises(ValueError): update_settings(old,0,**kwargs)
        with self.assertRaisesRegex(ValueError,"STALE_SETTINGS"): update_settings(paused,0,inventory_view=False)

if __name__=="__main__": unittest.main()
