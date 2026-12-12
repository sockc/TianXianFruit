"""Source-shape regressions; JVM and actual server acceptance remain separate."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
C=(ROOT/"app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()
class DispatchTests(unittest.TestCase):
    def test_v115_retires_dispatch_but_preserves_purchase_auxiliary_work(self):
        block=C.split("// V115 candidate: no automatic legacy shared-business posting.",1)[1].split("return CloudSyncResult(",1)[0]
        self.assertNotIn("dispatchBusinessReferenceV108(current, cloudBook.id)",C)
        for token in ('cloudBook.role == "OWNER"','blockedTables.isEmpty()','db.getPendingSyncChangeCount() == 0','db.getManualSyncConflictCount() == 0','enqueueSharedImport(book, current, cloudBook.id'):
            self.assertIn(token,block)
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
    def test_retired_reference_endpoints_cannot_write(self):
        body=C.split("internal fun sharedBusinessResetRequest(",1)[1].split("internal fun directBusinessV115Call(",1)[0]
        fence='check(endpoint.substringBefore(\'?\') !in setOf("/reference-reconcile", "/reference-manual", "/reference-cancel", "/reference-mappings"))'
        self.assertIn(fence,body)
        self.assertLess(body.index(fence),body.index("val result = requestJson"))
        self.assertIn('listOf(message, customerSyncNote, referenceCopyNote)',C)
if __name__=="__main__":unittest.main()
