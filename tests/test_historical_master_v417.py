"""Protected historical item correction must not manufacture a new reference."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
DB=(ROOT/"app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
UI=(ROOT/"app/src/main/java/com/tianxian/fruit/ui/AppUi.kt").read_text()
CM=(ROOT/"app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()
class HistoricalMasterValidityV417(unittest.TestCase):
    def test_protected_original_identity(self):
        s=DB.split("fun updatePurchaseOrder(",1)[1].split("fun deletePurchaseOrder(",1)[0]
        self.assertIn("line.historicalItemId?.let { originals[it] } ?: return false",s)
        self.assertIn("original.fruitId != line.fruit.id || original.fruitName != line.fruit.name",s)
        self.assertIn("!retainedIds.add(original.id)",s)
        self.assertIn("if (oldDate != date) return false",s)
        self.assertLess(s.index("for ((index,line)"),s.index('val changed ='))
        self.assertIn("AND id NOT IN",s)
        retain=s.split("if (retained != null)",1)[1].split("return@forEachIndexed",1)[0]
        for key in ["fruit_id","fruit_name","sync_id","order_id"]:
            self.assertNotIn('put("'+key+'"',retain)
        self.assertIn('if (count != 1) return false',retain)
        self.assertIn('db.insertOrThrow(',s)
    def test_ui_exact_id_and_compiler_fix(self):
        self.assertIn("historicalItemId = item.id",UI)
        self.assertEqual(UI.count("historicalItemId = r.historicalItemId"),2)
        self.assertIn("historicalItemId = row.itemId",UI)
        self.assertIn("PendingMasterIsolationPolicy.Row(c.tableName",CM)
if __name__=="__main__":
    unittest.main()
