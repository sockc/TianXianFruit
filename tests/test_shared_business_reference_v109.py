"""Static cross-module guards. JVM, PostgreSQL and device tests are separate."""
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
C=(ROOT/"sync/CloudSyncManager.kt").read_text()
P=(ROOT/"sync/SharedBusinessReferenceV109.kt").read_text()
UI=(ROOT/"ui/SharedBusinessResetUi.kt").read_text()
APP=(ROOT/"ui/AppUi.kt").read_text()

class ReferenceV109Contract(unittest.TestCase):
    def test_request_scope_no_client_money(self):
        request=P.split("fun request(",1)[1].split("private fun scope(",1)[0]
        for field in ('"recipient"','"device_id"','"day"','"day_clock"','"source"','"record_sync_id"','"grant_revision"','"source_version"'):
            self.assertIn(field,request)
        for field in ('"amount"','"revenue"','"expense"','"target_record_id"','"profit"'):
            self.assertNotIn(field,request)
        self.assertEqual(C.count('"/reference-status", "/reference-manual"'),2)
        self.assertIn('body?.optString("device_id") != device',C)

    def test_manual_admission_and_recovery(self):
        body=C.split("private fun submitReferenceManualV109(",1)[1].split("private fun confirmReferenceLocalV109(",1)[0]
        self.assertIn('db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0',body)
        self.assertIn('referenceScopeMatchesV109(expected,book,db)',body)
        self.assertIn('scheduleReferenceReadbackV109(expected,book,db)',body)
        self.assertNotIn('customerSyncConfirmed',body)
        self.assertEqual(body.count('sharedBusinessResetRequest(expected,"POST","/reference-manual",body)'),1)

    def test_native_readback_and_no_ui_financial_writer(self):
        self.assertIn('integer(row,"row_version")==receipt.version',P)
        self.assertIn('numbers(row,moneyFields)==expected.money',P)
        self.assertIn('splitMap(JSONArray(row.getString("receipt_splits_json")))==expected.splits',P)
        self.assertIn('referenceOwnEditProtected(book.id,receipt.target)',C)
        self.assertIn('referenceItems.filter { it.key in localConfirmed }',UI)
        self.assertIn('val confirmed=item.key in localConfirmed && (status==null || status.state=="SERVER_COMMITTED")',UI)
        self.assertIn('if(confirmed) BusinessShareStatusIcon(Color(0xFF13A868),confirmed=true)',UI)
        self.assertIn('if(isCurrent && !confirmed)',UI)
        self.assertIn('nativeVersion=dataVersion',APP)
        self.assertNotIn('import com.tianxian.fruit.data',UI)
        self.assertNotIn('"/sync/push',UI)

    def test_stable_id_and_auto_guards(self):
        integer=P.split("private fun integer(",1)[1].split("private fun splitMap",1)[0]
        self.assertIn('value.toLong()',integer)
        self.assertNotIn('getLong(',integer)
        self.assertNotIn('toDouble(',integer)
        self.assertIn('scheduleSharedImport && customerSyncConfirmed && cloudBook.role == "OWNER"',C)
        self.assertIn('now-lastWakeupMs<60_000L',UI)
        self.assertIn('state.rows.filter { (it.kind to it.id) in required }',UI)

if __name__=="__main__":
    unittest.main()
