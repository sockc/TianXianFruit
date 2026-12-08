"""Regression contracts for invalid pending item recovery and cloud diagnostics."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
DB=(ROOT/"app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
UI=(ROOT/"app/src/main/java/com/tianxian/fruit/ui/AppUi.kt").read_text()
CM=(ROOT/"app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()

class PendingMasterRecoveryV417(unittest.TestCase):
    def test_cancel_rechecks_inside_transaction(self):
        s=DB.split("fun deleteCollaborationPlanItem(",1)[1].split("fun completeCollaborationPlanItem(",1)[0]
        self.assertLess(s.index("db.beginTransaction()"),s.index("val item ="))
        self.assertLess(s.index("if (linkedCompletion) return false"),s.index("val changed ="))
        self.assertIn("id=? AND deleted=0 AND status=0",s)
        self.assertIn("if (changed != 1) return false",s)
        self.assertIn("finally",s)
    def test_repair_preserves_original_values(self):
        s=UI.split("val repair = row.planItemId",1)[1].split("val targetUnit =",1)[0]
        self.assertIn("row.copy(fruitId = fruit.id, fruitNameSnapshot = fruit.name",s)
        for field in ["totalCost =","quantity =","buyerId =","unit =","unitPrice ="]:
            self.assertNotIn(field,s)
    def test_cloud_diagnostics_are_read_only_and_exact(self):
        s=CM.split("private fun cloudPendingMasterProblem(",1)[1].split("// The rejected link",1)[0]
        self.assertIn("error.statusCode != 409",s)
        self.assertIn("event.payload.optLong",s)
        self.assertIn("event.rowVersion <= ref.fruitVersion",s)
        self.assertIn("if (!complete || session() != current)",s)
        self.assertIn("0 until 4",s)
        self.assertIn("pull.nextCursor <= cursor",s)
        for action in ["setServerCursor(","applyRemoteSyncEvent(","markSyncChangesUploaded(","saveSyncConflict(","pushBatch("]:
            self.assertNotIn(action,s)

if __name__=="__main__":
    unittest.main()
