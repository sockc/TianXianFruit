import unittest
from datetime import date
from management_settings_store import SettingsRecord, transition
from purchase_inventory_scope import SharingSettings

class SettingsTest(unittest.TestCase):
    def test_defaults_and_pause_resume(self):
        day=date(2026,12,17)
        old=SettingsRecord(SharingSettings())
        self.assertTrue(old.settings.inventory_view)
        pause=transition(old,0,day,{"purchase_enabled":False,"business_enabled":False})
        self.assertFalse(pause.settings.purchase_enabled)
        self.assertTrue(pause.settings.inventory_view)
        self.assertEqual(pause.settings.revision,1)
        new=transition(pause,1,day,{"purchase_enabled":True})
        self.assertEqual(new.purchase_resumed_on,day)
        self.assertIsNone(new.inventory_resumed_on)
        self.assertFalse(new.settings.business_enabled)
        self.assertEqual(new.settings.revision,2)
    def test_noop_revision_and_strict_changes(self):
        old=SettingsRecord(SharingSettings())
        day=date(2026,12,17)
        self.assertIs(transition(old,0,day,{"inventory_view":True}),old)
        with self.assertRaisesRegex(ValueError,"STALE_SETTINGS"):
            transition(old,1,day,{"inventory_view":False})
        for changes in ({},{"inventory_view":None},{"purchase_enabled":1},{"grant":True}):
            with self.assertRaises(ValueError): transition(old,0,day,changes)
    def test_independent_resume_dates(self):
        day=date(2026,12,17)
        old=transition(SettingsRecord(SharingSettings()),0,day,{"inventory_view":False})
        new=transition(old,1,day,{"inventory_view":True})
        self.assertEqual(new.inventory_resumed_on,day)
        self.assertIsNone(new.purchase_resumed_on)
        self.assertIsNone(new.business_resumed_on)
if __name__=="__main__": unittest.main()
