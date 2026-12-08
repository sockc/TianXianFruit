from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class SharedCompletedEditV418(unittest.TestCase):
    def test_new_capability_and_exact_receipt(self):
        s=(ROOT/"sync/SimpleSharedPurchaseClient.kt").read_text()
        self.assertIn('caps.optBoolean("shared_completed_edit_v95")',s)
        self.assertIn('/api/v1/purchase-collab/simple/edit-completed-v95/',s)
        self.assertIn('result.getBoolean("completed_edited")',s)
        self.assertIn('result.getString("digest")==preview.digest',s)
        self.assertIn('result.getString("total_cost")).compareTo(total)==0',s)
    def test_write_fences_and_no_optimistic_mirror(self):
        s=(ROOT/"sync/CloudSyncManager.kt").read_text().split("internal fun editCompletedSharedPurchase(",1)[1].split("private fun serverDeviceId",1)[0]
        self.assertIn("db.getPendingSyncChangeCount()==0",s)
        self.assertIn("db.getServerCursor()==preview.targetCursor",s)
        self.assertIn("api.capabilities().completedEdit",s)
        self.assertNotIn("db.updatePurchaseOrder",s)
        self.assertNotIn("db.deletePurchaseOrder",s)
    def test_dialog_and_history(self):
        s=(ROOT/"ui/SharedCompletedActionUi.kt").read_text()
        self.assertIn('else if (state.completedEditSupported) "EDIT"',s)
        self.assertIn("cloud.editCompletedSharedPurchase",s)
        self.assertIn("state.completedEditSupported=found.second",s)
        self.assertIn("SharedPurchaseProgressDedup.matchesMirror",s)
if __name__=="__main__": unittest.main()
