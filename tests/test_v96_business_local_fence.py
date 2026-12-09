"""Exercise exact SQL used by Android local-only shared-business fence."""
import pathlib
import re
import sqlite3
import unittest
import uuid

ROOT=pathlib.Path(__file__).resolve().parents[1]
DB=(ROOT/"app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt").read_text()
PANEL=(ROOT/"app/src/main/java/com/tianxian/fruit/ui/SharedBusinessMainPanel.kt").read_text()
def sql(prefix):
    matches=re.findall(r'"('+re.escape(prefix)+r'[^"\n]*)"', DB)
    assert len(matches)==1, (prefix,len(matches))
    return matches[0]

class SharedBusinessLocalFenceTest(unittest.TestCase):
    def setUp(self):
        self.db=sqlite3.connect(":memory:")
        self.db.executescript("CREATE TABLE store(id INTEGER PRIMARY KEY,sync_id TEXT); CREATE TABLE store_daily_record(id INTEGER PRIMARY KEY,date TEXT,store_id INTEGER,store_sync_id TEXT,sync_id TEXT,deleted INTEGER);")
        self.db.execute(sql("CREATE TABLE IF NOT EXISTS v96_shared_business_fence("))
        self.ledger="ledger-a"
        self.day="2026-12-09"
        self.store="store-a"
        self.record=str(uuid.UUID(bytes=__import__("hashlib").md5(("store_daily_record|"+self.day+"|"+self.store).encode()).digest(),version=3))
        self.db.execute(sql("INSERT OR IGNORE INTO v96_shared_business_fence("),(self.ledger,self.day,self.store,self.record,2))
    def protected(self, rid, ledger=None):
        return self.db.execute(sql("SELECT 1 FROM store_daily_record d JOIN v96_shared_business_fence"),(ledger or self.ledger,rid)).fetchone() is not None
    def location(self, day, store, ledger=None):
        return self.db.execute(sql("SELECT 1 FROM v96_shared_business_fence WHERE"),(ledger or self.ledger,day,store)).fetchone() is not None
    def row(self, rid, day, store_id, store_sync, sid, deleted=0):
        self.db.execute("INSERT INTO store_daily_record VALUES(?,?,?,?,?,?)",(rid,day,store_id,store_sync,sid,deleted))
    def test_exact_position_and_ledger(self):
        self.assertTrue(self.location(self.day,self.store))
        self.assertFalse(self.location(self.day,"store-b"))
        self.assertFalse(self.location("2026-12-08",self.store))
        self.assertFalse(self.location(self.day,self.store,"ledger-b"))
    def test_record_identity_survives_local_id_and_tombstone(self):
        self.row(100,self.day,999,"",self.record,1)
        self.assertTrue(self.protected(100))
        self.assertFalse(self.protected(100,"ledger-b"))
    def test_stable_store_key_and_legacy_local_store(self):
        self.db.execute("INSERT INTO store VALUES(123,?)",(self.store,))
        self.row(1,self.day,123,"","legacy-id")
        self.row(2,self.day,777,self.store,"other-legacy-id")
        self.row(3,"2026-12-08",123,self.store,"history")
        self.row(4,self.day,555,"store-b","unrelated")
        self.assertTrue(self.protected(1))
        self.assertTrue(self.protected(2))
        self.assertFalse(self.protected(3))
        self.assertFalse(self.protected(4))
    def test_duplicate_discovery_is_noop(self):
        self.db.execute(sql("INSERT OR IGNORE INTO v96_shared_business_fence("),(self.ledger,self.day,self.store,self.record,2))
        self.assertEqual(self.db.execute("SELECT count(*) FROM v96_shared_business_fence").fetchone()[0],1)
    def test_release_monotonic_and_stale_protect_noop(self):
        release=sql("UPDATE v96_shared_business_fence SET active=0")
        protect=sql("UPDATE v96_shared_business_fence SET active=1")
        self.db.execute(release,(3,self.ledger,self.day,self.store,self.record,3))
        self.assertFalse(self.location(self.day,self.store))
        self.db.execute(protect,(2,self.ledger,self.day,self.store,self.record,2,2))
        self.assertFalse(self.location(self.day,self.store))
        self.db.execute(protect,(4,self.ledger,self.day,self.store,self.record,4,4))
        self.assertTrue(self.location(self.day,self.store))
        self.db.execute(release,(3,self.ledger,self.day,self.store,self.record,3))
        self.assertTrue(self.location(self.day,self.store))
    def test_checks_precede_local_money_writes(self):
        save=DB.split("    fun saveStoreDailyRecord(",1)[1].split("    fun deleteStoreDailyRecord(",1)[0]
        delete=DB.split("    fun deleteStoreDailyRecord(",1)[1].split("    fun getDailyRecords(",1)[0]
        self.assertLess(save.index("db.beginTransaction()"),save.index("v96RecordProtected(db,targetId)"))
        self.assertLess(save.index("v96LocationProtected(db,date,stableStoreSyncId)"),save.index('db.insert("store_daily_record"'))
        self.assertLess(delete.index("v96RecordProtected(db,id)"),delete.index('db.update("store_daily_record"'))
        self.assertLess(delete.index("v96RecordProtected(db,id)"),delete.index("invalidateProfitDistributionForDate"))
        self.assertIn("if(summary!=null)",PANEL)
        self.assertIn("db.rememberV96SharedPosition(client.book,day,id,summary.version)",PANEL)
if __name__=="__main__":
    unittest.main()
