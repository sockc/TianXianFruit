"""RC6 restore protocol source contracts, not live backend verification."""
from pathlib import Path
import unittest
ROOT = Path(__file__).resolve().parents[1]
DB = (ROOT / "app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
CM = (ROOT / "app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()
UI = (ROOT / "app/src/main/java/com/tianxian/fruit/ui/AppUi.kt").read_text()

class FruitRestoreV94(unittest.TestCase):
    def test_explicit_dedicated_route(self):
        s=CM.split("private fun pushLocalConflictResolution(",1)[1].split("private fun conflictPayload(",1)[0]
        self.assertIn("explicitFruitRestore && conflict.manualRequired",s)
        self.assertIn('"/api/v1/sync/fruit-restore-v94"',s)
        self.assertIn("db.completeFruitRestore(conflict,nextVersion,accepted,snapshot)",s)
        self.assertIn("accepted.optInt",s)
        self.assertIn("本机资料及队列",s)
    def test_receipt_rebases_and_never_advances_cursor(self):
        s=DB.split("internal fun completeFruitRestore(",1)[1].split("private fun markRecordChangesUploaded(",1)[0]
        self.assertIn("snapshot.localChangeIds.forEach",s)
        self.assertIn("acceptedVersion + 1",s)
        self.assertIn("db.beginTransaction()",s)
        self.assertNotIn("setServerCursor(",s)
        self.assertNotIn("applyRemoteRecord(",s)
    def test_business_confirmation_excludes_masters(self):
        s=UI.split("private fun SyncConflictDialog(",1)[1].split("@Composable",1)[0]
        self.assertIn('val business = conflicts.filterNot',s)
        self.assertIn("onUseCloud(business)",s)
        self.assertIn("onUseLocal(listOf(conflict))",s)
        self.assertNotIn("onUseCloud(conflicts)",s)

if __name__ == "__main__":
    unittest.main()
