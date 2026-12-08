"""RC5 explicit fruit recovery source and SQLite contract regression."""
from pathlib import Path
import sqlite3
import unittest

ROOT = Path(__file__).resolve().parents[1]
DB = (ROOT / "app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
UI = (ROOT / "app/src/main/java/com/tianxian/fruit/ui/AppUi.kt").read_text()

class FruitRecoveryV417(unittest.TestCase):
    def test_explicit_recovery_and_exact_identity(self):
        add = DB.split("fun addFruit(",1)[1].split("fun restoreFruitForAdd(",1)[0]
        restore = DB.split("fun restoreFruitForAdd(",1)[1].split("fun getAllFruits(",1)[0]
        self.assertLess(add.index("db.beginTransaction()"), add.index("fruitAddMatch(db, clean)"))
        self.assertIn("if (fruitAddMatch(db, clean) != null) return -1", add)
        self.assertLess(restore.index("db.beginTransaction()"), restore.index("if (current != expected)"))
        self.assertIn("id=? AND sync_id=? AND row_version=? AND name=? AND enabled=? AND deleted=?", restore)
        self.assertIn('put("deleted", 0)', restore)
        self.assertNotIn('put("sync_id"', restore)
        self.assertNotIn('put("default_unit"', restore)
        self.assertNotIn("purchase_plan_item", restore)
        self.assertIn("if (changed != 1) return false", restore)
        self.assertIn("NOT EXISTS (", DB.split("fun disableFruit(",1)[1].split("fun restoreFruit(",1)[0])
        dialog = UI.split("private fun AddFruitDialog(",1)[1].split("private fun FruitEditDialog(",1)[0]
        self.assertIn("确认恢复", dialog)
        self.assertIn("db.restoreFruitForAdd(candidate)", dialog)
        self.assertIn("商品名称已存在", dialog)
        self.assertEqual(UI.count("AddFruitDialog("), 4)

    def test_sqlite_tombstone_unique_name_and_version_guard(self):
        con = sqlite3.connect(":memory:")
        self.addCleanup(con.close)
        con.executescript("""
            CREATE TABLE fruit(id INTEGER PRIMARY KEY, name TEXT UNIQUE, default_unit TEXT,
                enabled INTEGER, deleted INTEGER, sync_id TEXT, row_version INTEGER);
            CREATE TABLE purchase_plan_item(fruit_id INTEGER, deleted INTEGER);
            INSERT INTO fruit VALUES(1228490546833476,'龙眼','件',1,1,'fruit-original',7);
            INSERT INTO purchase_plan_item VALUES(1228490546833476,1);
        """)
        with self.assertRaises(sqlite3.IntegrityError):
            con.execute("INSERT INTO fruit VALUES(2,'龙眼','箱',1,0,'new',1)")
        where = "id=? AND sync_id=? AND row_version=? AND name=? AND enabled=? AND deleted=?"
        update = "UPDATE fruit SET enabled=1, deleted=0 WHERE " + where
        original = (1228490546833476,'fruit-original',7,'龙眼',1,1)
        self.assertEqual(con.execute(update,(original[0],original[1],6,*original[3:])).rowcount,0)
        self.assertEqual(con.execute(update,original).rowcount,1)
        self.assertEqual(con.execute(update,original).rowcount,0)
        self.assertEqual(con.execute("SELECT * FROM fruit").fetchone(),
                         (1228490546833476,'龙眼','件',1,0,'fruit-original',7))
        self.assertEqual(con.execute("SELECT * FROM purchase_plan_item").fetchone(),(1228490546833476,1))

if __name__ == "__main__":
    unittest.main()
