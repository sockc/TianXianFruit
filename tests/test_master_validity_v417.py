"""RC1 source regression: actual Android entry points, no tombstone resurrection."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
DB = (ROOT / "app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
UI = (ROOT / "app/src/main/java/com/tianxian/fruit/ui/AppUi.kt").read_text()

def section(source, start, end):
    return source.split(start,1)[1].split(end,1)[0]

class MasterValidityV417(unittest.TestCase):
    def test_live_selection_and_same_name_guard(self):
        self.assertIn("WHERE enabled=1 AND deleted=0", section(DB,"fun getFruits()","fun addFruit("))
        self.assertIn("if (fruitAddMatch(db, clean) != null) return -1",section(DB,"fun addFruit(","fun restoreFruitForAdd("))
        self.assertIn("WHERE deleted=0",section(DB,"fun getFruitAdminRecords()","fun reorderFruits("))
        self.assertIn("enabled=1 AND deleted=0",section(DB,"fun activePurchaseFruit(","fun purchaseFruitProblem("))
    def test_new_writes_guarded_inside_transaction(self):
        for start,end,guard in [
            ("fun addPurchaseOrder(","fun updatePurchaseOrder(","lines.any { !activePurchaseFruit(db,it.fruit) }"),
            ("fun upsertCollaborationPlanItem(","fun upsertPurchaseDraftToCollaboration(","!activePurchaseFruit(db,fruit)"),
            ("fun savePurchasePlan(","private fun refreshPurchasePlanStatus(","lines.any { !activePurchaseFruit(db,it.fruit) }"),
            ("fun completeCollaborationPlanItem(","fun updateCompletedCollaborationPlanItem(","!activePurchaseFruit(db,FruitOption(fruitId,fruitName,unit))")]:
            s=section(DB,start,end)
            self.assertIn(guard,s)
            self.assertLess(s.index("db.beginTransaction()"),s.index(guard))
    def test_pending_edit_no_snapshot_fallback_or_partial_buyer(self):
        s=section(UI,"fun saveEditedPendingPlan(","fun purchaseHasUnsavedChanges(")
        self.assertNotIn("FruitOption(id, name, row.unit)",s)
        self.assertIn("purchaseFruitProblem",s)
        s=section(DB,"fun upsertPurchaseDraftToCollaboration(","fun assignPendingCollaborationBuyer(")
        self.assertIn("if (itemId != null && existing == null) return -1",s)
        self.assertIn("if (assigned != 1) return -1",s)
        self.assertLess(s.index("db.beginTransaction()"),s.index("upsertCollaborationPlanItem("))
        self.assertGreater(s.index("db.setTransactionSuccessful()"),s.index("if (assigned != 1)"))

if __name__ == "__main__":
    unittest.main()
