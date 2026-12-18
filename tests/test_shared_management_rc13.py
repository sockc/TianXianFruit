"""RC13 stage-1 narrow source guard."""
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit/ui"
class TestCompactManagement(unittest.TestCase):
    def test_compact_purchase_entry(self):
        ui=(ROOT/"AppUi.kt").read_text()
        header=ui.split('"计划金额：${money(dayPlannedTotal)}"',1)[1].split('} else {',1)[0]
        self.assertLess(header.index('label = "导入账单"'),header.index('if (sharing) "共享中" else "未共享"'))
        self.assertIn('dailyShared.sources.any',header)
        self.assertIn('!dailyShared.stale',header)
        self.assertIn('if (!dailyShared.invitations.daily) item(key = "inline_shared_purchase")',ui)
        self.assertIn('compactManagementOnly = true',ui)
    def test_annual_new_invites_and_fullscreen_only(self):
        ui=(ROOT/"SimpleSharedPurchaseUi.kt").read_text()
        self.assertIn('val durationDays = 365',ui)
        self.assertNotIn('Text("共享有效期"',ui)
        self.assertNotIn('putInt("$preferenceKey:duration"',ui)
        self.assertIn('if (periodSupported) durationDays else 1',ui)
        self.assertIn('DialogProperties(usePlatformDefaultWidth = false',ui)
        self.assertIn('api.setImportPreference(settingBook, value, prior.revision)',ui)
if __name__=="__main__": unittest.main()
