"""RC18 local transaction and exact-source authorization boundary checks."""
from datetime import date
from pathlib import Path
from unittest import TestCase, mock
import native_business_admission as a
import native_integration_rc17 as build
import management_settings_store as m
from bilateral_business_invitation import active_term_sql
from purchase_inventory_scope import SharingSettings

class Boundaries(TestCase):
    def test_no_missing_term_fallback_for_reverse_or_history(self):
        self.assertIn("g.updated_at < (SELECT activated_at",active_term_sql())
        self.assertIn("OR EXISTS (SELECT 1 FROM business_share_bilateral_term_rc14 bt",active_term_sql())
        sql=a.restrict_history_period("AND hp.start_day<=:day")
        self.assertIn("hp.accepted_at < (SELECT activated_at",sql)
        self.assertIn("ht.grant_revision=hp.accept_revision",sql)
        self.assertIn("activated_at", (Path(__file__).parent/"BUSINESS_NATIVE_ADMISSION_RC15.sql").read_text())
    def test_retired_legacy_flags_require_closed_without_changing_env(self):
        build.require_retired_reference_gates({})
        for name in build.RETIRED_REFERENCE_GATES:
            with self.assertRaisesRegex(ValueError,"RETIRED_REFERENCE_GATE_NOT_CLOSED"):
                build.require_retired_reference_gates({name:"1"})
    def test_resume_day_sampled_after_lock_and_rechecked(self):
        old=m.SettingsRecord(SharingSettings(purchase_enabled=False))
        db=mock.Mock()
        db.execute.return_value.first.return_value=(1,)
        order=[]
        def verify(*args,**kwargs):
            self.assertTrue(kwargs["lock"]);order.append("lock");return "b","o"
        def day():
            order.append("day")
            return date(2026,12,17 if order.count("day")==1 else 18)
        with mock.patch.object(m,"verified_owner",side_effect=verify),mock.patch.object(m,"read_record",return_value=old):
            with self.assertRaisesRegex(ValueError,"DAY_SCOPE_CHANGED"):
                m.change_record(db,"b","o",0,day,{"purchase_enabled":True})
        self.assertEqual(order,["lock","day","day"])
        params=db.execute.call_args.args[1]
        self.assertEqual(params["purchase_day"],date(2026,12,17))
        # Outer request transaction is responsible for rollback, never commits here.
        db.commit.assert_not_called()
