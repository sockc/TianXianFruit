"""Source-shape regressions; JVM and actual server acceptance remain separate."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
C=(ROOT/"app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()
class DispatchTests(unittest.TestCase):
    def test_after_normal_customer_sync_and_before_auxiliary_work(self):
        block=C.split("// V108: one server-side reconciliation wakeup",1)[1].split("// Only a successful normal push/pull",1)[0]
        for token in ('scheduleSharedImport && customerSyncConfirmed','cloudBook.role == "OWNER"','blockedTables.isEmpty()','db.getPendingSyncChangeCount() == 0','db.getManualSyncConflictCount() == 0','dispatchBusinessReferenceV108(current, cloudBook.id)','pullAll(live, db, book, db.getServerCursor(), changedTables)'):
            self.assertIn(token,block)
        self.assertEqual(C.count("dispatchBusinessReferenceV108(current, cloudBook.id)"),1)
        self.assertNotIn("Thread(",block)
        self.assertNotIn("delay(",block)
    def test_only_wakeup_scope_not_amounts(self):
        block=C.split("private fun dispatchBusinessReferenceV108(",1)[1].split("private fun enqueueSharedImport(",1)[0]
        for token in ('sharedBusinessSessionKey','sharedBusinessSessionUnexpired','sharedBusinessResetDeviceId','BusinessDayClock.currentDay()','"/reference-reconcile"','"recipient"','"day"','"day_clock"','"device_id"','"recipient_book_id"','"business_day"'):
            self.assertIn(token,block)
        for token in ('"revenue"','"expense"','"payload"','"settlement"'):
            self.assertNotIn(token,block)
    def test_old_server_backoff_no_new_polling(self):
        self.assertIn('e.statusCode in setOf(404, 405)',C)
        self.assertIn('referenceDispatchCooldown[scope] = now + 600_000L',C)
        self.assertIn('referenceDispatchCooldown.clear()',C)
    def test_failure_visible_without_ordinary_rollback(self):
        self.assertIn('共享营业引用未确认，下次正常同步重新核对',C)
        self.assertIn('listOf(message, customerSyncNote, referenceCopyNote)',C)
if __name__=="__main__":unittest.main()
