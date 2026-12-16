import sys
import unittest
from pathlib import Path
from uuid import UUID

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server-tools/shared-inventory"))
from grant_lifecycle import change, visible_grants

A, B, C, OA, OB, OC = [str(UUID(int=i)) for i in range(1,7)]
OWNERS = {A:OA,B:OB,C:OC}
DAY = "2026-12-16"

def op(old=None, action="invite", actor=OA, revision=0, owners=OWNERS, today=DAY):
    return change(old, action=action, actor=actor, source_book=A,
                  recipient_book=B, owners=owners, expected_revision=revision, server_day=today)

def visible(shares, owners=OWNERS, day=DAY, actor=OB):
    return visible_grants(shares, viewer_book=B, viewer_owner=actor,
                          owners=owners, server_day=DAY, requested_day=day)

class GrantLifecycleTest(unittest.TestCase):
    def test_pending_accept_and_read_only(self):
        pending = op()
        self.assertEqual(visible([pending]), [])
        active = op(pending,"accept",OB,1)
        grant = visible([active])[0]
        self.assertEqual(grant.source_book_id,A)
        self.assertEqual(grant.revision,2)
        self.assertFalse(grant.can_edit)

    def test_revocation_and_reinvite_require_fresh_accept(self):
        active = op(op(),"accept",OB,1)
        revoked = op(active,"revoke",OA,2)
        self.assertEqual(visible([revoked]),[])
        pending = op(revoked,"invite",OA,3)
        self.assertEqual(visible([pending]),[])
        with self.assertRaisesRegex(ValueError,"STALE_REVISION"):
            op(pending,"accept",OB,1)
        self.assertEqual(visible([op(pending,"accept",OB,4)])[0].revision,5)

    def test_only_correct_owner_can_act(self):
        pending = op()
        for old,action,actor,rev in ((None,"invite",OB,0),
                (pending,"accept",OA,1),(pending,"reject",OC,1),
                (pending,"revoke",OC,1)):
            with self.assertRaisesRegex(ValueError,"ACTOR_SCOPE"):
                op(old,action,actor,rev)

    def test_owner_change_and_missing_book_fail_closed(self):
        active = op(op(),"accept",OB,1)
        self.assertEqual(visible([active],{A:OC,B:OB}),[])
        self.assertEqual(visible([active],{B:OB}),[])
        with self.assertRaisesRegex(ValueError,"OWNER_CHANGED"):
            op(active,"revoke",OC,2,{A:OC,B:OB})
        with self.assertRaisesRegex(ValueError,"BOOK_SCOPE"):
            op(owners={A:OA})

    def test_current_day_and_recipient_scope(self):
        active = op(op(),"accept",OB,1)
        for requested in ("2026-12-15","2026-12-17"):
            with self.assertRaisesRegex(ValueError,"BOOK_OR_DAY_SCOPE"):
                visible([active],day=requested)
        with self.assertRaisesRegex(ValueError,"BOOK_OR_DAY_SCOPE"):
            visible([active],actor=OC)
        with self.assertRaisesRegex(ValueError,"DUPLICATE_GRANT"):
            visible([active,active])

    def test_reject_and_invalid_replay(self):
        pending = op()
        rejected = op(pending,"reject",OB,1)
        self.assertEqual(visible([rejected]),[])
        with self.assertRaisesRegex(ValueError,"INVALID_TRANSITION"):
            op(rejected,"accept",OB,2)
        self.assertEqual(op(rejected,"invite",OA,2).revision,3)
        with self.assertRaisesRegex(ValueError,"STALE_REVISION"):
            op(pending,"accept",OB,True)

if __name__ == "__main__":
    unittest.main()
