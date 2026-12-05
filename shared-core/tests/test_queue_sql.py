"""Run the extracted Android queue SQL on real in-memory SQLite."""
from pathlib import Path
import re
import sqlite3
import unittest

SOURCE = (Path(__file__).resolve().parents[1] / "src/commonMain/kotlin/com/tianxian/fruit/data/AndroidBaselinePolicies.kt").read_text(encoding="utf-8")

def constant(name):
    return re.search(r'const val ' + name + r' = """(.*?)"""', SOURCE, re.S).group(1)

class QueueSqlTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute("""CREATE TABLE sync_change_log(
            id INTEGER PRIMARY KEY, table_name TEXT, record_sync_id TEXT,
            row_version INTEGER, uploaded INTEGER DEFAULT 0)""")

    def tearDown(self):
        self.db.close()

    def pending(self):
        return self.db.execute("SELECT q.id,q.table_name,q.record_sync_id,q.row_version FROM sync_change_log q WHERE q.uploaded=0 AND "
                               + constant("LATEST_PENDING") + " ORDER BY " + constant("ORIGINAL_ORDER")).fetchall()

    def add(self, id_, table, sync_id, version):
        self.db.execute("INSERT INTO sync_change_log VALUES(?,?,?,?,0)", (id_, table, sync_id, version))

    def test_latest_parent_keeps_original_order(self):
        self.add(1, "purchase_order", "parent", 1)
        self.add(2, "purchase_item", "child", 1)
        self.add(3, "purchase_order", "parent", 2)
        self.assertEqual([(3,"purchase_order","parent",2),(2,"purchase_item","child",1)], self.pending())

    def test_acknowledgment_preserves_later_edit(self):
        self.add(1, "purchase_order", "parent", 1)
        sent = [row[0] for row in self.pending()]
        self.add(2, "purchase_order", "parent", 2)
        self.db.executemany("UPDATE sync_change_log SET uploaded=1 WHERE id=?", [(i,) for i in sent])
        self.assertEqual([(2,"purchase_order","parent",2)], self.pending())

    def test_table_names_isolate_matching_sync_ids(self):
        self.add(1, "purchase_order", "same", 1)
        self.add(2, "purchase_item", "same", 1)
        self.assertEqual(2, len(self.pending()))

if __name__ == "__main__":
    unittest.main()
