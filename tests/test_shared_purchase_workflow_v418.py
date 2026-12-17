from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class SharedPurchaseWorkflowV418(unittest.TestCase):
    def test_sources_not_completed_only(self):
        c=(ROOT/"sync/SimpleSharedPurchaseClient.kt").read_text()
        u=(ROOT/"ui/SimpleSharedPurchaseUi.kt").read_text()
        self.assertIn("parseDailySources",c)
        self.assertIn("val sources = sharedState.sources",u)
        self.assertIn("onSaved = { previewVersion++; wakeImport() }",u)
        self.assertIn("if (result.enabled && result.effectiveEnabled != false) wakeImport()",u)
    def test_scan_hint_not_authority(self):
        s=(ROOT/"sync/SharedPurchaseImportBridge.kt").read_text()
        self.assertIn("val forced = refreshHints.remove(capKey)",s)
        self.assertIn("!forced && quietSweeps.shouldDefer",s)
        self.assertIn("db.sharedImportTargetReady(s.date)",s)
        self.assertIn("api.importOrder(book,device,s,candidate,targetCursor)",s)
        self.assertNotIn("setServerCursor(",s)
    def test_preview_automatic(self):
        s=(ROOT/"ui/SharedCompletedActionUi.kt").read_text()
        self.assertIn("LaunchedEffect(row, eligible)",s)
        self.assertNotIn('Text("核对可用操作")',s)
        self.assertIn("cloud.cancelCompletedSharedPurchase",s)
if __name__=="__main__": unittest.main()
