from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class SharedHistoryV418(unittest.TestCase):
    def test_exact_scoped_resolution(self):
        s=(ROOT/"ui/SharedCompletedActionUi.kt").read_text()
        self.assertIn("db.sharedMirrorIdentity(selection.date,selection.orderId,selection.itemId)",s)
        self.assertIn("SharedPurchaseProgressDedup.matchesMirror",s)
        self.assertIn("candidates.size==1",s)
        self.assertIn("caps.daily && caps.completedCancel",s)
        self.assertIn("cloud.session()==active",s)
        self.assertNotIn("db.deletePurchaseOrder",s)
    def test_history_routes_and_db_guard(self):
        s=(ROOT/"ui/AppUi.kt").read_text()
        d=(ROOT/"data/AppDatabase.kt").read_text()
        self.assertIn("SharedHistorySelection(historyDate,detail.order.id,item.id,true)",s)
        self.assertIn("SharedHistorySelection(historyDate,detail.order.id,item.id,false)",s)
        self.assertIn("buyerDetails.filterNot { db.isSharedImportedPurchase(it.order.id) }",s)
        self.assertIn("WHERE o.id=? AND i.id=? AND o.date=? AND o.deleted=0 AND i.deleted=0",d)
        self.assertIn("管理共享单",s)
if __name__=="__main__": unittest.main()
