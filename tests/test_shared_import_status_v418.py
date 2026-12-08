from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class SharedImportStatusV418(unittest.TestCase):
    def test_status_comes_from_existing_scan(self):
        b=(ROOT/"sync/SharedPurchaseImportBridge.kt").read_text()
        u=(ROOT/"ui/DailySharedPurchaseUi.kt").read_text()
        self.assertIn("SharedPurchaseImportStatusBus.publish(session,book,s.sourceBookId,s.date,candidates)",b)
        self.assertIn("SharedPurchaseImportStatusBus.events.collect",u)
        self.assertIn("event.scope==statusScope && event.date==state.purchaseDate",u)
        self.assertIn("it.row==row",u)
        self.assertNotIn("api.importCandidates(",u)
    def test_actual_readback_distinguished(self):
        b=(ROOT/"sync/SharedPurchaseImportStatusBus.kt").read_text()
        self.assertIn('if(localAccounted) "本机已入账" else "云端已入账 · 待同步"',b)
        self.assertIn('"PAYER_MAPPING_REQUIRED"',b)
        self.assertIn('"SETTLEMENT_PROTECTED"',b)
        self.assertIn('"SOURCE_NOT_FINALIZED"',b)
if __name__=="__main__": unittest.main()
